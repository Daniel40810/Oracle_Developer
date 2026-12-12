package com.dan.oradev.vector;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Die Anweisungen des Vektor-Imports: Tabelle anlegen, einfügen, Metadaten, Index. */
public final class VectorSql {

    /** SRIDs, die Länge/Breite in Grad meinen; für Voreinstellungen, die Datenbank weiß es genau. */
    private static final Set<Integer> GEODETIC = new HashSet<Integer>(Arrays.asList(4326, 8307, 4258, 4269, 4267, 4230, 4314, 4283,
            4322, 4019, 4612, 4674, 8192, 8265, 8267));

    private VectorSql() { }

    public static String literal(String text) {
        return "'" + (text == null ? "" : text).replace("'", "''") + "'";
    }

    /** {@code true}, wenn das SRID bekanntermaßen Länge/Breite in Grad ist. */
    public static boolean isGeodetic(int srid) {
        return GEODETIC.contains(srid);
    }

    /** {@code true}, wenn beide Nummern dasselbe System meinen: gleich, oder WGS 84 unter seinen zwei Nummern 4326 und 8307. */
    public static boolean sameSystem(int a, int b) {
        return a == b || ((a == 4326 || a == 8307) && (b == 4326 || b == 8307));
    }

    /** Die EPSG-Nummer, unter der GDAL ein Oracle-SRID kennt: 8307 ist dort 4326. */
    public static int epsgFor(int srid) {
        return srid == 8307 ? 4326 : srid;
    }

    private static String pad(String name) {
        StringBuilder sb = new StringBuilder(name);
        while (sb.length() < 22) {
            sb.append(' ');
        }
        return sb.append(' ').toString();
    }

    /**
     * Skript, das die Zieltabelle anlegt: Schlüssel aus Sequence und Trigger,
     * die Felder der Datei, die Geometriespalte. Es ändert die Datenbank und
     * läuft nur, wenn der Benutzer es auslöst.
     */
    public static String createScript(VectorTarget t, List<VectorField> fields) {
        String table = t.getTable();
        StringBuilder sb = new StringBuilder();
        sb.append("-- Tabelle ").append(table).append(": der Schlüssel kommt aus Sequence und Trigger\n");
        sb.append("CREATE TABLE ").append(table).append(" (\n");
        sb.append("  ").append(pad(t.getIdColumn())).append("NUMBER NOT NULL,\n");
        for (VectorField f : fields) {
            sb.append("  ").append(pad(f.getColumn())).append(f.oracleType()).append(",\n");
        }
        sb.append("  ").append(pad(t.getGeometryColumn())).append("SDO_GEOMETRY,\n");
        sb.append("  CONSTRAINT ").append(table).append("_PK PRIMARY KEY (").append(t.getIdColumn()).append(")\n");
        sb.append(");\n\n");
        sb.append(keyScript(t, 1));
        return sb.toString();
    }

    /** Sequence und Trigger für den Schlüssel; {@code start} ist der erste Wert der Sequence. */
    public static String keyScript(VectorTarget t, long start) {
        String table = t.getTable();
        return "CREATE SEQUENCE " + table + "_SEQ START WITH " + Math.max(1, start) + " INCREMENT BY 1 NOCACHE;\n\n"
                + "CREATE OR REPLACE TRIGGER " + table + "_BI\n"
                + "BEFORE INSERT ON " + table + "\n"
                + "FOR EACH ROW\n"
                + "BEGIN\n"
                + "  IF :NEW." + t.getIdColumn() + " IS NULL THEN\n"
                + "    :NEW." + t.getIdColumn() + " := " + table + "_SEQ.NEXTVAL;\n"
                + "  END IF;\n"
                + "END;\n/\n";
    }

