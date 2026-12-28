package com.dan.oradev.info;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Liest alles für eine Claude-Info aus der Datenbank. Jede Abfrage für sich:
 * scheitert eine (etwa ORA-00942, weil eine Sicht nicht lesbar ist), steht
 * ihr Fehler im Ergebnis und der Rest läuft weiter. Nur ein Abbruch durch den
 * Benutzer beendet das Lesen. Geschrieben wird nichts; einzig DBMS_METADATA
 * wird für die DDL eingestellt und danach zurückgesetzt.
 */
public final class InfoReader {

    /** Meldet, woran der Leser gerade ist (auf dem Thread des Lesens). */
    public interface Progress {
        void step(String what);
    }

    /** Ergebnis einer Abfrage: Zeilen oder ein Fehler. */
    public static final class Result {
        private final InfoSource.Rows rows;
        private final String error;

        Result(InfoSource.Rows rows, String error) {
            this.rows = rows;
            this.error = error;
        }

        /** Zeilen; bei Fehler leer, nie {@code null}. */
        public InfoSource.Rows rows() {
            return rows != null ? rows : new InfoSource.Rows(Collections.<String>emptyList(),
                    Collections.<String[]>emptyList());
        }

        public boolean ok() { return error == null; }
        /** Fehler (erste Zeile, z. B. „ORA-00942: …“) oder {@code null}. */
        public String error() { return error; }
    }

    /** Alles Gelesene; daraus baut {@link InfoComposer} die Info. */
    public static final class Data {
        final Map<String, Result> results = new LinkedHashMap<String, Result>();
        /** DDL je Tabelle. */
        final Map<String, Result> tableDdl = new LinkedHashMap<String, Result>();
        /** DDL je Index (nur Indizes, die nicht zu einem Constraint gehören). */
        final Map<String, Result> indexDdl = new LinkedHashMap<String, Result>();
        /** Beispielzeilen je Tabelle. */
        final Map<String, Result> samples = new LinkedHashMap<String, Result>();
        /** Warum die DDL fehlt oder unvollständig ist, sonst {@code null}. */
        String ddlProblem;
        /** Wie die DDL gelesen wurde (Massenabruf oder einzeln, mit Grund). */
        String ddlNote;
        int statements;
        long millis;
        /** Dauer je Marke in Millisekunden (gleiche Marken zusammengezählt). */
        final Map<String, Long> timings = new LinkedHashMap<String, Long>();
        /** Zahl der Aufrufe je Marke. */
        final Map<String, Integer> calls = new LinkedHashMap<String, Integer>();

        void time(String tag, long t0) {
            String k = tag == null ? "?" : tag;
            timings.merge(k, (System.nanoTime() - t0) / 1000000L, Long::sum);
            calls.merge(k, 1, Integer::sum);
        }

        /** Ergebnis einer Marke; {@code null}, wenn die Abfrage nicht lief. */
        public Result get(String tag) {
            return results.get(tag);
        }

        public Map<String, Result> getTableDdl() { return tableDdl; }
        public Map<String, Result> getIndexDdl() { return indexDdl; }
        public Map<String, Result> getSamples() { return samples; }
        public String getDdlProblem() { return ddlProblem; }
        /** Wie die DDL gelesen wurde, z. B. „Massenabruf (DBMS_METADATA.OPEN/FETCH_DDL)“; {@code null} ohne DDL. */
        public String getDdlNote() { return ddlNote; }
        /** Zahl der ausgeführten Anweisungen. */
        public int getStatements() { return statements; }
        public long getMillis() { return millis; }
        /** Dauer je Marke in Millisekunden, z. B. {@code CI:columns} oder {@code CI:ddl:TABLE:HAFEN}. */
        public Map<String, Long> getTimings() { return timings; }
        /** Zahl der Aufrufe je Marke (gleiche Schlüssel wie {@link #getTimings()}). */
        public Map<String, Integer> getCalls() { return calls; }
    }

    /** Wie groß das Schema ist, für die Schätzung im Dialog. */
    public static final class Counts {
        public final long tables;
        public final long columns;
        public final long views;
        public final long constraints;
        public final long indexes;
        public final long objects;
        public final long specLines;
        public final long bodyLines;

        public Counts(long tables, long columns, long views, long constraints, long indexes, long objects,
                long specLines, long bodyLines) {
            this.tables = tables;
            this.columns = columns;
            this.views = views;
            this.constraints = constraints;
            this.indexes = indexes;
            this.objects = objects;
            this.specLines = specLines;
            this.bodyLines = bodyLines;
        }

