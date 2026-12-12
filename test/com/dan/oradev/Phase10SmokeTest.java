package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.vector.GeoJsonReader;
import com.dan.oradev.vector.GeoShape;
import com.dan.oradev.vector.SdoBinder;
import com.dan.oradev.vector.VectorField;
import com.dan.oradev.vector.VectorFile;
import com.dan.oradev.vector.VectorGdal;
import com.dan.oradev.vector.VectorImport;
import com.dan.oradev.vector.VectorLayer;
import com.dan.oradev.vector.VectorPlan;
import com.dan.oradev.vector.VectorRequest;
import com.dan.oradev.vector.VectorSql;
import com.dan.oradev.vector.VectorTarget;
import com.dan.oradev.vector.VectorView;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.sql.Struct;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 10: Vektordateien lesen, Geometrien für Oracle bauen,
 * Zieltabelle, Plan, Import auf beiden Wegen, Datei ansehen, Ansicht im
 * Hauptfenster. Datenbank und GDAL sind Stellvertreter; gegen die echten
 * prüft {@link Phase10Check}.
 */
public final class Phase10SmokeTest {

    private static int passed;
    private static int failed;

    private Phase10SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test10").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testShapes();
        testReader();
        testFields();
        testFileInfo(home);
        testTargetAndSql();
        testGdalCommands(home);
        testPlan(home);
        testImport(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static Object json(String text) {
        return com.dan.oradev.gdal.Json.parse(text);
    }

    // ------------------------------------------------------------------ Geometrie

    private static void testShapes() {
        System.out.println("Geometrie für Oracle");
        GeoShape p = GeoShape.of(json("{\"type\":\"Point\",\"coordinates\":[10.5,54.25]}"), false);
        check("Punkt: Typ 2001, steht in SDO_POINT, ohne Elementbeschreibung", p.getGtype() == 2001 && p.isPoint() && p.getElemInfo() == null
                && Arrays.equals(p.getOrdinates(), new double[] {10.5, 54.25}));
        GeoShape pz = GeoShape.of(json("{\"type\":\"Point\",\"coordinates\":[10.5,54.25,7]}"), false);
        GeoShape flat = GeoShape.of(json("{\"type\":\"Point\",\"coordinates\":[10.5,54.25,7]}"), true);
        check("Mit Höhe wird der Typ 3001; „Höhen weglassen“ macht 2001 daraus", pz.getGtype() == 3001 && pz.getOrdinates().length == 3
                && flat.getGtype() == 2001 && flat.getOrdinates().length == 2);
        GeoShape mp = GeoShape.of(json("{\"type\":\"MultiPoint\",\"coordinates\":[[1,2],[3,4],[5,6]]}"), false);
        check("Mehrfachpunkt: 2005, ein Element mit drei Punkten", mp.getGtype() == 2005 && Arrays.equals(mp.getElemInfo(), new int[] {1, 1, 3})
                && mp.getPointCount() == 3);
        GeoShape ml = GeoShape.of(json("{\"type\":\"MultiLineString\",\"coordinates\":[[[0,0],[1,1]],[[2,2],[3,3],[4,4]]]}"), false);
        check("Mehrfachlinie: 2006, je Linie ein Element, das zweite beginnt bei Koordinate 5", ml.getGtype() == 2006
                && Arrays.equals(ml.getElemInfo(), new int[] {1, 2, 1, 5, 2, 1}) && ml.getOrdinates().length == 10);
        // außen im Uhrzeigersinn (falsch), Loch gegen den Uhrzeigersinn (falsch), Loch nicht geschlossen
        GeoShape poly = GeoShape.of(json("{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[0,10],[10,10],[10,0],[0,0]],"
                + "[[2,2],[4,2],[4,4],[2,4]]]}"), false);
        double[] o = poly.getOrdinates();
        check("Fläche: 2003, außen 1003, Loch 2003", poly.getGtype() == 2003 && Arrays.equals(poly.getElemInfo(), new int[] {1, 1003, 1, 11, 2003, 1}));
        check("Der äußere Ring ist gedreht: jetzt gegen den Uhrzeigersinn", o[0] == 0 && o[1] == 0 && o[2] == 10 && o[3] == 0 && o[4] == 10
                && o[5] == 10);
        check("Das Loch ist geschlossen und im Uhrzeigersinn; drei Reparaturen gezählt", o.length == 20 && o[10] == 2 && o[11] == 2
                && o[12] == 2 && o[13] == 4 && o[18] == 2 && o[19] == 2 && poly.getRepaired() == 3);
        GeoShape good = GeoShape.of(json("{\"type\":\"Polygon\",\"coordinates\":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}"), false);
        check("Ein richtiger Ring bleibt, wie er ist", good.getRepaired() == 0 && good.getOrdinates()[2] == 10 && good.getOrdinates()[3] == 0);
        GeoShape mpoly = GeoShape.of(json("{\"type\":\"MultiPolygon\",\"coordinates\":[[[[0,0],[1,0],[1,1],[0,0]]],[[[5,5],[6,5],[6,6],[5,5]]]]}"), false);
        check("Mehrfachfläche: 2007, zwei äußere Ringe", mpoly.getGtype() == 2007 && Arrays.equals(mpoly.getElemInfo(), new int[] {1, 1003, 1, 9, 1003, 1}));
        GeoShape mix = GeoShape.of(json("{\"type\":\"GeometryCollection\",\"geometries\":[{\"type\":\"Point\",\"coordinates\":[1,1]},"
                + "{\"type\":\"LineString\",\"coordinates\":[[0,0],[2,2]]}]}"), false);
        GeoShape same = GeoShape.of(json("{\"type\":\"GeometryCollection\",\"geometries\":[{\"type\":\"LineString\",\"coordinates\":[[0,0],[1,1]]},"
                + "{\"type\":\"LineString\",\"coordinates\":[[2,2],[3,3]]}]}"), false);
        check("Sammlung: gemischt 2004 mit Punkt- und Linienelement; lauter Linien werden eine Mehrfachlinie", mix.getGtype() == 2004
                && Arrays.equals(mix.getElemInfo(), new int[] {1, 1, 1, 3, 2, 1}) && same.getGtype() == 2006);
        GeoShape zmix = GeoShape.of(json("{\"type\":\"LineString\",\"coordinates\":[[0,0,5],[1,1]]}"), false);
        check("Fehlt einem Punkt die Höhe, bekommt er 0", zmix.getGtype() == 3002 && Arrays.equals(zmix.getOrdinates(), new double[] {0, 0, 5, 1, 1, 0}));
        check("Leere Geometrie und null ergeben keine Geometrie", GeoShape.of(json("{\"type\":\"Polygon\",\"coordinates\":[]}"), false) == null
                && GeoShape.of(null, false) == null && GeoShape.of(json("{\"type\":\"Point\",\"coordinates\":[]}"), false) == null);
        boolean thrown = false;
        try {
            GeoShape.of(json("{\"type\":\"Kreis\",\"coordinates\":[1,2]}"), false);
        } catch (IllegalArgumentException ex) {
            thrown = ex.getMessage().contains("Kreis");
        }
        check("Ein unbekannter Typ wird gemeldet", thrown);
        Geometry g = poly.toGeometry(25832);
        check("Für Karte und Grid: zwei Ringe, der zweite ein Loch, SRID und Ausdehnung", g.getParts().size() == 2 && g.getParts().get(1).isHole()
                && g.getSrid() == 25832 && g.getKind() == Geometry.Kind.POLYGON && poly.getMinX() == 0 && poly.getMaxY() == 10);
    }

    // ------------------------------------------------------------------ GeoJSON lesen

    private static List<String> names(String text) throws IOException {
        final List<String> out = new ArrayList<String>();
        GeoJsonReader.Header h = readAll(text, out);
        out.add("#" + h.getFeatures() + "/" + h.getEpsg() + "/" + h.getName());
        return out;
    }

    private static GeoJsonReader.Header readAll(String text, final List<String> out) throws IOException {
        File f = File.createTempFile("oradev-lese-", ".geojson");
        Files.write(f.toPath(), text.getBytes("UTF-8"));
        try {
            return GeoJsonReader.read(f, (props, geometry) -> {
                out.add(String.valueOf(props.get("n")) + (geometry == null ? "-" : "+"));
                return true;
            });
        } finally {
            f.delete();
        }
    }

    private static void testReader() throws Exception {
        System.out.println("GeoJSON lesen");
        List<String> gdal = new ArrayList<String>();
        File f = File.createTempFile("oradev-lese-", ".geojson");
        Files.write(f.toPath(), FakeGdal.geoJson("orte", false).getBytes("UTF-8"));
        final List<Map<String, Object>> props = new ArrayList<Map<String, Object>>();
        GeoJsonReader.Header h = GeoJsonReader.read(f, (p, g) -> {
            props.add(p);
            gdal.add(g == null ? "-" : "+");
            return true;
        });
        check("Eine FeatureCollection, wie GDAL sie schreibt: vier Objekte, Name und EPSG aus dem Kopf", h.getFeatures() == 4
                && h.getEpsg() == 25832 && h.isCrsStated() && "orte".equals(h.getName()) && gdal.toString().equals("[+, +, -, +]"));
        check("Attribute bleiben, wie sie sind: Umlaute, Anführungszeichen im Text, Klammern im Text, null", "Lübeck".equals(props.get(0).get("name"))
                && "Niendorf \"Hafen\"".equals(props.get(1).get("name")) && "{ [ ] }".equals(props.get(2).get("Straße-Nr"))
                && props.get(1).get("Straße-Nr") == null && Boolean.TRUE.equals(props.get(0).get("aktiv"))
                && ((Number) props.get(0).get("einwohner")).intValue() == 217000);
        f.delete();
        check("Dicht in einer Zeile, das Koordinatensystem hinter den Objekten", names("{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"n\":\"a\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[1,2]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"n\":\"b\",\"features\":[1,2]},\"geometry\":null}],"
                + "\"crs\":{\"type\":\"name\",\"properties\":{\"name\":\"EPSG:31467\"}},\"name\":\"x\"}").toString().equals("[a+, b-, #2/31467/x]"));
        check("Ohne Angabe gilt WGS 84; eine leere Sammlung hat null Objekte", names("{\"type\":\"FeatureCollection\",\"features\":[]}")
                .toString().equals("[#0/4326/]"));
        check("Eine Folge von Objekten, eines je Zeile, auch mit Trennzeichen davor", names("\u001e{\"type\":\"Feature\",\"properties\":{\"n\":1},"
                + "\"geometry\":null}\n\u001e{\"type\":\"Feature\",\"properties\":{\"n\":2},\"geometry\":{\"type\":\"Point\",\"coordinates\":[1,2]}}\n")
                .toString().equals("[1.0-, 2.0+, #2/4326/]"));
        check("Ein einzelnes Objekt und eine bloße Geometrie", names("{\"type\":\"Feature\",\"properties\":{\"n\":\"solo\"},\"geometry\":null}")
                .toString().equals("[solo-, #1/4326/]") && names("{\"type\":\"Point\",\"coordinates\":[1,2]}").toString().equals("[null+, #1/4326/]"));
        final int[] seen = new int[1];
        File many = File.createTempFile("oradev-lese-", ".geojson");
        StringBuilder sb = new StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[");
        for (int i = 0; i < 5000; i++) {
            sb.append(i == 0 ? "" : ",").append("{\"type\":\"Feature\",\"properties\":{\"n\":").append(i)
                    .append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[").append(i).append(",1]}}");
        }
        Files.write(many.toPath(), sb.append("]}").toString().getBytes("UTF-8"));
        GeoJsonReader.Header stop = GeoJsonReader.read(many, (p, g) -> ++seen[0] < 100);
        check("Der Empfänger kann aufhören: Nach 100 von 5000 ist Schluss", seen[0] == 100 && stop.isStopped() && stop.getFeatures() == 100);
        many.delete();
        String broken = "";
        try {
            names("{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\"");
        } catch (IOException ex) {
            broken = ex.getMessage();
        }
        String noJson = "";
        try {
            names("ncols 4\nnrows 3");
        } catch (IOException ex) {
            noJson = ex.getMessage();
        }
        check("Abgeschnittene Datei und Nicht-JSON werden gemeldet", broken.contains("endet mitten") && noJson.contains("Kein GeoJSON"));
    }

