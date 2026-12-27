package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitScripts;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.plan.PlanCanvas;
import com.dan.oradev.plan.PlanModel;
import com.dan.oradev.plan.PlanNode;
import com.dan.oradev.plan.PlanView;
import com.dan.oradev.ps.PsBridge;
import com.dan.oradev.ps.PsHost;
import com.dan.oradev.ps.PsScript;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Binds;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 7: Brücke zwischen SQL und PowerShell, Plan-Graph und
 * DBA-Cockpit. Datenbank und PowerShell sind Stellvertreter ({@link FakeDb},
 * {@link FakePsHost}); gegen die echten prüft {@link Phase7Check}.
 */
public final class Phase7SmokeTest {

    private static int passed;
    private static int failed;

    private Phase7SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test7").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testBinds();
        testRunnerBridge(home);
        testBridgeProtocol(home);
        testPlan();
        testCockpit(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Bindevariablen

    private static void testBinds() {
        System.out.println("Bindevariablen");
        Binds.Parsed p = Binds.parse("SELECT * FROM t WHERE a = :a AND b = :Wert_2 AND c = :a");
        check("Namen werden der Reihe nach gefunden, mehrfach genannte mehrfach",
                p.getNames().equals(Arrays.asList("A", "WERT_2", "A"))
                && p.getSql().equals("SELECT * FROM t WHERE a = ? AND b = ? AND c = ?"));
        p = Binds.parse("SELECT ':x', q'[it's :y]', \"A:B\" FROM t -- :z\n/* :k */ WHERE t = TO_DATE('12:30', 'HH24:MI') AND n = :n");
        check("Zeichenketten, Bezeichner in Anführungszeichen und Kommentare bleiben unberührt",
                p.getNames().equals(Arrays.asList("N")) && p.getSql().endsWith("AND n = ?") && p.getSql().contains("q'[it's :y]'")
                && p.getSql().contains("-- :z\n/* :k */"));
        p = Binds.parse("BEGIN v := 1; x := :wert; END;");
        check("Die Zuweisung := in PL/SQL ist keine Bindevariable", p.getNames().equals(Arrays.asList("WERT"))
                && p.getSql().equals("BEGIN v := 1; x := ?; END;"));
    }

    // ------------------------------------------------------------------ Brückenaufrufe des Runners

    /** Sammelt, was ein Brückenaufruf liefert. */
    private static final class Sink implements SqlRunner.BridgeSink {
        final List<ResultCursor.Column> columns = new ArrayList<ResultCursor.Column>();
        final List<String[]> rows = new ArrayList<String[]>();
        final List<Integer> batches = new ArrayList<Integer>();
        final List<String> infos = new ArrayList<String>();
        final CountDownLatch end = new CountDownLatch(1);
        volatile OraError error;
        volatile int doneRows = -1;
        volatile int stopAfterBatches = Integer.MAX_VALUE;

        @Override
        public synchronized void columns(List<ResultCursor.Column> c) {
            columns.addAll(c);
        }

        @Override
        public synchronized boolean rows(List<String[]> r) {
            rows.addAll(r);
            batches.add(r.size());
            return batches.size() < stopAfterBatches;
        }

        @Override
        public synchronized void info(String text) {
            infos.add(text);
        }

        @Override
        public void failed(OraError e) {
            error = e;
            end.countDown();
        }

        @Override
        public void done(int n, long millis) {
            doneRows = n;
            end.countDown();
        }

        boolean await() throws InterruptedException {
            return end.await(8, TimeUnit.SECONDS);
        }
    }

    private static SqlStatement one(String sql) {
        return SqlScriptSplitter.split(sql).get(0);
    }

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static void testRunnerBridge(File home) throws Exception {
        System.out.println("Anweisungen für PowerShell");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "DEMO lokal"));

        Sink s = new Sink();
        runner.bridge(one("SELECT * FROM gen_1200"), null, 0, s);
        check("Abfrage liefert alle Zeilen in Stücken zu 500", s.await() && s.error == null && s.doneRows == 1200
                && s.rows.size() == 1200 && s.batches.equals(Arrays.asList(500, 500, 200)) && s.columns.size() == 6);
        String[] first = s.rows.get(0);
        check("Werte kommen als Text: Zahl ohne Tausenderpunkt, Zeitpunkt mit Millisekunden, Geometrie als WKT, NULL als null: "
                + Arrays.toString(first).substring(0, Math.min(150, Arrays.toString(first).length())),
                first[0].equals("1") && first[1].equals("Strandallee") && first[3].equals("2026-07-02 00:00:00.000")
                && first[4].equals("Abschnitt 1, Tempo 30") && first[5].startsWith("LINESTRING") && s.rows.get(2)[4] == null);
        check("Nach der Abfrage ist die Anweisung geschlossen", waitFor(() -> db.openStatements == 0, 2000));

        s = new Sink();
        runner.bridge(one("SELECT * FROM gen_1200"), null, 7, s);
        check("-MaxRows begrenzt die Zeilen", s.await() && s.rows.size() == 7 && s.doneRows == 7);

