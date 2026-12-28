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
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.JComponent;
import javax.swing.Timer;

/**
 * Ein Laufwerk als liegendes Glas: was belegt ist, was der neue Tablespace am Anfang nimmt, wie weit er wachsen darf und
 * was dann frei bliebe. Passt er nicht hinein, färbt sich sein Teil rot.
 */
final class DriveGauge extends JComponent {

    private static final long serialVersionUID = 1L;

    /** Fest, nicht aus dem Thema: Dessen Hauptfarbe ist in „Nautik“ selbst golden. */
    private static final Color SEA = new Color(0x14A79F);
    private static final Color GOLD = new Color(0xE3B34C);
    private static final Color RED = new Color(0xE5534B);
    private static final int TUBE = 38;
    /** So breit ist auch ein kleiner Anteil noch zu sehen. */
    private static final int MIN = 3;

    private transient Drive drive;
    private double startMb;
    private double topMb;
    private String startWord = "am Anfang ";
    private String topWord = "höchstens ";
    /** Gezeigte Anteile (belegt, Anfang, Höchstgröße); sie laufen den wahren weich nach. */
    private final double[] shown = new double[3];
    private final Timer timer = new Timer(16, e -> ease());

    DriveGauge() {
        setPreferredSize(new Dimension(400, TUBE + 30));
        setMinimumSize(new Dimension(200, TUBE + 30));
    }

    /** Beschriftung der beiden neuen Anteile, wenn es nicht um einen neuen Tablespace geht. */
    void words(String start, String top) {
        startWord = start;
        topWord = top;
    }

    void set(Drive drive, double startMb, double topMb) {
        boolean first = this.drive == null;
        this.drive = drive;
        this.startMb = startMb;
        this.topMb = topMb;
        setToolTipText(drive == null ? null : describe());
        if (first || !isShowing()) {
            finishAnimation();
        } else {
            timer.start();
        }
    }

    private double[] target() {
        double total = drive == null ? 1 : drive.getTotal() / 1048576.0;
        return drive == null ? new double[3] : new double[] {drive.getUsed() / 1048576.0 / total, startMb / total, topMb / total};
    }

    private void ease() {
        double[] t = target();
        boolean done = true;
        for (int i = 0; i < 3; i++) {
            shown[i] += (t[i] - shown[i]) * 0.22;
            if (Math.abs(t[i] - shown[i]) < 0.0004) {
                shown[i] = t[i];
            } else {
                done = false;
            }
        }
        if (done) {
            timer.stop();
        }
        repaint();
    }

