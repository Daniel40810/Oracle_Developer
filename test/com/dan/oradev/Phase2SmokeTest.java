package com.dan.oradev;

import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.editor.OraSqlTokenizer;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import javax.swing.Action;
import javax.swing.SwingUtilities;
import javax.swing.text.AttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Smoke-Test für Phase 2 (Worksheet). Läuft ohne Datenbank gegen
 * {@link FakeDb}; geprüft werden damit die Abläufe des Werkzeugs, nicht das
 * Verhalten von Oracle. Für die echte Datenbank gibt es {@link Phase2DbCheck}.
 */
public final class Phase2SmokeTest {

    private static int passed;
    private static int failed;

    private Phase2SmokeTest() { }

    /** Ob eine ausgeführte Anweisung so beginnt und so endet (die Kennung des Plans dazwischen wechselt). */
    private static boolean executedLike(FakeDb db, String start, String end) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.startsWith(start) && s.endsWith(end)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    /** Bedingung, auf die gewartet wird. */
    private interface Cond {
        boolean ok();
    }

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    /** Ohne sichtbares Fenster legt Swing nicht von selbst aus; hier von Hand, Ebene für Ebene. */
    private static void layoutTree(java.awt.Component c) {
        c.doLayout();
        if (c instanceof java.awt.Container) {
            for (java.awt.Component child : ((java.awt.Container) c).getComponents()) {
                layoutTree(child);
            }
        }
    }