        s = new Sink();
        s.stopAfterBatches = 1;
        runner.bridge(one("SELECT * FROM gen_5000"), null, 0, s);
        check("Will der Empfänger nichts mehr, hört das Lesen auf", s.await() && s.rows.size() == 500);

        s = new Sink();
        runner.bridge(one("UPDATE network_edges SET bemerkung = 'x'"), null, 0, s);
        check("DML meldet die Zeilenzahl und öffnet die Transaktion der Sitzung: " + s.infos, s.await() && s.error == null
                && s.infos.equals(Arrays.asList("2 Zeilen aktualisiert")) && runner.hasOpenTransaction());

        s = new Sink();
        runner.bridge(one("BEGIN dbms_output.put_line('Hallo aus PL/SQL'); END;"), null, 0, s);
        check("DBMS_OUTPUT eines Blocks kommt als Hinweis mit: " + s.infos, s.await()
                && s.infos.equals(Arrays.asList("PL/SQL-Block ausgeführt", "Hallo aus PL/SQL")));

        s = new Sink();
        List<SqlRunner.Bind> binds = Arrays.asList(new SqlRunner.Bind("id", 'N', "5"), new SqlRunner.Bind("Name", 'S', "Müller"),
                new SqlRunner.Bind("seit", 'D', "2026-01-31 08:15:00.000"), new SqlRunner.Bind("leer", 'Z', null));
        runner.bridge(one("SELECT * FROM dual WHERE id = :id AND name = :name AND seit > :seit AND x = :leer AND id2 = :ID"),
                binds, 0, s);
        boolean bound = s.await();
        List<String> set;
        synchronized (db.binds) {
            set = new ArrayList<String>(db.binds);
        }
        check("Bindewerte werden typgerecht gesetzt, je Vorkommen einmal: " + set, bound && s.error == null
                && set.equals(Arrays.asList("1=BigDecimal:5", "2=String:Müller", "3=Timestamp:2026-01-31 08:15:00.0", "4=NULL",
                        "5=BigDecimal:5"))
                && db.executed.get(db.executed.size() - 1).endsWith("WHERE id = ? AND name = ? AND seit > ? AND x = ? AND id2 = ?"));

        s = new Sink();
        runner.bridge(one("SELECT * FROM dual WHERE id = :id"), Arrays.asList(new SqlRunner.Bind("andere", 'N', "1")), 0, s);
        check("Fehlt ein Wert, sagt die Meldung welcher: " + (s.error == null ? "" : s.error.getMessage()), s.await()
                && s.error != null && s.error.getMessage().contains(":id"));
        s = new Sink();
        runner.bridge(one("SELECT * FROM dual WHERE id = :id"), Arrays.asList(new SqlRunner.Bind("id", 'N', "1"),
                new SqlRunner.Bind("zuviel", 'N', "1")), 0, s);
        check("Ein Wert ohne Bindevariable wird gemeldet statt verschluckt", s.await() && s.error != null
                && s.error.getMessage().contains("zuviel"));

        s = new Sink();
        runner.bridge(one("SELECT fehler FROM dual"), null, 0, s);
        check("Datenbankfehler kommen mit ihrer ORA-Nummer an", s.await() && s.error != null && s.error.getCode() == 942);

        s = new Sink();
        SqlRunner.BridgeCall call = runner.bridge(one("SELECT sleep FROM dual"), null, 0, s);
        Thread.sleep(200);
        call.cancel();
        check("Ein laufender Aufruf lässt sich abbrechen", s.await() && s.error != null && s.error.isCancelled());

        final StringBuilder said = new StringBuilder();
        final int[] code = new int[1];
        final boolean[] end = new boolean[1];
        runner.explain(one("SELECT * FROM user_tables"), new com.dan.oradev.sql.RunListener() {
            @Override
            public void statementStarted(SqlStatement st, int index, int total) { }

            @Override
            public void message(Tone tone, String text) {
                said.append(tone).append(':').append(text).append('\n');
            }

            @Override
            public void resultSet(ResultCursor cursor) { }

            @Override
            public void statementFailed(SqlStatement st, OraError error) {
                code[0] = error.getCode();
            }

            @Override
            public void statementDone(SqlStatement st, boolean ok, long millis, int rows) { }

            @Override
            public void finished(int statements, int errors, long millis, boolean cancelled) {
                end[0] = true;
            }
        });
        check("Verweigert Oracle den Plan für Dictionary-Sichten (ORA-01039), erklärt ein Hinweis, woran es liegt",
                waitFor(() -> end[0], 4000) && code[0] == 1039 && said.toString().contains("INFO:Die Abfrage liest Dictionary-Sichten"));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Protokoll mit dem PowerShell-Prozess

    private static final class Rec implements PsHost.Listener {
        final List<String> out = new ArrayList<String>();
        final List<String> done = new ArrayList<String>();

        @Override
        public void ready(String v, String loc) { }

        @Override
        public void output(PsHost.Kind kind, String text) {
            out.add(kind + ":" + text);
        }

        @Override
        public void done(PsHost.State state, long millis, String loc) {
            done.add(state.name());
        }

        @Override
        public void exited(String reason) {
            out.add("EXIT:" + reason);
        }

        String last() {
            return done.isEmpty() ? "" : done.get(done.size() - 1);
        }

