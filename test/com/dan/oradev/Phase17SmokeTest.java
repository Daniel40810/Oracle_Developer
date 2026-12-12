package com.dan.oradev;

import com.dan.fbuoyfield.DefaultFBuoyFieldModel;
import com.dan.fbuoyfield.FBuoy;
import com.dan.fbuoyfield.FBuoyField;
import com.dan.fbuoyfield.FBuoyFieldListener;
import com.dan.fbuoyfield.FBuoyRhythm;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.grid.DataBars;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.profile.SchemaBuoys;
import com.dan.oradev.profile.SchemaProfile;
import com.dan.oradev.profile.SchemaProfileView;
import com.dan.oradev.profile.SchemaProfiles;
import com.dan.oradev.profile.SchemaSql;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.rayphong.Mesh;
import com.dan.rayphong.MeshFactory;
import com.dan.rayphong.Vec3;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 17, das Schema-Profil: die drei Grundkörper von
 * {@code MeshFactory} (Kegel, Kegelstumpf, Reagenzglas), FBuoyField mit
 * Auswahl, Test-Haken, logarithmischem Tiefgang und Pause im Verborgenen;
 * Abfrage und Skript, das Lesen der Antwort, welche Tabellen schwimmen, die
 * Ansicht mit Bild und Liste samt Kopplung, Öffnen des Tabellenprofils, Fehler,
 * Verwaltung der Ansichten und das Hauptfenster. Die Datenbank ist ein
 * Stellvertreter; gegen die echte prüft {@link Phase17Check}.
 */
public final class Phase17SmokeTest {

    private static int passed;
    private static int failed;

    private Phase17SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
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

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test17").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testMeshes();
        testMeshUsers();
        testBuoyField();
        testSql();
        testProfile();
        testChoose();
        testView();
        testProblems();
        testManager();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Pause im Verborgenen und Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testHiddenPause();
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ MeshFactory

    private static float[] bounds(Mesh m) {
        float[] b = {Float.MAX_VALUE, -Float.MAX_VALUE, 0};   // y min, y max, größter Radius
        for (Vec3 p : m.positions) {
            b[0] = Math.min(b[0], p.y);
            b[1] = Math.max(b[1], p.y);
            b[2] = Math.max(b[2], (float) Math.sqrt(p.x * p.x + p.z * p.z));
        }
        return b;
    }

    /** Dreiecke ohne Fläche. */
    private static int degenerate(Mesh m) {
        int n = 0;
        for (int i = 0; i < m.faces.length; i += 3) {
            Vec3 a = m.positions[m.faces[i]];
            Vec3 b = m.positions[m.faces[i + 1]];
            Vec3 c = m.positions[m.faces[i + 2]];
            float ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            float vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
            double cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
            if (Math.sqrt(cx * cx + cy * cy + cz * cz) < 1e-9) {
                n++;
            }
        }
        return n;
    }

    /** Anteil der Dreiecke, deren Flächennormale zur Seite ihrer Vertex-Normalen zeigt (Wicklung passt). */
    private static double windingAgrees(Mesh m) {
        int ok = 0;
        int all = 0;
        for (int i = 0; i < m.faces.length; i += 3) {
            Vec3 a = m.positions[m.faces[i]];
            Vec3 b = m.positions[m.faces[i + 1]];
            Vec3 c = m.positions[m.faces[i + 2]];
            float ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            float vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
            double fx = uy * vz - uz * vy, fy = uz * vx - ux * vz, fz = ux * vy - uy * vx;
            Vec3 n = m.normals[m.faces[i]];
            Vec3 n2 = m.normals[m.faces[i + 1]];
            Vec3 n3 = m.normals[m.faces[i + 2]];
            double d = fx * (n.x + n2.x + n3.x) + fy * (n.y + n2.y + n3.y) + fz * (n.z + n2.z + n3.z);
            all++;
            if (d > 0) {
                ok++;
            }
        }
        return all == 0 ? 0 : ok / (double) all;
    }

