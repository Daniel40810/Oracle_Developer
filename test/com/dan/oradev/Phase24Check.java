package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.PdfReport;
import com.dan.oradev.report.Report;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.RunRecord;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 24 gegen die echte Datenbank: Ein Skript läuft im Worksheet
 * (Abfragen mit Umlauten, NULL und Datum, eine lange Abfrage über mehr als eine
 * Seite, eine breite Abfrage, ein Fehler, PL/SQL mit DBMS_OUTPUT, ein
 * absichtlicher PL/SQL-Fehler, Geometrie und CLOB). Das Protokoll wird gegen
 * das Skript geprüft, dann als PDF (automatisch und hoch) und HTML exportiert
 * und die Dateien werden gelesen; dazu der Export aus dem Grid (Auswahl, alle
 * Zeilen nachgeladen).
 *
 * <p>Der Lauf liest nur; am Ende steht ein ROLLBACK, weil PL/SQL-Blöcke die
 * Anzeige „offene Transaktion“ setzen (geändert wird nichts). Aufruf:
 * {@code Phase24Check [Profil [Ordner]]}; ohne Angabe DB02 und
 * {@code build/phase24} im Projektordner. Die Berichte bleiben dort zum Ansehen.</p>
 */
public final class Phase24Check {

    private static final String PROFILE = "DB02";
    private static final long WAIT = 120000;

    private static final String SCRIPT = String.join("\n",
            "PROMPT Teil 1: Abfragen",
            "SELECT 'Größe € – „Küste“ → Hafen' AS text, 42 AS zahl, NULL AS leer, DATE '2026-12-13' AS tag FROM dual;",
            "SELECT LEVEL AS nr, 'Zeile ' || LEVEL AS name, MOD(LEVEL * 37, 1000) / 10 AS wert",
            "  FROM dual CONNECT BY LEVEL <= 250;",
            "SELECT table_name, num_rows, last_analyzed FROM user_tables ORDER BY table_name;",
            "SELECT * FROM user_objects WHERE ROWNUM <= 30;",
            "PROMPT Teil 2: Fehler und PL/SQL",
            "SELECT * FROM gibt_es_nicht_phase24;",
            "BEGIN",
            "  DBMS_OUTPUT.PUT_LINE('Hallo aus Phase 24 – Größe ✓');",
            "  DBMS_OUTPUT.PUT_LINE('Zweite Zeile');",
            "END;",
            "/",
            "BEGIN",
            "  RAISE_APPLICATION_ERROR(-20024, 'Absichtlicher Fehler für den Bericht');",
            "END;",
            "/",
            "SELECT SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.88, 54.0, NULL), NULL, NULL) AS lage,",
            "       TO_CLOB('Ein CLOB-Text') AS notiz FROM dual;",
            "");

    private static int passed;
    private static int failed;
    private static final Host HOST = new Host();

