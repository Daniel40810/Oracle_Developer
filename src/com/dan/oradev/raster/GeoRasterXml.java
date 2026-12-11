package com.dan.oradev.raster;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest aus den XML-Metadaten eines GeoRaster, was die Karte braucht:
 * Zelltyp, Größe, Bänder, Pyramidenstufen, NODATA. Gelesen wird mit Mustern
 * statt mit einem XML-Leser: Die Angaben stehen je einmal im Text, und so
 * bleibt das Programm ohne die XML-Bibliotheken von Oracle.
 */
public final class GeoRasterXml {

    private static final Pattern CELL_DEPTH = Pattern.compile("<cellDepth>\\s*([^<\\s]+)");
    private static final Pattern DIMENSION =
            Pattern.compile("<dimensionSize\\s+type\\s*=\\s*\"(ROW|COLUMN|BAND)\"\\s*>\\s*<size>\\s*(\\d+)");
    private static final Pattern MAX_LEVEL = Pattern.compile("<maxLevel>\\s*(\\d+)");
    private static final Pattern NODATA = Pattern.compile("<NODATA>\\s*(?:<value>\\s*)?([-+0-9.eE]+)");
    private static final Pattern COMPRESSION = Pattern.compile("<compression>\\s*<type>\\s*([^<\\s]+)");
    private static final Pattern ULT =
            Pattern.compile("<ULTCoordinate>\\s*<row>\\s*(-?\\d+)\\s*</row>\\s*<column>\\s*(-?\\d+)");

    private String cellDepth = "";
    private int rows;
    private int cols;
    private int bands = 1;
    private int maxLevel;
    private Double noData;
    private String compression = "";
    private long ultRow;
    private long ultCol;

    private GeoRasterXml() { }

    /**
     * Liest die Metadaten.
     *
     * @throws IllegalArgumentException wenn Größe oder Zelltyp fehlen
     */
    public static GeoRasterXml parse(String xml) {
        String s = xml == null ? "" : xml;
        GeoRasterXml x = new GeoRasterXml();
        Matcher m = CELL_DEPTH.matcher(s);
        if (m.find()) {
            x.cellDepth = m.group(1);
        }
        m = DIMENSION.matcher(s);
        while (m.find()) {
            int size = Integer.parseInt(m.group(2));
            if ("ROW".equals(m.group(1))) {
                x.rows = size;
            } else if ("COLUMN".equals(m.group(1))) {
                x.cols = size;
            } else {
                x.bands = size;
            }
        }
        m = MAX_LEVEL.matcher(s);
        if (m.find()) {
            x.maxLevel = Integer.parseInt(m.group(1));
        }
        m = NODATA.matcher(s);
        if (m.find()) {
            try {
                x.noData = Double.valueOf(m.group(1));
            } catch (NumberFormatException ex) {
                x.noData = null;
            }
        }
        m = COMPRESSION.matcher(s);
        if (m.find()) {
            x.compression = m.group(1);
        }
        m = ULT.matcher(s);
        if (m.find()) {
            x.ultRow = Long.parseLong(m.group(1));
            x.ultCol = Long.parseLong(m.group(2));
        }
        if (x.rows <= 0 || x.cols <= 0) {
            throw new IllegalArgumentException("Die Metadaten des GeoRaster nennen keine Größe");
        }
        if (CellType.ofOracle(x.cellDepth) == null) {
            throw new IllegalArgumentException("Unbekannter Zelltyp in den Metadaten: „" + x.cellDepth + "“");
        }
        return x;
    }

    /** Der Zelltyp, wie Oracle ihn nennt, etwa {@code 32BIT_REAL}. */
    public String getCellDepth() { return cellDepth; }
    public CellType getCellType() { return CellType.ofOracle(cellDepth); }
    public int getRows() { return rows; }
    public int getCols() { return cols; }
    public int getBands() { return bands; }
    public int getMaxLevel() { return maxLevel; }
    public Double getNoData() { return noData; }
    public String getCompression() { return compression; }
    /** Zeile der linken oberen Zelle im Zellraum; fast immer 0. */
    public long getUltRow() { return ultRow; }
    public long getUltCol() { return ultCol; }
}
