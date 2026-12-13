package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitHistory;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitText;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.raster.RasterStyle;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.text.bench.BenchData;
import com.dan.oradev.text.bench.BenchFacetView;
import com.dan.oradev.text.bench.BenchFacets;
import com.dan.oradev.text.bench.BenchSql;
import com.dan.oradev.text.bench.QueryOps;
import com.dan.oradev.text.bench.TextBench;
import com.dan.oradev.text.bench.TextBenches;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 23: Cockpit-Abschnitt „Oracle Text“ (wartend aus Sicht
 * und $C-Tabellen, Größe aus den Segmenten, Fehler, Skripte, Reagenzgläser),
 * Facetten in der Werkbank (RESULT_SET, Klassen, Eingrenzen per Klick, lokal
 * partitionierter Index) und „Farbe nach Spalte“ auf der Karte (Treffer der
 * Werkbank nach Score, wachsendes Ergebnis). Die Datenbank ist ein
 * Stellvertreter; gegen CTX_DEMO und DB02 prüft {@link Phase23Check}.
 */
public final class Phase23SmokeTest {

    private static int passed;
    private static int failed;

    private Phase23SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test23").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        try {
            testPure();
            testFacetsBuild();
            testMapColors();
            testCockpit();
            testFacets();
            testBenchMap();
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
            } else {
                testMainWindow(home);
            }
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Reine Funktionen

    private static void testPure() {
        System.out.println("Cockpit-SQL und Eingrenzungen");
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        // seit Phase 26 mit BESITZER vorn und dem DBA-Weg; der Weg über die eigenen Sichten ist der Ersatz
        check("Abschnitt „Oracle Text“: eigene Sichten als Ersatz (seit Phase 26 mit BESITZER, DBA-Weg davor)",
                s.getColumns().length == 11 && s.getOwnSql().contains("ctx_user_indexes") && s.getOwnSql().contains("ctx_user_pending")
                && s.getOwnSql().contains("ctx_user_index_errors") && !s.getOwnSql().toLowerCase().contains("dba_")
                && !s.getOwnSql().toLowerCase().contains("ctxsys."));
        List<String> ix = Arrays.asList("FUNK_IX", "EDGES_TEXT_IX", "A_IX", "A_IX2");
        check("Hilfstabelle → Index: DR$NAME$X, DR$NAME#0001$X, DR#NAME0001$X, der längste Name gewinnt",
                "EDGES_TEXT_IX".equals(CockpitText.owningIndex("DR$EDGES_TEXT_IX$C", ix))
                && "FUNK_IX".equals(CockpitText.owningIndex("DR$FUNK_IX#0002$C", ix))
                && "FUNK_IX".equals(CockpitText.owningIndex("DR#FUNK_IX0001$C", ix))
                && "A_IX2".equals(CockpitText.owningIndex("DR$A_IX2$I", ix))
                && CockpitText.owningIndex("DR$ANDERER_IX$I", ix) == null);
        String count = CockpitText.countSql(Arrays.asList("DR$EDGES_TEXT_IX$C", "DR$FUNK_IX#0001$C"));
        check("Zählung der $C-Tabellen in einer Abfrage, Namen in Anführungszeichen: " + count,
                count.equals("SELECT 'DR$EDGES_TEXT_IX$C', COUNT(*) FROM \"DR$EDGES_TEXT_IX$C\" UNION ALL "
                        + "SELECT 'DR$FUNK_IX#0001$C', COUNT(*) FROM \"DR$FUNK_IX#0001$C\""));
        String seg = CockpitText.segmentsSql();
        check("Größe: Tabellen, Indizes ohne LOB-Indizes, LOBs samt LOB-Index – kein Segment doppelt",
                seg.contains("FROM user_indexes x") && seg.contains("AND x.index_type <> 'LOB'")
                && seg.contains("s.segment_name IN (l.segment_name, l.index_name)"));
        check("Fehler-Skript liest nur CTX_USER_INDEX_ERRORS", CockpitText.errorsScript("FUNK_IX").contains("FROM ctx_user_index_errors")
                && CockpitText.errorsScript("FUNK_IX").contains("err_index_name = 'FUNK_IX'"));

        String q1 = QueryOps.toggleSdata("Leuchtturm", "SDATA(MEER = 'Ostsee')");
        String q2 = QueryOps.toggleSdata(q1, "SDATA(MEER = 'Ostsee')");
        check("Klick grenzt ein, zweiter Klick hebt auf: " + q1 + " / " + q2,
                q1.equals("Leuchtturm AND SDATA(MEER = 'Ostsee')") && q2.equals("Leuchtturm"));
        String q3 = QueryOps.toggleSdata(q1, "SDATA(MEER = 'Nordsee')");
        check("Ein anderer Wert desselben Abschnitts ersetzt den alten: " + q3, q3.equals("Leuchtturm AND SDATA(MEER = 'Nordsee')"));
        String range = "SDATA(BAUJAHR >= 1900) AND SDATA(BAUJAHR < 2000)";
        String q4 = QueryOps.toggleSdata(q3, range);
        String q5 = QueryOps.toggleSdata(q4, range);
        check("Klassen: zwei Bedingungen kommen und gehen zusammen, andere Abschnitte bleiben: " + q4 + " / " + q5,
                q4.equals("Leuchtturm AND SDATA(MEER = 'Nordsee') AND SDATA(BAUJAHR >= 1900) AND SDATA(BAUJAHR < 2000)")
                && q5.equals("Leuchtturm AND SDATA(MEER = 'Nordsee')"));
        String q6 = QueryOps.toggleSdata("Hallig OR Warft", "SDATA(KREIS = 'NF')");
        check("Ein Kern mit OR kommt in Klammern, beim Aufheben bleibt er stehen: " + q6,
                q6.equals("(Hallig OR Warft) AND SDATA(KREIS = 'NF')")
                && QueryOps.toggleSdata(q6, "SDATA(KREIS = 'NF')").equals("(Hallig OR Warft)")
                && QueryOps.toggleSdata("a, b", "SDATA(X = 1)").equals("(a, b) AND SDATA(X = 1)")
                && QueryOps.toggleSdata("a NOT b", "SDATA(X = 1)").equals("a NOT b AND SDATA(X = 1)"));
        check("Schreibweise egal: Groß/klein und Leerzeichen; Hochkomma im Wert",
                QueryOps.isNarrowedBy("leuchtturm and sdata( meer='Ostsee' )", "SDATA(MEER = 'Ostsee')")
                && !QueryOps.isNarrowedBy("leuchtturm and sdata(meer='ostsee')", "SDATA(MEER = 'Ostsee')")
                && QueryOps.toggleSdata("Kutter AND SDATA(NAME = 'O''Hara (2)')", "SDATA(NAME = 'O''Hara (2)')").equals("Kutter")
                && QueryOps.narrowed("SDATA(X = 1)").getBase().equals("SDATA(X = 1)")
                && QueryOps.narrowed("SDATA(X = 1)").getConditions().isEmpty()
                && QueryOps.narrowed("Strandallee").getConditions().isEmpty());

        String call = BenchSql.facetsCall();
        int binds = call.length() - call.replace("?", "").length();
        check("Facetten-Block: autonom, RESULT_SET je Abschnitt mit Partition, fünf Platzhalter",
                call.contains("PRAGMA AUTONOMOUS_TRANSACTION") && call.contains("ctx_query.result_set(")
                && call.contains("part_name => l_part") && call.contains("<count exact=\"true\"/>")
                && call.contains("'/ctx_result_set/groups/group'") && call.contains("COMMIT;") && binds == 5
                && call.contains("WHEN OTHERS THEN") && call.contains("'!' || CHR(9) || l_sec"));
        check("Abschnittsnamen im Deskriptor nur, wenn sie wie Namen aussehen",
                BenchSql.validSection("MEER") && BenchSql.validSection("baujahr_2") && !BenchSql.validSection("X\"/><y")
                && !BenchSql.validSection("1A") && !BenchSql.validSection(null));
        BenchSql.Prepared p = BenchSql.searchSql(com.dan.oradev.text.bench.BenchIndex.of(new String[] {"DEMO", "ORT_TEXT_IX",
            "CONTEXT", "DEMO", "ORT", "BESCHREIBUNG", "NO", "0"}), com.dan.oradev.text.bench.BenchQuery.of("Hallig"),
                Arrays.asList("ID"), "LAGE", 0, 10);
        check("Suche mit Geometrie: die Spalte kommt vor der ROWID mit", p.getSql().contains("t.\"ID\", t.\"LAGE\" AS GEO__, ROWIDTOCHAR(t.ROWID)"));
    }

    // ------------------------------------------------------------------ Facetten bauen

    private static List<String[]> values(Object... pairs) {
        List<String[]> out = new ArrayList<String[]>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out.add(new String[] {(String) pairs[i], String.valueOf(pairs[i + 1])});
        }
        return out;
    }

    private static List<String> labels(BenchFacets.Facet f) {
        List<String> out = new ArrayList<String>();
        for (BenchFacets.Bar b : f.getBars()) {
            out.add(b.getLabel() + ":" + b.getCount());
        }
        return out;
    }

    private static void testFacetsBuild() {
        System.out.println("Facetten aufbereiten");
        List<String[]> many = new ArrayList<String[]>();
        for (int i = 1; i <= 14; i++) {
            many.add(new String[] {"W" + i, String.valueOf(15 - i)});
        }
        long sum = 0;
        for (String[] v : many) {
            sum += Long.parseLong(v[1]);
        }
        BenchFacets.Facet t = BenchFacets.build("MEER", "VARCHAR2", many, sum + 5);
        check("Text: die zwölf häufigsten, dann „übrige“ und „ohne Wert“ (" + labels(t) + ")", t.getBars().size() == 14
                && t.getBars().get(0).getLabel().equals("W1") && t.getBars().get(0).getCount() == 14
                && t.getBars().get(0).getCondition().equals("SDATA(MEER = 'W1')")
                && t.getBars().get(12).getLabel().equals("übrige") && t.getBars().get(12).getCount() == 3
                && t.getBars().get(12).getCondition() == null && t.getBars().get(13).getLabel().equals("ohne Wert")
                && t.getBars().get(13).getCount() == 5 && t.sum() == sum + 5 && !t.isClasses());
        BenchFacets.Facet q = BenchFacets.build("NAME", "VARCHAR2", values("O'Hara", 2), 2);
        check("Hochkomma im Wert wird verdoppelt", q.getBars().get(0).getCondition().equals("SDATA(NAME = 'O''Hara')"));
        BenchFacets.Facet few = BenchFacets.build("BAUJAHR", "NUMBER", values("1907", 3, "1310", 1), 4);
        check("Wenige Zahlen: je Wert ein Balken, aufsteigend (" + labels(few) + ")", labels(few).equals(Arrays.asList("1310:1", "1907:3"))
                && few.getBars().get(0).getCondition().equals("SDATA(BAUJAHR = 1310)") && !few.isClasses());
        // die 19 Baujahre wie in CTX_DEMO (Leuchtturm): 1907 dreimal
        List<String[]> years = values("1971", 1, "1310", 1, "1497", 1, "1532", 1, "1601", 1, "1668", 1, "1715", 1, "1777", 1,
                "1806", 1, "1830", 1, "1848", 1, "1863", 1, "1877", 1, "1886", 1, "1895", 1, "1907", 3, "1923", 1, "1938", 1, "1952", 1);
        BenchFacets.Facet y = BenchFacets.build("BAUJAHR", "NUMBER", years, 21);
        BenchFacets.Bar last = y.getBars().get(y.getBars().size() - 1);
        check("Viele Zahlen: Klassen mit runden Grenzen, Summe = Treffer (" + labels(y) + ")", y.isClasses() && y.sum() == 21
                && y.getBars().get(0).getLabel().equals("1300–1399") && last.getLabel().equals("1900–1999") && last.getCount() == 7
                && last.getCondition().equals("SDATA(BAUJAHR >= 1900) AND SDATA(BAUJAHR < 2000)"));
        BenchFacets.Facet d = BenchFacets.build("GESENDET", "DATE", values("2025-07-12", 1, "2024-03-01 10:00:00", 1), 2);
        BenchFacets.Facet d2 = BenchFacets.build("GESENDET", "DATE", values("2025-07-12", 1, "2024-03-01", 2), 3);
        check("Daten: Klassen nach Jahren, Grenzen als 'YYYY-MM-DD' (" + labels(d2) + ")", labels(d2).equals(Arrays.asList("2024:2", "2025:1"))
                && d2.getBars().get(0).getCondition().equals("SDATA(GESENDET >= '2024-01-01') AND SDATA(GESENDET < '2025-01-01')")
                && d2.isClasses() && !d.isClasses() && d.getBars().size() == 2);
        BenchFacets.Facet none = BenchFacets.build("HOEHE", "NUMBER", new ArrayList<String[]>(), 6);
        check("Ohne Werte: nur „ohne Wert“", labels(none).equals(Arrays.asList("ohne Wert:6")));
    }

    // ------------------------------------------------------------------ Farbe nach Spalte

    private static ResultCursor scored(double[] scores) throws Exception {
        List<ResultCursor.Column> cols = Arrays.asList(new ResultCursor.Column("Score", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("NAME", "VARCHAR2", Types.VARCHAR),
                new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("LAGE", "MDSYS.SDO_GEOMETRY", Types.STRUCT));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < scores.length; i++) {
            Geometry g = SdoDecoder.decode(FakeDb.sdo(2001, 8307, new double[] {10.8 + 0.01 * i, 54.0 + 0.01 * i}, null, null));
            rows.add(new Cell[] {Double.isNaN(scores[i]) ? Cell.NULL : new Cell(String.valueOf((long) scores[i]), Cell.Kind.NUMBER),
                new Cell("Ort " + i, Cell.Kind.TEXT), new Cell(String.valueOf(i + 1), Cell.Kind.NUMBER), new Cell(g)});
        }
        return ResultCursor.memory("Test", cols, rows);
    }

    private static void testMapColors() throws Exception {
        System.out.println("Karte: Farbe nach Spalte");
        ui(() -> {
            MapModel model = new MapModel();
            ResultCursor c = scored(new double[] {80, 20, Double.NaN, 50});
            MapLayer l = model.show("SQL 1", "SQL 1", c);
            check("Zuerst einfarbig; Zahlenspalten für das Menü ohne Geometrie: " + l.numericColumns(),
                    l.getColorColumn() < 0 && l.colorOf(0).equals(l.getColor()) && l.numericColumns().equals(Arrays.asList(0, 2)));
            check("Farbe nach Score: kleinster Wert am Anfang, größter am Ende des Farbverlaufs, ohne Wert grau",
                    l.setColorBy("Score", RasterStyle.Palette.SPECTRUM) && "Score".equals(l.getColorColumnName())
                    && l.getColorMin() == 20 && l.getColorMax() == 80
                    && l.colorOf(0).equals(RasterStyle.Palette.SPECTRUM.color(1)) && l.colorOf(1).equals(RasterStyle.Palette.SPECTRUM.color(0))
                    && l.colorOf(3).equals(RasterStyle.Palette.SPECTRUM.color(0.5)) && l.colorOf(2).equals(new Color(0x8A9199))
                    && !l.setColorBy("NAME", null) && !l.setColorBy("GIBTSNICHT", null));
            LayerList list = new LayerList(model);
            List<String> menu = new ArrayList<String>();
            for (Object[] a : list.layerActions(l)) {
                if (a != null) {
                    menu.add((String) a[0]);
                }
            }
            check("Menü der Ebene: Einfarbig, Farbe nach jeder Zahlenspalte, Farbverlauf: " + menu,
                    menu.contains("○ Einfarbig") && menu.contains("● Farbe nach Score") && menu.contains("○ Farbe nach ID")
                    && menu.contains("● Farbverlauf Spektrum") && menu.contains("○ Farbverlauf Grau")
                    && list.stateText(l).contains("Farbe nach Score 20–80"));
            l.setColorBy(l.getColorColumn(), RasterStyle.Palette.GRAY);
            MapLayer l2 = model.show("SQL 1", "SQL 1", scored(new double[] {5, 9}));
            check("Neues Ergebnis derselben Quelle behält Spalte und Farbverlauf", l2 != l && "Score".equals(l2.getColorColumnName())
                    && l2.getPalette() == RasterStyle.Palette.GRAY && l2.getColorMax() == 9);
            ResultCursor hinted = scored(new double[] {3, 7});
            hinted.setColorHint("Score");
            MapLayer h = model.show("Textsuche X", "Textsuche X", hinted);
            check("Ergebnis mit Farbhinweis (Werkbank): gleich nach Score im Spektrum",
                    "Score".equals(h.getColorColumnName()) && h.getPalette() == RasterStyle.Palette.SPECTRUM);
            h.setColorBy(-1, null);
            ResultCursor again = scored(new double[] {1, 2});
            again.setColorHint("Score");
            MapLayer h2 = model.show("Textsuche X", "Textsuche X", again);
            check("„Einfarbig“ gewählt: die nächste Suche bleibt einfarbig", h2.getColorColumn() < 0);
            List<Cell[]> more = new ArrayList<Cell[]>();
            more.add(new Cell[] {new Cell("90", Cell.Kind.NUMBER), new Cell("x", Cell.Kind.TEXT), new Cell("9", Cell.Kind.NUMBER),
                new Cell(SdoDecoder.decode(FakeDb.sdo(2001, 8307, new double[] {11.0, 54.2}, null, null)))});
            l2.getCursor().appendRows(more);
            check("Wachsendes Ergebnis: Ebene wächst mit, Spanne der Farbe passt sich an",
                    l2.getFeatureCount() == 3 && l2.getColorMax() == 90);
        });
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class CockpitHost implements CockpitView.Host {
        SqlRunner runner;
        final List<String> scripts = Collections.synchronizedList(new ArrayList<String>());
        final List<String> opened = new ArrayList<String>();
        String status = "";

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
        public String schema() { return "DEMO"; }

        @Override
        public void openTextIndex(String owner, String name) {
            opened.add("Objekt " + owner + "." + name);
        }

        @Override
        public void openTextBench(String owner, String name) {
            opened.add("Werkbank " + owner + "." + name);
        }
    }

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        return cm.open(profile(name, "demo"), "x".toCharArray());
    }

    private static String cell(List<String[]> rows, String index, String column) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        for (String[] r : rows) {
            if (index.equals(r[s.column("INDEX")])) {
                return r[s.column(column)];
            }
        }
        return null;
    }

    private static boolean executed(FakeDb db, String part) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.toUpperCase().contains(part) && !s.toUpperCase().startsWith("SELECT")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void testCockpit() throws Exception {
        System.out.println("Cockpit: Oracle Text");
        final FakeDb db = new FakeDb();
        db.text = true;
        final CockpitHost host = new CockpitHost();
        host.runner = new SqlRunner(open(db, "DEMO lokal"));
        final CockpitView[] v = new CockpitView[1];
        final JFrame[] f = new JFrame[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            f[0] = new JFrame();
            f[0].setContentPane(v[0]);
            f[0].setSize(1500, 900);
            f[0].setVisible(true);
            v[0].refresh();
        });
        check("Alle sieben Abschnitte gelesen", waitFor(() -> !v[0].isLoading(), 8000));
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            check("Fünf eigene Text-Indizes über die eigenen Sichten (seit Phase 26 als Ersatz markiert) (" + rows.size() + ")",
                    rows.size() == 5 && v[0].isOwnView(CockpitSection.Kind.TEXT) && !v[0].isHidden(CockpitSection.Kind.TEXT)
                    && v[0].getProblem(CockpitSection.Kind.TEXT) == null);
            check("Wartend = CTX_USER_PENDING + Zeilen der $C-Tabellen (EDGES 1+2, FUNK 0+3+0): "
                    + cell(rows, "EDGES_TEXT_IX", "WARTEND") + ", " + cell(rows, "FUNK_IX", "WARTEND"),
                    "3".equals(cell(rows, "EDGES_TEXT_IX", "WARTEND")) && "3".equals(cell(rows, "FUNK_IX", "WARTEND"))
                    && "0".equals(cell(rows, "REGEL_IX", "WARTEND")));
            check("Größe aus USER_SEGMENTS über alle DR$-Tabellen des Index, fremde DR$-Tabellen nicht: "
                    + cell(rows, "EDGES_TEXT_IX", "GROESSE_MB") + ", " + cell(rows, "FUNK_IX", "GROESSE_MB") + ", "
                    + cell(rows, "WETTER_CAT_IX", "GROESSE_MB") + ", " + cell(rows, "REGEL_IX", "GROESSE_MB"),
                    "1.1".equals(cell(rows, "EDGES_TEXT_IX", "GROESSE_MB")) && "0.6".equals(cell(rows, "FUNK_IX", "GROESSE_MB"))
                    && "0.1".equals(cell(rows, "WETTER_CAT_IX", "GROESSE_MB")) && cell(rows, "REGEL_IX", "GROESSE_MB") == null);
            v[0].select(CockpitSection.Kind.TEXT);
            v[0].setPictureVisible(true);
            check("Pille: Zahl, wartend, mit Fehlern: " + v[0].getPills().getInfo(),
                    v[0].getPills().getInfo().startsWith("5 eigene Text-Indizes · 6 wartend · 1 mit Fehlern · Stand ")
                    && v[0].getTextNote() == null);
            check("Knöpfe: „Skript: SYNC“, „Skript: OPTIMIZE“, „Fehler ansehen“", v[0].getActionButton().isVisible()
                    && v[0].getActionButton().getText().equals("Skript: SYNC") && v[0].getOptimizeButton().isVisible()
                    && v[0].getErrorsButton().isVisible());
            CockpitHistory.Point last = v[0].getHistory().last();
            check("Verlauf merkt die wartenden Zeilen", last != null && v[0].getHistory().knowsText() && last.getTextWaiting() == 6);
        });
        final CockpitPictures.Text[] pic = new CockpitPictures.Text[1];
        check("Bild: ein Reagenzglas je Index, Fehler zuerst, dann die meisten wartenden", waitFor(() -> {
            pic[0] = (CockpitPictures.Text) v[0].getPicture(CockpitSection.Kind.TEXT);
            return pic[0] != null && pic[0].getTubeNames().size() == 5;
        }, 4000) && pic[0].getTubeNames().equals(Arrays.asList("FUNK_IX", "EDGES_TEXT_IX", "REGEL_IX", "SCHIFF_JSON_IX", "WETTER_CAT_IX")));
        ui(() -> {
            double funk = pic[0].getTubes().getModel().getTube(0).getValue();
            double edges = pic[0].getTubes().getModel().getTube(1).getValue();
            check("Füllung = Anteil wartend an den Dokumenten (FUNK 3/3, EDGES 3/8): " + funk + ", " + edges + "; " + pic[0].describe(),
                    funk == 100 && edges == 37.5 && pic[0].getTubes().getModel().getTube(2).getValue() == 0
                    && pic[0].getLegend().getInfo().equals("5 Text-Indizes · 6 wartend · 1 mit Fehlern"));
            v[0].getGrid().selectRow(1);
            v[0].runAction();
            v[0].runOptimize();
            v[0].runErrors();
        });
        check("SYNC und OPTIMIZE je Partition, Fehler-Abfrage: nur ins Worksheet, ausgeführt wird nichts",
                waitFor(() -> host.scripts.size() == 3, 4000) && scriptWith(host, "SYNC FUNK_IX", "part_name => 'P1'", "part_name => 'P2'")
                && scriptWith(host, "OPTIMIZE FUNK_IX", "ctx_ddl.optimize_index") && scriptWith(host, "Fehler von FUNK_IX", "ctx_user_index_errors")
                && !executed(db, "SYNC_INDEX") && !executed(db, "OPTIMIZE_INDEX") && !host.runner.hasOpenTransaction());
        ui(() -> {
            v[0].openText(0, false);
            v[0].openText(1, true);
            check("Doppelklick: Objektansicht, Kontextmenü: Werkbank (" + host.opened + ")",
                    host.opened.equals(Arrays.asList("Objekt DEMO.EDGES_TEXT_IX", "Werkbank DEMO.FUNK_IX")));
        });
        shot(f[0].getRootPane(), "cockpit_oracle_text");

        db.cRows.put("DR$EDGES_TEXT_IX$C", 0);
        db.text = false;
        ui(() -> v[0].refresh());
        check("Ohne eigene Text-Indizes: leerer Abschnitt mit Hinweis, Bild mit Satz", waitFor(() -> !v[0].isLoading(), 8000)
                && v[0].getRows(CockpitSection.Kind.TEXT).isEmpty() && v[0].getPills().getInfo().startsWith("keine eigenen Text-Indizes")
                && pic[0].getNote() != null && pic[0].getNote().startsWith("Keine eigenen Text-Indizes"));
        db.text = true;
        db.textViewsMissing = true;
        ui(() -> v[0].refresh());
        check("CTX_USER_INDEXES nicht zu sehen (ORA-00942): kein Fehler, sondern Hinweis", waitFor(() -> !v[0].isLoading(), 8000)
                && v[0].getRows(CockpitSection.Kind.TEXT).isEmpty() && v[0].isHidden(CockpitSection.Kind.TEXT)
                && v[0].getProblem(CockpitSection.Kind.TEXT) == null
                && v[0].getPills().getInfo().startsWith("Oracle Text ist für diesen Benutzer nicht zu sehen"));
        ui(() -> {
            f[0].dispose();
        });
        host.runner.shutdown();
    }

    private static boolean scriptWith(CockpitHost host, String title, String... parts) {
        synchronized (host.scripts) {
            for (String s : host.scripts) {
                boolean all = s.startsWith(title + "\n");
                for (String p : parts) {
                    all &= s.contains(p);
                }
                if (all) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Facetten in der Werkbank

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

    private static List<String> sdata(BenchData.Meta m) {
        List<String> out = new ArrayList<String>();
        for (String[] s : m.getSdata()) {
            out.add(s[0] + " " + s[1]);
        }
        return out;
    }

    private static int resultSets(FakeDb db) {
        int n = 0;
        synchronized (db.executed) {
            for (String s : db.executed) {
                n += s.contains("ctx_query.result_set(") ? 1 : 0;
            }
        }
        return n;
    }

    private static void testFacets() throws Exception {
        System.out.println("Werkbank: Facetten");
        final Rig rig = new Rig();
        final Host host = new Host();
        final TextBench b = bench(rig, host);
        ui(() -> {
            check("SDATA-Abschnitte aus CTX_USER_INDEX_SECTIONS, ohne NDATA: " + sdata(b.getMeta()),
                    sdata(b.getMeta()).equals(Arrays.asList("LAENGE NUMBER", "NAME VARCHAR2")) && "GEOMETRY".equals(b.getMeta().getGeometry()));
            check("Pille „Facetten“ gleich nach der Vorschau", b.getDetailLabels().subList(0, 5).equals(Arrays.asList(TextBench.P_PREVIEW,
                    TextBench.P_FACETS, TextBench.P_TOKENS, TextBench.P_EXPLAIN, TextBench.P_SUGGEST)));
            b.selectDetail(TextBench.P_FACETS);
            check("Vor der ersten Suche: ein Satz statt Balken", b.getFacetView().getFacets().isEmpty()
                    && b.getFacetView().getInfo().startsWith("Erst suchen"));
        });
        final BenchFacetView fv = b.getFacetView();
        search(b, "Strand%");
        check("Nach der Suche: je SDATA-Abschnitt ein Diagramm (" + fv.getInfo() + ")", waitFor(() -> fv.getFacets().size() == 2, 4000)
                && fv.getInfo().startsWith("2 SDATA-Abschnitte · 4 Treffer · Klick auf einen Balken")
                && fv.getChart("NAME") != null && fv.getChart("LAENGE") != null);
        ui(() -> {
            BenchFacets.Facet name = fv.getFacets().get(1);
            BenchFacets.Facet len = fv.getFacets().get(0);
            check("NAME: Strandallee 3, Strandweg 1; LAENGE: vier Werte aufsteigend (" + labels(name) + ", " + labels(len) + ")",
                    labels(name).equals(Arrays.asList("Strandallee:3", "Strandweg:1"))
                    && labels(len).equals(Arrays.asList("45.25:1", "60:1", "80:1", "120.5:1"))
                    && fv.getCaption("NAME").equals("NAME · 2 Werte") && fv.getChart("NAME").getSelectedCategory() < 0);
            check("Facetten über einen autonomen Block, ohne offene Transaktion", resultSets(rig.db) == 1 && !rig.runner.hasOpenTransaction());
            fv.click("NAME", 0);
        });
        check("Klick auf „Strandallee“: Bedingung hängt an der Abfrage, neue Suche, Balken hervorgehoben",
                waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 3 && fv.getFacets().size() == 2
                        && fv.getChart("NAME").getSelectedCategory() == 0, 4000)
                && b.getQueryField().getText().equals("Strand% AND SDATA(NAME = 'Strandallee')")
                && fv.getCaption("NAME").equals("NAME · 1 Wert · nur Strandallee") && fv.getInfo().contains("eingegrenzt")
                && b.getCurrentDetail().equals(TextBench.P_FACETS));
        ui(() -> fv.finishAnimation());
        shot(b.getRootPane(), "werkbank_facetten");
        ui(() -> fv.click("LAENGE", 0));
        check("Zweiter Abschnitt dazu: beide Bedingungen (" + b.getQueryField().getText() + ")",
                waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 1 && fv.getFacets().size() == 2
                        && fv.getChart("LAENGE").getSelectedCategory() == 0, 4000)
                && b.getQueryField().getText().equals("Strand% AND SDATA(NAME = 'Strandallee') AND SDATA(LAENGE = 45.25)"));
        ui(() -> fv.click("NAME", 0));
        check("Erneuter Klick hebt nur diese Eingrenzung auf (" + b.getQueryField().getText() + ")",
                waitFor(() -> b.getQueryField().getText().equals("Strand% AND SDATA(LAENGE = 45.25)") && !b.isBusy()
                        && b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 1, 4000));
        ui(() -> b.selectIndex("FUNK_IX"));
        waitFor(() -> b.getMeta() != null && b.getIndex().getName().equals("FUNK_IX") && !b.isBusy(), 4000);
        ui(() -> {
            check("Lokal partitioniert: COLUMN SDATA zählt nicht, das Datum schon: " + sdata(b.getMeta()),
                    sdata(b.getMeta()).equals(Arrays.asList("GESENDET DATE")) && b.getMeta().getGeometry() == null
                    && b.getDetailLabels().contains(TextBench.P_FACETS));
            b.selectDetail(TextBench.P_FACETS);
        });
        final int before = resultSets(rig.db);
        search(b, "Seenot");
        check("RESULT_SET je Partition, Werte zusammengezählt: Jahre 2024 und 2025 (" + fv.getInfo() + ")",
                waitFor(() -> fv.getFacets().size() == 1 && labels(fv.getFacets().get(0)).equals(Arrays.asList("2024:1", "2025:1")), 4000)
                && resultSets(rig.db) == before + 2 && fv.getInfo().contains("2 Treffer") && executedWith(rig.db, "result_set", "P2024")
                && executedWith(rig.db, "result_set", "P2025"));
        ui(() -> fv.click("GESENDET", 1));
        check("Klick auf 2025: Bereich als zwei SDATA-Bedingungen (" + b.getQueryField().getText() + ")",
                waitFor(() -> b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 1 && !b.isBusy(), 4000)
                && b.getQueryField().getText().equals("Seenot AND SDATA(GESENDET >= '2025-01-01') AND SDATA(GESENDET < '2026-01-01')"));
        ui(() -> fv.click("GESENDET", 5));
        ui(() -> b.selectIndex("EDGES_TEXT_IX"));
        waitFor(() -> b.getMeta() != null && b.getIndex().getName().equals("EDGES_TEXT_IX") && !b.isBusy(), 4000);
        rig.db.facetFailSection = "LAENGE";
        ui(() -> b.selectDetail(TextBench.P_FACETS));
        search(b, "Strandallee");
        check("Ein Abschnitt nicht zählbar: sein Grund statt der Balken, die anderen zählen (" + fv.getInfo() + ")",
                waitFor(() -> fv.getFacets().size() == 2, 4000) && fv.getFacets().get(0).getProblem() != null
                && fv.getFacets().get(0).getProblem().contains("DRG-10873") && fv.getCaption("LAENGE").equals("LAENGE · nicht zählbar")
                && labels(fv.getFacets().get(1)).equals(Arrays.asList("Strandallee:3"))
                && fv.getInfo().endsWith("1 Abschnitt nicht zählbar") && !fv.isError());
        rig.db.facetFailSection = null;
        ui(() -> b.selectIndex("FUNK_IX"));
        waitFor(() -> b.getMeta() != null && b.getIndex().getName().equals("FUNK_IX") && !b.isBusy(), 4000);
        ui(() -> b.selectDetail(TextBench.P_FACETS));
        rig.db.facetError = "ORA-20000: Oracle Text-Fehler:\nDRG-10837: Abschnitt GESENDET ist kein SDATA-Abschnitt";
        search(b, "Sturm");
        check("Fehler von RESULT_SET: Hinweis in der Pille, die Suche selbst läuft (" + fv.getInfo() + ")",
                waitFor(() -> fv.isError(), 4000) && fv.getInfo().startsWith("Facetten nicht möglich: ") && fv.getInfo().contains("DRG-10837")
                && b.getGrid().getResult() != null && b.getGrid().getResult().getRowCount() == 1);
        ui(() -> b.selectIndex("WETTER_CAT_IX"));
        check("CATSEARCH: keine Facetten", waitFor(() -> b.getMeta() != null && b.getIndex().getName().equals("WETTER_CAT_IX"), 4000)
                && !b.getDetailLabels().contains(TextBench.P_FACETS));
        ui(() -> SwingUtilities.getWindowAncestor(b).dispose());
        rig.close();
    }

    private static boolean executedWith(FakeDb db, String... parts) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                boolean all = true;
                for (String p : parts) {
                    all &= s.contains(p);
                }
                if (all) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Treffer auf der Karte

    private static void testBenchMap() throws Exception {
        System.out.println("Werkbank: Treffer mit Geometrie");
        final Rig rig = new Rig();
        final TextBench b = bench(rig, new Host());
        search(b, "Strandallee");
        ui(() -> {
            ResultCursor c = b.getHitCursor();
            check("Treffer tragen die Geometrie und den Farbhinweis „Score“", c != null && c.geometryColumn() == 4
                    && "Score".equals(c.getColorHint()) && c.getRow(0)[4].getGeometry() != null);
        });
        final ResultCursor first = b.getHitCursor();
        check("Ausschnitte kommen in dasselbe Ergebnis (kein neues Grid-Ergebnis)", waitFor(() -> b.getHitCursor().getRowCount() == 3
                && b.getHitCursor().getRow(0)[3].getText().contains("«Strandallee»"), 4000) && b.getHitCursor() == first
                && b.getGrid().getResult() == first);
        search(b, "alle");
        final ResultCursor big = b.getHitCursor();
        final MapModel model = new MapModel();
        final MapLayer[] layer = new MapLayer[1];
        ui(() -> {
            layer[0] = model.show(b.resultName(), b.resultName(), big);
            check("Erste Seite auf der Karte, nach Score gefärbt (" + layer[0].getFeatureCount() + ")",
                    layer[0].getFeatureCount() == BenchData.PAGE && "Score".equals(layer[0].getColorColumnName())
                    && layer[0].colorOf(0).equals(RasterStyle.Palette.SPECTRUM.color(1)));
            b.getGrid().selectRow(5);
            b.more();
        });
        check("„Weitere“: dasselbe Ergebnis wächst, die Ebene wächst mit, die Auswahl bleibt", waitFor(() ->
                b.getHitCursor().getRowCount() == 2 * BenchData.PAGE, 4000) && b.getHitCursor() == big && model.find(b.resultName()) == layer[0]
                && layer[0].getFeatureCount() == 2 * BenchData.PAGE && b.getSelectedHit() == 5);
        rig.db.noGeometryRows.add("2");
        search(b, "Strandallee");
        ui(() -> {
            ResultCursor c = b.getHitCursor();
            check("Zeile ohne Geometrie: Treffer bleibt, ohne Punkt", c.getRowCount() == 3 && c.getRow(1)[4].getGeometry() == null
                    && c.getRow(0)[4].getGeometry() != null);
            SwingUtilities.getWindowAncestor(b).dispose();
        });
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
        final ProfileStore store = new ProfileStore(new File(home, "mw23-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final File sf = new File(home, "mw23.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1700, 1050));
            w[0].show();
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        ui(() -> w[0].getBefehle().finde("view.cockpit").ausfuehren());
        final CockpitView cv = w[0].getCockpitView();
        check("Cockpit liest „Oracle Text“", waitFor(() -> !cv.isLoading() && cv.getRows(CockpitSection.Kind.TEXT).size() == 5, 6000));
        ui(() -> {
            cv.select(CockpitSection.Kind.TEXT);
            cv.setPictureVisible(true);
        });
        shot(w[0].getFrame().getRootPane(), "cockpit_text_hauptfenster");
        ui(() -> cv.openText(0, false));
        final ObjectView[] ov = new ObjectView[1];
        check("Doppelklick im Cockpit öffnet die Objektansicht des Text-Index", waitFor(() -> {
            ov[0] = w[0].getObjects().getActive();
            return ov[0] != null && ov[0].getTextInfo() != null;
        }, 6000) && ov[0].getTextInfo().getName().equals("EDGES_TEXT_IX"));
        ui(() -> cv.openText(0, true));
        final TextBenches tb = w[0].getTextBenches();
        check("Kontextmenü „In der Textsuche-Werkbank“ öffnet die Werkbank mit dem Index", waitFor(() -> tb.getActive() != null
                && tb.getActive().getMeta() != null && tb.getActive().getIndex().getName().equals("EDGES_TEXT_IX"), 6000));
        final TextBench b = tb.getActive();
        search(b, "Strand%");
        ui(() -> b.selectDetail(TextBench.P_FACETS));
        waitFor(() -> b.getFacetView().getFacets().size() == 2, 4000);
        ui(() -> b.getFacetView().finishAnimation());
        shot(w[0].getFrame().getRootPane(), "werkbank_facetten_hauptfenster");
        ui(() -> w[0].getMapLink().show(b.getGrid().getResult(), b.resultName()));
        final MapLayer[] l = new MapLayer[1];
        check("Knopf „Karte“: Ebene „Textsuche EDGES_TEXT_IX“, nach Score gefärbt", waitFor(() -> {
            l[0] = w[0].getMapView().getModel().find("Textsuche EDGES_TEXT_IX");
            return l[0] != null;
        }, 4000) && "Score".equals(l[0].getColorColumnName()) && l[0].getFeatureCount() == 4
                && w[0].getMapView().getLayerList().stateText(l[0]).contains("Farbe nach Score"));
        shot(w[0].getFrame().getRootPane(), "karte_score");
        ui(() -> b.getFacetView().click("NAME", 0));
        check("Neue Suche ersetzt die Ebene, die Färbung bleibt", waitFor(() -> {
            MapLayer n = w[0].getMapView().getModel().find("Textsuche EDGES_TEXT_IX");
            return n != null && n != l[0] && n.getFeatureCount() == 3;
        }, 4000) && "Score".equals(w[0].getMapView().getModel().find("Textsuche EDGES_TEXT_IX").getColorColumnName()));
        final boolean attached = w[0].getMapLink().getExportButton(b.getGrid()) != null;
        cm.close(session);
        ui(() -> {
            check("Trennen schließt die Werkbank und meldet ihr Grid bei der Karte ab, die Ebene bleibt",
                    attached && w[0].getMapLink().getExportButton(b.getGrid()) == null && w[0].getTextBenches().getOpenCount() == 0
                    && w[0].getMapView().getModel().find("Textsuche EDGES_TEXT_IX") != null);
            w[0].shutdown();
        });
        ui(() -> w[0].getFrame().dispose());
    }
}
