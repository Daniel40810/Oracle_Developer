package com.dan.oradev;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpCall;
import com.dan.oradev.mcp.McpPackage;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.ProbeTool;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;

/**
 * Smoke-Test für Phase 39, ohne Datenbank und ohne Claude Desktop. Bisher der Vorversuch: das Protokoll in der neuen
 * (2026-07-28) und der alten Fassung, unlesbare und falsche Anfragen, Abbruch, Passwörter in Antworten, nichts Fremdes auf der
 * Standardausgabe; der Bericht des Vorversuchs mit erfundenen Orten, auch umgeleitet; der Eintrag und die Erweiterung für Claude Desktop.
 */
public final class Phase39SmokeTest {

    private static final String NEW = McpServer.MODERN;
    private static final String META = "\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + NEW + "\","
            + "\"io.modelcontextprotocol/clientInfo\":{\"name\":\"Prüfer\",\"version\":\"1\"},"
            + "\"io.modelcontextprotocol/clientCapabilities\":{}}";
    private static final String HELLO = "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":"
            + "\"%s\",\"capabilities\":{},\"clientInfo\":{\"name\":\"claude-ai\",\"version\":\"0.1\"}}}";

    private static int passed;
    private static int failed;

    private Phase39SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        File tmp = Files.createTempDirectory("oradev39").toFile();
        json();
        modern();
        legacy();
        broken();
        cancel();
        limits();
        process(tmp);
        probe(tmp);
        entry(tmp);
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Stellvertreter

    /** Ein Werkzeug, das Prüfungen braucht: antwortet, scheitert, plaudert ein Passwort aus oder hängt bis zum Abbruch. */
    private static final class Echo extends McpTool {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        int runs;

        Echo() {
            super("echo", "Echo", "Zum Prüfen", true, Param.text("wie", "Was geschehen soll", true, "gut", "problem", "fehler",
                    "geheim", "hängen", "plaudern"), Param.text("text", "Freier Text", false), Param.flag("neu", "Neu lesen"));
        }

        @Override
        protected String run(Map<String, Object> args, McpCall call) throws Exception {
            runs++;
            switch ((String) args.get("wie")) {
                case "problem": throw new Problem("Diese Verbindung ist nicht freigegeben.");
                case "fehler": throw new IllegalStateException("ORA-01017: CREATE USER x IDENTIFIED BY \"Hafen123\"");
                case "geheim": return "```sql\nALTER USER kutter IDENTIFIED BY \"Hafen123\";\npruefe(p_password => 'Hafen123');\n```";
                case "plaudern": System.out.println("Das gehört nicht auf die Standardausgabe"); return "gesagt";
                case "hängen":
                    final CountDownLatch end = new CountDownLatch(1);
                    call.onCancel(end::countDown);
                    started.countDown();
                    end.await(20, TimeUnit.SECONDS);
                    stopped.countDown();
                    return "zu spät";
                default: return "Moin, " + call.getClient() + " · " + call.getVersion() + " · " + args.get("text");
            }
        }
    }

