package com.dan.oradev.report;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ffilechooser.FFileFilter;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.foptionpane.FOptionPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.FileChoice;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Fragt ab, wie ein Bericht entstehen soll: Titel, Format (PDF, HTML oder Excel),
 * Umfang, Seitenformat, Zieldatei und ob er danach geöffnet wird.
 */
public final class ExportDialog {

    /** Ausgabeformat. */
    public enum Format {
        PDF("PDF", "pdf", "PDF-Dokument"),
        HTML("HTML", "html", "HTML-Seite"),
        XLSX("Excel", "xlsx", "Excel-Arbeitsmappe");

        private final String label;
        private final String extension;
        private final String description;

        Format(String label, String extension, String description) {
            this.label = label;
            this.extension = extension;
            this.description = description;
        }

        public String getExtension() { return extension; }
        public String getDescription() { return description; }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Was der Benutzer gewählt hat. */
    public static final class Choice {
        private final String title;
        private final Format format;
        private final int scope;
        private final PdfReport.Orientation orientation;
        private final File file;
        private final boolean open;

        public Choice(String title, Format format, int scope, PdfReport.Orientation orientation, File file, boolean open) {
            this.title = title;
            this.format = format;
            this.scope = scope;
            this.orientation = orientation;
            this.file = file;
            this.open = open;
        }

        public String getTitle() { return title; }
        public Format getFormat() { return format; }
        /** Index des gewählten Umfangs. */
        public int getScope() { return scope; }
        public PdfReport.Orientation getOrientation() { return orientation; }
        public File getFile() { return file; }
        public boolean isOpen() { return open; }
    }

    private final FDialog dialog;
    private final FTextfield titleField = new FTextfield();
    private final FComboBox formatBox;
    private final FComboBox scopeBox;
    private final FComboBox orientationBox = new FComboBox(PdfReport.Orientation.values());
    private final FTextfield fileField = new FTextfield();
    private final FButton browse = new FButton("…");
    private final FCheckBox openBox = new FCheckBox("Nach dem Export öffnen");
    private final FLabel message = new FLabel(" ");
    private final FButton export = new FButton("Exportieren");
    private final FButton cancel = new FButton("Abbrechen");
    private final JLabel orientationLabel = label("Seitenformat");
    private boolean confirmOverwrite = true;
    private Choice result;

    /**
     * Baut den Dialog, ohne ihn zu zeigen (Tests bedienen ihn über die Felder und Knöpfe).
     *
     * @param owner   Fenster
     * @param heading Titel des Dialogs, z. B. „Ausgabe exportieren“
     * @param intro   Hinweis oben
     * @param scopes  Umfänge zur Wahl
     * @param start   Vorgaben (Titel, Format, Umfang, Seitenformat, Datei, Öffnen)
     */
    public ExportDialog(Window owner, String heading, String intro, String[] scopes, Choice start) {
        this(owner, heading, intro, scopes, start, Format.values());
    }

