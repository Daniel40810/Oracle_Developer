package com.dan.oradev.map;

import com.dan.oradev.geo.Geometry;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.awt.Color;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.dan.oradev.raster.RasterStyle;
import java.sql.Types;

/**
 * Eine Kartenebene: die Geometrien eines Abfrageergebnisses. Die Ebene hört
 * dem Ergebnis zu und wächst mit, wenn das Grid Zeilen nachlädt; ihre
 * Zeilennummern sind die des Ergebnisses.
 */
public final class MapLayer implements ResultCursor.Listener {

    /** Bekannte geografische Koordinatensysteme (Länge/Breite in Grad). */
    private static final Set<Integer> GEODETIC = new HashSet<Integer>(Arrays.asList(
            8307, 4326, 4258, 4269, 4267, 4283, 4230, 4314, 4979, 8192, 8265, 8199, 8237, 8246, 8260));

    /** Eine Zeile mit Geometrie, vorbereitet in Kartenkoordinaten. */
    public static final class Feature {
        final Geometry geometry;
        final Path2D.Double area;
        final List<double[]> lines = new ArrayList<double[]>();
        double[] points = new double[0];
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        Feature(Geometry geometry, boolean hasArea) {
            this.geometry = geometry;
            this.area = hasArea ? new Path2D.Double(Path2D.WIND_EVEN_ODD) : null;
        }

        public Geometry getGeometry() { return geometry; }

        void grow(double x, double y) {
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
    }

    private final String id;
    private final String name;
    private final ResultCursor cursor;
    private final int column;
    private final List<Feature> features = new ArrayList<Feature>();
    private Color color;
    private boolean visible = true;
    private int featureCount;
    private boolean spaceKnown;
    private boolean geodetic;
    private int srid;
    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;
    private Runnable changeListener;
    /** Spalte, nach der die Objekte gefärbt werden, oder -1 (einfarbig). */
    private int colorColumn = -1;
    private RasterStyle.Palette palette = RasterStyle.Palette.SPECTRUM;
    private double colorMin = Double.NaN;
    private double colorMax = Double.NaN;

    /**
     * @param id     Kennung der Quelle („SQL 1", „DEMO.NETWORK_EDGES"); eine neue Ebene derselben Quelle ersetzt die alte
     * @param column Index der Geometriespalte im Ergebnis
     */
    public MapLayer(String id, String name, ResultCursor cursor, int column, Color color) {
        this.id = id;
        this.name = name;
        this.cursor = cursor;
        this.column = column;
        this.color = color;
        cursor.addListener(this);
        sync();
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public ResultCursor getCursor() { return cursor; }
    public int getColumn() { return column; }
    public Color getColor() { return color; }
    public void setColor(Color color) { this.color = color; }
    public boolean isVisible() { return visible; }

    // ---- Farbe nach Spalte

    /** Spalte, nach deren Wert die Objekte gefärbt werden, oder -1 (alle in {@link #getColor()}). */
    public int getColorColumn() { return colorColumn; }

    /** Name der Farbspalte oder {@code null}. */
    public String getColorColumnName() {
        return colorColumn < 0 ? null : cursor.getColumns().get(colorColumn).getName();
    }

    public RasterStyle.Palette getPalette() { return palette; }

    /** Kleinster Wert der Farbspalte in den geladenen Zeilen ({@code NaN} ohne Werte). */
    public double getColorMin() { return colorMin; }

    /** Größter Wert der Farbspalte in den geladenen Zeilen. */
    public double getColorMax() { return colorMax; }

    /**
     * Färbt die Objekte nach einer Zahlenspalte: der kleinste Wert am Anfang
     * des Farbverlaufs, der größte am Ende. {@code column} -1: wieder einfarbig.
     */
    public void setColorBy(int column, RasterStyle.Palette p) {
        colorColumn = column >= 0 && column < cursor.getColumns().size() ? column : -1;
        if (p != null) {
            palette = p;
        }
        colorRange();
        if (changeListener != null) {
            changeListener.run();
        }
    }

    /** Wie {@link #setColorBy(int, RasterStyle.Palette)} über den Spaltennamen; {@code false}, wenn es die Spalte nicht gibt. */
    public boolean setColorBy(String column, RasterStyle.Palette p) {
        int c = column == null ? -1 : cursor.columnNamed(column);
        if (c < 0 || !isNumeric(c)) {
            return false;
        }
        setColorBy(c, p);
        return true;
    }

    /** Die Zahlenspalten des Ergebnisses (für „Farbe nach Spalte“). */
    public List<Integer> numericColumns() {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < cursor.getColumns().size(); i++) {
            if (i != column && isNumeric(i)) {
                out.add(i);
            }
        }
        return out;
    }

    private boolean isNumeric(int c) {
        switch (cursor.getColumns().get(c).getSqlType()) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.SMALLINT:
            case Types.BIGINT:
            case Types.TINYINT:
            case Types.FLOAT:
            case Types.REAL:
            case Types.DOUBLE:
            case 100: // BINARY_FLOAT
            case 101: // BINARY_DOUBLE
                return true;
            default:
                return false;
        }
    }