        boolean has(String part) {
            for (String s : out) {
                if (s.contains(part)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Das Programm aus Sicht der Brücke. */
    private static final class TestBackend implements PsBridge.Backend {
        SqlRunner runner;
        ResultCursor grid;
        final List<String> titles = new ArrayList<String>();
        final List<ResultCursor> shown = new ArrayList<ResultCursor>();
        int changes;

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public ResultCursor currentGrid() { return grid; }

        @Override
        public void show(String title, ResultCursor cursor) {
            titles.add(title);
            shown.add(cursor);
        }

        @Override
        public void changed() {
            changes++;
        }
    }

    private static boolean run(final PsHost host, final Rec rec, final String code) throws Exception {
        final int before = rec.done.size();
        final boolean[] accepted = new boolean[1];
        ui(() -> {
            rec.out.clear();
            accepted[0] = host.run(code, 120);
        });
        return accepted[0] && waitFor(() -> rec.done.size() > before, 8000);
    }

    private static void testBridgeProtocol(File home) throws Exception {
        System.out.println("Brücke zwischen PowerShell und Datenbank");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "DEMO lokal"));
        final TestBackend backend = new TestBackend();
        final PsBridge bridge = new PsBridge(backend);
        final Rec rec = new Rec();
        final PsHost[] h = new PsHost[1];
        ui(() -> {
            h[0] = new PsHost(Collections.singletonList(Phase6SmokeTest.fake()), rec);
            h[0].setRequests(bridge);
            h[0].setTools(PsBridge.toolsScript());
        });
        String tools = PsBridge.toolsScript();
        check("Der Text der PowerShell-Befehle ist reines ASCII, ohne Tabulatoren, mit aufgehenden Klammern",
                tools.chars().allMatch(c -> c < 128) && tools.indexOf('\t') < 0 && count(tools, '{') == count(tools, '}')
                && count(tools, '(') == count(tools, ')') && count(tools, '[') == count(tools, ']')
                && count(tools, '\'') % 2 == 0 && count(tools, '"') % 2 == 0);
        check("Jede neue Sitzung bekommt die Befehle der Brücke", run(h[0], rec, "Get-Tools")
                && rec.out.equals(Arrays.asList("OUT:Befehle: Invoke-OraSql Out-OraGrid sql")));

        check("Ohne Verbindung sagt Invoke-OraSql, was fehlt: " + rec.out, run(h[0], rec, "sql 'SELECT * FROM gen_2'")
                && rec.has("ERR:Invoke-OraSql: Keine Datenbank verbunden") && rec.last().equals("ERROR"));
        backend.runner = runner;
        check("Abfrage aus PowerShell: Spalten mit Typ, Zeilen mit Werten: " + rec.out, run(h[0], rec, "sql 'SELECT * FROM gen_2'")
                && rec.out.size() == 3
                && rec.out.get(0).equals("OUT:ID:N | STREET_NAME:S | LENGTH_METERS:N | ANGELEGT:D | BEMERKUNG:S | GEOMETRY:S")
                && rec.out.get(1).startsWith("OUT:1 | Strandallee | 19.7 | 2026-07-02 00:00:00.000 | Abschnitt 1, Tempo 30 | LINESTRING")
                && rec.last().equals("OK"));
        final int changesBefore = backend.changes;
        check("Änderung aus PowerShell: Rückmeldung als Hinweis, das Programm erfährt davon: " + rec.out,
                run(h[0], rec, "sql 'UPDATE network_edges SET bemerkung = NULL'")
                && rec.out.equals(Arrays.asList("INFO:2 Zeilen aktualisiert")) && runner.hasOpenTransaction()
                && waitFor(() -> backend.changes > changesBefore, 2000));
        check("Datenbankfehler erscheint als Fehler des Befehls: " + rec.out, run(h[0], rec, "sql 'SELECT fehler FROM dual'")
                && rec.has("ERR:Invoke-OraSql: ORA-00942") && rec.last().equals("ERROR"));
        check("Zwei Anweisungen in einem Aufruf werden abgelehnt: " + rec.out,
                run(h[0], rec, "sql 'SELECT 1 FROM dual; SELECT 2 FROM dual'") && rec.has("genau eine Anweisung")
                && rec.last().equals("ERROR"));
        check("SQL*Plus-Befehle werden abgelehnt", run(h[0], rec, "sql 'SET SERVEROUTPUT ON'") && rec.has("keine SQL*Plus-Befehle"));
        synchronized (db.binds) {
            db.binds.clear();
        }
        check("Bindewerte reisen mit: " + db.binds, run(h[0], rec,
                "sql 'SELECT * FROM dual WHERE id = :id AND name = :name AND x = :leer' -Bind @{ id = 5; name = 'Müller'; leer = $null }")
                && rec.last().equals("OK") && db.binds.equals(Arrays.asList("1=BigDecimal:5", "2=String:Müller", "3=NULL")));
        check("Mit Zuweisung landet das Ergebnis in der Variablen statt auf dem Bildschirm", run(h[0], rec,
                "$t = sql 'SELECT * FROM gen_1200'\n$t") && rec.out.equals(Arrays.asList("OUT:1200")));

        check("Out-OraGrid legt Objekte in die Ergebnisfläche: " + rec.out, run(h[0], rec, "Get-Demo | Out-OraGrid 'Oracle-Dienste'")
                && rec.out.equals(Arrays.asList("INFO:3 Zeilen in der Ergebnisfläche („Oracle-Dienste“)"))
                && backend.titles.equals(Arrays.asList("Oracle-Dienste")) && backend.shown.get(0).getRowCount() == 3);
        ResultCursor shown = backend.shown.isEmpty() ? null : backend.shown.get(0);
        check("Dort haben die Spalten ihren Typ: Text, Zahl, Zeitpunkt; fehlende Werte sind NULL", shown != null
                && shown.getColumns().size() == 3 && shown.getColumns().get(1).getSqlType() == Types.NUMERIC
                && shown.getColumns().get(2).getSqlType() == Types.TIMESTAMP && !shown.hasMore()
                && shown.getRow(0)[1].getKind() == Cell.Kind.NUMBER && shown.getRow(0)[1].getText().equals("4812")
                && shown.getRow(0)[2].getText().equals("2026-12-09 03:10:00") && shown.getRow(1)[2].isNull()
                && shown.getRow(2)[1].isNull() && shown.getRow(2)[2].getText().equals("2026-12-08 22:00:05.250"));

        check("Get-OraGrid ohne Ergebnis sagt, was zu tun ist", run(h[0], rec, "Get-OraGrid")
                && rec.has("ERR:Get-OraGrid: In der Ergebnisfläche steht kein Ergebnis"));
        backend.grid = shown;
        check("Get-OraGrid holt das sichtbare Ergebnis, Zeitpunkte wieder in voller Form: " + rec.out, run(h[0], rec, "Get-OraGrid")
                && rec.out.size() == 4 && rec.out.get(0).equals("OUT:Name:S | PID:N | Gestartet:D")
                && rec.out.get(1).equals("OUT:OracleServiceORCL | 4812 | 2026-12-09 03:10:00.000")
                && rec.out.get(2).equals("OUT:OracleOraDB21Home1TNSListener | 2044 | (null)"));
        final int[] token = new int[1];
        ui(() -> token[0] = bridge.offer(shown));
        check("Ein bereitgestelltes Ergebnis kommt über seine Kennung", run(h[0], rec,
                "$global:ergebnis = @(Get-OraGrid -Token " + token[0] + ")\n'$ergebnis: ' + $ergebnis.Count + ' Zeilen'")
                && rec.out.equals(Arrays.asList("OUT:$ergebnis: 3 Zeilen")));
        check("Eine unbekannte Kennung wird gemeldet", run(h[0], rec, "$global:ergebnis = @(Get-OraGrid -Token 99)")
                && rec.has("steht nicht mehr bereit"));
        check("Get-OraConnection nennt Verbindung, Benutzer und Transaktion: " + rec.out, run(h[0], rec, "Get-OraConnection")
                && rec.out.size() == 2 && rec.out.get(1).equals("OUT:DEMO lokal | demo | DEMO | PDBORCL | 21.3 | ja"));

        final int before = rec.done.size();
        ui(() -> {
            rec.out.clear();
            h[0].run("sql 'SELECT sleep FROM dual'\n'nie'", 120);
        });
        Thread.sleep(400);
        ui(() -> h[0].stop());
        check("Abbrechen während einer Abfrage: Der Auftrag endet, die Datenbank-Anweisung wird abgebrochen",
                waitFor(() -> rec.done.size() > before, 6000) && rec.last().equals("STOPPED") && !rec.has("nie")
                && waitFor(() -> !runner.isBusy(), 3000) && db.openStatements == 0);
        check("Danach arbeitet die Sitzung weiter", run(h[0], rec, "sql 'SELECT * FROM gen_1'") && rec.out.size() == 2);
        ui(() -> h[0].shutdown());
        runner.shutdown();
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ Plan-Graph

    static List<String[]> planRows() {
        List<String[]> rows = new ArrayList<String[]>();
        rows.add(new String[] {"0", null, "SELECT STATEMENT", null, null, null, null, "1210", "42", "4200", null, null, "1", null,
            null, null, null, null, "1210"});
        rows.add(new String[] {"1", "0", "HASH JOIN", null, null, null, null, "1210", "42", "4200", null, null, "1",
            "\"E\".\"START_NODE\"=\"N\".\"ID\"", null, null, null, "5242880", "1"});
        rows.add(new String[] {"2", "1", "TABLE ACCESS", "BY INDEX ROWID", "DEMO", "NETWORK_NODES", "N@SEL$1", "5", "500",
            "20000", null, null, "1", null, null, null, null, null, "1"});
        rows.add(new String[] {"3", "2", "INDEX", "RANGE SCAN", "DEMO", "NODES_PK", "N@SEL$1", "2", "500", null, null, null, "1",
            "\"N\".\"ID\">10", null, null, null, null, "1"});
        rows.add(new String[] {"4", "1", "TABLE ACCESS", "FULL", "DEMO", "NETWORK_EDGES", "E@SEL$1", "1195", "250000", "9000000",
            null, null, "1", null, "\"E\".\"LENGTH_METERS\">100", null, null, null, "2"});
        return rows;
    }

    private static void testPlan() throws Exception {
        System.out.println("Plan-Graph");
        PlanModel m = PlanModel.of(planRows());
        PlanNode root = m.getRoot();
        PlanNode join = root.getChildren().get(0);
        PlanNode full = m.getNodes().get(4);
        check("Aus den Zeilen der Plantabelle wird ein Baum", m.getNodes().size() == 5 && root.getId() == 0
                && join.getChildren().size() == 2 && full.getParent() == join && m.getNodes().get(3).getParent().getId() == 2);
        check("Lage wie im Text-Plan: je Schritt eine Zeile, Zulieferer eingerückt darunter",
                m.getColumns() == 4 && m.getRowCount() == 5 && root.getColumn() == 0 && root.getRow() == 0
                && join.getColumn() == 1 && join.getRow() == 1 && m.getNodes().get(3).getColumn() == 3
                && m.getNodes().get(3).getRow() == 3 && full.getColumn() == 2 && full.getRow() == 4);
        check("Eigene Kosten: aufgelaufene Kosten abzüglich der Zulieferer", root.getOwnCost() == 0 && join.getOwnCost() == 10
                && full.getOwnCost() == 1195 && Math.abs(m.share(full) - 1195.0 / 1210) < 1e-9);
        check("Auffällige Schritte tragen einen Hinweis: großer Tabellendurchlauf, Platzbedarf im TEMP",
                full.getWarning() != null && full.getWarning().contains("250.000 Zeilen") && join.getWarning() != null
                && join.getWarning().contains("5 MB") && m.getNodes().get(2).getWarning() == null && m.getWarningCount() == 2);
        check("Zusammenfassung: " + m.summary(), m.summary().equals("5 Schritte, Kosten 1.210, geschätzt 42 Zeilen, 2 Hinweise"));
        check("Zahlen werden lesbar gekürzt", PlanModel.count(1234567).equals("1,2 Mio.") && PlanModel.count(-1).equals("–")
                && PlanModel.bytes(9000000).equals("8,6 MB"));
        check("Ohne Zeilen gibt es keinen Plan", PlanModel.of(new ArrayList<String[]>()).isEmpty());

        final PlanView[] v = new PlanView[1];
        ui(() -> {
            v[0] = new PlanView();
            v[0].setSize(900, 500);
            v[0].showPlan("SELECT * FROM network_edges e JOIN network_nodes n ON …", planRows());
        });
        ui(() -> { });
        ui(() -> {
            PlanCanvas c = v[0].getCanvas();
            check("Gewählt ist zuerst der teuerste Schritt, seine Einzelheiten stehen darunter", c.getSelected() != null
                    && c.getSelected().getId() == 4 && v[0].getDetailText().startsWith("Schritt 4:  TABLE ACCESS FULL  auf  DEMO.NETWORK_EDGES")
                    && v[0].getDetailText().contains("Filter: \"E\".\"LENGTH_METERS\">100")
                    && v[0].getDetailText().contains("Hinweis: Vollständiger Tabellendurchlauf")
                    && v[0].getDetailText().contains("(99 % des Plans)"));
            check("Kopfzeile nennt Zusammenfassung und Anweisung", v[0].getSummaryText().startsWith("5 Schritte, Kosten 1.210")
                    && v[0].getSummaryText().contains("SELECT * FROM network_edges"));
            Rectangle r = c.bounds(c.getModel().getNodes().get(1));
            check("Ein Klick auf eine Karte wählt den Schritt", c.nodeAt(r.x + 5, r.y + 5) == c.getModel().getNodes().get(1)
                    && c.nodeAt(r.x - 10, r.y + 5) == null);
            c.select(c.getModel().getNodes().get(1));
            check("und zeigt seine Zugriffsbedingung", v[0].getDetailText().contains("Zugriff: \"E\".\"START_NODE\"=\"N\".\"ID\""));
            c.setSize(c.getPreferredSize());
            BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            c.paint(g);
            g.dispose();
            int warm = 0;
            for (int y = 0; y < img.getHeight(); y += 2) {
                for (int x = 0; x < img.getWidth(); x += 2) {
                    int rgb = img.getRGB(x, y);
                    int red = rgb >> 16 & 0xFF;
                    int green = rgb >> 8 & 0xFF;
                    int blue = rgb & 0xFF;
                    if (red > 200 && green < 120 && blue < 140) {
                        warm++;
                    }
                }
            }
            check("Der Graph zeichnet sich; der teure Schritt trägt den roten Kostenrand (" + warm + " Punkte)",
                    c.getPreferredSize().width >= 300 + 3 * 40 && warm > 20);
            c.setZoom(0.1);
            check("Die Verkleinerung hat eine Untergrenze", c.getZoom() == 0.4);
            c.setZoom(1);
            for (int i = 0; i < 10; i++) {
                wheel(c, -0.1);
            }
            check("Strg und Touchpad: zehn Zehntel einer Rastung vergrößern um eine Stufe (" + c.getZoom() + ")",
                    Math.abs(c.getZoom() - 1.1) < 1e-9);
            wheel(c, 1);
            double back = c.getZoom();
            wheel(c, -2);
            check("Ganze Rastungen am Mausrad zoomen je eine Stufe, in beide Richtungen", Math.abs(back - 1) < 1e-9
                    && Math.abs(c.getZoom() - 1.21) < 1e-9);
        });
    }

    /** So meldet Windows das Rad: ganze Rastungen und daneben der genaue Bruchteil. */
    private static void wheel(PlanCanvas c, double rotation) {
        c.dispatchEvent(new MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), InputEvent.CTRL_DOWN_MASK,
                50, 50, 50, 50, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, (int) rotation, rotation));
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class CockpitHost implements CockpitView.Host {
        SqlRunner runner;
        final List<String> scripts = new ArrayList<String>();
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
    }

    private static void testCockpit(File home) throws Exception {
        System.out.println("DBA-Cockpit");
        check("Skript zum Beenden einer Sitzung nennt SID und SERIAL# und erklärt die Folge",
                CockpitScripts.killSession("44", "811", "ALDI, sqlplus.exe").contains("ALTER SYSTEM KILL SESSION '44,811' IMMEDIATE;")
                && CockpitScripts.killSession("44", "811", "ALDI").contains("zurückgerollt")
                && CockpitScripts.killSession("17", null, "DEMO") == null && CockpitScripts.killSession("1; DROP", "2", "") == null);
        List<String[]> invalid = new ArrayList<String[]>();
        invalid.add(new String[] {"DEMO", "PACKAGE BODY", "ALT_PKG", "x"});
        invalid.add(new String[] {"ALDI", "VIEW", "V_ALT", "x"});
        invalid.add(new String[] {"PUBLIC", "SYNONYM", "S_ALT", "x"});
        String compile = CockpitScripts.compile(invalid);
        check("Skript zum Übersetzen kennt die Eigenheiten der Objektarten", compile != null
                && compile.contains("ALTER PACKAGE \"DEMO\".\"ALT_PKG\" COMPILE BODY;")
                && compile.contains("ALTER VIEW \"ALDI\".\"V_ALT\" COMPILE;")
                && compile.contains("ALTER PUBLIC SYNONYM \"S_ALT\" COMPILE;")
                && CockpitScripts.compile(new ArrayList<String[]>()) == null);
        boolean shapes = true;
        for (CockpitSection s : CockpitSection.all()) {
            shapes &= s.getColumns().length >= 4 && s.getDbaSql().startsWith("SELECT") && !s.getDbaSql().contains(";")
                    && (s.getOwnSql() == null || !s.getOwnSql().contains(";")) && s.getOwnNote() != null;
        }
        check("Acht Abschnitte (seit Phase 23 mit „Oracle Text“, seit Phase 36 mit „Benutzer“), jeder mit Abfrage und Auskunft für den Fall fehlender Rechte",
                CockpitSection.all().size() == 8 && shapes);

        final FakeDb db = new FakeDb();
        final CockpitHost host = new CockpitHost();
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            v[0].refresh();
            check("Ohne Verbindung liest das Cockpit nichts und sagt es", !v[0].isLoading()
                    && v[0].getPills().getInfo().startsWith("Nicht verbunden"));
        });
        host.runner = new SqlRunner(open(db, "DEMO lokal"));
        final int executedBefore = db.executed.size();
        ui(() -> v[0].refresh());
        check("Mit DBA-Rechten kommen alle Abschnitte aus den DBA-Sichten", waitFor(() -> !v[0].isLoading(), 6000)
                && v[0].getRows(CockpitSection.Kind.SESSIONS).size() == 3 && v[0].getRows(CockpitSection.Kind.LOCKS).size() == 1
                && v[0].getRows(CockpitSection.Kind.STORAGE).size() == 3 && v[0].getRows(CockpitSection.Kind.SEGMENTS).size() == 2
                && v[0].getRows(CockpitSection.Kind.INVALID).size() == 2 && v[0].getRows(CockpitSection.Kind.TOP_SQL).size() == 2
                && v[0].getRows(CockpitSection.Kind.TEXT).isEmpty()
                // seit Phase 26 liest „Oracle Text“ erst die DBA-Sichten; ohne Recht auf CTXSYS folgen Probe und eigene Sicht
                && !v[0].isOwnView(CockpitSection.Kind.SESSIONS) && db.executed.size() == executedBefore + 10);
        ui(() -> {
            check("Kennzahlen: " + v[0].getGaugeText(), v[0].getGaugeText().equals(
                    "Sitzungen 3 (2 aktiv), Blockiert 1, Ungültig 2, USERS 81 %, SYSTEM 4 %, TEMP 0 %"));
            boolean columns = true;
            for (CockpitSection s : CockpitSection.all()) {
                for (String[] r : v[0].getRows(s.getKind())) {
                    columns &= r.length == s.getColumns().length;
                }
            }
            check("Zeilen und Spaltenköpfe passen in jedem Abschnitt zusammen", columns);
            v[0].select(CockpitSection.Kind.STORAGE);
            ResultCursor c = v[0].getGrid().getResult();
            check("Das Grid zeigt den gewählten Abschnitt, Zahlen als Zahlen (auch „.1“ vom Treiber)", c != null
                    && c.getColumns().get(0).getName().equals("TABLESPACE") && c.getColumns().get(4).getSqlType() == Types.NUMERIC
                    && c.getRow(2)[4].getText().equals("0.1") && c.getRow(2)[4].getKind() == Cell.Kind.NUMBER
                    && !v[0].getActionButton().isVisible() && v[0].getPills().getInfo().startsWith("3 Zeilen · Stand "));
            v[0].select(CockpitSection.Kind.SESSIONS);
            v[0].runAction();
            check("Ohne gewählte Zeile entsteht kein Skript", host.scripts.isEmpty() && host.status.contains("Zeile"));
            v[0].getGrid().selectRow(1);
            v[0].runAction();
            check("„Sitzung beenden“ legt ein Skript ins Worksheet und führt nichts aus", host.scripts.size() == 1
                    && host.scripts.get(0).contains("ALTER SYSTEM KILL SESSION '44,811' IMMEDIATE;")
                    && host.scripts.get(0).contains("(ALDI, sqldeveloper64W.exe)") && !executed(db, "KILL"));
            v[0].select(CockpitSection.Kind.LOCKS);
            v[0].getGrid().selectRow(0);
            v[0].runAction();
            check("Bei Sperren zielt das Skript auf den Blockierer", host.scripts.size() == 2
                    && host.scripts.get(1).contains("KILL SESSION '31,1207'"));
            v[0].select(CockpitSection.Kind.INVALID);
            v[0].runAction();
            check("„Neu übersetzen“ nimmt alle ungültigen Objekte", host.scripts.size() == 3
                    && host.scripts.get(2).contains("ALTER VIEW \"ALDI\".\"V_ALT\" COMPILE;")
                    && host.scripts.get(2).contains("ALTER PACKAGE \"DEMO\".\"ALT_PKG\" COMPILE BODY;") && !executed(db, "COMPILE"));
            v[0].select(CockpitSection.Kind.TOP_SQL);
            v[0].getGrid().selectRow(0);
            v[0].runAction();
        });
        check("„SQL ins Worksheet“ holt den vollen Text der Anweisung", waitFor(() -> host.scripts.size() == 4, 4000)
                && host.scripts.get(3).contains("-- SQL_ID 7abc123def456") && host.scripts.get(3).contains("WHERE e.length_meters > 100"));

