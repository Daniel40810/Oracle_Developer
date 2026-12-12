package com.dan.oradev.vector;

import com.dan.oradev.geo.Geometry;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Schreibt Objekte als GeoJSON, ein Objekt je Zeile, so wie GDAL es tut.
 * Das Koordinatensystem steht im Kopf; es ist erst mit der ersten Geometrie
 * bekannt, deshalb wartet der Kopf so lange (höchstens {@value #HOLD} Objekte).
 */
final class GeoJsonWriter implements FeatureSink {

    /** So viele Objekte ohne Geometrie hält der Schreiber zurück, bevor er den Kopf ohne Koordinatensystem schreibt. */
    static final int HOLD = 5000;

    private final File file;
    private final String name;
    private Writer out;
    private List<String> names = new ArrayList<String>();
    private List<String> held = new ArrayList<String>();
    private boolean headWritten;
    private boolean crsWritten;
    private int epsg;
    private long count;

    GeoJsonWriter(File file, String name) {
        this.file = file;
        this.name = name;
    }

    @Override
    public void begin(List<String> fieldNames) throws IOException {
        names = new ArrayList<String>(fieldNames);
        out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8), 1 << 16);
    }

    @Override
    public void feature(List<Object> values, Geometry geometry, int geometryEpsg) throws IOException {
        if (epsg == 0 && geometryEpsg > 0) {
            epsg = geometryEpsg;
        }
        StringBuilder sb = new StringBuilder(160);
        sb.append("{ \"type\": \"Feature\", \"properties\": { ");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            string(sb, names.get(i));
            sb.append(": ");
            value(sb, i < values.size() ? values.get(i) : null);
        }
        sb.append(" }, \"geometry\": ");
        geometry(sb, geometry);
        sb.append(" }");
        if (!headWritten && epsg == 0 && held.size() < HOLD) {
            held.add(sb.toString());
            return;
        }
        head();
        line(sb.toString());
    }

    private void head() throws IOException {
        if (headWritten) {
            return;
        }
        headWritten = true;
        out.write("{\n\"type\": \"FeatureCollection\",\n\"name\": ");
        StringBuilder sb = new StringBuilder();
        string(sb, name);
        out.write(sb.toString());
        out.write(",\n");
        if (epsg > 0) {
            out.write(crs(epsg));
            out.write(",\n");
            crsWritten = true;
        }
        out.write("\"features\": [\n");
        for (String h : held) {
            line(h);
        }
        held = new ArrayList<String>();
    }

    private void line(String feature) throws IOException {
        if (count++ > 0) {
            out.write(",\n");
        }
        out.write(feature);
    }

    @Override
    public void finish() throws IOException {
        head();
        out.write("\n]");
        if (epsg > 0 && !crsWritten) {
            // die erste Geometrie kam erst nach dem Kopf: Das Koordinatensystem steht dann hinter den Objekten
            out.write(",\n");
            out.write(crs(epsg));
        }
        out.write("\n}\n");
        out.flush();
    }

    @Override
    public void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignore) {
                // die Datei wird ohnehin verworfen oder ist fertig
            }
            out = null;
        }
    }

    /** WGS 84 nennt GeoJSON „CRS84" (Länge vor Breite), alle anderen Systeme bei ihrer EPSG-Nummer. */
    static String crs(int epsg) {
        return "\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \""
                + (epsg == 4326 ? "urn:ogc:def:crs:OGC:1.3:CRS84" : "urn:ogc:def:crs:EPSG::" + epsg) + "\" } }";
    }

    // ------------------------------------------------------------------ Werte

    static void value(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof BigDecimal) {
            sb.append(((BigDecimal) v).toPlainString());
        } else if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            sb.append(Double.isNaN(d) || Double.isInfinite(d) ? "null" : Geometry.number(d));
        } else if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
        } else {
            string(sb, String.valueOf(v));
        }
    }

    static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------ Geometrie

    /**
     * Der GeoJSON-Typ, als der eine Geometrie geschrieben wird; {@code null} für eine leere.
     * Mehrfachformen bleiben Mehrfachformen, auch mit nur einem Teil.
     */
    static String typeOf(Geometry g) {
        if (g == null || g.isEmpty()) {
            return null;
        }
        int points = 0;
        int lines = 0;
        int polygons = 0;
        for (Geometry.Part p : g.getParts()) {
            if (p.getType() == Geometry.Part.Type.POINT) {
                points += p.getPointCount();
            } else if (p.getType() == Geometry.Part.Type.LINE) {
                lines++;
            } else if (!p.isHole() || polygons == 0) {
                polygons++;
            }
        }
        int sorts = (points > 0 ? 1 : 0) + (lines > 0 ? 1 : 0) + (polygons > 0 ? 1 : 0);
        if (sorts > 1) {
            return "GeometryCollection";
        }
        int t = g.getGtype() % 10;
        if (points > 0) {
            return points == 1 && t != 5 ? "Point" : "MultiPoint";
        }
        if (lines > 0) {
            return lines == 1 && t != 6 ? "LineString" : "MultiLineString";
        }
        return polygons == 1 && t != 7 ? "Polygon" : "MultiPolygon";
    }

    static void geometry(StringBuilder sb, Geometry g) {
        String type = typeOf(g);
        if (type == null) {
            sb.append("null");
            return;
        }
        boolean z = g.hasZ();
        if (!"GeometryCollection".equals(type)) {
            sb.append("{ \"type\": \"").append(type).append("\", \"coordinates\": ");
            coordinates(sb, g, type, z);
            sb.append(" }");
            return;
        }
        // gemischt: je Sorte ein Mitglied der Sammlung
        sb.append("{ \"type\": \"GeometryCollection\", \"geometries\": [ ");
        boolean first = true;
        for (Geometry.Part.Type sort : Geometry.Part.Type.values()) {
            List<Geometry.Part> own = new ArrayList<Geometry.Part>();
            for (Geometry.Part p : g.getParts()) {
                if (p.getType() == sort) {
                    own.add(p);
                }
            }
            if (own.isEmpty()) {
                continue;
            }
            Geometry part = new Geometry(2000, g.getSrid(), own);
            String t = typeOf(part);
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append("{ \"type\": \"").append(t).append("\", \"coordinates\": ");
            coordinates(sb, part, t, z);
            sb.append(" }");
        }
        sb.append(" ] }");
    }

    private static void coordinates(StringBuilder sb, Geometry g, String type, boolean z) {
        List<Geometry.Part> parts = g.getParts();
        if ("Point".equals(type)) {
            Geometry.Part p = parts.get(0);
            tuple(sb, p, 0, z);
        } else if ("MultiPoint".equals(type)) {
            sb.append("[ ");
            boolean first = true;
            for (Geometry.Part p : parts) {
                for (int i = 0; i < p.getPointCount(); i++) {
                    if (!first) {
                        sb.append(", ");
                    }
                    first = false;
                    tuple(sb, p, i, z);
                }
            }
            sb.append(" ]");
        } else if ("LineString".equals(type)) {
            path(sb, parts.get(0), z);
        } else if ("MultiLineString".equals(type)) {
            sb.append("[ ");
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                path(sb, parts.get(i), z);
            }
            sb.append(" ]");
        } else {
            boolean multi = "MultiPolygon".equals(type);
            if (multi) {
                sb.append("[ ");
            }
            boolean open = false;
            for (Geometry.Part p : parts) {
                if (!p.isHole() || !open) {
                    if (open) {
                        sb.append(" ], ");
                    }
                    sb.append("[ ");
                    open = true;
                } else {
                    sb.append(", ");
                }
                path(sb, p, z);
            }
            if (open) {
                sb.append(" ]");
            }
            if (multi) {
                sb.append(" ]");
            }
        }
    }

    private static void path(StringBuilder sb, Geometry.Part p, boolean z) {
        sb.append("[ ");
        for (int i = 0; i < p.getPointCount(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            tuple(sb, p, i, z);
        }
        sb.append(" ]");
    }

    private static void tuple(StringBuilder sb, Geometry.Part p, int i, boolean z) {
        double[] xy = p.getXy();
        sb.append("[ ").append(Geometry.number(xy[2 * i])).append(", ").append(Geometry.number(xy[2 * i + 1]));
        if (z) {
            double h = p.getZ() == null ? 0 : p.getZ()[i];
            sb.append(", ").append(Double.isNaN(h) ? "0" : Geometry.number(h));
        }
        sb.append(" ]");
    }
}
