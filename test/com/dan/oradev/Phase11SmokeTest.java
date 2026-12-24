package com.dan.oradev;

import com.dan.fbutton.FButton;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.vector.ExportFormat;
import com.dan.oradev.vector.ExportPanel;
import com.dan.oradev.vector.ExportPlan;
import com.dan.oradev.vector.ExportRequest;
import com.dan.oradev.vector.ExportSource;
import com.dan.oradev.vector.GeoJsonReader;
import com.dan.oradev.vector.GeoShape;
import com.dan.oradev.vector.VectorExport;
import com.dan.oradev.vector.VectorGdal;
import com.dan.oradev.vector.VectorView;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 11: Höhen im Geometrie-Leser, GeoJSON und CSV
 * schreiben, Formate, Quellen, Plan, Export aus Abfrage und Speicher, der
 * Abschnitt „Export" im Hauptfenster. Datenbank und GDAL sind Stellvertreter;
 * gegen die echten prüft {@link Phase11Check}.
 */
public final class Phase11SmokeTest {

    private static int passed;
    private static int failed;

    private Phase11SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test11").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testHeights();
        testGeoJson(home);
        testCsv(home);
        testFormats();
        testSources();
        testPlan(home);
        testExport(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testGdalSearch(home);
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static Object json(String text) {
        return com.dan.oradev.gdal.Json.parse(text);
    }

    // ------------------------------------------------------------------ Höhen im Leser

    private static void testHeights() throws Exception {
        System.out.println("Höhen im Geometrie-Leser");
        Geometry p = SdoDecoder.decode(FakeDb.sdo(3001, 25832, new double[] {610000.5, 5970000.25, 12.5}, null, null));
        check("Punkt mit Höhe aus SDO_POINT: Lage wie bisher, Höhe daneben", p.hasZ() && p.getParts().get(0).getZ()[0] == 12.5
                && p.getParts().get(0).getXy()[0] == 610000.5 && p.getParts().get(0).getXy().length == 2);
        Geometry l = SdoDecoder.decode(FakeDb.sdo(3002, 25832, null, new int[] {1, 2, 1}, new double[] {1, 2, 10, 3, 4, 11, 5, 6, 12}));
        check("Linie mit Höhen: drei Punkte, drei Höhen", l.hasZ() && Arrays.equals(l.getParts().get(0).getZ(), new double[] {10, 11, 12})
                && Arrays.equals(l.getParts().get(0).getXy(), new double[] {1, 2, 3, 4, 5, 6}));
        Geometry poly = SdoDecoder.decode(FakeDb.sdo(3003, 8307, null, new int[] {1, 1003, 1, 13, 2003, 1}, new double[] {
            0, 0, 1, 10, 0, 2, 10, 10, 3, 0, 0, 1, 2, 2, 5, 2, 4, 5, 4, 4, 5, 2, 2, 5}));
        check("Fläche mit Loch und Höhen: jeder Ring trägt seine eigenen", poly.hasZ() && poly.getParts().size() == 2
                && Arrays.equals(poly.getParts().get(0).getZ(), new double[] {1, 2, 3, 1}) && poly.getParts().get(1).isHole()
                && Arrays.equals(poly.getParts().get(1).getZ(), new double[] {5, 5, 5, 5}));
        Geometry flat = SdoDecoder.decode(FakeDb.sdo(2002, 8307, null, new int[] {1, 2, 1}, new double[] {1, 2, 3, 4}));
        Geometry measured = SdoDecoder.decode(FakeDb.sdo(3302, 8307, null, new int[] {1, 2, 1}, new double[] {1, 2, 0, 3, 4, 100}));
        Geometry both = SdoDecoder.decode(FakeDb.sdo(4402, 8307, null, new int[] {1, 2, 1}, new double[] {1, 2, 7, 0, 3, 4, 8, 100}));
        check("Zweidimensional bleibt ohne Höhen; ein Maß (lineare Referenzierung) ist keine Höhe", !flat.hasZ()
                && flat.getParts().get(0).getZ() == null && !measured.hasZ() && both.hasZ()
                && Arrays.equals(both.getParts().get(0).getZ(), new double[] {7, 8}));
        Geometry arc = SdoDecoder.decode(FakeDb.sdo(3002, 25832, null, new int[] {1, 2, 2}, new double[] {0, 0, 1, 5, 5, 1, 10, 0, 1}));
        check("Ein aufgelöster Bogen bekommt keine Höhen; die Stützpunkte stimmen weiter", !arc.hasZ() && arc.getParts().get(0).getPointCount() > 3);
        check("WKT wie bisher ohne Höhen, auf Wunsch mit", p.toWkt().equals("POINT (610000.5 5970000.25)")
                && p.toWkt(true).equals("POINT Z (610000.5 5970000.25 12.5)") && l.toWkt(true).equals("LINESTRING Z (1 2 10, 3 4 11, 5 6 12)")
                && poly.toWkt(true).startsWith("POLYGON Z ((0 0 1, 10 0 2, 10 10 3, 0 0 1), (2 2 5,")
                && flat.toWkt(true).equals("LINESTRING (1 2, 3 4)"));
        GeoShape shape = GeoShape.of(json("{\"type\":\"LineString\",\"coordinates\":[[10.2,54.2,3],[10.3,54.3,4]]}"), false);
        Geometry seen = shape.toGeometry(4326);
        check("Auch „Datei ansehen“ behält die Höhen der Datei", seen.hasZ() && seen.getGtype() == 3002
                && Arrays.equals(seen.getParts().get(0).getZ(), new double[] {3, 4}));
    }

    // ------------------------------------------------------------------ GeoJSON schreiben

    /** Schreibt Objekte mit dem Schreiber des Programms; der Zugriff geht über den Export, weil der Schreiber intern ist. */
    private static File write(File home, String name, ExportFormat format, List<ResultCursor.Column> cols, List<Cell[]> rows)
            throws Exception {
        File out = new File(home, name);
        out.delete();
        ResultCursor c = ResultCursor.memory(new Object(), cols, rows);
        final ExportRequest r = new ExportRequest().source(ExportSource.memory(c, null, "probe")).format(format).file(out);
        Rec rec = run(null, null, r);
        if (rec.outcome == null || !rec.outcome.isOk()) {
            throw new IOException(rec.outcome == null ? "keine Antwort" : rec.outcome.getMessage());
        }
        return out;
    }

    private static final List<ResultCursor.Column> COLS = Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
            new ResultCursor.Column("NAME", "VARCHAR2", Types.VARCHAR), new ResultCursor.Column("SEIT", "DATE", Types.TIMESTAMP),
            new ResultCursor.Column("GEOM", "MDSYS.SDO_GEOMETRY", Types.STRUCT));

    private static Cell[] row(String id, String name, String when, Geometry g) {
        return new Cell[] {id == null ? Cell.NULL : new Cell(id, Cell.Kind.NUMBER), name == null ? Cell.NULL : new Cell(name, Cell.Kind.TEXT),
            when == null ? Cell.NULL : new Cell(when, Cell.Kind.DATE), g == null ? Cell.NULL : new Cell(g)};
    }

    private static Geometry geo(java.sql.Struct s) throws Exception {
        return SdoDecoder.decode(s);
    }

