package com.dan.oradev.map;

import com.dan.oradev.raster.CellType;
import com.dan.oradev.raster.RasterGrid;
import com.dan.oradev.raster.RasterMeta;
import com.dan.oradev.raster.RasterPainter;
import com.dan.oradev.raster.RasterSource;
import com.dan.oradev.raster.RasterStyle;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Eine Rasterebene der Karte. Sie hält zwei Bilder: eine Übersicht über das
 * ganze Raster und, wenn die Karte näher heran ist, einen Ausschnitt in der
 * Auflösung des Bildschirms. Beim Schieben und Zoomen fordert sie den
 * passenden Ausschnitt nach; bis er da ist, zeigt sie die Übersicht.
 */
public final class RasterLayer {

    /** So viele Zellen je Richtung hat die Übersicht höchstens. */
    static final int OVERVIEW_CELLS = 1024;
    /** Rand um den sichtbaren Ausschnitt, als Anteil seiner Breite: Kleine Schritte laden nicht neu. */
    static final double MARGIN = 0.2;

    private final String id;
    private final String name;
    private final RasterSource source;
    private final RasterMeta meta;
    private final RasterStyle style = new RasterStyle();
    private final boolean geodetic;
    private boolean visible = true;
    private RasterGrid overview;
    private RasterGrid detail;
    private BufferedImage overviewImage;
    private BufferedImage detailImage;
    private float[] range;
    private boolean loading;
    private String problem = "";
    private double[] queued;
    private int queuedLevel;
    private int generation;
    private int reads;
    private Runnable changeListener;

