package com.dan.oradev;

import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.chart.ChartAgg;
import com.dan.oradev.chart.ChartBucket;
import com.dan.oradev.chart.ChartData;
import com.dan.oradev.chart.ChartKind;
import com.dan.oradev.chart.ChartLoader;
import com.dan.oradev.chart.ChartSpec;
import com.dan.oradev.chart.ChartSql;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 18 gegen die echte Datenbank dieses Rechners: Bilden die
 * Formatmasken der neuen Zeitstufen (Stunde, Kalenderwoche, Quartal, Monat
 * im Jahr, Wochentag) in der Datenbank dieselben Schlüssel wie das Programm
 * aus dem Text des Grids – für DATE mit und ohne Uhrzeit und für TIMESTAMP,
 * über die Jahreswechsel mit Woche 53 und Woche 1? Rechnet die Datenbank
 * Kreuztabellen nach diesen Stufen und kleine Bilder (zwei Abfragen) wie der
 * Speicher? Und hängen Woche und Wochentag wirklich nicht am NLS-Gebiet der
 * Sitzung?
 *
 * <p>Der Lauf liest nur. Seine Zeilen erzeugt er mit {@code CONNECT BY} aus
 * {@code DUAL}. Für die letzte Prüfung stellt er das Gebiet seiner eigenen
 * Sitzung ({@code ALTER SESSION SET NLS_TERRITORY}) kurz auf AMERICA und
 * danach zurück; an der Datenbank ändert das nichts.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils. Ohne Angabe
 * nimmt der Lauf das Profil DB02, wenn es eines gibt; sonst fragt er.</p>
 */
public final class Phase18Check {

    private static final String PREFERRED = "DB02";

    /** 1500 Zeilen: DATE mit Uhrzeit über drei Jahreswechsel (2020 hat KW 53), TIMESTAMP über den Wechsel 2024/25, DATE ohne Uhrzeit. */
    private static final String ROWS = "SELECT LEVEL AS id,\n"
            + "       'Ort ' || TO_CHAR(MOD(LEVEL, 7), 'FM00') AS ort,\n"
            + "       CASE WHEN MOD(LEVEL, 19) = 0 THEN NULL ELSE CHR(65 + MOD(LEVEL, 4)) END AS klasse,\n"
            + "       ROUND(MOD(LEVEL * 37, 400) / 7, 3) + 10 AS umsatz,\n"
            + "       DATE '2020-12-20' + MOD(LEVEL * 13, 1500) / 1.7 AS zeit,\n"
            + "       TIMESTAMP '2024-12-27 05:00:00' + NUMTODSINTERVAL(MOD(LEVEL * 131, 20000), 'MINUTE') AS ts,\n"
            + "       DATE '2024-02-26' + MOD(LEVEL, 400) AS tag\n"
            + "  FROM dual CONNECT BY LEVEL <= 1500";

    private static final int ORT = 1;
    private static final int KLASSE = 2;
    private static final int UMSATZ = 3;
    private static final int ZEIT = 4;
    private static final int TS = 5;
    private static final int TAG = 6;
    private static final String[] TIME_NAMES = {"ZEIT", "TS", "TAG"};
    private static final int[] TIME_COLUMNS = {ZEIT, TS, TAG};

    private static int passed;
    private static int failed;

