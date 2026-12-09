package com.dan.oradev.sql;

import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ein Datenbankfehler in lesbarer Form, mit Fehlerstelle, wenn der Treiber sie nennt. */
public final class OraError {

    /** Ein einzelner Kompilierfehler einer PL/SQL-Einheit. */
    public static final class Detail {
        private final int line;
        private final int column;
        private final String text;
        private final int offset;

        public Detail(int line, int column, String text, int offset) {
            this.line = line;
            this.column = column;
            this.text = text == null ? "" : text.trim();
            this.offset = offset;
        }

        /** Zeile und Spalte, wie die Datenbank sie zählt (ab dem Schlüsselwort der Einheit). */
        public int getLine() { return line; }
        public int getColumn() { return column; }
        public String getText() { return text; }

        /** Stelle in der ausgeführten Anweisung (ab 0). */
        public int getOffset() { return offset; }

        @Override
        public String toString() {
            return "Zeile " + line + ", Spalte " + column + ": " + text;
        }
    }

    private final int code;
    private final String message;
    private final int position;
    private final List<Detail> details;

    public OraError(int code, String message, int position) {
        this(code, message, position, Collections.<Detail>emptyList());
    }

    public OraError(int code, String message, int position, List<Detail> details) {
        this.code = code;
        this.message = message;
        this.position = position;
        this.details = Collections.unmodifiableList(new ArrayList<Detail>(details));
    }

    /** Kompilierfehler einer PL/SQL-Einheit; leer bei gewöhnlichen Fehlern. */
    public List<Detail> getDetails() { return details; }

    public static OraError of(Throwable error) {
        int code = error instanceof SQLException ? ((SQLException) error).getErrorCode() : 0;
        String msg = error.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            msg = error.getClass().getSimpleName();
        }
        msg = msg.trim().replaceAll("\\s*\\(CONNECTION_ID=[^)]*\\)", "");
        return new OraError(code, msg, findPosition(error));
    }

    /**
     * Der Oracle-Treiber hängt die Fehlerstelle als {@code OracleDatabaseException}
     * an. Über Reflection gelesen, damit dieser Code ohne den Treiber kompiliert.
     */
    private static int findPosition(Throwable error) {
        Throwable t = error;
        for (int depth = 0; t != null && depth < 6; depth++, t = t.getCause()) {
            if (t.getClass().getName().equals("oracle.jdbc.OracleDatabaseException")) {
                try {
                    Method m = t.getClass().getMethod("getErrorPosition");
                    Object v = m.invoke(t);
                    if (v instanceof Number) {
                        return ((Number) v).intValue();
                    }
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** ORA-Nummer oder 0. */
    public int getCode() { return code; }

    public String getMessage() { return message; }

    /** Zeichenstelle in der Anweisung (ab 0) oder -1, wenn unbekannt. */
    public int getPosition() { return position; }

    /** ORA-01013: Abbruch durch den Anwender. */
    public boolean isCancelled() { return code == 1013; }

    public String firstLine() {
        int nl = message.indexOf('\n');
        return nl < 0 ? message : message.substring(0, nl).trim();
    }
}
