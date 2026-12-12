package com.dan.oradev.vector;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.swing.SwingUtilities;

/**
 * Führt einen Export aus: Zeilen lesen (über die offene Sitzung oder aus dem
 * Speicher), als GeoJSON oder CSV schreiben und, wo das Zielformat es
 * verlangt, von GDAL wandeln lassen.
 *
 * <p>Der Export liest nur. Geschrieben wird zuerst in einen Arbeitsordner;
 * erst wenn alles gelungen ist, kommen die Dateien an ihr Ziel. Ein
 * abgebrochener oder gescheiterter Lauf lässt eine vorhandene Zieldatei
 * unberührt.</p>
 */
public final class VectorExport {

    /** Was der Export von außen braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();
    }

    /** Meldungen des Exports; alle kommen auf dem EDT an. */
    public interface Listener {
        void step(int index, int total, String title);

        void line(String text, boolean error);

        /** Fortschritt des laufenden Schritts in Prozent; -1: unbestimmt. */
        void progress(int percent);

        void finished(Outcome outcome);
    }

    /** Wie der Export ausging. */
    public static final class Outcome {
        private final boolean ok;
        private final boolean cancelled;
        private final long rows;
        private final String message;
        private final long millis;
        private final List<File> files;

        Outcome(boolean ok, boolean cancelled, long rows, String message, long millis, List<File> files) {
            this.ok = ok;
            this.cancelled = cancelled;
            this.rows = rows;
            this.message = message;
            this.millis = millis;
            this.files = files;
        }

        public boolean isOk() { return ok; }
        public boolean isCancelled() { return cancelled; }
        /** Geschriebene Objekte; -1: unbekannt. */
        public long getRows() { return rows; }
        public String getMessage() { return message; }
        public long getMillis() { return millis; }
        /** Die geschriebenen Dateien; bei einem Shapefile mehrere. */
        public List<File> getFiles() { return files; }
    }

    private final Host host;
    private final GdalSetup setup;
    private final ExportRequest request;
    private final ExportPlan plan;
    private final Listener listener;
    private final long started = System.currentTimeMillis();
    private final int total;
    private int index;
    private File work;
    private GdalRun gdal;
    private volatile boolean cancelled;
    private volatile boolean reading;
    private boolean done;

    private VectorExport(Host host, GdalSetup setup, ExportRequest request, ExportPlan plan, Listener listener) {
        this.host = host;
        this.setup = setup;
        this.request = request;
        this.plan = plan;
        this.listener = listener;
        this.total = plan.getSteps().size();
    }

    /** Startet den Export. Auf dem EDT aufrufen. */
    public static VectorExport start(Host host, GdalSetup setup, ExportRequest request, ExportPlan plan, Listener listener) {
        VectorExport x = new VectorExport(host, setup, request, plan, listener);
        if (!plan.isRunnable()) {
            x.finish(false, -1, plan.getBlocker(), null);
            return x;
        }
        try {
            x.work = Files.createTempDirectory("oradev-export-").toFile();
        } catch (IOException ex) {
            x.finish(false, -1, "Arbeitsordner ließ sich nicht anlegen: " + ex.getMessage(), null);
            return x;
        }
        x.read();
        return x;
    }

    /** Bricht ab: die laufende Abfrage oder GDAL. Die Zieldatei bleibt, wie sie war. */
    public void cancel() {
        cancelled = true;
        if (reading && request.getSource().getKind() != ExportSource.Kind.MEMORY) {
            SqlRunner r = host.runner();
            if (r != null) {
                r.cancel();
            }
        }
        if (gdal != null) {
            gdal.cancel();
        }
    }

    public boolean isDone() { return done; }

    private void nextStep() {
        if (index < total) {
            listener.step(index + 1, total, plan.getSteps().get(index).getTitle());
        }
        index++;
    }

    // ------------------------------------------------------------------ lesen und schreiben

