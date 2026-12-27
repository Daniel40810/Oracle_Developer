package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.report.ListingBuilder;
import com.dan.oradev.report.PdfDoc;
import com.dan.oradev.report.PdfFont;
import com.dan.oradev.report.Report;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.user.AccessFolder;
import com.dan.oradev.user.PasswordMaker;
import com.dan.oradev.user.UserCatalog;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserRights;
import com.dan.oradev.user.UserWizard;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 35, ohne Datenbank: Passwörter in Historie und Exporten maskiert, Passwort-Erzeuger, Ordner
 * für die Zugangsdaten (Git blendet ihn aus oder es wird nichts geschrieben), Kennwortschutz im PDF, Rechte und
 * Vorlagen, der Wizard „Neuer Benutzer“ von Schritt 1 bis zum PDF mit {@link FakeUserDb} – auch mit Fehlern: anhalten,
 * nochmal versuchen, auslassen, wieder entfernen – und der Einbau ins Hauptfenster. Alle PDFs entstehen in einem
 * temporären Ordner, die Passwörter sind erfunden. Gegen die echte Datenbank prüft {@link Phase35Check}.
 */
public final class Phase35SmokeTest {

    private static int passed;
    private static int failed;

    private Phase35SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(final UiTask r) throws Exception {
        final Exception[] err = new Exception[1];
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

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test35").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testMask(home);
            testPassword();
            testFolder(home);
            testCrypt();
            testRights();
            testWizard(home);
            testTrouble(home);
            testMainWindow(home);
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        } finally {
            delete(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) {
            for (File x : l) {
                delete(x);
            }
        }
        f.delete();
    }

