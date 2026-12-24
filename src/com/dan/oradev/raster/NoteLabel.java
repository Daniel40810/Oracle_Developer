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
    private boolean strong;

    public NoteLabel(int lines) {
        this.lines = lines;
    }

    /** In der Farbe des Textes statt gedämpft. */
    public NoteLabel strong() {
        strong = true;
        return this;
    }

    public void show(String t, boolean warn) {
        text = t == null ? "" : t;
        warning = warn;
        setToolTipText(text.isEmpty() ? null : text);
        repaint();
    }

    public String getText() { return text; }
    boolean isWarning() { return warning; }

    /** Ob der ganze Text in die Zeilen passt; sonst endet er mit „…“. */
    public boolean fits() {
        FontMetrics fm = getFontMetrics(OraLook.font(FFontRole.CAPTION));
        List<String> out = wrap(fm);
        return fm.stringWidth(out.get(out.size() - 1)) <= avail();
    }

    private int avail() {
        return Math.max(40, getWidth() - 20);
    }

    /** Der Text in höchstens so vielen Zeilen, wie es gibt; was übrig bleibt, steht in der letzten. */
    private List<String> wrap(FontMetrics fm) {
        List<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && fm.stringWidth(next) > avail() && out.size() < lines - 1) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(next);
            }
        }
        out.add(line.toString());
        return out;
    }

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
            g2.setColor(warning ? OraLook.warn() : strong ? OraLook.text() : OraLook.muted());
            List<String> out = wrap(fm);
            String last = out.remove(out.size() - 1);
            while (last.length() > 2 && fm.stringWidth(last) > avail()) {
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
