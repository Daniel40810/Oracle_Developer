package com.dan.oradev.report;

import java.awt.Color;
import java.util.Locale;

/**
 * Farben des Berichts: hell und schlicht für den Druck, die Akzentfarbe des
 * Programms in Kopf und Tabellenkopf. Eine zu helle Akzentfarbe (aus einem
 * dunklen Thema) wird so weit abgedunkelt, dass weiße Schrift darauf lesbar
 * bleibt.
 */
public final class PrintColors {

    /** Gold der Programmkante (Programmsymbol „Küste“). */
    public static final Color GOLD = new Color(0xC9A227);

    public final Color accent;
    public final Color accentText;
    public final Color accentTint;
    public final Color accentSoft;
    public final Color text = new Color(0x1F2933);
    public final Color muted = new Color(0x667381);
    public final Color hairline = new Color(0xD9DEE4);
    public final Color zebra = new Color(0xF6F8FA);
    public final Color codeBg = new Color(0xF3F5F7);
    public final Color ok = new Color(0x1E7A4C);
    public final Color warn = new Color(0x9A5B00);
    public final Color error = new Color(0xB3261E);
    public final Color errorBg = new Color(0xFCEDEB);
    public final Color dbms = new Color(0x2C5D8C);
    public final Color white = Color.WHITE;
    public final Color bandSub;

    // Syntaxfarben für SQL auf hellem Grund
    public final Color sqlKeyword;
    public final Color sqlString = new Color(0x9C4F00);
    public final Color sqlNumber = new Color(0x1E63A8);
    public final Color sqlComment = new Color(0x7B8794);
    public final Color sqlBuiltin = new Color(0x6B3FA0);
    public final Color sqlBind = new Color(0x2E7D32);

    private PrintColors(Color base) {
        this.accent = printable(base);
        this.accentText = blend(accent, Color.BLACK, 0.15f);
        this.accentTint = blend(accent, Color.WHITE, 0.87f);
        this.accentSoft = blend(accent, Color.WHITE, 0.55f);
        this.bandSub = blend(accent, Color.WHITE, 0.78f);
        this.sqlKeyword = accentText;
    }

    /** Farben zur Akzentfarbe des Programms; {@code null} nimmt ein tiefes Meerblau. */
    public static PrintColors of(Color accent) {
        return new PrintColors(accent == null ? new Color(0x1B5E6B) : accent);
    }

    /** Akzentfarbe als #RRGGBB. */
    public String accentHex() {
        return hex(accent);
    }

    public static String hex(Color c) {
        return String.format(Locale.ROOT, "#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    /** Dunkelt ab, bis weiße Schrift deutlich lesbar ist (Kontrast mindestens 4,5:1). */
    static Color printable(Color c) {
        Color x = new Color(c.getRed(), c.getGreen(), c.getBlue());
        for (int i = 0; i < 30 && luminance(x) > 0.18; i++) {
            x = blend(x, Color.BLACK, 0.08f);
        }
        return x;
    }

    /** Relative Leuchtdichte nach WCAG. */
    static double luminance(Color c) {
        return 0.2126 * lin(c.getRed()) + 0.7152 * lin(c.getGreen()) + 0.0722 * lin(c.getBlue());
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static Color blend(Color a, Color b, float t) {
        float u = 1f - t;
        return new Color(Math.round(a.getRed() * u + b.getRed() * t), Math.round(a.getGreen() * u + b.getGreen() * t),
                Math.round(a.getBlue() * u + b.getBlue() * t));
    }
}
