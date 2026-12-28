package com.dan.oradev.user;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ficons.FIconType;
import com.dan.foptionpane.FOptionPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextarea.FScrollPane;
import com.dan.ftextfield.FPasswordfield;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.info.GrantScript;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/**
 * Der Dialog „Passwort ändern“: wer ändert (der Benutzer selbst mit dem bisherigen Passwort oder ein DBA), das neue
 * Passwort, das Blatt mit den Zugangsdaten. Danach läuft ein {@link PasswordChange}.
 */
public final class PasswordView extends WorkPanel {

    private static final long serialVersionUID = 1L;

    private final transient ConnectionProfile login;
    private final transient List<ConnectionProfile> connections = new ArrayList<ConnectionProfile>();
    /** Die Einträge von {@link #actorBox}: Profile; das erste kann der Benutzer selbst sein. */
    private final transient List<ConnectionProfile> actors = new ArrayList<ConnectionProfile>();
    private final String user;

    private final CardLayout cards = new CardLayout();
    private final JPanel body = clear(cards);
    private final FComboBox actorBox = new FComboBox();
    private final JLabel actorHint = small(" ");
    private final FTextfield password = field("Neues Passwort");
    private final FButton generate = new FButton("Neu erzeugen");
    private final Check unlock = new Check("Konto dabei entsperren");
    private final Check pdfBox = new Check("Neues PDF schreiben und ältere mit „(alt)“ kennzeichnen");
    private final FolderBox folderBox;
    private final Check protectBox = new Check("PDF mit einem Kennwort schützen");
    private final FPasswordfield pdfPassword = new FPasswordfield();
    private final TaskList tasks = new TaskList();
    private final JLabel outcome = new JLabel(" ");
    private final FButton openPdf = new FButton("PDF öffnen");
    private final FButton copyPassword = new FButton("Passwort kopieren");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Passwort ändern");

    private transient PasswordChange change;
    private transient ConnectionProfile checked;
    private boolean finished;

    /**
     * @param target Benutzer und Datenbank; ein gespeichertes Profil oder nur Host, Dienst und Benutzer
     * @param locked ist das Konto gesperrt? Dann ist „entsperren“ vorbelegt
     */
    public PasswordView(ConnectionManager manager, UserWizard.Host host, ConnectionProfile target, boolean locked) {
        super(manager, host);
        this.login = target.copy();
        login.setRole(ConnectionRole.DEFAULT);
        this.user = target.getUser().trim().toUpperCase(Locale.ROOT);
        ConnectionProfile self = null;
        List<ConnectionProfile> all = host.profiles();
        for (ConnectionProfile p : all) {
            if (GrantScript.sameTarget(p, target) && p.getRole() == ConnectionRole.DEFAULT && user.equalsIgnoreCase(p.getUser().trim())) {
                connections.add(p);
                self = self == null || p.getId().equals(target.getId()) ? p : self;
            }
        }
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        if (self != null) {
            actors.add(self);
            m.addElement(user + " selbst, mit dem bisherigen Passwort");
        }
        for (ConnectionProfile p : all) {
            if (p.isDba() && GrantScript.sameTarget(p, target)) {
                actors.add(p);
                m.addElement("DBA  ·  " + label(p));
            }
        }
        actorBox.setModel(m);
        // ein gesperrtes Konto kann sich nicht selbst helfen
        int dba = self == null ? 0 : actors.size() > 1 ? 1 : 0;
        if (!actors.isEmpty()) {
            actorBox.setSelectedIndex(locked ? dba : 0);
        }
        this.folderBox = new FolderBox(this);
        build(locked);
        password.setText(new String(PasswordMaker.create()));
        actorChosen();
        afterStep();
    }

    /** Darf dieser Dialog das Passwort des Profils ändern? Konten von Oracle nicht. */
    public static boolean isFor(ConnectionProfile p) {
        return p != null && !p.isDba() && p.getRole() == ConnectionRole.DEFAULT;
    }

