package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.app.StatusBar;
import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.mcp.ClaudeLinkDialog;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.McpTool;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.mcp.WorksheetTool;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

/**
 * Prüft „Skript ins Worksheet“ mit der echten Datenbank dieses Rechners, ohne Claude Desktop: Ein Skript geht durch das Werkzeug in den
 * Eingang, das Hauptfenster meldet es, ein Klick öffnet es, und es läuft erst auf Befehl und nur über seine Verbindung. Danach dasselbe
 * mit dem gebauten Server und dem echten Eingang, wenn das Profil dafür freigegeben ist; dieses Skript nimmt der Lauf gleich wieder heraus.
 *
 * <p>Der Lauf liest in der Datenbank nur. Das Hauptfenster arbeitet mit Kopien in einem eigenen Ordner; Einstellungen, offene Worksheets,
 * Profile und Freigaben von Oracle_Developer bleiben, wie sie sind. Aufruf mit dem Namen eines Profils (ohne Angabe DB02), dessen Passwort
 * gemerkt ist. Nebenbei entsteht das Bild {@code docs/bilder/claude_skript.png} für die README.</p>
 */
public final class Phase40Check {

    private static final String PREFERRED = "DB02";
    private static final String SCRIPT = "-- Prüflauf der Phase 40, liest nur\nSELECT table_name, num_rows, last_analyzed\n  FROM user_tables\n"
            + " ORDER BY num_rows DESC NULLS LAST;\n\nSELECT COUNT(*) AS tabellen, 'Moin von Claude' AS gruss\n  FROM user_tables;\n";

    private static int passed;
    private static int failed;

