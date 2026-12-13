package com.dan.oradev.text.bench;

import com.dan.oradev.chart.ChartBins;
import com.dan.oradev.sql.Sql;

import java.math.BigDecimal;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Facetten der Werkbank: Treffer je Wert eines SDATA-Abschnitts aus
 * {@code CTX_QUERY.RESULT_SET}, als Balken aufbereitet.
 *
 * <ul>
 *   <li>Text-Abschnitte (VARCHAR2, CHAR, RAW): je Wert ein Balken, die
 *       häufigsten zuerst, höchstens {@link #MAX_VALUES}; der Rest als „übrige“.</li>
 *   <li>Zahlen-Abschnitte (NUMBER): Klassen mit runden Grenzen wie die Klassen
 *       im Diagramm ({@link ChartBins}), aufsteigend; leere Klassen fallen weg.</li>
 *   <li>Datums-Abschnitte (DATE): Klassen nach Jahren (je nach Spanne 1, 10 oder
 *       100 Jahre), Grenzen als {@code 'YYYY-MM-DD'}, wie SDATA sie erwartet;
 *       lassen sich die Werte nicht lesen, wie Text.</li>
 * </ul>
 *
 * <p>Jeder Balken trägt die Bedingung, mit der ein Klick die Suche eingrenzt
 * ({@code SDATA(meer = 'Ostsee')} bzw. ein Bereich aus zwei SDATA-Bedingungen).
 * Balken ohne Bedingung („übrige“, „ohne Wert“) lassen sich nicht anklicken.</p>
 */
public final class BenchFacets {

    /** So viele Werte bekommt ein Text-Abschnitt höchstens einen eigenen Balken. */
    public static final int MAX_VALUES = 12;
    /** So viele Klassen sollen es bei Zahlen etwa werden. */
    public static final int WANTED_CLASSES = 8;

    /** Ein Balken. */
    public static final class Bar {
        private final String label;
        private final long count;
        private final String condition;

        Bar(String label, long count, String condition) {
            this.label = label;
            this.count = count;
            this.condition = condition;
        }

        public String getLabel() { return label; }
        public long getCount() { return count; }

        /** Die SDATA-Bedingung zum Eingrenzen oder {@code null} (nicht anklickbar). */
        public String getCondition() { return condition; }
    }

    /** Die Balken eines Abschnitts. */
    public static final class Facet {
        private final String section;
        private final String type;
        private final long total;
        private final boolean classes;
        private final List<Bar> bars;
        private String problem;

        Facet(String section, String type, long total, boolean classes, List<Bar> bars) {
            this.section = section;
            this.type = type;
            this.total = total;
            this.classes = classes;
            this.bars = Collections.unmodifiableList(bars);
        }

        public String getSection() { return section; }
        public String getType() { return type; }

        /** Trefferzahl der Abfrage laut RESULT_SET. */
        public long getTotal() { return total; }

        /** {@code true}: Klassen (Zahl, Datum); sonst Einzelwerte. */
        public boolean isClasses() { return classes; }

        public List<Bar> getBars() { return bars; }

        /** Warum RESULT_SET diesen Abschnitt nicht zählen konnte, oder {@code null}. */
        public String getProblem() { return problem; }

        /** Summe aller Balken. */
        public long sum() {
            long n = 0;
            for (Bar b : bars) {
                n += b.count;
            }
            return n;
        }
    }

    private BenchFacets() { }

    /**
     * Baut die Balken eines Abschnitts.
     *
     * @param values Wert und Anzahl, wie RESULT_SET sie liefert (Reihenfolge beliebig)
     * @param total  Trefferzahl der Abfrage oder -1, wenn unbekannt
     */
    /** Ein Abschnitt, den RESULT_SET nicht zählen konnte (z. B. nicht für die Suche optimiert). */
    public static Facet failed(String section, String type, String problem) {
        Facet f = new Facet(section, type, -1, false, new ArrayList<Bar>());
        f.problem = problem;
        return f;
    }

    public static Facet build(String section, String type, List<String[]> values, long total) {
        String t = type == null ? "" : type.toUpperCase(Locale.ROOT);
        if (t.startsWith("NUMBER") || t.equals("FLOAT") || t.startsWith("BINARY_")) {
            Facet f = numbers(section, t, values, total);
            if (f != null) {
                return f;
            }
        } else if (t.startsWith("DATE") || t.startsWith("TIMESTAMP")) {
            Facet f = dates(section, t, values, total);
            if (f != null) {
                return f;
            }
        }
        return texts(section, t, values, total);
    }

    private static long count(String v) {
        try {
            return v == null ? 0 : new BigDecimal(v.trim()).longValue();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static Facet texts(String section, String type, List<String[]> values, long total) {
        List<String[]> sorted = new ArrayList<String[]>(values);
        Collections.sort(sorted, (a, b) -> {
            int c = Long.compare(count(b[1]), count(a[1]));
            return c != 0 ? c : String.valueOf(a[0]).compareTo(String.valueOf(b[0]));
        });
        List<Bar> bars = new ArrayList<Bar>();
        long rest = 0;
        long sum = 0;
        for (String[] v : sorted) {
            long n = count(v[1]);
            sum += n;
            if (bars.size() < MAX_VALUES && v[0] != null) {
                bars.add(new Bar(v[0], n, "SDATA(" + section + " = " + Sql.lit(v[0]) + ")"));
            } else {
                rest += n;
            }
        }
        if (rest > 0) {
            bars.add(new Bar("übrige", rest, null));
        }
        addMissing(bars, total, sum);
        return new Facet(section, type, total, false, bars);
    }

    /** Treffer ohne Wert im Abschnitt: was zur Trefferzahl fehlt. */
    private static void addMissing(List<Bar> bars, long total, long sum) {
        if (total > sum) {
            bars.add(new Bar("ohne Wert", total - sum, null));
        }
    }

    private static Facet numbers(String section, String type, List<String[]> values, long total) {
        Map<BigDecimal, Long> byValue = new LinkedHashMap<BigDecimal, Long>();
        BigDecimal min = null;
        BigDecimal max = null;
        boolean integral = true;
        long sum = 0;
        for (String[] v : values) {
            BigDecimal x;
            try {
                x = new BigDecimal(v[0].trim().replace(',', '.'));
            } catch (RuntimeException ex) {
                return null;
            }
            long n = count(v[1]);
            sum += n;
            byValue.merge(x, n, Long::sum);
            min = min == null || x.compareTo(min) < 0 ? x : min;
            max = max == null || x.compareTo(max) > 0 ? x : max;
            integral &= x.stripTrailingZeros().scale() <= 0;
        }
        List<Bar> bars = new ArrayList<Bar>();
        if (min == null) {
            addMissing(bars, total, 0);
            return new Facet(section, type, total, true, bars);
        }
        if (byValue.size() <= 6) {
            // wenige Werte: je Wert ein Balken, aufsteigend
            List<BigDecimal> keys = new ArrayList<BigDecimal>(byValue.keySet());
            Collections.sort(keys);
            for (BigDecimal k : keys) {
                bars.add(new Bar(k.toPlainString(), byValue.get(k), "SDATA(" + section + " = " + k.toPlainString() + ")"));
            }
            addMissing(bars, total, sum);
            return new Facet(section, type, total, false, bars);
        }
        ChartBins bins = ChartBins.over(0, min, max, WANTED_CLASSES, Double.NaN);
        long[] counts = new long[bins.getCount()];
        for (Map.Entry<BigDecimal, Long> e : byValue.entrySet()) {
            int i = bins.indexOf(e.getKey());
            if (i >= 0) {
                counts[i] += e.getValue();
            }
        }
        boolean wholeSteps = integral && bins.getStep().stripTrailingZeros().scale() <= 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) {
                continue;
            }
            BigDecimal lo = bins.edge(i);
            BigDecimal hi = bins.edge(i + 1);
            String label = wholeSteps ? lo.toPlainString() + "–" + hi.subtract(BigDecimal.ONE).toPlainString()
                    : lo.toPlainString() + " bis unter " + hi.toPlainString();
            bars.add(new Bar(label, counts[i], "SDATA(" + section + " >= " + lo.toPlainString() + ") AND SDATA("
                    + section + " < " + hi.toPlainString() + ")"));
        }
        addMissing(bars, total, sum);
        return new Facet(section, type, total, true, bars);
    }

    /** Schreibweisen, in denen RESULT_SET Datumswerte liefern kann; die erste passende gilt für die Grenzen. */
    private static final String[] DATE_FORMATS = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "dd.MM.yyyy HH:mm:ss", "dd.MM.yyyy"};

    private static Facet dates(String section, String type, List<String[]> values, long total) {
        String pattern = null;
        for (String f : DATE_FORMATS) {
            boolean all = !values.isEmpty();
            for (String[] v : values) {
                all &= parse(v[0], f) != null;
            }
            if (all) {
                pattern = f;
                break;
            }
        }
        if (pattern == null) {
            return null;
        }
        Map<Integer, Long> byYear = new LinkedHashMap<Integer, Long>();
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        long sum = 0;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        for (String[] v : values) {
            cal.setTime(parse(v[0], pattern));
            int y = cal.get(java.util.Calendar.YEAR);
            long n = count(v[1]);
            sum += n;
            byYear.merge(y, n, Long::sum);
            min = Math.min(min, y);
            max = Math.max(max, y);
        }
        int span = max - min;
        int step = span <= 12 ? 1 : span <= 120 ? 10 : 100;
        int lo0 = Math.floorDiv(min, step) * step;
        List<Bar> bars = new ArrayList<Bar>();
        // SDATA erwartet Datumswerte als 'YYYY-MM-DD', gleich wie RESULT_SET sie liefert
        SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        for (int lo = lo0; lo <= max; lo += step) {
            long n = 0;
            for (Map.Entry<Integer, Long> e : byYear.entrySet()) {
                if (e.getKey() >= lo && e.getKey() < lo + step) {
                    n += e.getValue();
                }
            }
            if (n == 0) {
                continue;
            }
            String label = step == 1 ? String.valueOf(lo) : lo + "–" + (lo + step - 1);
            String from = out.format(yearStart(lo));
            String to = out.format(yearStart(lo + step));
            bars.add(new Bar(label, n, "SDATA(" + section + " >= " + Sql.lit(from) + ") AND SDATA(" + section + " < "
                    + Sql.lit(to) + ")"));
        }
        addMissing(bars, total, sum);
        return new Facet(section, type, total, true, bars);
    }

    private static Date yearStart(int year) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(year, java.util.Calendar.JANUARY, 1, 0, 0, 0);
        return c.getTime();
    }

    private static Date parse(String v, String pattern) {
        if (v == null) {
            return null;
        }
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ROOT);
        f.setLenient(false);
        try {
            String s = v.trim();
            Date d = f.parse(s);
            return f.format(d).equals(s) ? d : null;
        } catch (ParseException ex) {
            return null;
        }
    }
}
