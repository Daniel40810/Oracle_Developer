package com.dan.oradev;

import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.editor.OraSqlTokenizer;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextHints;
import com.dan.oradev.text.TextIndexInfo;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 21, Oracle Text im Objektbaum und in der
 * Objektansicht: Katalogabfragen und Skripte, der Hinweis zum Bindestrich in
 * CONTAINS, die Schnipsel „Oracle Text“, die Hervorhebung, der Knoten „Oracle
 * Text“ im Schemabaum, die Ansichten für Text-Index, Präferenz, Section Group,
 * Stoppliste und Thesaurus, der Weg über die Pille „Indizes“ und das
 * Hauptfenster. Die Datenbank ist ein Stellvertreter; gegen CTX_DEMO prüft
 * {@link Phase21Check}.
 */
public final class Phase21SmokeTest {

    private static int passed;
    private static int failed;

    private Phase21SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test21").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testCatalog();
        testScripts();
        testHints();
        testSnippets(home);
        testTokenizer();
        testRunnerHint();
        testObjectColumns();
        testTree(home);
        testIndexView();
        testOtherViews();
        testRouting();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Katalog

    private static void testCatalog() {
        System.out.println("Katalog");
        String own = TextCatalog.countsSql("DEMO", true);
        String other = TextCatalog.countsSql("O'NEIL", false);
        check("Zählung: eigenes Schema über CTX_USER_…, fremdes über CTX_… mit Besitzer; Text-Indizes aus ALL_INDEXES",
                own.startsWith("SELECT 'CTX_INDEX' AS art") && own.contains("ctx_user_preferences") && own.contains("ctx_user_index_sets")
                && !own.contains("pre_owner") && own.contains("ityp_owner = 'CTXSYS'")
                && other.contains("ctx_preferences WHERE pre_owner = 'O''NEIL'") && other.contains("ctx_thesauri WHERE ths_owner")
                && !other.contains("ctx_user_") && other.split("UNION ALL").length == 6);
        check("Ersatz ohne CTX-Sichten zählt nur die Text-Indizes", TextCatalog.indexCountSql("DEMO").contains("all_indexes")
                && !TextCatalog.indexCountSql("DEMO").contains("ctx_"));
        boolean objects = true;
        for (String[] c : TextCatalog.CATEGORIES) {
            String o = TextCatalog.objectsSql("DEMO", c[0], true);
            String f = TextCatalog.objectsSql("DEMO", c[0], false);
            // Extraktions-Policies (seit Phase 28) gibt es nur im eigenen Schema: fremd eine leere Abfrage
            boolean foreign = c[0].equals(TextCatalog.EXTRACT_POLICY) ? f.contains("1 = 0") : f.contains("'DEMO'");
            objects &= o.startsWith("SELECT ") && foreign && o.contains("ORDER BY");
        }
        boolean wrong = false;
        try {
            TextCatalog.objectsSql("DEMO", "TABLE", true);
        } catch (IllegalArgumentException ex) {
            wrong = true;
        }
        check("Objekte je Art: Name, Status, N, Hinweis; unbekannte Art abgelehnt", objects && wrong
                && TextCatalog.objectsSql("DEMO", TextCatalog.INDEX, true).contains("' · lokal'"));
        check("Arten, Beschriftungen und Kürzel im Baum (seit Phase 28 sieben)", TextCatalog.CATEGORIES.length == 7
                && Catalog.typeLabel(TextCatalog.INDEX).equals("Text-Index") && Catalog.badge(TextCatalog.INDEX).equals("Tx")
                && Catalog.typeLabel(TextCatalog.THESAURUS).equals("Thesaurus") && Catalog.badge(TextCatalog.STOPLIST).equals("St")
                && TextCatalog.isTextType(TextCatalog.INDEX_SET) && !TextCatalog.isTextType("INDEX")
                && TextCatalog.label(TextCatalog.SECTION_GROUP).equals("Section Groups"));
        String aux = TextCatalog.auxTablesSql("DEMO", "A$B");
        check("Hilfstabellen: Muster in der Abfrage, Sonderzeichen im Namen maskiert",
                aux.contains("REGEXP_LIKE(table_name, '^DR\\$A\\$B\\$[A-Z0-9]+$')") && aux.contains("'^DR\\$A\\$B#[^$]+\\$[A-Z0-9]+$'")
                && aux.contains("'^DR#A\\$B.{4}\\$[A-Z0-9]+$'"));
        List<String> pat = TextCatalog.auxPatterns("FUNKSPRUCH_IX");
        String[] yes = {"DR$FUNKSPRUCH_IX$I", "DR$FUNKSPRUCH_IX#0001$I", "DR$FUNKSPRUCH_IX#0004$C", "DR#FUNKSPRUCH_IX0011$I",
            "DR#FUNKSPRUCH_IX001[$K"};
        String[] no = {"DR$FUNKSPRUCH_IX2$I", "DR$FUNKSPRUCH$I", "DR#FUNKSPRUCH_IX_ALT0001$I", "FUNKSPRUCH_IX$I", "DR$ORT_TEXT_IX$I"};
        boolean match = true;
        for (String t : yes) {
            match &= matchesAny(pat, t);
        }
        for (String t : no) {
            match &= !matchesAny(pat, t);
        }
        check("Hilfstabellen: DR$NAME$X, lokal seit 18c DR$NAME#0001$X (so in 21c), bis 12.2 DR#NAME0001$X; fremde nicht",
                match);
        check("Partition aus dem Tabellennamen, altes und neues Muster", com.dan.oradev.text.TextData.partitionOf(
                "DR$FUNK_IX#0002$C", "FUNK_IX").equals("0002") && com.dan.oradev.text.TextData.partitionOf(
                "DR#FUNK_IX0003$C", "FUNK_IX").equals("0003")
                && com.dan.oradev.text.TextData.partitionOf("DR$FUNK_IX$C", "FUNK_IX").isEmpty());
        String words = TextCatalog.wordsSql("DEMO", Arrays.asList("DR$FUNK_IX#0001$I", "DR$FUNK_IX#0002$I"), "see_%", 500);
        check("Wörter: alle Partitionen zusammen, Anfang in Großschrift, _ und % maskiert",
                words.contains("\"DEMO\".\"DR$FUNK_IX#0001$I\"") && words.contains("UNION ALL")
                && words.contains("LIKE 'SEE\\_\\%%' ESCAPE '\\'") && words.contains("FETCH FIRST 500 ROWS ONLY")
                && words.contains("token_type = 0"));
        TextIndexInfo info = TextIndexInfo.of("DEMO", "FUNK_IX",
                new String[] {"CTXSYS", "CONTEXT", "YES", "DEMO", "FUNKSPRUCH", "TEXT"}, true);
        check("Angaben zum Index nur, wenn der Indextyp CTXSYS gehört", info != null && info.isPartitioned()
                && info.qualified().equals("DEMO.FUNK_IX") && info.getTable().equals("FUNKSPRUCH")
                && TextIndexInfo.of("DEMO", "SX", new String[] {"MDSYS", "SPATIAL_INDEX_V2", "NO", "DEMO", "T", "G"}, true) == null
                && TextIndexInfo.of("DEMO", "PK", new String[] {null, null, "NO", "DEMO", "T", "ID"}, true) == null);
        check("Berichte und Thesaurus-Export als PL/SQL mit CLOB", TextCatalog.reportCall("describe_index")
                .equals("BEGIN ? := ctx_report.describe_index(?); END;")
                && TextCatalog.thesaurusExportCall().contains("ctx_thes.export_thesaurus(?, c)"));
    }

