package com.dan.oradev.vector;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Die Tabelle, in die geladen wird: eine neue, die das Programm nach der
 * Konvention anlegt (Schlüssel aus Sequence und Trigger), oder eine
 * vorhandene mit Geometriespalte.
 */
public final class VectorTarget {

    private static final Set<String> RESERVED = new HashSet<String>(Arrays.asList(("ACCESS ADD ALL ALTER AND ANY AS ASC AUDIT "
            + "BETWEEN BY CHAR CHECK CLUSTER COLUMN COMMENT COMPRESS CONNECT CREATE CURRENT DATE DECIMAL DEFAULT DELETE DESC "
            + "DISTINCT DROP ELSE EXCLUSIVE EXISTS FILE FLOAT FOR FROM GRANT GROUP HAVING IDENTIFIED IMMEDIATE IN INCREMENT INDEX "
            + "INITIAL INSERT INTEGER INTERSECT INTO IS LEVEL LIKE LOCK LONG MAXEXTENTS MINUS MLSLABEL MODE MODIFY NOAUDIT "
            + "NOCOMPRESS NOT NOWAIT NULL NUMBER OF OFFLINE ON ONLINE OPTION OR ORDER PCTFREE PRIOR PUBLIC RAW RENAME RESOURCE "
            + "REVOKE ROW ROWID ROWNUM ROWS SELECT SESSION SET SHARE SIZE SMALLINT START SUCCESSFUL SYNONYM SYSDATE TABLE THEN "
            + "TO TRIGGER UID UNION UNIQUE UPDATE USER VALIDATE VALUES VARCHAR VARCHAR2 VIEW WHENEVER WHERE WITH").split(" ")));

    private final String table;
    private final boolean exists;
    private final String idColumn;
    private final String geometryColumn;
    private final boolean keyByTrigger;
    private final boolean keyInteger;
    private final boolean metadata;
    private final boolean index;
    private final Map<String, String> columns;
    private final String problem;

    private VectorTarget(String table, boolean exists, String idColumn, String geometryColumn, boolean keyByTrigger,
                         boolean keyInteger, boolean metadata, boolean index, Map<String, String> columns, String problem) {
        this.table = table;
        this.exists = exists;
        this.idColumn = idColumn;
        this.geometryColumn = geometryColumn;
        this.keyByTrigger = keyByTrigger;
        this.keyInteger = keyInteger;
        this.metadata = metadata;
        this.index = index;
        this.columns = columns;
        this.problem = problem;
    }

    /** {@code true}, wenn der Text ein einfacher Oracle-Name ist: Buchstabe, dann Buchstaben, Ziffern, _ $ #. */
    public static boolean isName(String s) {
        return s != null && s.matches("[A-Za-z][A-Za-z0-9_$#]{0,127}");
    }

    /**
     * Macht aus einem Feldnamen einen Spaltennamen: groß, Umlaute
     * ausgeschrieben, Sonderzeichen zu Unterstrichen, kein reserviertes Wort.
     */
    public static String launder(String name) {
        String s = name == null ? "" : name.trim();
        s = s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("Ä", "AE").replace("Ö", "OE").replace("Ü", "UE")
                .replace("ß", "ss");
        s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_").replaceAll("_{2,}", "_");
        s = s.replaceAll("^_+", "").replaceAll("_+$", "");
        if (s.isEmpty()) {
            s = "FELD";
        }
        if (!Character.isLetter(s.charAt(0))) {
            s = "F_" + s;
        }
        if (s.length() > 120) {
            s = s.substring(0, 120);
        }
        if (RESERVED.contains(s)) {
            s = s + "_";
        }
        return s;
    }

    /** Sorgt dafür, dass keine zwei Felder dieselbe Spalte bekommen und keines ID oder GEOM heißt. */
    static void distinct(List<VectorField> fields) {
        Set<String> used = new HashSet<String>(Arrays.asList("ID", "GEOM"));
        for (VectorField f : fields) {
            String base = launder(f.getName());
            String c = base;
            for (int n = 2; used.contains(c); n++) {
                c = base + "_" + n;
            }
            used.add(c);
            f.setColumn(c);
        }
    }

    /** Eine neue Tabelle mit den Spalten ID und GEOM. */
    public static VectorTarget fresh(String table) {
        String t = table == null ? "" : table.trim().toUpperCase(Locale.ROOT);
        String p = t.isEmpty() ? "Name der neuen Tabelle fehlt" : !isName(t) ? "„" + t + "“ ist kein einfacher Tabellenname"
                : t.length() > 26 ? "Der Tabellenname ist zu lang: Sequence, Trigger und Index hängen noch ein Kürzel an" : null;
        return new VectorTarget(t, false, "ID", "GEOM", true, false, false, false, new LinkedHashMap<String, String>(), p);
    }

