package com.dan.oradev.vector;

import java.io.File;

/** Was ein Export schreiben soll: Quelle, Format, Datei und die Einstellungen dazu. */
public final class ExportRequest {

    private ExportSource source;
    private ExportFormat format = ExportFormat.GPKG;
    private File file;
    private int targetEpsg;
    private String geometryColumn = "";
    private String layerName = "";

    public ExportSource getSource() { return source; }
    public ExportRequest source(ExportSource s) {
        this.source = s;
        return this;
    }

    public ExportFormat getFormat() { return format; }
    public ExportRequest format(ExportFormat f) {
        this.format = f == null ? ExportFormat.GPKG : f;
        return this;
    }

    /** Die Zieldatei, mit der Endung des Formats. */
    public File getFile() { return file == null ? null : format.withExtension(file); }
    public ExportRequest file(File f) {
        this.file = f;
        return this;
    }

    /** EPSG-Nummer, in die umgerechnet wird; 0: Die Datei behält das System der Daten. */
    public int getTargetEpsg() { return targetEpsg; }
    public ExportRequest targetEpsg(int epsg) {
        this.targetEpsg = Math.max(0, epsg);
        return this;
    }

    /** Name der Geometriespalte, die exportiert wird; leer: die erste. */
    public String getGeometryColumn() { return geometryColumn; }
    public ExportRequest geometryColumn(String name) {
        this.geometryColumn = name == null ? "" : name.trim();
        return this;
    }

    /** Name der Ebene in der Datei; leer: der Name der Datei. */
    public String getLayerName() { return layerName.isEmpty() ? ExportFormat.layerName(getFile()) : layerName; }
    public ExportRequest layerName(String name) {
        this.layerName = name == null ? "" : name.trim();
        return this;
    }
}