    private static boolean matchesAny(List<String> patterns, String table) {
        for (String p : patterns) {
            if (java.util.regex.Pattern.matches(p, table)) {
                return true;
            }
        }
        return false;
    }

    private static void testScripts() {
        System.out.println("Skripte (nur ins Worksheet)");
        String sync = TextCatalog.syncScript("DEMO", "EDGES_TEXT_IX", null);
        String syncParts = TextCatalog.syncScript("DEMO", "FUNK_IX", Arrays.asList("P1", "P'2"));
        check("SYNC: ein Aufruf, bei lokalen Indizes einer je Partition", sync.contains("ctx_ddl.sync_index(idx_name => 'DEMO.EDGES_TEXT_IX');")
                && syncParts.contains("part_name => 'P1'") && syncParts.contains("part_name => 'P''2'")
                && syncParts.split("sync_index", -1).length == 3 && sync.endsWith("END;\n/\n"));
        List<SqlStatement> st = SqlScriptSplitter.split(syncParts);
        check("Das Skript ist ein PL/SQL-Block mit Kommentar davor", st.size() == 1 && st.get(0).getKind() == SqlStatement.Kind.PLSQL);
        String opt = TextCatalog.optimizeScript("DEMO", "FUNK_IX", Arrays.asList("P1", "P2"));
        check("OPTIMIZE: FAST aktiv, FULL mit Zeitgrenze und REBUILD als Kommentar, je Partition",
                opt.contains("  ctx_ddl.optimize_index(idx_name => 'DEMO.FUNK_IX', optlevel => 'FAST', part_name => 'P2');")
                && opt.contains("  -- ctx_ddl.optimize_index(idx_name => 'DEMO.FUNK_IX', optlevel => 'FULL', maxtime => 10, part_name => 'P1');")
                && opt.contains("-- ctx_ddl.optimize_index(idx_name => 'DEMO.FUNK_IX', optlevel => 'REBUILD'")
                && SqlScriptSplitter.split(opt).size() == 1);
        String pref = TextCatalog.preferenceScript("DEMO_LEXER", "BASIC_LEXER",
                Arrays.asList(new String[] {"COMPOSITE", "GERMAN"}, new String[] {"PRINTJOINS", "'"}));
        check("Präferenz neu anlegen: CREATE_PREFERENCE und SET_ATTRIBUTE, Hochkomma verdoppelt",
                pref.contains("ctx_ddl.create_preference('DEMO_LEXER', 'BASIC_LEXER');")
                && pref.contains("ctx_ddl.set_attribute('DEMO_LEXER', 'PRINTJOINS', '''');"));
    }

    // ------------------------------------------------------------------ Hinweis

