package com.dan.oradev.space;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.JComponent;

/**
 * Eine Datei von vorn bis hinten: wo etwas liegt, was frei ist und bleibt, und welches Ende wegfällt. Je dichter belegt ein
 * Abschnitt ist, desto kräftiger seine Farbe.
 */
final class FileStrip extends JComponent {

    private static final long serialVersionUID = 1L;

    private static final Color SEA = new Color(0x14A79F);
    private static final Color GOLD = new Color(0xE3B34C);
    private static final int BAR = 26;

    private final transient SpaceMap.Strip strip;
    private double gain;

    FileStrip(SpaceMap.Strip strip) {
        this.strip = strip;
        setPreferredSize(new Dimension(400, BAR + 26));
        setMinimumSize(new Dimension(200, BAR + 26));
    }

    /** @param gain so viele MB fallen am Ende weg */
    void set(double gain) {
        this.gain = gain;
        setToolTipText(describe());
        repaint();
    }

    private double inner() {
        return Math.max(0, strip.file.mb - strip.usedMb - gain);
    }

    /** Das Bild in Worten. */
    String describe() {
        return strip.file.leaf() + ": belegt " + Drive.size(strip.usedMb) + ", frei und bleibt " + Drive.size(inner()) + ", wird frei " + Drive.size(gain);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        FTheme th = FTheme.getInstance();
        double w = getWidth() - 2;
        Shape box = new RoundRectangle2D.Double(1, 1, w, BAR - 2, 10, 10);
        g.setPaint(new GradientPaint(0, 0, FColors.blend(th.getBackground(), th.getText(), 0.10f), 0, BAR, FColors.blend(th.getBackground(), th.getText(), 0.03f)));
        g.fill(box);
        Shape clip = g.getClip();
        g.clip(box);
        double step = w / SpaceMap.BINS;
        for (int i = 0; i < SpaceMap.BINS; i++) {
            bin(g, 1 + i * step, step, SEA, strip.used[i]);
        }
        if (gain > 0) {
            double x = 1 + w * (1 - gain / strip.file.mb);
            g.setColor(new Color(GOLD.getRed(), GOLD.getGreen(), GOLD.getBlue(), 60));
            g.fill(new Rectangle2D.Double(x, 0, w - x + 2, BAR));
            g.setColor(new Color(GOLD.getRed(), GOLD.getGreen(), GOLD.getBlue(), 190));
            g.setStroke(new BasicStroke(1.4f));
            Shape before = g.getClip();
            g.clip(new Rectangle2D.Double(x, 0, w - x + 2, BAR));
            for (double k = x - BAR; k < w + BAR; k += 7) {
                g.draw(new Line2D.Double(k, BAR, k + BAR, 0));
            }
            g.setClip(before);
            g.setStroke(new BasicStroke(2f));
            g.draw(new Line2D.Double(x, 0, x, BAR));
        }
        g.setClip(clip);
        g.setStroke(new BasicStroke(1.4f));
        g.setColor(new Color(140, 200, 255, 150));
        g.draw(box);

        g.setFont(th.getFont(FFontRole.CAPTION));
        int x = legend(g, 2, SEA, "belegt " + Drive.size(strip.usedMb));
        x = legend(g, x, null, "frei, bleibt " + Drive.size(inner()));
        if (gain > 0) {
            legend(g, x, GOLD, "geht zurück " + Drive.size(gain));
        }
        g.dispose();
    }

    private static void bin(Graphics2D g, double x, double w, Color c, double part) {
        if (part > 0.001) {
            // auch ein kleines Stück bleibt zu sehen
            int alpha = (int) Math.round(70 + 185 * Math.min(1, part));
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
            g.fill(new Rectangle2D.Double(x, 0, w + 0.35, BAR));
        }
    }

    private static int legend(Graphics2D g, int x, Color c, String text) {
        FTheme th = FTheme.getInstance();
        FontMetrics fm = g.getFontMetrics();
        int y = BAR + 6;
        Shape box = new RoundRectangle2D.Double(x, y + 2, 12, 12, 4, 4);
        g.setColor(c == null ? FColors.blend(th.getBackground(), th.getText(), 0.10f) : c);
        g.fill(box);
        g.setStroke(new BasicStroke(1f));
        g.setColor(c == null ? new Color(140, 200, 255, 150) : c);
        g.draw(box);
        g.setColor(th.getTextMuted());
        g.drawString(text, x + 18, y + 2 + (12 + fm.getAscent() - fm.getDescent()) / 2);
        return x + 18 + fm.stringWidth(text) + 20;
    }
}
