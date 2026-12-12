package com.dan.oradev.profile;

import com.dan.fbuoyfield.DefaultFBuoyFieldModel;
import com.dan.fbuoyfield.FBuoy;
import com.dan.fbuoyfield.FBuoyField;
import com.dan.fbuoyfield.FBuoyFieldListener;
import com.dan.fbuoyfield.FBuoyRhythm;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Das Bild des Schema-Profils: je Tabelle eine Boje. Tiefgang = Zeilen
 * (logarithmisch), Farbe = Anteil leerer Zellen in Stufen, Licht = Zustand der
 * Statistik (ständig an: aktuell, Blitz: veraltet, dunkel: keine). Darüber
 * eine Legende. Hat das Schema mehr als {@link #MAX_BUOYS} Tabellen, schwimmen
 * die mit veralteter oder fehlender Statistik und danach die größten.
 */
public final class SchemaBuoys extends JPanel {

    /** Was ein Klick ins Bild auslöst. */
    public interface Pick {
        void picked(SchemaProfile.Table table);

        void cleared();
    }

    private static final long serialVersionUID = 1L;

    /** Höchstens so viele Bojen; das Feld rechnet jedes Bild auf dem Prozessor. */
    public static final int MAX_BUOYS = 36;

    /** Bilder je Sekunde: genug für Wellen und Blinkkennung, schont den Prozessor. */
    public static final int FRAME_RATE = 24;

    private static final DecimalFormat ONE = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.GERMANY));

    private final FBuoyField field = new FBuoyField();
    private final Legend legend = new Legend();
    private final transient List<SchemaProfile.Table> shown = new ArrayList<SchemaProfile.Table>();
    private transient SchemaProfile profile;
    private transient Pick pick;

    public SchemaBuoys() {
        super(new BorderLayout());
        field.setLogScale(true);
        field.setFrameRate(FRAME_RATE);
        field.setYaw(0f);
        field.setPitch(15f);
        field.setDistance(12f);
        field.setSunAzimuth(180f);
        field.setBuoyScale(0.42f);
        field.addFBuoyFieldListener(new FBuoyFieldListener() {
            @Override
            public void fieldRendered(int triangleCount, long renderMillis) { }

            @Override
            public void buoySelected(int index, FBuoy buoy) {
                if (pick != null && index >= 0 && index < shown.size()) {
                    pick.picked(shown.get(index));
                }
            }

            @Override
            public void buoyHovered(int index, FBuoy buoy) { }

            @Override
            public void selectionCleared() {
                if (pick != null) {
                    pick.cleared();
                }
            }
        });
        add(legend, BorderLayout.NORTH);
        add(field, BorderLayout.CENTER);
        applyTheme();
    }

    public FBuoyField getField() { return field; }

    /** Die Tabellen, die im Bild schwimmen, in der Reihenfolge der Bojen. */
    public List<SchemaProfile.Table> getShown() {
        return Collections.unmodifiableList(shown);
    }

    /** Der Satz rechts in der Legende (etwa „36 von 120 Tabellen im Bild"). */
    public String getLegendInfo() {
        return legend.info;
    }

    public void setPick(Pick pick) {
        this.pick = pick;
    }

    /** Die Farbe einer Stufe des NULL-Anteils. */
    public static Color colorOf(SchemaProfile.NullLevel level) {
        switch (level) {
            case KAUM:
                return OraLook.primary();
            case TEILS:
                return OraLook.warn();
            case VIEL:
                return OraLook.error();
            default:
                return FColors.blend(OraLook.muted(), OraLook.bg(), 0.25f);
        }
    }

    /** Die Blinkkennung eines Zustands der Statistik. */
    public static FBuoyRhythm rhythmOf(SchemaProfile.State state) {
        switch (state) {
            case AKTUELL:
                return FBuoyRhythm.STEADY;
            case VERALTET:
                return FBuoyRhythm.FLASH;
            default:
                return FBuoyRhythm.OFF;
        }
    }

    /**
     * Welche Tabellen schwimmen: alle, wenn es höchstens {@link #MAX_BUOYS}
     * sind; sonst zuerst die mit veralteter oder fehlender Statistik, dann die
     * größten – jeweils in der Reihenfolge der Liste.
     */
    public static List<SchemaProfile.Table> choose(List<SchemaProfile.Table> all) {
        if (all.size() <= MAX_BUOYS) {
            return new ArrayList<SchemaProfile.Table>(all);
        }
        List<SchemaProfile.Table> order = new ArrayList<SchemaProfile.Table>(all);
        Collections.sort(order, new Comparator<SchemaProfile.Table>() {
            @Override
            public int compare(SchemaProfile.Table a, SchemaProfile.Table b) {
                if (a.needsStatistics() != b.needsStatistics()) {
                    return a.needsStatistics() ? -1 : 1;
                }
                long ra = a.getRows() == null ? -1 : a.getRows();
                long rb = b.getRows() == null ? -1 : b.getRows();
                return Long.compare(rb, ra);
            }
        });
        final List<SchemaProfile.Table> keep = order.subList(0, MAX_BUOYS);
        List<SchemaProfile.Table> out = new ArrayList<SchemaProfile.Table>();
        for (SchemaProfile.Table t : all) {
            if (keep.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static float jitter(String name, int salt) {
        int h = (name + "#" + salt).hashCode();
        return ((h & 0xFFFF) / 65535f - 0.5f) * 0.3f;
    }

    /** Zeigt ein Schema; {@code null} leert das Bild. */
    public void show(SchemaProfile p) {
        this.profile = p;
        shown.clear();
        DefaultFBuoyFieldModel m = new DefaultFBuoyFieldModel();
        m.setValueUnit("Zeilen");
        if (p != null) {
            shown.addAll(choose(p.getTables()));
        }
        int n = shown.size();
        int cols = Math.max(1, Math.min(n, (int) Math.ceil(Math.sqrt(n * 2.6))));
        int rows = Math.max(1, (int) Math.ceil(n / (double) cols));
        float half = Math.min(8.5f, 1.5f * cols);
        // wenige Bojen: die Kamera rückt näher heran
        field.setDistance(rows <= 2 ? 9.5f : rows <= 3 ? 11f : 12.5f);
        // wenige Reihen dicht beieinander, viele bis weit nach hinten
        float depth = Math.min(8f, 2.6f * (rows - 1));
        float back = 1.6f - depth * 0.5f;
        float front = 1.6f + depth * 0.5f;
        for (int i = 0; i < n; i++) {
            SchemaProfile.Table t = shown.get(i);
            int r = i / cols;
            int c = i % cols;
            int inRow = r == rows - 1 ? n - r * cols : cols;
            float step = 2 * half / cols;
            float x0 = -step * (inRow - 1) / 2f + ((r % 2 == 1 && inRow == cols) ? step * 0.25f : 0f);
            float x = x0 + c * step + jitter(t.getName(), 1) * step;
            float z = rows == 1 ? back : back + (front - back) * r / (rows - 1) + jitter(t.getName(), 2);
            FBuoy b = new FBuoy(x, z, t.getRows() == null ? Double.NaN : t.getRows(), t.getName(),
                    t.getNullLevel().getLabel(), rhythmOf(t.getState()));
            b.setColor(colorOf(t.getNullLevel()));
            b.setInfo(info(t));
            b.setUserObject(t);
            m.add(b);
        }
        field.setModel(m);
        int all = p == null ? 0 : p.getTables().size();
        legend.info = all == 0 ? "" : n < all ? n + " von " + all + " Tabellen im Bild" : n == 1 ? "1 Tabelle" : n + " Tabellen";
        legend.repaint();
    }

    /** Der Zusatz im Glas-Popup einer Boje. */
    static String info(SchemaProfile.Table t) {
        StringBuilder sb = new StringBuilder("Statistik: ").append(t.stateText());
        if (t.getMeanNull() != null) {
            sb.append(" · leere Zellen ").append(one(t.getMeanNull())).append(" %");
        }
        if (t.getAllNull() > 0) {
            sb.append(" · ").append(t.getAllNull()).append(t.getAllNull() == 1 ? " Spalte" : " Spalten").append(" ganz NULL");
        }
        return sb.toString();
    }

    static String one(double v) {
        synchronized (ONE) {
            return ONE.format(v);
        }
    }

    /** Wählt die Boje einer Tabelle; {@code false}, wenn sie nicht im Bild schwimmt. */
    public boolean select(SchemaProfile.Table t) {
        int i = t == null ? -1 : shown.indexOf(t);
        field.setSelectedIndex(i);
        return i >= 0;
    }

    public void applyTheme() {
        setBackground(OraLook.bg());
        legend.repaint();
        if (profile != null) {
            int sel = field.getSelectedIndex();
            SchemaProfile.Table t = sel >= 0 && sel < shown.size() ? shown.get(sel) : null;
            show(profile);
            select(t);
        }
    }

    /** Die Legende über dem Feld: Farben der Stufen, Licht, Tiefgang; rechts, wie viele schwimmen. */
    private static final class Legend extends JComponent {
        private static final long serialVersionUID = 1L;
        String info = "";

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(300, 26);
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
                for (SchemaProfile.NullLevel l : SchemaProfile.NullLevel.values()) {
                    Color c = colorOf(l);
                    g2.setColor(FColors.withAlpha(c, 70));
                    g2.fill(new Ellipse2D.Double(x - 2, getHeight() / 2.0 - 6, 12, 12));
                    g2.setColor(c);
                    g2.fill(new Ellipse2D.Double(x + 1, getHeight() / 2.0 - 3, 6, 6));
                    String s = l.getRange();
                    g2.setColor(OraLook.muted());
                    g2.drawString(s, x + 14, y);
                    x += 14 + fm.stringWidth(s) + 16;
                }
                String light = "Licht: an = Statistik aktuell · Blitz = veraltet · aus = keine    Tiefgang = Zeilen";
                g2.setColor(FColors.withAlpha(OraLook.muted(), 200));
                g2.drawString(light, x + 6, y);
                if (!info.isEmpty()) {
                    int w = fm.stringWidth(info);
                    int ix = getWidth() - w - 12;
                    if (ix > x + 6 + fm.stringWidth(light) + 12) {
                        g2.setColor(OraLook.text());
                        g2.drawString(info, ix, y);
                    }
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
