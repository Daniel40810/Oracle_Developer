package com.dan.oradev.report;

import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.RunListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ein Bericht, unabhängig vom Format: Kopf, Kapitel (je Lauf) mit ihren
 * Einträgen und die Zusammenfassung. {@link ReportBuilder} baut ihn auf dem
 * EDT aus dem Protokoll oder einem Ergebnis; {@link PdfReport} und
 * {@link HtmlReport} schreiben ihn danach auf einem eigenen Thread.
 */
public final class Report {

    /** Ausgang einer Anweisung. */
    public enum Status {
        OK("OK"), ERROR("Fehler"), CANCELLED("abgebrochen"), OPEN("läuft");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    /** Art eines Eintrags. */
    public enum EntryType {
        /** Eine Anweisung mit SQL, Ergebnis, Meldungen und Fehler. */
        STATEMENT,
        /** Zwischenüberschrift (PROMPT im Skript). */
        CAPTION,
        /** Einzelne Meldung ohne Anweisung (Commit, SET SERVEROUTPUT …). */
        NOTE,
        /** Kommentarzeilen zwischen den Anweisungen eines Worksheets (Listing). */
        COMMENT,
        /** Code ohne Nummer, z. B. ein Abschnitt eines PowerShell-Skripts (Listing). */
        CODE
    }

    /**
     * Eine Ergebnistabelle. Sie hält die Zellen des Ergebnisses (unveränderlich, darum auch auf dem Thread des
     * Schreibers sicher); {@link #getRows()} liefert dieselben Werte als Text, {@code null} heißt NULL.
     */
    public static final class Table {
        private final List<String> columns;
        private final List<String> types;
        private final boolean[] numeric;
        private final List<Cell[]> cells;
        private final int available;
        private final boolean more;
        private volatile List<String[]> rows;

        Table(List<String> columns, List<String> types, boolean[] numeric, List<Cell[]> cells, int available,
                boolean more) {
            this.columns = Collections.unmodifiableList(new ArrayList<String>(columns));
            this.types = Collections.unmodifiableList(new ArrayList<String>(types));
            this.numeric = numeric.clone();
            this.cells = Collections.unmodifiableList(cells);
            this.available = available;
            this.more = more;
        }

        public List<String> getColumns() { return columns; }
        public List<String> getTypes() { return types; }
        /** {@code true} für Spalten, deren Werte Zahlen sind (rechtsbündig). */
        public boolean isNumeric(int column) { return numeric[column]; }

        /** Die Werte als Text, {@code null} für NULL. */
        public List<String[]> getRows() {
            List<String[]> r = rows;
            if (r == null) {
                List<String[]> out = new ArrayList<String[]>(cells.size());
                int n = columns.size();
                for (Cell[] row : cells) {
                    String[] t = new String[n];
                    for (int k = 0; k < n; k++) {
                        Cell c = k < row.length ? row[k] : null;
                        t[k] = c == null || c.isNull() ? null : c.getText();
                    }
                    out.add(t);
                }
                r = Collections.unmodifiableList(out);
                rows = r;
            }
            return r;
        }

        /** Zahl der Zeilen in der Tabelle (höchstens die Grenze des Formats). */
        public int size() { return cells.size(); }

        /** Die Zelle oder {@link Cell#NULL}. */
        public Cell getCell(int row, int column) {
            Cell[] r = cells.get(row);
            Cell c = column < r.length ? r[column] : null;
            return c == null ? Cell.NULL : c;
        }

        /** {@code true}, wenn die Zelle eine Zahl ist. */
        public boolean isNumber(int row, int column) {
            return row >= 0 && column >= 0 && row < cells.size() && getCell(row, column).getKind() == Cell.Kind.NUMBER;
        }
        /** Geladene Zeilen (die Tabelle zeigt höchstens die ersten davon, siehe {@link #size()}). */
        public int getAvailable() { return available; }
        /** {@code true}, wenn die Datenbank weitere Zeilen hatte, die nicht geladen wurden. */
        public boolean hasMore() { return more; }
        /** {@code true}, wenn nicht alle geladenen Zeilen in der Tabelle stehen. */
        public boolean isShortened() { return cells.size() < available; }
    }

    /** Ein Eintrag eines Kapitels. */
    public static final class Entry {
        EntryType type;
        String id = "";
        String label = "";
        int line;
        String sql = "";
        String verb = "";
        Status status = Status.OK;
        long millis = -1;
        String outcome = "";
        Table table;
        final List<RunRecord.Message> messages = new ArrayList<RunRecord.Message>();
        int errorCode;
        String errorText;
        int errorLine;
        final List<String> errorDetails = new ArrayList<String>();
        String text = "";
        SqlStyle.Kind[] kinds;
        String art = "";
        int lines;
        boolean attached;

        Entry(EntryType type) {
            this.type = type;
        }

