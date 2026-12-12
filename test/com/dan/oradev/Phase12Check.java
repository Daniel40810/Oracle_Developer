package com.dan.oradev;

import com.dan.oradev.chart.ChartAdvisor;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 12 gegen die echte Datenbank dieses Rechners: Kommt die
 * Datenbank, wenn sie ein Ergebnis für ein Diagramm verdichtet, auf dieselben
 * Zahlen wie das Programm, wenn es alle Zeilen selbst geladen hat?
 *
 * <p>Der Lauf liest nur. Seine Zeilen erzeugt er mit {@code CONNECT BY} aus
 * {@code DUAL}; dazu kommt {@code ALL_OBJECTS} als ein Ergebnis, wie es im
 * Alltag vorkommt. Jede Abfrage läuft zweimal durch denselben Weg wie in der
 * Diagramm-Ansicht: erst mit 200 geladenen Zeilen, sodass die Datenbank
 * verdichtet, dann ganz geladen, sodass der Speicher rechnet.</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils. Ohne Angabe
 * nimmt der Lauf das Profil DB02, wenn es eines gibt; sonst fragt er.</p>
 */
public final class Phase12Check {

    private static final String PREFERRED = "DB02";

    /** 1000 Zeilen mit allem, was ein Diagramm aus der Fassung bringen kann: NULL, Dezimalstellen, Minus, Datum, Zeitpunkt, BINARY_DOUBLE. */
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

    private Phase12Check() { }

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
            numbers(runner);
            queries(runner);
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