    private static void testHints() {
        System.out.println("Hinweis zum Bindestrich");
        String h = TextHints.check("SELECT id FROM ort WHERE CONTAINS(beschreibung, 'Nord-Ostsee-Kanal') > 0");
        check("Bindestrich in CONTAINS: Hinweis mit {…}", h != null && h.startsWith("Hinweis Oracle Text:")
                && h.contains("„Nord-Ostsee-Kanal“") && h.contains("{Nord-Ostsee-Kanal}") && h.contains("Nord minus Ostsee minus Kanal"));
        check("In geschweiften Klammern kein Hinweis", TextHints.check(
                "SELECT id FROM ort WHERE CONTAINS(beschreibung, '{Nord-Ostsee-Kanal} AND Schleuse') > 0") == null);
        check("MINUS mit Leerzeichen ist gewollt: kein Hinweis", TextHints.check(
                "select * from t where contains(t.text, 'Sturm - Orkan', 1) > 0") == null);
        check("Kleinschrift, zweite Bedingung und Datum werden erkannt", TextHints.check(
                "select * from t where contains(a, 'Deich') > 0 and contains(b, '2026-12-13') > 0") != null);
        check("SDO_CONTAINS, JSON_TEXTCONTAINS und Text außerhalb von CONTAINS: kein Hinweis",
                TextHints.check("SELECT * FROM t WHERE SDO_CONTAINS(a.geom, b.geom) = 'TRUE' AND x = 'a-b'") == null
                && TextHints.check("SELECT * FROM t WHERE JSON_TEXTCONTAINS(daten, '$.name', 'Nord-Ostsee')") == null
                && TextHints.check("SELECT 'Nord-Ostsee' FROM dual") == null);
    }

    // ------------------------------------------------------------------ Schnipsel

    private static void testSnippets(File home) throws Exception {
        System.out.println("Schnipsel „Oracle Text“");
        List<com.dan.oradev.snip.Snippet> all = new com.dan.oradev.snip.SnippetStore(new File(home, "leer")).list();
        int n = 0;
        boolean clean = true;
        boolean hint = false;
        String odd = "";
        com.dan.oradev.snip.Snippet hyphen = null;
        for (com.dan.oradev.snip.Snippet s : all) {
            if (!"Oracle Text".equals(s.getCategory())) {
                continue;
            }
            n++;
            hint |= TextHints.check(s.getText()) != null;
            if (s.getName().equals("Wort mit Bindestrich")) {
                hyphen = s;
            }
            if (!s.isInline()) {
                List<SqlStatement> list = SqlScriptSplitter.split(s.getText());
                boolean ok = !list.isEmpty() && (s.getText().endsWith(";\n") || s.getText().endsWith("/\n"));
                for (SqlStatement st : list) {
                    ok &= st.getKind() != SqlStatement.Kind.SQLPLUS;
                }
                if (!ok) {
                    odd += " " + s.getName();
                }
                clean &= ok;
            }
        }
        check("Mindestens 30 Schnipsel in der Gruppe „Oracle Text“ (" + n + ")", n >= 30);
        check("Anweisungen sind vollständig gegliedert" + odd, clean);
        check("Kein Schnipsel löst den Bindestrich-Hinweis aus; das Beispiel nutzt {…}", !hint && hyphen != null
                && hyphen.getText().contains("'{Nord-Ostsee-Kanal}'"));
    }

    private static void testTokenizer() {
        System.out.println("Hervorhebung");
        String sql = "SELECT SCORE(1) FROM t WHERE CONTAINS(t.x, 'a', 1) > 0 AND CATSEARCH(t.y, 'b', NULL) > 0;"
                + " BEGIN CTX_DDL.SYNC_INDEX('i'); END;";
        List<FToken> tokens = new OraSqlTokenizer().tokenize(sql);
        boolean all = true;
        for (String w : new String[] {"SCORE", "CONTAINS", "CATSEARCH", "CTX_DDL"}) {
            boolean found = false;
            for (FToken t : tokens) {
                if (sql.substring(t.getStart(), t.getEnd()).equals(w)
                        && (t.getType() == FTokenType.CUSTOM || t.getType() == FTokenType.KEYWORD)) {
                    found = true;
                }
            }
            all &= found;
        }
        check("CONTAINS, SCORE, CATSEARCH und CTX_DDL werden hervorgehoben", all);
    }

    // ------------------------------------------------------------------ Ausführen

    private static void testRunnerHint() throws Exception {
        System.out.println("Hinweis beim Ausführen");
        final FakeDb db = new FakeDb();
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        OraSession s = cm.open(profile("DEMO lokal", "demo"), "x".toCharArray());
        final SqlRunner runner = new SqlRunner(s);
        final List<String> info = Collections.synchronizedList(new ArrayList<String>());
        final boolean[] done = new boolean[1];
        final String sql = "SELECT id FROM ort WHERE CONTAINS(beschreibung, 'Nord-Ostsee-Kanal') > 0;\n"
                + "SELECT id FROM ort WHERE CONTAINS(beschreibung, '{Nord-Ostsee-Kanal}') > 0;";
        ui(() -> runner.run(new Object(), SqlScriptSplitter.split(sql), true, new RunListener() {
            @Override
            public void statementStarted(SqlStatement statement, int index, int total) { }

            @Override
            public void message(Tone tone, String text) {
                if (tone == Tone.INFO && text.startsWith("Hinweis Oracle Text")) {
                    info.add(text);
                }
            }

            @Override
            public void resultSet(ResultCursor cursor) { }

            @Override
            public void statementFailed(SqlStatement statement, OraError error) { }

            @Override
            public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

            @Override
            public void finished(int statements, int errors, long millis, boolean cancelled) {
                done[0] = true;
            }
        }));
        check("Die Abfrage läuft, danach ein Hinweis (INFO) – nur für die ohne Klammern", waitFor(() -> done[0], 6000)
                && info.size() == 1 && info.get(0).contains("{Nord-Ostsee-Kanal}"));
        runner.shutdown();
        cm.close(s);
    }

