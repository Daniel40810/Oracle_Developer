package com.dan.oradev.profile;

import com.dan.oradev.sql.Sql;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Die Abfragen des Spaltenprofils. Alle lesen nur. Zahlen kommen mit Punkt
 * als Dezimalzeichen (unabhängig von den NLS-Einstellungen der Sitzung),
 * Zeitpunkte als {@code YYYY-MM-DD HH24:MI:SS}.
 */
public final class ProfileSql {

    /** Format der Zeitpunkte in allen Antworten. */
    public static final String TIME = "'YYYY-MM-DD HH24:MI:SS'";

    /** So viele Spalten zählt eine Abfrage höchstens (Oracle erlaubt 1000 Ausdrücke in der Auswahl). */
    public static final int COLUMNS_PER_COUNT = 200;

    /** So viele häufigste Werte holt das Profil. */
    public static final int TOP = 12;

    /** Kennzeichen der Zählabfragen (Alias der Tabelle), damit man sie im Protokoll findet. */
    public static final String ALIAS = "PROFIL_T";

    private static final String NLS = "'NLS_NUMERIC_CHARACTERS=''.,'''";

    private ProfileSql() { }

    /** Eine Zahl als Text mit Punkt, ohne überflüssige Stellen. */
    static String number(String expr) {
        return "TO_CHAR(" + expr + ", 'TM9', " + NLS + ")";
    }

    private static String where(String owner, String table) {
        return " WHERE owner = " + Sql.lit(owner) + " AND table_name = " + Sql.lit(table);
    }

    /** Wandelt LOW_VALUE oder HIGH_VALUE in Text, soweit das in SQL geht; Zeitpunkte liest das Programm aus dem Hex. */
    private static String decode(String raw) {
        return "CASE WHEN " + raw + " IS NULL THEN NULL"
                + " WHEN data_type IN ('NUMBER', 'FLOAT') THEN " + number("UTL_RAW.CAST_TO_NUMBER(" + raw + ")")
                + " WHEN data_type = 'BINARY_DOUBLE' THEN " + number("UTL_RAW.CAST_TO_BINARY_DOUBLE(" + raw + ")")
                + " WHEN data_type = 'BINARY_FLOAT' THEN " + number("UTL_RAW.CAST_TO_BINARY_FLOAT(" + raw + ")")
                + " WHEN data_type IN ('VARCHAR2', 'CHAR') THEN UTL_RAW.CAST_TO_VARCHAR2(" + raw + ")"
                + " WHEN data_type IN ('NVARCHAR2', 'NCHAR') THEN TO_CHAR(UTL_RAW.CAST_TO_NVARCHAR2(" + raw + "))"
                + " END";
    }

    /**
     * Die Spalten einer Tabelle oder View mit ihren Statistiken:
     * Name, Typ, Position, NULL erlaubt, verschiedene Werte, NULLs, Art des
     * Histogramms, Stichprobe, Stand, kleinster und größter Wert als Text und als Hex.
     */
    public static String columnsSql(String owner, String table) {
        return "SELECT column_name, data_type, column_id, nullable, num_distinct, num_nulls, histogram, sample_size,"
                + " TO_CHAR(last_analyzed, " + TIME + "), " + decode("low_value") + ", " + decode("high_value") + ","
                + " RAWTOHEX(low_value), RAWTOHEX(high_value)"
                + " FROM all_tab_columns" + where(owner, table) + " ORDER BY column_id";
    }

    /** Zeilen, Stand und „veraltet“ laut Statistik der Tabelle (Views haben keine Zeile). */
    public static String tableSql(String owner, String table) {
        return "SELECT num_rows, TO_CHAR(last_analyzed, " + TIME + "), stale_stats FROM all_tab_statistics"
                + where(owner, table) + " AND object_type = 'TABLE'";
    }

    /**
     * Die Endpunkte der Histogramme, aus denen sich häufigste Werte schätzen
     * lassen (Häufigkeiten, Top-Häufigkeiten, Hybrid): Spalte, kumulierte
     * Nummer, Wert als Text, Wiederholungen (Hybrid), Art.
     */
    public static String histogramSql(String owner, String table) {
        String value = "CASE WHEN c.data_type = 'DATE' OR c.data_type LIKE 'TIMESTAMP%'"
                + " THEN TO_CHAR(TO_DATE(TRUNC(h.endpoint_value), 'J') + (h.endpoint_value - TRUNC(h.endpoint_value)), " + TIME + ")"
                + " WHEN c.data_type IN ('NUMBER', 'FLOAT', 'BINARY_DOUBLE', 'BINARY_FLOAT') THEN " + number("h.endpoint_value")
                + " WHEN c.data_type IN ('VARCHAR2', 'CHAR')"
                + " THEN NVL(h.endpoint_actual_value, UTL_RAW.CAST_TO_VARCHAR2(h.endpoint_actual_value_raw))"
                + " ELSE h.endpoint_actual_value END";
        return "SELECT h.column_name, h.endpoint_number, " + value + ", h.endpoint_repeat_count, c.histogram"
                + " FROM all_tab_histograms h JOIN all_tab_columns c ON c.owner = h.owner AND c.table_name = h.table_name"
                + " AND c.column_name = h.column_name"
                + " WHERE h.owner = " + Sql.lit(owner) + " AND h.table_name = " + Sql.lit(table)
                + " AND c.histogram IN ('FREQUENCY', 'TOP-FREQUENCY', 'HYBRID')"
                + " ORDER BY h.column_name, h.endpoint_number";
    }

