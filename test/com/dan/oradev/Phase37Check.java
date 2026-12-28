package com.dan.oradev;

import com.dan.fcombobox.FComboBox;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.space.Drive;
import com.dan.oradev.space.SpaceCatalog;
import com.dan.oradev.space.SpaceWizard;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserWizard;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 37 gegen die echte Datenbank: Der Wizard „Neuer Tablespace“ legt zwei kleine Tablespaces an und nimmt sie
 * wieder zurück.
 *
 * <ul>
 *   <li>Auskunft: Dateien, Wachstum und Laufwerk der Datenbank, gegen unabhängige Abfragen gerechnet.</li>
 *   <li>{@code ORADEV_P37_DATA} (10 MB) für den Wegwerf-Benutzer {@code ORADEV_P37}, mit Quota und als sein Standard: Eine neue
 *       Tabelle landet dort. Solange sie da ist, lässt sich der Tablespace nicht zurücknehmen, danach schon.</li>
 *   <li>{@code ORADEV_P37_TEMP} als temporärer Bigfile-Tablespace.</li>
 *   <li>Ein Ordner, den es nicht gibt: Der Wizard erklärt ORA-01119 und kommt zum Plan zurück.</li>
 * </ul>
 *
 * <p><b>Der Lauf schreibt</b> und fragt vorher. Am Ende sind Benutzer, Tablespaces und ihre Dateien wieder weg; vorhandene
 * Tablespaces und Benutzer bleiben unberührt. Aufruf: {@code Phase37Check [DBA-Profil]}; ohne Angabe das DBA-Profil zur
 * Datenbank von DB02.</p>
 */
public final class Phase37Check {

    private static final String USER = "ORADEV_P37";
    private static final String DATA = "ORADEV_P37_DATA";
    private static final String TEMP = "ORADEV_P37_TEMP";

    private static int passed;
    private static int failed;
    private static Connection dba;

