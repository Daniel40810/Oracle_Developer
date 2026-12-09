package com.dan.oradev.sheet;

import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.fscrollpane.FScrollPane;
import com.dan.ftable.FTable;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.sql.SqlHistory;

import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;

/**
 * Historie-Ansicht: alle ausgeführten Anweisungen, neueste zuerst, mit
 * Suchfeld. Ein Doppelklick übernimmt die Anweisung ins aktive Worksheet.
 */
public class HistoryView extends JPanel {

    /** Übernimmt eine Anweisung aus der Historie. */
    public interface Handler {
        void useSql(String sql);
    }

    private static final long serialVersionUID = 1L;
    private static final String[] COLUMNS = {"Zeit", "Verbindung", "Dauer", "Zeilen", "Erfolg", "SQL"};

    private final transient SqlHistory history;
    private final FTextfield filter = new FTextfield();
    private final Model model = new Model();
    private final FTable table = new FTable(model);
    private final JLabel info = new JLabel(" ");
    private final JPanel top = new JPanel(new BorderLayout(12, 0));
    private final FScrollPane scroll;
    private transient Handler handler;

    private final transient SqlHistory.Listener historyListener = new SqlHistory.Listener() {
        @Override
        public void historyChanged() {
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    reload();
                }
            });
        }
    };
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    public HistoryView(SqlHistory history) {
        super(new BorderLayout());
        this.history = history;
        filter.setLabelText("Suchen in SQL und Verbindung");
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                reload();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                reload();
            }

            @Override
            public void changedUpdate(DocumentEvent e) { }
        });
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.getTableHeader().setReorderingAllowed(false);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    useRow(table.rowAtPoint(e.getPoint()));
                }
            }
        });
        scroll = new FScrollPane(table);
        // JTable setzt bei fehlendem Rahmen den hellen Standardrahmen; ein leerer Rahmen bleibt stehen.
        scroll.setBorder(BorderFactory.createEmptyBorder());

        top.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 12));
        top.add(filter, BorderLayout.CENTER);
        top.add(info, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        applyTheme();
        reload();
        sizeColumns();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        history.addListener(historyListener);
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
        reload();
    }

    @Override
    public void removeNotify() {
        history.removeListener(historyListener);
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
    }

    public void setFilterText(String text) {
        filter.setText(text);
    }

    public int getShownCount() {
        return model.getRowCount();
    }

    /** Test-Hook: derselbe Pfad wie ein Doppelklick auf die Zeile. */
    public void useRow(int row) {
        if (row >= 0 && row < model.entries.size() && handler != null) {
            handler.useSql(model.entries.get(row).getSql());
        }
    }

    private void reload() {
        model.entries = history.list(filter.getText());
        model.fireTableDataChanged();
        int n = model.entries.size();
        info.setText(n + (n == 1 ? " Eintrag" : " Einträge") + (n < history.size() ? " von " + history.size() : ""));
    }

    private void sizeColumns() {
        int[] widths = {130, 170, 70, 60, 60, 600};
        for (int i = 0; i < widths.length && i < table.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        top.setBackground(OraLook.bg());
        info.setForeground(OraLook.muted());
        info.setFont(OraLook.font(FFontRole.CAPTION));
        table.setBodyColor(OraLook.bg());
        table.setTextColor(OraLook.text());
        table.setBackground(OraLook.bg());
        table.setFillsViewportHeight(true);
        table.getTableHeader().setBackground(OraLook.surface());
        if (scroll != null) {
            scroll.setBodyColor(OraLook.bg());
            scroll.getViewport().setBackground(OraLook.bg());
            if (scroll.getColumnHeader() != null) {
                scroll.getColumnHeader().setBackground(OraLook.surface());
            }
        }
        repaint();
    }

    private static final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        private transient List<SqlHistory.Entry> entries = new ArrayList<SqlHistory.Entry>();
        private final SimpleDateFormat time = new SimpleDateFormat("dd.MM. HH:mm:ss");
        private final DecimalFormat seconds = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            SqlHistory.Entry e = entries.get(row);
            switch (column) {
                case 0:
                    return time.format(new Date(e.getTime()));
                case 1:
                    return e.getConnection();
                case 2:
                    return seconds.format(e.getMillis() / 1000.0) + " s";
                case 3:
                    return Integer.valueOf(e.getRows());
                case 4:
                    return e.isOk() ? "ok" : "Fehler";
                default:
                    return e.oneLine();
            }
        }
    }
}
