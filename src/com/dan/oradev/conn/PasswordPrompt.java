package com.dan.oradev.conn;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.ftextfield.FPasswordfield;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

/** Fragt das Passwort für ein Profil ab, wenn keines gemerkt ist. */
public final class PasswordPrompt {

    private PasswordPrompt() { }

    /** @return das Passwort oder {@code null} bei Abbruch */
    public static char[] ask(Window owner, ConnectionProfile profile) {
        final FDialog dialog = new FDialog(owner, "Passwort", true);
        dialog.setLogoType(FIconType.DATABASE);
        final FPasswordfield field = new FPasswordfield();
        field.setLabelText("Passwort für " + profile.shortLabel());
        final char[][] out = new char[1][];

        FLabel hint = new FLabel(profile.getName() + "  ·  " + profile.getHost() + ":" + profile.getPort());
        hint.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        hint.setForeground(FTheme.getInstance().getTextMuted());

        FButton ok = new FButton("Verbinden");
        ok.setVariant(FButtonVariant.PRIMARY);
        FButton cancel = new FButton("Abbrechen");
        cancel.setVariant(FButtonVariant.GHOST);
        ok.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                char[] pw = field.getPassword();
                if (pw != null && pw.length > 0) {
                    out[0] = pw;
                    dialog.dispose();
                }
            }
        });
        cancel.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose();
            }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(ok);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        content.add(hint, BorderLayout.NORTH);
        content.add(field, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(new Dimension(440, 230));
        dialog.getRootPane().setDefaultButton(ok);
        Faerber.faerbe(dialog.getRootPane());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return out[0];
    }
}
