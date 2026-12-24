package com.dan.oradev.dock;

import com.dan.fstyle.FTheme;
import com.dan.ftabpane.FTabPane;
import com.dan.ftabpane.FTabbedPaneUI;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JTabbedPane;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.swing.plaf.UIResource;

/**
 * Zeichnet die Reiter einer Dockzone wie {@link FTabbedPaneUI}. Passen sie
 * nicht nebeneinander, erscheinen zwei Rollpfeile und am letzten Reiter eine
 * gezackte Schnittkante; Swing malt beides in den hellen Farben des
 * Look-and-Feel, hier trägt es die des Themas. Außerdem rückt der Unterstrich
 * des gewählten Reiters nach, wenn die Zone breiter oder schmaler wird oder
 * die Reiter rollen ({@link FTabPane} selbst tut das erst bei der nächsten
 * Mausbewegung), und das Schließen-Kreuz rollt mit seinem Reiter mit.
 */
final class DockTabUI extends FTabbedPaneUI {

    private final ComponentAdapter resized = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            follow();
        }
    };
    private final ChangeListener rolled = e -> follow();
    private boolean paintingTab;

    @Override
    protected void installListeners() {
        super.installListeners();
        tabPane.addComponentListener(resized);
        for (Component c : tabPane.getComponents()) {
            if (c instanceof JViewport) {
                ((JViewport) c).addChangeListener(rolled);
            }
        }
    }

    @Override
    protected void uninstallListeners() {
        // die Reiterfläche verschwindet vorher mit den Bauteilen, ihr Beobachter mit ihr
        tabPane.removeComponentListener(resized);
        super.uninstallListeners();
    }

    @Override
    protected void paintTab(Graphics g, int placement, Rectangle[] bounds, int index, Rectangle icon, Rectangle text) {
        paintingTab = true;
        try {
            super.paintTab(g, placement, bounds, index, icon, text);
        } finally {
            paintingTab = false;
        }
    }

    /**
     * Das Kreuz richtet sich nach dieser Fläche. Sie zählt vom Rand der Zone aus, gemalt wird aber auf der gerollten
     * Reiterfläche: Beim Malen gilt deshalb die Lage dort, für die Maus weiter die am Rand der Zone.
     */
    @Override
    public Rectangle getTabBounds(JTabbedPane pane, int index) {
        return paintingTab && index >= 0 && index < rects.length ? new Rectangle(rects[index]) : super.getTabBounds(pane, index);
    }

    /** Stößt den Unterstrich an, sobald die Reiter neu stehen; am Ziel hält er von selbst. */
    private void follow() {
        final JTabbedPane pane = tabPane;
        SwingUtilities.invokeLater(() -> {
            if (pane instanceof FTabPane && ((FTabPane) pane).isAnimated()) {
                ((FTabPane) pane).setAnimated(true);
            }
        });
    }

    @Override
    protected JButton createScrollButton(int direction) {
        return new ScrollArrow(direction);
    }

    @Override
    public void paint(Graphics g, JComponent c) {
        // BasicTabbedPaneUI zieht die Schnittkante mit dieser Farbe; hier gesetzt, folgt sie jedem Themenwechsel
        shadow = alpha(FTheme.getInstance().getGlassRim(), 110);
        super.paint(g, c);
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    /** {@code UIResource}, weil JTabbedPane nur solche Kinder nicht für den Inhalt eines Reiters hält. */
    private static final class ScrollArrow extends JButton implements UIResource {

        private static final long serialVersionUID = 1L;
        private static final int SIZE = 22;

        private final int direction;

        ScrollArrow(int direction) {
            this.direction = direction;
            setFocusable(false);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorder(null);
            setRolloverEnabled(true);
            getAccessibleContext().setAccessibleName(
                    direction == SwingConstants.EAST || direction == SwingConstants.SOUTH ? "Weitere Reiter" : "Vorige Reiter");
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(SIZE, SIZE);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            FTheme t = FTheme.getInstance();
            boolean hot = isEnabled() && (getModel().isRollover() || getModel().isPressed());
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.setColor(t.getBackground());
                g2.fillRect(0, 0, getWidth(), getHeight());
                RoundRectangle2D box = new RoundRectangle2D.Double(1.5, 1.5, getWidth() - 3, getHeight() - 3, 7, 7);
                g2.setColor(getModel().isPressed() ? alpha(t.getPrimary(), 90) : t.getSurface());
                g2.fill(box);
                g2.setColor(hot ? t.getPrimary() : alpha(t.getGlassRim(), isEnabled() ? 150 : 60));
                g2.draw(box);
                g2.translate(getWidth() / 2.0, getHeight() / 2.0);
                g2.rotate(turn());
                g2.setColor(!isEnabled() ? alpha(t.getTextMuted(), 90) : hot ? t.getText() : t.getTextMuted());
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D arrow = new Path2D.Double();
                arrow.moveTo(-2, -4);
                arrow.lineTo(2, 0);
                arrow.lineTo(-2, 4);
                g2.draw(arrow);
            } finally {
                g2.dispose();
            }
        }

        private double turn() {
            switch (direction) {
                case SwingConstants.SOUTH: return Math.PI / 2;
                case SwingConstants.WEST: return Math.PI;
                case SwingConstants.NORTH: return -Math.PI / 2;
                default: return 0;
            }
        }
    }
}