    private Phase37Check() { }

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
                + "Er legt den Benutzer " + USER + " an, dazu die Tablespaces " + DATA + " (10 MB)\n"
                + "und " + TEMP + " (10 MB), und entfernt alle drei wieder, samt ihren Dateien.\n"
                + "Gibt es sie schon (Rest eines abgebrochenen Laufs), werden sie vorher entfernt.\n"
                + "Andere Benutzer und Tablespaces bleiben unverändert.\n\nFortfahren?";
        if (JOptionPane.showConfirmDialog(null, text, "Phase 37: Neuer Tablespace prüfen", JOptionPane.YES_NO_OPTION,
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
        char[] own = Phase34Check.randomPassword();
        Thema.LABOR.anwenden();
        ConnectionManager manager = new ConnectionManager();
        dba = manager.openPrivate(profile, pw.clone()).getConnection();
        try {
            cleanup(false);
            Host host = new Host(profile, pw);
            facts(manager, host);
            exec(dba, "CREATE USER " + USER + " IDENTIFIED BY \"" + new String(own) + "\"");
            exec(dba, "GRANT CREATE SESSION, CREATE TABLE TO " + USER);
            data(manager, host, profile, own);
            temporary(manager, host);
            trouble(manager, host);
        } finally {
            System.out.println("Aufräumen");
            cleanup(true);
            dba.close();
            Arrays.fill(pw, '\0');
            Arrays.fill(own, '\0');
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        return failed == 0 ? 0 : 1;
    }

    // ------------------------------------------------------------------ Programm drumherum

    private static final class Host implements UserWizard.Host {
        final ConnectionProfile dbaProfile;
        final char[] pw;

        Host(ConnectionProfile dbaProfile, char[] pw) {
            this.dbaProfile = dbaProfile;
            this.pw = pw;
        }

        @Override
        public List<ConnectionProfile> profiles() { return Arrays.asList(dbaProfile); }

        @Override
        public char[] password(Window owner, ConnectionProfile p) { return pw.clone(); }

        @Override
        public boolean isNameTaken(String name) { return false; }

        @Override
        public String setting(String key, String def) { return def; }

        @Override
        public void putSetting(String key, String value) { }

        @Override
        public File chooseFolder(Component parent, File current) { return null; }

        @Override
        public void openFile(File file) { }

        @Override
        public void status(String text) { }

        @Override
        public void created(UserCreator run, boolean claudeInfo) { }

        @Override
        public void testLogin(ConnectionProfile p, char[] password) { }

        @Override
        public void saveConnection(ConnectionProfile p, char[] password) { }

        @Override
        public void removeConnection(ConnectionProfile p) { }

        @Override
        public Color accent() { return new Color(0x00857A); }
    }

    private static void idle(final SpaceWizard w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 24000 && calm < 6; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static boolean step(SpaceWizard w, int step) throws Exception {
        ui(w::next);
        idle(w);
        return w.getStep() == step || check("Schritt " + step + " erreicht: " + w.getMessage(), false);
    }

    private static void press(AbstractButton b) {
        for (java.awt.event.ActionListener l : b.getActionListeners()) {
            l.actionPerformed(new java.awt.event.ActionEvent(b, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
        }
    }

    private static void click(AbstractButton b) {
        b.setSelected(!b.isSelected());
        press(b);
    }

    private static void pick(FComboBox b, String text) {
        for (int i = 0; i < b.getItemCount(); i++) {
            if (text.equals(b.getItemAt(i))) {
                b.setSelectedIndex(i);
                return;
            }
        }
        throw new IllegalArgumentException(text);
    }

    private static SpaceWizard wizard(final ConnectionManager manager, final Host host, final String name) throws Exception {
        final SpaceWizard[] w = new SpaceWizard[1];
        ui(() -> {
            w[0] = new SpaceWizard(manager, host, host.dbaProfile.getId());
            w[0].getNameField().setText(name);
        });
        return w[0];
    }

    private static String halt(StepRun r) {
        StepRun.Task bad = r == null ? null : r.failed();
        return bad == null ? "" : " – angehalten bei „" + bad.getLabel() + "“: " + bad.getDetail();
    }

    private static void tasks(StepRun r) {
        for (StepRun.Task t : r.getTasks()) {
            note(t.getState() + " " + t.getLabel() + (t.getDetail().isEmpty() ? "" : ": " + t.getDetail()));
        }
    }

    // ------------------------------------------------------------------ Auskunft

    private static void facts(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Was der Wizard liest");
        SpaceCatalog c = SpaceCatalog.read(dba);
        note("PDB " + c.getContainer() + " als " + c.getDba() + ", Blockgröße " + c.getBlockSize() + ", " + c.count() + " Tablespaces, Ordner " + c.getFolder()
                + (c.getOmf() == null ? "" : " (Oracle Managed Files)") + (c.isBigByDefault() ? ", Vorgabe Bigfile" : ""));
        check("Alle Tablespaces gelesen", c.count() == Integer.parseInt(one(dba, "SELECT COUNT(*) FROM v$tablespace WHERE con_id = SYS_CONTEXT('USERENV', 'CON_ID')")));
        check("Eigene Benutzer gelesen: " + c.getUsers().size(), c.getUsers().size() == Integer.parseInt(one(dba,
                "SELECT COUNT(*) FROM dba_users WHERE oracle_maintained = 'N' AND common = 'NO'")));
        double grow = Double.parseDouble(one(dba, "SELECT NVL(SUM(GREATEST(maxbytes - bytes, 0)), 0) / 1048576 FROM (SELECT bytes, maxbytes, autoextensible, file_name FROM dba_data_files"
                + " UNION ALL SELECT bytes, maxbytes, autoextensible, file_name FROM dba_temp_files) WHERE autoextensible = 'YES'"
                + " AND UPPER(SUBSTR(file_name, 1, 2)) = " + Sql.lit(c.getFolder().substring(0, 2).toUpperCase())));
        check("Wachstum der vorhandenen Dateien auf diesem Laufwerk: " + Drive.size(c.growth(c.getFolder())) + ", unabhängig gerechnet " + Drive.size(grow),
                Math.abs(c.growth(c.getFolder()) - grow) < 20);
        Drive d = Drive.of(c.getFolder());
        if (UserWizard.isLocal(host.dbaProfile.getHost())) {
            check("Laufwerk " + (d == null ? "nicht zu sehen" : d.getName() + ": " + Drive.size(d.getFreeMb()) + " von " + Drive.size(d.getTotal() / 1048576.0) + " frei"), d != null && d.getFree() > 0);
        } else {
            note("Die Datenbank läuft auf " + host.dbaProfile.getHost() + "; ihr Laufwerk ist von hier aus nicht zu sehen");
        }
    }

    // ------------------------------------------------------------------ Daten

    private static void data(ConnectionManager manager, Host host, ConnectionProfile profile, char[] own) throws Exception {
        System.out.println(DATA);
        final SpaceWizard w = wizard(manager, host, DATA.toLowerCase());
        if (!step(w, 1) || !step(w, 2)) {
            return;
        }
        ui(() -> {
            pick(w.getStartBox(), "10 MB");
            pick(w.getNextBox(), "10 MB");
            pick(w.getTopBox(), "1 GB");
        });
        note(w.getFileHint());
        note(w.getDriveText().isEmpty() ? w.getDriveHint() : w.getDriveText() + ". " + w.getDriveHint());
        step(w, 3);
        check(USER + " steht in der Liste", w.getUserBox(USER) != null);
        ui(() -> {
            click(w.getUserBox(USER));
            pick(w.getQuotaBox(USER), "100 MB");
            w.getStandardBox(USER).setSelected(true);
        });
        String before = one(dba, "SELECT default_tablespace FROM dba_users WHERE username = " + Sql.lit(USER));
        step(w, 4);
        ui(w::next);
        idle(w);
        if (!check("Angelegt" + halt(w.getCreator()), w.isFinished())) {
            return;
        }
        tasks(w.getCreator());
        String file = one(dba, "SELECT file_name || '|' || bytes / 1048576 || '|' || maxbytes / 1048576 || '|' || autoextensible || '|' || increment_by * (SELECT block_size FROM dba_tablespaces"
                + " WHERE tablespace_name = " + Sql.lit(DATA) + ") / 1048576 FROM dba_data_files WHERE tablespace_name = " + Sql.lit(DATA));
        note(file);
        check("Eine Datei: 10 MB, wächst um 10 MB bis 1 GB", file != null && file.endsWith("|10|1024|YES|10"));
        check("Extents automatisch, freier Platz automatisch, kein Bigfile", "LOCAL|SYSTEM|AUTO|NO".equals(one(dba, "SELECT extent_management || '|' || allocation_type || '|' ||"
                + " segment_space_management || '|' || bigfile FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(DATA))));
        check("Quota 100 MB und Standard für " + USER, "104857600".equals(one(dba, "SELECT max_bytes FROM dba_ts_quotas WHERE username = " + Sql.lit(USER) + " AND tablespace_name = "
                + Sql.lit(DATA))) && DATA.equals(one(dba, "SELECT default_tablespace FROM dba_users WHERE username = " + Sql.lit(USER))));

        ConnectionProfile p = profile.copy();
        p.setUser(USER);
        p.setRole(ConnectionRole.DEFAULT);
        try (Connection c = manager.openPrivate(p, own.clone()).getConnection()) {
            exec(c, "CREATE TABLE boje (id NUMBER, name VARCHAR2(30)) SEGMENT CREATION DEFERRED");
            check("Die leere Tabelle hat noch kein Segment", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_segments WHERE tablespace_name = " + Sql.lit(DATA))));
            ui(() -> press(w.getUndoButton()));
            idle(w);
            check("Trotzdem hält sie den Tablespace: " + w.getMessage(), w.getMessage().contains("ein Objekt") && exists(DATA)
                    && "1".equals(one(dba, "SELECT COUNT(*) FROM dba_tables WHERE owner = " + Sql.lit(USER) + " AND table_name = 'BOJE'")));
            exec(c, "INSERT INTO boje VALUES (1, 'Ansteuerungstonne')");
            c.commit();
            check("Eine neue Tabelle landet dort", DATA.equals(one(dba, "SELECT tablespace_name FROM dba_segments WHERE owner = " + Sql.lit(USER) + " AND segment_name = 'BOJE'")));
            ui(() -> press(w.getUndoButton()));
            idle(w);
            check("Mit Inhalt lässt er sich nicht zurücknehmen: " + w.getMessage(), w.getMessage().contains("Er bleibt") && exists(DATA));
            exec(c, "DROP TABLE boje PURGE");
        }
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Leer geht er wieder: " + w.getMessage(), !exists(DATA) && w.getMessage().contains("wieder entfernt"));
        check(USER + " legt wieder in " + before + " ab", before != null && before.equals(one(dba, "SELECT default_tablespace FROM dba_users WHERE username = " + Sql.lit(USER))));
        note("Quota-Einträge auf den entfernten Tablespace: " + one(dba, "SELECT COUNT(*) FROM dba_ts_quotas WHERE username = " + Sql.lit(USER) + " AND tablespace_name = " + Sql.lit(DATA)));
        String path = file == null ? "" : file.substring(0, file.indexOf('|'));
        for (int i = 0; i < 20 && new File(path).exists(); i++) {
            Thread.sleep(250);   // Windows gibt die Datei manchmal erst etwas später frei
        }
        check("Die Datei ist von der Platte: " + path, !UserWizard.isLocal(profile.getHost()) || !new File(path).exists());
        ui(w::dispose);
    }

    // ------------------------------------------------------------------ Temporär

    private static void temporary(ConnectionManager manager, Host host) throws Exception {
        System.out.println(TEMP);
        final SpaceWizard w = wizard(manager, host, TEMP);
        if (!step(w, 1)) {
            return;
        }
        ui(() -> {
            w.getTempButton().setSelected(true);
            press(w.getTempButton());
            click(w.getBigBox());
        });
        step(w, 2);
        ui(() -> {
            pick(w.getStartBox(), "10 MB");
            pick(w.getTopBox(), "1 GB");
        });
        step(w, 3);
        ui(() -> click(w.getUserBox(USER)));
        String before = one(dba, "SELECT temporary_tablespace FROM dba_users WHERE username = " + Sql.lit(USER));
        step(w, 4);
        ui(w::next);
        idle(w);
        if (!check("Angelegt" + halt(w.getCreator()), w.isFinished())) {
            return;
        }
        tasks(w.getCreator());
        check("Temporär, Bigfile, und " + USER + " sortiert dort", "TEMPORARY|YES".equals(one(dba, "SELECT contents || '|' || bigfile FROM dba_tablespaces WHERE tablespace_name = "
                + Sql.lit(TEMP))) && TEMP.equals(one(dba, "SELECT temporary_tablespace FROM dba_users WHERE username = " + Sql.lit(USER))));
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Wieder entfernt, " + USER + " sortiert wieder in " + before + ": " + w.getMessage(), !exists(TEMP) && before != null
                && before.equals(one(dba, "SELECT temporary_tablespace FROM dba_users WHERE username = " + Sql.lit(USER))));
        ui(w::dispose);
    }

    // ------------------------------------------------------------------ Fehler

    private static void trouble(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Ein Ordner, den es nicht gibt");
        drop(DATA);   // falls ein Schritt vorher scheiterte, sonst wäre der Name belegt
        final SpaceWizard w = wizard(manager, host, DATA);
        if (!step(w, 1) || !step(w, 2)) {
            return;
        }
        if (!w.getFolderField().isEnabled()) {
            note("Oracle Managed Files: Der Ordner steht fest, nichts zu prüfen");
            return;
        }
        final String old = w.getFolderField().getText();
        ui(() -> {
            pick(w.getStartBox(), "10 MB");
            w.getFolderField().setText(old + (old.contains("/") ? "/" : "\\") + "ORADEV_P37_GIBT_ES_NICHT");
        });
        note(w.getFolderHint());
        step(w, 3);
        step(w, 4);
        ui(w::next);
        idle(w);
        StepRun.Task bad = w.getCreator().failed();
        check("Der Wizard sagt, woran es liegt: " + (bad == null ? "–" : bad.getDetail()), bad != null && bad.getDetail().contains("legt keine Ordner an"));
        ui(() -> press(w.getUndoButton()));
        idle(w);
        ui(w::back);
        ui(w::back);
        check("und führt zurück zum Plan", w.getStep() == 2 && !exists(DATA));
        ui(w::dispose);
    }

    // ------------------------------------------------------------------ Aufräumen

    private static boolean exists(String tablespace) throws SQLException {
        return !"0".equals(one(dba, "SELECT COUNT(*) FROM dba_tablespaces WHERE tablespace_name = " + Sql.lit(tablespace)));
    }

    private static void drop(String tablespace) throws SQLException {
        if (exists(tablespace)) {
            note(tablespace + " ist noch da und wird entfernt");
            String e = error(dba, "DROP TABLESPACE " + tablespace + " INCLUDING CONTENTS AND DATAFILES");
            if (!e.isEmpty()) {
                note("Von Hand entfernen: DROP TABLESPACE " + tablespace + " INCLUDING CONTENTS AND DATAFILES;  (" + e + ")");
            }
        }
    }

    private static void cleanup(boolean report) throws Exception {
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(USER)))) {
            if (!report) {
                note(USER + " ist von einem abgebrochenen Lauf übrig und wird entfernt");
            }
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
        drop(DATA);
        drop(TEMP);
        if (report) {
            check("Nichts bleibt zurück: Benutzer und beide Tablespaces", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(USER))) && !exists(DATA) && !exists(TEMP));
        }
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