    /** Wartet, bis die Bedingung auf dem EDT gilt (höchstens die angegebene Zeit). */
    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(new Runnable() {
                @Override
                public void run() {
                    ok[0] = c.ok();
                }
            });
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test2").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testSplitter();
        testTokenizer();
        testHistory(home);
        testRunner(home);
        testEditor();
        testWorksheets(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Zerleger

    private static void testSplitter() {
        System.out.println("Skript zerlegen");
        String src = "-- Kopf\nSELECT 'a;b', q'[x';y]' FROM dual;\n\nset serveroutput on\nSET TRANSACTION READ ONLY;\n"
                + "PROMPT Hallo; Welt\ncreate or replace package body p as\nbegin\n  null; -- ;\n  x('/');\nend;\n/\n"
                + "insert into t values (1)\n/\nBEGIN\n  x := 1 / 2;\nEND;\n/\nexec p(1);\n"
                + "update t set a = 1 where b = ';' /* ; */ ; commit;\nWITH q AS (SELECT 1 FROM dual) SELECT * FROM q\n";
        List<SqlStatement> l = SqlScriptSplitter.split(src);
        List<String> kinds = new ArrayList<String>();
        for (SqlStatement s : l) {
            kinds.add(s.getKind().name());
        }
        check("Elf Anweisungen in der richtigen Art: " + kinds, kinds.equals(Arrays.asList("QUERY", "SQLPLUS", "DDL",
                "SQLPLUS", "DDL", "DML", "PLSQL", "SQLPLUS", "DML", "TCL", "QUERY")));
        check("Semikolon in Zeichenkette und q-Quote trennt nicht",
                l.get(0).getText().equals("SELECT 'a;b', q'[x';y]' FROM dual"));
        check("SET SERVEROUTPUT ist SQL*Plus, SET TRANSACTION ist SQL", l.get(1).getKind() == SqlStatement.Kind.SQLPLUS
                && l.get(2).getText().equals("SET TRANSACTION READ ONLY"));
        check("PL/SQL-Einheit reicht bis zum Schrägstrich und behält ihre Semikolons",
                l.get(4).getText().endsWith("end;") && l.get(4).getVerb().equals("CREATE PACKAGE BODY"));
        check("Schrägstrich beendet auch SQL ohne Semikolon", l.get(5).getText().equals("insert into t values (1)"));
        check("Division im Block ist kein Abschluss", l.get(6).getText().equals("BEGIN\n  x := 1 / 2;\nEND;"));
        check("Semikolon in Kommentar trennt nicht", l.get(8).getText().equals("update t set a = 1 where b = ';' /* ; */"));
        check("Letzte Anweisung ohne Abschluss wird erkannt", l.get(10).getKind() == SqlStatement.Kind.QUERY
                && l.get(10).getText().startsWith("WITH q"));
        boolean offsets = true;
        for (SqlStatement s : l) {
            offsets &= src.startsWith(s.getText(), s.getStart()) && s.getEnd() <= src.length() && s.getEnd() > s.getStart();
        }
        check("Jede Anweisung steht an ihrer gemeldeten Stelle im Quelltext", offsets);
        int caret = src.indexOf("x := 1");
        check("Anweisung an der Schreibmarke", SqlScriptSplitter.statementAt(l, caret) == l.get(6));
        check("Schreibmarke zwischen zwei Anweisungen nimmt die davor",
                SqlScriptSplitter.statementAt(l, src.indexOf("\n\nset serveroutput") + 1) == l.get(0));
        check("Leerer Text und reine Kommentare ergeben nichts", SqlScriptSplitter.split("").isEmpty()
                && SqlScriptSplitter.split("-- nur\n/* Kommentar */\n").isEmpty()
                && SqlScriptSplitter.statementAt(Collections.<SqlStatement>emptyList(), 0) == null);
        check("Verb mit Objektart", SqlScriptSplitter.split("create global temporary table t (a number);").get(0)
                .getVerb().equals("CREATE TABLE")
                && SqlScriptSplitter.split("drop materialized view mv;").get(0).getVerb().equals("DROP MATERIALIZED VIEW"));
    }

    // ------------------------------------------------------------------ Tokenizer

    private static String types(String sql, OraSqlTokenizer t) {
        StringBuilder sb = new StringBuilder();
        for (FToken k : t.tokenize(sql)) {
            sb.append(k.getType().name().charAt(0)).append(k.getType().name().charAt(1)).append('[')
                    .append(sql, k.getStart(), k.getEnd()).append("] ");
        }
        return sb.toString().trim();
    }

    private static void testTokenizer() {
        System.out.println("Tokenizer");
        OraSqlTokenizer t = new OraSqlTokenizer();
        String a = types("SELECT q'[a'b]', 'it''s' FROM t WHERE x >= :b1 -- c", t);
        check("q-Quote ist eine einzige Zeichenkette: " + a, a.equals(
                "KE[SELECT] ST[q'[a'b]'] PU[,] ST['it''s'] KE[FROM] KE[WHERE] OP[>=] KE[:b1] CO[-- c]"));
        String b = types("BEGIN IF v THEN LOOP EXIT; END LOOP; ELSIF x THEN NULL; END IF; EXCEPTION WHEN OTHERS THEN RAISE; END;", t);
        check("PL/SQL-Schlüsselwörter", b.contains("KE[ELSIF]") && b.contains("KE[EXCEPTION]") && b.contains("KE[LOOP]")
                && b.contains("KE[RAISE]"));
        String c = types("x := 12.5e3 + nvl(a, 0) /* m\nl */ || \"Quo ted\"", t);
        check("Zahl, Funktion, Blockkommentar, Bezeichner in Anführungszeichen: " + c, c.contains("NU[12.5e3]")
                && c.contains("CU[nvl]") && c.contains("CO[/* m\nl */]") && c.contains("CU[\"Quo ted\"]")
                && c.contains("OP[:=]"));
        check("Doppelter Doppelpunkt und Uhrzeitformat sind keine Bind-Variablen",
                !types("a::b", t).contains("KE[") && types("to_char(d, 'HH24:MI')", t).equals("CU[to_char] PU[(] PU[,] ST['HH24:MI'] PU[)]"));
        t.setCustomWords(Arrays.asList("network_edges"));
        check("Eigene Bezeichner", types("select * from NETWORK_EDGES", t).contains("CU[NETWORK_EDGES]"));
        check("Offene Zeichenkette reicht bis zum Ende, ohne Ausnahme", types("select 'abc", t).endsWith("ST['abc]"));
    }

    // ------------------------------------------------------------------ Historie

    private static void testHistory(File home) throws Exception {
        System.out.println("Historie");
        File f = new File(home, "h.log");
        SqlHistory h = new SqlHistory(f);
        h.add(new SqlHistory.Entry(1000, "DEMO@PDBORCL", true, 120, 3, "SELECT 1\n  FROM dual\t-- tab \\ back"));
        h.add(new SqlHistory.Entry(2000, "OGP@PDBORCL", false, 5, 0, "SELECT * FROM fehler"));
        h.add(new SqlHistory.Entry(3000, "OGP@PDBORCL", true, 7, 0, "SELECT * FROM fehler"));
        check("Unmittelbare Wiederholung ersetzt den letzten Eintrag", h.size() == 2 && h.list("").get(0).isOk());
        check("Neueste zuerst, Filter über SQL und Verbindung", h.list("").get(1).getTime() == 1000
                && h.list("dual").size() == 1 && h.list("ogp").size() == 1 && h.list("gibtsnicht").isEmpty());
        h.save();
        SqlHistory r = new SqlHistory(f);
        SqlHistory.Entry e = r.list("dual").get(0);
        check("Mehrzeiliges SQL mit Tabulator und Backslash überlebt die Datei",
                r.size() == 2 && e.getSql().equals("SELECT 1\n  FROM dual\t-- tab \\ back") && e.getMillis() == 120
                && e.getRows() == 3 && e.getConnection().equals("DEMO@PDBORCL"));
        check("Einzeilige Anzeige", e.oneLine().equals("SELECT 1 FROM dual -- tab \\ back"));
        for (int i = 0; i < 2100; i++) {
            r.add(new SqlHistory.Entry(i, "X", true, 1, 1, "SELECT " + i + " FROM dual"));
        }
        check("Historie ist auf 2000 Einträge begrenzt", r.size() == 2000);
    }

    // ------------------------------------------------------------------ Runner

    /** Sammelt die Rückmeldungen eines Laufs. */
    private static final class Rec implements RunListener {
        final List<String> log = new ArrayList<String>();
        final List<ResultCursor> cursors = new ArrayList<ResultCursor>();
        final List<OraError> errors = new ArrayList<OraError>();
        boolean finished;
        boolean cancelled;
        int errorCount;
        int doneCount;
        boolean offEdt;

        private void edt() {
            offEdt |= !SwingUtilities.isEventDispatchThread();
        }

        @Override
        public void statementStarted(SqlStatement s, int index, int total) {
            edt();
        }

        @Override
        public void message(Tone tone, String text) {
            edt();
            log.add(tone + ":" + text);
        }

        @Override
        public void resultSet(ResultCursor cursor) {
            edt();
            cursors.add(cursor);
        }

        @Override
        public void statementFailed(SqlStatement s, OraError error) {
            edt();
            errors.add(error);
        }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int rows) {
            edt();
            doneCount++;
        }

        @Override
        public void finished(int statements, int errs, long millis, boolean wasCancelled) {
            edt();
            finished = true;
            cancelled = wasCancelled;
            errorCount = errs;
        }

        String all() {
            StringBuilder sb = new StringBuilder();
            for (String s : log) {
                sb.append(s).append('\n');
            }
            return sb.toString();
        }
    }

