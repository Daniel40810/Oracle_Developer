package com.dan.oradev.raster;

/**
 * Was die Karte über ein Raster wissen muss: Größe, Bänder, Zelltyp, Lage,
 * Koordinatensystem und wie viele Pyramidenstufen es gibt.
 */
public final class RasterMeta {

    private final String label;
    private final int rows;
    private final int cols;
    private final int bands;
    private final CellType cellType;
    private final Double noData;
    private final int maxLevel;
    private final int srid;
    private final double minX;
    private final double minY;
    private final double maxX;
    private final double maxY;
    private final boolean georeferenced;

    /**
     * @param maxLevel höchste Pyramidenstufe; -1: Die Quelle kennt keine Pyramiden
     * @param extent   minX, minY, maxX, maxY oder {@code null} ohne Georeferenz
     */
    public RasterMeta(String label, int rows, int cols, int bands, CellType cellType, Double noData, int maxLevel, int srid,
                      double[] extent) {
        this.label = label == null ? "" : label;
        this.rows = rows;
        this.cols = cols;
        this.bands = Math.max(1, bands);
        this.cellType = cellType;
        this.noData = noData;
        this.maxLevel = maxLevel;
        this.srid = Math.max(0, srid);
        this.georeferenced = extent != null && extent.length == 4 && extent[2] > extent[0] && extent[3] > extent[1];
        this.minX = georeferenced ? extent[0] : 0;
        this.minY = georeferenced ? extent[1] : 0;
        this.maxX = georeferenced ? extent[2] : cols;
        this.maxY = georeferenced ? extent[3] : rows;
    }

    public String getLabel() { return label; }
    public int getRows() { return rows; }
    public int getCols() { return cols; }
    public int getBands() { return bands; }
    public CellType getCellType() { return cellType; }
    /** Der Wert für „keine Daten" oder {@code null}. */
    public Double getNoData() { return noData; }
    /** Höchste Pyramidenstufe; 0: Es gibt nur die volle Auflösung. */
    public int getMaxLevel() { return Math.max(0, maxLevel); }
    /** {@code false} bei Quellen, die keine Pyramiden kennen (Dateien): Dort verkleinert das Programm selbst. */
    public boolean knowsPyramids() { return maxLevel >= 0; }
    public int getSrid() { return srid; }
    /** {@code false}: Das Raster hat keine Lage und kann nicht auf die Karte. */
    public boolean isGeoreferenced() { return georeferenced; }
    public double getMinX() { return minX; }
    public double getMinY() { return minY; }
    public double getMaxX() { return maxX; }
    public double getMaxY() { return maxY; }

    /** Breite einer Zelle der vollen Auflösung in Einheiten des Koordinatensystems. */
    public double cellWidth() {
        return (maxX - minX) / Math.max(1, cols);
    }

    public double cellHeight() {
        return (maxY - minY) / Math.max(1, rows);
    }

    /** Eine Zeile zum Lesen, etwa „600 × 400 · 1 Band Float32 · SRID 25832 · 2 Pyramidenstufen". */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(cols).append(" × ").append(rows).append(" · ").append(bands).append(bands == 1 ? " Band" : " Bänder");
        if (cellType != null) {
            sb.append(' ').append(cellType.gdalName());
        }
        sb.append(georeferenced ? srid > 0 ? " · SRID " + srid : " · Lage ohne SRID" : " · ohne Georeferenz");
        if (maxLevel >= 0) {
            sb.append(maxLevel == 0 ? " · ohne Pyramiden" : " · " + maxLevel + (maxLevel == 1 ? " Pyramidenstufe" : " Pyramidenstufen"));
        }
        return sb.toString();
    }
}