        /**
         * Grobe Schätzung der Tokens der Markdown-Datei (etwa 3,5 Zeichen je Token):
         * Grundgerüst, je Tabelle Übersicht und DDL, je Spalte zwei Zeilen, Quelltext.
         */
        public long estimateTokens(boolean bodies, boolean samples) {
            double t = 2500 + tables * 190 + columns * 34 + views * 120 + constraints * 30 + indexes * 40 + objects * 6
                    + specLines * 11;
            if (bodies) {
                t += bodyLines * 11;
            }
            if (samples) {
                t += Math.min(tables, InfoOptions.SAMPLE_TABLES) * 40 + columns * InfoOptions.SAMPLE_ROWS * 9;
            }
            return Math.round(t / 100.0) * 100;
        }
    }

    private final InfoSource src;
    private final InfoOptions opt;
    private final Progress progress;
    private final BooleanSupplier cancelled;
    private final Data data;

    private InfoReader(InfoSource src, InfoOptions opt, Progress progress, BooleanSupplier cancelled) {
        this(src, opt, progress, cancelled, new Data());
    }

    private InfoReader(InfoSource src, InfoOptions opt, Progress progress, BooleanSupplier cancelled, Data data) {
        this.data = data;
        this.src = src;
        this.opt = opt;
        this.progress = progress == null ? w -> { } : progress;
        this.cancelled = cancelled == null ? () -> false : cancelled;
    }

    /** Liest den Umfang des Schemas (eine Abfrage). */
    public static Counts counts(InfoSource src, String owner, boolean own) throws SQLException {
        InfoSource.Rows r = src.query(InfoSql.counts(owner, own));
        return new Counts(n(r.get(0, 0)), n(r.get(0, 1)), n(r.get(0, 2)), n(r.get(0, 3)), n(r.get(0, 4)),
                n(r.get(0, 5)), n(r.get(0, 6)), n(r.get(0, 7)));
    }

    /**
     * Liest alles.
     *
     * @throws SQLException nur bei Abbruch (ORA-01013) oder wenn {@code cancelled} wahr wird
     */
    public static Data read(InfoSource src, InfoOptions opt, Progress progress, BooleanSupplier cancelled)
            throws SQLException {
        InfoReader r = new InfoReader(src, opt, progress, cancelled);
        long t0 = System.currentTimeMillis();
        r.readAll();
        r.data.millis = System.currentTimeMillis() - t0;
        return r.data;
    }

    /** Liest zu einem schon gelesenen Schema die Beispielzeilen nach. */
    public static void readSamples(InfoSource src, InfoOptions opt, Data data, BooleanSupplier cancelled) throws SQLException {
        Result tables = data.get(InfoSource.tag(InfoSql.tables(opt.getOwner(), opt.isOwn())));
        Result columns = data.get(InfoSource.tag(InfoSql.columns(opt.getOwner(), opt.isOwn())));
        data.samples.clear();
        if (tables != null && columns != null) {
            new InfoReader(src, opt, null, cancelled, data).samples(opt.getOwner(), names(tables), columns);
        }
    }

    /**
     * Liest nur, was das GRANT-Skript braucht: Umgebung (Container, installierte Komponenten), Benutzer, System- und
     * Rollenrechte, Objektrechte, Quotas, Directories, aufrufbare Pakete – dazu immer Rechte und Rollen der Sitzung
     * (der angemeldete Benutzer, für die Rechte von Oracle_Developer selbst).
     */
    public static Data readRights(InfoSource src, InfoOptions opt) throws SQLException {
        InfoReader r = new InfoReader(src, opt, null, null);
        long t0 = System.currentTimeMillis();
        String owner = opt.getOwner();
        r.run(InfoSql.env());
        r.run(InfoSql.registry());
        r.run(InfoSql.sessionPrivs());
        r.run(InfoSql.sessionRoles());
        r.run(InfoSql.directories());
        if (opt.isOwn()) {
            r.run(InfoSql.userOwn());
            r.run(InfoSql.sysPrivs());
            r.run(InfoSql.roles());
            r.run(InfoSql.privsReceived());
            r.run(InfoSql.quotas());
            r.run(InfoSql.packages());
        } else {
            if (!r.run(InfoSql.userForeign(owner)).ok()) {
                r.run(InfoSql.userForeignAll(owner));
            }
            r.run(InfoSql.sysPrivsForeign(owner));
            r.run(InfoSql.rolesForeign(owner));
            r.run(InfoSql.privsReceivedForeign(owner));
            r.run(InfoSql.quotasForeign(owner));
        }
        r.data.millis = System.currentTimeMillis() - t0;
        return r.data;
    }

