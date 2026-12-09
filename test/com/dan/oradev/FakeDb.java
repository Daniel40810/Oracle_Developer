package com.dan.oradev;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.sql.Struct;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stellvertreter-Datenbank für die Tests: eine JDBC-Verbindung, die nach
 * einfachen Regeln antwortet. Sie prüft die Abläufe des Werkzeugs (Seiten
 * laden, Abbruch, DBMS-Output, Fehlerwege), nicht das Verhalten von Oracle.
 *
 * <ul>
 *   <li>{@code SELECT … FROM gen_250} liefert 250 Zeilen, {@code FROM dual} eine, sonst drei</li>
 *   <li>{@code SELECT … fehler} wirft ORA-00942 mit Fehlerstelle 14</li>
 *   <li>{@code … sleep …} hängt, bis {@code cancel()} kommt, und wirft dann ORA-01013</li>
 *   <li>{@code INSERT}/{@code UPDATE}/{@code DELETE} melden 3/2/1 Zeilen</li>
 *   <li>{@code put_line('x')} in PL/SQL landet im DBMS-Output</li>
 * </ul>
 */
public final class FakeDb {

    public final List<String> executed = new ArrayList<String>();
    public int commits;
    public int rollbacks;
    public int openStatements;
    public boolean closed;
    public boolean autoCommit = true;
    /** Zeilenzahl einer Abfrage, die weder {@code gen_n} noch {@code dual} nennt. */
    public int defaultRows = 3;
    /** Ob der angemeldete Benutzer die V$- und DBA-Sichten lesen darf. */
    public boolean dba = true;
    /** Gesetzte Bindewerte vorbereiteter Anweisungen, z. B. {@code 1=BigDecimal:5}. */
    public final List<String> binds = new ArrayList<String>();

    private final Deque<String> dbmsLines = new ArrayDeque<String>();
    private String lastCreate;
    private static final Pattern GEN = Pattern.compile("(?i)\\bgen_(\\d+)\\b");
    private static final Pattern PUT = Pattern.compile("(?i)put_line\\s*\\(\\s*'([^']*)'");

