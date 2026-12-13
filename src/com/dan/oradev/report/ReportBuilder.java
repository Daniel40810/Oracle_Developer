package com.dan.oradev.report;

import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;

import java.sql.Types;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Baut einen {@link Report} aus dem Protokoll der Ausgabe oder aus einem
 * Ergebnis im Grid. Läuft auf dem EDT, weil die Zeilen eines Ergebnisses dem
 * EDT gehören; kopiert dabei alles, was die Schreiber brauchen.
 */
public final class ReportBuilder {

    /** So viele Zeilen zeigt eine Tabelle im Bericht höchstens. */
    public static final int MAX_TABLE_ROWS = 10000;

    private static final Pattern TIMING = Pattern.compile("\\s*\\(\\d+([.,]\\d+)? s\\)\\s*$");
    private static final Pattern LOADED = Pattern.compile("^\\d+ Zeilen? geladen.*");

    private ReportBuilder() { }

    // ------------------------------------------------------------------ aus dem Protokoll

    /**
     * Bericht über Läufe der Ausgabe.
     *
     * @param title    Titel des Berichts
     * @param runs     die Läufe, ältester zuerst
     * @param scope    Umfang für den Kopf, z. B. „letzter Lauf“
     * @param now      Zeitpunkt des Exports
     * @param accent   Akzentfarbe als #RRGGBB (für HTML)
     */
    public static Report ofRuns(String title, List<RunRecord> runs, String scope, long now, String accent) {
        return ofRuns(title, runs, scope, now, accent, MAX_TABLE_ROWS);
    }

    /**
     * Wie {@link #ofRuns(String, List, String, long, String)}, mit eigener Grenze für die Zeilen je Tabelle
     * (Excel fasst mehr als PDF und HTML).
     */
    public static Report ofRuns(String title, List<RunRecord> runs, String scope, long now, String accent, int maxRows) {
        Report r = new Report();
        r.title = title == null || title.trim().isEmpty() ? "Ausgabe" : title.trim();
        r.exportedAt = now;
        if (accent != null) {
            r.accentHex = accent;
        }
        r.kind = runs.size() == 1 ? runs.get(0).getKind().getLabel() : "Ausgabe";
        Set<String> conns = new LinkedHashSet<String>();
        Set<String> users = new LinkedHashSet<String>();
        Set<String> sheets = new LinkedHashSet<String>();
        long total = 0;
        boolean timed = true;
        for (RunRecord run : runs) {
            conns.add(connectionText(run));
            users.add(run.getUser());
            sheets.add(sheetText(run));
            if (run.getMillis() >= 0) {
                total += run.getMillis();
            } else {
                timed = false;
            }
        }
        r.connection = conns.size() == 1 ? conns.iterator().next() : conns.size() + " Verbindungen";
        r.started = runs.isEmpty() ? "" : timestamp(runs.get(0).getStartedAt());
        r.millis = timed && !runs.isEmpty() ? total : -1;

        int runNo = 0;
        for (RunRecord run : runs) {
            runNo++;
            Report.Chapter ch = chapter(run, runNo, runs.size() > 1, maxRows);
            r.chapters.add(ch);
        }
        for (Report.Entry e : r.statements()) {
            r.statements++;
            if (e.status == Report.Status.ERROR) {
                r.errors++;
            } else if (e.status == Report.Status.CANCELLED) {
                r.cancelled++;
            }
        }
        for (Report.Chapter c : r.chapters) {
            for (Report.Entry e : c.entries) {
                if (e.type == Report.EntryType.NOTE && e.getTone() == RunListener.Tone.ERROR) {
                    r.errors++;
                }
            }
        }
        r.summary = r.statements > 0;

        r.meta.add(new String[] {"Verbindung", r.connection});
        r.meta.add(new String[] {"Schema", join(users)});
        r.meta.add(new String[] {"Worksheet", join(sheets)});
        r.meta.add(new String[] {"Gestartet", r.started});
        r.meta.add(new String[] {"Dauer", r.millis >= 0 ? duration(r.millis) : "–"});
        r.meta.add(new String[] {"Ergebnis", r.countsLine()});
        if (scope != null && !scope.isEmpty()) {
            r.meta.add(new String[] {"Umfang", scope});
        }
        r.meta.add(new String[] {"Exportiert", timestamp(now)});
        return r;
    }