    private static String read(File f) throws Exception {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    // ------------------------------------------------------------------ Maskieren

    private static void mask(String what, String in, String out) {
        String got = SecretMask.mask(in);
        check(what + ": " + got.replace('\n', ' '), out.equals(got));
    }

    private static void testMask(File home) throws Exception {
        System.out.println("Passwörter maskieren");
        mask("CREATE USER mit Anführungszeichen", "CREATE USER hafen IDENTIFIED BY \"Ge heim;1\" QUOTA 5M ON users",
                "CREATE USER hafen IDENTIFIED BY *** QUOTA 5M ON users");
        mask("CREATE USER ohne", "create user hafen identified by geheim1;", "create user hafen identified by ***;");
        mask("ALTER USER … REPLACE", "ALTER USER hafen IDENTIFIED BY neu1 REPLACE alt1", "ALTER USER hafen IDENTIFIED BY *** REPLACE ***");
        mask("IDENTIFIED BY VALUES", "ALTER USER x IDENTIFIED BY VALUES 'S:ABC;T:DEF'", "ALTER USER x IDENTIFIED BY VALUES '***'");
        mask("Datenbank-Link", "CREATE DATABASE LINK l CONNECT TO a IDENTIFIED BY pw1 USING 'ORCL'",
                "CREATE DATABASE LINK l CONNECT TO a IDENTIFIED BY *** USING 'ORCL'");
        mask("manage_user", "BEGIN\n  manage_user('HAFEN', 'geheim''1');\nEND;", "BEGIN\n  manage_user('HAFEN', '***');\nEND;");
        mask("manage_user aus dem Schnipsel, leer", "manage_user('', '');", "manage_user('', '');");
        mask("Benannter Parameter", "anlegen(p_name => 'X', p_password => 'geheim')", "anlegen(p_name => 'X', p_password => '***')");
        mask("CONNECT", "CONNECT system/geheim@//localhost:1521/PDBORCL", "CONNECT system/***@//localhost:1521/PDBORCL");
        mask("Text in EXECUTE IMMEDIATE", "EXECUTE IMMEDIATE 'CREATE USER x IDENTIFIED BY geheim'", "EXECUTE IMMEDIATE 'CREATE USER x IDENTIFIED BY ***'");
        for (String same : new String[] {"CREATE USER ctx_demo IDENTIFIED BY <<PASSWORT>>", "ALTER USER x IDENTIFIED BY &pw",
            "l := 'IDENTIFIED BY \"' || p_pw || '\"';", "l := 'IDENTIFIED BY ' || p_pw;", "SELECT connect_time FROM v$session",
            "SELECT * FROM t START WITH a = 1 CONNECT BY PRIOR a/2 = b"}) {
            mask("Kein Passwort, bleibt", same, same);
        }

        File log = new File(home, "alt.log");
        Files.write(log.toPath(), ("1000\tSYSTEM@PDBORCL\t1\t12\t0\tCREATE USER alt IDENTIFIED BY \"UraltGeheim\"\n"
                + "2000\tDB02@PDBORCL\t1\t3\t1\tSELECT 1 FROM dual\n").getBytes(StandardCharsets.UTF_8));
        SqlHistory h = new SqlHistory(log);
        check("Alte Historie: Die Datei ist nach dem ersten Lesen maskiert, die Einträge bleiben", h.size() == 2
                && !read(log).contains("UraltGeheim") && read(log).contains("IDENTIFIED BY ***") && read(log).contains("SELECT 1 FROM dual"));
        h.add(new SqlHistory.Entry(3000, "S", true, 1, 0, "BEGIN manage_user('A', 'NeuGeheim'); END;"));
        h.save();
        check("Neue Einträge ebenso", !read(log).contains("NeuGeheim") && h.list("manage_user").get(0).getSql().contains("'***'"));

        String text = "-- Benutzer\nCREATE USER a IDENTIFIED BY \"ListenGeheim\";\nSELECT 2 FROM dual;\n";
        Report r = ListingBuilder.build("x", new ListingBuilder.Source(ListingBuilder.Language.SQL, "x", text), false, 0, null);
        StringBuilder all = new StringBuilder();
        for (Report.Chapter c : r.getChapters()) {
            for (Report.Entry e : c.getEntries()) {
                all.append(e.getSql()).append('\n').append(e.getText()).append('\n');
            }
        }
        check("Export des Worksheets: maskiert", all.toString().contains("IDENTIFIED BY ***") && !all.toString().contains("ListenGeheim"));
        ListingBuilder.Source sel = new ListingBuilder.Source(ListingBuilder.Language.SQL, "x", text)
                .selection(text.indexOf("SELECT"), text.length());
        check("Eine Markierung trifft trotz der Maske die richtigen Zeilen", ListingBuilder.build("x", sel, true, 0, null)
                .getChapters().get(0).getEntries().get(0).getSql().startsWith("SELECT 2"));
    }

    // ------------------------------------------------------------------ Passwort

    private static void testPassword() {
        System.out.println("Passwort");
        Set<String> seen = new HashSet<String>();
        boolean form = true;
        for (int i = 0; i < 3000; i++) {
            String p = new String(PasswordMaker.create());
            seen.add(p);
            form &= p.length() == 20 && p.matches("[A-Za-z][A-Za-z0-9_]+") && !p.matches(".*[0O1lI].*") && p.matches(".*[a-z].*")
                    && p.matches(".*[A-Z].*") && p.matches(".*[2-9].*") && p.indexOf('_') == p.lastIndexOf('_') && p.indexOf('_') > 0
                    && PasswordMaker.problem(p.toCharArray(), "HAFEN") == null;
        }
        check("3000 erzeugte: 20 Zeichen, gut abzutippen, alle verschieden", form && seen.size() == 3000);
        check("Zu kurz, zu lang, Anführungszeichen, Leerzeichen, wie der Name: abgelehnt mit Grund",
                PasswordMaker.problem("kurz1".toCharArray(), "X").contains("mindestens 8")
                && PasswordMaker.problem("0123456789012345678901234567890".toCharArray(), "X").contains("höchstens 30")
                && PasswordMaker.problem("ääääääääääääääää".toCharArray(), "X").contains("höchstens 30")
                && PasswordMaker.problem("abc\"defgh".toCharArray(), "X").contains("Anführungszeichen")
                && PasswordMaker.problem("abc defgh".toCharArray(), "X").contains("Leerzeichen")
                && PasswordMaker.problem("hafen2026".toCharArray(), "HAFEN2026").contains("Benutzername"));
        check("Eigenes mit Sonderzeichen und Umlaut geht; was das PDF nicht zeigen kann, nicht",
                PasswordMaker.problem("Möwe#2026!".toCharArray(), "X") == null && PasswordMaker.problem("Möwe→2026".toCharArray(), "X").contains("PDF"));
    }

    // ------------------------------------------------------------------ Ordner

    private static File repo(File home, String name, String ignore) throws Exception {
        File r = new File(home, name);
        new File(r, ".git").mkdirs();
        if (ignore != null) {
            Files.write(new File(r, ".gitignore").toPath(), ignore.getBytes(StandardCharsets.UTF_8));
        }
        return r;
    }

    private static AccessFolder.State state(File repo) {
        return new AccessFolder(new File(repo, AccessFolder.NAME)).state();
    }

    private static void testFolder(File home) throws Exception {
        System.out.println("Ordner für die Zugangsdaten");
        check("Regel mit und ohne Schrägstriche, auch mit Windows-Zeilenenden",
                state(repo(home, "r1", "/dist/\r\n/zugangsdaten/\r\n")) == AccessFolder.State.IGNORED
                && state(repo(home, "r2", "zugangsdaten\n")) == AccessFolder.State.IGNORED
                && state(repo(home, "r3", "# Kommentar\nzugangsdaten/\n")) == AccessFolder.State.IGNORED);
        check("Ohne Regel, auskommentiert oder ähnlich benannt: Git nähme ihn mit",
                state(repo(home, "r4", "/dist/\n")) == AccessFolder.State.VISIBLE
                && state(repo(home, "r5", "#/zugangsdaten/\n/zugangsdaten2/\n")) == AccessFolder.State.VISIBLE
                && state(repo(home, "r6", null)) == AccessFolder.State.VISIBLE);
        File bad = repo(home, "r7", "/dist/\r\n/lib/");
        AccessFolder f = new AccessFolder(new File(bad, AccessFolder.NAME));
        String error = "";
        try {
            f.prepare();
        } catch (java.io.IOException ex) {
            error = ex.getMessage();
        }
        check("Dann schreibt nichts, nicht einmal der Ordner entsteht", error.contains(".gitignore") && !f.getDir().exists());
        f.addRule();
        check("„In .gitignore eintragen“ hängt die Zeile an, mit den Zeilenenden der Datei",
                read(new File(bad, ".gitignore")).equals("/dist/\r\n/lib/\r\n/zugangsdaten/\r\n") && f.state() == AccessFolder.State.IGNORED);
        f.prepare();
        check("Danach ist der Ordner da und leer", f.getDir().isDirectory() && f.getDir().list().length == 0);
        Files.write(new File(f.getDir(), "Zugang X.pdf").toPath(), new byte[1]);
        check("Eine vorhandene Datei wird nie überschrieben", f.file("Zugang X.pdf").getName().equals("Zugang X (2).pdf"));
        File free = new File(home, "frei/zugangsdaten");
        check("Außerhalb eines Repositorys: in Ordnung", new AccessFolder(free).state() == AccessFolder.State.NO_GIT);
        File here = AccessFolder.findProject();
        check("Der Projektordner wird gefunden: " + here, here != null && new File(here, "build.xml").isFile());
    }

    // ------------------------------------------------------------------ PDF mit Kennwort

    private static byte[] pdf(char[] password) throws Exception {
        PdfDoc d = new PdfDoc();
        d.setInfo("Titelprobe", "Zugangsdaten", "Test", new Date());
        PdfDoc.Page p = d.addPage(PdfDoc.A4_SHORT, PdfDoc.A4_LONG);
        p.text(PdfFont.MONO, 12f, 50f, 100f, "Inhaltsprobe", Color.BLACK);
        d.addOutline("Lesezeichen", new PdfDoc.Target(p, 0));
        d.setOpenPassword(password);
        return d.toBytes();
    }

    /** Der entpackte Text aller Seiteninhalte, die sich entpacken lassen. */
    private static String content(byte[] pdf) {
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("/Length (\\d+) >>\\nstream\\n").matcher(raw);
        while (m.find()) {
            Inflater inf = new Inflater();
            inf.setInput(pdf, m.end(), Integer.parseInt(m.group(1)));
            byte[] buf = new byte[200000];
            try {
                out.append(new String(buf, 0, inf.inflate(buf), StandardCharsets.ISO_8859_1));
            } catch (java.util.zip.DataFormatException ex) {
                // verschlüsselt
            } finally {
                inf.end();
            }
        }
        return out.toString();
    }

    private static void testCrypt() throws Exception {
        System.out.println("PDF mit Kennwort");
        byte[] open = pdf(null);
        byte[] shut = pdf("Kennwort-Probe".toCharArray());
        String o = new String(open, StandardCharsets.ISO_8859_1);
        String s = new String(shut, StandardCharsets.ISO_8859_1);
        String title = "005400690074";
        check("Ohne Kennwort wie bisher: PDF 1.4, Inhalt und Titel lesbar", o.startsWith("%PDF-1.4") && !o.contains("/Encrypt")
                && content(open).contains("Inhaltsprobe") && o.contains(title));
        check("Mit Kennwort: AES-256 (V 5, R 6), Inhalt, Titel und Lesezeichen nicht mehr lesbar", s.contains("/Encrypt ")
                && s.contains("/V 5 /R 6") && s.contains("/CFM /AESV3") && !content(shut).contains("Inhaltsprobe") && !s.contains(title)
                && !s.contains("Kennwort-Probe"));
        check("Zweimal dasselbe ergibt nie dieselben Bytes", !Arrays.equals(shut, pdf("Kennwort-Probe".toCharArray())));
    }

    // ------------------------------------------------------------------ Rechte

    private static void testRights() throws Exception {
        System.out.println("Namen, Rechte und Vorlagen");
        FakeUserDb db = new FakeUserDb();
        UserCatalog c = UserCatalog.read(db.open("", props("SYS", "x")));
        check("Tablespaces zur Wahl ohne SYSTEM, SYSAUX, UNDO und TEMP: " + c.getTablespaces(),
                c.getTablespaces().equals(Arrays.asList("ORD_DEMO_DATA", "USERS")) && c.getDefaultTablespace().equals("USERS")
                && c.getTemporary().equals(Arrays.asList("TEMP")));
        check("Namen: vergeben (Benutzer oder Rolle), reserviert, C##, Zeichen, Länge",
                c.nameProblem("aldi").contains("schon") && c.nameProblem("db_mdsys").contains("schon") && c.nameProblem("table").contains("reserviert")
                && c.nameProblem("C##X").contains("PDB") && c.nameProblem("1A").contains("beginnt") && c.nameProblem("HÄFEN") != null
                && c.nameProblem("A23456789012345678901234567890X").contains("30") && c.nameProblem("hafen") == null);
        check("Neue Datendatei liegt neben den vorhandenen", c.dataFile("HAFEN_DATA").equals("C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\HAFEN_DATA01.DBF"));
        Set<String> all = UserRights.preset(UserRights.Template.ALL, null);
        check("Vorlagen: Spatial, Text und Multimedia mit ihrer Rolle, Alles mit allen drei, Lesen nur CREATE SESSION",
                UserRights.preset(UserRights.Template.SPATIAL, null).contains("DB_MDSYS")
                && UserRights.preset(UserRights.Template.TEXT, null).contains("CTX") && !UserRights.preset(UserRights.Template.TEXT, null).contains("DB_MDSYS")
                && UserRights.preset(UserRights.Template.MULTIMEDIA, null).contains("ORDX")
                && all.containsAll(Arrays.asList("DB_MDSYS", "DB_ORDSYS", "DB_CTXSYS", "CTX", "ORDX", "CREATE TABLE"))
                && UserRights.preset(UserRights.Template.READER, null).equals(new HashSet<String>(Arrays.asList("CREATE SESSION"))));
        check("Keine Vorlage wählt DB_CONNECT", !all.contains("DB_CONNECT"));
        UserCatalog.Copy copy = UserCatalog.copy(db.open("", props("SYS", "x")), "ALDI");
        check("Wie ALDI: ohne ANY-Rechte und ohne DB_CONNECT, deren Projektrechte aber direkt: " + copy.getSystem(),
                copy.getSystem().containsAll(Arrays.asList("CREATE CLUSTER", "CREATE SESSION", "CREATE TABLE", "CREATE TRIGGER", "CREATE VIEW"))
                && copy.getSystem().size() == 5 && copy.getSkipped().containsAll(Arrays.asList("CREATE ANY TRIGGER", "Rolle DB_CONNECT"))
                && copy.getRoles().equals(new HashSet<String>(Arrays.asList("CTXAPP"))));
        check("Objektrechte samt Directory: " + copy.getObjects(), copy.getObjects().equals(Arrays.asList(
                "EXECUTE ON \"CTXSYS\".\"CTX_DDL\"", "READ ON DIRECTORY \"CTX_DEMO_DATEIEN\"")));
    }

    private static java.util.Properties props(String user, String password) {
        java.util.Properties p = new java.util.Properties();
        p.setProperty("user", user);
        p.setProperty("password", password);
        return p;
    }

    // ------------------------------------------------------------------ Wizard

    private static ConnectionProfile profile(String name, String user, ConnectionRole role) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setUser(user);
        p.setService("PDBORCL");
        p.setRole(role);
        return p;
    }

