package com.dan.oradev.raster;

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
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.sheet.OutputLog;
import com.dan.oradev.sheet.OutputView;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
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

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Werkzeugkasten für Raster: eine Datei wählen, sehen, was sie ist, und
 * sie als GeoRaster laden, über die offene Sitzung oder mit dem
 * GeoRaster-Treiber von GDAL. Vor dem Lauf steht der ganze Plan da: jeder
 * GDAL-Aufruf und das SQL. Dazu ein Katalog der vorhandenen GeoRaster und
 * die GDAL-Installationen des Rechners.
 */
public final class RasterView extends JPanel {

    /** Was der Werkzeugkasten vom Hauptfenster braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();

        /** Benutzer der aktiven Verbindung; leer ohne Verbindung. */
        String user();

        /**
         * Wie GDAL die Datenbank der aktiven Verbindung anspricht, als Vorgabe
         * fürs Formular: {@code rechner:port/dienst}; {@code null} ohne Verbindung.
         */
        String gdalDatabase();

        /** Passwort der aktiven Verbindung aus dem Tresor oder erfragt; {@code null} bei Abbruch. */
        char[] password();

        /** Übergibt SQL an ein neues Worksheet; mit {@code run} wird es gleich ausgeführt. */
        void toWorksheet(String title, String sql, boolean run);

        void status(String text);

        /** Kurzer Hinweis, der auch ohne Blick auf die Statuszeile ankommt. */
        void hint(String text);

        Window window();

        /** Auf der Sitzung ist etwas geschehen: Die Anzeige der offenen Transaktion soll nachziehen. */
        void changed();

        /** Legt eine Rasterdatei als Ebene auf die Karte. */
        default void toMap(File file, RasterFile info) { }

