package com.dan.oradev.meta;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;

/**
 * Schmale Umschaltleiste für die Abschnitte einer Objektansicht (Spalten,
 * Daten, DDL …). Rechts daneben steht ein Hinweistext.
 */
public class PillBar extends JComponent {

    /** Wird gerufen, wenn ein anderer Abschnitt gewählt wird. */
    public interface Listener {
        void selected(int index);
    }

    private static final long serialVersionUID = 1L;

    private final List<String> labels = new ArrayList<String>();
    private final List<int[]> bounds = new ArrayList<int[]>();
    private int selected;
    private boolean wrap;
    private int rowsShown = 1;
    private static final int ROW_PITCH = 27;
    private String info = "";
    private boolean infoIsError;
    private transient Listener listener;
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            repaint();
        }
    };

    public PillBar() {
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                for (int i = 0; i < bounds.size(); i++) {
                    int[] b = bounds.get(i);
                    if (e.getX() >= b[0] && e.getX() <= b[1] && e.getY() >= b[2] && e.getY() <= b[3]) {
                        select(i);
                        return;
                    }
                }
            }
        });
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                // mit einer anderen Breite kann die Zahl der Zeilen wechseln
                if (wrap && rows(getWidth()) != rowsShown) {
                    revalidate();
                }
            }
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    public void addPill(String label) {
        labels.add(label);
        repaint();
    }

    public int getPillCount() { return labels.size(); }
    public String getLabel(int index) { return labels.get(index); }
    public int getSelected() { return selected; }
    public void setListener(Listener listener) { this.listener = listener; }

    /** Wählt einen Abschnitt und meldet es. */
    public void select(int index) {
        if (index < 0 || index >= labels.size() || index == selected) {
            return;
        }
        selected = index;
        repaint();
        if (listener != null) {
            listener.selected(index);
        }
    }

    /** Hinweis rechts in der Leiste. */
    public void setInfo(String text, boolean error) {
        info = text == null ? "" : text;
        infoIsError = error;
        repaint();
    }

    /**
     * So viel vom Hinweis, wie in {@code room} Pixel passt: Erst fallen die hinteren Teile nach „ · “ weg, dann kürzt sich der
     * erste. Das Wichtigste gehört deshalb nach vorn.
     */
    static String fitting(String info, FontMetrics fm, int room) {
        String s = info;
        while (fm.stringWidth(s) > room) {
            int cut = s.lastIndexOf(" · ");
            if (cut > 0) {
                s = s.substring(0, cut);
            } else {
                int n = s.endsWith("…") ? s.length() - 2 : s.length() - 1;
                if (n < 12) {
                    return "";
                }
                s = s.substring(0, n).trim() + "…";
            }
        }
        return s;
    }

    /** Was vom Hinweis bei dieser Breite zu sehen ist (für Tests). */
    public String getShownInfo() {
        FontMetrics fm = getFontMetrics(OraLook.font(FFontRole.CAPTION));
        int[] last = bounds.isEmpty() ? new int[] {0, 2} : bounds.get(bounds.size() - 1);
        return fitting(info, fm, getWidth() - 12 - (last[1] + 6) - 10);
    }

    public String getInfo() { return info; }
    public boolean isInfoError() { return infoIsError; }

    /**
     * {@code true}: Passen die Abschnitte nicht in eine Zeile, brechen sie um
     * und die Leiste wird höher. Vorgabe: eine Zeile, was nicht passt, fällt weg.
     */
    public void setWrap(boolean wrap) {
        this.wrap = wrap;
        revalidate();
        repaint();
    }

    public boolean isWrap() { return wrap; }

    /** So viele Zeilen brauchen die Abschnitte bei dieser Breite. */
    private int rows(int width) {
        if (!wrap || width <= 0) {
            return 1;
        }
        FontMetrics fm = getFontMetrics(OraLook.font(FFontRole.CAPTION));
        int rows = 1;
        int x = 8;
        for (int i = 0; i < labels.size(); i++) {
            int pw = fm.stringWidth(labels.get(i)) + 22;
            if (x > 8 && x + pw > width - 6) {
                rows++;
                x = 8;
            }
            x += pw + 6;
        }
        return rows;
    }

    /** Die Fläche eines Abschnitts aus der letzten Zeichnung oder {@code null}. */
    public java.awt.Rectangle getPillBounds(int index) {
        if (index < 0 || index >= bounds.size()) {
            return null;
        }
        int[] b = bounds.get(index);
        return new java.awt.Rectangle(b[0], b[2], b[1] - b[0], b[3] - b[2]);
    }

    @Override
    public Dimension getPreferredSize() {
        int width = getWidth() > 0 ? getWidth() : getParent() != null ? getParent().getWidth() : 0;
        return new Dimension(300, 32 + (rows(width) - 1) * ROW_PITCH);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(OraLook.surface());
            g2.fillRect(0, 0, w, h);
            g2.setColor(OraLook.hairline());
            g2.drawLine(0, h - 1, w, h - 1);
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            FontMetrics fm = g2.getFontMetrics();
            rowsShown = rows(w);
            // die Höhe einer Zeile; umbrochen stehen die Zeilen im festen Abstand untereinander
            int rh = wrap ? 32 : h;
            int base = (rh + fm.getAscent() - fm.getDescent()) / 2;
            bounds.clear();
            int x = 8;
            int top = 0;
            for (int i = 0; i < labels.size(); i++) {
                int pw = fm.stringWidth(labels.get(i)) + 22;
                if (wrap && x > 8 && x + pw > w - 6) {
                    x = 8;
                    top += ROW_PITCH;
                }
                if (i == selected) {
                    g2.setColor(FColors.withAlpha(OraLook.primary(), 60));
                    g2.fillRoundRect(x, top + 5, pw, rh - 11, rh - 11, rh - 11);
                    g2.setColor(OraLook.primary());
                    g2.drawRoundRect(x, top + 5, pw, rh - 11, rh - 11, rh - 11);
                }
                g2.setColor(i == selected ? OraLook.text() : OraLook.muted());
                g2.drawString(labels.get(i), x + 11, top + base);
                bounds.add(new int[] {x, x + pw, wrap ? top + 3 : 0, wrap ? top + rh - 4 : h});
                x += pw + 6;
            }
            if (!info.isEmpty()) {
                g2.setColor(infoIsError ? OraLook.error() : OraLook.muted());
                // umbrochen steht der Hinweis neben der letzten Zeile
                String shown = fitting(info, fm, w - 12 - x - 10);
                if (!shown.isEmpty()) {
                    g2.drawString(shown, w - 12 - fm.stringWidth(shown), top + base);
                }
            }
        } finally {
            g2.dispose();
        }
    }
}
