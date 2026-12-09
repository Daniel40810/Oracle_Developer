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
    }

    private final Object owner;
    private final SqlStatement statement;
    private final List<Column> columns;
    private final List<Cell[]> rows = new ArrayList<Cell[]>();
    private boolean more = true;
    private boolean loading;
    private final List<Listener> listeners = new ArrayList<Listener>();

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
    /** Die Anweisung hinter dem Ergebnis; {@code null} bei Ergebnissen ohne Datenbank. */
    public SqlStatement getStatement() { return statement; }
    public List<Column> getColumns() { return columns; }
    public int getRowCount() { return rows.size(); }
    public Cell[] getRow(int index) { return rows.get(index); }

    /** {@code true}, solange die Datenbank noch Zeilen bereithält. */
    public boolean hasMore() { return more; }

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
        more = false;
        loading = false;
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.stateChanged();
        }
    }
}
