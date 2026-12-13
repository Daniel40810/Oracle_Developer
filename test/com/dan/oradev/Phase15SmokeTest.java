package com.dan.oradev;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fcurvelinechart.FCurveLineChartModel;
import com.dan.fdepthsounder.FDepthSounder;
import com.dan.fdepthsounder.FDepthSounderListener;
import com.dan.fdepthsounder.FDepthSounderModel;
import com.dan.fdepthsounder.FSounding;
import com.dan.fdepthsounder.FSoundingTrack;
import com.dan.fdepthsounder.FTrackStatus;
import com.dan.ficebergchart.DefaultFIcebergChartModel;
import com.dan.ficebergchart.FIceberg;
import com.dan.ficebergchart.FIcebergChart;
import com.dan.ficebergchart.FIcebergChartListener;
import com.dan.ficebergchart.FIcebergChartModel;
import com.dan.fnetwork.DefaultFNetworkGraphModel;
import com.dan.fnetwork.FNetworkEdge;
import com.dan.fnetwork.FNetworkGraph;
import com.dan.fnetwork.FNetworkGraphListener;
import com.dan.fnetwork.FNetworkNode;
import com.dan.fparticlegauge.FParticleGaugeModel;
import com.dan.ftuberack.DefaultFTubeModel;
import com.dan.ftuberack.DefaultFTubeRackModel;
import com.dan.ftuberack.FTubeModel;
import com.dan.ftuberack.FTubeRack;
import com.dan.ftuberack.FTubeRackListener;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitHistory;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 15, das bebilderte DBA-Cockpit: Auswahl, Klick und
 * Test-Haken in FTubeRack, FDepthSounder, FIcebergChart und FNetworkGraph,
 * die ganzzahlige Achse von FBarChart; der Verlauf des Cockpits; die
 * Eisberg-Abfrage; je Abschnitt das Bild über dem Grid mit Kopplung in beide
 * Richtungen; Einklappen, Merken, eigene Sicht ohne DBA-Rechte. Die Datenbank
 * ist ein Stellvertreter; gegen die echte prüft {@link Phase15Check}.
 */
public final class Phase15SmokeTest {

    private static int passed;
    private static int failed;

