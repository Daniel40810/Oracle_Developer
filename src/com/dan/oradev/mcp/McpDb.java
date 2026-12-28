package com.dan.oradev.mcp;

import com.dan.oradev.conn.OraSession;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.info.InfoSql;
import com.dan.oradev.info.JdbcSource;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.sql.OraError;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

/**
 * Was ein Werkzeug während eines Aufrufs von der Datenbank sieht: Abfragen in einer Nur-Lese-Transaktion, abbrechbar und mit
 * Zeitgrenze. Eigenes SQL von Claude nimmt es nicht entgegen; alle Abfragen baut das Programm selbst.
 */
final class McpDb {

    /** So lange darf eine einzelne Abfrage dauern. */
    static final int TIMEOUT_S = 45;
    /** Dauert ein Aufruf schon so lange, fallen die verzichtbaren Abschnitte weg; sonst wartet Claude vergeblich. */
    static final int PATIENCE_S = 40;

    private static final int READ_ONLY_VIOLATION = 1456;
    private static final long REMEMBER_MS = 300000;

    /** Ein gemerktes Ergebnis; gehört zur Sitzung, nicht zum Aufruf. */
    static final class Remembered {
        final InfoSource.Rows rows;
        final String problem;
        final long time = System.currentTimeMillis();

        Remembered(InfoSource.Rows rows, String problem) {
            this.rows = rows;
            this.problem = problem;
        }
    }

    private final OraSession session;
    private final McpCall call;
    private final JdbcSource source;
    private final McpSessions.Trace trace;
    private final Map<String, Remembered> memory;
    private final long start = System.nanoTime();
    private String user;
    private int timeout = TIMEOUT_S;

    /**
     * @param memory was sich die Sitzung über Aufrufe hinweg merkt
     * @param trace  erfährt jede Abfrage mit ihrer Dauer; darf fehlen
     */
    McpDb(OraSession session, McpCall call, Map<String, Remembered> memory, McpSessions.Trace trace) {
        this.memory = memory;
        this.session = session;
        this.call = call;
        this.trace = trace;
        this.source = new JdbcSource(session.getConnection(), this::watch);
    }

    /** Bricht Claude den Aufruf ab, endet die laufende Anweisung. */
    private void watch(Statement st) {
        if (st == null) {
            call.onCancel(null);
            return;
        }
        try {
            st.setQueryTimeout(timeout);
        } catch (SQLException ex) {
            // ohne Zeitgrenze geht es auch; der Abbruch bleibt
        }
        call.onCancel(() -> {
            try {
                st.cancel();
            } catch (SQLException | RuntimeException ex) {
                // schon fertig
            }
        });
        if (call.isCancelled()) {
            throw new IllegalStateException("abgebrochen");
        }
    }

    /** Beginnt die Nur-Lese-Transaktion; sie gilt, bis {@link #end()} sie zurückrollt. */
    void begin() throws SQLException {
        session.getConnection().rollback();
        source.call("SET TRANSACTION READ ONLY");
    }

    void end() throws SQLException {
        session.getConnection().rollback();
    }

    /** Das Schema, in dem die Verbindung arbeitet. */
    String schema() {
        String s = session.getCurrentSchema();
        return s.isEmpty() ? session.getProfile().getUser().toUpperCase(Locale.ROOT) : s;
    }

    /** Die Abfragen für ein Schema; das des angemeldeten Benutzers geht über die schnellen {@code USER_}-Sichten. */
    McpSql sql(String owner) throws SQLException {
        if (user == null) {
            user = String.valueOf(query(new McpSql.Query("SELECT USER FROM dual", Collections.<String>emptyList())).get(0, 0));
        }
        return new McpSql(owner, user.equals(owner));
    }

    InfoSource.Rows query(McpSql.Query q) throws SQLException {
        long t0 = System.nanoTime();
        try {
            return source.query(q.text, q.binds);
        } finally {
            note(q.text, t0);
        }
    }

    private void note(String sql, long t0) {
        if (trace != null) {
            trace.query(sql, (System.nanoTime() - t0) / 1000000);
        }
    }

    private int elapsed() {
        return (int) ((System.nanoTime() - start) / 1000000000L);
    }

    /** Ein Fehler, nach dem der Aufruf nicht weitergehen kann: von Claude abgebrochen oder keine Verbindung mehr. */
    private boolean fatal() throws SQLException {
        return call.isCancelled() || !session.getConnection().isValid(5);
    }

    /** Eine Abfrage, auf die sich verzichten lässt: Scheitert sie, steht der Grund in {@code problem}, und das Ergebnis ist leer. */
    InfoSource.Rows optional(McpSql.Query q, StringBuilder problem) throws SQLException {
        int left = PATIENCE_S - elapsed();
        if (left < 1) {
            problem.append("ausgelassen, die Datenbank antwortet gerade zu langsam");
            return InfoSource.Rows.of(Collections.<String[]>emptyList());
        }
        timeout = Math.min(TIMEOUT_S, left);
        try {
            return query(q);
        } catch (SQLException ex) {
            if (fatal()) {
                throw ex;
            }
            problem.append(reason(ex));
            return InfoSource.Rows.of(Collections.<String[]>emptyList());
        } finally {
            timeout = TIMEOUT_S;
        }
    }

    /**
     * Wie {@link #optional}, aber das Ergebnis gilt für die Sitzung einige Minuten weiter, auch ein Fehlschlag. Für teure Abfragen,
     * deren Antwort sich selten ändert.
     */
    InfoSource.Rows remembered(McpSql.Query q, StringBuilder problem) throws SQLException {
        String key = q.text + q.binds;
        Remembered r = memory.get(key);
        if (r == null || System.currentTimeMillis() - r.time > REMEMBER_MS) {
            StringBuilder p = new StringBuilder();
            r = new Remembered(optional(q, p), p.toString());
            memory.put(key, r);
        }
        problem.append(r.problem);
        return r.rows;
    }

    /** Die DDL ohne Speicherangaben und Schema; {@code null} mit Grund in {@code problem}, wenn Oracle sie nicht hergibt. */
    String ddl(String owner, String name, String type, StringBuilder problem) throws SQLException {
        try {
            return ddl(owner, name, type);
        } catch (SQLException ex) {
            if (ex.getErrorCode() == READ_ONLY_VIOLATION) {
                // DBMS_METADATA darf Hilfstabellen brauchen; der Aufruf stammt vom Programm, nicht von Claude
                end();
                try {
                    return ddl(owner, name, type);
                } catch (SQLException again) {
                    ex = again;
                } finally {
                    begin();
                }
            }
            if (fatal()) {
                throw ex;
            }
            problem.append(reason(ex));
            return null;
        }
    }

    private String ddl(String owner, String name, String type) throws SQLException {
        source.call(InfoSql.ddlTransforms());
        InfoSource.Rows r = query(new McpSql.Query(Catalog.ddlSql(owner, name, type), Collections.<String>emptyList()));
        return r.get(0, 0) == null ? null : r.get(0, 0).trim();
    }

    /** Ein Datenbankfehler in einer Zeile. */
    static String reason(SQLException ex) {
        if (InfoSource.isCancel(ex)) {
            return "dauerte zu lange, abgebrochen (ORA-01013)";
        }
        return OraError.of(ex).firstLine();
    }
}
