package com.dan.oradev.mcp;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.info.InfoSql;
import com.dan.oradev.info.JdbcSource;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.sql.ExplainPlan;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.Locale;

/**
 * Was ein Werkzeug während eines Aufrufs von der Datenbank sieht: Abfragen in einer Nur-Lese-Transaktion, abbrechbar und mit
 * Zeitgrenze. Alle Abfragen baut das Programm selbst; die Anweisung, zu der {@link PlanTool} den Plan zeigt, führt niemand aus.
 */
final class McpDb {

    /** So lange darf eine einzelne Abfrage dauern. */
    static final int TIMEOUT_S = 45;
    /** Dauert ein Aufruf schon so lange, fallen die verzichtbaren Abschnitte weg; sonst wartet Claude vergeblich. */
    static final int PATIENCE_S = 40;

    /** Beim Lesen eines ganzen Schemas dürfen einzelne Abfragen länger dauern, das Ganze aber nicht länger, als Claude wartet. */
    static final int SCHEMA_QUERY_S = 120;
    static final int SCHEMA_S = 200;

    private static final int READ_ONLY_VIOLATION = 1456;
    private static final long REMEMBER_MS = 300000;

    /** Ein gemerktes Ergebnis; gehört zur Sitzung, nicht zum Aufruf. */
    private static final class Remembered {
        final InfoSource.Rows rows;
        final String problem;

        Remembered(InfoSource.Rows rows, String problem) {
            this.rows = rows;
            this.problem = problem;
        }
    }

    private final OraSession session;
    private final McpCall call;
    private final JdbcSource source;
    private final McpSessions.Trace trace;
    private final McpMemory memory;
    private final long start = System.nanoTime();
    private String user;
    private int timeout = TIMEOUT_S;

    /**
     * @param memory was sich die Sitzung über Aufrufe hinweg merkt
     * @param trace  erfährt jede Abfrage mit ihrer Dauer; darf fehlen
     */
    McpDb(OraSession session, McpCall call, McpMemory memory, McpSessions.Trace trace) {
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

    /**
     * Beginnt ohne die Nur-Lese-Sperre: Oracle legt einen Ausführungsplan in {@code PLAN_TABLE} ab. {@link #end()} rollt auch das
     * zurück.
     */
    void beginPlan() throws SQLException {
        session.getConnection().rollback();
    }

    void end() throws SQLException {
        session.getConnection().rollback();
    }

    Connection connection() { return session.getConnection(); }

    /** Meldet laufende Anweisungen an, damit Abbruch und Zeitgrenze auch außerhalb dieser Klasse gelten. */
    SqlRunner.Watch watch() { return this::watch; }

    McpMemory memory() { return memory; }

    ConnectionProfile profile() { return session.getProfile(); }

    /** Das Schema, in dem die Verbindung arbeitet. */
    String schema() {
        String s = session.getCurrentSchema();
        return s.isEmpty() ? session.getProfile().getUser().toUpperCase(Locale.ROOT) : s;
    }

    /** Der angemeldete Benutzer. */
    String user() throws SQLException {
        if (user == null) {
            user = String.valueOf(query(new McpSql.Query("SELECT USER FROM dual", Collections.<String>emptyList())).get(0, 0));
        }
        return user;
    }

    /** Die Abfragen für ein Schema; das des angemeldeten Benutzers geht über die schnellen {@code USER_}-Sichten. */
    McpSql sql(String owner) throws SQLException {
        return new McpSql(owner, user().equals(owner));
    }

    /** Der Ausführungsplan; die Anweisung von Claude steht dabei hinter {@code EXPLAIN PLAN} und nicht in der Mitschrift. */
    ExplainPlan explain(String sql) throws SQLException {
        long t0 = System.nanoTime();
        try {
            return ExplainPlan.of(session.getConnection(), this::watch, sql, true);
        } finally {
            note("EXPLAIN PLAN …", t0);
        }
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
        Remembered r = memory.get(Remembered.class, key);
        if (r == null) {
            StringBuilder p = new StringBuilder();
            r = new Remembered(optional(q, p), p.toString());
            memory.put(key, r, REMEMBER_MS);
        }
        problem.append(r.problem);
        return r.rows;
    }

    /** Die DDL ohne Speicherangaben und Schema; {@code null} mit Grund in {@code problem}, wenn Oracle sie nicht hergibt. */
    String ddl(String owner, String name, String type, StringBuilder problem) throws SQLException {
        try {
            return writable(() -> ddl(owner, name, type));
        } catch (SQLException ex) {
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

    // ------------------------------------------------------------------ Ein ganzes Schema

    /** Die Quelle für {@link com.dan.oradev.info.InfoReader}: Eine zu langsame Abfrage lässt er aus, statt ganz aufzugeben. */
    final class SchemaSource implements InfoSource {

        private SQLException broken;

        /** Wahr, sobald sich das Weiterlesen nicht mehr lohnt. */
        boolean isOver() {
            return broken != null || call.isCancelled() || elapsed() >= SCHEMA_S;
        }

        /** Warum das Lesen aufhörte. */
        SQLException reason() {
            return broken != null ? broken : new SQLException("Das Lesen dauerte länger als " + SCHEMA_S + " Sekunden und wurde abgebrochen. "
                    + "Für einzelne Objekte „objekte“ und „objekt“ nehmen.");
        }

        @Override
        public Rows query(String sql) throws SQLException {
            return timed(sql, () -> source.query(sql));
        }

        @Override
        public void call(String plsql) throws SQLException {
            timed(plsql, () -> writable(() -> {
                source.call(plsql);
                return null;
            }));
        }

        @Override
        public String callClob(String plsql) throws SQLException {
            return timed(plsql, () -> writable(() -> source.callClob(plsql)));
        }

        private <T> T timed(String sql, Step<T> step) throws SQLException {
            timeout = Math.max(1, Math.min(SCHEMA_QUERY_S, SCHEMA_S - elapsed()));
            int limit = timeout;
            long t0 = System.nanoTime();
            try {
                return step.run();
            } catch (SQLException ex) {
                if (fatal()) {
                    broken = ex;
                } else if (InfoSource.isCancel(ex) && !isOver()) {
                    throw new SQLException("dauerte länger als " + limit + " Sekunden, ausgelassen");
                }
                throw ex;
            } finally {
                timeout = TIMEOUT_S;
                note(sql, t0);
            }
        }
    }

    private interface Step<T> {
        T run() throws SQLException;
    }

    /** Ein Block des Programms, der Hilfstabellen brauchen darf ({@code DBMS_METADATA}): lehnt Oracle ihn ab, läuft er ohne die Sperre. */
    private <T> T writable(Step<T> step) throws SQLException {
        try {
            return step.run();
        } catch (SQLException ex) {
            if (ex.getErrorCode() != READ_ONLY_VIOLATION) {
                throw ex;
            }
            end();
            try {
                return step.run();
            } finally {
                begin();
            }
        }
    }

    /** Ein Datenbankfehler in einer Zeile. */
    static String reason(SQLException ex) {
        if (InfoSource.isCancel(ex)) {
            return "dauerte zu lange, abgebrochen (ORA-01013)";
        }
        return OraError.of(ex).firstLine();
    }
}
