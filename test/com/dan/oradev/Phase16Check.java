package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.grid.DataBars;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.profile.ColumnPicture;
import com.dan.oradev.profile.ColumnProfile;
import com.dan.oradev.profile.ProfileSql;
import com.dan.oradev.profile.ProfileView;
import com.dan.oradev.profile.TableProfile;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Container;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 16 gegen die echte Datenbank dieses Rechners an einer eigenen
 * Tabelle mit Statistik: Stimmen die aus LOW_VALUE/HIGH_VALUE gelesenen
 * Grenzen mit {@code DBMS_STATS.CONVERT_RAW_VALUE} überein? Liefert
 * „genau zählen“ dieselben Zahlen wie unabhängige Abfragen je Spalte?
 * Passen Klassen, Zeitabschnitte und häufigste Werte zur Zahl der Werte?
 * Läuft das Profil in der Objektansicht, und lässt sich Zählen abbrechen?
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines gespeicherten
 * Verbindungsprofils und optional einer Tabelle des eigenen Schemas; ohne
 * Angabe nimmt er DB02, wenn es das gibt, sonst fragt er, und sucht sich eine
 * Tabelle mit Zahl, Text und Datum.</p>
 */
public final class Phase16Check {

    private static final String PREFERRED = "DB02";

    /** So viele Spalten vergleicht der Lauf einzeln mit eigenen Abfragen. */
    private static final int COMPARE = 30;

    private static int passed;
    private static int failed;

    /** Der Verbindungsmanager der geprüften Sitzung; die Objektansicht findet ihre Sitzung darüber. */
    private static ConnectionManager manager = new ConnectionManager();

    private Phase16Check() { }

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
        Thema.LABOR.anwenden();
        OraSession session = connect(args);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        SqlRunner runner = new SqlRunner(session);
        try {
            String owner = session.getCurrentSchema();
            String table = pick(runner, args.length > 1 ? args[1] : null);
            if (table == null) {
                check("Eine eigene Tabelle mit Statistik zum Prüfen gefunden", false);
            } else {
                ProfileView v = statistics(runner, owner, table);
                if (v != null && !v.getProfile().getColumns().isEmpty()) {
                    counts(runner, owner, table, v);
                    details(runner, owner, table, v);
                    cancel(runner, owner, table);
                    objectView(runner, session, owner, table);
                }
                aView(runner, owner);
            }
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
            runner.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Abfragen

    /** Ergebnis einer Abfrage oder ihr Fehler. */
    private static final class Answer {
        List<String[]> rows;
        String error;
    }

    private static Answer query(SqlRunner runner, String sql, int max) throws Exception {
        final Answer a = new Answer();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query(sql, max, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                a.rows = rows;
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                a.error = error.firstLine();
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 300000)) {
            a.error = "keine Antwort nach fünf Minuten";
        }
        return a;
    }

    private static String one(SqlRunner runner, String sql) throws Exception {
        Answer a = query(runner, sql, 1);
        return a.error != null || a.rows.isEmpty() ? null : a.rows.get(0)[0];
    }

