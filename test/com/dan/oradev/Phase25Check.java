package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.RunRecord;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 25 gegen die echte Datenbank: Ein Skript mit allen Typen, die in
 * Excel anders ankommen sollen (Ganzzahl, Dezimalzahl, 20 Stellen, 1,5E10, sehr
 * klein, BINARY_DOUBLE unendlich und NaN, DATE mit und ohne Uhrzeit,
 * TIMESTAMP mit Millisekunden, ein Datum von 1362, Umlaute, NULL), dazu eine
 * lange Abfrage, USER_OBJECTS, ein Fehler, DBMS_OUTPUT, Geometrie und CLOB.
 * Die Ausgabe wird als Excel-Mappe exportiert und zurückgelesen; danach ein
 * Ergebnis mit 12 000 Zeilen aus dem Grid (mehr als die 10 000 eines PDF).
 *
 * <p>Der Lauf liest nur; am Ende steht ein ROLLBACK. Aufruf:
 * {@code Phase25Check [Profil [Ordner]]}; ohne Angabe DB02 und
 * {@code build/phase25}. Die beiden Mappen bleiben dort – bitte in Excel
 * öffnen: Das ist die eigentliche Probe, ob Excel sie ohne Reparatur nimmt.</p>
 */
public final class Phase25Check {

    private static final String PROFILE = "DB02";
    private static final long WAIT = 120000;
    private static final int GRID_ROWS = 12000;

    private static final String SCRIPT = String.join("\n",
            "PROMPT Teil 1: Typen für Excel",
            "SELECT 42 AS ganz, -7.25 AS dezimal, 12345678901234567890 AS lang, 1.5E10 AS gross, 0.000001 AS klein,",
            "       BINARY_DOUBLE_INFINITY AS unendlich, BINARY_DOUBLE_NAN AS kein_wert,",
            "       DATE '2026-12-13' AS tag, TO_DATE('2026-12-13 14:30:15', 'YYYY-MM-DD HH24:MI:SS') AS zeitpunkt,",
            "       TIMESTAMP '2026-12-13 14:30:15.250' AS stempel, DATE '1362-01-16' AS rungholt,",
            "       'Größe € – „Küste“ <&>' AS text, NULL AS leer FROM dual;",
            "SELECT LEVEL AS nr, 'Zeile ' || LEVEL AS name, MOD(LEVEL * 37, 1000) / 10 AS wert, DATE '2026-01-01' + LEVEL AS tag",
            "  FROM dual CONNECT BY LEVEL <= 250;",
            "SELECT * FROM user_objects WHERE ROWNUM <= 30;",
            "PROMPT Teil 2: Fehler und PL/SQL",
            "SELECT * FROM gibt_es_nicht_phase25;",
            "BEGIN",
            "  DBMS_OUTPUT.PUT_LINE('Hallo aus Phase 25 – Größe ✓');",
            "END;",
            "/",
            "SELECT SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.88, 54.0, NULL), NULL, NULL) AS lage,",
            "       TO_CLOB('Ein CLOB-Text') AS notiz FROM dual;",
            "");

    private static int passed;
    private static int failed;
    private static final Host HOST = new Host();

