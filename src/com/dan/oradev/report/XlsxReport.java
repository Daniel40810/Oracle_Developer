package com.dan.oradev.report;

import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.RunListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Setzt einen {@link Report} als Excel-Arbeitsmappe.
 *
 * <ul>
 *   <li><b>Ausgabe:</b> Blatt „Übersicht“ mit Kopfangaben und der Zusammenfassung (Verweise auf die Blätter),
 *       je Ergebnis ein Blatt, dazu „SQL und Meldungen“ mit dem ganzen SQL, Fehlern und Meldungen.</li>
 *   <li><b>Ergebnis aus dem Grid:</b> Blatt „Ergebnis“ und Blatt „Info“ (Verbindung, Zeilen, SQL).</li>
 * </ul>
 *
 * Zahlen kommen als Zahlen (mit mehr als 15 gültigen Stellen als Text), Datum als Excel-Datum (vor dem 1.3.1900
 * als Text), Geometrie als WKT, NULL als leere Zelle.
 */
public final class XlsxReport {

    /** So viele Datenzeilen passen unter die Kopfzeile eines Blatts. */
    public static final int MAX_DATA_ROWS = XlsxWriter.MAX_ROWS - 1;

    private final Report report;
    private final PrintColors colors;
    private final XlsxWriter book;

    private XlsxReport(Report report, PrintColors colors) {
        this.report = report;
        this.colors = colors;
        this.book = new XlsxWriter(colors);
        book.setInfo(report.getTitle(), "Oracle_Developer · " + report.getTitle(), new Date(report.getExportedAt()));
    }

    /** Baut die Mappe (noch nicht geschrieben). */
    public static XlsxWriter build(Report report, PrintColors colors) {
        XlsxReport x = new XlsxReport(report, colors);
        if (isResult(report)) {
            x.result();
        } else {
            x.protocol();
        }
        return x.book;
    }

    /** Schreibt die Mappe in die Datei; liefert die Zahl der Blätter. */
    public static int write(Report report, PrintColors colors, File file) throws IOException {
        XlsxWriter w = build(report, colors);
        File tmp = new File(file.getAbsoluteFile().getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            w.write(out);
        }
        if (file.exists() && !file.delete()) {
            tmp.delete();
            throw new IOException("Die Datei ist noch geöffnet oder schreibgeschützt: " + file.getName());
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
            throw new IOException("Datei nicht schreibbar: " + file);
        }
        return w.getSheets().size();
    }

    /** {@code true} für einen Bericht über ein Ergebnis aus dem Grid. */
    static boolean isResult(Report r) {
        return !r.hasSummary() && r.statements().size() == 1 && r.statements().get(0).getLabel().isEmpty()
                && r.statements().get(0).getTable() != null;
    }

    private static XlsxWriter.Value t(String text, XlsxWriter.Style s) {
        return text == null ? null : XlsxWriter.Value.text(text, s);
    }

    // ------------------------------------------------------------------ Ergebnis aus dem Grid

    private void result() {
        Report.Entry e = report.statements().get(0);
        XlsxWriter.Sheet data = book.addSheet("Ergebnis");
        tableSheet(data, e.getTable());
        XlsxWriter.Sheet info = book.addSheet("Info");
        header(info);
        if (!e.getSql().isEmpty()) {
            info.addRow();
            info.addRow(t("Abfrage", XlsxWriter.Style.LABEL), t(e.getSql(), XlsxWriter.Style.CODE));
        }
        notes(info, e.getTable());
        info.setWidths(16, 110);
    }

    // ------------------------------------------------------------------ Ausgabe

