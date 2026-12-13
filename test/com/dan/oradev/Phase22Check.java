package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.bench.BenchData;
import com.dan.oradev.text.bench.BenchExample;
import com.dan.oradev.text.bench.BenchIndex;
import com.dan.oradev.text.bench.BenchQuery;
import com.dan.oradev.text.bench.TextBench;
import com.dan.steuerhaus.thema.Thema;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 22 (Textsuche-Werkbank) gegen die echte Datenbank, mit dem
 * Schema CTX_DEMO aus Phase 20: Jedes Beispiel aus {@code CTX_BEISPIEL} mit
 * reiner Textbedingung läuft über die Werkbank und wird mit der festgezogenen
 * Zahl verglichen und zusätzlich mit dem Original-SQL des Beispiels gezählt.
 * Dazu Treffer, Score, Ausschnitte, Markierungen (gegen
 * {@code CTX_DEMO_DIENSTE.MARKUP}), Wörter (gegen {@code TOKENS}), Erklärbaum
 * (gegen {@code ERKLAERE}), Nachbarn (gegen {@code WOERTER}), COUNT_HITS
 * (gegen {@code TREFFER}), die Masken für CATSEARCH, MATCHES und JSON, die
 * besonderen Datenquellen (Mehrspalten, Detail, USER_DATASTORE, BLOB,
 * Verzeichnis, HTML, XML, Mehrsprachen, lokal partitioniert) und das SQL für
 * das Worksheet, das hier gezählt wird. Mit einer zweiten Verbindung (DB02)
 * wird ein Index aus CTX_DEMO als fremder Index geöffnet.
 *
 * <p>Der Lauf liest nur: Die CTX-Aufrufe der Werkbank sind autonome Blöcke,
 * die Erklär-Tabelle wird im selben Block geleert, Skripte fürs Worksheet
 * werden nur gesammelt. Aufruf: {@code Phase22Check [Textprofil [Fremdprofil]]};
 * ohne Angabe CTX_DEMO und DB02, „-“ lässt das fremde Schema aus.</p>
 */
public final class Phase22Check {

    private static final String TEXT_PROFILE = "CTX_DEMO";
    private static final String OTHER_PROFILE = "DB02";
    private static final String OWNER = "CTX_DEMO";
    private static final long WAIT = 60000;

    private static int passed;
    private static int failed;

    private static final ConnectionManager manager = new ConnectionManager();
    private static final List<SqlRunner> RUNNERS = new ArrayList<SqlRunner>();

