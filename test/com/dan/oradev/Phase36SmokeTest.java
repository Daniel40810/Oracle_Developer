package com.dan.oradev;

import com.dan.fcheckbox.FCheckBox;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.user.PasswordView;
import com.dan.oradev.user.RemoveView;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserWizard;
import com.dan.oradev.user.WorkPanel;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 36, ohne Datenbank: Directory für BFILE im Wizard, „Passwort ändern“ (Datenbank, Tresor und PDF
 * zusammen), „Benutzer entfernen“ mit Vorschau und Bestätigung, der Cockpit-Abschnitt „Benutzer“ und der Hinweis beim
 * Verbinden, wenn ein Passwort bald abläuft. Datenbank und Programm sind Stellvertreter ({@link FakeUserDb},
 * {@link FakeDb}), alle Dateien entstehen in einem temporären Ordner, die Passwörter sind erfunden. Gegen die echte
 * Datenbank prüft {@link Phase36Check}.
 */
public final class Phase36SmokeTest {

    private static int passed;
    private static int failed;

    private Phase36SmokeTest() { }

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

    private interface Condition {
        boolean met() throws Exception;
    }

    private static boolean waitFor(final Condition c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.met());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test36").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testDirectory(home);
            testPassword(home);
            testPasswordTrouble(home);
            testRemove(home);
            testRemoveTrouble(home);
            testCockpit();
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

    // ------------------------------------------------------------------ Programm drumherum