    private void protocol() {
        XlsxWriter.Sheet over = book.addSheet("Übersicht");
        over.setTabColor(colors.accent);
        header(over);
        // Blätter der Ergebnisse vorab anlegen, damit die Übersicht auf sie verweisen kann
        Map<Report.Entry, XlsxWriter.Sheet> sheets = new LinkedHashMap<Report.Entry, XlsxWriter.Sheet>();
        for (Report.Entry e : report.statements()) {
            if (e.getTable() != null) {
                String verb = e.getVerb().isEmpty() ? "Ergebnis" : e.getVerb();
                XlsxWriter.Sheet s = book.addSheet(e.getLabel() + " " + verb);
                sheets.put(e, s);
            }
        }
        XlsxWriter.Sheet log = book.addSheet("SQL und Meldungen");

        if (report.hasSummary()) {
            over.addRow();
            int head = over.addRow(t("Nr", XlsxWriter.Style.HEADER), t("Zeile", XlsxWriter.Style.HEADER),
                    t("Anweisung", XlsxWriter.Style.HEADER), t("Ergebnis", XlsxWriter.Style.HEADER),
                    t("Dauer (s)", XlsxWriter.Style.HEADER_RIGHT), t("Status", XlsxWriter.Style.HEADER),
                    t("Blatt", XlsxWriter.Style.HEADER));
            int last = head;
            for (Report.Entry e : report.statements()) {
                XlsxWriter.Sheet target = sheets.get(e);
                XlsxWriter.Value nr = e.getLabel().matches("\\d+")
                        ? XlsxWriter.Value.number(e.getLabel(), XlsxWriter.Style.INTEGER_CENTER)
                        : t(e.getLabel(), XlsxWriter.Style.CENTER);
                XlsxWriter.Value line = e.getLine() > 0 ? XlsxWriter.Value.number(String.valueOf(e.getLine()),
                        XlsxWriter.Style.INTEGER_CENTER) : null;
                XlsxWriter.Value dur = e.getMillis() >= 0 ? XlsxWriter.Value.number(seconds(e.getMillis()),
                        XlsxWriter.Style.SECONDS) : null;
                last = over.addRow(nr, line, t(PdfReport.firstLine(e.getSql(), 250), XlsxWriter.Style.NONE),
                        t(e.getOutcome(), XlsxWriter.Style.NONE), dur, t(e.getStatus().getLabel(), statusStyle(e.getStatus())),
                        target == null ? null : t(target.getName(), XlsxWriter.Style.LINK));
                if (target != null) {
                    over.link(last, 7, target.getName());
                }
            }
            over.setAutoFilter(head, 7, last);
            over.addRow();
            over.addRow(t(report.summaryLine(), XlsxWriter.Style.BOLD));
        }
        over.setWidths(16, 8, 70, 30, 12, 12, 18);
        over.setLandscape(true);

        for (Map.Entry<Report.Entry, XlsxWriter.Sheet> me : sheets.entrySet()) {
            tableSheet(me.getValue(), me.getKey().getTable());
        }
        sqlAndMessages(log);
    }

    private void header(XlsxWriter.Sheet s) {
        s.addRow(t(report.getTitle(), XlsxWriter.Style.TITLE));
        s.addRow(t(report.getKind() + " · Bericht aus Oracle_Developer", XlsxWriter.Style.LABEL));
        s.addRow();
        for (String[] m : report.getMeta()) {
            s.addRow(t(m[0], XlsxWriter.Style.LABEL), t(m[1], XlsxWriter.Style.NONE));
        }
    }

    private void notes(XlsxWriter.Sheet s, Report.Table table) {
        if (table == null) {
            return;
        }
        if (table.isShortened()) {
            s.addRow(t("Hinweis", XlsxWriter.Style.LABEL), t("Im Blatt die ersten " + ReportBuilder.count(table.size())
                    + " von " + ReportBuilder.count(table.getAvailable()) + " Zeilen (Grenze eines Excel-Blatts)",
                    XlsxWriter.Style.WARN));
        }
        if (table.hasMore()) {
            s.addRow(t("Hinweis", XlsxWriter.Style.LABEL), t("Die Datenbank hielt weitere Zeilen bereit, die nicht geladen waren",
                    XlsxWriter.Style.WARN));
        }
    }

