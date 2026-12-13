package com.dan.oradev.text;

/** Was die Objektansicht über einen Text-Index vorab wissen muss. */
public final class TextIndexInfo {

    private final String owner;
    private final String name;
    private final String indexType;
    private final boolean partitioned;
    private final String tableOwner;
    private final String table;
    private final String columns;
    private final boolean own;

    public TextIndexInfo(String owner, String name, String indexType, boolean partitioned, String tableOwner,
                         String table, String columns, boolean own) {
        this.owner = owner;
        this.name = name;
        this.indexType = indexType;
        this.partitioned = partitioned;
        this.tableOwner = tableOwner;
        this.table = table;
        this.columns = columns;
        this.own = own;
    }

    /**
     * Aus einer Zeile von {@link TextCatalog#indexInfoSql}: Indextyp-Besitzer,
     * Indextyp, partitioniert, Tabellenbesitzer, Tabelle, Spalten.
     * {@code null}, wenn der Index nicht zu Oracle Text gehört.
     */
    public static TextIndexInfo of(String owner, String name, String[] row, boolean own) {
        if (row == null || !"CTXSYS".equals(row[0])) {
            return null;
        }
        return new TextIndexInfo(owner, name, row[1], "YES".equals(row[2]), row[3], row[4], row[5], own);
    }

    public String getOwner() { return owner; }
    public String getName() { return name; }

    /** {@code CONTEXT}, {@code CTXCAT}, {@code CTXRULE} oder der Typ der Suchindizes. */
    public String getIndexType() { return indexType; }
    public boolean isPartitioned() { return partitioned; }
    public String getTableOwner() { return tableOwner; }
    public String getTable() { return table; }
    public String getColumns() { return columns; }

    /** Der Index gehört dem angemeldeten Benutzer: Dann gibt es die Sichten {@code CTX_USER_…}. */
    public boolean isOwn() { return own; }

    /** {@code BESITZER.NAME} für die CTX-Pakete. */
    public String qualified() {
        return TextCatalog.qualified(owner, name);
    }
}