    // ------------------------------------------------------------------ Felder

    private static void testFields() {
        System.out.println("Felder und Spalten");
        check("Typen von GDAL werden Oracle-Typen", VectorField.ofOgr("a", "Integer", null, 0).oracleType().equals("NUMBER(10)")
                && VectorField.ofOgr("a", "Integer64", null, 0).oracleType().equals("NUMBER(19)")
                && VectorField.ofOgr("a", "Real", null, 12).oracleType().equals("NUMBER")
                && VectorField.ofOgr("a", "Integer", "Boolean", 0).oracleType().equals("NUMBER(1)")
                && VectorField.ofOgr("a", "Date", null, 0).oracleType().equals("DATE")
                && VectorField.ofOgr("a", "DateTime", null, 0).oracleType().equals("TIMESTAMP")
                && VectorField.ofOgr("a", "StringList", null, 0).oracleType().equals("VARCHAR2(4000 CHAR)"));
        check("Text bekommt etwas Luft über seiner Breite; ohne Breite 4000, darüber CLOB", VectorField.ofOgr("a", "String", null, 40)
                .oracleType().equals("VARCHAR2(50 CHAR)") && VectorField.ofOgr("a", "String", null, 0).oracleType().equals("VARCHAR2(4000 CHAR)")
                && new VectorField("a", VectorField.Kind.TEXT, 9000).oracleType().equals("CLOB"));
        check("Spaltennamen: groß, Umlaute ausgeschrieben, Sonderzeichen zu Unterstrichen", VectorTarget.launder("Straße-Nr").equals("STRASSE_NR")
                && VectorTarget.launder("größe (m²)").equals("GROESSE_M") && VectorTarget.launder("café").equals("CAFE"));
        check("Reservierte Wörter und Ziffern am Anfang werden entschärft", VectorTarget.launder("date").equals("DATE_")
                && VectorTarget.launder("2024").equals("F_2024") && VectorTarget.launder("  ").equals("FELD")
                && VectorTarget.launder("level").equals("LEVEL_"));
        VectorLayer l = new VectorLayer("x", "Point", 1, null, 4326, "", false, Arrays.asList(new VectorField("Name", VectorField.Kind.TEXT, 10),
                new VectorField("NAME", VectorField.Kind.TEXT, 10), new VectorField("id", VectorField.Kind.INT, 0),
                new VectorField("geom", VectorField.Kind.TEXT, 5)));
        check("Doppelte Namen und die Namen ID und GEOM weichen aus", l.getFields().get(0).getColumn().equals("NAME")
                && l.getFields().get(1).getColumn().equals("NAME_2") && l.getFields().get(2).getColumn().equals("ID_2")
                && l.getFields().get(3).getColumn().equals("GEOM_2"));
        VectorField date = VectorField.ofOgr("seit", "Date", null, 0);
        VectorField when = VectorField.ofOgr("zeit", "DateTime", null, 0);
        check("Datum mit Strich oder Schrägstrich; Uhrzeit mit Bruchteilen, die Zeitzone wird überlesen",
                Timestamp.valueOf("1143-01-01 00:00:00").equals(date.convert("1143-01-01"))
                && Timestamp.valueOf("1385-06-24 00:00:00").equals(date.convert("1385/06/24"))
                && Timestamp.valueOf("2020-01-02 03:04:05.5").equals(when.convert("2020-01-02T03:04:05.5Z"))
                && Timestamp.valueOf("2026-12-12 08:30:00").equals(when.convert("2026/12/12 08:30:00+01")));
        boolean bad = false;
        try {
            date.convert("gestern");
        } catch (IllegalArgumentException ex) {
            bad = ex.getMessage().contains("kein Datum");
        }
        check("Was kein Datum ist, wird gemeldet; leer wird null", bad && date.convert(" ") == null && date.convert(null) == null);
        VectorField n = VectorField.ofOgr("n", "Integer", null, 0);
        VectorField r = VectorField.ofOgr("r", "Real", null, 0);
        VectorField b = VectorField.ofOgr("b", "Integer", "Boolean", 0);
        VectorField t = VectorField.ofOgr("t", "String", null, 0);
        check("Zahlen, Wahrheitswerte und Text gehen typgerecht über", Long.valueOf(217000).equals(n.convert(Double.valueOf(217000)))
                && new BigDecimal("214.19").equals(r.convert(Double.valueOf(214.19))) && Long.valueOf(1).equals(b.convert(Boolean.TRUE))
                && Long.valueOf(0).equals(b.convert(Boolean.FALSE)) && "12".equals(t.convert(Double.valueOf(12)))
                && "[1,\"a\",{\"k\":true}]".equals(t.convert(json("[1,\"a\",{\"k\":true}]"))));
    }

