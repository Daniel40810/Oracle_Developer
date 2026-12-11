package com.dan.oradev.raster;

/**
 * Baut das SQL rund um GeoRaster: Tabelle anlegen, laden, Georeferenz,
 * Pyramiden, Katalog. Alles ist Text, der im Worksheet oder in der Vorschau
 * sichtbar wird, bevor er läuft.
 */
public final class RasterSql {

    /** Platzhalter im Ladeblock: der Inhalt der Datei als BLOB. */
    public static final String BIND_FILE = ":datei";
    /** Platzhalter im Ladeblock: der Schlüssel der neuen Zeile, als Rückgabe. */
    public static final String BIND_ID = ":id";

    private RasterSql() { }

    /** Text als SQL-Zeichenkette; Hochkommas werden verdoppelt. */
    public static String literal(String text) {
        return "'" + (text == null ? "" : text).replace("'", "''") + "'";
    }

    // ------------------------------------------------------------------ Anlegen

    /**
     * Skript, das anlegt, was dem Ziel noch fehlt: die Tabelle mit Sequence
     * und Trigger, die Rasterdatentabelle. Es ändert die Datenbank und läuft
     * nur, wenn der Benutzer es im Worksheet ausführt.
     */
    public static String createScript(RasterTarget t) {
        StringBuilder sb = new StringBuilder();
        String table = t.getTable();
        if (!t.exists()) {
            sb.append("-- Rastertabelle ").append(table).append(": der Schlüssel kommt aus Sequence und Trigger\n");
            sb.append("CREATE TABLE ").append(table).append(" (\n");
            sb.append("  ").append(pad(t.getIdColumn())).append("NUMBER NOT NULL,\n");
            if (t.getNameColumn() != null) {
                sb.append("  ").append(pad(t.getNameColumn())).append("VARCHAR2(200),\n");
            }
            if (t.getSourceColumn() != null) {
                sb.append("  ").append(pad(t.getSourceColumn())).append("VARCHAR2(400),\n");
            }
            sb.append("  ").append(pad("GELADEN")).append("DATE DEFAULT SYSDATE,\n");
            sb.append("  ").append(pad(t.getRasterColumn())).append("SDO_GEORASTER,\n");
            sb.append("  CONSTRAINT ").append(table).append("_PK PRIMARY KEY (").append(t.getIdColumn()).append(")\n");
            sb.append(");\n\n");
            sb.append("CREATE SEQUENCE ").append(table).append("_SEQ START WITH 1 INCREMENT BY 1 NOCACHE;\n\n");
            sb.append("CREATE OR REPLACE TRIGGER ").append(table).append("_BI\n");
            sb.append("BEFORE INSERT ON ").append(table).append("\n");
            sb.append("FOR EACH ROW\n");
            sb.append("BEGIN\n");
            sb.append("  IF :NEW.").append(t.getIdColumn()).append(" IS NULL THEN\n");
            sb.append("    :NEW.").append(t.getIdColumn()).append(" := ").append(table).append("_SEQ.NEXTVAL;\n");
            sb.append("  END IF;\n");
            sb.append("END;\n/\n\n");
        }
        if (!t.rdtExists()) {
            sb.append("-- Rasterdatentabelle: hier legt Oracle die Zellblöcke ab\n");
            sb.append("CREATE TABLE ").append(t.getRdt()).append(" OF SDO_RASTER (\n");
            sb.append("  PRIMARY KEY (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber)\n");
            sb.append(") LOB (rasterBlock) STORE AS SECUREFILE (NOCACHE NOLOGGING);\n");
        }
        if (!t.exists()) {
            sb.append("\n-- Der GeoRaster-Trigger der Spalte; Oracle legt ihn meist selbst an, der Aufruf stellt es sicher\n");
            sb.append("BEGIN\n");
            sb.append("  SDO_GEOR_UTL.createDMLTrigger(").append(literal(table)).append(", ")
                    .append(literal(t.getRasterColumn())).append(");\n");
            sb.append("END;\n/\n");
        }
        return sb.toString();
    }

    private static String pad(String name) {
        StringBuilder sb = new StringBuilder(name);
        while (sb.length() < 8) {
            sb.append(' ');
        }
        return sb.append(' ').toString();
    }

    // ------------------------------------------------------------------ Laden über die Sitzung

