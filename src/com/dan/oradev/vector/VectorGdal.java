package com.dan.oradev.vector;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;

import java.io.File;
import java.io.IOException;

/** Die Aufrufe von GDAL für Vektordaten: Auskunft, Umwandeln nach GeoJSON, Laden über den Oracle-Treiber. */
public final class VectorGdal {

    private static final int INFO_TIMEOUT_MS = 120000;

    private VectorGdal() { }

    /** Für die Auskunft: die neueste Installation, deren {@code ogrinfo} JSON ausgibt (ab GDAL 3.7). */
    public static GdalInstall informer(GdalSetup setup) {
        if (setup == null) {
            return null;
        }
        for (GdalInstall g : setup.getInstalls()) {
            if (g.isUsable() && g.has("ogrinfo") && g.atLeast(3, 7)) {
                return g;
            }
        }
        return null;
    }

    /** Fürs Umwandeln von Dateien: die neueste Installation mit {@code ogr2ogr}. */
    public static GdalInstall converter(GdalSetup setup) {
        return setup == null ? null : setup.newestWith("ogr2ogr");
    }

    /** Fürs Laden in die Datenbank: die neueste Installation mit Oracle-Treiber. */
    public static GdalInstall loader(GdalSetup setup) {
        if (setup == null) {
            return null;
        }
        for (GdalInstall g : setup.getInstalls()) {
            if (g.isUsable() && g.hasOci() && g.has("ogr2ogr")) {
                return g;
            }
        }
        return null;
    }

    public static GdalCommand infoCommand(GdalInstall g, File file) {
        return new GdalCommand(g, "ogrinfo").arg("-json", "-ro", "-nomd", file.getPath());
    }

