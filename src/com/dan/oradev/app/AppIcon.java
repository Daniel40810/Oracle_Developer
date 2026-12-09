package com.dan.oradev.app;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Das Programmsymbol: dunkle Kachel mit Goldkante, darauf flach gemalt die
 * Datenbank und in Gold die Zeichen der beiden anderen Sprachen des
 * Programms. Dieselbe Machart wie die Symbole der übrigen Programme
 * (nachtblauer Grund, Goldband mit Verlauf, wenige flache Farben).
 *
 * <p>Gemalt statt als Bilddatei, damit Fenster, Taskleiste und die
 * {@code .ico} für {@code OracleDeveloper.exe} aus einer Quelle kommen.</p>
 */
public final class AppIcon {

    /** Die Entwürfe; {@link #DEFAULT} legt fest, welcher gilt. */
    public enum Style {
        /** Türkise Datenbank, goldene Ortsmarke (Spatial) und goldene Eingabeaufforderung (PowerShell). */
        DREIKLANG,
        /** Rote Datenbank über goldenen Wellen, goldene Ortsmarke. */
        KUESTE,
        /** Nur die Datenbank, Scheiben von Türkis nach Weinrot, goldene Ringe. */
        SCHLICHT
    }

    /**
     * Der Entwurf für Fenster, Taskleiste und .exe. Zum Wechseln hier einen
     * anderen eintragen und {@code AppIconExport} laufen lassen: Das schreibt
     * {@code packaging/OracleDeveloper.ico} neu, aus der das Ant-Ziel
     * {@code exe} das Symbol der .exe nimmt.
     */
    public static final Style DEFAULT = Style.KUESTE;

    private static final Color NIGHT_TOP = new Color(0x22344B);
    private static final Color NIGHT_BOTTOM = new Color(0x0E1723);
    private static final Color GOLD_LIGHT = new Color(0xF1D58A);
    private static final Color GOLD_DARK = new Color(0xA8772A);
    private static final Color GOLD = new Color(0xDDB45C);

    private AppIcon() { }

