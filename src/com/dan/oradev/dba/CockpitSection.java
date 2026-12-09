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
    public enum Kind { SESSIONS, LOCKS, STORAGE, SEGMENTS, INVALID, TOP_SQL }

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
            "TABLESPACE, INHALT, BELEGT_MB#, MAXIMAL_MB#, BELEGT_PROZENT#",
            "SELECT m.tablespace_name, t.contents, ROUND(m.used_space * t.block_size / 1048576),"
                + " ROUND(m.tablespace_size * t.block_size / 1048576), ROUND(m.used_percent, 1)"
                + " FROM dba_tablespace_usage_metrics m JOIN dba_tablespaces t ON t.tablespace_name = m.tablespace_name"
                + " ORDER BY m.used_percent DESC",
            "SELECT tablespace_name, NULL, ROUND(SUM(bytes) / 1048576), NULL, NULL FROM user_segments"
                + " GROUP BY tablespace_name ORDER BY 3 DESC",
            "nur der Platz der eigenen Objekte je Tablespace"),
        new CockpitSection(Kind.SEGMENTS, "Größte Objekte",
            "BESITZER, NAME, ART, TABLESPACE, MB#",
            "SELECT owner, segment_name, segment_type, tablespace_name, mb FROM ("
                + "SELECT owner, segment_name, segment_type, tablespace_name, ROUND(bytes / 1048576, 1) mb"
                + " FROM dba_segments WHERE owner IN (SELECT username FROM dba_users WHERE oracle_maintained = 'N')"
                + " ORDER BY bytes DESC) WHERE ROWNUM <= 50",
            "SELECT USER, segment_name, segment_type, tablespace_name, mb FROM ("
                + "SELECT segment_name, segment_type, tablespace_name, ROUND(bytes / 1048576, 1) mb"
                + " FROM user_segments ORDER BY bytes DESC) WHERE ROWNUM <= 50",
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
            null, "braucht Leserecht auf V$SQLAREA")));

    public static List<CockpitSection> all() {
        return ALL;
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
