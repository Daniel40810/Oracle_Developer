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
                    if (e.getX() >= bounds.get(i)[0] && e.getX() <= bounds.get(i)[1]) {
                        select(i);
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

    public String getInfo() { return info; }
    public boolean isInfoError() { return infoIsError; }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(300, 32);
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
            int base = (h + fm.getAscent() - fm.getDescent()) / 2;
            bounds.clear();
            int x = 8;
            for (int i = 0; i < labels.size(); i++) {
                int pw = fm.stringWidth(labels.get(i)) + 22;
                if (i == selected) {
                    g2.setColor(FColors.withAlpha(OraLook.primary(), 60));
                    g2.fillRoundRect(x, 5, pw, h - 11, h - 11, h - 11);
                    g2.setColor(OraLook.primary());
                    g2.drawRoundRect(x, 5, pw, h - 11, h - 11, h - 11);
                }
                g2.setColor(i == selected ? OraLook.text() : OraLook.muted());
                g2.drawString(labels.get(i), x + 11, base);
                bounds.add(new int[] {x, x + pw});
                x += pw + 6;
            }
            if (!info.isEmpty()) {
                g2.setColor(infoIsError ? OraLook.error() : OraLook.muted());
                int iw = fm.stringWidth(info);
                if (w - 12 - iw > x + 10) {
                    g2.drawString(info, w - 12 - iw, base);
                }
            }
        } finally {
            g2.dispose();
        }
    }
}
