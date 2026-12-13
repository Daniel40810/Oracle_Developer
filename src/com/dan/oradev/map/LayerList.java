package com.dan.oradev.map;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.raster.RasterStyle;
import com.dan.oradev.tiles.Basemap;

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
import javax.swing.JPopupMenu;

/**
 * Ebenenliste unter der Karte, oberste Ebene zuerst: erst die Geometrien,
 * darunter die Raster, zuunterst der Kachelhintergrund. Das Kästchen links
 * blendet ein und aus, das Kreuz rechts entfernt, ein Doppelklick zoomt auf
 * die Ebene. Rasterebenen haben ein Menü (Rechtsklick) für Farbverlauf,
 * Schummerung und Deckkraft; der Hintergrund hat statt des Kreuzes einen
 * Regler für die Stärke des Hintergrunds (links dunkel, rechts Originalfarben)
 * und ein Menü für Adresse und Zwischenspeicher.
 */
public final class LayerList extends JComponent implements MapModel.Listener {

    private static final long serialVersionUID = 1L;
    private static final int ROW = 28;
    private static final int LEFT = 34;
    private static final int RIGHT = 30;
    /** Breite des Reglers fürs Abdunkeln in der Zeile des Hintergrunds. */
    private static final int SLIDER = 84;

    private final transient MapModel model;
    private transient Consumer<MapLayer> zoom;
    private transient Consumer<MapLayer> fix;
    private transient Consumer<RasterLayer> rasterZoom;
    private transient Consumer<String> scriptTarget;
    private transient Consumer<MapLayer> export;
    private transient Runnable sourceEditor;
    private transient Consumer<String> linkHandler;
    private int hoverRow = -1;
    private boolean sliding;

