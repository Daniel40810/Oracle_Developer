package com.dan.oradev.geo;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;

/**
 * Liest eine SDO_GEOMETRY, wie JDBC sie als {@link Struct} liefert
 * (SDO_GTYPE, SDO_SRID, SDO_POINT, SDO_ELEM_INFO, SDO_ORDINATES), ohne die
 * Oracle-Spatial-Bibliotheken. Bögen und Kreise werden in Stützpunkte
 * aufgelöst, Rechtecke in ihre vier Ecken.
 */
public final class SdoDecoder {

    /** Winkel je Stützpunkt beim Auflösen von Bögen (5 Grad). */
    private static final double ARC_STEP = Math.PI / 36;

    private SdoDecoder() { }

    /** {@code true}, wenn der Typname einer Ergebnisspalte eine SDO_GEOMETRY bezeichnet. */
    public static boolean isGeometryType(String typeName) {
        return typeName != null && typeName.toUpperCase(java.util.Locale.ROOT).endsWith("SDO_GEOMETRY");
    }

    /**
     * @param value der Spaltenwert aus {@code ResultSet.getObject}
     * @return die Geometrie oder {@code null}, wenn der Wert keine SDO_GEOMETRY ist
     */
    public static Geometry decode(Object value) throws SQLException {
        if (!(value instanceof Struct)) {
            return null;
        }
        Object[] a = ((Struct) value).getAttributes();
        if (a == null || a.length < 5 || a[0] == null) {
            return null;
        }
        int gtype = (int) number(a[0]);
        int srid = a[1] == null ? 0 : (int) number(a[1]);
        double[] info = doubles(a[3]);
        double[] ord = doubles(a[4]);
        List<Geometry.Part> parts = new ArrayList<Geometry.Part>();
        if (info == null || info.length < 3 || ord == null) {
            if (a[2] instanceof Struct) {
                Object[] p = ((Struct) a[2]).getAttributes();
                if (p != null && p.length >= 2 && p[0] != null && p[1] != null) {
                    double[] pz = p.length >= 3 && p[2] != null && zIndex(gtype) >= 0 ? new double[] {number(p[2])} : null;
                    parts.add(new Geometry.Part(Geometry.Part.Type.POINT, new double[] {number(p[0]), number(p[1])}, pz, false));
                }
            }
            return new Geometry(gtype, srid, parts);
        }
        int dim = gtype / 1000;
        if (dim < 2 || dim > 4) {
            dim = 2;
        }
        // Höhen laufen neben den Stützpunkten mit, solange ein Teil aus geraden Stücken besteht;
        // aufgelöste Bögen, Kreise und Rechtecke bleiben ohne
        final int zi = zIndex(gtype);
        int n = info.length / 3;
        int i = 0;
        while (i < n) {
            int off = (int) info[3 * i] - 1;
            int etype = (int) info[3 * i + 1];
            int interp = (int) info[3 * i + 2];
            int end = i + 1 < n ? (int) info[3 * (i + 1)] - 1 : ord.length;
            switch (etype) {
                case 1:
                    if (interp >= 1) {
                        double[] c = slice(ord, off, Math.min(end, off + interp * dim), dim);
                        if (c.length >= 2) {
                            parts.add(new Geometry.Part(Geometry.Part.Type.POINT, c,
                                    heights(ord, off, Math.min(end, off + interp * dim), dim, zi), false));
                        }
                    }
                    i++;
                    break;
                case 2: {
                    double[] c = slice(ord, off, end, dim);
                    if (interp == 2) {
                        c = arcs(c);
                    }
                    if (c.length >= 4) {
                        parts.add(new Geometry.Part(Geometry.Part.Type.LINE, c, interp == 1 ? heights(ord, off, end, dim, zi) : null,
                                false));
                    }
                    i++;
                    break;
                }
                case 3:
                case 1003:
                case 2003: {
                    double[] c = slice(ord, off, end, dim);
                    if (interp == 2) {
                        c = arcs(c);
                    } else if (interp == 3) {
                        c = rectangle(c);
                    } else if (interp == 4) {
                        c = circle(c);
                    }
                    if (c.length >= 6) {
                        parts.add(new Geometry.Part(Geometry.Part.Type.RING, c, interp == 1 ? heights(ord, off, end, dim, zi) : null,
                                etype == 2003));
                    }
                    i++;
                    break;
                }
                case 4:
                case 5:
                case 1005:
                case 2005: {
                    // Zusammengesetzt: die nächsten „interp" Einträge sind Teilstücke, die jeweils
                    // mit dem ersten Punkt des folgenden enden.
                    int k = Math.max(0, Math.min(interp, n - i - 1));
                    List<double[]> pieces = new ArrayList<double[]>();
                    List<double[]> pieceZ = new ArrayList<double[]>();
                    boolean straight = zi >= 0;
                    int total = 0;
                    for (int s = 1; s <= k; s++) {
                        int sOff = (int) info[3 * (i + s)] - 1;
                        int sInterp = (int) info[3 * (i + s) + 2];
                        int sEnd;
                        if (s < k) {
                            sEnd = (int) info[3 * (i + s + 1)] - 1 + dim;
                        } else {
                            sEnd = i + k + 1 < n ? (int) info[3 * (i + k + 1)] - 1 : ord.length;
                        }
                        double[] c = slice(ord, sOff, sEnd, dim);
                        if (sInterp == 2) {
                            c = arcs(c);
                            straight = false;
                        }
                        pieces.add(c);
                        pieceZ.add(straight ? heights(ord, sOff, sEnd, dim, zi) : null);
                        total += c.length;
                    }
                    double[] all = new double[total];
                    double[] allZ = straight ? new double[total / 2] : null;
                    int len = 0;
                    for (int q = 0; q < pieces.size(); q++) {
                        double[] c = pieces.get(q);
                        int from = 0;
                        if (len >= 2 && c.length >= 2 && all[len - 2] == c[0] && all[len - 1] == c[1]) {
                            from = 2;
                        }
                        System.arraycopy(c, from, all, len, c.length - from);
                        if (allZ != null && pieceZ.get(q) != null) {
                            System.arraycopy(pieceZ.get(q), from / 2, allZ, len / 2, (c.length - from) / 2);
                        } else {
                            allZ = null;
                        }
                        len += c.length - from;
                    }
                    double[] joined = java.util.Arrays.copyOf(all, len);
                    double[] joinedZ = allZ == null ? null : java.util.Arrays.copyOf(allZ, len / 2);
                    if (etype == 4) {
                        if (joined.length >= 4) {
                            parts.add(new Geometry.Part(Geometry.Part.Type.LINE, joined, joinedZ, false));
                        }
                    } else if (joined.length >= 6) {
                        parts.add(new Geometry.Part(Geometry.Part.Type.RING, joined, joinedZ, etype == 2005));
                    }
                    i += k + 1;
                    break;
                }
                default:
                    // unbekannte oder rahmende Einträge (Flächenverbund, Körper): die Teile folgen einzeln
                    i++;
                    break;
            }
        }
        return new Geometry(gtype, srid, parts);
    }

