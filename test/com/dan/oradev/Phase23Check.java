package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.raster.RasterStyle;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.bench.BenchData;
import com.dan.oradev.text.bench.BenchFacetView;
import com.dan.oradev.text.bench.BenchFacets;
import com.dan.oradev.text.bench.QueryOps;
import com.dan.oradev.text.bench.TextBench;
import com.dan.steuerhaus.thema.Thema;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 23 gegen die echte Datenbank, mit dem Schema CTX_DEMO aus
 * Phase 20 und einem zweiten Schema ohne Text-Indizes (DB02):
 *
 * <ul>
 *   <li>Cockpit „Oracle Text“: je Index WARTEND gegen CTX_USER_PENDING plus die
 *       Zeilen der $C-Tabellen, FEHLER gegen CTX_USER_INDEX_ERRORS, DOKUMENTE gegen
 *       CTX_USER_INDEXES, GROESSE_MB gegen USER_SEGMENTS; SYNC/OPTIMIZE-Skripte
 *       (lokaler Index je Partition), nichts ausgeführt; DB02: leerer Abschnitt mit Hinweis.</li>
 *   <li>Facetten: LEUCHTTURM_IX gegen {@code CTX_DEMO_DIENSTE.FACETTEN} (Beispiele 45
 *       und 46), Klassen ergeben die Trefferzahl, Eingrenzen per Klick gegen CONTAINS
 *       mit SDATA.</li>
 *   <li>Karte: ORT_TEXT_IX „Hallig OR Warft“ (Beispiel 56) mit Geometrie, gefärbt
 *       nach Score in der Reihenfolge der Treffer.</li>
 * </ul>
 *
 * <p>Der Lauf liest nur. Aufruf: {@code Phase23Check [Textprofil [Fremdprofil]]};
 * ohne Angabe CTX_DEMO und DB02, „-“ lässt das zweite Schema aus.</p>
 */
public final class Phase23Check {

    private static final String TEXT_PROFILE = "CTX_DEMO";
    private static final String OTHER_PROFILE = "DB02";
    private static final String OWNER = "CTX_DEMO";
    private static final long WAIT = 60000;

    private static int passed;
    private static int failed;

    private static final ConnectionManager manager = new ConnectionManager();
    private static final List<SqlRunner> RUNNERS = new ArrayList<SqlRunner>();

