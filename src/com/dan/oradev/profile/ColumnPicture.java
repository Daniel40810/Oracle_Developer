package com.dan.oradev.profile;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fcurvelinechart.FCurveSeries;
import com.dan.fhistogram.DefaultFHistogramModel;
import com.dan.fhistogram.FHistogram;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Das Bild der gewählten Spalte im Profil: oben eine Zeile mit den
 * Kennzahlen, darunter die Werte – eine Zahl mit vielen Werten als
 * Histogramm, ein Datum je Tag, Monat oder Jahr (bei vielen Abschnitten als
 * Verlauf), alles andere als Balken der häufigsten Werte. Vor dem Zählen zeigt es, was das Histogramm der Statistik
 * hergibt.
 */
public final class ColumnPicture extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Was das Bild gerade zeigt. */
    public enum Mode { HINWEIS, BALKEN, HISTOGRAMM, VERLAUF }

    /** Bis zu so vielen Abschnitten zeigt ein Datum Balken, darüber einen Verlauf. */
    public static final int TIME_BARS = 16;

    private static final String[] MONTHS = {"Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez"};

    private static final DecimalFormat GROUPED = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    private static final DecimalFormat ONE = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.GERMANY));

    private final Headline headline = new Headline();
    private final JPanel stage = new JPanel(new BorderLayout());
    private final FBarChart bars = new FBarChart();
    private final FHistogram histogram = new FHistogram();
    private final FCurveLineChart curve = new FCurveLineChart();
    private final Note note = new Note();
    private Mode mode = Mode.HINWEIS;
    private String signature;

    public ColumnPicture() {
        super(new BorderLayout());
        bars.setNiceAxis(true);
        bars.setIntegerAxis(true);
        histogram.setShowCumulative(true);
        curve.setShowLegend(false);
        stage.setOpaque(false);
        add(headline, BorderLayout.NORTH);
        add(stage, BorderLayout.CENTER);
        place(note);
        applyTheme();
    }

    public Mode getMode() { return mode; }
    public FBarChart getBars() { return bars; }
    public FHistogram getHistogram() { return histogram; }
    public FCurveLineChart getCurve() { return curve; }

    /** Der Hinweis, der statt eines Diagramms steht, oder {@code null}. */
    public String getNote() { return mode == Mode.HINWEIS ? note.text : null; }

    /** Name und Typ der gezeigten Spalte. */
    public String getHeadline() { return headline.left; }

    /** Die Kennzahlen rechts in der Kopfzeile. */
    public String getFacts() { return headline.right; }

    /** Woher die Werte stammen („gezählt“, „geschätzt aus dem Histogramm der Statistik“). */
    public String getSource() { return headline.source; }

    private void place(JComponent c) {
        if (stage.getComponentCount() == 1 && stage.getComponent(0) == c) {
            return;
        }
        stage.removeAll();
        stage.add(c, BorderLayout.CENTER);
        stage.revalidate();
        stage.repaint();
    }

    static String grouped(long v) {
        synchronized (GROUPED) {
            return GROUPED.format(v);
        }
    }

    static String one(double v) {
        synchronized (ONE) {
            return ONE.format(v);
        }
    }

    /** Zeigt statt eines Diagramms nur einen Satz (etwa einen Fehler beim Lesen der Statistik). */
    public void showNote(String text) {
        headline.set("", "", "");
        signature = null;
        hint(text);
    }

    /** Zeigt eine Spalte des Profils; {@code null} leert das Bild. */
    public void show(TableProfile p, ColumnProfile c, boolean view) {
        if (c == null) {
            headline.set("", "", "");
            mode = Mode.HINWEIS;
            note.set("Eine Spalte in der Liste wählen.");
            place(note);
            signature = null;
            return;
        }
        StringBuilder facts = new StringBuilder();
        Long d = c.getDistinct();
        if (d != null) {
            facts.append(grouped(d)).append(d == 1 ? " Wert" : " verschiedene");
        }
        Double nulls = p.nullPercent(c);
        if (nulls != null) {
            facts.append(facts.length() == 0 ? "" : " · ").append("NULL ").append(one(nulls)).append(" %");
        }
        if (c.getLow() != null && c.getHigh() != null) {
            facts.append(facts.length() == 0 ? "" : " · ").append(clip(c.getLow())).append(" … ").append(clip(c.getHigh()));
        }
        String source = c.isCounted() ? "gezählt " + p.countedTime() : !c.getStatTop().isEmpty()
                ? "geschätzt aus dem Histogramm der Statistik" : c.getStatDistinct() != null ? "laut Statistik" : "";
        headline.set(c.getName() + "  ·  " + c.getDataType(), facts.toString(), source);

        String sig = System.identityHashCode(p) + "|" + c.getName() + '|' + c.isCounted() + '|' + c.isDetailed() + '|' + c.isDetailLoading() + '|'
                + c.getDetailProblem() + '|' + p.getCountedAt();
        if (sig.equals(signature)) {
            return;
        }
        signature = sig;

        if (c.getKind() == ColumnProfile.Kind.ANDERES || c.getKind() == ColumnProfile.Kind.LANG) {
            hint("Für " + c.getDataType() + " gibt es keine Werteverteilung" + (c.getKind() == ColumnProfile.Kind.LANG
                    ? "; LONG lässt sich nicht zählen." : ", nur den Anteil NULL."));
            return;
        }
        if (c.isCounted()) {
            if (c.isDetailLoading()) {
                hint("Die Datenbank zählt die Werte von " + c.getName() + " …");
            } else if (c.getDetailProblem() != null) {
                hint(c.getDetailProblem());
            } else if (c.getCountNonNull() != null && c.getCountNonNull() == 0) {
                hint("Die Spalte hat in keiner Zeile einen Wert.");
            } else if (c.getEdges() != null) {
                showHistogram(c);
            } else if (c.isDetailed() && !c.getTop().isEmpty() && c.getTimeUnit() != null && c.getTop().size() > TIME_BARS) {
                showCurve(c);
            } else if (c.isDetailed() && !c.getTop().isEmpty()) {
                showBars(c, c.getTop(), c.getTimeUnit() != null ? timeTitle(c.getTimeUnit()) : "Die häufigsten Werte",
                        "Zeilen", c.getTimeUnit());
            } else {
                hint("Die häufigsten Werte folgen …");
            }
            return;
        }
        if (!c.getStatTop().isEmpty()) {
            showBars(c, c.getStatTop(), "Die häufigsten Werte laut Histogramm der Statistik", "geschätzt", null);
            return;
        }
        hint(view ? "Views haben keine Statistik. „Genau zählen“ zählt die häufigsten Werte und die Verteilung."
                : "Die Statistik hat für diese Spalte kein Histogramm. „Genau zählen“ zählt die häufigsten Werte und die Verteilung.");
    }

    private static String timeTitle(String unit) {
        return "DD".equals(unit) ? "Zeilen je Tag" : "MM".equals(unit) ? "Zeilen je Monat" : "Zeilen je Jahr";
    }

    /** Beschriftung eines Zeitabschnitts: „05.01.24“, „Jan 2024“, „2024“. */
    public static String timeLabel(String key, String unit) {
        try {
            if ("DD".equals(unit) && key.length() >= 10) {
                return key.substring(8, 10) + "." + key.substring(5, 7) + "." + key.substring(2, 4);
            }
            if ("MM".equals(unit) && key.length() >= 7) {
                return MONTHS[Integer.parseInt(key.substring(5, 7)) - 1] + " " + key.substring(0, 4);
            }
        } catch (RuntimeException ex) {
            // unbekannte Form: so, wie die Datenbank sie liefert
        }
        return key;
    }

    /**
     * Ergänzt die Abschnitte ohne Zeilen zwischen dem ersten und dem letzten
     * mit 0, damit der Verlauf die Lücken zeigt (höchstens 400 Abschnitte;
     * sonst und bei unbekannter Form bleibt die Liste, wie sie ist).
     */
    public static List<String[]> fillTime(List<String[]> rows, String unit) {
        if (rows.size() < 2 || unit == null) {
            return rows;
        }
        try {
            TreeMap<String, String> m = new TreeMap<String, String>();
            for (String[] r : rows) {
                m.put(r[0].trim(), r[1]);
            }
            List<String[]> out = new ArrayList<String[]>();
            String first = m.firstKey();
            String last = m.lastKey();
            if ("DD".equals(unit)) {
                LocalDate a = LocalDate.parse(first);
                LocalDate b = LocalDate.parse(last);
                if (ChronoUnit.DAYS.between(a, b) > 400) {
                    return rows;
                }
                for (LocalDate d = a; !d.isAfter(b); d = d.plusDays(1)) {
                    out.add(new String[] {d.toString(), m.containsKey(d.toString()) ? m.get(d.toString()) : "0"});
                }
            } else if ("MM".equals(unit)) {
                YearMonth a = YearMonth.parse(first);
                YearMonth b = YearMonth.parse(last);
                if (ChronoUnit.MONTHS.between(a, b) > 400) {
                    return rows;
                }
                for (YearMonth d = a; !d.isAfter(b); d = d.plusMonths(1)) {
                    out.add(new String[] {d.toString(), m.containsKey(d.toString()) ? m.get(d.toString()) : "0"});
                }
            } else {
                int a = Integer.parseInt(first);
                int b = Integer.parseInt(last);
                if (b - a > 400 || first.length() != 4 || last.length() != 4) {
                    return rows;
                }
                for (int y = a; y <= b; y++) {
                    String k = String.format(Locale.ROOT, "%04d", y);
                    out.add(new String[] {k, m.containsKey(k) ? m.get(k) : "0"});
                }
            }
            return out;
        } catch (RuntimeException ex) {
            return rows;
        }
    }

    private static String clip(String s) {
        String t = s.length() > 28 ? s.substring(0, 27) + "…" : s;
        return t.endsWith(" 00:00:00") ? t.substring(0, t.length() - 9) : t;
    }

    private void hint(String text) {
        mode = Mode.HINWEIS;
        note.set(text);
        place(note);
    }

    private void showBars(ColumnProfile c, List<String[]> values, String title, String series, String unit) {
        String[] cats = new String[values.size()];
        double[] v = new double[values.size()];
        for (int i = 0; i < cats.length; i++) {
            cats[i] = unit != null ? timeLabel(values.get(i)[0], unit) : clip(values.get(i)[0]);
            try {
                v[i] = Double.parseDouble(values.get(i)[1]);
            } catch (NumberFormatException ex) {
                v[i] = 0;
            }
        }
        DefaultFBarChartModel m = new DefaultFBarChartModel(title, cats);
        Color color = "geschätzt".equals(series) ? FColors.blend(OraLook.primary(), OraLook.muted(), 0.35f) : OraLook.primary();
        m.addDataset(new FBarChartDataset(series, color, v));
        bars.setGroupSpacing(cats.length <= 2 ? 0.62f : cats.length <= 4 ? 0.5f : cats.length <= 24 ? 0.35f : 0.2f);
        bars.setShowValues(cats.length <= 24);
        bars.setStaggerMillis(cats.length <= 5 ? 0 : Math.max(16, Math.min(60, 700 / cats.length)));
        bars.setModel(m);
        mode = Mode.BALKEN;
        place(bars);
    }

    private void showHistogram(ColumnProfile c) {
        DefaultFHistogramModel m = new DefaultFHistogramModel();
        m.setBins(c.getEdges(), c.getBinCounts());
        m.setValueTitle(c.getName());
        histogram.setModel(m);
        mode = Mode.HISTOGRAMM;
        place(histogram);
    }

    /** Ein Datum mit vielen Abschnitten: Zeilen je Tag, Monat oder Jahr als Verlauf. */
    private void showCurve(ColumnProfile c) {
        List<String[]> values = c.getTop();
        List<String> cats = new ArrayList<String>();
        double[] v = new double[values.size()];
        for (int i = 0; i < v.length; i++) {
            cats.add(timeLabel(values.get(i)[0], c.getTimeUnit()));
            try {
                v[i] = Double.parseDouble(values.get(i)[1]);
            } catch (NumberFormatException ex) {
                v[i] = 0;
            }
        }
        DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
        m.setCategories(cats);
        Color col = OraLook.primary();
        FCurveSeries s = new FCurveSeries("Zeilen", v, col, FColors.blend(col, OraLook.text(), 0.35f));
        s.setFillArea(true);
        m.addSeries(s);
        curve.setTitle(timeTitle(c.getTimeUnit()));
        curve.setShowDots(v.length <= 60);
        curve.setModel(m);
        mode = Mode.VERLAUF;
        place(curve);
    }

    /** Beendet das Einfahren (für Bilder und Tests). */
    public void settle() {
        bars.finishAnimation();
        histogram.finishAnimation();
        curve.finishAnimation();
    }

    public void applyTheme() {
        setBackground(OraLook.bg());
        bars.setBackgroundDark(OraLook.bg());
        bars.setBackground(OraLook.bg());
        bars.setGlassRim(FColors.withAlpha(OraLook.rim(), 70));
        bars.setGridColor(FColors.withAlpha(OraLook.text(), 22));
        bars.setAxisColor(FColors.withAlpha(OraLook.muted(), 150));
        bars.setLabelColor(OraLook.muted());
        bars.setValueLabelColor(OraLook.text());
        bars.setSelectionColor(OraLook.primary());
        bars.axisFont = OraLook.font(FFontRole.CAPTION);
        bars.valueFont = OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD);
        curve.setPanelColorTop(OraLook.surface());
        curve.setPanelColorBottom(OraLook.bg());
        curve.setGlassRimColor(FColors.withAlpha(OraLook.rim(), 150));
        curve.setGridColor(FColors.withAlpha(OraLook.rim(), 30));
        curve.setTextColor(OraLook.text());
        curve.setAxisTextColor(OraLook.muted());
        curve.setTitleColor(OraLook.text());
        curve.setFont(OraLook.font(FFontRole.CAPTION));
        signature = null;
        repaint();
    }

    /** Die Kopfzeile: links Spalte und Typ, rechts die Kennzahlen, darunter klein die Herkunft. */
    private static final class Headline extends JComponent {
        private static final long serialVersionUID = 1L;
        String left = "";
        String right = "";
        String source = "";

        void set(String l, String r, String s) {
            left = l;
            right = r;
            source = s;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(300, 30);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                g2.setColor(FColors.blend(OraLook.surface(), OraLook.bg(), 0.4f));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(OraLook.hairline());
                g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                int y = (getHeight() + g2.getFontMetrics(OraLook.font(FFontRole.BODY)).getAscent()) / 2 - 2;
                g2.setColor(OraLook.primary());
                g2.fill(new Ellipse2D.Double(10, getHeight() / 2.0 - 3, 6, 6));
                g2.setFont(OraLook.font(FFontRole.BODY).deriveFont(Font.BOLD));
                g2.setColor(OraLook.text());
                g2.drawString(left, 24, y);
                int lw = g2.getFontMetrics().stringWidth(left);
                g2.setFont(OraLook.font(FFontRole.CAPTION));
                FontMetrics fm = g2.getFontMetrics();
                String r = right + (source == null || source.isEmpty() ? "" : "   (" + source + ")");
                int x = Math.max(24 + lw + 24, getWidth() - fm.stringWidth(r) - 12);
                g2.setColor(OraLook.muted());
                g2.drawString(r, x, y);
            } finally {
                g2.dispose();
            }
        }
    }

    /** Ein ruhiger Hinweis an der Stelle des Diagramms. */
    private static final class Note extends JComponent {
        private static final long serialVersionUID = 1L;
        String text = "";

        void set(String t) {
            text = t == null ? "" : t;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                g2.setColor(OraLook.bg());
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setFont(OraLook.font(FFontRole.BODY));
                FontMetrics fm = g2.getFontMetrics();
                int bw = Math.min(getWidth() - 24, fm.stringWidth(text) + 48);
                int bh = 40;
                int bx = (getWidth() - bw) / 2;
                int by = (getHeight() - bh) / 2;
                g2.setColor(FColors.blend(OraLook.surface(), OraLook.bg(), 0.5f));
                g2.fill(new RoundRectangle2D.Double(bx, by, bw, bh, 14, 14));
                g2.setColor(FColors.withAlpha(OraLook.rim(), 70));
                g2.draw(new RoundRectangle2D.Double(bx, by, bw, bh, 14, 14));
                g2.setColor(OraLook.muted());
                g2.drawString(text, bx + 24, by + (bh + fm.getAscent() - fm.getDescent()) / 2);
            } finally {
                g2.dispose();
            }
        }
    }
}
