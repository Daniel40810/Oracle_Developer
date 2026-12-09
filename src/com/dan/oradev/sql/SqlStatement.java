package com.dan.oradev.sql;

/** Eine Anweisung aus einem Worksheet, mit ihrer Lage im Quelltext. */
public final class SqlStatement {

    /** Art einer Anweisung; bestimmt Rückmeldung und Transaktionsanzeige. */
    public enum Kind { QUERY, DML, TCL, DDL, PLSQL, SQLPLUS }

    private final String text;
    private final int start;
    private final int end;
    private final Kind kind;
    private final String verb;

    public SqlStatement(String text, int start, int end, Kind kind, String verb) {
        this.text = text;
        this.start = start;
        this.end = end;
        this.kind = kind;
        this.verb = verb;
    }

    /** Ausführbarer Text: bei SQL ohne das schließende Semikolon, bei PL/SQL mit. */
    public String getText() { return text; }

    /** Erstes Zeichen der Anweisung im Quelltext. */
    public int getStart() { return start; }

    /** Ende im Quelltext (ausschließend), samt Abschlusszeichen. */
    public int getEnd() { return end; }

    public Kind getKind() { return kind; }

    /** Die ersten ein bis zwei Wörter in Großschrift, z. B. {@code CREATE TABLE}. */
    public String getVerb() { return verb; }

    /** Erste Zeile, gekürzt; für Historie und Meldungen. */
    public String firstLine(int max) {
        String t = text.trim();
        int nl = t.indexOf('\n');
        if (nl >= 0) {
            t = t.substring(0, nl).trim() + " …";
        }
        return t.length() <= max ? t : t.substring(0, Math.max(1, max - 1)) + "…";
    }

    @Override
    public String toString() {
        return kind + ": " + firstLine(60);
    }
}