    // ------------------------------------------------------------------ Ablauf

    private void readAll() throws SQLException {
        String owner = opt.getOwner();
        boolean own = opt.isOwn();

        step("Umgebung");
        run(InfoSql.env());
        if (!run(InfoSql.version()).ok()) {
            run(InfoSql.versionOld());
        }
        run(InfoSql.registry());
        run(InfoSql.nls());
        if (!run(InfoSql.parameters()).ok()) {
            run(InfoSql.maxStringProbe());
        }

        step("Rechte");
        if (own) {
            run(InfoSql.userOwn());
            run(InfoSql.sysPrivs());
            run(InfoSql.sessionPrivs());
            run(InfoSql.roles());
            run(InfoSql.sessionRoles());
            run(InfoSql.privsReceived());
            run(InfoSql.privsMade());
            run(InfoSql.quotas());
            run(InfoSql.directories());
            run(InfoSql.packages());
            for (String v : InfoSql.PROBES) {
                run(InfoSql.probe(v));
            }
        } else {
            if (!run(InfoSql.userForeign(owner)).ok()) {
                run(InfoSql.userForeignAll(owner));
            }
            run(InfoSql.sysPrivsForeign(owner));
            run(InfoSql.rolesForeign(owner));
            run(InfoSql.privsReceivedForeign(owner));
            run(InfoSql.privsMadeForeign(owner));
            run(InfoSql.quotasForeign(owner));
        }

        step("Objekte");
        run(InfoSql.objectCounts(owner, own));
        run(InfoSql.invalid(owner, own));
        run(InfoSql.errors(owner, own));
        run(own ? InfoSql.segments() : InfoSql.segmentsForeign(owner));

        step("Tabellen und Spalten");
        Result tables = run(InfoSql.tables(owner, own));
        Result columns = run(InfoSql.columns(owner, own));
        run(InfoSql.lobs(owner, own));
        run(InfoSql.partitioned(owner, own));

        step("Schlüssel und Indizes");
        Result constraints = run(InfoSql.constraints(owner, own));
        Result indexes = run(InfoSql.indexes(owner, own));
        run(InfoSql.indexExpressions(owner, own));
        run(InfoSql.identityColumns(owner, own));
        run(InfoSql.triggers(owner, own));

        step("Quelltext");
        run(InfoSql.sourceLines(owner, own));
        run(InfoSql.source(owner, own, opt.isBodies()));
        run(InfoSql.arguments(owner, own));
        run(InfoSql.types(owner, own));

        step("Weitere Objekte");
        run(InfoSql.sequences(owner, own));
        run(InfoSql.views(owner, own));
        run(InfoSql.mviews(owner, own));
        run(InfoSql.synonyms(owner, own));
        run(InfoSql.publicSynonyms(owner));
        run(InfoSql.jobs(owner, own));
        run(InfoSql.dbLinks(owner, own));

        step("Spatial");
        Result meta = run(InfoSql.geomMetadata(owner, own));
        List<String> srids = new ArrayList<String>();
        for (String[] row : meta.rows().getRows()) {
            String s = row.length > 2 ? row[2] : null;
            if (s != null && !srids.contains(s)) {
                srids.add(s);
            }
        }
        if (!srids.isEmpty()) {
            run(InfoSql.srsNames(srids));
        }
        run(InfoSql.georaster(owner, own));

        step("Oracle Text und JSON");
        Result ctx = run(InfoSql.textIndexes(owner, own));
        if (ctx.ok()) {
            run(InfoSql.textIndexObjects(owner, own));
            run(InfoSql.textIndexValues(owner, own));
            run(InfoSql.textPreferences(owner, own));
            run(InfoSql.textSectionGroups(owner, own));
            run(InfoSql.textSections(owner, own));
            run(InfoSql.textStoplists(owner, own));
            run(InfoSql.textThesauri(owner, own));
            if (own) {
                run(InfoSql.textPolicies());
            }
        }
        run(InfoSql.jsonColumns(owner, own));

        List<String> tableNames = names(tables);
        if (opt.isSamples() && !tableNames.isEmpty()) {
            samples(owner, tableNames, columns);
        }
        if (!tableNames.isEmpty()) {
            ddl(owner, tableNames, constraints, indexes);
        }
    }