    // ------------------------------------------------------------------ Datei-Auskunft

    private static GdalSetup fakeSetup(File home, File log, boolean oci) {
        final List<GdalInstall> list = new ArrayList<GdalInstall>();
        list.add(FakeGdal.install(new File(home, "progs/QGIS 3.44.3/bin"), "3.11.3", true, oci, "geheim", log));
        GdalSetup s = new GdalSetup(new Settings(new File(home, "gdal10.properties")), () -> list);
        s.scan();
        return s;
    }

    private static GdalSetup oldSetup(File home) {
        final List<GdalInstall> list = new ArrayList<GdalInstall>();
        list.add(FakeGdal.install(new File(home, "progs/GDAL/bin"), "3.4.1", true, true, "geheim", null));
        GdalSetup s = new GdalSetup(new Settings(new File(home, "gdal10alt.properties")), () -> list);
        s.scan();
        return s;
    }

    private static File touch(File home, String name) throws IOException {
        File f = new File(home, name);
        Files.write(f.toPath(), new byte[] {1, 2, 3});
        return f;
    }

    private static void testFileInfo(File home) throws Exception {
        System.out.println("Datei-Auskunft");
        GdalSetup setup = fakeSetup(home, null, true);
        File gpkg = touch(home, "kueste.gpkg");
        VectorFile info = VectorGdal.inspect(gpkg, setup);
        VectorLayer orte = info.layer("orte");
        check("ogrinfo als JSON: Format, zwei Ebenen, Quelle der Auskunft", info.getDriver().equals("GPKG") && info.getLayers().size() == 2
                && info.getSource().equals("GDAL 3.11.3") && info.layer("wege") != null && info.layer("gibtsnicht") == null);
        check("Ebene: Typ, Anzahl, Ausdehnung, EPSG und Name des Systems", orte.getGeometryType().equals("Point") && orte.getFeatureCount() == 4
                && orte.getEpsg() == 25832 && orte.getExtent()[0] == 610000.5 && orte.getSrsName().equals("System 25832") && !orte.hasZ());
        check("Felder mit Typ und Spaltenname: " + orte.getFields(), orte.getFields().size() == 7
                && orte.getFields().get(0).toString().equals("name → NAME VARCHAR2(50 CHAR)")
                && orte.getFields().get(4).toString().equals("aktiv → AKTIV NUMBER(1)")
                && orte.getFields().get(5).toString().equals("Straße-Nr → STRASSE_NR VARCHAR2(4000 CHAR)")
                && orte.getFields().get(6).toString().equals("date → DATE_ TIMESTAMP"));
        VectorFile shp = VectorGdal.inspect(touch(home, "flaechen.shp"), setup);
        check("Shapefile: eine Ebene, benannt nach der Datei, mit Höhe", shp.getLayers().size() == 1 && shp.layer("").getName().equals("flaechen")
                && shp.layer("").hasZ() && shp.layer("").getEpsg() == 4326
                && shp.summary().equals("ESRI Shapefile · flaechen · 3D Polygon · 3 Objekte · 2 Felder · EPSG:4326 · mit Höhe · GDAL 3.11.3"));
        String why = "";
        try {
            VectorGdal.inspect(touch(home, "kaputt.shp"), setup);
        } catch (IOException ex) {
            why = ex.getMessage();
        }
        check("Was GDAL nicht lesen kann, wird mit seinem Grund gemeldet", why.contains("GDAL kann die Datei nicht lesen")
                && why.contains("not recognized"));
        String old = "";
        try {
            VectorGdal.inspect(gpkg, oldSetup(home));
        } catch (IOException ex) {
            old = ex.getMessage();
        }
        String none = "";
        try {
            VectorGdal.inspect(gpkg, null);
        } catch (IOException ex) {
            none = ex.getMessage();
        }
        check("Ein GDAL vor 3.7 kann keine Auskunft als JSON geben; ohne GDAL geht nur GeoJSON", old.contains("braucht GDAL ab 3.7")
                && old.contains("3.4.1") && none.contains("Ohne GDAL liest das Programm nur GeoJSON"));

        File own = new File(home, "eigene.geojson");
        Files.write(own.toPath(), ("{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"name\":\"Alpha\",\"n\":1,\"wert\":1.5,\"seit\":\"2020-01-01\",\"ok\":true,\"mix\":1,\"liste\":[1,2]},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[10.1,54.1]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"name\":\"Ein längerer Name als zwanzig Zeichen\",\"n\":3000000000,\"wert\":2,\"seit\":\"2021-06-30\","
                + "\"ok\":false,\"mix\":\"zwei\",\"neu\":\"2024-05-06T07:08:09\"},"
                + "\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[10.2,54.2,3],[10.3,54.3,4]]}}]}").getBytes("UTF-8"));
        VectorFile scan = VectorGdal.inspect(own, null);
        VectorLayer sl = scan.layer("");
        check("GeoJSON liest das Programm selbst: Anzahl, Ausdehnung, gemischte Typen, Höhe, WGS 84 ohne Angabe", sl.getFeatureCount() == 2
                && sl.getExtent()[0] == 10.1 && sl.getExtent()[3] == 54.3 && sl.getGeometryType().equals("gemischt: Punkt Linie") && sl.hasZ()
                && sl.getEpsg() == 4326 && scan.getSource().equals("selbst gelesen") && sl.getName().equals("eigene"));
        List<String> types = new ArrayList<String>();
        for (VectorField f : sl.getFields()) {
            types.add(f.getColumn() + " " + f.oracleType());
        }
        check("Die Typen der Felder sind aus den Werten abgeleitet: " + types, types.equals(Arrays.asList("NAME VARCHAR2(50 CHAR)",
                "N NUMBER(19)", "WERT NUMBER", "SEIT DATE", "OK NUMBER(1)", "MIX VARCHAR2(20 CHAR)", "LISTE VARCHAR2(4000 CHAR)",
                "NEU TIMESTAMP")));
    }

    // ------------------------------------------------------------------ Ziel und SQL

