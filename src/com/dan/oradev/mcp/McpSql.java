package com.dan.oradev.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Die Abfragen der Werkzeuge auf das Data Dictionary, für genau ein Schema. Drei Regeln halten sie schnell:
 * <ul>
 * <li>Das eigene Schema läuft über die {@code USER_}-Sichten; die prüfen keine Rechte je Objekt.</li>
 * <li>Namen gehen als Bindewerte hinein, nie in den Text. Sonst übersetzt Oracle jede Abfrage für jede Tabelle neu, und das dauert
 * bei diesen Sichten eine Sekunde und mehr.</li>
 * <li>Keine Abfrage verknüpft Constraints mit sich selbst oder sammelt Spalten in einer Unterabfrage; das macht {@link ObjectTool}.</li>
 * </ul>
 */
final class McpSql {

    /** Eine fertige Abfrage: Text mit {@code ?} und die Werte in derselben Reihenfolge. */
    static final class Query {
        final String text;
        final List<String> binds;

        Query(String text, List<String> binds) {
            this.text = text;
            this.binds = binds;
        }
    }

    final String owner;
    final boolean own;
    /** Sammelt die Werte, während eine Abfrage entsteht; Java wertet eine Verkettung von links nach rechts aus. */
    private List<String> binds = new ArrayList<String>();

    /** @param own {@code true}, wenn es das Schema des angemeldeten Benutzers ist */
    McpSql(String owner, boolean own) {
        this.owner = owner;
        this.own = own;
    }

    private String bind(String value) {
        binds.add(value);
        return "?";
    }

    private Query query(String text) {
        Query q = new Query(text, binds);
        binds = new ArrayList<String>();
        return q;
    }

    private String v(String name) {
        return (own ? "user_" : "all_") + name;
    }

    /** Bedingung auf den Besitzer; im eigenen Schema haben die Sichten keine Spalte dafür. */
    private String is(String column) {
        return own ? "1 = 1" : column + " = " + bind(owner);
    }

    /** Verknüpfung über den Besitzer; im eigenen Schema entfällt sie. */
    private String same(String a, String b) {
        return own ? "" : a + " = " + b + " AND ";
    }

    // ------------------------------------------------------------------ Suchen

    /** Was die Suche übergeht: Papierkorb, Hilfsobjekte, Partitionen, LOB-Segmente; Materialized Views nicht noch als Tabelle. */
    private String visible() {
        return is("o.owner") + " AND o.secondary = 'N' AND o.object_name NOT LIKE 'BIN$%'"
                + " AND o.object_type NOT LIKE '%PARTITION' AND o.object_type <> 'LOB'"
                + " AND NOT (o.object_type = 'TABLE' AND EXISTS (SELECT 1 FROM " + v("mviews") + " m WHERE "
                + same("m.owner", "o.owner") + "m.mview_name = o.object_name))";
    }

    /** Die Objekte gezählt je Art, dazu die ungültigen. */
    /** Alle Schemata mit sichtbaren Objekten, die nicht von Oracle stammen; das der Anmeldung steht vorn und fehlt nie. */
    static Query schemas(String user) {
        return new Query("SELECT u.username AS \"Schema\", CASE WHEN u.username = ? THEN 'angemeldet' END AS \"Hinweis\",\n"
                + "       COUNT(CASE WHEN o.object_type = 'TABLE' THEN 1 END) AS \"Tabellen\",\n"
                + "       COUNT(CASE WHEN o.object_type IN ('VIEW', 'MATERIALIZED VIEW') THEN 1 END) AS \"Views\",\n"
                + "       COUNT(CASE WHEN o.object_type IN ('PACKAGE', 'PROCEDURE', 'FUNCTION', 'TYPE', 'TRIGGER') THEN 1 END) AS \"Programme\",\n"
                + "       NULLIF(COUNT(CASE WHEN o.status = 'INVALID' THEN 1 END), 0) AS \"Ungültig\"\n"
                + "  FROM all_users u LEFT JOIN all_objects o ON o.owner = u.username AND o.secondary = 'N' AND o.object_name NOT LIKE 'BIN$%'\n"
                + "       AND NOT (o.object_type = 'TABLE' AND EXISTS (SELECT 1 FROM all_mviews m WHERE m.owner = o.owner"
                + " AND m.mview_name = o.object_name))\n"
                + " WHERE u.oracle_maintained = 'N' OR u.username = ?\n GROUP BY u.username\n"
                + "HAVING COUNT(o.object_name) > 0 OR u.username = ?\n ORDER BY 2 NULLS LAST, 1", Arrays.asList(user, user, user));
    }