    private static void testMeshes() {
        System.out.println("MeshFactory: Kegel, Kegelstumpf, Reagenzglas");
        Mesh cone = MeshFactory.cone(0.5f, 2f, 12);
        float[] cb = bounds(cone);
        check("Kegel: Grundfläche bei 0, Spitze bei 2, Radius 0,5, ohne leere Dreiecke", Math.abs(cb[0]) < 1e-5
                && Math.abs(cb[1] - 2) < 1e-5 && Math.abs(cb[2] - 0.5f) < 1e-4 && degenerate(cone) == 0
                && cone.triangleCount() == 12 + 12);
        Mesh fr = MeshFactory.frustum(1f, 0.6f, 3f, 16, true, true);
        Mesh open = MeshFactory.frustum(1f, 0.6f, 3f, 16, false, false);
        float[] fb = bounds(fr);
        check("Kegelstumpf: von 0 bis 3, Deckel nach Wunsch", Math.abs(fb[0]) < 1e-5 && Math.abs(fb[1] - 3) < 1e-5
                && Math.abs(fb[2] - 1) < 1e-4 && fr.triangleCount() == 32 + 16 + 16 && open.triangleCount() == 32
                && degenerate(fr) == 0);
        Mesh tube = MeshFactory.testTube(0.4f, 3f, 16, 6);
        float[] tb = bounds(tube);
        check("Reagenzglas: tiefster Punkt bei 0, Rand bei 3, oben offen", Math.abs(tb[0]) < 1e-5 && Math.abs(tb[1] - 3) < 1e-5
                && Math.abs(tb[2] - 0.4f) < 1e-4 && degenerate(tube) == 0);
        check("Wicklung und Normalen passen zueinander (außen sichtbar)", windingAgrees(cone) > 0.99
                && windingAgrees(fr) > 0.99 && windingAgrees(tube) > 0.99
                && windingAgrees(MeshFactory.cylinder(1f, 2f, 12)) > 0.99);
    }