    /** Springt auf den Endstand (auch für Tests und Bilder). */
    void finishAnimation() {
        timer.stop();
        System.arraycopy(target(), 0, shown, 0, 3);
        repaint();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    /** Was dann frei bliebe, in MB; negativ: Es fehlt. */
    double left() {
        return drive == null ? 0 : drive.getFree() / 1048576.0 - topMb;
    }

    /** Das Bild in Worten. */
    String describe() {
        if (drive == null) {
            return "";
        }
        return drive.getName() + " belegt " + Drive.size(drive.getUsed() / 1048576.0) + " von " + Drive.size(drive.getTotal() / 1048576.0) 
                + (startMb > 0 ? ", neu " + Drive.size(startMb) : "") + (topMb > startMb ? ", " + topWord + Drive.size(topMb) : "") + ", dann " + (left() < 0 ? "fehlen " : "frei ") + Drive.size(Math.abs(left()));
    }

    @Override
    protected void paintComponent(Graphics g0) {
        if (drive == null) {
            return;
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        FTheme th = FTheme.getInstance();
        double w = getWidth() - 2;
        Shape tube = new RoundRectangle2D.Double(1, 1, w, TUBE - 2, TUBE - 2, TUBE - 2);
        g.setPaint(new GradientPaint(0, 0, FColors.blend(th.getBackground(), th.getText(), 0.10f), 0, TUBE, FColors.blend(th.getBackground(), th.getText(), 0.03f)));
        g.fill(tube);

        boolean over = left() < 0;
        Color mine = over ? RED : GOLD;
        double used = Math.min(w, shown[0] * w);
        double start = startMb > 0 ? Math.max(MIN, shown[1] * w) : 0;
        double top = Math.max(start, shown[2] * w);
        if (topMb > startMb) {
            top = Math.max(top, start + MIN);
        }
        // läuft es über, rückt der neue Teil so weit nach links, dass er noch zu sehen ist
        double from = 1 + Math.min(used, w - Math.min(top, w * 0.12));
        Shape clip = g.getClip();
        g.clip(tube);
        liquid(g, 1, from - 1, SEA);
        hatch(g, from + start, Math.min(top - start, w - from - start), mine);
        liquid(g, from, start, mine);
        g.setClip(clip);

        // Glanz und Rand
        g.setPaint(new GradientPaint(0, 3, new Color(255, 255, 255, 70), 0, TUBE * 0.45f, new Color(255, 255, 255, 0)));
        g.fill(new RoundRectangle2D.Double(9, 4, w - 16, TUBE * 0.34, TUBE * 0.34, TUBE * 0.34));
        g.setStroke(new BasicStroke(1.6f));
        g.setColor(over ? RED : new Color(140, 200, 255, 150));
        g.draw(tube);

        g.setFont(th.getFont(FFontRole.CAPTION));
        int x = legend(g, 2, SEA, false, "belegt " + Drive.size(drive.getUsed() / 1048576.0));
        x = startMb > 0 ? legend(g, x, mine, false, startWord + Drive.size(startMb)) : x;
        x = topMb > startMb ? legend(g, x, mine, true, topWord + Drive.size(topMb)) : x;
        legend(g, x, null, false, over ? "dafür fehlen " + Drive.size(-left()) : "dann noch frei " + Drive.size(left()));
        g.dispose();
    }

    private static void liquid(Graphics2D g, double x, double w, Color c) {
        if (w > 0) {
            g.setPaint(new GradientPaint(0, 0, FColors.blend(c, Color.WHITE, 0.10f), 0, TUBE, FColors.blend(c, Color.BLACK, 0.45f)));
            g.fill(new Rectangle2D.Double(x, 0, w, TUBE));
        }
    }

    private static void hatch(Graphics2D g, double x, double w, Color c) {
        if (w <= 0) {
            return;
        }
        Shape old = g.getClip();
        g.clip(new Area(new Rectangle2D.Double(x, 0, w, TUBE)));
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 60));
        g.fill(new Rectangle2D.Double(x, 0, w, TUBE));
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 190));
        g.setStroke(new BasicStroke(1.5f));
        for (double i = x - TUBE; i < x + w + TUBE; i += 7) {
            g.draw(new Line2D.Double(i, TUBE, i + TUBE, 0));
        }
        g.setClip(old);
    }

    /** Ein Eintrag der Legende; liefert, wo der nächste beginnt. */
    private int legend(Graphics2D g, int x, Color c, boolean hatched, String text) {
        FTheme th = FTheme.getInstance();
        FontMetrics fm = g.getFontMetrics();
        int y = TUBE + 8;
        Shape box = new RoundRectangle2D.Double(x, y + 2, 12, 12, 4, 4);
        if (c == null) {
            g.setColor(FColors.blend(th.getBackground(), th.getText(), 0.10f));
            g.fill(box);
        } else if (hatched) {
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 70));
            g.fill(box);
        } else {
            g.setColor(c);
            g.fill(box);
        }
        g.setStroke(new BasicStroke(1f));
        g.setColor(c == null ? new Color(140, 200, 255, 150) : c);
        g.draw(box);
        g.setColor(c == RED && hatched || c == null && left() < 0 ? RED : th.getTextMuted());
        g.drawString(text, x + 18, y + 2 + (12 + fm.getAscent() - fm.getDescent()) / 2);
        return x + 18 + fm.stringWidth(text) + 20;
    }
}
