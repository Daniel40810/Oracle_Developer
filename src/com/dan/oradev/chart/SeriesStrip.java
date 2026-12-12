package com.dan.oradev.chart;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;

/**
 * Die Reihenliste unter dem Diagramm, das Gegenstück zur Ebenenliste der
 * Karte: ein Plättchen je Zahlenspalte des Ergebnisses. Die gezeigten tragen
 * die Farbe ihrer Reihe; ein Klick nimmt eine Spalte dazu oder heraus.
 */
public final class SeriesStrip extends JComponent {

    /** Wird gerufen, wenn der Benutzer die Auswahl der Zahlenspalten ändert. */
    public interface Listener {
        void valuesChanged(int[] columns);
    }

    private static final long serialVersionUID = 1L;
    private static final int ROW = 26;

    private final List<Integer> columns = new ArrayList<Integer>();
    private final List<String> names = new ArrayList<String>();
    private final List<Rectangle> bounds = new ArrayList<Rectangle>();
    private int[] active = new int[0];
    private int max = 4;
    private String hint = "";
    private int rows = 1;
    private transient Listener listener;
    private final transient FTheme.ThemeListener themeListener = theme -> repaint();

    public SeriesStrip() {
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                for (int i = 0; i < bounds.size(); i++) {
                    if (bounds.get(i).contains(e.getPoint())) {
                        toggle(columns.get(i));
                        return;
                    }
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

    public void setListener(Listener listener) { this.listener = listener; }

    /**
     * @param columns die Zahlenspalten des Ergebnisses (Index und Name)
     * @param active  die gezeigten, in der Reihenfolge ihrer Reihen
     * @param max     so viele zeigt die Art des Diagramms höchstens
     * @param hint    Text, wenn keine Spalte gezeigt wird
     */
    public void setColumns(List<Integer> columns, List<String> names, int[] active, int max, String hint) {
        this.columns.clear();
        this.columns.addAll(columns);
        this.names.clear();
        this.names.addAll(names);
        this.active = active.clone();
        this.max = Math.max(1, max);
        this.hint = hint == null ? "" : hint;
        revalidate();
        repaint();
    }

    public int[] getActive() { return active.clone(); }

    public int getColumnCount() { return columns.size(); }

    /** Derselbe Weg wie ein Klick auf das Plättchen dieser Spalte. */
    public void toggle(int column) {
        List<Integer> next = new ArrayList<Integer>();
        boolean was = false;
        for (int a : active) {
            if (a == column) {
                was = true;
            } else {
                next.add(Integer.valueOf(a));
            }
        }
        if (!was) {
            if (max == 1) {
                next.clear();
            }
            next.add(Integer.valueOf(column));
            // eine Spalte zu viel: die älteste macht Platz
            while (next.size() > max) {
                next.remove(0);
            }
        }
        int[] out = new int[next.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = next.get(i);
        }
        active = out;
        repaint();
        if (listener != null) {
            listener.valuesChanged(out.clone());
        }
    }

    private int indexOfActive(int column) {
        for (int i = 0; i < active.length; i++) {
            if (active[i] == column) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(300, rows * ROW + 6);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            g2.setColor(OraLook.surface());
            g2.fillRect(0, 0, w, getHeight());
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            FontMetrics fm = g2.getFontMetrics();
            bounds.clear();
            int x = 10;
            int y = 3;
            int usedRows = 1;
            for (int i = 0; i < columns.size(); i++) {
                int pw = fm.stringWidth(names.get(i)) + 34;
                if (x + pw > w - 6 && x > 10) {
                    x = 10;
                    y += ROW;
                    usedRows++;
                }
                int slot = indexOfActive(columns.get(i));
                Color c = slot >= 0 ? ChartColors.series(slot) : OraLook.muted();
                int h = ROW - 6;
                if (slot >= 0) {
                    g2.setColor(FColors.withAlpha(c, 46));
                    g2.fillRoundRect(x, y, pw, h, h, h);
                    g2.setColor(FColors.withAlpha(c, 200));
                    g2.drawRoundRect(x, y, pw, h, h, h);
                    g2.setColor(c);
                    g2.fillOval(x + 8, y + h / 2 - 4, 9, 9);
                } else {
                    g2.setColor(FColors.withAlpha(c, 110));
                    g2.drawRoundRect(x, y, pw, h, h, h);
                    g2.drawOval(x + 8, y + h / 2 - 4, 8, 8);
                }
                g2.setColor(slot >= 0 ? OraLook.text() : OraLook.muted());
                g2.drawString(names.get(i), x + 23, y + (h + fm.getAscent() - fm.getDescent()) / 2);
                bounds.add(new Rectangle(x, y, pw, h));
                x += pw + 6;
            }
            if (active.length == 0 && !hint.isEmpty()) {
                int hw = fm.stringWidth(hint);
                if (x + hw + 16 > w && x > 10) {
                    x = 10;
                    y += ROW;
                    usedRows++;
                }
                g2.setColor(OraLook.muted());
                g2.drawString(hint, x + 6, y + (ROW - 6 + fm.getAscent() - fm.getDescent()) / 2);
            }
            if (usedRows != rows) {
                rows = usedRows;
                revalidate();
            }
        } finally {
            g2.dispose();
        }
    }
}
