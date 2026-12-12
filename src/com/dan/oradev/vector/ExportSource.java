package com.dan.oradev.vector;

import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Woher die Zeilen eines Exports kommen: aus einer Tabelle oder View, aus
 * einer Abfrage, die dafür neu und vollständig läuft, oder aus Zeilen, die
 * schon im Speicher liegen (ein Ergebnis, eine Kartenebene, eine Auswahl).
 */
public final class ExportSource {

    /** Art der Quelle. */
    public enum Kind {
        TABLE("Tabelle oder View"), QUERY("Abfrage des Ergebnisses"), MEMORY("Geladene Zeilen");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final Kind kind;
    private final String table;
    private final String where;
    private final String query;
    private final String name;
    private final List<ResultCursor.Column> columns;
    private final List<Cell[]> rows;
    private final boolean partial;
    private final boolean selection;

    private ExportSource(Kind kind, String table, String where, String query, String name, List<ResultCursor.Column> columns,
                         List<Cell[]> rows, boolean partial, boolean selection) {
        this.kind = kind;
        this.table = table;
        this.where = where;
        this.query = query;
        this.name = name;
        this.columns = columns;
        this.rows = rows;
        this.partial = partial;
        this.selection = selection;
    }

    /**
     * @param table Name der Tabelle oder View, auf Wunsch mit Schema davor
     * @param where Bedingung ohne das Wort WHERE; leer: alle Zeilen
     */
    public static ExportSource table(String table, String where) {
        String t = table == null ? "" : table.trim();
        String w = where == null ? "" : where.trim();
        while (w.endsWith(";")) {
            w = w.substring(0, w.length() - 1).trim();
        }
        if (w.toUpperCase(Locale.ROOT).startsWith("WHERE ")) {
            w = w.substring(6).trim();
        }
        return new ExportSource(Kind.TABLE, t, w, null, t, null, null, false, false);
    }

    /** Eine Abfrage; sie läuft für den Export neu und wird ganz gelesen. */
    public static ExportSource query(String sql) {
        String q = sql == null ? "" : sql.trim();
        while (q.endsWith(";") || q.endsWith("/")) {
            q = q.substring(0, q.length() - 1).trim();
        }
        return new ExportSource(Kind.QUERY, null, null, q, "Abfrage", null, null, false, false);
    }

    /**
     * Zeilen aus dem Speicher. Auf dem EDT aufrufen: Die Zeilen werden hier festgehalten, was später nachgeladen wird,
     * gehört nicht mehr dazu.
     *
     * @param only Nummern der Zeilen, die exportiert werden; {@code null}: alle geladenen
     */
    public static ExportSource memory(ResultCursor cursor, int[] only, String name) {
        List<Cell[]> rows = new ArrayList<Cell[]>();
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        boolean partial = false;
        if (cursor != null) {
            cols.addAll(cursor.getColumns());
            if (only == null) {
                for (int i = 0; i < cursor.getRowCount(); i++) {
                    rows.add(cursor.getRow(i));
                }
                partial = cursor.hasMore();
            } else {
                for (int i : only) {
                    if (i >= 0 && i < cursor.getRowCount()) {
                        rows.add(cursor.getRow(i));
                    }
                }
            }
        }
        return new ExportSource(Kind.MEMORY, null, null, null, name == null || name.trim().isEmpty() ? "Ergebnis" : name.trim(),
                Collections.unmodifiableList(cols), Collections.unmodifiableList(rows), partial, only != null);
    }

    public Kind getKind() { return kind; }
    public String getTable() { return table; }
    public String getWhere() { return where; }
    /** Wie die Quelle in Meldungen heißt. */
    public String getName() { return name; }
    /** Die Spalten einer Quelle im Speicher; sonst {@code null}. */
    public List<ResultCursor.Column> getColumns() { return columns; }
    /** Die Zeilen einer Quelle im Speicher; sonst {@code null}. */
    public List<Cell[]> getRows() { return rows; }
    /** {@code true}: Das Ergebnis war nicht vollständig geladen; es fehlen Zeilen. */
    public boolean isPartial() { return partial; }
    /** {@code true}: nur die ausgewählten Zeilen. */
    public boolean isSelection() { return selection; }

    /** Die Abfrage, die für den Export läuft; {@code null} bei Zeilen aus dem Speicher. */
    public String sql() {
        if (kind == Kind.TABLE) {
            return "SELECT * FROM " + table + (where.isEmpty() ? "" : "\n WHERE " + where);
        }
        return query;
    }

    /** Warum aus dieser Quelle nicht exportiert werden kann; {@code null}, wenn es geht. */
    public String problem() {
        switch (kind) {
            case TABLE:
                if (table.isEmpty()) {
                    return "Tabelle oder View wählen";
                }
                for (String part : table.split("\\.", -1)) {
                    if (!VectorTarget.isName(part)) {
                        return "„" + table + "“ ist kein einfacher Name einer Tabelle oder View";
                    }
                }
                return table.split("\\.", -1).length > 2 ? "„" + table + "“ ist kein einfacher Name einer Tabelle oder View" : null;
            case QUERY:
                if (query.isEmpty()) {
                    return "Es gibt keine Abfrage: erst eine ausführen, deren Ergebnis exportiert werden soll";
                }
                String head = query.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)--.*$", " ").trim().toUpperCase(Locale.ROOT);
                return head.startsWith("SELECT") || head.startsWith("WITH") || head.startsWith("(") ? null
                        : "Das ist keine Abfrage: Exportiert wird das Ergebnis eines SELECT";
            default:
                return rows == null || rows.isEmpty() ? (selection ? "Es ist keine Zeile ausgewählt" : "Es sind keine Zeilen geladen") : null;
        }
    }

    @Override
    public String toString() {
        switch (kind) {
            case TABLE:
                return table + (where.isEmpty() ? "" : " (mit Bedingung)");
            case QUERY:
                return "Abfrage";
            default:
                return name + (selection ? " (Auswahl)" : "");
        }
    }
}