    private static void testMeshUsers() throws Exception {
        System.out.println("Komponenten mit diesen Körpern");
        String[] names = {"com.dan.fbuoyfield.FBuoyField", "com.dan.freactionchamber.FReactionChamber",
            "com.dan.fsealanemap.FSeaLaneMap", "com.dan.flighthousemonitor.FLighthouseMonitor"};
        final List<String> broken = new ArrayList<String>();
        for (final String n : names) {
            ui(() -> {
                try {
                    JComponent c = (JComponent) Class.forName(n).getConstructor().newInstance();
                    c.setSize(400, 260);
                    if (c instanceof FBuoyField) {
                        DefaultFBuoyFieldModel m = new DefaultFBuoyFieldModel();
                        m.add(new FBuoy(0, 0, 1, "eine", null, FBuoyRhythm.STEADY));
                        ((FBuoyField) c).setModel(m);
                    }
                    try {
                        c.getClass().getMethod("renderNow").invoke(c);
                    } catch (NoSuchMethodException ex) {
                        // malt beim ersten paint
                    }
                    BufferedImage img = new BufferedImage(400, 260, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics();
                    c.paint(g);
                    g.dispose();
                } catch (Exception ex) {
                    Throwable r = ex;
                    while (r.getCause() != null) {
                        r = r.getCause();
                    }
                    broken.add(n.substring(n.lastIndexOf('.') + 1) + ": " + r);
                }
            });
        }
        check("FBuoyField, FReactionChamber, FSeaLaneMap und FLighthouseMonitor zeichnen ohne Ausnahme" + broken,
                broken.isEmpty());
    }

    // ------------------------------------------------------------------ FBuoyField

    private static final class Ears implements FBuoyFieldListener {
        int selected = -2;
        int cleared;
        int rendered;

        @Override
        public void fieldRendered(int triangleCount, long renderMillis) {
            rendered++;
        }

        @Override
        public void buoySelected(int index, FBuoy buoy) {
            selected = index;
        }

        @Override
        public void buoyHovered(int index, FBuoy buoy) { }

        @Override
        public void selectionCleared() {
            cleared++;
        }
    }

    private static void testBuoyField() throws Exception {
        System.out.println("FBuoyField");
        final FBuoyField f = new FBuoyField();
        final Ears ears = new Ears();
        final Point[] at = new Point[3];
        final int[] pickedLow = new int[1];
        ui(() -> {
            f.addFBuoyFieldListener(ears);
            DefaultFBuoyFieldModel m = new DefaultFBuoyFieldModel();
            m.add(new FBuoy(-3f, 1f, 10, "klein", null, FBuoyRhythm.STEADY));
            m.add(new FBuoy(0f, 1f, 1000000, "groß", null, FBuoyRhythm.FLASH));
            m.add(new FBuoy(3f, 1f, Double.NaN, "ohne", null, FBuoyRhythm.OFF));
            f.setModel(m);
            f.setYaw(0);
            f.setPitch(15);
            f.setDistance(9);
            f.setAnimated(false);
            f.setSize(900, 340);
            f.renderNow();
            for (int i = 0; i < 3; i++) {
                at[i] = f.getBuoyLocation(i);
            }
            pickedLow[0] = at[0] == null ? -9 : f.pickBuoy(at[0].x, at[0].y);
        });
        check("Jede Boje hat einen Punkt im Bild, an dem sie getroffen wird", at[0] != null && at[1] != null && at[2] != null
                && pickedLow[0] == 0);
        ui(() -> {
            f.simulateClickForTest(at[1].x, at[1].y);
            check("Klick auf eine Boje wählt sie und meldet es", f.getSelectedIndex() == 1 && ears.selected == 1);
            f.simulateClickForTest(5, 5);
            check("Klick aufs Wasser hebt die Wahl auf und meldet das", f.getSelectedIndex() == -1 && ears.cleared == 1);
            f.setSelectedIndex(2);
            boolean set = f.getSelectedIndex() == 2 && ears.selected == 1;
            f.setSelectedIndex(7);
            check("Wahl von außen meldet nichts; ein Index außerhalb hebt sie auf", set && f.getSelectedIndex() == -1);
            f.setSelectedIndex(0);
            f.setModel(new DefaultFBuoyFieldModel());
            check("Ein neues Model hebt die Wahl auf", f.getSelectedIndex() == -1);
            f.setFrameRate(500);
            int hi = f.getFrameRate();
            f.setFrameRate(0);
            check("Bilder je Sekunde zwischen 1 und 60, Standard 60", hi == 60 && f.getFrameRate() == 1
                    && new FBuoyField().getFrameRate() == 60 && !new FBuoyField().isLogScale());
        });
        // Tiefgang: linear liegt die Boje mit 10 Zeilen neben der mit einer Million fast oben, logarithmisch deutlich tiefer
        final float[] lamp = new float[4];
        ui(() -> {
            for (int k = 0; k < 2; k++) {
                FBuoyField g = new FBuoyField();
                DefaultFBuoyFieldModel m = new DefaultFBuoyFieldModel();
                m.add(new FBuoy(-2f, 1f, 1, "a", null, FBuoyRhythm.STEADY));
                m.add(new FBuoy(0f, 1f, 1000, "b", null, FBuoyRhythm.STEADY));
                m.add(new FBuoy(2f, 1f, 1000000, "c", null, FBuoyRhythm.STEADY));
                g.setModel(m);
                g.setYaw(0);
                g.setPitch(15);
                g.setDistance(9);
                g.setAnimated(false);
                g.setWaveTime(0);
                g.setLogScale(k == 1);
                g.setSize(900, 340);
                g.renderNow();
                lamp[k * 2] = g.getBuoyLocation(0).y;
                lamp[k * 2 + 1] = g.getBuoyLocation(1).y;
            }
        });
        // tiefer = Laterne weiter unten (größeres y); die Mitte (1000) liegt linear fast wie 1, logarithmisch halb so tief
        float linear = lamp[1] - lamp[0];
        float log = lamp[3] - lamp[2];
        check("Logarithmischer Tiefgang trennt kleine Werte (" + linear + " px gegen " + log + " px)", log > linear + 3);
    }

    // ------------------------------------------------------------------ Abfrage und Skript

    private static SchemaProfile demo() {
        SchemaProfile p = new SchemaProfile("DEMO");
        p.read(Arrays.asList(
            new String[] {"ADRESSEN", "12500", "2026-12-01 09:00:00", "NO", null, "9", "9", "0", "41.2", "8.5"},
            new String[] {"KUNDEN", "3400", "2026-11-20 22:00:00", "YES", null, "12", "12", "1", "100", "21.7"},
            new String[] {"PROTOKOLL", "1250000", "2026-10-02 03:00:00", "YES", "ALL", "7", "7", "2", "100", "33.4"},
            new String[] {"STAGING_IMPORT", null, null, null, null, "18", "0", "3", "50", "20"},
            new String[] {"TARIFE", "42", "2026-12-01 09:00:00", "NO", null, "6", "6", "3", "100", "50"},
            new String[] {"TEMP_LADUNG", "0", "2026-12-11 08:00:00", "NO", null, "5", "5", "0", null, null}));
        return p;
    }

    private static void testSql() {
        System.out.println("Abfrage und Skript");
        String q = SchemaSql.tablesSql("DEMO");
        check("Eine Abfrage aus dem Dictionary: Tabellen, Statistik, Spalten verdichtet", q.startsWith("SELECT t.table_name, ")
                && q.contains("FROM all_tables t LEFT JOIN all_tab_statistics s ON") && q.contains("GROUP BY k.table_name) PROFIL_S ON")
                && q.contains("WHERE t.owner = 'DEMO'") && q.endsWith("ORDER BY t.table_name"));
        check("Ohne temporäre, verschachtelte, Hilfs- und Papierkorb-Tabellen, ohne MDRT/MDXT", q.contains("t.temporary = 'N'")
                && q.contains("t.nested = 'NO'") && q.contains("t.secondary = 'N'") && q.contains("t.dropped = 'NO'")
                && q.contains("NOT LIKE 'MDRT\\_%$' ESCAPE '\\'") && q.contains("NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"));
        check("NULL-Anteile auf die Zeilen der Tabelle bezogen, höchstens 1", q.contains("LEAST(k.num_nulls / ts.num_rows, 1)")
                && q.contains("ROUND(100 * MAX(") && q.contains("ROUND(100 * AVG("));
        SchemaProfile p = demo();
        String s = SchemaSql.gatherScript("DEMO", p.needingStatistics(), "veraltet oder ohne Statistik");
        check("Skript: je Tabelle ein Block, gesperrte nur als Kommentar", s != null
                && s.startsWith("-- Erneuert die Optimizer-Statistik von 2 Tabellen in DEMO (veraltet oder ohne Statistik).")
                && s.contains("BEGIN\n  DBMS_STATS.GATHER_TABLE_STATS(ownname => 'DEMO', tabname => 'KUNDEN');\nEND;\n/\n")
                && s.contains("tabname => 'STAGING_IMPORT'") && s.contains("--   PROTOKOLL\n")
                && !s.contains("tabname => 'PROTOKOLL'"));
        check("Kein Skript ohne Tabellen; Namen mit Hochkomma maskiert", SchemaSql.gatherScript("DEMO",
                Collections.<SchemaProfile.Table>emptyList(), null) == null
                && SchemaSql.gatherScript("O'NEIL", p.getTables().subList(0, 1), null).contains("ownname => 'O''NEIL'"));
    }

    private static void testProfile() {
        System.out.println("Antwort lesen");
        SchemaProfile p = demo();
        SchemaProfile.Table k = p.table("KUNDEN");
        SchemaProfile.Table pr = p.table("PROTOKOLL");
        SchemaProfile.Table st = p.table("STAGING_IMPORT");
        check("Zustände: aktuell, veraltet, keine; gesperrt erkannt", p.table("ADRESSEN").getState() == SchemaProfile.State.AKTUELL
                && k.getState() == SchemaProfile.State.VERALTET && pr.isLocked() && pr.stateText().equals("veraltet · gesperrt")
                && st.getState() == SchemaProfile.State.KEINE && p.count(SchemaProfile.State.VERALTET) == 2);
        check("Ohne Tabellenstatistik zählen alte Spaltenwerte nicht", st.getMeanNull() == null && st.getMaxNull() == null
                && st.getAllNull() == 0 && st.getRows() == null && st.getColumns() == 18);
        check("Stufen des NULL-Anteils: kaum unter 10, teils bis 30, viel ab 30, leer = unbekannt",
                p.table("ADRESSEN").getNullLevel() == SchemaProfile.NullLevel.KAUM
                && k.getNullLevel() == SchemaProfile.NullLevel.TEILS && pr.getNullLevel() == SchemaProfile.NullLevel.VIEL
                && p.table("TARIFE").getNullLevel() == SchemaProfile.NullLevel.VIEL
                && p.table("TEMP_LADUNG").getNullLevel() == SchemaProfile.NullLevel.UNBEKANNT);
        check("Zu erneuern: veraltet und ohne Statistik, in Listenreihenfolge", p.needingStatistics().size() == 3
                && p.needingStatistics().get(0) == k && p.needingStatistics().get(2) == st);
        check("Licht und Farbe der Bojen", SchemaBuoys.rhythmOf(SchemaProfile.State.AKTUELL) == FBuoyRhythm.STEADY
                && SchemaBuoys.rhythmOf(SchemaProfile.State.VERALTET) == FBuoyRhythm.FLASH
                && SchemaBuoys.rhythmOf(SchemaProfile.State.KEINE) == FBuoyRhythm.OFF
                && !SchemaBuoys.colorOf(SchemaProfile.NullLevel.KAUM).equals(SchemaBuoys.colorOf(SchemaProfile.NullLevel.VIEL)));
    }

    private static void testChoose() throws Exception {
        System.out.println("Welche Tabellen schwimmen");
        List<String[]> rows = new ArrayList<String[]>();
        for (int i = 1; i <= 60; i++) {
            boolean stale = i % 12 == 0;
            rows.add(new String[] {String.format("T_%02d", i), String.valueOf(i * 1000), i == 7 ? null : "2026-12-01 09:00:00",
                stale ? "YES" : "NO", null, "3", "3", "0", "5", "1"});
        }
        SchemaProfile p = new SchemaProfile("DEMO");
        p.read(rows);
        List<SchemaProfile.Table> c = SchemaBuoys.choose(p.getTables());
        boolean problems = c.contains(p.table("T_07")) && c.contains(p.table("T_12")) && c.contains(p.table("T_24"));
        boolean biggest = c.contains(p.table("T_60")) && !c.contains(p.table("T_01")) && !c.contains(p.table("T_02"));
        boolean order = true;
        for (int i = 1; i < c.size(); i++) {
            order &= c.get(i - 1).getName().compareTo(c.get(i).getName()) < 0;
        }
        check("Mehr als 36 Tabellen: die 36 mit fehlender oder veralteter Statistik zuerst, dann die größten, in Listenreihenfolge",
                c.size() == SchemaBuoys.MAX_BUOYS && problems && biggest && order);
        final SchemaBuoys b = new SchemaBuoys();
        ui(() -> {
            b.show(p);
            check("Legende nennt, wie viele schwimmen", b.getLegendInfo().equals("36 von 60 Tabellen im Bild")
                    && b.getField().getModel().getBuoyCount() == 36 && b.getField().isLogScale()
                    && b.getField().getFrameRate() == SchemaBuoys.FRAME_RATE);
            FBuoy t7 = b.getField().getModel().getBuoy(b.getShown().indexOf(p.table("T_07")));
            check("Ohne Statistik: kein Tiefgang-Wert, Licht aus, Farbe „unbekannt“", Double.isNaN(t7.getValue())
                    && t7.getRhythm() == FBuoyRhythm.OFF && t7.getColor().equals(SchemaBuoys.colorOf(SchemaProfile.NullLevel.UNBEKANNT))
                    && t7.getInfo().startsWith("Statistik: keine"));
            check("Eine Tabelle außerhalb des Bildes lässt sich nicht wählen", !b.select(p.table("T_01"))
                    && b.getField().getSelectedIndex() == -1 && b.select(p.table("T_60")));
            SchemaProfile small = demo();
            b.show(small);
            check("Bis 36 schwimmen alle", b.getShown().size() == 6 && b.getLegendInfo().equals("6 Tabellen"));
        });
    }

    // ------------------------------------------------------------------ Ansicht

    private static final class Host implements SchemaProfileView.Host {
        String status = "";
        String worksheetProfile;
        String worksheetTitle;
        String worksheetSql;
        String opened;
        int grids;

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            worksheetProfile = profileId;
            worksheetTitle = title;
            worksheetSql = sql;
        }

        @Override
        public void openTable(String profileId, String owner, String table) {
            opened = profileId + ":" + owner + "." + table;
        }

        @Override
        public void gridOpened(com.dan.oradev.grid.ResultGrid grid) {
            grids++;
        }
    }

