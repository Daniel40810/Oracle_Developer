package com.dan.oradev.spatial;

import com.dan.oradev.geo.Geometry;

/** Die Angaben für einen Werkzeuglauf, so wie das Formular sie liefert. */
public final class SpatialRequest {

    private SpatialSource source;
    private String tolerance = "0.05";
    private String distance = "";
    private String count = "5";
    private String targetSrid = "";
    private Geometry reference;
    private double[] window;
    private int windowSrid;
    private boolean useIndex;

    public SpatialSource getSource() { return source; }
    public SpatialRequest source(SpatialSource s) { this.source = s; return this; }

    public String getTolerance() { return tolerance; }
    public SpatialRequest tolerance(String t) { this.tolerance = t; return this; }

    public String getDistance() { return distance; }
    public SpatialRequest distance(String d) { this.distance = d; return this; }

    public String getCount() { return count; }
    public SpatialRequest count(String c) { this.count = c; return this; }

    public String getTargetSrid() { return targetSrid; }
    public SpatialRequest targetSrid(String s) { this.targetSrid = s; return this; }

    /** Bezugsgeometrie (gewählte Geometrie der Karte oder ein Punkt). */
    public Geometry getReference() { return reference; }
    public SpatialRequest reference(Geometry g) { this.reference = g; return this; }

    /** Kartenausschnitt als minX, minY, maxX, maxY in den Koordinaten der Daten. */
    public double[] getWindow() { return window; }
    public int getWindowSrid() { return windowSrid; }

    public SpatialRequest window(double[] w, int srid) {
        this.window = w;
        this.windowSrid = srid;
        return this;
    }

    /** {@code true}: Operatoren mit Spatial-Index statt der Funktionen ohne Index. */
    public boolean isUseIndex() { return useIndex; }
    public SpatialRequest useIndex(boolean b) { this.useIndex = b; return this; }
}
