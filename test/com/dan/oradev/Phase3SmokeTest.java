package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.sql.CompileUnit;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 3 (Schemabaum, Objektansichten, PL/SQL-Compile).
 * Läuft ohne Datenbank gegen {@link FakeDb}: geprüft werden die Abläufe des
 * Werkzeugs, nicht, ob Oracle die Katalogabfragen so beantwortet.
 */
public final class Phase3SmokeTest {

    private static int passed;
    private static int failed;

    private Phase3SmokeTest() { }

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

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test3").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testNames();
        testCompileRun();
        testTree(home);
        testObjectViews();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Namen, Einheiten, Katalog

    private static void testNames() {
        System.out.println("Namen und Katalogabfragen");
        check("Literal verdoppelt das Hochkomma", Sql.lit("O'Brien").equals("'O''Brien'"));
        check("Name wird in Anführungszeichen gesetzt, mit Besitzer davor",
                Sql.name("Ab\"c").equals("\"Ab\"\"c\"") && Sql.ident("OGP", "NETWORK_EDGES").equals("\"OGP\".\"NETWORK_EDGES\""));

        CompileUnit u = CompileUnit.parse("create or replace\n  package body ogp.ogp_api as\nbegin null; end;");
        check("Einheit mit Besitzer: Art, Besitzer, Name", u != null && u.getType().equals("PACKAGE BODY")
                && "OGP".equals(u.getOwner()) && u.getName().equals("OGP_API"));
        CompileUnit q = CompileUnit.parse("CREATE OR REPLACE EDITIONABLE TRIGGER \"Trg_1\" BEFORE INSERT ON t BEGIN NULL; END;");
        check("Name in Anführungszeichen behält seine Schreibweise", q != null && q.getType().equals("TRIGGER")
                && q.getOwner() == null && q.getName().equals("Trg_1"));
        check("Keine Einheit: Tabelle, View, anonymer Block", CompileUnit.parse("create table t (a number)") == null
                && CompileUnit.parse("create or replace view v as select 1 from dual") == null
                && CompileUnit.parse("begin null; end;") == null);
        String src = "CREATE OR REPLACE PROCEDURE p IS\nBEGIN\n  fehler;\nEND;";
        CompileUnit p = CompileUnit.parse(src);
        check("Zeile 3, Spalte 3 der Datenbank zeigt auf das Wort im Text",
                src.startsWith("fehler", p.offsetOf(src, 3, 3)) && src.startsWith("PROCEDURE", p.offsetOf(src, 1, 1)));
        check("Zeile hinter dem Ende landet am Ende statt im Fehler", p.offsetOf(src, 40, 1) == src.length());
        check("Fehlerabfrage nimmt das aktuelle Schema, wenn die Anweisung keines nennt",
                p.errorsSql().contains("SYS_CONTEXT('USERENV','CURRENT_SCHEMA')") && p.errorsSql().contains("'PROCEDURE'")
                && u.errorsSql().contains("owner = 'OGP'") && u.errorsSql().contains("'PACKAGE BODY'"));

        check("Elf Objektarten, Tabellen zuerst", Catalog.CATEGORIES.length == 11
                && Catalog.CATEGORIES[0][0].equals("TABLE") && Catalog.CATEGORIES[0][1].equals("Tabellen"));
        check("Tabellenartig und Quelltextartig getrennt", Catalog.isRelation("MATERIALIZED VIEW")
                && !Catalog.isRelation("PACKAGE") && Catalog.isSource("TRIGGER") && !Catalog.isSource("SEQUENCE"));
        String t = Catalog.objectsSql("OGP", "TABLE");
        String k = Catalog.objectsSql("O'X", "PACKAGE");
        check("Tabellenabfrage: Geometrie-Kennzeichen, keine Sekundärobjekte, kein Papierkorb, keine MVs doppelt",
                t.contains("SDO_GEOMETRY") && t.contains("secondary = 'N'") && t.contains("BIN$") && t.contains("all_mviews"));
        check("Package-Abfrage: Status aus Spezifikation und Body, Besitzer als Literal",
                k.contains("'PACKAGE BODY'") && k.contains("MIN(b.status)") && k.contains("'O''X'") && !k.contains("all_mviews"));
        check("DDL-Abfrage übersetzt die Objektart für DBMS_METADATA",
                Catalog.ddlSql("OGP", "OGP_API", "PACKAGE").contains("'PACKAGE_SPEC'")
                && Catalog.ddlSql("OGP", "MV", "MATERIALIZED VIEW").contains("'MATERIALIZED_VIEW'")
                && Catalog.ddlSql("OGP", "T", "TABLE").contains("GET_DDL('TABLE', 'T', 'OGP')"));
        check("Datenabfrage setzt den Namen in Anführungszeichen",
                Catalog.dataSql("OGP", "Mixed Case").equals("SELECT * FROM \"OGP\".\"Mixed Case\""));

        CatalogNode cat = new CatalogNode(CatalogNode.Kind.CATEGORY, "p1", "OGP", "TABLE", "Tabellen");
        CatalogNode obj = new CatalogNode(CatalogNode.Kind.OBJECT, "p1", "OGP", "TABLE", "NETWORK_EDGES");
        boolean before = cat.label().equals("Tabellen");
        cat.setCount(12);
        check("Sammelknoten zeigt die Anzahl erst nach dem Laden", before && cat.label().equals("Tabellen (12)"));
        check("Schlüssel eines Objekts ist je Verbindung eindeutig", obj.key().equals("p1:OGP.TABLE.NETWORK_EDGES")
                && obj.label().equals("NETWORK_EDGES"));

        PillBar bar = new PillBar();
        final List<Integer> picked = new ArrayList<Integer>();
        bar.setListener(picked::add);
        bar.addPill("Spalten");
        bar.addPill("Daten");
        bar.select(1);
        bar.select(1);
        bar.setInfo("lädt …", false);
        check("Abschnittsleiste meldet die Auswahl genau einmal", bar.getPillCount() == 2 && bar.getSelected() == 1
                && picked.equals(Arrays.asList(1)) && bar.getInfo().equals("lädt …") && !bar.isInfoError());
    }

