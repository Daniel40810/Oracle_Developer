package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.user.UserCatalog;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserRights;
import com.dan.oradev.user.UserWizard;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 35 gegen die echte Datenbank: Der Wizard „Neuer Benutzer“ legt zwei Benutzer an, der Prüflauf vergleicht
 * sie mit dem Data Dictionary, meldet sich als sie an und entfernt sie wieder.
 *
 * <ul>
 *   <li>{@code ORADEV_P35_A}: Vorlage „Alles“, eigener Tablespace, eigenes Passwort-Profil, Verbindung; Tablespaces,
 *       Quota, Rollen, Systemrechte und Paketrechte Soll gegen Ist; als Benutzer: Tabelle, Prozedur mit
 *       {@code CTX_DDL}.</li>
 *   <li>{@code ORADEV_P35_B}: Vorlage „Nur lesen“ auf ein vorhandenes Schema, Passwort nach DEFAULT, PDF mit Kennwort;
 *       liest dort, ändert und sperrt nichts, darf nichts anlegen.</li>
 *   <li>„Wie ein vorhandener Benutzer“ für jeden eigenen Benutzer gelesen: nichts Weitreichendes dabei.</li>
 *   <li>Die Passwörter stehen weder in der Historie noch in einer Ausgabe; die PDFs entstehen in einem temporären
 *       Ordner und verschwinden am Ende.</li>
 * </ul>
 *
 * <p><b>Der Lauf schreibt</b> und fragt vorher. Er entfernt am Ende beide Benutzer, den Tablespace
 * {@code ORADEV_P35_DATA} samt Datei und das Oracle-Profil {@code ORADEV_APP}, wenn er es selbst angelegt hat. Deine
 * Verbindungen ändert er nicht. Aufruf: {@code Phase35Check [DBA-Profil [Schema zum Lesen]]}; ohne Angabe das
 * DBA-Profil zur Datenbank von DB02 und das Schema CTX_DEMO. Läuft er im Projektordner, legt er das Bild
 * {@code docs/bilder/benutzer_wizard.png} ab.</p>
 */
public final class Phase35Check {

    private static final String A = "ORADEV_P35_A";
    private static final String B = "ORADEV_P35_B";
    private static final String TS = "ORADEV_P35_DATA";

    private static int passed;
    private static int failed;
    private static Connection dba;