    /** Schickt die Zeilen hinein, schließt die Eingabe und gibt die Antworten zurück. */
    private static List<Object> talk(McpTool tool, StringBuilder log, String... lines) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        new McpServer("test", "Test", "1", "Nur zum Prüfen", Arrays.asList(tool), new PrintStream(err, true, "UTF-8"))
                .serve(new ByteArrayInputStream((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8)), out);
        if (log != null) {
            log.append(new String(err.toByteArray(), StandardCharsets.UTF_8));
        }
        List<Object> l = new ArrayList<Object>();
        for (String s : new String(out.toByteArray(), StandardCharsets.UTF_8).split("\n")) {
            if (!s.isEmpty()) {
                l.add(Json.parse(s));
            }
        }
        return l;
    }

    private static List<Object> talk(String... lines) throws IOException {
        return talk(new Echo(), null, lines);
    }

    private static String ask(Object id, String method, String params) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + JsonWriter.write(id) + ",\"method\":\"" + method + "\",\"params\":{" + params + "}}";
    }

    private static String call(Object id, String arguments, boolean modern) {
        return ask(id, "tools/call", "\"name\":\"echo\",\"arguments\":" + arguments + (modern ? "," + META : ""));
    }

    private static String text(Object answer) {
        List<Object> c = Json.list(answer, "result", "content");
        return c.isEmpty() ? null : Json.text(c.get(0), "text");
    }

    private static int code(Object answer) {
        Double d = Json.number(answer, "error", "code");
        return d == null ? 0 : d.intValue();
    }

    private static boolean isError(Object answer) {
        return Boolean.TRUE.equals(Json.at(answer, "result", "isError"));
    }

    private static Object id(Object answer) {
        return Json.at(answer, "id");
    }

    // ------------------------------------------------------------------ JSON

    private static void json() {
        System.out.println("JSON schreiben");
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("text", "Zeile 1\nZeile 2\t\"Kiel\" C:\\Daten \u0001 \u2028 ø");
        m.put("ganz", 7.0);
        m.put("teil", 2.5);
        m.put("nichts", null);
        m.put("liste", Arrays.asList(1, true, "a"));
        m.put("nan", Double.NaN);
        String s = JsonWriter.write(m);
        check("Eine Zeile, auch mit Umbrüchen im Text", s.indexOf('\n') < 0 && s.indexOf('\u2028') < 0 && s.contains("\\n"));
        check("Der Leser versteht es wieder", m.get("text").equals(Json.text(Json.parse(s), "text"))
                && Json.list(Json.parse(s), "liste").size() == 3);
        check("Ganze Zahlen ohne Komma, NaN als null", s.contains("\"ganz\":7,") && s.contains("\"teil\":2.5") && s.endsWith("\"nan\":null}"));
        check("Emoji bleiben heil, halbe Zeichen stehen maskiert", JsonWriter.write("⚓\uD83D\uDEA2").equals("\"⚓\uD83D\uDEA2\"")
                && JsonWriter.write("x\uD83D").equals("\"x\\ud83d\""));
    }

    // ------------------------------------------------------------------ Neue Fassung

    private static void modern() throws Exception {
        System.out.println("Neue Fassung (" + NEW + ")");
        List<Object> a = talk(ask("d1", "server/discover", META), ask(1, "tools/list", META),
                call(2, "{\"wie\":\"gut\",\"text\":\"Kiel\"}", true), ask(3, "resources/list", META), ask(4, "ping", META));
        check("Fünf Fragen, fünf Antworten", a.size() == 5);
        Object d = find(a, "d1");
        check("server/discover: Fassung, Werkzeuge, Hinweise, Haltbarkeit", Json.list(d, "result", "supportedVersions").equals(Arrays.<Object>asList(NEW))
                && Json.at(d, "result", "capabilities", "tools") instanceof Map && Json.text(d, "result", "instructions") != null
                && Json.number(d, "result", "ttlMs") > 0 && "public".equals(Json.text(d, "result", "cacheScope")));
        Object l = find(a, 1.0);
        Object t = Json.list(l, "result", "tools").get(0);
        check("tools/list: Name, Beschreibung, Schema, Kennzeichen „nur lesend“", "echo".equals(Json.text(t, "name"))
                && Json.text(t, "description") != null && "object".equals(Json.text(t, "inputSchema", "type"))
                && Json.list(t, "inputSchema", "required").equals(Arrays.<Object>asList("wie"))
                && Json.list(t, "inputSchema", "properties", "wie", "enum").size() == 6
                && Boolean.TRUE.equals(Json.at(t, "annotations", "readOnlyHint")));
        boolean all = true;
        for (Object o : Arrays.asList(d, l, find(a, 2.0))) {
            all &= "complete".equals(Json.text(o, "result", "resultType"))
                    && "test".equals(Json.text(o, "result", "_meta", "io.modelcontextprotocol/serverInfo", "name"));
        }
        check("Jede Antwort ist als vollständig gekennzeichnet und nennt den Server", all);
        check("tools/call kommt ohne Begrüßung aus und kennt Absender und Fassung",
                ("Moin, Prüfer 1 · " + NEW + " · Kiel").equals(text(find(a, 2.0))) && !isError(find(a, 2.0)));
        check("Was der Server nicht kann, lehnt er mit -32601 ab", code(find(a, 3.0)) == -32601 && code(find(a, 4.0)) == -32601);

        a = talk(ask(1, "tools/list", META.replace(NEW, "2031-01-01")), ask(2, "tools/list", META.replace("Capabilities", "Cap")),
                ask(3, "tools/list", ""), ask(4, "server/discover", ""));
        check("Unbekannte Fassung: -32022 mit der Liste der bekannten", code(a.get(0)) == -32022
                && Json.list(a.get(0), "error", "data", "supported").equals(Arrays.<Object>asList(NEW))
                && "2031-01-01".equals(Json.text(a.get(0), "error", "data", "requested")));
        check("Fehlt eine Pflichtangabe in _meta: -32602", code(a.get(1)) == -32602 && code(a.get(2)) == -32602 && code(a.get(3)) == -32602);
    }

    private static Object find(List<Object> answers, Object id) {
        for (Object o : answers) {
            if (id.equals(id(o))) {
                return o;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Alte Fassung

    private static void legacy() throws Exception {
        System.out.println("Alte Fassungen");
        for (String v : McpServer.LEGACY) {
            Object h = talk(String.format(HELLO, v)).get(0);
            check("initialize mit " + v + " wird so vereinbart", v.equals(Json.text(h, "result", "protocolVersion"))
                    && "test".equals(Json.text(h, "result", "serverInfo", "name")) && Json.at(h, "result", "resultType") == null);
        }
        Object h = talk(String.format(HELLO, "2023-01-01")).get(0);
        check("Unbekannte alte Fassung: Der Server bietet seine neueste an", "2025-11-25".equals(Json.text(h, "result", "protocolVersion")));

        List<Object> a = talk(ask(9, "ping", ""), String.format(HELLO, "2025-06-18"),
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", ask(1, "ping", ""), ask(2, "tools/list", ""),
                call("drei", "{\"wie\":\"gut\"}", false), ask(4, "prompts/list", ""), call(5, "{\"wie\":\"gut\"}", true));
        check("notifications/initialized bleibt ohne Antwort", a.size() == 7);
        check("ping geht vor und nach der Begrüßung", Json.at(a.get(0), "result") instanceof Map && Json.at(find(a, 1.0), "result") instanceof Map);
        check("tools/list ohne die Felder der neuen Fassung", Json.list(find(a, 2.0), "result", "tools").size() == 1
                && Json.at(find(a, 2.0), "result", "resultType") == null && Json.at(find(a, 2.0), "result", "_meta") == null
                && Json.at(find(a, 2.0), "result", "ttlMs") == null);
        check("tools/call: Kennung als Text kommt als Text zurück", "Moin, claude-ai 0.1 · 2025-06-18 · null".equals(text(find(a, "drei"))));
        check("Nicht angebotene Methode: -32601", code(find(a, 4.0)) == -32601);
        check("Beide Fassungen im selben Prozess", text(find(a, 5.0)).contains(NEW));
    }

    // ------------------------------------------------------------------ Kaputtes

    private static void broken() throws Exception {
        System.out.println("Kaputte und falsche Anfragen");
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            deep.append('[');
        }
        Echo echo = new Echo();
        List<Object> a = talk(echo, null, String.format(HELLO, "2025-11-25"), "{kaputt", deep.toString(), "[1,2]", "", "   ",
                "{\"jsonrpc\":\"2.0\",\"id\":7}", "{\"jsonrpc\":\"2.0\",\"id\":8,\"result\":{}}",
                "{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"ping\"}", "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"ping\",\"params\":[]}",
                ask(10, "tools/call", "\"name\":\"gibtesnicht\""), ask(11, "tools/call", "\"name\":\"echo\",\"arguments\":[]"),
                call(12, "{}", false), call(13, "{\"wie\":\"löschen\"}", false), call(14, "{\"wie\":5}", false),
                call(15, "{\"wie\":\"gut\",\"sql\":\"DROP TABLE x\"}", false), call(16, "{\"wie\":\"gut\",\"neu\":\"ja\"}", false),
                call(17, "{\"wie\":\"gut\"}", false));
        check("Kein JSON, auch 200 000 Klammern tief: -32700, der Server läuft weiter", code(a.get(1)) == -32700 && code(a.get(2)) == -32700
                && !((Map<?, ?>) a.get(1)).containsKey("id") && text(find(a, 17.0)) != null);
        check("Gebündelte Anfragen und fehlende Methode: -32600; leere Zeilen und Antworten übergeht er", code(a.get(3)) == -32600
                && code(a.get(4)) == -32600 && Double.valueOf(7).equals(id(a.get(4))) && find(a, 8.0) == null);
        check("Leere Kennung: -32600, falsche params: -32602", code(a.get(5)) == -32600 && code(find(a, 9.0)) == -32602);
        check("Unbekanntes Werkzeug und falsche arguments: -32602", code(find(a, 10.0)) == -32602 && code(find(a, 11.0)) == -32602);
        check("Fehlende Angabe: Fehlertext, den Claude lesen kann", isError(find(a, 12.0)) && text(find(a, 12.0)).contains("„wie“ fehlt"));
        check("Falsche Auswahl nennt die möglichen", isError(find(a, 13.0)) && text(find(a, 13.0)).contains("gut, problem"));
        check("Falscher Typ und unbekannte Angabe werden abgelehnt", isError(find(a, 14.0)) && isError(find(a, 15.0))
                && text(find(a, 15.0)).contains("„sql“") && isError(find(a, 16.0)));
        check("Abgelehntes erreicht das Werkzeug nie", echo.runs == 1);

        StringBuilder log = new StringBuilder();
        a = talk(new Echo(), log, call(1, "{\"wie\":\"problem\"}", true), call(2, "{\"wie\":\"fehler\"}", true),
                call(3, "{\"wie\":\"geheim\"}", true));
        check("„Nicht freigegeben“ kommt als Fehler des Werkzeugs an", isError(find(a, 1.0))
                && "Diese Verbindung ist nicht freigegeben.".equals(text(find(a, 1.0))));
        check("Eine Ausnahme beendet nichts, ihr Text ist ohne Passwort", isError(find(a, 2.0)) && text(find(a, 2.0)).contains("ORA-01017")
                && !text(find(a, 2.0)).contains("Hafen123"));
        check("Passwörter in Antworten sind maskiert", text(find(a, 3.0)).contains("***") && !text(find(a, 3.0)).contains("Hafen123"));
        check("Die Mitschrift nennt Werkzeug, Größe und Dauer, keinen Inhalt", log.toString().matches("(?s).*echo: \\d+ Zeichen, \\d+ ms.*")
                && !log.toString().contains("Hafen123") && !log.toString().contains("kutter"));
    }

    // ------------------------------------------------------------------ Abbruch

    private static void cancel() throws Exception {
        System.out.println("Abbruch");
        Echo echo = new Echo();
        PipedOutputStream to = new PipedOutputStream();
        PipedInputStream in = new PipedInputStream(to, 65536);
        PipedOutputStream out = new PipedOutputStream();
        BufferedReader from = new BufferedReader(new InputStreamReader(new PipedInputStream(out, 65536), StandardCharsets.UTF_8));
        McpServer server = new McpServer("test", "Test", "1", "", Arrays.<McpTool>asList(echo), new PrintStream(new ByteArrayOutputStream()));
        Thread t = new Thread(() -> {
            try {
                server.serve(in, out);
                out.close();
            } catch (IOException ex) {
                ex.printStackTrace();
            }
        });
        t.start();
        send(to, String.format(HELLO, "2025-11-25"));
        from.readLine();
        send(to, call(1, "{\"wie\":\"hängen\"}", false));
        check("Der lange Aufruf läuft", echo.started.await(10, TimeUnit.SECONDS));
        send(to, ask(2, "ping", ""));
        check("ping antwortet währenddessen", Double.valueOf(2).equals(id(Json.parse(from.readLine()))));
        send(to, call(1, "{\"wie\":\"gut\"}", false));
        check("Dieselbe Kennung zugleich: -32600", code(Json.parse(from.readLine())) == -32600);
        send(to, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":99}}");
        send(to, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":1,\"reason\":\"x\"}}");
        check("Der Abbruch erreicht das Werkzeug", echo.stopped.await(10, TimeUnit.SECONDS));
        send(to, call(3, "{\"wie\":\"gut\"}", false));
        Object next = Json.parse(from.readLine());
        check("Auf den abgebrochenen Aufruf folgt keine Antwort, der nächste geht", Double.valueOf(3).equals(id(next)) && text(next).startsWith("Moin"));
        to.close();
        t.join(10000);
        check("Schließt Claude die Eingabe, endet der Server", !t.isAlive() && from.readLine() == null);
    }

    private static void send(PipedOutputStream to, String line) throws IOException {
        to.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        to.flush();
    }

    private static void limits() throws Exception {
        System.out.println("Große Nachrichten");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 30000; i++) {
            big.append("Möwe ⚓ ");
        }
        Object a = talk(call(1, "{\"wie\":\"gut\",\"text\":" + JsonWriter.write(big.toString()) + "}", true)).get(0);
        check("210 000 Zeichen mit Umlauten hin und zurück", text(a).endsWith(big.toString()));
    }

    // ------------------------------------------------------------------ Als eigener Prozess

    /** Startet das Programm so, wie Claude Desktop es tut, und liest wirklich dessen Standardausgabe. */
    private static void process(File tmp) throws Exception {
        System.out.println("Als eigener Prozess");
        File home = new File(tmp, "daten");
        ProcessBuilder pb = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
                System.getProperty("java.class.path"), "-D" + com.dan.oradev.store.AppPaths.PROP_HOME + "=" + home.getPath(),
                "-Duser.home=" + new File(tmp, "benutzer").getPath(), OracleDeveloperMcp.class.getName());
        pb.environment().remove("APPDATA");
        pb.environment().remove("LOCALAPPDATA");
        pb.redirectError(new File(tmp, "fehlerkanal.txt"));
        Process p = pb.start();
        try {
            p.getOutputStream().write((String.format(HELLO, "2025-11-25") + "\n" + ask(1, "tools/list", "") + "\n"
                    + ask(2, "tools/call", "\"name\":\"vorversuch\",\"arguments\":{}") + "\n").getBytes(StandardCharsets.UTF_8));
            p.getOutputStream().close();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            List<Object> a = new ArrayList<Object>();
            boolean clean = true;
            String line;
            while ((line = r.readLine()) != null) {
                try {
                    a.add(Json.parse(line));
                } catch (IllegalArgumentException ex) {
                    clean = false;
                }
            }
            check("Auf der Standardausgabe steht nur das Protokoll", clean && a.size() == 3);
            check("Ein Werkzeug: „vorversuch“, nicht als „nur lesend“ gekennzeichnet, denn es schreibt",
                    "vorversuch".equals(Json.text(Json.list(find(a, 1.0), "result", "tools").get(0), "name"))
                    && Boolean.FALSE.equals(Json.at(Json.list(find(a, 1.0), "result", "tools").get(0), "annotations", "readOnlyHint")));
            check("Der Bericht kommt mit Umlauten an", text(find(a, 2.0)).contains("(alt, mit Begrüßung)"));
            check("Das Programm endet von selbst, ohne Fehler", p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0);
            check("Das Datenverzeichnis legt der Server nicht an", !home.exists());
            check("Die Mitschrift steht im Fehlerkanal", new String(Files.readAllBytes(new File(tmp, "fehlerkanal.txt").toPath()),
                    StandardCharsets.UTF_8).contains("Begrüßung von claude-ai 0.1"));
        } finally {
            p.destroyForcibly();
        }
        // Was eine Bibliothek ausgibt, darf nicht zwischen die Nachrichten geraten; das Umlenken macht main, hier nur das Werkzeug
        PrintStream old = System.out;
        ByteArrayOutputStream stray = new ByteArrayOutputStream();
        System.setOut(new PrintStream(stray, true, "UTF-8"));
        List<Object> b;
        try {
            b = talk(call(1, "{\"wie\":\"plaudern\"}", true));
        } finally {
            System.setOut(old);
        }
        check("Der Server schreibt nicht über System.out", b.size() == 1 && stray.toString("UTF-8").startsWith("Das gehört nicht"));
    }

    // ------------------------------------------------------------------ Vorversuch

    private static void probe(File tmp) throws Exception {
        System.out.println("Vorversuch");
        File user = new File(tmp, "Users/kutter");
        File roaming = new File(user, "AppData/Roaming");
        File local = new File(user, "AppData/Local");
        File data = new File(roaming, "OracleDeveloper");
        File program = new File(tmp, "exe/OracleDeveloperMCP");
        for (File f : new File[] {data, new File(local, "Packages/Claude_x/LocalCache/Roaming"), new File(local, "Packages/Andere"), program}) {
            f.mkdirs();
        }
        ProfileStore store = new ProfileStore(new File(data, "connections.properties"));
        PasswordVault vault = new MemoryPasswordVault();
        for (String n : new String[] {"FAEHRE", "HAFEN", "BOJE"}) {
            ConnectionProfile p = new ConnectionProfile();
            p.setName(n + "_PROFIL");
            p.setHost("dbhost");
            p.setService("PDBORCL");
            p.setUser(n);
            p.setSavePassword(!n.equals("BOJE"));
            store.save(p);
            if (p.isSavePassword()) {
                vault.store(p.getId(), "Leuchtturm77".toCharArray());
            }
        }
        byte[] before = Files.readAllBytes(new File(data, "connections.properties").toPath());

        String s = text(talk(new ProbeTool(program, roaming, local, user, data, vault), null, String.format(HELLO, "2025-11-25"),
                ask(1, "tools/call", "\"name\":\"vorversuch\"")).get(1));
        check("Absender und Fassung", s.contains("claude-ai 0.1") && s.contains("2025-11-25 (alt, mit Begrüßung)"));
        check("Profile und Tresor: nur Anzahl und ob es geht", s.contains("lesbar, 3, davon mit gemerktem Passwort 2") && s.contains("entschlüsselt"));
        check("Kein Name, kein Rechner, kein Passwort, kein Windows-Benutzer", !s.contains("FAEHRE") && !s.contains("_PROFIL")
                && !s.contains("dbhost") && !s.contains("Leuchtturm77") && !s.contains("kutter"));
        File a = new File(roaming, ProbeTool.ROAMING_DIR + "/" + ProbeTool.FILE);
        File b = new File(user, ".oracledeveloper/" + ProbeTool.FILE);
        check("Zwei Testdateien, keine in den Daten des Programms", a.isFile() && b.isFile() && data.list().length == 1
                && Arrays.equals(before, Files.readAllBytes(new File(data, "connections.properties").toPath())));
        check("Nicht umgeleitet", s.contains("**Umgeleitet:** nein"));
        check("Der Bericht liegt auch neben dem Programm", new String(Files.readAllBytes(new File(program, ProbeTool.FILE).toPath()),
                StandardCharsets.UTF_8).contains("2025-11-25"));

        String o = Phase39Vorversuch.look(program, roaming, local, user);
        check("Von außen: beide sichtbar, danach aufgeräumt", o.contains("In AppData:          sichtbar") && o.contains("Im Benutzerordner:   sichtbar")
                && !a.getParentFile().exists() && !b.getParentFile().exists() && new File(program, "vorversuch_aussen.txt").isFile());

        // Umgeleitet: Windows zeigt dem Server seine Datei am gewohnten Ort, allen anderen nicht
        s = text(talk(new ProbeTool(program, new File(local, "Packages/Claude_x/LocalCache/Roaming"), local, user, data, vault), null,
                ask(1, "tools/call", "\"name\":\"vorversuch\"," + META)).get(0));
        check("Umgeleitet: Der Bericht sagt es und nennt den Ort", s.contains("**Umgeleitet:** ja, nach ~") && s.contains("Claude_x")
                && s.contains("(neu, ohne Begrüßung)"));
        o = Phase39Vorversuch.look(program, roaming, local, user);
        check("Von außen: in AppData nicht sichtbar, im Benutzerordner schon", o.contains("nicht sichtbar, umgeleitet in einen Paketordner")
                && o.contains("Im Benutzerordner:   sichtbar") && o.contains("AppData bleibt für den Server nur zum Lesen"));
        check("Auch die umgeleitete Datei ist weg, die Profile sind noch da", ProbeTool.findRedirected(local, "Kennung") == null
                && Arrays.equals(before, Files.readAllBytes(new File(data, "connections.properties").toPath())));

        PasswordVault bad = new PasswordVault() {
            @Override
            public boolean isPersistent() { return true; }

            @Override
            public void store(String id, char[] password) { }

            @Override
            public char[] load(String id) {
                throw new IllegalStateException("DPAPI-Aufruf fehlgeschlagen");
            }

            @Override
            public void remove(String id) { }
        };
        s = text(talk(new ProbeTool(null, null, null, user, new File(tmp, "leer"), bad), null, ask(1, "tools/call", "\"name\":\"vorversuch\"," + META)).get(0));
        check("Ohne AppData und ohne Profile steht das im Bericht", s.contains("APPDATA fehlt") && s.contains("nicht gefunden")
                && s.contains("übersprungen, APPDATA ist nicht gesetzt") && !new File(tmp, "leer").exists());
        s = text(talk(new ProbeTool(null, roaming, local, user, data, bad), null, ask(1, "tools/call", "\"name\":\"vorversuch\"," + META)).get(0));
        check("Ein Tresor, der sich nicht öffnen lässt, steht im Bericht", s.contains("nicht lesbar: DPAPI-Aufruf fehlgeschlagen"));
        check("Von außen ohne Bericht: sagt, was zuerst zu tun ist", Phase39Vorversuch.look(new File(tmp, "nichts"), roaming, local, user)
                .startsWith("Noch kein Bericht"));
    }

    private static void entry(File tmp) throws Exception {
        System.out.println("Eintrag für Claude Desktop");
        String e = OracleDeveloperMcp.entry("C:\\Projekte\\exe\\OracleDeveloperMCP\\OracleDeveloperMCP.exe");
        Object o = Json.parse("{\"mcpServers\":{\n" + e + "\n}}");
        check("Gültiges JSON, der Pfad stimmt", "C:\\Projekte\\exe\\OracleDeveloperMCP\\OracleDeveloperMCP.exe"
                .equals(Json.text(o, "mcpServers", OracleDeveloperMcp.NAME, "command")));
        check("Lesbar eingerückt", e.split("\n").length == 3 && e.startsWith("    \"oracle-developer\": {"));

        File target = new File(tmp, "OracleDeveloperMCP.mcpb");
        McpPackage.write("C:\\Projekte\\OracleDeveloperMCP.exe", Arrays.<McpTool>asList(new Echo()), target);
        try (ZipFile zip = new ZipFile(target)) {
            Object m = Json.parse(new String(zip.getInputStream(zip.getEntry("manifest.json")).readAllBytes(), StandardCharsets.UTF_8));
            check("Erweiterung: Name, Fassung, Programm und Werkzeuge", OracleDeveloperMcp.NAME.equals(Json.text(m, "name"))
                    && OracleDeveloperMcp.VERSION.equals(Json.text(m, "version"))
                    && "C:\\Projekte\\OracleDeveloperMCP.exe".equals(Json.text(m, "server", "mcp_config", "command"))
                    && "echo".equals(Json.text(Json.list(m, "tools").get(0), "name")));
            BufferedImage icon = ImageIO.read(zip.getInputStream(zip.getEntry(Json.text(m, "icon"))));
            check("Mit Symbol und ohne das Programm selbst", icon.getWidth() == 512 && zip.size() == 3 && target.length() < 500000
                    && zip.getEntry(Json.text(m, "server", "entry_point")) != null);
        }
    }
}
