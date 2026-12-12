package com.dan.oradev;

import com.dan.fbarchart.DefaultFBarChartModel;
import com.dan.fbarchart.FBarChart;
import com.dan.fbarchart.FBarChartDataset;
import com.dan.fbubblechart.DefaultFGravityBubbleChartModel;
import com.dan.fbubblechart.FBubbleEntry;
import com.dan.fcurvelinechart.DefaultCurveLineChartModel;
import com.dan.fcurvelinechart.FCurveLineChart;
import com.dan.fcurvelinechart.FCurveSeries;
import com.dan.ficebergchart.DefaultFIcebergChartModel;
import com.dan.ficebergchart.FIceberg;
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
import com.dan.oradev.chart.FacetGrid;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.grid.ResultGrid;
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
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 18: neue Zeitstufen (Stunde, Kalenderwoche, Quartal,
 * Monat im Jahr, Wochentag) als Kategorie und beim Aufteilen, mit
 * vorgeschlagener und umstellbarer Stufe; kleine Bilder nach einer weiteren
 * Spalte (höchstens neun, gemeinsamer Maßstab, „Übrige“) im Speicher, aus
 * der Datenbank und in der Ansicht. Die Datenbank ist ein Stellvertreter, der
 * die Formatmasken wie Oracle auswertet; gegen die echte prüft {@link Phase18Check}.
 */
public final class Phase18SmokeTest {

    private static int passed;
    private static int failed;

