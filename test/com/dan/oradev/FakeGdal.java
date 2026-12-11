package com.dan.oradev;

import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.TiffTags;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Stellvertreter für die Programme von GDAL: antwortet auf die Aufrufe, die
 * das Raster-Werkzeug absetzt, in der Form, in der GDAL antwortet. Damit
 * lassen sich die Abläufe auf jedem Rechner prüfen; gegen das echte GDAL
 * prüft {@code Phase8Check}.
 *
 * <p>Aufruf: {@code java … FakeGdal <programm> <argumente…>}. Eigenschaften:
 * {@code fake.version}, {@code fake.georaster}, {@code fake.oci},
 * {@code fake.password} (das Passwort, das der Treiber annimmt) und
 * {@code fake.log} (Datei, in der jeder Aufruf mit seiner Umgebung landet).</p>
 */
public final class FakeGdal {

    private FakeGdal() { }

    /** Eine Installation, deren Programme dieser Stellvertreter sind. */
    public static GdalInstall install(File binDir, String version, boolean georaster, boolean oci, String password, File log) {
        List<String> cmd = new ArrayList<String>();
        cmd.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getPath());
        cmd.add("-cp");
        // der Prozess läuft in einem anderen Ordner: die Einträge des Klassenpfads deshalb vollständig
        StringBuilder cp = new StringBuilder();
        for (String part : System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            if (cp.length() > 0) {
                cp.append(File.pathSeparator);
            }
            cp.append(new File(part).getAbsolutePath());
        }
        cmd.add(cp.toString());
        cmd.add("-Dfake.version=" + version);
        cmd.add("-Dfake.georaster=" + georaster);
        cmd.add("-Dfake.oci=" + oci);
        cmd.add("-Dfake.password=" + (password == null ? "" : password));
        cmd.add("-Dfake.log=" + (log == null ? "" : log.getPath()));
        cmd.add("-Dstdout.encoding=UTF-8");
        cmd.add("-Dstderr.encoding=UTF-8");
        cmd.add(FakeGdal.class.getName());
        return GdalInstall.launched(binDir, cmd);
    }

    private static PrintStream out;
    private static PrintStream err;

    public static void main(String[] args) throws Exception {
        out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8");
        err = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true, "UTF-8");
        String program = args.length == 0 ? "" : args[0];
        List<String> a = new ArrayList<String>(Arrays.asList(args).subList(Math.min(1, args.length), args.length));
        record(program, a);
        int code;
        if (a.contains("--version")) {
            out.println("GDAL " + System.getProperty("fake.version", "3.4.1") + ", released 2021/12/27");
            code = 0;
        } else if (a.contains("--formats")) {
            code = formats(program);
        } else if (program.equals("gdalinfo")) {
            code = info(a);
        } else if (program.equals("gdal_translate") || program.equals("gdalwarp")) {
            code = translate(program, a);
        } else {
            err.println("ERROR 1: unbekanntes Programm " + program);
            code = 1;
        }
        out.flush();
        err.flush();
        System.exit(code);
    }

    private static void record(String program, List<String> args) throws Exception {
        String log = System.getProperty("fake.log", "");
        if (log.isEmpty()) {
            return;
        }
        String path = System.getenv("PATH") == null ? "" : System.getenv("PATH");
        String first = path.split(java.util.regex.Pattern.quote(File.pathSeparator))[0];
        StringBuilder sb = new StringBuilder(program);
        for (String s : args) {
            sb.append('\u0001').append(s);
        }
        sb.append('\t').append("GDAL_DRIVER_PATH=").append(String.valueOf(System.getenv("GDAL_DRIVER_PATH")));
        sb.append(";GDAL_DATA=").append(String.valueOf(System.getenv("GDAL_DATA")));
        sb.append(";PROJ_LIB=").append(String.valueOf(System.getenv("PROJ_LIB")));
        sb.append(";NLS_LANG=").append(String.valueOf(System.getenv("NLS_LANG")));
        sb.append(";PATH0=").append(first).append('\n');
        synchronized (FakeGdal.class) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(log, true), StandardCharsets.UTF_8)) {
                w.write(sb.toString());
            }
        }
    }

    private static int formats(String program) {
        out.println("Supported Formats:");
        if (program.equals("ogrinfo")) {
            out.println("  ESRI Shapefile -vector- (rw+v): ESRI Shapefile");
            out.println("  GPKG -raster,vector- (rw+vs): GeoPackage");
            if (Boolean.getBoolean("fake.oci")) {
                out.println("  OCI -vector- (rw+): Oracle Spatial");
            }
            return 0;
        }
        out.println("  VRT -raster- (rw+v): Virtual Raster");
        out.println("  GTiff -raster- (rw+vs): GeoTIFF");
        out.println("  AAIGrid -raster- (rwv): Arc/Info ASCII Grid");
        out.println("  PNG -raster- (rwv): Portable Network Graphics");
        out.println("  GPKG -raster,vector- (rw+vs): GeoPackage");
        if (Boolean.getBoolean("fake.georaster")) {
            out.println("  GeoRaster -raster- (rw+s): Oracle Spatial GeoRaster");
        } else {
            // so meldet sich ein GDAL, dessen Plugin sich nicht laden ließ
            err.println("ERROR 1: Function GDALRegister_GEOR of gdal_GEOR.dll did not register a driver GeoRaster");
            out.println("  GeoRaster -unknown kind- (o): Oracle Spatial GeoRaster");
        }
        return 0;
    }

    private static String num(double v) {
        return RasterFile.plain(v);
    }

    private static int info(List<String> a) throws Exception {
        File f = new File(a.get(a.size() - 1));
        if (!f.isFile()) {
            err.println("ERROR 4: " + f.getPath() + ": No such file or directory");
            return 1;
        }
        String driver;
        String title;
        int w;
        int h;
        String type;
        int epsg;
        double[] gt;
        Double noData;
        if (TiffTags.looksLikeTiff(f)) {
            RasterFile t = TiffTags.read(f);
            driver = "GTiff";
            title = "GeoTIFF";
            w = t.getWidth();
            h = t.getHeight();
            type = t.getCellType();
            epsg = t.getEpsg();
            gt = t.getGeoTransform();
            noData = t.getNoData();
        } else if (f.getName().toLowerCase().endsWith(".asc")) {
            driver = "AAIGrid";
            title = "Arc/Info ASCII Grid";
            w = 40;
            h = 30;
            type = "Float32";
            epsg = 25832;
            gt = new double[] {600000, 25, 0, 6010000, 0, -25};
            noData = -9999.0;
        } else {
            err.println("ERROR 4: `" + f.getPath() + "' not recognized as a supported file format.");
            return 1;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"description\":\"").append(f.getPath().replace("\\", "\\\\")).append("\",\n");
        sb.append("  \"driverShortName\":\"").append(driver).append("\",\n");
        sb.append("  \"driverLongName\":\"").append(title).append("\",\n");
        sb.append("  \"size\":[\n    ").append(w).append(",\n    ").append(h).append("\n  ],\n");
        if (epsg > 0) {
            boolean geo = epsg == 4326 || epsg == 4258;
            String wkt = geo
                    ? "GEOGCRS[\\\"WGS 84\\\",\\n    DATUM[\\\"World Geodetic System 1984\\\",\\n        ELLIPSOID[\\\"WGS 84\\\",6378137,298.257223563,\\n            LENGTHUNIT[\\\"metre\\\",1]]],\\n    CS[ellipsoidal,2],\\n        AXIS[\\\"geodetic latitude (Lat)\\\",north,\\n            ANGLEUNIT[\\\"degree\\\",0.0174532925199433]],\\n    ID[\\\"EPSG\\\"," + epsg + "]]"
                    : "PROJCRS[\\\"ETRS89 / UTM zone 32N\\\",\\n    BASEGEOGCRS[\\\"ETRS89\\\",\\n        ID[\\\"EPSG\\\",4258]],\\n    CONVERSION[\\\"UTM zone 32N\\\",\\n        ID[\\\"EPSG\\\",16032]],\\n    CS[Cartesian,2],\\n        AXIS[\\\"(E)\\\",east,\\n            LENGTHUNIT[\\\"metre\\\",1]],\\n    ID[\\\"EPSG\\\"," + epsg + "]]";
            sb.append("  \"coordinateSystem\":{\n    \"wkt\":\"").append(wkt).append("\",\n    \"dataAxisToSRSAxisMapping\":[\n      1,\n      2\n    ]\n  },\n");
        }
        if (gt != null) {
            sb.append("  \"geoTransform\":[\n");
            for (int i = 0; i < 6; i++) {
                sb.append("    ").append(num(gt[i])).append(i < 5 ? ",\n" : "\n");
            }
            sb.append("  ],\n");
        } else {
            sb.append("  \"geoTransform\":[\n    0.0,\n    1.0,\n    0.0,\n    0.0,\n    0.0,\n    1.0\n  ],\n");
        }
        sb.append("  \"metadata\":{\n    \"IMAGE_STRUCTURE\":{\n      \"INTERLEAVE\":\"BAND\"\n    }\n  },\n");
        sb.append("  \"bands\":[\n    {\n      \"band\":1,\n      \"block\":[\n        ").append(w).append(",\n        1\n      ],\n");
        sb.append("      \"type\":\"").append(type).append("\",\n      \"colorInterpretation\":\"Gray\"");
        if (noData != null) {
            sb.append(",\n      \"noDataValue\":").append(num(noData));
        }
        sb.append("\n    }\n  ]\n}\n");
        out.print(sb);
        return 0;
    }

    private static void progress(int pauseMs) throws Exception {
        // wie GDAL: eine wachsende Zeile ohne Zeilenende
        for (int p = 0; p <= 100; p += 10) {
            out.print(p == 0 ? "0" : String.valueOf(p));
            out.flush();
            if (p < 100) {
                for (int d = 0; d < 3; d++) {
                    Thread.sleep(pauseMs);
                    out.print(".");
                    out.flush();
                }
            }
        }
        out.println(" - done.");
    }

    private static int translate(String program, List<String> a) throws Exception {
        String format = a.contains("-of") ? a.get(a.indexOf("-of") + 1) : "GTiff";
        // Quelle und Ziel sind die beiden Argumente ohne Schalter davor
        List<String> plain = new ArrayList<String>();
        for (int i = 0; i < a.size(); i++) {
            String s = a.get(i);
            if (s.startsWith("-")) {
                if (!s.equals("-overwrite")) {
                    i++;
                }
                continue;
            }
            plain.add(s);
        }
        if (plain.size() < 2) {
            err.println("FAILURE: No target dataset specified.");
            return 1;
        }
        File src = new File(plain.get(0));
        String dst = plain.get(1);
        if (!src.isFile()) {
            err.println("ERROR 4: " + src.getPath() + ": No such file or directory");
            return 1;
        }
        boolean slow = src.getName().contains("langsam");
        if (format.equalsIgnoreCase("GeoRaster")) {
            String expected = System.getProperty("fake.password", "");
            int slash = dst.indexOf('/');
            int at = dst.indexOf('@');
            String given = slash > 0 && at > slash ? dst.substring(slash + 1, at) : "";
            out.println("Input file size is 40, 30");
            if (!given.equals(expected)) {
                err.println("ERROR 1: ORA-01017: invalid username/password; logon denied (" + dst + ")");
                return 1;
            }
            progress(slow ? 400 : 4);
            out.println("Ouput dataset: (georaster:DEMO,,PDBORCL,GR_SIMPLE_RDT,4711) on GR_SIMPLE,RASTER");
            // wie der echte Treiber: Mit deutschem Gebiet scheitert das Eintragen des NODATA-Werts, der Lauf endet trotzdem mit 0
            String nls = String.valueOf(System.getenv("NLS_LANG"));
            if (!nls.endsWith("_AMERICA.AL32UTF8") || src.getName().contains("warnt")) {
                err.println("ERROR 1: ORA-06502: PL/SQL: numerischer oder Wertefehler: Fehler beim Konvertieren von Zeichen zu Zahl");
                err.println("ORA-06512: in Zeile 8");
            }
            return 0;
        }
        if (src.getName().contains("bricht")) {
            out.println("Input file size is 40, 30");
            err.println("ERROR 1: " + src.getName() + ": Kann Block 3 nicht lesen");
            return 1;
        }
        out.println("Input file size is 40, 30");
        if (program.equals("gdalwarp")) {
            int epsg = Integer.parseInt(a.get(a.indexOf("-t_srs") + 1).replace("EPSG:", ""));
            out.println("Creating output file that is 52P x 31L.");
            if (epsg == 4326 || epsg == 4258 || epsg == 8307) {
                TestTiff.writeFloat(new File(dst), 52, 31, 10.5, 54.2, 0.0001, epsg, -9999.0);
            } else {
                // ein ebenes System: Koordinaten in Metern
                TestTiff.writeFloat(new File(dst), 52, 31, 621500, 5988500, 10, epsg, -9999.0);
            }
        } else {
            TestTiff.writeFloat(new File(dst), 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        }
        progress(slow ? 400 : 4);
        return 0;
    }
}
