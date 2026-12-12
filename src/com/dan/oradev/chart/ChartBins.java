package com.dan.oradev.chart;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Die Klassen eines Histogramms: gleich breit, mit runden Grenzen. Gerechnet
 * wird dezimal, damit ein Wert, der genau auf einer Grenze liegt, im Programm
 * in dieselbe Klasse fällt wie in der Datenbank.
 */
public final class ChartBins {

    private final int column;
    private final BigDecimal lower;
    private final BigDecimal step;
    private final int count;
    private final double mean;

    ChartBins(int column, BigDecimal lower, BigDecimal step, int count, double mean) {
        this.column = column;
        this.lower = lower;
        this.step = step;
        this.count = count;
        this.mean = mean;
    }

    /**
     * Legt Klassen über einen Wertebereich.
     *
     * @param wanted so viele Klassen sollen es etwa werden; die runde Breite entscheidet, wie viele es sind
     *               (zwischen gut zwei Dritteln und dem Anderthalbfachen)
     * @param mean   Mittelwert der Werte oder {@code NaN}
     */
    public static ChartBins over(int column, BigDecimal min, BigDecimal max, int wanted, double mean) {
        BigDecimal range = max.subtract(min);
        BigDecimal width;
        if (range.signum() <= 0) {
            width = BigDecimal.ONE;
        } else {
            double raw = range.doubleValue() / Math.max(1, wanted);
            int exp = (int) Math.floor(Math.log10(raw));
            double f = raw / Math.pow(10, exp);
            // die runde Breite, die der gewünschten Zahl von Klassen am nächsten kommt (Grenzen: die Mitten
            // zwischen 1, 2, 2.5, 5 und 10 im Verhältnis); es können darum auch ein paar Klassen mehr werden
            String nice = f <= 1.414 ? "1" : f <= 2.236 ? "2" : f <= 3.536 ? "2.5" : f <= 7.071 ? "5" : "10";
            width = new BigDecimal(nice).scaleByPowerOfTen(exp);
        }
        BigDecimal lo = min.divide(width, 0, RoundingMode.FLOOR).multiply(width);
        int n = max.subtract(lo).divideToIntegralValue(width).intValue() + 1;
        return new ChartBins(column, lo.stripTrailingZeros(), width.stripTrailingZeros(), Math.max(1, n), mean);
    }

    /** Die Zahlenspalte, deren Verteilung gezeigt wird. */
    public int getColumn() { return column; }

    /** Untere Grenze der ersten Klasse. */
    public BigDecimal getLower() { return lower; }

    /** Breite jeder Klasse. */
    public BigDecimal getStep() { return step; }

    public int getCount() { return count; }

    /** Mittelwert aller Werte oder {@code NaN}, wenn er nicht bekannt ist. */
    public double getMean() { return mean; }

    /** Untere Grenze einer Klasse; mit {@code bin == getCount()} die obere der letzten. */
    public BigDecimal edge(int bin) {
        return lower.add(step.multiply(BigDecimal.valueOf(bin)));
    }

    /** Die Klasse, in die ein Wert fällt, oder -1, wenn er außerhalb liegt. */
    public int indexOf(BigDecimal value) {
        if (value == null || value.compareTo(lower) < 0) {
            return -1;
        }
        BigDecimal i = value.subtract(lower).divideToIntegralValue(step);
        return i.compareTo(BigDecimal.valueOf(count)) >= 0 ? -1 : i.intValue();
    }

    /** Beschriftung einer Klasse, etwa „10 – 20". */
    public String label(int bin) {
        return plain(edge(bin)) + " – " + plain(edge(bin + 1));
    }

    static String plain(BigDecimal v) {
        return v.signum() == 0 ? "0" : v.stripTrailingZeros().toPlainString();
    }
}
