package com.dan.oradev.text.bench;

import com.dan.fbubblechart.DefaultFGravityBubbleChartModel;
import com.dan.fbubblechart.FBubbleEntry;
import com.dan.fbubblechart.FGravityBubbleChart;
import com.dan.fbubblechart.FGravityBubbleChartListener;
import com.dan.fcombobox.FComboBox;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.chart.ChartColors;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Pille „Gruppen“ der Werkbank (Phase 28): das Ergebnis von CTX_CLS.CLUSTERING
 * als Blasen. Eine Blase je Blattgruppe, Fläche = Zahl der Dokumente,
 * Beschriftung = LABEL; Blasen einer Obergruppe haben dieselbe Farbe und ziehen
 * sich an. Der Hinweis über der Blase zeigt Beschreibung und Güte, ein Klick
 * füllt oben die Trefferliste mit den Dokumenten der Gruppe.
 */
final class BenchGroupView extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Klick auf eine Blase. */
    interface Listener {
        void groupSelected(BenchGroups.Source source, BenchGroups.Group group);
    }

    /** Wechsel des Ergebnisses in der Auswahl. */
    interface SourceListener {
        void sourceChanged(BenchGroups.Source source);
    }

    private final FComboBox sourceBox = new FComboBox();
    private final JLabel note = new JLabel(" ");
    private final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    private final FGravityBubbleChart chart = new FGravityBubbleChart();
    private transient List<BenchGroups.Source> sources = Collections.emptyList();
    private transient BenchGroups.Source source;
    private transient List<BenchGroups.Group> groups = Collections.emptyList();
    private transient List<BenchGroups.Group> leaves = Collections.emptyList();
    private transient Listener listener;
    private transient SourceListener sourceListener;
    private boolean updating;
    private boolean noteError;
    private int selected = -1;

    BenchGroupView() {
        super(new BorderLayout());
        sourceBox.setToolTipText("Clustering-Ergebnis (Dokumenttabelle / Gruppentabelle von CTX_CLS.CLUSTERING)");
        sourceBox.setPreferredSize(new Dimension(300, sourceBox.getPreferredSize().height));
        sourceBox.addActionListener(e -> {
            if (!updating && sourceListener != null && getSource() != null) {
                sourceListener.sourceChanged(getSource());
            }
        });
        bar.add(sourceBox);
        bar.add(note);
        chart.setParticlesPerBubble(4);
        chart.setClusterAttraction(true);
        chart.addFGravityBubbleChartListener(new FGravityBubbleChartListener() {
            @Override
            public void bubbleSelected(FGravityBubbleChart c, int index) {
                if (index < 0 || index >= leaves.size()) {
                    return;
                }
                selected = index;
                if (listener != null) {
                    listener.groupSelected(source, leaves.get(index));
                }
            }
        });
        chart.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = bubbleAt(e.getPoint());
                chart.setToolTipText(i < 0 ? null : BenchGroups.hint(leaves.get(i)) + " · Klick: Dokumente der Gruppe oben zeigen");
            }
        });
        add(bar, BorderLayout.NORTH);
        add(chart, BorderLayout.CENTER);
        applyTheme();
    }

    void setListener(Listener l) {
        this.listener = l;
    }

    void setSourceListener(SourceListener l) {
        this.sourceListener = l;
    }

    /** Die angebotenen Ergebnisse; das gewählte bleibt, wenn es noch dabei ist. */
    void setSources(List<BenchGroups.Source> list) {
        BenchGroups.Source was = getSource();
        sources = new ArrayList<BenchGroups.Source>(list);
        updating = true;
        try {
            sourceBox.removeAllItems();
            for (BenchGroups.Source s : sources) {
                sourceBox.addItem(s);
            }
            if (was != null && sources.contains(was)) {
                sourceBox.setSelectedItem(was);
            }
        } finally {
            updating = false;
        }
        sourceBox.setVisible(sources.size() > 1);
    }

    /** Das gewählte Ergebnis oder {@code null}. */
    BenchGroups.Source getSource() {
        Object o = sourceBox.getSelectedItem();
        return o instanceof BenchGroups.Source ? (BenchGroups.Source) o : sources.isEmpty() ? null : sources.get(0);
    }

    /** Das gezeigte Ergebnis oder {@code null}. */
    BenchGroups.Source getShownSource() {
        return source;
    }

    /** Zeigt die Blattgruppen eines Ergebnisses als Blasen. */
    void show(BenchGroups.Source s, List<BenchGroups.Group> all) {
        source = s;
        groups = new ArrayList<BenchGroups.Group>(all);
        leaves = BenchGroups.leaves(all);
        selected = -1;
        Map<String, Color> colors = new LinkedHashMap<String, Color>();
        DefaultFGravityBubbleChartModel m = new DefaultFGravityBubbleChartModel();
        long docs = 0;
        for (BenchGroups.Group g : leaves) {
            String parent = g.getParentLabel().isEmpty() ? g.caption() : g.getParentLabel();
            Color top = g.isOther() ? OraLook.muted() : colors.get(parent);
            if (top == null) {
                top = ChartColors.series(colors.size());
                colors.put(parent, top);
            }
            double v = g.getDocs() > 0 ? g.getDocs() : Math.max(1, g.getSize());
            docs += g.getDocs();
            m.add(new FBubbleEntry(g.caption(), v, top, FColors.blend(top, OraLook.bg(), 0.62f), parent));
        }
        int n = leaves.size();
        chart.setMaxRadius(n <= 8 ? 72 : n <= 16 ? 58 : n <= 32 ? 44 : 34);
        chart.setMinRadius(n <= 8 ? 26 : n <= 16 ? 20 : n <= 32 ? 14 : 10);
        chart.setModel(m);
        chart.setSelectedIndices();
        int inner = groups.size() - leaves.size();
        for (BenchGroups.Group g : leaves) {
            n -= g.isOther() ? 1 : 0;
        }
        setNote(s.label() + ": " + n + (n == 1 ? " Blattgruppe" : " Blattgruppen") + (inner > 0 ? " (dazu " + inner
                + (inner == 1 ? " Obergruppe)" : " Obergruppen)") : "") + ", " + docs + " Zuordnungen · Farbe = Obergruppe"
                + " · Klick zeigt die Dokumente oben", false);
    }

    /** Leert das Bild und zeigt einen Hinweis. */
    void empty(String text, boolean error) {
        source = null;
        groups = Collections.emptyList();
        leaves = Collections.emptyList();
        selected = -1;
        chart.setModel(new DefaultFGravityBubbleChartModel());
        setNote(text, error);
    }

    private void setNote(String text, boolean error) {
        note.setText(text);
        noteError = error;
        note.setForeground(error ? OraLook.error() : OraLook.muted());
    }

    /** Index der Blase unter dem Punkt oder -1. */
    private int bubbleAt(Point p) {
        for (int i = 0; i < leaves.size(); i++) {
            Point c = chart.getBubbleCenter(i);
            float r = chart.getBubbleRadius(i);
            if (c != null && p.distance(c) <= r) {
                return i;
            }
        }
        return -1;
    }

    /** Markiert die Blase einer Gruppe (nach CLUSTERID). */
    void select(int clusterId) {
        for (int i = 0; i < leaves.size(); i++) {
            if (leaves.get(i).getId() == clusterId) {
                selected = i;
                chart.setSelectedIndices(i);
                return;
            }
        }
        selected = -1;
        chart.setSelectedIndices();
    }

    FGravityBubbleChart getChart() { return chart; }
    List<BenchGroups.Group> getGroups() { return Collections.unmodifiableList(groups); }
    List<BenchGroups.Group> getLeaves() { return Collections.unmodifiableList(leaves); }
    List<BenchGroups.Source> getSources() { return Collections.unmodifiableList(sources); }
    String getNote() { return note.getText(); }
    boolean isNoteError() { return noteError; }
    int getSelected() { return selected; }

    void applyTheme() {
        setBackground(OraLook.bg());
        bar.setBackground(OraLook.surface());
        note.setFont(OraLook.font(FFontRole.CAPTION));
        note.setForeground(noteError ? OraLook.error() : OraLook.muted());
        note.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        chart.setBackgroundFill(OraLook.bg());
        chart.setGlassRim(FColors.withAlpha(OraLook.rim(), 150));
        chart.setLabelColor(OraLook.text());
        chart.setFont(OraLook.font(FFontRole.CAPTION));
    }
}