    private static Report.Chapter chapter(RunRecord run, int runNo, boolean several, int maxRows) {
        Report.Chapter ch = new Report.Chapter();
        ch.anchor = "lauf-" + runNo;
        if (several) {
            ch.heading = "Lauf " + runNo + " · " + run.getKind().getLabel() + " · " + timestamp(run.getStartedAt());
            ch.meta.add(new String[] {"Verbindung", connectionText(run)});
            ch.meta.add(new String[] {"Worksheet", sheetText(run)});
            ch.meta.add(new String[] {"Dauer", run.getMillis() >= 0 ? duration(run.getMillis()) : "–"});
        }
        int n = 0;
        for (RunRecord.Step s : run.getSteps()) {
            if (s.isDirective()) {
                if (s.isPrompt()) {
                    Report.Entry e = new Report.Entry(Report.EntryType.CAPTION);
                    e.text = s.promptText();
                    if (!e.text.isEmpty()) {
                        ch.entries.add(e);
                    }
                } else {
                    for (RunRecord.Message m : s.getMessages()) {
                        if (m.getTone() == RunListener.Tone.TABLE) {
                            continue;
                        }
                        ch.entries.add(note(m));
                    }
                }
                continue;
            }
            n++;
            ch.entries.add(statement(s, run, runNo, n, several, maxRows));
        }
        for (RunRecord.Message m : run.getMessages()) {
            ch.entries.add(note(m));
        }
        if (run.isCancelled()) {
            Report.Entry e = new Report.Entry(Report.EntryType.NOTE);
            e.text = "Lauf abgebrochen";
            e.messages.add(new RunRecord.Message(RunListener.Tone.WARN, e.text));
            ch.entries.add(e);
        }
        return ch;
    }

    private static Report.Entry note(RunRecord.Message m) {
        Report.Entry e = new Report.Entry(Report.EntryType.NOTE);
        e.text = m.getText();
        e.messages.add(m);
        return e;
    }

    private static Report.Entry statement(RunRecord.Step s, RunRecord run, int runNo, int n, boolean several,
            int maxRows) {
        Report.Entry e = new Report.Entry(Report.EntryType.STATEMENT);
        e.id = "a" + runNo + "-" + n;
        e.label = several ? runNo + "." + n : String.valueOf(n);
        e.line = s.getLine();
        e.sql = s.getSql() == null ? "" : s.getSql().trim();
        e.verb = s.getVerb();
        e.millis = s.getMillis();
        if (s.isCancelled()) {
            e.status = Report.Status.CANCELLED;
        } else if (s.hasError()) {
            e.status = Report.Status.ERROR;
        } else if (!s.isDone()) {
            e.status = Report.Status.OPEN;
        } else {
            e.status = Report.Status.OK;
        }
        if (s.hasError() && !s.isCancelled()) {
            e.errorCode = s.getErrorCode();
            e.errorText = s.getErrorText();
            e.errorLine = s.getErrorLine();
            e.errorDetails.addAll(s.getErrorDetails());
        }
        if (s.getResult() != null) {
            e.table = table(s.getResult(), null, maxRows, s.hasMoreRows());
        }
        String firstOk = null;
        for (RunRecord.Message m : s.getMessages()) {
            if (m.getTone() == RunListener.Tone.TABLE) {
                continue;
            }
            if (e.table != null && m.getTone() == RunListener.Tone.OK && LOADED.matcher(m.getText()).matches()) {
                continue;
            }
            if (firstOk == null && m.getTone() == RunListener.Tone.OK) {
                firstOk = TIMING.matcher(m.getText()).replaceFirst("");
            }
            e.messages.add(m);
        }
        if (e.status == Report.Status.CANCELLED) {
            e.outcome = "abgebrochen";
        } else if (e.status == Report.Status.ERROR) {
            e.outcome = e.errorCode == 24344 ? "Kompilierfehler" : e.errorCode > 0 ? oraCode(e.errorCode) : "Fehler";
        } else if (e.table != null) {
            e.outcome = rowsText(e.table);
        } else if (run.getKind() == RunRecord.Kind.PLAN) {
            e.outcome = "Ausführungsplan";
        } else if (firstOk != null) {
            e.outcome = firstOk;
        } else if (e.status == Report.Status.OPEN) {
            e.outcome = "läuft";
        } else {
            e.outcome = (e.verb.isEmpty() ? "Anweisung" : e.verb) + " ausgeführt";
        }
        return e;
    }