    private void sqlAndMessages(XlsxWriter.Sheet s) {
        int head = s.addRow(t("Nr", XlsxWriter.Style.HEADER), t("Zeile", XlsxWriter.Style.HEADER),
                t("Art", XlsxWriter.Style.HEADER), t("Text", XlsxWriter.Style.HEADER));
        s.setFreezeRows(1);
        s.setPrintTitleRow(1);
        int last = head;
        boolean several = report.getChapters().size() > 1;
        for (Report.Chapter ch : report.getChapters()) {
            if (several && ch.getHeading() != null) {
                last = s.addRow(null, null, t("Lauf", XlsxWriter.Style.BOLD), t(ch.getHeading(), XlsxWriter.Style.BOLD));
            }
            for (Report.Entry e : ch.getEntries()) {
                switch (e.getType()) {
                    case CAPTION:
                        last = s.addRow(null, null, t("Überschrift", XlsxWriter.Style.BOLD), t(e.getText(), XlsxWriter.Style.BOLD));
                        break;
                    case NOTE:
                        for (RunRecord.Message m : e.getMessages()) {
                            last = message(s, null, null, m);
                        }
                        break;
                    default:
                        XlsxWriter.Value nr = t(e.getLabel(), XlsxWriter.Style.CENTER);
                        XlsxWriter.Value line = e.getLine() > 0
                                ? XlsxWriter.Value.number(String.valueOf(e.getLine()), XlsxWriter.Style.INTEGER_CENTER) : null;
                        last = s.addRow(nr, line, t("SQL", XlsxWriter.Style.NONE), t(e.getSql(), XlsxWriter.Style.CODE));
                        if (e.hasError()) {
                            StringBuilder sb = new StringBuilder(e.getErrorText());
                            if (e.getErrorLine() > 0) {
                                sb.append("\nin Zeile ").append(e.getErrorLine());
                            }
                            for (String d : e.getErrorDetails()) {
                                sb.append('\n').append(d);
                            }
                            last = s.addRow(nr, line, t("Fehler", XlsxWriter.Style.ERROR), t(sb.toString(), XlsxWriter.Style.ERROR));
                        }
                        if (e.getTable() != null) {
                            last = s.addRow(nr, line, t("Ergebnis", XlsxWriter.Style.NONE), t(e.getOutcome()
                                    + " · " + e.getTable().getColumns().size() + " Spalten", XlsxWriter.Style.NONE));
                        }
                        for (RunRecord.Message m : e.getMessages()) {
                            last = message(s, nr, line, m);
                        }
                        break;
                }
            }
        }
        s.setAutoFilter(head, 4, last);
        s.setWidths(8, 8, 14, 110);
    }

    private static int message(XlsxWriter.Sheet s, XlsxWriter.Value nr, XlsxWriter.Value line, RunRecord.Message m) {
        RunListener.Tone tone = m.getTone();
        String art;
        XlsxWriter.Style style;
        switch (tone) {
            case OK:
                art = "Meldung";
                style = XlsxWriter.Style.WRAP;
                break;
            case WARN:
                art = "Warnung";
                style = XlsxWriter.Style.WARN;
                break;
            case ERROR:
                art = "Fehler";
                style = XlsxWriter.Style.ERROR;
                break;
            case DBMS:
                art = "DBMS_OUTPUT";
                style = XlsxWriter.Style.CODE;
                break;
            case ECHO:
            case TABLE:
                art = "Ausgabe";
                style = XlsxWriter.Style.CODE;
                break;
            default:
                art = "Hinweis";
                style = XlsxWriter.Style.WRAP;
                break;
        }
        return s.addRow(nr, line, t(art, XlsxWriter.Style.NONE), t(m.getText(), style));
    }

    // ------------------------------------------------------------------ Tabellen

    /** Kopfzeile, Daten aus der Tabelle, fixierter Kopf, Autofilter, Breiten, Druck. */
    private static void tableSheet(XlsxWriter.Sheet s, final Report.Table table) {
        final int n = table.getColumns().size();
        XlsxWriter.Value[] head = new XlsxWriter.Value[n];
        for (int k = 0; k < n; k++) {
            head[k] = XlsxWriter.Value.text(table.getColumns().get(k),
                    table.isNumeric(k) ? XlsxWriter.Style.HEADER_RIGHT : XlsxWriter.Style.HEADER);
        }
        s.addRow(head);
        final int rows = Math.min(table.size(), MAX_DATA_ROWS);
        s.setSource(new XlsxWriter.RowSource() {
            @Override
            public int rows() {
                return rows;
            }

            @Override
            public int columns() {
                return n;
            }

            @Override
            public XlsxWriter.Value value(int row, int column) {
                return XlsxReport.value(table.getCell(row, column));
            }
        });
        s.setFreezeRows(1);
        s.setPrintTitleRow(1);
        if (n > 0) {
            s.setAutoFilter(1, n, rows + 1);
        }
        s.setLandscape(n > 6);
        s.setWidths(widths(table));
    }