    private static void testGeoJson(File home) throws Exception {
        System.out.println("GeoJSON schreiben");
        List<Cell[]> rows = new ArrayList<Cell[]>();
        rows.add(row("1", "Lübeck \"Hafen\"\nZeile 2", "1143-01-01", geo(FakeDb.sdo(2001, 25832, new double[] {610000.5, 5970000.25}, null, null))));
        rows.add(row("12345678901234567890", "Zwei Orte", "2026-12-12 08:30:00", geo(FakeDb.sdo(2005, 25832, null, new int[] {1, 1, 2},
                new double[] {611000, 5971000, 612000, 5972000}))));
        rows.add(row(null, null, null, null));
        rows.add(row("4.5", "Weg", null, geo(FakeDb.sdo(2006, 25832, null, new int[] {1, 2, 1, 5, 2, 1}, new double[] {0, 0, 1, 1, 2, 2, 3, 3}))));
        rows.add(row("5", "See", null, geo(FakeDb.sdo(2003, 25832, null, new int[] {1, 1003, 1, 11, 2003, 1}, new double[] {
            0, 0, 10, 0, 10, 10, 0, 10, 0, 0, 2, 2, 2, 4, 4, 4, 4, 2, 2, 2}))));
        rows.add(row("6", "Inseln", null, geo(FakeDb.sdo(2007, 25832, null, new int[] {1, 1003, 1, 9, 1003, 1}, new double[] {
            0, 0, 1, 0, 1, 1, 0, 0, 5, 5, 6, 5, 6, 6, 5, 5}))));
        rows.add(row("7", "Gemischt", null, geo(FakeDb.sdo(2004, 25832, null, new int[] {1, 1, 1, 3, 2, 1}, new double[] {1, 1, 0, 0, 2, 2}))));
        File f = write(home, "schreiben.geojson", ExportFormat.GEOJSON, COLS, rows);
        String t = text(f);
        check("Kopf wie bei GDAL: Sammlung, Name, Koordinatensystem, dann ein Objekt je Zeile", t.startsWith("{\n\"type\": \"FeatureCollection\",\n"
                + "\"name\": \"schreiben\",\n\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n"
                + "\"features\": [\n{ \"type\": \"Feature\", \"properties\": { \"ID\": 1, ") && t.endsWith("\n]\n}\n")
                && t.split("\n").length == 5 + 7 + 2);
        check("Text mit Anführungszeichen und Zeilenwechsel, große Zahl ohne Verlust, Datum und Zeitpunkt nach ISO",
                t.contains("\"NAME\": \"Lübeck \\\"Hafen\\\"\\nZeile 2\", \"SEIT\": \"1143-01-01\"")
                && t.contains("\"ID\": 12345678901234567890,") && t.contains("\"SEIT\": \"2026-12-12T08:30:00\""));
        check("Punkt, Mehrfachpunkt und fehlende Geometrie", t.contains("\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 610000.5, 5970000.25 ] }")
                && t.contains("{ \"type\": \"MultiPoint\", \"coordinates\": [ [ 611000, 5971000 ], [ 612000, 5972000 ] ] }")
                && t.contains("\"properties\": { \"ID\": null, \"NAME\": null, \"SEIT\": null }, \"geometry\": null }"));
        check("Mehrfachlinie, Fläche mit Loch, Mehrfachfläche, Sammlung", t.contains("{ \"type\": \"MultiLineString\", \"coordinates\": "
                + "[ [ [ 0, 0 ], [ 1, 1 ] ], [ [ 2, 2 ], [ 3, 3 ] ] ] }")
                && t.contains("{ \"type\": \"Polygon\", \"coordinates\": [ [ [ 0, 0 ], [ 10, 0 ], [ 10, 10 ], [ 0, 10 ], [ 0, 0 ] ], "
                        + "[ [ 2, 2 ], [ 2, 4 ], [ 4, 4 ], [ 4, 2 ], [ 2, 2 ] ] ] }")
                && t.contains("{ \"type\": \"MultiPolygon\", \"coordinates\": [ [ [ [ 0, 0 ], [ 1, 0 ], [ 1, 1 ], [ 0, 0 ] ] ], "
                        + "[ [ [ 5, 5 ], [ 6, 5 ], [ 6, 6 ], [ 5, 5 ] ] ] ] }")
                && t.contains("{ \"type\": \"GeometryCollection\", \"geometries\": [ { \"type\": \"Point\", \"coordinates\": [ 1, 1 ] }, "
                        + "{ \"type\": \"LineString\", \"coordinates\": [ [ 0, 0 ], [ 2, 2 ] ] } ] }"));
        // zurücklesen mit dem Leser des Imports: dieselben Objekte, dieselben Typen für Oracle
        final List<String> back = new ArrayList<String>();
        GeoJsonReader.Header h = GeoJsonReader.read(f, (props, geometry) -> {
            GeoShape s = GeoShape.of(geometry, false);
            back.add(props.get("NAME") + ":" + (s == null ? "-" : s.getGtype() + "/" + s.getRepaired()));
            return true;
        });
        check("Der Leser des Imports liest dieselben Objekte zurück, ohne einen Ring drehen zu müssen: " + back, h.getEpsg() == 25832
                && h.getFeatures() == 7 && back.toString().equals("[Lübeck \"Hafen\"\nZeile 2:2001/0, Zwei Orte:2005/0, null:-, Weg:2006/0, "
                        + "See:2003/0, Inseln:2007/0, Gemischt:2004/0]"));

        List<Cell[]> z = new ArrayList<Cell[]>();
        z.add(row("1", "Turm", null, geo(FakeDb.sdo(3001, 8307, new double[] {10.5, 54.25, 42}, null, null))));
        z.add(row("2", "Grat", null, geo(FakeDb.sdo(3002, 8307, null, new int[] {1, 2, 1}, new double[] {10, 54, 1.5, 11, 55, 2.5}))));
        String tz = text(write(home, "hoehen.geojson", ExportFormat.GEOJSON, COLS, z));
        check("Höhen stehen als dritte Koordinate; SRID 8307 heißt in der Datei CRS84 (WGS 84, Länge vor Breite)",
                tz.contains("\"coordinates\": [ 10.5, 54.25, 42 ]") && tz.contains("[ [ 10, 54, 1.5 ], [ 11, 55, 2.5 ] ]")
                && tz.contains("\"name\": \"urn:ogc:def:crs:OGC:1.3:CRS84\""));
        List<Cell[]> late = new ArrayList<Cell[]>();
        late.add(row("1", "ohne", null, null));
        late.add(row("2", "mit", null, geo(FakeDb.sdo(2001, 25832, new double[] {1, 2}, null, null))));
        String tl = text(write(home, "spaet.geojson", ExportFormat.GEOJSON, COLS, late));
        check("Kommt die erste Geometrie später, wartet der Kopf auf ihr Koordinatensystem", tl.indexOf("EPSG::25832") > 0
                && tl.indexOf("EPSG::25832") < tl.indexOf("\"features\"") && tl.indexOf("\"ohne\"") < tl.indexOf("\"mit\""));
        List<Cell[]> local = new ArrayList<Cell[]>();
        local.add(row("1", "lokal", null, geo(FakeDb.sdo(2001, null, new double[] {10, 5}, null, null))));
        check("Ohne SRID steht kein Koordinatensystem in der Datei", !text(write(home, "lokal.geojson", ExportFormat.GEOJSON, COLS, local))
                .contains("\"crs\""));
    }

    private static void testCsv(File home) throws Exception {
        System.out.println("CSV mit WKT");
        List<Cell[]> rows = new ArrayList<Cell[]>();
        rows.add(row("1", "Lübeck; \"Hafen\"", "1143-01-01", geo(FakeDb.sdo(3001, 25832, new double[] {610000.5, 5970000.25, 12}, null, null))));
        rows.add(row("2.5", null, null, geo(FakeDb.sdo(2002, 25832, null, new int[] {1, 2, 1}, new double[] {1, 2, 3, 4}))));
        rows.add(row("3", "ohne Ort", null, null));
        String t = text(write(home, "orte.csv", ExportFormat.CSV, COLS, rows));
        String[] lines = t.split("\r\n");
        check("Kopfzeile mit BOM und der Spalte WKT am Ende", t.charAt(0) == '﻿' && lines[0].substring(1).equals("ID;NAME;SEIT;WKT")
                && lines.length == 4);
        check("Text mit Semikolon und Anführungszeichen ist geschützt, Zahlen stehen blank, Geometrie als WKT mit Höhe",
                lines[1].equals("1;\"Lübeck; \"\"Hafen\"\"\";1143-01-01;POINT Z (610000.5 5970000.25 12)")
                && lines[2].equals("2.5;;;\"LINESTRING (1 2, 3 4)\"") && lines[3].equals("3;ohne Ort;;"));
    }

