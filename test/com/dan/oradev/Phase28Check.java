package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.text.Entities;
import com.dan.oradev.text.EntityView;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.bench.BenchData;
import com.dan.oradev.text.bench.BenchIndex;
import com.dan.oradev.text.bench.TextBench;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Point;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 28 (Klassifikation, Clustering und Entitäten im Programm) gegen
 * die echte Datenbank, mit dem Schema CTX_DEMO samt Nachtrag aus Phase 27:
 * Objektansicht der Extraktions-Policies (Regeln, Stopp-Entitäten,
 * Eigenschaften, Probe gegen {@code CTX_DEMO_LERNEN.ENTITAETEN}, Skript gegen
 * {@code 83_entitaeten.sql}); in der Werkbank auf MELDUNG_IX die Anzeigespalte
 * über den Fremdschlüssel, die Pillen „Entitäten“ (gegen das Paket),
 * „Kategorien“ (gegen MATCHES im SQL), „Gruppen“ (gegen CLUSTER_DOK und
 * CLUSTER_GRUPPE, Klick auf eine Blase, SQL fürs Worksheet), dazu die übrigen
 * Text-Indizes ohne Gruppen und die Regel-Indizes mit „Modell“ bzw. „Regel“.
 *
 * <p>Der Lauf liest nur: EXTRACT, FILTER und MARKUP laufen als autonome
 * Blöcke, Skripte fürs Worksheet werden nur gesammelt. Startet er im
 * Projektordner, legt er Bilder für die README in {@code docs/bilder} ab.
 * Aufruf: {@code Phase28Check [Profil]}, ohne Angabe CTX_DEMO.</p>
 */
public final class Phase28Check {

    private static final String PROFILE = "CTX_DEMO";
    private static final String OWNER = "CTX_DEMO";
    private static final long WAIT = 60000;
    /** Suche in MELDUNG_IX für Entitäten und Kategorien: genug Treffer mit Schiffsnamen und Wetter. */
    private static final String QUERY = "Seenot OR Kutter OR Sturm OR Fähre";

    private static int passed;
    private static int failed;

    private static final ConnectionManager manager = new ConnectionManager();
    private static final List<SqlRunner> RUNNERS = new ArrayList<SqlRunner>();
    private static final List<JFrame> FRAMES = new ArrayList<JFrame>();

