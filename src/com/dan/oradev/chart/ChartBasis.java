package com.dan.oradev.chart;

/** Woraus ein Diagramm seine Zahlen nimmt. */
public enum ChartBasis {

    /** Das ganze Ergebnis; sind noch nicht alle Zeilen geladen, verdichtet die Datenbank. */
    ERGEBNIS("Ganzes Ergebnis"),
    /** Nur die Zeilen, die das Grid schon geladen hat. */
    GELADEN("Geladene Zeilen"),
    /** Nur die im Grid gewählten Zeilen. */
    AUSWAHL("Nur die Auswahl");

    private final String label;

    ChartBasis(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }

    @Override
    public String toString() {
        return label;
    }
}