    /** Wert einer Zelle für Excel. */
    public static XlsxWriter.Value value(Cell c) {
        if (c == null || c.isNull()) {
            return null;
        }
        switch (c.getKind()) {
            case NUMBER: {
                String v = XlsxWriter.numberText(c.getText());
                if (v == null) {
                    return XlsxWriter.Value.text(c.getText(), XlsxWriter.Style.TEXT_RIGHT);
                }
                return XlsxWriter.Value.number(v, XlsxWriter.isInteger(v) ? XlsxWriter.Style.INTEGER : XlsxWriter.Style.NONE);
            }
            case DATE: {
                String serial = XlsxWriter.dateSerial(c.getText());
                if (serial == null) {
                    return XlsxWriter.Value.text(c.getText(), XlsxWriter.Style.NONE);
                }
                int part = XlsxWriter.timePart(c.getText());
                return XlsxWriter.Value.number(serial, part == 0 ? XlsxWriter.Style.DATE
                        : part == 1 ? XlsxWriter.Style.DATETIME : XlsxWriter.Style.DATETIME_MS);
            }
            case GEOMETRY:
                return XlsxWriter.Value.text(c.getGeometry() != null ? c.getGeometry().toWkt() : c.getText(),
                        XlsxWriter.Style.NONE);
            default:
                return XlsxWriter.Value.text(c.getText(), XlsxWriter.Style.NONE);
        }
    }

    /** Breiten in Zeichen: Kopf und die ersten 500 Werte, zwischen 6 und 60. */
    static double[] widths(Report.Table table) {
        int n = table.getColumns().size();
        double[] w = new double[n];
        for (int k = 0; k < n; k++) {
            w[k] = table.getColumns().get(k).length() * 1.1 + 3;
        }
        int sample = Math.min(table.size(), 500);
        for (int r = 0; r < sample; r++) {
            for (int k = 0; k < n; k++) {
                Cell c = table.getCell(r, k);
                if (c.isNull()) {
                    continue;
                }
                int len;
                if (c.getKind() == Cell.Kind.DATE) {
                    len = XlsxWriter.timePart(c.getText()) == 0 ? 10 : XlsxWriter.timePart(c.getText()) == 1 ? 19 : 23;
                } else if (c.getKind() == Cell.Kind.GEOMETRY) {
                    len = 40;
                } else if (c.getKind() == Cell.Kind.NUMBER) {
                    String v = XlsxWriter.numberText(c.getText());
                    len = (v == null ? c.getText() : v).length() + 1;
                } else {
                    String t = c.getText();
                    int nl = t.indexOf('\n');
                    len = nl >= 0 ? nl : t.length();
                }
                w[k] = Math.max(w[k], len + 2);
            }
        }
        for (int k = 0; k < n; k++) {
            w[k] = Math.max(6, Math.min(60, w[k]));
        }
        return w;
    }

    private static String seconds(long millis) {
        return java.math.BigDecimal.valueOf(millis, 3).stripTrailingZeros().toPlainString();
    }

    private static XlsxWriter.Style statusStyle(Report.Status s) {
        switch (s) {
            case ERROR:
                return XlsxWriter.Style.STATUS_ERROR;
            case CANCELLED:
            case OPEN:
                return XlsxWriter.Style.STATUS_WARN;
            default:
                return XlsxWriter.Style.STATUS_OK;
        }
    }

    /** Für Tests: die Namen der Blätter in der Reihenfolge der Mappe. */
    static List<String> sheetNames(XlsxWriter w) {
        List<String> out = new ArrayList<String>();
        for (XlsxWriter.Sheet s : w.getSheets()) {
            out.add(s.getName());
        }
        return out;
    }
}
