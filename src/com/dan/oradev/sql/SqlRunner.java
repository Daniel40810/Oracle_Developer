package com.dan.oradev.sql;

import com.dan.oradev.conn.OraSession;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;

import java.math.BigDecimal;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.SwingUtilities;

/**
 * Führt Anweisungen einer Sitzung aus. Je Sitzung gibt es einen Runner mit
 * genau einem Ausführungs-Thread: Anweisungen laufen nacheinander, die
 * Oberfläche bleibt frei. Rückmeldungen gehen über {@link RunListener} auf
 * den EDT.
 */
public final class SqlRunner {

    /** Zeilen je Seite im Grid. */
    public static final int PAGE_SIZE = 200;
    /** So viele Zeilen druckt ein Skriptlauf höchstens als Texttabelle. */
    private static final int SCRIPT_ROWS = 50;
    private static final int LOB_PREVIEW = 2000;

    private final OraSession session;
    private final ExecutorService executor;
    private final AtomicInteger pending = new AtomicInteger();
    private final Map<Object, ResultCursor> cursors = new HashMap<Object, ResultCursor>();

    private volatile Statement current;
    private volatile boolean cancelRequested;
    private volatile boolean serverOutput = true;
    private volatile boolean openTransaction;
    private boolean outputEnabled;

