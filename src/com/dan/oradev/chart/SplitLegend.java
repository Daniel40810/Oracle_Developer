package com.dan.oradev.chart;

import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

import javax.swing.JComponent;

/**
 * Legende der Reihen, die durch „Aufteilen" entstanden sind: der Name der
 * aufteilenden Spalte, dahinter je Reihe ein Farbpunkt mit ihrem Wert. Die
 * Reihenliste darunter zeigt weiter die Zahlenspalte, mit der gerechnet wird.
 */
public final class SplitLegend extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final int ROW = 20;

    private String title = "";
    private String[] names = new String[0];
    private int rows = 1;
    private final transient FTheme.ThemeListener themeListener = theme -> repaint();

    public SplitLegend() {
        setVisible(false);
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

    /**
     * @param title Name der aufteilenden Spalte
     * @param names die Reihen in der Reihenfolge ihrer Farben; leer oder {@code null} blendet die Legende aus
     */
    public void setItems(String title, String[] names) {
        this.title = title == null ? "" : title;
        this.names = names == null ? new String[0] : names.clone();
        setVisible(this.names.length > 0);
        revalidate();
        repaint();
    }

    public String getTitle() { return title; }

    public String[] getNames() { return names.clone(); }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(300, rows * ROW + 4);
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
            int x = 12;
            int y = 2;
            int used = 1;
            int base = (ROW + fm.getAscent() - fm.getDescent()) / 2;
            g2.setColor(OraLook.muted());
            g2.drawString(title, x, y + base);
            x += fm.stringWidth(title) + 12;
            for (int i = 0; i < names.length; i++) {
                int pw = fm.stringWidth(names[i]) + 16;
                if (x + pw > w - 6 && x > 12) {
                    x = 12;
                    y += ROW;
                    used++;
                }
                g2.setColor(ChartColors.series(i));
                g2.fillOval(x, y + ROW / 2 - 4, 8, 8);
                g2.setColor(OraLook.text());
                g2.drawString(names[i], x + 12, y + base);
                x += pw + 10;
            }
            if (used != rows) {
                // die Höhe hängt an der Breite: beim nächsten Durchgang passt sie
                rows = used;
                revalidate();
            }
        } finally {
            g2.dispose();
        }
    }
}
