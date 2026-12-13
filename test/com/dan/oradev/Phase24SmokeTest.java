package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.HtmlReport;
import com.dan.oradev.report.PdfDoc;
import com.dan.oradev.report.PdfFont;
import com.dan.oradev.report.PdfReport;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.report.Report;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.RunProtocol;
import com.dan.oradev.report.RunRecord;
import com.dan.oradev.report.SqlStyle;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 24: Export der Ausgabe als Bericht (PDF und HTML).
 * Geprüft werden der eigene PDF-Schreiber (Schriftbreiten, WinAnsi, Querverweise,
 * Lesezeichen, Verweise), das Setzen (Umbruch, Spaltengruppen, Quer-/Hochformat,
 * SQL-Färbung), der Aufbau des Berichts aus dem Protokoll, das Mitschreiben des
 * Protokolls im Worksheet-Lauf, der Export-Dialog und die Knöpfe in Ausgabe und
 * Grid. Die Datenbank ist ein Stellvertreter; gegen die echte prüft {@link Phase24Check}.
 */
public final class Phase24SmokeTest {

    private static int passed;
    private static int failed;

    private Phase24SmokeTest() { }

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

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(final UiTask r) throws Exception {
        final Exception[] err = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception ex) {
                err[0] = ex;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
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
        final File home = Files.createTempDirectory("oradev-test24").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testFonts();
            testPdfDoc();
            testLayout();
            testBuilder();
            testWriters(home);
            testWorksheet(home);
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
            } else {
                testMainWindow(home);
            }
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        exit(failed == 0 ? 0 : 1);
    }

    /**
     * Beendet den Lauf. Hängt das Programmende länger als fünf Sekunden (Rückmeldung von Daniel: der Smoke-Test
     * schloss nicht), zeigt der Wächter, woran die Fäden hängen, und beendet hart.
     */
    private static void exit(final int code) {
        Thread guard = new Thread(() -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException ex) {
                return;
            }
            System.out.println();
            System.out.println("Das Programmende hängt seit fünf Sekunden. Stand der Fäden:");
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                Thread t = e.getKey();
                if (t.isDaemon() && !t.getName().startsWith("AWT") && !t.getName().startsWith("oradev")) {
                    continue;
                }
                System.out.println("  " + t.getName() + " (" + t.getState() + (t.isDaemon() ? ", Daemon" : "") + ")");
                StackTraceElement[] st = e.getValue();
                for (int i = 0; i < Math.min(st.length, 14); i++) {
                    System.out.println("      " + st[i]);
                }
            }
            System.out.flush();
            Runtime.getRuntime().halt(code);
        }, "phase24-waechter");
        guard.setDaemon(true);
        guard.start();
        System.exit(code);
    }

    // ------------------------------------------------------------------ Schriften

    private static void testFonts() {
        System.out.println("Schriften und WinAnsi");
        check("Breiten nach den Standard-Metriken: „Hallo“ in Helvetica 10 pt = 22,78 pt, fett 24,45 pt, Courier 30 pt",
                Math.abs(PdfFont.REGULAR.width("Hallo", 10f) - 22.78f) < 0.01f
                && Math.abs(PdfFont.BOLD.width("Hallo", 10f) - 24.45f) < 0.01f
                && Math.abs(PdfFont.MONO.width("Hallo", 10f) - 30f) < 0.01f
                && PdfFont.ITALIC.width("Hallo", 10f) == PdfFont.REGULAR.width("Hallo", 10f));
        check("Umlaute, ß und € haben Breiten (ä = a, ß = 611/1000)",
                PdfFont.REGULAR.width("ä", 10f) == PdfFont.REGULAR.width("a", 10f)
                && Math.abs(PdfFont.REGULAR.width("ß", 10f) - 6.11f) < 0.01f && PdfFont.REGULAR.width("€", 10f) > 5f);
        String p = PdfFont.printable("a→b ≥ c\td ▸ ✓ \u0001 😀 „Küste“ – € · …");
        check("Druckbar: Pfeile und Vergleiche als ASCII, Tab = 4 Leerzeichen, Steuerzeichen = Leerzeichen, Emoji = ?: " + p,
                p.equals("a->b >= c    d > ok   ? „Küste“ – € · …"));
        byte[] b = PdfFont.encode("€„…–Größe");
        check("WinAnsi: € = 0x80, „ = 0x84, … = 0x85, – = 0x96, ö = 0xF6, ß = 0xDF",
                b.length == 9 && (b[0] & 0xFF) == 0x80 && (b[1] & 0xFF) == 0x84 && (b[2] & 0xFF) == 0x85
                && (b[3] & 0xFF) == 0x96 && (b[6] & 0xFF) == 0xF6 && (b[7] & 0xFF) == 0xDF);
    }

    // ------------------------------------------------------------------ PDF-Schreiber

    private static void testPdfDoc() throws Exception {
        System.out.println("PDF-Schreiber");
        PdfDoc doc = new PdfDoc();
        doc.setInfo("Größe (Test)", "Probe", "Oracle_Developer", new java.util.Date(0));
        PdfDoc.Page p1 = doc.addPage(PdfDoc.A4_SHORT, PdfDoc.A4_LONG);
        p1.text(PdfFont.REGULAR, 10f, 50f, 60f, "Größe (in Klammern) \\ Rückstrich", Color.BLACK);
        p1.fillRect(50f, 80f, 100f, 20f, new Color(0x1B5E6B));
        p1.fillRoundRect(50f, 110f, 30f, 15f, 4f, Color.RED);
        p1.line(50f, 130f, 300f, 130f, 0.5f, Color.GRAY);
        PdfDoc.Page p2 = doc.addPage(PdfDoc.A4_LONG, PdfDoc.A4_SHORT);
        p2.text(PdfFont.MONO_BOLD, 9f, 50f, 60f, "SELECT 1 FROM dual", Color.BLACK);
        PdfDoc.Target t2 = new PdfDoc.Target(p2, 40f);
        p1.link(50f, 140f, 100f, 12f, t2);
        PdfDoc.Outline o = doc.addOutline("Kapitel „Ä“", new PdfDoc.Target(p1, 0f));
        o.add("Unterpunkt", t2);
        byte[] bytes = doc.toBytes();
        PdfProbe probe = new PdfProbe(bytes);
        check("Kopf, Querverweise (jedes Objekt an seiner Stelle) und Ende stimmen" + (probe.problem == null ? "" : ": "
                + probe.problem), probe.problem == null);
        check("Zwei Seiten, die zweite quer; Seiteninhalt komprimiert",
                probe.pageCount() == 2 && probe.landscape() && probe.pages.size() == 2 && probe.raw.contains("/FlateDecode"));
        check("Text mit Umlauten und Klammern kommt unverändert zurück: " + probe.pages.get(0).trim(),
                probe.pages.get(0).trim().equals("Größe (in Klammern) \\ Rückstrich"));
        check("Inhalt ist reines ASCII (Bytes über 127 oktal), Schriften als Type1 mit WinAnsiEncoding",
                probe.raw.contains("/BaseFont /Helvetica /Encoding /WinAnsiEncoding")
                && probe.raw.contains("/BaseFont /Courier-Bold"));
        check("Zwei Lesezeichen (eins darunter, zugeklappt), ein Verweis auf Seite 2, Titel als UTF-16",
                probe.outlineCount() == 2 && probe.linkCount() == 1 && probe.raw.contains("/Count -1")
                && probe.raw.contains("/Title <FEFF00470072") && probe.raw.contains("/PageMode /UseOutlines"));
    }

    // ------------------------------------------------------------------ Setzen

    @SuppressWarnings("unchecked")
    private static List<String> wrap(String text, PdfFont f, float size, float w, int lines) throws Exception {
        Method m = PdfReport.class.getDeclaredMethod("wrap", String.class, PdfFont.class, float.class, float.class, int.class);
        m.setAccessible(true);
        return (List<String>) m.invoke(null, text, f, size, w, lines);
    }

    @SuppressWarnings("unchecked")
    private static List<int[]> groups(float[] nat, float[] min, boolean[] prose, float width) throws Exception {
        Method m = PdfReport.class.getDeclaredMethod("groups", float[].class, float[].class, boolean[].class, float.class);
        m.setAccessible(true);
        return (List<int[]>) m.invoke(null, nat, min, prose, width);
    }

    private static float[] fit(int[] cols, float[] nat, float[] min, boolean[] prose, float width) throws Exception {
        Method m = PdfReport.class.getDeclaredMethod("fit", int[].class, float[].class, float[].class, boolean[].class,
                float.class);
        m.setAccessible(true);
        return (float[]) m.invoke(null, cols, nat, min, prose, width);
    }

    private static void testLayout() throws Exception {
        System.out.println("Setzen");
        List<String> w = wrap("Ein langer Text über den Leuchtturm und die Sturmflut", PdfFont.REGULAR, 10f, 80f, 10);
        boolean fits = true;
        for (String l : w) {
            fits &= PdfFont.REGULAR.width(l, 10f) <= 80.01f;
        }
        check("Umbruch an Leerzeichen, jede Zeile passt: " + w, w.size() >= 3 && fits && w.get(0).startsWith("Ein langer"));
        List<String> cut = wrap("eins zwei drei vier fünf sechs sieben acht neun zehn", PdfFont.REGULAR, 10f, 40f, 2);
        check("Nach der letzten erlaubten Zeile endet der Text mit „…“: " + cut,
                cut.size() == 2 && cut.get(1).endsWith("\u2026") && PdfFont.REGULAR.width(cut.get(1), 10f) <= 40.01f);
        List<String> head = wrap("TRAGWEITE_SM", PdfFont.BOLD, 7.6f, 55f, 3);
        check("Spaltenköpfe brechen hinter „_“ um: " + head, head.equals(Arrays.asList("TRAGWEITE_", "SM")));
        List<String> word = wrap("Donaudampfschifffahrtsgesellschaftskapitän", PdfFont.REGULAR, 10f, 60f, 10);
        check("Ein Wort, das nicht passt, wird geteilt: " + word, word.size() >= 3);
        check("Zeilenumbrüche im Text bleiben", wrap("a\nb\n\nc", PdfFont.REGULAR, 10f, 100f, 10).equals(Arrays.asList("a", "b", "", "c")));

        float[] nat = {20, 84, 50, 42, 45, 35, 55, 50, 50, 249, 95, 55, 45, 55};
        float[] min = {20, 60, 50, 42, 45, 35, 55, 50, 50, 70, 40, 55, 45, 55};
        boolean[] prose = {false, true, false, false, false, false, false, false, false, true, true, false, false, false};
        float portrait = PdfDoc.A4_SHORT - 85f;
        float landscape = PdfDoc.A4_LONG - 85f;
        List<int[]> gp = groups(nat, min, prose, portrait);
        List<int[]> gl = groups(nat, min, prose, landscape);
        check("14 Spalten: hoch zwei Gruppen, ab der zweiten mit der ersten Spalte vorn; quer eine Gruppe",
                gp.size() == 2 && gp.get(1)[0] == 0 && gp.get(1).length > 1 && gl.size() == 1 && gl.get(0).length == 14);
        float[] wl = fit(gl.get(0), nat, min, prose, landscape);
        float sum = 0;
        for (float v : wl) {
            sum += v;
        }
        check("Breiten füllen die Seite genau; kurze Spalten bleiben ganz, die lange Textspalte nimmt den Rest",
                Math.abs(sum - landscape) < 0.5f && wl[1] >= nat[1] - 0.01f && wl[10] >= nat[10] - 0.01f && wl[9] < nat[9]);
        float[] small = fit(new int[] {0, 1}, new float[] {30, 60}, new float[] {30, 40}, new boolean[2], 500f);
        check("Schmale Tabellen bleiben schmal (nicht gedehnt)", small[0] == 30f && small[1] == 60f);

        // wie USER_OBJECTS: Namen ohne Leerzeichen vorn, viele schmale Spalten, Zeitpunkte
        float[] on = new float[26];
        float[] om = new float[26];
        boolean[] op = new boolean[26];
        on[0] = 112f;
        om[0] = 60f;
        for (int i = 1; i < 26; i++) {
            on[i] = i >= 5 && i <= 7 ? 80f : 50f;
            om[i] = 40f;
        }
        List<int[]> gh = groups(on, om, op, portrait);
        List<int[]> gq = groups(on, om, op, landscape);
        boolean nameWhole = true;
        int smallest = Integer.MAX_VALUE;
        for (int[] g : gh) {
            float[] gw = fit(g, on, om, op, portrait);
            nameWhole &= g[0] == 0 && gw[0] >= on[0] - 0.01f;
            smallest = Math.min(smallest, g.length - 1);
        }
        for (int[] g : gq) {
            smallest = Math.min(smallest, g.length - 1);
        }
        check("Namen ohne Leerzeichen (OBJECT_NAME) bleiben ganz und stehen in jeder Gruppe vorn; " + gh.size()
                + " Gruppen hoch, " + gq.size() + " quer", nameWhole && gh.size() == 4 && gq.size() == 3);
        check("Gruppen gleichmäßig gefüllt, keine mit nur einer Spalte (kleinste: " + smallest + " neben dem Namen)",
                smallest >= 6);

        SqlStyle.Kind[] k = SqlStyle.classify("SELECT 'a' x, 42 FROM dual -- Notiz\nWHERE :id = NVL(y, 1)");
        check("SQL-Färbung wie im Editor: Schlüsselwort, Zeichenkette, Zahl, Kommentar, Funktion, Bind-Variable",
                k[0] == SqlStyle.Kind.KEYWORD && k[7] == SqlStyle.Kind.STRING && k[14] == SqlStyle.Kind.NUMBER
                && k[27] == SqlStyle.Kind.COMMENT && k[42] == SqlStyle.Kind.BIND && k[48] == SqlStyle.Kind.BUILTIN);

        PrintColors light = PrintColors.of(new Color(0x7FE3D8));
        PrintColors dark = PrintColors.of(new Color(0x123456));
        check("Helle Akzentfarbe wird für weiße Schrift abgedunkelt, dunkle bleibt: " + light.accentHex() + " / " + dark.accentHex(),
                !light.accentHex().equals("#7FE3D8") && dark.accentHex().equals("#123456")
                && brightness(light.accent) < brightness(new Color(0x7FE3D8)));
        check("Dateinamen ohne verbotene Zeichen, Endung passend zum Format",
                ExportDialog.safeName("Prüf:lauf <neu>?").equals("Prüf_lauf _neu_")
                && ExportDialog.withExtension("C:\\x\\Bericht.pdf", ExportDialog.Format.HTML).equals("C:\\x\\Bericht.html")
                && ExportDialog.withExtension("C:\\x\\Bericht", ExportDialog.Format.PDF).equals("C:\\x\\Bericht.pdf")
                && ExportDialog.withExtension("b.htm", ExportDialog.Format.PDF).equals("b.pdf"));
    }

    private static float brightness(Color c) {
        return Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null)[2];
    }

    // ------------------------------------------------------------------ Bericht aus dem Protokoll

    private static SqlStatement st(String sql, SqlStatement.Kind k, String verb) {
        return new SqlStatement(sql, 0, sql.length(), k, verb);
    }

    private static Cell num(Object v) {
        return new Cell(String.valueOf(v), Cell.Kind.NUMBER);
    }

    private static Cell txt(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.TEXT);
    }

    /** Ein Lauf wie aus einem Skript: PROMPT, Abfrage, DML, Fehler, Kompilierfehler, PL/SQL mit DBMS-Output, SET. */
    static RunRecord sampleRun(int wideRows) {
        RunRecord run = new RunRecord(RunRecord.Kind.SCRIPT, "pruefung.sql", "pruefung.sql", "CTX_DEMO",
                "CTX_DEMO@PDBORCL", "ctx_demo", System.currentTimeMillis() - 3000);
        run.begin(st("PROMPT Teil 1: Orte", SqlStatement.Kind.SQLPLUS, "PROMPT"), 1);
        run.message(RunListener.Tone.ECHO, "Teil 1: Orte");
        run.done(true, 0, 0);
        run.begin(st("SELECT id, name, einwohner FROM ort ORDER BY id", SqlStatement.Kind.QUERY, "SELECT"), 2);
        List<ResultCursor.Column> cols = Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("NAME", "VARCHAR2", Types.VARCHAR),
                new ResultCursor.Column("EINWOHNER", "NUMBER", Types.NUMERIC));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        rows.add(new Cell[] {num(1), txt("Hallig Hooge"), num(97)});
        rows.add(new Cell[] {num(2), txt("Gröde <Warft> & „Küste“"), Cell.NULL});
        rows.add(new Cell[] {num(3), txt("Süderoog"), num(2)});
        run.result(ResultCursor.memory(new Object(), cols, rows));
        run.message(RunListener.Tone.TABLE, "ID  NAME  EINWOHNER\n--  ----  ---------");
        run.message(RunListener.Tone.OK, "3 Zeilen geladen (0,01 s)");
        run.done(true, 12, 3);
        run.begin(st("UPDATE ort SET einwohner = 0 WHERE id = 3", SqlStatement.Kind.DML, "UPDATE"), 4);
        run.message(RunListener.Tone.OK, "1 Zeile aktualisiert (0,00 s)");
        run.done(true, 3, 1);
        run.begin(st("SELECT * FROM fehlt", SqlStatement.Kind.QUERY, "SELECT"), 6);
        run.failed(942, "ORA-00942: Tabelle oder View nicht vorhanden", 6, null, false);
        run.done(false, 2, 0);
        run.begin(st("CREATE OR REPLACE PROCEDURE p IS\nBEGIN\n  x;\nEND;", SqlStatement.Kind.DDL, "CREATE PROCEDURE"), 8);
        run.failed(24344, "PROCEDURE P mit Kompilierfehlern erstellt", 0,
                Arrays.asList("Zeile 10: PLS-00201: Bezeichner 'X' muss deklariert werden"), false);
        run.done(false, 30, 0);
        run.begin(st("BEGIN dbms_output.put_line('Hallo'); END;", SqlStatement.Kind.PLSQL, "BEGIN"), 12);
        run.message(RunListener.Tone.OK, "PL/SQL-Block ausgeführt (0,02 s)");
        run.message(RunListener.Tone.DBMS, "Hallo");
        run.done(true, 20, 0);
        if (wideRows > 0) {
            run.begin(st("SELECT * FROM leuchtturm", SqlStatement.Kind.QUERY, "SELECT"), 14);
            List<ResultCursor.Column> wc = new ArrayList<ResultCursor.Column>();
            String[] names = {"ID", "NAME", "KENNUNG", "MEER", "BAUJAHR", "HOEHE", "FEUERHOEHE", "TRAGWEITE_SM", "KENNFARBE",
                "BESCHREIBUNG", "LAGE", "BETREIBER", "STATUS", "LETZTE_PRUEFUNG"};
            for (String n : names) {
                boolean nm = n.equals("ID") || n.equals("BAUJAHR") || n.contains("HOEHE") || n.startsWith("TRAG");
                wc.add(new ResultCursor.Column(n, nm ? "NUMBER" : "VARCHAR2", nm ? Types.NUMERIC : Types.VARCHAR));
            }
            List<Cell[]> wr = new ArrayList<Cell[]>();
            for (int i = 0; i < wideRows; i++) {
                wr.add(new Cell[] {num(i + 1), txt("Leuchtturm " + (i + 1)), txt("Oc(2) WR 9s"), txt("Nordsee"), num(1850 + i),
                    num(30), num(35), num(18), txt("rot-weiß"), txt("Ein langer Text über den Leuchtturm, seine Geschichte und"
                            + " die Wärter, die dort lebten; er bricht um und wird nach vier Zeilen gekürzt, weil der Bericht"
                            + " sonst zu lang würde. Noch ein Satz. Und noch einer."), txt("Punkt (8.88, 54.34)"),
                    txt("WSA Tönning"), txt("in Betrieb"), txt("2026-06-15")});
            }
            run.result(ResultCursor.memory(new Object(), wc, wr));
            run.message(RunListener.Tone.OK, wideRows + " Zeilen geladen (0,05 s)");
            run.done(true, 50, wideRows);
        }
        run.begin(st("SET SERVEROUTPUT ON", SqlStatement.Kind.SQLPLUS, "SET"), 16);
        run.message(RunListener.Tone.INFO, "DBMS-Output an");
        run.done(true, 0, 0);
        run.finish(1234, false);
        return run;
    }

    private static void testBuilder() {
        System.out.println("Bericht aus dem Protokoll");
        RunRecord run = sampleRun(0);
        check("Protokoll: 7 Schritte, 5 gezählte Anweisungen (ohne PROMPT und SET), 2 Fehler",
                run.getSteps().size() == 7 && run.statementCount() == 5 && run.errorCount() == 2);
        Report r = ReportBuilder.ofRuns("Prüfung", Collections.singletonList(run), "letzter Lauf", 0L, null);
        List<Report.Entry> all = r.getChapters().get(0).getEntries();
        check("Einträge: Zwischenüberschrift aus PROMPT, 5 Anweisungen, Meldung aus SET – ohne Kapitelüberschrift",
                all.size() == 7 && all.get(0).getType() == Report.EntryType.CAPTION && all.get(0).getText().equals("Teil 1: Orte")
                && all.get(6).getType() == Report.EntryType.NOTE && all.get(6).getText().equals("DBMS-Output an")
                && r.getChapters().get(0).getHeading() == null && r.statements().size() == 5);
        Report.Entry q = r.statements().get(0);
        check("Abfrage: Nummer 1, Zeile 2, Tabelle mit 3 Zeilen, NULL bleibt NULL, Zahlenspalten rechtsbündig",
                q.getLabel().equals("1") && q.getLine() == 2 && q.getTable().getRows().size() == 3
                && q.getTable().getRows().get(1)[2] == null && q.getTable().isNumeric(0) && q.getTable().isNumeric(2)
                && !q.getTable().isNumeric(1));
        check("Texttabelle und „Zeilen geladen“ fallen weg (die Tabelle steht im Bericht), Ausgang „3 Zeilen“",
                q.getMessages().isEmpty() && q.getOutcome().equals("3 Zeilen"));
        check("Ausgänge: „1 Zeile aktualisiert“, „ORA-00942“, „Kompilierfehler“, „PL/SQL-Block ausgeführt“",
                r.statements().get(1).getOutcome().equals("1 Zeile aktualisiert")
                && r.statements().get(2).getOutcome().equals("ORA-00942")
                && r.statements().get(3).getOutcome().equals("Kompilierfehler")
                && r.statements().get(4).getOutcome().equals("PL/SQL-Block ausgeführt"));
        Report.Entry err = r.statements().get(2);
        check("Fehler mit Text und Zeile; Kompilierfehler mit Einzelfehlern",
                err.getStatus() == Report.Status.ERROR && err.getErrorLine() == 6
                && err.getErrorText().startsWith("ORA-00942") && r.statements().get(3).getErrorDetails().size() == 1);
        check("Zusammenfassung: „5 Anweisungen · 2 Fehler · 1,23 s“; Kopf mit Verbindung, Schema, Worksheet",
                r.summaryLine().equals("5 Anweisungen · 2 Fehler · 1,23 s") && r.hasSummary()
                && meta(r, "Verbindung").equals("CTX_DEMO · CTX_DEMO@PDBORCL") && meta(r, "Schema").equals("CTX_DEMO")
                && meta(r, "Worksheet").equals("pruefung.sql") && meta(r, "Ergebnis").equals("5 Anweisungen · 2 Fehler"));

        RunRecord second = sampleRun(0);
        RunRecord commit = new RunRecord(RunRecord.Kind.COMMIT, "pruefung.sql", null, "CTX_DEMO", "CTX_DEMO@PDBORCL",
                "ctx_demo", System.currentTimeMillis());
        commit.message(RunListener.Tone.OK, "Commit ausgeführt (0,00 s)");
        commit.finish(4, false);
        Report r2 = ReportBuilder.ofRuns("Alles", Arrays.asList(run, second, commit), "ganze Ausgabe", 0L, null);
        check("Mehrere Läufe: je Lauf ein Kapitel mit Überschrift, Nummern „2.3“, Commit als Meldung",
                r2.getChapters().size() == 3 && r2.getChapters().get(1).getHeading().startsWith("Lauf 2 · Skriptlauf")
                && r2.statements().get(7).getLabel().equals("2.3") && r2.getKind().equals("Ausgabe")
                && r2.getChapters().get(2).getEntries().get(0).getText().equals("Commit ausgeführt (0,00 s)")
                && r2.getStatements() == 10 && r2.getErrors() == 4);

        RunProtocol proto = new RunProtocol();
        List<ResultCursor.Column> one = Arrays.asList(new ResultCursor.Column("A", "NUMBER", Types.NUMERIC));
        Cell[] same = {num(1)};
        for (int k = 0; k < 3; k++) {
            RunRecord big = new RunRecord(RunRecord.Kind.STATEMENT, "SQL 1", null, "P", "P@X", "p", k);
            big.begin(st("SELECT a FROM t", SqlStatement.Kind.QUERY, "SELECT"), 1);
            big.result(ResultCursor.memory(new Object(), one, Collections.nCopies(100000, same)));
            big.done(true, 1, 100000);
            big.finish(1, false);
            proto.add(big);
        }
        check("Protokoll hält höchstens " + RunProtocol.MAX_ROWS + " Ergebniszeilen: von 3 × 100 000 bleiben die jüngsten 2",
                proto.getRuns().size() == 2 && proto.getDropped() == 1 && proto.last().getStartedAt() == 2);

        List<ResultCursor.Column> cols = Arrays.asList(new ResultCursor.Column("A", "NUMBER", Types.NUMERIC));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < 10; i++) {
            rows.add(new Cell[] {num(i)});
        }
        ResultCursor c = ResultCursor.memory(new Object(), cols, rows);
        Report g = ReportBuilder.ofResult("Ergebnis", c, new int[] {2, 5, 7}, "DB02", "db02", "SQL 1", 0L, null);
        check("Ergebnis aus dem Grid: nur die Auswahl (3 von 10), ohne Zusammenfassung, Kopf mit Zeilen",
                g.statements().get(0).getTable().getRows().size() == 3 && g.statements().get(0).getTable().getRows().get(1)[0].equals("5")
                && !g.hasSummary() && meta(g, "Zeilen").equals("Auswahl: 3 von 10") && meta(g, "Schema").equals("DB02"));
    }

    private static String meta(Report r, String key) {
        for (String[] m : r.getMeta()) {
            if (m[0].equals(key)) {
                return m[1];
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ Schreiben

    private static void testWriters(File home) throws Exception {
        System.out.println("PDF und HTML");
        PrintColors colors = PrintColors.of(new Color(0x4FD1C5));
        Report r = ReportBuilder.ofRuns("Prüfung", Collections.singletonList(sampleRun(0)), "letzter Lauf",
                System.currentTimeMillis(), colors.accentHex());
        File pdf = new File(home, "pruefung.pdf");
        PdfReport.Result res = PdfReport.write(r, colors, PdfReport.Orientation.AUTO, pdf);
        PdfProbe p = new PdfProbe(Files.readAllBytes(pdf.toPath()));
        String text = p.allText();
        check("PDF ohne breite Tabelle: Hochformat, Querverweise stimmen, " + res.getPages() + " Seite(n)",
                p.problem == null && !res.isLandscape() && !p.landscape() && p.pageCount() == res.getPages());
        check("Kopf: Titel, Art, Kopfangaben in Großbuchstaben",
                text.contains("Prüfung\n") && text.contains("Skriptlauf · Bericht aus Oracle_Developer")
                && text.contains("VERBINDUNG") && text.contains("CTX_DEMO · CTX_DEMO@PDBORCL"));
        check("Anweisungen mit Nummer, Status und Dauer; Zwischenüberschrift; Fehler mit ORA-Code und Zeile",
                text.contains("Teil 1: Orte") && text.contains("Fehler") && text.contains("ORA-00942: Tabelle oder View nicht vorhanden")
                && text.contains("in Zeile 6") && text.contains("Zeile 10: PLS-00201: Bezeichner 'X' muss deklariert werden"));
        check("Tabelle: Kopf, Werte mit Sonderzeichen, Zusammenfassung, „Seite 1 von n“",
                text.contains("EINWOHNER") && text.contains("Gröde <Warft> & „Küste“") && text.contains("Zusammenfassung")
                && text.contains("5 Anweisungen · 2 Fehler · 1,23 s") && text.contains("Seite 1 von " + res.getPages()));
        check("Lesezeichen je Anweisung, Zwischenüberschrift und Zusammenfassung; Verweise aus der Zusammenfassung",
                p.outlineCount() == 7 && p.linkCount() == 5);
        check("Texttabelle aus der Ausgabe steht nicht im Bericht", !text.contains("ID  NAME  EINWOHNER"));

        Report wide = ReportBuilder.ofRuns("Breit", Collections.singletonList(sampleRun(60)), "letzter Lauf",
                System.currentTimeMillis(), colors.accentHex());
        check("Breite Tabelle: automatisch quer", PdfReport.needsLandscape(wide));
        File wpdf = new File(home, "breit.pdf");
        PdfReport.Result wl = PdfReport.write(wide, colors, PdfReport.Orientation.AUTO, wpdf);
        PdfProbe wp = new PdfProbe(Files.readAllBytes(wpdf.toPath()));
        File hpdf = new File(home, "breit-hoch.pdf");
        PdfReport.Result wh = PdfReport.write(wide, colors, PdfReport.Orientation.PORTRAIT, hpdf);
        PdfProbe hp = new PdfProbe(Files.readAllBytes(hpdf.toPath()));
        check("Quer: alle 14 Spalten in einer Tabelle; Kopf auf jeder Seite der Tabelle wiederholt",
                wl.isLandscape() && wp.landscape() && !wp.allText().contains("Spalten 1–") && count(wp.allText(), "BESCHREIBUNG\n")
                >= 3 && wp.problem == null);
        String groupsText = groupCaptions(hp.allText());
        check("Hochformat erzwungen: Spaltengruppen, ab der zweiten mit der ersten Spalte vorn: " + groupsText,
                !wh.isLandscape() && groupsText.startsWith("Spalten 1–") && groupsText.contains("von 14 · erste Spalte wiederholt")
                && hp.problem == null);
        check("Lange Zellen enden nach vier Zeilen mit „…“", wp.allText().contains("\u2026\n"));
        File qpdf = new File(home, "quer.pdf");
        PdfReport.write(r, colors, PdfReport.Orientation.LANDSCAPE, qpdf);
        check("Querformat erzwungen", new PdfProbe(Files.readAllBytes(qpdf.toPath())).landscape());

        File html = new File(home, "pruefung.html");
        long size = HtmlReport.write(r, colors, html);
        String h = new String(Files.readAllBytes(html.toPath()), StandardCharsets.UTF_8);
        check("HTML: eine Datei, UTF-8, " + size + " Bytes, Akzentfarbe, Druck-Layout mit wiederholtem Tabellenkopf",
                h.startsWith("<!DOCTYPE html>") && h.contains("<meta charset=\"utf-8\">") && h.contains("--accent:" + colors.accentHex())
                && h.contains("thead{display:table-header-group}") && h.contains("@page{size:A4"));
        check("HTML maskiert Werte (kein Tag aus den Daten) und behält Umlaute",
                h.contains("Gröde &lt;Warft&gt; &amp; „Küste“") && !h.contains("<Warft>"));
        check("HTML: Anker je Anweisung, Inhalt, Zusammenfassung mit Verweisen, gefärbtes SQL",
                h.contains("id=\"a1-3\"") && h.contains("<nav class=\"toc\">") && h.contains("href=\"#a1-3\"")
                && h.contains("<span class=\"k\">SELECT</span>") && h.contains("class=\"st err\""));
        check("HTML: Zahlen rechtsbündig, NULL als leere Zelle", h.contains("<td class=\"r\">97</td>")
                && h.contains("<td class=\"null r\"></td>"));
    }

    private static String groupCaptions(String text) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        for (String line : text.split("\n")) {
            if (line.startsWith("Spalten ")) {
                out.add(line);
            }
        }
        return String.join(" | ", out);
    }

    private static int count(String text, String part) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(part, i)) >= 0) {
            n++;
            i += part.length();
        }
        return n;
    }

    // ------------------------------------------------------------------ Worksheet, Dialog, Knöpfe

    private static final class TestHost implements WorksheetManager.Host {
        final List<String> hints = new ArrayList<String>();
        String status = "";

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
        public void showView(String id) { }

        @Override
        public void caretMoved(String positionText) { }
    }

    private static void testWorksheet(final File home) throws Exception {
        System.out.println("Protokoll im Worksheet, Export-Dialog, Knöpfe");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ConnectionProfile prof = new ConnectionProfile();
        prof.setName("Küste");
        prof.setService("pdborcl");
        prof.setUser("demo");
        final SqlHistory history = new SqlHistory(new File(home, "h24.log"));
        final TestHost host = new TestHost();
        final WorksheetManager[] m = new WorksheetManager[1];
        final Worksheet[] ws = new Worksheet[1];
        final Settings settings = new Settings(new File(home, "s24.properties"));
        mgr.open(prof, "x".toCharArray());
        ui(() -> {
            DockPane dock = new DockPane();
            dock.setSize(1200, 700);
            m[0] = new WorksheetManager(dock, mgr, history, host);
            m[0].setSettings(settings);
            m[0].getReportExport().setOpenFiles(false);
            ws[0] = m[0].newWorksheet(null);
            check("Ohne Lauf ist „Exportieren …“ in der Ausgabe sichtbar, aber gesperrt",
                    m[0].getOutputView().getExportButton().isVisible() && !m[0].getOutputView().getExportButton().isEnabled());
            m[0].exportOutput();
            check("Export ohne Lauf gibt einen Hinweis statt eines leeren Berichts",
                    !host.hints.isEmpty() && host.hints.get(host.hints.size() - 1).startsWith("In der Ausgabe steht noch kein Lauf"));
            ws[0].getEditor().setText("PROMPT Anfang\nSELECT * FROM gen_250;\n\nUPDATE t SET a = 1;\n"
                    + "SELECT * FROM fehler;\nBEGIN put_line('Gruß aus der Ausgabe'); END;\n/\nSELECT * FROM dual;\n");
            m[0].runScript();
        });
        check("Skriptlauf endet", waitFor(() -> !ws[0].isRunning(), 6000));
        final RunProtocol[] proto = new RunProtocol[1];
        ui(() -> proto[0] = ws[0].getOutput().getProtocol());
        RunRecord run = proto[0].last();
        List<RunRecord.Step> steps = run.getSteps();
        check("Protokoll: ein Skriptlauf mit 6 Schritten, Verbindung und Benutzer",
                proto[0].getRuns().size() == 1 && run.getKind() == RunRecord.Kind.SCRIPT && steps.size() == 6
                && run.getConnection().equals(prof.shortLabel()) && run.getUser().equals("DEMO") && run.isFinished());
        check("Zeilen im Worksheet: PROMPT 1, SELECT 2, UPDATE 4, Fehler 5, Block 6, dual 8",
                steps.get(0).getLine() == 1 && steps.get(1).getLine() == 2 && steps.get(2).getLine() == 4
                && steps.get(3).getLine() == 5 && steps.get(4).getLine() == 6 && steps.get(5).getLine() == 8);
        check("Abfrage mit 200 geladenen Zeilen; geschlossen vor dem Ende, also „weitere vorhanden“",
                steps.get(1).getResult() != null && steps.get(1).getResult().getRowCount() == 200 && steps.get(1).hasMoreRows()
                && steps.get(1).getResult().isCut());
        check("Fehler mit ORA-00942 und Zeile 5; Block mit DBMS-Output; Dauer je Anweisung",
                steps.get(3).hasError() && steps.get(3).getErrorCode() == 942 && steps.get(3).getErrorLine() == 5
                && hasMessage(steps.get(4), RunListener.Tone.DBMS, "Gruß aus der Ausgabe") && steps.get(2).getMillis() >= 0);
        check("Die Texttabelle steht im Protokoll als eigener Ton (TABLE) und bleibt in der Ausgabe sichtbar",
                hasTone(steps.get(1), RunListener.Tone.TABLE) && ws[0].getOutput().getText().contains("STREET_NAME"));
        final boolean[] enabled = new boolean[1];
        ui(() -> enabled[0] = m[0].getOutputView().getExportButton().isEnabled());
        check("Nach dem Lauf ist „Exportieren …“ frei", enabled[0]);

        // Dialog füllen und „Exportieren“ drücken, ohne ihn zu zeigen
        final ExportDialog[] seen = new ExportDialog[1];
        final File outPdf = new File(home, "bericht.pdf");
        m[0].getReportExport().setAsker(d -> {
            seen[0] = d;
            d.setConfirmOverwrite(false);
            d.getTitleField().setText("Prüflauf Küste");
            d.getFileField().setText(outPdf.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        final ReportExport.Done[] done = new ReportExport.Done[1];
        m[0].getReportExport().setDoneListener(x -> done[0] = x);
        final int[] executedBefore = {db.executed.size()};
        ui(() -> m[0].exportOutput());
        check("Dialog: Titel vorgeschlagen, Umfang „Letzter Lauf · 5 Anweisungen“, PDF vorgewählt",
                seen[0] != null && seen[0].getScopeBox().getItemCount() == 1
                && String.valueOf(seen[0].getScopeBox().getItemAt(0)).equals("Letzter Lauf · 5 Anweisungen")
                && seen[0].getFormatBox().getSelectedItem() == ExportDialog.Format.PDF
                && seen[0].getOrientationBox().isEnabled());
        check("Bericht geschrieben, Statuszeile nennt Datei und Seiten", waitFor(() -> done[0] != null, 8000)
                && done[0].getError() == null && outPdf.isFile() && host.status.startsWith("Bericht gespeichert: bericht.pdf ("));
        PdfProbe p = new PdfProbe(Files.readAllBytes(outPdf.toPath()));
        String t = p.allText();
        check("PDF des Laufs: Titel, Zwischenüberschrift „Anfang“, ORA-00942 in Zeile 5, DBMS-Output, 200 Zeilen mit Hinweis",
                p.problem == null && t.contains("Prüflauf Küste") && t.contains("Anfang\n")
                && t.contains("in Zeile 5") && t.contains("Gruß aus der Ausgabe")
                && t.contains("Ergebnis · 250 Zeilen") == false && t.contains("Ergebnis · 200 Zeilen · 6 Spalten · weitere Zeilen in der Datenbank nicht geladen")
                && t.contains("Strandallee") && t.contains("5 Anweisungen · 1 Fehler"));
        check("Geometrie als Kurzform, CLOB als Text", t.contains("Linie · ") && t.contains("Abschnitt 1, Tempo 30"));
        check("Der Export liest nichts aus der Datenbank (alles kommt aus dem Protokoll)", db.executed.size() == executedBefore[0]);
        check("Einstellungen gemerkt: Format, Seitenformat, Öffnen, Ordner",
                "PDF".equals(settings.get("export.format", null)) && "AUTO".equals(settings.get("export.seitenformat", null))
                && settings.get("export.ordner", "").equals(home.getPath()));

        // HTML, ganze Ausgabe (zweiter Lauf)
        ui(() -> {
            ws[0].getEditor().setText("SELECT * FROM dual");
            m[0].runStatement();
        });
        check("Zweiter Lauf (eine Anweisung)", waitFor(() -> !ws[0].isRunning() && proto[0].getRuns().size() == 2, 5000)
                && proto[0].last().getKind() == RunRecord.Kind.STATEMENT && proto[0].last().getSteps().size() == 1);
        final File outHtml = new File(home, "alles.html");
        done[0] = null;
        m[0].getReportExport().setAsker(d -> {
            seen[0] = d;
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.HTML);
            d.getScopeBox().setSelectedIndex(1);
            d.getFileField().setText(new File(home, "alles.pdf").getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m[0].exportOutput());
        check("Umfang „Ganze Ausgabe · 2 Läufe“; HTML sperrt das Seitenformat und ändert die Endung",
                seen[0].getScopeBox().getItemCount() == 2 && !seen[0].getOrientationBox().isEnabled()
                && seen[0].getResult() != null && seen[0].getResult().getFile().getName().equals("alles.html"));
        check("HTML geschrieben", waitFor(() -> done[0] != null, 8000) && done[0].getError() == null && outHtml.isFile());
        String h = new String(Files.readAllBytes(outHtml.toPath()), StandardCharsets.UTF_8);
        check("HTML mit zwei Kapiteln „Lauf 1 · Skriptlauf“ und „Lauf 2 · Anweisung“, Nummern 2.1",
                h.contains("Lauf 1 · Skriptlauf") && h.contains("Lauf 2 · Anweisung") && h.contains(">2.1<")
                && h.contains("ganze Ausgabe · 2 Läufe"));
        check("Format HTML gemerkt", "HTML".equals(settings.get("export.format", null)));

        // Abbruch im Dialog
        done[0] = null;
        m[0].getReportExport().setAsker(d -> {
            d.getCancelButton().doClick();
            return d.getResult();
        });
        ui(() -> m[0].exportOutput());
        Thread.sleep(200);
        check("Abbrechen schreibt nichts", done[0] == null);

        // Fehlende Angaben im Dialog
        final String[] msg = new String[2];
        m[0].getReportExport().setAsker(d -> {
            d.getTitleField().setText(" ");
            d.getExportButton().doClick();
            msg[0] = d.getMessage();
            d.getTitleField().setText("x");
            d.getFileField().setText(new File(new File(home, "gibt-es-nicht"), "x.pdf").getPath());
            d.getExportButton().doClick();
            msg[1] = d.getMessage();
            return d.getResult();
        });
        ui(() -> m[0].exportOutput());
        check("Dialog prüft Titel und Ordner: " + msg[0] + " / " + msg[1],
                msg[0].startsWith("Bitte einen Titel") && msg[1].startsWith("Den Ordner gibt es nicht"));

        // Ergebnis-Grid: Auswahl und alle Zeilen
        ui(() -> {
            ws[0].getEditor().setText("SELECT * FROM gen_250");
            m[0].runStatement();
        });
        check("Grid zeigt 200 von 250", waitFor(() -> !ws[0].isRunning() && m[0].getResultView().getResult() != null
                && m[0].getResultView().getResult().getRowCount() == 200, 5000));
        final boolean[] gridButton = new boolean[1];
        ui(() -> gridButton[0] = findButton(m[0].getResultView(), "Exportieren …") != null
                && findButton(m[0].getResultView(), "CSV") != null);
        check("Grid hat „Exportieren …“ neben „CSV“", gridButton[0]);
        final File sel = new File(home, "auswahl.pdf");
        done[0] = null;
        m[0].getReportExport().setAsker(d -> {
            seen[0] = d;
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.PDF);
            d.getScopeBox().setSelectedIndex(2);
            d.getFileField().setText(sel.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> {
            m[0].getResultView().selectRows(new int[] {4, 9, 1});
            m[0].exportResult();
        });
        check("Umfänge im Grid: geladen (200), alle (Rest nachladen), Auswahl (3 Zeilen)",
                seen[0].getScopeBox().getItemCount() == 3
                && String.valueOf(seen[0].getScopeBox().getItemAt(0)).equals("Geladene Zeilen · 200")
                && String.valueOf(seen[0].getScopeBox().getItemAt(2)).equals("Nur die Auswahl · 3 Zeilen"));
        check("Auswahl als PDF: genau 3 Zeilen, aufsteigend", waitFor(() -> done[0] != null, 8000) && done[0].getError() == null
                && done[0].getReport().statements().get(0).getTable().getRows().size() == 3
                && done[0].getReport().statements().get(0).getTable().getRows().get(0)[0].equals("2")
                && new PdfProbe(Files.readAllBytes(sel.toPath())).allText().contains("Auswahl: 3 von 200"));
        final File allFile = new File(home, "alle.html");
        done[0] = null;
        m[0].getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.HTML);
            d.getScopeBox().setSelectedIndex(1);
            d.getFileField().setText(allFile.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m[0].exportResult());
        check("„Alle Zeilen“ lädt den Rest nach: 250 Zeilen im Bericht und im Grid", waitFor(() -> done[0] != null, 8000)
                && done[0].getError() == null && done[0].getReport().statements().get(0).getTable().getRows().size() == 250
                && m[0].getResultView().getResult().getRowCount() == 250
                && count(new String(Files.readAllBytes(allFile.toPath()), StandardCharsets.UTF_8), "<tr>") == 251);

        ui(() -> {
            ws[0].getOutput().clear();
            enabled[0] = m[0].getOutputView().getExportButton().isEnabled();
        });
        check("„Leeren“ leert auch das Protokoll und sperrt den Knopf", proto[0].isEmpty() && !enabled[0]);
    }

    private static boolean hasMessage(RunRecord.Step s, RunListener.Tone tone, String text) {
        for (RunRecord.Message m : s.getMessages()) {
            if (m.getTone() == tone && m.getText().contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTone(RunRecord.Step s, RunListener.Tone tone) {
        for (RunRecord.Message m : s.getMessages()) {
            if (m.getTone() == tone) {
                return true;
            }
        }
        return false;
    }

    private static JButton findButton(java.awt.Container root, String text) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof JButton && text.equals(((JButton) c).getText())) {
                return (JButton) c;
            }
            if (c instanceof java.awt.Container) {
                JButton b = findButton((java.awt.Container) c, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            Thread.sleep(1200);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw24-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw24.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final boolean[] ok = new boolean[3];
        ui(() -> {
            ok[0] = w[0].getBefehle().finde("sheet.exportOutput") != null && w[0].getBefehle().finde("sheet.exportResult") != null;
            Worksheet ws = w[0].getSheets().newWorksheet(null);
            ws.getEditor().setText("PROMPT Hafen\nSELECT * FROM gen_12;\nSELECT * FROM fehler;\n");
            w[0].getSheets().getReportExport().setOpenFiles(false);
            w[0].getSheets().runScript();
        });
        check("Befehle „Ausgabe exportieren …“ (Strg+P) und „Ergebnis exportieren …“ sind da", ok[0]);
        check("Skript im Hauptfenster gelaufen", waitFor(() -> w[0].getSheets().getActive() != null
                && !w[0].getSheets().getActive().isRunning()
                && w[0].getSheets().getActive().getOutput().getProtocol().last() != null
                && w[0].getSheets().getActive().getOutput().getProtocol().last().isFinished(), 6000));
        final ExportDialog[] dlg = new ExportDialog[1];
        final File out = new File(home, "hauptfenster.pdf");
        final ReportExport.Done[] done = new ReportExport.Done[1];
        w[0].getSheets().getReportExport().setDoneListener(x -> done[0] = x);
        w[0].getSheets().getReportExport().setAsker(d -> {
            dlg[0] = d;
            d.setConfirmOverwrite(false);
            d.getFileField().setText(out.getPath());
            if (System.getProperty("oradev.shots") != null) {
                JFrame f = new JFrame("Export");
                f.setContentPane(d.getDialog().getContentPane());
                f.setSize(760, 470);
                f.setVisible(true);
                new Thread(() -> {
                    shot(f.getContentPane(), "export_dialog");
                    SwingUtilities.invokeLater(f::dispose);
                }).start();
            }
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> w[0].getBefehle().finde("sheet.exportOutput").ausfuehren());
        check("Strg+P öffnet den Dialog und schreibt den Bericht", waitFor(() -> done[0] != null, 8000)
                && done[0].getError() == null && out.isFile() && dlg[0] != null);
        Thread.sleep(1500);
        shot(w[0].getFrame().getRootPane(), "export_hauptfenster");
        ui(() -> {
            ResultGrid g = w[0].getSheets().getResultView();
            ok[1] = findButton(g, "Exportieren …") != null;
            ok[2] = w[0].getSheets().getOutputView().getExportButton().isEnabled();
        });
        check("Im Hauptfenster: Knopf im Grid, Knopf in der Ausgabe frei", ok[1] && ok[2]);
        ui(() -> w[0].getFrame().dispose());
    }
}
