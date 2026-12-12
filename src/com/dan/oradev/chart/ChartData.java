package com.dan.oradev.chart;

import com.dan.oradev.chart.ChartAdvisor.Role;
import com.dan.oradev.sql.ResultCursor;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Die fertigen Zahlen eines Diagramms: Kategorien, Reihen und zu jeder
 * Kategorie die Zeilen des Grids, aus denen sie stammt. Über diese Zeilen
 * hängen Diagramm, Grid und Karte aneinander.
 */
public final class ChartData {

    private final ChartSpec spec;
    private String title;
    private final String categoryName;
    private final String[] categories;
    private final String[] series;
    private final double[][] values;
    private final String[] keys;
    private int[][] rows;
    private final int groups;
    private final boolean rest;
    private final boolean negatives;
    private String note = "";
    private Map<Integer, Integer> rowIndex;

    private boolean database;
    private ChartBins bins;
    private String splitName = "";
    private String[] seriesKeys;
    private java.util.List<ChartData> panels;
    private java.util.List<String> panelNames;
    private String facetName = "";
    private String facetText = "";
    private double scaleMin;
    private double scaleMax;
    private double scaleTotal;
    private String facetKey;
    private java.util.Set<String> facetShown;
    private int facetColumn = -1;

    /**
     * @param keys je Kategorie der Schlüssel, unter dem Zeilen in sie fallen; {@code null} für den Rest
     *             und für Kategorien, die genau eine Zeile sind
     */
    ChartData(ChartSpec spec, String title, String categoryName, String[] categories, String[] keys, String[] series,
              double[][] values, int[][] rows, int groups, boolean rest, boolean negatives) {
        this.keys = keys;
        this.spec = spec;
        this.title = title;
        this.categoryName = categoryName;
        this.categories = categories;
        this.series = series;
        this.values = values;
        this.rows = rows;
        this.groups = groups;
        this.rest = rest;
        this.negatives = negatives;
    }

    /** Die Vorgabe, aus der diese Zahlen entstanden sind. */
    public ChartSpec getSpec() { return spec; }

    /** Überschrift, etwa „Summe LENGTH_METERS je STREET_NAME". */
    public String getTitle() { return title; }

    void setTitle(String title) { this.title = title == null ? "" : title; }

    public String getCategoryName() { return categoryName; }

    /**
     * Name der Spalte, die die Werte in Reihen aufgeteilt hat, oder leer. Dann
     * sind die Reihen die Werte dieser Spalte und die Zahlen eine Kreuztabelle.
     */
    public String getSplitName() { return splitName; }

    void setSplitName(String splitName) { this.splitName = splitName == null ? "" : splitName; }

    /** {@code true}: Die Reihen sind die Werte einer aufteilenden Spalte. */
    public boolean isSplit() { return !splitName.isEmpty(); }

    /**
     * Je Reihe der Schlüssel, unter dem Werte in sie fallen: bei einer
     * Kreuztabelle der Wert der aufteilenden Spalte ({@code null} für den Rest),
     * sonst der Name der Zahlenspalte.
     */
    public String[] getSeriesKeys() { return seriesKeys == null ? series.clone() : seriesKeys.clone(); }

    void setSeriesKeys(String[] keys) { this.seriesKeys = keys == null ? null : keys.clone(); }

    /** Je Kategorie der Schlüssel; {@code null} für den Rest. */
    String[] getKeys() { return keys == null ? null : keys.clone(); }

    // ------------------------------------------------------------------ kleine Bilder

    /** {@code true}: Das Diagramm zerfällt in kleine Bilder ({@link #getPanels()}). */
    public boolean hasPanels() { return panels != null && !panels.isEmpty(); }

    /** Die kleinen Bilder, je Wert der Spalte eines; leer ohne. Alle haben Kategorien und Reihen dieses Diagramms. */
    public java.util.List<ChartData> getPanels() {
        return panels == null ? java.util.Collections.<ChartData>emptyList() : java.util.Collections.unmodifiableList(panels);
    }

