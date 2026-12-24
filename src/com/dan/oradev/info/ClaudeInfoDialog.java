package com.dan.oradev.info;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.foptionpane.FOptionPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextarea.FScrollPane;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.raster.NoteLabel;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.ReportBuilder;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.File;
import java.util.Collections;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

/**
 * Fragt ab, wie die Claude-Info entstehen soll: Auftrag (Projekt und Ziel),
 * Bodies und Beispielzeilen, Ordner und Dateiname, ob das PDF danach
 * aufgeht. Zeigt die geschätzte Größe in Tokens und passt sie an die Häkchen an.
 */
public final class ClaudeInfoDialog {

    /** Was der Benutzer gewählt hat. */
    public static final class Choice {
        private final String project;
        private final String task;
        private final boolean bodies;
        private final boolean samples;
        private final File dir;
        private final String baseName;
        private final boolean open;
        private final InfoSnapshot.Ref baseline;
        private final boolean changesOnly;

        public Choice(String project, String task, boolean bodies, boolean samples, File dir, String baseName,
                boolean open) {
            this(project, task, bodies, samples, dir, baseName, open, null, false);
        }

        public Choice(String project, String task, boolean bodies, boolean samples, File dir, String baseName,
                boolean open, InfoSnapshot.Ref baseline, boolean changesOnly) {
            this.project = project == null ? "" : project.trim();
            this.task = task == null ? "" : task.trim();
            this.bodies = bodies;
            this.samples = samples;
            this.dir = dir;
            this.baseName = baseName;
            this.open = open;
            this.baseline = baseline;
            this.changesOnly = changesOnly && baseline != null;
        }

        /** Schnappschuss der früheren Claude-Info, mit der verglichen wird; {@code null}: ohne Vergleich. */
        public InfoSnapshot.Ref getBaseline() { return baseline; }
        /** Kurzfassung „Nur Änderungen“. */
        public boolean isChangesOnly() { return changesOnly; }

        public String getProject() { return project; }
        public String getTask() { return task; }
        public boolean isBodies() { return bodies; }
        public boolean isSamples() { return samples; }
        public File getDir() { return dir; }
        public String getBaseName() { return baseName; }
        public boolean isOpen() { return open; }
        public File getPdf() { return new File(dir, baseName + ".pdf"); }
        public File getMarkdown() { return new File(dir, baseName + ".md"); }
    }

    private final FDialog dialog;
    private final InfoReader.Counts counts;
    private final FTextfield projectField = new FTextfield();
    private final JTextArea taskArea = new JTextArea(4, 40);
    private final FCheckBox bodiesBox = new FCheckBox("PL/SQL-Bodies mitnehmen (sonst nur Zeilenzahl)");
    private final FCheckBox samplesBox = new FCheckBox("Beispielzeilen lesen (bis zu " + InfoOptions.SAMPLE_ROWS
            + " je Tabelle, Werte gekürzt)");
    private final FCheckBox openBox = new FCheckBox("PDF danach öffnen");
    /** Einträge: {@link InfoSnapshot.Ref} oder {@link #WITHOUT}. */
    private final FComboBox compareBox = new FComboBox();
    private final FCheckBox changesBox = new FCheckBox("Nur Änderungen (Kurzfassung für ein laufendes Projekt)");
    private final String schema;
    /** Höhe, in der alle Felder Platz haben und „Auftrag / Ziel“ mehrere Zeilen zeigt. */
    private static final int HEIGHT = 794;
    /** Eintrag „ohne Vergleich“. */
    public static final String WITHOUT = "ohne Vergleich";
    /** Eintrag, wenn es keinen früheren Schnappschuss gibt. */
    public static final String NONE = "keine frühere Claude-Info mit Schnappschuss";
    private final FTextfield dirField = new FTextfield();
    private final FTextfield nameField = new FTextfield();
    private final FButton browse = new FButton("…");
    /** Mit vielen Tabellen ist die Zeile breiter als der Dialog: Sie bricht um. */
    private final NoteLabel estimate = new NoteLabel(2).strong();
    private final FLabel message = new FLabel(" ");
    private final FButton create = new FButton("Erstellen");
    private final FButton cancel = new FButton("Abbrechen");
    private boolean confirmOverwrite = true;
    private Choice result;

