package com.dan.oradev.vector;

import com.dan.oradev.geo.Geometry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Eine Geometrie aus GeoJSON, so zerlegt, wie Oracle sie haben will:
 * Geometrietyp, Elementbeschreibung und Koordinatenliste eines
 * {@code SDO_GEOMETRY}. Ringe werden dabei geschlossen und gedreht, wo nötig:
 * Oracle verlangt den äußeren Ring gegen den Uhrzeigersinn und Löcher im
 * Uhrzeigersinn; GeoJSON-Dateien halten sich oft nicht daran.
 */
public final class GeoShape {

    private final int dim;
    private final int kind;
    private final int[] elemInfo;
    private final double[] ordinates;
    private final List<Geometry.Part> parts;
    private final int repaired;
    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;

    private GeoShape(int dim, int kind, int[] elemInfo, double[] ordinates, List<Geometry.Part> parts, int repaired) {
        this.dim = dim;
        this.kind = kind;
        this.elemInfo = elemInfo;
        this.ordinates = ordinates;
        this.parts = parts;
        this.repaired = repaired;
        for (int i = 0; i + 1 < ordinates.length; i += dim) {
            minX = Math.min(minX, ordinates[i]);
            maxX = Math.max(maxX, ordinates[i]);
            minY = Math.min(minY, ordinates[i + 1]);
            maxY = Math.max(maxY, ordinates[i + 1]);
        }
    }

    /** 2 oder 3: mit Höhe, wenn eine Koordinate der Geometrie eine trägt. */
    public int getDim() { return dim; }
    /** Letzte Ziffer des SDO_GTYPE: 1 Punkt, 2 Linie, 3 Fläche, 4 Sammlung, 5 bis 7 die Mehrfachformen. */
    public int getKind() { return kind; }
    public int getGtype() { return dim * 1000 + kind; }
    /** {@code true}: ein einzelner Punkt; er steht in SDO_POINT, ohne Elementbeschreibung. */
    public boolean isPoint() { return kind == 1; }
    /** Die Tripel des SDO_ELEM_INFO; {@code null} beim einzelnen Punkt. */
    public int[] getElemInfo() { return elemInfo == null ? null : elemInfo.clone(); }
    /** Die Koordinaten hintereinander, je Punkt {@link #getDim()} Werte. */
    public double[] getOrdinates() { return ordinates.clone(); }
    public int getPointCount() { return ordinates.length / dim; }
    /** Wie viele Ringe geschlossen oder gedreht werden mussten. */
    public int getRepaired() { return repaired; }
    public double getMinX() { return minX; }
    public double getMinY() { return minY; }
    public double getMaxX() { return maxX; }
    public double getMaxY() { return maxY; }

    /** Die Geometrie, wie Karte und Grid sie zeigen (ohne Höhe). */
    public Geometry toGeometry(int srid) {
        return new Geometry(dim * 1000 + kind, srid, parts);
    }

    /** Der Name des Typs in Worten, etwa „Fläche" oder „Mehrfachlinie". */
    public String kindName() {
        return kindName(kind);
    }

    static String kindName(int kind) {
        switch (kind) {
            case 1: return "Punkt";
            case 2: return "Linie";
            case 3: return "Fläche";
            case 5: return "Mehrfachpunkt";
            case 6: return "Mehrfachlinie";
            case 7: return "Mehrfachfläche";
            default: return "Sammlung";
        }
    }

    // ------------------------------------------------------------------ Lesen

    /** Sammelt Elemente und Koordinaten, während die Geometrie gelesen wird. */
    private static final class Builder {
        final int dim;
        int[] info = new int[12];
        int infoCount;
        double[] ord = new double[64];
        int ordCount;
        final List<Geometry.Part> parts = new ArrayList<Geometry.Part>();
        int repaired;
        int points;
        int lines;
        int polygons;

        Builder(int dim) {
            this.dim = dim;
        }

        void element(int etype, int interpretation) {
            if (infoCount + 3 > info.length) {
                info = Arrays.copyOf(info, info.length * 2);
            }
            info[infoCount++] = ordCount + 1;
            info[infoCount++] = etype;
            info[infoCount++] = interpretation;
        }

