package com.dan.oradev.chart;

import com.dan.oradev.chart.ChartAdvisor.Role;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Kleine Bilder: Eine weitere Spalte zerlegt ein Diagramm in je ein Bild je
 * Wert. Alle Bilder haben die Kategorien und Reihen des ganzen Diagramms
 * (fehlt ein Wert, steht 0 da) und einen gemeinsamen Maßstab. Höchstens
 * {@link ChartKind#MAX_FACETS}; mehr Werte fallen bei Summe und Anzahl unter
 * „Übrige", sonst bleiben die größten bzw. letzten.
 */
final class ChartFacets {

    private ChartFacets() { }

    /** Die Vorgabe ohne kleine Bilder: Sie rechnet das ganze Diagramm und jedes einzelne Bild. */
    static ChartSpec base(ChartSpec spec) {
        ChartSpec b = spec.copy();
        b.setFacet(-1);
        return b;
    }

    /** Ein Wert der Spalte mit den Zahlen seines Bildes (noch nicht ausgerichtet). */
    private static final class Part {
        final String key;
        ChartData data;
        int[] rows;
        double size;

        Part(String key) {
            this.key = key;
        }
    }

    /** Aus geladenen Zeilen. @param subset die Zeilen, die zählen; {@code null}: alle geladenen */
    static ChartData fromRows(ResultCursor cursor, int[] subset, ChartSpec spec) {
        int facet = ChartCompute.effectiveFacet(cursor, spec);
        ChartSpec base = base(spec);
        ChartData whole = ChartCompute.fromRows(cursor, subset, base);
        Role role = ChartAdvisor.role(cursor.getColumns().get(facet));
        Map<String, List<Integer>> byKey = new LinkedHashMap<String, List<Integer>>();
        int total = subset == null ? cursor.getRowCount() : subset.length;
        for (int i = 0; i < total; i++) {
            int r = subset == null ? i : subset[i];
            Cell c = cursor.getRow(r)[facet];
            String k = ChartCompute.key(c, role, spec.getFacetBucket());
            List<Integer> l = byKey.get(k);
            if (l == null) {
                l = new ArrayList<Integer>();
                byKey.put(k, l);
            }
            l.add(Integer.valueOf(r));
        }
        List<Part> parts = new ArrayList<Part>();
        for (Map.Entry<String, List<Integer>> e : byKey.entrySet()) {
            Part p = new Part(e.getKey());
            p.rows = toArray(e.getValue());
            p.data = ChartCompute.fromRows(cursor, p.rows, base, false);
            p.size = size(p.data);
            parts.add(p);
        }
        return assemble(cursor, spec, facet, role, whole, parts, new RestMaker() {
            @Override
            public ChartData make(List<Part> rest) {
                List<Integer> rows = new ArrayList<Integer>();
                for (Part p : rest) {
                    for (int r : p.rows) {
                        rows.add(Integer.valueOf(r));
                    }
                }
                int[] all = toArray(rows);
                java.util.Arrays.sort(all);
                return ChartCompute.fromRows(cursor, all, base, false);
            }
        }, false);
    }

    /**
     * Aus Gruppen der Datenbank.
     *
     * @param whole  die Antwort auf {@link ChartSql#wrap} für die Vorgabe ohne kleine Bilder
     * @param groups die Antwort auf {@link ChartSql#wrapFacets}: der Schlüssel der Spalte der Bilder steht an
     *               letzter Schlüsselstelle (nach K bzw. K2), danach die Werte
     */
    static ChartData fromGroups(ResultCursor cursor, ChartSpec spec, List<String[]> whole, List<String[]> groups) {
        int facet = ChartCompute.effectiveFacet(cursor, spec);
        final ChartSpec base = base(spec);
        ChartData all = ChartCompute.fromGroups(cursor, base, whole);
        Role role = ChartAdvisor.role(cursor.getColumns().get(facet));
        final int at = ChartCompute.effectiveSplit(cursor, base) >= 0 ? 2 : 1;
        final Map<String, List<String[]>> byKey = new LinkedHashMap<String, List<String[]>>();
        for (String[] row : groups) {
            String k = ChartCompute.key(row.length > at ? row[at] : null, role, spec.getFacetBucket());
            List<String[]> l = byKey.get(k);
            if (l == null) {
                l = new ArrayList<String[]>();
                byKey.put(k, l);
            }
            // ohne den Schlüssel der Bilder sieht die Zeile aus wie eine Antwort auf wrap()
            String[] rest = new String[row.length - 1];
            for (int i = 0, j = 0; i < row.length; i++) {
                if (i != at) {
                    rest[j++] = row[i];
                }
            }
            l.add(rest);
        }
        List<Part> parts = new ArrayList<Part>();
        for (Map.Entry<String, List<String[]>> e : byKey.entrySet()) {
            Part p = new Part(e.getKey());
            p.data = ChartCompute.fromGroups(cursor, base, e.getValue(), false);
            p.size = size(p.data);
            parts.add(p);
        }
        ChartData out = assemble(cursor, spec, facet, role, all, parts, new RestMaker() {
            @Override
            public ChartData make(List<Part> rest) {
                List<String[]> rows = new ArrayList<String[]>();
                for (Part p : rest) {
                    rows.addAll(byKey.get(p.key));
                }
                return ChartCompute.fromGroups(cursor, base, rows, false);
            }
        }, true);
        out.setFromDatabase(true);
        out.attach(cursor);
        return out;
    }

    private interface RestMaker {
        ChartData make(List<Part> rest);
    }

    private static int[] toArray(List<Integer> l) {
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = l.get(i).intValue();
        }
        return a;
    }

    /** Größe eines Bildes zum Ordnen: Summe seiner Werte. */
    private static double size(ChartData d) {
        double s = 0;
        for (int i = 0; i < d.getSeriesCount(); i++) {
            for (double v : d.getValues(i)) {
                s += v;
            }
        }
        return s;
    }

    private static ChartData assemble(ResultCursor cursor, ChartSpec spec, int facet, Role role, ChartData whole,
                                      List<Part> parts, RestMaker restMaker, boolean database) {
        ChartAgg agg = ChartCompute.effectiveAgg(spec);
        String facetName = cursor.getColumns().get(facet).getName();
        List<String> keys = new ArrayList<String>();
        for (Part p : parts) {
            keys.add(p.key);
        }
        boolean ascending = role == Role.DATUM || role == Role.ZAHL
                || (role == Role.TEXT && ChartAdvisor.timeLike(keys.toArray(new String[0])));
        if (role == Role.ZAHL) {
            Collections.sort(parts, new Comparator<Part>() {
                @Override
                public int compare(Part a, Part b) {
                    double x = ChartCompute.number(a.key);
                    double y = ChartCompute.number(b.key);
                    boolean an = Double.isNaN(x);
                    boolean bn = Double.isNaN(y);
                    return an || bn ? (an == bn ? 0 : an ? 1 : -1) : Double.compare(x, y);
                }
            });
        } else if (ascending) {
            Collections.sort(parts, new Comparator<Part>() {
                @Override
                public int compare(Part a, Part b) {
                    boolean an = ChartCompute.NULL_KEY.equals(a.key);
                    boolean bn = ChartCompute.NULL_KEY.equals(b.key);
                    return an != bn ? (an ? 1 : -1) : a.key.compareTo(b.key);
                }
            });
        } else {
            Collections.sort(parts, new Comparator<Part>() {
                @Override
                public int compare(Part a, Part b) {
                    int bySize = Double.compare(b.size, a.size);
                    if (bySize != 0) {
                        return bySize;
                    }
                    boolean an = ChartCompute.NULL_KEY.equals(a.key);
                    boolean bn = ChartCompute.NULL_KEY.equals(b.key);
                    return an != bn ? (an ? 1 : -1) : a.key.compareTo(b.key);
                }
            });
        }
        int all = parts.size();
        int limit = ChartKind.MAX_FACETS;
        List<Part> shown = parts;
        List<Part> rest = new ArrayList<Part>();
        String cut = "";
        if (all > limit) {
            if (agg.isAdditive()) {
                shown = ascending ? new ArrayList<Part>(parts.subList(all - limit + 1, all)) : new ArrayList<Part>(parts.subList(0, limit - 1));
                rest = ascending ? new ArrayList<Part>(parts.subList(0, all - limit + 1)) : new ArrayList<Part>(parts.subList(limit - 1, all));
                cut = facetName + ": " + (ascending ? "die letzten " : "die größten ") + (limit - 1) + " von " + all
                        + ", der Rest unter „" + ChartCompute.REST + "“";
            } else {
                shown = ascending ? new ArrayList<Part>(parts.subList(all - limit, all)) : new ArrayList<Part>(parts.subList(0, limit));
                cut = facetName + ": " + (ascending ? "die letzten " : "die größten ") + limit + " von " + all;
            }
        }
        Set<String> shownKeys = new HashSet<String>();
        for (Part p : shown) {
            shownKeys.add(p.key);
        }
        boolean additive = agg.isAdditive();
        List<ChartData> panels = new ArrayList<ChartData>();
        List<String> names = new ArrayList<String>();
        for (Part p : shown) {
            ChartData a = align(p.data, whole, additive);
            String label = role == Role.DATUM ? spec.getFacetBucket().label(p.key) : p.key;
            label = ChartCompute.NULL_KEY.equals(p.key) ? ChartCompute.NULL_KEY : label;
            a.markPanel(facetName + " = " + label, facet, p.key, null);
            panels.add(a);
            names.add(label);
        }
        if (!rest.isEmpty()) {
            ChartData a = align(restMaker.make(rest), whole, additive);
            String label = ChartCompute.REST + " (" + rest.size() + ")";
            a.markPanel(facetName + " = " + label, facet, null, shownKeys);
            panels.add(a);
            names.add(label);
        }
        double min = 0;
        double max = 0;
        for (ChartData d : panels) {
            for (int s = 0; s < d.getSeriesCount(); s++) {
                for (double v : d.getValues(s)) {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
        }
        whole.setPanels(panels, names, facetName, facet, min, max);
        whole.setTitle(whole.getTitle() + ", in kleinen Bildern nach " + facetName
                + (role == Role.DATUM ? " (" + spec.getFacetBucket().getLabel() + ")" : ""));
        if (!cut.isEmpty()) {
            whole.setNote(whole.getNote().isEmpty() ? cut : whole.getNote() + "  ·  " + cut);
        }
        return whole;
    }

    /**
     * Richtet ein Bild auf die Kategorien und Reihen des ganzen Diagramms aus:
     * gleiche Reihenfolge, fehlende Werte 0, und was dort im Rest steckt
     * (Kategorie oder Reihe), wird hier ebenso zusammengezählt.
     */
    static ChartData align(ChartData part, ChartData whole, boolean additive) {
        String[] wKeys = whole.getKeys();
        String[] pKeys = part.getKeys();
        String[] wSeries = whole.getSeriesKeys();
        String[] pSeries = part.getSeriesKeys();
        int nc = whole.getCategoryCount();
        int ns = whole.getSeriesCount();
        Map<String, Integer> pc = new LinkedHashMap<String, Integer>();
        if (pKeys != null) {
            for (int i = 0; i < pKeys.length; i++) {
                if (pKeys[i] != null) {
                    pc.put(pKeys[i], Integer.valueOf(i));
                }
            }
        }
        Map<String, Integer> ps = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < pSeries.length; i++) {
            if (pSeries[i] != null) {
                ps.put(pSeries[i], Integer.valueOf(i));
            }
        }
        Set<String> wKeySet = new HashSet<String>();
        int restCat = -1;
        for (int c = 0; c < nc; c++) {
            if (wKeys != null && wKeys[c] != null) {
                wKeySet.add(wKeys[c]);
            } else {
                restCat = c;
            }
        }
        Set<String> wSeriesSet = new HashSet<String>();
        int restSeries = -1;
        for (int s = 0; s < ns; s++) {
            if (wSeries[s] != null) {
                wSeriesSet.add(wSeries[s]);
            } else {
                restSeries = s;
            }
        }
        // je Kategorie des Bildes: die Kategorie des Ganzen, in die sie fällt (oder -1)
        int[] catOf = new int[part.getCategoryCount()];
        for (int i = 0; i < catOf.length; i++) {
            String k = pKeys == null ? null : pKeys[i];
            int c = -1;
            if (k != null && wKeySet.contains(k)) {
                for (int j = 0; j < nc; j++) {
                    if (k.equals(wKeys[j])) {
                        c = j;
                        break;
                    }
                }
            } else if (additive) {
                c = restCat;
            }
            catOf[i] = c;
        }
        int[] seriesOf = new int[part.getSeriesCount()];
        for (int i = 0; i < seriesOf.length; i++) {
            String k = pSeries[i];
            int s = -1;
            if (k != null && wSeriesSet.contains(k)) {
                for (int j = 0; j < ns; j++) {
                    if (k.equals(wSeries[j])) {
                        s = j;
                        break;
                    }
                }
            } else if (additive) {
                s = restSeries;
            }
            seriesOf[i] = s;
        }
        double[][] values = new double[ns][nc];
        List<List<Integer>> rows = new ArrayList<List<Integer>>();
        for (int c = 0; c < nc; c++) {
            rows.add(new ArrayList<Integer>());
        }
        boolean negatives = false;
        for (int i = 0; i < catOf.length; i++) {
            int c = catOf[i];
            if (c < 0) {
                continue;
            }
            for (int r : part.getRows(i)) {
                rows.get(c).add(Integer.valueOf(r));
            }
            for (int j = 0; j < seriesOf.length; j++) {
                int s = seriesOf[j];
                if (s >= 0) {
                    values[s][c] += part.getValue(j, i);
                }
            }
        }
        int[][] rowArrays = new int[nc][];
        for (int c = 0; c < nc; c++) {
            rowArrays[c] = toArray(rows.get(c));
            java.util.Arrays.sort(rowArrays[c]);
            for (int s = 0; s < ns; s++) {
                negatives |= values[s][c] < 0;
            }
        }
        String[] series = new String[ns];
        for (int s = 0; s < ns; s++) {
            series[s] = whole.getSeriesName(s);
        }
        ChartData d = new ChartData(part.getSpec(), "", whole.getCategoryName(), whole.getCategories(), wKeys, series,
                values, rowArrays, part.getGroups(), whole.hasRest(), negatives);
        d.setSeriesKeys(wSeries);
        d.setSplitName(whole.getSplitName());
        d.setFromDatabase(part.isFromDatabase());
        return d;
    }
}
