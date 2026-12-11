package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalFinder;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterGdal;
import com.dan.oradev.raster.RasterImport;
import com.dan.oradev.raster.RasterPlan;
import com.dan.oradev.raster.RasterRequest;
import com.dan.oradev.raster.RasterSql;
import com.dan.oradev.raster.RasterTarget;
import com.dan.oradev.raster.RasterView;
import com.dan.oradev.raster.TiffTags;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 8: GDAL-Unterbau, Datei-Auskunft, die beiden
 * Importwege für GeoRaster und der Werkzeugkasten „Raster". Datenbank und
 * GDAL sind Stellvertreter ({@link FakeDb}, {@link FakeGdal}); gegen die
 * echten prüft {@link Phase8Check}.
 */
public final class Phase8SmokeTest {

    private static int passed;
    private static int failed;

    private Phase8SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
    }

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test8").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testJson();
        testFileInfo(home);
        testTiffTags(home);
        testEnvironment(home);
        testRun(home);
        testSql();
        testPlan(home);
        testImport(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Werkzeugkasten und Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testView(home);
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ JSON und Datei-Auskunft

    private static void testJson() {
        System.out.println("JSON-Leser");
        Object o = Json.parse("{\"a\":[1,2.5,-3e2],\"b\":{\"c\":\"x\\ny\\u00e4\\\"\"},\"d\":true,\"e\":null}");
        double[] a = Json.numbers(o, "a");
        check("Objekte, Listen, Zahlen, Wahrheitswerte und null", a != null && a.length == 3 && a[1] == 2.5 && a[2] == -300
                && Boolean.TRUE.equals(Json.at(o, "d")) && Json.at(o, "e") == null);
        check("Zeichenketten mit Zeilenwechsel, \\u und Anführungszeichen", "x\nyä\"".equals(Json.text(o, "b", "c")));
        check("Ein fehlender Pfad ergibt null statt eines Fehlers", Json.text(o, "b", "gibtsnicht", "tiefer") == null
                && Json.list(o, "nichtda").isEmpty());
        boolean thrown = false;
        try {
            Json.parse("{\"a\":[1,2}");
        } catch (IllegalArgumentException ex) {
            thrown = ex.getMessage().contains("Kein gültiges JSON");
        }
        check("Kaputtes JSON wird mit Stelle gemeldet", thrown);
        check("NaN, wie GDAL es für fehlende Werte schreibt, bricht das Lesen nicht ab",
                Double.isNaN(Json.number(Json.parse("{\"noDataValue\":NaN}"), "noDataValue")));
    }

    /** Eine Antwort von gdalinfo -json, wie GDAL 3.x sie gibt (gekürzt). */
    private static String sampleInfo(String wkt, String geoTransform, String structure, String block) {
        return "Warning 1: irgendeine Warnung vor dem JSON\n{\n"
                + "  \"description\":\"C:\\\\Daten\\\\SH_Topo_Slope.tif\",\n"
                + "  \"driverShortName\":\"GTiff\",\n  \"driverLongName\":\"GeoTIFF\",\n"
                + "  \"files\":[\n    \"C:\\\\Daten\\\\SH_Topo_Slope.tif\"\n  ],\n"
                + "  \"size\":[\n    4001,\n    3001\n  ],\n"
                + "  \"coordinateSystem\":{\n    \"wkt\":\"" + wkt + "\",\n    \"dataAxisToSRSAxisMapping\":[\n      1,\n      2\n    ]\n  },\n"
                + "  \"geoTransform\":[" + geoTransform + "],\n"
                + "  \"metadata\":{\n    \"\":{\n      \"AREA_OR_POINT\":\"Area\"\n    },\n    \"IMAGE_STRUCTURE\":{" + structure + "}\n  },\n"
                + "  \"cornerCoordinates\":{\n    \"upperLeft\":[\n      500000.0,\n      6000000.0\n    ]\n  },\n"
                + "  \"bands\":[\n    {\n      \"band\":1,\n      \"block\":[" + block + "],\n      \"type\":\"Float32\",\n"
                + "      \"colorInterpretation\":\"Gray\",\n      \"noDataValue\":-9999.0,\n      \"metadata\":{\n      }\n    }\n  ]\n}\n";
    }

    private static void testFileInfo(File home) {
        System.out.println("Datei-Auskunft aus gdalinfo -json");
        String wkt2 = "PROJCRS[\\\"ETRS89 / UTM zone 32N\\\",\\n    BASEGEOGCRS[\\\"ETRS89\\\",\\n        ID[\\\"EPSG\\\",4258]],\\n"
                + "    CS[Cartesian,2],\\n        AXIS[\\\"(E)\\\",east,\\n            LENGTHUNIT[\\\"metre\\\",1]],\\n    ID[\\\"EPSG\\\",25832]]";
        File f = new File(home, "SH_Topo_Slope.tif");
        RasterFile r = RasterFile.fromGdalJson(f, sampleInfo(wkt2, "500000.0, 10.0, 0.0, 6000000.0, 0.0, -10.0",
                "\"COMPRESSION\":\"LZW\",\"INTERLEAVE\":\"BAND\"", "256, 256"), "GDAL 3.11.3");
        check("Größe, Band, Zelltyp, NODATA: " + r.summary(), r.getWidth() == 4001 && r.getHeight() == 3001
                && r.getBands().size() == 1 && "Float32".equals(r.getCellType()) && r.getNoData() == -9999.0);
        check("Die EPSG-Nummer kommt von der Wurzel des WKT, nicht von einem Teil darin", r.getEpsg() == 25832
                && "ETRS89 / UTM zone 32N".equals(r.getCrsName()));
        double[] e = r.getExtent();
        check("Lage und Ausdehnung aus den sechs Zahlen", r.isGeoreferenced() && e[0] == 500000 && e[3] == 6000000
                && e[2] == 540010 && e[1] == 5969990);
        check("Komprimiert und gekachelt: kein schlichtes TIFF, aber ein Format, das importFrom kennt", r.isCompressed()
                && r.isTiled() && !r.isPlainTiff() && "TIFF".equals(r.importFormat()));
        check("Die Zeile zum Lesen nennt alles Wichtige", r.summary().equals(
                "GTiff · 4001 × 3001 · 1 Band Float32 · EPSG:25832 · NODATA -9999 · LZW · gekachelt"));

        String wkt1 = "GEOGCS[\\\"WGS 84\\\",DATUM[\\\"WGS_1984\\\",SPHEROID[\\\"WGS 84\\\",6378137,298.257223563,"
                + "AUTHORITY[\\\"EPSG\\\",\\\"7030\\\"]],AUTHORITY[\\\"EPSG\\\",\\\"6326\\\"]],AUTHORITY[\\\"EPSG\\\",\\\"4326\\\"]]";
        RasterFile g = RasterFile.fromGdalJson(f, sampleInfo(wkt1, "10.5, 0.0001, 0.0, 54.2, 0.0, -0.0001",
                "\"INTERLEAVE\":\"BAND\"", "4001, 1"), "GDAL 3.4.1");
        check("Auch die alte WKT-Schreibweise (GDAL 3.4) liefert die Nummer; unkomprimiert in Streifen ist schlicht",
                g.getEpsg() == 4326 && g.isPlainTiff() && !g.isTiled());

        RasterFile n = RasterFile.fromGdalJson(f, sampleInfo("", "0.0, 1.0, 0.0, 0.0, 0.0, 1.0", "", "4001, 1"), "GDAL 3.4.1");
        check("Ohne Georeferenz meldet GDAL die Einheitsabbildung: Das gilt als „keine Lage“", !n.isGeoreferenced()
                && n.getEpsg() == 0 && n.summary().contains("ohne Georeferenz"));
        boolean thrown = false;
        try {
            RasterFile.fromGdalJson(f, "ERROR 4: not recognized as a supported file format.", "GDAL");
        } catch (IllegalArgumentException ex) {
            thrown = true;
        }
        check("Eine Antwort ohne JSON wird abgelehnt", thrown);
        check("Zahlen fürs SQL: ohne Tausenderpunkt, mit Punkt, ohne angehängte Nullen", "500000".equals(RasterFile.plain(500000.0))
                && "-0.0001".equals(RasterFile.plain(-0.0001)) && "54.2".equals(RasterFile.plain(54.2))
                && Double.parseDouble(RasterFile.plain(8.983152841195215E-5)) == 8.983152841195215E-5);
    }

    private static void testTiffTags(File home) throws Exception {
        System.out.println("TIFF-Kopf ohne GDAL");
        File f = new File(home, "hoehen.tif");
        TestTiff.writeFloat(f, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        RasterFile r = TiffTags.read(f);
        double[] g = r.getGeoTransform();
        check("Größe, Zelltyp, NODATA: " + r.summary(), r.getWidth() == 40 && r.getHeight() == 30
                && "Float32".equals(r.getCellType()) && r.getNoData() != null && r.getNoData() == -9999.0);
        check("EPSG-Nummer und Lage aus den GeoTIFF-Angaben", r.getEpsg() == 25832 && g != null && g[0] == 600000 && g[1] == 25
                && g[3] == 6010000 && g[5] == -25 && g[2] == 0 && g[4] == 0);
        check("Unkomprimiert, in Streifen: schlicht", r.isPlainTiff() && "TIFF-Kopf".equals(r.getSource()));

        File b = new File(home, "bild.tif");
        TestTiff.writeByte(b, 16, 8, 10.5, 54.2, 0.001, 4326);
        RasterFile rb = TiffTags.read(b);
        check("8-Bit-Bild in Länge/Breite: " + rb.summary(), "Byte".equals(rb.getCellType()) && rb.getEpsg() == 4326
                && rb.getNoData() == null && Math.abs(rb.getExtent()[2] - 10.516) < 1e-9);
        File rgb = new File(home, "farbe.tif");
        TestTiff.writeRgb(rgb, 12, 9, 10.5, 54.2, 0.001, 4326);
        RasterFile rr = TiffTags.read(rgb);
        check("Drei Bänder: Die Angaben je Band stehen an anderer Stelle der Datei und werden von dort gelesen: " + rr.summary(),
                rr.getBands().size() == 3 && "Byte".equals(rr.getCellType()) && rr.getWidth() == 12 && rr.isPlainTiff());
        File n = new File(home, "ohne.tif");
        TestTiff.writeByte(n, 4, 4, 0, 0, 1, 0);
        check("TIFF ohne GeoTIFF-Angaben hat keine Lage", !TiffTags.read(n).isGeoreferenced() && TiffTags.read(n).getEpsg() == 0);

        File big = new File(home, "gross.tif");
        try (FileOutputStream o = new FileOutputStream(big)) {
            o.write(new byte[] {'I', 'I', 43, 0, 8, 0, 0, 0, 16, 0, 0, 0, 0, 0, 0, 0});
        }
        check("BigTIFF wird erkannt und gemeldet", TiffTags.looksLikeTiff(big) && TiffTags.read(big).isBigTiff()
                && TiffTags.read(big).summary().contains("BigTIFF"));
        File txt = new File(home, "text.txt");
        Files.write(txt.toPath(), "ncols 4\nnrows 4\n".getBytes(StandardCharsets.US_ASCII));
        boolean thrown = false;
        try {
            TiffTags.read(txt);
        } catch (IOException ex) {
            thrown = ex.getMessage().startsWith("Kein TIFF");
        }
        check("Was kein TIFF ist, wird als solches gemeldet", thrown && !TiffTags.looksLikeTiff(txt));
        boolean noGdal = false;
        try {
            RasterGdal.inspect(txt, null);
        } catch (IOException ex) {
            noGdal = ex.getMessage().contains("Ohne GDAL liest das Programm nur TIFF");
        }
        check("Ohne GDAL: TIFF geht über den Kopf, alles andere nennt den Grund", noGdal
                && RasterGdal.inspect(f, null).getEpsg() == 25832);
    }

    // ------------------------------------------------------------------ Installationen und Umgebung

    private static File fakeInstallDir(File root, String name, String... subdirs) throws IOException {
        File bin = new File(root, name);
        if (!bin.mkdirs() && !bin.isDirectory()) {
            throw new IOException("Ordner nicht anlegbar: " + bin);
        }
        // je nach Betriebssystem sucht das Programm gdalinfo oder gdalinfo.exe
        for (String exe : new String[] {"gdalinfo", "gdalinfo.exe", "gdal_translate", "gdal_translate.exe"}) {
            Files.write(new File(bin, exe).toPath(), new byte[] {0});
        }
        for (String s : subdirs) {
            new File(bin, s.replace('/', File.separatorChar)).mkdirs();
        }
        return bin;
    }

    private static void testEnvironment(File home) throws Exception {
        System.out.println("Installationen und ihre Umgebung");
        File root = new File(home, "progs");
        // wie das eigenständige GDAL: Programme, Plugins, Daten und PROJ in einem Ordner
        File own = fakeInstallDir(root, "GDAL", "gdalplugins", "gdal-data", "projlib");
        // wie QGIS: bin neben apps und share
        File qgis = fakeInstallDir(new File(root, "QGIS 3.44.3"), "bin", "../apps/gdal/lib/gdalplugins",
                "../apps/gdal/share/gdal", "../share/proj");
        GdalInstall a = GdalInstall.at(own);
        GdalInstall q = GdalInstall.at(qgis);
        check("Beide Zuschnitte werden erkannt, jeder mit seinen eigenen Ordnern", a != null && q != null
                && a.getPluginDir().getName().equals("gdalplugins") && a.getDataDir().getName().equals("gdal-data")
                && a.getProjDir().getName().equals("projlib") && q.getPluginDir().getPath().contains("apps")
                && q.getProjDir().getName().equals("proj"));
        check("Ein Ordner ohne gdalinfo ist keine Installation", GdalInstall.at(root) == null && GdalInstall.at(null) == null);

        // die Lage auf dem Rechner: Die Variablen des eigenständigen GDAL gelten systemweit
        Map<String, String> env = new LinkedHashMap<String, String>();
        env.put("Path", own.getPath() + File.pathSeparator + new File(root, "oracle/bin").getPath() + File.pathSeparator
                + qgis.getPath() + File.pathSeparator + new File(root, "system32").getPath());
        env.put("GDAL_DRIVER_PATH", a.getPluginDir().getPath());
        env.put("GDAL_DATA", a.getDataDir().getPath());
        env.put("PROJ_LIB", a.getProjDir().getPath());
        env.put("NLS_LANG", "GERMAN_GERMANY.WE8MSWIN1252");
        check("Systemweite Variablen, die auf die andere Installation zeigen, fallen auf: " + q.foreignSettings(env),
                q.foreignSettings(env).size() == 3 && a.foreignSettings(env).isEmpty());

        Map<String, String> forQgis = new LinkedHashMap<String, String>(env);
        q.applyEnvironment(forQgis, Collections.singletonList(own));
        String[] path = forQgis.get("Path").split(java.util.regex.Pattern.quote(File.pathSeparator));
        check("Ein Lauf mit dem GDAL von QGIS bekommt dessen Plugins, Daten und PROJ statt der fremden",
                forQgis.get("GDAL_DRIVER_PATH").equals(q.getPluginDir().getPath())
                        && forQgis.get("GDAL_DATA").equals(q.getDataDir().getPath())
                        && forQgis.get("PROJ_LIB").equals(q.getProjDir().getPath())
                        && forQgis.get("PROJ_DATA").equals(q.getProjDir().getPath()));
        check("Sein Programmordner steht vorn im Suchpfad, der der anderen Installation ist heraus, der Rest bleibt: "
                + Arrays.asList(path).size() + " Einträge", path.length == 3 && path[0].equals(qgis.getPath())
                && path[1].endsWith("bin") && path[2].endsWith("system32") && !forQgis.containsKey("PATH"));

        check("Für die Oracle-Treiber: Sprache bleibt, Zahlen mit Punkt, Text als UTF-8: " + forQgis.get("NLS_LANG"),
                "GERMAN_AMERICA.AL32UTF8".equals(forQgis.get("NLS_LANG")));
        Map<String, String> forOwn = new LinkedHashMap<String, String>(env);
        a.applyEnvironment(forOwn, Collections.singletonList(qgis));
        check("Umgekehrt genauso: das eigenständige GDAL mit seinen Ordnern, ohne QGIS im Suchpfad",
                forOwn.get("GDAL_DRIVER_PATH").equals(a.getPluginDir().getPath())
                        && forOwn.get("Path").startsWith(own.getPath() + File.pathSeparator)
                        && !forOwn.get("Path").contains(qgis.getPath()));

        File bare = fakeInstallDir(root, "nackt");
        Map<String, String> forBare = new LinkedHashMap<String, String>(env);
        GdalInstall.at(bare).applyEnvironment(forBare, Arrays.asList(own, qgis));
        check("Hat eine Installation keine eigenen Ordner, werden die fremden Variablen nur entfernt",
                !forBare.containsKey("GDAL_DRIVER_PATH") && !forBare.containsKey("GDAL_DATA") && !forBare.containsKey("PROJ_LIB"));

        List<File> found = GdalFinder.candidates(Collections.singletonList(new File(root, "QGIS 3.44.3")), env);
        check("Gefunden wird über eigene Angaben (auch der Hauptordner eines Pakets) und den Suchpfad, jede nur einmal: "
                + found.size(), found.size() >= 2 && found.get(0).equals(qgis) && found.get(1).equals(own)
                && found.indexOf(qgis) == found.lastIndexOf(qgis));

        Settings st = new Settings(new File(home, "gdal.properties"));
        GdalSetup setup = new GdalSetup(st);
        check("Ein genannter Ordner wird gemerkt; einer ohne GDAL nicht", setup.addDir(new File(root, "QGIS 3.44.3"))
                && setup.addDir(own) && !setup.addDir(root) && setup.extraDirs().size() == 2
                && setup.extraDirs().get(0).equals(qgis) && st.get(GdalSetup.KEY_DIRS, "").contains("|"));
    }

    private static final class RunRec implements GdalRun.Listener {
        final List<String> lines = new ArrayList<String>();
        final List<Integer> percents = new ArrayList<Integer>();
        GdalRun.Result result;

        @Override
        public void line(boolean error, String text) {
            lines.add((error ? "E:" : "O:") + text);
        }

        @Override
        public void progress(int percent) {
            percents.add(percent);
        }

        @Override
        public void finished(GdalRun.Result r) {
            result = r;
        }
    }

    private static String logOf(File log) throws IOException {
        return log.isFile() ? new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8) : "";
    }

    private static void testRun(File home) throws Exception {
        System.out.println("GDAL-Läufe");
        check("Fortschritt aus der Punktezeile: je Zahl oder Punkt 2,5 Prozent", GdalRun.percentOf("0...10...20") == 20
                && GdalRun.percentOf("0..") == 5 && GdalRun.percentOf("0...10...20...30...40...50...60...70...80...90...100 - done.") == 100
                && GdalRun.percentOf("0...10...20...30...40...50") == 50);
        check("Gewöhnliche Zeilen sind kein Fortschritt", GdalRun.percentOf("0") == -1 && GdalRun.percentOf("Input file size is 40, 30") == -1
                && GdalRun.percentOf("0.5 0.25") == -1 && GdalRun.percentOf("") == -1);

        File log = new File(home, "gdal-aufrufe.log");
        final GdalInstall old = FakeGdal.install(new File(home, "progs/GDAL"), "3.4.1", true, true, "geheim!", log);
        final GdalInstall neu = FakeGdal.install(new File(home, "progs/QGIS 3.44.3/bin"), "3.11.3", false, false, "", log);
        GdalFinder.probe(old, Collections.<File>emptyList());
        GdalFinder.probe(neu, Collections.<File>emptyList());
        check("Version und Treiber der alten Installation: " + old.label(), old.isUsable() && "3.4.1".equals(old.getVersion())
                && old.hasGeoRaster() && old.hasOci() && old.raster("GTiff") != null && !old.hasNewCli());
        check("Die neue kennt GeoRaster nur als Platzhalter eines Plugins: nicht benutzbar, mit Hinweis: " + neu.getWarnings(),
                neu.isUsable() && "3.11.3".equals(neu.getVersion()) && !neu.hasGeoRaster() && !neu.hasOci() && neu.hasNewCli()
                        && neu.getWarnings().contains("Plugin für GeoRaster ließ sich nicht laden"));
        check("GPKG steht als Treiber für beides in beiden Listen", old.raster("GPKG") != null && old.vector("gpkg") != null
                && old.vector("GTiff") == null);

        final GdalSetup setup = new GdalSetup(new Settings(new File(home, "run.properties")), () -> Arrays.asList(old, neu));
        setup.scan();
        check("Wahl der Installation: die neueste für Auskunft und Vorstufe, die mit GeoRaster-Treiber fürs Laden",
                setup.converter() == neu && setup.loader() == old && setup.getInstalls().get(0) == neu
                        && setup.othersOf(neu).size() == 1);

        File tif = new File(home, "lauf.tif");
        TestTiff.writeFloat(tif, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        File outFile = new File(home, "lauf_out.tif");
        final RunRec rec = new RunRec();
        final GdalCommand cmd = RasterGdal.prepare(neu, tif, outFile, new RasterRequest(), true);
        ui(() -> GdalRun.start(cmd, setup.othersOf(neu), rec));
        check("Ein Lauf meldet Fortschritt bis 100, seine Zeilen und das Ende", waitFor(() -> rec.result != null, 20000)
                && rec.result.isOk() && rec.percents.size() >= 2 && rec.percents.get(rec.percents.size() - 1) == 100
                && rec.lines.contains("O:Input file size is 40, 30") && outFile.length() > 0);
        boolean ascending = true;
        for (int i = 1; i < rec.percents.size(); i++) {
            ascending &= rec.percents.get(i) > rec.percents.get(i - 1);
        }
        check("Der Fortschritt steigt nur; die Punktezeile selbst erscheint nicht als Text", ascending
                && !rec.lines.toString().contains("...") && !rec.result.getOut().contains("..."));
        String logged = logOf(log);
        check("Der Prozess lief mit dem Programmordner seiner Installation vorn im Suchpfad",
                logged.contains("PATH0=" + new File(home, "progs/QGIS 3.44.3/bin").getPath()));

        File bad = new File(home, "bricht.tif");
        Files.copy(tif.toPath(), bad.toPath());
        GdalRun.Result failedRun = GdalRun.capture(RasterGdal.prepare(neu, bad, outFile, new RasterRequest(), true),
                setup.othersOf(neu), 20000);
        check("Ein Fehler von GDAL kommt mit seiner ersten Fehlerzeile an: " + failedRun.problem(), !failedRun.isOk()
                && failedRun.getExitCode() == 1 && failedRun.problem().equals("ERROR 1: bricht.tif: Kann Block 3 nicht lesen"));

        GdalInstall none = GdalInstall.launched(home, Arrays.asList(new File(home, "gibtsnicht").getPath()));
        GdalRun.Result noStart = GdalRun.capture(new GdalCommand(none, "gdalinfo").arg("--version"), null, 5000);
        check("Lässt sich das Programm nicht starten, sagt die Meldung das: " + noStart.problem(), !noStart.isOk()
                && noStart.getStartProblem() != null && noStart.problem().startsWith("gdalinfo ließ sich nicht starten"));

        File slow = new File(home, "langsam.tif");
        Files.copy(tif.toPath(), slow.toPath());
        final RunRec slowRec = new RunRec();
        final GdalRun[] run = new GdalRun[1];
        ui(() -> run[0] = GdalRun.start(RasterGdal.prepare(neu, slow, outFile, new RasterRequest(), true), null, slowRec));
        boolean started = waitFor(() -> !slowRec.percents.isEmpty(), 20000);
        long t0 = System.currentTimeMillis();
        run[0].cancel();
        check("Ein laufender Aufruf lässt sich abbrechen", started && waitFor(() -> slowRec.result != null, 8000)
                && slowRec.result.isCancelled() && !slowRec.result.isOk() && System.currentTimeMillis() - t0 < 6000
                && slowRec.result.problem().equals("Abgebrochen"));
        GdalRun.Result timeout = GdalRun.capture(RasterGdal.prepare(neu, slow, outFile, new RasterRequest(), true), null, 700);
        check("Eine Auskunft, die nicht antwortet, endet nach ihrer Frist", timeout.isTimedOut() && !timeout.isOk());

        GdalCommand secret = new GdalCommand(old, "gdal_translate").secret("geheim!")
                .arg("-of", "GeoRaster", "C:\\Daten\\mit leer.tif", "geor:DEMO/geheim!@PDBORCL,GR_SIMPLE,RASTER",
                        "-co", "INSERT=(RID, RASTER) VALUES (8, SDO_GEOR.INIT('GR_SIMPLE_RDT'))");
        check("Die Anzeige maskiert das Passwort und setzt Anführungszeichen, wo Leerzeichen stehen: " + secret.display(),
                secret.display().equals("gdal_translate -of GeoRaster \"C:\\Daten\\mit leer.tif\" geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER"
                        + " -co \"INSERT=(RID, RASTER) VALUES (8, SDO_GEOR.INIT('GR_SIMPLE_RDT'))\"")
                        && secret.commandLine().contains("geor:DEMO/geheim!@PDBORCL,GR_SIMPLE,RASTER"));

        RasterFile info = RasterGdal.inspect(tif, setup);
        check("Datei-Auskunft über GDAL: " + info.summary() + " (" + info.getSource() + ")", info.getEpsg() == 25832
                && "GDAL 3.11.3".equals(info.getSource()) && info.getGeoTransform()[1] == 25 && info.isPlainTiff());
        File asc = new File(home, "gelaende.asc");
        Files.write(asc.toPath(), "ncols 40\nnrows 30\n".getBytes(StandardCharsets.US_ASCII));
        RasterFile ascInfo = RasterGdal.inspect(asc, setup);
        check("Ein Format, das nur GDAL liest: " + ascInfo.summary(), "AAIGrid".equals(ascInfo.getDriver())
                && ascInfo.importFormat() == null && ascInfo.getEpsg() == 25832);
    }

    // ------------------------------------------------------------------ SQL und Plan

    private static List<String[]> grSimpleRows() {
        return Arrays.asList(new String[] {"C", "RID", "NUMBER", "1"}, new String[] {"C", "RASTER", "SDO_GEORASTER", "2"},
                new String[] {"N", "7", null, "0"}, new String[] {"P", "RID", null, "1"},
                new String[] {"R", "GR_SIMPLE_RDT", null, "0"});
    }

    private static void testSql() throws Exception {
        System.out.println("SQL rund um GeoRaster");
        RasterTarget fresh = RasterTarget.fresh("hoehen");
        String script = RasterSql.createScript(fresh);
        check("Neue Tabelle: Schlüssel über Sequence und Trigger, keine IDENTITY-Spalte", script.contains("CREATE TABLE HOEHEN (")
                && script.contains("CREATE SEQUENCE HOEHEN_SEQ") && script.contains("CREATE OR REPLACE TRIGGER HOEHEN_BI")
                && script.contains(":NEW.ID := HOEHEN_SEQ.NEXTVAL;") && !script.toUpperCase().contains("IDENTITY")
                && script.contains("RASTER   SDO_GEORASTER"));
        check("Dazu die Rasterdatentabelle als Objekttabelle mit ihrem Schlüssel", script.contains(
                "CREATE TABLE HOEHEN_RDT OF SDO_RASTER (\n  PRIMARY KEY (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber)")
                && script.contains("SDO_GEOR_UTL.createDMLTrigger('HOEHEN', 'RASTER');"));
        List<SqlStatement> parts = SqlScriptSplitter.split(script);
        check("Das Worksheet zerlegt das Skript in seine fünf Anweisungen: " + parts.size(), parts.size() == 5
                && parts.get(2).getText().contains("END;") && parts.get(2).getText().toUpperCase().startsWith("CREATE OR REPLACE TRIGGER")
                && parts.get(4).getText().trim().startsWith("BEGIN"));

        RasterTarget gr = RasterTarget.existing("gr_simple", "raster", grSimpleRows());
        check("Vorhandene Tabelle gelesen: Schlüsselspalte, RDT, kein eigener Trigger, 7 Raster", gr.exists() && gr.rdtExists()
                && "RID".equals(gr.getIdColumn()) && "GR_SIMPLE_RDT".equals(gr.getRdt()) && !gr.isKeyByTrigger()
                && gr.getRasters() == 7 && gr.getNameColumn() == null && gr.problem() == null && !gr.needsSetup());
        check("Fehlt nur die RDT, legt das Skript nur sie an", RasterSql.createScript(RasterTarget.existing("T2", "RASTER",
                Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "RASTER", "SDO_GEORASTER", "2"},
                        new String[] {"P", "ID", null, "1"}))).trim().startsWith("-- Rasterdatentabelle")
                && !RasterSql.createScript(RasterTarget.existing("T2", "RASTER", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "RASTER", "SDO_GEORASTER", "2"}, new String[] {"P", "ID", null, "1"}))).contains("CREATE SEQUENCE"));
        RasterTarget typedNew = RasterTarget.typed("neu_1", Collections.singletonList(new String[] {"N", "0", null, "0"}));
        RasterTarget typedBad = RasterTarget.typed("ohne_raster", Collections.singletonList(new String[] {"C", "ID", "NUMBER", "1"}));
        RasterTarget typedOld = RasterTarget.typed("gr_simple", grSimpleRows());
        check("Ein eingegebener Name: neu, schon da mit GeoRaster, oder schon da ohne: " + typedBad.problem(),
                !typedNew.exists() && typedNew.problem() == null && typedOld.exists() && "RID".equals(typedOld.getIdColumn())
                        && typedBad.problem().equals("OHNE_RASTER gibt es schon, aber ohne GeoRaster-Spalte"));
        check("Namen, die keine sind, werden abgelehnt", RasterTarget.fresh("drop table x").problem() != null
                && RasterTarget.fresh("").problem().equals("Zieltabelle fehlt") && RasterTarget.fresh("1abc").problem() != null);

        RasterFile file = new RasterFile(new File("hoehen.tif"), "Test");
        File tmp = File.createTempFile("oradev", ".tif");
        TestTiff.writeFloat(tmp, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        file = TiffTags.read(tmp);
        RasterRequest req = new RasterRequest().name("Höhen 'SH'").srid(25832).pyramid(true)
                .resampling(RasterRequest.Resampling.BILINEAR);
        String block = RasterSql.importBlock(fresh, req, file, "TIFF", "hoehen.tif");
        check("Ladeblock für die eigene Tabelle: Der Schlüssel kommt aus dem Trigger zurück, Hochkommas sind verdoppelt",
                block.contains("INSERT INTO HOEHEN (NAME, QUELLE, RASTER)\n  VALUES ('Höhen ''SH''', 'hoehen.tif', SDO_GEOR.init('HOEHEN_RDT'))\n  RETURNING ID INTO n;")
                        && block.contains("SDO_GEOR.importFrom(gr, 'blocking=OPTIMALPADDING,blocksize=(512,512,1)', 'TIFF', :datei);")
                        && block.contains(":id := n;")
                        && !block.toUpperCase().contains("COMMIT"));
        check("Die Georeferenz steht mit ihren Zahlen im Block: Spalte, Zeile, Ursprung", block.contains(
                "SDO_GEOR.georeference(gr, 25832, 1,\n      SDO_NUMBER_ARRAY(25, 0, 600000),\n      SDO_NUMBER_ARRAY(0, -25, 6010000));")
                && block.contains("gr.spatialExtent := SDO_GEOR.generateSpatialExtent(gr);")
                && block.contains("SDO_GEOR.addNODATA(gr, 0, -9999);")
                && block.contains("SDO_GEOR.generatePyramid(gr, 'resampling=BILINEAR');"));
        String jdbc = RasterSql.forJdbc(block);
        int marks = jdbc.length() - jdbc.replace("?", "").length();
        check("Für JDBC: genau zwei Platzhalter, erst die Datei, dann der Schlüssel, keine Kommentarzeilen", marks == 2
                && jdbc.indexOf("'TIFF', ?)") > 0 && jdbc.indexOf("? := n;") > jdbc.indexOf("'TIFF', ?)") && !jdbc.contains("--")
                && !jdbc.contains(":datei"));

        String old = RasterSql.importBlock(gr, new RasterRequest().srid(0).spatialExtent(true).blockSize(512).deflate(true),
                file, "TIFF", "hoehen.tif");
        check("Tabelle ohne Trigger: größter Schlüssel plus eins; ohne SRID keine Georeferenz; Speicherangaben wie gewählt",
                old.contains("SELECT NVL(MAX(RID), 0) + 1 INTO n FROM GR_SIMPLE;")
                        && old.contains("INSERT INTO GR_SIMPLE (RID, RASTER)\n  VALUES (n, SDO_GEOR.init('GR_SIMPLE_RDT'));")
                        && !old.contains("georeference") && !old.contains("spatialExtent") && !old.contains("RETURNING")
                        && old.contains("importFrom(gr, 'blocking=OPTIMALPADDING,blocksize=(512,512,1),compression=DEFLATE', 'TIFF', :datei)")
                        && RasterSql.importBlock(gr, new RasterRequest().blockSize(0), file, "TIFF", "x.tif").contains("importFrom(gr, NULL, 'TIFF', :datei)"));
        check("Katalog und Einzelheiten fragen die Datenbank, wie sie ist", RasterSql.catalogList().contains("user_sdo_geor_sysdata")
                && RasterSql.details(gr).startsWith("SELECT t.RID,\n       t.RASTER.rasterDataTable AS rdt")
                && RasterSql.details(gr).contains("SDO_GEOR.getModelSRID(t.RASTER) AS srid")
                && RasterSql.validate(gr).contains("SDO_GEOR.validateGeoRaster(t.RASTER)")
                && RasterSql.targetProbe("gr_simple", "raster").contains("WHERE table_name = 'GR_SIMPLE'"));
        tmp.delete();
    }

    private static GdalSetup fakeSetup(File home, boolean withLoader, boolean withConverter, File log) {
        final List<GdalInstall> list = new ArrayList<GdalInstall>();
        if (withLoader) {
            list.add(FakeGdal.install(new File(home, "progs/GDAL"), "3.4.1", true, true, "geheim!", log));
        }
        if (withConverter) {
            list.add(FakeGdal.install(new File(home, "progs/QGIS 3.44.3/bin"), "3.11.3", false, false, "", log));
        }
        GdalSetup s = new GdalSetup(new Settings(new File(home, "plan.properties")), () -> list);
        s.scan();
        return s;
    }

    private static void testPlan(File home) throws Exception {
        System.out.println("Plan eines Imports");
        File tif = new File(home, "plan.tif");
        TestTiff.writeFloat(tif, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        RasterFile plain = TiffTags.read(tif);
        RasterTarget gr = RasterTarget.existing("GR_SIMPLE", "RASTER", grSimpleRows());
        GdalSetup both = fakeSetup(home, true, true, null);
        GdalSetup none = new GdalSetup(new Settings(new File(home, "none.properties")), () -> new ArrayList<GdalInstall>());
        none.scan();

        RasterPlan p = RasterPlan.build(plain, gr, new RasterRequest().srid(25832), none, true, "DEMO");
        check("Schlichtes TIFF über die Sitzung: ein Schritt, ganz ohne GDAL", p.isRunnable() && p.getSteps().size() == 1
                && p.getSteps().get(0).getKind() == RasterPlan.Step.Kind.SQL && !p.hasPrepare()
                && p.preview().startsWith("-- 1. Laden über die Sitzung nach GR_SIMPLE.RASTER") && p.preview().contains("DECLARE"));
        check("Ohne Verbindung läuft nichts; der Plan steht trotzdem da", !RasterPlan.build(plain, gr, new RasterRequest(), none, false, "")
                .isRunnable() && "Nicht verbunden".equals(RasterPlan.build(plain, gr, new RasterRequest(), none, false, "").getBlocker())
                && !RasterPlan.build(plain, gr, new RasterRequest(), none, false, "").preview().isEmpty());
        check("Ohne Datei und ohne Ziel nennt der Plan, was fehlt", "Erst eine Rasterdatei wählen".equals(
                RasterPlan.build(null, gr, new RasterRequest(), none, true, "").getBlocker())
                && "Zieltabelle fehlt".equals(RasterPlan.build(plain, null, new RasterRequest(), none, true, "").getBlocker()));

        RasterPlan n = RasterPlan.build(plain, gr, new RasterRequest().srid(25832).normalize(true), both, true, "DEMO");
        check("Mit Vorstufe: erst GDAL (die neueste Installation), dann der Block", n.isRunnable() && n.getSteps().size() == 2
                && n.getSteps().get(0).getKind() == RasterPlan.Step.Kind.GDAL && n.getSteps().get(0).getTitle().startsWith("Vorstufe mit GDAL 3.11.3")
                && n.getSteps().get(0).getText().startsWith("gdal_translate -of GTiff -co COMPRESS=NONE -co TILED=NO -co INTERLEAVE=PIXEL -co BIGTIFF=NO "));
        check("Die Vorstufe ohne GDAL geht nicht", !RasterPlan.build(plain, gr, new RasterRequest().normalize(true), none, true, "")
                .isRunnable());

        RasterPlan w = RasterPlan.build(plain, gr, new RasterRequest().srid(4326).targetEpsg(4326), both, true, "DEMO");
        check("Umrechnen: gdalwarp ins Zielsystem; die Lage kommt danach aus der neuen Datei", w.isRunnable()
                && w.getSteps().get(0).getText().startsWith("gdalwarp -t_srs EPSG:4326 -r bilinear -overwrite -of GTiff")
                && w.getSteps().get(1).getText().startsWith("-- Die Georeferenz (SRID 4326) kommt nach dem Umrechnen")
                && !w.getSteps().get(1).getText().contains("SDO_GEOR.georeference"));
        check("Umrechnen ins System, das die Datei schon hat, ist keine Vorstufe", !RasterPlan.build(plain, gr,
                new RasterRequest().srid(25832).targetEpsg(25832), both, true, "DEMO").hasPrepare());

        RasterFile asc = RasterGdal.inspect(writeAsc(home), both);
        check("Ein Format, das importFrom nicht kennt, bekommt die Vorstufe von selbst", RasterPlan.build(asc, gr,
                new RasterRequest().srid(25832), both, true, "DEMO").hasPrepare()
                && RasterPlan.build(asc, gr, new RasterRequest(), none, true, "").getBlocker().startsWith("Das Format AAIGrid muss erst umgewandelt werden"));

        RasterRequest viaGdal = new RasterRequest().route(RasterRequest.Route.GDAL).gdalDatabase("PDBORCL").srid(25832)
                .pyramid(true).resampling(RasterRequest.Resampling.NN).blockSize(256).deflate(true);
        RasterPlan g = RasterPlan.build(plain, gr, viaGdal, both, true, "DEMO");
        String load = g.getSteps().get(g.getSteps().size() - 1).getText();
        check("GDAL-Weg: die Installation mit GeoRaster-Treiber lädt, vorher bestimmt SQL den Schlüssel", g.isRunnable()
                && g.getSteps().size() == 2 && g.getSteps().get(0).getText().equals("SELECT NVL(MAX(RID), 0) + 1 FROM GR_SIMPLE")
                && g.getSteps().get(1).getTitle().startsWith("Laden mit GDAL 3.4.1 nach GR_SIMPLE.RASTER"));
        check("Der Aufruf steht da, das Passwort nicht: " + load, load.contains("geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER")
                && load.contains("\"INSERT=(RID, RASTER) VALUES (‹Schlüssel›, SDO_GEOR.INIT('GR_SIMPLE_RDT'))\"")
                && load.contains("-co BLOCKXSIZE=256 -co BLOCKYSIZE=256 -co COMPRESS=DEFLATE") && load.contains("-co GENPYRAMID=NN")
                && !load.contains("PASSWORT") && !load.contains("-co SRID="));
        check("Weicht die SRID von der Datei ab, bekommt der Treiber sie genannt", RasterPlan.build(plain, gr,
                new RasterRequest().route(RasterRequest.Route.GDAL).gdalDatabase("PDBORCL").srid(8307), both, true, "DEMO")
                .preview().contains("-co SRID=8307"));
        GdalSetup onlyNew = fakeSetup(home, false, true, null);
        check("Ohne Installation mit GeoRaster-Treiber sagt der Plan das", RasterPlan.build(plain, gr, viaGdal, onlyNew, true, "DEMO")
                .getBlocker().startsWith("Keine GDAL-Installation mit GeoRaster-Treiber")
                && RasterPlan.build(plain, gr, new RasterRequest().route(RasterRequest.Route.GDAL), both, true, "DEMO")
                .getBlocker().startsWith("Für GDAL fehlt die Datenbank"));

        RasterPlan fresh = RasterPlan.build(plain, RasterTarget.fresh("HOEHEN"), new RasterRequest().srid(25832), none, true, "DEMO");
        check("Fehlt die Tabelle, läuft nichts von selbst: Der Plan zeigt das Skript und verlangt es zuerst", !fresh.isRunnable()
                && fresh.getBlocker().startsWith("HOEHEN gibt es noch nicht") && fresh.getSetupScript().contains("CREATE TABLE HOEHEN (")
                && fresh.preview().startsWith("-- Vorher anlegen") && fresh.preview().contains("--   CREATE SEQUENCE HOEHEN_SEQ"));
        String sheet = n.worksheetText();
        check("Fürs Worksheet: Der Ladeblock ist auskommentiert, weil nur das Werkzeug die Datei anhängen kann", sheet.contains(
                "-- Dieser Block läuft nur aus dem Werkzeug „Raster“") && sheet.contains("-- DECLARE")
                && SqlScriptSplitter.split(sheet).isEmpty());
        RasterFile lzw = RasterFile.fromGdalJson(tif, sampleInfo("", "500000.0, 10.0, 0.0, 6000000.0, 0.0, -10.0",
                "\"COMPRESSION\":\"LZW\"", "4001, 1"), "GDAL 3.11.3");
        check("Komprimiertes TIFF ohne Vorstufe: Der Plan sagt, dass Oracle es ablehnt", RasterPlan.build(lzw, gr,
                new RasterRequest().srid(25832), both, true, "DEMO").getHints().toString().contains("IMG-00705"));
        check("Hinweise: ohne SRID bleibt das Raster ohne Georeferenz", RasterPlan.build(plain, gr, new RasterRequest(), none, true, "")
                .getHints().toString().contains("Ohne SRID bleibt das Raster ohne Georeferenz"));
    }

    private static File writeAsc(File home) throws IOException {
        File asc = new File(home, "gelaende.asc");
        Files.write(asc.toPath(), "ncols 40\nnrows 30\n".getBytes(StandardCharsets.US_ASCII));
        return asc;
    }

    // ------------------------------------------------------------------ Import

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static final class ImpRec implements RasterImport.Listener {
        final List<String> steps = new ArrayList<String>();
        final List<String> lines = new ArrayList<String>();
        final List<Integer> percents = new ArrayList<Integer>();
        RasterImport.Outcome outcome;

        @Override
        public void step(int index, int total, String title) {
            steps.add(index + "/" + total + " " + title);
        }

        @Override
        public void line(String text, boolean error) {
            lines.add((error ? "E:" : "O:") + text);
        }

        @Override
        public void progress(int percent) {
            percents.add(percent);
        }

        @Override
        public void finished(RasterImport.Outcome o) {
            outcome = o;
        }
    }

    private static ImpRec runImport(final SqlRunner runner, final GdalSetup setup, final RasterFile file, final RasterTarget target,
                                    final RasterRequest req, final String password, long timeoutMs) throws Exception {
        final ImpRec rec = new ImpRec();
        ui(() -> {
            RasterPlan plan = RasterPlan.build(file, target, req, setup, true, "DEMO");
            RasterImport.start(new RasterImport.Host() {
                @Override
                public SqlRunner runner() {
                    return runner;
                }

                @Override
                public String user() {
                    return "DEMO";
                }

                @Override
                public char[] password() {
                    return password == null ? null : password.toCharArray();
                }
            }, setup, file, target, req, plan, rec);
        });
        waitFor(() -> rec.outcome != null, timeoutMs);
        return rec;
    }

    private static void testImport(File home) throws Exception {
        System.out.println("Import über die Sitzung und über den GDAL-Treiber");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "raster"));
        File log = new File(home, "import-aufrufe.log");
        GdalSetup setup = fakeSetup(home, true, true, log);
        File tif = new File(home, "import.tif");
        TestTiff.writeFloat(tif, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        RasterFile file = RasterGdal.inspect(tif, setup);
        RasterTarget gr = RasterTarget.existing("GR_SIMPLE", "RASTER", grSimpleRows());

        ImpRec a = runImport(runner, setup, file, gr, new RasterRequest().srid(25832), null, 8000);
        check("Über die Sitzung: Die Datei kommt vollständig als BLOB an, der Schlüssel kommt zurück", a.outcome != null
                && a.outcome.isOk() && db.lastBlobBytes == tif.length() && "42".equals(a.outcome.getId())
                && a.steps.size() == 1 && a.steps.get(0).startsWith("1/1 Laden über die Sitzung"));
        check("Es wird nicht festgeschrieben; die Sitzung gilt als offene Transaktion: " + a.outcome.getMessage(),
                !a.outcome.isCommitted() && db.commits == 0 && runner.hasOpenTransaction()
                        && a.outcome.getMessage().equals("Geladen nach GR_SIMPLE.RASTER, RID = 42. Noch nicht festgeschrieben: F11 Commit, F12 Rollback"));
        check("Der temporäre BLOB ist danach wieder freigegeben", db.openBlobs == 0);
        check("Der Block, der lief, ist der aus dem Plan, mit Georeferenz", db.lastImportBlock.contains(
                "SDO_NUMBER_ARRAY(25, 0, 600000)") && db.lastImportBlock.contains("'TIFF', ?)") && !db.lastImportBlock.contains(":datei"));

        ImpRec b = runImport(runner, setup, file, gr, new RasterRequest().srid(25832).normalize(true), null, 20000);
        check("Mit Vorstufe: zwei Schritte, Fortschritt von GDAL, geladen wird das Ergebnis der Vorstufe", b.outcome != null
                && b.outcome.isOk() && b.steps.size() == 2 && b.steps.get(0).startsWith("1/2 Vorstufe mit GDAL 3.11.3")
                && b.percents.contains(100) && b.lines.get(0).startsWith("O:gdal_translate -of GTiff"));
        File leftover = null;
        for (String l : b.lines) {
            if (l.startsWith("O:gdal_translate")) {
                String cmd = l.substring(2).trim();
                leftover = new File(cmd.substring(cmd.lastIndexOf(' ') + 1).replace("\"", ""));
            }
        }
        check("Die Zwischendatei ist danach wieder weg", leftover != null && leftover.getName().startsWith("oradev_raster_")
                && !leftover.exists());

        ImpRec w = runImport(runner, setup, file, gr, new RasterRequest().srid(4326).targetEpsg(4326), null, 20000);
        check("Umrechnen: Die Georeferenz im Block stammt aus der umgerechneten Datei", w.outcome != null && w.outcome.isOk()
                && db.lastImportBlock.contains("SDO_GEOR.georeference(gr, 4326, 1,")
                && db.lastImportBlock.contains("SDO_NUMBER_ARRAY(0.0001, 0, 10.5)")
                && db.lastImportBlock.contains("SDO_NUMBER_ARRAY(0, -0.0001, 54.2)"));
        check("Für die Auskunft über die neue Datei und fürs Umrechnen lief die neueste Installation", logOf(log).contains("gdalwarp\u0001-t_srs\u0001EPSG:4326"));

        ImpRec bad = runImport(runner, setup, file, gr, new RasterRequest().name("kaputt").srid(25832), null, 8000);
        RasterTarget named = RasterTarget.fresh("HOEHEN");
        ImpRec failedImp = runImport(runner, setup, file, RasterTarget.typed("HOEHEN", Arrays.asList(
                new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "NAME", "VARCHAR2", "2"},
                new String[] {"C", "RASTER", "SDO_GEORASTER", "3"}, new String[] {"P", "ID", null, "1"},
                new String[] {"T", "HOEHEN_BI", null, "0"}, new String[] {"O", "HOEHEN_RDT", null, "0"})),
                new RasterRequest().name("kaputt").srid(25832), null, 8000);
        check("Lehnt die Datenbank die Datei ab, kommt ihre Meldung an: " + (failedImp.outcome == null ? "" : failedImp.outcome.getMessage()),
                failedImp.outcome != null && !failedImp.outcome.isOk() && !failedImp.outcome.isCancelled()
                        && failedImp.outcome.getMessage().startsWith("Laden fehlgeschlagen: ORA-13464")
                        && bad.outcome != null && bad.outcome.isOk() && named.needsSetup());

        RasterTarget grNamed = RasterTarget.typed("HOEHEN", Arrays.asList(
                new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "NAME", "VARCHAR2", "2"},
                new String[] {"C", "RASTER", "SDO_GEORASTER", "3"}, new String[] {"P", "ID", null, "1"},
                new String[] {"T", "HOEHEN_BI", null, "0"}, new String[] {"O", "HOEHEN_RDT", null, "0"}));
        ImpRec packedImp = runImport(runner, setup, file, grNamed, new RasterRequest().name("gepackt").srid(25832), null, 8000);
        check("Lehnt Oracle die Kompression ab, nennt die Meldung den Ausweg: " + (packedImp.outcome == null ? "" : packedImp.outcome.getMessage()),
                packedImp.outcome != null && !packedImp.outcome.isOk() && packedImp.outcome.getMessage().equals(
                        "Laden fehlgeschlagen: ORA-13464: Fehler beim Laden von GeoRaster-Daten: IMG-00705: Unsupported compression."
                                + " Diese Kompression liest Oracle nicht: die Vorstufe einschalten."));
        final ImpRec slowRec = new ImpRec();
        final RasterImport[] slowImp = new RasterImport[1];
        final RasterTarget hoehen = RasterTarget.typed("HOEHEN", Arrays.asList(
                new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "NAME", "VARCHAR2", "2"},
                new String[] {"C", "RASTER", "SDO_GEORASTER", "3"}, new String[] {"P", "ID", null, "1"},
                new String[] {"T", "HOEHEN_BI", null, "0"}, new String[] {"O", "HOEHEN_RDT", null, "0"}));
        final RasterFile fFile = file;
        final GdalSetup fSetup = setup;
        ui(() -> {
            RasterRequest req = new RasterRequest().name("langsam").srid(25832);
            slowImp[0] = RasterImport.start(new RasterImport.Host() {
                @Override
                public SqlRunner runner() {
                    return runner;
                }

                @Override
                public String user() {
                    return "DEMO";
                }

                @Override
                public char[] password() {
                    return null;
                }
            }, fSetup, fFile, hoehen, req, RasterPlan.build(fFile, hoehen, req, fSetup, true, "DEMO"), slowRec);
        });
        Thread.sleep(300);
        ui(() -> slowImp[0].cancel());
        check("Ein laufendes Laden in der Datenbank lässt sich abbrechen", waitFor(() -> slowRec.outcome != null, 8000)
                && slowRec.outcome.isCancelled() && !slowRec.outcome.isOk() && "Abgebrochen".equals(slowRec.outcome.getMessage()));

        RasterRequest viaGdal = new RasterRequest().route(RasterRequest.Route.GDAL).gdalDatabase("PDBORCL").srid(25832);
        int before = db.commits;
        ImpRec g = runImport(runner, setup, file, gr, viaGdal, "geheim!", 20000);
        String logged = logOf(log);
        check("GDAL-Weg: erst der Schlüssel über SQL, dann lädt die Installation mit GeoRaster-Treiber", g.outcome != null
                && g.outcome.isOk() && g.steps.size() == 2 && g.steps.get(1).startsWith("2/2 Laden mit GDAL 3.4.1")
                && "8".equals(g.outcome.getId()) && g.outcome.isCommitted() && db.commits == before
                && g.outcome.getMessage().equals("Geladen nach GR_SIMPLE.RASTER, RID = 8. GDAL hat festgeschrieben"));
        check("GDAL bekam den Verbindungsstring mit Passwort und die Zeile mit dem Schlüssel", logged.contains(
                "geor:DEMO/geheim!@PDBORCL,GR_SIMPLE,RASTER") && logged.contains("INSERT=(RID, RASTER) VALUES (8, SDO_GEOR.INIT('GR_SIMPLE_RDT'))"));
        check("Der Oracle-Client von GDAL lief mit Punkt als Dezimalzeichen; der Lauf meldet keinen Fehler",
                logged.contains("NLS_LANG=") && logged.contains("_AMERICA.AL32UTF8") && !g.outcome.hasWarnings()
                        && !g.lines.toString().contains("ORA-06502"));
        File warns = new File(home, "warnt.tif");
        Files.copy(tif.toPath(), warns.toPath());
        ImpRec wn = runImport(runner, setup, RasterGdal.inspect(warns, setup), gr, viaGdal, "geheim!", 20000);
        check("Meldet GDAL einen Fehler und endet trotzdem gut, sagt das Ergebnis es: " + (wn.outcome == null ? "" : wn.outcome.getMessage()),
                wn.outcome != null && wn.outcome.isOk() && wn.outcome.hasWarnings() && wn.outcome.getMessage().contains(
                        "dabei aber einen Fehler gemeldet; dem Raster kann etwas fehlen: ERROR 1: ORA-06502"));
        check("Im Verlauf steht der Aufruf maskiert; das Passwort kommt in keiner Zeile vor", g.lines.toString().contains(
                "geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER") && !g.lines.toString().contains("geheim!") && g.percents.contains(100));

        ImpRec wrong = runImport(runner, setup, file, gr, viaGdal, "falsch", 20000);
        check("Falsches Passwort: Die Meldung von GDAL kommt an, und auch darin ist das Passwort maskiert: "
                + (wrong.outcome == null ? "" : wrong.outcome.getMessage()), wrong.outcome != null && !wrong.outcome.isOk()
                && wrong.outcome.getMessage().equals("GDAL meldet: ERROR 1: ORA-01017: invalid username/password; logon denied (geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER)")
                && !wrong.lines.toString().contains("falsch"));
        ImpRec odd = runImport(runner, setup, file, gr, viaGdal, "ab@cd", 8000);
        check("Ein Passwort mit Trennzeichen des Treibers wird abgelehnt, bevor GDAL startet", odd.outcome != null
                && !odd.outcome.isOk() && odd.outcome.getMessage().startsWith("Das Passwort enthält ein Zeichen")
                && !logOf(log).contains("ab@cd"));
        ImpRec nopw = runImport(runner, setup, file, gr, viaGdal, null, 8000);
        check("Ohne Passwort (Abfrage abgebrochen) startet GDAL nicht", nopw.outcome != null && !nopw.outcome.isOk()
                && nopw.outcome.getMessage().startsWith("Abgebrochen: ohne Passwort"));

        db.nextRasterId = 77;
        ImpRec trig = runImport(runner, setup, file, hoehen, new RasterRequest().route(RasterRequest.Route.GDAL)
                .gdalDatabase("PDBORCL").name("Höhen").srid(25832), "geheim!", 20000);
        check("Vergibt die Tabelle den Schlüssel selbst, entfällt der Schritt davor; die neue Zeile wird danach erfragt",
                trig.outcome != null && trig.outcome.isOk() && trig.steps.size() == 1 && "77".equals(trig.outcome.getId())
                        // der Umlaut hängt an der Zeichenkodierung des Prüfrechners; deshalb ohne ihn verglichen
                        && logOf(log).contains("INSERT=(NAME, RASTER) VALUES ('H")
                        && logOf(log).contains("hen', SDO_GEOR.INIT('HOEHEN_RDT'))"));
        db.nextRasterId = 42;
        check("Passwörter mit Trennzeichen erkennt die Prüfung", !RasterGdal.passwordFitsDriver("a/b".toCharArray())
                && !RasterGdal.passwordFitsDriver("a,b".toCharArray()) && !RasterGdal.passwordFitsDriver("a b".toCharArray())
                && !RasterGdal.passwordFitsDriver(new char[0]) && RasterGdal.passwordFitsDriver("Ab#12_x!".toCharArray()));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Oberfläche

    private static final class ViewHost implements RasterView.Host {
        SqlRunner runner;
        String password = "geheim!";
        final List<String> sheets = new ArrayList<String>();
        final List<String> hints = new ArrayList<String>();
        String status = "";
        int changes;
        Window window;

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public String user() { return runner == null ? "" : "DEMO"; }

        @Override
        public String gdalDatabase() { return runner == null ? null : "PDBORCL"; }

        @Override
        public char[] password() { return password == null ? null : password.toCharArray(); }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            sheets.add(title + (run ? " [läuft]" : "") + "\n" + sql);
        }

        @Override
        public void status(String text) { status = text; }

        @Override
        public void hint(String text) { hints.add(text); }

        @Override
        public Window window() { return window; }

        @Override
        public void changed() { changes++; }
    }

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            // gemalt wird auf dem EDT: Die Komponenten bewegen sich, ein zweiter Maler brächte sie durcheinander
            Thread.sleep(600);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static boolean settled(RasterView v) {
        return !v.isReading() && !v.isBusy();
    }

    private static void testView(File home) throws Exception {
        System.out.println("Werkzeugkasten „Raster“");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "rasterview"));
        final GdalSetup setup = fakeSetup(home, true, true, new File(home, "view-aufrufe.log"));
        final ViewHost host = new ViewHost();
        final RasterView[] v = new RasterView[1];
        final javax.swing.JFrame[] frame = new javax.swing.JFrame[1];
        ui(() -> {
            v[0] = new RasterView(host, setup);
            frame[0] = new javax.swing.JFrame("Raster");
            host.window = frame[0];
            frame[0].getContentPane().add(v[0]);
            frame[0].setSize(430, 860);
            frame[0].setVisible(true);
        });
        check("Ohne Verbindung und ohne Datei: nichts lädt, das Ziel ist „Neue Tabelle“, der Hinweis sagt, was fehlt",
                waitFor(() -> settled(v[0]), 8000) && !v[0].getLoadButton().isEnabled() && v[0].getTargetBox().getItemCount() == 1
                        && v[0].getHintText().equals("Erst eine Rasterdatei wählen"));
        check("Der Abschnitt GDAL zeigt beide Installationen mit Aufgabe; die neueste zuerst", v[0].getGdalGrid().getResult() != null
                && v[0].getGdalGrid().getResult().getRowCount() == 2
                && v[0].getGdalGrid().getResult().getRow(0)[0].getText().equals("3.11.3")
                && v[0].getGdalGrid().getResult().getRow(0)[5].getText().equals("Auskunft, Vorstufe")
                && v[0].getGdalGrid().getResult().getRow(1)[5].getText().equals("Laden")
                && v[0].getGdalGrid().getResult().getRow(0)[6].getText().contains("Plugin für GeoRaster ließ sich nicht laden"));

        final File tif = new File(home, "SH_Topo_Slope.tif");
        TestTiff.writeFloat(tif, 40, 30, 600000, 6010000, 25, 25832, -9999.0);
        ui(() -> {
            host.runner = runner;
            v[0].connectionChanged();
            v[0].setFile(tif);
        });
        check("Datei gewählt: Auskunft über GDAL, Name und SRID sind vorbelegt: " + v[0].getFileNote(),
                waitFor(() -> settled(v[0]) && v[0].getFileInfo() != null && v[0].getTarget() != null, 10000)
                        && v[0].getFileNote().equals("GTiff · 40 × 30 · 1 Band Float32 · EPSG:25832 · NODATA -9999  (GDAL 3.11.3)")
                        && v[0].getNameField().getText().equals("SH_Topo_Slope") && v[0].getSridField().getText().equals("25832")
                        && !v[0].getNormalizeBox().isSelected());
        check("Die vorhandene Tabelle ist als Ziel gewählt; der Katalog zeigt sie", v[0].getTarget().getTable().equals("GR_SIMPLE")
                && v[0].getTargetBox().getItemCount() == 2 && v[0].getCatalogGrid().getResult().getRowCount() == 1
                && v[0].getCatalogGrid().getResult().getRow(0)[2].getText().equals("7")
                && v[0].getPills().getInfo().equals("1 Tabelle mit GeoRaster") && v[0].getGdalDbField().getText().equals("PDBORCL"));
        check("Der Plan steht in der Vorschau, Laden ist frei; im schmalen Fenster steht das Formular über dem Plan",
                v[0].getLoadButton().isEnabled() && !v[0].isWide()
                && v[0].getPreviewText().startsWith("-- 1. Laden über die Sitzung nach GR_SIMPLE.RASTER")
                && v[0].getPreviewText().contains("SDO_NUMBER_ARRAY(25, 0, 600000)") && !v[0].getCreateButton().isVisible());
        shot(frame[0].getContentPane(), "raster_import");

        ui(() -> v[0].getLoadButton().doClick());
        check("Laden: Verlauf, Statuszeile, Hinweis; der Katalog zählt ein Raster mehr", waitFor(() -> settled(v[0])
                && !host.hints.isEmpty(), 10000) && host.hints.get(0).equals("Raster geladen: RID = 42")
                && host.status.startsWith("Raster: Geladen nach GR_SIMPLE.RASTER, RID = 42") && host.changes == 1
                && v[0].getLogText().contains("SH_Topo_Slope.tif → GR_SIMPLE.RASTER  (Über die Sitzung)")
                && v[0].getLogText().contains("Schritt 1 von 1: Laden über die Sitzung")
                && v[0].getCatalogGrid().getResult().getRow(0)[2].getText().equals("8") && db.lastBlobBytes == tif.length());

        ui(() -> {
            v[0].setRoute(RasterRequest.Route.GDAL);
            v[0].getPyramidBox().setSelectedIndex(2);
        });
        check("Weg gewechselt: Die Vorschau zeigt den GDAL-Aufruf mit maskiertem Passwort", waitFor(() -> settled(v[0]), 5000)
                && v[0].getPreviewText().contains("--    gdal_translate -of GeoRaster")
                && v[0].getPreviewText().contains("geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER")
                && v[0].getPreviewText().contains("-co GENPYRAMID=BILINEAR") && v[0].getLoadButton().isEnabled());
        shot(frame[0].getContentPane(), "raster_gdal");
        host.hints.clear();
        ui(() -> v[0].getLoadButton().doClick());
        check("Laden über GDAL: Fortschritt, Aufruf maskiert im Verlauf, Ergebnis festgeschrieben", waitFor(() -> settled(v[0])
                && !host.hints.isEmpty(), 20000) && host.hints.get(0).equals("Raster geladen: RID = 8")
                && v[0].getLogText().contains("geor:DEMO/***@PDBORCL,GR_SIMPLE,RASTER") && !v[0].getLogText().contains("geheim!")
                && v[0].getLogText().contains("GDAL hat festgeschrieben"));
        host.password = "falsch";
        ui(() -> v[0].getLoadButton().doClick());
        check("Scheitert der Lauf, springt die Ansicht in den Verlauf und nennt den Grund", waitFor(() -> settled(v[0])
                && v[0].getPills().getSelected() == RasterView.PILL_LOG, 20000) && v[0].isHintWarning()
                && v[0].getHintText().startsWith("GDAL meldet: ERROR 1: ORA-01017") && !v[0].getLogText().contains("falsch"));
        shot(frame[0].getContentPane(), "raster_verlauf");
        host.password = "geheim!";

        ui(() -> {
            v[0].getPills().select(RasterView.PILL_IMPORT);
            v[0].setRoute(RasterRequest.Route.SESSION);
            v[0].selectTarget(null);
            v[0].getNewTableField().setText("hoehen");
        });
        check("Neue Tabelle: Laden bleibt gesperrt, bis sie da ist; der Knopf „Tabelle anlegen“ erscheint", waitFor(
                () -> settled(v[0]) && v[0].getTarget() != null && v[0].getTarget().getTable().equals("HOEHEN"), 5000)
                && !v[0].getLoadButton().isEnabled() && v[0].getCreateButton().isVisible()
                && v[0].getHintText().startsWith("HOEHEN gibt es noch nicht") && v[0].getPreviewText().startsWith("-- Vorher anlegen"));
        ui(() -> v[0].getCreateButton().doClick());
        check("„Tabelle anlegen“ legt das Skript ins Worksheet und führt es nicht aus", host.sheets.size() == 1
                && host.sheets.get(0).startsWith("Rastertabelle anlegen\n") && host.sheets.get(0).contains("CREATE TABLE HOEHEN (")
                && !db.executed.toString().contains("CREATE TABLE HOEHEN"));
        // der Benutzer führt das Skript aus
        final boolean[] ran = new boolean[1];
        runner.run(new Object(), SqlScriptSplitter.split(host.sheets.get(0).substring(host.sheets.get(0).indexOf('\n') + 1)), true,
                new com.dan.oradev.sql.RunListener() {
                    @Override
                    public void statementStarted(SqlStatement statement, int index, int total) { }

                    @Override
                    public void message(Tone tone, String text) { }

                    @Override
                    public void resultSet(com.dan.oradev.sql.ResultCursor cursor) { }

                    @Override
                    public void statementFailed(SqlStatement st, com.dan.oradev.sql.OraError error) { }

                    @Override
                    public void statementDone(SqlStatement st, boolean ok, long millis, int rows) { }

                    @Override
                    public void finished(int statements, int errors, long millis, boolean cancelled) {
                        ran[0] = true;
                    }
                });
        waitFor(() -> ran[0], 8000);
        ui(() -> v[0].reloadTargets());
        check("Nach dem Skript und ↻ ist die Tabelle ein vorhandenes Ziel mit eigenem Schlüssel; Laden ist frei", waitFor(
                () -> settled(v[0]) && v[0].getTarget() != null && v[0].getTarget().exists(), 8000)
                && v[0].getTarget().getTable().equals("HOEHEN") && v[0].getTarget().isKeyByTrigger()
                && v[0].getLoadButton().isEnabled() && !v[0].getCreateButton().isVisible()
                && v[0].getPreviewText().contains("INSERT INTO HOEHEN (NAME, QUELLE, RASTER)")
                && v[0].getPreviewText().contains("RETURNING ID INTO n;"));

        ui(() -> v[0].getWarpField().setText("4326"));
        check("„Umrechnen nach“ zieht die SRID mit und stellt die Vorstufe vor den Block", waitFor(() -> settled(v[0]), 5000)
                && v[0].getSridField().getText().equals("4326") && v[0].getPreviewText().contains("--    gdalwarp -t_srs EPSG:4326")
                && v[0].getPlan().hasPrepare());
        ui(() -> v[0].getWarpField().setText(""));

        final File asc = writeAsc(home);
        ui(() -> v[0].setFile(asc));
        check("Eine Datei, die nur GDAL liest: Die Vorstufe steht von selbst im Plan", waitFor(() -> settled(v[0])
                && v[0].getFileInfo() != null && "AAIGrid".equals(v[0].getFileInfo().getDriver()), 10000)
                && v[0].getPlan().hasPrepare() && v[0].getPlan().getSteps().size() == 2 && v[0].getLoadButton().isEnabled()
                && v[0].getNameField().getText().equals("gelaende"));
        ui(() -> v[0].setFile(new File(home, "gibtsnicht.tif")));
        check("Eine Datei, die es nicht gibt, sperrt das Laden", waitFor(() -> settled(v[0]), 5000)
                && v[0].getFileNote().equals("Datei nicht gefunden") && !v[0].getLoadButton().isEnabled());

        host.sheets.clear();
        ui(() -> {
            v[0].getPills().select(RasterView.PILL_CATALOG);
            v[0].getCatalogGrid().selectRow(0);
        });
        ui(() -> {
            for (java.awt.Component c : ((java.awt.Container) ((java.awt.Container) v[0].getCatalogGrid().getParent()).getComponent(0)).getComponents()) {
                if (c instanceof javax.swing.JButton && "Einzelheiten".equals(((javax.swing.JButton) c).getText())) {
                    ((javax.swing.JButton) c).doClick();
                }
            }
        });
        check("Katalog: „Einzelheiten“ legt die Abfrage ins Worksheet und führt sie aus", waitFor(() -> host.sheets.size() == 1, 5000)
                && host.sheets.get(0).startsWith("Raster in GR_SIMPLE [läuft]\nSELECT t.RID,")
                && v[0].getCatalogGrid().getResult().getRowCount() == 2);
        shot(frame[0].getContentPane(), "raster_katalog");
        ui(() -> {
            v[0].getPills().select(RasterView.PILL_GDAL);
        });
        Thread.sleep(150);
        shot(frame[0].getContentPane(), "raster_gdalliste");
        ui(() -> frame[0].dispose());
        runner.shutdown();
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw8-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw8.properties");
        final MainWindow[] w = new MainWindow[1];
        final GdalSetup setup = fakeSetup(home, true, true, null);
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getRasterView().setSetup(setup);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1400, 900));
            w[0].show();
            boolean all = true;
            for (String id : new String[] {"view.raster", "raster.import", "raster.catalog", "raster.gdal"}) {
                all &= w[0].getBefehle().finde(id) != null;
            }
            check("Befehle für die Raster-Werkzeuge sind da, ohne Tastenkonflikt", all && w[0].getBefehle().tastenFehler().isEmpty()
                    && "ctrl shift R".equals(w[0].getBefehle().finde("view.raster").taste));
        });
        cm.open(demo, "x".toCharArray());
        ui(() -> w[0].getBefehle().finde("sheet.new").ausfuehren());
        ui(() -> w[0].getBefehle().finde("view.raster").ausfuehren());
        final RasterView rv = w[0].getRasterView();
        check("Strg+Umschalt+R öffnet den Werkzeugkasten in der Mitte und liest die Ziele der Verbindung", waitFor(
                () -> w[0].getDock().isOpen(MainWindow.VIEW_RASTER) && settled(rv) && rv.getTargetBox().getItemCount() == 2, 8000)
                && w[0].getDock().getZoneOf(MainWindow.VIEW_RASTER) == DockZone.CENTER && rv.getGdalDbField().getText().equals("localhost:1521/pdborcl")
                && rv.isWide());
        final File data = new File(home, "Daten");
        data.mkdirs();
        final File tif = new File(data, "SH_Topo_Slope.tif");
        TestTiff.writeFloat(tif, 400, 300, 600000, 6010000, 25, 25832, -9999.0);
        ui(() -> rv.setFile(tif));
        check("Datei gewählt, Plan steht", waitFor(() -> settled(rv) && rv.getFileInfo() != null && rv.getLoadButton().isEnabled(), 10000));
        shot(w[0].getFrame().getRootPane(), "raster_hauptfenster");
        ui(() -> rv.getLoadButton().doClick());
        check("Nach dem Laden zeigt das Worksheet die offene Transaktion; die Statuszeile nennt den Schlüssel", waitFor(
                () -> settled(rv) && w[0].getStatusBar().getMessage().contains("RID = 42"), 10000)
                && waitFor(() -> "offene Transaktion".equals(w[0].getSheets().getWorksheets().get(0).getStateText()), 3000));
        ui(() -> w[0].getBefehle().finde("raster.catalog").ausfuehren());
        check("„GeoRaster-Katalog“ zeigt den Abschnitt Katalog", waitFor(() -> rv.getPills().getSelected() == RasterView.PILL_CATALOG
                && rv.getCatalogGrid().isShowing(), 3000));
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
        Settings saved = new Settings(sf);
        check("Der offene Werkzeugkasten wird beim Beenden gemerkt", saved.getInt("view." + MainWindow.VIEW_RASTER + ".open", 0) == 1);
    }
}