    private Phase18Check() { }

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
        OraSession session = connect(args);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        SqlRunner runner = new SqlRunner(session);
        String territory = null;
        try {
            territory = scalar(session, "SELECT value FROM nls_session_parameters WHERE parameter = 'NLS_TERRITORY'");
            List<ChartData> memory = categories(runner);
            splits(runner);
            facets(runner);
            nls(runner, session, territory, memory);
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
            if (territory != null) {
                territory(session, territory);
            }
            runner.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Abfragen und Zahlen holen

    /** Ein offenes Ergebnis oder der Grund, warum es keines gibt. */
    private static final class Opened {
        ResultCursor cursor;
        String error;
    }

    /** Führt eine Abfrage aus wie ein Worksheet: Die erste Seite ist geladen, der Rest bleibt offen. */
    private static Opened open(final SqlRunner runner, final String sql) throws Exception {
        final Opened out = new Opened();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.run(new Object(), Collections.singletonList(new SqlStatement(sql, 0, sql.length(),
                SqlStatement.Kind.QUERY, "SELECT")), false, new RunListener() {
                    @Override
                    public void statementStarted(SqlStatement statement, int index, int total) { }

                    @Override
                    public void message(Tone tone, String text) { }

                    @Override
                    public void resultSet(ResultCursor cursor) {
                        out.cursor = cursor;
                    }

                    @Override
                    public void statementFailed(SqlStatement statement, OraError error) {
                        out.error = error.firstLine();
                    }

                    @Override
                    public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

                    @Override
                    public void finished(int statements, int errors, long millis, boolean cancelled) {
                        done[0] = true;
                    }
                }));
        if (!waitFor(() -> done[0], 120000)) {
            out.error = "keine Antwort nach zwei Minuten";
        }
        return out;
    }