    /** Die Speicherangaben für {@code SDO_GEOR.importFrom}; {@code NULL}, wenn die Vorgabe der Datenbank gilt. */
    static String storageParam(RasterRequest r, int bands) {
        StringBuilder sb = new StringBuilder();
        // Schreibweise wie in der Oracle-Dokumentation: mit Komma getrennt, die Blockgröße als Zeilen, Spalten, Bänder
        if (r.getBlockSize() > 0) {
            sb.append("blocking=OPTIMALPADDING,blocksize=(").append(r.getBlockSize()).append(',').append(r.getBlockSize())
                    .append(',').append(Math.max(1, bands)).append(')');
        }
        if (r.isDeflate()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append("compression=DEFLATE");
        }
        return sb.length() == 0 ? "NULL" : literal(sb.toString());
    }

    /**
     * Der Block, der eine Datei über die offene Verbindung lädt. Er enthält
     * zwei Platzhalter: {@link #BIND_FILE} für den Inhalt der Datei und
     * {@link #BIND_ID} für den Schlüssel der neuen Zeile. Er schreibt nicht
     * fest: Commit und Rollback bleiben beim Benutzer.
     *
     * @param file   die Datei, die tatsächlich geladen wird (nach einer Vorstufe deren Ergebnis)
     * @param format das Format für {@code importFrom}: TIFF, PNG, BMP oder GIF
     * @param origin Dateiname für die Spalte QUELLE
     */
    public static String importBlock(RasterTarget t, RasterRequest r, RasterFile file, String format, String origin) {
        boolean georef = georeferences(r, file);
        StringBuilder sb = new StringBuilder();
        sb.append("DECLARE\n");
        sb.append("  gr SDO_GEORASTER;\n");
        sb.append("  n  NUMBER;\n");
        sb.append("BEGIN\n");
        StringBuilder cols = new StringBuilder();
        StringBuilder vals = new StringBuilder();
        if (!t.isKeyByTrigger()) {
            sb.append("  SELECT NVL(MAX(").append(t.getIdColumn()).append("), 0) + 1 INTO n FROM ").append(t.getTable())
                    .append(";\n");
            cols.append(t.getIdColumn());
            vals.append("n");
        }
        if (t.getNameColumn() != null && !r.getName().isEmpty()) {
            sep(cols, vals);
            cols.append(t.getNameColumn());
            vals.append(literal(r.getName()));
        }
        if (t.getSourceColumn() != null && origin != null && !origin.isEmpty()) {
            sep(cols, vals);
            cols.append(t.getSourceColumn());
            vals.append(literal(origin));
        }
        sep(cols, vals);
        cols.append(t.getRasterColumn());
        vals.append("SDO_GEOR.init(").append(literal(t.getRdt())).append(")");
        sb.append("  INSERT INTO ").append(t.getTable()).append(" (").append(cols).append(")\n");
        sb.append("  VALUES (").append(vals).append(")");
        if (t.isKeyByTrigger()) {
            sb.append("\n  RETURNING ").append(t.getIdColumn()).append(" INTO n");
        }
        sb.append(";\n");
        sb.append("  SELECT ").append(t.getRasterColumn()).append(" INTO gr FROM ").append(t.getTable()).append(" WHERE ")
                .append(t.getIdColumn()).append(" = n FOR UPDATE;\n");
        sb.append("  SDO_GEOR.importFrom(gr, ").append(storageParam(r, file.getBands().size())).append(", ")
                .append(literal(format)).append(", ").append(BIND_FILE).append(");\n");
        Double noData = file.getNoData();
        if (noData != null && !noData.isNaN() && !noData.isInfinite()) {
            // Ebene 0 ist das ganze Raster: Der Wert gilt für alle Bänder
            sb.append("  SDO_GEOR.addNODATA(gr, 0, ").append(RasterFile.plain(noData)).append(");\n");
        }
        if (georef) {
            double[] g = file.getGeoTransform();
            sb.append("  -- Lage: x = a*Spalte + b*Zeile + c, y = d*Spalte + e*Zeile + f, bezogen auf die linke obere Zellecke\n");
            sb.append("  SDO_GEOR.georeference(gr, ").append(r.getSrid()).append(", 1,\n");
            sb.append("      SDO_NUMBER_ARRAY(").append(RasterFile.plain(g[1])).append(", ").append(RasterFile.plain(g[2]))
                    .append(", ").append(RasterFile.plain(g[0])).append("),\n");
            sb.append("      SDO_NUMBER_ARRAY(").append(RasterFile.plain(g[4])).append(", ").append(RasterFile.plain(g[5]))
                    .append(", ").append(RasterFile.plain(g[3])).append("));\n");
            if (r.isSpatialExtent()) {
                sb.append("  gr.spatialExtent := SDO_GEOR.generateSpatialExtent(gr);\n");
            }
        }
        if (r.isPyramid()) {
            sb.append("  SDO_GEOR.generatePyramid(gr, ").append(literal("resampling=" + r.getResampling().name())).append(");\n");
        }
        sb.append("  UPDATE ").append(t.getTable()).append(" SET ").append(t.getRasterColumn()).append(" = gr WHERE ")
                .append(t.getIdColumn()).append(" = n;\n");
        sb.append("  ").append(BIND_ID).append(" := n;\n");
        sb.append("END;");
        return sb.toString();
    }

