package com.dan.oradev.plan;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Consumer;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

/**
 * Zeichnet einen Ausführungsplan als Graphen: oben das Ergebnis, darunter
 * eingerückt die Zulieferer, in der Reihenfolge des Text-Plans. Die Daten
 * fließen von unten nach oben; die Dicke einer Verbindung zeigt die
 * geschätzte Zeilenzahl, der farbige Rand einer Karte den Anteil des
 * Schritts an den Gesamtkosten.
 */
public final class PlanCanvas extends JComponent {

    private static final long serialVersionUID = 1L;

    static final int CARD_W = 300;
    static final int CARD_H = 60;
    /** Einrückung je Stufe. */
    static final int INDENT = 40;
    static final int GAP_Y = 12;
    static final int PAD = 16;
    /** So weit rechts vom linken Kartenrand läuft die Verbindung nach unten. */
    private static final int TRUNK = 18;

    private transient PlanModel model;
    private transient PlanNode selected;
    private transient Consumer<PlanNode> selectionListener;
    private double zoom = 1.0;
    private Point dragFrom;
    private Point dragView;

    /** Kleine Zeile unten auf der Karte; ohne Angabe Zeilen und Kosten (Ausführungsplan). */
    private java.util.function.Function<PlanNode, String> facts;
    /** Text, solange kein Baum da ist; ohne Angabe der Hinweis auf F10. */
    private String emptyText;

    /** Andere Fakten auf den Karten, z. B. für den Erklärbaum von Oracle Text (Phase 22). */
    public void setFacts(java.util.function.Function<PlanNode, String> facts) {
        this.facts = facts;
        repaint();
    }

    public void setEmptyText(String text) {
        this.emptyText = text;
        repaint();
    }