    private static void testTargetAndSql() {
        System.out.println("Zieltabelle und Anweisungen");
        VectorTarget fresh = VectorTarget.fresh("orte");
        check("Neue Tabelle: Name groß, ID und GEOM, Schlüssel aus dem Trigger", fresh.getTable().equals("ORTE") && !fresh.exists()
                && fresh.getIdColumn().equals("ID") && fresh.getGeometryColumn().equals("GEOM") && fresh.problem() == null);
        check("Kein Name, kein einfacher Name, zu langer Name", VectorTarget.fresh(" ").problem().contains("fehlt")
                && VectorTarget.fresh("a b").problem().contains("kein einfacher") && VectorTarget.fresh("ABCDEFGHIJKLMNOPQRSTUVWXYZ1").problem().contains("zu lang"));
        List<VectorField> fields = Arrays.asList(VectorField.ofOgr("name", "String", null, 50), VectorField.ofOgr("einwohner", "Integer", null, 0));
        String ddl = VectorSql.createScript(fresh, fields);
        check("Das Skript legt Tabelle, Sequence und Trigger an, ohne IDENTITY", ddl.contains("CREATE TABLE ORTE (")
                && ddl.contains("ID                     NUMBER NOT NULL,") && ddl.contains("NAME                   VARCHAR2(50 CHAR),")
                && ddl.contains("GEOM                   SDO_GEOMETRY,") && ddl.contains("CONSTRAINT ORTE_PK PRIMARY KEY (ID)")
                && ddl.contains("CREATE SEQUENCE ORTE_SEQ START WITH 1 INCREMENT BY 1 NOCACHE;")
                && ddl.contains("CREATE OR REPLACE TRIGGER ORTE_BI") && ddl.contains(":NEW.ID := ORTE_SEQ.NEXTVAL;")
                && !ddl.toUpperCase().contains("IDENTITY"));
        check("Einfügen: je Feld ein Bindewert, zuletzt die Geometrie; auf Wunsch rechnet Oracle um", VectorSql.insert(fresh, fields, 0)
                .equals("INSERT INTO ORTE (NAME, EINWOHNER, GEOM)\nVALUES (?, ?, ?)") && VectorSql.insert(fresh, fields, 8307)
                .endsWith("VALUES (?, ?, SDO_CS.TRANSFORM(?, 8307))"));
        String meta = VectorSql.metadataBlock(fresh, false);
        String meta3 = VectorSql.metadataBlock(fresh, true);
        check("Metadaten: Grenzen der Erde bei Grad, sonst Ausdehnung mit Rand; mit Höhe eine dritte Dimension; kein COMMIT",
                meta.contains("SDO_DIM_ELEMENT('X', -180, 180, v_tol)") && meta.contains("SDO_AGGR_MBR(t.GEOM)")
                && meta.contains("VALUES ('ORTE', 'GEOM', v_dim, v_srid)") && !meta.contains("'Z'") && meta3.contains("SDO_DIM_ELEMENT('Z', -100000, 100000, v_tol)")
                && !meta.toUpperCase().contains("COMMIT") && !meta.trim().endsWith("/"));
        check("Das Index-Skript sagt, dass es festschreibt", VectorSql.indexScript(fresh).contains("CREATE INDEX ORTE_SX ON ORTE (GEOM)")
                && VectorSql.indexScript(fresh).contains("INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2") && VectorSql.indexScript(fresh).contains("schreibt die offene Transaktion fest"));
        VectorTarget old = VectorTarget.existing("orte_alt", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "NAME", "VARCHAR2", "2"}, new String[] {"C", "SHAPE", "SDO_GEOMETRY", "3"},
                new String[] {"P", "ID", null, "1"}, new String[] {"T", "ORTE_ALT_BI", null, "0"}, new String[] {"M", "SHAPE", null, "0"}));
        check("Vorhandene Tabelle: Geometriespalte, Schlüssel, Trigger, Metadaten und Index sind erkannt", old.exists()
                && old.getGeometryColumn().equals("SHAPE") && old.getIdColumn().equals("ID") && old.isKeyByTrigger() && old.hasMetadata()
                && !old.hasIndex() && old.problem() == null && old.toString().equals("ORTE_ALT.SHAPE"));
        check("In eine vorhandene Tabelle gehen nur Felder mit gleichnamiger Spalte", old.accepted(fields).size() == 1
                && old.accepted(fields).get(0).getColumn().equals("NAME") && fresh.accepted(fields).size() == 2);
        VectorTarget noTrigger = VectorTarget.existing("x", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "GEOM", "SDO_GEOMETRY", "2"}, new String[] {"P", "ID", null, "1"}));
        VectorTarget noGeom = VectorTarget.existing("x", Collections.singletonList(new String[] {"C", "ID", "NUMBER", "1"}));
        check("Schlüssel ohne Trigger und Tabelle ohne Geometriespalte werden abgelehnt; unbekannte Tabelle gilt als neu",
                noTrigger.problem().contains("keinen Trigger") && noGeom.problem().contains("keine Spalte vom Typ SDO_GEOMETRY")
                && !VectorTarget.existing("neu", new ArrayList<String[]>()).exists());
        check("Derselbe Schlüssel ohne Trigger stört GDAL nicht, wenn er ganzzahlig erklärt ist: GDAL vergibt die Schlüssel selbst",
                noTrigger.problem(VectorRequest.Route.GDAL).contains("ganzzahlig erklärt")
                && VectorTarget.existing("x", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1", "0"},
                        new String[] {"C", "GEOM", "SDO_GEOMETRY", "2", null}, new String[] {"P", "ID", null, "1", null}))
                        .problem(VectorRequest.Route.GDAL) == null);
        VectorTarget plain = VectorTarget.existing("orte", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1", null},
                new String[] {"C", "GEOM", "SDO_GEOMETRY", "2", null}, new String[] {"P", "ID", null, "1", null},
                new String[] {"T", "ORTE_BI", null, "0", null}));
        VectorTarget noKey = VectorTarget.existing("orte", Arrays.asList(new String[] {"C", "NR", "NUMBER", "1", "0"},
                new String[] {"C", "GEOM", "SDO_GEOMETRY", "2", null}));
        check("Schlüssel als bloßes NUMBER: über die Sitzung in Ordnung, für GDAL ein Hindernis mit Begründung: "
                + plain.problem(VectorRequest.Route.GDAL), plain.problem() == null && !plain.isKeyInteger()
                && plain.problem(VectorRequest.Route.GDAL).equals("GDAL direkt kann an ORTE nicht anhängen: Sein Oracle-Treiber erkennt den "
                        + "Schlüssel nur, wenn die Spalte ganzzahlig erklärt ist (NUMBER(n) oder INTEGER); ID ist ein NUMBER ohne "
                        + "Stellenangabe oder mit Nachkommastellen. Über die Sitzung geht es"));
        check("Tabelle ohne Schlüssel: über die Sitzung in Ordnung, GDAL kann nicht anhängen", noKey.problem() == null
                && noKey.problem(VectorRequest.Route.GDAL).contains("keinen einfachen Schlüssel"));
        check("Die Sonde fragt die Nachkommastellen der Spalten mit ab", VectorSql.targetProbe("orte").startsWith(
                "SELECT 'C' AS art, column_name AS name, data_type AS typ, column_id AS nr, data_scale AS skala FROM user_tab_columns"));
        String after = VectorSql.afterLoad(plain);
        check("Zählen nach GDAL: COUNT und MAX stehen in einer eigenen Unterabfrage (sonst ORA-00937)", after.startsWith("SELECT c.n, c.m, (SELECT MAX(")
                && after.endsWith("FROM (SELECT COUNT(*) AS n, NVL(MAX(ID), 0) AS m FROM ORTE) c"));
        check("WGS 84 hat zwei Nummern: 4326 und 8307 gelten als dasselbe System", VectorSql.sameSystem(4326, 8307) && !VectorSql.sameSystem(4326, 25832)
                && VectorSql.epsgFor(8307) == 4326 && VectorSql.isGeodetic(8307) && !VectorSql.isGeodetic(25832));
    }

    // ------------------------------------------------------------------ GDAL-Aufrufe

    private static void testGdalCommands(File home) throws Exception {
        System.out.println("Aufrufe von GDAL");
        GdalSetup setup = fakeSetup(home, null, true);
        GdalInstall g = VectorGdal.loader(setup);
        File gpkg = new File(home, "kueste.gpkg");
        VectorFile info = VectorGdal.inspect(gpkg, setup);
        String conv = VectorGdal.toGeoJson(g, gpkg, "orte", new File("aus.geojson")).display();
        check("Umwandeln: GeoJSON im eigenen Koordinatensystem, die gewählte Ebene: " + conv, conv.contains("ogr2ogr -f GeoJSON -progress")
                && conv.contains("-lco RFC7946=NO") && conv.endsWith("kueste.gpkg orte") && !conv.contains("-t_srs"));
        VectorRequest r = new VectorRequest().route(VectorRequest.Route.GDAL).gdalDatabase("localhost:1521/PDBORCL");
        String fresh = VectorGdal.load(g, gpkg, info.layer("orte"), VectorTarget.fresh("ORTE"), r, "DB02", "geheim".toCharArray()).display();
        check("Neue Tabelle über GDAL: SRID, Name der Geometriespalte, eigener Schlüsselname, Passwort maskiert", fresh.contains("-f OCI")
                && fresh.contains("--config OCI_FID ID") && fresh.contains("-lco GEOMETRY_NAME=GEOM") && fresh.contains("-lco SRID=25832")
                && fresh.contains("-lco LAUNDER=YES") && fresh.contains("-nln ORTE") && fresh.contains("OCI:DB02/***@localhost:1521/PDBORCL ")
                && !fresh.contains("geheim") && fresh.contains("-gt unlimited") && fresh.endsWith(" orte") && !fresh.contains("-append"));
        check("  … mit Grenzen für die Metadaten aus der Ausdehnung der Ebene", fresh.contains("-lco DIMINFO_X=608000.5,627000,0.005"));
        VectorTarget old = VectorTarget.existing("ORTE_ALT", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "GEOM", "SDO_GEOMETRY", "2"}, new String[] {"P", "ID", null, "1"}, new String[] {"T", "X", null, "0"}));
        String app = VectorGdal.load(g, gpkg, info.layer("orte"), old, r.targetSrid(8307), "DB02", "geheim".toCharArray()).display();
        check("Vorhandene Tabelle: anhängen, ohne Anlege-Optionen; anderes System: GDAL rechnet nach EPSG:4326 um (8307 bei Oracle)",
                app.contains("-append -update") && !app.contains("-lco") && app.contains("-t_srs EPSG:4326")
                && app.contains("OCI:DB02/***@localhost:1521/PDBORCL:ORTE_ALT "));
        String geo = VectorGdal.load(g, new File(home, "flaechen.shp"), VectorGdal.inspect(new File(home, "flaechen.shp"), setup).layer(""),
                VectorTarget.fresh("FLAECHEN"), new VectorRequest().route(VectorRequest.Route.GDAL).gdalDatabase("x").targetSrid(8307)
                        .dropZ(true).multi(true), "DB02", "geheim".toCharArray()).display();
        check("Grad: feste Grenzen der Erde, kein Umrechnen zwischen 4326 und 8307; Höhen weg, Mehrfachgeometrien", geo.contains("-lco SRID=8307")
                && geo.contains("-lco DIMINFO_X=-180,180,0.05") && !geo.contains("-t_srs") && geo.contains("-dim XY")
                && geo.contains("-nlt PROMOTE_TO_MULTI"));
        check("Passwörter mit Trennzeichen des Treibers gehen nicht in den Aufruf", VectorGdal.passwordFitsDriver("geheim".toCharArray())
                && !VectorGdal.passwordFitsDriver("ge@heim".toCharArray()) && !VectorGdal.passwordFitsDriver("a:b".toCharArray())
                && !VectorGdal.passwordFitsDriver(new char[0]));
        check("Auskunft nimmt nur ein GDAL ab 3.7; laden kann auch das alte mit Oracle-Treiber", VectorGdal.informer(oldSetup(home)) == null
                && VectorGdal.loader(oldSetup(home)) != null && VectorGdal.loader(fakeSetup(home, null, false)) == null
                && VectorGdal.informer(setup) != null && VectorGdal.converter(null) == null);
    }

    // ------------------------------------------------------------------ Plan

    private static VectorTarget orteTable() {
        return VectorTarget.existing("ORTE", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "NAME", "VARCHAR2", "2"},
                new String[] {"C", "EINWOHNER", "NUMBER", "3"}, new String[] {"C", "FLAECHE", "NUMBER", "4"}, new String[] {"C", "SEIT", "DATE", "5"},
                new String[] {"C", "AKTIV", "NUMBER", "6"}, new String[] {"C", "STRASSE_NR", "VARCHAR2", "7"},
                new String[] {"C", "DATE_", "TIMESTAMP", "8"}, new String[] {"C", "GEOM", "SDO_GEOMETRY", "9"},
                new String[] {"P", "ID", null, "1"}, new String[] {"T", "ORTE_BI", null, "0"}));
    }

    private static void testPlan(File home) throws Exception {
        System.out.println("Plan");
        GdalSetup setup = fakeSetup(home, null, true);
        File gpkg = new File(home, "kueste.gpkg");
        VectorFile info = VectorGdal.inspect(gpkg, setup);
        check("Ohne Datei, ohne Ziel", VectorPlan.build(null, null, new VectorRequest(), setup, true, "DB02").getBlocker().contains("Vektordatei")
                && VectorPlan.build(info, null, new VectorRequest(), setup, true, "DB02").getBlocker().equals("Ziel fehlt"));
        VectorPlan first = VectorPlan.build(info, VectorTarget.fresh("ORTE"), new VectorRequest().layer("orte"), setup, true, "DB02");
        check("Neue Tabelle über die Sitzung: erst anlegen; das Skript dafür ist da", !first.isRunnable() && first.getBlocker().contains("Erst die Tabelle ORTE anlegen")
                && first.getSetupScript().contains("CREATE TABLE ORTE (") && first.getSetupScript().contains("STRASSE_NR")
                && first.worksheetText().equals(first.getSetupScript()));
        VectorPlan p = VectorPlan.build(info, orteTable(), new VectorRequest().layer("orte"), setup, true, "DB02");
        check("Vorhandene Tabelle: drei Schritte (umwandeln, einfügen, Metadaten), lauffähig", p.isRunnable() && p.getSteps().size() == 3
                && p.getSteps().get(0).getKind() == VectorPlan.Step.Kind.GDAL && p.getSteps().get(1).getText().startsWith("INSERT INTO ORTE (NAME,")
                && p.needsConvert() && p.writesMetadata() && p.getSourceSrid() == 25832 && p.getTargetSrid() == 25832 && p.getTransformTo() == 0);
        String text = p.preview();
        check("Die Vorschau nennt Ebene, Koordinaten, Felder mit Spalten und jeden Schritt", text.contains("kueste.gpkg · Ebene orte → ORTE.GEOM  (Über die Sitzung)")
                && text.contains("-- Koordinaten: SRID 25832 → SRID 25832") && text.contains("--   Straße-Nr → STRASSE_NR VARCHAR2(4000 CHAR)")
                && text.contains("-- Schritt 1 (GDAL): Datei nach GeoJSON umwandeln") && text.contains("-- Schritt 3 (SQL): Geometriespalte in USER_SDO_GEOM_METADATA eintragen")
                && text.contains("Spatial-Index"));
        VectorPlan tr = VectorPlan.build(info, orteTable(), new VectorRequest().layer("orte").targetSrid(8307), setup, true, "DB02");
        check("Anderes Zielsystem: Oracle rechnet beim Einfügen um", tr.getTransformTo() == 8307 && tr.getInsertSql().contains("SDO_CS.TRANSFORM(?, 8307)")
                && tr.getHints().toString().contains("von SRID 25832 nach 8307"));
        VectorPlan wege = VectorPlan.build(info, orteTable(), new VectorRequest().layer("wege").metadata(false), setup, true, "DB02");
        check("Andere Ebene, weniger Felder; ohne Metadaten ein Schritt weniger", wege.getFields().size() == 1 && wege.getSteps().size() == 2
                && !wege.writesMetadata());
        VectorTarget small = VectorTarget.existing("ORTE_ALT", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "NAME", "VARCHAR2", "2"}, new String[] {"C", "GEOM", "SDO_GEOMETRY", "3"}, new String[] {"P", "ID", null, "1"},
                new String[] {"T", "X", null, "0"}, new String[] {"M", "GEOM", null, "0"}, new String[] {"X", "GEOM", null, "0"}));
        VectorPlan part = VectorPlan.build(info, small, new VectorRequest().layer("orte"), setup, true, "DB02");
        check("Felder ohne Spalte werden genannt und nicht geladen; vorhandene Metadaten bleiben", part.getFields().size() == 1
                && part.getSkipped().size() == 6 && part.getHints().toString().contains("Ohne passende Spalte, nicht geladen: einwohner")
                && !part.writesMetadata() && part.getSteps().size() == 2 && !part.getHints().toString().contains("Spatial-Index"));
        check("Nicht verbunden; ohne GDAL für ein GeoPackage", VectorPlan.build(info, orteTable(), new VectorRequest().layer("orte"), setup, false, "")
                .getBlocker().equals("Nicht verbunden") && VectorPlan.build(info, orteTable(), new VectorRequest().layer("orte"), null, true, "DB02")
                .getBlocker().contains("braucht GDAL zum Umwandeln"));
        VectorRequest gr = new VectorRequest().layer("orte").route(VectorRequest.Route.GDAL);
        VectorPlan noDb = VectorPlan.build(info, VectorTarget.fresh("ORTE"), gr, setup, true, "DB02");
        VectorPlan gd = VectorPlan.build(info, VectorTarget.fresh("ORTE"), gr.gdalDatabase("localhost:1521/PDBORCL"), setup, true, "DB02");
        check("GDAL direkt: braucht die Datenbank; legt eine neue Tabelle selbst an, ohne Skript vorab", noDb.getBlocker().contains("fehlt die Datenbank")
                && gd.isRunnable() && gd.getSetupScript() == null && gd.getSteps().size() == 1
                && gd.getSteps().get(0).getTitle().contains("GDAL legt die Tabelle an") && gd.getSteps().get(0).getText().contains("OCI:DB02/***@")
                && gd.getHints().toString().contains("Schlüssel-Skript") && gd.getHints().toString().contains("zeigen ***"));
        VectorPlan blocked = VectorPlan.build(info, orteTable(), gr, setup, true, "DB02");
        List<String[]> wholeRows = new ArrayList<String[]>(Arrays.asList(new String[] {"C", "ID", "NUMBER", "1", "0"},
                new String[] {"C", "NAME", "VARCHAR2", "2", null}, new String[] {"C", "GEOM", "SDO_GEOMETRY", "3", null},
                new String[] {"P", "ID", null, "1", null}, new String[] {"T", "X", null, "0", null}));
        VectorPlan append = VectorPlan.build(info, VectorTarget.existing("ORTE_GANZ", wholeRows), gr, setup, true, "DB02");
        check("GDAL direkt an eine Tabelle mit Schlüssel NUMBER: Der Plan sperrt und nennt den Weg über die Sitzung", !blocked.isRunnable()
                && blocked.getBlocker().contains("ganzzahlig erklärt") && blocked.getBlocker().endsWith("Über die Sitzung geht es"));
        check("  … mit ganzzahligem Schlüssel hängt GDAL an; der Plan sagt, wer die Schlüssel vergibt", append.isRunnable()
                && append.getSteps().get(0).getTitle().startsWith("GDAL hängt an die Tabelle an")
                && append.getHints().toString().contains("GDAL vergibt die Schlüssel beim Anhängen selbst"));
        VectorFile shpInfo = VectorGdal.inspect(new File(home, "flaechen.shp"), setup);
        VectorTarget fl = VectorTarget.existing("FLAECHEN", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"},
                new String[] {"C", "GEOM", "SDO_GEOMETRY", "2"}, new String[] {"P", "ID", null, "1"}, new String[] {"T", "X", null, "0"}));
        check("Höhen in Länge/Breite: Der Plan warnt vor ORA-13029; ohne Höhen oder in Metern nicht",
                VectorPlan.build(shpInfo, fl, new VectorRequest().targetSrid(8307), setup, true, "DB02").getHints().toString().contains("ORA-13029")
                && !VectorPlan.build(shpInfo, fl, new VectorRequest().targetSrid(8307).dropZ(true), setup, true, "DB02").getHints().toString()
                        .contains("ORA-13029")
                && !VectorPlan.build(shpInfo, fl, new VectorRequest().targetSrid(25832), setup, true, "DB02").getHints().toString()
                        .contains("ORA-13029"));
        check("GDAL direkt ohne Oracle-Treiber geht nicht", VectorPlan.build(info, VectorTarget.fresh("ORTE"), gr, fakeSetup(home, null, false), true, "DB02")
                .getBlocker().contains("Oracle-Treiber"));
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

    private static final class Rec implements VectorImport.Listener {
        final List<String> steps = new ArrayList<String>();
        final List<String> lines = new ArrayList<String>();
        VectorImport.Outcome outcome;

        @Override
        public void step(int index, int total, String title) {
            steps.add(index + "/" + total + " " + title);
        }

        @Override
        public void line(String text, boolean error) {
            lines.add(text);
        }

        @Override
        public void progress(int percent) { }

        @Override
        public void finished(VectorImport.Outcome o) {
            outcome = o;
        }
    }

    private static Rec run(final SqlRunner runner, final GdalSetup setup, final VectorFile file, final VectorTarget target,
                           final VectorRequest req, final String password, final VectorImport[] handle) throws Exception {
        final Rec rec = new Rec();
        ui(() -> {
            VectorPlan plan = VectorPlan.build(file, target, req, setup, true, "DB02");
            VectorImport imp = VectorImport.start(new VectorImport.Host() {
                @Override
                public SqlRunner runner() {
                    return runner;
                }

                @Override
                public String user() {
                    return "DB02";
                }

                @Override
                public char[] password() {
                    return password == null ? null : password.toCharArray();
                }
            }, setup, file, target, req, plan, rec);
            if (handle != null) {
                handle[0] = imp;
            }
        });
        if (handle == null) {
            waitFor(() -> rec.outcome != null, 30000);
        }
        return rec;
    }

    private static Object[] attrs(Object struct) throws Exception {
        return ((Struct) struct).getAttributes();
    }

    private static int tempFiles() {
        String[] n = new File(System.getProperty("java.io.tmpdir")).list((d, name) -> name.startsWith("oradev-vektor-"));
        return n == null ? 0 : n.length;
    }

    private static void testImport(File home) throws Exception {
        System.out.println("Import");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "vektor10"));
        File log = new File(home, "aufrufe10.log");
        GdalSetup setup = fakeSetup(home, log, true);
        File gpkg = new File(home, "kueste.gpkg");
        VectorFile info = VectorGdal.inspect(gpkg, setup);
        int tempBefore = tempFiles();

        Rec a = run(runner, setup, info, orteTable(), new VectorRequest().layer("orte"), null, null);
        check("Über die Sitzung: " + (a.outcome == null ? a.lines : a.outcome.getMessage()), a.outcome != null && a.outcome.isOk()
                && a.outcome.getRows() == 4 && !a.outcome.isCommitted() && a.outcome.getMessage().startsWith("4 Zeilen in ORTE eingefügt, noch nicht festgeschrieben")
                && a.outcome.getMessage().contains("1 ohne Geometrie") && a.outcome.getMessage().contains("Metadaten eingetragen")
                && a.outcome.getMessage().contains("Spatial-Index fehlt noch"));
        check("Die Schritte kamen der Reihe nach, nichts ist festgeschrieben, die Zwischendatei ist weg", a.steps.size() == 2
                && a.steps.get(0).startsWith("1/3 Datei nach GeoJSON") && a.steps.get(1).startsWith("2/3 Zeilen einfügen") && db.commits == 0
                && db.vectorMetadata && tempFiles() == tempBefore);
        Object[] r0 = db.vectorRows.get(0);
        check("Erste Zeile: Text, Zahlen, Datum und Wahrheitswert im richtigen Typ", db.vectorRows.size() == 4 && r0.length == 8
                && "Lübeck".equals(r0[0]) && Long.valueOf(217000).equals(r0[1]) && new BigDecimal("214.19").equals(r0[2])
                && Timestamp.valueOf("1143-01-01 00:00:00").equals(r0[3]) && Long.valueOf(1).equals(r0[4]) && "A 1".equals(r0[5])
                && Timestamp.valueOf("2026-12-12 08:30:00").equals(r0[6]));
        Object[] g0 = attrs(r0[7]);
        Object[] pt = attrs(g0[2]);
        check("Punkt als SDO_GEOMETRY: 2001, SRID 25832, Koordinaten in SDO_POINT", new BigDecimal(2001).equals(g0[0]) && new BigDecimal(25832).equals(g0[1])
                && Double.valueOf(610000.5).equals(pt[0]) && Double.valueOf(5970000.25).equals(pt[1]) && pt[2] == null && g0[3] == null && g0[4] == null);
        Object[] r2 = db.vectorRows.get(2);
        Object[] g3 = attrs(db.vectorRows.get(3)[7]);
        check("Leere Werte und die fehlende Geometrie kommen als NULL an; der Mehrfachpunkt mit Elementbeschreibung", r2[1] == null && r2[3] == null
                && r2[7] == null && "{ [ ] }".equals(r2[5]) && new BigDecimal(2005).equals(g3[0])
                && Arrays.equals((int[]) ((java.sql.Array) g3[3]).getArray(), new int[] {1, 1, 2})
                && ((double[]) ((java.sql.Array) g3[4]).getArray()).length == 4);

        db.vectorRows.clear();
        VectorFile shp = VectorGdal.inspect(new File(home, "flaechen.shp"), setup);
        VectorTarget fl = VectorTarget.existing("FLAECHEN", Arrays.asList(new String[] {"C", "ID", "NUMBER", "1"}, new String[] {"C", "NAME", "VARCHAR2", "2"},
                new String[] {"C", "HA", "NUMBER", "3"}, new String[] {"C", "GEOM", "SDO_GEOMETRY", "4"}, new String[] {"P", "ID", null, "1"},
                new String[] {"T", "X", null, "0"}));
        Rec b = run(runner, setup, shp, fl, new VectorRequest().targetSrid(8307), null, null);
        Object[] wald = attrs(db.vectorRows.get(0)[2]);
        double[] ord = (double[]) ((java.sql.Array) wald[4]).getArray();
        check("Flächen mit Höhe: 3003, SRID 8307 ohne Umrechnen (WGS 84 unter anderer Nummer)", b.outcome.isOk() && new BigDecimal(3003).equals(wald[0])
                && new BigDecimal(8307).equals(wald[1]) && db.vectorInserts.get(db.vectorInserts.size() - 1).endsWith("VALUES (?, ?, ?)"));
        check("Der falsch herum laufende Ring ist gedreht, die Höhen sind mitgedreht; die Meldung zählt die Reparaturen", ord.length == 15
                && ord[0] == 10.6 && ord[1] == 53.9 && ord[2] == 4.0 && ord[3] == 10.7 && ord[4] == 53.9 && ord[5] == 7.0
                && b.outcome.getMessage().contains("1 Ring geschlossen oder gedreht"));
        Object[] inseln = attrs(db.vectorRows.get(2)[2]);
        check("Loch und Mehrfachfläche tragen ihre Elemente", Arrays.equals((int[]) ((java.sql.Array) attrs(db.vectorRows.get(1)[2])[3]).getArray(),
                new int[] {1, 1003, 1, 16, 2003, 1}) && new BigDecimal(3007).equals(inseln[0]) && db.vectorRows.get(2)[1] == null);

        db.vectorRows.clear();
        Rec c = run(runner, setup, shp, fl, new VectorRequest().targetSrid(25832).dropZ(true), null, null);
        Object[] flat = attrs(db.vectorRows.get(0)[2]);
        check("Anderes System: Die Koordinaten tragen das SRID der Datei, Oracle rechnet um; ohne Höhen 2003", c.outcome.isOk()
                && new BigDecimal(2003).equals(flat[0]) && new BigDecimal(4326).equals(flat[1])
                && db.vectorInserts.get(db.vectorInserts.size() - 1).endsWith("SDO_CS.TRANSFORM(?, 25832))"));

        db.vectorRows.clear();
        db.vectorFailAt = 3;
        int rollbacks = db.savepointRollbacks;
        Rec d = run(runner, setup, info, orteTable(), new VectorRequest().layer("orte").batchSize(2), null, null);
        db.vectorFailAt = 0;
        check("Scheitert eine Zeile, nimmt der Lauf alles zurück, was er eingefügt hat: " + (d.outcome == null ? "" : d.outcome.getMessage()),
                d.outcome != null && !d.outcome.isOk() && d.outcome.getMessage().contains("Objekte 3 bis 4: ORA-12899")
                && d.outcome.getMessage().contains("nichts eingefügt") && db.vectorRows.isEmpty() && db.savepointRollbacks == rollbacks + 1
                && db.rollbacks == 0);

        File many = new File(home, "viele.geojson");
        StringBuilder sb = new StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[\n");
        for (int i = 0; i < 3000; i++) {
            sb.append(i == 0 ? "" : ",\n").append("{\"type\":\"Feature\",\"properties\":{\"name\":\"Ort ").append(i)
                    .append("\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[").append(10 + i / 10000.0).append(",54.0]}}");
        }
        Files.write(many.toPath(), sb.append("\n]}").toString().getBytes("UTF-8"));
        VectorFile own = VectorGdal.inspect(many, null);
        VectorTarget small = VectorTarget.existing("ORTE_ALT", db.vectorTables.get("ORTE_ALT"));
        Rec e = run(runner, null, own, small, new VectorRequest(), null, null);
        check("GeoJSON geht ohne GDAL: 3000 Zeilen in einem Schritt, vorhandene Metadaten bleiben", e.outcome.isOk() && e.outcome.getRows() == 3000
                && db.vectorRows.size() == 3000 && e.steps.size() == 1 && "Ort 2999".equals(db.vectorRows.get(2999)[0])
                && !e.outcome.getMessage().contains("Metadaten") && !e.outcome.getMessage().contains("Spatial-Index"));

        db.vectorRows.clear();
        db.vectorBatchMillis = 120;
        final VectorImport[] handle = new VectorImport[1];
        Rec f = run(runner, null, own, small, new VectorRequest().batchSize(100), null, handle);
        waitFor(() -> db.vectorRows.size() >= 200, 10000);
        ui(() -> handle[0].cancel());
        waitFor(() -> f.outcome != null, 10000);
        db.vectorBatchMillis = 0;
        check("Abbrechen mitten im Einfügen: Die Zeilen dieses Laufs sind zurückgenommen", f.outcome != null && !f.outcome.isOk()
                && f.outcome.isCancelled() && f.outcome.getMessage().startsWith("Abgebrochen") && db.vectorRows.isEmpty());

        // GDAL direkt
        VectorRequest gr = new VectorRequest().layer("orte").route(VectorRequest.Route.GDAL).gdalDatabase("localhost:1521/PDBORCL");
        Rec g = run(runner, setup, info, VectorTarget.fresh("ORTE_NEU"), gr, "geheim", null);
        String calls = new String(Files.readAllBytes(log.toPath()), "UTF-8");
        check("GDAL direkt, neue Tabelle: " + (g.outcome == null ? g.lines : g.outcome.getMessage()), g.outcome != null && g.outcome.isOk()
                && g.outcome.isCommitted() && g.outcome.getRows() == 3 && g.outcome.getMessage().contains("Sequence und Trigger fehlen noch")
                && g.outcome.getKeyScript().contains("CREATE SEQUENCE ORTE_NEU_SEQ START WITH 4") && g.outcome.getKeyScript().contains("TRIGGER ORTE_NEU_BI"));
        check("Das Passwort stand im Aufruf, aber nicht in der Anzeige; die Umgebung trägt NLS_LANG", calls.contains("OCI:DB02/geheim@localhost:1521/PDBORCL")
                && !g.lines.toString().contains("geheim") && g.lines.toString().contains("OCI:DB02/***@") && calls.contains("NLS_LANG=")
                && !calls.contains("NLS_LANG=null"));
        Rec wrong = run(runner, setup, info, VectorTarget.fresh("ORTE_NEU"), gr, "falsch", null);
        Rec at = run(runner, setup, info, VectorTarget.fresh("ORTE_NEU"), gr, "ge@heim", null);
        Rec none = run(runner, setup, info, VectorTarget.fresh("ORTE_NEU"), gr, null, null);
        check("Falsches Passwort: Meldung von GDAL; Passwort mit Trennzeichen oder abgelehnt: gar kein Aufruf", !wrong.outcome.isOk()
                && wrong.outcome.getMessage().contains("ORA-01017") && !at.outcome.isOk() && at.outcome.getMessage().contains("trennt")
                && at.lines.isEmpty() && !none.outcome.isOk() && none.outcome.getMessage().contains("Ohne Passwort"));
        List<String[]> wholeRows = new ArrayList<String[]>(Arrays.asList(new String[] {"C", "ID", "NUMBER", "1", "0"},
                new String[] {"C", "NAME", "VARCHAR2", "2", null}, new String[] {"C", "GEOM", "SDO_GEOMETRY", "3", null},
                new String[] {"P", "ID", null, "1", null}, new String[] {"T", "ORTE_GANZ_BI", null, "0", null}));
        db.vectorTables.put("ORTE_GANZ", wholeRows);
        Rec app = run(runner, setup, info, VectorTarget.existing("ORTE_GANZ", wholeRows), gr, "geheim", null);
        db.vectorTables.remove("ORTE_GANZ");
        check("Anhängen an eine Tabelle mit Sequence: Hat GDAL die Schlüssel selbst vergeben, zieht ein Skript die Sequence nach",
                app.outcome.isOk() && app.outcome.getKeyScript() != null
                && app.outcome.getKeyScript().contains("ALTER SEQUENCE ORTE_GANZ_SEQ RESTART START WITH 4;")
                && app.lines.toString().contains("-append") && app.outcome.getMessage().contains("ORTE_GANZ hat jetzt 3 Zeilen"));
        File slow = touch(home, "langsam.gpkg");
        final VectorImport[] sh = new VectorImport[1];
        Rec s = run(runner, setup, new VectorFile(slow, "GPKG", info.getLayers(), "Test"), orteTable(), new VectorRequest().layer("orte"), null, sh);
        Thread.sleep(1500);
        long t0 = System.currentTimeMillis();
        ui(() -> sh[0].cancel());
        waitFor(() -> s.outcome != null, 10000);
        check("Abbrechen während GDAL umwandelt: sofort Schluss, nichts eingefügt", s.outcome != null && s.outcome.isCancelled()
                && System.currentTimeMillis() - t0 < 6000 && s.outcome.getMessage().equals("Abgebrochen"));
        SdoBinder binder = null;
        String noOracle = "";
        try {
            binder = new SdoBinder((java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(Phase10SmokeTest.class.getClassLoader(),
                    new Class<?>[] {java.sql.Connection.class}, (p, m, args) -> m.getReturnType() == boolean.class ? Boolean.FALSE : null));
        } catch (java.sql.SQLException ex) {
            noOracle = ex.getMessage();
        }
        check("Eine Verbindung, die keine Oracle-Felder anlegen kann, wird klar abgelehnt", binder == null && noOracle.contains("createOracleArray fehlt"));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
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

    private static boolean executedContains(FakeDb db, String part) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.contains(part)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw10-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        final GdalSetup setup = fakeSetup(home, null, true);
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw10.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getVectorView().setSetup(setup);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final VectorView v = w[0].getVectorView();
        ui(() -> w[0].getBefehle().finde("view.vector").ausfuehren());
        check("Strg+Umschalt+G öffnet die Ansicht „Vektor“; sie kennt die Tabellen mit Geometrie", waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_VECTOR)
                && !v.isReading() && v.getTargetBox().getItemCount() == 3, 6000) && w[0].getBefehle().finde("vector.import") != null
                && v.getHintText().startsWith("Eine Vektordatei wählen"));
        final File gpkg = new File(home, "kueste.gpkg");
        ui(() -> v.setFile(gpkg));
        check("Datei gewählt: Auskunft, zwei Ebenen zur Wahl, Tabellenname und SRID aus der Ebene", waitFor(() -> !v.isReading() && v.getFileInfo() != null, 10000)
                && v.getLayerBox().getItemCount() == 2 && v.getNewTableText().equals("ORTE") && v.getSourceSridText().equals("25832")
                && v.getTargetSridText().equals("25832") && v.getFileNote().contains("orte · Point · 4 Objekte"));
        check("Neue Tabelle: „Laden“ wartet auf die Tabelle, „Tabelle anlegen“ ist da", !v.getLoadButton().isEnabled() && v.getCreateButton().isVisible()
                && v.getHintText().contains("Erst die Tabelle ORTE anlegen") && v.getPreviewText().contains("Felder → Spalten"));
        check("Breit stehen die Knöpfe in einer Reihe", v.getButtonRows() == 1 && v.buttonsFit());
        shot(w[0].getFrame().getRootPane(), "vektor_plan");
        final int sheets = w[0].getSheets().getWorksheets().size();
        ui(() -> v.getCreateButton().doClick());
        check("„Tabelle anlegen“ legt das Skript ins Worksheet und führt nichts aus", w[0].getSheets().getWorksheets().size() == sheets + 1
                && w[0].getSheets().getActive().getEditor().getText().contains("CREATE TABLE ORTE (") && !executedContains(db, "CREATE TABLE ORTE"));
        ui(() -> w[0].getBefehle().finde("run.script").ausfuehren());
        waitFor(() -> executedContains(db, "CREATE OR REPLACE TRIGGER ORTE_BI"), 6000);
        ui(() -> {
            w[0].getBefehle().finde("view.vector").ausfuehren();
            v.reloadTargets();
        });
        check("Nach dem Ausführen und ↻ ist die Tabelle das Ziel und der Plan lauffähig", waitFor(() -> !v.isReading() && v.getTarget().exists()
                && v.getLoadButton().isEnabled(), 6000) && "ORTE".equals(String.valueOf(v.getTargetBox().getSelectedItem()))
                && !v.getCreateButton().isVisible() && v.getIndexButton().isVisible());
        ui(() -> v.getLoadButton().doClick());
        check("Laden: vier Zeilen stehen in der offenen Transaktion", waitFor(() -> !v.isBusy() && db.vectorRows.size() == 4, 15000)
                && v.getHintText().startsWith("4 Zeilen in ORTE eingefügt, noch nicht festgeschrieben") && db.commits == 0
                && w[0].getStatusBar().getMessage().startsWith("Vektor: 4 Zeilen in ORTE"));
        check("Danach gibt es „Geladenes auf Karte“ und weiter das „Index-Skript“", v.getToMapButton().isVisible() && v.getIndexButton().isVisible()
                && !v.getKeyButton().isVisible());
        final int before = w[0].getSheets().getWorksheets().size();
        ui(() -> v.getIndexButton().doClick());
        check("Das Index-Skript geht ins Worksheet, mit dem Hinweis auf das Festschreiben", w[0].getSheets().getWorksheets().size() == before + 1
                && w[0].getSheets().getActive().getEditor().getText().contains("CREATE INDEX ORTE_SX ON ORTE (GEOM)")
                && !executedContains(db, "CREATE INDEX ORTE_SX"));
        final MapModel model = w[0].getMapView().getModel();
        ui(() -> {
            w[0].getBefehle().finde("view.vector").ausfuehren();
            v.getToMapButton().doClick();
        });
        check("„Geladenes auf Karte“ fragt die Tabelle ab und legt sie als Ebene auf die Karte", waitFor(() -> model.getLayers().size() == 1, 6000)
                && executedContains(db, "SELECT * FROM ORTE"));

        // Datei ansehen
        ui(() -> {
            model.clear();
            w[0].getBefehle().finde("view.vector").ausfuehren();
            v.selectLayer("wege");
        });
        waitFor(() -> !v.isReading(), 5000);
        ui(() -> v.getLookButton().doClick());
        final ResultGrid grid = w[0].getSheets().getResultView();
        check("„Datei ansehen“: Die Ebene wege liegt auf der Karte und im Ergebnis-Grid, ohne dass etwas geladen wurde", waitFor(() -> !v.isLooking()
                && model.getLayers().size() == 1, 15000) && grid.getResult() != null && grid.getResult().getRowCount() == 2
                && grid.getResult().geometryColumn() == 1 && "Uferweg".equals(grid.getResult().getRow(0)[0].getText())
                && grid.getResult().getRow(1)[1].getGeometry().getKind() == Geometry.Kind.LINE
                && grid.getResult().getRow(0)[1].getGeometry().getSrid() == 25832 && db.vectorRows.size() == 4
                && v.getHintText().contains("kueste.gpkg · wege: 2 Objekte auf der Karte und im Ergebnis"));
        final ResultCursor shown = grid.getResult();
        check("Die Ebene heißt wie Datei und Ebene; Karte und Grid hängen an denselben Zeilen", model.getLayers().get(0).getName().contains("wege")
                && model.getLayers().get(0).getCursor() == shown && model.fits(model.getLayers().get(0)));
        check("Neben der Karte ist die Ansicht schmal: Die Knöpfe brechen um, keiner verschwindet", waitFor(() -> v.getButtonRows() >= 2
                && v.buttonsFit() && v.getLoadButton().isShowing(), 3000));
        shot(w[0].getFrame().getRootPane(), "vektor_ansehen");
        final File own = new File(home, "eigene.geojson");
        ui(() -> {
            w[0].getBefehle().finde("view.vector").ausfuehren();
            v.setSetup(null);
            v.setFile(own);
        });
        waitFor(() -> !v.isReading() && v.getFileInfo() != null && v.getFileInfo().getFile().equals(own), 10000);
        ui(() -> v.getLookButton().doClick());
        check("GeoJSON lässt sich auch ohne GDAL ansehen: gemischte Geometrien, alle Felder als Spalten", waitFor(() -> !v.isLooking()
                && grid.getResult() != shown && grid.getResult() != null && grid.getResult().getRowCount() == 2, 10000)
                && grid.getResult().getColumns().size() == 9 && grid.getResult().geometryColumn() == 8
                && grid.getResult().getRow(0)[8].getGeometry().getKind() == Geometry.Kind.POINT
                && "[1,2]".equals(grid.getResult().getRow(0)[6].getText()) && grid.getResult().getRow(1)[6].isNull());
        ui(() -> v.setFile(gpkg));
        waitFor(() -> !v.isReading() && v.getFileInfo() == null, 10000);
        check("Ohne GDAL sagt die Ansicht bei einem GeoPackage, was fehlt", v.getFileNote().contains("Ohne GDAL liest das Programm nur GeoJSON")
                && !v.getLookButton().isEnabled() && !v.getLoadButton().isEnabled());
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
