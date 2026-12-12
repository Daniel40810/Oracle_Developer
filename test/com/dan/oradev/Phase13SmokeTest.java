package com.dan.oradev;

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
 * Smoke-Test für Phase 13: die zwei neuen FStyle-Komponenten FScatterChart
 * und FHistogram, der Bereich unter null in Balken und Kurve, Streuung und
 * Histogramm als Arten der Diagramm-Ansicht (Rechenkern, die zählende
 * Abfrage, Speicher gegen Datenbank) und „Diagramm als Bild". Die Datenbank
 * ist ein Stellvertreter, der Wertebereich und Klassen wirklich auszählt;
 * gegen die echte prüft {@link Phase13Check}.
 */
public final class Phase13SmokeTest {

    private static int passed;
    private static int failed;

    private Phase13SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test13").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testScatterChart();
        testHistogram();
        testBelowZero();
        testAdvisor();
        testCompute();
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
        return ResultCursor.memory("test13", cols, Arrays.asList(rows));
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

    // ------------------------------------------------------------------ FScatterChart

    private static void testScatterChart() throws Exception {
        System.out.println("FStyle: FScatterChart");
        final List<String> events = new ArrayList<String>();
        final FScatterChart[] chart = new FScatterChart[1];
        final BufferedImage[] img = new BufferedImage[4];
        final Point[] at = new Point[4];
        final DefaultFScatterChartModel[] model = new DefaultFScatterChartModel[1];
        ui(() -> {
            chart[0] = new FScatterChart();
            chart[0].setAnimated(false);
            DefaultFScatterChartModel m = new DefaultFScatterChartModel();
            int a = m.addSeries("Niendorf", new Color(0x00B5AD));
            int b = m.addSeries("Scharbeutz", new Color(0xE8A33D));
            for (int i = 0; i < 30; i++) {
                m.addPoint(a, i, 10 + i * 2 + (i * 7) % 5, "Zeile " + (i + 1));
                m.addPoint(b, i - 12, -20 + (i * 13) % 30);
            }
            m.setXTitle("Tiefe");
            m.setYTitle("Pegel");
            model[0] = m;
            chart[0].setModel(m);
            chart[0].addFScatterChartListener(new com.dan.fscatterchart.FScatterChartListener() {
                @Override
                public void pointHovered(FScatterChart source, int series, int index) { }

                @Override
                public void pointSelected(FScatterChart source, int series, int index) {
                    events.add(series + "/" + index);
                }
            });
            img[0] = paint(chart[0], 640, 400);
            at[0] = chart[0].getPointLocation(0, 0);
            at[1] = chart[0].getPointLocation(0, 29);
            at[2] = chart[0].getPointLocation(1, 0);
            chart[0].setSelectedPoint(0, 12);
            img[1] = paint(chart[0], 640, 400);
        });
        check("Zwei Reihen mit 60 Punkten malen sich; rechts liegt rechts und oben liegt oben, auch unter null: " + at[0] + " " + at[1]
                + " " + at[2], at[0] != null && at[1] != null && at[2] != null && at[1].x > at[0].x + 150 && at[1].y < at[0].y - 80
                && at[2].x < at[0].x && at[2].y > at[0].y);
        check("setSelectedPoint zeichnet das Fadenkreuz und meldet nichts", events.isEmpty() && chart[0].getSelectedSeries() == 0
                && chart[0].getSelectedIndex() == 12 && differing(img[0], img[1], new Rectangle(0, 0, 640, 400)) > 300);
        ui(() -> {
            Point p = chart[0].getPointLocation(1, 7);
            chart[0].simulateClickForTest(p.x, p.y);
            // ein Klick ins Leere der Fläche hebt auf
            Point empty = new Point(chart[0].getPointLocation(1, 0).x + 3, chart[0].getPointLocation(0, 29).y + 2);
            chart[0].simulateClickForTest(empty.x, empty.y);
            chart[0].setSelectedPoint(1, 999);
        });
        check("Ein Klick auf einen Punkt wählt und meldet, einer daneben hebt auf: " + events, events.equals(Arrays.asList("1/7", "-1/-1"))
                && chart[0].getSelectedIndex() == -1);
        ui(() -> {
            chart[0].setSeriesVisible(1, false);
            img[2] = paint(chart[0], 640, 400);
            chart[0].setSeriesVisible(1, true);
            chart[0].setShowTrendLine(true);
            img[3] = paint(chart[0], 640, 400);
        });
        check("Eine Reihe lässt sich ausblenden; die Trendlinie kommt dazu", !chart[0].isSeriesVisible(5) && chart[0].isSeriesVisible(1)
                && differing(img[0], img[2], new Rectangle(0, 0, 640, 400)) > 200 && differing(img[0], img[3], new Rectangle(0, 0, 640, 400)) > 100);
        events.clear();
        final boolean[] legend = new boolean[3];
        ui(() -> {
            chart[0].setSelectedPoint(1, 4);
            paint(chart[0], 640, 400);
            Rectangle chip = chart[0].getLegendBounds(1);
            legend[0] = chip != null && chart[0].getLegendBounds(2) == null;
            chart[0].simulateClickForTest(chip.x + 6, chip.y + chip.height / 2);
            legend[1] = !chart[0].isSeriesVisible(1) && chart[0].getSelectedIndex() == -1;
            paint(chart[0], 640, 400);
            chip = chart[0].getLegendBounds(1);
            chart[0].simulateClickForTest(chip.x + 6, chip.y + chip.height / 2);
            legend[2] = chart[0].isSeriesVisible(1);
        });
        check("Ein Klick in die Legende blendet die Reihe aus und wieder ein; ihr gewählter Punkt wird dabei abgewählt und gemeldet: "
                + events, legend[0] && legend[1] && legend[2] && events.equals(Arrays.asList("-1/-1")));
        final long[] ms = new long[1];
        ui(() -> {
            DefaultFScatterChartModel big = new DefaultFScatterChartModel();
            big.setAdjusting(true);
            int s = big.addSeries("viele");
            for (int i = 0; i < 5000; i++) {
                big.addPoint(s, (i * 7919) % 1000, (i * 104729) % 777);
            }
            big.setAdjusting(false);
            chart[0].setMarker(FScatterMarker.RING);
            chart[0].setModel(big);
            paint(chart[0], 900, 600);
            long t = System.nanoTime();
            paint(chart[0], 900, 600);
            ms[0] = (System.nanoTime() - t) / 1000000;
        });
        check("5000 Punkte zeichnen sich zügig: " + ms[0] + " ms", ms[0] < 400);
        ui(() -> {
            chart[0].setModel(new DefaultFScatterChartModel());
            paint(chart[0], 300, 200);
            FScatterChartStyler.cloud().apply(chart[0]);
            FScatterChartStyler.compact().apply(chart[0]);
            FScatterChartStyler.laboratory().apply(chart[0]);
            chart[0].setModel(DefaultFScatterChartModel.sample());
            paint(chart[0], 60, 40);
        });
        FScatterChartBeanInfo info = new FScatterChartBeanInfo();
        check("Leeres Modell, winzige Fläche und die drei Styler laufen durch; die Palette bekommt gemalte Symbole in 16 und 32",
                opaque(info.getIcon(BeanInfo.ICON_COLOR_16x16), 16) > 60 && opaque(info.getIcon(BeanInfo.ICON_COLOR_32x32), 32) > 250
                && chart[0].getModel().getSeriesCount() > 0);
    }