    // ------------------------------------------------------------------ aus dem Grid

    /**
     * Bericht über ein Ergebnis im Grid.
     *
     * @param title      Titel
     * @param cursor     das Ergebnis
     * @param rows       gewählte Zeilen (Modell-Indizes) oder {@code null} für alle geladenen
     * @param connection Verbindung als Text oder {@code null}
     * @param user       Schema oder {@code null}
     * @param source     Herkunft für den Kopf, z. B. „SQL 2“ oder „DBA-Cockpit“
     * @param now        Zeitpunkt des Exports
     * @param accent     Akzentfarbe als #RRGGBB
     */
    public static Report ofResult(String title, ResultCursor cursor, int[] rows, String connection, String user,
            String source, long now, String accent) {
        return ofResult(title, cursor, rows, connection, user, source, now, accent, MAX_TABLE_ROWS);
    }

    /** Wie {@link #ofResult(String, ResultCursor, int[], String, String, String, long, String)}, mit eigener Zeilengrenze. */
    public static Report ofResult(String title, ResultCursor cursor, int[] rows, String connection, String user,
            String source, long now, String accent, int maxRows) {
        Report r = new Report();
        r.title = title == null || title.trim().isEmpty() ? "Ergebnis" : title.trim();
        r.kind = "Ergebnis";
        r.exportedAt = now;
        if (accent != null) {
            r.accentHex = accent;
        }
        r.connection = connection == null ? "" : connection;
        r.started = timestamp(now);
        r.summary = false;
        Report.Table t = table(cursor, rows, maxRows, rows == null && cursor.hasMore());
        Report.Chapter ch = new Report.Chapter();
        ch.anchor = "ergebnis";
        Report.Entry e = new Report.Entry(Report.EntryType.STATEMENT);
        e.id = "a1-1";
        e.sql = cursor.getStatement() == null ? "" : cursor.getStatement().getText().trim();
        e.verb = cursor.getStatement() == null ? "" : cursor.getStatement().getVerb();
        e.table = t;
        e.outcome = rowsText(t);
        ch.entries.add(e);
        r.chapters.add(ch);
        r.statements = 1;

        if (connection != null && !connection.isEmpty()) {
            r.meta.add(new String[] {"Verbindung", connection});
        }
        if (user != null && !user.isEmpty()) {
            r.meta.add(new String[] {"Schema", user.toUpperCase(Locale.ROOT)});
        }
        if (source != null && !source.isEmpty()) {
            r.meta.add(new String[] {"Quelle", source});
        }
        String rowsInfo;
        if (rows != null) {
            rowsInfo = "Auswahl: " + count(rows.length) + " von " + count(cursor.getRowCount());
        } else if (cursor.hasMore()) {
            rowsInfo = count(cursor.getRowCount()) + " geladen, weitere in der Datenbank";
        } else {
            rowsInfo = count(cursor.getRowCount()) + ", vollständig";
        }
        r.meta.add(new String[] {"Zeilen", rowsInfo});
        r.meta.add(new String[] {"Spalten", String.valueOf(cursor.getColumns().size())});
        r.meta.add(new String[] {"Exportiert", timestamp(now)});
        return r;
    }

    // ------------------------------------------------------------------ Tabelle