        db.dba = false;
        ui(() -> v[0].refresh());
        check("Ohne DBA-Rechte zeigt das Cockpit die eigene Sicht statt eines Fehlers", waitFor(() -> !v[0].isLoading(), 6000)
                && v[0].isOwnView(CockpitSection.Kind.SESSIONS) && v[0].getRows(CockpitSection.Kind.SESSIONS).size() == 1
                && v[0].getRows(CockpitSection.Kind.LOCKS).isEmpty() && v[0].getProblem(CockpitSection.Kind.LOCKS) == null
                && v[0].getRows(CockpitSection.Kind.STORAGE).size() == 1 && v[0].getRows(CockpitSection.Kind.INVALID).size() == 1
                && v[0].getRows(CockpitSection.Kind.TOP_SQL).isEmpty());
        ui(() -> {
            v[0].select(CockpitSection.Kind.LOCKS);
            check("und sagt je Abschnitt, was fehlt: " + v[0].getPills().getInfo(),
                    v[0].getPills().getInfo().equals("ohne DBA-Rechte: braucht Leserecht auf V$SESSION") && !v[0].getPills().isInfoError());
            v[0].select(CockpitSection.Kind.SESSIONS);
            v[0].getGrid().selectRow(0);
            int n = host.scripts.size();
            v[0].runAction();
            check("Ohne SERIAL# gibt es kein Skript zum Beenden", host.scripts.size() == n && host.status.contains("SERIAL#"));
            check("Automatisches Auffrischen lässt sich ein- und ausschalten", !v[0].isAuto());
            v[0].setAuto(true);
            boolean on = v[0].isAuto();
            v[0].setAuto(false);
            check("und ist danach wieder aus", on && !v[0].isAuto());
        });
        host.runner.shutdown();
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

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw7-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw7.properties");
        final MainWindow[] w = new MainWindow[1];
        final PsSession[] session = new PsSession[1];
        ui(() -> {
            session[0] = new PsSession(Collections.singletonList(Phase6SmokeTest.fake()));
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm, session[0]);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1340, 840));
            w[0].show();
            boolean all = true;
            for (String id : new String[] {"view.plan", "view.cockpit", "ps.result"}) {
                all &= w[0].getBefehle().finde(id) != null;
            }
            check("Befehle für Plan-Graph, Cockpit und „Ergebnis nach PowerShell“ sind da, ohne Tastenkonflikt", all
                    && w[0].getBefehle().tastenFehler().isEmpty() && "alt 8".equals(w[0].getBefehle().finde("view.plan").taste)
                    && "alt 9".equals(w[0].getBefehle().finde("view.cockpit").taste)
                    && "ctrl shift E".equals(w[0].getBefehle().finde("ps.result").taste));
        });
        cm.open(demo, "x".toCharArray());
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT e.*, n.name FROM network_edges e JOIN network_nodes n ON n.id = e.start_node WHERE e.length_meters > 100;\n");
            w[0].getSheets().getActive().getEditor().setCaretPosition(5);
            w[0].getBefehle().finde("run.plan").ausfuehren();
        });
        final PlanView pv = w[0].getPlanView();
        check("F10 öffnet den Plan-Graph rechts neben dem Worksheet und füllt ihn", waitFor(
                () -> w[0].getDock().isOpen(MainWindow.VIEW_PLAN) && pv.getCanvas().getModel() != null
                        && pv.getCanvas().getModel().getNodes().size() == 5, 6000)
                && w[0].getDock().getZoneOf(MainWindow.VIEW_PLAN) == DockZone.RIGHT
                && pv.getSummaryText().contains("SELECT e.*, n.name FROM network_edges"));
        check("Der Text-Plan steht weiter in der Ausgabe, die Plantabelle ist wieder aufgeräumt", waitFor(
                () -> w[0].getSheets().getActive().getOutput().getText().contains("TABLE ACCESS FULL"), 3000)
                && executed(db, "DELETE FROM PLAN_TABLE WHERE STATEMENT_ID = 'ORADEV_"));

        ui(() -> w[0].getBefehle().finde("run.statement").ausfuehren());
        check("Abfrage im Worksheet liefert ein Ergebnis", waitFor(() -> w[0].getSheets().getResultView().getResult() != null
                && w[0].getSheets().getResultView().getResult().getRowCount() == 3, 6000));
        ui(() -> w[0].getBefehle().finde("ps.result").ausfuehren());
        check("„Ergebnis nach PowerShell“ legt es als $ergebnis in die Sitzung und zeigt die Konsole", waitFor(
                () -> w[0].getConsoleView().getTranscript().contains("> Ergebnis → $ergebnis\n")
                        && w[0].getConsoleView().getTranscript().contains("\n$ergebnis: 3 Zeilen\n")
                        && !session[0].isBusy(), 8000) && w[0].getDock().isOpen(MainWindow.VIEW_CONSOLE));

        final PsScript[] ps = new PsScript[1];
        ui(() -> {
            w[0].getBefehle().finde("ps.new").ausfuehren();
            ps[0] = w[0].getPsManager().getActive();
            ps[0].getEditor().setText("Get-Demo | Out-OraGrid 'Oracle-Dienste'\n");
            w[0].getBefehle().finde("run.script").ausfuehren();
        });
        check("Out-OraGrid aus einem PowerShell-Skript füllt die Ergebnisfläche", waitFor(() -> {
            ResultCursor c = w[0].getSheets().getResultView().getResult();
            return c != null && c.getColumns().size() == 3 && c.getColumns().get(0).getName().equals("Name")
                    && c.getRowCount() == 3 && !session[0].isBusy();
        }, 8000) && w[0].getStatusBar().getMessage().contains("PS 1"));
        ui(() -> {
            ps[0].getEditor().setText("sql 'UPDATE network_edges SET bemerkung = NULL'\n");
            w[0].getBefehle().finde("run.script").ausfuehren();
        });
        check("Eine Änderung aus PowerShell zeigt sich am Worksheet als offene Transaktion", waitFor(
                () -> "offene Transaktion".equals(w[0].getSheets().getWorksheets().get(0).getStateText()) && !session[0].isBusy(), 8000)
                && w[0].getConsoleView().getTranscript().contains("2 Zeilen aktualisiert"));

        ui(() -> w[0].getBefehle().finde("view.cockpit").ausfuehren());
        final CockpitView cv = w[0].getCockpitView();
        check("Alt+9 öffnet das Cockpit in der Mitte und liest sofort", waitFor(() -> w[0].getDock().isOpen(MainWindow.VIEW_COCKPIT)
                && !cv.isLoading() && cv.getRows(CockpitSection.Kind.SESSIONS).size() == 3, 6000)
                && w[0].getDock().getZoneOf(MainWindow.VIEW_COCKPIT) == DockZone.CENTER
                && cv.getGaugeText().startsWith("Sitzungen 3 (2 aktiv), Blockiert 1, Ungültig 2"));
        final int sheetsBefore = w[0].getSheets().getWorksheets().size();
        ui(() -> {
            cv.select(CockpitSection.Kind.INVALID);
            cv.runAction();
        });
        check("Ein Cockpit-Skript landet in einem neuen Worksheet und läuft nicht von selbst", waitFor(
                () -> w[0].getSheets().getWorksheets().size() == sheetsBefore + 1, 3000)
                && w[0].getSheets().getActive().getEditor().getText().contains("ALTER PACKAGE \"DEMO\".\"ALT_PKG\" COMPILE BODY;")
                && !executed(db, "COMPILE") && w[0].getStatusBar().getMessage().contains("läuft erst, wenn du es ausführst"));
        ui(() -> w[0].shutdown());
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Plan-Graph und Cockpit werden für den nächsten Start gemerkt", saved.contains("view.plan.open=1")
                && saved.contains("view.cockpit.open=1"));
    }
}
