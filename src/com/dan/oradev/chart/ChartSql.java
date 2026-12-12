package com.dan.oradev.chart;

import com.dan.oradev.chart.ChartAdvisor.Role;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlStatement;

/**
 * Baut die Abfrage, mit der die Datenbank ein Ergebnis für ein Diagramm
 * verdichtet: Die Abfrage des Ergebnisses wird zur Unterabfrage, darüber
 * liegen {@code GROUP BY} und die Gruppenfunktionen.
 */
public final class ChartSql {

    /** Name der Unterabfrage; an ihm erkennt man die Abfragen der Diagramm-Ansicht im Protokoll. */
    public static final String ALIAS = "DIAGRAMM_Q";

    /** So viele Gruppen holt die Ansicht höchstens; mehr Kategorien liest ohnehin niemand. */
    public static final int MAX_GROUPS = 20000;

    private ChartSql() { }

    /** {@code true}, wenn sich die Abfrage hinter dem Ergebnis neu und verdichtet ausführen lässt. */
    public static boolean canWrap(ResultCursor cursor) {
        SqlStatement st = cursor == null ? null : cursor.getStatement();
        return st != null && st.getKind() == SqlStatement.Kind.QUERY && st.getText() != null && !st.getText().trim().isEmpty();
    }

    private static String column(ResultCursor cursor, int index) {
        return ALIAS + "." + Sql.name(cursor.getColumns().get(index).getName());
    }

    /** Der Ausdruck, nach dem gruppiert wird; {@code null} ohne Kategorie. */
    static String keyExpression(ResultCursor cursor, ChartSpec spec) {
        return spec.getCategory() < 0 ? null : keyExpression(cursor, spec.getCategory(), spec.getBucket());
    }

    /** Der Schlüssel einer Spalte: sie selbst, ein Datum als Text im Zeitraster. */
    static String keyExpression(ResultCursor cursor, int column, ChartBucket b) {
        String col = column(cursor, column);
        if (ChartAdvisor.role(cursor.getColumns().get(column)) != Role.DATUM) {
            return col;
        }
        return b.sql(col);
    }

    private static String inner(ResultCursor cursor) {
        // Die Abfrage steht auf eigenen Zeilen: Ein Zeilenkommentar an ihrem Ende darf die Klammer nicht verschlucken
        return "\n  FROM (\n" + cursor.getStatement().getText().trim() + "\n) " + ALIAS;
    }

    /**
     * Fragt für ein Histogramm nach dem Wertebereich einer Zahlenspalte:
     * kleinster und größter Wert, Zahl der Werte, Zahl der Zeilen, Mittelwert.
     */
    public static String range(ResultCursor cursor, int column) {
        String c = column(cursor, column);
        return "SELECT MIN(" + c + "), MAX(" + c + "), COUNT(" + c + "), COUNT(*), AVG(" + c + ")" + inner(cursor);
    }

    /**
     * Zählt die Werte je Klasse eines Histogramms: erste Spalte die Nummer
     * der Klasse ab 0, zweite die Zahl der Werte.
     */
    public static String histogram(ResultCursor cursor, ChartBins bins) {
        String c = column(cursor, bins.getColumn());
        String lower = ChartBins.plain(bins.getLower());
        String k = "FLOOR((" + c + " - " + (lower.startsWith("-") ? "(" + lower + ")" : lower) + ") / "
                + ChartBins.plain(bins.getStep()) + ")";
        return "SELECT " + k + " AS K, COUNT(*) AS V1" + inner(cursor) + "\n WHERE " + c + " IS NOT NULL\n GROUP BY " + k;
    }

    /**
     * Die verdichtende Abfrage: erste Spalte der Schlüssel der Kategorie
     * (ohne Kategorie eine Konstante), danach je Reihe ein Wert.
     */
    public static String wrap(ResultCursor cursor, ChartSpec spec) {
        return wrap(cursor, spec, null);
    }

    /**
     * Die verdichtende Abfrage für kleine Bilder: wie {@link #wrap}, mit dem
     * Schlüssel der Spalte der Bilder als weiterem Schlüssel {@code K3} (nach
     * {@code K} bzw. {@code K2}).
     */
    public static String wrapFacets(ResultCursor cursor, ChartSpec spec) {
        int facet = ChartCompute.effectiveFacet(cursor, spec);
        if (facet < 0) {
            throw new IllegalArgumentException("Keine Spalte für kleine Bilder");
        }
        return wrap(cursor, spec, keyExpression(cursor, facet, spec.getFacetBucket()));
    }

    private static String wrap(ResultCursor cursor, ChartSpec spec, String key3) {
        ChartAgg agg = ChartCompute.effectiveAgg(spec);
        if (agg == ChartAgg.KEINE) {
            throw new IllegalArgumentException("Ohne Verdichtung gibt es nichts zu gruppieren");
        }
        String key = keyExpression(cursor, spec);
        StringBuilder sb = new StringBuilder("SELECT ");
        sb.append(key == null ? "'" + ChartCompute.TOTAL + "'" : key).append(" AS K");
        StringBuilder group = new StringBuilder();
        if (key != null) {
            group.append(key);
        }
        int[] vals = spec.getValues();
        int split = ChartCompute.effectiveSplit(cursor, spec);
        if (split >= 0) {
            // Kreuztabelle: ein zweiter Schlüssel, gerechnet wird mit der ersten Zahlenspalte
            String key2 = keyExpression(cursor, split, spec.getSplitBucket());
            sb.append(", ").append(key2).append(" AS K2");
            group.append(group.length() == 0 ? "" : ", ").append(key2);
        }
        if (key3 != null) {
            sb.append(", ").append(key3).append(" AS K3");
            group.append(group.length() == 0 ? "" : ", ").append(key3);
        }
        if (split >= 0) {
            sb.append(", ").append(vals.length == 0 ? "COUNT(*)" : agg.getFunction() + "(" + column(cursor, vals[0]) + ")").append(" AS V1");
        } else {
            if (vals.length == 0) {
                sb.append(", COUNT(*) AS V1");
            }
            for (int i = 0; i < vals.length; i++) {
                sb.append(", ").append(agg.getFunction()).append('(').append(column(cursor, vals[i])).append(") AS V").append(i + 1);
            }
        }
        sb.append(inner(cursor));
        if (group.length() > 0) {
            sb.append("\n GROUP BY ").append(group);
        }
        return sb.toString();
    }
}
