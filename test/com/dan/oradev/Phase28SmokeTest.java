package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.text.Entities;
import com.dan.oradev.text.EntityView;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.bench.BenchGroups;
import com.dan.oradev.text.bench.BenchIndex;
import com.dan.oradev.text.bench.BenchQuery;
import com.dan.oradev.text.bench.BenchSql;
import com.dan.oradev.text.bench.TextBench;
import com.dan.steuerhaus.thema.Thema;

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

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 28, Klassifikation, Clustering und Entitäten im
 * Programm: Umschrift und Lesen des EXTRACT-Ergebnisses, die SQL-Bausteine
 * (Verweise, Clustering, Modell), die Kategorie „Extraktions-Policies“ im
 * Schemabaum und ihre Objektansicht mit Probe und Skript, in der Werkbank die
 * Anzeigespalte über den Fremdschlüssel und die Pillen „Entitäten“,
 * „Kategorien“, „Gruppen“ (Blasen, Klick füllt die Trefferliste) und „Modell“,
 * die neuen Schnipsel und die Fremdschlüssel in {@code 81}. Die Datenbank ist
 * ein Stellvertreter; gegen CTX_DEMO prüft {@link Phase28Check}.
 */
public final class Phase28SmokeTest {

    private static int passed;
    private static int failed;

