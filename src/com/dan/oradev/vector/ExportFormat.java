package com.dan.oradev.vector;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Die Formate, in die exportiert wird. GeoJSON und CSV schreibt das Programm
 * selbst; alle anderen wandelt GDAL aus einer GeoJSON-Zwischendatei.
 */
public enum ExportFormat {

    GPKG("GeoPackage", "gpkg", "GPKG"),
    SHP("Shapefile", "shp", "ESRI Shapefile"),
    GEOJSON("GeoJSON", "geojson", null),
    KML("KML", "kml", "KML"),
    GPX("GPX", "gpx", "GPX"),
    CSV("CSV mit WKT", "csv", null);

    /** So lang darf ein Feldname in der Attributtabelle eines Shapefiles sein. */
    public static final int SHAPE_NAME_LENGTH = 10;

    private final String label;
    private final String extension;
    private final String driver;

    ExportFormat(String label, String extension, String driver) {
        this.label = label;
        this.extension = extension;
        this.driver = driver;
    }

    public String getLabel() { return label; }
    /** Die Endung ohne Punkt. */
    public String getExtension() { return extension; }
    /** Der Name des Treibers bei GDAL; {@code null}, wenn das Programm das Format selbst schreibt. */
    public String getDriver() { return driver; }
    /** {@code true}: Das Programm schreibt die Datei selbst, ohne GDAL. */
    public boolean isOwn() { return driver == null; }
    /** {@code true}: Das Format kennt nur Länge und Breite in WGS 84. */
    public boolean needsWgs84() { return this == KML || this == GPX; }

    /** Das Format zur Endung einer Datei oder {@code null}. */
    public static ExportFormat of(File f) {
        String n = f == null ? "" : f.getName().toLowerCase(Locale.ROOT);
        for (ExportFormat x : values()) {
            if (n.endsWith("." + x.extension)) {
                return x;
            }
        }
        return n.endsWith(".json") ? GEOJSON : null;
    }

    /** Die Datei mit der Endung dieses Formats: eine andere bekannte Endung wird ersetzt, eine fehlende angehängt. */
    public File withExtension(File f) {
        if (f == null || of(f) == this) {
            return f;
        }
        String n = f.getName();
        ExportFormat other = of(f);
        if (other != null) {
            n = n.substring(0, n.lastIndexOf('.'));
        }
        return new File(f.getParentFile(), n + "." + extension);
    }

    /** Der Name der Datei ohne Endung, als Name der Ebene brauchbar gemacht. */
    public static String layerName(File f) {
        String n = f == null ? "" : f.getName();
        int dot = n.lastIndexOf('.');
        if (dot >= 0) {
            n = n.substring(0, dot);
        }
        n = n.replaceAll("[^\\p{L}\\p{N}_]+", "_").replaceAll("^_+|_+$", "");
        return n.isEmpty() ? "export" : n;
    }

    /**
     * Feldnamen für ein Shapefile: höchstens zehn Zeichen, nur Buchstaben, Ziffern und Unterstrich, keiner doppelt.
     * Das Programm kürzt selbst, damit der Plan zeigen kann, was in der Datei steht.
     */
    public static List<String> shortNames(List<String> names) {
        List<String> out = new ArrayList<String>();
        Set<String> used = new HashSet<String>();
        for (String name : names) {
            String base = VectorTarget.launder(name);
            if (base.endsWith("_") && base.length() > 1 && !name.endsWith("_")) {
                // der Unterstrich hinter reservierten Wörtern gilt für Oracle, nicht für die Datei
                base = base.substring(0, base.length() - 1);
            }
            String s = base.length() > SHAPE_NAME_LENGTH ? base.substring(0, SHAPE_NAME_LENGTH) : base;
            for (int n = 2; used.contains(s); n++) {
                String tail = "_" + n;
                s = base.substring(0, Math.min(base.length(), SHAPE_NAME_LENGTH - tail.length())) + tail;
            }
            used.add(s);
            out.add(s);
        }
        return out;
    }

    @Override
    public String toString() {
        return label;
    }
}
