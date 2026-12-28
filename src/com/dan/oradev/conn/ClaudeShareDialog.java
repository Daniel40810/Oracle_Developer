package com.dan.oradev.conn;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JTextArea;

/**
 * „Für Claude freigeben …“: vier Häkchen für eine Verbindung, keines vorbelegt. Unter jedem steht, was Claude damit zu sehen bekommt
 * und was dabei den Rechner verlässt.
 */
public final class ClaudeShareDialog {

    private static final int WIDTH = 640;
    private static final Color WARN = new Color(0xE8A33D);
    /** Der Lese-Benutzer aus {@code db/oradev_mon}; er darf alle Tabellen lesen. */
    private static final String MONITOR = "ORADEV_MON";

    private final FDialog dialog;
    private final Map<ClaudeShare, FCheckBox> boxes = new EnumMap<ClaudeShare, FCheckBox>(ClaudeShare.class);
    private final JTextArea message;
    private final FButton save = new FButton("Speichern");
    private final FButton cancel = new FButton("Abbrechen");
    private final String problem;
    private final boolean monitor;
    private final boolean released;
    private Set<ClaudeShare> result;

    public ClaudeShareDialog(Window owner, ConnectionProfile p, Set<ClaudeShare> now) {
        dialog = new FDialog(owner, "Für Claude freigeben: " + p.getName(), true);
        dialog.setLogoType(FIconType.DATABASE);
        FTheme th = FTheme.getInstance();
        String blocked = ClaudeShares.blocked(p);
        problem = blocked != null ? blocked : p.isSavePassword() ? null
                : "Dafür muss das Passwort gemerkt sein, denn Claude kann nicht danach fragen: Verbindung bearbeiten, „Passwort merken“.";
        released = !now.isEmpty();
        monitor = MONITOR.equalsIgnoreCase(p.getUser().trim());

        JPanel list = new JPanel(new GridBagLayout());
        list.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 2, 14, 0);
        list.add(prose("Claude Desktop liest dann über den MCP-Server, was hier angekreuzt ist: alles, was diese Anmeldung sehen darf, auch in "
                + "anderen Schemata. Ändern und ausführen kann es nichts. Was Claude liest, verlässt diesen Rechner und steht danach im Chat.", th.getFont(FFontRole.BODY), th.getText(), WIDTH - 40), c);
        for (ClaudeShare s : ClaudeShare.values()) {
            FCheckBox box = new FCheckBox(s.getLabel()) {
                private static final long serialVersionUID = 1L;

                @Override
                public Dimension getPreferredSize() {
                    // unter Windows sind die geglätteten Zeichen breiter als vermessen
                    Dimension d = super.getPreferredSize();
                    return new Dimension(d.width + 8 + d.width / 16, d.height);
                }
            };
            box.setSelected(problem == null && now.contains(s));
            box.addActionListener(e -> changed());
            boxes.put(s, box);
            c.gridy++;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(0, 0, 2, 0);
            list.add(box, c);
            c.gridy++;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, 32, 12, 0);
            list.add(prose(s.getExplanation(), th.getFont(FFontRole.CAPTION), th.getTextMuted(), WIDTH - 74), c);
        }
        c.gridy++;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        JPanel filler = new JPanel();
        filler.setOpaque(false);
        list.add(filler, c);

        // zwei Zeilen hoch, damit der Dialog nicht springt
        message = prose("X\nX", th.getFont(FFontRole.CAPTION), WARN, WIDTH - 40);
        save.setVariant(FButtonVariant.PRIMARY);
        cancel.setVariant(FButtonVariant.GHOST);
        save.addActionListener(e -> {
            result = selected();
            dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(save);
        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.add(message, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        content.add(list, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(th.getBackground());
        dialog.setPreferredDialogSize(new Dimension(WIDTH, 556));
        dialog.getRootPane().setDefaultButton(save);
        Faerber.faerbe(dialog.getRootPane());
        changed();
    }

    /** Mehrzeiliger Text in fester Breite; ein Label bräche ihn erst um, wenn seine Höhe schon feststeht. */
    private static JTextArea prose(String text, java.awt.Font font, Color color, int width) {
        JTextArea a = new JTextArea(text);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(font);
        a.setForeground(color);
        a.setSize(new Dimension(width, Short.MAX_VALUE));
        a.setPreferredSize(new Dimension(width, a.getPreferredSize().height));
        return a;
    }

    private void changed() {
        boolean structure = boxes.get(ClaudeShare.STRUCTURE).isSelected();
        FCheckBox samples = boxes.get(ClaudeShare.SAMPLES);
        for (FCheckBox b : boxes.values()) {
            b.setEnabled(problem == null);
        }
        if (!structure) {
            samples.setSelected(false);
            samples.setEnabled(false);
        }
        message.setText(problem != null ? problem : monitor && structure
                ? MONITOR + " darf alle Tabellen lesen; hier genügt „Cockpit“. Für ein Projekt das Profil des Schemas freigeben." : "");
        // zurücknehmen geht immer
        save.setEnabled(problem == null || released);
    }

    private Set<ClaudeShare> selected() {
        Set<ClaudeShare> out = EnumSet.noneOf(ClaudeShare.class);
        for (Map.Entry<ClaudeShare, FCheckBox> e : boxes.entrySet()) {
            if (e.getValue().isSelected()) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    /** Zeigt den Dialog; {@code null} bei Abbruch, sonst die Häkchen (leer: Freigabe zurückgenommen). */
    public Set<ClaudeShare> ask() {
        dialog.setLocationRelativeTo(dialog.getOwner());
        dialog.setVisible(true);
        return result;
    }

    // Test-Haken
    public FCheckBox getBox(ClaudeShare s) { return boxes.get(s); }
    public FButton getSaveButton() { return save; }
    public String getMessage() { return message.getText(); }
    public Set<ClaudeShare> getResult() { return result; }
    public FDialog getDialog() { return dialog; }

    /** Wie ein Klick auf ein Häkchen (Tests). */
    public void set(ClaudeShare s, boolean on) {
        boxes.get(s).setSelected(on);
        changed();
    }
}
