package com.dan.oradev.map;

import com.dan.fglobechart.FCoastlineData;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.tiles.Basemap;
import com.dan.oradev.tiles.TileKey;
import com.dan.oradev.tiles.TileMath;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.JComponent;
import javax.swing.Timer;

/**
 * Die Kartenfläche: zeichnet die Ebenen des {@link MapModel}, lässt sich mit
 * der Maus schieben und zoomen und meldet Klicks auf Geometrien als Auswahl.
 * Länge/Breite wird in Mercator gezeichnet, ebene Systeme unverzerrt.
 */
public final class MapCanvas extends JComponent implements MapModel.Listener {

    private static final long serialVersionUID = 1L;
    private static final double[] DEGREE_STEPS = {0.0001, 0.0002, 0.0005, 0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1,
        0.2, 0.5, 1, 2, 5, 10, 15, 30, 45};
    private static final int HIT = 6;
    private static final int PING_MS = 520;

    private static Path2D.Double coast;
    private static boolean coastTried;

    private final transient MapModel model;
    private double cx;
    private double cy;
    private double scale = 1;
    private boolean fitPending = true;
    private transient MapLayer hoverLayer;
    private int hoverRow = -1;
    private Point hoverAt;
    private Point dragFrom;
    private double dragCx;
    private double dragCy;
    private boolean dragged;
    private transient Consumer<String> info;
    private long pingStart;
    private String cornerText = "";
    private transient Runnable viewListener;
    private transient BiConsumer<Point, Object[]> contextHandler;
    private boolean measuring;
    private boolean measureDone;
    private final transient List<double[]> measure = new ArrayList<double[]>();
    private Point measureMouse;
    private final Timer pingTimer;
    /** Wartet nach dem letzten Schieben oder Zoomen kurz, bevor die Rasterebenen nachladen. */
    private final Timer rasterTimer;
    /** Wo die Namensnennung der Kacheln steht (ein Klick öffnet ihre Seite); leer ohne Kacheln. */
    private final java.awt.Rectangle attributionBounds = new java.awt.Rectangle();
    private transient Consumer<String> linkHandler;
    /** Kacheln, die beim letzten Zeichnen zu sehen waren (Stufe 0 … oder Ersatz aus gröberer Stufe). */
    private int tilesDrawn;
    private int tilesStandIn;

