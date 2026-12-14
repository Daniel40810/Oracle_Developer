package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.ps.PsScript;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.HtmlReport;
import com.dan.oradev.report.ListingBuilder;
import com.dan.oradev.report.PdfReport;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.report.Report;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.SqlStyle;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

/**
 * Phase 33: Worksheet (und PowerShell-Skript) als Bericht – PDF und HTML im Aussehen der Ausgabe: Band, Kopfangaben,
 * je Anweisung Plakette mit Nummer und Art, Code gefärbt wie im Editor mit Zeilennummern, Kommentare an ihrer Stelle,
 * PROMPT bzw. {@code #region} als Überschrift, am Ende die Übersicht. Ohne Datenbank. Beispielberichte landen in
 * {@code build/phase33} (oder im Ordner aus dem ersten Argument) zum Ansehen.
 */
public final class Phase33SmokeTest {

    private static int passed;
    private static int failed;

    private Phase33SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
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

    // ------------------------------------------------------------------ Beispieltexte

    /** Ein Worksheet mit allem, was im Listing vorkommt; die Zeilennummern stehen in den Prüfungen. */
    static final String SQL = String.join("\n",
            "-- ==========================================================",               // 1
            "-- Küstenarchiv: Pegel und Meldungen (Beispiel für Phase 33)",              // 2
            "-- ==========================================================",               // 3
            "",                                                                          // 4
            "PROMPT Pegel am Niendorfer Hafen",                                          // 5
            "",                                                                          // 6
            "-- die letzten Messungen",                                                  // 7
            "SELECT pegel_id, gemessen_am, wasserstand_cm",                              // 8
            "  FROM pegel",                                                              // 9
            " WHERE station = 'NIENDORF' AND wasserstand_cm > 100   -- Hafen → Ostsee",  // 10
            " ORDER BY gemessen_am DESC;",                                               // 11
            "",                                                                          // 12
            "INSERT INTO meldung (text) VALUES ('Sturmflut ≥ 1,5 m');",                  // 13
            "COMMIT;",                                                                   // 14
            "",                                                                          // 15
            "REM Tabelle für die Bojen",                                                 // 16
            "CREATE TABLE boje (",                                                       // 17
            "\tid    NUMBER(10) NOT NULL,",                                              // 18
            "\tname  VARCHAR2(60)",                                                      // 19
            ");",                                                                        // 20
            "/",                                                                         // 21
            "",                                                                          // 22
            "SET SERVEROUTPUT ON",                                                       // 23
            "BEGIN",                                                                     // 24
            "  DBMS_OUTPUT.PUT_LINE('Hallo Küste');",                                    // 25
            "END;",                                                                      // 26
            "/",                                                                         // 27
            "SELECT 1 FROM dual; SELECT 2 FROM dual;  -- zwei in einer Zeile",           // 28
            "",                                                                          // 29
            "/* Blockkommentar",                                                         // 30
            "   über zwei Zeilen */",                                                    // 31
            "",                                                                          // 32
            "SELECT station, gemessen_am, wasserstand_cm, windrichtung, windstaerke, luftdruck_hpa, "
                    + "temperatur_c, bemerkung FROM pegel_messung_lang;",                       // 33
            "");

