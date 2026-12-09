package com.dan.oradev.map;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.JComponent;

/**
 * Ebenenliste unter der Karte, oberste Ebene zuerst. Das Kästchen links
 * blendet ein und aus, das Kreuz rechts entfernt, ein Doppelklick zoomt auf
 * die Ebene.
 */
public final class LayerList extends JComponent implements MapModel.Listener {

    private static final long serialVersionUID = 1L;
    private static final int ROW = 28;
    private static final int LEFT = 34;
    private static final int RIGHT = 30;

    private final transient MapModel model;
    private transient Consumer<MapLayer> zoom;
    private transient Consumer<MapLayer> fix;
    private int hoverRow = -1;

    public LayerList(MapModel model) {
        this.model = model;
        model.addListener(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                press(e.getX(), e.getY(), e.getClickCount());
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                int r = e.getY() / ROW;
                if (r != hoverRow) {
                    hoverRow = r;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hoverRow = -1;
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    /** Was beim Doppelklick auf eine Ebene geschieht (Zoom der Karte). */
    public void setZoom(Consumer<MapLayer> zoom) {
        this.zoom = zoom;
    }

    /** Was beim Doppelklick auf eine nicht dargestellte Ebene geschieht (Umrechnen anbieten). */
    public void setFix(Consumer<MapLayer> fix) {
        this.fix = fix;
    }

    /** Umrechnen geht nur mit SRID auf beiden Seiten. */
    private boolean canFix(MapLayer l) {
        MapLayer lead = model.getLeader();
        return !model.fits(l) && l.getSrid() != 0 && lead != null && lead.getSrid() != 0;
    }

    /** Die Ebenen in Anzeigereihenfolge, oberste zuerst. */
    private List<MapLayer> rows() {
        List<MapLayer> out = new ArrayList<MapLayer>(model.getLayers());
        Collections.reverse(out);
        return out;
    }

    /** Mausdruck an einer Stelle der Liste; auch von Tests benutzt. */
    public void press(int x, int y, int clicks) {
        List<MapLayer> rows = rows();
        int r = y / ROW;
        if (y < 0 || r >= rows.size()) {
            return;
        }
        MapLayer l = rows.get(r);
        if (x < LEFT) {
            model.setVisible(l, !l.isVisible());
        } else if (x >= getWidth() - RIGHT) {
            model.remove(l);
        } else if (clicks >= 2 && fix != null && canFix(l)) {
            fix.accept(l);
        } else if (clicks >= 2 && zoom != null) {
            zoom.accept(l);
        }
    }

    /** Text rechts in der Zeile einer Ebene: Anzahl oder der Grund, warum sie nicht gezeichnet wird. */
    public String stateText(MapLayer l) {
        if (!model.fits(l)) {
            MapLayer lead = model.getLeader();
            return "nicht dargestellt: " + space(l) + ", Karte ist " + space(lead)
                    + (fix != null && canFix(l) ? " · Doppelklick rechnet um" : "");
        }
        if (l.getFeatureCount() == 0) {
            return l.getRowCount() == 0 ? "keine Zeilen" : "keine Geometrie in " + l.getRowCount() + " Zeilen";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(l.getFeatureCount()).append(l.getFeatureCount() == 1 ? " Geometrie" : " Geometrien");
        if (l.getCursor().hasMore()) {
            sb.append(", weitere beim Nachladen");
        }
        int without = l.getRowCount() - l.getFeatureCount();
        if (without > 0) {
            sb.append(" · ").append(without).append(" Zeilen ohne");
        }
        return sb.toString();
    }

    /** Koordinatensystem einer Ebene in Worten. */
    public static String space(MapLayer l) {
        if (l == null || !l.isSpaceKnown()) {
            return "unbestimmt";
        }
        if (l.isGeodetic()) {
            return "Länge/Breite (SRID " + l.getSrid() + ")";
        }
        return l.getSrid() == 0 ? "eben, ohne SRID" : "eben (SRID " + l.getSrid() + ")";
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, model.getLayers().size() * ROW);
    }

    @Override
    public void layersChanged() {
        revalidate();
        repaint();
    }

    @Override
    public void selectionChanged(MapLayer layer, int row, Object source) {
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            g2.setColor(OraLook.surface());
            g2.fillRect(0, 0, w, getHeight());
            List<MapLayer> rows = rows();
            for (int r = 0; r < rows.size(); r++) {
                MapLayer l = rows.get(r);
                int y = r * ROW;
                boolean fits = model.fits(l);
                if (r == hoverRow) {
                    g2.setColor(FColors.withAlpha(OraLook.primary(), 26));
                    g2.fillRect(0, y, w, ROW);
                }
                g2.setColor(OraLook.hairline());
                g2.drawLine(0, y, w, y);
                // Kästchen: gefüllt = sichtbar
                Color c = l.getColor();
                g2.setStroke(new BasicStroke(1.4f));
                if (l.isVisible() && fits) {
                    g2.setColor(c);
                    g2.fillRoundRect(12, y + 8, 12, 12, 4, 4);
                } else {
                    g2.setColor(FColors.withAlpha(c, 170));
                    g2.drawRoundRect(12, y + 8, 12, 12, 4, 4);
                }
                g2.setFont(OraLook.font(FFontRole.BODY));
                FontMetrics fm = g2.getFontMetrics();
                int base = y + (ROW + fm.getAscent() - fm.getDescent()) / 2;
                g2.setColor(l.isVisible() ? OraLook.text() : OraLook.muted());
                g2.drawString(l.getName(), LEFT, base);
                int nameEnd = LEFT + fm.stringWidth(l.getName()) + 12;
                g2.setFont(OraLook.font(FFontRole.CAPTION));
                FontMetrics cf = g2.getFontMetrics();
                String state = stateText(l);
                int avail = w - RIGHT - nameEnd - 4;
                while (state.length() > 4 && cf.stringWidth(state) > avail) {
                    state = state.substring(0, state.length() - 2) + "…";
                }
                if (cf.stringWidth(state) <= avail) {
                    g2.setColor(fits ? OraLook.muted() : OraLook.warn());
                    g2.drawString(state, w - RIGHT - cf.stringWidth(state) - 4, base);
                }
                // Kreuz zum Entfernen
                g2.setColor(r == hoverRow ? OraLook.text() : OraLook.muted());
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                float mx = w - RIGHT / 2f;
                float my = y + ROW / 2f;
                g2.draw(new Line2D.Float(mx - 4, my - 4, mx + 4, my + 4));
                g2.draw(new Line2D.Float(mx - 4, my + 4, mx + 4, my - 4));
            }
        } finally {
            g2.dispose();
        }
    }
}
