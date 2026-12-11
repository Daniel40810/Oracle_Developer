package com.dan.oradev.raster;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;

import java.io.File;
import java.io.IOException;

/**
 * Die GDAL-Aufrufe rund ums Raster: Auskunft über eine Datei, die Vorstufe
 * (umwandeln, umrechnen) und das Laden mit dem GeoRaster-Treiber.
 */
public final class RasterGdal {

    private static final int INFO_TIMEOUT_MS = 60000;

    private RasterGdal() { }

    /** {@code gdalinfo -json datei}. */
    public static GdalCommand info(GdalInstall g, File file) {
        return new GdalCommand(g, "gdalinfo").arg("-json", file.getPath());
    }

    /**
     * Liest, was über eine Rasterdatei bekannt ist: mit GDAL, wenn eine
     * Installation da ist, sonst aus dem TIFF-Kopf. Wartet auf GDAL; nicht
     * auf dem EDT aufrufen.
     *
     * @throws IOException wenn sich die Datei auf keinem der beiden Wege lesen lässt
     */
    public static RasterFile inspect(File file, GdalSetup setup) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Datei nicht gefunden: " + file);
        }
        GdalInstall g = setup == null ? null : setup.newestWith("gdalinfo");
        String gdalProblem = null;
        if (g != null) {
            GdalRun.Result r = GdalRun.capture(info(g, file), setup.othersOf(g), INFO_TIMEOUT_MS);
            if (r.isOk()) {
                try {
                    return RasterFile.fromGdalJson(file, r.getOut(), "GDAL " + g.getVersion());
                } catch (IllegalArgumentException ex) {
                    gdalProblem = ex.getMessage();
                }
            } else {
                gdalProblem = r.problem();
            }
        }
        if (TiffTags.looksLikeTiff(file)) {
            return TiffTags.read(file);
        }
        throw new IOException(gdalProblem != null ? gdalProblem
                : "Ohne GDAL liest das Programm nur TIFF-Dateien; unter „GDAL“ lässt sich eine Installation angeben");
    }

    /**
     * Die Vorstufe: wandelt eine Datei in ein GeoTIFF und rechnet sie dabei
     * auf Wunsch in ein anderes Koordinatensystem um.
     *
     * @param plain {@code true}: unkomprimiert und in Streifen, die Form für den Import über die Sitzung
     */
    public static GdalCommand prepare(GdalInstall g, File source, File out, RasterRequest r, boolean plain) {
        GdalCommand c;
        if (r.getTargetEpsg() > 0) {
            c = new GdalCommand(g, "gdalwarp").arg("-t_srs", "EPSG:" + r.getTargetEpsg(), "-r", r.getResampling().gdalName(),
                    "-overwrite", "-of", "GTiff");
        } else {
            c = new GdalCommand(g, "gdal_translate").arg("-of", "GTiff");
        }
        if (plain) {
            c.arg("-co", "COMPRESS=NONE", "-co", "TILED=NO", "-co", "INTERLEAVE=PIXEL", "-co", "BIGTIFF=NO");
        } else {
            c.arg("-co", "COMPRESS=DEFLATE", "-co", "TILED=YES");
        }
        return c.arg(source.getPath(), out.getPath());
    }

    /** Zeichen, an denen der GeoRaster-Treiber seinen Verbindungsstring trennt; im Passwort gehen sie nicht. */
    public static boolean passwordFitsDriver(char[] password) {
        if (password == null) {
            return false;
        }
        for (char ch : password) {
            if (ch == '/' || ch == '@' || ch == ',' || ch == '"' || Character.isWhitespace(ch)) {
                return false;
            }
        }
        return password.length > 0;
    }

    /** Der Verbindungsstring des Treibers, etwa {@code geor:DB02/…@PDBORCL,HOEHEN,RASTER}. */
    static String connection(String user, String password, String database, RasterTarget t) {
        return "geor:" + user + "/" + password + "@" + database + "," + t.getTable() + "," + t.getRasterColumn();
    }

    /**
     * Lädt eine Datei mit dem GeoRaster-Treiber. GDAL öffnet dazu eine eigene
     * Verbindung und schreibt selbst fest. Das Passwort steht im
     * Verbindungsstring; in jeder Anzeige erscheint es maskiert.
     *
     * @param key der Schlüssel der neuen Zeile, wenn die Tabelle ihn nicht selbst vergibt; sonst {@code null}
     */
    public static GdalCommand load(GdalInstall g, File source, RasterFile info, RasterTarget t, RasterRequest r,
                                   String user, char[] password, String key, String origin) {
        String pw = password == null ? "" : new String(password);
        GdalCommand c = new GdalCommand(g, "gdal_translate").secret(pw);
        c.arg("-of", "GeoRaster", source.getPath(), connection(user, pw, r.getGdalDatabase(), t));
        StringBuilder cols = new StringBuilder();
        StringBuilder vals = new StringBuilder();
        if (key != null && !key.isEmpty()) {
            cols.append(t.getIdColumn());
            vals.append(key);
        }
        if (t.getNameColumn() != null && !r.getName().isEmpty()) {
            sep(cols, vals);
            cols.append(t.getNameColumn());
            vals.append(RasterSql.literal(r.getName()));
        }
        if (t.getSourceColumn() != null && origin != null && !origin.isEmpty()) {
            sep(cols, vals);
            cols.append(t.getSourceColumn());
            vals.append(RasterSql.literal(origin));
        }
        sep(cols, vals);
        cols.append(t.getRasterColumn());
        vals.append("SDO_GEOR.INIT(").append(RasterSql.literal(t.getRdt())).append(")");
        c.arg("-co", "INSERT=(" + cols + ") VALUES (" + vals + ")");
        if (r.getBlockSize() > 0) {
            c.arg("-co", "BLOCKXSIZE=" + r.getBlockSize(), "-co", "BLOCKYSIZE=" + r.getBlockSize());
        }
        if (r.isDeflate()) {
            c.arg("-co", "COMPRESS=DEFLATE");
        }
        int fileEpsg = info == null ? 0 : info.getEpsg();
        if (r.getSrid() > 0 && r.getSrid() != fileEpsg) {
            c.arg("-co", "SRID=" + r.getSrid());
        }
        if (!r.isSpatialExtent()) {
            c.arg("-co", "SPATIALEXTENT=FALSE");
        }
        if (r.isPyramid()) {
            c.arg("-co", "GENPYRAMID=" + r.getResampling().name());
        }
        return c;
    }

    private static void sep(StringBuilder cols, StringBuilder vals) {
        if (cols.length() > 0) {
            cols.append(", ");
            vals.append(", ");
        }
    }
}
