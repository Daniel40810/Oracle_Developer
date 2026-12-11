package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterGdal;
import com.dan.oradev.raster.RasterImport;
import com.dan.oradev.raster.RasterPlan;
import com.dan.oradev.raster.RasterRequest;
import com.dan.oradev.raster.RasterSql;
import com.dan.oradev.raster.RasterTarget;
import com.dan.oradev.raster.TiffTags;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.Settings;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 8 gegen das echte GDAL und die echte Datenbank dieses Rechners.
 *
 * <p>Teil 1 braucht nur GDAL: Installationen finden, jede mit ihrer eigenen
 * Umgebung befragen, eine Testdatei von jeder lesen lassen, umwandeln und
 * umrechnen.</p>
 *
 * <p>Teil 2 braucht die Datenbank. Aufruf mit dem Namen eines gespeicherten
 * Verbindungsprofils; ohne Angabe fragt der Lauf, sobald es mehrere gibt.
 * Das Passwort wird abgefragt.
 * Erst liest der Lauf nur: Katalog, Einzelheiten und Prüfung der vorhandenen
 * GeoRaster. Dann fragt er, ob er schreiben darf: Er legt die Tabelle
 * {@code ORADEV_P8_CHECK} samt Rasterdatentabelle, Sequence und Trigger an,
 * lädt ein kleines Raster über die Sitzung und eines über den GDAL-Treiber,
 * prüft Lage und SRID und entfernt am Ende alles wieder. Wer ablehnt,
 * bekommt nur den lesenden Teil.</p>
 */
public final class Phase8Check {

    private static final String TABLE = "ORADEV_P8_CHECK";
    private static final int WIDTH = 600;
    private static final int HEIGHT = 400;
    private static final double ORIGIN_X = 620000;
    private static final double ORIGIN_Y = 5990000;
    private static final double CELL = 10;

    private static int passed;
    private static int failed;

    private Phase8Check() { }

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

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("oradev-check8").toFile();
        File tif = new File(dir, "oradev_check.tif");
        TestTiff.writeFloat(tif, WIDTH, HEIGHT, ORIGIN_X, ORIGIN_Y, CELL, 25832, -9999.0);

        GdalSetup setup = new GdalSetup(new Settings());
        gdal(setup, dir, tif);

