package com.dan.oradev.vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Eine Ebene einer Vektordatei: was GDAL oder das eigene Lesen über sie weiß. */
public final class VectorLayer {

    private final String name;
    private final String geometryType;
    private final long featureCount;
    private final double[] extent;
    private final int epsg;
    private final String srsName;
    private final boolean z;
    private final List<VectorField> fields;

    /**
     * @param featureCount Zahl der Objekte; -1: unbekannt
     * @param extent       minX, minY, maxX, maxY oder {@code null}
     * @param epsg         EPSG-Nummer des Koordinatensystems; 0: unbekannt
     */
    public VectorLayer(String name, String geometryType, long featureCount, double[] extent, int epsg, String srsName, boolean z,
                       List<VectorField> fields) {
        this.name = name == null ? "" : name;
        this.geometryType = geometryType == null || geometryType.isEmpty() ? "unbekannt" : geometryType;
        this.featureCount = featureCount;
        this.extent = extent != null && extent.length >= 4 ? extent.clone() : null;
        this.epsg = Math.max(0, epsg);
        this.srsName = srsName == null ? "" : srsName;
        this.z = z;
        this.fields = Collections.unmodifiableList(new ArrayList<VectorField>(fields));
        VectorTarget.distinct(this.fields);
    }

    public String getName() { return name; }
    /** Der Geometrietyp, wie die Quelle ihn nennt, etwa „MultiPolygon". */
    public String getGeometryType() { return geometryType; }
    public long getFeatureCount() { return featureCount; }
    public double[] getExtent() { return extent == null ? null : extent.clone(); }
    public int getEpsg() { return epsg; }
    public String getSrsName() { return srsName; }
    /** {@code true}, wenn die Ebene Höhen trägt. */
    public boolean hasZ() { return z; }
    public List<VectorField> getFields() { return fields; }

    /** Eine Zeile zum Lesen, etwa „orte · Punkt · 1 204 Objekte · 5 Felder · EPSG:25832". */
    public String summary() {
        StringBuilder sb = new StringBuilder(name.isEmpty() ? "Ebene" : name);
        sb.append(" · ").append(geometryType);
        if (featureCount >= 0) {
            sb.append(" · ").append(featureCount).append(featureCount == 1 ? " Objekt" : " Objekte");
        }
        sb.append(" · ").append(fields.size()).append(fields.size() == 1 ? " Feld" : " Felder");
        sb.append(epsg > 0 ? " · EPSG:" + epsg : " · ohne Koordinatensystem");
        if (z) {
            sb.append(" · mit Höhe");
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return name.isEmpty() ? "(Ebene)" : name + (featureCount >= 0 ? " · " + featureCount : "");
    }
}