    public MapCanvas(MapModel model) {
        this.model = model;
        setOpaque(true);
        setPreferredSize(new Dimension(420, 320));
        model.addListener(this);
        pingTimer = new Timer(16, e -> {
            if (System.currentTimeMillis() - pingStart > PING_MS) {
                ((Timer) e.getSource()).stop();
            }
            repaint();
        });
        rasterTimer = new Timer(180, e -> refreshRasters());
        rasterTimer.setRepeats(false);
        model.getBasemap().addListener(this::repaint);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (popup(e)) {
                    return;
                }
                dragFrom = e.getPoint();
                dragCx = cx;
                dragCy = cy;
                dragged = false;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragFrom == null) {
                    return;
                }
                if (Math.abs(e.getX() - dragFrom.x) + Math.abs(e.getY() - dragFrom.y) > 3) {
                    dragged = true;
                }
                if (dragged) {
                    cx = dragCx - (e.getX() - dragFrom.x) / scale;
                    cy = dragCy + (e.getY() - dragFrom.y) / scale;
                    fitPending = false;
                    hoverLayer = null;
                    viewMoved();
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (popup(e)) {
                    dragFrom = null;
                    return;
                }
                if (!dragged && dragFrom != null && e.getButton() == MouseEvent.BUTTON1) {
                    if (measuring) {
                        measureClick(e.getX(), e.getY(), e.getClickCount() >= 2);
                    } else {
                        click(e.getX(), e.getY());
                    }
                }
                dragFrom = null;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                if (measuring) {
                    measureMouse = e.getPoint();
                    tell(measureText());
                    repaint();
                    return;
                }
                hover(e.getX(), e.getY());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hoverLayer = null;
                hoverRow = -1;
                tell("");
                repaint();
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoomAt(e.getX(), e.getY(), Math.pow(1.25, -e.getPreciseWheelRotation()));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    /** Wird gerufen, wenn sich der Ausschnitt ändert (Schieben, Zoomen, „Alles zeigen"). */
    public void setViewListener(Runnable r) {
        this.viewListener = r;
    }

    private void viewMoved() {
        if (!model.getRasters().isEmpty()) {
            rasterTimer.restart();
        }
        if (viewListener != null) {
            viewListener.run();
        }
    }

    /** Empfänger für den Rechtsklick: Bildpunkt und Treffer (Ebene, Zeile) oder {@code null}. */
    public void setContextHandler(BiConsumer<Point, Object[]> handler) {
        this.contextHandler = handler;
    }

    private boolean popup(MouseEvent e) {
        if (!e.isPopupTrigger() || contextHandler == null) {
            return false;
        }
        Object[] h = hit(e.getX(), e.getY());
        if (h != null) {
            model.select((MapLayer) h[0], ((Integer) h[1]).intValue(), this);
        }
        contextHandler.accept(e.getPoint(), h);
        return true;
    }

    /**
     * Sichtbarer Ausschnitt als minX, minY, maxX, maxY in den Koordinaten der
     * Daten (bei Grad: Länge und Breite), oder {@code null} ohne Ebene.
     */
    public double[] getWindow() {
        if (getWidth() <= 0 || getHeight() <= 0 || !model.hasSpace()) {
            return null;
        }
        double x0 = wx(0);
        double x1 = wx(getWidth());
        double y0 = wy(getHeight());
        double y1 = wy(0);
        if (model.isGeodetic()) {
            x0 = Math.max(-180, x0);
            x1 = Math.min(180, x1);
            y0 = MapLayer.inverseMercator(Math.max(-180, y0));
            y1 = MapLayer.inverseMercator(Math.min(180, y1));
        }
        return new double[] {x0, y0, x1, y1};
    }

    /** Mitte des Ausschnitts in Datenkoordinaten oder {@code null} ohne Ebene. */
    public double[] getCenterPoint() {
        if (!model.hasSpace()) {
            return null;
        }
        return new double[] {cx, model.isGeodetic() ? MapLayer.inverseMercator(cy) : cy};
    }

    // ------------------------------------------------------------------ Messen

    public boolean isMeasuring() { return measuring; }

    /** Schaltet das Messen ein oder aus; beim Ausschalten verschwindet die Strecke. */
    public void setMeasuring(boolean on) {
        measuring = on;
        measure.clear();
        measureDone = false;
        measureMouse = null;
        setCursor(java.awt.Cursor.getPredefinedCursor(on ? java.awt.Cursor.CROSSHAIR_CURSOR : java.awt.Cursor.DEFAULT_CURSOR));
        tell(on ? "Messen: Punkte anklicken, Doppelklick beendet" : "");
        repaint();
    }

    /** Klick beim Messen: setzt einen Punkt; nach einem Doppelklick beginnt der nächste Klick neu. */
    public void measureClick(int x, int y, boolean last) {
        if (measureDone) {
            measure.clear();
            measureDone = false;
        }
        double[] p = {wx(x), wy(y)};
        if (measure.isEmpty() || measure.get(measure.size() - 1)[0] != p[0] || measure.get(measure.size() - 1)[1] != p[1]) {
            measure.add(p);
        }
        measureDone = last;
        tell(measureText());
        repaint();
    }

    private double distance(double[] a, double[] b) {
        if (!model.isGeodetic()) {
            return Math.hypot(b[0] - a[0], b[1] - a[1]);
        }
        // Großkreisstrecke auf der Kugel (mittlerer Erdradius)
        double la1 = Math.toRadians(MapLayer.inverseMercator(a[1]));
        double la2 = Math.toRadians(MapLayer.inverseMercator(b[1]));
        double dLon = Math.toRadians(b[0] - a[0]);
        double h = Math.pow(Math.sin((la2 - la1) / 2), 2) + Math.cos(la1) * Math.cos(la2) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * 6371008.8 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** Gemessene Strecke über die gesetzten Punkte: Meter bei Länge/Breite, sonst Einheiten des Systems. */
    public double getMeasuredLength() {
        double sum = 0;
        for (int i = 1; i < measure.size(); i++) {
            sum += distance(measure.get(i - 1), measure.get(i));
        }
        return sum;
    }

    public int getMeasurePointCount() { return measure.size(); }

    private String lengthText(double v) {
        if (model.isGeodetic()) {
            return v >= 1000 ? String.format(Locale.GERMANY, "%.2f km", v / 1000) : String.format(Locale.GERMANY, "%.1f m", v);
        }
        return String.format(Locale.GERMANY, "%.2f", v);
    }

    /** Text zur laufenden Messung. */
    public String measureText() {
        if (measure.isEmpty()) {
            return "Messen: Punkte anklicken, Doppelklick beendet";
        }
        double sum = getMeasuredLength();
        if (!measureDone && measureMouse != null) {
            sum += distance(measure.get(measure.size() - 1), new double[] {wx(measureMouse.x), wy(measureMouse.y)});
        }
        return "Strecke " + lengthText(sum) + (model.isGeodetic() ? "" : " (Einheiten des Systems)");
    }

    private void paintMeasure(Graphics2D g2) {
        if (!measuring || measure.isEmpty()) {
            return;
        }
        Path2D.Double p = new Path2D.Double();
        p.moveTo(sx(measure.get(0)[0]), sy(measure.get(0)[1]));
        for (int i = 1; i < measure.size(); i++) {
            p.lineTo(sx(measure.get(i)[0]), sy(measure.get(i)[1]));
        }
        if (!measureDone && measureMouse != null) {
            p.lineTo(measureMouse.x, measureMouse.y);
        }
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] {7f, 5f}, 0f));
        g2.setColor(OraLook.text());
        g2.draw(p);
        g2.setStroke(new BasicStroke(1.4f));
        for (double[] m : measure) {
            Ellipse2D.Double dot = new Ellipse2D.Double(sx(m[0]) - 4, sy(m[1]) - 4, 8, 8);
            g2.setColor(OraLook.bg());
            g2.fill(dot);
            g2.setColor(OraLook.text());
            g2.draw(dot);
        }
        double[] end = measure.get(measure.size() - 1);
        String text = lengthText(getMeasuredLength());
        g2.setFont(OraLook.font(FFontRole.BODY));
        FontMetrics fm = g2.getFontMetrics();
        int tx = (int) sx(end[0]) + 10;
        int ty = (int) sy(end[1]) - 10;
        g2.setColor(FColors.withAlpha(OraLook.bg(), 210));
        g2.fillRoundRect(tx - 6, ty - fm.getAscent() - 3, fm.stringWidth(text) + 12, fm.getHeight() + 6, 8, 8);
        g2.setColor(OraLook.text());
        g2.drawString(text, tx, ty);
    }

    /** Empfänger für die Koordinatenanzeige unter der Maus. */
    public void setInfo(Consumer<String> info) {
        this.info = info;
    }

    private void tell(String text) {
        if (info != null) {
            info.accept(text);
        }
    }

    // ------------------------------------------------------------------ Ausschnitt

    public double getScale() { return scale; }
    public double getCenterX() { return cx; }
    public double getCenterY() { return cy; }

    double sx(double wx) {
        return (wx - cx) * scale + getWidth() / 2.0;
    }

    double sy(double wy) {
        return getHeight() / 2.0 - (wy - cy) * scale;
    }

    double wx(double x) {
        return cx + (x - getWidth() / 2.0) / scale;
    }

    double wy(double y) {
        return cy - (y - getHeight() / 2.0) / scale;
    }

    /** Zeigt beim nächsten Zeichnen alle sichtbaren Ebenen. */
    public void fit() {
        fitPending = true;
        repaint();
    }

    private boolean applyFit() {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (MapLayer l : model.getLayers()) {
            if (l.isVisible() && l.hasBounds() && model.fits(l)) {
                minX = Math.min(minX, l.getMinX());
                minY = Math.min(minY, l.getMinY());
                maxX = Math.max(maxX, l.getMaxX());
                maxY = Math.max(maxY, l.getMaxY());
            }
        }
        for (RasterLayer r : model.getRasters()) {
            if (r.isVisible() && model.fits(r)) {
                minX = Math.min(minX, r.getMinX());
                minY = Math.min(minY, r.getMinY());
                maxX = Math.max(maxX, r.getMaxX());
                maxY = Math.max(maxY, r.getMaxY());
            }
        }
        if (minX > maxX || getWidth() <= 0 || getHeight() <= 0) {
            return false;
        }
        show(minX, minY, maxX, maxY);
        return true;
    }

    /** Stellt den Ausschnitt auf ein Rechteck in Kartenkoordinaten, mit Rand. */
    private void show(double minX, double minY, double maxX, double maxY) {
        double w = maxX - minX;
        double h = maxY - minY;
        // Ein einzelner Punkt hat keine Ausdehnung: einen Ausschnitt drumherum annehmen
        double least = model.isGeodetic() ? 0.01 : Math.max(1.0, Math.abs(minX) * 1e-4);
        if (w < least * 1e-3 && h < least * 1e-3) {
            w = least;
            h = least;
        }
        cx = (minX + maxX) / 2;
        cy = (minY + maxY) / 2;
        double sw = Math.max(40, getWidth() - 70);
        double sh = Math.max(40, getHeight() - 70);
        scale = Math.min(w <= 0 ? Double.MAX_VALUE : sw / w, h <= 0 ? Double.MAX_VALUE : sh / h);
        if (scale == Double.MAX_VALUE || scale <= 0) {
            scale = 1;
        }
    }

    /** Zoomt auf die gewählte Geometrie. */
    public boolean zoomToSelection() {
        MapLayer l = model.getSelectedLayer();
        MapLayer.Feature f = l == null ? null : l.getFeature(model.getSelectedRow());
        if (f == null || getWidth() <= 0) {
            return false;
        }
        fitPending = false;
        show(f.minX, f.minY, f.maxX, f.maxY);
        scale *= 0.6;
        viewMoved();
        repaint();
        return true;
    }

    /** Zoomt auf eine Ebene. */
    public void zoomTo(MapLayer l) {
        if (l != null && l.hasBounds() && getWidth() > 0) {
            fitPending = false;
            show(l.getMinX(), l.getMinY(), l.getMaxX(), l.getMaxY());
            viewMoved();
            repaint();
        }
    }

    /** Zoomt auf eine Rasterebene. */
    public void zoomTo(RasterLayer r) {
        if (r != null && r.getMeta().isGeoreferenced() && model.fits(r) && getWidth() > 0) {
            fitPending = false;
            show(r.getMinX(), r.getMinY(), r.getMaxX(), r.getMaxY());
            viewMoved();
            repaint();
        }
    }

    // ------------------------------------------------------------------ Raster

    /**
     * Fordert für jede sichtbare Rasterebene den Ausschnitt an, den die Karte
     * gerade zeigt. Läuft verzögert nach jedem Schieben und Zoomen; Tests
     * rufen es direkt.
     */
    public void refreshRasters() {
        rasterTimer.stop();
        if (getWidth() <= 0 || getHeight() <= 0 || fitPending) {
            return;
        }
        double[] w = getWindow();
        if (w == null) {
            return;
        }
        for (RasterLayer r : model.getRasters()) {
            if (r.isVisible() && model.fits(r)) {
                r.ensure(w[0], w[1], w[2], w[3], 1 / scale);
            }
        }
    }

    private void zoomAt(int x, int y, double factor) {
        double px = wx(x);
        double py = wy(y);
        scale = Math.max(1e-9, Math.min(1e12, scale * factor));
        cx = px - (x - getWidth() / 2.0) / scale;
        cy = py + (y - getHeight() / 2.0) / scale;
        fitPending = false;
        viewMoved();
        repaint();
    }

    // ------------------------------------------------------------------ Treffer

    private boolean inView(MapLayer.Feature f, double pad) {
        return f.maxX >= wx(0) - pad && f.minX <= wx(getWidth()) + pad && f.maxY >= wy(getHeight()) - pad
                && f.minY <= wy(0) + pad;
    }

    private static double segmentDistance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    /**
     * Sucht die Geometrie unter einem Bildpunkt: Punkte und Linien vor Flächen,
     * obere Ebenen vor unteren.
     *
     * @return Ebene und Zeile oder {@code null}
     */
    public Object[] hit(int x, int y) {
        double px = wx(x);
        double py = wy(y);
        double tol = HIT / scale;
        List<MapLayer> layers = model.getLayers();
        for (int pass = 0; pass < 2; pass++) {
            for (int li = layers.size() - 1; li >= 0; li--) {
                MapLayer l = layers.get(li);
                if (!l.isVisible() || !model.fits(l)) {
                    continue;
                }
                for (int row = l.getRowCount() - 1; row >= 0; row--) {
                    MapLayer.Feature f = l.getFeature(row);
                    if (f == null || px < f.minX - tol || px > f.maxX + tol || py < f.minY - tol || py > f.maxY + tol) {
                        continue;
                    }
                    if (pass == 0) {
                        for (int i = 0; i + 1 < f.points.length; i += 2) {
                            if (Math.hypot(px - f.points[i], py - f.points[i + 1]) <= tol + 2 / scale) {
                                return new Object[] {l, Integer.valueOf(row)};
                            }
                        }
                        for (double[] line : f.lines) {
                            for (int i = 0; i + 3 < line.length; i += 2) {
                                if (segmentDistance(px, py, line[i], line[i + 1], line[i + 2], line[i + 3]) <= tol) {
                                    return new Object[] {l, Integer.valueOf(row)};
                                }
                            }
                        }
                    } else if (f.area != null && f.area.contains(px, py)) {
                        return new Object[] {l, Integer.valueOf(row)};
                    }
                }
            }
        }
        return null;
    }

    /** Was ein Klick auf die Namensnennung öffnet (Webseite); ohne Empfänger geschieht nichts. */
    public void setLinkHandler(Consumer<String> handler) {
        this.linkHandler = handler;
    }

    /** Wo die Namensnennung steht; leer, solange keine Kacheln zu sehen sind. */
    public java.awt.Rectangle getAttributionBounds() {
        return new java.awt.Rectangle(attributionBounds);
    }

    /** Klick auf die Karte: wählt die getroffene Geometrie oder hebt die Auswahl auf. */
    public void click(int x, int y) {
        if (!attributionBounds.isEmpty() && attributionBounds.contains(x, y)) {
            if (linkHandler != null) {
                linkHandler.accept(com.dan.oradev.tiles.TileSource.COPYRIGHT_PAGE);
            }
            return;
        }
        Object[] h = hit(x, y);
        if (h == null) {
            model.clearSelection(this);
        } else {
            model.select((MapLayer) h[0], ((Integer) h[1]).intValue(), this);
        }
    }

    private void hover(int x, int y) {
        Object[] h = hit(x, y);
        MapLayer l = h == null ? null : (MapLayer) h[0];
        int row = h == null ? -1 : ((Integer) h[1]).intValue();
        hoverAt = new Point(x, y);
        if (l != hoverLayer || row != hoverRow || l != null) {
            hoverLayer = l;
            hoverRow = row;
            repaint();
        }
        tell(describe(wx(x), wy(y)));
    }

    /** Koordinaten eines Kartenpunkts als Text. */
    String describe(double x, double y) {
        if (!model.hasSpace()) {
            return "";
        }
        if (model.isGeodetic()) {
            double lat = MapLayer.inverseMercator(y);
            return String.format(Locale.ROOT, "%.5f° %s, %.5f° %s", Math.abs(x), x < 0 ? "W" : "O", Math.abs(lat),
                    lat < 0 ? "S" : "N") + valueText(x, lat);
        }
        return String.format(Locale.ROOT, "x %.2f, y %.2f", x, y) + valueText(x, y);
    }

    /** Zellwert der obersten sichtbaren Rasterebene an einer Stelle, als Anhang für die Koordinatenanzeige. */
    private String valueText(double x, double y) {
        List<RasterLayer> rasters = model.getRasters();
        for (int i = rasters.size() - 1; i >= 0; i--) {
            RasterLayer r = rasters.get(i);
            float[] v = r.isVisible() && model.fits(r) ? r.valueAt(x, y) : null;
            if (v == null) {
                continue;
            }
            StringBuilder sb = new StringBuilder(" · ");
            if (v.length == 1) {
                sb.append("Wert ").append(number(v[0]));
            } else {
                sb.append("Werte");
                for (int b = 0; b < v.length; b++) {
                    sb.append(b == 0 ? " " : " / ").append(number(v[b]));
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static String number(float v) {
        if (Float.isNaN(v)) {
            return "–";
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e9) {
            return String.valueOf((long) v);
        }
        return String.format(Locale.GERMANY, "%.2f", v);
    }

    /** Ein Bildpunkt, der sicher auf der Geometrie einer Zeile liegt (für Tests und die Auswahl). */
    public Point screenPointOf(MapLayer l, int row) {
        MapLayer.Feature f = l == null ? null : l.getFeature(row);
        if (f == null) {
            return null;
        }
        if (f.points.length >= 2) {
            return new Point((int) Math.round(sx(f.points[0])), (int) Math.round(sy(f.points[1])));
        }
        if (!f.lines.isEmpty()) {
            double[] c = f.lines.get(0);
            return new Point((int) Math.round(sx((c[0] + c[2]) / 2)), (int) Math.round(sy((c[1] + c[3]) / 2)));
        }
        return new Point((int) Math.round(sx((f.minX + f.maxX) / 2)), (int) Math.round(sy((f.minY + f.maxY) / 2)));
    }

    // ------------------------------------------------------------------ Modell

    @Override
    public void layersChanged() {
        if (hoverLayer != null && !model.getLayers().contains(hoverLayer)) {
            hoverLayer = null;
            hoverRow = -1;
        }
        // Eine Rasterebene, die gerade ihre Übersicht bekommen hat, braucht jetzt den Ausschnitt dazu
        for (RasterLayer r : model.getRasters()) {
            if (r.isVisible() && !r.isLoading() && r.getDetail() == null && (r.getOverview() != null) == r.getProblem().isEmpty()) {
                if (!rasterTimer.isRunning()) {
                    rasterTimer.restart();
                }
                break;
            }
        }
        repaint();
    }

    @Override
    public void selectionChanged(MapLayer layer, int row, Object source) {
        MapLayer.Feature f = layer == null ? null : layer.getFeature(row);
        if (f != null && source != this && getWidth() > 0 && !fitPending) {
            // Auswahl kam von außen (Grid): liegt die Geometrie außerhalb, den Ausschnitt hinschieben
            double mx = (f.minX + f.maxX) / 2;
            double my = (f.minY + f.maxY) / 2;
            int m = 24;
            if (sx(mx) < m || sx(mx) > getWidth() - m || sy(my) < m || sy(my) > getHeight() - m) {
                cx = mx;
                cy = my;
                viewMoved();
            }
        }
        if (f != null) {
            pingStart = System.currentTimeMillis();
            if (isShowing()) {
                pingTimer.start();
            }
        }
        repaint();
    }

    // ------------------------------------------------------------------ Zeichnen

    private static synchronized Path2D.Double coast() {
        if (!coastTried) {
            coastTried = true;
            try {
                List<double[]> polys = FCoastlineData.polygons();
                Path2D.Double p = new Path2D.Double(Path2D.WIND_NON_ZERO);
                for (double[] c : polys) {
                    if (c.length < 6) {
                        continue;
                    }
                    p.moveTo(c[0], MapLayer.mercator(c[1]));
                    for (int i = 2; i + 1 < c.length; i += 2) {
                        p.lineTo(c[i], MapLayer.mercator(c[i + 1]));
                    }
                    p.closePath();
                }
                coast = p;
            } catch (RuntimeException | LinkageError ex) {
                coast = null; // ohne Küstenlinie bleibt die Karte benutzbar
            }
        }
        return coast;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            int h = getHeight();
            Color sea = FColors.blend(OraLook.bg(), Color.BLACK, 0.25f);
            g2.setColor(sea);
            g2.fillRect(0, 0, w, h);
            if (fitPending && applyFit()) {
                fitPending = false;
                viewMoved();
            }
            attributionBounds.setBounds(0, 0, 0, 0);
            if (!model.hasSpace()) {
                paintHint(g2, w, h);
                return;
            }
            AffineTransform at = new AffineTransform(scale, 0, 0, -scale, w / 2.0 - cx * scale, h / 2.0 + cy * scale);
            boolean tiles = paintBasemap(g2, w, h, sea);
            // Die Küstenlinie aus FStyle ist grob (Weltübersicht). Beim Hineinzoomen blendet sie aus,
            // statt in Straßennähe eine falsche Küste zu behaupten. Unter Kacheln bleibt sie weg.
            double span = w / scale;
            float coastAlpha = (float) Math.max(0, Math.min(1, (span - 1.5) / 4.5));
            if (!tiles && model.isGeodetic() && coastAlpha > 0 && coast() != null) {
                Shape land = at.createTransformedShape(coast());
                g2.setColor(FColors.withAlpha(FColors.blend(OraLook.bg(), OraLook.surface(), 0.75f),
                        Math.round(255 * coastAlpha)));
                g2.fill(land);
                g2.setStroke(new BasicStroke(1f));
                g2.setColor(FColors.withAlpha(OraLook.muted(), Math.round(70 * coastAlpha)));
                g2.draw(land);
            }
            for (RasterLayer r : model.getRasters()) {
                if (r.isVisible() && model.fits(r)) {
                    r.paint(g2, this);
                }
            }
            paintGrid(g2, w, h);
            for (MapLayer l : model.getLayers()) {
                if (l.isVisible() && model.fits(l)) {
                    for (int row = 0; row < l.getRowCount(); row++) {
                        MapLayer.Feature f = l.getFeature(row);
                        if (f != null && inView(f, 0)) {
                            paintFeature(g2, at, f, l.colorOf(row), false);
                        }
                    }
                }
            }
            MapLayer sel = model.getSelectedLayer();
            MapLayer.Feature sf = sel == null ? null : sel.getFeature(model.getSelectedRow());
            if (sf != null && sel.isVisible() && model.fits(sel)) {
                paintFeature(g2, at, sf, sel.colorOf(model.getSelectedRow()), true);
                paintPing(g2, sf);
            }
            paintMeasure(g2);
            paintScaleBar(g2, h);
            int lift = paintAttribution(g2, w, h);
            paintCorner(g2, w, h - lift);
            if (hoverLayer != null && hoverAt != null) {
                paintPopup(g2, w, h);
            }
        } finally {
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ Kacheln

    /**
     * Zeichnet den Kachelhintergrund unter alle Ebenen: in der Stufe, die zum
     * Maßstab passt; fehlt eine Kachel noch, steht ein Ausschnitt einer
     * gröberen an ihrer Stelle. Danach dunkelt eine Fläche in der Farbe des
     * Meeres ab. Was der Ausschnitt braucht (samt einem Rand von einer Kachel),
     * geht an den Hintergrund, der es holt.
     *
     * @return {@code true}, wenn mindestens eine Kachel zu sehen ist
     */
    private boolean paintBasemap(Graphics2D g2, int w, int h, Color sea) {
        tilesDrawn = 0;
        tilesStandIn = 0;
        Basemap b = model.getBasemap();
        TileMath.Space space = model.tileSpace();
        if (!b.isEnabled() || space == null || w <= 0 || h <= 0) {
            return false;
        }
        double device = g2.getTransform().getScaleX();
        if (!(device > 0) || Double.isInfinite(device)) {
            device = 1;
        }
        int z = TileMath.zoomFor(space, scale * device, b.getSource().getMaxZoom());
        int n = 1 << z;
        double u0 = TileMath.u(space, wx(0));
        double u1 = TileMath.u(space, wx(w));
        double v0 = TileMath.v(space, wy(0));
        double v1 = TileMath.v(space, wy(h));
        if (u1 <= 0 || u0 >= 1 || v1 <= 0 || v0 >= 1) {
            b.want(new ArrayList<TileKey>(), z, 0);
            return false;
        }
        int x0 = Math.max(0, (int) Math.floor(u0 * n));
        int x1 = Math.min(n - 1, (int) Math.floor(u1 * n));
        int y0 = Math.max(0, (int) Math.floor(v0 * n));
        int y1 = Math.min(n - 1, (int) Math.floor(v1 * n));
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) > 400) {
            return false;
        }
        // erst die sichtbaren Kacheln, von der Mitte nach außen; dann der Rand
        final double mx = (u0 + u1) / 2 * n - 0.5;
        final double my = (v0 + v1) / 2 * n - 0.5;
        List<TileKey> visible = new ArrayList<TileKey>();
        for (int ty = y0; ty <= y1; ty++) {
            for (int tx = x0; tx <= x1; tx++) {
                visible.add(new TileKey(z, tx, ty));
            }
        }
        java.util.Collections.sort(visible, (a, c) -> Double.compare(Math.hypot(a.getX() - mx, a.getY() - my),
                Math.hypot(c.getX() - mx, c.getY() - my)));
        List<TileKey> wanted = new ArrayList<TileKey>(visible);
        for (int ty = y0 - 1; ty <= y1 + 1; ty++) {
            for (int tx = x0 - 1; tx <= x1 + 1; tx++) {
                if (tx < x0 || tx > x1 || ty < y0 || ty > y1) {
                    TileKey k = new TileKey(z, tx, ty);
                    if (k.isValid()) {
                        wanted.add(k);
                    }
                }
            }
        }
        Graphics2D t = (Graphics2D) g2.create();
        try {
            t.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            for (TileKey k : visible) {
                int ax = (int) Math.floor(sx(TileMath.left(space, z, k.getX())));
                int bx = (int) Math.floor(sx(TileMath.left(space, z, k.getX() + 1)));
                int ay = (int) Math.floor(sy(TileMath.top(space, z, k.getY())));
                int by = (int) Math.floor(sy(TileMath.top(space, z, k.getY() + 1)));
                java.awt.image.BufferedImage img = b.image(k);
                if (img != null) {
                    t.drawImage(img, ax, ay, bx - ax, by - ay, null);
                    tilesDrawn++;
                    continue;
                }
                // Ersatz: der passende Ausschnitt einer gröberen Kachel, vergrößert
                for (int up = 1; up <= Math.min(z, 7); up++) {
                    java.awt.image.BufferedImage parent = b.image(k.ancestor(up));
                    if (parent == null) {
                        continue;
                    }
                    int part = TileMath.SIZE >> up;
                    int px = (k.getX() & ((1 << up) - 1)) * part;
                    int py = (k.getY() & ((1 << up) - 1)) * part;
                    t.drawImage(parent, ax, ay, bx, by, px, py, px + part, py + part, null);
                    tilesStandIn++;
                    break;
                }
            }
            int dim = b.getDim();
            if (dim > 0 && tilesDrawn + tilesStandIn > 0) {
                // die ganze Fläche der Welt im Ausschnitt, auch was noch lädt: sonst flackert es hell
                int ax = (int) Math.floor(Math.max(0, sx(TileMath.x(space, 0))));
                int bx = (int) Math.ceil(Math.min(w, sx(TileMath.x(space, 1))));
                int ay = (int) Math.floor(Math.max(0, sy(TileMath.y(space, 0))));
                int by = (int) Math.ceil(Math.min(h, sy(TileMath.y(space, 1))));
                t.setColor(FColors.withAlpha(sea, Math.round(255 * 0.9f * dim / 100f)));
                t.fillRect(ax, ay, bx - ax, by - ay);
            }
        } finally {
            t.dispose();
        }
        b.want(wanted, z, visible.size());
        return tilesDrawn + tilesStandIn > 0;
    }

    /** Kacheln beim letzten Zeichnen: eigene der Stufe. */
    public int getTilesDrawn() {
        return tilesDrawn;
    }

    /** Kacheln beim letzten Zeichnen, für die eine gröbere einsprang. */
    public int getTilesStandIn() {
        return tilesStandIn;
    }

    /**
     * Die Namensnennung unten rechts, solange der Hintergrund an ist und die
     * Karte Kacheln zeigen kann: Sie steht immer da, nicht erst wenn Kacheln
     * geladen sind, und nichts liegt über ihr.
     *
     * @return wie viel höher die Zeile mit den Koordinaten rücken muss
     */
    private int paintAttribution(Graphics2D g2, int w, int h) {
        Basemap b = model.getBasemap();
        if (!b.isEnabled() || model.tileSpace() == null) {
            attributionBounds.setBounds(0, 0, 0, 0);
            return 0;
        }
        String text = b.getSource().getAttribution();
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        FontMetrics fm = g2.getFontMetrics();
        int tw = fm.stringWidth(text);
        int bw = tw + 12;
        int bh = fm.getHeight() + 4;
        int x = w - bw - 4;
        int y = h - bh - 4;
        g2.setColor(FColors.withAlpha(OraLook.bg(), 215));
        g2.fillRoundRect(x, y, bw, bh, 8, 8);
        g2.setColor(OraLook.text());
        g2.drawString(text, x + 6, y + 2 + fm.getAscent());
        attributionBounds.setBounds(x, y, bw, bh);
        return bh + 6;
    }

    private void paintHint(Graphics2D g2, int w, int h) {
        g2.setFont(OraLook.font(FFontRole.BODY));
        g2.setColor(OraLook.muted());
        boolean waiting = !model.getRasters().isEmpty();
        String[] lines = waiting ? new String[] {"Das Raster hat keine Georeferenz.", "Ohne Lage lässt es sich nicht auf die Karte legen."}
                : new String[] {"Noch keine Ebene.", "Ein Ergebnis mit Geometriespalte kommt mit F7 oder „Karte“ unter dem Grid hierher,",
                    "ein GeoRaster mit „Raster“ unter dem Grid oder aus der Rasteransicht."};
        FontMetrics fm = g2.getFontMetrics();
        int y = h / 2 - fm.getHeight() / 2;
        for (String s : lines) {
            g2.drawString(s, Math.max(8, (w - fm.stringWidth(s)) / 2), y);
            y += fm.getHeight() + 2;
        }
    }

    private void paintFeature(Graphics2D g2, AffineTransform at, MapLayer.Feature f, Color color, boolean selected) {
        Color line = selected ? OraLook.text() : color;
        if (f.area != null) {
            Shape s = at.createTransformedShape(f.area);
            g2.setColor(FColors.withAlpha(color, selected ? 150 : 70));
            g2.fill(s);
            g2.setStroke(new BasicStroke(selected ? 2.6f : 1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(line);
            g2.draw(s);
        }
        for (double[] c : f.lines) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(sx(c[0]), sy(c[1]));
            for (int i = 2; i + 1 < c.length; i += 2) {
                p.lineTo(sx(c[i]), sy(c[i + 1]));
            }
            if (selected) {
                g2.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(FColors.withAlpha(color, 130));
                g2.draw(p);
            }
            g2.setStroke(new BasicStroke(selected ? 2.8f : 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(line);
            g2.draw(p);
        }
        double r = selected ? 7 : 4.5;
        for (int i = 0; i + 1 < f.points.length; i += 2) {
            Ellipse2D.Double dot = new Ellipse2D.Double(sx(f.points[i]) - r, sy(f.points[i + 1]) - r, 2 * r, 2 * r);
            g2.setColor(color);
            g2.fill(dot);
            g2.setStroke(new BasicStroke(selected ? 2.4f : 1.2f));
            g2.setColor(selected ? OraLook.text() : FColors.blend(color, Color.BLACK, 0.55f));
            g2.draw(dot);
        }
    }

    /** Kurzes Aufleuchten um die gewählte Geometrie, damit das Auge sie findet. */
    private void paintPing(Graphics2D g2, MapLayer.Feature f) {
        long age = System.currentTimeMillis() - pingStart;
        if (age < 0 || age > PING_MS) {
            return;
        }
        float t = age / (float) PING_MS;
        double mx = sx((f.minX + f.maxX) / 2);
        double my = sy((f.minY + f.maxY) / 2);
        double r = 10 + 34 * t;
        g2.setStroke(new BasicStroke(2f));
        g2.setColor(FColors.withAlpha(OraLook.text(), (int) (170 * (1 - t))));
        g2.draw(new Ellipse2D.Double(mx - r, my - r, 2 * r, 2 * r));
    }

    private static double niceStep(double raw) {
        double pow = Math.pow(10, Math.floor(Math.log10(raw)));
        double m = raw / pow;
        return (m <= 1 ? 1 : m <= 2 ? 2 : m <= 5 ? 5 : 10) * pow;
    }

    private static String label(double v, double step) {
        int decimals = (int) Math.max(0, Math.min(6, Math.ceil(-Math.log10(step) - 1e-9)));
        String s = String.format(Locale.ROOT, "%." + decimals + "f", v);
        return s.equals("-0") ? "0" : s;
    }

    private void paintGrid(Graphics2D g2, int w, int h) {
        boolean geo = model.isGeodetic();
        double raw = 120 / scale;
        double step = 0;
        if (geo) {
            for (double s : DEGREE_STEPS) {
                step = s;
                if (s >= raw) {
                    break;
                }
            }
        } else {
            step = niceStep(raw);
        }
        if (step <= 0 || Double.isNaN(step) || Double.isInfinite(step)) {
            return;
        }
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        FontMetrics fm = g2.getFontMetrics();
        Color lineColor = FColors.withAlpha(OraLook.muted(), 38);
        Color textColor = FColors.withAlpha(OraLook.muted(), 190);
        g2.setStroke(new BasicStroke(1f));
        double x0 = Math.floor(wx(0) / step) * step;
        for (int k = 0; k < 400; k++) {
            double x = x0 + k * step;
            double px = sx(x);
            if (px > w) {
                break;
            }
            if (geo && (x < -180 - 1e-9 || x > 180 + 1e-9)) {
                continue;
            }
            g2.setColor(lineColor);
            g2.drawLine((int) px, 0, (int) px, h);
            g2.setColor(textColor);
            g2.drawString(label(x, step) + (geo ? "°" : ""), (int) px + 4, fm.getAscent() + 3);
        }
        double yLow = geo ? MapLayer.inverseMercator(wy(h)) : wy(h);
        double yHigh = geo ? MapLayer.inverseMercator(wy(0)) : wy(0);
        double y0 = Math.floor(yLow / step) * step;
        for (int k = 0; k < 400; k++) {
            double y = y0 + k * step;
            if (y > yHigh) {
                break;
            }
            if (geo && Math.abs(y) > 85) {
                continue;
            }
            double py = sy(geo ? MapLayer.mercator(y) : y);
            g2.setColor(lineColor);
            g2.drawLine(0, (int) py, w, (int) py);
            if (py > fm.getHeight() + 8 && py < h - 30) {
                g2.setColor(textColor);
                g2.drawString(label(y, step) + (geo ? "°" : ""), 5, (int) py - 3);
            }
        }
    }

    private void paintScaleBar(Graphics2D g2, int h) {
        double perUnit = 1;
        boolean geo = model.isGeodetic();
        if (geo) {
            perUnit = 111320.0 * Math.cos(Math.toRadians(MapLayer.inverseMercator(cy)));
        }
        double length = niceStep(110 / scale * perUnit);
        double px = length / perUnit * scale;
        if (px < 20 || px > 400 || Double.isNaN(px)) {
            return;
        }
        String text;
        if (geo) {
            text = length >= 1000 ? label(length / 1000, 1) + " km" : length >= 1 ? label(length, 1) + " m"
                    : label(length * 100, 1) + " cm";
        } else {
            text = label(length, length);
        }
        int x = 12;
        int y = h - 14;
        g2.setStroke(new BasicStroke(1.6f));
        g2.setColor(OraLook.text());
        g2.drawLine(x, y, x + (int) px, y);
        g2.drawLine(x, y - 4, x, y);
        g2.drawLine(x + (int) px, y - 4, x + (int) px, y);
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        g2.drawString(text, x + 4, y - 6);
    }

    /** Text unten rechts: Koordinaten unter der Maus, sonst das Koordinatensystem der Karte. */
    public void setCornerText(String text) {
        String t = text == null ? "" : text;
        if (!t.equals(cornerText)) {
            cornerText = t;
            repaint();
        }
    }

    private void paintCorner(Graphics2D g2, int w, int h) {
        if (cornerText.trim().isEmpty()) {
            return;
        }
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        FontMetrics fm = g2.getFontMetrics();
        int tw = fm.stringWidth(cornerText);
        int x = w - tw - 14;
        int y = h - 12;
        g2.setColor(FColors.withAlpha(OraLook.bg(), 190));
        g2.fillRoundRect(x - 8, y - fm.getAscent() - 4, tw + 16, fm.getHeight() + 6, 8, 8);
        g2.setColor(OraLook.muted());
        g2.drawString(cornerText, x, y);
    }

    private static String shorten(String s, int max) {
        String one = s.replace('\n', ' ').replace('\r', ' ');
        return one.length() <= max ? one : one.substring(0, max - 1) + "…";
    }

    /** Zeilen des Hinweisfelds unter der Maus: Ebene und Zeile, dann die ersten Spalten. */
    public List<String> hoverLines() {
        List<String> out = new ArrayList<String>();
        if (hoverLayer == null || hoverRow < 0 || hoverRow >= hoverLayer.getCursor().getRowCount()) {
            return out;
        }
        ResultCursor c = hoverLayer.getCursor();
        out.add(hoverLayer.getName() + " · Zeile " + (hoverRow + 1));
        Cell[] cells = c.getRow(hoverRow);
        for (int i = 0; i < cells.length && out.size() < 7; i++) {
            if (i != hoverLayer.getColumn() && !cells[i].isNull()) {
                out.add(c.getColumns().get(i).getName() + "  " + shorten(cells[i].getText(), 44));
            }
        }
        return out;
    }

    private void paintPopup(Graphics2D g2, int w, int h) {
        List<String> lines = hoverLines();
        if (lines.isEmpty()) {
            return;
        }
        g2.setFont(OraLook.font(FFontRole.CAPTION));
        FontMetrics fm = g2.getFontMetrics();
        int bw = 0;
        for (String s : lines) {
            bw = Math.max(bw, fm.stringWidth(s));
        }
        bw += 20;
        int lh = fm.getHeight() + 2;
        int bh = lines.size() * lh + 12;
        int x = hoverAt.x + 16;
        int y = hoverAt.y + 16;
        if (x + bw > w - 4) {
            x = Math.max(4, hoverAt.x - bw - 12);
        }
        if (y + bh > h - 4) {
            y = Math.max(4, hoverAt.y - bh - 12);
        }
        g2.setColor(FColors.withAlpha(Color.BLACK, 90));
        g2.fillRoundRect(x + 2, y + 3, bw, bh, 10, 10);
        g2.setColor(OraLook.surface());
        g2.fillRoundRect(x, y, bw, bh, 10, 10);
        g2.setStroke(new BasicStroke(1f));
        g2.setColor(FColors.withAlpha(hoverLayer.getColor(), 200));
        g2.drawRoundRect(x, y, bw, bh, 10, 10);
        int ty = y + 6 + fm.getAscent();
        for (int i = 0; i < lines.size(); i++) {
            g2.setColor(i == 0 ? OraLook.text() : OraLook.muted());
            g2.drawString(lines.get(i), x + 10, ty);
            ty += lh;
        }
    }
}
