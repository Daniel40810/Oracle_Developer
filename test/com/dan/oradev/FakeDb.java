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
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    /** So lange braucht jede Zeile eines Ergebnisses; für Abbrüche mitten im Lesen. */
    public volatile int rowMillis;
    /** Ob der angemeldete Benutzer die V$- und DBA-Sichten lesen darf. */
    public boolean dba = true;
    /** Ob Oracle Spatial da ist: ohne es fehlen die Sichten {@code *_SDO_INDEX_INFO} (ORA-00942). */
    public boolean spatial = true;
    /**
     * Ob DEMO Objekte von Oracle Text hat (Phase 21): zwei Text-Indizes
     * (EDGES_TEXT_IX auf NETWORK_EDGES, lokal partitioniert FUNK_IX auf
     * FUNKSPRUCH mit Hilfstabellen DR$FUNK_IX#0001$X wie in 21c), zwei Präferenzen, eine Section Group, eine Stoppliste,
     * ein Thesaurus. Ohne sie zählt die Abfrage nach Oracle Text nur Nullen.
     */
    public boolean text;
    /**
     * Phase 28: Klassifikation, Clustering und Entitäten wie in CTX_DEMO –
     * MELDUNG_IX (Fremdschlüssel auf KATEGORIE), KLASSE_SVM_IX (Modell als BLOB),
     * CLUSTER_DOK/CLUSTER_GRUPPE und zwei Extraktions-Policies. Ohne den Schalter
     * gibt es nichts davon (die Tests der früheren Phasen bleiben unverändert).
     */
    public boolean learn;
    /** Ob die CTX-Sichten fehlen (ORA-00942); dann zählen nur die Text-Indizes aus ALL_INDEXES. */
    public boolean textViewsMissing;
    /** Belegung von USERS in Prozent; ein Test lässt sie zwischen zwei Auffrischungen steigen. */
    public volatile String usersPercent = "81.3";
    /** Weitere Zeilen bei „Größte Objekte“: ein Index und die Indextabelle eines räumlichen Index. */
    public boolean moreSegments;
    /** Weitere Sitzungen, die zwischen zwei Auffrischungen dazukommen (alle aktiv). */
    public volatile int extraSessions;
    /** Ob NETWORK_EDGES Optimizer-Statistik hat (Spaltenprofil, Phase 16). */
    public boolean profileStats = true;
    /** Ob die Statistik von NETWORK_EDGES als veraltet gilt. */
    public boolean profileStale;
    /** Schema-Profil (Phase 17): so viele weitere Tabellen T_001 … (alle aktuell, je mehr Zeilen). */
    public int extraTables;
    /** Zahl der Abfragen des Spaltenprofils, die gezählt haben („genau zählen“ und Einzelheiten). */
    public int profileCounts;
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

    /** Die eine Methode des Oracle-Treibers, die das Programm zum Anlegen von Zahlenfeldern braucht. */
    public interface OracleArrays {
        java.sql.Array createOracleArray(String type, Object elements) throws SQLException;
    }

    public Connection connection() {
        return (Connection) Proxy.newProxyInstance(FakeDb.class.getClassLoader(), new Class<?>[] {Connection.class, OracleArrays.class},
                new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.equals("createStatement")) {
                    return statement();
                }
                if (n.equals("createOracleArray")) {
                    final Object elements = a[1];
                    final String type = (String) a[0];
                    return proxy(java.sql.Array.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            return m2.getName().equals("getArray") ? elements : m2.getName().equals("getBaseTypeName") ? type
                                    : fallback(m2);
                        }
                    });
                }
                if (n.equals("createStruct")) {
                    return struct((String) a[0], (Object[]) a[1]);
                }
                if (n.equals("setSavepoint")) {
                    savepointAt = vectorRows.size();
                    return proxy(java.sql.Savepoint.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            return fallback(m2);
                        }
                    });
                }
                if (n.equals("rollback") && a != null && a.length == 1) {
                    savepointRollbacks++;
                    synchronized (vectorRows) {
                        while (vectorRows.size() > savepointAt) {
                            vectorRows.remove(vectorRows.size() - 1);
                        }
                    }
                    vectorMetadata = false;
                    return null;
                }
                if (n.equals("prepareStatement") && ((String) a[0]).startsWith("INSERT INTO ") && ((String) a[0]).contains("VALUES (")
                        && ((String) a[0]).contains("?")) {
                    return vectorInsert((String) a[0]);
                }
                if (n.equals("prepareCall")) {
                    return call((String) a[0]);
                }
                if (n.equals("createBlob")) {
                    return tempBlob();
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
        final Map<Integer, Object> mine = new java.util.TreeMap<Integer, Object>();
        return proxy(java.sql.PreparedStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer
                        && !n.equals("setFetchSize") && !n.equals("setMaxRows")) {
                    synchronized (binds) {
                        binds.add(a[0] + "=" + (n.equals("setNull") ? "NULL" : a[1].getClass().getSimpleName() + ":" + a[1]));
                    }
                    mine.put((Integer) a[0], n.equals("setNull") ? null : a[1]);
                    return null;
                }
                try {
                    if ((n.equals("execute") || n.equals("executeQuery")) && (a == null || a.length == 0)) {
                        if (sql.contains("AS MDSYS.SDO_GEORASTER")) {
                            // der zweite Weg zum Verweis eines GeoRaster: wie beim Treiber ohne Typzuordnung
                            throw new SQLException("ORA-00932: Inkonsistente Datentypen: MDSYS.SDO_GEORASTER erwartet", "42000", 932);
                        }
                        currentBinds = new ArrayList<Object>(mine.values());
                        return n.equals("execute") ? inner.execute(sql) : inner.executeQuery(sql);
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
                        noteRasterTable(u);
                        noteVectorTable(u);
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

    // ------------------------------------------------------------------ Diagramm (Phase 12)

    private static final Pattern CHART = Pattern.compile(
            "(?s)^SELECT (.+?) AS K(?:, (.+?) AS K2)?(?:, (.+?) AS K3)?((?:, .+? AS V\\d+)+)\n  FROM \\(\n(.*)\n\\) DIAGRAMM_Q(?:\n GROUP BY (.+))?$");
    private static final Pattern CHART_VALUE = Pattern.compile("(SUM|COUNT|AVG|MIN|MAX)\\((\\*|DIAGRAMM_Q\\.\"(\\w+)\")\\) AS V\\d+");

    /** So oft hat die Diagramm-Ansicht die Datenbank verdichten lassen. */
    public volatile int chartQueries;

    private static BigDecimal demoNumber(String column, int r) {
        return "ID".equals(column) ? new BigDecimal(r) : new BigDecimal((r * 137 % 1900) + 60).movePointLeft(1);
    }

    private static final Pattern CHART_RANGE = Pattern.compile("(?s)^SELECT MIN\\(DIAGRAMM_Q\\.\"(\\w+)\"\\), MAX\\(DIAGRAMM_Q\\.\"\\w+\"\\),"
            + " COUNT\\(DIAGRAMM_Q\\.\"\\w+\"\\), COUNT\\(\\*\\), AVG\\(DIAGRAMM_Q\\.\"\\w+\"\\)\n  FROM \\(\n(.*)\n\\) DIAGRAMM_Q$");
    private static final Pattern CHART_HIST = Pattern.compile("(?s)^SELECT FLOOR\\(\\(DIAGRAMM_Q\\.\"(\\w+)\" - \\(?(-?[\\d.]+)\\)?\\) / ([\\d.]+)\\)"
            + " AS K, COUNT\\(\\*\\) AS V1\n  FROM \\(\n(.*)\n\\) DIAGRAMM_Q\n WHERE DIAGRAMM_Q\\.\"\\w+\" IS NOT NULL\n GROUP BY FLOOR.*$");

    private int demoRows(String inner) throws SQLException {
        // wie Oracle bei zwei gleichnamigen Spalten in der Unterabfrage
        if (inner.toUpperCase(Locale.ROOT).contains("DOPPELT")) {
            throw new SQLException("ORA-00918: Spalte nicht eindeutig definiert", "42000", 918);
        }
        Matcher g = GEN.matcher(inner);
        return g.find() ? Integer.parseInt(g.group(1)) : defaultRows;
    }

    /** Wertebereich und Klassenzählung eines Histogramms über die Demo-Zeilen (Phase 13). */
    private ResultSet histogramAnswer(String sql) throws SQLException {
        Matcher range = CHART_RANGE.matcher(sql);
        if (range.matches()) {
            chartQueries++;
            int n = demoRows(range.group(2));
            if (range.group(2).toUpperCase(Locale.ROOT).contains("OHNEWERT")) {
                // eine Spalte, die in der Datenbank nur NULL enthält
                return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {{null, null, "0", String.valueOf(n), null}});
            }
            BigDecimal min = null;
            BigDecimal max = null;
            BigDecimal sum = BigDecimal.ZERO;
            for (int r = 1; r <= n; r++) {
                BigDecimal v = demoNumber(range.group(1), r);
                min = min == null ? v : min.min(v);
                max = max == null ? v : max.max(v);
                sum = sum.add(v);
            }
            return named(new String[] {"A", "B", "C", "D", "E"}, new String[][] {{n == 0 ? null : min.toPlainString(),
                n == 0 ? null : max.toPlainString(), String.valueOf(n), String.valueOf(n),
                n == 0 ? null : sum.divide(new BigDecimal(n), 20, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}});
        }
        Matcher hist = CHART_HIST.matcher(sql);
        if (!hist.matches()) {
            return null;
        }
        chartQueries++;
        int n = demoRows(hist.group(4));
        BigDecimal lower = new BigDecimal(hist.group(2));
        BigDecimal step = new BigDecimal(hist.group(3));
        java.util.Map<Integer, int[]> counts = new java.util.TreeMap<Integer, int[]>();
        for (int r = 1; r <= n; r++) {
            int k = demoNumber(hist.group(1), r).subtract(lower).divide(step, 0, java.math.RoundingMode.FLOOR).intValue();
            int[] c = counts.get(Integer.valueOf(k));
            if (c == null) {
                c = new int[1];
                counts.put(Integer.valueOf(k), c);
            }
            c[0]++;
        }
        String[][] rows = new String[counts.size()][];
        int at = 0;
        for (java.util.Map.Entry<Integer, int[]> e : counts.entrySet()) {
            rows[at++] = new String[] {String.valueOf(e.getKey()), String.valueOf(e.getValue()[0])};
        }
        return named(new String[] {"K", "V1"}, rows);
    }

    /**
     * Beantwortet die verdichtende Abfrage der Diagramm-Ansicht: gruppiert die
     * Demo-Zeilen der inneren Abfrage so, wie Oracle es täte.
     */
    /** Der Schlüssel, den ein Gruppier-Ausdruck für eine Demo-Zeile ergibt. */
    private static String demoKey(String keyExpr, int r) {
        if (keyExpr.startsWith("'")) {
            return keyExpr.substring(1, keyExpr.length() - 1);
        }
        if (keyExpr.contains("\"STREET_NAME\"")) {
            return STREETS[(r - 1) % STREETS.length];
        }
        if (keyExpr.contains("\"ANGELEGT\"")) {
            return oracleDateKey(keyExpr, java.time.LocalDate.of(2026, 7, 1 + (r % 28)).atStartOfDay());
        }
        if (keyExpr.contains("\"ID\"")) {
            return String.valueOf(r);
        }
        return demoNumber("LENGTH_METERS", r).toPlainString();
    }

    /**
     * Wie Oracle die Ausdrücke der Zeitstufen (Phase 18) für einen Zeitpunkt
     * auswertet: TO_CHAR mit Formatmaske, TRUNC auf Stunde, Tag, Monat, Jahr
     * und die ISO-Woche (IW, IYYY); der Wochentag als Abstand zum Montag der
     * ISO-Woche, unabhängig von NLS_TERRITORY.
     */
    static String oracleDateKey(String expr, java.time.LocalDateTime t) {
        if (expr.contains("TRUNC(DIAGRAMM_Q") && expr.contains("'IW')")) {
            java.time.LocalDate d = t.toLocalDate();
            java.time.LocalDate monday = d.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            return String.valueOf(d.toEpochDay() - monday.toEpochDay() + 1);
        }
        if (expr.contains("'YYYY-MM-DD HH24:MI:SS'")) {
            return String.format("%04d-%02d-%02d %02d:%02d:%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth(), t.getHour(),
                    t.getMinute(), t.getSecond());
        }
        if (expr.contains("'YYYY-MM-DD HH24:MI'") && expr.contains("'HH24')")) {
            return String.format("%04d-%02d-%02d %02d:00", t.getYear(), t.getMonthValue(), t.getDayOfMonth(), t.getHour());
        }
        if (expr.contains("'YYYY-MM-DD'")) {
            return String.format("%04d-%02d-%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth());
        }
        if (expr.contains("'IYYY\"-W\"IW'")) {
            java.time.LocalDate d = t.toLocalDate();
            return String.format("%04d-W%02d", d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR),
                    d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        }
        if (expr.contains("'YYYY\"-Q\"Q'")) {
            return String.format("%04d-Q%d", t.getYear(), (t.getMonthValue() + 2) / 3);
        }
        if (expr.contains("'YYYY-MM'")) {
            return String.format("%04d-%02d", t.getYear(), t.getMonthValue());
        }
        if (expr.contains("'YYYY'")) {
            return String.format("%04d", t.getYear());
        }
        if (expr.contains("'MM'")) {
            return String.format("%02d", t.getMonthValue());
        }
        throw new IllegalArgumentException("Unbekannte Zeitstufe: " + expr);
    }

    private ResultSet chartAnswer(String sql) throws SQLException {
        ResultSet histogram = histogramAnswer(sql.trim());
        if (histogram != null) {
            return histogram;
        }
        Matcher m = CHART.matcher(sql.trim());
        if (!m.matches()) {
            throw new SQLException("ORA-00900: Ungültige SQL-Anweisung (Diagramm): " + sql, "42000", 900);
        }
        chartQueries++;
        String keyExpr = m.group(1);
        String key2Expr = m.group(2);
        String key3Expr = m.group(3);
        String inner = m.group(5);
        // wie Oracle bei zwei gleichnamigen Spalten in der Unterabfrage
        if (inner.toUpperCase(Locale.ROOT).contains("DOPPELT")) {
            throw new SQLException("ORA-00918: Spalte nicht eindeutig definiert", "42000", 918);
        }
        Matcher g = GEN.matcher(inner);
        int n = g.find() ? Integer.parseInt(g.group(1)) : defaultRows;
        List<String[]> values = new ArrayList<String[]>();
        Matcher v = CHART_VALUE.matcher(m.group(4));
        while (v.find()) {
            values.add(new String[] {v.group(1), v.group(3)});
        }
        java.util.Map<String, BigDecimal[][]> groups = new java.util.LinkedHashMap<String, BigDecimal[][]>();
        java.util.Map<String, int[]> counts = new java.util.LinkedHashMap<String, int[]>();
        // Kreuztabelle (Phase 14): Der zweite Schlüssel hängt mit einem Trennzeichen am ersten
        final String sep = "\u0001";
        for (int r = 1; r <= n; r++) {
            String key = demoKey(keyExpr, r) + (key2Expr == null ? "" : sep + demoKey(key2Expr, r))
                    + (key3Expr == null ? "" : sep + demoKey(key3Expr, r));
            BigDecimal[][] acc = groups.get(key);
            if (acc == null) {
                acc = new BigDecimal[values.size()][3];   // Summe, Minimum, Maximum
                groups.put(key, acc);
                counts.put(key, new int[1]);
            }
            counts.get(key)[0]++;
            for (int i = 0; i < values.size(); i++) {
                if (values.get(i)[1] == null) {
                    continue;
                }
                BigDecimal x = demoNumber(values.get(i)[1], r);
                acc[i][0] = acc[i][0] == null ? x : acc[i][0].add(x);
                acc[i][1] = acc[i][1] == null ? x : acc[i][1].min(x);
                acc[i][2] = acc[i][2] == null ? x : acc[i][2].max(x);
            }
        }
        int lead = 1 + (key2Expr == null ? 0 : 1) + (key3Expr == null ? 0 : 1);
        String[] names = new String[lead + values.size()];
        names[0] = "K";
        if (key2Expr != null) {
            names[1] = "K2";
        }
        if (key3Expr != null) {
            names[lead - 1] = "K3";
        }
        String[][] rows = new String[groups.size()][];
        int at = 0;
        for (java.util.Map.Entry<String, BigDecimal[][]> e : groups.entrySet()) {
            String[] row = new String[names.length];
            String[] parts = e.getKey().split(sep, -1);
            System.arraycopy(parts, 0, row, 0, lead);
            int count = counts.get(e.getKey())[0];
            for (int i = 0; i < values.size(); i++) {
                names[lead + i] = "V" + (i + 1);
                String f = values.get(i)[0];
                BigDecimal[] a = e.getValue()[i];
                BigDecimal out = "COUNT".equals(f) ? new BigDecimal(count) : "SUM".equals(f) ? a[0] : "MIN".equals(f) ? a[1]
                        : "MAX".equals(f) ? a[2] : a[0].divide(new BigDecimal(count), 20, java.math.RoundingMode.HALF_UP);
                // wie der Oracle-Treiber: ohne führende Null und ohne angehängte Nullen
                String text = out.stripTrailingZeros().toPlainString();
                row[lead + i] = text.startsWith("0.") ? text.substring(1) : text;
            }
            rows[at++] = row;
        }
        return named(names, rows);
    }

    // ------------------------------------------------------------------ Oracle Text (Phase 21)

    /** Wörter von EDGES_TEXT_IX (Straßennamen) und FUNK_IX (Funksprüche) mit ihrer Dokumentzahl. */
    private static final String[][] TEXT_WORDS_EDGES = {{"STRANDALLEE", "51"}, {"KURPROMENADE", "40"}, {"WOHLDSTRASSE", "35"},
        {"BERGSTRASSE", "31"}, {"POSTSTRASSE", "30"}, {"AM", "25"}, {"KURPARK", "25"}, {"HAFENSTRASSE", "20"}, {"WIESENWEG", "20"}};
    private static final String[][] TEXT_WORDS_FUNK = {{"SEENOT", "14"}, {"MAYDAY", "12"}, {"STURM", "9"}, {"SEESTRASSE", "3"}};

    /** Die Abfragen des Werkzeugs zu Oracle Text; {@code null}, wenn die Abfrage keine ist. */
    private ResultSet textAnswer(String u) throws SQLException {
        boolean demo = text && u.contains("'DEMO'");
        boolean edges = u.contains("EDGES_TEXT_IX");
        boolean funk = u.contains("FUNK_IX");
        if (u.startsWith("SELECT 'CTX_INDEX' AS ART")) {
            boolean union = u.contains("UNION ALL");
            if (union && textViewsMissing) {
                throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
            }
            String[][] rows = union
                    ? new String[][] {{"CTX_INDEX", "2"}, {"CTX_PREFERENCE", "2"}, {"CTX_SECTION_GROUP", "1"}, {"CTX_STOPLIST", "1"},
                        {"CTX_THESAURUS", "1"}, {"CTX_INDEX_SET", "0"}}
                    : new String[][] {{"CTX_INDEX", "2"}};
            if (union && u.contains("CTX_USER_EXTRACT_POLICIES")) {
                rows = Arrays.copyOf(rows, rows.length + 1);
                rows[rows.length - 1] = new String[] {"CTX_EXTRACT_POLICY", learn ? "2" : "0"};
            }
            if (!demo) {
                for (String[] r : rows) {
                    r[1] = "0";
                }
            }
            return named(new String[] {"ART", "ANZAHL"}, rows);
        }
        String[] tree = {"NAME", "STATUS", "SPATIAL", "HINWEIS"};
        if (u.startsWith("SELECT I.INDEX_NAME,") && u.contains("ITYP_OWNER = 'CTXSYS'")) {
            return named(tree, demo ? new String[][] {{"EDGES_TEXT_IX", "VALID", "N", "CONTEXT · NETWORK_EDGES"},
                {"FUNK_IX", "VALID", "N", "CONTEXT · FUNKSPRUCH · lokal"}} : new String[0][]);
        }
        boolean ownCtx = text && u.contains("FROM CTX_USER_");
        boolean mine = ownCtx || demo;
        if (u.startsWith("SELECT PRE_NAME, 'VALID'")) {
            return named(tree, mine ? new String[][] {{"DEMO_LEXER", "VALID", "N", "LEXER · BASIC_LEXER"},
                {"DEMO_WORTLISTE", "VALID", "N", "WORDLIST · BASIC_WORDLIST"}} : new String[0][]);
        }
        if (u.startsWith("SELECT SGP_NAME, 'VALID'")) {
            return named(tree, mine ? new String[][] {{"DEMO_ABSCHNITTE", "VALID", "N", "BASIC_SECTION_GROUP"}} : new String[0][]);
        }
        if (u.startsWith("SELECT SPL_NAME, 'VALID'")) {
            return named(tree, mine ? new String[][] {{"DEMO_STOPP", "VALID", "N", "BASIC_STOPLIST · 3 Wörter"}} : new String[0][]);
        }
        if (u.startsWith("SELECT THS_NAME, 'VALID'")) {
            return named(tree, mine ? new String[][] {{"KUESTE", "VALID", "N", null}} : new String[0][]);
        }
        if (u.startsWith("SELECT IXS_NAME, 'VALID'")) {
            return named(tree, new String[0][]);
        }
        if (u.startsWith("SELECT I.ITYP_OWNER, I.ITYP_NAME")) {
            String[] cols = {"ITYP_OWNER", "ITYP_NAME", "PARTITIONED", "TABLE_OWNER", "TABLE_NAME", "SPALTEN"};
            String[][] row = new String[0][];
            if (text && u.contains("'EDGES_TEXT_IX'")) {
                row = new String[][] {{"CTXSYS", "CONTEXT", "NO", "DEMO", "NETWORK_EDGES", "STREET_NAME"}};
            } else if (text && u.contains("'FUNK_IX'")) {
                row = new String[][] {{"CTXSYS", "CONTEXT", "YES", "DEMO", "FUNKSPRUCH", "TEXT"}};
            } else if (u.contains("'SX_NETWORK_EDGES'")) {
                row = new String[][] {{"MDSYS", "SPATIAL_INDEX_V2", "NO", "DEMO", "NETWORK_EDGES", "GEOMETRY"}};
            } else if (u.contains("'PK_NETWORK_EDGES'")) {
                row = new String[][] {{null, null, "NO", "DEMO", "NETWORK_EDGES", "EDGE_ID"}};
            }
            return named(cols, row);
        }
        if (u.startsWith("SELECT * FROM CTX_USER_INDEXES WHERE IDX_NAME")) {
            String[] cols = {"IDX_ID", "IDX_NAME", "IDX_TABLE_OWNER", "IDX_TABLE", "IDX_TEXT_NAME", "IDX_DOCID_COUNT", "IDX_STATUS",
                "IDX_TYPE", "IDX_SYNC_TYPE", "IDX_SYNC_INTERVAL"};
            return named(cols, !text ? new String[0][] : funk
                    ? new String[][] {{"1022", "FUNK_IX", "DEMO", "FUNKSPRUCH", "TEXT", "40", "INDEXED", "CONTEXT", "MANUAL", null}}
                    : new String[][] {{"1021", "EDGES_TEXT_IX", "DEMO", "NETWORK_EDGES", "STREET_NAME", "252", "INDEXED", "CONTEXT",
                        "ON COMMIT", null}});
        }
        if (u.startsWith("SELECT * FROM ALL_INDEXES WHERE OWNER")) {
            String[] cols = {"OWNER", "INDEX_NAME", "INDEX_TYPE", "TABLE_OWNER", "TABLE_NAME", "ITYP_OWNER", "ITYP_NAME", "STATUS",
                "DOMIDX_STATUS", "DOMIDX_OPSTATUS", "PARTITIONED"};
            return named(cols, new String[][] {{"DEMO", funk ? "FUNK_IX" : "EDGES_TEXT_IX", "DOMAIN", "DEMO",
                funk ? "FUNKSPRUCH" : "NETWORK_EDGES", "CTXSYS", "CONTEXT", "VALID", "VALID", "VALID", funk ? "YES" : "NO"}});
        }
        if (u.contains("FROM CTX_USER_INDEX_OBJECTS")) {
            return named(new String[] {"IXO_CLASS", "IXO_OBJECT"}, new String[][] {{"DATASTORE", "DIRECT_DATASTORE"},
                {"LEXER", "BASIC_LEXER"}, {"STOPLIST", "BASIC_STOPLIST"}, {"WORDLIST", "BASIC_WORDLIST"}});
        }
        if (u.contains("FROM CTX_USER_INDEX_VALUES")) {
            return named(new String[] {"IXV_CLASS", "IXV_OBJECT", "IXV_ATTRIBUTE", "IXV_VALUE"}, new String[][] {
                {"LEXER", "BASIC_LEXER", "COMPOSITE", "GERMAN"}, {"LEXER", "BASIC_LEXER", "MIXED_CASE", "NO"},
                {"WORDLIST", "BASIC_WORDLIST", "STEMMER", "GERMAN"}});
        }
        if (u.startsWith("SELECT TABLE_NAME FROM ALL_TABLES WHERE OWNER") && u.contains("REGEXP_LIKE")) {
            List<String[]> rows = new ArrayList<String[]>();
            if (text && edges) {
                for (String x : new String[] {"C", "I", "K", "N", "R", "U"}) {
                    rows.add(new String[] {"DR$EDGES_TEXT_IX$" + x});
                }
            } else if (text && funk) {
                for (String p : new String[] {"0001", "0002"}) {
                    for (String x : new String[] {"C", "I", "K", "N", "R", "U"}) {
                        rows.add(new String[] {"DR$FUNK_IX#" + p + "$" + x});   // Namen wie in 21c
                    }
                }
            }
            return named(new String[] {"TABLE_NAME"}, rows.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT COLUMN_NAME FROM ALL_TAB_COLUMNS WHERE OWNER") && u.contains("TABLE_NAME = 'DR")) {
            String[][] cols = u.contains("$I'") ? new String[][] {{"TOKEN_TEXT"}, {"TOKEN_TYPE"}, {"TOKEN_FIRST"}, {"TOKEN_LAST"},
                {"TOKEN_COUNT"}, {"TOKEN_INFO"}} : new String[][] {{"DML_ID"}, {"DML_RID"}, {"DML_OP"}};
            return named(new String[] {"COLUMN_NAME"}, cols);
        }
        if (u.contains("SUM(TOKEN_COUNT) AS \"DOKUMENTE\"")) {
            Matcher like = Pattern.compile("TOKEN_TEXT LIKE '([^']*)%'").matcher(u);
            String prefix = like.find() ? like.group(1).replace("\\", "") : "";
            Matcher fetch = Pattern.compile("FETCH FIRST (\\d+) ROWS").matcher(u);
            int max = fetch.find() ? Integer.parseInt(fetch.group(1)) : 1000;
            List<String[]> rows = new ArrayList<String[]>();
            for (String[] w : u.contains("FUNK_IX#") ? TEXT_WORDS_FUNK : TEXT_WORDS_EDGES) {
                if (w[0].startsWith(prefix) && rows.size() < max) {
                    rows.add(w.clone());
                }
            }
            return named(new String[] {"Wort", "Dokumente"}, rows.toArray(new String[0][]));
        }
        if (u.contains("FROM CTX_USER_PENDING WHERE PND_INDEX_NAME")) {
            return named(new String[] {"PARTITION", "ZEILE", "SEIT"}, text && funk ? new String[][] {
                {"P2", "AAAR1FAAMAAAAJTAAA", "2026-12-13 10:00:00"}, {"P2", "AAAR1FAAMAAAAJTAAB", "2026-12-13 10:00:05"}}
                : new String[0][]);
        }
        if (u.startsWith("SELECT COUNT(*) FROM \"DEMO\".\"DR")) {
            return named(new String[] {"ANZAHL"}, new String[][] {{u.contains("DR$FUNK_IX#0002$C") ? "2" : "0"}});
        }
        if (u.contains("FROM CTX_USER_INDEX_ERRORS WHERE ERR_INDEX_NAME")) {
            return named(new String[] {"ZEIT", "SCHLUESSEL", "TEXT"}, text && funk ? new String[][] {
                {"2026-12-13 09:30:00", "AAAR1FAAMAAAAJTAAC", "DRG-11513: Dokument nicht lesbar"}} : new String[0][]);
        }
        if (u.startsWith("SELECT PARTITION_NAME FROM ALL_IND_PARTITIONS") && !u.contains("INDEX_NAME = ?")) {
            // mit Bindewerten fragt die Werkbank: dort antwortet benchAnswer
            return named(new String[] {"PARTITION_NAME"}, text && funk ? new String[][] {{"P1"}, {"P2"}} : new String[0][]);
        }
        if (u.contains("FROM ALL_IND_PARTITIONS") && u.contains("AS \"PARTITION\"")) {
            return named(new String[] {"Partition", "Position", "Status", "Domain-Status", "Parameter"}, text && funk
                    ? new String[][] {{"P1", "1", "USABLE", "VALID", null}, {"P2", "2", "USABLE", "VALID", null}} : new String[0][]);
        }
        if (u.contains("FROM CTX_USER_PREFERENCE_VALUES") || u.contains("FROM CTX_PREFERENCE_VALUES")) {
            String[][] rows = u.contains("'DEMO_LEXER'") ? new String[][] {{"COMPOSITE", "GERMAN"}, {"MIXED_CASE", "NO"}}
                    : u.contains("'DEMO_WORTLISTE'") ? new String[][] {{"FUZZY_MATCH", "GERMAN"}, {"STEMMER", "GERMAN"}}
                    : new String[0][];
            return named(new String[] {"Attribut", "Wert"}, rows);
        }
        if (u.startsWith("SELECT PRE_CLASS, PRE_OBJECT FROM")) {
            String[][] rows = u.contains("'DEMO_LEXER'") ? new String[][] {{"LEXER", "BASIC_LEXER"}}
                    : u.contains("'DEMO_WORTLISTE'") ? new String[][] {{"WORDLIST", "BASIC_WORDLIST"}} : new String[0][];
            return named(new String[] {"PRE_CLASS", "PRE_OBJECT"}, rows);
        }
        if (u.contains("FROM CTX_USER_SECTIONS") || u.contains("FROM CTX_SECTIONS")) {
            return named(new String[] {"SEC_SECTION_GROUP", "SEC_TYPE", "SEC_ID", "SEC_NAME", "SEC_TAG", "SEC_VISIBLE"},
                    new String[][] {{"DEMO_ABSCHNITTE", "FIELD", "16", "TITEL", "titel", "Y"},
                        {"DEMO_ABSCHNITTE", "ZONE", "2", "ABSATZ", "absatz", "N"}});
        }
        if (u.contains("FROM CTX_USER_STOPWORDS") || u.contains("FROM CTX_STOPWORDS")) {
            return named(new String[] {"SPW_STOPLIST", "SPW_TYPE", "SPW_WORD", "SPW_LANGUAGE"}, new String[][] {
                {"DEMO_STOPP", "STOP_WORD", "der", null}, {"DEMO_STOPP", "STOP_WORD", "die", null},
                {"DEMO_STOPP", "STOP_WORD", "und", null}});
        }
        if (u.contains("FROM CTX_USER_THES_PHRASES") || u.contains("FROM CTX_THES_PHRASES")) {
            return named(new String[] {"THP_THESAURUS", "THP_PHRASE", "THP_QUALIFIER", "THP_SCOPE_NOTE"}, new String[][] {
                {"KUESTE", "KUTTER", null, null}, {"KUESTE", "LEUCHTFEUER", null, null}, {"KUESTE", "LEUCHTTURM", null, null},
                {"KUESTE", "SCHIFF", null, null}});
        }
        if (u.contains("FROM CTX_USER_INDEX_SET_INDEXES") || u.contains("FROM CTX_INDEX_SET_INDEXES")) {
            return named(new String[] {"IXX_INDEX_SET_NAME", "IXX_COLLIST"}, new String[0][]);
        }
        return null;
    }

    /**
     * Tabelle OBJEKTSPALTEN (Phase 21): ID, SDO_GEOMETRY und XMLType. Wie beim
     * Oracle-Treiber ohne xdb.jar verlangt getString auf den Objektspalten und
     * getObject auf XMLType die Klasse oracle.xdb.XMLType (NoClassDefFoundError).
     */
    private ResultSet objectColumns() {
        final String[] names = {"ID", "GEOMETRIE", "INHALT"};
        final int[] types = {Types.NUMERIC, Types.STRUCT, 2007};
        final String[] typeNames = {"NUMBER", "MDSYS.SDO_GEOMETRY", "SYS.XMLTYPE"};
        final int[] row = {-1};
        return proxy(ResultSet.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String n = m.getName();
                if (n.equals("next")) {
                    return Boolean.valueOf(++row[0] < 2);
                }
                if (n.equals("getMetaData")) {
                    return meta(names, types, typeNames);
                }
                if (n.equals("wasNull")) {
                    return Boolean.FALSE;
                }
                int col = a != null && a.length > 0 && a[0] instanceof Integer ? (Integer) a[0] : 0;
                if (col == 1 && (n.equals("getString") || n.equals("getBigDecimal") || n.equals("getObject"))) {
                    String v = String.valueOf(row[0] + 1);
                    return n.equals("getBigDecimal") ? new BigDecimal(v) : v;
                }
                if (col == 2 && n.equals("getObject")) {
                    return geometry(row[0] + 1, "");
                }
                if (col >= 2 && (n.equals("getString") || n.equals("getObject"))) {
                    throw new NoClassDefFoundError("oracle/xdb/XMLType");
                }
                return fallback(m);
            }
        });
    }

    // ------------------------------------------------------------------ Textsuche-Werkbank (Phase 22)

    /** EDGE_IDs, deren Zeile in der Werkbank-Suche keine Geometrie hat. */
    public final java.util.Set<String> noGeometryRows = new java.util.HashSet<String>();

    /** SDATA-Abschnitt, den RESULT_SET nicht zählen kann (je Abschnitt gemeldet), oder {@code null}. */
    public volatile String facetFailSection;

    /** Fehlermeldung, mit der RESULT_SET (Facetten) scheitert, oder {@code null}. */
    public volatile String facetError;

    /** Ob die Erklär-Tabelle CTX_ERKLAERUNG im eigenen Schema da ist. */
    public boolean explainTable = true;
    /** Bindewerte der zuletzt ausgeführten vorbereiteten Anweisung, nach ihrer Stelle. */
    private volatile List<Object> currentBinds = new ArrayList<Object>();

    /** Eine Zeile der kleinen Tabellen hinter den Text-Indizes der Werkbank. */
    private static Map<String, String> row(String... kv) {
        Map<String, String> m = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static final Map<String, List<Map<String, String>>> BENCH_TABLES = new java.util.HashMap<String, List<Map<String, String>>>();

    static {
        BENCH_TABLES.put("NETWORK_EDGES", Arrays.asList(
                row("EDGE_ID", "1", "STREET_NAME", "Strandallee", "LENGTH_METERS", "120.5"),
                row("EDGE_ID", "2", "STREET_NAME", "Strandallee", "LENGTH_METERS", "80"),
                row("EDGE_ID", "3", "STREET_NAME", "Strandallee", "LENGTH_METERS", "45.25"),
                row("EDGE_ID", "4", "STREET_NAME", "Hafenstraße", "LENGTH_METERS", "300"),
                row("EDGE_ID", "5", "STREET_NAME", "Hafenstraße", "LENGTH_METERS", "210"),
                row("EDGE_ID", "6", "STREET_NAME", "Kurpromenade", "LENGTH_METERS", "500"),
                row("EDGE_ID", "7", "STREET_NAME", "Am Kurpark", "LENGTH_METERS", "75"),
                row("EDGE_ID", "8", "STREET_NAME", "Strandweg", "LENGTH_METERS", "60")));
        BENCH_TABLES.put("FUNKSPRUCH", Arrays.asList(
                row("ID", "1", "GESENDET", "2024-03-01 10:00:00", "TEXT", "Mayday Mayday, Kutter in Seenot vor Büsum"),
                row("ID", "2", "GESENDET", "2025-07-12 08:30:00", "TEXT", "Seenot gemeldet, Rettungskreuzer läuft aus"),
                row("ID", "3", "GESENDET", "2026-01-05 21:15:00", "TEXT", "Sturm aus Nordwest, alle Boote in den Hafen")));
        BENCH_TABLES.put("SEEWETTER", Arrays.asList(
                row("ID", "1", "GEBIET", "Elbe", "TEXT", "Sturm aus Nordwest, Böen 9"),
                row("ID", "2", "GEBIET", "Elbe", "TEXT", "Sturm und Regen, See 4 Meter"),
                row("ID", "3", "GEBIET", "Weser", "TEXT", "Sturm abflauend"),
                row("ID", "4", "GEBIET", "Elbe", "TEXT", "Nebel, Sicht unter 1 Kilometer")));
        BENCH_TABLES.put("WARNREGEL", Arrays.asList(
                row("ID", "1", "NAME", "Sturmwarnung", "REGEL", "Sturm"),
                row("ID", "2", "NAME", "Nebelwarnung", "REGEL", "Nebel")));
        BENCH_TABLES.put("SCHIFF", Arrays.asList(
                row("ID", "1", "NAME", "Anna", "DATEN", "{\"heimathafen\":\"Husum\",\"art\":\"Kutter\"}"),
                row("ID", "2", "NAME", "Berta", "DATEN", "{\"heimathafen\":\"Husum\",\"art\":\"Ewer\"}"),
                row("ID", "3", "NAME", "Carla", "DATEN", "{\"heimathafen\":\"Kiel\",\"art\":\"Kutter\"}")));
        BENCH_TABLES.put("DOKU", Arrays.asList(
                row("ID", "1", "TITEL", "Fremdes Dokument", "INHALT", "Ein Leuchtturm im fremden Schema")));
        // Phase 28 (nur mit learn in der Liste der Indizes): Meldungen mit Kategorie, Gruppe und SCORE der Zuordnung
        BENCH_TABLES.put("MELDUNG", Arrays.asList(
                row("ID", "1", "KATEGORIE_SOLL", "1", "TEIL", "TRAIN", "KATEGORIE.NAME", "Seenot", "#CLUSTER", "2", "Score", "0.91",
                        "TEXT", "Die Fähre Uthlande meldet vor Cuxhaven Seenot und Wassereinbruch"),
                row("ID", "2", "KATEGORIE_SOLL", "1", "TEIL", "TRAIN", "KATEGORIE.NAME", "Seenot", "#CLUSTER", "2", "Score", "0.84",
                        "TEXT", "Seenot vor Helgoland, der Seenotkreuzer läuft aus"),
                row("ID", "3", "KATEGORIE_SOLL", "2", "TEIL", "TRAIN", "KATEGORIE.NAME", "Wetter", "#CLUSTER", "3", "Score", "0.77",
                        "TEXT", "Sturm aus Nordwest, Wind 9 vor Cuxhaven"),
                row("ID", "4", "KATEGORIE_SOLL", "2", "TEIL", "TEST", "KATEGORIE.NAME", "Wetter", "#CLUSTER", "3", "Score", "0.70",
                        "TEXT", "Sturm und Regen über Bremerhaven"),
                row("ID", "5", "KATEGORIE_SOLL", "3", "TEIL", "TRAIN", "KATEGORIE.NAME", "Hafen", "#CLUSTER", "4", "Score", "0.66",
                        "TEXT", "Die Fähre legt im Hafen von Helgoland an"),
                row("ID", "6", "KATEGORIE_SOLL", "1", "TEIL", "TEST", "KATEGORIE.NAME", "Seenot", "#CLUSTER", "2", "Score", "0.59",
                        "TEXT", "Kutter Möwe in Seenot, Rufzeichen DABC2"),
                row("ID", "7", "KATEGORIE_SOLL", "3", "TEIL", "TRAIN", "KATEGORIE.NAME", "Hafen", "#CLUSTER", "-1", "Score", "0",
                        "TEXT", "Leuchtturm frisch gestrichen")));
        BENCH_TABLES.put("KLASSE_SVM", Arrays.asList(
                row("ID", "1", "CAT_ID", "1", "TYPE", "0", "KATEGORIE.NAME", "Seenot", "RULE", "Seenot"),
                row("ID", "2", "CAT_ID", "2", "TYPE", "0", "KATEGORIE.NAME", "Wetter", "RULE", "Sturm"),
                row("ID", "3", "CAT_ID", "3", "TYPE", "0", "KATEGORIE.NAME", "Hafen", "RULE", "Hafen")));
        List<Map<String, String>> many = new ArrayList<Map<String, String>>();
        for (int i = 1; i <= 450; i++) {
            many.add(row("EDGE_ID", String.valueOf(1000 + i), "STREET_NAME", "Weg " + i, "LENGTH_METERS", String.valueOf(i)));
        }
        BENCH_TABLES.put("NETWORK_EDGES#ALLE", many);
        for (Map.Entry<String, List<Map<String, String>>> e : BENCH_TABLES.entrySet()) {
            for (Map<String, String> r : e.getValue()) {
                r.put("#T", e.getKey().replace("#ALLE", ""));
            }
        }
    }

    /** Text-Indizes der Werkbank: Besitzer, Name, Typ, Tabellenbesitzer, Tabelle, Spalte, partitioniert, JSON. */
    private static final String[][] BENCH_INDEXES = {
        {"DEMO", "EDGES_TEXT_IX", "CONTEXT", "DEMO", "NETWORK_EDGES", "STREET_NAME", "NO", "0"},
        {"DEMO", "FUNK_IX", "CONTEXT", "DEMO", "FUNKSPRUCH", "TEXT", "YES", "0"},
        {"DEMO", "REGEL_IX", "CTXRULE", "DEMO", "WARNREGEL", "REGEL", "NO", "0"},
        {"DEMO", "SCHIFF_JSON_IX", "CONTEXT_V2", "DEMO", "SCHIFF", "DATEN", "NO", "1"},
        {"DEMO", "WETTER_CAT_IX", "CTXCAT", "DEMO", "SEEWETTER", "TEXT", "NO", "0"},
        {"OGP", "FREMD_IX", "CONTEXT", "OGP", "DOKU", "INHALT", "NO", "0"}};

    private static final String[][] BENCH_COLUMNS = {
        {"NETWORK_EDGES", "EDGE_ID", "NUMBER", "22", "1"}, {"NETWORK_EDGES", "STREET_NAME", "VARCHAR2", "60", null},
        {"NETWORK_EDGES", "LENGTH_METERS", "NUMBER", "22", null}, {"NETWORK_EDGES", "ANGELEGT", "DATE", "7", null},
        {"NETWORK_EDGES", "GEOMETRY", "SDO_GEOMETRY", "1", null},
        {"FUNKSPRUCH", "ID", "NUMBER", "22", "1"}, {"FUNKSPRUCH", "GESENDET", "DATE", "7", null},
        {"FUNKSPRUCH", "TEXT", "CLOB", "4000", null},
        {"SEEWETTER", "ID", "NUMBER", "22", "1"}, {"SEEWETTER", "GEBIET", "VARCHAR2", "30", null},
        {"SEEWETTER", "TEXT", "VARCHAR2", "4000", null},
        {"WARNREGEL", "ID", "NUMBER", "22", "1"}, {"WARNREGEL", "NAME", "VARCHAR2", "60", null},
        {"WARNREGEL", "REGEL", "VARCHAR2", "4000", null},
        {"SCHIFF", "ID", "NUMBER", "22", "1"}, {"SCHIFF", "NAME", "VARCHAR2", "60", null}, {"SCHIFF", "DATEN", "CLOB", "4000", null},
        {"DOKU", "ID", "NUMBER", "22", "1"}, {"DOKU", "TITEL", "VARCHAR2", "100", null}, {"DOKU", "INHALT", "CLOB", "4000", null},
        {"MELDUNG", "ID", "NUMBER", "22", "1"}, {"MELDUNG", "KATEGORIE_SOLL", "NUMBER", "22", null},
        {"MELDUNG", "TEIL", "VARCHAR2", "5", null}, {"MELDUNG", "TEXT", "VARCHAR2", "1000", null},
        {"KLASSE_SVM", "CAT_ID", "NUMBER", "22", null}, {"KLASSE_SVM", "TYPE", "NUMBER", "22", null},
        {"KLASSE_SVM", "RULE", "BLOB", "4000", null}};

    /** Phase 28: Indizes, die es nur mit {@link #learn} gibt. */
    private static final String[][] LEARN_INDEXES = {
        {"DEMO", "MELDUNG_IX", "CONTEXT", "DEMO", "MELDUNG", "TEXT", "NO", "0"},
        {"DEMO", "KLASSE_SVM_IX", "CTXRULE", "DEMO", "KLASSE_SVM", "RULE", "NO", "0"}};

    /** Wörter einer Zeichenkette in Großschrift (ß bleibt). */
    private static List<String> benchWords(String s) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("[\\p{L}\\p{N}]+%?").matcher(s == null ? "" : s);
        while (m.find()) {
            out.add(m.group().toUpperCase(Locale.ROOT));
        }
        return out;
    }

    /** Ob ein Text zu einer Abfrage passt: jedes Wort der Abfrage (ohne Operatoren) steht im Text; „x%“ als Wortanfang. */
    private static boolean benchMatch(String text, String query) {
        query = query.replaceAll("(?i)\\b(INPATH|HASPATH)\\s*\\([^)]*\\)", " ");
        query = query.replaceAll("(?i)\\s+WITHIN\\s+\\S+", " ");
        query = query.replaceAll("(?i)SDATA\\s*\\((?:[^)']|'(?:[^']|'')*')*\\)", " ");
        List<String> doc = benchWords(text);
        boolean any = false;
        for (String q : benchWords(query)) {
            if (q.matches("AND|OR|NOT|ACCUM|NEAR|WITHIN|FUZZY|\\d+")) {
                continue;
            }
            any = true;
            boolean prefix = q.endsWith("%");
            String w = prefix ? q.substring(0, q.length() - 1) : q;
            boolean hit = false;
            for (String d : doc) {
                hit |= prefix ? d.startsWith(w) : d.equals(w);
            }
            if (!hit) {
                return false;
            }
        }
        return any;
    }

    /** Spalte hinter einem SDATA-Abschnitt der Stellvertreter-Indizes. */
    private static String sdataColumn(String section) {
        switch (section.toUpperCase(Locale.ROOT)) {
            case "LAENGE":
                return "LENGTH_METERS";
            case "NAME":
                return "STREET_NAME";
            default:
                return section.toUpperCase(Locale.ROOT);
        }
    }

    /** Ob eine Zeile alle SDATA-Bedingungen der Abfrage erfüllt. */
    private static boolean sdataOk(Map<String, String> r, String query) {
        Matcher m = Pattern.compile("(?i)SDATA\\s*\\(\\s*(\\w+)\\s*(>=|<=|<>|!=|=|<|>)\\s*('(?:[^']|'')*'|-?[\\d.]+)\\s*\\)")
                .matcher(query);
        while (m.find()) {
            String v = r.get(sdataColumn(m.group(1)));
            if (v == null) {
                return false;
            }
            String lit = m.group(3);
            int c;
            if (lit.startsWith("'")) {
                String x = lit.substring(1, lit.length() - 1).replace("''", "'");
                c = v.length() >= x.length() && x.matches("\\d{4}-\\d{2}-\\d{2}") ? v.substring(0, 10).compareTo(x) : v.compareTo(x);
            } else {
                c = new BigDecimal(v).compareTo(new BigDecimal(lit));
            }
            String op = m.group(2);
            boolean ok = op.equals("=") ? c == 0 : op.equals(">=") ? c >= 0 : op.equals("<=") ? c <= 0 : op.equals("<") ? c < 0
                    : op.equals(">") ? c > 0 : c != 0;
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /** Ob ein einzelnes Wort zu einem der Wörter der Abfrage passt. */
    private static boolean benchTerm(String word, String query) {
        String d = word.toUpperCase(Locale.ROOT);
        for (String q : benchWords(query)) {
            if (q.matches("AND|OR|NOT|ACCUM|NEAR|WITHIN|FUZZY|\\d+")) {
                continue;
            }
            boolean prefix = q.endsWith("%");
            String w = prefix ? q.substring(0, q.length() - 1) : q;
            if (prefix ? d.startsWith(w) : d.equals(w)) {
                return true;
            }
        }
        return false;
    }

    private static String benchTable(String u) {
        Matcher m = Pattern.compile("FROM \"[A-Z_]+\"\\.\"([A-Z_]+)\" T").matcher(u);
        return m.find() ? m.group(1) : null;
    }

    private static String textColumn(String table) {
        for (String[] ix : BENCH_INDEXES) {
            if (ix[4].equals(table)) {
                return ix[5];
            }
        }
        for (String[] ix : LEARN_INDEXES) {
            if (ix[4].equals(table)) {
                return ix[5];
            }
        }
        return null;
    }

    /** Zeilen, die eine Suche der Werkbank trifft, in der Reihenfolge des Scores. */
    private List<Map<String, String>> benchHits(String sql, String u) throws SQLException {
        String table = benchTable(u);
        List<Map<String, String>> rows = BENCH_TABLES.get(table);
        if (rows == null) {
            return null;
        }
        String col = textColumn(table);
        List<Object> b = currentBinds;
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        if (u.contains("D.CLUSTERID = ?")) {
            // Phase 28: Dokumente einer Gruppe nach SCORE
            String cluster = b.isEmpty() ? "" : String.valueOf(b.get(0));
            for (Map<String, String> r : rows) {
                if (cluster.equals(r.get("#CLUSTER"))) {
                    out.add(r);
                }
            }
            out.sort((x, y) -> y.get("Score").compareTo(x.get("Score")));
            return out;
        }
        if (u.contains("JSON_TEXTCONTAINS(")) {
            Matcher m = Pattern.compile("JSON_TEXTCONTAINS\\(T\\.\"[A-Z_]+\", '((?:[^']|'')*)', '((?:[^']|'')*)'\\)").matcher(sql.toUpperCase(Locale.ROOT));
            if (!m.find()) {
                return out;
            }
            String path = m.group(1).replace("$.", "").replace("$", "").toLowerCase(Locale.ROOT);
            String word = m.group(2).replace("''", "'");
            for (Map<String, String> r : rows) {
                String json = r.get(col);
                Matcher v = Pattern.compile("\"" + (path.isEmpty() ? "[a-z]+" : Pattern.quote(path)) + "\":\"([^\"]*)\"").matcher(json);
                boolean hit = false;
                while (v.find()) {
                    hit |= benchMatch(v.group(1), word);
                }
                if (hit) {
                    out.add(r);
                }
            }
            return out;
        }
        String query = b.isEmpty() ? "" : String.valueOf(b.get(0));
        if (query.toUpperCase(Locale.ROOT).contains("ABOUT(")) {
            throw new SQLException("DRG-10599: Spalte ist nicht für Themen indiziert", "99999", 29902);
        }
        if (u.contains("MATCHES(")) {
            for (Map<String, String> r : rows) {
                if (benchMatch(query, r.get(col))) {
                    out.add(r);
                }
            }
            return out;
        }
        if (u.contains("CATSEARCH(")) {
            Matcher lit = Pattern.compile("(?i)CATSEARCH\\([^,]+, \\?, '((?:[^']|'')*)'\\)").matcher(sql);
            String cond = lit.find() ? lit.group(1).replace("''", "'") : null;
            for (Map<String, String> r : rows) {
                boolean ok = benchMatch(r.get(col), query.replace("|", " OR "));
                if (ok && cond != null) {
                    Matcher c = Pattern.compile("(?i)gebiet\\s*=\\s*'([^']*)'").matcher(cond);
                    ok = !c.find() || c.group(1).equalsIgnoreCase(r.get("GEBIET"));
                }
                if (ok) {
                    out.add(r);
                }
            }
            return out;
        }
        if (table.equals("NETWORK_EDGES") && query.trim().equalsIgnoreCase("alle")) {
            return BENCH_TABLES.get("NETWORK_EDGES#ALLE");
        }
        for (Map<String, String> r : rows) {
            if (benchMatch(r.get(col), query) && sdataOk(r, query)) {
                out.add(r);
            }
        }
        return out;
    }

    /** Teilt eine SELECT-Liste an „, “ außerhalb von Klammern (z. B. ROUND(d.score, 4) bleibt ganz). */
    private static String[] topLevel(String list) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < list.length(); i++) {
            char c = list.charAt(i);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth == 0 && c == ',' && i + 1 < list.length() && list.charAt(i + 1) == ' ') {
                out.add(list.substring(start, i));
                start = i + 2;
            }
        }
        out.add(list.substring(start));
        return out.toArray(new String[0]);
    }

    /** Stellvertreter-ROWID: eindeutig über alle Tabellen der Werkbank. */
    private static String rid(Map<String, String> r) {
        String id = r.containsKey("EDGE_ID") ? r.get("EDGE_ID") : r.get("ID");
        return r.get("#T") + "." + id;
    }

    private static Map<String, String> byRid(String rid) {
        for (Map.Entry<String, List<Map<String, String>>> e : BENCH_TABLES.entrySet()) {
            for (Map<String, String> r : e.getValue()) {
                if (rid(r).equals(rid)) {
                    Map<String, String> m = new java.util.LinkedHashMap<String, String>(r);
                    m.put("#TABLE", r.get("#T"));
                    return m;
                }
            }
        }
        return null;
    }

    /** Die Abfragen der Werkbank; {@code null}, wenn es keine ist. */
    /** Zeilen in den $C-Tabellen der Stellvertreter-Indizes (Cockpit „Oracle Text“). */
    public final Map<String, Integer> cRows = new java.util.TreeMap<String, Integer>();
    {
        cRows.put("DR$EDGES_TEXT_IX$C", 2);
        cRows.put("DR$FUNK_IX#0001$C", 3);
        cRows.put("DR$FUNK_IX#0002$C", 0);
        cRows.put("CTX_DEMO.DR$FUNK_IX$C", 4);
        cRows.put("CTX_DEMO.DR$LEUCHTTURM_IX$C", 1);
    }

    /**
     * Cockpit „Oracle Text“ über die DBA-Sichten (Phase 26): {@code true} = der Benutzer liest
     * CTXSYS.CTX_INDEXES & Co. (wie ORADEV_MON); dann kommen zu den Indizes von DEMO zwei von CTX_DEMO.
     * Ohne: ORA-00942, und das Cockpit nimmt die eigenen Sichten.
     */
    public boolean textDba;
    /** Name des angemeldeten Benutzers in der eigenen Abfrage (USER). */
    public String textUser = "DEMO";

    private static final String[][] OWN_TEXT = {
        {"EDGES_TEXT_IX", "CONTEXT", "NETWORK_EDGES", "STREET_NAME", "INDEXED", "ON COMMIT", "8", "1", "0", null},
        {"FUNK_IX", "CONTEXT · lokal", "FUNKSPRUCH", "TEXT", "INDEXED", "von Hand", "3", "0", "1", null},
        {"REGEL_IX", "CTXRULE", "WARNREGEL", "REGEL", "INDEXED", "von Hand", "2", "0", "0", null},
        {"SCHIFF_JSON_IX", "SEARCH FOR JSON", "SCHIFF", "DATEN", "INDEXED", "ON COMMIT", "3", "0", "0", null},
        {"WETTER_CAT_IX", "CTXCAT", "SEEWETTER", "TEXT", "VALID", "transaktional", null, "0", "0", null}};
    /** Die beiden Indizes von CTX_DEMO über die DBA-Sichten; FUNK_IX heißt dort wie in DEMO. */
    private static final String[][] CTX_DEMO_TEXT = {
        {"FUNK_IX", "CONTEXT", "FUNKSPRUCH", "TEXT", "INDEXED", "EVERY FREQ=MINUTELY", "40", "0", "0", null},
        {"LEUCHTTURM_IX", "CONTEXT", "LEUCHTTURM", "BESCHREIBUNG", "INDEXED", "von Hand", "20", "2", "0", null}};

    private static String[][] withOwner(String owner, String[][] rows) {
        String[][] out = new String[rows.length][];
        for (int i = 0; i < rows.length; i++) {
            out[i] = new String[rows[i].length + 1];
            out[i][0] = owner;
            System.arraycopy(rows[i], 0, out[i], 1, rows[i].length);
        }
        return out;
    }

    /** Der Cockpit-Abschnitt „Oracle Text“: Abfrage, Segmente der DR$-Tabellen, Zählung der $C-Tabellen. */
    private ResultSet cockpitTextAnswer(String u) throws SQLException {
        String[] cols = {"O", "A", "B", "C", "D", "E", "F", "G", "H", "I", "J"};
        if (u.contains("FROM DBA_INDEXES I") && u.contains("CTXSYS.CTX_INDEXES C")) {
            if (!textDba || !dba) {
                throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
            }
            List<String[]> rows = new ArrayList<String[]>(Arrays.asList(withOwner("CTX_DEMO", CTX_DEMO_TEXT)));
            if (text) {
                rows.addAll(Arrays.asList(withOwner(textUser, OWN_TEXT)));
            }
            return named(cols, rows.toArray(new String[0][]));
        }
        if (u.equals("SELECT COUNT(*) FROM DBA_INDEXES WHERE ROWNUM = 1")) {
            if (!dba) {
                throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
            }
            return named(new String[] {"N"}, new String[][] {{"1"}});
        }
        if (u.contains("FROM USER_INDEXES I") && u.contains("CTX_USER_INDEXES C")) {
            if (textViewsMissing) {
                throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
            }
            return named(cols, !text ? new String[0][] : withOwner(textUser, OWN_TEXT));
        }
        if (u.contains("GROUP BY OWNER, NAME") && u.contains("FROM DBA_LOBS L")) {
            List<String[]> rows = new ArrayList<String[]>();
            if (u.contains("'CTX_DEMO'")) {
                rows.addAll(Arrays.asList(new String[][] {
                    {"CTX_DEMO", "DR$FUNK_IX$I", "2097152"}, {"CTX_DEMO", "DR$FUNK_IX$C", "65536"},
                    {"CTX_DEMO", "DR$LEUCHTTURM_IX$I", "1048576"}, {"CTX_DEMO", "DR$LEUCHTTURM_IX$C", "65536"}}));
            }
            if (text && u.contains("'" + textUser + "'")) {
                rows.addAll(Arrays.asList(new String[][] {
                    {textUser, "DR$EDGES_TEXT_IX$I", "1048576"}, {textUser, "DR$EDGES_TEXT_IX$K", "65536"},
                    {textUser, "DR$EDGES_TEXT_IX$C", "65536"}, {textUser, "DR$FUNK_IX#0001$I", "524288"},
                    {textUser, "DR$FUNK_IX#0001$C", "65536"}, {textUser, "DR$FUNK_IX#0002$C", "65536"},
                    {textUser, "DR$WETTER_CAT_IX$I", "131072"}, {textUser, "DR$ANDERER_IX$I", "999999"}}));
            }
            return named(new String[] {"OWNER", "NAME", "BYTES"}, rows.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT '") && u.contains("', COUNT(*) FROM \"") && u.contains("\".\"DR")) {
            List<String[]> out = new ArrayList<String[]>();
            Matcher m = Pattern.compile("SELECT '([^']+)', '([^']+)', COUNT\\(\\*\\)").matcher(u);
            while (m.find()) {
                Integer n = cRows.get(m.group(1) + "." + m.group(2));
                if (n == null && m.group(1).equals(textUser)) {
                    n = cRows.get(m.group(2));
                }
                out.add(new String[] {m.group(1), m.group(2), String.valueOf(n == null ? 0 : n)});
            }
            return named(new String[] {"BESITZER", "TABELLE", "ZEILEN"}, out.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT PARTITION_NAME FROM DBA_IND_PARTITIONS")) {
            return named(new String[] {"PARTITION_NAME"}, text && u.contains("INDEX_OWNER = '" + textUser + "'")
                    && u.contains("'FUNK_IX'") ? new String[][] {{"P1"}, {"P2"}} : new String[0][]);
        }
        if (u.contains("GROUP BY NAME") && u.contains("FROM USER_LOBS L")) {
            return named(new String[] {"NAME", "BYTES"}, !text ? new String[0][] : new String[][] {
                {"DR$EDGES_TEXT_IX$I", "1048576"}, {"DR$EDGES_TEXT_IX$K", "65536"}, {"DR$EDGES_TEXT_IX$C", "65536"},
                {"DR$FUNK_IX#0001$I", "524288"}, {"DR$FUNK_IX#0001$C", "65536"}, {"DR$FUNK_IX#0002$C", "65536"},
                {"DR$WETTER_CAT_IX$I", "131072"}, {"DR$ANDERER_IX$I", "999999"}});
        }
        if (u.startsWith("SELECT 'DR") && u.contains(" UNION ALL ") || u.startsWith("SELECT 'DR") && u.contains("COUNT(*) FROM \"DR")) {
            List<String[]> out = new ArrayList<String[]>();
            Matcher m = Pattern.compile("SELECT '([^']+)', COUNT\\(\\*\\)").matcher(u);
            while (m.find()) {
                Integer n = cRows.get(m.group(1));
                out.add(new String[] {m.group(1), String.valueOf(n == null ? 0 : n)});
            }
            return named(new String[] {"TABELLE", "ZEILEN"}, out.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT PARTITION_NAME FROM USER_IND_PARTITIONS")) {
            return named(new String[] {"PARTITION_NAME"}, text && u.contains("'FUNK_IX'")
                    ? new String[][] {{"P1"}, {"P2"}} : new String[0][]);
        }
        return null;
    }

    private ResultSet benchAnswer(String sql, String u) throws SQLException {
        if (u.startsWith("SELECT I.OWNER, I.INDEX_NAME, I.ITYP_NAME")) {
            List<String[]> rows = new ArrayList<String[]>();
            Matcher own = Pattern.compile("I\\.OWNER = '([^']*)'").matcher(u);
            Matcher name = Pattern.compile("I\\.INDEX_NAME = '([^']*)'").matcher(u);
            String o = own.find() ? own.group(1) : "";
            String n = name.find() ? name.group(1) : null;
            for (String[] ix : BENCH_INDEXES) {
                if (text && ix[0].equals(o) && (n == null || ix[1].equals(n))) {
                    rows.add(ix.clone());
                }
            }
            for (String[] ix : learn ? LEARN_INDEXES : new String[0][]) {
                if (text && ix[0].equals(o) && (n == null || ix[1].equals(n))) {
                    rows.add(ix.clone());
                }
            }
            rows.sort((x, y) -> x[1].compareTo(y[1]));
            return named(new String[] {"OWNER", "INDEX_NAME", "ITYP_NAME", "TABLE_OWNER", "TABLE_NAME", "SPALTE", "PARTITIONED", "JSON"},
                    rows.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT C.COLUMN_NAME, C.DATA_TYPE, C.DATA_LENGTH,")) {
            List<String[]> rows = new ArrayList<String[]>();
            for (String[] c : BENCH_COLUMNS) {
                if (u.contains("C.TABLE_NAME = '" + c[0] + "'")) {
                    rows.add(new String[] {c[1], c[2], c[3], c[4]});
                }
            }
            return named(new String[] {"COLUMN_NAME", "DATA_TYPE", "DATA_LENGTH", "PK"}, rows.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT * FROM CTX_USER_INDEX_SECTIONS")) {
            // Spaltennamen wie in 21c (Daniels Prüflauf)
            return named(new String[] {"ISC_IDX_NAME", "ISC_SEC_TYPE", "ISC_SEC_NAME", "ISC_SEC_TAG", "ISC_SEC_DATATYPE"},
                    new String[][] {{"EDGES_TEXT_IX", "FIELD", "STRASSE", "strasse", null},
                        {"EDGES_TEXT_IX", "ZONE", "ABSCHNITT", "abschnitt", null},
                        {"EDGES_TEXT_IX", "SDATA", "LAENGE", "laenge", "NUMBER"}, {"EDGES_TEXT_IX", "SDATA", "NAME", null, "VARCHAR2"},
                        {"EDGES_TEXT_IX", "NDATA", "KLANG", "klang", null},
                        {"FUNK_IX", "ZONE", "RUFZEICHEN", "ruf", null}, {"FUNK_IX", "COLUMN SDATA", "ID", null, "NUMBER"},
                        {"FUNK_IX", "SDATA", "GESENDET", null, "DATE"}});
        }
        if (u.startsWith("SELECT PARTITION_NAME FROM ALL_IND_PARTITIONS")) {
            return named(new String[] {"PARTITION_NAME"}, String.valueOf(currentBinds).contains("FUNK_IX")
                    ? new String[][] {{"P2024"}, {"P2025"}} : new String[0][]);
        }
        if (u.startsWith("SELECT IP.PARTITION_NAME")) {
            return named(new String[] {"PARTITION_NAME"}, String.valueOf(currentBinds).contains("FUNK_IX")
                    ? new String[][] {{"P2025"}} : new String[0][]);
        }
        if (u.startsWith("SELECT THS_NAME FROM CTX_USER_THESAURI")) {
            return named(new String[] {"THS_NAME"}, text ? new String[][] {{"KUESTE"}} : new String[0][]);
        }
        if (u.startsWith("SELECT SQE_NAME FROM CTX_USER_SQES")) {
            return named(new String[] {"SQE_NAME"}, text ? new String[][] {{"SQE_STURM"}} : new String[0][]);
        }
        if (u.startsWith("SELECT COLUMN_NAME FROM USER_TAB_COLUMNS WHERE TABLE_NAME = ")) {
            String[][] cols = explainTable && u.contains("'CTX_ERKLAERUNG'") ? new String[][] {{"EXPLAIN_ID"}, {"ID"}, {"PARENT_ID"},
                {"OPERATION"}, {"OPTIONS"}, {"OBJECT_NAME"}, {"POSITION"}, {"CARDINALITY"}} : new String[0][];
            return named(new String[] {"COLUMN_NAME"}, cols);
        }
        if (u.startsWith("SELECT COUNT(*) FROM USER_TABLES WHERE TABLE_NAME = 'CTX_BEISPIEL'")) {
            return named(new String[] {"N"}, new String[][] {{text ? "1" : "0"}});
        }
        if (u.startsWith("SELECT NR, MODUL, THEMA, TITEL, INDEX_NAME, ABFRAGE")) {
            return named(new String[] {"NR", "MODUL", "THEMA", "TITEL", "INDEX_NAME", "ABFRAGE", "ERWARTET_MIN", "ERWARTET_MAX",
                "PFLICHT", "ERKLAERUNG"}, new String[][] {
                {"1", "1", "Grundlagen", "Wort im Straßennamen", "EDGES_TEXT_IX",
                    "SELECT edge_id, street_name FROM network_edges WHERE CONTAINS(street_name, 'Strandallee') > 0", "3", "3", "J",
                    "Drei Abschnitte der Strandallee"},
                {"2", "1", "Grundlagen", "Wortanfang", "EDGES_TEXT_IX",
                    "SELECT edge_id FROM network_edges WHERE CONTAINS(street_name, 'Strand%', 1) > 0 ORDER BY SCORE(1) DESC", "4", "4",
                    "J", "Strandallee und Strandweg"},
                {"3", "1", "Grundlagen", "Absichtlich falsch erwartet", "EDGES_TEXT_IX",
                    "SELECT edge_id FROM network_edges WHERE CONTAINS(street_name, 'Hafen') > 0", "5", "5", "J",
                    "Hafenstraße ist ein Wort: Hafen allein trifft nicht"},
                {"4", "2", "Katalog", "CATSEARCH mit Bedingung", "WETTER_CAT_IX",
                    "SELECT id FROM seewetter WHERE CATSEARCH(text, 'Sturm', 'gebiet = ''Elbe'' order by id') > 0", "2", "2", "J", ""},
                {"5", "3", "Regeln", "MATCHES", "REGEL_IX",
                    "SELECT id, name FROM warnregel WHERE MATCHES(regel, 'Nordwest 8, Sturm') > 0", "1", "1", "J", ""},
                {"6", "4", "JSON", "Heimathafen", "SCHIFF_JSON_IX",
                    "SELECT id FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.heimathafen', 'Husum')", "2", "2", "J", ""},
                {"7", "5", "Raum", "Text und Raum", "EDGES_TEXT_IX",
                    "SELECT edge_id FROM network_edges WHERE CONTAINS(street_name, 'Strand%') > 0 AND SDO_ANYINTERACT(geometry, g) = 'TRUE'",
                    "1", "1", "J", "Nur als SQL"},
                {"8", "6", "Dictionary", "Text-Indizes des Schemas", null, "SELECT idx_name FROM ctx_user_indexes", "5", "5", "J", ""},
                {"9", "6", "Dictionary", "ABOUT (Wissensbasis)", "EDGES_TEXT_IX",
                    "SELECT edge_id FROM network_edges WHERE CONTAINS(street_name, 'ABOUT(storm)') > 0", "1", "1", "N", "ohne Wissensbasis ein Fehler"}});
        }
        if (u.contains("UTL_MATCH.JARO_WINKLER_SIMILARITY")) {
            return named(new String[] {"Wort", "Dokumente"}, u.contains("'HAFEN'") ? new String[][] {{"HAFENSTRASSE", "2"}}
                    : new String[0][]);
        }
        if (u.startsWith("SELECT CTX_THES.SYN(?, ?) FROM DUAL")) {
            String w = currentBinds.isEmpty() ? "" : String.valueOf(currentBinds.get(0)).toUpperCase(Locale.ROOT);
            return named(new String[] {"SYN"}, new String[][] {{w.equals("LEUCHTTURM") ? "{LEUCHTTURM}|{LEUCHTFEUER}" : "{" + w + "}"}});
        }
        if (u.contains("WHERE T.ROWID = CHARTOROWID(?)")) {
            Map<String, String> r = byRid(currentBinds.isEmpty() ? "" : String.valueOf(currentBinds.get(0)));
            String col = r == null ? null : textColumn(r.get("#TABLE"));
            String v = r == null ? null : r.get(col);
            if (v != null && u.contains("JSON_SERIALIZE(")) {
                v = v.replace("{", "{\n  ").replace(",", ",\n  ").replace("}", "\n}");
            }
            return named(new String[] {"V"}, r == null ? new String[0][] : new String[][] {{v}});
        }
        if (u.startsWith("SELECT COUNT(*) FROM \"") && benchTable(u) != null && BENCH_TABLES.containsKey(benchTable(u))) {
            List<Map<String, String>> hits = benchHits(sql, u);
            return named(new String[] {"N"}, new String[][] {{String.valueOf(hits.size())}});
        }
        if (u.contains("ROWIDTOCHAR(T.ROWID) AS RID__")) {
            List<Map<String, String>> hits = benchHits(sql, u);
            if (hits == null) {
                return null;
            }
            List<Object> b = currentBinds;
            int max = b.size() >= 1 ? ((Number) b.get(b.size() - 1)).intValue() : 100;
            int offset = b.size() >= 2 ? ((Number) b.get(b.size() - 2)).intValue() : 0;
            String list = sql.substring("SELECT ".length(), sql.indexOf("\n  FROM"));
            String[] items = topLevel(list);
            String[] names = new String[items.length];
            for (int i = 0; i < items.length; i++) {
                String it = items[i].trim();
                names[i] = it.startsWith("ROWIDTOCHAR") ? "RID__" : it.contains(" AS ") ? it.substring(it.indexOf(" AS ") + 4).replace("\"", "")
                        : it.replace("t.", "").replace("\"", "");
            }
            List<String[]> rows = new ArrayList<String[]>();
            for (int r = offset; r < Math.min(hits.size(), offset + max); r++) {
                Map<String, String> h = hits.get(r);
                String[] v = new String[items.length];
                for (int i = 0; i < items.length; i++) {
                    String it = items[i].trim();
                    if (it.startsWith("SCORE(") || it.startsWith("MATCH_SCORE(")) {
                        v[i] = String.valueOf(Math.max(1, 100 - r * 7));
                    } else if (it.startsWith("ROWIDTOCHAR")) {
                        v[i] = rid(h);
                    } else if (names[i].equals("GEO__")) {
                        // Punkte an der Küste: je Zeile ein Stück weiter (siehe getObject in named)
                        v[i] = noGeometryRows.contains(h.get("EDGE_ID")) ? null : "GEO:" + h.get(h.containsKey("EDGE_ID") ? "EDGE_ID" : "ID");
                    } else {
                        v[i] = h.get(names[i]);
                    }
                }
                rows.add(v);
            }
            return named(names, rows.toArray(new String[0][]));
        }
        return null;
    }

    /** Phase 28: Gruppen von CLUSTER_GRUPPE (CLUSTERID, LABEL, DESCRIPT, SZE, QUALITY_SCORE, PARENT, Dokumente). */
    private static final String[][] LEARN_GROUPS = {
        {"-1", null, null, "1", null, null, "1"},
        {"1", "Notfall", "SEENOT(0.31),STURM(0.22)", "5", "0.52", null, "0"},
        {"2", "Seenot", "SEENOT(0.42),KUTTER(0.25),MOEWE(0.1)", "3", "0.81", "1", "3"},
        {"3", "Wetter", "STURM(0.47),WIND(0.21)", "2", "0.74", "1", "2"},
        {"4", "Hafen", "HAFEN(0.5),FAEHRE(0.3)", "1", "0.63", null, "1"}};

    /**
     * Die Abfragen von Phase 28 (Verweise, Clustering, Policies, Modell). Ohne
     * {@link #learn} antworten sie leer – sonst bekämen sie die Demo-Zeilen.
     */
    private ResultSet learnAnswer(String u) {
        if (u.startsWith("SELECT CC.COLUMN_NAME, PC.OWNER, PC.TABLE_NAME")) {
            String[][] rows = new String[0][];
            if (learn && u.contains("C.TABLE_NAME = 'MELDUNG'")) {
                rows = new String[][] {{"KATEGORIE_SOLL", "DEMO", "KATEGORIE", "ID", "NAME"}};
            } else if (learn && u.contains("C.TABLE_NAME = 'KLASSE_SVM'")) {
                rows = new String[][] {{"CAT_ID", "DEMO", "KATEGORIE", "ID", "NAME"}};
            }
            return named(new String[] {"COLUMN_NAME", "OWNER", "TABLE_NAME", "R_COLUMN", "NAME_SPALTE"}, rows);
        }
        if (u.startsWith("SELECT D.TABLE_NAME, G.TABLE_NAME")) {
            return named(new String[] {"D", "G"}, learn ? new String[][] {{"CLUSTER_DOK", "CLUSTER_GRUPPE"}} : new String[0][]);
        }
        if (u.startsWith("SELECT (SELECT COUNT(DISTINCT D.DOCID)")) {
            boolean meldung = u.contains("\"DEMO\".\"MELDUNG\"");
            return named(new String[] {"A", "B", "C", "D"}, new String[][] {meldung ? new String[] {"7", "7", "0", "7"}
                : new String[] {"7", "1", "0", "8"}});
        }
        if (u.startsWith("SELECT G.CLUSTERID, G.LABEL, G.DESCRIPT")) {
            return named(new String[] {"CLUSTERID", "LABEL", "DESCRIPT", "SZE", "QUALITY_SCORE", "PARENT", "DOKUMENTE"},
                    learn ? LEARN_GROUPS : new String[0][]);
        }
        if (u.startsWith("SELECT EPL_NAME FROM CTX_USER_EXTRACT_POLICIES")) {
            return named(new String[] {"EPL_NAME"}, learn ? new String[][] {{"CD_ENTITAETEN_DE"}, {"CD_ENTITAETEN_EN"}}
                : new String[0][]);
        }
        if (u.startsWith("SELECT P.EPL_NAME, 'VALID'")) {
            return named(new String[] {"NAME", "STATUS", "SPATIAL", "HINWEIS"}, learn ? new String[][] {
                {"CD_ENTITAETEN_DE", "VALID", "N", "6 eigene Regeln · 1 Stopp-Entitäten"},
                {"CD_ENTITAETEN_EN", "VALID", "N", "0 eigene Regeln · 0 Stopp-Entitäten"}} : new String[0][]);
        }
        if (u.contains("FROM CTX_USER_EXTRACT_RULES")) {
            return named(new String[] {"Nr", "Typ", "Sprache", "Status", "Kommentar", "Regel"}, learn && u.contains("'CD_ENTITAETEN_DE'")
                    ? new String[][] {{"3", "koordinate", "ENGLISH", "COMPILED", null,
                        "<rule><expression>([0-9]{1,2}#[0-9]{1,2}(,[0-9]+)?'[NS] [0-9]{1,3}#[0-9]{1,2}(,[0-9]+)?'[EOW])</expression>"
                            + "<type>koordinate</type></rule>"},
                        {"6", "schiffsname", "ENGLISH", "COMPILED", "Schiffsname nach Kürzel oder Schiffsart",
                            "<rule><expression>((MS|Kutter|Fahre) [A-Z][a-z]+)</expression><type>schiffsname</type></rule>"}}
                    : new String[0][]);
        }
        if (u.contains("FROM CTX_USER_EXTRACT_STOP_ENTITIES")) {
            return named(new String[] {"Name", "Typ", "Status", "Kommentar"}, learn && u.contains("'CD_ENTITAETEN_DE'")
                    ? new String[][] {{"Kutter Mowe", "schiffsname", "COMPILED", "Probe: dieser Schiffsname wird ausgeblendet"}}
                    : new String[0][]);
        }
        if (u.contains("FROM CTX_USER_EXTRACT_POLICY_VALUES")) {
            boolean de = u.contains("'CD_ENTITAETEN_DE'");
            return named(new String[] {"Klasse", "Objekt", "Attribut", "Wert"}, learn ? new String[][] {
                {"POLICY", "AUTO_LEXER", "INCLUDE_SUPPLIED_RULES", de ? "NO" : "YES"},
                {"POLICY", "AUTO_LEXER", "INCLUDE_SUPPLIED_DICTIONARY", de ? "NO" : "YES"}} : new String[0][]);
        }
        if (u.contains("DBMS_LOB.GETLENGTH(T.\"RULE\")") && u.contains("IS NOT NULL")) {
            // wie in CTX_DEMO: das Modell steht in einer eigenen Zeile (CAT_ID -1, TYPE 1)
            return named(new String[] {"CAT_ID", "TYPE", "Bytes"}, new String[][] {{"-1", "1", "13536"}});
        }
        if (u.contains("DBMS_LOB.GETLENGTH(T.\"RULE\")")) {
            // die Kategoriezeilen (TYPE 0) haben keinen BLOB
            String rid = currentBinds.isEmpty() ? "" : String.valueOf(currentBinds.get(0));
            Map<String, String> r = byRid(rid);
            return named(new String[] {"CAT_ID", "TYPE", "Bytes"}, r == null ? new String[0][]
                    : new String[][] {{r.get("CAT_ID"), r.get("TYPE"), null}});
        }
        if (u.startsWith("SELECT COUNT(*) FROM \"DEMO\".\"DR$KLASSE_SVM_IX$I\"")) {
            return named(new String[] {"N"}, new String[][] {{"692"}});
        }
        return null;
    }

    /** Die autonomen Blöcke der Werkbank: COUNT_HITS, SNIPPET, MARKUP, TOKENS, BROWSE_WORDS, EXPLAIN. */
    private CallableStatement benchCall(final String sql) {
        final Map<Integer, Object> in = new java.util.TreeMap<Integer, Object>();
        final Object[] out = new Object[1];
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws SQLException {
                String n = m.getName();
                if ((n.equals("setString") || n.equals("setInt")) && a.length == 2) {
                    in.put((Integer) a[0], a[1]);
                    return null;
                }
                if (n.equals("execute")) {
                    synchronized (executed) {
                        executed.add(sql + " -- " + in.values());
                    }
                    out[0] = benchResult(sql.toLowerCase(Locale.ROOT), in);
                    return Boolean.FALSE;
                }
                if (n.equals("getClob")) {
                    return clob(String.valueOf(out[0]));
                }
                if (n.equals("getLong")) {
                    return Long.valueOf(((Number) out[0]).longValue());
                }
                return fallback(m);
            }
        });
    }

    private Object benchResult(String l, Map<Integer, Object> in) throws SQLException {
        String rs = String.valueOf('\u001E');
        if (l.contains("ctx_query.count_hits")) {
            String q = String.valueOf(in.get(3));
            if (q.trim().equalsIgnoreCase("alle")) {
                return Long.valueOf(450);
            }
            List<Map<String, String>> rows = BENCH_TABLES.get("NETWORK_EDGES");
            long c = 0;
            for (Map<String, String> r : rows) {
                c += benchMatch(r.get("STREET_NAME"), q) && sdataOk(r, q) ? 1 : 0;
            }
            return Long.valueOf(c);
        }
        if (l.contains("ctx_doc.snippet")) {
            String q = String.valueOf(in.get(3));
            if (noMarks(q)) {
                q = "";
            }
            StringBuilder sb = new StringBuilder();
            for (String id : String.valueOf(in.get(1)).split(",")) {
                Map<String, String> r = byRid(id);
                String t = r == null ? "" : String.valueOf(r.get(textColumn(r.get("#TABLE"))));
                sb.append("… ").append(mark(t, q, "«", "»")).append(" …").append(rs);
            }
            return sb.toString();
        }
        if (l.contains("ctx_doc.markup")) {
            Map<String, String> r = byRid(String.valueOf(in.get(2)));
            if (r != null && noMarks(String.valueOf(in.get(3)))) {
                // wie Oracle Text: Pfad-Abfragen markieren nichts
                return "Abschnitt " + r.get(r.containsKey("EDGE_ID") ? "EDGE_ID" : "ID") + ": " + r.get(textColumn(r.get("#TABLE")));
            }
            if (r == null) {
                throw new SQLException("DRG-10001: Zeile nicht gefunden", "99999", 20000);
            }
            String t = r.get(textColumn(r.get("#TABLE")));
            return "Abschnitt " + r.get(r.containsKey("EDGE_ID") ? "EDGE_ID" : "ID") + ": " + mark(t, String.valueOf(in.get(3)),
                    "\u0001", "\u0002") + "\nZweite Zeile ohne Treffer.";
        }
        if (l.contains("ctx_doc.filter")) {
            Map<String, String> r = byRid(String.valueOf(in.get(2)));
            if (r == null) {
                throw new SQLException("DRG-10001: Zeile nicht gefunden", "99999", 20000);
            }
            return r.get(textColumn(r.get("#TABLE")));
        }
        if (l.contains("ctx_entity.extract")) {
            return entities(String.valueOf(in.get(1)), String.valueOf(in.get(2)), (String) in.get(3));
        }
        if (l.contains("ctx_doc.tokens")) {
            Map<String, String> r = byRid(String.valueOf(in.get(2)));
            StringBuilder sb = new StringBuilder();
            if (r != null) {
                String t = r.get(textColumn(r.get("#TABLE")));
                Matcher m = Pattern.compile("[\\p{L}\\p{N}]+").matcher(t);
                while (m.find()) {
                    sb.append(m.group().toUpperCase(Locale.ROOT)).append('\t').append(m.start() + 1).append('\t')
                            .append(m.end() - m.start()).append(rs);
                }
            }
            return sb.toString();
        }
        if (l.contains("ctx_query.result_set")) {
            if (facetError != null) {
                throw new SQLException(facetError, "99999", 20000);
            }
            String ixName = String.valueOf(in.get(1)).replace("\"", "");
            ixName = ixName.substring(ixName.indexOf('.') + 1);
            String table = null;
            for (String[] ix : BENCH_INDEXES) {
                table = ix[1].equals(ixName) ? ix[4] : table;
            }
            String q = String.valueOf(in.get(2));
            Object part = in.get(4);
            List<Map<String, String>> hit = new ArrayList<Map<String, String>>();
            for (Map<String, String> r : BENCH_TABLES.get(table)) {
                if (!benchMatch(r.get(textColumn(table)), q) || !sdataOk(r, q)) {
                    continue;
                }
                if (part != null && r.containsKey("GESENDET")
                        && "P2024".equals(part) != r.get("GESENDET").startsWith("2024")) {
                    continue;
                }
                hit.add(r);
            }
            StringBuilder sb = new StringBuilder("*\t\t" + hit.size() + rs);
            for (String sec : String.valueOf(in.get(3)).split(",")) {
                if (sec.equalsIgnoreCase(facetFailSection)) {
                    sb.append("!\t").append(sec).append("\tORA-20000: Oracle Text-Fehler: DRG-10873: Abschnitt ").append(sec)
                            .append(" ist nicht für die Suche optimiert").append(rs);
                    continue;
                }
                Map<String, Integer> byValue = new java.util.TreeMap<String, Integer>();
                for (Map<String, String> r : hit) {
                    String v = r.get(sdataColumn(sec));
                    if (v != null) {
                        byValue.merge(sec.equalsIgnoreCase("GESENDET") ? v.substring(0, 10) : v, 1, Integer::sum);
                    }
                }
                for (Map.Entry<String, Integer> e : byValue.entrySet()) {
                    sb.append(sec).append('\t').append(e.getKey()).append('\t').append(e.getValue()).append(rs);
                }
            }
            return sb.toString();
        }
        if (l.contains("ctx_query.browse_words")) {
            String w = String.valueOf(in.get(2)).toUpperCase(Locale.ROOT);
            return "STRAND\t1" + rs + w + "\t3" + rs + "STRANDWEG\t1" + rs;
        }
        if (l.contains("ctx_query.explain")) {
            String q = String.valueOf(in.get(2));
            StringBuilder sb = new StringBuilder("1\t\tOR\t\t\t1\t" + rs);
            int id = 2;
            for (String w : benchWords(q)) {
                if (w.matches("AND|OR|NOT|ACCUM")) {
                    continue;
                }
                sb.append(id).append("\t1\tWORD\t\t").append(w).append('\t').append(id - 1).append("\t3").append(rs);
                id++;
            }
            return sb.toString();
        }
        throw new SQLException("unbekannter Block", "99999", 20000);
    }

    /** Was CTX_ENTITY.EXTRACT in den Stellvertreter-Policies findet: Wort und Typ (Groß/klein wie Oracle). */
    private static final String[][] ENTITY_WORDS = {{"Cuxhaven", "city"}, {"Helgoland", "city"}, {"Bremerhaven", "city"},
        {"Kutter Seeadler", "schiffsname"}, {"Fahre Uthlande", "schiffsname"}, {"13.12.2026", "datum"},
        {"DABC2", "rufzeichen"}};

    /**
     * EXTRACT wie in Oracle: XML mit Stelle (ab 0) und Länge. Der Stellvertreter
     * findet nur ASCII-Wörter: den Kutter „Möwe“ erst in Umschrift („Mowe“).
     */
    private String entities(String policy, String text, String types) throws SQLException {
        if (!learn || !policy.startsWith("CD_ENTITAETEN")) {
            throw new SQLException("ORA-20000: Oracle Text-Fehler:\nDRG-13700: Extraktions-Policy " + policy + " nicht vorhanden",
                    "99999", 20000);
        }
        StringBuilder sb = new StringBuilder("<entities>");
        int id = 0;
        String wanted = types == null ? null : types.toLowerCase(Locale.ROOT);
        for (String[] e : ENTITY_WORDS) {
            if (wanted != null && !wanted.contains(e[1])) {
                continue;
            }
            Matcher m = Pattern.compile("\\b" + Pattern.quote(e[0]) + "\\b").matcher(text);
            while (m.find()) {
                sb.append("<entity id=\"").append(id++).append("\" offset=\"").append(m.start()).append("\" length=\"")
                        .append(e[0].length()).append("\" source=\"").append(e[1].equals("city") ? "SuppliedDictionary" : "UserRule")
                        .append("\"><text>").append(e[0]).append("</text><type>").append(e[1]).append("</type></entity>");
            }
        }
        return sb.append("</entities>").toString();
    }

    /** Wie Oracle Text: Pfad-Abfragen (INPATH, HASPATH) markieren nichts. */
    private static boolean noMarks(String q) {
        return Pattern.compile("(?i)\\b(INPATH|HASPATH)\\s*\\(").matcher(q).find();
    }

    /** Markiert die Wörter der Abfrage im Text. */
    private static String mark(String text, String query, String start, String end) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("[\\p{L}\\p{N}]+").matcher(text);
        int last = 0;
        while (m.find()) {
            sb.append(text, last, m.start());
            boolean hit = benchTerm(m.group(), query);
            sb.append(hit ? start : "").append(m.group()).append(hit ? end : "");
            last = m.end();
        }
        return sb.append(text.substring(last)).toString();
    }

    /** Ein CLOB mit festem Text. */
    private static Clob clob(final String text) {
        return proxy(Clob.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                if (m.getName().equals("length")) {
                    return Long.valueOf(text.length());
                }
                if (m.getName().equals("getSubString")) {
                    long from = (Long) a[0];
                    int len = (Integer) a[1];
                    return text.substring((int) from - 1, (int) Math.min(text.length(), from - 1 + len));
                }
                return fallback(m);
            }
        });
    }

    /**
     * Berichte aus {@code CTX_REPORT} und der Export eines Thesaurus: Der
     * Name kommt als Bindewert, das Ergebnis als CLOB.
     */
    private CallableStatement textCall(final String sql) {
        final String[] arg = new String[1];
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws SQLException {
                String n = m.getName();
                if (n.equals("setString")) {
                    arg[0] = (String) a[1];
                    return null;
                }
                if (n.equals("execute")) {
                    synchronized (executed) {
                        executed.add(sql + " -- " + arg[0]);
                    }
                    if (!text) {
                        throw new SQLException("DRG-10502: Index " + arg[0] + " existiert nicht", "99999", 20000);
                    }
                    return Boolean.FALSE;
                }
                if (n.equals("getClob")) {
                    String l = sql.toLowerCase(Locale.ROOT);
                    String name = arg[0] == null ? "" : arg[0];
                    if (l.contains("export_thesaurus")) {
                        return clob("LEUCHTTURM\n  SYN LEUCHTFEUER\nSCHIFF\n  NT KUTTER\n");
                    }
                    if (l.contains("describe_index")) {
                        return clob("===========================================================================\n"
                                + "                        INDEX DESCRIPTION\n"
                                + "===========================================================================\n"
                                + "index name:                    \"" + name.replace(".", "\".\"") + "\"\n"
                                + "index type:                    context\n"
                                + "lexer:                         BASIC_LEXER\n"
                                + "   composite:                  GERMAN\n");
                    }
                    if (l.contains("index_size")) {
                        return clob("TOTAL BLOCKS ALLOCATED:                                 64 (0.50 MB)\n");
                    }
                    if (l.contains("create_index_script")) {
                        return clob("begin\n  ctx_ddl.create_preference('\"IX_LEX\"','BASIC_LEXER');\n"
                                + "  ctx_ddl.set_attribute('\"IX_LEX\"','COMPOSITE','GERMAN');\nend;\n/\n\n"
                                + "create index " + name + "\n  on DEMO.NETWORK_EDGES (STREET_NAME)\n"
                                + "  indextype is ctxsys.context\n  parameters('\n    lexer \"IX_LEX\"\n  ')\n/\n");
                    }
                    return null;
                }
                return fallback(m);
            }
        });
    }

    /** Antworten auf die Katalogabfragen des Werkzeugs; {@code null}, wenn die Abfrage keine ist. */
    /** Die Straßen von NETWORK_EDGES mit ihrer Zahl laut Statistik (250 Zeilen) und gezählt (252 Zeilen). */
    private static final String[][] PROFILE_STREETS = {
        {"Am Kurpark", "25", "25"}, {"Bergstraße", "30", "31"}, {"Hafenstraße", "20", "20"}, {"Kurpromenade", "40", "40"},
        {"Poststraße", "30", "30"}, {"Strandallee", "50", "51"}, {"Wiesenweg", "20", "20"}, {"Wohldstraße", "35", "35"}};

    /**
     * Die Abfragen des Spaltenprofils (Phase 16) für NETWORK_EDGES: Spalten
     * mit Statistik, Tabellen-Statistik, Histogramme, „genau zählen“, häufigste
     * Werte, Klassen und Monate. Eine Tabelle mit SLEEP im Namen hängt beim Zählen.
     */
    private ResultSet profileAnswer(String u) throws SQLException {
        if (u.contains("FEHLER")) {
            return null;   // ORA-00942 wie für jede Abfrage mit FEHLER
        }
        if (u.contains(") PROFIL_S ON")) {
            return schemaTables();
        }
        if (u.contains("FROM ALL_TAB_COLUMNS WHERE") && u.contains("NUM_DISTINCT")) {
            String a = profileStats ? "2026-12-01 09:00:00" : null;
            String[][] rows = {
                {"EDGE_ID", "NUMBER", "1", "N", "250", "0", "NONE", "250", a, "1", "250", "C102", "C20333"},
                {"STREET_NAME", "VARCHAR2", "2", "Y", "8", "0", "FREQUENCY", "250", a, "Am Kurpark", "Wohldstraße",
                    "416D204B75727061726B", "576F686C6473747261C39F65"},
                {"LENGTH_METERS", "NUMBER", "3", "Y", "240", "10", "NONE", "240", a, "12.5", "1980.75", "C10D33", "C214514C"},
                {"ANGELEGT", "DATE", "4", "Y", "200", "0", "NONE", "250", a, null, null, "787C0101010101", "787E0C0C130101"},
                {"GEOMETRY", "SDO_GEOMETRY", "5", "Y", null, null, "NONE", null, a, null, null, null, null}};
            if (!profileStats) {
                for (String[] r : rows) {
                    for (int i = 4; i < r.length; i++) {
                        r[i] = null;
                    }
                }
            }
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M"}, rows);
        }
        if (u.contains("FROM ALL_TAB_STATISTICS")) {
            return named(new String[] {"A", "B", "C"}, profileStats ? new String[][] {{"250", "2026-12-01 09:00:00", profileStale ? "YES" : "NO"}}
                    : new String[0][]);
        }
        if (u.contains("FROM ALL_TAB_HISTOGRAMS")) {
            if (!profileStats) {
                return named(new String[] {"A", "B", "C", "D", "E"}, new String[0][]);
            }
            String[][] rows = new String[PROFILE_STREETS.length][];
            int sum = 0;
            for (int i = 0; i < rows.length; i++) {
                sum += Integer.parseInt(PROFILE_STREETS[i][1]);
                rows[i] = new String[] {"STREET_NAME", String.valueOf(sum), PROFILE_STREETS[i][0], "0", "FREQUENCY"};
            }
            return named(new String[] {"A", "B", "C", "D", "E"}, rows);
        }
        if (!u.contains(" PROFIL_T")) {
            return null;
        }
        if (u.contains("SLEEP")) {
            return null;   // hängt bis zum Abbruch
        }
        profileCounts++;
        if (u.startsWith("SELECT COUNT(*)")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R"},
                    new String[][] {{"252", "252", "252", "1", "252", "252", "8", "Am Kurpark", "Wohldstraße",
                        "241", "232", "12.5", "1990.25", "252", "205", "2024-01-01 00:00:00", "2026-12-12 18:00:00", "252"}});
        }
        if (u.contains("ROWNUM <=")) {
            List<String[]> top = new ArrayList<String[]>();
            for (String[] s : PROFILE_STREETS) {
                top.add(new String[] {s[0], s[2]});
            }
            java.util.Collections.sort(top, (x, y) -> Integer.parseInt(y[1]) != Integer.parseInt(x[1])
                    ? Integer.parseInt(y[1]) - Integer.parseInt(x[1]) : x[0].compareTo(y[0]));
            return named(new String[] {"V", "N"}, top.toArray(new String[0][]));
        }
        if (u.contains("FLOOR((")) {
            int[] n = {5, 9, 12, 15, 18, 30, 29, 17, 16, 14, 13, 12, 11, 10, 9, 8, 6, 4, 2, 1};
            String[][] rows = new String[n.length][];
            for (int k = 0; k < n.length; k++) {
                rows[k] = new String[] {String.valueOf(k), String.valueOf(n[k])};
            }
            return named(new String[] {"K", "N"}, rows);
        }
        if (u.contains("TRUNC(PROFIL_T")) {
            // je Jahr 84 Zeilen, im Sommer mehr als im Winter; März 2025 fehlt (keine Zeile)
            int[] season = {4, 5, 6, 7, 8, 10, 11, 10, 8, 6, 5, 4};
            List<String[]> months = new ArrayList<String[]>();
            for (int m = 0; m < 36; m++) {
                int n = season[m % 12] + (m == 15 ? 6 : 0);
                if (m != 14) {
                    months.add(new String[] {String.format("%04d-%02d", 2024 + m / 12, m % 12 + 1), String.valueOf(n)});
                }
            }
            String[][] rows = months.toArray(new String[0][]);
            return named(new String[] {"K", "N"}, rows);
        }
        return null;
    }

    /**
     * Die Tabellen des Schema-Profils: aktuelle, veraltete (eine davon gesperrt),
     * eine ohne Statistik und eine leere; dazu {@link #extraTables} weitere.
     */
    private ResultSet schemaTables() {
        String a = "2026-12-01 09:00:00";
        List<String[]> rows = new ArrayList<String[]>(Arrays.asList(new String[][] {
            {"ADRESSEN", "12500", a, "NO", null, "9", "9", "0", "41.2", "8.5"},
            {"KUNDEN", "3400", "2026-11-20 22:00:00", "YES", null, "12", "12", "1", "100", "21.7"},
            {"NETWORK_EDGES", "250", a, "NO", null, "5", "4", "0", "4", ".8"},
            {"NETWORK_NODES", "180", a, "NO", null, "4", "4", "0", "0", "0"},
            {"PROTOKOLL", "1250000", "2026-10-02 03:00:00", "YES", "ALL", "7", "7", "2", "100", "33.4"},
            {"RECHNUNGEN", "98000", a, "NO", null, "14", "14", "0", "62.5", "12.3"},
            {"STAGING_IMPORT", null, null, null, null, "18", "0", "0", null, null},
            {"TARIFE", "42", a, "NO", null, "6", "6", "3", "100", "50"},
            {"TEMP_LADUNG", "0", "2026-12-11 08:00:00", "NO", null, "5", "5", "0", null, null}}));
        for (int i = 1; i <= extraTables; i++) {
            rows.add(new String[] {String.format("T_%03d", i), String.valueOf(i * 100), a, "NO", null, "3", "3", "0", "5", "1"});
        }
        return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J"}, rows.toArray(new String[0][]));
    }

    /** Tage bis zum Ablauf des Passworts von DEMO, wie sie die Frage beim Verbinden sieht; {@code null}: läuft nicht bald ab. */
    public String expiryDays;
    private static final String[] USER_NAMES = {"BOJE", "DEICH", "FAEHRE", "HAFEN", "KUESTE", "MOLE", "PRIEL", "TONNE", "WATT"};
    /** Weitere Benutzer im Cockpit-Abschnitt „Benutzer“. */
    public int extraUsers;
    /** Wie oft der Abschnitt „Benutzer“ gelesen wurde. */
    public volatile int userReads;

    /** Der Cockpit-Abschnitt „Benutzer“ und die Frage nach dem Ablauf beim Verbinden. */
    private ResultSet usersAnswer(String u) {
        String[] cols = {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L"};
        if (u.contains("FROM DBA_USERS U LEFT JOIN")) {
            userReads++;
            List<String[]> rows = new ArrayList<String[]>(Arrays.asList(new String[][] {
                {"ALT_PROJEKT", "EXPIRED & LOCKED", "2026-03-02", "-300", "DEFAULT", "USERS", "keine", "12.5", null, "2025-09-02 11:20", "0", "2025-09-01"},
                {"ORD_DEMO", "OPEN", "2026-12-20", "-7", "DEFAULT", "ORD_DEMO_DATA", "unbegrenzt", "260", "DB_CONNECT, DB_ORDSYS", "2026-12-25 20:14", "0", "2026-06-23"},
                {"ALDI", "OPEN", "2027-01-08", "12", "DEFAULT", "USERS", "unbegrenzt", "1240.5", "DB_CONNECT", "2026-12-27 21:02", "2", "2026-07-12"},
                {"CTX_DEMO", "OPEN", "2027-06-11", "166", "DEFAULT", "USERS", "500 MB", "38.2", "CTXAPP", "2026-12-26 09:41", "0", "2026-12-13"},
                {"DEMO", "OPEN", "2027-05-01", "125", "DEFAULT", "USERS", "unbegrenzt", "3310", "DB_CONNECT", "2026-12-27 22:30", "1", "2026-07-02"},
                {"ORADEV_MON", "OPEN", null, null, "ORADEV_APP", "USERS", "keine", "0", null, "2026-12-27 22:31", "1", "2026-12-13"}}));
            for (int i = 0; i < extraUsers; i++) {
                rows.add(new String[] {USER_NAMES[i % USER_NAMES.length] + (i < USER_NAMES.length ? "" : "_" + i), "OPEN", null, null, "ORADEV_APP", "USERS", "100 MB", String.valueOf(5 + i * 40), null, null,
                    "0", "2026-12-01"});
            }
            return named(cols, rows.toArray(new String[0][]));
        }
        if (u.contains("FROM USER_USERS U LEFT JOIN")) {
            return named(cols, new String[][] {{"DEMO", "OPEN", "2027-05-01", "125", null, "USERS", "unbegrenzt", "412", "DB_CONNECT", null, null, "2026-07-02"}});
        }
        if (u.contains("FROM USER_USERS WHERE EXPIRY_DATE")) {
            return named(new String[] {"A"}, expiryDays == null ? new String[0][] : new String[][] {{expiryDays}});
        }
        return null;
    }

    private ResultSet dictionary(String sql, String u) throws SQLException {
        ResultSet learned = learnAnswer(u);
        if (learned != null) {
            return learned;
        }
        if (u.contains(") DIAGRAMM_Q")) {
            return chartAnswer(sql);
        }
        ResultSet cockpitText = cockpitTextAnswer(u);
        if (cockpitText != null) {
            return cockpitText;
        }
        ResultSet textAnswer = textAnswer(u);
        if (textAnswer != null) {
            return textAnswer;
        }
        if (u.contains("FROM OBJEKTSPALTEN")) {
            return objectColumns();
        }
        ResultSet bench = benchAnswer(sql, u);
        if (bench != null) {
            return bench;
        }
        ResultSet raster = rasterDictionary(u);
        if (raster != null) {
            return raster;
        }
        if (!dba && (u.contains("V$") || u.contains("DBA_"))) {
            throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
        }
        ResultSet users = usersAnswer(u);
        if (users != null) {
            return users;
        }
        ResultSet profile = profileAnswer(u);
        if (profile != null) {
            return profile;
        }
        if (u.contains("GROUP BY T_OWNER, T_NAME")) {
            // die Eisberg-Abfrage des Cockpits: Segmente je Tabelle
            if (!spatial && u.contains("SDO_INDEX_INFO")) {
                throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
            }
            boolean mapped = u.contains("SDO_INDEX_INFO");
            String[] cols = {"A", "B", "C", "D", "E", "F"};
            if (u.contains("USER_SEGMENTS")) {
                return named(cols, new String[][] {{"DEMO", "NETWORK_EDGES", "310.5", mapped ? "142.5" : "96", null,
                    mapped ? "MDRT_1A2B$" : null}});
            }
            return named(cols, mapped ? new String[][] {
                {"DEMO", "NETWORK_EDGES", "310.5", "142.5", null, "MDRT_1A2B$"}, {"ALDI", "FILIALEN", "88", "12.4", "40", null}}
                : new String[][] {{"DEMO", "NETWORK_EDGES", "310.5", "96", null, null}, {"ALDI", "FILIALEN", "88", "12.4", "40", null},
                    {"DEMO", "MDRT_1A2B$", "46.5", null, null, null}});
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
            List<String[]> rows = new ArrayList<String[]>(Arrays.asList(new String[][] {
                {"17", "5521", "DEMO", "ACTIVE", "dan", "NIENDORF-PC", "OracleDeveloper.exe", "Oracle_Developer",
                    "2026-12-09 04:10:00", "9xyz", null, null, null, "0"},
                {"44", "811", "ALDI", "ACTIVE", "dan", "NIENDORF-PC", "sqldeveloper64W.exe", null, "2026-12-09 03:55:10",
                    "7abc123def456", "enq: TX - row lock contention", "31", "125", "125"},
                {"31", "1207", "DEMO", "INACTIVE", "dan", "NIENDORF-PC", "sqlplus.exe", null, "2026-12-09 03:50:00", null,
                    null, null, null, "410"}}));
            for (int i = 0; i < extraSessions; i++) {
                rows.add(new String[] {String.valueOf(100 + i), "9" + i, "GDAL", "ACTIVE", "dan", "NIENDORF-PC", "gdal_translate.exe",
                    null, "2026-12-09 04:20:00", null, null, null, null, "1"});
            }
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N"},
                    rows.toArray(new String[0][]));
        }
        if (u.contains("'OS_USER'")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N"}, new String[][] {
                {"17", null, "DEMO", "ACTIVE", "dan", "NIENDORF-PC", null, "Oracle_Developer", null, null, null, null, null,
                    null}});
        }
        if (u.contains("DBA_TABLESPACE_USAGE_METRICS")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I"}, new String[][] {
                {"USERS", "PERMANENT", "26650", "32768", usersPercent, "27000", "1", "5768", "C:\\ORADATA\\USERS01.DBF"},
                {"SYSTEM", "PERMANENT", "1240", "32768", "3.8", "1300", "1", "31468", "C:\\ORADATA\\SYSTEM01.DBF"},
                {"TEMP", "TEMPORARY", "12", "32768", ".1", "128", "1", "32640", "D:\\ORADATA\\TEMP01.DBF"}});
        }
        if (u.contains("FROM USER_SEGMENTS GROUP BY")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F", "G", "H", "I"}, new String[][] {{"USERS", null, "412", null, null, null, null, null, null}});
        }
        if (u.contains("FROM DBA_SEGMENTS")) {
            String[][] rows = moreSegments ? new String[][] {
                {"DEMO", "NETWORK_EDGES", "TABLE", "USERS", "310.5", "NETWORK_EDGES"},
                {"DEMO", "EDGES_PK", "INDEX", "USERS", "96", "NETWORK_EDGES"},
                {"ALDI", "FILIALEN", "TABLE", "USERS", "88", "FILIALEN"},
                {"DEMO", "MDRT_1A2B$", "TABLE", "USERS", "46.5", "MDRT_1A2B$"},
                {"ALDI", "SYS_LOB0000081234C00004$$", "LOBSEGMENT", "USERS", "40", "FILIALEN"}}
                : new String[][] {
                    {"DEMO", "NETWORK_EDGES", "TABLE", "USERS", "310.5", "NETWORK_EDGES"},
                    {"ALDI", "FILIALEN", "TABLE", "USERS", "88", "FILIALEN"}};
            return named(new String[] {"A", "B", "C", "D", "E", "F"}, rows);
        }
        if (u.contains("FROM USER_SEGMENTS ORDER BY")) {
            return named(new String[] {"A", "B", "C", "D", "E", "F"}, new String[][] {
                {"DEMO", "NETWORK_EDGES", "TABLE", "USERS", "310.5", "NETWORK_EDGES"}});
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
            String[] cols = {"Index", "Art", "Eindeutig", "Spalten", "Indextyp", "Status", "Domain-Status"};
            String[][] rows = {{"PK_NETWORK_EDGES", "NORMAL", "UNIQUE", "EDGE_ID", null, "VALID", null},
                {"SX_NETWORK_EDGES", "DOMAIN", "NONUNIQUE", "GEOMETRY", "MDSYS.SPATIAL_INDEX_V2", "VALID", "VALID"}};
            if (text) {
                rows = new String[][] {rows[0], {"EDGES_TEXT_IX", "DOMAIN", "NONUNIQUE", "STREET_NAME", "CTXSYS.CONTEXT", "VALID",
                    "VALID"}, rows[1]};
            }
            return named(cols, rows);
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
                    if (rowMillis > 0) {
                        try {
                            Thread.sleep(rowMillis);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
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
        if (u.contains("HOEHEN")) {
            // dreidimensional in SRID 25832: ungerade Zeilen Linien, gerade Zeilen Punkte in SDO_POINT
            double x = 600000 + 100.0 * r;
            double y = 5980000 + 50.0 * r;
            if (u.contains("LINIEN") || r % 2 == 1) {
                return sdo(3002, 25832, null, new int[] {1, 2, 1}, new double[] {x, y, 10 + r, x + 40, y + 20, 11.5 + r});
            }
            return sdo(3001, 25832, new double[] {x, y, 7.25 * r}, null, null);
        }
        if (u.contains("GEMISCHT")) {
            // Punkte und Linien durcheinander
            if (r % 2 == 0) {
                return sdo(2001, 8307, new double[] {r6(10.80 + 0.01 * r), r6(54.00 + 0.005 * r)}, null, null);
            }
        }
        if (u.contains("MEHRPUNKT")) {
            // einzelne Punkte und Mehrfachpunkte
            if (r % 2 == 0) {
                return sdo(2005, 8307, null, new int[] {1, 1, 2}, new double[] {10.8, 54.0, r6(10.8 + 0.01 * r), 54.1});
            }
            return sdo(2001, 8307, new double[] {r6(10.80 + 0.01 * r), r6(54.00 + 0.005 * r)}, null, null);
        }
        if (u.contains("ZWEISRID") && r % 2 == 0) {
            return sdo(2001, 25832, new double[] {600000 + r, 5980000 + r}, null, null);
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
                if (m.getName().equals("getObject") && a != null && a.length == 1 && a[0] instanceof Integer) {
                    String v = rows[row[0]][(Integer) a[0] - 1];
                    if (v != null && v.startsWith("GEO:")) {
                        int id = Integer.parseInt(v.substring(4)) % 1000;
                        return sdo(2001, 8307, new double[] {r6(10.80 + 0.01 * id), r6(54.00 + 0.005 * id)}, null, null);
                    }
                    return v;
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

    // ------------------------------------------------------------------ GeoRaster (Phase 8)

    /** Tabellen mit GeoRaster-Spalte, wie der Katalog sie meldet: Tabelle, Spalte, Zahl der Raster, RDT. */
    public final List<String[]> rasterTables = new ArrayList<String[]>(java.util.Arrays.asList(
            new String[][] {{"GR_SIMPLE", "RASTER", "7", "GR_SIMPLE_RDT"}}));
    /** Bytes, die der letzte Ladeblock als BLOB bekam; -1, solange keiner lief. */
    public volatile long lastBlobBytes = -1;
    /** Der Text des letzten Ladeblocks. */
    public volatile String lastImportBlock;
    /** Schlüssel, den der Ladeblock für die neue Zeile zurückgibt. */
    public int nextRasterId = 42;

    private String[] rasterTable(String name) {
        synchronized (rasterTables) {
            for (String[] t : rasterTables) {
                if (t[0].equals(name)) {
                    return t;
                }
            }
        }
        return null;
    }

    private static String quoted(String u, String before) {
        int i = u.indexOf(before);
        if (i < 0) {
            return "";
        }
        int a = u.indexOf('\'', i + before.length());
        int b = a < 0 ? -1 : u.indexOf('\'', a + 1);
        return b < 0 ? "" : u.substring(a + 1, b);
    }

    /** Antworten auf die Abfragen des Raster-Werkzeugs; {@code null}, wenn die Abfrage keine davon ist. */
    private ResultSet rasterDictionary(String u) throws SQLException {
        ResultSet vector = vectorDictionary(u);
        if (vector != null) {
            return vector;
        }
        if (u.contains("FROM USER_TAB_COLUMNS C") && u.contains("USER_SDO_GEOR_SYSDATA")) {
            synchronized (rasterTables) {
                if (rasterTables.isEmpty()) {
                    return named(new String[] {"TABLE_NAME", "COLUMN_NAME", "RASTER", "RDT"}, new String[0][]);
                }
                return named(new String[] {"TABLE_NAME", "COLUMN_NAME", "RASTER", "RDT"},
                        rasterTables.toArray(new String[0][]));
            }
        }
        if (u.startsWith("SELECT 'C' AS ART")) {
            String table = quoted(u, "WHERE TABLE_NAME =");
            List<String[]> rows = new ArrayList<String[]>();
            String[] known = rasterTable(table);
            if ("GR_SIMPLE".equals(table)) {
                rows.add(new String[] {"C", "RID", "NUMBER", "1"});
                rows.add(new String[] {"C", "RASTER", "SDO_GEORASTER", "2"});
                rows.add(new String[] {"N", known == null ? "0" : known[2], null, "0"});
                rows.add(new String[] {"P", "RID", null, "1"});
                rows.add(new String[] {"R", "GR_SIMPLE_RDT", null, "0"});
            } else if ("OHNE_RASTER".equals(table)) {
                rows.add(new String[] {"C", "ID", "NUMBER", "1"});
                rows.add(new String[] {"N", "0", null, "0"});
            } else if (known != null) {
                rows.add(new String[] {"C", "ID", "NUMBER", "1"});
                rows.add(new String[] {"C", "NAME", "VARCHAR2", "2"});
                rows.add(new String[] {"C", "QUELLE", "VARCHAR2", "3"});
                rows.add(new String[] {"C", "GELADEN", "DATE", "4"});
                rows.add(new String[] {"C", "RASTER", "SDO_GEORASTER", "5"});
                rows.add(new String[] {"N", known[2], null, "0"});
                rows.add(new String[] {"O", table + "_RDT", null, "0"});
                rows.add(new String[] {"P", "ID", null, "1"});
                if (!"0".equals(known[2])) {
                    rows.add(new String[] {"R", table + "_RDT", null, "0"});
                }
                rows.add(new String[] {"T", table + "_BI", null, "0"});
            } else {
                rows.add(new String[] {"N", "0", null, "0"});
            }
            return named(new String[] {"ART", "A", "B", "ORD"}, rows.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT NVL(MAX(")) {
            return rows(new String[][] {{"8"}});
        }
        if (u.startsWith("SELECT MAX(")) {
            return rows(new String[][] {{String.valueOf(nextRasterId)}});
        }
        return rasterReading(u);
    }

    /** Ein Skript hat eine Rastertabelle angelegt: Der Katalog kennt sie ab jetzt. */
    private void noteRasterTable(String u) {
        java.util.regex.Matcher m = Pattern.compile("^CREATE TABLE (\\w+) \\(").matcher(u);
        if (m.find() && u.contains("SDO_GEORASTER") && rasterTable(m.group(1)) == null) {
            synchronized (rasterTables) {
                rasterTables.add(new String[] {m.group(1), "RASTER", "0", null});
            }
        }
    }

    /** Temporäre BLOBs, die angelegt und noch nicht wieder freigegeben sind. */
    public volatile int openBlobs;

    /** Ein temporärer BLOB: zählt, was hineingeschrieben wird. */
    private java.sql.Blob tempBlob() {
        final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        openBlobs++;
        return proxy(java.sql.Blob.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String n = m.getName();
                if (n.equals("setBinaryStream")) {
                    return bytes;
                }
                if (n.equals("length")) {
                    return Long.valueOf(bytes.size());
                }
                if (n.equals("free")) {
                    openBlobs--;
                    return null;
                }
                return fallback(m);
            }
        });
    }

    /** Der Ladeblock des Raster-Werkzeugs: nimmt die Datei als BLOB und gibt den Schlüssel zurück. */
    private CallableStatement rasterCall(final String sql) {
        final boolean[] cancelled = new boolean[1];
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.equals("setBlob")) {
                    lastBlobBytes = ((java.sql.Blob) a[1]).length();
                    return null;
                }
                if (n.equals("cancel")) {
                    cancelled[0] = true;
                    return null;
                }
                if (n.equals("execute")) {
                    synchronized (executed) {
                        executed.add(sql);
                    }
                    lastImportBlock = sql;
                    String u = sql.toUpperCase(Locale.ROOT);
                    if (u.contains("'LANGSAM'")) {
                        for (int i = 0; i < 200 && !cancelled[0]; i++) {
                            Thread.sleep(25);
                        }
                        if (cancelled[0]) {
                            throw new SQLException("ORA-01013: Benutzer hat Abbruch des aktuellen Vorgangs angefordert", "72000", 1013);
                        }
                    }
                    if (u.contains("'GEPACKT'")) {
                        throw new SQLException("ORA-13464: Fehler beim Laden von GeoRaster-Daten: IMG-00705: Unsupported compression.\n"
                                + "ORA-06512: in \"MDSYS.SDO_GEOR\", Zeile 9320", "99999", 13464);
                    }
                    if (u.contains("'KAPUTT'")) {
                        throw new SQLException("ORA-13464: Fehler beim Laden von GeoRaster-Daten: Format nicht unterstützt", "99999", 13464);
                    }
                    java.util.regex.Matcher im = Pattern.compile("INSERT INTO (\\w+)").matcher(u);
                    String table = im.find() ? im.group(1) : "";
                    String[] known = rasterTable(table);
                    if (known != null) {
                        known[2] = String.valueOf(Integer.parseInt(known[2]) + 1);
                        if (known[3] == null) {
                            known[3] = table + "_RDT";
                        }
                    }
                    return Boolean.FALSE;
                }
                if (n.equals("getBigDecimal")) {
                    return new java.math.BigDecimal(nextRasterId);
                }
                return fallback(m);
            }
        });
    }

    /** DBMS_OUTPUT.ENABLE und GET_LINE. */
    private CallableStatement call(final String sql) {
        if (sql.toLowerCase(Locale.ROOT).contains("ctx_report.") || sql.toLowerCase(Locale.ROOT).contains("ctx_thes.export_thesaurus")) {
            return textCall(sql);
        }
        String lower = sql.toLowerCase(Locale.ROOT);
        if (lower.contains("ctx_query.count_hits") || lower.contains("ctx_doc.snippet") || lower.contains("ctx_doc.markup")
                || lower.contains("ctx_doc.tokens") || lower.contains("ctx_query.browse_words") || lower.contains("ctx_query.explain")
                || lower.contains("ctx_query.result_set") || lower.contains("ctx_doc.filter")
                || lower.contains("ctx_entity.extract")) {
            return benchCall(sql);
        }
        if (sql.toUpperCase(Locale.ROOT).contains("SDO_GEOR.IMPORTFROM")) {
            return rasterCall(sql);
        }
        if (sql.toUpperCase(Locale.ROOT).contains("SDO_GEOR.GETRASTERSUBSET")) {
            return subsetCall(sql);
        }
        if (sql.contains("g MDSYS.SDO_GEORASTER;") && sql.contains("g.rasterDataTable")) {
            return rasterRefCall(sql);
        }
        if (sql.contains("SDO_AGGR_MBR") && sql.contains("user_sdo_geom_metadata")) {
            return proxy(CallableStatement.class, new InvocationHandler() {
                @Override
                public Object invoke(Object p, Method m, Object[] a) {
                    if (m.getName().equals("execute")) {
                        synchronized (executed) {
                            executed.add(sql);
                        }
                        vectorMetadata = true;
                        return Boolean.FALSE;
                    }
                    return fallback(m);
                }
            });
        }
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
    // ------------------------------------------------------------------ GeoRaster lesen (Phase 9)

    /** Ein GeoRaster der Stellvertreter-Datenbank: Größe, Lage und eine Regel für die Zellwerte. */
    public static final class FakeRaster {
        public String table = "GR_SIMPLE";
        public String rdt = "GR_SIMPLE_RDT";
        public long id;
        public int rows;
        public int cols;
        public int bands = 1;
        /** Zelltyp, wie Oracle ihn nennt. */
        public String depth = "32BIT_REAL";
        public int srid;
        /** minX, minY, maxX, maxY; {@code null}: ohne Georeferenz. */
        public double[] extent;
        public int maxLevel;
        public Double noData;

        /** Der Wert einer Zelle der vollen Auflösung: ein Hügel in der Mitte, bei Farbbildern ein Verlauf je Band. */
        public double value(int row, int col, int band) {
            if (bands >= 3) {
                return band == 0 ? col * 255 / Math.max(1, cols - 1) : band == 1 ? row * 255 / Math.max(1, rows - 1) : 128;
            }
            if (noData != null && row < 8 && col < 8) {
                return noData.doubleValue();
            }
            double dx = (col + 0.5) / cols - 0.5;
            double dy = (row + 0.5) / rows - 0.5;
            double hill = 120 * Math.exp(-6 * (dx * dx + dy * dy));
            if (depth.endsWith("REAL")) {
                // Rücken und Täler über dem Hügel, damit die Schummerung etwas zu zeigen hat
                return (float) (hill + 9 * Math.sin(col * 0.013) * Math.cos(row * 0.017) + 2.5 * Math.sin(col * 0.019 - row * 0.023));
            }
            return Math.round(hill * 10);
        }

        String xml() {
            StringBuilder sb = new StringBuilder("<georasterMetadata xmlns=\"http://xmlns.oracle.com/spatial/georaster\">");
            sb.append("<objectInfo><rasterType>").append(bands > 1 ? 21001 : 20001).append("</rasterType></objectInfo>");
            sb.append("<rasterInfo><cellRepresentation>UNDEFINED</cellRepresentation><cellDepth>").append(depth).append("</cellDepth>");
            if (noData != null) {
                sb.append("<NODATA><value>").append(noData.doubleValue() == Math.rint(noData) ? String.valueOf(noData.longValue())
                        : noData.toString()).append("</value></NODATA>");
            }
            sb.append("<totalDimensions>").append(bands > 1 ? 3 : 2).append("</totalDimensions>");
            sb.append("<dimensionSize type=\"ROW\"><size>").append(rows).append("</size></dimensionSize>");
            sb.append("<dimensionSize type=\"COLUMN\"><size>").append(cols).append("</size></dimensionSize>");
            if (bands > 1) {
                sb.append("<dimensionSize type=\"BAND\"><size>").append(bands).append("</size></dimensionSize>");
            }
            sb.append("<ULTCoordinate><row>0</row><column>0</column></ULTCoordinate>");
            sb.append("<blocking><type>REGULAR</type><totalRowBlocks>1</totalRowBlocks></blocking>");
            sb.append("<interleaving>BIP</interleaving><pyramid><type>").append(maxLevel > 0 ? "DECREASE" : "NONE").append("</type>");
            if (maxLevel > 0) {
                sb.append("<resampling>BILINEAR</resampling><maxLevel>").append(maxLevel).append("</maxLevel>");
            }
            sb.append("</pyramid><compression><type>DEFLATE</type></compression></rasterInfo></georasterMetadata>");
            return sb.toString();
        }
    }

    /** Die GeoRaster, die sich lesen lassen, nach ihrer Nummer. */
    public final java.util.Map<Long, FakeRaster> rasters = new java.util.LinkedHashMap<Long, FakeRaster>();
    /**
     * Wie die Datenbank das Zellfenster einer Pyramidenstufe meldet: „Stufe"
     * (im Zellraum der Stufe) oder „Stufe 0". Die Dokumentation von Oracle
     * lässt das offen; das Werkzeug muss mit beidem zurechtkommen.
     */
    public volatile String rasterWindowMode = "Stufe";
    /** Die Ausschnitte, die gelesen wurden: „Nummer Stufe x0 y0 x1 y1 → Zeilen x Spalten". */
    public final List<String> rasterReads = new ArrayList<String>();
    /** Text, mit dem das nächste Lesen eines Ausschnitts scheitert; danach wieder leer. */
    public volatile String rasterReadError;
    /** Millisekunden, die jedes Lesen eines Ausschnitts dauert. */
    public volatile int rasterReadMillis;

    {
        FakeRaster a = new FakeRaster();
        a.id = 1;
        a.rows = 1600;
        a.cols = 2400;
        a.srid = 25832;
        a.extent = new double[] {620000, 5986000, 626000, 5990000};
        a.maxLevel = 2;
        a.noData = Double.valueOf(-9999);
        rasters.put(1L, a);
        FakeRaster b = new FakeRaster();
        b.id = 4;
        b.rows = 400;
        b.cols = 800;
        b.depth = "16BIT_U";
        b.srid = 4326;
        b.extent = new double[] {10.70, 53.95, 10.90, 54.05};
        rasters.put(4L, b);
        FakeRaster c = new FakeRaster();
        c.id = 5;
        c.rows = 200;
        c.cols = 300;
        c.bands = 3;
        c.depth = "8BIT_U";
        c.srid = 25832;
        c.extent = new double[] {621000, 5987000, 624000, 5989000};
        rasters.put(5L, c);
        FakeRaster d = new FakeRaster();
        d.id = 6;
        d.rows = 100;
        d.cols = 100;
        d.depth = "16BIT_U";
        rasters.put(6L, d);
    }

    private FakeRaster rasterIn(String u) {
        java.util.regex.Matcher m = Pattern.compile("RASTER_?ID = (\\d+)").matcher(u);
        return m.find() ? rasters.get(Long.valueOf(m.group(1))) : null;
    }

    /** Antworten auf die Abfragen, mit denen die Karte ein GeoRaster öffnet. */
    private ResultSet rasterReading(String u) {
        if (u.startsWith("SELECT TABLE_NAME, COLUMN_NAME FROM USER_SDO_GEOR_SYSDATA WHERE RDT_TABLE_NAME")) {
            FakeRaster r = rasterIn(u);
            boolean known = r != null && u.contains("'" + r.rdt + "'");
            return named(new String[] {"TABLE_NAME", "COLUMN_NAME"},
                    known ? new String[][] {{r.table, "RASTER"}} : new String[0][]);
        }
        if (u.startsWith("SELECT SDO_GEOR.GETMODELSRID(")) {
            FakeRaster r = rasterIn(u);
            if (r == null) {
                return named(new String[] {"A", "B", "C", "D"}, new String[0][]);
            }
            return named(new String[] {"A", "B", "C", "D"}, new String[][] {{r.srid == 0 ? null : String.valueOf(r.srid),
                r.extent == null ? "FALSE" : "TRUE", r.extent == null ? "FALSE" : "TRUE", r.xml()}});
        }
        if (u.startsWith("SELECT SDO_GEOM.SDO_MIN_MBR_ORDINATE(X.G, 1)")) {
            FakeRaster r = rasterIn(u);
            if (r == null || r.extent == null) {
                return named(new String[] {"A", "B", "C", "D"}, new String[][] {{null, null, null, null}});
            }
            return named(new String[] {"A", "B", "C", "D"}, new String[][] {{String.valueOf(r.extent[0]),
                String.valueOf(r.extent[1]), String.valueOf(r.extent[2]), String.valueOf(r.extent[3])}});
        }
        if (u.contains(".RASTERDATATABLE, T.") && u.contains(".RASTERID FROM")) {
            // der Verweis einer gerade geladenen Zeile
            return named(new String[] {"A", "B"}, new String[][] {{"GR_SIMPLE_RDT", "1"}});
        }
        if (u.contains(".RASTERDATATABLE AS RDT")) {
            // die Einzelheiten aus dem Katalog: je Raster eine Zeile mit RDT und RASTER_ID
            List<String[]> out = new ArrayList<String[]>();
            for (FakeRaster r : rasters.values()) {
                out.add(new String[] {String.valueOf(r.id), r.rdt, String.valueOf(r.id), r.srid == 0 ? null : String.valueOf(r.srid),
                    r.extent == null ? "FALSE" : "TRUE", r.rows + " x " + r.cols, String.valueOf(r.bands), r.depth,
                    String.valueOf(r.maxLevel), "DEFLATE"});
            }
            return named(new String[] {"RID", "RDT", "RASTER_ID", "SRID", "GEOREF", "ZEILEN_X_SPALTEN", "BAENDER", "ZELLTIEFE",
                "PYRAMIDEN", "KOMPRESSION"}, out.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT") && u.contains("FROM GR_SIMPLE") && !u.contains("SDO_GEOR.")) {
            return rasterRows();
        }
        return null;
    }

    /** Ein SDO_GEORASTER, wie JDBC es liefert: Typ, Ausdehnung, Rasterdatentabelle, Nummer, Metadaten. */
    public static Struct georaster(String rdt, long id) {
        return struct("MDSYS.SDO_GEORASTER", new Object[] {BigDecimal.valueOf(20001), null, rdt, BigDecimal.valueOf(id), null});
    }

    /**
     * Wie der echte Treiber ohne xdb6.jar: Das Objekt kommt an, aber seine
     * Attribute lassen sich nicht lesen, weil die XML-Metadaten dabei wären.
     * 0: Attribute lesbar; 1: nicht lesbar, die Datenbank antwortet auf die
     * Rückfrage; 2: auch die Rückfrage scheitert.
     */
    public volatile int rasterStructMode;
    /** Wie oft die Rückfrage nach dem Verweis eines GeoRaster kam. */
    public volatile int rasterRefCalls;

    /** Ein SDO_GEORASTER, dessen Attribute sich nicht lesen lassen; es verrät sich nur der Datenbank. */
    private static Struct sealedRaster(final String rdt, final long id) {
        return proxy(Struct.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                if (m.getName().equals("getSQLTypeName")) {
                    return "MDSYS.SDO_GEORASTER";
                }
                if (m.getName().equals("getAttributes")) {
                    throw new SQLException("java.lang.ClassNotFoundException: oracle.xdb.XMLType", "99999", 17001);
                }
                if (m.getName().equals("toString")) {
                    return rdt + "/" + id;
                }
                return fallback(m);
            }
        });
    }

    /** Die Rückfrage: nimmt das Objekt als Bindewert und gibt Rasterdatentabelle und Nummer zurück. */
    private CallableStatement rasterRefCall(final String sql) {
        final String[] ref = new String[1];
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.equals("setObject")) {
                    ref[0] = String.valueOf(a[1]);
                    return null;
                }
                if (n.equals("execute")) {
                    rasterRefCalls++;
                    if (rasterStructMode == 2) {
                        throw new SQLException("ORA-06550: Zeile 4, Spalte 8:\nPLS-00382: Ausdruck hat falschen Typ", "65000", 6550);
                    }
                    return Boolean.FALSE;
                }
                if (n.equals("getString")) {
                    return ref[0].substring(0, ref[0].indexOf('/'));
                }
                if (n.equals("getBigDecimal")) {
                    return new BigDecimal(ref[0].substring(ref[0].indexOf('/') + 1));
                }
                return fallback(m);
            }
        });
    }

    /** {@code SELECT rid, raster FROM gr_simple}: je Raster eine Zeile; eine weitere mit leerem Raster. */
    private ResultSet rasterRows() {
        final List<FakeRaster> list = new ArrayList<FakeRaster>(rasters.values());
        final int[] row = {-1};
        return proxy(ResultSet.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) {
                String n = m.getName();
                if (n.equals("next")) {
                    return Boolean.valueOf(++row[0] <= list.size());
                }
                if (n.equals("getMetaData")) {
                    return meta(new String[] {"RID", "RASTER"}, new int[] {Types.NUMERIC, Types.STRUCT},
                            new String[] {"NUMBER", "MDSYS.SDO_GEORASTER"});
                }
                boolean empty = row[0] >= list.size();
                if (n.equals("getBigDecimal")) {
                    return empty ? new BigDecimal(99) : new BigDecimal(list.get(row[0]).id);
                }
                if (n.equals("getObject")) {
                    return empty ? null : rasterStructMode == 0 ? georaster(list.get(row[0]).rdt, list.get(row[0]).id)
                            : sealedRaster(list.get(row[0]).rdt, list.get(row[0]).id);
                }
                if (n.equals("getStatement")) {
                    return proxy(Statement.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            return m2.getName().equals("getConnection") ? connection() : fallback(m2);
                        }
                    });
                }
                return fallback(m);
            }
        });
    }

    private static void put(java.io.ByteArrayOutputStream out, double v, String depth) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8);
        if (depth.equals("32BIT_REAL")) {
            b.putFloat((float) v);
        } else if (depth.equals("64BIT_REAL")) {
            b.putDouble(v);
        } else if (depth.startsWith("8BIT")) {
            b.put((byte) (long) v);
        } else if (depth.startsWith("16BIT")) {
            b.putShort((short) (long) v);
        } else {
            b.putInt((int) (long) v);
        }
        out.write(b.array(), 0, b.position());
    }

    /** Der Block der Karte: Stufe und Fenster hinein, die Zellen als BLOB und das Zellfenster heraus. */
    private CallableStatement subsetCall(final String sql) {
        final double[] in = new double[6];
        final long[] win = new long[4];
        final byte[][] data = new byte[1][];
        final boolean[] wasNull = new boolean[1];
        return proxy(CallableStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String n = m.getName();
                if (n.equals("setInt") || n.equals("setDouble")) {
                    in[(Integer) a[0]] = ((Number) a[1]).doubleValue();
                    return null;
                }
                if (n.equals("execute")) {
                    synchronized (executed) {
                        executed.add(sql);
                    }
                    if (rasterReadMillis > 0) {
                        Thread.sleep(rasterReadMillis);
                    }
                    String err = rasterReadError;
                    if (err != null) {
                        rasterReadError = null;
                        throw new SQLException(err, "99999", 13464);
                    }
                    FakeRaster r = rasterIn(sql.toUpperCase(Locale.ROOT));
                    if (r == null || r.extent == null) {
                        throw new SQLException("ORA-13484: Dateiformat und/oder Komprimierungstyp werden nicht unterstützt", "99999", 13484);
                    }
                    int level = (int) in[1];
                    if (level > r.maxLevel) {
                        throw new SQLException("ORA-13415: ungültiger oder nicht berücksichtigter Punkt-Parameter (Pyramidenstufe)", "99999", 13415);
                    }
                    int rows = Math.max(1, r.rows >> level);
                    int cols = Math.max(1, r.cols >> level);
                    double cw = (r.extent[2] - r.extent[0]) / r.cols * (1 << level);
                    double ch = (r.extent[3] - r.extent[1]) / r.rows * (1 << level);
                    int c1 = Math.max(0, Math.min(cols - 1, (int) Math.floor((in[2] - r.extent[0]) / cw)));
                    int c2 = Math.max(0, Math.min(cols - 1, (int) Math.floor((in[4] - r.extent[0]) / cw)));
                    int r1 = Math.max(0, Math.min(rows - 1, (int) Math.floor((r.extent[3] - in[5]) / ch)));
                    int r2 = Math.max(0, Math.min(rows - 1, (int) Math.floor((r.extent[3] - in[3]) / ch)));
                    int nb = sql.contains("'1-3'") ? 3 : 1;
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((r2 - r1 + 1) * (c2 - c1 + 1) * nb * 4);
                    for (int row = r1; row <= r2; row++) {
                        for (int col = c1; col <= c2; col++) {
                            for (int b = 0; b < nb; b++) {
                                put(out, r.value(row << level, col << level, b), r.depth);
                            }
                        }
                    }
                    data[0] = out.toByteArray();
                    if ("Stufe 0".equals(rasterWindowMode)) {
                        win[0] = (long) r1 << level;
                        win[1] = (long) c1 << level;
                        win[2] = ((long) (r2 + 1) << level) - 1;
                        win[3] = ((long) (c2 + 1) << level) - 1;
                    } else {
                        win[0] = r1;
                        win[1] = c1;
                        win[2] = r2;
                        win[3] = c2;
                    }
                    synchronized (rasterReads) {
                        rasterReads.add(r.id + " " + level + " " + in[2] + " " + in[3] + " " + in[4] + " " + in[5] + " → "
                                + (r2 - r1 + 1) + " x " + (c2 - c1 + 1));
                    }
                    return Boolean.FALSE;
                }
                if (n.equals("getBlob")) {
                    openBlobs++;
                    return proxy(java.sql.Blob.class, new InvocationHandler() {
                        @Override
                        public Object invoke(Object p2, Method m2, Object[] a2) {
                            if (m2.getName().equals("length")) {
                                return Long.valueOf(data[0].length);
                            }
                            if (m2.getName().equals("getBinaryStream")) {
                                return new java.io.ByteArrayInputStream(data[0]);
                            }
                            if (m2.getName().equals("free")) {
                                openBlobs--;
                                return null;
                            }
                            return fallback(m2);
                        }
                    });
                }
                if (n.equals("getLong")) {
                    wasNull[0] = false;
                    return Long.valueOf(win[(Integer) a[0] - 7]);
                }
                if (n.equals("wasNull")) {
                    return Boolean.valueOf(wasNull[0]);
                }
                return fallback(m);
            }
        });
    }
    // ------------------------------------------------------------------ Vektor (Phase 10)

    /** Die Zeilen, die der Vektor-Import eingefügt hat: je Zeile die Bindewerte in ihrer Reihenfolge. */
    public final List<Object[]> vectorRows = new ArrayList<Object[]>();
    /** Die Einfügeanweisungen des Vektor-Imports. */
    public final List<String> vectorInserts = new ArrayList<String>();
    /** Zeilennummer (ab 1), bei der das Einfügen scheitert; 0: nie. */
    public volatile int vectorFailAt;
    /** Millisekunden, die jeder Stapel dauert. */
    public volatile int vectorBatchMillis;
    public volatile boolean vectorMetadata;
    public volatile int savepointRollbacks;
    private volatile int savepointAt;
    /** Tabellen mit Geometriespalte: Name und die Zeilen, die die Zielprüfung liefert. */
    public final java.util.Map<String, List<String[]>> vectorTables = new java.util.LinkedHashMap<String, List<String[]>>();

    {
        List<String[]> orte = new ArrayList<String[]>();
        orte.add(new String[] {"C", "ID", "NUMBER", "1"});
        orte.add(new String[] {"C", "NAME", "VARCHAR2", "2"});
        orte.add(new String[] {"C", "EINWOHNER", "NUMBER", "3"});
        orte.add(new String[] {"C", "GEOM", "SDO_GEOMETRY", "4"});
        orte.add(new String[] {"P", "ID", null, "1"});
        orte.add(new String[] {"T", "ORTE_ALT_BI", null, "0"});
        orte.add(new String[] {"M", "GEOM", null, "0"});
        orte.add(new String[] {"X", "GEOM", null, "0"});
        vectorTables.put("ORTE_ALT", orte);
        List<String[]> bare = new ArrayList<String[]>();
        bare.add(new String[] {"C", "ID", "NUMBER", "1"});
        bare.add(new String[] {"C", "SHAPE", "SDO_GEOMETRY", "2"});
        bare.add(new String[] {"P", "ID", null, "1"});
        vectorTables.put("OHNE_TRIGGER", bare);
    }

    private ResultSet vectorDictionary(String u) throws SQLException {
        if (u.startsWith("SELECT TABLE_NAME, COLUMN_NAME FROM USER_TAB_COLUMNS WHERE DATA_TYPE = 'SDO_GEOMETRY'")) {
            List<String[]> out = new ArrayList<String[]>();
            synchronized (vectorTables) {
                for (java.util.Map.Entry<String, List<String[]>> e : vectorTables.entrySet()) {
                    for (String[] r : e.getValue()) {
                        if ("C".equals(r[0]) && "SDO_GEOMETRY".equals(r[2])) {
                            out.add(new String[] {e.getKey(), r[1]});
                        }
                    }
                }
            }
            return named(new String[] {"TABLE_NAME", "COLUMN_NAME"}, out.toArray(new String[0][]));
        }
        if (u.startsWith("SELECT 'C' AS ART, COLUMN_NAME AS NAME") && u.contains("USER_SDO_GEOM_METADATA")) {
            String table = quoted(u, "WHERE TABLE_NAME =");
            List<String[]> rows;
            synchronized (vectorTables) {
                rows = vectorTables.get(table);
            }
            // fünfte Spalte: Nachkommastellen (0 bei NUMBER(n) und INTEGER, leer bei bloßem NUMBER)
            List<String[]> wide = new ArrayList<String[]>();
            if (rows != null) {
                for (String[] r : rows) {
                    wide.add(java.util.Arrays.copyOf(r, 5));
                }
            }
            return named(new String[] {"ART", "NAME", "TYP", "NR", "SKALA"}, wide.toArray(new String[0][]));
        }
        if (u.contains("COUNT(*)") && u.contains("USER_SEQUENCES")) {
            // nach einem Lauf von GDAL: Zeilen, größter Schlüssel, Stand der Sequence.
            // Wie Oracle: COUNT und MAX neben einer weiteren Abfrage in derselben Auswahlliste gehen nicht
            if (u.startsWith("SELECT COUNT(")) {
                throw new SQLException("ORA-00937: keine Gruppenfunktion für Einzelgruppe", "42000", 937);
            }
            String table = u.substring(u.lastIndexOf(" FROM ") + 6).replaceAll("\\).*$", "").trim();
            boolean known;
            synchronized (vectorTables) {
                known = vectorTables.containsKey(table);
            }
            return named(new String[] {"A", "B", "C"}, new String[][] {{"3", "3", known ? "1" : null}});
        }
        return null;
    }

    /** Merkt sich eine Tabelle mit Geometriespalte, die ein Skript angelegt hat: Spalten, Schlüssel, Trigger. */
    private void noteVectorTable(String u) {
        java.util.regex.Matcher m = Pattern.compile("^CREATE TABLE (\\w+) \\(").matcher(u);
        if (m.find() && u.contains("SDO_GEOMETRY")) {
            List<String[]> rows = new ArrayList<String[]>();
            java.util.regex.Matcher c = Pattern.compile("\\n\\s+(\\w+)\\s+(NUMBER|VARCHAR2|DATE|TIMESTAMP|CLOB|SDO_GEOMETRY)").matcher(u);
            int nr = 0;
            while (c.find()) {
                rows.add(new String[] {"C", c.group(1), c.group(2), String.valueOf(++nr)});
            }
            rows.add(new String[] {"P", "ID", null, "1"});
            rows.add(new String[] {"T", m.group(1) + "_BI", null, "0"});
            synchronized (vectorTables) {
                vectorTables.put(m.group(1), rows);
            }
        }
    }

    /** Die Einfügeanweisung des Imports: sammelt die Bindewerte je Zeile, übernimmt sie stapelweise. */
    private java.sql.PreparedStatement vectorInsert(final String sql) {
        synchronized (vectorInserts) {
            vectorInserts.add(sql);
        }
        int n = 0;
        for (char ch : sql.toCharArray()) {
            n += ch == '?' ? 1 : 0;
        }
        final int params = n;
        final Object[][] current = {new Object[params]};
        final List<Object[]> batch = new ArrayList<Object[]>();
        return proxy(java.sql.PreparedStatement.class, new InvocationHandler() {
            @Override
            public Object invoke(Object p, Method m, Object[] a) throws Throwable {
                String name = m.getName();
                if (name.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer) {
                    current[0][(Integer) a[0] - 1] = name.equals("setNull") ? null : a[1];
                    return null;
                }
                if (name.equals("addBatch")) {
                    batch.add(current[0]);
                    current[0] = new Object[params];
                    return null;
                }
                if (name.equals("executeBatch")) {
                    if (vectorBatchMillis > 0) {
                        Thread.sleep(vectorBatchMillis);
                    }
                    int[] counts = new int[batch.size()];
                    synchronized (vectorRows) {
                        for (int i = 0; i < batch.size(); i++) {
                            if (vectorFailAt > 0 && vectorRows.size() + 1 == vectorFailAt) {
                                batch.clear();
                                throw new java.sql.BatchUpdateException("ORA-12899: Wert zu groß für Spalte \"DEMO\".\"ORTE\".\"NAME\" "
                                        + "(aktuell: 80, maximal: 50)\n", "72000", 12899, new int[0]);
                            }
                            vectorRows.add(batch.get(i));
                            counts[i] = 1;
                        }
                    }
                    batch.clear();
                    return counts;
                }
                return fallback(m);
            }
        });
    }
}
