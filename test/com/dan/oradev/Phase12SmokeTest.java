package com.dan.oradev;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fbutton.FButton;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.ficons.custom.FIconCustomChart;
import com.dan.fpiechart.DefaultFPieChartModel;
import com.dan.fpiechart.FPieChart;
import com.dan.fpiechart.FPieChartSlice;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.chart.ChartAgg;
import com.dan.oradev.chart.ChartBasis;
import com.dan.oradev.chart.ChartBucket;
import com.dan.oradev.chart.ChartData;
import com.dan.oradev.chart.ChartFaces;
import com.dan.oradev.chart.ChartKind;
import com.dan.oradev.chart.ChartLoader;
import com.dan.oradev.chart.ChartSpec;
import com.dan.oradev.chart.ChartSql;
import com.dan.oradev.chart.ChartView;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 12: Vorschlag aus den Spalten, Rechenkern, die
 * verdichtende Abfrage, Auswahl und Klick in den drei ergänzten
 * FStyle-Diagrammen, die Diagramm-Ansicht im Hauptfenster samt Kopplung an
 * Grid und Karte. Die Datenbank ist ein Stellvertreter, der die verdichtende
 * Abfrage wirklich ausrechnet; gegen die echte prüft {@link Phase12Check}.
 */
public final class Phase12SmokeTest {

    private static int passed;
    private static int failed;

    private Phase12SmokeTest() { }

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

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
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

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test12").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testAdvisor();
        testCompute();
        testSql();
        testLoader();
        testCharts();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Hilfen

    private static ResultCursor.Column col(String name, int type) {
        String tn = type == Types.NUMERIC ? "NUMBER" : type == Types.TIMESTAMP ? "DATE" : type == Types.STRUCT ? "MDSYS.SDO_GEOMETRY"
                : type == Types.CLOB ? "CLOB" : "VARCHAR2";
        return new ResultCursor.Column(name, tn, type);
    }