    private Phase18SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test18").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testBuckets();
        testSuggestion();
        testFacets();
        testFacetsDatabase();
        testComponents();
        testFaces();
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
        String tn = type == Types.NUMERIC ? "NUMBER" : type == Types.TIMESTAMP ? "DATE" : "VARCHAR2";
        return new ResultCursor.Column(name, tn, type);
    }

    private static Cell num(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.NUMBER);
    }

    private static Cell txt(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.TEXT);
    }

    private static Cell date(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.DATE);
    }

    private static ChartSpec spec(ChartKind kind, int category, ChartAgg agg, int... values) {
        ChartSpec s = new ChartSpec();
        s.setKind(kind);
        s.setCategory(category);
        s.setAgg(agg);
        s.setValues(values);
        return s;
    }

    private static ChartSpec facet(ChartSpec s, int facet, ChartBucket bucket) {
        s.setFacet(facet);
        if (bucket != null) {
            s.setFacetBucket(bucket);
        }
        return s;
    }

    private static ChartData local(ResultCursor c, ChartSpec s) {
        final ChartData[] out = new ChartData[1];
        ChartLoader.load(c, s, null, null, null, d -> out[0] = d);
        return out[0];
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static String text(LocalDateTime t) {
        return String.format("%04d-%02d-%02d %02d:%02d:%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth(), t.getHour(),
                t.getMinute(), t.getSecond());
    }

    private static BufferedImage paint(java.awt.Component c, int w, int h) {
        c.setSize(w, h);
        c.doLayout();
        if (c instanceof java.awt.Container) {
            layoutAll((java.awt.Container) c);
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static void layoutAll(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                layoutAll((java.awt.Container) k);
            }
        }
    }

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

    private static ChartData load(ResultCursor c, ChartSpec s, SqlRunner runner, Map<String, List<String[]>> cache) throws Exception {
        final ChartData[] out = new ChartData[1];
        ui(() -> ChartLoader.load(c, s, null, runner, cache, d -> out[0] = d));
        waitFor(() -> out[0] != null, 8000);
        return out[0];
    }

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

    private static int series(ChartData d, String name) {
        for (int s = 0; s < d.getSeriesCount(); s++) {
            if (d.getSeriesName(s).equals(name)) {
                return s;
            }
        }
        return -1;
    }

    /** Wo sich zwei Diagramme unterscheiden (Kategorien, Reihen, jede Zelle); leer, wenn nirgends. */
    private static String difference(ChartData a, ChartData b) {
        if (a == null || b == null) {
            return "keine Zahlen";
        }
        if (!Arrays.equals(a.getCategories(), b.getCategories())) {
            return "Kategorien " + Arrays.toString(a.getCategories()) + " gegen " + Arrays.toString(b.getCategories());
        }
        if (a.getSeriesCount() != b.getSeriesCount()) {
            return a.getSeriesCount() + " gegen " + b.getSeriesCount() + " Reihen";
        }
        for (int s = 0; s < a.getSeriesCount(); s++) {
            if (!a.getSeriesName(s).equals(b.getSeriesName(s))) {
                return "Reihe " + a.getSeriesName(s) + " gegen " + b.getSeriesName(s);
            }
            for (int k = 0; k < a.getCategoryCount(); k++) {
                if (!near(a.getValue(s, k), b.getValue(s, k))) {
                    return a.getCategory(k) + " × " + a.getSeriesName(s) + ": " + a.getValue(s, k) + " gegen " + b.getValue(s, k);
                }
            }
        }
        return "";
    }

    /** Dasselbe für zwei Diagramme mit kleinen Bildern: das ganze und jedes Bild. */
    private static String facetDifference(ChartData a, ChartData b) {
        String d = difference(a, b);
        if (!d.isEmpty()) {
            return "ganz: " + d;
        }
        if (!a.getPanelNames().equals(b.getPanelNames())) {
            return "Bilder " + a.getPanelNames() + " gegen " + b.getPanelNames();
        }
        for (int i = 0; i < a.getPanels().size(); i++) {
            d = difference(a.getPanels().get(i), b.getPanels().get(i));
            if (!d.isEmpty()) {
                return a.getPanelNames().get(i) + ": " + d;
            }
        }
        return near(a.getScaleMax(), b.getScaleMax()) && near(a.getScaleMin(), b.getScaleMin()) ? "" : "Maßstab";
    }

    /** Was in den Bildern zusammen steht, weicht in keiner Zelle von dem ganzen Diagramm ab. */
    private static String sumsUp(ChartData whole) {
        for (int s = 0; s < whole.getSeriesCount(); s++) {
            for (int k = 0; k < whole.getCategoryCount(); k++) {
                double t = 0;
                for (ChartData p : whole.getPanels()) {
                    t += p.getValue(s, k);
                }
                if (!near(t, whole.getValue(s, k))) {
                    return whole.getCategory(k) + " × " + whole.getSeriesName(s) + ": Bilder " + t + ", ganz " + whole.getValue(s, k);
                }
            }
        }
        return "";
    }

    private static double panelMax(ChartData whole) {
        double m = 0;
        for (ChartData p : whole.getPanels()) {
            for (int s = 0; s < p.getSeriesCount(); s++) {
                for (double v : p.getValues(s)) {
                    m = Math.max(m, v);
                }
            }
        }
        return m;
    }

    private static double sum(ChartData d) {
        double t = 0;
        for (int s = 0; d != null && s < d.getSeriesCount(); s++) {
            for (double v : d.getValues(s)) {
                t += v;
            }
        }
        return t;
    }

    // ------------------------------------------------------------------ Testdaten

    private static final String[] ORTE = {"Niendorf", "Timmendorfer Strand", "Scharbeutz", "Travemünde", "Neustadt", "Grömitz",
        "Haffkrug", "Sierksdorf"};
    private static final String[] ARTEN = {"Hotel", "Ferienwohnung", "Camping", "Pension"};
    private static final int ORT = 0;
    private static final int ART = 1;
    private static final int ZEIT = 2;
    private static final int GAESTE = 3;
    private static final int UMSATZ = 4;
    private static final int STUFE = 5;
    private static final int KAI = 6;

    private static final LocalDateTime START = LocalDateTime.of(2024, 1, 1, 6, 0);

    static LocalDateTime zeit(int i) {
        return START.plusHours(17L * i).plusMinutes((i * 7) % 60);
    }

    private static String art(int i) {
        return i % 11 == 0 ? null : ARTEN[(i / 8 + i % 3) % ARTEN.length];
    }

    private static int gaeste(int i) {
        return 10 + (i * 37) % 90;
    }

    private static String kai(int i) {
        // zwölf Liegeplätze, ungleich oft belegt
        return String.format("Kai %02d", 1 + (i * i + i / 5) % 12);
    }

    /** ORT, ART, ZEIT, GAESTE, UMSATZ, STUFE, KAI: jede elfte Zeile ohne ART, jede dreizehnte ohne UMSATZ; ZEIT alle 17 Stunden. */
    private static ResultCursor stays(int n) {
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < n; i++) {
            rows.add(new Cell[] {txt(ORTE[i % 8]), txt(art(i)), date(text(zeit(i))), num(String.valueOf(gaeste(i))),
                num(i % 13 == 0 ? null : String.valueOf(100 + (i * 53) % 400)), num(String.valueOf(i % 3)), txt(kai(i))});
        }
        return ResultCursor.memory("test18", Arrays.asList(col("ORT", Types.VARCHAR), col("ART", Types.VARCHAR), col("ZEIT", Types.TIMESTAMP),
                col("GAESTE", Types.NUMERIC), col("UMSATZ", Types.NUMERIC), col("STUFE", Types.NUMERIC), col("KAI", Types.VARCHAR)), rows);
    }

    /** Eine Spalte Zeitpunkte. */
    private static ResultCursor times(List<String> texts) {
        List<Cell[]> rows = new ArrayList<Cell[]>();
        int i = 0;
        for (String t : texts) {
            rows.add(new Cell[] {date(t), num(String.valueOf(1 + i++ % 5))});
        }
        return ResultCursor.memory("zeiten", Arrays.asList(col("T", Types.TIMESTAMP), col("N", Types.NUMERIC)), rows);
    }

    // ------------------------------------------------------------------ Zeitstufen

    private static void testBuckets() throws Exception {
        System.out.println("Zeitstufen: Datenbank und Speicher bilden denselben Schlüssel");
        check("Neun Zeitstufen, die bisherigen behalten ihre Namen: " + Arrays.toString(ChartBucket.values()),
                ChartBucket.values().length == 9 && ChartBucket.OHNE.getLabel().equals("Zeitpunkt genau")
                && ChartBucket.STUNDE.getLabel().equals("je Stunde") && ChartBucket.WOCHE.getLabel().equals("je Kalenderwoche")
                && ChartBucket.QUARTAL.getLabel().equals("je Quartal") && ChartBucket.MONAT_IM_JAHR.getLabel().equals("je Monat im Jahr")
                && ChartBucket.WOCHENTAG.getLabel().equals("je Wochentag") && ChartBucket.WOCHENTAG.isCycle()
                && ChartBucket.MONAT_IM_JAHR.isCycle() && !ChartBucket.QUARTAL.isCycle());

        // Jahreswechsel mit Woche 53 (2020) und Woche 1 im Dezember (2024), Schalttag, Quartalsgrenzen, jede Stunde
        List<LocalDateTime> moments = new ArrayList<LocalDateTime>();
        for (LocalDate d = LocalDate.of(2020, 12, 24); d.isBefore(LocalDate.of(2021, 1, 12)); d = d.plusDays(1)) {
            moments.add(d.atTime(d.getDayOfMonth() % 24, 59, 30));
        }
        for (LocalDate d = LocalDate.of(2024, 12, 26); d.isBefore(LocalDate.of(2025, 1, 8)); d = d.plusDays(1)) {
            moments.add(d.atStartOfDay());
        }
        for (int h = 0; h < 24; h++) {
            moments.add(LocalDateTime.of(2024, 2, 29, h, (h * 13) % 60, (h * 7) % 60));
        }
        for (int m = 1; m <= 12; m++) {
            moments.add(LocalDateTime.of(2023, m, 1, 0, 0));
            moments.add(LocalDate.of(2023, m, 1).plusMonths(1).minusDays(1).atTime(23, 59, 59));
        }
        int compared = 0;
        StringBuilder wrong = new StringBuilder();
        for (ChartBucket b : ChartBucket.values()) {
            String expr = b.sql("DIAGRAMM_Q.\"T\"");
            for (LocalDateTime t : moments) {
                // so steht ein Zeitpunkt im Grid: mit Uhrzeit, ein reines Datum ohne
                String shown = t.toLocalTime().equals(java.time.LocalTime.MIDNIGHT) && t.getDayOfMonth() % 2 == 0
                        ? t.toLocalDate().toString() : text(t);
                String oracle = FakeDb.oracleDateKey(expr, t);
                compared++;
                if (!b.cut(shown).equals(oracle) && wrong.length() < 300) {
                    wrong.append(" [").append(b.name()).append(' ').append(shown).append(": ").append(b.cut(shown)).append(" statt ")
                            .append(oracle).append(']');
                }
            }
        }
        check("Für " + compared + " Zeitpunkte × Stufe kürzt der Speicher wie die Formatmaske der Datenbank" + wrong, wrong.length() == 0);
        check("Woche und Wochentag hängen nicht an NLS: ISO-Woche (IYYY, IW), Wochentag als Abstand zum Montag der ISO-Woche",
                ChartBucket.WOCHE.sql("X").equals("TO_CHAR(X, 'IYYY\"-W\"IW')")
                && ChartBucket.WOCHENTAG.sql("X").equals("TO_CHAR(TRUNC(X) - TRUNC(X, 'IW') + 1)")
                && ChartBucket.QUARTAL.sql("X").equals("TO_CHAR(X, 'YYYY\"-Q\"Q')")
                && ChartBucket.STUNDE.sql("X").equals("TO_CHAR(TRUNC(X, 'HH24'), 'YYYY-MM-DD HH24:MI')")
                && ChartBucket.MONAT_IM_JAHR.sql("X").equals("TO_CHAR(X, 'MM')")
                && ChartBucket.TAG.sql("X").equals("TO_CHAR(TRUNC(X, 'DD'), 'YYYY-MM-DD')"));
        check("2020-12-31 liegt in KW 53 von 2020, 2024-12-30 in KW 1 von 2025; der 3. Januar 2021 ist ein Sonntag",
                ChartBucket.WOCHE.cut("2020-12-31 10:00:00").equals("2020-W53") && ChartBucket.WOCHE.cut("2024-12-30").equals("2025-W01")
                && ChartBucket.WOCHENTAG.cut("2021-01-03").equals("7") && ChartBucket.QUARTAL.cut("2024-10-01").equals("2024-Q4"));
        check("Beschriftungen: Monat und Tag mit Namen, Woche und Quartal lesbar, sonst der Schlüssel",
                ChartBucket.MONAT_IM_JAHR.label("03").equals("Mär") && ChartBucket.MONAT_IM_JAHR.label("12").equals("Dez")
                && ChartBucket.WOCHENTAG.label("1").equals("Mo") && ChartBucket.WOCHENTAG.label("7").equals("So")
                && ChartBucket.WOCHE.label("2020-W53").equals("2020 KW 53") && ChartBucket.QUARTAL.label("2024-Q1").equals("2024 Q1")
                && ChartBucket.STUNDE.label("2024-02-29 13:00").equals("2024-02-29 13:00") && ChartBucket.TAG.label("(null)").equals("(null)")
                && ChartBucket.WOCHENTAG.label("x").equals("x"));

        ResultCursor c = stays(480);
        ChartSpec q = spec(ChartKind.BALKEN, ZEIT, ChartAgg.SUMME, GAESTE);
        q.setBucket(ChartBucket.QUARTAL);
        ChartData quarters = local(c, q);
        double all = 0;
        for (int i = 0; i < 480; i++) {
            all += gaeste(i);
        }
        check("Je Quartal: 480 Zeilen alle 17 Stunden reichen über 2024 Q1 bis 2024 Q4, aufsteigend, zusammen alle Gäste: "
                + Arrays.toString(quarters.getCategories()), Arrays.equals(quarters.getCategories(),
                        new String[] {"2024 Q1", "2024 Q2", "2024 Q3", "2024 Q4"}) && near(sum(quarters), all));
        ChartSpec wd = q.copy();
        wd.setBucket(ChartBucket.WOCHENTAG);
        ChartData days = local(c, wd);
        ChartSpec moy = q.copy();
        moy.setBucket(ChartBucket.MONAT_IM_JAHR);
        moy.setKind(ChartKind.KURVE);
        ChartData months = local(c, moy);
        check("Je Wochentag Mo bis So, je Monat im Jahr Jan bis Dez, jeweils in dieser Reihenfolge: " + Arrays.toString(days.getCategories()),
                Arrays.equals(days.getCategories(), new String[] {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"})
                && months.getCategoryCount() == 12 && months.getCategory(0).equals("Jan") && months.getCategory(11).equals("Dez")
                && near(sum(days), all) && near(sum(months), all));
        boolean wednesdays = days.getRows(2).length > 0;
        for (int r : days.getRows(2)) {
            wednesdays &= zeit(r).getDayOfWeek() == java.time.DayOfWeek.WEDNESDAY;
        }
        check("  … die Zeilen von „Mi“ sind alle an einem Mittwoch: " + days.getRows(2).length, wednesdays);
        ChartSpec weeks = q.copy();
        weeks.setBucket(ChartBucket.WOCHE);
        ChartData bw = local(c, weeks);
        weeks.setKind(ChartKind.KURVE);
        ChartData w = local(c, weeks);
        check("Je Kalenderwoche: als Kurve „2024 KW 01“ bis „2024 KW 49“ aufsteigend, als Balken die letzten 24: " + w.getCategory(0)
                + " … " + w.getCategory(w.getCategoryCount() - 1) + " | " + bw.getNote(), w.getCategory(0).equals("2024 KW 01")
                && w.getCategoryCount() == 49 && w.getCategory(48).equals("2024 KW 49") && near(sum(w), all)
                && bw.getCategoryCount() == 24 && bw.getCategory(0).equals("2024 KW 26") && bw.getNote().contains("die letzten 24 von 49"));
        ChartSpec hours = q.copy();
        hours.setBucket(ChartBucket.STUNDE);
        ChartData h = local(c, hours);
        check("Je Stunde: die Minuten fallen weg", h.getCategory(0).endsWith(":00") && h.getCategory(0).length() == 16);

        ChartSpec split = spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE);
        split.setSplit(ZEIT);
        split.setSplitBucket(ChartBucket.QUARTAL);
        ChartData byQuarter = local(c, split);
        check("Aufteilen nach Datum in der gewählten Stufe: vier Reihen „2024 Q1“ bis „2024 Q4“, Schlüssel „2024-Q1“ …: "
                + Arrays.toString(byQuarter.getSeriesKeys()), byQuarter.getSeriesCount() == 4 && byQuarter.getSeriesName(0).equals("2024 Q1")
                && byQuarter.getSeriesKeys()[3].equals("2024-Q4") && near(sum(byQuarter), all));
        split.setSplitBucket(ChartBucket.WOCHENTAG);
        ChartData byDay = local(c, split);
        check("  … und nach Wochentag: sieben Werte, Balken zeigen wie bei jedem Datum die letzten sechs, beschriftet Di bis So: "
                + byDay.getNote(), byDay.getSeriesCount() == 6 && byDay.getSeriesName(0).equals("Di")
                && byDay.getSeriesName(5).equals("So") && byDay.getSeriesKeys()[5].equals("7") && byDay.getNote().contains("ZEIT: die letzten 6 von 7"));
    }

    // ------------------------------------------------------------------ Vorschlag der Stufe

    private static void testSuggestion() throws Exception {
        System.out.println("Vorschlag der Zeitstufe");
        List<String> minutes = new ArrayList<String>();
        for (int i = 0; i < 200; i++) {
            minutes.add(text(LocalDateTime.of(2026, 3, 1, 0, 0).plusMinutes(i * 14L + i % 5)));
        }
        List<String> july = new ArrayList<String>();
        for (int i = 0; i < 100; i++) {
            july.add(LocalDate.of(2026, 7, 1 + i % 28).toString());
        }
        List<String> year = new ArrayList<String>();
        for (int i = 0; i < 100; i++) {
            year.add(LocalDate.of(2025, 1 + i % 12, 1 + i % 28).toString());
        }
        List<String> years = new ArrayList<String>();
        for (int i = 0; i < 100; i++) {
            years.add(LocalDate.of(2023 + i % 3, 1 + i % 12, 3).toString());
        }
        List<String> oneDay = new ArrayList<String>();
        for (int i = 0; i < 40; i++) {
            oneDay.add(text(LocalDateTime.of(2026, 5, 4, 8 + i % 5, i)));
        }
        ResultCursor m = times(minutes);
        check("Kategorie: 200 Zeitpunkte über zwei Tage, minutengenau: vorgeschlagen ist jetzt die Stunde (47 Werte), nicht mehr der Tag",
                ChartAdvisor.bucketFor(m, 0) == ChartBucket.STUNDE);
        check("  … ein reines Datum bleibt beim Tag, die Stunde nur bei echten Uhrzeiten", ChartAdvisor.bucketFor(times(july), 0) == ChartBucket.TAG
                && ChartAdvisor.bucketFor(times(oneDay), 0) == ChartBucket.OHNE);
        check("Reihen: 28 Julitage bei höchstens 6 Reihen die Kalenderwoche, bei 40 der Tag", ChartAdvisor.bucketFor(times(july), 0, 6)
                == ChartBucket.WOCHE && ChartAdvisor.bucketFor(times(july), 0, 40) == ChartBucket.TAG);
        check("  … ein Jahr bei 6 das Quartal, bei 12 der Monat; drei Jahre bei 6 das Jahr; fünf Stunden eines Tages die Stunde",
                ChartAdvisor.bucketFor(times(year), 0, 6) == ChartBucket.QUARTAL && ChartAdvisor.bucketFor(times(year), 0, 12) == ChartBucket.MONAT
                && ChartAdvisor.bucketFor(times(years), 0, 6) == ChartBucket.JAHR
                && ChartAdvisor.bucketFor(times(oneDay), 0, ChartKind.MAX_FACETS) == ChartBucket.STUNDE);
        check("  … passt nicht einmal das Jahr, bleibt es beim Jahr", ChartAdvisor.bucketFor(times(years), 0, 2) == ChartBucket.JAHR);
    }

    // ------------------------------------------------------------------ Kleine Bilder im Speicher

    private static void testFacets() throws Exception {
        System.out.println("Kleine Bilder aus geladenen Zeilen");
        boolean kinds = true;
        for (ChartKind k : ChartKind.values()) {
            boolean expected = k == ChartKind.BALKEN || k == ChartKind.KURVE || k == ChartKind.PRISMA || k == ChartKind.KREIS
                    || k == ChartKind.EISBERG || k == ChartKind.RADAR || k == ChartKind.BLASEN;
            kinds &= k.supportsFacets() == expected;
        }
        check("Kleine Bilder für Balken, Kurve, Prisma, Kreis, Eisberg, Radar und Blasen; höchstens neun",
                kinds && ChartKind.MAX_FACETS == 9);

        ResultCursor c = stays(480);
        ChartData d = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), ART, null));
        check("Je ART ein Bild, dazu „(null)“; jedes mit den acht Orten des ganzen Diagramms: " + d.getPanelNames(), d.hasPanels()
                && d.getPanels().size() == 5 && d.getPanelNames().contains("(null)") && d.getFacetName().equals("ART")
                && d.getPanels().get(0).getCategoryCount() == 8 && Arrays.equals(d.getPanels().get(3).getCategories(), d.getCategories()));
        boolean bySize = true;
        for (int i = 1; i < d.getPanels().size(); i++) {
            bySize &= sum(d.getPanels().get(i - 1)) >= sum(d.getPanels().get(i));
        }
        check("Text ordnet die Bilder nach Größe; zusammen ergeben sie das ganze Diagramm " + sumsUp(d), bySize && sumsUp(d).isEmpty());
        check("Gemeinsamer Maßstab: von 0 bis zum größten Wert aller Bilder: " + d.getScaleMax(), near(d.getScaleMax(), panelMax(d))
                && d.getScaleMin() == 0 && d.getScaleMax() < d.max());
        check("Titel und Bild-Text: " + d.getTitle() + " | " + d.getPanels().get(0).getFacetText(),
                d.getTitle().equals("Summe GAESTE je ORT, in kleinen Bildern nach ART")
                && d.getPanels().get(0).getFacetText().equals("ART = " + d.getPanelNames().get(0)) && d.getFacetText().isEmpty()
                && !d.getPanels().get(0).hasPanels());
        int rows = 0;
        boolean right = true;
        for (int p = 0; p < d.getPanels().size(); p++) {
            ChartData panel = d.getPanels().get(p);
            String name = d.getPanelNames().get(p);
            for (int k = 0; k < panel.getCategoryCount(); k++) {
                for (int r : panel.getRows(k)) {
                    rows++;
                    Cell a = c.getRow(r)[ART];
                    right &= (a.isNull() ? "(null)" : a.getText()).equals(name) && c.getRow(r)[ORT].getText().equals(panel.getCategory(k));
                    right &= panel.categoryOfRow(r) == k;
                }
            }
        }
        check("Jede Zeile steht in genau einem Bild, bei ihrem Ort: " + rows, rows == 480 && right);

        ChartData stufen = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), STUFE, null));
        check("Eine Zahl ordnet die Bilder aufsteigend: " + stufen.getPanelNames(), stufen.getPanelNames().equals(Arrays.asList("0", "1", "2")));

        ChartData monthsSum = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), ZEIT, ChartBucket.MONAT));
        check("Zwölf Monate als Bilder: die letzten acht und „Übrige (4)“, die Zeile darunter sagt es: " + monthsSum.getPanelNames()
                + " | " + monthsSum.getNote(), monthsSum.getPanels().size() == 9 && monthsSum.getPanelNames().get(0).equals("2024-05")
                && monthsSum.getPanelNames().get(8).equals("Übrige (4)") && sumsUp(monthsSum).isEmpty()
                && monthsSum.getNote().contains("ZEIT: die letzten 8 von 12, der Rest unter „Übrige“")
                && monthsSum.getTitle().endsWith("in kleinen Bildern nach ZEIT (je Monat)"));
        boolean early = true;
        ChartData restPanel = monthsSum.getPanels().get(8);
        int restRows = 0;
        for (int k = 0; k < restPanel.getCategoryCount(); k++) {
            for (int r : restPanel.getRows(k)) {
                restRows++;
                early &= zeit(r).getMonthValue() <= 4;
            }
        }
        check("  … „Übrige“ hat genau die Zeilen von Januar bis April: " + restRows, early && restRows > 0);
        ChartData monthsAvg = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.MITTEL, GAESTE), ZEIT, ChartBucket.MONAT));
        double mean = 0;
        int count = 0;
        for (int i = 0; i < 480; i++) {
            if (zeit(i).getMonthValue() == 12 && ORTE[i % 8].equals(monthsAvg.getCategory(0))) {
                mean += gaeste(i);
                count++;
            }
        }
        mean /= count;
        check("Ein Mittelwert lässt sich nicht zusammenlegen: die letzten neun Monate, kein „Übrige“; jedes Bild rechnet aus seinen Zeilen: "
                + monthsAvg.getNote(), monthsAvg.getPanels().size() == 9 && monthsAvg.getPanelNames().get(0).equals("2024-04")
                && monthsAvg.getNote().contains("ZEIT: die letzten 9 von 12") && !monthsAvg.getPanelNames().contains("Übrige (3)")
                && near(monthsAvg.getPanels().get(8).getValue(0, 0), mean));
        ChartData kais = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.ANZAHL), KAI, null));
        check("Zwölf Kais als Bilder: die größten acht und „Übrige (4)“: " + kais.getNote(), kais.getPanels().size() == 9
                && kais.getPanelNames().get(8).equals("Übrige (4)") && kais.getNote().contains("KAI: die größten 8 von 12, der Rest unter „Übrige“")
                && sumsUp(kais).isEmpty() && near(sum(kais), 480));

        // der Rest des ganzen Diagramms gilt auch in jedem Bild
        ChartData pies = local(c, facet(spec(ChartKind.KREIS, KAI, ChartAgg.SUMME, GAESTE), STUFE, null));
        check("Kreis je KAI (acht und „Übrige (4)“) in drei Bildern nach STUFE: Jedes Bild hat dieselben neun Stücke, auch den Rest: "
                + Arrays.toString(pies.getPanels().get(1).getCategories()), pies.getCategoryCount() == 9
                && Arrays.equals(pies.getPanels().get(1).getCategories(), pies.getCategories()) && pies.getCategory(8).equals("Übrige (4)")
                && sumsUp(pies).isEmpty() && pies.getPanels().get(2).getValue(0, 8) > 0);
        ChartSpec cross = facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), STUFE, null);
        cross.setSplit(KAI);
        ChartData crossed = local(c, cross);
        boolean sameSeries = true;
        for (ChartData p : crossed.getPanels()) {
            for (int s = 0; s < p.getSeriesCount(); s++) {
                sameSeries &= p.getSeriesName(s).equals(crossed.getSeriesName(s));
            }
            sameSeries &= p.getSeriesCount() == crossed.getSeriesCount() && Arrays.equals(p.getSeriesKeys(), crossed.getSeriesKeys());
        }
        check("Aufteilen und kleine Bilder zugleich: jedes Bild mit den Reihen des ganzen, auch „Übrige (7)“; zusammen das ganze: "
                + Arrays.toString(crossed.getSeriesKeys()), crossed.isSplit() && crossed.getSeriesCount() == 6 && sameSeries
                && crossed.getSeriesName(5).equals("Übrige (7)") && sumsUp(crossed).isEmpty());
        ChartData none = local(c, facet(spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, GAESTE), ART, null));
        check("Ohne Kategorie: je Bild ein Balken „Gesamt“", none.getPanels().size() == 5 && none.getPanels().get(0).getCategoryCount() == 1
                && sumsUp(none).isEmpty());

        boolean ignored = !local(c, facet(spec(ChartKind.BALKEN, ART, ChartAgg.SUMME, GAESTE), ART, null)).hasPanels()
                && !local(c, facet(spec(ChartKind.STREUUNG, ORT, ChartAgg.KEINE, GAESTE, UMSATZ), ART, null)).hasPanels()
                && !local(c, facet(spec(ChartKind.HISTOGRAMM, -1, ChartAgg.ANZAHL, GAESTE), ART, null)).hasPanels()
                && !local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.KEINE, GAESTE), ART, null)).hasPanels()
                && !local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), 99, null)).hasPanels();
        ChartSpec sameAsSplit = facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), ART, null);
        sameAsSplit.setSplit(ART);
        check("Keine Bilder, wo sie nicht gehen: dieselbe Spalte wie Kategorie oder Aufteilen, Streuung, Histogramm, ohne Verdichtung,"
                + " eine Spalte, die es nicht gibt", ignored && !local(c, sameAsSplit).hasPanels());
        ChartSpec gel = facet(spec(ChartKind.GELAENDE, ORT, ChartAgg.SUMME, GAESTE), STUFE, null);
        gel.setSplit(ART);
        check("  … und im Gelände, das schon zwei Richtungen hat", !local(c, gel).hasPanels());
        ChartSpec onlySelection = facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), ART, null);
        onlySelection.setBasis(ChartBasis.AUSWAHL);
        final ChartData[] sel = new ChartData[1];
        int[] chosen = new int[40];
        for (int i = 0; i < chosen.length; i++) {
            chosen[i] = i * 3;
        }
        ChartLoader.load(c, onlySelection, chosen, null, null, x -> sel[0] = x);
        int selRows = 0;
        for (ChartData p : sel[0].getPanels()) {
            for (int k = 0; k < p.getCategoryCount(); k++) {
                selRows += p.getRows(k).length;
            }
        }
        check("„Nur die Auswahl“: die Bilder aus den 40 gewählten Zeilen", sel[0].hasPanels() && selRows == 40 && sumsUp(sel[0]).isEmpty());
    }

    // ------------------------------------------------------------------ Kleine Bilder aus der Datenbank

    private static void testFacetsDatabase() throws Exception {
        System.out.println("Kleine Bilder aus der Datenbank");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(session(db, "lader18"));
        final ResultCursor c = open(runner, "SELECT * FROM kanten gen_500");
        ChartSpec weeks = facet(spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2), 3, ChartBucket.WOCHE);
        String week = "TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'IYYY\"-W\"IW')";
        check("Die Abfrage der Bilder: ein dritter Schlüssel K3 im SELECT und im GROUP BY", ChartSql.wrapFacets(c, weeks).equals(
                "SELECT DIAGRAMM_Q.\"STREET_NAME\" AS K, " + week + " AS K3, SUM(DIAGRAMM_Q.\"LENGTH_METERS\") AS V1\n  FROM (\n"
                + "SELECT * FROM kanten gen_500\n) DIAGRAMM_Q\n GROUP BY DIAGRAMM_Q.\"STREET_NAME\", " + week)
                && ChartSql.wrap(c, weeks).equals(ChartSql.wrap(c, spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2))));
        ChartSpec crossed = facet(spec(ChartKind.BALKEN, -1, ChartAgg.ANZAHL), 3, ChartBucket.WOCHE);
        crossed.setSplit(1);
        check("  … mit Aufteilen und ohne Kategorie: K, K2, K3", ChartSql.wrapFacets(c, crossed).equals("SELECT 'Gesamt' AS K,"
                + " DIAGRAMM_Q.\"STREET_NAME\" AS K2, " + week + " AS K3, COUNT(*) AS V1\n  FROM (\nSELECT * FROM kanten gen_500\n) DIAGRAMM_Q\n"
                + " GROUP BY DIAGRAMM_Q.\"STREET_NAME\", " + week));

        ChartSpec q = spec(ChartKind.BALKEN, 3, ChartAgg.SUMME, 2);
        q.setBucket(ChartBucket.QUARTAL);
        ChartSpec qs = spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2);
        qs.setSplit(3);
        qs.setSplitBucket(ChartBucket.MONAT_IM_JAHR);
        check("Kategorie je Quartal und Aufteilen je Monat im Jahr: Die Abfrage gruppiert nach der Maske der gewählten Stufe",
                ChartSql.wrap(c, q).startsWith("SELECT TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'YYYY\"-Q\"Q') AS K, SUM(")
                && ChartSql.wrap(c, q).endsWith("GROUP BY TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'YYYY\"-Q\"Q')")
                && ChartSql.wrap(c, qs).contains(", TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'MM') AS K2, ")
                && ChartSql.wrap(c, qs).endsWith("GROUP BY DIAGRAMM_Q.\"STREET_NAME\", TO_CHAR(DIAGRAMM_Q.\"ANGELEGT\", 'MM')"));
        ChartData qDb = load(c, q, runner, null);
        ChartData qsDb = load(c, qs, runner, null);
        check("  … und bekommt aus der Datenbank „2026 Q3“ und die Reihe „Jul“: " + Arrays.toString(qDb.getCategories()) + " "
                + names(qsDb), qDb.isFromDatabase() && Arrays.equals(qDb.getCategories(), new String[] {"2026 Q3"})
                && qsDb.isFromDatabase() && names(qsDb).equals("[Jul]") && db.chartQueries == 2);
        db.chartQueries = 0;

        Map<String, List<String[]>> cache = new HashMap<String, List<String[]>>();
        ChartData fromDb = load(c, weeks, runner, cache);
        check("Fehlen noch Zeilen, fragt die Ansicht die Datenbank zweimal: das ganze Diagramm und die Bilder; fünf Kalenderwochen: "
                + fromDb.getPanelNames(), db.chartQueries == 2 && fromDb.isFromDatabase() && fromDb.getPanelNames().equals(Arrays.asList(
                        "2026 KW 27", "2026 KW 28", "2026 KW 29", "2026 KW 30", "2026 KW 31")) && fromDb.getCategoryCount() == 8
                && sumsUp(fromDb).isEmpty() && fromDb.getNote().startsWith("ganzes Ergebnis, von der Datenbank verdichtet"));
        int attached = 0;
        boolean right = true;
        for (int p = 0; p < fromDb.getPanels().size(); p++) {
            ChartData panel = fromDb.getPanels().get(p);
            for (int k = 0; k < panel.getCategoryCount(); k++) {
                for (int r : panel.getRows(k)) {
                    attached++;
                    right &= ChartBucket.WOCHE.label(ChartBucket.WOCHE.cut(c.getRow(r)[3].getText())).equals(fromDb.getPanelNames().get(p))
                            && c.getRow(r)[1].getText().equals(panel.getCategory(k));
                }
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrem Bild und ihrer Straße: " + attached, attached == 200 && right);
        ChartData again = load(c, weeks, runner, cache);
        ChartSpec asPies = weeks.copy();
        asPies.setKind(ChartKind.KREIS);
        ChartData pies = load(c, asPies, runner, cache);
        check("Dieselben Bilder noch einmal, auch als Kreise: keine neue Frage", db.chartQueries == 2 && again.getPanels().size() == 5
                && pies.getPanels().size() == 5 && pies.getCategoryCount() == 8);

        ChartSpec days = facet(spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2), 3, ChartBucket.TAG);
        ChartSpec[] specs = {weeks, crossed, days, facet(spec(ChartKind.RADAR, 1, ChartAgg.MAXIMUM, 2), 3, ChartBucket.WOCHENTAG),
            facet(spec(ChartKind.KURVE, 3, ChartAgg.MITTEL, 2), 1, null), facet(spec(ChartKind.BALKEN, 1, ChartAgg.ANZAHL), 0, null)};
        ChartData[] db1 = new ChartData[specs.length];
        for (int i = 0; i < specs.length; i++) {
            db1[i] = load(c, specs[i], runner, null);
        }
        check("28 Tage als Bilder: die letzten acht und „Übrige (20)“; 500 IDs: die größten acht und der Rest: " + db1[2].getNote(),
                db1[2].getPanels().size() == 9 && db1[2].getPanelNames().get(8).equals("Übrige (20)")
                && db1[2].getPanelNames().get(0).equals("2026-07-21") && sumsUp(db1[2]).isEmpty()
                && db1[5].getPanels().size() == 9 && db1[5].getPanelNames().get(8).equals("Übrige (492)"));
        check("Wochentage als Bilder heißen Mo bis So: " + db1[3].getPanelNames(), db1[3].getPanelNames().equals(Arrays.asList(
                "Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")));
        final boolean[] all = new boolean[1];
        ui(() -> runner.fetchAll(c, () -> all[0] = true));
        waitFor(() -> all[0], 8000);
        int queries = db.chartQueries;
        StringBuilder diff = new StringBuilder();
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner, null);
            String d = mem == null || mem.isFromDatabase() ? "nicht im Speicher" : facetDifference(db1[i], mem);
            if (!d.isEmpty()) {
                diff.append(" [").append(specs[i]).append(": ").append(d).append(']');
            }
        }
        check("Ganz geladen rechnet der Speicher und kommt in allen sechs Fällen auf dieselben Bilder wie die Datenbank:" + diff,
                c.getRowCount() == 500 && diff.length() == 0 && db.chartQueries == queries);

        ResultCursor twice = open(runner, "SELECT a.*, a.id AS doppelt FROM kanten a gen_300");
        ChartData fallback = twice == null ? null : load(twice, weeks, runner, null);
        check("Lehnt die Datenbank ab, rechnet der Speicher die Bilder aus den geladenen Zeilen, mit Begründung: "
                + (fallback == null ? "kein Ergebnis" : fallback.getNote()), fallback != null && !fallback.isFromDatabase()
                && fallback.hasPanels() && fallback.getNote().startsWith("Die Datenbank konnte nicht verdichten (ORA-00918"));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ FStyle

    private static void testComponents() throws Exception {
        System.out.println("FStyle: vorgegebener Bereich und Bezugsgrößen");
        final double[] got = new double[6];
        ui(() -> {
            FBarChart bars = new FBarChart();
            bars.setNiceAxis(true);
            DefaultFBarChartModel m = new DefaultFBarChartModel("t", new String[] {"a", "b", "c"});
            m.addDataset(new FBarChartDataset("x", Color.CYAN, new double[] {3, 7, 10}));
            bars.setModel(m);
            bars.finishAnimation();
            paint(bars, 400, 300);
            got[0] = bars.getAxisMaximum();
            bars.setAxisRange(0, 85);
            paint(bars, 400, 300);
            got[1] = bars.getAxisMaximum();
            bars.setAxisRange(Double.NaN, Double.NaN);
            paint(bars, 400, 300);
            got[2] = bars.getAxisMaximum();

            FCurveLineChart curve = new FCurveLineChart();
            DefaultCurveLineChartModel cm = new DefaultCurveLineChartModel();
            cm.setCategories(Arrays.asList("a", "b", "c"));
            cm.addSeries(new FCurveSeries("x", new double[] {3, 7, 10}, Color.CYAN, Color.BLUE));
            curve.setModel(cm);
            paint(curve, 400, 300);
            got[3] = curve.getAxisMaximum();
            curve.setAxisRange(0, 85);
            paint(curve, 400, 300);
            got[4] = curve.getAxisMaximum();
        });
        check("FBarChart.setAxisRange: Die Achse reicht bis mindestens 85, ohne Bereich wieder bis zu den Werten: " + got[0] + " / " + got[1]
                + " / " + got[2], got[0] >= 10 && got[0] < 85 && got[1] >= 85 && got[1] < 120 && got[2] == got[0]);
        check("FCurveLineChart.setAxisRange und getAxisMaximum: " + got[3] + " / " + got[4], got[3] >= 10 && got[3] < 85 && got[4] >= 85);
        DefaultFGravityBubbleChartModel bm = new DefaultFGravityBubbleChartModel();
        bm.add(new FBubbleEntry("a", 5, Color.CYAN, Color.BLUE, "g"));
        double plain = bm.getMaxValue();
        bm.setReferenceMaximum(40);
        double ref = bm.getMaxValue();
        bm.setReferenceMaximum(0);
        DefaultFIcebergChartModel im = new DefaultFIcebergChartModel();
        im.add(new FIceberg("a", 3, 2));
        double berg = im.getMaxTotal();
        im.setReferenceTotal(50);
        check("Blasen und Eisberg: ein Bezugswert macht gleiche Werte in mehreren Diagrammen gleich groß", plain == 5 && ref == 40
                && bm.getMaxValue() == 5 && berg == 5 && im.getMaxTotal() == 50 && im.getReferenceTotal() == 50);
    }

    // ------------------------------------------------------------------ Darstellungen

    private static void testFaces() throws Exception {
        System.out.println("Darstellungen in kleinen Bildern");
        final ResultCursor c = stays(480);
        final ChartData d = local(c, facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, GAESTE), ART, null));
        final double[] bars = new double[d.getPanels().size()];
        final double[] ranges = new double[4];
        final float[] radar = new float[d.getPanels().size()];
        final double[] refs = new double[3];
        ui(() -> {
            for (int i = 0; i < bars.length; i++) {
                ChartFaces.Bars f = (ChartFaces.Bars) ChartFaces.create(ChartKind.BALKEN);
                f.setCompact(true);
                f.setScale(d);
                f.show(d.getPanels().get(i));
                f.settle();
                paint(f.getComponent(), 300, 200);
                bars[i] = f.getChart().getAxisMaximum();
                if (i == 0) {
                    ranges[0] = f.getChart().getAxisRangeMaximum();
                    f.setScale(null);
                    f.show(d.getPanels().get(i));
                    ranges[1] = f.getChart().getAxisRangeMaximum();
                }
                ChartFaces.Radar r = (ChartFaces.Radar) ChartFaces.create(ChartKind.RADAR);
                r.setCompact(true);
                r.setScale(d);
                r.show(d.getPanels().get(i));
                radar[i] = r.getChart().getModel().getDimensions().get(0).getMaxValue();
            }
            ChartFaces.Curve cv = (ChartFaces.Curve) ChartFaces.create(ChartKind.KURVE);
            cv.setScale(d);
            cv.show(d.getPanels().get(2));
            ranges[2] = cv.getChart().getAxisRangeMaximum();
            ChartFaces.Bubbles b = (ChartFaces.Bubbles) ChartFaces.create(ChartKind.BLASEN);
            b.setScale(d);
            b.show(d.getPanels().get(1));
            refs[0] = ((DefaultFGravityBubbleChartModel) b.getChart().getModel()).getReferenceMaximum();
            ChartFaces.Iceberg ib = (ChartFaces.Iceberg) ChartFaces.create(ChartKind.EISBERG);
            ib.setCompact(true);
            ib.setScale(d);
            ib.show(d.getPanels().get(1));
            refs[1] = ((DefaultFIcebergChartModel) ib.getChart().getModel()).getReferenceTotal();
            refs[2] = ib.getChart().getRenderScale();
        });
        boolean sameAxis = true;
        for (double v : bars) {
            sameAxis &= v == bars[0];
        }
        boolean sameRadar = true;
        for (float v : radar) {
            sameRadar &= v == radar[0];
        }
        check("Balken: alle fünf Bilder mit derselben Achse bis " + bars[0] + " (größter Wert " + d.getScaleMax() + ")", sameAxis
                && bars[0] >= d.getScaleMax() && ranges[0] == d.getScaleMax() && Double.isNaN(ranges[1]));
        check("Radar mit derselben Skala in jedem Bild, Kurve mit demselben Bereich: " + radar[0], sameRadar && radar[0] >= d.getScaleMax()
                && ranges[2] == d.getScaleMax());
        check("Blasen und Eisberg rechnen mit dem Bezug aller Bilder; der Eisberg klein gröber: " + refs[1] + ", " + refs[2],
                refs[0] == d.getScaleMax() && refs[1] == d.getScaleTotal() && d.getScaleTotal() >= d.getScaleMax() && refs[2] == 0.5);

        final FacetGrid[] grid = new FacetGrid[1];
        final List<Integer> picks = new ArrayList<Integer>();
        final int[] sel = new int[5];
        check("Das Raster: ein Bild allein, zwei und drei nebeneinander, vier als 2 × 2, ab fünf drei Spalten",
                FacetGrid.columns(1) == 1 && FacetGrid.columns(2) == 2 && FacetGrid.columns(3) == 3 && FacetGrid.columns(4) == 2
                && FacetGrid.columns(5) == 3 && FacetGrid.columns(9) == 3);
        ui(() -> {
            grid[0] = new FacetGrid();
            grid[0].setPick((panel, category) -> picks.add(Integer.valueOf(panel * 100 + category)));
            grid[0].show(ChartKind.BALKEN, d);
            paint(grid[0], 900, 600);
            ((ChartFaces.Bars) grid[0].getFaces().get(3)).getChart().simulateClickForTest(-5, -5);
        });
        check("Das Raster zeigt fünf Bilder in drei Spalten, über jedem sein Wert: " + grid[0].getHeads(), grid[0].getFaces().size() == 5
                && grid[0].getColumns() == 3 && grid[0].getHeads().equals(d.getPanelNames()) && grid[0].getKind() == ChartKind.BALKEN
                && grid[0].getCell(4).getWidth() > 200);
        check("Ein Klick ins Leere eines Bildes meldet das Bild und keine Kategorie: " + picks, picks.equals(Arrays.asList(Integer.valueOf(299))));
        ui(() -> {
            grid[0].selectRow(17);
            for (int i = 0; i < 5; i++) {
                sel[i] = grid[0].getFaces().get(i).getSelected();
            }
        });
        int marked = 0;
        int where = -1;
        for (int i = 0; i < 5; i++) {
            if (sel[i] >= 0) {
                marked++;
                where = i;
            }
        }
        String art17 = art(17) == null ? "(null)" : art(17);
        check("Eine Zeile markiert ihren Ort nur in dem Bild ihrer ART (" + art17 + ")", marked == 1
                && d.getPanelNames().get(where).equals(art17) && d.getPanels().get(where).getCategory(sel[where]).equals(ORTE[17 % 8]));
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw18-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw18.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final ResultGrid grid = w[0].getSheets().getResultView();
        final ChartView view = w[0].getChartView();
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM kanten gen_500;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 200, 6000);
        ui(() -> w[0].getBefehle().finde("chart.add").ausfuehren());
        boolean opened = waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_CHART) && view.getData() != null && !view.isLoading(), 6000);
        check("Balken je Straße; die Auswahl „Kleine Bilder“ steht da, noch ohne Spalte und ohne Zeitstufe", opened
                && view.getFace().getKind() == ChartKind.BALKEN && view.getFacetBox().isVisible() && view.getFacetBox().getSelectedIndex() == 0
                && !view.getFacetBucketBox().isVisible() && !view.getSplitBucketBox().isVisible() && view.getGrid() == null);
        final int before = db.chartQueries;
        final int asked = view.getQueryCount();

        ui(() -> view.getFacetBox().setSelectedItem("ANGELEGT"));
        boolean panels = waitFor(() -> !view.isLoading() && view.getGrid() != null, 6000);
        check("Kleine Bilder nach ANGELEGT: vorgeschlagen ist die Kalenderwoche, fünf Bilder; nur die Abfrage der Bilder ist neu: "
                + view.getTitleText(), panels && view.getSpec().getFacetBucket() == ChartBucket.WOCHE && view.getFacetBucketBox().isVisible()
                && view.getFacetBucketBox().getSelectedItem() == ChartBucket.WOCHE && view.getGrid().getFaces().size() == 5
                && db.chartQueries == before + 1 && view.getQueryCount() == asked + 1 && view.getFace() == null
                && view.getTitleText().startsWith("Summe LENGTH_METERS je STREET_NAME, in kleinen Bildern nach ANGELEGT (je Kalenderwoche)"));
        final double[] axes = new double[5];
        waitFor(() -> view.getGrid().getCell(0).getWidth() > 100, 3000);
        ui(() -> {
            for (int i = 0; i < 5; i++) {
                ChartFaces.Bars b = (ChartFaces.Bars) view.getGrid().getFaces().get(i);
                b.settle();
                axes[i] = b.getChart().getAxisRangeMaximum();
            }
        });
        boolean shared = true;
        for (double a : axes) {
            shared &= a == view.getData().getScaleMax() && a > 0;
        }
        check("Die Bilder stehen in drei Spalten, mit demselben Maßstab; über jedem seine Woche: " + view.getGrid().getHeads(), shared
                && view.getGrid().getColumns() == 3 && view.getGrid().getHeads().get(0).equals("2026 KW 27"));
        shot(w[0].getFrame().getRootPane(), "kleine_bilder_woche");

        ui(() -> view.simulatePanelPickForTest(1, 0));
        final ChartData kw28 = view.getData().getPanels().get(1);
        final String street = kw28.getCategory(0);
        boolean rows = grid.getTable().getSelectedRowCount() == kw28.getRows(0).length && kw28.getRows(0).length > 0;
        for (int r : grid.getTable().getSelectedRows()) {
            rows &= grid.getResult().getRow(r)[1].getText().equals(street)
                    && ChartBucket.WOCHE.cut(grid.getResult().getRow(r)[3].getText()).equals("2026-W28");
        }
        check("Ein Klick in ein Bild wählt im Grid die Zeilen dieser Woche und Straße: " + w[0].getStatusBar().getMessage(), rows
                && w[0].getStatusBar().getMessage().startsWith("ANGELEGT = 2026 KW 28, STREET_NAME = " + street + ": "));
        int[] marks = new int[5];
        ui(() -> {
            for (int i = 0; i < 5; i++) {
                marks[i] = view.getGrid().getFaces().get(i).getSelected();
            }
        });
        check("  … nur dieses Bild hebt die Straße hervor", marks[1] == 0 && marks[0] == -1 && marks[2] == -1 && marks[4] == -1);
        ui(() -> grid.selectRow(10));
        final String week10 = ChartBucket.WOCHE.label(ChartBucket.WOCHE.cut(grid.getResult().getRow(10)[3].getText()));
        ui(() -> {
            for (int i = 0; i < 5; i++) {
                marks[i] = view.getGrid().getFaces().get(i).getSelected();
            }
        });
        int panel10 = view.getGrid().getHeads().indexOf(week10);
        int count = 0;
        for (int m : marks) {
            count += m >= 0 ? 1 : 0;
        }
        check("Eine Zeile im Grid markiert ihre Straße im Bild ihrer Woche (" + week10 + ")", panel10 >= 0 && count == 1
                && view.getData().getPanels().get(panel10).getCategory(marks[panel10]).equals(grid.getResult().getRow(10)[1].getText()));

        ui(() -> view.getFacetBucketBox().setSelectedItem(ChartBucket.TAG));
        boolean days = waitFor(() -> !view.isLoading() && view.getGrid() != null && view.getGrid().getFaces().size() == 9, 6000);
        check("„je Tag“ von Hand: 28 Tage, also die letzten acht und „Übrige (20)“; die Zeile darunter sagt es: " + view.getNoteText(),
                days && view.getGrid().getHeads().get(8).equals("Übrige (20)") && db.chartQueries == before + 2
                && view.getNoteText().contains("ANGELEGT: die letzten 8 von 28, der Rest unter „Übrige“"));
        ui(() -> view.getKinds().select(ChartKind.KURVE.ordinal()));
        boolean curves = waitFor(() -> !view.isLoading() && view.getGrid() != null && view.getGrid().getKind() == ChartKind.KURVE, 6000);
        check("Die gewählte Stufe bleibt, wenn die Art wechselt; als Kurven ohne neue Frage", curves
                && view.getSpec().getFacetBucket() == ChartBucket.TAG && db.chartQueries == before + 2
                && ((ChartFaces.Curve) view.getGrid().getFaces().get(3)).getChart().getAxisRangeMaximum() == view.getData().getScaleMax());
        ui(() -> view.getKinds().select(ChartKind.KREIS.ordinal()));
        boolean pies = waitFor(() -> !view.isLoading() && view.getGrid() != null && view.getGrid().getKind() == ChartKind.KREIS, 6000);
        check("Als Kreise: Die Zeile darunter sagt, dass sie Anteile zeigen: " + view.getNoteText(), pies
                && view.getNoteText().contains("Kreis zeigt Anteile je Bild; die Größen vergleichen Balken"));
        ui(() -> view.getFacetBucketBox().setSelectedItem(ChartBucket.WOCHE));
        waitFor(() -> !view.isLoading() && view.getGrid() != null && view.getGrid().getFaces().size() == 5, 6000);
        shot(w[0].getFrame().getRootPane(), "kleine_bilder_kreis");
        ui(() -> view.getKinds().select(ChartKind.GELAENDE.ordinal()));
        boolean flat = waitFor(() -> !view.isLoading() && view.getFace() != null, 6000);
        check("Das Gelände kennt keine kleinen Bilder: ein Diagramm, die Auswahl verschwindet", flat && view.getGrid() == null
                && !view.getFacetBox().isVisible() && !view.getFacetBucketBox().isVisible() && !view.getData().hasPanels());
        ui(() -> view.getKinds().select(ChartKind.BALKEN.ordinal()));
        boolean back = waitFor(() -> !view.isLoading() && view.getGrid() != null && view.getGrid().getKind() == ChartKind.BALKEN, 6000);
        final BufferedImage[] img = new BufferedImage[1];
        ui(() -> img[0] = view.renderImage());
        check("Zurück zu Balken: die Bilder sind wieder da; „Bild“ malt das ganze Raster: " + (img[0] == null ? "kein Bild"
                : img[0].getWidth() + " × " + img[0].getHeight()), back && img[0] != null && img[0].getWidth() == view.getStage().getWidth() * 2);
        ui(() -> view.getFacetBox().setSelectedIndex(0));
        boolean single = waitFor(() -> !view.isLoading() && view.getGrid() == null && view.getFace() != null, 6000);
        check("„(keine)“: wieder ein Diagramm, ohne neue Frage", single && view.getFace().getKind() == ChartKind.BALKEN
                && !view.getData().hasPanels() && db.chartQueries == before + 2 && !view.getFacetBucketBox().isVisible());

        // Aufteilen nach Datum: Vorschlag je Art, bis der Benutzer selbst wählt
        ui(() -> view.getSplitBox().setSelectedItem("ANGELEGT"));
        boolean split = waitFor(() -> !view.isLoading() && view.getData().isSplit(), 6000);
        check("Aufteilen nach ANGELEGT: Für Balken (höchstens sechs Reihen) schlägt das Programm die Kalenderwoche vor: "
                + Arrays.toString(view.getLegend().getNames()), split && view.getSplitBucketBox().isVisible()
                && view.getSpec().getSplitBucket() == ChartBucket.WOCHE && view.getLegend().getNames().length == 5
                && view.getLegend().getNames()[0].equals("2026 KW 27"));
        ui(() -> view.getKinds().select(ChartKind.RADAR.ordinal()));
        waitFor(() -> !view.isLoading() && view.getFace() != null && view.getFace().getKind() == ChartKind.RADAR, 6000);
        check("Radar zeigt ebenso höchstens sechs Reihen: weiter die Woche", view.getSpec().getSplitBucket() == ChartBucket.WOCHE);
        ui(() -> view.getSplitBucketBox().setSelectedItem(ChartBucket.WOCHENTAG));
        boolean wd = waitFor(() -> !view.isLoading() && view.getSpec().getSplitBucket() == ChartBucket.WOCHENTAG
                && view.getData().getSeriesCount() == 6, 6000);
        check("Von Hand „je Wochentag“: sieben Werte, das Radar zeigt die letzten sechs, Di bis So: " + names(view.getData()), wd
                && view.getData().getSeriesName(0).equals("Di") && view.getData().getSeriesName(5).equals("So"));
        ui(() -> view.getKinds().select(ChartKind.BALKEN.ordinal()));
        waitFor(() -> !view.isLoading() && view.getFace() != null && view.getFace().getKind() == ChartKind.BALKEN, 6000);
        check("  … und bleibt so, wenn die Art wechselt", view.getSpec().getSplitBucket() == ChartBucket.WOCHENTAG
                && view.getSplitBucketBox().getSelectedItem() == ChartBucket.WOCHENTAG);
        ui(() -> view.getSplitBox().setSelectedIndex(0));
        waitFor(() -> !view.isLoading() && !view.getData().isSplit(), 6000);
        ui(() -> view.getSplitBox().setSelectedItem("ANGELEGT"));
        waitFor(() -> !view.isLoading() && view.getData().isSplit(), 6000);
        check("Wer die aufteilende Spalte neu wählt, bekommt wieder den Vorschlag", view.getSpec().getSplitBucket() == ChartBucket.WOCHE
                && view.getSplitBucketBox().isVisible() && view.getSplitBucketBox().getSelectedItem() == ChartBucket.WOCHE);
        ui(() -> view.getFacetBox().setSelectedItem("ID"));
        boolean both = waitFor(() -> !view.isLoading() && view.getGrid() != null, 6000);
        check("Aufteilen und kleine Bilder zusammen: neun Bilder nach ID, die Legende der Wochen einmal darunter",
                both && view.getGrid().getFaces().size() == 9 && view.getLegend().isVisible() && view.getLegend().getNames().length == 5
                && !view.getFacetBucketBox().isVisible());
        shot(w[0].getFrame().getRootPane(), "kleine_bilder_aufgeteilt");
        ui(() -> w[0].getFrame().dispose());
    }

    private static String names(ChartData d) {
        StringBuilder sb = new StringBuilder("[");
        for (int s = 0; d != null && s < d.getSeriesCount(); s++) {
            sb.append(s == 0 ? "" : ", ").append(d.getSeriesName(s));
        }
        return sb.append(']').toString();
    }
}
