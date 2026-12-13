package com.dan.oradev.text.bench;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Pille „Facetten“ der Werkbank: je SDATA-Abschnitt ein Balkendiagramm mit den
 * Treffern je Wert oder Klasse. Ein Klick auf einen Balken meldet ihn dem
 * Hörer (die Werkbank grenzt ein und sucht neu); die Eingrenzung, die schon in
 * der Abfrage steht, ist hervorgehoben.
 */
public final class BenchFacetView extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Breite, ab der ein weiteres Diagramm daneben passt. */
    private static final int MIN_WIDTH = 300;
    /** Höhe, unter der die Diagramme lieber nebeneinander stehen. */
    private static final int MIN_HEIGHT = 150;
    private static final int LABEL_MAX = 14;

    /** Ein Diagramm mit seinem Abschnitt. */
    private final class Card extends JPanel {
        private static final long serialVersionUID = 1L;
        final BenchFacets.Facet facet;
        final FBarChart chart = new FBarChart();
        final JLabel caption = new JLabel(" ", SwingConstants.LEFT);
        final JLabel problem = new JLabel(" ", SwingConstants.CENTER);
        final int active;

        Card(BenchFacets.Facet facet, String query) {
            super(new BorderLayout());
            this.facet = facet;
            List<BenchFacets.Bar> bars = facet.getBars();
            String[] names = new String[bars.size()];
            double[] values = new double[bars.size()];
            int on = -1;
            for (int i = 0; i < bars.size(); i++) {
                BenchFacets.Bar b = bars.get(i);
                names[i] = shortLabel(b.getLabel());
                values[i] = b.getCount();
                if (on < 0 && b.getCondition() != null && QueryOps.isNarrowedBy(query, b.getCondition())) {
                    on = i;
                }
            }
            active = on;
            DefaultFBarChartModel m = new DefaultFBarChartModel(facet.getSection(), names);
            m.addDataset(new FBarChartDataset("Treffer", OraLook.primary(), values));
            chart.setNiceAxis(true);
            chart.setIntegerAxis(true);
            chart.setShowValues(true);
            chart.setGroupSpacing(bars.size() <= 2 ? 0.62f : bars.size() <= 4 ? 0.5f : 0.3f);
            chart.setModel(m);
            chart.setSelectedCategory(on);
            chart.addFBarChartListener((source, dataset, category) -> {
                if (category >= 0 && category < bars.size() && listener != null) {
                    listener.accept(bars.get(category));
                }
            });
            caption.setText(captionText(facet, on < 0 ? null : bars.get(on)));
            caption.setToolTipText(tooltip(facet));
            caption.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            add(caption, BorderLayout.NORTH);
            if (facet.getProblem() != null) {
                // RESULT_SET konnte den Abschnitt nicht zählen: der Grund statt der Balken
                problem.setText("<html><div style='text-align:center'>" + esc(facet.getProblem()) + "</div></html>");
                problem.setToolTipText(facet.getProblem());
                add(problem, BorderLayout.CENTER);
            } else {
                add(chart, BorderLayout.CENTER);
            }
            theme();
        }

        void theme() {
            setBackground(OraLook.bg());
            caption.setFont(OraLook.font(FFontRole.CAPTION));
            caption.setForeground(active >= 0 ? OraLook.primary() : OraLook.muted());
            problem.setFont(OraLook.font(FFontRole.CAPTION));
            problem.setForeground(OraLook.error());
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
            if (!chart.getModel().getDatasets().isEmpty()) {
                chart.getModel().getDatasets().get(0).setColor(OraLook.primary());
            }
            chart.repaint();
        }
    }

    /**
     * Ordnet die Diagramme in Spalten und Zeilen, die den Platz ganz füllen.
     * Bewusst ohne Scrollbereich: Ein Diagramm ist immer ganz zu sehen.
     */
    private static final class Cells extends JPanel {
        private static final long serialVersionUID = 1L;

        Cells() {
            super(null);
        }

        /** Spalten: so viele, wie in die Breite passen; mehr, wenn die Zeilen sonst niedriger als {@code MIN_HEIGHT} würden. */
        static int columns(int n, int width, int height) {
            if (n <= 1) {
                return 1;
            }
            int byWidth = Math.max(1, width / MIN_WIDTH);
            int rowsFit = Math.max(1, height / MIN_HEIGHT);
            int wanted = (n + rowsFit - 1) / rowsFit;
            return Math.min(n, Math.max(wanted, Math.min(byWidth, n)));
        }

        @Override
        public void doLayout() {
            int n = getComponentCount();
            if (n == 0) {
                return;
            }
            Insets in = getInsets();
            int w = getWidth() - in.left - in.right;
            int h = getHeight() - in.top - in.bottom;
            int cols = columns(n, w, h);
            int rows = (n + cols - 1) / cols;
            int cw = w / cols;
            int ch = h / rows;
            for (int i = 0; i < n; i++) {
                Component c = getComponent(i);
                c.setBounds(in.left + (i % cols) * cw, in.top + (i / cols) * ch, cw, ch);
            }
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(MIN_WIDTH, MIN_HEIGHT);
        }
    }

    private final JLabel info = new JLabel(" ");
    private final Cells cells = new Cells();
    private final List<Card> cards = new ArrayList<Card>();
    private transient Consumer<BenchFacets.Bar> listener;
    private transient List<BenchFacets.Facet> facets = new ArrayList<BenchFacets.Facet>();
    private boolean error;

    public BenchFacetView() {
        super(new BorderLayout());
        info.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        add(info, BorderLayout.NORTH);
        add(cells, BorderLayout.CENTER);
        empty("Erst suchen: dann zeigen die Balken die Treffer je Wert der SDATA-Abschnitte.", false);
        applyTheme();
    }

    /** Wer erfährt, auf welchen Balken geklickt wurde. */
    public void setListener(Consumer<BenchFacets.Bar> listener) {
        this.listener = listener;
    }

    /** Zeigt nur einen Satz, keine Diagramme (vor der ersten Suche, beim Laden, bei Fehlern). */
    public void empty(String text, boolean isError) {
        cards.clear();
        cells.removeAll();
        facets = new ArrayList<BenchFacets.Facet>();
        info.setText(text);
        info.setToolTipText(text.length() > 80 ? text : null);
        error = isError;
        theme();
        revalidate();
        repaint();
    }

    /** Zeigt die Facetten einer Abfrage. */
    public void show(List<BenchFacets.Facet> list, String query, long total) {
        cards.clear();
        cells.removeAll();
        facets = new ArrayList<BenchFacets.Facet>(list);
        int narrowed = 0;
        int failedCount = 0;
        for (BenchFacets.Facet f : list) {
            Card c = new Card(f, query == null ? "" : query);
            narrowed += c.active >= 0 ? 1 : 0;
            failedCount += f.getProblem() != null ? 1 : 0;
            cards.add(c);
            cells.add(c);
        }
        error = false;
        StringBuilder sb = new StringBuilder();
        sb.append(list.size()).append(list.size() == 1 ? " SDATA-Abschnitt" : " SDATA-Abschnitte");
        if (total >= 0) {
            sb.append(" · ").append(String.format(Locale.GERMANY, "%,d", total)).append(total == 1 ? " Treffer" : " Treffer");
        }
        sb.append(narrowed > 0 ? " · eingegrenzt (Klick auf den hellen Balken hebt auf)" : " · Klick auf einen Balken grenzt ein");
        if (failedCount > 0) {
            sb.append(" · ").append(failedCount).append(failedCount == 1 ? " Abschnitt nicht zählbar" : " Abschnitte nicht zählbar");
        }
        info.setText(sb.toString());
        info.setToolTipText("Treffer je Wert aus CTX_QUERY.RESULT_SET; Zahlen und Daten in Klassen. Ein Klick hängt die "
                + "Bedingung mit AND an die Abfrage und sucht neu.");
        theme();
        revalidate();
        repaint();
    }

    public void applyTheme() {
        theme();
        for (Card c : cards) {
            c.theme();
        }
    }

    private void theme() {
        setBackground(OraLook.bg());
        cells.setBackground(OraLook.bg());
        info.setFont(OraLook.font(FFontRole.CAPTION));
        info.setForeground(error ? OraLook.error() : OraLook.muted());
    }

    static String shortLabel(String label) {
        String l = label == null ? "" : label;
        return l.length() <= LABEL_MAX ? l : l.substring(0, LABEL_MAX - 1) + "…";
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String captionText(BenchFacets.Facet f, BenchFacets.Bar active) {
        StringBuilder sb = new StringBuilder(f.getSection());
        if (f.getProblem() != null) {
            return sb.append(" · nicht zählbar").toString();
        }
        int values = 0;
        for (BenchFacets.Bar b : f.getBars()) {
            values += b.getCondition() != null ? 1 : 0;
        }
        sb.append(" · ").append(f.isClasses() ? values + (values == 1 ? " Klasse" : " Klassen")
                : values + (values == 1 ? " Wert" : " Werte"));
        if (active != null) {
            sb.append(" · nur ").append(active.getLabel());
        }
        return sb.toString();
    }

    private static String tooltip(BenchFacets.Facet f) {
        return "SDATA-Abschnitt " + f.getSection() + " (" + (f.getType().isEmpty() ? "VARCHAR2" : f.getType()) + ")";
    }

    // ---- für Tests

    public List<BenchFacets.Facet> getFacets() { return facets; }

    public String getInfo() { return info.getText(); }

    public boolean isError() { return error; }

    /** Das Diagramm eines Abschnitts oder {@code null}. */
    public FBarChart getChart(String section) {
        for (Card c : cards) {
            if (c.facet.getSection().equalsIgnoreCase(section)) {
                return c.chart;
            }
        }
        return null;
    }

    /** Überschrift eines Abschnitts oder {@code null}. */
    public String getCaption(String section) {
        for (Card c : cards) {
            if (c.facet.getSection().equalsIgnoreCase(section)) {
                return c.caption.getText();
            }
        }
        return null;
    }

    /** Beendet die Animation der Balken (Bilder in Tests). */
    public void finishAnimation() {
        for (Card c : cards) {
            c.chart.finishAnimation();
        }
    }

    /** Wie ein Klick auf einen Balken. */
    public void click(String section, int bar) {
        for (Card c : cards) {
            if (c.facet.getSection().equalsIgnoreCase(section) && bar >= 0 && bar < c.facet.getBars().size()
                    && listener != null) {
                listener.accept(c.facet.getBars().get(bar));
            }
        }
    }
}
