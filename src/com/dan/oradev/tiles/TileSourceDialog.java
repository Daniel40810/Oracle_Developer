package com.dan.oradev.tiles;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

/**
 * Fragt die Adresse der Kacheln ab: eine Vorlage mit {@code {z}}, {@code {x}}
 * und {@code {y}}. „OpenStreetMap“ stellt den Standard wieder her.
 */
public final class TileSourceDialog {

    private final FDialog dialog;
    private final FTextfield field = new FTextfield();
    private final FLabel message = new FLabel(" ");
    private final FButton ok = new FButton("Übernehmen");
    private final FButton standard = new FButton("OpenStreetMap");
    private final FButton cancel = new FButton("Abbrechen");
    private String result;

    /** Baut den Dialog, ohne ihn zu zeigen (Tests bedienen ihn über die Knöpfe). */
    public TileSourceDialog(Window owner, TileSource current) {
        dialog = new FDialog(owner, "Adresse der Kacheln", true);
        dialog.setLogoType(FIconType.GEO);
        field.setLabelText("Adresse mit {z}, {x} und {y}");
        field.setText(current == null ? TileSource.OSM : current.getTemplate());
        FLabel hint = new FLabel("<html>Standard ist " + TileSource.OSM + ". Ein anderer Anbieter oder ein eigener Kachelserver"
                + " gilt mit seinen eigenen Regeln. Kacheln werden nur für den gezeigten Ausschnitt geholt und im"
                + " Zwischenspeicher gehalten, nicht vorab für ganze Gebiete.</html>");
        hint.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        hint.setForeground(FTheme.getInstance().getTextMuted());
        message.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        message.setForeground(new java.awt.Color(0xE8A33D));

        ok.setVariant(FButtonVariant.PRIMARY);
        standard.setVariant(FButtonVariant.GHOST);
        cancel.setVariant(FButtonVariant.GHOST);
        ok.addActionListener(e -> accept());
        standard.addActionListener(e -> {
            field.setText(TileSource.OSM);
            message.setText(" ");
        });
        cancel.addActionListener(e -> {
            result = null;
            dialog.dispose();
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(standard);
        buttons.add(cancel);
        buttons.add(ok);
        JPanel middle = new JPanel(new GridLayout(2, 1, 0, 6));
        middle.setOpaque(false);
        middle.add(field);
        middle.add(message);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(hint, BorderLayout.NORTH);
        content.add(middle, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(new Dimension(640, 300));
        dialog.getRootPane().setDefaultButton(ok);
        Faerber.faerbe(dialog.getRootPane());
        dialog.setLocationRelativeTo(owner);
    }

    private void accept() {
        String t = field.getText() == null ? "" : field.getText().trim();
        String problem = TileSource.problem(t);
        if (!problem.isEmpty()) {
            message.setText(problem);
            return;
        }
        result = t.isEmpty() ? TileSource.OSM : t;
        dialog.dispose();
    }

    /** Zeigt den Dialog; liefert die neue Quelle oder {@code null} bei Abbruch. */
    public TileSource ask() {
        dialog.setVisible(true);
        return result == null ? null : TileSource.of(result);
    }

    /** Fragt die Adresse ab; {@code null} bei Abbruch. */
    public static TileSource ask(Window owner, TileSource current) {
        return new TileSourceDialog(owner, current).ask();
    }

    // Test-Haken
    public FTextfield getField() { return field; }
    public FButton getOkButton() { return ok; }
    public FButton getStandardButton() { return standard; }
    public FButton getCancelButton() { return cancel; }
    public String getMessage() { return message.getText(); }
    /** Das Ergebnis nach „Übernehmen“: die Adresse, sonst {@code null}. */
    public String getResult() { return result; }
    public FDialog getDialog() { return dialog; }
}
