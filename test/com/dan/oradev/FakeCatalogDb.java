package com.dan.oradev;

import com.dan.oradev.info.InfoSource;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Stellvertreter-Datenbank für die Werkzeuge des MCP-Servers: Regeln aus Textstücken und Zeilen; die letzte passende Regel gilt.
 * Ohne Regel ist das Ergebnis leer. Merkt sich jede Anweisung samt Rollback, damit sich die Reihenfolge prüfen lässt.
 */
final class FakeCatalogDb {

    static final class Rule {
        final String[] parts;
        final String[] columns;
        final String[][] rows;
        final SQLException error;

        Rule(String[] parts, String[] columns, String[][] rows, SQLException error) {
            this.parts = parts;
            this.columns = columns;
            this.rows = rows;
            this.error = error;
        }
    }

    /** Jede Anweisung, Bindewerte als Literale eingesetzt; so gelten die Regeln für beide Arten. */
    final List<String> log = new ArrayList<String>();
    /** Die Texte der Abfragen mit Bindewerten, so wie Oracle sie zu übersetzen bekäme. */
    final List<String> prepared = new ArrayList<String>();
    final List<Properties> logins = new ArrayList<Properties>();
    private final List<Rule> rules = new ArrayList<Rule>();
    /** Fehler beim Anmelden oder {@code null}. */
    SQLException loginError;
    /** Eine Abfrage mit diesem Textstück hängt, bis {@code cancel()} kommt. */
    String hang;
    final CountDownLatch hanging = new CountDownLatch(1);
    final CountDownLatch cancelled = new CountDownLatch(1);
    boolean dead;
    int openConnections;
    /** Beantwortet die Abfragen der Claude-Info (Marke {@code CI:…}); {@code null}: wie alle anderen. */
    FakeInfoSource info;
    /** Lehnt Blöcke von DBMS_METADATA in der Nur-Lese-Transaktion ab, wie es Oracle womöglich tut. */
    boolean strict;
    private boolean readOnly;

    /** Antwort auf Anweisungen, die alle diese Stücke enthalten ({@code |} trennt sie). */
    FakeCatalogDb rule(String parts, String columns, String[]... rows) {
        rules.add(new Rule(parts.split("\\|"), columns.split(","), rows, null));
        return this;
    }

    FakeCatalogDb error(String parts, int code, String message) {
        rules.add(new Rule(parts.split("\\|"), null, null, new SQLException(message, "72000", code)));
        return this;
    }

    static String[] row(String... v) {
        return v;
    }

    Connection open(String url, Properties props) throws SQLException {
        Properties p = new Properties();
        p.putAll(props);
        logins.add(p);
        if (loginError != null) {
            throw loginError;
        }
        openConnections++;
        return proxy(Connection.class, new InvocationHandler() {
            private boolean closed;

            @Override
            public Object invoke(Object o, Method m, Object[] a) throws Throwable {
                switch (m.getName()) {
                    case "createStatement": return statement(Statement.class, null);
                    case "prepareStatement": return prepared((String) a[0]);
                    case "prepareCall": return statement(CallableStatement.class, (String) a[0]);
                    case "getMetaData": return proxy(DatabaseMetaData.class, (o2, m2, a2) -> m2.getName().contains("Major") ? 21 : fallback(m2));
                    case "rollback": log.add("ROLLBACK"); readOnly = false; return null;
                    case "isValid": return !dead && !closed;
                    case "isClosed": return closed;
                    case "close":
                        if (!closed) {
                            closed = true;
                            openConnections--;
                        }
                        return null;
                    default: return fallback(m);
                }
            }
        });
    }