    /** Das Symbol in den Größen, die Fenster und Taskleiste brauchen. */
    public static List<BufferedImage> images() {
        List<BufferedImage> out = new ArrayList<BufferedImage>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            out.add(paint(size, DEFAULT));
        }
        return out;
    }

    public static BufferedImage paint(int size) {
        return paint(size, DEFAULT);
    }

    public static BufferedImage paint(int size, Style style) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        float d = size;
        boolean small = size <= 32;

        // Kachel
        float arc = d * 0.40f;
        Shape tile = new RoundRectangle2D.Float(0, 0, d, d, arc, arc);
        g.setPaint(new GradientPaint(0, 0, NIGHT_TOP, 0, d, NIGHT_BOTTOM));
        g.fill(tile);

        // Goldkante: ein Band mit Verlauf, etwas eingerückt
        float inset = small ? Math.max(1f, d * 0.055f) : d * 0.045f;
        float band = small ? Math.max(1f, d * 0.06f) : d * 0.024f;
        float innerArc = arc - 2 * inset * 0.9f;
        g.setPaint(new GradientPaint(0, 0, GOLD_LIGHT, d, d, GOLD_DARK));
        g.setStroke(new BasicStroke(band));
        g.draw(new RoundRectangle2D.Float(inset, inset, d - 2 * inset, d - 2 * inset, innerArc, innerArc));

        // Datenbank: drei Scheiben
        float w = d * (small ? 0.52f : style == Style.SCHLICHT ? 0.50f : 0.44f);
        float ry = w * 0.17f;
        float disc = d * (small ? 0.135f : style == Style.SCHLICHT ? 0.135f : 0.105f);
        float cx = d * 0.5f;
        float top;
        if (small || style == Style.SCHLICHT) {
            top = (d - (3 * disc + 2 * ry)) / 2f + ry;
        } else {
            top = d * (style == Style.KUESTE ? 0.275f : 0.265f);
        }
        Color[] side;
        Color lid;
        if (style == Style.KUESTE) {
            side = new Color[] {new Color(0xB8323A), new Color(0xA32930), new Color(0x8E2128)};
            lid = new Color(0xDB5A55);
        } else if (style == Style.SCHLICHT) {
            side = new Color[] {new Color(0x1FA39E), new Color(0x5B6F86), new Color(0x9B2A3D)};
            lid = new Color(0x56D6CC);
        } else {
            side = new Color[] {new Color(0x239C98), new Color(0x1C8683), new Color(0x16706E)};
            lid = new Color(0x56D6CC);
        }
        float gap = small ? 0f : d * 0.014f;
        for (int i = 2; i >= 0; i--) {
            float y0 = top + i * disc;
            Area body = new Area(new Rectangle2D.Float(cx - w / 2, y0, w, disc - gap));
            body.add(new Area(new Ellipse2D.Float(cx - w / 2, y0 + disc - gap - ry, w, 2 * ry)));
            if (i > 0) {
                // Die Scheibe darüber schneidet ihre Unterkante als Bogen aus: so entsteht die Fuge
                body.subtract(new Area(new Ellipse2D.Float(cx - w / 2 - 1, y0 - ry - gap * 0.2f, w + 2, 2 * ry)));
            }
            g.setColor(side[i]);
            g.fill(body);
            if (style == Style.SCHLICHT && !small && i < 2) {
                // goldener Ring in der Fuge
                g.setPaint(new GradientPaint(cx - w / 2, 0, GOLD_LIGHT, cx + w / 2, 0, GOLD_DARK));
                g.setStroke(new BasicStroke(d * 0.012f));
                Shape clip = g.getClip();
                g.clip(new Rectangle2D.Float(0, y0 + disc - gap, d, ry + d * 0.02f));
                g.draw(new Ellipse2D.Float(cx - w / 2, y0 + disc - gap * 0.5f - ry, w, 2 * ry));
                g.setClip(clip);
            }
        }
        g.setColor(lid);
        g.fill(new Ellipse2D.Float(cx - w / 2, top - ry, w, 2 * ry));

        if (!small && style != Style.SCHLICHT) {
            pin(g, d, d * 0.775f, d * 0.235f);
            if (style == Style.DREIKLANG) {
                prompt(g, d);
            } else {
                waves(g, d);
            }
        }
        g.dispose();
        return img;
    }

    /** Ortsmarke in Gold, oben rechts. */
    private static void pin(Graphics2D g, float d, float cx, float cy) {
        float r = d * 0.062f;
        Path2D drop = new Path2D.Float();
        drop.moveTo(cx - r * 0.86f, cy + r * 0.5f);
        drop.lineTo(cx, cy + r * 2.25f);
        drop.lineTo(cx + r * 0.86f, cy + r * 0.5f);
        drop.closePath();
        Area a = new Area(drop);
        a.add(new Area(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r)));
        a.subtract(new Area(new Ellipse2D.Float(cx - r * 0.4f, cy - r * 0.4f, r * 0.8f, r * 0.8f)));
        g.setPaint(new GradientPaint(cx - r, cy - r, GOLD_LIGHT, cx + r, cy + 2 * r, GOLD_DARK));
        g.fill(a);
    }

    /** Eingabeaufforderung in Gold unter der Datenbank: Winkel und Unterstrich. */
    private static void prompt(Graphics2D g, float d) {
        g.setPaint(new GradientPaint(d * 0.3f, 0, GOLD_LIGHT, d * 0.7f, 0, GOLD_DARK));
        g.setStroke(new BasicStroke(d * 0.034f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        float y = d * 0.805f;
        float h = d * 0.052f;
        Path2D chevron = new Path2D.Float();
        chevron.moveTo(d * 0.335f, y - h);
        chevron.lineTo(d * 0.415f, y);
        chevron.lineTo(d * 0.335f, y + h);
        g.draw(chevron);
        Path2D line = new Path2D.Float();
        line.moveTo(d * 0.485f, y + h);
        line.lineTo(d * 0.665f, y + h);
        g.draw(line);
    }

    /** Zwei goldene Wellen am unteren Rand. */
    private static void waves(Graphics2D g, float d) {
        g.setColor(GOLD);
        g.setStroke(new BasicStroke(d * 0.03f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int k = 0; k < 2; k++) {
            float y = d * (0.775f + k * 0.075f);
            float x0 = d * 0.15f;
            float x1 = d * 0.85f;
            Path2D wave = new Path2D.Float();
            int steps = 48;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float x = x0 + (x1 - x0) * t;
                float yy = y + (float) Math.sin(t * Math.PI * 5 + k * 0.9) * d * 0.016f;
                if (i == 0) {
                    wave.moveTo(x, yy);
                } else {
                    wave.lineTo(x, yy);
                }
            }
            g.draw(wave);
        }
    }
}
