package com.dan.oradev.user;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextarea.FScrollPane;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Dialog „Benutzer entfernen“: ansehen, was dem Benutzer gehört, wer davon abhängt und wer gerade angemeldet ist;
 * wählen, was mit weg soll; den Namen zur Bestätigung eintippen. Erst dann läuft eine {@link UserRemoval}.
 */
public final class RemoveView extends WorkPanel {

    private static final long serialVersionUID = 1L;

    private final transient List<ConnectionProfile> dbas = new ArrayList<ConnectionProfile>();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = clear(cards);
    private final FComboBox dbaBox = new FComboBox();
    private final FTextfield name = field("Benutzer");
    private final Column facts = new Column();
    private final Check kill = new Check("Offene Sitzungen beenden; ihre offenen Transaktionen gehen verloren");
    private final transient Map<UserRemoval.Extra, Check> extraBoxes = new LinkedHashMap<UserRemoval.Extra, Check>();
    private final Check connectionBox = new Check(" ");
    private final Check sheetBox = new Check(" ");
    private final FTextfield confirm = field("Zum Bestätigen den Namen eintippen");
    private final TaskList tasks = new TaskList();
    private final JLabel outcome = new JLabel(" ");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Ansehen");

    private transient UserRemoval.Preview preview;
    private final transient List<ConnectionProfile> connections = new ArrayList<ConnectionProfile>();
    private final transient List<File> sheets = new ArrayList<File>();
    private transient UserRemoval removal;
    private boolean finished;

    /**
     * @param dba  Id des DBA-Profils zur Vorbelegung oder {@code null}
     * @param user Benutzer zur Vorbelegung oder {@code null}
     */
    public RemoveView(ConnectionManager manager, UserWizard.Host host, String dba, String user) {
        super(manager, host);
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        int at = 0;
        for (ConnectionProfile p : host.profiles()) {
            if (p.isDba()) {
                at = p.getId().equals(dba) ? dbas.size() : at;
                dbas.add(p);
                m.addElement(label(p));
            }
        }
        dbaBox.setModel(m);
        if (!dbas.isEmpty()) {
            dbaBox.setSelectedIndex(at);
        }
        name.setText(user == null ? "" : user);
        build();
        if (dbas.isEmpty()) {
            say("Dafür braucht es eine Verbindung als SYSTEM oder SYS (Rolle SYSDBA).", WARN);
        }
        afterStep();
    }

    /** Zeigt den Dialog; {@code true}, wenn der Benutzer entfernt ist. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, String dba, String user) {
        RemoveView v = new RemoveView(manager, host, dba, user);
        v.showDialog(owner, "Benutzer entfernen", FIconType.DATABASE, new Dimension(820, 740));
        boolean done = v.removal != null && v.removal.isRemoved();
        if (done) {
            host.usersChanged();
        }
        return done;
    }

    private String userName() {
        return name.getText().trim().toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ Ablauf

    /** „Ansehen“, „Endgültig entfernen“, „Nochmal versuchen“ oder „Fertig“. */
    public void next() {
        if (busy) {
            return;
        }
        if (finished) {
            close.run();
        } else if (removal != null) {
            go();
        } else if (preview != null) {
            remove();
        } else {
            look();
        }
    }

    private void look() {
        final int i = dbaBox.getSelectedIndex();
        if (i < 0 || i >= dbas.size()) {
            say("Dafür braucht es eine Verbindung als SYSTEM oder SYS (Rolle SYSDBA).", ERR);
            return;
        }
        final String user = userName();
        if (user.isEmpty()) {
            say("Welcher Benutzer? Bitte einen Namen eingeben.", ERR);
            return;
        }
        connect(dbas.get(i), pw -> work("Lese, was " + user + " gehört …", con -> UserRemoval.preview(con, user), p -> {
            if (p.refusal != null) {
                say(p.refusal, ERR);
                return;
            }
            preview = p;
            confirm.setText("");
            showFacts();
            cards.show(body, "vorschau");
        }, WorkPanel::needsDba));
    }