    private Object answer(String sql) throws SQLException {
        log.add(sql);
        if (dead) {
            throw new SQLException("ORA-03113: end-of-file on communication channel", "08000", 3113);
        }
        if (hang != null && sql.contains(hang)) {
            hanging.countDown();
            try {
                cancelled.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            throw new SQLException("ORA-01013: user requested cancel of current operation", "72000", 1013);
        }
        readOnly |= sql.equals("SET TRANSACTION READ ONLY");
        if (info != null && InfoSource.tag(sql) != null) {
            InfoSource.Rows r = info.query(sql);
            int n = r.getColumns().isEmpty() ? r.isEmpty() ? 0 : r.getRows().get(0).length : r.getColumns().size();
            String[] names = r.getColumns().isEmpty() ? new String[n] : r.getColumns().toArray(new String[0]);
            return new Rule(null, names, r.getRows().toArray(new String[0][]), null);
        }
        Rule hit = null;
        for (Rule r : rules) {
            boolean all = true;
            for (String p : r.parts) {
                all &= sql.contains(p);
            }
            hit = all ? r : hit;
        }
        if (hit != null && hit.error != null) {
            throw hit.error;
        }
        return hit == null ? new Rule(null, new String[0], new String[0][], null) : hit;
    }

    private <T> T statement(Class<T> type, String prepared) {
        String[] clob = {null};
        return proxy(type, (o, m, a) -> {
            if (prepared != null && info != null && m.getName().equals("execute")) {
                log.add(prepared);
                if (strict && readOnly) {
                    throw new SQLException("ORA-01456: may not perform insert, delete, update operation inside a READ ONLY transaction", "72000", 1456);
                }
                clob[0] = info.callClob(prepared);
                return false;
            }
            switch (m.getName()) {
                case "getClob": return clob[0] == null ? null : proxy(java.sql.Clob.class, (o2, m2, a2) ->
                        m2.getName().equals("length") ? (Object) (long) clob[0].length() : m2.getName().equals("getSubString") ? clob[0] : fallback(m2));
                case "executeQuery": return results((Rule) answer(a == null ? prepared : (String) a[0]));
                case "execute": answer(a == null ? prepared : (String) a[0]); return false;
                case "cancel": cancelled.countDown(); return null;
                default: return fallback(m);
            }
        });
    }

    private PreparedStatement prepared(String text) {
        prepared.add(text);
        List<String> values = new ArrayList<String>();
        return proxy(PreparedStatement.class, (o, m, a) -> {
            switch (m.getName()) {
                case "setString":
                    while (values.size() < (Integer) a[0]) {
                        values.add(null);
                    }
                    values.set((Integer) a[0] - 1, (String) a[1]);
                    return null;
                case "executeQuery":
                    String[] parts = text.split("\\?", -1);
                    if (parts.length - 1 != values.size()) {
                        throw new SQLException("ORA-01008: not all variables bound: " + values.size() + " / " + text, "72000", 1008);
                    }
                    StringBuilder sb = new StringBuilder(parts[0]);
                    for (int i = 1; i < parts.length; i++) {
                        sb.append('\'').append(values.get(i - 1).replace("'", "''")).append('\'').append(parts[i]);
                    }
                    return results((Rule) answer(sb.toString()));
                case "cancel": cancelled.countDown(); return null;
                default: return fallback(m);
            }
        });
    }

    private static ResultSet results(Rule r) {
        int[] at = {-1};
        return proxy(ResultSet.class, (o, m, a) -> {
            switch (m.getName()) {
                case "next": return ++at[0] < r.rows.length;
                case "getString": return cell(r.rows[at[0]], (Integer) a[0] - 1);
                case "getMetaData": return proxy(ResultSetMetaData.class, (o2, m2, a2) -> {
                    switch (m2.getName()) {
                        case "getColumnCount": return r.columns.length;
                        case "getColumnLabel": return r.columns[(Integer) a2[0] - 1];
                        default: return fallback(m2);
                    }
                });
                default: return fallback(m);
            }
        });
    }

    private static String cell(String[] row, int c) {
        return c < row.length ? row[c] : null;
    }

    private static <T> T proxy(Class<T> type, InvocationHandler h) {
        return type.cast(Proxy.newProxyInstance(FakeCatalogDb.class.getClassLoader(), new Class<?>[] {type}, h));
    }

    private static Object fallback(Method m) {
        Class<?> t = m.getReturnType();
        return t == boolean.class ? (Object) false : t == int.class ? (Object) 0 : t == long.class ? (Object) 0L : null;
    }

    /** Ein kleiner Hafen: zwei Tabellen, eine View, ein Package mit Fehler, ein Trigger, ein Synonym. */
    static FakeCatalogDb harbour() {
        FakeCatalogDb db = new FakeCatalogDb();
        db.rule("SELECT USER FROM dual", "U", row("HAFEN"));
        db.rule("SYS_CONTEXT('USERENV','CON_NAME')", "S,C,I", row("HAFEN", "PDBORCL", "orcl"));
        db.rule("COUNT(*) AS \"Anzahl\"|user_objects", "Art,Anzahl,Ungültig", row("PACKAGE", "1", null), row("PACKAGE BODY", "1", "1"), row("TABLE", "2", null));
        db.rule("AS \"Erster Fehler", "Name,Art,Status,Geändert,Erster Fehler",
                row("LOTSE", "PACKAGE BODY", "ungültig", "2026-12-20 10:00", "Zeile 3: PLS-00201: Bezeichner 'TIEFE' muss deklariert werden"));
        db.rule("user_objects o|AS \"Kommentar\"|LIKE '%SCHIFF%'", "Name,Art,Status,Geändert,Kommentar",
                row("SCHIFF", "TABLE", null, "2026-12-01 08:00", "Alle Schiffe | auch\nabgemeldete"), row("SCHIFF_PK", "INDEX", null, "2026-12-01 08:00", null));
        db.rule("user_objects o|AS \"Kommentar\"|LIKE '%SCHIF%'", "Name,Art,Status,Geändert,Kommentar",
                row("SCHIFF", "TABLE", null, "2026-12-01 08:00", null));
        db.rule("AS \"Tabelle oder View\"|'%SCHIFF%'", "Tabelle oder View,Spalte,Typ", row("ANLAUF", "SCHIFF_ID", "NUMBER"));
        db.rule("o.created|'SCHIFF'", "T,S,C,L", row("TABLE", "VALID", "2026-11-01 07:00", "2026-12-01 08:00"),
                row("TRIGGER", "VALID", "2026-11-01 07:00", "2026-11-01 07:00"));
        db.rule("o.created|'kleine Boje'", "T,S,C,L", row("TABLE", "VALID", "2026-11-01 07:00", "2026-11-01 07:00"));
        db.rule("o.created|'FLOTTE'", "T,S,C,L", row("VIEW", "INVALID", "2026-11-01 07:00", "2026-11-01 07:00"));
        db.rule("o.created|'LOTSE'", "T,S,C,L", row("PACKAGE", "VALID", "2026-11-01 07:00", "2026-12-20 10:00"),
                row("PACKAGE BODY", "INVALID", "2026-11-01 07:00", "2026-12-20 10:00"));
        db.rule("o.created|'SCHIFF_SEQ'", "T,S,C,L", row("SEQUENCE", "VALID", "2026-11-01 07:00", "2026-11-01 07:00"));
        db.rule("o.created|'KAHN'", "T,S,C,L", row("SYNONYM", "VALID", "2026-11-01 07:00", "2026-11-01 07:00"));
        db.rule("user_synonyms|'KAHN'", "O,N,L", row("HAFEN", "SCHIFF", null));
        db.rule("all_synonyms|'PUBLIC'|'BOOT'", "O,N,L", row("HAFEN", "SCHIFF", null));
        db.rule("SELECT MIN(c.comments) FROM user_tab_comments c WHERE 1|'SCHIFF'", "C", row("Alle Schiffe"));
        db.rule("AS \"NULL erlaubt\"|'SCHIFF'", "Nr,Spalte,Typ,NULL erlaubt,Kommentar,Vorgabe", row("1", "ID", "NUMBER(10)", "nein", null, null),
                row("2", "NAME", "VARCHAR2(80 CHAR)", "nein", "Taufname", null), row("3", "LAGE", "SDO_GEOMETRY", "ja", null, null));
        db.rule("user_sdo_geom_metadata|'SCHIFF'", "Spalte,SRID,Dimension,Von,Bis,Toleranz", row("LAGE", "8307", "Laenge", "-180", "180", ".05"));
        db.rule("c.search_condition_vc|'SCHIFF'", "N,T,RO,RC,D,ST,B", row("SCHIFF_PK", "P", null, null, null, "ENABLED", null),
                row("SCHIFF_WERFT_FK", "R", "HAFEN", "WERFT_PK", "NO ACTION", "ENABLED", null),
                row("SCHIFF_FLAGGE_FK", "R", "AMT", "LAND_PK", "SET NULL", "DISABLED", null),
                row("SYS_C0012", "C", null, null, null, "ENABLED", "\"NAME\" IS NOT NULL"),
                row("SCHIFF_LAENGE_CK", "C", null, null, null, "ENABLED", "LAENGE > 0"));
        db.rule("user_cons_columns|k.table_name = 'SCHIFF'", "N,S", row("SCHIFF_FLAGGE_FK", "FLAGGE"), row("SCHIFF_LAENGE_CK", "LAENGE"),
                row("SCHIFF_PK", "ID"), row("SCHIFF_WERFT_FK", "WERFT_ID"), row("SYS_C0012", "NAME"));
        db.rule("user_cons_columns|IN ('WERFT_PK')", "N,S,T", row("WERFT_PK", "ID", "WERFT"));
        db.rule("user_constraints|c.r_constraint_name IN ('SCHIFF_PK')", "N,O,T,RC,D,ST", row("ANLAUF_SCHIFF_FK", "HAFEN", "ANLAUF", "SCHIFF_PK", "CASCADE", "ENABLED"));
        db.rule("all_constraints|c.owner <> 'HAFEN'", "N,O,T,RC,D,ST", row("AKTE_FK", "ZOLL", "AKTE", "SCHIFF_PK", "NO ACTION", "ENABLED"),
                row("LISTE_FK", "ZOLL", "LISTE", "WERFT_PK", "NO ACTION", "ENABLED"));
        db.rule("user_cons_columns|IN ('ANLAUF_SCHIFF_FK')", "N,S,T", row("ANLAUF_SCHIFF_FK", "SCHIFF_ID", "ANLAUF"));
        db.rule("all_cons_columns|k.owner = 'ZOLL'|IN ('AKTE_FK')", "N,S,T", row("AKTE_FK", "SCHIFF", "AKTE"), row("AKTE_FK", "JAHR", "AKTE"));
        db.error("user_indexes i", 942, "ORA-00942: table or view does not exist");
        db.rule("AS \"Trigger\"|'SCHIFF'", "Trigger,Art,Ereignis,Status", row("SCHIFF_BI", "BEFORE EACH ROW", "INSERT", "ENABLED"));
        db.rule("user_views w|'FLOTTE'", "T", row("SELECT id, name FROM schiff"));
        db.rule("user_source|'LOTSE'|'PACKAGE' ", "T", row("PACKAGE lotse AS\n"), row("  PROCEDURE an_bord(p_id NUMBER);\n"), row("END;"));
        db.rule("user_source|'LOTSE'|'PACKAGE BODY'", "T", row("PACKAGE BODY lotse AS\n"), row("  PROCEDURE an_bord(p_id NUMBER) IS\n"), row("  BEGIN tiefe := 3; END;\n"), row("END;"));
        db.rule("FROM user_errors e WHERE|'LOTSE'", "T,L,P,A,X", row("PACKAGE BODY", "3", "9", "ERROR", "PLS-00201: Bezeichner 'TIEFE' muss deklariert werden"));
        db.rule("GET_DDL|'SCHIFF'", "D", row("CREATE TABLE \"SCHIFF\" (\"ID\" NUMBER(10,0));"));
        db.rule("GET_DDL|'SCHIFF_SEQ'", "D", row("CREATE SEQUENCE \"SCHIFF_SEQ\" CACHE 20;"));
        return db;
    }

    /** Das Schema DEMO der Claude-Info ({@link FakeInfoSource}). */
    static FakeCatalogDb demo() {
        FakeCatalogDb db = new FakeCatalogDb();
        db.info = new FakeInfoSource();
        db.rule("SELECT USER FROM dual", "U", row("DEMO"));
        db.rule("SYS_CONTEXT('USERENV','CON_NAME')", "S,C,I", row("DEMO", "PDBORCL", "orcl"));
        return db;
    }

    List<String> since(int from) {
        return new ArrayList<String>(log.subList(from, log.size()));
    }
}
