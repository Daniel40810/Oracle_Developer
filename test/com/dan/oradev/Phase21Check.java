package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextIndexInfo;
import com.dan.steuerhaus.thema.Thema;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 21 gegen die echte Datenbank dieses Rechners, mit dem Schema
 * CTX_DEMO aus Phase 20: Zeigt der Schemabaum den Knoten „Oracle Text“ mit
 * denselben Zahlen wie unabhängige Abfragen? Öffnet jeder Text-Index mit
 * Übersicht, Wörtern, Wartend/Fehler, Bericht und Skript ohne Fehler, und
 * stimmen Wörter, Partitionen und Warteliste mit dem Dictionary überein?
 * Zeigen Präferenz, Section Group, Stoppliste, Thesaurus und Index-Set ihren
 * Inhalt? Laufen die Abfrage-Schnipsel „Oracle Text“ (Platzhalter durch
 * CTX_DEMO ersetzt), und kommt der Hinweis zum Bindestrich? Mit einer
 * zweiten Verbindung (DB02) wird CTX_DEMO als fremdes Schema gelesen.
 *
 * <p>Der Lauf liest nur: SYNC und OPTIMIZE entstehen als Text, nichts wird
 * ausgeführt. Aufruf: {@code Phase21Check [Textprofil [Fremdprofil]]};
 * ohne Angabe CTX_DEMO und DB02, „-“ lässt das fremde Schema aus.</p>
 */
public final class Phase21Check {

    private static final String TEXT_PROFILE = "CTX_DEMO";
    private static final String OTHER_PROFILE = "DB02";
    private static final String OWNER = "CTX_DEMO";

    private static int passed;
    private static int failed;

    private static final ConnectionManager manager = new ConnectionManager();

    private Phase21Check() { }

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