    private static final class Rig {
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ConnectionProfile prof = profile("DEMO lokal", "demo");
        final OraSession session;
        final SqlRunner runner;

        Rig() throws Exception {
            session = mgr.open(prof, "x".toCharArray());
            runner = new SqlRunner(session);
        }

        void close() {
            runner.shutdown();
            mgr.close(session);
        }
    }

    private static SchemaProfileView view(final Rig rig, final String owner, final Host host) throws Exception {
        final SchemaProfileView[] v = new SchemaProfileView[1];
        ui(() -> {
            v[0] = new SchemaProfileView(rig.prof.getId(), owner, rig.runner, host);
            v[0].setSize(1200, 760);
            lay(v[0]);
            v[0].load();
        });
        waitFor(() -> !v[0].isLoading(), 4000);
        ui(() -> lay(v[0]));
        return v[0];
    }

    private static void lay(Component c) {
        if (c instanceof java.awt.Container) {
            ((java.awt.Container) c).doLayout();
            for (Component k : ((java.awt.Container) c).getComponents()) {
                lay(k);
            }
        }
    }

    private static void testView() throws Exception {
        System.out.println("Schema-Profil");
        final Rig rig = new Rig();
        final Host host = new Host();
        SchemaProfileView.setPictureDefault(true);
        final SchemaProfileView v = view(rig, "DEMO", host);
        final SchemaProfile p = v.getProfile();
        ui(() -> {
            ResultCursor c = v.getList().getResult();
            check("Neun Tabellen gelesen, Zusammenfassung oben rechts", p.getTables().size() == 9 && c.getRowCount() == 9
                    && v.getInfo().equals("9 Tabellen · 6 aktuell · 2 veraltet · 1 ohne Statistik") && v.getProblem() == null
                    && host.status.startsWith("Schema-Profil DEMO: 9 Tabellen"));
            check("Liste: Tabelle, Zeilen, Spalten, NULL %, NULL max %, ganz NULL, Statistik, Stand",
                    c.getColumns().size() == 8 && c.getColumns().get(3).getName().equals("NULL %")
                    && c.getRow(1)[0].getText().equals("KUNDEN") && c.getRow(1)[3].getText().equals("21.7")
                    && c.getRow(4)[6].getText().equals("veraltet · gesperrt") && c.getRow(1)[7].getText().equals("20.11.2026 22:00")
                    && c.getRow(6)[1].getKind() == Cell.Kind.NULL && c.getRow(6)[5].getKind() == Cell.Kind.NULL
                    && c.getRow(2)[3].getText().equals("0.8"));
            DataBars bars = v.getList().getDataBars();
            check("Datenbalken: Zeilen, Spalten, NULL-Anteile bis 100", bars.scale(c, 1) != null && bars.scale(c, 3) != null
                    && bars.scale(c, 3).isPercent() && bars.scale(c, 4).isPercent() && bars.scale(c, 0) == null);
            check("Bild über der Liste, alle neun Tabellen schwimmen; Grid gemeldet", v.isPictureVisible()
                    && v.getBuoys().getShown().size() == 9 && v.getBuoys().getLegendInfo().equals("9 Tabellen") && host.grids == 1
                    && !v.getOpenButton().isEnabled());
            v.selectTable("KUNDEN");
            check("Zeile wählen wählt die Boje", v.getBuoys().getField().getSelectedIndex() == 1 && v.getOpenButton().isEnabled());
            v.getBuoys().getField().setAnimated(false);
            v.getBuoys().getField().renderNow();
        });
        final Point[] at = new Point[1];
        ui(() -> at[0] = v.getBuoys().getField().getBuoyLocation(5));
        ui(() -> {
            v.getBuoys().getField().simulateClickForTest(at[0].x, at[0].y);
            check("Klick auf die Boje von RECHNUNGEN wählt ihre Zeile", at[0] != null && v.getList().getSelectedRow() == 5
                    && v.selectedTable().getName().equals("RECHNUNGEN") && host.status.startsWith("RECHNUNGEN: Statistik: aktuell"));
            v.getBuoys().getField().simulateClickForTest(3, 3);
            check("Klick aufs Wasser hebt die Wahl in der Liste auf", v.getList().getSelectedRow() == -1
                    && !v.getOpenButton().isEnabled());
            v.getGatherButton().doClick();
            check("„Statistik erneuern“ ohne Wahl: veraltete und fehlende, gesperrte nur als Kommentar, in ein Worksheet der Verbindung",
                    host.worksheetSql != null && host.worksheetProfile.equals(rig.prof.getId())
                    && host.worksheetTitle.equals("Statistik DEMO") && host.worksheetSql.contains("tabname => 'KUNDEN'")
                    && host.worksheetSql.contains("tabname => 'STAGING_IMPORT'") && host.worksheetSql.contains("--   PROTOKOLL")
                    && host.worksheetSql.contains("2 Tabellen in DEMO (veraltet oder ohne Statistik)"));
            v.getList().selectRows(new int[] {0, 5});
            host.worksheetSql = null;
            v.getGatherButton().doClick();
            check("Mit Wahl: genau die gewählten Tabellen", host.worksheetSql != null
                    && host.worksheetSql.contains("2 Tabellen in DEMO (gewählt)") && host.worksheetSql.contains("'ADRESSEN'")
                    && host.worksheetSql.contains("'RECHNUNGEN'") && !host.worksheetSql.contains("'KUNDEN'")
                    && v.getBuoys().getField().getSelectedIndex() == -1 && !v.getOpenButton().isEnabled());
            v.selectTable("TARIFE");
            v.getOpenButton().doClick();
            check("„Profil der Tabelle“ öffnet die gewählte Tabelle", (rig.prof.getId() + ":DEMO.TARIFE").equals(host.opened));
            host.opened = null;
            JComponent t = v.getList().getTable();
            java.awt.Rectangle r = v.getList().getTable().getCellRect(1, 1, true);
            MouseEvent click = new MouseEvent(t, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                    r.x + 3, r.y + 3, 2, false, MouseEvent.BUTTON1);
            v.getList().selectRow(1);
            for (java.awt.event.MouseListener l : t.getMouseListeners()) {
                l.mouseClicked(click);
            }
            check("Doppelklick in der Liste ebenso", (rig.prof.getId() + ":DEMO.KUNDEN").equals(host.opened));
            v.getPictureButton().doClick();
            check("„Bild: aus“ lässt nur die Liste stehen und gilt für neue Ansichten", !v.isPictureVisible()
                    && !SchemaProfileView.isPictureDefault() && v.getPictureButton().getText().equals("Bild: aus")
                    && !SwingUtilities.isDescendingFrom(v.getBuoys(), v));
            v.getPictureButton().doClick();
            check("„Bild: an“ holt es zurück, die Wahl ist im Bild", v.isPictureVisible() && SwingUtilities.isDescendingFrom(v.getBuoys(), v)
                    && v.getBuoys().getField().getSelectedIndex() == 1);
            v.load();
        });
        check("Neu lesen behält die gewählte Tabelle", waitFor(() -> !v.isLoading(), 4000)
                && v.selectedTable() != null && v.selectedTable().getName().equals("KUNDEN") && v.getProfile() != p);
        rig.close();
    }