        void put(double[] xyz) {
            if (ordCount + xyz.length > ord.length) {
                ord = Arrays.copyOf(ord, Math.max(ord.length * 2, ordCount + xyz.length));
            }
            System.arraycopy(xyz, 0, ord, ordCount, xyz.length);
            ordCount += xyz.length;
        }

        /** Die Höhen der Punkte oder {@code null}, wenn zweidimensional gelesen wird. */
        double[] heights(double[] xyz) {
            if (dim == 2) {
                return null;
            }
            double[] z = new double[xyz.length / 3];
            for (int i = 0; i < z.length; i++) {
                z[i] = xyz[3 * i + 2];
            }
            return z;
        }

        double[] flat(double[] xyz) {
            if (dim == 2) {
                return xyz;
            }
            double[] xy = new double[xyz.length / 3 * 2];
            for (int i = 0, k = 0; i < xyz.length; i += 3) {
                xy[k++] = xyz[i];
                xy[k++] = xyz[i + 1];
            }
            return xy;
        }
    }

    /**
     * Liest eine GeoJSON-Geometrie.
     *
     * @param geometry das Objekt mit {@code type} und {@code coordinates}; {@code null} ergibt {@code null}
     * @param dropZ    Höhen weglassen
     * @return die Geometrie oder {@code null}, wenn sie leer ist
     * @throws IllegalArgumentException bei unbekanntem Typ oder kaputten Koordinaten
     */
    public static GeoShape of(Object geometry, boolean dropZ) {
        if (!(geometry instanceof Map)) {
            return null;
        }
        int dim = !dropZ && hasZ(geometry) ? 3 : 2;
        Builder b = new Builder(dim);
        add(b, (Map<?, ?>) geometry, 0);
        if (b.ordCount == 0) {
            return null;
        }
        String type = String.valueOf(((Map<?, ?>) geometry).get("type"));
        int kind;
        if ("GeometryCollection".equals(type)) {
            // eine Sammlung aus lauter gleichen Teilen ist für Oracle die Mehrfachform
            int sorts = (b.points > 0 ? 1 : 0) + (b.lines > 0 ? 1 : 0) + (b.polygons > 0 ? 1 : 0);
            kind = sorts > 1 ? 4 : b.polygons > 0 ? (b.polygons > 1 ? 7 : 3) : b.lines > 0 ? (b.lines > 1 ? 6 : 2)
                    : b.points > 1 ? 5 : 1;
        } else if ("Point".equals(type)) {
            kind = 1;
        } else if ("MultiPoint".equals(type)) {
            kind = 5;
        } else if ("LineString".equals(type)) {
            kind = 2;
        } else if ("MultiLineString".equals(type)) {
            kind = 6;
        } else if ("Polygon".equals(type)) {
            kind = 3;
        } else {
            kind = 7;
        }
        int[] info = kind == 1 ? null : Arrays.copyOf(b.info, b.infoCount);
        return new GeoShape(dim, kind, info, Arrays.copyOf(b.ord, b.ordCount), b.parts, b.repaired);
    }

    private static void add(Builder b, Map<?, ?> g, int depth) {
        String type = String.valueOf(g.get("type"));
        Object c = g.get("coordinates");
        if ("GeometryCollection".equals(type)) {
            if (depth > 8) {
                throw new IllegalArgumentException("Sammlung zu tief geschachtelt");
            }
            for (Object child : list(g.get("geometries"))) {
                if (child instanceof Map) {
                    add(b, (Map<?, ?>) child, depth + 1);
                }
            }
        } else if ("Point".equals(type)) {
            if (!list(c).isEmpty()) {
                points(b, java.util.Collections.singletonList(c));
            }
        } else if ("MultiPoint".equals(type)) {
            points(b, list(c));
        } else if ("LineString".equals(type)) {
            line(b, list(c));
        } else if ("MultiLineString".equals(type)) {
            for (Object l : list(c)) {
                line(b, list(l));
            }
        } else if ("Polygon".equals(type)) {
            polygon(b, list(c));
        } else if ("MultiPolygon".equals(type)) {
            for (Object p : list(c)) {
                polygon(b, list(p));
            }
        } else {
            throw new IllegalArgumentException("Unbekannter Geometrietyp: " + type);
        }
    }

