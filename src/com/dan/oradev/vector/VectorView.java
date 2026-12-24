package com.dan.oradev.vector;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.fprogressbar.FProgressBar;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.FileChoice;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.raster.NoteLabel;
import com.dan.oradev.sheet.OutputLog;
import com.dan.oradev.sheet.OutputView;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.sql.Types;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Werkzeugkasten für Vektordaten: eine Datei ansehen oder als Tabelle mit
 * {@code SDO_GEOMETRY} laden. Das Formular sagt, was geladen wird und wohin;
 * daneben steht der Plan mit jedem Schritt, bevor etwas geschieht.
 */
public final class VectorView extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Was die Ansicht vom Hauptfenster braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();

        String user();

        /** Die Datenbank, wie GDAL sie anspricht, oder {@code null}. */
        String gdalDatabase();

        /** Das Passwort der aktiven Verbindung für GDAL; {@code null}: abgelehnt. */
        char[] password();

        /** Legt ein Skript in ein neues Worksheet; {@code run}: gleich ausführen. */
        void toWorksheet(String title, String sql, boolean run);

        void status(String text);

        Window window();

        /** Auf der Sitzung ist etwas geschehen: Die Anzeige der offenen Transaktion soll nachziehen. */
        void changed();

        /** Zeigt den Inhalt einer Datei auf der Karte und im Ergebnis-Grid. */
        default void showFile(String name, ResultCursor cursor) { }

        /** Legt eine Tabelle als Ebene auf die Karte. */
        default void tableToMap(String table) { }

        /** Das Ergebnis, das die Ergebnisfläche gerade zeigt, oder {@code null}. */
        default ResultCursor currentResult() {
            return null;
        }

        /** Wie dieses Ergebnis heißt („SQL 1"). */
        default String resultName() {
            return "Ergebnis";
        }

        /** Die ausgewählten Zeilen dieses Ergebnisses, in der Ergebnisfläche oder auf der Karte; {@code null}: keine. */
        default int[] selectedRows(ResultCursor cursor) {
            return null;
        }

        /** Fragt, ob der Export eine vorhandene Datei ersetzen darf. */
        default boolean confirmReplace(File file) {
            return true;
        }
    }

    public static final int PILL_IMPORT = 0;
    public static final int PILL_EXPORT = 1;
    public static final int PILL_LOG = 2;
    /** So viele Objekte zeigt „Datei ansehen" höchstens. */
    public static final int PREVIEW_LIMIT = 20000;

    private static final String[] CARDS = {"import", "export", "log"};
    private static final String NEW_TABLE = "Neue Tabelle …";
    private static final int WIDE_FROM = 760;
    private static final int FORM_WIDTH = 420;

    private final transient Host host;
    private transient GdalSetup setup;

    private final PillBar pills = new PillBar();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);

    private final FTextfield fileField = field("Vektordatei");
    private final FButton browse = new FButton("…");
    private final NoteLabel fileNote = new NoteLabel(2);
    private final FComboBox layerBox = new FComboBox();
    private final FComboBox route = new FComboBox(VectorRequest.Route.values());
    private final FComboBox targetBox = new FComboBox();
    private final FButton reread = new FButton("↻");
    private final FTextfield newTable = field("Name der neuen Tabelle");
    private final FTextfield sourceSrid = field("SRID der Datei");
    private final FTextfield targetSrid = field("SRID in der Tabelle");
    private final FCheckBox dropZ = new FCheckBox("Höhen weglassen");
    private final FCheckBox metadata = new FCheckBox("Metadaten eintragen");
    private final FCheckBox multi = new FCheckBox("Mehrfachgeometrien");
    private final FTextfield gdalDb = field("Datenbank für GDAL");
    private final SqlEditor preview = new SqlEditor();
    private final NoteLabel hint = new NoteLabel(3);
    private final ButtonRow buttons = new ButtonRow();
    private final FProgressBar progress = new FProgressBar();
    private final FButton look = new FButton("Datei ansehen");
    private final FButton create = new FButton("Tabelle anlegen");
    private final FButton toSheet = new FButton("Ins Worksheet");
    private final FButton indexScript = new FButton("Index-Skript");
    private final FButton keyScript = new FButton("Schlüssel-Skript");
    private final FButton toMap = new FButton("Geladenes auf Karte");
    private final FButton load = new FButton("Laden");
    private final JPanel form = new JPanel(new GridBagLayout());
    private final FormHolder formHolder = new FormHolder();
    private final FScrollPane formScroll = new FScrollPane(formHolder);
    private final JPanel planSide = new JPanel(new BorderLayout());
    private final JPanel importCard = new JPanel(new BorderLayout());
    private boolean wide;

    private final transient OutputLog log = new OutputLog();
    private final OutputView logView = new OutputView();
    private final ExportPanel exportPanel;

    private transient VectorFile fileInfo;
    private transient VectorTarget target = VectorTarget.fresh("");
    private transient VectorPlan plan = VectorPlan.build(null, null, new VectorRequest(), null, false, "");
    private transient VectorImport running;
    private transient GdalRun lookRun;
    private transient List<String[]> tableRows = new ArrayList<String[]>();
    private transient VectorTarget loadedTarget;
    private String pendingKeyScript;
    private boolean updating;
    private boolean targetSridTouched;
    private boolean tableTouched;
    private boolean busy;
    private boolean looking;
    private int fileGeneration;
    private int targetGeneration;
    private int pendingReads;
    private String lastStatus = "";
    private final Timer typing;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    @SuppressWarnings("unchecked")
    public VectorView(Host host, GdalSetup setup) {
        super(new BorderLayout());
        this.host = host;
        this.setup = setup;
        pills.addPill("Import");
        pills.addPill("Export");
        pills.addPill("Verlauf");
        exportPanel = new ExportPanel(new ExportHost(), setup);
        pills.setListener(index -> showCard(index));
        typing = new Timer(350, e -> probeTarget());
        typing.setRepeats(false);
        buildImport();
        logView.showLog(log, "Vektor");
        logView.setInfoText("Verlauf der Importe und Exporte");
        body.add(importCard, CARDS[PILL_IMPORT]);
        body.add(exportPanel, CARDS[PILL_EXPORT]);
        body.add(logView, CARDS[PILL_LOG]);
        add(pills, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
        updating = true;
        targetBox.setModel(new DefaultComboBoxModel<Object>(new Object[] {NEW_TABLE}));
        layerBox.setModel(new DefaultComboBoxModel<Object>());
        metadata.setSelected(true);
        updating = false;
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

    private void buildImport() {
        DocumentListener typed = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed(e);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed(e);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed(e);
            }

            private void changed(DocumentEvent e) {
                if (updating) {
                    return;
                }
                if (e.getDocument() == targetSrid.getDocument()) {
                    targetSridTouched = true;
                } else if (e.getDocument() == sourceSrid.getDocument() && !targetSridTouched) {
                    // die Tabelle bekommt das System der Datei, solange niemand ein anderes verlangt
                    updating = true;
                    targetSrid.setText(sourceSrid.getText().trim());
                    updating = false;
                } else if (e.getDocument() == newTable.getDocument()) {
                    tableTouched = true;
                    target = VectorTarget.fresh(newTable.getText());
                    typing.restart();
                }
                refreshPlan();
            }
        };
        for (FTextfield f : new FTextfield[] {newTable, sourceSrid, targetSrid, gdalDb}) {
            f.getDocument().addDocumentListener(typed);
        }
        fileField.addActionListener(e -> setFile(new File(fileField.getText().trim())));
        browse.setVariant(FButtonVariant.GHOST);
        browse.setToolTipText("Vektordatei wählen: GeoPackage, Shapefile, GeoJSON, KML, GPX und was GDAL sonst liest");
        browse.addActionListener(e -> {
            File f = FileChoice.open(host.window(), FileChoice.VECTOR, "Vektordatei wählen");
            if (f != null) {
                setFile(f);
            }
        });
        reread.setVariant(FButtonVariant.GHOST);
        reread.setToolTipText("Ziele neu lesen, etwa nachdem das Skript die Tabelle angelegt hat");
        reread.addActionListener(e -> reloadTargets());
        layerBox.addActionListener(e -> {
            if (!updating) {
                layerChosen();
            }
        });
        route.addActionListener(e -> {
            if (!updating) {
                layoutForm();
                refreshPlan();
            }
        });
        targetBox.addActionListener(e -> {
            if (!updating) {
                targetChosen();
            }
        });
        for (FCheckBox c : new FCheckBox[] {dropZ, metadata, multi}) {
            c.addActionListener(e -> refreshPlan());
        }
        multi.setToolTipText("Macht einfache Geometrien zu Mehrfachgeometrien, damit die Tabelle einen einzigen Typ hat");
        preview.setEditable(false);
        progress.setVisible(false);

        look.setVariant(FButtonVariant.GHOST);
        look.setToolTipText("Zeigt die Datei auf der Karte und im Ergebnis-Grid, ohne sie zu laden");
        look.addActionListener(e -> lookAtFile());
        create.setVariant(FButtonVariant.GHOST);
        create.addActionListener(e -> createTable());
        toSheet.setVariant(FButtonVariant.GHOST);
        toSheet.addActionListener(e -> host.toWorksheet("Plan des Imports", plan.worksheetText(), false));
        indexScript.setVariant(FButtonVariant.GHOST);
        indexScript.setToolTipText("Legt das Skript für den Spatial-Index ins Worksheet. Es schreibt beim Ausführen fest");
        indexScript.addActionListener(e -> {
            VectorTarget t = loadedTarget != null ? loadedTarget : target;
            host.toWorksheet("Spatial-Index", VectorSql.indexScript(t), false);
            hint.show("Das Index-Skript steht im Worksheet. CREATE INDEX schreibt die offene Transaktion fest.", false);
        });
        keyScript.setVariant(FButtonVariant.GHOST);
        keyScript.setVisible(false);
        keyScript.addActionListener(e -> {
            if (pendingKeyScript != null) {
                host.toWorksheet("Schlüssel nach GDAL", pendingKeyScript, false);
                hint.show("Das Skript für Sequence und Trigger steht im Worksheet.", false);
            }
        });
        toMap.setVariant(FButtonVariant.GHOST);
        toMap.setVisible(false);
        toMap.addActionListener(e -> {
            if (loadedTarget != null) {
                host.tableToMap(loadedTarget.getTable());
            }
        });
        load.addActionListener(e -> loadOrCancel());

        for (FButton b : new FButton[] {toMap, keyScript, indexScript, look, create, toSheet, load}) {
            buttons.add(b);
        }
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
        importCard.add(formScroll, BorderLayout.NORTH);
        importCard.add(planSide, BorderLayout.CENTER);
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
                : new java.awt.Dimension(10, Math.min(formHeight, Math.max(120, (int) (body.getHeight() * 0.62))));
        if (now == wide && want.equals(formScroll.getPreferredSize())) {
            return;
        }
        wide = now;
        importCard.remove(formScroll);
        formScroll.setPreferredSize(want);
        importCard.add(formScroll, wide ? BorderLayout.WEST : BorderLayout.NORTH);
        importCard.revalidate();
        importCard.repaint();
    }

    /** Hält das Formular oben und so breit wie die Rollfläche. */
    static final class FormHolder extends JPanel implements javax.swing.Scrollable {
        private static final long serialVersionUID = 1L;

        FormHolder() {
            super(new BorderLayout());
        }

        @Override
        public java.awt.Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return Math.max(24, visible.height - 24);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
        if (gdalDb.getText().trim().isEmpty() && host.gdalDatabase() != null) {
            updating = true;
            gdalDb.setText(host.gdalDatabase());
            updating = false;
        }
        reloadTargets();
        searchGdal();
    }

    /** Import und Export urteilen erst über GDAL, wenn danach gesucht wurde. */
    private void searchGdal() {
        final GdalSetup s = setup;
        if (s != null && !s.isScanned()) {
            s.scanAsync(() -> {
                refreshPlan();
                exportPanel.setSetup(s);
            });
        }
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        body.setBackground(OraLook.bg());
        form.setBackground(OraLook.surface());
        form.setOpaque(true);
        formHolder.setBackground(OraLook.surface());
        formScroll.setBodyColor(OraLook.surface());
        planSide.setBackground(OraLook.surface());
        importCard.setBackground(OraLook.surface());
        for (FCheckBox c : new FCheckBox[] {dropZ, metadata, multi}) {
            c.setTextColor(OraLook.text());
        }
        repaint();
    }

    private void showCard(int index) {
        cards.show(body, CARDS[Math.max(0, Math.min(CARDS.length - 1, index))]);
        if (index == PILL_EXPORT) {
            // das Ergebnis und seine Auswahl können sich geändert haben, seit der Abschnitt zuletzt zu sehen war
            exportPanel.refresh();
        }
    }

    /** Reicht dem Abschnitt „Export" durch, was er vom Hauptfenster braucht, und schreibt seinen Verlauf mit. */
    private final class ExportHost implements ExportPanel.Host {
        @Override
        public SqlRunner runner() {
            return host.runner();
        }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            host.toWorksheet(title, sql, run);
        }

        @Override
        public void status(String text) {
            lastStatus = text;
            host.status(text);
        }

        @Override
        public Window window() {
            return host.window();
        }

        @Override
        public ResultCursor currentResult() {
            return host.currentResult();
        }

        @Override
        public String resultName() {
            return host.resultName();
        }

        @Override
        public int[] selectedRows(ResultCursor cursor) {
            return host.selectedRows(cursor);
        }

        @Override
        public boolean confirmReplace(File file) {
            return host.confirmReplace(file);
        }

        @Override
        public void log(String text, int tone) {
            if (tone == ExportPanel.LOG_HEAD) {
                log.append(RunListener.Tone.ECHO, "── " + new SimpleDateFormat("HH:mm:ss").format(new Date()) + "  Export: " + text);
                return;
            }
            log.append(tone == ExportPanel.LOG_ERROR ? RunListener.Tone.ERROR : tone == ExportPanel.LOG_WARN ? RunListener.Tone.WARN
                    : tone == ExportPanel.LOG_OK ? RunListener.Tone.OK : RunListener.Tone.INFO, text);
        }
    }

    private void layoutForm() {
        boolean session = getRoute() == VectorRequest.Route.SESSION;
        boolean fresh = NEW_TABLE.equals(targetBox.getSelectedItem());
        form.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        row(c, fileField, browse);
        c.gridy++;
        full(c, fileNote);
        if (layerBox.getItemCount() > 1) {
            c.gridy++;
            full(c, layerBox);
        }
        c.gridy++;
        full(c, route);
        c.gridy++;
        row(c, targetBox, reread);
        if (fresh) {
            c.gridy++;
            full(c, newTable);
        }
        c.gridy++;
        pair(c, sourceSrid, targetSrid);
        c.gridy++;
        pair(c, dropZ, session ? metadata : multi);
        if (!session) {
            c.gridy++;
            full(c, gdalDb);
        }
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

    private void pair(GridBagConstraints c, java.awt.Component a, java.awt.Component b) {
        c.gridwidth = 1;
        c.weightx = 1;
        c.gridx = 0;
        form.add(a, c);
        c.gridx = 1;
        form.add(b, c);
    }

    private void row(GridBagConstraints c, java.awt.Component wideOne, java.awt.Component small) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(wideOne, BorderLayout.CENTER);
        p.add(small, BorderLayout.EAST);
        full(c, p);
    }

    // ------------------------------------------------------------------ Datei

    /** Wählt die Datei und liest im Hintergrund, was über sie bekannt ist. */
    @SuppressWarnings("unchecked")
    public void setFile(final File f) {
        final int gen = ++fileGeneration;
        fileInfo = null;
        updating = true;
        fileField.setText(f == null ? "" : f.getPath());
        layerBox.setModel(new DefaultComboBoxModel<Object>());
        updating = false;
        if (f == null || !f.isFile()) {
            fileNote.show(f == null || f.getPath().isEmpty() ? "" : "Datei nicht gefunden", true);
            layoutForm();
            refreshPlan();
            return;
        }
        fileNote.show("Lese " + f.getName() + " …", false);
        refreshPlan();
        pendingReads++;
        final GdalSetup s = setup;
        Thread t = new Thread(() -> {
            if (s != null && !s.isScanned()) {
                s.scan();
            }
            VectorFile info = null;
            String problem = null;
            try {
                info = VectorGdal.inspect(f, s);
            } catch (IOException | RuntimeException ex) {
                problem = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            }
            final VectorFile fInfo = info;
            final String fProblem = problem;
            SwingUtilities.invokeLater(() -> {
                pendingReads--;
                if (gen == fileGeneration) {
                    fileRead(fInfo, fProblem);
                }
            });
        }, "oradev-vektor-info");
        t.setDaemon(true);
        t.start();
    }

    @SuppressWarnings("unchecked")
    private void fileRead(VectorFile info, String problem) {
        fileInfo = info;
        if (info == null) {
            fileNote.show(problem, true);
            layoutForm();
            refreshPlan();
            return;
        }
        fileNote.show(info.summary(), info.getLayers().isEmpty());
        updating = true;
        layerBox.setModel(new DefaultComboBoxModel<Object>(info.getLayers().toArray()));
        updating = false;
        layoutForm();
        layerChosen();
    }

    private VectorLayer layer() {
        Object o = layerBox.getSelectedItem();
        return o instanceof VectorLayer ? (VectorLayer) o : fileInfo == null || fileInfo.getLayers().isEmpty() ? null
                : fileInfo.getLayers().get(0);
    }

    /** Eine Ebene ist gewählt: Koordinatensystem und Tabellenname folgen ihr, solange niemand sie von Hand gesetzt hat. */
    private void layerChosen() {
        VectorLayer l = layer();
        updating = true;
        sourceSrid.setText(l != null && l.getEpsg() > 0 ? String.valueOf(l.getEpsg()) : "");
        if (!targetSridTouched) {
            targetSrid.setText(sourceSrid.getText());
        }
        if (!tableTouched && l != null && NEW_TABLE.equals(targetBox.getSelectedItem())) {
            String base = l.getName().isEmpty() ? fileInfo.getFile().getName().replaceFirst("\\.[A-Za-z0-9]+$", "") : l.getName();
            String name = VectorTarget.launder(base);
            newTable.setText(name.length() > 26 ? name.substring(0, 26) : name);
            target = VectorTarget.fresh(newTable.getText());
        }
        updating = false;
        if (l != null && fileInfo != null && fileInfo.getLayers().size() > 1) {
            fileNote.show(l.summary(), false);
        }
        probeTarget();
        refreshPlan();
    }

    // ------------------------------------------------------------------ Ziel

    /** Liest die Tabellen des Schemas mit Geometriespalte neu. */
    public void reloadTargets() {
        final SqlRunner r = host.runner();
        if (r == null) {
            tableRows = new ArrayList<String[]>();
            fillTargets();
            return;
        }
        pendingReads++;
        r.query(VectorSql.tableList(), 5000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                pendingReads--;
                tableRows = rows;
                fillTargets();
            }

            @Override
            public void failed(OraError error) {
                pendingReads--;
                tableRows = new ArrayList<String[]>();
                fillTargets();
                pills.setInfo(error.firstLine(), true);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void fillTargets() {
        Object before = targetBox.getSelectedItem();
        String wanted = NEW_TABLE.equals(before) ? newTable.getText().trim().toUpperCase(Locale.ROOT) : String.valueOf(before);
        List<Object> items = new ArrayList<Object>();
        items.add(NEW_TABLE);
        Object select = NEW_TABLE;
        for (String[] row : tableRows) {
            if (row[0] != null && !items.contains(row[0])) {
                items.add(row[0]);
                if (row[0].equals(wanted)) {
                    // die Tabelle, die eben noch neu war, gibt es jetzt
                    select = row[0];
                }
            }
        }
        updating = true;
        targetBox.setModel(new DefaultComboBoxModel<Object>(items.toArray()));
        targetBox.setSelectedItem(select);
        updating = false;
        pills.setInfo(host.runner() == null ? "nicht verbunden" : (items.size() - 1) + (items.size() == 2 ? " Tabelle" : " Tabellen")
                + " mit Geometrie", false);
        exportPanel.setTables(tableRows);
        layoutForm();
        probeTarget();
        refreshPlan();
    }

    private void targetChosen() {
        if (NEW_TABLE.equals(targetBox.getSelectedItem())) {
            target = VectorTarget.fresh(newTable.getText());
        }
        layoutForm();
        probeTarget();
        refreshPlan();
    }

    private String targetName() {
        Object o = targetBox.getSelectedItem();
        return NEW_TABLE.equals(o) || o == null ? newTable.getText().trim().toUpperCase(Locale.ROOT) : o.toString();
    }

    private void probeTarget() {
        final int gen = ++targetGeneration;
        final SqlRunner r = host.runner();
        final String table = targetName();
        if (r == null || !VectorTarget.isName(table)) {
            return;
        }
        pendingReads++;
        r.query(VectorSql.targetProbe(table), 5000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                pendingReads--;
                if (gen != targetGeneration) {
                    return;
                }
                target = VectorTarget.existing(table, rows);
                refreshPlan();
            }

            @Override
            public void failed(OraError error) {
                pendingReads--;
                if (gen == targetGeneration) {
                    hint.show(error.firstLine(), true);
                }
            }
        });
    }

    // ------------------------------------------------------------------ Plan

    private VectorRequest.Route getRoute() {
        Object o = route.getSelectedItem();
        return o instanceof VectorRequest.Route ? (VectorRequest.Route) o : VectorRequest.Route.SESSION;
    }

    private VectorRequest request() {
        VectorLayer l = layer();
        VectorRequest r = new VectorRequest().route(getRoute()).layer(l == null ? "" : l.getName());
        int src = VectorRequest.number(sourceSrid.getText());
        // nur wenn es von der Datei abweicht, gilt die Eingabe als Vorgabe
        r.sourceSrid(l != null && src == l.getEpsg() ? 0 : src);
        r.targetSrid(VectorRequest.number(targetSrid.getText()));
        r.dropZ(dropZ.isSelected()).metadata(metadata.isSelected()).multi(multi.isSelected()).gdalDatabase(gdalDb.getText());
        return r;
    }

    private void refreshPlan() {
        plan = VectorPlan.build(fileInfo, target, request(), setup, host.runner() != null, host.user());
        String text = fileInfo == null ? "" : plan.preview();
        if (!text.equals(preview.getText())) {
            preview.setText(text);
            preview.setCaretPosition(0);
        }
        if (!busy && !looking) {
            if (fileInfo == null) {
                hint.show(lastStatus.isEmpty() ? "Eine Vektordatei wählen: ansehen oder als Tabelle laden." : lastStatus, false);
            } else if (plan.getBlocker() != null) {
                hint.show(plan.getBlocker(), !plan.getBlocker().startsWith("Erst "));
            } else {
                hint.show(plan.getHints().isEmpty() ? "Bereit: „Laden“ führt den Plan aus." : plan.getHints().get(0), false);
            }
        }
        updateButtons();
    }

    private void updateButtons() {
        boolean run = busy || looking;
        load.setText(busy ? "Abbrechen" : "Laden");
        load.setEnabled(busy || (!looking && plan.isRunnable()));
        create.setVisible(plan.getSetupScript() != null);
        create.setEnabled(!run);
        toSheet.setEnabled(!run && fileInfo != null);
        look.setText(looking ? "Abbrechen" : "Datei ansehen");
        look.setEnabled(looking || (!busy && fileInfo != null && layer() != null));
        VectorTarget t = loadedTarget != null ? loadedTarget : target;
        indexScript.setVisible(t != null && t.exists() && !t.hasIndex() && t.problem() == null);
        buttons.revalidate();
        indexScript.setEnabled(!run);
        keyScript.setEnabled(!run);
        toMap.setEnabled(!run);
        for (java.awt.Component c : new java.awt.Component[] {fileField, browse, layerBox, route, targetBox, reread, newTable}) {
            c.setEnabled(!run);
        }
    }

    private void createTable() {
        if (plan.getSetupScript() == null) {
            return;
        }
        host.toWorksheet("Tabelle anlegen", plan.getSetupScript(), false);
        hint.show("Das Skript steht im Worksheet. Nach dem Ausführen (F5) liest ↻ die Ziele neu.", false);
    }

    // ------------------------------------------------------------------ Laden

    private void loadOrCancel() {
        if (busy) {
            if (running != null) {
                running.cancel();
            }
            return;
        }
        refreshPlan();
        if (!plan.isRunnable() || fileInfo == null || target == null) {
            return;
        }
        final VectorTarget t = target;
        loadedTarget = null;
        pendingKeyScript = null;
        keyScript.setVisible(false);
        toMap.setVisible(false);
        buttons.revalidate();
        log.append(RunListener.Tone.ECHO, "── " + new SimpleDateFormat("HH:mm:ss").format(new Date()) + "  "
                + fileInfo.getFile().getName() + " → " + t + "  (" + getRoute() + ")");
        busy = true;
        progress.setVisible(true);
        progress.setIndeterminate(true);
        updateButtons();
        running = VectorImport.start(new VectorImport.Host() {
            @Override
            public SqlRunner runner() {
                return host.runner();
            }

            @Override
            public String user() {
                return host.user();
            }

            @Override
            public char[] password() {
                return host.password();
            }
        }, setup, fileInfo, t, request(), plan, new VectorImport.Listener() {
            @Override
            public void step(int index, int total, String title) {
                String text = "Schritt " + index + " von " + total + ": " + title;
                log.append(RunListener.Tone.ECHO, text);
                hint.show(text, false);
                host.status("Vektor: " + text);
            }

            @Override
            public void line(String text, boolean error) {
                log.append(error ? text.startsWith("ERROR") || text.startsWith("ORA-") ? RunListener.Tone.ERROR
                        : RunListener.Tone.WARN : RunListener.Tone.INFO, text);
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
            public void finished(VectorImport.Outcome o) {
                importFinished(t, o);
            }
        });
    }

    private void importFinished(VectorTarget t, VectorImport.Outcome o) {
        busy = false;
        running = null;
        progress.setIndeterminate(false);
        progress.setVisible(false);
        String took = String.format(Locale.GERMANY, " (%.1f s)", o.getMillis() / 1000.0);
        log.append(o.isOk() && !o.hasWarnings() ? RunListener.Tone.OK : o.isOk() || o.isCancelled() ? RunListener.Tone.WARN
                : RunListener.Tone.ERROR, o.getMessage() + took);
        lastStatus = o.getMessage();
        host.status("Vektor: " + o.getMessage());
        host.changed();
        if (o.isOk()) {
            loadedTarget = t;
            pendingKeyScript = o.getKeyScript();
            keyScript.setVisible(pendingKeyScript != null);
            toMap.setVisible(true);
            buttons.revalidate();
            hint.show(o.getMessage() + (o.hasWarnings() ? ". GDAL hat dabei einen Fehler gemeldet, siehe Verlauf" : ""), o.hasWarnings());
            reloadTargets();
        } else {
            hint.show(o.getMessage(), !o.isCancelled());
            if (!o.isCancelled()) {
                pills.select(PILL_LOG);
                showCard(PILL_LOG);
            }
        }
        updateButtons();
    }

    // ------------------------------------------------------------------ Datei ansehen

    /** Zeigt die gewählte Ebene auf der Karte und im Grid, ohne sie zu laden; ein zweiter Aufruf bricht ab. */
    public void lookAtFile() {
        if (looking) {
            if (lookRun != null) {
                lookRun.cancel();
            }
            return;
        }
        final VectorFile info = fileInfo;
        final VectorLayer l = layer();
        if (info == null || l == null || busy) {
            return;
        }
        final int src = VectorRequest.number(sourceSrid.getText());
        final int srid = src > 0 ? src : l.getEpsg();
        if (VectorFile.isGeoJson(info.getFile())) {
            looking = true;
            updateButtons();
            hint.show("Lese " + info.getFile().getName() + " …", false);
            readForLook(info.getFile(), null, l, srid);
            return;
        }
        final GdalInstall g = VectorGdal.converter(setup);
        if (g == null) {
            hint.show("Zum Ansehen dieses Formats braucht es GDAL; ohne GDAL liest das Programm nur GeoJSON", true);
            return;
        }
        final File temp;
        try {
            temp = File.createTempFile("oradev-ansicht-", ".geojson");
            if (!temp.delete()) {
                throw new IOException("Zwischendatei ist nicht frei");
            }
        } catch (IOException ex) {
            hint.show("Zwischendatei ließ sich nicht anlegen: " + ex.getMessage(), true);
            return;
        }
        looking = true;
        updateButtons();
        progress.setVisible(true);
        progress.setIndeterminate(true);
        hint.show("GDAL wandelt " + info.getFile().getName() + " zum Ansehen um …", false);
        GdalCommand cmd = VectorGdal.toGeoJson(g, info.getFile(), l.getName(), temp);
        lookRun = GdalRun.start(cmd, setup.othersOf(g), new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) { }

            @Override
            public void progress(int percent) {
                if (percent >= 0) {
                    progress.setIndeterminate(false);
                    progress.setValue(percent);
                }
            }

            @Override
            public void finished(GdalRun.Result result) {
                lookRun = null;
                if (!result.isOk() || !temp.isFile()) {
                    discard(temp);
                    lookDone(result.isCancelled() ? "Abgebrochen" : "GDAL konnte die Datei nicht umwandeln: " + result.problem(),
                            !result.isCancelled());
                    return;
                }
                readForLook(temp, temp, l, srid);
            }
        });
    }

    private static void discard(File f) {
        if (f != null && !f.delete()) {
            f.deleteOnExit();
        }
    }

    private void lookDone(String text, boolean warn) {
        looking = false;
        progress.setIndeterminate(false);
        progress.setVisible(false);
        lastStatus = text;
        hint.show(text, warn);
        host.status("Vektor: " + text);
        updateButtons();
    }

    /** Liest die Objekte im Hintergrund und baut daraus ein Ergebnis wie aus einer Abfrage. */
    private void readForLook(final File geojson, final File temp, final VectorLayer l, final int srid) {
        final String name = fileInfo.getFile().getName() + (fileInfo.getLayers().size() > 1 ? " · " + l.getName() : "");
        Thread t = new Thread(() -> {
            final List<Cell[]> rows = new ArrayList<Cell[]>();
            final List<String> names = new ArrayList<String>();
            String problem = null;
            boolean more = false;
            final long[] broken = new long[1];
            try {
                // die Felder in der Reihenfolge, in der die Datei sie zuerst nennt
                final java.util.Map<String, Integer> order = new java.util.LinkedHashMap<String, Integer>();
                for (VectorField f : l.getFields()) {
                    order.put(f.getName(), order.size());
                }
                final List<Object[]> raw = new ArrayList<Object[]>();
                GeoJsonReader.Header h = GeoJsonReader.read(geojson, (props, geometry) -> {
                    if (raw.size() >= PREVIEW_LIMIT) {
                        return false;
                    }
                    for (String k : props.keySet()) {
                        if (!order.containsKey(k)) {
                            order.put(k, order.size());
                        }
                    }
                    GeoShape shape = null;
                    try {
                        shape = GeoShape.of(geometry, true);
                    } catch (IllegalArgumentException ex) {
                        broken[0]++;
                    }
                    raw.add(new Object[] {props, shape});
                    return true;
                });
                more = h.isStopped();
                names.addAll(order.keySet());
                for (Object[] r : raw) {
                    Cell[] cells = new Cell[names.size() + 1];
                    java.util.Map<?, ?> props = (java.util.Map<?, ?>) r[0];
                    for (int i = 0; i < names.size(); i++) {
                        Object v = props.get(names.get(i));
                        cells[i] = v == null ? Cell.NULL : v instanceof Number ? new Cell(VectorField.plain((Number) v), Cell.Kind.NUMBER)
                                : new Cell(v instanceof String ? (String) v : VectorField.json(v), Cell.Kind.TEXT);
                    }
                    cells[names.size()] = r[1] == null ? Cell.NULL : new Cell(((GeoShape) r[1]).toGeometry(srid));
                    rows.add(cells);
                }
            } catch (IOException | RuntimeException ex) {
                problem = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            } finally {
                discard(temp);
            }
            final String fProblem = problem;
            final boolean fMore = more;
            SwingUtilities.invokeLater(() -> {
                if (fProblem != null) {
                    lookDone("Die Datei ließ sich nicht lesen: " + fProblem, true);
                    return;
                }
                List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
                for (String n : names) {
                    cols.add(new ResultCursor.Column(n, "VARCHAR2", Types.VARCHAR));
                }
                cols.add(new ResultCursor.Column("GEOM", "MDSYS.SDO_GEOMETRY", Types.STRUCT));
                host.showFile(name, ResultCursor.memory(VectorView.this, cols, rows));
                lookDone(name + ": " + rows.size() + (rows.size() == 1 ? " Objekt" : " Objekte") + " auf der Karte und im Ergebnis"
                        + (fMore ? " (die ersten " + PREVIEW_LIMIT + "; geladen wird alles)" : "")
                        + (broken[0] > 0 ? "; " + broken[0] + " Geometrien unlesbar" : ""), false);
            });
        }, "oradev-vektor-ansicht");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ für Hauptfenster und Tests

    /** Die Verbindung hat gewechselt: Ziele und Plan neu lesen. */
    public void connectionChanged() {
        if (host.gdalDatabase() != null) {
            updating = true;
            gdalDb.setText(host.gdalDatabase());
            updating = false;
        }
        target = NEW_TABLE.equals(targetBox.getSelectedItem()) ? VectorTarget.fresh(newTable.getText()) : target;
        exportPanel.refresh();
        reloadTargets();
    }

    public GdalSetup getSetup() { return setup; }

    public void setSetup(GdalSetup setup) {
        this.setup = setup;
        exportPanel.setSetup(setup);
        refreshPlan();
    }

    public ExportPanel getExportPanel() { return exportPanel; }

    /** Öffnet den Abschnitt „Export" mit einem Ergebnis: seine Abfrage, wenn es eine hat, sonst seine geladenen Zeilen. */
    public void exportResult(ResultCursor cursor, String name) {
        selectPill(PILL_EXPORT);
        exportPanel.exportResult(cursor, name);
    }

    /** Öffnet den Abschnitt „Export" mit den Zeilen einer Kartenebene. */
    public void exportLayer(ResultCursor cursor, String name) {
        selectPill(PILL_EXPORT);
        exportPanel.exportLayer(cursor, name);
    }

    public void selectPill(int index) {
        pills.select(index);
        showCard(index);
    }

    public void setRoute(VectorRequest.Route r) {
        route.setSelectedItem(r);
    }

    /** Wählt das Ziel: eine vorhandene Tabelle oder, wenn es sie nicht gibt, eine neue dieses Namens. */
    public void selectTarget(String table) {
        String t = table == null ? "" : table.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < targetBox.getItemCount(); i++) {
            if (t.equals(String.valueOf(targetBox.getItemAt(i)))) {
                targetBox.setSelectedIndex(i);
                return;
            }
        }
        targetBox.setSelectedItem(NEW_TABLE);
        newTable.setText(t);
    }

    public void setTargetSrid(String text) {
        targetSrid.setText(text);
    }

    public void setSourceSrid(String text) {
        sourceSrid.setText(text);
    }

    public void selectLayer(String name) {
        for (int i = 0; i < layerBox.getItemCount(); i++) {
            Object o = layerBox.getItemAt(i);
            if (o instanceof VectorLayer && ((VectorLayer) o).getName().equals(name)) {
                layerBox.setSelectedIndex(i);
                return;
            }
        }
    }

    public VectorFile getFileInfo() { return fileInfo; }
    public VectorTarget getTarget() { return target; }
    public VectorPlan getPlan() { return plan; }
    public String getPreviewText() { return preview.getText(); }
    public String getFileNote() { return fileNote.getText(); }
    public String getHintText() { return hint.getText(); }
    public String getNewTableText() { return newTable.getText(); }
    public String getTargetSridText() { return targetSrid.getText(); }
    public String getSourceSridText() { return sourceSrid.getText(); }
    /** @return true, wenn jeder sichtbare Knopf ganz in der Knopfreihe liegt (auch nach einem Umbruch) */
    public boolean buttonsFit() {
        for (java.awt.Component c : buttons.getComponents()) {
            if (c.isVisible() && (c.getX() < 0 || c.getY() < 0 || c.getX() + c.getWidth() > buttons.getWidth()
                    || c.getY() + c.getHeight() > buttons.getHeight())) {
                return false;
            }
        }
        return buttons.getHeight() > 0;
    }

    /** @return Zahl der Zeilen, in denen die Knöpfe gerade stehen */
    public int getButtonRows() {
        return buttons.getRowCount();
    }

    public FButton getLoadButton() { return load; }
    public FButton getCreateButton() { return create; }
    public FButton getLookButton() { return look; }
    public FButton getIndexButton() { return indexScript; }
    public FButton getKeyButton() { return keyScript; }
    public FButton getToMapButton() { return toMap; }
    public FCheckBox getDropZBox() { return dropZ; }
    public FCheckBox getMetadataBox() { return metadata; }
    public FComboBox getLayerBox() { return layerBox; }
    public FComboBox getTargetBox() { return targetBox; }
    public PillBar getPills() { return pills; }
    public OutputLog getLog() { return log; }
    public boolean isWide() { return wide; }
    /** {@code true}, solange Auskünfte über Datei oder Ziel unterwegs sind. */
    public boolean isReading() { return pendingReads > 0; }
    public boolean isBusy() { return busy; }
    public boolean isLooking() { return looking; }
}
