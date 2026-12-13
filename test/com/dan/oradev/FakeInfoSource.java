package com.dan.oradev;

import com.dan.oradev.info.InfoSource;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stellvertreter für die Claude-Info (Phase 30): antwortet je Marke
 * {@code CI:…} mit vorbereiteten Zeilen oder einem Fehler. Vorbelegt mit einem
 * kleinen Schema DEMO im Stil des Küstenarchivs: drei Tabellen mit
 * Sequence + Trigger, Fremdschlüsseln, Geometrie, einem Text-Index, einer
 * Tabelle ohne Primärschlüssel und Statistik, einer View, einem Package und
 * einer Funktion. Der angemeldete Benutzer darf keine DBA_-/V$-Sichten lesen
 * und hat kein CREATE VIEW.
 */
final class FakeInfoSource implements InfoSource {

    final List<String> executed = new ArrayList<String>();
    final List<String> calls = new ArrayList<String>();
    /** Blöcke des Massenabrufs der DDL. */
    final List<String> clobCalls = new ArrayList<String>();
    /** Ob der Massenabruf scheitert (dann liest der Leser die DDL einzeln). */
    boolean bulkFails;
    private final Map<String, Rows> answers = new HashMap<String, Rows>();
    private final Map<String, SQLException> errors = new HashMap<String, SQLException>();
    /** Marke, bei der ein Abbruch (ORA-01013) kommt. */
    String cancelAt;
    /** Ob GET_DDL scheitert (wie für ein fremdes Schema ohne SELECT_CATALOG_ROLE). */
    boolean ddlFails;

    static final String LONG_COMMENT;

    static {
        StringBuilder sb = new StringBuilder("Freitext des Eintrags, wie ihn der Wärter ins Logbuch schreibt.");
        while (sb.length() < 600) {
            sb.append(" Wind, Sicht, Seegang und besondere Vorkommnisse werden festgehalten.");
        }
        sb.append(" ENDE-DES-LANGEN-KOMMENTARS");
        LONG_COMMENT = sb.toString();
    }

    FakeInfoSource() {
        demo();
    }

    /** {@code false}: leer, ohne das DEMO-Schema – unbekannte Marken liefern leere Ergebnisse. */
    FakeInfoSource(boolean withDemo) {
        if (withDemo) {
            demo();
        }
    }

    void onCols(String tag, String[] cols, String[]... rows) {
        answers.put(tag, new Rows(Arrays.asList(cols), Arrays.asList(rows)));
        errors.remove(tag);
    }

    void on(String tag, String[]... rows) {
        answers.put(tag, Rows.of(Arrays.asList(rows)));
        errors.remove(tag);
    }

    /** Kopie der Zeilen einer Marke; Tests ändern sie und setzen sie mit {@link #on} neu. */
    List<String[]> rowsOf(String tag) {
        List<String[]> out = new ArrayList<String[]>();
        Rows r = answers.get(tag);
        if (r != null) {
            for (String[] x : r.getRows()) {
                out.add(x.clone());
            }
        }
        return out;
    }

    void fail(String tag, int code, String message) {
        errors.put(tag, new SQLException(message, "42000", code));
        answers.remove(tag);
    }

