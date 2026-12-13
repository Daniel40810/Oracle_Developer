package com.dan.oradev.dba;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.TextData;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Der Cockpit-Abschnitt „Oracle Text“: die Abfragen über die DBA-Sichten
 * (alle Schemata außer Oracles eigenen) und über die eigenen Sichten, und
 * der zweite Leseschritt danach.
 *
 * <p>Seit COMPATIBLE 20 stehen wartende Änderungen nicht mehr in
 * {@code CTX_USER_PENDING}, sondern in den {@code $C}-Tabellen des Index
 * ({@code DR$NAME$C}, bei lokalen Indizes {@code DR$NAME#0001$C} je
 * Partition). Die Abfrage zählt die Sicht; der zweite Schritt zählt die
 * {@code $C}-Tabellen und rechnet die Größe aller {@code DR$}-Tabellen (samt
 * ihrer Indizes und LOBs) dem Index zu, dem sie gehören.</p>
 *
 * <p>Über die DBA-Sichten braucht der Benutzer SELECT ANY DICTIONARY, Leserecht
 * auf alle Tabellen (für fremde {@code $C}-Tabellen) und auf
 * {@code CTXSYS.CTX_INDEXES}, {@code CTX_PENDING} und {@code CTX_INDEX_ERRORS} –
 * so wie der Lese-Benutzer ORADEV_MON aus {@code db/oradev_mon}. Ohne diese
 * Rechte zeigt der Abschnitt die Text-Indizes des angemeldeten Schemas.</p>
 */
public final class CockpitText {

    /** So viele {@code $C}-Tabellen zählt der zweite Schritt höchstens in einer Abfrage. */
    public static final int MAX_C_TABLES = 400;

    private CockpitText() { }

    /** Art, Status und Pflege: gleich in beiden Abfragen ({@code i} = *_INDEXES, {@code c} = CTX-Sicht, {@code ic} = erste Spalte). */
    private static String common(boolean dba) {
        String tc = dba ? "dba_tab_columns tc WHERE tc.owner = i.table_owner AND " : "user_tab_columns tc WHERE ";
        String jc = dba ? "dba_json_columns jc WHERE jc.owner = i.table_owner AND " : "user_json_columns jc WHERE ";
        return " i.index_name,"
                + " CASE i.ityp_name WHEN 'CONTEXT_V2' THEN"
                + " CASE WHEN (SELECT COUNT(*) FROM " + tc + "tc.table_name = i.table_name"
                + " AND tc.column_name = ic.column_name AND tc.data_type = 'JSON')"
                + " + (SELECT COUNT(*) FROM " + jc + "jc.table_name = i.table_name"
                + " AND jc.column_name = ic.column_name) > 0 THEN 'SEARCH FOR JSON' ELSE 'SEARCH' END"
                + " ELSE i.ityp_name END || CASE WHEN i.partitioned = 'YES' THEN ' · lokal' END,"
                + " CASE WHEN i.table_owner <> " + (dba ? "i.owner" : "USER") + " THEN i.table_owner || '.' END || i.table_name,"
                + " ic.column_name,"
                + " NVL(c.idx_status, i.status)"
                + " || CASE WHEN i.domidx_opstatus IS NOT NULL AND i.domidx_opstatus <> 'VALID'"
                + " THEN ' / ' || i.domidx_opstatus END,"
                + " CASE WHEN c.idx_sync_type = 'MANUAL' THEN 'von Hand'"
                + " WHEN c.idx_sync_type = 'EVERY' THEN 'EVERY ' || c.idx_sync_interval"
                + " WHEN c.idx_sync_type IS NOT NULL THEN c.idx_sync_type"
                + " WHEN i.ityp_name = 'CTXCAT' THEN 'transaktional' END,"
                + " c.idx_docid_count,";
    }

    /**
     * Die Abfrage über die eigenen Sichten (Ersatz ohne Rechte). Spalten wie
     * in {@link CockpitSection}: BESITZER (der angemeldete Benutzer), INDEX,
     * ART, TABELLE, SPALTE, STATUS, PFLEGE, DOKUMENTE, WARTEND (nur die Sicht),
     * FEHLER, GROESSE_MB (leer; kommt im zweiten Schritt).
     */
    public static String sql() {
        return "SELECT USER," + common(false)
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
     * Die Abfrage über die DBA-Sichten: alle Text-Indizes außer denen in
     * Oracles eigenen Schemata, mit Pflege und Dokumenten aus
     * {@code CTXSYS.CTX_INDEXES}, gezählt aus {@code CTX_PENDING} und
     * {@code CTX_INDEX_ERRORS}. Spalten wie {@link #sql()}.
     */
    public static String dbaSql() {
        return "SELECT i.owner," + common(true)
                + " (SELECT COUNT(*) FROM ctxsys.ctx_pending p WHERE p.pnd_index_owner = i.owner"
                + " AND p.pnd_index_name = i.index_name),"
                + " (SELECT COUNT(*) FROM ctxsys.ctx_index_errors e WHERE e.err_index_owner = i.owner"
                + " AND e.err_index_name = i.index_name),"
                + " NULL"
                + " FROM dba_indexes i"
                + " LEFT JOIN (SELECT index_owner, index_name,"
                + " MIN(column_name) KEEP (DENSE_RANK FIRST ORDER BY column_position) column_name"
                + " FROM dba_ind_columns WHERE (index_owner, index_name) IN"
                + " (SELECT owner, index_name FROM dba_indexes WHERE ityp_owner = 'CTXSYS')"
                + " GROUP BY index_owner, index_name) ic ON ic.index_owner = i.owner AND ic.index_name = i.index_name"
                + " LEFT JOIN ctxsys.ctx_indexes c ON c.idx_owner = i.owner AND c.idx_name = i.index_name"
                + " WHERE i.ityp_owner = 'CTXSYS' AND i.index_type = 'DOMAIN'"
                + " AND i.owner IN (SELECT username FROM dba_users WHERE oracle_maintained = 'N')"
                + " ORDER BY i.owner, i.index_name";
    }

    /**
     * Fragt, ob der Benutzer die DBA-Sichten lesen darf. Scheitert {@link #dbaSql()}, obwohl das hier gelingt, fehlt
     * nur das Leserecht auf die drei CTXSYS-Sichten.
     */
    public static String probeSql() {
        return "SELECT COUNT(*) FROM dba_indexes WHERE ROWNUM = 1";
    }

    /** Hinweis, wenn die DBA-Sichten lesbar sind, die drei CTXSYS-Sichten aber nicht. */
    public static final String CTXSYS_MISSING = "über die DBA-Sichten fehlt das Leserecht auf CTXSYS.CTX_INDEXES,"
            + " CTX_PENDING und CTX_INDEX_ERRORS (db/oradev_mon) – gezeigt sind die eigenen Text-Indizes";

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

    /**
     * Wie {@link #segmentsSql()}, über die DBA-Sichten für die genannten
     * Besitzer. Spalten: BESITZER, TABELLE, BYTES.
     */
    public static String segmentsSql(Collection<String> owners) {
        StringBuilder in = new StringBuilder();
        for (String o : owners) {
            in.append(in.length() == 0 ? "" : ", ").append(Sql.lit(o));
        }
        String dr = " LIKE 'DR$%' OR ";
        return "SELECT owner, name, SUM(bytes) FROM ("
                + "SELECT t.owner, t.table_name name, NVL(s.bytes, 0) bytes FROM dba_tables t"
                + " LEFT JOIN dba_segments s ON s.owner = t.owner AND s.segment_name = t.table_name"
                + " WHERE t.owner IN (" + in + ") AND (t.table_name" + dr + "t.table_name LIKE 'DR#%')"
                + " UNION ALL SELECT x.table_owner, x.table_name, s.bytes FROM dba_indexes x"
                + " JOIN dba_segments s ON s.owner = x.owner AND s.segment_name = x.index_name"
                + " WHERE x.table_owner IN (" + in + ") AND (x.table_name" + dr + "x.table_name LIKE 'DR#%')"
                + " AND x.index_type <> 'LOB'"
                + " UNION ALL SELECT l.owner, l.table_name, s.bytes FROM dba_lobs l"
                + " JOIN dba_segments s ON s.owner = l.owner AND s.segment_name IN (l.segment_name, l.index_name)"
                + " WHERE l.owner IN (" + in + ") AND (l.table_name" + dr + "l.table_name LIKE 'DR#%')"
                + ") GROUP BY owner, name";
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

    /**
     * Zählt die Zeilen fremder {@code $C}-Tabellen in einer Abfrage. Je
     * Eintrag Besitzer und Tabelle; Spalten: BESITZER, TABELLE, ZEILEN.
     */
    public static String countSql(Collection<String[]> ownerTables) {
        StringBuilder sb = new StringBuilder();
        for (String[] t : ownerTables) {
            if (sb.length() > 0) {
                sb.append(" UNION ALL ");
            }
            sb.append("SELECT ").append(Sql.lit(t[0])).append(", ").append(Sql.lit(t[1])).append(", COUNT(*) FROM ")
                    .append(Sql.ident(t[0], t[1]));
        }
        return sb.toString();
    }

    /** Partitionen eines lokalen Index in ihrer Reihenfolge (für das SYNC-Skript). */
    public static String partitionsSql(String index) {
        return "SELECT partition_name FROM user_ind_partitions WHERE index_name = " + Sql.lit(index)
                + " ORDER BY partition_position";
    }

    /** Partitionen eines fremden lokalen Index (über {@code DBA_IND_PARTITIONS}). */
    public static String partitionsSql(String owner, String index) {
        return "SELECT partition_name FROM dba_ind_partitions WHERE index_owner = " + Sql.lit(owner)
                + " AND index_name = " + Sql.lit(index) + " ORDER BY partition_position";
    }

    /** Schlüssel eines Index in {@link Extra}: Besitzer und Name. */
    public static String key(String owner, String index) {
        return (owner == null ? "" : owner) + "." + index;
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
        /** Zeilen in den {@code $C}-Tabellen je Index (Schlüssel {@link #key}). */
        public final Map<String, Long> waiting = new LinkedHashMap<String, Long>();
        /** Belegter Platz in Byte je Index (Schlüssel {@link #key}). */
        public final Map<String, Long> bytes = new LinkedHashMap<String, Long>();
        /** Zahl der {@code $C}-Tabellen je Index (bei lokalen Indizes eine je Partition; Schlüssel {@link #key}). */
        public final Map<String, Integer> cTables = new LinkedHashMap<String, Integer>();
        /** Was nicht zu lesen war, oder {@code null}. */
        public String problem;
    }

    /**
     * Der zweite Leseschritt auf dem Ausführungs-Thread für die eigenen
     * Indizes: Platz aller {@code DR$}-Tabellen und Zeilen der
     * {@code $C}-Tabellen, je Index.
     *
     * @param owner der angemeldete Benutzer (Besitzer aller Indizes)
     */
    public static Extra extra(Connection con, SqlRunner.Watch watch, String owner, List<String> indexes) throws SQLException {
        Extra x = new Extra();
        List<String> cTables = new ArrayList<String>();
        for (String[] r : TextData.rows(con, watch, segmentsSql(), 100000)) {
            String table = r[0];
            String ix = table == null ? null : owningIndex(table, indexes);
            if (ix == null) {
                continue;
            }
            x.bytes.merge(key(owner, ix), parse(r[1]), Long::sum);
            if (table.endsWith("$C")) {
                cTables.add(table);
                x.cTables.merge(key(owner, ix), 1, Integer::sum);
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
                    x.waiting.merge(key(owner, ix), parse(r[1]), Long::sum);
                }
            }
        }
        return x;
    }

    /**
     * Der zweite Leseschritt über die DBA-Sichten: dasselbe für die Indizes
     * aller Besitzer.
     *
     * @param indexes je Besitzer seine Text-Indizes
     */
    public static Extra extraDba(Connection con, SqlRunner.Watch watch, Map<String, List<String>> indexes) throws SQLException {
        Extra x = new Extra();
        if (indexes.isEmpty()) {
            return x;
        }
        List<String[]> cTables = new ArrayList<String[]>();
        for (String[] r : TextData.rows(con, watch, segmentsSql(indexes.keySet()), 1000000)) {
            String owner = r[0];
            String table = r[1];
            List<String> own = owner == null ? null : indexes.get(owner);
            String ix = table == null || own == null ? null : owningIndex(table, own);
            if (ix == null) {
                continue;
            }
            x.bytes.merge(key(owner, ix), parse(r[2]), Long::sum);
            if (table.endsWith("$C")) {
                cTables.add(new String[] {owner, table});
                x.cTables.merge(key(owner, ix), 1, Integer::sum);
            }
        }
        if (cTables.size() > MAX_C_TABLES) {
            x.problem = cTables.size() + " $C-Tabellen – gezählt sind die ersten " + MAX_C_TABLES;
            cTables = cTables.subList(0, MAX_C_TABLES);
        }
        if (!cTables.isEmpty()) {
            for (String[] r : TextData.rows(con, watch, countSql((Collection<String[]>) cTables), cTables.size())) {
                List<String> own = indexes.get(r[0]);
                String ix = own == null ? null : owningIndex(r[1], own);
                if (ix != null) {
                    x.waiting.merge(key(r[0], ix), parse(r[2]), Long::sum);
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
        int owner = s.column("BESITZER");
        int name = s.column("INDEX");
        int wait = s.column("WARTEND");
        int size = s.column("GROESSE_MB");
        List<String[]> out = new ArrayList<String[]>();
        for (String[] r : rows) {
            String[] c = r.clone();
            String ix = key(c[owner], c[name]);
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

    /**
     * Ein Verbindungsprofil mit dem Benutzer {@code owner} auf demselben Ziel
     * (Rechner, Port, Dienst) wie das aktive Profil und ohne SYSDBA/SYSOPER;
     * {@code null}, wenn es keins gibt.
     */
    public static ConnectionProfile profileFor(List<ConnectionProfile> profiles, ConnectionProfile active, String owner) {
        if (owner == null || profiles == null) {
            return null;
        }
        for (ConnectionProfile p : profiles) {
            if (p.getUser() == null || !p.getUser().trim().equalsIgnoreCase(owner) || p.getRole() != ConnectionRole.DEFAULT) {
                continue;
            }
            if (active == null || sameTarget(p, active)) {
                return p;
            }
        }
        return null;
    }

    private static boolean sameTarget(ConnectionProfile a, ConnectionProfile b) {
        return a.getPort() == b.getPort() && String.valueOf(a.getHost()).trim().equalsIgnoreCase(String.valueOf(b.getHost()).trim())
                && String.valueOf(a.getService()).trim().equalsIgnoreCase(String.valueOf(b.getService()).trim());
    }

    /** Zahl der verschiedenen Besitzer in den Zeilen. */
    public static int owners(List<String[]> rows) {
        int c = CockpitSection.of(CockpitSection.Kind.TEXT).column("BESITZER");
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String[] r : rows) {
            seen.add(r[c]);
        }
        return seen.size();
    }

    /**
     * Kopfzeilen für ein Skript zu einem fremden Index: Wer es ausführen muss und
     * warum. {@code profile} ist das Profil, mit dem das Worksheet verbunden
     * ist, oder {@code null}, wenn es keins für den Besitzer gibt.
     */
    public static String ownerHeader(String owner, String user, String profile) {
        if (profile != null) {
            return "-- Worksheet mit dem Profil „" + profile + "“: " + owner + " besitzt den Index und darf ihn pflegen.\n";
        }
        return "-- Als " + owner + " ausführen: Nur der Besitzer des Index (und CTXSYS) darf ihn pflegen;\n"
                + "-- " + user + " liest nur. Es gibt kein Verbindungsprofil mit dem Benutzer " + owner + ".\n";
    }

    /**
     * Skript zum Ansehen der Fehler eines fremden Text-Index über
     * {@code CTXSYS.CTX_INDEX_ERRORS} (für den Lese-Benutzer, wenn es kein
     * Profil des Besitzers gibt).
     */
    public static String errorsScript(String owner, String index) {
        return "-- Fehler beim Indizieren von " + owner + "." + index + " (Oracle_Developer, Cockpit)\n"
                + "SELECT err_timestamp, err_textkey, err_text\n"
                + "  FROM ctxsys.ctx_index_errors\n"
                + " WHERE err_index_owner = " + Sql.lit(owner) + "\n"
                + "   AND err_index_name = " + Sql.lit(index) + "\n"
                + " ORDER BY err_timestamp DESC;\n";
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