    private static Rec run(SqlRunner runner, Object owner, String script, boolean asScript) throws Exception {
        final Rec rec = new Rec();
        runner.run(owner, SqlScriptSplitter.split(script), asScript, rec);
        check("Lauf endet: " + script.replace('\n', ' ').substring(0, Math.min(40, script.length())), waitFor(new Cond() {
            @Override
            public boolean ok() {
                return rec.finished;
            }
        }, 8000));
        return rec;
    }

    private static OraSession session(final FakeDb db, String name) throws Exception {
        ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) {
                return db.connection();
            }
        });
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return mgr.open(p, "x".toCharArray());
    }

    private static void testRunner(File home) throws Exception {
        System.out.println("Ausführen");
        final FakeDb db = new FakeDb();
        OraSession session = session(db, "DEMO");
        final SqlRunner runner = new SqlRunner(session);
        Object owner = new Object();

        final Rec q = run(runner, owner, "SELECT * FROM gen_450", false);
        final ResultCursor c = q.cursors.get(0);
        check("Erste Seite: 200 Zeilen, weitere vorhanden, Rückmeldungen auf dem EDT", c.getRowCount() == 200 && c.hasMore()
                && !q.offEdt && q.all().contains("200 Zeilen geladen, weitere vorhanden"));
        ui(new Runnable() {
            @Override
            public void run() {
                runner.fetchMore(c, SqlRunner.PAGE_SIZE);
            }
        });
        check("Zweite Seite nachgeladen", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return c.getRowCount() == 400 && !c.isLoading();
            }
        }, 4000) && c.hasMore());
        ui(new Runnable() {
            @Override
            public void run() {
                runner.fetchMore(c, SqlRunner.PAGE_SIZE);
            }
        });
        check("Letzte Seite: 450 Zeilen, vollständig, Statement geschlossen", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return c.getRowCount() == 450 && !c.hasMore();
            }
        }, 4000) && db.openStatements == 0);

        Cell[] row = c.getRow(0);
        Cell[] third = c.getRow(2);
        check("Zellen: Zahl, Text, Datum ohne Uhrzeit, LOB, NULL, Objekt", row[0].getKind() == Cell.Kind.NUMBER
                && row[0].getText().equals("1") && row[1].getText().equals("Strandallee")
                && row[2].getText().equals("19.7") && row[3].getText().equals("2026-07-02")
                && row[4].getKind() == Cell.Kind.LOB && third[4].isNull()
                && row[5].getKind() == Cell.Kind.GEOMETRY && row[5].getText().equals("Linie · 3 Punkte · SRID 8307"));

        Rec first = run(runner, owner, "SELECT * FROM gen_300", false);
        check("Offenes Ergebnis hält ein Statement", first.cursors.get(0).hasMore() && db.openStatements == 1);
        Rec second = run(runner, owner, "SELECT * FROM dual", false);
        check("Neue Abfrage desselben Besitzers schließt die alte", !first.cursors.get(0).hasMore()
                && second.cursors.get(0).getRowCount() == 1 && !second.cursors.get(0).hasMore() && db.openStatements == 0);

        Rec dml = run(runner, owner, "INSERT INTO t VALUES (1);\nUPDATE t SET a = 1;\nDELETE FROM t;", true);
        String d = dml.all();
        check("DML-Rückmeldungen", d.contains("3 Zeilen eingefügt") && d.contains("2 Zeilen aktualisiert")
                && d.contains("1 Zeile gelöscht") && dml.errorCount == 0 && dml.doneCount == 3);
        check("Transaktion gilt als offen", runner.hasOpenTransaction());
        final Rec commit = new Rec();
        runner.commit(commit);
        waitFor(new Cond() {
            @Override
            public boolean ok() {
                return commit.finished;
            }
        }, 4000);
        check("Commit geht an die Verbindung und schließt die Anzeige", db.commits == 1 && !runner.hasOpenTransaction()
                && commit.all().contains("Commit ausgeführt"));

        Rec pl = run(runner, owner, "BEGIN\n  dbms_output.put_line('Hallo');\n  dbms_output.put_line('Welt');\nEND;\n/", false);
        check("DBMS-Output kommt an", pl.all().contains("DBMS:Hallo\nWelt\n") && pl.all().contains("PL/SQL-Block ausgeführt"));

        Rec err = run(runner, owner, "SELECT 1 FROM dual;\nSELECT * FROM fehler;\nUPDATE t SET a = 2;", true);
        check("Fehler mit ORA-Nummer und Fehlerstelle aus dem Treiber, Skript läuft weiter", err.errorCount == 1
                && err.errors.size() == 1 && err.errors.get(0).getCode() == 942 && err.errors.get(0).getPosition() == 14
                && err.errors.get(0).firstLine().startsWith("ORA-00942") && err.all().contains("2 Zeilen aktualisiert"));
        check("Skriptlauf druckt die Abfrage als Texttabelle", err.all().contains("ID  STREET_NAME")
                && err.all().contains("--  -----------"));

        Rec plus = run(runner, owner, "PROMPT Guten Tag\nSET SERVEROUTPUT OFF\nexec dbms_output.put_line('still');\n"
                + "SPOOL x.log\nSET SERVEROUTPUT ON", true);
        String p = plus.all();
        check("SQL*Plus: PROMPT, SERVEROUTPUT aus, EXEC als Block, Unbekanntes übersprungen", p.contains("ECHO:Guten Tag")
                && !p.contains("DBMS:still") && db.executed.contains("BEGIN dbms_output.put_line('still'); END;")
                && p.contains("SQL*Plus-Befehl übersprungen: SPOOL x.log") && runner.isServerOutput());

        final Rec slow = new Rec();
        runner.run(owner, SqlScriptSplitter.split("UPDATE sleep SET a = 1;\nDELETE FROM danach;"), true, slow);
        Thread.sleep(300);
        check("Lange Anweisung läuft, Runner ist beschäftigt", !slow.finished && runner.isBusy());
        runner.cancel();
        check("Abbruch beendet den Lauf, die nächste Anweisung entfällt", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return slow.finished;
            }
        }, 4000) && slow.cancelled && slow.errors.size() == 1 && slow.errors.get(0).isCancelled()
                && !db.executed.contains("DELETE FROM danach"));

        final Rec plan = new Rec();
        runner.explain(SqlScriptSplitter.split("SELECT * FROM network_edges").get(0), plan);
        waitFor(new Cond() {
            @Override
            public boolean ok() {
                return plan.finished;
            }
        }, 4000);
        check("Plan: EXPLAIN PLAN FOR, Ausgabe von DBMS_XPLAN", executedLike(db, "EXPLAIN PLAN SET STATEMENT_ID = 'ORADEV_", "' FOR SELECT * FROM network_edges")
                && plan.all().contains("TABLE ACCESS FULL"));

        File csv = new File(home, "e.csv");
        int n = ResultGrid.writeCsv(c, csv);
        String text = new String(Files.readAllBytes(csv.toPath()), StandardCharsets.UTF_8);
        check("CSV: BOM, Kopfzeile, alle 450 Zeilen, NULL leer", n == 450 && text.startsWith("﻿ID;STREET_NAME;LENGTH_METERS")
                && text.split("\r\n").length == 451 && text.contains("\r\n3;Poststraße;47.1;2026-07-04;;LINESTRING (10.812 54.006, 10.814 54.007, 10.816 54.006)\r\n"));

        Rec open = run(runner, owner, "SELECT * FROM gen_900", false);
        final ResultCursor oc = open.cursors.get(0);
        runner.shutdown();
        check("Nach dem Ende des Runners gilt das Ergebnis als abgeschlossen", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return !oc.hasMore();
            }
        }, 3000));
        ui(new Runnable() {
            @Override
            public void run() {
                runner.fetchMore(oc, 100);
            }
        });
        check("Nachladen nach dem Ende hängt nicht", !oc.isLoading() && oc.getRowCount() == 200);
    }

    // ------------------------------------------------------------------ Editor

    private static Color colorAt(SqlEditor ed, int offset) {
        StyledDocument doc = ed.getTextComponent().getStyledDocument();
        AttributeSet a = doc.getCharacterElement(offset).getAttributes();
        return StyleConstants.getForeground(a);
    }

    private static void testEditor() throws Exception {
        System.out.println("Editor");
        ui(new Runnable() {
            @Override
            public void run() {
                SqlEditor ed = new SqlEditor();
                ed.setText("SELECT name FROM t\r\nWHERE a = 'x';");
                check("Zeilenenden werden vereinheitlicht", ed.getText().equals("SELECT name FROM t\nWHERE a = 'x';")
                        && ed.getLineCount() == 2);
                Color kw = colorAt(ed, 2);
                Color plain = colorAt(ed, 8);
                Color str = colorAt(ed, ed.getText().indexOf("'x'") + 1);
                check("Schlüsselwort, Text und Zeichenkette sind verschieden gefärbt", !kw.equals(plain) && !str.equals(plain)
                        && !kw.equals(str) && str.equals(OraLook.syntaxString()));

                ed.setCaretPosition(ed.getText().indexOf("name") + 4);
                ed.insert("n");
                ed.highlightNow();
                check("Getipptes Zeichen im Bezeichner bleibt Textfarbe", colorAt(ed, ed.getText().indexOf("namen") + 4).equals(plain));
                ed.setCaretPosition(7);
                ed.insert("x");
                ed.highlightNow();
                check("Zeichen direkt nach einem Schlüsselwort erbt dessen Farbe nicht",
                        ed.getText().startsWith("SELECT xname") && colorAt(ed, 7).equals(plain));

                StringBuilder big = new StringBuilder();
                for (int i = 0; i < 3000; i++) {
                    big.append("SELECT col").append(i).append(", 'text' FROM tab WHERE x = ").append(i).append(";\n");
                }
                ed.setText(big.toString());
                int mid = ed.getText().indexOf("col1500");
                ed.setCaretPosition(mid);
                long t0 = System.nanoTime();
                ed.insert("a");
                ed.highlightNow();
                long ms = (System.nanoTime() - t0) / 1000000;
                check("Ein Tastendruck in 3000 Zeilen färbt nur wenige Zeichen neu (" + ed.getLastRestyledChars()
                        + " Zeichen, " + ms + " ms)", ed.getLastRestyledChars() < 200 && ms < 400);
                ed.insert("/*");
                ed.highlightNow();
                int restyled = ed.getLastRestyledChars();
                check("Ein geöffneter Blockkommentar färbt bis zum Ende um", restyled > ed.getText().length() / 3
                        && colorAt(ed, ed.getText().length() - 5).equals(OraLook.muted()));
                ed.undo();
                ed.highlightNow();
                check("Rückgängig nimmt den Kommentar zurück, das Ende ist wieder als Zahl gefärbt",
                        !ed.getText().contains("/*") && ed.getText().contains("acol1500")
                        && colorAt(ed, ed.getText().length() - 5).equals(OraLook.syntaxNumber()) && ed.canUndo());

                ed.setText("BEGIN\n    NULL;\nEND;");
                ed.setCaretPosition(ed.getText().indexOf("NULL;") + 5);
                Action enter = ed.getTextComponent().getActionMap().get("oradev-enter");
                enter.actionPerformed(new ActionEvent(ed, 0, ""));
                check("Neue Zeile übernimmt die Einrückung", ed.getText().equals("BEGIN\n    NULL;\n    \nEND;")
                        && ed.getCaretLine() == 3 && ed.getCaretColumn() == 5);
                ed.markError(ed.getText().indexOf("NULL"));
                check("Fehlermarke setzt Zeile und Schreibmarke", ed.getErrorLine() == 2 && ed.getCaretLine() == 2);
                ed.insert("x");
                check("Die nächste Eingabe löscht die Fehlermarke", ed.getErrorLine() == 0);
                ed.select(0, 5);
                check("Auswahl", "BEGIN".equals(ed.getSelectedText()) && ed.getSelectionStart() == 0);
            }
        });
    }

    // ------------------------------------------------------------------ Worksheets

    /** Hauptfenster-Ersatz für die Worksheet-Verwaltung. */
    private static final class TestHost implements WorksheetManager.Host {
        final List<String> hints = new ArrayList<String>();
        final List<String> shown = new ArrayList<String>();
        String status = "";
        String position;

        @Override
        public Window window() {
            return null;
        }

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public void hint(String text) {
            hints.add(text);
        }

        @Override
        public void showView(String id) {
            shown.add(id);
        }

        @Override
        public void caretMoved(String positionText) {
            position = positionText;
        }
    }

    private static void testWorksheets(final File home) throws Exception {
        System.out.println("Worksheets");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) {
                return db.connection();
            }
        });
        final ConnectionProfile prof = new ConnectionProfile();
        prof.setName("OGP Netz");
        prof.setService("pdborcl");
        prof.setUser("ogp");
        final SqlHistory history = new SqlHistory(new File(home, "ws-history.log"));
        final TestHost host = new TestHost();
        final DockPane[] dock = new DockPane[1];
        final WorksheetManager[] m = new WorksheetManager[1];
        final Worksheet[] ws = new Worksheet[2];

        ui(new Runnable() {
            @Override
            public void run() {
                dock[0] = new DockPane();
                dock[0].setSize(1200, 700);
                m[0] = new WorksheetManager(dock[0], mgr, history, host);
                ws[0] = m[0].newWorksheet(null);
                m[0].runStatement();
                ws[0].getEditor().setText("SELECT 1 FROM dual");
                m[0].runStatement();
            }
        });
        check("Leeres Worksheet und fehlende Verbindung geben je einen Hinweis statt eines Laufs: " + host.hints,
                host.hints.size() == 2 && host.hints.get(0).equals("Keine Anweisung gefunden")
                && host.hints.get(1).startsWith("Nicht verbunden") && !ws[0].isRunning());
        mgr.open(prof, "x".toCharArray());
        ui(new Runnable() {
            @Override
            public void run() {
                ws[0].getEditor().setText("SELECT * FROM gen_250;\n\nSELECT * FROM fehler;\n");
                ws[0].getEditor().setCaretPosition(5);
                check("Worksheet zeigt Änderung im Tab-Titel", ws[0].isDirty()
                        && "* SQL 1".equals(dock[0].getViewTitle(ws[0].getId())));
                m[0].runStatement();
                check("Worksheet bindet sich an die aktive Sitzung und läuft", ws[0].isRunning()
                        && prof.getId().equals(ws[0].getProfileId()) && ws[0].getConnectionLabel().equals("OGP@PDBORCL"));
            }
        });
        check("Anweisung an der Schreibmarke füllt das Grid", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return !ws[0].isRunning() && m[0].getResultView().getResult() != null
                        && m[0].getResultView().getResult().getRowCount() == 200;
            }
        }, 5000) && m[0].getResultView().getInfoText().equals("200 Zeilen geladen, weitere vorhanden")
                && host.shown.contains(WorksheetManager.VIEW_RESULT) && history.size() == 1);
        ui(new Runnable() {
            @Override
            public void run() {
                m[0].getResultView().setSize(900, 300);
                layoutTree(m[0].getResultView());
                layoutTree(m[0].getResultView());
                m[0].getResultView().simulateScrollToEndForTest();
            }
        });
        check("Blättern ans Ende lädt die letzte Seite nach", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return m[0].getResultView().getResult().getRowCount() == 250 && !m[0].getResultView().getResult().hasMore();
            }
        }, 5000) && m[0].getResultView().getInfoText().equals("250 Zeilen, vollständig"));

        ui(new Runnable() {
            @Override
            public void run() {
                ws[0].getEditor().setCaretPosition(ws[0].getEditor().getText().indexOf("fehler"));
                m[0].runStatement();
            }
        });
        check("Fehler: Zeile markiert, Meldung in der Ausgabe, Ausgabe nach vorn", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return !ws[0].isRunning() && ws[0].getEditor().getErrorLine() == 3;
            }
        }, 5000) && ws[0].getOutput().getText().contains("Fehler in Zeile 3: ORA-00942")
                && host.shown.contains(WorksheetManager.VIEW_OUTPUT) && host.status.contains("1 Fehler")
                && m[0].getOutputView().getText().contains("ORA-00942"));

        ui(new Runnable() {
            @Override
            public void run() {
                ws[1] = m[0].newWorksheet(null);
                ws[1].getEditor().setText("UPDATE t SET a = 1;\nSELECT * FROM dual;");
                check("Zweites Worksheet ist aktiv und zeigt ein leeres Ergebnis", m[0].getActive() == ws[1]
                        && m[0].getResultView().getResult() == null && m[0].getOutputView().getText().isEmpty());
                m[0].runScript();
            }
        });
        check("Skriptlauf: Ausgabe, offene Transaktion, eigenes Ergebnis", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return !ws[1].isRunning() && ws[1].getResult() != null;
            }
        }, 5000) && ws[1].getOutput().getText().contains("2 Zeilen aktualisiert")
                && ws[1].getStateText().equals("offene Transaktion") && ws[1].getResult().getRowCount() == 1
                && m[0].getResultView().getResult() == ws[1].getResult());
        ui(new Runnable() {
            @Override
            public void run() {
                dock[0].showView(ws[0].getId());
                check("Tab-Wechsel stellt Ergebnis und Ausgabe um", m[0].getActive() == ws[0]
                        && m[0].getResultView().getResult() == ws[0].getResult()
                        && m[0].getOutputView().getText().contains("ORA-00942") && host.position.startsWith("Zeile "));
                m[0].rollback();
            }
        });
        check("Rollback geht an die Verbindung", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return db.rollbacks >= 1 && ws[0].getOutput().getText().contains("Rollback ausgeführt");
            }
        }, 4000));

        final File f = new File(home, "mein skript.sql");
        final File cp = new File(home, "alt.sql");
        Files.write(cp.toPath(), "SELECT 'Größe' FROM dual;\r\n".getBytes(Charset.forName("windows-1252")));
        ui(new Runnable() {
            @Override
            public void run() {
                ws[0].getEditor().setText("SELECT 'Straße' FROM dual;\n-- zweite Zeile\n");
                check("Speichern", m[0].saveTo(ws[0], f));
                check("Nach dem Speichern: Dateiname im Tab, nicht mehr geändert", !ws[0].isDirty()
                        && "mein skript.sql".equals(dock[0].getViewTitle(ws[0].getId())));
                Worksheet old = m[0].openFile(cp);
                check("Datei in Windows-1252 wird richtig gelesen", old != null
                        && old.getEditor().getText().equals("SELECT 'Größe' FROM dual;\n") && !old.isDirty()
                        && old.getCharset().name().equalsIgnoreCase("windows-1252"));
                check("Dieselbe Datei öffnet kein zweites Worksheet", m[0].openFile(cp) == old);
                old.getEditor().insert("-- neu\n");
            }
        });
        String saved = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        check("Datei in UTF-8 mit den Zeilenenden des Systems", saved.equals(("SELECT 'Straße' FROM dual;\n-- zweite Zeile\n")
                .replace("\n", System.lineSeparator())));

        final File sf = new File(home, "ws-settings.properties");
        ui(new Runnable() {
            @Override
            public void run() {
                try {
                    Settings s = new Settings(sf);
                    m[0].saveSession(s);
                    s.save();
                } catch (Exception ex) {
                    check("Sitzung merken: " + ex, false);
                }
                DockPane dock2 = new DockPane();
                WorksheetManager m2 = new WorksheetManager(dock2, mgr, history, new TestHost());
                int n = m2.restoreSession(new Settings(sf));
                List<Worksheet> list = m2.getWorksheets();
                boolean ok = n == 3 && list.size() == 3;
                String names = "";
                for (Worksheet w : list) {
                    names += w.getTitle() + " | ";
                }
                check("Neustart stellt drei Worksheets wieder her: " + names, ok
                        && names.contains("mein skript.sql") && names.contains("* alt.sql") && names.contains("* SQL"));
                Worksheet alt = null;
                Worksheet scratch = null;
                for (Worksheet w : list) {
                    if ("alt.sql".equals(w.getName())) {
                        alt = w;
                    }
                    if (w.getFile() == null) {
                        scratch = w;
                    }
                }
                check("Ungespeicherte Änderung und Text ohne Datei sind erhalten", alt != null && scratch != null
                        && alt.getEditor().getText().startsWith("-- neu\nSELECT 'Größe'")
                        && scratch.getEditor().getText().equals("UPDATE t SET a = 1;\nSELECT * FROM dual;")
                        && prof.getId().equals(scratch.getProfileId()));
            }
        });

        ui(new Runnable() {
            @Override
            public void run() {
                m[0].getHistoryView().setFilterText("gen_250");
                check("Historie-Ansicht filtert", m[0].getHistoryView().getShownCount() == 1);
                dock[0].showView(ws[1].getId());
                ws[1].getEditor().setText("");
                m[0].getHistoryView().useRow(0);
                check("Doppelklick in der Historie übernimmt die Anweisung ins aktive Worksheet",
                        ws[1].getEditor().getText().equals("SELECT * FROM gen_250"));
                dock[0].removeView(ws[1].getId());
                check("Geschlossenes Worksheet ist abgemeldet", m[0].getWorksheets().size() == 2 && m[0].getActive() != ws[1]);
            }
        });
        mgr.closeAll();
        check("Sitzung zu: Worksheet zeigt „nicht verbunden“", waitFor(new Cond() {
            @Override
            public boolean ok() {
                return ws[0].getConnectionLabel().isEmpty();
            }
        }, 3000));
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) {
                return db.connection();
            }
        });
        final ProfileStore store = new ProfileStore(new File(home, "mw-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(new Runnable() {
            @Override
            public void run() {
                w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
                check("Ansichten Ergebnis, Ausgabe und Historie liegen unten", w[0].getDock().isOpen(WorksheetManager.VIEW_RESULT)
                        && w[0].getDock().isOpen(WorksheetManager.VIEW_OUTPUT) && w[0].getDock().isOpen(WorksheetManager.VIEW_HISTORY));
                check("Befehle für Worksheet, Ausführen und Transaktion sind registriert", w[0].getBefehle().finde("sheet.new") != null
                        && w[0].getBefehle().finde("run.statement") != null && w[0].getBefehle().finde("run.script") != null
                        && w[0].getBefehle().finde("run.cancel") != null && w[0].getBefehle().finde("tx.commit") != null
                        && w[0].getBefehle().tastenFehler().isEmpty());
            }
        });
        mgr.open(demo, "x".toCharArray());
        ui(new Runnable() {
            @Override
            public void run() {
                w[0].getBefehle().finde("sheet.new").ausfuehren();
                Worksheet ws = w[0].getSheets().getActive();
                ws.getEditor().setText("SELECT * FROM gen_10;");
                w[0].getBefehle().finde("run.statement").ausfuehren();
            }
        });
        check("Befehl „Anweisung“ führt im aktiven Worksheet aus", waitFor(new Cond() {
            @Override
            public boolean ok() {
                ResultCursor c = w[0].getSheets().getResultView().getResult();
                return c != null && c.getRowCount() == 10 && !c.hasMore();
            }
        }, 5000) && w[0].getStatusBar().getPosition().startsWith("Zeile 1"));
        ui(new Runnable() {
            @Override
            public void run() {
                w[0].shutdown();
            }
        });
        Settings saved = new Settings(sf);
        check("Beenden merkt das Worksheet und schreibt die Historie", saved.getInt("sheets.count", 0) == 1
                && new File(home, "sheets/sheet-0.sql").isFile() && new File(home, "history.log").isFile());
        ui(new Runnable() {
            @Override
            public void run() {
                MainWindow again = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
                List<Worksheet> list = again.getSheets().getWorksheets();
                check("Neustart öffnet das Worksheet wieder", list.size() == 1
                        && list.get(0).getEditor().getText().equals("SELECT * FROM gen_10;")
                        && again.getHistory().size() == 1);
                again.shutdown();
            }
        });
    }
}
