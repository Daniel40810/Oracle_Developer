package com.dan.oradev.raster;

import com.dan.oradev.gdal.Json;

import java.io.File;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Was über eine Rasterdatei bekannt ist: Größe, Bänder, Zelltyp,
 * Koordinatensystem, Lage. Die Angaben kommen aus {@code gdalinfo -json}
 * oder, ohne GDAL, aus dem Kopf einer TIFF-Datei ({@link TiffTags}).
 */
public final class RasterFile {

    /** Ein Band der Datei. */
    public static final class Band {
        private final int number;
        private final String type;
        private final Double noData;
        private final String color;
        private final int blockWidth;
        private final int blockHeight;

        public Band(int number, String type, Double noData, String color, int blockWidth, int blockHeight) {
            this.number = number;
            this.type = type == null ? "" : type;
            this.noData = noData;
            this.color = color == null ? "" : color;
            this.blockWidth = blockWidth;
            this.blockHeight = blockHeight;
        }

        public int getNumber() { return number; }
        /** Zelltyp in der Schreibweise von GDAL, etwa {@code Float32} oder {@code Byte}. */
        public String getType() { return type; }
        public Double getNoData() { return noData; }
        public String getColor() { return color; }
        public int getBlockWidth() { return blockWidth; }
        public int getBlockHeight() { return blockHeight; }
    }

    /** EPSG-Kennung an der Wurzel eines WKT, in der alten wie der neuen Schreibweise. */
    private static final Pattern ROOT_EPSG =
            Pattern.compile("(?:ID|AUTHORITY)\\[\\s*\"EPSG\"\\s*,\\s*\"?(\\d+)\"?\\s*\\]\\s*\\]\\s*$");
    private static final Pattern FIRST_NAME = Pattern.compile("^\\s*[A-Z_0-9]+\\[\\s*\"([^\"]*)\"");

    private final File file;
    private final String source;
    private String driver = "";
    private String driverTitle = "";
    private int width;
    private int height;
    private final List<Band> bands = new ArrayList<Band>();
    private int epsg;
    private String crsName = "";
    private double[] geoTransform;
    private String compression = "";
    private String interleave = "";
    private boolean tiled;
    private boolean bigTiff;

    public RasterFile(File file, String source) {
        this.file = file;
        this.source = source == null ? "" : source;
    }

