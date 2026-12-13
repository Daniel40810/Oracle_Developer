package com.dan.oradev.info;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Woher die Claude-Info liest: im Programm die Verbindung der Sitzung
 * ({@link JdbcSource}), im Test ein Stellvertreter. Jede Abfrage beginnt mit
 * einer Marke {@code /* CI:name *&#47;}, an der der Stellvertreter sie erkennt.
 */
public interface InfoSource {

    /** Ergebnis einer Abfrage: Spaltennamen und Zeilen als Text ({@code null} heißt NULL). */
    final class Rows {
        private final List<String> columns;
        private final List<String[]> rows;

        public Rows(List<String> columns, List<String[]> rows) {
            this.columns = Collections.unmodifiableList(new ArrayList<String>(columns));
            this.rows = Collections.unmodifiableList(new ArrayList<String[]>(rows));
        }

        /** Ergebnis ohne Spaltennamen (Tests). */
        public static Rows of(List<String[]> rows) {
            return new Rows(Collections.<String>emptyList(), rows);
        }

        public List<String> getColumns() { return columns; }
        public List<String[]> getRows() { return rows; }
        public int size() { return rows.size(); }
        public boolean isEmpty() { return rows.isEmpty(); }

        /** Wert in Zeile {@code r}, Spalte {@code c}; {@code null}, wenn es die Stelle nicht gibt. */
        public String get(int r, int c) {
            if (r < 0 || r >= rows.size()) {
                return null;
            }
            String[] row = rows.get(r);
            return row == null || c < 0 || c >= row.length ? null : row[c];
        }

        /** Spalte nach Namen (ohne Rücksicht auf Groß/klein) oder -1. */
        public int column(String name) {
            for (int i = 0; i < columns.size(); i++) {
                if (columns.get(i) != null && columns.get(i).equalsIgnoreCase(name)) {
                    return i;
                }
            }
            return -1;
        }

        /** Wert nach Spaltennamen; {@code null}, wenn es die Spalte nicht gibt. */
        public String get(int r, String name) {
            return get(r, column(name));
        }
    }

    /** Führt eine Abfrage aus und liest alle Zeilen. */
    Rows query(String sql) throws SQLException;

    /** Führt einen PL/SQL-Block aus; die Claude-Info stellt damit nur DBMS_METADATA für die Sitzung ein. */
    void call(String plsql) throws SQLException;

    /**
     * Führt einen PL/SQL-Block mit genau einem Platzhalter {@code ?} aus, der einen CLOB zurückgibt
     * (Massenabruf der DDL über {@code DBMS_METADATA.OPEN}/{@code FETCH_DDL}); {@code null} bleibt {@code null}.
     */
    String callClob(String plsql) throws SQLException;

    /** Die Marke einer Abfrage ({@code CI:name}) oder {@code null}. */
    static String tag(String sql) {
        if (sql == null) {
            return null;
        }
        int a = sql.indexOf("/* CI:");
        if (a < 0) {
            return null;
        }
        int b = sql.indexOf(" */", a);
        return b < 0 ? null : sql.substring(a + 3, b);
    }

    /** {@code true} für einen Abbruch durch den Benutzer (ORA-01013). */
    static boolean isCancel(SQLException ex) {
        return ex != null && (ex.getErrorCode() == 1013
                || String.valueOf(ex.getMessage()).toUpperCase(Locale.ROOT).contains("ORA-01013"));
    }
}