    private static void points(Builder b, List<?> positions) {
        if (positions.isEmpty()) {
            return;
        }
        double[] xyz = coords(positions, b.dim);
        b.element(1, positions.size());
        b.put(xyz);
        b.parts.add(new Geometry.Part(Geometry.Part.Type.POINT, b.flat(xyz), b.heights(xyz), false));
        b.points += positions.size();
    }

    private static void line(Builder b, List<?> positions) {
        if (positions.size() < 2) {
            return;
        }
        double[] xyz = coords(positions, b.dim);
        b.element(2, 1);
        b.put(xyz);
        b.parts.add(new Geometry.Part(Geometry.Part.Type.LINE, b.flat(xyz), b.heights(xyz), false));
        b.lines++;
    }

    private static void polygon(Builder b, List<?> rings) {
        boolean outer = true;
        for (Object r : rings) {
            List<?> positions = list(r);
            if (positions.size() < 3) {
                if (outer) {
                    return;
                }
                continue;
            }
            double[] xyz = coords(positions, b.dim);
            int n = xyz.length / b.dim;
            boolean closed = true;
            for (int k = 0; k < b.dim; k++) {
                closed &= xyz[k] == xyz[(n - 1) * b.dim + k];
            }
            if (!closed) {
                xyz = Arrays.copyOf(xyz, xyz.length + b.dim);
                System.arraycopy(xyz, 0, xyz, n * b.dim, b.dim);
                n++;
                b.repaired++;
            }
            double area = 0;
            for (int i = 0; i + 1 < n; i++) {
                area += xyz[i * b.dim] * xyz[(i + 1) * b.dim + 1] - xyz[(i + 1) * b.dim] * xyz[i * b.dim + 1];
            }
            // außen gegen den Uhrzeigersinn (Fläche positiv), Löcher im Uhrzeigersinn
            if (outer ? area < 0 : area > 0) {
                double[] turned = new double[xyz.length];
                for (int i = 0; i < n; i++) {
                    System.arraycopy(xyz, i * b.dim, turned, (n - 1 - i) * b.dim, b.dim);
                }
                xyz = turned;
                b.repaired++;
            }
            b.element(outer ? 1003 : 2003, 1);
            b.put(xyz);
            b.parts.add(new Geometry.Part(Geometry.Part.Type.RING, b.flat(xyz), b.heights(xyz), !outer));
            if (outer) {
                b.polygons++;
            }
            outer = false;
        }
    }

    private static double[] coords(List<?> positions, int dim) {
        double[] out = new double[positions.size() * dim];
        int k = 0;
        for (Object p : positions) {
            List<?> v = list(p);
            if (v.size() < 2 || !(v.get(0) instanceof Number) || !(v.get(1) instanceof Number)) {
                throw new IllegalArgumentException("Koordinate ohne zwei Zahlen: " + p);
            }
            out[k++] = ((Number) v.get(0)).doubleValue();
            out[k++] = ((Number) v.get(1)).doubleValue();
            if (dim == 3) {
                out[k++] = v.size() > 2 && v.get(2) instanceof Number ? ((Number) v.get(2)).doubleValue() : 0;
            }
        }
        return out;
    }

    private static List<?> list(Object o) {
        return o instanceof List ? (List<?>) o : java.util.Collections.emptyList();
    }

    /** {@code true}, wenn irgendwo in der Geometrie eine Koordinate drei Werte hat. */
    private static boolean hasZ(Object o) {
        if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            return hasZ(m.get("coordinates")) || hasZ(m.get("geometries"));
        }
        if (o instanceof List) {
            List<?> l = (List<?>) o;
            if (!l.isEmpty() && l.get(0) instanceof Number) {
                return l.size() > 2;
            }
            for (Object child : l) {
                if (hasZ(child)) {
                    return true;
                }
            }
        }
        return false;
    }
}