    /** Ein Programm drumherum, das alles nur aufschreibt. */
    private static final class Host implements UserWizard.Host {
        final FakeUserDb db;
        final File dir;
        final List<ConnectionProfile> profiles = new ArrayList<ConnectionProfile>(Arrays.asList(
                profile("DB02", "DB02", ConnectionRole.DEFAULT), profile("System", "SYS", ConnectionRole.SYSDBA)));
        final List<String> saved = new ArrayList<String>();
        boolean vaultFails;
        String status = "";

        Host(FakeUserDb db, File dir) {
            this.db = db;
            this.dir = dir;
        }

        @Override
        public List<ConnectionProfile> profiles() { return profiles; }

        @Override
        public char[] password(Window owner, ConnectionProfile profile) { return "dba".toCharArray(); }

        @Override
        public boolean isNameTaken(String connectionName) { return "DB02".equalsIgnoreCase(connectionName); }

        @Override
        public String setting(String key, String def) { return UserWizard.FOLDER.equals(key) ? dir.getPath() : def; }

        @Override
        public void putSetting(String key, String value) { }

        @Override
        public File chooseFolder(Component parent, File current) { return null; }

        @Override
        public void openFile(File file) { }

        @Override
        public void status(String text) { status = text; }

        @Override
        public void created(UserCreator run, boolean claudeInfo) { }

