package com.dan.oradev.dba;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fbeaconcoast.DefaultFBeaconCoastModel;
import com.dan.fbeaconcoast.FBeacon;
import com.dan.fbeaconcoast.FBeaconCoast;
import com.dan.fbeaconcoast.FBeaconCoastListener;
import com.dan.fbeaconcoast.FBeaconRhythm;
import com.dan.fbeaconcoast.FBeaconStatus;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fcurvelinechart.FCurveSeries;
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
import com.dan.ficebergchart.FIcebergChartStyler;
import com.dan.fnetwork.DefaultFNetworkGraphModel;
import com.dan.fnetwork.FNetworkEdge;
import com.dan.fnetwork.FNetworkGraph;
import com.dan.fnetwork.FNetworkGraphListener;
import com.dan.fnetwork.FNetworkNode;
import com.dan.fnixiecounter.FNixieCounter;
import com.dan.fnixiecounter.FNixieTubeSize;
import com.dan.fparticlegauge.DefaultFParticleGaugeModel;
import com.dan.fparticlegauge.FDecimalGaugeFormatter;
import com.dan.fparticlegauge.FGaugeShape;
import com.dan.fparticlegauge.FGaugeZone;
import com.dan.fparticlegauge.FParticleGauge;
import com.dan.fparticlegauge.FParticleGaugeStyler;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftuberack.DefaultFTubeModel;
import com.dan.ftuberack.DefaultFTubeRackModel;
import com.dan.ftuberack.FTubeModel;
import com.dan.ftuberack.FTubeRack;
import com.dan.ftuberack.FTubeRackListener;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.chart.ChartColors;
import com.dan.oradev.meta.PillBar;
import com.dan.rayphong.Vec3;
import com.dan.steuerhaus.thema.Thema;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Die Bilder der Cockpit-Abschnitte. Jedes nimmt die Zeilen seines Abschnitts
 * (dieselben, die das Grid zeigt) und, wo es einen Verlauf zeigt, die
 * Messwerte seit dem Öffnen. Ein Klick ins Bild wählt die zugehörigen Zeilen
 * im Grid; eine Zeile im Grid hebt ihr Gegenstück im Bild hervor.
 *
 * <ul>
 *   <li>Sitzungen: Nixie-Röhren (Anzahl), Partikel-Instrument (aktive), Kurve (Verlauf)</li>
 *   <li>Sperren: Wartegraph – wer wartet auf wen</li>
 *   <li>Speicher: Reagenzgläser (Füllstand jetzt) oder Echolot (Verlauf)</li>
 *   <li>Größte Objekte: Eisberge – die Tabelle über, Indizes und LOBs unter Wasser</li>
 *   <li>Ungültige Objekte: Balken je Objektart</li>
 *   <li>Teure Anweisungen: Balken der Laufzeit, daneben die CPU-Zeit</li>
 *   <li>Benutzer: Leuchtfeuer an einer Bucht – erloschen, wo ein Passwort nicht mehr gilt</li>
 * </ul>
 */
public final class CockpitPictures {

    /** So viele Gläser stehen höchstens im Ständer, so viele Spuren im Echolot. */
    public static final int MAX_TUBES = 12;
    public static final int MAX_TRACKS = 6;
    /** So viele teure Anweisungen zeigen die Balken. */
    public static final int MAX_SQL = 10;
    /** So viele Lotungen zeigt das Echolot je Spur; ein längerer Verlauf wird gleichmäßig ausgedünnt. */
    public static final int MAX_SOUNDINGS = 48;

    private CockpitPictures() { }

    public static CockpitPicture create(CockpitSection.Kind kind) {
        switch (kind) {
            case SESSIONS:
                return new Sessions();
            case LOCKS:
                return new Locks();
            case STORAGE:
                return new Storage();
            case SEGMENTS:
                return new Segments();
            case INVALID:
                return new Invalid();
            case TEXT:
                return new Text();
            case USERS:
                return new Users();
            default:
                return new TopSql();
        }
    }

    // ------------------------------------------------------------------ Hilfen

    static double num(String v) {
        try {
            return v == null ? Double.NaN : Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static final DecimalFormat ONE = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.GERMANY));

    /** Eine Zahl, wie sie in den Beschriftungen steht: „1.234,5“. */
    static String fmt(double v) {
        synchronized (ONE) {
            return ONE.format(v);
        }
    }

    static int[] toArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    /** Ampelfarbe einer Belegung in Prozent. */
    static Color fill(double pct) {
        return pct >= 90 ? OraLook.error() : pct >= 75 ? OraLook.warn() : OraLook.ok();
    }

    /** Ein ruhiger Hinweis an der Stelle des Bildes, wenn es nichts zu zeigen gibt. */
    static final class Note extends JComponent {
        private static final long serialVersionUID = 1L;
        private String text = "";
        private Color accent = OraLook.ok();

        void set(String text, Color accent) {
            this.text = text == null ? "" : text;
            this.accent = accent;
            repaint();
        }

