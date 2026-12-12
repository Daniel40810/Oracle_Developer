package com.dan.oradev;

import com.dan.fbubblechart.DefaultFGravityBubbleChartModel;
import com.dan.fbubblechart.FBubbleEntry;
import com.dan.fbubblechart.FGravityBubbleChart;
import com.dan.fdataterrain.DefaultFTerrainModel;
import com.dan.fdataterrain.FDataTerrain;
import com.dan.fdataterrain.FDataTerrainListener;
import com.dan.fphongscatter3d.DefaultFScatterDataModel;
import com.dan.fphongscatter3d.FPhongScatter3D;
import com.dan.fphongscatter3d.FScatterPoint;
import com.dan.fradarchart.DefaultFRadarChartModel;
import com.dan.fradarchart.FRadarChart;
import com.dan.fradarchart.FRadarDimension;
import com.dan.fradarchart.FRadarSeries;
import com.dan.oradev.chart.ChartBucket;
import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fhistogram.DefaultFHistogramModel;
import com.dan.fhistogram.FHistogram;
import com.dan.fhistogram.FHistogramBeanInfo;
import com.dan.fhistogram.FHistogramScale;
import com.dan.fhistogram.FHistogramStyler;
import com.dan.fscatterchart.DefaultFScatterChartModel;
import com.dan.fscatterchart.FScatterChart;
import com.dan.fscatterchart.FScatterChartBeanInfo;
import com.dan.fscatterchart.FScatterChartStyler;
import com.dan.fscatterchart.FScatterMarker;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.chart.ChartAgg;
import com.dan.oradev.chart.ChartBasis;
import com.dan.oradev.chart.ChartBins;
import com.dan.oradev.chart.ChartData;
import com.dan.oradev.chart.ChartFace;
import com.dan.oradev.chart.ChartFaces;
import com.dan.oradev.chart.ChartKind;
import com.dan.oradev.chart.ChartLoader;
import com.dan.oradev.chart.ChartSpec;
import com.dan.oradev.chart.ChartSql;
import com.dan.oradev.chart.ChartView;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.beans.BeanInfo;
import java.io.File;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 14: Auswahl und Klick in FRadarChart,
 * FGravityBubbleChart, FDataTerrain und FPhongScatter3D; „Aufteilen" nach
 * einer zweiten Spalte im Rechenkern und in der verdichtenden Abfrage
 * (Speicher gegen Datenbank); Radar, Blasen, Gelände und Raum als Arten der
 * Diagramm-Ansicht. Die Datenbank ist ein Stellvertreter, der die Abfrage mit
 * zwei Schlüsseln wirklich ausrechnet; gegen die echte prüft {@link Phase14Check}.
 */
public final class Phase14SmokeTest {

    private static int passed;
    private static int failed;

    private Phase14SmokeTest() { }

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

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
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
        final File home = Files.createTempDirectory("oradev-test14").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

testComponents();
        testSplit();
        testRows();
        testSqlAndLoader();
        testFaces();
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

    private static ResultCursor.Column col(String name, int type) {
        String tn = type == Types.NUMERIC ? "NUMBER" : type == Types.TIMESTAMP ? "DATE" : "VARCHAR2";
        return new ResultCursor.Column(name, tn, type);
    }

