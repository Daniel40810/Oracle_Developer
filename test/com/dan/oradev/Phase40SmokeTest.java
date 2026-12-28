package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.app.StatusBar;
import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShareDialog;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpJournal;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.mcp.WorksheetTool;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 40, „Skript ins Worksheet“, ohne Datenbank und ohne Claude Desktop: das vierte Häkchen; das Werkzeug
 * „worksheet“ mit allem, was es ablehnt; der Eingang im Benutzerordner (halbe, kaputte und schon geöffnete Dateien); der Hinweis in der
 * Statuszeile; das Worksheet, das ein Klick öffnet. Vor allem: Es läuft nichts von selbst, und was für eine Verbindung gedacht ist, läuft
 * nicht über eine andere. Mit {@code -Dbilder=ORDNER} legt er Bilder ab.
 */
public final class Phase40SmokeTest {

    private static final String META = "\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + McpServer.MODERN + "\","
            + "\"io.modelcontextprotocol/clientCapabilities\":{}}";
    private static final String SCRIPT = "-- Suche nach Straßen beschleunigen\nCREATE INDEX strasse_ix ON gebaeude (strasse);\n\n"
            + "INSERT INTO notiz (text) VALUES ('Möwe ⚓');\nCOMMIT;\n";

    private static int passed;
    private static int failed;

