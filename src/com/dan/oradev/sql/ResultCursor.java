package com.dan.oradev.sql;

import com.dan.oradev.geo.SdoDecoder;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ein offenes Abfrageergebnis. Die geladenen Zeilen gehören dem EDT; die
 * JDBC-Objekte fasst nur der Ausführungs-Thread des {@link SqlRunner} an.
 */
public final class ResultCursor {

    /** Eine Ergebnisspalte. */
    public static final class Column {
        private final String name;
        private final String typeName;
        private final int sqlType;

        public Column(String name, String typeName, int sqlType) {
            this.name = name;
            this.typeName = typeName;
            this.sqlType = sqlType;
        }

        public String getName() { return name; }
        public String getTypeName() { return typeName; }
        public int getSqlType() { return sqlType; }
    }

    /** Meldet nachgeladene Zeilen (auf dem EDT). */
    public interface Listener {
        void rowsAdded(int firstRow, int lastRow);

        void stateChanged();

        /** Zeilen eines Ergebnisses im Speicher haben neue Werte (z. B. Ausschnitte der Werkbank). */
        default void rowsChanged(int firstRow, int lastRow) { }
    }

    private final Object owner;
    private final SqlStatement statement;
    private final List<Column> columns;
    private final List<Cell[]> rows = new ArrayList<Cell[]>();
    private boolean more = true;
    private boolean cut;
    private boolean loading;
    private final List<Listener> listeners = new ArrayList<Listener>();
    private String colorHint;

    /** Warum die Verweise der GeoRaster-Zellen fehlen; vom Ausführungs-Thread gesetzt. */
    volatile String rasterProblem;

    // nur für den Ausführungs-Thread
    Statement jdbcStatement;
    ResultSet resultSet;

    ResultCursor(Object owner, SqlStatement statement, List<Column> columns) {
        this.owner = owner;
        this.statement = statement;
        this.columns = Collections.unmodifiableList(columns);
    }

    /**
     * Ein fertiges Ergebnis ohne Datenbank dahinter: Zeilen aus PowerShell
     * oder aus dem Cockpit. Es verhält sich im Grid wie ein ausgelesenes Ergebnis.
     *
     * @param owner wem das Ergebnis gehört (nur zur Unterscheidung)
     */
    public static ResultCursor memory(Object owner, List<Column> columns, List<Cell[]> rows) {
        ResultCursor c = new ResultCursor(owner, null, new ArrayList<Column>(columns));
        c.rows.addAll(rows);
        c.more = false;
        return c;
    }

    public Object getOwner() { return owner; }

    /** Spalte, nach der die Karte die Geometrien dieses Ergebnisses zunächst färbt, oder {@code null}. */
    public String getColorHint() { return colorHint; }

    public void setColorHint(String column) { this.colorHint = column; }

    /**
     * Hängt Zeilen an ein Ergebnis im Speicher an (Werkbank: weitere Treffer);
     * Grid und Karte wachsen mit. Nur auf dem EDT.
     */
    public void appendRows(List<Cell[]> page) {
        if (statement != null) {
            throw new IllegalStateException("nur für Ergebnisse im Speicher");
        }
        append(page, false);
    }

