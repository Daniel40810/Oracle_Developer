package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.RasterLayer;
import com.dan.oradev.raster.CellType;
import com.dan.oradev.raster.FileRasterSource;
import com.dan.oradev.raster.GeoRasterSource;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterGdal;
import com.dan.oradev.raster.RasterGrid;
import com.dan.oradev.raster.RasterImport;
import com.dan.oradev.raster.RasterMeta;
import com.dan.oradev.raster.RasterPlan;
import com.dan.oradev.raster.RasterRef;
import com.dan.oradev.raster.RasterRequest;
import com.dan.oradev.raster.RasterSource;
import com.dan.oradev.raster.RasterSql;
import com.dan.oradev.raster.RasterTarget;
import com.dan.oradev.raster.TiffTags;
import com.dan.oradev.sql.Cell;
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
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 9 gegen die echte Datenbank und das echte GDAL dieses Rechners:
 * Liest die Karte die Zellen eines GeoRaster richtig, und legt sie sie an die
 * richtige Stelle?
 *
 * <p>Teil 1 braucht keine Datenbank: Dateien als Quelle der Karte, direkt und
 * über GDAL.</p>
 *
 * <p>Teil 2 liest nur: die vorhandenen GeoRaster des Schemas, so wie die
 * Karte sie öffnet.</p>
 *
 * <p>Teil 3 fragt, ob er schreiben darf. Er legt die Tabelle
 * {@code ORADEV_P9_CHECK} an, lädt Raster mit bekanntem Inhalt hinein und
 * vergleicht, was die Karte liest, Zelle für Zelle mit dem, was in der Datei
 * stand: auf Stufe 0 und in den Pyramiden. Das klärt, was die Dokumentation
 * von Oracle offen lässt (Bytefolge, Reihenfolge der Bänder, Zellfenster
 * einer Pyramidenstufe). Am Ende entfernt er alles wieder.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils; ohne Angabe
 * fragt der Lauf, sobald es mehrere gibt.</p>
 */
public final class Phase9Check {

    private static final String TABLE = "ORADEV_P9_CHECK";
    private static final int WIDTH = 600;
    private static final int HEIGHT = 400;
    private static final double ORIGIN_X = 620000;
    private static final double ORIGIN_Y = 5990000;
    private static final double CELL = 10;

    private static int passed;
    private static int failed;

    private Phase9Check() { }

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
        File dir = Files.createTempDirectory("oradev-check9").toFile();
        File tif = new File(dir, "oradev_hoehe.tif");
        File rgb = new File(dir, "oradev_farbe.tif");
        File gray = new File(dir, "oradev_grau.tif");
        TestTiff.writeFloat(tif, WIDTH, HEIGHT, ORIGIN_X, ORIGIN_Y, CELL, 25832, -9999.0);
        TestTiff.writeRgb(rgb, 300, 200, ORIGIN_X + 1000, ORIGIN_Y - 1000, CELL, 25832);
        TestTiff.writeByte(gray, 200, 100, ORIGIN_X + 2000, ORIGIN_Y - 1500, CELL, 25832);

        GdalSetup setup = new GdalSetup(new Settings());
        setup.scan();
        files(setup, dir, tif);

