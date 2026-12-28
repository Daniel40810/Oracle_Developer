package com.dan.oradev;

import com.dan.fcombobox.FComboBox;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.space.Drive;
import com.dan.oradev.space.SpacePlan;
import com.dan.oradev.space.SpaceWizard;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.user.UserWizard;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 37, ohne Datenbank: der Wizard „Neuer Tablespace“ mit {@link FakeUserDb} – Namen, Art, Dateien
 * (mehrere, wenn eine nicht reicht), das Laufwerk mit und ohne Platz, Quota und Standard-Tablespace, die Anweisungen in
 * allen Varianten, anhalten, auslassen, wieder entfernen – und der Einbau ins Cockpit und ins Hauptfenster. Das Laufwerk ist
 * erfunden. Gegen die echte Datenbank prüft {@link Phase37Check}.
 */
public final class Phase37SmokeTest {

    private static final long GB = 1L << 30;

    private static int passed;
    private static int failed;

    private Phase37SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test37").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testDrive(home);
            testWizard();
            testFiles(home);
            testKinds();
            testTrouble();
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

    // ------------------------------------------------------------------ Laufwerk

    private static void testDrive(File home) {
        System.out.println("Laufwerk");
        Drive d = Drive.of(new File(home, "gibt/es/nicht").getPath());
        check("Freier Platz auch für einen Ordner, den es noch nicht gibt", d != null && d.getTotal() > 0 && d.getFree() <= d.getTotal() && d.getUsed() >= 0);
        check("Netzfreigaben werden nicht gefragt: Sie könnten lange nicht antworten", Drive.of("\\\\nas\\oradata\\x") == null);
        check("Gleiches Laufwerk an Buchstabe oder Freigabe erkannt", Drive.same("C:\\A\\1.DBF", "c:\\b") && !Drive.same("C:\\A", "D:\\A")
                && Drive.same("\\\\nas\\daten\\a", "\\\\NAS\\daten\\b") && !Drive.same("\\\\nas\\daten\\a", "\\\\nas\\mehr\\a") && !Drive.same("C:\\a", "\\\\nas\\daten\\a"));
        check("Größen zum Lesen: " + Drive.size(500) + ", " + Drive.size(4096) + ", " + Drive.size(36044.8) + ", " + Drive.size(2097152), Drive.size(500).equals("500 MB")
                && Drive.size(4096).equals("4 GB") && Drive.size(36044.8).equals("35,2 GB") && Drive.size(2097152).equals("2,0 TB") && Drive.size(32767).equals("32 GB"));
    }

    // ------------------------------------------------------------------ Programm drumherum