    /**
     * Baut den Dialog, ohne ihn zu zeigen (Tests bedienen die Felder).
     *
     * @param owner  Fenster
     * @param schema das Schema (für Titel und Hinweis)
     * @param own    ob es das eigene Schema der Anmeldung ist
     * @param counts Umfang für die Schätzung oder {@code null}
     * @param start  Vorgaben
     */
    public ClaudeInfoDialog(Window owner, String schema, boolean own, InfoReader.Counts counts, Choice start) {
        this(owner, schema, own, counts, start, Collections.<InfoSnapshot.Ref>emptyList());
    }

    /**
     * @param refs frühere Claude-Infos dieses Profils und Schemas (neueste zuerst) für „Vergleich mit“
     */
    @SuppressWarnings("unchecked")
    public ClaudeInfoDialog(Window owner, String schema, boolean own, InfoReader.Counts counts, Choice start,
            List<InfoSnapshot.Ref> refs) {
        this.counts = counts;
        this.schema = schema;
        if (refs == null || refs.isEmpty()) {
            compareBox.addItem(NONE);
            compareBox.setEnabled(false);
        } else {
            for (InfoSnapshot.Ref r : refs) {
                compareBox.addItem(r);
            }
            compareBox.addItem(WITHOUT);
            compareBox.setSelectedIndex(0);
        }
        compareBox.setToolTipText("Abschnitt „Seit der Claude-Info vom …“: was seitdem neu, geändert oder entfernt ist");
        dialog = new FDialog(owner, "Claude-Info " + schema, true);
        dialog.setLogoType(FIconType.DATABASE);
        projectField.setLabelText("Projekt (optional), z. B. Haithabu");
        dirField.setLabelText("Ordner – etwa docs/ des neuen NetBeans-Projekts");
        nameField.setLabelText("Dateiname (ohne Endung; es entstehen .pdf und .md)");
        projectField.setText(start.getProject());
        taskArea.setText(start.getTask());
        taskArea.setLineWrap(true);
        taskArea.setWrapStyleWord(true);
        bodiesBox.setSelected(start.isBodies());
        samplesBox.setSelected(start.isSamples());
        openBox.setSelected(start.isOpen());
        dirField.setText(start.getDir() == null ? "" : start.getDir().getPath());
        nameField.setText(start.getBaseName());

        FTheme th = FTheme.getInstance();
        String intro = "Steckbrief von " + schema + " für Claude: Umgebung, Rechte, Tabellen, Beziehungen, Code, Spatial,"
                + " Oracle Text und im Anhang die DDL – mit „Hinweisen für Claude“ vorn. Liest nur"
                + (own ? "." : "; als fremdes Schema nur, was die Anmeldung sehen darf.")
                + " Es entstehen zwei Dateien: das PDF zum Ansehen und eine Markdown-Datei gleichen Inhalts, die Claude"
                + " verlustfrei liest.";
        FLabel hint = new FLabel("<html>" + escape(intro) + "</html>");
        hint.setFont(th.getFont(FFontRole.CAPTION));
        hint.setForeground(th.getTextMuted());
        message.setFont(th.getFont(FFontRole.CAPTION));
        message.setForeground(new Color(0xE8A33D));
        taskArea.setFont(th.getFont(FFontRole.BODY));
        taskArea.setBackground(th.getSurface());
        taskArea.setForeground(th.getText());
        taskArea.setCaretColor(th.getText());
        taskArea.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        create.setVariant(FButtonVariant.PRIMARY);
        cancel.setVariant(FButtonVariant.GHOST);
        browse.setVariant(FButtonVariant.GHOST);
        browse.setToolTipText("Ordner wählen");
        create.addActionListener(e -> accept());
        cancel.addActionListener(e -> {
            result = null;
            dialog.dispose();
        });
        browse.addActionListener(e -> browse());
        // FCheckBox führt den Zustand selbst; ItemListener greift bei Klick und setSelected
        bodiesBox.addItemListener(e -> updateEstimate());
        samplesBox.addItemListener(e -> updateEstimate());
        compareBox.addActionListener(e -> {
            boolean has = compareBox.getSelectedItem() instanceof InfoSnapshot.Ref;
            changesBox.setEnabled(has);
            if (!has && changesBox.isSelected()) {
                changesBox.setSelected(false);
            }
            updateEstimate();
        });
        changesBox.addItemListener(e -> {
            nameField.setText(changesName(nameField.getText(), changesBox.isSelected()));
            updateEstimate();
        });
        changesBox.setEnabled(compareBox.getSelectedItem() instanceof InfoSnapshot.Ref);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 0;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(0, 0, 8, 0);
        form.add(projectField, g);
        g.gridy++;
        g.insets = new Insets(0, 0, 3, 0);
        form.add(label("Auftrag / Ziel des Projekts (optional) – steht oben in der Info"), g);
        g.gridy++;
        g.insets = new Insets(0, 0, 10, 0);
        g.fill = GridBagConstraints.BOTH;
        FScrollPane taskScroll = new FScrollPane(taskArea);
        taskScroll.setPreferredSize(new Dimension(560, 86));
        // Fehlt Höhe, gibt das Layout allen nur ihr Mindestmaß: drei Zeilen bleiben, was übrig ist, bekommt dieses Feld
        taskScroll.setMinimumSize(new Dimension(200, 62));
        g.weighty = 1;
        form.add(taskScroll, g);
        g.weighty = 0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.gridy++;
        g.insets = new Insets(0, 0, 2, 0);
        form.add(bodiesBox, g);
        g.gridy++;
        form.add(samplesBox, g);
        g.gridy++;
        g.insets = new Insets(8, 0, 3, 0);
        form.add(label("Vergleich mit – zeigt, was sich seitdem geändert hat"), g);
        g.gridy++;
        g.insets = new Insets(0, 0, 4, 0);
        form.add(compareBox, g);
        g.gridy++;
        g.insets = new Insets(0, 0, 2, 0);
        form.add(changesBox, g);
        g.gridy++;
        g.insets = new Insets(1, 0, 4, 0);
        form.add(estimate, g);
        JPanel dirRow = new JPanel(new BorderLayout(8, 0));
        dirRow.setOpaque(false);
        dirRow.add(dirField, BorderLayout.CENTER);
        dirRow.add(browse, BorderLayout.EAST);
        g.gridy++;
        g.insets = new Insets(0, 0, 8, 0);
        form.add(dirRow, g);
        g.gridy++;
        form.add(nameField, g);
        g.gridy++;
        g.insets = new Insets(0, 0, 4, 0);
        form.add(openBox, g);
        g.gridy++;
        form.add(message, g);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(create);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(hint, BorderLayout.NORTH);
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(th.getBackground());
        dialog.setPreferredDialogSize(new Dimension(720, Math.min(HEIGHT, usableHeight(owner))));
        dialog.getRootPane().setDefaultButton(create);
        Faerber.faerbe(dialog.getRootPane());
        dialog.setLocationRelativeTo(owner);
        updateEstimate();
    }