    /** Zeigt den Dialog; {@code true}, wenn das Passwort geändert ist. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, ConnectionProfile target, boolean locked) {
        PasswordView v = new PasswordView(manager, host, target, locked);
        v.showDialog(owner, "Passwort ändern", FIconType.DATABASE, new Dimension(820, 700));
        boolean done = v.change != null && v.change.isChanged();
        if (done) {
            host.usersChanged();
        }
        return done;
    }

    private boolean isSelf() {
        int i = actorBox.getSelectedIndex();
        return i == 0 && !actors.isEmpty() && !actors.get(0).isDba();
    }

    private void actorChosen() {
        unlock.setEnabled(!actors.isEmpty() && !isSelf());
        if (isSelf()) {
            unlock.setSelected(false);
        }
        actorHint.setText(actors.isEmpty() ? "Es gibt weder eine Verbindung als " + user + " noch eine als DBA auf dieser Datenbank."
                : isSelf() ? "Geht, solange das bisherige Passwort noch gilt. Ist es abgelaufen oder vergessen, den DBA nehmen."
                : "Der DBA braucht das bisherige Passwort nicht.");
        actorHint.setForeground(actors.isEmpty() ? WARN : FTheme.getInstance().getTextMuted());
    }

    // ------------------------------------------------------------------ Ablauf

    /** „Passwort ändern“, „Nochmal versuchen“ oder „Fertig“. */
    public void next() {
        if (busy) {
            return;
        }
        if (finished) {
            close.run();
        } else if (change != null) {
            go();
        } else {
            start();
        }
    }

    private void start() {
        final int i = actorBox.getSelectedIndex();
        if (i < 0 || i >= actors.size()) {
            say(actorHint.getText(), ERR);
            return;
        }
        String problem = PasswordMaker.problem(password.getText().toCharArray(), user);
        if (problem != null) {
            say(problem, ERR);
            return;
        }
        if (pdfBox.isSelected() && protectBox.isSelected() && pdfPassword.getPassword().length < 6) {
            say("Das Kennwort für das PDF braucht mindestens 6 Zeichen.", ERR);
            return;
        }
        folderBox.check(() -> {
            if (pdfBox.isSelected() && folderBox.isVisibleToGit()) {
                say("Git nähme das PDF mit. Erst den Ordner in .gitignore eintragen oder einen anderen wählen.", ERR);
                return;
            }
            connect(actors.get(i), pw -> prepare(pw));
        });
    }

    /** Das bisherige Passwort dieser Sitzung, solange der Benutzer selbst angemeldet ist. */
    private transient char[] own;

    private void prepare(char[] pw) {
        if (pw != null) {
            wipeOwn();
            own = isSelf() ? pw.clone() : null;
        }
        PasswordChange.Order o = new PasswordChange.Order();
        o.login = login;
        o.password = password.getText().toCharArray();
        o.old = isSelf() ? own.clone() : null;
        o.unlock = unlock.isSelected();
        o.connections.addAll(connections);
        o.pdf = pdfBox.isSelected();
        o.pdfPassword = o.pdf && protectBox.isSelected() ? pdfPassword.getPassword() : null;
        change = new PasswordChange(o, folderBox.getFolder(), host, System.currentTimeMillis());
        cards.show(body, "lauf");
        go();
    }

    @Override
    protected String loginFailed(String error) {
        return error.contains("ORA-28001") ? "Das bisherige Passwort ist abgelaufen. Bitte oben den DBA wählen."
                : error.contains("ORA-28000") ? "Das Konto ist gesperrt. Bitte oben den DBA wählen."
                : isSelf() && error.contains("ORA-01017") ? "Das gemerkte Passwort stimmt nicht mehr. Bitte oben den DBA wählen."
                : super.loginFailed(error);
    }

    private void go() {
        final PasswordChange c = change;
        showTasks();
        work("Ändere das Passwort von " + user + " …", con -> c.run(con, () -> SwingUtilities.invokeLater(this::showTasks)), done -> {
            finished = done;
            showTasks();
            if (done) {
                host.status("Passwort von " + user + " geändert" + (c.getPdf() == null ? "" : " · " + c.getPdf().getName()));
            }
        }, text -> text);
    }

