package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.Settings;
import com.dan.oradev.vector.ExportFormat;
import com.dan.oradev.vector.ExportPlan;
import com.dan.oradev.vector.ExportRequest;
import com.dan.oradev.vector.ExportSource;
import com.dan.oradev.vector.GeoJsonReader;
import com.dan.oradev.vector.GeoShape;
import com.dan.oradev.vector.VectorExport;
import com.dan.oradev.vector.VectorField;
import com.dan.oradev.vector.VectorFile;
import com.dan.oradev.vector.VectorGdal;
import com.dan.oradev.vector.VectorImport;
import com.dan.oradev.vector.VectorLayer;
import com.dan.oradev.vector.VectorPlan;
import com.dan.oradev.vector.VectorRequest;
import com.dan.oradev.vector.VectorSql;
import com.dan.oradev.vector.VectorTarget;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 11 gegen das echte GDAL und die echte Datenbank dieses
 * Rechners: Kommt, was exportiert wird, richtig in den Dateien an?
 *
 * <p>Teil 1 braucht keine Datenbank: Bekannte Objekte gehen aus dem Speicher
 * in jedes Format; GDAL liest die Dateien zurück, und das Programm vergleicht
 * Anzahl, Koordinatensystem, Felder, Werte und Koordinaten.</p>
 *
 * <p>Teil 2 fragt, ob er schreiben darf. Er legt zwei Tabellen an, deren
 * Namen mit {@code ORADEV_P11_} beginnen, lädt die bekannten Objekte hinein,
 * ohne festzuschreiben, exportiert aus Tabelle und Abfrage und vergleicht
 * wieder. Am Ende nimmt er alles zurück und räumt ab. Dass danach keine Zeile
 * mehr da ist, zeigt zugleich: Der Export hat nichts festgeschrieben.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils; ohne Angabe
 * fragt der Lauf, sobald es mehrere gibt.</p>
 */
public final class Phase11Check {

    private static final String T_ORTE = "ORADEV_P11_ORTE";
    private static final String T_HOEHEN = "ORADEV_P11_HOEHEN";
    private static final String[] TABLES = {T_ORTE, T_HOEHEN};
    /** Lübeck (EPSG:25832 610000.5 / 5970000.25) in Länge und Breite, wie Oracle es im Prüflauf der Phase 10 umgerechnet hat. */
    private static final double LON = 10.6728647310462;
    private static final double LAT = 53.8668108394374;

    private static int passed;
    private static int failed;