    /**
     * @param id Kennung der Quelle; eine neue Ebene derselben Quelle ersetzt die alte
     */
    public RasterLayer(String id, String name, RasterSource source) {
        this.id = id;
        this.name = name;
        this.source = source;
        this.meta = source.getMeta();
        this.geodetic = MapLayer.isGeodetic(meta.getSrid(), meta.getMinX(), meta.getMinY(), meta.getMaxX(), meta.getMaxY());
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public RasterSource getSource() { return source; }
    public RasterMeta getMeta() { return meta; }
    public RasterStyle getStyle() { return style; }
    public boolean isVisible() { return visible; }
    void setVisible(boolean visible) { this.visible = visible; }
    /** {@code true} bei Länge/Breite in Grad. */
    public boolean isGeodetic() { return geodetic; }
    public int getSrid() { return meta.getSrid(); }
    /** {@code true}, solange ein Ausschnitt unterwegs ist. */
    public boolean isLoading() { return loading; }
    /** Warum zuletzt nichts geladen werden konnte; leer, wenn alles gut ist. */
    public String getProblem() { return problem; }
    /** Die Übersicht oder {@code null}, solange sie lädt. */
    public RasterGrid getOverview() { return overview; }
    /** Der Ausschnitt in Bildschirmauflösung oder {@code null}. */
    public RasterGrid getDetail() { return detail; }
    /** Wie oft die Ebene bei ihrer Quelle gelesen hat (für Tests). */
    public int getReadCount() { return reads; }
    /** Wertebereich, auf den der Farbverlauf gespannt ist, oder {@code null} vor der Übersicht. */
    public float[] getRange() { return range == null ? null : range.clone(); }

    /** Ausdehnung in Kartenkoordinaten (bei Grad: Y in Mercator). */
    public double getMinX() { return meta.getMinX(); }
    public double getMaxX() { return meta.getMaxX(); }
    public double getMinY() { return geodetic ? MapLayer.mercator(meta.getMinY()) : meta.getMinY(); }
    public double getMaxY() { return geodetic ? MapLayer.mercator(meta.getMaxY()) : meta.getMaxY(); }

    void setChangeListener(Runnable r) {
        this.changeListener = r;
    }

    private void changed() {
        if (changeListener != null) {
            changeListener.run();
        }
    }

    void dispose() {
        generation++;
        changeListener = null;
        source.dispose();
    }

    // ------------------------------------------------------------------ Stil

    public void setPalette(RasterStyle.Palette p) {
        style.setPalette(p);
        restyle();
    }

    public void setHillshade(boolean on) {
        style.setHillshade(on);
        restyle();
    }

    public void setOpacity(float opacity) {
        style.setOpacity(opacity);
        changed();
    }

    /** {@code true}, wenn das Raster als Farbbild gezeichnet wird (drei Bänder); Farbverlauf und Schummerung gelten dann nicht. */
    public boolean isColorImage() {
        return meta.getBands() >= 3;
    }

    private void restyle() {
        overviewImage = overview == null ? null : render(overview);
        detailImage = detail == null ? null : render(detail);
        changed();
    }

    private BufferedImage render(RasterGrid g) {
        double unitX = 1;
        double unitY = 1;
        if (geodetic) {
            double lat = (g.getMinY() + g.getMaxY()) / 2;
            unitY = 111320.0;
            unitX = 111320.0 * Math.max(0.05, Math.cos(Math.toRadians(lat)));
        }
        // Grobe Stufen glätten das Gelände; die Überhöhung hält das Relief lesbar
        double exaggeration = Math.pow(2, g.getLevel() / 2.0);
        return RasterPainter.render(g, style, range, meta.getCellType() == CellType.U8, unitX, unitY, exaggeration);
    }

    // ------------------------------------------------------------------ Laden

    /** Die Stufe, auf der das ganze Raster in die Übersicht passt. */
    int overviewLevel() {
        int level = 0;
        while ((Math.max(meta.getCols(), meta.getRows()) >> level) > OVERVIEW_CELLS) {
            level++;
        }
        return level;
    }

    /** Die Stufe, deren Zellen etwa so groß sind wie ein Bildpunkt. */
    int levelFor(double unitsPerPixel) {
        double ratio = unitsPerPixel / meta.cellWidth();
        if (!(ratio > 1)) {
            return 0;
        }
        return (int) Math.max(0, Math.min(30, Math.floor(Math.log(ratio) / Math.log(2) + 0.5)));
    }

    /** Lädt die Übersicht; einmal, beim Anlegen der Ebene. */
    void start() {
        if (overview != null || loading || !meta.isGeoreferenced()) {
            return;
        }
        request(overviewLevel(), meta.getMinX(), meta.getMinY(), meta.getMaxX(), meta.getMaxY(), true);
    }

    /**
     * Sorgt dafür, dass der sichtbare Ausschnitt in passender Auflösung da ist.
     *
     * @param minX          das Fenster in Koordinaten des Rasters (bei Grad: Länge und Breite)
     * @param unitsPerPixel Koordinateneinheiten je Bildpunkt
     */
    public void ensure(double minX, double minY, double maxX, double maxY, double unitsPerPixel) {
        if (!meta.isGeoreferenced() || (overview == null && (loading || problem.isEmpty()))) {
            return;
        }
        int want = levelFor(unitsPerPixel);
        // Ließ sich die Übersicht nicht laden (großes Raster ohne Pyramiden), zählt allein der Ausschnitt
        if (overview != null && want >= overview.getLevel()) {
            if (detail != null) {
                detail = null;
                detailImage = null;
                changed();
            }
            queued = null;
            return;
        }
        double x0 = Math.max(minX, meta.getMinX());
        double x1 = Math.min(maxX, meta.getMaxX());
        double y0 = Math.max(minY, meta.getMinY());
        double y1 = Math.min(maxY, meta.getMaxY());
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        double eps = meta.cellWidth() * 1e-6;
        if (detail != null && detail.getLevel() <= want && detail.getMinX() <= x0 + eps && detail.getMaxX() >= x1 - eps
                && detail.getMinY() <= y0 + eps && detail.getMaxY() >= y1 - eps) {
            queued = null;
            return;
        }
        double mx = (maxX - minX) * MARGIN;
        double my = (maxY - minY) * MARGIN;
        double[] window = {Math.max(meta.getMinX(), minX - mx), Math.max(meta.getMinY(), minY - my),
            Math.min(meta.getMaxX(), maxX + mx), Math.min(meta.getMaxY(), maxY + my)};
        if (loading) {
            queued = window;
            queuedLevel = want;
            return;
        }
        request(want, window[0], window[1], window[2], window[3], false);
    }

    private void request(final int level, double minX, double minY, double maxX, double maxY, final boolean forOverview) {
        loading = true;
        reads++;
        final int gen = generation;
        changed();
        source.read(level, minX, minY, maxX, maxY, new RasterSource.Callback() {
            @Override
            public void done(RasterGrid grid) {
                if (gen != generation) {
                    return;
                }
                loading = false;
                problem = "";
                if (grid != null && grid.getRows() > 0 && grid.getCols() > 0) {
                    if (forOverview) {
                        overview = grid;
                        range = RasterPainter.range(grid);
                        overviewImage = render(grid);
                    } else {
                        if (range == null) {
                            range = RasterPainter.range(grid);
                        }
                        detail = grid;
                        detailImage = render(grid);
                    }
                } else if (forOverview) {
                    problem = "Das Raster liefert keine Zellen";
                }
                next();
            }

            @Override
            public void failed(String text) {
                if (gen != generation) {
                    return;
                }
                loading = false;
                problem = text == null ? "Lesen fehlgeschlagen" : text;
                queued = null;
                changed();
            }
        });
    }

    private void next() {
        double[] q = queued;
        queued = null;
        if (q != null) {
            request(queuedLevel, q[0], q[1], q[2], q[3], false);
        } else {
            changed();
        }
    }

    // ------------------------------------------------------------------ Werte

    /**
     * Die Zellwerte an einer Stelle, aus dem feinsten Bild, das dort Daten hat.
     *
     * @param x Koordinaten des Rasters (bei Grad: Länge und Breite)
     * @return je Band ein Wert oder {@code null} außerhalb oder ohne Daten
     */
    public float[] valueAt(double x, double y) {
        float[] v = valueAt(detail, x, y);
        return v != null ? v : valueAt(overview, x, y);
    }

    private static float[] valueAt(RasterGrid g, double x, double y) {
        if (g == null || x < g.getMinX() || x >= g.getMaxX() || y <= g.getMinY() || y > g.getMaxY()) {
            return null;
        }
        int col = Math.min(g.getCols() - 1, (int) ((x - g.getOriginX()) / g.getCellWidth()));
        int row = Math.min(g.getRows() - 1, (int) ((g.getOriginY() - y) / g.getCellHeight()));
        float[] out = new float[g.getBandCount()];
        boolean any = false;
        for (int b = 0; b < out.length; b++) {
            out[b] = g.value(b, row, col);
            any |= !g.isNoData(out[b]);
        }
        return any ? out : null;
    }

    // ------------------------------------------------------------------ Zeichnen

    /** Zeichnet die Ebene in die Karte. */
    void paint(Graphics2D g2, MapCanvas c) {
        Composite old = g2.getComposite();
        Object oldHint = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        if (style.getOpacity() < 1f) {
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, style.getOpacity()));
        }
        try {
            if (overviewImage == null) {
                paintFrame(g2, c);
            }
            paint(g2, c, overview, overviewImage);
            paint(g2, c, detail, detailImage);
        } finally {
            g2.setComposite(old);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    oldHint == null ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : oldHint);
        }
    }

    /** Solange es kein Bild gibt, zeigt ein gestrichelter Rahmen, wo das Raster liegt. */
    private void paintFrame(Graphics2D g2, MapCanvas c) {
        int x0 = (int) Math.round(c.sx(getMinX()));
        int x1 = (int) Math.round(c.sx(getMaxX()));
        int y0 = (int) Math.round(c.sy(getMaxY()));
        int y1 = (int) Math.round(c.sy(getMinY()));
        if (x1 - x0 < 2 || y1 - y0 < 2 || x1 < 0 || y1 < 0 || x0 > c.getWidth() || y0 > c.getHeight()) {
            return;
        }
        java.awt.Stroke old = g2.getStroke();
        g2.setStroke(new java.awt.BasicStroke(1.2f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 1f,
                new float[] {6f, 5f}, 0f));
        g2.setColor(com.dan.fstyle.FColors.withAlpha(com.dan.oradev.app.OraLook.muted(), 170));
        // weit außerhalb liegende Kanten kappen: Sehr große Zahlen zeichnet Java2D unzuverlässig
        g2.drawRect(Math.max(-5, x0), Math.max(-5, y0), Math.min(c.getWidth() + 5, x1) - Math.max(-5, x0),
                Math.min(c.getHeight() + 5, y1) - Math.max(-5, y0));
        g2.setStroke(old);
    }

    private void paint(Graphics2D g2, MapCanvas c, RasterGrid g, BufferedImage img) {
        if (g == null || img == null) {
            return;
        }
        int w = c.getWidth();
        int h = c.getHeight();
        // sichtbare Spalten
        double left = c.wx(0);
        double right = c.wx(w);
        int col0 = (int) Math.max(0, Math.floor((left - g.getOriginX()) / g.getCellWidth()));
        int col1 = (int) Math.min(g.getCols(), Math.ceil((right - g.getOriginX()) / g.getCellWidth()));
        if (col1 <= col0) {
            return;
        }
        int dx0 = (int) Math.round(c.sx(g.getOriginX() + col0 * g.getCellWidth()));
        int dx1 = (int) Math.round(c.sx(g.getOriginX() + col1 * g.getCellWidth()));
        double cellPx = g.getCellWidth() * c.getScale();
        if (!geodetic) {
            double top = c.wy(0);
            double bottom = c.wy(h);
            int row0 = (int) Math.max(0, Math.floor((g.getOriginY() - top) / g.getCellHeight()));
            int row1 = (int) Math.min(g.getRows(), Math.ceil((g.getOriginY() - bottom) / g.getCellHeight()));
            if (row1 <= row0) {
                return;
            }
            int dy0 = (int) Math.round(c.sy(g.getOriginY() - row0 * g.getCellHeight()));
            int dy1 = (int) Math.round(c.sy(g.getOriginY() - row1 * g.getCellHeight()));
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, cellPx > 4 ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                    : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, dx0, dy0, dx1, dy1, col0, row0, col1, row1, null);
            return;
        }
        // Grad: Die Zeilen liegen in der Breite gleichmäßig, die Karte zeichnet Mercator.
        // Deshalb in Streifen zeichnen, jeder so flach, dass die Verzerrung in ihm unter einem Bildpunkt bleibt.
        double topLat = MapLayer.inverseMercator(c.wy(0));
        double bottomLat = MapLayer.inverseMercator(c.wy(h));
        int row0 = (int) Math.max(0, Math.floor((g.getOriginY() - topLat) / g.getCellHeight()));
        int row1 = (int) Math.min(g.getRows(), Math.ceil((g.getOriginY() - bottomLat) / g.getCellHeight()));
        if (row1 <= row0) {
            return;
        }
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int strip = (int) Math.max(1, Math.floor(8 / Math.max(1e-9, cellPx)));
        for (int r = row0; r < row1; r += strip) {
            int r2 = Math.min(row1, r + strip);
            int dy0 = (int) Math.round(c.sy(MapLayer.mercator(g.getOriginY() - r * g.getCellHeight())));
            int dy1 = (int) Math.round(c.sy(MapLayer.mercator(g.getOriginY() - r2 * g.getCellHeight())));
            if (dy1 > dy0) {
                g2.drawImage(img, dx0, dy0, dx1, dy1, col0, r, col1, r2, null);
            }
        }
    }
}
