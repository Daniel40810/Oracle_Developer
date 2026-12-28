package com.dan.oradev;

import com.dan.oradev.conn.ClaudeAccess;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.info.JdbcSource;
import com.dan.oradev.mcp.ConnectionsTool;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.ObjectTool;
import com.dan.oradev.mcp.ObjectsTool;
import com.dan.oradev.sql.Sql;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prüft die Werkzeuge des MCP-Servers gegen die echte Datenbank dieses Rechners, ohne Claude Desktop: „objekte“ und „objekt“ gegen
 * unabhängige Abfragen auf die USER_-Sichten, jede Tabelle, View, PL/SQL-Einheit und Sequenz des Schemas (höchstens
 * {@link #MAX} je Gruppe), dazu ein fremdes Schema und die Nur-Lese-Transaktion. Je Objekt steht eine Zeile mit der Dauer da,
 * am Ende die teuersten Abfragen.
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines Profils (ohne Angabe DB02), dessen Passwort gemerkt ist. Freigegeben sein muss
 * es nicht: Der Lauf gibt eine Kopie in einem eigenen Ordner frei, die Ablage von Oracle_Developer bleibt, wie sie ist.</p>
 */
public final class Phase39Check {

    private static final String PREFERRED = "DB02";
    private static final int MAX = 60;

    private static int passed;
    private static int failed;
    private static List<McpTool> tools;
    /** Jede Abfrage der Werkzeuge mit ihrer Dauer. */
    private static final List<Object[]> QUERIES = Collections.synchronizedList(new ArrayList<Object[]>());
    private static long lastMs;

    private Phase39Check() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
    }

    public static void main(String[] args) throws Exception {
        String wanted = args.length > 0 ? args[0] : PREFERRED;
        ConnectionProfile p = null;
        StringBuilder names = new StringBuilder();
        for (ConnectionProfile c : new ProfileStore().list()) {
            names.append(names.length() == 0 ? "" : ", ").append(c.getName());
            if (c.getName().equalsIgnoreCase(wanted)) {
                p = c;
            }
        }
        if (p == null || !p.isSavePassword()) {
            System.out.println(p == null ? "Das Profil „" + wanted + "“ gibt es nicht. Vorhanden: " + names
                    : "Zu „" + wanted + "“ ist kein Passwort gemerkt; der Server könnte es nicht öffnen.");
            System.exit(1);
        }
        File data = Files.createTempDirectory("oradev39check").toFile();
        p.setClaudeAccess(ClaudeAccess.STRUCTURE);
        new ProfileStore(new File(data, "connections.properties")).save(p);
        McpSessions sessions = new McpSessions(data, new DpapiPasswordVault(), DriverManager::getConnection);
        sessions.setTrace((sql, ms) -> QUERIES.add(new Object[] {ms, sql}));
        tools = Arrays.<McpTool>asList(new ConnectionsTool(sessions), new ObjectsTool(sessions), new ObjectTool(sessions));
        OraSession own = new ConnectionManager().openPrivate(p, new DpapiPasswordVault().load(p.getId()));
        try {
            JdbcSource db = new JdbcSource(own.getConnection(), null);
            System.out.println(own.describe());
            overview(db, p);
            relations(db);
            sources(db);
            others(db);
            foreign(db, own.getCurrentSchema());
            readOnly(own, db);
        } finally {
            own.getConnection().rollback();
            own.getConnection().close();
            sessions.closeAll();
        }
        times();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Ein Aufruf über das Protokoll, so wie Claude ihn macht; Fehler des Werkzeugs beginnen mit „!“. */
    private static String call(String tool, String... args) throws Exception {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        for (int i = 0; i < args.length; i += 2) {
            a.put(args[i], args[i + 1].equals("true") ? (Object) true : args[i + 1]);
        }
        String line = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":" + JsonWriter.write(a)
                + ",\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + McpServer.MODERN + "\",\"io.modelcontextprotocol/clientCapabilities\":{}}}}\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long t0 = System.nanoTime();
        // Das Ende der Eingabe wartet nur fünf Sekunden auf einen Aufruf; hier darf er länger dauern
        PipedOutputStream to = new PipedOutputStream();
        PipedInputStream in = new PipedInputStream(to, 1 << 16);
        McpServer server = new McpServer("pruefung", "Prüfung", "1", "", tools, new PrintStream(new ByteArrayOutputStream()));
        Thread t = new Thread(() -> {
            try {
                server.serve(in, out);
            } catch (IOException ex) {
                ex.printStackTrace();
            }
        });
        t.start();
        to.write(line.getBytes(StandardCharsets.UTF_8));
        to.flush();
        while (out.size() == 0 && System.nanoTime() - t0 < 120000000000L) {
            Thread.sleep(2);
        }
        long ms = (System.nanoTime() - t0) / 1000000;
        to.close();
        t.join();
        lastMs = ms;
        Object answer = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8).trim());
        String s = Json.text(Json.list(answer, "result", "content").get(0), "text");
        return Boolean.TRUE.equals(Json.at(answer, "result", "isError")) ? "!" + s : s;
    }

    /** Zeilen der Tabelle unter dieser Überschrift. */
    private static int rows(String text, String head) {
        Matcher m = Pattern.compile("(?s)## " + Pattern.quote(head) + "\\n\\n\\|[^\\n]*\\n\\|[-|]*\\n((?:\\|[^\\n]*\\n?)*)").matcher(text);
        return m.find() ? m.group(1).trim().split("\\n").length : 0;
    }

    private static int number(JdbcSource db, String sql) throws SQLException {
        return Integer.parseInt(db.query(sql).get(0, 0));
    }

    /** Ein Objekt mit Dauer, gleich nach seinem Aufruf: So ist zu sehen, dass der Lauf weitergeht und wo er hängt. */
    private static void progress(String type, String name) {
        System.out.printf("        %6d ms  %s %s%n", lastMs, type, name);
    }

    /** Die langsamsten Abfragen, gleiche Form zusammengefasst; Namen und Werte zählen dabei nicht. */
    private static void times() {
        System.out.println("Zeiten");
        Map<String, long[]> sum = new LinkedHashMap<String, long[]>();
        long all = 0;
        for (Object[] q : QUERIES) {
            String form = ((String) q[1]).replaceAll("'[^']*'", "?").replaceAll("\\s+", " ");
            long[] s = sum.computeIfAbsent(form, k -> new long[3]);
            long ms = (Long) q[0];
            s[0] += ms;
            s[1]++;
            s[2] = Math.max(s[2], ms);
            all += ms;
        }
        List<Map.Entry<String, long[]>> l = new ArrayList<Map.Entry<String, long[]>>(sum.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        note(QUERIES.size() + " Abfragen, zusammen " + all + " ms. Die teuersten Formen (gesamt, Anzahl, längste):");
        for (Map.Entry<String, long[]> e : l.subList(0, Math.min(8, l.size()))) {
            long[] v = e.getValue();
            String f = e.getKey();
            int from = f.indexOf(" FROM ", Math.max(0, f.indexOf("_vc")));
            System.out.printf("        %7d ms  %4d  %6d ms  %s%n", v[0], v[1], v[2], f.length() <= 150 ? f : f.substring(0, 70) + " … "
                    + f.substring(Math.max(70, from < 0 ? f.length() - 75 : Math.min(from, f.length() - 1)), Math.min(f.length(), Math.max(70, from < 0 ? f.length() - 75 : from) + 75)));
        }
    }

    private static final String SHOWN = " AND secondary = 'N' AND object_name NOT LIKE 'BIN$%'";

    private static void overview(JdbcSource db, ConnectionProfile p) throws Exception {
        System.out.println("Übersicht");
        check("„verbindungen“ nennt das Profil", call("verbindungen").contains("| " + p.getName() + " |"));
        String s = call("objekte");
        int tables = number(db, "SELECT COUNT(*) FROM user_objects WHERE object_type = 'TABLE'" + SHOWN
                + " AND object_name NOT IN (SELECT mview_name FROM user_mviews)");
        check("Tabellen gezählt wie USER_OBJECTS: " + tables, tables == 0 ? !s.contains("| TABLE |") : s.contains("| TABLE | " + tables + " |"));
        int invalid = number(db, "SELECT COUNT(*) FROM user_objects WHERE status = 'INVALID' AND object_type NOT LIKE '%PARTITION'" + SHOWN);
        check("Ungültige wie USER_OBJECTS: " + invalid, invalid == 0 ? s.contains("Kein Objekt ist ungültig") : rows(s, "Ungültig") == Math.min(500, invalid));
        String l = call("objekte", "ungueltig", "true");
        check("„ungueltig“ geht auch allein", !l.startsWith("!"));
        String c = call("objekte", "suche", "ID");
        // Auch Spalten in Kleinschrift zählen: Die Suche unterscheidet Groß und klein mit Absicht nicht
        Set<String> want = new TreeSet<String>();
        for (String[] r : db.query("SELECT table_name, column_name FROM user_tab_columns WHERE UPPER(column_name) LIKE '%ID%'"
                + " AND table_name NOT LIKE 'BIN$%' AND table_name NOT LIKE 'DR$%'").getRows()) {
            want.add(r[0] + "." + r[1]);
        }
        Set<String> got = new TreeSet<String>();
        int at = c.indexOf("## Spalten mit diesem Namen");
        Matcher m = Pattern.compile("(?m)^\\| (\\S.*?) \\| (\\S.*?) \\| .*\\|$").matcher(at < 0 ? "" : c.substring(at));
        while (m.find()) {
            if (!m.group(1).equals("Tabelle oder View")) {
                got.add(m.group(1) + "." + m.group(2));
            }
        }
        Set<String> missing = new TreeSet<String>(want);
        missing.removeAll(got);
        Set<String> extra = new TreeSet<String>(got);
        extra.removeAll(want);
        check("Spaltensuche „ID“ wie USER_TAB_COLUMNS: " + want.size() + (missing.isEmpty() && extra.isEmpty() ? ""
                : ", gefunden " + got.size() + ", es fehlen " + missing + ", zu viel " + extra), want.size() > 200 ? got.size() == 200 : missing.isEmpty() && extra.isEmpty());
    }

    private static List<String[]> names(JdbcSource db, String types) throws SQLException {
        return db.query("SELECT * FROM (SELECT object_name, object_type FROM user_objects WHERE object_type IN (" + types + ")" + SHOWN + " AND generated = 'N'"
                + " ORDER BY object_type, object_name) WHERE ROWNUM <= " + MAX).getRows();
    }

    private static void relations(JdbcSource db) throws Exception {
        System.out.println("Tabellen und Views");
        int n = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] r : names(db, "'TABLE','VIEW'")) {
            if (r[1].equals("TABLE") && number(db, "SELECT COUNT(*) FROM user_mviews WHERE mview_name = " + Sql.lit(r[0])) > 0) {
                continue;
            }
            String s = call("objekt", "name", "\"" + r[0] + "\"", "art", r[1], "ddl", "true");
            progress(r[1], r[0]);
            int cols = number(db, "SELECT COUNT(*) FROM user_tab_columns WHERE table_name = " + Sql.lit(r[0]));
            int fks = number(db, "SELECT COUNT(*) FROM user_constraints WHERE constraint_type = 'R' AND table_name = " + Sql.lit(r[0]));
            int idx = number(db, "SELECT COUNT(*) FROM user_indexes WHERE index_type <> 'LOB' AND table_owner = USER AND table_name = " + Sql.lit(r[0]));
            int trg = number(db, "SELECT COUNT(*) FROM user_triggers WHERE table_owner = USER AND table_name = " + Sql.lit(r[0]));
            boolean ok = !s.startsWith("!") && !s.contains("Nicht lesbar") && rows(s, "Spalten") == cols && rows(s, "Fremdschlüssel") == fks
                    && rows(s, "Indizes") == idx && rows(s, "Trigger") == trg && s.contains("CREATE ") && s.contains("## DDL")
                    && (r[1].equals("TABLE") || s.contains("## Abfrage\n\n```"));
            n++;
            if (!ok) {
                bad.append("\n        ").append(r[0]).append(": ").append(s.contains("Nicht lesbar") ? s.substring(s.indexOf("Nicht lesbar")).split("\n")[0]
                        : "Spalten " + rows(s, "Spalten") + "/" + cols + ", FK " + rows(s, "Fremdschlüssel") + "/" + fks + ", Indizes " + rows(s, "Indizes")
                        + "/" + idx + ", Trigger " + rows(s, "Trigger") + "/" + trg + (s.startsWith("!") ? " " + s : ""));
            }
        }
        check(n + " Tabellen und Views: Spalten, Fremdschlüssel, Indizes, Trigger wie im Dictionary, DDL und Abfrage lesbar" + bad, bad.length() == 0);
    }

    private static void sources(JdbcSource db) throws Exception {
        System.out.println("PL/SQL");
        int n = 0;
        int cut = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] r : names(db, "'PACKAGE','PACKAGE BODY','PROCEDURE','FUNCTION','TRIGGER','TYPE','TYPE BODY'")) {
            String s = call("objekt", "name", "\"" + r[0] + "\"", "art", r[1]);
            progress(r[1], r[0]);
            InfoSource.Rows src = db.query("SELECT text FROM user_source WHERE name = " + Sql.lit(r[0]) + " AND type = " + Sql.lit(r[1]) + " ORDER BY line");
            int errors = number(db, "SELECT COUNT(*) FROM user_errors WHERE name = " + Sql.lit(r[0]) + " AND type = " + Sql.lit(r[1]));
            boolean shortened = s.contains(" von " + src.size() + "\n");
            cut += shortened ? 1 : 0;
            // Die letzte Zeile muss da sein; gekürzter Text nennt stattdessen die wahre Zeilenzahl
            String last = src.isEmpty() || src.get(src.size() - 1, 0) == null ? "" : src.get(src.size() - 1, 0).trim();
            boolean ok = !s.startsWith("!") && !src.isEmpty() && (shortened || s.contains("wrapped") || s.contains(last)) && rows(s, "Kompilierfehler") == errors;
            n++;
            if (!ok) {
                bad.append("\n        ").append(r[1]).append(' ').append(r[0]).append(": ").append(s.split("\n")[0]);
            }
        }
        check(n + " Einheiten: Quelltext vollständig oder als gekürzt bezeichnet (" + cut + "), Fehler wie USER_ERRORS" + bad, bad.length() == 0);
    }

    private static void others(JdbcSource db) throws Exception {
        System.out.println("Übrige");
        int n = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] r : names(db, "'SEQUENCE','INDEX','MATERIALIZED VIEW'")) {
            String s = call("objekt", "name", "\"" + r[0] + "\"", "art", r[1]);
            progress(r[1], r[0]);
            n++;
            if (s.startsWith("!") || s.contains("Nicht lesbar")) {
                bad.append("\n        ").append(r[1]).append(' ').append(r[0]).append(": ").append(s.contains("Nicht lesbar")
                        ? s.substring(s.indexOf("Nicht lesbar")).split("\n")[0] : s);
            }
        }
        check(n + " Sequenzen, Indizes und Materialized Views lesbar" + bad, bad.length() == 0);
        InfoSource.Rows syn = db.query("SELECT * FROM (SELECT synonym_name FROM all_synonyms WHERE owner = 'PUBLIC' AND synonym_name = 'DBMS_OUTPUT')");
        if (!syn.isEmpty()) {
            String s = call("objekt", "name", "dbms_output", "art", "PACKAGE");
            check("Öffentliches Synonym DBMS_OUTPUT führt nach SYS", s.contains("öffentliches Synonym für SYS.DBMS_OUTPUT")
                    && s.toLowerCase().contains("put_line"));
        }
        String s = call("objekt", "name", "GIBTESNICHT_4711");
        check("Unbekannter Name ist ein lesbarer Fehler", s.startsWith("!") && s.contains("gibt es nicht"));
    }

    private static void foreign(JdbcSource db, String own) throws Exception {
        System.out.println("Fremdes Schema");
        InfoSource.Rows r = db.query("SELECT * FROM (SELECT t.owner, t.table_name FROM all_tables t JOIN all_users u ON u.username = t.owner"
                + " WHERE u.oracle_maintained = 'N' AND t.owner <> " + Sql.lit(own) + " AND t.table_name NOT LIKE 'BIN$%' AND t.table_name NOT LIKE 'DR$%'"
                + " ORDER BY t.owner, t.table_name) WHERE ROWNUM = 1");
        if (r.isEmpty()) {
            note("Die Verbindung sieht keine Tabelle eines anderen eigenen Schemas, übersprungen");
            return;
        }
        String s = call("objekt", "name", "\"" + r.get(0, 0) + "\".\"" + r.get(0, 1) + "\"");
        check(r.get(0, 0) + "." + r.get(0, 1) + " mit Spalten", !s.startsWith("!") && rows(s, "Spalten") > 0);
        check("Übersicht von " + r.get(0, 0), call("objekte", "schema", "\"" + r.get(0, 0) + "\"").contains("| TABLE |"));
    }

    /** Dass Oracle in dieser Transaktion wirklich sperrt, an einer Zeilensperre: Sie gelänge sonst und ändert keine Daten. */
    private static void readOnly(OraSession own, JdbcSource db) throws Exception {
        System.out.println("Nur-Lese-Transaktion");
        InfoSource.Rows t = db.query("SELECT table_name FROM user_tables WHERE temporary = 'N' AND nested = 'NO' AND iot_type IS NULL AND secondary = 'N' AND external = 'NO'"
                + " AND table_name NOT IN (SELECT mview_name FROM user_mviews)"
                + " AND table_name NOT LIKE 'DR$%' AND table_name NOT LIKE 'MDRT%' AND ROWNUM = 1");
        if (t.isEmpty()) {
            note("Keine Tabelle zum Prüfen, übersprungen");
            return;
        }
        own.getConnection().rollback();
        db.call("SET TRANSACTION READ ONLY");
        int code = 0;
        try {
            db.query("SELECT 1 FROM " + Sql.name(t.get(0, 0)) + " WHERE ROWNUM = 1 FOR UPDATE");
        } catch (SQLException ex) {
            code = ex.getErrorCode();
        } finally {
            own.getConnection().rollback();
        }
        check("SELECT … FOR UPDATE lehnt Oracle darin ab (ORA-01456): " + code, code == 1456);
    }
}
