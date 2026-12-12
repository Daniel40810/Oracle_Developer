package com.dan.oradev;

import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.chart.ChartAgg;
import com.dan.oradev.chart.ChartBasis;
import com.dan.oradev.chart.ChartBins;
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

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 13 gegen die echte Datenbank dieses Rechners: Teilt die
 * Datenbank, wenn sie für ein Histogramm zählt, die Werte in dieselben
 * Klassen ein wie das Programm, wenn es alle Zeilen selbst geladen hat –
 * auch dort, wo ein Wert genau auf einer Grenze liegt, wo Werte fehlen und
 * wo sie negativ sind? Dazu die Streuung aus geladenen Zeilen und negative
 * Summen für Balken und Kurve.
 *
 * <p>Der Lauf liest nur. Seine Zeilen erzeugt er mit {@code CONNECT BY} aus
 * {@code DUAL}; dazu kommt {@code ALL_OBJECTS} als ein Ergebnis, wie es im
 * Alltag vorkommt.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils. Ohne Angabe
 * nimmt der Lauf das Profil DB02, wenn es eines gibt; sonst fragt er.</p>
 */
public final class Phase13Check {

    private static final String PREFERRED = "DB02";

    /** Dieselben 1000 Zeilen wie in Phase 12: NULL, Dezimalstellen, Minus, Datum, BINARY_DOUBLE. */
    private static final String ROWS = "SELECT LEVEL AS id,\n"
            + "       'Ort ' || TO_CHAR(MOD(LEVEL, 13), 'FM00') AS ort,\n"
            + "       CASE WHEN MOD(LEVEL, 17) = 0 THEN NULL ELSE CHR(65 + MOD(LEVEL, 5)) END AS klasse,\n"
            + "       ROUND(MOD(LEVEL * 37, 400) / 7, 3) + 10 AS umsatz,\n"
            + "       MOD(LEVEL * 53, 260) - 60 AS saldo,\n"
            + "       CASE WHEN MOD(LEVEL, 11) = 0 THEN NULL ELSE MOD(LEVEL * 7, 90) / 4 END AS menge,\n"
            + "       DATE '2024-01-01' + MOD(LEVEL * 11, 900) AS tag,\n"
            + "       TIMESTAMP '2026-03-01 06:00:00' + NUMTODSINTERVAL(MOD(LEVEL * 131, 5000), 'MINUTE') AS zeit,\n"
            + "       MOD(LEVEL, 4) + 2023 AS jahr,\n"
            + "       CAST(MOD(LEVEL, 9) / 8 AS BINARY_DOUBLE) AS anteil\n"
            + "  FROM dual CONNECT BY LEVEL <= 1000";

    private static final int ID = 0;
    private static final int ORT = 1;
    private static final int UMSATZ = 3;
    private static final int SALDO = 4;
    private static final int MENGE = 5;
    private static final int TAG = 6;
    private static final int ANTEIL = 9;

    private static int passed;
    private static int failed;