    /** Zurück zur Eingabe; geht, solange in der Datenbank noch das alte Passwort gilt. */
    public void back() {
        if (busy || change == null || change.isChanged()) {
            return;
        }
        change = null;
        cards.show(body, "form");
        say(" ", null);
        afterStep();
    }

    private void skipFailed() {
        if (!busy && change != null && change.failed() != null && change.failed().isSkippable()) {
            change.skip();
            go();
        }
    }

    private void showTasks() {
        if (change == null) {
            return;
        }
        tasks.show(change);
        StepRun.Task bad = change.failed();
        if (finished) {
            outcome.setText(change.getPdf() != null ? "Das neue Passwort steht in „" + change.getPdf().getName() + "“."
                    : "Es gibt kein PDF – das Passwort jetzt notieren: " + new String(change.getOrder().password));
            outcome.setForeground(change.getPdf() != null ? OK : WARN);
        } else if (bad != null) {
            outcome.setText(change.isChanged() ? "Angehalten. In der Datenbank gilt schon das neue Passwort." : "Angehalten. Es gilt noch das alte Passwort.");
            outcome.setForeground(WARN);
        } else {
            outcome.setText(" ");
        }
        afterStep();
    }

    @Override
    protected void afterStep() {
        if (next == null || folderBox == null) {
            return;
        }
        StepRun.Task bad = change == null ? null : change.failed();
        boolean changed = change != null && change.isChanged();
        next.setText(finished ? "Fertig" : bad != null ? "Nochmal versuchen" : "Passwort ändern");
        next.setEnabled(!busy && !actors.isEmpty() && (change == null || finished || bad != null));
        back.setVisible(change != null && !changed && !finished);
        back.setEnabled(!busy);
        cancel.setVisible(!finished);
        cancel.setText(changed ? "Schließen" : "Abbrechen");
        skip.setVisible(bad != null && bad.isSkippable());
        skip.setEnabled(!busy);
        openPdf.setVisible(finished && change.getPdf() != null);
        copyPassword.setVisible(changed);
        if (!folderBox.isKnown() && !busy && !closed && checked != login) {
            // einmal beim Öffnen: Wie steht es um den Ordner?
            checked = login;
            SwingUtilities.invokeLater(() -> folderBox.check(null));
        }
    }