    private void remove() {
        if (!confirmed()) {
            say("Bitte zum Bestätigen " + preview.user + " eintippen.", ERR);
            return;
        }
        UserRemoval.Choice c = new UserRemoval.Choice();
        c.killSessions = kill.isSelected();
        for (Map.Entry<UserRemoval.Extra, Check> e : extraBoxes.entrySet()) {
            if (e.getValue().isSelected()) {
                c.extras.add(e.getKey());
            }
        }
        for (ConnectionProfile p : connections) {
            if (host.isConnected(p)) {
                c.open.add(p);
            }
        }
        if (connectionBox.isSelected()) {
            c.connections.addAll(connections);
        }
        if (sheetBox.isSelected()) {
            c.sheets.addAll(sheets);
        }
        removal = new UserRemoval(preview, c, host);
        cards.show(body, "lauf");
        go();
    }

    private void go() {
        final UserRemoval r = removal;
        showTasks();
        work("Entferne " + r.getUser() + " …", con -> r.run(con, () -> SwingUtilities.invokeLater(this::showTasks)), done -> {
            finished = done;
            showTasks();
            if (done) {
                host.status("Benutzer " + r.getUser() + " entfernt");
            }
        }, text -> text);
    }

    /** Eine Seite zurück; geht, solange der Benutzer noch da ist. */
    public void back() {
        if (busy || removal != null && removal.isRemoved()) {
            return;
        }
        boolean fromRun = removal != null;
        removal = null;
        if (fromRun) {
            cards.show(body, "vorschau");
        } else {
            preview = null;
            cards.show(body, "form");
        }
        say(" ", null);
        afterStep();
    }

    private void skipFailed() {
        if (!busy && removal != null && removal.failed() != null && removal.failed().isSkippable()) {
            removal.skip();
            go();
        }
    }

    private boolean confirmed() {
        return preview != null && preview.user.equalsIgnoreCase(confirm.getText().trim());
    }

    private void showTasks() {
        if (removal == null) {
            return;
        }
        tasks.show(removal);
        if (finished) {
            outcome.setText(removal.getUser() + " ist entfernt.");
            outcome.setForeground(OK);
        } else if (removal.failed() != null) {
            outcome.setText(removal.isRemoved() ? "Angehalten. " + removal.getUser() + " ist weg, das Aufräumen ist noch nicht fertig."
                    : "Angehalten. " + removal.getUser() + " ist noch da.");
            outcome.setForeground(WARN);
        } else {
            outcome.setText(" ");
        }
        afterStep();
    }

    @Override
    protected void afterStep() {
        StepRun.Task bad = removal == null ? null : removal.failed();
        boolean gone = removal != null && removal.isRemoved();
        next.setText(finished ? "Fertig" : bad != null ? "Nochmal versuchen" : preview != null ? "Endgültig entfernen" : "Ansehen");
        next.setVariant(preview != null && !finished ? FButtonVariant.DANGER : FButtonVariant.PRIMARY);
        next.setEnabled(!busy && (finished || bad != null || removal == null && (preview == null ? !dbas.isEmpty() : confirmed())));
        back.setVisible(preview != null && !gone && !finished);
        back.setEnabled(!busy);
        cancel.setVisible(!finished);
        cancel.setText(gone ? "Schließen" : "Abbrechen");
        skip.setVisible(bad != null && bad.isSkippable());
        skip.setEnabled(!busy);
    }

    @Override
    protected boolean mayClose() {
        if (busy) {
            say("Bitte warten, bis der laufende Schritt fertig ist.", WARN);
            return false;
        }
        return true;
    }

    @Override
    protected void wipe() { }

    // ------------------------------------------------------------------ Vorschau