        char[][] password = new char[1][];
        ConnectionProfile[] profile = new ConnectionProfile[1];
        OraSession session = connect(args, password, profile);
        SqlRunner runner = null;
        if (session == null) {
            note("Ohne Datenbank: Die GeoRaster-Prüfungen entfallen");
        } else {
            runner = new SqlRunner(session);
            try {
                existing(runner);
                if (mayWrite()) {
                    known(runner, setup, tif, rgb, gray, profile[0], password[0]);
                } else {
                    note("Schreibender Teil abgelehnt: kein Vergleich mit bekannten Zellwerten");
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

    // ------------------------------------------------------------------ Hilfen zum Lesen

    /** Der Wert, den {@link TestTiff#writeFloat} in eine Zelle schreibt. */
    private static float hill(double x, double y) {
        double dx = (x - WIDTH / 2.0) / WIDTH;
        double dy = (y - HEIGHT / 2.0) / HEIGHT;
        return (float) (120 * Math.exp(-6 * (dx * dx + dy * dy)));
    }

    private static final class Got implements RasterSource.Callback {
        RasterGrid grid;
        String problem;
        boolean done;
        long millis;

        @Override
        public void done(RasterGrid g) {
            grid = g;
            done = true;
        }

        @Override
        public void failed(String p) {
            problem = p;
            done = true;
        }
    }

    private static Got read(final RasterSource s, final int level, final double x0, final double y0, final double x1, final double y1)
            throws Exception {
        final Got got = new Got();
        long start = System.currentTimeMillis();
        SwingUtilities.invokeAndWait(() -> s.read(level, x0, y0, x1, y1, got));
        waitFor(() -> got.done, 300000);
        got.millis = System.currentTimeMillis() - start;
        if (!got.done) {
            got.problem = "keine Antwort in fünf Minuten";
        }
        return got;
    }

    private static Got readAll(RasterSource s, int level) throws Exception {
        RasterMeta m = s.getMeta();
        return read(s, level, m.getMinX(), m.getMinY(), m.getMaxX(), m.getMaxY());
    }

    private static String size(RasterGrid g) {
        return g == null ? "nichts" : g.getCols() + " × " + g.getRows();
    }

    private static boolean near(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static String f(double v) {
        return RasterFile.plain(Math.round(v * 1000) / 1000.0);
    }

    // ------------------------------------------------------------------ Teil 1: Dateien

    private static Object[] openFile(File file, RasterFile info, GdalSetup setup, int epsg) throws Exception {
        final Object[] result = new Object[2];
        FileRasterSource.open(file, info, setup, epsg, new FileRasterSource.OpenCallback() {
            @Override
            public void opened(FileRasterSource source) {
                result[0] = source;
            }

            @Override
            public void failed(String problem) {
                result[1] = problem;
            }
        });
        waitFor(() -> result[0] != null || result[1] != null, 300000);
        return result;
    }

    /** Vergleicht alle Zellen eines Ausschnitts auf Stufe 0 mit der geschriebenen Funktion; liefert die Zahl der Abweichungen. */
    private static int mismatches(RasterGrid g, int col0, int row0) {
        int bad = 0;
        for (int r = 0; r < g.getRows(); r++) {
            for (int c = 0; c < g.getCols(); c++) {
                int x = col0 + c;
                int y = row0 + r;
                float want = x < 2 && y < 2 ? -9999f : hill(x, y);
                if (g.value(0, r, c) != want) {
                    bad++;
                }
            }
        }
        return bad;
    }

    private static void files(GdalSetup setup, File dir, File tif) throws Exception {
        System.out.println("Dateien als Quelle der Karte");
        RasterFile info = TiffTags.read(tif);
        Object[] o = openFile(tif, info, null, 0);
        FileRasterSource direct = (FileRasterSource) o[0];
        check("Das schlichte GeoTIFF öffnet ohne GDAL" + (direct == null ? ": " + o[1] : ": " + direct.getMeta().summary()),
                direct != null && !direct.isConverted());
        if (direct != null) {
            Got all = readAll(direct, 0);
            check("Alle " + WIDTH * HEIGHT + " Zellen stimmen mit der Datei überein (" + all.millis + " ms)", all.grid != null
                    && all.grid.getCols() == WIDTH && all.grid.getRows() == HEIGHT && mismatches(all.grid, 0, 0) == 0);
            direct.dispose();
        }
        GdalInstall conv = setup.converter();
        if (conv == null) {
            note("Kein GDAL gefunden: Komprimierte Dateien und das Umrechnen entfallen");
            return;
        }
        File packed = new File(dir, "oradev_gepackt.tif");
        GdalRun.Result r1 = GdalRun.capture(RasterGdal.prepare(conv, tif, packed, new RasterRequest(), false),
                setup.othersOf(conv), 120000);
        if (!r1.isOk()) {
            check("GDAL schreibt die komprimierte Testdatei: " + r1.problem(), false);
            return;
        }
        RasterFile packedInfo = RasterGdal.inspect(packed, setup);
        Object[] p = openFile(packed, packedInfo, setup, 0);
        FileRasterSource viaGdal = (FileRasterSource) p[0];
        check("Ein komprimiertes, gekacheltes GeoTIFF kommt über " + conv.label() + " auf die Karte"
                + (viaGdal == null ? ": " + p[1] : " (" + viaGdal.getNote() + ")"), viaGdal != null && viaGdal.isConverted());
        if (viaGdal != null) {
            Got all = readAll(viaGdal, 0);
            check("Nach dem Umwandeln stimmen alle Zellen weiter mit der Datei überein", all.grid != null && all.grid.getCols() == WIDTH
                    && mismatches(all.grid, 0, 0) == 0 && viaGdal.getMeta().getMinX() == ORIGIN_X && viaGdal.getMeta().getMaxY() == ORIGIN_Y);
            Got coarse = readAll(viaGdal, 3);
            check("Stufe 3 liest jede achte Zelle: " + size(coarse.grid), coarse.grid != null && coarse.grid.getCols() == 75
                    && coarse.grid.getRows() == 50 && coarse.grid.value(0, 10, 20) == hill(160, 80));
            viaGdal.dispose();
        }
        Object[] w = openFile(tif, info, setup, 4326);
        FileRasterSource warped = (FileRasterSource) w[0];
        RasterMeta wm = warped == null ? null : warped.getMeta();
        check("Für eine Karte in Länge/Breite rechnet GDAL die Datei nach EPSG:4326 um" + (wm == null ? ": " + w[1]
                : ": " + wm.summary() + ", Länge " + f(wm.getMinX()) + " bis " + f(wm.getMaxX())), wm != null && wm.getSrid() == 4326
                && wm.getMinX() > 10 && wm.getMaxX() < 12 && wm.getMinY() > 53 && wm.getMaxY() < 55);
        if (warped != null) {
            Got mid = read(warped, 0, (wm.getMinX() + wm.getMaxX()) / 2 - wm.cellWidth() * 3, (wm.getMinY() + wm.getMaxY()) / 2
                    - wm.cellHeight() * 3, (wm.getMinX() + wm.getMaxX()) / 2 + wm.cellWidth() * 3, (wm.getMinY() + wm.getMaxY()) / 2
                    + wm.cellHeight() * 3);
            float v = mid.grid == null ? Float.NaN : mid.grid.value(0, mid.grid.getRows() / 2, mid.grid.getCols() / 2);
            check("Der Gipfel liegt auch umgerechnet in der Mitte: Wert " + f(v), mid.grid != null && v > 115 && v <= 120.5);
            warped.dispose();
        }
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
                "Phase 9: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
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
                + "lädt kleine Raster mit bekanntem Inhalt hinein, liest sie wie die Karte und\n"
                + "entfernt am Ende alles wieder.\n"
                + "Gibt es " + TABLE + " schon (Rest eines abgebrochenen Laufs), wird sie vorher entfernt.\n\n"
                + "Fortfahren?";
        if (System.console() != null) {
            String a = System.console().readLine("%s [j/N] ", text.replace("\n\n", "\n"));
            return a != null && a.trim().toLowerCase().startsWith("j");
        }
        return JOptionPane.showConfirmDialog(null, text, "Phase 9: Zellwerte prüfen", JOptionPane.YES_NO_OPTION,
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

    private static Object[] openRaster(final SqlRunner runner, final RasterRef ref) throws Exception {
        final Object[] result = new Object[2];
        SwingUtilities.invokeAndWait(() -> GeoRasterSource.open(runner, ref, null, new GeoRasterSource.OpenCallback() {
            @Override
            public void opened(GeoRasterSource source) {
                result[0] = source;
            }

            @Override
            public void failed(String problem) {
                result[1] = problem;
            }
        }));
        waitFor(() -> result[0] != null || result[1] != null, 120000);
        return result;
    }

    // ------------------------------------------------------------------ Teil 2: vorhandene GeoRaster

    private static int overviewLevel(RasterMeta m) {
        int level = 0;
        while ((Math.max(m.getCols(), m.getRows()) >> level) > 1024) {
            level++;
        }
        return level;
    }

    private static void existing(SqlRunner runner) throws Exception {
        System.out.println("Vorhandene GeoRaster, gelesen wie von der Karte (nur lesend)");
        Rows list = query(runner, RasterSql.catalogList());
        if (list.error != null) {
            check("Die Katalogabfrage läuft: " + list.error, false);
            return;
        }
        int tables = 0;
        for (String[] row : list.rows) {
            if (TABLE.equals(row[0]) || row[0].startsWith("ORADEV_P") || tables >= 3) {
                continue;
            }
            tables++;
            // erst der Weg des Grids: eine gewöhnliche Abfrage, deren Zellen sagen müssen, wo das Raster liegt
            ResultCursor[] cursor = new ResultCursor[1];
            List<String> errors = script(runner, "SELECT t.* FROM " + row[0] + " t;", cursor);
            int col = cursor[0] == null ? -1 : cursor[0].rasterColumn();
            int withRef = 0;
            int rows = cursor[0] == null ? 0 : cursor[0].getRowCount();
            List<RasterRef> refs = new ArrayList<RasterRef>();
            for (int i = 0; i < rows && col >= 0; i++) {
                Cell c = cursor[0].getRow(i)[col];
                if (c.isRaster()) {
                    withRef++;
                    refs.add(new RasterRef(c.getRasterTable(), c.getRasterId()));
                }
            }
            String refProblem = cursor[0] == null ? null : cursor[0].getRasterProblem();
            check("Abfrage auf " + row[0] + ": Die Zellen der Spalte " + row[1] + " tragen den Verweis auf ihr Raster (" + withRef
                    + " von " + rows + " Zeilen)" + (errors.isEmpty() ? "" : "  " + errors) + (refProblem == null ? ""
                    : "  Grund: " + refProblem), errors.isEmpty() && col >= 0 && rows > 0 && withRef > 0);
            if (withRef == 0 && col >= 0) {
                // ohne Verweis aus der Zelle: die Raster trotzdem prüfen, über die Spalten RDT und RASTER_ID
                Rows plain = query(runner, "SELECT t." + row[1] + ".rasterDataTable, t." + row[1] + ".rasterID FROM " + row[0] + " t");
                for (String[] r : plain.error == null ? plain.rows : new ArrayList<String[]>()) {
                    if (r[0] != null && r[1] != null) {
                        refs.add(new RasterRef(r[0], Long.parseLong(r[1].trim())));
                    }
                }
            }
            if (cursor[0] != null && rows > 0 && col >= 0) {
                System.out.println("          erste Zelle: " + cursor[0].getRow(0)[col].getText());
            }
            runner.closeCursor(cursor[0] == null ? null : cursor[0].getOwner());
            for (int i = 0; i < Math.min(8, refs.size()); i++) {
                RasterRef ref = refs.get(i);
                Object[] o = openRaster(runner, ref);
                GeoRasterSource src = (GeoRasterSource) o[0];
                if (src == null) {
                    check("Raster " + ref + " öffnet: " + o[1], false);
                    continue;
                }
                RasterMeta m = src.getMeta();
                String head = "Raster " + ref + ": " + m.summary() + (src.isRectified() ? "" : " · nicht entzerrt");
                if (!m.isGeoreferenced()) {
                    note(head + "  (ohne Lage: kommt nicht auf die Karte)");
                    continue;
                }
                int level = overviewLevel(m);
                Got got = readAll(src, level);
                float[] range = got.grid == null ? null : com.dan.oradev.raster.RasterPainter.range(got.grid);
                check(head + "; Übersicht auf Stufe " + level + ": " + (got.grid == null ? got.problem : size(got.grid) + " in "
                        + got.millis + " ms, Werte " + f(range[0]) + " bis " + f(range[1])), got.grid != null && got.grid.getCols() > 0);
                if (got.grid != null) {
                    // die Übersicht muss die Ausdehnung des Rasters decken, bis auf eine Zelle der Stufe
                    double tol = got.grid.getCellWidth() * 1.01;
                    check("  … und sie liegt in der Ausdehnung des Rasters: X " + f(got.grid.getMinX()) + " bis " + f(got.grid.getMaxX())
                            + " (Raster " + f(m.getMinX()) + " bis " + f(m.getMaxX()) + ")", near(got.grid.getMinX(), m.getMinX(), tol)
                            && near(got.grid.getMaxX(), m.getMaxX(), tol) && near(got.grid.getMaxY(), m.getMaxY(), tol)
                            && near(got.grid.getMinY(), m.getMinY(), tol));
                    // ein Fenster in der Mitte auf Stufe 0: rund 200 x 200 Zellen
                    double cx = (m.getMinX() + m.getMaxX()) / 2;
                    double cy = (m.getMinY() + m.getMaxY()) / 2;
                    Got part = read(src, 0, cx - 100 * m.cellWidth(), cy - 100 * m.cellHeight(), cx + 100 * m.cellWidth(),
                            cy + 100 * m.cellHeight());
                    check("  … ein Fenster von rund 200 × 200 Zellen in voller Auflösung: " + (part.grid == null ? part.problem
                            : size(part.grid) + " in " + part.millis + " ms"), part.grid != null && part.grid.getCols() >= Math.min(199, m.getCols() - 1)
                            && part.grid.getCols() <= 202 && part.grid.getMinX() <= cx && part.grid.getMaxX() >= cx);
                    if (level > 0 && !src.getWindowMode().isEmpty()) {
                        note("  Zellfenster der Pyramidenstufe gemeldet im Zellraum: " + src.getWindowMode());
                    }
                }
            }
        }
        if (tables == 0) {
            note("Noch keine Tabelle mit GeoRaster im Schema");
        }
    }

    // ------------------------------------------------------------------ Teil 3: bekannte Zellwerte

    private static final class ImpRec implements RasterImport.Listener {
        final List<String> lines = new ArrayList<String>();
        RasterImport.Outcome outcome;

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
        public void finished(RasterImport.Outcome o) {
            outcome = o;
        }
    }

    private static ImpRec runImport(final SqlRunner runner, final GdalSetup setup, final RasterFile file, final RasterTarget target,
                                    final RasterRequest req, final String user, final char[] password) throws Exception {
        final ImpRec rec = new ImpRec();
        SwingUtilities.invokeAndWait(() -> {
            RasterPlan plan = RasterPlan.build(file, target, req, setup, true, user);
            if (!plan.isRunnable()) {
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

    private static GeoRasterSource openLoaded(SqlRunner runner, RasterTarget target, String id) throws Exception {
        Rows ref = query(runner, RasterSql.refOf(target, id));
        if (ref.error != null || ref.rows.isEmpty() || ref.rows.get(0)[0] == null) {
            check("Verweis des geladenen Rasters " + id + (ref.error == null ? ": nicht gefunden" : ": " + ref.error), false);
            return null;
        }
        Object[] o = openRaster(runner, new RasterRef(ref.rows.get(0)[0], Long.parseLong(ref.rows.get(0)[1].trim())));
        if (o[0] == null) {
            check("Das geladene Raster " + id + " öffnet: " + o[1], false);
        }
        return (GeoRasterSource) o[0];
    }

    /**
     * Größte Abweichung zwischen einer Pyramidenstufe und der Funktion der
     * Datei, wenn die Zellen der Stufe um (dx, dy) Zellen der Stufe 0
     * verschoben lägen. Der Rand bleibt außen vor, dort mittelt Oracle über
     * weniger Zellen.
     */
    private static double pyramidError(RasterGrid g, double dx, double dy) {
        double scale = g.getCellWidth() / CELL;
        double worst = 0;
        for (int r = 2; r < g.getRows() - 2; r++) {
            for (int c = 2; c < g.getCols() - 2; c++) {
                // Mitte der Zelle der Stufe, in Zellen der Stufe 0 (Zellmitte = Index + 0,5)
                double x = (g.getOriginX() - ORIGIN_X) / CELL + (c + 0.5) * scale - 0.5 + dx;
                double y = (ORIGIN_Y - g.getOriginY()) / CELL + (r + 0.5) * scale - 0.5 + dy;
                worst = Math.max(worst, Math.abs(g.value(0, r, c) - hill(x, y)));
            }
        }
        return worst;
    }

    private static void known(SqlRunner runner, GdalSetup setup, File tif, File rgb, File gray, ConnectionProfile profile,
                              char[] password) throws Exception {
        System.out.println("Bekannte Zellwerte (schreibend, in " + TABLE + ")");
        String user = profile.getUser();
        String drop = "DROP TABLE " + TABLE + " PURGE;\nDROP TABLE " + TABLE + "_RDT PURGE;\nDROP SEQUENCE " + TABLE + "_SEQ;\n";
        script(runner, drop, null);
        try {
            List<String> errors = script(runner, RasterSql.createScript(RasterTarget.fresh(TABLE)), null);
            check("Die Prüftabelle ist angelegt" + (errors.isEmpty() ? "" : ": " + errors), errors.isEmpty());
            if (!errors.isEmpty()) {
                if (errors.toString().contains("ORA-00902")) {
                    note("ORA-00902 heißt hier: Dieses Schema kennt den Typ SDO_GEORASTER nicht. "
                            + "Gegen ein Schema prüfen, das GeoRaster benutzt.");
                }
                return;
            }
            Rows probe = query(runner, RasterSql.targetProbe(TABLE, "RASTER"));
            RasterTarget target = probe.error == null ? RasterTarget.typed(TABLE, probe.rows) : null;
            if (target == null || target.problem() != null) {
                check("Die Prüftabelle ist als Ziel lesbar" + (probe.error == null ? "" : ": " + probe.error), false);
                return;
            }

            // ---- Höhenraster mit Pyramiden
            ImpRec a = runImport(runner, setup, RasterGdal.inspect(tif, setup), target, new RasterRequest().name("Prüflauf Höhe")
                    .srid(25832).pyramid(true).resampling(RasterRequest.Resampling.BILINEAR), user, null);
            check("Höhenraster geladen: " + (a.outcome == null ? a.lines : a.outcome.getMessage()), a.outcome != null && a.outcome.isOk());
            GeoRasterSource hs = a.outcome != null && a.outcome.isOk() ? openLoaded(runner, target, a.outcome.getId()) : null;
            if (hs != null) {
                heights(runner, hs);
            }

            // ---- Farbbild und Graustufen
            ImpRec b = runImport(runner, setup, RasterGdal.inspect(rgb, setup), target, new RasterRequest().name("Prüflauf Farbe")
                    .srid(25832), user, null);
            check("Farbbild mit drei Bändern geladen: " + (b.outcome == null ? b.lines : b.outcome.getMessage()), b.outcome != null
                    && b.outcome.isOk());
            GeoRasterSource cs = b.outcome != null && b.outcome.isOk() ? openLoaded(runner, target, b.outcome.getId()) : null;
            if (cs != null) {
                colors(cs, "Farbbild über die Sitzung");
            }
            ImpRec c = runImport(runner, setup, RasterGdal.inspect(gray, setup), target, new RasterRequest().name("Prüflauf Grau")
                    .srid(25832), user, null);
            check("Graustufenbild mit 8 Bit geladen: " + (c.outcome == null ? c.lines : c.outcome.getMessage()), c.outcome != null
                    && c.outcome.isOk());
            GeoRasterSource gs = c.outcome != null && c.outcome.isOk() ? openLoaded(runner, target, c.outcome.getId()) : null;
            if (gs != null) {
                Got all = readAll(gs, 0);
                int bad = 0;
                if (all.grid != null && all.grid.getCols() == 200 && all.grid.getRows() == 100) {
                    for (int y = 0; y < 100; y++) {
                        for (int x = 0; x < 200; x++) {
                            if (all.grid.value(0, y, x) != (x * 255 / 199 + y * 255 / 99) / 2) {
                                bad++;
                            }
                        }
                    }
                }
                check("Graustufen: " + gs.getMeta().summary() + "; alle Zellen stimmen" + (all.grid == null ? ": " + all.problem
                        : bad == 0 ? "" : ": " + bad + " Abweichungen"), all.grid != null && all.grid.getCols() == 200 && bad == 0
                        && gs.getMeta().getCellType() == CellType.U8);
            }
            List<String> commit = script(runner, "COMMIT;", null);
            check("Festschreiben" + (commit.isEmpty() ? "" : ": " + commit), commit.isEmpty());

            // ---- dasselbe Farbbild über den GDAL-Treiber: Er legt die Bänder anders ab (nacheinander statt je Zelle)
            GdalInstall loader = setup.loader();
            if (loader == null) {
                note("Keine Installation mit GeoRaster-Treiber: Der Vergleich mit einem von GDAL geladenen Raster entfällt");
            } else if (!RasterGdal.passwordFitsDriver(password)) {
                note("Das Passwort enthält ein Trennzeichen des Treibers: Der Vergleich mit einem von GDAL geladenen Raster entfällt");
            } else {
                String db = profile.isSid() ? profile.getService() : profile.getHost() + ":" + profile.getPort() + "/" + profile.getService();
                ImpRec g = runImport(runner, setup, RasterGdal.inspect(rgb, setup), target, new RasterRequest()
                        .route(RasterRequest.Route.GDAL).gdalDatabase(db).name("Prüflauf Farbe GDAL").srid(25832), user, password);
                boolean ok = g.outcome != null && g.outcome.isOk() && g.outcome.getId() != null;
                check("Farbbild über den GDAL-Treiber geladen (" + loader.label() + "): " + (g.outcome == null ? g.lines
                        : g.outcome.getMessage()), ok);
                GeoRasterSource gsrc = ok ? openLoaded(runner, target, g.outcome.getId()) : null;
                if (gsrc != null) {
                    Rows il = query(runner, "SELECT SDO_GEOR.getInterleavingType(t.RASTER) FROM " + TABLE + " t WHERE t.ID = "
                            + g.outcome.getId());
                    note("Ablage des von GDAL geladenen Rasters: " + (il.error == null && !il.rows.isEmpty() ? il.rows.get(0)[0] : il.error));
                    colors(gsrc, "Farbbild über GDAL");
                }
            }

            // ---- zuletzt der ganze Weg der Karte: Abfrage, Zelle, Ebene, Ausschnitt
            if (hs != null) {
                layer(runner, hs.getRef());
            }
        } finally {
            List<String> gone = script(runner, drop, null);
            Rows left = query(runner, "SELECT COUNT(*) FROM user_sdo_geor_sysdata WHERE table_name = '" + TABLE + "'");
            Rows tables = query(runner, "SELECT COUNT(*) FROM user_objects WHERE object_name IN ('" + TABLE + "', '" + TABLE
                    + "_RDT', '" + TABLE + "_SEQ', '" + TABLE + "_BI')");
            check("Aufgeräumt: Tabelle, RDT, Sequence und Trigger sind wieder weg" + (gone.isEmpty() ? "" : "  " + gone),
                    left.error == null && "0".equals(left.rows.get(0)[0]) && tables.error == null && "0".equals(tables.rows.get(0)[0]));
        }
    }

    private static void heights(SqlRunner runner, GeoRasterSource hs) throws Exception {
        RasterMeta m = hs.getMeta();
        check("Metadaten wie in der Datei: " + m.summary() + ", X " + f(m.getMinX()) + " bis " + f(m.getMaxX()) + ", Y " + f(m.getMinY())
                + " bis " + f(m.getMaxY()) + ", NODATA " + m.getNoData(), m.getCols() == WIDTH && m.getRows() == HEIGHT
                && m.getCellType() == CellType.F32 && m.getSrid() == 25832 && near(m.getMinX(), ORIGIN_X, 0.01)
                && near(m.getMaxY(), ORIGIN_Y, 0.01) && near(m.getMaxX(), ORIGIN_X + WIDTH * CELL, 0.01)
                && near(m.getMinY(), ORIGIN_Y - HEIGHT * CELL, 0.01) && m.getNoData() != null && m.getNoData() == -9999);
        note("Höchste Pyramidenstufe: " + m.getMaxLevel() + (hs.isRectified() ? "" : "; Oracle führt das Raster als nicht entzerrt"));

        Got all = readAll(hs, 0);
        int bad = all.grid != null && all.grid.getCols() == WIDTH && all.grid.getRows() == HEIGHT ? mismatches(all.grid, 0, 0) : -1;
        check("Stufe 0, ganzes Raster: " + (all.grid == null ? all.problem : size(all.grid) + " in " + all.millis + " ms; "
                + (bad == 0 ? "alle " + WIDTH * HEIGHT + " Zellen stimmen (Bytefolge, Zeilen und Spalten)" : bad < 0 ? "falsche Größe"
                : bad + " Zellen weichen ab")), bad == 0);
        if (all.grid != null && bad != 0) {
            diagnose(all.grid);
        }
        check("  … und es liegt genau in seiner Ausdehnung: links oben " + (all.grid == null ? "?" : f(all.grid.getOriginX()) + " / "
                + f(all.grid.getOriginY())), all.grid != null && near(all.grid.getOriginX(), ORIGIN_X, 0.001)
                && near(all.grid.getOriginY(), ORIGIN_Y, 0.001) && near(all.grid.getCellWidth(), CELL, 1e-9));

        // ein Fenster, das nicht auf den Zellgrenzen liegt
        Got part = read(hs, 0, ORIGIN_X + 2003, ORIGIN_Y - 1497, ORIGIN_X + 2997, ORIGIN_Y - 1003);
        boolean placed = part.grid != null && near(part.grid.getOriginX(), ORIGIN_X + 2000, 0.001)
                && near(part.grid.getOriginY(), ORIGIN_Y - 1000, 0.001);
        int col0 = part.grid == null ? 0 : (int) Math.round((part.grid.getOriginX() - ORIGIN_X) / CELL);
        int row0 = part.grid == null ? 0 : (int) Math.round((ORIGIN_Y - part.grid.getOriginY()) / CELL);
        int partBad = part.grid == null ? -1 : mismatches(part.grid, col0, row0);
        check("Stufe 0, Fenster quer zu den Zellgrenzen: " + (part.grid == null ? part.problem : size(part.grid) + " ab Spalte " + col0
                + ", Zeile " + row0 + " in " + part.millis + " ms; " + (partBad == 0 ? "alle Zellen stimmen an ihrer Stelle"
                : partBad + " Zellen weichen ab")), part.grid != null && partBad == 0 && part.grid.getCols() >= 100
                && part.grid.getCols() <= 102 && part.grid.getRows() >= 50 && part.grid.getRows() <= 52);
        check("  … es beginnt an der Zelle, in der das Fenster beginnt (Spalte 200, Zeile 100)", placed);

        // die Ecke ohne Daten
        Got corner = read(hs, 0, ORIGIN_X, ORIGIN_Y - 50, ORIGIN_X + 50, ORIGIN_Y);
        check("Die Ecke ohne Daten kommt als NODATA an", corner.grid != null && corner.grid.isNoData(corner.grid.value(0, 0, 0))
                && corner.grid.isNoData(corner.grid.value(0, 1, 1)) && !corner.grid.isNoData(corner.grid.value(0, 2, 2)));

        // Pyramiden
        for (int level = 1; level <= Math.min(2, m.getMaxLevel()); level++) {
            Got p = readAll(hs, level);
            if (p.grid == null) {
                check("Pyramidenstufe " + level + ": " + p.problem, false);
                continue;
            }
            int wantCols = WIDTH >> level;
            int wantRows = HEIGHT >> level;
            boolean dims = Math.abs(p.grid.getCols() - wantCols) <= 1 && Math.abs(p.grid.getRows() - wantRows) <= 1
                    && near(p.grid.getCellWidth(), CELL * (1 << level), 1e-9);
            check("Pyramidenstufe " + level + ": " + size(p.grid) + " in " + p.millis + " ms, Zellgröße " + f(p.grid.getCellWidth())
                    + ", links oben " + f(p.grid.getOriginX()) + " / " + f(p.grid.getOriginY()) + "; Zellfenster gemeldet im Zellraum: "
                    + hs.getWindowMode(), dims && near(p.grid.getOriginX(), ORIGIN_X, 0.001) && near(p.grid.getOriginY(), ORIGIN_Y, 0.001));
            double straight = pyramidError(p.grid, 0, 0);
            double best = straight;
            double bestDx = 0;
            double bestDy = 0;
            for (double dy = -2; dy <= 2; dy += 0.5) {
                for (double dx = -2; dx <= 2; dx += 0.5) {
                    double e = pyramidError(p.grid, dx, dy);
                    if (e < best - 1e-6) {
                        best = e;
                        bestDx = dx;
                        bestDy = dy;
                    }
                }
            }
            check("  … die Werte der Stufe passen zur Datei an derselben Stelle: größte Abweichung "
                    + String.format(Locale.ROOT, "%.3f", straight) + (bestDx == 0 && bestDy == 0 ? " (deckungsgleich)"
                    : "; am besten passt ein Versatz von " + bestDx + " / " + bestDy + " Zellen der Stufe 0 (Abweichung "
                    + String.format(Locale.ROOT, "%.3f", best) + "): So tastet Oracle seine Pyramide ab"), straight < 0.9);
            // ein Fenster auf der Stufe: Lage wie berechnet?
            Got w = read(hs, level, ORIGIN_X + 2003, ORIGIN_Y - 1497, ORIGIN_X + 2997, ORIGIN_Y - 1003);
            double cw = CELL * (1 << level);
            check("  … ein Fenster auf Stufe " + level + ": " + (w.grid == null ? w.problem : size(w.grid) + ", links oben "
                    + f(w.grid.getOriginX()) + " / " + f(w.grid.getOriginY()) + ", größte Abweichung "
                    + String.format(Locale.ROOT, "%.3f", pyramidEdgeless(w.grid))), w.grid != null
                    && near(w.grid.getOriginX(), ORIGIN_X + Math.floor(2003 / cw) * cw, 0.001)
                    && near(w.grid.getOriginY(), ORIGIN_Y - Math.floor(1003 / cw) * cw, 0.001) && pyramidEdgeless(w.grid) < 0.9);
        }
        if (m.getMaxLevel() == 0) {
            check("Das Raster hat Pyramiden (verlangt beim Laden)", false);
        }
        int deep = m.getMaxLevel() + 2;
        Got d = readAll(hs, deep);
        check("Stufe " + deep + " gibt es nicht: Das Programm liest Stufe " + m.getMaxLevel() + " und verkleinert selbst: "
                + (d.grid == null ? d.problem : size(d.grid) + ", Zellgröße " + f(d.grid.getCellWidth())), d.grid != null
                && d.grid.getLevel() == deep && near(d.grid.getCellWidth(), CELL * (1 << deep), 1e-9)
                && Math.abs(d.grid.getCols() - (WIDTH >> deep)) <= 1);
    }

    /** Größte Abweichung eines Fensters einer Pyramidenstufe von der Funktion, ohne Randzellen. */
    private static double pyramidEdgeless(RasterGrid g) {
        return g == null || g.getRows() < 6 || g.getCols() < 6 ? Double.NaN : pyramidError(g, 0, 0);
    }

    /** Sucht bei Abweichungen auf Stufe 0 nach dem Muster: verschoben, gespiegelt, falsche Bytefolge. */
    private static void diagnose(RasterGrid g) {
        float got = g.value(0, HEIGHT / 2, WIDTH / 2);
        System.out.println("          Mitte: gelesen " + got + ", erwartet " + hill(WIDTH / 2, HEIGHT / 2));
        int swapped = Integer.reverseBytes(Float.floatToRawIntBits(got));
        System.out.println("          mit umgekehrter Bytefolge wäre der Wert " + Float.intBitsToFloat(swapped));
        for (int[] off : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int bad = 0;
            for (int r = 5; r < g.getRows() - 5; r += 7) {
                for (int c = 5; c < g.getCols() - 5; c += 7) {
                    if (g.value(0, r, c) != hill(c + off[0], r + off[1])) {
                        bad++;
                    }
                }
            }
            if (bad == 0) {
                System.out.println("          passt mit Versatz Spalte " + off[0] + ", Zeile " + off[1]);
            }
        }
        boolean flipped = true;
        for (int r = 5; r < g.getRows() - 5 && flipped; r += 7) {
            flipped = g.value(0, r, 100) == hill(100, HEIGHT - 1 - r);
        }
        if (flipped) {
            System.out.println("          die Zeilen stehen auf dem Kopf");
        }
    }

    private static void colors(GeoRasterSource cs, String how) throws Exception {
        RasterMeta m = cs.getMeta();
        Got all = readAll(cs, 0);
        int bad = -1;
        int swapped = 0;
        if (all.grid != null && all.grid.getCols() == 300 && all.grid.getRows() == 200 && all.grid.getBandCount() == 3) {
            bad = 0;
            for (int y = 0; y < 200; y++) {
                for (int x = 0; x < 300; x++) {
                    float r = x * 255 / 299;
                    float g = y * 255 / 199;
                    if (all.grid.value(0, y, x) != r || all.grid.value(1, y, x) != g || all.grid.value(2, y, x) != 128) {
                        bad++;
                    }
                    if (all.grid.value(2, y, x) == r && all.grid.value(0, y, x) == 128) {
                        swapped++;
                    }
                }
            }
        }
        check(how + ": " + m.summary() + "; " + (all.grid == null ? all.problem : size(all.grid) + " mit " + all.grid.getBandCount()
                + " Bändern in " + all.millis + " ms; " + (bad == 0 ? "Rot, Grün und Blau stimmen in jeder Zelle" : bad < 0 ? "falsche Größe"
                : bad + " Zellen weichen ab" + (swapped > 50000 ? " (Rot und Blau vertauscht)" : ""))), bad == 0 && m.getBands() == 3);
        check("  … es liegt in seiner Ausdehnung: links oben " + (all.grid == null ? "?" : f(all.grid.getOriginX()) + " / "
                + f(all.grid.getOriginY())), all.grid != null && near(all.grid.getOriginX(), ORIGIN_X + 1000, 0.001)
                && near(all.grid.getOriginY(), ORIGIN_Y - 1000, 0.001));
    }

    /** Der Weg der Karte: Abfrage im Grid, Verweis aus der Zelle, Rasterebene, Übersicht und Ausschnitt. */
    private static void layer(final SqlRunner runner, RasterRef expected) throws Exception {
        ResultCursor[] cursor = new ResultCursor[1];
        List<String> errors = script(runner, "SELECT id, name, raster FROM " + TABLE + " ORDER BY id;", cursor);
        int col = cursor[0] == null ? -1 : cursor[0].rasterColumn();
        String[] ref = cursor[0] == null || cursor[0].getRowCount() == 0 ? null : cursor[0].rasterOf(0);
        check("Grid: Die erste Zeile der Abfrage verweist auf das geladene Raster: " + (ref == null ? errors : ref[0] + " · " + ref[1]),
                ref != null && col == 2 && ref[0].equalsIgnoreCase(expected.getRdt()) && ref[1].equals(String.valueOf(expected.getRasterId())));
        if (ref == null) {
            return;
        }
        Object[] o = openRaster(runner, new RasterRef(ref[0], Long.parseLong(ref[1])));
        final GeoRasterSource src = (GeoRasterSource) o[0];
        if (src == null) {
            check("Das Raster aus der Zelle öffnet: " + o[1], false);
            return;
        }
        final MapModel model = new MapModel();
        final RasterLayer[] l = new RasterLayer[1];
        SwingUtilities.invokeAndWait(() -> l[0] = model.showRaster("p9", "Prüflauf", src));
        boolean overview = waitFor(() -> l[0].getOverview() != null && !l[0].isLoading(), 120000);
        check("Ebene: Die Übersicht ist da (" + size(l[0].getOverview()) + "), das Raster bestimmt das System der Karte: "
                + model.spaceText() + (l[0].getProblem().isEmpty() ? "" : "  " + l[0].getProblem()), overview && model.fits(l[0])
                && model.getSrid() == 25832 && !model.isGeodetic());
        // hineinzoomen: ein Bildpunkt ist eine Zelle
        SwingUtilities.invokeAndWait(() -> l[0].ensure(ORIGIN_X + 2500, ORIGIN_Y - 2500, ORIGIN_X + 3500, ORIGIN_Y - 1500, CELL));
        waitFor(() -> !l[0].isLoading(), 120000);
        final float[][] v = new float[1][];
        SwingUtilities.invokeAndWait(() -> v[0] = l[0].valueAt(ORIGIN_X + 3005, ORIGIN_Y - 2005));
        boolean detail = WIDTH <= 1024 || l[0].getDetail() != null;
        check("Ebene: Der Zellwert unter der Maus in der Mitte ist der Gipfel der Datei: " + (v[0] == null ? "nichts" : v[0][0] + ""),
                detail && v[0] != null && v[0][0] == hill(300, 200));
        SwingUtilities.invokeAndWait(() -> model.clear());
    }
}
