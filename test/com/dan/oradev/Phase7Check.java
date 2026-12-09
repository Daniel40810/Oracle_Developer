package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.plan.PlanModel;
import com.dan.oradev.plan.PlanNode;
import com.dan.oradev.ps.PsBridge;
import com.dan.oradev.ps.PsHost;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 7 gegen das echte PowerShell und die echte Datenbank dieses
 * Rechners: die Befehle der Brücke (Invoke-OraSql, Out-OraGrid, Get-OraGrid,
 * Get-OraConnection), den Plan-Graph und die Abfragen des Cockpits.
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils (ohne
 * Angabe: das erste); das Passwort wird abgefragt. Wer die Abfrage abbricht,
 * bekommt nur den PowerShell-Teil. Der Lauf ändert nichts an der Datenbank:
 * Er liest, erklärt einen Plan (dessen Zeilen er wieder entfernt) und bricht
 * einen Wartebefehl ab. Ein Profil mit SYSDBA-Rolle wird abgelehnt.</p>
 */
public final class Phase7Check {

    private static int passed;
    private static int failed;

    private Phase7Check() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static final class Rec implements PsHost.Listener {
        final List<String> out = new ArrayList<String>();
        final List<String> exits = new ArrayList<String>();
        int ready;
        int done;
        String version = "";
        PsHost.State state;

        @Override
        public void ready(String v, String loc) {
            ready++;
            version = v;
        }

        @Override
        public void output(PsHost.Kind kind, String text) {
            out.add(kind + ":" + text);
        }

        @Override
        public void done(PsHost.State s, long ms, String loc) {
            done++;
            state = s;
        }

        @Override
        public void exited(String reason) {
            exits.add(reason);
        }
    }

    /** Das Programm aus Sicht der Brücke: hier nur ein Runner und ein Platz für gezeigte Ergebnisse. */
    private static final class Backend implements PsBridge.Backend {
        SqlRunner runner;
        ResultCursor grid;
        String title;
        int changes;

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public ResultCursor currentGrid() { return grid; }

        @Override
        public void show(String t, ResultCursor cursor) {
            title = t;
            grid = cursor;
        }