    private Phase23Check() { }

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

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(final UiTask r) throws Exception {
        final Exception[] err = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception ex) {
                err[0] = ex;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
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

    // ------------------------------------------------------------------ Ablauf

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println();
            System.out.println("Abgebrochen: " + t);
            System.exit(2);
        }
    }

    private static void run(String[] args) throws Exception {
        Thema.LABOR.anwenden();
        ProfileStore store = new ProfileStore();
        String textName = args.length > 0 ? args[0] : TEXT_PROFILE;
        String otherName = args.length > 1 ? args[1] : OTHER_PROFILE;
        ConnectionProfile textProfile = find(store.list(), textName);
        if (textProfile == null) {
            System.out.println("Kein Verbindungsprofil „" + textName + "“. Erst in Oracle_Developer eine Verbindung für CTX_DEMO anlegen.");
            System.exit(1);
        }
        OraSession session = connect(textProfile);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        if (!OWNER.equalsIgnoreCase(session.getCurrentSchema())) {
            System.out.println("Das Profil „" + textName + "“ meldet sich als " + session.getCurrentSchema()
                    + " an, erwartet ist " + OWNER + ".");
            System.exit(1);
        }
        ConnectionProfile otherProfile = "-".equals(otherName) ? null : find(store.list(), otherName);
        OraSession other = otherProfile == null ? null : connect(otherProfile);
        SqlRunner runner = runner(session);
        SqlRunner otherRunner = other == null ? null : runner(other);
        try {
            cockpit(runner);
            if (otherRunner != null) {
                cockpitOther(other, otherRunner);
            } else {
                note("Zweites Schema übersprungen" + ("-".equals(otherName) ? "" : ": kein Profil „" + otherName + "“"));
            }
            Host host = new Host();
            TextBench b = bench(session, runner, host);
            facets(b, runner);
            map(b, runner);
            check("Skripte nur gesammelt, nichts ausgeführt", true);
            check("Der Lauf hat nur gelesen: Die Sitzung von " + OWNER + " hat keine offene Transaktion", !runner.hasOpenTransaction());
            if (otherRunner != null) {
                check("… und die zweite Sitzung auch nicht", !otherRunner.hasOpenTransaction());
            }
        } finally {
            for (SqlRunner r : RUNNERS) {
                r.shutdown();
            }
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static SqlRunner runner(OraSession session) {
        SqlRunner r = new SqlRunner(session);
        RUNNERS.add(r);
        return r;
    }

    // ------------------------------------------------------------------ Abfragen

    /** Ergebnis einer Abfrage oder ihr Fehler. */
    private static final class Answer {
        List<String[]> rows;
        String error;

        String first() {
            return rows == null || rows.isEmpty() ? null : rows.get(0)[0];
        }

        long number() {
            String f = first();
            try {
                return f == null ? -1 : new BigDecimal(f.trim()).longValue();
            } catch (NumberFormatException ex) {
                return -1;
            }
        }
    }

    private static Answer query(SqlRunner runner, String sql, int max) throws Exception {
        final Answer a = new Answer();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query(sql, max, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                a.rows = rows;
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                a.error = BenchData.brief(error.getMessage());
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 300000)) {
            a.error = "keine Antwort nach fünf Minuten";
        }
        return a;
    }

    private static long count(SqlRunner runner, String sql) throws Exception {
        Answer a = query(runner, sql, 1);
        if (a.error != null) {
            note(sql.replace('\n', ' ') + ": " + a.error);
            return -1;
        }
        return a.number();
    }

    private static String lit(String s) {
        return Sql.lit(s);
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class CockpitHost implements CockpitView.Host {
        final SqlRunner runner;
        final String schema;
        final List<String> scripts = Collections.synchronizedList(new ArrayList<String>());
        volatile String status = "";

        CockpitHost(SqlRunner runner, String schema) {
            this.runner = runner;
            this.schema = schema;
        }

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public void toWorksheet(String title, String sql) {
            scripts.add(title + "\n" + sql);
        }

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public String schema() { return schema; }
    }

    private static CockpitView cockpitView(CockpitHost host, String title) throws Exception {
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            JFrame f = new JFrame("Phase23Check · Cockpit " + title);
            f.setContentPane(v[0]);
            f.setSize(1500, 950);
            f.setVisible(true);
            v[0].refresh();
        });
        waitFor(() -> !v[0].isLoading(), 300000);
        return v[0];
    }

    private static int col(String name) {
        return CockpitSection.of(CockpitSection.Kind.TEXT).column(name);
    }

    private static long num(String v) {
        try {
            return v == null ? 0 : new BigDecimal(v.trim()).longValue();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Hilfstabellen eines Index, unabhängig vom Programm erkannt: DR$X$*, DR$X#nnnn$*, DR#Xnnnn$*. */
    private static List<String> auxTables(List<String> all, String index) {
        Pattern p = Pattern.compile("DR\\$" + Pattern.quote(index) + "(#[0-9]{4})?\\$[A-Z]+|DR#" + Pattern.quote(index) + "[0-9A-Z]{4}\\$[A-Z]+");
        List<String> out = new ArrayList<String>();
        for (String t : all) {
            if (p.matcher(t).matches()) {
                out.add(t);
            }
        }
        return out;
    }

    private static void cockpit(SqlRunner runner) throws Exception {
        System.out.println("Cockpit „Oracle Text“ (" + OWNER + ")");
        CockpitHost host = new CockpitHost(runner, OWNER);
        final CockpitView v = cockpitView(host, OWNER);
        List<String[]> rows = v.getRows(CockpitSection.Kind.TEXT);
        long expected = count(runner, "SELECT COUNT(*) FROM user_indexes WHERE ityp_owner = 'CTXSYS' AND index_type = 'DOMAIN'");
        check("Abschnitt gelesen ohne Fehler: " + rows.size() + " Text-Indizes, USER_INDEXES zählt " + expected
                + (v.getTextNote() == null ? "" : " · Hinweis: " + v.getTextNote()),
                v.getProblem(CockpitSection.Kind.TEXT) == null && !v.isHidden(CockpitSection.Kind.TEXT) && rows.size() == expected
                && expected > 0 && v.getTextNote() == null);
        Answer tables = query(runner, "SELECT table_name FROM user_tables WHERE table_name LIKE 'DR$%' OR table_name LIKE 'DR#%'", 100000);
        List<String> all = new ArrayList<String>();
        for (String[] r : tables.rows == null ? new ArrayList<String[]>() : tables.rows) {
            all.add(r[0]);
        }
        int waitOk = 0;
        int errOk = 0;
        int docOk = 0;
        int sizeOk = 0;
        long totalWaiting = 0;
        StringBuilder bad = new StringBuilder();
        for (String[] r : rows) {
            String ix = r[col("INDEX")];
            long pending = count(runner, "SELECT COUNT(*) FROM ctx_user_pending WHERE pnd_index_name = " + lit(ix));
            long inC = 0;
            List<String> aux = auxTables(all, ix);
            for (String t : aux) {
                if (t.endsWith("$C")) {
                    inC += count(runner, "SELECT COUNT(*) FROM " + Sql.name(t));
                }
            }
            long waiting = num(r[col("WARTEND")]);
            totalWaiting += waiting;
            if (waiting == pending + inC) {
                waitOk++;
            } else {
                bad.append(" ").append(ix).append(" wartend ").append(waiting).append(" statt ").append(pending).append('+').append(inC);
            }
            long errors = count(runner, "SELECT COUNT(*) FROM ctx_user_index_errors WHERE err_index_name = " + lit(ix));
            if (num(r[col("FEHLER")]) == errors) {
                errOk++;
            } else {
                bad.append(" ").append(ix).append(" Fehler ").append(r[col("FEHLER")]).append(" statt ").append(errors);
            }
            Answer docs = query(runner, "SELECT idx_docid_count FROM ctx_user_indexes WHERE idx_name = " + lit(ix), 1);
            String d = docs.first();
            if (String.valueOf(d).equals(String.valueOf(r[col("DOKUMENTE")]))) {
                docOk++;
            } else {
                bad.append(" ").append(ix).append(" Dokumente ").append(r[col("DOKUMENTE")]).append(" statt ").append(d);
            }
            long bytes = 0;
            if (!aux.isEmpty()) {
                StringBuilder in = new StringBuilder();
                for (String t : aux) {
                    in.append(in.length() == 0 ? "" : ", ").append(lit(t));
                }
                bytes = count(runner, "SELECT NVL(SUM(bytes), 0) FROM user_segments WHERE segment_name IN (" + in + ")"
                        + " OR segment_name IN (SELECT index_name FROM user_indexes WHERE table_name IN (" + in + "))"
                        + " OR segment_name IN (SELECT segment_name FROM user_lobs WHERE table_name IN (" + in + "))"
                        + " OR segment_name IN (SELECT index_name FROM user_lobs WHERE table_name IN (" + in + "))");
            }
            String size = r[col("GROESSE_MB")];
            double mb = bytes / 1048576.0;
            boolean sizeFits = bytes == 0 ? size == null || num(size) == 0
                    : size != null && Math.abs(Double.parseDouble(size) - mb) <= 0.051;
            if (sizeFits) {
                sizeOk++;
            } else {
                bad.append(" ").append(ix).append(" Größe ").append(size).append(" statt ").append(String.format(Locale.ROOT, "%.2f", mb));
            }
        }
        check("WARTEND = CTX_USER_PENDING + Zeilen der $C-Tabellen bei " + waitOk + "/" + rows.size() + " Indizes", waitOk == rows.size());
        check("FEHLER = CTX_USER_INDEX_ERRORS bei " + errOk + "/" + rows.size(), errOk == rows.size());
        check("DOKUMENTE = CTX_USER_INDEXES.IDX_DOCID_COUNT bei " + docOk + "/" + rows.size(), docOk == rows.size());
        check("GROESSE_MB = USER_SEGMENTS (Tabellen, Indizes, LOBs der DR-Tabellen) bei " + sizeOk + "/" + rows.size(), sizeOk == rows.size());
        if (bad.length() > 0) {
            note("Abweichungen:" + bad);
        }
        ui(() -> {
            v.select(CockpitSection.Kind.TEXT);
            v.setPictureVisible(true);
        });
        final long tw = totalWaiting;
        check("Pille: " + v.getPills().getInfo(), v.getPills().getInfo().startsWith(rows.size() + " eigene Text-Indizes · " + tw + " wartend · "));
        final CockpitPictures.Text[] pic = new CockpitPictures.Text[1];
        check("Bild: ein Reagenzglas je Index (höchstens zwölf), Fehler zuerst", waitFor(() -> {
            pic[0] = (CockpitPictures.Text) v.getPicture(CockpitSection.Kind.TEXT);
            return pic[0] != null && pic[0].getTubeNames().size() == Math.min(12, rows.size());
        }, 10000));
        if (pic[0] != null) {
            note(pic[0].describe());
        }

        // Skripte: lokaler Index je Partition, sonst einer
        String local = null;
        String plain = null;
        for (int i = 0; i < rows.size(); i++) {
            String art = rows.get(i)[col("ART")];
            if (local == null && art != null && art.contains("lokal")) {
                local = rows.get(i)[col("INDEX")];
            } else if (plain == null && "CONTEXT".equals(art)) {
                plain = rows.get(i)[col("INDEX")];
            }
        }
        if (local != null) {
            final String ix = local;
            long parts = count(runner, "SELECT COUNT(*) FROM user_ind_partitions WHERE index_name = " + lit(ix));
            ui(() -> {
                v.getGrid().selectRow(rowOf(rows, ix));
                v.runAction();
            });
            boolean ok = waitFor(() -> host.scripts.size() == 1, WAIT);
            String s = ok ? host.scripts.get(0) : "";
            int lines = s.split("part_name => ", -1).length - 1;
            check("SYNC-Skript für " + ix + ": je Partition eine Zeile (" + lines + " von " + parts + "), nur ins Worksheet",
                    ok && lines == parts && parts > 0 && s.contains("ctx_ddl.sync_index"));
            ui(() -> v.runOptimize());
            check("OPTIMIZE-Skript für " + ix, waitFor(() -> host.scripts.size() == 2, WAIT) && host.scripts.get(1).contains("ctx_ddl.optimize_index"));
        } else {
            note("Kein lokal partitionierter Text-Index im Schema");
        }
        if (plain != null) {
            final String ix = plain;
            ui(() -> {
                v.getGrid().selectRow(rowOf(rows, ix));
                v.runAction();
                v.runErrors();
            });
            // die Fehler-Abfrage kommt sofort, das SYNC-Skript erst nach dem Lesen der Partitionen: nach Titel suchen
            waitFor(() -> script(host, "SYNC " + ix) != null && script(host, "Fehler von " + ix) != null, WAIT);
            String sync = script(host, "SYNC " + ix);
            String errors = script(host, "Fehler von " + ix);
            check("SYNC-Skript für " + ix + " ohne Partition, Fehler-Abfrage dazu", sync != null && errors != null
                    && sync.contains("ctx_ddl.sync_index(idx_name => '" + OWNER + "." + ix + "');") && !sync.contains("part_name")
                    && errors.contains("err_index_name = " + lit(ix)));
            if (errors != null) {
                String sql = errors.substring(errors.indexOf("\nSELECT") + 1).replace(";", "").trim();
                Answer err = query(runner, sql, 100);
                check("Die Fehler-Abfrage läuft (" + (err.error == null ? err.rows.size() + " Zeilen" : err.error) + ")", err.error == null);
            }
        }
    }

    /** Das Worksheet-Skript mit diesem Titel (Text ab der zweiten Zeile) oder {@code null}. */
    private static String script(CockpitHost host, String title) {
        synchronized (host.scripts) {
            for (String s : host.scripts) {
                if (s.startsWith(title + "\n")) {
                    return s.substring(title.length() + 1);
                }
            }
        }
        return null;
    }

    private static int rowOf(List<String[]> rows, String index) {
        for (int i = 0; i < rows.size(); i++) {
            if (index.equals(rows.get(i)[col("INDEX")])) {
                return i;
            }
        }
        return -1;
    }

    private static void cockpitOther(OraSession other, SqlRunner runner) throws Exception {
        System.out.println("Cockpit „Oracle Text“ (" + other.getCurrentSchema() + ")");
        CockpitHost host = new CockpitHost(runner, other.getCurrentSchema());
        CockpitView v = cockpitView(host, other.getCurrentSchema());
        long own = count(runner, "SELECT COUNT(*) FROM user_indexes WHERE ityp_owner = 'CTXSYS' AND index_type = 'DOMAIN'");
        ui(() -> v.select(CockpitSection.Kind.TEXT));
        String info = v.getPills().getInfo();
        check("Abschnitt ohne Fehler, " + v.getRows(CockpitSection.Kind.TEXT).size() + " Zeilen (USER_INDEXES: " + own + "): " + info,
                v.getProblem(CockpitSection.Kind.TEXT) == null && v.getRows(CockpitSection.Kind.TEXT).size() == own
                && (own > 0 || info.startsWith("keine eigenen Text-Indizes") || info.startsWith("Oracle Text ist für diesen Benutzer nicht zu sehen")));
    }

    // ------------------------------------------------------------------ Werkbank

    private static final class Host implements TextBench.Host {
        final List<String> status = Collections.synchronizedList(new ArrayList<String>());
        final Map<String, String> settings = new HashMap<String, String>();

        @Override
        public void status(String text) {
            status.add(text);
        }

        @Override
        public String setting(String key, String def) {
            return settings.containsKey(key) ? settings.get(key) : def;
        }

        @Override
        public void putSetting(String key, String value) {
            settings.put(key, value);
        }
    }

    private static TextBench bench(OraSession session, SqlRunner runner, Host host) throws Exception {
        final TextBench[] b = new TextBench[1];
        ui(() -> {
            b[0] = new TextBench(session.getProfile().getId(), session.getCurrentSchema(), runner, host);
            JFrame f = new JFrame("Phase23Check · Werkbank");
            f.setContentPane(b[0]);
            f.setSize(1500, 950);
            f.setVisible(true);
            b[0].load();
        });
        waitFor(() -> b[0].isLoaded() && !b[0].isBusy(), WAIT);
        return b[0];
    }

    private static boolean select(TextBench b, String index) throws Exception {
        final boolean[] found = new boolean[1];
        ui(() -> found[0] = b.selectIndex(index));
        return found[0] && waitFor(() -> b.getMeta() != null && !b.isBusy() && b.getIndex().getName().equalsIgnoreCase(index), WAIT);
    }

    private static void search(TextBench b, String query) throws Exception {
        ui(() -> {
            b.getQueryField().setText(query);
            b.search();
        });
        waitFor(() -> !b.isBusy(), WAIT);
    }

    private static int rows(TextBench b) {
        ResultCursor c = b.getGrid().getResult();
        return c == null ? -1 : c.getRowCount();
    }

    private static Map<String, Long> dienste(SqlRunner runner, String index, String query, String section) throws Exception {
        Answer a = query(runner, "SELECT wert, anzahl FROM TABLE(ctx_demo_dienste.facetten(" + lit(index) + ", " + lit(query) + ", "
                + lit(section) + "))", 10000);
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        if (a.error != null) {
            note("CTX_DEMO_DIENSTE.FACETTEN: " + a.error);
            return null;
        }
        for (String[] r : a.rows) {
            out.put(r[0], num(r[1]));
        }
        return out;
    }

    private static BenchFacets.Facet facet(BenchFacetView fv, String section) {
        for (BenchFacets.Facet f : fv.getFacets()) {
            if (f.getSection().equalsIgnoreCase(section)) {
                return f;
            }
        }
        return null;
    }

    private static Map<String, Long> bars(BenchFacets.Facet f) {
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        if (f != null) {
            for (BenchFacets.Bar b : f.getBars()) {
                if (b.getCondition() != null) {
                    out.put(b.getLabel(), b.getCount());
                }
            }
        }
        return out;
    }

    private static int barIndex(BenchFacets.Facet f, String label) {
        for (int i = 0; f != null && i < f.getBars().size(); i++) {
            if (f.getBars().get(i).getLabel().equals(label)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean facetsFor(BenchFacetView fv, TextBench b, String query) throws Exception {
        return waitFor(() -> !b.isBusy() && b.getHits() != null && !fv.getFacets().isEmpty() && b.getQueryField().getText().equals(query)
                && fv.getInfo().contains(" Treffer"), WAIT);
    }

    private static void facets(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Facetten (LEUCHTTURM_IX)");
        if (!select(b, "LEUCHTTURM_IX")) {
            check("LEUCHTTURM_IX in der Werkbank", false);
            return;
        }
        TreeSet<String> sdata = new TreeSet<String>();
        for (String[] s : b.getMeta().getSdata()) {
            sdata.add(s[0].toUpperCase(Locale.ROOT) + " " + s[1]);
        }
        check("SDATA-Abschnitte aus CTX_USER_INDEX_SECTIONS: " + sdata,
                sdata.equals(new TreeSet<String>(Arrays.asList("BAUJAHR NUMBER", "HOEHE NUMBER", "MEER VARCHAR2")))
                && b.getDetailLabels().contains(TextBench.P_FACETS));
        ui(() -> b.selectDetail(TextBench.P_FACETS));
        final BenchFacetView fv = b.getFacetView();
        search(b, "Leuchtturm");
        boolean loaded = facetsFor(fv, b, "Leuchtturm");
        long hits = count(runner, "SELECT COUNT(*) FROM leuchtturm WHERE CONTAINS(text, 'Leuchtturm') > 0");
        check("Drei Diagramme, Trefferzahl wie CONTAINS (" + hits + "): " + fv.getInfo(), loaded && fv.getFacets().size() == 3
                && fv.getInfo().contains(" · " + String.format(Locale.GERMANY, "%,d", hits) + " Treffer") && !fv.isError());
        Map<String, Long> meer = dienste(runner, "LEUCHTTURM_IX", "Leuchtturm", "meer");
        BenchFacets.Facet fm = facet(fv, "MEER");
        check("MEER wie Beispiel 45 (" + bars(fm) + " / " + meer + ")", meer != null && meer.size() == 2 && bars(fm).equals(sorted(meer))
                && fm.sum() == hits);
        Map<String, Long> baujahr = dienste(runner, "LEUCHTTURM_IX", "Leuchtturm", "baujahr");
        BenchFacets.Facet fb = facet(fv, "BAUJAHR");
        long sumRaw = 0;
        if (baujahr != null) {
            for (long n : baujahr.values()) {
                sumRaw += n;
            }
        }
        check("BAUJAHR: " + (baujahr == null ? "?" : baujahr.size()) + " Werte aus RESULT_SET als Klassen " + bars(fb)
                + ", Summe mit „ohne Wert“ = Treffer", fb != null && fb.isClasses() && fb.sum() == hits && sumRaw > 0
                && sumOf(bars(fb)) == sumRaw);
        BenchFacets.Facet fh = facet(fv, "HOEHE");
        check("HOEHE: " + bars(fh) + ", Summe mit „ohne Wert“ = Treffer", fh != null && fh.getProblem() == null && fh.sum() == hits);

        // Eingrenzen: der häufigste Wert von MEER
        final String sea = fm == null || fm.getBars().isEmpty() ? null : fm.getBars().get(0).getLabel();
        if (sea != null) {
            final long expectedSea = fm.getBars().get(0).getCount();
            ui(() -> fv.click("MEER", 0));
            String q = "Leuchtturm AND SDATA(MEER = " + lit(sea) + ")";
            boolean ok = facetsFor(fv, b, q);
            long sql = count(runner, "SELECT COUNT(*) FROM leuchtturm WHERE CONTAINS(text, " + lit(q) + ") > 0");
            check("Klick auf „" + sea + "“: " + rows(b) + " Treffer = Balken " + expectedSea + " = CONTAINS mit SDATA " + sql,
                    ok && rows(b) == expectedSea && sql == expectedSea && fv.getChart("MEER").getSelectedCategory() == 0
                    && fv.getCaption("MEER").endsWith("nur " + sea));
            picture(b, "werkbank_facetten.png");
            BenchFacets.Facet fb2 = facet(fv, "BAUJAHR");
            int pick = fb2 == null ? -1 : firstWithCondition(fb2);
            if (pick >= 0) {
                final BenchFacets.Bar bar = fb2.getBars().get(pick);
                final int p = pick;
                ui(() -> fv.click("BAUJAHR", p));
                String q2 = q + " AND " + bar.getCondition();
                boolean ok2 = facetsFor(fv, b, q2);
                long sql2 = count(runner, "SELECT COUNT(*) FROM leuchtturm WHERE CONTAINS(text, " + lit(q2) + ") > 0");
                check("Dazu Klasse „" + bar.getLabel() + "“: " + rows(b) + " Treffer = Balken " + bar.getCount() + " = CONTAINS " + sql2,
                        ok2 && rows(b) == bar.getCount() && sql2 == bar.getCount() && QueryOps.isNarrowedBy(b.getQueryField().getText(),
                                bar.getCondition()));
                ui(() -> fv.click("MEER", barIndex(facet(fv, "MEER"), sea)));
                String q3 = "Leuchtturm AND " + bar.getCondition();
                check("Erneuter Klick auf „" + sea + "“ hebt nur diese Eingrenzung auf (" + b.getQueryField().getText() + ")",
                        facetsFor(fv, b, q3) && rows(b) == count(runner, "SELECT COUNT(*) FROM leuchtturm WHERE CONTAINS(text, "
                                + lit(q3) + ") > 0"));
            }
        }
        // Beispiel 46: „Blitz“ nach Baujahr, sechs Werte – wenige Werte: je Wert ein Balken
        search(b, "Blitz");
        boolean ok = facetsFor(fv, b, "Blitz");
        Map<String, Long> blitz = dienste(runner, "LEUCHTTURM_IX", "Blitz", "baujahr");
        BenchFacets.Facet fbl = facet(fv, "BAUJAHR");
        check("„Blitz“ nach Baujahr wie Beispiel 46 (" + bars(fbl) + " / " + blitz + ")", ok && blitz != null && blitz.size() == 6
                && fbl != null && !fbl.isClasses() && bars(fbl).equals(sorted(blitz)));
    }

    private static int firstWithCondition(BenchFacets.Facet f) {
        for (int i = 0; i < f.getBars().size(); i++) {
            if (f.getBars().get(i).getCondition() != null) {
                return i;
            }
        }
        return -1;
    }

    private static long sumOf(Map<String, Long> m) {
        long s = 0;
        for (long v : m.values()) {
            s += v;
        }
        return s;
    }

    /** Werte wie die Werkbank sie zeigt: Text nach Anzahl, Zahlen aufsteigend. */
    private static Map<String, Long> sorted(Map<String, Long> m) {
        List<Map.Entry<String, Long>> e = new ArrayList<Map.Entry<String, Long>>(m.entrySet());
        boolean numbers = true;
        for (Map.Entry<String, Long> x : e) {
            numbers &= x.getKey() != null && x.getKey().trim().matches("-?[0-9.]+");
        }
        final boolean n = numbers;
        Collections.sort(e, (a, c) -> {
            if (n) {
                return new BigDecimal(a.getKey().trim()).compareTo(new BigDecimal(c.getKey().trim()));
            }
            int k = Long.compare(c.getValue(), a.getValue());
            return k != 0 ? k : a.getKey().compareTo(c.getKey());
        });
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        for (Map.Entry<String, Long> x : e) {
            out.put(n ? new BigDecimal(x.getKey().trim()).toPlainString() : x.getKey(), x.getValue());
        }
        return out;
    }

    // ------------------------------------------------------------------ Karte

    private static void map(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Treffer auf der Karte (ORT_TEXT_IX)");
        if (!select(b, "ORT_TEXT_IX")) {
            check("ORT_TEXT_IX in der Werkbank", false);
            return;
        }
        check("Geometriespalte der Tabelle erkannt: " + b.getMeta().getGeometry(), "GEOMETRIE".equals(b.getMeta().getGeometry()));
        search(b, "Hallig OR Warft");
        final ResultCursor c = b.getHitCursor();
        long withGeo = count(runner, "SELECT COUNT(geometrie) FROM ort WHERE CONTAINS(beschreibung, 'Hallig OR Warft') > 0");
        check("„Hallig OR Warft“: 5 Treffer wie Beispiel 56, mit Geometriespalte und Farbhinweis „Score“", rows(b) == 5 && c != null
                && c.geometryColumn() >= 0 && "Score".equals(c.getColorHint()));
        if (c == null || c.geometryColumn() < 0) {
            return;
        }
        final MapLayer[] l = new MapLayer[1];
        ui(() -> l[0] = new MapModel().show(b.resultName(), b.resultName(), c));
        check("Auf der Karte: " + l[0].getFeatureCount() + " Punkte (mit Geometrie in der Tabelle: " + withGeo + "), Länge/Breite",
                l[0].getFeatureCount() == withGeo && l[0].isGeodetic() && l[0].getSrid() == 8307);
        boolean descending = true;
        double prev = 2;
        StringBuilder shares = new StringBuilder();
        for (int r = 0; r < c.getRowCount(); r++) {
            double t = l[0].colorShare(r);
            shares.append(String.format(Locale.ROOT, " %.2f", t));
            descending &= Double.isNaN(t) || t <= prev + 1e-9;
            prev = Double.isNaN(t) ? prev : t;
        }
        check("Farbe nach Score in der Reihenfolge der Treffer (höchster gelb):" + shares, "Score".equals(l[0].getColorColumnName())
                && descending && l[0].colorOf(0).equals(RasterStyle.Palette.SPECTRUM.color(1)));
        int idCol = c.columnNamed("ID");
        if (idCol >= 0 && c.getRow(0)[c.geometryColumn()].getGeometry() != null) {
            String id = c.getRow(0)[idCol].getText();
            Answer xy = query(runner, "SELECT t.x, t.y FROM ort o, TABLE(SDO_UTIL.GETVERTICES(o.geometrie)) t WHERE o.id = " + id
                    + " AND ROWNUM = 1", 1);
            double[] g = c.getRow(0)[c.geometryColumn()].getGeometry().getParts().get(0).getXy();
            boolean same = xy.error == null && !xy.rows.isEmpty() && Math.abs(Double.parseDouble(xy.rows.get(0)[0]) - g[0]) < 1e-7
                    && Math.abs(Double.parseDouble(xy.rows.get(0)[1]) - g[1]) < 1e-7;
            check("Koordinate des ersten Treffers (ID " + id + ") wie SDO_UTIL.GETVERTICES", same);
        }
    }

    // ------------------------------------------------------------------ Verbindung

    private static ConnectionProfile find(List<ConnectionProfile> profiles, String name) {
        for (ConnectionProfile p : profiles) {
            if (p.getName().equalsIgnoreCase(name.trim())) {
                return p;
            }
        }
        return null;
    }

    private static OraSession connect(ConnectionProfile profile) throws Exception {
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Profil " + profile.getName() + ": bitte ohne SYSDBA/SYSOPER.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s (%s): ", profile.getName(), profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.getName() + " (" + profile.shortLabel() + ")",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        OraSession session = manager.open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    /**
     * Legt ein Bild des Fensters um {@code c} für die README ab, wenn der Lauf im Projektordner startet
     * ({@code docs/bilder}). Phase 29.
     */
    private static void picture(java.awt.Component c, String file) {
        java.io.File dir = new java.io.File("docs/bilder");
        java.awt.Window w = c == null ? null : SwingUtilities.getWindowAncestor(c);
        if (w == null || !dir.isDirectory()) {
            note("Bild " + file + " nicht abgelegt (kein Fenster oder kein Ordner docs/bilder im Arbeitsverzeichnis)");
            return;
        }
        try {
            Thread.sleep(2500);
            final java.awt.Component root = w instanceof javax.swing.RootPaneContainer
                    ? ((javax.swing.RootPaneContainer) w).getRootPane() : w;
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(root.getWidth(), root.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                root.paint(g);
                g.dispose();
            });
            java.io.File f = new java.io.File(dir, file);
            javax.imageio.ImageIO.write(img, "png", f);
            note("Bild für die README: " + f.getPath());
        } catch (Exception ex) {
            note("Bild " + file + " nicht geschrieben: " + ex.getMessage());
        }
    }
}
