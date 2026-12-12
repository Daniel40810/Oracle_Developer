package com.dan.oradev.chart;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fcurvelinechart.FCurveSeries;
import com.dan.fhistogram.DefaultFHistogramModel;
import com.dan.fhistogram.FHistogram;
import com.dan.fhistogram.FHistogramListener;
import com.dan.ficebergchart.DefaultFIcebergChartModel;
import com.dan.ficebergchart.FIceberg;
import com.dan.ficebergchart.FIcebergChart;
import com.dan.ficebergchart.FIcebergChartListener;
import com.dan.ficebergchart.FIcebergChartStyler;
import com.dan.fpiechart.DefaultFPieChartModel;
import com.dan.fpiechart.FPieChart;
import com.dan.fpiechart.FPieChartSlice;
import com.dan.fprismchart.DefaultFPrismChartModel;
import com.dan.fprismchart.FPrismChart;
import com.dan.fprismchart.FPrismChartListener;
import com.dan.fprismchart.FPrismChartStyler;
import com.dan.fprismchart.FRayLabelMode;
import com.dan.fscatterchart.DefaultFScatterChartModel;
import com.dan.fscatterchart.FScatterChart;
import com.dan.fscatterchart.FScatterChartListener;
import com.dan.fscatterchart.FScatterMarker;
import com.dan.fstyle.FColors;
import com.dan.fbubblechart.DefaultFGravityBubbleChartModel;
import com.dan.fbubblechart.FBubbleEntry;
import com.dan.fbubblechart.FGravityBubbleChart;
import com.dan.fbubblechart.FGravityBubbleChartListener;
import com.dan.fdataterrain.DefaultFTerrainModel;
import com.dan.fdataterrain.FDataTerrain;
import com.dan.fdataterrain.FDataTerrainListener;
import com.dan.fphongscatter3d.DefaultFScatterDataModel;
import com.dan.fphongscatter3d.FPhongScatter3D;
import com.dan.fphongscatter3d.FScatterPoint;
import com.dan.fphongscatter3d.FScatterQuality;
import com.dan.fphongscatter3d.FScatterSelectionListener;
import com.dan.fradarchart.DefaultFRadarChartModel;
import com.dan.fradarchart.FRadarChart;
import com.dan.fradarchart.FRadarChartListener;
import com.dan.fradarchart.FRadarDimension;
import com.dan.fradarchart.FRadarSeries;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.Color;
import java.util.Arrays;
import java.util.function.IntConsumer;

import javax.swing.JComponent;

/** Die Darstellungen der Diagramm-Ansicht, jede um eine FStyle-Komponente gebaut. */
public final class ChartFaces {

    private ChartFaces() { }

    public static ChartFace create(ChartKind kind) {
        switch (kind) {
            case KURVE:
                return new Curve();
            case PRISMA:
                return new Prism();
            case KREIS:
                return new Pie();
            case EISBERG:
                return new Iceberg();
            case STREUUNG:
                return new Scatter();
            case HISTOGRAMM:
                return new Histogram();
            case RADAR:
                return new Radar();
            case BLASEN:
                return new Bubbles();
            case GELAENDE:
                return new Terrain();
            case RAUM:
                return new Space();
            default:
                return new Bars();
        }
    }

