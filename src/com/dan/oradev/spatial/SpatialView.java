package com.dan.oradev.spatial;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.geo.Geometry;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Werkzeugkasten für Spatial: oben das Werkzeug und seine Angaben,
 * darunter das erzeugte SQL. Nichts läuft verdeckt: Das SQL geht ins
 * Worksheet, Abfragen auf Wunsch gleich mit Ausführung und Karte.
 */
public final class SpatialView extends JPanel {

    /** Was der Werkzeugkasten vom Hauptfenster braucht. */
    public interface Host {
        /** Die Ebenen der Karte als Quellen, oberste zuerst. */
        List<SpatialSource> sources();

        /** Die auf der Karte gewählte Geometrie oder {@code null}. */
        Geometry selectedGeometry();

        /** Mitte des Kartenausschnitts als Punkt im System der Karte oder {@code null}. */
        Geometry mapCenter();

        /** Sichtbarer Ausschnitt als minX, minY, maxX, maxY in Datenkoordinaten oder {@code null}. */
        double[] mapWindow();

        /** SRID der Karte (0, wenn keins). */
        int mapSrid();

        /**
         * Übergibt das SQL an ein neues Worksheet.
         *
         * @param run {@code true}: gleich ausführen und ein Ergebnis mit Geometrie auf die Karte legen
         */
        void toWorksheet(String title, String sql, boolean run);
    }

    private static final long serialVersionUID = 1L;
    private static final String MANUAL = "Tabelle eingeben …";
    private static final String REF_SELECTED = "Gewählte Geometrie der Karte";
    private static final String REF_CENTER = "Mitte des Kartenausschnitts";

    private final transient Host host;
    private final FComboBox tools = new FComboBox(SpatialTool.values());
    private final FComboBox source = new FComboBox();
    private final FTextfield table = field("Tabelle oder View");
    private final FTextfield column = field("Geometriespalte");
    private final FTextfield distance = field("Abstand");
    private final FTextfield count = field("Anzahl");
    private final FTextfield srid = field("Ziel-SRID");
    private final FTextfield tolerance = field("Toleranz");
    private final FComboBox reference = new FComboBox(new Object[] {REF_SELECTED, REF_CENTER});
    private final FCheckBox useIndex = new FCheckBox("Spatial-Index nutzen");
    private final SqlEditor preview = new SqlEditor();
    private final WrapLabel hint = new WrapLabel();
    private final FButton toSheet = new FButton("Ins Worksheet");
    private final FButton run = new FButton("Ausführen");
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JPanel right = new JPanel(new BorderLayout());
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private transient List<SpatialSource> sources = new ArrayList<SpatialSource>();
    private transient SpatialSql.Result result = new SpatialSql.Result(null, "");
    private boolean updating;
    private boolean toleranceTouched;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public SpatialView(Host host) {
        super(new BorderLayout());
        this.host = host;
        tools.setSelectedIndex(0);
        tools.addActionListener(e -> {
            layoutForm();
            refresh();
        });

        DocumentListener typing = new DocumentListener() {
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
                if (!updating) {
                    if (e.getDocument() == tolerance.getDocument()) {
                        toleranceTouched = true;
                    }
                    if (e.getDocument() == table.getDocument() || e.getDocument() == column.getDocument()) {
                        source.setSelectedItem(MANUAL);
                    }
                    refresh();
                }
            }
        };
        for (FTextfield f : new FTextfield[] {table, column, distance, count, srid, tolerance}) {
            f.getDocument().addDocumentListener(typing);
        }
        updating = true;
        tolerance.setText("0.05");
        count.setText("5");
        updating = false;
        source.addActionListener(e -> {
            if (!updating) {
                sourcePicked();
            }
        });
        reference.addActionListener(e -> {
            if (!updating) {
                refresh();
            }
        });
        useIndex.addActionListener(e -> refresh());
        useIndex.setOpaque(false);

        preview.setEditable(false);
        toSheet.setVariant(FButtonVariant.GHOST);
        toSheet.addActionListener(e -> send(false));
        run.addActionListener(e -> send(true));
        buttons.setOpaque(false);
        buttons.add(toSheet);
        buttons.add(run);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        south.add(hint, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);
        right.add(preview, BorderLayout.CENTER);
        right.add(south, BorderLayout.SOUTH);

