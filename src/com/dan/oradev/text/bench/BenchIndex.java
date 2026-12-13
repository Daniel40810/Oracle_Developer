package com.dan.oradev.text.bench;

/**
 * Ein Text-Index, wie die Werkbank ihn braucht: Lage, Spalte und die Art der
 * Suche. CONTEXT- und SEARCH-Indizes suchen mit CONTAINS und SCORE, CTXCAT
 * mit CATSEARCH, CTXRULE mit MATCHES (umgekehrt: ein Text gegen gespeicherte
 * Regeln), JSON-Suchindizes mit JSON_TEXTCONTAINS.
 */
public final class BenchIndex {

    /** Art der Suche. */
    public enum Kind {
        /** CONTAINS mit SCORE, CTX_DOC, COUNT_HITS, EXPLAIN. */
        TEXT("CONTAINS"),
        /** CATSEARCH ohne Score, mit Bedingung auf dem Index-Set. */
        CATALOG("CATSEARCH"),
        /** MATCHES mit MATCH_SCORE: welche Regeln passen zu einem Text. */
        RULE("MATCHES"),
        /** JSON_TEXTCONTAINS mit Pfad. */
        JSON("JSON_TEXTCONTAINS");

        private final String operator;

        Kind(String operator) {
            this.operator = operator;
        }

        public String getOperator() { return operator; }
    }

    private final String owner;
    private final String name;
    private final String indexType;
    private final String tableOwner;
    private final String table;
    private final String column;
    private final boolean partitioned;
    private final Kind kind;

    public BenchIndex(String owner, String name, String indexType, String tableOwner, String table, String column,
            boolean partitioned, boolean jsonColumn) {
        this.owner = owner;
        this.name = name;
        this.indexType = indexType == null ? "" : indexType;
        this.tableOwner = tableOwner;
        this.table = table;
        this.column = column;
        this.partitioned = partitioned;
        this.kind = kindOf(this.indexType, jsonColumn);
    }

    /** Art der Suche aus dem Indextyp; ein CONTEXT- oder SEARCH-Index auf einer JSON-Spalte sucht mit JSON_TEXTCONTAINS. */
    public static Kind kindOf(String indexType, boolean jsonColumn) {
        if ("CTXCAT".equalsIgnoreCase(indexType)) {
            return Kind.CATALOG;
        }
        if ("CTXRULE".equalsIgnoreCase(indexType)) {
            return Kind.RULE;
        }
        return jsonColumn ? Kind.JSON : Kind.TEXT;
    }

    /**
     * Aus einer Zeile von {@link BenchSql#indexesSql}: Besitzer, Name, Indextyp,
     * Tabellenbesitzer, Tabelle, Spalte, partitioniert, JSON-Spalte.
     */
    public static BenchIndex of(String[] r) {
        return new BenchIndex(r[0], r[1], r[2], r[3], r[4], r[5], "YES".equals(r[6]), r[7] != null && !"0".equals(r[7].trim()));
    }

    public String getOwner() { return owner; }
    public String getName() { return name; }
    public String getIndexType() { return indexType; }
    public String getTableOwner() { return tableOwner; }
    public String getTable() { return table; }
    public String getColumn() { return column; }
    public boolean isPartitioned() { return partitioned; }
    public Kind getKind() { return kind; }

    /** Ob die Suche einen Score liefert (CONTAINS, MATCHES). */
    public boolean hasScore() {
        return kind == Kind.TEXT || kind == Kind.RULE;
    }

    /** {@code BESITZER.NAME} für die CTX-Pakete. */
    public String qualified() {
        return owner + "." + name;
    }

    /** Kennung für Einstellungen und Vergleiche. */
    public String key() {
        return qualified();
    }

    /** Beschriftung in der Auswahl, z. B. „ORT_TEXT_IX — CONTEXT · ORT (BESCHREIBUNG)“. */
    public String label(String sessionSchema) {
        String own = owner.equalsIgnoreCase(sessionSchema) ? name : qualified();
        String tab = tableOwner == null || tableOwner.equalsIgnoreCase(owner) ? table : tableOwner + "." + table;
        return own + " — " + typeLabel() + " · " + tab + (column == null ? "" : " (" + column + ")")
                + (partitioned ? " · lokal" : "");
    }

    /** Indextyp, bei JSON mit Zusatz. */
    public String typeLabel() {
        if (kind == Kind.JSON) {
            return "CONTEXT_V2".equalsIgnoreCase(indexType) ? "SEARCH FOR JSON" : indexType + " · JSON";
        }
        return "CONTEXT_V2".equalsIgnoreCase(indexType) ? "SEARCH" : indexType;
    }

    @Override
    public String toString() {
        return label(owner);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BenchIndex && ((BenchIndex) o).key().equals(key());
    }

    @Override
    public int hashCode() {
        return key().hashCode();
    }
}