    /**
     * Wie oben, mit einer Auswahl der Formate (ein Worksheet gibt es nur als PDF und HTML).
     *
     * @param formats die angebotenen Formate; eine Vorgabe außerhalb davon wird zum ersten
     */
    public ExportDialog(Window owner, String heading, String intro, String[] scopes, Choice start, Format[] formats) {
        Format[] offered = formats == null || formats.length == 0 ? Format.values() : formats.clone();
        formatBox = new FComboBox(offered);
        boolean known = false;
        for (Format f : offered) {
            known |= f == start.getFormat();
        }
        if (!known) {
            File sf = start.getFile();
            start = new Choice(start.getTitle(), offered[0], start.getScope(), start.getOrientation(),
                    sf == null ? null : new File(withExtension(sf.getPath(), offered[0])), start.isOpen());
        }
        dialog = new FDialog(owner, heading, true);
        dialog.setLogoType(FIconType.SAVE);
        scopeBox = new FComboBox(scopes);
        titleField.setLabelText("Titel des Berichts");
        fileField.setLabelText("Datei");
        titleField.setText(start.getTitle());
        formatBox.setSelectedItem(start.getFormat());
        scopeBox.setSelectedIndex(Math.max(0, Math.min(scopes.length - 1, start.getScope())));
        orientationBox.setSelectedItem(start.getOrientation());
        fileField.setText(start.getFile() == null ? "" : start.getFile().getPath());
        openBox.setSelected(start.isOpen());

        FLabel hint = new FLabel("<html>" + escape(intro) + "</html>");
        hint.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        hint.setForeground(FTheme.getInstance().getTextMuted());
        message.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        message.setForeground(new Color(0xE8A33D));

        export.setVariant(FButtonVariant.PRIMARY);
        cancel.setVariant(FButtonVariant.GHOST);
        browse.setVariant(FButtonVariant.GHOST);
        browse.setToolTipText("Ordner und Dateinamen wählen");
        export.addActionListener(e -> accept());
        cancel.addActionListener(e -> {
            result = null;
            dialog.dispose();
        });
        browse.addActionListener(e -> browse());
        formatBox.addActionListener(e -> formatChanged());
        scopeBox.setEnabled(scopes.length > 1);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 0;
        g.gridwidth = 4;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 10, 0);
        form.add(titleField, g);