    private static boolean sameNumber(String a, String b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        try {
            return new BigDecimal(a.trim()).compareTo(new BigDecimal(b.trim())) == 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static Long longOf(String s) {
        try {
            return s == null ? null : Long.valueOf(new BigDecimal(s.trim()).longValue());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ Tabelle wählen

    /**
     * Eine eigene Tabelle mit Statistik und höchstens zwei Millionen Zeilen,
     * bevorzugt mit Zahl, Text und Datum und einem Histogramm; die genannte, wenn es eine gibt.
     */
    private static String pick(SqlRunner runner, String wanted) throws Exception {
        System.out.println("Tabelle");
        if (wanted != null) {
            String t = one(runner, "SELECT table_name FROM user_tables WHERE table_name = " + Sql.lit(wanted.trim().toUpperCase()));
            note(t == null ? "„" + wanted + "“ gibt es im eigenen Schema nicht" : "geprüft wird " + t);
            return t;
        }
        Answer a = query(runner, "SELECT t.table_name, t.num_rows FROM user_tables t"
                + " WHERE t.last_analyzed IS NOT NULL AND t.num_rows BETWEEN 1 AND 2000000 AND t.temporary = 'N'"
                + " AND t.nested = 'NO' AND t.secondary = 'N' AND t.table_name NOT LIKE 'BIN$%'"
                + " AND t.table_name NOT LIKE 'MDRT%' AND t.table_name NOT LIKE 'DR$%'"
                + " ORDER BY (SELECT COUNT(DISTINCT CASE WHEN c.data_type IN ('NUMBER', 'VARCHAR2', 'DATE') THEN c.data_type END)"
                + " FROM user_tab_columns c WHERE c.table_name = t.table_name) DESC,"
                + " (SELECT COUNT(*) FROM user_tab_columns c WHERE c.table_name = t.table_name"
                + " AND c.histogram IN ('FREQUENCY', 'TOP-FREQUENCY', 'HYBRID')) DESC, t.num_rows DESC", 1);
        if (a.error != null || a.rows.isEmpty()) {
            note(a.error != null ? a.error : "keine eigene Tabelle mit Statistik und höchstens zwei Millionen Zeilen");
            return null;
        }
        note("geprüft wird " + a.rows.get(0)[0] + " (" + a.rows.get(0)[1] + " Zeilen laut Statistik)");
        return a.rows.get(0)[0];
    }

    // ------------------------------------------------------------------ Statistik

    private static final class Host implements ProfileView.Host {
        volatile String info = "";
        volatile boolean error;
        volatile String status = "";

        @Override
        public void info(String text, boolean err) {
            info = text;
            error = err;
        }

        @Override
        public void status(String text) {
            status = text;
        }
    }

    private static final Host HOST = new Host();

    private static void lay(Component c) {
        if (c instanceof Container) {
            ((Container) c).doLayout();
            for (Component k : ((Container) c).getComponents()) {
                lay(k);
            }
        }
    }

    private static ProfileView statistics(SqlRunner runner, String owner, String table) throws Exception {
        System.out.println("Statistik");
        final ProfileView[] v = new ProfileView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new ProfileView(owner, table, false, runner, HOST);
            v[0].setSize(1200, 760);
            lay(v[0]);
            v[0].load();
        });
        boolean loaded = waitFor(() -> !v[0].isLoading(), 120000);
        TableProfile p = v[0].getProfile();
        check("Spalten und Statistik gelesen" + (v[0].getProblem() == null ? "" : ": " + v[0].getProblem()),
                loaded && v[0].getProblem() == null && !p.getColumns().isEmpty());
        if (p.getColumns().isEmpty()) {
            return v[0];
        }
        String cols = one(runner, "SELECT COUNT(*) FROM user_tab_columns WHERE table_name = " + Sql.lit(table));
        String rows = one(runner, "SELECT num_rows FROM user_tables WHERE table_name = " + Sql.lit(table));
        check("Alle Spalten, Zeilen laut Statistik wie USER_TABLES (" + rows + "); Infofeld: " + HOST.info,
                sameNumber(cols, String.valueOf(p.getColumns().size())) && sameNumber(rows, String.valueOf(p.getStatRows()))
                && HOST.info.startsWith("Statistik vom") && p.hasStatistics());
        Answer h = query(runner, ProfileSql.histogramSql(owner, table), 100000);
        check("Die Abfrage der Histogramme läuft" + (h.error == null ? " (" + h.rows.size() + " Endpunkte)" : ": " + h.error),
                h.error == null);

        // Grenzen: das Programm liest sie mit UTL_RAW bzw. aus dem Hex, die Gegenprobe mit DBMS_STATS
        Answer ref = query(runner, "WITH"
                + " FUNCTION num_of(r RAW) RETURN NUMBER IS n NUMBER; BEGIN DBMS_STATS.CONVERT_RAW_VALUE(r, n); RETURN n; END;"
                + " FUNCTION date_of(r RAW) RETURN VARCHAR2 IS d DATE;"
                + " BEGIN DBMS_STATS.CONVERT_RAW_VALUE(r, d); RETURN TO_CHAR(d, 'YYYY-MM-DD HH24:MI:SS'); END;"
                + " FUNCTION text_of(r RAW) RETURN VARCHAR2 IS v VARCHAR2(4000); BEGIN DBMS_STATS.CONVERT_RAW_VALUE(r, v); RETURN v; END;"
                + " SELECT column_name, data_type,"
                + " CASE WHEN data_type = 'NUMBER' THEN TO_CHAR(num_of(low_value), 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''')"
                + " WHEN data_type = 'DATE' THEN date_of(low_value) WHEN data_type IN ('VARCHAR2', 'CHAR') THEN text_of(low_value) END,"
                + " CASE WHEN data_type = 'NUMBER' THEN TO_CHAR(num_of(high_value), 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''')"
                + " WHEN data_type = 'DATE' THEN date_of(high_value) WHEN data_type IN ('VARCHAR2', 'CHAR') THEN text_of(high_value) END"
                + " FROM user_tab_columns WHERE table_name = " + Sql.lit(table) + " AND low_value IS NOT NULL"
                + " AND data_type IN ('NUMBER', 'DATE', 'VARCHAR2', 'CHAR') ORDER BY column_id", 2000);
        if (ref.error != null) {
            check("Gegenprobe der Grenzen mit DBMS_STATS: " + ref.error, false);
        } else {
            int compared = 0;
            StringBuilder odd = new StringBuilder();
            for (String[] r : ref.rows) {
                ColumnProfile c = p.column(r[0]);
                if (c == null) {
                    continue;
                }
                compared++;
                boolean ok = "NUMBER".equals(r[1]) ? sameNumber(c.getStatLow(), r[2]) && sameNumber(c.getStatHigh(), r[3])
                        : same(c.getStatLow(), r[2]) && same(c.getStatHigh(), r[3]);
                if (!ok) {
                    odd.append(' ').append(r[0]).append(": ").append(c.getStatLow()).append(" … ").append(c.getStatHigh())
                            .append(" statt ").append(r[2]).append(" … ").append(r[3]);
                }
            }
            check("Kleinster und größter Wert laut Statistik wie DBMS_STATS.CONVERT_RAW_VALUE (" + compared + " Spalten)" + odd,
                    odd.length() == 0);
        }
        StringBuilder freq = new StringBuilder();
        int histograms = 0;
        for (ColumnProfile c : p.getColumns()) {
            if (c.getStatTop().isEmpty()) {
                continue;
            }
            histograms++;
            long sum = 0;
            boolean sorted = true;
            long last = Long.MAX_VALUE;
            for (String[] t : c.getStatTop()) {
                long n = Long.parseLong(t[1]);
                sum += n;
                sorted &= n <= last;
                last = n;
            }
            long nonNull = p.getStatRows() - (c.getStatNulls() == null ? 0 : c.getStatNulls());
            boolean whole = "FREQUENCY".equals(c.getHistogram()) && c.getStatDistinct() != null && c.getStatDistinct() <= ProfileSql.TOP;
            boolean ok = sorted && sum <= nonNull * 1.02 + ProfileSql.TOP
                    && (!whole || Math.abs(sum - nonNull) <= nonNull * 0.02 + ProfileSql.TOP);
            if (!ok) {
                freq.append(' ').append(c.getName()).append(": Summe ").append(sum).append(" bei ").append(nonNull).append(" Werten");
            }
        }
        if (histograms == 0) {
            note("keine Spalte mit Häufigkeits- oder Hybrid-Histogramm: geschätzte häufigste Werte nicht geprüft");
        } else {
            check("Geschätzte häufigste Werte aus " + histograms + " Histogramm(en): absteigend, Summe passt zu den Werten" + freq,
                    freq.length() == 0);
        }
        return v[0];
    }

    // ------------------------------------------------------------------ Zählen

    private static void counts(SqlRunner runner, String owner, String table, ProfileView v) throws Exception {
        System.out.println("Genau zählen");
        final TableProfile p = v.getProfile();
        long t0 = System.currentTimeMillis();
        SwingUtilities.invokeAndWait(v::count);
        boolean done = waitFor(() -> !v.isCounting(), 600000);
        check("Gezählt in " + (System.currentTimeMillis() - t0) / 1000.0 + " s" + (v.getProblem() == null ? "" : ": " + v.getProblem())
                + "; Infofeld: " + HOST.info, done && p.isCounted() && v.getProblem() == null && HOST.info.startsWith("gezählt"));
        if (!p.isCounted()) {
            return;
        }
        String from = " FROM " + Sql.ident(owner, table);
        check("Zeilen wie COUNT(*)", sameNumber(one(runner, "SELECT COUNT(*)" + from), String.valueOf(p.getCountRows())));
        StringBuilder odd = new StringBuilder();
        int compared = 0;
        for (ColumnProfile c : p.getColumns()) {
            if (compared == COMPARE || c.getKind() == ColumnProfile.Kind.LANG) {
                continue;
            }
            compared++;
            String e = Sql.name(c.getName());
            String sql;
            switch (c.getKind()) {
                case ZAHL:
                    sql = "SELECT COUNT(" + e + "), COUNT(DISTINCT " + e + "), MIN(" + e + "), MAX(" + e + ")";
                    break;
                case DATUM:
                    sql = "SELECT COUNT(" + e + "), COUNT(DISTINCT " + e + "), TO_CHAR(MIN(" + e + "), 'YYYY-MM-DD HH24:MI:SS'),"
                            + " TO_CHAR(MAX(" + e + "), 'YYYY-MM-DD HH24:MI:SS')";
                    break;
                case TEXT:
                    sql = "SELECT COUNT(" + e + "), COUNT(DISTINCT " + e + "), TO_CHAR(MIN(" + e + ")), TO_CHAR(MAX(" + e + "))";
                    break;
                case ROH:
                    sql = "SELECT COUNT(" + e + "), COUNT(DISTINCT " + e + "), RAWTOHEX(MIN(" + e + ")), RAWTOHEX(MAX(" + e + "))";
                    break;
                default:
                    sql = "SELECT COUNT(CASE WHEN " + e + " IS NOT NULL THEN 1 END)";
            }
            Answer a = query(runner, sql + from, 1);
            if (a.error != null) {
                odd.append(' ').append(c.getName()).append(": ").append(a.error);
                continue;
            }
            String[] r = a.rows.get(0);
            boolean ok = sameNumber(r[0], String.valueOf(c.getCountNonNull()));
            if (c.isComparable()) {
                ok &= sameNumber(r[1], String.valueOf(c.getCountDistinct()));
                ok &= c.getKind() == ColumnProfile.Kind.ZAHL ? sameNumber(r[2], c.getLow()) && sameNumber(r[3], c.getHigh())
                        : same(r[2], c.getLow()) && same(r[3], c.getHigh());
            }
            if (!ok) {
                odd.append(' ').append(c.getName()).append(": ").append(Arrays.toString(r)).append(" statt ")
                        .append(c.getCountNonNull()).append('/').append(c.getCountDistinct()).append('/')
                        .append(c.getLow()).append('/').append(c.getHigh());
            }
        }
        check("Werte, verschiedene, kleinster und größter je Spalte wie eigene Abfragen (" + compared + " Spalten)" + odd,
                odd.length() == 0);
        final ResultCursor[] list = new ResultCursor[1];
        SwingUtilities.invokeAndWait(() -> list[0] = v.getList().getResult());
        Double nulls = null;
        for (int i = 0; i < p.getColumns().size(); i++) {
            ColumnProfile c = p.getColumns().get(i);
            if (c.getCountNonNull() != null && p.getCountRows() > 0) {
                nulls = 100d * (p.getCountRows() - c.getCountNonNull()) / p.getCountRows();
                String shown = list[0].getRow(i)[4].getText();
                check("NULL-Anteil der Liste wie gezählt (" + c.getName() + ": " + shown + " %)",
                        Math.abs(Double.parseDouble(shown) - nulls) <= 0.051);
                break;
            }
        }
        check("Datenbalken der Liste: „NULL %“ reicht bis 100", nulls == null
                || (new DataBars().scale(list[0], 4) == null || new DataBars().scale(list[0], 4).isPercent()));
    }

    // ------------------------------------------------------------------ Bild der Spalte

    /** Die erste Spalte der Art mit Werten, mit vielen oder wenigen verschiedenen; Schlüssel nur, wenn es sonst keine gibt. */
    private static int find(TableProfile p, ColumnProfile.Kind kind, boolean many) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < p.getColumns().size(); i++) {
                ColumnProfile c = p.getColumns().get(i);
                if (c.getKind() == kind && c.getCountDistinct() != null && c.getCountNonNull() != null && c.getCountNonNull() > 0
                        && (c.getCountDistinct() > ProfileView.FEW_VALUES) == many && (pass == 1 || !c.isKeyLike())) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean select(ProfileView v, int index) throws Exception {
        SwingUtilities.invokeAndWait(() -> v.selectColumn(index));
        return waitFor(() -> !v.isDetailLoading() && v.getProfile().getColumns().get(index).isDetailed()
                || v.getProfile().getColumns().get(index).getDetailProblem() != null, 300000);
    }

    private static long sum(List<String[]> top) {
        long s = 0;
        for (String[] t : top) {
            s += Long.parseLong(t[1].trim());
        }
        return s;
    }

    private static void details(SqlRunner runner, String owner, String table, ProfileView v) throws Exception {
        System.out.println("Bild der gewählten Spalte");
        TableProfile p = v.getProfile();
        if (!p.isCounted()) {
            return;
        }
        String from = " FROM " + Sql.ident(owner, table);
        int i = find(p, ColumnProfile.Kind.ZAHL, true);
        if (i < 0) {
            note("keine Zahlenspalte mit mehr als " + ProfileView.FEW_VALUES + " Werten");
        } else {
            ColumnProfile c = p.getColumns().get(i);
            boolean ok = select(v, i);
            double s = 0;
            if (c.getBinCounts() != null) {
                for (double d : c.getBinCounts()) {
                    s += d;
                }
            }
            double[] edges = c.getEdges();
            check("Zahl " + c.getName() + ": Histogramm, die Klassen fassen alle " + c.getCountNonNull() + " Werte"
                    + (c.getDetailProblem() == null ? "" : ": " + c.getDetailProblem()),
                    ok && v.getPicture().getMode() == ColumnPicture.Mode.HISTOGRAMM && s == c.getCountNonNull()
                    && edges[0] <= Double.parseDouble(c.getLow()) && edges[edges.length - 1] >= Double.parseDouble(c.getHigh()));
        }
        i = find(p, ColumnProfile.Kind.ZAHL, false);
        if (i >= 0) {
            ColumnProfile c = p.getColumns().get(i);
            boolean ok = select(v, i);
            check("Zahl " + c.getName() + " mit " + c.getCountDistinct() + " Werten: Balken je Wert, Summe " + c.getCountNonNull(),
                    ok && v.getPicture().getMode() == ColumnPicture.Mode.BALKEN && sum(c.getTop()) == c.getCountNonNull());
        }
        i = find(p, ColumnProfile.Kind.DATUM, true);
        if (i < 0) {
            i = find(p, ColumnProfile.Kind.DATUM, false);
        }
        if (i < 0) {
            note("keine Datumsspalte mit Werten");
        } else {
            ColumnProfile c = p.getColumns().get(i);
            boolean ok = select(v, i);
            boolean time = c.getTimeUnit() != null;
            check("Datum " + c.getName() + ": " + (time ? "Zeilen je " + c.getTimeUnit() + " (" + c.getTop().size() + " Abschnitte)"
                    : "die häufigsten Werte") + ", " + v.getPicture().getMode() + ", Summe passt",
                    ok && (time ? sum(c.getTop()) == c.getCountNonNull() : sum(c.getTop()) <= c.getCountNonNull())
                    && (v.getPicture().getMode() == ColumnPicture.Mode.VERLAUF || v.getPicture().getMode() == ColumnPicture.Mode.BALKEN));
        }
        i = find(p, ColumnProfile.Kind.TEXT, true);
        if (i < 0) {
            i = find(p, ColumnProfile.Kind.TEXT, false);
        }
        if (i < 0) {
            note("keine Textspalte mit Werten");
        } else {
            ColumnProfile c = p.getColumns().get(i);
            boolean ok = select(v, i) && !c.getTop().isEmpty();
            boolean sorted = true;
            long last = Long.MAX_VALUE;
            for (String[] t : c.getTop()) {
                long n = Long.parseLong(t[1].trim());
                sorted &= n <= last;
                last = n;
            }
            String first = ok ? c.getTop().get(0)[0] : null;
            String n = ok ? one(runner, "SELECT COUNT(*)" + from + " WHERE " + Sql.name(c.getName()) + " = " + Sql.lit(first)) : null;
            check("Text " + c.getName() + ": " + c.getTop().size() + " häufigste Werte, absteigend; „" + first + "“ "
                    + (ok ? c.getTop().get(0)[1] : "?") + "-mal wie COUNT(*) mit WHERE",
                    ok && sorted && c.getTop().size() <= ProfileSql.TOP && sameNumber(n, ok ? c.getTop().get(0)[1] : null)
                    && v.getPicture().getMode() == ColumnPicture.Mode.BALKEN);
        }
    }

    // ------------------------------------------------------------------ Abbrechen

    private static void cancel(SqlRunner runner, String owner, String table) throws Exception {
        System.out.println("Abbrechen");
        final Host host = new Host();
        final ProfileView[] v = new ProfileView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new ProfileView(owner, table, false, runner, host);
            v[0].load();
        });
        waitFor(() -> !v[0].isLoading(), 120000);
        SwingUtilities.invokeAndWait(() -> {
            v[0].count();
            v[0].cancel();
        });
        boolean back = waitFor(() -> !v[0].isCounting(), 120000);
        check("Zählen sofort abgebrochen: " + (v[0].getProfile().isCounted() ? "war schon fertig" : host.status)
                + "; kein Fehler", back && v[0].getProblem() == null
                && (v[0].getProfile().isCounted() || host.status.endsWith("Zählen abgebrochen")));
        check("Die Sitzung arbeitet danach weiter", "1".equals(one(runner, "SELECT 1 FROM dual")));
    }