    private void samples(String owner, List<String> tables, Result columns) throws SQLException {
        Map<String, List<String[]>> cols = new LinkedHashMap<String, List<String[]>>();
        for (String[] r : columns.rows().getRows()) {
            String t = v(r, 0);
            if (t != null) {
                cols.computeIfAbsent(t, k -> new ArrayList<String[]>()).add(new String[] {v(r, 2), v(r, 3)});
            }
        }
        int k = 0;
        for (String t : tables) {
            if (k >= InfoOptions.SAMPLE_TABLES) {
                break;
            }
            List<String[]> c = cols.get(t);
            if (c == null || c.isEmpty()) {
                continue;
            }
            k++;
            step("Beispielzeilen " + t + " (" + k + "/" + Math.min(tables.size(), InfoOptions.SAMPLE_TABLES) + ")");
            data.samples.put(t, exec(InfoSql.sample(owner, t, c)));
        }
    }

    /**
     * DDL der Tabellen und der Indizes, die nicht zu einem Constraint gehören: erst als Massenabruf
     * ({@code DBMS_METADATA.OPEN}/{@code FETCH_DDL}, Einstellungen nur am Griff), scheitert der, einzeln mit
     * {@code GET_DDL} und Sitzungs-Einstellung, die danach zurückgesetzt wird.
     */
    private void ddl(String owner, List<String> tables, Result constraints, Result indexes) throws SQLException {
        step("DDL");
        Set<String> tableSet = new HashSet<String>(tables);
        Set<String> backing = new HashSet<String>();
        for (String[] c : constraints.rows().getRows()) {
            String type = v(c, 2);
            if (("P".equals(type) || "U".equals(type)) && v(c, 13) != null) {
                backing.add(v(c, 13));
            }
        }
        // Indizes je Besitzer (fast immer nur das Schema selbst)
        Map<String, List<String>> idx = new LinkedHashMap<String, List<String>>();
        for (String[] x : indexes.rows().getRows()) {
            String table = v(x, 0);
            String name = v(x, 1);
            String type = v(x, 2);
            String idxOwner = v(x, 11) == null ? owner : v(x, 11);
            if (table == null || name == null || !tableSet.contains(table) || backing.contains(name)
                    || "IOT - TOP".equals(type)) {
                continue;
            }
            idx.computeIfAbsent(idxOwner, k -> new ArrayList<String>()).add(name);
        }
        step("DDL der " + tables.size() + " Tabellen");
        Map<String, String> t = bulk("TABLE", owner, tables);
        if (t == null) {
            ddlSingle(owner, tables, idx);
            return;
        }
        for (String name : tables) {
            String ddl = t.get(name);
            data.tableDdl.put(name, ddl != null ? text(ddl) : new Result(null, "von DBMS_METADATA nicht geliefert"));
        }
        if (t.isEmpty() && !tables.isEmpty()) {
            data.ddlProblem = "DDL nicht lesbar: DBMS_METADATA lieferte nichts"
                    + (opt.isOwn() ? "." : " – für ein fremdes Schema braucht es die Rolle SELECT_CATALOG_ROLE.");
            return;
        }
        int n = 0;
        for (List<String> l : idx.values()) {
            n += l.size();
        }
        if (n > 0) {
            step("DDL der " + n + " Indizes");
        }
        for (Map.Entry<String, List<String>> e : idx.entrySet()) {
            Map<String, String> x = bulk("INDEX", e.getKey(), e.getValue());
            for (String name : e.getValue()) {
                String ddl = x == null ? null : x.get(name);
                data.indexDdl.put(name, ddl != null ? text(ddl) : new Result(null, x == null
                        ? "Massenabruf gescheitert: " + data.ddlNote : "von DBMS_METADATA nicht geliefert"));
            }
        }
    }

    private static Result text(String ddl) {
        return new Result(InfoSource.Rows.of(Collections.singletonList(new String[] {ddl})), null);
    }

