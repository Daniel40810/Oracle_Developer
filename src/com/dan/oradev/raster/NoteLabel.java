package com.dan.oradev.raster;

import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComponent;

/** Ein kurzer Hinweis über mehrere Zeilen; bricht am Wort um, weil der Werkzeugkasten schmal ist. */
public final class NoteLabel extends JComponent {

    private static final long serialVersionUID = 1L;
    private final int lines;
    private String text = "";
    private boolean warning;

    public NoteLabel(int lines) {
        this.lines = lines;
    }

    public void show(String t, boolean warn) {
        text = t == null ? "" : t;
        warning = warn;
        setToolTipText(text.isEmpty() ? null : text);
        repaint();
    }

    public String getText() { return text; }
    boolean isWarning() { return warning; }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(OraLook.font(FFontRole.CAPTION));
        return new Dimension(100, lines * (fm.getHeight() + 1) + 8);
    }

    /** Auch wenn es eng wird, behält der Hinweis seine Zeilen: Ohne das ließe ein GridBagLayout ihn verschwinden. */
    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            Font f = OraLook.font(FFontRole.CAPTION);
            g2.setFont(f);
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(warning ? OraLook.warn() : OraLook.muted());
            int avail = Math.max(40, getWidth() - 20);
            List<String> out = new ArrayList<String>();
            StringBuilder line = new StringBuilder();
            for (String word : text.split(" ")) {
                String next = line.length() == 0 ? word : line + " " + word;
                if (line.length() > 0 && fm.stringWidth(next) > avail && out.size() < lines - 1) {
                    out.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(next);
                }
            }
            String last = line.toString();
            while (last.length() > 2 && fm.stringWidth(last) > avail) {
                last = last.substring(0, last.length() - 2) + "…";
            }
            out.add(last);
            int y = 4 + fm.getAscent();
            for (String l : out) {
                g2.drawString(l, 10, y);
                y += fm.getHeight() + 1;
            }
        } finally {
            g2.dispose();
        }
    }
}
