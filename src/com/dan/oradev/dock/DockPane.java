package com.dan.oradev.dock;

import com.dan.fsplitpane.FSplitPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftabpane.FTabPane;
import com.dan.oradev.store.Settings;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Dock mit vier festen Zonen (links, Mitte, unten, rechts). Jede Zone ist ein
 * {@link FTabPane}; Ansichten lassen sich per Tab-Ziehen oder per
 * {@link #moveView} zwischen den Zonen verschieben. Leere Randzonen
 * verschwinden, die Mitte bleibt immer stehen.
 */
public class DockPane extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int DRAG_THRESHOLD = 14;

    private final Map<DockZone, FTabPane> panes = new EnumMap<DockZone, FTabPane>(DockZone.class);
    private final Map<String, DockView> views = new LinkedHashMap<String, DockView>();
    private final Map<String, DockZone> zoneOf = new LinkedHashMap<String, DockZone>();
    private final List<DockListener> listeners = new CopyOnWriteArrayList<DockListener>();
    private final FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };
    private final JPanel emptyCenter = new EmptyCenter();

    private FSplitPane leftSplit;
    private FSplitPane bottomSplit;
    private FSplitPane rightSplit;
    private double leftRatio = 0.20;
    private double bottomRatio = 0.58;
    private double rightRatio = 0.55;

    private boolean internalChange;
    private transient CloseGuard closeGuard;
    private boolean rebuildQueued;

    private String dragViewId;
    private Point dragStart;
    private boolean dragging;
    private DockZone dropZone;

    public DockPane() {
        super(new BorderLayout());
        setOpaque(true);
        for (DockZone zone : DockZone.values()) {
            panes.put(zone, createTabPane(zone));
        }
        applyTheme();
        rebuildLayout();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    public void addDockListener(DockListener l) {
        listeners.add(l);
    }

    public void removeDockListener(DockListener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------ Ansichten

    /** Fügt eine Ansicht hinzu; existiert die Id schon, wird sie nur nach vorn geholt. */
    public void addView(DockView view, DockZone zone) {
        if (views.containsKey(view.getId())) {
            showView(view.getId());
            return;
        }
        FTabPane tp = panes.get(zone);
        boolean wasEmpty = tp.getTabCount() == 0;
        views.put(view.getId(), view);
        zoneOf.put(view.getId(), zone);
        addTab(tp, view);
        if (wasEmpty) {
            rebuildLayout();
        }
    }

    private void addTab(FTabPane tp, DockView view) {
        ImageIcon icon = view.getIcon() == null ? null : new ImageIcon(view.getIcon().toImage(16));
        internalChange = true;
        try {
            tp.addTab(view.getTitle(), icon, view.getComponent());
            int idx = tp.indexOfComponent(view.getComponent());
            if (idx >= 0) {
                tp.setCloseableAt(idx, view.isCloseable());
                tp.setSelectedIndex(idx);
            }
        } finally {
            internalChange = false;
        }
    }

    /** Schließt eine Ansicht programmatisch. */
    public boolean removeView(String id) {
        DockView view = views.get(id);
        if (view == null) {
            return false;
        }
        DockZone zone = zoneOf.get(id);
        FTabPane tp = panes.get(zone);
        int idx = tp.indexOfComponent(view.getComponent());
        internalChange = true;
        try {
            if (idx >= 0) {
                tp.removeTabAt(idx);
            }
        } finally {
            internalChange = false;
        }
        forget(view, zone);
        return true;
    }

    /** Holt eine Ansicht in ihrer Zone nach vorn. */
    public boolean showView(String id) {
        DockView view = views.get(id);
        if (view == null) {
            return false;
        }
        FTabPane tp = panes.get(zoneOf.get(id));
        int idx = tp.indexOfComponent(view.getComponent());
        if (idx >= 0) {
            tp.setSelectedIndex(idx);
        }
        return true;
    }

    /** Verschiebt eine Ansicht in eine andere Zone. */
    public boolean moveView(String id, DockZone target) {
        DockView view = views.get(id);
        DockZone from = zoneOf.get(id);
        if (view == null || target == null || from == target) {
            return false;
        }
        FTabPane src = panes.get(from);
        int idx = src.indexOfComponent(view.getComponent());
        internalChange = true;
        try {
            if (idx >= 0) {
                src.removeTabAt(idx);
            }
        } finally {
            internalChange = false;
        }
        zoneOf.put(id, target);
        addTab(panes.get(target), view);
        rebuildLayout();
        for (DockListener l : listeners) {
            l.viewMoved(view, from, target);
        }
        return true;
    }

    /** Ändert den Tab-Titel einer Ansicht (z. B. Dateiname, Änderungsmarke). */
    public void setViewTitle(String id, String title) {
        DockView view = views.get(id);
        if (view == null) {
            return;
        }
        FTabPane tp = panes.get(zoneOf.get(id));
        int idx = tp.indexOfComponent(view.getComponent());
        if (idx >= 0 && !title.equals(tp.getTitleAt(idx))) {
            tp.setTitleAt(idx, title);
        }
    }

    public String getViewTitle(String id) {
        DockView view = views.get(id);
        if (view == null) {
            return null;
        }
        FTabPane tp = panes.get(zoneOf.get(id));
        int idx = tp.indexOfComponent(view.getComponent());
        return idx < 0 ? null : tp.getTitleAt(idx);
    }

    /** Darf eine Ansicht am Schließen-Knopf zugehen? Ohne Wächter: immer. */
    /** Der gesetzte Wächter oder {@code null}; wer einen eigenen setzt, kann den bisherigen weiterfragen. */
    public CloseGuard getCloseGuard() {
        return closeGuard;
    }

    public void setCloseGuard(CloseGuard guard) {
        this.closeGuard = guard;
    }

    /** Wird gefragt, bevor der Anwender einen Tab schließt. */
    public interface CloseGuard {
        boolean mayClose(DockView view);
    }

    public boolean isOpen(String id) {
        return views.containsKey(id);
    }

    public DockView getView(String id) {
        return views.get(id);
    }

    public DockZone getZoneOf(String id) {
        return zoneOf.get(id);
    }

    public List<DockView> getViews(DockZone zone) {
        List<DockView> out = new ArrayList<DockView>();
        for (DockView v : views.values()) {
            if (zoneOf.get(v.getId()) == zone) {
                out.add(v);
            }
        }
        return out;
    }

    /** Die in der Zone vorn liegende Ansicht oder {@code null}. */
    public DockView getSelectedView(DockZone zone) {
        Component c = panes.get(zone).getSelectedComponent();
        return c == null ? null : viewOf(c);
    }

    private DockView viewOf(Component c) {
        for (DockView v : views.values()) {
            if (v.getComponent() == c) {
                return v;
            }
        }
        return null;
    }

    private void forget(DockView view, DockZone zone) {
        views.remove(view.getId());
        zoneOf.remove(view.getId());
        if (panes.get(zone).getTabCount() == 0) {
            rebuildLayout();
        }
        for (DockListener l : listeners) {
            l.viewClosed(view, zone);
        }
    }

    // ------------------------------------------------------------------ Aufbau

    private FTabPane createTabPane(final DockZone zone) {
        final FTabPane tp = new FTabPane() {
            private static final long serialVersionUID = 1L;

            @Override
            public void updateUI() {
                setUI(new DockTabUI());
            }

            @Override
            public void removeTabAt(int index) {
                // Der Schließen-Knopf des Tabs landet hier: erst den Wächter fragen.
                if (!internalChange && closeGuard != null && index >= 0 && index < getTabCount()) {
                    DockView view = viewOf(getComponentAt(index));
                    if (view != null && !closeGuard.mayClose(view)) {
                        return;
                    }
                }
                super.removeTabAt(index);
            }
        };
        tp.setCloseable(true);
        tp.addChangeListener(new javax.swing.event.ChangeListener() {
            @Override
            public void stateChanged(javax.swing.event.ChangeEvent e) {
                DockView view = getSelectedView(zone);
                if (view != null) {
                    for (DockListener l : listeners) {
                        l.viewSelected(view, zone);
                    }
                }
            }
        });
        tp.setScrollableTabs(true);
        tp.addContainerListener(new ContainerAdapter() {
            @Override
            public void componentRemoved(ContainerEvent e) {
                if (internalChange) {
                    return;
                }
                final DockView view = viewOf(e.getChild());
                if (view != null) {
                    // Der Anwender hat den Tab am Schließen-Knopf zugemacht.
                    views.remove(view.getId());
                    zoneOf.remove(view.getId());
                    queueRebuild();
                    for (DockListener l : listeners) {
                        l.viewClosed(view, zone);
                    }
                }
            }
        });
        MouseAdapter drag = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    beginDrag(tp, e.getPoint());
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                updateDrag(SwingUtilities.convertPoint(tp, e.getPoint(), DockPane.this), e.getPoint());
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                finishDrag();
            }
        };
        tp.addMouseListener(drag);
        tp.addMouseMotionListener(drag);
        return tp;
    }

    private void queueRebuild() {
        if (rebuildQueued) {
            return;
        }
        rebuildQueued = true;
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                rebuildQueued = false;
                rebuildLayout();
            }
        });
    }

    private boolean nonEmpty(DockZone zone) {
        return panes.get(zone).getTabCount() > 0;
    }

    /** Setzt die Zonen neu zusammen; leere Randzonen fallen weg. */
    private void rebuildLayout() {
        captureRatios();
        removeAll();
        JComponent center = nonEmpty(DockZone.CENTER) ? panes.get(DockZone.CENTER) : emptyCenter;
        JComponent column = center;
        bottomSplit = null;
        leftSplit = null;
        rightSplit = null;
        if (nonEmpty(DockZone.BOTTOM)) {
            bottomSplit = FSplitPane.verticalSplit(center, panes.get(DockZone.BOTTOM));
            bottomSplit.setDividerPosition(bottomRatio);
            column = bottomSplit;
        }
        // Die rechte Zone teilt sich den Platz mit der Mitte; die linke behält so ihre Breite,
        // wenn rechts etwas dazukommt.
        JComponent mid = column;
        if (nonEmpty(DockZone.RIGHT)) {
            rightSplit = FSplitPane.horizontalSplit(column, panes.get(DockZone.RIGHT));
            rightSplit.setDividerPosition(rightRatio);
            mid = rightSplit;
        }
        JComponent all = mid;
        if (nonEmpty(DockZone.LEFT)) {
            leftSplit = FSplitPane.horizontalSplit(panes.get(DockZone.LEFT), mid);
            leftSplit.setDividerPosition(leftRatio);
            all = leftSplit;
        }
        add(all, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    private void captureRatios() {
        if (leftSplit != null) {
            leftRatio = clampRatio(leftSplit.getDividerPosition(), leftRatio);
        }
        if (bottomSplit != null) {
            bottomRatio = clampRatio(bottomSplit.getDividerPosition(), bottomRatio);
        }
        if (rightSplit != null) {
            rightRatio = clampRatio(rightSplit.getDividerPosition(), rightRatio);
        }
    }

    private static double clampRatio(double value, double fallback) {
        if (Double.isNaN(value) || value <= 0.02 || value >= 0.98) {
            return fallback;
        }
        return value;
    }

    private void applyTheme() {
        FTheme t = FTheme.getInstance();
        setBackground(t.getBackground());
        for (FTabPane tp : panes.values()) {
            tp.setLiquidColorTop(t.getPrimary());
            tp.setLiquidColorBottom(t.getAccent());
            tp.setContentColor(t.getBackground());
            tp.setTabTextColor(t.getTextMuted());
            tp.setHoverTextColor(t.getText());
            tp.setSelectedTextColor(t.getText());
            tp.setGlassRim(t.getGlassRim());
        }
        repaint();
    }

    // ------------------------------------------------------------------ Aufteilung merken

    /** Schreibt Teilerpositionen und Zonen der offenen Ansichten in die Einstellungen. */
    public void saveState(Settings s) {
        captureRatios();
        s.putDouble("dock.left", leftRatio);
        s.putDouble("dock.bottom", bottomRatio);
        s.putDouble("dock.rightzone", rightRatio);
        for (Map.Entry<String, DockZone> e : zoneOf.entrySet()) {
            if (e.getKey().indexOf(':') >= 0) {
                continue; // Kennungen mit Doppelpunkt (Objektansichten) sind flüchtig und werden nicht gemerkt
            }
            s.put("dock.zone." + e.getKey(), e.getValue().name());
        }
        for (DockZone zone : DockZone.values()) {
            DockView front = getSelectedView(zone);
            s.put(FRONT + zone.name(), front == null || front.getId().indexOf(':') >= 0 ? "" : front.getId());
        }
    }

    /** Schlüssel des vorderen Reiters einer Zone in den Einstellungen, z. B. {@code dock.front.LEFT}. */
    public static final String FRONT = "dock.front.";

    /**
     * Holt in jeder Randzone (links, unten, rechts) wieder den Reiter nach vorn, der beim Beenden vorn lag – sofern die
     * Ansicht offen ist und noch in derselben Zone steht. Die Mitte mit den Worksheets bleibt, wie der Start sie setzt.
     */
    public void restoreFront(Settings s) {
        for (DockZone zone : new DockZone[] {DockZone.LEFT, DockZone.BOTTOM, DockZone.RIGHT}) {
            String id = s.get(FRONT + zone.name(), null);
            if (id != null && !id.isEmpty() && isOpen(id) && zoneOf.get(id) == zone) {
                showView(id);
            }
        }
    }

    /** Liest die Teilerpositionen; die Zonen fragt der Aufrufer über {@link #storedZone} ab. */
    public void restoreState(Settings s) {
        leftRatio = clampRatio(s.getDouble("dock.left", leftRatio), leftRatio);
        bottomRatio = clampRatio(s.getDouble("dock.bottom", bottomRatio), bottomRatio);
        rightRatio = clampRatio(s.getDouble("dock.rightzone", rightRatio), rightRatio);
        if (leftSplit != null) {
            leftSplit.setDividerPosition(leftRatio);
        }
        if (bottomSplit != null) {
            bottomSplit.setDividerPosition(bottomRatio);
        }
        if (rightSplit != null) {
            rightSplit.setDividerPosition(rightRatio);
        }
    }

    public static DockZone storedZone(Settings s, String viewId, DockZone def) {
        return DockZone.parse(s.get("dock.zone." + viewId, null), def);
    }

    // ------------------------------------------------------------------ Tab-Ziehen

    private void beginDrag(FTabPane tp, Point p) {
        int idx = tp.indexAtLocation(p.x, p.y);
        DockView view = idx < 0 ? null : viewOf(tp.getComponentAt(idx));
        dragViewId = view == null ? null : view.getId();
        dragStart = p;
        dragging = false;
        dropZone = null;
    }

    private void updateDrag(Point inDock, Point inTabs) {
        if (dragViewId == null) {
            return;
        }
        if (!dragging && dragStart.distance(inTabs) < DRAG_THRESHOLD) {
            return;
        }
        dragging = true;
        DockZone z = zoneAt(inDock);
        if (z != dropZone) {
            dropZone = z;
            repaint();
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
    }

    private void finishDrag() {
        String id = dragViewId;
        DockZone target = dragging ? dropZone : null;
        dragViewId = null;
        dragging = false;
        dropZone = null;
        setCursor(Cursor.getDefaultCursor());
        repaint();
        if (id != null && target != null) {
            moveView(id, target);
        }
    }

    /** Zone unter einem Punkt (Dock-Koordinaten); leere Randzonen haben einen Fangstreifen. */
    DockZone zoneAt(Point p) {
        for (DockZone z : new DockZone[] {DockZone.LEFT, DockZone.RIGHT, DockZone.BOTTOM}) {
            if (!nonEmpty(z) && zoneRect(z).contains(p)) {
                return z;
            }
        }
        for (DockZone z : DockZone.values()) {
            if (nonEmpty(z) && zoneRect(z).contains(p)) {
                return z;
            }
        }
        return DockZone.CENTER;
    }

    /** Fläche einer Zone in Dock-Koordinaten. */
    Rectangle zoneRect(DockZone zone) {
        int w = getWidth();
        int h = getHeight();
        if (nonEmpty(zone) && panes.get(zone).getParent() != null) {
            FTabPane tp = panes.get(zone);
            return SwingUtilities.convertRectangle(tp.getParent(), tp.getBounds(), this);
        }
        switch (zone) {
            case LEFT:
                return new Rectangle(0, 0, (int) (w * 0.16), h);
            case RIGHT:
                return new Rectangle((int) (w * 0.84), 0, w - (int) (w * 0.84), h);
            case BOTTOM:
                return new Rectangle(0, (int) (h * 0.74), w, h - (int) (h * 0.74));
            default:
                return SwingUtilities.convertRectangle(emptyCenter.getParent() == null ? this : emptyCenter.getParent(),
                        emptyCenter.getParent() == null ? new Rectangle(0, 0, w, h) : emptyCenter.getBounds(), this);
        }
    }

    /**
     * Test-Hook: zieht eine Ansicht auf einen Punkt (Dock-Koordinaten) und lässt
     * sie dort fallen. Nutzt dieselben Pfade wie die echte Maus.
     */
    public void simulateDragForTest(String viewId, Point dropPoint) {
        DockView view = views.get(viewId);
        if (view == null) {
            return;
        }
        dragViewId = viewId;
        dragStart = new Point(-1000, -1000);
        dragging = false;
        dropZone = null;
        updateDrag(dropPoint, new Point(0, 0));
        finishDrag();
    }

    @Override
    public void paint(Graphics g) {
        super.paint(g);
        if (!dragging || dropZone == null) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle r = zoneRect(dropZone);
            Color c = FTheme.getInstance().getPrimary();
            g2.setColor(FColors.withAlpha(c, 46));
            g2.fillRoundRect(r.x + 4, r.y + 4, r.width - 8, r.height - 8, 14, 14);
            g2.setColor(FColors.withAlpha(c, 200));
            g2.setStroke(new BasicStroke(2f));
            g2.drawRoundRect(r.x + 4, r.y + 4, r.width - 8, r.height - 8, 14, 14);
        } finally {
            g2.dispose();
        }
    }

    /** Platzhalter, solange in der Mitte keine Ansicht offen ist. */
    private static final class EmptyCenter extends JPanel {
        private static final long serialVersionUID = 1L;

        EmptyCenter() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FTheme t = FTheme.getInstance();
                g2.setColor(t.getBackground());
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setFont(t.getFont(FFontRole.BODY));
                g2.setColor(t.getTextMuted());
                String msg = "Keine Ansicht geöffnet";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, getHeight() / 2);
            } finally {
                g2.dispose();
            }
        }
    }
}