    public SqlRunner(final OraSession session) {
        this.session = session;
        this.executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "oradev-sql-" + session.getProfile().getName());
                t.setDaemon(true);
                return t;
            }
        });
    }

    public OraSession getSession() { return session; }

    /** {@code true}, solange Anweisungen laufen oder warten. */
    public boolean isBusy() { return pending.get() > 0; }

    public boolean isServerOutput() { return serverOutput; }
    public void setServerOutput(boolean on) { serverOutput = on; }

    /** Seit dem letzten Commit/Rollback lief DML oder PL/SQL (Anzeige, keine Garantie). */
    public boolean hasOpenTransaction() { return openTransaction; }

    // ------------------------------------------------------------------ Aufträge

    /**
     * Führt Anweisungen nacheinander aus.
     *
     * @param owner  wem das Ergebnis gehört (ein Worksheet); sein altes Ergebnis wird geschlossen
     * @param script {@code true}: Skriptlauf, Abfragen erscheinen zusätzlich als Text in der Ausgabe
     */
    public void run(final Object owner, final List<SqlStatement> statements, final boolean script,
                    final RunListener listener) {
        submit(new Runnable() {
            @Override
            public void run() {
                runAll(owner, statements, script, listener);
            }
        });
    }

    /** Zeilen eines Ausführungsplans aus der Plantabelle; der Aufruf kommt auf dem EDT an. */
    public interface PlanSink {
        void plan(SqlStatement statement, List<String[]> rows);
    }

    /** Spalten der Planzeilen, in dieser Reihenfolge. */
    public static final String PLAN_COLUMNS = "id, parent_id, operation, options, object_owner, object_name,"
            + " object_alias, cost, cardinality, bytes, cpu_cost, io_cost, time, access_predicates,"
            + " filter_predicates, partition_start, partition_stop, temp_space, position";

    /** Zeigt den Ausführungsplan einer Anweisung in der Ausgabe. */
    public void explain(final SqlStatement statement, final RunListener listener) {
        explain(statement, listener, null);
    }

    /**
     * Ausführungsplan als Text (in die Ausgabe) und, wenn gewünscht, als
     * Zeilen der Plantabelle für die grafische Ansicht.
     */
    public void explain(final SqlStatement statement, final RunListener listener, final PlanSink sink) {
        submit(new Runnable() {
            @Override
            public void run() {
                explainNow(statement, listener, sink);
            }
        });
    }

    public void commit(RunListener listener) {
        endTransaction(true, listener);
    }

    public void rollback(RunListener listener) {
        endTransaction(false, listener);
    }

    /** Lädt die nächste Seite eines Ergebnisses nach. */
    public void fetchMore(final ResultCursor cursor, final int rows) {
        if (!cursor.hasMore() || cursor.isLoading()) {
            return;
        }
        if (executor.isShutdown()) {
            cursor.markClosed();
            return;
        }
        cursor.setLoading(true);
        submit(new Runnable() {
            @Override
            public void run() {
                loadPage(cursor, rows);
            }
        });
    }

    /** Lädt alle restlichen Zeilen und ruft danach {@code done} auf dem EDT. */
    public void fetchAll(final ResultCursor cursor, final Runnable done) {
        if (executor.isShutdown()) {
            cursor.markClosed();
            edt(done);
            return;
        }
        if (cursor.hasMore() && !cursor.isLoading()) {
            cursor.setLoading(true);
        }
        submit(new Runnable() {
            @Override
            public void run() {
                loadPage(cursor, Integer.MAX_VALUE);
                edt(done);
            }
        });
    }

    /** Ergebnis einer Katalogabfrage; beide Aufrufe kommen auf dem EDT an. */
    public interface RowsCallback {
        void rows(List<String[]> rows);

        void failed(OraError error);
    }

    /**
     * Führt eine Abfrage aus und liefert alle Zeilen als Text. Gedacht für den
     * Katalog (Objektlisten, Quelltext, DDL); läuft wie alles andere über den
     * einen Ausführungs-Thread der Sitzung.
     */
    public void query(final String sql, final int maxRows, final RowsCallback callback) {
        if (executor.isShutdown()) {
            callback.failed(new OraError(0, "Sitzung ist geschlossen", -1));
            return;
        }
        submit(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<String[]> rows = readAll(session.getConnection(), sql, maxRows);
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            callback.rows(rows);
                        }
                    });
                } catch (SQLException | RuntimeException | LinkageError ex) {
                    final OraError err = OraError.of(ex);
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            callback.failed(err);
                        }
                    });
                }
            }
        });
    }

    /** Eine eigene Arbeit auf der Verbindung der Sitzung, etwa das Laden einer Datei als BLOB. */
    public interface Work<T> {
        /**
         * Läuft auf dem Ausführungs-Thread der Sitzung.
         *
         * @param watch hier meldet die Arbeit ihre laufende Anweisung an, damit {@link #cancel()} sie abbrechen kann
         */
        T run(Connection con, Watch watch) throws Exception;
    }

    /** Nimmt die gerade laufende Anweisung einer {@link Work} entgegen. */
    public interface Watch {
        void statement(Statement st);
    }

    /** Ausgang einer {@link Work}; beide Aufrufe kommen auf dem EDT an. */
    public interface WorkCallback<T> {
        void done(T value);

        void failed(OraError error);
    }

    /**
     * Reiht eine eigene Arbeit hinter dem ein, was auf der Sitzung gerade
     * läuft: dieselbe Verbindung, dieselbe Transaktion wie die Worksheets.
     *
     * @param changes {@code true}: Die Arbeit ändert Daten; die Sitzung gilt danach als offene Transaktion
     */
    public <T> void work(final Work<T> work, final boolean changes, final WorkCallback<T> callback) {
        if (executor.isShutdown()) {
            callback.failed(new OraError(0, "Sitzung ist geschlossen", -1));
            return;
        }
        submit(new Runnable() {
            @Override
            public void run() {
                cancelRequested = false;
                try {
                    final T value = work.run(session.getConnection(), new Watch() {
                        @Override
                        public void statement(Statement st) {
                            current = st;
                        }
                    });
                    if (changes) {
                        openTransaction = true;
                    }
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            callback.done(value);
                        }
                    });
                } catch (Exception | LinkageError ex) {
                    if (changes) {
                        // was vor dem Fehler geschah, kann schon in der Transaktion stehen
                        openTransaction = true;
                    }
                    final OraError err = OraError.of(ex);
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            callback.failed(err);
                        }
                    });
                } finally {
                    current = null;
                }
            }
        });
    }

    /** Spaltenarten, die der Treiber als Objekt liefert: STRUCT, ARRAY, REF, XMLType (SQLXML, OPAQUE), sonstige. */
    static boolean isObjectType(int type) {
        return type == Types.STRUCT || type == Types.ARRAY || type == Types.REF || type == Types.SQLXML
                || type == Types.OTHER || type == Types.JAVA_OBJECT || type == 2007;   // 2007: OPAQUE (XMLType)
    }

    /** Etikett eines Objektwerts, {@code null} für NULL; ohne die Klassen für XMLType nur das Etikett. */
    private static String objectLabel(ResultSet rs, int col, String label) throws SQLException {
        try {
            return rs.getObject(col) == null ? null : label;
        } catch (LinkageError ex) {
            return label;
        }
    }

    private static List<String[]> readAll(Connection con, String sql, int maxRows) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            int n = md.getColumnCount();
            boolean[] clob = new boolean[n];
            String[] object = new String[n];
            for (int c = 0; c < n; c++) {
                int t = md.getColumnType(c + 1);
                clob[c] = t == Types.CLOB || t == Types.NCLOB;
                if (isObjectType(t)) {
                    object[c] = "[" + md.getColumnTypeName(c + 1) + "]";
                }
            }
            while (rs.next() && out.size() < maxRows) {
                String[] row = new String[n];
                for (int c = 0; c < n; c++) {
                    if (clob[c]) {
                        Clob v = rs.getClob(c + 1);
                        row[c] = v == null ? null : v.getSubString(1, (int) Math.min(v.length(), 4000000L));
                    } else if (object[c] != null) {
                        // Objekte (SDO_GEOMETRY, XMLType …) nur als Etikett: getString verlangt beim Oracle-Treiber
                        // sonst die Klasse oracle.xdb.XMLType, die das Programm nicht mitbringt
                        row[c] = objectLabel(rs, c + 1, object[c]);
                    } else {
                        try {
                            row[c] = rs.getString(c + 1);
                        } catch (LinkageError ex) {
                            row[c] = "[" + md.getColumnTypeName(c + 1) + "]";
                        }
                    }
                }
                out.add(row);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Brücke zu PowerShell

    /** Wert einer Bindevariablen aus PowerShell. */
    public static final class Bind {
        private final String name;
        private final char type;
        private final String text;

        /**
         * @param type N Zahl, D Zeitpunkt ({@code yyyy-MM-dd HH:mm:ss.SSS}), S Text, Z NULL
         */
        public Bind(String name, char type, String text) {
            this.name = name == null ? "" : name.toUpperCase(Locale.ROOT);
            this.type = type;
            this.text = text;
        }

        public String getName() { return name; }
        public char getType() { return type; }
        public String getText() { return text; }
    }

    /**
     * Empfänger eines Brückenaufrufs. Alle Aufrufe kommen vom
     * Ausführungs-Thread der Sitzung, nicht vom EDT: Die Zeilen sollen ohne
     * Umweg zum wartenden PowerShell-Prozess.
     */
    public interface BridgeSink {
        void columns(List<ResultCursor.Column> columns);

        /**
         * @param rows Werte als Text, {@code null} für NULL
         * @return {@code false}, wenn der Empfänger keine weiteren Zeilen will
         */
        boolean rows(List<String[]> rows);

        /** Rückmeldung ohne Ergebnis: geänderte Zeilen, Warnungen, DBMS-Output. */
        void info(String text);

        void failed(OraError error);

        void done(int rows, long millis);
    }

    /** Ein laufender Brückenaufruf; lässt sich von jedem Thread abbrechen. */
    public static final class BridgeCall {
        private volatile boolean cancelled;
        private volatile Statement jdbc;

        public void cancel() {
            cancelled = true;
            Statement st = jdbc;
            if (st != null) {
                try {
                    st.cancel();
                } catch (SQLException | RuntimeException ex) {
                    // Die Anweisung ist schon durch.
                }
            }
        }

        public boolean isCancelled() { return cancelled; }
    }

    /**
     * Führt eine Anweisung für PowerShell aus: auf derselben Verbindung und
     * in derselben Transaktion wie die Worksheets, eingereiht hinter dem,
     * was dort gerade läuft.
     *
     * @param maxRows höchstens so viele Zeilen liefern; 0 = alle
     */
    public BridgeCall bridge(final SqlStatement st, final List<Bind> binds, final int maxRows, final BridgeSink sink) {
        final BridgeCall call = new BridgeCall();
        if (executor.isShutdown()) {
            sink.failed(new OraError(0, "Sitzung ist geschlossen", -1));
            return call;
        }
        submit(new Runnable() {
            @Override
            public void run() {
                bridgeNow(call, st, binds, maxRows, sink);
            }
        });
        return call;
    }

    private void bridgeNow(BridgeCall call, SqlStatement st, List<Bind> binds, int maxRows, BridgeSink sink) {
        long t0 = System.currentTimeMillis();
        Connection con = session.getConnection();
        Statement jdbc = null;
        int count = 0;
        try {
            if (call.cancelled) {
                sink.failed(new OraError(1013, "Abgebrochen", -1));
                return;
            }
            enableOutputOnce(con);
            boolean hasResult;
            if (binds == null || binds.isEmpty()) {
                jdbc = con.createStatement();
                jdbc.setFetchSize(BRIDGE_BATCH);
                call.jdbc = jdbc;
                current = jdbc;
                hasResult = jdbc.execute(st.getText());
            } else {
                Binds.Parsed parsed = Binds.parse(st.getText());
                Map<String, Bind> byName = new HashMap<String, Bind>();
                for (Bind b : binds) {
                    byName.put(b.getName(), b);
                }
                for (String name : parsed.getNames()) {
                    if (!byName.containsKey(name)) {
                        sink.failed(new OraError(0, "Für die Bindevariable :" + name.toLowerCase(Locale.ROOT)
                                + " fehlt ein Wert in -Bind", -1));
                        return;
                    }
                }
                for (Bind b : binds) {
                    if (!parsed.getNames().contains(b.getName())) {
                        sink.failed(new OraError(0, "-Bind nennt „" + b.getName().toLowerCase(Locale.ROOT)
                                + "“, die Anweisung hat aber keine Bindevariable :" + b.getName().toLowerCase(Locale.ROOT), -1));
                        return;
                    }
                }
                PreparedStatement ps = con.prepareStatement(parsed.getSql());
                jdbc = ps;
                ps.setFetchSize(BRIDGE_BATCH);
                call.jdbc = jdbc;
                current = jdbc;
                for (int i = 0; i < parsed.getNames().size(); i++) {
                    setBind(ps, i + 1, byName.get(parsed.getNames().get(i)));
                }
                hasResult = ps.execute();
            }
            SQLWarning warnings = jdbc.getWarnings();
            if (hasResult) {
                ResultSet rs = jdbc.getResultSet();
                ResultSetMetaData md = rs.getMetaData();
                List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
                for (int c = 1; c <= md.getColumnCount(); c++) {
                    cols.add(new ResultCursor.Column(md.getColumnLabel(c), md.getColumnTypeName(c), md.getColumnType(c)));
                }
                sink.columns(cols);
                int n = cols.size();
                List<String[]> batch = new ArrayList<String[]>();
                boolean wanted = true;
                while (wanted && !call.cancelled && (maxRows <= 0 || count < maxRows) && rs.next()) {
                    String[] row = new String[n];
                    for (int c = 0; c < n; c++) {
                        row[c] = readPlain(rs, c + 1, cols.get(c));
                    }
                    batch.add(row);
                    count++;
                    if (batch.size() >= BRIDGE_BATCH) {
                        wanted = sink.rows(batch);
                        batch = new ArrayList<String[]>();
                    }
                }
                if (wanted && !batch.isEmpty()) {
                    sink.rows(batch);
                }
            } else {
                int n = Math.max(0, jdbc.getUpdateCount());
                noteTransaction(st);
                sink.info(feedback(st, n));
            }
            for (SQLWarning w = warnings; w != null; w = w.getNextWarning()) {
                sink.info("Warnung: " + OraError.of(w).firstLine());
            }
            String output = readOutput(con);
            if (!output.isEmpty()) {
                sink.info(output.endsWith("\n") ? output.substring(0, output.length() - 1) : output);
            }
            sink.done(count, System.currentTimeMillis() - t0);
        } catch (SQLException | RuntimeException ex) {
            sink.failed(OraError.of(ex));
        } finally {
            current = null;
            call.jdbc = null;
            closeQuietly(jdbc);
        }
    }

    private static final int BRIDGE_BATCH = 500;
    private static final int BRIDGE_LOB = 1000000;

    private static void setBind(PreparedStatement ps, int index, Bind b) throws SQLException {
        String text = b.getText();
        if (b.getType() == 'Z' || text == null) {
            ps.setNull(index, Types.VARCHAR);
        } else if (b.getType() == 'N') {
            try {
                ps.setBigDecimal(index, new BigDecimal(text.trim()));
            } catch (NumberFormatException ex) {
                ps.setString(index, text);
            }
        } else if (b.getType() == 'D') {
            try {
                ps.setTimestamp(index, Timestamp.valueOf(text.trim()));
            } catch (IllegalArgumentException ex) {
                ps.setString(index, text);
            }
        } else {
            ps.setString(index, text);
        }
    }

    /**
     * Spaltenwert als Text für die Brücke: Zahlen ohne Tausendertrennung,
     * Zeitpunkte als {@code yyyy-MM-dd HH:mm:ss.SSS}, Geometrien als WKT,
     * lange Texte bis zu einer Million Zeichen.
     */
    static String readPlain(ResultSet rs, int col, ResultCursor.Column meta) throws SQLException {
        switch (meta.getSqlType()) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT: {
                BigDecimal v = rs.getBigDecimal(col);
                return v == null ? null : v.toPlainString();
            }
            case Types.DATE:
            case Types.TIMESTAMP:
            case -101:
            case -102: {
                Timestamp v = rs.getTimestamp(col);
                return v == null ? null : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(v);
            }
            case Types.CLOB:
            case Types.NCLOB: {
                Clob v = rs.getClob(col);
                return v == null ? null : v.getSubString(1, (int) Math.min(v.length(), BRIDGE_LOB));
            }
            case Types.STRUCT:
            case Types.ARRAY:
            case Types.OTHER:
            case Types.SQLXML:
            case 2007:   // OPAQUE (XMLType)
            case Types.REF:
            case -10:
            case Types.BLOB:
            case Types.BINARY:
            case Types.VARBINARY:
            case Types.LONGVARBINARY: {
                Cell cell = readCell(rs, col, meta);
                if (cell.isNull()) {
                    return null;
                }
                return cell.getGeometry() != null ? cell.getGeometry().toWkt() : cell.getText();
            }
            default:
                return rs.getString(col);
        }
    }

    /** Kompilierfehler einer gerade angelegten Einheit; bei Lesefehlern eine leere Liste. */
    private static List<OraError.Detail> readCompileErrors(Connection con, CompileUnit unit, String statement) {
        List<OraError.Detail> out = new ArrayList<OraError.Detail>();
        try {
            for (String[] row : readAll(con, unit.errorsSql(), 200)) {
                int line = Integer.parseInt(row[0].trim());
                int col = Integer.parseInt(row[1].trim());
                out.add(new OraError.Detail(line, col, row[2], unit.offsetOf(statement, line, col)));
            }
        } catch (SQLException | RuntimeException ex) {
            out.clear();
        }
        return out;
    }

    /** Schließt das offene Ergebnis eines Besitzers (Worksheet zu, neue Abfrage). */
    public void closeCursor(final Object owner) {
        submit(new Runnable() {
            @Override
            public void run() {
                closeCursorNow(owner);
            }
        });
    }

    /** Bricht die laufende Anweisung ab; wartende Anweisungen desselben Laufs entfallen. */
    public void cancel() {
        cancelRequested = true;
        final Statement st = current;
        if (st == null) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    st.cancel();
                } catch (SQLException | RuntimeException ignore) {
                    // Abbruch ist ein Versuch; die Anweisung meldet sich selbst zurück.
                }
            }
        }, "oradev-cancel");
        t.setDaemon(true);
        t.start();
    }

    /** Beendet den Runner; offene Ergebnisse werden geschlossen. */
    public void shutdown() {
        cancel();
        executor.shutdownNow();
        final List<ResultCursor> open;
        synchronized (cursors) {
            open = new ArrayList<ResultCursor>(cursors.values());
            cursors.clear();
        }
        edt(new Runnable() {
            @Override
            public void run() {
                for (ResultCursor c : open) {
                    c.markClosed();
                }
            }
        });
    }

    private void submit(final Runnable job) {
        pending.incrementAndGet();
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        job.run();
                    } finally {
                        pending.decrementAndGet();
                    }
                }
            });
        } catch (RuntimeException ex) {
            pending.decrementAndGet();
        }
    }

    // ------------------------------------------------------------------ Ausführung

    private void runAll(Object owner, List<SqlStatement> statements, boolean script, final RunListener l) {
        cancelRequested = false;
        long t0 = System.currentTimeMillis();
        int errors = 0;
        int done = 0;
        final int total = statements.size();
        for (int i = 0; i < total; i++) {
            if (cancelRequested) {
                break;
            }
            final SqlStatement st = statements.get(i);
            final int index = i;
            edt(new Runnable() {
                @Override
                public void run() {
                    l.statementStarted(st, index, total);
                }
            });
            boolean ok = st.getKind() == SqlStatement.Kind.SQLPLUS
                    ? runSqlPlus(st, script, l)
                    : runOne(owner, st, script, l);
            done++;
            if (!ok) {
                errors++;
            }
        }
        final int fErrors = errors;
        final int fDone = done;
        final long millis = System.currentTimeMillis() - t0;
        final boolean cancelled = cancelRequested;
        edt(new Runnable() {
            @Override
            public void run() {
                l.finished(fDone, fErrors, millis, cancelled);
            }
        });
    }

    private boolean runOne(Object owner, final SqlStatement st, boolean script, final RunListener l) {
        long t0 = System.currentTimeMillis();
        Connection con = session.getConnection();
        Statement jdbc = null;
        boolean keepOpen = false;
        int rows = 0;
        try {
            enableOutputOnce(con);
            if (st.getKind() == SqlStatement.Kind.QUERY) {
                closeCursorNow(owner);
            }
            jdbc = con.createStatement();
            jdbc.setFetchSize(PAGE_SIZE);
            current = jdbc;
            boolean hasResult = jdbc.execute(st.getText());
            // Warnungen sofort holen: ist ein kurzes Ergebnis gleich ausgelesen, wird die Anweisung
            // geschlossen, und der Oracle-Treiber beantwortet danach nichts mehr (ORA-17009).
            final SQLWarning warnings = jdbc.getWarnings();
            if (hasResult) {
                final ResultCursor cursor = openCursor(owner, st, jdbc, jdbc.getResultSet());
                keepOpen = true;
                List<Cell[]> page = readPage(cursor, PAGE_SIZE);
                final boolean more = cursor.resultSet != null;
                rows = page.size();
                final List<Cell[]> fPage = page;
                edt(new Runnable() {
                    @Override
                    public void run() {
                        cursor.append(fPage, more);
                        l.resultSet(cursor);
                    }
                });
                if (script) {
                    say(l, RunListener.Tone.TABLE, textTable(cursor.getColumns(), page, SCRIPT_ROWS));
                }
                say(l, RunListener.Tone.OK, rows + (rows == 1 ? " Zeile" : " Zeilen") + " geladen"
                        + (more ? ", weitere vorhanden" : "") + took(t0));
            } else {
                rows = Math.max(0, jdbc.getUpdateCount());
                noteTransaction(st);
                CompileUnit unit = st.getKind() == SqlStatement.Kind.DDL ? CompileUnit.parse(st.getText()) : null;
                List<OraError.Detail> compileErrors = unit == null ? null : readCompileErrors(con, unit, st.getText());
                if (compileErrors != null && !compileErrors.isEmpty()) {
                    final OraError err = new OraError(24344, unit.getType() + " " + unit.getName()
                            + " mit Kompilierfehlern erstellt", compileErrors.get(0).getOffset(), compileErrors);
                    drainOutputQuietly(con, l);
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            l.statementFailed(st, err);
                        }
                    });
                    done(l, st, false, t0, 0);
                    return false;
                }
                say(l, RunListener.Tone.OK, (unit != null ? unit.getType() + " " + unit.getName() + " kompiliert"
                        : feedback(st, rows)) + took(t0));
            }
            for (SQLWarning w = warnings; w != null; w = w.getNextWarning()) {
                say(l, RunListener.Tone.WARN, "Warnung: " + OraError.of(w).firstLine());
            }
            String hint = com.dan.oradev.text.TextHints.check(st.getText());
            if (hint != null) {
                say(l, RunListener.Tone.INFO, hint);
            }
            drainOutput(con, l);
            done(l, st, true, t0, rows);
            return true;
        } catch (SQLException | RuntimeException ex) {
            final OraError err = OraError.of(ex);
            drainOutputQuietly(con, l);
            edt(new Runnable() {
                @Override
                public void run() {
                    l.statementFailed(st, err);
                }
            });
            done(l, st, false, t0, 0);
            return false;
        } finally {
            current = null;
            if (!keepOpen) {
                closeQuietly(jdbc);
            }
        }
    }

    private void done(final RunListener l, final SqlStatement st, final boolean ok, long t0, final int rows) {
        final long millis = System.currentTimeMillis() - t0;
        edt(new Runnable() {
            @Override
            public void run() {
                l.statementDone(st, ok, millis, rows);
            }
        });
    }

    private void noteTransaction(SqlStatement st) {
        switch (st.getKind()) {
            case DML:
            case PLSQL:
                openTransaction = true;
                break;
            case TCL:
                if (!"SAVEPOINT".equals(st.getVerb())) {
                    openTransaction = false;
                }
                break;
            case DDL:
                openTransaction = false;   // DDL schließt die Transaktion implizit ab
                break;
            default:
                break;
        }
    }

    private static String feedback(SqlStatement st, int rows) {
        String n = rows + (rows == 1 ? " Zeile " : " Zeilen ");
        switch (st.getKind()) {
            case DML:
                if ("INSERT".equals(st.getVerb())) {
                    return n + "eingefügt";
                }
                if ("UPDATE".equals(st.getVerb())) {
                    return n + "aktualisiert";
                }
                if ("DELETE".equals(st.getVerb())) {
                    return n + "gelöscht";
                }
                return n + "zusammengeführt";
            case TCL:
                return "COMMIT".equals(st.getVerb()) ? "Commit ausgeführt"
                        : "ROLLBACK".equals(st.getVerb()) ? "Rollback ausgeführt" : "Savepoint gesetzt";
            case PLSQL:
                return "PL/SQL-Block ausgeführt";
            default:
                return st.getVerb() + " ausgeführt";
        }
    }

    private static String took(long t0) {
        double s = (System.currentTimeMillis() - t0) / 1000.0;
        DecimalFormat f = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return " (" + f.format(s) + " s)";
    }

    // ------------------------------------------------------------------ SQL*Plus-Befehle

    private boolean runSqlPlus(SqlStatement st, boolean script, RunListener l) {
        String line = st.getText();
        String upper = line.toUpperCase(Locale.ROOT);
        String verb = st.getVerb();
        if ("PROMPT".equals(verb)) {
            say(l, RunListener.Tone.ECHO, line.length() > 6 ? line.substring(6).trim() : "");
            return true;
        }
        if ("REM".equals(verb) || "REMARK".equals(verb)) {
            return true;
        }
        if ("SET".equals(verb) && upper.matches("SET\\s+SERVEROUT(PUT)?\\s+(ON|OFF).*")) {
            serverOutput = upper.matches("SET\\s+SERVEROUT(PUT)?\\s+ON.*");
            say(l, RunListener.Tone.INFO, "DBMS-Output " + (serverOutput ? "an" : "aus"));
            return true;
        }
        if ("EXEC".equals(verb) || "EXECUTE".equals(verb)) {
            String call = line.substring(verb.length()).trim();
            if (call.endsWith(";")) {
                call = call.substring(0, call.length() - 1);
            }
            SqlStatement block = new SqlStatement("BEGIN " + call + "; END;", st.getStart(), st.getEnd(),
                    SqlStatement.Kind.PLSQL, "BEGIN");
            return runOne(null, block, script, l);
        }
        say(l, RunListener.Tone.WARN, "SQL*Plus-Befehl übersprungen: " + st.firstLine(80));
        return true;
    }

    // ------------------------------------------------------------------ Plan, Commit, Rollback

    private void explainNow(final SqlStatement st, final RunListener l, final PlanSink sink) {
        long t0 = System.currentTimeMillis();
        Connection con = session.getConnection();
        Statement jdbc = null;
        // Eigene Kennung, damit genau dieser Plan gelesen und danach wieder entfernt wird
        String id = "ORADEV_" + Long.toString(System.nanoTime() & 0xFFFFFFFFFFL, 36).toUpperCase(Locale.ROOT);
        try {
            jdbc = con.createStatement();
            current = jdbc;
            jdbc.execute("EXPLAIN PLAN SET STATEMENT_ID = '" + id + "' FOR " + st.getText());
            StringBuilder sb = new StringBuilder();
            try (ResultSet rs = jdbc.executeQuery("SELECT plan_table_output FROM TABLE(DBMS_XPLAN.DISPLAY('PLAN_TABLE', '"
                    + id + "', 'TYPICAL'))")) {
                while (rs.next()) {
                    sb.append(rs.getString(1)).append('\n');
                }
            }
            if (sink != null) {
                try {
                    final List<String[]> rows = readAll(con, "SELECT " + PLAN_COLUMNS + " FROM plan_table WHERE statement_id = '"
                            + id + "' ORDER BY id", 5000);
                    edt(new Runnable() {
                        @Override
                        public void run() {
                            sink.plan(st, rows);
                        }
                    });
                } catch (SQLException | RuntimeException ex) {
                    say(l, RunListener.Tone.WARN, "Die Plantabelle ließ sich nicht lesen, der Plan-Graph bleibt leer: "
                            + OraError.of(ex).firstLine());
                }
            }
            try {
                jdbc.execute("DELETE FROM plan_table WHERE statement_id = '" + id + "'");
            } catch (SQLException | RuntimeException ex) {
                // Die Zeilen liegen in der Plantabelle der Sitzung; sie stören nicht.
            }
            say(l, RunListener.Tone.ECHO, sb.toString());
            say(l, RunListener.Tone.OK, "Ausführungsplan erstellt" + took(t0));
        } catch (SQLException | RuntimeException ex) {
            final OraError err = OraError.of(ex);
            edt(new Runnable() {
                @Override
                public void run() {
                    l.statementFailed(st, err);
                }
            });
            if (err.getCode() == 1039) {
                // Ausführen darf der Benutzer die Abfrage, erklären lassen aber nicht: Das verwirrt ohne Hinweis
                say(l, RunListener.Tone.INFO, "Die Abfrage liest Dictionary-Sichten (USER_…, ALL_…) oder fremde Views. "
                        + "Ausführen darfst du sie, aber für den Plan verlangt Oracle Leserechte auf die Tabellen dahinter. "
                        + "Mit eigenen Tabellen klappt F10; für Dictionary-Sichten braucht der Benutzer SELECT ANY DICTIONARY.");
            }
        } finally {
            current = null;
            closeQuietly(jdbc);
        }
        final long millis = System.currentTimeMillis() - t0;
        edt(new Runnable() {
            @Override
            public void run() {
                l.finished(1, 0, millis, false);
            }
        });
    }

    private void endTransaction(final boolean commit, final RunListener l) {
        submit(new Runnable() {
            @Override
            public void run() {
                long t0 = System.currentTimeMillis();
                try {
                    if (commit) {
                        session.getConnection().commit();
                    } else {
                        session.getConnection().rollback();
                    }
                    openTransaction = false;
                    say(l, RunListener.Tone.OK, (commit ? "Commit" : "Rollback") + " ausgeführt" + took(t0));
                } catch (SQLException | RuntimeException ex) {
                    say(l, RunListener.Tone.ERROR, OraError.of(ex).firstLine());
                }
                final long millis = System.currentTimeMillis() - t0;
                edt(new Runnable() {
                    @Override
                    public void run() {
                        l.finished(1, 0, millis, false);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ Ergebnisse

    private ResultCursor openCursor(Object owner, SqlStatement st, Statement jdbc, ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (int c = 1; c <= md.getColumnCount(); c++) {
            cols.add(new ResultCursor.Column(md.getColumnLabel(c), md.getColumnTypeName(c), md.getColumnType(c)));
        }
        ResultCursor cursor = new ResultCursor(owner, st, cols);
        cursor.jdbcStatement = jdbc;
        cursor.resultSet = rs;
        if (owner != null) {
            synchronized (cursors) {
                cursors.put(owner, cursor);
            }
        }
        return cursor;
    }

    /** Liest bis zu {@code max} Zeilen; ist das Ergebnis erschöpft, werden die JDBC-Objekte geschlossen. */
    private List<Cell[]> readPage(ResultCursor cursor, int max) throws SQLException {
        List<Cell[]> page = new ArrayList<Cell[]>();
        ResultSet rs = cursor.resultSet;
        if (rs == null) {
            return page;
        }
        int n = cursor.getColumns().size();
        boolean exhausted = false;
        try (RasterRefs refs = cursor.rasterColumn() >= 0 ? new RasterRefs(rs) : null) {
            while (page.size() < max) {
                if (!rs.next()) {
                    exhausted = true;
                    break;
                }
                Cell[] row = new Cell[n];
                for (int c = 0; c < n; c++) {
                    row[c] = readCell(rs, c + 1, cursor.getColumns().get(c), refs);
                }
                page.add(row);
            }
            if (refs != null && refs.getProblem() != null) {
                cursor.rasterProblem = refs.getProblem();
            }
        }
        if (exhausted) {
            releaseJdbc(cursor);
        }
        return page;
    }

    private void loadPage(final ResultCursor cursor, int max) {
        List<Cell[]> page = new ArrayList<Cell[]>();
        try {
            page = readPage(cursor, max);
        } catch (SQLException | RuntimeException ex) {
            releaseJdbc(cursor);
        }
        final List<Cell[]> fPage = page;
        final boolean more = cursor.resultSet != null;
        edt(new Runnable() {
            @Override
            public void run() {
                cursor.append(fPage, more);
            }
        });
    }

    private void closeCursorNow(Object owner) {
        if (owner == null) {
            return;
        }
        final ResultCursor old;
        synchronized (cursors) {
            old = cursors.remove(owner);
        }
        if (old != null) {
            releaseJdbc(old);
            edt(new Runnable() {
                @Override
                public void run() {
                    old.markClosed();
                }
            });
        }
    }

    private static void releaseJdbc(ResultCursor cursor) {
        ResultSet rs = cursor.resultSet;
        Statement st = cursor.jdbcStatement;
        cursor.resultSet = null;
        cursor.jdbcStatement = null;
        try {
            if (rs != null) {
                rs.close();
            }
        } catch (SQLException | RuntimeException ignore) {
            // nichts zu retten
        }
        closeQuietly(st);
    }

    private static void closeQuietly(Statement st) {
        try {
            if (st != null) {
                st.close();
            }
        } catch (SQLException | RuntimeException ignore) {
            // nichts zu retten
        }
    }

    /** Wandelt einen Spaltenwert in eine Zelle; LOBs und Objekte nur als Vorschau bzw. Etikett. */
    static Cell readCell(ResultSet rs, int col, ResultCursor.Column meta) throws SQLException {
        return readCell(rs, col, meta, null);
    }

    /**
     * @param refs löst die Verweise von GeoRaster-Zellen auf, wenn der Treiber die Attribute nicht hergibt; {@code null}: ohne
     */
    static Cell readCell(ResultSet rs, int col, ResultCursor.Column meta, RasterRefs refs) throws SQLException {
        try {
            return readCellRaw(rs, col, meta, refs);
        } catch (LinkageError ex) {
            // z. B. XMLType ohne xdb.jar: Der Treiber lädt eine Klasse, die das Programm nicht mitbringt
            return new Cell("[" + meta.getTypeName() + "]", Cell.Kind.OBJECT);
        }
    }

    private static Cell readCellRaw(ResultSet rs, int col, ResultCursor.Column meta, RasterRefs refs) throws SQLException {
        switch (meta.getSqlType()) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT: {
                BigDecimal v = rs.getBigDecimal(col);
                return v == null ? Cell.NULL : new Cell(v.toPlainString(), Cell.Kind.NUMBER);
            }
            case Types.FLOAT:
            case Types.DOUBLE:
            case Types.REAL:
            case 100:    // BINARY_FLOAT
            case 101: {  // BINARY_DOUBLE
                String v = rs.getString(col);
                return v == null ? Cell.NULL : new Cell(v, Cell.Kind.NUMBER);
            }
            case Types.DATE:
            case Types.TIMESTAMP:
            case -101:   // TIMESTAMP WITH TIME ZONE
            case -102: { // TIMESTAMP WITH LOCAL TIME ZONE
                Timestamp v = rs.getTimestamp(col);
                // Der Oracle-Treiber meldet DATE-Spalten als TIMESTAMP; der Typname verrät die Spalte.
                boolean dateType = meta.getSqlType() == Types.DATE || "DATE".equalsIgnoreCase(meta.getTypeName());
                return v == null ? Cell.NULL : new Cell(formatTime(v, dateType), Cell.Kind.DATE);
            }
            case Types.CLOB:
            case Types.NCLOB: {
                Clob v = rs.getClob(col);
                if (v == null) {
                    return Cell.NULL;
                }
                long len = v.length();
                String head = v.getSubString(1, (int) Math.min(len, LOB_PREVIEW));
                return new Cell(len > LOB_PREVIEW ? head + " … (" + len + " Zeichen)" : head, Cell.Kind.LOB);
            }
            case Types.BLOB: {
                Blob v = rs.getBlob(col);
                return v == null ? Cell.NULL : new Cell("BLOB (" + v.length() + " Bytes)", Cell.Kind.LOB);
            }
            case Types.BINARY:
            case Types.VARBINARY:
            case Types.LONGVARBINARY: {
                byte[] v = rs.getBytes(col);
                if (v == null) {
                    return Cell.NULL;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(v.length, 32); i++) {
                    sb.append(String.format("%02X", v[i] & 0xFF));
                }
                return new Cell(v.length > 32 ? sb + "… (" + v.length + " Bytes)" : sb.toString(), Cell.Kind.LOB);
            }
            case Types.STRUCT:
            case Types.ARRAY:
            case Types.OTHER:
            case Types.SQLXML:
            case 2007:   // OPAQUE (XMLType)
            case Types.REF:
            case -10: {  // REF CURSOR
                Object v = rs.getObject(col);
                if (v == null) {
                    return Cell.NULL;
                }
                if (SdoDecoder.isGeometryType(meta.getTypeName())) {
                    try {
                        Geometry g = SdoDecoder.decode(v);
                        if (g != null) {
                            return new Cell(g);
                        }
                    } catch (SQLException | RuntimeException ex) {
                        // unlesbare Geometrie: die Zeile bleibt sichtbar, die Zelle zeigt nur den Typ
                    }
                }
                if (ResultCursor.isRasterType(meta.getTypeName())) {
                    Cell raster = rasterCell(v);
                    if (raster == null && refs != null) {
                        raster = refs.ask(v);
                    }
                    if (raster != null) {
                        return raster;
                    }
                }
                return new Cell("[" + meta.getTypeName() + "]", Cell.Kind.OBJECT);
            }
            default: {
                String v = rs.getString(col);
                return v == null ? Cell.NULL : new Cell(v, Cell.Kind.TEXT);
            }
        }
    }

    /**
     * {@code true}, sobald feststeht, dass der Treiber die Attribute eines
     * SDO_GEORASTER nicht hergibt: Er wandelt dabei auch die XML-Metadaten um
     * und verlangt dafür die Klasse oracle.xdb.XMLType aus xdb6.jar, die das
     * Programm nicht mitbringt. Dann fragt {@link RasterRefs} die Datenbank.
     */
    private static volatile boolean rasterAttributesBlocked;

    /**
     * Liest aus einem SDO_GEORASTER, wo seine Zellen liegen: Attribut 3 ist
     * die Rasterdatentabelle, Attribut 4 die Nummer.
     *
     * @return die Zelle oder {@code null}, wenn sich der Verweis so nicht lesen lässt
     */
    static Cell rasterCell(Object value) {
        if (rasterAttributesBlocked) {
            return null;
        }
        Object[] a = null;
        Throwable problem = null;
        try {
            Object raw = value.getClass().getMethod("getOracleAttributes").invoke(value);
            if (raw instanceof Object[]) {
                a = (Object[]) raw;
            }
        } catch (java.lang.reflect.InvocationTargetException ex) {
            problem = ex.getCause();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            a = null;
        }
        if (a == null && value instanceof java.sql.Struct) {
            try {
                a = ((java.sql.Struct) value).getAttributes();
            } catch (SQLException | RuntimeException | LinkageError ex) {
                problem = ex;
            }
        }
        if (a == null && problem != null && String.valueOf(problem).contains("oracle.xdb.XMLType")) {
            rasterAttributesBlocked = true;
        }
        if (a == null || a.length < 4 || a[2] == null || a[3] == null) {
            return null;
        }
        return rasterCell(plainValue(a[2]), plainValue(a[3]));
    }

    private static Cell rasterCell(String table, String id) {
        try {
            return table == null || table.trim().isEmpty() || id == null ? null
                    : Cell.raster(table.trim(), new BigDecimal(id.trim()).longValueExact());
        } catch (NumberFormatException | ArithmeticException ex) {
            return null;
        }
    }

    /**
     * Fragt die Datenbank, wo die Zellen eines GeoRaster liegen. Das Objekt
     * aus dem Ergebnis geht dazu unverändert als Bindewert zurück, und die
     * Datenbank liest seine beiden Attribute: zuerst mit einem kleinen
     * Block, wenn der nicht geht mit einer Abfrage. Das kostet je Zeile
     * einen Weg zur Datenbank, braucht aber keine weitere Bibliothek.
     * Scheitert beides, bleibt es für diese Seite dabei: Die Zellen zeigen
     * dann nur den Typ.
     */
    static final class RasterRefs implements AutoCloseable {

        static final String BLOCK = "DECLARE\n"
                + "  g MDSYS.SDO_GEORASTER;\n"
                + "BEGIN\n"
                + "  g := ?;\n"
                + "  ? := g.rasterDataTable;\n"
                + "  ? := g.rasterID;\n"
                + "END;";
        static final String QUERY = "SELECT g.r.rasterDataTable, g.r.rasterID\n"
                + "FROM (SELECT CAST(? AS MDSYS.SDO_GEORASTER) AS r FROM dual) g";

        /** Welcher der beiden Wege zuletzt ging: 0 der Block, 1 die Abfrage. */
        private static volatile int way;

        private final ResultSet rs;
        private CallableStatement call;
        private PreparedStatement query;
        private boolean failed;
        private String problem;

        RasterRefs(ResultSet rs) {
            this.rs = rs;
        }

        /** Warum die Datenbank den Verweis nicht geliefert hat; {@code null}, wenn alles ging. */
        String getProblem() { return failed ? problem : null; }

        Cell ask(Object struct) {
            for (int attempt = 0; attempt < 2 && !failed; attempt++) {
                try {
                    return way == 0 ? byBlock(struct) : byQuery(struct);
                } catch (SQLException | RuntimeException | LinkageError ex) {
                    if (problem == null) {
                        problem = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage().trim();
                    }
                    close();
                    way = 1 - way;
                    failed = attempt == 1;
                }
            }
            return null;
        }

        private Cell byBlock(Object struct) throws SQLException {
            if (call == null) {
                call = rs.getStatement().getConnection().prepareCall(BLOCK);
                call.registerOutParameter(2, Types.VARCHAR);
                call.registerOutParameter(3, Types.NUMERIC);
            }
            call.setObject(1, struct);
            call.execute();
            String table = call.getString(2);
            BigDecimal id = call.getBigDecimal(3);
            return rasterCell(table, id == null ? null : id.toPlainString());
        }

        private Cell byQuery(Object struct) throws SQLException {
            if (query == null) {
                query = rs.getStatement().getConnection().prepareStatement(QUERY);
            }
            query.setObject(1, struct);
            try (ResultSet r = query.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                String table = r.getString(1);
                BigDecimal id = r.getBigDecimal(2);
                return rasterCell(table, id == null ? null : id.toPlainString());
            }
        }

        @Override
        public void close() {
            for (Statement st : new Statement[] {call, query}) {
                if (st != null) {
                    try {
                        st.close();
                    } catch (SQLException | RuntimeException ex) {
                        // die Anweisung endet spätestens mit der Verbindung
                    }
                }
            }
            call = null;
            query = null;
        }
    }

    /** Der Wert eines Attributs als Text: JDBC-Werte direkt, die Werte des Oracle-Treibers über {@code stringValue()}. */
    private static String plainValue(Object o) {
        if (o instanceof String || o instanceof Number) {
            return o.toString();
        }
        try {
            Object s = o.getClass().getMethod("stringValue").invoke(o);
            return s == null ? null : s.toString();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static String formatTime(Timestamp v, boolean dateType) {
        String full = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(v);
        if (dateType && full.endsWith(" 00:00:00")) {
            return full.substring(0, 10);
        }
        if (!dateType && v.getNanos() != 0) {
            return full + String.format(".%03d", v.getNanos() / 1000000);
        }
        return full;
    }

    /** Texttabelle für die Skriptausgabe, Spalten auf 40 Zeichen begrenzt. */
    static String textTable(List<ResultCursor.Column> cols, List<Cell[]> rows, int maxRows) {
        int n = cols.size();
        int shown = Math.min(rows.size(), maxRows);
        int[] width = new int[n];
        for (int c = 0; c < n; c++) {
            width[c] = Math.min(40, cols.get(c).getName().length());
        }
        for (int r = 0; r < shown; r++) {
            for (int c = 0; c < n; c++) {
                width[c] = Math.max(width[c], Math.min(40, oneLine(rows.get(r)[c]).length()));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < n; c++) {
            sb.append(pad(cols.get(c).getName(), width[c], false)).append(c < n - 1 ? "  " : "\n");
        }
        for (int c = 0; c < n; c++) {
            for (int k = 0; k < width[c]; k++) {
                sb.append('-');
            }
            sb.append(c < n - 1 ? "  " : "\n");
        }
        for (int r = 0; r < shown; r++) {
            for (int c = 0; c < n; c++) {
                Cell cell = rows.get(r)[c];
                sb.append(pad(oneLine(cell), width[c], cell.getKind() == Cell.Kind.NUMBER)).append(c < n - 1 ? "  " : "\n");
            }
        }
        if (rows.size() > shown) {
            sb.append("… ").append(rows.size() - shown).append(" weitere Zeilen im Grid\n");
        }
        return sb.toString();
    }

    private static String oneLine(Cell cell) {
        return cell.isNull() ? "(null)" : cell.getText().replace('\n', ' ').replace('\r', ' ');
    }

    private static String pad(String s, int width, boolean right) {
        String t = s.length() > width ? s.substring(0, Math.max(1, width - 1)) + "…" : s;
        StringBuilder sb = new StringBuilder();
        if (right) {
            for (int k = t.length(); k < width; k++) {
                sb.append(' ');
            }
            return sb.append(t).toString();
        }
        sb.append(t);
        for (int k = t.length(); k < width; k++) {
            sb.append(' ');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ DBMS_OUTPUT

    private void enableOutputOnce(Connection con) {
        if (!serverOutput || outputEnabled) {
            return;
        }
        outputEnabled = true;
        try (CallableStatement cs = con.prepareCall("BEGIN DBMS_OUTPUT.ENABLE(NULL); END;")) {
            cs.execute();
        } catch (SQLException | RuntimeException ex) {
            // Ohne DBMS_OUTPUT läuft alles weiter, nur ohne dessen Zeilen.
        }
    }

    private void drainOutput(Connection con, RunListener l) throws SQLException {
        String text = readOutput(con);
        if (!text.isEmpty()) {
            say(l, RunListener.Tone.DBMS, text);
        }
    }

    /** Holt die wartenden Zeilen aus DBMS_OUTPUT; leer, wenn es keine gibt. */
    private String readOutput(Connection con) throws SQLException {
        if (!serverOutput || !outputEnabled) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (CallableStatement cs = con.prepareCall("BEGIN DBMS_OUTPUT.GET_LINE(?, ?); END;")) {
            cs.registerOutParameter(1, Types.VARCHAR);
            cs.registerOutParameter(2, Types.INTEGER);
            for (int guard = 0; guard < 100000; guard++) {
                cs.execute();
                if (cs.getInt(2) != 0) {
                    break;
                }
                String line = cs.getString(1);
                sb.append(line == null ? "" : line).append('\n');
            }
        }
        return sb.toString();
    }

    private void drainOutputQuietly(Connection con, RunListener l) {
        try {
            drainOutput(con, l);
        } catch (SQLException | RuntimeException ignore) {
            // Die eigentliche Fehlermeldung zählt.
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private static void say(final RunListener l, final RunListener.Tone tone, final String text) {
        edt(new Runnable() {
            @Override
            public void run() {
                l.message(tone, text);
            }
        });
    }

    private static void edt(Runnable r) {
        if (r != null) {
            SwingUtilities.invokeLater(r);
        }
    }
}