    private void read() {
        nextStep();
        final ExportFormat format = request.getFormat();
        final ExportSource source = request.getSource();
        final boolean direct = !plan.needsConvert();
        // ohne GDAL entsteht gleich die Zieldatei (im Arbeitsordner), sonst die Zwischendatei
        final File first = new File(work, direct ? request.getFile().getName() : "zwischen.geojson");
        final FeatureSink sink = direct && format == ExportFormat.CSV ? new WktCsvWriter(first)
                : new GeoJsonWriter(first, request.getLayerName());
        final ExportRows.Watch watch = new ExportRows.Watch() {
            @Override
            public boolean cancelled() {
                return cancelled;
            }

            @Override
            public void rows(final long count) {
                SwingUtilities.invokeLater(() -> {
                    if (!done) {
                        listener.line(String.format(Locale.GERMANY, "%,d Zeilen gelesen …", count), false);
                    }
                });
            }
        };
        listener.progress(-1);
        reading = true;
        if (source.getKind() == ExportSource.Kind.MEMORY) {
            Thread t = new Thread(() -> {
                ExportRows.Stats stats = null;
                String problem = null;
                try {
                    stats = ExportRows.read(source.getColumns(), source.getRows(), request.getGeometryColumn(), format, sink, watch);
                } catch (IOException | RuntimeException ex) {
                    problem = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                } finally {
                    sink.close();
                }
                final ExportRows.Stats fStats = stats;
                final String fProblem = problem;
                SwingUtilities.invokeLater(() -> afterRead(fStats, fProblem, first));
            }, "oradev-export");
            t.setDaemon(true);
            t.start();
            return;
        }
        final SqlRunner r = host.runner();
        if (r == null) {
            reading = false;
            finish(false, -1, "Nicht verbunden", null);
            return;
        }
        final String sql = source.sql();
        listener.line(sql, false);
        r.work(new SqlRunner.Work<ExportRows.Stats>() {
            @Override
            public ExportRows.Stats run(Connection con, SqlRunner.Watch w) throws Exception {
                Statement st = con.createStatement();
                try {
                    st.setFetchSize(500);
                    w.statement(st);
                    ResultSet rs = st.executeQuery(sql);
                    try {
                        return ExportRows.read(rs, request.getGeometryColumn(), format, sink, watch);
                    } finally {
                        rs.close();
                    }
                } finally {
                    sink.close();
                    try {
                        st.close();
                    } catch (java.sql.SQLException ignore) {
                        // die Anweisung endet spätestens mit der Verbindung
                    }
                }
            }
        }, false, new SqlRunner.WorkCallback<ExportRows.Stats>() {
            @Override
            public void done(ExportRows.Stats stats) {
                afterRead(stats, null, first);
            }

            @Override
            public void failed(OraError error) {
                afterRead(null, error.firstLine(), first);
            }
        });
    }

    private void afterRead(ExportRows.Stats stats, String problem, File first) {
        reading = false;
        if (stats == null || stats.cancelled || cancelled) {
            finish(false, -1, cancelled || (stats != null && stats.cancelled) ? "Abgebrochen" : "Lesen gescheitert: " + problem, null);
            return;
        }
        ExportFormat format = request.getFormat();
        if (stats.rows == 0) {
            finish(false, 0, "Die Quelle liefert keine Zeilen: Es wurde keine Datei geschrieben", null);
            return;
        }
        if (stats.written == 0 || stats.withoutGeometry == stats.rows) {
            finish(false, 0, "Keine der " + count(stats.rows) + " trägt eine Geometrie: Es wurde keine Datei geschrieben", null);
            return;
        }
        if (stats.otherSrid != 0) {
            finish(false, -1, "Die Geometrien tragen verschiedene SRID (" + (stats.srid == 0 ? "keins" : String.valueOf(stats.srid))
                    + " und " + (stats.otherSrid < 0 ? "keins"
                    : String.valueOf(stats.otherSrid)) + "): Eine Datei fasst nur ein Koordinatensystem. Die Quelle eingrenzen "
                    + "oder in der Abfrage mit SDO_CS.TRANSFORM vereinheitlichen", null);
            return;
        }
        String misfit = VectorGdal.formatProblem(format, stats.sorts);
        if (misfit != null) {
            finish(false, -1, misfit, null);
            return;
        }
        if (!stats.renamed.isEmpty()) {
            listener.line("Gekürzte Feldnamen: " + String.join(", ", stats.renamed), false);
        }
        if (!stats.skipped.isEmpty()) {
            listener.line("Gehen nicht mit: " + String.join(", ", stats.skipped), false);
        }
        listener.line(count(stats.rows) + " gelesen, Geometrie aus " + stats.geometryColumn + ": " + ExportRows.sortNames(stats.sorts)
                + (stats.z ? ", mit Höhen" : "") + (stats.srid > 0 ? ", SRID " + stats.srid : ", ohne SRID"), false);
        if (!plan.needsConvert()) {
            deliver(Collections.singletonList(first), stats);
            return;
        }
        convert(first, stats);
    }

    // ------------------------------------------------------------------ GDAL