    private static String from(String owner, String table) {
        return " FROM " + Sql.ident(owner, table) + " " + ALIAS;
    }

    private static String col(ColumnProfile c) {
        return ALIAS + "." + Sql.name(c.getName());
    }

    /** Der Wert einer Spalte als Text, so wie das Profil ihn zeigt. */
    static String text(ColumnProfile c, String expr) {
        switch (c.getKind()) {
            case ZAHL:
                return number(expr);
            case DATUM:
                return "TO_CHAR(" + expr + ", " + TIME + ")";
            case ROH:
                return "RAWTOHEX(" + expr + ")";
            default:
                String t = c.getDataType().toUpperCase(java.util.Locale.ROOT);
                return t.startsWith("N") || t.startsWith("INTERVAL") ? "TO_CHAR(" + expr + ")" : expr;
        }
    }

    /**
     * Die Zählabfragen für „genau zählen“: je bis {@link #COLUMNS_PER_COUNT}
     * Spalten eine. Jede liefert eine Zeile: die Zahl der Zeilen, dann je
     * Spalte die Werte ohne NULL und, wenn vergleichbar, verschiedene, kleinster
     * und größter Wert. LONG-Spalten fehlen.
     */
    public static List<String> countSql(String owner, String table, List<ColumnProfile> columns) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = null;
        int n = 0;
        for (ColumnProfile c : columns) {
            if (c.getKind() == ColumnProfile.Kind.LANG) {
                continue;
            }
            if (sb == null || n == COLUMNS_PER_COUNT) {
                if (sb != null) {
                    out.add(sb.append(from(owner, table)).toString());
                }
                sb = new StringBuilder("SELECT COUNT(*)");
                n = 0;
            }
            String e = col(c);
            sb.append(", COUNT(CASE WHEN ").append(e).append(" IS NOT NULL THEN 1 END)");
            if (c.isComparable()) {
                sb.append(", COUNT(DISTINCT ").append(e).append("), ").append(text(c, "MIN(" + e + ")")).append(", ")
                        .append(text(c, "MAX(" + e + ")"));
            }
            n++;
        }
        if (sb == null) {
            sb = new StringBuilder("SELECT COUNT(*)");
        }
        out.add(sb.append(from(owner, table)).toString());
        return out;
    }

    /** Die häufigsten Werte einer Spalte: Wert als Text und Zeilen, die häufigsten zuerst. */
    public static String topSql(String owner, String table, ColumnProfile c) {
        String v = text(c, col(c));
        return "SELECT v, n FROM (SELECT " + v + " v, COUNT(*) n" + from(owner, table) + " WHERE " + col(c) + " IS NOT NULL"
                + " GROUP BY " + v + " ORDER BY 2 DESC, 1) WHERE ROWNUM <= " + TOP;
    }

    /**
     * Zählt eine Zahlenspalte in gleich breiten Klassen: Nummer der Klasse ab 0
     * und Zahl der Werte.
     */
    public static String binsSql(String owner, String table, ColumnProfile c, BigDecimal lower, BigDecimal step) {
        String lo = lower.toPlainString();
        String k = "FLOOR((" + col(c) + " - " + (lo.startsWith("-") ? "(" + lo + ")" : lo) + ") / " + step.toPlainString() + ")";
        return "SELECT " + k + " k, COUNT(*) n" + from(owner, table) + " WHERE " + col(c) + " IS NOT NULL GROUP BY " + k;
    }

    /** Zählt eine Datumsspalte je Tag ({@code DD}), Monat ({@code MM}) oder Jahr ({@code YYYY}). */
    public static String timeSql(String owner, String table, ColumnProfile c, String unit) {
        String fmt = "DD".equals(unit) ? "'YYYY-MM-DD'" : "MM".equals(unit) ? "'YYYY-MM'" : "'YYYY'";
        String k = "TO_CHAR(TRUNC(" + col(c) + ", '" + unit + "'), " + fmt + ")";
        return "SELECT " + k + " k, COUNT(*) n" + from(owner, table) + " WHERE " + col(c) + " IS NOT NULL GROUP BY " + k
                + " ORDER BY 1";
    }
}
