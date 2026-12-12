package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.Settings;
import com.dan.oradev.vector.GeoJsonReader;
import com.dan.oradev.vector.GeoShape;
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
import java.nio.file.Files;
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
 * Prüft Phase 10 gegen das echte GDAL und die echte Datenbank dieses
 * Rechners: Kommen Vektordateien richtig in Tabellen mit SDO_GEOMETRY?
 *
 * <p>Teil 1 braucht keine Datenbank: GDAL schreibt aus einer bekannten
 * GeoJSON-Datei ein GeoPackage und ein Shapefile; das Programm holt die
 * Auskunft ({@code ogrinfo -json}), lässt zurückwandeln und liest selbst.</p>
 *
 * <p>Teil 2 fragt, ob er schreiben darf. Er legt Tabellen an, deren Namen
 * mit {@code ORADEV_P10_} beginnen, lädt auf beiden Wegen, prüft Werte,
 * Koordinaten, Umlaute und die Gültigkeit der Geometrien in der Datenbank
 * und entfernt am Ende alles wieder. Dabei klärt er, was die Dokumentation
 * des Oracle-Treibers von GDAL offen lässt: wie er eine Tabelle anlegt und
 * wie er an eine vorhandene anhängt.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils; ohne Angabe
 * fragt der Lauf, sobald es mehrere gibt.</p>
 */
public final class Phase10Check {

    private static final String T_ORTE = "ORADEV_P10_ORTE";
    private static final String T_GRAD = "ORADEV_P10_GRAD";
    private static final String T_FLAECHEN = "ORADEV_P10_FLAECHEN";
    private static final String T_FLACH = "ORADEV_P10_FLACH";
    private static final String T_GDAL = "ORADEV_P10_GDAL";
    private static final String[] TABLES = {T_ORTE, T_GRAD, T_FLAECHEN, T_FLACH, T_GDAL};

    private static int passed;
    private static int failed;

    private Phase10Check() { }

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

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("oradev-check10").toFile();
        File orte = new File(dir, "orte.geojson");
        File flaechen = new File(dir, "flaechen.geojson");
        Files.write(orte.toPath(), ORTE.getBytes("UTF-8"));
        Files.write(flaechen.toPath(), FLAECHEN.getBytes("UTF-8"));

        GdalSetup setup = new GdalSetup(new Settings());
        setup.scan();
        File gpkg = files(setup, dir, orte);

