package com.dan.oradev.grid;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.fscrollpane.FScrollPane;
import com.dan.ftable.FTable;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Ergebnis-Grid: zeigt ein Abfrageergebnis seitenweise. Beim Blättern ans
 * Ende lädt es die nächste Seite nach; NULL-Werte, Zahlen, LOBs und Objekte
 * sind unterscheidbar gemalt.
 */
public class ResultGrid extends JPanel {

    /** Holt weitere Zeilen; die Umsetzung liegt beim Besitzer der Sitzung. */
    public interface Loader {
        void fetchMore(ResultCursor cursor);

        void fetchAll(ResultCursor cursor, Runnable done);
    }

    private static final long serialVersionUID = 1L;
    private static final int MAX_COL_WIDTH = 360;

    private final ResultTableModel model = new ResultTableModel();
    private final GridTable table = new GridTable();
    private final FScrollPane scroll;
    private final JLabel info = new JLabel(" ");
    private final FButton loadAll = new FButton("Alle laden");
    private final JPanel footer = new JPanel() {
        private static final long serialVersionUID = 1L;
        private int laidOutFor = -1;

        @Override
        public void setBounds(int x, int y, int width, int height) {
            super.setBounds(x, y, width, height);
            if (width != laidOutFor) {
                // die Höhe hängt an der Breite: nach einer Breitenänderung neu fragen lassen
                laidOutFor = width;
                revalidate();
            }
        }
    };
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final CellPainter painter = new CellPainter();
    private transient Loader loader;
    private transient java.util.function.Consumer<ResultCursor> resultListener;
    private final transient java.util.List<java.util.function.Consumer<ResultCursor>> resultListeners =
            new java.util.ArrayList<java.util.function.Consumer<ResultCursor>>();
    private boolean sized;

    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    public ResultGrid() {
        super(new BorderLayout());
        table.setModel(model);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setCellSelectionEnabled(true);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        scroll = new FScrollPane(table);
        // JTable setzt bei fehlendem Rahmen den hellen Standardrahmen; ein leerer Rahmen bleibt stehen.
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().addAdjustmentListener(new AdjustmentListener() {
            @Override
            public void adjustmentValueChanged(AdjustmentEvent e) {
                maybeFetch();
            }
        });

        loadAll.setVariant(FButtonVariant.GHOST);
        loadAll.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ResultCursor c = model.getCursor();
                if (c != null && loader != null) {
                    loader.fetchAll(c, null);
                }
            }
        });
        buttons.setOpaque(false);
        buttons.add(loadAll);
        info.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));
        footer.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 6));
        footer.setLayout(new FooterLayout());
        footer.add(info);
        footer.add(buttons);

        add(scroll, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        model.setStateListener(new Runnable() {
            @Override
            public void run() {
                updateState();
            }
        });
        applyTheme();
        updateState();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    public void setLoader(Loader loader) {
        this.loader = loader;
    }

    /** Zeigt ein Ergebnis; {@code null} leert das Grid. */
    public void showResult(ResultCursor cursor) {
        if (model.getCursor() == cursor) {
            return;
        }
        sized = false;
        model.setCursor(cursor);
        sizeColumns();
        JScrollBar v = scroll.getVerticalScrollBar();
        v.setValue(0);
        if (resultListener != null) {
            resultListener.accept(cursor);
        }
        for (java.util.function.Consumer<ResultCursor> l
                : new java.util.ArrayList<java.util.function.Consumer<ResultCursor>>(resultListeners)) {
            l.accept(cursor);
        }
    }

    /** Ein weiterer Zuhörer für wechselnde Ergebnisse, neben dem von {@link #setResultListener}. */
    public void addResultListener(java.util.function.Consumer<ResultCursor> listener) {
        if (listener != null && !resultListeners.contains(listener)) {
            resultListeners.add(listener);
        }
    }

    public void removeResultListener(java.util.function.Consumer<ResultCursor> listener) {
        resultListeners.remove(listener);
    }

    /** Wird gerufen, wenn das Grid ein anderes Ergebnis zeigt (auch {@code null}). */
    public void setResultListener(java.util.function.Consumer<ResultCursor> listener) {
        this.resultListener = listener;
    }

    /** Wählt eine Zeile ganz aus und rollt sie ins Bild. */
    public void selectRow(int row) {
        if (row < 0 || row >= table.getRowCount() || table.getColumnCount() == 0) {
            return;
        }
        table.changeSelection(row, 0, false, false);
        table.setColumnSelectionInterval(0, table.getColumnCount() - 1);
        Rectangle r = table.getCellRect(row, 0, true);
        r.x = table.getVisibleRect().x;
        r.width = 1;
        table.scrollRectToVisible(r);
    }

    /**
     * Wählt mehrere Zeilen ganz aus und rollt die erste ins Bild; sie gilt
     * danach als die zuletzt angefasste. Ohne Zeilen wird die Auswahl aufgehoben.
     */
    public void selectRows(int[] rows) {
        ListSelectionModel sm = table.getSelectionModel();
        int first = -1;
        sm.setValueIsAdjusting(true);
        try {
            sm.clearSelection();
            if (rows != null && table.getColumnCount() > 0) {
                for (int r : rows) {
                    if (r >= 0 && r < table.getRowCount()) {
                        if (first < 0) {
                            first = r;
                        } else {
                            sm.addSelectionInterval(r, r);
                        }
                    }
                }
                if (first >= 0) {
                    // zuletzt hinzugefügt: Sie ist damit die Zeile, an der Karte und Diagramm sich ausrichten
                    sm.addSelectionInterval(first, first);
                }
            }
        } finally {
            sm.setValueIsAdjusting(false);
        }
        if (first < 0) {
            return;
        }
        table.setColumnSelectionInterval(0, table.getColumnCount() - 1);
        Rectangle r = table.getCellRect(first, 0, true);
        r.x = table.getVisibleRect().x;
        r.width = 1;
        table.scrollRectToVisible(r);
    }

    /** Alle gewählten Zeilen, aufsteigend; die zuletzt angefasste steht vorn. */
    public int[] getSelectedRows() {
        int[] rows = table.getSelectedRows();
        int lead = getSelectedRow();
        for (int i = 1; i < rows.length; i++) {
            if (rows[i] == lead) {
                System.arraycopy(rows, 0, rows, 1, i);
                rows[0] = lead;
                break;
            }
        }
        return rows;
    }

    /** Die gewählte Zeile (bei mehreren die zuletzt angefasste) oder -1. */
    public int getSelectedRow() {
        int lead = table.getSelectionModel().getLeadSelectionIndex();
        return lead >= 0 && lead < table.getRowCount() && table.isRowSelected(lead) ? lead : table.getSelectedRow();
    }

    public ResultCursor getResult() {
        return model.getCursor();
    }

    /**
     * Führt {@code done} aus, sobald das gezeigte Ergebnis vollständig geladen
     * ist; fehlen noch Zeilen, werden sie erst geholt. Ohne Ergebnis geschieht nichts.
     */
    public void whenComplete(Runnable done) {
        ResultCursor c = model.getCursor();
        if (c == null) {
            return;
        }
        if (!c.hasMore() || loader == null) {
            done.run();
        } else {
            loader.fetchAll(c, done);
        }
    }

    /** Fügt der Fußzeile einen weiteren Knopf hinzu (z. B. den CSV-Export). */
    public FButton addFooterButton(String label, final Runnable action) {
        FButton b = new FButton(label);
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
        buttons.add(b);
        return b;
    }

    public JTable getTable() {
        return table;
    }

    public String getInfoText() {
        return info.getText();
    }

    private void applyTheme() {
        Color bg = OraLook.bg();
        setBackground(bg);
        footer.setBackground(OraLook.surface());
        info.setForeground(OraLook.muted());
        info.setFont(OraLook.font(FFontRole.CAPTION));
        table.setBackground(bg);
        table.setBodyColor(bg);
        table.setTextColor(OraLook.text());
        table.setGridColor(OraLook.hairline());
        table.setRowHeight(24);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        scroll.getViewport().setBackground(bg);
        scroll.setBodyColor(bg);
        table.getTableHeader().setBackground(OraLook.surface());
        if (scroll.getColumnHeader() != null) {
            scroll.getColumnHeader().setBackground(OraLook.surface());
        }
        repaint();
    }

    private void updateState() {
        ResultCursor c = model.getCursor();
        if (c == null) {
            info.setText("Kein Ergebnis. Strg+Enter führt die Anweisung an der Schreibmarke aus.");
            loadAll.setVisible(false);
            return;
        }
        if (!sized && c.getRowCount() > 0) {
            sizeColumns();
        }
        int n = c.getRowCount();
        String rows = n + (n == 1 ? " Zeile" : " Zeilen");
        if (c.isLoading()) {
            info.setText(rows + " geladen, lade weitere …");
        } else if (c.hasMore()) {
            info.setText(rows + " geladen, weitere vorhanden");
        } else {
            info.setText(rows + ", vollständig");
        }
        loadAll.setVisible(c.hasMore());
        loadAll.setEnabled(!c.isLoading());
    }

    private void maybeFetch() {
        ResultCursor c = model.getCursor();
        if (c == null || loader == null || !c.hasMore() || c.isLoading()) {
            return;
        }
        JScrollBar v = scroll.getVerticalScrollBar();
        // Nur wenn wirklich geblättert wurde: ein frisch gezeigtes Ergebnis steht am Anfang.
        if (v.getValue() > 0 && v.getValue() + v.getVisibleAmount() >= v.getMaximum() - 3 * table.getRowHeight()) {
            loader.fetchMore(c);
        }
    }

    /** Test-Hook: derselbe Pfad wie das Blättern ans Ende. */
    public void simulateScrollToEndForTest() {
        JScrollBar v = scroll.getVerticalScrollBar();
        v.setValue(v.getMaximum());
        maybeFetch();
    }

    /** Spaltenbreiten aus Überschrift und den ersten Zeilen. */
    private void sizeColumns() {
        ResultCursor c = model.getCursor();
        if (c == null || table.getColumnCount() == 0) {
            return;
        }
        FontMetrics fm = table.getFontMetrics(OraLook.mono(12f));
        FontMetrics hfm = table.getFontMetrics(table.getTableHeader().getFont());
        int sample = Math.min(60, c.getRowCount());
        for (int col = 0; col < table.getColumnCount(); col++) {
            TableColumn tc = table.getColumnModel().getColumn(col);
            int w;
            if (col == 0) {
                w = fm.stringWidth("00000") + 16;
            } else {
                w = hfm.stringWidth(model.getColumnName(col)) + 36;
                for (int r = 0; r < sample; r++) {
                    Cell cell = c.getRow(r)[col - 1];
                    String t = cell.isNull() ? "(null)" : firstLine(cell.getText());
                    w = Math.max(w, fm.stringWidth(t) + 22);
                }
                w = Math.min(MAX_COL_WIDTH, w);
            }
            tc.setPreferredWidth(w);
            tc.setWidth(w);
        }
        sized = c.getRowCount() > 0;
    }

    private static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl) + " …";
    }

    // ------------------------------------------------------------------ Export

    /**
     * Schreibt die geladenen Zeilen als CSV (Semikolon-getrennt, UTF-8 mit BOM,
     * damit Excel Umlaute richtig liest).
     *
     * @return Anzahl der geschriebenen Datenzeilen
     */
    public static int writeCsv(ResultCursor c, File file) throws IOException {
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            w.write('﻿');
            for (int i = 0; i < c.getColumns().size(); i++) {
                w.write(i == 0 ? "" : ";");
                w.write(csv(c.getColumns().get(i).getName()));
            }
            w.write("\r\n");
            for (int r = 0; r < c.getRowCount(); r++) {
                Cell[] row = c.getRow(r);
                for (int i = 0; i < row.length; i++) {
                    w.write(i == 0 ? "" : ";");
                    if (!row[i].isNull()) {
                        if (row[i].getGeometry() != null) {
                            w.write(csv(row[i].getGeometry().toWkt()));
                        } else {
                            w.write(row[i].getKind() == Cell.Kind.NUMBER ? row[i].getText() : csv(row[i].getText()));
                        }
                    }
                }
                w.write("\r\n");
            }
        }
        return c.getRowCount();
    }

    private static String csv(String s) {
        if (s.indexOf(';') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) {
            return s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    /**
     * Fußzeile: links die Auskunft, rechts die Knöpfe. Reicht die Breite nicht
     * für beides, rückt die Auskunft in eine eigene Zeile über die Knöpfe,
     * statt bis zur Unkenntlichkeit gekürzt zu werden.
     */
    private final class FooterLayout implements java.awt.LayoutManager {

        private boolean stacked(java.awt.Container parent) {
            java.awt.Insets in = parent.getInsets();
            int w = parent.getWidth() - in.left - in.right;
            return w > 0 && info.getPreferredSize().width + buttons.getPreferredSize().width > w;
        }

        @Override
        public void addLayoutComponent(String name, Component comp) { }

        @Override
        public void removeLayoutComponent(Component comp) { }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container parent) {
            java.awt.Insets in = parent.getInsets();
            Dimension di = info.getPreferredSize();
            Dimension db = buttons.getPreferredSize();
            int h = stacked(parent) ? di.height + 4 + db.height : Math.max(di.height, db.height);
            return new Dimension(di.width + db.width + in.left + in.right, h + in.top + in.bottom);
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container parent) {
            return new Dimension(10, preferredLayoutSize(parent).height);
        }

        @Override
        public void layoutContainer(java.awt.Container parent) {
            java.awt.Insets in = parent.getInsets();
            int w = parent.getWidth() - in.left - in.right;
            int h = parent.getHeight() - in.top - in.bottom;
            Dimension di = info.getPreferredSize();
            Dimension db = buttons.getPreferredSize();
            if (stacked(parent)) {
                info.setBounds(in.left, in.top, w, di.height);
                int bw = Math.min(w, db.width);
                buttons.setBounds(in.left + w - bw, in.top + di.height + 4, bw, db.height);
            } else {
                int bw = Math.min(w, db.width);
                buttons.setBounds(in.left + w - bw, in.top + (h - db.height) / 2, bw, db.height);
                info.setBounds(in.left, in.top, Math.max(0, w - bw), h);
            }
        }
    }

    // ------------------------------------------------------------------ Tabelle und Zellen

    /** FTable mit eigenem Zellenmaler, damit NULL, Zahlen und Objekte unterscheidbar sind. */
    private final class GridTable extends FTable {
        private static final long serialVersionUID = 1L;

        @Override
        public TableCellRenderer getCellRenderer(int row, int column) {
            return painter;
        }
    }

    private static final class CellPainter extends JComponent implements TableCellRenderer {
        private static final long serialVersionUID = 1L;

        private String text = "";
        private Color fg;
        private Color bg;
        private boolean right;
        private boolean italic;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                                                       int row, int column) {
            Color base = row % 2 == 0 ? OraLook.bg() : FColors.blend(OraLook.bg(), OraLook.surface(), 0.7f);
            bg = selected ? FColors.blend(base, OraLook.primary(), 0.30f) : base;
            italic = false;
            right = false;
            if (column == 0) {
                text = String.valueOf(value);
                fg = OraLook.muted();
                right = true;
                bg = selected ? bg : OraLook.surface();
            } else if (value instanceof Cell) {
                Cell c = (Cell) value;
                switch (c.getKind()) {
                    case NULL:
                        text = "(null)";
                        fg = FColors.withAlpha(OraLook.muted(), 150);
                        italic = true;
                        break;
                    case NUMBER:
                        text = c.getText();
                        fg = OraLook.syntaxNumber();
                        right = true;
                        break;
                    case DATE:
                        text = c.getText();
                        fg = OraLook.text();
                        break;
                    case LOB:
                        text = firstLine(c.getText());
                        fg = OraLook.syntaxString();
                        break;
                    case OBJECT:
                    case GEOMETRY:
                        text = c.getText();
                        fg = OraLook.primary();
                        break;
                    default:
                        text = firstLine(c.getText());
                        fg = OraLook.text();
                        break;
                }
            } else {
                text = value == null ? "" : value.toString();
                fg = OraLook.text();
            }
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                g2.setColor(bg);
                g2.fillRect(0, 0, getWidth(), getHeight());
                Font f = OraLook.mono(12f);
                g2.setFont(italic ? f.deriveFont(Font.ITALIC) : f);
                FontMetrics fm = g2.getFontMetrics();
                int avail = getWidth() - 16;
                String s = text;
                if (fm.stringWidth(s) > avail && avail > 0) {
                    int n = s.length();
                    while (n > 1 && fm.stringWidth(s.substring(0, n) + "…") > avail) {
                        n--;
                    }
                    s = s.substring(0, n) + "…";
                }
                int x = right ? getWidth() - 8 - fm.stringWidth(s) : 8;
                g2.setColor(fg);
                g2.drawString(s, x, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            } finally {
                g2.dispose();
            }
        }

        // Renderer-Komponenten brauchen keine Layout- und Repaint-Arbeit.
        @Override
        public void revalidate() { }

        @Override
        public void repaint(long tm, int x, int y, int w, int h) { }

        @Override
        public void repaint() { }

        @Override
        public boolean isOpaque() {
            return true;
        }
    }
}
