package com.dan.oradev.meta;

import com.dan.oradev.sql.Sql;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Die Katalogabfragen des Werkzeugs an einer Stelle. Alle lesen die
 * {@code ALL_}-Sichten, zeigen also, was die angemeldete Sitzung sehen darf.
 */
public final class Catalog {

    /** Objektarten des Baums: Art in {@code ALL_OBJECTS} und Beschriftung. */
    public static final String[][] CATEGORIES = {
        {"TABLE", "Tabellen"}, {"VIEW", "Views"}, {"MATERIALIZED VIEW", "Materialized Views"},
        {"INDEX", "Indizes"}, {"PACKAGE", "Packages"}, {"PROCEDURE", "Prozeduren"},
        {"FUNCTION", "Funktionen"}, {"TRIGGER", "Trigger"}, {"TYPE", "Typen"},
        {"SEQUENCE", "Sequenzen"}, {"SYNONYM", "Synonyme"}
    };

    private static final Set<String> RELATIONS = new HashSet<String>(Arrays.asList(
            "TABLE", "VIEW", "MATERIALIZED VIEW"));
    private static final Set<String> SOURCES = new HashSet<String>(Arrays.asList(
            "PACKAGE", "PACKAGE BODY", "PROCEDURE", "FUNCTION", "TRIGGER", "TYPE", "TYPE BODY"));

    private Catalog() { }

    /** Tabelle, View oder Materialized View: hat Spalten und Daten. */
    public static boolean isRelation(String type) {
        return RELATIONS.contains(type);
    }

    /** PL/SQL-Einheit mit Quelltext in {@code ALL_SOURCE}. */
    public static boolean isSource(String type) {
        return SOURCES.contains(type);
    }

    /**
     * Objekte einer Art: Name, Status, Kennzeichen „hat Geometriespalte" (J/N).
     * Bei Packages und Typen zählt der schlechtere Status von Spezifikation
     * und Body; Materialized Views erscheinen nicht noch einmal als Tabelle.
     */
    public static String objectsSql(String owner, String type) {
        String spatial = isRelation(type)
                ? "CASE WHEN EXISTS (SELECT 1 FROM all_tab_columns c WHERE c.owner = o.owner"
                + " AND c.table_name = o.object_name AND c.data_type = 'SDO_GEOMETRY') THEN 'J' ELSE 'N' END"
                : "'N'";
        String status = "PACKAGE".equals(type) || "TYPE".equals(type)
                ? "(SELECT MIN(b.status) FROM all_objects b WHERE b.owner = o.owner AND b.object_name = o.object_name"
                + " AND b.object_type IN (" + Sql.lit(type) + ", " + Sql.lit(type + " BODY") + "))"
                : "o.status";
        String noMview = "TABLE".equals(type)
                ? " AND NOT EXISTS (SELECT 1 FROM all_mviews v WHERE v.owner = o.owner AND v.mview_name = o.object_name)"
                : "";
        return "SELECT o.object_name, " + status + ", " + spatial + " FROM all_objects o WHERE o.owner = "
                + Sql.lit(owner) + " AND o.object_type = " + Sql.lit(type)
                + " AND o.secondary = 'N' AND o.object_name NOT LIKE 'BIN$%'" + noMview + " ORDER BY o.object_name";
    }

    /** Alle Schemata; die von Oracle gepflegten zuletzt. */
    public static String usersSql() {
        return "SELECT username, oracle_maintained FROM all_users ORDER BY oracle_maintained, username";
    }

    /** Namen der Tabellen und Views des aktuellen Schemas, für die Hervorhebung im Editor. */
    public static String namesSql() {
        return "SELECT object_name FROM all_objects WHERE owner = SYS_CONTEXT('USERENV','CURRENT_SCHEMA')"
                + " AND object_type IN ('TABLE','VIEW') AND secondary = 'N' AND object_name NOT LIKE 'BIN$%'";
    }

    /** Spalten einer Tabelle oder View. Die Vorgabe (LONG) steht bewusst zuletzt. */
    public static String columnsSql(String owner, String name) {
        return "SELECT c.column_id AS \"Nr\", c.column_name AS \"Spalte\",\n"
                + "       c.data_type || CASE\n"
                + "         WHEN c.data_type IN ('VARCHAR2','CHAR','NVARCHAR2','NCHAR') THEN '(' || c.char_length"
                + " || CASE c.char_used WHEN 'C' THEN ' CHAR' END || ')'\n"
                + "         WHEN c.data_type = 'NUMBER' AND c.data_precision IS NOT NULL THEN '(' || c.data_precision"
                + " || CASE WHEN c.data_scale > 0 THEN ',' || c.data_scale END || ')'\n"
                + "         WHEN c.data_type = 'RAW' THEN '(' || c.data_length || ')' END AS \"Typ\",\n"
                + "       DECODE(c.nullable, 'N', 'nein', 'ja') AS \"NULL erlaubt\",\n"
                + "       m.comments AS \"Kommentar\", c.data_default AS \"Vorgabe\"\n"
                + "  FROM all_tab_columns c LEFT JOIN all_col_comments m\n"
                + "    ON m.owner = c.owner AND m.table_name = c.table_name AND m.column_name = c.column_name\n"
                + " WHERE c.owner = " + Sql.lit(owner) + " AND c.table_name = " + Sql.lit(name) + "\n"
                + " ORDER BY c.column_id";
    }