    /**
     * Übernimmt die Zeilen eines Ergebnisses (die Zellen sind unveränderlich; kopiert wird nur die Liste).
     *
     * @param rows Modell-Indizes oder {@code null} für alle geladenen
     * @param max  höchstens so viele Zeilen
     */
    static Report.Table table(ResultCursor c, int[] rows, int max, boolean more) {
        List<ResultCursor.Column> cols = c.getColumns();
        int n = cols.size();
        List<String> names = new ArrayList<String>();
        List<String> types = new ArrayList<String>();
        boolean[] typedNumeric = new boolean[n];
        for (int k = 0; k < n; k++) {
            names.add(cols.get(k).getName());
            types.add(cols.get(k).getTypeName() == null ? "" : cols.get(k).getTypeName());
            typedNumeric[k] = numericType(cols.get(k).getSqlType());
        }
        int available = rows == null ? c.getRowCount() : rows.length;
        int take = Math.min(available, max);
        List<Cell[]> out = new ArrayList<Cell[]>(take);
        int[] numberCount = new int[n];
        int[] valueCount = new int[n];
        for (int i = 0; i < take; i++) {
            int idx = rows == null ? i : rows[i];
            if (idx < 0 || idx >= c.getRowCount()) {
                continue;
            }
            Cell[] cells = c.getRow(idx);
            out.add(cells);
            if (i < 2000) {
                for (int k = 0; k < n && k < cells.length; k++) {
                    Cell cell = cells[k];
                    if (cell != null && !cell.isNull()) {
                        valueCount[k]++;
                        if (cell.getKind() == Cell.Kind.NUMBER) {
                            numberCount[k]++;
                        }
                    }
                }
            }
        }
        boolean[] numeric = new boolean[n];
        for (int k = 0; k < n; k++) {
            numeric[k] = valueCount[k] > 0 ? numberCount[k] == valueCount[k] : typedNumeric[k];
        }
        return new Report.Table(names, types, numeric, out, available, more);
    }

    private static boolean numericType(int sqlType) {
        switch (sqlType) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT:
            case Types.FLOAT:
            case Types.REAL:
            case Types.DOUBLE:
            case 100:   // BINARY_FLOAT
            case 101:   // BINARY_DOUBLE
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ Texte

    static String rowsText(Report.Table t) {
        int n = t.getAvailable();
        String s = count(n) + (n == 1 ? " Zeile" : " Zeilen");
        if (t.hasMore()) {
            s += ", weitere vorhanden";
        }
        return s;
    }

    private static String connectionText(RunRecord run) {
        String c = run.getConnection();
        String p = run.getProfileName();
        if (p.isEmpty() || p.equalsIgnoreCase(c)) {
            return c;
        }
        if (c.isEmpty()) {
            return p;
        }
        return p + " · " + c;
    }

    private static String sheetText(RunRecord run) {
        String f = run.getFileName();
        return f == null || f.isEmpty() || f.equals(run.getSheetName()) ? run.getSheetName()
                : run.getSheetName() + " · " + f;
    }

    private static String join(Set<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (v == null || v.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(v);
        }
        return sb.length() == 0 ? "–" : sb.toString();
    }

    /** „ORA-00942“ aus der Nummer. */
    public static String oraCode(int code) {
        return String.format(Locale.ROOT, "ORA-%05d", code);
    }

    /** Ganze Zahl mit Tausenderpunkt. */
    public static String count(long n) {
        DecimalFormat f = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return f.format(n);
    }

    /** Dauer wie in der Ausgabe: „0,02 s“, ab einer Minute „2 min 05 s“. */
    public static String duration(long millis) {
        if (millis < 0) {
            return "–";
        }
        if (millis < 60000) {
            DecimalFormat f = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
            return f.format(millis / 1000.0) + " s";
        }
        long s = Math.round(millis / 1000.0);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) {
            return h + " h " + String.format(Locale.ROOT, "%02d", m) + " min";
        }
        return m + " min " + String.format(Locale.ROOT, "%02d", sec) + " s";
    }

    /** Zeitpunkt als „13.12.2026 14:25:03“. */
    public static String timestamp(long millis) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(new Date(millis));
    }
}
