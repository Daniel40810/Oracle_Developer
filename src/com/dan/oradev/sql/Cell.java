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
    private final String rasterTable;
    private final long rasterId;

    public Cell(String text, Kind kind) {
        this.text = text == null ? "" : text;
        this.kind = kind;
        this.geometry = null;
        this.rasterTable = null;
        this.rasterId = -1;
    }

    private Cell(String rasterTable, long rasterId) {
        this.text = "GeoRaster " + rasterTable + " · " + rasterId;
        this.kind = Kind.OBJECT;
        this.geometry = null;
        this.rasterTable = rasterTable;
        this.rasterId = rasterId;
    }

    /**
     * Zelle mit einem GeoRaster. Sie merkt sich, wo seine Zellen liegen
     * (Rasterdatentabelle und Nummer); damit findet die Karte das Raster wieder.
     */
    public static Cell raster(String rasterTable, long rasterId) {
        return new Cell(rasterTable, rasterId);
    }

    /** Zelle mit gelesener Geometrie; der Anzeigetext ist ihre Kurzbeschreibung. */
    public Cell(Geometry geometry) {
        this.text = geometry.describe();
        this.kind = Kind.GEOMETRY;
        this.geometry = geometry;
        this.rasterTable = null;
        this.rasterId = -1;
    }

    /** {@code true}, wenn die Zelle ein GeoRaster mit bekannter Ablage ist. */
    public boolean isRaster() { return rasterTable != null; }
    /** Rasterdatentabelle des GeoRaster oder {@code null}. */
    public String getRasterTable() { return rasterTable; }
    /** Nummer des GeoRaster in seiner Rasterdatentabelle; -1, wenn die Zelle keins ist. */
    public long getRasterId() { return rasterId; }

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