    Query counts() {
        return query("SELECT o.object_type AS \"Art\", COUNT(*) AS \"Anzahl\",\n"
                + "       NULLIF(SUM(CASE WHEN o.status = 'INVALID' THEN 1 ELSE 0 END), 0) AS \"Ungültig\"\n"
                + "  FROM " + v("objects") + " o WHERE " + visible() + "\n GROUP BY o.object_type ORDER BY o.object_type");
    }

    /**
     * Objekte nach Art und Name, höchstens {@code max}.
     *
     * @param type    Objektart, bei Packages und Typen kommt der Body mit; {@code null} für alle
     * @param like    Muster aus {@link #like(String)} oder {@code null}
     * @param invalid nur ungültige, mit ihrem ersten Kompilierfehler
     */
    Query search(String type, String like, boolean invalid, int max) {
        return query("SELECT * FROM (\nSELECT o.object_name AS \"Name\", o.object_type AS \"Art\",\n"
                + "       CASE WHEN o.status = 'INVALID' THEN 'ungültig' END AS \"Status\",\n"
                + "       TO_CHAR(o.last_ddl_time, 'YYYY-MM-DD HH24:MI') AS \"Geändert\",\n"
                + (invalid ? "       (SELECT MIN('Zeile ' || e.line || ': ' || SUBSTR(e.text, 1, 300)) KEEP (DENSE_RANK FIRST ORDER BY e.sequence) FROM "
                + v("errors") + " e\n         WHERE " + same("e.owner", "o.owner") + "e.name = o.object_name AND e.type = o.object_type"
                + " AND e.attribute = 'ERROR') AS \"Erster Fehler\"\n"
                : "       (SELECT MIN(c.comments) FROM " + v("tab_comments") + " c WHERE " + same("c.owner", "o.owner")
                + "c.table_name = o.object_name AND c.table_type = o.object_type) AS \"Kommentar\"\n")
                + "  FROM " + v("objects") + " o WHERE " + visible()
                + (type == null ? "" : " AND o.object_type IN (" + bind(type) + ", " + bind(type + " BODY") + ")")
                + (like == null ? "" : " AND UPPER(o.object_name) LIKE " + bind(like) + " ESCAPE '!'")
                + (invalid ? " AND o.status = 'INVALID'" : "") + "\n"
                + " ORDER BY o.object_type, o.object_name\n) WHERE ROWNUM <= " + max);
    }

    /** Spalten, deren Name zum Muster passt, höchstens {@code max}. */
    Query columnSearch(String like, int max) {
        return query("SELECT * FROM (\nSELECT c.table_name AS \"Tabelle oder View\", c.column_name AS \"Spalte\", c.data_type AS \"Typ\"\n"
                + "  FROM " + v("tab_columns") + " c WHERE " + is("c.owner") + " AND UPPER(c.column_name) LIKE " + bind(like)
                + " ESCAPE '!' AND c.table_name NOT LIKE 'BIN$%' AND c.table_name NOT LIKE 'DR$%'\n"
                + " ORDER BY c.table_name, c.column_id\n) WHERE ROWNUM <= " + max);
    }

    /** Suchtext als Muster für LIKE in Großschrift: {@code *} und {@code ?} sind Platzhalter, ohne sie zählt jede Fundstelle. */
    static String like(String text) {
        String t = text.trim().toUpperCase(Locale.ROOT);
        boolean wild = t.indexOf('*') >= 0 || t.indexOf('?') >= 0;
        String p = t.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace('*', '%').replace('?', '_');
        return wild ? p : "%" + p + "%";
    }

    // ------------------------------------------------------------------ Nachschlagen

    /** Alle Objekte dieses Namens (jede Art, ohne Partitionen): Art, Status, angelegt, geändert. */
    Query find(String name) {
        return query("SELECT o.object_type, o.status, TO_CHAR(o.created, 'YYYY-MM-DD HH24:MI'), TO_CHAR(o.last_ddl_time, 'YYYY-MM-DD HH24:MI')"
                + " FROM " + v("objects") + " o WHERE " + is("o.owner") + " AND o.object_name = " + bind(name)
                + " AND o.object_type NOT LIKE '%PARTITION' ORDER BY o.object_type");
    }

