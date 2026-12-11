package com.dan.oradev.raster;

/** Die Angaben für einen Import, so wie das Formular sie liefert. */
public final class RasterRequest {

    /** Auf welchem Weg das Raster in die Datenbank kommt. */
    public enum Route {
        /** Über die offene Verbindung: die Datei als BLOB, {@code SDO_GEOR.importFrom}. */
        SESSION("Über die Sitzung"),
        /** GDAL schreibt mit seinem GeoRaster-Treiber über eine eigene Verbindung. */
        GDAL("Über den GDAL-Treiber");

        private final String title;

        Route(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /** Verfahren beim Verkleinern (Pyramiden) und Umrechnen. */
    public enum Resampling {
        NN("Nächster Nachbar", "near"),
        BILINEAR("Bilinear", "bilinear"),
        CUBIC("Kubisch", "cubic"),
        AVERAGE4("Mittel aus 4", "average");

        private final String title;
        private final String gdalName;

        Resampling(String title, String gdalName) {
            this.title = title;
            this.gdalName = gdalName;
        }

        /** Der Name des Verfahrens bei {@code gdalwarp}. */
        public String gdalName() { return gdalName; }

        @Override
        public String toString() {
            return title;
        }
    }

    private Route route = Route.SESSION;
    private String name = "";
    private int srid;
    private int blockSize = 512;
    private boolean deflate;
    private boolean pyramid;
    private Resampling resampling = Resampling.BILINEAR;
    private boolean spatialExtent = true;
    private boolean normalize;
    private int targetEpsg;
    private String gdalDatabase = "";

    public Route getRoute() { return route; }
    public RasterRequest route(Route r) { route = r == null ? Route.SESSION : r; return this; }

    /** Name des Rasters in der Tabelle; leer: keiner. */
    public String getName() { return name; }
    public RasterRequest name(String n) { name = n == null ? "" : n.trim(); return this; }

    /** SRID in der Datenbank; 0: keine Georeferenz setzen. */
    public int getSrid() { return srid; }
    public RasterRequest srid(int s) { srid = Math.max(0, s); return this; }

    /** Kantenlänge der Blöcke in Zellen, vorbelegt mit 512 (die Empfehlung von Oracle); 0: Vorgabe der Datenbank. */
    public int getBlockSize() { return blockSize; }
    public RasterRequest blockSize(int b) { blockSize = Math.max(0, b); return this; }

    public boolean isDeflate() { return deflate; }
    public RasterRequest deflate(boolean d) { deflate = d; return this; }

    public boolean isPyramid() { return pyramid; }
    public RasterRequest pyramid(boolean p) { pyramid = p; return this; }

    public Resampling getResampling() { return resampling; }
    public RasterRequest resampling(Resampling r) { resampling = r == null ? Resampling.BILINEAR : r; return this; }

    /** Die Ausdehnung als Geometrie am Raster eintragen. */
    public boolean isSpatialExtent() { return spatialExtent; }
    public RasterRequest spatialExtent(boolean s) { spatialExtent = s; return this; }

    /** Vorstufe: die Datei vorher mit GDAL in ein schlichtes GeoTIFF wandeln. */
    public boolean isNormalize() { return normalize; }
    public RasterRequest normalize(boolean n) { normalize = n; return this; }

    /** Vorstufe: in dieses Koordinatensystem umrechnen (EPSG-Nummer); 0: nicht umrechnen. */
    public int getTargetEpsg() { return targetEpsg; }
    public RasterRequest targetEpsg(int e) { targetEpsg = Math.max(0, e); return this; }

    /** Wie GDAL die Datenbank anspricht: {@code rechner:port/dienst} oder ein Alias aus tnsnames.ora. */
    public String getGdalDatabase() { return gdalDatabase; }
    public RasterRequest gdalDatabase(String d) { gdalDatabase = d == null ? "" : d.trim(); return this; }

    /** Zahl aus einem Formularfeld; leer oder unlesbar ergibt 0. */
    public static int number(String text) {
        try {
            return Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
