package com.dan.oradev.chart;

import com.dan.oradev.chart.ChartAdvisor.Role;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rechnet aus Zeilen die Zahlen eines Diagramms: gruppieren, verdichten,
 * ordnen, auf die lesbare Anzahl kürzen. Dieselbe Nachbearbeitung läuft über
 * Gruppen, die die Datenbank schon verdichtet hat.
 */
final class ChartCompute {

    static final String NULL_KEY = "(null)";
    static final String REST = "Übrige";
    static final String TOTAL = "Gesamt";
    static final String COUNT = "Anzahl";

    private ChartCompute() { }

    /** Der Zahlenwert einer Zelle; {@code NaN} bei NULL und allem, was keine endliche Zahl ist. */
    static double number(Cell cell) {
        if (cell == null || cell.isNull()) {
            return Double.NaN;
        }
        return number(cell.getText());
    }

    static double number(String text) {
        if (text == null) {
            return Double.NaN;
        }
        try {
            double d = Double.parseDouble(text.trim());
            return Double.isInfinite(d) ? Double.NaN : d;
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    /** Eine Zahl in der einen Schreibweise, in der Grid und Datenbank übereinkommen (0.50 und .5 werden 0.5). */
    static String canonical(String number) {
        String t = number.trim();
        try {
            BigDecimal b = new BigDecimal(t);
            return b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return t;
        }
    }

    /** Der Schlüssel, unter dem eine Zelle des Grids in ihre Kategorie fällt. */
    static String key(Cell cell, Role role, ChartBucket bucket) {
        return cell == null || cell.isNull() ? NULL_KEY : key(cell.getText(), role, bucket);
    }

    /** Derselbe Schlüssel für einen Text aus der Datenbank; {@code null} ist NULL. */
    static String key(String text, Role role, ChartBucket bucket) {
        if (text == null) {
            return NULL_KEY;
        }
        switch (role) {
            case DATUM:
                return bucket.cut(text);
            case ZAHL:
                return canonical(text);
            default:
                return text;
        }
    }

    /** Eine Kategorie während des Rechnens. */
    private static final class Group {
        final String key;
        final double[] sum;
        final double[] min;
        final double[] max;
        final int[] count;
        final double[] value;
        int rowCount;
        int[] rows = new int[2];
        int rowsLen;
        String label;

        Group(String key, int series) {
            this.key = key;
            sum = new double[series];
            min = new double[series];
            max = new double[series];
            count = new int[series];
            value = new double[series];
        }

        void row(int r) {
            if (rowsLen == rows.length) {
                rows = Arrays.copyOf(rows, rows.length * 2);
            }
            rows[rowsLen++] = r;
        }

        void accept(int s, double v) {
            if (count[s] == 0) {
                min[s] = v;
                max[s] = v;
            } else {
                min[s] = Math.min(min[s], v);
                max[s] = Math.max(max[s], v);
            }
            sum[s] += v;
            count[s]++;
        }

        void settle(ChartAgg agg, boolean counting) {
            for (int s = 0; s < value.length; s++) {
                switch (agg) {
                    case ANZAHL:
                        value[s] = counting ? rowCount : count[s];
                        break;
                    case MITTEL:
                        value[s] = count[s] == 0 ? 0 : sum[s] / count[s];
                        break;
                    case MINIMUM:
                        value[s] = count[s] == 0 ? 0 : min[s];
                        break;
                    case MAXIMUM:
                        value[s] = count[s] == 0 ? 0 : max[s];
                        break;
                    default:
                        value[s] = sum[s];
                        break;
                }
            }
        }
    }

    /**
     * Die Verdichtung, die für eine Vorgabe wirklich gilt: Ohne Zahlenspalte
     * wird immer gezählt, ein Streudiagramm verdichtet nie, ein Histogramm zählt.
     */
    static ChartAgg effectiveAgg(ChartSpec spec) {
        if (spec.getKind().isRowLevel()) {
            return ChartAgg.KEINE;
        }
        if (spec.getKind().isDistribution()) {
            return ChartAgg.ANZAHL;
        }
        return spec.getValues().length == 0 ? ChartAgg.ANZAHL : spec.getAgg();
    }

    /** Der Wert einer Zelle als Dezimalzahl; {@code null} bei NULL und allem, was keine endliche Zahl ist. */
    static BigDecimal decimal(Cell cell) {
        return cell == null || cell.isNull() ? null : decimal(cell.getText());
    }

    static BigDecimal decimal(String text) {
        if (text == null) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException ex) {
            // BINARY_DOUBLE kennt Schreibweisen, die BigDecimal nicht liest
            double d = number(text);
            return Double.isNaN(d) || Double.isInfinite(d) ? null : BigDecimal.valueOf(d);
        }
    }

    // ------------------------------------------------------------------ Histogramm

    static final int BINS_MIN = 5;
    static final int BINS_MAX = 40;

    /** So viele Klassen passen zu einer Zahl von Werten (Regel von Sturges, zwischen 5 und 40). */
    static int suggestBins(long values) {
        if (values <= 1) {
            return BINS_MIN;
        }
        return Math.max(BINS_MIN, Math.min(BINS_MAX, (int) Math.ceil(Math.log(values) / Math.log(2)) + 1));
    }

    /** Die fertigen Zahlen eines Histogramms aus Klassen und der Zahl der Werte je Klasse. */
    static ChartData histogram(ResultCursor cursor, ChartSpec spec, ChartBins bins, double[] counts, int[][] rows, long nulls) {
        int n = bins.getCount();
        String[] categories = new String[n];
        for (int i = 0; i < n; i++) {
            categories[i] = bins.label(i);
        }
        String name = cursor.getColumns().get(bins.getColumn()).getName();
        ChartData data = new ChartData(spec.copy(), "Verteilung von " + name, name, categories, null, new String[] {COUNT},
                new double[][] {counts}, rows, n, false, false);
        data.setBins(bins);
        double all = 0;
        for (double c : counts) {
            all += c;
        }
        data.setNote((all > 0 ? n + (n == 1 ? " Klasse" : " Klassen") + " der Breite " + ChartBins.plain(bins.getStep())
                : "kein Wert in der Spalte") + (nulls > 0 ? ", " + nulls + (nulls == 1 ? " Zeile" : " Zeilen") + " ohne Wert" : ""));
        return data;
    }

    /** Das Histogramm einer Spalte, in der die Datenbank keinen einzigen Wert gefunden hat. */
    static ChartData histogramWithoutValues(ResultCursor cursor, ChartSpec spec, long nulls) {
        ChartBins bins = ChartBins.over(spec.getValues()[0], BigDecimal.ZERO, BigDecimal.ZERO, BINS_MIN, Double.NaN);
        ChartData data = histogram(cursor, spec, bins, new double[bins.getCount()], new int[bins.getCount()][0], nulls);
        data.setFromDatabase(true);
        return data;
    }

    /**
     * Histogramm aus geladenen Zeilen.
     *
     * @param subset die Zeilen, die zählen; {@code null}: alle geladenen
     */
    static ChartData histogramFromRows(ResultCursor cursor, int[] subset, ChartSpec spec) {
        int column = spec.getValues()[0];
        int total = subset == null ? cursor.getRowCount() : subset.length;
        BigDecimal[] v = new BigDecimal[total];
        BigDecimal min = null;
        BigDecimal max = null;
        double sum = 0;
        int have = 0;
        for (int i = 0; i < total; i++) {
            v[i] = decimal(cursor.getRow(subset == null ? i : subset[i])[column]);
            if (v[i] != null) {
                min = min == null || v[i].compareTo(min) < 0 ? v[i] : min;
                max = max == null || v[i].compareTo(max) > 0 ? v[i] : max;
                sum += v[i].doubleValue();
                have++;
            }
        }
        if (have == 0) {
            min = BigDecimal.ZERO;
            max = BigDecimal.ZERO;
        }
        ChartBins bins = ChartBins.over(column, min, max, spec.getBins() > 0 ? spec.getBins() : suggestBins(have),
                have == 0 ? Double.NaN : sum / have);
        int n = bins.getCount();
        double[] counts = new double[n];
        int[][] rows = new int[n][4];
        int[] len = new int[n];
        for (int i = 0; i < total; i++) {
            int b = bins.indexOf(v[i]);
            if (b < 0) {
                continue;
            }
            counts[b]++;
            if (len[b] == rows[b].length) {
                rows[b] = Arrays.copyOf(rows[b], len[b] * 2);
            }
            rows[b][len[b]++] = subset == null ? i : subset[i];
        }
        for (int b = 0; b < n; b++) {
            rows[b] = Arrays.copyOf(rows[b], len[b]);
            Arrays.sort(rows[b]);
        }
        return histogram(cursor, spec, bins, counts, rows, total - have);
    }

    /**
     * Histogramm aus dem, was die Datenbank gezählt hat: je Zeile die Nummer
     * der Klasse und die Zahl der Werte darin. Die geladenen Zeilen des Grids
     * finden ihre Klasse selbst.
     */
    static ChartData histogramFromGroups(ResultCursor cursor, ChartSpec spec, ChartBins bins, List<String[]> dbRows, long nulls) {
        double[] counts = new double[bins.getCount()];
        for (String[] row : dbRows) {
            double k = number(row[0]);
            double c = row.length > 1 ? number(row[1]) : Double.NaN;
            int b = Double.isNaN(k) ? -1 : (int) Math.round(k);
            if (b >= 0 && b < counts.length && !Double.isNaN(c)) {
                counts[b] += c;
            }
        }
        int[][] rows = new int[counts.length][0];
        ChartData data = histogram(cursor, spec, bins, counts, rows, nulls);
        data.setFromDatabase(true);
        data.attach(cursor);
        return data;
    }

    /**
     * Rechnet aus geladenen Zeilen.
     *
     * @param subset die Zeilen, die zählen; {@code null}: alle geladenen
     */
    static ChartData fromRows(ResultCursor cursor, int[] subset, ChartSpec spec) {
        int total = subset == null ? cursor.getRowCount() : subset.length;
        int cat = spec.getCategory();
        Role role = cat < 0 ? Role.TEXT : ChartAdvisor.role(cursor.getColumns().get(cat));
        int[] vals = spec.getValues();
        boolean counting = vals.length == 0;
        int ns = counting ? 1 : vals.length;
        ChartAgg agg = effectiveAgg(spec);
        boolean single = agg == ChartAgg.KEINE;
        boolean scatter = spec.getKind().isRowLevel();
        int skipped = 0;
        List<Group> groups = new ArrayList<Group>();
        Map<String, Group> byKey = new LinkedHashMap<String, Group>();
        for (int i = 0; i < total; i++) {
            int r = subset == null ? i : subset[i];
            Cell[] row = cursor.getRow(r);
            if (scatter && missing(row, vals)) {
                // ein Punkt braucht beide Zahlen
                skipped++;
                continue;
            }
            String key = cat < 0 ? (single ? String.valueOf(r + 1) : TOTAL) : key(row[cat], role, spec.getBucket());
            Group g = single ? null : byKey.get(key);
            if (g == null) {
                g = new Group(key, ns);
                groups.add(g);
                if (!single) {
                    byKey.put(key, g);
                }
            }
            g.row(r);
            g.rowCount++;
            for (int s = 0; s < vals.length; s++) {
                double v = number(row[vals[s]]);
                if (!Double.isNaN(v)) {
                    g.accept(s, v);
                }
            }
        }
        for (Group g : groups) {
            g.settle(agg, counting);
        }
        ChartData data = finish(cursor, spec, groups, !single);
        if (scatter && skipped > 0) {
            data.setNote((data.getNote().isEmpty() ? "" : data.getNote() + ", ") + skipped
                    + (skipped == 1 ? " Zeile" : " Zeilen") + " ohne Wert ausgelassen");
        }
        return data;
    }

    private static boolean missing(Cell[] row, int[] vals) {
        for (int v : vals) {
            if (Double.isNaN(number(row[v]))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Übernimmt Gruppen, die die Datenbank verdichtet hat (Schlüssel und je
     * Reihe ein Wert), und hängt die schon geladenen Zeilen des Grids an ihre Kategorie.
     */
    static ChartData fromGroups(ResultCursor cursor, ChartSpec spec, List<String[]> dbRows) {
        int cat = spec.getCategory();
        Role role = cat < 0 ? Role.TEXT : ChartAdvisor.role(cursor.getColumns().get(cat));
        int ns = Math.max(1, spec.getValues().length);
        List<Group> groups = new ArrayList<Group>();
        Map<String, Group> byKey = new LinkedHashMap<String, Group>();
        for (String[] row : dbRows) {
            String key = cat < 0 ? TOTAL : key(row[0], role, spec.getBucket());
            Group g = byKey.get(key);
            if (g == null) {
                g = new Group(key, ns);
                groups.add(g);
                byKey.put(key, g);
            }
            for (int s = 0; s < ns; s++) {
                double v = 1 + s < row.length ? number(row[1 + s]) : Double.NaN;
                g.value[s] += Double.isNaN(v) ? 0 : v;
            }
        }
        ChartData data = finish(cursor, spec, groups, true);
        data.setFromDatabase(true);
        data.attach(cursor);
        return data;
    }

    private static String label(String key) {
        String t = key == null ? "" : key.trim();
        int nl = t.indexOf('\n');
        t = nl < 0 ? t : t.substring(0, nl).trim() + " …";
        return t.isEmpty() ? "(leer)" : t;
    }

    /** @param keyed {@code true}: Jede Gruppe steht für alle Zeilen mit ihrem Schlüssel */
    private static ChartData finish(ResultCursor cursor, final ChartSpec spec, List<Group> groups, boolean keyed) {
        int cat = spec.getCategory();
        Role role = cat < 0 ? Role.TEXT : ChartAdvisor.role(cursor.getColumns().get(cat));
        ChartAgg agg = effectiveAgg(spec);
        int[] vals = spec.getValues();
        int all = groups.size();

        // ordnen
        boolean ascending = false;
        if (agg != ChartAgg.KEINE && cat >= 0) {
            String[] keys = new String[groups.size()];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = groups.get(i).key;
            }
            if (role == Role.DATUM || (role == Role.TEXT && ChartAdvisor.timeLike(keys))) {
                ascending = true;
                Collections.sort(groups, new Comparator<Group>() {
                    @Override
                    public int compare(Group a, Group b) {
                        boolean an = NULL_KEY.equals(a.key);
                        boolean bn = NULL_KEY.equals(b.key);
                        return an != bn ? (an ? 1 : -1) : a.key.compareTo(b.key);
                    }
                });
            } else if (role == Role.ZAHL) {
                ascending = true;
                Collections.sort(groups, new Comparator<Group>() {
                    @Override
                    public int compare(Group a, Group b) {
                        double x = number(a.key);
                        double y = number(b.key);
                        boolean an = Double.isNaN(x);
                        boolean bn = Double.isNaN(y);
                        return an || bn ? (an == bn ? 0 : an ? 1 : -1) : Double.compare(x, y);
                    }
                });
            } else {
                Collections.sort(groups, new Comparator<Group>() {
                    @Override
                    public int compare(Group a, Group b) {
                        return Double.compare(b.value[0], a.value[0]);
                    }
                });
            }
        }

        // kürzen
        int limit = spec.getKind().getLimit();
        boolean rest = false;
        String cut = "";
        if (all > limit) {
            if (agg == ChartAgg.KEINE) {
                groups = new ArrayList<Group>(groups.subList(0, limit));
                cut = "die ersten " + limit + " von " + all + " Zeilen";
            } else if (ascending) {
                groups = new ArrayList<Group>(groups.subList(all - limit, all));
                cut = "die letzten " + limit + " von " + all;
            } else if (agg.isAdditive()) {
                List<Group> top = new ArrayList<Group>(groups.subList(0, limit - 1));
                Group r = new Group(REST, groups.get(0).value.length);
                for (Group g : groups.subList(limit - 1, all)) {
                    for (int s = 0; s < r.value.length; s++) {
                        r.value[s] += g.value[s];
                    }
                    for (int i = 0; i < g.rowsLen; i++) {
                        r.row(g.rows[i]);
                    }
                }
                r.label = REST + " (" + (all - limit + 1) + ")";
                top.add(r);
                groups = top;
                rest = true;
                cut = "die größten " + (limit - 1) + " von " + all + ", der Rest zusammengefasst";
            } else {
                groups = new ArrayList<Group>(groups.subList(0, limit));
                cut = "die größten " + limit + " von " + all;
            }
        }

        // beschriften
        boolean midnight = role == Role.DATUM && spec.getBucket() == ChartBucket.OHNE && !groups.isEmpty();
        for (Group g : groups) {
            midnight = midnight && (g.key.endsWith(" 00:00:00") || NULL_KEY.equals(g.key));
        }
        for (Group g : groups) {
            if (g.label == null) {
                g.label = midnight && g.key.length() > 10 ? g.key.substring(0, 10) : label(g.key);
            }
        }

        int n = groups.size();
        int ns = Math.max(1, vals.length);
        String[] categories = new String[n];
        String[] keys = keyed ? new String[n] : null;
        double[][] values = new double[ns][n];
        int[][] rows = new int[n][];
        boolean negatives = false;
        for (int c = 0; c < n; c++) {
            Group g = groups.get(c);
            categories[c] = g.label;
            if (keyed && !(rest && c == n - 1)) {
                keys[c] = g.key;
            }
            rows[c] = Arrays.copyOf(g.rows, g.rowsLen);
            Arrays.sort(rows[c]);
            for (int s = 0; s < ns; s++) {
                values[s][c] = g.value[s];
                negatives |= g.value[s] < 0;
            }
        }
        String[] series = new String[ns];
        StringBuilder names = new StringBuilder();
        for (int s = 0; s < ns; s++) {
            series[s] = vals.length == 0 ? COUNT : cursor.getColumns().get(vals[s]).getName();
            names.append(s == 0 ? "" : ", ").append(series[s]);
        }
        String catName = cat < 0 ? "" : cursor.getColumns().get(cat).getName();
        String per;
        if (cat < 0) {
            per = agg == ChartAgg.KEINE ? " je Zeile" : "";
        } else if (role == Role.DATUM && spec.getBucket() != ChartBucket.OHNE) {
            per = " " + spec.getBucket().getLabel() + " (" + catName + ")";
        } else {
            per = " je " + catName;
        }
        String title = vals.length == 0 ? COUNT + per
                : (agg == ChartAgg.KEINE ? "" : agg.getLabel() + " ") + names + per;
        if (spec.getKind().isRowLevel() && vals.length >= 2) {
            title = series[1] + " gegen " + series[0] + (cat < 0 ? "" : " nach " + catName);
        } else if (spec.getKind().isRowLevel() && vals.length == 1) {
            title = series[0] + " je Zeile" + (cat < 0 ? "" : " nach " + catName);
        }
        ChartData data = new ChartData(spec.copy(), title, catName, categories, keys, series, values, rows, all, rest, negatives);
        data.setNote(cut);
        return data;
    }
}
