package com.dan.oradev.sql;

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
    private Listener listener;

    // nur für den Ausführungs-Thread
    Statement jdbcStatement;
    ResultSet resultSet;

    ResultCursor(Object owner, SqlStatement statement, List<Column> columns) {
        this.owner = owner;
        this.statement = statement;
        this.columns = Collections.unmodifiableList(columns);
    }

    public Object getOwner() { return owner; }
    public SqlStatement getStatement() { return statement; }
    public List<Column> getColumns() { return columns; }
    public int getRowCount() { return rows.size(); }
    public Cell[] getRow(int index) { return rows.get(index); }

    /** {@code true}, solange die Datenbank noch Zeilen bereithält. */
    public boolean hasMore() { return more; }

    public boolean isLoading() { return loading; }

    public void setListener(Listener listener) { this.listener = listener; }

    // ---- EDT-seitige Änderungen, gerufen vom SqlRunner

    void append(List<Cell[]> page, boolean moreAfter) {
        int first = rows.size();
        rows.addAll(page);
        more = moreAfter;
        loading = false;
        if (listener != null) {
            if (!page.isEmpty()) {
                listener.rowsAdded(first, rows.size() - 1);
            }
            listener.stateChanged();
        }
    }

    void setLoading(boolean loading) {
        this.loading = loading;
        if (listener != null) {
            listener.stateChanged();
        }
    }

    void markClosed() {
        more = false;
        loading = false;
        if (listener != null) {
            listener.stateChanged();
        }
    }
}
