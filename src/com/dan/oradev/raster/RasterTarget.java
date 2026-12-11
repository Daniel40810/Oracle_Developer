package com.dan.oradev.raster;

import java.util.List;
import java.util.Locale;

/**
 * Wohin ein Raster geladen wird: Tabelle, Schlüsselspalte, GeoRaster-Spalte
 * und die Rasterdatentabelle (RDT), in der Oracle die Zellblöcke ablegt.
 */
public final class RasterTarget {

    private String table = "";
    private String idColumn = "ID";
    private String rasterColumn = "RASTER";
    private String rdt = "";
    private String nameColumn;
    private String sourceColumn;
    private boolean exists;
    private boolean rdtExists;
    private boolean keyByTrigger = true;
    private int rasters;
    private String conflict;

    private RasterTarget() { }

    /**
     * Eine Tabelle, die es noch nicht gibt, im Zuschnitt des Programms:
     * ID aus Sequence und Trigger, NAME, QUELLE, GELADEN, RASTER.
     */
    public static RasterTarget fresh(String table) {
        RasterTarget t = new RasterTarget();
        t.table = upper(table);
        t.rdt = t.table + "_RDT";
        t.nameColumn = "NAME";
        t.sourceColumn = "QUELLE";
        return t;
    }

    /**
     * Eine vorhandene Tabelle, beschrieben durch die Zeilen von
     * {@link RasterSql#targetProbe}: Spalten (C), Primärschlüssel (P),
     * Trigger vor dem Einfügen (T), benutzte RDT (R), vorhandene RDT (O), Zahl der Raster (N).
     */
    public static RasterTarget existing(String table, String rasterColumn, List<String[]> rows) {
        RasterTarget t = new RasterTarget();
        t.table = upper(table);
        t.rasterColumn = upper(rasterColumn);
        t.exists = true;
        t.keyByTrigger = false;
        t.rdt = "";
        String pk = null;
        int pkParts = 0;
        String firstNumber = null;
        String objectTable = null;
        for (String[] r : rows) {
            if (r.length < 2 || r[0] == null || r[1] == null) {
                continue;
            }
            String kind = r[0];
            String a = r[1];
            String b = r.length > 2 && r[2] != null ? r[2] : "";
            if ("C".equals(kind)) {
                if (firstNumber == null && b.startsWith("NUMBER")) {
                    firstNumber = a;
                }
                if (b.startsWith("VARCHAR2") && a.equals("NAME")) {
                    t.nameColumn = a;
                }
                if (b.startsWith("VARCHAR2") && a.equals("QUELLE")) {
                    t.sourceColumn = a;
                }
            } else if ("P".equals(kind)) {
                pk = a;
                pkParts++;
            } else if ("T".equals(kind)) {
                t.keyByTrigger = true;
            } else if ("R".equals(kind)) {
                t.rdt = a;
                t.rdtExists = true;
            } else if ("O".equals(kind)) {
                objectTable = a;
            } else if ("N".equals(kind)) {
                try {
                    t.rasters = Integer.parseInt(a.trim());
                } catch (NumberFormatException ex) {
                    t.rasters = 0;
                }
            }
        }
        t.idColumn = pkParts == 1 ? pk : firstNumber == null ? "" : firstNumber;
        if (t.rdt.isEmpty()) {
            t.rdt = t.table + "_RDT";
            t.rdtExists = objectTable != null;
        }
        return t;
    }

    /**
     * Ein Name, den der Benutzer für eine neue Tabelle eingegeben hat, im
     * Licht dessen, was die Datenbank dazu sagt ({@link RasterSql#targetProbe}
     * mit der Spalte RASTER): Gibt es die Tabelle schon, wird sie zum
     * vorhandenen Ziel; hat sie keine GeoRaster-Spalte, trägt das Ziel den Grund.
     */
    public static RasterTarget typed(String table, List<String[]> rows) {
        String georaster = null;
        boolean any = false;
        boolean rdt = false;
        for (String[] r : rows) {
            if (r.length < 2 || r[0] == null || r[1] == null) {
                continue;
            }
            if ("C".equals(r[0])) {
                any = true;
                if (georaster == null && r.length > 2 && "SDO_GEORASTER".equals(r[2])) {
                    georaster = r[1];
                }
            } else if ("O".equals(r[0])) {
                rdt = true;
            }
        }
        if (!any) {
            RasterTarget t = fresh(table);
            t.rdtExists = rdt;
            return t;
        }
        if (georaster == null) {
            RasterTarget t = fresh(table);
            t.exists = true;
            t.conflict = upper(table) + " gibt es schon, aber ohne GeoRaster-Spalte";
            return t;
        }
        return existing(table, georaster, rows);
    }

    static String upper(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }

    /** Ein einfacher Oracle-Name: Buchstabe, dann Buchstaben, Ziffern, _ $ #; höchstens 128 Zeichen. */
    public static boolean isName(String s) {
        return s != null && s.matches("[A-Za-z][A-Za-z0-9_$#]{0,127}");
    }

    /** Was an den Angaben fehlt oder nicht geht; {@code null}, wenn alles da ist. */
    public String problem() {
        if (table.isEmpty()) {
            return "Zieltabelle fehlt";
        }
        if (!isName(table)) {
            return "„" + table + "“ ist kein einfacher Tabellenname (Buchstaben, Ziffern, _ $ #)";
        }
        if (conflict != null) {
            return conflict;
        }
        if (!isName(rasterColumn)) {
            return "Die GeoRaster-Spalte fehlt";
        }
        if (!isName(idColumn)) {
            return table + " hat keine Schlüsselspalte, über die sich ein Raster wiederfinden lässt";
        }
        if (!isName(rdt)) {
            return "Der Name der Rasterdatentabelle ist nicht brauchbar";
        }
        return null;
    }

    public String getTable() { return table; }
    public String getIdColumn() { return idColumn; }
    public String getRasterColumn() { return rasterColumn; }
    /** Die Rasterdatentabelle. */
    public String getRdt() { return rdt; }
    /** Spalte für den Namen des Rasters oder {@code null}. */
    public String getNameColumn() { return nameColumn; }
    /** Spalte für die Herkunft (Dateiname) oder {@code null}. */
    public String getSourceColumn() { return sourceColumn; }
    public boolean exists() { return exists; }
    public boolean rdtExists() { return rdtExists; }
    /** {@code true}: Die Tabelle vergibt den Schlüssel selbst (Sequence und Trigger); sonst größter Wert plus eins. */
    public boolean isKeyByTrigger() { return keyByTrigger; }
    /** Zahl der Raster, die schon in der Tabelle liegen. */
    public int getRasters() { return rasters; }

    /** {@code true}, wenn vor dem Laden noch etwas angelegt werden muss. */
    public boolean needsSetup() {
        return !exists || !rdtExists;
    }

    @Override
    public String toString() {
        return table + "." + rasterColumn;
    }
}
