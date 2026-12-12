package com.dan.oradev.chart;

/** Wie die Zeilen einer Kategorie zu einer Zahl werden. */
public enum ChartAgg {

    /** Keine Verdichtung: jede Zeile ist ein eigener Punkt. */
    KEINE("Zeilen einzeln", null),
    SUMME("Summe", "SUM"),
    ANZAHL("Anzahl", "COUNT"),
    MITTEL("Mittelwert", "AVG"),
    MINIMUM("Minimum", "MIN"),
    MAXIMUM("Maximum", "MAX");

    private final String label;
    private final String function;

    ChartAgg(String label, String function) {
        this.label = label;
        this.function = function;
    }

    public String getLabel() { return label; }

    /** Die Gruppenfunktion in SQL oder {@code null}, wenn nicht verdichtet wird. */
    public String getFunction() { return function; }

    /** {@code true}: Die Werte mehrerer Kategorien lassen sich zu einem Rest zusammenzählen. */
    public boolean isAdditive() {
        return this == SUMME || this == ANZAHL;
    }

    @Override
    public String toString() {
        return label;
    }
}