    // ------------------------------------------------------------------ FHistogram

    private static void testHistogram() throws Exception {
        System.out.println("FStyle: FHistogram");
        final List<String> events = new ArrayList<String>();
        final FHistogram[] h = new FHistogram[1];
        final BufferedImage[] img = new BufferedImage[4];
        final Rectangle[] box = new Rectangle[3];
        ui(() -> {
            h[0] = new FHistogram();
            h[0].setAnimated(false);
            DefaultFHistogramModel m = new DefaultFHistogramModel();
            m.setBins(-20, 10, new double[] {2, 5, 9, 14, 8, 3, 0, 1});
            m.setValueTitle("Saldo");
            m.addMarker("Mittelwert", 11.5);
            h[0].setModel(m);
            h[0].addFHistogramListener(new com.dan.fhistogram.FHistogramListener() {
                @Override
                public void binHovered(FHistogram source, int bin) { }

                @Override
                public void binSelected(FHistogram source, int bin) {
                    events.add(String.valueOf(bin));
                }
            });
            img[0] = paint(h[0], 620, 380);
            box[0] = h[0].getBinBounds(0);
            box[1] = h[0].getBinBounds(3);
            box[2] = h[0].getBinBounds(7);
            h[0].setSelectedBin(3);
            img[1] = paint(h[0], 620, 380);
        });
        DefaultFHistogramModel hm = (DefaultFHistogramModel) h[0].getModel();
        check("Acht Klassen ab -20: Grenzen, Summe und Marke stimmen; die Klassen stehen nebeneinander: "
                + box[0] + " " + box[1], hm.getBinCount() == 8 && hm.getLowerBound(0) == -20 && hm.getUpperBound(7) == 60 && hm.getTotal() == 42
                && hm.getMarkerCount() == 1 && box[0] != null && box[1] != null && box[2] != null && box[1].x > box[0].x
                && box[2].x > box[1].x && hm.getCount(3) == 14);
        check("setSelectedBin hebt die Klasse hervor und meldet nichts", events.isEmpty() && h[0].getSelectedBin() == 3
                && differing(img[0], img[1], new Rectangle(0, 0, 620, 380)) > 300);
        ui(() -> {
            Rectangle r = h[0].getBinBounds(1);
            h[0].simulateClickForTest(r.x + r.width / 2, r.y + r.height - 4);
            h[0].simulateClickForTest(2, 2);
            h[0].setSelectedBin(99);
        });
        check("Ein Klick in die Klasse wählt und meldet, einer ins Leere hebt auf: " + events, events.equals(Arrays.asList("1", "-1"))
                && h[0].getSelectedBin() == -1);
        ui(() -> {
            h[0].setShowCumulative(true);
            img[2] = paint(h[0], 620, 380);
            h[0].setScale(FHistogramScale.SHARE);
            img[3] = paint(h[0], 620, 380);
        });
        check("Die Summenkurve und die Anteils-Skala ändern das Bild", differing(img[0], img[2], new Rectangle(0, 0, 620, 380)) > 150
                && differing(img[2], img[3], new Rectangle(0, 0, 620, 380)) > 30);
        double[] values = new double[200];
        for (int i = 0; i < values.length; i++) {
            values[i] = (i * 37) % 100;
        }
        DefaultFHistogramModel of = DefaultFHistogramModel.ofValues(values, 10, true);
        check("ofValues teilt 200 Werte in zehn Klassen und verliert keinen: " + of.getBinCount() + " / " + of.getTotal(),
                of.getBinCount() == 10 && of.getTotal() == 200 && of.getMarkerCount() >= 1 && DefaultFHistogramModel.suggestBinCount(200) >= 5);
        ui(() -> {
            h[0].setModel(new DefaultFHistogramModel());
            paint(h[0], 300, 200);
            FHistogramStyler.analysis().apply(h[0]);
            FHistogramStyler.compact().apply(h[0]);
            FHistogramStyler.laboratory().apply(h[0]);
            h[0].setModel(DefaultFHistogramModel.sample());
            paint(h[0], 60, 40);
        });
        FHistogramBeanInfo info = new FHistogramBeanInfo();
        check("Leeres Modell, winzige Fläche und die drei Styler laufen durch; gemalte Paletten-Symbole in 16 und 32",
                opaque(info.getIcon(BeanInfo.ICON_COLOR_16x16), 16) > 60 && opaque(info.getIcon(BeanInfo.ICON_COLOR_32x32), 32) > 250);
    }

    // ------------------------------------------------------------------ Bereich unter null

    private static int colored(BufferedImage img, Rectangle r, Color c) {
        int n = 0;
        for (int y = Math.max(0, r.y); y < Math.min(img.getHeight(), r.y + r.height); y++) {
            for (int x = Math.max(0, r.x); x < Math.min(img.getWidth(), r.x + r.width); x++) {
                int p = img.getRGB(x, y);
                int d = Math.abs(((p >> 16) & 255) - c.getRed()) + Math.abs(((p >> 8) & 255) - c.getGreen()) + Math.abs((p & 255) - c.getBlue());
                n += d < 90 ? 1 : 0;
            }
        }
        return n;
    }

