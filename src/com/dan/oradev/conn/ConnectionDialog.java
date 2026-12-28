package com.dan.oradev.conn;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Arrays;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

/** Dialog zum Anlegen und Bearbeiten eines Verbindungsprofils, mit Verbindungstest. */
public final class ConnectionDialog {

    /** Ergebnis des Dialogs. */
    public static final class Result {
        private final ConnectionProfile profile;
        private final char[] password;

        Result(ConnectionProfile profile, char[] password) {
            this.profile = profile;
            this.password = password;
        }

        public ConnectionProfile getProfile() { return profile; }

        /** Neu eingegebenes Passwort oder {@code null}, wenn das Feld leer blieb. */
        public char[] getPassword() { return password; }
    }

    private static final Color OK = new Color(0x4CC38A);
    private static final Color ERR = new Color(0xE5566B);

    private final FDialog dialog;
    private final ConnectionForm form = new ConnectionForm();
    private final FButton testButton = new FButton("Testen");
    private final ProfileStore store;
    private final ConnectionManager manager;
    private Result result;

    public ConnectionDialog(Window owner, String title, ConnectionProfile profile,
                            ProfileStore store, ConnectionManager manager) {
        this.store = store;
        this.manager = manager;
        dialog = new FDialog(owner, title, true);
        dialog.setLogoType(FIconType.DATABASE);
        form.setProfile(profile);

        FButton save = new FButton("Speichern");
        save.setVariant(FButtonVariant.PRIMARY);
        FButton cancel = new FButton("Abbrechen");
        cancel.setVariant(FButtonVariant.GHOST);
        testButton.setVariant(FButtonVariant.GHOST);

        testButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                runTest();
            }
        });
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                trySave();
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
        buttons.add(testButton);
        buttons.add(cancel);
        buttons.add(save);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 18, 16, 18));
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(new Dimension(580, 560));
        dialog.getRootPane().setDefaultButton(save);
        Faerber.faerbe(dialog.getRootPane());
    }

    /** Zeigt den Dialog modal; {@code null} bei Abbruch. */
    public Result showDialog() {
        dialog.setLocationRelativeTo(dialog.getOwner());
        dialog.setVisible(true);
        return result;
    }

    public FDialog getDialog() {
        return dialog;
    }

    public ConnectionForm getForm() {
        return form;
    }

    private void trySave() {
        try {
            ConnectionProfile p = form.collect();
            if (store != null && store.isNameTaken(p.getName(), p.getId())) {
                form.setStatus("Name bereits vergeben: " + p.getName(), ERR);
                return;
            }
            result = new Result(p, form.getPassword());
            dialog.dispose();
        } catch (IllegalArgumentException ex) {
            form.setStatus(ex.getMessage(), ERR);
        }
    }

    private void runTest() {
        final ConnectionProfile p;
        try {
            p = form.collect();
        } catch (IllegalArgumentException ex) {
            form.setStatus(ex.getMessage(), ERR);
            return;
        }
        final char[] pw = form.getPassword();
        if (pw == null) {
            form.setStatus("Zum Testen bitte das Passwort eingeben", ERR);
            return;
        }
        testButton.setEnabled(false);
        form.setStatus("Teste Verbindung …", null);
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                try {
                    return manager.test(p, pw);
                } finally {
                    Arrays.fill(pw, '\0');
                }
            }

            @Override
            protected void done() {
                testButton.setEnabled(true);
                try {
                    form.setStatus("Verbindung steht: " + get(), OK);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    form.setStatus(ConnectionManager.describeError(cause), ERR);
                }
            }
        }.execute();
    }
}
