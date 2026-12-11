package com.dan.oradev.raster;

import java.awt.Color;

/** Wie ein Raster gezeichnet wird: Farbverlauf, Schummerung, Deckkraft. */
public final class RasterStyle {

    /** Die Farbverläufe für Raster mit einem Band. */
    public enum Palette {
        /** Höhenschichten: Grün über Gelb und Braun nach Weiß. */
        HEIGHT("Höhe", 0x2F6F5E, 0x7FB069, 0xE6D28A, 0xB07D4F, 0xF5F3EE),
        GRAY("Grau", 0x0C0C0C, 0xF4F4F4),
        /** Gleichmäßig wahrgenommener Verlauf von Violett nach Gelb. */
        SPECTRUM("Spektrum", 0x440154, 0x3B528B, 0x21918C, 0x5EC962, 0xFDE725),
        /** Die Farben des Programms: Türkis über Sand nach Weinrot. */
        LAB("Labor", 0x17BEBB, 0xF4E9CD, 0x8E1B3A);

        private final String label;
        private final int[] lut = new int[256];

        Palette(String label, int... stops) {
            this.label = label;
            for (int i = 0; i < 256; i++) {
                double t = i / 255.0 * (stops.length - 1);
                int k = Math.min(stops.length - 2, (int) t);
                double f = t - k;
                int a = stops[k];
                int b = stops[k + 1];
                int r = (int) Math.round(((a >> 16) & 0xFF) * (1 - f) + ((b >> 16) & 0xFF) * f);
                int g = (int) Math.round(((a >> 8) & 0xFF) * (1 - f) + ((b >> 8) & 0xFF) * f);
                int bl = (int) Math.round((a & 0xFF) * (1 - f) + (b & 0xFF) * f);
                lut[i] = r << 16 | g << 8 | bl;
            }
        }

        public String label() { return label; }

        /** Farbe als 0xRRGGBB zu einem Anteil zwischen 0 und 1. */
        public int rgb(double t) {
            return lut[(int) Math.round(Math.max(0, Math.min(1, t)) * 255)];
        }

        public Color color(double t) {
            return new Color(rgb(t));
        }
    }

    private Palette palette = Palette.HEIGHT;
    private boolean hillshade = true;
    private float opacity = 1f;

    public Palette getPalette() { return palette; }
    public void setPalette(Palette palette) { this.palette = palette == null ? Palette.HEIGHT : palette; }
    /** Schummerung: Licht von Nordwesten macht das Relief sichtbar. Nur bei Rastern mit einem Band. */
    public boolean isHillshade() { return hillshade; }
    public void setHillshade(boolean hillshade) { this.hillshade = hillshade; }
    /** Deckkraft zwischen 0,1 und 1. */
    public float getOpacity() { return opacity; }
    public void setOpacity(float opacity) { this.opacity = Math.max(0.1f, Math.min(1f, opacity)); }
}