    /**
     * Liest die Antwort von {@code gdalinfo -json}.
     *
     * @param source wer die Auskunft gab, etwa „GDAL 3.11.3"
     * @throws IllegalArgumentException wenn der Text kein JSON ist oder keine Größe nennt
     */
    public static RasterFile fromGdalJson(File file, String json, String source) {
        // vor dem JSON können Warnungen stehen
        int start = json == null ? -1 : json.indexOf('{');
        if (start < 0) {
            throw new IllegalArgumentException("gdalinfo lieferte kein JSON");
        }
        Object root = Json.parse(json.substring(start, json.lastIndexOf('}') + 1));
        RasterFile f = new RasterFile(file, source);
        f.driver = nz(Json.text(root, "driverShortName"));
        f.driverTitle = nz(Json.text(root, "driverLongName"));
        double[] size = Json.numbers(root, "size");
        if (size == null || size.length < 2) {
            throw new IllegalArgumentException("gdalinfo nennt keine Größe: keine Rasterdatei?");
        }
        f.width = (int) size[0];
        f.height = (int) size[1];
        for (Object b : Json.list(root, "bands")) {
            Double no = Json.number(b, "noDataValue");
            Double nr = Json.number(b, "band");
            double[] block = Json.numbers(b, "block");
            f.bands.add(new Band(nr == null ? f.bands.size() + 1 : nr.intValue(), Json.text(b, "type"), no,
                    Json.text(b, "colorInterpretation"), block != null && block.length > 1 ? (int) block[0] : 0,
                    block != null && block.length > 1 ? (int) block[1] : 0));
        }
        String wkt = nz(Json.text(root, "coordinateSystem", "wkt"));
        Double stac = Json.number(root, "stac", "proj:epsg");
        if (stac != null && stac > 0) {
            f.epsg = stac.intValue();
        } else {
            Matcher m = ROOT_EPSG.matcher(wkt.trim());
            f.epsg = m.find() ? Integer.parseInt(m.group(1)) : 0;
        }
        Matcher n = FIRST_NAME.matcher(wkt);
        f.crsName = n.find() ? n.group(1) : "";
        double[] gt = Json.numbers(root, "geoTransform");
        // ohne Georeferenz meldet GDAL die Einheitsabbildung
        if (gt != null && gt.length == 6 && !(gt[0] == 0 && gt[1] == 1 && gt[2] == 0 && gt[3] == 0 && gt[4] == 0
                && Math.abs(gt[5]) == 1)) {
            f.geoTransform = gt;
        }
        f.compression = nz(Json.text(root, "metadata", "IMAGE_STRUCTURE", "COMPRESSION"));
        f.interleave = nz(Json.text(root, "metadata", "IMAGE_STRUCTURE", "INTERLEAVE"));
        if (!f.bands.isEmpty()) {
            Band first = f.bands.get(0);
            // Streifen sind so breit wie das Bild; alles Schmalere sind Kacheln
            f.tiled = first.getBlockWidth() > 0 && first.getBlockWidth() < f.width;
        }
        return f;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    // ------------------------------------------------------------------ Angaben

    public File getFile() { return file; }
    /** Wer die Auskunft gab: eine GDAL-Installation oder der TIFF-Kopf. */
    public String getSource() { return source; }
    /** Kurzname des Formats in GDAL, etwa {@code GTiff}. */
    public String getDriver() { return driver; }
    public String getDriverTitle() { return driverTitle; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public List<Band> getBands() { return Collections.unmodifiableList(bands); }
    /** EPSG-Nummer des Koordinatensystems; 0, wenn die Datei keine nennt. */
    public int getEpsg() { return epsg; }
    public String getCrsName() { return crsName; }
    public String getCompression() { return compression; }
    public String getInterleave() { return interleave; }
    public boolean isTiled() { return tiled; }
    public boolean isBigTiff() { return bigTiff; }

    void setDriver(String shortName, String title) {
        driver = shortName;
        driverTitle = title;
    }

    void setSize(int w, int h) {
        width = w;
        height = h;
    }

    void addBand(Band b) { bands.add(b); }
    void setEpsg(int code) { epsg = code; }
    void setCrsName(String name) { crsName = nz(name); }
    void setGeoTransform(double[] gt) { geoTransform = gt; }
    void setCompression(String c) { compression = nz(c); }
    void setInterleave(String i) { interleave = nz(i); }
    void setTiled(boolean t) { tiled = t; }
    void setBigTiff(boolean b) { bigTiff = b; }

    /**
     * Die sechs Zahlen, die Spalte und Zeile auf Koordinaten abbilden, bezogen
     * auf die linke obere Ecke der Zelle:
     * {@code x = g[0] + spalte*g[1] + zeile*g[2]}, {@code y = g[3] + spalte*g[4] + zeile*g[5]}.
     * {@code null}, wenn die Datei keine Lage hat.
     */
    public double[] getGeoTransform() {
        return geoTransform == null ? null : geoTransform.clone();
    }

    public boolean isGeoreferenced() {
        return geoTransform != null;
    }

    /** Ausdehnung als minX, minY, maxX, maxY; {@code null} ohne Lage. */
    public double[] getExtent() {
        if (geoTransform == null) {
            return null;
        }
        double[] g = geoTransform;
        double[] xs = new double[4];
        double[] ys = new double[4];
        int k = 0;
        for (int col : new int[] {0, width}) {
            for (int row : new int[] {0, height}) {
                xs[k] = g[0] + col * g[1] + row * g[2];
                ys[k] = g[3] + col * g[4] + row * g[5];
                k++;
            }
        }
        double minX = xs[0];
        double maxX = xs[0];
        double minY = ys[0];
        double maxY = ys[0];
        for (int j = 1; j < 4; j++) {
            minX = Math.min(minX, xs[j]);
            maxX = Math.max(maxX, xs[j]);
            minY = Math.min(minY, ys[j]);
            maxY = Math.max(maxY, ys[j]);
        }
        return new double[] {minX, minY, maxX, maxY};
    }

    /** Zelltyp des ersten Bands; leer ohne Bänder. */
    public String getCellType() {
        return bands.isEmpty() ? "" : bands.get(0).getType();
    }

    /** NODATA des ersten Bands oder {@code null}. */
    public Double getNoData() {
        return bands.isEmpty() ? null : bands.get(0).getNoData();
    }

    public boolean isCompressed() {
        return !compression.isEmpty() && !"NONE".equalsIgnoreCase(compression);
    }

    /**
     * Ein schlichtes TIFF: unkomprimiert, in Streifen, kein BigTIFF. Das ist
     * die Form, die der Import über die Sitzung erprobt verträgt; alles
     * andere wandelt die Vorstufe vorher um.
     */
    public boolean isPlainTiff() {
        return "GTiff".equalsIgnoreCase(driver) && !isCompressed() && !tiled && !bigTiff && !isBandSeparate();
    }

    /**
     * Mehrere Bänder, jedes für sich abgelegt statt Zelle für Zelle
     * hintereinander: Diese Form liest {@code SDO_GEOR.importFrom} nicht.
     */
    public boolean isBandSeparate() {
        return bands.size() > 1 && "BAND".equalsIgnoreCase(interleave);
    }

    /** Die Formate, die {@code SDO_GEOR.importFrom} selbst liest: als Schlüsselwort für den Aufruf, sonst {@code null}. */
    public String importFormat() {
        if ("GTiff".equalsIgnoreCase(driver)) {
            return "TIFF";
        }
        if ("PNG".equalsIgnoreCase(driver) || "BMP".equalsIgnoreCase(driver) || "GIF".equalsIgnoreCase(driver)) {
            return driver.toUpperCase(Locale.ROOT);
        }
        return null;
    }

    /** Eine Zeile zum Lesen, etwa „GTiff · 4001 × 3001 · 1 Band Float32 · EPSG:25832 · NODATA -9999 · LZW". */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(driver.isEmpty() ? "?" : driver).append(" · ").append(width).append(" × ").append(height);
        sb.append(" · ").append(bands.size()).append(bands.size() == 1 ? " Band" : " Bänder");
        if (!getCellType().isEmpty()) {
            sb.append(' ').append(getCellType());
        }
        if (epsg > 0) {
            sb.append(" · EPSG:").append(epsg);
        } else if (isGeoreferenced()) {
            sb.append(" · Lage ohne EPSG-Nummer");
        } else {
            sb.append(" · ohne Georeferenz");
        }
        if (getNoData() != null) {
            sb.append(" · NODATA ").append(plain(getNoData()));
        }
        if (isCompressed()) {
            sb.append(" · ").append(compression);
        }
        if (tiled) {
            sb.append(" · gekachelt");
        }
        if (isBandSeparate()) {
            sb.append(" · Bänder getrennt");
        }
        if (bigTiff) {
            sb.append(" · BigTIFF");
        }
        return sb.toString();
    }

    /** Zahl ohne Tausendertrennung und ohne überflüssige Nachkommastellen, mit Punkt. */
    public static String plain(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return String.valueOf(v);
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        DecimalFormat f = new DecimalFormat("0.################", DecimalFormatSymbols.getInstance(Locale.ROOT));
        String s = f.format(v);
        // sehr kleine oder sehr große Werte verlieren so Stellen: dann die volle Schreibweise
        return Double.parseDouble(s) == v ? s : Double.toString(v);
    }
}