    public LayerList(MapModel model) {
        this.model = model;
        model.addListener(this);
        model.getBasemap().addListener(this::repaint);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    menu(e.getX(), e.getY());
                } else if (e.getButton() == MouseEvent.BUTTON1) {
                    press(e.getX(), e.getY(), e.getClickCount());
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                sliding = false;
                if (e.isPopupTrigger()) {
                    menu(e.getX(), e.getY());
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (sliding) {
                    slide(e.getX());
                }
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

    /** Was beim Doppelklick auf eine Rasterebene geschieht (Zoom der Karte). */
    public void setRasterZoom(Consumer<RasterLayer> zoom) {
        this.rasterZoom = zoom;
    }

    /** Wohin das Pyramiden-Skript einer Rasterebene geht (ins Worksheet). */
    public void setScriptTarget(Consumer<String> target) {
        this.scriptTarget = target;
    }

    /** Umrechnen geht nur mit SRID auf beiden Seiten. */
    private boolean canFix(MapLayer l) {
        return !model.fits(l) && l.getSrid() != 0 && model.hasSpace() && model.getSrid() != 0;
    }

    /** Die Ebenen in Anzeigereihenfolge, oberste zuerst: Geometrien, dann Raster, zuunterst der Hintergrund. */
    private List<Object> rows() {
        List<Object> out = new ArrayList<Object>(model.getLayers());
        Collections.reverse(out);
        List<RasterLayer> rasters = new ArrayList<RasterLayer>(model.getRasters());
        Collections.reverse(rasters);
        out.addAll(rasters);
        if (!out.isEmpty()) {
            out.add(model.getBasemap());
        }
        return out;
    }

    /** Wer die Adresse der Kacheln abfragt (Dialog) und wer eine Webseite öffnet. */
    public void setBasemapActions(Runnable sourceEditor, Consumer<String> linkHandler) {
        this.sourceEditor = sourceEditor;
        this.linkHandler = linkHandler;
    }

    /** Zeile des Hintergrunds in der Liste oder -1, solange die Liste leer ist (für Tests). */
    public int basemapRow() {
        return rows().indexOf(model.getBasemap());
    }

    /** Linker Rand des Reglers fürs Abdunkeln (für Tests). */
    public int sliderX() {
        return getWidth() - SLIDER - 12;
    }

    /** Breite des Reglers (für Tests). */
    public int sliderWidth() {
        return SLIDER;
    }

    private boolean sliderShown() {
        return model.getBasemap().isEnabled() && model.tileSpace() != null;
    }

    /** Der Regler zeigt die Stärke des Hintergrunds: nach rechts kräftiger, ganz rechts Originalfarben. */
    private void slide(int x) {
        double f = (x - sliderX()) / (double) SLIDER;
        model.getBasemap().setDim(100 - (int) Math.round(Math.max(0, Math.min(1, f)) * 100));
    }

    /** Die Einträge des Menüs des Hintergrunds, als Beschriftung und Aktion; {@code null} trennt Gruppen. */
    public List<Object[]> basemapActions() {
        final Basemap b = model.getBasemap();
        List<Object[]> out = new ArrayList<Object[]>();
        out.add(new Object[] {b.isEnabled() ? "Kacheln ausblenden" : "Kacheln einblenden", (Runnable) () -> b.setEnabled(!b.isEnabled())});
        out.add(null);
        int[] steps = {0, 30, 60, 85};
        String[] names = {"Originalfarben", "Leicht abgedunkelt", "Abgedunkelt", "Stark abgedunkelt"};
        for (int i = 0; i < steps.length; i++) {
            final int p = steps[i];
            out.add(new Object[] {(b.getDim() == p ? "● " : "○ ") + names[i] + (p == 0 ? "" : " (" + p + " %)"), (Runnable) () -> b.setDim(p)});
        }
        out.add(null);
        if (sourceEditor != null) {
            out.add(new Object[] {"Adresse der Kacheln …", sourceEditor});
        }
        if (b.isOffline() || b.isBlocked() || !b.getProblem().isEmpty()) {
            out.add(new Object[] {"Jetzt wieder versuchen", (Runnable) b::retry});
        }
        out.add(new Object[] {"Zwischenspeicher dieser Quelle leeren", (Runnable) b::clearCache});
        if (linkHandler != null) {
            out.add(null);
            out.add(new Object[] {"Namensnennung und Lizenz (openstreetmap.org)",
                (Runnable) () -> linkHandler.accept(com.dan.oradev.tiles.TileSource.COPYRIGHT_PAGE)});
        }
        return out;
    }

    /** Zeile einer Rasterebene in der Liste oder -1 (für Tests). */
    public int rowOf(RasterLayer layer) {
        return rows().indexOf(layer);
    }

    /** Die Einträge des Menüs einer Rasterebene, als Beschriftung und Aktion; {@code null} trennt Gruppen. */
    public List<Object[]> rasterActions(final RasterLayer r) {
        List<Object[]> out = new ArrayList<Object[]>();
        if (!r.isColorImage()) {
            for (final RasterStyle.Palette p : RasterStyle.Palette.values()) {
                out.add(new Object[] {(r.getStyle().getPalette() == p ? "● " : "○ ") + "Farbverlauf " + p.label(),
                    (Runnable) () -> r.setPalette(p)});
            }
            out.add(null);
            out.add(new Object[] {r.getStyle().isHillshade() ? "Schummerung aus" : "Schummerung ein",
                (Runnable) () -> r.setHillshade(!r.getStyle().isHillshade())});
        }
        for (final int percent : new int[] {100, 75, 50, 25}) {
            boolean on = Math.round(r.getStyle().getOpacity() * 100) == percent;
            out.add(new Object[] {(on ? "● " : "○ ") + "Deckkraft " + percent + " %", (Runnable) () -> r.setOpacity(percent / 100f)});
        }
        out.add(null);
        if (rasterZoom != null) {
            out.add(new Object[] {"Auf das Raster zoomen", (Runnable) () -> rasterZoom.accept(r)});
        }
        final String script = r.getSource().pyramidScript();
        if (script != null && scriptTarget != null) {
            out.add(new Object[] {r.getMeta().getMaxLevel() == 0 ? "Pyramiden anlegen: Skript ins Worksheet"
                    : "Pyramiden neu anlegen: Skript ins Worksheet", (Runnable) () -> scriptTarget.accept(script)});
        }
        out.add(new Object[] {"Entfernen", (Runnable) () -> model.remove(r)});
        return out;
    }

    /** Wer eine Ebene als Vektordatei exportiert; ohne ihn fehlt der Eintrag im Menü. */
    public void setExport(Consumer<MapLayer> export) {
        this.export = export;
    }

    /** Die Einträge des Menüs einer Ebene mit Geometrien, als Beschriftung und Aktion; {@code null} trennt Gruppen. */
    public List<Object[]> layerActions(final MapLayer l) {
        List<Object[]> out = new ArrayList<Object[]>();
        if (zoom != null) {
            out.add(new Object[] {"Auf die Ebene zoomen", (Runnable) () -> zoom.accept(l)});
        }
        if (export != null) {
            out.add(new Object[] {"Ebene exportieren …", (Runnable) () -> export.accept(l)});
        }
        if (!out.isEmpty()) {
            out.add(null);
        }
        List<Integer> numeric = l.numericColumns();
        if (!numeric.isEmpty()) {
            out.add(new Object[] {(l.getColorColumn() < 0 ? "● " : "○ ") + "Einfarbig", (Runnable) () -> l.setColorBy(-1, null)});
            for (final int c : numeric) {
                String col = l.getCursor().getColumns().get(c).getName();
                out.add(new Object[] {(l.getColorColumn() == c ? "● " : "○ ") + "Farbe nach " + col,
                    (Runnable) () -> l.setColorBy(c, l.getPalette())});
            }
            if (l.getColorColumn() >= 0) {
                out.add(null);
                for (final RasterStyle.Palette p : RasterStyle.Palette.values()) {
                    out.add(new Object[] {(l.getPalette() == p ? "● " : "○ ") + "Farbverlauf " + p.label(),
                        (Runnable) () -> l.setColorBy(l.getColorColumn(), p)});
                }
            }
            out.add(null);
        }
        out.add(new Object[] {"Entfernen", (Runnable) () -> model.remove(l)});
        return out;
    }

    private void menu(int x, int y) {
        List<Object> rows = rows();
        int r = y / ROW;
        if (y < 0 || r >= rows.size()) {
            return;
        }
        JPopupMenu menu = OraLook.popup();
        Object row = rows.get(r);
        for (Object[] a : row instanceof Basemap ? basemapActions() : row instanceof RasterLayer ? rasterActions((RasterLayer) row)
                : layerActions((MapLayer) row)) {
            if (a == null) {
                menu.addSeparator();
            } else {
                menu.add(OraLook.menuItem((String) a[0], (Runnable) a[1]));
            }
        }
        menu.show(this, x, y);
    }

    /** Mausdruck an einer Stelle der Liste; auch von Tests benutzt. */
    public void press(int x, int y, int clicks) {
        List<Object> rows = rows();
        int r = y / ROW;
        if (y < 0 || r >= rows.size()) {
            return;
        }
        if (rows.get(r) instanceof Basemap) {
            Basemap b = (Basemap) rows.get(r);
            if (x < LEFT) {
                b.setEnabled(!b.isEnabled());
            } else if (sliderShown() && x >= sliderX() - 6 && x <= sliderX() + SLIDER + 6) {
                sliding = true;
                slide(x);
            }
            return;
        }
        if (rows.get(r) instanceof RasterLayer) {
            RasterLayer raster = (RasterLayer) rows.get(r);
            if (x < LEFT) {
                model.setVisible(raster, !raster.isVisible());
            } else if (x >= getWidth() - RIGHT) {
                model.remove(raster);
            } else if (clicks >= 2 && rasterZoom != null) {
                rasterZoom.accept(raster);
            }
            return;
        }
        MapLayer l = (MapLayer) rows.get(r);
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
            return "nicht dargestellt: " + space(l) + ", Karte ist " + model.spaceText()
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
        if (l.getColorColumn() >= 0) {
            sb.append(" · Farbe nach ").append(l.getColorColumnName());
            if (!Double.isNaN(l.getColorMin())) {
                sb.append(' ').append(number(l.getColorMin())).append('–').append(number(l.getColorMax()));
            }
        }
        return sb.toString();
    }

    private static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v)
                : String.format(java.util.Locale.GERMANY, "%.2f", v);
    }