    /**
     * Auskunft über eine Datei. GeoJSON liest das Programm selbst, wenn kein
     * passendes GDAL da ist; für alles andere braucht es GDAL ab 3.7.
     *
     * @throws IOException mit dem Grund, wenn sich die Datei nicht lesen lässt
     */
    public static VectorFile inspect(File file, GdalSetup setup) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Datei nicht gefunden: " + (file == null ? "" : file.getPath()));
        }
        GdalInstall g = informer(setup);
        if (g != null) {
            GdalRun.Result r = GdalRun.capture(infoCommand(g, file), setup.othersOf(g), INFO_TIMEOUT_MS);
            if (r.isOk()) {
                try {
                    return VectorFile.fromOgrJson(file, r.getOut(), "GDAL " + g.getVersion());
                } catch (IllegalArgumentException ex) {
                    throw new IOException(ex.getMessage());
                }
            }
            if (!VectorFile.isGeoJson(file)) {
                throw new IOException("GDAL kann die Datei nicht lesen: " + r.problem());
            }
        }
        if (VectorFile.isGeoJson(file)) {
            return VectorFile.scan(file, "selbst gelesen");
        }
        GdalInstall old = converter(setup);
        throw new IOException(old == null ? "Ohne GDAL liest das Programm nur GeoJSON. Für „" + file.getName()
                + "“ braucht es eine GDAL-Installation" : "Die Auskunft über „" + file.getName() + "“ braucht GDAL ab 3.7 "
                + "(ogrinfo mit JSON-Ausgabe); gefunden ist nur " + old.label());
    }

    /**
     * Wandelt eine Ebene in GeoJSON um, in ihrem eigenen Koordinatensystem
     * und mit allen Feldern. Diese Zwischendatei liest das Programm selbst.
     */
    public static GdalCommand toGeoJson(GdalInstall g, File source, String layer, File out) {
        GdalCommand c = new GdalCommand(g, "ogr2ogr").arg("-f", "GeoJSON", "-progress", "-lco", "RFC7946=NO", "-lco",
                "WRITE_BBOX=NO", out.getPath(), source.getPath());
        if (layer != null && !layer.isEmpty()) {
            c.arg(layer);
        }
        return c;
    }

    /** Zeichen, an denen der Oracle-Treiber seinen Verbindungsstring trennt; im Passwort gehen sie nicht. */
    public static boolean passwordFitsDriver(char[] password) {
        if (password == null || password.length == 0) {
            return false;
        }
        for (char ch : password) {
            if (ch == '/' || ch == '@' || ch == ':' || ch == '"' || Character.isWhitespace(ch)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Der Aufruf, mit dem GDAL selbst in die Datenbank schreibt.
     *
     * <p>Neue Tabelle: GDAL legt sie an. Seine Schlüsselspalte heißt dabei wie
     * die des Programms (Einstellung {@code OCI_FID}); Sequence und Trigger
     * kommen danach als Skript. Vorhandene Tabelle: GDAL hängt an.</p>
     *
     * @param sourceEpsg EPSG der Datei; 0: unbekannt
     * @param extent     Ausdehnung der Ebene für die Metadaten, oder {@code null}
     */
    public static GdalCommand load(GdalInstall g, File source, VectorLayer layer, VectorTarget t, VectorRequest r, String user,
                                   char[] password) {
        String pw = new String(password);
        GdalCommand c = new GdalCommand(g, "ogr2ogr").secret(pw);
        c.arg("-f", "OCI", "-progress", "-gt", "unlimited", "--config", "OCI_FID", t.getIdColumn() == null ? "ID" : t.getIdColumn());
        int sourceEpsg = r.getSourceSrid() > 0 ? VectorSql.epsgFor(r.getSourceSrid()) : layer == null ? 0 : layer.getEpsg();
        int targetSrid = r.getTargetSrid() > 0 ? r.getTargetSrid() : sourceEpsg;
        boolean transform = targetSrid > 0 && sourceEpsg > 0 && !VectorSql.sameSystem(targetSrid, sourceEpsg);
        if (layer != null && layer.getEpsg() == 0 && sourceEpsg > 0) {
            c.arg("-a_srs", "EPSG:" + sourceEpsg);
        }
        if (transform) {
            c.arg("-t_srs", "EPSG:" + VectorSql.epsgFor(targetSrid));
        }
        if (r.isDropZ()) {
            c.arg("-dim", "XY");
        }
        if (r.isMulti()) {
            c.arg("-nlt", "PROMOTE_TO_MULTI");
        }
        if (t.exists()) {
            c.arg("-append", "-update");
        } else {
            c.arg("-lco", "GEOMETRY_NAME=" + t.getGeometryColumn(), "-lco", "LAUNDER=YES", "-lco", "ADD_LAYER_GTYPE=NO");
            if (targetSrid > 0) {
                c.arg("-lco", "SRID=" + targetSrid);
            }
            double[] e = layer == null ? null : layer.getExtent();
            if (VectorSql.isGeodetic(targetSrid)) {
                c.arg("-lco", "DIMINFO_X=-180,180,0.05", "-lco", "DIMINFO_Y=-90,90,0.05");
            } else if (e != null && !transform) {
                // ein Zehntel Rand, auf ganze Einheiten: Was später knapp daneben liegt, passt noch in den Index
                double pad = Math.ceil(Math.max(1, Math.max(e[2] - e[0], e[3] - e[1]) / 10));
                c.arg("-lco", "DIMINFO_X=" + num(e[0] - pad) + "," + num(e[2] + pad) + ",0.005",
                        "-lco", "DIMINFO_Y=" + num(e[1] - pad) + "," + num(e[3] + pad) + ",0.005");
            }
        }
        c.arg("-nln", t.getTable());
        c.arg("OCI:" + user + "/" + pw + "@" + r.getGdalDatabase() + (t.exists() ? ":" + t.getTable() : ""), source.getPath());
        if (layer != null && !layer.getName().isEmpty()) {
            c.arg(layer.getName());
        }
        return c;
    }

    /**
     * Wandelt die GeoJSON-Zwischendatei eines Exports ins Zielformat.
     *
     * @param sourceEpsg EPSG-Nummer der Koordinaten; 0: unbekannt
     * @param targetEpsg EPSG-Nummer der Datei; 0 oder gleich: nicht umrechnen
     * @param sorts      die gefundenen Geometriesorten ({@link ExportRows}); bestimmt den Typ der Ebene, wo das Format einen verlangt
     * @param z          die Geometrien tragen Höhen
     */
    public static GdalCommand export(GdalInstall g, File geojson, File target, ExportFormat format, String layer, int sourceEpsg,
                                     int targetEpsg, int sorts, boolean z) {
        GdalCommand c = new GdalCommand(g, "ogr2ogr");
        c.arg("-f", format.getDriver() == null ? "GeoJSON" : format.getDriver(), "-progress");
        boolean transform = targetEpsg > 0 && sourceEpsg > 0 && targetEpsg != sourceEpsg;
        if (transform) {
            c.arg("-s_srs", "EPSG:" + sourceEpsg, "-t_srs", "EPSG:" + targetEpsg);
        } else if (sourceEpsg > 0) {
            c.arg("-a_srs", "EPSG:" + sourceEpsg);
        }
        String nlt = layerType(format, sorts);
        if (nlt != null) {
            c.arg("-nlt", nlt);
            if (z) {
                c.arg("-dim", "XYZ");
            }
        }
        switch (format) {
            case SHP:
                c.arg("-lco", "ENCODING=UTF-8");
                break;
            case GPX:
                // ohne das schreibt GPX nur seine eigenen Felder (name, ele …) und verwirft die übrigen
                c.arg("-dsco", "GPX_USE_EXTENSIONS=YES");
                break;
            case GEOJSON:
                c.arg("-lco", "RFC7946=NO", "-lco", "WRITE_BBOX=NO");
                break;
            default:
                break;
        }
        if (format != ExportFormat.GPX) {
            c.arg("-nln", layer);
        }
        c.arg(target.getPath(), geojson.getPath());
        return c;
    }

    /**
     * Der Typ, den die Ebene bekommen muss, damit das Format alle gefundenen Geometrien nimmt; {@code null}: GDAL
     * entscheidet. Shapefile trennt Punkt und Mehrfachpunkt, GPX verlangt den Typ ausdrücklich.
     */
    static String layerType(ExportFormat format, int sorts) {
        boolean points = (sorts & ExportRows.POINT) != 0;
        boolean multiPoints = (sorts & ExportRows.MULTIPOINT) != 0;
        if (format == ExportFormat.SHP) {
            return points && multiPoints ? "MULTIPOINT" : null;
        }
        if (format == ExportFormat.GPX) {
            return points ? "POINT" : (sorts & ExportRows.MULTILINE) != 0 ? "MULTILINESTRING" : (sorts & ExportRows.LINE) != 0
                    ? "LINESTRING" : null;
        }
        return null;
    }

    /**
     * Warum das Format die gefundenen Geometrien nicht fassen kann; {@code null}, wenn es geht.
     * GeoPackage, GeoJSON, KML und CSV nehmen alles.
     */
    static String formatProblem(ExportFormat format, int sorts) {
        int classes = ((sorts & (ExportRows.POINT | ExportRows.MULTIPOINT)) != 0 ? 1 : 0)
                + ((sorts & (ExportRows.LINE | ExportRows.MULTILINE)) != 0 ? 1 : 0) + ((sorts & ExportRows.POLYGON) != 0 ? 1 : 0);
        boolean collection = (sorts & ExportRows.COLLECTION) != 0;
        if (format == ExportFormat.SHP && (classes > 1 || collection)) {
            return "Ein Shapefile fasst nur eine Sorte von Geometrien; gefunden: " + ExportRows.sortNames(sorts)
                    + ". GeoPackage wählen oder die Quelle auf eine Sorte eingrenzen";
        }
        if (format == ExportFormat.GPX) {
            if ((sorts & (ExportRows.POLYGON | ExportRows.COLLECTION | ExportRows.MULTIPOINT)) != 0) {
                return "GPX kennt nur einzelne Punkte und Linien; gefunden: " + ExportRows.sortNames(sorts)
                        + ". KML oder GeoPackage wählen";
            }
            if (classes > 1) {
                return "GPX hält Punkte und Linien getrennt: beide Sorten einzeln exportieren, oder KML wählen";
            }
        }
        return null;
    }

    private static String num(double v) {
        return java.math.BigDecimal.valueOf(Math.rint(v * 1000) / 1000).stripTrailingZeros().toPlainString();
    }
}