        public EntryType getType() { return type; }
        /** Anker für Verweise, z. B. {@code a1-3}. */
        public String getId() { return id; }
        /** Nummer, wie der Bericht sie zeigt: „3“ oder bei mehreren Läufen „2.3“; leer ohne Nummer. */
        public String getLabel() { return label; }
        public int getLine() { return line; }
        public String getSql() { return sql; }
        public String getVerb() { return verb; }
        public Status getStatus() { return status; }
        public long getMillis() { return millis; }
        /** Kurzform des Ausgangs: „21 Zeilen“, „3 Zeilen eingefügt“, „ORA-00942“. */
        public String getOutcome() { return outcome; }
        public Table getTable() { return table; }
        public List<RunRecord.Message> getMessages() { return messages; }
        public boolean hasError() { return errorText != null; }
        public int getErrorCode() { return errorCode; }
        public String getErrorText() { return errorText; }
        public int getErrorLine() { return errorLine; }
        public List<String> getErrorDetails() { return errorDetails; }
        /** Text einer Zwischenüberschrift oder Meldung. */
        public String getText() { return text; }
        /**
         * Färbung je Zeichen von {@link #getSql()} (nur im Listing, dort aus dem ganzen Text gewonnen);
         * {@code null}: beim Setzen aus dem SQL selbst bestimmen.
         */
        public SqlStyle.Kind[] getKinds() { return kinds; }
        /** Art der Anweisung im Listing: „Abfrage“, „DDL“, „PL/SQL“ …; leer sonst. */
        public String getArt() { return art; }
        /** Zahl der Quelltextzeilen im Listing. */
        public int getLines() { return lines; }
        /** Kommentar, der ohne Leerzeile vor der nächsten Anweisung steht (zusammen halten). */
        public boolean isAttached() { return attached; }
        /** Ton einer Meldung (nur {@link EntryType#NOTE}). */
        public RunListener.Tone getTone() {
            return messages.isEmpty() ? null : messages.get(0).getTone();
        }
    }

    /** Ein Kapitel: ein Lauf bzw. das Ergebnis. */
    public static final class Chapter {
        String heading;
        String anchor = "";
        final List<String[]> meta = new ArrayList<String[]>();
        final List<Entry> entries = new ArrayList<Entry>();

        /** Überschrift; {@code null}, wenn der Bericht nur ein Kapitel hat. */
        public String getHeading() { return heading; }
        public String getAnchor() { return anchor; }
        /** Angaben unter der Überschrift (Paare Bezeichnung, Wert). */
        public List<String[]> getMeta() { return meta; }
        public List<Entry> getEntries() { return entries; }
    }

    String title = "";
    String kind = "";
    final List<String[]> meta = new ArrayList<String[]>();
    final List<Chapter> chapters = new ArrayList<Chapter>();
    boolean summary = true;
    long exportedAt;
    String connection = "";
    String started = "";
    int statements;
    int errors;
    int cancelled;
    long millis = -1;
    String accentHex = "#1B5E6B";
    boolean listing;
    String subtitle;
    String listingCounts = "";
    String overviewTitle = "Zusammenfassung";

    public String getTitle() { return title; }
    /** Art des Berichts: „Skriptlauf“, „Ausgabe“, „Ergebnis“. */
    public String getKind() { return kind; }
    /** Kopfangaben (Paare Bezeichnung, Wert). */
    public List<String[]> getMeta() { return meta; }
    public List<Chapter> getChapters() { return chapters; }
    /** {@code true}, wenn am Ende eine Zusammenfassung steht. */
    public boolean hasSummary() { return summary; }
    public long getExportedAt() { return exportedAt; }
    /** Verbindung für die Kopfzeile der Folgeseiten. */
    public String getConnection() { return connection; }
    /** Beginn des (ersten) Laufs, formatiert. */
    public String getStarted() { return started; }
    public int getStatements() { return statements; }
    public int getErrors() { return errors; }
    public int getCancelled() { return cancelled; }
    /** Gesamtdauer der Läufe; -1, wenn nicht bekannt. */
    public long getMillis() { return millis; }

    /**
     * {@code true} für ein Listing (Worksheet oder PowerShell-Skript als Bericht): Anweisungen ohne Ausgang,
     * mit Zeilennummern, Kommentaren und am Ende einer Übersicht statt der Zusammenfassung.
     */
    public boolean isListing() { return listing; }
    /** Zeile unter dem Titel im Band. */
    public String getSubtitle() {
        return subtitle != null ? subtitle : kind + " · Bericht aus Oracle_Developer";
    }
    /** Überschrift der Tabelle am Ende: „Zusammenfassung“ bzw. „Übersicht“. */
    public String getOverviewTitle() { return overviewTitle; }

    /** Alle Anweisungen über alle Kapitel. */
    public List<Entry> statements() {
        List<Entry> out = new ArrayList<Entry>();
        for (Chapter c : chapters) {
            for (Entry e : c.entries) {
                if (e.type == EntryType.STATEMENT) {
                    out.add(e);
                }
            }
        }
        return out;
    }

    /** Alle Tabellen des Berichts. */
    public List<Table> tables() {
        List<Table> out = new ArrayList<Table>();
        for (Chapter c : chapters) {
            for (Entry e : c.entries) {
                if (e.table != null) {
                    out.add(e.table);
                }
            }
        }
        return out;
    }

    /** Zählung in einer Zeile: „7 Anweisungen · 2 Fehler“. */
    public String countsLine() {
        StringBuilder sb = new StringBuilder();
        sb.append(statements).append(statements == 1 ? " Anweisung" : " Anweisungen");
        sb.append(" · ").append(errors == 0 ? "keine Fehler" : errors + " Fehler");
        if (cancelled > 0) {
            sb.append(" · ").append(cancelled).append(" abgebrochen");
        }
        return sb.toString();
    }

    /** Zusammenfassung in einer Zeile: „7 Anweisungen · 2 Fehler · 1,23 s“. */
    public String summaryLine() {
        if (listing) {
            return listingCounts;
        }
        return millis >= 0 ? countsLine() + " · " + ReportBuilder.duration(millis) : countsLine();
    }
}
