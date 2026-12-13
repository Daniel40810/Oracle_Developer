package com.dan.oradev.info;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextarea.FScrollPane;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

/**
 * Fragt ab, welche Rechte ins GRANT-Skript kommen: je Gruppe die Rechte mit Häkchen und Zustand, Fehlendes
 * vorbelegt, Vorhandenes grau. Dazu der auskommentierte Block „Optional zurücknehmen“.
 */
public final class GrantDialog {

    /** Was gewählt wurde. */
    public static final class Choice {
        private final List<GrantScript.Item> items;
        private final boolean revoke;

        public Choice(List<GrantScript.Item> items, boolean revoke) {
            this.items = items;
            this.revoke = revoke;
        }

        public List<GrantScript.Item> getItems() { return items; }
        public boolean isRevoke() { return revoke; }
    }

    private final FDialog dialog;
    private final Map<GrantScript.Item, FCheckBox> boxes = new LinkedHashMap<GrantScript.Item, FCheckBox>();
    private final FCheckBox revokeBox = new FCheckBox("Block „Optional zurücknehmen“ anhängen (auskommentiert)");
    private final FLabel message = new FLabel(" ");
    private final FButton create = new FButton("Ins Worksheet");
    private final FButton cancel = new FButton("Abbrechen");
    private final boolean revokeAvailable;
    private Choice result;

    /**
     * @param owner     Fenster
     * @param g         die Rechte zur Wahl
     * @param worksheet Verbindung des Worksheets für den Hinweis, z. B. „SYSTEM“; {@code null}: ohne Verbindung
     */
    public GrantDialog(Window owner, GrantScript g, String worksheet) {
        dialog = new FDialog(owner, "GRANT-Skript " + g.getGrantee(), true);
        dialog.setLogoType(FIconType.DATABASE);
        FTheme th = FTheme.getInstance();
        String intro = "Rechte für " + g.getGrantee() + ". Fehlendes ist vorbelegt; Vorhandenes steht grau da. Vergeben"
                + " wird direkt an den Benutzer, damit die Rechte auch in Packages und Prozeduren gelten. Das Skript kommt"
                + " in ein Worksheet " + (worksheet == null ? "ohne Verbindung (als DBA verbinden, z. B. SYSTEM)"
                : "mit der Verbindung " + worksheet) + " und läuft erst, wenn du es ausführst."
                + (g.isRightsKnown() ? "" : " Die Systemrechte von " + g.getGrantee() + " sind nicht lesbar – nichts"
                + " vorbelegt.");
        FLabel hint = new FLabel("<html>" + escape(intro) + "</html>");
        hint.setFont(th.getFont(FFontRole.CAPTION));
        hint.setForeground(th.getTextMuted());
        message.setFont(th.getFont(FFontRole.CAPTION));
        message.setForeground(new Color(0xE8A33D));

        JPanel list = new JPanel(new GridBagLayout());
        list.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        GrantScript.Group current = null;
        for (GrantScript.Item it : g.getItems()) {
            if (it.getGroup() != current) {
                current = it.getGroup();
                FLabel head = new FLabel(current.label());
                head.setFont(th.getFont(FFontRole.BODY).deriveFont(java.awt.Font.BOLD));
                head.setForeground(th.getText());
                c.gridx = 0;
                c.gridwidth = 2;
                c.weightx = 1;
                c.fill = GridBagConstraints.HORIZONTAL;
                c.insets = new Insets(c.gridy == 0 ? 0 : 10, 0, 4, 0);
                list.add(head, c);
                c.gridy++;
                c.gridwidth = 1;
            }
            FCheckBox box = new FCheckBox(it.getLabel());
            box.setSelected(it.isPreselected());
            box.setEnabled(!it.isPresent());
            boxes.put(it, box);
            FLabel status = new FLabel(it.getStatus());
            status.setFont(th.getFont(FFontRole.CAPTION));
            status.setForeground(it.isPresent() ? th.getTextMuted() : it.getStatus().startsWith("fehlt")
                    ? new Color(0xE8A33D) : th.getText());
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(0, 8, 2, 16);
            list.add(box, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, 0, 2, 0);
            list.add(status, c);
            c.gridy++;
        }
        revokeAvailable = g.hasRevokeBlock();
        if (revokeAvailable) {
            List<String> what = new ArrayList<String>(g.getPowerfulDirect());
            what.addAll(g.getPowerfulViaRole());
            FLabel head = new FLabel("Weitreichende Rechte");
            head.setFont(th.getFont(FFontRole.BODY).deriveFont(java.awt.Font.BOLD));
            head.setForeground(th.getText());
            c.gridx = 0;
            c.gridwidth = 2;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(10, 0, 4, 0);
            list.add(head, c);
            c.gridy++;
            c.insets = new Insets(0, 8, 2, 0);
            revokeBox.setSelected(true);
            list.add(revokeBox, c);
            c.gridy++;
            List<String> parts = new ArrayList<String>();
            if (!what.isEmpty()) {
                parts.add(InfoComposer.limit(what, 10));
            }
            if (!g.getSystemQuota().isEmpty()) {
                parts.add("Quota auf " + String.join(", ", g.getSystemQuota()));
            }
            FLabel detail = new FLabel("<html>" + escape(String.join("; ", parts)) + "</html>");
            detail.setFont(th.getFont(FFontRole.CAPTION));
            detail.setForeground(th.getTextMuted());
            c.insets = new Insets(0, 34, 2, 0);
            list.add(detail, c);
            c.gridy++;
        }
        c.gridx = 0;
        c.gridwidth = 2;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        JPanel filler = new JPanel();
        filler.setOpaque(false);
        list.add(filler, c);

        FScrollPane scroll = new FScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setPreferredSize(new Dimension(620, 380));

        create.setVariant(FButtonVariant.PRIMARY);
        cancel.setVariant(FButtonVariant.GHOST);
        create.addActionListener(e -> accept());
        cancel.addActionListener(e -> {
            result = null;
            dialog.dispose();
        });
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.setOpaque(false);
        south.add(message, BorderLayout.NORTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(create);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(hint, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(th.getBackground());
        dialog.setPreferredDialogSize(new Dimension(700, 580));
        dialog.getRootPane().setDefaultButton(create);
        Faerber.faerbe(dialog.getRootPane());
        dialog.setLocationRelativeTo(owner);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void accept() {
        List<GrantScript.Item> chosen = new ArrayList<GrantScript.Item>();
        for (Map.Entry<GrantScript.Item, FCheckBox> e : boxes.entrySet()) {
            if (e.getValue().isSelected() && !e.getKey().isPresent()) {
                chosen.add(e.getKey());
            }
        }
        boolean revoke = revokeAvailable && revokeBox.isSelected();
        if (chosen.isEmpty() && !revoke) {
            message.setText("Nichts gewählt – bitte mindestens ein Recht ankreuzen.");
            return;
        }
        result = new Choice(chosen, revoke);
        dialog.dispose();
    }

    /** Zeigt den Dialog; liefert die Wahl oder {@code null} bei Abbruch. */
    public Choice ask() {
        dialog.setVisible(true);
        return result;
    }

    // Test-Haken
    public Map<GrantScript.Item, FCheckBox> getBoxes() { return boxes; }
    public FCheckBox getRevokeBox() { return revokeBox; }
    public FButton getCreateButton() { return create; }
    public FButton getCancelButton() { return cancel; }
    public String getMessage() { return message.getText(); }
    public Choice getResult() { return result; }
    public FDialog getDialog() { return dialog; }
}
