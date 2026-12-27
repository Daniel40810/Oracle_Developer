package com.dan.oradev.user;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.store.AppPaths;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

/** Der Ordner für die Zugangsdaten in einem Dialog: Pfad, was Git damit täte, Eintrag in {@code .gitignore}, anderer Ordner. */
final class FolderBox extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient WorkPanel owner;
    private transient AccessFolder folder;
    private transient AccessFolder.State kind;
    private final JLabel path = new JLabel(" ");
    private final JLabel state = WorkPanel.small(" ");
    private final FButton choose = new FButton("Anderer Ordner …");
    final FButton ignore = new FButton("In .gitignore eintragen");

    FolderBox(WorkPanel owner) {
        super(new BorderLayout(0, 2));
        setOpaque(false);
        this.owner = owner;
        this.folder = standard(owner.host);
        path.setForeground(FTheme.getInstance().getText());
        path.setFont(FTheme.getInstance().getFont(FFontRole.BODY));
        choose.setVariant(FButtonVariant.GHOST);
        ignore.setVariant(FButtonVariant.PRIMARY);
        ignore.setVisible(false);
        JPanel buttons = WorkPanel.clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(ignore);
        buttons.add(choose);
        add(WorkPanel.pair(path, buttons), BorderLayout.CENTER);
        add(state, BorderLayout.SOUTH);
        choose.addActionListener(e -> {
            File f = owner.host.chooseFolder(this, folder.getDir());
            if (f != null) {
                folder = new AccessFolder(f);
                owner.host.putSetting(UserWizard.FOLDER, folder.getDir().getPath());
                check(null);
            }
        });
        ignore.addActionListener(e -> {
            try {
                folder.addRule();
                check(null);
            } catch (IOException ex) {
                owner.say(ConnectionManager.describeError(ex), WorkPanel.ERR);
            }
        });
        show(null);
    }

    /** Der gemerkte Ordner, sonst {@code zugangsdaten} im Projekt, sonst im Datenordner des Programms. */
    static AccessFolder standard(UserWizard.Host host) {
        String saved = host.setting(UserWizard.FOLDER, "");
        File project = AccessFolder.findProject();
        return new AccessFolder(!saved.isEmpty() ? new File(saved) : project != null ? new File(project, AccessFolder.NAME)
                : new File(AppPaths.dataDir(), AccessFolder.NAME));
    }

    AccessFolder getFolder() { return folder; }
    boolean isKnown() { return kind != null; }
    /** Nähme Git den Inhalt mit? Dann schreibt dort nichts. */
    boolean isVisibleToGit() { return kind == AccessFolder.State.VISIBLE; }
    String getStateText() { return state.getText(); }

    /** Fragt im Hintergrund, ob Git den Ordner ausblendet (das kann einen Aufruf von Git kosten). */
    void check(final Runnable then) {
        final AccessFolder f = folder;
        owner.begin("Prüfe den Ordner …");
        new SwingWorker<AccessFolder.State, Void>() {
            @Override
            protected AccessFolder.State doInBackground() {
                return f.state();
            }

            @Override
            protected void done() {
                AccessFolder.State s;
                try {
                    s = get();
                } catch (Exception ex) {
                    s = AccessFolder.State.VISIBLE;
                }
                show(s);
                owner.end();
                owner.say(" ", null);
                if (then != null) {
                    then.run();
                }
            }
        }.execute();
    }

    private void show(AccessFolder.State s) {
        kind = s;
        path.setText(folder.getDir().getPath());
        path.setToolTipText(folder.getDir().getPath());
        ignore.setVisible(s == AccessFolder.State.VISIBLE);
        state.setText(s == null ? " " : s == AccessFolder.State.IGNORED ? "✓ Git blendet den Ordner aus; das Passwort kommt nicht ins Repository"
                : s == AccessFolder.State.NO_GIT ? "✓ Der Ordner liegt in keinem Git-Repository"
                : "Git nähme den Inhalt mit – so wird dort nichts geschrieben");
        state.setForeground(s == AccessFolder.State.VISIBLE ? WorkPanel.WARN : WorkPanel.OK);
    }
}