    /** Ziel eines Synonyms: Besitzer, Name, Datenbank-Link. */
    Query synonym(String name) {
        return query("SELECT s.table_owner, s.table_name, s.db_link FROM " + v("synonyms") + " s WHERE " + is("s.owner")
                + " AND s.synonym_name = " + bind(name));
    }

    Query comment(String name) {
        return query("SELECT MIN(c.comments) FROM " + v("tab_comments") + " c WHERE " + is("c.owner") + " AND c.table_name = " + bind(name));
    }

    /** Spalten einer Tabelle oder View. Die Vorgabe (LONG) steht bewusst zuletzt. */
    Query columns(String name) {
        return query("SELECT c.column_id AS \"Nr\", c.column_name AS \"Spalte\",\n"
                + "       c.data_type || CASE\n"
                + "         WHEN c.data_type IN ('VARCHAR2','CHAR','NVARCHAR2','NCHAR') THEN '(' || c.char_length"
                + " || CASE c.char_used WHEN 'C' THEN ' CHAR' END || ')'\n"
                + "         WHEN c.data_type = 'NUMBER' AND c.data_precision IS NOT NULL THEN '(' || c.data_precision"
                + " || CASE WHEN c.data_scale <> 0 THEN ',' || c.data_scale END || ')'\n"
                + "         WHEN c.data_type = 'NUMBER' AND c.data_scale = 0 THEN '(*,0)'\n"
                + "         WHEN c.data_type = 'RAW' THEN '(' || c.data_length || ')' END AS \"Typ\",\n"
                + "       DECODE(c.nullable, 'N', 'nein', 'ja') AS \"NULL erlaubt\", m.comments AS \"Kommentar\", c.data_default AS \"Vorgabe\"\n"
                + "  FROM " + v("tab_columns") + " c LEFT JOIN " + v("col_comments") + " m\n"
                + "    ON " + same("m.owner", "c.owner") + "m.table_name = c.table_name AND m.column_name = c.column_name\n"
                + " WHERE " + is("c.owner") + " AND c.table_name = " + bind(name) + "\n ORDER BY c.column_id");
    }

    /** Constraints einer Tabelle: Name, Art (P, U, R, C …), Ziel-Besitzer, Ziel-Constraint, Löschregel, Status, Bedingung. */
    Query constraints(String name) {
        return query("SELECT c.constraint_name, c.constraint_type, c.r_owner, c.r_constraint_name, c.delete_rule, c.status, c.search_condition_vc\n"
                + "  FROM " + v("constraints") + " c WHERE " + is("c.owner") + " AND c.table_name = " + bind(name) + "\n"
                + " ORDER BY DECODE(c.constraint_type, 'P', 1, 'U', 2, 'R', 3, 4), c.constraint_name");
    }

    /** Die Spalten aller Constraints einer Tabelle: Constraint, Spalte, in Reihenfolge. */
    Query constraintColumns(String table) {
        return query("SELECT k.constraint_name, k.column_name FROM " + v("cons_columns") + " k WHERE " + is("k.owner") + " AND k.table_name = "
                + bind(table) + " ORDER BY k.constraint_name, k.position");
    }

    /** Dasselbe für einzelne Constraints, dazu ihre Tabelle: Constraint, Spalte, Tabelle. */
    Query columnsOf(Collection<String> constraints) {
        return query("SELECT k.constraint_name, k.column_name, k.table_name FROM " + v("cons_columns") + " k WHERE " + is("k.owner")
                + " AND k.constraint_name IN (" + list(constraints) + ") ORDER BY k.constraint_name, k.position");
    }

    /** Fremdschlüssel aus diesem Schema auf Schlüssel desselben Schemas: Name, Besitzer, Tabelle, Ziel, Löschregel, Status. */
    Query referencing(Collection<String> keys) {
        return query("SELECT c.constraint_name, c.owner, c.table_name, c.r_constraint_name, c.delete_rule, c.status\n"
                + "  FROM " + v("constraints") + " c WHERE " + is("c.owner") + " AND c.constraint_type = 'R' AND c.r_owner = "
                + bind(owner) + " AND c.r_constraint_name IN (" + list(keys) + ")\n ORDER BY c.table_name, c.constraint_name");
    }

    /**
     * Dasselbe aus allen anderen Schemata, gleich für alle Schlüssel dieses Schemas: Diese eine Abfrage muss durch alle Constraints
     * der Datenbank, darum läuft sie einmal je Sitzung und nicht je Tabelle.
     */
    Query referencingFromOutside() {
        return query("SELECT c.constraint_name, c.owner, c.table_name, c.r_constraint_name, c.delete_rule, c.status\n"
                + "  FROM all_constraints c WHERE c.constraint_type = 'R' AND c.r_owner = " + bind(owner) + " AND c.owner <> "
                + bind(owner) + "\n ORDER BY c.owner, c.table_name, c.constraint_name");
    }