    /** Phase21Check, Schnipsel mit {@code t.*} auf ORT: getString auf SDO_GEOMETRY verlangte oracle.xdb.XMLType. */
    private static void testObjectColumns() throws Exception {
        System.out.println("Objektspalten ohne xdb.jar");
        final FakeDb db = new FakeDb();
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        OraSession s = cm.open(profile("DEMO lokal", "demo"), "x".toCharArray());
        final SqlRunner runner = new SqlRunner(s);
        final List<String[]> got = new ArrayList<String[]>();
        final String[] failed = new String[1];
        final boolean[] done = new boolean[1];
        ui(() -> runner.query("SELECT * FROM objektspalten", 100, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                got.addAll(rows);
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                failed[0] = error.firstLine();
                done[0] = true;
            }
        }));
        check("Abfrage über query(): SDO_GEOMETRY und XMLType als Etikett, kein abgestürzter Thread", waitFor(() -> done[0], 4000)
                && failed[0] == null && got.size() == 2 && got.get(0)[0].equals("1") && got.get(0)[1].equals("[MDSYS.SDO_GEOMETRY]")
                && got.get(0)[2].equals("[SYS.XMLTYPE]"));
        final ResultCursor[] cur = new ResultCursor[1];
        final boolean[] fin = new boolean[1];
        ui(() -> runner.run(new Object(), SqlScriptSplitter.split("SELECT * FROM objektspalten;"), false, new RunListener() {
            @Override
            public void statementStarted(SqlStatement statement, int index, int total) { }

            @Override
            public void message(Tone tone, String text) { }

            @Override
            public void resultSet(ResultCursor cursor) {
                cur[0] = cursor;
            }

            @Override
            public void statementFailed(SqlStatement statement, OraError error) { }

            @Override
            public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

            @Override
            public void finished(int statements, int errors, long millis, boolean cancelled) {
                fin[0] = true;
            }
        }));
        check("Im Worksheet: Geometrie gelesen, XMLType als Etikett", waitFor(() -> fin[0], 4000) && cur[0] != null
                && cur[0].getRowCount() == 2 && cur[0].getRow(0)[1].getKind() == com.dan.oradev.sql.Cell.Kind.GEOMETRY
                && cur[0].getRow(0)[2].getText().equals("[SYS.XMLTYPE]"));
        final String[] workError = new String[1];
        ui(() -> runner.work((con, w) -> {
            throw new NoClassDefFoundError("oracle/xdb/XMLType");
        }, false, new SqlRunner.WorkCallback<Object>() {
            @Override
            public void done(Object value) { }

            @Override
            public void failed(OraError error) {
                workError[0] = error.firstLine();
            }
        }));
        check("Eine Arbeit, die an einer fehlenden Klasse scheitert, meldet den Fehler", waitFor(() -> workError[0] != null, 4000)
                && workError[0].contains("oracle/xdb/XMLType"));
        runner.shutdown();
        cm.close(s);
    }

    // ------------------------------------------------------------------ Schemabaum

    /** Wie im Hauptfenster: Der Runner entsteht bei der ersten Frage aus der offenen Sitzung. */
    private static ConnectionsView.CatalogLoader loader(final ConnectionManager mgr, final SqlRunner[] runner,
            final List<String> asked) {
        return (profileId, sql, callback) -> {
            asked.add(sql);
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
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "tree21.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final ConnectionsView[] view = new ConnectionsView[1];
        final SqlRunner[] runner = new SqlRunner[1];
        final List<String> asked = Collections.synchronizedList(new ArrayList<String>());
        ui(() -> {
            view[0] = new ConnectionsView(store, mgr);
            view[0].setCatalogLoader(loader(mgr, runner, asked));
            view[0].setSize(360, 800);
        });
        final OraSession session = mgr.open(demo, "x".toCharArray());
        check("Knoten „Oracle Text“ hinter den Objektarten, vor „Andere Benutzer“", waitFor(() -> {
            List<String> kids = view[0].childLabels(id);
            return kids.size() == 13 && kids.get(11).equals("Oracle Text") && kids.get(12).equals("Andere Benutzer");
        }, 4000));
        ui(() -> {
            CatalogNode t = view[0].find(id, "Oracle Text");
            check("Darunter nur die vorhandenen Arten mit ihrer Zahl, ohne weitere Abfrage", t != null
                    && t.getKind() == CatalogNode.Kind.TEXT && view[0].childLabels(id, "Oracle Text").equals(Arrays.asList(
                    "Text-Indizes (2)", "Präferenzen (2)", "Section Groups (1)", "Stopplisten (1)", "Thesauri (1)")));
            view[0].expand(id, "Oracle Text");
            view[0].expand(id, "Oracle Text", "Text-Indizes");
            view[0].expand(id, "Oracle Text", "Präferenzen");
        });
        check("Text-Indizes und Präferenzen laden beim Aufklappen, mit Hinweis hinter dem Namen", waitFor(
                () -> view[0].childLabels(id, "Oracle Text", "Text-Indizes").equals(Arrays.asList("EDGES_TEXT_IX", "FUNK_IX"))
                && view[0].childLabels(id, "Oracle Text", "Präferenzen").size() == 2, 4000)
                && view[0].find(id, "Oracle Text", "Text-Indizes", "FUNK_IX").getNote().equals("CONTEXT · FUNKSPRUCH · lokal")
                && view[0].find(id, "Oracle Text", "Text-Indizes", "FUNK_IX").getType().equals(TextCatalog.INDEX)
                && view[0].find(id, "Oracle Text", "Präferenzen", "DEMO_LEXER").getNote().equals("LEXER · BASIC_LEXER")
                && asked.toString().contains("ctx_user_preferences ORDER BY"));
        check("Kürzel der Text-Objekte im Baum", Catalog.badge(view[0].find(id, "Oracle Text", "Text-Indizes", "FUNK_IX")
                .getType()).equals("Tx"));

        db.text = false;
        ui(() -> view[0].expand(id, "Andere Benutzer"));
        check("Fremdes Schema ohne Text-Objekte bekommt keinen Knoten", waitFor(
                () -> view[0].childLabels(id, "Andere Benutzer").contains("OGP"), 4000));
        ui(() -> view[0].expand(id, "Andere Benutzer", "OGP"));
        check("… auch nach der Frage", waitFor(() -> asked.toString().contains("pre_owner = 'OGP'"), 4000)
                && waitFor(() -> view[0].childLabels(id, "Andere Benutzer", "OGP").size() == 11, 1000));
        if (runner[0] != null) {
            runner[0].shutdown();
        }
        mgr.close(session);

        final FakeDb db2 = new FakeDb();
        db2.text = true;
        db2.textViewsMissing = true;
        final ConnectionManager mgr2 = new ConnectionManager((url, props) -> db2.connection());
        final ProfileStore store2 = new ProfileStore(new File(home, "tree21b.properties"));
        final ConnectionProfile demo2 = profile("DEMO ohne CTX-Sichten", "demo");
        store2.save(demo2);
        final ConnectionsView[] v2 = new ConnectionsView[1];
        final SqlRunner[] r2 = new SqlRunner[1];
        ui(() -> {
            v2[0] = new ConnectionsView(store2, mgr2);
            v2[0].setCatalogLoader(loader(mgr2, r2, new ArrayList<String>()));
        });
        final OraSession s2 = mgr2.open(demo2, "x".toCharArray());
        check("Ohne CTX-Sichten (ORA-00942) zählen nur die Text-Indizes", waitFor(
                () -> v2[0].childLabels(demo2.getId(), "Oracle Text").equals(Arrays.asList("Text-Indizes (2)")), 4000));
        r2[0].shutdown();
        mgr2.close(s2);
    }

    // ------------------------------------------------------------------ Objektansicht

    private static final class Host implements ObjectView.Host {
        final List<String> status = Collections.synchronizedList(new ArrayList<String>());
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        final List<CatalogNode> opened = Collections.synchronizedList(new ArrayList<CatalogNode>());
        int grids;

        @Override
        public void status(String text) {
            status.add(text);
        }

        @Override
        public void gridOpened(com.dan.oradev.grid.ResultGrid grid, String name) {
            grids++;
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {profileId, title, sql});
        }

        @Override
        public void openObject(CatalogNode node) {
            opened.add(node);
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

    private static List<String> pills(ObjectView v) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < v.getPills().getPillCount(); i++) {
            out.add(v.getPills().getLabel(i));
        }
        return out;
    }

    private static String cell(ResultCursor c, int row, int col) {
        return c.getRow(row)[col].getText();
    }

    private static boolean hasRow(ResultCursor c, String a, String b) {
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            if (cell(c, i, 1).equals(b) && (a == null || cell(c, i, 0).equals(a))) {
                return true;
            }
        }
        return false;
    }

    private static String value(ResultCursor c, String area, String property) {
        for (int i = 0; c != null && i < c.getRowCount(); i++) {
            if (cell(c, i, 0).equals(area) && cell(c, i, 1).equals(property)) {
                return cell(c, i, 2);
            }
        }
        return null;
    }

    private static ObjectView textView(final Rig rig, final Host host, String name, String[] row) throws Exception {
        final ObjectView[] v = new ObjectView[1];
        final TextIndexInfo info = TextIndexInfo.of("DEMO", name, row, true);
        final CatalogNode node = new CatalogNode(CatalogNode.Kind.OBJECT, rig.prof.getId(), "DEMO", TextCatalog.INDEX, name);
        ui(() -> {
            v[0] = new ObjectView(node, rig.session, rig.runner, host, info);
            v[0].getComponent().setSize(1100, 700);
        });
        return v[0];
    }

    private static void testIndexView() throws Exception {
        System.out.println("Ansicht eines Text-Index");
        final Rig rig = new Rig();
        final Host host = new Host();
        final ObjectView v = textView(rig, host, "EDGES_TEXT_IX",
                new String[] {"CTXSYS", "CONTEXT", "NO", "DEMO", "NETWORK_EDGES", "STREET_NAME"});
        check("Pillen: Übersicht, Wörter, Wartend/Fehler, Bericht, Skript", pills(v).equals(Arrays.asList(
                "Übersicht", "Wörter", "Wartend/Fehler", "Bericht", "Skript")) && v.getTextInfo() != null);
        check("Übersicht: Index, Eigenschaften aus CTX_USER_INDEXES, Bausteine, Hilfstabellen", waitFor(
                () -> !v.isCurrentLoading() && v.getCurrentResult() != null, 4000)
                && "CTXSYS.CONTEXT".equals(value(v.getCurrentResult(), "Index", "Indextyp"))
                && "DEMO.NETWORK_EDGES (STREET_NAME)".equals(value(v.getCurrentResult(), "Index", "Tabelle"))
                && value(v.getCurrentResult(), "CTX_USER_INDEXES", "Status") != null
                && "COMPOSITE = GERMAN".equals(value(v.getCurrentResult(), "Baustein", "LEXER · BASIC_LEXER"))
                && "".equals(String.valueOf(value(v.getCurrentResult(), "Baustein", "DATASTORE · DIRECT_DATASTORE")))
                && value(v.getCurrentResult(), "Hilfstabelle", "DR$EDGES_TEXT_IX$I").startsWith("Wörter")
                && v.getCurrentInfo().equals("Eigenschaften, Bausteine und Hilfstabellen des Index"));
        ui(() -> v.select("Wörter"));
        check("Wörter: häufigste zuerst, Dokumente als Zahl", waitFor(() -> !v.isCurrentLoading()
                && v.getCurrentResult() != null && v.getCurrentResult().getRowCount() == 9, 4000)
                && cell(v.getCurrentResult(), 0, 0).equals("STRANDALLEE") && cell(v.getCurrentResult(), 0, 1).equals("51")
                && v.getCurrentResult().getColumns().get(1).getTypeName().equals("NUMBER")
                && v.getWordFilter() != null && host.grids == 1);
        ui(() -> v.getWordFilter().setText("ha"));
        check("Suchfeld: Wörter, die so anfangen (nach kurzer Pause, ohne Enter)", waitFor(() -> !v.isCurrentLoading()
                && v.getCurrentResult() != null && v.getCurrentResult().getRowCount() == 1
                && cell(v.getCurrentResult(), 0, 0).equals("HAFENSTRASSE"), 4000)
                && rig.db.executed.toString().contains("LIKE 'HA%'"));
        ui(() -> v.getWordFilter().setText("xyz"));
        check("Kein Treffer: Hinweis statt leerer Liste", waitFor(() -> !v.isCurrentLoading()
                && v.getCurrentInfo().equals("Kein Wort fängt mit „xyz“ an"), 4000));
        ui(() -> v.select("Wartend/Fehler"));
        check("Wartend/Fehler: nichts wartet, $C leer", waitFor(() -> !v.isCurrentLoading() && v.getCurrentResult() != null, 4000)
                && v.getCurrentInfo().equals("0 wartend laut CTX_USER_PENDING, 0 in $C, 0 Fehler") && !v.isCurrentInfoError()
                && v.getCurrentResult().getRowCount() == 1);
        ui(() -> v.select("Bericht"));
        check("Bericht: DESCRIBE_INDEX und INDEX_SIZE, nur lesend", waitFor(() -> !v.isCurrentLoading()
                && v.getCurrentEditor() != null && v.getCurrentEditor().getText().contains("INDEX DESCRIPTION"), 4000)
                && v.getCurrentEditor().getText().contains("TOTAL BLOCKS ALLOCATED")
                && v.getCurrentEditor().getText().contains("-- Größe (CTX_REPORT.INDEX_SIZE)") && !v.getCurrentEditor().isEditable());
        ui(() -> v.select("Skript"));
        check("Skript: CREATE_INDEX_SCRIPT", waitFor(() -> !v.isCurrentLoading()
                && v.getCurrentEditor().getText().contains("create index DEMO.EDGES_TEXT_IX"), 4000));
        final int before = rig.db.executed.size();
        ui(() -> {
            clickButton(v.getComponent(), "Ins Worksheet");
            v.syncScript();
            v.optimizeScript();
        });
        check("„Ins Worksheet“, SYNC und OPTIMIZE geben Skripte ab; ausgeführt wird nichts", waitFor(() -> host.scripts.size() == 3, 2000)
                && host.scripts.get(0)[1].equals("Index DEMO.EDGES_TEXT_IX") && host.scripts.get(0)[2].contains("create index")
                && host.scripts.get(1)[1].equals("SYNC DEMO.EDGES_TEXT_IX")
                && host.scripts.get(1)[2].contains("ctx_ddl.sync_index(idx_name => 'DEMO.EDGES_TEXT_IX');")
                && host.scripts.get(2)[2].contains("optlevel => 'FAST');") && host.scripts.get(0)[0].equals(rig.prof.getId())
                && rig.db.executed.size() == before && !rig.db.executed.toString().toLowerCase().contains("sync_index"));
        ui(() -> v.dispose());

        final Host h2 = new Host();
        final ObjectView f = textView(rig, h2, "FUNK_IX", new String[] {"CTXSYS", "CONTEXT", "YES", "DEMO", "FUNKSPRUCH", "TEXT"});
        check("Lokaler Index: zusätzlich die Pille „Partitionen“", pills(f).equals(Arrays.asList(
                "Übersicht", "Wörter", "Wartend/Fehler", "Partitionen", "Bericht", "Skript")));
        check("Übersicht nennt die Partitionierung und die Hilfstabellen je Partition", waitFor(() -> !f.isCurrentLoading()
                && f.getCurrentResult() != null, 4000) && value(f.getCurrentResult(), "Index", "Partitioniert") != null
                && value(f.getCurrentResult(), "Hilfstabelle", "DR$FUNK_IX#0002$C") != null);
        ui(() -> f.select("Wörter"));
        check("Wörter aus beiden Partitionen", waitFor(() -> !f.isCurrentLoading() && f.getCurrentResult() != null
                && f.getCurrentResult().getRowCount() == 4, 4000) && f.getCurrentInfo().contains("aus 2 Partitionen"));
        ui(() -> f.select("Wartend/Fehler"));
        check("Wartend/Fehler: zwei wartende Zeilen, $C je Partition, ein Fehler (rot)", waitFor(() -> !f.isCurrentLoading()
                && f.getCurrentResult() != null, 4000)
                && f.getCurrentInfo().equals("2 wartend laut CTX_USER_PENDING, 2 in $C, 1 Fehler") && f.isCurrentInfoError()
                && f.getCurrentResult().getRowCount() == 5 && hasRow(f.getCurrentResult(), "wartet ($C)", "0002")
                && hasRow(f.getCurrentResult(), "Fehler", ""));
        ui(() -> f.select("Partitionen"));
        check("Partitionen aus ALL_IND_PARTITIONS", waitFor(() -> f.getCurrentResult() != null
                && f.getCurrentResult().getRowCount() == 2, 4000));
        ui(() -> f.syncScript());
        check("SYNC für den lokalen Index: ein Aufruf je Partition, nach dem Lesen der Partitionen", waitFor(
                () -> h2.scripts.size() == 1, 4000) && h2.scripts.get(0)[2].contains("part_name => 'P1'")
                && h2.scripts.get(0)[2].contains("part_name => 'P2'"));
        ui(() -> f.dispose());
        rig.close();
    }

    /** Klickt den ersten Knopf mit dieser Beschriftung. */
    private static boolean clickButton(java.awt.Container c, String text) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.AbstractButton && text.equals(((javax.swing.AbstractButton) k).getText())) {
                ((javax.swing.AbstractButton) k).doClick();
                return true;
            }
            if (k instanceof java.awt.Container && clickButton((java.awt.Container) k, text)) {
                return true;
            }
        }
        return false;
    }

    private static void testOtherViews() throws Exception {
        System.out.println("Präferenz, Section Group, Stoppliste, Thesaurus");
        final Rig rig = new Rig();
        final Host host = new Host();
        final String id = rig.prof.getId();
        final ObjectView[] v = new ObjectView[4];
        ui(() -> {
            v[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.PREFERENCE, "DEMO_LEXER"),
                    rig.session, rig.runner, host);
            v[1] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.SECTION_GROUP, "DEMO_ABSCHNITTE"),
                    rig.session, rig.runner, host);
            v[2] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.STOPLIST, "DEMO_STOPP"),
                    rig.session, rig.runner, host);
            v[3] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.THESAURUS, "KUESTE"),
                    rig.session, rig.runner, host);
        });
        check("Pillen je Art", pills(v[0]).equals(Arrays.asList("Attribute", "Skript"))
                && pills(v[1]).equals(Arrays.asList("Abschnitte")) && pills(v[2]).equals(Arrays.asList("Wörter"))
                && pills(v[3]).equals(Arrays.asList("Inhalt", "Phrasen")));
        check("Präferenz: Attribute mit Wert", waitFor(() -> v[0].getCurrentResult() != null
                && v[0].getCurrentResult().getRowCount() == 2, 4000) && cell(v[0].getCurrentResult(), 0, 0).equals("COMPOSITE")
                && cell(v[0].getCurrentResult(), 0, 1).equals("GERMAN"));
        ui(() -> v[0].select("Skript"));
        check("Präferenz: Skript zum Neuanlegen", waitFor(() -> !v[0].isCurrentLoading() && v[0].getCurrentEditor() != null
                && v[0].getCurrentEditor().getText().contains("ctx_ddl.create_preference('DEMO_LEXER', 'BASIC_LEXER');"), 4000)
                && v[0].getCurrentEditor().getText().contains("ctx_ddl.set_attribute('DEMO_LEXER', 'MIXED_CASE', 'NO');"));
        check("Section Group: Abschnitte; Stoppliste: Wörter", waitFor(() -> v[1].getCurrentResult() != null
                && v[1].getCurrentResult().getRowCount() == 2 && v[2].getCurrentResult() != null
                && v[2].getCurrentResult().getRowCount() == 3, 4000));
        check("Thesaurus: Inhalt im Format von ctxload", waitFor(() -> !v[3].isCurrentLoading()
                && v[3].getCurrentEditor().getText().contains("SYN LEUCHTFEUER"), 4000));
        ui(() -> v[3].select("Phrasen"));
        check("Thesaurus: Phrasen", waitFor(() -> v[3].getCurrentResult() != null && v[3].getCurrentResult().getRowCount() == 4, 4000));
        ui(() -> {
            for (ObjectView o : v) {
                o.dispose();
            }
        });
        rig.close();
    }

    // ------------------------------------------------------------------ Öffnen

    private static void testRouting() throws Exception {
        System.out.println("Öffnen über Baum und Pille „Indizes“");
        final Rig rig = new Rig();
        final Host host = new Host();
        final String id = rig.prof.getId();
        final DockPane[] dock = new DockPane[1];
        final ObjectViews[] views = new ObjectViews[1];
        final ObjectView[] first = new ObjectView[1];
        ui(() -> {
            dock[0] = new DockPane();
            dock[0].setSize(1200, 700);
            views[0] = new ObjectViews(dock[0], rig.mgr, profileId -> profileId.equals(id) ? rig.runner : null, host);
            first[0] = views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "INDEX", "EDGES_TEXT_IX"));
        });
        check("Ein Index aus „Indizes“ wird erst nachgeschlagen; Text-Index öffnet als Text-Index", first[0] == null && waitFor(
                () -> views[0].getActive() != null && views[0].getActive().getTextInfo() != null, 4000)
                && views[0].getActive().getNode().getType().equals(TextCatalog.INDEX) && views[0].getOpenCount() == 1);
        final ObjectView text = views[0].getActive();
        ui(() -> {
            ObjectView again = views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.INDEX, "EDGES_TEXT_IX"));
            ObjectView viaIndex = views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "INDEX", "EDGES_TEXT_IX"));
            check("Derselbe Index über „Oracle Text“ oder „Indizes“: dieselbe Ansicht", again == text && viaIndex == text
                    && views[0].getOpenCount() == 1);
            views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "INDEX", "PK_NETWORK_EDGES"));
        });
        check("Gewöhnlicher Index: die bisherige Ansicht mit DDL", waitFor(() -> views[0].getOpenCount() == 2
                && views[0].getActive() != text, 4000) && views[0].getActive().getTextInfo() == null
                && pills(views[0].getActive()).equals(Arrays.asList("DDL"))
                && views[0].getActive().getNode().getType().equals("INDEX"));
        ui(() -> views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.INDEX, "GIBT_ES_NICHT")));
        check("Unbekannter Text-Index: Meldung statt Ansicht", waitFor(() -> host.status.toString()
                .contains("Text-Index DEMO.GIBT_ES_NICHT nicht gefunden"), 4000) && views[0].getOpenCount() == 2);

        final ObjectView[] table = new ObjectView[1];
        ui(() -> {
            table[0] = new ObjectView(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "TABLE", "NETWORK_EDGES"),
                    rig.session, rig.runner, host);
            table[0].select("Indizes");
        });
        check("Pille „Indizes“ der Tabelle zeigt den Text-Index mit Indextyp CTXSYS.CONTEXT", waitFor(
                () -> table[0].getCurrentResult() != null && table[0].getCurrentResult().getRowCount() == 3, 4000)
                && cell(table[0].getCurrentResult(), 1, 4).equals("CTXSYS.CONTEXT"));
        ui(() -> check("Doppelklick auf die Zeile öffnet den Index über den Host", table[0].openIndexRow(table[0].getCurrentGrid(), 1)
                && host.opened.size() == 1 && host.opened.get(0).getName().equals("EDGES_TEXT_IX")
                && host.opened.get(0).getType().equals("INDEX") && host.opened.get(0).getOwner().equals("DEMO")
                && !table[0].openIndexRow(table[0].getCurrentGrid(), 7)));
        ui(() -> table[0].dispose());
        rig.close();
    }

    // ------------------------------------------------------------------ Hauptfenster

    /** Bildschirmfoto, wenn {@code -Doradev.shots=Ordner} gesetzt ist. */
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
        final ProfileStore store = new ProfileStore(new File(home, "mw21-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw21.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        check("Nach dem Verbinden steht „Oracle Text“ im Schemabaum", waitFor(
                () -> w[0].getConnectionsView().childLabels(id).contains("Oracle Text"), 6000));
        ui(() -> w[0].getObjects().open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", TextCatalog.INDEX, "FUNK_IX")));
        final ObjectView[] v = new ObjectView[1];
        check("Der Text-Index öffnet in der Mitte", waitFor(() -> {
            v[0] = w[0].getObjects().getActive();
            return v[0] != null && v[0].getTextInfo() != null && v[0].getComponent().isShowing();
        }, 6000) && v[0].getNode().getName().equals("FUNK_IX"));
        ui(() -> {
            w[0].getConnectionsView().expand(id, "Oracle Text");
            w[0].getConnectionsView().expand(id, "Oracle Text", "Text-Indizes");
            w[0].getConnectionsView().expand(id, "Oracle Text", "Präferenzen");
        });
        waitFor(() -> !v[0].isCurrentLoading() && w[0].getConnectionsView().childLabels(id, "Oracle Text", "Präferenzen").size() == 2,
                4000);
        shot(w[0].getFrame().getRootPane(), "oracle_text_uebersicht");
        ui(() -> v[0].select("Wartend/Fehler"));
        waitFor(() -> !v[0].isCurrentLoading(), 4000);
        shot(w[0].getFrame().getRootPane(), "oracle_text_wartend");
        ui(() -> v[0].optimizeScript());
        check("OPTIMIZE-Skript landet in einem neuen Worksheet derselben Verbindung, mit Meldung", waitFor(
                () -> w[0].getSheets().getActive() != null
                && w[0].getSheets().getActive().getEditor().getText().contains("ctx_ddl.optimize_index(idx_name => 'DEMO.FUNK_IX'"), 6000)
                && id.equals(w[0].getSheets().getActive().getProfileId())
                && w[0].getStatusBar().getMessage().startsWith("OPTIMIZE DEMO.FUNK_IX: Das Skript steht in")
                && !db.executed.toString().toLowerCase().contains("optimize_index"));
        ui(() -> w[0].getObjects().open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "TABLE", "NETWORK_EDGES")));
        final ObjectView[] t = new ObjectView[1];
        check("Tabelle öffnen", waitFor(() -> {
            t[0] = w[0].getObjects().getActive();
            return t[0] != null && t[0].getNode().getName().equals("NETWORK_EDGES");
        }, 4000));
        ui(() -> t[0].select("Indizes"));
        waitFor(() -> t[0].getCurrentResult() != null && t[0].getCurrentResult().getRowCount() == 3, 4000);
        ui(() -> t[0].openIndexRow(t[0].getCurrentGrid(), 1));
        check("Doppelklick-Weg aus „Indizes“: der Text-Index öffnet in seiner Ansicht", waitFor(() -> {
            ObjectView a = w[0].getObjects().getActive();
            return a != null && a.getNode().getName().equals("EDGES_TEXT_IX") && a.getTextInfo() != null;
        }, 6000));
        cm.close(session);
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