    private static ConnectionProfile profile(String name, String user, ConnectionRole role, String host) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setUser(user);
        p.setHost(host);
        p.setService("PDBORCL");
        p.setRole(role);
        p.setSavePassword(true);
        return p;
    }

    private static final class Host implements UserWizard.Host {
        final List<ConnectionProfile> profiles = new ArrayList<ConnectionProfile>();
        final List<String> log = new ArrayList<String>();
        Drive drive = new Drive("C:", 476 * GB, 35 * GB);

        Host(String dbHost) {
            profiles.add(profile("Hafen", "HAFEN", ConnectionRole.DEFAULT, dbHost));
            profiles.add(profile("System", "SYSTEM", ConnectionRole.DEFAULT, dbHost));
        }

        @Override
        public List<ConnectionProfile> profiles() { return profiles; }

        @Override
        public char[] password(Window owner, ConnectionProfile p) { return "x".toCharArray(); }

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
        public void status(String text) { log.add(text); }

        @Override
        public void created(UserCreator run, boolean claudeInfo) { }

        @Override
        public void testLogin(ConnectionProfile p, char[] pw) { }

        @Override
        public void saveConnection(ConnectionProfile p, char[] pw) { }

        @Override
        public void removeConnection(ConnectionProfile p) { }

        @Override
        public Color accent() { return new Color(0x00857A); }

        @Override
        public Drive drive(String path) { return path.toUpperCase().startsWith("C:") ? drive : null; }

        @Override
        public void toWorksheet(ConnectionProfile p, String title, String sql) { log.add("Worksheet " + p.getName() + " | " + title + "\n" + sql); }
    }

    private static void idle(final SpaceWizard w) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 1500 && calm < 4; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = w.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static void next(final SpaceWizard w) throws Exception {
        ui(w::next);
        idle(w);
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

    private static SpaceWizard wizard(final FakeUserDb db, final Host host, final String name) throws Exception {
        final SpaceWizard[] w = new SpaceWizard[1];
        ui(() -> {
            w[0] = new SpaceWizard(new ConnectionManager(db), host, null);
            w[0].getNameField().setText(name);
        });
        return w[0];
    }

    /** Ein Wizard, der bei „Dateien“ steht. */
    private static SpaceWizard atFiles(FakeUserDb db, Host host, String name) throws Exception {
        SpaceWizard w = wizard(db, host, name);
        next(w);
        next(w);
        return w;
    }

    private static String tasks(StepRun run) {
        StringBuilder sb = new StringBuilder();
        for (StepRun.Task t : run.getTasks()) {
            sb.append(t.getState()).append(' ').append(t.getLabel()).append(" | ").append(t.getDetail()).append('\n');
        }
        return sb.toString();
    }

    private static List<String> flat(List<String> sql) {
        List<String> l = new ArrayList<String>();
        for (String s : sql) {
            l.add(s.replaceAll("\\s+", " "));
        }
        return l;
    }

    private static String flat(SpaceWizard w) {
        return w.getPreview().replaceAll("--[^\n]*\n", "").replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------ Der gewöhnliche Weg

    private static void testWizard() throws Exception {
        System.out.println("Wizard: der gewöhnliche Weg");
        final FakeUserDb db = new FakeUserDb();
        db.users.put("HAFEN", "x");
        db.users.put("BOJE", "x");
        final Host host = new Host("localhost");
        final SpaceWizard w = wizard(db, host, "");
        ui(() -> check("Vorbelegt ist die DBA-Verbindung, nicht die erste: " + w.getDbaBox().getSelectedItem(), String.valueOf(w.getDbaBox().getSelectedItem()).startsWith("System")));
        for (String[] bad : new String[][] {{"", "braucht einen Namen"}, {"1hafen", "beginnt mit einem Buchstaben"}, {"hafen data", "nur A–Z"},
            {"A234567890123456789012345678901", "höchstens 30"}}) {
            ui(() -> w.getNameField().setText(bad[0]));
            next(w);
            check("Name „" + bad[0] + "“: " + w.getMessage(), w.getStep() == 0 && w.getMessage().contains(bad[1]) && db.open == 0);
        }
        ui(() -> w.getNameField().setText("users"));
        next(w);
        check("Vergebener Name: " + w.getMessage(), w.getStep() == 0 && w.getMessage().equals("Einen Tablespace USERS gibt es schon."));
        ui(() -> w.getNameField().setText("table"));
        next(w);
        check("Reserviertes Wort: " + w.getMessage(), w.getStep() == 0 && w.getMessage().contains("reserviertes Wort"));
        ui(() -> w.getNameField().setText("hafen_data"));
        next(w);
        check("Weiter zur Art, vorbelegt sind Daten ohne Bigfile", w.getStep() == 1 && w.getDataButton().isSelected() && !w.getBigBox().isSelected());
        next(w);
        check("Ordner der vorhandenen Dateien vorbelegt: " + w.getFolderField().getText(), w.getStep() == 2 && w.getFolderField().getText().equals("C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL")
                && w.getFolderHint().contains("die anderen Dateien"));
        check("Eine Datei nach dem Namen des Tablespace: " + w.getFileHint(), w.getFileHint().equals("Eine Datei: HAFEN_DATA01.DBF"));
        check("Das Laufwerk mit dem, was übrig bleibt: " + w.getDriveText(), w.getDriveText().equals("C: belegt 441 GB von 476 GB, neu 100 MB, höchstens 4 GB, dann frei 31 GB"));
        check("Die anderen dürfen mehr wachsen, als frei ist: " + w.getDriveHint(), w.getDriveHint().contains("noch 119,9 GB wachsen"));
        next(w);
        check("Benutzer ohne die von Oracle: " + w.getUserNames(), w.getStep() == 3 && w.getUserNames().equals(Arrays.asList("ALDI", "BOJE", "CTX_DEMO", "DB02", "HAFEN", "ORDX", "ORD_DEMO")));
        ui(() -> {
            click(w.getUserBox("HAFEN"));
            w.getStandardBox("HAFEN").setSelected(true);
            click(w.getUserBox("BOJE"));
            pick(w.getQuotaBox("BOJE"), "500 MB");
        });
        next(w);
        check("Noch ist nichts geschehen", w.getStep() == 4 && db.executed.isEmpty() && w.getNextButton().getText().equals("Anlegen"));
        String script = w.getPreview();
        check("Die Vorschau ist ein Skript, das der Splitter in vier Anweisungen teilt", SqlScriptSplitter.split(script).size() == 4 && script.startsWith("-- Tablespace HAFEN_DATA in PDBORCL"));
        ui(w::back);
        ui(w::back);
        next(w);
        check("Zurück und wieder vor: Häkchen und Quota bleiben", w.getUserBox("HAFEN").isSelected() && w.getStandardBox("HAFEN").isSelected() && !w.getUserBox("ALDI").isSelected()
                && "500 MB".equals(w.getQuotaBox("BOJE").getSelectedItem()));
        next(w);
        ui(() -> press(w.getWorksheetButton()));
        check("Skript ins Worksheet der DBA-Verbindung, ohne es auszuführen", host.log.size() == 1 && host.log.get(0).startsWith("Worksheet System | Tablespace HAFEN_DATA\n-- Tablespace")
                && db.executed.isEmpty() && w.getMessage().contains("erst, wenn du es ausführst"));
        next(w);
        check("Angelegt:\n" + tasks(w.getCreator()), w.isFinished() && w.getOutcome().equals("HAFEN_DATA ist angelegt.") && host.log.contains("Tablespace HAFEN_DATA angelegt"));
        check("Vier Anweisungen in dieser Reihenfolge", flat(db.executed).equals(Arrays.asList(
                "CREATE TABLESPACE HAFEN_DATA DATAFILE 'C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\HAFEN_DATA01.DBF' SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE 4G",
                "ALTER USER BOJE QUOTA 500M ON HAFEN_DATA", "ALTER USER HAFEN QUOTA UNLIMITED ON HAFEN_DATA", "ALTER USER HAFEN DEFAULT TABLESPACE HAFEN_DATA")));
        check("Der Stellvertreter lehnt gemischte Gruppenfunktionen ab wie Oracle (ORA-00937)", FakeUserDb.mixesGroups("SELECT (SELECT status FROM a WHERE b = 'X'), COUNT(*) FROM c")
                && FakeUserDb.mixesGroups("SELECT name, ROUND(SUM(b) / 2) FROM c WHERE d IN (SELECT e FROM f GROUP BY e)")
                && !FakeUserDb.mixesGroups("SELECT (SELECT COUNT(*) FROM a), (SELECT ROUND(SUM(b)) FROM c) FROM dual") && !FakeUserDb.mixesGroups("SELECT COUNT(*), ROUND(SUM(b)) FROM c")
                && !FakeUserDb.mixesGroups("SELECT owner, COUNT(*) FROM a GROUP BY owner"));
        check("Danach in der Datenbank nachgesehen", tasks(w.getCreator()).contains("DONE Nachgesehen in der Datenbank | bereit, eine Datei mit 100 MB, wächst bis 4 GB")
                && tasks(w.getCreator()).contains("DONE Platz auf dem Laufwerk | 35 GB frei auf C:"));
        ui(() -> check("Fertig: kein Zurück mehr, aber „Wieder entfernen“", w.getNextButton().getText().equals("Fertig") && !w.getBackButton().isEnabled() && w.getUndoButton().isVisible()
                && w.getUndoButton().getText().equals("Wieder entfernen")));
        db.segments = 3;
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Mit Inhalt bleibt er: " + w.getMessage(), db.tablespaces.contains("HAFEN_DATA") && w.getMessage().contains("3 Objekte") && w.isFinished());
        db.segments = 1;
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Schon eine leere Tabelle hält ihn: " + w.getMessage(), db.tablespaces.contains("HAFEN_DATA") && w.getMessage().contains("liegt schon ein Objekt")
                && w.isFinished());
        db.segments = 0;
        db.executed.clear();
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Leer geht er wieder; HAFEN bekommt USERS zurück, die Quotas verschwinden", flat(db.executed).equals(Arrays.asList("ALTER USER BOJE QUOTA 0 ON HAFEN_DATA",
                "ALTER USER HAFEN DEFAULT TABLESPACE USERS", "ALTER USER HAFEN QUOTA 0 ON HAFEN_DATA", "DROP TABLESPACE HAFEN_DATA INCLUDING CONTENTS AND DATAFILES"))
                && !db.tablespaces.contains("HAFEN_DATA") && !w.isFinished());
        ui(() -> check("Der Plan ist wieder offen: " + w.getMessage(), w.getMessage().contains("ist wieder entfernt.") && w.getBackButton().isEnabled()
                && w.getNextButton().getText().equals("Anlegen") && !w.getUndoButton().isVisible()));
        next(w);
        check("Und noch einmal angelegt", w.isFinished() && db.tablespaces.contains("HAFEN_DATA"));
        ui(w::dispose);
        for (int i = 0; i < 200 && db.open > 0; i++) {
            Thread.sleep(10);
        }
        check("Beim Schließen geht die eigene Sitzung zu", db.open == 0);
    }

    // ------------------------------------------------------------------ Dateien und Laufwerk

    private static void testFiles(File home) throws Exception {
        System.out.println("Dateien und Laufwerk");
        final FakeUserDb db = new FakeUserDb();
        final Host host = new Host("localhost");
        final SpaceWizard w = atFiles(db, host, "boje_data");
        ui(() -> pick(w.getTopBox(), "32 GB"));
        check("32 GB sind genau eine volle Datei", w.getFileHint().equals("Eine Datei: BOJE_DATA01.DBF") && w.getDriveText().endsWith("dann frei 3 GB"));
        ui(() -> pick(w.getTopBox(), "64 GB"));
        check("64 GB brauchen zwei: " + w.getFileHint(), w.getFileHint().equals("2 Dateien, weil eine höchstens 32 GB fasst: BOJE_DATA01.DBF bis BOJE_DATA02.DBF"));
        check("Mehr als frei: rot im Bild, Hinweis darunter: " + w.getDriveHint(), w.getDriveText().endsWith("dann fehlen 29 GB") && w.getDriveHint().startsWith("So groß kann er hier nicht werden"));
        next(w);
        next(w);
        check("Anlegen geht trotzdem, mit zwei Dateien: " + flat(w), w.getStep() == 4 && flat(w).equals("CREATE TABLESPACE BOJE_DATA DATAFILE"
                + " 'C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\BOJE_DATA01.DBF' SIZE 50M AUTOEXTEND ON NEXT 50M MAXSIZE 32767M,"
                + " 'C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\BOJE_DATA02.DBF' SIZE 50M AUTOEXTEND ON NEXT 50M MAXSIZE 32767M;"));
        next(w);
        check("Nachgesehen: " + tasks(w.getCreator()).replaceAll("(?s).*Nachgesehen", "Nachgesehen").trim(), tasks(w.getCreator()).contains("2 Dateien mit zusammen 100 MB, wächst bis 64 GB"));

        final SpaceWizard v = atFiles(db, host, "mole_data");
        ui(() -> click(v.getGrowBox()));
        check("Ohne Wachstum zählt nur die Anfangsgröße: " + v.getDriveText(), !v.getTopBox().isEnabled() && !v.getNextBox().isEnabled() && v.getDriveText().endsWith("neu 100 MB, dann frei 34,9 GB"));
        next(v);
        next(v);
        check("und AUTOEXTEND fehlt im Skript", flat(v).endsWith("MOLE_DATA01.DBF' SIZE 100M;"));
        ui(v::back);
        ui(v::back);
        ui(() -> {
            click(v.getGrowBox());
            pick(v.getStartBox(), "5 GB");
        });
        next(v);
        check("Anfang größer als Höchstgröße: " + v.getMessage(), v.getStep() == 2 && v.getMessage().contains("größer als die Höchstgröße"));
        host.drive = new Drive("C:", 476 * GB, 2 * GB);
        ui(() -> pick(v.getTopBox(), "16 GB"));
        next(v);
        check("Schon für den Anfang zu wenig frei: " + v.getMessage(), v.getStep() == 2 && v.getMessage().equals("Auf C: sind nur noch 2 GB frei."));
        host.drive = new Drive("C:", 4000 * GB, 3000 * GB);
        ui(() -> pick(v.getStartBox(), "1 GB"));
        check("Reichlich Platz: " + v.getDriveHint(), v.getDriveHint().contains("passt er"));
        for (String bad : new String[] {"", "oradata", "C:", "C:\\ora'cle", "C:\\a\\..\\b"}) {
            ui(() -> v.getFolderField().setText(bad));
            next(v);
            check("Ordner „" + bad + "“ abgelehnt", v.getStep() == 2 && v.getMessage().contains("vollständigen Pfad"));
        }
        ui(() -> v.getFolderField().setText("C:\\Neu\\Hier\\"));
        check("Unbekannter Ordner: " + v.getFolderHint(), v.getFolderHint().contains("sehe ich von hier aus nicht"));
        next(v);
        check("Er bleibt erlaubt; Oracle entscheidet", v.getStep() == 3);
        next(v);
        check("Schrägstrich am Ende zählt nicht", flat(v).contains("'C:\\Neu\\Hier\\MOLE_DATA01.DBF'"));
        ui(v::back);
        ui(v::back);
        File there = new File(home, "MOLE_DATA01.DBF");
        Files.write(there.toPath(), new byte[] {1});
        ui(() -> v.getFolderField().setText(home.getPath()));
        next(v);
        check("Eine vorhandene Datei fällt vorher auf: " + v.getMessage(), v.getStep() == 2 && v.getMessage().contains("gibt es schon auf der Platte"));
        db.files.add(new String[] {"ALT", "C:\\ALT\\MOLE_DATA01.DBF", "10", "10"});
        final SpaceWizard x = atFiles(db, host, "mole_data");
        ui(() -> x.getFolderField().setText("c:\\alt"));
        next(x);
        check("Eine Datei der Datenbank unter diesem Namen auch: " + x.getMessage(), x.getStep() == 2 && x.getMessage().contains("gehört schon"));

        Host far = new Host("nas");
        final SpaceWizard y = atFiles(db, far, "fern_data");
        check("Datenbank auf einem anderen Rechner: " + y.getDriveHint(), y.getDriveText().isEmpty() && !y.getGauge().isVisible() && y.getDriveHint().contains("läuft auf nas"));
        next(y);
        next(y);
        next(y);
        check("Dort entfällt der Blick aufs Laufwerk im Lauf", y.isFinished() && !tasks(y.getCreator()).contains("Laufwerk"));
    }

    // ------------------------------------------------------------------ Arten

    private static void testKinds() throws Exception {
        System.out.println("Arten");
        FakeUserDb db = new FakeUserDb();
        db.users.put("HAFEN", "x");
        Host host = new Host("localhost");
        final SpaceWizard w = wizard(db, host, "hafen_temp");
        next(w);
        ui(() -> {
            w.getTempButton().setSelected(true);
            press(w.getTempButton());
        });
        next(w);
        next(w);
        ui(() -> click(w.getUserBox("HAFEN")));
        next(w);
        check("Temporär: TEMPFILE, und der Benutzer sortiert hier: " + flat(w), flat(w).equals("CREATE TEMPORARY TABLESPACE HAFEN_TEMP TEMPFILE"
                + " 'C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\HAFEN_TEMP01.DBF' SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE 4G; ALTER USER HAFEN TEMPORARY TABLESPACE HAFEN_TEMP;"));
        next(w);
        check("angelegt", w.isFinished() && "HAFEN_TEMP".equals(db.sorts.get("HAFEN")));
        db.segments = 5;
        ui(() -> press(w.getUndoButton()));
        idle(w);
        check("Wieder entfernt; HAFEN sortiert wieder in TEMP", "TEMP".equals(db.sorts.get("HAFEN")) && !db.tablespaces.contains("HAFEN_TEMP"));

        final SpaceWizard b = wizard(db, host, "gross");
        next(b);
        ui(() -> click(b.getBigBox()));
        next(b);
        ui(() -> pick(b.getTopBox(), "256 GB"));
        check("Bigfile bleibt bei einer Datei: " + b.getFileHint(), b.getFileHint().equals("Eine Datei: GROSS01.DBF"));
        next(b);
        next(b);
        check("CREATE BIGFILE TABLESPACE bis 256G", flat(b).startsWith("CREATE BIGFILE TABLESPACE GROSS DATAFILE") && flat(b).endsWith("MAXSIZE 256G;"));

        db.bigByDefault = true;
        db.omf = true;
        final SpaceWizard o = atFiles(db, host, "omf_data");
        check("Oracle verwaltet die Dateien selbst: " + o.getFolderHint(), !o.getFolderField().isEnabled() && o.getFolderField().getText().equals("C:\\OracleDaten\\OMF")
                && o.getFileHint().equals("Eine Datei; den Namen vergibt Oracle.") && !o.getDriveText().isEmpty());
        ui(() -> pick(o.getTopBox(), "128 GB"));
        next(o);
        next(o);
        check("Ohne Dateinamen, und SMALLFILE steht dabei, wo Bigfile die Vorgabe ist: " + flat(o), flat(o).startsWith("CREATE SMALLFILE TABLESPACE OMF_DATA DATAFILE SIZE 25M AUTOEXTEND")
                && flat(o).split("SIZE 25M").length == 5);
        check("Der kurze Weg im Benutzer-Wizard benutzt denselben Kern", SpacePlan.simple("HAFEN_DATA", "D:\\x\\HAFEN_DATA01.DBF", 31).equals(
                "CREATE TABLESPACE HAFEN_DATA DATAFILE 'D:\\x\\HAFEN_DATA01.DBF' SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE 31G")
                && SpacePlan.simple("A", "", 1).equals("CREATE TABLESPACE A DATAFILE SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE 1G"));
    }

    // ------------------------------------------------------------------ Wenn etwas schiefgeht

    private static void testTrouble() throws Exception {
        System.out.println("Wenn etwas schiefgeht");
        String[][] causes = {
            {"ORA-27040: file create error, unable to create file\nOSD-04002: Datei kann nicht geöffnet werden\nO/S-Error: (OS 3) Das System kann den angegebenen Pfad nicht finden.", "Oracle legt keine Ordner an"},
            {"ORA-27040: file create error, unable to create file\nOSD-04002: Datei kann nicht geöffnet werden\nO/S-Error: (OS 5) Zugriff verweigert", "darf das Konto des Datenbank-Dienstes nicht schreiben"},
            {"ORA-27038: created file already exists\nOSD-04010: Option <create> angegeben, Datei besteht bereits", "Die Datei gibt es schon"},
            {"ORA-27044: unable to write the header block of file\nO/S-Error: (OS 112) Es steht nicht genug Speicherplatz auf dem Datenträger zur Verfügung.", "zu wenig Platz"}};
        FakeUserDb db = new FakeUserDb();
        db.users.put("HAFEN", "x");
        Host host = new Host("localhost");
        SpaceWizard first = null;
        for (String[] c : causes) {
            db.failAt = "CREATE TABLESPACE";
            db.failTimes = 1;
            db.failText = "ORA-01119: Fehler bei der Erstellung der Datenbankdatei 'C:\\X\\HAFEN_DATA01.DBF'\n" + c[0];
            final SpaceWizard w = atFiles(db, host, "hafen_data");
            next(w);
            next(w);
            next(w);
            StepRun.Task bad = w.getCreator().failed();
            check("ORA-01119 erklärt: " + (bad == null ? "–" : bad.getDetail()), bad != null && bad.getDetail().contains(c[1]) && bad.getDetail().endsWith("(ORA-01119)") && !w.isFinished());
            first = first == null ? w : first;
        }
        final SpaceWizard w = first;
        ui(() -> check("Angehalten: " + w.getOutcome(), w.getOutcome().contains("noch nicht angelegt") && w.getNextButton().getText().equals("Nochmal versuchen") && !w.getSkipButton().isVisible()
                && w.getUndoButton().isVisible() && w.getUndoButton().getText().equals("Zurück zum Plan")));
        ui(() -> press(w.getUndoButton()));
        idle(w);
        ui(w::back);
        ui(w::back);
        ui(() -> w.getFolderField().setText("C:\\OracleDaten"));
        next(w);
        ui(() -> click(w.getUserBox("HAFEN")));
        next(w);
        db.failAt = "ALTER USER HAFEN QUOTA";
        db.failText = "ORA-01031: Nicht ausreichende Berechtigungen";
        db.failTimes = 1;
        next(w);
        ui(() -> check("Mit anderem Ordner angelegt, dann an der Quota gehalten: " + w.getOutcome(), db.tablespaces.contains("HAFEN_DATA") && w.getOutcome().contains("nicht alles ist zugeteilt")
                && w.getSkipButton().isVisible() && w.getUndoButton().getText().equals("Wieder entfernen")));
        next(w);
        check("Nochmal versuchen macht an dieser Stelle weiter", w.isFinished() && flat(db.executed).stream().filter(s -> s.startsWith("CREATE TABLESPACE HAFEN_DATA")).count() == 1);

        db.failAt = "ALTER USER HAFEN QUOTA";
        db.failTimes = 9;
        final SpaceWizard s = atFiles(db, host, "mole_data");
        next(s);
        ui(() -> click(s.getUserBox("HAFEN")));
        next(s);
        next(s);
        ui(() -> press(s.getSkipButton()));
        idle(s);
        check("Oder den Schritt auslassen", s.isFinished() && tasks(s.getCreator()).contains("SKIPPED HAFEN: Quota unbegrenzt"));

        FakeUserDb root = new FakeUserDb();
        root.container = "CDB$ROOT";
        SpaceWizard r = wizard(root, host, "x_data");
        next(r);
        check("Im CDB-Root ist Schluss: " + r.getMessage(), r.getStep() == 0 && r.getMessage().contains("CDB-Root"));
        FakeUserDb poor = new FakeUserDb();
        poor.dbaViews = false;
        SpaceWizard q = wizard(poor, host, "x_data");
        next(q);
        check("Ohne DBA-Sichten auch: " + q.getMessage(), q.getStep() == 0 && q.getMessage().contains("SYSTEM oder SYS"));
        Host none = new Host("localhost");
        none.profiles.clear();
        SpaceWizard n = wizard(new FakeUserDb(), none, "x_data");
        next(n);
        check("Ohne Verbindung: " + n.getMessage(), n.getMessage().contains("Es gibt keine Verbindung"));
    }

    // ------------------------------------------------------------------ Einbau

    private static void testCockpit() throws Exception {
        System.out.println("Cockpit-Abschnitt „Speicher“");
        final List<String> calls = new ArrayList<String>();
        ui(() -> {
            CockpitView v = new CockpitView(new CockpitView.Host() {
                @Override
                public SqlRunner runner() { return null; }

                @Override
                public void toWorksheet(String title, String sql) { }

                @Override
                public void status(String text) { }

                @Override
                public void newTablespace() { calls.add("neu"); }
            });
            v.select(CockpitSection.Kind.STORAGE);
            boolean here = v.getNewTablespaceButton().isVisible();
            v.getNewTablespaceButton().doClick();
            v.select(CockpitSection.Kind.USERS);
            check("Der Knopf „Neuer Tablespace …“ steht bei „Speicher“ und nur dort", here && !v.getNewTablespaceButton().isVisible() && v.getNewUserButton().isVisible()
                    && calls.equals(Arrays.asList("neu")));
        });
    }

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
        final ProfileStore store = new ProfileStore(new File(home, "mw37-conn.properties"));
        final ConnectionProfile demo = profile("Demo", "DEMO", ConnectionRole.DEFAULT, "localhost");
        final ConnectionProfile sys = profile("System", "SYSTEM", ConnectionRole.DEFAULT, "localhost");
        store.save(demo);
        store.save(sys);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw37-set.properties")), store, new MemoryPasswordVault(), mgr);
            check("Befehl „Neuer Tablespace …“ im Menü Verbindung, ohne Tastenkonflikt", w[0].getBefehle().finde("conn.newtablespace") != null && w[0].getBefehle().tastenFehler().isEmpty());
            ConnectionsView v = w[0].getConnectionsView();
            check("Kontextmenü: am DBA ja, am eigenen Benutzer nicht", labels(v.popupFor(v.nodeAt(sys.getId()))).contains(ConnectionsView.NEW_TABLESPACE)
                    && !labels(v.popupFor(v.nodeAt(demo.getId()))).contains(ConnectionsView.NEW_TABLESPACE));
            int before = w[0].getSheets().getWorksheets().size();
            w[0].getUserHost().toWorksheet(sys, "Tablespace HAFEN_DATA", "CREATE TABLESPACE HAFEN_DATA;\n");
            check("Das Skript kommt in ein neues Worksheet und läuft dort nicht", w[0].getSheets().getWorksheets().size() == before + 1
                    && w[0].getSheets().getActive().getEditor().getText().contains("CREATE TABLESPACE HAFEN_DATA") && !w[0].getSheets().getActive().isRunning()
                    && w[0].getStatusBar().getMessage().startsWith("Tablespace HAFEN_DATA: Das Skript steht in"));
        });
        ui(() -> w[0].shutdown());
    }
}