    // ------------------------------------------------------------------ Kompilieren im Runner

    private static final class Rec implements RunListener {
        final List<String> log = new ArrayList<String>();
        final List<OraError> errors = new ArrayList<OraError>();
        boolean finished;

        @Override
        public void statementStarted(SqlStatement s, int index, int total) { }

        @Override
        public void message(Tone tone, String text) {
            log.add(tone + ":" + text);
        }

        @Override
        public void resultSet(ResultCursor cursor) { }

        @Override
        public void statementFailed(SqlStatement s, OraError error) {
            errors.add(error);
        }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

        @Override
        public void finished(int statements, int errs, long millis, boolean cancelled) {
            finished = true;
        }
    }

    private static Rec run(final SqlRunner runner, final String text) throws Exception {
        final Rec rec = new Rec();
        ui(() -> runner.run(rec, SqlScriptSplitter.split(text), true, rec));
        waitFor(() -> rec.finished, 5000);
        return rec;
    }

    private static void testCompileRun() throws Exception {
        System.out.println("Kompilieren");
        final FakeDb db = new FakeDb();
        ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        OraSession session = mgr.open(profile("DEMO", "demo"), "x".toCharArray());
        final SqlRunner runner = new SqlRunner(session);

        String good = "CREATE OR REPLACE PROCEDURE p_sync IS\nBEGIN\n  NULL;\nEND p_sync;\n/\n";
        Rec ok = run(runner, good);
        check("Fehlerfreie Einheit meldet „kompiliert“ und fragt die Fehlerliste ab", ok.errors.isEmpty()
                && ok.log.toString().contains("PROCEDURE P_SYNC kompiliert") && db.executed.toString().contains("all_errors"));

        String bad = "CREATE OR REPLACE PROCEDURE p_sync IS\nBEGIN\n    fehler;\nEND p_sync;\n/\n";
        Rec err = run(runner, bad);
        OraError e = err.errors.isEmpty() ? null : err.errors.get(0);
        check("Einheit mit Fehlern gilt als fehlgeschlagen, obwohl die Datenbank sie angelegt hat", e != null
                && e.getCode() == 24344 && e.getMessage().contains("PROCEDURE P_SYNC mit Kompilierfehlern")
                && !err.log.toString().contains("kompiliert"));
        check("Zwei Fehlerzeilen mit Zeile, Spalte und Text", e != null && e.getDetails().size() == 2
                && e.getDetails().get(0).getLine() == 3 && e.getDetails().get(0).getColumn() == 5
                && e.getDetails().get(0).getText().startsWith("PLS-00201")
                && e.getDetails().get(0).toString().startsWith("Zeile 3, Spalte 5: PLS-00201"));
        check("Fehlerstelle zeigt in der Anweisung auf das Wort", e != null
                && bad.startsWith("fehler", e.getDetails().get(0).getOffset()) && e.getPosition() == e.getDetails().get(0).getOffset());

        Rec plain = run(runner, "CREATE TABLE t_fehler (a NUMBER);");
        check("Gewöhnliche DDL fragt keine Kompilierfehler ab", plain.errors.isEmpty()
                && !plain.log.toString().contains("kompiliert"));

        final List<String[]> got = new ArrayList<String[]>();
        ui(() -> runner.query(Catalog.usersSql(), 3, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                got.addAll(rows);
            }

            @Override
            public void failed(OraError error) { }
        }));
        check("Katalogabfrage liefert Textzeilen und hält die Obergrenze ein", waitFor(() -> got.size() == 3, 4000)
                && got.get(0)[0].equals("COLOR_ADMIN") && got.get(0)[1].equals("N"));
        final OraError[] qe = new OraError[1];
        ui(() -> runner.query("SELECT * FROM fehler", 10, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) { }

            @Override
            public void failed(OraError error) {
                qe[0] = error;
            }
        }));
        check("Fehler einer Katalogabfrage kommt als Fehler an", waitFor(() -> qe[0] != null, 4000)
                && qe[0].getCode() == 942);
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Schemabaum

    private static ConnectionsView.CatalogLoader loader(final SqlRunner[] runner, final List<String> asked) {
        return (profileId, sql, callback) -> {
            if (!sql.startsWith("SELECT 'CTX_INDEX' AS art")) {
                asked.add(sql);   // die Frage nach Oracle Text (Phase 21) zählt hier nicht mit
            }
            if (runner[0] == null) {
                callback.failed("Nicht verbunden");
                return;
            }
            runner[0].query(sql, 20000, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    callback.rows(rows);
                }

                @Override
                public void failed(OraError error) {
                    callback.failed(error.firstLine());
                }
            });
        };
    }

    private static void testTree(File home) throws Exception {
        System.out.println("Schemabaum");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "tree-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        final ConnectionProfile other = profile("Zweite", "ogp");
        store.save(demo);
        store.save(other);
        final String id = demo.getId();
        final ConnectionsView[] view = new ConnectionsView[1];
        final SqlRunner[] runner = new SqlRunner[1];
        final List<String> asked = new ArrayList<String>();
        final List<String> opened = new ArrayList<String>();

        ui(() -> {
            view[0] = new ConnectionsView(store, mgr);
            view[0].setCatalogLoader(loader(runner, asked));
            view[0].setSize(320, 700);
            check("Nicht verbundene Verbindung hat keine Kinder", view[0].getProfileCount() == 2
                    && view[0].childLabels(id).isEmpty());
        });
        final OraSession session = mgr.open(demo, "x".toCharArray());
        runner[0] = new SqlRunner(session);
        ui(() -> {
            List<String> kids = view[0].childLabels(id);
            check("Nach dem Verbinden: elf Objektarten und „Andere Benutzer“, noch ohne Abfrage: " + kids,
                    kids.size() == 12 && kids.get(0).equals("Tabellen") && kids.get(4).equals("Packages")
                    && kids.get(11).equals("Andere Benutzer") && asked.isEmpty());
            check("Die andere Verbindung bleibt ohne Kinder", view[0].childLabels(other.getId()).isEmpty());
            view[0].expand(id, "Tabellen");
        });
        check("Aufklappen lädt die Tabellen und zählt sie", waitFor(
                () -> view[0].childLabels(id, "Tabellen").equals(Arrays.asList("FAHRPLAN", "NETWORK_EDGES", "NETWORK_NODES")),
                4000) && view[0].childLabels(id).get(0).equals("Tabellen (3)") && asked.size() == 1
                && asked.get(0).contains("'DEMO'") && asked.get(0).contains("'TABLE'"));
        ui(() -> {
            CatalogNode edges = view[0].find(id, "Tabellen", "NETWORK_EDGES");
            CatalogNode plan = view[0].find(id, "Tabellen", "FAHRPLAN");
            check("Tabelle mit Geometriespalte ist gekennzeichnet, die ohne nicht", edges != null && edges.isSpatial()
                    && plan != null && !plan.isSpatial() && edges.getKind() == CatalogNode.Kind.OBJECT
                    && edges.getOwner().equals("DEMO") && edges.getType().equals("TABLE"));
            view[0].expand(id, "Tabellen");
            view[0].expand(id, "Packages");
            view[0].expand(id, "Sequenzen");
        });
        check("Erneutes Aufklappen fragt nicht noch einmal; ungültiges Package ist markiert", waitFor(
                () -> view[0].childLabels(id, "Packages").size() == 2, 4000)
                && view[0].find(id, "Packages", "ALT_PKG").isInvalid() && !view[0].find(id, "Packages", "OGP_API").isInvalid()
                && asked.size() == 3);
        check("Leere Objektart zeigt „keine“ und die Anzahl 0", waitFor(
                () -> view[0].childLabels(id, "Sequenzen").equals(Arrays.asList("keine")), 4000)
                && view[0].childLabels(id).get(9).equals("Sequenzen (0)"));

        ui(() -> view[0].expand(id, "Andere Benutzer"));
        check("Andere Benutzer: ohne das eigene Schema, Oracle-eigene zuletzt", waitFor(
                () -> view[0].childLabels(id, "Andere Benutzer").equals(Arrays.asList("COLOR_ADMIN", "OGP", "MDSYS", "SYS")),
                4000) && view[0].find(id, "Andere Benutzer", "MDSYS").isMaintained()
                && !view[0].find(id, "Andere Benutzer", "OGP").isMaintained());
        final int before = asked.size();
        ui(() -> {
            view[0].expand(id, "Andere Benutzer", "OGP");
            check("Schema aufklappen zeigt dessen Objektarten ohne Abfrage",
                    view[0].childLabels(id, "Andere Benutzer", "OGP").size() == 11 && asked.size() == before);
            view[0].expand(id, "Andere Benutzer", "OGP", "Views");
        });
        check("Objekte eines fremden Schemas werden mit dessen Namen abgefragt", waitFor(
                () -> view[0].childLabels(id, "Andere Benutzer", "OGP", "Views").equals(Arrays.asList("V_TEMPO30")), 4000)
                && asked.get(asked.size() - 1).contains("'OGP'")
                && view[0].find(id, "Andere Benutzer", "OGP", "Views", "V_TEMPO30").getOwner().equals("OGP"));

        ui(() -> {
            view[0].setActions(new ConnectionsView.Actions() {
                @Override
                public void newConnection() { }

                @Override
                public void editConnection(ConnectionProfile p) { }

                @Override
                public void deleteConnection(ConnectionProfile p) { }

                @Override
                public void connect(ConnectionProfile p) { }

                @Override
                public void disconnect(ConnectionProfile p) { }

                @Override
                public void openObject(CatalogNode node) {
                    opened.add(node.key());
                }

                @Override
                public void insertText(String text) { }
            });
        });
        demo.setName("DEMO umbenannt");
        store.save(demo);
        ui(() -> {
            view[0].refresh();
            check("Auffrischen der Profile lässt den geladenen Schemabaum stehen",
                    view[0].childLabels(id, "Tabellen").size() == 3 && view[0].childLabels(id).get(0).equals("Tabellen (3)")
                    && view[0].childLabels(id, "Andere Benutzer").size() == 4);
        });
        store.save(profile("Dritte", "x"));
        ui(() -> {
            view[0].refresh();
            check("Neues Profil kommt dazu, der Schemabaum bleibt", view[0].getProfileCount() == 3
                    && view[0].childLabels(id, "Tabellen").size() == 3);
        });

        ui(() -> {
            runner[0].shutdown();
            runner[0] = null;
            view[0].expand(id, "Views");
        });
        check("Fehlgeschlagenes Laden zeigt die Meldung im Baum", waitFor(
                () -> view[0].childLabels(id, "Views").equals(Arrays.asList("Nicht verbunden")), 4000)
                && !view[0].find(id, "Views").isLoaded());
        mgr.close(session);
        ui(() -> check("Trennen räumt den Schemabaum ab", view[0].childLabels(id).isEmpty()
                && view[0].getProfileCount() == 3));
    }

    // ------------------------------------------------------------------ Objektansichten

    private static final class Status implements ObjectView.Host {
        String last = "";

        @Override
        public void status(String text) {
            last = text;
        }
    }

    private static void testObjectViews() throws Exception {
        System.out.println("Objektansichten");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        final String id = demo.getId();
        final OraSession session = mgr.open(demo, "x".toCharArray());
        final SqlRunner runner = new SqlRunner(session);
        final Status status = new Status();
        final DockPane[] dock = new DockPane[1];
        final ObjectViews[] views = new ObjectViews[1];
        final ObjectView[] v = new ObjectView[6];
        final CatalogNode table = new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "TABLE", "NETWORK_EDGES");
        final CatalogNode viewNode = new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "VIEW", "V_TEMPO30");
        final CatalogNode pkg = new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "PACKAGE", "OGP_API");
        final CatalogNode old = new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "PACKAGE", "ALT_PKG");
        final CatalogNode foreign = new CatalogNode(CatalogNode.Kind.OBJECT, id, "OGP", "PROCEDURE", "P_SYNC");
        final CatalogNode seq = new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "SEQUENCE", "SEQ_EDGE");

        ui(() -> {
            dock[0] = new DockPane();
            dock[0].setSize(1200, 700);
            views[0] = new ObjectViews(dock[0], mgr, profileId -> profileId.equals(id) ? runner : null, status);
            check("Sammelknoten lässt sich nicht öffnen", views[0].open(new CatalogNode(CatalogNode.Kind.CATEGORY, id,
                    "DEMO", "TABLE", "Tabellen")) == null && views[0].getOpenCount() == 0);
            v[0] = views[0].open(table);
            // seit Phase 16 mit dem Abschnitt „Profil“ hinter „Daten“
            check("Tabelle öffnet in der Mitte mit sechs Abschnitten", v[0] != null && dock[0].isOpen(v[0].getId())
                    && dock[0].getZoneOf(v[0].getId()) == DockZone.CENTER && v[0].getPills().getPillCount() == 6
                    && v[0].getPills().getLabel(0).equals("Spalten") && v[0].getPills().getLabel(2).equals("Profil")
                    && v[0].getPills().getLabel(5).equals("DDL")
                    && dock[0].getViewTitle(v[0].getId()).equals("NETWORK_EDGES") && status.last.contains("Tabelle"));
            check("Zweites Öffnen holt dieselbe Ansicht nach vorn", views[0].open(table) == v[0]
                    && views[0].getOpenCount() == 1 && views[0].getActive() == v[0]);
        });
        check("Spalten kommen aus dem Katalog, mit deutschen Überschriften", waitFor(() -> {
            ResultCursor c = v[0].getCurrentResult();
            return c != null && c.getRowCount() == 4;
        }, 4000) && v[0].getCurrentResult().getColumns().get(1).getName().equals("Spalte")
                && v[0].getCurrentResult().getRow(3)[2].getText().equals("SDO_GEOMETRY")
                && v[0].getPills().getInfo().equals("DEMO.NETWORK_EDGES"));
        final int stmts = db.executed.size();
        ui(() -> check("Abschnitt Daten wählen", v[0].select("Daten") && !v[0].isSourceShowing()));
        check("Daten: SELECT mit Namen in Anführungszeichen, erst beim Anwählen geladen", waitFor(
                () -> v[0].getCurrentResult() != null && v[0].getCurrentResult().getRowCount() == 3, 4000)
                && db.executed.size() == stmts + 1
                && db.executed.get(stmts).equals("SELECT * FROM \"DEMO\".\"NETWORK_EDGES\""));
        ui(() -> v[0].select("Indizes"));
        check("Indizes zeigen den Spatial-Index mit Indextyp", waitFor(
                () -> v[0].getCurrentResult() != null && v[0].getCurrentResult().getRowCount() == 2, 4000)
                && v[0].getCurrentResult().getRow(1)[4].getText().equals("MDSYS.SPATIAL_INDEX_V2"));
        ui(() -> v[0].select("DDL"));
        check("DDL aus DBMS_METADATA, gestutzt und nur lesend", waitFor(
                () -> v[0].getCurrentEditor() != null && v[0].getCurrentEditor().getText().startsWith("CREATE TABLE"), 4000)
                && !v[0].getCurrentEditor().isEditable() && !v[0].isSourceShowing()
                && db.executed.get(db.executed.size() - 1).contains("GET_DDL('TABLE', 'NETWORK_EDGES', 'DEMO')"));
        final int loaded = db.executed.size();
        ui(() -> {
            v[0].select("Spalten");
            check("Schon geladener Abschnitt wird beim Zurückwechseln nicht neu abgefragt",
                    v[0].getCurrentResult() != null && v[0].getCurrentResult().getRowCount() == 4
                    && v[0].getPills().getInfo().equals("DEMO.NETWORK_EDGES"));
            v[0].refresh();
        });
        check("„Neu laden“ fragt den sichtbaren Abschnitt erneut ab", waitFor(
                () -> db.executed.size() == loaded + 1 && v[0].getCurrentResult() != null
                        && v[0].getCurrentResult().getRowCount() == 4, 4000));

        ui(() -> {
            v[1] = views[0].open(viewNode);
            v[5] = views[0].open(seq);
            check("View hat Spalten, Daten, Profil, DDL; Sequenz nur DDL", v[1].getPills().getPillCount() == 4
                    && v[1].getPills().getLabel(3).equals("DDL") && v[5].getPills().getPillCount() == 1);
            v[2] = views[0].open(pkg);
            check("Package hat Spezifikation und Body", v[2].getPills().getPillCount() == 2
                    && v[2].getPills().getLabel(1).equals("Body") && v[2].isSourceShowing());
        });
        check("Quelltext wird aus ALL_SOURCE zusammengesetzt und ist im eigenen Schema bearbeitbar", waitFor(
                () -> v[2].getCurrentEditor().getText().equals(
                        "CREATE OR REPLACE PACKAGE ogp_api AS\n  PROCEDURE sync;\nEND ogp_api;\n/\n"), 4000)
                && v[2].getCurrentEditor().isEditable() && v[2].getPills().getInfo().equals("Strg+Enter kompiliert"));

        ui(() -> {
            v[2].getCurrentEditor().setText("CREATE OR REPLACE PACKAGE ogp_api AS\n  PROCEDURE sync;\n    fehler;\nEND ogp_api;\n/\n");
            v[2].compile();
        });
        check("Kompilieren mit Fehlern: Liste mit zwei Einträgen, Zeile 3 markiert", waitFor(
                () -> v[2].getCurrentErrors().size() == 2, 4000)
                && v[2].getCurrentErrors().get(0).startsWith("Zeile 3, Spalte 5: PLS-00201")
                && v[2].getCurrentEditor().getErrorLine() == 3 && v[2].getPills().isInfoError()
                && v[2].getPills().getInfo().equals("2 Kompilierfehler") && status.last.equals("DEMO.OGP_API: Kompilierfehler"));
        check("Abgeschickt wird nur die Einheit, ohne den Schrägstrich",
                db.executed.toString().contains("PROCEDURE sync;\n    fehler;\nEND ogp_api;,")
                || db.executed.get(db.executed.size() - 2).endsWith("END ogp_api;"));
        ui(() -> {
            v[2].getCurrentEditor().setText("CREATE OR REPLACE PACKAGE ogp_api AS\n  PROCEDURE sync;\nEND ogp_api;\n/\n");
            v[2].compile();
        });
        check("Nach der Korrektur: Liste leer, Markierung weg, Erfolg gemeldet", waitFor(
                () -> v[2].getPills().getInfo().equals("Kompiliert ohne Fehler"), 4000)
                && v[2].getCurrentErrors().isEmpty() && v[2].getCurrentEditor().getErrorLine() == 0
                && !v[2].getPills().isInfoError() && status.last.equals("DEMO.OGP_API: kompiliert"));

        final Rec dml = new Rec();
        ui(() -> runner.run(dml, SqlScriptSplitter.split("UPDATE t SET a = 1"), false, dml));
        waitFor(() -> dml.finished, 4000);
        final int beforeGuard = db.executed.size();
        ui(() -> {
            v[2].compile();
            check("Offene Transaktion: Kompilieren wird abgelehnt statt sie festzuschreiben",
                    runner.hasOpenTransaction() && v[2].getPills().isInfoError()
                    && v[2].getPills().getInfo().startsWith("Offene Transaktion") && db.executed.size() == beforeGuard
                    && status.last.startsWith("Nicht kompiliert"));
            runner.rollback(new Rec());
        });
        waitFor(() -> !runner.hasOpenTransaction(), 4000);
        ui(() -> v[2].compile());
        check("Nach dem Rollback geht Kompilieren wieder", waitFor(
                () -> v[2].getPills().getInfo().equals("Kompiliert ohne Fehler"), 4000) && db.executed.size() > beforeGuard);

        ui(() -> v[2].select("Body"));
        check("Body ist ein eigener Abschnitt mit eigenem Quelltext", waitFor(
                () -> v[2].getCurrentEditor().getText().startsWith("CREATE OR REPLACE PACKAGE BODY ogp_api AS\n"), 4000)
                && v[2].getCurrentEditor().getText().endsWith("END ogp_api;\n/\n"));

        ui(() -> {
            v[3] = views[0].open(old);
            v[3].select("Body");
        });
        check("Fehlender Body: Hinweis, leer, nicht bearbeitbar, kein Kompilieren", waitFor(
                () -> v[3].getPills().getInfo().startsWith("Kein Body"), 4000)
                && v[3].getCurrentEditor().getText().isEmpty() && !v[3].getCurrentEditor().isEditable());
        ui(() -> v[4] = views[0].open(foreign));
        check("Fremdes Schema: Quelltext nur lesend, mit Begründung", waitFor(
                () -> v[4].getCurrentEditor().getText().startsWith("CREATE OR REPLACE PROCEDURE p_sync IS"), 4000)
                && !v[4].getCurrentEditor().isEditable() && v[4].getPills().getInfo().startsWith("Nur lesend: gehört OGP"));
        final int beforeForeign = db.executed.size();
        ui(() -> {
            v[4].compile();
            check("Kompilieren im fremden Schema schickt nichts ab", db.executed.size() == beforeForeign
                    && status.last.equals("Nur lesend: OGP.P_SYNC"));
            check("Sechs Ansichten offen, die zuletzt geöffnete ist aktiv", views[0].getOpenCount() == 6
                    && views[0].getActive() == v[4]);
            dock[0].removeView(v[4].getId());
            check("Schließen meldet die Ansicht ab", views[0].getOpenCount() == 5 && views[0].getActive() != v[4]);
        });
        mgr.close(session);
        ui(() -> check("Trennen schließt die Objektansichten der Verbindung", views[0].getOpenCount() == 0
                && !dock[0].isOpen(v[0].getId()) && views[0].open(table) == null
                && status.last.startsWith("Nicht verbunden")));
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw3-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final File sf = new File(home, "mw3.properties");
        final MainWindow[] w = new MainWindow[1];
        final ObjectView[] ov = new ObjectView[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
            check("Befehle „Kompilieren“ und „Objekt neu laden“ sind registriert, ohne Tastenkonflikt",
                    w[0].getBefehle().finde("run.compile") != null && w[0].getBefehle().finde("obj.refresh") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
        });
        mgr.open(demo, "x".toCharArray());
        final ConnectionsView tree = w[0].getConnectionsView();
        check("Verbinden hängt den Schemabaum ein und lädt die Objektnamen für den Editor", waitFor(
                () -> tree.childLabels(id).size() == 12 && db.executed.toString().contains("IN ('TABLE','VIEW')"), 4000));
        ui(() -> tree.expand(id, "Packages"));
        check("Baum lädt über die Sitzung des Hauptfensters", waitFor(
                () -> tree.childLabels(id, "Packages").size() == 2, 4000));
        ui(() -> {
            w[0].openObject(tree.find(id, "Packages", "OGP_API"));
            ov[0] = w[0].getObjects().getActive();
            check("Objekt aus dem Baum öffnet als Ansicht in der Mitte", ov[0] != null && w[0].getDock().isOpen(ov[0].getId())
                    && w[0].getDock().getZoneOf(ov[0].getId()) == DockZone.CENTER);
        });
        check("Quelltext geladen", ov[0] != null && waitFor(
                () -> ov[0].getCurrentEditor().getText().startsWith("CREATE OR REPLACE PACKAGE ogp_api"), 4000));
        final int n = db.executed.size();
        ui(() -> w[0].getBefehle().finde("run.statement").ausfuehren());
        check("„Anweisung ausführen“ kompiliert, wenn ein Quelltext vorn liegt", waitFor(
                () -> ov[0].getPills().getInfo().equals("Kompiliert ohne Fehler"), 4000)
                && db.executed.get(n).startsWith("CREATE OR REPLACE PACKAGE ogp_api")
                && w[0].getStatusBar().getMessage().equals("DEMO.OGP_API: kompiliert"));
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT *\n  FROM DEMO.NETWORK_EDGES;\n");
            check("Liegt ein Worksheet vorn, gibt es keine aktive Objektansicht; Text aus dem Baum landet im Worksheet",
                    w[0].getObjects().getActive() == null
                    && w[0].getSheets().getActive().getEditor().getText().contains("FROM DEMO.NETWORK_EDGES"));
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Dann führt derselbe Befehl im Worksheet aus", waitFor(() -> {
            ResultCursor c = w[0].getSheets().getResultView().getResult();
            return c != null && c.getRowCount() == 3;
        }, 4000));
        ui(() -> {
            check("Die Objektansicht ist beim Beenden noch offen", w[0].getObjects().getOpenCount() == 1);
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        check("Objektansichten werden nicht in den Einstellungen gemerkt", saved.contains("dock.zone.")
                && !saved.contains("obj") && !saved.contains("OGP_API"));
    }
}