    private Phase22Check() { }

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
            int explainRows = count(runner, "SELECT COUNT(*) FROM ctx_erklaerung");
            Host host = new Host();
            TextBench b = bench(session, runner, host, "Werkbank " + OWNER);
            catalog(b, runner);
            examples(b, runner);
            search(b, runner, host);
            details(b, runner);
            operators(b, runner);
            masks(b, runner, host);
            sources(b, runner);
            countHits(runner);
            if (otherRunner != null) {
                foreign(other, otherRunner);
            } else {
                note("Fremdes Schema übersprungen" + ("-".equals(otherName) ? "" : ": kein Profil „" + otherName + "“"));
            }
            check("Erklär-Tabelle wieder wie vorher (" + explainRows + " Zeilen): Die Werkbank räumt im selben Block ab",
                    count(runner, "SELECT COUNT(*) FROM ctx_erklaerung") == explainRows);
            check("Skripte nur gesammelt, nichts angelegt: " + host.scripts.size() + " Worksheet-Texte", true);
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
                return f == null ? -1 : Long.parseLong(f.trim());
            } catch (NumberFormatException ex) {
                return -1;
            }
        }

        List<String> column(int c) {
            List<String> out = new ArrayList<String>();
            if (rows != null) {
                for (String[] r : rows) {
                    out.add(r[c]);
                }
            }
            return out;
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

    private static int count(SqlRunner runner, String sql) throws Exception {
        Answer a = query(runner, sql, 1);
        if (a.error != null) {
            note(sql.replace('\n', ' ') + ": " + a.error);
            return -1;
        }
        return (int) a.number();
    }

    /** Eine Arbeit auf dem Ausführungs-Thread; Wert oder Fehlertext. */
    private static Object[] work(SqlRunner runner, SqlRunner.Work<Object> w) throws Exception {
        final Object[] out = new Object[2];
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.work(w, false, new SqlRunner.WorkCallback<Object>() {
            @Override
            public void done(Object value) {
                out[0] = value;
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                out[1] = BenchData.brief(error.getMessage());
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 300000)) {
            out[1] = "keine Antwort nach fünf Minuten";
        }
        return out;
    }

    // ------------------------------------------------------------------ Werkbank

    /** Sammelt Meldungen und Worksheet-Texte; Einstellungen nur im Speicher. */
    private static final class Host implements TextBench.Host {
        final List<String> status = Collections.synchronizedList(new ArrayList<String>());
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        final Map<String, String> settings = new HashMap<String, String>();

        @Override
        public void status(String text) {
            status.add(text);
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {profileId, title, sql});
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

    private static TextBench bench(OraSession session, SqlRunner runner, Host host, String title) throws Exception {
        final TextBench[] b = new TextBench[1];
        ui(() -> {
            b[0] = new TextBench(session.getProfile().getId(), session.getCurrentSchema(), runner, host);
            JFrame f = new JFrame("Phase22Check · " + title);
            f.setContentPane(b[0]);
            f.setSize(1500, 950);
            f.setVisible(true);
            b[0].load();
        });
        waitFor(() -> b[0].isLoaded() && !b[0].isBusy(), WAIT);
        return b[0];
    }

    private static boolean idle(TextBench b) throws Exception {
        return waitFor(() -> !b.isBusy(), WAIT);
    }

    private static boolean select(TextBench b, String index) throws Exception {
        final boolean[] found = new boolean[1];
        ui(() -> found[0] = b.selectIndex(index));
        return found[0] && waitFor(() -> b.getMeta() != null && !b.isBusy() && b.getIndex().getName().equalsIgnoreCase(index), WAIT);
    }

    /** Sucht und wartet, bis Treffer, Ausschnitte und Vorschau da sind. */
    private static void search(TextBench b, String query, String condition, String path) throws Exception {
        ui(() -> {
            b.getQueryField().setText(query);
            b.getConditionField().setText(condition == null ? "" : condition);
            b.getPathField().setText(path == null ? "$" : path);
            b.search();
        });
        idle(b);
    }

    private static int rows(TextBench b) {
        ResultCursor c = b.getGrid().getResult();
        return c == null ? -1 : c.getRowCount();
    }

    /** Spaltennamen ohne Geometriespalte (seit Phase 23 tragen Treffer einer Tabelle mit SDO_GEOMETRY sie für die Karte). */
    private static List<String> columns(ResultCursor c) {
        List<String> out = new ArrayList<String>();
        if (c != null) {
            for (ResultCursor.Column col : c.getColumns()) {
                if (!col.getTypeName().toUpperCase(Locale.ROOT).endsWith("SDO_GEOMETRY")) {
                    out.add(col.getName());
                }
            }
        }
        return out;
    }

    private static String cell(ResultCursor c, int r, int col) {
        return c.getRow(r)[col].getText();
    }

    /** Zeilen mit markiertem Ausschnitt («…»). */
    private static int marked(TextBench b) {
        ResultCursor c = b.getGrid().getResult();
        int col = columns(c).indexOf("Ausschnitt");
        int n = 0;
        for (int r = 0; c != null && col >= 0 && r < c.getRowCount(); r++) {
            String s = cell(c, r, col);
            if (s != null && s.contains("«")) {
                n++;
            }
        }
        return n;
    }

    private static String rowid(TextBench b, int row) {
        return b.getHits() == null || b.getHits().getRowids().size() <= row ? null : b.getHits().getRowids().get(row);
    }

    private static String lit(String s) {
        return Sql.lit(s);
    }

    // ------------------------------------------------------------------ Index-Liste und Rahmen

    private static void catalog(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Index-Liste und Rahmen");
        Answer ixs = query(runner, "SELECT index_name FROM all_indexes WHERE owner = " + lit(OWNER)
                + " AND ityp_owner = 'CTXSYS' ORDER BY index_name", 100);
        final List<String> names = new ArrayList<String>();
        final Map<BenchIndex.Kind, Integer> kinds = new LinkedHashMap<BenchIndex.Kind, Integer>();
        ui(() -> {
            for (BenchIndex ix : b.getIndexes()) {
                names.add(ix.getName());
                kinds.merge(ix.getKind(), 1, Integer::sum);
            }
        });
        List<String> sorted = new ArrayList<String>(names);
        Collections.sort(sorted);
        check("Die Werkbank kennt alle Text-Indizes von " + OWNER + " (" + names.size() + "; ALL_INDEXES: " + ixs.column(0).size() + ")",
                ixs.error == null && sorted.equals(ixs.column(0)));
        note("Arten: " + kinds);
        // Phase 20 (40_indizes): 11 CONTAINS, je 1 CATSEARCH, MATCHES, JSON. Der Nachtrag aus Phase 27 bringt
        // MELDUNG_IX (CONTAINS) und KLASSE_REGEL_IX, KLASSE_SVM_IX (MATCHES): 12 CONTAINS, 3 MATCHES.
        boolean nachtrag = names.contains("MELDUNG_IX");
        int text = nachtrag ? 12 : 11;
        int rule = nachtrag ? 3 : 1;
        check("Arten wie in 40_indizes" + (nachtrag ? " und im Nachtrag (80, 81)" : "") + ": " + text
                + " CONTAINS (davon NOTIZ_IX als SEARCH), " + rule + " MATCHES, je 1 CATSEARCH, JSON",
                Integer.valueOf(text).equals(kinds.get(BenchIndex.Kind.TEXT)) && Integer.valueOf(1).equals(kinds.get(BenchIndex.Kind.CATALOG))
                && Integer.valueOf(rule).equals(kinds.get(BenchIndex.Kind.RULE)) && Integer.valueOf(1).equals(kinds.get(BenchIndex.Kind.JSON)));
        final String[] kindOf = new String[3];
        ui(() -> {
            for (BenchIndex ix : b.getIndexes()) {
                if (ix.getName().equals("NOTIZ_IX")) {
                    kindOf[0] = ix.typeLabel() + "/" + ix.getKind();
                } else if (ix.getName().equals("SCHIFF_JSON_IX")) {
                    kindOf[1] = ix.typeLabel() + "/" + ix.getKind();
                } else if (ix.getName().equals("FUNKSPRUCH_IX")) {
                    kindOf[2] = String.valueOf(ix.isPartitioned());
                }
            }
        });
        check("NOTIZ_IX ist SEARCH (CONTAINS), SCHIFF_JSON_IX SEARCH FOR JSON, FUNKSPRUCH_IX partitioniert ("
                + Arrays.toString(kindOf) + ")", "SEARCH/TEXT".equals(kindOf[0]) && "SEARCH FOR JSON/JSON".equals(kindOf[1])
                && "true".equals(kindOf[2]));

        Map<String, String> displays = new LinkedHashMap<String, String>();
        for (String[] e : new String[][] {{"ORT_TEXT_IX", "NAME"}, {"LEUCHTTURM_IX", "NAME"}, {"LOGBUCH_IX", "SCHIFF"},
            {"SAGE_IX", "TITEL"}, {"DOKUMENT_IX", "DATEINAME"}, {"SEEWETTER_CAT_IX", "GEBIET"}, {"WARNREGEL_IX", "NAME"},
            {"SCHIFF_JSON_IX", "NAME"}, {"FUNKSPRUCH_IX", "RUFZEICHEN"}}) {
            select(b, e[0]);
            final String[] d = new String[2];
            ui(() -> {
                d[0] = b.getMeta() == null ? null : b.getMeta().getDisplay();
                d[1] = b.getMeta() == null ? null : String.valueOf(b.getMeta().getKeys());
            });
            displays.put(e[0], d[1] + " + " + d[0]);
            if (!e[1].equals(d[0])) {
                check("Anzeigespalte von " + e[0] + ": erwartet " + e[1] + ", gewählt " + d[0], false);
            }
        }
        check("Schlüssel und Anzeigespalten sinnvoll gewählt: " + displays, displays.size() == 9);

        select(b, "LEUCHTTURM_IX");
        Answer cols = query(runner, "SELECT column_name FROM all_tab_columns WHERE owner = 'CTXSYS'"
                + " AND table_name = 'CTX_USER_INDEX_SECTIONS' ORDER BY column_id", 50);
        note("Spalten von CTX_USER_INDEX_SECTIONS: " + (cols.error != null ? cols.error : cols.column(0)));
        final List<String> within = new ArrayList<String>();
        final List<String> raw = new ArrayList<String>();
        ui(() -> {
            for (int i = 1; i < b.getWithinBox().getItemCount(); i++) {
                raw.add(String.valueOf(b.getWithinBox().getItemAt(i)));
                within.add(String.valueOf(b.getWithinBox().getItemAt(i)).toLowerCase(Locale.ROOT));
            }
        });
        check("WITHIN für LEUCHTTURM_IX: die Zonen name, kennung, text – ohne die SDATA-Abschnitte (" + raw + ")",
                within.containsAll(Arrays.asList("name", "kennung", "text")) && !within.contains("meer")
                && !within.contains("baujahr") && !within.contains("hoehe"));
        int thesauri = count(runner, "SELECT COUNT(*) FROM ctx_user_thesauri");
        int sqes = count(runner, "SELECT COUNT(*) FROM ctx_user_sqes");
        final int[] boxes = new int[2];
        final List<String> sqeNames = new ArrayList<String>();
        ui(() -> {
            boxes[0] = b.getThesaurusBox().getItemCount() - 1;
            boxes[1] = b.getSqeBox().getItemCount() - 1;
            for (int i = 1; i < b.getSqeBox().getItemCount(); i++) {
                sqeNames.add(String.valueOf(b.getSqeBox().getItemAt(i)));
            }
        });
        check("Thesaurus-Auswahl: SYN/BT/NT/RT je Thesaurus (" + thesauri + " Thesauri, " + boxes[0] + " Einträge)",
                thesauri > 0 && boxes[0] == 4 * thesauri);
        check("Gespeicherte Abfragen wie CTX_USER_SQES (" + sqes + "): " + sqeNames, boxes[1] == sqes && sqeNames.contains("SQE_STURM"));
        final String[] explain = new String[2];
        ui(() -> {
            explain[0] = b.getMeta().getExplainProblem();
            explain[1] = String.valueOf(b.getExplainCreateButton().isVisible());
        });
        check("Erklär-Tabelle CTX_ERKLAERUNG vorhanden und passend gebaut (" + explain[0] + ")", explain[0] == null && "false".equals(explain[1]));
    }

    // ------------------------------------------------------------------ Beispielkatalog

    private static void examples(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Beispiele aus CTX_BEISPIEL");
        int all = count(runner, "SELECT COUNT(*) FROM ctx_beispiel");
        final List<BenchExample> list = new ArrayList<BenchExample>();
        ui(() -> list.addAll(b.getExamples()));
        int pure = 0;
        Map<BenchIndex.Kind, Integer> kinds = new LinkedHashMap<BenchIndex.Kind, Integer>();
        for (BenchExample e : list) {
            // gezählt nur der Katalog aus Phase 20 (1–114); der Nachtrag aus Phase 27 beginnt bei 115
            if (e.getParsed() != null && e.getNr() <= 114) {
                pure++;
                kinds.merge(e.getParsed().getKind(), 1, Integer::sum);
            }
        }
        check("Alle Beispiele gelesen (" + list.size() + " von " + all + ")", list.size() == all && all > 0);
        check("Reine Textbedingung erkannt bei " + pure + " Beispielen " + kinds + " (Stand Phase 20: 69 – 61 CONTAINS, 4 CATSEARCH, 3 JSON, 1 MATCHES)",
                pure == 69);
        ui(() -> b.runAllExamples());
        boolean done = waitFor(() -> b.getSideInfo().matches("\\d+ wie erwartet, \\d+ anders, \\d+ mit Fehler"), 600000);
        check("Alle durchlaufen: " + b.getSideInfo(), done);
        if (!done) {
            return;
        }
        int same = 0;
        for (BenchExample e : list) {
            if (e.getParsed() == null) {
                continue;
            }
            String what = "Beispiel " + e.getNr() + " (" + e.getIndex() + ", " + e.getParsed().getKind() + "): "
                    + e.getParsed().getQuery().getText().replace('\n', ' ')
                    + (e.getParsed().getQuery().getCondition() == null ? "" : " | " + e.getParsed().getQuery().getCondition());
            String sql = e.getSql().trim();
            if (sql.endsWith(";")) {
                sql = sql.substring(0, sql.length() - 1);
            }
            Answer orig = query(runner, "SELECT COUNT(*) FROM (\n" + sql + "\n)", 1);
            String origText = orig.error != null ? "Original: " + orig.error : "Original-SQL " + orig.number();
            switch (e.getState()) {
                case OK:
                    boolean agree = orig.error == null && orig.number() == e.getFound();
                    if (agree) {
                        same++;
                    }
                    check(what + " → " + e.getFound() + ", erwartet " + e.expected() + ", " + origText, agree);
                    break;
                case WRONG:
                    check(what + " → " + e.getFound() + ", erwartet " + e.expected() + ", " + origText, false);
                    break;
                case SKIPPED:
                    note(what + " → übersprungen (pflicht N): " + e.getProblem() + "; " + origText);
                    break;
                default:
                    check(what + " → " + e.getState() + ": " + e.getProblem() + "; " + origText, false);
            }
        }
        note(same + " Beispiele: Zahl der Werkbank = Zahl des Original-SQL");
    }

    // ------------------------------------------------------------------ Suche, Treffer, Vorschau

    private static void search(TextBench b, SqlRunner runner, Host host) throws Exception {
        System.out.println("Suche in ORT_TEXT_IX");
        select(b, "ORT_TEXT_IX");
        search(b, "Sturmflut", null, null);
        final ResultCursor c = b.getGrid().getResult();
        check("„Sturmflut“: 8 Treffer wie Beispiel 54 (" + b.getStatusText() + ")", rows(b) == 8 && b.getHitCount() == 8
                && b.getStatusText().startsWith("8 Treffer"));
        check("Spalten Score, ID, NAME, Ausschnitt (" + columns(c) + ")", columns(c).equals(Arrays.asList("Score", "ID", "NAME", "Ausschnitt")));
        boolean sortedScores = c != null;
        int last = Integer.MAX_VALUE;
        for (int r = 0; c != null && r < c.getRowCount(); r++) {
            int s = Integer.parseInt(cell(c, r, 0).trim());
            sortedScores &= s >= 0 && s <= 100 && s <= last;
            last = s;
        }
        check("Score 0–100, absteigend sortiert", sortedScores);
        check("Ausschnitt mit markierter Fundstelle in jeder Zeile (" + marked(b) + " von " + rows(b) + ")", marked(b) == rows(b) && rows(b) > 0);
        String rid = rowid(b, 0);
        check("Vorschau des ersten Treffers mit Markierungen (" + b.getMarkCount() + ": " + b.getMarkedWords() + ")",
                waitFor(() -> b.getMarkCount() > 0, WAIT) && b.getPreviewText().length() > 20);
        boolean flut = false;
        for (String w : b.getMarkedWords()) {
            flut |= w.toLowerCase(Locale.ROOT).contains("sturmflut");
        }
        check("… markiert ist das gesuchte Wort", flut);
        int markup = count(runner, "SELECT REGEXP_COUNT(ctx_demo_dienste.markup('ORT_TEXT_IX', CHARTOROWID(" + lit(rid)
                + "), 'Sturmflut', CHR(1), CHR(2)), CHR(1)) FROM dual");
        check("Zahl der Markierungen wie CTX_DEMO_DIENSTE.MARKUP (" + b.getMarkCount() + " / " + markup + ")", markup == b.getMarkCount());
        if (b.getMarkCount() > 1) {
            ui(() -> b.nextMark());
            check("Sprung zur nächsten Fundstelle", b.getCurrentMark() == 1);
        }
        ui(() -> b.selectHit(rows(b) - 1));
        final String firstText = b.getPreviewText();
        check("Anderer Treffer: neue Vorschau", waitFor(() -> !b.isBusy() && !b.getPreviewText().equals(firstText), WAIT)
                && b.getMarkCount() > 0);
        ui(() -> b.selectHit(0));
        idle(b);
        waitFor(() -> b.getMarkCount() > 0, WAIT);
        picture(b, "werkbank_suche.png");

        ui(() -> b.toWorksheet());
        String[] script = host.scripts.isEmpty() ? null : host.scripts.get(host.scripts.size() - 1);
        check("Als SQL ins Worksheet: SELECT mit CONTAINS und SCORE (" + (script == null ? "-" : script[1]) + ")", script != null
                && script[2].contains("CONTAINS(t.beschreibung, 'Sturmflut', 1) > 0") && script[2].contains("FROM ort t"));
        if (script != null) {
            check("… und das SQL läuft: " + countScript(runner, script[2]) + " Zeilen", countScript(runner, script[2]) == 8);
        }
        String key = "werkbank.verlauf." + b.getProfileId() + "." + OWNER + ".ORT_TEXT_IX";
        check("Verlauf: „Sturmflut“ gemerkt", b.getHistory().size() > 0 && b.getHistory().get(0).startsWith("Sturmflut")
                && host.settings.containsKey(key));
    }

    /** Zählt die Zeilen eines Worksheet-Texts (Kommentarzeilen und Semikolon weg). */
    private static long countScript(SqlRunner runner, String script) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String line : script.split("\n")) {
            if (!line.trim().startsWith("--")) {
                sb.append(line).append('\n');
            }
        }
        String sql = sb.toString().trim();
        if (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1);
        }
        Answer a = query(runner, "SELECT COUNT(*) FROM (\n" + sql + "\n)", 1);
        if (a.error != null) {
            note(sql.replace('\n', ' ') + ": " + a.error);
            return -1;
        }
        return a.number();
    }

    // ------------------------------------------------------------------ Wörter, Erklären, Vorschläge

    private static void details(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Wörter, Erklären, Vorschläge");
        select(b, "ORT_TEXT_IX");
        search(b, "Sturmflut", null, null);
        String rid = rowid(b, 0);
        ui(() -> b.selectDetail(TextBench.P_TOKENS));
        boolean tokens = waitFor(() -> !b.isBusy() && b.getTokensGrid().getResult() != null, WAIT);
        int want = count(runner, "SELECT COUNT(*) FROM TABLE(ctx_demo_dienste.tokens('ORT_TEXT_IX', CHARTOROWID(" + lit(rid) + ")))");
        int got = tokens ? b.getTokensGrid().getResult().getRowCount() : -1;
        check("Wörter des Dokuments (CTX_DOC.TOKENS): " + got + ", CTX_DEMO_DIENSTE.TOKENS: " + want, tokens && got == want && got > 0);
        if (tokens && got > 0) {
            note("Spalten " + columns(b.getTokensGrid().getResult()) + ", erstes Wort " + cell(b.getTokensGrid().getResult(), 0, 1));
        }

        final String q = "Leuchtturm AND (Sturm OR Flut)";
        ui(() -> {
            b.getQueryField().setText(q);
            b.selectDetail(TextBench.P_EXPLAIN);
            b.explain();
        });
        boolean tree = waitFor(() -> !b.isBusy() && b.getExplainCanvas().getModel() != null, WAIT);
        Answer ref = query(runner, "SELECT operation FROM TABLE(ctx_demo_dienste.erklaere('ORT_TEXT_IX', " + lit(q) + ")) ORDER BY id", 200);
        int nodes = tree ? b.getExplainCanvas().getModel().getNodes().size() : -1;
        String root = tree ? b.getExplainCanvas().getModel().getRoot().getOperation() : null;
        check("Erklärbaum für „" + q + "“: " + nodes + " Knoten, Wurzel " + root + " (ERKLAERE: " + (ref.error != null ? ref.error
                : ref.column(0).size() + ", " + ref.first()) + "; " + b.getExplainInfo() + ")",
                tree && ref.error == null && nodes == ref.column(0).size() && root != null && root.equals(ref.first()));
        ui(() -> {
            b.getQueryField().setText("Seehund%");
            b.explain();
        });
        boolean wild = waitFor(() -> !b.isBusy() && b.getExplainCanvas().getModel() != null
                && b.getExplainCanvas().getModel().getNodes().size() > 1, WAIT);
        check("Erklären zeigt die Erweiterung von „Seehund%“ (" + (wild ? b.getExplainCanvas().getModel().getNodes().size() : 0)
                + " Knoten)", wild);

        ui(() -> {
            b.getQueryField().setText("Leuchtturm");
            b.getQueryField().setCaretPosition(b.getQueryField().getText().length());
            b.selectDetail(TextBench.P_SUGGEST);
        });
        boolean sugg = waitFor(() -> !b.isBusy() && b.getSuggestGrid().getResult() != null, WAIT);
        List<String> neighbours = new ArrayList<String>();
        List<String> starts = new ArrayList<String>();
        ResultCursor s = sugg ? b.getSuggestGrid().getResult() : null;
        for (int r = 0; s != null && r < s.getRowCount(); r++) {
            if ("Nachbar".equals(cell(s, r, 0))) {
                neighbours.add(cell(s, r, 1));
            } else if ("beginnt so".equals(cell(s, r, 0))) {
                starts.add(cell(s, r, 1));
            }
        }
        Answer words = query(runner, "SELECT wort FROM TABLE(ctx_demo_dienste.woerter('ORT_TEXT_IX', 'Leuchtturm', 10))", 50);
        check("Nachbarn aus BROWSE_WORDS wie CTX_DEMO_DIENSTE.WOERTER (" + neighbours.size() + ": " + neighbours + ")",
                sugg && words.error == null && neighbours.equals(words.column(0)) && !neighbours.isEmpty());
        check("Wortanfang aus der Wörtertabelle ($I): " + starts, !starts.isEmpty());

        search(b, "Leuchtturn", null, null);
        check("Tippfehler „Leuchtturn“: keine Treffer, „Meinten Sie …“ (" + b.getStatusText() + ")", rows(b) == 0
                && b.getStatusText().startsWith("Keine Treffer – Meinten Sie: ")
                && b.getStatusText().toUpperCase(Locale.ROOT).contains("LEUCHTTURM"));
        ui(() -> b.getQueryField().setText("Nord-Ostsee-Kanal"));
        check("Bindestrich-Hinweis beim Tippen (" + b.getHint() + ")", b.getHint().contains("{Nord-Ostsee-Kanal}"));
        search(b, "{Nord-Ostsee-Kanal}", null, null);
        check("Mit Klammern: 3 Treffer wie Beispiel 61, Hinweis weg", rows(b) == 3 && b.getHint().isEmpty());
    }

    // ------------------------------------------------------------------ Operator-Leiste

    private static void operators(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Operator-Leiste");
        select(b, "ORT_TEXT_IX");
        // nach „Meinten Sie …“ steht die Pille auf Vorschläge; die Vorschau lädt nur, wenn sie gewählt ist
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        ui(() -> {
            b.getQueryField().setText("Leucht");
            b.getQueryField().setCaretPosition(6);
            b.applyOperator("%");
        });
        check("% hängt an das Wort an: " + b.getQueryField().getText(), b.getQueryField().getText().equals("Leucht%"));
        search(b, b.getQueryField().getText(), null, null);
        check("… 20 Treffer wie Beispiel 65 (" + rows(b) + ")", rows(b) == 20);
        final int[] syn = {-1};
        ui(() -> {
            b.getQueryField().setText("Leuchtfeuer");
            b.getQueryField().setCaretPosition(b.getQueryField().getText().length());
            for (int i = 1; i < b.getThesaurusBox().getItemCount(); i++) {
                if (String.valueOf(b.getThesaurusBox().getItemAt(i)).equals("SYN · KUESTE")) {
                    syn[0] = i;
                }
            }
            if (syn[0] > 0) {
                b.getThesaurusBox().setSelectedIndex(syn[0]);
            }
        });
        check("Thesaurus-Auswahl schreibt SYN(Leuchtfeuer, KUESTE): " + b.getQueryField().getText(),
                b.getQueryField().getText().equals("SYN(Leuchtfeuer, KUESTE)"));
        search(b, b.getQueryField().getText(), null, null);
        check("… 19 Treffer wie Beispiel 87 (" + rows(b) + ")", rows(b) == 19);
        select(b, "LEUCHTTURM_IX");
        ui(() -> {
            b.getQueryField().setText("rot");
            b.getQueryField().setCaretPosition(3);
            for (int i = 1; i < b.getWithinBox().getItemCount(); i++) {
                if (String.valueOf(b.getWithinBox().getItemAt(i)).equalsIgnoreCase("kennung")) {
                    b.getWithinBox().setSelectedIndex(i);
                }
            }
        });
        check("WITHIN-Auswahl: " + b.getQueryField().getText(), b.getQueryField().getText().equalsIgnoreCase("rot WITHIN kennung"));
        search(b, b.getQueryField().getText(), null, null);
        boolean marks = waitFor(() -> b.getMarkCount() > 0, 5000);
        check("… 6 Treffer wie Beispiel 42 (" + rows(b) + "), Fundstelle markiert (" + b.getMarkCount() + ": " + b.getMarkInfo() + ")",
                rows(b) == 6 && marks && marked(b) == 6);
        int markup = count(runner, "SELECT REGEXP_COUNT(ctx_demo_dienste.markup('LEUCHTTURM_IX', CHARTOROWID("
                + lit(rowid(b, 0)) + "), 'rot WITHIN KENNUNG', CHR(1), CHR(2)), CHR(1)) FROM dual");
        check("… so viele Markierungen wie CTX_DEMO_DIENSTE.MARKUP (" + b.getMarkCount() + " / " + markup + ")",
                markup == b.getMarkCount());
    }

    // ------------------------------------------------------------------ Masken

    private static void masks(TextBench b, SqlRunner runner, Host host) throws Exception {
        System.out.println("Masken für CATSEARCH, MATCHES, JSON");
        select(b, "SEEWETTER_CAT_IX");
        final boolean[] mask = new boolean[1];
        ui(() -> mask[0] = b.getConditionField().getParent().isVisible() && !b.getOperatorBar().isVisible()
                && b.getDetailLabels().equals(Arrays.asList(TextBench.P_PREVIEW, TextBench.P_SUGGEST)));
        check("CTXCAT: Feld für die Bedingung, keine Operator-Leiste, Pillen Vorschau und Vorschläge", mask[0]);
        search(b, "Nebel", "gebiet = 'Elbe'", null);
        check("CATSEARCH, Bedingung als Literal: 4 Treffer wie Beispiel 19 (" + rows(b) + ", " + b.getStatusText() + ")",
                rows(b) == 4 && columns(b.getGrid().getResult()).equals(Arrays.asList("ID", "GEBIET")));
        check("Vorschau: Text der Spalte, „Nebel“ markiert (" + b.getMarkedWords() + ")", b.getMarkCount() > 0
                && b.getPreviewText().toLowerCase(Locale.ROOT).contains("nebel"));
        worksheet(b, runner, host, 4);
        search(b, "See", "windstaerke >= 7 order by ausgabe desc", null);
        check("CATSEARCH mit Sortierung in der Bedingung: 6 Treffer wie Beispiel 20 (" + rows(b) + ", " + b.getStatusText() + ")", rows(b) == 6);

        select(b, "WARNREGEL_IX");
        String text = "Nordwest 8 bis 9, Sturm, Böen 10. See 5 Meter.";
        search(b, text, null, null);
        check("MATCHES: 3 Regeln passen zur Meldung wie Beispiel 22 (" + rows(b) + ", " + columns(b.getGrid().getResult()) + ")",
                rows(b) == 3 && columns(b.getGrid().getResult()).equals(Arrays.asList("Score", "ID", "NAME")));
        String rule = rows(b) > 0 ? query(runner, "SELECT regel FROM warnregel WHERE ROWID = CHARTOROWID(" + lit(rowid(b, 0)) + ")", 1).first() : null;
        check("Pille Regel zeigt die gespeicherte Abfrage des Treffers (" + b.getPreviewText() + ")", rule != null
                && rule.equals(b.getPreviewText()) && b.getDetailLabels().equals(Arrays.asList(TextBench.P_RULE)));
        worksheet(b, runner, host, 3);

        select(b, "SCHIFF_JSON_IX");
        search(b, "Hansen", null, "$.besatzung.kapitaen");
        check("JSON_TEXTCONTAINS mit Pfad: 3 Schiffe wie Beispiel 25 (" + rows(b) + ", " + b.getStatusText() + ")", rows(b) == 3);
        check("Dokument eingerückt (JSON_SERIALIZE PRETTY), „Hansen“ markiert (" + b.getMarkCount() + ")",
                b.getPreviewText().contains("\n  ") && b.getMarkCount() > 0 && b.getDetailLabels().equals(Arrays.asList(TextBench.P_DOCUMENT)));
        worksheet(b, runner, host, 3);
        search(b, "Kutter", null, "$");
        check("JSON, ganzes Dokument: 4 Treffer wie Beispiel 26 (" + rows(b) + ")", rows(b) == 4);
    }

    private static void worksheet(TextBench b, SqlRunner runner, Host host, int want) throws Exception {
        int before = host.scripts.size();
        ui(() -> b.toWorksheet());
        String[] s = host.scripts.size() > before ? host.scripts.get(host.scripts.size() - 1) : null;
        long n = s == null ? -1 : countScript(runner, s[2]);
        check("… als SQL ins Worksheet, dort " + n + " Zeilen", n == want);
    }

    // ------------------------------------------------------------------ Datenquellen

    private static void sources(TextBench b, SqlRunner runner) throws Exception {
        System.out.println("Besondere Datenquellen in der vollen Werkbank");
        String[][] cases = {
            {"NOTIZ_IX", "Tonne", "3", "SEARCH INDEX"},
            {"LEUCHTTURM_IX", "Westerhever", "1", "MULTI_COLUMN_DATASTORE"},
            {"LOGBUCH_IX", "Nebel", "1", "DETAIL_DATASTORE"},
            {"ORT_DOSSIER_IX", "Klabautermann", "1", "USER_DATASTORE"},
            {"DOKUMENT_IX", "Rungholt", "1", "BLOB mit AUTO_FILTER (PDF)"},
            {"DOKUMENT_IX", "Hafenmeister", "1", "BLOB mit AUTO_FILTER (Word)"},
            {"DATEI_IX", "Gezeiten", "1", "DIRECTORY_DATASTORE"},
            {"HANDBUCH_HTML_IX", "Lotse WITHIN hinweis", "3", "HTML_SECTION_GROUP"},
            {"HANDBUCH_XML_IX", "Sturm INPATH(/hafen/gefahren)", "5", "PATH_SECTION_GROUP"},
            {"SAGE_IX", "Rungholt", "2", "MULTI_LEXER"},
        };
        for (String[] c : cases) {
            if (!select(b, c[0])) {
                check(c[0] + " (" + c[3] + "): Index nicht wählbar (" + b.getStatusText() + ")", false);
                continue;
            }
            search(b, c[1], null, null);
            int want = Integer.parseInt(c[2]);
            boolean preview = waitFor(() -> b.getMarkCount() > 0, 5000);
            String info = b.getMarkInfo().contains("markiert mit") ? " (" + b.getMarkInfo() + ")" : "";
            check(c[0] + " (" + c[3] + ") „" + c[1] + "“: " + rows(b) + " Treffer (erwartet " + want + "), Ausschnitte " + marked(b)
                    + ", Markierungen in der Vorschau " + b.getMarkCount() + info + (rows(b) < 0 ? " – " + b.getStatusText() : ""),
                    rows(b) == want && marked(b) == want && preview);
        }

        select(b, "FUNKSPRUCH_IX");
        search(b, "Lotse", null, null);
        int want = count(runner, "SELECT COUNT(*) FROM funkspruch WHERE CONTAINS(text, 'Lotse') > 0");
        check("FUNKSPRUCH_IX (lokal partitioniert) „Lotse“: " + rows(b) + " Treffer, COUNT(*) " + want + ", Ausschnitte " + marked(b)
                + ", Vorschau " + b.getMarkCount(), rows(b) == want && want > 0 && marked(b) == want
                && waitFor(() -> b.getMarkCount() > 0, 5000));
        Answer part = query(runner, "SELECT ip.partition_name FROM funkspruch f JOIN user_tab_partitions tp"
                + " ON tp.table_name = 'FUNKSPRUCH' JOIN user_objects o ON o.object_name = 'FUNKSPRUCH'"
                + " AND o.subobject_name = tp.partition_name AND o.data_object_id = DBMS_ROWID.ROWID_OBJECT(f.ROWID)"
                + " JOIN user_ind_partitions ip ON ip.index_name = 'FUNKSPRUCH_IX' AND ip.partition_position = tp.partition_position"
                + " WHERE f.ROWID = CHARTOROWID(" + lit(rowid(b, 0)) + ")", 1);
        ui(() -> {
            b.selectHit(0);
            b.selectDetail(TextBench.P_EXPLAIN);
            b.explain();
        });
        boolean tree = waitFor(() -> !b.isBusy() && b.getExplainCanvas().getModel() != null, WAIT);
        check("Erklären bei lokal partitioniertem Index mit der Partition des ersten Treffers (" + b.getExplainInfo()
                + "; Partition laut ROWID: " + (part.error != null ? part.error : part.first()) + ")",
                tree && part.error == null && b.getExplainInfo().endsWith("· Partition " + part.first()));
        ui(() -> b.selectDetail(TextBench.P_TOKENS));
        idle(b);
        note("Wörter bei lokal partitioniertem Index: " + (b.getTokensGrid().getResult() == null ? "-"
                : b.getTokensGrid().getResult().getRowCount() + " Zeilen"));
        ui(() -> {
            b.getQueryField().setText("Lotse");
            b.getQueryField().setCaretPosition(5);
            b.selectDetail(TextBench.P_SUGGEST);
        });
        boolean sugg = waitFor(() -> !b.isBusy() && b.getSuggestGrid().getResult() != null, WAIT);
        List<String> neighbours = new ArrayList<String>();
        ResultCursor s = sugg ? b.getSuggestGrid().getResult() : null;
        for (int r = 0; s != null && r < s.getRowCount(); r++) {
            if ("Nachbar".equals(cell(s, r, 0))) {
                neighbours.add(cell(s, r, 1) + " " + cell(s, r, 2));
            }
        }
        check("Nachbarn bei lokal partitioniertem Index: BROWSE_WORDS je Partition, zusammengeführt (" + neighbours + ")",
                neighbours.size() == 10);
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        idle(b);
    }

    // ------------------------------------------------------------------ COUNT_HITS

    private static void countHits(SqlRunner runner) throws Exception {
        System.out.println("COUNT_HITS (für Ergebnisse über 200 Zeilen)");
        for (String[] c : new String[][] {{"ORT_TEXT_IX", "Sturmflut"}, {"ORT_TEXT_IX", "Leucht%"}, {"FUNKSPRUCH_IX", "Lotse"}}) {
            boolean funk = c[0].startsWith("FUNK");
            Object[] r = work(runner, (con, w) -> {
                // ohne Partition, wie die Werkbank bei einem nicht partitionierten Index
                BenchIndex ix = BenchIndex.of(new String[] {OWNER, c[0], "CONTEXT", OWNER, funk ? "FUNKSPRUCH" : "ORT",
                    funk ? "TEXT" : "BESCHREIBUNG", "NO", "0"});
                return Long.valueOf(BenchData.countHits(con, w, ix, BenchQuery.of(c[1]), null));
            });
            String table = c[0].startsWith("ORT") ? "ort" : "funkspruch";
            String column = c[0].startsWith("ORT") ? "beschreibung" : "text";
            int rows = count(runner, "SELECT COUNT(*) FROM " + table + " WHERE CONTAINS(" + column + ", " + lit(c[1]) + ") > 0");
            if (c[0].startsWith("FUNK")) {
                note(c[0] + " „" + c[1] + "“ ohne Partition: COUNT_HITS " + (r[1] != null ? r[1] : r[0]));
                Object[] parts = work(runner, (con, w) -> {
                    BenchIndex ix = BenchIndex.of(new String[] {OWNER, c[0], "CONTEXT", OWNER, "FUNKSPRUCH", "TEXT", "YES", "0"});
                    StringBuilder sb = new StringBuilder();
                    long sum = 0;
                    for (String p : BenchData.partitions(con, w, ix)) {
                        long n = BenchData.countHits(con, w, ix, BenchQuery.of(c[1]), p);
                        sb.append(sb.length() == 0 ? "" : ", ").append(p).append(' ').append(n);
                        sum += n;
                    }
                    return new Object[] {Long.valueOf(sum), sb.toString()};
                });
                Object[] v = (Object[]) parts[0];
                check(c[0] + " „" + c[1] + "“: COUNT_HITS je Partition (" + (parts[1] != null ? parts[1] : v[1]) + ") = COUNT(*) " + rows,
                        parts[1] == null && ((Long) v[0]).longValue() == rows && rows > 0);
                continue;
            }
            int ref = count(runner, "SELECT ctx_demo_dienste.treffer(" + lit(c[0]) + ", " + lit(c[1]) + ") FROM dual");
            check(c[0] + " „" + c[1] + "“: COUNT_HITS der Werkbank " + (r[1] != null ? r[1] : r[0]) + ", TREFFER " + ref + ", COUNT(*) " + rows,
                    r[1] == null && ((Long) r[0]).longValue() == ref && ref == rows);
        }
    }

    // ------------------------------------------------------------------ fremdes Schema

    private static void foreign(OraSession other, SqlRunner runner) throws Exception {
        System.out.println(OWNER + ".ORT_TEXT_IX als fremder Index (" + other.getProfile().getName() + ", " + other.getCurrentSchema() + ")");
        int visible = count(runner, "SELECT COUNT(*) FROM all_indexes WHERE owner = " + lit(OWNER) + " AND index_name = 'ORT_TEXT_IX'");
        if (visible <= 0) {
            note("ORT_TEXT_IX aus Sicht von " + other.getCurrentSchema() + " nicht sichtbar (ALL_INDEXES zeigt nur Indizes auf lesbaren Tabellen)");
            return;
        }
        Host host = new Host();
        TextBench b = bench(other, runner, host, "fremd");
        ui(() -> b.open(OWNER, "ORT_TEXT_IX"));
        boolean opened = waitFor(() -> b.getIndex() != null && b.getIndex().qualified().equals(OWNER + ".ORT_TEXT_IX")
                && b.getMeta() != null && !b.isBusy(), WAIT);
        check("Fremder Index geöffnet und gewählt (" + b.getStatusText() + ")", opened);
        if (!opened) {
            return;
        }
        search(b, "Sturmflut", null, null);
        if (rows(b) < 0) {
            note("Suche im fremden Index: " + b.getStatusText() + " (Leserechte auf " + OWNER + ".ORT fehlen?)");
            return;
        }
        check("… durchsucht: " + rows(b) + " Treffer, Ausschnitte " + marked(b) + ", Vorschau " + b.getMarkCount(),
                rows(b) == 8 && waitFor(() -> b.getMarkCount() > 0, 5000));
        ui(() -> b.toWorksheet());
        String[] s = host.scripts.isEmpty() ? null : host.scripts.get(host.scripts.size() - 1);
        check("SQL fürs Worksheet nennt das Schema: FROM " + OWNER.toLowerCase(Locale.ROOT) + ".ort", s != null
                && s[2].contains("FROM " + OWNER.toLowerCase(Locale.ROOT) + ".ort t") && countScript(runner, s[2]) == 8);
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