    private static void testBelowZero() throws Exception {
        System.out.println("Balken und Kurve unter null");
        final FBarChart[] bar = new FBarChart[1];
        final BufferedImage[] img = new BufferedImage[2];
        final int[] zero = new int[4];
        final double[] axis = new double[6];
        final Rectangle[] box = new Rectangle[2];
        final Color teal = new Color(0x00B5AD);
        ui(() -> {
            bar[0] = new FBarChart();
            bar[0].animated = false;
            bar[0].setNiceAxis(true);
            DefaultFBarChartModel m = new DefaultFBarChartModel("Saldo", new String[] {"Januar", "Februar", "März"});
            m.addDataset(new FBarChartDataset("Saldo", teal, new double[] {6496, -3210, 1200}));
            bar[0].setModel(m);
            img[0] = paint(bar[0], 520, 360);
            zero[0] = bar[0].getZeroLineY();
            axis[0] = bar[0].getAxisMinimum();
            axis[1] = bar[0].getAxisMaximum();
            box[0] = bar[0].getCategoryBounds(0);
            box[1] = bar[0].getCategoryBounds(1);
            DefaultFBarChartModel plus = new DefaultFBarChartModel("Saldo", new String[] {"Januar", "Februar", "März"});
            plus.addDataset(new FBarChartDataset("Saldo", teal, new double[] {6496, 3210, 1200}));
            bar[0].setModel(plus);
            img[1] = paint(bar[0], 520, 360);
            zero[1] = bar[0].getZeroLineY();
            axis[2] = bar[0].getAxisMinimum();
            axis[3] = bar[0].getAxisMaximum();
            DefaultFBarChartModel minus = new DefaultFBarChartModel("Saldo", new String[] {"a", "b"});
            minus.addDataset(new FBarChartDataset("Saldo", teal, new double[] {-5, -12}));
            bar[0].setModel(minus);
            paint(bar[0], 520, 360);
            zero[2] = bar[0].getZeroLineY();
            axis[4] = bar[0].getAxisMinimum();
            axis[5] = bar[0].getAxisMaximum();
        });
        check("FBarChart mit 6496, -3210, 1200: runde Achse von " + axis[0] + " bis " + axis[1] + ", die Nulllinie liegt in der Fläche",
                axis[0] <= -3210 && axis[0] >= -5000 && axis[1] >= 6496 && axis[1] <= 8000 && zero[0] > 100 && zero[0] < 300
                && axis[2] == 0 && zero[1] > zero[0] + 40);
        Rectangle below = new Rectangle(box[1].x, zero[0] + 3, box[1].width, 360 - zero[0] - 3);
        Rectangle above = new Rectangle(box[1].x, 0, box[1].width, zero[0] - 3);
        Rectangle firstBelow = new Rectangle(box[0].x, zero[0] + 3, box[0].width, 360 - zero[0] - 3);
        check("  … der negative Balken hängt unter der Nulllinie, der positive steht darüber: " + colored(img[0], below, teal) + " / "
                + colored(img[0], above, teal) + " / " + colored(img[0], firstBelow, teal), colored(img[0], below, teal) > 400
                && colored(img[0], above, teal) < 40 && colored(img[0], firstBelow, teal) < 40
                && colored(img[0], new Rectangle(box[0].x, 0, box[0].width, zero[0] - 3), teal) > 800);
        check("  … nur negative Werte: Die Achse endet oben an der Nulllinie (" + axis[4] + " bis " + axis[5] + ")", axis[5] == 0
                && axis[4] <= -12 && zero[2] < 120);

        final FCurveLineChart[] curve = new FCurveLineChart[1];
        ui(() -> {
            curve[0] = new FCurveLineChart();
            curve[0].setAnimated(false);
            DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
            m.setCategories(Arrays.asList("Mo", "Di", "Mi", "Do", "Fr"));
            m.addSeries("Pegel", new double[] {12, -8, 3, -15, 20});
            curve[0].setModel(m);
            img[0] = paint(curve[0], 520, 320);
            zero[0] = curve[0].getZeroLineY();
            axis[0] = curve[0].getAxisMinimum();
            DefaultCurveLineChartModel plus = new DefaultCurveLineChartModel();
            plus.setCategories(Arrays.asList("Mo", "Di", "Mi", "Do", "Fr"));
            plus.addSeries("Pegel", new double[] {12, 8, 3, 15, 20});
            curve[0].setModel(plus);
            img[1] = paint(curve[0], 520, 320);
            zero[1] = curve[0].getZeroLineY();
            axis[1] = curve[0].getAxisMinimum();
        });
        check("FCurveLineChart mit 12, -8, 3, -15, 20: Die Achse reicht bis " + axis[0] + ", die Nulllinie liegt in der Fläche; ohne "
                + "negative Werte bleibt sie am unteren Rand", axis[0] <= -15 && axis[0] >= -30 && zero[0] > 60 && zero[0] < 260
                && axis[1] == 0 && zero[1] > zero[0] + 30 && differing(img[0], img[1], new Rectangle(0, zero[0], 520, 320 - zero[0])) > 500);

        ResultCursor minus = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("SALDO", Types.NUMERIC)),
                new Cell[] {txt("A"), num("5")}, new Cell[] {txt("B"), num("-3.5")}, new Cell[] {txt("C"), num("-1")});
        ChartSpec s = spec(ChartKind.BALKEN, 0, 1);
        s.setAgg(ChartAgg.SUMME);
        final ChartData d = local(minus, s);
        final double[] shown = new double[2];
        ui(() -> {
            ChartFaces.Bars face = (ChartFaces.Bars) ChartFaces.create(ChartKind.BALKEN);
            face.show(d);
            paint(face.getComponent(), 500, 340);
            shown[0] = ((FBarChart) face.getComponent()).getAxisMinimum();
            shown[1] = ((FBarChart) face.getComponent()).getModel().getDatasets().get(0).getValue(d.indexOf("B"));
        });
        check("Die Diagramm-Ansicht reicht negative Summen unverändert an die Balken: -3,5 bleibt -3,5, ohne Anmerkung",
                d.hasNegatives() && d.getValue(0, d.indexOf("B")) == -3.5 && shown[1] == -3.5 && shown[0] <= -3.5
                && !d.getNote().contains("negativ"));
    }

    // ------------------------------------------------------------------ Vorschlag

    private static ResultCursor measures(int n, boolean second, boolean id) {
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        if (id) {
            cols.add(col("ID", Types.NUMERIC));
        }
        cols.add(col("TIEFE", Types.NUMERIC));
        if (second) {
            cols.add(col("PEGEL", Types.NUMERIC));
        }
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < n; i++) {
            List<Cell> row = new ArrayList<Cell>();
            if (id) {
                row.add(num(String.valueOf(i + 1)));
            }
            row.add(num(String.valueOf((i * 37) % 90)));
            if (second) {
                row.add(num(String.valueOf(500 + (i * 53) % 40)));
            }
            rows.add(row.toArray(new Cell[0]));
        }
        return ResultCursor.memory("t", cols, rows);
    }

    private static void testAdvisor() {
        System.out.println("Vorschlag");
        ChartSpec two = ChartAdvisor.suggest(measures(80, true, true));
        check("ID und zwei Messwerte in 80 Zeilen: Streuung, TIEFE nach rechts, PEGEL nach oben, ohne Gruppe: " + two,
                two.getKind() == ChartKind.STREUUNG && Arrays.equals(two.getValues(), new int[] {1, 2}) && two.getCategory() == -1);
        ChartSpec one = ChartAdvisor.suggest(measures(80, false, false));
        check("Eine einzelne Messwertspalte in 80 Zeilen: Histogramm: " + one, one.getKind() == ChartKind.HISTOGRAMM
                && Arrays.equals(one.getValues(), new int[] {0}));
        ChartSpec few = ChartAdvisor.suggest(measures(12, true, true));
        check("Dieselben Spalten in zwölf Zeilen bleiben ein Diagramm je Zeile: " + few, few.getKind() != ChartKind.STREUUNG
                && few.getKind() != ChartKind.HISTOGRAMM);
        ResultCursor withText = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("TIEFE", Types.NUMERIC), col("PEGEL", Types.NUMERIC)),
                new Cell[] {txt("Niendorf"), num("3"), num("501")}, new Cell[] {txt("Niendorf"), num("4"), num("498")});
        check("Mit einer Textspalte bleibt es bei Kategorie und Verdichtung", ChartAdvisor.suggest(withText).getKind() == ChartKind.BALKEN);
        // die Formen, mit denen der Prüflauf gegen die echte Datenbank fragt: Viertelwerte und 40 verschiedene Pegel in 200 Zeilen
        List<Cell[]> rows = new ArrayList<Cell[]>();
        List<Cell[]> single = new ArrayList<Cell[]>();
        for (int i = 1; i <= 200; i++) {
            String tiefe = new java.math.BigDecimal((i * 37) % 90).divide(new java.math.BigDecimal(4)).toPlainString();
            rows.add(new Cell[] {num(String.valueOf(i)), num(tiefe), num(String.valueOf(500 + (i * 53) % 40))});
            single.add(new Cell[] {num(tiefe)});
        }
        ChartSpec real = ChartAdvisor.suggest(ResultCursor.memory("t", Arrays.asList(col("ID", Types.NUMERIC), col("TIEFE", Types.NUMERIC),
                col("PEGEL", Types.NUMERIC)), rows));
        ChartSpec realOne = ChartAdvisor.suggest(ResultCursor.memory("t", Arrays.asList(col("TIEFE", Types.NUMERIC)), single));
        check("  … 200 Zeilen mit Viertelwerten: Streuung; die Spalte allein: Histogramm: " + real + " | " + realOne,
                real.getKind() == ChartKind.STREUUNG && Arrays.equals(real.getValues(), new int[] {1, 2})
                && realOne.getKind() == ChartKind.HISTOGRAMM);
    }

    // ------------------------------------------------------------------ Rechenkern

    private static void testCompute() {
        System.out.println("Rechenkern: Streuung und Histogramm");
        ResultCursor c = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("TIEFE", Types.NUMERIC), col("PEGEL", Types.NUMERIC)),
                new Cell[] {txt("Niendorf"), num("3"), num("501")}, new Cell[] {txt("Scharbeutz"), num("4.5"), num("-2")},
                new Cell[] {txt("Niendorf"), num(null), num("7")}, new Cell[] {txt(null), num("1"), num("1")},
                new Cell[] {txt("Scharbeutz"), num("9"), num(null)}, new Cell[] {txt("Niendorf"), num("3"), num("501")});
        ChartData xy = local(c, spec(ChartKind.STREUUNG, 0, 1, 2));
        check("Streuung: jede Zeile mit beiden Zahlen ein Punkt, gleiche Zeilen bleiben zwei Punkte; zwei Zeilen fallen aus: "
                + xy.getTitle() + " | " + xy.getNote(), xy.getCategoryCount() == 4 && xy.getTitle().equals("PEGEL gegen TIEFE nach ORT")
                && xy.getValue(0, 1) == 4.5 && xy.getValue(1, 1) == -2 && Arrays.equals(xy.getRows(3), new int[] {5})
                && xy.getCategory(0).equals("Niendorf") && xy.getCategory(2).equals("(null)")
                && xy.getNote().equals("ganzes Ergebnis, 6 Zeilen  ·  2 Zeilen ohne Wert ausgelassen") && xy.categoryOfRow(5) == 3
                && xy.categoryOfRow(2) == -1);
        ChartSpec summed = spec(ChartKind.STREUUNG, 0, 1, 2);
        summed.setAgg(ChartAgg.SUMME);
        check("  … eine eingestellte Verdichtung gilt für die Streuung nicht", local(c, summed).getCategoryCount() == 4);
        ChartData x = local(c, spec(ChartKind.STREUUNG, -1, 1));
        check("  … mit einer Zahlenspalte: der Wert je Zeile: " + x.getTitle(), x.getCategoryCount() == 5 && x.getSeriesCount() == 1
                && x.getTitle().equals("TIEFE je Zeile") && Arrays.equals(x.getRows(2), new int[] {3}));
        ResultCursor gaps = cursor(Arrays.asList(col("A", Types.NUMERIC), col("B", Types.NUMERIC)), new Cell[] {num("1"), num(null)},
                new Cell[] {num(null), num("2")});
        final ChartData nothing = local(gaps, spec(ChartKind.STREUUNG, -1, 0, 1));
        boolean shown;
        try {
            ChartFace f = ChartFaces.create(ChartKind.STREUUNG);
            f.show(nothing);
            f.select(0);
            paint(f.getComponent(), 300, 200);
            shown = f.getSelected() == -1;
        } catch (RuntimeException ex) {
            shown = false;
        }
        check("  … hat keine Zeile beide Zahlen, bleibt die Fläche leer und die Notiz sagt warum: " + nothing.getNote(),
                nothing.getCategoryCount() == 0 && nothing.getNote().endsWith("2 Zeilen ohne Wert ausgelassen") && shown);
        List<Cell[]> many = new ArrayList<Cell[]>();
        for (int i = 0; i < 5200; i++) {
            many.add(new Cell[] {num(String.valueOf(i)), num(String.valueOf((i * 37) % 1000))});
        }
        ChartData cut = local(ResultCursor.memory("t", Arrays.asList(col("A", Types.NUMERIC), col("B", Types.NUMERIC)), many),
                spec(ChartKind.STREUUNG, -1, 0, 1));
        check("  … über 5000 Zeilen zeigt die Streuung die ersten 5000 und sagt es: " + cut.getNote(), cut.getCategoryCount() == 5000
                && cut.getNote().endsWith("die ersten 5000 von 5200 Zeilen"));
        ChartSpec pick = spec(ChartKind.STREUUNG, 0, 1, 2);
        pick.setBasis(ChartBasis.AUSWAHL);
        check("  … „Nur die Auswahl“ zeigt die gewählten Zeilen", local(c, pick, 0, 1, 2).getCategoryCount() == 2);

        ResultCursor v = cursor(Arrays.asList(col("WERT", Types.NUMERIC)), new Cell[] {num("0")}, new Cell[] {num("9.99")},
                new Cell[] {num("10")}, new Cell[] {num("10.0")}, new Cell[] {num("19.999")}, new Cell[] {num("20")},
                new Cell[] {num(null)}, new Cell[] {num("-0.5")}, new Cell[] {num("49")}, new Cell[] {num("-10")}, new Cell[] {num(null)});
        ChartSpec hs = spec(ChartKind.HISTOGRAMM, -1, 0);
        hs.setBins(5);
        ChartData h = local(v, hs);
        ChartBins bins = h.getBins();
        check("Histogramm über -10 … 49 mit etwa 5 Klassen: Breite 10 ab -10: " + Arrays.toString(h.getCategories()) + " | " + h.getNote(),
                bins != null && bins.getStep().intValue() == 10 && bins.getLower().intValue() == -10 && h.getCategoryCount() == 6
                && h.getCategory(0).equals("-10 – 0") && h.getCategory(5).equals("40 – 50") && h.getTitle().equals("Verteilung von WERT")
                && h.getNote().equals("ganzes Ergebnis, 11 Zeilen  ·  6 Klassen der Breite 10, 2 Zeilen ohne Wert"));
        check("  … ein Wert auf der Grenze gehört zur oberen Klasse; 10 und 10.0 sind derselbe; NULL zählt nicht: "
                + Arrays.toString(h.getValues(0)), Arrays.equals(h.getValues(0), new double[] {2, 2, 3, 1, 0, 1})
                && Arrays.equals(h.getRows(0), new int[] {7, 9}) && Arrays.equals(h.getRows(2), new int[] {2, 3, 4})
                && h.categoryOfRow(5) == 3 && h.categoryOfRow(6) == -1 && Math.abs(bins.getMean() - 108.489 / 9) < 1e-9);
        hs.setBins(0);
        ChartData auto = local(v, hs);
        check("  … ohne Vorgabe bestimmt die Zahl der Werte die Klassen (9 Werte: etwa 5): " + auto.getCategoryCount(),
                auto.getCategoryCount() == 6);
        hs.setBins(40);
        ChartData wide = local(v, hs);
        ChartData most = local(cursor(Arrays.asList(col("WERT", Types.NUMERIC)), new Cell[] {num("0")}, new Cell[] {num("56.4")}), hs);
        check("  … die runde Breite kommt der gewünschten Zahl am nächsten: etwa 40 werden hier 30 Klassen der Breite 2, im äußersten Fall 57",
                wide.getBins().getStep().intValue() == 2 && wide.getCategoryCount() == 30 && most.getBins().getStep().intValue() == 1
                && most.getCategoryCount() == 57 && most.getCategoryCount() <= ChartKind.HISTOGRAMM.getLimit());
        ResultCursor dec = cursor(Arrays.asList(col("WERT", Types.NUMERIC)), new Cell[] {num("0.1")}, new Cell[] {num("0.2")},
                new Cell[] {num("0.3")}, new Cell[] {num("0.7")}, new Cell[] {num(".30")}, new Cell[] {num("0.35")});
        ChartSpec ds = spec(ChartKind.HISTOGRAMM, -1, 0);
        ds.setBins(5);
        ChartData dh = local(dec, ds);
        check("  … Dezimalgrenzen rechnen dezimal: 0.3 fällt in „0.3 – 0.4“ und nicht darunter: " + Arrays.toString(dh.getCategories()),
                dh.getBins().getStep().toPlainString().equals("0.1") && dh.getCategory(2).equals("0.3 – 0.4") && dh.getValue(0, 2) == 3
                && dh.getValue(0, 1) == 1 && dh.getCategoryCount() == 7);
        ResultCursor same = cursor(Arrays.asList(col("WERT", Types.NUMERIC)), new Cell[] {num("7")}, new Cell[] {num("7")});
        ResultCursor none = cursor(Arrays.asList(col("WERT", Types.NUMERIC)), new Cell[] {num(null)});
        ChartData one = local(same, spec(ChartKind.HISTOGRAMM, -1, 0));
        ChartData empty = local(none, spec(ChartKind.HISTOGRAMM, -1, 0));
        check("  … lauter gleiche Werte: eine Klasse; gar kein Wert: eine leere Klasse und die Notiz sagt es: " + empty.getNote(),
                one.getCategoryCount() == 1 && one.getValue(0, 0) == 2 && one.getCategory(0).equals("7 – 8") && empty.getCategoryCount() == 1
                && empty.getValue(0, 0) == 0 && empty.getNote().endsWith("1 Zeile ohne Wert"));
        ChartSpec sel = spec(ChartKind.HISTOGRAMM, -1, 0);
        sel.setBasis(ChartBasis.AUSWAHL);
        ChartData part = local(v, sel, 1, 2, 3);
        check("  … „Nur die Auswahl“ teilt nur die gewählten Zeilen ein: " + part.getNote(), part.getNote().startsWith("3 Zeilen gewählt  ·  ")
                && part.max() >= 2 && Arrays.equals(part.getRows(part.categoryOfRow(1)), new int[] {1}));
    }

    // ------------------------------------------------------------------ Abfrage und Lader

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

    private static void testSqlAndLoader() throws Exception {
        System.out.println("Die zählende Abfrage; Speicher oder Datenbank");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(session(db, "lader13"));
        final ResultCursor c = open(runner, "SELECT * FROM kanten gen_500");
        check("Der Wertebereich: eine Zeile mit kleinstem, größtem, Zahl der Werte, Zahl der Zeilen und Mittel", ChartSql.range(c, 2).equals(
                "SELECT MIN(DIAGRAMM_Q.\"LENGTH_METERS\"), MAX(DIAGRAMM_Q.\"LENGTH_METERS\"), COUNT(DIAGRAMM_Q.\"LENGTH_METERS\"), COUNT(*),"
                + " AVG(DIAGRAMM_Q.\"LENGTH_METERS\")\n  FROM (\nSELECT * FROM kanten gen_500\n) DIAGRAMM_Q"));
        Map<String, List<String[]>> cache = new HashMap<String, List<String[]>>();
        ChartSpec s = spec(ChartKind.HISTOGRAMM, -1, 2);
        ChartData fromDb = load(c, s, runner, cache);
        check("Fehlen noch Zeilen, zählt die Datenbank in zwei Schritten: zehn Klassen der Breite 20, zusammen 500: " + fromDb.getNote(),
                db.chartQueries == 2 && fromDb.isFromDatabase() && fromDb.getCategoryCount() == 10 && fromDb.getBins().getStep().intValue() == 20
                && sum(fromDb) == 500 && fromDb.getNote().equals("ganzes Ergebnis, von der Datenbank gezählt  ·  10 Klassen der Breite 20"));
        check("Die zählende Abfrage: FLOOR über die Klassenbreite, NULL bleibt draußen", ChartSql.histogram(c, fromDb.getBins()).equals(
                "SELECT FLOOR((DIAGRAMM_Q.\"LENGTH_METERS\" - 0) / 20) AS K, COUNT(*) AS V1\n  FROM (\nSELECT * FROM kanten gen_500\n) DIAGRAMM_Q\n"
                + " WHERE DIAGRAMM_Q.\"LENGTH_METERS\" IS NOT NULL\n GROUP BY FLOOR((DIAGRAMM_Q.\"LENGTH_METERS\" - 0) / 20)"));
        int attached = 0;
        boolean right = true;
        for (int k = 0; k < fromDb.getCategoryCount(); k++) {
            for (int r : fromDb.getRows(k)) {
                attached++;
                double v = Double.parseDouble(c.getRow(r)[2].getText());
                right &= v >= k * 20 && v < (k + 1) * 20;
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrer Klasse", attached == 200 && right);
        load(c, s, runner, cache);
        check("Dieselbe Frage noch einmal kommt aus dem Gedächtnis", db.chartQueries == 2);
        ChartSpec fine = spec(ChartKind.HISTOGRAMM, -1, 2);
        fine.setBins(40);
        ChartData fineDb = load(c, fine, runner, cache);
        check("Etwa 40 Klassen: Der Wertebereich ist bekannt, gezählt wird einmal neu; Breite 5: " + fineDb.getNote(), db.chartQueries == 3
                && fineDb.getBins().getStep().intValue() == 5 && fineDb.getCategoryCount() == 39 && fineDb.getCategory(0).equals("5 – 10")
                && sum(fineDb) == 500);
        ChartSpec loadedOnly = spec(ChartKind.HISTOGRAMM, -1, 2);
        loadedOnly.setBasis(ChartBasis.GELADEN);
        ChartData mem200 = load(c, loadedOnly, runner, cache);
        check("Geladene Zeilen: ohne Datenbank, 200 Werte: " + mem200.getNote(), db.chartQueries == 3 && !mem200.isFromDatabase()
                && sum(mem200) == 200 && mem200.getNote().startsWith("200 Zeilen geladen, weitere vorhanden  ·  "));
        ChartData scatter = load(c, spec(ChartKind.STREUUNG, 1, 2, 0), runner, cache);
        check("Eine Streuung bleibt bei den geladenen Zeilen und sagt, wie der Rest kommt: " + scatter.getNote(), db.chartQueries == 3
                && scatter.getCategoryCount() == 200 && scatter.getNote().startsWith("200 Zeilen geladen, weitere vorhanden: „Alle laden“"));
        ChartData idDb = load(c, spec(ChartKind.HISTOGRAMM, -1, 0), runner, null);

        final boolean[] all = new boolean[1];
        ui(() -> runner.fetchAll(c, () -> all[0] = true));
        waitFor(() -> all[0], 8000);
        int queries = db.chartQueries;
        ChartData mem = load(c, s, runner, null);
        ChartData fineMem = load(c, fine, runner, null);
        ChartData idMem = load(c, spec(ChartKind.HISTOGRAMM, -1, 0), runner, null);
        check("Ganz geladen zählt der Speicher und kommt in allen drei Fällen auf die Klassen und Zahlen der Datenbank: " + mem.getNote(),
                c.getRowCount() == 500 && db.chartQueries == queries && !mem.isFromDatabase() && same(mem, fromDb) && same(fineMem, fineDb)
                && same(idMem, idDb) && mem.getNote().equals("ganzes Ergebnis, 500 Zeilen  ·  10 Klassen der Breite 20"));
        check("Der Mittelwert ist derselbe: " + mem.getBins().getMean(), Math.abs(mem.getBins().getMean() - fromDb.getBins().getMean()) < 1e-6);
        ChartData big = load(c, spec(ChartKind.STREUUNG, 1, 2, 0), runner, null);
        check("Die Streuung zeigt jetzt alle 500 Zeilen", big.getCategoryCount() == 500 && big.getNote().equals("ganzes Ergebnis, 500 Zeilen"));

        ResultCursor twice = open(runner, "SELECT a.*, a.id AS doppelt FROM kanten a gen_300");
        ChartData fallback = twice == null ? null : load(twice, s, runner, null);
        check("Lehnt die Datenbank die umhüllte Abfrage ab, gelten die geladenen Zeilen, mit Begründung: "
                + (fallback == null ? "kein Ergebnis" : fallback.getNote()), fallback != null && !fallback.isFromDatabase()
                && fallback.getNote().startsWith("Die Datenbank konnte nicht zählen (ORA-00918") && sum(fallback) == 200);
        ResultCursor nulls = open(runner, "SELECT a.* FROM kanten a gen_300 /* ohnewert */");
        ChartData without = nulls == null ? null : load(nulls, s, runner, null);
        check("Findet die Datenbank keinen einzigen Wert, bleibt eine leere Klasse, und die Notiz zählt die Zeilen ohne Wert: "
                + (without == null ? "kein Ergebnis" : without.getNote()), without != null && without.isFromDatabase()
                && without.getCategoryCount() == 1 && sum(without) == 0
                && without.getNote().equals("ganzes Ergebnis, von der Datenbank gezählt  ·  kein Wert in der Spalte, 300 Zeilen ohne Wert"));
        runner.shutdown();
    }

    private static double sum(ChartData d) {
        double s = 0;
        for (double v : d.getValues(0)) {
            s += v;
        }
        return s;
    }

    private static boolean same(ChartData a, ChartData b) {
        return Arrays.equals(a.getCategories(), b.getCategories()) && Arrays.equals(a.getValues(0), b.getValues(0));
    }

    // ------------------------------------------------------------------ Darstellungen

    private static void testFaces() throws Exception {
        System.out.println("Darstellungen in der Ansicht");
        String[] orte = {"Niendorf", "Timmendorfer Strand", "Scharbeutz", "Travemünde", "Neustadt", "Grömitz", "Haffkrug", "Sierksdorf",
            "Pelzerhaken", "Kellenhusen"};
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < 60; i++) {
            rows.add(new Cell[] {txt(orte[i % orte.length]), num(String.valueOf((i * 37) % 90)), num(String.valueOf(500 - (i * 53) % 40))});
        }
        final ResultCursor c = ResultCursor.memory("t", Arrays.asList(col("ORT", Types.VARCHAR), col("TIEFE", Types.NUMERIC),
                col("PEGEL", Types.NUMERIC)), rows);
        final ChartData d = local(c, spec(ChartKind.STREUUNG, 0, 1, 2));
        final ChartFaces.Scatter[] face = new ChartFaces.Scatter[1];
        final List<Integer> picked = new ArrayList<Integer>();
        final int[] got = new int[4];
        ui(() -> {
            face[0] = (ChartFaces.Scatter) ChartFaces.create(ChartKind.STREUUNG);
            face[0].setPick(item -> picked.add(Integer.valueOf(item)));
            face[0].show(d);
            face[0].getChart().setAnimated(false);
            paint(face[0].getComponent(), 700, 420);
            face[0].select(27);
            got[0] = face[0].getChart().getSelectedSeries();
            got[1] = face[0].getChart().getSelectedIndex();
            Point p = face[0].getChart().getPointLocation(7, 3);
            face[0].getChart().simulateClickForTest(p.x, p.y);
            got[2] = face[0].getSelected();
        });
        com.dan.fscatterchart.FScatterChartModel m = face[0].getChart().getModel();
        check("Streuung: zehn Orte werden sieben Gruppen und „Übrige“; jede Zeile ein Punkt; die Achsen heißen wie die Spalten",
                m.getSeriesCount() == 8 && m.getSeriesName(0).equals("Niendorf") && m.getSeriesName(7).equals("Übrige")
                && m.getPointCount(0) == 6 && m.getPointCount(7) == 18 && m.getXTitle().equals("TIEFE") && m.getYTitle().equals("PEGEL")
                && m.getX(2, 1) == (12 * 37) % 90 && m.getY(2, 1) == 500 - (12 * 53) % 40);
        // Zeile 28 (Index 27) ist der dritte Punkt von „Sierksdorf“, der achten Gruppe und damit der ersten in „Übrige“
        check("  … select(Zeile) findet Reihe und Punkt, ohne zu melden; ein Klick meldet die Zeile des Punkts: " + got[0] + "/" + got[1]
                + " " + picked, got[0] == 7 && got[1] == 6 && picked.size() == 1 && picked.get(0).intValue() == got[2] && got[2] >= 0
                && seriesOf(orte, d, got[2]) == 7 && Arrays.equals(d.getRows(got[2]), new int[] {got[2]}));
        final ChartData plain = local(c, spec(ChartKind.STREUUNG, -1, 1));
        ui(() -> face[0].show(plain));
        com.dan.fscatterchart.FScatterChartModel pm = face[0].getChart().getModel();
        check("  … mit einer Zahlenspalte steht die Zeilennummer nach rechts", pm.getSeriesCount() == 1 && pm.getXTitle().equals("Zeile")
                && pm.getYTitle().equals("TIEFE") && pm.getX(0, 4) == 5 && pm.getY(0, 4) == (4 * 37) % 90);

        ChartSpec hs = spec(ChartKind.HISTOGRAMM, -1, 1);
        hs.setBins(10);
        final ChartData h = local(c, hs);
        final ChartFaces.Histogram[] hist = new ChartFaces.Histogram[1];
        picked.clear();
        ui(() -> {
            hist[0] = (ChartFaces.Histogram) ChartFaces.create(ChartKind.HISTOGRAMM);
            hist[0].setPick(item -> picked.add(Integer.valueOf(item)));
            hist[0].show(h);
            hist[0].getChart().setAnimated(false);
            paint(hist[0].getComponent(), 700, 420);
            hist[0].select(4);
            got[0] = hist[0].getSelected();
            Rectangle r = hist[0].getChart().getBinBounds(2);
            hist[0].getChart().simulateClickForTest(r.x + r.width / 2, r.y + r.height - 3);
        });
        com.dan.fhistogram.FHistogramModel fm = hist[0].getChart().getModel();
        check("Histogramm: die Klassen des Rechenkerns, der Mittelwert als Marke, die Achse heißt wie die Spalte: " + fm.getBinCount(),
                fm.getBinCount() == h.getCategoryCount() && fm.getLowerBound(0) == 0 && fm.getUpperBound(fm.getBinCount() - 1) == 90
                && fm.getCount(3) == h.getValue(0, 3) && fm.getMarkerCount() == 1 && fm.getMarkerLabel(0).equals("Mittelwert")
                && Math.abs(fm.getMarkerValue(0) - h.getBins().getMean()) < 1e-9 && fm.getValueTitle().equals("TIEFE"));
        check("  … select(Klasse) meldet nichts, ein Klick meldet die Klasse: " + picked, got[0] == 4 && picked.equals(Arrays.asList(2)));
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

    private static int seriesOf(String[] orte, ChartData d, int item) {
        int at = Arrays.asList(orte).indexOf(d.getCategory(item));
        return Math.min(at, ChartFaces.Scatter.GROUPS);
    }

    // ------------------------------------------------------------------ Hauptfenster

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

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw13-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw13.properties")), store, new MemoryPasswordVault(), cm,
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
        check("Das Ergebnis steht als Balken da; die Leiste bietet jede Art, der Befehl „Diagramm als Bild speichern“ steht im Menü",
                opened && view.getFace().getKind() == ChartKind.BALKEN && view.getKinds().getPillCount() == ChartKind.values().length
                && view.getKinds().getLabel(ChartKind.HISTOGRAMM.ordinal()).equals("Histogramm")
                && w[0].getBefehle().finde("chart.image") != null && !view.getBinsBox().isVisible()
                && view.getAggBox().isVisible());
        final int before = db.chartQueries;

        // Histogramm
        ui(() -> view.getKinds().select(ChartKind.HISTOGRAMM.ordinal()));
        boolean hist = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.HISTOGRAMM && view.getData().getBins() != null, 6000);
        check("Histogramm: Die Datenbank zählt LENGTH_METERS in zehn Klassen (zwei Fragen): " + view.getTitleText() + " | " + view.getNoteText(),
                hist && db.chartQueries == before + 2 && view.getTitleText().equals("Verteilung von LENGTH_METERS  ·  SQL 1")
                && view.getNoteText().equals("ganzes Ergebnis, von der Datenbank gezählt  ·  10 Klassen der Breite 20")
                && view.getData().getCategoryCount() == 10);
        check("  … Kategorie, Verdichtung und Zeitraster sind verborgen, die Klassenwahl ist da; eine Zahlenspalte ist gewählt",
                !view.getCategoryBox().isVisible() && !view.getAggBox().isVisible() && !view.getBucketBox().isVisible()
                && view.getBinsBox().isVisible() && Arrays.equals(view.getStrip().getActive(), new int[] {2}));
        shot(w[0].getFrame().getRootPane(), "diagramm_histogramm");
        ui(() -> view.simulatePickForTest(2));
        boolean inBin = grid.getTable().getSelectedRowCount() > 0;
        for (int r : grid.getTable().getSelectedRows()) {
            double v = Double.parseDouble(grid.getResult().getRow(r)[2].getText());
            inBin &= v >= 40 && v < 60;
        }
        check("  … ein Klick auf die Klasse 40 – 60 wählt ihre geladenen Zeilen im Grid: " + w[0].getStatusBar().getMessage(), inBin
                && grid.getTable().getSelectedRowCount() == view.getData().getRows(2).length
                && w[0].getStatusBar().getMessage().startsWith("LENGTH_METERS von 40 bis unter 60: "));
        ui(() -> grid.selectRow(4));
        final double fifth = Double.parseDouble(grid.getResult().getRow(4)[2].getText());
        check("  … eine Zeile im Grid hebt ihre Klasse hervor", view.getFace().getSelected() == (int) (fifth / 20));
        ui(() -> view.getBinsBox().setSelectedIndex(2));
        boolean twenty = waitFor(() -> !view.isLoading() && view.getData().getCategoryCount() == 20, 6000);
        check("  … „etwa 20 Klassen“: Der Wertebereich ist bekannt, gezählt wird einmal neu; Breite 10: " + view.getNoteText(), twenty
                && db.chartQueries == before + 3 && view.getNoteText().endsWith("20 Klassen der Breite 10"));
        ui(() -> view.getStrip().toggle(0));
        boolean ids = waitFor(() -> !view.isLoading() && view.getTitleText().startsWith("Verteilung von ID"), 6000);
        check("  … eine andere Zahlenspalte tritt an die Stelle der ersten: " + view.getTitleText(), ids
                && Arrays.equals(view.getStrip().getActive(), new int[] {0}));

        // Streuung
        ui(() -> view.getKinds().select(ChartKind.STREUUNG.ordinal()));
        boolean scatter = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.STREUUNG
                && view.getData().getSeriesCount() == 2, 6000);
        final int asked = db.chartQueries;
        check("Streuung: Die zweite Zahlenspalte kommt von selbst dazu; 200 geladene Zeilen sind 200 Punkte: " + view.getTitleText()
                + " | " + view.getNoteText(), scatter && view.getData().getCategoryCount() == 200
                && view.getTitleText().equals("LENGTH_METERS gegen ID nach STREET_NAME  ·  SQL 1")
                && view.getNoteText().startsWith("200 Zeilen geladen, weitere vorhanden: „Alle laden“"));
        check("  … die Kategorie heißt jetzt Gruppe; Verdichtung und Klassenwahl sind verborgen", view.getCategoryBox().isVisible()
                && view.getCategoryLabelText().equals("Gruppe") && !view.getAggBox().isVisible() && !view.getBinsBox().isVisible());
        final ChartFaces.Scatter face = (ChartFaces.Scatter) view.getFace();
        check("  … acht Straßen: sieben Gruppen und „Übrige“", face.getChart().getModel().getSeriesCount() == 8
                && face.getChart().getModel().getSeriesName(7).equals("Übrige"));
        shot(w[0].getFrame().getRootPane(), "diagramm_streuung");
        ui(() -> view.simulatePickForTest(57));
        check("  … ein Klick auf einen Punkt wählt seine Zeile im Grid: " + w[0].getStatusBar().getMessage(),
                grid.getTable().getSelectedRowCount() == 1 && grid.getSelectedRow() == 57
                && w[0].getStatusBar().getMessage().startsWith("Zeile 58 im Grid gewählt  ·  STREET_NAME = "));
        ui(() -> grid.selectRow(120));
        check("  … eine Zeile im Grid setzt das Fadenkreuz auf ihren Punkt", view.getFace().getSelected() == 120
                && face.getChart().getSelectedIndex() >= 0);
        ui(() -> view.getCategoryBox().setSelectedIndex(0));
        boolean ungrouped = waitFor(() -> !view.isLoading() && face.getChart().getModel().getSeriesCount() == 1, 6000);
        check("  … ohne Gruppe bleibt eine Reihe; die Datenbank wurde für die Streuung nicht gefragt: " + view.getTitleText(), ungrouped
                && db.chartQueries == asked && view.getTitleText().equals("LENGTH_METERS gegen ID  ·  SQL 1"));

        // Bild
        final BufferedImage[] img = new BufferedImage[1];
        final File target = new File(home, "streuung");
        final boolean[] saved = new boolean[2];
        ui(() -> {
            img[0] = view.renderImage();
            try {
                saved[0] = view.saveImage(target);
            } catch (java.io.IOException ex) {
                saved[0] = false;
            }
        });
        File png = new File(home, "streuung.png");
        if (png.isFile() && System.getProperty("oradev.shots") != null && !System.getProperty("oradev.shots").isEmpty()) {
            Files.copy(png.toPath(), new File(System.getProperty("oradev.shots"), "diagramm_bild.png").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        BufferedImage read = png.isFile() ? javax.imageio.ImageIO.read(png) : null;
        int bright = 0;
        if (read != null) {
            for (int y = 0; y < read.getHeight(); y += 7) {
                for (int x = 0; x < read.getWidth(); x += 7) {
                    int p = read.getRGB(x, y);
                    bright += ((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255) > 330 ? 1 : 0;
                }
            }
        }
        // unmittelbar nach einem Wechsel der Vorgabe fährt das Diagramm noch ein: Das Bild zeigt trotzdem den fertigen Stand
        final int[] dots = new int[2];
        ui(() -> {
            view.getCategoryBox().setSelectedItem("STREET_NAME");
        });
        waitFor(() -> !view.isLoading() && face.getChart().getModel().getSeriesCount() == 8, 6000);
        ui(() -> {
            BufferedImage early = view.renderImage();
            dots[0] = coloredDots(early);
        });
        Thread.sleep(2500);
        ui(() -> dots[1] = coloredDots(view.renderImage()));
        check("  … gleich nach dem Umstellen gemalt, zeigt das Bild schon alle Punkte: " + dots[0] + " gegen " + dots[1] + " später",
                dots[0] > 2000 && Math.abs(dots[0] - dots[1]) <= dots[1] / 50);
        check("Bild: Das Diagramm samt Titelzeile in doppelter Auflösung; die Endung .png kommt von selbst: "
                + (read == null ? "keine Datei" : read.getWidth() + " × " + read.getHeight()) + " | " + w[0].getStatusBar().getMessage(),
                saved[0] && read != null && img[0] != null && read.getWidth() == img[0].getWidth() && read.getHeight() == img[0].getHeight()
                && read.getWidth() == 2 * view.getStage().getWidth() && read.getHeight() > 2 * view.getStage().getHeight() && bright > 150
                && w[0].getStatusBar().getMessage().startsWith("Diagramm gespeichert: " + png.getAbsolutePath()));
        ui(() -> saved[1] = view.copyImage());
        boolean inClipboard = false;
        try {
            inClipboard = saved[1] && java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor);
        } catch (RuntimeException ex) {
            inClipboard = false;
        }
        check("  … und in die Zwischenablage: " + w[0].getStatusBar().getMessage(), inClipboard
                && w[0].getStatusBar().getMessage().startsWith("Diagramm als Bild in der Zwischenablage"));

        // „Alle laden“: Die Streuung wächst mit
        ui(() -> grid.whenComplete(() -> { }));
        boolean all = waitFor(() -> grid.getResult().getRowCount() == 500 && !view.isLoading() && view.getData().getCategoryCount() == 500, 8000);
        check("„Alle laden“ im Grid: Die Streuung zeigt alle 500 Zeilen: " + view.getNoteText(), all
                && view.getNoteText().equals("ganzes Ergebnis, 500 Zeilen"));
        ui(() -> view.getKinds().select(ChartKind.HISTOGRAMM.ordinal()));
        boolean local = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.HISTOGRAMM && view.getData().getBins() != null, 6000);
        check("  … das Histogramm zählt jetzt im Speicher, ohne die Datenbank zu fragen: " + view.getNoteText(), local
                && db.chartQueries == asked && !view.getData().isFromDatabase() && view.getNoteText().startsWith("ganzes Ergebnis, 500 Zeilen  ·  "));

        // auch die älteren Arten beenden für das Bild ihr Einfahren
        StringBuilder unfinished = new StringBuilder();
        for (final ChartKind kind : new ChartKind[] {ChartKind.BALKEN, ChartKind.KURVE, ChartKind.KREIS, ChartKind.HISTOGRAMM}) {
            ui(() -> view.getKinds().select(kind.ordinal()));
            waitFor(() -> !view.isLoading() && view.getFace().getKind() == kind, 6000);
            final int[] colored = new int[2];
            ui(() -> colored[0] = coloredDots(view.renderImage()));
            Thread.sleep(3000);
            ui(() -> colored[1] = coloredDots(view.renderImage()));
            if (colored[1] < 500 || Math.abs(colored[0] - colored[1]) > colored[1] / 50) {
                unfinished.append(' ').append(kind).append(' ').append(colored[0]).append('/').append(colored[1]);
            }
        }
        check("Balken, Kurve, Kreis und Histogramm: Gleich nach dem Wechsel gemalt, ist das Bild schon das fertige:" + unfinished,
                unfinished.length() == 0);

        // das zweite Thema
        ui(() -> {
            w[0].setTheme(Thema.NAUTIK);
            view.getKinds().select(ChartKind.STREUUNG.ordinal());
        });
        waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.STREUUNG, 6000);
        shot(w[0].getFrame().getRootPane(), "diagramm_streuung_nautik");
        ui(() -> view.getKinds().select(ChartKind.HISTOGRAMM.ordinal()));
        waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.HISTOGRAMM, 6000);
        shot(w[0].getFrame().getRootPane(), "diagramm_histogramm_nautik");
        ui(() -> {
            w[0].setTheme(Thema.LABOR);
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
