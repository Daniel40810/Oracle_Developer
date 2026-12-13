package com.dan.oradev.grid;

import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import javax.swing.table.AbstractTableModel;

/** Tabellenmodell über einem {@link ResultCursor}; Spalte 0 ist die Zeilennummer. */
public class ResultTableModel extends AbstractTableModel implements ResultCursor.Listener {

    private static final long serialVersionUID = 1L;

    private transient ResultCursor cursor;
    private transient Runnable stateListener;

    /** Hängt das Modell an ein Ergebnis; {@code null} leert die Tabelle. */
    public void setCursor(ResultCursor next) {
        if (cursor != null) {
            cursor.removeListener(this);
        }
        cursor = next;
        if (cursor != null) {
            cursor.addListener(this);
        }
        fireTableStructureChanged();
        stateChanged();
    }

    public ResultCursor getCursor() {
        return cursor;
    }

    /** Wird gerufen, wenn sich Zeilenzahl oder Ladezustand ändern. */
    public void setStateListener(Runnable r) {
        stateListener = r;
    }

    @Override
    public int getRowCount() {
        return cursor == null ? 0 : cursor.getRowCount();
    }

    @Override
    public int getColumnCount() {
        return cursor == null ? 0 : cursor.getColumns().size() + 1;
    }

    @Override
    public String getColumnName(int column) {
        return column == 0 ? "#" : cursor.getColumns().get(column - 1).getName();
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return column == 0 ? Integer.class : Cell.class;
    }

    @Override
    public Object getValueAt(int row, int column) {
        if (column == 0) {
            return Integer.valueOf(row + 1);
        }
        return cursor.getRow(row)[column - 1];
    }

    @Override
    public void rowsAdded(int firstRow, int lastRow) {
        fireTableRowsInserted(firstRow, lastRow);
    }

    @Override
    public void rowsChanged(int firstRow, int lastRow) {
        fireTableRowsUpdated(firstRow, lastRow);
    }

    @Override
    public void stateChanged() {
        if (stateListener != null) {
            stateListener.run();
        }
    }
}