    private Phase28SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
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
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test28").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testPure();
            testSql();
            testTree(home);
            testPolicyView();
            testBench();
            testModel();
            testSnippets();
            testScripts();
        } catch (Throwable t) {
            t.printStackTrace();
            System.out.println(passed + " bestanden, " + (failed + 1) + " fehlgeschlagen (abgebrochen)");
            System.exit(2);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ ohne Datenbank

    private static void testPure() throws Exception {
        System.out.println("Umschrift und EXTRACT-Ergebnis");
        String t = "Fähre Möwe, Blitz weiß 10 s, 54°11'N, Øresund";
        String u = Entities.umschrift(t);
        check("Umschrift gleich lang, ä→a, ö→o, ß→s, °→#, anderes Nicht-ASCII → _ (" + u + ")",
                u.length() == t.length() && u.equals("Fahre Mowe, Blitz weis 10 s, 54#11'N, _resund"));
        check("Umschrift wie CTX_DEMO_LERNEN.UMSCHRIFT: Großbuchstaben ÄÖÜ → AOU", Entities.umschrift("ÄÖÜäöüß°").equals("AOUaous#"));

        String original = "Die Fähre Uthlande läuft aus Cuxhaven aus.";
        String xml = "<entities><entity id=\"0\" offset=\"29\" length=\"8\" source=\"SuppliedDictionary\"><text>Cuxhaven</text>"
                + "<type>city</type></entity><entity id=\"1\" offset=\"4\" length=\"14\" source=\"UserRule\" ruleid=\"6\">"
                + "<text>Fahre Uthlande</text><type>schiffsname</type></entity></entities>";
        List<Entities.Entity> list = Entities.parse(xml, original);
        check("XML gelesen, nach Stelle sortiert, Text aus dem Original („Fähre Uthlande“), Typ groß",
                list.size() == 2 && list.get(0).getText().equals("Fähre Uthlande") && list.get(0).getType().equals("SCHIFFSNAME")
                && list.get(0).getOffset() == 4 && list.get(0).getRule().equals("6") && list.get(1).getText().equals("Cuxhaven")
                && list.get(1).getSource().equals("SuppliedDictionary") && list.get(0).getNr() == 1);
        check("Ohne Original: Text aus dem XML", Entities.parse(xml, null).get(0).getText().equals("Fahre Uthlande"));
        check("Leeres Ergebnis: keine Entität", Entities.parse("", original).isEmpty() && Entities.parse("<entities/>", original).isEmpty());
        String m = Entities.markup(original, list);
        check("Markierung für die Vorschau mit CHR(1)/CHR(2)", m.equals("Die \u0001Fähre Uthlande\u0002 läuft aus \u0001Cuxhaven\u0002 aus."));
        check("Kurzfassung: Zahl und Typen", Entities.summary(list).equals("2 Entitäten in 2 Typen: CITY, SCHIFFSNAME")
                && Entities.summary(Collections.<Entities.Entity>emptyList()).equals("Keine Entitäten gefunden"));
        check("Tabelle Nr, Typ, Text, Stelle, Länge, Quelle, Regel; Zahlen rechtsbündig", Entities.table(list).getColumns().size() == 7
                && Entities.table(list).text(0, 2).equals("Fähre Uthlande") && "NUMBER".equals(Entities.table(list).getColumns().get(3).getTypeName()));
        check("EXTRACT als autonomer Block mit Position, englisch", Entities.extractCall().contains("PRAGMA AUTONOMOUS_TRANSACTION")
                && Entities.extractCall().contains("ctx_entity.extract(?, ?, 'ENGLISH', l_out, ?)") && Entities.extractCall().contains("COMMIT"));
        check("Beispieltext je Policy: englisch für …_EN", EntityView.sampleFor("CD_ENTITAETEN_EN").equals(EntityView.SAMPLE_EN)
                && EntityView.sampleFor("CD_ENTITAETEN_DE").equals(EntityView.SAMPLE) && EntityView.sampleFor("MEINE").equals(EntityView.SAMPLE));

        System.out.println("Gruppen (CTX_CLS.CLUSTERING)");
        check("Wörter der Beschreibung ohne Gewichte", BenchGroups.terms("SEENOT(0.31),KUTTER(0.22), wind", 5)
                .equals(Arrays.asList("SEENOT", "KUTTER", "WIND")) && BenchGroups.terms(null, 3).isEmpty());
    }

    private static void testSql() throws Exception {
        System.out.println("SQL-Bausteine");
        check("Objektbaum: Art „Extraktions-Policies“ mit Kürzel EP, nur im eigenen Schema gezählt",
                TextCatalog.isTextType(TextCatalog.EXTRACT_POLICY) && Catalog.badge(TextCatalog.EXTRACT_POLICY).equals("EP")
                && Catalog.typeLabel(TextCatalog.EXTRACT_POLICY).equals("Extraktions-Policy")
                && TextCatalog.label(TextCatalog.EXTRACT_POLICY).equals("Extraktions-Policies")
                && TextCatalog.countsSql("DEMO", true).contains("FROM ctx_user_extract_policies")
                && !TextCatalog.countsSql("DEMO", false).contains("extract")
                && !TextCatalog.countsSql("DEMO", true, false).contains("extract"));
        check("Policies mit Zahl der Regeln und Stopp-Entitäten; fremdes Schema leer",
                TextCatalog.objectsSql("DEMO", TextCatalog.EXTRACT_POLICY, true).contains("FROM ctx_user_extract_policies p")
                && TextCatalog.objectsSql("DEMO", TextCatalog.EXTRACT_POLICY, true).contains("ctx_user_extract_stop_entities")
                && TextCatalog.objectsSql("X", TextCatalog.EXTRACT_POLICY, false).contains("1 = 0"));
        check("Regeln, Stopp-Entitäten, Eigenschaften mit Literal",
                Entities.rulesSql("O'P").contains("erl_policy_name = 'O''P'") && Entities.stopEntitiesSql("P").contains("ese_policy_name = 'P'")
                && Entities.valuesSql("P").contains("epv_policy_name = 'P'"));

        String look = BenchSql.lookupsSql("CTX_DEMO", "MELDUNG");
        check("Fremdschlüssel: nur einspaltige, Namensspalte NAME/BEZEICHNUNG/TITEL/LABEL oder erste kurze Zeichenspalte",
                look.contains("c.constraint_type = 'R'") && look.contains("z.position > 1") && look.contains("WHEN 'NAME' THEN 1")
                && look.contains("x.data_length <= 200") && look.contains("c.table_name = 'MELDUNG'"));
        BenchIndex text = BenchIndex.of(new String[] {"CTX_DEMO", "MELDUNG_IX", "CONTEXT", "CTX_DEMO", "MELDUNG", "TEXT", "NO", "0"});
        Map<String, String> expr = new HashMap<String, String>();
        expr.put("KATEGORIE.NAME", "(SELECT p.\"NAME\" FROM \"CTX_DEMO\".\"KATEGORIE\" p WHERE p.\"ID\" = t.\"KATEGORIE_SOLL\")");
        BenchSql.Prepared p = BenchSql.searchSql(text, BenchQuery.of("Seenot"), Arrays.asList("ID", "KATEGORIE.NAME"), expr, null, 0, 10);
        check("Suche: Verweis als Unterabfrage mit der Beschriftung als Alias",
                p.getSql().contains("t.\"ID\", (SELECT p.\"NAME\" FROM \"CTX_DEMO\".\"KATEGORIE\" p WHERE p.\"ID\" = t.\"KATEGORIE_SOLL\") AS \"KATEGORIE.NAME\", ROWIDTOCHAR")
                && p.getBinds().get(0).equals("Seenot"));
        BenchIndex rule = BenchIndex.of(new String[] {"CTX_DEMO", "KLASSE_SVM_IX", "CTXRULE", "CTX_DEMO", "KLASSE_SVM", "RULE", "NO", "0"});
        StringBuilder longText = new StringBuilder();
        while (longText.length() < 5000) {
            longText.append("Kutter in Seenot vor Helgoland. ");
        }
        BenchSql.Prepared lp = BenchSql.searchSql(rule, BenchQuery.of(longText.toString()), Arrays.asList("CAT_ID"), 0, 10);
        check("MATCHES mit langem Dokument: Bindewert als CLOB, kurzer Text als Zeichenkette",
                lp.getBinds().get(0) instanceof BenchSql.LongText && lp.getBinds().get(0).toString().length() == longText.length()
                && BenchSql.searchSql(rule, BenchQuery.of("kurz"), Arrays.asList("CAT_ID"), 0, 10).getBinds().get(0) instanceof String);

        String cand = BenchSql.clusterCandidatesSql("CTX_DEMO");
        check("Clustering erkannt an den Spalten: (DOCID, CLUSTERID, SCORE) und die sechs der Gruppentabelle",
                cand.contains("'DOCID', 'CLUSTERID', 'SCORE'") && cand.contains("HAVING COUNT(*) = 3")
                && cand.contains("'QUALITY_SCORE', 'PARENT'") && cand.contains("HAVING COUNT(*) = 6"));
        String match = BenchSql.clusterMatchSql("CTX_DEMO", "CLUSTER_DOK", "CLUSTER_GRUPPE", text, "ID");
        check("Passt zum Index: DOCIDs in der Tabelle, Gruppen bekannt, Zeilen der Tabelle",
                match.contains("COUNT(DISTINCT d.docid)") && match.contains("t.\"ID\" = d.docid")
                && match.contains("d.clusterid > 0") && match.contains("FROM \"CTX_DEMO\".\"MELDUNG\")"));
        String groups = BenchSql.groupsSql(new BenchGroups.Source("CTX_DEMO", "CLUSTER_DOK", "CLUSTER_GRUPPE", 168, 168));
        check("Gruppen mit Zahl der Dokumente, dazu „Sonstiges“ (CLUSTERID ohne Gruppe)", groups.contains("UNION ALL")
                && groups.contains("NOT EXISTS (SELECT 1 FROM \"CTX_DEMO\".\"CLUSTER_GRUPPE\" g WHERE g.clusterid = d.clusterid)")
                && groups.contains("GROUP BY d.clusterid"));
    }

    // ------------------------------------------------------------------ Schemabaum

    private static ConnectionsView.CatalogLoader loader(final ConnectionManager mgr, final SqlRunner[] runner) {
        return (profileId, sql, callback) -> {
            OraSession s = mgr.getSession(profileId);
            if (s == null) {
                callback.failed("Nicht verbunden");
                return;
            }
            if (runner[0] == null || runner[0].getSession() != s) {
                runner[0] = new SqlRunner(s);
            }
            runner[0].query(sql, 20000, new SqlRunner.RowsCallback() {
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

    private static void testTree(File home) throws Exception {
        System.out.println("Schemabaum");
        final FakeDb db = new FakeDb();
        db.text = true;
        db.learn = true;
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "tree28.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final ConnectionsView[] view = new ConnectionsView[1];
        final SqlRunner[] runner = new SqlRunner[1];
        ui(() -> {
            view[0] = new ConnectionsView(store, mgr);
            view[0].setCatalogLoader(loader(mgr, runner));
            view[0].setSize(360, 800);
        });
        final OraSession session = mgr.open(demo, "x".toCharArray());
        check("Knoten „Oracle Text“ mit „Extraktions-Policies (2)“ am Ende", waitFor(
                () -> view[0].childLabels(id, "Oracle Text").equals(Arrays.asList("Text-Indizes (2)", "Präferenzen (2)",
                        "Section Groups (1)", "Stopplisten (1)", "Thesauri (1)", "Extraktions-Policies (2)")), 6000));
        ui(() -> {
            view[0].expand(id, "Oracle Text");
            view[0].expand(id, "Oracle Text", "Extraktions-Policies");
        });
        check("Policies beim Aufklappen, mit Zahl der Regeln und Stopp-Entitäten", waitFor(
                () -> view[0].childLabels(id, "Oracle Text", "Extraktions-Policies").equals(Arrays.asList("CD_ENTITAETEN_DE",
                        "CD_ENTITAETEN_EN")), 4000)
                && view[0].find(id, "Oracle Text", "Extraktions-Policies", "CD_ENTITAETEN_DE").getNote()
                        .equals("6 eigene Regeln · 1 Stopp-Entitäten")
                && view[0].find(id, "Oracle Text", "Extraktions-Policies", "CD_ENTITAETEN_DE").getType().equals(TextCatalog.EXTRACT_POLICY));
        if (runner[0] != null) {
            runner[0].shutdown();
        }
        mgr.close(session);
    }

    // ------------------------------------------------------------------ Objektansicht

    private static final class ObjHost implements ObjectView.Host {
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());

        @Override
        public void status(String text) { }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {profileId, title, sql});
        }
    }

    private static final class Rig {
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ConnectionProfile prof = profile("DEMO lokal", "demo");
        final OraSession session;
        final SqlRunner runner;

        Rig() throws Exception {
            db.text = true;
            db.learn = true;
            session = mgr.open(prof, "x".toCharArray());
            runner = new SqlRunner(session);
        }

        void close() {
            runner.shutdown();
            mgr.close(session);
        }
    }

    private static List<String> pills(ObjectView v) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < v.getPills().getPillCount(); i++) {
            out.add(v.getPills().getLabel(i));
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

    private static void testPolicyView() throws Exception {
        System.out.println("Objektansicht einer Extraktions-Policy");
        final Rig rig = new Rig();
        final ObjHost host = new ObjHost();
        final ObjectView[] v = new ObjectView[1];
        ui(() -> {
            v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, rig.prof.getId(), "DEMO", TextCatalog.EXTRACT_POLICY,
                    "CD_ENTITAETEN_DE"), rig.session, rig.runner, host);
            JFrame f = new JFrame();
            f.setContentPane((javax.swing.JPanel) wrap(v[0].getComponent()));
            f.setSize(1200, 800);
            f.setVisible(true);
        });
        check("Pillen Regeln, Stopp-Entitäten, Eigenschaften, Probe, Skript", pills(v[0]).equals(Arrays.asList("Regeln",
                "Stopp-Entitäten", "Eigenschaften", "Probe", "Skript")));
        check("Regeln: Nummer, Typ und Ausdruck", waitFor(() -> v[0].getCurrentResult() != null
                && v[0].getCurrentResult().getRowCount() == 2, 4000)
                && columns(v[0].getCurrentResult()).equals(Arrays.asList("Nr", "Typ", "Sprache", "Status", "Kommentar", "Regel"))
                && cell(v[0].getCurrentResult(), 0, 1).equals("koordinate"));
        ui(() -> v[0].select("Stopp-Entitäten"));
        check("Stopp-Entitäten: Kutter Mowe (in Umschrift)", waitFor(() -> v[0].getCurrentResult() != null
                && v[0].getCurrentResult().getRowCount() == 1, 4000) && cell(v[0].getCurrentResult(), 0, 0).equals("Kutter Mowe"));
        ui(() -> v[0].select("Probe"));
        final EntityView ev = v[0].getEntityView();
        check("Probe: deutscher Beispieltext, Umschrift an, Funde mit Text aus dem Original", ev != null && waitFor(
                () -> !ev.isBusy() && ev.getFound().size() == 3, 4000)
                && ev.getUmschriftBox().isSelected() && ev.getTextPane().getText().equals(EntityView.SAMPLE)
                && texts(ev).equals(Arrays.asList("Kutter Seeadler", "Fähre Uthlande", "13.12.2026"))
                && ev.getMarkedTexts().equals(Arrays.asList("Kutter Seeadler", "Fähre Uthlande", "13.12.2026"))
                && ev.getNote().startsWith("3 Entitäten in 2 Typen") && v[0].getCurrentInfo().startsWith("3 Entitäten"));
        check("… EXTRACT als autonomer Block mit dem umgeschriebenen Text", rig.db.executed.toString().contains("Die Fahre Uthlande"));
        ui(() -> ev.getUmschriftBox().setSelected(false));
        ui(() -> ev.extract());
        check("Ohne Umschrift fehlt „Fähre Uthlande“ (wie in Oracle)", waitFor(() -> !ev.isBusy() && ev.getFound().size() == 2, 4000)
                && texts(ev).equals(Arrays.asList("Kutter Seeadler", "13.12.2026")) && ev.getNote().endsWith("ohne Umschrift"));
        ui(() -> {
            ev.getUmschriftBox().setSelected(true);
            ev.getTypesField().setText("datum");
            ev.extract();
        });
        check("Typen grenzen ein (entity_type_list)", waitFor(() -> !ev.isBusy() && ev.getFound().size() == 1, 4000)
                && texts(ev).equals(Arrays.asList("13.12.2026")));
        ui(() -> {
            ev.getTypesField().setText("");
            ev.getTextPane().setText("Kutter Seeadler vor Helgoland");
            ev.extract();
        });
        check("Eigener Text: neu untersucht", waitFor(() -> !ev.isBusy() && ev.getFound().size() == 2, 4000)
                && texts(ev).equals(Arrays.asList("Kutter Seeadler", "Helgoland")));
        ui(() -> ev.getGrid().selectRow(1));
        check("Zeile gewählt: Sprung zur Fundstelle im Text", waitFor(() -> "Helgoland".equals(ev.getTextPane().getSelectedText()), 2000));

        ui(() -> v[0].select("Skript"));
        check("Skript: Policy mit Position, Regeln (q-Literal bei Hochkomma, Kommentar aus ERL_COMMENTS zurück), Stopp-Entität, COMPILE", waitFor(
                () -> !v[0].isCurrentLoading() && v[0].getCurrentEditor() != null
                && v[0].getCurrentEditor().getText().contains("ctx_entity.compile"), 4000)
                && v[0].getCurrentEditor().getText().contains("ctx_entity.create_extract_policy('CD_ENTITAETEN_DE', NULL, FALSE, FALSE);")
                && v[0].getCurrentEditor().getText().contains("ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 3,\n    q'[<rule><expression>([0-9]{1,2}#")
                && v[0].getCurrentEditor().getText().contains("<type>schiffsname</type><comments>Schiffsname nach Kürzel oder Schiffsart"
                        + "</comments></rule>'")
                && v[0].getCurrentEditor().getText().contains("ctx_entity.add_stop_entity('CD_ENTITAETEN_DE', 'Kutter Mowe', 'schiffsname',")
                && v[0].getCurrentEditor().getText().contains("ctx_entity.compile('CD_ENTITAETEN_DE');"));
        List<SqlStatement> st = SqlScriptSplitter.split(v[0].getCurrentEditor().getText());
        check("Skript zerfällt in einen PL/SQL-Block", st.size() == 1 && st.get(0).getKind() == SqlStatement.Kind.PLSQL);
        ui(() -> v[0].dispose());
        rig.close();
    }

    private static java.awt.Container wrap(javax.swing.JComponent c) {
        javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.BorderLayout());
        p.add(c);
        return p;
    }

    private static List<String> texts(EntityView ev) {
        List<String> out = new ArrayList<String>();
        for (Entities.Entity e : ev.getFound()) {
            out.add(e.getText());
        }
        return out;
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

    private static TextBench bench(final Rig rig, final Host host) throws Exception {
        final TextBench[] b = new TextBench[1];
        ui(() -> {
            b[0] = new TextBench(rig.prof.getId(), "DEMO", rig.runner, host);
            JFrame f = new JFrame();
            f.setContentPane(b[0]);
            f.setSize(1400, 900);
            f.setVisible(true);
            b[0].load();
        });
        waitFor(() -> b[0].isLoaded() && !b[0].isBusy() && b[0].getMeta() != null, 6000);
        return b[0];
    }

    private static void select(TextBench b, String index) throws Exception {
        ui(() -> b.selectIndex(index));
        waitFor(() -> !b.isBusy() && b.getMeta() != null && b.getIndex().getName().equals(index), 6000);
    }

    private static void search(TextBench b, String q) throws Exception {
        ui(() -> {
            b.getQueryField().setText(q);
            b.search();
        });
        waitFor(() -> !b.isBusy(), 6000);
    }

    private static void testBench() throws Exception {
        System.out.println("Werkbank: MELDUNG_IX");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        check("Policies des Benutzers gelesen; MELDUNG_IX und KLASSE_SVM_IX unter den Indizes", b.getPolicies().equals(
                Arrays.asList("CD_ENTITAETEN_DE", "CD_ENTITAETEN_EN")) && names(b).containsAll(Arrays.asList("MELDUNG_IX", "KLASSE_SVM_IX")));
        select(b, "MELDUNG_IX");
        ui(() -> {
            check("Anzeigespalte über den Fremdschlüssel: KATEGORIE.NAME statt des Kürzels TEIL (" + b.getMeta().getDisplay() + ")",
                    "KATEGORIE.NAME".equals(b.getMeta().getDisplay()) && b.getMeta().getDisplayCandidates().contains("TEIL")
                    && b.getMeta().getDisplayCandidates().contains("KATEGORIE.NAME")
                    && b.getShown().equals(Arrays.asList("ID", "KATEGORIE.NAME")));
            check("Clustering-Ergebnis erkannt: CLUSTER_DOK / CLUSTER_GRUPPE (" + b.getGroupSources() + ")",
                    b.getGroupSources().equals(Arrays.asList("CLUSTER_DOK / CLUSTER_GRUPPE")));
            check("Pillen für CONTAINS mit Entitäten, Kategorien, Gruppen (" + b.getDetailLabels() + ")",
                    b.getDetailLabels().subList(b.getDetailLabels().size() - 3, b.getDetailLabels().size())
                    .equals(Arrays.asList(TextBench.P_ENTITIES, TextBench.P_CATEGORIES, TextBench.P_GROUPS)));
        });
        search(b, "Seenot");
        check("Suche: Name der Kategorie als Spalte (Unterabfrage)", b.getGrid().getResult() != null
                && columns(b.getGrid().getResult()).subList(0, 3).equals(Arrays.asList("Score", "ID", "KATEGORIE.NAME"))
                && column(b.getGrid().getResult(), 2).equals(Arrays.asList("Seenot", "Seenot", "Seenot"))
                && rig.db.executed.toString().contains("AS \"KATEGORIE.NAME\""));
        ui(() -> b.toWorksheet());
        check("Als SQL: Verweis lesbar mit Alias kategorie_name", !host.scripts.isEmpty() && host.scripts.get(host.scripts.size() - 1)[2]
                .contains("(SELECT p.name FROM kategorie p WHERE p.id = t.kategorie_soll) AS kategorie_name"));

        // Entitäten
        ui(() -> b.selectDetail(TextBench.P_ENTITIES));
        final EntityView ev = b.getEntityView();
        check("Entitäten: Klartext über CTX_DOC.FILTER, Policy mit DE vorgewählt, Funde aus dem Original", waitFor(
                () -> !b.isBusy() && !ev.isBusy() && ev.getFound().size() == 2, 4000)
                && "CD_ENTITAETEN_DE".equals(ev.getPolicy()) && texts(ev).equals(Arrays.asList("Fähre Uthlande", "Cuxhaven"))
                && ev.getTextPane().getText().startsWith("Die Fähre Uthlande") && !ev.getTextPane().isEditable()
                && rig.db.executed.toString().contains("ctx_doc.filter(index_name => ?, textkey => ?, restab => l_out, plaintext => TRUE)"));
        ui(() -> b.selectHit(1));
        check("Anderer Treffer: neuer Text, neue Funde", waitFor(() -> !b.isBusy() && !ev.isBusy()
                && texts(ev).equals(Arrays.asList("Helgoland")), 4000));
        ui(() -> ev.getPolicyBox().setSelectedItem("CD_ENTITAETEN_EN"));
        check("Andere Policy: neu untersucht", waitFor(() -> !ev.isBusy() && "CD_ENTITAETEN_EN".equals(ev.getPolicy())
                && rig.db.executed.toString().contains("CD_ENTITAETEN_EN"), 4000));

        // Kategorien
        ui(() -> b.selectHit(0));
        ui(() -> b.selectDetail(TextBench.P_CATEGORIES));
        check("Kategorien: Modell (KLASSE_SVM_IX) vorgewählt, weil es wie MELDUNG auf KATEGORIE zeigt; passt: Seenot",
                waitFor(() -> !b.isBusy() && b.getCategoryGrid().getResult() != null, 4000)
                && "KLASSE_SVM_IX".equals(b.getCategoryRule())
                && columns(b.getCategoryGrid().getResult()).equals(Arrays.asList("Score", "KATEGORIE.NAME"))
                && column(b.getCategoryGrid().getResult(), 1).equals(Arrays.asList("Seenot"))
                && b.getCategoryNote().contains("1 Regel passt · am besten: Seenot"));
        ui(() -> b.selectCategoryRule("REGEL_IX"));
        check("Anderer Regel-Index: Regeltext als Spalte, nichts passt", waitFor(() -> !b.isBusy()
                && b.getCategoryNote().contains("Keine Regel passt"), 4000)
                && columns(b.getCategoryGrid().getResult()).equals(Arrays.asList("Score", "ID", "NAME", "REGEL")));

        // Gruppen
        ui(() -> b.selectDetail(TextBench.P_GROUPS));
        check("Gruppen: Blasen der Blattgruppen nach Größe, „Sonstiges“ zuletzt (" + b.getGroupCaptions() + ")",
                waitFor(() -> !b.isBusy() && b.getGroupCaptions().size() == 4, 4000)
                && b.getGroupCaptions().equals(Arrays.asList("Seenot", "Wetter", "Hafen", "Sonstiges"))
                && b.getGroupChart().getModel().getEntryCount() == 4
                && b.getGroupNote().startsWith("CLUSTER_DOK / CLUSTER_GRUPPE: 3 Blattgruppen (dazu 1 Obergruppe)"));
        check("Hinweis über der Blase: Dokumente, Güte, Obergruppe, Beschreibung", b.getGroupHint(0)
                .equals("Seenot: 3 Dokumente · Güte 0,81 · in „Notfall“ · SEENOT(0.42),KUTTER(0.25),MOEWE(0.1)")
                && b.getGroupHint(3).equals("Sonstiges: 1 Dokument ohne Gruppe (CLUSTERID -1)"));
        ui(() -> b.getGroupChart().finishAnimation());
        final Point[] c = new Point[1];
        ui(() -> c[0] = b.getGroupChart().getBubbleCenter(1));
        ui(() -> b.getGroupChart().simulateClickForTest(c[0].x, c[0].y));
        check("Klick auf „Wetter“: Trefferliste mit den Dokumenten der Gruppe nach SCORE", waitFor(() -> !b.isBusy()
                && "Wetter".equals(b.getGroupCaption()) && b.getHits() != null && b.getHits().size() == 2, 4000)
                && column(b.getGrid().getResult(), 1).equals(Arrays.asList("3", "4"))
                && column(b.getGrid().getResult(), 0).equals(Arrays.asList("0.77", "0.70"))
                && b.getStatusText().startsWith("Gruppe „Wetter“: 2 Dokumente nach SCORE · ")
                && b.getStatusText().endsWith(" · markiert: {sturm} OR {wind}")
                && TextBench.P_GROUPS.equals(b.getCurrentDetail()));
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        check("Vorschau markiert die Wörter der Gruppe", waitFor(() -> !b.isBusy() && b.getMarkCount() > 0, 4000)
                && b.getMarkedWords().contains("Sturm"));
        ui(() -> b.toWorksheet());
        check("Als SQL: die Gruppe mit JOIN auf die Dokumenttabelle", host.scripts.get(host.scripts.size() - 1)[2]
                .contains("JOIN cluster_dok d ON d.docid = t.id\n WHERE d.clusterid = 3"));
        ui(() -> b.showGroup("Sonstiges"));
        check("„Sonstiges“: Dokumente ohne Gruppe, Vorschau ohne Markierung", waitFor(() -> !b.isBusy() && b.getHits() != null
                && b.getHits().size() == 1 && "Sonstiges".equals(b.getGroupCaption()), 4000)
                && waitFor(() -> !b.isBusy() && b.getPreviewText().equals("Leuchtturm frisch gestrichen"), 4000));
        search(b, "Hafen");
        check("Neue Suche: wieder Suchergebnis statt Gruppe", b.getGroupCaption() == null && b.getHits() != null
                && b.getHits().size() == 1);

        select(b, "EDGES_TEXT_IX");
        ui(() -> check("Index ohne Clustering-Ergebnis und Fremdschlüssel: keine Pille „Gruppen“, Anzeigespalte wie bisher",
                !b.getDetailLabels().contains(TextBench.P_GROUPS) && "STREET_NAME".equals(b.getMeta().getDisplay())
                && b.getDetailLabels().contains(TextBench.P_ENTITIES)));
        rig.close();
    }

    private static List<String> names(TextBench b) {
        List<String> out = new ArrayList<String>();
        for (BenchIndex ix : b.getIndexes()) {
            out.add(ix.getName());
        }
        return out;
    }

    private static void testModel() throws Exception {
        System.out.println("Werkbank: Regel-Index mit Modell (KLASSE_SVM_IX)");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        select(b, "KLASSE_SVM_IX");
        ui(() -> check("Pille „Modell“ statt „Regel“; Anzeigespalte KATEGORIE.NAME (" + b.getDetailLabels() + ")",
                b.getDetailLabels().equals(Arrays.asList(TextBench.P_MODEL)) && "KATEGORIE.NAME".equals(b.getMeta().getDisplay())));
        search(b, "Sturm vor Cuxhaven");
        check("MATCHES: passende Kategorie mit Score", b.getHits() != null && b.getHits().size() == 1
                && column(b.getGrid().getResult(), 1).equals(Arrays.asList("Wetter")));
        check("Modell: Spalten der Zeile, leerer BLOB der Kategorie, Zeile des gelernten Modells, Merkmale", waitFor(() -> !b.isBusy()
                && b.getModelGrid().getResult() != null && b.getModelGrid().getResult().getRowCount() >= 5, 4000)
                && column(b.getModelGrid().getResult(), 0).subList(0, 4).equals(Arrays.asList("CAT_ID", "TYPE", "Modell (RULE)",
                        "Gelerntes Modell"))
                && cell(b.getModelGrid().getResult(), 2, 1).equals("leer – die Zeile steht nur für ihre Kategorie")
                && cell(b.getModelGrid().getResult(), 3, 1).equals("CAT_ID -1 · TYPE 1: 13.536 Bytes · binär, nicht lesbar")
                && column(b.getModelGrid().getResult(), 1).toString().contains("692 (DR$KLASSE_SVM_IX$I"));
        rig.close();
    }

    // ------------------------------------------------------------------ Schnipsel und Skripte

    private static void testSnippets() throws Exception {
        System.out.println("Schnipsel „Oracle Text“");
        List<Snippet> all = new SnippetStore(new File(System.getProperty("java.io.tmpdir"), "oradev-phase28-leer")).list();
        Map<String, Snippet> byName = new HashMap<String, Snippet>();
        for (Snippet s : all) {
            if ("Oracle Text".equals(s.getCategory())) {
                byName.put(s.getName(), s);
            }
        }
        List<String> want = Arrays.asList("Klassifikation: Regeln lernen (CTX_CLS.TRAIN)", "Klassifikation: Modell lernen (SVM, CTX_CLS.TRAIN)",
                "Kategorie eines Texts (MATCHES mit Modell)", "Clustering (CTX_CLS.CLUSTERING)", "Clustering-Gruppen als Baum",
                "Dokumente einer Clustering-Gruppe", "Extraktions-Policy anlegen (CTX_ENTITY)", "Entitäten eines Texts (CTX_ENTITY.EXTRACT)",
                "Extraktions-Policies des Schemas");
        check("Neun neue Schnipsel", byName.keySet().containsAll(want));
        String train = byName.get(want.get(0)).getText();
        check("TRAIN mit Position, Fallstrick PREF_NAME als Kommentar", train.contains("PREF_NAME")
                && train.contains("CTX_CLS.TRAIN('text_index', 'ID',") && !train.contains("=>"));
        String svm = byName.get(want.get(1)).getText();
        check("SVM: Tabelle (cat_id, type, rule BLOB), CTXRULE mit CLASSIFIER und NULL_FILTER", svm.contains("rule BLOB")
                && svm.contains("CLASSIFIER mein_svm") && svm.contains("NULL_FILTER"));
        String cl = byName.get(want.get(3)).getText();
        check("CLUSTERING mit Dezimalpunkt und Rückstellung, auch im Fehlerfall", cl.contains("NLS_NUMERIC_CHARACTERS = '.,'")
                && cl.contains("ORA-00936") && cl.indexOf("l_zeichen || '''';") != cl.lastIndexOf("l_zeichen || '''';"));
        String ent = byName.get(want.get(6)).getText();
        check("CTX_ENTITY: Umschrift und Englisch als Kommentar, COMPILE", ent.contains("Umschrift") && ent.contains("nur Englisch")
                && ent.contains("CTX_ENTITY.COMPILE('meine_policy');"));
        int queries = 0;
        int blocks = 0;
        for (String n : want) {
            List<SqlStatement> st = SqlScriptSplitter.split(byName.get(n).getText());
            boolean query = st.size() == 1 && st.get(0).getKind() == SqlStatement.Kind.QUERY;
            queries += query ? 1 : 0;
            for (SqlStatement s : st) {
                blocks += s.getKind() == SqlStatement.Kind.PLSQL ? 1 : 0;
            }
        }
        check("Vier Abfragen (laufen in Phase21Check gegen CTX_DEMO), sechs PL/SQL-Blöcke: " + queries + ", " + blocks,
                queries == 4 && blocks == 6);
    }

    private static void testScripts() throws Exception {
        System.out.println("CTX_DEMO: 81 mit Fremdschlüsseln");
        String s81 = new String(Files.readAllBytes(new File("db/ctx_demo/81_klassifikation.sql").toPath()), StandardCharsets.UTF_8);
        check("KLASSE_REGEL → KATEGORIE geprüft, KLASSE_SVM → KATEGORIE nur als Angabe (DISABLE NOVALIDATE, Modellzeile -1)",
                s81.contains("ALTER TABLE klasse_regel ADD CONSTRAINT klasse_regel_kategorie_fk FOREIGN KEY (kategorie_id) REFERENCES kategorie;")
                && s81.contains("ALTER TABLE klasse_svm ADD CONSTRAINT klasse_svm_kategorie_fk FOREIGN KEY (cat_id) REFERENCES kategorie\n"
                        + "  DISABLE NOVALIDATE;") && !s81.contains("IF l_ohne = 0 THEN") && !s81.contains("  RELY DISABLE"));
        List<SqlStatement> st = SqlScriptSplitter.split(s81);
        int alter = 0;
        for (SqlStatement x : st) {
            alter += x.getText().trim().startsWith("ALTER TABLE klasse_") ? 1 : 0;
        }
        check("81 zerfällt sauber (" + st.size() + " Anweisungen, zwei ALTER TABLE)", st.size() == 28 && alter == 2);
        String liesmich = new String(Files.readAllBytes(new File("db/ctx_demo/LIESMICH.md").toPath()), StandardCharsets.UTF_8);
        check("LIESMICH erklärt die Fremdschlüssel und die Modellzeile", liesmich.contains("Fremdschlüssel auf KATEGORIE (Phase 28)")
                && liesmich.contains("(`DISABLE NOVALIDATE`)"));
    }
}
