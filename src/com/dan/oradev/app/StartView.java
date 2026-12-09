package com.dan.oradev.app;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.conn.ConnectionProfile;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.swing.JComponent;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/**
 * Startseite: die gespeicherten Verbindungen als Glaskarten. Ein Klick auf
 * eine Karte verbindet (oder holt die Sitzung nach vorn).
 */
public class StartView extends JComponent implements Scrollable {

    /** Reagiert auf den Klick auf eine Karte. */
    public interface Handler {
        void profileChosen(ConnectionProfile profile);

        void newConnectionRequested();
    }

    private static final long serialVersionUID = 1L;
    private static final int PAD = 36;
    private static final int CARD_W = 264;
    private static final int CARD_H = 92;
    private static final int GAP = 16;
    private static final int TOP = 168;

    private final transient List<ConnectionProfile> profiles = new ArrayList<ConnectionProfile>();
    private final Set<String> connected = new HashSet<String>();
    private final List<Double> hover = new ArrayList<Double>();
    private transient Handler handler;
    private int hoverIndex = -1;
    private boolean animated = true;

    private final Timer timer = new Timer(16, new ActionListener() {
        @Override
        public void actionPerformed(ActionEvent e) {
            tick();
        }
    });
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            repaint();
        }
    };

    public StartView() {
        setOpaque(true);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                setHoverIndex(indexAt(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHoverIndex(-1);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                handleClick(e.getPoint());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        timer.stop();
        super.removeNotify();
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
    }

    public boolean isAnimated() {
        return animated;
    }

    public void setAnimated(boolean animated) {
        this.animated = animated;
    }

    /** Setzt die Karten neu; {@code connectedIds} markiert die verbundenen Profile. */
    public void setProfiles(List<ConnectionProfile> list, Set<String> connectedIds) {
        profiles.clear();
        profiles.addAll(list);
        connected.clear();
        if (connectedIds != null) {
            connected.addAll(connectedIds);
        }
        hover.clear();
        for (int i = 0; i <= profiles.size(); i++) {
            hover.add(0.0);
        }
        hoverIndex = -1;
        revalidate();
        repaint();
    }

    public int getCardCount() {
        return profiles.size() + 1;
    }

    // ------------------------------------------------------------------ Geometrie

    private int columns() {
        int usable = Math.max(CARD_W, getWidth() - 2 * PAD);
        return Math.max(1, (usable + GAP) / (CARD_W + GAP));
    }

    /** Rechteck der Karte {@code i}; die letzte Karte ist „Neue Verbindung". */
    Rectangle cardRect(int i) {
        int cols = columns();
        int col = i % cols;
        int row = i / cols;
        return new Rectangle(PAD + col * (CARD_W + GAP), TOP + row * (CARD_H + GAP), CARD_W, CARD_H);
    }

    private int indexAt(Point p) {
        for (int i = 0; i < getCardCount(); i++) {
            if (cardRect(i).contains(p)) {
                return i;
            }
        }
        return -1;
    }

    private void setHoverIndex(int idx) {
        if (idx == hoverIndex) {
            return;
        }
        hoverIndex = idx;
        setCursor(Cursor.getPredefinedCursor(idx >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        if (animated) {
            if (!timer.isRunning()) {
                timer.start();
            }
        } else {
            for (int i = 0; i < hover.size(); i++) {
                hover.set(i, i == idx ? 1.0 : 0.0);
            }
            repaint();
        }
    }

    private void tick() {
        boolean moving = false;
        for (int i = 0; i < hover.size(); i++) {
            double target = i == hoverIndex ? 1.0 : 0.0;
            double v = hover.get(i);
            v += (target - v) * 0.22;
            if (Math.abs(target - v) < 0.004) {
                v = target;
            } else {
                moving = true;
            }
            hover.set(i, v);
        }
        if (!moving) {
            timer.stop();
        }
        repaint();
    }

    private void handleClick(Point p) {
        int idx = indexAt(p);
        if (idx < 0 || handler == null) {
            return;
        }
        if (idx == profiles.size()) {
            handler.newConnectionRequested();
        } else {
            handler.profileChosen(profiles.get(idx));
        }
    }

    /** Test-Hook: derselbe Pfad wie ein echter Mausklick. */
    public void simulateClickForTest(Point p) {
        handleClick(p);
    }

    // ------------------------------------------------------------------ Malen

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(OraLook.bg());
            g2.fillRect(0, 0, w, h);

            // Akzentstreifen in den Markenfarben, darunter Titel und Unterzeile
            g2.setPaint(new GradientPaint(PAD, 0, OraLook.primary(), PAD + 180, 0, OraLook.accent()));
            g2.fillRoundRect(PAD, 40, 180, 4, 4, 4);
            g2.setFont(OraLook.font(FFontRole.DISPLAY));
            FontMetrics tfm = g2.getFontMetrics();
            int titleBase = 40 + 16 + tfm.getAscent();
            g2.setColor(OraLook.text());
            g2.drawString("Oracle_Developer", PAD, titleBase);
            g2.setFont(OraLook.font(FFontRole.BODY));
            g2.setColor(OraLook.muted());
            g2.drawString("SQL · Spatial · PowerShell", PAD,
                    titleBase + tfm.getDescent() + 6 + g2.getFontMetrics().getAscent());

            g2.setFont(OraLook.font(FFontRole.LABEL));
            g2.drawString("Verbindungen", PAD, TOP - 14);

            for (int i = 0; i < profiles.size(); i++) {
                paintCard(g2, cardRect(i), profiles.get(i), hover.get(i));
            }
            paintNewCard(g2, cardRect(profiles.size()), hover.get(profiles.size()));

            g2.setFont(OraLook.font(FFontRole.CAPTION));
            g2.setColor(OraLook.muted());
            Rectangle last = cardRect(profiles.size());
            g2.drawString("Strg+N  Neues Worksheet     Strg+Enter  Anweisung     F5  Skript     F8  Historie     Strg+K  Befehle",
                    PAD, last.y + last.height + 40);
        } finally {
            g2.dispose();
        }
    }

    private void paintCard(Graphics2D g2, Rectangle r, ConnectionProfile p, double hv) {
        boolean on = connected.contains(p.getId());
        Color tag = FColors.hex(p.getColorHex());
        int lift = (int) Math.round(hv * 3);
        RoundRectangle2D.Float shape = new RoundRectangle2D.Float(r.x, r.y - lift, r.width, r.height, 18, 18);

        g2.setColor(FColors.withAlpha(Color.BLACK, 60 + (int) (hv * 40)));
        g2.fill(new RoundRectangle2D.Float(r.x + 2, r.y + 5, r.width, r.height, 18, 18));
        g2.setColor(FColors.blend(OraLook.surface(), tag, (float) (0.06 + hv * 0.10)));
        g2.fill(shape);
        g2.setPaint(new GradientPaint(0, r.y - lift, FColors.withAlpha(Color.WHITE, 16),
                0, r.y - lift + r.height * 0.7f, FColors.withAlpha(Color.WHITE, 0)));
        g2.fill(shape);
        g2.setStroke(new BasicStroke(1.2f));
        g2.setColor(FColors.blend(OraLook.rim(), tag, (float) hv));
        g2.draw(shape);

        // Farbmarke links
        g2.setColor(tag);
        g2.fillRoundRect(r.x + 14, r.y - lift + 18, 5, r.height - 36, 5, 5);

        int tx = r.x + 32;
        g2.setFont(OraLook.font(FFontRole.TITLE));
        g2.setColor(OraLook.text());
        g2.drawString(clip(g2, p.getName(), r.width - 48), tx, r.y - lift + 36);
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        g2.setColor(OraLook.muted());
        g2.drawString(clip(g2, p.shortLabel(), r.width - 48), tx, r.y - lift + 56);
        g2.drawString(clip(g2, p.getHost() + ":" + p.getPort(), r.width - 120), tx, r.y - lift + 74);

        String state = on ? "verbunden" : "verbinden";
        FontMetrics fm = g2.getFontMetrics();
        int sw = fm.stringWidth(state);
        int sx = r.x + r.width - sw - 30;
        int sy = r.y - lift + 74;
        g2.setColor(on ? OraLook.ok() : FColors.withAlpha(OraLook.muted(), (int) (90 + hv * 165)));
        g2.fillOval(sx - 12, sy - 8, 7, 7);
        g2.drawString(state, sx, sy);
    }

    private void paintNewCard(Graphics2D g2, Rectangle r, double hv) {
        RoundRectangle2D.Float shape = new RoundRectangle2D.Float(r.x, r.y, r.width, r.height, 18, 18);
        g2.setColor(FColors.withAlpha(OraLook.primary(), (int) (10 + hv * 30)));
        g2.fill(shape);
        g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f,
                new float[] {6f, 6f}, 0f));
        g2.setColor(FColors.blend(OraLook.muted(), OraLook.primary(), (float) hv));
        g2.draw(shape);
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int cx = r.x + 34;
        int cy = r.y + r.height / 2;
        g2.drawLine(cx - 8, cy, cx + 8, cy);
        g2.drawLine(cx, cy - 8, cx, cy + 8);
        g2.setFont(OraLook.font(FFontRole.TITLE));
        g2.setColor(FColors.blend(OraLook.muted(), OraLook.text(), (float) hv));
        g2.drawString("Neue Verbindung", r.x + 58, cy + 5);
    }

    private static String clip(Graphics2D g2, String s, int maxWidth) {
        FontMetrics fm = g2.getFontMetrics();
        if (fm.stringWidth(s) <= maxWidth) {
            return s;
        }
        String dots = "…";
        int n = s.length();
        while (n > 1 && fm.stringWidth(s.substring(0, n) + dots) > maxWidth) {
            n--;
        }
        return s.substring(0, n) + dots;
    }

    // ------------------------------------------------------------------ Scrollable

    @Override
    public Dimension getPreferredSize() {
        int cols = columns();
        int rows = (getCardCount() + cols - 1) / cols;
        return new Dimension(2 * PAD + CARD_W, TOP + rows * (CARD_H + GAP) + 56);
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? visibleRect.height - 24 : visibleRect.width - 24;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