    private static Cell num(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.NUMBER);
    }

    private static Cell txt(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.TEXT);
    }

    private static Cell day(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.DATE);
    }

    private static ResultCursor cursor(List<ResultCursor.Column> cols, Cell[]... rows) {
        return ResultCursor.memory("test12", cols, Arrays.asList(rows));
    }

    /** ID, ORT, UMSATZ, KOSTEN, TAG: n Zeilen über {@code orte} Orte und zwölf Monate. */
    private static ResultCursor sales(int n, int orte) {
        String[] names = {"Niendorf", "Timmendorfer Strand", "Scharbeutz", "Travemünde", "Neustadt", "Grömitz", "Haffkrug",
            "Sierksdorf", "Pelzerhaken", "Kellenhusen", "Dahme", "Heiligenhafen", "Fehmarn", "Lübeck"};
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < n; i++) {
            rows.add(new Cell[] {num(String.valueOf(i + 1)), txt(names[i % orte]), num(String.valueOf(100 + (i * 37) % 400)),
                num(String.valueOf(40 + (i * 53) % 260)), day(String.format("2026-%02d-%02d", 1 + (i % 12), 1 + (i % 27)))});
        }
        return ResultCursor.memory("test12", Arrays.asList(col("ID", Types.NUMERIC), col("ORT", Types.VARCHAR),
                col("UMSATZ", Types.NUMERIC), col("KOSTEN", Types.NUMERIC), col("TAG", Types.TIMESTAMP)), rows);
    }

    private static ChartSpec spec(ChartKind kind, int category, ChartAgg agg, int... values) {
        ChartSpec s = new ChartSpec();
        s.setKind(kind);
        s.setCategory(category);
        s.setAgg(agg);
        s.setValues(values);
        return s;
    }

    private static ChartData local(ResultCursor c, ChartSpec s, int... selection) {
        final ChartData[] out = new ChartData[1];
        ChartLoader.load(c, s, selection, null, null, d -> out[0] = d);
        return out[0];
    }

    private static String cats(ChartData d) {
        return Arrays.toString(d.getCategories());
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    // ------------------------------------------------------------------ Vorschlag

    private static void testAdvisor() {
        System.out.println("Vorschlag aus den Spalten");
        ResultCursor few = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("EINWOHNER", Types.NUMERIC)),
                new Cell[] {txt("Niendorf"), num("1900")}, new Cell[] {txt("Scharbeutz"), num("11000")},
                new Cell[] {txt("Travemünde"), num("13500")}, new Cell[] {txt("Haffkrug"), num("1600")});
        ChartSpec a = ChartAdvisor.suggest(few);
        check("Text und eine Zahl, wenige eindeutige Zeilen: Prisma, jede Zeile für sich: " + a, a.getKind() == ChartKind.PRISMA
                && a.getCategory() == 0 && Arrays.equals(a.getValues(), new int[] {1}) && a.getAgg() == ChartAgg.KEINE);

        ChartSpec b = ChartAdvisor.suggest(sales(120, 14));
        check("Wiederholte Kategorie und zwei Messwerte: Balken, Summe; die ID ist kein Messwert: " + b, b.getKind() == ChartKind.BALKEN
                && b.getCategory() == 1 && Arrays.equals(b.getValues(), new int[] {2, 3}) && b.getAgg() == ChartAgg.SUMME);

        ResultCursor time = cursor(Arrays.asList(col("TAG", Types.TIMESTAMP), col("PEGEL", Types.NUMERIC)),
                new Cell[] {day("2026-07-01"), num("501")}, new Cell[] {day("2026-07-02"), num("497")},
                new Cell[] {day("2026-07-03"), num("512")});
        ChartSpec t = ChartAdvisor.suggest(time);
        check("Datum und Zahl: Kurve je Tag, ohne Verdichtung: " + t, t.getKind() == ChartKind.KURVE && t.getCategory() == 0
                && t.getBucket() == ChartBucket.TAG && t.getAgg() == ChartAgg.KEINE);

        List<Cell[]> many = new ArrayList<Cell[]>();
        for (int i = 0; i < 400; i++) {
            many.add(new Cell[] {day(String.format("%04d-%02d-%02d 08:%02d:00", 2020 + i / 80, 1 + (i % 12), 1 + (i % 28), i % 60)),
                num(String.valueOf(i))});
        }
        ChartSpec y = ChartAdvisor.suggest(ResultCursor.memory("t", Arrays.asList(col("ZEIT", Types.TIMESTAMP),
                col("WERT", Types.NUMERIC)), many));
        check("Fünf Jahre Zeitpunkte: Kurve je Monat, als Summe: " + y, y.getKind() == ChartKind.KURVE
                && y.getBucket() == ChartBucket.MONAT && y.getAgg() == ChartAgg.SUMME);

        ResultCursor noNumber = cursor(Arrays.asList(col("OBJECT_ID", Types.NUMERIC), col("OBJECT_TYPE", Types.VARCHAR),
                col("STATUS", Types.VARCHAR)), new Cell[] {num("1"), txt("TABLE"), txt("VALID")},
                new Cell[] {num("2"), txt("TABLE"), txt("VALID")}, new Cell[] {num("3"), txt("VIEW"), txt("INVALID")});
        ChartSpec n = ChartAdvisor.suggest(noNumber);
        check("Kein Messwert: Es wird gezählt, je Wert der ersten Textspalte mit Wiederholungen: " + n, n.getAgg() == ChartAgg.ANZAHL
                && n.getCategory() == 1 && n.getValues().length == 0 && n.getKind() == ChartKind.PRISMA);

        ResultCursor monthText = cursor(Arrays.asList(col("MONAT", Types.VARCHAR), col("UMSATZ", Types.NUMERIC)),
                new Cell[] {txt("2026-01"), num("10")}, new Cell[] {txt("2026-02"), num("12")}, new Cell[] {txt("2026-03"), num("9")});
        check("Text, der wie Monate aussieht, wird eine Kurve", ChartAdvisor.suggest(monthText).getKind() == ChartKind.KURVE);

        ResultCursor geo = cursor(Arrays.asList(col("GEOMETRY", Types.STRUCT), col("BEMERKUNG", Types.CLOB)),
                new Cell[] {new Cell("Linie", Cell.Kind.OBJECT), new Cell("x", Cell.Kind.LOB)});
        check("Nur Geometrie und CLOB: kein Diagramm; ein leeres Ergebnis ebenso", !ChartAdvisor.chartable(geo)
                && ChartAdvisor.suggest(geo) == null && !ChartAdvisor.chartable(ResultCursor.memory("t", Arrays.asList(
                col("A", Types.NUMERIC)), new ArrayList<Cell[]>())) && !ChartAdvisor.chartable(null));
        check("Schlüsselspalten erkennt der Name: ID, …_ID, JAHR ja; UMSATZ nein", ChartAdvisor.keyLike(col("ID", Types.NUMERIC))
                && ChartAdvisor.keyLike(col("KUNDEN_ID", Types.NUMERIC)) && ChartAdvisor.keyLike(col("Jahr", Types.NUMERIC))
                && !ChartAdvisor.keyLike(col("UMSATZ", Types.NUMERIC)));
    }

    // ------------------------------------------------------------------ Rechenkern

    private static void testCompute() {
        System.out.println("Rechenkern");
        ResultCursor c = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("UMSATZ", Types.NUMERIC), col("KOSTEN", Types.NUMERIC)),
                new Cell[] {txt("Niendorf"), num("10"), num("4")}, new Cell[] {txt("Scharbeutz"), num("30"), num("7.5")},
                new Cell[] {txt("Niendorf"), num("5"), num(null)}, new Cell[] {txt(null), num("2"), num("1")},
                new Cell[] {txt("Scharbeutz"), num("20.5"), num(".5")}, new Cell[] {txt("Haffkrug"), num(null), num("3")});
        ChartData sum = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1, 2));
        check("Summe je Ort, größte zuerst; NULL ist eine eigene Kategorie: " + cats(sum) + " " + Arrays.toString(sum.getValues(0)),
                cats(sum).equals("[Scharbeutz, Niendorf, (null), Haffkrug]") && Arrays.equals(sum.getValues(0), new double[] {50.5, 15, 2, 0})
                && Arrays.equals(sum.getValues(1), new double[] {8, 4, 1, 3}) && sum.getTitle().equals("Summe UMSATZ, KOSTEN je ORT")
                && sum.getNote().equals("ganzes Ergebnis, 6 Zeilen"));
        check("Jede Kategorie kennt ihre Zeilen, jede Zeile ihre Kategorie", Arrays.equals(sum.getRows(0), new int[] {1, 4})
                && Arrays.equals(sum.getRows(1), new int[] {0, 2}) && Arrays.equals(sum.getRows(2), new int[] {3})
                && sum.categoryOfRow(4) == 0 && sum.categoryOfRow(5) == 3 && sum.categoryOfRow(99) == -1);
        ChartData avg = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.MITTEL, 2));
        ChartData cnt = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.ANZAHL, 2));
        ChartData min = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.MINIMUM, 1));
        ChartData max = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.MAXIMUM, 1));
        check("Mittelwert, Anzahl, Minimum, Maximum lassen NULL aus wie die Datenbank", avg.getValue(0, avg.indexOf("Scharbeutz")) == 4
                && avg.getValue(0, avg.indexOf("Niendorf")) == 4 && cnt.getValue(0, cnt.indexOf("Niendorf")) == 1
                && cnt.getValue(0, cnt.indexOf("Scharbeutz")) == 2 && min.getValue(0, min.indexOf("Scharbeutz")) == 20.5
                && max.getValue(0, max.indexOf("Niendorf")) == 10 && max.getValue(0, max.indexOf("Haffkrug")) == 0);
        ChartData rows = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.ANZAHL));
        check("Ohne Zahlenspalte zählt das Diagramm Zeilen: " + rows.getTitle(), rows.getTitle().equals("Anzahl je ORT")
                && rows.getSeriesName(0).equals("Anzahl") && rows.getValue(0, rows.indexOf("Niendorf")) == 2
                && rows.getValue(0, rows.indexOf("(null)")) == 1);
        ChartData single = local(c, spec(ChartKind.BALKEN, 0, ChartAgg.KEINE, 1));
        check("Zeilen einzeln: Reihenfolge des Ergebnisses, eine Kategorie je Zeile", single.getCategoryCount() == 6
                && cats(single).startsWith("[Niendorf, Scharbeutz, Niendorf, (null),") && single.getValue(0, 2) == 5
                && Arrays.equals(single.getRows(2), new int[] {2}) && single.getTitle().equals("UMSATZ je ORT"));
        ChartData total = local(c, spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, 1));
        check("Ohne Kategorie wird alles eine Gruppe", total.getCategoryCount() == 1 && total.getCategory(0).equals("Gesamt")
                && total.getValue(0, 0) == 67.5 && total.getTitle().equals("Summe UMSATZ"));
        ChartData selection = local(c, basis(spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1), ChartBasis.AUSWAHL), 1, 4);
        ChartData none = local(c, basis(spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1), ChartBasis.AUSWAHL));
        check("Nur die Auswahl: zwei Zeilen, eine Kategorie; ohne Auswahl gilt das Geladene und die Notiz sagt es",
                cats(selection).equals("[Scharbeutz]") && selection.getValue(0, 0) == 50.5 && selection.getNote().equals("2 Zeilen gewählt")
                && none.getCategoryCount() == 4 && none.getNote().startsWith("Keine Zeile gewählt: 6 Zeilen geladen"));

        // kürzen
        ResultCursor big = sales(120, 14);
        ChartData bars = local(big, spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2));
        ChartData prism = local(big, spec(ChartKind.PRISMA, 1, ChartAgg.SUMME, 2));
        double all = 0;
        for (double v : bars.getValues(0)) {
            all += v;
        }
        double shown = 0;
        for (double v : prism.getValues(0)) {
            shown += v;
        }
        check("Balken zeigen alle 14 Orte; das Prisma die größten 8 und den Rest, und die Summe bleibt dieselbe: " + prism.getNote(),
                bars.getCategoryCount() == 14 && !bars.hasRest() && prism.getCategoryCount() == 9 && prism.hasRest()
                && prism.getCategory(8).equals("Übrige (6)") && prism.getGroups() == 14 && near(all, shown)
                && prism.getNote().equals("ganzes Ergebnis, 120 Zeilen  ·  die größten 8 von 14, der Rest zusammengefasst"));
        int restRows = prism.getRows(8).length;
        int topRows = 0;
        for (int i = 0; i < 8; i++) {
            topRows += prism.getRows(i).length;
        }
        check("Der Rest kennt die Zeilen seiner sechs Orte: " + restRows + " + " + topRows, restRows + topRows == 120 && restRows > 40);
        ChartData avgCut = local(big, spec(ChartKind.KREIS, 1, ChartAgg.MITTEL, 2));
        check("Ein Mittelwert lässt sich nicht zu einem Rest zusammenzählen: dann wird nur gekürzt: " + avgCut.getNote(),
                avgCut.getCategoryCount() == 9 && !avgCut.hasRest() && avgCut.getNote().endsWith("die größten 9 von 14"));
        ChartData first = local(big, spec(ChartKind.BALKEN, 0, ChartAgg.KEINE, 2));
        check("Zeilen einzeln über der Grenze: die ersten 24: " + first.getNote(), first.getCategoryCount() == 24
                && first.getCategory(0).equals("1") && first.getNote().endsWith("die ersten 24 von 120 Zeilen"));

        // Zeit
        ChartSpec m = spec(ChartKind.KURVE, 4, ChartAgg.SUMME, 2);
        m.setBucket(ChartBucket.MONAT);
        ChartData months = local(big, m);
        check("Je Monat: zwölf Punkte in der Reihenfolge der Zeit: " + months.getTitle(), months.getCategoryCount() == 12
                && months.getCategory(0).equals("2026-01") && months.getCategory(11).equals("2026-12")
                && months.getTitle().equals("Summe UMSATZ je Monat (TAG)") && months.getRows(0).length == 10);
        m.setBucket(ChartBucket.JAHR);
        check("Je Jahr: ein Punkt", local(big, m).getCategoryCount() == 1 && local(big, m).getCategory(0).equals("2026"));
        ResultCursor stamps = cursor(Arrays.asList(col("ZEIT", Types.TIMESTAMP), col("WERT", Types.NUMERIC)),
                new Cell[] {day("2026-07-02"), num("3")}, new Cell[] {day("2026-07-01"), num("1")},
                new Cell[] {day("2026-07-02"), num("4")});
        ChartData exact = local(stamps, spec(ChartKind.KURVE, 0, ChartAgg.SUMME, 1));
        check("Zeitpunkt genau: reine Tage stehen ohne Mitternacht da und sind geordnet: " + cats(exact),
                cats(exact).equals("[2026-07-01, 2026-07-02]") && exact.getValue(0, 1) == 7);
        ResultCursor years = cursor(Arrays.asList(col("JAHR", Types.NUMERIC), col("WERT", Types.NUMERIC)),
                new Cell[] {num("2026"), num("3")}, new Cell[] {num("900"), num("1")}, new Cell[] {num("2026.0"), num("4")});
        ChartData byNumber = local(years, spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1));
        check("Eine Zahl als Kategorie ordnet sich als Zahl; 2026 und 2026.0 sind dieselbe: " + cats(byNumber),
                cats(byNumber).equals("[900, 2026]") && byNumber.getValue(0, 1) == 7);
        ResultCursor minus = cursor(Arrays.asList(col("ORT", Types.VARCHAR), col("SALDO", Types.NUMERIC)),
                new Cell[] {txt("A"), num("5")}, new Cell[] {txt("B"), num("-3")});
        check("Negative Werte: Anteile und der Eisberg sagen, was sie daraus machen; Balken und Kurve zeigen sie unter null",
                local(minus, spec(ChartKind.KREIS, 0, ChartAgg.SUMME, 1)).getNote().endsWith("negative Werte zählen als 0")
                && local(minus, spec(ChartKind.EISBERG, 0, ChartAgg.SUMME, 1)).getNote().endsWith("negative Werte stehen bei 0")
                && !local(minus, spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1)).getNote().contains("negativ")
                && !local(minus, spec(ChartKind.KURVE, 0, ChartAgg.SUMME, 1)).getNote().contains("negativ"));
    }

    private static ChartSpec basis(ChartSpec s, ChartBasis b) {
        s.setBasis(b);
        return s;
    }

    // ------------------------------------------------------------------ SQL

    private static ResultCursor open(SqlRunner runner, final String sql) throws Exception {
        final ResultCursor[] out = new ResultCursor[1];
        final boolean[] done = new boolean[1];
        ui(() -> runner.run(new Object(), Collections.singletonList(new SqlStatement(sql, 0, sql.length(), SqlStatement.Kind.QUERY,
                "SELECT")), false, new RunListener() {
                    @Override
                    public void statementStarted(SqlStatement statement, int index, int total) { }

                    @Override
                    public void message(Tone tone, String text) { }

                    @Override
                    public void resultSet(ResultCursor cursor) {
                        out[0] = cursor;
                    }

                    @Override
                    public void statementFailed(SqlStatement statement, OraError error) { }

                    @Override
                    public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

                    @Override
                    public void finished(int statements, int errors, long millis, boolean cancelled) {
                        done[0] = true;
                    }
                }));
        waitFor(() -> done[0], 8000);
        return out[0];
    }

    private static OraSession session(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static void testSql() throws Exception {
        System.out.println("Die verdichtende Abfrage");
        FakeDb db = new FakeDb();
        SqlRunner runner = new SqlRunner(session(db, "sql12"));
        ResultCursor c = open(runner, "SELECT * FROM kanten gen_500 -- alle Kanten");
        check("Die Demo-Abfrage ist offen: 200 von 500 Zeilen geladen", c != null && c.getRowCount() == 200 && c.hasMore()
                && ChartSql.canWrap(c));
        String sum = ChartSql.wrap(c, spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2, 0));
        check("Summe zweier Spalten je Text: Unterabfrage auf eigenen Zeilen, GROUP BY darüber", sum.equals(
                "SELECT DIAGRAMM_Q.\"STREET_NAME\" AS K, SUM(DIAGRAMM_Q.\"LENGTH_METERS\") AS V1, SUM(DIAGRAMM_Q.\"ID\") AS V2\n"
                + "  FROM (\nSELECT * FROM kanten gen_500 -- alle Kanten\n) DIAGRAMM_Q\n GROUP BY DIAGRAMM_Q.\"STREET_NAME\""));
        ChartSpec month = spec(ChartKind.KURVE, 3, ChartAgg.MITTEL, 2);
        month.setBucket(ChartBucket.MONAT);
        ChartSpec exact = spec(ChartKind.KURVE, 3, ChartAgg.MAXIMUM, 2);
        check("Zeitraster: TRUNC und TO_CHAR im Schlüssel und im GROUP BY", ChartSql.wrap(c, month).startsWith(
                "SELECT TO_CHAR(TRUNC(DIAGRAMM_Q.\"ANGELEGT\", 'MM'), 'YYYY-MM') AS K, AVG(DIAGRAMM_Q.\"LENGTH_METERS\") AS V1\n")
                && ChartSql.wrap(c, month).endsWith("\n GROUP BY TO_CHAR(TRUNC(DIAGRAMM_Q.\"ANGELEGT\", 'MM'), 'YYYY-MM')")
                && ChartSql.wrap(c, exact).startsWith("SELECT TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'YYYY-MM-DD HH24:MI:SS') AS K, MAX("));
        check("Zählen ohne Zahlenspalte: COUNT(*); ohne Kategorie kein GROUP BY", ChartSql.wrap(c, spec(ChartKind.BALKEN, 1, ChartAgg.SUMME))
                .startsWith("SELECT DIAGRAMM_Q.\"STREET_NAME\" AS K, COUNT(*) AS V1\n")
                && ChartSql.wrap(c, spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, 2)).startsWith("SELECT 'Gesamt' AS K, SUM(")
                && !ChartSql.wrap(c, spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, 2)).contains("GROUP BY"));
        boolean refused;
        try {
            ChartSql.wrap(c, spec(ChartKind.BALKEN, 1, ChartAgg.KEINE, 2));
            refused = false;
        } catch (IllegalArgumentException ex) {
            refused = true;
        }
        check("Ohne Verdichtung gibt es keine solche Abfrage; ein Ergebnis ohne Abfrage lässt sich nicht umhüllen", refused
                && !ChartSql.canWrap(sales(3, 3)) && !ChartSql.canWrap(null));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Lader

    private static ChartData load(ResultCursor c, ChartSpec s, SqlRunner runner, Map<String, List<String[]>> cache) throws Exception {
        final ChartData[] out = new ChartData[1];
        ui(() -> ChartLoader.load(c, s, null, runner, cache, d -> out[0] = d));
        waitFor(() -> out[0] != null, 8000);
        return out[0];
    }

    private static void testLoader() throws Exception {
        System.out.println("Speicher oder Datenbank");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(session(db, "lader12"));
        final ResultCursor c = open(runner, "SELECT * FROM kanten gen_500");
        ChartSpec s = spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2);
        Map<String, List<String[]>> cache = new HashMap<String, List<String[]>>();
        ChartData fromDb = load(c, s, runner, cache);
        check("Fehlen noch Zeilen, verdichtet die Datenbank: acht Straßen, Notiz sagt es: " + fromDb.getNote(), db.chartQueries == 1
                && fromDb.isFromDatabase() && fromDb.getCategoryCount() == 8 && fromDb.getNote().equals("ganzes Ergebnis, von der Datenbank verdichtet"));
        int attached = 0;
        boolean right = true;
        for (int k = 0; k < fromDb.getCategoryCount(); k++) {
            for (int r : fromDb.getRows(k)) {
                attached++;
                right &= c.getRow(r)[1].getText().equals(fromDb.getCategory(k));
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrer Straße", attached == 200 && right);
        ChartData again = load(c, spec(ChartKind.PRISMA, 1, ChartAgg.SUMME, 2), runner, cache);
        check("Eine andere Art mit denselben Zahlen fragt nicht noch einmal", db.chartQueries == 1 && again.getCategoryCount() == 8
                && again.isFromDatabase());
        ChartData loadedOnly = load(c, basis(spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2), ChartBasis.GELADEN), runner, cache);
        check("Geladene Zeilen: ohne Datenbank, kleinere Summen: " + loadedOnly.getNote(), db.chartQueries == 1 && !loadedOnly.isFromDatabase()
                && loadedOnly.getNote().equals("200 Zeilen geladen, weitere vorhanden") && loadedOnly.max() < fromDb.max());
        ChartData single = load(c, spec(ChartKind.BALKEN, 0, ChartAgg.KEINE, 2), runner, cache);
        check("Zeilen einzeln bleiben beim Geladenen und sagen, wie der Rest kommt: " + single.getNote(), db.chartQueries == 1
                && single.getNote().startsWith("200 Zeilen geladen, weitere vorhanden: „Alle laden“ im Grid holt den Rest"));
        ChartData noRunner = load(c, s, null, null);
        check("Ohne Verbindung bleibt es beim Geladenen: " + noRunner.getNote(), noRunner.getNote().equals("200 Zeilen geladen, weitere vorhanden (nicht verbunden)"));

        // alles laden und im Speicher rechnen: dieselben Zahlen wie aus der Datenbank
        ChartSpec[] specs = {spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2, 0), spec(ChartKind.BALKEN, 1, ChartAgg.MITTEL, 2),
            spec(ChartKind.BALKEN, 1, ChartAgg.MINIMUM, 2), spec(ChartKind.BALKEN, 1, ChartAgg.MAXIMUM, 0),
            spec(ChartKind.BALKEN, 1, ChartAgg.ANZAHL), spec(ChartKind.BALKEN, 1, ChartAgg.ANZAHL, 2),
            spec(ChartKind.KURVE, 3, ChartAgg.SUMME, 2), spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, 2)};
        specs[6].setBucket(ChartBucket.TAG);
        ChartData[] db0 = new ChartData[specs.length];
        for (int i = 0; i < specs.length; i++) {
            db0[i] = load(c, specs[i], runner, null);
        }
        final boolean[] all = new boolean[1];
        ui(() -> runner.fetchAll(c, () -> all[0] = true));
        waitFor(() -> all[0], 8000);
        check("„Alle laden“: 500 Zeilen, nichts mehr offen", c.getRowCount() == 500 && !c.hasMore());
        int queries = db.chartQueries;
        StringBuilder diff = new StringBuilder();
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner, null);
            boolean same = mem.getCategoryCount() == db0[i].getCategoryCount() && !mem.isFromDatabase() && db0[i].isFromDatabase();
            for (int k = 0; same && k < mem.getCategoryCount(); k++) {
                int j = db0[i].indexOf(mem.getCategory(k));
                same = j >= 0;
                for (int v = 0; same && v < mem.getSeriesCount(); v++) {
                    same = near(mem.getValue(v, k), db0[i].getValue(v, j));
                }
            }
            if (!same) {
                diff.append(' ').append(specs[i]);
            }
        }
        check("Ganz geladen rechnet der Speicher, und er kommt in allen acht Fällen auf die Zahlen der Datenbank:" + diff,
                diff.length() == 0 && db.chartQueries == queries);
        ChartData whole = load(c, s, runner, cache);
        check("Die Notiz nennt dann das ganze Ergebnis; die Datenbank-Zahlen bekamen die neuen Zeilen angehängt",
                whole.getNote().equals("ganzes Ergebnis, 500 Zeilen"));

        ResultCursor twice = open(runner, "SELECT a.*, a.id AS doppelt FROM kanten a gen_300");
        ChartData fallback = twice == null ? null : load(twice, s, runner, null);
        check("Lehnt die Datenbank die umhüllte Abfrage ab, gelten die geladenen Zeilen, mit Begründung: "
                + (fallback == null ? "kein Ergebnis" : fallback.getNote()), fallback != null && !fallback.isFromDatabase()
                && fallback.getNote().startsWith("Die Datenbank konnte nicht verdichten (ORA-00918") && fallback.getNote().contains("200 Zeilen geladen"));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ FStyle-Diagramme

    private static BufferedImage paint(java.awt.Component c, int w, int h) {
        c.setSize(w, h);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static int differing(BufferedImage a, BufferedImage b, Rectangle r) {
        int n = 0;
        for (int y = Math.max(0, r.y); y < Math.min(a.getHeight(), r.y + r.height); y++) {
            for (int x = Math.max(0, r.x); x < Math.min(a.getWidth(), r.x + r.width); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    n++;
                }
            }
        }
        return n;
    }

    private static void testCharts() throws Exception {
        System.out.println("Auswahl und Klick in den FStyle-Diagrammen");
        final List<String> events = new ArrayList<String>();
        final FBarChart[] bar = new FBarChart[1];
        final BufferedImage[] img = new BufferedImage[4];
        final Rectangle[] box = new Rectangle[2];
        ui(() -> {
            bar[0] = new FBarChart();
            bar[0].animated = false;
            DefaultFBarChartModel m = new DefaultFBarChartModel("t", new String[] {"Niendorf", "Timmendorfer Strand", "Scharbeutz"});
            m.addDataset(new FBarChartDataset("Umsatz", new Color(0x00B5AD), new double[] {5, 9, 7}));
            m.addDataset(new FBarChartDataset("Kosten", new Color(0x8B0024), new double[] {2, 4, 0}));
            bar[0].setModel(m);
            bar[0].addFBarChartListener((source, dataset, category) -> events.add("bar " + dataset + "/" + category));
            img[0] = paint(bar[0], 420, 300);
            box[0] = bar[0].getCategoryBounds(1);
            bar[0].setSelectedCategory(1);
            img[1] = paint(bar[0], 420, 300);
        });
        check("FBarChart: setSelectedCategory hebt die Spalte hervor und meldet nichts", events.isEmpty() && bar[0].getSelectedCategory() == 1
                && box[0] != null && differing(img[0], img[1], box[0]) > 200);
        ui(() -> {
            Rectangle third = bar[0].getCategoryBounds(2);
            bar[0].simulateClickForTest(third.x + third.width / 2, third.y + 20);
            bar[0].simulateClickForTest(2, 2);
            bar[0].setSelectedCategory(99);
        });
        check("  … ein Klick in die Spalte wählt und meldet, einer ins Leere hebt auf: " + events, events.equals(Arrays.asList("bar -1/2", "bar -1/-1"))
                && bar[0].getSelectedCategory() == -1);
        ui(() -> {
            bar[0].setSize(120, 300);
            img[2] = paint(bar[0], 120, 300);
        });
        check("  … schmale Spalten kürzen ihre Beschriftung statt die Nachbarn zu überschreiben", bar[0].getCategoryBounds(1).width < 40);

        events.clear();
        final FPieChart[] pie = new FPieChart[1];
        final Point[] at = new Point[2];
        ui(() -> {
            pie[0] = new FPieChart();
            pie[0].animated = false;
            DefaultFPieChartModel m = new DefaultFPieChartModel("Umsatz");
            m.addSlice(new FPieChartSlice("Niendorf", 5, new Color(0x00B5AD)));
            m.addSlice(new FPieChartSlice("Scharbeutz", 3, new Color(0x8B0024)));
            m.addSlice(new FPieChartSlice("Haffkrug", 2, new Color(0xE8A33D)));
            pie[0].setShowSliceNames(true);
            pie[0].setModel(m);
            pie[0].addFPieChartListener((source, index) -> events.add("pie " + index));
            img[0] = paint(pie[0], 460, 320);
            at[0] = pie[0].getSliceCenter(1);
            pie[0].setSelectedIndex(1);
            img[1] = paint(pie[0], 460, 320);
            at[1] = pie[0].getSliceCenter(2);
            pie[0].simulateClickForTest(at[1].x, at[1].y);
            pie[0].simulateClickForTest(230, 160);
        });
        check("FPieChart: setSelectedIndex rückt das Segment heraus und meldet nichts; Klick aufs Segment meldet, das Loch gehört zu keinem: "
                + events, at[0] != null && differing(img[0], img[1], new Rectangle(0, 0, 460, 320)) > 300
                && events.equals(Arrays.asList("pie 2", "pie -1")) && pie[0].getSelectedIndex() == -1);

        events.clear();
        final FCurveLineChart[] curve = new FCurveLineChart[1];
        ui(() -> {
            curve[0] = new FCurveLineChart();
            curve[0].setAnimated(false);
            DefaultCurveLineChartModel m = new DefaultCurveLineChartModel();
            List<String> months = new ArrayList<String>();
            double[] v = new double[36];
            for (int i = 0; i < 36; i++) {
                months.add(String.format("%04d-%02d", 2024 + i / 12, 1 + i % 12));
                v[i] = 100 + (i * 37) % 90;
            }
            m.setCategories(months);
            m.addSeries("Umsatz", v);
            curve[0].setModel(m);
            curve[0].addFCurveLineChartListener((source, category) -> events.add("curve " + category));
            img[0] = paint(curve[0], 520, 300);
            curve[0].setSelectedCategory(20);
            img[1] = paint(curve[0], 520, 300);
            Point p = curve[0].getCategoryCenter(7);
            curve[0].simulateClickForTest(p.x, p.y);
            curve[0].simulateClickForTest(3, 3);
        });
        check("FCurveLineChart: Markierung von außen ohne Meldung, Klick in die Fläche meldet die Kategorie: " + events,
                differing(img[0], img[1], new Rectangle(0, 0, 520, 300)) > 100 && events.equals(Arrays.asList("curve 7", "curve -1"))
                && curve[0].getSelectedCategory() == -1);

        BufferedImage icon = new FIconCustomChart().toImage(32);
        int opaque = 0;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                opaque += (icon.getRGB(x, y) >>> 24) > 8 ? 1 : 0;
            }
        }
        check("Das Symbol der Ansicht malt sich in 16, 32 und 48 Punkt", opaque > 120 && new FIconCustomChart().toImage(16) != null
                && new FIconCustomChart().toImage(48) != null);
        check("Jede Art hat ihre Darstellung", ChartFaces.create(ChartKind.BALKEN).getKind() == ChartKind.BALKEN
                && ChartFaces.create(ChartKind.KURVE).getKind() == ChartKind.KURVE && ChartFaces.create(ChartKind.KREIS).getKind() == ChartKind.KREIS);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(2500);
            SwingUtilities.invokeAndWait(() -> {
                Graphics2D g = img.createGraphics();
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
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw12-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw12.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final ResultGrid grid = w[0].getSheets().getResultView();
        final ChartView view = w[0].getChartView();
        final FButton button = w[0].getChartLink().getButton(grid);
        check("Die Befehle „Diagramm“ und „Ergebnis als Diagramm“ (F6) stehen im Menü Ansicht; ohne Ergebnis ist der Knopf verborgen",
                w[0].getBefehle().finde("view.chart") != null && w[0].getBefehle().finde("chart.add") != null && button != null
                && !button.isVisible() && !w[0].getDock().isOpen(MainWindow.VIEW_CHART));
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM kanten gen_500;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Eine Abfrage läuft; die Fußzeile bekommt den Knopf „Diagramm“", waitFor(() -> grid.getResult() != null
                && grid.getResult().getRowCount() == 200, 6000) && button.isVisible());
        ui(() -> button.doClick());
        boolean opened = waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_CHART) && view.getData() != null && !view.isLoading(), 6000);
        check("Der Knopf öffnet die Ansicht; vorgeschlagen sind Balken, Summe LENGTH_METERS je STREET_NAME: " + view.getTitleText(),
                opened && view.getTitleText().equals("Summe LENGTH_METERS je STREET_NAME  ·  SQL 1") && view.getSpec().getKind() == ChartKind.BALKEN
                && view.getFace().getKind() == ChartKind.BALKEN && view.getKinds().getSelected() == ChartKind.BALKEN.ordinal());
        check("Weil 300 Zeilen fehlen, hat die Datenbank verdichtet: einmal gefragt, acht Straßen: " + view.getNoteText(),
                db.chartQueries == 1 && view.getData().isFromDatabase() && view.getData().getCategoryCount() == 8
                && view.getNoteText().equals("ganzes Ergebnis, von der Datenbank verdichtet") && view.getQueryCount() == 1);
        check("Die Reihenliste zeigt die Zahlenspalten, LENGTH_METERS ist gewählt; das Zeitraster ist verborgen",
                view.getStrip().getColumnCount() == 2 && Arrays.equals(view.getStrip().getActive(), new int[] {2})
                && !view.getBucketBox().isVisible() && view.getCategoryBox().getSelectedItem().equals("STREET_NAME")
                && view.getAggBox().getSelectedItem() == ChartAgg.SUMME && view.getBasisBox().getSelectedItem() == ChartBasis.ERGEBNIS);
        shot(w[0].getFrame().getRootPane(), "diagramm_balken");

        // Diagramm → Grid
        final String street = view.getData().getCategory(2);
        ui(() -> view.simulatePickForTest(2));
        final int[] picked = new int[1];
        ui(() -> picked[0] = grid.getTable().getSelectedRowCount());
        boolean rightRows = true;
        for (int r : grid.getTable().getSelectedRows()) {
            rightRows &= grid.getResult().getRow(r)[1].getText().equals(street);
        }
        check("Ein Klick auf eine Straße wählt ihre 25 geladenen Zeilen im Grid: " + w[0].getStatusBar().getMessage(), picked[0] == 25
                && rightRows && w[0].getStatusBar().getMessage().equals("STREET_NAME = " + street + ": 25 Zeilen im Grid gewählt (von den geladenen)"));
        shot(w[0].getFrame().getRootPane(), "diagramm_auswahl");
        // Grid → Diagramm
        ui(() -> grid.selectRow(4));
        final String fifth = grid.getResult().getRow(4)[1].getText();
        check("Eine Zeile im Grid hebt ihre Straße im Diagramm hervor", view.getFace().getSelected() == view.getData().indexOf(fifth)
                && view.getFace().getSelected() >= 0);
        ui(() -> view.simulatePickForTest(-1));
        check("Ein Klick ins Leere hebt die Auswahl im Grid auf", grid.getTable().getSelectedRowCount() == 0);

        // Karte hängt an denselben Zeilen
        final MapModel map = w[0].getMapView().getModel();
        final MapLayer[] layer = new MapLayer[1];
        ui(() -> layer[0] = w[0].getMapLink().show(grid.getResult(), "SQL 1"));
        ui(() -> {
            w[0].openView(MainWindow.VIEW_CHART);
            view.simulatePickForTest(1);
        });
        final int lead = grid.getSelectedRow();
        check("Diagramm → Grid → Karte: Die erste Zeile der Straße ist auf der Karte gewählt", layer[0] != null && lead >= 0
                && map.getSelectedLayer() == layer[0] && map.getSelectedRow() == lead
                && grid.getResult().getRow(lead)[1].getText().equals(view.getData().getCategory(1)));
        ui(() -> map.select(layer[0], 6, w[0].getMapView()));
        check("Karte → Grid → Diagramm: Die Geometrie der siebten Zeile hebt deren Straße hervor", grid.getSelectedRow() == 6
                && view.getFace().getSelected() == view.getData().indexOf(grid.getResult().getRow(6)[1].getText()));

        // Die Statuszeile nennt immer die jüngste Auswahl, gleich aus welcher Ansicht sie kam
        final com.dan.oradev.map.MapCanvas canvas = w[0].getMapView().getCanvas();
        ui(() -> view.simulatePickForTest(2));
        ui(() -> map.select(layer[0], 6, canvas));
        check("Ein Klick auf die Karte ersetzt die Meldung des Diagramms: " + w[0].getStatusBar().getMessage(),
                w[0].getStatusBar().getMessage().equals("Zeile 7 im Grid gewählt  ·  STREET_NAME = " + grid.getResult().getRow(6)[1].getText()));
        ui(() -> grid.selectRow(9));
        check("Eine andere Zeile im Grid nimmt die Meldung der Karte zurück", w[0].getStatusBar().getMessage().equals("Bereit"));
        ui(() -> view.simulatePickForTest(2));
        ui(() -> grid.selectRow(9));
        check("… ebenso die des Diagramms", w[0].getStatusBar().getMessage().equals("Bereit"));
        ui(() -> map.clearSelection(canvas));
        check("Ein Klick neben die Geometrien sagt, dass nichts mehr gewählt ist", grid.getTable().getSelectedRowCount() == 0
                && w[0].getStatusBar().getMessage().equals("Auswahl aufgehoben"));
        ui(() -> w[0].getStatusBar().setMessage("Andere Meldung"));
        ui(() -> grid.selectRow(3));
        check("Meldungen anderer Herkunft bleiben stehen", w[0].getStatusBar().getMessage().equals("Andere Meldung"));

        // andere Art, andere Vorgaben
        ui(() -> view.getKinds().select(ChartKind.PRISMA.ordinal()));
        check("Prisma: dieselben Zahlen, ohne neue Frage an die Datenbank", waitFor(() -> view.getFace().getKind() == ChartKind.PRISMA, 4000)
                && db.chartQueries == 1 && view.getData().getCategoryCount() == 8);
        shot(w[0].getFrame().getRootPane(), "diagramm_prisma");
        ui(() -> view.getKinds().select(ChartKind.KREIS.ordinal()));
        check("Kreis ebenso", waitFor(() -> view.getFace().getKind() == ChartKind.KREIS, 4000) && db.chartQueries == 1);
        shot(w[0].getFrame().getRootPane(), "diagramm_kreis");
        ui(() -> {
            view.getKinds().select(ChartKind.EISBERG.ordinal());
            view.getStrip().toggle(0);
        });
        boolean berg = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.EISBERG
                && view.getData().getSeriesCount() == 2, 6000);
        check("Eisberg mit zweiter Zahlenspalte: Die Datenbank liefert beide Summen: " + view.getTitleText(), berg && db.chartQueries == 2
                && view.getTitleText().startsWith("Summe LENGTH_METERS, ID je STREET_NAME"));
        shot(w[0].getFrame().getRootPane(), "diagramm_eisberg");
        ui(() -> {
            view.getStrip().toggle(0);
            view.getKinds().select(ChartKind.KURVE.ordinal());
            view.getCategoryBox().setSelectedItem("ANGELEGT");
        });
        boolean days = waitFor(() -> !view.isLoading() && view.getFace().getKind() == ChartKind.KURVE
                && view.getData().getCategoryCount() == 28, 6000);
        check("Kategorie ANGELEGT: Das Zeitraster erscheint; als Kurve je Tag 28 Punkte in der Reihenfolge der Zeit: " + view.getTitleText(),
                days && view.getBucketBox().isVisible() && view.getData().getCategory(0).equals("2026-07-01")
                && view.getData().getCategory(27).equals("2026-07-28"));
        ui(() -> view.getBucketBox().setSelectedItem(ChartBucket.MONAT));
        boolean one = waitFor(() -> !view.isLoading() && view.getData().getCategoryCount() == 1, 6000);
        check("Je Monat bleibt ein Punkt: Für eine Kurve zu wenig, es werden Balken, und die Notiz sagt es: " + view.getNoteText(),
                one && view.getFace().getKind() == ChartKind.BALKEN
                && view.getNoteText().endsWith("für eine Kurve zu wenig Punkte, deshalb Balken"));
        ui(() -> view.getBucketBox().setSelectedItem(ChartBucket.TAG));
        waitFor(() -> !view.isLoading() && view.getData().getCategoryCount() == 28, 6000);
        ui(() -> grid.selectRow(0));
        shot(w[0].getFrame().getRootPane(), "diagramm_kurve");

        // Basis
        final int before = db.chartQueries;
        ui(() -> {
            grid.getTable().setRowSelectionInterval(0, 9);
            view.getBasisBox().setSelectedItem(ChartBasis.AUSWAHL);
        });
        boolean ten = waitFor(() -> !view.isLoading() && view.getNoteText().startsWith("10 Zeilen gewählt"), 4000);
        check("Nur die Auswahl: zehn Zeilen, ohne Datenbank: " + view.getNoteText(), ten && db.chartQueries == before && view.getData().getCategoryCount() == 10);
        ui(() -> grid.getTable().setRowSelectionInterval(0, 2));
        check("  … eine andere Auswahl im Grid rechnet das Diagramm sofort neu", waitFor(() -> view.getNoteText().startsWith("3 Zeilen gewählt"), 4000)
                && view.getData().getCategoryCount() == 3);
        ui(() -> view.simulatePickForTest(1));
        check("  … und ein Klick ins Diagramm lässt die Auswahl dann in Ruhe", grid.getTable().getSelectedRowCount() == 3);
        ui(() -> view.getBasisBox().setSelectedItem(ChartBasis.GELADEN));
        boolean loadedOnly = waitFor(() -> view.getNoteText().startsWith("200 Zeilen geladen, weitere vorhanden"), 4000);
        check("Geladene Zeilen: " + view.getNoteText(), loadedOnly);

        // Vorschlag zurück, dann alles laden
        ui(() -> view.getSuggestButton().doClick());
        check("„Vorschlag“ stellt Balken, Summe je Straße und das ganze Ergebnis wieder her", waitFor(() -> !view.isLoading()
                && view.getFace().getKind() == ChartKind.BALKEN && view.getData().isFromDatabase(), 6000)
                && view.getSpec().getBasis() == ChartBasis.ERGEBNIS && view.getData().getCategoryCount() == 8);
        final double dbMax = view.getData().max();
        final int asked = db.chartQueries;
        ui(() -> grid.whenComplete(() -> { }));
        boolean whole = waitFor(() -> view.getNoteText().equals("ganzes Ergebnis, 500 Zeilen"), 8000);
        check("„Alle laden“: Das Diagramm rechnet jetzt selbst und kommt auf dieselbe größte Summe: " + view.getNoteText(),
                whole && !view.getData().isFromDatabase()
                && near(view.getData().max(), dbMax) && db.chartQueries == asked);

        // dieselbe Quelle, neues Ergebnis
        ui(() -> w[0].getBefehle().finde("run.statement").ausfuehren());
        check("Läuft die Abfrage neu, tritt ihr Ergebnis im Diagramm an die Stelle des alten; die Vorgabe bleibt",
                waitFor(() -> view.getResult() == grid.getResult() && grid.getResult().getRowCount() == 200 && !view.isLoading()
                && view.getData().isFromDatabase(), 8000) && view.getSpec().getKind() == ChartKind.BALKEN);

        // Thema und ein Ergebnis ohne Datenbank
        ui(() -> w[0].setTheme(Thema.NAUTIK));
        shot(w[0].getFrame().getRootPane(), "diagramm_nautik");
        check("Themenwechsel: Das Diagramm steht weiter da", view.getFace() != null && view.getData().getCategoryCount() == 8);
        ui(() -> {
            w[0].setTheme(Thema.LABOR);
            w[0].getBefehle().finde("view.cockpit").ausfuehren();
        });
        ui(() -> w[0].getBefehle().finde("view.chart").ausfuehren());
        ui(() -> view.clear());
        check("Geleert zeigt die Ansicht den Hinweis auf den Knopf", view.getData() == null && view.getResult() == null
                && view.getTitleText().trim().isEmpty());
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }
}