    private Phase11Check() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
    }

    private interface Cond {
        boolean ok();
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }

    /** Die Orte der Prüfdatei, in EPSG:25832. */
    private static final String ORTE = "{\n\"type\": \"FeatureCollection\",\n\"name\": \"orte\",\n"
            + "\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n\"features\": [\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Lübeck\", \"einwohner\": 217000, \"flaeche\": 214.19, \"seit\": \"1143-01-01\", \"aktiv\": true }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 610000.5, 5970000.25 ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Niendorf \\\"Hafen\\\"\", \"einwohner\": 1500, \"flaeche\": 3.0, \"seit\": \"1385-06-24\", \"aktiv\": false }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 625000.0, 5990000.0 ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Ohne Ort\", \"einwohner\": null, \"flaeche\": null, \"seit\": null, \"aktiv\": null }, \"geometry\": null },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Travemünde\", \"einwohner\": 13500, \"flaeche\": 41.3, \"seit\": \"1987-07-04\", \"aktiv\": true }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 622000.125, 5980000.5 ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Zwei Orte\", \"einwohner\": 12, \"flaeche\": 0.5, \"seit\": \"2001-02-03\", \"aktiv\": true }, "
            + "\"geometry\": { \"type\": \"MultiPoint\", \"coordinates\": [ [ 611000.0, 5971000.0 ], [ 612000.0, 5972000.0 ] ] } }\n]\n}\n";

    /**
     * Flächen in Länge/Breite mit Höhen: der erste Ring läuft falsch herum
     * (im Uhrzeigersinn), die zweite Fläche hat ein Loch, die dritte ist eine
     * Mehrfachfläche.
     */
    private static final String FLAECHEN = "{\n\"type\": \"FeatureCollection\",\n\"name\": \"flaechen\",\n\"features\": [\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Wald\", \"ha\": 12.5 }, \"geometry\": { \"type\": \"Polygon\", \"coordinates\": "
            + "[ [ [ 10.6, 53.9, 4.0 ], [ 10.6, 54.0, 5.0 ], [ 10.7, 54.0, 6.0 ], [ 10.7, 53.9, 7.0 ], [ 10.6, 53.9, 4.0 ] ] ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"See\", \"ha\": 3.25 }, \"geometry\": { \"type\": \"Polygon\", \"coordinates\": "
            + "[ [ [ 10.8, 53.9, 0.0 ], [ 10.9, 53.9, 0.0 ], [ 10.9, 54.0, 0.0 ], [ 10.8, 54.0, 0.0 ], [ 10.8, 53.9, 0.0 ] ], "
            + "[ [ 10.82, 53.92, 0.0 ], [ 10.82, 53.94, 0.0 ], [ 10.84, 53.94, 0.0 ], [ 10.84, 53.92, 0.0 ], [ 10.82, 53.92, 0.0 ] ] ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Inseln\", \"ha\": null }, \"geometry\": { \"type\": \"MultiPolygon\", \"coordinates\": "
            + "[ [ [ [ 10.6, 54.05, 1.0 ], [ 10.65, 54.05, 1.0 ], [ 10.65, 54.1, 1.0 ], [ 10.6, 54.05, 1.0 ] ] ], "
            + "[ [ [ 10.7, 54.05, 1.0 ], [ 10.75, 54.05, 1.0 ], [ 10.75, 54.1, 1.0 ], [ 10.7, 54.05, 1.0 ] ] ] ] } }\n]\n}\n";

    private static double num(String s) {
        try {
            return Double.parseDouble(s == null ? "" : s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }


    /** Drei Gipfel mit Höhe und ein Weg, in EPSG:25832: für GPX. */
    private static final String GIPFEL = "{\n\"type\": \"FeatureCollection\",\n\"name\": \"gipfel\",\n"
            + "\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n\"features\": [\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Lübecker Höhe\", \"nr\": 1 }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 610000.5, 5970000.25, 12.5 ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Düne\", \"nr\": 2 }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 625000.0, 5990000.0, 7.0 ] } },\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Steilufer\", \"nr\": 3 }, "
            + "\"geometry\": { \"type\": \"Point\", \"coordinates\": [ 622000.125, 5980000.5, 21.75 ] } }\n]\n}\n";

    private static final String WEG = "{\n\"type\": \"FeatureCollection\",\n\"name\": \"weg\",\n"
            + "\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::25832\" } },\n\"features\": [\n"
            + "{ \"type\": \"Feature\", \"properties\": { \"name\": \"Uferweg\" }, "
            + "\"geometry\": { \"type\": \"LineString\", \"coordinates\": [ [ 610000.5, 5970000.25 ], [ 611000.0, 5971000.0 ], [ 612000.0, 5971500.0 ] ] } }\n]\n}\n";

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("oradev-check11").toFile();
        File orte = new File(dir, "orte.geojson");
        File flaechen = new File(dir, "flaechen.geojson");
        File gipfel = new File(dir, "gipfel.geojson");
        File weg = new File(dir, "weg.geojson");
        Files.write(orte.toPath(), ORTE.getBytes(StandardCharsets.UTF_8));
        Files.write(flaechen.toPath(), FLAECHEN.getBytes(StandardCharsets.UTF_8));
        Files.write(gipfel.toPath(), GIPFEL.getBytes(StandardCharsets.UTF_8));
        Files.write(weg.toPath(), WEG.getBytes(StandardCharsets.UTF_8));
        File out = new File(dir, "aus");
        out.mkdir();

        GdalSetup setup = new GdalSetup(new Settings());
        setup.scan();
        files(setup, out, orte, flaechen, gipfel, weg);

        char[][] password = new char[1][];
        ConnectionProfile[] profile = new ConnectionProfile[1];
        OraSession session = connect(args, password, profile);
        if (password[0] != null) {
            // der Export braucht kein Passwort
            Arrays.fill(password[0], '\0');
        }
        if (session == null) {
            note("Ohne Datenbank: Die Prüfungen des Exports aus Tabelle und Abfrage entfallen");
        } else {
            SqlRunner runner = new SqlRunner(session);
            try {
                if (mayWrite()) {
                    database(runner, setup, out, orte, flaechen);
                } else {
                    note("Schreibender Teil abgelehnt: Der Export aus Tabelle und Abfrage bleibt ungeprüft");
                }
            } finally {
                runner.shutdown();
            }
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Export und Zurücklesen

    private static final class Out implements VectorExport.Listener {
        final List<String> lines = new ArrayList<String>();
        VectorExport.Outcome outcome;

        @Override
        public void step(int index, int total, String title) { }

        @Override
        public void line(String text, boolean error) {
            lines.add(text);
            if (error) {
                System.out.println("        " + text);
            }
        }

        @Override
        public void progress(int percent) { }

        @Override
        public void finished(VectorExport.Outcome o) {
            outcome = o;
        }
    }

    private static Out export(final SqlRunner runner, final GdalSetup setup, final ExportRequest r) throws Exception {
        final Out rec = new Out();
        SwingUtilities.invokeAndWait(() -> {
            ExportPlan plan = ExportPlan.build(r, null, setup, runner != null);
            VectorExport.start(() -> runner, setup, r, plan, rec);
        });
        waitFor(() -> rec.outcome != null, 300000);
        return rec;
    }

    private static String tell(Out r) {
        return r.outcome == null ? String.valueOf(r.lines) : r.outcome.getMessage();
    }

    private static boolean fine(Out r) {
        return r.outcome != null && r.outcome.isOk();
    }

    /** Was eine Datei enthält, gelesen mit dem Leser des Programms. */
    private static final class Back {
        VectorFile info;
        VectorLayer layer;
        int epsg;
        String problem;
        final List<Map<String, Object>> props = new ArrayList<Map<String, Object>>();
        final List<GeoShape> shapes = new ArrayList<GeoShape>();

        /** Ob irgendein Feld des Objekts diesen Wert trägt: KML und GPX benennen Felder um. */
        boolean has(int index, String value) {
            return index < props.size() && props.get(index).values().toString().contains(value);
        }

        Object value(int index, String field) {
            if (index >= props.size()) {
                return null;
            }
            for (Map.Entry<String, Object> e : props.get(index).entrySet()) {
                if (e.getKey().equalsIgnoreCase(field)) {
                    return e.getValue();
                }
            }
            return null;
        }

        double number(int index, String field) {
            Object v = value(index, field);
            return v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
        }

        double ord(int index, int k) {
            return index < shapes.size() && shapes.get(index) != null && k < shapes.get(index).getOrdinates().length
                    ? shapes.get(index).getOrdinates()[k] : Double.NaN;
        }

        int gtype(int index) {
            return index < shapes.size() && shapes.get(index) != null ? shapes.get(index).getGtype() : 0;
        }

        String fieldNames() {
            List<String> n = new ArrayList<String>();
            if (layer != null) {
                for (VectorField f : layer.getFields()) {
                    n.add(f.getName());
                }
            }
            return n.toString();
        }
    }

    private static void fill(final Back b, File geojson) throws Exception {
        GeoJsonReader.Header h = GeoJsonReader.read(geojson, (props, geometry) -> {
            b.props.add(props);
            b.shapes.add(GeoShape.of(geometry, false));
            return true;
        });
        b.epsg = h.getEpsg();
    }

    /** Liest eine GeoJSON-Datei des Programms unmittelbar. */
    private static Back own(File geojson) {
        Back b = new Back();
        try {
            fill(b, geojson);
        } catch (Exception ex) {
            b.problem = String.valueOf(ex.getMessage());
        }
        return b;
    }

    private static int backs;

    /** Lässt GDAL eine Datei beschreiben und nach GeoJSON zurückwandeln; gelesen wird mit dem Leser des Programms. */
    private static Back back(GdalSetup setup, File file, String layerName) {
        Back b = new Back();
        try {
            b.info = VectorGdal.inspect(file, setup);
            b.layer = b.info.layer(layerName);
            if (b.layer == null) {
                b.problem = "Die Ebene „" + layerName + "“ fehlt; vorhanden: " + b.info.summary();
                return b;
            }
            File tmp = new File(file.getParentFile(), "zurueck_" + (++backs) + ".geojson");
            GdalInstall conv = VectorGdal.converter(setup);
            GdalRun.Result r = GdalRun.capture(VectorGdal.toGeoJson(conv, file, b.layer.getName(), tmp), setup.othersOf(conv), 120000);
            if (!r.isOk()) {
                b.problem = r.problem();
                return b;
            }
            fill(b, tmp);
        } catch (Exception ex) {
            b.problem = String.valueOf(ex.getMessage());
        }
        return b;
    }

    /** Die Objekte einer GeoJSON-Datei als Ergebnis im Speicher, so wie „Datei ansehen" sie hält. */
    private static ResultCursor cursor(File geojson, final String numberName) throws Exception {
        final List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        final List<Cell[]> rows = new ArrayList<Cell[]>();
        final VectorFile vf = VectorGdal.inspect(geojson, null);
        final List<VectorField> fields = vf.layer("").getFields();
        for (VectorField f : fields) {
            String name = f.getColumn().equals("EINWOHNER") && numberName != null ? numberName : f.getColumn();
            boolean number = f.oracleType().startsWith("NUMBER");
            boolean date = f.oracleType().equals("DATE");
            cols.add(new ResultCursor.Column(name, date ? "DATE" : number ? "NUMBER" : "VARCHAR2", date ? Types.TIMESTAMP : number
                    ? Types.NUMERIC : Types.VARCHAR));
        }
        cols.add(new ResultCursor.Column("GEOM", "MDSYS.SDO_GEOMETRY", Types.STRUCT));
        final int srid = vf.layer("").getEpsg();
        GeoJsonReader.read(geojson, (props, geometry) -> {
            Cell[] row = new Cell[fields.size() + 1];
            for (int i = 0; i < fields.size(); i++) {
                Object v = fields.get(i).convert(props.get(fields.get(i).getName()));
                if (v == null) {
                    row[i] = Cell.NULL;
                } else if (v instanceof java.sql.Timestamp) {
                    row[i] = new Cell(v.toString().substring(0, 10), Cell.Kind.DATE);
                } else if (v instanceof Number) {
                    row[i] = new Cell(v.toString(), Cell.Kind.NUMBER);
                } else {
                    row[i] = new Cell(v.toString(), Cell.Kind.TEXT);
                }
            }
            GeoShape s = GeoShape.of(geometry, false);
            row[fields.size()] = s == null ? Cell.NULL : new Cell(s.toGeometry(srid));
            rows.add(row);
            return true;
        });
        return ResultCursor.memory(new Object(), cols, rows);
    }

    private static boolean near(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    // ------------------------------------------------------------------ Teil 1: aus dem Speicher in jedes Format

    private static void files(GdalSetup setup, File out, File orte, File flaechen, File gipfel, File weg) throws Exception {
        System.out.println("Aus dem Speicher in Dateien, zurückgelesen mit GDAL");
        ResultCursor c = cursor(orte, "EINWOHNERZAHL");
        ResultCursor poly = cursor(flaechen, null);

        // GeoJSON und CSV schreibt das Programm selbst
        File gj = new File(out, "orte.geojson");
        Out a = export(null, null, new ExportRequest().source(ExportSource.memory(c, null, "orte")).format(ExportFormat.GEOJSON).file(gj));
        Back ga = own(gj);
        check("GeoJSON ohne GDAL: " + tell(a), fine(a) && ga.problem == null && ga.props.size() == 5 && ga.epsg == 25832
                && "Lübeck".equals(ga.value(0, "NAME")) && ga.number(0, "EINWOHNERZAHL") == 217000 && ga.number(0, "FLAECHE") == 214.19
                && "1143-01-01".equals(ga.value(0, "SEIT")) && ga.gtype(0) == 2001 && ga.ord(0, 0) == 610000.5 && ga.ord(0, 1) == 5970000.25
                && ga.shapes.get(2) == null && ga.gtype(4) == 2005);
        File csv = new File(out, "orte.csv");
        Out b = export(null, null, new ExportRequest().source(ExportSource.memory(c, null, "orte")).format(ExportFormat.CSV).file(csv));
        String csvText = csv.isFile() ? new String(Files.readAllBytes(csv.toPath()), StandardCharsets.UTF_8) : "";
        check("CSV mit WKT ohne GDAL: " + tell(b), fine(b) && csvText.contains("NAME;EINWOHNERZAHL;FLAECHE;SEIT;AKTIV;WKT")
                && csvText.contains("Lübeck;217000;214.19;1143-01-01;1;POINT (610000.5 5970000.25)")
                && csvText.contains("\"MULTIPOINT ((611000 5971000), (612000 5972000))\""));

        GdalInstall info = VectorGdal.informer(setup);
        GdalInstall conv = VectorGdal.converter(setup);
        note("Auskunft: " + (info == null ? "kein GDAL ab 3.7" : info.label()) + "; wandeln: " + (conv == null ? "kein ogr2ogr" : conv.label()));
        if (info == null || conv == null) {
            note("Ohne GDAL ab 3.7: Die übrigen Formate und das Zurücklesen entfallen");
            return;
        }

        // wie GDAL die eigenen Dateien versteht
        Back g1 = back(setup, gj, "");
        List<String> ft = new ArrayList<String>();
        if (g1.layer != null) {
            for (VectorField f : g1.layer.getFields()) {
                ft.add(f.toString());
            }
        }
        check("GDAL liest die GeoJSON-Datei des Programms: " + (g1.problem != null ? g1.problem : g1.info.summary()), g1.problem == null
                && g1.info.getSource().startsWith("GDAL") && g1.layer.getFeatureCount() == 5 && g1.layer.getEpsg() == 25832 && g1.props.size() == 5 && "Travemünde".equals(g1.value(3, "NAME")));
        check("  … und erkennt die Typen der Felder: " + ft, ft.toString().contains("NAME → NAME VARCHAR2")
                && (ft.contains("EINWOHNERZAHL → EINWOHNERZAHL NUMBER(10)") || ft.contains("EINWOHNERZAHL → EINWOHNERZAHL NUMBER(19)"))
                && ft.contains("FLAECHE → FLAECHE NUMBER") && ft.contains("SEIT → SEIT DATE"));
        Back g2 = back(setup, csv, "");
        check("GDAL liest die CSV-Datei und findet die Geometrie in der Spalte WKT: " + (g2.problem != null ? g2.problem
                : g2.props.size() + " Objekte, Felder " + g2.fieldNames()), g2.problem == null && g2.props.size() == 5 && g2.has(0, "Lübeck")
                && g2.gtype(0) == 2001 && g2.ord(0, 0) == 610000.5 && g2.gtype(4) == 2005);

        // GeoPackage
        File gpkg = new File(out, "orte.gpkg");
        Out p = export(null, setup, new ExportRequest().source(ExportSource.memory(c, null, "orte")).file(gpkg));
        Back gp = back(setup, gpkg, "orte");
        check("GeoPackage: " + tell(p), fine(p) && p.outcome.getRows() == 5);
        check("  … zurückgelesen: " + (gp.problem != null ? gp.problem : gp.info.summary()), gp.problem == null && gp.info.getDriver().equals("GPKG")
                && gp.layer.getFeatureCount() == 5 && gp.layer.getEpsg() == 25832 && gp.fieldNames().contains("EINWOHNERZAHL"));
        check("  … Werte, Umlaute, Datum und Koordinaten stimmen; das Objekt ohne Geometrie und der Mehrfachpunkt sind dabei", gp.props.size() == 5
                && "Lübeck".equals(gp.value(0, "NAME")) && "Niendorf \"Hafen\"".equals(gp.value(1, "NAME")) && gp.number(0, "EINWOHNERZAHL") == 217000
                && gp.number(0, "FLAECHE") == 214.19 && String.valueOf(gp.value(0, "SEIT")).startsWith("1143-01-01") && gp.value(2, "SEIT") == null
                && gp.ord(0, 0) == 610000.5 && gp.ord(0, 1) == 5970000.25 && gp.ord(3, 0) == 622000.125 && gp.shapes.get(2) == null
                && gp.gtype(4) == 2005 && gp.ord(4, 2) == 612000.0);

        // Shapefile: nur die einzelnen Punkte, dann Punkte und Mehrfachpunkt zusammen
        File shp = new File(out, "orte.shp");
        Out s = export(null, setup, new ExportRequest().source(ExportSource.memory(c, new int[] {0, 1, 3}, "orte")).format(ExportFormat.SHP)
                .file(shp));
        Back sb = back(setup, shp, "");
        check("Shapefile aus drei Punkten: " + tell(s), fine(s) && s.outcome.getFiles().size() >= 4 && new File(out, "orte.dbf").isFile()
                && new File(out, "orte.prj").isFile());
        check("  … zurückgelesen: " + (sb.problem != null ? sb.problem : sb.info.summary() + ", Felder " + sb.fieldNames()), sb.problem == null
                && sb.props.size() == 3 && sb.layer.getEpsg() == 25832 && sb.fieldNames().contains("EINWOHNERZ,")
                && !sb.fieldNames().contains("EINWOHNERZAHL"));
        check("  … der gekürzte Feldname trägt die Zahl, die Umlaute sind erhalten, die Koordinaten stimmen", sb.number(0, "EINWOHNERZ") == 217000
                && "Lübeck".equals(sb.value(0, "NAME")) && "Travemünde".equals(sb.value(2, "NAME")) && sb.ord(0, 0) == 610000.5
                && sb.ord(2, 1) == 5980000.5);
        File shp2 = new File(out, "alle.shp");
        Out s2 = export(null, setup, new ExportRequest().source(ExportSource.memory(c, null, "orte")).format(ExportFormat.SHP).file(shp2));
        Back sb2 = back(setup, shp2, "");
        check("Shapefile aus Punkten, einem Mehrfachpunkt und einem Objekt ohne Geometrie: " + tell(s2) + (sb2.problem == null ? "" : "  "
                + sb2.problem), fine(s2) && sb2.problem == null && sb2.props.size() == 5 && sb2.gtype(0) == 2005 && sb2.ord(0, 0) == 610000.5
                && sb2.shapes.get(2) == null && sb2.ord(4, 2) == 612000.0);

        // KML: GDAL rechnet nach WGS 84 um
        File kml = new File(out, "orte.kml");
        Out k = export(null, setup, new ExportRequest().source(ExportSource.memory(c, new int[] {0, 1, 3}, "orte")).format(ExportFormat.KML)
                .file(kml));
        Back kb = back(setup, kml, "");
        check("KML: " + tell(k), fine(k) && k.outcome.getMessage().contains("EPSG:4326"));
        check("  … zurückgelesen: " + (kb.problem != null ? kb.problem : kb.props.size() + " Objekte, Lübeck bei " + kb.ord(0, 0) + " / "
                + kb.ord(0, 1) + ", Felder " + kb.fieldNames()), kb.problem == null && kb.props.size() == 3 && near(kb.ord(0, 0), LON, 1e-5)
                && near(kb.ord(0, 1), LAT, 1e-5) && kb.has(0, "Lübeck") && kb.has(0, "217000"));

        // GPX: Punkte mit Höhe als Wegpunkte, eine Linie als Route
        ResultCursor peaks = cursor(gipfel, null);
        File gpx = new File(out, "gipfel.gpx");
        Out x = export(null, setup, new ExportRequest().source(ExportSource.memory(peaks, null, "gipfel")).format(ExportFormat.GPX).file(gpx));
        Back xb = back(setup, gpx, "waypoints");
        check("GPX aus Punkten mit Höhe: " + tell(x), fine(x) && x.outcome.getMessage().contains("mit Höhen"));
        boolean height = xb.props.size() == 3 && (near(xb.number(0, "ele"), 12.5, 1e-6) || (xb.shapes.get(0) != null
                && xb.shapes.get(0).getDim() == 3 && near(xb.ord(0, 2), 12.5, 1e-6)));
        check("  … zurückgelesen: " + (xb.problem != null ? xb.problem : xb.props.size() + " Wegpunkte, der erste bei " + xb.ord(0, 0) + " / "
                + xb.ord(0, 1) + ", Felder " + xb.fieldNames()), xb.problem == null && xb.props.size() == 3 && near(xb.ord(0, 0), LON, 1e-5)
                && near(xb.ord(0, 1), LAT, 1e-5));
        check("  … die Höhe steht als Höhe des Wegpunkts in der Datei, der Name mit Umlaut bei den Feldern", height && xb.has(0, "Lübecker Höhe"));
        ResultCursor path = cursor(weg, null);
        File gpx2 = new File(out, "weg.gpx");
        Out x2 = export(null, setup, new ExportRequest().source(ExportSource.memory(path, null, "weg")).format(ExportFormat.GPX).file(gpx2));
        Back xb2 = back(setup, gpx2, "routes");
        check("GPX aus einer Linie: " + tell(x2) + "; zurückgelesen " + (xb2.problem != null ? xb2.problem : xb2.props.size() + " Route mit "
                + (xb2.shapes.isEmpty() || xb2.shapes.get(0) == null ? 0 : xb2.shapes.get(0).getOrdinates().length / xb2.shapes.get(0).getDim())
                + " Punkten"), fine(x2) && xb2.problem == null && xb2.props.size() == 1 && xb2.gtype(0) % 1000 == 2
                && near(xb2.ord(0, 0), LON, 1e-5));

        // Flächen mit Höhen
        File zp = new File(out, "flaechen.gpkg");
        Out z = export(null, setup, new ExportRequest().source(ExportSource.memory(poly, null, "flaechen")).file(zp));
        Back zb = back(setup, zp, "flaechen");
        check("Flächen mit Höhen nach GeoPackage: " + tell(z) + (zb.problem == null ? "" : "  " + zb.problem), fine(z) && zb.problem == null
                && zb.props.size() == 3 && zb.layer.getEpsg() == 4326);
        check("  … Höhen, Loch und Mehrfachfläche kommen an: Typen " + zb.gtype(0) + ", " + zb.gtype(1) + ", " + zb.gtype(2), (zb.gtype(0) % 10 == 3 || zb.gtype(0) % 10 == 7)
                && zb.gtype(0) / 1000 == 3 && zb.ord(0, 0) == 10.6 && zb.ord(0, 1) == 53.9 && zb.ord(0, 2) == 4.0 && zb.ord(0, 5) == 7.0
                && zb.shapes.get(1) != null && zb.shapes.get(1).getElemInfo().length == 6 && zb.gtype(2) % 10 == 7);

        // Umrechnen
        File tr = new File(out, "orte_wgs84.geojson");
        Out t = export(null, setup, new ExportRequest().source(ExportSource.memory(c, null, "orte")).format(ExportFormat.GEOJSON).file(tr)
                .targetEpsg(4326));
        Back tb = own(tr);
        check("Umrechnen beim Export (EPSG:25832 → 4326): " + tell(t) + "; Lübeck bei " + tb.ord(0, 0) + " / " + tb.ord(0, 1)
                + " (Oracle in Phase 10: " + LON + " / " + LAT + ")", fine(t) && tb.problem == null && tb.epsg == 4326 && tb.props.size() == 5
                && near(tb.ord(0, 0), LON, 1e-6) && near(tb.ord(0, 1), LAT, 1e-6));

        // was nicht geht, sagt das Programm selbst
        Out no = export(null, setup, new ExportRequest().source(ExportSource.memory(poly, null, "flaechen")).format(ExportFormat.GPX)
                .file(new File(out, "flaechen.gpx")));
        check("Flächen nach GPX lehnt das Programm ab, bevor GDAL scheitert: " + tell(no), no.outcome != null && !no.outcome.isOk()
                && no.outcome.getMessage().contains("GPX kennt nur") && !new File(out, "flaechen.gpx").exists());
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(String[] args, char[][] keep, ConnectionProfile[] chosen) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = choose(store.list(), args.length == 0 ? null : args[0]);
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil gewählt. Erst in Oracle_Developer eine Verbindung anlegen"
                    + (args.length == 0 ? "." : " oder den Namen prüfen: „" + args[0] + "“ gibt es nicht."));
            return null;
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s: ", profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.shortLabel(),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        OraSession session = new ConnectionManager().open(profile, pw.clone());
        keep[0] = pw;
        chosen[0] = profile;
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    /** Das Profil, gegen das geprüft wird: das genannte; ohne Angabe das einzige; bei mehreren fragt der Lauf. */
    private static ConnectionProfile choose(List<ConnectionProfile> profiles, String wanted) {
        if (wanted != null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(wanted.trim())) {
                    return p;
                }
            }
            return null;
        }
        if (profiles.size() <= 1) {
            return profiles.isEmpty() ? null : profiles.get(0);
        }
        String[] labels = new String[profiles.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = profiles.get(i).getName() + "  (" + profiles.get(i).shortLabel() + ")";
        }
        if (System.console() != null) {
            for (int i = 0; i < labels.length; i++) {
                System.console().printf("  %d  %s%n", i + 1, labels[i]);
            }
            String a = System.console().readLine("Gegen welche Verbindung prüfen? Nummer: ");
            try {
                int n = Integer.parseInt(a == null ? "" : a.trim());
                return n >= 1 && n <= labels.length ? profiles.get(n - 1) : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 11: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }

    private static boolean mayWrite() {
        String text = "Der Prüflauf möchte jetzt schreiben:\n\n"
                + "Er legt die Tabellen ORADEV_P11_ORTE und ORADEV_P11_HOEHEN an (mit Sequence und Trigger),\n"
                + "lädt kleine Vektordateien hinein, ohne festzuschreiben, exportiert daraus und vergleicht.\n"
                + "Am Ende nimmt er die Zeilen zurück und entfernt die Tabellen wieder (DDL schreibt fest).\n"
                + "Gibt es solche Tabellen schon (Rest eines abgebrochenen Laufs), werden sie vorher entfernt.\n\n"
                + "Fortfahren?";
        if (System.console() != null) {
            String a = System.console().readLine("%s [j/N] ", text.replace("\n\n", "\n"));
            return a != null && a.trim().toLowerCase().startsWith("j");
        }
        return JOptionPane.showConfirmDialog(null, text, "Phase 11: Export prüfen", JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /** Ergebnis einer Abfrage oder ihr Fehler. */
    private static final class Rows {
        List<String[]> rows = new ArrayList<String[]>();
        String error;
    }

    private static Rows query(SqlRunner runner, String sql) throws Exception {
        final Rows out = new Rows();
        final CountDownLatch latch = new CountDownLatch(1);
        runner.query(sql, 5000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                out.rows = rows;
                latch.countDown();
            }

            @Override
            public void failed(OraError error) {
                out.error = error.getMessage();
                latch.countDown();
            }
        });
        if (!latch.await(120, TimeUnit.SECONDS)) {
            out.error = "Keine Antwort in zwei Minuten";
        }
        return out;
    }

    /** Führt ein Skript aus; liefert die Fehlermeldungen, leer bei Erfolg. Ein Ergebnis landet in {@code result}. */
    private static List<String> script(SqlRunner runner, String text, final ResultCursor[] result) throws Exception {
        final List<String> errors = new ArrayList<String>();
        final CountDownLatch latch = new CountDownLatch(1);
        List<SqlStatement> statements = SqlScriptSplitter.split(text);
        runner.run(new Object(), statements, true, new RunListener() {
            @Override
            public void statementStarted(SqlStatement statement, int index, int total) { }

            @Override
            public void message(Tone tone, String message) {
                if (tone == Tone.ERROR || tone == Tone.WARN) {
                    errors.add(message);
                }
            }

            @Override
            public void resultSet(ResultCursor cursor) {
                if (result != null) {
                    result[0] = cursor;
                }
            }

            @Override
            public void statementFailed(SqlStatement st, OraError error) {
                errors.add(st.firstLine(60) + ": " + error.firstLine());
            }

            @Override
            public void statementDone(SqlStatement st, boolean ok, long millis, int rows) { }

            @Override
            public void finished(int count, int errorCount, long millis, boolean cancelled) {
                latch.countDown();
            }
        });
        if (!latch.await(180, TimeUnit.SECONDS)) {
            errors.add("Keine Antwort in drei Minuten");
        }
        return errors;
    }

    // ------------------------------------------------------------------ Teil 2: aus der Datenbank

    private static final class Loaded implements VectorImport.Listener {
        final List<String> lines = new ArrayList<String>();
        VectorImport.Outcome outcome;

        @Override
        public void step(int index, int total, String title) { }

        @Override
        public void line(String text, boolean error) {
            lines.add(text);
            if (error) {
                System.out.println("        " + text);
            }
        }

        @Override
        public void progress(int percent) { }

        @Override
        public void finished(VectorImport.Outcome o) {
            outcome = o;
        }
    }

    private static Loaded load(final SqlRunner runner, final GdalSetup setup, final VectorFile file, final VectorTarget target,
                           final VectorRequest req, final String user, final char[] password) throws Exception {
        final Loaded rec = new Loaded();
        SwingUtilities.invokeAndWait(() -> {
            VectorPlan plan = VectorPlan.build(file, target, req, setup, true, user);
            if (!plan.isRunnable()) {
                rec.lines.add("Plan nicht lauffähig: " + plan.getBlocker());
            }
            VectorImport.start(new VectorImport.Host() {
                @Override
                public SqlRunner runner() {
                    return runner;
                }

                @Override
                public String user() {
                    return user;
                }

                @Override
                public char[] password() {
                    return password == null ? null : password.clone();
                }
            }, setup, file, target, req, plan, rec);
        });
        waitFor(() -> rec.outcome != null, 300000);
        return rec;
    }

    private static String say(Loaded r) {
        return r.outcome == null ? String.valueOf(r.lines) : r.outcome.getMessage();
    }

    private static boolean ok(Loaded r) {
        return r.outcome != null && r.outcome.isOk();
    }

    /** Legt die Tabelle für eine Ebene an und liest sie als Ziel zurück; {@code null}, wenn das scheitert. */
    private static VectorTarget create(SqlRunner runner, String table, VectorLayer layer) throws Exception {
        List<String> errors = script(runner, VectorSql.createScript(VectorTarget.fresh(table), layer.getFields()), null);
        Rows probe = query(runner, VectorSql.targetProbe(table));
        VectorTarget t = probe.error == null ? VectorTarget.existing(table, probe.rows) : null;
        check("Tabelle " + table + " angelegt und als Ziel erkannt: Schlüssel " + (t == null ? "?" : t.getIdColumn()) + ", Geometrie "
                + (t == null ? "?" : t.getGeometryColumn()) + (errors.isEmpty() ? "" : "  " + errors) + (probe.error == null ? "" : "  " + probe.error),
                errors.isEmpty() && t != null && t.exists() && t.problem() == null && t.isKeyByTrigger() && "ID".equals(t.getIdColumn())
                && "GEOM".equals(t.getGeometryColumn()) && !t.hasMetadata() && !t.hasIndex());
        if (!errors.isEmpty() && errors.toString().contains("ORA-00902")) {
            note("ORA-00902 heißt hier: Dieses Schema kennt den Typ SDO_GEOMETRY nicht.");
        }
        return t != null && t.exists() && t.problem() == null ? t : null;
    }

    private static String dropScript() {
        StringBuilder sb = new StringBuilder();
        for (String t : TABLES) {
            sb.append("DROP TABLE ").append(t).append(" PURGE;\nDROP SEQUENCE ").append(t).append("_SEQ;\n");
        }
        sb.append("DELETE FROM user_sdo_geom_metadata WHERE table_name LIKE 'ORADEV!_P11!_%' ESCAPE '!';\nCOMMIT;\n");
        return sb.toString();
    }

    private static void database(SqlRunner runner, GdalSetup setup, File out, File orte, File flaechen) throws Exception {
        System.out.println("Aus der Datenbank in Dateien (Tabellen ORADEV_P11_…)");
        script(runner, dropScript(), null);
        try {
            VectorFile of = VectorGdal.inspect(orte, null);
            VectorFile ff = VectorGdal.inspect(flaechen, null);
            // erst beide Tabellen (DDL schreibt fest), dann laden: Die Zeilen bleiben bis zum Schluss nicht festgeschrieben
            VectorTarget to = create(runner, T_ORTE, of.layer(""));
            VectorTarget th = create(runner, T_HOEHEN, ff.layer(""));
            if (to == null || th == null) {
                return;
            }
            Loaded l1 = load(runner, null, of, to, new VectorRequest(), "", null);
            Loaded l2 = load(runner, null, ff, th, new VectorRequest().targetSrid(8307), "", null);
            check("Die Prüfdaten sind geladen und nicht festgeschrieben: " + say(l1) + " / " + say(l2), ok(l1) && ok(l2)
                    && !l1.outcome.isCommitted() && !l2.outcome.isCommitted());
            if (!ok(l1) || !ok(l2)) {
                return;
            }
            tables(runner, setup, out);
            queries(runner, setup, out);
            heights(runner, setup, out);
            // der Export hat nur gelesen: Nach dem Zurücknehmen ist keine Zeile mehr da
            script(runner, "ROLLBACK;", null);
            Rows left = query(runner, "SELECT (SELECT COUNT(*) FROM " + T_ORTE + ") + (SELECT COUNT(*) FROM " + T_HOEHEN + ") FROM dual");
            check("Der Export hat nichts festgeschrieben: Nach ROLLBACK sind beide Tabellen leer" + (left.error == null ? "" : "  "
                    + left.error), left.error == null && "0".equals(left.rows.get(0)[0]));
        } finally {
            script(runner, "ROLLBACK;", null);
            script(runner, dropScript(), null);
            Rows left = query(runner, "SELECT (SELECT COUNT(*) FROM user_tables WHERE table_name LIKE 'ORADEV!_P11!_%' ESCAPE '!')"
                    + " + (SELECT COUNT(*) FROM user_sequences WHERE sequence_name LIKE 'ORADEV!_P11!_%' ESCAPE '!')"
                    + " + (SELECT COUNT(*) FROM user_sdo_geom_metadata WHERE table_name LIKE 'ORADEV!_P11!_%' ESCAPE '!') FROM dual");
            check("Aufgeräumt: Tabellen, Sequences und Metadaten sind wieder weg" + (left.error == null ? "" : "  " + left.error),
                    left.error == null && "0".equals(left.rows.get(0)[0]));
        }
    }

    private static void tables(SqlRunner runner, GdalSetup setup, File out) throws Exception {
        // die ganze Tabelle als GeoJSON, ohne GDAL
        File all = new File(out, "db_orte.geojson");
        Out a = export(runner, null, new ExportRequest().source(ExportSource.table(T_ORTE, "")).format(ExportFormat.GEOJSON).file(all));
        Back ab = own(all);
        check("Tabelle nach GeoJSON, gelesen über die Sitzung (nicht festgeschriebene Zeilen): " + tell(a), fine(a) && a.outcome.getRows() == 5
                && ab.problem == null && ab.props.size() == 5 && ab.epsg == 25832);
        if (!fine(a) || ab.props.size() != 5) {
            return;
        }
        // die Reihenfolge der Zeilen ist ohne ORDER BY nicht zugesichert: nach dem Schlüssel ordnen
        int[] at = new int[6];
        for (int i = 0; i < 5; i++) {
            int id = (int) ab.number(i, "ID");
            if (id >= 1 && id <= 5) {
                at[id] = i;
            }
        }
        check("  … alle Spalten als Felder: " + ab.props.get(0).keySet(), ab.props.get(0).keySet().toString().equals(
                "[ID, NAME, EINWOHNER, FLAECHE, SEIT, AKTIV]"));
        check("  … Schlüssel, Umlaute, Zahlen, Datum und Wahrheitswert stimmen", "Lübeck".equals(ab.value(at[1], "NAME"))
                && "Niendorf \"Hafen\"".equals(ab.value(at[2], "NAME")) && "Travemünde".equals(ab.value(at[4], "NAME"))
                && ab.number(at[1], "EINWOHNER") == 217000 && ab.number(at[1], "FLAECHE") == 214.19 && "1143-01-01".equals(ab.value(at[1], "SEIT"))
                && ab.number(at[1], "AKTIV") == 1 && ab.number(at[2], "AKTIV") == 0 && ab.value(at[3], "EINWOHNER") == null
                && ab.value(at[3], "SEIT") == null);
        check("  … Koordinaten genau wie geladen; die Zeile ohne Geometrie und der Mehrfachpunkt sind dabei", ab.gtype(at[1]) == 2001
                && ab.ord(at[1], 0) == 610000.5 && ab.ord(at[1], 1) == 5970000.25 && ab.ord(at[4], 0) == 622000.125 && ab.shapes.get(at[3]) == null
                && ab.gtype(at[5]) == 2005 && ab.ord(at[5], 2) == 612000.0);

        if (VectorGdal.converter(setup) == null || VectorGdal.informer(setup) == null) {
            note("Ohne GDAL ab 3.7: Der Export aus der Datenbank nach GeoPackage und Shapefile entfällt");
            return;
        }
        // mit Bedingung nach GeoPackage
        File gpkg = new File(out, "db_orte.gpkg");
        Out b = export(runner, setup, new ExportRequest().source(ExportSource.table(T_ORTE, "einwohner > 1000")).file(gpkg));
        Back bb = back(setup, gpkg, "db_orte");
        check("Tabelle mit Bedingung nach GeoPackage: " + tell(b) + (bb.problem == null ? "" : "  " + bb.problem), fine(b) && b.outcome.getRows() == 3
                && bb.problem == null && bb.props.size() == 3 && bb.layer.getEpsg() == 25832);
        double sum = 0;
        boolean luebeck = false;
        for (int i = 0; i < bb.props.size(); i++) {
            sum += bb.number(i, "EINWOHNER");
            luebeck |= "Lübeck".equals(bb.value(i, "NAME")) && bb.ord(i, 0) == 610000.5 && String.valueOf(bb.value(i, "SEIT")).startsWith("1143-01-01");
        }
        List<String> ft = new ArrayList<String>();
        if (bb.layer != null) {
            for (VectorField f : bb.layer.getFields()) {
                ft.add(f.toString());
            }
        }
        check("  … die drei Orte über 1000 Einwohner, mit Typen " + ft, sum == 217000 + 1500 + 13500 && luebeck
                && ft.toString().contains("SEIT → SEIT DATE") && ft.toString().contains("FLAECHE → FLAECHE NUMBER"));
        // nach Shapefile: die Zeile ohne Geometrie und der Mehrfachpunkt gehen mit, die Punkte werden Mehrfachpunkte
        File shp = new File(out, "db_orte.shp");
        Out s = export(runner, setup, new ExportRequest().source(ExportSource.table(T_ORTE, "")).format(ExportFormat.SHP).file(shp));
        Back sb = back(setup, shp, "");
        check("Tabelle nach Shapefile: " + tell(s) + (sb.problem == null ? "" : "  " + sb.problem), fine(s) && sb.problem == null
                && sb.props.size() == 5 && sb.layer.getEpsg() == 25832);
    }

    private static void queries(SqlRunner runner, GdalSetup setup, File out) throws Exception {
        // Abfrage mit berechneten Spalten; Oracle rechnet die Geometrie nach Länge und Breite um
        String sql = "SELECT t.name, TO_CLOB('Notiz zu ' || t.name) AS notiz, HEXTORAW('00FF') AS roh,\n"
                + "       TIMESTAMP '2026-12-12 08:30:00.5' AS stand, SDO_CS.TRANSFORM(t.geom, 8307) AS geom\n"
                + "  FROM " + T_ORTE + " t\n WHERE t.einwohner > 1000\n ORDER BY t.id;";
        File f = new File(out, "db_abfrage.geojson");
        Out a = export(runner, null, new ExportRequest().source(ExportSource.query(sql)).format(ExportFormat.GEOJSON).file(f));
        Back b = own(f);
        check("Abfrage nach GeoJSON: " + tell(a), fine(a) && a.outcome.getRows() == 3 && b.problem == null && b.props.size() == 3
                && a.outcome.getMessage().contains("1 Spalte geht nicht mit"));
        check("  … SRID 8307 steht als WGS 84 in der Datei; Lübeck bei " + b.ord(0, 0) + " / " + b.ord(0, 1), b.epsg == 4326
                && near(b.ord(0, 0), LON, 1e-9) && near(b.ord(0, 1), LAT, 1e-9));
        check("  … CLOB als Text, Zeitpunkt mit Bruchteil nach ISO, RAW bleibt weg: " + (b.props.isEmpty() ? "" : b.props.get(0)),
                !b.props.isEmpty() && "Notiz zu Lübeck".equals(b.value(0, "NOTIZ")) && "2026-12-12T08:30:00.500".equals(b.value(0, "STAND"))
                && !b.props.get(0).containsKey("ROH") && b.props.get(0).keySet().toString().equals("[NAME, NOTIZ, STAND]"));

        // Kreis und Rechteck: Was Oracle kurz schreibt, kommt als Stützpunkte in die Datei
        String shapes = "SELECT 'Kreis' AS name, SDO_GEOMETRY(2003, 25832, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 4),\n"
                + "       SDO_ORDINATE_ARRAY(610000, 5970000, 610100, 5970100, 610000, 5970200)) AS geom FROM dual\n"
                + "UNION ALL\n"
                + "SELECT 'Rechteck', SDO_GEOMETRY(2003, 25832, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 3),\n"
                + "       SDO_ORDINATE_ARRAY(610000, 5970000, 610200, 5970100)) FROM dual";
        File g = new File(out, "db_formen.geojson");
        Out c = export(runner, null, new ExportRequest().source(ExportSource.query(shapes)).format(ExportFormat.GEOJSON).file(g));
        Back d = own(g);
        boolean circle = false;
        boolean rectangle = false;
        int circlePoints = 0;
        for (int i = 0; i < d.props.size(); i++) {
            GeoShape s = d.shapes.get(i);
            if (s == null) {
                continue;
            }
            double[] o = s.getOrdinates();
            if ("Kreis".equals(d.value(i, "NAME"))) {
                circlePoints = o.length / 2;
                circle = circlePoints >= 16;
                for (int k = 0; k + 1 < o.length; k += 2) {
                    circle &= near(Math.hypot(o[k] - 610000, o[k + 1] - 5970100), 100, 0.01);
                }
            } else {
                rectangle = o.length == 10 && o[0] == 610000 && o[1] == 5970000 && o[2] == 610200 && o[3] == 5970000 && o[4] == 610200
                        && o[5] == 5970100 && o[6] == 610000 && o[7] == 5970100 && o[8] == 610000 && o[9] == 5970000;
            }
        }
        check("Kreis und Rechteck aus einer Abfrage: " + tell(c) + "; der Kreis als " + circlePoints + " Punkte auf dem Kreis, das Rechteck "
                + "mit seinen vier Ecken", fine(c) && d.props.size() == 2 && circle && rectangle && d.shapes.get(0).getRepaired() == 0
                && d.shapes.get(1).getRepaired() == 0);
        if (VectorGdal.converter(setup) != null && VectorGdal.informer(setup) != null) {
            File gp = new File(out, "db_formen.gpkg");
            Out e = export(runner, setup, new ExportRequest().source(ExportSource.query(shapes)).file(gp));
            Back eb = back(setup, gp, "db_formen");
            check("  … dieselbe Abfrage nach GeoPackage: " + tell(e) + (eb.problem == null ? "" : "  " + eb.problem), fine(e) && eb.problem == null
                    && eb.props.size() == 2 && eb.layer.getEpsg() == 25832);
        }
        // was eine Datei nicht fasst
        Out mixed = export(runner, null, new ExportRequest().source(ExportSource.query("SELECT name, geom FROM " + T_ORTE
                + " WHERE id = 1 UNION ALL SELECT name, SDO_CS.TRANSFORM(geom, 8307) FROM " + T_ORTE + " WHERE id = 2"))
                .format(ExportFormat.GEOJSON).file(new File(out, "db_zwei.geojson")));
        check("Verschiedene SRID in einer Abfrage: keine Datei, mit Begründung: " + tell(mixed), mixed.outcome != null && !mixed.outcome.isOk()
                && mixed.outcome.getMessage().contains("verschiedene SRID") && !new File(out, "db_zwei.geojson").exists());
        Out wrong = export(runner, null, new ExportRequest().source(ExportSource.query("SELECT * FROM oradev_p11_gibt_es_nicht"))
                .format(ExportFormat.GEOJSON).file(new File(out, "db_fehler.geojson")));
        check("Fehler der Abfrage kommt als Meldung an: " + tell(wrong), wrong.outcome != null && !wrong.outcome.isOk()
                && wrong.outcome.getMessage().contains("ORA-00942") && !new File(out, "db_fehler.geojson").exists());
    }

    private static void heights(SqlRunner runner, GdalSetup setup, File out) throws Exception {
        File f = new File(out, "db_hoehen.geojson");
        Out a = export(runner, null, new ExportRequest().source(ExportSource.query("SELECT name, ha, geom FROM " + T_HOEHEN + " ORDER BY id"))
                .format(ExportFormat.GEOJSON).file(f));
        Back b = own(f);
        check("Flächen mit Höhen aus der Datenbank: " + tell(a), fine(a) && a.outcome.getMessage().contains("mit Höhen") && b.problem == null
                && b.props.size() == 3 && b.epsg == 4326);
        if (b.props.size() != 3 || b.shapes.get(0) == null) {
            return;
        }
        check("  … die Höhen stehen an ihren Punkten (der Ring ist so gedreht, wie der Import ihn gespeichert hat): " + b.ord(0, 0) + " "
                + b.ord(0, 1) + " " + b.ord(0, 2) + ", " + b.ord(0, 3) + " " + b.ord(0, 4) + " " + b.ord(0, 5), b.gtype(0) == 3003
                && b.ord(0, 0) == 10.6 && b.ord(0, 1) == 53.9 && b.ord(0, 2) == 4.0 && b.ord(0, 3) == 10.7 && b.ord(0, 4) == 53.9
                && b.ord(0, 5) == 7.0 && b.shapes.get(0).getRepaired() == 0);
        check("  … Loch und Mehrfachfläche tragen ihre Höhen", b.shapes.get(1).getElemInfo().length == 6 && b.gtype(1) == 3003
                && b.gtype(2) == 3007 && b.ord(2, 2) == 1.0 && "Inseln".equals(b.value(2, "NAME")) && b.value(2, "HA") == null);
    }
}
