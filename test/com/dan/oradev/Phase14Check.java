package com.dan.oradev;

import com.dan.oradev.chart.ChartAgg;
import com.dan.oradev.chart.ChartBasis;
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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 14 gegen die echte Datenbank dieses Rechners: Kommt die
 * Datenbank, wenn sie ein Ergebnis nach zwei Spalten zugleich verdichtet
 * („Aufteilen"), auf dieselbe Kreuztabelle wie das Programm, wenn es alle
 * Zeilen selbst geladen hat – mit NULL in beiden Richtungen, mit Datum und
 * Zahl als aufteilender Spalte, mit gekürzten Reihen? Dazu der Raum aus
 * geladenen Zeilen.
 *
 * <p>Der Lauf liest nur. Seine Zeilen erzeugt er mit {@code CONNECT BY} aus
 * {@code DUAL}; dazu kommt {@code ALL_OBJECTS} als ein Ergebnis, wie es im
 * Alltag vorkommt.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils. Ohne Angabe
 * nimmt der Lauf das Profil DB02, wenn es eines gibt; sonst fragt er.</p>
 */
public final class Phase14Check {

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
    private static final int KLASSE = 2;
    private static final int UMSATZ = 3;
    private static final int SALDO = 4;
    private static final int MENGE = 5;
    private static final int TAG = 6;
    private static final int ZEIT = 7;
    private static final int JAHR = 8;
    private static final int ANTEIL = 9;

    private static int passed;
    private static int failed;

    private Phase14Check() { }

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
            tables(runner);
            queries(runner);
            space(runner);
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

    private static ChartSpec split(ChartKind kind, int category, int split, ChartAgg agg, int... values) {
        ChartSpec s = spec(kind, category, agg, values);
        s.setSplit(split);
        return s;
    }

    private static ChartSpec bucket(ChartSpec s, ChartBucket b) {
        s.setBucket(b);
        return s;
    }

    private static int series(ChartData d, String name) {
        for (int s = 0; s < d.getSeriesCount(); s++) {
            if (d.getSeriesName(s).equals(name)) {
                return s;
            }
        }
        return -1;
    }

    private static String names(ChartData d) {
        StringBuilder sb = new StringBuilder("[");
        for (int s = 0; d != null && s < d.getSeriesCount(); s++) {
            sb.append(s == 0 ? "" : ", ").append(d.getSeriesName(s));
        }
        return sb.append(']').toString();
    }

    private static double sumAll(ChartData d) {
        double t = 0;
        for (int s = 0; d != null && s < d.getSeriesCount(); s++) {
            for (double v : d.getValues(s)) {
                t += v;
            }
        }
        return t;
    }

    /** Wo sich zwei Kreuztabellen unterscheiden; leer, wenn Kategorien, Reihen und jede Zelle dieselben sind. */
    private static String difference(ChartData db, ChartData mem) {
        if (db == null || mem == null) {
            return "keine Zahlen";
        }
        if (!db.isSplit() || !mem.isSplit()) {
            return "nicht aufgeteilt (Datenbank: " + db.isSplit() + ", Speicher: " + mem.isSplit() + ")";
        }
        if (db.getCategoryCount() != mem.getCategoryCount() || db.getSeriesCount() != mem.getSeriesCount()) {
            return db.getCategoryCount() + " × " + db.getSeriesCount() + " aus der Datenbank, " + mem.getCategoryCount() + " × "
                    + mem.getSeriesCount() + " aus dem Speicher; Reihen " + names(db) + " gegen " + names(mem);
        }
        for (int s = 0; s < mem.getSeriesCount(); s++) {
            if (!mem.getSeriesName(s).equals(db.getSeriesName(s))) {
                return "Reihenfolge der Reihen: Datenbank " + names(db) + ", Speicher " + names(mem);
            }
        }
        for (int k = 0; k < mem.getCategoryCount(); k++) {
            int j = db.indexOf(mem.getCategory(k));
            if (j < 0) {
                return "„" + mem.getCategory(k) + "“ fehlt in den Zahlen der Datenbank: " + Arrays.toString(db.getCategories());
            }
            for (int s = 0; s < mem.getSeriesCount(); s++) {
                if (!near(mem.getValue(s, k), db.getValue(s, j))) {
                    return "Zelle „" + mem.getCategory(k) + "“ × „" + mem.getSeriesName(s) + "“: Datenbank " + db.getValue(s, j)
                            + ", Speicher " + mem.getValue(s, k);
                }
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ Teil 1: Kreuztabellen

    private static void tables(SqlRunner runner) throws Exception {
        System.out.println("Aufteilen, Datenbank gegen Speicher: 1000 erzeugte Zeilen");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        check("Die Abfrage ist offen: 200 von 1000 Zeilen geladen", c.getRowCount() == 200 && c.hasMore() && ChartSql.canWrap(c));

        String[] names = {
            "Summe UMSATZ je ORT, aufgeteilt nach KLASSE (Text mit NULL: sechs Reihen)",
            "Mittelwert MENGE je ORT nach KLASSE (die Spalte hat NULL)",
            "Zeilen zählen je ORT nach KLASSE",
            "Werte zählen je ORT nach KLASSE: NULL zählt nicht",
            "Radar: kleinster SALDO je KLASSE nach JAHR (Zahl als aufteilende Spalte, lauter negative Werte)",
            "Gelände: Summe UMSATZ je Monat nach ORT (30 Monate, 13 Orte)",
            "Summe UMSATZ je ORT nach TAG: ein Datum teilt je Jahr auf",
            "Kurve: Maximum SALDO je Tag (aus TIMESTAMP) nach KLASSE",
            "Ohne Kategorie: Summe UMSATZ nach ORT, die größten fünf und der Rest",
            "Blasen: Minimum UMSATZ je ORT nach KLASSE, die größten vier ohne Rest",
            "Gelände: Summe UMSATZ je JAHR (Zahl als Kategorie) nach ORT",
            "Summe UMSATZ je KLASSE (Kategorie mit NULL) nach ORT, gekürzt auf fünf und den Rest"};
        ChartSpec[] specs = {
            split(ChartKind.BALKEN, ORT, KLASSE, ChartAgg.SUMME, UMSATZ),
            split(ChartKind.BALKEN, ORT, KLASSE, ChartAgg.MITTEL, MENGE),
            split(ChartKind.BALKEN, ORT, KLASSE, ChartAgg.ANZAHL),
            split(ChartKind.BALKEN, ORT, KLASSE, ChartAgg.ANZAHL, MENGE),
            split(ChartKind.RADAR, KLASSE, JAHR, ChartAgg.MINIMUM, SALDO),
            bucket(split(ChartKind.GELAENDE, TAG, ORT, ChartAgg.SUMME, UMSATZ), ChartBucket.MONAT),
            split(ChartKind.BALKEN, ORT, TAG, ChartAgg.SUMME, UMSATZ),
            bucket(split(ChartKind.KURVE, ZEIT, KLASSE, ChartAgg.MAXIMUM, SALDO), ChartBucket.TAG),
            split(ChartKind.BALKEN, -1, ORT, ChartAgg.SUMME, UMSATZ),
            split(ChartKind.BLASEN, ORT, KLASSE, ChartAgg.MINIMUM, UMSATZ),
            split(ChartKind.GELAENDE, JAHR, ORT, ChartAgg.SUMME, UMSATZ),
            split(ChartKind.BALKEN, KLASSE, ORT, ChartAgg.SUMME, UMSATZ)};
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
        check("Alle " + specs.length + " Kreuztabellen hat die Datenbank verdichtet (" + dbMillis + " ms zusammen)"
                + (allDb ? "" : ": " + firstNote), allDb);
        if (!allDb) {
            return;
        }
        check("ORT × KLASSE: 13 Orte, sechs Reihen mit „(null)“; die Tabelle ergibt zusammen den ganzen Umsatz: " + names(db[0]),
                db[0].getCategoryCount() == 13 && db[0].getSeriesCount() == 6 && series(db[0], "(null)") >= 0
                && near(sumAll(db[0]), sumAll(db[8])) && db[0].getTitle().equals("Summe UMSATZ je ORT, aufgeteilt nach KLASSE"));
        // jede siebzehnte Zeile hat keine KLASSE: 58 von 1000
        double nullCount = 0;
        for (int k = 0; k < db[2].getCategoryCount(); k++) {
            nullCount += db[2].getValue(series(db[2], "(null)"), k);
        }
        check("  … die Reihe „(null)“ zählt die 58 Zeilen ohne KLASSE; alle Zellen zusammen 1000", nullCount == 58 && sumAll(db[2]) == 1000);
        check("  … Werte zählen lässt die 90 Zeilen ohne MENGE aus: " + (long) sumAll(db[3]), sumAll(db[3]) == 910);
        check("JAHR teilt in vier Reihen, aufsteigend; TAG in die Jahre seiner Daten: " + names(db[4]) + " " + names(db[6]),
                names(db[4]).equals("[2023, 2024, 2025, 2026]") && names(db[6]).equals("[2024, 2025, 2026]") && db[4].hasNegatives());
        check("13 Orte als Reihen: das Gelände nimmt alle, Balken die größten fünf und „Übrige (8)“, Blasen vier: " + db[8].getNote(),
                db[5].getSeriesCount() == 13 && db[8].getSeriesCount() == 6 && db[8].getSeriesName(5).equals("Übrige (8)")
                && db[8].getNote().endsWith("ORT: die größten 5 von 13, der Rest zusammengefasst") && db[9].getSeriesCount() == 4
                && db[9].getNote().endsWith("KLASSE: die größten 4 von 6"));
        int attached = 0;
        boolean right = true;
        for (int k = 0; k < db[0].getCategoryCount(); k++) {
            for (int r : db[0].getRows(k)) {
                attached++;
                right &= c.getRow(r)[ORT].getText().equals(db[0].getCategory(k));
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrem Ort: " + attached, right && attached == 200);
        ChartSpec loadedOnly = split(ChartKind.BALKEN, ORT, KLASSE, ChartAgg.SUMME, UMSATZ);
        loadedOnly.setBasis(ChartBasis.GELADEN);
        ChartData loaded = load(c, loadedOnly, runner);
        check("„Geladene Zeilen“ fragt nicht und kommt auf eine kleinere Tabelle: " + loaded.getNote(), !loaded.isFromDatabase()
                && loaded.isSplit() && loaded.getNote().startsWith("200 Zeilen geladen, weitere vorhanden") && sumAll(loaded) < sumAll(db[0]));
        // neun Werte: Das Gelände nimmt alle als Reihen
        ChartData binary = load(c, split(ChartKind.GELAENDE, ORT, ANTEIL, ChartAgg.ANZAHL), runner);

        check("„Alle laden“ holt den Rest: 1000 Zeilen", fetchAll(runner, c) && c.getRowCount() == 1000);
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner);
            String diff = mem != null && mem.isFromDatabase() ? "der Speicher hat nicht selbst gerechnet" : difference(db[i], mem);
            check(names[i] + (diff.isEmpty() ? ": " + db[i].getCategoryCount() + " × " + db[i].getSeriesCount() : ": " + diff), diff.isEmpty());
        }
        // BINARY_DOUBLE als aufteilende Spalte: Die Summe muss stimmen; ob die Schreibweisen übereinkommen, wird berichtet
        ChartData binaryMem = load(c, split(ChartKind.GELAENDE, ORT, ANTEIL, ChartAgg.ANZAHL), runner);
        check("Aufteilen nach ANTEIL (BINARY_DOUBLE): Datenbank und Speicher zählen zusammen dieselben 1000 Zeilen",
                binary != null && binary.isFromDatabase() && binaryMem != null && sumAll(binary) == 1000 && sumAll(binaryMem) == 1000);
        String binaryDiff = difference(binary, binaryMem);
        note(binaryDiff.isEmpty() ? "ANTEIL: auch jede Reihe und jede Zelle stimmt überein " + names(binary)
                : "ANTEIL: Die Werte einer BINARY_DOUBLE-Spalte schreibt die Datenbank anders als das Grid; die Reihen heißen deshalb"
                + " verschieden (" + binaryDiff + "). Das ist eine Grenze, kein Fehler dieses Laufs.");
    }

    // ------------------------------------------------------------------ Teil 2: Formen der Abfrage

    /** Öffnet eine Abfrage, lässt die Datenbank verdichten, lädt alles und vergleicht mit dem Speicher. */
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
        check(what + (diff.isEmpty() ? ": " + db.getCategoryCount() + " × " + db.getSeriesCount() : ": " + diff), diff.isEmpty());
        return db;
    }

    private static void queries(SqlRunner runner) throws Exception {
        System.out.println("Formen der Abfrage");
        sameBothWays(runner, "Ein Zeilenkommentar am Ende der Abfrage verschluckt die Klammer nicht",
                "SELECT 'G' || MOD(LEVEL, 6) AS gruppe, 'K' || MOD(LEVEL, 4) AS klasse, LEVEL AS wert FROM dual CONNECT BY LEVEL <= 450 -- bis hierher",
                split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2));
        sameBothWays(runner, "WITH und ORDER BY in der Abfrage",
                "WITH q AS (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 450)\nSELECT 'G' || MOD(n, 5) AS gruppe, MOD(n, 3) AS stufe, n * 1.5 AS wert"
                + " FROM q ORDER BY n DESC", split(ChartKind.BALKEN, 0, 1, ChartAgg.MITTEL, 2));
        sameBothWays(runner, "Spaltennamen in Anführungszeichen, mit Leerzeichen, Punkt und Klammern, in beiden Schlüsseln",
                "SELECT 'G' || MOD(LEVEL, 3) AS \"Gruppe Nr\", 'K' || MOD(LEVEL, 4) AS \"Kl. (x)\", LEVEL / 4 AS \"Wert (m)\""
                + " FROM dual CONNECT BY LEVEL <= 450", split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2));
        sameBothWays(runner, "Beide Schlüssel mit NULL: die Zelle „(null)“ × „(null)“ gibt es auf beiden Wegen",
                "SELECT CASE WHEN MOD(LEVEL, 5) = 0 THEN NULL ELSE 'G' || MOD(LEVEL, 3) END AS gruppe,"
                + " CASE WHEN MOD(LEVEL, 10) = 0 THEN NULL ELSE 'K' || MOD(LEVEL, 2) END AS klasse, LEVEL AS wert FROM dual CONNECT BY LEVEL <= 450",
                split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2));
        sameBothWays(runner, "Eine Abfrage, die selbst schon gruppiert",
                "SELECT MOD(n, 7) AS rest, MOD(n, 3) AS stufe, MOD(n, 300) AS nr, COUNT(*) AS anzahl, SUM(n) AS summe FROM (SELECT LEVEL AS n"
                + " FROM dual CONNECT BY LEVEL <= 2000) GROUP BY MOD(n, 7), MOD(n, 3), MOD(n, 300)", split(ChartKind.RADAR, 0, 1, ChartAgg.SUMME, 4));

        Opened twice = open(runner, "SELECT 'G' || MOD(LEVEL, 3) AS a, 'K' || MOD(LEVEL, 4) AS b, 'X' AS b, LEVEL AS c FROM dual CONNECT BY LEVEL <= 450");
        if (twice.cursor == null) {
            check("Zwei Spalten gleichen Namens: " + twice.error, false);
        } else {
            // aufgeteilt wird nach B, das es zweimal gibt: Erst das macht die umhüllte Abfrage mehrdeutig
            ChartData d = load(twice.cursor, split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 3), runner);
            check("Zwei Spalten gleichen Namens: Die Datenbank lehnt ab, der Speicher rechnet die Tabelle aus den geladenen Zeilen und sagt"
                    + " warum: " + (d == null ? "" : d.getNote()), d != null && !d.isFromDatabase() && d.isSplit()
                    && d.getNote().startsWith("Die Datenbank konnte nicht verdichten (ORA-") && d.getNote().contains("200 Zeilen geladen")
                    && d.getCategoryCount() == 3 && d.getSeriesCount() == 4);
        }
        Opened small = open(runner, "SELECT 'G' || MOD(LEVEL, 3) AS gruppe, 'K' || MOD(LEVEL, 2) AS klasse, LEVEL AS wert FROM dual CONNECT BY LEVEL <= 30");
        if (small.cursor == null) {
            check("Ein kleines Ergebnis: " + small.error, false);
        } else {
            ChartData d = load(small.cursor, split(ChartKind.BALKEN, 0, 1, ChartAgg.SUMME, 2), runner);
            // G0 × K0: die Vielfachen von 6 bis 30
            check("Ein Ergebnis, das ganz geladen ist, rechnet der Speicher; die Datenbank wird nicht gefragt: " + d.getNote(),
                    !d.isFromDatabase() && d.getNote().equals("ganzes Ergebnis, 30 Zeilen") && d.getCategoryCount() == 3 && d.getSeriesCount() == 2
                    && d.getValue(series(d, "K0"), d.indexOf("G0")) == 90);
        }
    }

    // ------------------------------------------------------------------ Teil 3: Raum

    private static void space(SqlRunner runner) throws Exception {
        System.out.println("Raum aus geladenen Zeilen");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        ChartData xyz = load(c, spec(ChartKind.RAUM, -1, ChartAgg.SUMME, ID, UMSATZ, SALDO, MENGE), runner);
        int complete = 0;
        for (int r = 0; r < c.getRowCount(); r++) {
            complete += c.getRow(r)[MENGE].isNull() ? 0 : 1;
        }
        check("SALDO über ID und UMSATZ, gefärbt nach MENGE: jede geladene Zeile mit allen vier Zahlen eine Kugel, ohne Frage an die Datenbank: "
                + (xyz == null ? "" : xyz.getTitle() + " | " + xyz.getNote()), xyz != null && !xyz.isFromDatabase()
                && xyz.getCategoryCount() == complete && complete < 200 && xyz.getTitle().equals("SALDO über ID und UMSATZ, gefärbt nach MENGE")
                && xyz.getNote().startsWith("200 Zeilen geladen, weitere vorhanden") && xyz.getNote().contains("ohne Wert ausgelassen"));
        boolean points = xyz != null;
        for (int k = 0; points && k < xyz.getCategoryCount(); k++) {
            int[] rows = xyz.getRows(k);
            points = rows.length == 1 && near(xyz.getValue(0, k), Double.parseDouble(c.getRow(rows[0])[ID].getText()))
                    && near(xyz.getValue(1, k), Double.parseDouble(c.getRow(rows[0])[UMSATZ].getText()))
                    && near(xyz.getValue(2, k), Double.parseDouble(c.getRow(rows[0])[SALDO].getText()))
                    && near(xyz.getValue(3, k), Double.parseDouble(c.getRow(rows[0])[MENGE].getText()));
        }
        check("  … jede Kugel trägt die vier Zahlen ihrer Zeile", points);
        fetchAll(runner, c);
        ChartData all = load(c, spec(ChartKind.RAUM, -1, ChartAgg.KEINE, ID, UMSATZ, SALDO), runner);
        check("Ganz geladen zeigt der Raum alle 1000 Zeilen", all != null && all.getCategoryCount() == 1000
                && all.getNote().equals("ganzes Ergebnis, 1000 Zeilen"));
    }

    // ------------------------------------------------------------------ Teil 4: ALL_OBJECTS

    private static void catalog(SqlRunner runner) throws Exception {
        System.out.println("Ein Ergebnis aus dem Alltag: ALL_OBJECTS");
        final long[] count = {-1};
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query("SELECT COUNT(*) FROM all_objects", 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                count[0] = Long.parseLong(rows.get(0)[0]);
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                done[0] = true;
            }
        }));
        waitFor(() -> done[0], 120000);
        Opened o = open(runner, "SELECT owner, object_type, status, created, object_id FROM all_objects");
        if (o.cursor == null || count[0] < 0) {
            check("ALL_OBJECTS lässt sich lesen: " + o.error, false);
            return;
        }
        ResultCursor c = o.cursor;
        long t0 = System.currentTimeMillis();
        ChartData byType = load(c, split(ChartKind.BALKEN, 0, 1, ChartAgg.ANZAHL), runner);
        long millis = System.currentTimeMillis() - t0;
        check("Anzahl je OWNER, aufgeteilt nach OBJECT_TYPE, über " + count[0] + " Objekte in " + millis + " ms: höchstens 24 Balkengruppen und"
                + " sechs Reihen, zusammen wieder alle Objekte: " + (byType == null ? "" : byType.getNote()), byType != null
                && byType.isFromDatabase() && byType.isSplit() && byType.getCategoryCount() <= 24 && byType.getSeriesCount() <= 6
                && near(sumAll(byType), count[0]));
        ChartData byYear = load(c, split(ChartKind.GELAENDE, 1, 3, ChartAgg.ANZAHL), runner);
        boolean ordered = byYear != null && byYear.getSeriesCount() >= 1;
        for (int s = 1; ordered && s < byYear.getSeriesCount(); s++) {
            ordered = byYear.getSeriesName(s - 1).compareTo(byYear.getSeriesName(s)) < 0;
        }
        check("Anzahl je OBJECT_TYPE, aufgeteilt nach dem Jahr von CREATED, als Gelände: die Jahre in ihrer Reihenfolge, zusammen alle Objekte: "
                + names(byYear), ordered && byYear.isFromDatabase() && near(sumAll(byYear), count[0]) && byYear.getCategoryCount() <= 60);
        int attached = 0;
        for (int k = 0; byType != null && k < byType.getCategoryCount(); k++) {
            attached += byType.getRows(k).length;
        }
        check("Die 200 geladenen Zeilen hängen an einer Kategorie (oder am Rest): " + attached, attached == 200);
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
                "Phase 14: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