    private static final String[] COLS = {"ID", "STREET_NAME", "LENGTH_METERS", "ANGELEGT", "BEMERKUNG", "GEOMETRY"};
    private static final int[] TYPES = {Types.NUMERIC, Types.VARCHAR, Types.NUMERIC, Types.TIMESTAMP, Types.CLOB, Types.STRUCT};
    private static final String[] TYPE_NAMES = {"NUMBER", "VARCHAR2", "NUMBER", "DATE", "CLOB", "MDSYS.SDO_GEOMETRY"};
    private static final String[] STREETS = {"Strandallee", "Kurpromenade", "Poststraße", "Wohldstraße",
        "Bergstraße", "Am Kurpark", "Wiesenweg", "Hafenstraße"};

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler h) {
        return (T) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] {type}, h);
    }

    private static Object fallback(Method m) {
        Class<?> r = m.getReturnType();
        if (r == boolean.class) {
            return Boolean.FALSE;
        }
        if (r == int.class) {
            return Integer.valueOf(0);
        }
        if (r == long.class) {
            return Long.valueOf(0);
        }
        return null;
    }

    public Connection connection() {
        return proxy(Connection.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.equals("createStatement")) {
                    return statement();
                }
                if (n.equals("prepareCall")) {
                    return call((String) a[0]);
                }
                if (n.equals("prepareStatement")) {
                    return prepared((String) a[0]);
                }
                if (n.equals("commit")) {
                    commits++;
                    return null;
                }
                if (n.equals("rollback")) {
                    rollbacks++;
                    return null;
                }
                if (n.equals("setAutoCommit")) {
                    autoCommit = (Boolean) a[0];
                    return null;
                }
                if (n.equals("isClosed")) {
                    return closed;
                }
                if (n.equals("isValid")) {
                    return !closed;
                }
                if (n.equals("close")) {
                    closed = true;
                    return null;
                }
                if (n.equals("getMetaData")) {
                    return proxy(DatabaseMetaData.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            if (m2.getName().equals("getDatabaseMajorVersion")) {
                                return 21;
                            }
                            if (m2.getName().equals("getDatabaseMinorVersion")) {
                                return 3;
                            }
                            return fallback(m2);
                        }
                    });
                }
                return fallback(m);
            }
        });
    }

    /** Vorbereitete Anweisung: merkt sich die Bindewerte und führt den Text wie eine gewöhnliche Anweisung aus. */
    private java.sql.PreparedStatement prepared(final String sql) {
        final Statement inner = statement();
        return proxy(java.sql.PreparedStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer
                        && !n.equals("setFetchSize") && !n.equals("setMaxRows")) {
                    synchronized (binds) {
                        binds.add(a[0] + "=" + (n.equals("setNull") ? "NULL" : a[1].getClass().getSimpleName() + ":" + a[1]));
                    }
                    return null;
                }
                try {
                    if (n.equals("execute") && (a == null || a.length == 0)) {
                        return inner.execute(sql);
                    }
                    return Statement.class.getMethod(n, m.getParameterTypes()).invoke(inner, a);
                } catch (java.lang.reflect.InvocationTargetException ex) {
                    throw ex.getCause();
                } catch (NoSuchMethodException ex) {
                    return fallback(m);
                }
            }
        });
    }

    private Statement statement() {
        openStatements++;
        final CountDownLatch cancelled = new CountDownLatch(1);
        final Object[] state = new Object[2];   // 0: ResultSet, 1: Update-Zahl
        final boolean[] open = {true};
        final SQLWarning[] warning = new SQLWarning[1];
        return proxy(Statement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (!open[0] && !n.equals("close") && !n.equals("isClosed") && !n.equals("cancel")
                        && m.getDeclaringClass() != Object.class) {
                    // Wie der Oracle-Treiber: eine geschlossene Anweisung beantwortet nichts mehr.
                    throw new SQLException("Geschlossene Anweisung", "99999", 17009);
                }
                if (n.equals("execute") || n.equals("executeQuery")) {
                    String sql = (String) a[0];
                    synchronized (executed) {
                        executed.add(sql);
                    }
                    String u = sql.trim().toUpperCase(Locale.ROOT);
                    state[0] = null;
                    state[1] = Integer.valueOf(-1);
                    ResultSet dict = dictionary(sql, u);
                    if (dict != null) {
                        state[0] = dict;
                        return n.equals("executeQuery") ? state[0] : Boolean.TRUE;
                    }
                    if (u.startsWith("CREATE")) {
                        lastCreate = sql;
                    }
                    if (u.startsWith("EXPLAIN PLAN") && u.contains("USER_TABLES")) {
                        // wie Oracle: Dictionary-Sichten lassen sich ohne Rechte auf ihre Basistabellen nicht erklären
                        throw new SQLException("ORA-01039: Unzureichende Berechtigungen für Basisobjekte der View", "42000", 1039);
                    }
                    if (u.contains("SLEEP")) {
                        cancelled.await(10, TimeUnit.SECONDS);
                        throw new SQLException("ORA-01013: Abbruch der aktuellen Operation durch Benutzer angefordert", "72000", 1013);
                    }
                    if (u.contains("FEHLER") && (u.startsWith("SELECT") || u.startsWith("WITH"))) {
                        SQLException ex = new SQLException("ORA-00942: Tabelle oder View nicht vorhanden\n", "42000", 942);
                        ex.initCause(new oracle.jdbc.OracleDatabaseException(14, 942,
                                "ORA-00942: Tabelle oder View nicht vorhanden", sql, sql));
                        throw ex;
                    }
                    if (u.contains("SYS_CONTEXT")) {
                        state[0] = rows(new String[][] {{"DEMO", "PDBORCL", "orcl"}});
                    } else if (u.contains("DBMS_XPLAN")) {
                        state[0] = rows(new String[][] {{"Plan hash value: 4711"}, {""},
                            {"| Id | Operation         | Name          | Rows |"},
                            {"|  0 | SELECT STATEMENT  |               |   42 |"},
                            {"|  1 |  TABLE ACCESS FULL| NETWORK_EDGES |   42 |"}});
                    } else if (u.startsWith("SELECT") || u.startsWith("WITH")) {
                        Matcher g = GEN.matcher(sql);
                        state[0] = data(g.find() ? Integer.parseInt(g.group(1)) : u.contains("DUAL") ? 1 : defaultRows, u);
                    } else {
                        Matcher put = PUT.matcher(sql);
                        while (put.find()) {
                            dbmsLines.add(put.group(1));
                        }
                        state[1] = Integer.valueOf(u.startsWith("INSERT") ? 3 : u.startsWith("UPDATE") ? 2
                                : u.startsWith("DELETE") ? 1 : 0);
                        if (u.contains("WARNUNG")) {
                            warning[0] = new SQLWarning("ORA-24344: Erfolg mit Kompilierungsfehler", "99999", 24344);
                        }
                    }
                    return n.equals("executeQuery") ? state[0] : Boolean.valueOf(state[0] != null);
                }
                if (n.equals("getResultSet")) {
                    return state[0];
                }
                if (n.equals("getUpdateCount")) {
                    return state[1];
                }
                if (n.equals("getWarnings")) {
                    return warning[0];
                }
                if (n.equals("cancel")) {
                    cancelled.countDown();
                    return null;
                }
                if (n.equals("close")) {
                    if (open[0]) {
                        open[0] = false;
                        openStatements--;
                    }
                    return null;
                }
                return fallback(m);
            }
        });
    }

    /** Antworten auf die Katalogabfragen des Werkzeugs; {@code null}, wenn die Abfrage keine ist. */
    private ResultSet dictionary(String sql, String u) throws SQLException {
        if (!dba && (u.contains("V$") || u.contains("DBA_"))) {
            throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
        }
        if (u.contains("FROM PLAN_TABLE")) {
            return named(new String[] {"ID", "PARENT_ID", "OPERATION", "OPTIONS", "OBJECT_OWNER", "OBJECT_NAME", "OBJECT_ALIAS",
                "COST", "CARDINALITY", "BYTES", "CPU_COST", "IO_COST", "TIME", "ACCESS_PREDICATES", "FILTER_PREDICATES",
                "PARTITION_START", "PARTITION_STOP", "TEMP_SPACE", "POSITION"}, new String[][] {
                    {"0", null, "SELECT STATEMENT", null, null, null, null, "1210", "42", "4200", null, null, "1", null, null,
                        null, null, null, "1210"},
                    {"1", "0", "HASH JOIN", null, null, null, null, "1210", "42", "4200", null, null, "1",
                        "\"E\".\"START_NODE\"=\"N\".\"ID\"", null, null, null, "5242880", "1"},
                    {"2", "1", "TABLE ACCESS", "BY INDEX ROWID", "DEMO", "NETWORK_NODES", "N@SEL$1", "5", "500", "20000", null,
                        null, "1", null, null, null, null, null, "1"},
                    {"3", "2", "INDEX", "RANGE SCAN", "DEMO", "NODES_PK", "N@SEL$1", "2", "500", null, null, null, "1",
                        "\"N\".\"ID\">10", null, null, null, null, "1"},
                    {"4", "1", "TABLE ACCESS", "FULL", "DEMO", "NETWORK_EDGES", "E@SEL$1", "1195", "250000", "9000000", null,
                        null, "1", null, "\"E\".\"LENGTH_METERS\">100", null, null, null, "2"}});
        }
        if (u.contains("W.BLOCKING_SESSION IS NOT NULL")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J"}, new String[][] {
                {"44", "ALDI", "125", "enq: TX - row lock contention", "7abc123def456", "31", "1207", "DEMO", "INACTIVE",
                    "sqlplus.exe"}});
        }
        if (u.contains("FROM V$SESSION S WHERE")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N"}, new String[][] {
                {"17", "5521", "DEMO", "ACTIVE", "dan", "NIENDORF-PC", "OracleDeveloper.exe", "Oracle_Developer",
                    "2026-12-09 04:10:00", "9xyz", null, null, null, "0"},
                {"44", "811", "ALDI", "ACTIVE", "dan", "NIENDORF-PC", "sqldeveloper64W.exe", null, "2026-12-09 03:55:10",
                    "7abc123def456", "enq: TX - row lock contention", "31", "125", "125"},
                {"31", "1207", "DEMO", "INACTIVE", "dan", "NIENDORF-PC", "sqlplus.exe", null, "2026-12-09 03:50:00", null,
                    null, null, null, "410"}});
        }
        if (u.contains("'OS_USER'")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N"}, new String[][] {
                {"17", null, "DEMO", "ACTIVE", "dan", "NIENDORF-PC", null, "Oracle_Developer", null, null, null, null, null,
                    null}});
        }
        if (u.contains("DBA_TABLESPACE_USAGE_METRICS")) {
            return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {
                {"USERS", "PERMANENT", "26650", "32768", "81.3"}, {"SYSTEM", "PERMANENT", "1240", "32768", "3.8"},
                {"TEMP", "TEMPORARY", "12", "32768", ".1"}});
        }
        if (u.contains("FROM USER_SEGMENTS GROUP BY")) {
            return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {{"USERS", null, "412", null, null}});
        }
        if (u.contains("FROM DBA_SEGMENTS")) {
            return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {
                {"DEMO", "NETWORK_EDGES", "TABLE", "USERS", "310.5"}, {"ALDI", "FILIALEN", "TABLE", "USERS", "88"}});
        }
        if (u.contains("FROM USER_SEGMENTS ORDER BY")) {
            return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {
                {"DEMO", "NETWORK_EDGES", "TABLE", "USERS", "310.5"}});
        }
        if (u.contains("STATUS = 'INVALID'") && u.contains("LAST_DDL_TIME")) {
            String[][] rows = u.contains("DBA_OBJECTS") ? new String[][] {
                {"ALDI", "VIEW", "V_ALT", "2026-11-30 09:00:00"}, {"DEMO", "PACKAGE BODY", "ALT_PKG", "2026-12-01 10:00:00"}}
                : new String[][] {{"DEMO", "PACKAGE BODY", "ALT_PKG", "2026-12-01 10:00:00"}};
            return named(new String[] {"A", "B", "C", "D"}, rows);
        }
        if (u.contains("SQL_FULLTEXT")) {
            return named(new String[] {"A"}, new String[][] {
                {"SELECT e.*, n.name\nFROM network_edges e JOIN network_nodes n ON n.id = e.start_node\nWHERE e.length_meters > 100"}});
        }
        if (u.contains("FROM V$SQLAREA")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K"}, new String[][] {
                {"7abc123def456", "ALDI", "12", "48.2", "41.9", "4.017", "981234", "5120", "3000", "2026-12-09 04:30:00",
                    "SELECT e.*, n.name FROM network_edges e JOIN network_nodes n"},
                {"9xyz", "DEMO", "340", "3.1", "2.2", ".009", "12000", "40", "340", "2026-12-09 04:41:00",
                    "SELECT * FROM dual"}});
        }
        if (u.contains("ALL_USERS")) {
            return named(new String[] {"USERNAME", "ORACLE_MAINTAINED"}, new String[][] {
                {"COLOR_ADMIN", "N"}, {"DEMO", "N"}, {"OGP", "N"}, {"MDSYS", "Y"}, {"SYS", "Y"}});
        }
        if (u.contains("ALL_ERRORS")) {
            if (lastCreate != null && lastCreate.toUpperCase(Locale.ROOT).contains("FEHLER")) {
                return named(new String[] {"LINE", "POSITION", "TEXT"}, new String[][] {
                    {"3", "5", "PLS-00201: Bezeichner 'FEHLER' muss deklariert werden"},
                    {"3", "5", "PL/SQL: Statement ignored"}});
            }
            return named(new String[] {"LINE", "POSITION", "TEXT"}, new String[0][]);
        }
        if (u.contains("ALL_SOURCE")) {
            if (u.contains("'PACKAGE BODY'") && u.contains("'ALT_PKG'")) {
                return named(new String[] {"TEXT"}, new String[0][]);
            }
            if (u.contains("'PACKAGE BODY'")) {
                return named(new String[] {"TEXT"}, new String[][] {{"PACKAGE BODY ogp_api AS\n"},
                    {"  PROCEDURE sync IS\n"}, {"  BEGIN\n"}, {"    NULL;\n"}, {"  END sync;\n"}, {"END ogp_api;\n"}});
            }
            if (u.contains("'PACKAGE'")) {
                return named(new String[] {"TEXT"}, new String[][] {{"PACKAGE ogp_api AS\n"},
                    {"  PROCEDURE sync;\n"}, {"END ogp_api;\n"}});
            }
            return named(new String[] {"TEXT"}, new String[][] {{"PROCEDURE p_sync IS\n"}, {"BEGIN\n"},
                {"  NULL;\n"}, {"END p_sync;\n"}});
        }
        if (u.contains("DBMS_METADATA")) {
            return named(new String[] {"DDL"}, new String[][] {{"\n  CREATE TABLE \"OGP\".\"NETWORK_EDGES\"\n"
                + "   (\"EDGE_ID\" NUMBER NOT NULL ENABLE,\n    \"STREET_NAME\" VARCHAR2(120),\n"
                + "    \"GEOMETRY\" \"MDSYS\".\"SDO_GEOMETRY\")"}});
        }
        if (u.startsWith("SELECT COLUMN_NAME FROM ALL_TAB_COLUMNS")) {
            return named(new String[] {"COLUMN_NAME"}, new String[][] {{"GEOMETRY"}});
        }
        if (u.contains("ALL_TAB_COLUMNS") && u.contains("ALL_COL_COMMENTS")) {
            return named(new String[] {"Nr", "Spalte", "Typ", "NULL erlaubt", "Kommentar", "Vorgabe"}, new String[][] {
                {"1", "EDGE_ID", "NUMBER", "nein", "Schlüssel der Kante", null},
                {"2", "STREET_NAME", "VARCHAR2(120)", "ja", null, null},
                {"3", "LENGTH_METERS", "NUMBER(10,2)", "ja", null, "0"},
                {"4", "GEOMETRY", "SDO_GEOMETRY", "ja", "Linie in SRID 8307", null}});
        }
        if (u.contains("ALL_CONSTRAINTS")) {
            return named(new String[] {"Constraint", "Art", "Spalten", "Verweist auf", "Status", "Bedingung"},
                    new String[][] {{"PK_NETWORK_EDGES", "Primärschlüssel", "EDGE_ID", null, "ENABLED", null}});
        }
        if (u.contains("ALL_INDEXES")) {
            return named(new String[] {"Index", "Art", "Eindeutig", "Spalten", "Indextyp", "Status", "Domain-Status"},
                    new String[][] {{"PK_NETWORK_EDGES", "NORMAL", "UNIQUE", "EDGE_ID", null, "VALID", null},
                        {"SX_NETWORK_EDGES", "DOMAIN", "NONUNIQUE", "GEOMETRY", "MDSYS.SPATIAL_INDEX_V2", "VALID", "VALID"}});
        }
        if (u.contains("ALL_OBJECTS")) {
            if (u.contains("IN ('TABLE','VIEW')")) {
                return named(new String[] {"OBJECT_NAME"}, new String[][] {{"NETWORK_EDGES"}, {"NETWORK_NODES"},
                    {"FAHRPLAN"}, {"V_TEMPO30"}});
            }
            String[] cols = {"OBJECT_NAME", "STATUS", "SPATIAL"};
            if (u.contains("= 'TABLE'")) {
                return named(cols, new String[][] {{"FAHRPLAN", "VALID", "N"}, {"NETWORK_EDGES", "VALID", "J"},
                    {"NETWORK_NODES", "VALID", "J"}});
            }
            if (u.contains("= 'VIEW'")) {
                return named(cols, new String[][] {{"V_TEMPO30", "VALID", "N"}});
            }
            if (u.contains("= 'PACKAGE'")) {
                return named(cols, new String[][] {{"ALT_PKG", "INVALID", "N"}, {"OGP_API", "VALID", "N"}});
            }
            if (u.contains("= 'PROCEDURE'")) {
                return named(cols, new String[][] {{"P_SYNC", "VALID", "N"}});
            }
            return named(cols, new String[0][]);
        }
        return null;
    }

    /** Ergebnis mit n Zeilen der Demo-Spalten. */
    private ResultSet data(final int n, final String u) {
        final int[] row = {0};
        return proxy(ResultSet.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String name = m.getName();
                int r = row[0];
                if (name.equals("next")) {
                    if (row[0] >= n) {
                        return Boolean.FALSE;
                    }
                    row[0]++;
                    return Boolean.TRUE;
                }
                if (name.equals("getMetaData")) {
                    return meta(COLS, TYPES, TYPE_NAMES);
                }
                if (name.equals("getBigDecimal")) {
                    int c = (Integer) a[0];
                    return c == 1 ? new BigDecimal(r) : new BigDecimal((r * 137 % 1900) + 60).movePointLeft(1);
                }
                if (name.equals("getString")) {
                    return STREETS[(r - 1) % STREETS.length];
                }
                if (name.equals("getTimestamp")) {
                    return Timestamp.valueOf("2026-07-" + String.format("%02d", 1 + (r % 28)) + " 00:00:00");
                }
                if (name.equals("getClob")) {
                    if (r % 3 == 0) {
                        return null;
                    }
                    final String text = "Abschnitt " + r + ", Tempo 30";
                    return proxy(Clob.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            if (m2.getName().equals("length")) {
                                return Long.valueOf(text.length());
                            }
                            if (m2.getName().equals("getSubString")) {
                                return text;
                            }
                            return fallback(m2);
                        }
                    });
                }
                if (name.equals("getObject")) {
                    return geometry(r, u);
                }
                return fallback(m);
            }
        });
    }

    private static double r6(double v) {
        return Math.round(v * 1e6) / 1e6;
    }

    /**
     * Die Geometrie der Demo-Zeile r (ab 1). Der Tabellenname in der Abfrage
     * wählt die Art: NODES Punkte, FLAECHEN Polygone (jedes dritte mit Loch),
     * UTM Linien in SRID 25832, LOKAL Punkte ohne SRID, sonst Linien in 8307.
     * Mit OHNE im Namen hat jede zweite Zeile keine Geometrie.
     */
    public static Struct geometry(int r, String u) {
        if (u.contains("OHNE") && r % 2 == 0) {
            return null;
        }
        if (u.contains("NODES")) {
            return sdo(2001, 8307, new double[] {r6(10.80 + 0.01 * r), r6(54.00 + 0.005 * r)}, null, null);
        }
        if (u.contains("LOKAL")) {
            return sdo(2001, null, new double[] {r * 10, r * 5}, null, null);
        }
        if (u.contains("UTM")) {
            double x = 600000 + 100.0 * r;
            double y = 5980000 + 50.0 * r;
            return sdo(2002, 25832, null, new int[] {1, 2, 1}, new double[] {x, y, x + 40, y + 20, x + 80, y});
        }
        if (u.contains("FLAECHEN")) {
            double x = r6(10.80 + 0.02 * r);
            double y = 54.00;
            double[] outer = {x, y, r6(x + 0.01), y, r6(x + 0.01), r6(y + 0.01), x, r6(y + 0.01), x, y};
            if (r % 3 != 0) {
                return sdo(2003, 8307, null, new int[] {1, 1003, 1}, outer);
            }
            double[] ord = new double[20];
            System.arraycopy(outer, 0, ord, 0, 10);
            double[] hole = {r6(x + 0.003), r6(y + 0.003), r6(x + 0.003), r6(y + 0.007), r6(x + 0.007), r6(y + 0.007),
                r6(x + 0.007), r6(y + 0.003), r6(x + 0.003), r6(y + 0.003)};
            System.arraycopy(hole, 0, ord, 10, 10);
            return sdo(2003, 8307, null, new int[] {1, 1003, 1, 11, 2003, 1}, ord);
        }
        double lon = r6(10.80 + 0.004 * r);
        double lat = r6(54.00 + 0.002 * (r % 7));
        return sdo(2002, 8307, null, new int[] {1, 2, 1},
                new double[] {lon, lat, r6(lon + 0.002), r6(lat + 0.001), r6(lon + 0.004), lat});
    }

    private static java.sql.Array array(final Object[] values) {
        return proxy(java.sql.Array.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                return m.getName().equals("getArray") ? values : fallback(m);
            }
        });
    }

    private static Struct struct(final String type, final Object[] attributes) {
        return proxy(Struct.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                if (m.getName().equals("getAttributes")) {
                    return attributes;
                }
                return m.getName().equals("getSQLTypeName") ? type : fallback(m);
            }
        });
    }

    /**
     * Eine SDO_GEOMETRY, wie JDBC sie liefert: Struct mit GTYPE, SRID, POINT,
     * ELEM_INFO und ORDINATES; Zahlen als BigDecimal wie beim Oracle-Treiber.
     */
    public static Struct sdo(int gtype, Integer srid, double[] point, int[] info, double[] ord) {
        Object pt = null;
        if (point != null) {
            pt = struct("MDSYS.SDO_POINT_TYPE", new Object[] {BigDecimal.valueOf(point[0]), BigDecimal.valueOf(point[1]),
                point.length > 2 ? BigDecimal.valueOf(point[2]) : null});
        }
        Object[] i = null;
        if (info != null) {
            i = new Object[info.length];
            for (int k = 0; k < info.length; k++) {
                i[k] = BigDecimal.valueOf(info[k]);
            }
        }
        Object[] o = null;
        if (ord != null) {
            o = new Object[ord.length];
            for (int k = 0; k < ord.length; k++) {
                o[k] = BigDecimal.valueOf(ord[k]);
            }
        }
        return struct("MDSYS.SDO_GEOMETRY", new Object[] {BigDecimal.valueOf(gtype),
            srid == null ? null : BigDecimal.valueOf(srid.intValue()), pt, i == null ? null : array(i),
            o == null ? null : array(o)});
    }

    /** Ergebnis aus festen Textzeilen (Umgebung, Plan). */
    private ResultSet rows(final String[][] rows) {
        String[] names = new String[rows[0].length];
        for (int i = 0; i < names.length; i++) {
            names[i] = "C" + (i + 1);
        }
        return named(names, rows);
    }

    /** Ergebnis aus festen Textzeilen mit Spaltennamen. */
    private ResultSet named(final String[] names, final String[][] rows) {
        final int[] row = {-1};
        final int cols = names.length;
        final int[] types = new int[cols];
        final String[] typeNames = new String[cols];
        for (int i = 0; i < cols; i++) {
            types[i] = Types.VARCHAR;
            typeNames[i] = "VARCHAR2";
        }
        return proxy(ResultSet.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                if (m.getName().equals("next")) {
                    return Boolean.valueOf(++row[0] < rows.length);
                }
                if (m.getName().equals("getString")) {
                    return rows[row[0]][(Integer) a[0] - 1];
                }
                if (m.getName().equals("getMetaData")) {
                    return meta(names, types, typeNames);
                }
                return fallback(m);
            }
        });
    }

    private static ResultSetMetaData meta(final String[] names, final int[] types, final String[] typeNames) {
        return proxy(ResultSetMetaData.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String n = m.getName();
                if (n.equals("getColumnCount")) {
                    return Integer.valueOf(names.length);
                }
                if (n.equals("getColumnLabel") || n.equals("getColumnName")) {
                    return names[(Integer) a[0] - 1];
                }
                if (n.equals("getColumnType")) {
                    return Integer.valueOf(types[(Integer) a[0] - 1]);
                }
                if (n.equals("getColumnTypeName")) {
                    return typeNames[(Integer) a[0] - 1];
                }
                return fallback(m);
            }
        });
    }

    /** DBMS_OUTPUT.ENABLE und GET_LINE. */
    private CallableStatement call(final String sql) {
        final String[] line = new String[1];
        final int[] status = {1};
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String n = m.getName();
                if (n.equals("execute")) {
                    if (sql.contains("GET_LINE")) {
                        line[0] = dbmsLines.poll();
                        status[0] = line[0] == null ? 1 : 0;
                    }
                    return Boolean.FALSE;
                }
                if (n.equals("getString")) {
                    return line[0];
                }
                if (n.equals("getInt")) {
                    return Integer.valueOf(status[0]);
                }
                return fallback(m);
            }
        });
    }
}