    public static String constraintsSql(String owner, String name) {
        return "SELECT c.constraint_name AS \"Constraint\",\n"
                + "       DECODE(c.constraint_type, 'P', 'Primärschlüssel', 'U', 'Eindeutig', 'R', 'Fremdschlüssel',"
                + " 'C', 'Check', c.constraint_type) AS \"Art\",\n"
                + "       (SELECT LISTAGG(cc.column_name, ', ') WITHIN GROUP (ORDER BY cc.position)\n"
                + "          FROM all_cons_columns cc WHERE cc.owner = c.owner"
                + " AND cc.constraint_name = c.constraint_name) AS \"Spalten\",\n"
                + "       CASE WHEN c.r_constraint_name IS NOT NULL THEN c.r_owner || '.' || c.r_constraint_name END"
                + " AS \"Verweist auf\",\n"
                + "       c.status AS \"Status\", c.search_condition_vc AS \"Bedingung\"\n"
                + "  FROM all_constraints c\n"
                + " WHERE c.owner = " + Sql.lit(owner) + " AND c.table_name = " + Sql.lit(name) + "\n"
                + " ORDER BY DECODE(c.constraint_type, 'P', 1, 'U', 2, 'R', 3, 4), c.constraint_name";
    }

    public static String indexesSql(String owner, String name) {
        return "SELECT i.index_name AS \"Index\", i.index_type AS \"Art\", i.uniqueness AS \"Eindeutig\",\n"
                + "       (SELECT LISTAGG(ic.column_name, ', ') WITHIN GROUP (ORDER BY ic.column_position)\n"
                + "          FROM all_ind_columns ic WHERE ic.index_owner = i.owner"
                + " AND ic.index_name = i.index_name) AS \"Spalten\",\n"
                + "       CASE WHEN i.ityp_name IS NOT NULL THEN i.ityp_owner || '.' || i.ityp_name END AS \"Indextyp\",\n"
                + "       i.status AS \"Status\", i.domidx_opstatus AS \"Domain-Status\"\n"
                + "  FROM all_indexes i\n"
                + " WHERE i.table_owner = " + Sql.lit(owner) + " AND i.table_name = " + Sql.lit(name) + "\n"
                + " ORDER BY i.index_name";
    }

    public static String dataSql(String owner, String name) {
        return "SELECT * FROM " + Sql.ident(owner, name);
    }

    /** Quelltext einer PL/SQL-Einheit, eine Zeile je Ergebniszeile. */
    public static String sourceSql(String owner, String name, String type) {
        return "SELECT text FROM all_source WHERE owner = " + Sql.lit(owner) + " AND name = " + Sql.lit(name)
                + " AND type = " + Sql.lit(type) + " ORDER BY line";
    }

    /** DDL über {@code DBMS_METADATA}; die Objektart wird in dessen Schreibweise übersetzt. */
    public static String ddlSql(String owner, String name, String type) {
        String t = type.replace(' ', '_');
        if ("PACKAGE".equals(type)) {
            t = "PACKAGE_SPEC";
        } else if ("TYPE".equals(type)) {
            t = "TYPE_SPEC";
        }
        return "SELECT DBMS_METADATA.GET_DDL(" + Sql.lit(t) + ", " + Sql.lit(name) + ", " + Sql.lit(owner)
                + ") FROM dual";
    }

    /** Deutsche Bezeichnung einer Objektart für Titel und Hinweise. */
    public static String typeLabel(String type) {
        if (com.dan.oradev.text.TextCatalog.isTextType(type)) {
            return com.dan.oradev.text.TextCatalog.typeLabel(type);
        }
        switch (type) {
            case "TABLE":
                return "Tabelle";
            case "VIEW":
                return "View";
            case "MATERIALIZED VIEW":
                return "Materialized View";
            case "INDEX":
                return "Index";
            case "PACKAGE":
                return "Package";
            case "PROCEDURE":
                return "Prozedur";
            case "FUNCTION":
                return "Funktion";
            case "TRIGGER":
                return "Trigger";
            case "TYPE":
                return "Typ";
            case "SEQUENCE":
                return "Sequenz";
            case "SYNONYM":
                return "Synonym";
            default:
                return type;
        }
    }

    /** Ein bis zwei Buchstaben für das Symbol im Baum. */
    public static String badge(String type) {
        if (com.dan.oradev.text.TextCatalog.isTextType(type)) {
            return com.dan.oradev.text.TextCatalog.badge(type);
        }
        switch (type) {
            case "TABLE":
                return "T";
            case "VIEW":
                return "V";
            case "MATERIALIZED VIEW":
                return "MV";
            case "INDEX":
                return "I";
            case "PACKAGE":
                return "Pk";
            case "PROCEDURE":
                return "P";
            case "FUNCTION":
                return "F";
            case "TRIGGER":
                return "Tr";
            case "TYPE":
                return "Ty";
            case "SEQUENCE":
                return "Sq";
            case "SYNONYM":
                return "Sy";
            default:
                return "?";
        }
    }
}