    /** Ersetzt Zeilen eines Ergebnisses im Speicher ab {@code first}; Grid und Karte zeichnen neu. Nur auf dem EDT. */
    public void updateRows(int first, List<Cell[]> fresh) {
        if (statement != null) {
            throw new IllegalStateException("nur für Ergebnisse im Speicher");
        }
        if (fresh.isEmpty() || first < 0 || first + fresh.size() > rows.size()) {
            return;
        }
        for (int i = 0; i < fresh.size(); i++) {
            rows.set(first + i, fresh.get(i));
        }
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.rowsChanged(first, first + fresh.size() - 1);
        }
    }
    /** Die Anweisung hinter dem Ergebnis; {@code null} bei Ergebnissen ohne Datenbank. */
    public SqlStatement getStatement() { return statement; }
    public List<Column> getColumns() { return columns; }
    public int getRowCount() { return rows.size(); }
    public Cell[] getRow(int index) { return rows.get(index); }

    /** {@code true}, solange die Datenbank noch Zeilen bereithält. */
    public boolean hasMore() { return more; }

    /**
     * {@code true}, wenn das Ergebnis geschlossen wurde, bevor alle Zeilen
     * gelesen waren (die nächste Abfrage im Skript, Worksheet geschlossen).
     */
    public boolean isCut() { return cut; }

    public boolean isLoading() { return loading; }

    /** Meldet einen Zuhörer an (Grid, Kartenebene); mehrere dürfen gleichzeitig zuhören. */
    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Index der ersten Geometriespalte oder -1. */
    public int geometryColumn() {
        for (int i = 0; i < columns.size(); i++) {
            if (SdoDecoder.isGeometryType(columns.get(i).getTypeName())) {
                return i;
            }
        }
        return -1;
    }

    /** {@code true}, wenn der Typname ein GeoRaster meint. */
    public static boolean isRasterType(String typeName) {
        String t = typeName == null ? "" : typeName.toUpperCase(java.util.Locale.ROOT);
        return t.equals("SDO_GEORASTER") || t.endsWith(".SDO_GEORASTER");
    }

    /** Index der ersten GeoRaster-Spalte oder -1. */
    public int rasterColumn() {
        for (int i = 0; i < columns.size(); i++) {
            if (isRasterType(columns.get(i).getTypeName())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Warum die GeoRaster-Zellen dieses Ergebnisses nicht sagen, wo ihr
     * Raster liegt; {@code null}, wenn sie es sagen.
     */
    public String getRasterProblem() { return rasterProblem; }

    /** Index der Spalte mit diesem Namen (ohne Groß-/Kleinschreibung) oder -1. */
    public int columnNamed(String name) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).getName().equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * {@code true}, wenn die Zeilen auf GeoRaster verweisen: über eine
     * GeoRaster-Spalte oder über die Spalten RDT und RASTER_ID, wie die
     * Einzelheiten aus dem Rasterkatalog sie tragen.
     */
    public boolean hasRasters() {
        return rasterColumn() >= 0 || (columnNamed("RDT") >= 0 && columnNamed("RASTER_ID") >= 0);
    }

    /**
     * Der Verweis einer Zeile auf ihr GeoRaster.
     *
     * @return Rasterdatentabelle und Nummer oder {@code null}, wenn die Zeile keins trägt
     */
    public String[] rasterOf(int row) {
        if (row < 0 || row >= rows.size()) {
            return null;
        }
        Cell[] cells = rows.get(row);
        int col = rasterColumn();
        if (col >= 0 && col < cells.length && cells[col].isRaster()) {
            return new String[] {cells[col].getRasterTable(), String.valueOf(cells[col].getRasterId())};
        }
        int rdt = columnNamed("RDT");
        int id = columnNamed("RASTER_ID");
        if (rdt >= 0 && id >= 0 && rdt < cells.length && id < cells.length && !cells[rdt].isNull() && !cells[id].isNull()) {
            return new String[] {cells[rdt].getText().trim(), cells[id].getText().trim()};
        }
        return null;
    }

    // ---- EDT-seitige Änderungen, gerufen vom SqlRunner

    void append(List<Cell[]> page, boolean moreAfter) {
        int first = rows.size();
        rows.addAll(page);
        more = moreAfter;
        loading = false;
        for (Listener l : new ArrayList<Listener>(listeners)) {
            if (!page.isEmpty()) {
                l.rowsAdded(first, rows.size() - 1);
            }
            l.stateChanged();
        }
    }

    void setLoading(boolean loading) {
        this.loading = loading;
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.stateChanged();
        }
    }

    void markClosed() {
        if (more) {
            cut = true;
        }
        more = false;
        loading = false;
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.stateChanged();
        }
    }
}
