package com.dan.oradev.film;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dan.oradev.info.InfoSql;
import com.dan.oradev.sql.OraError;

/**
 * Sitzt zwischen Programm und JDBC-Treiber und schreibt mit, was gefragt und geantwortet wird: SQL, Parameter,
 * Ergebnis. Sie bekommt die Verbindung erst, wenn sie steht; Anmeldedaten sieht sie nicht. Durch lässt sie nur, was
 * liest: Alles andere weist sie ab, bevor es die Datenbank erreicht. Eine Ausnahme gibt es auf Wunsch
 * ({@link #erlaubePlan()}): den Ausführungsplan, der kurz in der Plantabelle der Sitzung steht.
 */
final class Aufnahme {

    private final File datei;
    private BufferedWriter aus;
    private final Map<String, String> zuletzt = new HashMap<>();
    private boolean an = true;
    private int anzahl;
    private int fehler;
    private boolean plan;
    /** Was in der Datei nicht stehen soll (Rechnername, Windows-Benutzer), und was stattdessen dort steht. */
    private final Map<Pattern, String> schonen = new LinkedHashMap<>();
    /** Ändert eine Antwort, bevor sie in die Datei kommt; das Programm bekommt die echte. */
    private BiConsumer<String, List<List<Object>>> bearbeiten;

    Aufnahme(File datei) {
        this.datei = datei;
    }

    /** Lässt den Ausführungsplan zu, genau so, wie das Programm ihn holt und wieder löscht. */
    Aufnahme erlaubePlan() {
        plan = true;
        return this;
    }