    /** So viel Höhe hat der Bildschirm über der Taskleiste. */
    private static int usableHeight(Window owner) {
        GraphicsConfiguration gc = owner != null ? owner.getGraphicsConfiguration()
                : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Insets i = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return gc.getBounds().height - i.top - i.bottom;
    }

    private static JLabel label(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        l.setForeground(FTheme.getInstance().getTextMuted());
        return l;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Schätzung als Text, z. B. „Umfang: ca. 18.400 Tokens · 14 Tabellen, 120 Spalten …“. */
    public static String estimateText(InfoReader.Counts c, boolean bodies, boolean samples) {
        if (c == null) {
            return "Umfang: unbekannt (Zählung nicht möglich)";
        }
        long t = c.estimateTokens(bodies, samples);
        String size = t > 150000 ? " – sehr groß; Bodies und Beispielzeilen besser weglassen"
                : t > 60000 ? " – groß, passt aber ins Projektwissen" : "";
        return "Umfang: ca. " + ReportBuilder.count(t) + " Tokens" + size + " · " + ReportBuilder.count(c.tables)
                + " Tabellen, " + ReportBuilder.count(c.columns) + " Spalten, " + ReportBuilder.count(c.views)
                + " Views, Quelltext " + ReportBuilder.count(c.specLines) + " Zeilen"
                + (c.bodyLines > 0 ? " (+ " + ReportBuilder.count(c.bodyLines) + " in Bodies)" : "");
    }

    private void updateEstimate() {
        estimate.show(changesBox.isSelected() && changesBox.isEnabled()
                ? "Umfang: nur die Änderungen – hängt davon ab, wie viel sich geändert hat"
                : estimateText(counts, bodiesBox.isSelected(), samplesBox.isSelected()), false);
    }

    /**
     * Dateiname zur Kurzfassung: „Claude-Info X 2026-12-14 0930“ ↔ „Claude-Info X Änderungen 2026-12-14 0930“.
     * Ein selbst vergebener Name bleibt.
     */
    String changesName(String name, boolean changes) {
        String prefix = "Claude-Info " + schema + " ";
        String n = name == null ? "" : name;
        if (!n.startsWith(prefix)) {
            return n;
        }
        String rest = n.substring(prefix.length());
        if (changes && !rest.startsWith("Änderungen ")) {
            return prefix + "Änderungen " + rest;
        }
        if (!changes && rest.startsWith("Änderungen ")) {
            return prefix + rest.substring("Änderungen ".length());
        }
        return n;
    }

    /** Fragt bei vorhandenen Dateien, ob sie überschrieben werden sollen (Tests schalten das ab). */
    public void setConfirmOverwrite(boolean confirm) {
        this.confirmOverwrite = confirm;
    }

    private void browse() {
        FFileChooser fc = new FFileChooser(dialog);
        fc.setMode(FFileChooserMode.SELECT_DIRECTORY);
        File current = new File(dirField.getText() == null ? "" : dirField.getText().trim());
        if (current.isDirectory()) {
            fc.setCurrentDirectory(current);
        }
        File f = fc.showDialog();
        if (f != null) {
            dirField.setText((f.isDirectory() ? f : f.getParentFile()).getPath());
            message.setText(" ");
        }
    }

    private void accept() {
        String d = dirField.getText() == null ? "" : dirField.getText().trim();
        File dir = new File(d);
        if (d.isEmpty() || !dir.isAbsolute()) {
            message.setText("Bitte einen Ordner mit ganzem Pfad angeben (Knopf „…“).");
            return;
        }
        if (!dir.isDirectory()) {
            message.setText("Den Ordner gibt es nicht: " + dir.getPath());
            return;
        }
        String raw = nameField.getText() == null ? "" : nameField.getText().trim();
        for (String ext : new String[] {".pdf", ".md"}) {
            if (raw.toLowerCase(java.util.Locale.ROOT).endsWith(ext)) {
                raw = raw.substring(0, raw.length() - ext.length());
            }
        }
        if (raw.isEmpty()) {
            message.setText("Bitte einen Dateinamen angeben.");
            return;
        }
        String name = ExportDialog.safeName(raw);
        Object cmp = compareBox.getSelectedItem();
        InfoSnapshot.Ref ref = cmp instanceof InfoSnapshot.Ref ? (InfoSnapshot.Ref) cmp : null;
        Choice c = new Choice(projectField.getText(), taskArea.getText(), bodiesBox.isSelected(), samplesBox.isSelected(),
                dir, name, openBox.isSelected(), ref, ref != null && changesBox.isSelected());
        if (confirmOverwrite && (c.getPdf().exists() || c.getMarkdown().exists())
                && FOptionPane.showConfirmDialog(dialog, "„" + name + "“ (.pdf/.md) gibt es schon. Überschreiben?",
                "Claude-Info", FOptionPane.YES_NO_OPTION) != FOptionPane.YES_OPTION) {
            return;
        }
        result = c;
        dialog.dispose();
    }

    /** Zeigt den Dialog; liefert die Wahl oder {@code null} bei Abbruch. */
    public Choice ask() {
        dialog.setVisible(true);
        return result;
    }

    // Test-Haken
    public FTextfield getProjectField() { return projectField; }
    public JTextArea getTaskArea() { return taskArea; }
    public FCheckBox getBodiesBox() { return bodiesBox; }
    public FCheckBox getSamplesBox() { return samplesBox; }
    public FCheckBox getOpenBox() { return openBox; }
    public FComboBox getCompareBox() { return compareBox; }
    public FCheckBox getChangesBox() { return changesBox; }
    public FTextfield getDirField() { return dirField; }
    public FTextfield getNameField() { return nameField; }
    public FButton getCreateButton() { return create; }
    public FButton getCancelButton() { return cancel; }
    public String getEstimate() { return estimate.getText(); }
    /** Ob die Zeile „Umfang“ ganz zu lesen ist. */
    public boolean isEstimateWhole() { return estimate.fits(); }
    public String getMessage() { return message.getText(); }
    public Choice getResult() { return result; }
    public FDialog getDialog() { return dialog; }
}