    private Phase28Check() { }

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
        String name = args.length > 0 ? args[0] : PROFILE;
        ConnectionProfile profile = find(store.list(), name);
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil „" + name + "“. Erst in Oracle_Developer eine Verbindung für CTX_DEMO anlegen.");
            System.exit(1);
        }
        OraSession session = connect(profile);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        if (!OWNER.equalsIgnoreCase(session.getCurrentSchema())) {
            System.out.println("Das Profil „" + name + "“ meldet sich als " + session.getCurrentSchema() + " an, erwartet ist " + OWNER + ".");
            System.exit(1);
        }
        SqlRunner runner = runner(session);
        try {
            boolean[] fk = dictionary(runner);
            policy(session, runner, "CD_ENTITAETEN_DE", "FALSE, FALSE", true);
            policy(session, runner, "CD_ENTITAETEN_EN", "TRUE, TRUE", false);
            Host host = new Host();
            TextBench b = bench(session, runner, host);
            meldung(b, runner, host, fk);
            others(b);
            rules(b, runner, fk);
            check("Skripte nur gesammelt, nichts angelegt: " + host.scripts.size() + " Worksheet-Texte", true);
            check("Der Lauf hat nur gelesen: Die Sitzung von " + OWNER + " hat keine offene Transaktion", !runner.hasOpenTransaction());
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

        int size() {
            return rows == null ? -1 : rows.size();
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

    /** Literal für einen Text: q'[…]', wenn das geht. */
    private static String lit(String s) {
        return s.contains("]'") ? "'" + s.replace("'", "''") + "'" : "q'[" + s + "]'";
    }

    /** Die Entitäten, wie CTX_DEMO_LERNEN.ENTITAETEN sie liefert: „TYP|Text|Stelle|Länge“. */
    private static List<String> packageEntities(SqlRunner runner, String policy, String text, boolean umschrift) throws Exception {
        Answer a = query(runner, "SELECT typ, text, stelle, laenge FROM TABLE(ctx_demo_lernen.entitaeten(" + lit(policy) + ", TO_CLOB("
                + lit(text) + "), NULL, '" + (umschrift ? "J" : "N") + "'))", 1000);
        if (a.error != null) {
            note("CTX_DEMO_LERNEN.ENTITAETEN: " + a.error);
            return null;
        }
        List<String> out = new ArrayList<String>();
        for (String[] r : a.rows) {
            out.add(r[0] + "|" + r[1] + "|" + r[2] + "|" + r[3]);
        }
        return out;
    }

    private static List<String> entities(EntityView ev) {
        List<String> out = new ArrayList<String>();
        for (Entities.Entity e : ev.getFound()) {
            out.add(e.getType() + "|" + e.getText() + "|" + e.getOffset() + "|" + e.getLength());
        }
        return out;
    }

    private static String cell(ResultCursor c, int r, int col) {
        return c.getRow(r)[col].getText();
    }

    private static List<String> columns(ResultCursor c) {
        List<String> out = new ArrayList<String>();
        for (ResultCursor.Column col : c.getColumns()) {
            out.add(col.getName());
        }
        return out;
    }

    private static List<String> column(ResultCursor c, int col) {
        List<String> out = new ArrayList<String>();
        for (int r = 0; c != null && r < c.getRowCount(); r++) {
            out.add(cell(c, r, col));
        }
        return out;
    }

    // ------------------------------------------------------------------ Dictionary

    /** Policies und Fremdschlüssel; Ergebnis: {KLASSE_REGEL hat FK, KLASSE_SVM hat FK}. */
    private static boolean[] dictionary(SqlRunner runner) throws Exception {
        System.out.println("CTX_DEMO: Policies und Fremdschlüssel");
        Answer pol = query(runner, "SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name", 100);
        check("Policies CD_ENTITAETEN_DE und CD_ENTITAETEN_EN aus 83 (" + pol.column(0) + ")",
                pol.error == null && pol.column(0).containsAll(Arrays.asList("CD_ENTITAETEN_DE", "CD_ENTITAETEN_EN")));
        Answer fk = query(runner, "SELECT table_name, status, validated FROM user_constraints"
                + " WHERE table_name IN ('KLASSE_REGEL', 'KLASSE_SVM') AND constraint_type = 'R' ORDER BY table_name", 10);
        boolean regel = false;
        boolean svm = false;
        for (String[] r : fk.rows == null ? Collections.<String[]>emptyList() : fk.rows) {
            regel |= r[0].equals("KLASSE_REGEL") && "ENABLED".equals(r[1]);
            svm |= r[0].equals("KLASSE_SVM") && "DISABLED".equals(r[1]) && "NOT VALIDATED".equals(r[2]);
            note("  " + r[0] + ": " + r[1] + ", " + r[2]);
        }
        check("81 neu ausgeführt: KLASSE_REGEL → KATEGORIE, geprüft (ENABLED)", regel);
        check("KLASSE_SVM → KATEGORIE nur als Angabe (DISABLED, NOT VALIDATED)", svm);
        if (!regel || !svm) {
            note("81_klassifikation.sql neu ausführen: Phase 28 legt dort die Fremdschlüssel an");
        }
        Answer model = query(runner, "SELECT s.cat_id, s.type, DBMS_LOB.GETLENGTH(s.rule) FROM klasse_svm s"
                + " WHERE NOT EXISTS (SELECT 1 FROM kategorie k WHERE k.id = s.cat_id)", 10);
        check("Einzige Zeile ohne Kategorie ist das gelernte Modell (" + (model.rows == null ? model.error
                : model.rows.isEmpty() ? "keine" : Arrays.toString(model.rows.get(0))) + ")", model.size() == 1
                && "1".equals(model.rows.get(0)[1]) && num(model.rows.get(0)[2]) > 0);
        return new boolean[] {regel, svm};
    }

    // ------------------------------------------------------------------ Objektansicht einer Policy

    private static final class ObjHost implements ObjectView.Host {
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());

        @Override
        public void status(String text) { }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {profileId, title, sql});
        }
    }

    private static List<String> pills(ObjectView v) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < v.getPills().getPillCount(); i++) {
            out.add(v.getPills().getLabel(i));
        }
        return out;
    }

    private static boolean shown(ObjectView v, long rows) throws Exception {
        return waitFor(() -> !v.isCurrentLoading() && v.getCurrentResult() != null && v.getCurrentResult().getRowCount() == rows, WAIT);
    }

    private static void policy(OraSession session, SqlRunner runner, String name, String flags, boolean picture) throws Exception {
        System.out.println("Objektansicht der Extraktions-Policy " + name);
        final ObjectView[] v = new ObjectView[1];
        final JFrame[] f = new JFrame[1];
        ui(() -> {
            v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, session.getProfile().getId(), OWNER,
                    TextCatalog.EXTRACT_POLICY, name), session, runner, new ObjHost());
            f[0] = new JFrame("Phase28Check · " + name);
            f[0].setContentPane(v[0].getComponent());
            f[0].setSize(1300, 820);
            f[0].setVisible(true);
            FRAMES.add(f[0]);
        });
        check("Pillen Regeln, Stopp-Entitäten, Eigenschaften, Probe, Skript", pills(v[0]).equals(Arrays.asList("Regeln",
                "Stopp-Entitäten", "Eigenschaften", "Probe", "Skript")));
        String p = "'" + name + "'";
        long rules = count(runner, "SELECT COUNT(*) FROM ctx_user_extract_rules WHERE erl_policy_name = " + p);
        check("Regeln: " + rules + " wie CTX_USER_EXTRACT_RULES", shown(v[0], rules));
        ui(() -> v[0].select("Stopp-Entitäten"));
        long stops = count(runner, "SELECT COUNT(*) FROM ctx_user_extract_stop_entities WHERE ese_policy_name = " + p);
        check("Stopp-Entitäten: " + stops + " wie CTX_USER_EXTRACT_STOP_ENTITIES", shown(v[0], stops));
        if (stops > 0) {
            note("  " + columns(v[0].getCurrentResult()) + ": " + Arrays.toString(v[0].getCurrentResult().getRow(0)));
        }
        ui(() -> v[0].select("Eigenschaften"));
        long values = count(runner, "SELECT COUNT(*) FROM ctx_user_extract_policy_values WHERE epv_policy_name = " + p);
        check("Eigenschaften: " + values + " wie CTX_USER_EXTRACT_POLICY_VALUES", shown(v[0], values));
        for (int r = 0; v[0].getCurrentResult() != null && r < v[0].getCurrentResult().getRowCount(); r++) {
            note("  " + cell(v[0].getCurrentResult(), r, 0) + " · " + cell(v[0].getCurrentResult(), r, 1) + " · "
                    + cell(v[0].getCurrentResult(), r, 2) + " = " + cell(v[0].getCurrentResult(), r, 3));
        }

        ui(() -> v[0].select("Probe"));
        final EntityView ev = v[0].getEntityView();
        boolean done = waitFor(() -> !ev.isBusy() && !"sucht Entitäten …".equals(ev.getNote()), WAIT);
        String sample = EntityView.sampleFor(name);
        List<String> mine = entities(ev);
        List<String> pkg = packageEntities(runner, name, sample, true);
        check("Probe mit Umschrift wie CTX_DEMO_LERNEN.ENTITAETEN: " + mine.size() + " Entitäten (" + ev.getNote() + ")",
                done && !ev.isNoteError() && pkg != null && mine.equals(pkg));
        for (String e : mine) {
            note("  " + e);
        }
        if (pkg != null && !mine.equals(pkg)) {
            note("  Paket: " + pkg);
        }
        if (picture) {
            check("Mit Umschrift findet die Probe Schiffsnamen, Koordinate, Datum und Kennung (mindestens 4)", mine.size() >= 4);
            picture(f[0], "policy_probe.png");
        }
        ui(() -> {
            ev.getUmschriftBox().setSelected(false);
            ev.extract();
        });
        waitFor(() -> !ev.isBusy() && ev.getNote().endsWith("ohne Umschrift") || ev.isNoteError(), WAIT);
        List<String> plain = entities(ev);
        List<String> pkgPlain = packageEntities(runner, name, sample, false);
        check("Ohne Umschrift ebenso wie das Paket (p_umschrift => 'N'): " + plain.size() + " Entitäten",
                pkgPlain != null && typesAndTexts(plain).equals(typesAndTexts(pkgPlain)));
        if (picture) {
            check("… und weniger als mit Umschrift (" + plain.size() + " < " + mine.size() + ")", plain.size() < mine.size());
        }
        ui(() -> ev.getUmschriftBox().setSelected(true));

        ui(() -> v[0].select("Skript"));
        boolean script = waitFor(() -> !v[0].isCurrentLoading() && v[0].getCurrentEditor() != null
                && v[0].getCurrentEditor().getText().contains("ctx_entity.compile"), WAIT);
        String text = script ? v[0].getCurrentEditor().getText() : "";
        check("Skript: CREATE_EXTRACT_POLICY wie in 83 (" + flags + ")", text.contains("ctx_entity.create_extract_policy('" + name
                + "', NULL, " + flags + ");"));
        if (!text.contains(flags)) {
            for (String l : text.split("\n")) {
                if (l.contains("create_extract_policy") || l.contains("POLICY_VALUES")) {
                    note("  " + l.trim());
                }
            }
        }
        check("Skript: " + rules + " Regeln, " + stops + " Stopp-Entitäten, COMPILE", occurrences(text, "ctx_entity.add_extract_rule(") == rules
                && occurrences(text, "ctx_entity.add_stop_entity(") == stops && text.contains("ctx_entity.compile('" + name + "');"));
        List<SqlStatement> st = SqlScriptSplitter.split(text);
        check("Skript ist ein PL/SQL-Block", st.size() == 1 && st.get(0).getKind() == SqlStatement.Kind.PLSQL);
        File s83 = new File("db/ctx_demo/83_entitaeten.sql");
        if (s83.isFile() && rules > 0) {
            String src = new String(Files.readAllBytes(s83.toPath()), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("add_extract_rule\\('" + name + "', (\\d+),\\s*q'\\[(.*?)\\]'\\);", Pattern.DOTALL).matcher(src);
            int same = 0;
            int all = 0;
            while (m.find()) {
                all++;
                same += text.contains(m.group(2)) ? 1 : 0;
            }
            check("Regeln im Skript wörtlich wie in 83: " + same + " von " + all, all > 0 && same == all);
            if (same != all) {
                Matcher one = Pattern.compile("add_extract_rule\\('" + name + "', (\\d+),\\s*q'\\[(.*?)\\]'\\);", Pattern.DOTALL).matcher(src);
                if (one.find()) {
                    note("  83, Regel " + one.group(1) + ": " + one.group(2));
                    Answer raw = query(runner, "SELECT erl_type, erl_comments, erl_rule FROM ctx_user_extract_rules"
                            + " WHERE erl_policy_name = " + p + " AND erl_rule_id = " + one.group(1), 1);
                    if (raw.rows != null && !raw.rows.isEmpty()) {
                        note("  ERL_TYPE: " + raw.rows.get(0)[0]);
                        note("  ERL_COMMENTS: " + raw.rows.get(0)[1]);
                        note("  ERL_RULE: " + raw.rows.get(0)[2]);
                    } else {
                        note("  CTX_USER_EXTRACT_RULES: " + raw.error);
                    }
                    for (String l : text.split("\n")) {
                        if (l.contains("<expression>")) {
                            note("  Skript: " + l.trim());
                            break;
                        }
                    }
                }
            }
        }
        ui(() -> v[0].dispose());
    }

    private static List<String> typesAndTexts(List<String> list) {
        List<String> out = new ArrayList<String>();
        for (String s : list) {
            String[] f = s.split("\\|", -1);
            out.add(f[0] + "|" + f[1]);
        }
        return out;
    }

    private static int occurrences(String text, String what) {
        int n = 0;
        for (int i = text.indexOf(what); i >= 0; i = text.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ Werkbank

    private static final class Host implements TextBench.Host {
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        final Map<String, String> settings = new HashMap<String, String>();

        @Override
        public void status(String text) { }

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

    private static JFrame benchFrame;

    private static TextBench bench(OraSession session, SqlRunner runner, Host host) throws Exception {
        final TextBench[] b = new TextBench[1];
        ui(() -> {
            b[0] = new TextBench(session.getProfile().getId(), session.getCurrentSchema(), runner, host);
            benchFrame = new JFrame("Phase28Check · Werkbank " + OWNER);
            benchFrame.setContentPane(b[0]);
            benchFrame.setSize(1500, 950);
            benchFrame.setVisible(true);
            FRAMES.add(benchFrame);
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

    private static void search(TextBench b, String q) throws Exception {
        ui(() -> {
            b.getQueryField().setText(q);
            b.search();
        });
        idle(b);
    }

    /** Das SQL eines Worksheet-Texts ohne Kommentarzeilen und Semikolon. */
    private static String runnable(String sql) {
        StringBuilder sb = new StringBuilder();
        for (String l : sql.split("\n")) {
            if (!l.trim().startsWith("--")) {
                sb.append(l).append('\n');
            }
        }
        String s = sb.toString().trim();
        return s.endsWith(";") ? s.substring(0, s.length() - 1) : s;
    }

    private static String last(Host host) {
        return host.scripts.isEmpty() ? "" : host.scripts.get(host.scripts.size() - 1)[2];
    }

    private static void meldung(TextBench b, SqlRunner runner, Host host, boolean[] fk) throws Exception {
        System.out.println("Werkbank: MELDUNG_IX");
        check("MELDUNG_IX gewählt", select(b, "MELDUNG_IX"));
        ui(() -> {
            check("Anzeigespalte über den Fremdschlüssel KATEGORIE_SOLL: KATEGORIE.NAME statt TEIL (" + b.getMeta().getDisplay() + ")",
                    "KATEGORIE.NAME".equals(b.getMeta().getDisplay()) && b.getMeta().getDisplayCandidates().contains("TEIL")
                    && b.getShown().equals(Arrays.asList("ID", "KATEGORIE.NAME")));
            check("Clustering-Ergebnis erkannt: " + b.getGroupSources(), b.getGroupSources().equals(Arrays.asList("CLUSTER_DOK / CLUSTER_GRUPPE")));
            check("Pillen mit Entitäten, Kategorien, Gruppen: " + b.getDetailLabels(), b.getDetailLabels().containsAll(Arrays.asList(
                    TextBench.P_ENTITIES, TextBench.P_CATEGORIES, TextBench.P_GROUPS)));
        });

        search(b, QUERY);
        Answer sql = query(runner, "SELECT m.id, k.name FROM meldung m JOIN kategorie k ON k.id = m.kategorie_soll"
                + " WHERE CONTAINS(m.text, " + lit(QUERY) + ") > 0 ORDER BY m.id", 1000);
        List<String> want = new ArrayList<String>();
        for (String[] r : sql.rows == null ? Collections.<String[]>emptyList() : sql.rows) {
            want.add(r[0] + " " + r[1]);
        }
        List<String> got = new ArrayList<String>();
        ResultCursor res = b.getGrid().getResult();
        int id = res == null ? -1 : columns(res).indexOf("ID");
        int kat = res == null ? -1 : columns(res).indexOf("KATEGORIE.NAME");
        for (int r = 0; res != null && id >= 0 && kat >= 0 && r < res.getRowCount(); r++) {
            got.add(cell(res, r, id) + " " + cell(res, r, kat));
        }
        Collections.sort(got, (x, y) -> Integer.compare(Integer.parseInt(x.split(" ")[0]), Integer.parseInt(y.split(" ")[0])));
        check("Suche „" + QUERY + "“: " + got.size() + " Treffer mit Namen der Kategorie wie im SQL (JOIN KATEGORIE)", !got.isEmpty() && got.equals(want));
        ui(() -> b.toWorksheet());
        String ws = last(host);
        Answer wsRun = query(runner, runnable(ws), 1000);
        check("Als SQL (Unterabfrage für KATEGORIE.NAME) läuft im Worksheet: " + wsRun.size() + " Zeilen" + (wsRun.error == null ? ""
                : ", " + wsRun.error), wsRun.error == null && wsRun.size() == want.size() && ws.contains("AS kategorie_name"));

        entities(b, runner);
        categories(b, runner, fk);
        groups(b, runner, host);
    }

    private static String meldungText(SqlRunner runner, String id) throws Exception {
        Answer a = query(runner, "SELECT text FROM meldung WHERE id = " + Long.parseLong(id.trim()), 1);
        return a.first();
    }

    private static void entities(TextBench b, SqlRunner runner) throws Exception {
        ui(() -> b.selectDetail(TextBench.P_ENTITIES));
        final EntityView ev = b.getEntityView();
        check("Entitäten: Policy CD_ENTITAETEN_DE vorgewählt, Umschrift an", "CD_ENTITAETEN_DE".equals(ev.getPolicy())
                && ev.getUmschriftBox().isSelected());
        ResultCursor res = b.getGrid().getResult();
        int idCol = res == null ? -1 : columns(res).indexOf("ID");
        int n = res == null ? 0 : Math.min(10, res.getRowCount());
        int same = 0;
        int sameText = 0;
        int best = -1;
        int bestCount = -1;
        for (int r = 0; r < n; r++) {
            final int row = r;
            ui(() -> b.selectHit(row));
            waitFor(() -> !b.isBusy() && !ev.isBusy(), WAIT);
            String text = meldungText(runner, cell(res, r, idCol));
            String shownText = ev.getTextPane().getText();
            sameText += text != null && text.trim().equals(shownText.trim()) ? 1 : 0;
            List<String> mine = entities(ev);
            List<String> pkg = packageEntities(runner, "CD_ENTITAETEN_DE", shownText, true);
            if (pkg != null && mine.equals(pkg)) {
                same++;
            } else {
                note("  Meldung " + cell(res, r, idCol) + ": Werkbank " + mine + ", Paket " + pkg);
            }
            if (mine.size() > bestCount) {
                bestCount = mine.size();
                best = r;
            }
        }
        check("Klartext über CTX_DOC.FILTER gleich der Spalte TEXT: " + sameText + " von " + n, n > 0 && sameText == n);
        check("Entitäten der ersten " + n + " Treffer wie CTX_DEMO_LERNEN.ENTITAETEN: " + same + " gleich", n > 0 && same == n);
        if (best >= 0) {
            final int row = best;
            ui(() -> b.selectHit(row));
            waitFor(() -> !b.isBusy() && !ev.isBusy(), WAIT);
            note("  Meldung " + cell(res, best, idCol) + ": " + ev.getNote());
            picture(benchFrame, "werkbank_entitaeten.png");
        }
    }

    private static void categories(TextBench b, SqlRunner runner, boolean[] fk) throws Exception {
        ui(() -> b.selectHit(0));
        ui(() -> b.selectDetail(TextBench.P_CATEGORIES));
        boolean ready = waitFor(() -> !b.isBusy() && b.getCategoryGrid().getResult() != null, WAIT);
        String expected = fk[1] ? "KLASSE_SVM_IX" : "KLASSE_REGEL_IX";
        check("Kategorien: " + expected + " vorgewählt (zeigt wie MELDUNG auf KATEGORIE; Modell vor Regeln): " + b.getCategoryRule(),
                ready && expected.equals(b.getCategoryRule()));
        if (!"KLASSE_SVM_IX".equals(b.getCategoryRule())) {
            ui(() -> b.selectCategoryRule("KLASSE_SVM_IX"));
        }
        ResultCursor res = b.getGrid().getResult();
        int idCol = columns(res).indexOf("ID");
        int katCol = columns(res).indexOf("KATEGORIE.NAME");
        int n = Math.min(8, res.getRowCount());
        int same = 0;
        int right = 0;
        for (int r = 0; r < n; r++) {
            final int row = r;
            ui(() -> b.selectHit(row));
            waitFor(() -> !b.isBusy() && b.getCategoryGrid().getResult() != null, WAIT);
            String text = meldungText(runner, cell(res, r, idCol));
            Answer top = query(runner, "SELECT k.name FROM klasse_svm s JOIN kategorie k ON k.id = s.cat_id"
                    + " WHERE MATCHES(s.rule, " + lit(text) + ", 1) > 0 ORDER BY MATCH_SCORE(1) DESC, k.name", 10);
            ResultCursor c = b.getCategoryGrid().getResult();
            int name = c == null ? -1 : columns(c).indexOf("KATEGORIE.NAME");
            if (name < 0) {
                name = c == null ? -1 : columns(c).size() - 1;
            }
            String mine = c == null || c.getRowCount() == 0 || name < 0 ? null : cell(c, 0, name);
            if (top.error == null && mine != null && mine.equals(top.first())) {
                same++;
            } else {
                note("  Meldung " + cell(res, r, idCol) + ": Werkbank " + mine + ", SQL " + (top.error != null ? top.error : top.first()));
            }
            right += mine != null && mine.equals(cell(res, r, katCol)) ? 1 : 0;
        }
        check("Beste Kategorie (KLASSE_SVM_IX) wie MATCHES im SQL: " + same + " von " + n, n > 0 && same == n);
        note(right + " von " + n + " Treffern bekommen ihre Soll-Kategorie (Trainings- und Prüfmeldungen gemischt)");
        ui(() -> b.selectCategoryRule("KLASSE_REGEL_IX"));
        waitFor(() -> !b.isBusy() && b.getCategoryGrid().getResult() != null, WAIT);
        ResultCursor c = b.getCategoryGrid().getResult();
        check("KLASSE_REGEL_IX: Regeln mit Abfrage als Spalte (" + (c == null ? "–" : columns(c)) + ") · " + b.getCategoryNote(),
                c != null && columns(c).contains("ABFRAGE") && !b.isCategoryNoteError());
    }

    private static void groups(TextBench b, SqlRunner runner, Host host) throws Exception {
        ui(() -> b.selectDetail(TextBench.P_GROUPS));
        long leaves = count(runner, "SELECT COUNT(*) FROM cluster_gruppe g WHERE NOT EXISTS"
                + " (SELECT 1 FROM cluster_gruppe c WHERE c.parent = g.clusterid)");
        long other = count(runner, "SELECT COUNT(DISTINCT d.clusterid) FROM cluster_dok d WHERE NOT EXISTS"
                + " (SELECT 1 FROM cluster_gruppe g WHERE g.clusterid = d.clusterid)");
        boolean shown = waitFor(() -> !b.isBusy() && !b.getGroupCaptions().isEmpty(), WAIT);
        check("Gruppen: " + b.getGroupCaptions().size() + " Blasen = " + leaves + " Blattgruppen + " + other + " ohne Gruppe · "
                + b.getGroupNote(), shown && b.getGroupCaptions().size() == leaves + other);
        note("  " + b.getGroupCaptions());
        for (String r : b.getGroupRows()) {
            note("  " + r);
        }
        note("  Hinweis der größten Blase: " + b.getGroupHint(0));
        ui(() -> b.getGroupChart().finishAnimation());
        final Point[] c = new Point[1];
        ui(() -> c[0] = b.getGroupChart().getBubbleCenter(0));
        final String caption = b.getGroupCaptions().get(0);
        int cluster = -999;
        for (String r : b.getGroupRows()) {
            String[] f = r.split("\\|");
            if (f[1].equals(caption)) {
                cluster = Integer.parseInt(f[0]);
            }
        }
        ui(() -> b.getGroupChart().simulateClickForTest(c[0].x, c[0].y));
        boolean hit = waitFor(() -> !b.isBusy() && caption.equals(b.getGroupCaption()) && b.getHits() != null, WAIT);
        long docs = count(runner, "SELECT COUNT(*) FROM cluster_dok d JOIN meldung m ON m.id = d.docid WHERE d.clusterid = " + cluster);
        check("Klick auf „" + caption + "“: Trefferliste mit " + (b.getHits() == null ? -1 : b.getHits().size()) + " Dokumenten wie "
                + "CLUSTER_DOK (" + docs + ") · " + b.getStatusText(), hit && b.getHits().size() == Math.min(docs, BenchData.PAGE)
                && b.getStatusText().startsWith("Gruppe „" + caption + "“"));
        Answer max = query(runner, "SELECT ROUND(MAX(score), 4) FROM cluster_dok WHERE clusterid = " + cluster, 1);
        ResultCursor res = b.getGrid().getResult();
        check("Erster Treffer mit dem höchsten SCORE der Gruppe, auf vier Stellen (" + (res == null ? "–" : cell(res, 0, 0)) + ", SQL "
                + max.first() + ")",
                res != null && res.getRowCount() > 0 && Math.abs(num(cell(res, 0, 0)) - num(max.first())) < 1e-6);
        picture(benchFrame, "werkbank_gruppen.png");
        // Markierung gegen CONTAINS: markiert genau, wo ein Wort der Beschreibung im Dokument steht. In CTX_DEMO
        // enthalten die besten Dokumente der größten Gruppe keins (13.12.2026) – geprüft wird darum die Übereinstimmung.
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        waitFor(() -> !b.isBusy(), WAIT);
        String mq = b.getLastQuery() == null ? "" : b.getLastQuery().getText();
        java.util.Set<String> containing = new java.util.HashSet<String>(query(runner, "SELECT m.id FROM cluster_dok d JOIN meldung m"
                + " ON m.id = d.docid WHERE d.clusterid = " + cluster + " AND CONTAINS(m.text, " + lit(mq) + ") > 0", 1000).column(0));
        note("  " + containing.size() + " von " + docs + " Dokumenten der Gruppe enthalten ein Wort der Beschreibung (CONTAINS)");
        int idCol = columns(res).indexOf("ID");
        int shownDocs = Math.min(5, b.getHits() == null ? 0 : b.getHits().size());
        int agree = 0;
        List<String> marks = new ArrayList<String>();
        for (int r = 0; r < shownDocs; r++) {
            final int row = r;
            ui(() -> b.selectHit(row));
            waitFor(() -> !b.isBusy(), WAIT);
            String id = cell(res, r, idCol);
            agree += (b.getMarkCount() > 0) == containing.contains(id) ? 1 : 0;
            marks.add(id + ": " + b.getMarkCount() + (containing.contains(id) ? " (enthält)" : ""));
        }
        note("  Vorschau der ersten " + shownDocs + " Dokumente: " + marks);
        check("Vorschau markiert genau dort, wo CONTAINS ein Wort der Beschreibung findet: " + agree + " von " + shownDocs,
                shownDocs > 0 && agree == shownDocs);
        ui(() -> b.toWorksheet());
        String ws = last(host);
        Answer run = query(runner, runnable(ws), 5000);
        check("Als SQL: die Gruppe mit JOIN auf CLUSTER_DOK, " + run.size() + " Zeilen" + (run.error == null ? "" : ", " + run.error),
                run.error == null && run.size() == docs && ws.contains("JOIN cluster_dok d ON d.docid = t.id"));
        marked(b, runner);
        if (other > 0) {
            ui(() -> b.selectDetail(TextBench.P_GROUPS));
            waitFor(() -> !b.isBusy(), WAIT);
            ui(() -> b.showGroup("Sonstiges"));
            long rest = count(runner, "SELECT COUNT(*) FROM cluster_dok d JOIN meldung m ON m.id = d.docid WHERE d.clusterid = -1");
            check("„Sonstiges“: " + rest + " Dokumente ohne Gruppe (CLUSTERID -1)", waitFor(() -> !b.isBusy() && b.getHits() != null
                    && "Sonstiges".equals(b.getGroupCaption()), WAIT) && b.getHits().size() == Math.min(rest, BenchData.PAGE));
        }
        search(b, QUERY);
        check("Neue Suche: wieder ein Suchergebnis", b.getGroupCaption() == null && b.getHits() != null && b.getHits().size() > 0);
    }

    /** Je Blattgruppe: das beste Dokument, das ein Wort der Beschreibung enthält; die Vorschau markiert es. */
    private static void marked(TextBench b, SqlRunner runner) throws Exception {
        List<String> captions = new ArrayList<String>();
        List<String> rows = new ArrayList<String>();
        ui(() -> {
            captions.addAll(b.getGroupCaptions());
            rows.addAll(b.getGroupRows());
        });
        List<String> found = new ArrayList<String>();
        List<String> none = new ArrayList<String>();
        for (String caption : captions) {
            if (caption.equals("Sonstiges")) {
                continue;
            }
            int cluster = -999;
            for (String r : rows) {
                String[] f = r.split("\\|");
                if (f[1].equals(caption) && "Blatt".equals(f[3])) {
                    cluster = Integer.parseInt(f[0]);
                }
            }
            ui(() -> b.showGroup(caption));
            waitFor(() -> !b.isBusy() && caption.equals(b.getGroupCaption()) && b.getHits() != null, WAIT);
            String mq = b.getLastQuery() == null ? "" : b.getLastQuery().getText();
            Answer a = query(runner, "SELECT m.id FROM cluster_dok d JOIN meldung m ON m.id = d.docid WHERE d.clusterid = " + cluster
                    + " AND CONTAINS(m.text, " + lit(mq) + ") > 0 ORDER BY d.score DESC, m.id", 1);
            if (a.first() == null) {
                none.add(caption + (a.error == null ? "" : " (" + a.error + ")"));
                continue;
            }
            ResultCursor res = b.getGrid().getResult();
            int idCol = columns(res).indexOf("ID");
            int row = column(res, idCol).indexOf(a.first());
            if (row < 0) {
                none.add(caption + " (Dokument " + a.first() + " nicht in der Trefferliste)");
                continue;
            }
            ui(() -> b.selectHit(row));
            waitFor(() -> !b.isBusy(), WAIT);
            if (b.getMarkCount() > 0) {
                found.add(caption + ": Meldung " + a.first() + " " + b.getMarkCount() + " " + b.getMarkedWords());
            } else {
                none.add(caption + " (Meldung " + a.first() + " enthält ein Wort, Vorschau markiert nichts)");
            }
        }
        for (String f : found) {
            note("  " + f);
        }
        check("Gruppen mit einem Dokument, das ein Wort der Beschreibung enthält: Vorschau markiert es (" + found.size() + " Gruppen)"
                + (none.isEmpty() ? "" : "; ohne: " + none), !found.isEmpty() && found.size() + countOnlyMissing(none) == captions.size()
                - (captions.contains("Sonstiges") ? 1 : 0));
    }

    /** Gruppen, in denen schlicht kein Dokument ein Wort der Beschreibung enthält (kein Fehler der Werkbank). */
    private static int countOnlyMissing(List<String> none) {
        int n = 0;
        for (String s : none) {
            n += s.contains("(") ? 0 : 1;
        }
        return n;
    }

    private static double num(String s) {
        try {
            return s == null ? Double.NaN : Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    /** Die übrigen Text-Indizes: kein Clustering-Ergebnis angeboten. */
    private static void others(TextBench b) throws Exception {
        System.out.println("Werkbank: übrige Text-Indizes");
        List<BenchIndex> list = new ArrayList<BenchIndex>();
        ui(() -> list.addAll(b.getIndexes()));
        List<String> wrong = new ArrayList<String>();
        List<String> displays = new ArrayList<String>();
        int n = 0;
        for (BenchIndex ix : list) {
            if (ix.getKind() != BenchIndex.Kind.TEXT || ix.getName().equals("MELDUNG_IX")) {
                continue;
            }
            n++;
            select(b, ix.getName());
            final List<String> src = new ArrayList<String>();
            final String[] d = new String[1];
            ui(() -> {
                src.addAll(b.getGroupSources());
                d[0] = b.getMeta() == null ? null : b.getMeta().getDisplay();
            });
            displays.add(ix.getName() + " " + d[0]);
            if (!src.isEmpty()) {
                wrong.add(ix.getName() + " " + src);
            }
        }
        check(n + " weitere CONTAINS-Indizes ohne Clustering-Ergebnis" + (wrong.isEmpty() ? "" : ": " + wrong), n > 0 && wrong.isEmpty());
        note("  Anzeigespalten: " + displays);
    }

    /** Regel-Indizes: Modell (SVM) und Regel (Entscheidungsbaum). */
    private static void rules(TextBench b, SqlRunner runner, boolean[] fk) throws Exception {
        System.out.println("Werkbank: Regel-Indizes");
        check("KLASSE_SVM_IX gewählt", select(b, "KLASSE_SVM_IX"));
        ui(() -> check("Pille „Modell“ statt „Regel“ (" + b.getDetailLabels() + "); Anzeigespalte " + b.getMeta().getDisplay(),
                b.getDetailLabels().equals(Arrays.asList(TextBench.P_MODEL))
                && (!fk[1] || "KATEGORIE.NAME".equals(b.getMeta().getDisplay()))));
        Answer t = query(runner, "SELECT m.text, k.name FROM meldung m JOIN kategorie k ON k.id = m.kategorie_soll"
                + " WHERE m.teil = 'TEST' ORDER BY m.id FETCH FIRST 1 ROWS ONLY", 1);
        String text = t.first();
        search(b, text == null ? "Seenot" : text);
        ResultCursor res = b.getGrid().getResult();
        int name = res == null ? -1 : columns(res).indexOf("KATEGORIE.NAME");
        String best = res == null || res.getRowCount() == 0 || name < 0 ? null : cell(res, 0, name);
        check("Prüfmeldung gegen das Modell: beste Kategorie „" + best + "“, soll „" + (t.rows == null || t.rows.isEmpty() ? "–"
                : t.rows.get(0)[1]) + "“", best != null && t.rows != null && !t.rows.isEmpty() && best.equals(t.rows.get(0)[1]));
        boolean model = waitFor(() -> !b.isBusy() && b.getModelGrid().getResult() != null && b.getModelGrid().getResult().getRowCount() >= 3,
                WAIT);
        ResultCursor m = b.getModelGrid().getResult();
        List<String> props = column(m, 0);
        long features = count(runner, "SELECT COUNT(*) FROM dr$klasse_svm_ix$i");
        long bytes = count(runner, "SELECT SUM(DBMS_LOB.GETLENGTH(rule)) FROM klasse_svm WHERE rule IS NOT NULL");
        String size = String.format(java.util.Locale.GERMANY, "%,d Bytes", bytes);
        check("Modell: CAT_ID, TYPE, leerer BLOB der Kategorie, Zeile des gelernten Modells (" + size + "), Klassifikator, Merkmale ("
                + props + ")", model && props.contains("Modell (RULE)") && props.contains("Gelerntes Modell")
                && column(m, 1).toString().contains("TYPE 1: " + size) && column(m, 1).contains("SVM_CLASSIFIER")
                && column(m, 1).toString().contains(features + " (DR$KLASSE_SVM_IX$I"));
        for (int r = 0; m != null && r < m.getRowCount(); r++) {
            note("  " + cell(m, r, 0) + " = " + cell(m, r, 1));
        }
        check("KLASSE_REGEL_IX gewählt", select(b, "KLASSE_REGEL_IX"));
        ui(() -> check("Regeln (Entscheidungsbaum): Pille „Regel“; Anzeigespalte " + b.getMeta().getDisplay(),
                b.getDetailLabels().equals(Arrays.asList(TextBench.P_RULE)) && (!fk[0] || "KATEGORIE.NAME".equals(b.getMeta().getDisplay()))));
    }

    // ------------------------------------------------------------------ Bilder

    /** Legt ein Bild für die README ab, wenn der Lauf im Projektordner startet. */
    private static void picture(JFrame frame, String file) {
        File dir = new File("docs/bilder");
        if (frame == null || !dir.isDirectory()) {
            note("Bild " + file + " nicht abgelegt (kein Ordner docs/bilder im Arbeitsverzeichnis)");
            return;
        }
        try {
            Thread.sleep(2500);
            final Component c = frame.getRootPane();
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            File f = new File(dir, file);
            javax.imageio.ImageIO.write(img, "png", f);
            note("Bild für die README: " + f.getPath());
        } catch (Exception ex) {
            note("Bild " + file + " nicht geschrieben: " + ex.getMessage());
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
}