    /**
     * Ein Massenabruf (ein Block je Gruppe von Namen); Ergebnis Name → DDL, mehrere Teile eines Objekts
     * aneinandergehängt. {@code null}, wenn der Abruf scheiterte (Grund in {@code ddlNote}).
     */
    private Map<String, String> bulk(String type, String owner, List<String> names) throws SQLException {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String block : InfoSql.ddlBulk(type, owner, names)) {
            checkCancel();
            data.statements++;
            long t0 = System.nanoTime();
            String all;
            try {
                all = src.callClob(block);
            } catch (SQLException ex) {
                if (InfoSource.isCancel(ex)) {
                    throw ex;
                }
                data.ddlNote = "einzeln mit GET_DDL (Massenabruf " + type + " scheiterte: " + first(ex) + ")";
                return null;
            } catch (RuntimeException ex) {
                data.ddlNote = "einzeln mit GET_DDL (Massenabruf " + type + " scheiterte: " + ex + ")";
                return null;
            } finally {
                data.time("CI:ddlbulk:" + type, t0);
            }
            if (all == null) {
                continue;
            }
            for (String part : all.split(String.valueOf(InfoSql.BULK_NAME))) {
                int sep = part.indexOf(InfoSql.BULK_DDL);
                if (sep < 0) {
                    continue;
                }
                String name = part.substring(0, sep);
                String ddl = part.substring(sep + 1);
                out.merge(name, ddl, (a, b) -> a + "\n" + b);
            }
        }
        if (data.ddlNote == null) {
            data.ddlNote = "Massenabruf (DBMS_METADATA.OPEN/FETCH_DDL)";
        }
        return out;
    }

    /** Rückfall: DDL je Objekt mit GET_DDL; DBMS_METADATA wird für die Sitzung eingestellt und danach zurückgesetzt. */
    private void ddlSingle(String owner, List<String> tables, Map<String, List<String>> idx) throws SQLException {
        try {
            src.call(InfoSql.ddlTransforms());
            data.statements++;
        } catch (SQLException ex) {
            if (InfoSource.isCancel(ex)) {
                throw ex;
            }
            data.ddlProblem = "DBMS_METADATA ließ sich nicht einstellen: " + first(ex);
            return;
        }
        try {
            int fails = 0;
            String lastError = null;
            int i = 0;
            for (String t : tables) {
                i++;
                step("DDL " + t + " (" + i + "/" + tables.size() + ")");
                Result r = exec(InfoSql.ddl("TABLE", owner, t));
                data.tableDdl.put(t, r);
                if (r.ok()) {
                    fails = 0;
                } else {
                    fails++;
                    lastError = r.error();
                    if (fails >= 3 && data.tableDdl.size() == fails) {
                        data.ddlProblem = "DDL nicht lesbar (" + lastError + "); nach drei Tabellen aufgegeben.";
                        return;
                    }
                }
            }
            for (Map.Entry<String, List<String>> e : idx.entrySet()) {
                for (String name : e.getValue()) {
                    data.indexDdl.put(name, exec(InfoSql.ddl("INDEX", e.getKey(), name)));
                }
            }
        } finally {
            try {
                src.call(InfoSql.ddlReset());
                data.statements++;
            } catch (SQLException ex) {
                if (data.ddlProblem == null) {
                    data.ddlProblem = "DBMS_METADATA nicht zurückgesetzt: " + first(ex);
                }
            }
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private void step(String what) throws SQLException {
        checkCancel();
        progress.step(what);
    }

    private void checkCancel() throws SQLException {
        if (cancelled.getAsBoolean()) {
            throw new SQLException("ORA-01013: Benutzer hat das Lesen abgebrochen", "72000", 1013);
        }
    }

    /** Führt eine markierte Abfrage aus und legt ihr Ergebnis unter der Marke ab. */
    private Result run(String sql) throws SQLException {
        Result r = exec(sql);
        data.results.put(InfoSource.tag(sql), r);
        return r;
    }

    private Result exec(String sql) throws SQLException {
        checkCancel();
        data.statements++;
        long t0 = System.nanoTime();
        try {
            return new Result(src.query(sql), null);
        } catch (SQLException ex) {
            if (InfoSource.isCancel(ex)) {
                throw ex;
            }
            return new Result(null, first(ex));
        } catch (RuntimeException ex) {
            return new Result(null, ex.getClass().getSimpleName() + ": " + ex.getMessage());
        } finally {
            data.time(InfoSource.tag(sql), t0);
        }
    }

    static String first(Throwable ex) {
        String m = ex.getMessage();
        if (m == null || m.trim().isEmpty()) {
            return ex.getClass().getSimpleName();
        }
        m = m.trim();
        int nl = m.indexOf('\n');
        return (nl < 0 ? m : m.substring(0, nl)).trim();
    }

    private static List<String> names(Result r) {
        List<String> out = new ArrayList<String>();
        for (String[] row : r.rows().getRows()) {
            String n = v(row, 0);
            if (n != null) {
                out.add(n);
            }
        }
        return out;
    }

    static String v(String[] row, int i) {
        return row == null || i < 0 || i >= row.length ? null : row[i];
    }

    static long n(String s) {
        if (s == null) {
            return 0;
        }
        try {
            return Math.round(Double.parseDouble(s.trim().replace(',', '.')));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static String upper(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT);
    }
}
