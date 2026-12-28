package com.dan.oradev;

import com.dan.fcombobox.FComboBox;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.space.Drive;
import com.dan.oradev.space.DropView;
import com.dan.oradev.space.GrowView;
import com.dan.oradev.space.ManageView;
import com.dan.oradev.space.ShrinkView;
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
 * Prüft Phase 38 gegen die echte Datenbank: Tablespaces verwalten, an zwei eigenen, kleinen.
 *
 * <ul>
 *   <li>Vorhandene Tablespaces: nur gelesen. Der Cockpit-Abschnitt „Speicher“ gegen unabhängige Abfragen, für jeden die
 *       Vorschau von „Platz zurückgeben“ und „Entfernen“; was tabu ist, bleibt tabu.</li>
 *   <li>{@code ORADEV_P38_DATA}: Grenze anheben, eine zweite Datei, füllen, leeren, erst ohne und dann mit geleertem Papierkorb kürzen.</li>
 *   <li>Entfernen mit Tabelle, Text-Index, Fremdschlüssel und Index von außen; ein Schlüssel-Index, den Oracle nicht losließe, hält
 *       es vorher auf. Der Benutzer zieht mit seiner Quota um.</li>
 *   <li>{@code ORADEV_P38_TEMP}: verkleinern und entfernen.</li>
 * </ul>
 *
 * <p><b>Der Lauf schreibt</b> und fragt vorher. Am Ende sind der Benutzer {@code ORADEV_P38}, beide Tablespaces und ihre Dateien
 * wieder weg; an vorhandenen ändert er nichts. Aufruf: {@code Phase38Check [DBA-Profil]}; ohne Angabe das DBA-Profil zur Datenbank
 * von DB02.</p>
 */
public final class Phase38Check {

    private static final String USER = "ORADEV_P38";
    private static final String DATA = "ORADEV_P38_DATA";
    private static final String TEMP = "ORADEV_P38_TEMP";

    private static int passed;
    private static int failed;
    private static Connection dba;