    // ------------------------------------------------------------------ Formate

    private static void testFormats() {
        System.out.println("Formate");
        check("Sechs Formate; GeoJSON und CSV schreibt das Programm selbst", ExportFormat.values().length == 6 && ExportFormat.GEOJSON.isOwn()
                && ExportFormat.CSV.isOwn() && !ExportFormat.GPKG.isOwn() && ExportFormat.SHP.getDriver().equals("ESRI Shapefile")
                && ExportFormat.KML.needsWgs84() && ExportFormat.GPX.needsWgs84() && !ExportFormat.GPKG.needsWgs84());
        check("Die Endung folgt dem Format: angehängt oder ersetzt", ExportFormat.GPKG.withExtension(new File("orte")).getName().equals("orte.gpkg")
                && ExportFormat.SHP.withExtension(new File("orte.gpkg")).getName().equals("orte.shp")
                && ExportFormat.GEOJSON.withExtension(new File("a.json")).getName().equals("a.json")
                && ExportFormat.KML.withExtension(new File("stand.2026")).getName().equals("stand.2026.kml")
                && ExportFormat.of(new File("X.GPX")) == ExportFormat.GPX && ExportFormat.of(new File("x.txt")) == null);
        check("Der Name der Ebene kommt von der Datei", ExportFormat.layerName(new File("Orte an der Küste.gpkg")).equals("Orte_an_der_Küste")
                && ExportFormat.layerName(new File(".gpkg")).equals("export"));
        check("Feldnamen für Shapefile: zehn Zeichen, eindeutig, ohne Umlaut: " + ExportFormat.shortNames(Arrays.asList("ID", "STREET_NAME",
                "STREET_NAME_ALT", "LENGTH_METERS", "Größe", "DATE")), ExportFormat.shortNames(Arrays.asList("ID", "STREET_NAME",
                "STREET_NAME_ALT", "LENGTH_METERS", "Größe", "DATE")).equals(Arrays.asList("ID", "STREET_NAM", "STREET_N_2", "LENGTH_MET",
                "GROESSE", "DATE")));
        GdalInstall g = FakeGdal.install(new File(System.getProperty("java.io.tmpdir"), "oradev-fake11/bin"), "3.11.3", true, true, "x", null);
        String gpkg = VectorGdal.export(g, new File("zwischen.geojson"), new File("orte.gpkg"), ExportFormat.GPKG, "orte", 25832, 0, 1, false)
                .display();
        String kml = VectorGdal.export(g, new File("zwischen.geojson"), new File("orte.kml"), ExportFormat.KML, "orte", 25832, 4326, 1, false)
                .display();
        String shp = VectorGdal.export(g, new File("zwischen.geojson"), new File("orte.shp"), ExportFormat.SHP, "orte", 4326, 0, 3, false)
                .display();
        String gpx = VectorGdal.export(g, new File("zwischen.geojson"), new File("orte.gpx"), ExportFormat.GPX, "orte", 4326, 4326, 1, true)
                .display();
        check("GeoPackage: Treiber, System der Daten, Name der Ebene: " + gpkg, gpkg.contains("ogr2ogr -f GPKG -progress -a_srs EPSG:25832 -nln orte")
                && gpkg.endsWith("orte.gpkg zwischen.geojson"));
        check("KML: GDAL rechnet nach WGS 84 um", kml.contains("-f KML") && kml.contains("-s_srs EPSG:25832 -t_srs EPSG:4326"));
        check("Shapefile: UTF-8; Punkt und Mehrfachpunkt zusammen werden Mehrfachpunkte", shp.contains("-nlt MULTIPOINT")
                && shp.contains("-lco ENCODING=UTF-8") && shp.contains("\"ESRI Shapefile\""));
        check("GPX: Typ ausdrücklich, Höhen mit, alle Felder als Erweiterung, kein Ebenenname: " + gpx, gpx.contains("-nlt POINT -dim XYZ")
                && gpx.contains("-dsco GPX_USE_EXTENSIONS=YES") && !gpx.contains("-nln") && !gpx.contains("-t_srs"));
    }

    // ------------------------------------------------------------------ Quellen

