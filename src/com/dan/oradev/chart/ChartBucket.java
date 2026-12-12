package com.dan.oradev.chart;

/** Zeitraster einer Datumsspalte: Auf dieses Maß wird ein Zeitpunkt gekürzt, bevor verdichtet wird. */
public enum ChartBucket {

    OHNE("Zeitpunkt genau", null, "YYYY-MM-DD HH24:MI:SS", 19),
    TAG("je Tag", "DD", "YYYY-MM-DD", 10),
    MONAT("je Monat", "MM", "YYYY-MM", 7),
    JAHR("je Jahr", "YYYY", "YYYY", 4);

    private final String label;
    private final String trunc;
    private final String format;
    private final int length;

    ChartBucket(String label, String trunc, String format, int length) {
        this.label = label;
        this.trunc = trunc;
        this.format = format;
        this.length = length;
    }

    public String getLabel() { return label; }

    /** Formatmodell für {@code TRUNC} oder {@code null}, wenn nicht gekürzt wird. */
    public String getTrunc() { return trunc; }

    /** Formatmodell für {@code TO_CHAR}; die Texte sortieren sich wie die Zeit. */
    public String getFormat() { return format; }

    /**
     * Kürzt den Text eines Zeitpunkts, wie das Grid ihn zeigt
     * ({@code yyyy-MM-dd} oder {@code yyyy-MM-dd HH:mm:ss[.SSS]}), auf dieses Raster.
     */
    public String cut(String text) {
        String t = text == null ? "" : text.trim();
        if (this == OHNE) {
            // ein reines Datum steht im Grid ohne Uhrzeit, in der Datenbank mit Mitternacht
            return t.length() == 10 ? t + " 00:00:00" : t.length() > length ? t.substring(0, length) : t;
        }
        return t.length() > length ? t.substring(0, length) : t;
    }

    @Override
    public String toString() {
        return label;
    }
}