    private static void testProblems() throws Exception {
        System.out.println("Fehler und Grenzfälle");
        final Rig rig = new Rig();
        final Host host = new Host();
        final SchemaProfileView bad = view(rig, "FEHLER", host);
        ui(() -> check("Fehler beim Lesen: rot oben rechts, leere Liste", bad.getProblem() != null
                && bad.getInfo().startsWith("ORA-00942") && bad.getProfile().getTables().isEmpty()
                && !bad.getGatherButton().isEnabled()));
        rig.db.extraTables = 60;
        final SchemaProfileView many = view(rig, "DEMO", host);
        ui(() -> {
            check("69 Tabellen: 36 im Bild, die drei mit Handlungsbedarf darunter", many.getProfile().getTables().size() == 69
                    && many.getBuoys().getShown().size() == 36 && many.getBuoys().getLegendInfo().equals("36 von 69 Tabellen im Bild")
                    && many.getBuoys().getShown().contains(many.getProfile().table("STAGING_IMPORT"))
                    && many.getBuoys().getShown().contains(many.getProfile().table("PROTOKOLL")));
            many.selectTable("T_001");
            check("Eine Tabelle außerhalb des Bildes: Hinweis in der Statuszeile", host.status.equals(
                    "T_001 schwimmt nicht im Bild (36 von 69 Tabellen im Bild)") && many.getOpenButton().isEnabled());
        });
        rig.close();
    }

