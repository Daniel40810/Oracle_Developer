package com.dan.oradev.profile;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Das Profil einer Tabelle oder View: Zeilen und Stand der Statistik, nach
 * „genau zählen“ die gezählten Zeilen, dazu je Spalte ein {@link ColumnProfile}.
 * Liest die Antworten der Abfragen aus {@link ProfileSql}.
 */
public final class TableProfile {

    private final String owner;
    private final String table;
    private final List<ColumnProfile> columns = new ArrayList<ColumnProfile>();

    Long statRows;
    String statAnalyzed;
    boolean stale;
    boolean statTable;

    boolean counted;
    Long countRows;
    long countedAt;

    public TableProfile(String owner, String table) {
        this.owner = owner;
        this.table = table;
    }

    public String getOwner() { return owner; }
    public String getTable() { return table; }
    public List<ColumnProfile> getColumns() { return Collections.unmodifiableList(columns); }

    /** Zeilen laut Statistik oder {@code null}. */
    public Long getStatRows() { return statRows; }
    public String getStatAnalyzed() { return statAnalyzed; }

    /** {@code true}: Oracle hält die Statistik für veraltet. */
    public boolean isStale() { return stale; }

    /** Ob es überhaupt Tabellen-Statistik gibt (Views haben keine). */
    public boolean hasStatistics() { return statTable && statAnalyzed != null; }

    public boolean isCounted() { return counted; }
    public Long getCountRows() { return countRows; }
    public long getCountedAt() { return countedAt; }

    /** Zeilen: gezählt oder laut Statistik. */
    public Long getRows() { return counted ? countRows : statRows; }

