package com.dan.oradev.dba;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Ein Abschnitt des Cockpits: eine Abfrage auf die DBA-Sichten und, wo es
 * eine gibt, eine Ersatzabfrage auf die Sichten des eigenen Benutzers. Beide
 * liefern dieselben Spalten in derselben Reihenfolge.
 */
public final class CockpitSection {

    /** Die Abschnitte in der Reihenfolge der Leiste. */
    public enum Kind { SESSIONS, LOCKS, STORAGE, SEGMENTS, INVALID, TOP_SQL, TEXT, USERS }

    /** Ab so vielen Tagen vor dem Ablauf eines Passworts warnen Cockpit und Verbindungsaufbau. */
    public static final int WARN_DAYS = 30;

    private final Kind kind;
    private final String title;
    private final String[] columns;
    private final boolean[] numeric;
    private final String dbaSql;
    private final String ownSql;
    private final String ownNote;

    private CockpitSection(Kind kind, String title, String columns, String dbaSql, String ownSql, String ownNote) {
        this.kind = kind;
        this.title = title;
        String[] parts = columns.split(",");
        this.columns = new String[parts.length];
        this.numeric = new boolean[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            // Ein # hinter dem Namen kennzeichnet eine Zahlenspalte
            numeric[i] = p.endsWith("#");
            this.columns[i] = numeric[i] ? p.substring(0, p.length() - 1) : p;
        }
        this.dbaSql = dbaSql;
        this.ownSql = ownSql;
        this.ownNote = ownNote;
    }

    public Kind getKind() { return kind; }
    public String getTitle() { return title; }
    public String[] getColumns() { return columns; }
    public boolean isNumeric(int column) { return numeric[column]; }

    /** Abfrage auf V$- und DBA-Sichten. */
    public String getDbaSql() { return dbaSql; }

    /** Abfrage ohne besondere Rechte oder {@code null}, wenn es keinen Ersatz gibt. */
    public String getOwnSql() { return ownSql; }

    /** Was der Ersatz zeigt bzw. warum der Abschnitt ohne Rechte leer bleibt. */
    public String getOwnNote() { return ownNote; }