    private static void sep(StringBuilder cols, StringBuilder vals) {
        if (cols.length() > 0) {
            cols.append(", ");
            vals.append(", ");
        }
    }

    /** Setzt der Ladeblock die Georeferenz? Nur mit Lage in der Datei und einer SRID. */
    public static boolean georeferences(RasterRequest r, RasterFile file) {
        return file != null && file.isGeoreferenced() && r.getSrid() > 0;
    }

    /** Der Ladeblock in der Form für JDBC: die beiden Platzhalter als Fragezeichen, erst die Datei, dann der Schlüssel. */
    public static String forJdbc(String text) {
        // ohne die Kommentarzeilen: Ein Doppelpunkt oder Fragezeichen darin soll dem Treiber nicht als Platzhalter gelten
        StringBuilder plain = new StringBuilder();
        for (String line : text.split("\n")) {
            if (!line.trim().startsWith("--")) {
                plain.append(line).append('\n');
            }
        }
        String block = plain.toString().trim();
        int f = block.indexOf(BIND_FILE);
        int i = block.lastIndexOf(BIND_ID);
        if (f < 0 || i < 0 || f > i) {
            throw new IllegalArgumentException("Der Ladeblock hat nicht die erwarteten Platzhalter");
        }
        return block.substring(0, f) + "?" + block.substring(f + BIND_FILE.length(), i) + "?"
                + block.substring(i + BIND_ID.length());
    }

    // ------------------------------------------------------------------ Schlüssel für den GDAL-Weg

    /** Der nächste freie Schlüssel einer Tabelle ohne eigenen Trigger. */
    public static String nextKey(RasterTarget t) {
        return "SELECT NVL(MAX(" + t.getIdColumn() + "), 0) + 1 FROM " + t.getTable();
    }

    /** Der zuletzt vergebene Schlüssel: nach einem Lauf von GDAL die neue Zeile. */
    public static String lastKey(RasterTarget t) {
        return "SELECT MAX(" + t.getIdColumn() + ") FROM " + t.getTable();
    }

    // ------------------------------------------------------------------ Katalog

    /** Alle GeoRaster-Spalten des Schemas mit der Zahl ihrer Raster und ihrer Rasterdatentabelle. */
    public static String catalogList() {
        return "SELECT c.table_name, c.column_name,\n"
                + "       (SELECT COUNT(*) FROM user_sdo_geor_sysdata s\n"
                + "         WHERE s.table_name = c.table_name AND s.column_name = c.column_name) AS raster,\n"
                + "       (SELECT MIN(s.rdt_table_name) FROM user_sdo_geor_sysdata s\n"
                + "         WHERE s.table_name = c.table_name AND s.column_name = c.column_name) AS rdt\n"
                + "FROM user_tab_columns c\n"
                + "WHERE c.data_type = 'SDO_GEORASTER'\n"
                + "ORDER BY c.table_name, c.column_name";
    }