    /** Dieses Wort steht nie in der Datei; Groß- und Kleinschreibung sind gleich. */
    Aufnahme schone(String wort, String dafuer) {
        if (wort != null && wort.length() > 2 && !wort.equalsIgnoreCase(dafuer)) {
            schonen.put(Pattern.compile("(?<![\\p{L}\\p{N}_])" + Pattern.quote(wort) + "(?![\\p{L}\\p{N}_])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE),
                    Matcher.quoteReplacement(dafuer));
        }
        return this;
    }

    Aufnahme bearbeite(BiConsumer<String, List<List<Object>>> wie) {
        bearbeiten = wie;
        return this;
    }

    private String geschont(String text) {
        String t = text;
        for (Map.Entry<Pattern, String> e : schonen.entrySet()) {
            t = e.getKey().matcher(t).replaceAll(e.getValue());
        }
        return t;
    }

    /** Eine Kopie der Antwort ohne die geschonten Wörter. */
    private Object geschont(Object o) {
        if (o instanceof String t) {
            return geschont(t);
        }
        if (o instanceof List<?> l) {
            List<Object> n = new ArrayList<>(l.size());
            l.forEach(x -> n.add(geschont(x)));
            return n;
        }
        if (o instanceof Map<?, ?> m) {
            Map<Object, Object> n = new LinkedHashMap<>();
            m.forEach((k, v) -> n.put(k, geschont(v)));
            return n;
        }
        return o;
    }

    File datei() {
        return datei;
    }

    synchronized int anzahl() {
        return anzahl;
    }

    synchronized int fehler() {
        return fehler;
    }

    /** Eine Zeile, die keine Antwort der Datenbank ist: Abschnitt, Version, Ende. */
    synchronized void notiz(String art, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("art", art);
        m.put("text", text);
        zeile(Json.schreib(m));
    }

    private void zeile(String s) {
        if (!an) {
            return;
        }
        try {
            if (aus == null) {
                datei.getAbsoluteFile().getParentFile().mkdirs();
                aus = Files.newBufferedWriter(datei.toPath(), StandardCharsets.UTF_8);
            }
            aus.write(s);
            aus.write('\n');
            aus.flush();
        } catch (IOException e) {
            an = false;
            System.err.println("Mitschnitt nicht schreibbar: " + e);
        }
    }

    boolean schreibt() {
        return an;
    }

    synchronized void schluss() {
        an = false;
        try {
            if (aus != null) {
                aus.close();
            }
        } catch (IOException e) {
            System.err.println("Mitschnitt nicht geschlossen: " + e);
        }
    }

    /** Gleiche Frage mit gleicher Antwort steht nur einmal in der Datei; nur bei den Zeilen von DBMS_OUTPUT zählt jede. */
    private synchronized void merke(String art, String sql, List<Object> parameter, Map<String, Object> antwort, long ms) {
        Map<String, Object> frage = new LinkedHashMap<>();
        frage.put("art", art);
        frage.put("sql", sql);
        frage.put("p", parameter);
        String f = Json.schreib(frage);
        if (!schonen.isEmpty() || bearbeiten != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> ohne = (Map<String, Object>) geschont(antwort);
            antwort = ohne;
        }
        if (bearbeiten != null && antwort.get("zeilen") instanceof List<?> z) {
            @SuppressWarnings("unchecked")
            List<List<Object>> zeilen = (List<List<Object>>) z;
            bearbeiten.accept(sql, zeilen);
        }
        String a = Json.schreib(antwort);
        anzahl++;
        if (antwort.containsKey("fehler")) {
            fehler++;
        }
        if (Abspieler.ZEILE.equals(sql) ? leereZeile(antwort) : a.equals(zuletzt.put(f, a))) {
            return;
        }
        frage.putAll(antwort);
        frage.put("ms", ms);
        zeile(Json.schreib(frage));
    }

    /** Der Aufruf, mit dem DBMS_OUTPUT sagt, dass nichts mehr kommt. */
    private static boolean leereZeile(Map<String, Object> antwort) {
        return antwort.get("aus") instanceof Map<?, ?> m && m.get("2") != null && Ergebnis.zahl(m.get("2")).signum() != 0;
    }

    // ------------------------------------------------------------------ JDBC

    Connection verbindung(Connection echt) throws SQLException {
        DatabaseMetaData md = echt.getMetaData();
        notiz("version", md.getDatabaseMajorVersion() + "." + md.getDatabaseMinorVersion());
        return (Connection) huelle(Connection.class, echt, (m, a) -> {
            if (a != null && a.length > 0 && a[0] instanceof String sql && m.getName().startsWith("prepare")) {
                pruefe(sql);
            }
            Object o = rufe(m, echt, a);
            return switch (m.getName()) {
                case "createStatement" -> anweisung(Statement.class, (Statement) o, null);
                case "prepareStatement" -> anweisung(PreparedStatement.class, (Statement) o, (String) a[0]);
                case "prepareCall" -> anweisung(CallableStatement.class, (Statement) o, (String) a[0]);
                default -> o;
            };
        });
    }

    /** So holt das Programm einen Plan: erklären, lesen, löschen. Erklärt wird nur, was selbst liest. */
    private static final Pattern PLAN = Pattern.compile("(?s)EXPLAIN PLAN SET STATEMENT_ID = '" + Abspieler.PLAN + "' FOR (.*)");
    private static final Pattern PLAN_WEG = Pattern.compile("DELETE FROM plan_table WHERE statement_id = '" + Abspieler.PLAN + "'");

    void pruefe(String sql) throws SQLException {
        if (plan) {
            Matcher m = PLAN.matcher(sql);
            if (m.matches()) {
                pruefeLesend(m.group(1));
                return;
            }
            if (PLAN_WEG.matcher(sql).matches()) {
                return;
            }
        }
        pruefeLesend(sql);
    }

    /** Ohne Schema, Objektart und Namen: So lässt sich vergleichen, ob es derselbe Block ist. Der Filter kann Hunderte Namen haben, darum {@code *+}. */
    private static String gerippe(String block) {
        return block.replaceAll("(?m)^/\\* CI:ddlbulk:\\w+ \\*/", "").replaceAll("'(?:[^']|'')*+'", "'?'");
    }

    /** Der Block, mit dem die Claude-Info die DDL liest. Er schreibt nichts, auch nicht an der Sitzung. */
    private static final Set<String> LIEST_DDL = Set.of(gerippe(InfoSql.ddlBulk("TABLE", "X", List.of("Y")).get(0)),
            gerippe(InfoSql.ddlBulk("INDEX", "X", List.of("Y")).get(0)));

    /** Abfragen, das Abholen von DBMS_OUTPUT und das Lesen der DDL gehen durch, sonst nichts. */
    static void pruefeLesend(String sql) throws SQLException {
        if (sql.startsWith("/* CI:ddlbulk:") && LIEST_DDL.contains(gerippe(sql))) {
            return;
        }
        String s = sql.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)--.*$", " ").trim().toUpperCase(Locale.ROOT);
        boolean liest = (s.startsWith("SELECT") || s.startsWith("WITH") || s.startsWith("(")) && !s.matches("(?s).*\\bFOR\\s+UPDATE\\b.*")
                || s.startsWith("BEGIN DBMS_OUTPUT.");
        if (!liest) {
            throw new SQLException("Der Mitschnitt liest nur; diese Anweisung hat er nicht ausgeführt.", "99999", 20000);
        }
    }

