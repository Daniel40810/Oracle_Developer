package com.dan.oradev.raster;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * Macht aus Zellwerten ein Bild: ein Band über einen Farbverlauf, auf Wunsch
 * mit Schummerung; drei Bänder als Rot, Grün, Blau. Zellen ohne Daten bleiben
 * durchsichtig.
 */
public final class RasterPainter {

    /** Licht von Nordwesten, 45 Grad über dem Horizont: so liest das Auge Relief richtig herum. */
    static final double AZIMUTH = 315;
    static final double ALTITUDE = 45;
    /** Anteil des Lichts, der auch den Schatten erreicht. */
    static final double AMBIENT = 0.35;

    private RasterPainter() { }

    /**
     * Kleinster und größter Wert über die dargestellten Bänder, ohne Zellen ohne Daten.
     *
     * @return Minimum und Maximum; ohne gültige Zelle 0 und 1
     */
    public static float[] range(RasterGrid g) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        int n = g.getBandCount() >= 3 ? 3 : 1;
        for (int b = 0; b < n; b++) {
            float[] r = g.range(b);
            if (r != null) {
                min = Math.min(min, r[0]);
                max = Math.max(max, r[1]);
            }
        }
        return min > max ? new float[] {0, 1} : new float[] {min, max};
    }

    /**
     * Zeichnet einen Ausschnitt.
     *
     * @param range  Wertebereich, auf den der Farbverlauf gespannt wird (Minimum, Maximum)
     * @param eightBit {@code true}: Die Bänder sind schon Farbwerte von 0 bis 255 und werden nicht gespreizt
     * @param unitX  Meter je Koordinateneinheit in X (1 bei metrischen Systemen, rund 111 km mal Kosinus der Breite bei Grad)
     * @param unitY  Meter je Koordinateneinheit in Y
     * @param exaggeration Überhöhung der Schummerung
     */
    public static BufferedImage render(RasterGrid g, RasterStyle style, float[] range, boolean eightBit, double unitX, double unitY,
                                       double exaggeration) {
        int rows = g.getRows();
        int cols = g.getCols();
        BufferedImage img = new BufferedImage(Math.max(1, cols), Math.max(1, rows), BufferedImage.TYPE_INT_ARGB);
        if (rows == 0 || cols == 0) {
            return img;
        }
        int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        float min = range[0];
        float span = range[1] - range[0];
        if (!(span > 0)) {
            span = 1;
        }
        if (g.getBandCount() >= 3) {
            float[] r = g.getBand(0);
            float[] gr = g.getBand(1);
            float[] b = g.getBand(2);
            float k = eightBit ? 1f : 255f / span;
            float off = eightBit ? 0f : min;
            for (int i = 0; i < px.length; i++) {
                if (g.isNoData(r[i]) && g.isNoData(gr[i]) && g.isNoData(b[i])) {
                    continue;
                }
                px[i] = 0xFF000000 | clamp((r[i] - off) * k) << 16 | clamp((gr[i] - off) * k) << 8 | clamp((b[i] - off) * k);
            }
            return img;
        }
        float[] v = g.getBand(0);
        RasterStyle.Palette pal = style.getPalette();
        boolean shade = style.isHillshade() && rows >= 3 && cols >= 3;
        double zen = Math.toRadians(90 - ALTITUDE);
        double az = Math.toRadians(AZIMUTH);
        // Lichtrichtung: X nach Osten, Y nach Norden, Z nach oben
        double lx = Math.sin(az) * Math.sin(zen);
        double ly = Math.cos(az) * Math.sin(zen);
        double lz = Math.cos(zen);
        double flat = AMBIENT + (1 - AMBIENT) * lz;
        double dx = 8 * g.getCellWidth() * unitX / exaggeration;
        double dy = 8 * g.getCellHeight() * unitY / exaggeration;
        for (int row = 0; row < rows; row++) {
            int up = Math.max(0, row - 1) * cols;
            int mid = row * cols;
            int down = Math.min(rows - 1, row + 1) * cols;
            for (int col = 0; col < cols; col++) {
                float z = v[mid + col];
                if (g.isNoData(z)) {
                    continue;
                }
                int rgb = pal.rgb((z - min) / span);
                if (shade) {
                    int l = Math.max(0, col - 1);
                    int r = Math.min(cols - 1, col + 1);
                    // Horn: gewichtete Differenzen über die acht Nachbarn; fehlt einer, steht die Zelle selbst dafür
                    double a = nz(g, v[up + l], z);
                    double b = nz(g, v[up + col], z);
                    double c = nz(g, v[up + r], z);
                    double d = nz(g, v[mid + l], z);
                    double f = nz(g, v[mid + r], z);
                    double gg = nz(g, v[down + l], z);
                    double h = nz(g, v[down + col], z);
                    double ii = nz(g, v[down + r], z);
                    double dzdx = ((c + 2 * f + ii) - (a + 2 * d + gg)) / dx;
                    // Zeilen laufen nach Süden: oben minus unten ist die Steigung nach Norden
                    double dzdy = ((a + 2 * b + c) - (gg + 2 * h + ii)) / dy;
                    double len = Math.sqrt(dzdx * dzdx + dzdy * dzdy + 1);
                    double light = Math.max(0, (-dzdx * lx - dzdy * ly + lz) / len);
                    double k = Math.min(1.45, (AMBIENT + (1 - AMBIENT) * light) / flat);
                    rgb = clamp(((rgb >> 16) & 0xFF) * k) << 16 | clamp(((rgb >> 8) & 0xFF) * k) << 8 | clamp((rgb & 0xFF) * k);
                }
                px[mid + col] = 0xFF000000 | rgb;
            }
        }
        return img;
    }

    private static double nz(RasterGrid g, float v, float self) {
        return g.isNoData(v) ? self : v;
    }

    private static int clamp(double v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) Math.round(v);
    }
}