    /**
     * Was das Programm über eine Zieltabelle wissen muss, als Zeilen aus
     * Kennbuchstabe und Wert; {@link RasterTarget#existing} liest sie.
     */
    public static String targetProbe(String table, String rasterColumn) {
        String t = literal(RasterTarget.upper(table));
        String c = literal(RasterTarget.upper(rasterColumn));
        return "SELECT 'C' AS art, column_name AS a, data_type AS b, column_id AS ord FROM user_tab_columns WHERE table_name = " + t + "\n"
                + "UNION ALL\n"
                + "SELECT 'P', cc.column_name, NULL, cc.position FROM user_constraints k\n"
                + "  JOIN user_cons_columns cc ON cc.constraint_name = k.constraint_name\n"
                + " WHERE k.table_name = " + t + " AND k.constraint_type = 'P'\n"
                + "UNION ALL\n"
                + "SELECT 'T', trigger_name, NULL, 0 FROM user_triggers\n"
                + " WHERE table_name = " + t + " AND trigger_type = 'BEFORE EACH ROW' AND triggering_event LIKE '%INSERT%'\n"
                + "UNION ALL\n"
                + "SELECT 'R', MIN(rdt_table_name), NULL, 0 FROM user_sdo_geor_sysdata\n"
                + " WHERE table_name = " + t + " AND column_name = " + c + " HAVING COUNT(*) > 0\n"
                + "UNION ALL\n"
                + "SELECT 'O', table_name, NULL, 0 FROM user_object_tables WHERE table_name = "
                + literal(RasterTarget.upper(table) + "_RDT") + "\n"
                + "UNION ALL\n"
                + "SELECT 'N', TO_CHAR(COUNT(*)), NULL, 0 FROM user_sdo_geor_sysdata\n"
                + " WHERE table_name = " + t + " AND column_name = " + c + "\n"
                + "ORDER BY 1, 4";
    }

    /** Die Raster einer Tabelle mit dem, was man zuerst wissen will. */
    public static String details(RasterTarget t) {
        String r = "t." + t.getRasterColumn();
        return "SELECT t." + t.getIdColumn() + ",\n"
                + (t.getNameColumn() == null ? "" : "       t." + t.getNameColumn() + ",\n")
                + "       " + r + ".rasterDataTable AS rdt,\n"
                + "       " + r + ".rasterID AS raster_id,\n"
                + "       SDO_GEOR.getModelSRID(" + r + ") AS srid,\n"
                + "       SDO_GEOR.isSpatialReferenced(" + r + ") AS georef,\n"
                + "       (SELECT LISTAGG(column_value, ' x ') WITHIN GROUP (ORDER BY ROWNUM)\n"
                + "          FROM TABLE(SDO_GEOR.getSpatialDimSizes(" + r + "))) AS zeilen_x_spalten,\n"
                + "       SDO_GEOR.getBandDimSize(" + r + ") AS baender,\n"
                + "       SDO_GEOR.getCellDepth(" + r + ") AS zelltiefe,\n"
                + "       SDO_GEOR.getPyramidMaxLevel(" + r + ") AS pyramiden,\n"
                + "       SDO_GEOR.getCompressionType(" + r + ") AS kompression\n"
                + "FROM " + t.getTable() + " t\n"
                + "ORDER BY 1";
    }

    /** Wo die Zellen des Rasters einer Zeile liegen: Rasterdatentabelle und Nummer. */
    public static String refOf(RasterTarget t, String id) {
        String key = id != null && id.trim().matches("-?\\d+") ? id.trim() : literal(id == null ? "" : id);
        return "SELECT t." + t.getRasterColumn() + ".rasterDataTable, t." + t.getRasterColumn() + ".rasterID FROM " + t.getTable()
                + " t WHERE t." + t.getIdColumn() + " = " + key;
    }

    /** Prüft jedes Raster einer Tabelle; TRUE oder die Nummer des Befunds. */
    public static String validate(RasterTarget t) {
        return "SELECT t." + t.getIdColumn() + ",\n"
                + "       SDO_GEOR.validateGeoRaster(t." + t.getRasterColumn() + ") AS gueltig\n"
                + "FROM " + t.getTable() + " t\n"
                + "ORDER BY 1";
    }

    /** Baut die Pyramiden eines Rasters neu; als Skript fürs Worksheet. */
    public static String pyramidScript(RasterTarget t, String id, RasterRequest.Resampling resampling) {
        return "DECLARE\n"
                + "  gr SDO_GEORASTER;\n"
                + "BEGIN\n"
                + "  SELECT " + t.getRasterColumn() + " INTO gr FROM " + t.getTable() + " WHERE " + t.getIdColumn() + " = " + id
                + " FOR UPDATE;\n"
                + "  SDO_GEOR.generatePyramid(gr, " + literal("resampling=" + resampling.name()) + ");\n"
                + "  UPDATE " + t.getTable() + " SET " + t.getRasterColumn() + " = gr WHERE " + t.getIdColumn() + " = " + id + ";\n"
                + "END;\n/\n";
    }
}