    boolean ran(String tag) {
        for (String s : executed) {
            if (tag.equals(InfoSource.tag(s))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Rows query(String sql) throws SQLException {
        executed.add(sql);
        String tag = InfoSource.tag(sql);
        if (tag != null && tag.equals(cancelAt)) {
            throw new SQLException("ORA-01013: user requested cancel of current operation", "72000", 1013);
        }
        if (tag != null && tag.startsWith("CI:ddl:")) {
            if (ddlFails) {
                throw new SQLException("ORA-31603: object not found in schema", "99999", 31603);
            }
            String[] p = tag.split(":");
            return Rows.of(java.util.Collections.singletonList(new String[] {ddl(p[2], p[3])}));
        }
        if (tag != null && tag.startsWith("CI:sample:")) {
            return sample(tag.substring("CI:sample:".length()));
        }
        SQLException e = errors.get(tag);
        if (e != null) {
            throw e;
        }
        Rows r = answers.get(tag);
        if ("CI:source".equals(tag) && r != null && !sql.contains("'PACKAGE BODY'")) {
            List<String[]> specs = new ArrayList<String[]>();
            for (String[] row : r.getRows()) {
                if (!row[0].endsWith("BODY") && !"FUNCTION".equals(row[0]) && !"PROCEDURE".equals(row[0])) {
                    specs.add(row);
                }
            }
            return Rows.of(specs);
        }
        if (r == null && tag != null && tag.startsWith("CI:probe:")) {
            return Rows.of(java.util.Collections.singletonList(new String[] {"1"}));
        }
        return r != null ? r : Rows.of(new ArrayList<String[]>());
    }

    @Override
    public void call(String plsql) throws SQLException {
        calls.add(plsql);
    }

    @Override
    public String callClob(String plsql) throws SQLException {
        clobCalls.add(plsql);
        String tag = InfoSource.tag(plsql);
        if (tag != null && tag.equals(cancelAt)) {
            throw new SQLException("ORA-01013: user requested cancel of current operation", "72000", 1013);
        }
        if (bulkFails) {
            throw new SQLException("ORA-06550: line 4, column 5: PLS-00201: identifier 'SYS.KU$_DDLS' must be declared",
                    "65000", 6550);
        }
        if (ddlFails) {
            return "";
        }
        String type = tag.substring("CI:ddlbulk:".length());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("''([A-Z0-9_$#]+)''").matcher(plsql);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            sb.append('\u0001').append(m.group(1)).append('\u0002').append(ddl(type, m.group(1)));
        }
        return sb.toString();
    }

    private static String ddl(String type, String name) {
        if ("TABLE".equals(type)) {
            return "\n  CREATE TABLE \"" + name + "\" \n   (\t\"ID\" NUMBER(10,0) NOT NULL ENABLE, \n"
                    + "\t CONSTRAINT \"PK_" + name + "\" PRIMARY KEY (\"ID\")\n  USING INDEX  ENABLE\n   ) ;";
        }
        return "\n  CREATE INDEX \"" + name + "\" ON \"LEUCHTTURM\" (\"HAFEN_ID\") \n  ;";
    }

    private static Rows sample(String table) {
        List<String[]> r = new ArrayList<String[]>();
        if ("HAFEN".equals(table)) {
            r.add(new String[] {"1", "Niendorf", "SDO_GEOMETRY(2001, 8307)", "2026-12-01 10:00:00"});
            r.add(new String[] {"2", "Travemünde", "SDO_GEOMETRY(2001, 8307)", "2026-12-01 10:05:00"});
        } else if ("LEUCHTTURM".equals(table)) {
            StringBuilder lang = new StringBuilder();
            while (lang.length() < 200) {
                lang.append("Rot-weiß gestreift. ");
            }
            r.add(new String[] {"1", "1", "Dahmeshöved", "1880", "Blz.(2) 9s", lang.substring(0, 200), null, "2026-12-01"});
        }
        return Rows.of(r);
    }

    // ------------------------------------------------------------------ Vorbelegung

    private void demo() {
        on("CI:counts", new String[] {"4", "19", "1", "6", "6", "30", "60", "40"});
        on("CI:env", new String[] {"DEMO", "DEMO", "PDBORCL", "ORCL", "pdborcl", "orcl", "2026-12-13 21:55:00",
            "+01:00", "+00:00"});
        on("CI:version", new String[] {"Oracle Database 21c Enterprise Edition", "21.3.0.0.0", "Production"});
        on("CI:registry", new String[] {"Oracle Database Packages and Types Release 21.0.0.0.0 - Production"},
                new String[] {"Oracle Text Release 21.0.0.0.0 - Production"},
                new String[] {"Spatial Release 21.0.0.0.0 - Production"});
        on("CI:nls", new String[] {"NLS_CHARACTERSET", "AL32UTF8", null},
                new String[] {"NLS_LENGTH_SEMANTICS", "BYTE", "BYTE"},
                new String[] {"NLS_NCHAR_CHARACTERSET", "AL16UTF16", null},
                new String[] {"NLS_NUMERIC_CHARACTERS", ".,", ",."});
        fail("CI:param", 942, "ORA-00942: table or view does not exist");
        fail("CI:maxstring", 910, "ORA-00910: specified length too long for its datatype");
        on("CI:user", new String[] {"DEMO", "USERS", "TEMP", "2026-08-01", "OPEN"});
        on("CI:sysprivs", new String[] {"CREATE PROCEDURE", "NO"}, new String[] {"CREATE SEQUENCE", "NO"},
                new String[] {"CREATE SESSION", "NO"}, new String[] {"CREATE TABLE", "NO"},
                new String[] {"CREATE TRIGGER", "NO"});
        on("CI:sessprivs", new String[] {"CREATE PROCEDURE"}, new String[] {"CREATE SEQUENCE"},
                new String[] {"CREATE SESSION"}, new String[] {"CREATE TABLE"}, new String[] {"CREATE TRIGGER"},
                new String[] {"CREATE TYPE"}, new String[] {"CREATE OPERATOR"});
        on("CI:roles", new String[] {"CONNECT", "NO", "YES"}, new String[] {"CTXAPP", "NO", "YES"},
                new String[] {"RESOURCE", "NO", "YES"});
        on("CI:sessroles", new String[] {"CONNECT"}, new String[] {"CTXAPP"}, new String[] {"RESOURCE"});
        on("CI:recd", new String[] {"COLOR_ADMIN", "CA_FARBE", "TABLE", "SELECT", "NO"},
                new String[] {"SYS", "CTX_DEMO_DIR", "DIRECTORY", "READ", "NO"});
        on("CI:made", new String[] {"LESER", "HAFEN", "SELECT", "NO"});
        on("CI:quotas", new String[] {"USERS", "524288", "-1"});
        on("CI:dirs", new String[] {"CTX_DEMO_DIR", "C:\\OracleDaten\\CTX_DEMO"},
                new String[] {"DATA_PUMP_DIR", "C:\\app\\admin\\dpdump"});
        on("CI:packages", new String[] {"CTXSYS", "CTX_DDL"}, new String[] {"SYS", "DBMS_LOB"},
                new String[] {"MDSYS", "SDO_GEOM"}, new String[] {"MDSYS", "SDO_UTIL"});
        for (String v : new String[] {"DBA_OBJECTS", "DBA_TABLES", "DBA_USERS", "DBA_SEGMENTS", "DBA_SYS_PRIVS",
            "DBA_REGISTRY", "V$SESSION", "V$PARAMETER", "V$DATABASE", "V$SQL", "CTXSYS.CTX_INDEXES"}) {
            fail("CI:probe:" + v, 942, "ORA-00942: table or view does not exist");
        }
        on("CI:objcount", new String[] {"FUNCTION", "1", "0"}, new String[] {"INDEX", "6", "0"},
                new String[] {"PACKAGE", "1", "0"}, new String[] {"PACKAGE BODY", "1", "1"},
                new String[] {"SEQUENCE", "3", "0"}, new String[] {"TABLE", "4", "0"}, new String[] {"TRIGGER", "3", "0"},
                new String[] {"VIEW", "1", "0"});
        on("CI:invalid", new String[] {"PACKAGE BODY", "PKG_HAFEN", "INVALID"});
        on("CI:errors", new String[] {"PACKAGE BODY", "PKG_HAFEN", "12", "5", "ERROR",
            "PLS-00201: identifier 'GIBTSNICHT' must be declared"});
        on("CI:segments", new String[] {"HAFEN", "TABLE", "65536"}, new String[] {"LEUCHTTURM", "TABLE", "131072"},
                new String[] {"SYS_LOB0000075321C00006$$", "LOBSEGMENT", "262144"},
                new String[] {"PK_HAFEN", "INDEX", "65536"});
        on("CI:tables",
                new String[] {"HAFEN", "2", "2026-12-12 18:00", "NO", "NO", null, "N", null, "USERS", "DISABLED",
                    "Häfen an der Lübecker Bucht", null},
                new String[] {"LEUCHTTURM", "14", "2026-12-12 18:00", "NO", "NO", null, "N", null, "USERS", "DISABLED",
                    "Leuchttürme | Feuer an der Küste", null},
                new String[] {"LOGBUCH", "1200", "2026-11-01 08:00", "YES", "NO", null, "N", null, "USERS", "DISABLED",
                    null, null},
                new String[] {"PROTOKOLL", null, null, null, "NO", null, "N", null, "USERS", "DISABLED", null, null});
        on("CI:columns",
                col("HAFEN", 1, "ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null),
                col("HAFEN", 2, "NAME", "VARCHAR2", null, "80", "C", null, null, "320", "N", "Name des Hafens", null),
                col("HAFEN", 3, "ORT", "SDO_GEOMETRY", "MDSYS", null, null, null, null, "1", "Y", "Lage → WGS84 | Punkt", null),
                col("HAFEN", 4, "ERSTELLT_AM", "DATE", null, null, null, null, null, "7", "Y", null, "SYSDATE\n"),
                col("LEUCHTTURM", 1, "ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null),
                col("LEUCHTTURM", 2, "HAFEN_ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null),
                col("LEUCHTTURM", 3, "NAME", "VARCHAR2", null, "80", "C", null, null, "320", "N", null, null),
                col("LEUCHTTURM", 4, "BAUJAHR", "NUMBER", null, null, null, "4", "0", "22", "Y", null, null),
                col("LEUCHTTURM", 5, "KENNUNG", "VARCHAR2", null, "40", "C", null, null, "160", "Y", "Kennung des Feuers", null),
                col("LEUCHTTURM", 6, "BESCHREIBUNG", "CLOB", null, null, null, null, null, "4000", "Y", null, null),
                col("LEUCHTTURM", 7, "LAGE", "SDO_GEOMETRY", "MDSYS", null, null, null, null, "1", "Y", null, null),
                col("LEUCHTTURM", 8, "ERSTELLT_AM", "DATE", null, null, null, null, null, "7", "Y", null, "SYSDATE"),
                col("LOGBUCH", 1, "ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null),
                col("LOGBUCH", 2, "LEUCHTTURM_ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null),
                col("LOGBUCH", 3, "EINTRAG", "VARCHAR2", null, "4000", "B", null, null, "4000", "Y", LONG_COMMENT, null),
                col("LOGBUCH", 4, "ZEIT", "TIMESTAMP(6)", null, null, null, null, "6", "11", "Y", null, "SYSTIMESTAMP"),
                col("LOGBUCH", 5, "ERSTELLT_AM", "DATE", null, null, null, null, null, "7", "Y", null, null),
                col("PROTOKOLL", 1, "TEXT", "VARCHAR2", null, "200", "B", null, null, "200", "Y", null, null),
                col("PROTOKOLL", 2, "ZEIT", "DATE", null, null, null, null, null, "7", "Y", null, null),
                col("V_LEUCHTTURM_HAFEN", 1, "LEUCHTTURM", "VARCHAR2", null, "80", "C", null, null, "320", "N", null, null),
                col("V_LEUCHTTURM_HAFEN", 2, "HAFEN", "VARCHAR2", null, "80", "C", null, null, "320", "N", null, null),
                col("DR$LEUCHTTURM_TX$I", 1, "TOKEN_TEXT", "VARCHAR2", null, "255", "B", null, null, "255", "N", null, null));
        on("CI:lobs", new String[] {"LEUCHTTURM", "BESCHREIBUNG", "YES", "SYS_LOB0000075321C00006$$"});
        on("CI:constraints",
                cons("HAFEN", "PK_HAFEN", "P", "ID", null, null, null, null, "PK_HAFEN", null),
                cons("HAFEN", "SYS_C0012345", "C", "NAME", null, null, null, null, null, "\"NAME\" IS NOT NULL"),
                cons("LEUCHTTURM", "PK_LEUCHTTURM", "P", "ID", null, null, null, null, "PK_LEUCHTTURM", null),
                cons("LEUCHTTURM", "FK_LEUCHTTURM_HAFEN", "R", "HAFEN_ID", "DEMO", "HAFEN", "ID", "CASCADE", null, null),
                cons("LEUCHTTURM", "CK_LEUCHTTURM_BAUJAHR", "C", "BAUJAHR", null, null, null, null, null,
                        "baujahr BETWEEN 1500 AND 2100"),
                cons("LOGBUCH", "PK_LOGBUCH", "P", "ID", null, null, null, null, "PK_LOGBUCH", null),
                cons("LOGBUCH", "FK_LOGBUCH_LEUCHTTURM", "R", "LEUCHTTURM_ID", "DEMO", "LEUCHTTURM", "ID", "NO ACTION",
                        null, null));
        on("CI:indexes",
                idx("HAFEN", "PK_HAFEN", "NORMAL", "UNIQUE", "ID", null, null, null),
                idx("HAFEN", "HAFEN_ORT_SX", "DOMAIN", "NONUNIQUE", "ORT", "MDSYS", "SPATIAL_INDEX_V2", "layer_gtype=POINT"),
                idx("LEUCHTTURM", "PK_LEUCHTTURM", "NORMAL", "UNIQUE", "ID", null, null, null),
                idx("LEUCHTTURM", "LEUCHTTURM_HAFEN_ID_IX", "NORMAL", "NONUNIQUE", "HAFEN_ID", null, null, null),
                idx("LEUCHTTURM", "LEUCHTTURM_TX", "DOMAIN", "NONUNIQUE", "BESCHREIBUNG", "CTXSYS", "CONTEXT",
                        "SYNC (ON COMMIT)"),
                idx("LOGBUCH", "PK_LOGBUCH", "NORMAL", "UNIQUE", "ID", null, null, null),
                idx("DR$LEUCHTTURM_TX$I", "DR$LEUCHTTURM_TX$X", "NORMAL", "NONUNIQUE", "TOKEN_TEXT", null, null, null));
        on("CI:triggers",
                new String[] {"HAFEN_BI", "HAFEN", "TABLE", "BEFORE EACH ROW", "INSERT", "ENABLED", null},
                new String[] {"LEUCHTTURM_BI", "LEUCHTTURM", "TABLE", "BEFORE EACH ROW", "INSERT", "ENABLED", null},
                new String[] {"LOGBUCH_BI", "LOGBUCH", "TABLE", "BEFORE EACH ROW", "INSERT", "ENABLED", "NEW.ID IS NULL"});
        on("CI:srclines", new String[] {"F_ENTFERNUNG", "FUNCTION", "12", "48211933017"},
                new String[] {"PKG_HAFEN", "PACKAGE", "6", "21903377412"},
                new String[] {"PKG_HAFEN", "PACKAGE BODY", "40", "171044839921"},
                new String[] {"HAFEN_BI", "TRIGGER", "5", "9912340001"},
                new String[] {"LEUCHTTURM_BI", "TRIGGER", "5", "9912340002"},
                new String[] {"LOGBUCH_BI", "TRIGGER", "5", "9912340003"});
        List<String[]> src = new ArrayList<String[]>();
        src.add(new String[] {"PACKAGE", "PKG_HAFEN", "1", "PACKAGE pkg_hafen AS\n"});
        src.add(new String[] {"PACKAGE", "PKG_HAFEN", "2", "  -- Häfen verwalten\n"});
        src.add(new String[] {"PACKAGE", "PKG_HAFEN", "3", "  FUNCTION anlegen(p_name IN VARCHAR2) RETURN NUMBER;\n"});
        src.add(new String[] {"PACKAGE", "PKG_HAFEN", "4", "  PROCEDURE loeschen(p_id IN NUMBER);\n"});
        src.add(new String[] {"PACKAGE", "PKG_HAFEN", "5", "END pkg_hafen;"});
        src.add(new String[] {"PACKAGE BODY", "PKG_HAFEN", "1", "PACKAGE BODY pkg_hafen AS\n"});
        src.add(new String[] {"PACKAGE BODY", "PKG_HAFEN", "2", "  FUNCTION anlegen(p_name IN VARCHAR2) RETURN NUMBER IS\n"});
        src.add(new String[] {"PACKAGE BODY", "PKG_HAFEN", "3", "  BEGIN RETURN gibtsnicht; END;\n"});
        src.add(new String[] {"PACKAGE BODY", "PKG_HAFEN", "4", "END pkg_hafen;"});
        src.add(new String[] {"FUNCTION", "F_ENTFERNUNG", "1", "FUNCTION f_entfernung(p_von IN SDO_GEOMETRY,\n"});
        src.add(new String[] {"FUNCTION", "F_ENTFERNUNG", "2", "  p_nach IN SDO_GEOMETRY, p_einheit IN VARCHAR2 DEFAULT 'unit=KM')"
            + " RETURN NUMBER IS\n"});
        src.add(new String[] {"FUNCTION", "F_ENTFERNUNG", "3", "BEGIN RETURN SDO_GEOM.SDO_DISTANCE(p_von, p_nach, 0.05,"
            + " p_einheit); END;"});
        for (String t : new String[] {"HAFEN", "LEUCHTTURM", "LOGBUCH"}) {
            src.add(new String[] {"TRIGGER", t + "_BI", "1", "TRIGGER " + t.toLowerCase() + "_bi\n"});
            src.add(new String[] {"TRIGGER", t + "_BI", "2", "BEFORE INSERT ON " + t.toLowerCase() + " FOR EACH ROW\n"});
            src.add(new String[] {"TRIGGER", t + "_BI", "3", "BEGIN\n"});
            src.add(new String[] {"TRIGGER", t + "_BI", "4", "  -- :new.alt := alt_seq.nextval;\n"});
            src.add(new String[] {"TRIGGER", t + "_BI", "5", "  :NEW.id := " + t.toLowerCase() + "_seq.NEXTVAL;\n"});
            src.add(new String[] {"TRIGGER", t + "_BI", "6", "END;"});
        }
        on("CI:source", src.toArray(new String[0][]));
        on("CI:args", new String[] {"F_ENTFERNUNG", null, "0", null, "OUT", "NUMBER", null, null, null, "NUMBER", "N"},
                new String[] {"F_ENTFERNUNG", null, "1", "P_VON", "IN", "OBJECT", "MDSYS", "SDO_GEOMETRY", null, null, "N"},
                new String[] {"F_ENTFERNUNG", null, "2", "P_NACH", "IN", "OBJECT", "MDSYS", "SDO_GEOMETRY", null, null, "N"},
                new String[] {"F_ENTFERNUNG", null, "3", "P_EINHEIT", "IN", "VARCHAR2", null, null, null, "VARCHAR2", "Y"});
        on("CI:sequences", new String[] {"HAFEN_SEQ", "1", "9999999999999999999999999999", "1", "N", "N", "20", "21"},
                new String[] {"LEUCHTTURM_SEQ", "1", "9999999999999999999999999999", "1", "N", "N", "20", "41"},
                new String[] {"LOGBUCH_SEQ", "1", "9999999999999999999999999999", "1", "N", "N", "0", "1201"},
                new String[] {"MDRS_1550F$", "1", "9999999999999999999999999999", "1", "N", "N", "100", "83141"});
        on("CI:views", new String[] {"V_LEUCHTTURM_HAFEN", "Leuchttürme mit Hafen",
            "SELECT l.name AS leuchtturm, h.name AS hafen\n  FROM leuchtturm l JOIN hafen h ON h.id = l.hafen_id\n"});
        on("CI:sdometa", new String[] {"GEORASTER_TABLE", "GEORASTER.SPATIALEXTENT", null, null, null, null, null},
                new String[] {"HAFEN", "ORT", "8307", "X", "-180", "180", ".05"},
                new String[] {"HAFEN", "ORT", "8307", "Y", "-90", "90", ".05"},
                new String[] {"LEUCHTTURM", "LAGE", "8307", "X", "-180", "180", ".05"},
                new String[] {"LEUCHTTURM", "LAGE", "8307", "Y", "-90", "90", ".05"});
        on("CI:srs", new String[] {"8307", "Longitude / Latitude (WGS 84)"});
        onCols("CI:ctxidx", new String[] {"IDX_ID", "IDX_NAME", "IDX_TABLE_OWNER", "IDX_TABLE", "IDX_KEY_NAME", "IDX_TEXT_NAME",
            "IDX_DOCID_COUNT", "IDX_STATUS", "IDX_TYPE", "IDX_SYNC_TYPE", "IDX_SYNC_INTERVAL"},
                new String[] {"1081", "LEUCHTTURM_TX", "DEMO", "LEUCHTTURM", null, "BESCHREIBUNG", "14", "INDEXED",
                    "CONTEXT", "ON COMMIT", null});
        on("CI:ctxobj", new String[] {"LEUCHTTURM_TX", "DATASTORE", "DIRECT_DATASTORE"},
                new String[] {"LEUCHTTURM_TX", "LEXER", "BASIC_LEXER"}, new String[] {"LEUCHTTURM_TX", "WORDLIST",
                    "BASIC_WORDLIST"});
        on("CI:ctxval", new String[] {"LEUCHTTURM_TX", "LEXER", "MIXED_CASE", "NO"},
                new String[] {"LEUCHTTURM_TX", "LEXER", "BASE_LETTER", "YES"});
        on("CI:ctxpref", new String[] {"KUESTE_LEXER", "LEXER", "BASIC_LEXER"});
        on("CI:ctxstop", new String[] {"KUESTE_STOP", "BASIC", "12"});
    }

    static String[] col(String table, int id, String name, String type, String typeOwner, String charLen,
            String charUsed, String prec, String scale, String len, String nullable, String comment, String def) {
        return new String[] {table, String.valueOf(id), name, type, typeOwner, charLen, charUsed, prec, scale, len,
            nullable, "NO", "NO", "NO", comment, def};
    }

    static String[] cons(String table, String name, String type, String cols, String rOwner, String rTable,
            String rCols, String deleteRule, String index, String condition) {
        return new String[] {table, name, type, cols, rOwner, rTable, rCols, deleteRule, "ENABLED", "VALIDATED",
            "NOT DEFERRABLE", "IMMEDIATE", name.startsWith("SYS_") ? "GENERATED NAME" : "USER NAME", index, condition};
    }

    private static String[] idx(String table, String name, String type, String uniq, String cols, String itypOwner,
            String itypName, String params) {
        return new String[] {table, name, type, uniq, cols, itypOwner, itypName, params, "VALID",
            itypName == null ? null : "VALID", "NO", "DEMO", "TABLE"};
    }
}
