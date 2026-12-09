package com.dan.oradev.sql;

import com.dan.oradev.geo.Geometry;

/** Ein Wert im Ergebnis-Grid: Anzeigetext plus Art, damit das Grid ihn passend malt. */
public final class Cell {

    /** Art des Werts. */
    public enum Kind { TEXT, NUMBER, DATE, NULL, LOB, OBJECT, GEOMETRY }

    public static final Cell NULL = new Cell("", Kind.NULL);

    private final String text;
    private final Kind kind;
    private final Geometry geometry;

    public Cell(String text, Kind kind) {
        this.text = text == null ? "" : text;
        this.kind = kind;
        this.geometry = null;
    }

    /** Zelle mit gelesener Geometrie; der Anzeigetext ist ihre Kurzbeschreibung. */
    public Cell(Geometry geometry) {
        this.text = geometry.describe();
        this.kind = Kind.GEOMETRY;
        this.geometry = geometry;
    }

    /** Die Geometrie einer Zelle der Art {@link Kind#GEOMETRY}, sonst {@code null}. */
    public Geometry getGeometry() { return geometry; }

    public String getText() { return text; }
    public Kind getKind() { return kind; }
    public boolean isNull() { return kind == Kind.NULL; }

    @Override
    public String toString() {
        return text;
    }
}
