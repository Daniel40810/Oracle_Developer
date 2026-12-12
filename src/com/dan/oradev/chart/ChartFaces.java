package com.dan.oradev.chart;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fcurvelinechart.FCurveSeries;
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
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.Color;
import java.util.Arrays;
import java.util.function.IntConsumer;

import javax.swing.JComponent;

/** Die fünf Darstellungen der Diagramm-Ansicht, jede um eine FStyle-Komponente gebaut. */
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

    /**
     * Das Ende einer Achse mit {@code steps} Teilstrichen: die kleinste Zahl
     * mit runden Schritten (1, 1,5, 2, 2,5 … mal eine Zehnerpotenz), die über
     * dem größten Wert noch etwas Luft lässt.
     */
    static double niceTop(double max, int steps) {
        if (!(max > 0)) {
            return 1;
        }
        int n = Math.max(1, steps);
        double raw = max * 1.06 / n;
        double pow = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / pow;
        double[] nice = {1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10};
        double step = 10 * pow;
        for (double c : nice) {
            if (f <= c) {
                step = c * pow;
                break;
            }
        }
        return step * n;
    }

    private abstract static class Base implements ChartFace {
        IntConsumer pick;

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
            final double top = niceTop(d.max(), chart.yGridLines);
            // die Achse endet auf einer runden Zahl über dem größten Wert: glatte Teilstriche, Platz für die Zahl über dem Balken
            DefaultFBarChartModel m = new DefaultFBarChartModel(d.getTitle(), d.getCategories()) {
                @Override
                public double getMaxValue() {
                    return top;
                }
            };
            for (int s = 0; s < d.getSeriesCount(); s++) {
                m.addDataset(new FBarChartDataset(d.getSeriesName(s), ChartColors.series(s), floor(d.getValues(s))));
            }
            int bars = d.getCategoryCount() * d.getSeriesCount();
            // viele Balken fahren als Welle ein; streng nacheinander dauerte es zu lange
            chart.setStaggerMillis(bars <= 5 ? 0 : Math.max(16, Math.min(90, 900 / bars)));
            chart.setShowValues(bars <= 48);
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedCategory(category); }

        @Override
        public int getSelected() { return chart.getSelectedCategory(); }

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
                // die Achse der Kurve beginnt bei 0; was darunter läge, liefe aus der Zeichenfläche
                FCurveSeries cs = new FCurveSeries(d.getSeriesName(s), floor(d.getValues(s)), c, FColors.blend(c, OraLook.text(), 0.35f));
                cs.setFillArea(d.getSeriesCount() == 1);
                m.addSeries(cs);
            }
            chart.setShowDots(true);
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedCategory(category); }

        @Override
        public int getSelected() { return chart.getSelectedCategory(); }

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
            chart.setModel(m);
        }

        @Override
        public void select(int category) { chart.setSelectedIndex(category); }

        @Override
        public int getSelected() { return chart.getSelectedIndex(); }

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
}