    // ------------------------------------------------------------------ Objektansicht und View

    private static void objectView(SqlRunner runner, OraSession session, String owner, String table) throws Exception {
        System.out.println("Objektansicht");
        final String id = session.getProfile().getId();
        final ObjectView[] ov = new ObjectView[1];
        SwingUtilities.invokeAndWait(() -> {
            DockPane dock = new DockPane();
            dock.setSize(1300, 800);
            ObjectViews views = new ObjectViews(dock, manager, profileId -> profileId.equals(id) ? runner : null,
                    text -> { });
            ov[0] = views.open(new CatalogNode(CatalogNode.Kind.OBJECT, id, owner, "TABLE", table));
            if (ov[0] != null) {
                ov[0].select("Profil");
            }
        });
        if (ov[0] == null) {
            check("Die Objektansicht der Tabelle öffnet", false);
            return;
        }
        check("Pille „Profil“: Statistik im Infofeld", waitFor(() -> ov[0].getPills().getInfo().startsWith("Statistik vom"), 120000));
        SwingUtilities.invokeAndWait(() -> ov[0].getProfileView().getCountButton().doClick());
        check("„Genau zählen“ aus der Objektansicht", waitFor(() -> ov[0].getPills().getInfo().startsWith("gezählt"), 600000));
    }

    private static void aView(SqlRunner runner, String owner) throws Exception {
        System.out.println("View");
        String view = one(runner, "SELECT view_name FROM user_views ORDER BY view_name");
        if (view == null) {
            note("keine eigene View: übersprungen");
            return;
        }
        final Host host = new Host();
        final ProfileView[] v = new ProfileView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new ProfileView(owner, view, true, runner, host);
            v[0].load();
        });
        boolean loaded = waitFor(() -> !v[0].isLoading(), 120000);
        check("View " + view + ": Spalten ohne Statistik, Hinweis auf „genau zählen“ (gezählt wird hier nicht)",
                loaded && v[0].getProblem() == null && !v[0].getProfile().getColumns().isEmpty()
                && host.info.startsWith("View: keine Statistik"));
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
        OraSession session = manager.open(profile, pw.clone());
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
                "Phase 16: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
