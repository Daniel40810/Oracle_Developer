package com.dan.oradev.tiles;

/**
 * Rechnung zwischen den Kartenkoordinaten und dem Kachelraster
 * (Web-Mercator, 256 Bildpunkte je Kachel, Ursprung oben links).
 *
 * <p>Die Karte zeichnet Länge/Breite in Mercator auf der Kugel: X ist die
 * Länge in Grad, Y die Mercator-Ordinate in Grad
 * ({@code deg(ln(tan(π/4 + φ/2)))}, ±180 bei ±85,0511°). Das ist genau das
 * Raster der Kacheln. Für Daten in SRID 3857 sind X und Y Meter.</p>
 */
public final class TileMath {

    /** Bildpunkte je Kachel. */
    public static final int SIZE = 256;
    /** Halber Umfang der Kugel von Web-Mercator in Metern (π · 6 378 137). */
    public static final double HALF_WORLD = Math.PI * 6378137.0;

    /** Wie die Karte ihre Koordinaten meint. */
    public enum Space {
        /** X Länge in Grad, Y Mercator-Ordinate in Grad. */
        GEO(180.0),
        /** X und Y in Metern (EPSG:3857). */
        WEB_MERCATOR(HALF_WORLD);

        private final double half;

        Space(double half) {
            this.half = half;
        }

        /** Halbe Breite der Welt in den Einheiten der Karte. */
        public double half() {
            return half;
        }
    }

    private TileMath() { }

    /** SRIDs, unter denen Oracle oder andere Web-Mercator führen. */
    public static boolean isWebMercator(int srid) {
        return srid == 3857 || srid == 3785 || srid == 900913 || srid == 102100 || srid == 102113;
    }

    /** Anteil von links (0) bis rechts (1) der Welt. */
    public static double u(Space s, double x) {
        return (x + s.half()) / (2 * s.half());
    }

    /** Anteil von oben (0) bis unten (1) der Welt. */
    public static double v(Space s, double y) {
        return (s.half() - y) / (2 * s.half());
    }

    /** Kartenkoordinate X eines Anteils von links. */
    public static double x(Space s, double u) {
        return u * 2 * s.half() - s.half();
    }

    /** Kartenkoordinate Y eines Anteils von oben. */
    public static double y(Space s, double v) {
        return s.half() - v * 2 * s.half();
    }

    /** Bildpunkte der Kacheln je Einheit der Karte in einer Stufe. */
    public static double pixelsPerUnit(Space s, int z) {
        return SIZE * Math.pow(2, z) / (2 * s.half());
    }

    /**
     * Die Stufe für einen Maßstab (Bildpunkte je Einheit der Karte): die
     * nächstgelegene, so dass eine Kachel auf 71 % bis 141 % ihrer Größe
     * gezeichnet wird (die Karte zoomt stufenlos, die Kacheln in Stufen).
     * Begrenzt auf {@code 0 … maxZoom}.
     */
    public static int zoomFor(Space s, double scale, int maxZoom) {
        double raw = Math.log(scale / pixelsPerUnit(s, 0)) / Math.log(2);
        if (Double.isNaN(raw)) {
            return 0;
        }
        int z = (int) Math.ceil(raw - 0.5);
        return Math.max(0, Math.min(maxZoom, z));
    }

    /** Die Kachel einer Stelle in Länge/Breite (Grad), wie sie jeder Kachelserver nummeriert. */
    public static TileKey tileOf(double lon, double lat, int z) {
        double n = Math.pow(2, z);
        double r = Math.toRadians(lat);
        int x = (int) Math.floor((lon + 180) / 360 * n);
        int y = (int) Math.floor((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * n);
        int max = (int) n - 1;
        return new TileKey(z, Math.max(0, Math.min(max, x)), Math.max(0, Math.min(max, y)));
    }

    /** Die Kachel einer Stelle in Kartenkoordinaten. */
    public static TileKey tileOf(Space s, double x, double y, int z) {
        double n = Math.pow(2, z);
        int max = (int) n - 1;
        int tx = (int) Math.floor(u(s, x) * n);
        int ty = (int) Math.floor(v(s, y) * n);
        return new TileKey(z, Math.max(0, Math.min(max, tx)), Math.max(0, Math.min(max, ty)));
    }

    /** Länge und Breite (Grad) einer Stelle in Kartenkoordinaten. */
    public static double[] toLonLat(Space s, double x, double y) {
        double lon = u(s, x) * 360 - 180;
        double merc = Math.toRadians(180 - v(s, y) * 360);
        double lat = Math.toDegrees(2 * Math.atan(Math.exp(merc)) - Math.PI / 2);
        return new double[] {lon, lat};
    }

    /** Linker Rand einer Kachelspalte in Kartenkoordinaten. */
    public static double left(Space s, int z, int x) {
        return x(s, x / Math.pow(2, z));
    }

    /** Oberer Rand einer Kachelzeile in Kartenkoordinaten. */
    public static double top(Space s, int z, int y) {
        return y(s, y / Math.pow(2, z));
    }
}