    private static double number(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : Double.parseDouble(String.valueOf(o));
    }

    /** Zahlenfeld aus einem SQL-Array; der Oracle-Treiber liefert es ohne Umweg über BigDecimal. */
    private static double[] doubles(Object o) throws SQLException {
        if (o == null) {
            return null;
        }
        if (o instanceof oracle.jdbc.OracleArray) {
            return ((oracle.jdbc.OracleArray) o).getDoubleArray();
        }
        Object arr = o instanceof Array ? ((Array) o).getArray() : o;
        if (arr instanceof double[]) {
            return (double[]) arr;
        }
        if (arr instanceof Object[]) {
            Object[] src = (Object[]) arr;
            double[] out = new double[src.length];
            for (int i = 0; i < src.length; i++) {
                out[i] = src[i] == null ? Double.NaN : number(src[i]);
            }
            return out;
        }
        return null;
    }

    /**
     * Wo im Koordinatentupel die Höhe steht: an dritter Stelle, außer dort steht ein Maß (lineare
     * Referenzierung, mittlere Ziffer des Typs); {@code -1}, wenn die Geometrie keine Höhen trägt.
     */
    private static int zIndex(int gtype) {
        int dim = gtype / 1000;
        int measure = (gtype / 100) % 10;
        if (dim == 3) {
            return measure == 3 ? -1 : 2;
        }
        if (dim == 4) {
            return measure == 3 ? 3 : 2;
        }
        return -1;
    }

    /** Die Höhen der Koordinatentupel zwischen zwei Positionen; {@code null} ohne Höhen. */
    private static double[] heights(double[] ord, int from, int to, int dim, int zi) {
        if (zi < 0) {
            return null;
        }
        int start = Math.max(0, from);
        int stop = Math.min(ord.length, to);
        int count = Math.max(0, (stop - start) / dim);
        double[] out = new double[count];
        for (int k = 0; k < count; k++) {
            out[k] = ord[start + k * dim + zi];
        }
        return out;
    }