    private String list(Collection<String> names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            sb.append(sb.length() == 0 ? "" : ", ").append(bind(n));
        }
        return sb.toString();
    }

    /** Indizes einer Tabelle, ohne die inneren der LOB-Spalten: Name, Art, eindeutig, Indextyp, Status, Domain-Status, Besitzer. */
    Query indexes(String name) {
        return query("SELECT i.index_name, i.index_type, DECODE(i.uniqueness, 'UNIQUE', 'ja'),\n"
                + "       CASE WHEN i.ityp_name IS NOT NULL THEN i.ityp_owner || '.' || i.ityp_name END,\n"
                + "       NULLIF(i.status, 'VALID'), NULLIF(i.domidx_opstatus, 'VALID'), " + (own ? "NULL" : "NULLIF(i.owner, i.table_owner)") + "\n"
                + "  FROM " + v("indexes") + " i WHERE i.table_owner = " + bind(owner) + " AND i.table_name = " + bind(name)
                + " AND i.index_type <> 'LOB'\n ORDER BY i.index_name");
    }

    /** Die Spalten aller Indizes einer Tabelle: Index, Spalte, in Reihenfolge. */
    Query indexColumns(String table) {
        return query("SELECT k.index_name, k.column_name || DECODE(k.descend, 'DESC', ' DESC') FROM " + v("ind_columns") + " k WHERE "
                + is("k.table_owner") + " AND k.table_name = " + bind(table) + " ORDER BY k.index_name, k.column_position");
    }

    /** Trigger einer Tabelle oder View. */
    Query triggers(String table) {
        return query("SELECT " + (own ? "" : "CASE WHEN g.owner <> g.table_owner THEN g.owner || '.' END || ") + "g.trigger_name AS \"Trigger\",\n"
                + "       g.trigger_type AS \"Art\", g.triggering_event AS \"Ereignis\", g.status AS \"Status\"\n"
                + "  FROM " + v("triggers") + " g WHERE g.table_owner = " + bind(owner) + " AND g.table_name = " + bind(table)
                + "\n ORDER BY g.trigger_name");
    }

    /** Woran ein Trigger hängt und ob er eingeschaltet ist. */
    Query trigger(String name) {
        return query("SELECT NVL2(g.table_name, g.table_owner || '.' || g.table_name, g.base_object_type), g.status FROM " + v("triggers")
                + " g WHERE " + is("g.owner") + " AND g.trigger_name = " + bind(name));
    }

    /** Die Abfrage einer View oder Materialized View (LONG). */
    Query viewText(String name, boolean mview) {
        return query(mview ? "SELECT w.query FROM " + v("mviews") + " w WHERE " + is("w.owner") + " AND w.mview_name = " + bind(name)
                : "SELECT w.text FROM " + v("views") + " w WHERE " + is("w.owner") + " AND w.view_name = " + bind(name));
    }

    /** Geometriespalten mit SRID, je Dimension eine Zeile. */
    Query geometry(String table) {
        return query("SELECT m.column_name AS \"Spalte\", m.srid AS \"SRID\", d.sdo_dimname AS \"Dimension\", d.sdo_lb AS \"Von\",\n"
                + "       d.sdo_ub AS \"Bis\", d.sdo_tolerance AS \"Toleranz\"\n"
                + "  FROM " + v("sdo_geom_metadata") + " m, TABLE(m.diminfo) d WHERE " + is("m.owner") + " AND m.table_name = " + bind(table));
    }

    /** Quelltext einer PL/SQL-Einheit, eine Zeile je Ergebniszeile. */
    Query source(String name, String type) {
        return query("SELECT s.text FROM " + v("source") + " s WHERE " + is("s.owner") + " AND s.name = " + bind(name)
                + " AND s.type = " + bind(type) + " ORDER BY s.line");
    }

    /** Alle Kompilierfehler und Warnungen eines Namens. */
    Query errors(String name) {
        return query("SELECT e.type, e.line, e.position, e.attribute, e.text FROM " + v("errors") + " e WHERE " + is("e.owner")
                + " AND e.name = " + bind(name) + " ORDER BY e.type, e.sequence");
    }
}