    /** Werte, wie eine Darstellung ohne Minusbereich sie braucht. */
    private static double[] floor(double[] values) {
        double[] out = values.clone();
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.max(0, out[i]);
        }
        return out;
    }

    private abstract static class Base implements ChartFace {
        IntConsumer pick;
        ChartData scale;
        boolean compact;

        @Override
        public void setScale(ChartData whole) {
            this.scale = whole;
        }

        @Override
        public void setCompact(boolean compact) {
            this.compact = compact;
        }

        double scaleMin() {
            return scale == null ? Double.NaN : scale.getScaleMin();
        }

        double scaleMax() {
            return scale == null ? Double.NaN : scale.getScaleMax();
        }

        @Override
        public void setPick(IntConsumer pick) {
            this.pick = pick;
        }

        void picked(int category) {
            if (pick != null) {
                pick.accept(category);
            }
        }
    }

    // ------------------------------------------------------------------ Balken

    /** Balken: FBarChart; mehrere Zahlenspalten stehen je Kategorie nebeneinander. */
    public static final class Bars extends Base {
        private final FBarChart chart = new FBarChart();

        Bars() {
            // runde Achse mit Platz für die Zahl über dem höchsten Balken; negative Werte hängen unter der Nulllinie
            chart.setNiceAxis(true);
            chart.addFBarChartListener((source, dataset, category) -> picked(category));
            applyTheme();
        }

        @Override
        public ChartKind getKind() { return ChartKind.BALKEN; }

        @Override
        public JComponent getComponent() { return chart; }

        public FBarChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultFBarChartModel m = new DefaultFBarChartModel(d.getTitle(), d.getCategories());
            for (int s = 0; s < d.getSeriesCount(); s++) {
                m.addDataset(new FBarChartDataset(d.getSeriesName(s), ChartColors.series(s), d.getValues(s)));
            }
            int bars = d.getCategoryCount() * d.getSeriesCount();
            // viele Balken fahren als Welle ein; streng nacheinander dauerte es zu lange
            chart.setStaggerMillis(bars <= 5 ? 0 : Math.max(16, Math.min(90, 900 / bars)));
            // mehrere Reihen stehen dicht: Dann zeigt nur die gewählte Kategorie ihre Zahlen
            // in kleinen Bildern stünden die Zahlen übereinander; dort sagt sie der Tooltip bzw. die Auswahl
            chart.setShowValues(!compact && (d.getSeriesCount() <= 1 ? bars <= 48 : bars <= 12));
            chart.yGridLines = compact ? 4 : 5;
            chart.setAxisRange(scaleMin(), scaleMax());
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedCategory(category); }

        @Override
        public int getSelected() { return chart.getSelectedCategory(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.setBackgroundDark(OraLook.bg());
            chart.setBackground(OraLook.bg());
            chart.setGlassRim(FColors.withAlpha(OraLook.rim(), 70));
            chart.setGridColor(FColors.withAlpha(OraLook.text(), 22));
            chart.setAxisColor(FColors.withAlpha(OraLook.muted(), 150));
            chart.setLabelColor(OraLook.muted());
            chart.setValueLabelColor(OraLook.text());
            chart.setSelectionColor(OraLook.primary());
            chart.axisFont = OraLook.font(FFontRole.CAPTION);
            chart.valueFont = OraLook.font(FFontRole.CAPTION).deriveFont(java.awt.Font.BOLD);
            chart.repaint();
        }
    }

    // ------------------------------------------------------------------ Kurve

    /** Kurve: FCurveLineChart über eine geordnete Achse. */
    public static final class Curve extends Base {
        private final FCurveLineChart chart = new FCurveLineChart();

        Curve() {
            chart.setShowLegend(false);
            chart.addFCurveLineChartListener((source, category) -> picked(category));
            applyTheme();
        }

        @Override
        public ChartKind getKind() { return ChartKind.KURVE; }

        @Override
        public JComponent getComponent() { return chart; }

        public FCurveLineChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
            m.setCategories(Arrays.asList(d.getCategories()));
            for (int s = 0; s < d.getSeriesCount(); s++) {
                Color c = ChartColors.series(s);
                FCurveSeries cs = new FCurveSeries(d.getSeriesName(s), d.getValues(s), c, FColors.blend(c, OraLook.text(), 0.35f));
                cs.setFillArea(d.getSeriesCount() == 1);
                m.addSeries(cs);
            }
            chart.setShowDots(true);
            chart.setAxisRange(scaleMin(), scaleMax());
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedCategory(category); }

        @Override
        public int getSelected() { return chart.getSelectedCategory(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.setPanelColorTop(OraLook.surface());
            chart.setPanelColorBottom(OraLook.bg());
            chart.setGlassRimColor(FColors.withAlpha(OraLook.rim(), 150));
            chart.setGridColor(FColors.withAlpha(OraLook.rim(), 30));
            chart.setTextColor(OraLook.text());
            chart.setAxisTextColor(OraLook.muted());
            chart.setTitleColor(OraLook.text());
            chart.setFont(OraLook.font(FFontRole.CAPTION));
            chart.repaint();
        }
    }

    // ------------------------------------------------------------------ Prisma

    /** Prisma: FPrismChart, der Anteil jeder Kategorie als gebrochener Lichtstrahl. */
    public static final class Prism extends Base {
        private final FPrismChart chart = new FPrismChart();
        private boolean syncing;

        Prism() {
            FPrismChartStyler.laboratory().apply(chart);
            chart.setRayLabelMode(FRayLabelMode.LABEL_VALUE);
            chart.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    fit();
                }
            });
            chart.addFPrismChartListener(new FPrismChartListener() {
                @Override
                public void rayHovered(FPrismChart source, int index) {
                    // der Tooltip des Diagramms genügt
                }

                @Override
                public void raySelected(FPrismChart source, int index) {
                    // das Prisma meldet auch, was von außen gesetzt wurde; nur Klicks gehen weiter
                    if (!syncing) {
                        picked(index);
                    }
                }
            });
        }

        /**
         * Das Prisma passt nur seine Körper ein, nicht die Beschriftung rechts
         * der Strahlen. In einer schmalen Ansicht rückt die Szene deshalb
         * zusammen und die Zahlen bleiben dem Tooltip überlassen.
         */
        private void fit() {
            boolean narrow = chart.getWidth() > 0 && chart.getWidth() < 720;
            chart.setFitMargin(narrow ? 0.64f : 0.72f);
            chart.setRayLabelMode(narrow ? FRayLabelMode.LABEL : FRayLabelMode.LABEL_VALUE);
        }

        @Override
        public ChartKind getKind() { return ChartKind.PRISMA; }

        @Override
        public JComponent getComponent() { return chart; }

        public FPrismChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultFPrismChartModel m = new DefaultFPrismChartModel();
            double[] v = floor(d.getValues(0));
            for (int c = 0; c < d.getCategoryCount(); c++) {
                m.add(d.getCategory(c), v[c]);
            }
            syncing = true;
            try {
                chart.setModel(m);
            } finally {
                syncing = false;
            }
        }

        @Override
        public void select(int category) {
            syncing = true;
            try {
                chart.setSelectedIndex(category);
            } finally {
                syncing = false;
            }
        }

        @Override
        public int getSelected() { return chart.getSelectedIndex(); }

        @Override
        public void applyTheme() {
            chart.repaint();   // das Prisma hört selbst auf das Thema
        }
    }

    // ------------------------------------------------------------------ Kreis

    /** Kreis: FPieChart als Ring, in der Mitte die Summe. */
    public static final class Pie extends Base {
        private final FPieChart chart = new FPieChart();

        Pie() {
            chart.setAnimationSpeed(0.3f);
            chart.setShowSliceNames(true);
            chart.addFPieChartListener((source, index) -> picked(index));
            applyTheme();
        }

        @Override
        public ChartKind getKind() { return ChartKind.KREIS; }

        @Override
        public JComponent getComponent() { return chart; }

        public FPieChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultFPieChartModel m = new DefaultFPieChartModel(d.getSeriesName(0));
            double[] v = floor(d.getValues(0));
            for (int c = 0; c < d.getCategoryCount(); c++) {
                m.addSlice(new FPieChartSlice(d.getCategory(c), v[c], ChartColors.series(c)));
            }
            // klein: die Namen bleiben, die Prozente stünden übereinander
            chart.setShowSliceLabels(!compact);
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedIndex(category); }

        @Override
        public int getSelected() { return chart.getSelectedIndex(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.setBackgroundDark(OraLook.bg());
            chart.setBackground(OraLook.bg());
            chart.glassRim = FColors.withAlpha(OraLook.rim(), 70);
            chart.setCenterTextColor(OraLook.text());
            chart.centerSubColor = OraLook.muted();
            chart.centerTitleFont = OraLook.font(FFontRole.BODY).deriveFont(java.awt.Font.BOLD);
            chart.centerSubFont = OraLook.font(FFontRole.CAPTION);
            chart.sliceLabelFont = OraLook.font(FFontRole.CAPTION).deriveFont(java.awt.Font.BOLD);
            chart.sliceNameFont = OraLook.font(FFontRole.CAPTION);
            chart.sliceNameColor = OraLook.text();
            chart.repaint();
        }
    }

    // ------------------------------------------------------------------ Eisberg

    /** Eisberg: FIcebergChart; die erste Zahlenspalte liegt über, die zweite unter der Wasserlinie. */
    public static final class Iceberg extends Base {
        private final FIcebergChart chart = new FIcebergChart();

        Iceberg() {
            FIcebergChartStyler.analyst().apply(chart);
            chart.addFIcebergChartListener(new FIcebergChartListener() {
                @Override
                public void chartRendered(int triangleCount, long renderMillis) { }

                @Override
                public void icebergSelected(int index, FIceberg berg) {
                    picked(index);
                }

                @Override
                public void icebergHovered(int index, FIceberg berg) { }

                @Override
                public void waterlineCrossed(boolean underwater) { }
            });
        }

        @Override
        public ChartKind getKind() { return ChartKind.EISBERG; }

        @Override
        public JComponent getComponent() { return chart; }

        public FIcebergChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultFIcebergChartModel m = new DefaultFIcebergChartModel();
            double[] above = floor(d.getValues(0));
            double[] below = d.getSeriesCount() > 1 ? floor(d.getValues(1)) : new double[above.length];
            for (int c = 0; c < d.getCategoryCount(); c++) {
                FIceberg b = new FIceberg(d.getCategory(c), above[c], below[c]);
                b.setInfo(d.getSeriesName(0) + (d.getSeriesCount() > 1 ? " über, " + d.getSeriesName(1) + " unter Wasser" : ""));
                m.add(b);
            }
            m.layoutRing(3.4f);
            // kleine Bilder: ein gemeinsamer Bezug, damit gleiche Werte gleich groß sind; und gröber gerechnet
            m.setReferenceTotal(scale == null ? 0 : scale.getScaleTotal());
            chart.setRenderScale(compact ? 0.5f : 0.85f);
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedIndex(category); }

        @Override
        public int getSelected() { return chart.getSelectedIndex(); }

        @Override
        public void applyTheme() {
            chart.markDirty();   // der Eisberg hört selbst auf das Thema
        }
    }

    // ------------------------------------------------------------------ Streuung

    /**
     * Streuung: FScatterChart, jede Zeile ein Punkt. Die Kategorie teilt die
     * Punkte in farbige Gruppen; ab der achten Gruppe fällt der Rest in „Übrige".
     */
    public static final class Scatter extends Base {
        /** So viele Gruppen bekommen eine eigene Farbe. */
        public static final int GROUPS = 7;

        private final FScatterChart chart = new FScatterChart();
        private int[] seriesOf = new int[0];
        private int[] indexOf = new int[0];
        private int[][] itemOf = new int[0][];
        private int selected = -1;

        Scatter() {
            chart.addFScatterChartListener(new FScatterChartListener() {
                @Override
                public void pointHovered(FScatterChart source, int series, int index) { }

                @Override
                public void pointSelected(FScatterChart source, int series, int index) {
                    selected = index < 0 || series < 0 || series >= itemOf.length ? -1 : itemOf[series][index];
                    picked(selected);
                }
            });
        }

        @Override
        public ChartKind getKind() { return ChartKind.STREUUNG; }

        @Override
        public JComponent getComponent() { return chart; }

        public FScatterChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            int n = d.getCategoryCount();
            boolean grouped = d.getSpec().getCategory() >= 0;
            boolean two = d.getSeriesCount() >= 2;
            java.util.List<String> groups = new java.util.ArrayList<String>();
            seriesOf = new int[n];
            indexOf = new int[n];
            int[] size = new int[GROUPS + 1];
            for (int i = 0; i < n; i++) {
                int g = 0;
                if (grouped) {
                    g = groups.indexOf(d.getCategory(i));
                    if (g < 0 && groups.size() < GROUPS) {
                        groups.add(d.getCategory(i));
                        g = groups.size() - 1;
                    } else if (g < 0) {
                        g = GROUPS;
                    }
                }
                seriesOf[i] = g;
                indexOf[i] = size[g]++;
            }
            int used = grouped ? groups.size() + (size[GROUPS] > 0 ? 1 : 0) : 1;
            itemOf = new int[used][];
            for (int g = 0; g < used; g++) {
                itemOf[g] = new int[size[g]];
            }
            DefaultFScatterChartModel m = new DefaultFScatterChartModel();
            m.setAdjusting(true);
            m.setXTitle(two ? d.getSeriesName(0) : "Zeile");
            m.setYTitle(two ? d.getSeriesName(1) : d.getSeriesName(0));
            for (int g = 0; g < used; g++) {
                m.addSeries(!grouped ? d.getSeriesName(two ? 1 : 0) : g < groups.size() ? groups.get(g) : "Übrige",
                        ChartColors.series(g));
            }
            int[] rows = new int[1];
            for (int i = 0; i < n; i++) {
                rows = d.getRows(i);
                double x = two ? d.getValue(0, i) : (rows.length > 0 ? rows[0] + 1 : i + 1);
                double y = two ? d.getValue(1, i) : d.getValue(0, i);
                m.addPoint(seriesOf[i], x, y, rows.length > 0 ? "Zeile " + (rows[0] + 1) : null);
                itemOf[seriesOf[i]][indexOf[i]] = i;
            }
            m.setAdjusting(false);
            selected = -1;
            chart.setMarker(n > 600 ? FScatterMarker.RING : FScatterMarker.DOT);
            // eine Trendlinie je Gruppe; ab der fünften Gruppe wären es mehr Linien als Aussage
            chart.setShowTrendLine(two && n >= 3 && used <= 4);
            chart.setModel(m);
        }

        @Override
        public void select(int item) {
            selected = item >= 0 && item < seriesOf.length ? item : -1;
            if (selected < 0) {
                chart.clearSelection();
            } else {
                chart.setSelectedPoint(seriesOf[selected], indexOf[selected]);
            }
        }

        @Override
        public int getSelected() { return selected; }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.repaint();   // das Streudiagramm hört selbst auf das Thema
        }
    }

    // ------------------------------------------------------------------ Histogramm

    /** Histogramm: FHistogram über die Klassen einer Zahlenspalte, mit dem Mittelwert als Marke. */
    public static final class Histogram extends Base {
        private final FHistogram chart = new FHistogram();

        Histogram() {
            chart.addFHistogramListener(new FHistogramListener() {
                @Override
                public void binHovered(FHistogram source, int bin) { }

                @Override
                public void binSelected(FHistogram source, int bin) {
                    picked(bin);
                }
            });
        }

        @Override
        public ChartKind getKind() { return ChartKind.HISTOGRAMM; }

        @Override
        public JComponent getComponent() { return chart; }

        public FHistogram getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            DefaultFHistogramModel m = new DefaultFHistogramModel();
            ChartBins bins = d.getBins();
            if (bins != null) {
                double[] edges = new double[bins.getCount() + 1];
                for (int i = 0; i < edges.length; i++) {
                    edges[i] = bins.edge(i).doubleValue();
                }
                m.setBins(edges, d.getValues(0));
                if (!Double.isNaN(bins.getMean())) {
                    m.addMarker("Mittelwert", bins.getMean());
                }
            }
            m.setValueTitle(d.getCategoryName());
            chart.setShowCumulative(true);
            chart.setModel(m);
        }

        @Override
        public void select(int bin) { chart.setSelectedBin(bin); }

        @Override
        public int getSelected() { return chart.getSelectedBin(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.repaint();   // das Histogramm hört selbst auf das Thema
        }
    }

    /** Die nächste runde Zahl ab einem Betrag: 1, 2, 2.5, 5 oder 10 mal eine Zehnerpotenz. */
    static double niceCeil(double v) {
        if (!(v > 0)) {
            return 1;
        }
        double pow = Math.pow(10, Math.floor(Math.log10(v)));
        double f = v / pow;
        return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10) * pow;
    }

    // ------------------------------------------------------------------ Radar

    /**
     * Radar: FRadarChart, je Kategorie eine Achse, je Reihe ein Vieleck. Alle
     * Achsen teilen eine Skala von null (oder dem kleinsten Wert darunter) bis
     * zur nächsten runden Zahl über dem größten.
     */
    public static final class Radar extends Base {
        private final FRadarChart chart = new FRadarChart(new DefaultFRadarChartModel());

        Radar() {
            chart.setShowRingValues(true);
            // Kategorien haben längere Namen als die Achsen eines Musters: mehr Rand für sie, soweit die Fläche ihn hergibt
            chart.setAxisLabelSpace(64f);
            chart.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    chart.setAxisLabelSpace(Math.max(34f, Math.min(64f, Math.min(chart.getWidth(), chart.getHeight()) * 0.14f)));
                }
            });
            chart.addFRadarChartListener(new FRadarChartListener() {
                @Override
                public void dimensionSelected(FRadarChart source, int dimension) {
                    picked(dimension);
                }
            });
        }

        @Override
        public ChartKind getKind() { return ChartKind.RADAR; }

        @Override
        public JComponent getComponent() { return chart; }

        public FRadarChart getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            double lo = 0;
            double hi = 0;
            for (int s = 0; s < d.getSeriesCount(); s++) {
                for (double v : d.getValues(s)) {
                    lo = Math.min(lo, v);
                    hi = Math.max(hi, v);
                }
            }
            if (scale != null) {
                // kleine Bilder teilen eine Skala
                lo = Math.min(lo, scale.getScaleMin());
                hi = Math.max(hi, scale.getScaleMax());
            }
            float min = lo < 0 ? (float) -niceCeil(-lo) : 0f;
            float max = (float) niceCeil(hi > 0 ? hi : 1);
            DefaultFRadarChartModel m = new DefaultFRadarChartModel();
            for (int c = 0; c < d.getCategoryCount(); c++) {
                m.addDimension(FRadarDimension.of(d.getCategory(c), min, max));
            }
            for (int s = 0; s < d.getSeriesCount(); s++) {
                float[] v = new float[d.getCategoryCount()];
                for (int c = 0; c < v.length; c++) {
                    v[c] = (float) d.getValue(s, c);
                }
                m.addSeries(new FRadarSeries(d.getSeriesName(s), ChartColors.series(s), v));
            }
            // in kleinen Bildern steht die Legende einmal unter allen
            chart.setLegendVisible(!compact && d.getSeriesCount() > 1);
            chart.setShowRingValues(!compact);
            chart.setSelectedDimension(-1);
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedDimension(category); }

        @Override
        public int getSelected() { return chart.getSelectedDimension(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.repaint();   // das Radar hört selbst auf das Thema
        }
    }

    // ------------------------------------------------------------------ Blasen

    /**
     * Blasen: FGravityBubbleChart. Jede Zelle mit einem Wert über null ist
     * eine Blase, ihre Fläche der Wert. Mit mehreren Reihen trägt jede Reihe
     * eine Farbe und ihre Blasen ziehen sich an; mit einer Reihe hat jede
     * Kategorie ihre eigene Farbe.
     */
    public static final class Bubbles extends Base {
        private final FGravityBubbleChart chart = new FGravityBubbleChart();
        private int[] categoryOf = new int[0];
        private int[][] bubblesOf = new int[0][];
        private int selected = -1;

        Bubbles() {
            chart.setParticlesPerBubble(4);
            chart.addFGravityBubbleChartListener(new FGravityBubbleChartListener() {
                @Override
                public void bubbleSelected(FGravityBubbleChart source, int index) {
                    selected = index >= 0 && index < categoryOf.length ? categoryOf[index] : -1;
                    picked(selected);
                }
            });
            applyTheme();
        }

        @Override
        public ChartKind getKind() { return ChartKind.BLASEN; }

        @Override
        public JComponent getComponent() { return chart; }

        public FGravityBubbleChart getChart() { return chart; }

        /** Die Blasen einer Kategorie (Indizes im Modell des Diagramms). */
        public int[] getBubbles(int category) {
            return category >= 0 && category < bubblesOf.length ? bubblesOf[category].clone() : new int[0];
        }

        @Override
        public void show(ChartData d) {
            int ns = d.getSeriesCount();
            int nc = d.getCategoryCount();
            boolean grouped = ns > 1;
            DefaultFGravityBubbleChartModel m = new DefaultFGravityBubbleChartModel();
            java.util.List<Integer> cats = new java.util.ArrayList<Integer>();
            int[] per = new int[nc];
            // die Blasen entstehen ohne Ereignisse im Modell, damit das Diagramm sie auf einmal bekommt
            for (int s = 0; s < ns; s++) {
                for (int c = 0; c < nc; c++) {
                    double v = d.getValue(s, c);
                    if (!(v > 0)) {
                        continue;
                    }
                    Color top = ChartColors.series(grouped ? s : c);
                    Color bottom = FColors.blend(top, OraLook.bg(), 0.62f);
                    m.add(new FBubbleEntry(d.getCategory(c), v, top, bottom, grouped ? d.getSeriesName(s) : d.getCategory(c)));
                    cats.add(Integer.valueOf(c));
                    per[c]++;
                }
            }
            int n = cats.size();
            categoryOf = new int[n];
            bubblesOf = new int[nc][];
            for (int c = 0; c < nc; c++) {
                bubblesOf[c] = new int[per[c]];
                per[c] = 0;
            }
            for (int i = 0; i < n; i++) {
                int c = cats.get(i).intValue();
                categoryOf[i] = c;
                bubblesOf[c][per[c]++] = i;
            }
            // je mehr Blasen, desto kleiner, damit alle in die Fläche passen; kleine Bilder rechnen mit der größten Zahl aller Bilder
            int count = n;
            if (scale != null) {
                for (ChartData p : scale.getPanels()) {
                    int k = 0;
                    for (int s = 0; s < p.getSeriesCount(); s++) {
                        for (double v : p.getValues(s)) {
                            k += v > 0 ? 1 : 0;
                        }
                    }
                    count = Math.max(count, k);
                }
            }
            int max = count <= 8 ? 72 : count <= 16 ? 58 : count <= 32 ? 44 : count <= 60 ? 34 : 26;
            int min = count <= 8 ? 26 : count <= 16 ? 20 : count <= 32 ? 14 : count <= 60 ? 10 : 8;
            if (compact) {
                max = Math.max(10, max * 11 / 20);
                min = Math.max(5, min * 11 / 20);
            }
            m.setReferenceMaximum(scale == null ? 0 : scale.getScaleMax());
            chart.setMinRadius(6);
            chart.setMaxRadius(max);
            chart.setMinRadius(min);
            chart.setClusterAttraction(grouped);
            selected = -1;
            chart.setModel(m);
            chart.setSelectedIndices();
        }

        @Override
        public void select(int category) {
            selected = category >= 0 && category < bubblesOf.length ? category : -1;
            chart.setSelectedIndices(selected < 0 ? new int[0] : bubblesOf[selected]);
        }

        @Override
        public int getSelected() { return selected; }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.setBackgroundFill(OraLook.bg());
            chart.setGlassRim(FColors.withAlpha(OraLook.rim(), 150));
            chart.setLabelColor(OraLook.text());
            chart.setFont(OraLook.font(FFontRole.CAPTION));
        }
    }

    // ------------------------------------------------------------------ Gelände

    /**
     * Gelände: FDataTerrain über einer Kreuztabelle. Die Kategorien liegen
     * nebeneinander, die Reihen hintereinander, der Wert ist die Höhe.
     */
    public static final class Terrain extends Base {
        private final FDataTerrain chart = new FDataTerrain();

        Terrain() {
            chart.setShowEdgeLabels(true);
            chart.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    fit();
                }
            });
            chart.addFDataTerrainListener(new FDataTerrainListener() {
                @Override
                public void cellHovered(int row, int col, double value) { }

                @Override
                public void cellClicked(int row, int col, double value) {
                    picked(col);
                }

                @Override
                public void terrainRendered(int triangleCount, long renderMillis) { }

                @Override
                public void selectionCleared() {
                    picked(-1);
                }
            });
        }

        /**
         * Der Abstand der Kamera folgt dem Seitenverhältnis: etwas näher als die
         * Vorgabe der Komponente, in einer schmalen, hohen Ansicht aber so weit
         * weg, dass das Gelände seitlich nicht aus dem Bild läuft.
         */
        private void fit() {
            int w = chart.getWidth();
            int h = chart.getHeight();
            if (w > 0 && h > 0) {
                float aspect = (float) w / h;
                chart.setDistance(5.6f * Math.max(1f, 1.45f / aspect));
            }
        }

        @Override
        public ChartKind getKind() { return ChartKind.GELAENDE; }

        @Override
        public JComponent getComponent() { return chart; }

        public FDataTerrain getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            int rows = d.getSeriesCount();
            int cols = d.getCategoryCount();
            double[][] v = new double[rows][];
            String[] rowNames = new String[rows];
            for (int r = 0; r < rows; r++) {
                v[r] = d.getValues(r);
                rowNames[r] = d.getSeriesName(r);
            }
            DefaultFTerrainModel m = new DefaultFTerrainModel(v);
            m.setRowLabels(rowNames);
            m.setColumnLabels(d.getCategories());
            chart.setSelectedCell(-1, -1);
            chart.setModel(m);
            if (cols > 0 && chart.isDisplayable()) {
                chart.replayReveal();
            }
        }

        @Override
        public void select(int category) {
            // ein Klick hat schon die Zelle gewählt: Dann bleibt ihre Zeile stehen
            int row = category >= 0 && chart.getSelectedColumn() == category ? chart.getSelectedRow() : -1;
            chart.setSelectedCell(row, category);
        }

        @Override
        public int getSelected() { return chart.getSelectedColumn(); }

        @Override
        public void settle() {
            chart.finishAnimation();
        }

        @Override
        public void applyTheme() {
            chart.renderNow();   // das Gelände hört selbst auf das Thema
        }
    }

    // ------------------------------------------------------------------ Raum

    /**
     * Raum: FPhongScatter3D, jede Zeile eine Kugel. Die erste Zahlenspalte
     * geht nach rechts, die zweite nach hinten, die dritte nach oben; eine
     * vierte färbt die Kugeln, sonst färbt die Höhe.
     */
    public static final class Space extends Base {
        private final FPhongScatter3D chart = new FPhongScatter3D();
        private boolean syncing;

        Space() {
            chart.addFScatterSelectionListener(new FScatterSelectionListener() {
                @Override
                public void pointHovered(int index, FScatterPoint point) { }

                @Override
                public void pointSelected(int index, FScatterPoint point) {
                    // das Diagramm meldet auch, was von außen gesetzt wurde; nur Klicks gehen weiter
                    if (!syncing) {
                        picked(index);
                    }
                }
            });
        }

        @Override
        public ChartKind getKind() { return ChartKind.RAUM; }

        @Override
        public JComponent getComponent() { return chart; }

        public FPhongScatter3D getChart() { return chart; }

        @Override
        public void show(ChartData d) {
            int n = d.getCategoryCount();
            int ns = d.getSeriesCount();
            java.util.List<FScatterPoint> points = new java.util.ArrayList<FScatterPoint>(n);
            for (int i = 0; i < n; i++) {
                double right = d.getValue(0, i);
                double back = ns > 1 ? d.getValue(1, i) : 0;
                double up = ns > 2 ? d.getValue(2, i) : 0;
                double color = ns > 3 ? d.getValue(3, i) : up;
                int[] rows = d.getRows(i);
                // die Komponente führt x nach rechts, y in die Tiefe und z nach oben
                points.add(new FScatterPoint(right, back, up, 1, color, rows.length > 0 ? "Zeile " + (rows[0] + 1) : null));
            }
            syncing = true;
            try {
                chart.setSelectedIndex(-1);
                chart.setAxisLabels(d.getSeriesName(0), ns > 1 ? d.getSeriesName(1) : "", ns > 2 ? d.getSeriesName(2) : "");
                chart.getColorAxis().setLabel(ns > 3 ? d.getSeriesName(3) : ns > 2 ? d.getSeriesName(2) : "");
                chart.setQuality(n <= 400 ? FScatterQuality.MEDIUM : FScatterQuality.LOW);
                chart.setModel(new DefaultFScatterDataModel(points));
            } finally {
                syncing = false;
            }
        }

        @Override
        public void select(int item) {
            syncing = true;
            try {
                chart.setSelectedIndex(item);
            } finally {
                syncing = false;
            }
        }

        @Override
        public int getSelected() { return chart.getSelectedIndex(); }

        @Override
        public void settle() {
            chart.renderNow();
        }

        @Override
        public void applyTheme() {
            chart.requestRender();   // der Raum hört selbst auf das Thema
        }
    }
}
