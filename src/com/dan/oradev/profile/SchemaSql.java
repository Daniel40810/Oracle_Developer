package com.dan.oradev.profile;

import com.dan.oradev.sql.Sql;

import java.util.List;

/**
 * Die Abfrage des Schema-Profils und das Skript, das die Statistik erneuert.
 * Die Abfrage liest nur das Dictionary: je Tabelle die Optimizer-Statistik
 * und, verdichtet über ihre Spalten, wie viel davon NULL ist.
 */
public final class SchemaSql {

    /** Kennzeichen der Abfrage (Alias der verdichteten Spalten), damit man sie im Protokoll findet. */
    public static final String ALIAS = "PROFIL_S";

    private static final String NLS = "'NLS_NUMERIC_CHARACTERS=''.,'''";

    private SchemaSql() { }

    private static String number(String expr) {
        return "TO_CHAR(" + expr + ", 'TM9', " + NLS + ")";
    }

    /** Anteil NULL einer Spalte an den Zeilen ihrer Tabelle, 0..1; ohne Statistik NULL. */
    private static final String SHARE = "CASE WHEN ts.num_rows > 0 AND k.num_nulls IS NOT NULL"
            + " THEN LEAST(k.num_nulls / ts.num_rows, 1) END";

    /**
     * Die Tabellen eines Schemas: Name, Zeilen, Stand und „veraltet" der
     * Statistik, gesperrte Statistik, Spalten, Spalten mit Statistik, Spalten
     * ganz NULL, höchster und mittlerer Anteil NULL in Prozent (der mittlere ist
     * der Anteil leerer Zellen). Ohne temporäre, verschachtelte und
     * Hilfstabellen von Indizes (auch {@code MDRT_…$}/{@code MDXT_…$} räumlicher
     * Indizes) und ohne Papierkorb.
     */
    public static String tablesSql(String owner) {
        String o = Sql.lit(owner);
        return "SELECT t.table_name, " + number("s.num_rows") + ", TO_CHAR(s.last_analyzed, " + ProfileSql.TIME + "),"
                + " s.stale_stats, s.stattype_locked, " + number(ALIAS + ".spalten") + ", " + number(ALIAS + ".mit_statistik")
                + ", " + number(ALIAS + ".ganz_null") + ", " + number(ALIAS + ".max_null") + ", " + number(ALIAS + ".mittel_null")
                + " FROM all_tables t"
                + " LEFT JOIN all_tab_statistics s ON s.owner = t.owner AND s.table_name = t.table_name"
                + " AND s.object_type = 'TABLE'"
                + " LEFT JOIN (SELECT k.table_name, COUNT(*) spalten, COUNT(k.last_analyzed) mit_statistik,"
                + " SUM(CASE WHEN ts.num_rows > 0 AND k.num_nulls >= ts.num_rows THEN 1 ELSE 0 END) ganz_null,"
                + " ROUND(100 * MAX(" + SHARE + "), 1) max_null, ROUND(100 * AVG(" + SHARE + "), 1) mittel_null"
                + " FROM all_tab_columns k LEFT JOIN all_tab_statistics ts ON ts.owner = k.owner"
                + " AND ts.table_name = k.table_name AND ts.object_type = 'TABLE'"
                + " WHERE k.owner = " + o + " GROUP BY k.table_name) " + ALIAS + " ON " + ALIAS + ".table_name = t.table_name"
                + " WHERE t.owner = " + o + " AND t.temporary = 'N' AND t.nested = 'NO' AND t.secondary = 'N'"
                + " AND t.dropped = 'NO' AND (t.iot_type IS NULL OR t.iot_type = 'IOT')"
                + " AND t.table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND t.table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " ORDER BY t.table_name";
    }

    /**
     * Das Skript, das die Statistik der Tabellen erneuert: ein Block je
     * Tabelle, damit ein Fehler die übrigen nicht aufhält. Tabellen mit
     * gesperrter Statistik stehen nur als Kommentar darin. {@code null}, wenn
     * keine Tabelle übrig bleibt.
     */
    public static String gatherScript(String owner, List<SchemaProfile.Table> tables, String why) {
        StringBuilder blocks = new StringBuilder();
        StringBuilder locked = new StringBuilder();
        int n = 0;
        for (SchemaProfile.Table t : tables) {
            if (t.isLocked()) {
                locked.append("--   ").append(t.getName()).append('\n');
                continue;
            }
            blocks.append("BEGIN\n  DBMS_STATS.GATHER_TABLE_STATS(ownname => ").append(Sql.lit(owner))
                    .append(", tabname => ").append(Sql.lit(t.getName())).append(");\nEND;\n/\n");
            n++;
        }
        if (n == 0 && locked.length() == 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("-- Erneuert die Optimizer-Statistik von ").append(n).append(n == 1 ? " Tabelle" : " Tabellen")
                .append(" in ").append(owner).append(why == null ? "" : " (" + why + ")").append(".\n")
                .append("-- Läuft erst, wenn du es ausführst (F5 für alle Blöcke). Große Tabellen brauchen Zeit;\n")
                .append("-- danach im Schema-Profil „Neu lesen\".\n");
        if (locked.length() > 0) {
            sb.append("-- Gesperrte Statistik, übersprungen (entsperren mit DBMS_STATS.UNLOCK_TABLE_STATS):\n").append(locked);
        }
        sb.append(blocks);
        return sb.toString();
    }
}
