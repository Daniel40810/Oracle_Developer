package com.dan.oradev.sql;

/** Ein Wert im Ergebnis-Grid: Anzeigetext plus Art, damit das Grid ihn passend malt. */
public final class Cell {

    /** Art des Werts. */
    public enum Kind { TEXT, NUMBER, DATE, NULL, LOB, OBJECT }

    public static final Cell NULL = new Cell("", Kind.NULL);

    private final String text;
    private final Kind kind;

    public Cell(String text, Kind kind) {
        this.text = text == null ? "" : text;
        this.kind = kind;
    }

    public String getText() { return text; }
    public Kind getKind() { return kind; }
    public boolean isNull() { return kind == Kind.NULL; }

    @Override
    public String toString() {
        return text;
    }
}
