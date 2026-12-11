package com.dan.oradev.raster;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Types;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Führt einen {@link RasterPlan} aus: Vorstufe, Laden, Rückmeldung. Die
 * GDAL-Aufrufe laufen als eigene Prozesse, das SQL über den Runner der
 * Sitzung, also auf derselben Verbindung wie die Worksheets.
 */
public final class RasterImport {

    /** Was der Import vom Programm braucht. */
    public interface Host {
        /** Runner der Verbindung, in die geladen wird, oder {@code null}. */
        SqlRunner runner();

        /** Benutzer der Verbindung. */
        String user();

        /**
         * Das Passwort der Verbindung für den Verbindungsstring von GDAL:
         * aus dem Tresor oder erfragt. {@code null}, wenn der Benutzer abbricht.
         */
        char[] password();
    }

    /** Rückmeldungen; alle kommen auf dem EDT an. */
    public interface Listener {
        void step(int index, int total, String title);

        void line(String text, boolean error);

        /** Fortschritt des laufenden Schritts in Prozent; -1: unbestimmt. */
        void progress(int percent);

        void finished(Outcome outcome);
    }

    /** Wie der Import ausging. */
    public static final class Outcome {
        private final boolean ok;
        private final boolean cancelled;
        private final String id;
        private final String message;
        private final boolean committed;
        private final long millis;
        private final List<String> warnings;

        Outcome(boolean ok, boolean cancelled, String id, String message, boolean committed, long millis,
                List<String> warnings) {
            this.warnings = java.util.Collections.unmodifiableList(new java.util.ArrayList<String>(warnings));
            this.ok = ok;
            this.cancelled = cancelled;
            this.id = id;
            this.message = message;
            this.committed = committed;
            this.millis = millis;
        }

        public boolean isOk() { return ok; }
        public boolean isCancelled() { return cancelled; }
        /** Schlüssel der neuen Zeile oder {@code null}, wenn er sich nicht bestimmen ließ. */
        public String getId() { return id; }
        public String getMessage() { return message; }
        /** {@code true}: schon festgeschrieben (GDAL-Weg); sonst steht das Raster in der offenen Transaktion. */
        public boolean isCommitted() { return committed; }
        public long getMillis() { return millis; }
        /** Fehlerzeilen, die GDAL gemeldet hat, obwohl der Lauf als gelungen endete: Dem Raster fehlt dann etwas. */
        public List<String> getWarnings() { return warnings; }
        public boolean hasWarnings() { return !warnings.isEmpty(); }
    }

    private final Host host;
    private final GdalSetup setup;
    private final RasterFile file;
    private final RasterTarget target;
    private final RasterRequest request;
    private final RasterPlan plan;
    private final Listener listener;
    private final long started = System.currentTimeMillis();
    private final int total;
    private int index;
    private File temp;
    private GdalRun gdal;
    private boolean sqlRunning;
    private boolean cancelled;
    private boolean done;
    private final List<String> gdalErrors = new java.util.ArrayList<String>();

    private RasterImport(Host host, GdalSetup setup, RasterFile file, RasterTarget target, RasterRequest request,
                         RasterPlan plan, Listener listener) {
        this.host = host;
        this.setup = setup;
        this.file = file;
        this.target = target;
        this.request = request;
        this.plan = plan;
        this.listener = listener;
        this.total = plan.getSteps().size();
    }

    /**
     * Startet den Import. Auf dem EDT aufrufen; der Plan muss lauffähig sein.
     *
     * @return der laufende Import, um ihn abbrechen zu können
     */
    public static RasterImport start(Host host, GdalSetup setup, RasterFile file, RasterTarget target,
                                     RasterRequest request, RasterPlan plan, Listener listener) {
        RasterImport imp = new RasterImport(host, setup, file, target, request, plan, listener);
        if (!plan.isRunnable()) {
            imp.fail(plan.getBlocker() == null ? "Nichts zu tun" : plan.getBlocker());
            return imp;
        }
        if (host.runner() == null) {
            imp.fail("Nicht verbunden");
            return imp;
        }
        if (request.getRoute() == RasterRequest.Route.SESSION) {
            imp.sessionRoute();
        } else {
            imp.gdalRoute();
        }
        return imp;
    }

    public boolean isRunning() { return !done; }

    /** Bricht ab, was gerade läuft: den GDAL-Prozess oder die Anweisung in der Datenbank. */
    public void cancel() {
        if (done) {
            return;
        }
        cancelled = true;
        if (gdal != null && gdal.isRunning()) {
            gdal.cancel();
        }
        SqlRunner r = host.runner();
        if (sqlRunning && r != null) {
            r.cancel();
        }
    }