    private static ConnectionProfile profile(String name, String user, ConnectionRole role, boolean save) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setUser(user);
        p.setService("PDBORCL");
        p.setRole(role);
        p.setSavePassword(save);
        return p;
    }

    /** Ein Programm, das Verbindungen und Passwörter nur im Speicher hält und aufschreibt, was geschieht. */
    private static final class Host implements UserWizard.Host {
        final FakeUserDb db;
        final File dir;
        final File files;
        final List<ConnectionProfile> profiles = new ArrayList<ConnectionProfile>();
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        final List<String> open = new ArrayList<String>();
        final StringBuilder log = new StringBuilder();
        String filesBase;
        boolean vaultFails;

        Host(FakeUserDb db, File home, String name) throws Exception {
            this.db = db;
            File base = new File(home, name);
            this.dir = new File(base, "zugangsdaten");
            this.files = new File(base, "daten");
            dir.mkdirs();
            this.filesBase = files.getPath();
            add(profile("Aldi", "ALDI", ConnectionRole.DEFAULT, true), "Alt_Passwort1");
            add(profile("Aldi Test", "aldi", ConnectionRole.DEFAULT, true), "Alt_Passwort1");
            add(profile("Aldi fragt", "ALDI", ConnectionRole.DEFAULT, false), null);
            ConnectionProfile other = profile("Aldi anderswo", "ALDI", ConnectionRole.DEFAULT, true);
            other.setHost("nas");
            add(other, "Anderes_Passwort1");
            add(profile("DB02", "DB02", ConnectionRole.DEFAULT, true), "x");
            add(profile("System", "SYS", ConnectionRole.SYSDBA, true), "dba");
            db.users.put("ALDI", "Alt_Passwort1");
        }

        void add(ConnectionProfile p, String pw) throws Exception {
            profiles.add(p);
            if (pw != null) {
                vault.store(p.getId(), pw.toCharArray());
            }
        }

        ConnectionProfile find(String name) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equals(name)) {
                    return p;
                }
            }
            return null;
        }

        String stored(String name) throws Exception {
            ConnectionProfile p = find(name);
            char[] c = p == null ? null : vault.load(p.getId());
            return c == null ? null : new String(c);
        }

        @Override
        public List<ConnectionProfile> profiles() { return new ArrayList<ConnectionProfile>(profiles); }

        @Override
        public char[] password(Window owner, ConnectionProfile p) {
            try {
                return vault.load(p.getId());
            } catch (Exception ex) {
                return null;
            }
        }

        @Override
        public boolean isNameTaken(String name) { return find(name) != null; }

        @Override
        public String setting(String key, String def) {
            return UserWizard.FOLDER.equals(key) ? dir.getPath() : UserWizard.FILES.equals(key) ? filesBase : def;
        }

        @Override
        public void putSetting(String key, String value) {
            if (UserWizard.FILES.equals(key)) {
                filesBase = value;
            }
        }

        @Override
        public File chooseFolder(Component parent, File current) { return null; }

        @Override
        public void openFile(File file) { }

        @Override
        public void status(String text) { log.append("status ").append(text).append('\n'); }

        @Override
        public void created(UserCreator run, boolean claudeInfo) { }

        @Override
        public void testLogin(ConnectionProfile p, char[] pw) throws Exception { new ConnectionManager(db).test(p, pw); }

        @Override
        public void saveConnection(ConnectionProfile p, char[] pw) throws Exception { add(p, new String(pw)); }

        @Override
        public void removeConnection(ConnectionProfile p) throws Exception {
            profiles.remove(find(p.getName()));
            vault.remove(p.getId());
        }

        @Override
        public void updatePassword(ConnectionProfile p, char[] pw) throws Exception {
            if (vaultFails) {
                throw new java.io.IOException("Der Tresor antwortet nicht");
            }
            vault.store(p.getId(), pw);
        }

        @Override
        public boolean isConnected(ConnectionProfile p) { return open.contains(p.getName()); }

        @Override
        public void disconnect(ConnectionProfile p) {
            open.remove(p.getName());
            log.append("getrennt ").append(p.getName()).append('\n');
        }

        @Override
        public Color accent() { return new Color(0x00857A); }
    }

    private static void idle(final WorkPanel w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 1500 && calm < 4; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    /** Wie ein Mausklick: FCheckBox führt einen eigenen Zustand, doClick() ändert ihn nicht. */
    private static void click(FCheckBox box) {
        box.setSelected(!box.isSelected());
        for (java.awt.event.ActionListener l : box.getActionListeners()) {
            l.actionPerformed(new java.awt.event.ActionEvent(box, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
        }
    }

    private static String tasks(StepRun run) {
        StringBuilder sb = new StringBuilder();
        for (StepRun.Task t : run.getTasks()) {
            sb.append(t.getState()).append(' ').append(t.getLabel()).append(" | ").append(t.getDetail()).append('\n');
        }
        return sb.toString();
    }

    private static List<String> names(File dir) {
        String[] l = dir.list();
        List<String> out = new ArrayList<String>(Arrays.asList(l == null ? new String[0] : l));
        java.util.Collections.sort(out);
        return out;
    }

    /** Der entpackte Text aller Seiteninhalte. */
    private static String content(File pdf) throws Exception {
        byte[] b = Files.readAllBytes(pdf.toPath());
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("/Length (\\d+) >>\\nstream\\n").matcher(new String(b, StandardCharsets.ISO_8859_1));
        while (m.find()) {
            Inflater inf = new Inflater();
            inf.setInput(b, m.end(), Integer.parseInt(m.group(1)));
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

    /**
     * Der gedruckte Text hintereinander weg, wie man ihn liest: Im PDF steht vor Klammern und Backslashes noch einer, und
     * ein langer Windows-Pfad bricht auf zwei Zeilen um.
     */
    private static String printed(File pdf) throws Exception {
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("\\(((?:[^\\\\()]|\\\\.)*)\\) Tj").matcher(content(pdf));
        while (m.find()) {
            out.append(m.group(1).replaceAll("\\\\(.)", "$1"));
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ Directory im Wizard

    private static void next(UserWizard w) throws Exception {
        ui(w::next);
        idle(w);
    }

    private static UserWizard wizard(final FakeUserDb db, final Host host, final String user, final String dbHost) throws Exception {
        final UserWizard[] w = new UserWizard[1];
        if (dbHost != null) {
            host.find("System").setHost(dbHost);
        }
        ui(() -> {
            w[0] = new UserWizard(new ConnectionManager(db), host, null);
            w[0].getNameField().setText(user);
        });
        next(w[0]);
        next(w[0]);
        return w[0];
    }

    private static void testDirectory(File home) throws Exception {
        System.out.println("Wizard: Ordner für Dateien (Directory für BFILE)");
        FakeUserDb db = new FakeUserDb();
        Host host = new Host(db, home, "dir1");
        final UserWizard w = wizard(db, host, "hafen", null);
        final File folder = new File(host.files, "HAFEN");
        ui(() -> check("Ohne Häkchen bleibt es weg, mit Häkchen sind Name und Ordner vorgeschlagen", !w.getDirectoryBox().isSelected()
                && w.getDirectoryField().getText().equals("HAFEN_DATEIEN") && w.getDirectoryPathField().getText().endsWith("HAFEN")));
        ui(() -> {
            click(w.getDirectoryBox());
            w.getDirectoryField().setText("CTX_DEMO_DATEIEN");
            w.getDirectoryPathField().setText(folder.getPath());
        });
        next(w);
        check("Ein vorhandenes Directory wird nicht überschrieben: " + w.getMessage(), w.getStep() == 2 && w.getMessage().contains("gibt es schon"));
        boolean bad = true;
        for (final String p : new String[] {"", "OracleDaten", "C:\\", "C:", "/", "C:\\a'b", folder.getPath() + "/../x"}) {
            ui(() -> {
                w.getDirectoryField().setText("HAFEN_DATEIEN");
                w.getDirectoryPathField().setText(p);
            });
            next(w);
            bad &= w.getStep() == 2 && w.getMessage().contains("Pfad");
        }
        check("Unvollständige Pfade, Laufwerke und Hochkommas gehen nicht durch", bad);
        boolean good = true;
        for (final String p : new String[] {"C:\\OracleDaten\\HAFEN", "D:\\Daten", "\\\\nas\\daten\\hafen", folder.getPath() + "/"}) {
            ui(() -> w.getDirectoryPathField().setText(p));
            next(w);
            good &= w.getStep() == 3;
            ui(w::back);
        }
        check("Windows-Pfad, Netzwerkpfad und Schrägstrich am Ende gehen", good);
        ui(() -> click(w.getDirectoryWriteBox()));
        next(w);
        next(w);
        idle(w);
        next(w);
        check("Die Zusammenfassung zeigt beide Anweisungen", w.getStep() == 5 && w.getPreview().contains("CREATE DIRECTORY HAFEN_DATEIEN AS '" + folder.getPath() + "';")
                && w.getPreview().contains("GRANT READ, WRITE ON DIRECTORY HAFEN_DATEIEN TO HAFEN;"));
        next(w);
        String t = tasks(w.getCreator());
        check("Angelegt: Ordner, Directory, Rechte, Oracle liest den Ordner", w.isFinished() && folder.isDirectory()
                && t.contains("DONE Ordner " + folder.getPath() + " | angelegt") && t.contains("DONE Directory HAFEN_DATEIEN")
                && t.contains("DONE Oracle liest den Ordner | ja") && db.directories.contains("HAFEN_DATEIEN"));
        check("Die Probedatei ist wieder weg", names(folder).isEmpty());
        String page = printed(w.getCreator().getPdf());
        check("Das PDF nennt Directory und Ordner", page.contains("HAFEN_DATEIEN (lesen und schreiben)") && page.contains(folder.getPath()));
        ui(w::dispose);

        db = new FakeUserDb();
        db.readsFolder = false;
        host = new Host(db, home, "dir2");
        final UserWizard x = wizard(db, host, "boje", null);
        final File f2 = new File(host.files, "BOJE");
        ui(() -> {
            click(x.getDirectoryBox());
            x.getDirectoryPathField().setText(f2.getPath());
        });
        next(x);
        next(x);
        next(x);
        idle(x);
        next(x);
        next(x);
        check("Sieht Oracle die Dateien nicht, hält der Lauf an und sagt, woran es liegt", !x.isFinished() && x.getCreator().failed() != null
                && x.getCreator().failed().getDetail().contains("Leserechte") && names(f2).isEmpty());
        ui(() -> x.getUndoButton().doClick());
        idle(x);
        check("Wieder entfernen nimmt Directory und den leeren Ordner mit: " + x.getMessage(), !db.directories.contains("BOJE_DATEIEN") && !f2.exists()
                && !db.users.containsKey("BOJE") && x.getMessage().contains("Directory BOJE_DATEIEN"));
        ui(x::dispose);

        db = new FakeUserDb();
        host = new Host(db, home, "dir3");
        final UserWizard y = wizard(db, host, "tonne", "dbserver");
        final File f3 = new File(host.files, "TONNE");
        ui(() -> {
            click(y.getDirectoryBox());
            y.getDirectoryPathField().setText(f3.getPath());
        });
        check("Steht die Datenbank auf einem anderen Rechner, sagt es der Hinweis", y.getDirectoryHint().contains("dbserver"));
        next(y);
        next(y);
        next(y);
        idle(y);
        next(y);
        next(y);
        check("Dann legt der Wizard hier keinen Ordner an und prüft ihn nicht", y.isFinished() && !f3.exists() && db.directories.contains("TONNE_DATEIEN")
                && !tasks(y.getCreator()).contains("Oracle liest"));
        ui(y::dispose);
    }

    // ------------------------------------------------------------------ Passwort ändern

    private static PasswordView view(final FakeUserDb db, final Host host, final String connection, final boolean locked) throws Exception {
        final PasswordView[] v = new PasswordView[1];
        ui(() -> v[0] = new PasswordView(new ConnectionManager(db), host, host.find(connection), locked));
        idle(v[0]);
        return v[0];
    }

    private static void go(PasswordView v) throws Exception {
        ui(v::next);
        idle(v);
        idle(v);
    }

    private static void testPassword(File home) throws Exception {
        System.out.println("Passwort ändern");
        final FakeUserDb db = new FakeUserDb();
        Host host = new Host(db, home, "pw1");
        for (String n : new String[] {"Zugang ALDI 2026-12-20 1100.pdf", "Zugang ALDI 2026-12-20 1100 (2).pdf", "Zugang ALDI_2 2026-12-20 1100.pdf", "Notiz ALDI.pdf"}) {
            Files.write(new File(host.dir, n).toPath(), new byte[] {1});
        }
        final PasswordView v = view(db, host, "Aldi", false);
        ui(() -> check("Beginnt mit „selbst“ und einem fertigen Vorschlag; der DBA steht auch zur Wahl", v.getActorBox().getItemCount() == 2
                && String.valueOf(v.getActorBox().getSelectedItem()).startsWith("ALDI selbst") && v.getPasswordField().getText().length() == 20
                && !v.getUnlockBox().isEnabled()));
        ui(() -> v.getPasswordField().setText("kurz"));
        go(v);
        check("Zu kurz: nichts geändert, keine Verbindung geöffnet", v.getChange() == null && v.getMessage().contains("mindestens") && db.open == 0);
        final String pw = "Neu_Passwort2";
        ui(() -> v.getPasswordField().setText(pw));
        go(v);
        String t = tasks(v.getChange());
        check("Geändert: " + v.getOutcome(), v.isFinished() && v.getChange().isChanged() && pw.equals(db.users.get("ALDI")));
        check("Der Benutzer ändert es selbst, mit REPLACE und dem alten Passwort", db.executed.equals(Arrays.asList(
                "ALTER USER ALDI IDENTIFIED BY \"" + pw + "\" REPLACE \"Alt_Passwort1\"")));
        check("Probeanmeldung mit dem neuen Passwort", t.contains("DONE Probeanmeldung als ALDI | angemeldet"));
        check("Tresor: alle Verbindungen mit diesem Benutzer auf dieser Datenbank, sonst keine", pw.equals(host.stored("Aldi")) && pw.equals(host.stored("Aldi Test"))
                && host.stored("Aldi fragt") == null && "Anderes_Passwort1".equals(host.stored("Aldi anderswo")) && "x".equals(host.stored("DB02")));
        File pdf = v.getChange().getPdf();
        String page = content(pdf);
        check("Neues PDF mit Passwort, Ablauf, Rechten und Verbindungen: " + pdf.getName(), page.contains("(" + pw + ")") && page.contains("bis 25.06.2027")
                && page.contains("DB_CONNECT") && page.contains("Passwort ge") && page.contains("jdbc:oracle:thin:@//localhost:1521/PDBORCL"));
        List<String> files = names(host.dir);
        check("Ältere Blätter von ALDI tragen „(alt)“, die von ALDI_2 und fremde Dateien nicht: " + files, files.contains("Zugang ALDI 2026-12-20 1100 (alt).pdf")
                && files.contains("Zugang ALDI 2026-12-20 1100 (2) (alt).pdf") && files.contains("Zugang ALDI_2 2026-12-20 1100.pdf") && files.contains("Notiz ALDI.pdf")
                && files.contains(pdf.getName()) && files.size() == 5);
        check("Weder Liste noch Statuszeile zeigen ein Passwort", !t.contains(pw) && !t.contains("Alt_Passwort1") && !host.log.toString().contains(pw)
                && host.log.toString().contains("Passwort von ALDI geändert"));
        ui(v::dispose);
        Thread.sleep(200);
        check("Danach ist die eigene Sitzung zu, das Feld leer", db.open == 0 && v.getPasswordField().getText().isEmpty());

        final PasswordView w = view(db, host, "Aldi", false);
        ui(() -> {
            w.getActorBox().setSelectedIndex(1);
            click(w.getPdfBox());
        });
        final String pw2 = "Drittes_Passwort3";
        ui(() -> w.getPasswordField().setText(pw2));
        go(w);
        check("Der DBA braucht das alte Passwort nicht; ohne PDF nennt die letzte Zeile das neue", w.isFinished() && w.getChange().getPdf() == null
                && db.executed.get(1).equals("ALTER USER ALDI IDENTIFIED BY \"" + pw2 + "\"") && w.getOutcome().contains(pw2));
        check("Auch ohne neues PDF ist das bisherige jetzt „(alt)“", names(host.dir).contains(pdf.getName().replace(".pdf", " (alt).pdf")));
        ui(w::dispose);
        ConnectionProfile sys = host.find("System");
        check("Für SYS und SYSTEM ist der Dialog nicht da", !PasswordView.isFor(sys) && !PasswordView.isFor(profile("s", "system", ConnectionRole.DEFAULT, false))
                && PasswordView.isFor(host.find("DB02")) && !PasswordView.isFor(null));
    }

    private static void testPasswordTrouble(File home) throws Exception {
        System.out.println("Passwort ändern, wenn etwas schiefgeht");
        final FakeUserDb db = new FakeUserDb();
        Host host = new Host(db, home, "pw2");
        db.expired.add("ALDI");
        final PasswordView v = view(db, host, "Aldi", false);
        go(v);
        check("Abgelaufen: " + v.getMessage(), v.getChange() == null && v.getMessage().contains("abgelaufen") && v.getMessage().contains("DBA"));
        ui(() -> v.getActorBox().setSelectedIndex(1));
        go(v);
        check("Mit dem DBA geht es", v.isFinished() && !db.expired.contains("ALDI"));
        ui(v::dispose);

        db.locked.add("ALDI");
        final PasswordView l = view(db, host, "Aldi", true);
        ui(() -> check("Gesperrt (aus dem Cockpit bekannt): DBA und „entsperren“ sind vorbelegt", l.getActorBox().getSelectedIndex() == 1 && l.getUnlockBox().isSelected()));
        go(l);
        check("Entsperrt und angemeldet", l.isFinished() && db.executed.get(db.executed.size() - 1).endsWith(" ACCOUNT UNLOCK") && !db.locked.contains("ALDI"));
        ui(l::dispose);
        db.locked.add("ALDI");
        final PasswordView n = view(db, host, "Aldi", true);
        ui(() -> click(n.getUnlockBox()));
        go(n);
        check("Ohne Häkchen bleibt es gesperrt; die Probeanmeldung entfällt mit Grund", n.isFinished() && db.locked.contains("ALDI")
                && tasks(n.getChange()).contains("entfällt: Das Konto ist gesperrt"));
        ui(n::dispose);
        db.locked.clear();

        db.failAt = "ALTER USER";
        db.failTimes = 1;
        String before = db.users.get("ALDI");
        final PasswordView r = view(db, host, "Aldi", false);
        go(r);
        ui(() -> check("Lehnt Oracle ab, gilt das alte weiter und es geht zurück zur Eingabe: " + r.getOutcome(), !r.getChange().isChanged()
                && r.getOutcome().contains("noch das alte") && r.getBackButton().isVisible() && !r.getSkipButton().isVisible()));
        check("Der Tresor ist unberührt", before.equals(host.stored("Aldi")) && before.equals(db.users.get("ALDI")));
        ui(r::back);
        go(r);
        check("Zweiter Versuch: geändert", r.isFinished() && !before.equals(db.users.get("ALDI")));
        ui(r::dispose);

        host.vaultFails = true;
        final PasswordView t = view(db, host, "Aldi", false);
        go(t);
        ui(() -> check("Scheitert der Tresor, sagt der Dialog, dass schon das neue gilt; zurück geht es nicht mehr", t.getChange().isChanged()
                && t.getOutcome().contains("schon das neue") && !t.getBackButton().isVisible() && t.getSkipButton().isVisible()));
        ui(() -> t.getSkipButton().doClick());
        idle(t);
        ui(() -> t.getSkipButton().doClick());
        idle(t);
        check("Auslassen führt weiter bis zum PDF", t.isFinished() && t.getChange().getPdf() != null);
        ui(t::dispose);

        host.vaultFails = false;
        db.users.remove("DB02");
        final PasswordView m = view(db, host, "DB02", false);
        ui(() -> m.getActorBox().setSelectedIndex(1));
        go(m);
        check("Gibt es den Benutzer nicht mehr: " + m.getChange().failed().getDetail(), m.getChange().failed().getDetail().contains("gibt es in dieser Datenbank nicht"));
        ui(m::dispose);
    }

    // ------------------------------------------------------------------ Benutzer entfernen

    private static RemoveView remove(final FakeUserDb db, final Host host, final String user) throws Exception {
        final RemoveView[] v = new RemoveView[1];
        ui(() -> v[0] = new RemoveView(new ConnectionManager(db), host, null, user));
        return v[0];
    }

    private static void go(RemoveView v) throws Exception {
        ui(v::next);
        idle(v);
        idle(v);
    }

    private static void testRemove(File home) throws Exception {
        System.out.println("Benutzer entfernen");
        final FakeUserDb db = new FakeUserDb();
        Host host = new Host(db, home, "weg1");
        db.objects = 42;
        db.tablespaces.add("ALDI_DATA");
        db.directories.add("ALDI_DATEIEN");
        db.dependents.add(new String[] {"ALDI", "ORD_DEMO", "12"});
        for (String n : new String[] {"Zugang ALDI 2026-12-20 1100 (alt).pdf", "Zugang ALDI 2026-12-27 2250.pdf", "Zugang ALDI_2 2026-12-20 1100.pdf"}) {
            Files.write(new File(host.dir, n).toPath(), new byte[] {1});
        }
        final RemoveView v = remove(db, host, null);
        go(v);
        check("Ohne Namen nichts: " + v.getMessage(), !v.isPreviewShown() && db.open == 0);
        for (final String[] no : new String[][] {{"system", "gehört zu Oracle"}, {"GIBTSNICHT", "gibt es in dieser Datenbank nicht"}}) {
            ui(() -> v.getNameField().setText(no[0]));
            go(v);
            check(no[0] + ": " + v.getMessage(), !v.isPreviewShown() && v.getMessage().contains(no[1]));
        }
        ui(() -> v.getNameField().setText("aldi"));
        go(v);
        String text = v.getPreviewText();
        check("Vorschau: Objekte, Größe, Abhängige, Anmeldung – und noch nichts ausgeführt", v.isPreviewShown() && db.executed.isEmpty()
                && text.contains("42 Objekte, 1.240,5 MB: 41 TABLE, 1 PACKAGE") && text.contains("ORD_DEMO (12 Objekte)") && text.contains("Niemand.")
                && text.contains("zuletzt angemeldet am 27.12.2026"));
        ui(() -> {
            check("Mit aufräumen: Tablespace und Directory mit seinem Namen, Verbindungen und PDFs angekreuzt", v.getExtraBox("ALDI_DATA").isSelected()
                    && v.getExtraBox("ALDI_DATEIEN").isSelected() && v.getConnectionBox().isSelected() && v.getConnectionBox().getText().contains("„Aldi fragt“")
                    && !v.getConnectionBox().getText().contains("anderswo") && v.getSheetBox().getText().equals("2 PDFs mit Zugangsdaten"));
            check("„Endgültig entfernen“ ist gesperrt, bis der Name dasteht", v.getNextButton().getText().equals("Endgültig entfernen") && !v.getNextButton().isEnabled());
            v.getConfirmField().setText("ALD");
            check("Ein halber Name genügt nicht", !v.getNextButton().isEnabled());
        });
        go(v);
        check("Auch auf Umwegen nicht: " + v.getMessage(), v.getRemoval() == null && db.executed.isEmpty() && v.getMessage().contains("eintippen"));
        ui(() -> {
            v.getConfirmField().setText("aldi");
            check("Mit dem ganzen Namen ist er frei", v.getNextButton().isEnabled());
        });
        go(v);
        check("Entfernt: Benutzer, Tablespace, Directory, in dieser Reihenfolge", v.isFinished() && db.executed.equals(Arrays.asList("DROP USER ALDI CASCADE",
                "DROP TABLESPACE ALDI_DATA INCLUDING CONTENTS AND DATAFILES", "DROP DIRECTORY ALDI_DATEIEN")));
        List<String> left = new ArrayList<String>();
        for (ConnectionProfile p : host.profiles) {
            left.add(p.getName());
        }
        check("Seine drei Verbindungen auf dieser Datenbank sind weg, andere nicht: " + left, left.equals(Arrays.asList("Aldi anderswo", "DB02", "System")));
        check("Seine PDFs sind weg, das von ALDI_2 nicht: " + names(host.dir), names(host.dir).equals(Arrays.asList("Zugang ALDI_2 2026-12-20 1100.pdf")));
        ui(v::dispose);
    }

    private static void testRemoveTrouble(File home) throws Exception {
        System.out.println("Benutzer entfernen, wenn etwas dazwischenkommt");
        final FakeUserDb db = new FakeUserDb();
        final Host host = new Host(db, home, "weg2");
        db.sessions.add(new String[] {"44,811", "ALDI", "sqlplus.exe"});
        db.tablespaces.add("ALDI_DATA");
        host.open.add("Aldi");
        final RemoveView v = remove(db, host, "ALDI");
        go(v);
        String text = v.getPreviewText();
        check("Angemeldete Sitzungen und die eigene offene Verbindung stehen in der Vorschau", text.contains("sqlplus.exe, dan auf NIENDORF-PC")
                && text.contains("„Aldi“ ist hier offen") && !v.getKillBox().isSelected());
        ui(() -> {
            v.getExtraBox("ALDI_DATA").setSelected(false);
            v.getConnectionBox().setSelected(false);
            v.getConfirmField().setText("ALDI");
        });
        // ohne „beenden“ wartet der Lauf nur kurz und hält dann an
        java.lang.reflect.Field wait = Class.forName("com.dan.oradev.user.UserRemoval").getDeclaredField("waitMs");
        wait.setAccessible(true);
        wait.setInt(null, 5);
        go(v);
        check("Ohne Häkchen beendet er fremde Sitzungen nicht, sondern hält an: " + v.getOutcome(), !v.isFinished() && !v.getRemoval().isRemoved()
                && v.getRemoval().failed().getDetail().contains("sqlplus.exe") && db.users.containsKey("ALDI") && db.executed.isEmpty());
        check("Die eigene Verbindung hat er vorher getrennt", host.log.toString().contains("getrennt Aldi") && host.open.isEmpty());
        ui(v::back);
        ui(() -> {
            check("Zurück zur Vorschau, der Benutzer ist noch da", v.isPreviewShown());
            v.getKillBox().setSelected(true);
        });
        go(v);
        check("Mit Häkchen: Sitzung beendet, Benutzer weg", v.isFinished() && db.executed.get(0).equals("ALTER SYSTEM KILL SESSION '44,811' IMMEDIATE")
                && !db.users.containsKey("ALDI"));
        check("Was nicht angekreuzt war, bleibt: Tablespace und Verbindungen", db.tablespaces.contains("ALDI_DATA") && host.find("Aldi") != null
                && host.find("Aldi Test") != null);
        ui(v::dispose);

        final FakeUserDb db2 = new FakeUserDb();
        Host host2 = new Host(db2, home, "weg3");
        db2.tablespaces.add("ALDI_DATA");
        db2.failAt = "DROP TABLESPACE";
        final RemoveView w = remove(db2, host2, "ALDI");
        go(w);
        ui(() -> w.getConfirmField().setText("ALDI"));
        go(w);
        ui(() -> check("Scheitert das Aufräumen, ist der Benutzer weg und der Rest wählbar: " + w.getOutcome(), w.getRemoval().isRemoved() && !w.isFinished()
                && w.getOutcome().contains("Aufräumen") && !w.getBackButton().isVisible() && w.getSkipButton().isVisible()));
        ui(() -> w.getSkipButton().doClick());
        idle(w);
        check("Auslassen führt zu Ende", w.isFinished() && host2.find("Aldi") == null && db2.tablespaces.contains("ALDI_DATA"));
        ui(w::dispose);

        final FakeUserDb db3 = new FakeUserDb();
        db3.dbaViews = false;
        final RemoveView x = remove(db3, new Host(db3, home, "weg4"), "ALDI");
        go(x);
        check("Ohne DBA-Rechte: " + x.getMessage(), !x.isPreviewShown() && x.getMessage().contains("DBA-Sichten"));
        ui(x::dispose);
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class CockpitHost implements CockpitView.Host {
        SqlRunner runner;
        final List<String> calls = new ArrayList<String>();
        String status = "";

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public void toWorksheet(String title, String sql) { }

        @Override
        public void status(String text) { status = text; }

        @Override
        public void newUser() { calls.add("neu"); }

        @Override
        public void changePassword(String user, boolean locked) { calls.add("passwort " + user + (locked ? " gesperrt" : "")); }

        @Override
        public void removeUser(String user) { calls.add("weg " + user); }
    }

    /** Zeichnet ein Bauteil in ein Bild; liefert den Fehler oder {@code null}. */
    private static RuntimeException painted(javax.swing.JComponent c) {
        java.awt.Graphics2D g = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            c.paint(g);
            return null;
        } catch (RuntimeException ex) {
            return ex;
        } finally {
            g.dispose();
        }
    }

    private static void testCockpit() throws Exception {
        System.out.println("Cockpit-Abschnitt „Benutzer“");
        check("Stand eines Passworts aus Status und Tagen", CockpitSection.access("OPEN", null) == CockpitSection.Access.FOREVER
                && CockpitSection.access("OPEN", "31") == CockpitSection.Access.FINE && CockpitSection.access("OPEN", "30") == CockpitSection.Access.SOON
                && CockpitSection.access("OPEN", "0") == CockpitSection.Access.SOON && CockpitSection.access("OPEN", "-1") == CockpitSection.Access.EXPIRED
                && CockpitSection.access("EXPIRED(GRACE)", "5") == CockpitSection.Access.EXPIRED
                && CockpitSection.access("EXPIRED & LOCKED", "-300") == CockpitSection.Access.LOCKED && CockpitSection.access("LOCKED(TIMED)", null) == CockpitSection.Access.LOCKED);
        final FakeDb db = new FakeDb();
        db.extraUsers = 9;
        final CockpitHost host = new CockpitHost();
        host.runner = new SqlRunner(new ConnectionManager((url, props) -> db.connection()).openPrivate(profile("System", "SYSTEM", ConnectionRole.DEFAULT, false),
                "x".toCharArray()));
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            v[0].select(CockpitSection.Kind.USERS);
            v[0].refresh();
        });
        check("Alle Benutzer mit Status, Ablauf, Rollen, Quota", waitFor(() -> !v[0].isLoading(), 6000) && v[0].getRows(CockpitSection.Kind.USERS).size() == 15
                && !v[0].isOwnView(CockpitSection.Kind.USERS));
        ui(() -> {
            check("Die Zeile darüber nennt den nächsten Ablauf: " + v[0].getPills().getInfo(), v[0].getPills().getInfo().startsWith(
                    "15 Benutzer · als Nächstes läuft ALDI in 12 Tagen ab"));
            CockpitPictures.Users p = (CockpitPictures.Users) v[0].getPicture(CockpitSection.Kind.USERS);
            check("Bild: " + p.describe(), p.describe().equals("Leuchtfeuer: 12 von 15 Benutzern, 1 bald fällig, 2 abgelaufen oder gesperrt"));
            check("Wer Aufmerksamkeit braucht, ist immer dabei; sonst die größten, in der Reihenfolge des Grids: " + p.getNames(),
                    p.getNames().subList(0, 3).equals(Arrays.asList("ALT_PROJEKT", "ORD_DEMO", "ALDI")) && p.getNames().contains("DEMO") && !p.getNames().contains("ORADEV_MON"));
            v[0].runAction();
            check("Ohne gewählte Zeile geschieht nichts: " + host.status, host.calls.isEmpty() && host.status.contains("Benutzer"));
            v[0].getGrid().selectRow(2);
            check("Eine Zeile im Grid hebt ihr Leuchtfeuer hervor", p.getCoast().getSelectedIndex() == 2);
            v[0].runAction();
            v[0].runRemoveUser();
            v[0].getGrid().selectRow(0);
            v[0].runAction();
            v[0].getNewUserButton().doClick();
            check("Knöpfe öffnen die Dialoge für die gewählte Zeile, das gesperrte Konto als solches: " + host.calls, host.calls.equals(Arrays.asList(
                    "passwort ALDI", "weg ALDI", "passwort ALT_PROJEKT gesperrt", "neu")));
            check("Die Knöpfe stehen nur hier", v[0].getRemoveUserButton().isVisible());
            v[0].select(CockpitSection.Kind.SESSIONS);
            check("und nicht bei den Sitzungen", !v[0].getRemoveUserButton().isVisible() && !v[0].getNewUserButton().isVisible());
        });
        final int reads = db.userReads;
        ui(() -> v[0].simulateAutoRefreshForTest());
        waitFor(() -> !v[0].isLoading(), 6000);
        boolean auto = db.userReads == reads;
        ui(() -> v[0].refresh());
        waitFor(() -> !v[0].isLoading(), 6000);
        check("„Auto“ liest die Benutzer höchstens einmal je Minute, „Aktualisieren“ immer", auto && db.userReads == reads + 1);
        final com.dan.fbeaconcoast.FBeaconCoast coast = ((CockpitPictures.Users) v[0].getPicture(CockpitSection.Kind.USERS)).getCoast();
        ui(() -> {
            coast.setSize(900, 240);
            coast.renderNow();
        });
        db.dba = false;
        ui(() -> {
            v[0].select(CockpitSection.Kind.USERS);
            v[0].refresh();
        });
        waitFor(() -> !v[0].isLoading(), 6000);
        // zwischen dem neuen Stand und dem nächsten Takt der Bucht zeichnet Swing schon einmal
        ui(() -> check("Werden es weniger Leuchtfeuer, zeichnet das Bild sofort ohne Fehler: " + painted(coast), painted(coast) == null));
        ui(() -> check("Ohne DBA-Sichten: der eigene Benutzer, ändern ja, entfernen nein: " + v[0].getPills().getInfo(), v[0].isOwnView(CockpitSection.Kind.USERS)
                && v[0].getRows(CockpitSection.Kind.USERS).size() == 1 && !v[0].getRemoveUserButton().isVisible() && v[0].getActionButton().isVisible()));
        host.runner.shutdown();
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
        final ProfileStore store = new ProfileStore(new File(home, "mw36.properties"));
        final ConnectionProfile demo = profile("Demo", "DEMO", ConnectionRole.DEFAULT, true);
        final ConnectionProfile sys = profile("System", "SYS", ConnectionRole.SYSDBA, false);
        store.save(demo);
        store.save(sys);
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        vault.store(demo.getId(), "Alt_1234".toCharArray());
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw36-set.properties")), store, vault, mgr);
            check("Befehle „Passwort ändern …“ und „Benutzer entfernen …“ im Menü Verbindung, ohne Tastenkonflikt", w[0].getBefehle().finde("conn.password") != null
                    && w[0].getBefehle().finde("conn.removeuser") != null && w[0].getBefehle().tastenFehler().isEmpty());
            ConnectionsView v = w[0].getConnectionsView();
            List<String> own = labels(v.popupFor(v.nodeAt(demo.getId())));
            check("Kontextmenü: am eigenen Benutzer „Passwort ändern …“, am DBA nicht; entfernen steht dort bewusst nicht neben „Löschen“",
                    own.contains(ConnectionsView.CHANGE_PASSWORD) && !own.contains("Benutzer entfernen …")
                    && !labels(v.popupFor(v.nodeAt(sys.getId()))).contains(ConnectionsView.CHANGE_PASSWORD));
        });
        UserWizard.Host host = w[0].getUserHost();
        host.updatePassword(demo, "Neu_1234".toCharArray());
        check("Neues Passwort im Tresor, das Profil bleibt", "Neu_1234".equals(new String(vault.load(demo.getId()))) && store.find(demo.getId()) != null);
        db.expiryDays = "9";
        ui(() -> w[0].connect(demo));
        check("Beim Verbinden: „" + "Das Passwort von DEMO läuft in 9 Tagen ab“ in der Statuszeile", waitFor(() -> mgr.isConnected(demo.getId())
                && w[0].getStatusBar().getMessage().startsWith("Das Passwort von DEMO läuft in 9 Tagen ab"), 6000));
        check("Das Programm weiß, dass die Verbindung offen ist, und trennt sie auf Wunsch", host.isConnected(demo));
        host.disconnect(demo);
        check("getrennt", !host.isConnected(demo));
        ui(host::usersChanged);
        ui(() -> w[0].shutdown());
    }
}