    private Phase25Check() { }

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
        File dir = new File(args.length > 1 ? args[1] : "build/phase25").getAbsoluteFile();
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
        final WorksheetManager[] m = new WorksheetManager[1];
        final Worksheet[] ws = new Worksheet[1];
        final Settings settings = new Settings(new File(dir, "phase25-einstellungen.properties"));
        ui(() -> {
            DockPane dock = new DockPane();
            dock.setSize(1200, 700);
            m[0] = new WorksheetManager(dock, manager, new SqlHistory(new File(dir, "phase25-historie.log")), HOST);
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
            check("Am Ende ROLLBACK (geändert wurde nichts)",
                    waitFor(() -> ws[0].getOutput().getText().contains("Rollback ausgeführt"), 20000));
            ui(() -> m[0].shutdown());
        }
        System.out.println();
        System.out.println("Mappen zum Öffnen in Excel in " + dir);
        System.out.println("  Phase25_Ausgabe.xlsx und Phase25_Ergebnis.xlsx – öffnen sie ohne Reparaturmeldung?");
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Ausgabe als Mappe

    private static void script(final WorksheetManager m, final Worksheet ws, File dir) throws Exception {
        System.out.println("Skriptlauf und Excel-Mappe der Ausgabe");
        check("Skript läuft durch", waitFor(() -> !ws.isRunning() && ws.getOutput().getProtocol().last() != null
                && ws.getOutput().getProtocol().last().isFinished(), WAIT));
        final RunRecord[] run = new RunRecord[1];
        ui(() -> run[0] = ws.getOutput().getProtocol().last());
        List<RunRecord.Step> s = run[0].getSteps();
        check("Protokoll: 8 Schritte, 6 Anweisungen, 1 Fehler – " + s.size() + "/" + run[0].statementCount() + "/"
                + run[0].errorCount(), s.size() == 8 && run[0].statementCount() == 6 && run[0].errorCount() == 1);
        if (s.size() < 8) {
            return;
        }
        RunRecord.Step typed = s.get(1);
        if (typed.getResult() != null && typed.getResult().getRowCount() == 1) {
            StringBuilder sb = new StringBuilder();
            for (com.dan.oradev.sql.Cell c : typed.getResult().getRow(0)) {
                sb.append(sb.length() == 0 ? "" : " | ").append(c.getKind()).append(':').append(c.getText());
            }
            note("Typen aus der Datenbank: " + sb);
        }

        final ReportExport.Done[] done = new ReportExport.Done[1];
        m.getReportExport().setDoneListener(x -> done[0] = x);
        final File book = new File(dir, "Phase25_Ausgabe.xlsx");
        m.getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getTitleField().setText("Prüflauf Phase 25");
            d.getFormatBox().setSelectedItem(ExportDialog.Format.XLSX);
            d.getFileField().setText(book.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m.exportOutput());
        check("Mappe geschrieben: " + HOST.status, waitFor(() -> done[0] != null, 60000) && done[0].getError() == null
                && book.isFile() && HOST.status.startsWith("Bericht gespeichert: Phase25_Ausgabe.xlsx (6 Blätter, "));
        XlsxProbe p = new XlsxProbe(book);
        check("Alle Teile wohlgeformt; Blätter: " + p.names(), p.problem == null && p.names().equals(Arrays.asList(
                "Übersicht", "1 SELECT", "2 SELECT", "3 SELECT", "6 SELECT", "SQL und Meldungen")));

        XlsxProbe.Sheet t = p.sheet("1 SELECT");
        check("Kopf: GANZ … LEER, fixiert, Filter A1:M2", t != null && "GANZ".equals(t.text("A1")) && "LEER".equals(t.text("M1"))
                && "A2/frozen".equals(t.freeze) && "A1:M2".equals(t.filter));
        if (t == null) {
            return;
        }
        check("42 als Ganzzahl (Format 0), -7.25 als Zahl", num(t, "A2", 42) && "0".equals(p.format(t.get("A2"))) && num(t, "B2", -7.25));
        check("20 Stellen als Text, 1.5E10 und 0.000001 als Zahl: " + t.text("C2") + " | " + t.text("D2") + " | " + t.text("E2"),
                "inlineStr".equals(t.get("C2").type) && "12345678901234567890".equals(t.text("C2")) && num(t, "D2", 1.5e10)
                && num(t, "E2", 0.000001));
        check("BINARY_DOUBLE unendlich und NaN als Text: " + t.text("F2") + " | " + t.text("G2"),
                "inlineStr".equals(t.get("F2").type) && "inlineStr".equals(t.get("G2").type)
                && t.text("F2").contains("Inf") && t.text("G2").equals("NaN"));
        check("DATE ohne Uhrzeit = 46369 (dd.mm.yyyy), mit Uhrzeit (dd.mm.yyyy hh:mm:ss)",
                num(t, "H2", 46369) && "dd.mm.yyyy".equals(p.format(t.get("H2")))
                && t.get("I2").isNumber() && Math.abs(t.get("I2").number() - 46369.60434027778) < 1e-9
                && "dd.mm.yyyy hh:mm:ss".equals(p.format(t.get("I2"))));
        check("TIMESTAMP mit Millisekunden (dd.mm.yyyy hh:mm:ss.000): " + t.text("J2"), t.get("J2").isNumber()
                && Math.abs(t.get("J2").number() - 46369.604343171296) < 1e-9 && "dd.mm.yyyy hh:mm:ss.000".equals(p.format(t.get("J2"))));
        check("1362 bleibt Text (Excel zählt erst ab 1900): " + t.text("K2"), "inlineStr".equals(t.get("K2").type)
                && t.text("K2").startsWith("1362-01-"));
        check("Text mit Umlauten und Sonderzeichen, NULL als leere Zelle",
                "Größe € – „Küste“ <&>".equals(t.text("L2")) && t.get("M2") == null);

        XlsxProbe.Sheet lvl = p.sheet("2 SELECT");
        check("Lange Abfrage: 200 geladene Zeilen (Grenze des Skriptlaufs), Datum als Datum, Wert als Zahl",
                lvl != null && lvl.lastRow == 201 && num(lvl, "A201", 200) && "dd.mm.yyyy".equals(p.format(lvl.get("D2")))
                && num(lvl, "C2", 3.7));
        XlsxProbe.Sheet uo = p.sheet("3 SELECT");
        int created = uo == null ? -1 : column(uo, "CREATED");
        check("USER_OBJECTS: " + (uo == null ? 0 : uo.widths.size()) + " Spalten, CREATED als Datum mit Uhrzeit, quer",
                uo != null && uo.widths.size() >= 20 && created > 0 && "landscape".equals(uo.orientation)
                && uo.get(com.dan.oradev.report.XlsxWriter.column(created) + "2").isNumber()
                && p.format(uo.get(com.dan.oradev.report.XlsxWriter.column(created) + "2")).startsWith("dd.mm.yyyy"));
        XlsxProbe.Sheet geo = p.sheet("6 SELECT");
        if (geo != null && geo.text("A2") != null && geo.text("A2").startsWith("POINT")) {
            check("Geometrie als WKT, CLOB als Text: " + geo.text("A2"), geo.text("A2").contains("10.88")
                    && "Ein CLOB-Text".equals(geo.text("B2")));
        } else {
            note("Geometrie nicht als WKT: " + (geo == null ? "kein Blatt" : geo.text("A2")));
        }
        XlsxProbe.Sheet o = p.sheet("Übersicht");
        check("Übersicht: 4 Verweise auf die Ergebnisblätter, Anweisung 4 mit Status Fehler",
                o.links.size() == 4 && o.links.containsValue("'6 SELECT'!A1") && containsRow(o, "4", "Fehler"));
        XlsxProbe.Sheet log = p.sheet("SQL und Meldungen");
        String all = String.join("\n", texts(log));
        check("SQL und Meldungen: ORA-00942 mit Zeile, DBMS_OUTPUT mit ✓, Zwischenüberschriften",
                all.contains("ORA-00942") && all.contains("in Zeile " + lineOf("gibt_es_nicht_phase25"))
                && all.contains("Hallo aus Phase 25 – Größe ✓") && all.contains("Teil 2: Fehler und PL/SQL"));
    }

    // ------------------------------------------------------------------ Grid

    private static void grid(final WorksheetManager m, final Worksheet ws, File dir) throws Exception {
        System.out.println("Ergebnis aus dem Grid als Excel-Mappe");
        ui(() -> {
            ws.getEditor().setText("SELECT LEVEL AS nr, 'Punkt ' || LEVEL AS name, DATE '2026-01-01' + MOD(LEVEL, 365) AS tag"
                    + " FROM dual CONNECT BY LEVEL <= " + GRID_ROWS);
            m.runStatement();
        });
        check("Grid zeigt 200 von " + GRID_ROWS, waitFor(() -> !ws.isRunning() && m.getResultView().getResult() != null
                && m.getResultView().getResult().getRowCount() == 200 && m.getResultView().getResult().hasMore(), WAIT));
        final ReportExport.Done[] done = new ReportExport.Done[1];
        m.getReportExport().setDoneListener(x -> done[0] = x);
        final File book = new File(dir, "Phase25_Ergebnis.xlsx");
        m.getReportExport().setAsker(d -> {
            d.setConfirmOverwrite(false);
            d.getTitleField().setText("Ergebnis Phase 25");
            d.getFormatBox().setSelectedItem(ExportDialog.Format.XLSX);
            d.getScopeBox().setSelectedIndex(1);
            d.getFileField().setText(book.getPath());
            d.getExportButton().doClick();
            return d.getResult();
        });
        ui(() -> m.exportResult());
        check("Alle Zeilen nachgeladen, " + GRID_ROWS + " in der Mappe (mehr als die 10 000 eines PDF)",
                waitFor(() -> done[0] != null, WAIT) && done[0].getError() == null
                && done[0].getReport().statements().get(0).getTable().size() == GRID_ROWS);
        XlsxProbe p = new XlsxProbe(book);
        XlsxProbe.Sheet e = p.sheet("Ergebnis");
        check("Blätter Ergebnis und Info; letzte Zeile " + (GRID_ROWS + 1) + ", Filter über alles, Datum als Datum",
                p.problem == null && p.names().equals(Arrays.asList("Ergebnis", "Info")) && e.lastRow == GRID_ROWS + 1
                && ("A1:C" + (GRID_ROWS + 1)).equals(e.filter) && num(e, "A" + (GRID_ROWS + 1), GRID_ROWS)
                && "dd.mm.yyyy".equals(p.format(e.get("C2"))));
        String info = String.join("\n", texts(p.sheet("Info")));
        check("Info: Zeilen „12.000, vollständig“, Abfrage", info.contains("12.000, vollständig") && info.contains("CONNECT BY LEVEL"));
    }

    // ------------------------------------------------------------------ Hilfen

    private static boolean num(XlsxProbe.Sheet s, String ref, double expected) {
        XlsxProbe.C c = s.get(ref);
        return c != null && c.isNumber() && Math.abs(c.number() - expected) < 1e-9 * Math.max(1, Math.abs(expected));
    }

    private static int column(XlsxProbe.Sheet s, String header) {
        for (int k = 1; k <= 60; k++) {
            if (header.equals(s.text(com.dan.oradev.report.XlsxWriter.column(k) + "1"))) {
                return k;
            }
        }
        return -1;
    }

    private static boolean containsRow(XlsxProbe.Sheet s, String first, String status) {
        for (int r = 1; r <= s.lastRow; r++) {
            if (first.equals(s.text("A" + r)) && status.equals(s.text("F" + r))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> texts(XlsxProbe.Sheet s) {
        List<String> out = new ArrayList<String>();
        if (s != null) {
            for (XlsxProbe.C c : s.cells.values()) {
                out.add(c.value);
            }
        }
        return out;
    }

    private static int lineOf(String needle) {
        String[] lines = SCRIPT.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                return i + 1;
            }
        }
        return -1;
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
