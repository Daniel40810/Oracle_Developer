package com.dan.oradev.vector;

/** Was ein Import tun soll: Weg, Ebene, Koordinatensystem und die Schalter. */
public final class VectorRequest {

    /** Der Weg in die Datenbank. */
    public enum Route {
        SESSION("Über die Sitzung"),
        GDAL("GDAL direkt");

        private final String label;

        Route(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private Route route = Route.SESSION;
    private String layer = "";
    private int sourceSrid;
    private int targetSrid;
    private boolean dropZ;
    private boolean multi;
    private boolean metadata = true;
    private String gdalDatabase = "";
    private int batchSize = 200;

    public Route getRoute() { return route; }
    public VectorRequest route(Route r) {
        this.route = r == null ? Route.SESSION : r;
        return this;
    }

    /** Name der Ebene in der Datei; leer: die erste. */
    public String getLayer() { return layer; }
    public VectorRequest layer(String name) {
        this.layer = name == null ? "" : name;
        return this;
    }

    /** SRID der Koordinaten in der Datei, wenn die Datei keins nennt; 0: nehmen, was die Datei sagt. */
    public int getSourceSrid() { return sourceSrid; }
    public VectorRequest sourceSrid(int srid) {
        this.sourceSrid = Math.max(0, srid);
        return this;
    }

    /** SRID, mit dem die Geometrien in der Tabelle stehen sollen; 0: wie in der Datei. */
    public int getTargetSrid() { return targetSrid; }
    public VectorRequest targetSrid(int srid) {
        this.targetSrid = Math.max(0, srid);
        return this;
    }

    /** Höhen weglassen. */
    public boolean isDropZ() { return dropZ; }
    public VectorRequest dropZ(boolean on) {
        this.dropZ = on;
        return this;
    }

    /** Nur GDAL direkt: einfache Geometrien zu Mehrfachgeometrien machen, damit die Tabelle einen Typ hat. */
    public boolean isMulti() { return multi; }
    public VectorRequest multi(boolean on) {
        this.multi = on;
        return this;
    }

    /** Die Spalte nach dem Laden in USER_SDO_GEOM_METADATA eintragen, wenn sie dort fehlt. */
    public boolean isMetadata() { return metadata; }
    public VectorRequest metadata(boolean on) {
        this.metadata = on;
        return this;
    }

    /** Die Datenbank, wie GDAL sie anspricht, etwa {@code localhost:1521/PDBORCL}. */
    public String getGdalDatabase() { return gdalDatabase; }
    public VectorRequest gdalDatabase(String db) {
        this.gdalDatabase = db == null ? "" : db.trim();
        return this;
    }

    public int getBatchSize() { return batchSize; }
    public VectorRequest batchSize(int n) {
        this.batchSize = Math.max(1, Math.min(5000, n));
        return this;
    }

    /** Liest eine Zahl aus einem Eingabefeld; leer oder unlesbar ergibt 0. */
    public static int number(String text) {
        try {
            String t = text == null ? "" : text.trim().toUpperCase(java.util.Locale.ROOT).replace("EPSG:", "");
            return t.isEmpty() ? 0 : Math.max(0, Integer.parseInt(t));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