    private static boolean fetchAll(final SqlRunner runner, final ResultCursor c) throws Exception {
        final boolean[] all = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.fetchAll(c, () -> all[0] = true));
        return waitFor(() -> all[0], 300000) && !c.hasMore();
    }

    private static ChartData load(final ResultCursor c, final ChartSpec s, final SqlRunner runner) throws Exception {
        final ChartData[] out = new ChartData[1];
        SwingUtilities.invokeAndWait(() -> ChartLoader.load(c, s, null, runner, null, d -> out[0] = d));
        waitFor(() -> out[0] != null, 300000);
        return out[0];
    }

    /** Ein Wert aus einer kurzen Abfrage, direkt über die Verbindung (nur, solange der Runner ruht). */
    private static String scalar(OraSession session, String sql) throws Exception {
        try (Statement st = session.getConnection().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static void territory(OraSession session, String name) throws Exception {
        try (Statement st = session.getConnection().createStatement()) {
            st.execute("ALTER SESSION SET NLS_TERRITORY = '" + name.replace("'", "''") + "'");
        }
    }

    private static ChartSpec spec(ChartKind kind, int category, ChartAgg agg, int... values) {
        ChartSpec s = new ChartSpec();
        s.setKind(kind);
        s.setCategory(category);
        s.setAgg(agg);
        s.setValues(values);
        return s;
    }

    private static ChartSpec bucket(ChartSpec s, ChartBucket b) {
        s.setBucket(b);
        return s;
    }

    private static ChartSpec split(ChartSpec s, int column, ChartBucket b) {
        s.setSplit(column);
        s.setSplitBucket(b);
        return s;
    }

    private static ChartSpec facet(ChartSpec s, int column, ChartBucket b) {
        s.setFacet(column);
        if (b != null) {
            s.setFacetBucket(b);
        }
        return s;
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static String names(ChartData d) {
        StringBuilder sb = new StringBuilder("[");
        for (int s = 0; d != null && s < d.getSeriesCount(); s++) {
            sb.append(s == 0 ? "" : ", ").append(d.getSeriesName(s));
        }
        return sb.append(']').toString();
    }

    private static String first(ChartData d, int n) {
        List<String> out = new ArrayList<String>();
        for (int k = 0; k < Math.min(n, d.getCategoryCount()); k++) {
            out.add(d.getCategory(k));
        }
        return out + (d.getCategoryCount() > n ? " …" : "");
    }

    /** Wo sich zwei Diagramme unterscheiden: Kategorien und Reihen in derselben Reihenfolge, jede Zelle; leer, wenn nirgends. */
    private static String difference(ChartData db, ChartData mem) {
        if (db == null || mem == null) {
            return "keine Zahlen";
        }
        if (!Arrays.equals(db.getCategories(), mem.getCategories())) {
            return "Kategorien: Datenbank " + first(db, 6) + " (" + db.getCategoryCount() + "), Speicher " + first(mem, 6) + " ("
                    + mem.getCategoryCount() + ")";
        }
        if (!names(db).equals(names(mem))) {
            return "Reihen: Datenbank " + names(db) + ", Speicher " + names(mem);
        }
        for (int s = 0; s < mem.getSeriesCount(); s++) {
            for (int k = 0; k < mem.getCategoryCount(); k++) {
                if (!near(mem.getValue(s, k), db.getValue(s, k))) {
                    return "„" + mem.getCategory(k) + "“ × „" + mem.getSeriesName(s) + "“: Datenbank " + db.getValue(s, k) + ", Speicher "
                            + mem.getValue(s, k);
                }
            }
        }
        return "";
    }

    /** Dasselbe mit kleinen Bildern: das ganze Diagramm, die Namen der Bilder, jedes Bild und der Maßstab. */
    private static String facetDifference(ChartData db, ChartData mem) {
        String d = difference(db, mem);
        if (!d.isEmpty()) {
            return "ganz: " + d;
        }
        if (!db.hasPanels() || !mem.hasPanels()) {
            return "keine kleinen Bilder (Datenbank: " + db.hasPanels() + ", Speicher: " + mem.hasPanels() + ")";
        }
        if (!db.getPanelNames().equals(mem.getPanelNames())) {
            return "Bilder: Datenbank " + db.getPanelNames() + ", Speicher " + mem.getPanelNames();
        }
        for (int i = 0; i < db.getPanels().size(); i++) {
            d = difference(db.getPanels().get(i), mem.getPanels().get(i));
            if (!d.isEmpty()) {
                return db.getPanelNames().get(i) + ": " + d;
            }
        }
        return near(db.getScaleMax(), mem.getScaleMax()) && near(db.getScaleMin(), mem.getScaleMin()) ? ""
                : "Maßstab: Datenbank " + db.getScaleMax() + ", Speicher " + mem.getScaleMax();
    }

    /** Ergeben die Bilder zusammen in jeder Zelle das ganze Diagramm? Leer, wenn ja. */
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

    // ------------------------------------------------------------------ Teil 1: Zeitstufen als Kategorie

    /** Je Stufe und Zeitspalte: Datenbank gegen Speicher. Liefert die Zahlen des Speichers für den letzten Teil. */
    private static List<ChartData> categories(SqlRunner runner) throws Exception {
        System.out.println("Zeitstufen als Kategorie, Datenbank gegen Speicher: 1500 erzeugte Zeilen");
        List<ChartData> memory = new ArrayList<ChartData>();
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return memory;
        }
        final ResultCursor c = o.cursor;
        check("Die Abfrage ist offen: 200 von 1500 Zeilen geladen", c.getRowCount() == 200 && c.hasMore() && ChartSql.canWrap(c));
        ChartBucket[] buckets = ChartBucket.values();
        ChartSpec[][] specs = new ChartSpec[buckets.length][TIME_COLUMNS.length];
        ChartData[][] db = new ChartData[buckets.length][TIME_COLUMNS.length];
        long t0 = System.currentTimeMillis();
        boolean allDb = true;
        String why = "";
        for (int b = 0; b < buckets.length; b++) {
            for (int t = 0; t < TIME_COLUMNS.length; t++) {
                // die Kurve nimmt bis zu 366 Punkte, so bleibt fast jede Stufe ungekürzt
                specs[b][t] = bucket(spec(ChartKind.KURVE, TIME_COLUMNS[t], ChartAgg.SUMME, UMSATZ), buckets[b]);
                db[b][t] = load(c, specs[b][t], runner);
                if (db[b][t] == null || !db[b][t].isFromDatabase()) {
                    allDb = false;
                    why = why.isEmpty() ? buckets[b] + " " + TIME_NAMES[t] + ": " + (db[b][t] == null ? "keine Zahlen" : db[b][t].getNote()) : why;
                }
            }
        }
        check("Alle " + buckets.length * TIME_COLUMNS.length + " Verdichtungen hat die Datenbank gerechnet (" + (System.currentTimeMillis() - t0)
                + " ms zusammen)" + (allDb ? "" : ": " + why), allDb);
        if (!allDb) {
            return memory;
        }
        ChartData tsWeeks = db[ChartBucket.WOCHE.ordinal()][1];
        ChartData zeitWeeks = db[ChartBucket.WOCHE.ordinal()][0];
        check("TIMESTAMP über den Jahreswechsel: die Wochen „2024 KW 52“, „2025 KW 01“, „2025 KW 02“; DATE kennt „2020 KW 53“: "
                + first(tsWeeks, 4), Arrays.equals(tsWeeks.getCategories(), new String[] {"2024 KW 52", "2025 KW 01", "2025 KW 02"})
                && zeitWeeks.indexOf("2020 KW 53") >= 0 && zeitWeeks.indexOf("2021 KW 01") >= 0);
        check("Wochentag Mo bis So, Monat im Jahr Jan bis Dez, Quartal „2020 Q4“ zuerst: " + first(db[ChartBucket.WOCHENTAG.ordinal()][0], 7),
                Arrays.equals(db[ChartBucket.WOCHENTAG.ordinal()][0].getCategories(), new String[] {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"})
                && db[ChartBucket.MONAT_IM_JAHR.ordinal()][0].getCategoryCount() == 12
                && db[ChartBucket.MONAT_IM_JAHR.ordinal()][0].getCategory(0).equals("Jan")
                && db[ChartBucket.QUARTAL.ordinal()][0].getCategory(0).equals("2020 Q4"));

        check("„Alle laden“ holt den Rest: 1500 Zeilen", fetchAll(runner, c) && c.getRowCount() == 1500);
        for (int b = 0; b < buckets.length; b++) {
            StringBuilder line = new StringBuilder();
            StringBuilder diff = new StringBuilder();
            for (int t = 0; t < TIME_COLUMNS.length; t++) {
                ChartData mem = load(c, specs[b][t], runner);
                memory.add(mem);
                String d = mem == null || mem.isFromDatabase() ? "der Speicher hat nicht selbst gerechnet" : difference(db[b][t], mem);
                line.append(t == 0 ? "" : ", ").append(TIME_NAMES[t]).append(' ').append(db[b][t].getCategoryCount());
                if (!d.isEmpty()) {
                    diff.append(" [").append(TIME_NAMES[t]).append(": ").append(d).append(']');
                }
            }
            check(buckets[b].getLabel() + ": Datenbank und Speicher gleich (" + line + ")" + diff, diff.length() == 0);
        }
        ResultCursor fresh = open(runner, ROWS).cursor;
        if (fresh != null) {
            // 200 Zeilen: TS reicht über 15 Tage und drei ISO-Wochen, ZEIT über elf Quartale in vier Jahren
            check("Vorschlag aus den ersten 200 Zeilen: TS bei sechs Reihen je Kalenderwoche, ZEIT bei neun Bildern je Jahr: "
                    + ChartAdvisor.bucketFor(fresh, TS, 6) + ", " + ChartAdvisor.bucketFor(fresh, ZEIT, ChartKind.MAX_FACETS)
                    + " (als Kategorie: TS " + ChartAdvisor.bucketFor(fresh, TS) + ", ZEIT " + ChartAdvisor.bucketFor(fresh, ZEIT) + ")",
                    ChartAdvisor.bucketFor(fresh, TS, 6) == ChartBucket.WOCHE
                    && ChartAdvisor.bucketFor(fresh, ZEIT, ChartKind.MAX_FACETS) == ChartBucket.JAHR);
        }
        return memory;
    }

    // ------------------------------------------------------------------ Teil 2: Aufteilen nach Datum

    private static void splits(SqlRunner runner) throws Exception {
        System.out.println("Aufteilen nach Datum in den neuen Stufen");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        String[] names = {
            "Summe UMSATZ je ORT nach ZEIT je Quartal (zehn Quartale, Balken zeigen die letzten sechs)",
            "Summe UMSATZ je ORT nach ZEIT je Wochentag",
            "Mittelwert UMSATZ je KLASSE nach ZEIT je Monat im Jahr",
            "Anzahl je ORT nach TS je Kalenderwoche (drei Wochen über den Jahreswechsel)",
            "Gelände: Summe UMSATZ je ORT nach TS je Tag",
            "Radar: Maximum UMSATZ je ORT nach TS je Stunde"};
        ChartSpec[] specs = {
            split(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ), ZEIT, ChartBucket.QUARTAL),
            split(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ), ZEIT, ChartBucket.WOCHENTAG),
            split(spec(ChartKind.BALKEN, KLASSE, ChartAgg.MITTEL, UMSATZ), ZEIT, ChartBucket.MONAT_IM_JAHR),
            split(spec(ChartKind.BALKEN, ORT, ChartAgg.ANZAHL), TS, ChartBucket.WOCHE),
            split(spec(ChartKind.GELAENDE, ORT, ChartAgg.SUMME, UMSATZ), TS, ChartBucket.TAG),
            split(spec(ChartKind.RADAR, ORT, ChartAgg.MAXIMUM, UMSATZ), TS, ChartBucket.STUNDE)};
        ChartData[] db = new ChartData[specs.length];
        boolean allDb = true;
        for (int i = 0; i < specs.length; i++) {
            db[i] = load(c, specs[i], runner);
            allDb &= db[i] != null && db[i].isFromDatabase() && db[i].isSplit();
        }
        check("Alle " + specs.length + " Kreuztabellen hat die Datenbank gerechnet", allDb);
        if (!allDb) {
            return;
        }
        check("Die Reihen heißen wie die Stufe: " + names(db[0]) + " " + names(db[3]) + " " + names(db[2]),
                names(db[0]).equals("[2022 Q1, 2022 Q2, 2022 Q3, 2022 Q4, 2023 Q1, 2023 Q2]")
                && names(db[3]).equals("[2024 KW 52, 2025 KW 01, 2025 KW 02]") && names(db[2]).equals("[Jul, Aug, Sep, Okt, Nov, Dez]")
                && db[1].getSeriesName(5).equals("So") && db[0].getNote().contains("ZEIT: die letzten 6 von 11"));
        fetchAll(runner, c);
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner);
            String diff = mem == null || mem.isFromDatabase() ? "der Speicher hat nicht selbst gerechnet" : difference(db[i], mem);
            check(names[i] + (diff.isEmpty() ? ": " + db[i].getCategoryCount() + " × " + db[i].getSeriesCount() : ": " + diff), diff.isEmpty());
        }
    }

    // ------------------------------------------------------------------ Teil 3: Kleine Bilder

    private static void facets(SqlRunner runner) throws Exception {
        System.out.println("Kleine Bilder: zwei Abfragen gegen den Speicher");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        ChartSpec crossed = facet(spec(ChartKind.RADAR, KLASSE, ChartAgg.MAXIMUM, UMSATZ), ZEIT, ChartBucket.WOCHENTAG);
        crossed.setSplit(ORT);
        String[] names = {
            "Summe UMSATZ je ORT, Bilder nach KLASSE (mit NULL)",
            "Summe UMSATZ je ORT, Bilder nach TS je Kalenderwoche",
            "Kurve: Summe UMSATZ je TAG (Monat), Bilder nach ZEIT je Quartal: acht und „Übrige“",
            "Radar: Maximum UMSATZ je KLASSE nach ORT, Bilder nach ZEIT je Wochentag",
            "Kreis: Anzahl je ORT, Bilder nach ZEIT je Jahr",
            "Blasen: Mittelwert UMSATZ je ORT, Bilder nach TS je Stunde: die letzten neun, ohne „Übrige“"};
        ChartSpec[] specs = {
            facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ), KLASSE, null),
            facet(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ), TS, ChartBucket.WOCHE),
            facet(bucket(spec(ChartKind.KURVE, TAG, ChartAgg.SUMME, UMSATZ), ChartBucket.MONAT), ZEIT, ChartBucket.QUARTAL),
            crossed,
            facet(spec(ChartKind.KREIS, ORT, ChartAgg.ANZAHL), ZEIT, ChartBucket.JAHR),
            facet(spec(ChartKind.BLASEN, ORT, ChartAgg.MITTEL, UMSATZ), TS, ChartBucket.STUNDE)};
        ChartData[] db = new ChartData[specs.length];
        boolean allDb = true;
        String why = "";
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < specs.length; i++) {
            db[i] = load(c, specs[i], runner);
            boolean ok = db[i] != null && db[i].isFromDatabase() && db[i].hasPanels();
            allDb &= ok;
            why = ok || !why.isEmpty() ? why : names[i] + ": " + (db[i] == null ? "keine Zahlen" : db[i].getNote());
        }
        check("Alle " + specs.length + " Diagramme mit kleinen Bildern hat die Datenbank gerechnet (" + (System.currentTimeMillis() - t0)
                + " ms zusammen)" + (allDb ? "" : ": " + why), allDb);
        if (!allDb) {
            return;
        }
        check("Die Bilder heißen wie ihre Werte: " + db[0].getPanelNames() + " " + db[1].getPanelNames() + " " + db[2].getPanelNames(),
                db[0].getPanelNames().size() == 5 && db[0].getPanelNames().contains("(null)")
                && db[1].getPanelNames().equals(Arrays.asList("2024 KW 52", "2025 KW 01", "2025 KW 02"))
                && db[2].getPanelNames().size() == 9 && db[2].getPanelNames().get(8).startsWith("Übrige (")
                && db[3].getPanelNames().equals(Arrays.asList("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"))
                && db[5].getPanelNames().size() == 9 && !db[5].getPanelNames().get(8).startsWith("Übrige"));
        StringBuilder sums = new StringBuilder();
        for (int i : new int[] {0, 1, 2, 4}) {
            String s = sumsUp(db[i]);
            if (!s.isEmpty()) {
                sums.append(" [").append(names[i]).append(": ").append(s).append(']');
            }
        }
        check("Summe und Anzahl: Die Bilder ergeben zusammen in jeder Zelle das ganze Diagramm" + sums, sums.length() == 0);
        int attached = 0;
        boolean right = true;
        for (int p = 0; p < db[0].getPanels().size(); p++) {
            ChartData panel = db[0].getPanels().get(p);
            for (int k = 0; k < panel.getCategoryCount(); k++) {
                for (int r : panel.getRows(k)) {
                    attached++;
                    String klasse = c.getRow(r)[KLASSE].isNull() ? "(null)" : c.getRow(r)[KLASSE].getText();
                    right &= klasse.equals(db[0].getPanelNames().get(p)) && c.getRow(r)[ORT].getText().equals(panel.getCategory(k));
                }
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrem Bild und ihrem Ort: " + attached, attached == 200 && right);
        fetchAll(runner, c);
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner);
            String diff = mem == null || mem.isFromDatabase() ? "der Speicher hat nicht selbst gerechnet" : facetDifference(db[i], mem);
            check(names[i] + (diff.isEmpty() ? ": " + db[i].getPanels().size() + " Bilder je " + db[i].getCategoryCount() + " × "
                    + db[i].getSeriesCount() : ": " + diff), diff.isEmpty());
        }
    }

    // ------------------------------------------------------------------ Teil 4: NLS

    private static void nls(SqlRunner runner, OraSession session, String territory, List<ChartData> memory) throws Exception {
        System.out.println("Woche und Wochentag unabhängig vom NLS-Gebiet (Sitzung: " + territory + ")");
        String sql = "SELECT COUNT(*) FROM (" + ROWS + ") WHERE TO_CHAR(TRUNC(zeit) - TRUNC(zeit, 'IW') + 1)"
                + " <> TO_CHAR(MOD(TRUNC(zeit) - DATE '2001-01-01', 7) + 1)";
        check("Der Wochentag als Abstand zum Montag der ISO-Woche ist in allen 1500 Zeilen der Abstand zu einem Montag (2001-01-01)",
                "0".equals(scalar(session, sql)));
        String sunday = "SELECT TO_CHAR(DATE '2025-01-05', 'D') || '/' || TO_CHAR(TRUNC(DATE '2025-01-05') - TRUNC(DATE '2025-01-05', 'IW') + 1)"
                + " || '/' || TO_CHAR(DATE '2025-01-05', 'IYYY\"-W\"IW') FROM dual";
        String here = scalar(session, sunday);
        territory(session, "AMERICA");
        String america = scalar(session, sunday);
        note("Sonntag, 5. Januar 2025 als Maske D / Abstand / ISO-Woche: " + territory + " " + here + ", AMERICA " + america
                + "; die Maske D hinge am Gebiet, die Ansicht nimmt sie nicht");
        check("Unter AMERICA bleibt der Abstand 7 und die Woche „2025-W01“", america != null && america.endsWith("/7/2025-W01")
                && here != null && here.endsWith("/7/2025-W01"));
        if (memory.size() == ChartBucket.values().length * TIME_COLUMNS.length) {
            Opened o = open(runner, ROWS);
            if (o.cursor == null) {
                check("Die Abfrage unter AMERICA läuft: " + o.error, false);
            } else {
                StringBuilder diff = new StringBuilder();
                for (ChartBucket b : new ChartBucket[] {ChartBucket.WOCHE, ChartBucket.WOCHENTAG}) {
                    for (int t = 0; t < TIME_COLUMNS.length; t++) {
                        ChartSpec s = bucket(spec(ChartKind.KURVE, TIME_COLUMNS[t], ChartAgg.SUMME, UMSATZ), b);
                        ChartData d = load(o.cursor, s, runner);
                        String x = d == null || !d.isFromDatabase() ? "nicht von der Datenbank"
                                : difference(d, memory.get(b.ordinal() * TIME_COLUMNS.length + t));
                        if (!x.isEmpty()) {
                            diff.append(" [").append(b.getLabel()).append(' ').append(TIME_NAMES[t]).append(": ").append(x).append(']');
                        }
                    }
                }
                check("Unter AMERICA verdichtet die Datenbank Woche und Wochentag wie zuvor der Speicher" + diff, diff.length() == 0);
            }
        }
        territory(session, territory);
        check("Das Gebiet der Sitzung steht wieder auf " + territory,
                territory.equals(scalar(session, "SELECT value FROM nls_session_parameters WHERE parameter = 'NLS_TERRITORY'")));
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = choose(store.list(), args.length == 0 ? null : args[0]);
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil gewählt. Erst in Oracle_Developer eine Verbindung anlegen"
                    + (args.length == 0 ? "." : " oder den Namen prüfen: „" + args[0] + "“ gibt es nicht."));
            return null;
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s: ", profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.shortLabel(),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        OraSession session = new ConnectionManager().open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    /** Das Profil, gegen das geprüft wird: das genannte; ohne Angabe DB02, sonst das einzige; bei mehreren fragt der Lauf. */
    private static ConnectionProfile choose(List<ConnectionProfile> profiles, String wanted) {
        String name = wanted;
        if (name == null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(PREFERRED)) {
                    name = PREFERRED;
                }
            }
        }
        if (name != null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(name.trim())) {
                    return p;
                }
            }
            return null;
        }
        if (profiles.size() <= 1) {
            return profiles.isEmpty() ? null : profiles.get(0);
        }
        String[] labels = new String[profiles.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = profiles.get(i).getName() + "  (" + profiles.get(i).shortLabel() + ")";
        }
        if (System.console() != null) {
            for (int i = 0; i < labels.length; i++) {
                System.console().printf("  %d  %s%n", i + 1, labels[i]);
            }
            String a = System.console().readLine("Gegen welche Verbindung prüfen? Nummer: ");
            try {
                int n = Integer.parseInt(a == null ? "" : a.trim());
                return n >= 1 && n <= labels.length ? profiles.get(n - 1) : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 18: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