    /** Die Beschriftungen der kleinen Bilder (Wert der Spalte, „Übrige (n)"). */
    public java.util.List<String> getPanelNames() {
        return panelNames == null ? java.util.Collections.<String>emptyList() : java.util.Collections.unmodifiableList(panelNames);
    }

    /** Name der Spalte der kleinen Bilder oder leer. */
    public String getFacetName() { return facetName; }

    /** Bei einem kleinen Bild: „SPALTE = Wert", sonst leer. */
    public String getFacetText() { return facetText; }

    /** Gemeinsamer Maßstab der kleinen Bilder: kleinster Wert (0 oder darunter). */
    public double getScaleMin() { return scaleMin; }

    /** Gemeinsamer Maßstab der kleinen Bilder: größter Wert. */
    public double getScaleMax() { return scaleMax; }

    /**
     * Gemeinsamer Maßstab der kleinen Bilder für Darstellungen, die die
     * ersten beiden Reihen je Kategorie aufeinanderlegen (Eisberg): größte
     * Summe ihrer positiven Werte.
     */
    public double getScaleTotal() { return scaleTotal; }

    void setPanels(java.util.List<ChartData> panels, java.util.List<String> names, String facetName, int facetColumn,
                   double min, double max) {
        this.panels = new java.util.ArrayList<ChartData>(panels);
        this.panelNames = new java.util.ArrayList<String>(names);
        this.facetName = facetName == null ? "" : facetName;
        this.facetColumn = facetColumn;
        this.scaleMin = min;
        this.scaleMax = max;
        double total = 0;
        for (ChartData p : panels) {
            for (int c = 0; c < p.getCategoryCount(); c++) {
                double t = 0;
                for (int s = 0; s < Math.min(2, p.getSeriesCount()); s++) {
                    t += Math.max(0, p.getValue(s, c));
                }
                total = Math.max(total, t);
            }
        }
        this.scaleTotal = total;
    }

    /**
     * Macht aus diesen Zahlen ein kleines Bild: welche Zeilen dazugehören
     * (Schlüssel der Spalte; {@code null}: alle, deren Schlüssel nicht unter {@code shown} ist).
     */
    void markPanel(String text, int column, String key, java.util.Set<String> shown) {
        this.facetText = text == null ? "" : text;
        this.facetColumn = column;
        this.facetKey = key;
        this.facetShown = shown;
    }

    public int getCategoryCount() { return categories.length; }

    public String getCategory(int index) { return categories[index]; }

    public String[] getCategories() { return categories.clone(); }

    public int getSeriesCount() { return series.length; }

    public String getSeriesName(int series) { return this.series[series]; }

    /** Die Werte einer Reihe, einer je Kategorie. */
    public double[] getValues(int series) { return values[series].clone(); }

    public double getValue(int series, int category) { return values[series][category]; }

    /** Zeilen des Grids, die zu einer Kategorie gehören; leer, wenn keine von ihnen geladen ist. */
    public int[] getRows(int category) {
        return category >= 0 && category < rows.length ? rows[category].clone() : new int[0];
    }

    /** So viele Kategorien hatte das Ergebnis, bevor gekürzt wurde. */
    public int getGroups() { return groups; }

    /** {@code true}: Die letzte Kategorie fasst alle nicht einzeln gezeigten zusammen. */
    public boolean hasRest() { return rest; }

    /** {@code true}: Es kommen negative Werte vor (Anteile zeigen sie als null). */
    public boolean hasNegatives() { return negatives; }

    /** Was unter dem Diagramm steht: woher die Zahlen kommen und was gekürzt wurde. */
    public String getNote() { return note; }

    void setNote(String note) { this.note = note == null ? "" : note; }

    /** Die Klassen eines Histogramms; {@code null} bei allen anderen Arten. */
    public ChartBins getBins() { return bins; }

    void setBins(ChartBins bins) { this.bins = bins; }

    /** {@code true}: Die Zahlen hat die Datenbank verdichtet; sie stehen für das ganze Ergebnis. */
    public boolean isFromDatabase() { return database; }

    void setFromDatabase(boolean database) { this.database = database; }