    private Phase40SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    public static void main(String[] args) throws Exception {
        File tmp = Files.createTempDirectory("oradev40").toFile();
        System.setProperty(AppPaths.PROP_HOME, new File(tmp, "programm").getPath());
        // Der Eingang liegt im Benutzerordner; der Lauf darf den echten nicht anfassen
        System.setProperty("user.home", new File(tmp, "benutzer").getPath());
        share(tmp);
        tool(tmp);
        refusals(tmp);
        inbox(tmp);
        process(tmp);
        statusBar();
        window(tmp);
        session(tmp);
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Hilfen

    private interface UiTask {
        void run() throws Exception;
    }

    private interface Cond {
        boolean ok() throws Exception;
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

    private static boolean waitFor(Cond c) throws Exception {
        boolean[] ok = new boolean[1];
        for (long end = System.currentTimeMillis() + 10000; System.currentTimeMillis() < end && !ok[0]; Thread.sleep(20)) {
            ui(() -> ok[0] = c.ok());
        }
        return ok[0];
    }

    private static void picture(Component c, String name) throws IOException {
        String dir = System.getProperty("bilder");
        if (dir != null) {
            BufferedImage i = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            c.paint(i.createGraphics());
            ImageIO.write(i, "png", new File(dir, name + ".png"));
        }
    }

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("PDBORCL");
        p.setUser(user);
        p.setSavePassword(true);
        return p;
    }

    private static Set<ClaudeShare> set(ClaudeShare... shares) {
        Set<ClaudeShare> s = EnumSet.noneOf(ClaudeShare.class);
        s.addAll(Arrays.asList(shares));
        return s;
    }

    /** Ablage mit freigegebenen Profilen, ein eigener Eingang und eine Datenbank, die niemand öffnen soll. */
    private static final class Bench {
        final FakeCatalogDb db = FakeCatalogDb.harbour();
        final ClaudeShares shares;
        final ProfileStore store;
        final ScriptInbox inbox;
        final McpTool tool;

        Bench(File dir) throws Exception {
            dir.mkdirs();
            store = new ProfileStore(new File(dir, "connections.properties"));
            shares = new ClaudeShares(new File(dir, ClaudeShares.FILE));
            inbox = new ScriptInbox(new File(dir, "eingang"));
            tool = new WorksheetTool(new McpSessions(dir, new MemoryPasswordVault(), db::open), new ScriptInbox(inbox.getDir()));
        }

        ConnectionProfile add(String name, String user, ClaudeShare... s) throws IOException {
            ConnectionProfile p = profile(name, user);
            store.save(p);
            shares.set(p, set(s));
            return p;
        }

        String put(String title, String sql, String connection) throws IOException {
            return Phase40SmokeTest.call(tool, null, title, sql, connection);
        }

        int waiting() {
            return inbox.list().size();
        }
    }

    /** Ein Aufruf über das Protokoll; Fehler des Werkzeugs beginnen mit „!“. */
    private static String call(McpTool tool, McpJournal journal, String title, String sql, String connection) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        McpServer server = new McpServer("test", "Test", "1", "", Arrays.asList(tool), new PrintStream(new ByteArrayOutputStream()));
        server.setJournal(journal);
        server.serve(new ByteArrayInputStream((line(1, title, sql, connection, META) + "\n").getBytes(StandardCharsets.UTF_8)), out);
        Object a = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8).trim());
        String s = Json.text(Json.list(a, "result", "content").get(0), "text");
        return Boolean.TRUE.equals(Json.at(a, "result", "isError")) ? "!" + s : s;
    }

    private static String line(int id, String title, String sql, String connection, String meta) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("titel", title);
        a.put("sql", sql);
        if (connection != null) {
            a.put("verbindung", connection);
        }
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"worksheet\",\"arguments\":" + JsonWriter.write(a)
                + (meta == null ? "" : "," + meta) + "}}";
    }

    // ------------------------------------------------------------------ Freigabe

    private static void share(File tmp) throws Exception {
        System.out.println("Das vierte Häkchen");
        File f = new File(tmp, "freigabe.properties");
        ConnectionProfile p = profile("Hafen", "hafen");
        new ClaudeShares(f).set(p, set(ClaudeShare.WORKSHEET));
        check("„Skripte ins Worksheet“ geht allein, ohne dass Claude etwas liest", new ClaudeShares(f).of(p).equals(set(ClaudeShare.WORKSHEET))
                && "Worksheet".equals(ClaudeShare.list(new ClaudeShares(f).of(p))));
        ui(() -> {
            ClaudeShareDialog d = new ClaudeShareDialog(null, p, set(ClaudeShare.STRUCTURE, ClaudeShare.COCKPIT));
            check("Wer schon freigegeben hat, bekommt es nicht dazu", !d.getBox(ClaudeShare.WORKSHEET).isSelected() && d.getBox(ClaudeShare.WORKSHEET).isEnabled());
            d.set(ClaudeShare.WORKSHEET, true);
            d.getDialog().pack();
            Component button = d.getSaveButton();
            Component box = d.getBox(ClaudeShare.WORKSHEET);
            int boxEnd = SwingUtilities.convertPoint(box, 0, box.getHeight(), d.getDialog()).y;
            int textEnd = boxEnd + 50;
            check("Der Dialog hat Platz für alle vier: Text bis " + textEnd + ", Knöpfe ab " + SwingUtilities.convertPoint(button, 0, 0, d.getDialog()).y,
                    textEnd < SwingUtilities.convertPoint(button, 0, 0, d.getDialog()).y);
            d.getSaveButton().doClick();
            check("Speichern liefert es mit", d.getResult().equals(set(ClaudeShare.STRUCTURE, ClaudeShare.COCKPIT, ClaudeShare.WORKSHEET)));
        });
    }

    // ------------------------------------------------------------------ Werkzeug

    private static void tool(File tmp) throws Exception {
        System.out.println("Das Werkzeug „worksheet“");
        Bench b = new Bench(new File(tmp, "w1"));
        ConnectionProfile harbour = b.add("Hafen", "hafen", ClaudeShare.STRUCTURE, ClaudeShare.WORKSHEET);
        b.add("Werft", "werft", ClaudeShare.STRUCTURE);
        check("Vor dem ersten Skript gibt es keinen Ordner, und Nachsehen legt keinen an", b.waiting() == 0 && !b.inbox.getDir().exists());
        String s = b.put("Index auf Straßen", SCRIPT.replace("\n", "\r\n"), null);
        check("Ohne Angabe nimmt es die einzige Verbindung mit diesem Häkchen", s.startsWith("„Index auf Straßen“ liegt für „Hafen“ bereit"));
        check("Die Antwort sagt, dass nichts lief, und zählt die Anweisungen", s.contains("ausgeführt ist nichts") && s.contains("3 Anweisungen: CREATE INDEX, INSERT, COMMIT."));
        List<ScriptInbox.Script> l = b.inbox.list();
        ScriptInbox.Script x = l.isEmpty() ? null : l.get(0);
        check("Im Eingang: Titel, Profil und das Skript Zeichen für Zeichen", l.size() == 1 && x.getTitle().equals("Index auf Straßen") && x.getSql().equals(SCRIPT)
                && x.getProfileId().equals(harbour.getId()) && x.getConnection().equals("Hafen") && Math.abs(System.currentTimeMillis() - x.getTime()) < 60000);
        check("Der Server hat dafür keine Verbindung geöffnet", b.db.logins.isEmpty());

        McpJournal journal = new McpJournal(new File(tmp, "w1-protokoll"));
        call(b.tool, journal, "Neuer Lotse", "CREATE USER lotse IDENTIFIED BY <<PASSWORT>>;", "HAFEN@PDBORCL");
        String[] row = McpJournal.last(new File(tmp, "w1-protokoll"), 1).get(0);
        check("In der Mitschrift stehen Werkzeug und Verbindung, weder Titel noch SQL", "worksheet".equals(row[1]) && "Hafen".equals(row[2])
                && !String.join(" ", row).toLowerCase().contains("lotse"));

        s = b.put("Bericht", "SPOOL c:\\bericht.txt\nSET SERVEROUTPUT ON\nSET LINESIZE 200\nPROMPT Moin\nSELECT * FROM schiff;\n@nachbar.sql\n", null);
        check("SQL*Plus-Befehle, die das Worksheet überspringt, nennt die Antwort", s.contains("„SPOOL c:\\bericht.txt“, „SET LINESIZE 200“, „@nachbar.sql“")
                && !s.contains("SERVEROUTPUT") && !s.contains("PROMPT Moin"));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            many.append("INSERT INTO boje VALUES (").append(i).append(");\n");
        }
        check("Gleiche Anweisungen werden zusammengezählt", b.put("Bojen", many + "COMMIT;", null).contains("301 Anweisungen: INSERT (300), COMMIT."));
        check("Die Reihenfolge bleibt", titles(b.inbox).equals("Index auf Straßen|Neuer Lotse|Bericht|Bojen|"));
    }

    private static String titles(ScriptInbox i) {
        StringBuilder sb = new StringBuilder();
        for (ScriptInbox.Script s : i.list()) {
            sb.append(s.getTitle()).append('|');
        }
        return sb.toString();
    }

    private static void refusals(File tmp) throws Exception {
        System.out.println("Was es ablehnt");
        Bench b = new Bench(new File(tmp, "w2"));
        b.add("Hafen", "hafen", ClaudeShare.STRUCTURE, ClaudeShare.COCKPIT);
        String s = b.put("x", "SELECT 1 FROM dual;", "Hafen");
        check("Häkchen fehlt: nennt das Häkchen und wo es gesetzt wird", s.startsWith("!") && s.contains("„Skripte ins Worksheet“ nicht freigegeben") && s.contains("Rechtsklick"));
        check("Auch ohne Angabe der Verbindung", b.put("x", "SELECT 1 FROM dual;", null).startsWith("!„Skripte ins Worksheet“ ist an keiner"));
        ConnectionProfile yard = b.add("Werft", "werft", ClaudeShare.WORKSHEET);
        b.add("Speicher", "speicher", ClaudeShare.WORKSHEET);
        s = b.put("x", "SELECT 1 FROM dual;", null);
        check("Bei zweien muss Claude eine nennen", s.startsWith("!") && s.contains("„verbindung“ muss eine nennen") && !s.contains("Hafen"));
        check("Von einer nicht freigegebenen erfährt es nichts", b.put("x", "SELECT 1 FROM dual;", "Tresor").contains("nicht freigegeben, oder es gibt die Verbindung nicht"));
        check("Nur Kommentar, nur Leerraum", b.put("x", "-- später\n/* mehr */", "Werft").contains("keine Anweisung") && b.put("x", " \n ", "Werft").startsWith("!"));
        check("Titel fehlt oder ist zu lang", b.put("  ", "SELECT 1 FROM dual;", "Werft").startsWith("!") && b.put(many('x', 81), "SELECT 1 FROM dual;", "Werft").contains("höchstens 80"));
        check("Zu langes Skript", b.put("x", "SELECT '" + many('x', 200000) + "' FROM dual;", "Werft").contains("höchstens 200000"));
        boolean all = true;
        for (String c : new String[] {"\u202E", "\u2066", "\u200B", "\uFEFF", "\u0008", "\u00AD", "\u2028", "\uDB40\uDC41"}) {
            s = b.put("x", "SELECT 1 FROM dual;\n-- harmlos" + c + "\nDELETE FROM schiff;", "Werft");
            all &= s.startsWith("!") && s.contains("in Zeile 2 das unsichtbare Zeichen U+");
        }
        check("Unsichtbare Zeichen und umgedrehte Leserichtung, mit Zeile; der Benutzer soll sehen, was er ausführt", all);
        check("Auch im Titel; Tabulator, Umlaute und Emoji gehen", b.put("Bericht\u202Elqs", "SELECT 1 FROM dual;", "Werft").contains("„titel“ enthält")
                && b.waiting() == 0 && !b.put("Möwe 🚢", "SELECT\t'Ä ⚓ 👩‍✈️' FROM dual;", "Werft").startsWith("!") && b.waiting() == 1);

        while (b.waiting() < ScriptInbox.MAX_WAITING) {
            b.put("Nummer " + b.waiting(), "SELECT 1 FROM dual;", "Werft");
        }
        s = b.put("Eins zu viel", "SELECT 1 FROM dual;", "Werft");
        check("Mehr als " + ScriptInbox.MAX_WAITING + " warten nicht: Claude kann den Eingang nicht fluten", s.startsWith("!") && s.contains("warten schon 20") && b.waiting() == 20);
        b.inbox.take(b.inbox.list().get(0));
        check("Ist eines geöffnet, geht wieder eines", !b.put("Nachzügler", "SELECT 1 FROM dual;", "Werft").startsWith("!"));
        b.shares.set(yard, set());
        check("Zurückgenommen gilt sofort", b.put("x", "SELECT 1 FROM dual;", "Werft").startsWith("!"));

        b = new Bench(new File(tmp, "w3"));
        b.add("Werft", "werft", ClaudeShare.WORKSHEET);
        Files.write(b.inbox.getDir().toPath(), new byte[] {1});
        check("Lässt sich der Ordner nicht anlegen, ist das ein lesbarer Fehler", b.put("x", "SELECT 1 FROM dual;", null).startsWith("!Das Skript ließ sich nicht ablegen"));
    }

    private static String many(char c, int n) {
        char[] x = new char[n];
        Arrays.fill(x, c);
        return new String(x);
    }

    // ------------------------------------------------------------------ Eingang

    private static void write(File dir, String name, String text) throws IOException {
        dir.mkdirs();
        Files.write(new File(dir, name).toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static void inbox(File tmp) throws Exception {
        System.out.println("Der Eingang");
        File dir = new File(tmp, "e1");
        check("Er liegt im Benutzerordner, nicht in AppData", ScriptInbox.dirIn(new File("home")).getPath().replace('\\', '/').equals("home/.oracledeveloper/eingang"));
        ScriptInbox i = new ScriptInbox(dir);
        write(dir, "20261228-110000-000-a.tmp", "{\"sql\":\"SELECT 1");
        check("Eine halb geschriebene Datei gibt es noch nicht", i.list().isEmpty() && i.problems().isEmpty());
        write(dir, "20261228-110001-000-b.json", "{kaputt");
        write(dir, "20261228-110002-000-c.json", "{\"titel\":\"ohne Skript\"}");
        write(dir, "20261228-110003-000-d.json", "{\"titel\":\"<html><img src='http://fremd/x.png'>\\n<b>Moin\",\"sql\":\"SELECT 1 FROM dual;\"}");
        List<ScriptInbox.Script> l = i.list();
        check("Kaputte Dateien halten die übrigen nicht auf und werden einmal gemeldet", l.size() == 1 && i.problems().size() == 2 && i.list().size() == 1 && i.problems().isEmpty());
        check("Ein Titel wird nie als HTML gesetzt und bleibt in einer Zeile: " + l.get(0).getTitle(), l.get(0).getTitle().startsWith("html>") && l.get(0).getTitle().indexOf('\n') < 0);
        check("Ohne Profil und Verbindung bleibt es trotzdem lesbar", l.get(0).getProfileId() == null && "?".equals(l.get(0).getConnection()));
        ScriptInbox second = new ScriptInbox(dir);
        ScriptInbox.Script same = second.list().get(0);
        check("Zwei Fenster: Nur das erste öffnet es", i.take(l.get(0)) && !second.take(same) && !i.take(l.get(0)) && i.list().isEmpty() && second.list().isEmpty());
    }

    // ------------------------------------------------------------------ Als eigener Prozess

    /** Der Server als Programm: Das Skript muss dort ankommen, wo Oracle_Developer nachsieht, und AppData bleibt unberührt. */
    private static void process(File tmp) throws Exception {
        System.out.println("Als eigener Prozess");
        File data = new File(tmp, "p-daten");
        File home = new File(tmp, "p-benutzer");
        data.mkdirs();
        home.mkdirs();
        ConnectionProfile p = profile("Hafen", "hafen");
        new ProfileStore(new File(data, "connections.properties")).save(p);
        new ClaudeShares(new File(data, ClaudeShares.FILE)).set(p, set(ClaudeShare.WORKSHEET));
        String before = Arrays.toString(sorted(data));
        ProcessBuilder pb = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp", System.getProperty("java.class.path"),
                "-D" + AppPaths.PROP_HOME + "=" + data.getPath(), "-Duser.home=" + home.getPath(), OracleDeveloperMcp.class.getName());
        pb.redirectError(new File(tmp, "p-fehler.txt"));
        Process run = pb.start();
        try {
            run.getOutputStream().write(("{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"claude-ai\",\"version\":\"0.1\"}}}\n{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}\n"
                    + line(2, "Index auf Straßen", SCRIPT, null, null) + "\n").getBytes(StandardCharsets.UTF_8));
            run.getOutputStream().close();
            String[] l = new String(run.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim().split("\n");
            Object tool = null;
            for (Object t : Json.list(Json.parse(l[1]), "result", "tools")) {
                tool = "worksheet".equals(Json.text(t, "name")) ? t : tool;
            }
            check("„worksheet“ meldet sich als schreibend, aber nicht zerstörend: Claude Desktop fragt vorher", Boolean.FALSE.equals(Json.at(tool, "annotations", "readOnlyHint"))
                    && Boolean.FALSE.equals(Json.at(tool, "annotations", "destructiveHint")));
            check("Titel und SQL sind Pflicht, die Verbindung nicht", Json.list(tool, "inputSchema", "required").equals(Arrays.<Object>asList("titel", "sql")));
            ScriptInbox i = new ScriptInbox(ScriptInbox.dirIn(home));
            check("Das Skript liegt im Benutzerordner, mit Umlauten und Emoji", l.length == 3 && i.list().size() == 1 && i.list().get(0).getSql().equals(SCRIPT));
            check("Im Datenverzeichnis hat der Server nichts angelegt", Arrays.toString(sorted(data)).equals(before) && run.waitFor(15, TimeUnit.SECONDS));
        } finally {
            run.destroyForcibly();
        }
    }

    private static String[] sorted(File dir) {
        String[] n = dir.list();
        Arrays.sort(n);
        return n;
    }

    // ------------------------------------------------------------------ Statuszeile

    private static void click(Component c, int x) {
        c.dispatchEvent(new MouseEvent(c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK, x, 12, 1, false, MouseEvent.BUTTON1));
    }

    private static void statusBar() throws Exception {
        System.out.println("Statuszeile");
        ui(() -> {
            StatusBar s = new StatusBar();
            s.setSize(900, 28);
            int[] clicks = new int[1];
            click(s, 20);
            s.setNotice("2 Skripte von Claude", "Auswählen", (a, x) -> clicks[0]++);
            s.setMessage("Bereit");
            picture(s, "40_statuszeile");
            click(s, 20);
            click(s, 400);
            check("Der Hinweis nimmt Klicks an, der Rest der Zeile nicht", clicks[0] == 1);
            s.setMessage("Etwas anderes");
            check("Eine neue Meldung verdrängt ihn nicht", "2 Skripte von Claude".equals(s.getNotice()));
            s.setNotice("", null, null);
            click(s, 20);
            check("Erledigt verschwindet er", s.getNotice().isEmpty() && clicks[0] == 1);
        });
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static String items(JPopupMenu m) {
        StringBuilder sb = new StringBuilder();
        for (Component c : m.getComponents()) {
            sb.append(c instanceof JMenuItem ? ((JMenuItem) c).getText() + "|" : "");
        }
        return sb.toString();
    }

    private static void choose(JPopupMenu m, String start) {
        for (Component c : m.getComponents()) {
            if (c instanceof JMenuItem && ((JMenuItem) c).getText().startsWith(start)) {
                ((JMenuItem) c).doClick();
                return;
            }
        }
        throw new IllegalStateException("Kein Eintrag „" + start + "“ in " + items(m));
    }

    /** Was an SQL aus einem Worksheet angekommen ist; Oracle_Developer selbst liest beim Verbinden auch. */
    private static boolean ran(FakeDb db, String part) {
        for (String s : new ArrayList<String>(db.executed)) {
            if (s.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static void window(File tmp) throws Exception {
        System.out.println("Hauptfenster");
        FakeDb harbourDb = new FakeDb();
        FakeDb otherDb = new FakeDb();
        ConnectionManager cm = new ConnectionManager((url, props) -> "hafen".equalsIgnoreCase(props.getProperty("user")) ? harbourDb.connection() : otherDb.connection());
        ProfileStore store = new ProfileStore(new File(tmp, "mw40.properties"));
        ConnectionProfile harbour = profile("Hafen", "hafen");
        ConnectionProfile other = profile("Produktion", "chef");
        ConnectionProfile gone = profile("Abgewrackt", "alt");
        store.save(harbour);
        store.save(other);
        // Der Server mit demselben Benutzerordner wie das Programm
        Bench b = new Bench(new File(tmp, "mw40-server"));
        for (ConnectionProfile p : Arrays.asList(harbour, gone)) {
            b.store.save(p);
            b.shares.set(p, set(ClaudeShare.WORKSHEET));
        }
        ScriptInbox real = new ScriptInbox(ScriptInbox.dirIn(new File(System.getProperty("user.home"))));
        McpTool tool = new WorksheetTool(new McpSessions(new File(tmp, "mw40-server"), new MemoryPasswordVault(), b.db::open), real);
        call(tool, null, "Index auf Straßen für die schnelle Suche nach Adressen", SCRIPT, "Hafen");

        MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(tmp, "mw40-set.properties")), store, new MemoryPasswordVault(), cm);
            w[0].getFrame().setPreferredFrameSize(new Dimension(1400, 860));
            check("Befehl „Skripte von Claude …“ im Menü Datei, ohne Tastenkonflikt", "Datei".equals(w[0].getBefehle().finde("sheet.claude").gruppe)
                    && w[0].getBefehle().tastenFehler().isEmpty());
            w[0].show();
        });
        StatusBar bar = w[0].getStatusBar();
        WorksheetManager sheets = w[0].getSheets();
        check("Was wartete, während das Programm zu war, meldet es beim Start", waitFor(() -> "1 Skript von Claude".equals(bar.getNotice())));
        check("Die Meldung nennt Titel und Verbindung", bar.getMessage().contains("Index auf Straßen") && bar.getMessage().contains("für Hafen"));
        int[] n = new int[1];
        ui(() -> n[0] = sheets.getWorksheets().size());
        check("Von selbst geht nichts auf", n[0] == 0);

        // Eine andere Verbindung ist offen und aktiv: Dorthin darf das Skript nie geraten
        cm.open(other, "x".toCharArray());
        waitFor(() -> cm.getActive() != null);
        Worksheet[] ws = new Worksheet[1];
        int[] count = new int[1];
        ui(() -> {
            count[0] = sheets.getWorksheets().size();
            click(bar, 20);
            ws[0] = sheets.getActive();
        });
        ui(() -> {
            check("Ein Klick öffnet ein neues Worksheet und überschreibt keins", sheets.getWorksheets().size() == count[0] + 1 && ws[0].getEditor().getText().equals(SCRIPT));
            check("Es heißt wie das Skript, der Reiter kürzt", ws[0].getName().startsWith("Index auf Straßen für die schnelle Suche") && ws[0].getTitle().length() <= 38 && ws[0].getTitle().endsWith("…"));
            check("Im Kopf: „von Claude, noch nicht ausgeführt“ und welche Verbindung fehlt", ws[0].getOrigin().getNote().equals("von Claude, noch nicht ausgeführt")
                    && ws[0].getConnectionLabel().equals("HAFEN@PDBORCL"));
            check("Der Hinweis ist weg, die Meldung zählt die Anweisungen", bar.getNotice().isEmpty() && bar.getMessage().equals("3 Anweisungen: CREATE INDEX, INSERT, COMMIT. Es läuft erst, wenn du es ausführst."));
            check("Die Datei im Eingang ist fort, Schließen fragt nach", real.getDir().list().length == 0 && ws[0].isDirty());
        });
        Thread.sleep(300);
        ui(() -> picture(w[0].getFrame(), "40_worksheet"));
        ui(() -> {
            w[0].getBefehle().finde("run.script").ausfuehren();
            check("F5, während „Hafen“ nicht verbunden ist: Hinweis statt Ausweichen auf die aktive Verbindung", bar.getMessage().contains("ist für „Hafen“, und die ist nicht verbunden")
                    && !ws[0].isRunning() && ws[0].getProfileId().equals(harbour.getId()));
            w[0].getBefehle().finde("run.statement").ausfuehren();
            w[0].getBefehle().finde("run.plan").ausfuehren();
            w[0].getBefehle().finde("tx.commit").ausfuehren();
        });
        Thread.sleep(300);
        check("Auch Strg+Enter, F10 und Commit nicht; nirgends ist etwas angekommen", !ran(otherDb, "strasse_ix") && !ran(otherDb, "PLAN") && otherDb.commits == 0);
        ui(() -> check("Es gilt weiter als nicht ausgeführt", ws[0].getOrigin() == Worksheet.Origin.CLAUDE_NEW));

        cm.open(harbour, "x".toCharArray());
        waitFor(() -> cm.getSession(harbour.getId()) != null);
        Thread.sleep(200);
        check("Verbinden führt nichts aus", !ran(harbourDb, "strasse_ix"));
        ui(() -> {
            w[0].getDock().showView(ws[0].getId());
            w[0].getBefehle().finde("run.plan").ausfuehren();
        });
        check("Ein Ausführungsplan zählt nicht als ausgeführt", waitFor(() -> !ws[0].isRunning()) && ws[0].getOrigin() == Worksheet.Origin.CLAUDE_NEW);
        ui(() -> w[0].getBefehle().finde("run.script").ausfuehren());
        check("Mit der richtigen Verbindung läuft es, wenn der Benutzer es startet", waitFor(() -> !ws[0].isRunning() && ran(harbourDb, "notiz")) && !ran(otherDb, "notiz"));
        ui(() -> check("Danach steht nur noch „von Claude“ da", ws[0].getOrigin().getNote().equals("von Claude")));

        ui(() -> {
            Worksheet own = sheets.newWorksheet(harbour.getId());
            check("Eigene Worksheets bleiben, wie sie waren", !own.isFromClaude() && own.getName().startsWith("SQL ") && own.getOrigin().getNote().isEmpty());
        });

        call(tool, null, "Erstes", "SELECT 1 FROM dual;", "Hafen");
        call(tool, null, "Zweites", "SELECT 2 FROM dual;", "Hafen");
        call(tool, null, "Drittes", "SELECT 3 FROM dual;", "Abgewrackt");
        check("Was während der Arbeit ankommt, bemerkt das Programm selbst", waitFor(() -> "3 Skripte von Claude".equals(bar.getNotice())));
        ui(() -> {
            String m = items(w[0].getWaitingMenu());
            check("Bei mehreren kommt eine Auswahl: " + m, m.matches("„Erstes“ · Hafen · \\d\\d:\\d\\d\\|„Zweites“ · Hafen · \\d\\d:\\d\\d\\|„Drittes“ · Abgewrackt · \\d\\d:\\d\\d\\|Alle öffnen\\|Alle verwerfen …\\|"));
            choose(w[0].getWaitingMenu(), "„Drittes“");
            check("Gibt es die Verbindung nicht mehr, bleibt das Worksheet ohne", sheets.getActive().getProfileId() == null && bar.getMessage().contains("„Abgewrackt“ gibt es nicht mehr"));
            w[0].getBefehle().finde("run.script").ausfuehren();
            check("Und läuft erst, wenn der Benutzer eine gewählt hat", bar.getMessage().contains("hat keine Verbindung") && !sheets.getActive().isRunning());
            w[0].setDiscardAsker(() -> false);
            choose(w[0].getWaitingMenu(), "Alle verwerfen");
            check("Verwerfen fragt; bei Nein bleibt alles", "2 Skripte von Claude".equals(bar.getNotice()));
            int before = sheets.getWorksheets().size();
            choose(w[0].getWaitingMenu(), "Alle öffnen");
            check("„Alle öffnen“ öffnet jedes in seinem Worksheet", sheets.getWorksheets().size() == before + 2 && bar.getNotice().isEmpty());
        });
        call(tool, null, "Viertes", "SELECT 4 FROM dual;", "Hafen");
        call(tool, null, "Fünftes", "SELECT 5 FROM dual;", "Hafen");
        ui(() -> {
            w[0].checkInbox();
            w[0].setDiscardAsker(() -> true);
            choose(w[0].getWaitingMenu(), "Alle verwerfen");
            check("Verworfen ist verworfen", bar.getNotice().isEmpty() && real.getDir().list().length == 0);
            w[0].getBefehle().finde("sheet.claude").ausfuehren();
            check("Der Befehl sagt, wenn nichts wartet", bar.getMessage().equals("Es wartet kein Skript von Claude"));
        });
        StringBuilder big = new StringBuilder();
        while (big.length() < ScriptInbox.MAX_CHARS - 200) {
            big.append("INSERT INTO messwert (id, tiefe, ort) VALUES (").append(big.length()).append(", 12.5, 'Kieler Förde');\n");
        }
        call(tool, null, "Groß", big.toString(), "Hafen");
        long[] ms = new long[1];
        ui(() -> {
            w[0].checkInbox();
            long t0 = System.nanoTime();
            click(bar, 20);
            ms[0] = (System.nanoTime() - t0) / 1000000;
        });
        check("Das größte erlaubte Skript geht auf: " + ms[0] + " ms", ms[0] < 8000);
        ui(() -> w[0].shutdown());
        call(tool, null, "Nach Feierabend", "SELECT 6 FROM dual;", "Hafen");
        Thread.sleep(2500);
        check("Nach dem Beenden sieht niemand mehr nach, das Skript wartet", bar.getNotice().isEmpty() && real.list().size() == 1);
        real.take(real.list().get(0));
    }

    // ------------------------------------------------------------------ Über den Neustart

    private static void session(File tmp) throws Exception {
        System.out.println("Über den Neustart");
        ProfileStore store = new ProfileStore(new File(tmp, "s40.properties"));
        ConnectionProfile p = profile("Hafen", "hafen");
        store.save(p);
        File set = new File(tmp, "s40-set.properties");
        FakeDb db = new FakeDb();
        ui(() -> {
            MainWindow w = new MainWindow(new Settings(set), store, new MemoryPasswordVault(), new ConnectionManager((url, props) -> db.connection()));
            w.getSheets().openFromClaude("Aufräumen", "DELETE FROM alt;\n", p.getId());
            w.getSheets().newWorksheet(null).getEditor().setText("SELECT 1 FROM dual;");
            w.shutdown();
            w = new MainWindow(new Settings(set), store, new MemoryPasswordVault(), new ConnectionManager((url, props) -> db.connection()));
            List<Worksheet> l = w.getSheets().getWorksheets();
            Worksheet a = l.get(0);
            check("Name, Herkunft und Verbindung sind wieder da", l.size() == 2 && a.getName().equals("Aufräumen") && a.getOrigin() == Worksheet.Origin.CLAUDE_NEW
                    && p.getId().equals(a.getProfileId()) && a.getConnectionLabel().equals("HAFEN@PDBORCL") && w.getDock().getViewTitle(a.getId()).equals("* Aufräumen"));
            check("Das eigene daneben trägt nichts davon", !l.get(1).isFromClaude() && l.get(1).getName().startsWith("SQL "));
            File f = new File(tmp, "aufraeumen.sql");
            w.getSheets().saveTo(a, f);
            check("Gespeichert heißt es wie die Datei, woher es kam, steht weiter im Kopf", a.getName().equals("aufraeumen.sql") && a.isFromClaude());
            w.shutdown();
        });
        check("Das Skript selbst zählt die Anweisungen richtig, auch mit PL/SQL", ScriptInbox.describe(SqlScriptSplitter.split("BEGIN NULL; END;\n/\nCREATE OR REPLACE PROCEDURE p AS BEGIN NULL; END;\n/\n"))
                .startsWith("2 Anweisungen: BEGIN"));
    }
}
