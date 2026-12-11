package com.dan.oradev.raster;

/**
 * Ein gelesener Ausschnitt eines Rasters: die Zellwerte je Band und wo der
 * Ausschnitt liegt. Die Werte sind {@code float}; das trägt 8 und 16 Bit
 * genau und reicht für die Darstellung auch der breiteren Typen.
 */
public final class RasterGrid {

    private final int rows;
    private final int cols;
    private final float[][] bands;
    private final double originX;
    private final double originY;
    private final double cellWidth;
    private final double cellHeight;
    private final Double noData;
    private final int level;

    /**
     * @param bands      je Band die Werte zeilenweise, oberste Zeile zuerst
     * @param originX    X der linken Kante
     * @param originY    Y der oberen Kante
     * @param cellWidth  Breite einer Zelle dieses Ausschnitts in Einheiten des Koordinatensystems
     * @param level      die Auflösungsstufe: Eine Zelle fasst 2 hoch level Zellen der vollen Auflösung je Richtung
     */
    public RasterGrid(int rows, int cols, float[][] bands, double originX, double originY, double cellWidth,
                      double cellHeight, Double noData, int level) {
        this.rows = rows;
        this.cols = cols;
        this.bands = bands;
        this.originX = originX;
        this.originY = originY;
        this.cellWidth = cellWidth;
        this.cellHeight = cellHeight;
        this.noData = noData;
        this.level = level;
    }

    public int getRows() { return rows; }
    public int getCols() { return cols; }
    public int getBandCount() { return bands.length; }
    public float[] getBand(int index) { return bands[index]; }
    public double getOriginX() { return originX; }
    public double getOriginY() { return originY; }
    public double getCellWidth() { return cellWidth; }
    public double getCellHeight() { return cellHeight; }
    public Double getNoData() { return noData; }
    public int getLevel() { return level; }

    public double getMinX() { return originX; }
    public double getMaxX() { return originX + cols * cellWidth; }
    public double getMaxY() { return originY; }
    public double getMinY() { return originY - rows * cellHeight; }

    public float value(int band, int row, int col) {
        return bands[band][row * cols + col];
    }

    /** {@code true}, wenn der Wert „keine Daten" bedeutet (auch NaN). */
    public boolean isNoData(float v) {
        return Float.isNaN(v) || (noData != null && v == noData.floatValue());
    }

    /** Kleinster und größter Wert eines Bands ohne die Zellen ohne Daten; {@code null}, wenn es keine gültige Zelle gibt. */
    public float[] range(int band) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (float v : bands[band]) {
            if (!isNoData(v) && !Float.isInfinite(v)) {
                if (v < min) {
                    min = v;
                }
                if (v > max) {
                    max = v;
                }
            }
        }
        return min > max ? null : new float[] {min, max};
    }
}
