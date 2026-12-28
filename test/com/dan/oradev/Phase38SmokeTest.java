package com.dan.oradev;

import com.dan.fcombobox.FComboBox;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.space.Drive;
import com.dan.oradev.space.DropView;
import com.dan.oradev.space.GrowView;
import com.dan.oradev.space.ManageView;
import com.dan.oradev.space.ShrinkView;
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
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 38, ohne Datenbank: Tablespaces verwalten mit {@link FakeUserDb} – „Vergrößern“ (Grenze anheben, weitere
 * Dateien, Bigfile, temporär, Oracle Managed Files, volle Platte), „Platz zurückgeben“ (letztes Stück, Papierkorb, Luft, ein
 * Objekt, das dazwischenkommt), „Tablespace entfernen“ (Vorschau, was Oracle ablehnt, Umzug der Benutzer, Bestätigung) – und der
 * Einbau ins Cockpit. Das Laufwerk ist erfunden. Gegen die echte Datenbank prüft {@link Phase38Check}.
 */
public final class Phase38SmokeTest {

    private static final long GB = 1L << 30;
    private static final String DIR = FakeUserDb.ORADATA;

    private static int passed;
    private static int failed;

    private Phase38SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test38").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testGrow();
            testGrowKinds();
            testGrowTrouble();
            testShrink();
            testShrinkKinds();
            testDropRefused();
            testDrop();
            testDropTemp();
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

    private static void idle(final ManageView<?> v) throws Exception {
        final boolean[] busy = new boolean[1];
        int calm = 0;
        for (int i = 0; i < 1500 && calm < 4; i++) {
            Thread.sleep(10);
            ui(() -> busy[0] = v.isBusy());
            calm = busy[0] ? 0 : calm + 1;
        }
    }

    private static void next(final ManageView<?> v) throws Exception {
        ui(() -> v.next());
        idle(v);
    }

    private static GrowView grow(final FakeUserDb db, final Host host, final String name) throws Exception {
        final GrowView[] v = new GrowView[1];
        ui(() -> v[0] = new GrowView(new ConnectionManager(db), host, null, name));
        next(v[0]);
        return v[0];
    }

    private static ShrinkView shrink(final FakeUserDb db, final Host host, final String name) throws Exception {
        final ShrinkView[] v = new ShrinkView[1];
        ui(() -> v[0] = new ShrinkView(new ConnectionManager(db), host, null, name));
        next(v[0]);
        return v[0];
    }

    private static DropView drop(final FakeUserDb db, final Host host, final String name) throws Exception {
        final DropView[] v = new DropView[1];
        ui(() -> v[0] = new DropView(new ConnectionManager(db), host, null, name));
        next(v[0]);
        return v[0];
    }

    private static List<String> items(FComboBox b) {
        List<String> l = new ArrayList<String>();
        for (int i = 0; i < b.getItemCount(); i++) {
            l.add(String.valueOf(b.getItemAt(i)));
        }
        return l;
    }