    public ColumnProfile column(String name) {
        for (ColumnProfile c : columns) {
            if (c.getName().equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** Anteil der NULLs einer Spalte in Prozent oder {@code null}, wenn unbekannt. */
    public Double nullPercent(ColumnProfile c) {
        if (counted && c.counted) {
            if (countRows == null || countRows == 0 || c.countNonNull == null) {
                return countRows != null && countRows == 0 ? 0d : null;
            }
            return 100d * (countRows - c.countNonNull) / countRows;
        }
        if (statRows == null || c.statNulls == null) {
            return null;
        }
        long base = statRows;
        if (base <= 0) {
            return c.statNulls > 0 ? null : 0d;
        }
        return Math.min(100d, 100d * c.statNulls / base);
    }

    // ------------------------------------------------------------------ Antworten lesen

    private static Long longOf(String s) {
        try {
            return s == null || s.trim().isEmpty() ? null : Long.valueOf(new java.math.BigDecimal(s.trim()).longValue());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Liest die Antwort von {@link ProfileSql#columnsSql}. */
    public void readColumns(List<String[]> rows) {
        columns.clear();
        for (String[] r : rows) {
            Long pos = longOf(r[2]);
            ColumnProfile c = new ColumnProfile(r[0], r[1], pos == null ? columns.size() + 1 : pos.intValue(), !"N".equals(r[3]));
            c.statDistinct = longOf(r[4]);
            c.statNulls = longOf(r[5]);
            c.histogram = r[6];
            c.sampleSize = longOf(r[7]);
            c.analyzed = r[8];
            String low = r[9];
            String high = r[10];
            if (c.getKind() == ColumnProfile.Kind.DATUM) {
                low = decodeTime(r[11]);
                high = decodeTime(r[12]);
            } else if (c.getKind() == ColumnProfile.Kind.ROH) {
                low = r[11];
                high = r[12];
            }
            c.statLow = low;
            c.statHigh = high;
            columns.add(c);
        }
    }

    /** Liest die Antwort von {@link ProfileSql#tableSql}; eine leere Antwort heißt: keine Statistik. */
    public void readTable(List<String[]> rows) {
        statTable = !rows.isEmpty();
        if (statTable) {
            statRows = longOf(rows.get(0)[0]);
            statAnalyzed = rows.get(0)[1];
            stale = "YES".equalsIgnoreCase(rows.get(0)[2]);
        }
    }

    /**
     * Liest die Endpunkte von {@link ProfileSql#histogramSql} und schätzt
     * daraus je Spalte die häufigsten Werte, hochgerechnet auf die Zeilen ohne NULL.
     */
    public void readHistograms(List<String[]> rows) {
        Map<String, List<String[]>> by = new LinkedHashMap<String, List<String[]>>();
        for (String[] r : rows) {
            List<String[]> l = by.get(r[0]);
            if (l == null) {
                l = new ArrayList<String[]>();
                by.put(r[0], l);
            }
            l.add(r);
        }
        for (Map.Entry<String, List<String[]>> e : by.entrySet()) {
            ColumnProfile c = column(e.getKey());
            if (c == null) {
                continue;
            }
            c.statTop.clear();
            List<String[]> ep = e.getValue();
            boolean hybrid = "HYBRID".equals(ep.get(0)[4]);
            long last = 0;
            long total = 0;
            List<Object[]> found = new ArrayList<Object[]>();
            for (String[] r : ep) {
                Long num = longOf(r[1]);
                if (num == null) {
                    continue;
                }
                long count = hybrid ? (longOf(r[3]) == null ? 0 : longOf(r[3])) : num - last;
                last = num;
                total = num;
                if (r[2] != null && count > 0) {
                    found.add(new Object[] {r[2], Long.valueOf(count)});
                }
            }
            // die Endpunkte zählen in der Stichprobe; hochgerechnet auf alle Zeilen mit Wert
            long nonNull = statRows == null ? total : Math.max(0, statRows - (c.statNulls == null ? 0 : c.statNulls));
            double factor = total > 0 && nonNull > 0 ? (double) nonNull / total : 1;
            Collections.sort(found, new Comparator<Object[]>() {
                @Override
                public int compare(Object[] a, Object[] b) {
                    int d = Long.compare((Long) b[1], (Long) a[1]);
                    return d != 0 ? d : ((String) a[0]).compareTo((String) b[0]);
                }
            });
            for (int i = 0; i < found.size() && i < ProfileSql.TOP; i++) {
                long est = Math.round((Long) found.get(i)[1] * factor);
                c.statTop.add(new String[] {(String) found.get(i)[0], String.valueOf(est)});
            }
        }
    }

    /** Liest die Antworten von {@link ProfileSql#countSql}, in derselben Reihenfolge. */
    public void readCounts(List<String[]> answers) {
        int q = 0;
        int pos = 1;
        int n = 0;
        String[] row = answers.isEmpty() ? null : answers.get(0);
        countRows = row == null ? null : longOf(row[0]);
        for (ColumnProfile c : columns) {
            if (c.getKind() == ColumnProfile.Kind.LANG) {
                continue;
            }
            if (n == ProfileSql.COLUMNS_PER_COUNT) {
                q++;
                row = q < answers.size() ? answers.get(q) : null;
                pos = 1;
                n = 0;
            }
            if (row == null) {
                break;
            }
            c.countNonNull = longOf(row[pos++]);
            if (c.isComparable()) {
                c.countDistinct = longOf(row[pos++]);
                c.countLow = row[pos++];
                c.countHigh = row[pos++];
            } else {
                c.countDistinct = null;
                c.countLow = null;
                c.countHigh = null;
            }
            c.counted = true;
            // Einzelheiten von früher gehören zu einem anderen Stand
            c.detailed = false;
            c.detailProblem = null;
            c.top.clear();
            c.edges = null;
            c.binCounts = null;
            n++;
        }
        counted = true;
        countedAt = System.currentTimeMillis();
    }

    /** Wann gezählt wurde, als Uhrzeit. */
    public String countedTime() {
        return counted ? new SimpleDateFormat("HH:mm").format(new Date(countedAt)) : null;
    }

    // ------------------------------------------------------------------ Zeitpunkte aus RAW

    /**
     * Ein DATE oder TIMESTAMP aus seiner inneren Form (Hex aus LOW_VALUE oder
     * HIGH_VALUE): Jahrhundert und Jahr je plus 100, Monat, Tag, Stunde, Minute
     * und Sekunde je plus 1; bei TIMESTAMP folgen Nanosekunden, die das Profil
     * weglässt. {@code null}, wenn die Bytes kein Zeitpunkt sind.
     */
    public static String decodeTime(String hex) {
        if (hex == null || hex.length() < 14 || hex.length() % 2 != 0) {
            return null;
        }
        int[] b = new int[7];
        try {
            for (int i = 0; i < 7; i++) {
                b[i] = Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        if (b[0] < 100 || b[1] < 100) {
            // vor Christus: kommt in Statistiken kaum vor und hat kein einfaches Textformat
            return null;
        }
        int year = (b[0] - 100) * 100 + (b[1] - 100);
        if (b[2] < 1 || b[2] > 12 || b[3] < 1 || b[3] > 31 || b[4] < 1 || b[5] < 1 || b[6] < 1) {
            return null;
        }
        return String.format("%04d-%02d-%02d %02d:%02d:%02d", year, b[2], b[3], b[4] - 1, b[5] - 1, b[6] - 1);
    }
}
