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
import java.nio.file.Files;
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
        } else if (program.equals("ogrinfo")) {
            code = vectorInfo(a);
        } else if (program.equals("ogr2ogr")) {
            code = vectorConvert(a);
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
    // ------------------------------------------------------------------ Vektor

    /** Die Ebenen einer Datei nach ihrer Endung: ein GeoPackage hat zwei, alles andere eine. */
    private static String[] layersOf(File f) {
        return f.getName().toLowerCase().endsWith(".gpkg") ? new String[] {"orte", "wege"}
                : new String[] {f.getName().replaceFirst("\\.[A-Za-z0-9]+$", "")};
    }

    private static String crs(int epsg) {
        return "\"coordinateSystem\":{\"wkt\":\"PROJCRS[\\\"X\\\",ID[\\\"EPSG\\\"," + epsg + "]]\",\"projjson\":{\"type\":\"ProjectedCRS\","
                + "\"name\":\"System " + epsg + "\",\"id\":{\"authority\":\"EPSG\",\"code\":" + epsg + "}},\"dataAxisToSRSAxisMapping\":[1,2]}";
    }

    private static int vectorInfo(List<String> a) {
        File f = new File(a.get(a.size() - 1));
        if (!f.isFile()) {
            err.println("ERROR 4: " + f.getPath() + ": No such file or directory");
            return 1;
        }
        if (f.getName().contains("kaputt")) {
            err.println("ERROR 4: `" + f.getPath() + "' not recognized as being in a supported file format.");
            return 1;
        }
        boolean gpkg = f.getName().toLowerCase().endsWith(".gpkg");
        StringBuilder sb = new StringBuilder();
        sb.append("{\n\"description\":\"").append(f.getName()).append("\",\n\"driverShortName\":\"").append(gpkg ? "GPKG" : "ESRI Shapefile")
                .append("\",\n\"driverLongName\":\"x\",\n\"layers\":[\n");
        if (gpkg) {
            sb.append("{\"name\":\"orte\",\"metadata\":{},\"geometryFields\":[{\"name\":\"geom\",\"type\":\"Point\",\"nullable\":true,"
                    + "\"extent\":[610000.5,5970000.25,625000.0,5990000.0],").append(crs(25832)).append("}],\"featureCount\":4,"
                    + "\"fidColumnName\":\"fid\",\"fields\":["
                    + "{\"name\":\"name\",\"type\":\"String\",\"width\":50,\"nullable\":true},"
                    + "{\"name\":\"einwohner\",\"type\":\"Integer\",\"nullable\":true},"
                    + "{\"name\":\"flaeche\",\"type\":\"Real\",\"nullable\":true},"
                    + "{\"name\":\"seit\",\"type\":\"Date\",\"nullable\":true},"
                    + "{\"name\":\"aktiv\",\"type\":\"Integer\",\"subType\":\"Boolean\",\"nullable\":true},"
                    + "{\"name\":\"Straße-Nr\",\"type\":\"String\",\"nullable\":true},"
                    + "{\"name\":\"date\",\"type\":\"DateTime\",\"nullable\":true}]},\n");
            sb.append("{\"name\":\"wege\",\"metadata\":{},\"geometryFields\":[{\"name\":\"geom\",\"type\":\"LineString\",\"nullable\":true,"
                    + "\"extent\":[610000.0,5970000.0,612000.0,5971000.0],").append(crs(25832)).append("}],\"featureCount\":2,"
                    + "\"fields\":[{\"name\":\"name\",\"type\":\"String\",\"width\":80,\"nullable\":true}]}\n");
        } else {
            sb.append("{\"name\":\"").append(layersOf(f)[0]).append("\",\"metadata\":{},\"geometryFields\":[{\"name\":\"\","
                    + "\"type\":\"3D Polygon\",\"nullable\":true,\"extent\":[10.6,53.9,10.9,54.1],").append(crs(4326))
                    .append("}],\"featureCount\":3,\"fields\":[{\"name\":\"NAME\",\"type\":\"String\",\"width\":40,\"nullable\":true},"
                    + "{\"name\":\"HA\",\"type\":\"Real\",\"width\":12,\"precision\":2,\"nullable\":true}]}\n");
        }
        sb.append("],\n\"metadata\":{},\"domains\":{},\"relationships\":{}\n}");
        out.println(sb);
        return 0;
    }

    /** Was das echte GDAL als GeoJSON schriebe: eine FeatureCollection mit einem Objekt je Zeile. */
    static String geoJson(String layer, boolean polygons) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n\"type\": \"FeatureCollection\",\n\"name\": \"").append(layer).append("\",\n");
        if (polygons) {
            sb.append("\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:OGC:1.3:CRS84\" } },\n\"features\": [\n");
            // der erste Ring läuft im Uhrzeigersinn (falsch herum), der zweite hat ein Loch, der dritte ist eine Mehrfachfläche
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"NAME\": \"Wald\", \"HA\": 12.5 }, \"geometry\": { \"type\": \"Polygon\", "
                    + "\"coordinates\": [ [ [ 10.6, 53.9, 4.0 ], [ 10.6, 54.0, 5.0 ], [ 10.7, 54.0, 6.0 ], [ 10.7, 53.9, 7.0 ], [ 10.6, 53.9, 4.0 ] ] ] } },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"NAME\": \"See\", \"HA\": 3.25 }, \"geometry\": { \"type\": \"Polygon\", "
                    + "\"coordinates\": [ [ [ 10.8, 53.9, 0.0 ], [ 10.9, 53.9, 0.0 ], [ 10.9, 54.0, 0.0 ], [ 10.8, 54.0, 0.0 ], [ 10.8, 53.9, 0.0 ] ], "
                    + "[ [ 10.82, 53.92, 0.0 ], [ 10.82, 53.94, 0.0 ], [ 10.84, 53.94, 0.0 ], [ 10.84, 53.92, 0.0 ], [ 10.82, 53.92, 0.0 ] ] ] } },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"NAME\": \"Inseln\", \"HA\": null }, \"geometry\": { \"type\": \"MultiPolygon\", "
                    + "\"coordinates\": [ [ [ [ 10.6, 54.05, 1.0 ], [ 10.65, 54.05, 1.0 ], [ 10.65, 54.1, 1.0 ], [ 10.6, 54.05, 1.0 ] ] ], "
                    + "[ [ [ 10.7, 54.05, 1.0 ], [ 10.75, 54.05, 1.0 ], [ 10.75, 54.1, 1.0 ], [ 10.7, 54.05, 1.0 ] ] ] ] } }\n");
        } else if ("wege".equals(layer)) {
            sb.append("\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n\"features\": [\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Uferweg\" }, \"geometry\": { \"type\": \"LineString\", "
                    + "\"coordinates\": [ [ 610000.0, 5970000.0 ], [ 611000.0, 5970500.0 ], [ 612000.0, 5971000.0 ] ] } },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Deich\" }, \"geometry\": { \"type\": \"MultiLineString\", "
                    + "\"coordinates\": [ [ [ 610000.0, 5970100.0 ], [ 610500.0, 5970100.0 ] ], [ [ 611000.0, 5970100.0 ], [ 611500.0, 5970200.0 ] ] ] } }\n");
        } else {
            sb.append("\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n\"features\": [\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Lübeck\", \"einwohner\": 217000, \"flaeche\": 214.19, "
                    + "\"seit\": \"1143-01-01\", \"aktiv\": true, \"Straße-Nr\": \"A 1\", \"date\": \"2026-12-12T08:30:00\" }, "
                    + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 610000.5, 5970000.25 ] } },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Niendorf \\\"Hafen\\\"\", \"einwohner\": 1500, \"flaeche\": 3.0, "
                    + "\"seit\": \"1385/06/24\", \"aktiv\": false, \"Straße-Nr\": null, \"date\": null }, "
                    + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 625000.0, 5990000.0 ] } },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Ohne Ort\", \"einwohner\": null, \"flaeche\": null, "
                    + "\"seit\": null, \"aktiv\": null, \"Straße-Nr\": \"{ [ ] }\", \"date\": null }, \"geometry\": null },\n");
            sb.append("{ \"type\": \"Feature\", \"properties\": { \"name\": \"Zwei Orte\", \"einwohner\": 12, \"flaeche\": 0.5, "
                    + "\"seit\": \"2001-02-03\", \"aktiv\": true, \"Straße-Nr\": \"B 76\", \"date\": \"2020-01-02T03:04:05.5Z\" }, "
                    + "\"geometry\": { \"type\": \"MultiPoint\", \"coordinates\": [ [ 611000.0, 5971000.0 ], [ 612000.0, 5972000.0 ] ] } }\n");
        }
        sb.append("]\n}\n");
        return sb.toString();
    }

    private static String option(List<String> a, String name) {
        int i = a.indexOf(name);
        return i >= 0 && i + 1 < a.size() ? a.get(i + 1) : null;
    }

    /**
     * Export: aus der GeoJSON-Zwischendatei des Programms wird die Zieldatei. Geschrieben wird ein Textprotokoll
     * (Format, Zahl der Objekte, Aufruf) und dahinter die Zwischendatei, damit ein Test beides prüfen kann. Wie das
     * echte GDAL lehnt der Stellvertreter ab, was das Format nicht fasst.
     */
    private static int vectorExport(List<String> a, String format, File dst, File src) throws Exception {
        String text = new String(Files.readAllBytes(src.toPath()), StandardCharsets.UTF_8);
        if (!Arrays.asList("GPKG", "ESRI Shapefile", "KML", "GPX", "GeoJSON").contains(format)) {
            err.println("ERROR 1: Unable to find driver `" + format + "'.");
            return 1;
        }
        if (dst.exists()) {
            err.println("ERROR 1: " + format + " driver failed to create " + dst.getPath());
            return 1;
        }
        if (dst.getName().contains("langsam")) {
            out.print("0...10...20");
            out.flush();
            Thread.sleep(20000);
        }
        if (dst.getName().contains("kaputt")) {
            err.println("ERROR 1: sqlite3_exec(CREATE TABLE gpkg_contents) failed: disk I/O error");
            return 1;
        }
        int features = 0;
        boolean points = false;
        boolean multiPoints = false;
        boolean lines = false;
        boolean polygons = false;
        boolean longName = false;
        for (String line : text.split("\n")) {
            if (!line.startsWith("{ \"type\": \"Feature\"")) {
                continue;
            }
            features++;
            points |= line.contains("\"geometry\": { \"type\": \"Point\"");
            multiPoints |= line.contains("\"geometry\": { \"type\": \"MultiPoint\"");
            lines |= line.contains("LineString\", \"coordinates\"");
            polygons |= line.contains("Polygon\", \"coordinates\"");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\"]{11,})\": ").matcher(
                    line.substring(0, Math.max(0, line.indexOf("\"geometry\""))));
            longName |= m.find();
        }
        String nlt = option(a, "-nlt");
        int sorts = (points || multiPoints ? 1 : 0) + (lines ? 1 : 0) + (polygons ? 1 : 0);
        if ("ESRI Shapefile".equals(format)) {
            if (sorts > 1) {
                err.println("ERROR 1: Attempt to write non-point (LINESTRING) geometry to point shapefile.");
                err.println("ERROR 1: Unable to write feature 2 from layer zwischen.");
                return 1;
            }
            if (points && multiPoints && !"MULTIPOINT".equals(nlt)) {
                err.println("ERROR 1: Attempt to write non-point (MULTIPOINT) geometry to point shapefile.");
                return 1;
            }
            if (longName) {
                err.println("Warning 6: Normalized/laundered field name: a name was truncated to 10 characters");
            }
        }
        if ("GPX".equals(format)) {
            if (nlt == null) {
                err.println("ERROR 1: Cannot create GPX layer zwischen with unknown geometry type");
                return 1;
            }
            if (polygons || multiPoints || sorts > 1) {
                err.println("ERROR 6: Geometry type of `Polygon' not supported in GPX.");
                return 1;
            }
        }
        if (("KML".equals(format) || "GPX".equals(format)) && text.contains("EPSG::25832") && !"EPSG:4326".equals(option(a, "-t_srs"))) {
            // das echte GPX schriebe Meter als Grad; der Stellvertreter macht den Fehler sichtbar
            err.println("ERROR 1: fake: " + format + " ohne Umrechnen nach WGS 84 aufgerufen");
            return 1;
        }
        String record = "FAKE " + format + "\nfeatures=" + features + "\nargs=" + String.join(" ", a) + "\n";
        List<File> files = new ArrayList<File>();
        files.add(dst);
        if ("ESRI Shapefile".equals(format)) {
            String base = dst.getPath().substring(0, dst.getPath().length() - 4);
            files.add(new File(base + ".shx"));
            files.add(new File(base + ".dbf"));
            files.add(new File(base + ".cpg"));
            if (option(a, "-a_srs") != null || option(a, "-t_srs") != null) {
                files.add(new File(base + ".prj"));
            }
        }
        for (File f : files) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
                w.write(record);
                if (f == dst) {
                    w.write(text);
                }
            }
        }
        out.println("0...10...20...30...40...50...60...70...80...90...100 - done.");
        return 0;
    }

    private static int vectorConvert(List<String> a) throws Exception {
        String format = a.indexOf("-f") >= 0 ? a.get(a.indexOf("-f") + 1) : "";
        // die Angaben ohne Schalter am Ende: Ziel, Quelle, vielleicht die Ebene
        List<String> plain = new ArrayList<String>();
        for (int i = 0; i < a.size(); i++) {
            String s = a.get(i);
            if (s.equals("-progress") || s.equals("-append") || s.equals("-update")) {
                continue;
            }
            if (s.startsWith("-")) {
                i += s.equals("--config") ? 2 : 1;
                continue;
            }
            plain.add(s);
        }
        if (plain.size() < 2) {
            err.println("ERROR 1: Usage: ogr2ogr dst src [layer]");
            return 1;
        }
        File src = new File(plain.get(1));
        if (!src.isFile()) {
            err.println("ERROR 4: Unable to open datasource `" + src.getPath() + "'");
            return 1;
        }
        if (plain.size() == 2 && src.getName().equals("zwischen.geojson")) {
            return vectorExport(a, format, new File(plain.get(0)), src);
        }
        String layer = plain.size() > 2 ? plain.get(2) : layersOf(src)[0];
        if (!Arrays.asList(layersOf(src)).contains(layer)) {
            err.println("ERROR 1: Couldn't fetch requested layer '" + layer + "'!");
            return 1;
        }
        if (src.getName().contains("langsam")) {
            out.print("0...10...20");
            out.flush();
            Thread.sleep(20000);
        }
        if ("GeoJSON".equals(format)) {
            File dst = new File(plain.get(0));
            if (dst.exists()) {
                err.println("ERROR 1: GeoJSON driver doesn't support creating a layer on a read-only datasource");
                return 1;
            }
            try (Writer w = new OutputStreamWriter(new FileOutputStream(dst), StandardCharsets.UTF_8)) {
                w.write(geoJson(layer, !src.getName().toLowerCase().endsWith(".gpkg")));
            }
            out.println("0...10...20...30...40...50...60...70...80...90...100 - done.");
            return 0;
        }
        if ("OCI".equals(format)) {
            String con = plain.get(0);
            String want = System.getProperty("fake.password", "");
            int slash = con.indexOf('/');
            int at = con.indexOf('@');
            if (!con.startsWith("OCI:") || slash < 0 || at < slash || !con.substring(slash + 1, at).equals(want)) {
                err.println("ERROR 1: ORA-01017: Ungültiger Benutzername/ungültiges Kennwort; Anmeldung abgelehnt");
                return 1;
            }
            if (!Boolean.getBoolean("fake.oci")) {
                err.println("ERROR 1: Unable to find driver `OCI'.");
                return 1;
            }
            out.println("0...10...20...30...40...50...60...70...80...90...100 - done.");
            return 0;
        }
        err.println("ERROR 1: Unable to find driver `" + format + "'.");
        return 1;
    }
}