    public static void main(String[] args) throws Exception {
        Thema.LABOR.anwenden();
        ProfileStore store = new ProfileStore();
        String textName = args.length > 0 ? args[0] : TEXT_PROFILE;
        String otherName = args.length > 1 ? args[1] : OTHER_PROFILE;
        ConnectionProfile textProfile = find(store.list(), textName);
        if (textProfile == null) {
            System.out.println("Kein Verbindungsprofil „" + textName + "“. Erst in Oracle_Developer eine Verbindung für CTX_DEMO anlegen.");
            System.exit(1);
        }
        // Der Baum muss vor dem Verbinden stehen: Er hängt sich beim Öffnen der Sitzung an.
        final ConnectionsView[] tree = new ConnectionsView[1];
        ui(() -> {
            tree[0] = new ConnectionsView(store, manager);
            tree[0].setCatalogLoader(loader());
            tree[0].setSize(380, 900);
        });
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
        SqlRunner runner = runnerFor(session);
        SqlRunner otherRunner = other == null ? null : runnerFor(other);
        try {
            tree(tree[0], session, runner);
            indexes(session, runner);
            others(session, runner);
            routing(session, runner);
            snippets(runner);
            hint(runner);
            if (otherRunner != null) {
                foreign(tree[0], other, otherRunner);
            } else {
                note("Fremdes Schema übersprungen" + ("-".equals(otherName) ? "" : ": kein Profil „" + otherName + "“"));
            }
            check("Der Lauf hat nur gelesen: Die Sitzung von " + OWNER + " hat keine offene Transaktion", !runner.hasOpenTransaction());
            if (otherRunner != null) {
                check("… und die zweite Sitzung auch nicht", !otherRunner.hasOpenTransaction());
            }
        } finally {
            for (SqlRunner r : RUNNERS.values()) {
                r.shutdown();
            }
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Abfragen

    /** Ergebnis einer Abfrage oder ihr Fehler. */
    private static final class Answer {
        List<String[]> rows;
        String error;

        String first() {
            return rows == null || rows.isEmpty() ? null : rows.get(0)[0];
        }

        int count() {
            String f = first();
            try {
                return f == null ? -1 : Integer.parseInt(f.trim());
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
                a.error = error.firstLine();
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
            note(sql + ": " + a.error);
            return -1;
        }
        return a.count();
    }

    // ------------------------------------------------------------------ Schemabaum

    /** Ein Runner je Verbindung, wie im Hauptfenster: Baum und Prüfung teilen ihn. */
    private static final Map<String, SqlRunner> RUNNERS = new java.util.concurrent.ConcurrentHashMap<String, SqlRunner>();

    private static SqlRunner runnerFor(OraSession session) {
        return RUNNERS.computeIfAbsent(session.getProfile().getId(), k -> new SqlRunner(session));
    }

    private static ConnectionsView.CatalogLoader loader() {
        return (profileId, sql, callback) -> {
            OraSession s = manager.getSession(profileId);
            if (s == null) {
                callback.failed("Nicht verbunden");
                return;
            }
            runnerFor(s).query(sql, 20000, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    callback.rows(rows);
                }

                @Override
                public void failed(OraError error) {
                    callback.failed(error.firstLine());
                }
            });
        };
    }

    /** Erwartete Zahlen je Art, unabhängig gezählt. */
    private static Map<String, Integer> expected(SqlRunner runner, String owner, boolean own) throws Exception {
        Map<String, Integer> m = new LinkedHashMap<String, Integer>();
        String o = Sql.lit(owner);
        m.put("Text-Indizes", count(runner, "SELECT COUNT(*) FROM all_indexes WHERE owner = " + o + " AND ityp_owner = 'CTXSYS'"));
        m.put("Präferenzen", count(runner, own ? "SELECT COUNT(*) FROM ctx_user_preferences"
                : "SELECT COUNT(*) FROM ctx_preferences WHERE pre_owner = " + o));
        m.put("Section Groups", count(runner, own ? "SELECT COUNT(*) FROM ctx_user_section_groups"
                : "SELECT COUNT(*) FROM ctx_section_groups WHERE sgp_owner = " + o));
        m.put("Stopplisten", count(runner, own ? "SELECT COUNT(*) FROM ctx_user_stoplists"
                : "SELECT COUNT(*) FROM ctx_stoplists WHERE spl_owner = " + o));
        m.put("Thesauri", count(runner, own ? "SELECT COUNT(*) FROM ctx_user_thesauri"
                : "SELECT COUNT(*) FROM ctx_thesauri WHERE ths_owner = " + o));
        m.put("Index-Sets", count(runner, own ? "SELECT COUNT(*) FROM ctx_user_index_sets"
                : "SELECT COUNT(*) FROM ctx_index_sets WHERE ixs_owner = " + o));
        // seit Phase 28 im Baum; Oracle zeigt Policies nur im eigenen Schema
        m.put("Extraktions-Policies", own ? count(runner, "SELECT COUNT(*) FROM ctx_user_extract_policies") : 0);
        return m;
    }

    private static List<String> labels(Map<String, Integer> m) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getValue() > 0) {
                out.add(e.getKey() + " (" + e.getValue() + ")");
            }
        }
        return out;
    }

    private static void tree(ConnectionsView tree, OraSession session, SqlRunner runner) throws Exception {
        System.out.println("Schemabaum von " + OWNER);
        final String id = session.getProfile().getId();
        final Map<String, Integer> exp = expected(runner, OWNER, true);
        note("Unabhängig gezählt: " + exp);
        // 14 aus Phase 20; mit dem Nachtrag aus Phase 27 (MELDUNG_IX, KLASSE_REGEL_IX, KLASSE_SVM_IX) 17
        check("Phase 20 hat 14 Text-Indizes angelegt (mit dem Nachtrag 17): " + exp.get("Text-Indizes"),
                exp.get("Text-Indizes") == 14 || exp.get("Text-Indizes") == 17);
        final ConnectionsView[] view = {tree};
        boolean shown = waitFor(() -> view[0].childLabels(id).contains("Oracle Text"), 8000);
        if (!shown) {
            ui(() -> view[0].expand(id, "Tabellen"));
            shown = waitFor(() -> view[0].childLabels(id).contains("Oracle Text"), 8000);
        }
        final List<String> want = labels(exp);
        check("Knoten „Oracle Text“ mit " + want, shown && waitFor(() -> view[0].childLabels(id, "Oracle Text").equals(want), 8000));
        if (!shown) {
            note("Kinder der Verbindung: " + view[0].childLabels(id));
            return;
        }
        ui(() -> view[0].expand(id, "Oracle Text", "Text-Indizes"));
        Answer names = query(runner, "SELECT index_name FROM user_indexes WHERE ityp_owner = 'CTXSYS' ORDER BY index_name", 100);
        final List<String> expNames = new ArrayList<String>();
        for (String[] r : names.rows) {
            expNames.add(r[0]);
        }
        check("Text-Indizes im Baum wie in USER_INDEXES: " + expNames, waitFor(
                () -> view[0].childLabels(id, "Oracle Text", "Text-Indizes").equals(expNames), 8000));
        CatalogNode funk = view[0].find(id, "Oracle Text", "Text-Indizes", "FUNKSPRUCH_IX");
        check("FUNKSPRUCH_IX ist als lokal gekennzeichnet: " + (funk == null ? null : funk.getNote()),
                funk != null && funk.getNote() != null && funk.getNote().endsWith("· lokal"));
        for (String[] c : TextCatalog.CATEGORIES) {
            if (c[0].equals(TextCatalog.INDEX) || exp.get(c[1]) <= 0) {
                continue;
            }
            ui(() -> view[0].expand(id, "Oracle Text", c[1]));
            final int n = exp.get(c[1]);
            check(c[1] + ": " + n + " Einträge im Baum", waitFor(() -> view[0].childLabels(id, "Oracle Text", c[1]).size() == n
                    && !view[0].childLabels(id, "Oracle Text", c[1]).contains("Lädt …"), 8000));
        }
    }

    // ------------------------------------------------------------------ Text-Indizes

    private static final class Host implements ObjectView.Host {
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        final List<CatalogNode> opened = Collections.synchronizedList(new ArrayList<CatalogNode>());
        String status = "";

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {title, sql});
        }

        @Override
        public void openObject(CatalogNode node) {
            opened.add(node);
        }
    }

    private static TextIndexInfo info(SqlRunner runner, String owner, String name, boolean own) throws Exception {
        Answer a = query(runner, TextCatalog.indexInfoSql(owner, name), 1);
        return a.error != null || a.rows.isEmpty() ? null : TextIndexInfo.of(owner, name, a.rows.get(0), own);
    }

    private static boolean loaded(ObjectView v) throws Exception {
        return waitFor(() -> !v.isCurrentLoading(), 120000);
    }

    private static String value(ResultCursor c, String area, String property) {
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            if (c.getRow(i)[0].getText().equals(area) && c.getRow(i)[1].getText().equals(property)) {
                return c.getRow(i)[2].getText();
            }
        }
        return null;
    }

    private static boolean contains(ResultCursor c, String text) {
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            for (com.dan.oradev.sql.Cell cell : c.getRow(i)) {
                if (cell.getText().contains(text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void indexes(OraSession session, SqlRunner runner) throws Exception {
        System.out.println("Text-Indizes");
        final String id = session.getProfile().getId();
        Answer names = query(runner, "SELECT index_name, ityp_name FROM user_indexes WHERE ityp_owner = 'CTXSYS' ORDER BY index_name", 100);
        if (names.error != null) {
            check("Text-Indizes lesbar: " + names.error, false);
            return;
        }
        for (String[] r : names.rows) {
            final String name = r[0];
            final TextIndexInfo info = info(runner, OWNER, name, true);
            if (info == null) {
                check(name + ": Angaben aus ALL_INDEXES lesbar", false);
                continue;
            }
            final Host host = new Host();
            final ObjectView[] v = new ObjectView[1];
            ui(() -> v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, OWNER, TextCatalog.INDEX, name),
                    session, runner, host, info));
            List<String> problems = new ArrayList<String>();
            loaded(v[0]);
            ResultCursor ov = v[0].getCurrentResult();
            if (v[0].isCurrentInfoError() || ov == null || contains(ov, "nicht lesbar")) {
                problems.add("Übersicht: " + v[0].getCurrentInfo() + (contains(ov, "nicht lesbar") ? " (Teile nicht lesbar)" : ""));
            }
            int aux = auxRows(ov);
            int auxExpected = auxTables(runner, name);
            if (aux != auxExpected || aux == 0) {
                problems.add("Hilfstabellen: " + aux + " in der Übersicht, " + auxExpected + " in USER_TABLES");
            }
            ui(() -> v[0].select("Wörter"));
            loaded(v[0]);
            ResultCursor words = v[0].getCurrentResult();
            String wordsInfo = v[0].getCurrentInfo();
            if (v[0].isCurrentInfoError() || words == null || words.getRowCount() == 0) {
                problems.add("Wörter: " + wordsInfo);
            }
            ui(() -> v[0].select("Wartend/Fehler"));
            loaded(v[0]);
            String pendingInfo = v[0].getCurrentInfo();
            if (pendingInfo.contains(" – ") || v[0].getCurrentResult() == null) {
                problems.add("Wartend/Fehler: " + pendingInfo);
            }
            ui(() -> v[0].select("Bericht"));
            loaded(v[0]);
            String report = v[0].getCurrentEditor() == null ? "" : v[0].getCurrentEditor().getText();
            if (v[0].isCurrentInfoError() || report.contains("-- nicht verfügbar")) {
                problems.add("Bericht: " + (report.contains("-- nicht verfügbar") ? firstLineWith(report, "nicht verfügbar")
                        : v[0].getCurrentInfo()));
            }
            ui(() -> v[0].select("Skript"));
            loaded(v[0]);
            String script = v[0].getCurrentEditor() == null ? "" : v[0].getCurrentEditor().getText();
            if (v[0].isCurrentInfoError() || !script.toLowerCase(Locale.ROOT).contains("create")) {
                problems.add("Skript: " + v[0].getCurrentInfo());
            }
            check(name + " (" + r[1] + (info.isPartitioned() ? ", lokal" : "") + "): Übersicht (" + aux + " Hilfstabellen), Wörter ("
                    + (words == null ? 0 : words.getRowCount()) + "), Wartend/Fehler, Bericht, Skript ohne Fehler"
                    + (problems.isEmpty() ? "" : " – " + problems), problems.isEmpty());
            if (name.equals("ORT_TEXT_IX")) {
                ortWords(runner, v[0], words);
            }
            if (name.equals("FUNKSPRUCH_IX")) {
                funk(runner, v[0], host, pendingInfo);
            }
            ui(() -> v[0].dispose());
        }
    }

    /** Zeilen „Hilfstabelle“ der Übersicht. */
    private static int auxRows(ResultCursor c) {
        int n = 0;
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            if (c.getRow(i)[0].getText().equals("Hilfstabelle") && !c.getRow(i)[1].getText().equals("nicht lesbar")) {
                n++;
            }
        }
        return n;
    }

    /**
     * Hilfstabellen unabhängig gezählt, ohne reguläre Ausdrücke: {@code DR$NAME$…},
     * {@code DR$NAME#…} und {@code DR#NAME} mit vier Zeichen Partitionsnummer.
     */
    private static int auxTables(SqlRunner runner, String name) throws Exception {
        String a = "DR$" + name + "$";
        String b = "DR$" + name + "#";
        String c = "DR#" + name;
        return count(runner, "SELECT COUNT(*) FROM user_tables WHERE SUBSTR(table_name, 1, " + a.length() + ") = " + Sql.lit(a)
                + " OR SUBSTR(table_name, 1, " + b.length() + ") = " + Sql.lit(b)
                + " OR (SUBSTR(table_name, 1, " + c.length() + ") = " + Sql.lit(c) + " AND SUBSTR(table_name, " + (c.length() + 5)
                + ", 1) = '$')");
    }

    private static String firstLineWith(String text, String part) {
        for (String l : text.split("\n")) {
            if (l.contains(part)) {
                return l.trim();
            }
        }
        return "";
    }

    /** Wörter von ORT_TEXT_IX gegen die $I-Tabelle; das Suchfeld. */
    private static void ortWords(SqlRunner runner, final ObjectView v, ResultCursor words) throws Exception {
        Answer top = query(runner, "SELECT token_text, SUM(token_count) FROM dr$ort_text_ix$i WHERE token_type = 0"
                + " GROUP BY token_text ORDER BY 2 DESC, 1 FETCH FIRST 1 ROWS ONLY", 1);
        boolean same = top.error == null && !top.rows.isEmpty() && words != null && words.getRowCount() > 0
                && words.getRow(0)[0].getText().equals(top.rows.get(0)[0]) && words.getRow(0)[1].getText().equals(top.rows.get(0)[1]);
        check("ORT_TEXT_IX: häufigstes Wort wie in DR$ORT_TEXT_IX$I (" + (top.rows == null || top.rows.isEmpty() ? top.error
                : top.rows.get(0)[0] + ", " + top.rows.get(0)[1]) + ")", same);
        // Bild für die README (Phase 29): die Wörter mit Datenbalken in einem eigenen Fenster
        final javax.swing.JFrame[] frame = new javax.swing.JFrame[1];
        ui(() -> {
            v.select("Wörter");
            frame[0] = new javax.swing.JFrame("Phase21Check · ORT_TEXT_IX");
            frame[0].setContentPane(v.getComponent());
            frame[0].setSize(1380, 880);
            frame[0].setVisible(true);
        });
        waitFor(() -> !v.isCurrentLoading() && v.getCurrentResult() != null, 20000);
        picture(v.getComponent(), "text_index_woerter.png");
        ui(() -> {
            v.select("Wörter");
            v.getWordFilter().setText("leucht");
        });
        Thread.sleep(500);
        boolean found = waitFor(() -> !v.isCurrentLoading() && v.getCurrentResult() != null && v.getCurrentResult().getRowCount() > 0
                && v.getCurrentResult().getRow(0)[0].getText().startsWith("LEUCHT"), 20000);
        int n = count(runner, "SELECT COUNT(DISTINCT token_text) FROM dr$ort_text_ix$i WHERE token_type = 0 AND token_text LIKE 'LEUCHT%'");
        check("Suchfeld „leucht“: " + (v.getCurrentResult() == null ? 0 : v.getCurrentResult().getRowCount())
                + " Wörter, die mit LEUCHT anfangen, wie in der $I-Tabelle (" + n + ")", found
                && v.getCurrentResult().getRowCount() == Math.min(n, 500));
        ui(() -> {
            frame[0].setContentPane(new javax.swing.JPanel());
            frame[0].dispose();
        });
    }

    /** FUNKSPRUCH_IX: Partitionen, Warteliste, SYNC-Skript je Partition (nicht ausgeführt). */
    private static void funk(SqlRunner runner, final ObjectView v, final Host host, String pendingInfo) throws Exception {
        Answer names = query(runner, "SELECT table_name FROM user_tables WHERE table_name LIKE 'DR%FUNKSPRUCH%$I'"
                + " ORDER BY table_name", 20);
        if (names.error == null) {
            List<String> t = new ArrayList<String>();
            for (String[] r : names.rows) {
                t.add(r[0]);
            }
            note("Wörtertabellen von FUNKSPRUCH_IX: " + t);
        }
        int parts = count(runner, "SELECT COUNT(*) FROM user_ind_partitions WHERE index_name = 'FUNKSPRUCH_IX'");
        ui(() -> v.select("Partitionen"));
        check("FUNKSPRUCH_IX: Pille „Partitionen“ mit " + parts + " Partitionen (Phase 20: 4)", waitFor(
                () -> v.getCurrentResult() != null && v.getCurrentResult().getRowCount() == parts, 20000) && parts == 4);
        int pending = count(runner, "SELECT COUNT(*) FROM ctx_user_pending WHERE pnd_index_name = 'FUNKSPRUCH_IX'");
        check("Warteliste wie CTX_USER_PENDING (" + pending + "): " + pendingInfo, pendingInfo.startsWith(pending + " wartend"));
        ui(() -> v.syncScript());
        check("SYNC-Skript mit einem Aufruf je Partition, nur als Text", waitFor(() -> host.scripts.size() == 1, 20000)
                && host.scripts.get(0)[1].split("part_name =>", -1).length == parts + 1);
        int after = count(runner, "SELECT COUNT(*) FROM ctx_user_pending WHERE pnd_index_name = 'FUNKSPRUCH_IX'");
        check("Danach wartet noch genauso viel (" + after + "): nichts ausgeführt", after == pending);
    }

    // ------------------------------------------------------------------ Andere Objekte

    private static ObjectView open(OraSession session, SqlRunner runner, String type, String name) throws Exception {
        final ObjectView[] v = new ObjectView[1];
        final String id = session.getProfile().getId();
        ui(() -> v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, OWNER, type, name), session, runner, new Host()));
        loaded(v[0]);
        waitFor(() -> v[0].getCurrentResult() != null || v[0].getCurrentEditor() != null && !v[0].isCurrentLoading(), 20000);
        return v[0];
    }

    private static int rows(ObjectView v) throws Exception {
        waitFor(() -> v.getCurrentResult() != null && !v.isCurrentLoading(), 20000);
        return v.getCurrentResult() == null ? -1 : v.getCurrentResult().getRowCount();
    }

    private static void others(OraSession session, SqlRunner runner) throws Exception {
        System.out.println("Präferenz, Section Group, Stoppliste, Thesaurus, Index-Set");
        int attrs = count(runner, "SELECT COUNT(*) FROM ctx_user_preference_values WHERE prv_preference = 'CD_LEXER_DE'");
        ObjectView p = open(session, runner, TextCatalog.PREFERENCE, "CD_LEXER_DE");
        check("CD_LEXER_DE: " + attrs + " Attribute wie CTX_USER_PREFERENCE_VALUES (Phase 20: 5)", rows(p) == attrs && attrs == 5);
        ui(() -> p.select("Skript"));
        loaded(p);
        String script = p.getCurrentEditor().getText();
        check("CD_LEXER_DE: Skript zum Neuanlegen", script.contains("ctx_ddl.create_preference('CD_LEXER_DE', 'BASIC_LEXER');")
                && script.contains("'COMPOSITE', 'GERMAN'"));
        int sections = count(runner, "SELECT COUNT(*) FROM ctx_user_sections WHERE sec_section_group = 'CD_SG_LEUCHTTURM'");
        ObjectView sg = open(session, runner, TextCatalog.SECTION_GROUP, "CD_SG_LEUCHTTURM");
        check("CD_SG_LEUCHTTURM: " + sections + " Abschnitte (Phase 20: 6)", rows(sg) == sections && sections == 6);
        int stop = count(runner, "SELECT COUNT(*) FROM ctx_user_stopwords WHERE spw_stoplist = 'CD_STOPP_DE'");
        ObjectView st = open(session, runner, TextCatalog.STOPLIST, "CD_STOPP_DE");
        check("CD_STOPP_DE: " + stop + " Stoppwörter (Phase 20: 68)", rows(st) == stop && stop == 68);
        Answer thes = query(runner, "SELECT ths_name FROM ctx_user_thesauri", 10);
        if (thes.error == null && !thes.rows.isEmpty()) {
            String t = thes.rows.get(0)[0];
            ObjectView th = open(session, runner, TextCatalog.THESAURUS, t);
            String content = th.getCurrentEditor() == null ? "" : th.getCurrentEditor().getText();
            check(t + ": Inhalt über CTX_THES.EXPORT_THESAURUS (" + content.split("\n").length + " Zeilen)",
                    !th.isCurrentInfoError() && content.toUpperCase(Locale.ROOT).contains("LEUCHTTURM"));
            if (th.isCurrentInfoError()) {
                note(th.getCurrentInfo());
            }
            int phrases = count(runner, "SELECT COUNT(*) FROM ctx_user_thes_phrases WHERE thp_thesaurus = " + Sql.lit(t));
            ui(() -> th.select("Phrasen"));
            check(t + ": " + phrases + " Phrasen", rows(th) == phrases);
        }
        Answer sets = query(runner, "SELECT ixs_name FROM ctx_user_index_sets", 10);
        if (sets.error == null && !sets.rows.isEmpty()) {
            String s = sets.rows.get(0)[0];
            int n = count(runner, "SELECT COUNT(*) FROM ctx_user_index_set_indexes WHERE ixx_index_set_name = " + Sql.lit(s));
            ObjectView is = open(session, runner, TextCatalog.INDEX_SET, s);
            check(s + ": " + n + " Teilindizes (Phase 20: 5)", rows(is) == n && n == 5);
        }
    }

    // ------------------------------------------------------------------ Öffnen über „Indizes“

    private static void routing(OraSession session, SqlRunner runner) throws Exception {
        System.out.println("Öffnen über die Pille „Indizes“");
        final String id = session.getProfile().getId();
        final Host host = new Host();
        final ObjectView[] table = new ObjectView[1];
        ui(() -> {
            table[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, OWNER, "TABLE", "FUNKSPRUCH"), session, runner, host);
            table[0].select("Indizes");
        });
        waitFor(() -> table[0].getCurrentResult() != null && !table[0].isCurrentLoading(), 20000);
        ResultCursor c = table[0].getCurrentResult();
        int row = -1;
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            if (c.getRow(i)[0].getText().equals("FUNKSPRUCH_IX")) {
                row = i;
            }
        }
        final int r = row;
        check("Pille „Indizes“ von FUNKSPRUCH zeigt FUNKSPRUCH_IX mit CTXSYS.CONTEXT", r >= 0
                && c.getRow(r)[c.columnNamed("Indextyp")].getText().equals("CTXSYS.CONTEXT"));
        if (r < 0) {
            return;
        }
        final DockPane[] dock = new DockPane[1];
        final ObjectViews[] views = new ObjectViews[1];
        final Host viewsHost = new Host();
        ui(() -> {
            table[0].openIndexRow(table[0].getCurrentGrid(), r);
            dock[0] = new DockPane();
            dock[0].setSize(1200, 700);
            views[0] = new ObjectViews(dock[0], manager, pid -> pid.equals(id) ? runner : null, viewsHost);
            views[0].open(host.opened.get(0));
        });
        check("Doppelklick-Weg: als Text-Index geöffnet, lokal partitioniert", waitFor(() -> views[0].getActive() != null, 20000)
                && views[0].getActive().getTextInfo() != null && views[0].getActive().getTextInfo().isPartitioned()
                && views[0].getActive().getNode().getType().equals(TextCatalog.INDEX));
        ui(() -> table[0].dispose());
    }

    // ------------------------------------------------------------------ Schnipsel

    /** Platzhalter der Schnipsel → CTX_DEMO; je Schnipsel abweichende Tabellen. */
    private static Map<String, String> substitutions(String name) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("tabelle", "ort");
        m.put("textspalte", "beschreibung");
        m.put("text_index", "ORT_TEXT_IX");
        m.put("thesaurus", "KUESTE");
        m.put("abfrage_name", "SQE_STURM");
        if (name.contains("WITHIN")) {
            m.put("tabelle", "leuchtturm");
            m.put("textspalte", "text");
            m.put("abschnitt", "text");
        } else if (name.contains("CATSEARCH")) {
            m.put("tabelle", "seewetter");
            m.put("textspalte", "text");
            m.put("kategorie", "gebiet");
        } else if (name.contains("MATCHES")) {
            m.put("regeltabelle", "warnregel");
            m.put("regelspalte", "regel");
        } else if (name.contains("JSON_TEXTCONTAINS")) {
            m.put("tabelle", "schiff");
            m.put("jsonspalte", "daten");
            m.put("feld", "heimathafen");
        }
        // Phase 28: Klassifikation und Clustering aus dem Nachtrag (Phase 27)
        if (name.contains("Modell")) {
            m.put("modell_tabelle", "klasse_svm");
            m.put("kategorie_tabelle", "kategorie");
        }
        if (name.contains("Clustering")) {
            m.put("tabelle", "meldung");
            m.put("textspalte", "text");
            m.put("dokument_gruppen", "cluster_dok");
            m.put("gruppen_tabelle", "cluster_gruppe");
        }
        return m;
    }

    static String substitute(String text, Map<String, String> m) {
        String out = text;
        for (Map.Entry<String, String> e : m.entrySet()) {
            out = out.replaceAll("(?<![A-Za-z0-9_])" + Pattern.quote(e.getKey()) + "(?![A-Za-z0-9_])", Matcher.quoteReplacement(e.getValue()));
        }
        return out;
    }

    private static void snippets(SqlRunner runner) throws Exception {
        System.out.println("Schnipsel „Oracle Text“ gegen CTX_DEMO");
        List<Snippet> all = new SnippetStore(new File(System.getProperty("java.io.tmpdir"), "oradev-phase21-leer")).list();
        int ran = 0;
        int plsql = 0;
        for (Snippet s : all) {
            if (s.getLanguage() != Snippet.Language.SQL || !"Oracle Text".equals(s.getCategory())) {
                continue;
            }
            String sql;
            if (s.isInline()) {
                if (!s.getText().startsWith("CONTAINS(")) {
                    continue;
                }
                sql = "SELECT COUNT(*) FROM tabelle t WHERE " + s.getText();
            } else {
                List<SqlStatement> st = SqlScriptSplitter.split(s.getText());
                if (st.size() != 1 || st.get(0).getKind() != SqlStatement.Kind.QUERY) {
                    plsql++;
                    continue;   // DDL und PL/SQL legen an oder ändern: nicht in diesem Lauf
                }
                sql = st.get(0).getText();
            }
            String run = substitute(sql, substitutions(s.getName()));
            Answer a = query(runner, run, 1000);
            ran++;
            String result = a.error != null ? a.error : s.isInline() ? a.first() + " Treffer" : a.rows.size() + " Zeilen";
            check(s.getName() + ": " + result, a.error == null);
            if (a.error != null) {
                note("  " + run.replace("\n", " "));
            }
        }
        note(ran + " Abfragen ausgeführt; " + plsql + " Schnipsel mit DDL oder PL/SQL nicht ausgeführt (der Lauf liest nur)");
        Answer braces = query(runner, "SELECT COUNT(*) FROM ort WHERE CONTAINS(beschreibung, '{Nord-Ostsee-Kanal}') > 0", 1);
        check("„Wort mit Bindestrich“ findet in ORT etwas (" + braces.first() + ")", braces.error == null && braces.count() > 0);
    }

    // ------------------------------------------------------------------ Hinweis

    private static void hint(SqlRunner runner) throws Exception {
        System.out.println("Hinweis zum Bindestrich");
        final List<String> hints = Collections.synchronizedList(new ArrayList<String>());
        final int[] rows = {-1, -1};
        final boolean[] done = new boolean[1];
        final String sql = "SELECT id, name FROM ort WHERE CONTAINS(beschreibung, 'Nord-Ostsee-Kanal') > 0;\n"
                + "SELECT id, name FROM ort WHERE CONTAINS(beschreibung, '{Nord-Ostsee-Kanal}') > 0;";
        SwingUtilities.invokeAndWait(() -> runner.run(new Object(), SqlScriptSplitter.split(sql), true, new RunListener() {
            int index;

            @Override
            public void statementStarted(SqlStatement statement, int i, int total) {
                index = i;
            }

            @Override
            public void message(Tone tone, String text) {
                if (tone == Tone.INFO && text.startsWith("Hinweis Oracle Text")) {
                    hints.add(index + ":" + text);
                }
            }

            @Override
            public void resultSet(ResultCursor cursor) { }

            @Override
            public void statementFailed(SqlStatement statement, OraError error) { }

            @Override
            public void statementDone(SqlStatement statement, boolean ok, long millis, int n) {
                if (index < 2) {
                    rows[index] = n;
                }
            }

            @Override
            public void finished(int statements, int errors, long millis, boolean cancelled) {
                done[0] = true;
            }
        }));
        waitFor(() -> done[0], 60000);
        note("Ohne Klammern " + rows[0] + " Zeilen, mit Klammern " + rows[1] + " Zeilen");
        check("Der Hinweis kommt nur für die Abfrage ohne {…}: " + hints, hints.size() == 1 && hints.get(0).startsWith("0:")
                && hints.get(0).contains("{Nord-Ostsee-Kanal}"));
    }

    // ------------------------------------------------------------------ Fremdes Schema

    private static void foreign(ConnectionsView tree, OraSession other, SqlRunner runner) throws Exception {
        System.out.println(OWNER + " als fremdes Schema (" + other.getProfile().getName() + ", " + other.getCurrentSchema() + ")");
        final String id = other.getProfile().getId();
        final Map<String, Integer> exp = expected(runner, OWNER, false);
        note("Aus Sicht von " + other.getCurrentSchema() + " unabhängig gezählt: " + exp);
        final ConnectionsView[] view = {tree};
        boolean users = waitFor(() -> !view[0].childLabels(id).isEmpty(), 8000);
        ui(() -> view[0].expand(id, "Andere Benutzer"));
        boolean listed = users && waitFor(() -> view[0].childLabels(id, "Andere Benutzer").contains(OWNER), 20000);
        check("„Andere Benutzer“ nennt " + OWNER, listed);
        if (!listed) {
            return;
        }
        ui(() -> view[0].expand(id, "Andere Benutzer", OWNER));
        final List<String> want = labels(exp);
        if (want.isEmpty()) {
            check("Keine sichtbaren Text-Objekte: kein Knoten „Oracle Text“", waitFor(
                    () -> view[0].childLabels(id, "Andere Benutzer", OWNER).size() == 11, 8000));
            return;
        }
        check("Knoten „Oracle Text“ unter " + OWNER + " mit " + want, waitFor(
                () -> view[0].childLabels(id, "Andere Benutzer", OWNER, "Oracle Text").equals(want), 20000));
        if (exp.get("Text-Indizes") <= 0) {
            note("Keine Text-Indizes sichtbar (ALL_INDEXES zeigt nur Indizes auf lesbaren Tabellen)");
            return;
        }
        TextIndexInfo info = info(runner, OWNER, "ORT_TEXT_IX", false);
        if (info == null) {
            note("ORT_TEXT_IX aus Sicht von " + other.getCurrentSchema() + " nicht sichtbar");
            return;
        }
        final ObjectView[] v = new ObjectView[1];
        ui(() -> v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, OWNER, TextCatalog.INDEX, "ORT_TEXT_IX"),
                other, runner, new Host(), info));
        loaded(v[0]);
        check("Fremder Text-Index: Übersicht aus ALL_INDEXES, ohne Fehler (" + v[0].getCurrentInfo() + ")",
                !v[0].isCurrentInfoError() && value(v[0].getCurrentResult(), "ALL_INDEXES", "Indextyp-Name") != null
                || !v[0].isCurrentInfoError() && v[0].getCurrentResult() != null && v[0].getCurrentResult().getRowCount() > 3);
        ui(() -> v[0].select("Wörter"));
        loaded(v[0]);
        note("Wörter aus Sicht von " + other.getCurrentSchema() + ": " + v[0].getCurrentInfo());
        ui(() -> v[0].select("Wartend/Fehler"));
        loaded(v[0]);
        check("Wartend/Fehler im fremden Schema: Hinweis statt Fehler (" + v[0].getCurrentInfo() + ")",
                v[0].getCurrentInfo().contains("sieht nur der Besitzer"));
        ui(() -> v[0].dispose());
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
        File dir = new File("docs/bilder");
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
            File f = new File(dir, file);
            javax.imageio.ImageIO.write(img, "png", f);
            note("Bild für die README: " + f.getPath());
        } catch (Exception ex) {
            note("Bild " + file + " nicht geschrieben: " + ex.getMessage());
        }
    }
}