    private Phase13Check() { }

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
        try {
            histograms(runner);
            queries(runner);
            rowsAndMinus(runner);
            catalog(runner);
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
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

    private static ChartSpec histogram(int column, int bins) {
        ChartSpec s = new ChartSpec();
        s.setKind(ChartKind.HISTOGRAMM);
        s.setCategory(-1);
        s.setValues(column);
        s.setBins(bins);
        return s;
    }

    private static ChartSpec spec(ChartKind kind, int category, ChartAgg agg, int... values) {
        ChartSpec s = new ChartSpec();
        s.setKind(kind);
        s.setCategory(category);
        s.setAgg(agg);
        s.setValues(values);
        return s;
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    private static double sum(ChartData d) {
        double s = 0;
        for (int k = 0; d != null && k < d.getCategoryCount(); k++) {
            s += d.getValue(0, k);
        }
        return s;
    }

    /** Wo sich zwei Histogramme unterscheiden; leer, wenn Klassen, Zahlen und Mittelwert dieselben sind. */
    private static String difference(ChartData db, ChartData mem) {
        if (db == null || mem == null || db.getBins() == null || mem.getBins() == null) {
            return "keine Zahlen";
        }
        ChartBins a = db.getBins();
        ChartBins b = mem.getBins();
        if (a.getLower().compareTo(b.getLower()) != 0 || a.getStep().compareTo(b.getStep()) != 0 || a.getCount() != b.getCount()) {
            return "Klassen der Datenbank ab " + a.getLower().toPlainString() + ", Breite " + a.getStep().toPlainString() + ", "
                    + a.getCount() + " Stück; im Speicher ab " + b.getLower().toPlainString() + ", Breite " + b.getStep().toPlainString()
                    + ", " + b.getCount() + " Stück";
        }
        for (int k = 0; k < a.getCount(); k++) {
            if (db.getValue(0, k) != mem.getValue(0, k)) {
                return "Klasse „" + db.getCategory(k) + "“: Datenbank " + (long) db.getValue(0, k) + ", Speicher " + (long) mem.getValue(0, k);
            }
        }
        if (!(Double.isNaN(a.getMean()) && Double.isNaN(b.getMean())) && Math.abs(a.getMean() - b.getMean())
                > 1e-6 * Math.max(1, Math.abs(b.getMean()))) {
            return "Mittelwert der Datenbank " + a.getMean() + ", im Speicher " + b.getMean();
        }
        return "";
    }

    /** {@code true}, wenn jede geladene Zeile an der Klasse hängt, in deren Grenzen ihr Wert liegt. */
    private static boolean attached(ChartData d, ResultCursor c, int column, int[] count) {
        boolean right = d != null && d.getBins() != null;
        for (int k = 0; right && k < d.getCategoryCount(); k++) {
            for (int r : d.getRows(k)) {
                count[0]++;
                BigDecimal v = new BigDecimal(c.getRow(r)[column].getText().trim());
                right &= v.compareTo(d.getBins().edge(k)) >= 0 && v.compareTo(d.getBins().edge(k + 1)) < 0;
            }
        }
        return right;
    }

    // ------------------------------------------------------------------ Teil 1: Histogramme

    private static void histograms(SqlRunner runner) throws Exception {
        System.out.println("Histogramm, Datenbank gegen Speicher: 1000 erzeugte Zeilen");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        check("Die Abfrage ist offen: 200 von 1000 Zeilen geladen", c.getRowCount() == 200 && c.hasMore() && ChartSql.canWrap(c));

        String[] names = {
            "UMSATZ (drei Dezimalstellen), Klassen automatisch",
            "UMSATZ, etwa 40 Klassen",
            "SALDO (ab -60): die erste Klasse beginnt unter null",
            "SALDO, etwa 10 Klassen",
            "MENGE (Viertelwerte, die genau auf Grenzen fallen; jede elfte Zeile ohne Wert)",
            "MENGE, etwa 20 Klassen",
            "ID von 1 bis 1000: runde Grenzen, 1000 liegt genau auf einer",
            "ID, etwa 40 Klassen"};
        ChartSpec[] specs = {histogram(UMSATZ, 0), histogram(UMSATZ, 40), histogram(SALDO, 0), histogram(SALDO, 10),
            histogram(MENGE, 0), histogram(MENGE, 20), histogram(ID, 0), histogram(ID, 40)};
        ChartData[] db = new ChartData[specs.length];
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < specs.length; i++) {
            db[i] = load(c, specs[i], runner);
        }
        long dbMillis = System.currentTimeMillis() - t0;
        boolean allDb = true;
        String firstNote = "";
        for (ChartData d : db) {
            if (d == null || !d.isFromDatabase()) {
                allDb = false;
                firstNote = firstNote.isEmpty() ? (d == null ? "keine Zahlen" : d.getNote()) : firstNote;
            }
        }
        check("Alle " + specs.length + " Histogramme hat die Datenbank gezählt (" + dbMillis + " ms zusammen)"
                + (allDb ? "" : ": " + firstNote), allDb);
        if (!allDb) {
            return;
        }
        check("UMSATZ: Die Klassen ergeben zusammen 1000 Werte: " + db[0].getNote(), sum(db[0]) == 1000
                && db[0].getNote().startsWith("ganzes Ergebnis, von der Datenbank gezählt  ·  "));
        check("SALDO: Die erste Klasse beginnt unter null (" + db[2].getCategory(0) + "), zusammen 1000 Werte",
                db[2].getBins().getLower().signum() < 0 && sum(db[2]) == 1000);
        // 1000 Zeilen, jede elfte ohne MENGE: 90 fehlen
        check("MENGE: 910 Werte gezählt, 90 Zeilen ohne Wert stehen in der Notiz: " + db[4].getNote(), sum(db[4]) == 910
                && db[4].getNote().endsWith(", 90 Zeilen ohne Wert"));
        int[] n = new int[1];
        boolean umsatz = attached(db[0], c, UMSATZ, n);
        check("Die 200 geladenen Zeilen hängen an der Klasse, in deren Grenzen ihr UMSATZ liegt: " + n[0], umsatz && n[0] == 200);
        n[0] = 0;
        int withValue = 0;
        for (int r = 0; r < c.getRowCount(); r++) {
            withValue += c.getRow(r)[MENGE].isNull() ? 0 : 1;
        }
        boolean menge = attached(db[4], c, MENGE, n);
        check("  … ebenso MENGE; Zeilen ohne Wert hängen an keiner Klasse: " + n[0] + " von " + withValue, menge && n[0] == withValue
                && withValue < 200);
        ChartSpec loadedOnly = histogram(UMSATZ, 0);
        loadedOnly.setBasis(ChartBasis.GELADEN);
        ChartData loaded = load(c, loadedOnly, runner);
        check("„Geladene Zeilen“ fragt nicht und zählt 200 Werte: " + loaded.getNote(), !loaded.isFromDatabase() && sum(loaded) == 200
                && loaded.getNote().startsWith("200 Zeilen geladen, weitere vorhanden  ·  "));
        ChartData binary = load(c, histogram(ANTEIL, 0), runner);

        check("„Alle laden“ holt den Rest: 1000 Zeilen", fetchAll(runner, c) && c.getRowCount() == 1000);
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner);
            String diff = mem != null && mem.isFromDatabase() ? "der Speicher hat nicht selbst gezählt" : difference(db[i], mem);
            check(names[i] + (diff.isEmpty() ? ": " + db[i].getCategoryCount() + " Klassen der Breite "
                    + db[i].getBins().getStep().toPlainString() : ": " + diff), diff.isEmpty());
        }
        // BINARY_DOUBLE rechnet die Datenbank binär: Die Summe muss stimmen, die Grenzfälle werden berichtet
        ChartData binaryMem = load(c, histogram(ANTEIL, 0), runner);
        check("ANTEIL (BINARY_DOUBLE): Datenbank und Speicher zählen zusammen dieselben 1000 Werte in gleich vielen Klassen",
                binary != null && binary.isFromDatabase() && binaryMem != null && sum(binary) == 1000 && sum(binaryMem) == 1000
                && binary.getCategoryCount() == binaryMem.getCategoryCount());
        String binaryDiff = difference(binary, binaryMem);
        note(binaryDiff.isEmpty() ? "ANTEIL: auch jede einzelne Klasse stimmt überein"
                : "ANTEIL: Bei BINARY_DOUBLE rechnet die Datenbank binär; ein Wert auf einer Grenze fiel in die Nachbarklasse ("
                + binaryDiff + "). Das ist die bekannte Grenze, kein Fehler dieses Laufs.");
    }

    // ------------------------------------------------------------------ Teil 2: Formen der Abfrage

    /** Öffnet eine Abfrage, lässt die Datenbank zählen, lädt alles und vergleicht mit dem Speicher. */
    private static ChartData sameBothWays(SqlRunner runner, String what, String sql, ChartSpec s) throws Exception {
        Opened o = open(runner, sql);
        if (o.cursor == null) {
            check(what + ": " + o.error, false);
            return null;
        }
        if (!o.cursor.hasMore()) {
            check(what + ": Die Abfrage war schon ganz geladen, die Datenbank kam nicht zum Zug", false);
            return null;
        }
        ChartData db = load(o.cursor, s, runner);
        if (db == null || !db.isFromDatabase()) {
            check(what + ": " + (db == null ? "keine Zahlen" : db.getNote()), false);
            return null;
        }
        fetchAll(runner, o.cursor);
        String diff = difference(db, load(o.cursor, s, runner));
        check(what + (diff.isEmpty() ? ": " + db.getNote() : ": " + diff), diff.isEmpty());
        return db;
    }

    private static void queries(SqlRunner runner) throws Exception {
        System.out.println("Formen der Abfrage");
        sameBothWays(runner, "Ein Zeilenkommentar am Ende der Abfrage verschluckt die Klammer nicht",
                "SELECT MOD(LEVEL * 7, 97) AS wert FROM dual CONNECT BY LEVEL <= 450 -- bis hierher", histogram(0, 0));
        sameBothWays(runner, "WITH und ORDER BY in der Abfrage",
                "WITH q AS (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 450)\nSELECT n * 1.5 - 300 AS wert FROM q ORDER BY n DESC",
                histogram(0, 0));
        sameBothWays(runner, "Ein Spaltenname in Anführungszeichen, mit Leerzeichen und Klammern",
                "SELECT LEVEL AS id, LEVEL / 4 AS \"Wert (m)\" FROM dual CONNECT BY LEVEL <= 450", histogram(1, 0));
        sameBothWays(runner, "Eine Spalte ohne Alias: SUM(N) als Name",
                "SELECT nr, SUM(n) FROM (SELECT MOD(LEVEL, 250) AS nr, LEVEL AS n FROM dual CONNECT BY LEVEL <= 2000) GROUP BY nr",
                histogram(1, 0));
        sameBothWays(runner, "Sehr kleine Werte: Klassenbreite unter einem Tausendstel",
                "SELECT LEVEL AS id, MOD(LEVEL * 13, 77) / 100000 AS wert FROM dual CONNECT BY LEVEL <= 450", histogram(1, 0));
        sameBothWays(runner, "Sehr große Werte: Milliarden",
                "SELECT LEVEL AS id, MOD(LEVEL * 13, 77) * 125000000 AS wert FROM dual CONNECT BY LEVEL <= 450", histogram(1, 0));
        ChartData one = sameBothWays(runner, "Lauter gleiche Werte: eine Klasse",
                "SELECT LEVEL AS id, 7 AS wert FROM dual CONNECT BY LEVEL <= 450", histogram(1, 0));
        check("  … mit allen 450 Werten darin", one != null && one.getCategoryCount() == 1 && one.getValue(0, 0) == 450);

        Opened empty = open(runner, "SELECT LEVEL AS id, CAST(NULL AS NUMBER) AS leer FROM dual CONNECT BY LEVEL <= 450");
        if (empty.cursor == null) {
            check("Eine Spalte ohne einen einzigen Wert: " + empty.error, false);
        } else {
            ChartData d = load(empty.cursor, histogram(1, 0), runner);
            check("Eine Spalte ohne einen einzigen Wert: eine leere Klasse, die Notiz zählt alle 450 Zeilen: " + (d == null ? "" : d.getNote()),
                    d != null && d.isFromDatabase() && sum(d) == 0
                    && d.getNote().equals("ganzes Ergebnis, von der Datenbank gezählt  ·  kein Wert in der Spalte, 450 Zeilen ohne Wert"));
        }
        Opened twice = open(runner, "SELECT LEVEL AS a, LEVEL AS a, LEVEL AS b FROM dual CONNECT BY LEVEL <= 450");
        if (twice.cursor == null) {
            check("Zwei Spalten gleichen Namens: " + twice.error, false);
        } else {
            // gefragt wird nach der Spalte A, die es zweimal gibt: Erst das macht die umhüllte Abfrage mehrdeutig
            ChartData d = load(twice.cursor, histogram(0, 0), runner);
            check("Zwei Spalten gleichen Namens: Die Datenbank lehnt ab, das Histogramm zählt die geladenen Zeilen und sagt warum: "
                    + (d == null ? "" : d.getNote()), d != null && !d.isFromDatabase()
                    && d.getNote().startsWith("Die Datenbank konnte nicht zählen (ORA-") && d.getNote().contains("200 Zeilen geladen")
                    && sum(d) == 200);
        }
        Opened small = open(runner, "SELECT LEVEL AS wert FROM dual CONNECT BY LEVEL <= 30");
        if (small.cursor == null) {
            check("Ein kleines Ergebnis: " + small.error, false);
        } else {
            ChartData d = load(small.cursor, histogram(0, 0), runner);
            check("Ein Ergebnis, das ganz geladen ist, zählt der Speicher; die Datenbank wird nicht gefragt: " + d.getNote(),
                    !d.isFromDatabase() && d.getNote().startsWith("ganzes Ergebnis, 30 Zeilen  ·  ") && sum(d) == 30);
        }
    }

    // ------------------------------------------------------------------ Teil 3: Streuung und Werte unter null

    private static void rowsAndMinus(SqlRunner runner) throws Exception {
        System.out.println("Streuung; Summen unter null");
        Opened m = open(runner, "SELECT LEVEL AS id, MOD(LEVEL * 37, 90) / 4 AS tiefe, 500 + MOD(LEVEL * 53, 40) AS pegel"
                + " FROM dual CONNECT BY LEVEL <= 450");
        if (m.cursor == null) {
            check("Die Abfrage mit zwei Messwerten läuft: " + m.error, false);
        } else {
            ChartSpec s = ChartAdvisor.suggest(m.cursor);
            check("ID und zwei Messwerte in vielen Zeilen: Der Vorschlag ist eine Streuung, TIEFE nach rechts, PEGEL nach oben: " + s,
                    s != null && s.getKind() == ChartKind.STREUUNG && Arrays.equals(s.getValues(), new int[] {1, 2}));
            Opened single = open(runner, "SELECT MOD(LEVEL * 37, 90) / 4 AS tiefe FROM dual CONNECT BY LEVEL <= 450");
            ChartSpec h = single.cursor == null ? null : ChartAdvisor.suggest(single.cursor);
            check("Eine einzelne Messwertspalte in vielen Zeilen: Der Vorschlag ist ein Histogramm: " + h, h != null
                    && h.getKind() == ChartKind.HISTOGRAMM && Arrays.equals(h.getValues(), new int[] {0}));
        }
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        ChartData xy = load(c, spec(ChartKind.STREUUNG, ORT, ChartAgg.SUMME, UMSATZ, MENGE), runner);
        int both = 0;
        for (int r = 0; r < c.getRowCount(); r++) {
            both += c.getRow(r)[MENGE].isNull() ? 0 : 1;
        }
        check("Streuung MENGE gegen UMSATZ nach ORT: jede geladene Zeile mit beiden Zahlen ein Punkt, ohne Frage an die Datenbank: "
                + (xy == null ? "" : xy.getTitle() + " | " + xy.getNote()), xy != null && !xy.isFromDatabase()
                && xy.getCategoryCount() == both && both < 200 && xy.getTitle().equals("MENGE gegen UMSATZ nach ORT")
                && xy.getNote().startsWith("200 Zeilen geladen, weitere vorhanden") && xy.getNote().contains("ohne Wert ausgelassen"));
        boolean points = xy != null;
        for (int k = 0; points && k < xy.getCategoryCount(); k++) {
            int[] rows = xy.getRows(k);
            points = rows.length == 1 && near(xy.getValue(0, k), Double.parseDouble(c.getRow(rows[0])[UMSATZ].getText()))
                    && near(xy.getValue(1, k), Double.parseDouble(c.getRow(rows[0])[MENGE].getText()))
                    && xy.getCategory(k).equals(c.getRow(rows[0])[ORT].getText());
        }
        check("  … jeder Punkt trägt die Zahlen und den Ort seiner Zeile", points);

        ChartSpec month = spec(ChartKind.KURVE, TAG, ChartAgg.SUMME, SALDO);
        month.setBucket(ChartBucket.MONAT);
        ChartSpec byOrt = spec(ChartKind.BALKEN, ORT, ChartAgg.MINIMUM, SALDO);
        ChartData curveDb = load(c, month, runner);
        ChartData barsDb = load(c, byOrt, runner);
        fetchAll(runner, c);
        ChartData curveMem = load(c, month, runner);
        ChartData barsMem = load(c, byOrt, runner);
        ChartData all = load(c, spec(ChartKind.STREUUNG, ORT, ChartAgg.KEINE, UMSATZ, SALDO), runner);
        check("Ganz geladen zeigt die Streuung alle 1000 Zeilen, auch die mit negativem SALDO", all != null && all.getCategoryCount() == 1000
                && all.hasNegatives() && all.getNote().equals("ganzes Ergebnis, 1000 Zeilen"));
        boolean sameCurve = curveDb != null && curveMem != null && curveDb.isFromDatabase() && !curveMem.isFromDatabase()
                && curveDb.getCategoryCount() == curveMem.getCategoryCount();
        double least = 0;
        for (int k = 0; sameCurve && k < curveMem.getCategoryCount(); k++) {
            int j = curveDb.indexOf(curveMem.getCategory(k));
            sameCurve = j >= 0 && near(curveDb.getValue(0, j), curveMem.getValue(0, k));
            least = Math.min(least, curveMem.getValue(0, k));
        }
        boolean sameBars = barsDb != null && barsMem != null && barsDb.isFromDatabase() && barsDb.getCategoryCount() == barsMem.getCategoryCount();
        for (int k = 0; sameBars && k < barsMem.getCategoryCount(); k++) {
            int j = barsDb.indexOf(barsMem.getCategory(k));
            sameBars = j >= 0 && near(barsDb.getValue(0, j), barsMem.getValue(0, k)) && barsMem.getValue(0, k) < 0;
        }
        check("Kleinster SALDO je ORT: lauter negative Zahlen, in der Datenbank wie im Speicher; die Balken bekommen sie unverändert",
                sameBars && barsDb.hasNegatives() && !barsDb.getNote().contains("negativ"));
        check("Summe SALDO je Monat als Kurve: Datenbank und Speicher stimmen überein" + (least < 0 ? ", der kleinste Monat liegt bei "
                + least : "; in diesen Daten fällt kein Monat unter null"), sameCurve && !curveDb.getNote().contains("negativ"));
    }

    // ------------------------------------------------------------------ Teil 4: ALL_OBJECTS

    private static void catalog(SqlRunner runner) throws Exception {
        System.out.println("Ein Ergebnis aus dem Alltag: ALL_OBJECTS");
        final long[] count = {-1, -1};
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query("SELECT COUNT(*), COUNT(data_object_id) FROM all_objects", 1,
                new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> rows) {
                        count[0] = Long.parseLong(rows.get(0)[0]);
                        count[1] = Long.parseLong(rows.get(0)[1]);
                        done[0] = true;
                    }

                    @Override
                    public void failed(OraError error) {
                        done[0] = true;
                    }
                }));
        waitFor(() -> done[0], 120000);
        Opened o = open(runner, "SELECT owner, object_type, object_id, data_object_id, created FROM all_objects");
        if (o.cursor == null || count[0] < 0) {
            check("ALL_OBJECTS lässt sich lesen: " + o.error, false);
            return;
        }
        ResultCursor c = o.cursor;
        long t0 = System.currentTimeMillis();
        ChartData ids = load(c, histogram(2, 0), runner);
        long millis = System.currentTimeMillis() - t0;
        check("Verteilung von OBJECT_ID über " + count[0] + " Objekte in " + millis + " ms; die Klassen ergeben zusammen dieselbe Zahl: "
                + (ids == null ? "" : ids.getNote()), ids != null && ids.isFromDatabase() && sum(ids) == count[0]
                && ids.getCategoryCount() <= ChartKind.HISTOGRAMM.getLimit());
        ChartData data = load(c, histogram(3, 20), runner);
        check("Verteilung von DATA_OBJECT_ID: " + count[1] + " Werte, der Rest steht als „ohne Wert“ in der Notiz: "
                + (data == null ? "" : data.getNote()), data != null && data.isFromDatabase() && sum(data) == count[1]
                && (count[0] == count[1] || data.getNote().endsWith(", " + (count[0] - count[1]) + (count[0] - count[1] == 1
                ? " Zeile" : " Zeilen") + " ohne Wert")));
        int[] n = new int[1];
        boolean right = attached(ids, c, 2, n);
        check("Die 200 geladenen Zeilen hängen an ihrer Klasse: " + n[0], right && n[0] == 200);
        ChartData xy = load(c, spec(ChartKind.STREUUNG, 1, ChartAgg.KEINE, 2, 3), runner);
        check("Streuung DATA_OBJECT_ID gegen OBJECT_ID nach OBJECT_TYPE aus den geladenen Zeilen: "
                + (xy == null ? "" : xy.getCategoryCount() + " Punkte | " + xy.getNote()), xy != null && !xy.isFromDatabase()
                && xy.getCategoryCount() <= 200 && xy.getNote().startsWith("200 Zeilen geladen, weitere vorhanden"));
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
                "Phase 13: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
