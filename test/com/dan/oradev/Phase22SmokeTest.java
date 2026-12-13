package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextHints;
import com.dan.oradev.text.bench.BenchData;
import com.dan.oradev.text.bench.BenchExample;
import com.dan.oradev.text.bench.BenchIndex;
import com.dan.oradev.text.bench.BenchQuery;
import com.dan.oradev.text.bench.BenchSql;
import com.dan.oradev.text.bench.QueryOps;
import com.dan.oradev.text.bench.TextBench;
import com.dan.oradev.text.bench.TextBenches;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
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
 * Smoke-Test für Phase 22, die Textsuche-Werkbank: SQL und Blöcke,
 * Zerlegen der Beispiele aus CTX_BEISPIEL, die Operator-Leiste, die
 * Werkbank mit Treffern, Score, Ausschnitt, Vorschau mit Fundstellen,
 * Wörtern, Erklärbaum, Vorschlägen, „Meinten Sie …“, Seiten, Anzeigespalte,
 * Verlauf, Beispielen, den schlanken Masken für CATSEARCH, MATCHES und JSON,
 * einem fremden Index und das Hauptfenster. Die Datenbank ist ein
 * Stellvertreter; gegen CTX_DEMO prüft {@link Phase22Check}.
 */
public final class Phase22SmokeTest {

    private static int passed;
    private static int failed;