    public PlanCanvas() {
        setOpaque(true);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                PlanNode hit = nodeAt(e.getX(), e.getY());
                if (hit != null) {
                    select(hit);
                }
                JViewport vp = viewport();
                if (vp != null) {
                    dragFrom = SwingUtilities.convertPoint(PlanCanvas.this, e.getPoint(), vp);
                    dragView = vp.getViewPosition();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                JViewport vp = viewport();
                if (vp == null || dragFrom == null) {
                    return;
                }
                Point now = SwingUtilities.convertPoint(PlanCanvas.this, e.getPoint(), vp);
                int x = dragView.x - (now.x - dragFrom.x);
                int y = dragView.y - (now.y - dragFrom.y);
                Dimension size = getPreferredSize();
                x = Math.max(0, Math.min(x, Math.max(0, size.width - vp.getWidth())));
                y = Math.max(0, Math.min(y, Math.max(0, size.height - vp.getHeight())));
                vp.setViewPosition(new Point(x, y));
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (e.isControlDown()) {
                    // eine Rastung ist eine Stufe; feine Räder und Touchpads melden Bruchteile und zoomen anteilig
                    setZoom(zoom * Math.pow(1.1, -e.getPreciseWheelRotation()));
                } else if (getParent() != null) {
                    // normales Rollen dem Rollbereich überlassen
                    getParent().dispatchEvent(SwingUtilities.convertMouseEvent(PlanCanvas.this, e, getParent()));
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    private JViewport viewport() {
        return getParent() instanceof JViewport ? (JViewport) getParent() : null;
    }

    public void setSelectionListener(Consumer<PlanNode> listener) {
        this.selectionListener = listener;
    }

    /** Zeigt einen Plan und wählt den Schritt mit den höchsten eigenen Kosten. */
    public void setModel(PlanModel model) {
        this.model = model;
        PlanNode best = null;
        if (model != null) {
            for (PlanNode n : model.getNodes()) {
                if (best == null || n.getOwnCost() > best.getOwnCost()) {
                    best = n;
                }
            }
        }
        zoom = 1.0;
        revalidate();
        select(best);
    }

    public PlanModel getModel() { return model; }
    public PlanNode getSelected() { return selected; }
    public double getZoom() { return zoom; }

    public void select(PlanNode node) {
        selected = node;
        if (selectionListener != null) {
            selectionListener.accept(node);
        }
        if (node != null) {
            Rectangle r = bounds(node);
            r.grow(PAD, PAD);
            scrollRectToVisible(r);
        }
        repaint();
    }

    public void setZoom(double z) {
        zoom = Math.max(0.4, Math.min(1.6, z));
        revalidate();
        repaint();
    }

    /** Breite und Höhe des ganzen Plans in Originalgröße. */
    private double[] extent() {
        return new double[] {2.0 * PAD + (model.getColumns() - 1) * INDENT + CARD_W,
            2.0 * PAD + model.getRowCount() * CARD_H + (model.getRowCount() - 1) * GAP_Y};
    }

    /** Verkleinert so weit, dass der ganze Plan in den sichtbaren Bereich passt (höchstens auf Originalgröße). */
    public void fit() {
        JViewport vp = viewport();
        if (vp == null || model == null || model.isEmpty() || vp.getWidth() <= 0) {
            return;
        }
        double[] e = extent();
        setZoom(Math.min(1.0, Math.min(vp.getWidth() / e[0], vp.getHeight() / e[1])));
    }

    /** Verkleinert so weit, dass der Plan in der Breite passt; die Höhe rollt. */
    public void fitWidth(double smallest) {
        JViewport vp = viewport();
        if (vp == null || model == null || model.isEmpty() || vp.getWidth() <= 0) {
            return;
        }
        setZoom(Math.max(smallest, Math.min(1.0, vp.getWidth() / extent()[0])));
    }

    @Override
    public Dimension getPreferredSize() {
        if (model == null || model.isEmpty()) {
            return new Dimension(200, 120);
        }
        double[] e = extent();
        return new Dimension((int) Math.ceil(e[0] * zoom), (int) Math.ceil(e[1] * zoom));
    }

    private static double cardX(PlanNode n) {
        return PAD + n.getColumn() * (double) INDENT;
    }

    private static double cardY(PlanNode n) {
        return PAD + n.getRow() * (double) (CARD_H + GAP_Y);
    }

    /** Lage einer Karte in Bildpunkten der Komponente. */
    public Rectangle bounds(PlanNode n) {
        double x = cardX(n);
        double y = cardY(n);
        return new Rectangle((int) Math.round(x * zoom), (int) Math.round(y * zoom),
                (int) Math.round(CARD_W * zoom), (int) Math.round(CARD_H * zoom));
    }

    public PlanNode nodeAt(int x, int y) {
        if (model == null) {
            return null;
        }
        for (PlanNode n : model.getNodes()) {
            if (bounds(n).contains(x, y)) {
                return n;
            }
        }
        return null;
    }

    /** Farbe für einen Kostenanteil: unauffällig, ab einem Viertel warm, ab der Hälfte rot. */
    static Color heat(double share) {
        if (share >= 0.5) {
            return OraLook.error();
        }
        if (share >= 0.25) {
            return OraLook.warn();
        }
        if (share >= 0.08) {
            return FColors.blend(OraLook.ok(), OraLook.warn(), 0.5f);
        }
        return OraLook.ok();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            g2.setColor(OraLook.bg());
            g2.fillRect(0, 0, getWidth(), getHeight());
            if (model == null || model.isEmpty()) {
                g2.setFont(OraLook.font(FFontRole.BODY));
                g2.setColor(OraLook.muted());
                g2.drawString(emptyText != null ? emptyText
                        : "Noch kein Plan. Im Worksheet die Schreibmarke in eine Anweisung setzen und F10 drücken.", 16, 28);
                return;
            }
            g2.scale(zoom, zoom);
            for (PlanNode n : model.getNodes()) {
                // Der letzte Zulieferer zuerst: Sein Strang ist der längste, die kürzeren liegen darüber
                for (int i = n.getChildren().size() - 1; i >= 0; i--) {
                    paintEdge(g2, n, n.getChildren().get(i));
                }
            }
            for (PlanNode n : model.getNodes()) {
                paintCard(g2, n);
            }
        } finally {
            g2.dispose();
        }
    }

    private void paintEdge(Graphics2D g2, PlanNode parent, PlanNode child) {
        // Vom Zulieferer nach links zum Strang, den Strang hinauf in die Unterkante des Empfängers
        double x1 = cardX(parent) + TRUNK;
        double y1 = cardY(parent) + CARD_H;
        double x2 = cardX(child);
        double y2 = cardY(child) + CARD_H / 2.0;
        // Dicke nach geschätzten Zeilen, logarithmisch: 1 Zeile dünn, Millionen kräftig
        double rows = Math.max(1, child.getRows());
        float width = (float) Math.max(1.2, Math.min(8, 1.2 + Math.log10(rows) * 1.1));
        double head = 6 + width;
        Path2D path = new Path2D.Double();
        path.moveTo(x2, y2);
        path.lineTo(x1, y2);
        path.lineTo(x1, y1 + head - 1);
        boolean hot = selected != null && (selected == child || selected == parent);
        g2.setColor(hot ? FColors.withAlpha(OraLook.primary(), 230) : FColors.withAlpha(OraLook.muted(), 150));
        g2.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g2.draw(path);
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(x1, y1 + 1);
        arrow.lineTo(x1 - head * 0.55, y1 + head);
        arrow.lineTo(x1 + head * 0.55, y1 + head);
        arrow.closePath();
        g2.fill(arrow);
    }

    private void paintCard(Graphics2D g2, PlanNode n) {
        double x = cardX(n);
        double y = cardY(n);
        RoundRectangle2D card = new RoundRectangle2D.Double(x, y, CARD_W, CARD_H, 12, 12);
        boolean sel = n == selected;
        g2.setColor(sel ? FColors.blend(OraLook.surface(), OraLook.primary(), 0.16f) : OraLook.surface());
        g2.fill(card);
        // Kostenanteil als Streifen am linken Rand
        double share = model.share(n);
        Color heat = heat(share);
        java.awt.Shape clip = g2.getClip();
        g2.clip(card);
        g2.setColor(heat);
        g2.fillRect((int) x, (int) y, 5, CARD_H);
        g2.setClip(clip);
        g2.setStroke(new BasicStroke(sel ? 1.8f : 1f));
        g2.setColor(sel ? OraLook.primary() : FColors.withAlpha(OraLook.rim(), 90));
        g2.draw(card);

        int tx = (int) x + 30;
        int textW = CARD_W - 40 - (n.getWarning() != null ? 20 : 0);
        Font title = OraLook.font(FFontRole.LABEL).deriveFont(Font.BOLD);
        g2.setFont(title);
        g2.setColor(OraLook.text());
        g2.drawString(clip(g2.getFontMetrics(), n.getTitle(), textW), tx, (int) y + 18);
        // Schrittnummer wie im Text-Plan
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        g2.setColor(OraLook.muted());
        String id = String.valueOf(n.getId());
        g2.drawString(id, (float) (x + 20 - g2.getFontMetrics().stringWidth(id) / 2.0), (float) (y + 18));

        g2.setFont(OraLook.font(FFontRole.BODY));
        String object = n.getObjectName().isEmpty() ? n.getAlias() : n.getObjectName();
        if (!object.isEmpty()) {
            g2.setColor(FColors.blend(OraLook.text(), OraLook.primary(), 0.6f));
            g2.drawString(clip(g2.getFontMetrics(), object, CARD_W - 40), tx, (int) y + 35);
        }
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        g2.setColor(OraLook.muted());
        String facts = this.facts != null ? this.facts.apply(n) : "Zeilen " + PlanModel.count(n.getRows()) + "  ·  Kosten "
                + PlanModel.count(n.getCost()) + (share >= 0.005 ? "  ·  " + Math.round(share * 100) + " % des Plans" : "");
        g2.drawString(clip(g2.getFontMetrics(), facts, CARD_W - 40), tx, (int) y + 51);

        if (n.getWarning() != null) {
            double cx = x + CARD_W - 18;
            double cy = y + 15;
            Path2D tri = new Path2D.Double();
            tri.moveTo(cx, cy - 8);
            tri.lineTo(cx + 8.5, cy + 6.5);
            tri.lineTo(cx - 8.5, cy + 6.5);
            tri.closePath();
            g2.setColor(OraLook.warn());
            g2.fill(tri);
            g2.setColor(OraLook.bg());
            g2.setFont(OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString("!", (float) (cx - fm.stringWidth("!") / 2.0), (float) (cy + 5));
        }
    }

    private static String clip(FontMetrics fm, String s, int width) {
        if (fm.stringWidth(s) <= width) {
            return s;
        }
        String t = s;
        while (t.length() > 1 && fm.stringWidth(t + "…") > width) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }
}