    // ------------------------------------------------------------------ Über die Sitzung

    private void sessionRoute() {
        if (plan.hasPrepare()) {
            prepare(true, this::afterPrepareForSession);
        } else {
            loadBlob(file.getFile(), file);
        }
    }

    private void afterPrepareForSession() {
        // Lage und Größe stehen jetzt in der neuen Datei; gelesen wird abseits des EDT
        final File t = temp;
        Thread th = new Thread(() -> {
            RasterFile info = null;
            String problem = null;
            try {
                info = RasterGdal.inspect(t, setup);
            } catch (IOException ex) {
                problem = ex.getMessage();
            }
            final RasterFile fInfo = info;
            final String fProblem = problem;
            SwingUtilities.invokeLater(() -> {
                if (fInfo == null) {
                    fail("Das Ergebnis der Vorstufe ließ sich nicht lesen: " + fProblem);
                } else if (cancelled) {
                    finish(false, null, "Abgebrochen", false);
                } else {
                    loadBlob(t, fInfo);
                }
            });
        }, "oradev-raster-info");
        th.setDaemon(true);
        th.start();
    }

    private void loadBlob(final File source, RasterFile info) {
        nextStep();
        listener.progress(-1);
        final String block = RasterSql.importBlock(target, request, info, plan.getFormat(),
                file.getFile() == null ? "" : file.getFile().getName());
        final String jdbc = RasterSql.forJdbc(block);
        sqlRunning = true;
        host.runner().work((con, watch) -> {
            // ein eigener temporärer BLOB: So ist der Typ des Platzhalters bei jeder Dateigröße derselbe
            Blob blob = con.createBlob();
            try {
                try (InputStream in = new BufferedInputStream(new FileInputStream(source), 1 << 16);
                     OutputStream out = blob.setBinaryStream(1)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        out.write(buf, 0, n);
                    }
                }
                try (CallableStatement cs = con.prepareCall(jdbc)) {
                    cs.setBlob(1, blob);
                    cs.registerOutParameter(2, Types.NUMERIC);
                    watch.statement(cs);
                    cs.execute();
                    BigDecimal id = cs.getBigDecimal(2);
                    return id == null ? null : id.toPlainString();
                }
            } finally {
                try {
                    blob.free();
                } catch (java.sql.SQLException | RuntimeException ignore) {
                    // der temporäre BLOB endet spätestens mit der Sitzung
                }
            }
        }, true, new SqlRunner.WorkCallback<String>() {
            @Override
            public void done(String id) {
                sqlRunning = false;
                finish(true, id, "Geladen nach " + target + (id == null ? "" : ", " + target.getIdColumn() + " = " + id)
                        + ". Noch nicht festgeschrieben: F11 Commit, F12 Rollback", false);
            }

            @Override
            public void failed(OraError error) {
                sqlRunning = false;
                if (cancelled || error.isCancelled()) {
                    finish(false, null, "Abgebrochen", false);
                } else {
                    listener.line(error.getMessage(), true);
                    finish(false, null, "Laden fehlgeschlagen: " + error.firstLine()
                            + (error.getMessage().contains("IMG-00705")
                            ? " Diese Kompression liest Oracle nicht: die Vorstufe einschalten." : ""), false);
                }
            }
        });
    }

    // ------------------------------------------------------------------ Über den GDAL-Treiber

    private void gdalRoute() {
        final char[] password = host.password();
        if (password == null) {
            finish(false, null, "Abgebrochen: ohne Passwort kann GDAL sich nicht anmelden", false);
            return;
        }
        if (!RasterGdal.passwordFitsDriver(password)) {
            fail("Das Passwort enthält ein Zeichen, an dem der GeoRaster-Treiber seinen Verbindungsstring trennt "
                    + "(/ @ , Anführungszeichen oder Leerraum). Mit diesem Passwort bleibt der Import über die Sitzung.");
            return;
        }
        if (plan.hasPrepare()) {
            prepare(false, () -> keyThenLoad(temp, null, password));
        } else {
            keyThenLoad(file.getFile(), file, password);
        }
    }

    private void keyThenLoad(final File source, final RasterFile info, final char[] password) {
        if (target.isKeyByTrigger()) {
            gdalLoad(source, info, password, null);
            return;
        }
        nextStep();
        listener.progress(-1);
        sqlRunning = true;
        host.runner().query(RasterSql.nextKey(target), 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                sqlRunning = false;
                String key = rows.isEmpty() || rows.get(0)[0] == null ? "1" : rows.get(0)[0].trim();
                listener.line(target.getIdColumn() + " = " + key, false);
                if (cancelled) {
                    finish(false, null, "Abgebrochen", false);
                } else {
                    gdalLoad(source, info, password, key);
                }
            }

            @Override
            public void failed(OraError error) {
                sqlRunning = false;
                listener.line(error.getMessage(), true);
                finish(false, null, "Schlüssel ließ sich nicht bestimmen: " + error.firstLine(), false);
            }
        });
    }

    private void gdalLoad(File source, RasterFile info, char[] password, final String key) {
        nextStep();
        GdalCommand cmd = RasterGdal.load(plan.getLoader(), source, info, target, request, host.user(), password, key,
                file.getFile() == null ? "" : file.getFile().getName());
        java.util.Arrays.fill(password, '\0');
        listener.line(cmd.display(), false);
        listener.progress(0);
        gdal = GdalRun.start(cmd, setup.othersOf(plan.getLoader()), new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) {
                if (error && text.startsWith("ERROR")) {
                    gdalErrors.add(text);
                }
                listener.line(text, error);
            }

            @Override
            public void progress(int percent) {
                listener.progress(percent);
            }

            @Override
            public void finished(GdalRun.Result result) {
                if (!result.isOk()) {
                    finish(false, null, result.isCancelled() || cancelled ? "Abgebrochen"
                            : "GDAL meldet: " + result.problem(), false);
                    return;
                }
                if (key != null) {
                    finish(true, key, loaded(key), true);
                    return;
                }
                SqlRunner r = host.runner();
                if (r == null) {
                    finish(true, null, loaded(null), true);
                    return;
                }
                r.query(RasterSql.lastKey(target), 1, new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> rows) {
                        String id = rows.isEmpty() ? null : rows.get(0)[0];
                        finish(true, id, loaded(id), true);
                    }

                    @Override
                    public void failed(OraError error) {
                        finish(true, null, loaded(null), true);
                    }
                });
            }
        });
    }

    private String loaded(String id) {
        return "Geladen nach " + target + (id == null ? "" : ", " + target.getIdColumn() + " = " + id.trim())
                + ". GDAL hat festgeschrieben" + (gdalErrors.isEmpty() ? ""
                : ", dabei aber einen Fehler gemeldet; dem Raster kann etwas fehlen: " + gdalErrors.get(0));
    }

    // ------------------------------------------------------------------ Gemeinsames

    /** Läuft die Vorstufe; danach geht es mit {@code next} weiter. */
    private void prepare(boolean plain, final Runnable next) {
        nextStep();
        try {
            temp = File.createTempFile("oradev_raster_", ".tif");
        } catch (IOException ex) {
            fail("Zwischendatei ließ sich nicht anlegen: " + ex.getMessage());
            return;
        }
        GdalCommand cmd = RasterGdal.prepare(plan.getConverter(), file.getFile(), temp, request, plain);
        listener.line(cmd.display(), false);
        listener.progress(0);
        gdal = GdalRun.start(cmd, setup.othersOf(plan.getConverter()), new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) {
                listener.line(text, error);
            }

            @Override
            public void progress(int percent) {
                listener.progress(percent);
            }

            @Override
            public void finished(GdalRun.Result result) {
                if (!result.isOk()) {
                    finish(false, null, result.isCancelled() || cancelled ? "Abgebrochen"
                            : "Vorstufe fehlgeschlagen: " + result.problem(), false);
                } else if (cancelled) {
                    finish(false, null, "Abgebrochen", false);
                } else if (temp.length() == 0) {
                    fail("Die Vorstufe hat keine Datei geschrieben");
                } else {
                    next.run();
                }
            }
        });
    }

    private void nextStep() {
        index++;
        String title = index <= total ? plan.getSteps().get(index - 1).getTitle() : "";
        listener.step(index, total, title);
    }

    private void fail(String message) {
        listener.line(message, true);
        finish(false, null, message, false);
    }

    private void finish(boolean ok, String id, String message, boolean committed) {
        if (done) {
            return;
        }
        done = true;
        if (temp != null && temp.exists() && !temp.delete()) {
            temp.deleteOnExit();
        }
        listener.progress(ok ? 100 : -1);
        listener.finished(new Outcome(ok, cancelled && !ok, id == null ? null : id.trim(), message, committed,
                System.currentTimeMillis() - started, ok ? gdalErrors : new java.util.ArrayList<String>()));
    }
}