    private void convert(final File geojson, final ExportRows.Stats stats) {
        nextStep();
        final ExportFormat format = request.getFormat();
        final File out = new File(work, "aus");
        if (!out.mkdir()) {
            finish(false, -1, "Arbeitsordner ließ sich nicht anlegen", null);
            return;
        }
        int source = VectorSql.epsgFor(stats.srid);
        int target = format.needsWgs84() ? 4326 : request.getTargetEpsg();
        if (target > 0 && source == 0) {
            finish(false, -1, "Die Geometrien tragen kein SRID: Ohne Ausgangssystem lässt sich nicht nach EPSG:" + target
                    + " umrechnen" + (format.needsWgs84() ? " (" + format.getLabel() + " verlangt WGS 84)" : ""), null);
            return;
        }
        final File target0 = new File(out, request.getFile().getName());
        GdalCommand cmd = VectorGdal.export(plan.getConverter(), geojson, target0, format, request.getLayerName(), source, target,
                stats.sorts, stats.z);
        listener.line(cmd.display(), false);
        listener.progress(0);
        final List<String> errors = new ArrayList<String>();
        gdal = GdalRun.start(cmd, setup.othersOf(plan.getConverter()), new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) {
                if (error && text.startsWith("ERROR")) {
                    errors.add(text);
                }
                listener.line(text, error);
            }

            @Override
            public void progress(int percent) {
                listener.progress(percent);
            }

            @Override
            public void finished(GdalRun.Result result) {
                File[] made = out.listFiles();
                if (!result.isOk() || made == null || made.length == 0 || cancelled) {
                    finish(false, -1, result.isCancelled() || cancelled ? "Abgebrochen" : "GDAL konnte die Datei nicht schreiben: "
                            + (result.isOk() ? "Es ist keine Datei entstanden" : result.problem()), null);
                    return;
                }
                if (!errors.isEmpty()) {
                    // GDAL endet auch dann mit Erfolg, wenn es einzelne Objekte nicht schreiben konnte
                    finish(false, -1, "GDAL meldet beim Schreiben: " + errors.get(0) + (errors.size() > 1 ? " (und "
                            + (errors.size() - 1) + " weitere)" : "") + ". Es wurde keine Datei abgelegt", null);
                    return;
                }
                Arrays.sort(made);
                deliver(Arrays.asList(made), stats);
            }
        });
    }

    // ------------------------------------------------------------------ ablegen

    /** Bringt die fertigen Dateien aus dem Arbeitsordner an ihr Ziel. */
    private void deliver(List<File> made, ExportRows.Stats stats) {
        File dir = request.getFile().getAbsoluteFile().getParentFile();
        List<File> placed = new ArrayList<File>();
        try {
            for (File f : made) {
                File to = new File(dir, f.getName());
                Files.move(f.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
                placed.add(to);
            }
        } catch (IOException | RuntimeException ex) {
            finish(false, -1, "Die Datei ließ sich nicht ablegen: " + ex.getMessage()
                    + (placed.isEmpty() ? "" : ". Schon abgelegt: " + names(placed)), placed);
            return;
        }
        ExportFormat format = request.getFormat();
        int source = VectorSql.epsgFor(stats.srid);
        int epsg = format.needsWgs84() ? 4326 : request.getTargetEpsg() > 0 ? request.getTargetEpsg() : source;
        StringBuilder sb = new StringBuilder();
        sb.append(stats.written == 1 ? "1 Objekt" : String.format(Locale.GERMANY, "%,d Objekte", stats.written)).append(" nach ")
                .append(request.getFile().getName()).append(" geschrieben (").append(format.getLabel());
        if (format != ExportFormat.CSV && epsg > 0) {
            sb.append(", EPSG:").append(epsg);
        }
        if (stats.z) {
            sb.append(", mit Höhen");
        }
        sb.append(')');
        long skippedRows = stats.rows - stats.written;
        if (skippedRows > 0) {
            sb.append("; ").append(count(skippedRows)).append(" ohne Geometrie ausgelassen");
        } else if (stats.withoutGeometry > 0) {
            sb.append("; ").append(stats.withoutGeometry).append(" ohne Geometrie");
        }
        if (!stats.skipped.isEmpty()) {
            sb.append("; ").append(stats.skipped.size() == 1 ? "1 Spalte geht" : stats.skipped.size() + " Spalten gehen").append(" nicht mit");
        }
        if (placed.size() > 1) {
            sb.append(". Dateien: ").append(names(placed));
        }
        finish(true, stats.written, sb.toString(), placed);
    }

    private static String names(List<File> files) {
        List<String> n = new ArrayList<String>();
        for (File f : files) {
            n.add(f.getName());
        }
        return String.join(", ", n);
    }

    private static String count(long rows) {
        return String.format(Locale.GERMANY, "%,d", rows) + (rows == 1 ? " Zeile" : " Zeilen");
    }

    private void finish(boolean ok, long rows, String message, List<File> files) {
        if (done) {
            return;
        }
        done = true;
        clean(work);
        listener.progress(ok ? 100 : -1);
        listener.finished(new Outcome(ok, !ok && cancelled, rows, message, System.currentTimeMillis() - started,
                files == null ? Collections.<File>emptyList() : Collections.unmodifiableList(files)));
    }

    /** Räumt den Arbeitsordner ab: eigene Zwischendateien, nichts sonst. */
    private static void clean(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    clean(c);
                } else if (!c.delete()) {
                    c.deleteOnExit();
                }
            }
        }
        if (!dir.delete()) {
            dir.deleteOnExit();
        }
    }
}
