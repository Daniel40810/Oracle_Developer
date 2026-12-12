package com.dan.oradev.chart;

import com.dan.fstyle.FColors;
import com.dan.oradev.app.OraLook;

import java.awt.Color;

/** Die Farben der Reihen und Segmente: voran die beiden Farben des Themas, danach feste, die zu beiden Themen passen. */
public final class ChartColors {

    private static final int[] MORE = {0xE8A33D, 0x4CC38A, 0xB48EE8, 0x7FC3DF, 0xE5566B, 0xC9B07A, 0x5E8BE0, 0x9AD16A};

    private ChartColors() { }

    /** Farbe der Reihe oder des Segments mit diesem Index. */
    public static Color series(int index) {
        int i = Math.max(0, index);
        if (i == 0) {
            return OraLook.primary();
        }
        if (i == 1) {
            return OraLook.accent();
        }
        Color c = new Color(MORE[(i - 2) % MORE.length]);
        // nach einem vollen Durchlauf dieselben Töne etwas dunkler, damit Nachbarn unterscheidbar bleiben
        return (i - 2) / MORE.length % 2 == 0 ? c : FColors.blend(c, OraLook.bg(), 0.35f);
    }
}
