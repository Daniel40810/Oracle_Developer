package com.dan.oradev.vector;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileFilter;
import com.dan.fprogressbar.FProgressBar;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.FileChoice;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.raster.NoteLabel;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlStatement;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Abschnitt „Export" der Ansicht Vektor: Quelle, Format und Datei wählen,
 * den Plan lesen, exportieren. Der Export liest nur; er ändert nichts in der
 * Datenbank.
 */
public final class ExportPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Was der Abschnitt von der Ansicht braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();

        void toWorksheet(String title, String sql, boolean run);

        void status(String text);

        Window window();

        /** Das Ergebnis, das die Ergebnisfläche gerade zeigt, oder {@code null}. */
        ResultCursor currentResult();

        /** Wie dieses Ergebnis heißt („SQL 1"). */
        String resultName();

        /** Die ausgewählten Zeilen dieses Ergebnisses; leer oder {@code null}: keine Auswahl. */
        int[] selectedRows(ResultCursor cursor);

        /** Fragt, ob eine vorhandene Datei ersetzt werden darf. */
        boolean confirmReplace(File file);

        /** Eine Zeile für den Verlauf. */
        void log(String text, int tone);
    }

    /** Töne für {@link Host#log}. */
    public static final int LOG_HEAD = 0;
    public static final int LOG_INFO = 1;
    public static final int LOG_WARN = 2;
    public static final int LOG_ERROR = 3;
    public static final int LOG_OK = 4;

    private static final int WIDE_FROM = 760;
    private static final int FORM_WIDTH = 420;

    private final transient Host host;
    private transient GdalSetup setup;

    private final FComboBox sourceBox = new FComboBox(ExportSource.Kind.values());
    private final FComboBox tableBox = new FComboBox();
    private final FTextfield where = field("Bedingung ohne das Wort WHERE (leer: alle Zeilen)");
    private final NoteLabel subjectNote = new NoteLabel(2);
    private final FButton take = new FButton("↻");
    private final FCheckBox onlySelection = new FCheckBox("Nur die ausgewählten Zeilen");
    private final FComboBox formatBox = new FComboBox(ExportFormat.values());
    private final FTextfield fileField = field("Zieldatei");
    private final FButton browse = new FButton("…");
    private final FTextfield epsg = field("EPSG der Datei (leer: wie die Daten)");
    private final FTextfield geometryColumn = field("Geometriespalte (leer: die erste)");
    private final SqlEditor preview = new SqlEditor();
    private final NoteLabel hint = new NoteLabel(3);
    private final ButtonRow buttons = new ButtonRow();
    private final FProgressBar progress = new FProgressBar();
    private final FButton toSheet = new FButton("Abfrage ins Worksheet");
    private final FButton run = new FButton("Exportieren");
    private final JPanel form = new JPanel(new GridBagLayout());
    private final VectorView.FormHolder formHolder = new VectorView.FormHolder();
    private final FScrollPane formScroll = new FScrollPane(formHolder);
    private final JPanel planSide = new JPanel(new BorderLayout());
    private boolean wide;

    private transient ResultCursor subject;
    private String subjectName = "";
    private boolean handed;
    private transient List<ResultCursor.Column> tableColumns;
    private String tableColumnsOf = "";
    private transient ExportPlan plan;
    private transient ExportRequest request = new ExportRequest();
    private transient VectorExport running;
    private transient VectorExport.Outcome last;
    private boolean updating;
    private boolean busy;
    private int probeGeneration;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    @SuppressWarnings("unchecked")
    ExportPanel(Host host, GdalSetup setup) {
        super(new BorderLayout());
        this.host = host;
        this.setup = setup;
        updating = true;
        tableBox.setModel(new DefaultComboBoxModel<Object>());
        updating = false;
        build();
        layoutForm();
        applyTheme();
        refreshPlan();
    }

    private static FTextfield field(String label) {
        FTextfield f = new FTextfield();
        f.setLabelText(label);
        return f;
    }

    // ------------------------------------------------------------------ Aufbau

    private void build() {
        DocumentListener typed = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed();
            }

            private void changed() {
                if (!updating) {
                    refreshPlan();
                }
            }
        };
        for (FTextfield f : new FTextfield[] {where, fileField, epsg, geometryColumn}) {
            f.getDocument().addDocumentListener(typed);
        }
        sourceBox.addActionListener(e -> {
            if (!updating) {
                layoutForm();
                refreshPlan();
            }
        });
        tableBox.addActionListener(e -> {
            if (!updating) {
                probeTable();
                refreshPlan();
            }
        });
        formatBox.addActionListener(e -> {
            if (!updating) {
                // die Endung der Datei folgt dem Format
                String text = fileField.getText().trim();
                if (!text.isEmpty()) {
                    updating = true;
                    fileField.setText(getFormat().withExtension(new File(text)).getPath());
                    updating = false;
                }
                refreshPlan();
            }
        });
        onlySelection.addActionListener(e -> refreshPlan());
        take.setVariant(FButtonVariant.GHOST);
        take.setToolTipText("Nimmt das Ergebnis, das die Ergebnisfläche jetzt zeigt, mit seiner Auswahl");
        take.addActionListener(e -> takeCurrent());
        browse.setVariant(FButtonVariant.GHOST);
        browse.setToolTipText("Zieldatei wählen; die Endung richtet sich nach dem Format");
        browse.addActionListener(e -> {
            String current = fileField.getText().trim();
            String suggestion = current.isEmpty() ? suggestName() : new File(current).getName();
            File f = FileChoice.save(host.window(), FileChoice.VECTOR_EXPORT, "Exportieren nach", suggestion,
                    current.isEmpty() ? null : new File(current),
                    new FFileFilter(getFormat().getLabel(), getFormat().getExtension()));
            if (f != null) {
                setFile(f);
            }
        });
        preview.setEditable(false);
        progress.setVisible(false);
        toSheet.setVariant(FButtonVariant.GHOST);
        toSheet.setToolTipText("Legt die Abfrage, die der Export liest, ins Worksheet");
        toSheet.addActionListener(e -> {
            ExportSource s = request.getSource();
            if (s != null && s.sql() != null) {
                host.toWorksheet("Abfrage des Exports", s.sql() + ";\n", false);
            }
        });
        run.addActionListener(e -> runOrCancel());
        buttons.add(toSheet);
        buttons.add(run);

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        JPanel notes = new JPanel(new BorderLayout());
        notes.setOpaque(false);
        notes.add(hint, BorderLayout.CENTER);
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(0, 10, 4, 10));
        bar.add(progress, BorderLayout.CENTER);
        notes.add(bar, BorderLayout.SOUTH);
        south.add(notes, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);

        form.setBorder(BorderFactory.createEmptyBorder(6, 6, 2, 6));
        formHolder.add(form, BorderLayout.NORTH);
        formScroll.setBorder(null);
        formScroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        planSide.add(preview, BorderLayout.CENTER);
        planSide.add(south, BorderLayout.SOUTH);
        add(formScroll, BorderLayout.NORTH);
        add(planSide, BorderLayout.CENTER);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                arrange();
            }
        });
    }

    /** Breit steht das Formular links neben dem Plan, schmal darüber. */
    private void arrange() {
        boolean now = getWidth() >= WIDE_FROM;
        int formHeight = form.getPreferredSize().height + 4;
        java.awt.Dimension want = now ? new java.awt.Dimension(FORM_WIDTH, 10)
                : new java.awt.Dimension(10, Math.min(formHeight, Math.max(120, (int) (getHeight() * 0.62))));
        if (now == wide && want.equals(formScroll.getPreferredSize())) {
            return;
        }
        wide = now;
        remove(formScroll);
        formScroll.setPreferredSize(want);
        add(formScroll, wide ? BorderLayout.WEST : BorderLayout.NORTH);
        revalidate();
        repaint();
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

    private void applyTheme() {
        setBackground(OraLook.surface());
        form.setBackground(OraLook.surface());
        form.setOpaque(true);
        formHolder.setBackground(OraLook.surface());
        formScroll.setBodyColor(OraLook.surface());
        planSide.setBackground(OraLook.surface());
        onlySelection.setTextColor(OraLook.text());
        repaint();
    }

    private void layoutForm() {
        ExportSource.Kind kind = getKind();
        form.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        full(c, sourceBox);
        if (kind == ExportSource.Kind.TABLE) {
            c.gridy++;
            full(c, tableBox);
            c.gridy++;
            full(c, where);
        } else {
            c.gridy++;
            row(c, subjectNote, take);
            if (kind == ExportSource.Kind.MEMORY) {
                c.gridy++;
                full(c, onlySelection);
            }
        }
        c.gridy++;
        full(c, formatBox);
        c.gridy++;
        row(c, fileField, browse);
        c.gridy++;
        full(c, epsg);
        c.gridy++;
        full(c, geometryColumn);
        form.revalidate();
        form.repaint();
        arrange();
    }

    private void full(GridBagConstraints c, java.awt.Component comp) {
        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        form.add(comp, c);
    }

    private void row(GridBagConstraints c, java.awt.Component wideOne, java.awt.Component small) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(wideOne, BorderLayout.CENTER);
        p.add(small, BorderLayout.EAST);
        full(c, p);
    }

    // ------------------------------------------------------------------ Quelle

    /** Die Tabellen und Views mit Geometriespalte, wie die Ansicht sie gelesen hat: je Zeile Name und Spalte. */
    @SuppressWarnings("unchecked")
    void setTables(List<String[]> rows) {
        Object before = tableBox.getSelectedItem();
        List<Object> items = new ArrayList<Object>();
        for (String[] r : rows) {
            if (r[0] != null && !items.contains(r[0])) {
                items.add(r[0]);
            }
        }
        updating = true;
        tableBox.setModel(new DefaultComboBoxModel<Object>(items.toArray()));
        if (before != null && items.contains(before)) {
            tableBox.setSelectedItem(before);
        }
        updating = false;
        probeTable();
        refreshPlan();
    }

    /** Liest die Spalten der gewählten Tabelle, damit der Plan die Felder nennen kann. */
    private void probeTable() {
        final Object t = tableBox.getSelectedItem();
        final SqlRunner r = host.runner();
        final int gen = ++probeGeneration;
        if (t == null || r == null) {
            tableColumns = null;
            tableColumnsOf = "";
            return;
        }
        if (String.valueOf(t).equals(tableColumnsOf)) {
            return;
        }
        tableColumns = null;
        r.query(VectorSql.targetProbe(String.valueOf(t)), 2000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen != probeGeneration) {
                    return;
                }
                tableColumns = columnsOf(rows);
                tableColumnsOf = String.valueOf(t);
                refreshPlan();
            }

            @Override
            public void failed(OraError error) {
                if (gen == probeGeneration) {
                    tableColumns = null;
                    refreshPlan();
                }
            }
        });
    }

    /** Aus den Zeilen von {@link VectorSql#targetProbe} die Spalten, wie ein Ergebnis sie meldete. */
    static List<ResultCursor.Column> columnsOf(List<String[]> rows) {
        List<ResultCursor.Column> out = new ArrayList<ResultCursor.Column>();
        for (String[] r : rows) {
            if (r.length < 3 || !"C".equals(r[0]) || r[1] == null) {
                continue;
            }
            String type = r[2] == null ? "" : r[2].toUpperCase(Locale.ROOT);
            int sql = type.equals("NUMBER") || type.equals("INTEGER") ? Types.NUMERIC
                    : type.equals("FLOAT") || type.startsWith("BINARY_") ? Types.DOUBLE
                    : type.contains("CHAR") || type.equals("ROWID") ? Types.VARCHAR
                    : type.equals("DATE") || type.startsWith("TIMESTAMP") ? Types.TIMESTAMP
                    : type.equals("CLOB") || type.equals("NCLOB") ? Types.CLOB : Types.OTHER;
            out.add(new ResultCursor.Column(r[1], type.equals("SDO_GEOMETRY") ? "MDSYS.SDO_GEOMETRY" : type, sql));
        }
        return out;
    }

    /** Nimmt das Ergebnis, das die Ergebnisfläche gerade zeigt. */
    public void takeCurrent() {
        handed = false;
        subject = null;
        refreshPlan();
    }

    /**
     * Übergibt ein Ergebnis zum Export: Hat es eine Abfrage, wird sie neu und vollständig gelesen; sonst gehen die
     * geladenen Zeilen in die Datei.
     */
    public void exportResult(ResultCursor cursor, String name) {
        hand(cursor, name);
        SqlStatement st = cursor == null ? null : cursor.getStatement();
        setKind(st != null && st.getKind() == SqlStatement.Kind.QUERY ? ExportSource.Kind.QUERY : ExportSource.Kind.MEMORY);
    }

    /** Übergibt die Zeilen einer Kartenebene zum Export, so wie sie im Speicher liegen. */
    public void exportLayer(ResultCursor cursor, String name) {
        hand(cursor, name);
        setKind(ExportSource.Kind.MEMORY);
    }

    private void hand(ResultCursor cursor, String name) {
        subject = cursor;
        subjectName = name == null ? "" : name;
        handed = cursor != null;
        updating = true;
        onlySelection.setSelected(false);
        updating = false;
    }

    private ResultCursor subject() {
        if (!handed) {
            subject = host.currentResult();
            subjectName = subject == null ? "" : String.valueOf(host.resultName());
        }
        return subject;
    }

    // ------------------------------------------------------------------ Plan

    private ExportSource.Kind getKind() {
        Object k = sourceBox.getSelectedItem();
        return k instanceof ExportSource.Kind ? (ExportSource.Kind) k : ExportSource.Kind.TABLE;
    }

    public ExportFormat getFormat() {
        Object f = formatBox.getSelectedItem();
        return f instanceof ExportFormat ? (ExportFormat) f : ExportFormat.GPKG;
    }

    private String suggestName() {
        String base = getKind() == ExportSource.Kind.TABLE && tableBox.getSelectedItem() != null
                ? String.valueOf(tableBox.getSelectedItem()).toLowerCase(Locale.ROOT) : "export";
        return base + "." + getFormat().getExtension();
    }

    private ExportSource source() {
        switch (getKind()) {
            case TABLE:
                return ExportSource.table(tableBox.getSelectedItem() == null ? "" : String.valueOf(tableBox.getSelectedItem()),
                        where.getText());
            case QUERY: {
                ResultCursor c = subject();
                SqlStatement st = c == null ? null : c.getStatement();
                return ExportSource.query(st == null ? "" : st.getText());
            }
            default: {
                ResultCursor c = subject();
                int[] rows = onlySelection.isSelected() && c != null ? host.selectedRows(c) : null;
                return ExportSource.memory(c, onlySelection.isSelected() ? (rows == null ? new int[0] : rows) : null, subjectName);
            }
        }
    }

    private void refreshPlan() {
        if (busy) {
            return;
        }
        ExportSource.Kind kind = getKind();
        ExportSource source = source();
        ExportRequest r = new ExportRequest().source(source).format(getFormat())
                .file(fileField.getText().trim().isEmpty() ? null : new File(fileField.getText().trim()))
                .targetEpsg(VectorRequest.number(epsg.getText())).geometryColumn(geometryColumn.getText());
        request = r;
        ResultCursor c = kind == ExportSource.Kind.TABLE ? null : subject();
        List<ResultCursor.Column> columns = kind == ExportSource.Kind.TABLE ? tableColumns : c == null ? null : c.getColumns();
        plan = ExportPlan.build(r, columns, setup, host.runner() != null);
        if (kind != ExportSource.Kind.TABLE) {
            subjectNote.show(describeSubject(kind, c), c == null);
        }
        preview.setText(plan.preview());
        preview.setCaretPosition(0);
        if (plan.getBlocker() != null) {
            hint.show(plan.getBlocker(), true);
        } else if (last != null && last.isOk() && plan.getFile() != null && last.getFiles().contains(plan.getFile())) {
            hint.show(last.getMessage(), false);
        } else {
            hint.show(plan.getHints().isEmpty() ? "Bereit: „Exportieren“ liest die Quelle und schreibt die Datei. Die Datenbank bleibt, wie sie ist"
                    : plan.getHints().get(plan.getHints().size() - 1), false);
        }
        updateButtons();
    }

    private String describeSubject(ExportSource.Kind kind, ResultCursor c) {
        if (c == null) {
            return "Kein Ergebnis: erst eine Abfrage ausführen oder eine Ebene der Karte übergeben";
        }
        String name = subjectName.isEmpty() ? "Ergebnis" : subjectName;
        if (kind == ExportSource.Kind.QUERY) {
            SqlStatement st = c.getStatement();
            return st == null ? name + ": ohne Abfrage (aus einer Datei oder einem Werkzeug); „" + ExportSource.Kind.MEMORY + "“ nimmt die Zeilen"
                    : name + ": " + st.firstLine(70);
        }
        int[] sel = host.selectedRows(c);
        return name + ": " + c.getRowCount() + (c.getRowCount() == 1 ? " Zeile" : " Zeilen") + " geladen"
                + (c.hasMore() ? ", weitere nicht geladen" : "") + (sel != null && sel.length > 0 ? ", " + sel.length + " ausgewählt" : "");
    }

    private void updateButtons() {
        run.setText(busy ? "Abbrechen" : "Exportieren");
        run.setEnabled(busy || (plan != null && plan.isRunnable()));
        toSheet.setVisible(getKind() != ExportSource.Kind.MEMORY);
        toSheet.setEnabled(!busy && request.getSource() != null && request.getSource().sql() != null
                && request.getSource().problem() == null);
        for (java.awt.Component comp : new java.awt.Component[] {sourceBox, tableBox, where, formatBox, fileField, browse, epsg,
            geometryColumn, onlySelection, take}) {
            comp.setEnabled(!busy);
        }
        buttons.revalidate();
    }

    // ------------------------------------------------------------------ Lauf

    private void runOrCancel() {
        if (busy) {
            if (running != null) {
                running.cancel();
            }
            return;
        }
        refreshPlan();
        if (plan == null || !plan.isRunnable()) {
            return;
        }
        final ExportRequest r = request;
        if (r.getFile().exists() && !host.confirmReplace(r.getFile())) {
            hint.show("Nicht exportiert: Die vorhandene Datei bleibt", false);
            return;
        }
        host.log(r.getSource() + " → " + r.getFile().getPath() + "  (" + r.getFormat() + ")", LOG_HEAD);
        busy = true;
        last = null;
        progress.setVisible(true);
        progress.setIndeterminate(true);
        updateButtons();
        running = VectorExport.start(() -> host.runner(), setup, r, plan, new VectorExport.Listener() {
            @Override
            public void step(int index, int total, String title) {
                String text = "Schritt " + index + " von " + total + ": " + title;
                host.log(text, LOG_INFO);
                hint.show(text, false);
                host.status("Export: " + text);
            }

            @Override
            public void line(String text, boolean error) {
                host.log(text, error ? text.startsWith("ERROR") || text.startsWith("ORA-") ? LOG_ERROR : LOG_WARN : LOG_INFO);
            }

            @Override
            public void progress(int percent) {
                if (percent < 0) {
                    progress.setIndeterminate(true);
                } else {
                    progress.setIndeterminate(false);
                    progress.setValue(percent);
                }
            }

            @Override
            public void finished(VectorExport.Outcome o) {
                exportFinished(o);
            }
        });
    }

    private void exportFinished(VectorExport.Outcome o) {
        busy = false;
        running = null;
        last = o;
        progress.setIndeterminate(false);
        progress.setVisible(false);
        String took = String.format(Locale.GERMANY, " (%.1f s)", o.getMillis() / 1000.0);
        host.log(o.getMessage() + took, o.isOk() ? LOG_OK : o.isCancelled() ? LOG_WARN : LOG_ERROR);
        host.status("Export: " + o.getMessage());
        refreshPlan();
        hint.show(o.getMessage(), !o.isOk());
    }

    // ------------------------------------------------------------------ von außen

    void setSetup(GdalSetup s) {
        this.setup = s;
        refreshPlan();
    }

    /** Die Verbindung hat gewechselt oder ein neues Ergebnis ist da. */
    void refresh() {
        tableColumnsOf = "";
        probeTable();
        refreshPlan();
    }

    public void setKind(ExportSource.Kind kind) {
        sourceBox.setSelectedItem(kind);
        layoutForm();
        refreshPlan();
    }

    public void setFormat(ExportFormat f) {
        formatBox.setSelectedItem(f);
    }

    public void setFile(File f) {
        updating = true;
        fileField.setText(f == null ? "" : getFormat().withExtension(f).getPath());
        updating = false;
        refreshPlan();
    }

    public void selectTable(String table) {
        tableBox.setSelectedItem(table);
    }

    public void setWhere(String text) {
        where.setText(text);
    }

    public void setEpsg(String text) {
        epsg.setText(text);
    }

    public void setGeometryColumn(String text) {
        geometryColumn.setText(text);
    }

    public void setOnlySelection(boolean on) {
        onlySelection.setSelected(on);
        refreshPlan();
    }

    public ExportPlan getPlan() { return plan; }
    public ExportRequest getRequest() { return request; }
    public FButton getRunButton() { return run; }
    public FButton getSheetButton() { return toSheet; }
    public FComboBox getTableBox() { return tableBox; }
    public String getFileText() { return fileField.getText(); }
    public String getHintText() { return hint.getText(); }
    public String getSubjectText() { return subjectNote.getText(); }
    public String getPreviewText() { return preview.getText(); }
    public boolean isBusy() { return busy; }
    public boolean isProbing() { return getKind() == ExportSource.Kind.TABLE && tableBox.getSelectedItem() != null && tableColumns == null
            && host.runner() != null; }
    public VectorExport.Outcome getLast() { return last; }
}