    private static ChartSpec bucket(ChartSpec s, ChartBucket b) {
        s.setBucket(b);
        return s;
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) <= 1e-9 * Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
    }

    /** Wo sich zwei Diagramme unterscheiden; leer, wenn sie dieselben Kategorien mit denselben Zahlen zeigen. */
    private static String difference(ChartData db, ChartData mem) {
        if (db == null || mem == null) {
            return "keine Zahlen";
        }
        if (db.getCategoryCount() != mem.getCategoryCount() || db.getSeriesCount() != mem.getSeriesCount()) {
            return db.getCategoryCount() + " Kategorien aus der Datenbank, " + mem.getCategoryCount() + " aus dem Speicher";
        }
        if (db.getGroups() != mem.getGroups() || db.hasRest() != mem.hasRest()) {
            return db.getGroups() + " Gruppen aus der Datenbank, " + mem.getGroups() + " aus dem Speicher";
        }
        for (int k = 0; k < mem.getCategoryCount(); k++) {
            int j = db.indexOf(mem.getCategory(k));
            if (j < 0) {
                return "„" + mem.getCategory(k) + "“ fehlt in den Zahlen der Datenbank: " + Arrays.toString(db.getCategories());
            }
            for (int v = 0; v < mem.getSeriesCount(); v++) {
                if (!near(mem.getValue(v, k), db.getValue(v, j))) {
                    return "„" + mem.getCategory(k) + "“ " + mem.getSeriesName(v) + ": Datenbank " + db.getValue(v, j)
                            + ", Speicher " + mem.getValue(v, k);
                }
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ Teil 1: Zahlen

    private static void numbers(SqlRunner runner) throws Exception {
        System.out.println("Datenbank gegen Speicher: 1000 erzeugte Zeilen");
        Opened o = open(runner, ROWS);
        if (o.cursor == null) {
            check("Die Abfrage mit CONNECT BY läuft: " + o.error, false);
            return;
        }
        final ResultCursor c = o.cursor;
        check("Die Abfrage ist offen: 200 von 1000 Zeilen geladen; die Spalten sind erkannt", c.getRowCount() == 200 && c.hasMore()
                && c.getColumns().size() == 10 && ChartAdvisor.role(c.getColumns().get(TAG)) == ChartAdvisor.Role.DATUM
                && ChartAdvisor.role(c.getColumns().get(ZEIT)) == ChartAdvisor.Role.DATUM
                && ChartAdvisor.role(c.getColumns().get(ANTEIL)) == ChartAdvisor.Role.ZAHL
                && ChartAdvisor.role(c.getColumns().get(ORT)) == ChartAdvisor.Role.TEXT && ChartSql.canWrap(c));
        ChartSpec suggestion = ChartAdvisor.suggest(c);
        check("Der Vorschlag: Balken, Summe der Messwerte je ORT; ID und JAHR gelten als Schlüssel: " + suggestion,
                suggestion != null && suggestion.getKind() == ChartKind.BALKEN && suggestion.getCategory() == ORT
                && suggestion.getAgg() == ChartAgg.SUMME && Arrays.equals(suggestion.getValues(), new int[] {UMSATZ, SALDO, MENGE}));

        String[] names = {
            "Summe zweier Spalten je Text (mit Minus und Dezimalstellen)",
            "Mittelwert je Text, die Spalte hat NULL",
            "Minimum je Text, mit negativen Werten",
            "Maximum je Text",
            "Zeilen zählen je Text, die Kategorie hat NULL",
            "Werte zählen je Text: NULL zählt nicht",
            "Summe je Monat",
            "Summe je Jahr",
            "Summe je Tag: 900 Tage, gezeigt die letzten 366",
            "Maximum je Zeitpunkt (TIMESTAMP), auf die Sekunde",
            "Summe je Tag aus einem TIMESTAMP",
            "Summe je Jahr als Zahlenspalte",
            "Summe ohne Kategorie",
            "Summe einer BINARY_DOUBLE-Spalte",
            "Mittelwert je Zahl mit Minus: 260 Werte, gezeigt die letzten 24",
            "Summe je Dezimalzahl als Kategorie (0.25 und .25 sind dieselbe)",
            "Prisma: die größten 8 von 13, der Rest zusammengefasst",
            "Kreis mit Mittelwert: die größten 9 von 13, ohne Rest"};
        ChartSpec[] specs = {
            spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ, SALDO),
            spec(ChartKind.BALKEN, ORT, ChartAgg.MITTEL, MENGE),
            spec(ChartKind.BALKEN, ORT, ChartAgg.MINIMUM, SALDO),
            spec(ChartKind.BALKEN, ORT, ChartAgg.MAXIMUM, UMSATZ),
            spec(ChartKind.BALKEN, KLASSE, ChartAgg.ANZAHL),
            spec(ChartKind.BALKEN, KLASSE, ChartAgg.ANZAHL, MENGE),
            bucket(spec(ChartKind.KURVE, TAG, ChartAgg.SUMME, UMSATZ), ChartBucket.MONAT),
            bucket(spec(ChartKind.KURVE, TAG, ChartAgg.SUMME, UMSATZ), ChartBucket.JAHR),
            bucket(spec(ChartKind.KURVE, TAG, ChartAgg.SUMME, UMSATZ), ChartBucket.TAG),
            bucket(spec(ChartKind.KURVE, ZEIT, ChartAgg.MAXIMUM, SALDO), ChartBucket.OHNE),
            bucket(spec(ChartKind.KURVE, ZEIT, ChartAgg.SUMME, UMSATZ), ChartBucket.TAG),
            spec(ChartKind.BALKEN, JAHR, ChartAgg.SUMME, UMSATZ),
            spec(ChartKind.BALKEN, -1, ChartAgg.SUMME, UMSATZ),
            spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, ANTEIL),
            spec(ChartKind.BALKEN, SALDO, ChartAgg.MITTEL, UMSATZ),
            spec(ChartKind.BALKEN, MENGE, ChartAgg.SUMME, UMSATZ),
            spec(ChartKind.PRISMA, ORT, ChartAgg.SUMME, UMSATZ),
            spec(ChartKind.KREIS, ORT, ChartAgg.MITTEL, UMSATZ)};
        ChartData[] db = new ChartData[specs.length];
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < specs.length; i++) {
            db[i] = load(c, specs[i], runner);
        }
        long dbMillis = System.currentTimeMillis() - t0;
        boolean allDb = true;
        for (ChartData d : db) {
            allDb &= d != null && d.isFromDatabase();
        }
        check("Alle " + specs.length + " Vorgaben hat die Datenbank verdichtet (" + dbMillis + " ms zusammen)" + (allDb ? ""
                : ": " + firstNote(db)), allDb);

        // Kopplung: die geladenen Zeilen hängen an der richtigen Kategorie
        ChartData byOrt = db[0];
        int attached = 0;
        boolean right = byOrt != null;
        for (int k = 0; right && k < byOrt.getCategoryCount(); k++) {
            for (int r : byOrt.getRows(k)) {
                attached++;
                right &= c.getRow(r)[ORT].getText().equals(byOrt.getCategory(k));
            }
        }
        check("Die 200 geladenen Zeilen hängen an ihrem Ort: " + attached, right && attached == 200);
        ChartData byMonth = db[6];
        boolean monthRows = byMonth != null;
        int monthAttached = 0;
        for (int k = 0; monthRows && k < byMonth.getCategoryCount(); k++) {
            for (int r : byMonth.getRows(k)) {
                monthAttached++;
                monthRows &= c.getRow(r)[TAG].getText().startsWith(byMonth.getCategory(k));
            }
        }
        check("  … und an ihrem Monat: " + monthAttached, monthRows && monthAttached == 200);
        ChartData loaded = load(c, basis(spec(ChartKind.BALKEN, ORT, ChartAgg.SUMME, UMSATZ), ChartBasis.GELADEN), runner);
        check("„Geladene Zeilen“ fragt nicht und kommt auf kleinere Summen: " + loaded.getNote(), !loaded.isFromDatabase()
                && loaded.getNote().startsWith("200 Zeilen geladen, weitere vorhanden") && loaded.max() < db[0].max());

        check("„Alle laden“ holt den Rest: 1000 Zeilen", fetchAll(runner, c) && c.getRowCount() == 1000);
        for (int i = 0; i < specs.length; i++) {
            ChartData mem = load(c, specs[i], runner);
            String diff = mem != null && mem.isFromDatabase() ? "der Speicher hat nicht selbst gerechnet" : difference(db[i], mem);
            check(names[i] + (diff.isEmpty() ? "" : ": " + diff), diff.isEmpty());
        }
        ChartData nulls = db[4];
        check("NULL ist in der Datenbank wie im Speicher die Kategorie „(null)“: " + (nulls == null ? "" : Arrays.toString(nulls.getCategories())),
                nulls != null && nulls.indexOf("(null)") >= 0 && nulls.getValue(0, nulls.indexOf("(null)")) == 58);
        check("Die Notizen nennen, was gekürzt wurde: " + db[8].getNote() + " | " + db[16].getNote(),
                db[8].getNote().endsWith("die letzten 366 von 900") && db[16].getNote().endsWith("die größten 8 von 13, der Rest zusammengefasst")
                && db[17].getNote().endsWith("die größten 9 von 13") && db[14].getNote().contains("die letzten 24 von 260")
                && db[2].getNote().endsWith("negative Werte stehen bei 0") && !db[3].getNote().contains("negativ"));
    }

    private static ChartSpec basis(ChartSpec s, ChartBasis b) {
        s.setBasis(b);
        return s;
    }

    private static String firstNote(ChartData[] all) {
        for (ChartData d : all) {
            if (d == null) {
                return "keine Zahlen";
            }
            if (!d.isFromDatabase()) {
                return d.getNote();
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ Teil 2: Formen der Abfrage

    /** Öffnet eine Abfrage, lässt die Datenbank verdichten, lädt alles und vergleicht mit dem Speicher. */
    private static void sameBothWays(SqlRunner runner, String what, String sql, ChartSpec s) throws Exception {
        Opened o = open(runner, sql);
        if (o.cursor == null) {
            check(what + ": " + o.error, false);
            return;
        }
        if (!o.cursor.hasMore()) {
            check(what + ": Die Abfrage war schon ganz geladen, die Datenbank kam nicht zum Zug", false);
            return;
        }
        ChartData db = load(o.cursor, s, runner);
        if (db == null || !db.isFromDatabase()) {
            check(what + ": " + (db == null ? "keine Zahlen" : db.getNote()), false);
            return;
        }
        fetchAll(runner, o.cursor);
        String diff = difference(db, load(o.cursor, s, runner));
        check(what + (diff.isEmpty() ? "" : ": " + diff), diff.isEmpty());
    }

    private static void queries(SqlRunner runner) throws Exception {
        System.out.println("Formen der Abfrage");
        sameBothWays(runner, "Ein Zeilenkommentar am Ende der Abfrage verschluckt die Klammer nicht",
                "SELECT MOD(LEVEL, 6) AS gruppe, LEVEL AS wert FROM dual CONNECT BY LEVEL <= 450 -- bis hierher",
                spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1));
        sameBothWays(runner, "WITH und ORDER BY in der Abfrage",
                "WITH q AS (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 450)\nSELECT 'G' || MOD(n, 5) AS gruppe, n * 1.5 AS wert FROM q ORDER BY n DESC",
                spec(ChartKind.BALKEN, 0, ChartAgg.MITTEL, 1));
        sameBothWays(runner, "Spaltennamen in Anführungszeichen, mit Leerzeichen, Kleinschrift und Klammern",
                "SELECT 'G' || MOD(LEVEL, 3) AS \"Gruppe Nr\", LEVEL / 4 AS \"Wert (m)\" FROM dual CONNECT BY LEVEL <= 450",
                spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1));
        sameBothWays(runner, "Spalten ohne Alias: COUNT(*) und SUM(N) als Namen",
                "SELECT nr, COUNT(*), SUM(n) FROM (SELECT MOD(LEVEL, 250) AS nr, LEVEL AS n FROM dual CONNECT BY LEVEL <= 2000) GROUP BY nr",
                spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1, 2));
        sameBothWays(runner, "Eine Abfrage, die selbst schon gruppiert",
                "SELECT MOD(n, 300) AS rest, COUNT(*) AS anzahl, SUM(n) AS summe FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2000)"
                + " GROUP BY MOD(n, 300)", spec(ChartKind.BALKEN, 1, ChartAgg.SUMME, 2));

        Opened twice = open(runner, "SELECT 'G' || MOD(LEVEL, 3) AS a, LEVEL AS a, LEVEL AS b FROM dual CONNECT BY LEVEL <= 450");
        if (twice.cursor == null) {
            check("Zwei Spalten gleichen Namens: " + twice.error, false);
        } else {
            ChartData d = load(twice.cursor, spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 2), runner);
            check("Zwei Spalten gleichen Namens: Die Datenbank lehnt ab, das Diagramm zeigt die geladenen Zeilen und sagt warum: "
                    + (d == null ? "" : d.getNote()), d != null && !d.isFromDatabase()
                    && d.getNote().startsWith("Die Datenbank konnte nicht verdichten (ORA-") && d.getNote().contains("200 Zeilen geladen")
                    && d.getCategoryCount() == 3);
        }
        Opened small = open(runner, "SELECT 'G' || MOD(LEVEL, 3) AS gruppe, LEVEL AS wert FROM dual CONNECT BY LEVEL <= 30");
        if (small.cursor == null) {
            check("Ein kleines Ergebnis: " + small.error, false);
        } else {
            ChartData d = load(small.cursor, spec(ChartKind.BALKEN, 0, ChartAgg.SUMME, 1), runner);
            check("Ein Ergebnis, das ganz geladen ist, rechnet der Speicher; die Datenbank wird nicht gefragt: " + d.getNote(),
                    !d.isFromDatabase() && d.getNote().equals("ganzes Ergebnis, 30 Zeilen") && d.getCategoryCount() == 3
                    && d.getValue(0, d.indexOf("G0")) == 165);
        }
    }

    // ------------------------------------------------------------------ Teil 3: ALL_OBJECTS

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
        ChartSpec s = ChartAdvisor.suggest(c);
        check("Der Vorschlag für ALL_OBJECTS: Balken, Anzahl je OWNER (OBJECT_ID ist ein Schlüssel): " + s, s != null
                && s.getKind() == ChartKind.BALKEN && s.getCategory() == 0 && s.getAgg() == ChartAgg.ANZAHL && s.getValues().length == 0);
        long t0 = System.currentTimeMillis();
        ChartData owners = load(c, s, runner);
        long millis = System.currentTimeMillis() - t0;
        double sum = 0;
        for (int k = 0; owners != null && k < owners.getCategoryCount(); k++) {
            sum += owners.getValue(0, k);
        }
        check("Anzahl je OWNER über " + count[0] + " Objekte in " + millis + " ms; die Balken ergeben zusammen dieselbe Zahl: "
                + (owners == null ? "" : owners.getNote()), owners != null && owners.isFromDatabase() && near(sum, count[0])
                && owners.getCategoryCount() <= 24);
        ChartData types = load(c, spec(ChartKind.PRISMA, 1, ChartAgg.ANZAHL), runner);
        double typeSum = 0;
        for (int k = 0; types != null && k < types.getCategoryCount(); k++) {
            typeSum += types.getValue(0, k);
        }
        check("Anzahl je OBJECT_TYPE als Prisma: höchstens neun Strahlen, zusammen wieder alle Objekte: "
                + (types == null ? "" : types.getNote()), types != null && types.getCategoryCount() <= 9 && near(typeSum, count[0]));
        ChartData years = load(c, bucket(spec(ChartKind.KURVE, 3, ChartAgg.ANZAHL), ChartBucket.JAHR), runner);
        boolean ordered = years != null && years.getCategoryCount() >= 1;
        for (int k = 1; ordered && k < years.getCategoryCount(); k++) {
            ordered = years.getCategory(k - 1).compareTo(years.getCategory(k)) < 0;
        }
        check("Anzahl je Jahr von CREATED: die Jahre in ihrer Reihenfolge: " + (years == null ? "" : Arrays.toString(years.getCategories())),
                ordered);
        List<Integer> attached = new ArrayList<Integer>();
        for (int k = 0; owners != null && k < owners.getCategoryCount(); k++) {
            for (int r : owners.getRows(k)) {
                attached.add(Integer.valueOf(r));
            }
        }
        check("Die 200 geladenen Zeilen hängen an einem Balken (oder am Rest): " + attached.size(), attached.size() == 200);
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
                "Phase 12: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
