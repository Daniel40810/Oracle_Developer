package com.dan.oradev.chart;

/** Die Arten, in denen die Diagramm-Ansicht ein Ergebnis zeigt. */
public enum ChartKind {

    /** Balken je Kategorie, mehrere Zahlenspalten nebeneinander. */
    BALKEN("Balken", 24, 4, 6),
    /** Weiche Kurven über eine geordnete Achse, in der Regel die Zeit. */
    KURVE("Kurve", 366, 4, 6),
    /** Lichtbrechung am Prisma: Der Anteil jeder Kategorie ist die Breite ihres Strahls. */
    PRISMA("Prisma", 9, 1, 0),
    /** Ring aus Segmenten, Anteil je Kategorie. */
    KREIS("Kreis", 9, 1, 0),
    /** Zwei Zahlen zur selben Sache: die erste über, die zweite unter der Wasserlinie. */
    EISBERG("Eisberg", 9, 2, 0),
    /** Jede Zeile ein Punkt: die erste Zahlenspalte nach rechts, die zweite nach oben. */
    STREUUNG("Streuung", 5000, 2, 0),
    /** Verteilung einer Zahlenspalte: wie viele Werte in welche Klasse fallen. */
    HISTOGRAMM("Histogramm", 60, 1, 0),
    /** Netz: je Kategorie eine Achse, je Reihe ein Vieleck. */
    RADAR("Radar", 12, 4, 6),
    /** Schwebende Blasen: die Fläche ist der Wert, gleiche Reihen ziehen sich an. */
    BLASEN("Blasen", 24, 3, 4),
    /** Gelände über einer Kreuztabelle: Kategorien nach rechts, Reihen nach hinten, der Wert ist die Höhe. */
    GELAENDE("Gelände", 60, 6, 40),
    /** Jede Zeile eine Kugel im Raum: drei Zahlenspalten, eine vierte färbt. */
    RAUM("Raum", 2000, 4, 0);

    private final String label;
    private final int limit;
    private final int maxSeries;
    private final int maxSplit;

    ChartKind(String label, int limit, int maxSeries, int maxSplit) {
        this.label = label;
        this.limit = limit;
        this.maxSeries = maxSeries;
        this.maxSplit = maxSplit;
    }

    public String getLabel() { return label; }

    /** So viele Kategorien zeigt die Art höchstens; was darüber liegt, wird zusammengefasst oder abgeschnitten. */
    public int getLimit() { return limit; }

    /** So viele Zahlenspalten kann die Art nebeneinander zeigen. */
    public int getMaxSeries() { return maxSeries; }

    /** {@code true}: Die Art zeigt Anteile an einem Ganzen und kann mit negativen Werten nichts anfangen. */
    public boolean isShare() {
        return this == PRISMA || this == KREIS || this == BLASEN;
    }

    /**
     * So viele Reihen entstehen höchstens, wenn eine zweite Spalte die Werte
     * aufteilt; 0: Die Art lässt sich nicht aufteilen.
     */
    public int getMaxSplit() { return maxSplit; }

    /** {@code true}: Eine zweite Spalte kann die Werte in Reihen aufteilen („Aufteilen"). */
    public boolean supportsSplit() {
        return maxSplit > 0;
    }

    /** So viele kleine Bilder zeigt die Ansicht höchstens (3 × 3); was darüber liegt, fällt unter „Übrige". */
    public static final int MAX_FACETS = 9;

    /**
     * {@code true}: Eine weitere Spalte kann das Diagramm in kleine Bilder
     * zerlegen. Nicht für Streuung und Raum (keine Verdichtung), Histogramm
     * (eigene Klassen) und Gelände (schon zwei Richtungen, ein 3D-Bild je Wert wäre zu schwer).
     */
    public boolean supportsFacets() {
        return !isRowLevel() && !isDistribution() && this != GELAENDE;
    }

    /** {@code true}: Jede Zeile des Ergebnisses ist ein eigener Punkt; verdichtet wird nicht. */
    public boolean isRowLevel() {
        return this == STREUUNG || this == RAUM;
    }

    /** So viele Zahlenspalten braucht die Art mindestens; fehlende nimmt die Ansicht selbst dazu. */
    public int getMinSeries() {
        return this == RAUM ? 3 : this == STREUUNG ? 2 : this == HISTOGRAMM ? 1 : 0;
    }

    /** {@code true}: Die Art teilt eine Zahlenspalte in Klassen und zählt; Kategorie und Verdichtung spielen keine Rolle. */
    public boolean isDistribution() {
        return this == HISTOGRAMM;
    }

    @Override
    public String toString() {
        return label;
    }
}