        g.gridy = 1;
        g.gridwidth = 1;
        g.weightx = 0;
        g.fill = GridBagConstraints.NONE;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(0, 0, 10, 8);
        form.add(label("Format"), g);
        g.gridx = 1;
        g.weightx = 0.3;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 10, 18);
        form.add(formatBox, g);
        g.gridx = 2;
        g.weightx = 0;
        g.fill = GridBagConstraints.NONE;
        g.insets = new Insets(0, 0, 10, 8);
        form.add(label("Umfang"), g);
        g.gridx = 3;
        g.weightx = 0.7;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 10, 0);
        form.add(scopeBox, g);

        g.gridy = 2;
        g.gridx = 0;
        g.weightx = 0;
        g.fill = GridBagConstraints.NONE;
        g.insets = new Insets(0, 0, 10, 8);
        form.add(orientationLabel, g);
        g.gridx = 1;
        g.weightx = 0.3;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 10, 18);
        form.add(orientationBox, g);
        g.gridx = 2;
        g.gridwidth = 2;
        g.weightx = 0.7;
        g.fill = GridBagConstraints.NONE;
        g.insets = new Insets(0, 0, 10, 0);
        form.add(openBox, g);

        JPanel fileRow = new JPanel(new BorderLayout(8, 0));
        fileRow.setOpaque(false);
        fileRow.add(fileField, BorderLayout.CENTER);
        fileRow.add(browse, BorderLayout.EAST);
        g.gridy = 3;
        g.gridx = 0;
        g.gridwidth = 4;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(0, 0, 6, 0);
        form.add(fileRow, g);
        g.gridy = 4;
        form.add(message, g);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(export);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 14));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(hint, BorderLayout.NORTH);
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(new Dimension(720, 400));
        dialog.getRootPane().setDefaultButton(export);
        Faerber.faerbe(dialog.getRootPane());
        dialog.setLocationRelativeTo(owner);
        syncOrientation();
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

    /** Fragt bei vorhandener Datei, ob sie überschrieben werden soll (Tests schalten das ab). */
    public void setConfirmOverwrite(boolean confirm) {
        this.confirmOverwrite = confirm;
    }

    private Format format() {
        Object o = formatBox.getSelectedItem();
        return o instanceof Format ? (Format) o : Format.PDF;
    }

    private void formatChanged() {
        String t = fileField.getText() == null ? "" : fileField.getText().trim();
        if (!t.isEmpty()) {
            fileField.setText(withExtension(t, format()));
        }
        syncOrientation();
    }

    private void syncOrientation() {
        boolean pdf = format() == Format.PDF;
        orientationBox.setEnabled(pdf);
        orientationLabel.setEnabled(pdf);
    }

    /** Ersetzt die Endung .pdf/.html/.htm/.xlsx bzw. hängt die passende an. */
    public static String withExtension(String path, Format f) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : new String[] {".pdf", ".html", ".htm", ".xlsx"}) {
            if (lower.endsWith(ext)) {
                return path.substring(0, path.length() - ext.length()) + "." + f.getExtension();
            }
        }
        return path + "." + f.getExtension();
    }

    /** Macht aus einem Titel einen Dateinamen (ohne die Zeichen, die Windows verbietet). */
    public static String safeName(String title) {
        String t = title == null ? "" : title.trim();
        t = t.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_").replaceAll("\\s+", " ").trim();
        if (t.endsWith(".")) {
            t = t.substring(0, t.length() - 1);
        }
        return t.isEmpty() ? "Bericht" : t;
    }

    private void browse() {
        File current = currentFile();
        FFileChooser fc = FileChoice.dialog(dialog, FFileChooserMode.SAVE_FILE, "Bericht speichern unter",
                current != null && current.getParentFile() != null && current.getParentFile().isDirectory()
                        ? current.getParentFile() : null,
                new FFileFilter(format().getDescription(), format().getExtension()));
        fc.setConfirmOverwrite(false); // hier entsteht nur der Pfad; gefragt wird beim Exportieren
        fc.setFileName(current != null ? current.getName()
                : safeName(titleField.getText()) + "." + format().getExtension());
        File f = FileChoice.show(fc);
        if (f != null) {
            fileField.setText(withExtension(f.getPath(), format()));
            message.setText(" ");
        }
    }

    private File currentFile() {
        String t = fileField.getText() == null ? "" : fileField.getText().trim();
        return t.isEmpty() ? null : new File(t);
    }

    private void accept() {
        String title = titleField.getText() == null ? "" : titleField.getText().trim();
        if (title.isEmpty()) {
            message.setText("Bitte einen Titel angeben.");
            return;
        }
        File f = currentFile();
        if (f == null) {
            message.setText("Bitte eine Datei angeben (Knopf „…“).");
            return;
        }
        f = new File(withExtension(f.getPath(), format()));
        if (!f.isAbsolute()) {
            message.setText("Bitte den ganzen Pfad angeben, z. B. über den Knopf „…“.");
            return;
        }
        File dir = f.getParentFile();
        if (dir == null || !dir.isDirectory()) {
            message.setText("Den Ordner gibt es nicht: " + (dir == null ? "" : dir.getPath()));
            return;
        }
        if (f.isDirectory()) {
            message.setText("Das ist ein Ordner, keine Datei.");
            return;
        }
        if (confirmOverwrite && f.exists() && FOptionPane.showConfirmDialog(dialog, "„" + f.getName()
                + "“ gibt es schon. Überschreiben?", "Exportieren", FOptionPane.YES_NO_OPTION) != FOptionPane.YES_OPTION) {
            return;
        }
        Object o = orientationBox.getSelectedItem();
        result = new Choice(title, format(), scopeBox.getSelectedIndex(),
                o instanceof PdfReport.Orientation ? (PdfReport.Orientation) o : PdfReport.Orientation.AUTO, f,
                openBox.isSelected());
        dialog.dispose();
    }

    /** Zeigt den Dialog; liefert die Wahl oder {@code null} bei Abbruch. */
    public Choice ask() {
        dialog.setVisible(true);
        return result;
    }

    // Test-Haken
    public FTextfield getTitleField() { return titleField; }
    public FComboBox getFormatBox() { return formatBox; }
    public FComboBox getScopeBox() { return scopeBox; }
    public FComboBox getOrientationBox() { return orientationBox; }
    public FTextfield getFileField() { return fileField; }
    public FCheckBox getOpenBox() { return openBox; }
    public FButton getExportButton() { return export; }
    public FButton getCancelButton() { return cancel; }
    public String getMessage() { return message.getText(); }
    /** Die Wahl nach „Exportieren“, sonst {@code null}. */
    public Choice getResult() { return result; }
    public FDialog getDialog() { return dialog; }
}
