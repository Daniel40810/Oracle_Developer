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
        int cat = spec.getCategory();
        if (cat < 0) {
            return null;
        }
        String col = column(cursor, cat);
        if (ChartAdvisor.role(cursor.getColumns().get(cat)) != Role.DATUM) {
            return col;
        }
        ChartBucket b = spec.getBucket();
        String value = b.getTrunc() == null ? col : "TRUNC(" + col + ", '" + b.getTrunc() + "')";
        return "TO_CHAR(" + value + ", '" + b.getFormat() + "')";
    }

    /**
     * Die verdichtende Abfrage: erste Spalte der Schlüssel der Kategorie
     * (ohne Kategorie eine Konstante), danach je Reihe ein Wert.
     */
    public static String wrap(ResultCursor cursor, ChartSpec spec) {
        ChartAgg agg = ChartCompute.effectiveAgg(spec);
        if (agg == ChartAgg.KEINE) {
            throw new IllegalArgumentException("Ohne Verdichtung gibt es nichts zu gruppieren");
        }
        String key = keyExpression(cursor, spec);
        StringBuilder sb = new StringBuilder("SELECT ");
        sb.append(key == null ? "'" + ChartCompute.TOTAL + "'" : key).append(" AS K");
        int[] vals = spec.getValues();
        if (vals.length == 0) {
            sb.append(", COUNT(*) AS V1");
        }
        for (int i = 0; i < vals.length; i++) {
            sb.append(", ").append(agg.getFunction()).append('(').append(column(cursor, vals[i])).append(") AS V").append(i + 1);
        }
        // Die Abfrage steht auf eigenen Zeilen: Ein Zeilenkommentar an ihrem Ende darf die Klammer nicht verschlucken
        sb.append("\n  FROM (\n").append(cursor.getStatement().getText().trim()).append("\n) ").append(ALIAS);
        if (key != null) {
            sb.append("\n GROUP BY ").append(key);
        }
        return sb.toString();
    }
}