        char[][] password = new char[1][];
        ConnectionProfile[] profile = new ConnectionProfile[1];
        OraSession session = connect(args, password, profile);
        SqlRunner runner = null;
        if (session == null) {
            note("Ohne Datenbank: Die Prüfungen des Imports entfallen");
        } else {
            runner = new SqlRunner(session);
            try {
                if (mayWrite()) {
                    database(runner, setup, orte, gpkg, flaechen, profile[0], password[0]);
                } else {
                    note("Schreibender Teil abgelehnt: Der Import bleibt ungeprüft");
                }
            } finally {
                if (password[0] != null) {
                    Arrays.fill(password[0], '\0');
                }
                runner.shutdown();
            }
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s == null ? "" : s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    // ------------------------------------------------------------------ Teil 1: Dateien und GDAL

    private static List<String> names(File geojson) throws Exception {
        final List<String> out = new ArrayList<String>();
        GeoJsonReader.read(geojson, (props, geometry) -> {
            GeoShape s = GeoShape.of(geometry, false);
            out.add(props.get("name") + "|" + (props.get("einwohner") == null ? "" : String.valueOf(((Number) props.get("einwohner")).longValue())) + "|"
                    + props.get("seit") + "|" + props.get("aktiv") + "|" + (s == null ? "-" : s.getGtype() + ":" + s.getOrdinates()[0]));
            return true;
        });
        return out;
    }

    /** @return das GeoPackage, das GDAL geschrieben hat, oder {@code null} ohne GDAL */
    private static File files(GdalSetup setup, File dir, File orte) throws Exception {
        System.out.println("Dateien und GDAL");
        VectorFile own = VectorGdal.inspect(orte, null);
        VectorLayer ol = own.layer("");
        List<String> types = new ArrayList<String>();
        for (VectorField f : ol.getFields()) {
            types.add(f.getColumn() + " " + f.oracleType());
        }
        check("GeoJSON liest das Programm selbst: " + own.summary(), ol.getFeatureCount() == 5 && ol.getEpsg() == 25832
                && ol.getExtent()[0] == 610000.5 && ol.getExtent()[3] == 5990000.0);
        check("  … mit abgeleiteten Feldtypen: " + types, types.equals(Arrays.asList("NAME VARCHAR2(20 CHAR)", "EINWOHNER NUMBER(10)",
                "FLAECHE NUMBER", "SEIT DATE", "AKTIV NUMBER(1)")));
        GdalInstall info = VectorGdal.informer(setup);
        GdalInstall conv = VectorGdal.converter(setup);
        GdalInstall loader = VectorGdal.loader(setup);
        note("Auskunft: " + (info == null ? "kein GDAL ab 3.7" : info.label()) + "; umwandeln: " + (conv == null ? "kein ogr2ogr" : conv.label())
                + "; Oracle-Treiber: " + (loader == null ? "keiner" : loader.label()));
        if (conv == null) {
            note("Ohne GDAL: GeoPackage und Shapefile entfallen");
            return null;
        }
        File gpkg = new File(dir, "kueste.gpkg");
        GdalRun.Result r1 = GdalRun.capture(new GdalCommand(conv, "ogr2ogr").arg("-f", "GPKG", gpkg.getPath(), orte.getPath()),
                setup.othersOf(conv), 120000);
        check("GDAL schreibt aus der GeoJSON-Datei ein GeoPackage" + (r1.isOk() ? "" : ": " + r1.problem()), r1.isOk() && gpkg.isFile());
        if (!r1.isOk()) {
            return null;
        }
        if (info != null) {
            VectorFile vf = VectorGdal.inspect(gpkg, setup);
            VectorLayer l = vf.layer("orte");
            check("Auskunft über das GeoPackage (ogrinfo als JSON): " + vf.summary(), l != null && vf.getDriver().equals("GPKG")
                    && l.getFeatureCount() == 5 && l.getEpsg() == 25832 && l.getExtent() != null && Math.abs(l.getExtent()[0] - 610000.5) < 0.001);
            List<String> ft = new ArrayList<String>();
            if (l != null) {
                for (VectorField f : l.getFields()) {
                    ft.add(f.toString());
                }
            }
            check("  … die Felder mit ihren Typen: " + ft, l != null && l.getFields().size() == 5
                    && ft.toString().contains("name → NAME VARCHAR2") && (ft.contains("einwohner → EINWOHNER NUMBER(10)")
                    || ft.contains("einwohner → EINWOHNER NUMBER(19)"))
                    && ft.contains("flaeche → FLAECHE NUMBER") && ft.contains("seit → SEIT DATE") && ft.contains("aktiv → AKTIV NUMBER(1)"));
        }
        File back = new File(dir, "zurueck.geojson");
        GdalRun.Result r2 = GdalRun.capture(VectorGdal.toGeoJson(conv, gpkg, "orte", back), setup.othersOf(conv), 120000);
        check("GDAL wandelt das GeoPackage für den Import nach GeoJSON" + (r2.isOk() ? "" : ": " + r2.problem()), r2.isOk() && back.isFile());
        if (r2.isOk()) {
            GeoJsonReader.Header h = GeoJsonReader.read(back, (p, g) -> true);
            List<String> a = names(orte);
            List<String> b = names(back);
            check("Was das Programm daraus liest, gleicht der Ausgangsdatei: Koordinatensystem EPSG:" + h.getEpsg() + ", " + b.size()
                    + " Objekte, Umlaute, Zahlen, Punkt und Mehrfachpunkt", h.getEpsg() == 25832 && h.getFeatures() == 5 && b.size() == 5
                    && b.get(0).startsWith("Lübeck|217000|") && b.get(0).endsWith("|true|2001:610000.5") && b.get(2).endsWith("|-")
                    && b.get(1).startsWith("Niendorf \"Hafen\"|1500|") && b.get(4).endsWith("2005:611000.0"));
            String d0 = b.get(0).split("\\|")[2];
            check("  … das Datum kommt so zurück, dass das Programm es als Datum liest: „" + d0 + "“ (Ausgang: „" + a.get(0).split("\\|")[2]
                    + "“)", java.sql.Timestamp.valueOf("1143-01-01 00:00:00").equals(VectorField.ofOgr("seit", "Date", null, 0).convert(d0)));
        }
        File shp = new File(dir, "orte_shp");
        GdalRun.Result r3 = GdalRun.capture(new GdalCommand(conv, "ogr2ogr").arg("-f", "ESRI Shapefile", "-where", "einwohner > 1000",
                "-lco", "ENCODING=UTF-8", shp.getPath(), orte.getPath()), setup.othersOf(conv), 120000);
        File shpFile = new File(shp, "orte.shp");
        if (r3.isOk() && shpFile.isFile() && info != null) {
            VectorFile sf = VectorGdal.inspect(shpFile, setup);
            File sb = new File(dir, "shp.geojson");
            GdalRun.Result r4 = GdalRun.capture(VectorGdal.toGeoJson(conv, shpFile, sf.layer("").getName(), sb), setup.othersOf(conv), 120000);
            List<String> s = r4.isOk() ? names(sb) : new ArrayList<String>();
            check("Dasselbe über ein Shapefile: " + sf.summary() + "; gelesen " + s.size() + " Objekte, Umlaut erhalten",
                    sf.getDriver().equals("ESRI Shapefile") && sf.layer("").getEpsg() == 25832 && s.size() == 3 && s.get(0).startsWith("Lübeck|217000|"));
        } else {
            note("Shapefile nicht geprüft" + (r3.isOk() ? "" : ": " + r3.problem()));
        }
        return gpkg;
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
                "Phase 10: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }

    private static boolean mayWrite() {
        String text = "Der Prüflauf möchte jetzt schreiben:\n\n"
                + "Er legt Tabellen an, deren Namen mit ORADEV_P10_ beginnen (mit Sequence, Trigger, Metadaten, Index),\n"
                + "lädt kleine Vektordateien über die Sitzung und über GDAL hinein, prüft den Inhalt\n"
                + "und entfernt am Ende alles wieder. Dabei wird festgeschrieben (DDL, GDAL).\n"
                + "Gibt es solche Tabellen schon (Rest eines abgebrochenen Laufs), werden sie vorher entfernt.\n\n"
                + "Fortfahren?";
        if (System.console() != null) {
            String a = System.console().readLine("%s [j/N] ", text.replace("\n\n", "\n"));
            return a != null && a.trim().toLowerCase().startsWith("j");
        }
        return JOptionPane.showConfirmDialog(null, text, "Phase 10: Import prüfen", JOptionPane.YES_NO_OPTION,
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

    // ------------------------------------------------------------------ Teil 2: Datenbank

    private static final class Rec implements VectorImport.Listener {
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

    private static Rec run(final SqlRunner runner, final GdalSetup setup, final VectorFile file, final VectorTarget target,
                           final VectorRequest req, final String user, final char[] password) throws Exception {
        final Rec rec = new Rec();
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

    private static String say(Rec r) {
        return r.outcome == null ? String.valueOf(r.lines) : r.outcome.getMessage();
    }

    private static boolean ok(Rec r) {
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
        sb.append("DELETE FROM user_sdo_geom_metadata WHERE table_name LIKE 'ORADEV!_P10!_%' ESCAPE '!';\nCOMMIT;\n");
        return sb.toString();
    }

    private static void database(SqlRunner runner, GdalSetup setup, File orte, File gpkg, File flaechen, ConnectionProfile profile,
                                 char[] password) throws Exception {
        System.out.println("Import in die Datenbank (schreibend, Tabellen ORADEV_P10_…)");
        String user = profile.getUser();
        script(runner, dropScript(), null);
        try {
            sessionRoute(runner, setup, orte, gpkg);
            polygons(runner, flaechen);
            gdalRoute(runner, setup, gpkg, profile, user, password);
        } finally {
            script(runner, "ROLLBACK;", null);
            script(runner, dropScript(), null);
            Rows left = query(runner, "SELECT (SELECT COUNT(*) FROM user_tables WHERE table_name LIKE 'ORADEV!_P10!_%' ESCAPE '!')"
                    + " + (SELECT COUNT(*) FROM user_sequences WHERE sequence_name LIKE 'ORADEV!_P10!_%' ESCAPE '!')"
                    + " + (SELECT COUNT(*) FROM user_sdo_geom_metadata WHERE table_name LIKE 'ORADEV!_P10!_%' ESCAPE '!') FROM dual");
            check("Aufgeräumt: Tabellen, Sequences und Metadaten sind wieder weg" + (left.error == null ? "" : "  " + left.error),
                    left.error == null && "0".equals(left.rows.get(0)[0]));
        }
    }

    private static void sessionRoute(SqlRunner runner, GdalSetup setup, File orte, File gpkg) throws Exception {
        // die Quelle: das GeoPackage, wenn GDAL da ist; sonst die GeoJSON-Datei direkt
        boolean viaGdal = gpkg != null && VectorGdal.informer(setup) != null;
        File source = viaGdal ? gpkg : orte;
        VectorFile file = VectorGdal.inspect(source, setup);
        VectorLayer layer = file.layer(viaGdal ? "orte" : "");
        VectorTarget t = create(runner, T_ORTE, layer);
        if (t == null) {
            return;
        }
        Rec a = run(runner, setup, file, t, new VectorRequest().layer(layer.getName()), "", null);
        check("Über die Sitzung aus " + source.getName() + ": " + say(a), ok(a) && a.outcome.getRows() == 5 && !a.outcome.isCommitted());
        if (!ok(a)) {
            return;
        }
        Rows rows = query(runner, "SELECT t.id, t.name, t.einwohner, t.flaeche, TO_CHAR(t.seit, 'YYYY-MM-DD'), t.aktiv, t.geom.sdo_gtype, "
                + "t.geom.sdo_srid, t.geom.sdo_point.x, t.geom.sdo_point.y, "
                + "CASE WHEN t.geom IS NULL THEN 'NULL' ELSE SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.geom, 0.005) END, "
                + "SDO_UTIL.GETNUMVERTICES(t.geom) FROM " + T_ORTE + " t ORDER BY t.id");
        if (rows.error != null || rows.rows.size() != 5) {
            check("Die Zeilen lassen sich zurücklesen: " + (rows.error == null ? rows.rows.size() + " Zeilen" : rows.error), false);
            return;
        }
        String[] r0 = rows.rows.get(0);
        String[] r1 = rows.rows.get(1);
        String[] r2 = rows.rows.get(2);
        String[] r3 = rows.rows.get(3);
        String[] r4 = rows.rows.get(4);
        check("Der Trigger hat die Schlüssel vergeben: " + r0[0] + " bis " + r4[0], num(r0[0]) == 1 && num(r4[0]) == 5);
        check("Text mit Umlaut und Anführungszeichen: „" + r0[1] + "“, „" + r1[1] + "“, „" + r3[1] + "“", "Lübeck".equals(r0[1])
                && "Niendorf \"Hafen\"".equals(r1[1]) && "Travemünde".equals(r3[1]));
        check("Zahlen, Datum und Wahrheitswert: " + r0[2] + ", " + r0[3] + ", " + r0[4] + ", " + r0[5] + " / " + r1[4] + ", " + r1[5],
                num(r0[2]) == 217000 && num(r0[3]) == 214.19 && "1143-01-01".equals(r0[4]) && num(r0[5]) == 1 && "1385-06-24".equals(r1[4])
                && num(r1[5]) == 0 && num(r3[3]) == 41.3 && "1987-07-04".equals(r3[4]));
        check("Leere Werte und die fehlende Geometrie sind NULL", r2[2] == null && r2[4] == null && r2[5] == null && "NULL".equals(r2[10])
                && r2[6] == null);
        check("Punkt: Typ " + r0[6] + ", SRID " + r0[7] + ", Koordinaten " + r0[8] + " / " + r0[9] + " genau wie in der Datei",
                num(r0[6]) == 2001 && num(r0[7]) == 25832 && num(r0[8]) == 610000.5 && num(r0[9]) == 5970000.25 && num(r3[8]) == 622000.125);
        check("Mehrfachpunkt: Typ " + r4[6] + " mit " + r4[11] + " Punkten", num(r4[6]) == 2005 && num(r4[11]) == 2);
        check("Oracle hält jede Geometrie für gültig: " + r0[10] + ", " + r1[10] + ", " + r3[10] + ", " + r4[10], "TRUE".equals(r0[10])
                && "TRUE".equals(r1[10]) && "TRUE".equals(r3[10]) && "TRUE".equals(r4[10]));
        Rows meta = query(runner, "SELECT m.srid, (SELECT COUNT(*) FROM TABLE(m.diminfo)) FROM user_sdo_geom_metadata m WHERE m.table_name = '"
                + T_ORTE + "' AND m.column_name = 'GEOM'");
        check("Die Spalte steht in USER_SDO_GEOM_METADATA: " + (meta.error != null ? meta.error : meta.rows.isEmpty() ? "kein Eintrag"
                : "SRID " + meta.rows.get(0)[0] + ", " + meta.rows.get(0)[1] + " Dimensionen"), meta.error == null && meta.rows.size() == 1
                && num(meta.rows.get(0)[0]) == 25832 && num(meta.rows.get(0)[1]) == 2);
        // noch einmal dieselbe Datei: anhängen an die vorhandene Tabelle; die Metadaten bleiben
        Rows probe = query(runner, VectorSql.targetProbe(T_ORTE));
        VectorTarget again = VectorTarget.existing(T_ORTE, probe.rows);
        Rec b = run(runner, setup, file, again, new VectorRequest().layer(layer.getName()), "", null);
        Rows count = query(runner, "SELECT COUNT(*), MAX(id) FROM " + T_ORTE);
        check("Ein zweiter Lauf hängt an: " + say(b) + "; jetzt " + (count.error == null ? count.rows.get(0)[0] + " Zeilen, größter Schlüssel "
                + count.rows.get(0)[1] : count.error), ok(b) && again.hasMetadata() && count.error == null && num(count.rows.get(0)[0]) == 10
                && num(count.rows.get(0)[1]) == 10);
        // der Index: Skript wie aus dem Knopf; es schreibt fest
        List<String> ix = script(runner, VectorSql.indexScript(again), null);
        Rows near = query(runner, "SELECT COUNT(*) FROM " + T_ORTE + " t WHERE SDO_WITHIN_DISTANCE(t.geom, SDO_GEOMETRY(2001, 25832, "
                + "SDO_POINT_TYPE(610000, 5970000, NULL), NULL, NULL), 'distance=100') = 'TRUE'");
        check("Das Index-Skript legt den Spatial-Index an, und eine Umkreissuche findet Lübeck zweimal" + (ix.isEmpty() ? "" : "  " + ix)
                + (near.error == null ? "" : "  " + near.error), ix.isEmpty() && near.error == null && num(near.rows.get(0)[0]) == 2);

        // dieselben Orte, aber in Länge/Breite gespeichert: Oracle rechnet beim Einfügen um
        VectorTarget g = create(runner, T_GRAD, layer);
        if (g != null) {
            Rec c = run(runner, setup, file, g, new VectorRequest().layer(layer.getName()).targetSrid(8307), "", null);
            Rows gr = query(runner, "SELECT t.geom.sdo_srid, t.geom.sdo_point.x, t.geom.sdo_point.y FROM " + T_GRAD
                    + " t WHERE t.name = 'Lübeck'");
            String where = gr.error != null ? gr.error : gr.rows.isEmpty() ? "keine Zeile" : "SRID " + gr.rows.get(0)[0] + ", "
                    + gr.rows.get(0)[1] + " / " + gr.rows.get(0)[2];
            check("Zielsystem 8307: Oracle rechnet beim Einfügen um (" + say(c) + "); Lübeck liegt bei " + where, ok(c) && gr.error == null
                    && !gr.rows.isEmpty() && num(gr.rows.get(0)[0]) == 8307 && Math.abs(num(gr.rows.get(0)[1]) - 10.69) < 0.05
                    && Math.abs(num(gr.rows.get(0)[2]) - 53.87) < 0.05);
            script(runner, "COMMIT;", null);
        }
    }

    private static void polygons(SqlRunner runner, File flaechen) throws Exception {
        VectorFile file = VectorGdal.inspect(flaechen, null);
        VectorLayer layer = file.layer("");
        // einmal ohne Höhen: So muss jede Fläche gültig sein, auch die mit dem falsch herum laufenden Ring
        VectorTarget flat = create(runner, T_FLACH, layer);
        if (flat != null) {
            Rec a = run(runner, null, file, flat, new VectorRequest().targetSrid(8307).dropZ(true), "", null);
            Rows rows = query(runner, "SELECT t.name, t.geom.sdo_gtype, t.geom.sdo_srid, SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.geom, 0.05), "
                    + "ROUND(SDO_GEOM.SDO_AREA(t.geom, 0.05) / 10000) FROM " + T_FLACH + " t ORDER BY t.id");
            if (!ok(a) || rows.error != null || rows.rows.size() != 3) {
                check("Flächen ohne Höhen: " + say(a) + (rows.error == null ? "" : "  " + rows.error), false);
            } else {
                String[] wald = rows.rows.get(0);
                String[] see = rows.rows.get(1);
                String[] inseln = rows.rows.get(2);
                check("Flächen ohne Höhen, GeoJSON ohne GDAL gelesen: " + say(a), a.outcome.getRows() == 3
                        && a.outcome.getMessage().contains("1 Ring geschlossen oder gedreht"));
                check("Oracle hält alle drei für gültig, auch die mit dem gedrehten Ring: " + wald[3] + ", " + see[3] + ", " + inseln[3],
                        "TRUE".equals(wald[3]) && "TRUE".equals(see[3]) && "TRUE".equals(inseln[3]));
                check("Typen und Größen stimmen: Wald " + wald[1] + " mit " + wald[4] + " ha, See " + see[4] + " ha (mit Loch kleiner als Wald), Inseln "
                        + inseln[1], num(wald[1]) == 2003 && num(inseln[1]) == 2007 && num(wald[2]) == 8307 && num(wald[4]) > 7000
                        && num(wald[4]) < 7500 && num(see[4]) < num(wald[4]) && num(see[4]) > 6500);
            }
            script(runner, "COMMIT;", null);
        }
        // und mit Höhen: Ob Oracle 3D-Flächen in einem System für Länge/Breite mag, zeigt sich hier
        VectorTarget z = create(runner, T_FLAECHEN, layer);
        if (z != null) {
            Rec b = run(runner, null, file, z, new VectorRequest().targetSrid(8307), "", null);
            Rows rows = query(runner, "SELECT t.geom.sdo_gtype, SDO_UTIL.GETNUMVERTICES(t.geom) FROM " + T_FLAECHEN + " t ORDER BY t.id");
            check("Flächen mit Höhen: " + say(b) + (rows.error != null ? "  " + rows.error : rows.rows.isEmpty() ? "" : "; Typ "
                    + rows.rows.get(0)[0] + ", " + rows.rows.get(0)[1] + " Punkte"), ok(b) && rows.error == null && rows.rows.size() == 3
                    && num(rows.rows.get(0)[0]) == 3003 && num(rows.rows.get(0)[1]) == 5 && num(rows.rows.get(2)[0]) == 3007);
            Rows valid = query(runner, "SELECT SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.geom, 0.05) FROM " + T_FLAECHEN + " t ORDER BY t.id");
            note("Gültigkeit dreidimensionaler Flächen mit SRID 8307 laut Oracle: " + (valid.error != null ? valid.error
                    : valid.rows.size() != 3 ? valid.rows.size() + " Zeilen" : valid.rows.get(0)[0] + ", " + valid.rows.get(1)[0] + ", "
                    + valid.rows.get(2)[0])
                    + "  (nur zur Kenntnis: Für Höhen in Grad kennt Oracle eigene 3D-Systeme)");
            Rows meta = query(runner, "SELECT (SELECT COUNT(*) FROM TABLE(m.diminfo)) FROM user_sdo_geom_metadata m WHERE m.table_name = '"
                    + T_FLAECHEN + "'");
            check("  … die Metadaten haben dafür drei Dimensionen", meta.error == null && meta.rows.size() == 1 && num(meta.rows.get(0)[0]) == 3);
            script(runner, "COMMIT;", null);
        }
    }

    private static void gdalRoute(SqlRunner runner, GdalSetup setup, File gpkg, ConnectionProfile profile, String user, char[] password)
            throws Exception {
        GdalInstall loader = VectorGdal.loader(setup);
        if (loader == null || gpkg == null || VectorGdal.informer(setup) == null) {
            note("Kein GDAL mit Oracle-Treiber und Auskunft: Der direkte Weg entfällt");
            return;
        }
        if (!VectorGdal.passwordFitsDriver(password)) {
            note("Das Passwort enthält ein Trennzeichen des Treibers: Der direkte Weg entfällt");
            return;
        }
        String db = profile.isSid() ? profile.getService() : profile.getHost() + ":" + profile.getPort() + "/" + profile.getService();
        VectorFile file = VectorGdal.inspect(gpkg, setup);
        VectorRequest req = new VectorRequest().layer("orte").route(VectorRequest.Route.GDAL).gdalDatabase(db);

        // 1. GDAL legt die Tabelle selbst an
        Rec a = run(runner, setup, file, VectorTarget.fresh(T_GDAL), req, user, password);
        check("GDAL direkt, neue Tabelle (" + loader.label() + "): " + say(a), ok(a) && a.outcome.isCommitted());
        boolean leaked = false;
        for (String line : a.lines) {
            leaked |= line.contains(new String(password));
        }
        check("Das Passwort steht in keiner Zeile des Protokolls", !leaked);
        if (ok(a)) {
            Rows probe = query(runner, VectorSql.targetProbe(T_GDAL));
            StringBuilder cols = new StringBuilder();
            for (String[] r : probe.rows) {
                if ("C".equals(r[0])) {
                    cols.append(cols.length() == 0 ? "" : ", ").append(r[1]).append(' ').append(r[2]);
                }
            }
            VectorTarget made = VectorTarget.existing(T_GDAL, probe.rows);
            note("So hat GDAL die Tabelle angelegt: " + cols);
            check("  … mit dem Schlüssel ID (Einstellung OCI_FID) und der Geometriespalte GEOM", made.exists()
                    && made.getColumns().containsKey("ID") && "GEOM".equals(made.getGeometryColumn()));
            check("  … Metadaten " + (made.hasMetadata() ? "eingetragen" : "fehlen") + ", Spatial-Index " + (made.hasIndex() ? "angelegt" : "fehlt"),
                    made.hasMetadata() && made.hasIndex());
            Rows rows = query(runner, "SELECT COUNT(*), MIN(t.id), MAX(t.id), MAX(t.geom.sdo_srid), MAX(CASE WHEN t.name = 'Lübeck' THEN 1 ELSE 0 END), "
                    + "MAX(CASE WHEN t.name = 'Lübeck' THEN SDO_GEOM.SDO_MIN_MBR_ORDINATE(t.geom, 1) END) FROM " + T_GDAL + " t");
            check("  … Inhalt: " + (rows.error != null ? rows.error : rows.rows.get(0)[0] + " Zeilen, Schlüssel " + rows.rows.get(0)[1] + " bis "
                    + rows.rows.get(0)[2] + ", SRID " + rows.rows.get(0)[3] + ", Umlaut " + ("1".equals(rows.rows.get(0)[4]) ? "erhalten" : "verloren")),
                    rows.error == null && num(rows.rows.get(0)[0]) == 5 && num(rows.rows.get(0)[3]) == 25832 && "1".equals(rows.rows.get(0)[4])
                    && num(rows.rows.get(0)[5]) == 610000.5);
            check("  … das Programm bietet danach Sequence und Trigger als Skript an", a.outcome.getKeyScript() != null
                    && a.outcome.getKeyScript().contains("CREATE SEQUENCE " + T_GDAL + "_SEQ START WITH"));
            if (a.outcome.getKeyScript() != null && made.getColumns().containsKey("ID")) {
                List<String> ks = script(runner, a.outcome.getKeyScript(), null);
                List<String> ins = script(runner, "INSERT INTO " + T_GDAL + " (name) VALUES ('nachgetragen');", null);
                Rows mx = query(runner, "SELECT MAX(id), COUNT(*) FROM " + T_GDAL);
                check("  … und nach dem Skript vergibt der Trigger den nächsten Schlüssel: " + (mx.error == null ? mx.rows.get(0)[0] : mx.error)
                        + (ks.isEmpty() ? "" : "  " + ks) + (ins.isEmpty() ? "" : "  " + ins), ks.isEmpty() && ins.isEmpty() && mx.error == null
                        && num(mx.rows.get(0)[1]) == 6 && num(mx.rows.get(0)[0]) > num(rows.rows.get(0)[2]));
                script(runner, "ROLLBACK;", null);
            }
        }

        // 2. Eine Tabelle des Programms hat den Schlüssel ID NUMBER: Daran kann der Treiber von GDAL nicht anhängen
        //    (er hält ID für ein gewöhnliches Pflichtfeld). Der Plan muss das vorher sagen, statt GDAL scheitern zu lassen.
        Rows probe = query(runner, VectorSql.targetProbe(T_ORTE));
        VectorTarget own = VectorTarget.existing(T_ORTE, probe.rows);
        if (probe.error != null || !own.exists()) {
            note("Die Tabelle " + T_ORTE + " fehlt: Die Prüfung des Hindernisses entfällt");
        } else {
            VectorPlan plan = VectorPlan.build(file, own, req, setup, true, user);
            check("Tabelle mit Schlüssel ID NUMBER: Der Plan sperrt GDAL direkt und nennt den Grund: " + plan.getBlocker(), !own.isKeyInteger()
                    && !plan.isRunnable() && plan.getBlocker() != null && plan.getBlocker().contains("ganzzahlig erklärt")
                    && VectorPlan.build(file, own, new VectorRequest().layer("orte"), setup, true, user).isRunnable());
        }

        // 3. GDAL hängt an die Tabelle an, die es selbst angelegt hat (ID INTEGER), jetzt mit Sequence und Trigger
        Rows before = query(runner, "SELECT COUNT(*), NVL(MAX(id), 0) FROM " + T_GDAL);
        Rows probe2 = query(runner, VectorSql.targetProbe(T_GDAL));
        VectorTarget made = VectorTarget.existing(T_GDAL, probe2.rows);
        if (!ok(a) || before.error != null || !made.exists()) {
            note("Die Tabelle " + T_GDAL + " fehlt: Das Anhängen über GDAL entfällt");
            return;
        }
        check("Die von GDAL angelegte Tabelle gilt als Ziel für beide Wege: Schlüssel " + made.getIdColumn() + " ganzzahlig, Trigger "
                + (made.isKeyByTrigger() ? "da" : "fehlt"), made.isKeyInteger() && made.problem(VectorRequest.Route.GDAL) == null
                && made.problem(VectorRequest.Route.SESSION) == null);
        Rec b = run(runner, setup, file, made, req, user, password);
        Rows after = query(runner, "SELECT c.n, c.m, c.d, (SELECT MAX(s.last_number) FROM user_sequences s WHERE s.sequence_name = '"
                + T_GDAL + "_SEQ') FROM (SELECT COUNT(*) AS n, MAX(id) AS m, COUNT(DISTINCT id) AS d FROM " + T_GDAL + ") c");
        String state = after.error != null ? after.error : after.rows.get(0)[0] + " Zeilen (vorher " + before.rows.get(0)[0]
                + "), größter Schlüssel " + after.rows.get(0)[1] + ", Sequence steht bei " + after.rows.get(0)[3];
        check("GDAL direkt, anhängen an eine Tabelle mit ganzzahligem Schlüssel, Sequence und Trigger: " + say(b) + "; " + state, ok(b)
                && after.error == null && num(after.rows.get(0)[0]) == num(before.rows.get(0)[0]) + 5
                && num(after.rows.get(0)[2]) == num(after.rows.get(0)[0]));
        if (ok(b) && after.error == null) {
            boolean lag = num(after.rows.get(0)[3]) <= num(after.rows.get(0)[1]);
            note(lag ? "GDAL hat die Schlüssel selbst vergeben; die Sequence steht dahinter" : "Die Schlüssel kamen aus Sequence und Trigger");
            check("  … steht die Sequence hinter dem größten Schlüssel, bietet das Programm das Skript zum Nachziehen an",
                    !lag || (b.outcome.getKeyScript() != null && b.outcome.getKeyScript().contains("ALTER SEQUENCE " + T_GDAL + "_SEQ RESTART")));
            if (lag && b.outcome.getKeyScript() != null) {
                List<String> ks = script(runner, b.outcome.getKeyScript(), null);
                List<String> ins = script(runner, "INSERT INTO " + T_GDAL + " (name) VALUES ('nachgetragen');", null);
                Rows mx = query(runner, "SELECT MAX(id) FROM " + T_GDAL);
                check("  … und danach vergibt der Trigger wieder den nächsten Schlüssel: " + (mx.error == null ? mx.rows.get(0)[0] : mx.error)
                        + (ks.isEmpty() ? "" : "  " + ks) + (ins.isEmpty() ? "" : "  " + ins), ks.isEmpty() && ins.isEmpty()
                        && mx.error == null && num(mx.rows.get(0)[0]) == num(after.rows.get(0)[1]) + 1);
                script(runner, "ROLLBACK;", null);
            }
        }
    }
}
