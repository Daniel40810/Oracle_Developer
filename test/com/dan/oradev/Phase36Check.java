package com.dan.oradev;

import com.dan.fcheckbox.FCheckBox;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitPicture;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.user.PasswordView;
import com.dan.oradev.user.RemoveView;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserRights;
import com.dan.oradev.user.UserWizard;
import com.dan.oradev.user.WorkPanel;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 36 gegen die echte Datenbank an einem Wegwerf-Benutzer {@code ORADEV_P36}, von Anfang bis Ende:
 *
 * <ul>
 *   <li>Wizard mit eigenem Tablespace und Directory: Oracle liest den Ordner, der Benutzer öffnet eine Datei darin als
 *       BFILE.</li>
 *   <li>„Passwort ändern“: der Benutzer selbst, dann der DBA nach einer Sperre; das alte Passwort geht nicht mehr, das
 *       neue steht im Tresor und im PDF.</li>
 *   <li>Cockpit-Abschnitt „Benutzer“ als DBA und als der Benutzer selbst.</li>
 *   <li>„Benutzer entfernen“: Vorschau, hält bei einer fremden Sitzung an, beendet sie auf Häkchen, räumt Tablespace,
 *       Directory, Verbindung und PDFs mit auf. Für zwei vorhandene Schemata nur die Vorschau, sie bleiben unberührt.</li>
 * </ul>
 *
 * <p><b>Der Lauf schreibt</b> und fragt vorher. Am Ende sind Benutzer, Tablespace {@code ORADEV_P36_DATA}, Directory
 * {@code ORADEV_P36_DATEIEN} und der Ordner dahinter wieder weg. Verbindungen, Passwörter und PDFs des Laufs liegen nur im
 * Speicher und in einem temporären Ordner. Aufruf: {@code Phase36Check [DBA-Profil [Oberordner]]}; ohne Angabe das
 * DBA-Profil zur Datenbank von DB02 und {@code C:\\OracleDaten}.</p>
 */
public final class Phase36Check {

    private static final String USER = "ORADEV_P36";
    private static final String TS = "ORADEV_P36_DATA";
    private static final String DIR = "ORADEV_P36_DATEIEN";

    private static int passed;
    private static int failed;
    private static Connection dba;

    private Phase36Check() { }