    public int column(String name) {
        for (int i = 0; i < columns.length; i++) {
            if (columns[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    private static final List<CockpitSection> ALL = Collections.unmodifiableList(Arrays.asList(
        new CockpitSection(Kind.SESSIONS, "Sitzungen",
            "SID#, SERIAL#, BENUTZER, STATUS, OS_BENUTZER, RECHNER, PROGRAMM, MODUL, ANGEMELDET, SQL_ID, WARTET_AUF,"
                + " BLOCKIERT_VON#, WARTET_S#, LETZTER_AUFRUF_S#",
            "SELECT s.sid, s.serial#, s.username, s.status, s.osuser, s.machine, s.program, s.module,"
                + " TO_CHAR(s.logon_time, 'YYYY-MM-DD HH24:MI:SS'), s.sql_id,"
                + " CASE WHEN s.state = 'WAITING' THEN s.event END, s.blocking_session,"
                + " CASE WHEN s.state = 'WAITING' THEN s.seconds_in_wait END, s.last_call_et"
                + " FROM v$session s WHERE s.type = 'USER'"
                + " ORDER BY DECODE(s.status, 'ACTIVE', 0, 1), s.last_call_et",
            "SELECT TO_NUMBER(SYS_CONTEXT('USERENV', 'SID')), NULL, SYS_CONTEXT('USERENV', 'SESSION_USER'), 'ACTIVE',"
                + " SYS_CONTEXT('USERENV', 'OS_USER'), SYS_CONTEXT('USERENV', 'HOST'), NULL,"
                + " SYS_CONTEXT('USERENV', 'MODULE'), NULL, NULL, NULL, NULL, NULL, NULL FROM dual",
            "nur die eigene Sitzung"),
        new CockpitSection(Kind.LOCKS, "Sperren",
            "WARTET_SID#, WARTET_BENUTZER, WARTET_S#, WARTET_AUF, SQL_ID, BLOCKIERER_SID#, BLOCKIERER_SERIAL#,"
                + " BLOCKIERER_BENUTZER, BLOCKIERER_STATUS, BLOCKIERER_PROGRAMM",
            "SELECT w.sid, w.username, w.seconds_in_wait, w.event, w.sql_id, b.sid, b.serial#, b.username, b.status,"
                + " b.program FROM v$session w LEFT JOIN v$session b ON b.sid = w.blocking_session"
                + " WHERE w.blocking_session IS NOT NULL ORDER BY w.seconds_in_wait DESC",
            null, "braucht Leserecht auf V$SESSION"),
        new CockpitSection(Kind.STORAGE, "Speicher",
            // DATEI_MB: Größe auf der Platte; WACHSTUM_MB: so viel dürfen die Dateien noch von selbst zunehmen; DATEI: die erste
            "TABLESPACE, INHALT, BELEGT_MB#, MAXIMAL_MB#, BELEGT_PROZENT#, DATEI_MB#, DATEIEN#, WACHSTUM_MB#, DATEI",
            // nicht jeder Tablespace steht in den Messwerten (in einer PDB fehlt leicht einer); dessen Füllstand ist nachgerechnet
            "SELECT tablespace_name, contents, ROUND(belegt / 1048576), ROUND(maximal / 1048576),"
                + " ROUND(COALESCE(used_percent, belegt / NULLIF(maximal, 0) * 100, 0), 1), ROUND(bytes / 1048576), n,"
                + " ROUND(wachstum / 1048576), datei FROM (SELECT t.tablespace_name, t.contents, m.used_percent, f.bytes, f.n, f.wachstum, f.datei,"
                + " CASE WHEN m.tablespace_name IS NOT NULL THEN m.used_space * t.block_size ELSE f.bytes - (SELECT NVL(SUM(s.bytes), 0)"
                + " FROM dba_free_space s WHERE s.tablespace_name = t.tablespace_name) END belegt,"
                + " CASE WHEN m.tablespace_name IS NOT NULL THEN m.tablespace_size * t.block_size ELSE f.bytes + f.wachstum END maximal"
                + " FROM dba_tablespaces t LEFT JOIN dba_tablespace_usage_metrics m ON m.tablespace_name = t.tablespace_name"
                + " LEFT JOIN (SELECT tablespace_name, COUNT(*) n, SUM(bytes) bytes, MIN(file_name) datei,"
                + " SUM(DECODE(autoextensible, 'YES', GREATEST(maxbytes - bytes, 0), 0)) wachstum"
                + " FROM (SELECT tablespace_name, file_name, bytes, maxbytes, autoextensible FROM dba_data_files"
                + " UNION ALL SELECT tablespace_name, file_name, bytes, maxbytes, autoextensible FROM dba_temp_files)"
                + " GROUP BY tablespace_name) f ON f.tablespace_name = t.tablespace_name) ORDER BY 5 DESC, 1",
            "SELECT tablespace_name, NULL, ROUND(SUM(bytes) / 1048576), NULL, NULL, NULL, NULL, NULL, NULL FROM user_segments"
                + " GROUP BY tablespace_name ORDER BY 3 DESC",
            "nur der Platz der eigenen Objekte je Tablespace"),
        // TABELLE: die Tabelle, zu der ein Index oder LOB gehört (der Eisberg im Bild fasst danach zusammen)
        new CockpitSection(Kind.SEGMENTS, "Größte Objekte",
            "BESITZER, NAME, ART, TABLESPACE, MB#, TABELLE",
            "SELECT s.owner, s.segment_name, s.segment_type, s.tablespace_name, s.mb,"
                + " CASE WHEN s.segment_type LIKE 'INDEX%' THEN"
                + " CASE WHEN i.table_owner <> s.owner THEN i.table_owner || '.' END || i.table_name"
                + " WHEN s.segment_type LIKE 'LOB%' THEN l.table_name"
                + " WHEN s.segment_type LIKE 'TABLE%' THEN s.segment_name END"
                + " FROM (SELECT owner, segment_name, segment_type, tablespace_name, mb, ROWNUM rn FROM ("
                + "SELECT owner, segment_name, segment_type, tablespace_name, ROUND(bytes / 1048576, 1) mb"
                + " FROM dba_segments WHERE owner IN (SELECT username FROM dba_users WHERE oracle_maintained = 'N')"
                + " ORDER BY bytes DESC) WHERE ROWNUM <= 50) s"
                + " LEFT JOIN dba_indexes i ON i.owner = s.owner AND i.index_name = s.segment_name"
                + " LEFT JOIN dba_lobs l ON l.owner = s.owner AND (l.segment_name = s.segment_name OR l.index_name = s.segment_name)"
                + " ORDER BY s.rn",
            "SELECT USER, s.segment_name, s.segment_type, s.tablespace_name, s.mb,"
                + " CASE WHEN s.segment_type LIKE 'INDEX%' THEN"
                + " CASE WHEN i.table_owner <> USER THEN i.table_owner || '.' END || i.table_name"
                + " WHEN s.segment_type LIKE 'LOB%' THEN l.table_name"
                + " WHEN s.segment_type LIKE 'TABLE%' THEN s.segment_name END"
                + " FROM (SELECT segment_name, segment_type, tablespace_name, mb, ROWNUM rn FROM ("
                + "SELECT segment_name, segment_type, tablespace_name, ROUND(bytes / 1048576, 1) mb"
                + " FROM user_segments ORDER BY bytes DESC) WHERE ROWNUM <= 50) s"
                + " LEFT JOIN user_indexes i ON i.index_name = s.segment_name"
                + " LEFT JOIN user_lobs l ON l.segment_name = s.segment_name OR l.index_name = s.segment_name"
                + " ORDER BY s.rn",
            "nur die eigenen Objekte"),
        new CockpitSection(Kind.INVALID, "Ungültige Objekte",
            "BESITZER, ART, NAME, LETZTE_AENDERUNG",
            "SELECT owner, object_type, object_name, TO_CHAR(last_ddl_time, 'YYYY-MM-DD HH24:MI:SS')"
                + " FROM dba_objects WHERE status = 'INVALID' ORDER BY owner, object_type, object_name",
            "SELECT owner, object_type, object_name, TO_CHAR(last_ddl_time, 'YYYY-MM-DD HH24:MI:SS')"
                + " FROM all_objects WHERE status = 'INVALID' ORDER BY owner, object_type, object_name",
            "nur Objekte, die der eigene Benutzer sehen darf"),
        new CockpitSection(Kind.TOP_SQL, "Teure Anweisungen",
            "SQL_ID, SCHEMA, AUSFUEHRUNGEN#, ZEIT_S#, CPU_S#, ZEIT_JE_AUSFUEHRUNG_S#, BLOCKZUGRIFFE#, PLATTENZUGRIFFE#,"
                + " ZEILEN#, ZULETZT_AKTIV, SQL_TEXT",
            "SELECT sql_id, parsing_schema_name, executions, zeit, cpu, je, buffer_gets, disk_reads, rows_processed,"
                + " zuletzt, text FROM (SELECT sql_id, parsing_schema_name, executions,"
                + " ROUND(elapsed_time / 1000000, 2) zeit, ROUND(cpu_time / 1000000, 2) cpu,"
                + " ROUND(elapsed_time / 1000000 / GREATEST(executions, 1), 3) je, buffer_gets, disk_reads, rows_processed,"
                + " TO_CHAR(last_active_time, 'YYYY-MM-DD HH24:MI:SS') zuletzt, SUBSTR(sql_text, 1, 300) text"
                + " FROM v$sqlarea WHERE parsing_schema_name NOT IN ('SYS', 'SYSTEM') ORDER BY elapsed_time DESC)"
                + " WHERE ROWNUM <= 30",
            null, "braucht Leserecht auf V$SQLAREA"),
        // die $C-Tabellen (wartend) und DR$-Segmente zählt ein zweiter Schritt (CockpitText)
        new CockpitSection(Kind.TEXT, "Oracle Text",
            "BESITZER, INDEX, ART, TABELLE, SPALTE, STATUS, PFLEGE, DOKUMENTE#, WARTEND#, FEHLER#, GROESSE_MB#",
            CockpitText.dbaSql(), CockpitText.sql(), "nur die Text-Indizes des angemeldeten Schemas"),
        // eigene Benutzer, die mit dem nächsten Ablauf zuerst; TAGE leer: Das Passwort läuft nicht ab
        new CockpitSection(Kind.USERS, "Benutzer",
            "BENUTZER, STATUS, ABLAUF, TAGE#, ORACLE_PROFIL, TABLESPACE, QUOTA, BELEGT_MB#, ROLLEN, LETZTE_ANMELDUNG, SITZUNGEN#, ANGELEGT",
            "SELECT u.username, u.account_status, TO_CHAR(u.expiry_date, 'YYYY-MM-DD'), TRUNC(u.expiry_date) - TRUNC(SYSDATE), u.profile,"
                + " u.default_tablespace, CASE WHEN EXISTS (SELECT 1 FROM dba_sys_privs p WHERE p.grantee = u.username"
                + " AND p.privilege = 'UNLIMITED TABLESPACE') OR q.max_bytes = -1 THEN 'unbegrenzt'"
                + " WHEN q.max_bytes > 0 THEN ROUND(q.max_bytes / 1048576) || ' MB' ELSE 'keine' END, NVL(s.mb, 0), r.rollen,"
                + " TO_CHAR(u.last_login, 'YYYY-MM-DD HH24:MI'), NVL(v.n, 0), TO_CHAR(u.created, 'YYYY-MM-DD')"
                + " FROM dba_users u LEFT JOIN dba_ts_quotas q ON q.username = u.username AND q.tablespace_name = u.default_tablespace"
                + " LEFT JOIN (SELECT owner, ROUND(SUM(bytes) / 1048576, 1) mb FROM dba_segments GROUP BY owner) s ON s.owner = u.username"
                + " LEFT JOIN (SELECT grantee, LISTAGG(granted_role, ', ' ON OVERFLOW TRUNCATE) WITHIN GROUP (ORDER BY granted_role) rollen"
                + " FROM dba_role_privs GROUP BY grantee) r ON r.grantee = u.username"
                + " LEFT JOIN (SELECT username, COUNT(*) n FROM v$session WHERE type = 'USER' GROUP BY username) v ON v.username = u.username"
                + " WHERE u.oracle_maintained = 'N' ORDER BY u.expiry_date NULLS LAST, u.username",
            "SELECT u.username, u.account_status, TO_CHAR(u.expiry_date, 'YYYY-MM-DD'), TRUNC(u.expiry_date) - TRUNC(SYSDATE), NULL,"
                + " u.default_tablespace, CASE WHEN EXISTS (SELECT 1 FROM user_sys_privs p WHERE p.username = u.username"
                + " AND p.privilege = 'UNLIMITED TABLESPACE') OR q.max_bytes = -1 THEN 'unbegrenzt'"
                + " WHEN q.max_bytes > 0 THEN ROUND(q.max_bytes / 1048576) || ' MB' ELSE 'keine' END,"
                + " (SELECT NVL(ROUND(SUM(bytes) / 1048576, 1), 0) FROM user_segments),"
                + " (SELECT LISTAGG(p.granted_role, ', ' ON OVERFLOW TRUNCATE) WITHIN GROUP (ORDER BY p.granted_role) FROM user_role_privs p"
                + " WHERE p.username = u.username), NULL, NULL, TO_CHAR(u.created, 'YYYY-MM-DD')"
                + " FROM user_users u LEFT JOIN user_ts_quotas q ON q.tablespace_name = u.default_tablespace",
            "nur der eigene Benutzer")));

    // ------------------------------------------------------------------ Benutzer

    /** Wie es um das Passwort eines Benutzers steht. */
    public enum Access {
        /** Läuft nicht ab. */
        FOREVER,
        /** Läuft irgendwann ab, aber nicht bald. */
        FINE,
        /** Läuft in höchstens {@link #WARN_DAYS} Tagen ab. */
        SOON,
        /** Abgelaufen: Die nächste Anmeldung verlangt ein neues, oder die Schonfrist läuft. */
        EXPIRED,
        /** Gesperrt. */
        LOCKED
    }

    /** Liest den Stand aus den Spalten STATUS und TAGE. */
    public static Access access(String status, String days) {
        String s = status == null ? "" : status;
        if (s.contains("LOCKED")) {
            return Access.LOCKED;
        }
        if (s.contains("EXPIRED")) {
            return Access.EXPIRED;
        }
        if (days == null || days.trim().isEmpty()) {
            return Access.FOREVER;
        }
        double d;
        try {
            d = Double.parseDouble(days.trim());
        } catch (NumberFormatException ex) {
            return Access.FINE;
        }
        return d < 0 ? Access.EXPIRED : d <= WARN_DAYS ? Access.SOON : Access.FINE;
    }

    public static List<CockpitSection> all() {
        return ALL;
    }

    // ------------------------------------------------------------------ Eisberge

    /** Wie viele Tabellen der Eisberg im Bild „Größte Objekte“ zeigt. */
    public static final int ICEBERGS = 12;

    /**
     * Spalten der Eisberg-Abfrage. SPATIAL_INDEX nennt die Indextabellen
     * ({@code MDRT_…$}) der räumlichen Indizes, durch Komma getrennt.
     */
    public static final String[] ICEBERG_COLUMNS = {"BESITZER", "TABELLE", "TABELLE_MB", "INDIZES_MB", "LOBS_MB", "SPATIAL_INDEX"};

    /**
     * Die zweite Abfrage des Abschnitts „Größte Objekte“: ordnet alle Segmente
     * ihrer Tabelle zu und liefert je Tabelle, was über Wasser (die Tabelle)
     * und was darunter liegt (Indizes, LOBs), die größten Tabellen zuerst.
     *
     * <p>In zwei Schritten: Erst bekommt jedes Segment seine unmittelbare
     * Tabelle – ein Index über {@code *_INDEXES}, ein LOB-Segment oder
     * LOB-Index über {@code *_LOBS}. Dann wird, auf Wunsch, die Indextabelle
     * eines räumlichen Index ({@code MDRT_…$}, samt ihren LOBs) über
     * {@code *_SDO_INDEX_INFO} der Tabelle zugerechnet, deren Index sie trägt;
     * sie zählt dort als Index.</p>
     *
     * @param own     {@code true}: nur die eigenen Objekte ({@code USER_*}), sonst alle Benutzer außer Oracles eigenen
     * @param spatial ob Spatial-Indextabellen ihrer Tabelle zugerechnet werden (braucht Oracle Spatial)
     */
    public static String icebergSql(boolean own, boolean spatial) {
        String owner = own ? "USER" : "s.owner";
        StringBuilder direct = new StringBuilder();
        direct.append("SELECT COALESCE(i.table_owner, ").append(owner).append(") d_owner,")
                .append(" COALESCE(i.table_name, l.table_name, s.segment_name) d_name, s.segment_type typ, s.bytes")
                .append(" FROM ").append(own ? "user_segments" : "dba_segments").append(" s")
                .append(" LEFT JOIN ").append(own ? "user_indexes" : "dba_indexes").append(" i ON s.segment_type LIKE 'INDEX%'")
                .append(own ? "" : " AND i.owner = s.owner").append(" AND i.index_name = s.segment_name")
                .append(" LEFT JOIN ").append(own ? "user_lobs" : "dba_lobs").append(" l ON s.segment_type LIKE 'LOB%'")
                .append(own ? "" : " AND l.owner = s.owner")
                .append(" AND (l.segment_name = s.segment_name OR l.index_name = s.segment_name)")
                .append(" WHERE (s.segment_type LIKE 'TABLE%' OR s.segment_type LIKE 'INDEX%' OR s.segment_type LIKE 'LOB%')");
        if (!own) {
            direct.append(" AND s.owner IN (SELECT username FROM dba_users WHERE oracle_maintained = 'N')");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT t_owner, t_name, ROUND(SUM(CASE WHEN teil = 'T' THEN bytes END) / 1048576, 1),")
                .append(" ROUND(SUM(CASE WHEN teil = 'I' THEN bytes END) / 1048576, 1),")
                .append(" ROUND(SUM(CASE WHEN teil = 'L' THEN bytes END) / 1048576, 1),");
        if (spatial) {
            sb.append(" LISTAGG(DISTINCT mdrt, ',') WITHIN GROUP (ORDER BY mdrt) FROM (SELECT")
                    .append(" NVL(x.table_owner, d.d_owner) t_owner, NVL(x.table_name, d.d_name) t_name,")
                    .append(" CASE WHEN x.table_name IS NOT NULL OR d.typ LIKE 'INDEX%' THEN 'I'")
                    .append(" WHEN d.typ LIKE 'LOB%' THEN 'L' ELSE 'T' END teil, d.bytes, x.mdrt")
                    .append(" FROM (").append(direct).append(") d LEFT JOIN (");
            if (own) {
                sb.append("SELECT DISTINCT USER mdrt_owner, si.sdo_index_table mdrt, i2.table_owner, i2.table_name")
                        .append(" FROM user_sdo_index_info si JOIN user_indexes i2 ON i2.index_name = si.index_name");
            } else {
                sb.append("SELECT DISTINCT si.sdo_index_owner mdrt_owner, si.sdo_index_table mdrt, i2.table_owner, i2.table_name")
                        .append(" FROM all_sdo_index_info si JOIN dba_indexes i2 ON i2.owner = si.sdo_index_owner")
                        .append(" AND i2.index_name = si.index_name");
            }
            sb.append(") x ON x.mdrt_owner = d.d_owner AND x.mdrt = d.d_name)");
        } else {
            sb.append(" NULL FROM (SELECT d_owner t_owner, d_name t_name,")
                    .append(" CASE WHEN typ LIKE 'INDEX%' THEN 'I' WHEN typ LIKE 'LOB%' THEN 'L' ELSE 'T' END teil, bytes")
                    .append(" FROM (").append(direct).append("))");
        }
        return "SELECT * FROM (" + sb + " GROUP BY t_owner, t_name ORDER BY SUM(bytes) DESC) WHERE ROWNUM <= " + ICEBERGS;
    }

    public static CockpitSection of(Kind kind) {
        for (CockpitSection s : ALL) {
            if (s.kind == kind) {
                return s;
            }
        }
        throw new IllegalArgumentException(String.valueOf(kind));
    }
}