    /**
     * Die Einfügeanweisung: je Feld ein Bindewert, zuletzt die Geometrie.
     *
     * @param transformTo SRID, in das Oracle beim Einfügen umrechnet; 0: nicht umrechnen
     */
    public static String insert(VectorTarget t, List<VectorField> fields, int transformTo) {
        StringBuilder cols = new StringBuilder();
        StringBuilder vals = new StringBuilder();
        for (VectorField f : fields) {
            cols.append(f.getColumn()).append(", ");
            vals.append("?, ");
        }
        return "INSERT INTO " + t.getTable() + " (" + cols + t.getGeometryColumn() + ")\nVALUES (" + vals
                + (transformTo > 0 ? "SDO_CS.TRANSFORM(?, " + transformTo + ")" : "?") + ")";
    }

    /**
     * Block, der die Geometriespalte in USER_SDO_GEOM_METADATA einträgt:
     * bei Länge/Breite die Grenzen der Erde, sonst die Ausdehnung der Daten
     * mit etwas Rand. Er schreibt nicht fest.
     *
     * @param withZ die Geometrien tragen Höhen: Dann braucht der Eintrag eine dritte Dimension
     */
    public static String metadataBlock(VectorTarget t, boolean withZ) {
        String col = "t." + t.getGeometryColumn();
        String z = withZ ? ",\n      SDO_DIM_ELEMENT('Z', -100000, 100000, v_tol)" : "";
        return "DECLARE\n"
                + "  v_mbr  SDO_GEOMETRY;\n"
                + "  v_srid NUMBER;\n"
                + "  v_geo  NUMBER := 0;\n"
                + "  v_tol  NUMBER := 0.005;\n"
                + "  v_pad  NUMBER;\n"
                + "  v_dim  SDO_DIM_ARRAY;\n"
                + "BEGIN\n"
                + "  SELECT SDO_AGGR_MBR(" + col + "), MAX(" + col + ".sdo_srid)\n"
                + "    INTO v_mbr, v_srid\n"
                + "    FROM " + t.getTable() + " t;\n"
                + "  IF v_mbr IS NULL THEN\n"
                + "    RETURN;\n"
                + "  END IF;\n"
                + "  IF v_srid IS NOT NULL THEN\n"
                + "    SELECT COUNT(*) INTO v_geo FROM mdsys.cs_srs WHERE srid = v_srid AND wktext LIKE 'GEOGCS%';\n"
                + "  END IF;\n"
                + "  IF v_geo > 0 THEN\n"
                + "    v_tol := 0.05;\n"
                + "    v_dim := SDO_DIM_ARRAY(\n"
                + "      SDO_DIM_ELEMENT('X', -180, 180, v_tol),\n"
                + "      SDO_DIM_ELEMENT('Y', -90, 90, v_tol)" + z + ");\n"
                + "  ELSE\n"
                + "    -- ein Zehntel Rand: Was später knapp daneben liegt, passt noch in den Index\n"
                + "    v_pad := GREATEST(SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 1) - SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 1),\n"
                + "                      SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 2) - SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 2), 1) / 10;\n"
                + "    v_dim := SDO_DIM_ARRAY(\n"
                + "      SDO_DIM_ELEMENT('X', SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 1) - v_pad, SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 1) + v_pad, v_tol),\n"
                + "      SDO_DIM_ELEMENT('Y', SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 2) - v_pad, SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 2) + v_pad, v_tol)"
                + z + ");\n"
                + "  END IF;\n"
                + "  DELETE FROM user_sdo_geom_metadata WHERE table_name = " + literal(t.getTable()) + " AND column_name = "
                + literal(t.getGeometryColumn()) + ";\n"
                + "  INSERT INTO user_sdo_geom_metadata (table_name, column_name, diminfo, srid)\n"
                + "  VALUES (" + literal(t.getTable()) + ", " + literal(t.getGeometryColumn()) + ", v_dim, v_srid);\n"
                + "END;";
    }

    /** Name des Spatial-Index einer Tabelle. */
    public static String indexName(VectorTarget t) {
        String n = t.getTable() + "_SX";
        return n.length() > 30 ? n.substring(0, 27) + "_SX" : n;
    }

