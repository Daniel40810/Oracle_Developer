package com.dan.oradev.chart;

import java.util.Arrays;

/**
 * Was ein Diagramm zeigt: Art, Kategoriespalte, Zahlenspalten, Verdichtung,
 * Zeitraster und Datenbasis. Die Spalten sind Indizes in die Spalten des Ergebnisses.
 */
public final class ChartSpec {

    private ChartKind kind = ChartKind.BALKEN;
    private int category = -1;
    private int[] values = new int[0];
    private ChartAgg agg = ChartAgg.KEINE;
    private ChartBucket bucket = ChartBucket.OHNE;
    private ChartBasis basis = ChartBasis.ERGEBNIS;
    private int bins;
    private int split = -1;
    private ChartBucket splitBucket = ChartBucket.JAHR;
    private int facet = -1;
    private ChartBucket facetBucket = ChartBucket.JAHR;

    public ChartSpec copy() {
        ChartSpec c = new ChartSpec();
        c.kind = kind;
        c.category = category;
        c.values = values.clone();
        c.agg = agg;
        c.bucket = bucket;
        c.basis = basis;
        c.bins = bins;
        c.split = split;
        c.splitBucket = splitBucket;
        c.facet = facet;
        c.facetBucket = facetBucket;
        return c;
    }

    public ChartKind getKind() { return kind; }
    public void setKind(ChartKind kind) { this.kind = kind == null ? ChartKind.BALKEN : kind; }

    /** Index der Kategoriespalte; -1: keine, jede Zeile zählt für sich bzw. alles wird eine Gruppe. */
    public int getCategory() { return category; }
    public void setCategory(int category) { this.category = category; }

    /** Die Zahlenspalten in der Reihenfolge ihrer Reihen; leer: Es werden Zeilen gezählt. */
    public int[] getValues() { return values.clone(); }
    public void setValues(int... values) { this.values = values == null ? new int[0] : values.clone(); }

    public ChartAgg getAgg() { return agg; }
    public void setAgg(ChartAgg agg) { this.agg = agg == null ? ChartAgg.KEINE : agg; }

    public ChartBucket getBucket() { return bucket; }
    public void setBucket(ChartBucket bucket) { this.bucket = bucket == null ? ChartBucket.OHNE : bucket; }

    public ChartBasis getBasis() { return basis; }
    public void setBasis(ChartBasis basis) { this.basis = basis == null ? ChartBasis.ERGEBNIS : basis; }

    /** Zahl der Klassen eines Histogramms; 0: Das Programm wählt sie nach der Zahl der Werte. */
    public int getBins() { return bins; }
    public void setBins(int bins) { this.bins = Math.max(0, bins); }

    /**
     * Index der Spalte, die die Werte in Reihen aufteilt („Aufteilen"), oder
     * -1. Mit ihr entsteht eine Kreuztabelle: je Wert dieser Spalte eine
     * Reihe, gerechnet wird mit der ersten Zahlenspalte.
     */
    public int getSplit() { return split; }
    public void setSplit(int split) { this.split = split < 0 ? -1 : split; }

    /** Das Zeitraster, in dem eine aufteilende Datumsspalte ihre Reihen bildet (Vorgabe: je Jahr). */
    public ChartBucket getSplitBucket() { return splitBucket; }
    public void setSplitBucket(ChartBucket b) { this.splitBucket = b == null ? ChartBucket.JAHR : b; }

    /**
     * Index der Spalte, nach der das Diagramm in kleine Bilder zerfällt, oder
     * -1: je Wert dieser Spalte ein eigenes Diagramm mit denselben Kategorien und Reihen.
     */
    public int getFacet() { return facet; }
    public void setFacet(int facet) { this.facet = facet < 0 ? -1 : facet; }

    /** Das Zeitraster der Spalte der kleinen Bilder, wenn sie ein Datum ist (Vorgabe: je Jahr). */
    public ChartBucket getFacetBucket() { return facetBucket; }
    public void setFacetBucket(ChartBucket b) { this.facetBucket = b == null ? ChartBucket.JAHR : b; }

    /** {@code true}, wenn die Spalte eine der Zahlenspalten ist. */
    public boolean hasValue(int column) {
        for (int v : values) {
            if (v == column) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return kind + " " + category + " " + Arrays.toString(values) + " " + agg + " " + bucket + " " + basis + (bins > 0 ? " " + bins : "")
                + (split >= 0 ? " geteilt nach " + split + " " + splitBucket : "") + (facet >= 0 ? " Bilder nach " + facet + " " + facetBucket : "");
    }
}