    private Object anweisung(Class<?> k, Statement echt, String vorbereitet) {
        Map<Integer, Object> ein = new TreeMap<>();
        Map<Integer, Integer> aus = new TreeMap<>();
        Map<Integer, Object> antwort = new HashMap<>();
        String[] sql = {vorbereitet};
        boolean[] leer = {false};
        return huelle(k, echt, (m, a) -> {
            String n = m.getName();
            if (n.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer i && vorbereitet != null) {
                ein.put(i, n.equals("setNull") ? null : a[1] instanceof Clob c ? c.getSubString(1, (int) c.length()) : a[1]);
                return rufe(m, echt, a);
            }
            if (n.equals("registerOutParameter")) {
                aus.put((Integer) a[0], a[1] instanceof Integer t ? t : Types.VARCHAR);
                return rufe(m, echt, a);
            }
            if (n.equals("addBatch") && a != null && a.length > 0) {
                pruefe((String) a[0]);
            }
            if (n.startsWith("execute")) {
                if (vorbereitet == null && a != null && a.length > 0) {
                    sql[0] = (String) a[0];
                    pruefe(sql[0]);
                }
                antwort.clear();
                long t0 = System.currentTimeMillis();
                Object o;
                try {
                    o = rufe(m, echt, a);
                } catch (SQLException e) {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("text", e.getMessage());
                    f.put("status", e.getSQLState());
                    f.put("nummer", e.getErrorCode());
                    OraError lesbar = OraError.of(e);
                    if (lesbar.getPosition() >= 0) {
                        f.put("stelle", lesbar.getPosition());
                    }
                    merke(art(k), sql[0], werte(ein), Map.of("fehler", f), System.currentTimeMillis() - t0);
                    throw e;
                }
                long ms = System.currentTimeMillis() - t0;
                if (o instanceof ResultSet rs) {
                    return abfrage(k, sql[0], ein, rs, ms);
                }
                if (Boolean.TRUE.equals(o)) {
                    return o; // das Ergebnis holt getResultSet
                }
                Map<String, Object> r = new LinkedHashMap<>();
                if (!aus.isEmpty()) {
                    Map<String, Object> w = new LinkedHashMap<>();
                    for (Map.Entry<Integer, Integer> e : aus.entrySet()) {
                        Object x = ausgabe((CallableStatement) echt, e.getKey(), e.getValue());
                        antwort.put(e.getKey(), x);
                        w.put(String.valueOf(e.getKey()), x);
                    }
                    r.put("aus", w);
                } else {
                    r.put("anzahl", 0);
                }
                merke(art(k), sql[0], werte(ein), r, ms);
                return o;
            }
            if (n.equals("getResultSet")) {
                return abfrage(k, sql[0], ein, (ResultSet) rufe(m, echt, a), 0);
            }
            if (n.equals("wasNull") && !aus.isEmpty()) {
                return leer[0];
            }
            if (n.startsWith("get") && a != null && a.length == 1 && a[0] instanceof Integer i && aus.containsKey(i)) {
                Object x = antwort.get(i);
                leer[0] = x == null;
                return Ergebnis.als(n.substring(3), x, aus.get(i));
            }
            return rufe(m, echt, a);
        });
    }

    private ResultSet abfrage(Class<?> k, String sql, Map<Integer, Object> ein, ResultSet rs, long ms) throws SQLException {
        Ergebnis e;
        try (rs) {
            e = Ergebnis.lies(rs);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        e.nach(r);
        merke(art(k), sql, werte(ein), r, ms);
        return e.alsResultSet();
    }

    private static Object ausgabe(CallableStatement cs, int i, int art) throws SQLException {
        return switch (art) {
            case Types.CLOB, Types.NCLOB -> Ergebnis.text(cs.getClob(i));
            case Types.INTEGER -> {
                int z = cs.getInt(i);
                yield cs.wasNull() ? null : BigDecimal.valueOf(z);
            }
            case Types.NUMERIC, Types.DECIMAL, Types.BIGINT, Types.DOUBLE, Types.FLOAT -> cs.getBigDecimal(i);
            default -> cs.getString(i);
        };
    }

    private static String art(Class<?> k) {
        return k == CallableStatement.class ? "aufruf" : "anweisung";
    }

    static List<Object> werte(Map<Integer, Object> ein) {
        List<Object> l = new ArrayList<>();
        for (Object o : ein.values()) {
            l.add(o == null || o instanceof BigDecimal ? o : o instanceof Timestamp || o instanceof java.sql.Date ? o.toString()
                    : o instanceof Integer || o instanceof Long || o instanceof Double ? new BigDecimal(o.toString()) : o.toString());
        }
        return l;
    }

    // ------------------------------------------------------------------

    interface Griff {
        Object ruf(Method m, Object[] a) throws Throwable;
    }

    private static Object huelle(Class<?> k, Object echt, Griff g) {
        return Proxy.newProxyInstance(Aufnahme.class.getClassLoader(), new Class<?>[] {k}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return "equals".equals(m.getName()) ? p == a[0] : rufe(m, echt, a);
            }
            return g.ruf(m, a);
        });
    }

    private static Object rufe(Method m, Object ziel, Object[] a) throws Throwable {
        try {
            return m.invoke(ziel, a);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