    /**
     * Eine vorhandene Tabelle, beschrieben durch die Zeilen von {@link VectorSql#targetProbe}:
     * C Spalte, Typ, Nummer und Nachkommastellen, P Schlüsselspalte, T Trigger vor dem Einfügen, M Spalte mit Metadaten,
     * X Spalte mit Spatial-Index.
     *
     * @return das Ziel; gibt es die Tabelle nicht, eine neue dieses Namens
     */
    public static VectorTarget existing(String table, List<String[]> rows) {
        String t = table == null ? "" : table.trim().toUpperCase(Locale.ROOT);
        Map<String, String> cols = new LinkedHashMap<String, String>();
        Set<String> whole = new HashSet<String>();
        List<String> keys = new ArrayList<String>();
        List<String> geoms = new ArrayList<String>();
        Set<String> meta = new HashSet<String>();
        Set<String> indexed = new HashSet<String>();
        boolean trigger = false;
        for (String[] r : rows) {
            if (r.length < 2 || r[0] == null) {
                continue;
            }
            if ("C".equals(r[0])) {
                cols.put(r[1], r.length > 2 && r[2] != null ? r[2] : "");
                if (r.length > 2 && "SDO_GEOMETRY".equals(r[2])) {
                    geoms.add(r[1]);
                }
                // ganzzahlig erklärt: NUMBER(n) oder INTEGER; ein bloßes NUMBER hat keine Angabe zu den Nachkommastellen
                if (r.length > 4 && "NUMBER".equals(r[2]) && r[4] != null && r[4].trim().equals("0")) {
                    whole.add(r[1]);
                }
            } else if ("P".equals(r[0])) {
                keys.add(r[1]);
            } else if ("T".equals(r[0])) {
                trigger = true;
            } else if ("M".equals(r[0])) {
                meta.add(r[1]);
            } else if ("X".equals(r[0])) {
                indexed.add(r[1]);
            }
        }
        if (cols.isEmpty()) {
            return fresh(t);
        }
        String geom = geoms.isEmpty() ? null : geoms.contains("GEOM") ? "GEOM" : geoms.get(0);
        String id = keys.size() == 1 ? keys.get(0) : null;
        String p = geom == null ? "Die Tabelle " + t + " hat keine Spalte vom Typ SDO_GEOMETRY" : null;
        return new VectorTarget(t, true, id, geom, trigger, id != null && whole.contains(id), geom != null && meta.contains(geom),
                geom != null && indexed.contains(geom), cols, p);
    }

    public String getTable() { return table; }
    public boolean exists() { return exists; }
    /** Die Schlüsselspalte oder {@code null}, wenn die vorhandene Tabelle keinen einfachen Schlüssel hat. */
    public String getIdColumn() { return idColumn; }
    public String getGeometryColumn() { return geometryColumn; }
    public boolean isKeyByTrigger() { return keyByTrigger; }
    /** {@code true}, wenn die Schlüsselspalte ganzzahlig erklärt ist (NUMBER(n), INTEGER) und nicht als bloßes NUMBER. */
    public boolean isKeyInteger() { return keyInteger; }
    /** {@code true}, wenn die Geometriespalte schon in USER_SDO_GEOM_METADATA steht. */
    public boolean hasMetadata() { return metadata; }
    public boolean hasIndex() { return index; }
    /** Die Spalten der vorhandenen Tabelle mit ihren Typen; leer bei einer neuen. */
    public Map<String, String> getColumns() { return Collections.unmodifiableMap(columns); }
    /** Warum über die Sitzung nicht in dieses Ziel geladen werden kann; {@code null}, wenn es geht. */
    public String problem() {
        return problem(VectorRequest.Route.SESSION);
    }

    /**
     * Warum auf diesem Weg nicht in dieses Ziel geladen werden kann; {@code null}, wenn es geht.
     *
     * <p>Über die Sitzung muss ein Trigger den Schlüssel füllen. GDAL vergibt die Schlüssel beim Anhängen selbst,
     * erkennt die Schlüsselspalte aber nur, wenn sie ganzzahlig erklärt ist: Ein bloßes NUMBER liest sein
     * Oracle-Treiber als Kommazahl, hält die Spalte für ein gewöhnliches Pflichtfeld und weist jede Zeile ab
     * („has a NULL content which is not allowed“).</p>
     */
    public String problem(VectorRequest.Route route) {
        if (problem != null || !exists) {
            return problem;
        }
        if (route == VectorRequest.Route.GDAL) {
            if (idColumn == null) {
                return "GDAL direkt kann an " + table + " nicht anhängen: Die Tabelle hat keinen einfachen Schlüssel, den GDAL füllen könnte. "
                        + "Über die Sitzung geht es";
            }
            if (!keyInteger) {
                return "GDAL direkt kann an " + table + " nicht anhängen: Sein Oracle-Treiber erkennt den Schlüssel nur, wenn die Spalte "
                        + "ganzzahlig erklärt ist (NUMBER(n) oder INTEGER); " + idColumn + " ist " + typeOf(idColumn)
                        + ". Über die Sitzung geht es";
            }
            return null;
        }
        return idColumn != null && !keyByTrigger ? "Der Schlüssel " + idColumn + " von " + table + " hat keinen Trigger, der ihn füllt" : null;
    }

    private String typeOf(String column) {
        String type = columns.get(column);
        return type == null || type.isEmpty() ? "anders erklärt" : "NUMBER".equals(type) ? "ein NUMBER ohne Stellenangabe oder mit Nachkommastellen"
                : type;
    }

    /**
     * Die Felder, die in dieses Ziel gehen: bei einer neuen Tabelle alle,
     * bei einer vorhandenen die, zu denen es eine Spalte gleichen Namens gibt.
     */
    public List<VectorField> accepted(List<VectorField> fields) {
        if (!exists) {
            return fields;
        }
        List<VectorField> out = new ArrayList<VectorField>();
        for (VectorField f : fields) {
            String type = columns.get(f.getColumn());
            if (type != null && !f.getColumn().equals(idColumn) && !f.getColumn().equals(geometryColumn)
                    && !"SDO_GEOMETRY".equals(type)) {
                out.add(f);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return table + (geometryColumn == null ? "" : "." + geometryColumn);
    }
}