        @Override
        public void changed() {
            changes++;
        }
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
            Thread.sleep(20);
        }
        return false;
    }

    private static PsHost host;
    private static Rec rec;
    private static long lastMillis;

    /** Führt Text aus und wartet auf das Ende; {@code false}, wenn es in der Zeit nicht kommt. */
    private static boolean run(final String code, long timeoutMs) throws Exception {
        final int before = rec.done;
        final boolean[] accepted = new boolean[1];
        long t0 = System.currentTimeMillis();
        SwingUtilities.invokeAndWait(() -> {
            rec.out.clear();
            accepted[0] = host.run(code, 120);
        });
        boolean ok = accepted[0] && waitFor(() -> rec.done > before, timeoutMs);
        lastMillis = System.currentTimeMillis() - t0;
        return ok;
    }

    private static String shown() {
        String s = rec.out.toString();
        return s.length() > 320 ? s.substring(0, 320) + " …" : s;
    }

    private static boolean has(String entry) {
        return rec.out.contains(entry);
    }

    private static boolean hasKind(String kind, String part) {
        for (String s : rec.out) {
            if (s.startsWith(kind + ":") && s.contains(part)) {
                return true;
            }
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final Backend backend = new Backend();
        final PsBridge bridge = new PsBridge(backend);
        rec = new Rec();
        SwingUtilities.invokeAndWait(() -> {
            host = new PsHost(rec);
            host.setRequests(bridge);
            host.setTools(PsBridge.toolsScript());
            host.start();
        });
        boolean up = waitFor(() -> rec.ready > 0 || !rec.exits.isEmpty(), 40000);
        check("PowerShell startet" + (rec.exits.isEmpty() ? " (Version " + rec.version + ")" : ": " + rec.exits.get(0)),
                up && rec.ready == 1);
        if (rec.ready != 1) {
            finish(null);
            return;
        }
        // Die Befehle werden gleich nach dem Start angelegt; ein Fehler dabei käme als Fehlerzeile
        Thread.sleep(2000);
        final List<String> setup = new ArrayList<String>();
        SwingUtilities.invokeAndWait(() -> setup.addAll(rec.out));
        check("Die Befehle der Brücke lassen sich in der Sitzung anlegen" + (setup.isEmpty() ? "" : ": " + setup), setup.isEmpty());
        powerShellOnly(backend);

        OraSession session = connect(args);
        if (session == null) {
            System.out.println("  --    Ohne Datenbank: Brücke mit SQL, Plan-Graph und Cockpit übersprungen");
            finish(null);
            return;
        }
        SqlRunner runner = new SqlRunner(session);
        backend.runner = runner;
        withDatabase(backend, session);
        plan(runner);
        cockpit(runner);
        finish(runner);
    }

    private static void finish(SqlRunner runner) throws Exception {
        SwingUtilities.invokeAndWait(() -> host.shutdown());
        if (runner != null) {
            runner.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ PowerShell ohne Datenbank

    private static void powerShellOnly(Backend backend) throws Exception {
        System.out.println("Befehle der Brücke in PowerShell");
        boolean ok = run("@(Get-Command Invoke-OraSql, Out-OraGrid, Get-OraGrid, Get-OraConnection).Count\n"
                + "(Get-Alias sql).Definition", 20000);
        check("Die vier Befehle und die Kurzform sql sind in der Sitzung angelegt: " + shown(), ok && has("OUT:4")
                && has("OUT:Invoke-OraSql") && rec.state == PsHost.State.OK);

        ok = run("sql 'SELECT 1 FROM dual'\n'danach'", 20000);
        check("Ohne Verbindung meldet sql einen Fehler, das Skript läuft weiter: " + shown(), ok
                && hasKind("ERR", "Keine Datenbank verbunden") && has("OUT:danach") && rec.state == PsHost.State.ERROR);
        ok = run("try { sql 'SELECT 1 FROM dual' } catch { 'gefangen: ' + $_.Exception.Message }", 20000);
        check("Der Fehler lässt sich mit try/catch abfangen: " + shown(), ok && rec.out.size() == 1
                && hasKind("OUT", "gefangen: Keine Datenbank verbunden"));

        ok = run("$a = [pscustomobject]@{ Name = 'Hafen'; Zahl = 1.5; Tag = [datetime]'2026-01-02 03:04:05' }\n"
                + "$b = [pscustomobject]@{ Name = 'Größe €'; Zahl = $null; Tag = $null }\n"
                + "$a, $b | Out-OraGrid 'Probe'", 20000);
        ResultCursor c = backend.grid;
        check("Out-OraGrid legt Objekte in die Ergebnisfläche: " + shown(), ok && rec.state == PsHost.State.OK
                && "Probe".equals(backend.title) && c != null && c.getRowCount() == 2 && c.getColumns().size() == 3
                && hasKind("INFO", "2 Zeilen in der Ergebnisfläche"));
        check("Spalten tragen Namen und Typ, Umlaute und fehlende Werte kommen richtig an", c != null && c.getColumns().size() == 3
                && c.getColumns().get(0).getName().equals("Name") && c.getColumns().get(1).getSqlType() == Types.NUMERIC
                && c.getColumns().get(2).getSqlType() == Types.TIMESTAMP && c.getRow(0)[1].getText().equals("1.5")
                && c.getRow(0)[1].getKind() == Cell.Kind.NUMBER && c.getRow(0)[2].getText().equals("2026-01-02 03:04:05")
                && c.getRow(1)[0].getText().equals("Größe €") && c.getRow(1)[1].isNull() && c.getRow(1)[2].isNull());

        ok = run("$g = @(Get-OraGrid)\n$g.Count\n$g[0].Name\n$g[0].Zahl.GetType().Name\n$g[0].Tag.GetType().Name\n"
                + "$g[0].Tag.ToString('yyyy-MM-dd HH:mm:ss')\n$g[1].Name\n$null -eq $g[1].Zahl", 20000);
        check("Get-OraGrid holt sie als Objekte zurück, mit Zahl, Zeitpunkt und NULL: " + shown(), ok
                && rec.out.equals(Arrays.asList("OUT:2", "OUT:Hafen", "OUT:Decimal", "OUT:DateTime", "OUT:2026-01-02 03:04:05",
                        "OUT:Größe €", "OUT:True")));

        ok = run("1..3 | Out-OraGrid\n@{ a = 1; b = 'x' } | Out-OraGrid 'Tabelle'", 20000);
        c = backend.grid;
        check("Einfache Werte und Hashtabellen gehen auch: " + shown(), ok && rec.state == PsHost.State.OK && c != null
                && "Tabelle".equals(backend.title) && c.getRowCount() == 1 && c.getColumns().size() == 2);
        backend.grid = null;
        ok = run("Get-OraGrid", 20000);
        check("Get-OraGrid ohne Ergebnis sagt, was zu tun ist: " + shown(), ok && hasKind("ERR", "kein Ergebnis"));
    }

    // ------------------------------------------------------------------ Datenbank

    private static OraSession connect(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = null;
        for (ConnectionProfile p : store.list()) {
            if (args.length == 0 || p.getName().equalsIgnoreCase(args[0])) {
                profile = p;
                break;
            }
        }
        if (profile == null) {
            System.out.println("Kein passendes Verbindungsprofil. Erst in Oracle_Developer eine Verbindung anlegen.");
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
        OraSession session = new ConnectionManager().open(profile, pw);
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    private static void withDatabase(Backend backend, OraSession session) throws Exception {
        System.out.println("SQL aus PowerShell");
        boolean ok = run("$r = @(sql \"SELECT 1 AS n, 'ä€' AS t, DATE '2026-01-02' AS d, CAST(NULL AS VARCHAR2(1)) AS leer,"
                + " 12345678901234 AS gross, 1.5 AS komma FROM dual\")\n"
                + "$r.Count\n$r[0].N.GetType().Name\n$r[0].T\n$r[0].D.GetType().Name\n$r[0].D.ToString('yyyy-MM-dd')\n"
                + "$null -eq $r[0].LEER\n$r[0].GROSS.GetType().Name\n$r[0].KOMMA.GetType().Name\n$r[0].KOMMA -eq 1.5", 30000);
        check("Abfrage liefert Objekte mit passenden Typen: " + shown(), ok && rec.out.equals(Arrays.asList("OUT:1", "OUT:Int32",
                "OUT:ä€", "OUT:DateTime", "OUT:2026-01-02", "OUT:True", "OUT:Int64", "OUT:Decimal", "OUT:True")));

        ok = run("$z = @(sql 'SELECT level AS n, RPAD(''x'', 50, ''x'') AS t FROM dual CONNECT BY level <= 3000')\n"
                + "$z.Count\n$z[2999].N\n($z | Measure-Object -Property N -Sum).Sum", 60000);
        check("3000 Zeilen kommen vollständig und in der Reihenfolge (" + lastMillis + " ms): " + shown(), ok
                && rec.out.equals(Arrays.asList("OUT:3000", "OUT:3000", "OUT:4501500")));

        ok = run("sql 'SELECT level AS n FROM dual CONNECT BY level <= 200000' | Select-Object -First 3 | ForEach-Object { $_.N }",
                60000);
        long first = lastMillis;
        check("Select-Object -First beendet die Abfrage vorzeitig, ohne Fehler (" + first + " ms): " + shown(), ok
                && rec.out.equals(Arrays.asList("OUT:1", "OUT:2", "OUT:3")) && rec.state == PsHost.State.OK);
        ok = run("@(sql 'SELECT * FROM dual').Count", 30000);
        check("Danach ist die Verbindung gleich wieder frei (" + lastMillis + " ms): " + shown(), ok && has("OUT:1")
                && lastMillis < 15000);

        ok = run("$x = sql 'SELECT :a + 1 AS x, UPPER(:t) AS y, :d AS z, :leer AS w FROM dual' "
                + "-Bind @{ a = 41; t = 'niendorf'; d = [datetime]'2026-03-04 05:06:07'; leer = $null }\n"
                + "$x.X\n$x.Y\n$x.Z.ToString('yyyy-MM-dd HH:mm:ss')\n$null -eq $x.W", 30000);
        check("Bindevariablen: Zahl, Text, Zeitpunkt und NULL: " + shown(), ok
                && rec.out.equals(Arrays.asList("OUT:42", "OUT:NIENDORF", "OUT:2026-03-04 05:06:07", "OUT:True")));
        ok = run("sql 'SELECT :a FROM dual' -Bind @{ b = 1 }", 30000);
        check("Fehlt ein Bindewert, sagt die Meldung welcher: " + shown(), ok && hasKind("ERR", ":a"));

        ok = run("@(sql 'SELECT level AS n FROM dual CONNECT BY level <= 50' -MaxRows 5).Count", 30000);
        check("-MaxRows begrenzt die Zeilen: " + shown(), ok && has("OUT:5"));

        ok = run("sql 'SELECT * FROM gibt_es_nicht_oradev'\n'danach'", 30000);
        check("Datenbankfehler kommen mit ORA-Nummer, das Skript läuft weiter: " + shown(), ok && hasKind("ERR", "ORA-00942")
                && has("OUT:danach") && rec.state == PsHost.State.ERROR);
        ok = run("sql 'SELECT 1 FROM dual; SELECT 2 FROM dual'", 30000);
        check("Zwei Anweisungen in einem Aufruf werden abgelehnt: " + shown(), ok && hasKind("ERR", "genau eine Anweisung"));

        ok = run("sql \"BEGIN DBMS_OUTPUT.PUT_LINE('Hallo aus PL/SQL'); END;\"", 30000);
        check("PL/SQL-Block: Rückmeldung und DBMS_OUTPUT kommen als Hinweis: " + shown(), ok
                && has("INFO:PL/SQL-Block ausgeführt") && has("INFO:Hallo aus PL/SQL") && rec.state == PsHost.State.OK);

        ok = run("$c = Get-OraConnection\n$c.Schema\n$c.Benutzer", 30000);
        check("Get-OraConnection nennt Schema und Benutzer: " + shown(), ok && has("OUT:" + session.getCurrentSchema())
                && has("OUT:" + session.getProfile().getUser()));

        ok = run("sql 'SELECT table_name, num_rows, last_analyzed FROM all_tables WHERE ROWNUM <= 20' | Out-OraGrid 'Tabellen'",
                60000);
        ResultCursor c = backend.grid;
        check("Abfrage durch die Pipeline in die Ergebnisfläche: " + shown(), ok && rec.state == PsHost.State.OK
                && "Tabellen".equals(backend.title) && c != null && c.getRowCount() > 0 && c.getColumns().size() == 3
                && c.getColumns().get(0).getName().equals("TABLE_NAME"));

        final int before = rec.done;
        SwingUtilities.invokeAndWait(() -> {
            rec.out.clear();
            host.run("sql 'BEGIN DBMS_SESSION.SLEEP(30); END;'\n'nie'", 120);
        });
        Thread.sleep(1500);
        long t0 = System.currentTimeMillis();
        SwingUtilities.invokeAndWait(() -> host.stop());
        boolean stopped = waitFor(() -> rec.done > before, 8000);
        long took = System.currentTimeMillis() - t0;
        check("Abbrechen während einer laufenden Anweisung (" + took + " ms): " + shown(), stopped
                && rec.state == PsHost.State.STOPPED && !has("OUT:nie") && rec.exits.isEmpty());
        ok = run("@(sql 'SELECT * FROM dual').Count", 30000);
        check("Die Datenbank-Anweisung wurde mit abgebrochen, die Verbindung arbeitet weiter (" + lastMillis + " ms): " + shown(),
                ok && has("OUT:1") && lastMillis < 15000);
    }

    // ------------------------------------------------------------------ Plan-Graph

    private static final class PlanRec implements RunListener, SqlRunner.PlanSink {
        final StringBuilder out = new StringBuilder();
        volatile List<String[]> rows;
        volatile OraError error;
        volatile boolean finished;

        @Override
        public void statementStarted(SqlStatement s, int index, int total) { }

        @Override
        public void message(Tone tone, String text) {
            out.append(tone).append(':').append(text).append('\n');
        }

        @Override
        public void resultSet(ResultCursor cursor) { }

        @Override
        public void statementFailed(SqlStatement s, OraError e) {
            error = e;
        }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int n) { }

        @Override
        public void finished(int statements, int errs, long millis, boolean wasCancelled) {
            finished = true;
        }

        @Override
        public void plan(SqlStatement statement, List<String[]> r) {
            rows = r;
        }
    }

    private static List<String[]> query(SqlRunner runner, String sql) throws Exception {
        final List<List<String[]>> box = new ArrayList<List<String[]>>();
        final boolean[] end = new boolean[1];
        runner.query(sql, 1000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                box.add(rows);
                end[0] = true;
            }

            @Override
            public void failed(OraError error) {
                end[0] = true;
            }
        });
        waitFor(() -> end[0], 30000);
        return box.isEmpty() ? null : box.get(0);
    }

    private static void plan(SqlRunner runner) throws Exception {
        System.out.println("Plan-Graph");
        final PlanRec p = new PlanRec();
        // Nur DUAL: Das darf jeder Benutzer erklären lassen. Dictionary-Sichten (USER_TABLES …) weist Oracle
        // ohne Rechte auf ihre Basistabellen mit ORA-01039 ab.
        SqlStatement st = SqlScriptSplitter.split("SELECT a.n, b.n FROM (SELECT level AS n FROM dual CONNECT BY level <= 10) a"
                + " JOIN (SELECT level AS n FROM dual CONNECT BY level <= 10) b ON b.n = a.n ORDER BY 1, 2").get(0);
        runner.explain(st, p, p);
        waitFor(() -> p.finished, 60000);
        check("Plan wird erklärt, Text und Zeilen der Plantabelle kommen an" + (p.error == null ? "" : ": " + p.error.firstLine()),
                p.error == null && p.rows != null && p.rows.size() >= 2 && p.out.toString().contains("Plan hash value"));
        if (p.rows != null && !p.rows.isEmpty()) {
            PlanModel m = PlanModel.of(p.rows);
            boolean tree = !m.isEmpty() && m.getNodes().size() == p.rows.size()
                    && m.getRoot().getOperation().toUpperCase().contains("SELECT STATEMENT");
            for (PlanNode n : m.getNodes()) {
                tree &= n == m.getRoot() || n.getParent() != null;
            }
            check("Daraus wird ein zusammenhängender Baum: " + m.summary() + ", Tiefe " + m.getColumns(), tree
                    && m.getRoot().getCost() >= 0 && m.getRowCount() == m.getNodes().size());
        }
        List<String[]> left = query(runner, "SELECT COUNT(*) FROM plan_table WHERE statement_id LIKE 'ORADEV%'");
        check("Die Plantabelle ist danach wieder aufgeräumt", left != null && !left.isEmpty() && "0".equals(left.get(0)[0]));
    }

    // ------------------------------------------------------------------ Cockpit

    private static void cockpit(final SqlRunner runner) throws Exception {
        System.out.println("DBA-Cockpit");
        final CockpitView[] v = new CockpitView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new CockpitView(new CockpitView.Host() {
                @Override
                public SqlRunner runner() { return runner; }

                @Override
                public void toWorksheet(String title, String sql) { }

                @Override
                public void status(String text) { }
            });
            v[0].refresh();
        });
        boolean loaded = waitFor(() -> !v[0].isLoading(), 120000);
        check("Alle Abschnitte antworten", loaded);
        final StringBuilder gauges = new StringBuilder();
        SwingUtilities.invokeAndWait(() -> {
            for (CockpitSection s : CockpitSection.all()) {
                String problem = v[0].getProblem(s.getKind());
                List<String[]> rows = v[0].getRows(s.getKind());
                boolean shape = true;
                for (String[] r : rows) {
                    shape &= r.length == s.getColumns().length;
                }
                String how = problem != null ? problem : v[0].isOwnView(s.getKind())
                        ? "ohne DBA-Rechte, " + s.getOwnNote() : "DBA-Sicht";
                check(s.getTitle() + ": " + rows.size() + (rows.size() == 1 ? " Zeile" : " Zeilen") + " (" + how + ")",
                        problem == null && shape);
            }
            gauges.append(v[0].getGaugeText());
        });
        System.out.println("  Kennzahlen: " + gauges);
    }
}
