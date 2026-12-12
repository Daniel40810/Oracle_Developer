package com.dan.oradev.vector;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.io.File;
import java.io.IOException;
import java.sql.BatchUpdateException;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.SwingUtilities;

/**
 * Führt einen {@link VectorPlan} aus. Über die Sitzung: GDAL wandelt die
 * Datei nach GeoJSON, das Programm liest sie Objekt für Objekt und fügt
 * stapelweise ein; scheitert etwas, nimmt ein Sicherungspunkt alles zurück,
 * was dieser Lauf eingefügt hat. GDAL direkt: ein Aufruf von
 * {@code ogr2ogr}, der selbst festschreibt.
 */
public final class VectorImport {

    /** Was der Import von seiner Umgebung braucht. */
    public interface Host {
        SqlRunner runner();

        String user();

        /** Das Passwort der Verbindung für GDAL; {@code null}: abgelehnt. Der Import löscht das Feld nach Gebrauch. */
        char[] password();
    }

    /** Meldungen des Imports; alle kommen auf dem EDT an. */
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
        private final long rows;
        private final String message;
        private final boolean committed;
        private final long millis;
        private final List<String> warnings;
        private final String keyScript;

        Outcome(boolean ok, boolean cancelled, long rows, String message, boolean committed, long millis, List<String> warnings,
                String keyScript) {
            this.ok = ok;
            this.cancelled = cancelled;
            this.rows = rows;
            this.message = message;
            this.committed = committed;
            this.millis = millis;
            this.warnings = warnings;
            this.keyScript = keyScript;
        }

