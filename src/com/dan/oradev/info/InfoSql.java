package com.dan.oradev.info;

import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Die Abfragen der Claude-Info. Alle lesen nur das Data Dictionary (USER_/ALL_,
 * für fremde Schemata wo nötig DBA_), Beispielzeilen nur auf Wunsch. Jede
 * beginnt mit der Marke {@code /* CI:name *&#47;}.
 */
public final class InfoSql {

    /** Zahlen mit Dezimalpunkt, unabhängig von der Sitzung. */
    static final String NLS = "'NLS_NUMERIC_CHARACTERS=''.,'''";

    /** Systemrechte der „Kann-Liste“ in der Reihenfolge der Ausgabe. */
    public static final List<String> CAN_PRIVILEGES = Collections.unmodifiableList(java.util.Arrays.asList(
            "CREATE SESSION", "CREATE TABLE", "CREATE VIEW", "CREATE SEQUENCE", "CREATE TRIGGER",
            "CREATE PROCEDURE", "CREATE TYPE", "CREATE MATERIALIZED VIEW", "CREATE SYNONYM", "CREATE JOB",
            "CREATE DATABASE LINK", "UNLIMITED TABLESPACE", "SELECT ANY DICTIONARY", "READ ANY TABLE",
            "SELECT ANY TABLE"));

    /** Rollen, die für Projekte zählen. */
    public static final List<String> CAN_ROLES = Collections.unmodifiableList(java.util.Arrays.asList(
            "CONNECT", "RESOURCE", "CTXAPP", "SELECT_CATALOG_ROLE", "DBA"));

    /** Pakete, deren Aufrufbarkeit geprüft wird: Besitzer und Name. */
    public static final String[][] PACKAGES = {
        {"CTXSYS", "CTX_DDL"}, {"CTXSYS", "CTX_DOC"}, {"CTXSYS", "CTX_QUERY"}, {"CTXSYS", "CTX_CLS"},
        {"CTXSYS", "CTX_ENTITY"}, {"MDSYS", "SDO_GEOM"}, {"MDSYS", "SDO_UTIL"}, {"MDSYS", "SDO_CS"},
        {"MDSYS", "SDO_GEOR"}, {"SYS", "DBMS_LOB"}, {"SYS", "DBMS_SQL"}, {"SYS", "DBMS_STATS"},
        {"SYS", "DBMS_METADATA"}, {"SYS", "DBMS_SCHEDULER"}, {"SYS", "DBMS_LOCK"}, {"SYS", "DBMS_CRYPTO"},
        {"SYS", "UTL_FILE"}, {"SYS", "UTL_HTTP"}, {"SYS", "UTL_SMTP"}, {"SYS", "DBMS_XMLGEN"},
        {"SYS", "DBMS_REDEFINITION"}, {"SYS", "DBMS_AQADM"}
    };

    /** Sichten, deren Lesbarkeit geprüft wird (gilt für den angemeldeten Benutzer). */
    public static final String[] PROBES = {
        "DBA_OBJECTS", "DBA_TABLES", "DBA_USERS", "DBA_SEGMENTS", "DBA_SYS_PRIVS", "DBA_REGISTRY",
        "V$SESSION", "V$PARAMETER", "V$DATABASE", "V$SQL", "CTXSYS.CTX_INDEXES", "MDSYS.CS_SRS"
    };

    private InfoSql() { }

    private static String o(String owner) {
        return Sql.lit(owner);
    }

    static String num(String expr) {
        return "TO_CHAR(" + expr + ", 'TM9', " + NLS + ")";
    }

    // ------------------------------------------------------------------ Umfang (für die Schätzung)

    /** Eine Zeile: Tabellen, Spalten, Views, Constraints, Indizes, Objekte, Zeilen Spezifikation/Trigger, Zeilen Bodies. */
    public static String counts(String owner, boolean own) {
        String w = own ? "" : " owner = " + o(owner) + " AND";
        String wo = own ? "" : " WHERE owner = " + o(owner);
        return "/* CI:counts */ SELECT\n"
                + " (SELECT COUNT(*) FROM " + view(own, "tables") + " WHERE" + w + " secondary = 'N' AND nested = 'NO'"
                + " AND dropped = 'NO') tabellen,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "tab_columns") + wo + ") spalten,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "views") + wo + ") views,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "constraints") + " WHERE" + w
                + " constraint_type IN ('P','U','R','C') AND generated = 'USER NAME') constraints,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "indexes") + " WHERE table_owner = "
                + (own ? "USER" : o(owner)) + ") indizes,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "objects") + " WHERE" + w + " secondary = 'N') objekte,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "source") + " WHERE" + w
                + " type IN ('PACKAGE','TYPE','TRIGGER')) zeilen_spez,\n"
                + " (SELECT COUNT(*) FROM " + view(own, "source") + " WHERE" + w
                + " type IN ('PACKAGE BODY','TYPE BODY','PROCEDURE','FUNCTION')) zeilen_body\n"
                + "  FROM dual";
    }

    // ------------------------------------------------------------------ Umgebung

    public static String env() {
        return "/* CI:env */ SELECT SYS_CONTEXT('USERENV','CURRENT_USER') cur_user,"
                + " SYS_CONTEXT('USERENV','CURRENT_SCHEMA') cur_schema,"
                + " SYS_CONTEXT('USERENV','CON_NAME') con_name, SYS_CONTEXT('USERENV','DB_NAME') db_name,"
                + " SYS_CONTEXT('USERENV','SERVICE_NAME') service_name,"
                + " SYS_CONTEXT('USERENV','INSTANCE_NAME') instance_name,"
                + " TO_CHAR(SYSDATE, 'YYYY-MM-DD HH24:MI:SS') jetzt, SESSIONTIMEZONE, DBTIMEZONE FROM dual";
    }

    public static String version() {
        return "/* CI:version */ SELECT product, version_full, status FROM product_component_version ORDER BY product";
    }

    /** Ersatz vor 18c (ohne VERSION_FULL). */
    public static String versionOld() {
        return "/* CI:version_old */ SELECT product, version, status FROM product_component_version ORDER BY product";
    }

    public static String registry() {
        return "/* CI:registry */ SELECT banner FROM all_registry_banners ORDER BY banner";
    }

    public static String nls() {
        return "/* CI:nls */ SELECT d.parameter, d.value, s.value\n"
                + "  FROM nls_database_parameters d LEFT JOIN nls_session_parameters s ON s.parameter = d.parameter\n"
                + " WHERE d.parameter IN ('NLS_CHARACTERSET','NLS_NCHAR_CHARACTERSET','NLS_LANGUAGE','NLS_TERRITORY',"
                + "'NLS_DATE_FORMAT','NLS_TIMESTAMP_FORMAT','NLS_NUMERIC_CHARACTERS','NLS_LENGTH_SEMANTICS','NLS_SORT',"
                + "'NLS_COMP','NLS_RDBMS_VERSION')\n"
                + " ORDER BY d.parameter";
    }

    public static String parameters() {
        return "/* CI:param */ SELECT name, value FROM v$parameter WHERE name IN ('max_string_size','compatible',"
                + "'db_block_size','open_cursors','processes','job_queue_processes') ORDER BY name";
    }

    /** Gelingt nur bei MAX_STRING_SIZE = EXTENDED (sonst ORA-00910). */
    public static String maxStringProbe() {
        return "/* CI:maxstring */ SELECT CAST(NULL AS VARCHAR2(32767)) FROM dual";
    }

    // ------------------------------------------------------------------ Rechte

    public static String userOwn() {
        return "/* CI:user */ SELECT username, default_tablespace, temporary_tablespace, TO_CHAR(created, 'YYYY-MM-DD'),"
                + " account_status FROM user_users";
    }

    public static String userForeign(String owner) {
        return "/* CI:user_f */ SELECT username, default_tablespace, temporary_tablespace, TO_CHAR(created, 'YYYY-MM-DD'),"
                + " account_status FROM dba_users WHERE username = " + o(owner);
    }

    public static String userForeignAll(String owner) {
        return "/* CI:user_all */ SELECT username, NULL, NULL, TO_CHAR(created, 'YYYY-MM-DD'), NULL FROM all_users"
                + " WHERE username = " + o(owner);
    }

    public static String sysPrivs() {
        return "/* CI:sysprivs */ SELECT privilege, admin_option FROM user_sys_privs ORDER BY privilege";
    }

    public static String sysPrivsForeign(String owner) {
        return "/* CI:sysprivs_f */ SELECT privilege, admin_option FROM dba_sys_privs WHERE grantee = " + o(owner)
                + " ORDER BY privilege";
    }

    public static String sessionPrivs() {
        return "/* CI:sessprivs */ SELECT privilege FROM session_privs ORDER BY privilege";
    }

    public static String roles() {
        return "/* CI:roles */ SELECT granted_role, admin_option, default_role FROM user_role_privs ORDER BY granted_role";
    }

    public static String rolesForeign(String owner) {
        return "/* CI:roles_f */ SELECT granted_role, admin_option, default_role FROM dba_role_privs WHERE grantee = "
                + o(owner) + " ORDER BY granted_role";
    }

    public static String sessionRoles() {
        return "/* CI:sessroles */ SELECT role FROM session_roles ORDER BY role";
    }

    public static String privsReceived() {
        return "/* CI:recd */ SELECT owner, table_name, type, LISTAGG(privilege, ', ') WITHIN GROUP (ORDER BY privilege),"
                + " MAX(grantable)\n  FROM user_tab_privs_recd\n GROUP BY owner, table_name, type\n ORDER BY owner, table_name";
    }

    public static String privsReceivedForeign(String owner) {
        return "/* CI:recd_f */ SELECT table_schema, table_name, type, LISTAGG(privilege, ', ') WITHIN GROUP"
                + " (ORDER BY privilege), MAX(grantable)\n  FROM all_tab_privs WHERE grantee = " + o(owner)
                + "\n GROUP BY table_schema, table_name, type\n ORDER BY table_schema, table_name";
    }

    public static String privsMade() {
        return "/* CI:made */ SELECT grantee, table_name, LISTAGG(privilege, ', ') WITHIN GROUP (ORDER BY privilege),"
                + " MAX(grantable)\n  FROM user_tab_privs_made\n GROUP BY grantee, table_name\n ORDER BY table_name, grantee";
    }

    public static String privsMadeForeign(String owner) {
        return "/* CI:made_f */ SELECT grantee, table_name, LISTAGG(privilege, ', ') WITHIN GROUP (ORDER BY privilege),"
                + " MAX(grantable)\n  FROM all_tab_privs WHERE table_schema = " + o(owner)
                + "\n GROUP BY grantee, table_name\n ORDER BY table_name, grantee";
    }

    public static String quotas() {
        return "/* CI:quotas */ SELECT tablespace_name, " + num("bytes") + ", " + num("max_bytes")
                + " FROM user_ts_quotas ORDER BY tablespace_name";
    }

    public static String quotasForeign(String owner) {
        return "/* CI:quotas_f */ SELECT tablespace_name, " + num("bytes") + ", " + num("max_bytes")
                + " FROM dba_ts_quotas WHERE username = " + o(owner) + " ORDER BY tablespace_name";
    }

    /** Directories; ihre Rechte kommen aus {@link #privsReceived()} (Art DIRECTORY), nicht je Directory aus ALL_TAB_PRIVS. */
    public static String directories() {
        return "/* CI:dirs */ SELECT directory_name, directory_path FROM all_directories ORDER BY directory_name";
    }

    public static String packages() {
        StringBuilder in = new StringBuilder();
        for (String[] p : PACKAGES) {
            if (in.length() > 0) {
                in.append(", ");
            }
            in.append("('").append(p[0]).append("','").append(p[1]).append("')");
        }
        return "/* CI:packages */ SELECT owner, object_name FROM all_objects WHERE object_type = 'PACKAGE'"
                + " AND (owner, object_name) IN (" + in + ")";
    }

    /** Lesbarkeit einer Sicht; die Marke trägt den Namen der Sicht. */
    public static String probe(String view) {
        return "/* CI:probe:" + view + " */ SELECT COUNT(*) FROM (SELECT 1 FROM " + view + " WHERE ROWNUM = 1)";
    }

    // ------------------------------------------------------------------ Objekte

    /** Sicht des eigenen Schemas ({@code USER_…}) oder aller zugänglichen ({@code ALL_…}). */
    static String view(boolean own, String name) {
        return (own ? "user_" : "all_") + name;
    }

    /**
     * Bedingung auf den Besitzer: im eigenen Schema keine – die USER_-Sichten prüfen keine Zugriffsrechte je Objekt
     * und sind darum viel schneller als ALL_ mit Besitzer.
     */
    static String ownerIs(boolean own, String column, String owner) {
        return own ? "1 = 1" : column + " = " + o(owner);
    }

    public static String objectCounts(String owner, boolean own) {
        return "/* CI:objcount */ SELECT object_type, COUNT(*), SUM(CASE WHEN status <> 'VALID' THEN 1 ELSE 0 END)\n"
                + "  FROM " + view(own, "objects") + " WHERE " + ownerIs(own, "owner", owner)
                + " AND secondary = 'N' AND object_name NOT LIKE 'BIN$%'\n GROUP BY object_type ORDER BY object_type";
    }

    public static String invalid(String owner, boolean own) {
        return "/* CI:invalid */ SELECT object_type, object_name, status FROM " + view(own, "objects") + " WHERE "
                + ownerIs(own, "owner", owner) + " AND status <> 'VALID' AND secondary = 'N'"
                + " AND object_name NOT LIKE 'BIN$%' ORDER BY object_type, object_name";
    }

    public static String errors(String owner, boolean own) {
        return "/* CI:errors */ SELECT type, name, line, position, attribute, text FROM " + view(own, "errors")
                + " WHERE " + ownerIs(own, "owner", owner) + " ORDER BY name, type, sequence";
    }

    public static String segments() {
        return "/* CI:segments */ SELECT segment_name, segment_type, " + num("SUM(bytes)")
                + " FROM user_segments GROUP BY segment_name, segment_type";
    }

    public static String segmentsForeign(String owner) {
        return "/* CI:segments_f */ SELECT segment_name, segment_type, " + num("SUM(bytes)")
                + " FROM dba_segments WHERE owner = " + o(owner) + " GROUP BY segment_name, segment_type";
    }

    // ------------------------------------------------------------------ Tabellen

    /** Bedingung für „richtige“ Tabellen wie im Schema-Profil, dazu ohne Container von Materialized Views. */
    static String tableFilter(String t, String owner, boolean own) {
        return ownerIs(own, t + ".owner", owner) + " AND " + t + ".nested = 'NO' AND " + t + ".secondary = 'N' AND "
                + t + ".dropped = 'NO' AND (" + t + ".iot_type IS NULL OR " + t + ".iot_type = 'IOT')"
                + " AND " + t + ".table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND " + t
                + ".table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " AND NOT EXISTS (SELECT 1 FROM " + view(own, "mviews") + " v WHERE "
                + (own ? "" : "v.owner = " + t + ".owner AND ") + "v.mview_name = " + t + ".table_name)";
    }

    /** Verknüpfung zweier Sichten über den Besitzer; im eigenen Schema entfällt sie. */
    private static String sameOwner(boolean own, String a, String b) {
        return own ? "" : a + ".owner = " + b + ".owner AND ";
    }

    public static String tables(String owner, boolean own) {
        return "/* CI:tables */ SELECT t.table_name, " + num("s.num_rows") + ", TO_CHAR(s.last_analyzed, 'YYYY-MM-DD HH24:MI'),"
                + " s.stale_stats, t.partitioned, t.iot_type, t.temporary, t.duration, t.tablespace_name,"
                + " t.compression, m.comments,\n"
                + "       (SELECT 'J' FROM " + view(own, "external_tables") + " e WHERE " + sameOwner(own, "e", "t")
                + "e.table_name = t.table_name)\n"
                + "  FROM " + view(own, "tables") + " t\n"
                + "  LEFT JOIN " + view(own, "tab_statistics") + " s ON " + sameOwner(own, "s", "t")
                + "s.table_name = t.table_name AND s.object_type = 'TABLE'\n"
                + "  LEFT JOIN " + view(own, "tab_comments") + " m ON " + sameOwner(own, "m", "t")
                + "m.table_name = t.table_name\n"
                + " WHERE " + tableFilter("t", owner, own) + "\n ORDER BY t.table_name";
    }

    /** Spalten von Tabellen und Views; die Vorgabe (LONG) steht zuletzt. */
    public static String columns(String owner, boolean own) {
        return "/* CI:columns */ SELECT c.table_name, c.column_id, c.column_name, c.data_type, c.data_type_owner,"
                + " c.char_length, c.char_used, c.data_precision, c.data_scale, c.data_length, c.nullable,"
                + " c.virtual_column, c.identity_column, c.default_on_null, k.comments, c.data_default\n"
                + "  FROM " + view(own, "tab_cols") + " c\n"
                + "  LEFT JOIN " + view(own, "col_comments") + " k ON " + sameOwner(own, "k", "c")
                + "k.table_name = c.table_name AND k.column_name = c.column_name\n"
                + " WHERE " + ownerIs(own, "c.owner", owner) + " AND c.hidden_column = 'NO'"
                + " AND c.table_name NOT LIKE 'BIN$%'\n"
                + " ORDER BY c.table_name, c.column_id";
    }

    public static String lobs(String owner, boolean own) {
        return "/* CI:lobs */ SELECT table_name, column_name, securefile, segment_name FROM " + view(own, "lobs")
                + " WHERE " + ownerIs(own, "owner", owner);
    }

    /**
     * Constraints mit Spalten; beim Fremdschlüssel Tabelle und Spalten des Ziels. Im eigenen Schema über
     * USER_-Sichten, ein Ziel in einem anderen Schema wird dann über ALL_ nachgeschlagen (nur für diese Zeilen).
     */
    public static String constraints(String owner, boolean own) {
        if (!own) {
            return "/* CI:constraints */ SELECT c.table_name, c.constraint_name, c.constraint_type,\n"
                    + "       (SELECT LISTAGG(cc.column_name, ', ') WITHIN GROUP (ORDER BY cc.position) FROM all_cons_columns cc\n"
                    + "         WHERE cc.owner = c.owner AND cc.constraint_name = c.constraint_name"
                    + " AND cc.table_name = c.table_name),\n"
                    + "       r.owner, r.table_name,\n"
                    + "       (SELECT LISTAGG(rc.column_name, ', ') WITHIN GROUP (ORDER BY rc.position) FROM all_cons_columns rc\n"
                    + "         WHERE rc.owner = r.owner AND rc.constraint_name = r.constraint_name"
                    + " AND rc.table_name = r.table_name),\n"
                    + "       c.delete_rule, c.status, c.validated, c.deferrable, c.deferred, c.generated, c.index_name,"
                    + " c.search_condition_vc\n"
                    + "  FROM all_constraints c\n"
                    + "  LEFT JOIN all_constraints r ON r.owner = c.r_owner AND r.constraint_name = c.r_constraint_name\n"
                    + " WHERE c.owner = " + o(owner) + " AND c.constraint_type IN ('P','U','R','C')"
                    + " AND c.table_name NOT LIKE 'BIN$%'\n"
                    + " ORDER BY c.table_name, DECODE(c.constraint_type, 'P', 1, 'U', 2, 'R', 3, 4), c.constraint_name";
        }
        return "/* CI:constraints */ SELECT c.table_name, c.constraint_name, c.constraint_type,\n"
                + "       (SELECT LISTAGG(cc.column_name, ', ') WITHIN GROUP (ORDER BY cc.position) FROM user_cons_columns cc\n"
                + "         WHERE cc.constraint_name = c.constraint_name AND cc.table_name = c.table_name),\n"
                + "       c.r_owner,\n"
                + "       COALESCE(r.table_name, (SELECT x.table_name FROM all_constraints x WHERE c.r_owner <> USER"
                + " AND x.owner = c.r_owner AND x.constraint_name = c.r_constraint_name)),\n"
                + "       COALESCE((SELECT LISTAGG(rc.column_name, ', ') WITHIN GROUP (ORDER BY rc.position)"
                + " FROM user_cons_columns rc\n"
                + "                  WHERE rc.constraint_name = r.constraint_name AND rc.table_name = r.table_name),\n"
                + "                (SELECT LISTAGG(ac.column_name, ', ') WITHIN GROUP (ORDER BY ac.position)"
                + " FROM all_cons_columns ac\n"
                + "                  WHERE c.r_owner <> USER AND ac.owner = c.r_owner"
                + " AND ac.constraint_name = c.r_constraint_name)),\n"
                + "       c.delete_rule, c.status, c.validated, c.deferrable, c.deferred, c.generated, c.index_name,"
                + " c.search_condition_vc\n"
                + "  FROM user_constraints c\n"
                + "  LEFT JOIN user_constraints r ON c.r_owner = USER AND r.constraint_name = c.r_constraint_name\n"
                + " WHERE c.constraint_type IN ('P','U','R','C') AND c.table_name NOT LIKE 'BIN$%'\n"
                + " ORDER BY c.table_name, DECODE(c.constraint_type, 'P', 1, 'U', 2, 'R', 3, 4), c.constraint_name";
    }

    public static String indexes(String owner, boolean own) {
        if (!own) {
            return "/* CI:indexes */ SELECT i.table_name, i.index_name, i.index_type, i.uniqueness,\n"
                    + "       (SELECT LISTAGG(ic.column_name || CASE WHEN ic.descend = 'DESC' THEN ' DESC' END, ', ')"
                    + " WITHIN GROUP (ORDER BY ic.column_position)\n"
                    + "          FROM all_ind_columns ic WHERE ic.index_owner = i.owner AND ic.index_name = i.index_name),\n"
                    + "       i.ityp_owner, i.ityp_name, i.parameters, i.status, i.domidx_opstatus, i.partitioned,"
                    + " i.owner, i.table_type\n"
                    + "  FROM all_indexes i\n"
                    + " WHERE i.table_owner = " + o(owner) + " AND i.index_type <> 'LOB'\n"
                    + " ORDER BY i.table_name, i.index_name";
        }
        return "/* CI:indexes */ SELECT i.table_name, i.index_name, i.index_type, i.uniqueness,\n"
                + "       (SELECT LISTAGG(ic.column_name || CASE WHEN ic.descend = 'DESC' THEN ' DESC' END, ', ')"
                + " WITHIN GROUP (ORDER BY ic.column_position)\n"
                + "          FROM user_ind_columns ic WHERE ic.index_name = i.index_name),\n"
                + "       i.ityp_owner, i.ityp_name, i.parameters, i.status, i.domidx_opstatus, i.partitioned,"
                + " USER, i.table_type\n"
                + "  FROM user_indexes i\n"
                + " WHERE i.table_owner = USER AND i.index_type <> 'LOB'\n"
                + " ORDER BY i.table_name, i.index_name";
    }

    /** Ausdrücke funktionsbasierter Indizes; der Ausdruck (LONG) zuletzt. */
    public static String indexExpressions(String owner, boolean own) {
        return "/* CI:indexpr */ SELECT index_name, column_position, column_expression FROM "
                + view(own, "ind_expressions") + " WHERE " + ownerIs(own, "table_owner", owner)
                + " ORDER BY index_name, column_position";
    }

    public static String partitioned(String owner, boolean own) {
        return "/* CI:parts */ SELECT p.table_name, p.partitioning_type, p.subpartitioning_type, " + num("p.partition_count")
                + ", p.interval,\n"
                + "       (SELECT LISTAGG(k.column_name, ', ') WITHIN GROUP (ORDER BY k.column_position)"
                + " FROM " + view(own, "part_key_columns") + " k\n"
                + "         WHERE " + sameOwner(own, "k", "p") + "k.name = p.table_name AND k.object_type = 'TABLE')\n"
                + "  FROM " + view(own, "part_tables") + " p WHERE " + ownerIs(own, "p.owner", owner)
                + " ORDER BY p.table_name";
    }

    public static String identityColumns(String owner, boolean own) {
        return "/* CI:identity */ SELECT table_name, column_name, generation_type, sequence_name FROM "
                + view(own, "tab_identity_cols") + " WHERE " + ownerIs(own, "owner", owner)
                + " ORDER BY table_name, column_name";
    }

    public static String triggers(String owner, boolean own) {
        return "/* CI:triggers */ SELECT trigger_name, table_name, base_object_type, trigger_type, triggering_event,"
                + " status, when_clause FROM " + view(own, "triggers") + " WHERE " + ownerIs(own, "owner", owner)
                + " ORDER BY table_name, trigger_name";
    }

    // ------------------------------------------------------------------ weitere Objekte

    public static String sequences(String owner, boolean own) {
        return "/* CI:sequences */ SELECT sequence_name, " + num("min_value") + ", " + num("max_value") + ", "
                + num("increment_by") + ", cycle_flag, order_flag, " + num("cache_size") + ", " + num("last_number")
                + " FROM " + view(own, "sequences") + " WHERE " + ownerIs(own, "sequence_owner", owner)
                + " ORDER BY sequence_name";
    }

    /** Views mit Kommentar; der Text (LONG) zuletzt. */
    public static String views(String owner, boolean own) {
        return "/* CI:views */ SELECT v.view_name, m.comments, v.text\n"
                + "  FROM " + view(own, "views") + " v LEFT JOIN " + view(own, "tab_comments") + " m ON "
                + sameOwner(own, "m", "v") + "m.table_name = v.view_name\n"
                + " WHERE " + ownerIs(own, "v.owner", owner) + " ORDER BY v.view_name";
    }

    /** Materialized Views; die Abfrage (LONG) zuletzt. */
    public static String mviews(String owner, boolean own) {
        return "/* CI:mviews */ SELECT mview_name, refresh_mode, refresh_method, build_mode,"
                + " TO_CHAR(last_refresh_date, 'YYYY-MM-DD HH24:MI'), staleness, updatable, query\n"
                + "  FROM " + view(own, "mviews") + " WHERE " + ownerIs(own, "owner", owner) + " ORDER BY mview_name";
    }

    public static String synonyms(String owner, boolean own) {
        return own ? "/* CI:synonyms */ SELECT USER, synonym_name, table_owner, table_name, db_link FROM user_synonyms"
                + " ORDER BY synonym_name"
                : "/* CI:synonyms */ SELECT owner, synonym_name, table_owner, table_name, db_link FROM all_synonyms"
                + " WHERE owner = " + o(owner) + " ORDER BY synonym_name";
    }

    public static String publicSynonyms(String owner) {
        return "/* CI:pubsyn */ SELECT owner, synonym_name, table_owner, table_name, db_link FROM all_synonyms"
                + " WHERE owner = 'PUBLIC' AND table_owner = " + o(owner) + " ORDER BY synonym_name";
    }

    public static String types(String owner, boolean own) {
        return "/* CI:types */ SELECT type_name, typecode, " + num("attributes") + ", " + num("methods")
                + ", final, instantiable, supertype_name FROM " + view(own, "types") + " WHERE "
                + ownerIs(own, "owner", owner) + " ORDER BY type_name";
    }

    /**
     * Zeilen je Einheit und eine Prüfsumme des Quelltexts, in der Datenbank gebildet (ORA_HASH je Zeile mit der
     * Zeilennummer als Startwert, summiert): So erkennt der Vergleich zweier Claude-Infos geänderten Code auch bei
     * Bodies, deren Text nicht gelesen wird – ohne den Text zu übertragen.
     */
    public static String sourceLines(String owner, boolean own) {
        return "/* CI:srclines */ SELECT name, type, " + num("COUNT(*)") + ", "
                + num("SUM(ORA_HASH(text, 4294967295, line))") + " FROM " + view(own, "source") + " WHERE "
                + ownerIs(own, "owner", owner) + " AND name NOT LIKE 'BIN$%' GROUP BY name, type ORDER BY type, name";
    }

    /** Quelltext der Arten; Spezifikationen und Trigger immer, Bodies nur auf Wunsch. */
    public static String source(String owner, boolean own, boolean bodies) {
        List<String> types = new ArrayList<String>(java.util.Arrays.asList("'PACKAGE'", "'TYPE'", "'TRIGGER'"));
        if (bodies) {
            types.addAll(java.util.Arrays.asList("'PACKAGE BODY'", "'TYPE BODY'", "'PROCEDURE'", "'FUNCTION'"));
        }
        return "/* CI:source */ SELECT type, name, line, text FROM " + view(own, "source") + " WHERE "
                + ownerIs(own, "owner", owner) + " AND name NOT LIKE 'BIN$%' AND type IN (" + String.join(", ", types)
                + ")\n ORDER BY type, name, line";
    }

    /** Parameter eigenständiger Prozeduren und Funktionen (Position 0 = Rückgabe). */
    public static String arguments(String owner, boolean own) {
        return "/* CI:args */ SELECT object_name, overload, position, argument_name, in_out, data_type, type_owner,"
                + " type_name, type_subname, pls_type, defaulted\n"
                + "  FROM " + view(own, "arguments") + " WHERE " + ownerIs(own, "owner", owner)
                + " AND package_name IS NULL AND data_level = 0\n"
                + " ORDER BY object_name, overload, sequence";
    }

    public static String jobs(String owner, boolean own) {
        return "/* CI:jobs */ SELECT job_name, job_type, enabled, state, schedule_name, repeat_interval,"
                + " TO_CHAR(next_run_date, 'YYYY-MM-DD HH24:MI'), comments, job_action\n"
                + "  FROM " + view(own, "scheduler_jobs") + " WHERE " + ownerIs(own, "owner", owner)
                + " ORDER BY job_name";
    }

    public static String dbLinks(String owner, boolean own) {
        return "/* CI:dblinks */ SELECT db_link, username, host, TO_CHAR(created, 'YYYY-MM-DD') FROM "
                + view(own, "db_links") + " WHERE " + ownerIs(own, "owner", owner) + " ORDER BY db_link";
    }

    // ------------------------------------------------------------------ Spatial

    /**
     * Spatial-Metadaten, eine Zeile je Dimension in der Reihenfolge von DIMINFO (ROWNUM vor dem Sortieren);
     * Einträge ohne Dimensionen bleiben über den äußeren Join erhalten. Im eigenen Schema über
     * {@code USER_SDO_GEOM_METADATA}: Nur dort stehen auch Einträge, deren Tabelle es nicht mehr gibt –
     * {@code ALL_SDO_GEOM_METADATA} zeigt nur Einträge zu vorhandenen, zugänglichen Tabellen.
     */
    public static String geomMetadata(String owner, boolean own) {
        return "/* CI:sdometa */ SELECT table_name, column_name, srid, dimname, lb, ub, tol FROM (\n"
                + "  SELECT m.table_name, m.column_name, " + num("m.srid") + " srid, d.sdo_dimname dimname, "
                + num("d.sdo_lb") + " lb, " + num("d.sdo_ub") + " ub, " + num("d.sdo_tolerance") + " tol, ROWNUM rn\n"
                + (own ? "    FROM user_sdo_geom_metadata m, TABLE(m.diminfo) (+) d)\n"
                : "    FROM all_sdo_geom_metadata m, TABLE(m.diminfo) (+) d\n   WHERE m.owner = " + o(owner) + ")\n")
                + " ORDER BY table_name, column_name, rn";
    }

    public static String srsNames(List<String> srids) {
        StringBuilder in = new StringBuilder();
        for (String s : srids) {
            if (s != null && s.matches("\\d+")) {
                if (in.length() > 0) {
                    in.append(", ");
                }
                in.append(s);
            }
        }
        return "/* CI:srs */ SELECT " + num("srid") + ", cs_name FROM mdsys.cs_srs WHERE srid IN ("
                + (in.length() == 0 ? "NULL" : in) + ")";
    }

    public static String georaster(String owner, boolean own) {
        return "/* CI:georaster */ SELECT table_name, column_name, rdt_table_name, " + num("COUNT(*)")
                + " FROM " + view(own, "sdo_geor_sysdata") + " WHERE " + ownerIs(own, "owner", owner)
                + " GROUP BY table_name, column_name, rdt_table_name ORDER BY 1, 2";
    }

    // ------------------------------------------------------------------ Oracle Text und JSON

    public static String textIndexes(String owner, boolean own) {
        return own ? "/* CI:ctxidx */ SELECT * FROM ctx_user_indexes ORDER BY idx_name"
                : "/* CI:ctxidx */ SELECT * FROM ctx_indexes WHERE idx_owner = " + o(owner) + " ORDER BY idx_name";
    }

    public static String textIndexObjects(String owner, boolean own) {
        return own ? "/* CI:ctxobj */ SELECT ixo_index_name, ixo_class, ixo_object FROM ctx_user_index_objects"
                + " ORDER BY ixo_index_name, ixo_class"
                : "/* CI:ctxobj */ SELECT ixo_index_name, ixo_class, ixo_object FROM ctx_index_objects"
                + " WHERE ixo_index_owner = " + o(owner) + " ORDER BY ixo_index_name, ixo_class";
    }

    public static String textIndexValues(String owner, boolean own) {
        return own ? "/* CI:ctxval */ SELECT ixv_index_name, ixv_class, ixv_attribute, ixv_value FROM ctx_user_index_values"
                + " ORDER BY ixv_index_name, ixv_class, ixv_attribute"
                : "/* CI:ctxval */ SELECT ixv_index_name, ixv_class, ixv_attribute, ixv_value FROM ctx_index_values"
                + " WHERE ixv_index_owner = " + o(owner) + " ORDER BY ixv_index_name, ixv_class, ixv_attribute";
    }

    public static String textPreferences(String owner, boolean own) {
        return own ? "/* CI:ctxpref */ SELECT pre_name, pre_class, pre_object FROM ctx_user_preferences ORDER BY pre_name"
                : "/* CI:ctxpref */ SELECT pre_name, pre_class, pre_object FROM ctx_preferences WHERE pre_owner = "
                + o(owner) + " ORDER BY pre_name";
    }

    public static String textSectionGroups(String owner, boolean own) {
        return own ? "/* CI:ctxsg */ SELECT sgp_name, sgp_type FROM ctx_user_section_groups ORDER BY sgp_name"
                : "/* CI:ctxsg */ SELECT sgp_name, sgp_type FROM ctx_section_groups WHERE sgp_owner = " + o(owner)
                + " ORDER BY sgp_name";
    }

    public static String textSections(String owner, boolean own) {
        return own ? "/* CI:ctxsec */ SELECT sec_section_group, sec_type, sec_name, sec_tag FROM ctx_user_sections"
                + " ORDER BY sec_section_group, sec_name"
                : "/* CI:ctxsec */ SELECT sec_section_group, sec_type, sec_name, sec_tag FROM ctx_sections"
                + " WHERE sec_owner = " + o(owner) + " ORDER BY sec_section_group, sec_name";
    }

    public static String textStoplists(String owner, boolean own) {
        return own ? "/* CI:ctxstop */ SELECT spl_name, spl_type, " + num("spl_count") + " FROM ctx_user_stoplists"
                + " ORDER BY spl_name"
                : "/* CI:ctxstop */ SELECT spl_name, spl_type, " + num("spl_count") + " FROM ctx_stoplists"
                + " WHERE spl_owner = " + o(owner) + " ORDER BY spl_name";
    }

    public static String textThesauri(String owner, boolean own) {
        return own ? "/* CI:ctxthes */ SELECT ths_name FROM ctx_user_thesauri ORDER BY ths_name"
                : "/* CI:ctxthes */ SELECT ths_name FROM ctx_thesauri WHERE ths_owner = " + o(owner) + " ORDER BY ths_name";
    }

    /** Extraktions-Policies: nur im eigenen Schema (Oracle hat keine ALL-Sicht). */
    public static String textPolicies() {
        return "/* CI:ctxpol */ SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name";
    }

    public static String jsonColumns(String owner, boolean own) {
        return "/* CI:json */ SELECT table_name, column_name, format, data_type FROM " + view(own, "json_columns")
                + " WHERE " + ownerIs(own, "owner", owner) + " ORDER BY table_name, column_name";
    }

    // ------------------------------------------------------------------ Beispielzeilen

    /**
     * Bis zu {@link InfoOptions#SAMPLE_ROWS} Zeilen einer Tabelle; jede Spalte als
     * gekürzter Text, Geometrie als Kurzform, BLOB als Größe.
     *
     * @param cols Spalten als {Name, Datentyp}
     */
    public static String sample(String owner, String table, List<String[]> cols) {
        StringBuilder sel = new StringBuilder();
        for (String[] c : cols) {
            if (sel.length() > 0) {
                sel.append(",\n       ");
            }
            sel.append(sampleExpr("t." + Sql.name(c[0]), c[1]));
        }
        return "/* CI:sample:" + table + " */ SELECT " + (sel.length() == 0 ? "NULL" : sel) + "\n  FROM "
                + Sql.ident(owner, table) + " t WHERE ROWNUM <= " + InfoOptions.SAMPLE_ROWS;
    }

    static String sampleExpr(String c, String type) {
        int n = InfoOptions.SAMPLE_CHARS;
        String t = type == null ? "" : type.toUpperCase(java.util.Locale.ROOT);
        if (t.equals("VARCHAR2") || t.equals("NVARCHAR2") || t.equals("CHAR") || t.equals("NCHAR")) {
            return "SUBSTR(" + c + ", 1, " + n + ")";
        }
        if (t.equals("NUMBER") || t.equals("FLOAT") || t.startsWith("BINARY_")) {
            return num(c);
        }
        if (t.equals("DATE")) {
            return "TO_CHAR(" + c + ", 'YYYY-MM-DD HH24:MI:SS')";
        }
        if (t.startsWith("TIMESTAMP")) {
            return "TO_CHAR(" + c + ", 'YYYY-MM-DD HH24:MI:SS.FF3')";
        }
        if (t.startsWith("INTERVAL")) {
            return "TO_CHAR(" + c + ")";
        }
        if (t.equals("CLOB") || t.equals("NCLOB")) {
            return "DBMS_LOB.SUBSTR(" + c + ", " + n + ", 1)";
        }
        if (t.equals("BLOB")) {
            return "CASE WHEN " + c + " IS NOT NULL THEN 'BLOB, ' || DBMS_LOB.GETLENGTH(" + c + ") || ' Bytes' END";
        }
        if (t.equals("RAW")) {
            return "SUBSTR(RAWTOHEX(" + c + "), 1, 64)";
        }
        if (t.equals("ROWID") || t.equals("UROWID")) {
            return "ROWIDTOCHAR(" + c + ")";
        }
        if (t.equals("JSON")) {
            return "DBMS_LOB.SUBSTR(JSON_SERIALIZE(" + c + " RETURNING CLOB), " + n + ", 1)";
        }
        if (t.equals("SDO_GEOMETRY")) {
            return "CASE WHEN " + c + " IS NOT NULL THEN 'SDO_GEOMETRY(' || " + c + ".sdo_gtype || ', ' || NVL(TO_CHAR("
                    + c + ".sdo_srid), 'NULL') || ')' END";
        }
        return "CASE WHEN " + c + " IS NOT NULL THEN '(" + t.replace("'", "") + ")' END";
    }

    // ------------------------------------------------------------------ DDL

    /** Trennzeichen im Ergebnis des Massenabrufs: vor dem Namen und zwischen Name und DDL. */
    public static final char BULK_NAME = '\u0001';
    public static final char BULK_DDL = '\u0002';
    /** Höchstlänge des Namensfilters je Block (der Filter ist ein VARCHAR2). */
    static final int BULK_FILTER_MAX = 24000;

    /**
     * Massenabruf der DDL: ein Block je Gruppe von Namen. {@code DBMS_METADATA.OPEN} mit Filter auf Schema und
     * Namen, die Transform-Einstellungen gelten nur für diesen Griff (nichts an der Sitzung), {@code FETCH_DDL}
     * bis zum Ende. Rückgabe ({@code ?}): je Objekt {@link #BULK_NAME} Name {@link #BULK_DDL} DDL.
     *
     * @param type {@code TABLE} oder {@code INDEX}
     */
    public static List<String> ddlBulk(String type, String owner, List<String> names) {
        List<String> blocks = new ArrayList<String>();
        StringBuilder in = new StringBuilder();
        for (int i = 0; i <= names.size(); i++) {
            boolean last = i == names.size();
            String lit = last ? null : Sql.lit(names.get(i));
            if (in.length() > 0 && (last || in.length() + lit.length() + 2 > BULK_FILTER_MAX)) {
                blocks.add(ddlBlock(type, owner, "IN (" + in + ")"));
                in.setLength(0);
            }
            if (!last) {
                if (in.length() > 0) {
                    in.append(",");
                }
                in.append(lit);
            }
        }
        return blocks;
    }

    private static String ddlBlock(String type, String owner, String nameExpr) {
        String t = "  DBMS_METADATA.SET_TRANSFORM_PARAM(th, ";
        return "/* CI:ddlbulk:" + type + " */ DECLARE\n"
                + "  h NUMBER;\n  th NUMBER;\n  d sys.ku$_ddls;\n  r CLOB;\n  n VARCHAR2(400);\n"
                + "BEGIN\n"
                + "  h := DBMS_METADATA.OPEN(" + Sql.lit(type) + ");\n"
                + "  DBMS_METADATA.SET_FILTER(h, 'SCHEMA', " + o(owner) + ");\n"
                + "  DBMS_METADATA.SET_FILTER(h, 'NAME_EXPR', " + Sql.lit(nameExpr) + ");\n"
                + "  DBMS_METADATA.SET_PARSE_ITEM(h, 'NAME');\n"
                + "  th := DBMS_METADATA.ADD_TRANSFORM(h, 'DDL');\n"
                + t + "'SEGMENT_ATTRIBUTES', FALSE);\n"
                + t + "'STORAGE', FALSE);\n"
                + t + "'TABLESPACE', FALSE);\n"
                + t + "'SQLTERMINATOR', TRUE);\n"
                + t + "'PRETTY', TRUE);\n"
                + ("TABLE".equals(type) ? t + "'CONSTRAINTS', TRUE);\n" + t + "'REF_CONSTRAINTS', TRUE);\n" : "")
                + "  BEGIN\n  " + t + "'EMIT_SCHEMA', FALSE);\n  EXCEPTION WHEN OTHERS THEN NULL;\n  END;\n"
                + "  DBMS_LOB.CREATETEMPORARY(r, TRUE);\n"
                + "  LOOP\n"
                + "    d := DBMS_METADATA.FETCH_DDL(h);\n"
                + "    EXIT WHEN d IS NULL;\n"
                + "    FOR i IN 1 .. d.COUNT LOOP\n"
                + "      n := NULL;\n"
                + "      IF d(i).parsedItems IS NOT NULL AND d(i).parsedItems.COUNT > 0 THEN\n"
                + "        n := d(i).parsedItems(1).value;\n"
                + "      END IF;\n"
                + "      DBMS_LOB.APPEND(r, CHR(1) || n || CHR(2));\n"
                + "      IF d(i).ddlText IS NOT NULL THEN\n"
                + "        DBMS_LOB.APPEND(r, d(i).ddlText);\n"
                + "      END IF;\n"
                + "    END LOOP;\n"
                + "  END LOOP;\n"
                + "  DBMS_METADATA.CLOSE(h);\n"
                + "  ? := r;\n"
                + "END;";
    }

    /** Stellt DBMS_METADATA für die Sitzung auf schlichte DDL (ohne Speicher- und Tablespace-Angaben). */
    public static String ddlTransforms() {
        String p = "DBMS_METADATA.SET_TRANSFORM_PARAM(DBMS_METADATA.SESSION_TRANSFORM, ";
        return "/* CI:ddlset */ BEGIN\n"
                + "  " + p + "'SEGMENT_ATTRIBUTES', FALSE);\n"
                + "  " + p + "'STORAGE', FALSE);\n"
                + "  " + p + "'TABLESPACE', FALSE);\n"
                + "  " + p + "'SQLTERMINATOR', TRUE);\n"
                + "  " + p + "'PRETTY', TRUE);\n"
                + "  " + p + "'CONSTRAINTS', TRUE);\n"
                + "  " + p + "'REF_CONSTRAINTS', TRUE);\n"
                + "  BEGIN\n    " + p + "'EMIT_SCHEMA', FALSE);\n  EXCEPTION WHEN OTHERS THEN NULL;\n  END;\n"
                + "END;";
    }

    /** Setzt DBMS_METADATA für die Sitzung zurück. */
    public static String ddlReset() {
        return "/* CI:ddlreset */ BEGIN\n  DBMS_METADATA.SET_TRANSFORM_PARAM(DBMS_METADATA.SESSION_TRANSFORM, 'DEFAULT', TRUE);\n"
                + "END;";
    }

    public static String ddl(String type, String owner, String name) {
        return "/* CI:ddl:" + type + ":" + name + " */ SELECT DBMS_METADATA.GET_DDL(" + Sql.lit(type) + ", "
                + Sql.lit(name) + ", " + o(owner) + ") FROM dual";
    }
}