        char[][] password = new char[1][];
        ConnectionProfile[] profile = new ConnectionProfile[1];
        OraSession session = connect(args, password, profile);
        SqlRunner runner = null;
        if (session == null) {
            note("Ohne Datenbank: Katalog und Import übersprungen");
        } else {
            runner = new SqlRunner(session);
            try {
                catalog(runner);
                if (mayWrite()) {
                    imports(runner, setup, dir, tif, profile[0], password[0]);
                } else {
                    note("Schreibender Teil abgelehnt: kein Import geprüft");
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

    // ------------------------------------------------------------------ Teil 1: GDAL

    private static boolean near(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static void gdal(GdalSetup setup, File dir, File tif) throws Exception {
        System.out.println("GDAL-Installationen dieses Rechners");
        setup.scan();
        List<GdalInstall> installs = setup.getInstalls();
        if (installs.isEmpty()) {
            note("Kein GDAL gefunden. Der Import über die Sitzung geht für TIFF auch ohne; die GDAL-Prüfungen entfallen.");
            RasterFile own = RasterGdal.inspect(tif, setup);
            check("Ohne GDAL liest das Programm die Testdatei aus dem TIFF-Kopf: " + own.summary(), own.getEpsg() == 25832);
            return;
        }
        for (GdalInstall g : installs) {
            System.out.println("        " + g.label() + (g.hasGeoRaster() ? ", GeoRaster" : "") + (g.hasOci() ? ", OCI" : "")
                    + (g.hasNewCli() ? ", neues gdal" : "") + (g.getWarnings().isEmpty() ? "" : "  Hinweise: " + g.getWarnings()));
        }
        List<String> env = setup.environmentNotes(System.getenv());
        if (!env.isEmpty()) {
            note("Systemweit gesetzt: " + env + ". Das Programm setzt diese Variablen je Lauf selbst.");
        }
        for (GdalInstall g : installs) {
            check(g.label() + " antwortet mit Version und Treiberliste" + (g.getProblem() == null ? "" : ": " + g.getProblem()),
                    g.isUsable() && !g.getVersion().isEmpty() && g.raster("GTiff") != null);
            check(g.label() + " findet mit eigener Umgebung seine PROJ-Datenbank",
                    !g.getWarnings().contains("PROJ-Datenbank nicht gefunden"));
        }
        GdalInstall conv = setup.converter();
        GdalInstall loader = setup.loader();
        note("Auskunft und Vorstufe: " + (conv == null ? "keine" : conv.label()) + "; Laden in GeoRaster: "
                + (loader == null ? "keine Installation mit benutzbarem Treiber" : loader.label()));

        System.out.println("Datei-Auskunft");
        RasterFile head = TiffTags.read(tif);
        for (GdalInstall g : installs) {
            if (!g.isUsable()) {
                continue;
            }
            GdalRun.Result r = GdalRun.capture(RasterGdal.info(g, tif), setup.othersOf(g), 60000);
            RasterFile info = null;
            String problem = r.problem();
            if (r.isOk()) {
                try {
                    info = RasterFile.fromGdalJson(tif, r.getOut(), "GDAL " + g.getVersion());
                } catch (IllegalArgumentException ex) {
                    problem = ex.getMessage();
                }
            }
            double[] gt = info == null ? null : info.getGeoTransform();
            check("gdalinfo -json von " + g.label() + " wird richtig gelesen: " + (info == null ? problem : info.summary()),
                    info != null && info.getWidth() == WIDTH && info.getHeight() == HEIGHT && "Float32".equals(info.getCellType())
                            && info.getEpsg() == 25832 && info.getNoData() != null && info.getNoData() == -9999.0
                            && gt != null && gt[0] == ORIGIN_X && gt[1] == CELL && gt[3] == ORIGIN_Y && gt[5] == -CELL
                            && info.isPlainTiff());
        }
        check("Der eigene Blick in den TIFF-Kopf sieht dasselbe: " + head.summary(), head.getEpsg() == 25832
                && head.getGeoTransform()[0] == ORIGIN_X && head.getGeoTransform()[5] == -CELL && head.isPlainTiff());

        if (conv == null) {
            return;
        }
        System.out.println("Vorstufe");
        File packed = new File(dir, "oradev_gepackt.tif");
        GdalRun.Result r1 = GdalRun.capture(RasterGdal.prepare(conv, tif, packed, new RasterRequest(), false),
                setup.othersOf(conv), 120000);
        RasterFile packedInfo = r1.isOk() ? RasterGdal.inspect(packed, setup) : null;
        check("Umwandeln in ein komprimiertes, gekacheltes GeoTIFF; die Auskunft erkennt beides: "
                + (packedInfo == null ? r1.problem() : packedInfo.summary()), packedInfo != null && packedInfo.isCompressed()
                && packedInfo.isTiled() && !packedInfo.isPlainTiff());
        RasterFile packedHead = packed.isFile() ? TiffTags.read(packed) : null;
        check("Der TIFF-Kopf sagt über diese Datei dasselbe wie GDAL", packedHead != null && packedInfo != null
                && packedHead.isCompressed() == packedInfo.isCompressed() && packedHead.isTiled() == packedInfo.isTiled()
                && packedHead.getEpsg() == packedInfo.getEpsg());

        final File plain = new File(dir, "oradev_schlicht.tif");
        final List<Integer> percents = new ArrayList<Integer>();
        final GdalRun.Result[] done = new GdalRun.Result[1];
        final GdalCommand back = RasterGdal.prepare(conv, packed, plain, new RasterRequest(), true);
        final List<File> others = setup.othersOf(conv);
        SwingUtilities.invokeAndWait(() -> GdalRun.start(back, others, new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) { }

            @Override
            public void progress(int percent) {
                percents.add(percent);
            }

            @Override
            public void finished(GdalRun.Result result) {
                done[0] = result;
            }
        }));
        boolean finished = waitFor(() -> done[0] != null, 120000);
        RasterFile plainInfo = finished && done[0].isOk() ? TiffTags.read(plain) : null;
        check("Zurück in die schlichte Form, mit Fortschritt bis 100: " + (plainInfo == null
                ? (done[0] == null ? "keine Antwort" : done[0].problem()) : plainInfo.summary()), plainInfo != null
                && plainInfo.isPlainTiff() && !percents.isEmpty() && percents.get(percents.size() - 1) == 100);

        File warped = new File(dir, "oradev_wgs84.tif");
        GdalRun.Result r3 = GdalRun.capture(RasterGdal.prepare(conv, tif, warped, new RasterRequest().targetEpsg(4326), true),
                setup.othersOf(conv), 120000);
        RasterFile w = r3.isOk() ? RasterGdal.inspect(warped, setup) : null;
        double[] e = w == null ? null : w.getExtent();
        check("Umrechnen nach EPSG:4326: " + (w == null ? r3.problem() : w.summary() + ", Länge " + RasterFile.plain(e[0])
                + " bis " + RasterFile.plain(e[2])), w != null && w.getEpsg() == 4326 && e[0] > 10 && e[2] < 12 && e[1] > 53
                && e[3] < 55);
    }

    // ------------------------------------------------------------------ Teil 2: Datenbank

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

    /**
     * Das Profil, gegen das geprüft wird: das genannte; ohne Angabe das
     * einzige; bei mehreren fragt der Lauf, statt still das erste zu nehmen.
     */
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
                "Phase 8: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }

    private static boolean mayWrite() {
        String text = "Der Prüflauf möchte jetzt schreiben:\n\n"
                + "Er legt die Tabelle " + TABLE + " mit " + TABLE + "_RDT, Sequence und Trigger an,\n"
                + "lädt zwei kleine Raster hinein und entfernt am Ende alles wieder.\n"
                + "Gibt es " + TABLE + " schon (Rest eines abgebrochenen Laufs), wird sie vorher entfernt.\n\n"
                + "Fortfahren?";
        if (System.console() != null) {
            String a = System.console().readLine("%s [j/N] ", text.replace("\n\n", "\n"));
            return a != null && a.trim().toLowerCase().startsWith("j");
        }
        return JOptionPane.showConfirmDialog(null, text, "Phase 8: Import prüfen", JOptionPane.YES_NO_OPTION,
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

    /** Führt ein Skript aus; liefert die Fehlermeldungen, leer bei Erfolg. */
    private static List<String> script(SqlRunner runner, String text) throws Exception {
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
            public void resultSet(ResultCursor cursor) { }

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

    private static void catalog(SqlRunner runner) throws Exception {
        System.out.println("Katalog der vorhandenen GeoRaster (nur lesend)");
        Rows list = query(runner, RasterSql.catalogList());
        check("Die Katalogabfrage läuft" + (list.error == null ? ": " + list.rows.size() + " GeoRaster-Spalten" : ": " + list.error),
                list.error == null);
        if (list.error != null) {
            return;
        }
        int shown = 0;
        for (String[] row : list.rows) {
            if (TABLE.equals(row[0]) || shown >= 3) {
                continue;
            }
            shown++;
            System.out.println("        " + row[0] + "." + row[1] + ": " + row[2] + " Raster, RDT " + row[3]);
            Rows probe = query(runner, RasterSql.targetProbe(row[0], row[1]));
            RasterTarget t = probe.error == null ? RasterTarget.existing(row[0], row[1], probe.rows) : null;
            check("Zielbeschreibung von " + row[0] + (t == null ? ": " + probe.error : ": Schlüssel " + t.getIdColumn()
                    + (t.isKeyByTrigger() ? " aus Trigger" : " als größter Wert plus eins") + ", RDT " + t.getRdt()
                    + (t.problem() == null ? "" : "  (" + t.problem() + ")")), t != null && probe.error == null);
            if (t == null || t.problem() != null) {
                continue;
            }
            Rows details = query(runner, RasterSql.details(t));
            check("Einzelheiten von " + row[0] + (details.error == null ? ": " + details.rows.size() + " Zeilen" : ": " + details.error),
                    details.error == null);
            if (details.error == null) {
                for (int i = 0; i < Math.min(8, details.rows.size()); i++) {
                    System.out.println("          " + Arrays.toString(details.rows.get(i)));
                }
            }
            Rows valid = query(runner, RasterSql.validate(t));
            check("Prüfung von " + row[0] + (valid.error == null ? " läuft" : ": " + valid.error), valid.error == null);
        }
        if (shown == 0) {
            note("Noch keine Tabelle mit GeoRaster im Schema");
        }
    }

    private static final class ImpRec implements RasterImport.Listener {
        final List<String> lines = new ArrayList<String>();
        RasterImport.Outcome outcome;
        /** Bei einer Gegenprobe ist der Fehler das erwartete Ergebnis: Dann erscheint er nicht als Fehlertext. */
        boolean quiet;

        @Override
        public void step(int index, int total, String title) {
            if (!quiet) {
                System.out.println("        Schritt " + index + " von " + total + ": " + title);
            }
        }

        @Override
        public void line(String text, boolean error) {
            lines.add(text);
            if (error && !quiet) {
                System.out.println("        " + text);
            }
        }

        @Override
        public void progress(int percent) { }

        @Override
        public void finished(RasterImport.Outcome o) {
            outcome = o;
        }
    }

    private static ImpRec runImport(final SqlRunner runner, final GdalSetup setup, final RasterFile file, final RasterTarget target,
                                    final RasterRequest req, final String user, final char[] password) throws Exception {
        return runImport(runner, setup, file, target, req, user, password, false);
    }

    private static ImpRec runImport(final SqlRunner runner, final GdalSetup setup, final RasterFile file, final RasterTarget target,
                                    final RasterRequest req, final String user, final char[] password, boolean quiet)
            throws Exception {
        final ImpRec rec = new ImpRec();
        rec.quiet = quiet;
        SwingUtilities.invokeAndWait(() -> {
            RasterPlan plan = RasterPlan.build(file, target, req, setup, true, user);
            if (!plan.isRunnable()) {
                rec.outcome = null;
                rec.lines.add("Plan nicht lauffähig: " + plan.getBlocker());
            }
            RasterImport.start(new RasterImport.Host() {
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

    /** SRID, Georeferenz, Zelltiefe, Pyramiden, Gültigkeit und die Ausdehnung eines geladenen Rasters. */
    private static String facts(String id) {
        return "SELECT SDO_GEOR.getModelSRID(t.RASTER), SDO_GEOR.isSpatialReferenced(t.RASTER),\n"
                + "       SDO_GEOR.getCellDepth(t.RASTER), SDO_GEOR.getPyramidMaxLevel(t.RASTER),\n"
                + "       SDO_GEOR.validateGeoRaster(t.RASTER),\n"
                + "       SDO_GEOM.SDO_MIN_MBR_ORDINATE(t.RASTER.spatialExtent, 1), SDO_GEOM.SDO_MIN_MBR_ORDINATE(t.RASTER.spatialExtent, 2),\n"
                + "       SDO_GEOM.SDO_MAX_MBR_ORDINATE(t.RASTER.spatialExtent, 1), SDO_GEOM.SDO_MAX_MBR_ORDINATE(t.RASTER.spatialExtent, 2)\n"
                + "FROM " + TABLE + " t WHERE t.ID = " + id;
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s == null ? "" : s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static void verify(SqlRunner runner, String id, String how, boolean extentExpected) throws Exception {
        Rows f = query(runner, facts(id));
        if (f.error != null || f.rows.isEmpty()) {
            check(how + ": Das geladene Raster lässt sich befragen" + (f.error == null ? "" : ": " + f.error), false);
            return;
        }
        String[] r = f.rows.get(0);
        check(how + ": SRID 25832, georeferenziert, 32 Bit, gültig: " + Arrays.toString(Arrays.copyOf(r, 5)),
                "25832".equals(r[0]) && "TRUE".equalsIgnoreCase(r[1]) && r[2] != null && r[2].startsWith("32")
                        && "TRUE".equalsIgnoreCase(r[4]));
        note(how + ": höchste Pyramidenstufe " + r[3]);
        if (!extentExpected) {
            return;
        }
        double minX = num(r[5]);
        double minY = num(r[6]);
        double maxX = num(r[7]);
        double maxY = num(r[8]);
        Rows more = query(runner, "SELECT (SELECT COUNT(*) FROM TABLE(SDO_GEOR.getNODATA(t.RASTER, 0)))\n"
                + "     + (SELECT COUNT(*) FROM TABLE(SDO_GEOR.getNODATA(t.RASTER, 1))), t.NAME\n"
                + "FROM " + TABLE + " t WHERE t.ID = " + id);
        check(how + ": Der NODATA-Wert der Datei ist am Raster eingetragen" + (more.error == null ? "" : ": " + more.error),
                more.error == null && !more.rows.isEmpty() && num(more.rows.get(0)[0]) > 0);
        check(how + ": Der Name mit Umlaut ist unversehrt angekommen: " + (more.error == null && !more.rows.isEmpty()
                ? more.rows.get(0)[1] : ""), more.error == null && !more.rows.isEmpty() && more.rows.get(0)[1] != null
                && more.rows.get(0)[1].startsWith("Prüflauf"));
        boolean exact = near(minX, ORIGIN_X, 0.01) && near(maxY, ORIGIN_Y, 0.01) && near(maxX, ORIGIN_X + WIDTH * CELL, 0.01)
                && near(minY, ORIGIN_Y - HEIGHT * CELL, 0.01);
        boolean half = near(Math.abs(minX - ORIGIN_X), CELL / 2, 0.01) || near(Math.abs(maxY - ORIGIN_Y), CELL / 2, 0.01);
        check(how + ": Die Ausdehnung in der Datenbank ist die der Datei: X " + RasterFile.plain(minX) + " bis " + RasterFile.plain(maxX)
                + ", Y " + RasterFile.plain(minY) + " bis " + RasterFile.plain(maxY)
                + (half ? "  (um eine halbe Zelle verschoben: Bezugspunkt der Georeferenz stimmt nicht)" : ""), exact);
    }

    private static void imports(SqlRunner runner, GdalSetup setup, File dir, File tif, ConnectionProfile profile, char[] password)
            throws Exception {
        System.out.println("Import (schreibend, in " + TABLE + ")");
        String user = profile.getUser();
        // Rest eines abgebrochenen Laufs
        script(runner, "DROP TABLE " + TABLE + " PURGE;\nDROP TABLE " + TABLE + "_RDT PURGE;\nDROP SEQUENCE " + TABLE + "_SEQ;\n");
        try {
            List<String> errors = script(runner, RasterSql.createScript(RasterTarget.fresh(TABLE)));
            check("Das Skript „Tabelle anlegen“ läuft fehlerfrei" + (errors.isEmpty() ? "" : ": " + errors), errors.isEmpty());
            if (!errors.isEmpty()) {
                if (errors.toString().contains("ORA-00902")) {
                    note("ORA-00902 heißt hier: Dieses Schema kennt den Typ SDO_GEORASTER nicht. "
                            + "Gegen ein Schema prüfen, das GeoRaster benutzt.");
                }
                return;
            }
            Rows probe = query(runner, RasterSql.targetProbe(TABLE, "RASTER"));
            RasterTarget target = probe.error == null ? RasterTarget.typed(TABLE, probe.rows) : null;
            check("Danach kennt das Programm die Tabelle als Ziel mit eigenem Schlüssel und vorhandener RDT"
                    + (probe.error == null ? "" : ": " + probe.error), target != null && target.exists() && target.rdtExists()
                    && target.isKeyByTrigger() && "ID".equals(target.getIdColumn()) && target.problem() == null);
            if (target == null || target.problem() != null) {
                return;
            }
            RasterFile file = RasterGdal.inspect(tif, setup);

            RasterRequest viaSession = new RasterRequest().name("Prüflauf Sitzung").srid(25832).pyramid(true)
                    .resampling(RasterRequest.Resampling.BILINEAR);
            ImpRec a = runImport(runner, setup, file, target, viaSession, user, null);
            check("Import über die Sitzung: " + (a.outcome == null ? a.lines : a.outcome.getMessage()), a.outcome != null
                    && a.outcome.isOk() && a.outcome.getId() != null);
            if (a.outcome != null && a.outcome.isOk()) {
                verify(runner, a.outcome.getId(), "Über die Sitzung", true);
            }
            List<String> commit = script(runner, "COMMIT;");
            check("Festschreiben danach" + (commit.isEmpty() ? "" : ": " + commit), commit.isEmpty());

            // zur Auskunft: Verträgt die Datenbank auch ein komprimiertes, gekacheltes TIFF ohne Vorstufe?
            File packed = new File(dir, "oradev_gepackt.tif");
            if (packed.isFile()) {
                RasterFile packedInfo = RasterGdal.inspect(packed, setup);
                ImpRec p = runImport(runner, setup, packedInfo, target, new RasterRequest().name("Prüflauf gepackt").srid(25832),
                        user, null, true);
                String why = p.outcome == null ? "keine Antwort" : p.outcome.getMessage();
                note("Gegenprobe, kein Fehler des Laufs: ein komprimiertes, gekacheltes TIFF ohne Vorstufe. "
                        + (p.outcome != null && p.outcome.isOk() ? "Oracle liest es direkt."
                        : why.contains("IMG-00705") ? "Oracle lehnt es wie erwartet ab (ORA-13464, IMG-00705); dafür ist die Vorstufe da."
                        : "Oracle lehnt es ab: " + why));
                script(runner, p.outcome != null && p.outcome.isOk() ? "COMMIT;" : "ROLLBACK;");
            }

            GdalInstall loader = setup.loader();
            if (loader == null) {
                note("Keine Installation mit GeoRaster-Treiber: Der GDAL-Weg entfällt");
            } else if (!RasterGdal.passwordFitsDriver(password)) {
                note("Das Passwort enthält ein Trennzeichen des Treibers (/ @ , Anführungszeichen, Leerraum): Der GDAL-Weg entfällt");
            } else {
                // erst ohne tnsnames.ora, dann über den Namen des Dienstes als Alias
                String easy = profile.getHost() + ":" + profile.getPort() + "/" + profile.getService();
                String[] databases = profile.isSid() ? new String[] {profile.getService()} : new String[] {easy, profile.getService()};
                ImpRec g = null;
                String worked = null;
                for (String db : databases) {
                    RasterRequest viaGdal = new RasterRequest().route(RasterRequest.Route.GDAL).gdalDatabase(db)
                            .name("Prüflauf GDAL").srid(25832).pyramid(true).resampling(RasterRequest.Resampling.BILINEAR);
                    g = runImport(runner, setup, file, target, viaGdal, user, password);
                    if (g.outcome != null && g.outcome.isOk()) {
                        worked = db;
                        break;
                    }
                    note("GDAL über „" + db + "“: " + (g.outcome == null ? "keine Antwort" : g.outcome.getMessage()));
                }
                check("Import über den GDAL-Treiber (" + loader.label() + ")" + (worked == null ? "" : ", Datenbank als „" + worked
                        + "“: " + g.outcome.getMessage()), worked != null);
                check("GDAL meldet beim Laden keinen Fehler" + (g.outcome == null || !g.outcome.hasWarnings() ? ""
                        : ": " + g.outcome.getWarnings()), worked != null && !g.outcome.hasWarnings());
                boolean leaked = false;
                String pw = new String(password);
                for (String l : g.lines) {
                    leaked |= l.contains(pw);
                }
                check("Im Verlauf steht das Passwort nirgends", !leaked);
                if (worked != null && g.outcome.getId() != null) {
                    verify(runner, g.outcome.getId(), "Über GDAL", true);
                }
            }
            Rows count = query(runner, "SELECT COUNT(*) FROM " + TABLE);
            note("Raster in " + TABLE + " vor dem Aufräumen: " + (count.error == null ? count.rows.get(0)[0] : count.error));
        } finally {
            List<String> drop = script(runner, "DROP TABLE " + TABLE + " PURGE;\nDROP TABLE " + TABLE + "_RDT PURGE;\nDROP SEQUENCE "
                    + TABLE + "_SEQ;\n");
            Rows left = query(runner, "SELECT COUNT(*) FROM user_sdo_geor_sysdata WHERE table_name = '" + TABLE + "'");
            Rows tables = query(runner, "SELECT COUNT(*) FROM user_objects WHERE object_name IN ('" + TABLE + "', '" + TABLE
                    + "_RDT', '" + TABLE + "_SEQ', '" + TABLE + "_BI')");
            check("Aufgeräumt: Tabelle, RDT, Sequence und Trigger sind wieder weg" + (drop.isEmpty() ? "" : "  " + drop),
                    left.error == null && "0".equals(left.rows.get(0)[0]) && tables.error == null && "0".equals(tables.rows.get(0)[0]));
        }
    }
}