        // Schmal und hoch gebaut: der Werkzeugkasten steht links, neben Worksheet und Karte
        form.setBorder(BorderFactory.createEmptyBorder(6, 6, 2, 6));
        add(form, BorderLayout.NORTH);
        add(right, BorderLayout.CENTER);
        reloadSources();
        layoutForm();
        applyTheme();
        refresh();
    }

    private static FTextfield field(String label) {
        FTextfield f = new FTextfield();
        f.setLabelText(label);
        return f;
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
        setBackground(OraLook.bg());
        form.setBackground(OraLook.surface());
        right.setBackground(OraLook.surface());
        useIndex.setTextColor(OraLook.text());
        showHint();
        repaint();
    }

    // ------------------------------------------------------------------ Formular

    /** Zeigt nur die Felder, die das gewählte Werkzeug braucht. */
    private void layoutForm() {
        SpatialTool t = getTool();
        form.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        form.add(tools, c);
        c.gridy++;
        form.add(source, c);
        c.gridy++;
        form.add(table, c);
        c.gridy++;
        form.add(column, c);
        List<JComponent> extra = new ArrayList<JComponent>();
        if (t.needs(SpatialTool.Need.DISTANCE)) {
            extra.add(distance);
        }
        if (t.needs(SpatialTool.Need.COUNT)) {
            extra.add(count);
        }
        if (t.needs(SpatialTool.Need.SRID)) {
            extra.add(srid);
        }
        if (t.needs(SpatialTool.Need.TOLERANCE)) {
            extra.add(tolerance);
        }
        // kurze Zahlenfelder paarweise nebeneinander
        for (int i = 0; i < extra.size(); i++) {
            boolean alone = i == extra.size() - 1 && i % 2 == 0;
            c.gridx = i % 2;
            c.gridwidth = alone ? 2 : 1;
            if (i % 2 == 0) {
                c.gridy++;
            }
            form.add(extra.get(i), c);
        }
        c.gridx = 0;
        c.gridwidth = 2;
        if (t.needs(SpatialTool.Need.REFERENCE)) {
            c.gridy++;
            form.add(reference, c);
        }
        if (t.needs(SpatialTool.Need.INDEX_OPTION)) {
            c.gridy++;
            form.add(useIndex, c);
        }
        run.setVisible(!t.isScript());
        form.revalidate();
        form.repaint();
    }

    /** Liest die Kartenebenen neu als Quellen ein; die Auswahl bleibt, wenn es sie noch gibt. */
    @SuppressWarnings("unchecked")
    public void reloadSources() {
        Object before = source.getSelectedItem();
        String keep = before instanceof SpatialSource ? ((SpatialSource) before).getLabel() : null;
        sources = new ArrayList<SpatialSource>(host.sources());
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        Object pick = null;
        for (SpatialSource s : sources) {
            m.addElement(s);
            if (s.getLabel().equals(keep)) {
                pick = s;
            }
        }
        m.addElement(MANUAL);
        // Steht noch nichts von Hand im Formular, wird die oberste Ebene zur Quelle
        boolean untouched = !(before instanceof SpatialSource) && table.getText().trim().isEmpty()
                && column.getText().trim().isEmpty();
        boolean first = pick == null && untouched && !sources.isEmpty();
        updating = true;
        try {
            source.setModel(m);
            if (pick != null) {
                source.setSelectedItem(pick);
            } else if (first) {
                source.setSelectedIndex(0);
            } else {
                source.setSelectedItem(MANUAL);
            }
        } finally {
            updating = false;
        }
        if (first) {
            sourcePicked();
        } else {
            refresh();
        }
    }

    private void sourcePicked() {
        Object o = source.getSelectedItem();
        updating = true;
        try {
            if (o instanceof SpatialSource) {
                SpatialSource s = (SpatialSource) o;
                table.setText(s.isTable() ? s.getTable() : "");
                column.setText(s.getColumn());
                if (!toleranceTouched) {
                    tolerance.setText(s.isGeodetic() || !s.isSpaceKnown() ? "0.05" : "0.005");
                }
            }
        } finally {
            updating = false;
        }
        refresh();
    }

    // ------------------------------------------------------------------ Zugriff (Befehle, Tests)

    public SpatialTool getTool() {
        Object t = tools.getSelectedItem();
        return t instanceof SpatialTool ? (SpatialTool) t : SpatialTool.EXTENT;
    }

    public void setTool(SpatialTool tool) {
        tools.setSelectedItem(tool);
    }

    /** Wählt eine Kartenebene als Quelle; {@code false}, wenn es sie nicht gibt. */
    public boolean setSource(String label) {
        reloadSources();
        for (SpatialSource s : sources) {
            if (s.getLabel().equals(label)) {
                source.setSelectedItem(s);
                return true;
            }
        }
        return false;
    }

    /** Trägt eine Tabelle von Hand ein. */
    public void setTable(String tableName, String columnName) {
        source.setSelectedItem(MANUAL);
        table.setText(tableName);
        column.setText(columnName);
    }

    public void setDistance(String text) { distance.setText(text); }
    public void setCount(String text) { count.setText(text); }
    public void setTargetSrid(String text) { srid.setText(text); }
    public void setTolerance(String text) { tolerance.setText(text); }
    public String getTolerance() { return tolerance.getText(); }
    public String getTableText() { return table.getText(); }
    public String getColumnText() { return column.getText(); }

    public void setUseIndex(boolean b) {
        useIndex.setSelected(b);
        refresh();
    }

    public void setReferenceCenter(boolean center) {
        reference.setSelectedItem(center ? REF_CENTER : REF_SELECTED);
    }

    /** Die Karte wurde verschoben oder gezoomt: Werkzeuge, die den Ausschnitt verwenden, ziehen nach. */
    public void viewChanged() {
        SpatialTool t = getTool();
        boolean usesView = t.needs(SpatialTool.Need.WINDOW)
                || t.needs(SpatialTool.Need.REFERENCE) && REF_CENTER.equals(reference.getSelectedItem());
        if (usesView && isShowing()) {
            refresh();
        }
    }

    /** Das erzeugte SQL oder ein leerer Text, solange Angaben fehlen. */
    public String getSql() {
        return result.isOk() ? result.getSql() : "";
    }

    /** Was noch fehlt, oder {@code null}. */
    public String getProblem() {
        return result.getProblem();
    }

    public boolean isRunVisible() { return run.isVisible(); }
    public boolean isRunEnabled() { return run.isEnabled(); }

    /** Welche Felder das Formular gerade zeigt (für Tests). */
    public boolean shows(String label) {
        for (Component c : form.getComponents()) {
            if (c == distance && "Abstand".equals(label) || c == count && "Anzahl".equals(label)
                    || c == srid && "Ziel-SRID".equals(label) || c == tolerance && "Toleranz".equals(label)
                    || c == reference && "Bezug".equals(label) || c == useIndex && "Index".equals(label)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ SQL

    private SpatialSource currentSource() {
        Object o = source.getSelectedItem();
        if (o instanceof SpatialSource) {
            SpatialSource s = (SpatialSource) o;
            // Das Formular ist maßgeblich: wer Tabelle oder Spalte ändert, arbeitet von Hand weiter
            return s;
        }
        return SpatialSource.table(table.getText(), column.getText());
    }

    /** Baut das SQL aus dem Formular neu und zeigt es. */
    public void refresh() {
        if (updating) {
            return;
        }
        SpatialTool t = getTool();
        SpatialRequest r = new SpatialRequest().source(currentSource()).tolerance(tolerance.getText())
                .distance(distance.getText()).count(count.getText()).targetSrid(srid.getText())
                .useIndex(useIndex.isSelected());
        if (t.needs(SpatialTool.Need.REFERENCE)) {
            r.reference(REF_CENTER.equals(reference.getSelectedItem()) ? host.mapCenter() : host.selectedGeometry());
        }
        if (t.needs(SpatialTool.Need.WINDOW)) {
            r.window(host.mapWindow(), host.mapSrid());
        }
        result = SpatialSql.build(t, r);
        String text = result.isOk() ? result.getSql() : "";
        if (!text.equals(preview.getText())) {
            preview.setText(text);
            preview.setCaretPosition(0);
        }
        toSheet.setEnabled(result.isOk());
        run.setEnabled(result.isOk());
        showHint();
    }

    private void showHint() {
        SpatialTool t = getTool();
        if (result.isOk()) {
            hint.show(t.getHint() + (t.isScript() ? " Es ändert die Datenbank und wird nie von selbst ausgeführt." : ""),
                    false);
        } else {
            hint.show(result.getProblem() == null ? "" : result.getProblem(), true);
        }
    }

    /** Übergibt das SQL ans Worksheet; mit {@code run} wird es gleich ausgeführt. */
    public boolean send(boolean execute) {
        refresh();
        if (!result.isOk()) {
            return false;
        }
        host.toWorksheet(getTool().getTitle(), result.getSql(), execute && !getTool().isScript());
        return true;
    }

    // ------------------------------------------------------------------ Hinweiszeile

    /** Hinweis oder Grund unter der Vorschau; bricht am Wort um, weil der Kasten schmal ist. */
    private static final class WrapLabel extends JComponent {
        private static final long serialVersionUID = 1L;
        private static final int LINES = 3;
        private String text = "";
        private boolean warning;

        void show(String t, boolean warn) {
            text = t == null ? "" : t;
            warning = warn;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(OraLook.font(FFontRole.CAPTION));
            return new Dimension(100, LINES * (fm.getHeight() + 1) + 8);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                Font f = OraLook.font(FFontRole.CAPTION);
                g2.setFont(f);
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(warning ? OraLook.warn() : OraLook.muted());
                int avail = Math.max(40, getWidth() - 20);
                List<String> lines = new ArrayList<String>();
                StringBuilder line = new StringBuilder();
                for (String word : text.split(" ")) {
                    String next = line.length() == 0 ? word : line + " " + word;
                    if (line.length() > 0 && fm.stringWidth(next) > avail && lines.size() < LINES - 1) {
                        lines.add(line.toString());
                        line = new StringBuilder(word);
                    } else {
                        line = new StringBuilder(next);
                    }
                }
                String last = line.toString();
                while (last.length() > 2 && fm.stringWidth(last) > avail) {
                    last = last.substring(0, last.length() - 2) + "…";
                }
                lines.add(last);
                int y = 4 + fm.getAscent();
                for (String l : lines) {
                    g2.drawString(l, 10, y);
                    y += fm.getHeight() + 1;
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