    /** X und Y der Koordinatentupel zwischen zwei Positionen im Ordinatenfeld. */
    private static double[] slice(double[] ord, int from, int to, int dim) {
        int start = Math.max(0, from);
        int stop = Math.min(ord.length, to);
        int count = Math.max(0, (stop - start) / dim);
        double[] out = new double[count * 2];
        for (int k = 0; k < count; k++) {
            out[2 * k] = ord[start + k * dim];
            out[2 * k + 1] = ord[start + k * dim + 1];
        }
        return out;
    }

    private static double[] rectangle(double[] c) {
        if (c.length < 4) {
            return c;
        }
        double x1 = c[0];
        double y1 = c[1];
        double x2 = c[2];
        double y2 = c[3];
        return new double[] {x1, y1, x2, y1, x2, y2, x1, y2, x1, y1};
    }

    /** Mittelpunkt des Kreises durch drei Punkte oder {@code null}, wenn sie auf einer Geraden liegen. */
    private static double[] center(double ax, double ay, double bx, double by, double cx, double cy) {
        double d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by));
        double scale = Math.max(1e-300, Math.abs(ax - cx) + Math.abs(ay - cy) + Math.abs(ax - bx) + Math.abs(ay - by));
        if (Math.abs(d) < 1e-12 * scale * scale) {
            return null;
        }
        double a2 = ax * ax + ay * ay;
        double b2 = bx * bx + by * by;
        double c2 = cx * cx + cy * cy;
        return new double[] {(a2 * (by - cy) + b2 * (cy - ay) + c2 * (ay - by)) / d,
            (a2 * (cx - bx) + b2 * (ax - cx) + c2 * (bx - ax)) / d};
    }

    private static double[] circle(double[] c) {
        if (c.length < 6) {
            return c;
        }
        double[] m = center(c[0], c[1], c[2], c[3], c[4], c[5]);
        if (m == null) {
            return c;
        }
        double r = Math.hypot(c[0] - m[0], c[1] - m[1]);
        int steps = 72;
        double[] out = new double[(steps + 1) * 2];
        for (int k = 0; k <= steps; k++) {
            double w = 2 * Math.PI * (k % steps) / steps;
            out[2 * k] = m[0] + r * Math.cos(w);
            out[2 * k + 1] = m[1] + r * Math.sin(w);
        }
        return out;
    }

    private static double norm(double w) {
        double t = w % (2 * Math.PI);
        return t < 0 ? t + 2 * Math.PI : t;
    }

    /** Löst eine Kette von Kreisbögen (je Anfang, Zwischenpunkt, Ende) in Stützpunkte auf. */
    private static double[] arcs(double[] c) {
        int points = c.length / 2;
        if (points < 3) {
            return c;
        }
        List<Double> out = new ArrayList<Double>();
        out.add(c[0]);
        out.add(c[1]);
        int k = 0;
        while (k + 2 < points) {
            double ax = c[2 * k];
            double ay = c[2 * k + 1];
            double bx = c[2 * k + 2];
            double by = c[2 * k + 3];
            double ex = c[2 * k + 4];
            double ey = c[2 * k + 5];
            double[] m = center(ax, ay, bx, by, ex, ey);
            if (m == null) {
                out.add(bx);
                out.add(by);
            } else {
                double r = Math.hypot(ax - m[0], ay - m[1]);
                double w1 = Math.atan2(ay - m[1], ax - m[0]);
                double toMid = norm(Math.atan2(by - m[1], bx - m[0]) - w1);
                double toEnd = norm(Math.atan2(ey - m[1], ex - m[0]) - w1);
                if (ax == ex && ay == ey) {
                    toEnd = 2 * Math.PI;
                }
                double sweep = toMid <= toEnd ? toEnd : toEnd - 2 * Math.PI;
                int steps = Math.max(2, (int) Math.ceil(Math.abs(sweep) / ARC_STEP));
                for (int s = 1; s < steps; s++) {
                    double w = w1 + sweep * s / steps;
                    out.add(m[0] + r * Math.cos(w));
                    out.add(m[1] + r * Math.sin(w));
                }
            }
            out.add(ex);
            out.add(ey);
            k += 2;
        }
        // Übrige Punkte (unvollständiger Bogen) gerade anhängen
        for (int rest = k + 1; rest < points; rest++) {
            out.add(c[2 * rest]);
            out.add(c[2 * rest + 1]);
        }
        double[] res = new double[out.size()];
        for (int j = 0; j < res.length; j++) {
            res[j] = out.get(j);
        }
        return res;
    }
}
