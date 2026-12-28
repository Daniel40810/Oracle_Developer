package com.dan.oradev;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSnapshot;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.info.InfoSql;
import com.dan.oradev.info.JdbcSource;
import com.dan.oradev.mcp.ClaudeLinkDialog;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.store.AppPaths;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prüft die acht lesenden Werkzeuge des MCP-Servers gegen die echte Datenbank dieses Rechners, ohne Claude Desktop, und vergleicht sie mit
 * unabhängigen Abfragen: jede Tabelle, View, PL/SQL-Einheit und Sequenz des Schemas (höchstens {@link #MAX} je Gruppe), ein fremdes Schema,
 * die Kapitel von „schema_info“, „aenderungen“ gegen einen eben erstellten Schnappschuss, „plan“, die Abschnitte des Cockpits – mit und,
 * wenn es das Profil ORADEV_MON gibt, auch über die DBA-Sichten – und die Nur-Lese-Transaktion. Je Objekt steht eine Zeile mit der Dauer
 * da, am Ende die teuersten Abfragen. Beispielzeilen liest er, zeigt sie aber nicht.
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines Profils (ohne Angabe DB02), dessen Passwort gemerkt ist. Freigegeben sein muss
 * es nicht: Der Lauf gibt eine Kopie in einem eigenen Ordner frei, die Ablage von Oracle_Developer bleibt, wie sie ist.</p>
 */
public final class Phase39Check {

    private static final String PREFERRED = "DB02";
    private static final String MONITOR = "ORADEV_MON";
    private static final int MAX = 60;

    private static int passed;
    private static int failed;
    private static List<McpTool> tools;
    /** Name des Profils; bei zwei freigegebenen muss der Aufruf eines nennen. */
    private static String name;
    /** Jede Abfrage der Werkzeuge mit ihrer Dauer. */
    private static final List<Object[]> QUERIES = Collections.synchronizedList(new ArrayList<Object[]>());
    /** Die Verbindungen, die der Server geöffnet hat. */
    private static final List<Connection> OPENED = Collections.synchronizedList(new ArrayList<Connection>());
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
        ConnectionProfile monitor = null;
        StringBuilder names = new StringBuilder();
        for (ConnectionProfile c : new ProfileStore().list()) {
            names.append(names.length() == 0 ? "" : ", ").append(c.getName());
            if (c.getName().equalsIgnoreCase(wanted)) {
                p = c;
            }
            if (c.getName().equalsIgnoreCase(MONITOR) && c.isSavePassword()) {
                monitor = c;
            }
        }
        if (p == null || !p.isSavePassword()) {
            System.out.println(p == null ? "Das Profil „" + wanted + "“ gibt es nicht. Vorhanden: " + names
                    : "Zu „" + wanted + "“ ist kein Passwort gemerkt; der Server könnte es nicht öffnen.");
            System.exit(1);
        }
        String before = stand();
        File data = Files.createTempDirectory("oradev39check").toFile();
        ProfileStore copy = new ProfileStore(new File(data, "connections.properties"));
        ClaudeShares shares = new ClaudeShares(new File(data, ClaudeShares.FILE));
        copy.save(p);
        shares.set(p, EnumSet.allOf(ClaudeShare.class));
        if (monitor != null && !monitor.getId().equals(p.getId())) {
            copy.save(monitor);
            shares.set(monitor, EnumSet.of(ClaudeShare.COCKPIT));
        }
        name = p.getName();
        McpSessions sessions = new McpSessions(data, new DpapiPasswordVault(), (url, props) -> {
            Connection c = DriverManager.getConnection(url, props);
            OPENED.add(c);
            return c;
        });
        sessions.setTrace((sql, ms) -> QUERIES.add(new Object[] {ms, sql}));
        tools = OracleDeveloperMcp.tools(sessions, new ScriptInbox(new File(data, "eingang")));
        OraSession own = new ConnectionManager().openPrivate(p, new DpapiPasswordVault().load(p.getId()));
        try {
            JdbcSource db = new JdbcSource(own.getConnection(), null);
            System.out.println(own.describe());
            overview(db, p);
            schemaInfo(db, own);
            changes(data, p, db, own);
            relations(db);
            sources(db);
            others(db);
            foreign(db, own.getCurrentSchema());
            plan(db);
            cockpit(db, monitor);
            readOnly(own, db);
            metadata(own, db);
            leftovers();
        } finally {
            own.getConnection().rollback();
            own.getConnection().close();
            sessions.closeAll();
        }
        check("Profile, Freigaben und Schnappschüsse von Oracle_Developer sind unverändert", before.equals(stand()));
        program();
        times();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Ein Aufruf über das Protokoll, so wie Claude ihn macht; Fehler des Werkzeugs beginnen mit „!“. */
    private static String call(String tool, String... args) throws Exception {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        if (!tool.equals("verbindungen")) {
            a.put("verbindung", name);
        }
        for (int i = 0; i < args.length; i += 2) {
            a.put(args[i], args[i + 1].equals("true") ? (Object) true : args[i].equals("teil") ? (Object) Integer.valueOf(args[i + 1]) : args[i + 1]);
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

    /** Alle Teile einer Antwort hintereinander. */
    private static String whole(String tool, String... args) throws Exception {
        String s = call(tool, args);
        Matcher m = Pattern.compile("^Teil 1 von (\\d+);").matcher(s);
        int n = m.find() ? Integer.parseInt(m.group(1)) : 1;
        StringBuilder sb = new StringBuilder(s);
        for (int i = 2; i <= n; i++) {
            String[] more = Arrays.copyOf(args, args.length + 2);
            more[args.length] = "teil";
            more[args.length + 1] = String.valueOf(i);
            sb.append('\n').append(call(tool, more));
        }
        return sb.toString();
    }

    /** Größe und Zeit aller Dateien, die der Server nur lesen darf. */
    private static String stand() throws IOException {
        StringBuilder sb = new StringBuilder();
        File dir = AppPaths.existingDir();
        for (String n : new String[] {"connections.properties", ClaudeShares.FILE, "vault.properties"}) {
            File f = new File(dir, n);
            sb.append(n).append(' ').append(f.length()).append(' ').append(f.lastModified()).append('\n');
        }
        File info = new File(dir, "claudeinfo");
        if (info.isDirectory()) {
            try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(info.toPath())) {
                w.sorted().forEach(f -> sb.append(f).append(' ').append(f.toFile().isFile() ? f.toFile().length() + " " + f.toFile().lastModified() : "").append('\n'));
            }
        }
        return sb.toString();
    }

    private static void schemaInfo(JdbcSource db, OraSession own) throws Exception {
        System.out.println("Schemata und ihre Beschreibung");
        String s = call("schemata");
        String user = db.query("SELECT USER FROM dual").get(0, 0);
        int tables = number(db, "SELECT COUNT(*) FROM user_objects WHERE object_type = 'TABLE'" + SHOWN + " AND object_name NOT IN (SELECT mview_name FROM user_mviews)");
        progress("schemata", "");
        check("„schemata“: das eigene steht vorn, mit " + tables + " Tabellen", Pattern.compile("\\| " + Pattern.quote(user) + " \\| angemeldet \\| " + tables + " \\|").matcher(s).find());
        s = call("schema_info");
        progress("schema_info", "gelesen");
        check("Steckbrief, Hinweise und Kapitel", s.contains("1 Steckbrief") && s.contains("Hinweise für Claude") && s.contains("| tabellen | 5 Tabellen |"));
        long first = lastMs;
        List<String> missing = new ArrayList<String>();
        String t = whole("schema_info", "kapitel", "tabellen");
        check("Das zweite Kapitel kommt aus dem Speicher: " + lastMs + " statt " + first + " ms", lastMs < Math.max(500, first / 2));
        for (String[] r : db.query("SELECT table_name FROM user_tables WHERE nested = 'NO' AND secondary = 'N' AND dropped = 'NO' AND (iot_type IS NULL OR iot_type = 'IOT')"
                + " AND table_name NOT LIKE 'DR$%' AND table_name NOT LIKE 'MDRT%' AND table_name NOT LIKE 'MDXT%'"
                + " AND table_name NOT IN (SELECT mview_name FROM user_mviews)").getRows()) {
            if (!t.contains(r[0])) {
                missing.add(r[0]);
            }
        }
        check("Kapitel „Tabellen“ nennt jede Tabelle" + (missing.isEmpty() ? "" : ", es fehlen " + missing), missing.isEmpty());
        boolean all = true;
        int chars = 0;
        for (String k : new String[] {"umgebung", "rechte", "objekte", "beziehungen", "code", "spatial", "text", "ddl"}) {
            String c = whole("schema_info", "kapitel", k);
            chars += c.length();
            if (c.startsWith("!")) {
                all = false;
                note(k + ": " + c);
            }
        }
        check("Die übrigen acht Kapitel kommen, zusammen " + chars + " Zeichen", all);
        String x = whole("schema_info", "kapitel", "beispielzeilen");
        progress("schema_info", "beispielzeilen, " + x.length() + " Zeichen (nicht gezeigt)");
        check("Beispielzeilen lesbar", !x.startsWith("!") && x.contains("10 Beispielzeilen"));
    }

    private static void changes(File data, ConnectionProfile p, JdbcSource db, OraSession own) throws Exception {
        System.out.println("Änderungen");
        String user = db.query("SELECT USER FROM dual").get(0, 0);
        String s = call("aenderungen", "schema", "\"" + user + "\"");
        check("Ohne Claude-Info im Ordner sagt es das", s.startsWith("!") && s.contains("noch keine Claude-Info"));
        InfoOptions opt = new InfoOptions(user, true).setProfileName(p.getName());
        InfoReader.Data d = InfoReader.read(db, opt, null, null);
        File dir = InfoSnapshot.dirIn(data, p.getId(), user);
        dir.mkdirs();
        InfoSnapshot.of(d, opt, "Prüflauf.md").save(dir);
        s = whole("aenderungen", "schema", "\"" + user + "\"");
        check("Gegen einen eben erstellten Schnappschuss: keine Änderungen" + (s.contains("keine Änderungen") ? "" : "\n" + s), s.contains("keine Änderungen"));
        List<InfoSnapshot.Ref> real = InfoSnapshot.list(InfoSnapshot.dirIn(AppPaths.existingDir(), p.getId(), user));
        if (real.isEmpty()) {
            note("Zu " + user + " gibt es keine eigene Claude-Info, der Vergleich damit entfällt");
        } else {
            Files.copy(real.get(0).getFile().toPath(), new File(dir, "2999-01-01 000000.txt").toPath());
            s = whole("aenderungen", "schema", "\"" + user + "\"");
            Matcher m = Pattern.compile("Verglichen mit [^\n]*").matcher(s);
            check("Gegen deine letzte Claude-Info: " + (m.find() ? m.group() : s), !s.startsWith("!"));
        }
    }

    private static void plan(JdbcSource db) throws Exception {
        System.out.println("Ausführungsplan");
        InfoSource.Rows t = db.query("SELECT * FROM (SELECT table_name FROM user_tables WHERE temporary = 'N' AND nested = 'NO' AND iot_type IS NULL AND secondary = 'N'"
                + " AND external = 'NO' AND table_name NOT IN (SELECT mview_name FROM user_mviews) AND table_name NOT LIKE 'DR$%' AND table_name NOT LIKE 'MDRT%'"
                + " ORDER BY num_rows DESC NULLS LAST, table_name) WHERE ROWNUM = 1");
        if (t.isEmpty()) {
            note("Keine Tabelle zum Prüfen, übersprungen");
            return;
        }
        String n = Sql.name(t.get(0, 0));
        String s = call("plan", "sql", "SELECT * FROM " + n + " a, " + n + " b;");
        progress("plan", n);
        check("Plan von " + n + " mit sich selbst, ohne Bedingung", !s.startsWith("!") && s.contains("Plan hash value") && s.contains("Schritte, Kosten"));
        check("Ein Kreuzprodukt darin steht unter den Hinweisen", !s.contains("CARTESIAN") || s.contains("Kartesisches Produkt"));
        int before = number(db, "SELECT COUNT(*) FROM " + n);
        s = call("plan", "sql", "DELETE FROM " + n);
        check("DELETE wird nur erklärt: danach noch " + before + " Zeilen", s.contains("DELETE STATEMENT") && number(db, "SELECT COUNT(*) FROM " + n) == before);
        check("Zwei Anweisungen lehnt es ab", call("plan", "sql", "SELECT 1 FROM dual; DELETE FROM " + n).startsWith("!"));
    }

    private static void cockpit(JdbcSource db, ConnectionProfile monitor) throws Exception {
        System.out.println("Cockpit");
        String user = db.query("SELECT USER FROM dual").get(0, 0);
        sections(name, user);
        if (monitor == null) {
            note("Kein Profil " + MONITOR + " mit gemerktem Passwort, der Weg über die DBA-Sichten entfällt");
            return;
        }
        String was = name;
        name = monitor.getName();
        OraSession o = new ConnectionManager().openPrivate(monitor, new DpapiPasswordVault().load(monitor.getId()));
        try {
            sections(name, monitor.getUser().toUpperCase(java.util.Locale.ROOT));
            JdbcSource dba = new JdbcSource(o.getConnection(), null);
            String s = whole("cockpit", "abschnitt", "Speicher");
            int spaces = number(dba, "SELECT COUNT(*) FROM dba_tablespaces");
            check("Speicher: alle " + spaces + " Tablespaces, mit freiem Platz auf dem Laufwerk", s.split("\n\\| ", -1).length - 2 == spaces && s.contains("Laufwerk "));
            check("Die Struktur bleibt an diesem Profil verschlossen", call("objekte").contains("„Struktur und Quelltext“ nicht freigegeben"));
        } finally {
            o.getConnection().close();
            name = was;
        }
    }

    private static void sections(String profile, String user) throws Exception {
        for (CockpitSection c : CockpitSection.all()) {
            String s = whole("cockpit", "abschnitt", c.getTitle());
            boolean ok = !s.startsWith("!");
            if (ok && (c.getKind() == CockpitSection.Kind.SESSIONS || c.getKind() == CockpitSection.Kind.USERS)) {
                ok = s.contains(user);
            }
            check(profile + ", " + c.getTitle() + ": " + lastMs + " ms" + (s.contains("Ohne DBA-Rechte") ? ", eigene Sicht" : s.contains("Nicht zu sehen") ? ", ohne Rechte" : ", DBA-Sicht")
                    + (ok ? "" : ": " + s), ok);
        }
    }

    /** Klärt, was im Voraus offen war: Verträgt DBMS_METADATA eine Nur-Lese-Transaktion? Der Server kommt mit beidem zurecht. */
    private static void metadata(OraSession own, JdbcSource db) throws Exception {
        InfoSource.Rows t = db.query("SELECT table_name, USER FROM user_tables WHERE nested = 'NO' AND secondary = 'N' AND ROWNUM = 1");
        if (t.isEmpty()) {
            return;
        }
        own.getConnection().rollback();
        db.call("SET TRANSACTION READ ONLY");
        try {
            db.callClob(InfoSql.ddlBulk("TABLE", t.get(0, 1), Collections.singletonList(t.get(0, 0))).get(0));
            note("DBMS_METADATA läuft in der Nur-Lese-Transaktion");
        } catch (SQLException ex) {
            note("DBMS_METADATA in der Nur-Lese-Transaktion: ORA-" + ex.getErrorCode() + "; der Server weicht dann aus");
        } finally {
            own.getConnection().rollback();
        }
    }

    /** Nach allen Aufrufen darf in keiner Sitzung des Servers etwas offen sein. */
    private static void leftovers() throws Exception {
        int open = 0;
        int plans = 0;
        for (Connection c : OPENED) {
            if (!c.isClosed()) {
                JdbcSource s = new JdbcSource(c, null);
                open += s.query("SELECT dbms_transaction.local_transaction_id FROM dual").get(0, 0) == null ? 0 : 1;
                plans += number(s, "SELECT COUNT(*) FROM plan_table WHERE statement_id LIKE 'ORADEV\\_%' ESCAPE '\\'");
            }
        }
        check(OPENED.size() + " Sitzungen des Servers: keine offene Transaktion, kein Plan übrig", open == 0 && plans == 0);
    }

    /** Der gebaute Server, gestartet wie von Claude Desktop. */
    private static void program() throws Exception {
        System.out.println("Gebautes Programm");
        File exe = ClaudeLinkDialog.findProgram();
        if (exe == null) {
            note("exe/OracleDeveloperMCP gibt es noch nicht: Ant-Ziel „mcp“");
            return;
        }
        Process p = new ProcessBuilder(exe.getPath()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        p.getOutputStream().write(("{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"Phase39Check\",\"version\":\"1\"}}}\n{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}\n").getBytes(StandardCharsets.UTF_8));
        p.getOutputStream().close();
        String[] l = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim().split("\n");
        String version = l.length < 2 ? null : Json.text(Json.parse(l[0]), "result", "serverInfo", "version");
        int n = l.length < 2 ? 0 : Json.list(Json.parse(l[1]), "result", "tools").size();
        if (!OracleDeveloperMcp.VERSION.equals(version)) {
            note("exe/OracleDeveloperMCP ist Version " + version + ", der Quelltext " + OracleDeveloperMcp.VERSION + ": Claude Desktop beenden, Ant-Ziel „mcp“ starten");
            return;
        }
        check("Version " + version + " mit " + n + " Werkzeugen", n == tools.size());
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