    private static void testManager() throws Exception {
        System.out.println("Ansichten verwalten");
        final Rig rig = new Rig();
        final Host host = new Host();
        final DockPane[] dock = new DockPane[1];
        final SchemaProfiles[] sp = new SchemaProfiles[1];
        final SchemaProfileView[] v = new SchemaProfileView[2];
        ui(() -> {
            dock[0] = new DockPane();
            dock[0].setSize(1200, 800);
            sp[0] = new SchemaProfiles(dock[0], rig.mgr, id -> id.equals(rig.prof.getId()) ? rig.runner : null, host);
            v[0] = sp[0].open(rig.prof.getId(), "DEMO");
            v[1] = sp[0].open(rig.prof.getId(), "DEMO");
            String id = SchemaProfiles.idOf(rig.prof.getId(), "DEMO");
            check("Öffnet in der Mitte als „Profil DEMO“; zweites Öffnen holt dieselbe Ansicht", v[0] != null && v[0] == v[1]
                    && dock[0].isOpen(id) && dock[0].getZoneOf(id) == DockZone.CENTER
                    && dock[0].getViewTitle(id).equals("Profil DEMO") && sp[0].getOpenCount() == 1 && sp[0].getActive() == v[0]);
            check("Ohne Sitzung öffnet nichts", sp[0].open("unbekannt", "DEMO") == null
                    && host.status.startsWith("Nicht verbunden"));
        });
        check("Die Ansicht liest gleich beim Öffnen", waitFor(() -> v[0].getProfile().getTables().size() == 9, 4000));
        rig.mgr.close(rig.session);
        ui(() -> check("Trennen schließt die Schema-Profile der Verbindung", sp[0].getOpenCount() == 0
                && !dock[0].isOpen(SchemaProfiles.idOf(rig.prof.getId(), "DEMO"))));
        rig.runner.shutdown();
    }

