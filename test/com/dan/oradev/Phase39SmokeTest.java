package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShareDialog;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSnapshot;
import com.dan.oradev.mcp.ChangesTool;
import com.dan.oradev.mcp.ClaudeLinkDialog;
import com.dan.oradev.mcp.CockpitTool;
import com.dan.oradev.mcp.ConnectionsTool;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpCall;
import com.dan.oradev.mcp.McpJournal;
import com.dan.oradev.mcp.McpPackage;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.ObjectTool;
import com.dan.oradev.mcp.ObjectsTool;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.PlanTool;
import com.dan.oradev.mcp.SchemaInfoTool;
import com.dan.oradev.mcp.SchemasTool;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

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
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 39, ohne Datenbank und ohne Claude Desktop. Das Protokoll in der neuen (2026-07-28) und der alten Fassung,
 * unlesbare und falsche Anfragen, Abbruch, Passwörter in Antworten, nichts Fremdes auf der Standardausgabe; der Eintrag und die Erweiterung
 * für Claude Desktop. Die Freigabe mit vier Häkchen je Verbindung und ihre Dialoge; die Sitzungen des Servers (nur freigegebene,
 * Nur-Lese-Transaktion, abgelehntes Passwort, zurückgenommene Freigabe); die acht lesenden Werkzeuge; das Protokoll auf der Platte.
 * „worksheet“ prüft {@link Phase40SmokeTest}, die echte Datenbank {@link Phase39Check}.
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
        System.setProperty(AppPaths.PROP_HOME, new File(tmp, "programm").getPath());
        json();
        modern();
        legacy();
        broken();
        cancel();
        limits();
        process(tmp);
        entry(tmp);
        shares(tmp);
        dialogs(tmp);
        window(tmp);
        sessions(tmp);
        pages();
        schemas(tmp);
        schemaInfo(tmp);
        objects(tmp);
        object(tmp);
        changes(tmp);
        plan(tmp);
        cockpit(tmp);
        journal(tmp);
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
                    + ask(2, "tools/call", "\"name\":\"cockpit\",\"arguments\":{\"abschnitt\":\"Speicher\"}") + "\n"
                    + ask(3, "tools/call", "\"name\":\"verbindungen\"") + "\n").getBytes(StandardCharsets.UTF_8));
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
            check("Auf der Standardausgabe steht nur das Protokoll", clean && a.size() == 4);
            StringBuilder names = new StringBuilder();
            for (Object t : Json.list(find(a, 1.0), "result", "tools")) {
                names.append(Json.text(t, "name")).append(Boolean.TRUE.equals(Json.at(t, "annotations", "readOnlyHint")) ? "+ " : "- ");
            }
            check("Neun Werkzeuge, alle außer „worksheet“ mit „nur lesend“: " + names,
                    names.toString().equals("verbindungen+ schemata+ schema_info+ objekte+ objekt+ aenderungen+ plan+ cockpit+ worksheet- "));
            check("Ohne Freigabe sagt „verbindungen“, wo der Benutzer sie erteilt", !isError(find(a, 3.0))
                    && text(find(a, 3.0)).startsWith("Keine Verbindung ist für Claude freigegeben") && text(find(a, 3.0)).contains("„Für Claude freigeben …“"));
            check("Die anderen lehnen ab, mit Umlauten in beide Richtungen", isError(find(a, 2.0)) && text(find(a, 2.0)).contains("für Claude freigegeben"));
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

    // ------------------------------------------------------------------ Freigabe

    /** Welche Häkchen ein Profil in der Ablage eines {@link Bench} bekommt. */
    private static final Map<String, Set<ClaudeShare>> WANTED = new HashMap<String, Set<ClaudeShare>>();

    private static ConnectionProfile profile(String name, String user, ClaudeShare... shares) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("PDBORCL");
        p.setUser(user);
        p.setSavePassword(true);
        WANTED.put(p.getId(), set(shares));
        return p;
    }

    private static Set<ClaudeShare> set(ClaudeShare... shares) {
        Set<ClaudeShare> s = EnumSet.noneOf(ClaudeShare.class);
        s.addAll(Arrays.asList(shares));
        return s;
    }

    private static void shares(File tmp) throws Exception {
        System.out.println("Freigabe je Verbindung");
        File f = new File(tmp, "freigabe.properties");
        ClaudeShares s = new ClaudeShares(f);
        ConnectionProfile p = profile("Hafen", "hafen");
        check("Neue Profile sind nicht freigegeben, und Lesen legt keine Datei an", s.of(p).isEmpty() && !f.exists());
        s.set(p, set(ClaudeShare.STRUCTURE, ClaudeShare.SAMPLES));
        check("Die Ablage merkt sich die Häkchen", new ClaudeShares(f).of(p).equals(set(ClaudeShare.STRUCTURE, ClaudeShare.SAMPLES)));
        ConnectionProfile monitor = profile("Monitor", "oradev_mon");
        s.set(monitor, set(ClaudeShare.COCKPIT, ClaudeShare.SAMPLES));
        check("Beispielzeilen nur zusammen mit der Struktur", new ClaudeShares(f).of(monitor).equals(set(ClaudeShare.COCKPIT)));

        boolean blocked = true;
        for (String u : new String[] {"system", "SYS", "\"SYSTEM\"", "lotse[system]", " sys "}) {
            ConnectionProfile x = profile("x", u);
            blocked &= ClaudeShares.blocked(x) != null && refused(s, x);
        }
        ConnectionProfile dba = profile("x", "lotse");
        dba.setRole(ConnectionRole.SYSDBA);
        check("SYSTEM, SYS und jede Anmelderolle lassen sich nicht freigeben, auch nicht auf Umwegen", blocked && refused(s, dba));
        check("Ähnliche Namen trifft das nicht", ClaudeShares.blocked(profile("x", "SYSTEMATIK")) == null);
        String text = read(f);
        Files.write(f.toPath(), (text + "\n" + dba.getId() + "=STRUCTURE,COCKPIT\n").getBytes(StandardCharsets.ISO_8859_1));
        check("Auch von Hand in die Datei geschrieben gilt es nicht", new ClaudeShares(f).of(dba).isEmpty());

        ConnectionProfile moved = p.copy();
        moved.setHost("produktion");
        ConnectionProfile other = p.copy();
        other.setUser("werft");
        ConnectionProfile renamed = p.copy();
        renamed.setName("Hafen (neu)");
        renamed.setHost("LOCALHOST");
        s = new ClaudeShares(f);
        check("Zeigt das Profil auf ein anderes Ziel, gilt die Freigabe nicht; umbenennen darf man es", s.of(moved).isEmpty() && s.of(other).isEmpty()
                && s.of(renamed).size() == 2 && !s.dropStale(renamed) && s.dropStale(moved) && new ClaudeShares(f).of(p).isEmpty());
        Files.write(f.toPath(), text.replace("STRUCTURE,SAMPLES", "ALLES").getBytes(StandardCharsets.ISO_8859_1));
        boolean unknown = new ClaudeShares(f).of(p).isEmpty();
        Files.write(f.toPath(), "kaputt=\\uZZZZ".getBytes(StandardCharsets.ISO_8859_1));
        check("Unbekannte Häkchen und eine kaputte Datei heißen: nichts freigegeben", unknown && new ClaudeShares(f).of(p).isEmpty());
        s = new ClaudeShares(f);
        s.set(p, set(ClaudeShare.STRUCTURE));
        s.set(p, set());
        check("Zurückgenommen steht nichts mehr da", !read(f).contains(p.getId()));
    }

    private static boolean refused(ClaudeShares s, ConnectionProfile p) throws IOException {
        try {
            s.set(p, set(ClaudeShare.COCKPIT));
            return false;
        } catch (IllegalArgumentException ex) {
            return s.of(p).isEmpty();
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1);
    }

    // ------------------------------------------------------------------ Dialoge

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(UiTask r) throws Exception {
        Exception[] err = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception ex) {
                err[0] = ex;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
    }

    /** Legt den Dialog aus und malt ihn; mit {@code -Dbilder=ORDNER} auch in eine Datei. */
    private static void paint(java.awt.Window w, String name) throws IOException {
        w.pack();
        BufferedImage i = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB);
        w.paint(i.createGraphics());
        String dir = System.getProperty("bilder");
        if (dir != null) {
            ImageIO.write(i, "png", new File(dir, name + ".png"));
        }
    }

    private static void dialogs(File tmp) throws Exception {
        System.out.println("Dialoge");
        ui(() -> {
            ConnectionProfile p = profile("Hafen", "hafen");
            ClaudeShareDialog d = new ClaudeShareDialog(null, p, set());
            boolean none = true;
            boolean told = true;
            for (ClaudeShare s : ClaudeShare.values()) {
                none &= !d.getBox(s).isSelected();
                told &= s.getExplanation().length() > 60;
            }
            check("Vier Häkchen, keines vorbelegt, unter jedem steht, was es bedeutet", none && told && ClaudeShare.values().length == 4);
            check("„Beispielzeilen“ geht erst mit „Struktur und Quelltext“", !d.getBox(ClaudeShare.SAMPLES).isEnabled());
            d.set(ClaudeShare.STRUCTURE, true);
            d.set(ClaudeShare.SAMPLES, true);
            paint(d.getDialog(), "freigeben");
            boolean both = d.getBox(ClaudeShare.SAMPLES).isEnabled();
            d.set(ClaudeShare.STRUCTURE, false);
            check("Ohne sie fällt es wieder weg", both && !d.getBox(ClaudeShare.SAMPLES).isSelected());
            d.set(ClaudeShare.COCKPIT, true);
            d.getSaveButton().doClick();
            check("Speichern liefert die Häkchen", set(ClaudeShare.COCKPIT).equals(d.getResult()));

            p.setSavePassword(false);
            d = new ClaudeShareDialog(null, p, set());
            check("Ohne gemerktes Passwort geht es nicht, und der Dialog sagt warum", d.getMessage().contains("„Passwort merken“") && !d.getSaveButton().isEnabled()
                    && !d.getBox(ClaudeShare.STRUCTURE).isEnabled());
            d = new ClaudeShareDialog(null, p, set(ClaudeShare.STRUCTURE));
            check("Zurücknehmen geht trotzdem", d.getSaveButton().isEnabled());
            check("SYSTEM: gesperrt mit Grund", new ClaudeShareDialog(null, profile("Wartung", "system"), set()).getMessage().contains("lassen sich nicht freigeben"));
            d = new ClaudeShareDialog(null, profile("Monitor", "oradev_mon"), set(ClaudeShare.COCKPIT));
            String quiet = d.getMessage().trim();
            d.set(ClaudeShare.STRUCTURE, true);
            check("ORADEV_MON: Warnung bei der Struktur, denn der Benutzer darf alle Tabellen lesen", quiet.isEmpty() && d.getMessage().contains("darf alle Tabellen lesen"));
        });

        File data = new File(tmp, "anbindung");
        data.mkdirs();
        ConnectionProfile a = profile("Hafen", "hafen");
        ConnectionProfile b = profile("Werft", "werft");
        ClaudeShares s = new ClaudeShares(new File(data, ClaudeShares.FILE));
        s.set(b, set(ClaudeShare.STRUCTURE, ClaudeShare.COCKPIT));
        File log = new File(data, "protokoll");
        log.mkdirs();
        Files.write(new File(log, "mcp-2026-11.log").toPath(), "2026-11-30 23:59:00\tschemata\tWerft\tok\t12 ms\t100 Zeichen\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(log, "mcp-2026-12.log").toPath(), ("2026-12-01 08:00:00\tobjekt\tWerft\tok\t80 ms\t2100 Zeichen\nabgerissen\n"
                + "2026-12-28 09:00:00\tplan\tWerft\tFehler\t5 ms\t60 Zeichen\n").getBytes(StandardCharsets.UTF_8));
        File exe = new File(tmp, "exe/OracleDeveloperMCP/OracleDeveloperMCP.exe");
        ui(() -> {
            ClaudeLinkDialog d = new ClaudeLinkDialog(null, Arrays.asList(a, b), s, log, exe);
            paint(d.getDialog(), "anbindung");
            check("Claude-Anbindung: nur Freigegebenes, mit Häkchen", d.getReleased().getRowCount() == 1 && "Werft".equals(d.getReleased().getValueAt(0, 0))
                    && "Struktur, Cockpit".equals(d.getReleased().getValueAt(0, 2)));
            check("Der fertige Eintrag zum Kopieren", exe.getPath().equals(Json.text(Json.parse("{" + d.getEntry() + "}"), OracleDeveloperMcp.NAME, "command")));
            check("Die letzten Aufrufe, neueste zuerst, über den Monat hinaus, ohne kaputte Zeilen", d.getCalls().getRowCount() == 3
                    && "plan".equals(d.getCalls().getValueAt(0, 1)) && "schemata".equals(d.getCalls().getValueAt(2, 1)));
            d = new ClaudeLinkDialog(null, Arrays.asList(a), s, new File(tmp, "nirgends"), null);
            check("Ohne Freigabe, Aufrufe und Server steht da, was zu tun ist", d.getHints().get(0).contains("Rechtsklick") && d.getHints().get(1).equals("Noch keine.")
                    && d.getEntry().contains("Ant-Ziel „mcp“"));
        });
    }

    private static String labels(JPopupMenu m) {
        StringBuilder sb = new StringBuilder();
        for (java.awt.Component c : m.getComponents()) {
            sb.append(c instanceof JMenuItem ? ((JMenuItem) c).getText() + "|" : "");
        }
        return sb.toString();
    }

    private static void window(File tmp) throws Exception {
        System.out.println("Hauptfenster");
        FakeDb db = new FakeDb();
        ConnectionManager manager = new ConnectionManager((url, props) -> db.connection());
        ProfileStore store = new ProfileStore(new File(tmp, "mw39.properties"));
        ConnectionProfile p = profile("Hafen", "hafen");
        store.save(p);
        File file = new File(AppPaths.existingDir(), ClaudeShares.FILE);
        MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(tmp, "mw39-set.properties")), store, new MemoryPasswordVault(), manager);
            check("Befehl „Claude-Anbindung …“ im Menü Verbindung, ohne Tastenkonflikt", w[0].getBefehle().finde("conn.claude") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
            ConnectionsView v = w[0].getConnectionsView();
            check("Kontextmenü „Für Claude freigeben …“, auch ohne offene Verbindung", labels(v.popupFor(v.nodeAt(p.getId()))).contains(ConnectionsView.SHARE_WITH_CLAUDE + "|"));
            check("Nicht freigegeben: Im Baum steht nur die Anmeldung", v.caption(p).equals("HAFEN@PDBORCL"));
            w[0].setShareAsker(d -> null);
            w[0].shareWithClaude(p);
            boolean untouched = !file.exists();
            w[0].setShareAsker(d -> set(ClaudeShare.STRUCTURE));
            w[0].shareWithClaude(p);
            check("Abbrechen ändert nichts, Speichern schreibt in eine eigene Datei", untouched && read(file).contains(p.getId() + "=STRUCTURE")
                    && !read(new File(tmp, "mw39.properties")).contains("STRUCTURE"));
            check("Danach steht die Freigabe im Baum", v.caption(p).equals("HAFEN@PDBORCL · Claude: Struktur"));
            w[0].getUserHost().removeConnection(p);
            check("Mit der Verbindung verschwindet die Freigabe", !read(file).contains(p.getId()));
            w[0].shutdown();
        });
    }

    // ------------------------------------------------------------------ Sitzungen des Servers

    private static final String PASSWORD = "Leuchtturm77";

    /** Eine Ablage mit diesen Profilen, der Tresor im Speicher, die Datenbank als Stellvertreter. */
    private static final class Bench {
        final File data;
        final ProfileStore store;
        final ClaudeShares shares;
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        final FakeCatalogDb db;
        final McpSessions sessions;

        Bench(File data, FakeCatalogDb db, ConnectionProfile... profiles) throws Exception {
            data.mkdirs();
            this.data = data;
            this.db = db;
            store = new ProfileStore(new File(data, "connections.properties"));
            shares = new ClaudeShares(new File(data, ClaudeShares.FILE));
            for (ConnectionProfile p : profiles) {
                store.save(p);
                shares.set(p, WANTED.get(p.getId()));
                vault.store(p.getId(), PASSWORD.toCharArray());
            }
            sessions = new McpSessions(data, vault, db::open);
        }

        Object ask(McpTool tool, String arguments) throws IOException {
            return talk(tool, null, Phase39SmokeTest.ask(1, "tools/call", "\"name\":\"" + tool.getName() + "\",\"arguments\":" + arguments + "," + META)).get(0);
        }

        String objects(String arguments) throws IOException {
            return text(ask(new ObjectsTool(sessions), arguments));
        }

        String object(String arguments) throws IOException {
            return text(ask(new ObjectTool(sessions), arguments));
        }
    }

    private static void sessions(File tmp) throws Exception {
        System.out.println("Sitzungen des Servers");
        ConnectionProfile harbour = profile("Hafen", "hafen", ClaudeShare.STRUCTURE);
        ConnectionProfile secret = profile("Tresorraum", "geheimrat");
        ConnectionProfile yard = profile("Werft", "werft", ClaudeShare.STRUCTURE, ClaudeShare.COCKPIT);
        Bench b = new Bench(new File(tmp, "s1"), FakeCatalogDb.harbour(), harbour, secret, yard);

        String s = text(b.ask(new ConnectionsTool(b.sessions), "{}"));
        check("„verbindungen“ nennt die freigegebenen mit ihren Häkchen", s.contains("| Hafen | HAFEN@PDBORCL | Struktur |") && s.contains("| Werft | WERFT@PDBORCL | Struktur, Cockpit |"));
        check("Von anderen erfährt Claude nichts, geöffnet wird nichts", !s.contains("Tresorraum") && !s.contains("GEHEIMRAT") && b.db.logins.isEmpty());

        Object o = b.ask(new ObjectsTool(b.sessions), "{\"verbindung\":\"Tresorraum\"}");
        Object none = b.ask(new ObjectsTool(b.sessions), "{\"verbindung\":\"Gibtesnicht\"}");
        check("Nicht freigegeben und nicht vorhanden klingen gleich", isError(o) && isError(none) && b.db.logins.isEmpty()
                && text(o).replace("Tresorraum", "X").equals(text(none).replace("Gibtesnicht", "X")) && text(o).contains("„Hafen“, „Werft“"));
        check("Ohne Angabe bei mehreren fragt der Server nach", b.objects("{}").contains("„verbindung“ muss eine nennen"));

        s = b.objects("{\"verbindung\":\"hafen\"}");
        List<String> log = b.db.since(0);
        int begin = log.indexOf("SET TRANSACTION READ ONLY");
        check("Vor der ersten Abfrage beginnt eine Nur-Lese-Transaktion, danach folgt ein Rollback", s.startsWith("# Schema HAFEN") && begin > 0
                && log.get(begin - 1).equals("ROLLBACK") && log.get(begin + 1).startsWith("SELECT") && log.get(log.size() - 1).equals("ROLLBACK"));
        check("Angemeldet mit dem Passwort aus dem Tresor, in V$SESSION unter eigenem Namen", PASSWORD.equals(b.db.logins.get(0).getProperty("password"))
                && "Oracle_Developer MCP".equals(b.db.logins.get(0).getProperty("v$session.program")));
        b.objects("{\"verbindung\":\"HAFEN@PDBORCL\"}");
        check("Der zweite Aufruf nimmt dieselbe Sitzung, auch über die Anmeldung", b.db.logins.size() == 1 && b.db.openConnections == 1);

        b.shares.set(harbour, Collections.<ClaudeShare>emptySet());
        s = b.objects("{\"verbindung\":\"Hafen\"}");
        check("Zurückgenommen: gilt sofort, die Sitzung ist zu", s.contains("nicht freigegeben") && b.db.openConnections == 0);
        check("Bleibt eine übrig, gilt sie ohne Angabe", b.objects("{}").startsWith("# ") && b.db.logins.size() == 2);
        b.db.dead = true;
        s = b.objects("{}");
        b.db.dead = false;
        check("Reißt die Verbindung ab, steht der Fehler da, und der nächste Aufruf meldet sich neu an", s.contains("ORA-03113") && b.db.openConnections == 0
                && b.objects("{}").startsWith("# ") && b.db.logins.size() == 3);
        b.sessions.closeAll();
        check("Am Ende ist alles geschlossen", b.db.openConnections == 0);

        b = new Bench(new File(tmp, "s2"), FakeCatalogDb.harbour(), harbour);
        b.db.loginError = new SQLException("ORA-01017: invalid username/password; logon denied", "72000", 1017);
        s = b.objects("{}");
        String again = b.objects("{}");
        check("Abgelehntes Passwort: nur ein Versuch, damit das Konto nicht gesperrt wird", s.contains("ORA-01017") && again.contains("nicht noch einmal")
                && b.db.logins.size() == 1 && !s.contains(PASSWORD));
        b.db.loginError = null;
        File stamp = new File(b.data, "vault.properties");
        Files.write(stamp.toPath(), new byte[] {'#'});
        check("Nach dem Speichern eines neuen Passworts versucht er es wieder", b.objects("{}").startsWith("# Schema HAFEN"));
        b.vault.remove(harbour.getId());
        b.sessions.closeAll();
        check("Kein Passwort im Tresor: sagt, wo man es hinterlegt", b.objects("{}").contains("liegt kein Passwort im Tresor"));

        // Abbruch: die laufende Abfrage hört wirklich auf
        b = new Bench(new File(tmp, "s3"), FakeCatalogDb.harbour(), harbour);
        b.db.hang = "COUNT(*)";
        PipedOutputStream to = new PipedOutputStream();
        PipedInputStream in = new PipedInputStream(to, 65536);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        McpServer server = new McpServer("test", "Test", "1", "", Arrays.<McpTool>asList(new ObjectsTool(b.sessions)), new PrintStream(new ByteArrayOutputStream()));
        Thread t = new Thread(() -> {
            try {
                server.serve(in, out);
            } catch (IOException ex) {
                ex.printStackTrace();
            }
        });
        t.start();
        send(to, ask(1, "tools/call", "\"name\":\"objekte\",\"arguments\":{}," + META));
        boolean hanging = b.db.hanging.await(10, TimeUnit.SECONDS);
        send(to, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":1}}");
        boolean stopped = b.db.cancelled.await(10, TimeUnit.SECONDS);
        b.db.hang = null;
        send(to, ask(2, "tools/call", "\"name\":\"objekte\",\"arguments\":{}," + META));
        to.close();
        t.join(10000);
        String answers = new String(out.toByteArray(), StandardCharsets.UTF_8);
        check("Ein Abbruch hält die Abfrage in der Datenbank an, die Sitzung bleibt brauchbar", hanging && stopped && !answers.contains("\"id\":1,")
                && answers.contains("# Schema HAFEN") && b.db.logins.size() == 1);
    }

    // ------------------------------------------------------------------ Teile

    private static void pages() throws Exception {
        System.out.println("Lange Antworten");
        java.lang.reflect.Method split = Class.forName("com.dan.oradev.mcp.McpPages").getDeclaredMethod("split", String.class, int.class);
        split.setAccessible(true);
        StringBuilder sb = new StringBuilder("# Titel\n\nVorweg.\n\n");
        for (int i = 1; i <= 6; i++) {
            sb.append("## Abschnitt ").append(i).append("\n\n").append("Text ".repeat(30)).append("\n\n");
        }
        sb.append("## Tabelle\n\n| Nr | Wert |\n|---:|---|\n");
        for (int i = 1; i <= 60; i++) {
            sb.append("| ").append(i).append(" | Zeile ").append(i).append(" |\n");
        }
        sb.append("\n## Code\n\n```sql\n");
        for (int i = 1; i <= 60; i++) {
            sb.append("# kein Titel ").append(i).append(";\n");
        }
        sb.append("```\n\n## Schluss\n\nEnde.");
        @SuppressWarnings("unchecked")
        List<String> l = (List<String>) split.invoke(null, sb.toString(), 500);
        boolean size = true;
        boolean fences = true;
        boolean tables = true;
        StringBuilder all = new StringBuilder();
        for (String t : l) {
            size &= t.length() <= 560;
            fences &= t.split("```", -1).length % 2 == 1;
            tables &= !t.startsWith("| ") || t.startsWith("| Nr | Wert |\n|---:|---|\n");
            all.append(t).append('\n');
        }
        boolean complete = true;
        for (int i = 1; i <= 60; i++) {
            complete &= all.toString().contains("| " + i + " | Zeile " + i + " |") && all.toString().split("# kein Titel " + i + ";", -1).length == 2;
        }
        check("Kein Teil zu groß, nichts fehlt, nichts doppelt: " + l.size() + " Teile", size && complete && all.toString().contains("Ende."));
        check("Geteilt wird vor Überschriften; Code-Zäune sind je Teil geschlossen, Tabellen haben wieder ihren Kopf", fences && tables && l.get(1).startsWith("## Abschnitt"));
        check("Was passt, bleibt ganz", ((List<?>) split.invoke(null, "kurz", 500)).size() == 1);
    }

    // ------------------------------------------------------------------ schemata

    private static void schemas(File tmp) throws Exception {
        System.out.println("Werkzeug „schemata“");
        Bench b = new Bench(new File(tmp, "c1"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        b.db.rule("all_users u", "Schema,Hinweis,Tabellen,Views,Programme,Ungültig", new String[] {"HAFEN", "angemeldet", "2", "1", "3", "1"},
                new String[] {"WERFT", null, "7", "0", "0", null});
        String s = text(b.ask(new SchemasTool(b.sessions), "{}"));
        check("Schemata mit Umfang, das eigene gekennzeichnet", s.contains("| HAFEN | angemeldet | 2 | 1 | 3 | 1 |") && s.contains("| WERFT |  | 7 | 0 | 0 |  |"));
        check("Oracles eigene bleiben draußen", b.db.log.toString().contains("oracle_maintained = 'N'"));
    }

    // ------------------------------------------------------------------ schema_info

    private static void schemaInfo(File tmp) throws Exception {
        System.out.println("Werkzeug „schema_info“");
        ConnectionProfile p = profile("Demo", "demo", ClaudeShare.STRUCTURE);
        Bench b = new Bench(new File(tmp, "i1"), FakeCatalogDb.demo(), p);
        McpTool tool = new SchemaInfoTool(b.sessions);
        String s = text(b.ask(tool, "{}"));
        check("Ohne Kapitel: Steckbrief, Hinweise und Inhaltsverzeichnis mit Größen", s.startsWith("# DEMO\n") && s.contains("## " + InfoComposer.CH_BRIEF)
                && s.contains("### " + InfoComposer.HINTS) && s.contains("## Kapitel") && s.matches("(?s).*\\| tabellen \\| 5 Tabellen \\| \\d{3,} \\|.*")
                && !s.contains("## " + InfoComposer.CH_TABLES));
        check("Beispielzeilen sind nicht freigegeben: Das steht im Verzeichnis, gelesen wird keine", s.contains("| beispielzeilen | 10 Beispielzeilen | nicht freigegeben |")
                && !b.db.info.executed.toString().contains("CI:sample"));
        int reads = b.db.info.executed.size();
        InfoReader.Data d = InfoReader.read(new FakeInfoSource(), new InfoOptions("DEMO", true), null, null);
        String whole = InfoMarkdown.render(InfoComposer.compose(d, new InfoOptions("DEMO", true).setProfileName("Demo"), -1));
        boolean same = true;
        for (String[] k : new String[][] {{"umgebung", InfoComposer.CH_ENV}, {"rechte", InfoComposer.CH_RIGHTS}, {"objekte", InfoComposer.CH_OBJECTS},
                {"tabellen", InfoComposer.CH_TABLES}, {"beziehungen", InfoComposer.CH_RELATIONS}, {"code", InfoComposer.CH_CODE}, {"spatial", InfoComposer.CH_SPATIAL},
                {"text", InfoComposer.CH_TEXT}, {"ddl", InfoComposer.CH_DDL}}) {
            String c = text(b.ask(tool, "{\"kapitel\":\"" + k[0] + "\"}"));
            same &= c.contains("## " + k[1]) && whole.contains(c.substring(c.indexOf("## " + k[1])));
        }
        check("Jedes Kapitel wörtlich wie in der Claude-Info", same);
        check("Das zweite Kapitel kommt aus dem Speicher", b.db.info.executed.size() == reads);
        b.ask(tool, "{\"kapitel\":\"tabellen\",\"neu_lesen\":true}");
        check("„neu_lesen“ liest neu", b.db.info.executed.size() == 2 * reads);
        Object o = b.ask(tool, "{\"kapitel\":\"beispielzeilen\"}");
        check("Beispielzeilen ohne Häkchen: abgelehnt", isError(o) && text(o).contains("keine Beispielzeilen freigegeben") && !b.db.info.executed.toString().contains("CI:sample"));
        b.shares.set(p, set(ClaudeShare.STRUCTURE, ClaudeShare.SAMPLES));
        check("Mit Häkchen: erst beim Abruf gelesen", text(b.ask(tool, "{}")).contains("wird erst beim Abruf gelesen") && !b.db.info.executed.toString().contains("CI:sample"));
        s = text(b.ask(tool, "{\"kapitel\":\"beispielzeilen\"}"));
        check("Und dann mit den Werten", s.contains("Niendorf") && s.contains("## " + InfoComposer.CH_SAMPLES));
        b.shares.set(p, set(ClaudeShare.STRUCTURE));
        check("Häkchen zurückgenommen: Auch die gemerkten gibt es nicht mehr", isError(b.ask(tool, "{\"kapitel\":\"beispielzeilen\"}")));
        check("„teil“ über das Ende hinaus sagt, wie viele es gibt", text(b.ask(tool, "{\"kapitel\":\"rechte\",\"teil\":9}")).contains("nur einen Teil"));
        boolean harmless = true;
        for (String sql : b.db.log) {
            String q = sql.replaceAll("/\\*.*?\\*/", "").trim();
            harmless &= q.equals("ROLLBACK") || q.startsWith("SELECT") || q.startsWith("WITH") || q.equals("SET TRANSACTION READ ONLY") || q.contains("DBMS_METADATA");
        }
        check("In allen Aufrufen nur SELECT, Rollback und DBMS_METADATA", harmless);
        check("Kein Schnappschuss, kein Ordner in den Daten des Programms", !new File(b.data, "claudeinfo").exists() && !new File(AppPaths.existingDir(), "claudeinfo").exists());

        b = new Bench(new File(tmp, "i2"), FakeCatalogDb.demo(), profile("Demo", "demo", ClaudeShare.STRUCTURE));
        b.db.strict = true;
        s = text(b.ask(new SchemaInfoTool(b.sessions), "{\"kapitel\":\"ddl\"}"));
        List<String> log = b.db.log;
        check("Lehnt Oracle DBMS_METADATA in der Nur-Lese-Transaktion ab, läuft es ohne sie, danach gilt sie wieder", s.contains("CREATE TABLE") && !s.contains("ORA-01456")
                && log.lastIndexOf("SET TRANSACTION READ ONLY") > log.indexOf("SET TRANSACTION READ ONLY") && log.get(log.size() - 1).equals("ROLLBACK"));
        b.db.info.on("CI:objcount");
        o = b.ask(new SchemaInfoTool(b.sessions), "{\"schema\":\"leer\"}");
        check("Leeres oder unbekanntes Schema: Fehler mit den möglichen Gründen", isError(o) && text(o).contains("In „LEER“ ist nichts zu sehen"));
        b.db.info.cancelAt = "CI:columns";
        b.db.info.on("CI:objcount", new String[] {"TABLE", "4", "0"});
        s = text(b.ask(new SchemaInfoTool(b.sessions), "{\"neu_lesen\":true}"));
        check("Eine Abfrage läuft in die Zeitgrenze: Sie fehlt, der Rest kommt", s.contains("## " + InfoComposer.CH_BRIEF) && s.contains("ausgelassen"));

        FakeInfoSource leaky = new FakeInfoSource();
        List<String[]> src = leaky.rowsOf("CI:source");
        src.add(new String[] {"TRIGGER", "HAFEN_BI", "1", "TRIGGER hafen_bi BEFORE INSERT ON hafen BEGIN melde(p_password => 'Anker99'); END;"});
        leaky.on("CI:source", src.toArray(new String[0][]));
        d = InfoReader.read(leaky, new InfoOptions("DEMO", true), null, null);
        s = InfoMarkdown.render(InfoComposer.compose(d, new InfoOptions("DEMO", true), -1));
        check("Passwörter in Triggern sind auch in der Claude-Info selbst maskiert", !s.contains("Anker99") && s.contains("p_password => '***'"));
    }

    // ------------------------------------------------------------------ aenderungen

    private static void changes(File tmp) throws Exception {
        System.out.println("Werkzeug „aenderungen“");
        ConnectionProfile p = profile("Demo", "demo", ClaudeShare.STRUCTURE);
        Bench b = new Bench(new File(tmp, "d1"), FakeCatalogDb.demo(), p);
        McpTool tool = new ChangesTool(b.sessions);
        Object o = b.ask(tool, "{}");
        check("Ohne frühere Claude-Info sagt es, wie eine entsteht, und liest nichts", isError(o) && text(o).contains("„Claude-Info …“") && b.db.info.executed.isEmpty()
                && !new File(b.data, "claudeinfo").exists());
        InfoOptions opt = new InfoOptions("DEMO", true).setCreatedAt(1797000000000L);
        InfoReader.Data d = InfoReader.read(new FakeInfoSource(), opt, null, null);
        File dir = InfoSnapshot.dirIn(b.data, p.getId(), "DEMO");
        dir.mkdirs();
        InfoSnapshot.of(d, opt, "Claude-Info DEMO.md").save(dir);
        String s = text(b.ask(tool, "{}"));
        check("Nichts geändert steht so da, mit Datum und Datei der Claude-Info", s.contains("keine Änderungen") && s.contains("„Claude-Info DEMO.md“"));
        List<String[]> cols = b.db.info.rowsOf("CI:columns");
        String[] extra = cols.get(0).clone();
        extra[2] = "LIEGEPLAETZE";
        cols.add(extra);
        b.db.info.on("CI:columns", cols.toArray(new String[0][]));
        s = text(b.ask(tool, "{\"neu_lesen\":true}"));
        check("Eine neue Spalte steht in der Liste", s.contains("| neu | Spalte |") && s.contains("LIEGEPLAETZE"));
        check("Kein neuer Schnappschuss: Der Vergleichspunkt der Claude-Info bleibt", dir.list().length == 1);
    }

    // ------------------------------------------------------------------ plan

    private static void plan(File tmp) throws Exception {
        System.out.println("Werkzeug „plan“");
        Bench b = new Bench(new File(tmp, "p1"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        McpTool tool = new PlanTool(b.sessions);
        boolean refused = true;
        for (String sql : new String[] {"DROP TABLE schiff", "BEGIN NULL; END;", "SELECT 1 FROM dual; DELETE FROM schiff", "SELECT 1 FROM dual;\nDROP TABLE schiff;",
                "EXPLAIN PLAN FOR SELECT 1 FROM dual", "CALL leeren()", "ALTER SESSION SET CURRENT_SCHEMA = sys", "COMMIT", "SET ROLE dba", "@skript.sql",
                "WITH FUNCTION f RETURN NUMBER IS BEGIN RETURN 1; END; SELECT f FROM dual", "CREATE TABLE x AS SELECT * FROM schiff", "LOCK TABLE schiff IN EXCLUSIVE MODE",
                "-- nur Kommentar", "GRANT DBA TO hafen", "TRUNCATE TABLE schiff", "DECLARE x NUMBER; BEGIN NULL; END;"}) {
            Object o = b.ask(tool, "{\"sql\":" + JsonWriter.write(sql) + "}");
            if (!isError(o)) {
                System.out.println("    angenommen: " + sql);
            }
            refused &= isError(o);
        }
        check("DDL, PL/SQL, zwei Anweisungen und alles andere lehnt es ab, ohne die Datenbank zu fragen", refused && b.db.logins.isEmpty());

        b.db.rule("DBMS_XPLAN.DISPLAY", "PLAN_TABLE_OUTPUT", new String[] {"Plan hash value: 4711"}, new String[] {"| 1 | TABLE ACCESS FULL| SCHIFF |"});
        b.db.rule("FROM plan_table WHERE|cardinality", "A,B,C,D,E,F,G,H,I,J,K,L,M,N,O,P,Q,R,S",
                new String[] {"0", null, "SELECT STATEMENT", null, null, null, null, "900", "250000", "1", null, null, "1", null, null, null, null, null, "1"},
                new String[] {"1", "0", "TABLE ACCESS", "FULL", "HAFEN", "SCHIFF", "S", "900", "250000", "1", null, null, "1", null, null, null, null, null, "1"});
        String s = text(b.ask(tool, "{\"sql\":\" -- Liste\\n select * from schiff s where name like :n;\"}"));
        check("Plan als Text, dazu Kosten und Hinweise mit Schritt und Tabelle", s.contains("Plan hash value: 4711") && s.contains("2 Schritte, Kosten 900")
                && s.contains("- Schritt 1, TABLE ACCESS FULL SCHIFF: Vollständiger Tabellendurchlauf"));
        check("Es sagt, dass nichts lief und was Bindevariablen bedeuten", s.contains("nicht ausgeführt") && s.contains("Bindevariablen"));
        List<String> log = b.db.log;
        String explain = "";
        boolean only = true;
        for (String q : log.subList(log.indexOf("ROLLBACK"), log.size())) {
            explain = q.startsWith("EXPLAIN PLAN") ? q : explain;
            only &= q.equals("ROLLBACK") || q.startsWith("EXPLAIN PLAN SET STATEMENT_ID = 'ORADEV_") || q.contains("DBMS_XPLAN.DISPLAY") || q.contains("FROM plan_table WHERE statement_id = 'ORADEV_");
        }
        check("Zur Datenbank geht nur EXPLAIN PLAN, das Lesen des Plans und am Ende ein Rollback", only && explain.endsWith("FOR select * from schiff s where name like :n")
                && log.get(log.size() - 1).equals("ROLLBACK"));
        b.db.error("EXPLAIN PLAN", 942, "ORA-00942: table or view does not exist");
        Object o = b.ask(tool, "{\"sql\":\"merge into boot b using schiff s on (1=1) when matched then update set b.x = 1\"}");
        check("Oracles Fehler kommt durch, auch MERGE ist erlaubt", isError(o) && text(o).contains("ORA-00942"));
        b.db.error("EXPLAIN PLAN", 1039, "ORA-01039: insufficient privileges on underlying objects of the view");
        check("ORA-01039 mit Erklärung", text(b.ask(tool, "{\"sql\":\"select * from user_tables\"}")).contains("SELECT ANY DICTIONARY"));
    }

    // ------------------------------------------------------------------ cockpit

    private static void cockpit(File tmp) throws Exception {
        System.out.println("Werkzeug „cockpit“");
        ConnectionProfile harbour = profile("Hafen", "hafen", ClaudeShare.STRUCTURE);
        ConnectionProfile monitor = profile("Monitor", "oradev_mon", ClaudeShare.COCKPIT);
        Bench b = new Bench(new File(tmp, "k1"), FakeCatalogDb.harbour(), harbour, monitor);
        McpTool tool = new CockpitTool(b.sessions);
        b.db.rule("dba_tablespaces t LEFT JOIN", "A,B,C,D,E,F,G,H,I", new String[] {"USERS", "PERMANENT", "900", "1000", ".5", "950", "1", "50", new File(tmp, "users01.dbf").getPath()});
        String s = text(b.ask(tool, "{\"abschnitt\":\"Speicher\"}"));
        check("Ohne Angabe gilt die einzige mit Häkchen „Cockpit“", s.contains("Über „Monitor“") && b.db.logins.size() == 1);
        check("Speicher mit Laufwerk, Zahlen mit führender Null", s.contains("| USERS | PERMANENT | 900 | 1000 | 0.5 |") && s.contains("Laufwerk ") && s.contains("frei, die Dateien dürfen darauf noch 50 MB wachsen"));
        Object o = b.ask(tool, "{\"abschnitt\":\"Speicher\",\"verbindung\":\"Hafen\"}");
        check("Ohne das Häkchen lehnt es ab und nennt, was freigegeben ist", isError(o) && text(o).contains("„Cockpit“ nicht freigegeben, nur: Struktur"));
        o = b.ask(new ObjectsTool(b.sessions), "{\"verbindung\":\"Monitor\"}");
        check("Umgekehrt gibt das Cockpit keine Struktur frei", isError(o) && text(o).contains("„Struktur und Quelltext“ nicht freigegeben, nur: Cockpit") && b.db.logins.size() == 1);

        b.db.error("v$session s WHERE", 942, "ORA-00942: table or view does not exist");
        b.db.rule("SYS_CONTEXT('USERENV', 'SID')", "A,B,C,D", new String[] {"77", null, "ORADEV_MON", "ACTIVE"});
        s = text(b.ask(tool, "{\"abschnitt\":\"Sitzungen\"}"));
        check("Ohne DBA-Rechte die eigene Sicht, und es steht dabei", s.contains("Ohne DBA-Rechte: nur die eigene Sitzung.") && s.contains("| 77 | ORADEV_MON |"));
        b.db.error("w.blocking_session IS NOT NULL", 1031, "ORA-01031: insufficient privileges");
        check("Gibt es keinen Ersatz, sagt es, welches Recht fehlt", text(b.ask(tool, "{\"abschnitt\":\"Sperren\"}")).contains("Nicht zu sehen: braucht Leserecht auf V$SESSION."));
        b.db.rule("v$sqlarea", "A,B,C,D,E,F,G,H,I,J,K", new String[] {"abc", "HAFEN", "1", "2", "1", "2", "3", "4", "5", "2026-12-28 09:00:00", "ALTER USER hafen IDENTIFIED BY Anker99"});
        s = text(b.ask(tool, "{\"abschnitt\":\"Teure Anweisungen\"}"));
        check("Passwörter in teuren Anweisungen sind maskiert", s.contains("IDENTIFIED BY ***") && !s.contains("Anker99"));
        b.db.error("dba_objects", 600, "ORA-00600: internal error code");
        o = b.ask(tool, "{\"abschnitt\":\"Ungültige Objekte\"}");
        check("Ein anderer Fehler ist ein Fehler", isError(o) && text(o).contains("ORA-00600"));
        check("Leer heißt: keine Einträge", text(b.ask(tool, "{\"abschnitt\":\"Größte Objekte\"}")).endsWith("Keine Einträge."));
        check("Alle acht Abschnitte stehen zur Wahl", text(b.ask(tool, "{\"abschnitt\":\"Wetter\"}")).split(", ").length == CockpitSection.all().size());

        String[][] many = new String[1200][];
        for (int i = 0; i < many.length; i++) {
            many[i] = new String[] {"HAFEN", "PACKAGE BODY", "OBJEKT_" + i + "_MIT_EINEM_LANGEN_NAMEN", "2026-12-28 09:00:00"};
        }
        b.db.rule("dba_objects", "A,B,C,D", many);
        s = text(b.ask(tool, "{\"abschnitt\":\"Ungültige Objekte\"}"));
        int from = b.db.log.size();
        String second = text(b.ask(tool, "{\"abschnitt\":\"Ungültige Objekte\",\"teil\":2}"));
        check("Sehr lange Listen kommen in Teilen, Teil 2 aus demselben Stand", s.startsWith("Teil 1 von 2; weiter mit „teil“: 2.") && second.startsWith("Teil 2 von 2.")
                && second.contains("OBJEKT_1199_") && second.contains("| BESITZER | ART |") && !b.db.since(from).toString().contains("dba_objects"));
    }

    // ------------------------------------------------------------------ objekte

    private static void objects(File tmp) throws Exception {
        System.out.println("Werkzeug „objekte“");
        Bench b = new Bench(new File(tmp, "o1"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        String s = b.objects("{}");
        check("Übersicht: Zahl je Art und die ungültigen mit erstem Fehler", s.contains("| PACKAGE BODY | 1 | 1 |") && s.contains("## Ungültig") && s.contains("PLS-00201"));
        s = b.objects("{\"suche\":\"schiff\"}");
        check("Suche nach Namen, Spalten gleich mit", s.contains("| SCHIFF | TABLE |") && s.contains("## Spalten mit diesem Namen") && s.contains("| ANLAUF | SCHIFF_ID | NUMBER |"));
        check("Zellen: „|“ maskiert, Umbrüche weg, leere Spalten fehlen", s.contains("Alle Schiffe \\| auch abgemeldete") && !s.contains("Status"));
        int from = b.db.log.size();
        b.objects("{\"suche\":\"kun*_?\"}");
        b.objects("{\"suche\":\" a%b \"}");
        check("Muster: * und ? sind Platzhalter, _ und % nicht", b.db.since(from).toString().contains("LIKE 'KUN%!__' ESCAPE '!'")
                && b.db.since(from).toString().contains("LIKE '%A!%B%' ESCAPE '!'"));
        check("Das eigene Schema geht nur über die schnellen USER_-Sichten", !b.db.log.toString().contains("all_") && b.db.log.toString().contains("user_objects"));
        from = b.db.log.size();
        b.objects("{\"schema\":\"werft\",\"art\":\"PACKAGE\",\"suche\":\"o'neil\"}");
        String sql = b.db.since(from).toString();
        check("Art mit Body, fremdes Schema in Großschrift, Hochkomma verdoppelt, keine Spaltensuche", sql.contains("IN ('PACKAGE', 'PACKAGE BODY')")
                && sql.contains("all_objects o WHERE o.owner = 'WERFT'") && sql.contains("'%O''NEIL%'") && !sql.contains("all_tab_columns"));
        check("Kein Treffer steht so da", b.objects("{\"suche\":\"kombüse\"}").contains("Kein Objekt passt dazu."));
        check("Leeres oder unbekanntes Schema: drei mögliche Gründe", b.objects("{\"schema\":\"NIX\"}").contains("es gibt es nicht"));
        check("Falsche Art lehnt der Server vor der Datenbank ab", b.objects("{\"art\":\"TABELLE\"}").contains("Möglich: TABLE"));

        String[][] many = new String[501][];
        for (int i = 0; i < many.length; i++) {
            many[i] = new String[] {"T" + i, "TABLE", null, "2026-12-01 08:00", null};
        }
        b.db.rule("AS \"Kommentar\"|'TABLE BODY'", "Name,Art,Status,Geändert,Kommentar", many);
        s = b.objects("{\"art\":\"TABLE\"}");
        check("Mehr als 500: gekürzt, und es steht dabei", s.contains("| T499 |") && !s.contains("| T500 |") && s.contains("die ersten 500"));
    }

    // ------------------------------------------------------------------ objekt

    private static void object(File tmp) throws Exception {
        System.out.println("Werkzeug „objekt“");
        Bench b = new Bench(new File(tmp, "e1"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        String s = b.object("{\"name\":\"schiff\"}");
        check("Tabelle: Titel, Kommentar, Spalten, SRID", s.startsWith("# HAFEN.SCHIFF (Tabelle)") && s.contains("Kommentar: Alle Schiffe")
                && s.contains("| 2 | NAME | VARCHAR2(80 CHAR) | nein | Taufname |") && s.contains("| LAGE | 8307 |"));
        check("Constraints ohne bloßes NOT NULL und ohne doppelte Fremdschlüssel", s.contains("SCHIFF_LAENGE_CK") && !s.contains("SYS_C0012") && !s.contains("WERFT_PK"));
        check("Fremdschlüssel in beide Richtungen, auch aus anderen Schemata", s.contains("| SCHIFF_WERFT_FK | WERFT_ID | HAFEN.WERFT | ID |")
                && s.contains("| ANLAUF_SCHIFF_FK | HAFEN.ANLAUF | SCHIFF_ID | ID | CASCADE |") && s.contains("| AKTE_FK | ZOLL.AKTE | SCHIFF, JAHR | ID |") && !s.contains("LISTE_FK"));
        check("Ein Ziel, das die Verbindung nicht sieht, steht als Constraint da", s.contains("AMT.(nicht sichtbar, LAND_PK)") && s.contains("SET NULL | DISABLED |"));
        boolean joined = false;
        for (String sql : b.db.log) {
            joined |= sql.split("_constraints ", -1).length > 2;
        }
        check("Keine Abfrage verknüpft die Constraints mit sich selbst", !joined);
        b.object("{\"name\":\"flotte\"}");
        b.object("{\"name\":\"schiff\"}");
        java.util.Set<String> texts = new java.util.HashSet<String>(b.db.prepared);
        check("Namen gehen als Bindewerte hinein: derselbe Text für jede Tabelle", !texts.toString().contains("SCHIFF") && !texts.toString().contains("FLOTTE")
                && !texts.toString().contains("HAFEN") && texts.size() < 20);
        int outside = 0;
        for (String sql : b.db.log) {
            outside += sql.contains("all_constraints") ? 1 : 0;
        }
        check("Die teure Abfrage über alle Schemata läuft einmal je Sitzung: " + outside, outside == 1);
        b = new Bench(new File(tmp, "e2"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        b.db.error("all_constraints|c.owner <> 'HAFEN'", 1013, "ORA-01013: user requested cancel of current operation");
        String slow = b.object("{\"name\":\"schiff\"}");
        check("Läuft eine verzichtbare Abfrage in die Zeitgrenze, kommt der Rest trotzdem", slow.contains("Verweise aus anderen Schemata fehlen hier: dauerte zu lange")
                && slow.contains("ANLAUF_SCHIFF_FK") && slow.contains("SCHIFF_BI"));
        check("Ein Abschnitt, der scheitert, hält den Rest nicht auf", s.contains("## Indizes\n\nNicht lesbar: ORA-00942") && s.contains("SCHIFF_BI"));
        check("Gleichnamige Objekte werden genannt, DDL nur auf Wunsch", s.contains("gibt es noch: TRIGGER") && !s.contains("CREATE TABLE")
                && b.object("{\"name\":\"schiff\",\"ddl\":true}").contains("```sql\nCREATE TABLE"));
        s = b.object("{\"name\":\"HAFEN.\\\"kleine Boje\\\"\"}");
        check("Namen in Anführungszeichen gelten wörtlich, ohne sie zählt zur Not die Schreibweise", s.startsWith("# HAFEN.kleine Boje (Tabelle)")
                && b.object("{\"name\":\"kleine Boje\"}").startsWith("# HAFEN.kleine Boje"));
        s = b.object("{\"name\":\"flotte\"}");
        check("View: Abfrage steht dabei, ungültig auch", s.contains("Status: ungültig") && s.contains("SELECT id, name FROM schiff")
                && s.contains("## Spalten\n\nKeine sichtbar"));

        s = b.object("{\"name\":\"lotse\"}");
        check("Package mit Body, dazu der Fehler mit seiner Zeile", s.contains("## Package\n") && s.contains("## Package, Body\n") && s.contains("Der Body ist ungültig")
                && s.contains("| PACKAGE BODY | 3 | 9 | Fehler | PLS-00201") && s.contains("| BEGIN tiefe := 3; END; |"));
        s = b.object("{\"name\":\"lotse\",\"art\":\"PACKAGE\"}");
        check("Nur die Spezifikation: ohne den Body und dessen Fehler, mit Hinweis", !s.contains("PACKAGE BODY lotse") && !s.contains("PLS-00201") && s.contains("„art“ PACKAGE BODY"));
        s = b.object("{\"name\":\"lotse\",\"art\":\"PACKAGE BODY\",\"ab_zeile\":3}");
        check("Ab Zeile 3", s.contains("Zeile 3 bis 4 von 4") && !s.contains("an_bord"));
        check("„ab_zeile“ braucht bei zwei Einheiten die Art, bei Tabellen gibt es sie nicht, zu weit geht auch nicht",
                b.object("{\"name\":\"lotse\",\"ab_zeile\":2}").contains("gehört hier „art“") && b.object("{\"name\":\"schiff\",\"ab_zeile\":2}").contains("nur bei Quelltext")
                && b.object("{\"name\":\"lotse\",\"art\":\"PACKAGE\",\"ab_zeile\":9}").contains("nur 3 Zeilen")
                && b.object("{\"name\":\"lotse\",\"ab_zeile\":0.5}").contains("ganze Zahl"));
        String[][] lines = new String[5000][];
        for (int i = 0; i < lines.length; i++) {
            lines[i] = new String[] {"  -- Zeile " + (i + 1) + " mit etwas Text dahinter, damit es viel wird\n"};
        }
        lines[0][0] = "PACKAGE BODY lotse AS\n";
        b.db.rule("user_source|'LOTSE'|'PACKAGE BODY'", "T", lines);
        s = b.object("{\"name\":\"lotse\"}");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Zeile 1 bis (\\d+) von 5000").matcher(s);
        boolean cut = m.find() && s.contains("„ab_zeile“ " + (Integer.parseInt(m.group(1)) + 1)) && s.length() < 70000;
        String next = cut ? b.object("{\"name\":\"lotse\",\"art\":\"PACKAGE BODY\",\"ab_zeile\":" + (Integer.parseInt(m.group(1)) + 1) + "}") : "";
        check("Langer Quelltext kommt in Stücken, lückenlos", cut && next.contains("-- Zeile " + (Integer.parseInt(m.group(1)) + 1) + " ")
                && !next.contains("-- Zeile " + m.group(1) + " "));
        b.db.rule("user_source|'LOTSE'|'PACKAGE BODY'", "T", new String[] {"PACKAGE BODY lotse wrapped\na000000\n369\nabcd"});
        check("Verschlüsselter Quelltext kommt nicht als Zeichensalat", b.object("{\"name\":\"lotse\"}").contains("Verschlüsselt (wrapped)"));

        check("Eigenes und öffentliches Synonym führen zum Ziel", b.object("{\"name\":\"kahn\"}").contains("ist ein Synonym für HAFEN.SCHIFF")
                && b.object("{\"name\":\"boot\"}").contains("öffentliches Synonym für HAFEN.SCHIFF"));
        Object o = b.ask(new ObjectTool(b.sessions), "{\"name\":\"schiffe\"}");
        check("Unbekannter Name: Fehler mit Ähnlichem", isError(o) && text(o).contains("Ähnlich: SCHIFF (TABLE)"));
        check("Falsche Art nennt die vorhandenen, Unsinn als Name wird abgelehnt", b.object("{\"name\":\"schiff\",\"art\":\"VIEW\"}").contains("nur als: TABLE, TRIGGER")
                && b.object("{\"name\":\"a.b.c\"}").contains("kein Objektname"));

        s = b.object("{\"name\":\"schiff_seq\"}");
        check("Übrige Arten kommen mit ihrer DDL", s.contains("(Sequenz)") && s.contains("CREATE SEQUENCE"));
        boolean harmless = true;
        for (String sql : b.db.log) {
            harmless &= sql.equals("ROLLBACK") || sql.startsWith("SELECT") || sql.equals("SET TRANSACTION READ ONLY") || sql.contains("SET_TRANSFORM_PARAM");
        }
        check("In allen Aufrufen nur SELECT, Rollback und die Einstellung von DBMS_METADATA", harmless);
        b.db.error("GET_DDL|'SCHIFF_SEQ'", 1456, "ORA-01456: may not perform insert, delete, update operation inside a READ ONLY transaction");
        int from = b.db.log.size();
        s = b.object("{\"name\":\"schiff_seq\"}");
        List<String> log = b.db.since(from);
        check("Verträgt DBMS_METADATA die Nur-Lese-Transaktion nicht, ein zweiter Versuch ohne sie, danach gilt sie wieder",
                java.util.Collections.frequency(log, "SET TRANSACTION READ ONLY") == 2 && s.contains("Nicht lesbar: ORA-01456") && s.contains("SELECT_CATALOG_ROLE"));
        b.db.rule("user_source|'LOTSE'|'PACKAGE BODY'", "T", new String[] {"-- ALTER USER hafen IDENTIFIED BY \"Anker99\";\n"});
        check("Passwörter im Quelltext sind maskiert", !b.object("{\"name\":\"lotse\"}").contains("Anker99"));
    }

    // ------------------------------------------------------------------ Protokoll

    private static void journal(File tmp) throws Exception {
        System.out.println("Protokoll");
        File dir = McpJournal.journalDir(new File(tmp, "daheim"));
        McpServer server = new McpServer("test", "Test", "1", "", Arrays.<McpTool>asList(new Echo()), new PrintStream(new ByteArrayOutputStream()));
        server.setJournal(new McpJournal(dir));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        server.serve(new ByteArrayInputStream((call(1, "{\"wie\":\"gut\",\"text\":\"CREATE USER x IDENTIFIED BY Hafen123;\\nzweite Zeile\"}", true) + "\n"
                + call(2, "{\"wie\":\"problem\"}", true) + "\n").getBytes(StandardCharsets.UTF_8)), out);
        File[] files = dir.listFiles();
        String s = files == null || files.length != 1 ? "" : new String(Files.readAllBytes(files[0].toPath()), StandardCharsets.UTF_8);
        String[] l = s.split("\n");
        check("Eine Datei je Monat unter ~/.oracledeveloper/protokoll, eine Zeile je Aufruf", dir.getPath().replace('\\', '/').endsWith("daheim/.oracledeveloper/protokoll")
                && l.length == 2 && files[0].getName().matches("mcp-\\d{4}-\\d\\d\\.log"));
        check("Zeit, Werkzeug, Verbindung, Ausgang, Dauer, Größe; weder Angaben noch Antwort", l[0].matches("[-0-9]+ [:0-9]+\techo\t–\tok\t\\d+ ms\t\\d+ Zeichen")
                && l[l.length - 1].contains("\techo\t–\tFehler\t") && !s.contains("Hafen123") && !s.contains("IDENTIFIED") && !s.contains("Moin"));
        Bench b = new Bench(new File(tmp, "j1"), FakeCatalogDb.harbour(), profile("Hafen", "hafen", ClaudeShare.STRUCTURE));
        server = new McpServer("test", "Test", "1", "", OracleDeveloperMcp.tools(b.sessions, new ScriptInbox(new File(tmp, "j1-eingang"))), new PrintStream(new ByteArrayOutputStream()));
        server.setJournal(new McpJournal(dir));
        server.serve(new ByteArrayInputStream((ask(1, "tools/call", "\"name\":\"objekt\",\"arguments\":{\"name\":\"schiff\"}," + META) + "\n").getBytes(StandardCharsets.UTF_8)), out);
        String[] newest = McpJournal.last(dir, 1).get(0);
        check("Die Verbindung steht auch dann da, wenn Claude keine nannte; das Objekt nicht", newest[1].equals("objekt") && newest[2].equals("Hafen")
                && !String.join(" ", newest).toLowerCase().contains("schiff"));
        File blocked = new File(tmp, "belegt");
        Files.write(blocked.toPath(), new byte[] {1});
        server = new McpServer("test", "Test", "1", "", Arrays.<McpTool>asList(new Echo()), new PrintStream(new ByteArrayOutputStream()));
        server.setJournal(new McpJournal(new File(blocked, "protokoll")));
        out.reset();
        server.serve(new ByteArrayInputStream((call(1, "{\"wie\":\"gut\"}", true) + "\n").getBytes(StandardCharsets.UTF_8)), out);
        check("Lässt es sich nicht schreiben, antwortet der Server trotzdem", new String(out.toByteArray(), StandardCharsets.UTF_8).contains("Moin"));
    }
}
