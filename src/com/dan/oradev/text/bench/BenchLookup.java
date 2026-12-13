package com.dan.oradev.text.bench;

import com.dan.oradev.sql.Sql;

/**
 * Anzeigespalte über einen Fremdschlüssel (Phase 28): statt der Nummer
 * {@code KATEGORIE_SOLL} der Name aus der verknüpften Tabelle, als
 * Unterabfrage {@code (SELECT p."NAME" FROM "O"."KATEGORIE" p WHERE p."ID" = t."KATEGORIE_SOLL")}.
 * Nur Fremdschlüssel mit einer Spalte; als Name gilt NAME, BEZEICHNUNG, TITEL
 * oder LABEL, sonst die erste kurze Zeichenspalte der verknüpften Tabelle.
 */
public final class BenchLookup {

    private final String label;
    private final String column;
    private final String parentOwner;
    private final String parentTable;
    private final String parentKey;
    private final String nameColumn;

    BenchLookup(String label, String column, String parentOwner, String parentTable, String parentKey, String nameColumn) {
        this.label = label;
        this.column = column;
        this.parentOwner = parentOwner;
        this.parentTable = parentTable;
        this.parentKey = parentKey;
        this.nameColumn = nameColumn;
    }

    /** Beschriftung in der Auswahl und Spaltenkopf: {@code KATEGORIE.NAME}. */
    public String getLabel() { return label; }
    /** Die Spalte der Tabelle mit dem Fremdschlüssel. */
    public String getColumn() { return column; }
    public String getParentOwner() { return parentOwner; }
    public String getParentTable() { return parentTable; }
    public String getParentKey() { return parentKey; }
    public String getNameColumn() { return nameColumn; }

    /** Die Unterabfrage für die Suche (Tabelle mit Alias {@code t}). */
    public String expression() {
        return "(SELECT p." + Sql.name(nameColumn) + " FROM " + Sql.ident(parentOwner, parentTable) + " p WHERE p."
                + Sql.name(parentKey) + " = t." + Sql.name(column) + ")";
    }

    /** Die Unterabfrage lesbar fürs Worksheet; Besitzer nur, wenn er nicht das Schema der Sitzung ist. */
    public String niceExpression(String sessionSchema) {
        String table = (parentOwner.equalsIgnoreCase(sessionSchema) ? "" : BenchSql.nice(parentOwner) + ".")
                + BenchSql.nice(parentTable);
        return "(SELECT p." + BenchSql.nice(nameColumn) + " FROM " + table + " p WHERE p." + BenchSql.nice(parentKey)
                + " = t." + BenchSql.nice(column) + ")";
    }

    /** Alias fürs Worksheet: {@code kategorie_name}. */
    public String niceAlias() {
        String a = (parentTable + "_" + nameColumn).toLowerCase(java.util.Locale.ROOT);
        return a.matches("[a-z][a-z0-9_$#]{0,127}") ? a : Sql.name(label);
    }

    @Override
    public String toString() {
        return label;
    }
}