    private void showFacts() {
        final UserRemoval.Preview p = preview;
        ConnectionProfile dba = session.getProfile();
        connections.clear();
        for (ConnectionProfile c : host.profiles()) {
            if (GrantScript.sameTarget(c, dba) && c.getRole() == ConnectionRole.DEFAULT && p.user.equalsIgnoreCase(c.getUser().trim())) {
                connections.add(c);
            }
        }
        sheets.clear();
        sheets.addAll(FolderBox.standard(host).sheets(p.user, false));

        facts.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        head(c, p.user + " in " + p.facts.container);
        line(c, "Angelegt am " + p.facts.created + ", " + (p.facts.lastLogin == null ? "noch nie angemeldet" : "zuletzt angemeldet am " + p.facts.lastLogin)
                + ", Konto " + p.facts.statusText(), null);
        head(c, "Das verschwindet");
        line(c, p.objects == 0 ? "Keine Objekte: Der Benutzer ist leer." : ReportBuilder.count(p.objects) + (p.objects == 1 ? " Objekt" : " Objekte") + ", "
                + String.format(Locale.GERMANY, "%,.1f", p.megabytes) + " MB: " + p.kinds, null);
        head(c, "Davon hängt ab");
        line(c, p.dependents.isEmpty() ? "Niemand: Kein anderes Schema benutzt seine Objekte." : String.join(", ", p.dependents)
                + ". Das wird ungültig oder verliert seinen Fremdschlüssel.", p.dependents.isEmpty() ? null : WARN);
        head(c, "Gerade angemeldet");
        int open = 0;
        for (ConnectionProfile x : connections) {
            if (host.isConnected(x)) {
                line(c, "Die Verbindung „" + x.getName() + "“ ist hier offen und wird vorher getrennt.", WARN);
                open++;
            }
        }
        for (int i = 0; i < Math.min(5, p.sessions.size()); i++) {
            line(c, p.sessions.get(i).text, null);
        }
        if (p.sessions.size() > 5) {
            line(c, "und " + (p.sessions.size() - 5) + " weitere", null);
        }
        kill.setSelected(false);
        if (p.sessions.isEmpty()) {
            if (open == 0) {
                line(c, "Niemand.", null);
            }
        } else {
            add(c, kill, 6);
        }
        extraBoxes.clear();
        if (!p.extras.isEmpty() || !connections.isEmpty() || !sheets.isEmpty()) {
            head(c, "Mit aufräumen");
        }
        for (UserRemoval.Extra x : p.extras) {
            Check b = new Check(x.text);
            b.setSelected(x.own);
            extraBoxes.put(x, b);
            add(c, b, 2);
        }
        connectionBox.setSelected(!connections.isEmpty());
        if (!connections.isEmpty()) {
            connectionBox.setText((connections.size() == 1 ? "Verbindung " : "Verbindungen ") + names(connections) + " samt gemerktem Passwort");
            add(c, connectionBox, 2);
        }
        sheetBox.setSelected(!sheets.isEmpty());
        if (!sheets.isEmpty()) {
            List<String> n = new ArrayList<String>();
            for (File f : sheets) {
                n.add(f.getName());
            }
            sheetBox.setText(sheets.size() == 1 ? "PDF „" + n.get(0) + "“" : sheets.size() + " PDFs mit Zugangsdaten");
            sheetBox.setToolTipText("<html>" + html(String.join("\n", n)).replace("\n", "<br>") + "</html>");
            add(c, sheetBox, 2);
        }
        c.weighty = 1;
        facts.add(clear(new BorderLayout()), c);
        facts.revalidate();
        facts.repaint();
        SwingUtilities.invokeLater(() -> facts.scrollRectToVisible(new java.awt.Rectangle(0, 0, 1, 1)));
    }

    private void head(GridBagConstraints c, String text) {
        c.insets = new Insets(c.gridy == 0 ? 0 : 14, 0, 3, 0);
        facts.add(text(text, true), c);
        c.gridy++;
    }

    private void line(GridBagConstraints c, String text, Color color) {
        JLabel l = small("<html><body style='width:540px'>" + html(text) + "</body></html>");
        if (color != null) {
            l.setForeground(color);
        }
        add(c, l, 1);
    }

    private void add(GridBagConstraints c, JComponent x, int above) {
        c.insets = new Insets(above, 0, 1, 0);
        facts.add(x, c);
        c.gridy++;
    }

    // ------------------------------------------------------------------ Aufbau