        String getText() { return text; }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                int w = getWidth();
                int h = getHeight();
                g2.setColor(OraLook.bg());
                g2.fillRect(0, 0, w, h);
                g2.setFont(OraLook.font(FFontRole.BODY));
                FontMetrics fm = g2.getFontMetrics();
                int bw = Math.min(w - 24, fm.stringWidth(text) + 64);
                int bh = 44;
                int bx = (w - bw) / 2;
                int by = (h - bh) / 2;
                RoundRectangle2D box = new RoundRectangle2D.Double(bx, by, bw, bh, 14, 14);
                g2.setColor(FColors.blend(OraLook.surface(), OraLook.bg(), 0.5f));
                g2.fill(box);
                g2.setColor(FColors.withAlpha(OraLook.rim(), 70));
                g2.draw(box);
                // ein leuchtender Punkt in der Farbe des Befunds
                for (int k = 3; k >= 1; k--) {
                    g2.setColor(FColors.withAlpha(accent, 40 * (4 - k)));
                    double r = 3 + k * 2.5;
                    g2.fill(new Ellipse2D.Double(bx + 24 - r, by + bh / 2.0 - r, r * 2, r * 2));
                }
                g2.setColor(accent);
                g2.fill(new Ellipse2D.Double(bx + 20, by + bh / 2.0 - 4, 8, 8));
                g2.setColor(OraLook.text());
                g2.drawString(text, bx + 42, by + (bh + fm.getAscent() - fm.getDescent()) / 2);
            } finally {
                g2.dispose();
            }
        }
    }

    /** Eine schmale Legende unter einem Bild: farbige Punkte mit Namen, rechts ein Satz dazu. */
    public static final class Legend extends JComponent {
        private static final long serialVersionUID = 1L;
        private final transient List<Color> colors = new ArrayList<Color>();
        private final transient List<String> labels = new ArrayList<String>();
        private String info = "";

        void set(String info, Object... colorsAndLabels) {
            colors.clear();
            labels.clear();
            for (int i = 0; i + 1 < colorsAndLabels.length; i += 2) {
                colors.add((Color) colorsAndLabels[i]);
                labels.add(String.valueOf(colorsAndLabels[i + 1]));
            }
            this.info = info == null ? "" : info;
            repaint();
        }

        /** Der Satz rechts in der Legende. */
        public String getInfo() { return info; }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 24);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                g2.setColor(OraLook.bg());
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setFont(OraLook.font(FFontRole.CAPTION));
                FontMetrics fm = g2.getFontMetrics();
                int y = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                int x = 12;
                for (int i = 0; i < labels.size(); i++) {
                    g2.setColor(FColors.withAlpha(colors.get(i), 70));
                    g2.fill(new Ellipse2D.Double(x - 2, getHeight() / 2.0 - 6, 12, 12));
                    g2.setColor(colors.get(i));
                    g2.fill(new Ellipse2D.Double(x + 1, getHeight() / 2.0 - 3, 6, 6));
                    g2.setColor(OraLook.muted());
                    g2.drawString(labels.get(i), x + 14, y);
                    x += 14 + fm.stringWidth(labels.get(i)) + 18;
                }
                if (!info.isEmpty()) {
                    g2.setColor(OraLook.text());
                    g2.drawString(info, Math.max(x, getWidth() - fm.stringWidth(info) - 12), y);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    /** Was alle Bilder teilen: Zeilen, Hinweis statt Bild, Meldung eines Klicks. */
    abstract static class Base implements CockpitPicture {
        final JPanel root = new JPanel(new BorderLayout());
        final Note note = new Note();
        JComponent body;
        List<String[]> rows = new ArrayList<String[]>();
        boolean own;
        private Pick pick;
        private String lastSignature;

        Base() {
            root.setOpaque(true);
            root.setBackground(OraLook.bg());
        }

        @Override
        public JComponent getComponent() { return root; }

        @Override
        public void setPick(Pick pick) { this.pick = pick; }

        void picked(int[] rowsOfGrid, String what) {
            if (pick != null) {
                pick.picked(rowsOfGrid, what);
            }
        }

        void showBody() { place(body); }

        void showNote(String text, Color accent) {
            note.set(text, accent);
            place(note);
        }

        private void place(JComponent c) {
            if (root.getComponentCount() == 1 && root.getComponent(0) == c) {
                return;
            }
            // das andere Kind verlässt den Baum: Animationen und 3D-Bilder halten an
            root.removeAll();
            root.add(c, BorderLayout.CENTER);
            root.revalidate();
            root.repaint();
        }

        /** Der Hinweis, der statt des Bildes steht, oder {@code null}. */
        public String getNote() {
            return root.getComponentCount() == 1 && root.getComponent(0) == note ? note.getText() : null;
        }

        @Override
        public final void show(List<String[]> newRows, boolean newOwn, CockpitHistory history) {
            StringBuilder sig = new StringBuilder().append(newOwn).append('|').append(historyKey(history));
            for (String[] r : newRows) {
                sig.append('\n').append(Arrays.toString(r));
            }
            if (sig.toString().equals(lastSignature)) {
                return;
            }
            lastSignature = sig.toString();
            this.rows = newRows;
            this.own = newOwn;
            render(history);
        }

        /** Was am Verlauf das Bild verändert; Bilder ohne Verlauf hängen nicht davon ab. */
        String historyKey(CockpitHistory history) {
            return "";
        }

        @Override
        public void showHint(String text) {
            invalidate();
            showNote(text, OraLook.muted());
        }

        /** Vergisst den letzten Stand: Der nächste Aufruf von {@link #show} zeichnet neu. */
        void invalidate() {
            lastSignature = null;
        }

        abstract void render(CockpitHistory history);

        String cell(int row, String column) {
            int c = CockpitSection.of(getKind()).column(column);
            return row < 0 || row >= rows.size() || c < 0 ? null : rows.get(row)[c];
        }

        /** Die Zeilen, deren Spalte den Wert hat. */
        int[] rowsWhere(String column, String value) {
            int c = CockpitSection.of(getKind()).column(column);
            List<Integer> out = new ArrayList<Integer>();
            for (int i = 0; i < rows.size(); i++) {
                String v = rows.get(i)[c];
                if (value == null ? v == null : value.equals(v)) {
                    out.add(i);
                }
            }
            return toArray(out);
        }

        @Override
        public void applyTheme() {
            root.setBackground(OraLook.bg());
            note.repaint();
        }

        static String historyStamp(CockpitHistory h) {
            CockpitHistory.Point p = h == null ? null : h.last();
            return h == null ? "0" : h.size() + ":" + (p == null ? 0 : p.getTime());
        }
    }

    static void themeBars(FBarChart chart) {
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

    /** Lücke zwischen den Balkengruppen: Wenige Balken werden nicht zu Klötzen. */
    static float spacing(int categories) {
        return categories <= 2 ? 0.62f : categories <= 4 ? 0.5f : 0.35f;
    }

    static JLabel caption(String text) {
        JLabel l = new JLabel(text, SwingConstants.CENTER);
        l.setFont(OraLook.font(FFontRole.CAPTION));
        l.setForeground(OraLook.muted());
        return l;
    }

    // ------------------------------------------------------------------ Sitzungen

    /** Sitzungen: Nixie-Röhren zählen sie, das Partikel-Instrument zeigt die aktiven, die Kurve den Verlauf. */
    public static final class Sessions extends Base {
        private final FNixieCounter nixie = new FNixieCounter(0);
        private final DefaultFParticleGaugeModel gaugeModel = new DefaultFParticleGaugeModel(0, 1, 0);
        private final FParticleGauge gauge = new FParticleGauge(gaugeModel);
        private final FCurveLineChart curve = new FCurveLineChart();
        private final JPanel nixieCell = new JPanel(new BorderLayout());
        private final JLabel nixieCaption = caption("Sitzungen");
        private int sessions;
        private int active;
        private int points;

        Sessions() {
            nixie.setTubeSize(FNixieTubeSize.MEDIUM);
            nixie.setLeadingZeros(true);
            nixie.setDigitCount(2);
            gauge.setShape(FGaugeShape.ARC_240);
            gauge.setLabelFormatter(FDecimalGaugeFormatter.integer());
            gaugeModel.setUnit("aktiv");
            curve.setShowLegend(true);
            curve.setShowDots(true);
            JPanel center = new JPanel(new GridBagLayout());
            center.setOpaque(false);
            GridBagConstraints gc = new GridBagConstraints();
            gc.gridx = 0;
            gc.gridy = 0;
            center.add(nixie, gc);
            gc.gridy = 1;
            gc.insets = new Insets(6, 0, 0, 0);
            center.add(nixieCaption, gc);
            nixieCell.setOpaque(false);
            nixieCell.add(center, BorderLayout.CENTER);
            nixie.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            gauge.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            nixie.setToolTipText("Wählt alle Sitzungen im Grid");
            gauge.setToolTipText("Wählt die aktiven Sitzungen im Grid");
            nixie.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    pickAll();
                }
            });
            gauge.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    pickActive();
                }
            });
            JPanel panel = new JPanel(null) {
                private static final long serialVersionUID = 1L;

                @Override
                public void doLayout() {
                    int w = getWidth();
                    int h = getHeight();
                    // die Röhren wachsen mit dem Bild; in einem flachen Bild entfällt die Beschriftung
                    FNixieTubeSize size = h >= 250 ? FNixieTubeSize.LARGE : h >= 160 ? FNixieTubeSize.MEDIUM : FNixieTubeSize.SMALL;
                    if (nixie.getTubeSize() != size) {
                        nixie.setTubeSize(size);
                    }
                    nixieCaption.setVisible(h >= 130);
                    Dimension np = nixie.getPreferredSize();
                    int nw = np.width + 36;
                    nixieCell.setBounds(0, 4, nw, Math.max(0, h - 10));
                    int g = Math.max(80, Math.min(h - 4, 230));
                    if (gauge.getBandThickness() != Math.max(10, g / 9)) {
                        gauge.setBandThickness(Math.max(10, g / 9));
                        // klein wären die Zahlen am Rand nur Gedränge
                        gauge.setTickLabelsVisible(g >= 150);
                    }
                    gauge.setBounds(nw, (h - g) / 2, g, g);
                    int cx = nw + g + 14;
                    curve.setBounds(cx, 6, Math.max(0, w - cx - 10), Math.max(0, h - 12));
                }
            };
            panel.setOpaque(false);
            panel.add(nixieCell);
            panel.add(gauge);
            panel.add(curve);
            body = panel;
            applyTheme();
            showBody();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.SESSIONS; }

        public FNixieCounter getNixie() { return nixie; }
        public FParticleGauge getGauge() { return gauge; }
        public FCurveLineChart getCurve() { return curve; }

        @Override
        String historyKey(CockpitHistory history) {
            return historyStamp(history);
        }

        /** Klick auf die Röhren: alle Sitzungen. */
        public void pickAll() {
            int[] all = new int[rows.size()];
            for (int i = 0; i < all.length; i++) {
                all[i] = i;
            }
            picked(all, "Alle Sitzungen");
        }

        /** Klick auf das Instrument: die aktiven Sitzungen. */
        public void pickActive() {
            picked(rowsWhere("STATUS", "ACTIVE"), "Aktive Sitzungen");
        }

        @Override
        void render(CockpitHistory history) {
            sessions = rows.size();
            active = rowsWhere("STATUS", "ACTIVE").length;
            nixie.setDigitCount(Math.max(2, String.valueOf(sessions).length()));
            nixie.setValue(sessions);
            // runde Skala: höchstens sechs ganzzahlige Teilstriche, das Ende auf oder über der Zahl der Sitzungen
            int step = niceStep(Math.max(1, sessions));
            double max = Math.max(1, Math.ceil(Math.max(1, sessions) / (double) step) * step);
            gauge.setMajorTicks((int) Math.round(max / step));
            gaugeModel.setRange(0, max);
            double n = Math.max(1, sessions);
            List<FGaugeZone> zones = new ArrayList<FGaugeZone>();
            zones.add(new FGaugeZone(0, n * 0.34, OraLook.ok(), "ruhig", 0.1, false));
            zones.add(new FGaugeZone(n * 0.34, n * 0.67, OraLook.primary(), "lebhaft", 0.45, false));
            zones.add(new FGaugeZone(n * 0.67, max + 0.001, OraLook.warn(), "unter Last", 0.8, false));
            gaugeModel.setZones(zones);
            gaugeModel.setValue(active);
            gaugeModel.setFlowRate(sessions == 0 ? 0 : (double) active / sessions);

            points = history == null ? 0 : history.size();
            DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
            if (points > 0) {
                m.setCategories(Arrays.asList(history.labels()));
                m.addSeries(series("Sitzungen", history.sessions(), 0));
                // „aktiv“ in der Farbe, die sich im jeweiligen Thema von der ersten am deutlichsten abhebt
                Color act = new Color(Thema.aktuell() == Thema.NAUTIK
                        ? 0x7FC3DF : 0xE8A33D);
                FCurveSeries a = new FCurveSeries("aktiv", history.active(), act, FColors.blend(act, OraLook.text(), 0.35f));
                m.addSeries(a);
                if (history.knowsLocks()) {
                    FCurveSeries b = new FCurveSeries("blockiert", history.blocked(), OraLook.error(),
                            FColors.blend(OraLook.error(), OraLook.text(), 0.35f));
                    m.addSeries(b);
                }
            }
            curve.setModel(m);
            showBody();
            body.revalidate();
            body.repaint();
        }

        /** Schritt der Skala: 1, 2, 5, 10, 20, 25, 50 … so, dass höchstens sechs Teilstriche nötig sind. */
        static int niceStep(int max) {
            int[] base = {1, 2, 5, 10, 20, 25, 50};
            long pow = 1;
            while (true) {
                for (int b : base) {
                    long s = b * pow;
                    if (Math.ceil(max / (double) s) <= 6) {
                        return (int) s;
                    }
                }
                pow *= 100;
            }
        }

        private static FCurveSeries series(String name, double[] values, int index) {
            Color c = ChartColors.series(index);
            FCurveSeries s = new FCurveSeries(name, values, c, FColors.blend(c, OraLook.text(), 0.35f));
            s.setFillArea(index == 0);
            return s;
        }

        @Override
        public void selectRow(int row) {
            // eine einzelne Sitzung hat im Bild kein eigenes Zeichen
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            nixieCaption.setForeground(OraLook.muted());
            nixieCaption.setFont(OraLook.font(FFontRole.CAPTION));
            FParticleGaugeStyler.fromTheme().apply(gauge);
            gauge.setLabelFormatter(FDecimalGaugeFormatter.integer());
            curve.setPanelColorTop(OraLook.surface());
            curve.setPanelColorBottom(OraLook.bg());
            curve.setGlassRimColor(FColors.withAlpha(OraLook.rim(), 150));
            curve.setGridColor(FColors.withAlpha(OraLook.rim(), 30));
            curve.setTextColor(OraLook.text());
            curve.setAxisTextColor(OraLook.muted());
            curve.setTitleColor(OraLook.text());
            curve.setFont(OraLook.font(FFontRole.CAPTION));
            curve.repaint();
        }

        @Override
        public String describe() {
            return "Sitzungen " + sessions + ", davon " + active + " aktiv; Verlauf " + points
                    + (points == 1 ? " Punkt" : " Punkte");
        }
    }

    // ------------------------------------------------------------------ Sperren

    /**
     * Sperren als Wartegraph: links die Blockierer, rechts davon, wer auf sie
     * wartet; eine wartende Sitzung, die selbst blockiert, steht dazwischen.
     * Die Größe eines Knotens ist die Wartezeit, die an ihm hängt.
     */
    public static final class Locks extends Base {
        private final FNetworkGraph graph = new FNetworkGraph();
        private final Legend legend = new Legend();
        private final Map<Long, FNetworkNode> nodes = new LinkedHashMap<Long, FNetworkNode>();
        private int roots;

        /** Kategorien der Knoten. */
        public static final String BLOCKER = "blockiert andere";
        public static final String WAITER = "wartet";
        public static final String BOTH = "wartet und blockiert";

        Locks() {
            graph.setClusteringEnabled(false);
            graph.setShowLabels(true);
            graph.setLabelZoomThreshold(0);
            graph.setSizeByValue(true);
            graph.setNodeRadius(9);
            graph.setNodeRadiusMax(24);
            graph.addNetworkGraphListener(new FNetworkGraphListener() {
                @Override
                public void nodeClicked(FNetworkNode node) {
                    pickNode(node);
                }
            });
            graph.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    fit();
                }
            });
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(graph, BorderLayout.CENTER);
            panel.add(legend, BorderLayout.SOUTH);
            body = panel;
            applyTheme();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.LOCKS; }

        public Legend getLegend() { return legend; }

        public FNetworkGraph getGraph() { return graph; }

        public FNetworkNode getNode(long sid) { return nodes.get(sid); }

        private void pickNode(FNetworkNode node) {
            String sid = String.valueOf(node.getId());
            List<Integer> out = new ArrayList<Integer>();
            int w = CockpitSection.of(getKind()).column("WARTET_SID");
            int b = CockpitSection.of(getKind()).column("BLOCKIERER_SID");
            for (int i = 0; i < rows.size(); i++) {
                if (sid.equals(rows.get(i)[w]) || sid.equals(rows.get(i)[b])) {
                    out.add(i);
                }
            }
            picked(toArray(out), "Sitzung " + sid);
        }

        private static long sid(String v) {
            double d = num(v);
            return Double.isNaN(d) ? Long.MIN_VALUE : (long) d;
        }

        @Override
        void render(CockpitHistory history) {
            nodes.clear();
            if (rows.isEmpty()) {
                roots = 0;
                if (own) {
                    showNote("Ohne Leserecht auf V$SESSION sind die Sperren nicht zu sehen.", OraLook.muted());
                } else {
                    showNote("Keine Sperre – alle Sitzungen laufen frei.", OraLook.ok());
                }
                return;
            }
            // wer auf wen wartet
            Map<Long, Long> blockerOf = new HashMap<Long, Long>();
            Map<Long, Double> waitOf = new HashMap<Long, Double>();
            Map<Long, String[]> about = new LinkedHashMap<Long, String[]>();
            for (String[] r : rows) {
                long w = sid(r[CockpitSection.of(getKind()).column("WARTET_SID")]);
                long b = sid(r[CockpitSection.of(getKind()).column("BLOCKIERER_SID")]);
                if (w == Long.MIN_VALUE) {
                    continue;
                }
                double s = num(r[CockpitSection.of(getKind()).column("WARTET_S")]);
                waitOf.put(w, Double.isNaN(s) ? 0 : s);
                about.put(w, new String[] {r[1], r[3], null});
                if (b != Long.MIN_VALUE) {
                    blockerOf.put(w, b);
                    if (!about.containsKey(b)) {
                        about.put(b, new String[] {r[7], null, r[9]});
                    }
                }
            }
            Map<Long, List<Long>> waiters = new LinkedHashMap<Long, List<Long>>();
            for (Map.Entry<Long, Long> e : blockerOf.entrySet()) {
                List<Long> list = waiters.get(e.getValue());
                if (list == null) {
                    list = new ArrayList<Long>();
                    waiters.put(e.getValue(), list);
                }
                list.add(e.getKey());
            }
            // Wurzeln: Blockierer, die selbst auf niemanden warten; der Größte zuerst
            List<Long> rootList = new ArrayList<Long>();
            for (Long id : about.keySet()) {
                if (!blockerOf.containsKey(id)) {
                    rootList.add(id);
                }
            }
            final Map<Long, Double> load = new HashMap<Long, Double>();
            for (Long id : about.keySet()) {
                load.put(id, subtreeWait(id, waiters, waitOf, new HashSet<Long>()));
            }
            Collections.sort(rootList, (a, b) -> Double.compare(load.get(b), load.get(a)));
            Map<Long, double[]> pos = new LinkedHashMap<Long, double[]>();
            double[] leaf = {0};
            for (Long r : rootList) {
                place(r, 0, waiters, pos, leaf);
            }
            // Kreise (Verklemmung): was keine Wurzel erreicht hat, beginnt eine eigene Spalte
            for (Long id : about.keySet()) {
                if (!pos.containsKey(id)) {
                    place(id, 0, waiters, pos, leaf);
                }
            }
            roots = rootList.size();

            DefaultFNetworkGraphModel m = new DefaultFNetworkGraphModel();
            for (Map.Entry<Long, double[]> e : pos.entrySet()) {
                long id = e.getKey();
                String[] a = about.get(id);
                boolean waits = blockerOf.containsKey(id);
                boolean blocks = waiters.containsKey(id);
                String cat = waits && blocks ? BOTH : blocks ? BLOCKER : WAITER;
                String user = a == null || a[0] == null ? "" : " · " + a[0];
                // ein Blockierer trägt die Wartezeit aller hinter ihm, ein Wartender nur seine eigene
                double size = blocks ? load.get(id) : load.get(id) * 0.6;
                FNetworkNode n = new FNetworkNode(id, "SID " + id + user, e.getValue()[0], e.getValue()[1],
                        Math.max(1, size), cat);
                if (waits) {
                    n.put("wartet", fmt(waitOf.get(id)) + " s");
                    if (a != null && a[1] != null) {
                        n.put("auf", a[1]);
                    }
                }
                if (blocks) {
                    n.put("blockiert", waiters.get(id).size() + (waiters.get(id).size() == 1 ? " Sitzung" : " Sitzungen"));
                }
                if (a != null && a[2] != null) {
                    n.put("Programm", a[2]);
                }
                nodes.put(id, n);
                m.addNode(n);
            }
            long edge = 1;
            for (Map.Entry<Long, Long> e : blockerOf.entrySet()) {
                FNetworkNode from = nodes.get(e.getKey());
                FNetworkNode to = nodes.get(e.getValue());
                if (from != null && to != null) {
                    double s = waitOf.get(e.getKey());
                    FNetworkEdge fe = FNetworkEdge.directed(edge++, from, to, Math.max(1, s));
                    // je länger gewartet wird, desto heftiger läuft die Welle zum Blockierer
                    fe.setFlow(Math.min(1.0, 0.25 + s / 600.0));
                    m.addEdge(fe);
                }
            }
            graph.setModel(m);
            int waiting = blockerOf.size();
            double longest = 0;
            for (Double s : waitOf.values()) {
                longest = Math.max(longest, s);
            }
            legend.set(waiting + (waiting == 1 ? " Sitzung wartet" : " Sitzungen warten") + ", die längste seit " + fmt(longest) + " s",
                    OraLook.error(), BLOCKER, FColors.blend(OraLook.error(), OraLook.warn(), 0.5f), BOTH, OraLook.warn(), WAITER);
            showBody();
            fit();
        }

        private static double subtreeWait(Long id, Map<Long, List<Long>> waiters, Map<Long, Double> waitOf,
                Set<Long> seen) {
            if (!seen.add(id)) {
                return 0;
            }
            Double own = waitOf.get(id);
            double sum = own == null ? 0 : own;
            List<Long> ws = waiters.get(id);
            if (ws != null) {
                for (Long w : ws) {
                    sum += subtreeWait(w, waiters, waitOf, seen);
                }
            }
            return sum;
        }

        /** Baum-Anordnung: Blätter untereinander, ein Blockierer auf der Höhe seiner Wartenden. */
        private static double place(Long id, int depth, Map<Long, List<Long>> waiters, Map<Long, double[]> pos, double[] leaf) {
            if (pos.containsKey(id)) {
                return pos.get(id)[1];
            }
            double[] p = {depth * 4.0, 0};
            pos.put(id, p);
            List<Long> ws = waiters.get(id);
            if (ws == null || ws.isEmpty()) {
                p[1] = -leaf[0] * 2.2;
                leaf[0]++;
                return p[1];
            }
            double sum = 0;
            int n = 0;
            for (Long w : ws) {
                if (!pos.containsKey(w)) {
                    sum += place(w, depth + 1, waiters, pos, leaf);
                    n++;
                }
            }
            if (n == 0) {
                p[1] = -leaf[0] * 2.2;
                leaf[0]++;
            } else {
                p[1] = sum / n;
            }
            return p[1];
        }

        /** Rückt alle Knoten ins Bild, mit Platz rechts für die Namen. */
        void fit() {
            if (nodes.isEmpty() || graph.getWidth() <= 0 || graph.getHeight() <= 0) {
                return;
            }
            double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (FNetworkNode n : nodes.values()) {
                minX = Math.min(minX, n.getLon());
                maxX = Math.max(maxX, n.getLon());
                minY = Math.min(minY, n.getLat());
                maxY = Math.max(maxY, n.getLat());
            }
            double spanX = Math.max(1, maxX - minX);
            double spanY = Math.max(1, maxY - minY);
            int w = graph.getWidth();
            int h = graph.getHeight();
            // Knoten und Ränder wachsen mit der Höhe; ein flaches Bild bekommt kleine Knoten
            int big = Math.max(10, Math.min(24, h / 7));
            graph.setNodeRadiusMax(big);
            graph.setNodeRadius(Math.max(5, big * 3 / 8));
            double scale = Math.min((w - Math.min(220, w * 0.35)) / spanX, (h - Math.min(70, h * 0.45)) / spanY);
            scale = Math.max(8, Math.min(70, scale));
            graph.setMinScale(Math.min(graph.getMinScale(), scale * 0.5));
            graph.setMaxScale(Math.max(graph.getMaxScale(), scale * 3));
            // die Namen stehen rechts der Knoten: das Bild rückt etwas nach links
            graph.setView((minX + maxX) / 2 + 40 / scale, (minY + maxY) / 2, scale);
        }

        @Override
        public void selectRow(int row) {
            String w = cell(row, "WARTET_SID");
            FNetworkNode n = w == null ? null : nodes.get(sid(w));
            graph.selectNode(n);
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            graph.themeChanged(FTheme.getInstance());
            graph.setCategoryColor(BLOCKER, OraLook.error());
            graph.setCategoryColor(WAITER, OraLook.warn());
            graph.setCategoryColor(BOTH, FColors.blend(OraLook.error(), OraLook.warn(), 0.5f));
            graph.backgroundDark = OraLook.bg();
            graph.repaint();
        }

        @Override
        public String describe() {
            if (nodes.isEmpty()) {
                return getNote() == null ? "keine Sperre" : getNote();
            }
            return nodes.size() + " Sitzungen im Wartegraph, " + roots + (roots == 1 ? " Blockierer" : " Blockierer") + " am Anfang";
        }
    }

    // ------------------------------------------------------------------ Speicher

    /** Ein Echolot-Model mit festem Maßstab: 100 % (oder die größte Belegung in MB) ist die Oberfläche. */
    static final class SounderModel implements FDepthSounderModel {
        private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);
        private final List<FSoundingTrack> tracks;
        private final double scale;
        private final String unit;

        SounderModel(List<FSoundingTrack> tracks, double scale, String unit) {
            this.tracks = tracks;
            this.scale = scale;
            this.unit = unit;
            for (FSoundingTrack t : tracks) {
                t.deriveStatus(scale);
            }
        }

        @Override
        public int getTrackCount() { return tracks.size(); }

        @Override
        public FSoundingTrack getTrack(int index) { return tracks.get(index); }

        @Override
        public double getScale() { return scale; }

        @Override
        public String getValueUnit() { return unit; }

        @Override
        public void addPropertyChangeListener(PropertyChangeListener l) { pcs.addPropertyChangeListener(l); }

        @Override
        public void removePropertyChangeListener(PropertyChangeListener l) { pcs.removePropertyChangeListener(l); }
    }

    /**
     * Speicher: wahlweise die Reagenzgläser – je Tablespace ein Glas, gefüllt
     * bis zur Belegung – oder das Echolot: je Tablespace eine Spur über die Zeit,
     * der Grund ist die Belegung, das Wasser darüber der freie Platz.
     */
    public static final class Storage extends Base {
        public static final int TUBES = 0;
        public static final int SOUNDER = 1;

        private final PillBar mode = new PillBar();
        private final FTubeRack tubes = new FTubeRack();
        private final FDepthSounder sounder = new FDepthSounder();
        private final JPanel stage = new JPanel(new BorderLayout());
        private final List<String> tubeNames = new ArrayList<String>();
        private final List<String> trackNames = new ArrayList<String>();
        private Runnable modeListener;
        private CockpitHistory history;
        private boolean percent;

        Storage() {
            mode.addPill("Füllstand");
            mode.addPill("Verlauf");
            mode.setListener(index -> {
                placeStage();
                if (modeListener != null) {
                    modeListener.run();
                }
            });
            tubes.setFitToSize(true);
            tubes.setPadY(14);
            tubes.setTubeGap(22);
            tubes.addTubeRackListener(new FTubeRackListener() {
                @Override
                public void tubeClicked(int index, FTubeModel tube) {
                    pickTablespace(tube.getLabel());
                }

                @Override
                public void tubeHovered(int index, FTubeModel tube) { }
            });
            sounder.setShowSwarms(false);
            sounder.setHudShowsWorst(true);
            // flach von vorn-links: die Spuren stehen als Treppe hintereinander, keine verdeckt die andere
            sounder.setYaw(18f);
            sounder.setPitch(16f);
            sounder.setDistance(17f);
            sounder.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    fitSounder();
                }
            });
            sounder.addFDepthSounderListener(new FDepthSounderListener() {
                @Override
                public void profileRendered(int triangleCount, long renderMillis) { }

                @Override
                public void soundingSelected(int trackIndex, int soundingIndex, FSounding sounding) {
                    if (trackIndex >= 0 && trackIndex < trackNames.size()) {
                        pickTablespace(trackNames.get(trackIndex));
                    }
                }

                @Override
                public void soundingHovered(int trackIndex, int soundingIndex, FSounding sounding) { }

                @Override
                public void trackStatusChanged(int trackIndex, FSoundingTrack track, FTrackStatus status) { }
            });
            stage.setOpaque(false);
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(mode, BorderLayout.NORTH);
            panel.add(stage, BorderLayout.CENTER);
            body = panel;
            placeStage();
            applyTheme();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.STORAGE; }

        public FTubeRack getTubes() { return tubes; }
        public FDepthSounder getSounder() { return sounder; }
        public PillBar getModeBar() { return mode; }

        /** {@link #TUBES} oder {@link #SOUNDER}. */
        public int getMode() { return mode.getSelected(); }

        public void setMode(int m) {
            mode.select(m == SOUNDER ? SOUNDER : TUBES);
        }

        /** Wird gerufen, wenn der Benutzer zwischen Füllstand und Verlauf wechselt. */
        public void setModeListener(Runnable r) { this.modeListener = r; }

        /** Die Tablespaces der Gläser bzw. der Spuren, in ihrer Reihenfolge. */
        public List<String> getTubeNames() { return Collections.unmodifiableList(tubeNames); }
        public List<String> getTrackNames() { return Collections.unmodifiableList(trackNames); }

        private void placeStage() {
            JComponent c = getMode() == SOUNDER ? sounder : tubes;
            if (stage.getComponentCount() == 1 && stage.getComponent(0) == c) {
                return;
            }
            // nur das gezeigte Bild läuft; das andere hält im Hintergrund an
            stage.removeAll();
            stage.add(c, BorderLayout.CENTER);
            stage.revalidate();
            stage.repaint();
            info();
        }

        /** Das Bild ist breit und flach: Das Profil wird länger, die Kamera rückt näher. */
        private void fitSounder() {
            int w = sounder.getWidth();
            int h = sounder.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            double aspect = w / (double) h;
            sounder.setProfileLength((float) Math.max(14, Math.min(26, aspect * 4.4)));
        }

        private void pickTablespace(String name) {
            picked(rowsWhere("TABLESPACE", name), "Tablespace " + name);
        }

        @Override
        String historyKey(CockpitHistory h) {
            return historyStamp(h);
        }

        @Override
        void render(CockpitHistory h) {
            this.history = h;
            int pc = CockpitSection.of(getKind()).column("BELEGT_PROZENT");
            int mc = CockpitSection.of(getKind()).column("BELEGT_MB");
            percent = !rows.isEmpty();
            double maxMb = 0;
            for (String[] r : rows) {
                percent &= !Double.isNaN(num(r[pc]));
                double mb = num(r[mc]);
                if (!Double.isNaN(mb)) {
                    maxMb = Math.max(maxMb, mb);
                }
            }
            if (rows.isEmpty()) {
                tubeNames.clear();
                trackNames.clear();
                showNote(own ? "Ohne DBA-Rechte und ohne eigene Objekte gibt es keinen Platz zu zeigen."
                        : "Keine Tablespaces zu sehen.", OraLook.muted());
                return;
            }
            showBody();
            renderTubes(pc, mc, maxMb);
            renderSounder(h, maxMb);
            info();
        }

        private void renderTubes(int pc, int mc, double maxMb) {
            int n = Math.min(MAX_TUBES, rows.size());
            List<String> names = new ArrayList<String>();
            for (int i = 0; i < n; i++) {
                names.add(rows.get(i)[0]);
            }
            double max = percent ? 100 : Math.max(1, Math.ceil(maxMb * 1.15));
            boolean same = names.equals(tubeNames) && tubes.getModel() != null && tubes.getModel().getTubeCount() == n;
            if (same) {
                // gleiche Gläser: Die Flüssigkeit steigt oder fällt, statt neu einzufüllen
                for (int i = 0; i < n; i++) {
                    DefaultFTubeModel t = (DefaultFTubeModel) tubes.getModel().getTube(i);
                    double v = percent ? num(rows.get(i)[pc]) : num(rows.get(i)[mc]);
                    t.setMaximum(max);
                    paint(t, v);
                    t.setValue(Double.isNaN(v) ? 0 : v);
                }
                return;
            }
            tubeNames.clear();
            tubeNames.addAll(names);
            DefaultFTubeRackModel m = new DefaultFTubeRackModel();
            for (int i = 0; i < n; i++) {
                DefaultFTubeModel t = new DefaultFTubeModel(names.get(i), 0);
                t.setMaximum(max);
                t.setUnit(percent ? "%" : "MB");
                m.addTube(t);
            }
            tubes.setModel(m);
            // erst leer in den Ständer, dann füllen: Die Gläser laufen mit Schwappen voll
            for (int i = 0; i < n; i++) {
                DefaultFTubeModel t = (DefaultFTubeModel) m.getTube(i);
                double v = percent ? num(rows.get(i)[pc]) : num(rows.get(i)[mc]);
                paint(t, v);
                t.setValue(Double.isNaN(v) ? 0 : v);
            }
        }

        private void paint(DefaultFTubeModel t, double v) {
            Color c = percent ? fill(v) : OraLook.primary();
            t.setLiquidColorTop(FColors.lighten(c, 0.18f));
            t.setLiquidColorBottom(FColors.darken(c, 0.45f));
        }

        private void renderSounder(CockpitHistory h, double maxMb) {
            trackNames.clear();
            if (h == null || h.isEmpty()) {
                sounder.setModel(new SounderModel(new ArrayList<FSoundingTrack>(), percent ? 100 : 1, percent ? "%" : "MB"));
                return;
            }
            // die vollsten Tablespaces; der leerste steht vorn, der vollste hinten – so verdeckt keiner den anderen
            List<String> names = new ArrayList<String>();
            for (String[] r : rows) {
                if (names.size() < MAX_TRACKS) {
                    names.add(r[0]);
                }
            }
            Collections.reverse(names);
            String[] labels = h.labels();
            List<Integer> points = new ArrayList<Integer>();
            int n = h.size();
            if (n <= MAX_SOUNDINGS) {
                for (int i = 0; i < n; i++) {
                    points.add(i);
                }
            } else {
                for (int k = 0; k < MAX_SOUNDINGS; k++) {
                    points.add((int) Math.round(k * (n - 1) / (double) (MAX_SOUNDINGS - 1)));
                }
            }
            double scale = percent ? 100 : 1;
            List<FSoundingTrack> tracks = new ArrayList<FSoundingTrack>();
            for (String ts : names) {
                FSoundingTrack track = new FSoundingTrack(ts);
                for (int i : points) {
                    double v = h.storage(i, ts);
                    if (Double.isNaN(v)) {
                        continue;
                    }
                    FSounding s = new FSounding(v, 0, labels[i]);
                    s.setInfo(ts + ": " + fmt(v) + (percent ? " % belegt" : " MB"));
                    track.add(s);
                    scale = percent ? 100 : Math.max(scale, v * 1.15);
                }
                if (track.getSoundingCount() == 1) {
                    // eine einzige Lotung ist noch kein Profil: Sie gilt bis jetzt
                    FSounding only = track.getSounding(0);
                    FSounding again = new FSounding(only.getBaseline(), 0, only.getLabel());
                    again.setInfo(only.getInfo());
                    track.add(again);
                }
                if (track.getSoundingCount() > 0) {
                    tracks.add(track);
                    trackNames.add(ts);
                }
            }
            sounder.setModel(new SounderModel(tracks, scale, percent ? "%" : "MB"));
        }

        private void info() {
            if (getMode() == SOUNDER) {
                int n = history == null ? 0 : history.size();
                mode.setInfo(n == 0 ? "noch keine Messung" : n == 1 ? "eine Messung – der Verlauf wächst mit jedem Auffrischen"
                        : n + " Messungen seit " + new SimpleDateFormat("HH:mm").format(new Date(history.get(0).getTime()))
                        + (percent ? " · Grund = Belegung, Wasser = freier Platz" : " · eigene Objekte in MB"), false);
            } else {
                mode.setInfo(percent ? "Belegung je Tablespace, die vollsten zuerst" : "ohne DBA-Rechte: Platz der eigenen Objekte in MB", false);
            }
        }

        @Override
        public void selectRow(int row) {
            String name = row < 0 || row >= rows.size() ? null : rows.get(row)[0];
            tubes.setSelectedIndex(name == null ? -1 : tubeNames.indexOf(name));
            int t = name == null ? -1 : trackNames.indexOf(name);
            sounder.setSelection(t, -1);
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            sounder.markDirty();
            if (!rows.isEmpty()) {
                // die Ampelfarben der Gläser hängen am Thema
                invalidate();
            }
            tubes.repaint();
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return (getMode() == SOUNDER ? "Echolot: " + trackNames.size() + " Spuren, " + (history == null ? 0 : history.size())
                    + " Messungen" : "Reagenzgläser: " + tubeNames.size() + (tubeNames.size() == 1 ? " Tablespace" : " Tablespaces"))
                    + (percent ? " in %" : " in MB");
        }
    }

    // ------------------------------------------------------------------ Größte Objekte

    /**
     * Größte Objekte als Eisberge: je Tabelle einer, über Wasser die Tabelle
     * selbst, darunter ihre Indizes und LOBs. Die Zahlen kommen aus einer
     * eigenen Abfrage ({@link CockpitSection#icebergSql}), die alle Segmente
     * ihrer Tabelle zuordnet; das Grid zeigt weiter die 50 größten Segmente.
     */
    public static final class Segments extends Base {
        private final FIcebergChart chart = new FIcebergChart();
        private List<String[]> bergs = new ArrayList<String[]>();
        private String bergSignature;
        private String problem;
        private boolean loading;

        Segments() {
            FIcebergChartStyler.analyst().apply(chart);
            chart.addFIcebergChartListener(new FIcebergChartListener() {
                @Override
                public void chartRendered(int triangleCount, long renderMillis) { }

                @Override
                public void icebergSelected(int index, FIceberg berg) {
                    pickBerg(index);
                }

                @Override
                public void icebergHovered(int index, FIceberg berg) { }

                @Override
                public void waterlineCrossed(boolean underwater) { }
            });
            body = chart;
            showNote("„Aktualisieren“ liest die Objekte.", OraLook.muted());
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.SEGMENTS; }

        public FIcebergChart getChart() { return chart; }

        /**
         * Die Zeilen der Eisberg-Abfrage: Besitzer, Tabelle, MB der Tabelle, der
         * Indizes, der LOBs und die Indextabellen ihrer räumlichen Indizes.
         */
        public List<String[]> getBergs() { return Collections.unmodifiableList(bergs); }

        @Override
        void render(CockpitHistory history) {
            // die Zeilen des Grids braucht das Bild nur für die Auswahl; gezeigt werden die Eisberge
        }

        /** Die Eisberg-Abfrage läuft. */
        public void showLoading() {
            loading = true;
            if (bergs.isEmpty()) {
                showNote("Die Datenbank ordnet die Segmente ihren Tabellen zu …", OraLook.muted());
            }
        }

        /** Die Eisberg-Abfrage ist fehlgeschlagen. */
        public void showProblem(String text) {
            loading = false;
            problem = text;
            bergs = new ArrayList<String[]>();
            bergSignature = null;
            showNote(text, OraLook.error());
        }

        /** Zeigt die Zeilen der Eisberg-Abfrage. Gleiche Zahlen lassen die Szene unberührt. */
        public void showBergs(List<String[]> result) {
            loading = false;
            problem = null;
            StringBuilder sig = new StringBuilder();
            for (String[] r : result) {
                sig.append(Arrays.toString(r)).append('\n');
            }
            if (sig.toString().equals(bergSignature) && getNote() == null) {
                return;
            }
            bergSignature = sig.toString();
            bergs = new ArrayList<String[]>(result);
            if (bergs.isEmpty()) {
                showNote(own ? "Der eigene Benutzer hat keine Tabellen mit Platz." : "Keine Tabellen außerhalb der Oracle-Schemata.",
                        OraLook.muted());
                return;
            }
            DefaultFIcebergChartModel m = new DefaultFIcebergChartModel();
            m.setValueUnit("MB");
            boolean owners = false;
            for (String[] b : bergs) {
                owners |= !String.valueOf(b[0]).equals(String.valueOf(bergs.get(0)[0]));
            }
            for (String[] b : bergs) {
                double t = zero(num(b[2]));
                double i = zero(num(b[3]));
                double l = zero(num(b[4]));
                FIceberg berg = new FIceberg(b[1], t, i + l);
                berg.setCategory(owners ? b[0] : null);
                berg.setInfo(b[0] + "." + b[1] + ": Tabelle " + fmt(t) + " MB · Indizes " + fmt(i) + " MB · LOBs " + fmt(l) + " MB");
                m.add(berg);
            }
            m.layoutRing(Math.min(4.2f, 2.2f + bergs.size() * 0.18f));
            chart.setModel(m);
            showBody();
        }

        private static double zero(double v) {
            return Double.isNaN(v) ? 0 : v;
        }

        public boolean isLoading() { return loading; }

        public String getProblem() { return problem; }

        /** Die Zeilen des Grids, die zur Tabelle eines Eisbergs gehören. */
        public int[] rowsOf(int berg) {
            if (berg < 0 || berg >= bergs.size()) {
                return new int[0];
            }
            List<Integer> out = new ArrayList<Integer>();
            for (int r = 0; r < rows.size(); r++) {
                if (belongs(r, bergs.get(berg))) {
                    out.add(r);
                }
            }
            return toArray(out);
        }

        /**
         * Ob eine Zeile des Grids zu einem Eisberg gehört: die Tabelle selbst,
         * ihre Indizes und LOBs (Spalte TABELLE) und die Indextabelle eines
         * räumlichen Index samt deren LOBs.
         */
        private boolean belongs(int row, String[] berg) {
            String t = cell(row, "TABELLE");
            String o = cell(row, "BESITZER");
            if (t == null) {
                return false;
            }
            String owner = berg[0];
            // ein Index auf der Tabelle eines anderen Benutzers nennt sie mit Besitzer
            if (t.equals(owner + "." + berg[1]) || (t.equals(berg[1]) && String.valueOf(owner).equals(o))) {
                return true;
            }
            String mdrt = berg.length > 5 ? berg[5] : null;
            if (mdrt == null || !String.valueOf(owner).equals(o)) {
                return false;
            }
            for (String m : mdrt.split(",")) {
                if (m.trim().equals(t)) {
                    return true;
                }
            }
            return false;
        }

        private void pickBerg(int index) {
            if (index < 0 || index >= bergs.size()) {
                return;
            }
            int[] r = rowsOf(index);
            String what = "Tabelle " + bergs.get(index)[0] + "." + bergs.get(index)[1];
            picked(r, what);
        }

        @Override
        public void selectRow(int row) {
            int found = -1;
            for (int i = 0; row >= 0 && row < rows.size() && i < bergs.size(); i++) {
                if (belongs(row, bergs.get(i))) {
                    found = i;
                    break;
                }
            }
            chart.setSelectedIndex(found);
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            chart.markDirty();
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return bergs.size() + (bergs.size() == 1 ? " Eisberg" : " Eisberge") + ", größter " + bergs.get(0)[1];
        }
    }

    // ------------------------------------------------------------------ Ungültige Objekte

    /** Ungültige Objekte: je Objektart ein Balken, die häufigste zuerst. */
    public static final class Invalid extends Base {
        private final FBarChart chart = new FBarChart();
        private final Legend legend = new Legend();
        private String[] types = new String[0];

        Invalid() {
            chart.setNiceAxis(true);
            chart.setIntegerAxis(true);
            chart.addFBarChartListener((source, dataset, category) -> {
                if (category >= 0 && category < types.length) {
                    picked(rowsWhere("ART", types[category]), types[category]);
                }
            });
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(chart, BorderLayout.CENTER);
            panel.add(legend, BorderLayout.SOUTH);
            body = panel;
            applyTheme();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.INVALID; }

        public FBarChart getChart() { return chart; }

        public List<String> getTypes() { return Arrays.asList(types); }

        @Override
        void render(CockpitHistory history) {
            if (rows.isEmpty()) {
                types = new String[0];
                showNote("Keine ungültigen Objekte – alles übersetzt.", OraLook.ok());
                return;
            }
            final Map<String, Integer> count = new LinkedHashMap<String, Integer>();
            int c = CockpitSection.of(getKind()).column("ART");
            for (String[] r : rows) {
                String t = r[c] == null ? "?" : r[c];
                Integer n = count.get(t);
                count.put(t, n == null ? 1 : n + 1);
            }
            List<String> list = new ArrayList<String>(count.keySet());
            Collections.sort(list, (a, b) -> count.get(b).equals(count.get(a)) ? a.compareTo(b) : count.get(b) - count.get(a));
            types = list.toArray(new String[0]);
            double[] v = new double[types.length];
            for (int i = 0; i < v.length; i++) {
                v[i] = count.get(types[i]);
            }
            DefaultFBarChartModel m = new DefaultFBarChartModel("Ungültige Objekte je Art", types);
            m.addDataset(new FBarChartDataset("Objekte", OraLook.warn(), v));
            chart.setStaggerMillis(types.length <= 5 ? 0 : 60);
            chart.setShowValues(true);
            chart.setGroupSpacing(spacing(types.length));
            chart.setModel(m);
            legend.set(rows.size() + (rows.size() == 1 ? " ungültiges Objekt" : " ungültige Objekte") + " · Klick auf einen Balken wählt sie im Grid",
                    OraLook.warn(), "Objekte je Art");
            showBody();
        }

        @Override
        public void selectRow(int row) {
            String t = cell(row, "ART");
            chart.setSelectedCategory(t == null ? -1 : Arrays.asList(types).indexOf(t));
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            themeBars(chart);
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return types.length + (types.length == 1 ? " Objektart" : " Objektarten") + ", am häufigsten " + types[0];
        }
    }

    // ------------------------------------------------------------------ Teure Anweisungen

    /** Teure Anweisungen: die zehn mit der längsten Laufzeit, daneben ihre CPU-Zeit. */
    public static final class TopSql extends Base {
        private final FBarChart chart = new FBarChart();
        private final Legend legend = new Legend();
        private int shown;

        TopSql() {
            chart.setNiceAxis(true);
            chart.addFBarChartListener((source, dataset, category) -> {
                if (category >= 0 && category < shown) {
                    picked(new int[] {category}, "Anweisung " + cell(category, "SQL_ID"));
                }
            });
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(chart, BorderLayout.CENTER);
            panel.add(legend, BorderLayout.SOUTH);
            body = panel;
            applyTheme();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.TOP_SQL; }

        public FBarChart getChart() { return chart; }

        @Override
        void render(CockpitHistory history) {
            if (rows.isEmpty()) {
                shown = 0;
                showNote(own ? "Ohne Leserecht auf V$SQLAREA sind die Anweisungen nicht zu sehen."
                        : "Keine Anweisungen im Speicher der Datenbank.", OraLook.muted());
                return;
            }
            shown = Math.min(MAX_SQL, rows.size());
            String[] ids = new String[shown];
            double[] time = new double[shown];
            double[] cpu = new double[shown];
            for (int i = 0; i < shown; i++) {
                ids[i] = cell(i, "SQL_ID");
                double t = num(cell(i, "ZEIT_S"));
                double c = num(cell(i, "CPU_S"));
                time[i] = Double.isNaN(t) ? 0 : t;
                cpu[i] = Double.isNaN(c) ? 0 : c;
            }
            DefaultFBarChartModel m = new DefaultFBarChartModel("Laufzeit in Sekunden", ids);
            m.addDataset(new FBarChartDataset("Zeit s", ChartColors.series(0), time));
            m.addDataset(new FBarChartDataset("CPU s", ChartColors.series(1), cpu));
            chart.setStaggerMillis(40);
            chart.setShowValues(shown <= 6);
            chart.setGroupSpacing(spacing(shown));
            chart.setModel(m);
            legend.set(shown < rows.size() ? "die " + shown + " längsten von " + rows.size() : "Sekunden seit dem Laden in den Speicher",
                    ChartColors.series(0), "Laufzeit", ChartColors.series(1), "davon CPU");
            showBody();
        }

        @Override
        public void selectRow(int row) {
            chart.setSelectedCategory(row >= 0 && row < shown ? row : -1);
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            themeBars(chart);
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return shown + (shown == 1 ? " Anweisung" : " Anweisungen") + ", die längste " + cell(0, "SQL_ID");
        }
    }

    // ------------------------------------------------------------------ Oracle Text

    /**
     * Oracle Text: ein Reagenzglas je Index. Der Füllstand ist der Anteil
     * wartender Zeilen an den Dokumenten (ein Glas mit wartenden Zeilen zeigt
     * immer einen Rest Flüssigkeit), gelb bei wartenden Zeilen, rot bei
     * Fehlern; daneben der Verlauf der wartenden Zeilen seit dem Öffnen. Mehr
     * als {@link #MAX_TUBES} Indizes: die mit Fehlern und den meisten
     * wartenden Zeilen zuerst. Stammen die Indizes aus mehreren Schemata
     * (über die DBA-Sichten), tragen die Gläser „BESITZER.INDEX“.
     */
    public static final class Text extends Base {
        private final FTubeRack tubes = new FTubeRack();
        private final FCurveLineChart curve = new FCurveLineChart();
        private final Legend legend = new Legend();
        private final List<String> tubeNames = new ArrayList<String>();
        /** Die Zeile im Grid zu jedem Glas. */
        private final List<Integer> tubeRows = new ArrayList<Integer>();
        private long waiting;
        private int withErrors;
        private int points;

        Text() {
            tubes.setFitToSize(true);
            tubes.setPadY(14);
            tubes.setTubeGap(22);
            tubes.addTubeRackListener(new FTubeRackListener() {
                @Override
                public void tubeClicked(int index, FTubeModel tube) {
                    pickIndex(tube.getLabel());
                }

                @Override
                public void tubeHovered(int index, FTubeModel tube) { }
            });
            curve.setShowLegend(true);
            curve.setShowDots(true);
            JPanel panel = new JPanel(null) {
                private static final long serialVersionUID = 1L;

                @Override
                public void doLayout() {
                    int w = getWidth();
                    int h = getHeight();
                    int tw = (int) Math.round(w * 0.6);
                    tubes.setBounds(0, 0, tw, h);
                    curve.setBounds(tw + 8, 6, Math.max(0, w - tw - 18), Math.max(0, h - 12));
                }
            };
            panel.setOpaque(false);
            panel.add(tubes);
            panel.add(curve);
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setOpaque(false);
            wrap.add(panel, BorderLayout.CENTER);
            wrap.add(legend, BorderLayout.SOUTH);
            body = wrap;
            applyTheme();
            showBody();
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.TEXT; }

        public FTubeRack getTubes() { return tubes; }
        public FCurveLineChart getCurve() { return curve; }
        public Legend getLegend() { return legend; }

        /** Die Indizes der Gläser in ihrer Reihenfolge. */
        public List<String> getTubeNames() { return Collections.unmodifiableList(tubeNames); }

        private void pickIndex(String name) {
            int k = tubeNames.indexOf(name);
            picked(k < 0 ? new int[0] : new int[] {tubeRows.get(k)}, "Text-Index " + name);
        }

        /** Beschriftung eines Glases: mit Besitzer, wenn die Zeilen aus mehreren Schemata kommen. */
        private String label(int row, boolean withOwner) {
            String ix = cell(row, "INDEX");
            String owner = cell(row, "BESITZER");
            return withOwner && owner != null ? owner + "." + ix : ix;
        }

        @Override
        String historyKey(CockpitHistory h) {
            return historyStamp(h);
        }

        private long count(int row, String column) {
            double v = num(cell(row, column));
            return Double.isNaN(v) ? 0 : Math.round(v);
        }

        @Override
        void render(CockpitHistory history) {
            waiting = 0;
            withErrors = 0;
            for (int i = 0; i < rows.size(); i++) {
                waiting += count(i, "WARTEND");
                withErrors += count(i, "FEHLER") > 0 ? 1 : 0;
            }
            points = history == null ? 0 : history.size();
            if (rows.isEmpty()) {
                tubeNames.clear();
                tubeRows.clear();
                showNote(own ? "Keine eigenen Text-Indizes – der Abschnitt zeigt die Text-Indizes des angemeldeten Schemas."
                        : "Keine Text-Indizes in den Schemata der Datenbank (über die DBA-Sichten).", OraLook.muted());
                return;
            }
            showBody();
            renderTubes();
            DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
            if (points > 0 && history.knowsText()) {
                m.setCategories(Arrays.asList(history.labels()));
                Color c = OraLook.warn();
                FCurveSeries s = new FCurveSeries("wartend", history.textWaiting(), c, FColors.blend(c, OraLook.text(), 0.35f));
                s.setFillArea(true);
                m.addSeries(s);
            }
            curve.setModel(m);
            String info = rows.size() + (rows.size() == 1 ? " Text-Index" : " Text-Indizes")
                    + (rows.size() > tubeNames.size() ? " (" + tubeNames.size() + " im Bild)" : "")
                    + " · " + fmt(waiting) + " wartend · " + withErrors + " mit Fehlern";
            legend.set(info, OraLook.ok(), "nichts wartend", OraLook.warn(), "wartend", OraLook.error(), "Fehler");
            body.revalidate();
            body.repaint();
        }

        private void renderTubes() {
            List<Integer> order = new ArrayList<Integer>();
            for (int i = 0; i < rows.size(); i++) {
                order.add(i);
            }
            // Fehler zuerst, dann die meisten wartenden Zeilen, sonst nach Namen (wie im Grid)
            Collections.sort(order, (a, b) -> {
                int e = Boolean.compare(count(b, "FEHLER") > 0, count(a, "FEHLER") > 0);
                if (e != 0) {
                    return e;
                }
                int w = Long.compare(count(b, "WARTEND"), count(a, "WARTEND"));
                return w != 0 ? w : Integer.compare(a, b);
            });
            int n = Math.min(MAX_TUBES, order.size());
            boolean withOwner = CockpitText.owners(rows) > 1;
            List<String> names = new ArrayList<String>();
            for (int k = 0; k < n; k++) {
                names.add(label(order.get(k), withOwner));
            }
            boolean same = names.equals(tubeNames) && tubes.getModel() != null && tubes.getModel().getTubeCount() == n;
            DefaultFTubeRackModel m = same ? null : new DefaultFTubeRackModel();
            for (int k = 0; k < n; k++) {
                int row = order.get(k);
                DefaultFTubeModel t = same ? (DefaultFTubeModel) tubes.getModel().getTube(k) : new DefaultFTubeModel(names.get(k), 0);
                long wait = count(row, "WARTEND");
                long docs = count(row, "DOKUMENTE");
                double pct = wait == 0 ? 0 : Math.min(100, 100.0 * wait / Math.max(1, Math.max(docs, wait)));
                pct = Math.round(pct * 10) / 10.0;
                // ein Rest Flüssigkeit, sobald etwas wartet – die Zahl am Glas bleibt die wahre
                t.setMinimum(wait > 0 ? -4 : 0);
                t.setMaximum(100);
                t.setUnit("%");
                Color c = count(row, "FEHLER") > 0 ? OraLook.error() : wait > 0 ? OraLook.warn() : OraLook.ok();
                t.setLiquidColorTop(FColors.lighten(c, 0.18f));
                t.setLiquidColorBottom(FColors.darken(c, 0.45f));
                if (m != null) {
                    m.addTube(t);
                } else {
                    t.setValue(pct);
                }
            }
            tubeRows.clear();
            tubeRows.addAll(order.subList(0, n));
            if (m != null) {
                tubeNames.clear();
                tubeNames.addAll(names);
                tubes.setModel(m);
                // erst leer in den Ständer, dann füllen
                for (int k = 0; k < n; k++) {
                    int row = order.get(k);
                    long wait = count(row, "WARTEND");
                    long docs = count(row, "DOKUMENTE");
                    double pct = wait == 0 ? 0 : Math.min(100, 100.0 * wait / Math.max(1, Math.max(docs, wait)));
                    ((DefaultFTubeModel) m.getTube(k)).setValue(Math.round(pct * 10) / 10.0);
                }
            }
        }

        @Override
        public void selectRow(int row) {
            tubes.setSelectedIndex(tubeRows.indexOf(row));
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            curve.setPanelColorTop(OraLook.surface());
            curve.setPanelColorBottom(OraLook.bg());
            curve.setGlassRimColor(FColors.withAlpha(OraLook.rim(), 150));
            curve.setGridColor(FColors.withAlpha(OraLook.rim(), 30));
            curve.setTextColor(OraLook.text());
            curve.setAxisTextColor(OraLook.muted());
            curve.setTitleColor(OraLook.text());
            curve.setFont(OraLook.font(FFontRole.CAPTION));
            curve.repaint();
            legend.repaint();
            if (!rows.isEmpty()) {
                // die Farben der Gläser hängen am Thema
                invalidate();
            }
            tubes.repaint();
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return "Reagenzgläser: " + tubeNames.size() + " von " + rows.size() + " Text-Indizes, " + fmt(waiting)
                    + " wartend, " + withErrors + " mit Fehlern; Verlauf " + points + (points == 1 ? " Punkt" : " Punkte");
        }
    }

    // ------------------------------------------------------------------ Benutzer

    /**
     * Benutzer: ein Leuchtfeuer je Benutzer an einer Bucht. Die Kennung sagt, wie es um das Passwort steht – Festfeuer:
     * läuft nicht ab, Gleichtakt: läuft irgendwann ab, Funkelfeuer in Gelb: läuft in {@link CockpitSection#WARN_DAYS}
     * Tagen ab, erloschen: abgelaufen oder gesperrt. Der Strahl reicht so weit, wie der Benutzer Platz belegt. Mehr als
     * {@link #MAX_BEACONS}: die mit dem nächsten Ablauf, dann die größten.
     */
    public static final class Users extends Base {
        /** So viele Leuchtfeuer stehen höchstens an der Bucht. */
        public static final int MAX_BEACONS = 12;
        private static final float ARC = 120f;

        private final FBeaconCoast coast = new FBeaconCoast();
        private final Legend legend = new Legend();
        private final List<Integer> beaconRows = new ArrayList<Integer>();
        private int soon;
        private int out;

        Users() {
            coast.setShowTooltip(false);
            coast.setShowHud(false);
            coast.setArcDegrees(ARC);
            coast.setPitch(8f);
            coast.setDistance(15f);
            // etwas höher gezielt: Über den Laternen bleibt Platz für die Namen, unten weniger leeres Wasser
            coast.getCamera().setTarget(new Vec3(0f, 1.95f, -coast.getBayRadius() * 0.45f));
            coast.setSlowPeriodSeconds(14f);
            coast.setFastPeriodSeconds(4f);
            coast.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    frame();
                }
            });
            coast.addFBeaconCoastListener(new FBeaconCoastListener() {
                @Override
                public void coastRendered(int triangles, long millis) { }

                @Override
                public void beaconSelected(int index, FBeacon beacon) {
                    if (index >= 0 && index < beaconRows.size()) {
                        picked(new int[] {beaconRows.get(index)}, "Benutzer " + beacon.getLabel());
                    }
                }

                @Override
                public void beaconHovered(int index, FBeacon beacon) {
                    coast.setToolTipText(beacon == null ? null : beacon.getInfo());
                }

                @Override
                public void beamSweptViewer(int index, FBeacon beacon) { }
            });
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            panel.add(coast, BorderLayout.CENTER);
            panel.add(legend, BorderLayout.SOUTH);
            body = panel;
            applyTheme();
        }

        /** Der Bildwinkel folgt der Form: Die Bucht füllt die Breite; ist das Bild sehr flach, zählt die Höhe der Türme. */
        private void frame() {
            int w = coast.getWidth();
            int h = coast.getHeight();
            if (w > 0 && h > 0) {
                double fov = Math.toDegrees(2 * Math.atan(0.64 * h / w));
                coast.getCamera().setFovY((float) Math.max(2500.0 / h, Math.min(56, Math.max(13.5, fov))));
                // ein kleiner Anstoß, damit neu gezeichnet wird
                coast.setPitch(coast.getPitch());
            }
        }

        @Override
        public CockpitSection.Kind getKind() { return CockpitSection.Kind.USERS; }

        public FBeaconCoast getCoast() { return coast; }
        public Legend getLegend() { return legend; }

        /** Die Benutzer der Leuchtfeuer von links nach rechts. */
        public List<String> getNames() {
            List<String> l = new ArrayList<String>();
            for (int r : beaconRows) {
                l.add(cell(r, "BENUTZER"));
            }
            return l;
        }

        private CockpitSection.Access access(int row) {
            return CockpitSection.access(cell(row, "STATUS"), cell(row, "TAGE"));
        }

        private double megabytes(int row) {
            double v = num(cell(row, "BELEGT_MB"));
            return Double.isNaN(v) ? 0 : v;
        }

        @Override
        void render(CockpitHistory history) {
            beaconRows.clear();
            soon = 0;
            out = 0;
            if (rows.isEmpty()) {
                showNote("Keine eigenen Benutzer in dieser Datenbank.", OraLook.muted());
                return;
            }
            List<Integer> order = new ArrayList<Integer>();
            for (int i = 0; i < rows.size(); i++) {
                order.add(i);
                CockpitSection.Access a = access(i);
                soon += a == CockpitSection.Access.SOON ? 1 : 0;
                out += a.ordinal() > CockpitSection.Access.SOON.ordinal() ? 1 : 0;
            }
            // wer Aufmerksamkeit braucht, zuerst; sonst die größten
            Collections.sort(order, (a, b) -> {
                int c = Integer.compare(rank(b), rank(a));
                return c != 0 ? c : Double.compare(megabytes(b), megabytes(a));
            });
            beaconRows.addAll(order.subList(0, Math.min(MAX_BEACONS, order.size())));
            // an der Bucht wie im Grid, damit man sie wiederfindet
            Collections.sort(beaconRows);
            DefaultFBeaconCoastModel m = new DefaultFBeaconCoastModel();
            for (int r : beaconRows) {
                CockpitSection.Access a = access(r);
                FBeacon b = new FBeacon(cell(r, "BENUTZER"), load(a), 1 + Math.log10(1 + megabytes(r)));
                b.setRhythm(a == CockpitSection.Access.FOREVER ? FBeaconRhythm.STEADY : a == CockpitSection.Access.FINE ? FBeaconRhythm.ISO
                        : a == CockpitSection.Access.SOON ? FBeaconRhythm.QUICK : FBeaconRhythm.OFF);
                b.setStatus(a == CockpitSection.Access.SOON ? FBeaconStatus.WARNING : a.ordinal() > CockpitSection.Access.SOON.ordinal()
                        ? FBeaconStatus.OUTAGE : FBeaconStatus.OPERATIONAL);
                b.setInfo(cell(r, "BENUTZER") + ": " + sentence(a, cell(r, "ABLAUF"), cell(r, "TAGE")) + ", " + fmt(megabytes(r)) + " MB");
                m.add(b);
            }
            m.layoutBay(ARC);
            for (int i = 0; i < m.getBeaconCount(); i++) {
                // abwechselnd niedrig und hoch: So stehen auch lange Namen nebeneinander nicht übereinander
                m.getBeacon(i).setHeight(i % 2 == 0 ? 0.8f : 1.12f);
            }
            m.fireDataChanged();
            boolean fewer = m.getBeaconCount() < coast.getModel().getBeaconCount();
            coast.setModel(m);
            frame();
            if (fewer) {
                // sonst zeichnet Swing bis zum nächsten Takt die alten Türme, für die es keine Strahlen mehr gibt
                coast.renderNow();
            }
            String info = rows.size() + " Benutzer" + (rows.size() > beaconRows.size() ? " (" + beaconRows.size() + " im Bild)" : "")
                    + " · " + soon + " bald fällig · " + out + " abgelaufen oder gesperrt";
            legend.set(info, FBeaconStatus.OPERATIONAL.getColor(), "gültig (F: ohne Ablauf)", FBeaconStatus.WARNING.getColor(),
                    "läuft in " + CockpitSection.WARN_DAYS + " Tagen ab", FBeaconStatus.OUTAGE.getColor(), "abgelaufen oder gesperrt");
            showBody();
        }

        private int rank(int row) {
            CockpitSection.Access a = access(row);
            return a == CockpitSection.Access.SOON ? 2 : a.ordinal() > CockpitSection.Access.SOON.ordinal() ? 1 : 0;
        }

        private static float load(CockpitSection.Access a) {
            return a == CockpitSection.Access.SOON ? 1f : a == CockpitSection.Access.FINE ? 0.35f : 0f;
        }

        static String sentence(CockpitSection.Access a, String date, String days) {
            switch (a) {
                case LOCKED:
                    return "gesperrt";
                case EXPIRED:
                    return "Passwort abgelaufen" + (date == null ? "" : " am " + date);
                case FOREVER:
                    return "Passwort läuft nicht ab";
                default:
                    return "Passwort läuft in " + days + " Tagen ab, am " + date;
            }
        }

        @Override
        public void selectRow(int row) {
            coast.setSelectedIndex(beaconRows.indexOf(row));
        }

        @Override
        public void applyTheme() {
            super.applyTheme();
            legend.repaint();
            coast.repaint();
        }

        @Override
        public String describe() {
            if (getNote() != null) {
                return getNote();
            }
            return "Leuchtfeuer: " + beaconRows.size() + " von " + rows.size() + " Benutzern, " + soon + " bald fällig, " + out
                    + " abgelaufen oder gesperrt";
        }
    }
}