    /** Text rechts in der Zeile einer Rasterebene: was geladen ist oder warum nichts zu sehen ist. */
    public String stateText(RasterLayer r) {
        if (!r.getMeta().isGeoreferenced()) {
            return "nicht dargestellt: ohne Georeferenz";
        }
        if (!model.fits(r)) {
            return "nicht dargestellt: " + space(r) + ", Karte ist " + model.spaceText();
        }
        if (!r.getProblem().isEmpty()) {
            return r.getProblem();
        }
        if (r.getOverview() == null) {
            return "lädt …";
        }
        return r.getMeta().summary() + (r.isLoading() ? " · lädt …" : "");
    }

    /** Koordinatensystem einer Ebene in Worten. */
    public static String space(MapLayer l) {
        if (l == null || !l.isSpaceKnown()) {
            return "unbestimmt";
        }
        return MapModel.spaceText(l.isGeodetic(), l.getSrid());
    }

    /** Koordinatensystem einer Rasterebene in Worten. */
    public static String space(RasterLayer r) {
        if (r == null || !r.getMeta().isGeoreferenced()) {
            return "unbestimmt";
        }
        return MapModel.spaceText(r.isGeodetic(), r.getSrid());
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, rows().size() * ROW);
    }

    /** Text rechts in der Zeile des Hintergrunds. */
    public String stateText(Basemap b) {
        return b.stateText(model.tileSpace() != null, model.spaceText());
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
            List<Object> rows = rows();
            for (int r = 0; r < rows.size(); r++) {
                int y = r * ROW;
                if (rows.get(r) instanceof Basemap) {
                    paintBasemapRow(g2, (Basemap) rows.get(r), r, y, w);
                    continue;
                }
                final RasterLayer raster = rows.get(r) instanceof RasterLayer ? (RasterLayer) rows.get(r) : null;
                final MapLayer l = raster == null ? (MapLayer) rows.get(r) : null;
                boolean fits = raster != null ? model.fits(raster) && raster.getProblem().isEmpty() : model.fits(l);
                boolean shown = raster != null ? raster.isVisible() : l.isVisible();
                String name = raster != null ? raster.getName() : l.getName();
                if (r == hoverRow) {
                    g2.setColor(FColors.withAlpha(OraLook.primary(), 26));
                    g2.fillRect(0, y, w, ROW);
                }
                g2.setColor(OraLook.hairline());
                g2.drawLine(0, y, w, y);
                g2.setStroke(new BasicStroke(1.4f));
                if (raster != null) {
                    // Kästchen des Rasters: sein Farbverlauf, bei Farbbildern drei Streifen
                    for (int i = 0; i < 12; i++) {
                        Color c = raster.isColorImage() ? new Color[] {new Color(0xE0605E), new Color(0x6CBF6A), new Color(0x5B8DEF)}[i / 4]
                                : raster.getStyle().getPalette().color(i / 11.0);
                        g2.setColor(shown && fits ? c : FColors.withAlpha(c, 90));
                        g2.fillRect(12 + i, y + 8, 1, 12);
                    }
                    g2.setColor(FColors.withAlpha(OraLook.muted(), shown && fits ? 160 : 90));
                    g2.drawRoundRect(12, y + 8, 12, 12, 4, 4);
                } else if (l.getColorColumn() >= 0) {
                    // Kästchen einer gefärbten Ebene: ihr Farbverlauf
                    for (int i = 0; i < 12; i++) {
                        Color c = l.getPalette().color(i / 11.0);
                        g2.setColor(shown && fits ? c : FColors.withAlpha(c, 90));
                        g2.fillRect(12 + i, y + 8, 1, 12);
                    }
                    g2.setColor(FColors.withAlpha(OraLook.muted(), shown && fits ? 160 : 90));
                    g2.drawRoundRect(12, y + 8, 12, 12, 4, 4);
                } else {
                    // Kästchen: gefüllt = sichtbar
                    Color c = l.getColor();
                    if (shown && fits) {
                        g2.setColor(c);
                        g2.fillRoundRect(12, y + 8, 12, 12, 4, 4);
                    } else {
                        g2.setColor(FColors.withAlpha(c, 170));
                        g2.drawRoundRect(12, y + 8, 12, 12, 4, 4);
                    }
                }
                g2.setFont(OraLook.font(FFontRole.BODY));
                FontMetrics fm = g2.getFontMetrics();
                int base = y + (ROW + fm.getAscent() - fm.getDescent()) / 2;
                g2.setColor(shown ? OraLook.text() : OraLook.muted());
                g2.drawString(name, LEFT, base);
                int nameEnd = LEFT + fm.stringWidth(name) + 12;
                g2.setFont(OraLook.font(FFontRole.CAPTION));
                FontMetrics cf = g2.getFontMetrics();
                String state = raster != null ? stateText(raster) : stateText(l);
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

    private void paintBasemapRow(Graphics2D g2, Basemap b, int r, int y, int w) {
        boolean supported = model.tileSpace() != null;
        boolean on = b.isEnabled();
        if (r == hoverRow) {
            g2.setColor(FColors.withAlpha(OraLook.primary(), 26));
            g2.fillRect(0, y, w, ROW);
        }
        g2.setColor(OraLook.hairline());
        g2.drawLine(0, y, w, y);
        // Kästchen: vier Kacheln, gefüllt = an
        Color c = OraLook.accent();
        for (int i = 0; i < 4; i++) {
            int qx = 12 + (i % 2) * 7;
            int qy = y + 8 + (i / 2) * 7;
            if (on && supported) {
                g2.setColor(FColors.withAlpha(c, i == 0 || i == 3 ? 230 : 150));
                g2.fillRect(qx, qy, 6, 6);
            } else {
                g2.setColor(FColors.withAlpha(c, on ? 120 : 150));
                g2.drawRect(qx, qy, 5, 5);
            }
        }
        g2.setFont(OraLook.font(FFontRole.BODY));
        FontMetrics fm = g2.getFontMetrics();
        int base = y + (ROW + fm.getAscent() - fm.getDescent()) / 2;
        String name = b.getSource().getName();
        g2.setColor(on ? OraLook.text() : OraLook.muted());
        g2.drawString(name, LEFT, base);
        int nameEnd = LEFT + fm.stringWidth(name) + 12;
        boolean slider = on && supported;
        int right = slider ? sliderX() - 14 : w - 12;
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        FontMetrics cf = g2.getFontMetrics();
        String state = stateText(b);
        int avail = right - nameEnd;
        while (state.length() > 4 && cf.stringWidth(state) > avail) {
            state = state.substring(0, state.length() - 2) + "…";
        }
        if (cf.stringWidth(state) <= avail) {
            boolean trouble = on && (!supported || b.isOffline() || b.isBlocked());
            g2.setColor(trouble ? OraLook.warn() : OraLook.muted());
            g2.drawString(state, right - cf.stringWidth(state), base);
        }
        if (slider) {
            // Regler für die Stärke des Hintergrunds: links dunkel, rechts Originalfarben
            int sx = sliderX();
            int my = y + ROW / 2;
            g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(FColors.withAlpha(OraLook.muted(), 90));
            g2.drawLine(sx, my, sx + SLIDER, my);
            int kx = sx + Math.round(SLIDER * (100 - b.getDim()) / 100f);
            g2.setColor(FColors.withAlpha(OraLook.primary(), 200));
            g2.drawLine(sx, my, kx, my);
            g2.setStroke(new BasicStroke(1.4f));
            g2.setColor(OraLook.surface());
            g2.fillOval(kx - 6, my - 6, 12, 12);
            g2.setColor(OraLook.primary());
            g2.drawOval(kx - 6, my - 6, 12, 12);
        }
    }
}
