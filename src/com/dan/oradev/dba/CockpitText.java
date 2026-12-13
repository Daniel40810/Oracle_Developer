package com.dan.oradev.dba;

import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.TextData;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Der Cockpit-Abschnitt „Oracle Text“: die Abfrage auf die eigenen Sichten
 * und der zweite Leseschritt danach.
 *
 * <p>Seit COMPATIBLE 20 stehen wartende Änderungen nicht mehr in
 * {@code CTX_USER_PENDING}, sondern in den {@code $C}-Tabellen des Index
 * ({@code DR$NAME$C}, bei lokalen Indizes {@code DR$NAME#0001$C} je
 * Partition). Die Abfrage zählt die Sicht; der zweite Schritt zählt die
 * {@code $C}-Tabellen und rechnet die Größe aller {@code DR$}-Tabellen (samt
 * ihrer Indizes und LOBs) dem Index zu, dem sie gehören. Beides geht nur mit
 * den eigenen Tabellen – der Abschnitt zeigt die Text-Indizes des
 * angemeldeten Schemas.</p>
 */
public final class CockpitText {

    /** So viele {@code $C}-Tabellen zählt der zweite Schritt höchstens in einer Abfrage. */
    public static final int MAX_C_TABLES = 400;

    private CockpitText() { }

    /**
     * Die Abfrage des Abschnitts. Spalten wie in {@link CockpitSection}:
     * INDEX, ART, TABELLE, SPALTE, STATUS, PFLEGE, DOKUMENTE, WARTEND (nur die
     * Sicht), FEHLER, GROESSE_MB (leer; kommt im zweiten Schritt).
     */
    public static String sql() {
        return "SELECT i.index_name,"
                + " CASE i.ityp_name WHEN 'CONTEXT_V2' THEN"
                + " CASE WHEN (SELECT COUNT(*) FROM user_tab_columns tc WHERE tc.table_name = i.table_name"
                + " AND tc.column_name = ic.column_name AND tc.data_type = 'JSON')"
                + " + (SELECT COUNT(*) FROM user_json_columns jc WHERE jc.table_name = i.table_name"
                + " AND jc.column_name = ic.column_name) > 0 THEN 'SEARCH FOR JSON' ELSE 'SEARCH' END"
                + " ELSE i.ityp_name END || CASE WHEN i.partitioned = 'YES' THEN ' · lokal' END,"
                + " CASE WHEN i.table_owner <> USER THEN i.table_owner || '.' END || i.table_name,"
                + " ic.column_name,"
                + " NVL(c.idx_status, i.status)"
                + " || CASE WHEN i.domidx_opstatus IS NOT NULL AND i.domidx_opstatus <> 'VALID'"
                + " THEN ' / ' || i.domidx_opstatus END,"
                + " CASE WHEN c.idx_sync_type = 'MANUAL' THEN 'von Hand'"
                + " WHEN c.idx_sync_type = 'EVERY' THEN 'EVERY ' || c.idx_sync_interval"
                + " WHEN c.idx_sync_type IS NOT NULL THEN c.idx_sync_type"
                + " WHEN i.ityp_name = 'CTXCAT' THEN 'transaktional' END,"
                + " c.idx_docid_count,"
                + " (SELECT COUNT(*) FROM ctx_user_pending p WHERE p.pnd_index_name = i.index_name),"
                + " (SELECT COUNT(*) FROM ctx_user_index_errors e WHERE e.err_index_name = i.index_name),"
                + " NULL"
                + " FROM user_indexes i"
                + " LEFT JOIN (SELECT index_name, MIN(column_name) KEEP (DENSE_RANK FIRST ORDER BY column_position) column_name"
                + " FROM user_ind_columns GROUP BY index_name) ic ON ic.index_name = i.index_name"
                + " LEFT JOIN ctx_user_indexes c ON c.idx_name = i.index_name"
                + " WHERE i.ityp_owner = 'CTXSYS' AND i.index_type = 'DOMAIN'"
                + " ORDER BY i.index_name";
    }

    /**
     * Alle {@code DR$}-Tabellen des Schemas mit dem Platz, den sie samt ihren
     * Indizes (auch dem Segment einer indexorganisierten Tabelle) und LOBs
     * belegen. Spalten: TABELLE, BYTES.
     */
    public static String segmentsSql() {
        String dr = " LIKE 'DR$%' OR ";
        return "SELECT name, SUM(bytes) FROM ("
                + "SELECT t.table_name name, NVL(s.bytes, 0) bytes FROM user_tables t"
                + " LEFT JOIN user_segments s ON s.segment_name = t.table_name"
                + " WHERE t.table_name" + dr + "t.table_name LIKE 'DR#%'"
                // LOB-Indizes stehen auch in USER_INDEXES: Sie zählen unten mit ihrem LOB, hier nicht noch einmal
                + " UNION ALL SELECT x.table_name, s.bytes FROM user_indexes x"
                + " JOIN user_segments s ON s.segment_name = x.index_name"
                + " WHERE (x.table_name" + dr + "x.table_name LIKE 'DR#%') AND x.index_type <> 'LOB'"
                + " UNION ALL SELECT l.table_name, s.bytes FROM user_lobs l"
                + " JOIN user_segments s ON s.segment_name IN (l.segment_name, l.index_name)"
                + " WHERE l.table_name" + dr + "l.table_name LIKE 'DR#%'"
                + ") GROUP BY name";
    }

    /** Zählt die Zeilen der {@code $C}-Tabellen in einer Abfrage. Spalten: TABELLE, ZEILEN. */
    public static String countSql(List<String> tables) {
        StringBuilder sb = new StringBuilder();
        for (String t : tables) {
            if (sb.length() > 0) {
                sb.append(" UNION ALL ");
            }
            sb.append("SELECT ").append(Sql.lit(t)).append(", COUNT(*) FROM ").append(Sql.name(t));
        }
        return sb.toString();
    }

    /** Partitionen eines lokalen Index in ihrer Reihenfolge (für das SYNC-Skript). */
    public static String partitionsSql(String index) {
        return "SELECT partition_name FROM user_ind_partitions WHERE index_name = " + Sql.lit(index)
                + " ORDER BY partition_position";
    }

    /**
     * Der Index, dem eine Hilfstabelle gehört: {@code DR$NAME$X},
     * {@code DR$NAME#0001$X} (seit 18c) oder {@code DR#NAME0001$X}. Bei
     * mehreren passenden Namen gilt der längste; {@code null}, wenn keiner passt.
     */
    public static String owningIndex(String table, List<String> indexes) {
        String best = null;
        for (String ix : indexes) {
            boolean fits = table.startsWith("DR$" + ix + "$") || table.startsWith("DR$" + ix + "#")
                    || table.startsWith("DR#" + ix) && table.length() > ix.length() + 7
                    && table.substring(ix.length() + 3, ix.length() + 7).matches("[0-9A-Z]{4}")
                    && table.charAt(ix.length() + 7) == '$';
            if (fits && (best == null || ix.length() > best.length())) {
                best = ix;
            }
        }
        return best;
    }

    /** Was der zweite Schritt je Index gefunden hat. */
    public static final class Extra {
        /** Zeilen in den {@code $C}-Tabellen je Index. */
        public final Map<String, Long> waiting = new LinkedHashMap<String, Long>();
        /** Belegter Platz in Byte je Index. */
        public final Map<String, Long> bytes = new LinkedHashMap<String, Long>();
        /** Zahl der {@code $C}-Tabellen je Index (bei lokalen Indizes eine je Partition). */
        public final Map<String, Integer> cTables = new LinkedHashMap<String, Integer>();
        /** Was nicht zu lesen war, oder {@code null}. */
        public String problem;
    }

    /**
     * Der zweite Leseschritt auf dem Ausführungs-Thread: Platz aller
     * {@code DR$}-Tabellen und Zeilen der {@code $C}-Tabellen, je Index.
     */
    public static Extra extra(Connection con, SqlRunner.Watch watch, List<String> indexes) throws SQLException {
        Extra x = new Extra();
        List<String> cTables = new ArrayList<String>();
        for (String[] r : TextData.rows(con, watch, segmentsSql(), 100000)) {
            String table = r[0];
            String ix = table == null ? null : owningIndex(table, indexes);
            if (ix == null) {
                continue;
            }
            x.bytes.merge(ix, parse(r[1]), Long::sum);
            if (table.endsWith("$C")) {
                cTables.add(table);
                x.cTables.merge(ix, 1, Integer::sum);
            }
        }
        if (cTables.size() > MAX_C_TABLES) {
            x.problem = cTables.size() + " $C-Tabellen – gezählt sind die ersten " + MAX_C_TABLES;
            cTables = cTables.subList(0, MAX_C_TABLES);
        }
        if (!cTables.isEmpty()) {
            for (String[] r : TextData.rows(con, watch, countSql(cTables), cTables.size())) {
                String ix = owningIndex(r[0], indexes);
                if (ix != null) {
                    x.waiting.merge(ix, parse(r[1]), Long::sum);
                }
            }
        }
        return x;
    }

    /**
     * Die Zeilen der Abfrage mit den Zahlen des zweiten Schritts: WARTEND =
     * Sicht + {@code $C}, GROESSE_MB aus den Segmenten (eine Nachkommastelle).
     */
    public static List<String[]> merge(List<String[]> rows, Extra x) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        int name = s.column("INDEX");
        int wait = s.column("WARTEND");
        int size = s.column("GROESSE_MB");
        List<String[]> out = new ArrayList<String[]>();
        for (String[] r : rows) {
            String[] c = r.clone();
            String ix = c[name];
            Long w = x == null ? null : x.waiting.get(ix);
            if (w != null) {
                c[wait] = String.valueOf(parse(c[wait]) + w);
            }
            Long b = x == null ? null : x.bytes.get(ix);
            if (b != null) {
                c[size] = BigDecimal.valueOf(b).divide(BigDecimal.valueOf(1048576), 1, RoundingMode.HALF_UP).toPlainString();
            }
            out.add(c);
        }
        return out;
    }

    /** Summe einer Zahlenspalte über alle Zeilen. */
    public static long sum(List<String[]> rows, String column) {
        int c = CockpitSection.of(CockpitSection.Kind.TEXT).column(column);
        long n = 0;
        for (String[] r : rows) {
            n += parse(r[c]);
        }
        return n;
    }

    static long parse(String v) {
        try {
            return v == null ? 0 : new BigDecimal(v.trim()).longValue();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Skript zum Ansehen der Fehler eines Text-Index (eigene Sicht). */
    public static String errorsScript(String index) {
        return "-- Fehler beim Indizieren von " + index + " (Oracle_Developer, Cockpit)\n"
                + "SELECT err_timestamp, err_textkey, err_text\n"
                + "  FROM ctx_user_index_errors\n"
                + " WHERE err_index_name = " + Sql.lit(index) + "\n"
                + " ORDER BY err_timestamp DESC;\n";
    }
}
