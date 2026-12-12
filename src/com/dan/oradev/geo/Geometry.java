package com.dan.oradev.geo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Eine gelesene SDO_GEOMETRY, zerlegt in Punkte, Linien und Ringe. Bögen,
 * Kreise und Rechtecke sind bereits in Stützpunkte aufgelöst; von mehr als
 * zwei Dimensionen bleiben X und Y.
 */
public final class Geometry {

    /** Grobe Art einer Geometrie, wie die Karte sie braucht. */
    public enum Kind { POINT, LINE, POLYGON, MIXED }

    /** Ein Teil: ein oder mehrere Punkte, ein Linienzug oder ein Ring. */
    public static final class Part {

        /** Art des Teils. */
        public enum Type { POINT, LINE, RING }

        private final Type type;
        private final double[] xy;
        private final double[] z;
        private final boolean hole;

        public Part(Type type, double[] xy, boolean hole) {
            this(type, xy, null, hole);
        }

        /**
         * @param z Höhen, eine je Punkt, oder {@code null}, wenn der Teil keine trägt
         */
        public Part(Type type, double[] xy, double[] z, boolean hole) {
            this.type = type;
            this.xy = xy;
            this.z = z != null && z.length == xy.length / 2 ? z : null;
            this.hole = hole;
        }

        public Type getType() { return type; }

        /** Koordinaten als x, y, x, y … */
        public double[] getXy() { return xy; }

        /** Höhen, eine je Punkt, oder {@code null}. Die Karte braucht sie nicht; der Export schreibt sie mit. */
        public double[] getZ() { return z; }

        /** {@code true} bei einem Innenring (Loch). */
        public boolean isHole() { return hole; }

        public int getPointCount() { return xy.length / 2; }
    }

    private final int gtype;
    private final int srid;
    private final List<Part> parts;
    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;
    private int pointCount;

    /**
     * @param gtype SDO_GTYPE, etwa 2003
     * @param srid  SDO_SRID oder 0, wenn die Geometrie keins trägt
     */
    public Geometry(int gtype, int srid, List<Part> parts) {
        this.gtype = gtype;
        this.srid = srid;
        this.parts = Collections.unmodifiableList(new ArrayList<Part>(parts));
        for (Part p : this.parts) {
            double[] c = p.getXy();
            for (int i = 0; i + 1 < c.length; i += 2) {
                minX = Math.min(minX, c[i]);
                maxX = Math.max(maxX, c[i]);
                minY = Math.min(minY, c[i + 1]);
                maxY = Math.max(maxY, c[i + 1]);
            }
            pointCount += p.getPointCount();
        }
    }

    public int getGtype() { return gtype; }
    public int getSrid() { return srid; }
    public List<Part> getParts() { return parts; }
    public int getPointCount() { return pointCount; }
    public boolean isEmpty() { return pointCount == 0; }

    /** {@code true}, wenn jeder Teil Höhen trägt. */
    public boolean hasZ() {
        if (parts.isEmpty()) {
            return false;
        }
        for (Part p : parts) {
            if (p.getZ() == null) {
                return false;
            }
        }
        return true;
    }
    public double getMinX() { return minX; }
    public double getMinY() { return minY; }
    public double getMaxX() { return maxX; }
    public double getMaxY() { return maxY; }

    public Kind getKind() {
        Part.Type first = null;
        for (Part p : parts) {
            if (first == null) {
                first = p.getType();
            } else if (first != p.getType()) {
                return Kind.MIXED;
            }
        }
        if (first == Part.Type.LINE) {
            return Kind.LINE;
        }
        return first == Part.Type.RING ? Kind.POLYGON : Kind.POINT;
    }

    private int count(Part.Type type, boolean outerOnly) {
        int n = 0;
        for (Part p : parts) {
            if (p.getType() == type && !(outerOnly && p.isHole())) {
                n++;
            }
        }
        return n;
    }