    @Override
    protected boolean mayClose() {
        if (busy) {
            say("Bitte warten, bis der laufende Schritt fertig ist.", WARN);
            return false;
        }
        return finished || closed || change == null || !change.isChanged() || FOptionPane.showConfirmDialog(this, "In der Datenbank gilt schon das neue Passwort,"
                + " aber es ist noch nicht überall eingetragen.\nTrotzdem schließen? „Passwort kopieren“ legt es vorher in die Zwischenablage.",
                "Passwort ändern", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    private void wipeOwn() {
        if (own != null) {
            Arrays.fill(own, '\0');
            own = null;
        }
    }

    @Override
    protected void wipe() {
        wipeOwn();
        if (change != null) {
            Arrays.fill(change.getOrder().password, '\0');
            if (change.getOrder().old != null) {
                Arrays.fill(change.getOrder().old, '\0');
            }
        }
        password.setText("");
        pdfPassword.setText("");
    }

    // ------------------------------------------------------------------ Aufbau

    private void build(boolean locked) {
        generate.setVariant(FButtonVariant.GHOST);
        password.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 15));
        pdfPassword.setLabelText("Kennwort zum Öffnen des PDFs");
        pdfPassword.setEnabled(false);
        unlock.setSelected(locked);
        pdfBox.setSelected(true);

        StringBuilder where = new StringBuilder(user).append(" in ").append(login.getService()).append(" auf ").append(login.getHost());
        List<ConnectionProfile> stored = new ArrayList<ConnectionProfile>();
        List<ConnectionProfile> asks = new ArrayList<ConnectionProfile>();
        for (ConnectionProfile p : connections) {
            (p.isSavePassword() ? stored : asks).add(p);
        }
        String effect = connections.isEmpty() ? "Im Programm gibt es keine Verbindung mit diesem Benutzer."
                : (stored.isEmpty() ? "" : "Im Windows-Tresor zieht mit: " + names(stored) + ". ")
                + (asks.isEmpty() ? "" : names(asks) + (asks.size() == 1 ? " fragt" : " fragen") + " beim nächsten Verbinden nach dem neuen Passwort.");
        JPanel form = new Page().head(where.toString()).add(small(effect), 0, 0)
                .head("Wer ändert es?").add(actorBox, 0, 4).add(actorHint, 0, 4).add(unlock, 0, 0)
                .head("Neues Passwort").add(pair(password, generate), 0, 4)
                .add(small("Andere Programme, die sich als " + user + " anmelden, brauchen es danach auch: Fehlversuche mit dem alten sperren das Konto."), 0, 0)
                .head("PDF mit den Zugangsdaten").add(pdfBox, 0, 6).add(folderBox, 0, 6).add(protectBox, 0, 6).add(pdfPassword, 0, 0).done();

        JPanel run = clear(new BorderLayout(0, 10));
        run.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        FScrollPane scroll = new FScrollPane(tasks);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        run.add(text("Neues Passwort für " + user, true), BorderLayout.NORTH);
        run.add(scroll, BorderLayout.CENTER);
        JPanel south = clear(new BorderLayout(0, 8));
        outcome.setFont(FTheme.getInstance().getFont(FFontRole.BODY).deriveFont(Font.BOLD));
        south.add(outcome, BorderLayout.NORTH);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        openPdf.setVariant(FButtonVariant.PRIMARY);
        copyPassword.setVariant(FButtonVariant.GHOST);
        skip.setVariant(FButtonVariant.GHOST);
        actions.add(openPdf);
        actions.add(copyPassword);
        actions.add(skip);
        south.add(actions, BorderLayout.CENTER);
        run.add(south, BorderLayout.SOUTH);

        body.add(form, "form");
        body.add(run, "lauf");
        add(body, BorderLayout.CENTER);

        JPanel foot = clear(new BorderLayout(12, 0));
        foot.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        foot.add(message, BorderLayout.CENTER);
        JPanel right = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        cancel.setVariant(FButtonVariant.GHOST);
        back.setVariant(FButtonVariant.GHOST);
        next.setVariant(FButtonVariant.PRIMARY);
        right.add(cancel);
        right.add(back);
        right.add(next);
        foot.add(right, BorderLayout.EAST);
        add(foot, BorderLayout.SOUTH);

        actorBox.addActionListener(e -> actorChosen());
        generate.addActionListener(e -> password.setText(new String(PasswordMaker.create())));
        password.addActionListener(e -> next());
        pdfBox.addActionListener(e -> updatePdf());
        protectBox.addActionListener(e -> updatePdf());
        next.addActionListener(e -> next());
        back.addActionListener(e -> back());
        cancel.addActionListener(e -> close.run());
        skip.addActionListener(e -> skipFailed());
        openPdf.addActionListener(e -> host.openFile(change.getPdf()));
        copyPassword.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(new String(change.getOrder().password)), null);
            say("Das Passwort liegt in der Zwischenablage.", null);
        });
    }

    private void updatePdf() {
        boolean on = pdfBox.isSelected();
        folderBox.setVisible(on);
        protectBox.setEnabled(on);
        pdfPassword.setEnabled(on && protectBox.isSelected());
        revalidate();
    }

    // ------------------------------------------------------------------ Test-Haken

    public boolean isFinished() { return finished; }
    public PasswordChange getChange() { return change; }
    public FComboBox getActorBox() { return actorBox; }
    public String getActorHint() { return actorHint.getText(); }
    public FTextfield getPasswordField() { return password; }
    public FCheckBox getUnlockBox() { return unlock; }
    public FCheckBox getPdfBox() { return pdfBox; }
    public String getOutcome() { return outcome.getText(); }
    public FButton getNextButton() { return next; }
    public FButton getBackButton() { return back; }
    public FButton getSkipButton() { return skip; }
}