    private Phase15SmokeTest() { }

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

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test15").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testTubeRack();
        testDepthSounder();
        testIceberg();
        testNetwork();
        testBarAxis();
        testHistory();
        testSections();
        testCockpit(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Hilfen

    private static BufferedImage paint(Component c) {
        BufferedImage img = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static int differing(BufferedImage a, BufferedImage b, Rectangle r) {
        int n = 0;
        for (int y = Math.max(0, r.y); y < Math.min(a.getHeight(), r.y + r.height); y++) {
            for (int x = Math.max(0, r.x); x < Math.min(a.getWidth(), r.x + r.width); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Legt einen Baum ohne Bildschirm aus: Jeder Container ordnet seine Kinder an. */
    private static void lay(Component c) {
        if (c instanceof Container) {
            ((Container) c).doLayout();
            for (Component k : ((Container) c).getComponents()) {
                lay(k);
            }
        }
    }

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static int[] sorted(int[] rows) {
        int[] r = rows.clone();
        Arrays.sort(r);
        return r;
    }

    private static FDepthSounderModel sounderModel(final List<FSoundingTrack> tracks, final double scale) {
        for (FSoundingTrack t : tracks) {
            t.deriveStatus(scale);
        }
        return new FDepthSounderModel() {
            @Override
            public int getTrackCount() { return tracks.size(); }

            @Override
            public FSoundingTrack getTrack(int index) { return tracks.get(index); }

            @Override
            public double getScale() { return scale; }

            @Override
            public String getValueUnit() { return "%"; }

            @Override
            public void addPropertyChangeListener(PropertyChangeListener l) { }

            @Override
            public void removePropertyChangeListener(PropertyChangeListener l) { }
        };
    }

    // ------------------------------------------------------------------ FStyle

    private static void testTubeRack() throws Exception {
        System.out.println("FTubeRack");
        final FTubeRack rack = new FTubeRack();
        final List<String> events = new ArrayList<String>();
        ui(() -> {
            DefaultFTubeRackModel m = new DefaultFTubeRackModel();
            m.addTube(new DefaultFTubeModel("USERS", 86));
            m.addTube(new DefaultFTubeModel("EIN_SEHR_LANGER_TABLESPACE_NAME", 4));
            m.addTube(new DefaultFTubeModel("TEMP", 0.1));
            rack.setModel(m);
            rack.addTubeRackListener(new FTubeRackListener() {
                @Override
                public void tubeClicked(int index, FTubeModel tube) {
                    events.add("klick " + index + " " + tube.getLabel());
                }

                @Override
                public void tubeHovered(int index, FTubeModel tube) { }

                @Override
                public void selectionCleared() {
                    events.add("leer");
                }
            });
            rack.setSize(600, 220);
            rack.setFitToSize(true);
            Rectangle b0 = rack.getTubeBounds(0);
            Rectangle b2 = rack.getTubeBounds(2);
            Rectangle b1 = rack.getTubeBounds(1);
            check("Angepasst füllen die Gläser die Höhe, bleiben schlank, rücken auseinander und stehen mittig: " + b0,
                    b0.height == 220 - 2 * rack.getPadY() - rack.getRackBaseHeight() - 32 && b0.width == 50
                    && b1.x - b0.x - b0.width == 2 * 50 + 40 && b2.x + b2.width + b0.x == 600);
            rack.setSize(300, 160);
            rack.setFitToSize(true);
            check("und passen sich einer neuen Größe an: " + rack.getTubeBounds(0), rack.getTubeBounds(0).height == 160 - 2 * rack.getPadY()
                    - rack.getRackBaseHeight() - 32 && rack.getTubeBounds(0).width < 50 && rack.getTubeBounds(3) == null);
            rack.setSize(600, 220);
            rack.setFitToSize(true);
            rack.finishAnimation();
            rack.setSelectedIndex(1);
            boolean set = rack.getSelectedIndex() == 1;
            rack.setSelectedIndex(7);
            check("Auswahl lässt sich setzen; ein ungültiger Index hebt sie auf", set && rack.getSelectedIndex() == -1 && events.isEmpty());
            rack.setBubblesEnabled(false);
            BufferedImage plain = paint(rack);
            rack.setSelectedIndex(1);
            BufferedImage chosen = paint(rack);
            Rectangle around = rack.getTubeBounds(1);
            around.grow(8, 8);
            Rectangle other = rack.getTubeBounds(2);
            check("Das gewählte Glas leuchtet, die anderen bleiben, wie sie sind",
                    differing(plain, chosen, around) > 150 && differing(plain, chosen, other) == 0);
            Rectangle b = rack.getTubeBounds(2);
            rack.simulateClickForTest(b.x + b.width / 2, b.y + b.height / 2);
            check("Ein Klick auf ein Glas wählt es und meldet es: " + events, rack.getSelectedIndex() == 2
                    && events.equals(Collections.singletonList("klick 2 TEMP")));
            rack.simulateClickForTest(3, 3);
            check("Ein Klick daneben hebt die Auswahl auf und meldet auch das", rack.getSelectedIndex() == -1
                    && events.size() == 2 && events.get(1).equals("leer"));
        });
    }

    private static void testDepthSounder() throws Exception {
        System.out.println("FDepthSounder");
        final FDepthSounder s = new FDepthSounder();
        final List<String> events = new ArrayList<String>();
        ui(() -> {
            List<FSoundingTrack> tracks = new ArrayList<FSoundingTrack>();
            FSoundingTrack a = new FSoundingTrack("TEMP");
            a.add(0.1, 0, "1").add(0.2, 0, "2").add(0.1, 0, "jetzt");
            FSoundingTrack b = new FSoundingTrack("USERS");
            b.add(81, 0, "1").add(84, 0, "2").add(86, 0, "jetzt");
            tracks.add(a);
            tracks.add(b);
            s.setModel(sounderModel(tracks, 100));
            s.setShowSwarms(false);
            s.addFDepthSounderListener(new FDepthSounderListener() {
                @Override
                public void profileRendered(int triangleCount, long renderMillis) { }

                @Override
                public void soundingSelected(int trackIndex, int soundingIndex, FSounding sounding) {
                    events.add(trackIndex + "/" + soundingIndex);
                }

                @Override
                public void soundingHovered(int trackIndex, int soundingIndex, FSounding sounding) { }

                @Override
                public void trackStatusChanged(int trackIndex, com.dan.fdepthsounder.FSoundingTrack track, FTrackStatus status) { }
            });
            s.setSize(800, 260);
            s.setRenderScale(1f);
            s.renderNow();
            s.setSelection(1, -1);
            boolean whole = s.getSelectedTrack() == 1 && s.getSelectedSounding() == -1;
            s.setSelection(0, 2);
            boolean one = s.getSelectedTrack() == 0 && s.getSelectedSounding() == 2;
            s.setSelection(5, 0);
            check("Auswahl: eine ganze Spur, eine Lotung, ungültig heißt keine", whole && one && s.getSelectedTrack() == -1
                    && s.getSelectedSounding() == -1 && events.isEmpty());
            BufferedImage plain = paint(s);
            s.setSelection(1, -1);
            BufferedImage track = paint(s);
            Point p = s.getSoundingLocation(1, 1);
            check("Die gewählte Spur zeigt ihren Grund als Leuchtlinie (" + differing(plain, track, new Rectangle(0, 0, 800, 260))
                    + " Punkte anders); die Lotung hat eine Lage: " + p, differing(plain, track, new Rectangle(0, 0, 800, 260)) > 300
                    && p != null && p.x > 0 && p.x < 800 && p.y > 0 && p.y < 260 && s.getSoundingLocation(4, 0) == null);
            s.simulateClickForTest(p.x, p.y);
            check("Ein Klick auf die Lotung wählt sie und meldet Spur und Lotung: " + events, events.equals(Collections.singletonList("1/1"))
                    && s.getSelectedTrack() == 1 && s.getSelectedSounding() == 1);
            boolean before = s.isHudShowsWorst();
            s.setHudShowsWorst(true);
            check("Die Anzeige kann von der Spur mit dem wenigsten Wasser sprechen (Vorgabe: die vorderste)",
                    !before && s.isHudShowsWorst() && b.getMinClearance() < a.getMinClearance());
        });
    }

    private static void testIceberg() throws Exception {
        System.out.println("FIcebergChart");
        final FIcebergChart c = new FIcebergChart();
        final List<Integer> picked = new ArrayList<Integer>();
        ui(() -> {
            DefaultFIcebergChartModel m = new DefaultFIcebergChartModel();
            m.add(new FIceberg("NETWORK_EDGES", 310, 140));
            m.add(new FIceberg("FILIALEN", 88, 52));
            m.layoutRing(2.6f);
            c.setModel(m);
            c.addFIcebergChartListener(new FIcebergChartListener() {
                @Override
                public void chartRendered(int triangleCount, long renderMillis) { }

                @Override
                public void icebergSelected(int index, FIceberg berg) {
                    picked.add(index);
                }

                @Override
                public void icebergHovered(int index, FIceberg berg) { }

                @Override
                public void waterlineCrossed(boolean underwater) { }
            });
            c.setSize(700, 320);
            c.renderNow();
            Point p = c.getIcebergLocation(1);
            check("Ein Eisberg hat nach dem Bild eine Lage auf dem Schirm: " + p, p != null && p.x > 0 && p.x < 700
                    && c.getIcebergLocation(9) == null);
            c.simulateClickForTest(p.x, p.y);
            check("Ein Klick darauf wählt ihn und meldet ihn", picked.equals(Collections.singletonList(1)) && c.getSelectedIndex() == 1);
        });
    }

    private static void testNetwork() throws Exception {
        System.out.println("FNetworkGraph");
        final FNetworkGraph g = new FNetworkGraph();
        final List<Long> clicked = new ArrayList<Long>();
        ui(() -> {
            DefaultFNetworkGraphModel m = new DefaultFNetworkGraphModel();
            FNetworkNode a = new FNetworkNode(31, "SID 31", 0, 0, 10, "x");
            FNetworkNode b = new FNetworkNode(44, "SID 44", 4, 0, 5, "y");
            m.addNode(a);
            m.addNode(b);
            m.addEdge(FNetworkEdge.directed(1, b, a, 1));
            g.setModel(m);
            g.setClusteringEnabled(false);
            g.addNetworkGraphListener(new FNetworkGraphListener() {
                @Override
                public void nodeClicked(FNetworkNode node) {
                    clicked.add(node.getId());
                }
            });
            g.setSize(500, 300);
            g.setView(2, 0, 40);
            paint(g);
            g.simulateClickForTest((int) g.toScreenX(4), (int) g.toScreenY(0));
            g.simulateClickForTest(5, 5);
            check("Ein Klick auf einen Knoten meldet ihn und wählt ihn; daneben passiert nichts: " + clicked,
                    clicked.equals(Collections.singletonList(44L)) && g.getSelectedNode() == b);
        });
    }

    private static double axisMax(FBarChart c) throws Exception {
        java.lang.reflect.Field f = FBarChart.class.getDeclaredField("axisMax");
        f.setAccessible(true);
        return f.getDouble(c);
    }

    private static void testBarAxis() throws Exception {
        System.out.println("FBarChart");
        ui(() -> {
            FBarChart c = new FBarChart();
            c.setNiceAxis(true);
            c.setSize(400, 240);
            DefaultFBarChartModel m = new DefaultFBarChartModel("x", new String[] {"VIEW", "PACKAGE BODY"});
            m.addDataset(new FBarChartDataset("Objekte", java.awt.Color.ORANGE, new double[] {1, 1}));
            c.setModel(m);
            paint(c);
            double plain = axisMax(c);
            c.setIntegerAxis(true);
            paint(c);
            double whole = axisMax(c);
            DefaultFBarChartModel m7 = new DefaultFBarChartModel("x", new String[] {"VIEW"});
            m7.addDataset(new FBarChartDataset("Objekte", java.awt.Color.ORANGE, new double[] {7}));
            c.setModel(m7);
            paint(c);
            check("Ganzzahlige Achse: zwei Objekte ergeben 0 bis 2, sieben 0 bis 8 (ohne: " + plain + ")",
                    plain != Math.rint(plain) && whole == 2 && axisMax(c) == 8 && c.isIntegerAxis());
        });
    }

    // ------------------------------------------------------------------ Verlauf und Abfragen

    private static void testHistory() {
        System.out.println("Verlauf");
        CockpitHistory h = new CockpitHistory(3);
        Map<String, Double> a = new java.util.LinkedHashMap<String, Double>();
        a.put("USERS", 81.0);
        a.put("SYSTEM", 4.0);
        h.record(1000, 3, 2, -1, true, a);
        h.record(2000, 4, 2, -1, true, a);
        Map<String, Double> b = new java.util.LinkedHashMap<String, Double>();
        b.put("SYSAUX", 50.0);
        b.put("USERS", 83.0);
        h.record(3000, 5, 3, -1, true, b);
        h.record(4000, 6, 4, 2, true, b);
        check("Drei Punkte passen hinein, der älteste fällt heraus", h.size() == 3 && h.get(0).getTime() == 2000
                && Arrays.equals(h.sessions(), new double[] {4, 5, 6}) && Arrays.equals(h.active(), new double[] {2, 3, 4}));
        check("Der letzte Punkt heißt „jetzt“, die anderen tragen ihre Uhrzeit", h.labels()[2].equals("jetzt")
                && h.labels()[0].matches("\\d\\d:\\d\\d:\\d\\d"));
        check("Sperren: unbekannt zählt als 0, und der Verlauf weiß, ob er sie je gesehen hat",
                Arrays.equals(h.blocked(), new double[] {0, 0, 2}) && h.knowsLocks());
        check("Tablespaces in der Reihenfolge des letzten Punkts, dann die älteren: " + h.tablespaces(),
                h.tablespaces().equals(Arrays.asList("SYSAUX", "USERS", "SYSTEM")) && h.storage(2, "USERS") == 83.0
                && Double.isNaN(h.storage(1, "SYSTEM")) && h.storage(0, "SYSTEM") == 4.0);
        h.record(5000, 1, 1, -1, false, Collections.singletonMap("USERS", 412.0));
        check("Ein Wechsel von Prozent zu MB beginnt den Verlauf neu", h.size() == 1 && !h.last().isPercent() && !h.knowsLocks());
        check("Ohne Angabe fasst der Verlauf eine Stunde bei „Auto“", new CockpitHistory().getCapacity() == 360);
    }

    private static boolean balanced(String sql) {
        int depth = 0;
        for (char c : sql.toCharArray()) {
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    private static void testSections() {
        System.out.println("Abfragen");
        CockpitSection seg = CockpitSection.of(CockpitSection.Kind.SEGMENTS);
        check("„Größte Objekte“ nennt zu jedem Segment seine Tabelle", seg.getColumns().length == 6 && seg.column("TABELLE") == 5
                && seg.getDbaSql().contains("dba_indexes") && seg.getDbaSql().contains("dba_lobs") && seg.getDbaSql().endsWith("ORDER BY s.rn")
                && seg.getOwnSql().contains("user_indexes") && !seg.getOwnSql().contains("dba_") && balanced(seg.getDbaSql())
                && balanced(seg.getOwnSql()));
        boolean shapes = true;
        for (boolean own : new boolean[] {false, true}) {
            for (boolean spatial : new boolean[] {false, true}) {
                String sql = CockpitSection.icebergSql(own, spatial);
                shapes &= sql.startsWith("SELECT * FROM (") && sql.endsWith("WHERE ROWNUM <= 12") && !sql.contains(";") && balanced(sql)
                        && sql.contains("GROUP BY t_owner, t_name") && sql.contains(own ? "user_segments" : "dba_segments")
                        && (own ? !sql.contains("dba_") : sql.contains("oracle_maintained = 'N'"))
                        && sql.contains("sdo_index_info") == spatial && sql.contains("LISTAGG(DISTINCT mdrt") == spatial;
            }
        }
        check("Eisberg-Abfrage in vier Fassungen: alle Benutzer oder nur die eigenen, mit oder ohne Spatial", shapes
                && CockpitSection.ICEBERG_COLUMNS.length == 6 && CockpitSection.ICEBERGS == 12
                && CockpitSection.icebergSql(false, true).contains("all_sdo_index_info")
                && CockpitSection.icebergSql(true, true).contains("user_sdo_index_info"));
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class Host implements CockpitView.Host {
        volatile SqlRunner runner;
        final List<String> statuses = new ArrayList<String>();
        String status = "";

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public void toWorksheet(String title, String sql) { }

        @Override
        public void status(String text) {
            status = text;
            statuses.add(text);
        }
    }

    private static int executed(FakeDb db) {
        synchronized (db.executed) {
            return db.executed.size();
        }
    }

    private static int icebergQueries(FakeDb db) {
        int n = 0;
        synchronized (db.executed) {
            for (String s : db.executed) {
                n += s.contains("GROUP BY t_owner, t_name") ? 1 : 0;
            }
        }
        return n;
    }

    private static void testCockpit(File home) throws Exception {
        System.out.println("Cockpit mit Bildern");
        final FakeDb db = new FakeDb();
        final Host host = new Host();
        final CockpitView[] vv = new CockpitView[1];
        ui(() -> {
            vv[0] = new CockpitView(host);
            vv[0].setSize(1200, 760);
            lay(vv[0]);
            CockpitPictures.Sessions s = (CockpitPictures.Sessions) vv[0].getShownPicture();
            check("Das Bild steht über dem Grid und sagt, solange nichts gelesen ist, warum: " + s.getNote(),
                    vv[0].isPictureVisible() && s != null && "Nicht verbunden".equals(s.getNote())
                    && vv[0].getPictureButton().getText().equals("Bild: an")
                    && Math.abs(vv[0].getSplit().getDividerPosition() - CockpitView.PICTURE_RATIO) < 1e-9);
        });
        final CockpitView v = vv[0];
        host.runner = new SqlRunner(open(db, "DEMO lokal"));

        // Sitzungen
        int before = executed(db);
        ui(v::refresh);
        boolean loaded = waitFor(() -> !v.isLoading(), 6000);
        final CockpitPictures.Sessions ses = (CockpitPictures.Sessions) v.getPicture(CockpitSection.Kind.SESSIONS);
        // seit Phase 26: Die erste Auffrischung fragt für „Oracle Text“ auch die DBA-Sichten und die Probe (zwei mehr)
        check("Eine Auffrischung: sieben Abfragen (beim ersten Mal neun), keine weitere für ein Bild, ein Messpunkt im Verlauf",
                loaded && executed(db) == before + 9 && v.getHistory().size() == 1 && ses.getNote() == null);
        ui(() -> {
            FParticleGaugeModel g = ses.getGauge().getModel();
            check("Sitzungen: Nixie-Röhren zählen 3, das Instrument zeigt 2 aktive auf einer Skala bis 3: " + ses.describe(),
                    ses.getNixie().getValue() == 3 && g.getValue() == 2 && g.getMaximum() == 3 && ses.getGauge().getMajorTicks() == 3
                    && ses.getCurve().getModel().getCategories().size() == 1);
        });
        db.extraSessions = 2;
        db.usersPercent = "84.0";
        ui(v::refresh);
        waitFor(() -> !v.isLoading(), 6000);
        ui(() -> {
            FCurveLineChartModel m = ses.getCurve().getModel();
            check("Nach der zweiten Auffrischung: 5 Sitzungen, 4 aktiv, die Kurve hat zwei Punkte und drei Linien: " + ses.describe(),
                    v.getHistory().size() == 2 && ses.getNixie().getValue() == 5 && ses.getGauge().getModel().getValue() == 4
                    && m.getCategories().size() == 2 && m.getCategories().get(1).equals("jetzt") && m.getSeriesList().size() == 3
                    && m.getSeriesList().get(2).getName().equals("blockiert")
                    && ses.describe().equals("Sitzungen 5, davon 4 aktiv; Verlauf 2 Punkte"));
            ses.pickActive();
            check("Ein Klick auf das Instrument wählt die aktiven Sitzungen im Grid: " + host.status,
                    Arrays.equals(sorted(v.getGrid().getSelectedRows()), new int[] {0, 1, 3, 4})
                    && host.status.equals("Aktive Sitzungen: 4 Zeilen im Grid gewählt"));
            ses.pickAll();
            check("ein Klick auf die Röhren alle", v.getGrid().getSelectedRows().length == 5);
            Object model = ses.getCurve().getModel();
            v.select(CockpitSection.Kind.LOCKS);
            v.select(CockpitSection.Kind.SESSIONS);
            check("Dieselben Zahlen zeichnen das Bild nicht neu", ses.getCurve().getModel() == model);
        });
        check("Runde Skala des Instruments: höchstens sechs Schritte (6 → 1, 7 → 2, 12 → 2, 130 → 25, 1000 → 200)",
                niceStep(6) == 1 && niceStep(7) == 2 && niceStep(12) == 2 && niceStep(130) == 25 && niceStep(1000) == 200);

        // Sperren
        ui(() -> {
            v.select(CockpitSection.Kind.LOCKS);
            lay(v);
            CockpitPictures.Locks locks = (CockpitPictures.Locks) v.getShownPicture();
            FNetworkNode blocker = locks.getNode(31);
            FNetworkNode waiter = locks.getNode(44);
            FNetworkEdge e = locks.getGraph().getModel().getEdges().get(0);
            check("Sperren als Wartegraph: SID 44 wartet auf SID 31, die Welle läuft zum Blockierer: " + locks.describe(),
                    blocker != null && waiter != null && blocker.getCategory().equals(CockpitPictures.Locks.BLOCKER)
                    && waiter.getCategory().equals(CockpitPictures.Locks.WAITER) && blocker.getLon() < waiter.getLon()
                    && blocker.getValue() > waiter.getValue() && e.getFrom() == waiter && e.getTo() == blocker
                    && Math.abs(e.getFlow() - (0.25 + 125 / 600.0)) < 1e-9 && blocker.getName().equals("SID 31 · DEMO")
                    && "125 s".equals(waiter.get("wartet")));
            check("Die Legende sagt, wer wie lange wartet", locks.getLegend().isVisible()
                    && "1 Sitzung wartet, die längste seit 125 s".equals(locks.getLegend().getInfo()));
            FNetworkGraph g = locks.getGraph();
            paint(g);
            g.simulateClickForTest((int) g.toScreenX(blocker.getLon()), (int) g.toScreenY(blocker.getLat()));
            check("Ein Klick auf den Blockierer wählt seine Zeile im Grid: " + host.status,
                    Arrays.equals(v.getGrid().getSelectedRows(), new int[] {0}) && host.status.equals("Sitzung 31: 1 Zeile im Grid gewählt"));
            v.getGrid().getTable().clearSelection();
            v.getGrid().selectRow(0);
            check("Eine Zeile im Grid hebt den Wartenden im Graph hervor", g.getSelectedNode() == waiter);
        });

        // Speicher
        ui(() -> {
            v.select(CockpitSection.Kind.STORAGE);
            lay(v);
            CockpitPictures.Storage st = (CockpitPictures.Storage) v.getShownPicture();
            FTubeRack tubes = st.getTubes();
            DefaultFTubeModel users = (DefaultFTubeModel) tubes.getModel().getTube(0);
            check("Speicher: je Tablespace ein Reagenzglas, die vollsten zuerst: " + st.describe(), st.getMode() == CockpitPictures.Storage.TUBES
                    && st.getTubeNames().equals(Arrays.asList("USERS", "SYSTEM", "TEMP")) && users.getValue() == 84.0
                    && users.getMaximum() == 100 && users.getUnit().equals("%") && tubes.isFitToSize() && tubes.getParent() != null
                    && st.getSounder().getParent() == null);
            check("Die Flüssigkeit trägt die Ampel: USERS (84 %) gelb, SYSTEM grün",
                    users.getLiquidColorTop().equals(com.dan.fstyle.FColors.lighten(com.dan.oradev.app.OraLook.warn(), 0.18f))
                    && ((DefaultFTubeModel) tubes.getModel().getTube(1)).getLiquidColorTop().equals(
                            com.dan.fstyle.FColors.lighten(com.dan.oradev.app.OraLook.ok(), 0.18f)));
            v.getGrid().selectRow(1);
            check("Eine Zeile im Grid wählt ihr Glas und ihre Spur im Echolot",
                    tubes.getSelectedIndex() == 1 && st.getSounder().getSelectedTrack() == st.getTrackNames().indexOf("SYSTEM"));
            Rectangle b = tubes.getTubeBounds(2);
            tubes.simulateClickForTest(b.x + b.width / 2, b.y + b.height / 2);
            check("Ein Klick auf ein Glas wählt seine Zeile: " + host.status, Arrays.equals(v.getGrid().getSelectedRows(), new int[] {2})
                    && host.status.equals("Tablespace TEMP: 1 Zeile im Grid gewählt"));
            st.setMode(CockpitPictures.Storage.SOUNDER);
            lay(v);
        });
        ui(() -> {
            // die Größenänderung des Echolots ist jetzt verarbeitet
            CockpitPictures.Storage st = (CockpitPictures.Storage) v.getShownPicture();
            FTubeRack tubes = st.getTubes();
            FDepthSounder s = st.getSounder();
            FDepthSounderModel m = s.getModel();
            FSoundingTrack usersTrack = m.getTrack(2);
            check("Verlauf als Echolot: der leerste Tablespace vorn, der vollste hinten, je Messung eine Lotung: " + st.describe(),
                    s.getParent() != null && tubes.getParent() == null && st.getTrackNames().equals(Arrays.asList("TEMP", "SYSTEM", "USERS"))
                    && m.getScale() == 100 && usersTrack.getSoundingCount() == 2 && usersTrack.getSounding(0).getBaseline() == 81.3
                    && usersTrack.getSounding(1).getBaseline() == 84.0 && usersTrack.getSounding(1).getLabel().equals("jetzt")
                    && s.isHudShowsWorst() && !s.isShowSwarms());
            check("Der Grund von USERS steht so hoch, dass es eng wird; TEMP ist frei",
                    usersTrack.getStatus() == FTrackStatus.WATCH && m.getTrack(0).getStatus() == FTrackStatus.CLEAR);
            check("Ein breites, flaches Bild bekommt ein längeres Profil: " + s.getProfileLength(),
                    s.getWidth() > 1000 && s.getProfileLength() > 20);
            s.setRenderScale(1f);
            s.renderNow();
            Point p = s.getSoundingLocation(2, 1);
            s.simulateClickForTest(p.x, p.y);
            check("Ein Klick auf eine Lotung wählt die Zeile ihres Tablespace: " + host.status,
                    Arrays.equals(v.getGrid().getSelectedRows(), new int[] {0}) && host.status.equals("Tablespace USERS: 1 Zeile im Grid gewählt"));
        });

        // Größte Objekte
        db.moreSegments = true;
        before = executed(db);
        ui(() -> v.select(CockpitSection.Kind.SEGMENTS));
        boolean bergs = waitFor(() -> !v.isIcebergLoading(), 6000);
        final CockpitPictures.Segments seg = (CockpitPictures.Segments) v.getPicture(CockpitSection.Kind.SEGMENTS);
        check("Erst wenn „Größte Objekte“ gezeigt wird, fragt das Bild nach den Eisbergen – einmal: " + seg.describe(),
                bergs && executed(db) == before + 1 && icebergQueries(db) == 1 && seg.getBergs().size() == 2);
        ui(() -> {
            Object model = seg.getChart().getModel();
            v.select(CockpitSection.Kind.INVALID);
            v.select(CockpitSection.Kind.SEGMENTS);
            check("Zurück zum Abschnitt: keine neue Frage, dieselbe Szene", icebergQueries(db) == 1 && seg.getChart().getModel() == model);
        });
        final int beforeRefresh = executed(db);
        ui(v::refresh);
        waitFor(() -> !v.isLoading() && !v.isIcebergLoading() && icebergQueries(db) == 2, 6000);
        ui(() -> {
            FIcebergChartModel m = seg.getChart().getModel();
            // seit Phase 26 fragt „Aktualisieren“ für „Oracle Text“ auch die DBA-Sichten und die Probe (zwei mehr)
            check("Auffrischen bei gezeigtem Bild: sieben Abfragen (+2 für Oracle Text) und die Eisberge dazu",
                    executed(db) == beforeRefresh + 10
                    && icebergQueries(db) == 2);
            check("Je Tabelle ein Eisberg: Tabelle über Wasser, Indizes (auch der räumliche) und LOBs darunter: " + seg.describe(),
                    m.getIcebergCount() == 2 && m.getIceberg(0).getLabel().equals("NETWORK_EDGES") && m.getIceberg(0).getVisibleValue() == 310.5
                    && m.getIceberg(0).getHiddenValue() == 142.5 && m.getIceberg(1).getHiddenValue() == 52.4
                    && m.getIceberg(1).getInfo().equals("ALDI.FILIALEN: Tabelle 88 MB · Indizes 12,4 MB · LOBs 40 MB"));
            check("Zu einem Eisberg gehören im Grid die Tabelle, ihr Index, die Spatial-Indextabelle bzw. das LOB-Segment",
                    Arrays.equals(seg.rowsOf(0), new int[] {0, 1, 3}) && Arrays.equals(seg.rowsOf(1), new int[] {2, 4})
                    && seg.rowsOf(7).length == 0);
            lay(v);
            seg.getChart().setRenderScale(1f);
            seg.getChart().renderNow();
            Point p = seg.getChart().getIcebergLocation(1);
            seg.getChart().simulateClickForTest(p.x, p.y);
            check("Ein Klick auf einen Eisberg wählt seine Segmente im Grid: " + host.status,
                    Arrays.equals(sorted(v.getGrid().getSelectedRows()), new int[] {2, 4})
                    && host.status.equals("Tabelle ALDI.FILIALEN: 2 Zeilen im Grid gewählt"));
            v.getGrid().getTable().clearSelection();
            v.getGrid().selectRow(3);
            check("Die Zeile der Spatial-Indextabelle hebt den Eisberg ihrer Tabelle hervor", seg.getChart().getSelectedIndex() == 0);
        });
        ui(v::simulateAutoRefreshForTest);
        waitFor(() -> !v.isLoading(), 6000);
        Thread.sleep(200);
        check("„Auto“ fragt nicht alle zehn Sekunden nach den Eisbergen, sondern höchstens einmal in der Minute",
                icebergQueries(db) == 2 && !v.isIcebergLoading() && seg.getBergs().size() == 2);
        db.spatial = false;
        ui(v::refresh);
        waitFor(() -> !v.isLoading() && !v.isIcebergLoading() && icebergQueries(db) == 4, 6000);
        ui(() -> check("Ohne Spatial fragt das Bild noch einmal ohne dessen Sichten; die Indextabelle schwimmt dann allein: "
                + seg.describe(), seg.getBergs().size() == 3 && seg.getBergs().get(2)[1].equals("MDRT_1A2B$")
                && seg.getProblem() == null && seg.getNote() == null));
        db.spatial = true;

        // Ungültige Objekte
        ui(() -> {
            v.select(CockpitSection.Kind.INVALID);
            lay(v);
            CockpitPictures.Invalid inv = (CockpitPictures.Invalid) v.getShownPicture();
            FBarChart c = inv.getChart();
            check("Ungültige Objekte: je Art ein Balken auf einer ganzzahligen Achse: " + inv.describe(),
                    inv.getTypes().equals(Arrays.asList("PACKAGE BODY", "VIEW")) && c.isIntegerAxis()
                    && c.getModel().getDatasets().get(0).getValue(1) == 1);
            paint(c);
            Rectangle r = c.getCategoryBounds(1);
            c.simulateClickForTest(r.x + r.width / 2, r.y + r.height / 2);
            check("Ein Klick auf einen Balken wählt die Objekte dieser Art: " + host.status,
                    Arrays.equals(v.getGrid().getSelectedRows(), new int[] {0}) && host.status.equals("VIEW: 1 Zeile im Grid gewählt"));
            v.getGrid().selectRow(1);
            check("Eine Zeile im Grid hebt den Balken ihrer Art hervor", c.getSelectedCategory() == 0);
        });

        // Teure Anweisungen
        ui(() -> {
            v.select(CockpitSection.Kind.TOP_SQL);
            lay(v);
            CockpitPictures.TopSql top = (CockpitPictures.TopSql) v.getShownPicture();
            FBarChart c = top.getChart();
            check("Teure Anweisungen: Laufzeit und CPU-Zeit je SQL_ID: " + top.describe(), c.getModel().getDatasets().size() == 2
                    && Arrays.equals(c.getModel().getCategoryNames(), new String[] {"7abc123def456", "9xyz"})
                    && c.getModel().getDatasets().get(0).getValue(0) == 48.2 && c.getModel().getDatasets().get(1).getValue(1) == 2.2);
            paint(c);
            Rectangle r = c.getCategoryBounds(1);
            c.simulateClickForTest(r.x + r.width / 2, r.y + r.height / 2);
            check("Ein Klick auf eine Anweisung wählt ihre Zeile", Arrays.equals(v.getGrid().getSelectedRows(), new int[] {1})
                    && host.status.equals("Anweisung 9xyz: 1 Zeile im Grid gewählt"));
        });

        // Einklappen, ziehen, merken
        ui(() -> {
            v.select(CockpitSection.Kind.SEGMENTS);
            v.setPictureVisible(false);
            check("Eingeklappt steht kein Bild mehr da und der Knopf sagt es", !v.isPictureVisible() && v.getShownPicture() == null
                    && v.getSplit().getDividerPosition() == 0.0 && v.getPictureButton().getText().equals("Bild: aus")
                    && seg.getComponent().getParent() == null);
        });
        before = executed(db);
        int icebergsBefore = icebergQueries(db);
        ui(v::refresh);
        waitFor(() -> !v.isLoading(), 6000);
        Thread.sleep(200);
        check("Eingeklappt fragt das Bild nichts: nur die sieben Abfragen (+2 für Oracle Text)", executed(db) == before + 9
                && icebergQueries(db) == icebergsBefore);
        ui(() -> v.setPictureVisible(true));
        waitFor(() -> !v.isIcebergLoading() && icebergQueries(db) == icebergsBefore + 1, 6000);
        ui(() -> {
            check("Wieder eingeblendet: alte Höhe, und die Eisberge kommen nach", v.isPictureVisible()
                    && Math.abs(v.getSplit().getDividerPosition() - CockpitView.PICTURE_RATIO) < 1e-9 && v.getShownPicture() == seg
                    && icebergQueries(db) == icebergsBefore + 1);
            v.getSplit().setDividerPosition(0.6);
            boolean dragged = Math.abs(v.getPictureRatio() - 0.6) < 1e-9 && v.isPictureVisible();
            v.getSplit().setDividerPosition(0.0);
            check("Die Trennlinie gezogen: Die Höhe gilt; ganz nach oben gezogen ist das Bild eingeklappt", dragged && !v.isPictureVisible()
                    && v.getPictureButton().getText().equals("Bild: aus") && Math.abs(v.getPictureRatio() - 0.6) < 1e-9);
            v.setPictureVisible(true);
        });
        final Settings settings = new Settings(new File(home, "cockpit15.properties"));
        ui(() -> {
            ((CockpitPictures.Storage) v.getPicture(CockpitSection.Kind.STORAGE)).setMode(CockpitPictures.Storage.SOUNDER);
            v.setPictureVisible(false);
            v.saveState(settings);
            settings.save();
            Settings again = new Settings(new File(home, "cockpit15.properties"));
            CockpitView w = new CockpitView(new Host());
            w.restoreState(again);
            check("Höhe, Zustand und Art des Speicher-Bildes werden gemerkt", !w.isPictureVisible()
                    && Math.abs(w.getPictureRatio() - 0.6) < 1e-9 && again.getInt("cockpit.speicher", 0) == 1
                    && ((CockpitPictures.Storage) w.getPicture(CockpitSection.Kind.STORAGE)).getMode() == CockpitPictures.Storage.SOUNDER);
            v.setPictureVisible(true);
        });

        // andere Verbindung, eigene Sicht
        SqlRunner first = host.runner;
        host.runner = new SqlRunner(open(db, "andere"));
        ui(v::refresh);
        waitFor(() -> !v.isLoading(), 6000);
        check("Eine andere Verbindung beginnt einen neuen Verlauf", v.getHistory().size() == 1);
        db.dba = false;
        ui(() -> v.select(CockpitSection.Kind.LOCKS));
        ui(v::refresh);
        waitFor(() -> !v.isLoading() && !v.isIcebergLoading(), 6000);
        ui(() -> {
            CockpitPictures.Locks locks = (CockpitPictures.Locks) v.getShownPicture();
            check("Ohne DBA-Rechte sagt das Bild der Sperren, was fehlt: " + locks.getNote(),
                    "Ohne Leserecht auf V$SESSION sind die Sperren nicht zu sehen.".equals(locks.getNote()));
            v.select(CockpitSection.Kind.STORAGE);
            CockpitPictures.Storage st = (CockpitPictures.Storage) v.getShownPicture();
            st.setMode(CockpitPictures.Storage.TUBES);
            DefaultFTubeModel t = (DefaultFTubeModel) st.getTubes().getModel().getTube(0);
            check("Speicher in der eigenen Sicht: Gläser in MB, der Verlauf beginnt in MB neu: " + st.describe(),
                    t.getUnit().equals("MB") && t.getValue() == 412 && t.getMaximum() == Math.ceil(412 * 1.15)
                    && v.getHistory().size() == 1 && !v.getHistory().last().isPercent());
        });
        ui(() -> v.select(CockpitSection.Kind.SEGMENTS));
        waitFor(() -> !v.isIcebergLoading() && seg.getBergs().size() == 1, 6000);
        ui(() -> check("Die Eisberge der eigenen Objekte kommen aus USER_SEGMENTS: " + seg.describe(), seg.getBergs().size() == 1
                && seg.getBergs().get(0)[5].equals("MDRT_1A2B$") && lastIceberg(db).contains("USER_SEGMENTS")));
        host.runner.shutdown();
        first.shutdown();
    }

    private static String lastIceberg(FakeDb db) {
        synchronized (db.executed) {
            for (int i = db.executed.size() - 1; i >= 0; i--) {
                if (db.executed.get(i).contains("GROUP BY t_owner, t_name")) {
                    return db.executed.get(i).toUpperCase();
                }
            }
        }
        return "";
    }

    private static int niceStep(int max) throws Exception {
        java.lang.reflect.Method m = CockpitPictures.Sessions.class.getDeclaredMethod("niceStep", int.class);
        m.setAccessible(true);
        return (Integer) m.invoke(null, max);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(final Component c, String name) {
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
        db.moreSegments = true;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw15-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw15.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        ui(() -> w[0].getBefehle().finde("view.cockpit").ausfuehren());
        final CockpitView cv = w[0].getCockpitView();
        check("Alt+9: Das Cockpit liest und zeigt über dem Grid das Bild der Sitzungen",
                waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_COCKPIT) && !cv.isLoading() && cv.getHistory().size() == 1, 6000)
                && cv.getShownPicture() instanceof CockpitPictures.Sessions && cv.getShownPicture().getComponent().isShowing()
                && cv.getShownPicture().getComponent().getHeight() > 120);
        shot(w[0].getFrame().getRootPane(), "cockpit_sitzungen");
        for (CockpitSection.Kind k : new CockpitSection.Kind[] {CockpitSection.Kind.LOCKS, CockpitSection.Kind.STORAGE,
            CockpitSection.Kind.SEGMENTS, CockpitSection.Kind.INVALID, CockpitSection.Kind.TOP_SQL}) {
            ui(() -> cv.select(k));
            if (k == CockpitSection.Kind.SEGMENTS) {
                waitFor(() -> !cv.isIcebergLoading(), 6000);
            }
            shot(w[0].getFrame().getRootPane(), "cockpit_" + k.name().toLowerCase());
        }
        ui(() -> {
            cv.select(CockpitSection.Kind.STORAGE);
            ((CockpitPictures.Storage) cv.getShownPicture()).setMode(CockpitPictures.Storage.SOUNDER);
        });
        shot(w[0].getFrame().getRootPane(), "cockpit_speicher_verlauf");
        ui(() -> {
            w[0].setTheme(Thema.NAUTIK);
            cv.select(CockpitSection.Kind.SEGMENTS);
        });
        shot(w[0].getFrame().getRootPane(), "cockpit_eisberge_nautik");
        ui(() -> {
            w[0].setTheme(Thema.LABOR);
            cv.getPictureButton().doClick();
        });
        check("Der Knopf „Bild“ klappt das Bild ein", waitFor(() -> !cv.isPictureVisible() && cv.getShownPicture() == null, 3000));
        ui(() -> w[0].shutdown());
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Beim Beenden merkt sich das Programm Bild und Speicher-Ansicht", saved.contains("cockpit.bild=0")
                && saved.contains("cockpit.speicher=1") && saved.contains("cockpit.bild.anteil="));
        ui(() -> w[0].getFrame().dispose());
        final MainWindow[] w2 = new MainWindow[1];
        ui(() -> w2[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                new PsSession(Collections.singletonList(Phase6SmokeTest.fake()))));
        check("Beim nächsten Start ist das Bild eingeklappt wie zuletzt", !w2[0].getCockpitView().isPictureVisible());
        ui(() -> {
            w2[0].shutdown();
            w2[0].getFrame().dispose();
        });
    }
}