    /** Kurzbeschreibung für das Grid, etwa „Polygon · 2 Ringe · 57 Punkte · SRID 8307". */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        if (isEmpty()) {
            sb.append("Leere Geometrie");
        } else {
            switch (getKind()) {
                case POINT:
                    if (pointCount == 1) {
                        double[] c = parts.get(0).getXy();
                        sb.append("Punkt (").append(num(c[0])).append(", ").append(num(c[1])).append(')');
                    } else {
                        sb.append("Multipunkt · ").append(pointCount).append(" Punkte");
                    }
                    break;
                case LINE:
                    if (parts.size() == 1) {
                        sb.append("Linie · ").append(pointCount).append(" Punkte");
                    } else {
                        sb.append("Multilinie · ").append(parts.size()).append(" Teile · ").append(pointCount)
                                .append(" Punkte");
                    }
                    break;
                case POLYGON: {
                    int outer = count(Part.Type.RING, true);
                    if (outer <= 1) {
                        sb.append("Polygon · ");
                        if (parts.size() > 1) {
                            sb.append(parts.size()).append(" Ringe · ");
                        }
                    } else {
                        sb.append("Multipolygon · ").append(outer).append(" Flächen · ");
                    }
                    sb.append(pointCount).append(" Punkte");
                    break;
                }
                default:
                    sb.append("Sammlung · ").append(parts.size()).append(" Teile · ").append(pointCount).append(" Punkte");
                    break;
            }
        }
        if (srid != 0) {
            sb.append(" · SRID ").append(srid);
        }
        return sb.toString();
    }

    /** Zahl mit höchstens sechs Nachkommastellen, ohne angehängte Nullen. */
    static String num(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return String.valueOf(d);
        }
        String s = String.format(Locale.ROOT, "%.6f", d);
        s = s.indexOf('.') >= 0 ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s.equals("-0") ? "0" : s;
    }

    /** Zahl in voller Genauigkeit, ohne Exponent und ohne angehängte Nullen (für SQL und WKT). */
    public static String number(double d) {
        return exact(d);
    }

    /**
     * Die Geometrie als SDO_GEOMETRY-Ausdruck für SQL. Aufgelöste Bögen bleiben
     * Stützpunkte; die Reihenfolge der Ringe ist die gelesene.
     */
    public String toSdoLiteral() {
        if (isEmpty()) {
            return "NULL";
        }
        String s = srid == 0 ? "NULL" : String.valueOf(srid);
        if (pointCount == 1 && getKind() == Kind.POINT) {
            double[] c = parts.get(0).getXy();
            return "SDO_GEOMETRY(2001, " + s + ", SDO_POINT_TYPE(" + exact(c[0]) + ", " + exact(c[1]) + ", NULL), NULL, NULL)";
        }
        StringBuilder info = new StringBuilder();
        StringBuilder ord = new StringBuilder();
        int offset = 1;
        for (Part p : parts) {
            double[] c = p.getXy();
            if (info.length() > 0) {
                info.append(", ");
            }
            info.append(offset).append(", ");
            if (p.getType() == Part.Type.POINT) {
                info.append("1, ").append(p.getPointCount());
            } else if (p.getType() == Part.Type.LINE) {
                info.append("2, 1");
            } else {
                info.append(p.isHole() ? "2003, 1" : "1003, 1");
            }
            for (double v : c) {
                if (ord.length() > 0) {
                    ord.append(", ");
                }
                ord.append(exact(v));
            }
            offset += c.length;
        }
        int gtype;
        switch (getKind()) {
            case POINT:
                gtype = 2005;
                break;
            case LINE:
                gtype = parts.size() == 1 ? 2002 : 2006;
                break;
            case POLYGON:
                gtype = count(Part.Type.RING, true) <= 1 ? 2003 : 2007;
                break;
            default:
                gtype = 2004;
                break;
        }
        return "SDO_GEOMETRY(" + gtype + ", " + s + ", NULL, SDO_ELEM_INFO_ARRAY(" + info + "), SDO_ORDINATE_ARRAY(" + ord + "))";
    }

    private static String exact(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return String.valueOf(d);
        }
        return new BigDecimal(Double.toString(d)).stripTrailingZeros().toPlainString();
    }

    private static void coords(StringBuilder sb, double[] c, double[] z) {
        sb.append('(');
        for (int i = 0; i + 1 < c.length; i += 2) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(exact(c[i])).append(' ').append(exact(c[i + 1]));
            if (z != null) {
                sb.append(' ').append(exact(z[i / 2]));
            }
        }
        sb.append(')');
    }

    /** Die Geometrie als WKT (zweidimensional), für Export und Zwischenablage. */
    public String toWkt() {
        return toWkt(false);
    }

    /**
     * Die Geometrie als WKT.
     *
     * @param withZ mit Höhen, wenn die Geometrie welche trägt (POINT Z, LINESTRING Z …)
     */
    public String toWkt(boolean withZ) {
        if (isEmpty()) {
            return "GEOMETRYCOLLECTION EMPTY";
        }
        final boolean three = withZ && hasZ();
        final String tag = three ? "Z " : "";
        List<String> points = new ArrayList<String>();
        List<String> lines = new ArrayList<String>();
        List<String> polygons = new ArrayList<String>();
        StringBuilder poly = null;
        for (Part p : parts) {
            double[] c = p.getXy();
            if (p.getType() == Part.Type.RING) {
                if (poly == null || !p.isHole()) {
                    if (poly != null) {
                        polygons.add(poly.append(')').toString());
                    }
                    poly = new StringBuilder("(");
                } else {
                    poly.append(", ");
                }
                coords(poly, c, three ? p.getZ() : null);
                continue;
            }
            if (p.getType() == Part.Type.LINE) {
                StringBuilder sb = new StringBuilder();
                coords(sb, c, three ? p.getZ() : null);
                lines.add(sb.toString());
            } else {
                for (int i = 0; i + 1 < c.length; i += 2) {
                    points.add("(" + exact(c[i]) + " " + exact(c[i + 1]) + (three ? " " + exact(p.getZ()[i / 2]) : "") + ")");
                }
            }
        }
        if (poly != null) {
            polygons.add(poly.append(')').toString());
        }
        List<String> all = new ArrayList<String>();
        if (!points.isEmpty()) {
            all.add(points.size() == 1 ? "POINT " + tag + points.get(0) : "MULTIPOINT " + tag + "(" + String.join(", ", points) + ")");
        }
        if (!lines.isEmpty()) {
            all.add(lines.size() == 1 ? "LINESTRING " + tag + lines.get(0) : "MULTILINESTRING " + tag + "(" + String.join(", ", lines) + ")");
        }
        if (!polygons.isEmpty()) {
            all.add(polygons.size() == 1 ? "POLYGON " + tag + polygons.get(0)
                    : "MULTIPOLYGON " + tag + "(" + String.join(", ", polygons) + ")");
        }
        return all.size() == 1 ? all.get(0) : "GEOMETRYCOLLECTION " + tag + "(" + String.join(", ", all) + ")";
    }

    @Override
    public String toString() {
        return describe();
    }
}