    private Phase40Check() { }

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
        for (long end = System.currentTimeMillis() + 60000; System.currentTimeMillis() < end && !ok[0]; Thread.sleep(25)) {
            ui(() -> ok[0] = c.ok());
        }
        return ok[0];
    }

    public static void main(String[] args) throws Exception {
        String wanted = args.length > 0 ? args[0] : PREFERRED;
        ConnectionProfile p = null;
        for (ConnectionProfile c : new ProfileStore().list()) {
            if (c.getName().equalsIgnoreCase(wanted)) {
                p = c;
            }
        }
        if (p == null || !p.isSavePassword()) {
            System.out.println(p == null ? "Das Profil „" + wanted + "“ gibt es nicht." : "Zu „" + wanted + "“ ist kein Passwort gemerkt.");
            System.exit(1);
        }
        File real = AppPaths.existingDir();
        boolean shared = new ClaudeShares(new File(real, ClaudeShares.FILE)).of(p).contains(ClaudeShare.WORKSHEET);
        String before = stand(real);
        program(p, shared);
        run(p, new DpapiPasswordVault(new File(real, "vault.properties")), DriverManager::getConnection, new File("docs/bilder"));
        check("Einstellungen, offene Worksheets, Profile und Freigaben von Oracle_Developer sind unverändert", before.equals(stand(real)));
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Größe und Zeit aller Dateien im Datenverzeichnis, die das Hauptfenster sonst schreibt. */
    private static String stand(File dir) {
        StringBuilder sb = new StringBuilder();
        for (File d : new File[] {dir, new File(dir, "sheets")}) {
            File[] l = d.listFiles(File::isFile);
            if (l != null) {
                Arrays.sort(l);
                for (File f : l) {
                    sb.append(f.getName()).append(' ').append(f.length()).append(' ').append(f.lastModified()).append('\n');
                }
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ Gebauter Server

    private static String line(int id, String title, String sql, String connection, String meta) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("titel", title);
        a.put("sql", sql);
        a.put("verbindung", connection);
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"worksheet\",\"arguments\":" + JsonWriter.write(a) + meta + "}}\n";
    }

    private static void program(ConnectionProfile p, boolean shared) throws Exception {
        System.out.println("Gebautes Programm");
        File exe = ClaudeLinkDialog.findProgram();
        if (exe == null) {
            note("exe/OracleDeveloperMCP gibt es noch nicht: Ant-Ziel „mcp“");
            return;
        }
        String title = "Phase40Check " + System.currentTimeMillis();
        Process run = new ProcessBuilder(exe.getPath()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        run.getOutputStream().write(("{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"Phase40Check\",\"version\":\"1\"}}}\n{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}\n"
                + line(2, title, SCRIPT, p.getName(), "")).getBytes(StandardCharsets.UTF_8));
        run.getOutputStream().close();
        String[] l = new String(run.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim().split("\n");
        String version = l.length < 3 ? null : Json.text(Json.parse(l[0]), "result", "serverInfo", "version");
        if (!OracleDeveloperMcp.VERSION.equals(version)) {
            note("exe/OracleDeveloperMCP ist Version " + version + ", der Quelltext " + OracleDeveloperMcp.VERSION + ": Claude Desktop beenden, Ant-Ziel „mcp“ starten");
            return;
        }
        check("Version " + version + " mit " + Json.list(Json.parse(l[1]), "result", "tools").size() + " Werkzeugen", Json.list(Json.parse(l[1]), "result", "tools").size() == 9);
        Object answer = Json.parse(l[2]);
        String text = Json.text(Json.list(answer, "result", "content").get(0), "text");
        boolean error = Boolean.TRUE.equals(Json.at(answer, "result", "isError"));
        if (!shared) {
            check("„" + p.getName() + "“ ist nicht für Skripte freigegeben, also lehnt er ab", error && text.contains("nicht freigegeben"));
            note("Für den ganzen Weg: Rechtsklick auf „" + p.getName() + "“, „Für Claude freigeben …“, „Skripte ins Worksheet“, dann diesen Lauf wiederholen");
            return;
        }
        ScriptInbox inbox = new ScriptInbox(ScriptInbox.dirIn(new File(System.getProperty("user.home"))));
        ScriptInbox.Script mine = null;
        for (ScriptInbox.Script s : inbox.list()) {
            mine = s.getTitle().equals(title) ? s : mine;
        }
        check("Das Skript kommt im echten Eingang an, Zeichen für Zeichen" + (error ? ": " + text : ""), !error && mine != null && mine.getSql().equals(SCRIPT)
                && p.getId().equals(mine.getProfileId()));
        check("Und ist wieder herausgenommen", mine != null && inbox.take(mine));
    }

    // ------------------------------------------------------------------ Hauptfenster mit Datenbank

    static void run(ConnectionProfile p, PasswordVault vault, ConnectionFactory factory, File pictures) throws Exception {
        File tmp = Files.createTempDirectory("oradev40check").toFile();
        // Ab hier gehören Datenverzeichnis und Benutzerordner diesem Lauf
        System.setProperty(AppPaths.PROP_HOME, new File(tmp, "programm").getPath());
        System.setProperty("user.home", new File(tmp, "benutzer").getPath());
        ProfileStore store = new ProfileStore(new File(AppPaths.dataDir(), "connections.properties"));
        store.save(p);
        new ClaudeShares().set(p, EnumSet.of(ClaudeShare.WORKSHEET));
        ConnectionManager manager = new ConnectionManager(factory);
        ScriptInbox inbox = new ScriptInbox(ScriptInbox.dirIn(new File(System.getProperty("user.home"))));
        McpTool tool = new WorksheetTool(new McpSessions(AppPaths.dataDir(), vault, factory), new ScriptInbox(inbox.getDir()));

        System.out.println("Skript für " + p.getName());
        put(tool, "Tabellen nach Größe", p.getName());
        MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(tmp, "einstellungen.properties")), store, vault, manager);
            w[0].getFrame().setPreferredFrameSize(new Dimension(1320, 820));
            w[0].show();
        });
        StatusBar bar = w[0].getStatusBar();
        try {
            check("Die Statuszeile meldet das Skript", waitFor(() -> "1 Skript von Claude".equals(bar.getNotice())));
            Worksheet[] ws = new Worksheet[1];
            ui(() -> {
                bar.clickNotice();
                ws[0] = w[0].getSheets().getActive();
                check("Ein Klick öffnet es: „" + ws[0].getName() + "“, " + ws[0].getOrigin().getNote(), ws[0].getEditor().getText().equals(SCRIPT)
                        && ws[0].getOrigin() == Worksheet.Origin.CLAUDE_NEW && ws[0].getProfileId().equals(p.getId()));
                w[0].getBefehle().finde("run.script").ausfuehren();
                check("Nicht verbunden: F5 führt nichts aus und sagt, welche Verbindung fehlt", !ws[0].isRunning() && bar.getMessage().contains("„" + p.getName() + "“"));
            });
            char[] pw = vault.load(p.getId());
            OraSession s = manager.open(p, pw);
            note(s.describe());
            waitFor(() -> manager.getSession(p.getId()) != null);
            Thread.sleep(1500);
            ui(() -> check("Verbinden allein startet nichts", ws[0].getResult() == null && ws[0].getOrigin() == Worksheet.Origin.CLAUDE_NEW));
            put(tool, "Noch eins", p.getName());
            check("Ein zweites kommt an, während das Programm offen ist", waitFor(() -> "1 Skript von Claude".equals(bar.getNotice())));
            picture(w[0], pictures);
            ui(() -> {
                w[0].getDock().showView(ws[0].getId());
                w[0].getBefehle().finde("run.script").ausfuehren();
            });
            check("Auf Befehl läuft es durch", waitFor(() -> !ws[0].isRunning() && ws[0].getResult() != null && ws[0].getResult().columnNamed("GRUSS") >= 0));
            int tables;
            try (Statement st = s.getConnection().createStatement(); ResultSet r = st.executeQuery("SELECT COUNT(*) FROM user_tables")) {
                r.next();
                tables = r.getInt(1);
            }
            ui(() -> {
                ResultCursor c = ws[0].getResult();
                check("Ergebnis: " + tables + " Tabellen, „" + c.getRow(0)[1].getText() + "“", c.getRow(0)[0].getText().equals(String.valueOf(tables))
                        && c.getRow(0)[1].getText().equals("Moin von Claude"));
                check("Der Kopf sagt nur noch „von Claude“", ws[0].getOrigin() == Worksheet.Origin.CLAUDE_RUN);
                SqlRunner r = w[0].getSheets().runner(p.getId());
                check("Keine offene Transaktion", !r.hasOpenTransaction());
            });
        } finally {
            ui(() -> {
                w[0].shutdown();
                w[0].getFrame().dispose();
            });
        }
    }

    private static void put(McpTool tool, String title, String connection) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<McpTool> tools = Arrays.asList(tool);
        new McpServer("pruefung", "Prüfung", "1", "", tools, new PrintStream(new ByteArrayOutputStream())).serve(new ByteArrayInputStream(line(1, title, SCRIPT, connection,
                ",\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + McpServer.MODERN + "\",\"io.modelcontextprotocol/clientCapabilities\":{}}")
                .getBytes(StandardCharsets.UTF_8)), out);
        Object a = Json.parse(new String(out.toByteArray(), StandardCharsets.UTF_8).trim());
        String text = Json.text(Json.list(a, "result", "content").get(0), "text");
        check("„worksheet“: " + text.split("\n")[0], !Boolean.TRUE.equals(Json.at(a, "result", "isError")));
    }

    private static void picture(MainWindow w, File dir) throws Exception {
        if (!dir.isDirectory()) {
            note("Kein Bild für die README: den Ordner docs/bilder gibt es im Arbeitsverzeichnis nicht");
            return;
        }
        Thread.sleep(1500);
        ui(() -> {
            JRootPane root = w.getFrame().getRootPane();
            BufferedImage img = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            root.paint(g);
            g.dispose();
            File f = new File(dir, "claude_skript.png");
            ImageIO.write(img, "png", f);
            note("Bild für die README: " + f.getPath());
        });
    }
}