        /** Legt ein gerade geladenes GeoRaster auf die Karte: die Zeile der Zieltabelle mit diesem Schlüssel. */
        default void loadedToMap(RasterTarget target, String id) { }
    }

    public static final int PILL_IMPORT = 0;
    public static final int PILL_LOG = 1;
    public static final int PILL_CATALOG = 2;
    public static final int PILL_GDAL = 3;

    private static final long serialVersionUID = 1L;
    private static final String NEW_TABLE = "Neue Tabelle …";
    private static final String[] CARDS = {"import", "log", "catalog", "gdal"};
    /** Ab dieser Breite stehen Formular und Plan nebeneinander. */
    private static final int WIDE_FROM = 760;
    private static final int FORM_WIDTH = 420;

    /** Ein Eintrag der Zielauswahl: eine vorhandene GeoRaster-Spalte. */
    private static final class TargetItem {
        final String table;
        final String column;
        final int count;

        TargetItem(String table, String column, int count) {
            this.table = table;
            this.column = column;
            this.count = count;
        }

        String key() {
            return table + "." + column;
        }

        @Override
        public String toString() {
            return key() + " · " + count + (count == 1 ? " Raster" : " Raster");
        }
    }

    private final transient Host host;
    private transient GdalSetup setup;

    private final PillBar pills = new PillBar();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);

    // Import
    private final FTextfield fileField = field("Rasterdatei");
    private final FButton browse = new FButton("…");
    private final NoteLabel fileNote = new NoteLabel(2);
    private final FComboBox route = new FComboBox(RasterRequest.Route.values());
    private final FComboBox targetBox = new FComboBox();
    private final FButton reread = new FButton("↻");
    private final FTextfield newTable = field("Name der neuen Tabelle");
    private final FTextfield nameField = field("Name des Rasters");
    private final FTextfield sridField = field("SRID");
    private final FTextfield warpField = field("Umrechnen nach EPSG");
    private final FComboBox blockBox = new FComboBox(new Object[] {"Blöcke: Vorgabe der Datenbank", "Blöcke: 256 × 256",
        "Blöcke: 512 × 512", "Blöcke: 1024 × 1024"});
    private final FComboBox pyramidBox = new FComboBox(new Object[] {"Pyramiden: keine", "Pyramiden: nächster Nachbar",
        "Pyramiden: bilinear", "Pyramiden: kubisch", "Pyramiden: Mittel aus 4"});
    /** Die Verfahren in der Reihenfolge der Auswahl, hinter „keine". */
    private static final RasterRequest.Resampling[] PYRAMIDS = {RasterRequest.Resampling.NN,
        RasterRequest.Resampling.BILINEAR, RasterRequest.Resampling.CUBIC, RasterRequest.Resampling.AVERAGE4};
    private final FCheckBox deflate = new FCheckBox("DEFLATE");
    private final FCheckBox extent = new FCheckBox("Ausdehnung");
    private final FCheckBox normalize = new FCheckBox("Vorstufe: schlichtes GeoTIFF");
    private final FTextfield gdalDb = field("Datenbank für GDAL");
    private final SqlEditor preview = new SqlEditor();
    private final NoteLabel hint = new NoteLabel(3);
    private final FProgressBar progress = new FProgressBar();
    private final FButton create = new FButton("Tabelle anlegen");
    private final FButton toSheet = new FButton("Ins Worksheet");
    private final FButton load = new FButton("Laden");
    private final FButton fileToMap = new FButton("Datei auf Karte");
    private final FButton loadedToMap = new FButton("Geladenes auf Karte");
    private transient RasterTarget loadedTarget;
    private String loadedId;
    private final JPanel form = new JPanel(new GridBagLayout());
    private final FormHolder formHolder = new FormHolder();
    private final FScrollPane formScroll = new FScrollPane(formHolder);
    private final JPanel planSide = new JPanel(new BorderLayout());
    private final JPanel importCard = new JPanel(new BorderLayout());
    private boolean wide;

    // Verlauf, Katalog, GDAL
    private final transient OutputLog log = new OutputLog();
    private final OutputView logView = new OutputView();
    private final ResultGrid catalogGrid = new ResultGrid();
    private final JPanel catalogCard = new JPanel(new BorderLayout());
    private final ResultGrid gdalGrid = new ResultGrid();
    private final NoteLabel gdalNote = new NoteLabel(4);
    private final JPanel gdalCard = new JPanel(new BorderLayout());

    private transient RasterFile fileInfo;
    private transient RasterTarget target;
    private transient RasterPlan plan = RasterPlan.build(null, null, new RasterRequest(), null, false, "");
    private transient RasterImport running;
    private transient List<String[]> catalogRows = new ArrayList<String[]>();
    private boolean updating;
    private boolean nameTouched;
    private boolean sridTouched;
    private boolean normalizeTouched;
    private boolean busy;
    private int fileGeneration;
    private int targetGeneration;
    private int pendingReads;
    private String lastStatus = "";
    private final Timer typing;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    @SuppressWarnings("unchecked")
    public RasterView(Host host, GdalSetup setup) {
        super(new BorderLayout());
        this.host = host;
        this.setup = setup;
        for (String label : new String[] {"Import", "Verlauf", "Katalog", "GDAL"}) {
            pills.addPill(label);
        }
        pills.setListener(index -> showCard(index));
        typing = new Timer(350, e -> probeTarget());
        typing.setRepeats(false);

        buildImport();
        buildCatalog();
        buildGdal();
        logView.showLog(log, "Raster");
        logView.setInfoText("Verlauf der Importe");
        body.add(importCard, CARDS[PILL_IMPORT]);
        body.add(logView, CARDS[PILL_LOG]);
        body.add(catalogCard, CARDS[PILL_CATALOG]);
        body.add(gdalCard, CARDS[PILL_GDAL]);
        add(pills, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);

        updating = true;
        targetBox.setModel(new DefaultComboBoxModel<Object>(new Object[] {NEW_TABLE}));
        blockBox.setSelectedIndex(2);
        pyramidBox.setSelectedIndex(0);
        extent.setSelected(true);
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

    private static FButton ghost(String text, Runnable action) {
        FButton b = new FButton(text);
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(e -> action.run());
        return b;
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
                if (e.getDocument() == nameField.getDocument()) {
                    nameTouched = true;
                } else if (e.getDocument() == sridField.getDocument()) {
                    sridTouched = true;
                } else if (e.getDocument() == warpField.getDocument() && !sridTouched) {
                    // umgerechnet wird ins Zielsystem; die SRID folgt, solange sie niemand von Hand gesetzt hat
                    int epsg = RasterRequest.number(warpField.getText());
                    updating = true;
                    sridField.setText(epsg > 0 ? String.valueOf(epsg)
                            : fileInfo != null && fileInfo.getEpsg() > 0 ? String.valueOf(fileInfo.getEpsg()) : "");
                    updating = false;
                } else if (e.getDocument() == newTable.getDocument()) {
                    target = RasterTarget.fresh(newTable.getText());
                    typing.restart();
                }
                refreshPlan();
            }
        };
        for (FTextfield f : new FTextfield[] {nameField, sridField, warpField, newTable, gdalDb}) {
            f.getDocument().addDocumentListener(typed);
        }
        fileField.addActionListener(e -> setFile(new File(fileField.getText().trim())));
        browse.setVariant(FButtonVariant.GHOST);
        browse.setToolTipText("Rasterdatei wählen");
        browse.addActionListener(e -> chooseFile());
        reread.setVariant(FButtonVariant.GHOST);
        reread.setToolTipText("Ziele neu lesen, etwa nachdem das Skript die Tabelle angelegt hat");
        reread.addActionListener(e -> reloadTargets());
        route.addActionListener(e -> {
            if (!updating) {
                layoutForm();
                refreshPlan();
            }
        });
        targetBox.addActionListener(e -> {
            if (!updating) {
                targetPicked();
            }
        });
        for (FComboBox b : new FComboBox[] {blockBox, pyramidBox}) {
            b.addActionListener(e -> {
                if (!updating) {
                    refreshPlan();
                }
            });
        }
        for (FCheckBox c : new FCheckBox[] {deflate, extent, normalize}) {
            c.setOpaque(false);
            c.addActionListener(e -> {
                if (e.getSource() == normalize) {
                    normalizeTouched = true;
                }
                refreshPlan();
            });
        }
        normalize.setToolTipText("Wandelt die Datei vorher mit GDAL in ein unkomprimiertes GeoTIFF in Streifen: "
                + "die Form, die der Import über die Sitzung erprobt verträgt");
        extent.setToolTipText("Trägt die Ausdehnung des Rasters als Geometrie ein (spatialExtent)");
        warpField.setToolTipText("Leer: das Koordinatensystem der Datei bleibt. Mit EPSG-Nummer rechnet GDAL vorher um");
        gdalDb.setToolTipText("rechner:port/dienst oder ein Alias aus tnsnames.ora. "
                + "GDAL meldet sich dort mit Benutzer und Passwort der Verbindung an");

        preview.setEditable(false);
        progress.setVisible(false);
        create.setVariant(FButtonVariant.GHOST);
        create.addActionListener(e -> createTable());
        toSheet.setVariant(FButtonVariant.GHOST);
        toSheet.addActionListener(e -> sendToWorksheet());
        load.addActionListener(e -> loadOrCancel());
        fileToMap.setVariant(FButtonVariant.GHOST);
        fileToMap.setToolTipText("Zeigt die Datei auf der Karte, ohne sie zu laden. Was kein schlichtes TIFF ist, wandelt GDAL vorher um");
        fileToMap.addActionListener(e -> showFileOnMap());
        loadedToMap.setVariant(FButtonVariant.GHOST);
        loadedToMap.setVisible(false);
        loadedToMap.addActionListener(e -> {
            if (loadedTarget != null && loadedId != null) {
                host.loadedToMap(loadedTarget, loadedId);
            }
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(loadedToMap);
        buttons.add(fileToMap);
        buttons.add(create);
        buttons.add(toSheet);
        buttons.add(load);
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

    /**
     * Breit (in der Mitte des Docks) steht das Formular links neben dem Plan;
     * schmal (am Rand) steht es darüber.
     */
    private void arrange() {
        boolean now = getWidth() >= WIDE_FROM;
        int formHeight = form.getPreferredSize().height + 4;
        // schmal: Das Formular nimmt, was es braucht, lässt dem Plan aber gut ein Drittel; der Rest rollt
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
    private static final class FormHolder extends JPanel implements javax.swing.Scrollable {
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

    /** {@code true}, wenn Formular und Plan nebeneinander stehen. */
    public boolean isWide() { return wide; }

    private void buildCatalog() {
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        FButton refresh = ghost("Aktualisieren", this::reloadTargets);
        FButton details = ghost("Einzelheiten", () -> catalogAction(false));
        FButton check = ghost("Prüfen", () -> catalogAction(true));
        FButton use = ghost("Als Ziel", this::catalogAsTarget);
        details.setToolTipText("Die Raster der gewählten Tabelle mit SRID, Größe, Bändern und Pyramiden: als Abfrage im Worksheet");
        check.setToolTipText("SDO_GEOR.validateGeoRaster für jedes Raster der gewählten Tabelle: als Abfrage im Worksheet");
        buttons.add(refresh);
        buttons.add(details);
        buttons.add(check);
        buttons.add(use);
        catalogCard.add(buttons, BorderLayout.NORTH);
        catalogCard.add(catalogGrid, BorderLayout.CENTER);
    }

    private void buildGdal() {
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        buttons.add(ghost("Neu suchen", this::rescan));
        buttons.add(ghost("Ordner hinzufügen …", this::addGdalDir));
        gdalCard.add(buttons, BorderLayout.NORTH);
        gdalCard.add(gdalGrid, BorderLayout.CENTER);
        gdalCard.add(gdalNote, BorderLayout.SOUTH);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
        if (setup != null && !setup.isScanned()) {
            rescan();
        } else {
            showInstalls();
        }
        if (!gdalDb.getText().trim().isEmpty() || host.gdalDatabase() == null) {
            return;
        }
        updating = true;
        gdalDb.setText(host.gdalDatabase());
        updating = false;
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
        catalogCard.setBackground(OraLook.surface());
        gdalCard.setBackground(OraLook.surface());
        for (FCheckBox c : new FCheckBox[] {deflate, extent, normalize}) {
            c.setTextColor(OraLook.text());
        }
        repaint();
    }

    private void showCard(int index) {
        cards.show(body, CARDS[Math.max(0, Math.min(CARDS.length - 1, index))]);
    }

    /** Zeigt nur die Felder, die der gewählte Weg braucht. */
    private void layoutForm() {
        boolean session = getRoute() == RasterRequest.Route.SESSION;
        boolean fresh = NEW_TABLE.equals(targetBox.getSelectedItem());
        form.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        row(c, fileField, browse);
        c.gridy++;
        full(c, fileNote);
        c.gridy++;
        full(c, route);
        c.gridy++;
        row(c, targetBox, reread);
        if (fresh) {
            c.gridy++;
            full(c, newTable);
        }
        c.gridy++;
        full(c, nameField);
        c.gridy++;
        pair(c, sridField, warpField);
        c.gridy++;
        full(c, blockBox);
        c.gridy++;
        full(c, pyramidBox);
        c.gridy++;
        pair(c, deflate, extent);
        c.gridy++;
        if (session) {
            full(c, normalize);
        } else {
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

    /** Ein Feld über die ganze Breite mit einem kleinen Knopf dahinter. */
    private void row(GridBagConstraints c, java.awt.Component wide, java.awt.Component small) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(wide, BorderLayout.CENTER);
        p.add(small, BorderLayout.EAST);
        full(c, p);
    }

    // ------------------------------------------------------------------ Datei

    private void chooseFile() {
        File f = FileChoice.open(host.window(), FileChoice.RASTER, "Rasterdatei wählen");
        if (f != null) {
            setFile(f);
        }
    }

    /** Wählt eine Datei und liest im Hintergrund, was sie ist. */
    public void setFile(final File f) {
        final int gen = ++fileGeneration;
        fileInfo = null;
        updating = true;
        fileField.setText(f == null ? "" : f.getPath());
        updating = false;
        if (f == null || !f.isFile()) {
            fileNote.show(f == null || f.getPath().isEmpty() ? "" : "Datei nicht gefunden", true);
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
            RasterFile info = null;
            String problem = null;
            try {
                info = RasterGdal.inspect(f, s);
            } catch (IOException | RuntimeException ex) {
                problem = ex.getMessage();
            }
            final RasterFile fInfo = info;
            final String fProblem = problem;
            SwingUtilities.invokeLater(() -> {
                pendingReads--;
                if (gen == fileGeneration) {
                    fileRead(f, fInfo, fProblem);
                }
            });
        }, "oradev-raster-info");
        t.setDaemon(true);
        t.start();
    }

    private void fileRead(File f, RasterFile info, String problem) {
        fileInfo = info;
        showInstalls();
        if (info == null) {
            fileNote.show(problem == null ? "Die Datei ließ sich nicht lesen" : problem, true);
            refreshPlan();
            return;
        }
        fileNote.show(info.summary() + "  (" + info.getSource() + ")", false);
        updating = true;
        try {
            if (!nameTouched) {
                String base = f.getName();
                int dot = base.lastIndexOf('.');
                nameField.setText(dot > 0 ? base.substring(0, dot) : base);
            }
            if (!sridTouched) {
                int warp = RasterRequest.number(warpField.getText());
                sridField.setText(warp > 0 ? String.valueOf(warp) : info.getEpsg() > 0 ? String.valueOf(info.getEpsg()) : "");
            }
            if (!normalizeTouched) {
                normalize.setSelected(info.importFormat() != null && !info.isPlainTiff() && setup != null
                        && setup.converter() != null);
            }
        } finally {
            updating = false;
        }
        refreshPlan();
    }

    // ------------------------------------------------------------------ Ziel und Katalog

    /**
     * Liest die GeoRaster-Spalten des Schemas neu: für die Zielauswahl und
     * den Katalog. Ohne Verbindung bleibt nur „Neue Tabelle".
     */
    public void reloadTargets() {
        final SqlRunner r = host.runner();
        if (r == null) {
            catalogRows = new ArrayList<String[]>();
            fillTargets();
            return;
        }
        pendingReads++;
        r.query(RasterSql.catalogList(), 2000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                pendingReads--;
                catalogRows = rows;
                fillTargets();
            }

            @Override
            public void failed(OraError error) {
                pendingReads--;
                catalogRows = new ArrayList<String[]>();
                fillTargets();
                pills.setInfo(error.firstLine(), true);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void fillTargets() {
        Object before = targetBox.getSelectedItem();
        String keep = before instanceof TargetItem ? ((TargetItem) before).key() : null;
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        Object pick = null;
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        cols.add(new ResultCursor.Column("TABELLE", "VARCHAR2", Types.VARCHAR));
        cols.add(new ResultCursor.Column("SPALTE", "VARCHAR2", Types.VARCHAR));
        cols.add(new ResultCursor.Column("RASTER", "NUMBER", Types.NUMERIC));
        cols.add(new ResultCursor.Column("RDT", "VARCHAR2", Types.VARCHAR));
        List<Cell[]> cells = new ArrayList<Cell[]>();
        for (String[] row : catalogRows) {
            if (row.length < 2 || row[0] == null || row[1] == null) {
                continue;
            }
            int count = RasterRequest.number(row.length > 2 ? row[2] : "0");
            TargetItem item = new TargetItem(row[0], row[1], count);
            m.addElement(item);
            if (item.key().equals(keep)) {
                pick = item;
            }
            cells.add(new Cell[] {new Cell(row[0], Cell.Kind.TEXT), new Cell(row[1], Cell.Kind.TEXT),
                new Cell(String.valueOf(count), Cell.Kind.NUMBER),
                row.length > 3 && row[3] != null ? new Cell(row[3], Cell.Kind.TEXT) : Cell.NULL});
        }
        m.addElement(NEW_TABLE);
        // eine von Hand benannte neue Tabelle kann inzwischen angelegt sein: dann ist sie jetzt ein Eintrag
        if (pick == null && NEW_TABLE.equals(before)) {
            String typed = RasterTarget.upper(newTable.getText());
            for (int i = 0; i < m.getSize() - 1; i++) {
                if (((TargetItem) m.getElementAt(i)).table.equals(typed)) {
                    pick = m.getElementAt(i);
                    break;
                }
            }
            if (pick == null && !typed.isEmpty()) {
                pick = NEW_TABLE;
            }
        }
        updating = true;
        try {
            targetBox.setModel(m);
            targetBox.setSelectedItem(pick != null ? pick : m.getSize() > 1 ? m.getElementAt(0) : NEW_TABLE);
        } finally {
            updating = false;
        }
        catalogGrid.showResult(ResultCursor.memory(this, cols, cells));
        pills.setInfo(host.runner() == null ? "nicht verbunden" : cells.size() + (cells.size() == 1 ? " Tabelle" : " Tabellen")
                + " mit GeoRaster", false);
        targetPicked();
    }

    private void targetPicked() {
        layoutForm();
        Object o = targetBox.getSelectedItem();
        if (o instanceof TargetItem) {
            target = null;
            refreshPlan();
        } else {
            target = RasterTarget.fresh(newTable.getText());
            refreshPlan();
        }
        probeTarget();
    }

    /** Fragt die Datenbank nach dem gewählten oder eingegebenen Ziel. */
    private void probeTarget() {
        final int gen = ++targetGeneration;
        final Object o = targetBox.getSelectedItem();
        final SqlRunner r = host.runner();
        final boolean item = o instanceof TargetItem;
        final String table = item ? ((TargetItem) o).table : RasterTarget.upper(newTable.getText());
        final String column = item ? ((TargetItem) o).column : "RASTER";
        if (r == null || !RasterTarget.isName(table)) {
            return;
        }
        pendingReads++;
        r.query(RasterSql.targetProbe(table, column), 2000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                pendingReads--;
                if (gen != targetGeneration) {
                    return;
                }
                target = item ? RasterTarget.existing(table, column, rows) : RasterTarget.typed(table, rows);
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

    private void catalogAction(final boolean validate) {
        final SqlRunner r = host.runner();
        int row = catalogGrid.getSelectedRow();
        ResultCursor c = catalogGrid.getResult();
        if (r == null) {
            host.hint("Nicht verbunden");
            return;
        }
        if (c == null || c.getRowCount() == 0) {
            host.hint("Keine Tabelle mit GeoRaster im Schema");
            return;
        }
        if (row < 0) {
            row = 0;
        }
        final String table = c.getRow(row)[0].getText();
        final String column = c.getRow(row)[1].getText();
        r.query(RasterSql.targetProbe(table, column), 2000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                RasterTarget t = RasterTarget.existing(table, column, rows);
                if (t.problem() != null) {
                    host.hint(t.problem());
                    return;
                }
                host.toWorksheet(validate ? "Raster prüfen: " + table : "Raster in " + table,
                        validate ? RasterSql.validate(t) : RasterSql.details(t), true);
            }

            @Override
            public void failed(OraError error) {
                host.hint(error.firstLine());
            }
        });
    }

    private void catalogAsTarget() {
        int row = catalogGrid.getSelectedRow();
        ResultCursor c = catalogGrid.getResult();
        if (c == null || c.getRowCount() == 0) {
            return;
        }
        String key = c.getRow(Math.max(0, row))[0].getText() + "." + c.getRow(Math.max(0, row))[1].getText();
        for (int i = 0; i < targetBox.getItemCount(); i++) {
            Object o = targetBox.getItemAt(i);
            if (o instanceof TargetItem && ((TargetItem) o).key().equals(key)) {
                targetBox.setSelectedIndex(i);
                break;
            }
        }
        pills.select(PILL_IMPORT);
    }

    // ------------------------------------------------------------------ GDAL

    /** Sucht die GDAL-Installationen neu. */
    public void rescan() {
        if (setup == null) {
            showInstalls();
            return;
        }
        gdalNote.show("Suche GDAL …", false);
        pendingReads++;
        setup.scanAsync(() -> {
            pendingReads--;
            showInstalls();
            refreshPlan();
        });
    }

    private void addGdalDir() {
        File dir = FileChoice.directory(host.window(), FileChoice.GDAL, "Ordner mit GDAL wählen");
        if (dir == null || setup == null) {
            return;
        }
        if (!setup.addDir(dir)) {
            host.hint("In " + dir.getName() + " liegt kein gdalinfo");
            return;
        }
        rescan();
    }

    private void showInstalls() {
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (String n : new String[] {"VERSION", "ORDNER", "GEORASTER", "OCI", "GDAL_NEU", "AUFGABE", "HINWEIS"}) {
            cols.add(new ResultCursor.Column(n, "VARCHAR2", Types.VARCHAR));
        }
        List<Cell[]> cells = new ArrayList<Cell[]>();
        List<GdalInstall> installs = setup == null ? new ArrayList<GdalInstall>() : setup.getInstalls();
        GdalInstall conv = setup == null ? null : setup.converter();
        GdalInstall loader = setup == null ? null : setup.loader();
        for (GdalInstall g : installs) {
            String job = (g == conv ? "Auskunft, Vorstufe" : "") + (g == conv && g == loader ? ", " : "")
                    + (g == loader ? "Laden" : "");
            StringBuilder note = new StringBuilder(g.getProblem() == null ? "" : g.getProblem());
            for (String w : g.getWarnings()) {
                note.append(note.length() == 0 ? "" : "; ").append(w);
            }
            cells.add(new Cell[] {text(g.getVersion().isEmpty() ? "?" : g.getVersion()), text(g.getBinDir().getPath()),
                text(g.hasGeoRaster() ? "ja" : "nein"), text(g.hasOci() ? "ja" : "nein"),
                text(g.hasNewCli() ? "ja" : "nein"), text(job), text(note.toString())});
        }
        gdalGrid.showResult(ResultCursor.memory(this, cols, cells));
        StringBuilder note = new StringBuilder();
        if (setup == null || !setup.isScanned()) {
            note.append("Noch nicht gesucht.");
        } else if (installs.isEmpty()) {
            note.append("Kein GDAL gefunden. Der Import über die Sitzung geht für TIFF auch ohne; "
                    + "„Ordner hinzufügen“ nennt dem Programm eine Installation.");
        } else {
            List<String> env = setup.environmentNotes(System.getenv());
            if (!env.isEmpty()) {
                note.append("Systemweit gesetzt: ").append(String.join(", ", env))
                        .append(". Das gilt für alle Installationen zugleich; das Programm setzt diese Variablen je Lauf selbst, "
                                + "passend zur Installation.");
            } else {
                note.append("Jeder Lauf bekommt die Umgebung seiner Installation: Suchpfad, Plugins, Daten, PROJ.");
            }
            if (loader == null) {
                note.append(" Keine Installation kann in GeoRaster schreiben: Es bleibt der Import über die Sitzung.");
            }
        }
        gdalNote.show(note.toString(), false);
    }

    private static Cell text(String s) {
        return s == null || s.isEmpty() ? Cell.NULL : new Cell(s, Cell.Kind.TEXT);
    }

    // ------------------------------------------------------------------ Plan

    /** Die Angaben des Formulars. */
    public RasterRequest request() {
        RasterRequest r = new RasterRequest().route(getRoute()).name(nameField.getText())
                .srid(RasterRequest.number(sridField.getText())).deflate(deflate.isSelected())
                .spatialExtent(extent.isSelected()).normalize(normalize.isSelected())
                .targetEpsg(RasterRequest.number(warpField.getText())).gdalDatabase(gdalDb.getText());
        int b = blockBox.getSelectedIndex();
        r.blockSize(b == 1 ? 256 : b == 2 ? 512 : b == 3 ? 1024 : 0);
        int p = pyramidBox.getSelectedIndex();
        if (p >= 1 && p <= PYRAMIDS.length) {
            r.pyramid(true).resampling(PYRAMIDS[p - 1]);
        }
        return r;
    }

    /** Baut den Plan aus dem Formular neu und zeigt ihn. */
    public void refreshPlan() {
        if (updating) {
            return;
        }
        boolean connected = host.runner() != null;
        Object o = targetBox.getSelectedItem();
        if (target == null && o instanceof TargetItem && fileInfo != null) {
            plan = RasterPlan.build(null, null, request(), setup, connected, host.user());
            preview.setText("");
            hint.show("Lese " + ((TargetItem) o).key() + " …", false);
        } else {
            plan = RasterPlan.build(fileInfo, target, request(), setup, connected, host.user());
            String text = plan.preview();
            if (!text.equals(preview.getText())) {
                preview.setText(text);
                preview.setCaretPosition(0);
            }
            if (plan.getBlocker() != null) {
                hint.show(plan.getBlocker(), fileInfo != null);
            } else if (!plan.getHints().isEmpty()) {
                hint.show(String.join(" ", plan.getHints()), false);
            } else {
                hint.show(getRoute() == RasterRequest.Route.SESSION
                        ? "Die Datei geht als BLOB über die offene Verbindung; SDO_GEOR.importFrom liest sie in der Datenbank."
                        : "GDAL schreibt mit seinem GeoRaster-Treiber über eine eigene Verbindung und schreibt selbst fest.",
                        false);
            }
        }
        updateButtons();
    }

    private void updateButtons() {
        boolean run = busy;
        load.setText(run ? "Abbrechen" : "Laden");
        load.setEnabled(run || plan.isRunnable());
        create.setVisible(!plan.getSetupScript().isEmpty());
        create.setEnabled(!run);
        toSheet.setEnabled(!run && !plan.getSteps().isEmpty());
        fileToMap.setEnabled(!run && fileInfo != null && fileInfo.isGeoreferenced());
        loadedToMap.setEnabled(!run);
        for (java.awt.Component c : new java.awt.Component[] {fileField, browse, route, targetBox, reread, newTable}) {
            c.setEnabled(!run);
        }
    }

    /** Legt die gewählte Datei als Ebene auf die Karte. */
    public void showFileOnMap() {
        if (fileInfo == null) {
            hint.show("Erst eine Datei wählen", true);
            return;
        }
        if (!fileInfo.isGeoreferenced()) {
            hint.show("Die Datei hat keine Georeferenz und kann nicht auf die Karte", true);
            return;
        }
        host.toMap(fileInfo.getFile(), fileInfo);
    }

    private void createTable() {
        if (plan.getSetupScript().isEmpty()) {
            return;
        }
        host.toWorksheet("Rastertabelle anlegen", plan.getSetupScript(), false);
        hint.show("Das Skript steht im Worksheet. Nach dem Ausführen (F5) liest ↻ die Ziele neu.", false);
    }

    private void sendToWorksheet() {
        if (!plan.getSteps().isEmpty()) {
            host.toWorksheet("Raster-Import", plan.worksheetText(), false);
        }
    }

    // ------------------------------------------------------------------ Lauf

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
        final RasterTarget t = target;
        loadedTarget = null;
        loadedId = null;
        loadedToMap.setVisible(false);
        log.append(RunListener.Tone.ECHO, "── " + new SimpleDateFormat("HH:mm:ss").format(new Date()) + "  "
                + fileInfo.getFile().getName() + " → " + t + "  (" + getRoute() + ")");
        busy = true;
        progress.setVisible(true);
        progress.setIndeterminate(true);
        updateButtons();
        RasterImport imp = RasterImport.start(new RasterImport.Host() {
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
        }, setup, fileInfo, t, request(), plan, new RasterImport.Listener() {
            @Override
            public void step(int index, int total, String title) {
                String text = "Schritt " + index + " von " + total + ": " + title;
                log.append(RunListener.Tone.ECHO, text);
                hint.show(text, false);
                host.status("Raster: " + text);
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
            public void finished(RasterImport.Outcome o) {
                if (o.isOk() && o.getId() != null && !o.getId().isEmpty()) {
                    loadedTarget = t;
                    loadedId = o.getId();
                    loadedToMap.setVisible(true);
                }
                importFinished(o);
                updateButtons();
            }
        });
        if (busy) {
            running = imp;
        }
    }

    private void importFinished(RasterImport.Outcome o) {
        busy = false;
        running = null;
        progress.setIndeterminate(false);
        progress.setVisible(false);
        String took = String.format(java.util.Locale.GERMANY, " (%.1f s)", o.getMillis() / 1000.0);
        log.append(o.isOk() && !o.hasWarnings() ? RunListener.Tone.OK : o.isOk() || o.isCancelled() ? RunListener.Tone.WARN
                : RunListener.Tone.ERROR, o.getMessage() + took);
        lastStatus = o.getMessage();
        host.status("Raster: " + o.getMessage());
        host.changed();
        if (o.isOk()) {
            host.hint("Raster geladen" + (o.getId() == null ? "" : ": " + target.getIdColumn() + " = " + o.getId())
                    + (o.hasWarnings() ? ". GDAL hat dabei einen Fehler gemeldet, siehe Verlauf" : ""));
            reloadTargets();
        } else {
            updateButtons();
            hint.show(o.getMessage(), !o.isCancelled());
            if (!o.isCancelled()) {
                pills.select(PILL_LOG);
                showCard(PILL_LOG);
            }
        }
    }

    // ------------------------------------------------------------------ Zugriff (Befehle, Tests)

    /** Die Verbindung hat gewechselt: Ziele und Katalog neu lesen. */
    public void connectionChanged() {
        updating = true;
        if (host.gdalDatabase() != null && (gdalDb.getText().trim().isEmpty() || !isShowing())) {
            gdalDb.setText(host.gdalDatabase());
        }
        updating = false;
        reloadTargets();
    }

    /** Die GDAL-Installationen, mit denen die Ansicht arbeitet. */
    public GdalSetup getSetup() { return setup; }

    public void setSetup(GdalSetup setup) {
        this.setup = setup;
        showInstalls();
        refreshPlan();
    }

    public RasterRequest.Route getRoute() {
        Object o = route.getSelectedItem();
        return o instanceof RasterRequest.Route ? (RasterRequest.Route) o : RasterRequest.Route.SESSION;
    }

    public void setRoute(RasterRequest.Route r) {
        route.setSelectedItem(r);
    }

    /** Wählt das Ziel nach „TABELLE.SPALTE"; {@code null} wählt „Neue Tabelle". */
    public boolean selectTarget(String key) {
        for (int i = 0; i < targetBox.getItemCount(); i++) {
            Object o = targetBox.getItemAt(i);
            if (key == null ? NEW_TABLE.equals(o) : o instanceof TargetItem && ((TargetItem) o).key().equals(key)) {
                targetBox.setSelectedIndex(i);
                return true;
            }
        }
        return false;
    }

    /** {@code true}, solange ein Import läuft. */
    public boolean isBusy() { return busy; }
    /** {@code true}, solange Datei, Ziel oder GDAL noch gelesen werden. */
    public boolean isReading() { return pendingReads > 0 || typing.isRunning(); }
    public RasterPlan getPlan() { return plan; }
    public RasterFile getFileInfo() { return fileInfo; }
    public RasterTarget getTarget() { return target; }
    public String getPreviewText() { return preview.getText(); }
    public String getHintText() { return hint.getText(); }
    public boolean isHintWarning() { return hint.isWarning(); }
    public String getFileNote() { return fileNote.getText(); }
    public String getGdalNote() { return gdalNote.getText(); }
    public String getLogText() { return log.getText(); }
    public String getLastStatus() { return lastStatus; }
    public PillBar getPills() { return pills; }
    public FButton getLoadButton() { return load; }
    public FButton getFileToMapButton() { return fileToMap; }
    public FButton getLoadedToMapButton() { return loadedToMap; }
    public FButton getCreateButton() { return create; }
    public FButton getWorksheetButton() { return toSheet; }
    public FTextfield getNewTableField() { return newTable; }
    public FTextfield getNameField() { return nameField; }
    public FTextfield getSridField() { return sridField; }
    public FTextfield getWarpField() { return warpField; }
    public FTextfield getGdalDbField() { return gdalDb; }
    public FCheckBox getNormalizeBox() { return normalize; }
    public FComboBox getPyramidBox() { return pyramidBox; }
    public FComboBox getTargetBox() { return targetBox; }
    public ResultGrid getCatalogGrid() { return catalogGrid; }
    public ResultGrid getGdalGrid() { return gdalGrid; }
    public FProgressBar getProgressBar() { return progress; }
}
