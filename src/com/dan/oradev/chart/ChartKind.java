package com.dan.oradev.chart;

/** Die Arten, in denen die Diagramm-Ansicht ein Ergebnis zeigt. */
public enum ChartKind {

    /** Balken je Kategorie, mehrere Zahlenspalten nebeneinander. */
    BALKEN("Balken", 24, 4),
    /** Weiche Kurven über eine geordnete Achse, in der Regel die Zeit. */
    KURVE("Kurve", 366, 4),
    /** Lichtbrechung am Prisma: Der Anteil jeder Kategorie ist die Breite ihres Strahls. */
    PRISMA("Prisma", 9, 1),
    /** Ring aus Segmenten, Anteil je Kategorie. */
    KREIS("Kreis", 9, 1),
    /** Zwei Zahlen zur selben Sache: die erste über, die zweite unter der Wasserlinie. */
    EISBERG("Eisberg", 9, 2);

    private final String label;
    private final int limit;
    private final int maxSeries;

    ChartKind(String label, int limit, int maxSeries) {
        this.label = label;
        this.limit = limit;
        this.maxSeries = maxSeries;
    }

    public String getLabel() { return label; }

    /** So viele Kategorien zeigt die Art höchstens; was darüber liegt, wird zusammengefasst oder abgeschnitten. */
    public int getLimit() { return limit; }

    /** So viele Zahlenspalten kann die Art nebeneinander zeigen. */
    public int getMaxSeries() { return maxSeries; }

    /** {@code true}: Die Art zeigt Anteile an einem Ganzen und kann mit negativen Werten nichts anfangen. */
    public boolean isShare() {
        return this == PRISMA || this == KREIS;
    }

    @Override
    public String toString() {
        return label;
    }
}