    /**
     * Hängt die geladenen Zeilen eines Ergebnisses an ihre Kategorien. Nötig
     * für Zahlen aus der Datenbank und immer dann, wenn das Grid Zeilen
     * nachgeladen hat. Zeilen, deren Kategorie nicht einzeln gezeigt wird,
     * fallen in den Rest, wenn es einen gibt.
     */
    void attach(ResultCursor cursor) {
        if (hasPanels()) {
            for (ChartData p : panels) {
                p.attach(cursor);
            }
        }
        if (bins != null) {
            attachBins(cursor);
            return;
        }
        int cat = spec.getCategory();
        if (cat < 0 || keys == null) {
            return;
        }
        Role role = ChartAdvisor.role(cursor.getColumns().get(cat));
        Map<String, Integer> byKey = new HashMap<String, Integer>();
        for (int c = 0; c < keys.length; c++) {
            if (keys[c] != null) {
                byKey.put(keys[c], Integer.valueOf(c));
            }
        }
        int restIndex = rest ? categories.length - 1 : -1;
        int[][] next = new int[categories.length][];
        int[] len = new int[categories.length];
        for (int c = 0; c < next.length; c++) {
            next[c] = new int[4];
        }
        ChartBucket fb = spec.getFacetBucket();
        Role facetRole = facetColumn < 0 || facetText.isEmpty() ? null : ChartAdvisor.role(cursor.getColumns().get(facetColumn));
        for (int r = 0; r < cursor.getRowCount(); r++) {
            if (facetRole != null) {
                // ein kleines Bild nimmt nur die Zeilen seines Werts
                String fk = ChartCompute.key(cursor.getRow(r)[facetColumn], facetRole, fb);
                if (facetKey != null ? !facetKey.equals(fk) : facetShown != null && facetShown.contains(fk)) {
                    continue;
                }
            }
            Integer hit = byKey.get(ChartCompute.key(cursor.getRow(r)[cat], role, spec.getBucket()));
            int c = hit != null ? hit.intValue() : restIndex;
            if (c < 0) {
                continue;
            }
            if (len[c] == next[c].length) {
                next[c] = Arrays.copyOf(next[c], len[c] * 2);
            }
            next[c][len[c]++] = r;
        }
        for (int c = 0; c < next.length; c++) {
            next[c] = Arrays.copyOf(next[c], len[c]);
        }
        rows = next;
        rowIndex = null;
    }

    private void attachBins(ResultCursor cursor) {
        int[][] next = new int[categories.length][];
        int[] len = new int[categories.length];
        for (int c = 0; c < next.length; c++) {
            next[c] = new int[4];
        }
        for (int r = 0; r < cursor.getRowCount(); r++) {
            int c = bins.indexOf(ChartCompute.decimal(cursor.getRow(r)[bins.getColumn()]));
            if (c < 0 || c >= next.length) {
                continue;
            }
            if (len[c] == next[c].length) {
                next[c] = Arrays.copyOf(next[c], len[c] * 2);
            }
            next[c][len[c]++] = r;
        }
        for (int c = 0; c < next.length; c++) {
            next[c] = Arrays.copyOf(next[c], len[c]);
        }
        rows = next;
        rowIndex = null;
    }

    /** Die Kategorie, zu der eine Zeile des Grids gehört, oder -1. */
    public int categoryOfRow(int row) {
        if (rowIndex == null) {
            rowIndex = new HashMap<Integer, Integer>();
            for (int c = 0; c < rows.length; c++) {
                for (int r : rows[c]) {
                    if (!rowIndex.containsKey(Integer.valueOf(r))) {
                        rowIndex.put(Integer.valueOf(r), Integer.valueOf(c));
                    }
                }
            }
        }
        Integer c = rowIndex.get(Integer.valueOf(row));
        return c == null ? -1 : c.intValue();
    }

    /** Die Kategorie mit diesem Text oder -1. */
    public int indexOf(String category) {
        for (int i = 0; i < categories.length; i++) {
            if (categories[i].equals(category)) {
                return i;
            }
        }
        return -1;
    }

    /** Der größte Wert über alle Reihen; 0 bei leeren Daten. */
    public double max() {
        double m = 0;
        for (double[] s : values) {
            for (double v : s) {
                m = Math.max(m, v);
            }
        }
        return m;
    }
}
