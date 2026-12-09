package com.dan.oradev.spatial;

/**
 * Worauf ein Werkzeug arbeitet: eine Tabelle oder View mit Geometriespalte
 * oder eine Abfrage (etwa die einer Kartenebene), die dann als Unterabfrage
 * eingesetzt wird.
 */
public final class SpatialSource {

    private final String label;
    private final String table;
    private final String query;
    private final String column;
    private final int srid;
    private final boolean spaceKnown;
    private final boolean geodetic;

    private SpatialSource(String label, String table, String query, String column, int srid, boolean spaceKnown,
                          boolean geodetic) {
        this.label = label;
        this.table = table;
        this.query = query;
        this.column = column;
        this.srid = srid;
        this.spaceKnown = spaceKnown;
        this.geodetic = geodetic;
    }

    /** Tabelle oder View, mit oder ohne Schema davor; das Koordinatensystem ist noch unbekannt. */
    public static SpatialSource table(String table, String column) {
        return new SpatialSource(table, table == null ? "" : table.trim(), null, column == null ? "" : column.trim(), 0,
                false, false);
    }

    /** Tabelle, deren Koordinatensystem von einer Kartenebene her bekannt ist. */
    public static SpatialSource table(String label, String table, String column, int srid, boolean geodetic) {
        return new SpatialSource(label, table.trim(), null, column.trim(), srid, true, geodetic);
    }

    /** Abfrage als Quelle; ein abschließendes Semikolon wird abgeschnitten. */
    public static SpatialSource query(String label, String sql, String column, int srid, boolean geodetic) {
        String q = sql == null ? "" : sql.trim();
        while (q.endsWith(";") || q.endsWith("/")) {
            q = q.substring(0, q.length() - 1).trim();
        }
        return new SpatialSource(label, null, q, column.trim(), srid, true, geodetic);
    }

    public String getLabel() { return label; }

    /** Tabellenname, wie eingegeben, oder {@code null} bei einer Abfrage. */
    public String getTable() { return table; }

    public String getQuery() { return query; }
    public String getColumn() { return column; }

    /** SRID der Geometrien oder 0, wenn unbekannt oder keins. */
    public int getSrid() { return srid; }

    public boolean isSpaceKnown() { return spaceKnown; }
    public boolean isGeodetic() { return geodetic; }
    public boolean isTable() { return table != null; }

    @Override
    public String toString() {
        return label;
    }
}