    private double value(int row) {
        if (colorColumn < 0 || row < 0 || row >= cursor.getRowCount()) {
            return Double.NaN;
        }
        Cell[] cells = cursor.getRow(row);
        if (colorColumn >= cells.length || cells[colorColumn].isNull()) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(cells[colorColumn].getText().trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private void colorRange() {
        colorMin = Double.NaN;
        colorMax = Double.NaN;
        for (int r = 0; r < cursor.getRowCount(); r++) {
            double v = value(r);
            if (!Double.isNaN(v)) {
                colorMin = Double.isNaN(colorMin) ? v : Math.min(colorMin, v);
                colorMax = Double.isNaN(colorMax) ? v : Math.max(colorMax, v);
            }
        }
    }

    /** Anteil einer Zeile im Farbverlauf (0 … 1) oder {@code NaN} ohne Wert bzw. einfarbig. */
    public double colorShare(int row) {
        double v = value(row);
        if (Double.isNaN(v) || Double.isNaN(colorMin)) {
            return Double.NaN;
        }
        return colorMax > colorMin ? (v - colorMin) / (colorMax - colorMin) : 1.0;
    }

    /** Die Farbe, in der eine Zeile gezeichnet wird; ohne Wert in der Farbspalte grau. */
    public Color colorOf(int row) {
        if (colorColumn < 0) {
            return color;
        }
        double t = colorShare(row);
        return Double.isNaN(t) ? new Color(0x8A9199) : palette.color(t);
    }
    public void setVisible(boolean visible) { this.visible = visible; }

    /** Zeilen des Ergebnisses, die schon geladen sind. */
    public int getRowCount() { return features.size(); }

    /** Zeilen mit darstellbarer Geometrie. */
    public int getFeatureCount() { return featureCount; }

    /** Die Geometrie einer Zeile oder {@code null}. */
    public Feature getFeature(int row) {
        return row >= 0 && row < features.size() ? features.get(row) : null;
    }

    /** {@code true}, sobald die erste Geometrie gelesen ist und damit das Koordinatensystem feststeht. */
    public boolean isSpaceKnown() { return spaceKnown; }

    /** {@code true} bei Länge/Breite in Grad; die Karte zeichnet dann in Mercator. */
    public boolean isGeodetic() { return geodetic; }

    public int getSrid() { return srid; }
    public boolean hasBounds() { return minX <= maxX; }
    public double getMinX() { return minX; }
    public double getMinY() { return minY; }
    public double getMaxX() { return maxX; }
    public double getMaxY() { return maxY; }

    void setChangeListener(Runnable r) {
        this.changeListener = r;
    }

    /** Löst die Ebene vom Ergebnis. */
    void dispose() {
        cursor.removeListener(this);
        changeListener = null;
    }

    @Override
    public void rowsAdded(int firstRow, int lastRow) {
        sync();
        if (colorColumn >= 0) {
            colorRange();
        }
        if (changeListener != null) {
            changeListener.run();
        }
    }

    @Override
    public void stateChanged() {
        if (changeListener != null) {
            changeListener.run();
        }
    }

    @Override
    public void rowsChanged(int firstRow, int lastRow) {
        if (colorColumn >= 0) {
            colorRange();
            if (changeListener != null) {
                changeListener.run();
            }
        }
    }

    /** Mercator-Breite in Grad; jenseits von 85 Grad wird gekappt. */
    static double mercator(double lat) {
        double l = Math.max(-85.0, Math.min(85.0, lat));
        return Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(l) / 2)));
    }

    static double inverseMercator(double y) {
        return Math.toDegrees(2 * Math.atan(Math.exp(Math.toRadians(y))) - Math.PI / 2);
    }

    private static boolean looksGeodetic(Geometry g) {
        return isGeodetic(g.getSrid(), g.getMinX(), g.getMinY(), g.getMaxX(), g.getMaxY());
    }

    /** {@code true}, wenn ein SRID Länge/Breite in Grad meint; bei unbekannter Nummer entscheidet die Ausdehnung. */
    static boolean isGeodetic(int srid, double minX, double minY, double maxX, double maxY) {
        if (srid == 0) {
            return false;
        }
        if (GEODETIC.contains(srid)) {
            return true;
        }
        // Unbekanntes SRID: Grad, wenn die Werte in den Gradbereich passen
        return minX >= -180 && maxX <= 180 && minY >= -90 && maxY <= 90;
    }

    private void sync() {
        for (int row = features.size(); row < cursor.getRowCount(); row++) {
            Cell[] cells = cursor.getRow(row);
            Geometry g = column < cells.length ? cells[column].getGeometry() : null;
            if (g == null || g.isEmpty()) {
                features.add(null);
                continue;
            }
            if (!spaceKnown) {
                spaceKnown = true;
                geodetic = looksGeodetic(g);
                srid = g.getSrid();
            }
            Feature f = build(g);
            features.add(f);
            featureCount++;
            minX = Math.min(minX, f.minX);
            minY = Math.min(minY, f.minY);
            maxX = Math.max(maxX, f.maxX);
            maxY = Math.max(maxY, f.maxY);
        }
    }

    private Feature build(Geometry g) {
        boolean hasArea = false;
        int pointValues = 0;
        for (Geometry.Part p : g.getParts()) {
            hasArea |= p.getType() == Geometry.Part.Type.RING;
            if (p.getType() == Geometry.Part.Type.POINT) {
                pointValues += p.getXy().length;
            }
        }
        Feature f = new Feature(g, hasArea);
        f.points = new double[pointValues];
        int at = 0;
        for (Geometry.Part p : g.getParts()) {
            double[] src = p.getXy();
            double[] w = new double[src.length];
            for (int i = 0; i + 1 < src.length; i += 2) {
                w[i] = src[i];
                w[i + 1] = geodetic ? mercator(src[i + 1]) : src[i + 1];
                f.grow(w[i], w[i + 1]);
            }
            switch (p.getType()) {
                case POINT:
                    System.arraycopy(w, 0, f.points, at, w.length);
                    at += w.length;
                    break;
                case LINE:
                    f.lines.add(w);
                    break;
                default:
                    f.area.moveTo(w[0], w[1]);
                    for (int i = 2; i + 1 < w.length; i += 2) {
                        f.area.lineTo(w[i], w[i + 1]);
                    }
                    f.area.closePath();
                    break;
            }
        }
        return f;
    }
}