    private static String flat(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------ Vergrößern

    private static void testGrow() throws Exception {
        System.out.println("Vergrößern: Grenze anheben und Dateien dazu");
        FakeUserDb db = new FakeUserDb();
        db.free.put("ORD_DEMO_DATA", "224");
        Host host = new Host("localhost");
        final GrowView v = grow(db, host, "ORD_DEMO_DATA");
        check("Der Stand: " + v.getToday(), v.isPlanShown() && v.getToday().equals("512 MB auf der Platte, davon belegt 288 MB. Darf bis 4 GB wachsen, in einer Datei."));
        check("Zur Wahl stehen die nächsten Größen über der heutigen: " + items(v.getTopBox()), items(v.getTopBox()).equals(Arrays.asList("8 GB", "16 GB", "32 GB", "64 GB", "96 GB")));
        check("Unter 32 GB reicht die vorhandene Datei: " + v.getHow(), v.getHow().equals("ORD_DEMO_DATA01.DBF darf bis 8 GB.")
                && flat(v.getPreview()).equals("ALTER DATABASE DATAFILE '" + DIR + "ORD_DEMO_DATA01.DBF' AUTOEXTEND ON NEXT 50M MAXSIZE 8G;"));
        check("Das Laufwerk: " + v.getDriveText(), v.getDriveText().equals("C: belegt 441 GB von 476 GB, wächst um bis zu 7,5 GB, dann frei 27,5 GB")
                && v.getDriveHint().contains("dürfen zusammen noch") && v.getDriveHint().contains("vorher voll"));
        ui(() -> pick(v.getTopBox(), "96 GB"));
        check("96 GB: erst die Datei bis an ihre Grenze, dann zwei neue: " + v.getHow(),
                v.getHow().equals("ORD_DEMO_DATA01.DBF darf bis 32 GB. 2 weitere Dateien kommen dazu: ORD_DEMO_DATA02.DBF bis ORD_DEMO_DATA03.DBF.")
                && v.getDriveHint().startsWith("So groß kann er hier nicht werden") && v.getNextButton().isEnabled());
        ui(() -> {
            pick(v.getTopBox(), "64 GB");
            pick(v.getNextBox(), "500 MB");
            press(v.getWorksheetButton());
        });
        check("Als Skript ins Worksheet, ohne etwas auszuführen", db.executed.isEmpty() && host.log.get(host.log.size() - 1).startsWith("Worksheet System | ORD_DEMO_DATA Vergrößern")
                && SqlScriptSplitter.split(host.log.get(host.log.size() - 1).substring(host.log.get(host.log.size() - 1).indexOf('\n') + 1)).size() == 2);
        next(v);
        check("Zwei Anweisungen, Wort für Wort: " + flat(db.executed), v.isFinished() && flat(db.executed).equals(Arrays.asList(
                "ALTER DATABASE DATAFILE '" + DIR + "ORD_DEMO_DATA01.DBF' AUTOEXTEND ON NEXT 500M MAXSIZE 32767M",
                "ALTER TABLESPACE ORD_DEMO_DATA ADD DATAFILE '" + DIR + "ORD_DEMO_DATA02.DBF' SIZE 100M AUTOEXTEND ON NEXT 500M MAXSIZE 32767M")));
        check("Danach in der Datenbank nachgesehen: " + v.getOutcome(), v.getOutcome().equals("ORD_DEMO_DATA darf jetzt bis 64 GB wachsen, in 2 Dateien.")
                && tasks(v.getRun()).contains("DONE Platz auf dem Laufwerk | 35 GB frei auf C:") && tasks(v.getRun()).contains("DONE Nachgesehen in der Datenbank | 2 Dateien, höchstens 64 GB"));
        ui(v::dispose);
    }

    private static void testGrowKinds() throws Exception {
        System.out.println("Vergrößern: volle Datei, Bigfile, temporär, ohne Wachstum, Oracle Managed Files");
        Host host = new Host("localhost");
        FakeUserDb db = new FakeUserDb();
        GrowView v = grow(db, host, "USERS");
        check("Eine Datei mit 32 GB ist am Ende, der Dialog schlägt gleich eine weitere vor: " + v.getHow(), items(v.getTopBox()).get(0).equals("64 GB")
                && v.getHow().equals("Die Datei ist mit 32 GB am Ende. Eine weitere Datei kommt dazu: USERS02.DBF."));
        ui(v::dispose);
        db.files.add(new String[] {"SYSAUX", DIR + "USERS02.DBF", "10", "10"});
        v = grow(db, host, "USERS");
        check("Einen vergebenen Dateinamen überspringt er: " + v.getHow(), v.getHow().contains("USERS03.DBF"));
        ui(v::dispose);

        FakeUserDb big = new FakeUserDb();
        big.bigfiles.add("USERS");
        v = grow(big, host, "USERS");
        check("Bigfile: immer dieselbe Datei, auch über 32 GB: " + v.getHow(), v.getHow().equals("USERS01.DBF darf bis 64 GB.") && v.getToday().contains("(Bigfile)")
                && v.getPreview().contains("MAXSIZE 64G"));
        ui(v::dispose);

        FakeUserDb temp = new FakeUserDb();
        temp.files.get(3)[3] = "128";
        v = grow(temp, host, "TEMP");
        check("Temporär und bisher ohne Wachstum: TEMPFILE, und es wird eingeschaltet: " + v.getHow(), v.getHow().equals("TEMP01.DBF wächst künftig von selbst, bis 1 GB.")
                && flat(v.getPreview()).equals("ALTER DATABASE TEMPFILE '" + DIR + "TEMP01.DBF' AUTOEXTEND ON NEXT 50M MAXSIZE 1G;"));
        next(v);
        check("ausgeführt: " + v.getOutcome(), v.getOutcome().equals("TEMP darf jetzt bis 1 GB wachsen, in einer Datei."));
        ui(v::dispose);

        FakeUserDb omf = new FakeUserDb();
        omf.omf = true;
        v = grow(omf, host, "USERS");
        check("Oracle Managed Files: neue Datei ohne Namen: " + flat(v.getPreview()), v.getHow().endsWith("Eine weitere Datei kommt dazu.")
                && flat(v.getPreview()).equals("ALTER TABLESPACE USERS ADD DATAFILE SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE 32767M;"));
        ui(v::dispose);

        Host away = new Host("db.example.org");
        v = grow(new FakeUserDb(), away, "ORD_DEMO_DATA");
        check("Datenbank auf einem anderen Rechner: kein Laufwerk, aber es geht: " + v.getDriveHint(), v.getDriveText().isEmpty() && v.getDriveHint().contains("db.example.org")
                && v.getNextButton().isEnabled());
        ui(v::dispose);
    }

    private static void testGrowTrouble() throws Exception {
        System.out.println("Vergrößern: wenn etwas nicht geht");
        Host host = new Host("localhost");
        FakeUserDb db = new FakeUserDb();
        db.failAt = "ALTER TABLESPACE USERS ADD";
        db.failText = "ORA-01119: Fehler bei der Erstellung der Datenbankdatei\nORA-27040: Dateierstellung-Fehler\nOSD-04002: Datei kann nicht geöffnet werden\nO/S-Error: (OS 5) Zugriff verweigert";
        final GrowView v = grow(db, host, "USERS");
        next(v);
        check("Kein Schreibrecht: Der Lauf hält an und nennt den Grund: " + v.getRun().failed().getDetail(), v.getRun().failed().getDetail().contains("nicht schreiben") && !v.isFinished()
                && v.getOutcome().startsWith("Angehalten.") && v.getBackButton().isVisible());
        next(v);
        check("Nochmal versuchen führt zu Ende", v.isFinished() && db.files.size() == 6);
        ui(v::dispose);

        host.drive = new Drive("C:", 476 * GB, 50L << 20);
        GrowView full = grow(new FakeUserDb(), host, "USERS");
        next(full);
        check("Volle Platte: gar nicht erst versucht: " + full.getRun().failed().getDetail(), full.getRun().failed().getDetail().equals("Auf C: sind nur noch 50 MB frei."));
        ui(() -> press(full.getBackButton()));
        idle(full);
        check("„Zurück“ liest neu und zeigt wieder die Auswahl", full.isPlanShown() && full.getRun() == null);
        ui(full::dispose);

        FakeUserDb off = new FakeUserDb();
        off.states.put("USERS", "OFFLINE");
        GrowView o = grow(off, host, "USERS");
        check("Offline: " + o.getRefusal(), o.getRefusal().contains("nicht online") && !o.getNextButton().isEnabled() && !o.isPlanShown());
        GrowView gone = grow(new FakeUserDb(), host, "WEG_DATA");
        check("Inzwischen entfernt: " + gone.getMessage(), gone.getMessage().contains("gibt es in dieser Datenbank nicht"));
        FakeUserDb poor = new FakeUserDb();
        poor.dbaViews = false;
        GrowView p = grow(poor, host, "USERS");
        check("Ohne DBA-Sichten: " + p.getMessage(), p.getMessage().contains("SYSTEM oder SYS"));
    }

    // ------------------------------------------------------------------ Platz zurückgeben

    private static long blocks(int mb) {
        return mb * 128L;
    }

    private static void extent(FakeUserDb db, String file, int atMb, int mb, String owner, String name, String type) {
        db.extents.add(new String[] {DIR + file, Long.toString(blocks(atMb) + 1), Long.toString(blocks(mb)), owner, name, type});
    }

    private static boolean painted(JComponent c) {
        c.setSize(700, 52);
        BufferedImage i = new BufferedImage(700, 52, BufferedImage.TYPE_INT_RGB);
        c.paint(i.createGraphics());
        int colors = 0;
        int last = -1;
        for (int x = 0; x < 700; x++) {
            colors += i.getRGB(x, 12) != last ? 1 : 0;
            last = i.getRGB(x, 12);
        }
        return colors > 10;
    }

    private static void testShrink() throws Exception {
        System.out.println("Platz zurückgeben");
        FakeUserDb db = new FakeUserDb();
        db.free.put("USERS", "3960");
        extent(db, "USERS01.DBF", 1, 3000, "ALDI", "FOTOS", "LOBSEGMENT");
        extent(db, "USERS01.DBF", 4000, 2000, "ALDI", "WEGE", "TABLE");
        extent(db, "USERS01.DBF", 7000, 500, "ALDI", "BIN$k3x==$0", "TABLE");
        Host host = new Host("localhost");
        final ShrinkView v = shrink(db, host, "USERS");
        check("Bis zum letzten Stück, mit Vorbehalt: " + v.getFileText("USERS01.DBF"), v.getFileText("USERS01.DBF").equals(
                "Ganz hinten liegt ALDI.WEGE (Tabelle). Von 8,8 GB bleiben 5,9 GB, wenn weiter hinten nichts aus dem Papierkorb liegt.")
                && v.getSum().equals("Bis zu 2,9 GB gehen an die Festplatte zurück."));
        check("Das Bild kennt belegt, frei und das Ende: " + v.getPictureText("USERS01.DBF"),
                v.getPictureText("USERS01.DBF").equals("USERS01.DBF: belegt 4,9 GB, frei und bleibt 1 GB, wird frei 2,9 GB") && painted(v.getPicture("USERS01.DBF")));
        check("Der Papierkorb ist ein eigenes Häkchen, nicht vorbelegt: " + v.getPurgeBox().getText(), v.getPurgeBox().isVisible() && !v.getPurgeBox().isSelected()
                && v.getPurgeBox().getText().startsWith("Vorher den Papierkorb leeren: ein gelöschtes Objekt, 500 MB."));
        ui(() -> click(v.getPurgeBox()));
        check("Mit Leeren ohne Vorbehalt: " + v.getFileText("USERS01.DBF"), v.getFileText("USERS01.DBF").equals("Ganz hinten liegt ALDI.WEGE (Tabelle). Von 8,8 GB bleiben 5,9 GB."));
        ui(() -> pick(v.getReserveBox(), "500 MB"));
        check("Luft am Ende: " + v.getSum(), v.getSum().equals("2,4 GB gehen an die Festplatte zurück."));
        ui(() -> press(v.getWorksheetButton()));
        check("Skript: " + flat(host.log.get(host.log.size() - 1)), flat(host.log.get(host.log.size() - 1)).endsWith("PURGE TABLESPACE USERS; ALTER DATABASE DATAFILE '" + DIR + "USERS01.DBF' RESIZE 6500M;")
                && db.executed.isEmpty());
        next(v);
        check("Erst der Papierkorb, dann messen, dann kürzen: " + db.executed, v.isFinished() && db.executed.equals(Arrays.asList("PURGE TABLESPACE USERS",
                "ALTER DATABASE DATAFILE '" + DIR + "USERS01.DBF' RESIZE 6500M")) && tasks(v.getRun()).contains("DONE USERS01.DBF | von 8,8 GB auf 6,3 GB"));
        check("Ergebnis: " + v.getOutcome(), v.getOutcome().equals("2,4 GB sind wieder frei."));
        ui(v::dispose);

        // ohne Leeren: Oracle sagt nicht, wo der Papierkorb liegt, der Lauf tastet sich heran
        final FakeUserDb bin = new FakeUserDb();
        extent(bin, "USERS01.DBF", 1, 100, "ALDI", "WEGE", "TABLE");
        extent(bin, "USERS01.DBF", 7000, 500, "ALDI", "BIN$k3x==$0", "TABLE");
        ShrinkView k = shrink(bin, host, "USERS");
        next(k);
        int size = Integer.parseInt(bin.files.get(4)[2]);
        check("Papierkorb im Weg und nicht geleert: gekürzt bis kurz dahinter, auf " + size + " MB in " + bin.executed.size() + " Versuchen", k.isFinished() && size >= 7500 && size <= 7510
                && bin.executed.size() < 16 && !bin.executed.toString().contains("PURGE") && tasks(k.getRun()).contains("davor liegt etwas aus dem Papierkorb") && k.getOutcome().equals("1,4 GB sind wieder frei."));
        ui(k::dispose);
        FakeUserDb tight = new FakeUserDb();
        extent(tight, "USERS01.DBF", 1, 100, "ALDI", "WEGE", "TABLE");
        extent(tight, "USERS01.DBF", 8950, 10, "ALDI", "BIN$k3x==$0", "TABLE");
        ShrinkView g = shrink(tight, host, "USERS");
        next(g);
        check("Liegt er ganz am Ende, bleibt die Datei, ohne Fehler: " + g.getOutcome(), g.isFinished() && g.getOutcome().equals("Es ist nichts frei geworden.") && tight.files.get(4)[2].equals("8960")
                && tasks(g.getRun()).contains("bleibt; am Ende liegt etwas aus dem Papierkorb"));
        ui(g::dispose);

        // zwischen Ansehen und Kürzen legt jemand hinten etwas an
        final FakeUserDb busy = new FakeUserDb();
        extent(busy, "USERS01.DBF", 1, 100, "ALDI", "WEGE", "TABLE");
        final ShrinkView b = shrink(busy, host, "USERS");
        extent(busy, "USERS01.DBF", 8000, 10, "DB02", "NEU", "INDEX");
        next(b);
        check("Kommt vor dem Lauf etwas dazu, kürzt er nur bis dahin: " + busy.executed, b.isFinished() && busy.executed.toString().contains("RESIZE 8010M"));
        ui(b::dispose);
        FakeUserDb race = new FakeUserDb();
        extent(race, "USERS01.DBF", 1, 100, "ALDI", "WEGE", "TABLE");
        race.failAt = "ALTER DATABASE DATAFILE";
        race.failText = "ORA-03297: Datei enthält benutzte Daten über den angeforderten RESIZE-Wert hinaus";
        ShrinkView r = shrink(race, host, "USERS");
        next(r);
        check("ORA-03297 mitten im Lauf erklärt er: " + r.getRun().failed().getDetail(), r.getRun().failed().getDetail().startsWith("Inzwischen liegt weiter hinten wieder etwas."));
        extent(race, "USERS01.DBF", 600, 10, "ALDI", "NACHZUEGLER", "TABLE");
        next(r);
        check("und misst beim nächsten Versuch neu: " + race.executed, r.isFinished() && race.executed.toString().contains("RESIZE 610M"));
        ui(r::dispose);
    }

    private static void testShrinkKinds() throws Exception {
        System.out.println("Platz zurückgeben: mehrere Dateien, leer, temporär, Undo");
        Host host = new Host("localhost");
        FakeUserDb db = new FakeUserDb();
        db.files.add(new String[] {"USERS", DIR + "USERS02.DBF", "2048", "32767"});
        extent(db, "USERS01.DBF", 8950, 10, "ALDI", "WEGE_PK", "INDEX PARTITION");
        final ShrinkView v = shrink(db, host, "USERS");
        check("Voll bis hinten: kein Häkchen, aber der Grund: " + v.getFileText("USERS01.DBF"), !v.getFileBox("USERS01.DBF").isEnabled() && !v.getFileBox("USERS01.DBF").isSelected()
                && v.getFileText("USERS01.DBF").equals("Ganz hinten liegt ALDI.WEGE_PK (Index). Hier gibt es am Ende nichts zurückzugeben."));
        check("Eine leere Datei geht bis auf den Rest: " + v.getFileText("USERS02.DBF"), v.getFileText("USERS02.DBF").equals("Darin liegt nichts. Von 2 GB bleiben 5 MB.") && !v.getPurgeBox().isVisible());
        ui(() -> click(v.getFileBox("USERS02.DBF")));
        check("Ohne Auswahl geht es nicht los: " + v.getSum(), !v.getNextButton().isEnabled() && v.getSum().equals("Zurzeit gibt es nichts zurückzugeben."));
        ui(() -> click(v.getFileBox("USERS02.DBF")));
        next(v);
        check("Nur die gewählte Datei: " + db.executed, db.executed.equals(Arrays.asList("ALTER DATABASE DATAFILE '" + DIR + "USERS02.DBF' RESIZE 5M")));
        ui(v::dispose);

        FakeUserDb temp = new FakeUserDb();
        temp.files.get(3)[2] = "9000";
        final ShrinkView t = shrink(temp, host, "TEMP");
        check("Temporär: keine Dateien zur Wahl, nur, was er behält: " + items(t.getReserveBox()), items(t.getReserveBox()).equals(Arrays.asList("100 MB", "500 MB", "1 GB", "5 GB"))
                && t.getSum().startsWith("Wie viel frei wird") && t.getNextButton().isEnabled());
        ui(() -> pick(t.getReserveBox(), "500 MB"));
        next(t);
        check("SHRINK SPACE KEEP: " + t.getOutcome(), temp.executed.equals(Arrays.asList("ALTER TABLESPACE TEMP SHRINK SPACE KEEP 500M")) && t.getOutcome().equals("8,3 GB sind wieder frei."));
        ui(t::dispose);
        ShrinkView u = shrink(new FakeUserDb(), host, "UNDOTBS1");
        check("Undo bleibt in Ruhe: " + u.getRefusal(), u.getRefusal().contains("Undo-Tablespace"));
    }

    // ------------------------------------------------------------------ Entfernen

    private static void testDropRefused() throws Exception {
        System.out.println("Entfernen: was bleibt und was Oracle ablehnt");
        Host host = new Host("localhost");
        String[][] taboo = {{"SYSTEM", "gehört zur Datenbank"}, {"SYSAUX", "gehört zur Datenbank"}, {"UNDOTBS1", "Undo-Tablespace"}, {"USERS", "Standard-Tablespace"}, {"TEMP", "temporäre Standard-Tablespace"}};
        boolean all = true;
        for (String[] t : taboo) {
            DropView v = drop(new FakeUserDb(), host, t[0]);
            all &= v.getRefusal().contains(t[1]) && !v.isPlanShown() && !v.getNextButton().isEnabled();
        }
        check("SYSTEM, SYSAUX, Undo und beide Standard-Tablespaces sind tabu", all);

        FakeUserDb db = new FakeUserDb();
        db.segments = 3;
        db.shares.add(new String[] {"ORD_DEMO", "TABLE", "3", "120"});
        db.outsideIndexes.add(new String[] {"ALDI.WEGE_PK", "ALDI.WEGE", "1"});
        db.outsideLobs.add(new String[] {"ALDI.FOTOS", "BILD"});
        db.splitTables.add(new String[] {"ALDI.MESSUNG"});
        final DropView v = drop(db, host, "ORD_DEMO_DATA");
        String text = v.getPreviewText();
        check("Woran Oracle scheiterte, steht vorher da, mit der Abhilfe", text.contains("So geht es noch nicht\n") && text.contains("Der Index ALDI.WEGE_PK trägt einen Schlüssel von ALDI.WEGE")
                && text.contains("ALTER TABLE ALDI.FOTOS MOVE LOB (BILD)") && text.contains("Von der Tabelle ALDI.MESSUNG liegt nur ein Teil"));
        ui(() -> v.getConfirmField().setText("ORD_DEMO_DATA"));
        check("Dann hilft auch der eingetippte Name nicht", !v.getNextButton().isEnabled() && !v.getWorksheetButton().isEnabled());
        next(v);
        check("und nichts wird ausgeführt", db.executed.isEmpty() && v.getRun() == null);
        ui(v::dispose);
    }

    private static void testDrop() throws Exception {
        System.out.println("Entfernen");
        Host host = new Host("localhost");
        final FakeUserDb db = new FakeUserDb();
        db.tablespaces.add("HAFEN_DATA");
        db.files.add(new String[] {"HAFEN_DATA", DIR + "HAFEN_DATA01.DBF", "512", "4096"});
        db.homes.put("CTX_DEMO", "HAFEN_DATA");
        db.homes.put("ALDI", "HAFEN_DATA");
        db.homes.put("DB02", "HAFEN_DATA");
        db.quotas.add(new String[] {"CTX_DEMO", "HAFEN_DATA", "524288000"});
        db.quotas.add(new String[] {"DB02", "HAFEN_DATA", "-1"});
        db.quotas.add(new String[] {"DB02", "USERS", "1048576"});
        db.segments = 15;
        db.shares.add(new String[] {"CTX_DEMO", "TABLE", "4", "200"});
        db.shares.add(new String[] {"CTX_DEMO", "INDEX", "1", "8"});
        db.shares.add(new String[] {"DB02", "TABLE", "1", "1"});
        db.empties.add(new String[] {"ORDX", "2"});
        db.foreignKeys.add(new String[] {"ALDI.TOUR", "CTX_DEMO.ORT"});
        db.outsideIndexes.add(new String[] {"CTX_DEMO.TOUR_IX", "ALDI.TOUR", "0"});
        db.domains.add(new String[] {"CTX_DEMO", "ORT_TEXT_IX", "CONTEXT", "CTX_DEMO.ORT", "I"});
        db.domains.add(new String[] {"ALDI", "TOUR_SX", "SPATIAL_INDEX_V2", "ALDI.TOUR", "A"});
        final DropView v = drop(db, host, "HAFEN_DATA");
        String text = v.getPreviewText();
        check("Je Besitzer, was verschwindet, auch leere Tabellen:\n" + text, text.contains("Von CTX_DEMO: 4 Tabellen, 1 Index (208 MB)\n") && text.contains("Von DB02: 1 Tabelle (1 MB)\n")
                && text.contains("Von ORDX: 2 leere Tabellen\n"));
        check("Was von außen abhängt: Fremdschlüssel, Index, Text- und räumlicher Index", text.contains("Fremdschlüssel von ALDI.TOUR auf CTX_DEMO.ORT. Er fällt weg")
                && text.contains("Index CTX_DEMO.TOUR_IX auf ALDI.TOUR. Er verschwindet") && text.contains("ALDI.TOUR_SX auf ALDI.TOUR. Die Tabelle bleibt, aber ohne diesen Index"));
        check("Wer hier neue Tabellen ablegt und wohin er umzieht, der Standard zuerst: " + items(v.getTargetBox()), text.contains("ALDI, CTX_DEMO, DB02\n")
                && items(v.getTargetBox()).equals(Arrays.asList("USERS", "ORD_DEMO_DATA")));
        check("Ohne Bestätigung geht es nicht los, ein Skript schon", !v.getNextButton().isEnabled() && v.getWorksheetButton().isEnabled());
        ui(() -> v.getConfirmField().setText("hafen_dat"));
        boolean wrong = v.getNextButton().isEnabled();
        ui(() -> v.getConfirmField().setText("hafen_data"));
        check("Erst der ganze Name schaltet den Knopf frei, groß oder klein", !wrong && v.getNextButton().isEnabled() && v.getNextButton().getText().equals("Endgültig entfernen"));
        db.segments = 17;
        next(v);
        check("Liegt inzwischen mehr darin, hält er vor der ersten Änderung an: " + v.getRun().failed().getDetail(), db.executed.isEmpty()
                && v.getRun().failed().getDetail().startsWith("Inzwischen liegen 2 Objekte mehr darin.") && v.getOutcome().endsWith("ist noch da.") && !v.getSkipButton().isVisible());
        ui(() -> press(v.getBackButton()));
        idle(v);
        check("„Zurück“ liest neu, und der Name ist noch einmal einzutippen", v.isPlanShown() && v.getConfirmField().getText().isEmpty() && !v.getNextButton().isEnabled());
        ui(() -> v.getConfirmField().setText("HAFEN_DATA"));
        next(v);
        check("Die Anweisungen in dieser Reihenfolge: " + db.executed, v.isFinished() && db.executed.equals(Arrays.asList("DROP INDEX CTX_DEMO.ORT_TEXT_IX FORCE", "DROP INDEX ALDI.TOUR_SX FORCE",
                "DROP TABLESPACE HAFEN_DATA DROP QUOTA INCLUDING CONTENTS AND DATAFILES CASCADE CONSTRAINTS", "ALTER USER ALDI DEFAULT TABLESPACE USERS",
                "ALTER USER CTX_DEMO DEFAULT TABLESPACE USERS QUOTA 500M ON USERS", "ALTER USER DB02 DEFAULT TABLESPACE USERS")));
        check("Nur wer sonst nichts ablegen dürfte, nimmt seine Quota mit", tasks(v.getRun()).contains("DONE CTX_DEMO legt künftig in USERS ab | mit derselben Quota")
                && tasks(v.getRun()).contains("DONE DB02 legt künftig in USERS ab | \n") && tasks(v.getRun()).contains("DONE Die Dateien sind von der Platte"));
        check("Fertig: " + v.getOutcome(), v.getOutcome().equals("HAFEN_DATA ist entfernt.") && !v.getBackButton().isVisible() && host.log.contains("HAFEN_DATA ist entfernt."));
        ui(v::dispose);

        final FakeUserDb rest = new FakeUserDb();
        rest.tablespaces.add("ALT_DATA");
        rest.files.add(new String[] {"ALT_DATA", DIR + "ALT_DATA01.DBF", "100", "1024"});
        rest.segments = 2;
        extent(rest, "ALT_DATA01.DBF", 1, 2, "ALDI", "BIN$k3x==$0", "TABLE");
        DropView z = drop(rest, host, "ALT_DATA");
        check("Nur noch Gelöschtes darin: Es steht als Papierkorb da, nicht als Eigentum: " + z.getPreviewText().split("\n")[3], z.getPreviewText().contains(
                "Im Papierkorb: ein gelöschtes Objekt (2 MB). Danach ist nichts davon zurückzuholen.") && !z.getPreviewText().contains("Von ALDI"));
        ui(z::dispose);

        final FakeUserDb own = new FakeUserDb();
        own.tablespaces.add("BOJE_DATA");
        own.files.add(new String[] {"BOJE_DATA", DIR + "BOJE_DATA01.DBF", "100", "1024"});
        own.homes.put("ORDX", "BOJE_DATA");
        own.segments = 1;
        own.shares.add(new String[] {"ORDX", "TABLE", "1", "1"});
        own.failAt = "ALTER USER ORDX";
        final DropView o = drop(own, host, "BOJE_DATA");
        check("Gehört alles einem Benutzer, weist er auf „Benutzer entfernen“ hin", o.getPreviewText().contains("Alles gehört ORDX. Soll auch der Benutzer weg"));
        ui(() -> o.getConfirmField().setText("BOJE_DATA"));
        next(o);
        check("Scheitert das Aufräumen danach, gibt es kein Zurück mehr, nur Auslassen: " + o.getOutcome(), o.getOutcome().contains("ist weg, das Aufräumen ist noch nicht fertig")
                && !o.getBackButton().isVisible() && o.getSkipButton().isVisible());
        ui(() -> press(o.getSkipButton()));
        idle(o);
        check("Ausgelassen und fertig", o.isFinished());
        ui(o::dispose);
    }

    private static void testDropTemp() throws Exception {
        System.out.println("Entfernen: temporär");
        Host host = new Host("localhost");
        final FakeUserDb db = new FakeUserDb();
        db.tablespaces.add("HAFEN_TEMP");
        db.files.add(new String[] {"HAFEN_TEMP", DIR + "HAFEN_TEMP01.DBF", "500", "4096"});
        db.sorts.put("ALDI", "HAFEN_TEMP");
        db.sorting = 2;
        final DropView v = drop(db, host, "HAFEN_TEMP");
        check("Nur der Platz geht; ALDI sortiert künftig in TEMP", v.getPreviewText().contains("Nur der Platz") && v.getPreviewText().contains("Diese Benutzer sortieren hier\nALDI\n")
                && items(v.getTargetBox()).equals(Arrays.asList("TEMP")));
        ui(() -> v.getConfirmField().setText("HAFEN_TEMP"));
        next(v);
        check("Sortiert noch jemand, wartet er nicht stumm: " + v.getRun().failed().getDetail(), v.getRun().failed().getDetail().startsWith("Gerade benutzen ihn noch 2 Sortierungen") && db.executed.isEmpty());
        db.sorting = 0;
        next(v);
        check("Danach geht es: " + db.executed, v.isFinished() && db.executed.equals(Arrays.asList("DROP TABLESPACE HAFEN_TEMP INCLUDING CONTENTS AND DATAFILES", "ALTER USER ALDI TEMPORARY TABLESPACE TEMP")));
        ui(v::dispose);
    }

    // ------------------------------------------------------------------ Einbau

    private static void testCockpit() throws Exception {
        System.out.println("Cockpit-Abschnitt „Speicher“");
        final FakeDb db = new FakeDb();
        final List<String> calls = new ArrayList<String>();
        final String[] status = {""};
        final ConnectionProfile demo = profile("Demo", "DEMO", ConnectionRole.DEFAULT, "localhost");
        final SqlRunner runner = new SqlRunner(new ConnectionManager((url, props) -> db.connection()).openPrivate(demo, "x".toCharArray()));
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(new CockpitView.Host() {
                @Override
                public SqlRunner runner() { return runner; }

                @Override
                public void toWorksheet(String title, String sql) { }

                @Override
                public void status(String text) { status[0] = text; }

                @Override
                public void growTablespace(String name) { calls.add("größer " + name); }

                @Override
                public void shrinkTablespace(String name) { calls.add("kleiner " + name); }

                @Override
                public void dropTablespace(String name) { calls.add("weg " + name); }

                @Override
                public Drive drive(String path) {
                    return path.startsWith("C:") ? new Drive("C:", 476 * GB, 35 * GB) : new Drive("D:", 900 * GB, 700 * GB);
                }
            });
            v[0].refresh();
        });
        for (int i = 0; i < 600; i++) {
            Thread.sleep(10);
            final boolean[] busy = new boolean[1];
            ui(() -> busy[0] = v[0].isLoading());
            if (!busy[0]) {
                break;
            }
        }
        ui(() -> {
            v[0].select(CockpitSection.Kind.STORAGE);
            check("Das Grid zeigt Größe auf der Platte, Dateien und Wachstum", Arrays.asList(CockpitSection.of(CockpitSection.Kind.STORAGE).getColumns()).containsAll(
                    Arrays.asList("DATEI_MB", "DATEIEN", "WACHSTUM_MB", "DATEI")) && v[0].getRows(CockpitSection.Kind.STORAGE).get(0)[5].equals("27000"));
            check("Das engste Laufwerk mit dem Wachstum darauf: " + v[0].getPills().getInfo(), v[0].getPills().getInfo().startsWith(
                    "3 Zeilen · C: hat 35 GB frei, die Dateien dürfen darauf noch 36,4 GB wachsen · Stand ") && !v[0].getPills().isInfoError()
                    && v[0].getGaugeText().endsWith(", C: 35 GB frei"));
            v[0].setSize(1200, 700);
            v[0].doLayout();
            v[0].paint(new BufferedImage(1200, 700, BufferedImage.TYPE_INT_RGB).createGraphics());
            v[0].getGrowTablespaceButton().doClick();
            check("Ohne gewählte Zeile kein Dialog: " + status[0], calls.isEmpty() && status[0].startsWith("Erst einen Tablespace"));
            v[0].getGrid().selectRow(1);
            v[0].getGrowTablespaceButton().doClick();
            v[0].getShrinkTablespaceButton().doClick();
            v[0].getDropTablespaceButton().doClick();
            check("Drei Knöpfe für den gewählten Tablespace: " + calls, calls.equals(Arrays.asList("größer SYSTEM", "kleiner SYSTEM", "weg SYSTEM")));
            v[0].select(CockpitSection.Kind.USERS);
            check("und nur bei „Speicher“", !v[0].getGrowTablespaceButton().isVisible() && !v[0].getShrinkTablespaceButton().isVisible() && !v[0].getDropTablespaceButton().isVisible());
        });
        final javax.swing.JFrame[] f = new javax.swing.JFrame[1];
        ui(() -> {
            v[0].select(CockpitSection.Kind.STORAGE);
            f[0] = new javax.swing.JFrame();
            f[0].add(v[0]);
            f[0].setSize(780, 700);
            f[0].addNotify();
            f[0].validate();
        });
        ui(() -> {
            f[0].validate();
            JComponent last = v[0].getDropTablespaceButton();
            check("Wird das Cockpit schmal, rutschen Knöpfe in eine zweite Reihe, statt zu verschwinden: " + last.getBounds(), last.getY() > 20
                    && last.getX() + last.getWidth() <= last.getParent().getWidth() && last.getY() + last.getHeight() <= last.getParent().getHeight());
            f[0].remove(v[0]);
            f[0].dispose();
        });
        db.usersPercent = "93.4";
        ui(() -> v[0].refresh());
        for (int i = 0; i < 600; i++) {
            Thread.sleep(10);
            final boolean[] busy = new boolean[1];
            ui(() -> busy[0] = v[0].isLoading());
            if (!busy[0]) {
                break;
            }
        }
        ui(() -> {
            v[0].select(CockpitSection.Kind.STORAGE);
            check("Ab 90 % warnt die Zeile, die Warnung vorn: " + v[0].getPills().getInfo(), v[0].getPills().getInfo().startsWith("USERS ist zu 93 % voll · 3 Zeilen") && v[0].getPills().isInfoError());
            v[0].getPills().setSize(950, 32);
            v[0].getPills().paint(new BufferedImage(950, 32, BufferedImage.TYPE_INT_RGB).createGraphics());
            String shown = v[0].getPills().getShownInfo();
            v[0].getPills().setSize(1500, 32);
            v[0].getPills().paint(new BufferedImage(1500, 32, BufferedImage.TYPE_INT_RGB).createGraphics());
            check("In einer schmalen Leiste bleibt die Warnung stehen, der Rest fällt weg: " + shown, shown.startsWith("USERS ist zu 93") && shown.length() < 40
                    && v[0].getPills().getShownInfo().equals(v[0].getPills().getInfo()));
        });
        db.dba = false;
        ui(() -> v[0].refresh());
        for (int i = 0; i < 600; i++) {
            Thread.sleep(10);
            final boolean[] busy = new boolean[1];
            ui(() -> busy[0] = v[0].isLoading());
            if (!busy[0]) {
                break;
            }
        }
        ui(() -> check("Ohne DBA-Rechte keine Knöpfe zum Ändern und kein Laufwerk", !v[0].getGrowTablespaceButton().isVisible() && !v[0].getDropTablespaceButton().isVisible()
                && !v[0].getGaugeText().contains("C:")));
        runner.shutdown();
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw38-conn.properties"));
        store.save(profile("Demo", "DEMO", ConnectionRole.DEFAULT, "localhost"));
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw38-set.properties")), store, new MemoryPasswordVault(), mgr);
            check("Das Hauptfenster baut sich mit den neuen Knöpfen auf, ohne Tastenkonflikt", w[0].getBefehle().tastenFehler().isEmpty());
        });
        ui(() -> w[0].shutdown());
    }
}