    // ------------------------------------------------------------------ mit Bildschirm

    private static void testHiddenPause() throws Exception {
        System.out.println("Pause im Verborgenen");
        final JFrame[] f = new JFrame[1];
        final FBuoyField field = new FBuoyField();
        final Ears ears = new Ears();
        ui(() -> {
            DefaultFBuoyFieldModel m = new DefaultFBuoyFieldModel();
            m.add(new FBuoy(0, 0, 1, "eine", null, FBuoyRhythm.STEADY));
            field.setModel(m);
            field.setFrameRate(20);
            field.addFBuoyFieldListener(ears);
            f[0] = new JFrame();
            f[0].add(field);
            f[0].setSize(400, 260);
            f[0].setVisible(true);
        });
        Thread.sleep(1000);
        final int shown = ears.rendered;
        check("Sichtbar rechnet das Feld, höchstens etwa 20 Bilder je Sekunde (" + shown + " in 1 s)", shown >= 3 && shown <= 26);
        ui(() -> field.setVisible(false));
        Thread.sleep(150);
        final int before = ears.rendered;
        Thread.sleep(800);
        check("Verborgen rechnet es nicht", ears.rendered == before);
        ui(() -> f[0].dispose());
    }

    private static void shot(Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(3000);
            SwingUtilities.invokeAndWait(() -> {
                Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw17-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final File sf = new File(home, "mw17.properties");
        final Settings first = new Settings(sf);
        first.putDouble("dock.bottom", 0.8);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(first, store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
            check("Befehl „Schema-Profil“ im Menü Ansicht, ohne Tastenkonflikt", w[0].getBefehle().finde("view.schemaprofile") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        ui(() -> w[0].getBefehle().finde("view.schemaprofile").ausfuehren());
        final SchemaProfiles sp = w[0].getSchemaProfiles();
        check("Mit Verbindung: das Profil des eigenen Schemas in der Mitte", waitFor(() -> sp.getActive() != null
                && !sp.getActive().isLoading() && sp.getActive().getProfile().getTables().size() == 9, 6000)
                && sp.getActive().getOwner().equals("DEMO") && sp.getActive().isShowing());
        final SchemaProfileView v = sp.getActive();
        ui(() -> v.selectTable("PROTOKOLL"));
        shot(w[0].getFrame().getRootPane(), "schema_profil");
        final int before = db.executed.size();
        ui(() -> w[0].getBefehle().finde("obj.refresh").ausfuehren());
        check("„Objekt neu laden“ liest das vorn liegende Schema-Profil neu", waitFor(() -> db.executed.size() > before
                && !v.isLoading(), 4000) && db.executed.get(db.executed.size() - 1).contains(") PROFIL_S ON"));
        ui(() -> {
            v.selectTable("KUNDEN");
            v.openSelected();
        });
        final ObjectView[] ov = new ObjectView[1];
        check("Doppelklick-Weg: die Tabelle öffnet mit der Pille „Profil“", waitFor(() -> {
            ov[0] = w[0].getObjects().getActive();
            return ov[0] != null && ov[0].getProfileView() != null && ov[0].getProfileView().isShowing();
        }, 4000) && ov[0].getNode().getName().equals("KUNDEN") && ov[0].getNode().getOwner().equals("DEMO"));
        ui(() -> {
            w[0].getDock().showView(SchemaProfiles.idOf(demo.getId(), "DEMO"));
            v.getList().getTable().clearSelection();
            v.gatherScript();
            check("Das Skript landet in einem neuen Worksheet derselben Verbindung", w[0].getSheets().getActive() != null
                    && w[0].getSheets().getActive().getEditor().getText().contains("DBMS_STATS.GATHER_TABLE_STATS(ownname => 'DEMO', tabname => 'KUNDEN')")
                    && demo.getId().equals(w[0].getSheets().getActive().getProfileId())
                    && w[0].getStatusBar().getMessage().startsWith("Statistik DEMO: Das Skript steht in"));
            v.setPictureVisible(false);
        });
        cm.close(session);
        ui(() -> {
            check("Trennen schließt das Schema-Profil", w[0].getSchemaProfiles().getOpenCount() == 0);
            w[0].getBefehle().finde("view.schemaprofile").ausfuehren();
            check("Ohne Verbindung: Hinweis statt Ansicht", w[0].getSchemaProfiles().getOpenCount() == 0);
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Beim Beenden gemerkt: Bild aus; das Profil selbst nicht", saved.contains("schema.bild=0") && !saved.contains("schema:"));
        ui(() -> w[0].getFrame().dispose());
        final MainWindow[] w2 = new MainWindow[1];
        ui(() -> {
            w2[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            check("Beim nächsten Start öffnen Schema-Profile ohne Bild", !SchemaProfileView.isPictureDefault());
            SchemaProfileView.setPictureDefault(true);
            w2[0].shutdown();
            w2[0].getFrame().dispose();
        });
    }
}
