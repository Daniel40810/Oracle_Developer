package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.report.Report;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.RunRecord;
import com.dan.oradev.report.XlsxReport;
import com.dan.oradev.report.XlsxWriter;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 25: Export als Excel-Arbeitsmappe (.xlsx) mit eigenem
 * Schreiber. Geprüft werden die Bausteine (Spaltenbuchstaben, Blattnamen,
 * Datum als Excel-Zahl, Zahlen bis 15 Stellen, XML-Maskierung), der Aufbau der
 * Mappen für Ausgabe und Grid, die Zeilengrenze je Format, der Export-Dialog
 * mit „Excel“ und das Programmende bei blockiertem EDT (Rückmeldung von Daniel
 * zu Phase 24). Gegen die echte Datenbank prüft {@link Phase25Check}.
 */
public final class Phase25SmokeTest {

    private static int passed;
    private static int failed;

    private Phase25SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test25").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testParts();
            testWriter(home);
            testProtocolBook(home);
            testResultBook(home);
            testLimits(home);
            testExport(home);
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

    /** Beendet den Lauf; hängt das Programmende länger als fünf Sekunden, zeigt der Wächter die Fäden und beendet hart. */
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
        }, "phase25-waechter");
        guard.setDaemon(true);
        guard.start();
        System.exit(code);
    }

    // ------------------------------------------------------------------ Bausteine

    private static void testParts() {
        System.out.println("Bausteine");
        check("Spaltenbuchstaben: 1 = A, 26 = Z, 27 = AA, 703 = AAA, 16384 = XFD",
                XlsxWriter.column(1).equals("A") && XlsxWriter.column(26).equals("Z") && XlsxWriter.column(27).equals("AA")
                && XlsxWriter.column(703).equals("AAA") && XlsxWriter.column(16384).equals("XFD"));
        Set<String> taken = new HashSet<String>();
        String a = XlsxWriter.sheetName("1 SELECT [a]/b:c*d?e\\f", taken);
        taken.add(a.toLowerCase());
        String b = XlsxWriter.sheetName("1 select [A]/B:C*D?E\\F", taken);
        taken.add(b.toLowerCase());
        String longName = XlsxWriter.sheetName("Ein sehr langer Blattname über einunddreißig Zeichen", taken);
        String quote = XlsxWriter.sheetName("'Hafen'", taken);
        check("Blattnamen: ohne [ ] : * ? / \\, eindeutig ohne Groß/klein („ (2)“), höchstens 31 Zeichen, ohne Hochkomma am Rand: "
                + a + " | " + b + " | " + longName,
                a.equals("1 SELECT _a__b_c_d_e_f") && b.equals("1 select _A__B_C_D_E_F (2)") && longName.length() <= 31
                && quote.equals("Hafen") && XlsxWriter.sheetName("  ", taken).equals("Blatt"));
        String full = XlsxWriter.sheetName("Übersicht Übersicht Übersicht ü", Collections.singleton("übersicht übersicht übersicht ü"));
        check("Eindeutig auch an der Längengrenze: " + full, full.length() <= 31 && full.endsWith(" (2)"));
        check("Datum als Excel-Zahl: 13.12.2026 = 46369, 1.3.1900 = 61, 12 Uhr = ,5, Millisekunden genau",
                "46369".equals(XlsxWriter.dateSerial("2026-12-13")) && "61".equals(XlsxWriter.dateSerial("1900-03-01"))
                && "46369.5".equals(XlsxWriter.dateSerial("2026-12-13 12:00:00"))
                && "46369.500011574074".equals(XlsxWriter.dateSerial("2026-12-13 12:00:01"))
                && XlsxWriter.dateSerial("2026-12-13 14:30:15.250").startsWith("46369.6043431712"));
        check("Vor dem 1.3.1900 und Unfug bleibt Text; Uhrzeit-Art: ohne, Sekunden, Millisekunden",
                XlsxWriter.dateSerial("1900-02-28") == null && XlsxWriter.dateSerial("1066-10-14") == null
                && XlsxWriter.dateSerial("13.12.2026") == null && XlsxWriter.dateSerial("2026-02-30") == null
                && XlsxWriter.timePart("2026-12-13") == 0 && XlsxWriter.timePart("2026-12-13 10:00:00") == 1
                && XlsxWriter.timePart("2026-12-13 10:00:00.000") == 1 && XlsxWriter.timePart("2026-12-13 10:00:00.125") == 2);
        check("Zahlen: -7.250 → -7.25, 1.5E10 → 15000000000, 15 Stellen bleiben Zahl, 16 und mehr werden Text",
                "-7.25".equals(XlsxWriter.numberText("-7.250")) && "15000000000".equals(XlsxWriter.numberText("1.5E10"))
                && "123456789012345".equals(XlsxWriter.numberText("123456789012345"))
                && XlsxWriter.numberText("1234567890123456") == null && XlsxWriter.numberText("12345678901234567890") == null
                && "0.1".equals(XlsxWriter.numberText(".1")) && "0".equals(XlsxWriter.numberText("-0.000")));
        check("Unendlich, NaN, Unfug und Riesenexponent sind keine Zahlen; sehr kleine in E-Schreibweise",
                XlsxWriter.numberText("Infinity") == null && XlsxWriter.numberText("-Infinity") == null
                && XlsxWriter.numberText("NaN") == null && XlsxWriter.numberText("12a") == null
                && XlsxWriter.numberText("1E400") == null && "1E-200".equals(XlsxWriter.numberText("1E-200"))
                && XlsxWriter.isInteger("15000000000") && !XlsxWriter.isInteger("-7.25") && !XlsxWriter.isInteger("1E-200"));
    }

    // ------------------------------------------------------------------ Schreiber

    private static void testWriter(File home) throws Exception {
        System.out.println("Schreiber");
        XlsxWriter w = new XlsxWriter(PrintColors.of(new Color(0x4FD1C5)));
        w.setInfo("Größe & <Test>", "Fuß & Zeile", new java.util.Date(0));
        XlsxWriter.Sheet s = w.addSheet("Daten");
        s.addRow(XlsxWriter.Value.text("A", XlsxWriter.Style.HEADER), XlsxWriter.Value.text("B", XlsxWriter.Style.HEADER));
        s.addRow(XlsxWriter.Value.text("x\u0001y <&> \"q\" 😀 \uD800", XlsxWriter.Style.NONE),
                XlsxWriter.Value.number("42", XlsxWriter.Style.INTEGER));
        s.addRow(null, XlsxWriter.Value.text("nur B", XlsxWriter.Style.NONE));
        s.addRow();
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 40000; i++) {
            huge.append('x');
        }
        s.addRow(XlsxWriter.Value.text(huge.toString(), XlsxWriter.Style.WRAP));
        s.setFreezeRows(1);
        s.setAutoFilter(1, 2, 0);
        s.setPrintTitleRow(1);
        s.setWidths(12, 30);
        XlsxWriter.Sheet t = w.addSheet("Daten");
        t.addRow(XlsxWriter.Value.text("zurück", XlsxWriter.Style.LINK));
        t.link(1, 1, "Daten");
        File f = new File(home, "schreiber.xlsx");
        try (java.io.OutputStream out = new java.io.FileOutputStream(f)) {
            w.write(out);
        }
        XlsxProbe p = new XlsxProbe(f);
        check("Mappe: alle Teile wohlgeformt, Inhaltstypen je Blatt, Titel maskiert: " + p.problem,
                p.problem == null && p.parts.containsKey("xl/workbook.xml") && p.parts.containsKey("xl/styles.xml")
                && p.parts.containsKey("_rels/.rels") && p.title.equals("Größe & <Test>") && p.sheets.size() == 2);
        XlsxProbe.Sheet d = p.sheet("Daten");
        check("Zweites Blatt gleichen Namens heißt „Daten (2)“", p.names().equals(Arrays.asList("Daten", "Daten (2)")));
        check("Text bleibt Text (Steuerzeichen und einzelne Surrogate fallen weg, Emoji bleibt), Zahl ist Zahl",
                d.text("A2").equals("xy <&> \"q\" 😀 ") && d.get("A2").type.equals("inlineStr") && d.get("B2").isNumber()
                && d.get("B2").number() == 42 && p.format(d.get("B2")).equals("0"));
        check("Leere Zellen und leere Zeilen werden nicht geschrieben", d.get("A3") == null && d.text("B3").equals("nur B")
                && d.get("A4") == null && d.lastRow == 5);
        check("Zelle höchstens 32 767 Zeichen, dann „…“", d.text("A5").length() == XlsxWriter.MAX_TEXT && d.text("A5").endsWith("\u2026"));
        check("Kopf fixiert, Autofilter A1:B5, Breiten, Druck: Kopfzeile wiederholt, Fußzeile maskiert",
                "A2/frozen".equals(d.freeze) && "A1:B5".equals(d.filter) && d.widths.equals(Arrays.asList(12.0, 30.0))
                && p.definedNames.contains("_xlnm.Print_Titles@0='Daten'!$1:$1")
                && p.definedNames.contains("_xlnm._FilterDatabase@0='Daten'!$A$1:$B$5")
                && d.footer.equals("&L&8Fuß && Zeile&R&8Seite &P von &N"));
        check("Verweis auf ein anderes Blatt (in Hochkommas)", "'Daten'!A1".equals(p.sheet("Daten (2)").links.get("A1")));
        check("Formate: Datum dd.mm.yyyy, mit Uhrzeit, mit Millisekunden, Dauer 0.00",
                p.formatCodes.get(164).equals("dd.mm.yyyy") && p.formatCodes.get(165).equals("dd.mm.yyyy hh:mm:ss")
                && p.formatCodes.get(166).equals("dd.mm.yyyy hh:mm:ss.000") && p.formatCodes.get(167).equals("0.00")
                && p.numFmts.size() == XlsxWriter.Style.values().length);

        final int many = 200000;
        XlsxWriter big = new XlsxWriter(null);
        XlsxWriter.Sheet bs = big.addSheet("Viel");
        bs.addRow(XlsxWriter.Value.text("N", XlsxWriter.Style.HEADER), XlsxWriter.Value.text("T", XlsxWriter.Style.HEADER));
        bs.setSource(new XlsxWriter.RowSource() {
            @Override
            public int rows() {
                return many;
            }

            @Override
            public int columns() {
                return 2;
            }

            @Override
            public XlsxWriter.Value value(int row, int column) {
                return column == 0 ? XlsxWriter.Value.number(String.valueOf(row), XlsxWriter.Style.INTEGER)
                        : XlsxWriter.Value.text("Zeile " + row, XlsxWriter.Style.NONE);
            }
        });
        File bf = new File(home, "viel.xlsx");
        long t0 = System.currentTimeMillis();
        try (java.io.OutputStream out = new java.io.FileOutputStream(bf)) {
            big.write(out);
        }
        long ms = System.currentTimeMillis() - t0;
        check("200 000 Zeilen aus der Quelle geschrieben in " + ms + " ms, " + bf.length() / 1024 + " KB; letzte Zeile 200001",
                lastRow(bf, 1) == many + 1 && ms < 20000);
    }

    /** Letzte Zeilennummer eines Blatts, ohne es ganz zu lesen. */
    static int lastRow(File book, int sheet) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(book))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.getName().equals("xl/worksheets/sheet" + sheet + ".xml")) {
                    return lastRowIn(zip);
                }
            }
        }
        return -1;
    }

    private static int lastRowIn(InputStream in) throws Exception {
        byte[] buf = new byte[1 << 16];
        String carry = "";
        int last = -1;
        int n;
        while ((n = in.read(buf)) > 0) {
            String s = carry + new String(buf, 0, n, StandardCharsets.ISO_8859_1);
            int i = s.lastIndexOf("<row r=\"");
            if (i >= 0) {
                int end = s.indexOf('"', i + 8);
                if (end > 0) {
                    last = Integer.parseInt(s.substring(i + 8, end));
                }
            }
            carry = s.substring(Math.max(0, s.length() - 32));
        }
        return last;
    }

    // ------------------------------------------------------------------ Mappe der Ausgabe

    private static void testProtocolBook(File home) throws Exception {
        System.out.println("Mappe der Ausgabe");
        PrintColors colors = PrintColors.of(new Color(0x4FD1C5));
        RunRecord one = Phase24SmokeTest.sampleRun(0);
        RunRecord two = Phase24SmokeTest.sampleRun(40);
        Report r = ReportBuilder.ofRuns("Prüfung", Arrays.asList(one, two), "ganze Ausgabe", System.currentTimeMillis(),
                colors.accentHex(), ReportExport.MAX_ROWS_EXCEL);
        File f = new File(home, "ausgabe.xlsx");
        int count = XlsxReport.write(r, colors, f);
        XlsxProbe p = new XlsxProbe(f);
        check("Blätter: Übersicht, je Ergebnis eins, SQL und Meldungen: " + p.names(), p.problem == null && count == 5
                && p.names().equals(Arrays.asList("Übersicht", "1.1 SELECT", "2.1 SELECT", "2.6 SELECT", "SQL und Meldungen")));
        XlsxProbe.Sheet o = p.sheet("Übersicht");
        check("Übersicht: Titel, Art, Kopfangaben, Registerfarbe, quer",
                o.text("A1").equals("Prüfung") && o.text("A2").startsWith("Ausgabe · Bericht")
                && o.text("A4").equals("Verbindung") && o.text("B4").equals("CTX_DEMO · CTX_DEMO@PDBORCL") && o.tabColor != null
                && "landscape".equals(o.orientation));
        int head = rowOf(o, "A", "Nr");
        check("Zusammenfassung als Tabelle mit Filter: Nummer, Zeile, Anweisung, Ergebnis, Dauer, Status, Blatt",
                head > 0 && o.text("C" + head).equals("Anweisung") && o.text("G" + head).equals("Blatt")
                && ("A" + head + ":G" + (head + 11)).equals(o.filter) && o.text("A" + (head + 1)).equals("1.1")
                && o.get("B" + (head + 1)).isNumber() && o.text("C" + (head + 1)).startsWith("SELECT id, name")
                && o.text("D" + (head + 1)).equals("3 Zeilen") && o.text("F" + (head + 3)).equals("Fehler"));
        check("Dauer als Zahl in Sekunden mit zwei Stellen", o.get("E" + (head + 1)).isNumber()
                && p.format(o.get("E" + (head + 1))).equals("0.00"));
        check("Verweise aus der Übersicht auf die Ergebnisblätter",
                "'1.1 SELECT'!A1".equals(o.links.get("G" + (head + 1))) && "'2.6 SELECT'!A1".equals(o.links.get("G" + (head + 11)))
                && o.links.size() == 3);
        check("Zusammenfassung unter der Tabelle: " + o.text("A" + (head + 13)),
                String.valueOf(o.text("A" + (head + 13))).matches("11 Anweisungen · 4 Fehler · \\d+,\\d\\d s"));
        XlsxProbe.Sheet q = p.sheet("1.1 SELECT");
        check("Ergebnisblatt: Kopf ab A1, fixiert, Filter, Kopfzeile beim Drucken wiederholt",
                q.text("A1").equals("ID") && q.text("C1").equals("EINWOHNER") && "A2/frozen".equals(q.freeze)
                && "A1:C4".equals(q.filter) && p.definedNames.contains("_xlnm.Print_Titles@1='1.1 SELECT'!$1:$1"));
        check("Werte: Zahlen als Zahl, Text mit Sonderzeichen, NULL als leere Zelle",
                q.get("A2").isNumber() && q.get("C2").number() == 97 && q.text("B3").equals("Gröde <Warft> & „Küste“")
                && q.get("C3") == null);
        XlsxProbe.Sheet wide = p.sheet("2.6 SELECT");
        check("Breites Ergebnis: 14 Spalten, 40 Zeilen, quer, Breiten zwischen 6 und 60",
                "A1:N41".equals(wide.filter) && "landscape".equals(wide.orientation) && wide.widths.size() == 14
                && Collections.max(wide.widths) <= 60 && Collections.min(wide.widths) >= 6
                && wide.text("J2").startsWith("Ein langer Text"));
        XlsxProbe.Sheet log = p.sheet("SQL und Meldungen");
        String all = String.join("\n", texts(log));
        check("SQL und Meldungen: Lauf-Überschriften, Zwischenüberschrift, ganzes SQL, Fehler mit Zeile, DBMS_OUTPUT",
                all.contains("Lauf 2 · Skriptlauf") && all.contains("Teil 1: Orte")
                && all.contains("CREATE OR REPLACE PROCEDURE p IS\nBEGIN\n  x;\nEND;")
                && all.contains("ORA-00942: Tabelle oder View nicht vorhanden\nin Zeile 6")
                && all.contains("PROCEDURE P mit Kompilierfehlern erstellt\nZeile 10: PLS-00201") && all.contains("DBMS_OUTPUT")
                && all.contains("Hallo") && all.contains("3 Zeilen · 3 Spalten") && ("A1:D" + log.lastRow).equals(log.filter));
        check("Texttabelle aus der Ausgabe steht nicht in der Mappe", !all.contains("ID  NAME  EINWOHNER"));
    }

    private static int rowOf(XlsxProbe.Sheet s, String col, String text) {
        for (int r = 1; r <= s.lastRow; r++) {
            if (text.equals(s.text(col + r))) {
                return r;
            }
        }
        return -1;
    }

    private static List<String> texts(XlsxProbe.Sheet s) {
        List<String> out = new ArrayList<String>();
        for (XlsxProbe.C c : s.cells.values()) {
            out.add(c.value);
        }
        return out;
    }

    // ------------------------------------------------------------------ Mappe aus dem Grid

    static ResultCursor typed(int n) {
        List<ResultCursor.Column> cols = Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("NAME", "VARCHAR2", Types.VARCHAR),
                new ResultCursor.Column("BETRAG", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("TAG", "DATE", Types.DATE),
                new ResultCursor.Column("ZEITPUNKT", "TIMESTAMP", Types.TIMESTAMP),
                new ResultCursor.Column("HISTORISCH", "DATE", Types.DATE),
                new ResultCursor.Column("MESSWERT", "BINARY_DOUBLE", Types.DOUBLE),
                new ResultCursor.Column("ORT", "MDSYS.SDO_GEOMETRY", Types.STRUCT));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < n; i++) {
            Geometry g = new Geometry(2001, 8307, Collections.singletonList(new Geometry.Part(Geometry.Part.Type.POINT,
                    new double[] {10.87 + i / 100.0, 54.0}, false)));
            rows.add(new Cell[] {new Cell(String.valueOf(i + 1), Cell.Kind.NUMBER),
                new Cell("Niendorf " + (i + 1) + " <Hafen>", Cell.Kind.TEXT),
                new Cell(i == 1 ? "12345678901234567890" : "-7.250", Cell.Kind.NUMBER),
                new Cell("2026-12-13", Cell.Kind.DATE), new Cell("2026-12-13 14:30:15.250", Cell.Kind.DATE),
                new Cell("1362-01-16", Cell.Kind.DATE), new Cell(i == 2 ? "Infinity" : "1.5E10", Cell.Kind.NUMBER),
                new Cell(g)});
        }
        rows.add(new Cell[] {Cell.NULL, Cell.NULL, Cell.NULL, Cell.NULL, Cell.NULL, Cell.NULL, Cell.NULL, Cell.NULL});
        return ResultCursor.memory(new Object(), cols, rows);
    }

    private static void testResultBook(File home) throws Exception {
        System.out.println("Mappe aus dem Grid");
        PrintColors colors = PrintColors.of(null);
        Report r = ReportBuilder.ofResult("Ergebnis Hafen", typed(4), null, "DB02 · DB02@PDBORCL", "db02", "SQL 1",
                System.currentTimeMillis(), colors.accentHex(), ReportExport.MAX_ROWS_EXCEL);
        File f = new File(home, "ergebnis.xlsx");
        int count = XlsxReport.write(r, colors, f);
        XlsxProbe p = new XlsxProbe(f);
        XlsxProbe.Sheet e = p.sheet("Ergebnis");
        check("Blätter „Ergebnis“ und „Info“", p.problem == null && count == 2 && p.names().equals(Arrays.asList("Ergebnis", "Info")));
        check("Zahlen: Ganzzahl mit Format 0, -7.25 als Zahl, 20 Stellen als Text (rechtsbündig), 1.5E10 als Zahl",
                e.get("A2").isNumber() && p.format(e.get("A2")).equals("0") && e.get("C2").number() == -7.25
                && e.get("C3").type.equals("inlineStr") && e.text("C3").equals("12345678901234567890")
                && e.get("G2").number() == 1.5e10);
        check("Datum als Excel-Datum (dd.mm.yyyy), Zeitstempel mit Millisekunden, vor 1900 als Text",
                e.get("D2").isNumber() && e.text("D2").equals("46369") && p.format(e.get("D2")).equals("dd.mm.yyyy")
                && p.format(e.get("E2")).equals("dd.mm.yyyy hh:mm:ss.000") && e.get("F2").type.equals("inlineStr")
                && e.text("F2").equals("1362-01-16"));
        check("BINARY_DOUBLE Unendlich als Text, Geometrie als WKT: " + e.text("H2"),
                e.text("G4").equals("Infinity") && e.get("G4").type.equals("inlineStr") && e.text("H2").startsWith("POINT")
                && e.text("H2").contains("10.87"));
        check("NULL-Zeile bleibt leer, Filter über alle 5 Datenzeilen", e.get("A6") == null && "A1:H6".equals(e.filter));
        check("Kopf der Zahlenspalten rechtsbündig (eigenes Format), übrige links",
                e.get("A1").style != e.get("B1").style && e.get("C1").style == e.get("A1").style);
        XlsxProbe.Sheet info = p.sheet("Info");
        String all = String.join("\n", texts(info));
        check("Info: Titel, Verbindung, Schema, Zeilen", info.text("A1").equals("Ergebnis Hafen")
                && all.contains("DB02 · DB02@PDBORCL") && all.contains("DB02") && all.contains("5, vollständig"));
    }

    // ------------------------------------------------------------------ Grenzen

    private static void testLimits(File home) throws Exception {
        System.out.println("Zeilengrenzen");
        check("Grenze je Format: PDF und HTML 10 000, Excel 1 048 575 (ein Blatt unter der Kopfzeile)",
                ReportExport.maxRows(ExportDialog.Format.PDF) == 10000 && ReportExport.maxRows(ExportDialog.Format.HTML) == 10000
                && ReportExport.maxRows(ExportDialog.Format.XLSX) == 1048575);
        List<ResultCursor.Column> one = Arrays.asList(new ResultCursor.Column("N", "NUMBER", Types.NUMERIC));
        Cell[] same = {new Cell("7", Cell.Kind.NUMBER)};
        ResultCursor c = ResultCursor.memory(new Object(), one, Collections.nCopies(25000, same));
        Report pdf = ReportBuilder.ofResult("x", c, null, null, null, null, 0L, null, ReportExport.maxRows(ExportDialog.Format.PDF));
        Report xl = ReportBuilder.ofResult("x", c, null, null, null, null, 0L, null, ReportExport.maxRows(ExportDialog.Format.XLSX));
        check("25 000 Zeilen: PDF nimmt 10 000, Excel alle",
                pdf.tables().get(0).size() == 10000 && pdf.tables().get(0).isShortened() && xl.tables().get(0).size() == 25000
                && !xl.tables().get(0).isShortened());

        ResultCursor huge = ResultCursor.memory(new Object(), one, Collections.nCopies(1100000, same));
        Report hr = ReportBuilder.ofResult("Riesig", huge, null, null, null, null, 0L, null, ReportExport.MAX_ROWS_EXCEL);
        File f = new File(home, "riesig.xlsx");
        long t0 = System.currentTimeMillis();
        XlsxReport.write(hr, PrintColors.of(null), f);
        long ms = System.currentTimeMillis() - t0;
        String info = sheetText(f, 2);
        check("1,1 Mio. Zeilen: Blatt voll bis Zeile 1 048 576, Hinweis im Info-Blatt (" + ms + " ms, "
                + f.length() / 1024 + " KB)", lastRow(f, 1) == XlsxWriter.MAX_ROWS
                && info.contains("Im Blatt die ersten 1.048.575 von 1.100.000 Zeilen"));
    }

    private static String sheetText(File book, int sheet) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(book))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.getName().equals("xl/worksheets/sheet" + sheet + ".xml")) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                    return new String(out.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ Dialog und Export

    private static final class Host implements ReportExport.Host {
        final List<String> hints = new ArrayList<String>();
        volatile String status = "";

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
    }

    private static void testExport(File home) throws Exception {
        System.out.println("Export-Dialog und Export");
        check("Endungen: .pdf → .xlsx, .xlsx → .html, ohne Endung angehängt",
                ExportDialog.withExtension("C:\\x\\Bericht.pdf", ExportDialog.Format.XLSX).equals("C:\\x\\Bericht.xlsx")
                && ExportDialog.withExtension("Bericht.XLSX", ExportDialog.Format.HTML).equals("Bericht.html")
                && ExportDialog.withExtension("Bericht", ExportDialog.Format.XLSX).equals("Bericht.xlsx"));
        final Host host = new Host();
        final ReportExport ex = new ReportExport(host);
        final Settings settings = new Settings(new File(home, "export25.properties"));
        ex.setSettings(settings);
        ex.setOpenFiles(false);
        final File out = new File(home, "grid.pdf");
        final ExportDialog[] dlg = new ExportDialog[1];
        final boolean[] orientation = new boolean[2];
        final ReportExport.Done[] done = new ReportExport.Done[1];
        ex.setDoneListener(d -> done[0] = d);
        ex.setAsker(d -> {
            dlg[0] = d;
            d.setConfirmOverwrite(false);
            d.getFileField().setText(out.getPath());
            orientation[0] = d.getOrientationBox().isEnabled();
            d.getFormatBox().setSelectedItem(ExportDialog.Format.XLSX);
            orientation[1] = d.getOrientationBox().isEnabled();
            d.getExportButton().doClick();
            return d.getResult();
        });
        final ResultCursor c = typed(3);
        ui(() -> ex.exportResult(c, new int[0], "DB02", "db02", "SQL 1", null));
        final File xlsx = new File(home, "grid.xlsx");
        check("Format „Excel“: Seitenformat gesperrt, Endung wird .xlsx", waitFor(() -> done[0] != null, 8000)
                && orientation[0] && !orientation[1] && done[0].getFormat() == ExportDialog.Format.XLSX
                && done[0].getFile().equals(xlsx) && xlsx.isFile());
        check("Fertig: 2 Blätter, Statuszeile „(2 Blätter, … KB)“, keine Fehlermeldung: " + host.status,
                done[0].getError() == null && done[0].getSheets() == 2 && done[0].getPages() == 0
                && host.status.contains("grid.xlsx (2 Blätter, ") && host.hints.isEmpty());
        check("Einstellung merkt sich Excel", "XLSX".equals(settings.get("export.format", null)));
        XlsxProbe p = new XlsxProbe(xlsx);
        check("Mappe aus dem Export lesbar, 3 Werte + NULL-Zeile", p.problem == null && "A1:H5".equals(p.sheet("Ergebnis").filter));

        done[0] = null;
        final Report[] seen = new Report[1];
        ex.setDoneListener(d -> {
            done[0] = d;
            seen[0] = d.getReport();
        });
        ex.setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getFileField().setText(new File(home, "noch-offen.xlsx").getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        File locked = new File(home, "noch-offen.xlsx.tmp");
        locked.mkdirs();
        ui(() -> ex.exportResult(c, new int[0], "DB02", "db02", "SQL 1", null));
        check("Datei nicht schreibbar (hier ein Ordner, wo die Zwischendatei hin soll): Meldung statt Absturz;"
                + " Format kam aus den Einstellungen", waitFor(() -> done[0] != null, 8000) && done[0].getError() != null
                && done[0].getFormat() == ExportDialog.Format.XLSX && !host.hints.isEmpty()
                && host.hints.get(host.hints.size() - 1).startsWith("Bericht nicht geschrieben"));
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster und Programmende");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw25-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw25.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1400, 900));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        ui(() -> {
            Worksheet ws = w[0].getSheets().newWorksheet(null);
            ws.getEditor().setText("SELECT * FROM gen_12;\n");
            w[0].getSheets().getReportExport().setOpenFiles(false);
            w[0].getSheets().runScript();
        });
        check("Abfrage im Hauptfenster gelaufen", waitFor(() -> w[0].getSheets().getActive() != null
                && !w[0].getSheets().getActive().isRunning() && w[0].getSheets().getResultView().getResult() != null, 6000));
        final File out = new File(home, "hauptfenster.xlsx");
        final ReportExport.Done[] done = new ReportExport.Done[1];
        w[0].getSheets().getReportExport().setDoneListener(x -> done[0] = x);
        w[0].getSheets().getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.XLSX);
            d.getFileField().setText(out.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> w[0].getBefehle().finde("sheet.exportResult").ausfuehren());
        check("„Ergebnis exportieren …“ schreibt die Excel-Mappe", waitFor(() -> done[0] != null, 8000)
                && done[0].getError() == null && out.isFile() && new XlsxProbe(out).sheet("Ergebnis").lastRow == 13);

        // Programmende bei blockiertem EDT: so hing der Smoke-Test 24 unter Windows (EDT in der Eingabemethode).
        final CountDownLatch blocked = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            blocked.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignore) {
                Thread.currentThread().interrupt();
            }
        });
        blocked.await(5, TimeUnit.SECONDS);
        Thread hook = new Thread(() -> w[0].shutdown(), "phase25-shutdown");
        long t0 = System.currentTimeMillis();
        hook.start();
        hook.join(4000);
        long ms = System.currentTimeMillis() - t0;
        boolean ended = !hook.isAlive();
        release.countDown();
        check("Beenden außerhalb des EDT wartet nicht auf den blockierten EDT (" + ms + " ms)", ended);
        hook.join(5000);
        ui(() -> w[0].getFrame().dispose());
    }
}