    private void build() {
        JPanel form = new Page().head("Wer entfernt?").add(dbaBox, 0, 4)
                .add(small("Ein DBA auf der Datenbank, in der der Benutzer steht. Der Dialog öffnet dafür eine eigene Sitzung."), 0, 0)
                .head("Welcher Benutzer?").add(name, 0, 4)
                .add(small("„Ansehen“ liest nur: was ihm gehört, wer davon abhängt, wer gerade angemeldet ist. Entfernt wird erst nach der Bestätigung."), 0, 0)
                .done();

        JPanel look = clear(new BorderLayout(0, 10));
        look.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        look.add(scroll(facts), BorderLayout.CENTER);
        JPanel sure = clear(new BorderLayout(0, 4));
        sure.add(confirm, BorderLayout.CENTER);
        JLabel warn = small("Das lässt sich nicht zurückholen, auch nicht aus dem Papierkorb. Im Zweifel vorher mit expdp sichern.");
        warn.setForeground(WARN);
        sure.add(warn, BorderLayout.SOUTH);
        look.add(sure, BorderLayout.SOUTH);

        JPanel run = clear(new BorderLayout(0, 10));
        run.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        run.add(scroll(tasks), BorderLayout.CENTER);
        JPanel south = clear(new BorderLayout(0, 8));
        outcome.setFont(FTheme.getInstance().getFont(FFontRole.BODY).deriveFont(Font.BOLD));
        south.add(outcome, BorderLayout.NORTH);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        skip.setVariant(FButtonVariant.GHOST);
        actions.add(skip);
        south.add(actions, BorderLayout.CENTER);
        run.add(south, BorderLayout.SOUTH);

        body.add(form, "form");
        body.add(look, "vorschau");
        body.add(run, "lauf");
        add(body, BorderLayout.CENTER);

        JPanel foot = clear(new BorderLayout(12, 0));
        foot.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        foot.add(message, BorderLayout.CENTER);
        JPanel right = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        cancel.setVariant(FButtonVariant.GHOST);
        back.setVariant(FButtonVariant.GHOST);
        right.add(cancel);
        right.add(back);
        right.add(next);
        foot.add(right, BorderLayout.EAST);
        add(foot, BorderLayout.SOUTH);

        name.addActionListener(e -> next());
        next.addActionListener(e -> next());
        back.addActionListener(e -> back());
        cancel.addActionListener(e -> close.run());
        skip.addActionListener(e -> skipFailed());
        confirm.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { afterStep(); }

            @Override
            public void removeUpdate(DocumentEvent e) { afterStep(); }

            @Override
            public void changedUpdate(DocumentEvent e) { afterStep(); }
        });
    }

    private static FScrollPane scroll(JComponent c) {
        FScrollPane s = new FScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return s;
    }

    // ------------------------------------------------------------------ Test-Haken

    public boolean isFinished() { return finished; }
    public UserRemoval getRemoval() { return removal; }
    public boolean isPreviewShown() { return preview != null && removal == null; }
    public FComboBox getDbaBox() { return dbaBox; }
    public FTextfield getNameField() { return name; }
    public FTextfield getConfirmField() { return confirm; }
    public FCheckBox getKillBox() { return kill; }
    public FCheckBox getConnectionBox() { return connectionBox; }
    public FCheckBox getSheetBox() { return sheetBox; }
    public FButton getNextButton() { return next; }
    public FButton getBackButton() { return back; }
    public FButton getSkipButton() { return skip; }
    public String getOutcome() { return outcome.getText(); }

    /** Das Häkchen zu einem Tablespace oder Directory; {@code null}, wenn es keins gibt. */
    public FCheckBox getExtraBox(String name) {
        for (Map.Entry<UserRemoval.Extra, Check> e : extraBoxes.entrySet()) {
            if (e.getKey().name.equals(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    /** Der Text der Vorschau, Zeile für Zeile. */
    public String getPreviewText() {
        StringBuilder sb = new StringBuilder();
        for (java.awt.Component x : facts.getComponents()) {
            if (x instanceof JLabel) {
                sb.append(((JLabel) x).getText().replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&amp;", "&")).append('\n');
            }
        }
        return sb.toString();
    }
}
