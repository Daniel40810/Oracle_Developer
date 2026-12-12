package com.dan.oradev.grid;

import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.awt.Window;
import java.util.Locale;

/**
 * Datenbalken hinter den Zahlen im Grid. Der Maßstab einer Spalte kommt aus
 * den geladenen Zeilen: von null bis zum größten Betrag, bei negativen Werten
 * mit der Nulllinie dazwischen. Lädt das Grid weitere Zeilen, passt er sich an.
 *
 * <p>Ohne Balken bleiben Spalten, die dem Namen nach Schlüssel oder
 * Ordnungszahlen sind (ID, …_ID, NR, JAHR, SID, SERIAL …), Spalten mit weniger
 * als zwei Werten und Spalten, in denen alle Werte gleich sind. Eine
 * Prozentspalte (Name mit PROZENT, PERCENT, ANTEIL, … oder „%“), deren Werte
 * zwischen 0 und 100 liegen, misst sich an 100.</p>
 *
 * <p>Ein- und ausgeschaltet wird für alle Grids zugleich ({@link #setEnabled}).</p>
 */
public final class DataBars {

    private static volatile boolean enabled = true;

    /** Ob die Grids Datenbalken zeichnen. */
    public static boolean isEnabled() {
        return enabled;
    }

    /** Schaltet die Datenbalken in allen Grids ein oder aus. */
    public static void setEnabled(boolean on) {
        enabled = on;
        for (Window w : Window.getWindows()) {
            w.repaint();
        }
    }

    /** Maßstab einer Spalte: von {@code lo} bis {@code hi}, null liegt dazwischen oder am Rand. */
    public static final class Scale {
        private final double lo;
        private final double hi;
        private final boolean percent;

        Scale(double lo, double hi, boolean percent) {
            this.lo = lo;
            this.hi = hi;
            this.percent = percent;
        }

        public double getLow() { return lo; }
        public double getHigh() { return hi; }

        /** {@code true}: Die Spalte misst sich an 0 bis 100. */
        public boolean isPercent() { return percent; }

        /** Lage eines Werts auf dem Maßstab, 0..1. */
        public double position(double v) {
            return Math.max(0, Math.min(1, (v - lo) / (hi - lo)));
        }
    }

    private ResultCursor cursor;
    private int rows = -1;
    private Scale[] scales = new Scale[0];
    private boolean[] done = new boolean[0];

    /** Der Maßstab einer Spalte des Ergebnisses (0-basiert) oder {@code null}, wenn sie keine Balken bekommt. */
    public Scale scale(ResultCursor c, int column) {
        if (c == null || column < 0 || column >= c.getColumns().size()) {
            return null;
        }
        if (c != cursor || c.getRowCount() != rows || done.length != c.getColumns().size()) {
            cursor = c;
            rows = c.getRowCount();
            scales = new Scale[c.getColumns().size()];
            done = new boolean[scales.length];
        }
        if (!done[column]) {
            scales[column] = compute(c, column);
            done[column] = true;
        }
        return scales[column];
    }

    /**
     * Anfang und Ende des Balkens einer Zelle auf der Breite 0..1 oder
     * {@code null}, wenn die Zelle keinen bekommt. Ein negativer Wert reicht
     * von sich bis zur Nulllinie, ein positiver von der Nulllinie bis zu sich.
     */
    public float[] span(ResultCursor c, int column, Cell cell) {
        if (cell == null || cell.getKind() != Cell.Kind.NUMBER) {
            return null;
        }
        Scale s = scale(c, column);
        if (s == null) {
            return null;
        }
        double v = number(cell.getText());
        if (Double.isNaN(v)) {
            return null;
        }
        double z = s.position(0);
        double p = s.position(v);
        return new float[] {(float) Math.min(z, p), (float) Math.max(z, p)};
    }

    /** Ob eine Spalte überhaupt Balken bekommen kann: eine Zahl, die kein Schlüssel ist. */
    public static boolean eligible(ResultCursor.Column column) {
        if (ChartAdvisor.role(column) != ChartAdvisor.Role.ZAHL || ChartAdvisor.keyLike(column)) {
            return false;
        }
        String n = upper(column.getName());
        return !n.equals("SERIAL") && !n.endsWith("_SERIAL");
    }

    /** Ob der Name eine Prozentspalte verrät. */
    public static boolean percentName(String name) {
        String n = upper(name);
        return n.contains("PROZENT") || n.contains("PERCENT") || n.contains("ANTEIL") || n.contains("%")
                || n.endsWith("_PCT") || n.equals("PCT");
    }

    private static String upper(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }

    static Scale compute(ResultCursor c, int column) {
        ResultCursor.Column col = c.getColumns().get(column);
        if (!eligible(col)) {
            return null;
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        int n = 0;
        for (int r = 0; r < c.getRowCount(); r++) {
            Cell cell = c.getRow(r)[column];
            if (cell.getKind() != Cell.Kind.NUMBER) {
                continue;
            }
            double v = number(cell.getText());
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                continue;
            }
            min = Math.min(min, v);
            max = Math.max(max, v);
            n++;
        }
        if (n < 2 || !(max > min)) {
            return null;
        }
        if (percentName(col.getName()) && min >= 0 && max <= 100) {
            return new Scale(0, 100, true);
        }
        double lo = Math.min(0, min);
        double hi = Math.max(0, max);
        return new Scale(lo, hi, false);
    }

    private static double number(String t) {
        try {
            return t == null ? Double.NaN : Double.parseDouble(t.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }
}