    private Phase35Check() { }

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
        String text = "Der Prüflauf möchte in " + profile.getName() + " (" + profile.shortLabel() + ") schreiben:\n\n"
                + "Der Wizard legt die Benutzer " + A + " und " + B + " an, dazu den Tablespace " + TS + "\n"
                + "und, falls es fehlt, das Oracle-Profil " + UserCatalog.APP_PROFILE + ".\n"
                + "Am Ende entfernt der Lauf alles davon wieder, auch Reste eines abgebrochenen Laufs.\n"
                + "Andere Benutzer und deine Verbindungen bleiben unverändert.\n\nFortfahren?";
        if (JOptionPane.showConfirmDialog(null, text, "Phase 35: Wizard prüfen", JOptionPane.YES_NO_OPTION,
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
        String schema = args.length > 1 ? args[1].toUpperCase(Locale.ROOT) : "CTX_DEMO";
        File temp = Files.createTempDirectory("oradev-p35").toFile();
        boolean hadProfile = !"0".equals(one(dba, "SELECT COUNT(*) FROM dba_profiles WHERE profile = 'ORADEV_APP'"));
        try {
            cleanup(false, hadProfile);
            Host host = new Host(manager, profile, pw, temp);
            everything(manager, host, hadProfile);
            reader(manager, host, schema);
            copies();
            secrets(host);
        } finally {
            System.out.println("Aufräumen");
            cleanup(true, hadProfile);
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
        final ConnectionProfile profile;
        final char[] pw;
        final File dir;
        final ProfileStore store;
        final MemoryPasswordVault vault = new MemoryPasswordVault();
        final List<String> passwords = new ArrayList<String>();
        final StringBuilder said = new StringBuilder();

        Host(ConnectionManager manager, ConnectionProfile profile, char[] pw, File temp) {
            this.manager = manager;
            this.profile = profile;
            this.pw = pw;
            this.dir = new File(temp, "zugangsdaten");
            this.store = new ProfileStore(new File(temp, "verbindungen.properties"));
        }

        @Override
        public List<ConnectionProfile> profiles() { return Arrays.asList(profile); }

        @Override
        public char[] password(Window owner, ConnectionProfile p) { return pw.clone(); }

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
        public void removeConnection(ConnectionProfile p) throws Exception {
            store.delete(p.getId());
            vault.remove(p.getId());
        }

        @Override
        public Color accent() { return new Color(0x00857A); }
    }

    private static void idle(final UserWizard w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 24000 && calm < 4; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static boolean next(UserWizard w, int step) throws Exception {
        ui(w::next);
        idle(w);
        idle(w);
        return w.getStep() == step || check("Schritt " + step + " erreicht: " + w.getMessage(), false);
    }

    private static UserWizard start(final ConnectionManager manager, final Host host, final String name, final String purpose) throws Exception {
        final UserWizard[] w = new UserWizard[1];
        ui(() -> {
            w[0] = new UserWizard(manager, host, null);
            w[0].getNameField().setText(name);
            w[0].getPurposeField().setText(purpose);
        });
        return w[0];
    }

    private static boolean create(UserWizard w) throws Exception {
        ui(w::next);
        idle(w);
        idle(w);
        UserCreator.Task bad = w.getCreator().failed();
        int open = 0;
        for (UserCreator.Task t : w.getCreator().getTasks()) {
            open += t.getState() == UserCreator.State.DONE ? 0 : 1;
        }
        return check(w.getCreator().getPlan().getName() + ": alle " + w.getCreator().getTasks().size() + " Schritte erledigt"
                + (bad == null ? "" : " – angehalten bei „" + bad.getLabel() + "“: " + bad.getDetail()), w.isFinished() && open == 0);
    }

    // ------------------------------------------------------------------ Benutzer A

    private static void everything(ConnectionManager manager, Host host, boolean hadProfile) throws Exception {
        System.out.println("Vorlage „Alles“ mit eigenem Tablespace");
        final UserWizard w = start(manager, host, A, "Prüflauf Phase 35");
        final JFrame[] frame = new JFrame[1];
        ui(() -> {
            frame[0] = new JFrame("Phase 35");
            frame[0].setUndecorated(true);
            frame[0].setContentPane(w);
            frame[0].setSize(new Dimension(880, 680));
            frame[0].setLocation(40, 40);
            Faerber.faerbe(frame[0].getRootPane());
            frame[0].setVisible(true);
        });
        try {
            if (!next(w, 1)) {
                return;
            }
            UserCatalog c = w.getCatalog();
            check("Gelesen: " + c.getTablespaces().size() + " Tablespaces, " + c.getUsers().size() + " eigene Benutzer, Oracle-Profile "
                    + c.getProfiles(), !c.getTablespaces().isEmpty() && c.getProfiles().containsKey("DEFAULT") && c.getTemporary().size() > 0);
            check("Alle vier Rollen sind da", c.hasRole("DB_MDSYS") && c.hasRole("DB_ORDSYS") && c.hasRole("DB_CTXSYS") && c.hasRole("DB_CONNECT"));
            check("Reservierte und vergebene Namen erkannt", c.nameProblem("SELECT") != null && c.nameProblem("SYSTEM") != null && c.nameProblem("DB_MDSYS") != null);
            ui(() -> {
                host.passwords.add(w.getPasswordField().getText());
                for (int i = 0; i < w.getProfileBox().getItemCount(); i++) {
                    if (String.valueOf(w.getProfileBox().getItemAt(i)).startsWith(UserCatalog.APP_PROFILE)) {
                        w.getProfileBox().setSelectedIndex(i);
                    }
                }
            });
            next(w, 2);
            ui(() -> {
                w.getTablespaceBox().setSelectedItem("Neuer Tablespace …");
                w.getTablespaceField().setText(TS);
                w.getQuotaBox().setSelectedItem("500 MB");
            });
            next(w, 3);
            ui(() -> w.getTemplateBox().setSelectedItem(UserRights.Template.ALL));
            Thread.sleep(400);
            picture(w);
            next(w, 4);
            ui(() -> w.getConnectionField().setText("Prüflauf A"));
            next(w, 5);
            if (!create(w)) {
                return;
            }
            String[] u = row(dba, "SELECT default_tablespace, temporary_tablespace, profile, account_status, TO_CHAR(expiry_date) FROM dba_users WHERE username = "
                    + Sql.lit(A), 5);
            check("DBA_USERS: Tablespace " + u[0] + ", temporär " + u[1] + ", Oracle-Profil " + u[2] + ", " + u[3] + ", kein Ablauf",
                    TS.equals(u[0]) && c.getTempTablespace().equals(u[1]) && "ORADEV_APP".equals(u[2]) && "OPEN".equals(u[3]) && u[4] == null);
            check("Quota 500 MB, nur auf " + TS, list(dba, "SELECT tablespace_name || ' ' || max_bytes / 1048576 FROM dba_ts_quotas WHERE username = "
                    + Sql.lit(A)).equals(Arrays.asList(TS + " 500")));
            check("Drei Rollen", list(dba, "SELECT granted_role FROM dba_role_privs WHERE grantee = " + Sql.lit(A) + " ORDER BY 1")
                    .equals(Arrays.asList("DB_CTXSYS", "DB_MDSYS", "DB_ORDSYS")));
            TreeSet<String> want = new TreeSet<String>(UserRights.preset(UserRights.Template.ALL, null));
            want.removeAll(Arrays.asList("DB_CTXSYS", "DB_MDSYS", "DB_ORDSYS", "CTX", "ORDX"));
            TreeSet<String> have = new TreeSet<String>(list(dba, "SELECT privilege FROM dba_sys_privs WHERE grantee = " + Sql.lit(A)));
            check("Systemrechte wie gewählt: " + have, want.equals(have));
            String packs = one(dba, "SELECT COUNT(*) FROM dba_tab_privs WHERE grantee = " + Sql.lit(A) + " AND owner IN ('CTXSYS', 'ORDX')");
            check("Paketrechte direkt: " + packs, packs.equals(Integer.toString(c.getCtx().size() + c.getOrdx().size())));

            ConnectionProfile saved = null;
            for (ConnectionProfile p : host.store.list()) {
                saved = p.getName().equals("Prüflauf A") ? p : saved;
            }
            check("Verbindung „Prüflauf A“ eingerichtet, Passwort im Tresor", saved != null && saved.isSavePassword() && host.vault.load(saved.getId()) != null);
            if (saved != null) {
                try (Connection me = manager.openPrivate(saved, host.vault.load(saved.getId())).getConnection()) {
                    exec(me, "CREATE TABLE probe (id NUMBER PRIMARY KEY, text VARCHAR2(200 CHAR))");
                    exec(me, "INSERT INTO probe VALUES (1, 'Boje')");
                    me.commit();
                    check("Als " + A + ": Tabelle angelegt und gefüllt, im eigenen Tablespace", TS.equals(one(me,
                            "SELECT tablespace_name FROM user_segments WHERE segment_name = 'PROBE'")));
                    exec(me, "CREATE OR REPLACE PROCEDURE probe_text AS BEGIN ctxsys.ctx_ddl.create_preference('P35_LEXER', 'BASIC_LEXER');"
                            + " ctxsys.ctx_ddl.drop_preference('P35_LEXER'); END;");
                    exec(me, "BEGIN probe_text; END;");
                    check("Eigene Prozedur ruft CTX_DDL auf: Die Paketrechte sind direkt", "VALID".equals(one(me,
                            "SELECT status FROM user_objects WHERE object_name = 'PROBE_TEXT'")));
                } catch (SQLException ex) {
                    check("Arbeiten als " + A + ": " + ConnectionManager.describeError(ex), false);
                }
            }
            File pdf = w.getCreator().getPdf();
            check("PDF geschrieben: " + pdf.getName() + ", " + pdf.length() + " Bytes", pdf.isFile() && pdf.length() > 2000);
            check(hadProfile ? "Oracle-Profil ORADEV_APP war schon da" : "Oracle-Profil ORADEV_APP angelegt",
                    "UNLIMITED".equals(one(dba, "SELECT limit FROM dba_profiles WHERE profile = 'ORADEV_APP' AND resource_name = 'PASSWORD_LIFE_TIME'")));
        } finally {
            ui(() -> {
                w.dispose();
                frame[0].dispose();
            });
        }
    }

    private static void picture(final UserWizard w) throws Exception {
        final File dir = new File("docs/bilder");
        if (!dir.isDirectory()) {
            return;
        }
        ui(() -> {
            BufferedImage img = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            w.paint(g);
            g.dispose();
            ImageIO.write(img, "png", new File(dir, "benutzer_wizard.png"));
        });
        note("Bild docs/bilder/benutzer_wizard.png abgelegt");
    }

    // ------------------------------------------------------------------ Benutzer B

    private static void reader(ConnectionManager manager, Host host, final String schema) throws Exception {
        System.out.println("Vorlage „Nur lesen“ auf " + schema);
        if ("0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(schema)))) {
            note("Das Schema " + schema + " gibt es hier nicht: übersprungen (zweites Argument nennt ein anderes)");
            return;
        }
        final UserWizard w = start(manager, host, B, "");
        try {
            if (!next(w, 1)) {
                return;
            }
            ui(() -> host.passwords.add(w.getPasswordField().getText()));
            next(w, 2);
            next(w, 3);
            ui(() -> {
                w.getTemplateBox().setSelectedItem(UserRights.Template.READER);
                w.getReadBox().setSelectedItem(schema);
            });
            next(w, 4);
            ui(() -> {
                w.getConnectionBox().setSelected(false);
                w.getProtectBox().setSelected(true);
                w.getPdfPasswordField().setText("Nur-Probe");
            });
            next(w, 5);
            if (!create(w)) {
                return;
            }
            for (UserCreator.Task t : w.getCreator().getTasks()) {
                if (t.getLabel().startsWith("Tabellen und Views")) {
                    note(t.getLabel() + ": " + t.getDetail());
                }
            }
            String days = w.getCatalog().getProfiles().get("DEFAULT");
            check("Ablauf nach DEFAULT (" + days + "): " + w.getCreator().getExpiry(), "UNLIMITED".equals(days) == (w.getCreator().getExpiry() == null));
            check("Keine Quota", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_ts_quotas WHERE username = " + Sql.lit(B))));
            String table = one(dba, "SELECT MIN(t.table_name) FROM dba_tables t JOIN dba_tab_privs p ON p.owner = t.owner AND p.table_name = t.table_name"
                    + " AND p.grantee = " + Sql.lit(B) + " WHERE t.owner = " + Sql.lit(schema) + " AND t.temporary = 'N' AND t.num_rows > 0");
            ConnectionProfile p = w.getCreator().getProfile();
            try (Connection me = manager.openPrivate(p, host.passwords.get(host.passwords.size() - 1).toCharArray()).getConnection()) {
                if (table == null) {
                    note("Keine Tabelle mit Statistik und Zeilen in " + schema + ": Lesen nicht probiert");
                } else {
                    String full = Sql.ident(schema, table);
                    check("Als " + B + ": " + schema + "." + table + " lesen geht (" + one(me, "SELECT COUNT(*) FROM " + full) + " Zeilen)", true);
                    check("Sperren geht nicht: " + error(me, "SELECT 1 FROM " + full + " WHERE ROWNUM = 1 FOR UPDATE"),
                            error(me, "SELECT 1 FROM " + full + " WHERE ROWNUM = 1 FOR UPDATE").contains("ORA-"));
                    check("Löschen geht nicht: " + error(me, "DELETE FROM " + full + " WHERE 1 = 0"),
                            error(me, "DELETE FROM " + full + " WHERE 1 = 0").contains("ORA-"));
                }
                check("Anlegen geht nicht: " + error(me, "CREATE TABLE probe (id NUMBER)"), error(me, "CREATE TABLE probe (id NUMBER)").contains("ORA-01031"));
            }
            byte[] b = Files.readAllBytes(w.getCreator().getPdf().toPath());
            check("PDF mit Kennwort (AES-256)", new String(b, "ISO-8859-1").contains("/AESV3"));
            check("Keine Verbindung eingerichtet", host.store.list().size() == 1);
        } finally {
            ui(w::dispose);
        }
    }

    // ------------------------------------------------------------------ Übernehmen und Geheimes

    private static void copies() throws SQLException {
        System.out.println("„Wie ein vorhandener Benutzer“");
        int n = 0;
        List<String> far = new ArrayList<String>();
        for (String user : UserCatalog.read(dba).getUsers()) {
            UserCatalog.Copy c = UserCatalog.copy(dba, user);
            n++;
            for (String p : c.getSystem()) {
                if (p.contains(" ANY ") || p.equals("CREATE USER") || p.equals("UNLIMITED TABLESPACE")) {
                    far.add(user + ": " + p);
                }
            }
            if ("ALDI".equals(user)) {
                note("ALDI: übernommen " + c.getSystem() + " " + c.getRoles() + ", weggelassen " + c.getSkipped());
            }
        }
        check(n + " Benutzer gelesen, nichts Weitreichendes würde übernommen" + (far.isEmpty() ? "" : ": " + far), n > 0 && far.isEmpty());
    }

    private static void secrets(Host host) throws Exception {
        System.out.println("Passwörter");
        SqlHistory h = new SqlHistory();
        boolean leak = false;
        int open = 0;
        for (SqlHistory.Entry e : h.list("")) {
            for (String p : host.passwords) {
                leak |= e.getSql().contains(p);
            }
            String low = e.getSql().toLowerCase(Locale.ROOT);
            open += low.contains("identified by") && !low.contains("***") && !low.contains("<<") && !low.contains("&") && !low.contains("||") ? 1 : 0;
        }
        for (String p : host.passwords) {
            leak |= host.said.toString().contains(p);
        }
        check("Historie (" + h.size() + " Einträge) und Statuszeile kennen die neuen Passwörter nicht", !leak);
        check("In der Historie steht kein IDENTIFIED BY mit lesbarem Passwort" + (open == 0 ? "" : ": " + open + " Einträge"), open == 0);
    }

    // ------------------------------------------------------------------ Aufräumen

    private static void cleanup(boolean report, boolean hadProfile) throws SQLException {
        for (String u : new String[] {A, B}) {
            if ("0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(u)))) {
                continue;
            }
            if (!report) {
                note(u + " ist von einem abgebrochenen Lauf übrig und wird entfernt");
            }
            for (int i = 0; i < 15; i++) {
                String e = error(dba, "DROP USER " + u + " CASCADE");
                if (e.isEmpty()) {
                    break;
                }
                if (!e.contains("ORA-01940")) {
                    note("Von Hand entfernen: DROP USER " + u + " CASCADE;  (" + e + ")");
                    break;
                }
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(TS)))) {
            String e = error(dba, "DROP TABLESPACE " + TS + " INCLUDING CONTENTS AND DATAFILES");
            if (!e.isEmpty()) {
                note("Von Hand entfernen: DROP TABLESPACE " + TS + " INCLUDING CONTENTS AND DATAFILES;  (" + e + ")");
            }
        }
        if (report && !hadProfile && !"0".equals(one(dba, "SELECT COUNT(*) FROM dba_profiles WHERE profile = 'ORADEV_APP'"))) {
            error(dba, "DROP PROFILE ORADEV_APP");
        }
        if (report) {
            check("Beide Benutzer sind weg", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username IN (" + Sql.lit(A) + ", " + Sql.lit(B) + ")")));
            check("Der Tablespace " + TS + " ist weg", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(TS))));
            check(hadProfile ? "Das Oracle-Profil ORADEV_APP bleibt (war schon da)" : "Das Oracle-Profil ORADEV_APP ist wieder weg", hadProfile
                    != "0".equals(one(dba, "SELECT COUNT(*) FROM dba_profiles WHERE profile = 'ORADEV_APP'")));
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

    private static String[] row(Connection c, String sql, int n) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            String[] r = new String[n];
            if (rs.next()) {
                for (int i = 0; i < n; i++) {
                    r[i] = rs.getString(i + 1);
                }
            }
            return r;
        }
    }
}