    private static Cell num(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.NUMBER);
    }

    private static Cell txt(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.TEXT);
    }

    private static ResultCursor cursor(List<ResultCursor.Column> cols, Cell[]... rows) {
        return ResultCursor.memory("test14", cols, Arrays.asList(rows));
    }

    private static ChartSpec spec(ChartKind kind, int category, int... values) {
        ChartSpec s = new ChartSpec();
        s.setKind(kind);
        s.setCategory(category);
        s.setValues(values);
        return s;
    }

    private static ChartData local(ResultCursor c, ChartSpec s, int... selection) {
        final ChartData[] out = new ChartData[1];
        ChartLoader.load(c, s, selection, null, null, d -> out[0] = d);
        return out[0];
    }

    private static BufferedImage paint(java.awt.Component c, int w, int h) {
        c.setSize(w, h);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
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

    private static int opaque(java.awt.Image image, int dim) {
        BufferedImage img = new BufferedImage(dim, dim, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        int n = 0;
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                n += (img.getRGB(x, y) >>> 24) > 8 ? 1 : 0;
            }
        }
        return n;
    }

    private static ResultCursor open(SqlRunner runner, final String sql) throws Exception {
        final ResultCursor[] out = new ResultCursor[1];
        final boolean[] done = new boolean[1];
        ui(() -> runner.run(new Object(), Collections.singletonList(new SqlStatement(sql, 0, sql.length(), SqlStatement.Kind.QUERY,
                "SELECT")), false, new RunListener() {
                    @Override
                    public void statementStarted(SqlStatement statement, int index, int total) { }

                    @Override
                    public void message(Tone tone, String text) { }

                    @Override
                    public void resultSet(ResultCursor cursor) {
                        out[0] = cursor;
                    }

                    @Override
                    public void statementFailed(SqlStatement statement, OraError error) { }

                    @Override
                    public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

                    @Override
                    public void finished(int statements, int errors, long millis, boolean cancelled) {
                        done[0] = true;
                    }
                }));
        waitFor(() -> done[0], 8000);
        return out[0];
    }

    private static OraSession session(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static ChartData load(ResultCursor c, ChartSpec s, SqlRunner runner, Map<String, List<String[]>> cache) throws Exception {
        final ChartData[] out = new ChartData[1];
        ui(() -> ChartLoader.load(c, s, null, runner, cache, d -> out[0] = d));
        waitFor(() -> out[0] != null, 8000);
        return out[0];
    }

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(2500);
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

    /** Zählt die kräftig gefärbten Bildpunkte: ein Maß dafür, wie viele Punkte der Streuung schon dastehen. */
    private static int coloredDots(BufferedImage img) {
        int n = 0;
        if (img == null) {
            return 0;
        }
        for (int y = 0; y < img.getHeight(); y += 2) {
            for (int x = 0; x < img.getWidth(); x += 2) {
                int p = img.getRGB(x, y);
                int r = (p >> 16) & 255;
                int g = (p >> 8) & 255;
                int b = p & 255;
                n += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 90 ? 1 : 0;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ Testdaten

    private static final String[] ORTE = {"Niendorf", "Timmendorfer Strand", "Scharbeutz", "Travemünde", "Neustadt", "Grömitz",
        "Haffkrug", "Sierksdorf"};
    private static final String[] ARTEN = {"Hotel", "Ferienwohnung", "Camping", "Pension", "Hausboot", "Hütte", "Zelt"};
    private static final int ORT = 0;
    private static final int ART = 1;
    private static final int TAG = 2;
    private static final int GAESTE = 3;
    private static final int UMSATZ = 4;
    private static final int TIEFE = 5;
    private static final int STUFE = 6;

    private static String art(int i, int arten) {
        return i % 11 == 0 ? null : ARTEN[(i / 8) % arten];
    }

    private static int gaeste(int i) {
        return 10 + (i * 37) % 90;
    }

    /** ORT, ART, TAG, GAESTE, UMSATZ, TIEFE, STUFE: jede elfte Zeile ohne ART, jede dreizehnte ohne UMSATZ. */
    private static ResultCursor stays(int n, int arten) {
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < n; i++) {
            rows.add(new Cell[] {txt(ORTE[i % 8]), txt(art(i, arten)),
                new Cell(String.format("%04d-%02d-%02d", 2024 + i % 3, 1 + i % 12, 1 + i % 27), Cell.Kind.DATE),
                num(String.valueOf(gaeste(i))), num(i % 13 == 0 ? null : String.valueOf(100 + (i * 53) % 400)),
                num(String.valueOf(((i * 7) % 50) / 2.0)), num(String.valueOf(i % 3))});
        }
        return ResultCursor.memory("test14", Arrays.asList(col("ORT", Types.VARCHAR), col("ART", Types.VARCHAR), col("TAG", Types.TIMESTAMP),
                col("GAESTE", Types.NUMERIC), col("UMSATZ", Types.NUMERIC), col("TIEFE", Types.NUMERIC), col("STUFE", Types.NUMERIC)), rows);
    }

    private static ChartSpec split(ChartKind kind, int category, int split, ChartAgg agg, int... values) {
        ChartSpec s = spec(kind, category, values);
        s.setSplit(split);
        s.setAgg(agg);
        return s;
    }

    private static int series(ChartData d, String name) {
        for (int s = 0; s < d.getSeriesCount(); s++) {
            if (d.getSeriesName(s).equals(name)) {
                return s;
            }
        }
        return -1;
    }

    private static String names(ChartData d) {
        StringBuilder sb = new StringBuilder("[");
        for (int s = 0; s < d.getSeriesCount(); s++) {
            sb.append(s == 0 ? "" : ", ").append(d.getSeriesName(s));
        }
        return sb.append(']').toString();
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    // ------------------------------------------------------------------ FStyle

    private static void testComponents() throws Exception {
        System.out.println("FStyle: Auswahl und Klick in Radar, Blasen, Gelände und Raum");
        final List<String> events = new ArrayList<String>();
        final FRadarChart[] radar = new FRadarChart[1];
        final BufferedImage[] img = new BufferedImage[4];
        final Point[] at = new Point[3];
        ui(() -> {
            DefaultFRadarChartModel m = new DefaultFRadarChartModel();
            String[] dims = {"Niendorf", "Timmendorfer Strand an der Ostsee", "Scharbeutz", "Travemünde", "Neustadt", "Grömitz"};
            for (String d : dims) {
                m.addDimension(FRadarDimension.of(d, 0, 100));
            }
            m.addSeries(FRadarSeries.of("Hotel", new Color(0x00B5AD), 80, 40, 65, 90, 30, 55));
            m.addSeries(FRadarSeries.of("Camping", new Color(0xE8A33D), 20, 70, 35, 10, 60, 45));
            radar[0] = new FRadarChart(m);
            radar[0].setAnimated(false);
            radar[0].setShowRingValues(true);
            radar[0].addFRadarChartListener((source, dimension) -> events.add("radar " + dimension));
            img[0] = paint(radar[0], 480, 420);
            radar[0].setSelectedDimension(3);
            img[1] = paint(radar[0], 480, 420);
            at[0] = radar[0].getDimensionPoint(0);
            at[1] = radar[0].getDimensionPoint(4);
        });
        check("FRadarChart: setSelectedDimension zeichnet Strahl und Wertetafel und meldet nichts; die Achsen liegen im Kreis: " + at[0] + " "
                + at[1], events.isEmpty() && radar[0].getSelectedDimension() == 3 && differing(img[0], img[1], new Rectangle(0, 0, 480, 420)) > 400
                && at[0] != null && at[1] != null && at[0].y < 120 && at[1].y > at[0].y + 150 && radar[0].getDimensionPoint(6) == null);
        ui(() -> {
            Point p = radar[0].getDimensionPoint(4);
            // ein Stück einwärts auf der Achse, und einmal weit außerhalb des Netzes
            radar[0].simulateClickForTest((p.x + 240) / 2, (p.y + 193) / 2);
            radar[0].simulateClickForTest(4, 4);
            radar[0].setSelectedDimension(99);
        });
        check("  … ein Klick wählt die nächste Achse und meldet, einer außerhalb hebt auf: " + events, events.equals(Arrays.asList("radar 4",
                "radar -1")) && radar[0].getSelectedDimension() == -1);
        ui(() -> {
            radar[0].setAnimated(true);
            radar[0].setModel(radar[0].getModel());
            radar[0].finishAnimation();
            img[2] = paint(radar[0], 480, 420);
            radar[0].setAnimated(false);
        });
        check("  … finishAnimation zeigt sofort das fertige Netz", differing(img[0], img[2], new Rectangle(0, 0, 480, 420)) < 400);

        events.clear();
        final FGravityBubbleChart[] bubbles = new FGravityBubbleChart[1];
        final boolean[] ok = new boolean[6];
        ui(() -> {
            DefaultFGravityBubbleChartModel m = new DefaultFGravityBubbleChartModel();
            for (int i = 0; i < 9; i++) {
                m.add(new FBubbleEntry("Blase " + i, 10 + i * 12, new Color(0x00B5AD), new Color(0x004040), i % 2 == 0 ? "gerade" : "ungerade"));
            }
            bubbles[0] = new FGravityBubbleChart(m);
            bubbles[0].setSize(520, 420);
            bubbles[0].addFGravityBubbleChartListener((source, index) -> events.add("blase " + index));
            bubbles[0].finishAnimation();
            img[0] = paint(bubbles[0], 520, 420);
            // nach dem Setzen überlappt keine Blase eine andere um mehr als einen Hauch, und alle liegen in der Fläche
            ok[0] = true;
            for (int i = 0; i < 9; i++) {
                Point a = bubbles[0].getBubbleCenter(i);
                float ra = bubbles[0].getBubbleRadius(i);
                ok[0] &= a != null && a.x >= ra - 2 && a.x <= 520 - ra + 2 && a.y >= ra - 2 && a.y <= 420 - ra + 2;
                for (int j = i + 1; a != null && j < 9; j++) {
                    Point b = bubbles[0].getBubbleCenter(j);
                    ok[0] &= b != null && a.distance(b) > (ra + bubbles[0].getBubbleRadius(j)) * 0.86;
                }
            }
            ok[1] = bubbles[0].getBubbleRadius(8) > bubbles[0].getBubbleRadius(0) + 10;
            bubbles[0].setSelectedIndices(2, 4, 99);
            img[1] = paint(bubbles[0], 520, 420);
            ok[2] = Arrays.equals(bubbles[0].getSelectedIndices(), new int[] {2, 4}) && bubbles[0].getSelectedIndex() == 2;
            Point p = bubbles[0].getBubbleCenter(7);
            bubbles[0].simulateClickForTest(p.x, p.y);
            ok[3] = bubbles[0].getSelectedIndex() == 7 && bubbles[0].getSelectedIndices().length == 1;
            bubbles[0].simulateClickForTest(1, 1);
            ok[4] = bubbles[0].getSelectedIndex() == -1;
            ok[5] = "gerade".equals(m.getEntry(4).getGroup()) && m.getEntry(4).groupKey().equals(m.getEntry(2).groupKey())
                    && !m.getEntry(4).groupKey().equals(m.getEntry(3).groupKey());
        });
        check("FGravityBubbleChart: finishAnimation lässt neun Blasen sich setzen, die größte ist die mit dem größten Wert",
                ok[0] && ok[1]);
        check("  … setSelectedIndices hebt mehrere hervor und meldet nichts; ein Klick wählt eine und meldet, einer ins Leere hebt auf: "
                + events, ok[2] && ok[3] && ok[4] && differing(img[0], img[1], new Rectangle(0, 0, 520, 420)) > 400
                && events.equals(Arrays.asList("blase 7", "blase -1")));
        check("  … Blasen mit benannter Gruppe gehören zusammen, auch bei gleicher Farbe über Gruppen hinweg", ok[5]);
        ui(() -> bubbles[0].setAnimated(false));

        events.clear();
        final FDataTerrain[] terrain = new FDataTerrain[1];
        final int[][] cell = new int[2][];
        ui(() -> {
            terrain[0] = new FDataTerrain();
            terrain[0].setAnimated(false);
            terrain[0].setSize(520, 440);
            double[][] v = new double[5][9];
            for (int r = 0; r < 5; r++) {
                for (int c = 0; c < 9; c++) {
                    v[r][c] = 10 + r * 4 + 30 * Math.exp(-Math.pow((c - 4) / 2.0, 2));
                }
            }
            DefaultFTerrainModel m = new DefaultFTerrainModel(v);
            m.setRowLabels(new String[] {"Hotel", "Ferienwohnung", "Camping", "Pension", "Hausboot"});
            m.setColumnLabels(new String[] {"Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep"});
            terrain[0].setModel(m);
            terrain[0].addFDataTerrainListener(new FDataTerrainListener() {
                @Override
                public void cellHovered(int row, int col, double value) { }

                @Override
                public void cellClicked(int row, int col, double value) {
                    events.add("zelle " + row + "/" + col);
                }

                @Override
                public void terrainRendered(int triangleCount, long renderMillis) { }

                @Override
                public void selectionCleared() {
                    events.add("leer");
                }
            });
            terrain[0].renderNow();
            img[0] = paint(terrain[0], 520, 440);
            terrain[0].setSelectedCell(-1, 4);
            img[1] = paint(terrain[0], 520, 440);
            terrain[0].setShowEdgeLabels(true);
            img[2] = paint(terrain[0], 520, 440);
            java.awt.geom.Point2D.Float p = terrain[0].screenPointOf(2, 6);
            cell[0] = terrain[0].pickCell(Math.round(p.x), Math.round(p.y));
            terrain[0].simulateClickForTest(Math.round(p.x), Math.round(p.y));
            cell[1] = new int[] {terrain[0].getSelectedRow(), terrain[0].getSelectedColumn()};
            terrain[0].simulateClickForTest(3, 3);
            terrain[0].simulateClickForTest(3, 3);
        });
        check("FDataTerrain: setSelectedCell legt die Linie der Spalte über das Gelände und meldet nichts; Randnamen kommen dazu",
                differing(img[0], img[1], new Rectangle(0, 0, 520, 440)) > 150 && differing(img[1], img[2], new Rectangle(0, 0, 520, 440)) > 150);
        check("  … ein Klick wählt die Zelle unter dem Zeiger und meldet sie; ein Klick daneben hebt auf und meldet es einmal: " + events,
                cell[0] != null && Arrays.equals(cell[0], cell[1]) && events.equals(Arrays.asList("zelle " + cell[0][0] + "/" + cell[0][1], "leer"))
                && terrain[0].getSelectedRow() == -1 && terrain[0].getSelectedColumn() == -1);

        events.clear();
        final FPhongScatter3D[] space = new FPhongScatter3D[1];
        final java.awt.geom.Point2D.Float[] where = new java.awt.geom.Point2D.Float[1];
        final int[] hit = new int[2];
        ui(() -> {
            space[0] = new FPhongScatter3D();
            space[0].setSize(520, 440);
            List<FScatterPoint> pts = new ArrayList<FScatterPoint>();
            for (int i = 0; i < 40; i++) {
                pts.add(new FScatterPoint(i % 8, (i / 8) * 2.0, (i * 7) % 11, 1, i, "Punkt " + i));
            }
            space[0].setModel(new DefaultFScatterDataModel(pts));
            space[0].addFScatterSelectionListener(new com.dan.fphongscatter3d.FScatterSelectionListener() {
                @Override
                public void pointHovered(int index, FScatterPoint point) { }

                @Override
                public void pointSelected(int index, FScatterPoint point) {
                    events.add("punkt " + index);
                }
            });
            space[0].renderNow();
            where[0] = space[0].getPointLocation(17);
            hit[0] = space[0].pickAt(Math.round(where[0].x), Math.round(where[0].y));
            space[0].simulateClickForTest(Math.round(where[0].x), Math.round(where[0].y));
            hit[1] = space[0].getSelectedIndex();
        });
        check("FPhongScatter3D: Ein Klick auf die Stelle eines Punkts wählt den vordersten dort und meldet ihn: " + events,
                where[0] != null && hit[0] >= 0 && hit[1] == hit[0] && events.equals(Arrays.asList("punkt " + hit[0]))
                && space[0].getPointLocation(40) == null);
    }

    // ------------------------------------------------------------------ Aufteilen

    private static void testSplit() {
        System.out.println("Rechenkern: Aufteilen nach einer zweiten Spalte");
        ResultCursor c = stays(480, 4);
        ChartData d = local(c, split(ChartKind.BALKEN, ORT, ART, ChartAgg.SUMME, GAESTE));
        Map<String, Double> cells = new HashMap<String, Double>();
        Map<String, Double> perArt = new HashMap<String, Double>();
        Map<String, Double> perOrt = new HashMap<String, Double>();
        for (int i = 0; i < 480; i++) {
            String a = art(i, 4) == null ? "(null)" : art(i, 4);
            add(cells, ORTE[i % 8] + "|" + a, gaeste(i));
            add(perArt, a, gaeste(i));
            add(perOrt, ORTE[i % 8], gaeste(i));
        }
        boolean right = d.getCategoryCount() == 8 && d.getSeriesCount() == 5;
        for (int k = 0; right && k < d.getCategoryCount(); k++) {
            for (int s = 0; right && s < d.getSeriesCount(); s++) {
                Double want = cells.get(d.getCategory(k) + "|" + d.getSeriesName(s));
                right = near(d.getValue(s, k), want == null ? 0 : want.doubleValue());
            }
        }
        check("Summe GAESTE je ORT, aufgeteilt nach ART: acht Orte, fünf Reihen (vier Arten und NULL), jede Zelle stimmt: " + d.getTitle(),
                right && d.isSplit() && d.getSplitName().equals("ART") && d.getTitle().equals("Summe GAESTE je ORT, aufgeteilt nach ART")
                && d.getNote().equals("ganzes Ergebnis, 480 Zeilen"));
        boolean bySize = true;
        for (int s = 1; s < d.getSeriesCount(); s++) {
            bySize &= perArt.get(d.getSeriesName(s - 1)) >= perArt.get(d.getSeriesName(s));
        }
        boolean byRow = true;
        for (int k = 1; k < d.getCategoryCount(); k++) {
            byRow &= perOrt.get(d.getCategory(k - 1)) >= perOrt.get(d.getCategory(k));
        }
        check("  … die Reihen stehen nach ihrer Summe, die Orte nach der Summe ihrer Zeile; jeder Ort kennt seine 60 Zeilen: " + names(d),
                bySize && byRow && d.getRows(0).length == 60 && d.categoryOfRow(d.getRows(3)[5]) == 3 && series(d, "(null)") >= 0);

        ResultCursor many = stays(480, 7);
        ChartData cut = local(many, split(ChartKind.BALKEN, ORT, ART, ChartAgg.SUMME, GAESTE));
        ChartData avg = local(many, split(ChartKind.BALKEN, ORT, ART, ChartAgg.MITTEL, GAESTE));
        ChartData wide = local(many, split(ChartKind.GELAENDE, ORT, ART, ChartAgg.SUMME, GAESTE));
        double rowSum = 0;
        for (int s = 0; s < cut.getSeriesCount(); s++) {
            rowSum += cut.getValue(s, 0);
        }
        double wideSum = 0;
        for (int s = 0; s < wide.getSeriesCount(); s++) {
            wideSum += wide.getValue(s, wide.indexOf(cut.getCategory(0)));
        }
        check("Acht Werte in ART: Balken zeigen die größten fünf und „Übrige (3)“, und die Summe der Zeile bleibt: " + cut.getNote(),
                cut.getSeriesCount() == 6 && cut.getSeriesName(5).equals("Übrige (3)") && near(rowSum, wideSum)
                && cut.getNote().equals("ganzes Ergebnis, 480 Zeilen  ·  ART: die größten 5 von 8, der Rest zusammengefasst"));
        check("  … ein Mittelwert lässt sich nicht zusammenzählen: sechs Reihen ohne Rest; das Gelände nimmt alle acht: " + avg.getNote(),
                avg.getSeriesCount() == 6 && series(avg, "Übrige (3)") < 0 && avg.getNote().endsWith("ART: die größten 6 von 8")
                && wide.getSeriesCount() == 8 && wide.getNote().equals("ganzes Ergebnis, 480 Zeilen"));

        ChartData years = local(c, split(ChartKind.BALKEN, ORT, TAG, ChartAgg.SUMME, GAESTE));
        ChartData steps = local(c, split(ChartKind.RADAR, ORT, STUFE, ChartAgg.ANZAHL));
        check("Ein Datum teilt je Jahr auf, eine Zahl nach ihren Werten, beide aufsteigend: " + names(years) + " " + names(steps),
                names(years).equals("[2024, 2025, 2026]") && names(steps).equals("[0, 1, 2]") && steps.getValue(0, 0) == 20
                && steps.getTitle().equals("Anzahl je ORT, aufgeteilt nach STUFE"));
        ChartData total = local(c, split(ChartKind.BALKEN, -1, ART, ChartAgg.SUMME, GAESTE));
        check("Ohne Kategorie bleibt eine Zeile „Gesamt“ mit einer Reihe je Art", total.getCategoryCount() == 1
                && total.getCategory(0).equals("Gesamt") && total.getSeriesCount() == 5
                && near(total.getValue(series(total, "Camping"), 0), perArt.get("Camping")));
        ChartData counted = local(c, split(ChartKind.BALKEN, ORT, ART, ChartAgg.ANZAHL, UMSATZ));
        int withValue = 0;
        int allRows = 0;
        for (int i = 0; i < 480; i++) {
            if (i % 8 == 0 && "Hotel".equals(art(i, 4))) {
                allRows++;
                withValue += i % 13 == 0 ? 0 : 1;
            }
        }
        ChartData countedRows = local(c, split(ChartKind.BALKEN, ORT, ART, ChartAgg.ANZAHL));
        check("Anzahl einer Zahlenspalte zählt je Zelle nur Werte, ohne Zahlenspalte die Zeilen: " + withValue + " und " + allRows,
                counted.getValue(series(counted, "Hotel"), counted.indexOf("Niendorf")) == withValue
                && countedRows.getValue(series(countedRows, "Hotel"), countedRows.indexOf("Niendorf")) == allRows && withValue < allRows);
        ChartData first = local(c, split(ChartKind.BALKEN, ORT, ART, ChartAgg.SUMME, GAESTE, UMSATZ));
        check("Aufgeteilt wird die erste Zahlenspalte; eine zweite spielt dann keine Rolle: " + first.getTitle(), first.getSeriesCount() == 5
                && first.getTitle().equals("Summe GAESTE je ORT, aufgeteilt nach ART") && near(first.getValue(0, 0), d.getValue(0, 0)));
        ChartData same = local(c, split(ChartKind.BALKEN, ORT, ORT, ChartAgg.SUMME, GAESTE));
        ChartData single = local(c, split(ChartKind.BALKEN, ORT, ART, ChartAgg.KEINE, GAESTE));
        ChartData prism = local(c, split(ChartKind.PRISMA, ORT, ART, ChartAgg.SUMME, GAESTE));
        check("Nicht aufgeteilt wird nach der Kategorie selbst, bei „Zeilen einzeln“ und in Arten, die es nicht können",
                !same.isSplit() && same.getSeriesCount() == 1 && !single.isSplit() && !prism.isSplit() && prism.getSeriesName(0).equals("GAESTE"));
        // gleiche Summen: Die Reihenfolge der Zeilen darf nicht entscheiden, sonst ordneten Datenbank und Speicher verschieden
        List<ResultCursor.Column> tc = Arrays.asList(col("ORT", Types.VARCHAR), col("ART", Types.VARCHAR), col("WERT", Types.NUMERIC));
        ChartData forward = local(cursor(tc, new Cell[] {txt("X"), txt("Zelt"), num("5")}, new Cell[] {txt("Y"), txt("Hotel"), num("5")},
                new Cell[] {txt("X"), txt(null), num("5")}, new Cell[] {txt("Y"), txt("Camping"), num("5")}),
                split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2));
        ChartData backward = local(cursor(tc, new Cell[] {txt("Y"), txt("Camping"), num("5")}, new Cell[] {txt("X"), txt(null), num("5")},
                new Cell[] {txt("Y"), txt("Hotel"), num("5")}, new Cell[] {txt("X"), txt("Zelt"), num("5")}),
                split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2));
        check("Bei gleichen Summen entscheidet der Name, NULL zuletzt, gleich in welcher Reihenfolge die Zeilen kommen: " + names(forward),
                names(forward).equals("[Camping, Hotel, Zelt, (null)]") && names(backward).equals(names(forward))
                && Arrays.equals(forward.getCategories(), new String[] {"X", "Y"}) && Arrays.equals(backward.getCategories(), new String[] {"X", "Y"}));
        ChartSpec chosen = split(ChartKind.BALKEN, ORT, ART, ChartAgg.SUMME, GAESTE);
        chosen.setBasis(ChartBasis.AUSWAHL);
        ChartData part = local(c, chosen, 0, 8, 16, 1);
        check("„Nur die Auswahl“ teilt nur die gewählten Zeilen auf: " + part.getNote(), part.getCategoryCount() == 2
                && part.getNote().equals("4 Zeilen gewählt") && part.isSplit());
        ChartSpec months = split(ChartKind.KURVE, TAG, ART, ChartAgg.SUMME, GAESTE);
        months.setBucket(ChartBucket.MONAT);
        ChartData curve = local(c, months);
        check("Kategorie je Monat, aufgeteilt nach ART: die Monate in ihrer Reihenfolge, je Art eine Kurve: " + curve.getTitle(),
                curve.getCategoryCount() == 12 && curve.getCategory(0).equals("2024-01") && curve.getCategory(11).equals("2026-12")
                && curve.getSeriesCount() == 5 && curve.getTitle().equals("Summe GAESTE je Monat (TAG), aufgeteilt nach ART"));
    }

    private static void add(Map<String, Double> map, String key, double v) {
        Double old = map.get(key);
        map.put(key, Double.valueOf((old == null ? 0 : old.doubleValue()) + v));
    }

    // ------------------------------------------------------------------ Raum

    private static void testRows() {
        System.out.println("Rechenkern: Raum");
        ResultCursor c = stays(130, 4);
        ChartData three = local(c, spec(ChartKind.RAUM, -1, TIEFE, STUFE, GAESTE));
        check("Drei Zahlenspalten: jede Zeile ein Punkt, verdichtet wird nicht: " + three.getTitle(), three.getCategoryCount() == 130
                && three.getSeriesCount() == 3 && three.getTitle().equals("GAESTE über TIEFE und STUFE")
                && three.getValue(0, 7) == ((7 * 7) % 50) / 2.0 && three.getValue(1, 7) == 1 && three.getValue(2, 7) == gaeste(7)
                && Arrays.equals(three.getRows(7), new int[] {7}) && three.getNote().equals("ganzes Ergebnis, 130 Zeilen"));
        ChartData four = local(c, spec(ChartKind.RAUM, -1, TIEFE, STUFE, GAESTE, UMSATZ));
        check("Eine vierte färbt; Zeilen, denen eine der Zahlen fehlt, bleiben weg: " + four.getTitle() + " | " + four.getNote(),
                four.getCategoryCount() == 120 && four.getTitle().equals("GAESTE über TIEFE und STUFE, gefärbt nach UMSATZ")
                && four.getNote().endsWith("10 Zeilen ohne Wert ausgelassen") && four.categoryOfRow(13) == -1 && four.categoryOfRow(14) == 12);
        ChartData cut = local(stays(2300, 4), spec(ChartKind.RAUM, -1, TIEFE, STUFE, GAESTE));
        check("Über 2000 Zeilen zeigt der Raum die ersten 2000 und sagt es: " + cut.getNote(), cut.getCategoryCount() == 2000
                && cut.getNote().endsWith("die ersten 2000 von 2300 Zeilen"));
    }

    // ------------------------------------------------------------------ Abfrage und Lader

    private static boolean same(ChartData a, ChartData b) {
        if (a == null || b == null || a.getCategoryCount() != b.getCategoryCount() || a.getSeriesCount() != b.getSeriesCount()) {
            return false;
        }
        for (int k = 0; k < a.getCategoryCount(); k++) {
            int j = b.indexOf(a.getCategory(k));
            if (j < 0) {
                return false;
            }
            for (int s = 0; s < a.getSeriesCount(); s++) {
                int t = series(b, a.getSeriesName(s));
                if (t < 0 || !near(a.getValue(s, k), b.getValue(t, j))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void testSqlAndLoader() throws Exception {
        System.out.println("Die Abfrage mit zwei Schlüsseln; Speicher oder Datenbank");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(session(db, "lader14"));
        final ResultCursor c = open(runner, "SELECT * FROM kanten gen_500");
        ChartSpec days = split(ChartKind.GELAENDE, 3, 1, ChartAgg.SUMME, 2);
        days.setBucket(ChartBucket.TAG);
        String day = "TO_CHAR(TRUNC(DIAGRAMM_Q.\"ANGELEGT\", 'DD'), 'YYYY-MM-DD')";
        check("Kategorie je Tag, aufgeteilt nach Text: zwei Schlüssel im SELECT und im GROUP BY", ChartSql.wrap(c, days).equals("SELECT " + day
                + " AS K, DIAGRAMM_Q.\"STREET_NAME\" AS K2, SUM(DIAGRAMM_Q.\"LENGTH_METERS\") AS V1\n  FROM (\nSELECT * FROM kanten gen_500\n)"
                + " DIAGRAMM_Q\n GROUP BY " + day + ", DIAGRAMM_Q.\"STREET_NAME\""));
        ChartSpec byYear = split(ChartKind.RADAR, 1, 3, ChartAgg.MITTEL, 2, 0);
        check("Ein Datum teilt je Jahr auf; nur die erste Zahlenspalte kommt in die Abfrage; ohne Kategorie und ohne Zahl wird gezählt",
                ChartSql.wrap(c, byYear).equals("SELECT DIAGRAMM_Q.\"STREET_NAME\" AS K, TO_CHAR(TRUNC(DIAGRAMM_Q.\"ANGELEGT\", 'YYYY'), 'YYYY') AS K2,"
                + " AVG(DIAGRAMM_Q.\"LENGTH_METERS\") AS V1\n  FROM (\nSELECT * FROM kanten gen_500\n) DIAGRAMM_Q\n GROUP BY DIAGRAMM_Q.\"STREET_NAME\","
                + " TO_CHAR(TRUNC(DIAGRAMM_Q.\"ANGELEGT\", 'YYYY'), 'YYYY')")
                && ChartSql.wrap(c, split(ChartKind.BALKEN, -1, 1, ChartAgg.ANZAHL)).equals("SELECT 'Gesamt' AS K, DIAGRAMM_Q.\"STREET_NAME\" AS K2,"
                + " COUNT(*) AS V1\n  FROM (\nSELECT * FROM kanten gen_500\n) DIAGRAMM_Q\n GROUP BY DIAGRAMM_Q.\"STREET_NAME\"")
                && !ChartSql.wrap(c, split(ChartKind.PRISMA, 1, 3, ChartAgg.SUMME, 2)).contains(" AS K2"));

        Map<String, List<String[]>> cache = new HashMap<String, List<String[]>>();
        ChartData terrain = load(c, days, runner, cache);
        check("Fehlen noch Zeilen, verdichtet die Datenbank die Kreuztabelle: 28 Tage, acht Straßen: " + terrain.getNote(), db.chartQueries == 1
                && terrain.isFromDatabase() && terrain.isSplit() && terrain.getCategoryCount() == 28 && terrain.getSeriesCount() == 8
                && terrain.getCategory(0).equals("2026-07-01") && terrain.getNote().equals("ganzes Ergebnis, von der Datenbank verdichtet"));
        int attached = 0;
        boolean right = true;
        for (int k = 0; k < terrain.getCategoryCount(); k++) {
            for (int r : terrain.getRows(k)) {
                attached++;
                right &= c.getRow(r)[3].getText().startsWith(terrain.getCategory(k));
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrem Tag", attached == 200 && right);
        ChartSpec bars = days.copy();
        bars.setKind(ChartKind.BALKEN);
        ChartData barsDb = load(c, bars, runner, cache);
        check("Dieselbe Tabelle als Balken fragt nicht noch einmal und kürzt auf ihre Weise: " + barsDb.getNote(), db.chartQueries == 1
                && barsDb.getCategoryCount() == 24 && barsDb.getSeriesCount() == 6 && barsDb.getSeriesName(5).equals("Übrige (3)")
                && barsDb.getNote().equals("ganzes Ergebnis, von der Datenbank verdichtet  ·  die letzten 24 von 28  ·  STREET_NAME: die größten 5"
                + " von 8, der Rest zusammengefasst"));
        ChartSpec loadedOnly = days.copy();
        loadedOnly.setBasis(ChartBasis.GELADEN);
        ChartData mem200 = load(c, loadedOnly, runner, cache);
        check("Geladene Zeilen: ohne Datenbank, kleinere Zahlen: " + mem200.getNote(), db.chartQueries == 1 && !mem200.isFromDatabase()
                && mem200.isSplit() && mem200.max() < terrain.max() && mem200.getNote().equals("200 Zeilen geladen, weitere vorhanden"));

        ChartSpec[] specs = {days, bars, byYear, split(ChartKind.BALKEN, 1, 3, ChartAgg.ANZAHL), split(ChartKind.BLASEN, 3, 1, ChartAgg.MAXIMUM, 2),
            split(ChartKind.BALKEN, -1, 1, ChartAgg.SUMME, 2), split(ChartKind.KURVE, 3, 1, ChartAgg.MINIMUM, 0)};
        specs[4].setBucket(ChartBucket.TAG);
        specs[6].setBucket(ChartBucket.MONAT);
        ChartData[] fromDb = new ChartData[specs.length];
        for (int i = 0; i < specs.length; i++) {
            fromDb[i] = load(c, specs[i], runner, null);
        }
        final boolean[] all = new boolean[1];
        ui(() -> runner.fetchAll(c, () -> all[0] = true));
        waitFor(() -> all[0], 8000);
        int queries = db.chartQueries;
        StringBuilder diff = new StringBuilder();
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner, null);
            if (mem == null || mem.isFromDatabase() || !fromDb[i].isFromDatabase() || !same(mem, fromDb[i]) || !same(fromDb[i], mem)) {
                diff.append(" [").append(specs[i]).append(']');
            }
        }
        check("Ganz geladen rechnet der Speicher und kommt in allen sieben Fällen auf die Kreuztabelle der Datenbank:" + diff,
                c.getRowCount() == 500 && diff.length() == 0 && db.chartQueries == queries);
        check("  … darunter: je Straße ein Jahr (2026), Anzahl je Zelle, ohne Kategorie, je Monat ein Punkt", fromDb[2].getSeriesCount() == 1
                && fromDb[2].getSeriesName(0).equals("2026") && fromDb[5].getCategoryCount() == 1 && fromDb[6].getCategoryCount() == 1
                && fromDb[4].getSeriesCount() == 4 && fromDb[4].getSeriesName(3).equals("Übrige (5)") == false);

        ResultCursor twice = open(runner, "SELECT a.*, a.id AS doppelt FROM kanten a gen_300");
        ChartData fallback = twice == null ? null : load(twice, days, runner, null);
        check("Lehnt die Datenbank ab, rechnet der Speicher die Kreuztabelle aus den geladenen Zeilen, mit Begründung: "
                + (fallback == null ? "kein Ergebnis" : fallback.getNote()), fallback != null && !fallback.isFromDatabase() && fallback.isSplit()
                && fallback.getNote().startsWith("Die Datenbank konnte nicht verdichten (ORA-00918") && fallback.getSeriesCount() == 8);
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Darstellungen

    private static void testFaces() throws Exception {
        System.out.println("Darstellungen in der Ansicht");
        final ResultCursor c = stays(480, 4);
        final ChartData d = local(c, split(ChartKind.RADAR, ORT, ART, ChartAgg.SUMME, GAESTE));
        final List<Integer> picked = new ArrayList<Integer>();
        final ChartFaces.Radar[] radar = new ChartFaces.Radar[1];
        final int[] got = new int[4];
        ui(() -> {
            radar[0] = (ChartFaces.Radar) ChartFaces.create(ChartKind.RADAR);
            radar[0].setPick(item -> picked.add(Integer.valueOf(item)));
            radar[0].show(d);
            radar[0].getChart().setAnimated(false);
            paint(radar[0].getComponent(), 520, 440);
            radar[0].select(3);
            got[0] = radar[0].getSelected();
            Point p = radar[0].getChart().getDimensionPoint(5);
            radar[0].getChart().simulateClickForTest((p.x + 260) / 2, (p.y + 203) / 2);
        });
        com.dan.fradarchart.FRadarChartModel rm = radar[0].getChart().getModel();
        double top = 0;
        for (int s = 0; s < d.getSeriesCount(); s++) {
            top = Math.max(top, d.getValues(s)[0]);
            for (double v : d.getValues(s)) {
                top = Math.max(top, v);
            }
        }
        check("Radar: je Ort eine Achse, je Art ein Vieleck, alle Achsen mit derselben runden Skala ab null: bis "
                + rm.getDimensions().get(0).getMaxValue(), rm.getDimensionCount() == 8 && rm.getSeriesCount() == 5
                && rm.getDimensions().get(2).getLabel().equals(d.getCategory(2)) && rm.getDimensions().get(0).getMinValue() == 0
                && rm.getDimensions().get(0).getMaxValue() >= top && rm.getDimensions().get(0).getMaxValue() <= top * 2.6
                && rm.getDimensions().get(7).getMaxValue() == rm.getDimensions().get(0).getMaxValue()
                && rm.getSeries().get(1).getName().equals(d.getSeriesName(1)) && near(rm.getSeries().get(1).valueAt(4), (float) d.getValue(1, 4))
                && radar[0].getChart().isLegendVisible());
        check("  … select(Kategorie) markiert die Achse ohne Meldung, ein Klick meldet sie: " + picked, got[0] == 3
                && picked.equals(Arrays.asList(5)));

        picked.clear();
        final ChartData one = local(c, split(ChartKind.BLASEN, ORT, -1, ChartAgg.SUMME, GAESTE));
        final ChartData grouped = local(c, split(ChartKind.BLASEN, ORT, ART, ChartAgg.SUMME, GAESTE));
        final ChartFaces.Bubbles[] bubbles = new ChartFaces.Bubbles[1];
        final int[][] chosen = new int[3][];
        final int[] counts = new int[3];
        ui(() -> {
            bubbles[0] = (ChartFaces.Bubbles) ChartFaces.create(ChartKind.BLASEN);
            bubbles[0].setPick(item -> picked.add(Integer.valueOf(item)));
            bubbles[0].getComponent().setSize(560, 460);
            bubbles[0].show(one);
            counts[0] = bubbles[0].getChart().getModel().getEntryCount();
            bubbles[0].select(2);
            chosen[0] = bubbles[0].getChart().getSelectedIndices();
            bubbles[0].show(grouped);
            counts[1] = bubbles[0].getChart().getModel().getEntryCount();
            bubbles[0].select(4);
            chosen[1] = bubbles[0].getChart().getSelectedIndices();
            bubbles[0].settle();
            int b = bubbles[0].getBubbles(6)[1];
            Point p = bubbles[0].getChart().getBubbleCenter(b);
            bubbles[0].getChart().simulateClickForTest(p.x, p.y);
            chosen[2] = bubbles[0].getChart().getSelectedIndices();
            counts[2] = bubbles[0].getSelected();
        });
        int positive = 0;
        for (int s = 0; s < grouped.getSeriesCount(); s++) {
            for (double v : grouped.getValues(s)) {
                positive += v > 0 ? 1 : 0;
            }
        }
        com.dan.fbubblechart.FGravityBubbleChartModel bm = bubbles[0].getChart().getModel();
        check("Blasen: ohne Aufteilen je Ort eine Blase; aufgeteilt je Zelle über null eine, die Gruppe ist die Art: " + counts[0] + " und "
                + counts[1], counts[0] == 8 && Arrays.equals(chosen[0], new int[] {2}) && counts[1] == positive
                && bm.getEntry(0).getLabel().equals(grouped.getCategory(0)) && bm.getEntry(0).getGroup().equals(grouped.getSeriesName(0))
                && bm.getEntry(0).getValue() == grouped.getValue(0, 0) && bubbles[0].getChart().isClusterAttraction());
        check("  … select(Kategorie) hebt alle Blasen des Orts hervor; ein Klick auf eine meldet ihren Ort und hebt dann wieder alle hervor: "
                + picked, chosen[1].length == bubbles[0].getBubbles(4).length && chosen[1].length >= 4
                && Arrays.equals(chosen[1], bubbles[0].getBubbles(4)) && picked.equals(Arrays.asList(6)) && counts[2] == 6
                && chosen[2].length == 1);

        picked.clear();
        final ChartData matrix = local(c, split(ChartKind.GELAENDE, ORT, ART, ChartAgg.SUMME, GAESTE));
        final ChartFaces.Terrain[] terrain = new ChartFaces.Terrain[1];
        final int[][] cell = new int[3][];
        ui(() -> {
            terrain[0] = (ChartFaces.Terrain) ChartFaces.create(ChartKind.GELAENDE);
            terrain[0].setPick(item -> picked.add(Integer.valueOf(item)));
            terrain[0].getChart().setAnimated(false);
            terrain[0].getComponent().setSize(560, 460);
            terrain[0].show(matrix);
            terrain[0].getChart().renderNow();
            terrain[0].select(5);
            cell[0] = new int[] {terrain[0].getChart().getSelectedRow(), terrain[0].getChart().getSelectedColumn()};
            java.awt.geom.Point2D.Float p = terrain[0].getChart().screenPointOf(1, 2);
            cell[1] = terrain[0].getChart().pickCell(Math.round(p.x), Math.round(p.y));
            terrain[0].getChart().simulateClickForTest(Math.round(p.x), Math.round(p.y));
            // die Ansicht antwortet auf den Klick mit select(Kategorie): Die Zeile der Zelle bleibt stehen
            terrain[0].select(cell[1][1]);
            cell[2] = new int[] {terrain[0].getChart().getSelectedRow(), terrain[0].getChart().getSelectedColumn()};
            terrain[0].getChart().simulateClickForTest(2, 2);
        });
        com.dan.fdataterrain.FTerrainModel tm = terrain[0].getChart().getModel();
        check("Gelände: die Kreuztabelle als Höhen, Orte nebeneinander, Arten hintereinander", tm.getRowCount() == 5 && tm.getColumnCount() == 8
                && tm.getValueAt(2, 3) == matrix.getValue(2, 3) && tm.getColumnLabel(3).equals(matrix.getCategory(3))
                && tm.getRowLabel(2).equals(matrix.getSeriesName(2)) && terrain[0].getChart().isShowEdgeLabels());
        check("  … select(Kategorie) legt die Linie der Spalte; ein Klick meldet die Spalte der Zelle, ihre Zeile bleibt markiert; daneben"
                + " hebt auf: " + picked, Arrays.equals(cell[0], new int[] {-1, 5}) && cell[1] != null && Arrays.equals(cell[2], cell[1])
                && picked.equals(Arrays.asList(cell[1][1], -1)) && terrain[0].getSelected() == -1);

        picked.clear();
        final ChartData points = local(c, spec(ChartKind.RAUM, -1, TIEFE, STUFE, GAESTE, UMSATZ));
        final ChartFaces.Space[] space = new ChartFaces.Space[1];
        ui(() -> {
            space[0] = (ChartFaces.Space) ChartFaces.create(ChartKind.RAUM);
            space[0].setPick(item -> picked.add(Integer.valueOf(item)));
            space[0].getComponent().setSize(560, 460);
            space[0].show(points);
            space[0].getChart().renderNow();
            space[0].select(9);
            got[1] = space[0].getSelected();
            got[2] = picked.size();
            java.awt.geom.Point2D.Float p = space[0].getChart().getPointLocation(30);
            space[0].getChart().simulateClickForTest(Math.round(p.x), Math.round(p.y));
            got[3] = space[0].getSelected();
        });
        com.dan.fphongscatter3d.FScatterDataModel sm = space[0].getChart().getModel();
        FScatterPoint p9 = sm.getPoint(9);
        check("Raum: jede Zeile eine Kugel; die erste Spalte nach rechts, die zweite nach hinten, die dritte nach oben, die vierte färbt",
                sm.getPointCount() == points.getCategoryCount() && p9.getX() == points.getValue(0, 9) && p9.getY() == points.getValue(1, 9)
                && p9.getZ() == points.getValue(2, 9) && p9.getColorValue() == points.getValue(3, 9)
                && space[0].getChart().getXAxis().getLabel().equals("TIEFE") && space[0].getChart().getYAxis().getLabel().equals("STUFE")
                && space[0].getChart().getZAxis().getLabel().equals("GAESTE") && space[0].getChart().getColorAxis().getLabel().equals("UMSATZ"));
        check("  … select(Zeile) setzt die Marke ohne Meldung; ein Klick auf eine Kugel meldet die vorderste an der Stelle: " + picked,
                got[1] == 9 && got[2] == 0 && picked.size() == 1 && picked.get(0).intValue() == got[3] && got[3] >= 0);
        check("Jede der elf Arten hat ihre Darstellung", ChartKind.values().length == 11 && ChartFaces.create(ChartKind.RADAR).getKind()
                == ChartKind.RADAR && ChartFaces.create(ChartKind.BLASEN).getKind() == ChartKind.BLASEN && ChartFaces.create(ChartKind.GELAENDE)
                .getKind() == ChartKind.GELAENDE && ChartFaces.create(ChartKind.RAUM).getKind() == ChartKind.RAUM);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw14-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw14.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final ResultGrid grid = w[0].getSheets().getResultView();
        final ChartView view = w[0].getChartView();
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM kanten gen_500;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 200, 6000);
        ui(() -> w[0].getBefehle().finde("chart.add").ausfuehren());
        boolean opened = waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_CHART) && view.getData() != null && !view.isLoading(), 6000);
        final Rectangle[] pill = new Rectangle[2];
        ui(() -> {
            pill[0] = view.getKinds().getPillBounds(0);
            pill[1] = view.getKinds().getPillBounds(ChartKind.RAUM.ordinal());
        });
        check("Elf Arten stehen in der Leiste; in der schmalen Ansicht bricht sie in eine zweite Zeile um: " + pill[0] + " " + pill[1],
                opened && view.getKinds().getPillCount() == 11 && view.getKinds().getLabel(10).equals("Raum") && pill[0] != null
                && pill[1] != null && pill[1].y > pill[0].y + 15 && view.getKinds().getHeight() > 40
                && pill[1].x + pill[1].width <= view.getKinds().getWidth());
        check("Für Balken gibt es die Auswahl „Aufteilen“; noch ist nichts aufgeteilt und keine Legende zu sehen", view.getSplitBox().isVisible()
                && view.getSplitBox().getSelectedIndex() == 0 && !view.getLegend().isVisible() && view.getFace().getKind() == ChartKind.BALKEN);
        final int before = db.chartQueries;

        // Radar
        ui(() -> view.getKinds().select(ChartKind.RADAR.ordinal()));
        boolean radar = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.RADAR, 6000);
        check("Radar: dieselben Zahlen ohne neue Frage, acht Straßen als Achsen: " + view.getTitleText(), radar && db.chartQueries == before
                && ((ChartFaces.Radar) view.getFace()).getChart().getModel().getDimensionCount() == 8);
        ui(() -> view.simulatePickForTest(2));
        final String street = view.getData().getCategory(2);
        boolean rows = grid.getTable().getSelectedRowCount() == 25;
        for (int r : grid.getTable().getSelectedRows()) {
            rows &= grid.getResult().getRow(r)[1].getText().equals(street);
        }
        ui(() -> grid.selectRow(4));
        check("  … ein Klick auf eine Achse wählt ihre Zeilen im Grid, eine Zeile im Grid markiert ihre Achse", rows
                && view.getFace().getSelected() == view.getData().indexOf(grid.getResult().getRow(4)[1].getText()));
        shot(w[0].getFrame().getRootPane(), "diagramm_radar");

        // Aufteilen
        ui(() -> view.getSplitBox().setSelectedItem("ANGELEGT"));
        boolean weeks = waitFor(() -> !view.isLoading() && view.getData().isSplit(), 6000);
        // seit Phase 18 schlägt das Programm die feinste Zeitstufe vor, bei der die Reihen passen: 28 Julitage sind fünf Kalenderwochen
        check("Aufteilen nach ANGELEGT: vorgeschlagen ist die Kalenderwoche, fünf Reihen: " + view.getSpec().getSplitBucket(), weeks
                && view.getSpec().getSplitBucket() == com.dan.oradev.chart.ChartBucket.WOCHE && view.getData().getSeriesCount() == 5
                && view.getSplitBucketBox().isVisible() && db.chartQueries == before + 1);
        ui(() -> view.getSplitBucketBox().setSelectedItem(com.dan.oradev.chart.ChartBucket.JAHR));
        boolean years = waitFor(() -> !view.isLoading() && view.getData().getSeriesCount() == 1, 6000);
        check("  … „je Jahr“ von Hand: Die Datenbank rechnet die Kreuztabelle, eine Reihe: " + view.getTitleText(), years
                && db.chartQueries == before + 2 && view.getTitleText().equals("Summe LENGTH_METERS je STREET_NAME, aufgeteilt nach ANGELEGT  ·  SQL 1")
                && view.getData().getSeriesCount() == 1 && view.getData().getSeriesName(0).equals("2026") && !view.getLegend().isVisible());
        ui(() -> view.getKinds().select(ChartKind.GELAENDE.ordinal()));
        boolean flat = waitFor(() -> !view.isLoading() && view.getNoteText().contains("ein Gelände braucht zwei Richtungen"), 6000);
        check("Gelände mit nur einer Reihe: Es bleiben Balken, und die Zeile darunter sagt warum: " + view.getNoteText(), flat
                && view.getFace().getKind() == ChartKind.BALKEN && view.getSpec().getKind() == ChartKind.GELAENDE);
        ui(() -> view.getCategoryBox().setSelectedItem("ANGELEGT"));
        waitFor(() -> !view.isLoading() && view.getData().getCategoryCount() == 28, 6000);
        check("Kategorie und Aufteilen können nicht dieselbe Spalte sein: Das Aufteilen fällt weg", view.getSpec().getSplit() == -1
                && view.getSplitBox().getSelectedIndex() == 0 && !view.getData().isSplit());
        ui(() -> view.getSplitBox().setSelectedItem("STREET_NAME"));
        boolean terrain = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.GELAENDE && view.getData().isSplit(), 6000);
        final int asked = db.chartQueries;
        check("Kategorie ANGELEGT, aufgeteilt nach STREET_NAME: das Gelände über 28 Tage und acht Straßen, von der Datenbank: "
                + view.getTitleText() + " | " + view.getNoteText(), terrain && view.getData().getCategoryCount() == 28
                && view.getData().getSeriesCount() == 8 && view.getData().isFromDatabase()
                && view.getTitleText().startsWith("Summe LENGTH_METERS je ANGELEGT, aufgeteilt nach STREET_NAME")
                && ((ChartFaces.Terrain) view.getFace()).getChart().getModel().getRowCount() == 8 && !view.getLegend().isVisible());
        check("  … die Reihenliste lässt jetzt nur eine Zahlenspalte zu", Arrays.equals(view.getStrip().getActive(), new int[] {2}));
        shot(w[0].getFrame().getRootPane(), "diagramm_gelaende");
        ui(() -> view.simulatePickForTest(3));
        final String day = view.getData().getCategory(3);
        boolean dayRows = grid.getTable().getSelectedRowCount() > 0;
        for (int r : grid.getTable().getSelectedRows()) {
            dayRows &= grid.getResult().getRow(r)[3].getText().startsWith(day);
        }
        check("  … ein Klick ins Gelände wählt die Zeilen des Tages im Grid: " + w[0].getStatusBar().getMessage(), dayRows
                && grid.getTable().getSelectedRowCount() == view.getData().getRows(3).length
                && ((ChartFaces.Terrain) view.getFace()).getChart().getSelectedColumn() == 3);

        ui(() -> view.getKinds().select(ChartKind.BALKEN.ordinal()));
        boolean bars = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.BALKEN && view.getData().getSeriesCount() == 6, 6000);
        check("Balken derselben Tabelle: ohne neue Frage; die Legende nennt die fünf größten Straßen und „Übrige (3)“: "
                + Arrays.toString(view.getLegend().getNames()), bars && db.chartQueries == asked && view.getLegend().isVisible()
                && view.getLegend().getTitle().equals("STREET_NAME") && view.getLegend().getNames().length == 6
                && view.getLegend().getNames()[5].equals("Übrige (3)") && view.getNoteText().contains("STREET_NAME: die größten 5 von 8"));
        shot(w[0].getFrame().getRootPane(), "diagramm_aufgeteilt");
        ui(() -> view.getKinds().select(ChartKind.BLASEN.ordinal()));
        boolean bubbles = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.BLASEN, 6000);
        int positive = 0;
        for (int s = 0; bubbles && s < view.getData().getSeriesCount(); s++) {
            for (double v : view.getData().getValues(s)) {
                positive += v > 0 ? 1 : 0;
            }
        }
        check("Blasen: vier Gruppen (drei Straßen und „Übrige (5)“), je Zelle über null eine Blase: " + positive, bubbles
                && view.getData().getSeriesCount() == 4 && view.getData().getSeriesName(3).equals("Übrige (5)")
                && ((ChartFaces.Bubbles) view.getFace()).getChart().getModel().getEntryCount() == positive && positive > 24
                && view.getLegend().isVisible() && db.chartQueries == asked);
        shot(w[0].getFrame().getRootPane(), "diagramm_blasen");

        // Raum
        ui(() -> view.getKinds().select(ChartKind.RAUM.ordinal()));
        boolean noRoom = waitFor(() -> !view.isLoading() && view.getNoteText().contains("für den Raum fehlt eine dritte Zahlenspalte"), 6000);
        check("Raum mit nur zwei Zahlenspalten: Es wird die Streuung, und die Zeile darunter sagt warum: " + view.getNoteText(), noRoom
                && view.getFace().getKind() == ChartKind.STREUUNG && view.getKinds().getSelected() == ChartKind.STREUUNG.ordinal());
        final ResultCursor measured = stays(300, 4);
        final boolean[] shown = new boolean[1];
        ui(() -> shown[0] = view.show(measured, "Messung"));
        ui(() -> view.getKinds().select(ChartKind.RAUM.ordinal()));
        boolean room = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.RAUM, 6000);
        check("Ein Ergebnis mit vier Zahlenspalten als Raum: 300 Kugeln, die Kategorie ist verborgen: " + view.getTitleText(), shown[0] && room
                && view.getData().getCategoryCount() >= 270 && view.getData().getSeriesCount() >= 3 && !view.getCategoryBox().isVisible()
                && !view.getSplitBox().isVisible() && !view.getAggBox().isVisible() && view.getSpec().getCategory() == -1
                && ((ChartFaces.Space) view.getFace()).getChart().getModel().getPointCount() == view.getData().getCategoryCount());
        shot(w[0].getFrame().getRootPane(), "diagramm_raum");

        // Bild: Radar und Gelände beenden ihr Einfahren
        StringBuilder unfinished = new StringBuilder();
        ui(() -> {
            ChartSpec s = split(ChartKind.RADAR, ORT, ART, ChartAgg.SUMME, GAESTE);
            view.setSpec(s);
        });
        for (final ChartKind kind : new ChartKind[] {ChartKind.RADAR, ChartKind.GELAENDE}) {
            ui(() -> view.getKinds().select(kind.ordinal()));
            waitFor(() -> !view.isLoading() && view.getFace().getKind() == kind, 6000);
            final int[] colored = new int[2];
            ui(() -> colored[0] = coloredDots(view.renderImage()));
            Thread.sleep(3000);
            ui(() -> colored[1] = coloredDots(view.renderImage()));
            if (colored[1] < 500 || Math.abs(colored[0] - colored[1]) > colored[1] / 25) {
                unfinished.append(' ').append(kind).append(' ').append(colored[0]).append('/').append(colored[1]);
            }
        }
        check("Radar und Gelände: Gleich nach dem Wechsel gemalt, ist das Bild schon das fertige:" + unfinished, unfinished.length() == 0);
        shot(w[0].getFrame().getRootPane(), "diagramm_gelaende_orte");
        ui(() -> {
            w[0].setTheme(Thema.NAUTIK);
            view.getKinds().select(ChartKind.BLASEN.ordinal());
        });
        waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.BLASEN, 6000);
        shot(w[0].getFrame().getRootPane(), "diagramm_blasen_nautik");
        ui(() -> view.getKinds().select(ChartKind.RADAR.ordinal()));
        waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.RADAR, 6000);
        shot(w[0].getFrame().getRootPane(), "diagramm_radar_nautik");
        ui(() -> {
            w[0].setTheme(Thema.LABOR);
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