    /** Skript, das den Spatial-Index anlegt. Es ist DDL und schreibt die offene Transaktion fest. */
    public static String indexScript(VectorTarget t) {
        return "-- Spatial-Index auf " + t + ". Voraussetzung: Die Spalte steht in USER_SDO_GEOM_METADATA.\n"
                + "-- Achtung: CREATE INDEX schreibt die offene Transaktion fest.\n"
                + "CREATE INDEX " + indexName(t) + " ON " + t.getTable() + " (" + t.getGeometryColumn() + ")\n"
                + "  INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2;\n";
    }

    /** Was über eine Tabelle als Ziel zu wissen ist; die Zeilen liest {@link VectorTarget#existing}. */
    public static String targetProbe(String table) {
        String t = literal(table == null ? "" : table.trim().toUpperCase(java.util.Locale.ROOT));
        return "SELECT 'C' AS art, column_name AS name, data_type AS typ, column_id AS nr, data_scale AS skala FROM user_tab_columns"
                + " WHERE table_name = " + t + "\n"
                + "UNION ALL\n"
                + "SELECT 'P', cc.column_name, NULL, cc.position, NULL FROM user_constraints c JOIN user_cons_columns cc\n"
                + "    ON cc.constraint_name = c.constraint_name WHERE c.table_name = " + t + " AND c.constraint_type = 'P'\n"
                + "UNION ALL\n"
                + "SELECT 'T', trigger_name, NULL, 0, NULL FROM user_triggers WHERE table_name = " + t
                + " AND triggering_event LIKE '%INSERT%' AND trigger_type LIKE 'BEFORE%'\n"
                + "UNION ALL\n"
                + "SELECT 'M', column_name, NULL, 0, NULL FROM user_sdo_geom_metadata WHERE table_name = " + t + "\n"
                + "UNION ALL\n"
                + "SELECT 'X', ic.column_name, NULL, 0, NULL FROM user_indexes i JOIN user_ind_columns ic ON ic.index_name = i.index_name\n"
                + "    WHERE i.table_name = " + t + " AND i.ityp_name LIKE 'SPATIAL_INDEX%'\n"
                + "ORDER BY 1, 4";
    }

    /** Die Tabellen des Schemas mit einer Geometriespalte. */
    public static String tableList() {
        return "SELECT table_name, column_name FROM user_tab_columns WHERE data_type = 'SDO_GEOMETRY'\n"
                + "   AND table_name NOT LIKE 'BIN$%' AND table_name NOT LIKE 'MDRT%' ORDER BY table_name, column_id";
    }

    /**
     * Nach einem Lauf von GDAL: Zeilenzahl, größter Schlüssel und Stand der Sequence der Tabelle (NULL, wenn es keine gibt).
     * Die Zählung steht in einer eigenen Unterabfrage: Neben COUNT und MAX duldet Oracle keine weitere Abfrage (ORA-00937).
     */
    public static String afterLoad(VectorTarget t) {
        String id = t.getIdColumn();
        return "SELECT c.n, c.m, (SELECT MAX(s.last_number) FROM user_sequences s WHERE s.sequence_name = "
                + literal(t.getTable() + "_SEQ") + ")\n"
                + "  FROM (SELECT COUNT(*) AS n, NVL(MAX(" + (id == null ? "0" : id) + "), 0) AS m FROM " + t.getTable() + ") c";
    }

    public static String count(VectorTarget t) {
        return "SELECT COUNT(*) FROM " + t.getTable();
    }

    /** Größter Schlüssel der Tabelle; für die Sequence nach einem Lauf, der die Schlüssel selbst vergeben hat. */
    public static String maxKey(VectorTarget t) {
        return "SELECT NVL(MAX(" + t.getIdColumn() + "), 0) FROM " + t.getTable();
    }
}