    private static void testSources() throws Exception {
        System.out.println("Quellen");
        ExportSource t = ExportSource.table(" orte ", "WHERE einwohner > 1000;");
        check("Tabelle mit Bedingung: Das Wort WHERE und das Semikolon dürfen dabeistehen", t.sql().equals("SELECT * FROM orte\n WHERE einwohner > 1000")
                && t.problem() == null && ExportSource.table("db02.orte", "").sql().equals("SELECT * FROM db02.orte"));
        check("Kein Name, kein einfacher Name", ExportSource.table("", "").problem().contains("wählen")
                && ExportSource.table("orte; drop", "").problem().contains("kein einfacher Name")
                && ExportSource.table("a.b.c", "").problem().contains("kein einfacher Name"));
        check("Abfrage: Semikolon fällt weg, Kommentar davor stört nicht, alles andere ist keine Abfrage",
                ExportSource.query("-- Orte\nSELECT * FROM orte;").sql().equals("-- Orte\nSELECT * FROM orte")
                && ExportSource.query("-- Orte\nSELECT * FROM orte;").problem() == null && ExportSource.query("WITH x AS (SELECT 1 FROM dual) SELECT * FROM x")
                .problem() == null && ExportSource.query("DELETE FROM orte").problem().contains("keine Abfrage")
                && ExportSource.query(" ").problem().contains("keine Abfrage"));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 1; i <= 5; i++) {
            rows.add(row(String.valueOf(i), "Ort " + i, null, geo(FakeDb.sdo(2001, 8307, new double[] {10 + i, 54}, null, null))));
        }
        ResultCursor c = ResultCursor.memory(new Object(), COLS, rows);
        ExportSource all = ExportSource.memory(c, null, "SQL 1");
        ExportSource some = ExportSource.memory(c, new int[] {4, 1, 99}, "SQL 1");
        check("Speicher: alle geladenen Zeilen oder nur die Auswahl, in ihrer Reihenfolge", all.getRows().size() == 5 && !all.isSelection()
                && some.getRows().size() == 2 && some.isSelection() && "Ort 5".equals(some.getRows().get(0)[1].getText())
                && some.toString().equals("SQL 1 (Auswahl)") && all.sql() == null);
        check("Leere Auswahl und kein Ergebnis werden gemeldet", ExportSource.memory(c, new int[0], "x").problem().contains("keine Zeile ausgewählt")
                && ExportSource.memory(null, null, "x").problem().contains("keine Zeilen geladen") && all.problem() == null);
    }

    // ------------------------------------------------------------------ Plan

    private static GdalSetup fakeSetup(File home, File log) {
        GdalSetup s = freshSetup(home, log);
        s.scan();
        return s;
    }

    /** Wie nach dem Start des Programms: Gesucht hat noch niemand. */
    private static GdalSetup freshSetup(File home, File log) {
        final List<GdalInstall> list = new ArrayList<GdalInstall>();
        list.add(FakeGdal.install(new File(home, "progs/QGIS 3.44.3/bin"), "3.11.3", true, true, "geheim", log));
        return new GdalSetup(new Settings(new File(home, "gdal11.properties")), () -> list);
    }

    private static final List<ResultCursor.Column> DEMO = Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
            new ResultCursor.Column("STREET_NAME", "VARCHAR2", Types.VARCHAR), new ResultCursor.Column("LENGTH_METERS", "NUMBER", Types.NUMERIC),
            new ResultCursor.Column("ANGELEGT", "DATE", Types.TIMESTAMP), new ResultCursor.Column("BILD", "BLOB", Types.BLOB),
            new ResultCursor.Column("GEOMETRY", "MDSYS.SDO_GEOMETRY", Types.STRUCT), new ResultCursor.Column("MITTE", "MDSYS.SDO_GEOMETRY", Types.STRUCT));

    private static void testPlan(File home) throws Exception {
        System.out.println("Plan");
        GdalSetup setup = fakeSetup(home, null);
        ExportSource table = ExportSource.table("NETWORK_EDGES", "length_meters > 100");
        check("Ohne Quelle, ohne Datei, Ordner fehlt", ExportPlan.build(new ExportRequest(), null, setup, true).getBlocker().contains("Quelle")
                && ExportPlan.build(new ExportRequest().source(table), null, setup, true).getBlocker().equals("Zieldatei wählen")
                && ExportPlan.build(new ExportRequest().source(table).file(new File(home, "gibtsnicht/a.gpkg")), null, setup, true).getBlocker()
                        .contains("Ordner der Zieldatei gibt es nicht"));
        ExportPlan p = ExportPlan.build(new ExportRequest().source(table).file(new File(home, "kanten")), DEMO, setup, true);
        check("Tabelle nach GeoPackage: lesen über die Sitzung, dann GDAL; die Endung kommt vom Format", p.isRunnable() && p.getSteps().size() == 2
                && p.getSteps().get(0).getText().equals("SELECT * FROM NETWORK_EDGES\n WHERE length_meters > 100;")
                && p.getSteps().get(1).getText().contains("-f GPKG") && p.getFile().getName().equals("kanten.gpkg") && p.needsConvert());
        check("Die Felder stehen im Plan; BLOB und die zweite Geometriespalte gehen nicht mit: " + p.getFields(), p.getFields().equals(
                Arrays.asList("ID", "STREET_NAME", "LENGTH_METERS", "ANGELEGT")) && p.getHints().toString().contains("Gehen nicht mit: BILD (BLOB), "
                + "MITTE (weitere Geometriespalte)") && p.preview().contains("-- Felder: ID, STREET_NAME, LENGTH_METERS, ANGELEGT")
                && p.preview().contains("-- Schritt 2 (GDAL): Nach GeoPackage wandeln"));
        ExportPlan other = ExportPlan.build(new ExportRequest().source(table).file(new File(home, "k")).geometryColumn("mitte"), DEMO, setup, true);
        ExportPlan wrong = ExportPlan.build(new ExportRequest().source(table).file(new File(home, "k")).geometryColumn("shape"), DEMO, setup, true);
        check("Die Geometriespalte lässt sich wählen; eine falsche wird mit den vorhandenen gemeldet", other.isRunnable()
                && other.getHints().toString().contains("GEOMETRY (weitere Geometriespalte)") && wrong.getBlocker().contains("SHAPE gibt es in der "
                + "Quelle nicht; vorhanden: GEOMETRY, MITTE"));
        ExportPlan shp = ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.SHP).file(new File(home, "k")), DEMO, setup, true);
        check("Shapefile: Der Plan zeigt die gekürzten Feldnamen vorab", shp.getFields().equals(Arrays.asList("ID", "STREET_NAM", "LENGTH_MET",
                "ANGELEGT")) && shp.getHints().toString().contains("Gekürzte Feldnamen: STREET_NAME → STREET_NAM, LENGTH_METERS → LENGTH_MET"));
        ExportPlan own = ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.GEOJSON).file(new File(home, "k")), DEMO, null, true);
        ExportPlan csv = ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.CSV).file(new File(home, "k")), DEMO, null, true);
        check("GeoJSON und CSV gehen ohne GDAL in einem Schritt", own.isRunnable() && own.getSteps().size() == 1 && !own.needsConvert()
                && own.getSteps().get(0).getTitle().contains("als GeoJSON schreiben") && csv.isRunnable()
                && csv.getHints().toString().contains("CSV trägt kein Koordinatensystem"));
        check("Ohne GDAL: GeoPackage und Umrechnen gehen nicht, mit Begründung", ExportPlan.build(new ExportRequest().source(table)
                .file(new File(home, "k")), DEMO, null, true).getBlocker().contains("Ohne GDAL gehen GeoJSON und CSV")
                && ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.GEOJSON).targetEpsg(4326).file(new File(home, "k")),
                        DEMO, null, true).getBlocker().contains("Zum Umrechnen braucht es GDAL"));
        ExportPlan tr = ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.GEOJSON).targetEpsg(4326).file(new File(home, "k")),
                DEMO, setup, true);
        check("Umrechnen: auch GeoJSON geht dann über GDAL; CSV rechnet nicht um", tr.isRunnable() && tr.needsConvert() && tr.getSteps().size() == 2
                && tr.getSteps().get(1).getTitle().contains("Koordinaten in EPSG:4326") && ExportPlan.build(new ExportRequest().source(table)
                .format(ExportFormat.CSV).targetEpsg(4326).file(new File(home, "k")), DEMO, setup, true).getBlocker().contains("rechnet dabei nicht um"));
        check("KML und GPX: Der Plan sagt, dass nach WGS 84 umgerechnet wird", ExportPlan.build(new ExportRequest().source(table)
                .format(ExportFormat.KML).file(new File(home, "k")), DEMO, setup, true).getHints().toString().contains("nur Länge und Breite in WGS 84")
                && ExportPlan.build(new ExportRequest().source(table).format(ExportFormat.GPX).file(new File(home, "k")), DEMO, setup, true)
                        .getHints().toString().contains("einzelne Punkte oder Linien"));
        check("Nicht verbunden: Tabelle und Abfrage gehen nicht, Zeilen aus dem Speicher schon", ExportPlan.build(new ExportRequest().source(table)
                .file(new File(home, "k")), DEMO, setup, false).getBlocker().equals("Nicht verbunden"));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        rows.add(row("1", "a", null, geo(FakeDb.sdo(2001, 8307, new double[] {10, 54}, null, null))));
        rows.add(row("2", "b", null, geo(FakeDb.sdo(2001, 8307, new double[] {11, 54}, null, null))));
        ResultCursor c = ResultCursor.memory(new Object(), COLS, rows);
        ExportPlan mem = ExportPlan.build(new ExportRequest().source(ExportSource.memory(c, new int[] {1}, "SQL 1")).format(ExportFormat.GEOJSON)
                .file(new File(home, "k")), null, null, false);
        check("Speicher: Der Plan zählt die Zeilen und braucht keine Verbindung: " + mem.getSteps().get(0).getTitle(), mem.isRunnable()
                && mem.getSteps().get(0).getTitle().equals("1 ausgewählte Zeile aus dem Speicher als GeoJSON schreiben")
                && mem.preview().contains("-- Schritt 1 (Speicher):") && mem.getFields().equals(Arrays.asList("ID", "NAME", "SEIT")));
        File there = new File(home, "schon.geojson");
        Files.write(there.toPath(), new byte[] {1});
        check("Gibt es die Datei schon, sagt der Plan, dass sie ersetzt wird", ExportPlan.build(new ExportRequest().source(table)
                .format(ExportFormat.GEOJSON).file(there), DEMO, null, true).getHints().toString().contains("schon.geojson gibt es schon: Sie wird ersetzt"));
    }

    // ------------------------------------------------------------------ Export

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static final class Rec implements VectorExport.Listener {
        final List<String> steps = new ArrayList<String>();
        final List<String> lines = new ArrayList<String>();
        VectorExport.Outcome outcome;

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
        public void finished(VectorExport.Outcome o) {
            outcome = o;
        }
    }

    private static Rec start(final SqlRunner runner, final GdalSetup setup, final ExportRequest r, final VectorExport[] handle)
            throws Exception {
        final Rec rec = new Rec();
        ui(() -> {
            ExportPlan plan = ExportPlan.build(r, null, setup, runner != null);
            VectorExport x = VectorExport.start(() -> runner, setup, r, plan, rec);
            if (handle != null) {
                handle[0] = x;
            }
        });
        return rec;
    }

    private static Rec run(SqlRunner runner, GdalSetup setup, ExportRequest r) throws Exception {
        final Rec rec = start(runner, setup, r, null);
        waitFor(() -> rec.outcome != null, 30000);
        return rec;
    }

    private static String say(Rec r) {
        return r.outcome == null ? String.valueOf(r.lines) : r.outcome.getMessage();
    }

    private static int workDirs() {
        String[] n = new File(System.getProperty("java.io.tmpdir")).list((d, name) -> name.startsWith("oradev-export-"));
        return n == null ? 0 : n.length;
    }

    private static void testExport(File home) throws Exception {
        System.out.println("Export");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "export11"));
        File log = new File(home, "aufrufe11.log");
        GdalSetup setup = fakeSetup(home, log);
        File dir = new File(home, "aus");
        dir.mkdir();
        int before = workDirs();

        // Tabelle nach GeoJSON, ohne GDAL
        File gj = new File(dir, "kanten.geojson");
        Rec a = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM NETWORK_EDGES gen_25")).format(ExportFormat.GEOJSON).file(gj));
        check("Tabelle nach GeoJSON, ohne GDAL: " + say(a), a.outcome != null && a.outcome.isOk() && a.outcome.getRows() == 25
                && a.outcome.getMessage().startsWith("25 Objekte nach kanten.geojson geschrieben (GeoJSON, EPSG:4326)")
                && a.outcome.getMessage().contains("1 Spalte geht nicht mit") == false && a.outcome.getFiles().equals(Collections.singletonList(gj))
                && a.steps.size() == 1 && db.commits == 0);
        final List<Map<String, Object>> props = new ArrayList<Map<String, Object>>();
        final List<GeoShape> shapes = new ArrayList<GeoShape>();
        GeoJsonReader.Header h = GeoJsonReader.read(gj, (p, g) -> {
            props.add(p);
            shapes.add(GeoShape.of(g, false));
            return true;
        });
        check("Die Datei: 25 Objekte in WGS 84, alle Spalten als Felder, die Linien Punkt für Punkt", h.getFeatures() == 25 && h.getEpsg() == 4326
                && props.get(0).keySet().toString().equals("[ID, STREET_NAME, LENGTH_METERS, ANGELEGT, BEMERKUNG]")
                && ((Number) props.get(0).get("ID")).intValue() == 1 && "Strandallee".equals(props.get(0).get("STREET_NAME"))
                && ((Number) props.get(0).get("LENGTH_METERS")).doubleValue() == 19.7 && "2026-07-02".equals(props.get(0).get("ANGELEGT"))
                && shapes.get(0).getGtype() == 2002 && shapes.get(0).getOrdinates()[0] == 10.804 && shapes.get(24).getOrdinates().length == 6);
        check("Der Lauf hat die Abfrage gezeigt und gesagt, was er gefunden hat", a.lines.get(0).equals("SELECT * FROM NETWORK_EDGES gen_25")
                && a.lines.toString().contains("25 Zeilen gelesen, Geometrie aus GEOMETRY: Linie, SRID 8307"));

        // Abfrage nach GeoPackage über GDAL
        File gpkg = new File(dir, "utm.gpkg");
        Rec b = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM wege_utm gen_12;")).file(gpkg));
        String gt = gpkg.isFile() ? text(gpkg) : "";
        check("Abfrage nach GeoPackage: " + say(b), b.outcome.isOk() && b.outcome.getRows() == 12 && b.steps.size() == 2
                && b.outcome.getMessage().startsWith("12 Objekte nach utm.gpkg geschrieben (GeoPackage, EPSG:25832)"));
        check("GDAL bekam die Zwischendatei, das System der Daten und den Namen der Ebene", gt.startsWith("FAKE GPKG\nfeatures=12\n")
                && gt.contains("-a_srs EPSG:25832") && gt.contains("-nln utm") && gt.contains("\"name\": \"urn:ogc:def:crs:EPSG::25832\"")
                && !gt.contains("-nlt"));
        File wgs = new File(dir, "utm_wgs.gpkg");
        Rec c = run(runner, setup, new ExportRequest().source(ExportSource.table("WEGE_UTM", "")).file(wgs).targetEpsg(4326));
        check("Mit Ziel-EPSG rechnet GDAL um: " + say(c), c.outcome.isOk() && text(wgs).contains("-s_srs EPSG:25832 -t_srs EPSG:4326")
                && c.outcome.getMessage().contains("EPSG:4326"));

        // Shapefile
        File shp = new File(dir, "flaechen.shp");
        Rec d = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM FLAECHEN gen_6")).format(ExportFormat.SHP).file(shp));
        String st = shp.isFile() ? text(shp) : "";
        check("Shapefile: " + say(d), d.outcome.isOk() && d.outcome.getFiles().size() == 5 && new File(dir, "flaechen.dbf").isFile()
                && new File(dir, "flaechen.shx").isFile() && new File(dir, "flaechen.prj").isFile() && new File(dir, "flaechen.cpg").isFile()
                && d.outcome.getMessage().contains("Dateien: flaechen.cpg, flaechen.dbf, flaechen.prj, flaechen.shp, flaechen.shx"));
        check("Die Feldnamen hat das Programm gekürzt; GDAL musste nichts mehr kürzen", st.contains("\"STREET_NAM\": \"Strandallee\"")
                && st.contains("\"LENGTH_MET\": ") && !d.lines.toString().contains("Warning 6")
                && d.lines.toString().contains("Gekürzte Feldnamen: STREET_NAME → STREET_NAM, LENGTH_METERS → LENGTH_MET")
                && st.contains("-lco ENCODING=UTF-8") && st.contains("[ [ 10.863, 54.003 ], [ 10.863, 54.007 ]"));
        File mixed = new File(dir, "gemischt.shp");
        int callsBefore = text(log).split("ogr2ogr").length;
        Rec e = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM GEMISCHT gen_6")).format(ExportFormat.SHP).file(mixed));
        check("Punkte und Linien in ein Shapefile: Das Programm lehnt ab, bevor GDAL scheitert: " + say(e), !e.outcome.isOk()
                && e.outcome.getMessage().startsWith("Ein Shapefile fasst nur eine Sorte von Geometrien; gefunden: Punkt und Linie")
                && !mixed.exists() && text(log).split("ogr2ogr").length == callsBefore);
        File mp = new File(dir, "mehrpunkt.shp");
        Rec f = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM MEHRPUNKT gen_4")).format(ExportFormat.SHP).file(mp));
        check("Punkte und Mehrfachpunkte: gehen als Mehrfachpunkte in ein Shapefile", f.outcome.isOk() && text(mp).contains("-nlt MULTIPOINT"));

        // GPX und KML
        File gpx = new File(dir, "knoten.gpx");
        Rec g = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM NODES_OHNE gen_6")).format(ExportFormat.GPX).file(gpx));
        String gx = gpx.isFile() ? text(gpx) : "";
        check("GPX aus Punkten: " + say(g), g.outcome.isOk() && g.outcome.getRows() == 3 && gx.contains("features=3") && gx.contains("-nlt POINT")
                && gx.contains("-dsco GPX_USE_EXTENSIONS=YES") && !gx.contains("-t_srs") && gx.contains("-a_srs EPSG:4326")
                && g.outcome.getMessage().contains("3 Zeilen ohne Geometrie ausgelassen") && !gx.contains("\"geometry\": null"));
        File peaks = new File(dir, "gipfel.gpx");
        Rec gz = run(runner, setup, new ExportRequest().source(ExportSource.query("SELECT * FROM hoehen gen_4")).format(ExportFormat.GPX)
                .file(peaks));
        check("Punkte und Linien zusammen nach GPX: abgelehnt, mit Ausweg: " + say(gz), !gz.outcome.isOk()
                && gz.outcome.getMessage().contains("GPX hält Punkte und Linien getrennt") && !peaks.exists());
        List<Cell[]> tops = new ArrayList<Cell[]>();
        tops.add(row("1", "Turm", null, geo(FakeDb.sdo(3001, 8307, new double[] {10.5, 54.25, 42.5}, null, null))));
        tops.add(row("2", "Strand", null, geo(FakeDb.sdo(2001, 8307, new double[] {10.6, 54.2}, null, null))));
        Rec gh = run(null, setup, new ExportRequest().source(ExportSource.memory(ResultCursor.memory(new Object(), COLS, tops), null, "x"))
                .format(ExportFormat.GPX).file(peaks));
        String pt = peaks.isFile() ? text(peaks) : "";
        check("GPX nimmt die Höhe eines Wegpunkts aus dem Feld „ele“: Das Programm trägt sie dort ein: " + say(gh), gh.outcome.isOk() && pt.contains("\"SEIT\": null, \"ele\": 42.5 }")
                && pt.contains("\"NAME\": \"Strand\", \"SEIT\": null, \"ele\": null }") && pt.contains("-nlt POINT -dim XYZ"));
        File track = new File(dir, "wege.gpx");
        Rec g2 = run(runner, setup, new ExportRequest().source(ExportSource.table("WEGE_UTM", "")).format(ExportFormat.GPX).file(track));
        check("GPX aus Linien in UTM: als Linien, nach WGS 84 umgerechnet", g2.outcome.isOk() && text(track).contains("-nlt LINESTRING")
                && text(track).contains("-s_srs EPSG:25832 -t_srs EPSG:4326") && g2.outcome.getMessage().contains("(GPX, EPSG:4326)"));
        Rec g3 = run(runner, setup, new ExportRequest().source(ExportSource.table("FLAECHEN", "")).format(ExportFormat.GPX)
                .file(new File(dir, "flaechen.gpx")));
        check("GPX aus Flächen geht nicht; die Meldung nennt den Ausweg", !g3.outcome.isOk() && g3.outcome.getMessage().contains("GPX kennt nur "
                + "einzelne Punkte und Linien; gefunden: Fläche. KML oder GeoPackage wählen") && !new File(dir, "flaechen.gpx").exists());
        File kml = new File(dir, "wege.kml");
        Rec k = run(runner, setup, new ExportRequest().source(ExportSource.table("WEGE_UTM", "")).format(ExportFormat.KML).file(kml));
        Rec k2 = run(runner, setup, new ExportRequest().source(ExportSource.table("PUNKTE_LOKAL", "")).format(ExportFormat.KML)
                .file(new File(dir, "lokal.kml")));
        check("KML: nach WGS 84 umgerechnet; ohne SRID geht das nicht", k.outcome.isOk() && text(kml).contains("-t_srs EPSG:4326")
                && !k2.outcome.isOk() && k2.outcome.getMessage().contains("tragen kein SRID") && k2.outcome.getMessage().contains("KML verlangt WGS 84"));

        // Höhen, fehlende Geometrien, verschiedene SRID
        File z = new File(dir, "hoehen.geojson");
        Rec hz = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM HOEHEN gen_4")).format(ExportFormat.GEOJSON).file(z));
        String zt = z.isFile() ? text(z) : "";
        check("Höhen kommen aus der Datenbank bis in die Datei: " + say(hz), hz.outcome.isOk() && hz.outcome.getMessage().contains("mit Höhen")
                && zt.contains("\"coordinates\": [ [ 600100, 5980050, 11 ], [ 600140, 5980070, 12.5 ] ]")
                && zt.contains("{ \"type\": \"Point\", \"coordinates\": [ 600200, 5980100, 14.5 ] }"));
        File zc = new File(dir, "hoehen.csv");
        Rec hc = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM HOEHEN gen_2")).format(ExportFormat.CSV).file(zc));
        check("  … und als WKT in die CSV", hc.outcome.isOk() && text(zc).contains("\"LINESTRING Z (600100 5980050 11, 600140 5980070 12.5)\"")
                && text(zc).contains(";POINT Z (600200 5980100 14.5)") && !hc.outcome.getMessage().contains("EPSG"));
        File on = new File(dir, "ohne.geojson");
        Rec o = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM KANTEN_OHNE gen_4")).format(ExportFormat.GEOJSON).file(on));
        check("Zeilen ohne Geometrie bleiben in der Datei, mit Geometrie null: " + say(o), o.outcome.isOk() && o.outcome.getRows() == 4
                && o.outcome.getMessage().contains("2 ohne Geometrie") && text(on).split("\"geometry\": null").length == 3);
        Rec two = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM ZWEISRID_NODES gen_4")).format(ExportFormat.GEOJSON)
                .file(new File(dir, "zwei.geojson")));
        check("Verschiedene SRID in einer Quelle: keine Datei, mit Begründung", !two.outcome.isOk() && two.outcome.getMessage().contains(
                "verschiedene SRID (8307 und 25832)") && !new File(dir, "zwei.geojson").exists());
        File lokal = new File(dir, "lokal.geojson");
        Rec lo = run(runner, null, new ExportRequest().source(ExportSource.table("PUNKTE_LOKAL", "")).format(ExportFormat.GEOJSON).file(lokal));
        check("Ohne SRID: Die Datei entsteht ohne Koordinatensystem", lo.outcome.isOk() && !text(lokal).contains("\"crs\"")
                && lo.outcome.getMessage().startsWith("3 Objekte nach lokal.geojson geschrieben (GeoJSON)"));

        // was schiefgehen kann
        Rec bad = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM fehler")).format(ExportFormat.GEOJSON)
                .file(new File(dir, "fehler.geojson")));
        Rec none = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM NETWORK_EDGES gen_0")).format(ExportFormat.GEOJSON)
                .file(new File(dir, "leer.geojson")));
        Rec col = run(runner, null, new ExportRequest().source(ExportSource.table("NETWORK_EDGES", "")).format(ExportFormat.GEOJSON)
                .file(new File(dir, "spalte.geojson")).geometryColumn("shape"));
        check("Fehler der Abfrage, keine Zeilen, falsche Geometriespalte: jeweils keine Datei und ein klarer Grund", !bad.outcome.isOk()
                && bad.outcome.getMessage().startsWith("Lesen gescheitert: ORA-00942") && !none.outcome.isOk()
                && none.outcome.getMessage().contains("liefert keine Zeilen") && !col.outcome.isOk()
                && col.outcome.getMessage().contains("SHAPE gibt es in der Quelle nicht; vorhanden: GEOMETRY")
                && !new File(dir, "fehler.geojson").exists() && !new File(dir, "leer.geojson").exists() && !new File(dir, "spalte.geojson").exists());
        List<ResultCursor.Column> plainCols = Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC));
        List<Cell[]> plainRows = new ArrayList<Cell[]>();
        plainRows.add(new Cell[] {new Cell("1", Cell.Kind.NUMBER)});
        Rec plain = run(null, null, new ExportRequest().source(ExportSource.memory(ResultCursor.memory(new Object(), plainCols, plainRows), null,
                "x")).format(ExportFormat.GEOJSON).file(new File(dir, "ohnegeo.geojson")));
        check("Eine Quelle ohne Geometriespalte wird abgelehnt", !plain.outcome.isOk() && plain.outcome.getMessage().contains("keine Spalte vom Typ "
                + "SDO_GEOMETRY"));

        // eine vorhandene Datei: bleibt bei Fehler und Abbruch, wird bei Erfolg ersetzt
        File keep = new File(dir, "kaputt.gpkg");
        Files.write(keep.toPath(), "alt".getBytes(StandardCharsets.UTF_8));
        Rec ko = run(runner, setup, new ExportRequest().source(ExportSource.table("NETWORK_EDGES", "")).file(keep));
        check("Scheitert GDAL, bleibt die vorhandene Datei, wie sie war: " + say(ko), !ko.outcome.isOk() && text(keep).equals("alt")
                && ko.outcome.getMessage().startsWith("GDAL konnte die Datei nicht schreiben: ") && ko.outcome.getMessage().contains("disk I/O error"));
        File slow = new File(dir, "langsam.gpkg");
        Files.write(slow.toPath(), "alt".getBytes(StandardCharsets.UTF_8));
        final VectorExport[] handle = new VectorExport[1];
        final Rec sl = start(runner, setup, new ExportRequest().source(ExportSource.table("NETWORK_EDGES", "")).file(slow), handle);
        waitFor(() -> sl.steps.size() == 2, 10000);
        Thread.sleep(800);
        long t0 = System.currentTimeMillis();
        ui(() -> handle[0].cancel());
        waitFor(() -> sl.outcome != null, 10000);
        check("Abbrechen, während GDAL wandelt: sofort Schluss, die vorhandene Datei bleibt", sl.outcome != null && sl.outcome.isCancelled()
                && sl.outcome.getMessage().equals("Abgebrochen") && System.currentTimeMillis() - t0 < 6000 && text(slow).equals("alt"));
        File cut = new File(dir, "abbruch.geojson");
        db.rowMillis = 4;
        final VectorExport[] h2 = new VectorExport[1];
        final Rec rd = start(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM NETWORK_EDGES gen_5000")).format(ExportFormat.GEOJSON)
                .file(cut), h2);
        Thread.sleep(400);
        ui(() -> h2[0].cancel());
        waitFor(() -> rd.outcome != null, 10000);
        db.rowMillis = 0;
        check("Abbrechen mitten im Lesen: keine halbe Datei", rd.outcome != null && rd.outcome.isCancelled() && !cut.exists());
        File again = new File(dir, "kanten.geojson");
        Rec re = run(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM NETWORK_EDGES gen_2")).format(ExportFormat.GEOJSON).file(again));
        check("Gelingt der Export, ersetzt er die vorhandene Datei", re.outcome.isOk() && text(again).split("\"type\": \"Feature\"").length == 3);

        // aus dem Speicher
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 1; i <= 6; i++) {
            rows.add(row(String.valueOf(i), "Ort " + i, "2026-12-0" + i + " 10:00:00", geo(FakeDb.sdo(2001, 25832, new double[] {600000 + i, 5980000},
                    null, null))));
        }
        ResultCursor cur = ResultCursor.memory(new Object(), COLS, rows);
        File sel = new File(dir, "auswahl.gpkg");
        Rec m = run(null, setup, new ExportRequest().source(ExportSource.memory(cur, new int[] {1, 3}, "SQL 2")).file(sel));
        String mt = sel.isFile() ? text(sel) : "";
        check("Auswahl aus dem Speicher nach GeoPackage, ohne Verbindung: " + say(m), m.outcome.isOk() && m.outcome.getRows() == 2
                && mt.contains("features=2") && mt.contains("\"NAME\": \"Ort 2\"") && mt.contains("\"NAME\": \"Ort 4\"") && !mt.contains("Ort 3")
                && mt.contains("\"SEIT\": \"2026-12-02T10:00:00\"") && m.steps.get(0).startsWith("1/2 2 ausgewählte Zeilen aus dem Speicher"));
        check("Kein Arbeitsordner bleibt zurück, nichts wurde festgeschrieben", workDirs() == before && db.commits == 0 && db.rollbacks == 0);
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

    /** Der Export ist das Erste, was jemand nach dem Start öffnet: GDAL sucht der Bereich dann selbst. */
    private static void testGdalSearch(File home) throws Exception {
        System.out.println("GDAL suchen");
        File log = new File(home, "suche.log");
        final GdalSetup setup = freshSetup(home, log);
        ExportRequest r = new ExportRequest().source(ExportSource.table("NETWORK_EDGES", "")).format(ExportFormat.GPKG).file(new File(home, "neu.gpkg"));
        check("Vor der Suche heißt es nicht, GDAL fehle", ExportPlan.build(r, null, setup, true).getBlocker().equals("Suche GDAL …"));
        final FakeDb db = new FakeDb();
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw11s.properties")), new ProfileStore(new File(home, "mw11s-conn.properties")),
                    new MemoryPasswordVault(), new ConnectionManager((url, props) -> db.connection()),
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getVectorView().setSetup(setup);
            w[0].getRasterView().setSetup(setup);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1500, 950));
            w[0].show();
        });
        check("Beim Start sucht noch niemand", !setup.isScanned());
        final ExportPanel x = w[0].getVectorView().getExportPanel();
        ui(() -> {
            w[0].openVectorExport(null, null, false);
            x.setKind(ExportSource.Kind.QUERY);
            x.setFormat(ExportFormat.GPKG);
            x.setFile(new File(home, "neu.gpkg"));
        });
        check("Der Export sucht GDAL selbst und plant danach mit ihm: " + x.getHintText(), waitFor(() -> setup.isScanned()
                && x.getPlan().getConverter() != null, 15000) && !x.getHintText().contains("keine Installation"));
        ui(() -> w[0].getFrame().dispose());
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw11-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        final GdalSetup setup = fakeSetup(home, null);
        final File dir = new File(home, "fenster");
        dir.mkdir();
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw11.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getVectorView().setSetup(setup);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final VectorView v = w[0].getVectorView();
        final ExportPanel x = v.getExportPanel();
        final ResultGrid grid = w[0].getSheets().getResultView();
        final MapModel model = w[0].getMapView().getModel();
        check("Der Befehl „Als Vektordatei exportieren …“ steht im Menü Vektor", w[0].getBefehle().finde("vector.export") != null);
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM wege_utm;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Eine Abfrage mit Geometrie läuft; die Fußzeile bekommt den Knopf „Export“", waitFor(() -> grid.getResult() != null
                && grid.getResult().getRowCount() == 8, 6000) && w[0].getMapLink().getExportButton(grid) != null
                && w[0].getMapLink().getExportButton(grid).isVisible());
        final ResultCursor result = grid.getResult();
        final FButton export = w[0].getMapLink().getExportButton(grid);
        ui(() -> export.doClick());
        check("Der Knopf öffnet den Abschnitt „Export“ mit der Abfrage des Ergebnisses als Quelle", waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_VECTOR)
                && v.getPills().getSelected() == VectorView.PILL_EXPORT, 6000) && x.getRequest().getSource().getKind() == ExportSource.Kind.QUERY
                && x.getRequest().getSource().sql().equals("SELECT * FROM wege_utm") && x.getSubjectText().contains("SELECT * FROM wege_utm")
                && x.getHintText().equals("Zieldatei wählen") && !x.getRunButton().isEnabled());
        final File gpkg = new File(dir, "wege");
        ui(() -> x.setFile(gpkg));
        check("Mit Zieldatei ist der Plan lauffähig; er nennt die Felder und beide Schritte", x.getRunButton().isEnabled()
                && x.getFileText().endsWith("wege.gpkg") && x.getPreviewText().contains("-- Felder: ID, STREET_NAME, LENGTH_METERS, ANGELEGT, BEMERKUNG")
                && x.getPreviewText().contains("-- Schritt 1 (SQL): Über die offene Sitzung lesen (alle Zeilen)")
                && x.getPreviewText().contains("-- Schritt 2 (GDAL): Nach GeoPackage wandeln"));
        shot(w[0].getFrame().getRootPane(), "export_plan");
        ui(() -> x.getRunButton().doClick());
        check("Exportieren schreibt die Datei und meldet es", waitFor(() -> !x.isBusy() && x.getLast() != null, 15000) && x.getLast().isOk()
                && new File(dir, "wege.gpkg").isFile() && x.getHintText().startsWith("8 Objekte nach wege.gpkg geschrieben (GeoPackage, EPSG:25832)")
                && w[0].getStatusBar().getMessage().startsWith("Export: 8 Objekte nach wege.gpkg") && db.commits == 0);
        check("Der Verlauf hat den Lauf mit Abfrage und GDAL-Aufruf", v.getLog().getText().contains("Export: Abfrage → ")
                && v.getLog().getText().contains("SELECT * FROM wege_utm") && v.getLog().getText().contains("ogr2ogr -f GPKG"));
        ui(() -> x.setFormat(ExportFormat.SHP));
        check("Ein anderes Format wechselt die Endung der Datei und den Plan", x.getFileText().endsWith("wege.shp")
                && x.getPreviewText().contains("Gekürzte Feldnamen: STREET_NAME → STREET_NAM"));

        // nur die Auswahl, aus dem Speicher
        check("Das Ergebnis bleibt in der Ergebnisfläche stehen, auch wenn die Ansicht Vektor vor dem Worksheet liegt",
                grid.getResult() == result && grid.getTable().getRowCount() == 8);
        ui(() -> {
            grid.getTable().setRowSelectionInterval(2, 4);
            x.setFormat(ExportFormat.GEOJSON);
            x.setKind(ExportSource.Kind.MEMORY);
            x.setOnlySelection(true);
            x.setFile(new File(dir, "auswahl"));
        });
        check("Geladene Zeilen, nur die Auswahl: Der Plan zählt drei, die Notiz nennt Ergebnis und Auswahl: " + x.getSubjectText(),
                x.getPlan().isRunnable() && x.getPlan().getSteps().get(0).getTitle().startsWith("3 ausgewählte Zeilen aus dem Speicher")
                && x.getSubjectText().contains("8 Zeilen geladen, 3 ausgewählt") && !x.getSheetButton().isVisible());
        ui(() -> x.getRunButton().doClick());
        final File sel = new File(dir, "auswahl.geojson");
        check("  … und genau diese drei stehen in der Datei, ohne GDAL", waitFor(() -> !x.isBusy() && x.getLast() != null && sel.isFile(), 10000)
                && text(sel).split("\"type\": \"Feature\"").length == 4 && text(sel).contains("\"ID\": 3,") && text(sel).contains("\"ID\": 5,")
                && !text(sel).contains("\"ID\": 6,"));

        // Kartenebene
        final MapLayer[] layer = new MapLayer[1];
        ui(() -> layer[0] = w[0].getMapLink().show(result, "SQL 1"));
        final List<String> labels = new ArrayList<String>();
        ui(() -> {
            for (Object[] a : w[0].getMapView().getLayerList().layerActions(layer[0])) {
                labels.add(a == null ? "-" : (String) a[0]);
            }
        });
        check("Das Menü einer Kartenebene (seit Phase 23 mit „Farbe nach Spalte“): " + labels, labels.equals(Arrays.asList(
                "Auf die Ebene zoomen", "Ebene exportieren …", "-", "● Einfarbig", "○ Farbe nach ID", "○ Farbe nach LENGTH_METERS", "-",
                "Entfernen")));
        ui(() -> {
            x.setKind(ExportSource.Kind.TABLE);
            for (Object[] a : w[0].getMapView().getLayerList().layerActions(layer[0])) {
                if (a != null && "Ebene exportieren …".equals(a[0])) {
                    ((Runnable) a[1]).run();
                }
            }
        });
        check("„Ebene exportieren …“ übergibt die Zeilen der Ebene: Quelle „Geladene Zeilen“, alle acht", x.getRequest().getSource().getKind()
                == ExportSource.Kind.MEMORY && x.getRequest().getSource().getRows().size() == 8 && !x.getRequest().getSource().isSelection()
                && x.getSubjectText().startsWith("SQL 1: 8 Zeilen geladen") && v.getPills().getSelected() == VectorView.PILL_EXPORT);

        // Tabelle
        ui(() -> {
            x.setKind(ExportSource.Kind.TABLE);
            x.selectTable("ORTE_ALT");
            x.setWhere("einwohner > 1000");
            x.setFormat(ExportFormat.KML);
            x.setFile(new File(dir, "orte"));
        });
        check("Quelle Tabelle: Die Liste kennt die Tabellen mit Geometrie; die Felder kommen aus dem Katalog", waitFor(() -> !x.isProbing(), 6000)
                && x.getTableBox().getItemCount() == 2 && x.getPlan().isRunnable() && x.getPlan().getFields().equals(Arrays.asList("ID", "NAME",
                "EINWOHNER")) && x.getPreviewText().contains("SELECT * FROM ORTE_ALT\n WHERE einwohner > 1000;")
                && x.getPreviewText().contains("-f KML"));
        final int sheets = w[0].getSheets().getWorksheets().size();
        ui(() -> x.getSheetButton().doClick());
        check("„Abfrage ins Worksheet“ legt das SELECT ab und führt es nicht aus", w[0].getSheets().getWorksheets().size() == sheets + 1
                && w[0].getSheets().getActive().getEditor().getText().equals("SELECT * FROM ORTE_ALT\n WHERE einwohner > 1000;\n"));
        ui(() -> {
            w[0].getBefehle().finde("view.vector").ausfuehren();
            v.selectPill(VectorView.PILL_EXPORT);
            x.getRunButton().doClick();
        });
        final File kml = new File(dir, "orte.kml");
        check("Tabelle nach KML: Die Datei entsteht, GDAL hat nach WGS 84 gerechnet oder die Daten lagen schon so", waitFor(() -> !x.isBusy()
                && kml.isFile(), 15000) && text(kml).startsWith("FAKE KML\nfeatures=8") && text(kml).contains("WHERE") == false
                && x.getHintText().contains("(KML, EPSG:4326)"));
        ui(() -> x.setEpsg("25832"));
        ui(() -> x.setFormat(ExportFormat.CSV));
        check("CSV und ein Ziel-EPSG: Der Abschnitt sagt, warum das nicht geht", !x.getRunButton().isEnabled()
                && x.getHintText().contains("rechnet dabei nicht um"));
        ui(() -> {
            x.setEpsg("");
            x.setFormat(ExportFormat.GPKG);
            v.selectPill(VectorView.PILL_EXPORT);
        });
        shot(w[0].getFrame().getRootPane(), "export_fertig");
        ui(() -> v.setSetup(null));
        check("Ohne GDAL bleibt GeoJSON; GeoPackage wird mit Begründung gesperrt", x.getHintText().contains("Ohne GDAL gehen GeoJSON und CSV")
                && !x.getRunButton().isEnabled());
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