        public boolean isOk() { return ok; }
        public boolean isCancelled() { return cancelled; }
        /** Eingefügte Zeilen; -1: unbekannt. */
        public long getRows() { return rows; }
        public String getMessage() { return message; }
        /** {@code true}: GDAL hat festgeschrieben; {@code false}: Die Zeilen stehen in der offenen Transaktion. */
        public boolean isCommitted() { return committed; }
        public long getMillis() { return millis; }
        public List<String> getWarnings() { return warnings; }
        public boolean hasWarnings() { return !warnings.isEmpty(); }
        /** Skript für Sequence und Trigger, wenn GDAL die Tabelle angelegt hat; sonst {@code null}. */
        public String getKeyScript() { return keyScript; }
    }

    /** Ein Fehler beim Einfügen, mit der Stelle in der Datei. */
    private static final class RowProblem extends IOException {
        private static final long serialVersionUID = 1L;

        RowProblem(String message) {
            super(message);
        }
    }

    /** Ergebnis des Einfügens. */
    private static final class Loaded {
        long rows;
        long withoutGeometry;
        long repaired;
        boolean z;
        boolean cancelled;
        boolean metadata;
    }

    private final Host host;
    private final GdalSetup setup;
    private final VectorFile file;
    private final VectorTarget target;
    private final VectorRequest request;
    private final VectorPlan plan;
    private final Listener listener;
    private final long started = System.currentTimeMillis();
    private final int total;
    private final List<String> gdalErrors = new ArrayList<String>();
    private int index;
    private File temp;
    private GdalRun gdal;
    private volatile boolean cancelled;
    private boolean sqlRunning;
    private boolean done;

    private VectorImport(Host host, GdalSetup setup, VectorFile file, VectorTarget target, VectorRequest request, VectorPlan plan,
                         Listener listener) {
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
     * Startet den Import. Auf dem EDT aufrufen.
     *
     * @return der laufende Import, um ihn abbrechen zu können
     */
    public static VectorImport start(Host host, GdalSetup setup, VectorFile file, VectorTarget target, VectorRequest request,
                                     VectorPlan plan, Listener listener) {
        VectorImport imp = new VectorImport(host, setup, file, target, request, plan, listener);
        if (!plan.isRunnable()) {
            imp.finish(false, -1, plan.getBlocker() == null ? "Nichts zu tun" : plan.getBlocker(), false, null);
        } else if (host.runner() == null) {
            imp.finish(false, -1, "Nicht verbunden", false, null);
        } else if (request.getRoute() == VectorRequest.Route.SESSION) {
            imp.sessionRoute();
        } else {
            imp.gdalRoute();
        }
        return imp;
    }

    public boolean isRunning() { return !done; }

    /** Bricht ab, was gerade läuft. Über die Sitzung nimmt der Lauf seine Zeilen zurück. */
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

    private void nextStep() {
        index++;
        listener.step(index, total, plan.getSteps().get(Math.min(index, total) - 1).getTitle());
    }

    private void finish(boolean ok, long rows, String message, boolean committed, String keyScript) {
        if (done) {
            return;
        }
        done = true;
        if (temp != null && !temp.delete()) {
            temp.deleteOnExit();
        }
        listener.progress(-1);
        listener.finished(new Outcome(ok, cancelled && !ok, rows, message, committed, System.currentTimeMillis() - started,
                new ArrayList<String>(gdalErrors), keyScript));
    }

    private GdalRun.Listener gdalListener(final java.util.function.Consumer<GdalRun.Result> then) {
        return new GdalRun.Listener() {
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
                then.accept(result);
            }
        };
    }

    // ------------------------------------------------------------------ über die Sitzung

    private void sessionRoute() {
        if (!plan.needsConvert()) {
            insert(file.getFile());
            return;
        }
        try {
            temp = File.createTempFile("oradev-vektor-", ".geojson");
            // GDAL schreibt nicht über eine vorhandene Datei
            if (!temp.delete()) {
                throw new IOException("Zwischendatei ist nicht frei");
            }
        } catch (IOException ex) {
            finish(false, -1, "Zwischendatei ließ sich nicht anlegen: " + ex.getMessage(), false, null);
            return;
        }
        nextStep();
        GdalCommand cmd = VectorGdal.toGeoJson(plan.getConverter(), file.getFile(), plan.getLayer().getName(), temp);
        listener.line(cmd.display(), false);
        listener.progress(0);
        gdal = GdalRun.start(cmd, setup.othersOf(plan.getConverter()), gdalListener(result -> {
            if (!result.isOk() || !temp.isFile()) {
                finish(false, -1, result.isCancelled() || cancelled ? "Abgebrochen" : "GDAL konnte die Datei nicht umwandeln: "
                        + result.problem(), false, null);
                return;
            }
            // Was GDAL beim Umwandeln bemängelt, ist kein Fehler des Ladens
            gdalErrors.clear();
            insert(temp);
        }));
    }

    private void insert(final File geojson) {
        nextStep();
        final List<VectorField> fields = plan.getFields();
        final String sql = plan.getInsertSql();
        final int batch = request.getBatchSize();
        final boolean transform = plan.getTransformTo() > 0;
        // rechnet Oracle um, tragen die Koordinaten das SRID der Datei; sonst gleich das der Tabelle
        final int srid = transform ? plan.getSourceSrid() : plan.getTargetSrid();
        final long expected = plan.getLayer().getFeatureCount();
        final boolean dropZ = request.isDropZ();
        final String metadata = plan.writesMetadata() ? VectorSql.metadataBlock(target, plan.getLayer().hasZ() && !dropZ) : null;
        listener.line(sql, false);
        listener.progress(expected > 0 ? 0 : -1);
        sqlRunning = true;
        host.runner().work((con, watch) -> {
            final Loaded out = new Loaded();
            final SdoBinder binder = new SdoBinder(con);
            Savepoint sp = con.setSavepoint();
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                watch.statement(ps);
                final int[] pending = new int[1];
                final int geomIndex = fields.size() + 1;
                GeoJsonReader.read(geojson, (props, geometry) -> {
                    if (cancelled) {
                        return false;
                    }
                    long nr = out.rows + pending[0] + 1;
                    try {
                        for (int i = 0; i < fields.size(); i++) {
                            VectorField f = fields.get(i);
                            Object v = f.convert(props.get(f.getName()));
                            if (v == null) {
                                ps.setNull(i + 1, f.sqlType());
                            } else if (v instanceof java.sql.Timestamp) {
                                ps.setTimestamp(i + 1, (java.sql.Timestamp) v);
                            } else if (v instanceof Long) {
                                ps.setLong(i + 1, ((Long) v).longValue());
                            } else if (v instanceof java.math.BigDecimal) {
                                ps.setBigDecimal(i + 1, (java.math.BigDecimal) v);
                            } else {
                                ps.setString(i + 1, v.toString());
                            }
                        }
                        GeoShape shape = GeoShape.of(geometry, dropZ);
                        if (shape == null) {
                            ps.setNull(geomIndex, Types.STRUCT, "MDSYS.SDO_GEOMETRY");
                            out.withoutGeometry++;
                        } else {
                            ps.setObject(geomIndex, binder.struct(shape, srid));
                            out.repaired += shape.getRepaired();
                            out.z |= shape.getDim() == 3;
                        }
                        ps.addBatch();
                        if (++pending[0] >= batch) {
                            ps.executeBatch();
                            out.rows += pending[0];
                            pending[0] = 0;
                            final long rows = out.rows;
                            if (expected > 0) {
                                SwingUtilities.invokeLater(() -> listener.progress((int) Math.min(99, rows * 100 / expected)));
                            }
                        }
                    } catch (BatchUpdateException ex) {
                        throw new RowProblem("Objekte " + (out.rows + 1) + " bis " + nr + ": " + first(ex));
                    } catch (SQLException | IllegalArgumentException ex) {
                        throw new RowProblem("Objekt " + nr + ": " + first(ex));
                    }
                    return true;
                });
                if (cancelled) {
                    con.rollback(sp);
                    out.cancelled = true;
                    return out;
                }
                if (pending[0] > 0) {
                    try {
                        ps.executeBatch();
                    } catch (SQLException ex) {
                        throw new RowProblem("Objekte " + (out.rows + 1) + " bis " + (out.rows + pending[0]) + ": " + first(ex));
                    }
                    out.rows += pending[0];
                }
                if (metadata != null && out.rows > out.withoutGeometry) {
                    try (CallableStatement cs = con.prepareCall(metadata)) {
                        cs.execute();
                        out.metadata = true;
                    }
                }
                return out;
            } catch (Exception ex) {
                // alles zurück, was dieser Lauf eingefügt hat; was vorher offen war, bleibt
                try {
                    con.rollback(sp);
                } catch (SQLException ignore) {
                    // die Verbindung ist weg; dann ist auch nichts eingefügt
                }
                throw ex;
            }
        }, true, new SqlRunner.WorkCallback<Loaded>() {
            @Override
            public void done(Loaded l) {
                sqlRunning = false;
                if (l.cancelled) {
                    finish(false, 0, "Abgebrochen: Die Zeilen dieses Laufs sind zurückgenommen", false, null);
                    return;
                }
                if (plan.writesMetadata()) {
                    index = Math.min(total, index + 1);
                }
                StringBuilder sb = new StringBuilder();
                sb.append(count(l.rows)).append(" in ").append(target.getTable()).append(" eingefügt, noch nicht festgeschrieben");
                if (l.withoutGeometry > 0) {
                    sb.append("; ").append(l.withoutGeometry).append(" ohne Geometrie");
                }
                if (l.repaired > 0) {
                    sb.append("; ").append(l.repaired).append(l.repaired == 1 ? " Ring" : " Ringe").append(" geschlossen oder gedreht");
                }
                if (l.metadata) {
                    sb.append("; Metadaten eingetragen");
                }
                if (!target.hasIndex()) {
                    sb.append(". Spatial-Index fehlt noch");
                }
                finish(true, l.rows, sb.toString(), false, null);
            }

            @Override
            public void failed(OraError error) {
                sqlRunning = false;
                finish(false, 0, cancelled ? "Abgebrochen: Die Zeilen dieses Laufs sind zurückgenommen"
                        : error.firstLine() + " – nichts eingefügt, der Lauf hat seine Zeilen zurückgenommen", false, null);
            }
        });
    }

    private static String first(Throwable ex) {
        String m = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage().trim();
        int nl = m.indexOf('\n');
        return nl < 0 ? m : m.substring(0, nl).trim();
    }

    private static String count(long rows) {
        return String.format(Locale.GERMANY, "%,d", rows) + (rows == 1 ? " Zeile" : " Zeilen");
    }

    // ------------------------------------------------------------------ GDAL direkt

    private void gdalRoute() {
        char[] password = host.password();
        if (password == null) {
            finish(false, -1, "Ohne Passwort kann GDAL sich nicht anmelden", false, null);
            return;
        }
        if (!VectorGdal.passwordFitsDriver(password)) {
            java.util.Arrays.fill(password, '\0');
            finish(false, -1, "Das Passwort enthält ein Zeichen, an dem der Oracle-Treiber von GDAL trennt (/ @ : oder Leerraum). "
                    + "Dann bleibt der Weg über die Sitzung", false, null);
            return;
        }
        nextStep();
        final boolean fresh = !target.exists();
        GdalCommand cmd = VectorGdal.load(plan.getLoader(), file.getFile(), plan.getLayer(), target, request, host.user(), password);
        java.util.Arrays.fill(password, '\0');
        listener.line(cmd.display(), false);
        listener.progress(0);
        gdal = GdalRun.start(cmd, setup.othersOf(plan.getLoader()), gdalListener(result -> {
            if (!result.isOk()) {
                finish(false, -1, result.isCancelled() || cancelled ? "Abgebrochen. Was GDAL bis dahin festgeschrieben hat, steht in der Tabelle"
                        : "GDAL meldet: " + result.problem(), true, null);
                return;
            }
            SqlRunner r = host.runner();
            if (r == null) {
                finish(true, -1, "GDAL ist fertig", true, null);
                return;
            }
            r.query(VectorSql.afterLoad(target), 1, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    long n = -1;
                    long max = 0;
                    long seq = -1;
                    try {
                        n = Long.parseLong(rows.get(0)[0].trim());
                        max = (long) Double.parseDouble(rows.get(0)[1].trim().replace(',', '.'));
                        seq = rows.get(0)[2] == null ? -1 : (long) Double.parseDouble(rows.get(0)[2].trim().replace(',', '.'));
                    } catch (RuntimeException ex) {
                        seq = -1;
                    }
                    String script = null;
                    String more = "";
                    if (fresh) {
                        script = VectorSql.keyScript(VectorTarget.fresh(target.getTable()), max + 1);
                        more = ". Sequence und Trigger fehlen noch: „Schlüssel-Skript“";
                    } else if (seq >= 0 && seq <= max) {
                        // GDAL hat die Schlüssel selbst vergeben; die Sequence muss dahinter weiterzählen
                        script = "-- GDAL hat die Schlüssel selbst vergeben; die Sequence zählt hinter dem größten weiter\n"
                                + "ALTER SEQUENCE " + target.getTable() + "_SEQ RESTART START WITH " + (max + 1) + ";\n";
                        more = ". Die Sequence steht hinter dem größten Schlüssel: „Schlüssel-Skript“";
                    }
                    finish(true, n, "GDAL ist fertig und hat festgeschrieben: " + target.getTable()
                            + (n < 0 ? "" : fresh ? " hat " + count(n) : " hat jetzt " + count(n)) + more, true, script);
                }

                @Override
                public void failed(OraError error) {
                    finish(true, -1, "GDAL ist fertig; die Tabelle ließ sich nicht zählen: " + error.firstLine(), true, null);
                }
            });
        }));
    }
}