    private Phase24Check() { }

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
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }

    private static final class Host implements WorksheetManager.Host {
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
            System.out.println("  --    Hinweis: " + text);
        }

        @Override
        public void showView(String id) { }

        @Override
        public void caretMoved(String positionText) { }
    }

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println();
            System.out.println("Abgebrochen: " + t);
            System.exit(2);
        }
    }

    private static void run(String[] args) throws Exception {
        Thema.LABOR.anwenden();
        String name = args.length > 0 ? args[0] : PROFILE;
        File dir = new File(args.length > 1 ? args[1] : "build/phase24").getAbsoluteFile();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            System.out.println("Ordner nicht anlegbar: " + dir);
            System.exit(1);
        }
        ConnectionManager manager = new ConnectionManager();
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = null;
        for (ConnectionProfile p : store.list()) {
            if (p.getName().equalsIgnoreCase(name.trim())) {
                profile = p;
            }
        }
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil „" + name + "“.");
            System.exit(1);
        }
        OraSession session = connect(manager, profile);
        if (session == null) {
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        final ConnectionProfile prof = profile;
        final Host host = HOST;
        final WorksheetManager[] m = new WorksheetManager[1];
        final Worksheet[] ws = new Worksheet[1];
        final Settings settings = new Settings(new File(dir, "phase24-einstellungen.properties"));
        ui(() -> {
            DockPane dock = new DockPane();
            dock.setSize(1200, 700);
            m[0] = new WorksheetManager(dock, manager, new SqlHistory(new File(dir, "phase24-historie.log")), host);
            m[0].setSettings(settings);
            m[0].getReportExport().setOpenFiles(false);
            ws[0] = m[0].newWorksheet(prof.getId());
            ws[0].getEditor().setText(SCRIPT);
            m[0].runScript();
        });
        try {
            script(m[0], ws[0], dir);
            grid(m[0], ws[0], dir);
        } finally {
            ui(() -> m[0].rollback());
            check("Am Ende ROLLBACK (die PL/SQL-Blöcke setzen nur die Anzeige, geändert wurde nichts)",
                    waitFor(() -> ws[0].getOutput().getText().contains("Rollback ausgeführt"), 20000));
            ui(() -> m[0].shutdown());
        }
        System.out.println();
        System.out.println("Berichte zum Ansehen in " + dir);
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Skript und Protokoll

    private static int lineOf(String needle) {
        String[] lines = SCRIPT.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static void script(final WorksheetManager m, final Worksheet ws, File dir) throws Exception {
        System.out.println("Skriptlauf im Worksheet");
        check("Skript läuft durch", waitFor(() -> !ws.isRunning() && ws.getOutput().getProtocol().last() != null
                && ws.getOutput().getProtocol().last().isFinished(), WAIT));
        final RunRecord[] run = new RunRecord[1];
        ui(() -> run[0] = ws.getOutput().getProtocol().last());
        List<RunRecord.Step> s = run[0].getSteps();
        check("Protokoll: 10 Schritte, davon 8 Anweisungen (ohne die zwei PROMPT), 2 Fehler – " + s.size() + "/"
                + run[0].statementCount() + "/" + run[0].errorCount(),
                s.size() == 10 && run[0].statementCount() == 8 && run[0].errorCount() == 2);
        check("Verbindung und Schema im Protokoll: " + run[0].getConnection() + ", " + run[0].getUser(),
                !run[0].getConnection().isEmpty() && !run[0].getUser().isEmpty());
        if (s.size() < 10) {
            return;
        }
        RunRecord.Step umlaut = s.get(1);
        check("Zeile 2: Umlaute, NULL und Datum kommen zurück",
                umlaut.getLine() == 2 && umlaut.getResult() != null && umlaut.getResult().getRowCount() == 1
                && umlaut.getResult().getRow(0)[0].getText().equals("Größe € – „Küste“ → Hafen")
                && umlaut.getResult().getRow(0)[2].isNull());
        RunRecord.Step lvl = s.get(2);
        check("Lange Abfrage: 200 geladen, weitere in der Datenbank (Ergebnis vor dem Ende geschlossen)",
                lvl.getLine() == 3 && lvl.getResult() != null && lvl.getResult().getRowCount() == 200 && lvl.hasMoreRows());
        RunRecord.Step wide = s.get(4);
        check("Breite Abfrage USER_OBJECTS: " + (wide.getResult() == null ? "kein Ergebnis"
                : wide.getResult().getColumns().size() + " Spalten, " + wide.getResult().getRowCount() + " Zeilen"),
                wide.getResult() != null && wide.getResult().getColumns().size() >= 20);
        RunRecord.Step missing = s.get(6);
        check("Fehler ORA-00942 in Zeile " + missing.getErrorLine(), missing.hasError() && missing.getErrorCode() == 942
                && missing.getErrorLine() == lineOf("gibt_es_nicht_phase24"));
        RunRecord.Step out = s.get(7);
        check("PL/SQL mit DBMS_OUTPUT: zwei Zeilen (als eine Meldung wie in der Ausgabe), Umlaute erhalten",
                !out.hasError() && String.join("\n", dbms(out)).trim().equals("Hallo aus Phase 24 – Größe ✓\nZweite Zeile"));
        RunRecord.Step raise = s.get(8);
        check("Absichtlicher Fehler ORA-20024 im Block (Zeile " + raise.getErrorLine() + ")",
                raise.hasError() && raise.getErrorCode() == 20024 && raise.getErrorText().contains("Absichtlicher Fehler")
                && raise.getErrorLine() >= lineOf("RAISE_APPLICATION_ERROR") - 1 && raise.getErrorLine() <= lineOf("RAISE_APPLICATION_ERROR") + 1);
        RunRecord.Step geo = s.get(9);
        boolean geoOk = geo.getResult() != null && geo.getResult().getRowCount() == 1;
        if (geoOk) {
            check("Geometrie als Kurzform, CLOB als Text: " + geo.getResult().getRow(0)[0].getText(),
                    geo.getResult().getRow(0)[0].getText().startsWith("Punkt (10.88")
                    && geo.getResult().getRow(0)[1].getText().equals("Ein CLOB-Text"));
        } else {
            note("Geometrie nicht lesbar (Spatial fehlt?): " + geo.getErrorText());
        }

        // PDF automatisch
        final ReportExport.Done[] done = new ReportExport.Done[1];
        m.getReportExport().setDoneListener(x -> done[0] = x);
        final File pdf = new File(dir, "Phase24_Bericht.pdf");
        export(m, done, pdf, ExportDialog.Format.PDF, PdfReport.Orientation.AUTO, 0);
        check("PDF geschrieben: " + pdf.getName() + (done[0] == null ? "" : " (" + done[0].getPages() + " Seiten)"),
                done[0] != null && done[0].getError() == null && pdf.isFile());
        PdfProbe p = new PdfProbe(Files.readAllBytes(pdf.toPath()));
        String t = p.allText();
        check("Aufbau der Datei stimmt (Querverweise, Ende), Seitenzahl = Seiten in der Statuszeile"
                + (p.problem == null ? "" : ": " + p.problem), p.problem == null && p.pageCount() == done[0].getPages()
                && HOST.status.startsWith("Bericht gespeichert: " + pdf.getName() + " (" + done[0].getPages() + " Seite"));
        check("Breite Tabelle: automatisch Querformat", p.landscape());
        check("Text mit Umlauten, „…“ und €, der Pfeil als „->“", t.contains("Größe € – „Küste“ -> Hafen"));
        check("DBMS_OUTPUT im Bericht, „✓“ als „ok“", t.contains("Hallo aus Phase 24 – Größe ok") && t.contains("Zweite Zeile"));
        check("Fehler mit Code und Zeile: ORA-00942 in Zeile " + lineOf("gibt_es_nicht_phase24") + ", ORA-20024",
                t.contains("ORA-00942") && t.contains("in Zeile " + lineOf("gibt_es_nicht_phase24")) && t.contains("ORA-20024"));
        check("Zwischenüberschriften aus PROMPT", t.contains("Teil 1: Abfragen\n") && t.contains("Teil 2: Fehler und PL/SQL\n"));
        check("Zusammenfassung „8 Anweisungen · 2 Fehler“, „Seite 1 von " + p.pageCount() + "“",
                t.contains("Zusammenfassung") && t.contains("8 Anweisungen · 2 Fehler") && t.contains("Seite 1 von " + p.pageCount()));
        check("Lesezeichen: 8 Anweisungen, 2 Zwischenüberschriften, Zusammenfassung; 8 Verweise aus der Zusammenfassung",
                p.outlineCount() == 11 && p.linkCount() == 8);
        check("Hinweis zur langen Abfrage: „200 Zeilen … weitere Zeilen in der Datenbank nicht geladen“",
                t.contains("Ergebnis · 200 Zeilen · 3 Spalten · weitere Zeilen in der Datenbank nicht geladen"));
        check("Texttabelle der Ausgabe steht nicht im Bericht", !t.contains("------"));

        // PDF hoch
        final File high = new File(dir, "Phase24_Bericht_hoch.pdf");
        export(m, done, high, ExportDialog.Format.PDF, PdfReport.Orientation.PORTRAIT, 0);
        PdfProbe hp = new PdfProbe(Files.readAllBytes(high.toPath()));
        String longest = longestName(wide);
        // Namen ohne Leerzeichen bleiben ganz und werden wiederholt, solange sie höchstens 160 pt breit sind
        boolean shortName = com.dan.oradev.report.PdfFont.REGULAR.width(
                com.dan.oradev.report.PdfFont.printable(longest), 7.6f) + 9.5f <= 160f;
        String groupsHigh = groupCaptions(hp.allText());
        check("Hochformat: breite Tabelle in Spaltengruppen" + (shortName ? ", OBJECT_NAME in jeder Gruppe vorn" : "")
                + ": " + groupsHigh, done[0] != null && done[0].getError() == null && hp.problem == null && !hp.landscape()
                && groupsHigh.startsWith("Spalten 1–") && (!shortName || groupsHigh.contains("erste Spalte wiederholt")));
        String groupsWide = groupCaptions(t);
        check("Keine Spaltengruppe mit nur einer Spalte (hoch und quer)" + (groupsWide.isEmpty() ? "" : ": " + groupsWide),
                !singleColumnGroup(groupsHigh) && !singleColumnGroup(groupsWide));
        if (shortName) {
            check("Kein Objektname umbrochen (längster: " + longest + ")", longest.isEmpty()
                    || (hp.allText().contains("\n" + longest + "\n") && t.contains("\n" + longest + "\n")));
        } else {
            note("Längster Objektname „" + longest + "“ ist breiter als 160 pt und darf umbrechen");
        }

        // HTML
        final File html = new File(dir, "Phase24_Bericht.html");
        export(m, done, html, ExportDialog.Format.HTML, PdfReport.Orientation.AUTO, 0);
        String h = html.isFile() ? new String(Files.readAllBytes(html.toPath()), StandardCharsets.UTF_8) : "";
        check("HTML geschrieben: UTF-8 mit Umlauten und Pfeil, maskiert, Fehler, Zusammenfassung",
                done[0] != null && done[0].getError() == null && h.contains("Größe € – „Küste“ → Hafen")
                && h.contains("Hallo aus Phase 24 – Größe ✓") && h.contains("ORA-20024") && h.contains("id=\"zusammenfassung\"")
                && h.contains("8 Anweisungen · 2 Fehler"));
        Report r = done[0] == null ? null : done[0].getReport();
        check("Bericht und Protokoll stimmen überein: 200 + 1 Zeilen in den ersten beiden Tabellen",
                r != null && r.statements().get(0).getTable().getRows().size() == 1
                && r.statements().get(1).getTable().getRows().size() == 200);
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

    /** {@code true}, wenn eine Gruppe nur eine Spalte zeigt („Spalten 26–26“). */
    private static boolean singleColumnGroup(String captions) {
        return java.util.regex.Pattern.compile("Spalten (\\d+)–\\1 von").matcher(captions).find();
    }

    /** Längster Wert der ersten Spalte eines Ergebnisses. */
    private static String longestName(RunRecord.Step s) {
        String best = "";
        if (s.getResult() == null) {
            return best;
        }
        for (int i = 0; i < s.getResult().getRowCount(); i++) {
            String v = s.getResult().getRow(i)[0].getText();
            if (v.length() > best.length()) {
                best = v;
            }
        }
        return best;
    }

    private static List<String> dbms(RunRecord.Step s) {
        List<String> out = new ArrayList<String>();
        for (RunRecord.Message msg : s.getMessages()) {
            if (msg.getTone() == RunListener.Tone.DBMS) {
                out.add(msg.getText());
            }
        }
        return out;
    }

    /** Füllt den Dialog und drückt „Exportieren“; wartet auf die Datei. */
    private static void export(final WorksheetManager m, final ReportExport.Done[] done, final File file,
            final ExportDialog.Format format, final PdfReport.Orientation orientation, final int scope) throws Exception {
        done[0] = null;
        m.getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getTitleField().setText("Prüflauf Phase 24");
            d.getFormatBox().setSelectedItem(format);
            d.getOrientationBox().setSelectedItem(orientation);
            d.getScopeBox().setSelectedIndex(Math.min(scope, d.getScopeBox().getItemCount() - 1));
            d.getFileField().setText(file.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m.exportOutput());
        waitFor(() -> done[0] != null, 60000);
    }

    // ------------------------------------------------------------------ Grid

    private static void grid(final WorksheetManager m, final Worksheet ws, File dir) throws Exception {
        System.out.println("Export aus dem Ergebnis-Grid");
        ui(() -> {
            ws.getEditor().setText("SELECT LEVEL AS nr, 'Punkt ' || LEVEL AS name FROM dual CONNECT BY LEVEL <= 450");
            m.runStatement();
        });
        check("Grid zeigt 200 von 450", waitFor(() -> !ws.isRunning() && m.getResultView().getResult() != null
                && m.getResultView().getResult().getRowCount() == 200 && m.getResultView().getResult().hasMore(), WAIT));
        final ReportExport.Done[] done = new ReportExport.Done[1];
        m.getReportExport().setDoneListener(x -> done[0] = x);
        final File sel = new File(dir, "Phase24_Auswahl.pdf");
        m.getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.PDF);
            d.getScopeBox().setSelectedIndex(2);
            d.getFileField().setText(sel.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> {
            m.getResultView().selectRows(new int[] {10, 3, 199});
            m.exportResult();
        });
        check("Auswahl: 3 Zeilen (4, 11, 200) als PDF", waitFor(() -> done[0] != null, 60000) && done[0].getError() == null
                && rows(done[0]).equals("4,11,200") && new PdfProbe(Files.readAllBytes(sel.toPath())).problem == null);
        final File all = new File(dir, "Phase24_Alle.html");
        done[0] = null;
        m.getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getFormatBox().setSelectedItem(ExportDialog.Format.HTML);
            d.getScopeBox().setSelectedIndex(1);
            d.getFileField().setText(all.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m.exportResult());
        check("Alle Zeilen: der Rest wird nachgeladen, 450 im Bericht", waitFor(() -> done[0] != null, WAIT)
                && done[0].getError() == null && done[0].getReport().statements().get(0).getTable().getRows().size() == 450
                && new String(Files.readAllBytes(all.toPath()), StandardCharsets.UTF_8).contains(">Punkt 450<"));
    }

    private static String rows(ReportExport.Done d) {
        StringBuilder sb = new StringBuilder();
        for (String[] r : d.getReport().statements().get(0).getTable().getRows()) {
            sb.append(sb.length() == 0 ? "" : ",").append(r[0]);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(ConnectionManager manager, ConnectionProfile profile) throws Exception {
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Profil " + profile.getName() + ": bitte ohne SYSDBA/SYSOPER.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s (%s): ", profile.getName(), profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.getName() + " (" + profile.shortLabel() + ")",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        OraSession session = manager.open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }
}