    private Phase22SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test22").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        try {
            testSql();
            testExamples();
            testQueryOps();
            testBench();
            testMasks();
            testExampleRuns();
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
            } else {
                testMainWindow(home);
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.out.println(passed + " bestanden, " + (failed + 1) + " fehlgeschlagen (abgebrochen)");
            System.exit(2);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ SQL

    private static BenchIndex ix(String type, boolean json) {
        return new BenchIndex("DEMO", "IX", type, "DEMO", "TAB", "SPALTE", false, json);
    }

    private static void testSql() {
        System.out.println("SQL und Blöcke");
        check("Art der Suche aus dem Indextyp", BenchIndex.kindOf("CONTEXT", false) == BenchIndex.Kind.TEXT
                && BenchIndex.kindOf("CONTEXT_V2", false) == BenchIndex.Kind.TEXT && BenchIndex.kindOf("CTXCAT", false) == BenchIndex.Kind.CATALOG
                && BenchIndex.kindOf("CTXRULE", false) == BenchIndex.Kind.RULE && BenchIndex.kindOf("CONTEXT_V2", true) == BenchIndex.Kind.JSON);
        BenchIndex text = ix("CONTEXT", false);
        check("Beschriftung: eigener Index ohne Besitzer, fremder mit; SEARCH statt CONTEXT_V2",
                text.label("DEMO").equals("IX — CONTEXT · TAB (SPALTE)") && text.label("OGP").startsWith("DEMO.IX — ")
                && ix("CONTEXT_V2", false).typeLabel().equals("SEARCH") && ix("CONTEXT_V2", true).typeLabel().equals("SEARCH FOR JSON"));
        BenchSql.Prepared p = BenchSql.searchSql(text, BenchQuery.of("Sturm's"), Arrays.asList("ID", "NAME"), 200, 201);
        check("Suche mit CONTAINS: Abfrage als Bindewert, Score, Spalten, ROWID, Seite",
                p.getSql().startsWith("SELECT SCORE(1) AS \"Score\", t.\"ID\", t.\"NAME\", ROWIDTOCHAR(t.ROWID) AS RID__")
                && p.getSql().contains("FROM \"DEMO\".\"TAB\" t") && p.getSql().contains("CONTAINS(t.\"SPALTE\", ?, 1) > 0")
                && p.getSql().contains("ORDER BY SCORE(1) DESC, t.ROWID") && p.getSql().endsWith("OFFSET ? ROWS FETCH NEXT ? ROWS ONLY")
                && p.getBinds().equals(Arrays.<Object>asList("Sturm's", 200, 201)) && !p.getSql().contains("Sturm"));
        check("Ersatz zum Markieren bei INPATH/HASPATH: WITHIN mit dem letzten Element, dann nur die Wörter",
                BenchSql.markQueries("Sturm INPATH(/hafen/gefahren)").equals(Arrays.asList("Sturm WITHIN gefahren", "Sturm"))
                && BenchSql.markQueries("Steg INPATH(/hafen/liegeplaetze/liegeplatz[@art=\"gast\"])")
                    .equals(Arrays.asList("Steg WITHIN liegeplatz", "Steg"))
                && BenchSql.markQueries("(Sturm OR Flut) INPATH(//gefahren) AND HASPATH(/hafen/tankstelle)")
                    .equals(Arrays.asList("(Sturm OR Flut) WITHIN gefahren", "(Sturm OR Flut)"))
                && BenchSql.markQueries("Lotse INPATH(/hafen/@name)").equals(Arrays.asList("Lotse"))
                && BenchSql.markQueries("HASPATH(/hafen/tankstelle)").isEmpty()
                && BenchSql.markQueries("Sturm WITHIN titel").isEmpty()
                && BenchSql.markQueries("Sturm AND Flut").isEmpty());
        check("Kurze Fehlermeldung: bei ORA-20000 die DRG-Zeile",
                BenchData.brief("ORA-20000: Oracle Text-Fehler:\nDRG-10849: Partitionsname fehlt\nORA-06512: in \"CTXSYS.DRUE\", Zeile 192")
                    .equals("ORA-20000: DRG-10849: Partitionsname fehlt")
                && BenchData.brief("ORA-00942: Tabelle oder View nicht vorhanden\nORA-06512: in Zeile 4").equals("ORA-00942: Tabelle oder View nicht vorhanden")
                && BenchData.brief("DRG-10599: Spalte ist nicht indiziert").equals("DRG-10599: Spalte ist nicht indiziert"));
        check("Lokal partitioniert: COUNT_HITS, BROWSE_WORDS und EXPLAIN nehmen eine Partition; Partitionen in ihrer Reihenfolge",
                BenchSql.countHitsCall().contains("part_name => ?") && BenchSql.browseCall().contains("ctx_query.browse_around, ?)")
                && BenchSql.explainCall("CTX_ERKLAERUNG").contains("part_name => ?")
                && BenchSql.partitionsSql(ix("CONTEXT", false)).getSql().contains("ORDER BY partition_position")
                && BenchSql.hitPartitionSql(ix("CONTEXT", false), "AAA").getBinds().size() == 3);
        BenchSql.Prepared cat = BenchSql.searchSql(ix("CTXCAT", false), new BenchQuery("Sturm", "gebiet = 'Elbe'", null),
                Arrays.asList("ID"), 0, 10);
        BenchSql.Prepared cat0 = BenchSql.searchSql(ix("CTXCAT", false), BenchQuery.of("Sturm"), Arrays.asList("ID"), 0, 10);
        check("CATSEARCH ohne Score; Suche als Bindewert, Bedingung als Literal, ohne Bedingung NULL",
                cat.getSql().contains("CATSEARCH(t.\"SPALTE\", ?, 'gebiet = ''Elbe''') > 0") && !cat.getSql().contains("SCORE")
                && cat.getBinds().get(0).equals("Sturm") && cat.getBinds().size() == 3
                && cat0.getSql().contains("CATSEARCH(t.\"SPALTE\", ?, NULL) > 0") && cat0.getBinds().size() == 3);
        BenchSql.Prepared rule = BenchSql.searchSql(ix("CTXRULE", false), BenchQuery.of("Sturm"), Arrays.asList("ID"), 0, 10);
        BenchSql.Prepared json = BenchSql.searchSql(ix("CONTEXT_V2", true), new BenchQuery("O'Hara", null, "$.name"),
                Arrays.asList("ID"), 0, 10);
        check("MATCHES mit MATCH_SCORE; JSON_TEXTCONTAINS mit Pfad und Suche als Literal",
                rule.getSql().startsWith("SELECT MATCH_SCORE(1) AS \"Score\"") && rule.getSql().contains("MATCHES(t.\"SPALTE\", ?, 1) > 0")
                && json.getSql().contains("JSON_TEXTCONTAINS(t.\"SPALTE\", '$.name', 'O''Hara')") && !json.getSql().contains("SCORE")
                && json.getBinds().size() == 2);
        check("Zählen ohne Label: CONTAINS(spalte, ?) > 0",
                BenchSql.countSql(text, BenchQuery.of("x")).getSql().equals("SELECT COUNT(*) FROM \"DEMO\".\"TAB\" t WHERE CONTAINS(t.\"SPALTE\", ?) > 0"));
        String ws = BenchSql.worksheetSql(text, BenchQuery.of("Leuchtturm AND {Nord-Ostsee}"), Arrays.asList("ID"), "DEMO");
        check("Fürs Worksheet: lesbares SELECT mit Literal, kleine Namen, eigenes Schema ohne Besitzer",
                ws.contains("SELECT SCORE(1) AS punkte, t.id, t.spalte\n  FROM tab t\n WHERE CONTAINS(t.spalte, 'Leuchtturm AND {Nord-Ostsee}', 1) > 0")
                && ws.endsWith("ORDER BY punkte DESC;\n") && TextHints.check(ws) == null);
        boolean refused = false;
        try {
            BenchSql.explainCall("X; DROP TABLE Y");
        } catch (IllegalArgumentException ex) {
            refused = true;
        }
        String ex = BenchSql.explainCall("CTX_ERKLAERUNG");
        check("EXPLAIN: autonomer Block, teilt sich die Tabelle (sharelevel 1), löscht die eigenen Zeilen; schräge Namen abgelehnt",
                refused && ex.contains("PRAGMA AUTONOMOUS_TRANSACTION") && ex.contains("sharelevel => 1")
                && ex.contains("DELETE FROM \"CTX_ERKLAERUNG\" WHERE explain_id = :1") && ex.trim().endsWith("COMMIT;\nEND;")
                && BenchSql.validTableName("CTX_ERKLAERUNG") && !BenchSql.validTableName("ctx erklaerung"));
        boolean autonomous = true;
        for (String call : new String[] {BenchSql.countHitsCall(), BenchSql.snippetsCall(), BenchSql.markupCall(), BenchSql.tokensCall(),
            BenchSql.browseCall()}) {
            autonomous &= call.startsWith("DECLARE\n  PRAGMA AUTONOMOUS_TRANSACTION;") && call.contains("  COMMIT;\nEND;");
        }
        check("Alle CTX-Aufrufe als autonome Blöcke mit COMMIT; MARKUP mit CHR(1)/CHR(2), Schlüssel ROWID", autonomous
                && BenchSql.markupCall().contains("starttag => CHR(1), endtag => CHR(2)") && BenchSql.markupCall().contains("set_key_type('ROWID')"));
        check("Skript für die Erklär-Tabelle mit allen nötigen Spalten", BenchSql.explainTableScript("CTX_ERKLAERUNG")
                .contains("CREATE TABLE ctx_erklaerung (") && BenchSql.EXPLAIN_COLUMNS.size() == 8);
        String sim = BenchSql.similarSql("DEMO", Arrays.asList("DR$IX$I"), "Leuchturm", 10);
        check("„Meinten Sie“: Jaro-Winkler ab 85 auf der Wörtertabelle, ohne das Wort selbst",
                sim.contains("UTL_MATCH.JARO_WINKLER_SIMILARITY(token_text, 'LEUCHTURM')") && sim.contains(">= 85")
                && sim.contains("token_text <> 'LEUCHTURM'") && sim.contains("\"DEMO\".\"DR$IX$I\""));
        check("Synonyme aus {A}|{B}", BenchData.synonyms("{LEUCHTTURM}|{LEUCHTFEUER}").equals(Arrays.asList("LEUCHTTURM", "LEUCHTFEUER"))
                && BenchData.synonyms(null).isEmpty());
        check("Hinweis zur Abfragezeichenkette ohne SQL drumherum", TextHints.checkQuery("Nord-Ostsee-Kanal") != null
                && TextHints.checkQuery("Nord-Ostsee-Kanal").contains("{Nord-Ostsee-Kanal}") && TextHints.checkQuery("{Nord-Ostsee}") == null
                && TextHints.checkQuery("Sturm - Orkan") == null);
    }

    // ------------------------------------------------------------------ Beispiele zerlegen

    private static void testExamples() {
        System.out.println("Beispiele zerlegen");
        BenchExample.Parsed p = BenchExample.parse("SELECT id, name FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0");
        check("CONTAINS: Abfragetext heraus", p != null && p.getKind() == BenchIndex.Kind.TEXT && p.getQuery().getText().equals("Leuchtturm"));
        p = BenchExample.parse("SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, 'O''Brien AND $fahren', 1) > 0 ORDER BY SCORE(1) DESC");
        check("Mit Label, ORDER BY und verdoppeltem Hochkomma", p != null && p.getQuery().getText().equals("O'Brien AND $fahren"));
        p = BenchExample.parse("SELECT f.id, f.text FROM funkspruch f WHERE CONTAINS(f.text, 'Lotse') > 0");
        check("Tabelle mit Alias", p != null && p.getQuery().getText().equals("Lotse"));
        p = BenchExample.parse("SELECT id, ausgabe, windstaerke, text FROM seewetter WHERE CATSEARCH(text, 'See', 'windstaerke >= 7 order by ausgabe desc') > 0");
        check("CATSEARCH: „order by“ in der Bedingung bleibt in der Zeichenkette", p != null && p.getKind() == BenchIndex.Kind.CATALOG
                && p.getQuery().getText().equals("See") && "windstaerke >= 7 order by ausgabe desc".equals(p.getQuery().getCondition()));
        p = BenchExample.parse("SELECT id FROM seewetter WHERE CATSEARCH(text, 'Sturm', NULL) > 0");
        BenchExample.Parsed m = BenchExample.parse("SELECT id, name FROM warnregel WHERE MATCHES(regel, 'Nordwest 8 bis 9, Sturm') > 0");
        BenchExample.Parsed j = BenchExample.parse("SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.heimathafen', 'Husum')");
        check("CATSEARCH ohne Bedingung, MATCHES, JSON_TEXTCONTAINS mit Pfad", p != null && p.getQuery().getCondition() == null
                && m != null && m.getKind() == BenchIndex.Kind.RULE && m.getQuery().getText().equals("Nordwest 8 bis 9, Sturm")
                && j != null && j.getKind() == BenchIndex.Kind.JSON && j.getQuery().getText().equals("Husum")
                && j.getQuery().getPath().equals("$.heimathafen"));
        p = BenchExample.parse("SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, '<query><textquery grammar=\"CONTEXT\"><progression><seq>Seehund</seq></progression></textquery></query>', 1) > 0 ORDER BY SCORE(1) DESC");
        check("Abfrage-Vorlage (XML) als Abfragetext", p != null && p.getQuery().getText().startsWith("<query><textquery"));
        String[] notPure = {
            "SELECT id, gesendet, text FROM funkspruch WHERE CONTAINS(text, 'Lotse') > 0 AND gesendet >= DATE '2025-01-01'",
            "SELECT f.id FROM funkspruch f WHERE f.id > 100 AND NOT EXISTS (SELECT 1 FROM funkspruch g WHERE CONTAINS(g.text, 'x') > 0)",
            "SELECT ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') FROM dual WHERE ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') = (SELECT COUNT(*) FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut') > 0)",
            "SELECT a.id FROM ort a, sage b WHERE CONTAINS(a.beschreibung, 'x') > 0",
            "SELECT idx_name FROM ctx_user_indexes",
            "SELECT COUNT(*) FROM ort WHERE CONTAINS(beschreibung, 'x') > 0 GROUP BY art",
            "SELECT id FROM ort WHERE CONTAINS(beschreibung, UPPER('x')) > 0",
            "SELECT id FROM ort WHERE CONTAINS(beschreibung, 'x') = 0"};
        boolean none = true;
        for (String s : notPure) {
            none &= BenchExample.parse(s) == null;
        }
        check("Zusätzliche Bedingungen, Unterabfragen, zwei Tabellen, GROUP BY, Funktionen: nur als SQL", none);
        BenchExample e = new BenchExample(7, 2, "Thema", "Titel", "ORT_TEXT_IX", "SELECT id FROM ort WHERE CONTAINS(beschreibung, 'x') > 0",
                8, 14, true, "");
        e.record(9);
        boolean ok = e.getState() == BenchExample.State.OK && e.expected().equals("8–14");
        e.record(3);
        ok &= e.getState() == BenchExample.State.WRONG;
        BenchExample n = new BenchExample(8, 2, "Thema", "ABOUT", "ORT_TEXT_IX", "SELECT id FROM ort WHERE CONTAINS(beschreibung, 'x') > 0",
                2, 2, false, "");
        n.fail("DRG-10599");
        BenchExample s = new BenchExample(9, 2, "Thema", "SQL", null, "SELECT 1 FROM dual", null, null, true, "");
        check("Erwartung, Treffer, daneben; nicht Pflicht: übersprungen; ohne Index nur SQL", ok && n.getState() == BenchExample.State.SKIPPED
                && s.getParsed() == null && s.expected().isEmpty() && new BenchExample(1, 1, "t", "t", "IX", "SELECT 1 FROM dual", 0, null, true, "")
                .expected().equals("ab 0"));
    }

    // ------------------------------------------------------------------ Operator-Leiste

    private static void testQueryOps() {
        System.out.println("Operator-Leiste");
        check("UND zwischen zwei Wörtern, ohne doppelte Leerzeichen", QueryOps.operator("Sturm", 5, 5, "AND").getText().equals("Sturm AND ")
                && QueryOps.operator("Sturm Flut", 6, 6, "OR").getText().equals("Sturm OR Flut"));
        check("{ } umschließt das Wort mit Bindestrichen an der Schreibmarke", QueryOps.wrap("Nord-Ostsee-Kanal", 7, 7, "{", "}").getText()
                .equals("{Nord-Ostsee-Kanal}"));
        check("$, !, %, FUZZY am Wort; Schreibmarke dahinter", QueryOps.wrap("fahren", 6, 6, "$", "").getText().equals("$fahren")
                && QueryOps.wrap("Meier und", 2, 2, "!", "").getText().equals("!Meier und")
                && QueryOps.wrap("Leucht", 6, 6, "", "%").getText().equals("Leucht%")
                && QueryOps.wrap("Leuchturm", 0, 9, "FUZZY(", ")").toString().equals("FUZZY(Leuchturm)|"));
        check("NEAR macht aus der Auswahl eine Wortliste; ohne Auswahl ein Gerüst",
                QueryOps.near("Deich Sturmflut", 0, 15).getText().equals("NEAR((Deich, Sturmflut), 5)")
                && QueryOps.near("", 0, 0).toString().equals("NEAR((|, ), 5)"));
        check("WITHIN hinter das Wort, mehrere Wörter in Klammern", QueryOps.within("Leuchtturm", 3, 3, "titel").getText()
                .equals("Leuchtturm WITHIN titel") && QueryOps.within("rotes Feuer", 0, 11, "kennung").getText().equals("(rotes Feuer) WITHIN kennung"));
        check("SYN mit Thesaurus, SQE an der Schreibmarke", QueryOps.thesaurus("Leuchtturm", 0, 0, "SYN", "KUESTE").getText()
                .equals("SYN(Leuchtturm, KUESTE)") && QueryOps.insert("Sturm AND", 9, 9, "SQE(SQE_STURM)").getText().equals("Sturm AND SQE(SQE_STURM)"));
        check("Letztes Wort vor der Schreibmarke ersetzen (Vorschlag übernehmen)", QueryOps.lastWord("Sturm AND Leuch", 15).equals("Leuch")
                && QueryOps.replaceLastWord("Sturm AND Leuch", 15, "LEUCHTTURM").getText().equals("Sturm AND LEUCHTTURM")
                && QueryOps.replaceLastWord("", 0, "X").getText().equals("X"));
    }

    // ------------------------------------------------------------------ Werkbank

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

    private static final class Rig {
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ConnectionProfile prof = profile("DEMO lokal", "demo");
        final OraSession session;
        final SqlRunner runner;

        Rig() throws Exception {
            db.text = true;
            session = mgr.open(prof, "x".toCharArray());
            runner = new SqlRunner(session);
        }

        void close() {
            runner.shutdown();
            mgr.close(session);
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

    private static void search(TextBench b, String q) throws Exception {
        ui(() -> {
            b.getQueryField().setText(q);
            b.search();
        });
        waitFor(() -> !b.isBusy(), 6000);
    }

    private static List<String> columns(ResultCursor c) {
        List<String> out = new ArrayList<String>();
        for (ResultCursor.Column col : c.getColumns()) {
            out.add(col.getName());
        }
        return out;
    }

    private static String cell(ResultCursor c, int r, int col) {
        return c.getRow(r)[col].getText();
    }

    private static void testBench() throws Exception {
        System.out.println("Werkbank");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        ui(() -> {
            check("Text-Indizes des Schemas, der erste gewählt; Rahmen gelesen: Schlüssel EDGE_ID, Anzeigespalte STREET_NAME ("
                    + b.getIndexes().size() + ", " + b.getIndex() + ", " + b.getMeta().getKeys() + ", " + b.getMeta().getDisplay() + ", "
                    + b.getShown() + ")",
                    b.getIndexes().size() == 5 && b.getIndex().getName().equals("EDGES_TEXT_IX")
                    && b.getMeta().getKeys().equals(Arrays.asList("EDGE_ID")) && "STREET_NAME".equals(b.getMeta().getDisplay())
                    && b.getShown().equals(Arrays.asList("EDGE_ID", "STREET_NAME")));
            // seit Phase 28 dazu „Kategorien“, weil die Werkbank einen CTXRULE-Index kennt (REGEL_IX)
            check("Pillen für CONTAINS: Vorschau, Facetten (SDATA vorhanden), Wörter, Erklären, Vorschläge, Kategorien; Operator-Leiste sichtbar",
                    b.getDetailLabels().equals(Arrays.asList(TextBench.P_PREVIEW, TextBench.P_FACETS, TextBench.P_TOKENS,
                            TextBench.P_EXPLAIN, TextBench.P_SUGGEST, TextBench.P_CATEGORIES))
                    && b.getOperatorBar().isVisible());
            check("WITHIN mit den Abschnitten des Index, Thesaurus mit SYN/BT/NT/RT, gespeicherte Abfragen",
                    b.getWithinBox().getItemCount() == 3 && "STRASSE".equals(b.getWithinBox().getItemAt(1))
                    && b.getThesaurusBox().getItemCount() == 5 && "SYN · KUESTE".equals(b.getThesaurusBox().getItemAt(1))
                    && b.getSqeBox().getItemCount() == 2);
            check("Beispiele aus CTX_BEISPIEL mit Themen als Überschrift", b.getExamples().size() == 9
                    && b.getExampleList().getModel().getSize() == 9 + 6 && b.getSideInfo().startsWith("9 Beispiele, 7 in der Werkbank"));
        });
        final int before = rig.db.executed.size();
        search(b, "Strandallee");
        check("Suche: drei Treffer mit Score, Schlüssel, Anzeigespalte, Ausschnitt und (seit Phase 23) der Geometrie",
                waitFor(() -> b.getGrid().getResult() != null
                && b.getGrid().getResult().getRowCount() == 3 && cell(b.getGrid().getResult(), 0, 3).contains("«Strandallee»"), 4000)
                && columns(b.getGrid().getResult()).equals(Arrays.asList("Score", "EDGE_ID", "STREET_NAME", "Ausschnitt", "GEOMETRY"))
                && cell(b.getGrid().getResult(), 0, 0).equals("100") && b.getHitCount() == 3
                && b.getStatusText().startsWith("3 Treffer"));
        String sql = String.join("\n", rig.db.executed.subList(before, rig.db.executed.size()));
        check("Abfrage als Bindewert, nicht im SQL; Ausschnitte über einen autonomen Block", sql.contains("CONTAINS(t.\"STREET_NAME\", ?, 1) > 0")
                && !sql.contains("'Strandallee'") && rig.db.binds.toString().contains("String:Strandallee") && sql.contains("ctx_doc.snippet")
                && sql.contains("PRAGMA AUTONOMOUS_TRANSACTION"));
        check("Vorschau des ersten Treffers: ganzer Text, Fundstelle markiert", waitFor(() -> b.getMarkCount() == 1, 4000)
                && b.getPreviewText().startsWith("Abschnitt 1: Strandallee") && b.getMarkedWords().equals(Arrays.asList("Strandallee")));
        ui(() -> b.selectHit(2));
        check("Anderer Treffer: neue Vorschau", waitFor(() -> b.getPreviewText().startsWith("Abschnitt 3:"), 4000));
        ui(() -> b.nextMark());
        check("Sprung zur Fundstelle (eine von einer)", b.getCurrentMark() == 0);
        ui(() -> b.selectDetail(TextBench.P_TOKENS));
        check("Wörter des Dokuments über CTX_DOC.TOKENS", waitFor(() -> b.getTokensGrid().getResult() != null
                && b.getTokensGrid().getResult().getRowCount() == 1, 4000)
                && cell(b.getTokensGrid().getResult(), 0, 1).equals("STRANDALLEE") && cell(b.getTokensGrid().getResult(), 0, 2).equals("1"));
        ui(() -> b.selectDetail(TextBench.P_EXPLAIN));
        check("Erklären: Baum aus der Erklär-Tabelle", waitFor(() -> b.getExplainCanvas().getModel() != null
                && b.getExplainCanvas().getModel().getNodes().size() == 2, 4000)
                && b.getExplainCanvas().getModel().getRoot().getOperation().equals("OR")
                && b.getExplainCanvas().getModel().getNodes().get(1).getObjectName().equals("STRANDALLEE")
                && b.getExplainInfo().contains("CTX_ERKLAERUNG") && !b.getExplainCreateButton().isVisible());
        rig.db.explainTable = false;
        ui(() -> b.explain());
        check("Ohne Erklär-Tabelle: Hinweis und Knopf zum Anlegen", waitFor(() -> b.getExplainCreateButton().isVisible(), 4000)
                && b.getExplainInfo().contains("gibt es im eigenen Schema nicht") && b.getExplainCanvas().getModel() == null);
        ui(() -> b.getExplainCreateButton().doClick());
        check("Das Skript zum Anlegen landet im Worksheet, nichts wird angelegt", host.scripts.size() == 1
                && host.scripts.get(0)[2].contains("CREATE TABLE ctx_erklaerung") && !rig.db.executed.toString().contains("CREATE TABLE"));
        ui(() -> {
            b.getExplainTableField().setText("x y");
            b.explain();
        });
        check("Schräger Tabellenname: abgelehnt, ohne Datenbank", waitFor(() -> b.getExplainInfo().contains("kein einfacher Tabellenname"), 4000));
        rig.db.explainTable = true;
        ui(() -> b.getExplainTableField().setText("CTX_ERKLAERUNG"));
        ui(() -> {
            b.getQueryField().setCaretPosition(b.getQueryField().getText().length());
            b.selectDetail(TextBench.P_SUGGEST);
        });
        check("Vorschläge: Wortanfang aus dem Index und Nachbarn aus BROWSE_WORDS", waitFor(() -> b.getSuggestGrid().getResult() != null
                && b.getSuggestGrid().getResult().getRowCount() == 4, 4000)
                && cell(b.getSuggestGrid().getResult(), 0, 0).equals("beginnt so") && cell(b.getSuggestGrid().getResult(), 0, 1).equals("STRANDALLEE")
                && cell(b.getSuggestGrid().getResult(), 1, 0).equals("Nachbar"));
        ui(() -> b.takeSuggestion(3));
        check("Doppelklick auf einen Vorschlag ersetzt das Wort", b.getQueryField().getText().equals("STRANDWEG"));
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));

        search(b, "Hafen");
        check("Keine Treffer: „Meinten Sie …“ mit ähnlichem Wort, Pille Vorschläge", waitFor(() -> b.getStatusText()
                .equals("Keine Treffer – Meinten Sie: HAFENSTRASSE?"), 4000) && b.getGrid().getResult().getRowCount() == 0
                && b.getDetailPills().getSelected() == b.getDetailLabels().indexOf(TextBench.P_SUGGEST) && cell(b.getSuggestGrid().getResult(), 0, 0).equals("ähnlich"));
        ui(() -> b.getQueryField().setText("Nord-Ostsee"));
        check("Bindestrich-Hinweis schon beim Tippen", b.getHint().contains("{Nord-Ostsee}"));
        ui(() -> b.getQueryField().setText("{Nord-Ostsee}"));
        check("… und weg, sobald das Wort in Klammern steht", b.getHint().isEmpty());
        ui(() -> {
            b.getQueryField().setText("Strand");
            b.getQueryField().setCaretPosition(6);
            b.applyOperator("%");
            b.applyOperator("AND");
            b.getQueryField().setText(b.getQueryField().getText() + "Weg");
            b.getQueryField().setCaretPosition(b.getQueryField().getText().length());
            b.getWithinBox().setSelectedIndex(1);
        });
        check("Operator-Leiste und WITHIN-Auswahl schreiben ins Abfragefeld", b.getQueryField().getText().equals("Strand% AND Weg WITHIN STRASSE")
                && b.getWithinBox().getSelectedIndex() == 0);

        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        search(b, "Strandallee INPATH(/abschnitt/strasse)");
        check("INPATH: CTX_DOC markiert nichts – Ausschnitt und Vorschau mit WITHIN und dem letzten Pfadelement",
                waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 3
                && cell(b.getGrid().getResult(), 0, 3).contains("«Strandallee»"), 4000)
                && waitFor(() -> b.getMarkCount() == 1 && !b.isBusy(), 4000)
                && b.getMarkInfo().contains("markiert mit „Strandallee WITHIN strasse“"));
        search(b, "Strandallee");
        check("… ohne Pfad wieder ohne Hinweis", waitFor(() -> b.getMarkCount() == 1 && !b.isBusy(), 4000)
                && !b.getMarkInfo().contains("markiert mit"));

        final int beforePart = rig.db.executed.size();
        ui(() -> b.selectIndex("FUNK_IX"));
        waitFor(() -> !b.isBusy() && b.getMeta() != null && b.getIndex().getName().equals("FUNK_IX"), 4000);
        search(b, "Seenot");
        ui(() -> {
            b.selectHit(1);
            b.selectDetail(TextBench.P_EXPLAIN);
        });
        check("Lokal partitioniert: Erklären mit der Partition des gewählten Treffers (" + b.getExplainInfo() + ")",
                waitFor(() -> !b.isBusy() && b.getExplainInfo().endsWith("· Partition P2025"), 4000)
                && rig.db.executed.subList(beforePart, rig.db.executed.size()).toString().contains("part_name => ?"));
        ui(() -> b.selectDetail(TextBench.P_PREVIEW));
        ui(() -> b.selectIndex("EDGES_TEXT_IX"));
        waitFor(() -> !b.isBusy() && b.getMeta() != null && b.getIndex().getName().equals("EDGES_TEXT_IX"), 4000);

        search(b, "alle");
        check("Viele Treffer: eine Seite von 200, Zahl über COUNT_HITS, Knopf für weitere", waitFor(() -> b.getHitCount() == 450, 4000)
                && b.getGrid().getResult().getRowCount() == 200 && b.getMoreButton().isVisible()
                && b.getStatusText().startsWith("200 geladen von 450 Treffern (COUNT_HITS)"));
        ui(() -> b.more());
        waitFor(() -> !b.isBusy(), 4000);
        ui(() -> b.more());
        check("Weitere Seiten bis zum Ende", waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 450
                && !b.getMoreButton().isVisible(), 6000) && b.getHits().getRowids().size() == 450
                && cell(b.getGrid().getResult(), 449, 1).equals("1450"));
        ui(() -> b.setDisplay("LENGTH_METERS"));
        check("Andere Anzeigespalte: sucht neu, Zahl rechtsbündig", waitFor(() -> !b.isBusy() && b.getGrid().getResult() != null
                && columns(b.getGrid().getResult()).contains("LENGTH_METERS"), 4000)
                && b.getGrid().getResult().getColumns().get(2).getTypeName().equals("NUMBER"));
        ui(() -> b.toWorksheet());
        check("Als SQL ins Worksheet: lesbares SELECT mit Literal", host.scripts.size() == 2
                && host.scripts.get(1)[2].contains("CONTAINS(t.street_name, 'alle', 1) > 0") && host.scripts.get(1)[2].contains("FROM network_edges t")
                && host.scripts.get(1)[1].equals("Textsuche EDGES_TEXT_IX"));
        search(b, "ABOUT(storm)");
        check("Fehler der Datenbank steht in der Statuszeile", waitFor(() -> b.getStatusText().startsWith("DRG-10599"), 4000)
                && b.getGrid().getResult() == null);
        String key = "werkbank.verlauf." + rig.prof.getId() + ".DEMO.EDGES_TEXT_IX";
        check("Verlauf: jüngste zuerst, gemerkt in den Einstellungen", b.getHistory().size() >= 3
                && b.getHistory().get(0).startsWith("alle") && host.settings.containsKey(key) && host.settings.get(key).contains("Strandallee"));
        final TextBench again = bench(rig, host);
        check("Neue Werkbank: Verlauf wieder da", again.getHistory().equals(b.getHistory()));

        ui(() -> b.open("OGP", "FREMD_IX"));
        check("Fremder Index: nachgeschlagen, in die Auswahl aufgenommen und gewählt", waitFor(() -> b.getIndex() != null
                && b.getIndex().qualified().equals("OGP.FREMD_IX") && b.getMeta() != null, 4000) && b.getIndexes().size() == 6
                && b.getWithinBox().getItemCount() == 1);
        search(b, "Leuchtturm");
        check("… und durchsucht", waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 1, 4000)
                && columns(b.getGrid().getResult()).equals(Arrays.asList("Score", "ID", "TITEL", "Ausschnitt")));
        check("Die Werkbank hat nur gelesen: keine offene Transaktion", !rig.runner.hasOpenTransaction());
        rig.close();
    }

    // ------------------------------------------------------------------ Masken

    private static void testMasks() throws Exception {
        System.out.println("Masken für CATSEARCH, MATCHES, JSON");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        ui(() -> b.selectIndex("WETTER_CAT_IX"));
        waitFor(() -> b.getMeta() != null && !b.isBusy(), 4000);
        ui(() -> check("CTXCAT: Feld für die Bedingung, keine Operator-Leiste, Pillen Vorschau und Vorschläge",
                b.getConditionField().getParent().isVisible() && !b.getOperatorBar().isVisible()
                && b.getDetailLabels().equals(Arrays.asList(TextBench.P_PREVIEW, TextBench.P_SUGGEST))));
        ui(() -> b.getConditionField().setText("gebiet = 'Elbe'"));
        search(b, "Sturm");
        check("CATSEARCH mit Bedingung: zwei Treffer, ohne Score und Ausschnitt", waitFor(() -> b.getGrid().getResult() != null
                && b.getGrid().getResult().getRowCount() == 2, 4000)
                && columns(b.getGrid().getResult()).equals(Arrays.asList("ID", "GEBIET")) && String.join("\n", rig.db.executed).contains("CATSEARCH(t.\"TEXT\", ?, 'gebiet = ''Elbe''') > 0"));
        check("Vorschau: Text der Spalte, Wort der Suche markiert", waitFor(() -> b.getPreviewText().equals("Sturm aus Nordwest, Böen 9")
                && b.getMarkCount() == 1, 4000));
        ui(() -> b.selectIndex("REGEL_IX"));
        waitFor(() -> b.getMeta() != null && !b.isBusy(), 4000);
        search(b, "Nordwest 8, Sturm");
        check("CTXRULE: Regeln zum Text mit MATCH_SCORE; Pille Regel zeigt die Regel", waitFor(() -> b.getGrid().getResult() != null
                && b.getGrid().getResult().getRowCount() == 1 && b.getPreviewText().equals("Sturm"), 4000)
                && b.getDetailLabels().equals(Arrays.asList(TextBench.P_RULE))
                && columns(b.getGrid().getResult()).equals(Arrays.asList("Score", "ID", "NAME")) && b.getMarkCount() == 0);
        ui(() -> b.selectIndex("SCHIFF_JSON_IX"));
        waitFor(() -> b.getMeta() != null && !b.isBusy(), 4000);
        ui(() -> b.getPathField().setText("$.heimathafen"));
        final int before = rig.db.executed.size();
        search(b, "Husum");
        check("JSON: Pfad und Suche, zwei Schiffe; Dokument eingerückt, Husum markiert", waitFor(() -> b.getGrid().getResult() != null
                && b.getGrid().getResult().getRowCount() == 2 && b.getMarkCount() == 1, 4000)
                && b.getPreviewText().contains("\n  \"art\"") && b.getDetailLabels().equals(Arrays.asList(TextBench.P_DOCUMENT))
                && String.join("\n", rig.db.executed.subList(before, rig.db.executed.size()))
                        .contains("JSON_TEXTCONTAINS(t.\"DATEN\", '$.heimathafen', 'Husum')"));
        ui(() -> b.toWorksheet());
        check("Auch als SQL ins Worksheet", host.scripts.size() == 1 && host.scripts.get(0)[2].contains("JSON_TEXTCONTAINS(t.daten, '$.heimathafen', 'Husum')"));
        check("Keine offene Transaktion", !rig.runner.hasOpenTransaction());
        rig.close();
    }

    // ------------------------------------------------------------------ Beispiele laufen lassen

    private static BenchExample example(TextBench b, int nr) {
        for (BenchExample e : b.getExamples()) {
            if (e.getNr() == nr) {
                return e;
            }
        }
        return null;
    }

    private static void testExampleRuns() throws Exception {
        System.out.println("Beispiele in der Werkbank");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        final BenchExample cat = example(b, 4);
        ui(() -> b.runExample(cat));
        check("Ein Beispiel: Index gewählt, Felder gefüllt, gesucht, Ergebnis gegen die Erwartung", waitFor(
                () -> cat.getState() == BenchExample.State.OK, 6000) && b.getIndex().getName().equals("WETTER_CAT_IX")
                && b.getConditionField().getText().equals("gebiet = 'Elbe' order by id") && b.getQueryField().getText().equals("Sturm"));
        final BenchExample sqlOnly = example(b, 7);
        ui(() -> {
            b.runExample(sqlOnly);
            b.getExampleList().setSelectedValue(sqlOnly, false);
        });
        check("Beispiel mit zusätzlicher Bedingung: nur als SQL", b.getStatusText().contains("läuft nur als SQL")
                && sqlOnly.getState() == BenchExample.State.OPEN);
        ui(() -> b.runAllExamples());
        check("Alle durchlaufen: richtig, daneben, übersprungen", waitFor(() -> b.getSideInfo().equals("6 wie erwartet, 1 anders, 0 mit Fehler"), 6000)
                && example(b, 1).getState() == BenchExample.State.OK && example(b, 2).getFound() == 4
                && example(b, 3).getState() == BenchExample.State.WRONG && example(b, 3).getFound() == 0
                && example(b, 5).getState() == BenchExample.State.OK && example(b, 6).getState() == BenchExample.State.OK
                && example(b, 9).getState() == BenchExample.State.SKIPPED && example(b, 8).getState() == BenchExample.State.OPEN);
        check("Keine offene Transaktion", !rig.runner.hasOpenTransaction());
        rig.close();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            Thread.sleep(1500);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        db.text = true;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw22-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final File sf = new File(home, "mw22.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1700, 1050));
            w[0].show();
            check("Befehl „Textsuche-Werkbank“ im Menü Ansicht, Strg+Umschalt+F, ohne Tastenkonflikt",
                    w[0].getBefehle().finde("view.textbench") != null && w[0].getBefehle().tastenFehler().isEmpty());
            w[0].getBefehle().finde("view.textbench").ausfuehren();
            check("Ohne Verbindung: keine Werkbank", w[0].getTextBenches().getOpenCount() == 0);
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        ui(() -> w[0].getBefehle().finde("view.textbench").ausfuehren());
        final TextBenches tb = w[0].getTextBenches();
        check("Mit Verbindung: Werkbank in der Mitte, erster Index gewählt", waitFor(() -> tb.getActive() != null
                && tb.getActive().getMeta() != null && tb.getActive().isShowing(), 6000)
                && tb.getActive().getIndex().getName().equals("EDGES_TEXT_IX") && tb.getOpenCount() == 1);
        final TextBench b = tb.getActive();
        search(b, "Strandallee");
        waitFor(() -> b.getMarkCount() == 1, 4000);
        shot(w[0].getFrame().getRootPane(), "werkbank_treffer");
        ui(() -> b.selectDetail(TextBench.P_EXPLAIN));
        waitFor(() -> b.getExplainCanvas().getModel() != null, 4000);
        shot(w[0].getFrame().getRootPane(), "werkbank_erklaeren");
        ui(() -> b.toWorksheet());
        check("Als SQL: neues Worksheet derselben Verbindung mit Meldung", waitFor(() -> w[0].getSheets().getActive() != null
                && w[0].getSheets().getActive().getEditor().getText().contains("CONTAINS(t.street_name, 'Strandallee', 1) > 0"), 4000)
                && id.equals(w[0].getSheets().getActive().getProfileId())
                && w[0].getStatusBar().getMessage().startsWith("Textsuche EDGES_TEXT_IX: Das SQL steht in"));
        ui(() -> w[0].getObjects().open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.INDEX, "FUNK_IX")));
        final ObjectView[] ov = new ObjectView[1];
        waitFor(() -> {
            ov[0] = w[0].getObjects().getActive();
            return ov[0] != null && ov[0].getTextInfo() != null;
        }, 6000);
        ui(() -> ov[0].openTextBench());
        check("Aus der Objektansicht des Text-Index: dieselbe Werkbank, dieser Index", waitFor(() -> tb.getActive() == b
                && b.getIndex().getName().equals("FUNK_IX") && b.getMeta() != null, 6000) && tb.getOpenCount() == 1);
        ui(() -> w[0].textBench(id, "DEMO", "EDGES_TEXT_IX"));
        check("Aus dem Kontextmenü im Baum", waitFor(() -> b.getIndex().getName().equals("EDGES_TEXT_IX"), 4000));
        ui(() -> w[0].getDock().showView(TextBenches.idOf(id)));
        shot(w[0].getFrame().getRootPane(), "werkbank_beispiele");
        cm.close(session);
        ui(() -> {
            check("Trennen schließt die Werkbank", tb.getOpenCount() == 0);
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        check("Beim Beenden gemerkt: der Verlauf", saved.contains("werkbank.verlauf."));
        ui(() -> w[0].getFrame().dispose());
    }
}