    private static boolean check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
        return ok;
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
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

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println();
            System.out.println("Abgebrochen: " + t);
            code = 2;
        }
        System.exit(code);
    }

    private static int run(String[] args) throws Exception {
        List<ConnectionProfile> all = new ProfileStore().list();
        ConnectionProfile profile = null;
        if (args.length > 0) {
            for (ConnectionProfile p : all) {
                profile = p.getName().equalsIgnoreCase(args[0].trim()) ? p : profile;
            }
        } else {
            profile = Phase34Check.dbaFor(all);
        }
        if (profile == null) {
            System.out.println("Kein DBA-Profil gefunden (SYSTEM oder SYS mit Rolle SYSDBA auf PDBORCL).");
            return 1;
        }
        File folder = new File(args.length > 1 ? args[1] : "C:\\OracleDaten", USER);
        if (folder.exists() && folder.list() != null && folder.list().length > 0) {
            System.out.println("Der Ordner " + folder + " ist nicht leer. Bitte erst ansehen und leeren; der Prüflauf entfernt ihn am Ende.");
            return 1;
        }
        String text = "Der Prüflauf möchte in " + profile.getName() + " (" + profile.shortLabel() + ") schreiben:\n\n"
                + "Er legt den Benutzer " + USER + " an, dazu den Tablespace " + TS + ",\n"
                + "das Directory " + DIR + " und den Ordner " + folder + ",\n"
                + "ändert sein Passwort und entfernt ihn wieder, samt allem davon.\n"
                + "Andere Benutzer und deine Verbindungen bleiben unverändert.\n\nFortfahren?";
        if (JOptionPane.showConfirmDialog(null, text, "Phase 36: Benutzer verwalten prüfen", JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) {
            System.out.println("Abgelehnt: nichts geprüft, nichts geändert.");
            return 1;
        }
        JPasswordField field = new JPasswordField(20);
        if (JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.getName() + " (" + profile.shortLabel() + ")",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION || field.getPassword().length == 0) {
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            return 1;
        }
        char[] pw = field.getPassword();
        Thema.LABOR.anwenden();
        ConnectionManager manager = new ConnectionManager();
        dba = manager.openPrivate(profile, pw.clone()).getConnection();
        File temp = Files.createTempDirectory("oradev-p36").toFile();
        try {
            cleanup(false, folder);
            Host host = new Host(manager, profile, pw, temp);
            if (create(manager, host, folder)) {
                password(manager, host);
                cockpit(manager, host, profile, pw);
                previews(manager, host);
                remove(manager, host);
            }
            secrets(host);
        } finally {
            System.out.println("Aufräumen");
            cleanup(true, folder);
            dba.close();
            delete(temp);
            check("Der Ordner mit den Probe-PDFs ist gelöscht", !temp.exists());
            Arrays.fill(pw, '\0');
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        return failed == 0 ? 0 : 1;
    }

    // ------------------------------------------------------------------ Programm drumherum

    /** Echte Datenbank, aber Verbindungen und Passwörter nur im Speicher und in einem temporären Ordner. */
    private static final class Host implements UserWizard.Host {
        final ConnectionManager manager;
        final ConnectionProfile dbaProfile;
        final char[] pw;
        final File dir;
        final ProfileStore store;
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        final List<String> passwords = new ArrayList<String>();
        final StringBuilder said = new StringBuilder();

        Host(ConnectionManager manager, ConnectionProfile dbaProfile, char[] pw, File temp) {
            this.manager = manager;
            this.dbaProfile = dbaProfile;
            this.pw = pw;
            this.dir = new File(temp, "zugangsdaten");
            this.store = new ProfileStore(new File(temp, "verbindungen.properties"));
        }

        ConnectionProfile user() {
            List<ConnectionProfile> l = store.list();
            return l.isEmpty() ? null : l.get(0);
        }

        @Override
        public List<ConnectionProfile> profiles() {
            List<ConnectionProfile> l = new ArrayList<ConnectionProfile>(store.list());
            l.add(dbaProfile);
            return l;
        }

        @Override
        public char[] password(Window owner, ConnectionProfile p) {
            try {
                return p.getId().equals(dbaProfile.getId()) ? pw.clone() : vault.load(p.getId());
            } catch (Exception ex) {
                return null;
            }
        }

        @Override
        public boolean isNameTaken(String name) { return store.isNameTaken(name, null); }

        @Override
        public String setting(String key, String def) { return UserWizard.FOLDER.equals(key) ? dir.getPath() : def; }

        @Override
        public void putSetting(String key, String value) { }

        @Override
        public File chooseFolder(Component parent, File current) { return null; }

        @Override
        public void openFile(File file) { }

        @Override
        public void status(String text) { said.append(text).append('\n'); }

        @Override
        public void created(UserCreator run, boolean claudeInfo) { }

        @Override
        public void testLogin(ConnectionProfile p, char[] password) throws Exception { manager.test(p, password); }

        @Override
        public void saveConnection(ConnectionProfile p, char[] password) throws Exception {
            store.save(p);
            vault.store(p.getId(), password);
        }

        @Override
        public void updatePassword(ConnectionProfile p, char[] password) throws Exception { vault.store(p.getId(), password); }

        @Override
        public void removeConnection(ConnectionProfile p) throws Exception {
            store.delete(p.getId());
            vault.remove(p.getId());
        }

        @Override
        public Color accent() { return new Color(0x00857A); }
    }

    private static void idle(final WorkPanel w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 24000 && calm < 6; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static void click(FCheckBox box) {
        box.setSelected(!box.isSelected());
        for (java.awt.event.ActionListener l : box.getActionListeners()) {
            l.actionPerformed(new java.awt.event.ActionEvent(box, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
        }
    }

    private static String halt(StepRun r) {
        StepRun.Task bad = r == null ? null : r.failed();
        return bad == null ? "" : " – angehalten bei „" + bad.getLabel() + "“: " + bad.getDetail();
    }

    private static List<String> names(File dir) {
        String[] l = dir.list();
        List<String> out = new ArrayList<String>(Arrays.asList(l == null ? new String[0] : l));
        java.util.Collections.sort(out);
        return out;
    }

    // ------------------------------------------------------------------ Anlegen

    private static boolean step(UserWizard w, int step) throws Exception {
        ui(w::next);
        idle(w);
        return w.getStep() == step || check("Schritt " + step + " erreicht: " + w.getMessage(), false);
    }

    private static boolean create(ConnectionManager manager, Host host, final File folder) throws Exception {
        System.out.println("Wizard mit Directory");
        final UserWizard[] v = new UserWizard[1];
        ui(() -> {
            v[0] = new UserWizard(manager, host, host.dbaProfile.getId());
            v[0].getNameField().setText(USER);
            v[0].getPurposeField().setText("Prüflauf Phase 36");
        });
        final UserWizard w = v[0];
        try {
            if (!step(w, 1)) {
                return false;
            }
            ui(() -> host.passwords.add(w.getPasswordField().getText()));
            step(w, 2);
            ui(() -> {
                w.getTablespaceBox().setSelectedItem("Neuer Tablespace …");
                w.getTablespaceField().setText(TS);
                w.getQuotaBox().setSelectedItem("100 MB");
                click(w.getDirectoryBox());
                click(w.getDirectoryWriteBox());
                w.getDirectoryPathField().setText(folder.getPath());
            });
            note(w.getDirectoryHint());
            step(w, 3);
            ui(() -> w.getTemplateBox().setSelectedItem(UserRights.Template.FREE));
            step(w, 4);
            ui(() -> w.getConnectionField().setText("Prüflauf 36"));
            step(w, 5);
            ui(w::next);
            idle(w);
            boolean done = check("Angelegt, mit Ordner, Directory und Leseprobe" + halt(w.getCreator()), w.isFinished());
            while (!w.isFinished() && w.getCreator().failed() != null && w.getCreator().failed().isSkippable()) {
                ui(() -> w.getSkipButton().doClick());
                idle(w);
            }
            for (StepRun.Task t : w.getCreator().getTasks()) {
                if (t.getLabel().contains("Oracle liest") || t.getLabel().startsWith("Ordner C") || t.getLabel().startsWith("Directory")) {
                    note(t.getLabel() + ": " + t.getDetail());
                }
            }
            check("DBA_DIRECTORIES zeigt auf den Ordner", folder.getPath().equals(one(dba, "SELECT directory_path FROM dba_directories WHERE directory_name = " + Sql.lit(DIR))));
            ConnectionProfile me = host.user();
            if (me == null) {
                return false;
            }
            Files.write(new File(folder, "boje.txt").toPath(), "Tonne 7".getBytes(StandardCharsets.US_ASCII));
            try (Connection c = manager.openPrivate(me, host.vault.load(me.getId())).getConnection()) {
                exec(c, "CREATE TABLE probe (id NUMBER PRIMARY KEY, datei BFILE)");
                exec(c, "INSERT INTO probe VALUES (1, BFILENAME(" + Sql.lit(DIR) + ", 'boje.txt'))");
                c.commit();
                String length = one(c, "SELECT DBMS_LOB.GETLENGTH(datei) FROM probe");
                check("Als " + USER + ": Datei im Ordner als BFILE gelesen, " + length + " Bytes", "7".equals(length));
                exec(c, "CREATE OR REPLACE PROCEDURE probe_p AS BEGIN NULL; END;");
            } catch (SQLException ex) {
                check("Als " + USER + " eine Datei als BFILE lesen: " + ConnectionManager.describeError(ex), false);
            }
            return done || w.isFinished();
        } finally {
            ui(w::dispose);
        }
    }

    // ------------------------------------------------------------------ Passwort

    private static PasswordView change(final ConnectionManager manager, final Host host, final int actor, final boolean locked) throws Exception {
        final PasswordView[] v = new PasswordView[1];
        ui(() -> {
            v[0] = new PasswordView(manager, host, host.user(), locked);
            if (actor >= 0) {
                v[0].getActorBox().setSelectedIndex(actor);
            }
        });
        idle(v[0]);
        ui(() -> host.passwords.add(v[0].getPasswordField().getText()));
        ui(v[0]::next);
        idle(v[0]);
        idle(v[0]);
        return v[0];
    }

    private static String login(ConnectionManager manager, ConnectionProfile p, String pw) {
        try {
            manager.test(p, pw.toCharArray());
            return "";
        } catch (SQLException ex) {
            return ConnectionManager.describeError(ex);
        }
    }

    private static void password(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Passwort ändern");
        String first = host.passwords.get(0);
        // die Blätter tragen Minuten im Namen; der Vorgänger soll einen anderen haben
        PasswordView v = change(manager, host, -1, false);
        String second = host.passwords.get(1);
        try {
            check("Der Benutzer selbst: " + v.getActorHint() + halt(v.getChange()), v.isFinished() && v.getChange().isChanged());
            String old = login(manager, host.user(), first);
            check("Das alte Passwort geht nicht mehr: " + old, old.contains("ORA-01017"));
            check("Das neue geht und steht im Tresor", login(manager, host.user(), second).isEmpty() && second.equals(new String(host.vault.load(host.user().getId()))));
            List<String> files = names(host.dir);
            int alt = 0;
            for (String f : files) {
                alt += f.endsWith(" (alt).pdf") ? 1 : 0;
            }
            check("Neues PDF, das erste ist mit „(alt)“ gekennzeichnet: " + files, files.size() == 2 && alt == 1 && v.getChange().getPdf().length() > 2000);
        } finally {
            final PasswordView x = v;
            ui(x::dispose);
        }
        exec(dba, "ALTER USER " + USER + " ACCOUNT LOCK");
        String shut = login(manager, host.user(), second);
        check("Gesperrt zur Probe: " + shut, shut.contains("ORA-28000"));
        final PasswordView w = change(manager, host, -1, true);
        try {
            check("Der DBA ändert und entsperrt" + halt(w.getChange()), w.isFinished() && w.getActorBox().getSelectedIndex() == 1
                    && "OPEN".equals(one(dba, "SELECT account_status FROM dba_users WHERE username = " + Sql.lit(USER))));
            check("Anmeldung mit dem dritten Passwort", login(manager, host.user(), host.passwords.get(2)).isEmpty());
        } finally {
            ui(w::dispose);
        }
    }

    // ------------------------------------------------------------------ Cockpit

    private static CockpitView view(final SqlRunner runner) throws Exception {
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(new CockpitView.Host() {
                @Override
                public SqlRunner runner() { return runner; }

                @Override
                public void toWorksheet(String title, String sql) { }

                @Override
                public void status(String text) { }
            });
            v[0].select(CockpitSection.Kind.USERS);
            v[0].refresh();
        });
        for (int i = 0; i < 6000; i++) {
            Thread.sleep(20);
            final boolean[] busy = new boolean[1];
            ui(() -> busy[0] = v[0].isLoading());
            if (!busy[0]) {
                break;
            }
        }
        return v[0];
    }

    private static void cockpit(ConnectionManager manager, Host host, ConnectionProfile profile, char[] pw) throws Exception {
        System.out.println("Cockpit-Abschnitt „Benutzer“");
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.USERS);
        OraSession session = manager.openPrivate(profile, pw.clone());
        SqlRunner runner = new SqlRunner(session);
        try {
            final CockpitView v = view(runner);
            List<String[]> rows = v.getRows(CockpitSection.Kind.USERS);
            String n = one(dba, "SELECT COUNT(*) FROM dba_users WHERE oracle_maintained = 'N'");
            check("Alle eigenen Benutzer: " + rows.size() + ", DBA_USERS zählt " + n + (v.getProblem(CockpitSection.Kind.USERS) == null ? ""
                    : " – " + v.getProblem(CockpitSection.Kind.USERS)), n.equals(Integer.toString(rows.size())) && !v.isOwnView(CockpitSection.Kind.USERS));
            String[] mine = null;
            for (String[] r : rows) {
                mine = USER.equals(r[0]) ? r : mine;
            }
            check(USER + " darin: " + (mine == null ? "fehlt" : mine[s.column("STATUS")] + ", Quota " + mine[s.column("QUOTA")] + ", " + mine[s.column("BELEGT_MB")] + " MB"),
                    mine != null && "OPEN".equals(mine[s.column("STATUS")]) && "100 MB".equals(mine[s.column("QUOTA")]) && TS.equals(mine[s.column("TABLESPACE")])
                    && Double.parseDouble(mine[s.column("BELEGT_MB")]) > 0);
            ui(() -> {
                CockpitPicture p = v.getPicture(CockpitSection.Kind.USERS);
                note(p.describe());
                note(v.getPills().getInfo());
            });
        } finally {
            runner.shutdown();
            session.getConnection().close();
        }
        OraSession own = manager.openPrivate(host.user(), host.vault.load(host.user().getId()));
        SqlRunner ownRunner = new SqlRunner(own);
        try {
            CockpitView v = view(ownRunner);
            List<String[]> rows = v.getRows(CockpitSection.Kind.USERS);
            check("Ohne DBA-Sichten: nur er selbst, mit Quota " + (rows.isEmpty() ? "?" : rows.get(0)[s.column("QUOTA")])
                    + (v.getProblem(CockpitSection.Kind.USERS) == null ? "" : " – " + v.getProblem(CockpitSection.Kind.USERS)),
                    rows.size() == 1 && USER.equals(rows.get(0)[0]) && "100 MB".equals(rows.get(0)[s.column("QUOTA")]) && v.isOwnView(CockpitSection.Kind.USERS));
        } finally {
            ownRunner.shutdown();
            own.getConnection().close();
        }
    }

    // ------------------------------------------------------------------ Entfernen

    private static RemoveView look(final ConnectionManager manager, final Host host, final String user) throws Exception {
        final RemoveView[] v = new RemoveView[1];
        ui(() -> v[0] = new RemoveView(manager, host, host.dbaProfile.getId(), user));
        ui(v[0]::next);
        idle(v[0]);
        idle(v[0]);
        return v[0];
    }

    /** Vorschau für vorhandene Schemata: nur gelesen, damit die Abfragen an echten Mengen laufen. */
    private static void previews(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Vorschau „Entfernen“ für vorhandene Schemata (nur gelesen)");
        for (String user : new String[] {"ORDX", "ALDI"}) {
            if ("0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(user)))) {
                note(user + " gibt es hier nicht: übersprungen");
                continue;
            }
            long t = System.currentTimeMillis();
            final RemoveView v = look(manager, host, user);
            t = System.currentTimeMillis() - t;
            String n = one(dba, "SELECT COUNT(*) FROM dba_objects WHERE owner = " + Sql.lit(user));
            String text = v.getPreviewText();
            check(user + ": " + n + " Objekte in der Vorschau, in " + t + " ms" + (v.isPreviewShown() ? "" : " – " + v.getMessage()), v.isPreviewShown()
                    && text.replace(".", "").contains(n + " Objekt"));
            String[] lines = text.split("\n");
            for (int i = 0; i + 1 < lines.length; i++) {
                if (lines[i].equals("Davon hängt ab")) {
                    note(user + " – davon hängt ab: " + lines[i + 1]);
                }
            }
            ui(() -> check(user + ": „Endgültig entfernen“ bleibt gesperrt", !v.getNextButton().isEnabled()));
            ui(v::dispose);
        }
        for (String user : new String[] {"SYSTEM", "CTXSYS"}) {
            final RemoveView v = look(manager, host, user);
            check(user + " bleibt: " + v.getMessage(), !v.isPreviewShown());
            ui(v::dispose);
        }
    }

    private static void remove(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Benutzer entfernen");
        final RemoveView v;
        ConnectionProfile me = host.user();
        try (Connection other = manager.openPrivate(me, host.vault.load(me.getId())).getConnection()) {
            v = look(manager, host, USER);
            if (!check("Vorschau: " + v.getPreviewText().replace('\n', '|'), v.isPreviewShown())) {
                return;
            }
            ui(() -> {
                check("Tablespace und Directory gehören nur ihm und sind angekreuzt", v.getExtraBox(TS) != null && v.getExtraBox(TS).isSelected()
                        && v.getExtraBox(DIR) != null && v.getExtraBox(DIR).isSelected());
                check("Die zweite Sitzung ist gesehen", v.getPreviewText().contains("Sitzung "));
                v.getConfirmField().setText(USER);
            });
            ui(v::next);
            idle(v);
            check("Ohne Häkchen hält er bei der offenen Sitzung an" + halt(v.getRemoval()), !v.getRemoval().isRemoved() && v.getRemoval().failed() != null
                    && "1".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(USER))));
            ui(v::back);
            ui(() -> v.getKillBox().setSelected(true));
            ui(v::next);
            idle(v);
            idle(v);
            check("Mit Häkchen: Sitzung beendet, Benutzer entfernt" + halt(v.getRemoval()), v.isFinished() && v.getRemoval().isRemoved());
            for (StepRun.Task t : v.getRemoval().getTasks()) {
                note(t.getState() + " " + t.getLabel() + (t.getDetail().isEmpty() ? "" : ": " + t.getDetail()));
            }
        } catch (SQLException ex) {
            // die zweite Sitzung ist beendet; ihr Schließen darf scheitern
            note("Die beendete Sitzung meldet beim Schließen: " + ConnectionManager.describeError(ex));
        }
        check("Benutzer, Tablespace und Directory sind weg", "0".equals(one(dba, "SELECT (SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(USER)
                + ") + (SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(TS) + ") + (SELECT COUNT(*) FROM dba_directories WHERE directory_name = "
                + Sql.lit(DIR) + ") FROM dual")));
        check("Verbindung und PDFs sind weg: " + names(host.dir), host.user() == null && names(host.dir).isEmpty());
    }

    private static void secrets(Host host) throws Exception {
        System.out.println("Passwörter");
        boolean leak = false;
        SqlHistory h = new SqlHistory();
        for (SqlHistory.Entry e : h.list("")) {
            for (String p : host.passwords) {
                leak |= e.getSql().contains(p);
            }
        }
        for (String p : host.passwords) {
            leak |= host.said.toString().contains(p);
        }
        check("Historie (" + h.size() + " Einträge) und Statuszeile kennen die " + host.passwords.size() + " Passwörter des Laufs nicht", !leak);
    }

    // ------------------------------------------------------------------ Aufräumen

    private static void cleanup(boolean report, File folder) throws Exception {
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(USER)))) {
            note(USER + (report ? " ist noch da" : " ist von einem abgebrochenen Lauf übrig") + " und wird entfernt");
            for (int i = 0; i < 15; i++) {
                String e = error(dba, "DROP USER " + USER + " CASCADE");
                if (e.isEmpty()) {
                    break;
                }
                if (!e.contains("ORA-01940") || i == 14) {
                    note("Von Hand entfernen: DROP USER " + USER + " CASCADE;  (" + e + ")");
                    break;
                }
                Thread.sleep(1000);
            }
        }
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(TS)))) {
            String e = error(dba, "DROP TABLESPACE " + TS + " INCLUDING CONTENTS AND DATAFILES");
            if (!e.isEmpty()) {
                note("Von Hand entfernen: DROP TABLESPACE " + TS + " INCLUDING CONTENTS AND DATAFILES;  (" + e + ")");
            }
        }
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_directories WHERE directory_name = " + Sql.lit(DIR)))) {
            error(dba, "DROP DIRECTORY " + DIR);
        }
        new File(folder, "boje.txt").delete();
        folder.delete();
        if (report) {
            check("Nichts bleibt zurück: Benutzer, Tablespace, Directory, Ordner", "0".equals(one(dba, "SELECT (SELECT COUNT(*) FROM dba_users WHERE username = "
                    + Sql.lit(USER) + ") + (SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(TS)
                    + ") + (SELECT COUNT(*) FROM dba_directories WHERE directory_name = " + Sql.lit(DIR) + ") FROM dual")) && !folder.exists());
        }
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

    // ------------------------------------------------------------------ JDBC

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.setEscapeProcessing(false);
            st.execute(sql);
        }
    }

    /** Fehlertext einer Anweisung; leer, wenn sie durchgeht. */
    private static String error(Connection c, String sql) {
        try {
            exec(c, sql);
            return "";
        } catch (SQLException ex) {
            return ConnectionManager.describeError(ex);
        }
    }

    private static List<String> list(Connection c, String sql) throws SQLException {
        List<String> out = new ArrayList<String>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    private static String one(Connection c, String sql) throws SQLException {
        List<String> l = list(c, sql);
        return l.isEmpty() ? null : l.get(0);
    }
}