    static final String PS = String.join("\n",
            "# Hilfen für den Export",                       // 1
            "$quelle = \"C:\\Daten\\niendorf.tif\"",          // 2
            "",                                              // 3
            "#region Prüfen",                                // 4
            "Get-Command gdalinfo",                          // 5
            "#endregion",                                    // 6
            "",                                              // 7
            "$text = @\"",                                   // 8
            "#region kein Abschnitt",                        // 9
            "\"@",                                           // 10
            "#REGION Umwandeln",                             // 11
            "& gdal_translate $quelle b.png",                // 12
            "#endregion",                                    // 13
            "");

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test33").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        File outDir = new File(args.length > 0 ? args[0] : "build/phase33");
        try {
            testBuilder();
            testSelection();
            testPowerShell();
            testPdf(home);
            testHtml(home);
            testDialog();
            examples(outDir);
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

    /** Beendet den Lauf; hängt das Ende länger als fünf Sekunden, hart (wie in Phase 24). */
    private static void exit(final int code) {
        Thread guard = new Thread(() -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException ex) {
                return;
            }
            System.out.println("Das Programmende hängt seit fünf Sekunden – beende hart.");
            System.out.flush();
            Runtime.getRuntime().halt(code);
        }, "phase33-waechter");
        guard.setDaemon(true);
        guard.start();
        System.exit(code);
    }

    // ------------------------------------------------------------------ Aufbau

    private static Report sqlReport(String text, boolean selection, int a, int b) {
        return sqlReport(text, selection, a, b, 1797200000000L);
    }

    private static Report sqlReport(String text, boolean selection, int a, int b, long now) {
        ListingBuilder.Source src = new ListingBuilder.Source(ListingBuilder.Language.SQL, "kuestenarchiv.sql", text)
                .file(new File("C:\\OracleDaten\\kuestenarchiv.sql")).connection("DB02 · ALDI@PDBORCL").charset("UTF-8");
        if (selection) {
            src.selection(a, b);
        }
        return ListingBuilder.build("Küstenarchiv", src, selection, now, "#1B5E6B");
    }

    private static List<Report.Entry> entries(Report r) {
        return r.getChapters().get(0).getEntries();
    }

    private static String meta(Report r, String key) {
        for (String[] m : r.getMeta()) {
            if (m[0].equals(key)) {
                return m[1];
            }
        }
        return null;
    }

    private static void testBuilder() {
        System.out.println("Aufbau des Listings (SQL)");
        Report r = sqlReport(SQL, false, 0, 0);
        List<Report.Entry> st = r.statements();
        check("Listing, Art „Worksheet“, Zeile im Band „Worksheet · aus Oracle_Developer“",
                r.isListing() && "Worksheet".equals(r.getKind()) && "Worksheet · aus Oracle_Developer".equals(r.getSubtitle()));
        StringBuilder labels = new StringBuilder();
        StringBuilder lines = new StringBuilder();
        StringBuilder verbs = new StringBuilder();
        for (Report.Entry e : st) {
            labels.append(e.getLabel()).append(' ');
            lines.append(e.getLine()).append(' ');
            verbs.append(e.getVerb()).append('|');
        }
        check("neun Anweisungen, Nummern 1–9: " + labels.toString().trim(),
                st.size() == 9 && "1 2 3 4 5 6 7 8 9".equals(labels.toString().trim()));
        check("Zeilen der Anweisungen 8 13 14 17 23 24 28 28 33: " + lines.toString().trim(),
                "8 13 14 17 23 24 28 28 33".equals(lines.toString().trim()));
        check("Verben: " + verbs, "SELECT|INSERT|COMMIT|CREATE TABLE|SET|BEGIN|SELECT|SELECT|SELECT|".equals(verbs.toString()));
        check("Arten: Abfrage, DML, TCL, DDL, SQL*Plus, PL/SQL",
                "Abfrage".equals(st.get(0).getArt()) && "DML".equals(st.get(1).getArt())
                && "TCL".equals(st.get(2).getArt()) && "DDL".equals(st.get(3).getArt())
                && "SQL*Plus".equals(st.get(4).getArt()) && "PL/SQL".equals(st.get(5).getArt()));
        check("Zählung: " + r.summaryLine(), ("9 Anweisungen · 4 Abfragen · 1 DML · 1 DDL · 1 PL/SQL · "
                + "1 TCL · 1 SQL*Plus").equals(r.summaryLine()));
        check("Übersicht ab vier Anweisungen", r.hasSummary() && "Übersicht".equals(r.getOverviewTitle()));
        check("Kommentar in der Anweisung bleibt drin (Zeile 10, „→“)", st.get(0).getSql().contains("-- Hafen → Ostsee")
                && st.get(0).getLines() == 4);
        check("„/“ unter CREATE TABLE und unter dem PL/SQL-Block gehört zur Anweisung",
                st.get(3).getSql().endsWith(");\n/") && st.get(3).getLines() == 5 && st.get(5).getSql().endsWith("END;\n/"));
        check("zwei Anweisungen in einer Zeile: beide Zeile 28, die zweite mit ihrem Kommentar",
                "SELECT 1 FROM dual;".equals(st.get(6).getSql())
                && "SELECT 2 FROM dual;  -- zwei in einer Zeile".equals(st.get(7).getSql()));
        check("Färbung aus dem ganzen Text: Schlüsselwort, Zeichenkette, Kommentar",
                st.get(0).getKinds()[0] == SqlStyle.Kind.KEYWORD
                && st.get(1).getKinds()[st.get(1).getSql().indexOf("'Sturm")] == SqlStyle.Kind.STRING
                && st.get(0).getKinds()[st.get(0).getSql().indexOf("-- Hafen")] == SqlStyle.Kind.COMMENT);

        List<String> caps = new ArrayList<String>();
        List<String> comments = new ArrayList<String>();
        for (Report.Entry e : entries(r)) {
            if (e.getType() == Report.EntryType.CAPTION) {
                caps.add(e.getLine() + ":" + e.getText());
            } else if (e.getType() == Report.EntryType.COMMENT) {
                comments.add(e.getLine() + "/" + e.getLines() + (e.isAttached() ? "+" : ""));
            }
        }
        check("PROMPT wird Zwischenüberschrift: " + caps, caps.equals(Collections.singletonList("5:Pegel am Niendorfer Hafen")));
        check("Kommentare an ihrer Stelle (Zeile/Zeilen, + = gehört zur nächsten Anweisung): " + comments,
                comments.equals(Arrays.asList("1/3", "7/1+", "16/1+", "30/2")));
        Report.Entry rem = null;
        for (Report.Entry e : entries(r)) {
            if (e.getType() == Report.EntryType.COMMENT && e.getLine() == 16) {
                rem = e;
            }
        }
        check("REM ist ein Kommentar (ganz in Kommentarfarbe)", rem != null && rem.getKinds()[4] == SqlStyle.Kind.COMMENT);

        // nichts geht verloren: jede Zeile mit Inhalt (außer PROMPT) steht im Listing unter ihrer Nummer
        String[] src = SQL.split("\n", -1);
        Map<Integer, StringBuilder> got = new LinkedHashMap<Integer, StringBuilder>();
        for (Report.Entry e : entries(r)) {
            if (e.getType() == Report.EntryType.CAPTION) {
                continue;
            }
            String[] ls = e.getSql().split("\n", -1);
            for (int i = 0; i < ls.length; i++) {
                StringBuilder sb = got.get(e.getLine() + i);
                if (sb == null) {
                    got.put(e.getLine() + i, sb = new StringBuilder());
                }
                sb.append(ls[i]);
            }
        }
        boolean all = true;
        String miss = "";
        for (int i = 0; i < src.length; i++) {
            int no = i + 1;
            boolean blank = src[i].trim().isEmpty();
            if (blank || no == 5) {
                if (got.containsKey(no) && !got.get(no).toString().trim().isEmpty()) {
                    all = false;
                    miss += " +" + no;
                }
                continue;
            }
            StringBuilder sb = got.get(no);
            if (sb == null || !sb.toString().replaceAll("\\s", "").equals(src[i].replaceAll("\\s", ""))) {
                all = false;
                miss += " " + no;
            }
        }
        check("nichts geht verloren: jede Zeile steht genau unter ihrer Nummer" + miss, all);

        check("Kopfangaben: Datei, Verbindung, Stand, Umfang, Anweisungen, Kodierung, Exportiert",
                "C:\\OracleDaten\\kuestenarchiv.sql".equals(meta(r, "Datei")) && "DB02 · ALDI@PDBORCL".equals(meta(r, "Verbindung"))
                && meta(r, "Stand") != null && "ganzes Worksheet · 33 Zeilen".equals(meta(r, "Umfang"))
                && ("9 Anweisungen\n4 Abfragen · 1 DML · 1 DDL\n1 PL/SQL · 1 TCL · 1 SQL*Plus").equals(meta(r, "Anweisungen"))
                && "UTF-8".equals(meta(r, "Kodierung"))
                && meta(r, "Exportiert") != null);
        ListingBuilder.Source unsaved = new ListingBuilder.Source(ListingBuilder.Language.SQL, "SQL 3", "SELECT 1 FROM dual;");
        Report u = ListingBuilder.build("SQL 3", unsaved, false, 0L, null);
        check("nie gespeichert: „SQL 3 · nicht gespeichert“, Stand „noch nicht gespeichert“, keine Übersicht unter vier",
                "SQL 3 · nicht gespeichert".equals(meta(u, "Datei")) && "noch nicht gespeichert".equals(meta(u, "Stand"))
                && "keine".equals(meta(u, "Verbindung")) && !u.hasSummary());
        ListingBuilder.Source dirty = new ListingBuilder.Source(ListingBuilder.Language.SQL, "a.sql", "SELECT 1 FROM dual;")
                .file(new File("a.sql")).dirty(true);
        check("geänderte Datei: Stand „ungespeicherte Änderungen“",
                "ungespeicherte Änderungen".equals(meta(ListingBuilder.build("a", dirty, false, 0L, null), "Stand")));
        ListingBuilder.Source crlf = new ListingBuilder.Source(ListingBuilder.Language.SQL, "w.sql",
                "SELECT 1\r\n  FROM dual;\r\n\r\nSELECT 2 FROM dual;\r\n");
        Report w = ListingBuilder.build("w", crlf, false, 0L, null);
        check("Windows-Zeilenenden: Zeilen 1 und 4, ohne \\r",
                w.statements().size() == 2 && w.statements().get(1).getLine() == 4
                && !w.statements().get(0).getSql().contains("\r"));
    }

    private static void testSelection() {
        System.out.println("Nur die Markierung");
        int a = SQL.indexOf("pegel_id");            // mitten in Zeile 8
        int b = SQL.indexOf("INSERT INTO") - 1;      // Ende von Zeile 12 (Leerzeile)
        int c = SQL.indexOf("INSERT INTO");          // Anfang von Zeile 13 – gehört nicht dazu
        ListingBuilder.Source s = new ListingBuilder.Source(ListingBuilder.Language.SQL, "k.sql", SQL).selection(a, c);
        check("Markierung bis zum Anfang einer Zeile: Zeilen 8–12", Arrays.equals(new int[] {8, 12}, s.selectionLines()));
        Report r = sqlReport(SQL, true, a, b);
        List<Report.Entry> st = r.statements();
        check("ganze Zeilen, echte Nummern: eine Anweisung ab Zeile 8, Nummer 1, vollständig",
                st.size() == 1 && st.get(0).getLine() == 8 && "1".equals(st.get(0).getLabel())
                && st.get(0).getSql().startsWith("SELECT pegel_id"));
        check("Umfang „Markierung · Zeile 8–11 · 4 Zeilen“: " + meta(r, "Umfang"),
                "Markierung · Zeile 8–11 · 4 Zeilen".equals(meta(r, "Umfang")));
        check("ohne Markierung (nur Leerraum) gibt es keinen Umfang „Markierung“",
                new ListingBuilder.Source(ListingBuilder.Language.SQL, "k", SQL).selection(SQL.indexOf("\n\n"),
                        SQL.indexOf("\n\n") + 2).selectionLines() == null);
        Report one = sqlReport(SQL, true, SQL.indexOf("COMMIT"), SQL.indexOf("COMMIT") + 3);
        check("eine Zeile: „Zeile 14“", meta(one, "Umfang").startsWith("Markierung · Zeile 14 · 1 Zeile"));
    }

    private static void testPowerShell() {
        System.out.println("PowerShell-Skript");
        ListingBuilder.Source s = new ListingBuilder.Source(ListingBuilder.Language.POWERSHELL, "hilfen.ps1", PS)
                .charset("UTF-8 mit BOM");
        Report r = ListingBuilder.build("hilfen", s, false, 0L, null);
        List<String> seq = new ArrayList<String>();
        for (Report.Entry e : entries(r)) {
            seq.add(e.getType().name().charAt(0) + "" + e.getLine() + (e.getType() == Report.EntryType.CAPTION ? ":" + e.getText()
                    : "/" + e.getLines()));
        }
        check("#region wird Überschrift, #endregion fällt weg, im Here-String kein Abschnitt: " + seq,
                seq.equals(Arrays.asList("C1/2", "C4:Prüfen", "C5/1", "C8/3", "C11:Umwandeln", "C12/1")));
        check("Art „PowerShell-Skript“, keine Plaketten, keine Übersicht, „2 Abschnitte (#region)“",
                "PowerShell-Skript".equals(r.getKind()) && r.statements().isEmpty() && !r.hasSummary()
                && "2 Abschnitte (#region)".equals(meta(r, "Abschnitte")) && meta(r, "Verbindung") == null
                && "ganzes Skript · 13 Zeilen".equals(meta(r, "Umfang")));
        Report.Entry first = entries(r).get(0);
        Report.Entry get = entries(r).get(2);
        check("Färbung mit dem PowerShell-Tokenizer: Kommentar, Variable, Cmdlet",
                first.getKinds()[0] == SqlStyle.Kind.COMMENT
                && first.getKinds()[first.getSql().indexOf("$quelle")] == SqlStyle.Kind.BIND
                && get.getKinds()[0] == SqlStyle.Kind.BUILTIN);
    }

    // ------------------------------------------------------------------ PDF

    private static PdfProbe pdf(Report r, PdfReport.Orientation o, File f) throws Exception {
        PdfReport.Result res = PdfReport.write(r, PrintColors.of(new java.awt.Color(0x1B7F79)), o, f);
        PdfProbe p = new PdfProbe(Files.readAllBytes(f.toPath()));
        if (p.pageCount() != res.getPages()) {
            p.problem = "Seitenzahl " + p.pageCount() + " statt " + res.getPages();
        }
        return p;
    }

    private static boolean inOrder(String text, int from, int to) {
        int pos = 0;
        for (int i = from; i <= to; i++) {
            int k = text.indexOf("\n" + i + "\n", pos);
            if (k < 0) {
                return false;
            }
            pos = k + 1;
        }
        return true;
    }

    private static void testPdf(File home) throws Exception {
        System.out.println("PDF");
        Report r = sqlReport(SQL, false, 0, 0);
        PdfProbe p = pdf(r, PdfReport.Orientation.AUTO, new File(home, "listing.pdf"));
        String t = "\n" + p.allText();
        check("PDF lesbar (Kopf, Querverweise, Ende)" + (p.problem == null ? "" : ": " + p.problem), p.problem == null);
        check("automatisch hoch: nur eine von 18 Codezeilen ist zu lang", !p.landscape() && p.pageCount() >= 1);
        check("Band und Kopfangaben: Titel, „Worksheet · aus Oracle_Developer“, DATEI, VERBINDUNG, STAND, UMFANG, ANWEISUNGEN",
                t.contains("Küstenarchiv") && t.contains("Worksheet · aus Oracle_Developer") && t.contains("\nDATEI\n")
                && t.contains("\nVERBINDUNG\n") && t.contains("\nSTAND\n") && t.contains("\nUMFANG\n")
                && t.contains("\nANWEISUNGEN\n"));
        check("Plakette: Nummer, Verb, „Zeile 24“, Art und Zeilenzahl", t.contains("\n6\nBEGIN\n·  Zeile 24\n")
                && t.contains("\nPL/SQL\n") && t.contains("\n4 Zeilen\n"));
        check("Zeilennummern 1–33 der Reihe nach (ohne Leerzeilen 4, 6, 12 …)", inOrder(t, 7, 11) && inOrder(t, 16, 21)
                && inOrder(t, 23, 28) && t.contains("\n1\n") && t.contains("\n33\n") && !t.contains("\n29\n"));
        check("PROMPT als Zwischenüberschrift, nicht als Code", t.contains("\nPegel am Niendorfer Hafen\n") && !t.contains("PROMPT"));
        check("Zeichen außerhalb WinAnsi ersetzt: → als ->, ≥ als >=", t.contains("-> Ostsee") && t.contains(">= 1,5 m"));
        check("Tabulator springt auf Spalte 4 („    id“)", t.contains("    id    "));
        check("lange Zeile umbrochen, Fortsetzung mit „»“", t.contains("\n»\n"));
        check("Übersicht am Ende mit Zählung", t.contains("\nÜbersicht\n") && t.contains("9 Anweisungen · 4 Abfragen"));
        check("Lesezeichen: Überschrift + 9 Anweisungen + Übersicht = " + p.outlineCount(), p.outlineCount() == 11);
        check("Verweise: je Zeile der Übersicht einer (" + p.linkCount() + ")", p.linkCount() == 9);
        check("Lesezeichen der Anweisungen hängen unter der PROMPT-Überschrift",
                p.raw.contains("/Title <" + utf16("Pegel am Niendorfer Hafen") + "> /Parent")
                && p.raw.contains("/Count -9"));
        check("keine Ergebnis-Teile im Listing (Status, Dauer, „Zusammenfassung“)",
                !t.contains("\nOK\n") && !t.contains("Zusammenfassung") && !t.contains("Bericht aus Oracle_Developer"));

        PdfProbe q = pdf(r, PdfReport.Orientation.LANDSCAPE, new File(home, "listing-quer.pdf"));
        check("Querformat auf Wunsch, die lange Zeile passt ohne „»“", q.problem == null && q.landscape()
                && !("\n" + q.allText()).contains("\n»\n"));

        StringBuilder wide = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            wide.append("INSERT INTO pegel_messung_lang (station, gemessen_am, wasserstand_cm, windrichtung, windstaerke, "
                    + "bemerkung) VALUES ('NIENDORF', SYSDATE, ").append(100 + i).append(", 'NO', 5, 'ruhig');\n");
        }
        wide.append("SELECT COUNT(*) FROM pegel_messung_lang;\nCOMMIT;\n");
        check("automatisch quer, wenn mehr als jede zehnte Codezeile umbrechen würde",
                pdf(sqlReport(wide.toString(), false, 0, 0), PdfReport.Orientation.AUTO, new File(home, "breit.pdf")).landscape());
        StringBuilder comments = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            comments.append("-- ein langer Kommentar, der im Hochformat umbricht, aber nicht zählt, weil Kommentare ruhig "
                    + "umbrechen dürfen (").append(i).append(")\n");
        }
        comments.append("SELECT 1 FROM dual;\nSELECT 2 FROM dual;\n");
        check("lange Kommentarzeilen zählen nicht: bleibt hoch",
                !pdf(sqlReport(comments.toString(), false, 0, 0), PdfReport.Orientation.AUTO, new File(home, "kommentar.pdf"))
                        .landscape());

        StringBuilder block = new StringBuilder("BEGIN\n");
        for (int i = 2; i <= 151; i++) {
            block.append("  DBMS_OUTPUT.PUT_LINE('Zeile ").append(i).append("');\n");
        }
        block.append("END;\n/\n");
        PdfProbe lb = pdf(sqlReport(block.toString(), false, 0, 0), PdfReport.Orientation.AUTO, new File(home, "lang.pdf"));
        String lt = "\n" + lb.allText();
        check("langer Block über " + lb.pageCount() + " Seiten: Kasten läuft weiter, Nummern 1–153 lückenlos",
                lb.problem == null && lb.pageCount() >= 3 && inOrder(lt, 1, 153) && lb.pages.get(1).contains("Seite 2 von "));

        Report ps = ListingBuilder.build("hilfen", new ListingBuilder.Source(ListingBuilder.Language.POWERSHELL,
                "hilfen.ps1", PS), false, 0L, null);
        PdfProbe pp = pdf(ps, PdfReport.Orientation.AUTO, new File(home, "ps.pdf"));
        String pt = "\n" + pp.allText();
        check("PowerShell als PDF: „PowerShell-Skript · aus Oracle_Developer“, Abschnitte als Überschrift, Lesezeichen 2",
                pp.problem == null && pt.contains("PowerShell-Skript · aus Oracle_Developer") && pt.contains("\nPrüfen\n")
                && pt.contains("\nUmwandeln\n") && !pt.contains("#endregion") && pp.outlineCount() == 2);
    }

    private static int countOccurrences(String s, String what) {
        int n = 0;
        int i = 0;
        while ((i = s.indexOf(what, i)) >= 0) {
            n++;
            i += what.length();
        }
        return n;
    }

    private static String utf16(String s) {
        StringBuilder sb = new StringBuilder("FEFF");
        for (char ch : s.toCharArray()) {
            sb.append(String.format("%04X", (int) ch));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ HTML

    private static void testHtml(File home) throws Exception {
        System.out.println("HTML");
        String h = HtmlReport.render(sqlReport(SQL, false, 0, 0), PrintColors.of(null));
        check("Band mit „Worksheet · aus Oracle_Developer“", h.contains("<div class=\"kind\">Worksheet · aus Oracle_Developer</div>"));
        check("Code mit Zeilennummern (Zeile 33) und Kasten", h.contains("<span class=\"ln\">33</span>")
                && h.contains("<div class=\"code box\">") && h.contains("<div class=\"code com\">"));
        check("Anweisung mit Anker, Übersicht mit Verweis", h.contains("<article class=\"step\" id=\"z9\">")
                && h.contains("href=\"#z9\"") && h.contains("<h2>Übersicht</h2>"));
        check("maskiert: „>“ als &gt;, Zeichen bleiben (→, ≥)", h.contains("wasserstand_cm &gt; <span class=\"d\">100</span>")
                && h.contains("Hafen → Ostsee") && h.contains("≥ 1,5 m"));
        check("Zeilennummern lassen sich nicht mitkopieren, Tabulator 4", h.contains("user-select:none")
                && h.contains("tab-size:4"));
        check("kein Inhaltsverzeichnis oben, keine Zusammenfassung", !h.contains("nav class=\"toc\"")
                && !h.contains("Zusammenfassung"));
        File f = new File(home, "listing.html");
        long bytes = HtmlReport.write(sqlReport(SQL, false, 0, 0), PrintColors.of(null), f);
        check("HTML als UTF-8 geschrieben (" + bytes + " Bytes)", f.isFile() && bytes == f.length()
                && new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("Küstenarchiv"));
    }

    // ------------------------------------------------------------------ Dialog

    private static void testDialog() throws Exception {
        System.out.println("Dialog");
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Dialog übersprungen (kein Bildschirm)");
            return;
        }
        final boolean[] ok = new boolean[2];
        ui(() -> {
            ExportDialog d = new ExportDialog(null, "Worksheet exportieren", "x", new String[] {"Ganzes Worksheet"},
                    new ExportDialog.Choice("k", ExportDialog.Format.XLSX, 0, PdfReport.Orientation.AUTO,
                            new File("/tmp/k.xlsx"), true), ReportExport.LISTING_FORMATS);
            ok[0] = d.getFormatBox().getItemCount() == 2 && d.getFormatBox().getItemAt(0) == ExportDialog.Format.PDF
                    && d.getFormatBox().getItemAt(1) == ExportDialog.Format.HTML;
            ok[1] = d.getFormatBox().getSelectedItem() == ExportDialog.Format.PDF && d.getFileField().getText().endsWith(".pdf");
            d.getDialog().dispose();
        });
        check("nur PDF und HTML zur Wahl", ok[0]);
        check("gemerktes Excel wird zu PDF (Dateiname .pdf)", ok[1]);
    }

    // ------------------------------------------------------------------ Beispiele zum Ansehen

    private static void examples(File dir) throws Exception {
        System.out.println("Beispiele in " + dir.getAbsolutePath());
        if (!dir.isDirectory() && !dir.mkdirs()) {
            check("Ordner für die Beispiele anlegbar", false);
            return;
        }
        PrintColors colors = ReportExport.colors();
        long now = System.currentTimeMillis();
        int n = 0;
        n += PdfReport.write(sqlReport(SQL, false, 0, 0, now), colors, PdfReport.Orientation.AUTO,
                new File(dir, "33_worksheet.pdf")).getPages() > 0 ? 1 : 0;
        n += PdfReport.write(sqlReport(SQL, false, 0, 0, now), colors, PdfReport.Orientation.LANDSCAPE,
                new File(dir, "33_worksheet_quer.pdf")).getPages() > 0 ? 1 : 0;
        n += HtmlReport.write(sqlReport(SQL, false, 0, 0, now), colors, new File(dir, "33_worksheet.html")) > 0 ? 1 : 0;
        n += PdfReport.write(sqlReport(SQL, true, SQL.indexOf("INSERT"), SQL.indexOf("SET SERVEROUTPUT"), now), colors,
                PdfReport.Orientation.AUTO, new File(dir, "33_markierung.pdf")).getPages() > 0 ? 1 : 0;
        n += PdfReport.write(ListingBuilder.build("hilfen", new ListingBuilder.Source(ListingBuilder.Language.POWERSHELL,
                "hilfen.ps1", PS), false, System.currentTimeMillis(), colors.accentHex()), colors, PdfReport.Orientation.AUTO,
                new File(dir, "33_powershell.pdf")).getPages() > 0 ? 1 : 0;
        int expected = 5;
        File real = new File("db/ctx_demo/81_klassifikation.sql");
        if (real.isFile()) {
            expected++;
            String text = new String(Files.readAllBytes(real.toPath()), StandardCharsets.UTF_8);
            Report r = ListingBuilder.build("81_klassifikation", new ListingBuilder.Source(ListingBuilder.Language.SQL,
                    real.getName(), text).file(real).charset("UTF-8").connection("CTX_DEMO · CTX_DEMO@PDBORCL"), false,
                    System.currentTimeMillis(), colors.accentHex());
            n += PdfReport.write(r, colors, PdfReport.Orientation.AUTO, new File(dir, "33_81_klassifikation.pdf"))
                    .getPages() > 0 ? 1 : 0;
        }
        check(n + " Beispielberichte geschrieben", n == expected);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static JLabel findLabel(java.awt.Container root, String text) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof JLabel && text.equals(((JLabel) c).getText())) {
                return (JLabel) c;
            }
            if (c instanceof java.awt.Container) {
                JLabel l = findLabel((java.awt.Container) c, text);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw33-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw33.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());

        final Object[] o = new Object[4];
        ui(() -> {
            Befehl b = w[0].getBefehle().finde("sheet.exportSheet");
            o[0] = b;
            JLabel l = findLabel(w[0].getFrame().getRootPane(), "PDF");
            o[1] = l == null ? null : ((JComponent) l.getParent()).getToolTipText();
        });
        Befehl b = (Befehl) o[0];
        check("Befehl „Worksheet exportieren …“ im Menü Datei auf Strg+Alt+P", b != null && "Datei".equals(b.gruppe)
                && "Worksheet exportieren …".equals(b.name) && "ctrl alt P".equals(b.taste));
        check("Knopf „PDF“ in der Werkzeugleiste: " + o[1], "Worksheet exportieren … (Strg+Alt+P)".equals(o[1]));

        final ReportExport re = w[0].getSheets().getReportExport();
        re.setOpenFiles(false);
        final List<ExportDialog> dialogs = new ArrayList<ExportDialog>();
        final ReportExport.Done[] done = new ReportExport.Done[1];
        final int[] scope = {0};
        final File[] target = new File[1];
        re.setDoneListener(x -> done[0] = x);
        final String[] startName = new String[1];
        re.setAsker(d -> {
            dialogs.add(d);
            if (startName[0] == null) {
                startName[0] = new File(d.getFileField().getText()).getName();
            }
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(target[0].getName().endsWith(".html") ? ExportDialog.Format.HTML
                    : ExportDialog.Format.PDF);
            d.getFileField().setText(target[0].getPath());
            d.getScopeBox().setSelectedIndex(Math.min(scope[0], d.getScopeBox().getItemCount() - 1));
            d.getExportButton().doClick();
            return d.getResult();
        });

        // Worksheet mit Datei, danach geändert: der Bericht nimmt den Editortext, die Datei bleibt, wie sie ist
        final File sql = new File(home, "kuestenarchiv.sql");
        final Worksheet[] ws = new Worksheet[1];
        ui(() -> {
            ws[0] = w[0].getSheets().newWorksheet(null);
            ws[0].getEditor().setText(SQL);
            w[0].getSheets().saveTo(ws[0], sql);
            ws[0].getEditor().setText(SQL + "SELECT 'neu' FROM dual;\n");
        });
        Thread.sleep(50);
        final byte[] before = Files.readAllBytes(sql.toPath());
        final long mtime = sql.lastModified();
        target[0] = new File(home, "mw_worksheet.pdf");
        ui(() -> w[0].getBefehle().finde("sheet.exportSheet").ausfuehren());
        boolean written = waitFor(() -> done[0] != null, 8000);
        ExportDialog d0 = dialogs.isEmpty() ? null : dialogs.get(0);
        check("Strg+Alt+P zeigt „Worksheet exportieren“ mit PDF/HTML, einem Umfang, Titel „kuestenarchiv“",
                d0 != null && "Worksheet exportieren".equals(d0.getDialog().getTitle())
                && d0.getFormatBox().getItemCount() == 2 && d0.getScopeBox().getItemCount() == 1
                && "kuestenarchiv".equals(d0.getTitleField().getText()));
        check("Dateiname beginnt mit „Worksheet kuestenarchiv “ (nicht wie der Export der Ausgabe)",
                d0 != null && startName[0] != null && startName[0].startsWith("Worksheet kuestenarchiv "));
        Report r = written ? done[0].getReport() : null;
        check("Bericht geschrieben: " + (done[0] == null ? "–" : done[0].getPages() + " Seiten, Fehler " + done[0].getError()),
                written && done[0].getError() == null && target[0].isFile()
                && new PdfProbe(Files.readAllBytes(target[0].toPath())).problem == null);
        check("Bericht aus dem Editortext (10 Anweisungen), Stand „ungespeicherte Änderungen“, Verbindung DEMO lokal",
                r != null && r.isListing() && r.statements().size() == 10
                && "ungespeicherte Änderungen".equals(meta(r, "Stand"))
                && "DEMO lokal · DEMO@PDBORCL".equals(meta(r, "Verbindung")));
        final boolean[] dirty = new boolean[1];
        ui(() -> dirty[0] = ws[0].isDirty());
        check("Speichern unberührt: Datei gleich (Inhalt und Zeit), Worksheet weiter ungespeichert",
                Arrays.equals(before, Files.readAllBytes(sql.toPath())) && mtime == sql.lastModified() && dirty[0]);

        // nur die Markierung
        done[0] = null;
        scope[0] = 1;
        target[0] = new File(home, "mw_markierung.pdf");
        ui(() -> {
            ws[0].getEditor().select(SQL.indexOf("INSERT"), SQL.indexOf("CREATE TABLE"));
            w[0].getBefehle().finde("sheet.exportSheet").ausfuehren();
        });
        written = waitFor(() -> done[0] != null, 8000);
        r = written ? done[0].getReport() : null;
        check("mit Markierung zwei Umfänge; „Nur die Markierung“ gibt Zeile 13–16",
                dialogs.size() == 2 && dialogs.get(1).getScopeBox().getItemCount() == 2
                && String.valueOf(dialogs.get(1).getScopeBox().getItemAt(1)).startsWith("Nur die Markierung · Zeile 13–16")
                && r != null && meta(r, "Umfang").startsWith("Markierung · Zeile 13–16"));

        // PowerShell-Skript vorn
        done[0] = null;
        scope[0] = 0;
        target[0] = new File(home, "mw_skript.html");
        ui(() -> {
            PsScript s = w[0].getPsManager().newScript();
            s.getEditor().setText(PS);
            w[0].getBefehle().finde("sheet.exportSheet").ausfuehren();
        });
        written = waitFor(() -> done[0] != null, 8000);
        r = written ? done[0].getReport() : null;
        check("PowerShell-Skript vorn: „Skript exportieren“, HTML, Art „PowerShell-Skript“",
                dialogs.size() == 3 && "Skript exportieren".equals(dialogs.get(2).getDialog().getTitle()) && r != null
                && "PowerShell-Skript".equals(r.getKind()) && done[0].getFormat() == ExportDialog.Format.HTML
                && target[0].isFile());

        // leeres Worksheet: Hinweis, kein Dialog
        ui(() -> {
            w[0].getSheets().newWorksheet(null);
            w[0].getBefehle().finde("sheet.exportSheet").ausfuehren();
        });
        final String[] msg = new String[1];
        ui(() -> msg[0] = w[0].getStatusBar().getMessage());
        check("leeres Worksheet: kein Dialog, Hinweis „" + msg[0] + "“", dialogs.size() == 3 && msg[0] != null
                && msg[0].contains("leer"));
        ui(() -> w[0].getFrame().dispose());
    }
}