    private Phase38Check() { }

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
                + "Er legt den Benutzer " + USER + " an, dazu die Tablespaces " + DATA + "\n"
                + "(zwei Dateien, zusammen unter 200 MB) und " + TEMP + " (200 MB). Er füllt,\n"
                + "vergrößert, verkleinert und entfernt sie wieder, samt ihren Dateien.\n"
                + "Gibt es sie schon (Rest eines abgebrochenen Laufs), werden sie vorher entfernt.\n"
                + "Andere Tablespaces liest er nur.\n\nFortfahren?";
        if (JOptionPane.showConfirmDialog(null, text, "Phase 38: Tablespaces verwalten prüfen", JOptionPane.YES_NO_OPTION,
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
            existing(manager, host);
            setUp(own);
            ConnectionProfile p = profile.copy();
            p.setUser(USER);
            p.setRole(ConnectionRole.DEFAULT);
            step("Vergrößern", () -> grow(manager, host));
            step("Platz zurückgeben", () -> shrink(manager, host, p, own));
            step("Entfernen", () -> drop(manager, host, p, own));
            step("Temporär", () -> temporary(manager, host));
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

    /** Ein Teil des Laufs; scheitert er ganz, laufen die übrigen trotzdem. */
    private static void step(String name, UiTask t) {
        System.out.println(name);
        try {
            t.run();
        } catch (Exception ex) {
            check(name + " bricht ab: " + String.valueOf(ex.getMessage()).trim(), false);
        }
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

    private static void idle(final ManageView<?> v) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 24000 && calm < 6; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = v.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static void next(final ManageView<?> v) throws Exception {
        ui(() -> v.next());
        idle(v);
    }

    private static GrowView growView(final ConnectionManager m, final Host host, final String name) throws Exception {
        final GrowView[] v = new GrowView[1];
        ui(() -> v[0] = new GrowView(m, host, host.dbaProfile.getId(), name));
        next(v[0]);
        return v[0];
    }

    private static ShrinkView shrinkView(final ConnectionManager m, final Host host, final String name) throws Exception {
        final ShrinkView[] v = new ShrinkView[1];
        ui(() -> v[0] = new ShrinkView(m, host, host.dbaProfile.getId(), name));
        next(v[0]);
        return v[0];
    }

    private static DropView dropView(final ConnectionManager m, final Host host, final String name) throws Exception {
        final DropView[] v = new DropView[1];
        ui(() -> v[0] = new DropView(m, host, host.dbaProfile.getId(), name));
        next(v[0]);
        return v[0];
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

    private static String halt(StepRun r) {
        StepRun.Task bad = r == null ? null : r.failed();
        return bad == null ? "" : " – angehalten bei „" + bad.getLabel() + "“: " + bad.getDetail();
    }

    private static void tasks(StepRun r) {
        for (StepRun.Task t : r.getTasks()) {
            note(t.getState() + " " + t.getLabel() + (t.getDetail().isEmpty() ? "" : ": " + t.getDetail()));
        }
    }

    // ------------------------------------------------------------------ Vorhandene Tablespaces, nur gelesen

    private static List<String[]> all(String sql, int columns) throws SQLException {
        List<String[]> l = new ArrayList<String[]>();
        try (Statement st = dba.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String[] r = new String[columns];
                for (int i = 0; i < columns; i++) {
                    r[i] = rs.getString(i + 1);
                }
                l.add(r);
            }
        }
        return l;
    }

    private static void existing(ConnectionManager manager, Host host) throws Exception {
        System.out.println("Vorhandene Tablespaces, nur gelesen");
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.STORAGE);
        long t0 = System.currentTimeMillis();
        List<String[]> rows = all(s.getDbaSql(), s.getColumns().length);
        long ms = System.currentTimeMillis() - t0;
        double files = 0;
        double mb = 0;
        double growth = 0;
        for (String[] r : rows) {
            files += r[s.column("DATEIEN")] == null ? 0 : Double.parseDouble(r[s.column("DATEIEN")]);
            mb += r[s.column("DATEI_MB")] == null ? 0 : Double.parseDouble(r[s.column("DATEI_MB")]);
            growth += r[s.column("WACHSTUM_MB")] == null ? 0 : Double.parseDouble(r[s.column("WACHSTUM_MB")]);
        }
        check("Cockpit „Speicher“: " + rows.size() + " Tablespaces, " + Math.round(files) + " Dateien, " + Drive.size(mb) + " auf der Platte (" + ms + " ms)",
                files == Double.parseDouble(one(dba, "SELECT (SELECT COUNT(*) FROM dba_data_files) + (SELECT COUNT(*) FROM dba_temp_files) FROM dual"))
                && Math.abs(mb - Double.parseDouble(one(dba, "SELECT ((SELECT SUM(bytes) FROM dba_data_files) + (SELECT SUM(bytes) FROM dba_temp_files)) / 1048576 FROM dual"))) < rows.size());
        check("Jeder Tablespace steht im Cockpit, auch wenn er in den Messwerten fehlt", rows.size() == Integer.parseInt(one(dba, "SELECT COUNT(*) FROM dba_tablespaces")));
        for (String[] r : all("SELECT tablespace_name, contents FROM dba_tablespaces WHERE tablespace_name NOT IN (SELECT tablespace_name FROM dba_tablespace_usage_metrics)", 2)) {
            for (String[] c : rows) {
                if (c[0].equals(r[0])) {
                    note("Nicht in den Messwerten, nachgerechnet: " + c[0] + " (" + c[1] + "), belegt " + c[2] + " von höchstens " + c[3] + " MB, " + c[4] + " %");
                }
            }
        }
        note("Die Dateien dürfen zusammen noch " + Drive.size(growth) + " wachsen");
        int refused = 0;
        int shown = 0;
        double back = 0;
        String standard = one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'");
        String sort = one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_TEMP_TABLESPACE'");
        for (String[] r : all("SELECT tablespace_name, contents FROM dba_tablespaces ORDER BY tablespace_name", 2)) {
            t0 = System.currentTimeMillis();
            final ShrinkView v = shrinkView(manager, host, r[0]);
            ms = System.currentTimeMillis() - t0;
            if (!"UNDO".equals(r[1])) {
                note(r[0] + ": " + (v.isPlanShown() ? v.getSum() : "nicht gezeigt: " + v.getMessage() + v.getRefusal()) + " (" + ms + " ms)");
                if (!v.isPlanShown()) {
                    check("Vorschau „Platz zurückgeben“ für " + r[0], false);
                }
            }
            ui(v::dispose);
            final DropView d = dropView(manager, host, r[0]);
            boolean taboo = r[0].equals("SYSTEM") || r[0].equals("SYSAUX") || r[0].equals(standard) || "UNDO".equals(r[1]) || r[0].equals(sort);
            if (d.isPlanShown()) {
                shown++;
                note("    Entfernen: " + d.getPreviewText().trim().replace("\n", "\n              "));
            } else if (!d.getRefusal().isEmpty()) {
                refused++;
            } else {
                check("Vorschau „Entfernen“ für " + r[0] + ": " + d.getMessage(), false);
            }
            if (taboo && d.isPlanShown()) {
                check(r[0] + " müsste tabu sein", false);
            }
            ui(d::dispose);
        }
        check("„Entfernen“: " + refused + " sind tabu, für " + shown + " gibt es eine Vorschau", refused >= 5);
    }

    // ------------------------------------------------------------------ Eigene Tablespaces

    private static String path(String tablespace) throws SQLException {
        return one(dba, "SELECT MIN(file_name) FROM dba_data_files WHERE tablespace_name = " + Sql.lit(tablespace));
    }

    private static void setUp(char[] own) throws Exception {
        String like = path(one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'"));
        String folder = like.substring(0, Math.max(like.lastIndexOf('\\'), like.lastIndexOf('/')) + 1);
        exec(dba, "CREATE TABLESPACE " + DATA + " DATAFILE " + Sql.lit(folder + DATA + "01.DBF") + " SIZE 10M AUTOEXTEND ON NEXT 10M MAXSIZE 1G");
        exec(dba, "CREATE TEMPORARY TABLESPACE " + TEMP + " TEMPFILE " + Sql.lit(folder + TEMP + "01.DBF") + " SIZE 200M AUTOEXTEND ON NEXT 10M MAXSIZE 1G");
        exec(dba, "CREATE USER " + USER + " IDENTIFIED BY \"" + new String(own) + "\" DEFAULT TABLESPACE " + DATA + " TEMPORARY TABLESPACE " + TEMP + " QUOTA 150M ON " + DATA);
        exec(dba, "GRANT CREATE SESSION, CREATE TABLE TO " + USER);
    }

    private static List<String[]> files(String tablespace) throws SQLException {
        return all("SELECT file_name, bytes / 1048576, maxbytes / 1048576, autoextensible FROM dba_data_files WHERE tablespace_name = " + Sql.lit(tablespace) + " ORDER BY file_id", 4);
    }

    private static void grow(ConnectionManager manager, Host host) throws Exception {
        final GrowView v = growView(manager, host, DATA);
        note(v.getToday());
        note(v.getDriveText() + ". " + v.getDriveHint());
        ui(() -> pick(v.getTopBox(), "2 GB"));
        note(v.getHow());
        next(v);
        List<String[]> f = files(DATA);
        check("Grenze angehoben: " + v.getOutcome() + halt(v.getRun()), v.isFinished() && f.size() == 1 && "2048".equals(f.get(0)[2]) && "10".equals(f.get(0)[1]));
        ui(v::dispose);
        final GrowView w = growView(manager, host, DATA);
        ui(() -> pick(w.getTopBox(), "64 GB"));
        note(w.getHow());
        next(w);
        f = files(DATA);
        check("Über 32 GB kommt eine zweite Datei dazu: " + w.getOutcome() + halt(w.getRun()), w.isFinished() && f.size() == 2 && "32767".equals(f.get(0)[2]) && "100".equals(f.get(1)[1]));
        tasks(w.getRun());
        ui(w::dispose);
    }

    private static double size(String tablespace) throws SQLException {
        return Double.parseDouble(one(dba, "SELECT SUM(bytes) / 1048576 FROM dba_data_files WHERE tablespace_name = " + Sql.lit(tablespace)));
    }

    private static void shrink(ConnectionManager manager, Host host, ConnectionProfile p, char[] own) throws Exception {
        try (Connection c = manager.openPrivate(p, own.clone()).getConnection()) {
            exec(c, "CREATE TABLE ort (id NUMBER, name VARCHAR2(100))");
            exec(c, "INSERT INTO ort SELECT LEVEL, 'Boje ' || LEVEL FROM dual CONNECT BY LEVEL <= 100");
            exec(c, "CREATE TABLE fracht (id NUMBER, text VARCHAR2(4000))");
            exec(c, "INSERT INTO fracht SELECT LEVEL, RPAD('x', 3900, 'x') FROM dual CONNECT BY LEVEL <= 6000");
            c.commit();
            // liegt hinter FRACHT und hält deren Platz fest, wenn sie weg ist
            exec(c, "CREATE TABLE spaet (id NUMBER, text VARCHAR2(4000))");
            exec(c, "INSERT INTO spaet SELECT LEVEL, RPAD('x', 3900, 'x') FROM dual CONNECT BY LEVEL <= 500");
            c.commit();
            exec(c, "DROP TABLE fracht");
        }
        double before = size(DATA);
        final ShrinkView v = shrinkView(manager, host, DATA);
        note(v.getToday());
        for (String[] f : files(DATA)) {
            String leaf = f[0].substring(Math.max(f[0].lastIndexOf('\\'), f[0].lastIndexOf('/')) + 1);
            note(v.getFileText(leaf));
            note(v.getPictureText(leaf));
        }
        final boolean bin = v.getPurgeBox().isVisible();
        note(bin ? v.getPurgeBox().getText() : "Der Papierkorb ist abgeschaltet oder leer");
        next(v);
        tasks(v.getRun());
        double middle = size(DATA);
        check("Ohne den Papierkorb zu leeren: vorher " + Drive.size(before) + ", nachher " + Drive.size(middle) + ". " + v.getOutcome() + halt(v.getRun()), v.isFinished() && middle <= before);
        ui(v::dispose);
        double after = middle;
        if (bin) {
            check("FRACHT liegt noch im Papierkorb", !"0".equals(one(dba, "SELECT COUNT(*) FROM dba_recyclebin WHERE owner = " + Sql.lit(USER) + " AND original_name = 'FRACHT'")));
            final ShrinkView w = shrinkView(manager, host, DATA);
            ui(() -> click(w.getPurgeBox()));
            note(w.getSum());
            next(w);
            tasks(w.getRun());
            after = size(DATA);
            check("Mit geleertem Papierkorb: " + Drive.size(after) + ". " + w.getOutcome() + halt(w.getRun()), w.isFinished() && after <= middle);
            check("Der Papierkorb dieses Tablespace ist leer", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_recyclebin WHERE ts_name = " + Sql.lit(DATA))));
            ui(w::dispose);
        }
        check("Zusammen von " + Drive.size(before) + " auf " + Drive.size(after), after < before - 20);
        check("Die Tabellen sind noch da", "100".equals(one(dba, "SELECT COUNT(*) FROM " + USER + ".ort")) && "500".equals(one(dba, "SELECT COUNT(*) FROM " + USER + ".spaet")));
        check("Wachsen darf er wie vorher", files(DATA).size() == 2 && "YES".equals(files(DATA).get(0)[3]) && "32767".equals(files(DATA).get(0)[2]));
        final ShrinkView again = shrinkView(manager, host, DATA);
        check("Noch einmal gibt es nichts mehr: " + again.getSum(), !again.getNextButton().isEnabled());
        ui(again::dispose);
    }

    private static void drop(ConnectionManager manager, Host host, ConnectionProfile p, char[] own) throws Exception {
        String standard = one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'");
        boolean text;
        try (Connection c = manager.openPrivate(p, own.clone()).getConnection()) {
            exec(c, "ALTER TABLE ort ADD CONSTRAINT ort_pk PRIMARY KEY (id)");
            exec(c, "CREATE TABLE leer (id NUMBER) SEGMENT CREATION DEFERRED");
            exec(c, "CREATE TABLE aussen (id NUMBER, ort NUMBER REFERENCES ort (id)) SEGMENT CREATION DEFERRED TABLESPACE " + standard);
            exec(c, "CREATE INDEX aussen_ix ON aussen (ort) TABLESPACE " + DATA);
            exec(c, "ALTER TABLE aussen ADD CONSTRAINT aussen_pk PRIMARY KEY (id) USING INDEX TABLESPACE " + DATA);
            String e = error(c, "CREATE INDEX ort_text_ix ON ort (name) INDEXTYPE IS CTXSYS.CONTEXT");
            text = e.isEmpty();
            note(text ? "Mit einem Text-Index" : "Ohne Text-Index: " + e.trim());
            final DropView first = dropView(manager, host, DATA);
            check("Ein Schlüssel-Index für eine Tabelle außerhalb hält es auf", first.getPreviewText().contains("Der Index " + USER + ".AUSSEN_PK trägt einen Schlüssel"));
            ui(() -> first.getConfirmField().setText(DATA));
            check("Dann geht der Knopf nicht", !first.getNextButton().isEnabled());
            ui(first::dispose);
            exec(c, "ALTER TABLE aussen DROP CONSTRAINT aussen_pk DROP INDEX");
        }
        final DropView v = dropView(manager, host, DATA);
        String t = v.getPreviewText();
        note(t.trim().replace("\n", "\n        "));
        check("Leere Tabelle, Fremdschlüssel und Index von außen stehen in der Vorschau", t.contains("leere Tabelle") && t.contains("Fremdschlüssel von " + USER + ".AUSSEN")
                && t.contains("Index " + USER + ".AUSSEN_IX") && (!text || t.contains(USER + ".ORT_TEXT_IX")));
        ui(() -> v.getConfirmField().setText(DATA));
        List<String[]> old = files(DATA);
        next(v);
        tasks(v.getRun());
        check("Entfernt: " + v.getOutcome() + halt(v.getRun()), v.isFinished() && !exists(DATA));
        boolean gone = true;
        for (String[] f : old) {
            gone &= !UserWizard.isLocal(host.dbaProfile.getHost()) || !new File(f[0]).exists();
        }
        check("Beide Dateien sind von der Platte", gone);
        check("Der Benutzer legt jetzt in " + standard + " ab, mit seiner Quota von 150 MB", standard.equals(one(dba, "SELECT default_tablespace FROM dba_users WHERE username = " + Sql.lit(USER)))
                && "157286400".equals(one(dba, "SELECT max_bytes FROM dba_ts_quotas WHERE username = " + Sql.lit(USER) + " AND tablespace_name = " + Sql.lit(standard))));
        check("Keine Quota auf den entfernten bleibt liegen", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_ts_quotas WHERE tablespace_name = " + Sql.lit(DATA))));
        check("Die Tabelle außerhalb lebt noch, ohne Fremdschlüssel", "0".equals(one(dba, "SELECT COUNT(*) FROM dba_constraints WHERE owner = " + Sql.lit(USER)
                + " AND table_name = 'AUSSEN' AND constraint_type = 'R'")) && "1".equals(one(dba, "SELECT COUNT(*) FROM dba_tables WHERE owner = " + Sql.lit(USER) + " AND table_name = 'AUSSEN'")));
        ui(v::dispose);
    }

    private static void temporary(ConnectionManager manager, Host host) throws Exception {
        String sort = one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_TEMP_TABLESPACE'");
        final ShrinkView v = shrinkView(manager, host, TEMP);
        next(v);
        double now = Double.parseDouble(one(dba, "SELECT SUM(bytes) / 1048576 FROM dba_temp_files WHERE tablespace_name = " + Sql.lit(TEMP)));
        check("Von 200 MB auf " + Drive.size(now) + ": " + v.getOutcome() + halt(v.getRun()), v.isFinished() && now < 120);
        ui(v::dispose);
        final DropView d = dropView(manager, host, TEMP);
        ui(() -> d.getConfirmField().setText(TEMP));
        next(d);
        tasks(d.getRun());
        check("Entfernt, " + USER + " sortiert wieder in " + sort + halt(d.getRun()), d.isFinished() && !exists(TEMP)
                && sort.equals(one(dba, "SELECT temporary_tablespace FROM dba_users WHERE username = " + Sql.lit(USER))));
        ui(d::dispose);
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