        @Override
        public void testLogin(ConnectionProfile p, char[] pw) throws Exception { new ConnectionManager(db).test(p, pw); }

        @Override
        public void saveConnection(ConnectionProfile p, char[] pw) throws Exception {
            if (vaultFails) {
                throw new java.io.IOException("Der Tresor antwortet nicht");
            }
            saved.add(p.getName() + " " + p.shortLabel() + " " + new String(pw));
        }

        @Override
        public void removeConnection(ConnectionProfile p) { saved.clear(); }

        @Override
        public Color accent() { return new Color(0x00857A); }
    }

    private static void idle(final UserWizard w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 1200 && calm < 3; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static void next(UserWizard w) throws Exception {
        ui(w::next);
        idle(w);
    }

    private static UserWizard wizard(final FakeUserDb db, final Host host) throws Exception {
        final UserWizard[] w = new UserWizard[1];
        ui(() -> w[0] = new UserWizard(new ConnectionManager(db), host, null));
        return w[0];
    }

    private static String tasks(UserWizard w) {
        StringBuilder sb = new StringBuilder();
        for (UserCreator.Task t : w.getCreator().getTasks()) {
            sb.append(t.getState()).append(' ').append(t.getLabel()).append(" | ").append(t.getDetail()).append('\n');
        }
        return sb.toString();
    }

    private static void testWizard(File home) throws Exception {
        System.out.println("Wizard, alles in Ordnung");
        final FakeUserDb db = new FakeUserDb();
        File repo = repo(home, "projekt", "/dist/\r\n");
        final File dir = new File(repo, AccessFolder.NAME);
        final Host host = new Host(db, dir);
        final UserWizard w = wizard(db, host);
        ui(() -> check("Beginnt mit dem DBA-Profil und einem fertigen Vorschlag für das Passwort",
                String.valueOf(w.getDbaBox().getSelectedItem()).startsWith("System") && w.getPasswordField().getText().length() == 20));
        next(w);
        check("Ohne Namen geht es nicht weiter und keine Verbindung wird geöffnet", w.getStep() == 0 && w.getMessage().contains("Namen") && db.open == 0);
        ui(() -> w.getNameField().setText("aldi"));
        next(w);
        check("Vergebener Name: " + w.getMessage(), w.getStep() == 0 && w.getMessage().contains("schon"));
        ui(() -> {
            w.getNameField().setText("hafen");
            w.getPurposeField().setText("Projekt Hafenkarte");
        });
        next(w);
        check("Freier Name: weiter zum Passwort; bis hier nur gelesen, eine eigene Sitzung offen", w.getStep() == 1 && db.executed.isEmpty() && db.open == 1);
        check("Ablauf: DEFAULT mit 180 Tagen vorbelegt, ohne Ablauf wählbar", String.valueOf(w.getProfileBox().getSelectedItem()).contains("180 Tagen")
                && String.valueOf(w.getProfileBox().getItemAt(1)).equals("ORADEV_APP – kein Ablauf (wird angelegt)"));
        ui(() -> w.getPasswordField().setText("kurz"));
        next(w);
        check("Zu kurzes Passwort hält auf", w.getStep() == 1 && w.getMessage().contains("mindestens"));
        final String pw = "Probe_Passwort7";
        ui(() -> {
            w.getPasswordField().setText(pw);
            w.getProfileBox().setSelectedIndex(1);
        });
        next(w);
        ui(() -> {
            w.getTablespaceBox().setSelectedItem("Neuer Tablespace …");
            check("Neuer Tablespace: Name vorgeschlagen", w.getTablespaceField().getText().equals("HAFEN_DATA"));
            w.getTablespaceField().setText("users");
        });
        next(w);
        check("Einen vorhandenen Tablespace legt er nicht neu an", w.getStep() == 2 && w.getMessage().contains("gibt es schon"));
        ui(() -> w.getTablespaceField().setText("HAFEN_DATA"));
        next(w);
        ui(() -> {
            w.getTemplateBox().setSelectedItem(UserRights.Template.TEXT);
            check("Vorlage Text: DB_CTXSYS und Pakete an, die anderen Rollen aus", w.getBox("DB_CTXSYS").isSelected() && w.getBox("CTX").isSelected()
                    && w.getBox("CREATE TABLE").isSelected() && !w.getBox("DB_MDSYS").isSelected() && !w.getBox("DB_CONNECT").isSelected());
            w.getBox("CREATE JOB").setSelected(false);
            w.getReadBox().setSelectedItem("CTX_DEMO");
        });
        next(w);
        idle(w);
        check("Ablage: Git nähme den Ordner mit – der Wizard sagt es und bietet den Eintrag an", w.getStep() == 4 && w.getIgnoreButton().isVisible()
                && w.getFolderState().contains("nähme"));
        next(w);
        check("So geht es nicht weiter", w.getStep() == 4 && w.getMessage().contains(".gitignore") && !dir.exists());
        ui(() -> w.getIgnoreButton().doClick());
        idle(w);
        ui(() -> w.getConnectionField().setText("DB02"));
        next(w);
        check("Verbindungsname schon vergeben", w.getStep() == 4 && w.getMessage().contains("gibt es schon"));
        ui(() -> w.getConnectionField().setText("Hafen"));
        next(w);
        String script = w.getPreview();
        check("Zusammenfassung mit maskiertem Passwort, ausgeführt ist noch nichts", w.getStep() == 5 && script.contains("IDENTIFIED BY ***")
                && !script.contains(pw) && db.executed.isEmpty() && w.getNextButton().getText().equals("Anlegen"));
        List<String> verbs = new ArrayList<String>();
        for (SqlStatement s : SqlScriptSplitter.split(script)) {
            verbs.add(s.getVerb());
        }
        check("Das Skript zerfällt in Oracle-Profil, Tablespace, Benutzer, 18 GRANT und den Block zum Lesen", verbs.size() == 22
                && verbs.get(0).equals("CREATE PROFILE") && verbs.get(1).equals("CREATE TABLESPACE") && verbs.get(2).equals("CREATE USER")
                && verbs.get(3).equals("GRANT") && verbs.get(21).equals("DECLARE"));
        next(w);
        check("Angelegt: " + w.getOutcome(), w.isFinished() && w.getOutcome().contains("HAFEN ist angelegt") && w.getNextButton().getText().equals("Fertig"));
        String create = db.executed.get(2);
        check("CREATE USER mit Passwort, Tablespace, Quota und Oracle-Profil", create.contains("IDENTIFIED BY \"" + pw + "\"")
                && create.contains("DEFAULT TABLESPACE HAFEN_DATA") && create.contains("QUOTA UNLIMITED ON HAFEN_DATA") && create.contains("PROFILE ORADEV_APP"));
        check("Rechte wie angekreuzt: Rolle, direkt, Pakete; CREATE JOB nicht", db.executed.contains("GRANT DB_CTXSYS TO HAFEN")
                && db.executed.contains("GRANT CREATE TABLE TO HAFEN") && db.executed.contains("GRANT EXECUTE ON CTXSYS.CTX_DDL TO HAFEN")
                && !db.executed.contains("GRANT CREATE JOB TO HAFEN") && db.executed.get(db.executed.size() - 1).contains("GRANT READ ON \"CTX_DEMO\".\"")
                && tasks(w).contains("41 von 42 lesbar"));
        check("Probeanmeldung mit dem neuen Passwort und Verbindung eingerichtet: " + host.saved.size(), db.logins == 1
                && host.saved.equals(Arrays.asList("Hafen HAFEN@PDBORCL " + pw)));
        File pdf = w.getCreator().getPdf();
        String page = content(Files.readAllBytes(pdf.toPath()));
        check("PDF im Ordner, mit Benutzer, Passwort, Dienst, Rechten und Skript: " + pdf.getName(), pdf.getParentFile().equals(dir)
                && pdf.getName().matches("Zugang HAFEN \\d{4}-\\d\\d-\\d\\d \\d{4}\\.pdf") && page.contains("(HAFEN)") && page.contains("(" + pw + ")")
                && page.contains("jdbc:oracle:thin:@//localhost:1521/PDBORCL") && page.contains("DB_CTXSYS") && page.contains("Projekt Hafenkarte"));
        check("Das Passwort steht genau einmal darin, das Skript zeigt ***", page.split(Pattern.quote(pw), -1).length == 2 && page.contains("***"));
        check("Statuszeile ohne Passwort: " + host.status, host.status.contains("HAFEN") && !host.status.contains(pw) && !tasks(w).contains(pw));
        ui(w::dispose);
        Thread.sleep(200);
        check("Zum Schluss ist die eigene Sitzung zu und das Passwortfeld leer", db.open == 0 && w.getPasswordField().getText().isEmpty());
    }

    // ------------------------------------------------------------------ Wenn etwas schiefgeht

    /** Wie ein Mausklick: FCheckBox führt einen eigenen Zustand, doClick() ändert ihn nicht. */
    private static void click(com.dan.fcheckbox.FCheckBox box) {
        box.setSelected(!box.isSelected());
        for (java.awt.event.ActionListener l : box.getActionListeners()) {
            l.actionPerformed(new java.awt.event.ActionEvent(box, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
        }
    }

    /** Ein Wizard bis kurz vor „Anlegen“. */
    private static UserWizard ready(FakeUserDb db, Host host, final UserRights.Template template) throws Exception {
        final UserWizard w = wizard(db, host);
        ui(() -> w.getNameField().setText("BOJE"));
        next(w);
        next(w);
        next(w);
        ui(() -> w.getTemplateBox().setSelectedItem(template));
        idle(w);
        next(w);
        idle(w);
        next(w);
        return w;
    }

    private static void testTrouble(File home) throws Exception {
        System.out.println("Wizard, wenn etwas schiefgeht");
        File dir = new File(home, "ohnegit/zugangsdaten");

        FakeUserDb db = new FakeUserDb();
        db.dbaViews = false;
        UserWizard w = wizard(db, new Host(db, dir));
        final UserWizard a = w;
        ui(() -> a.getNameField().setText("BOJE"));
        next(w);
        check("Kein DBA: " + w.getMessage(), w.getStep() == 0 && w.getMessage().contains("DBA-Sichten"));
        ui(w::dispose);

        db = new FakeUserDb();
        db.container = "CDB$ROOT";
        w = wizard(db, new Host(db, dir));
        final UserWizard b = w;
        ui(() -> b.getNameField().setText("BOJE"));
        next(w);
        check("CDB-Root: " + w.getMessage(), w.getStep() == 0 && w.getMessage().contains("CDB-Root"));
        ui(w::dispose);

        db = new FakeUserDb();
        db.rolesInstalled = false;
        w = wizard(db, new Host(db, dir));
        final UserWizard c = w;
        ui(() -> c.getNameField().setText("BOJE"));
        next(w);
        next(w);
        next(w);
        ui(() -> {
            c.getTemplateBox().setSelectedItem(UserRights.Template.SPATIAL);
            check("Fehlen die Rollen aus Phase 34, sind sie nicht wählbar", !c.getBox("DB_MDSYS").isEnabled() && !c.getBox("DB_MDSYS").isSelected());
            c.getTemplateBox().setSelectedItem(UserRights.Template.READER);
            check("Nur lesen: keine Quota, nur CREATE SESSION", String.valueOf(c.getQuotaBox().getSelectedItem()).equals("keine Quota")
                    && c.getBox("CREATE SESSION").isSelected() && !c.getBox("CREATE TABLE").isSelected());
            c.getBox("CREATE SESSION").setSelected(false);
        });
        next(w);
        check("Ganz ohne CREATE SESSION geht es nicht weiter", w.getStep() == 3 && w.getMessage().contains("nicht anmelden"));
        ui(w::dispose);

        db = new FakeUserDb();
        Host host = new Host(db, dir);
        db.failAt = "GRANT CREATE VIEW";
        w = ready(db, host, UserRights.Template.FREE);
        next(w);
        check("Ein Recht scheitert: Der Lauf hält an und sagt, wo", !w.isFinished() && w.getCreator().failed() != null
                && w.getCreator().failed().getLabel().equals("CREATE VIEW") && w.getOutcome().contains("noch nicht vollständig")
                && w.getNextButton().getText().equals("Nochmal versuchen") && !w.getBackButton().isEnabled());
        int before = db.executed.size();
        next(w);
        check("Nochmal versuchen macht dort weiter, nichts läuft doppelt", w.isFinished() && db.executed.get(before).equals("GRANT CREATE VIEW TO BOJE")
                && new HashSet<String>(db.executed).size() == db.executed.size());
        ui(w::dispose);

        db = new FakeUserDb();
        host = new Host(db, dir);
        db.failAt = "GRANT CREATE VIEW";
        db.failTimes = 9;
        w = ready(db, host, UserRights.Template.FREE);
        next(w);
        final UserWizard d = w;
        ui(() -> d.getSkipButton().doClick());
        idle(w);
        String page = content(Files.readAllBytes(w.getCreator().getPdf().toPath()));
        check("Schritt auslassen: Der Rest wird angelegt, das PDF nennt das Ausgelassene", w.isFinished() && page.contains("(Ausgelassen)")
                && page.split("CREATE VIEW", -1).length >= 2 && tasks(w).contains("SKIPPED CREATE VIEW"));
        ui(w::dispose);

        db = new FakeUserDb();
        host = new Host(db, dir);
        db.failAt = "CREATE USER";
        w = ready(db, host, UserRights.Template.FREE);
        next(w);
        final UserWizard e = w;
        ui(() -> check("Scheitert CREATE USER, lässt sich das nicht auslassen; das Passwort steht nirgends", !e.getSkipButton().isVisible()
                && e.getUndoButton().isVisible() && e.getOutcome().contains("noch nicht angelegt") && !tasks(e).contains(e.getPasswordField().getText())));
        ui(w::dispose);

        db = new FakeUserDb();
        host = new Host(db, dir);
        host.vaultFails = true;
        w = wizard(db, host);
        final UserWizard f = w;
        ui(() -> f.getNameField().setText("BOJE"));
        next(w);
        next(w);
        ui(() -> f.getTablespaceBox().setSelectedItem("Neuer Tablespace …"));
        next(w);
        next(w);
        idle(w);
        next(w);
        next(w);
        File pdf = w.getCreator().getPdf();
        check("Scheitert der Tresor zum Schluss, sind Benutzer und PDF schon da", !w.isFinished() && db.users.containsKey("BOJE") && pdf.isFile()
                && w.getCreator().failed().getDetail().contains("Tresor"));
        ui(() -> f.getUndoButton().doClick());
        idle(w);
        check("Wieder entfernen: Benutzer, Tablespace und PDF sind weg: " + w.getMessage(), !db.users.containsKey("BOJE")
                && !db.tablespaces.contains("BOJE_DATA") && !pdf.exists() && w.getMessage().contains("Entfernt: Benutzer BOJE, Tablespace BOJE_DATA, PDF"));
        host.vaultFails = false;
        ui(() -> check("Danach lässt sich der Plan ändern", f.getBackButton().isEnabled()));
        next(w);
        check("Oder unverändert neu anlegen", w.isFinished() && db.users.containsKey("BOJE") && host.saved.size() == 1);
        ui(w::dispose);

        db = new FakeUserDb();
        host = new Host(db, dir);
        host.vaultFails = true;
        w = ready(db, host, UserRights.Template.FREE);
        next(w);
        db.objects = 3;
        final UserWizard g = w;
        ui(() -> g.getUndoButton().doClick());
        idle(w);
        check("Hat der Benutzer schon Objekte, bleibt er: " + w.getMessage(), db.users.containsKey("BOJE") && w.getMessage().contains("besitzt schon 3 Objekte"));
        ui(w::dispose);

        db = new FakeUserDb();
        host = new Host(db, dir);
        w = wizard(db, host);
        final UserWizard h = w;
        ui(() -> h.getNameField().setText("BOJE"));
        next(w);
        next(w);
        next(w);
        ui(() -> {
            h.getTemplateBox().setSelectedItem(UserRights.Template.LIKE);
            h.getLikeBox().setSelectedItem("ALDI");
        });
        idle(w);
        check("Wie ALDI: " + w.getLikeHint(), w.getLikeHint().contains("CREATE ANY TRIGGER") && w.getLikeHint().contains("DB_CONNECT"));
        next(w);
        idle(w);
        ui(() -> {
            click(h.getConnectionBox());
            click(h.getProtectBox());
            h.getPdfPasswordField().setText("kurz");
            check("Ohne Verbindung auch keine Claude-Info", !h.getClaudeBox().isEnabled());
        });
        next(w);
        check("Kennwort für das PDF zu kurz", w.getStep() == 4 && w.getMessage().contains("6 Zeichen"));
        ui(() -> h.getPdfPasswordField().setText("Hafenlicht"));
        next(w);
        next(w);
        String raw = new String(Files.readAllBytes(w.getCreator().getPdf().toPath()), StandardCharsets.ISO_8859_1);
        check("PDF mit Kennwort geschrieben, keine Verbindung eingerichtet", w.isFinished() && raw.contains("/AESV3") && host.saved.isEmpty()
                && content(raw.getBytes(StandardCharsets.ISO_8859_1)).isEmpty());
        check("Übernommen: Objektrechte und Directory, nichts Weitreichendes", db.executed.contains("GRANT READ ON DIRECTORY \"CTX_DEMO_DATEIEN\" TO BOJE")
                && db.executed.contains("GRANT CREATE CLUSTER TO BOJE") && !db.executed.toString().contains(" ANY ") && !db.executed.toString().contains("DB_CONNECT"));
        ui(w::dispose);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static List<String> labels(JPopupMenu m) {
        List<String> l = new ArrayList<String>();
        for (Component x : m.getComponents()) {
            if (x instanceof JMenuItem) {
                l.add(((JMenuItem) x).getText());
            }
        }
        return l;
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw35.properties"));
        final ConnectionProfile demo = profile("DB02", "DB02", ConnectionRole.DEFAULT);
        final ConnectionProfile sys = profile("System", "SYS", ConnectionRole.SYSDBA);
        store.save(demo);
        store.save(sys);
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw35-set.properties")), store, vault, mgr);
            check("Befehl „Neuer Benutzer …“ im Menü Verbindung, ohne Tastenkonflikt", w[0].getBefehle().finde("conn.newuser") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
            ConnectionsView v = w[0].getConnectionsView();
            check("Kontextmenü: am DBA-Profil ja, an DB02 nein", labels(v.popupFor(v.nodeAt(sys.getId()))).contains(ConnectionsView.NEW_USER)
                    && !labels(v.popupFor(v.nodeAt(demo.getId()))).contains(ConnectionsView.NEW_USER));
        });
        UserWizard.Host host = w[0].getUserHost();
        ConnectionProfile neu = profile("Boje", "BOJE", ConnectionRole.DEFAULT);
        neu.setSavePassword(true);
        host.saveConnection(neu, "Erfunden_7".toCharArray());
        check("Verbindung dauerhaft: im Verzeichnis der Verbindungen, Passwort nur im Tresor", store.find(neu.getId()) != null
                && "Erfunden_7".equals(new String(vault.load(neu.getId()))) && !read(new File(home, "mw35.properties")).contains("Erfunden_7")
                && host.isNameTaken("boje"));
        host.removeConnection(neu);
        check("Und wieder weg", store.find(neu.getId()) == null && vault.load(neu.getId()) == null);
        ui(() -> w[0].shutdown());
    }
}
