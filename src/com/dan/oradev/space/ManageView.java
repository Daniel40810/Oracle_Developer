package com.dan.oradev.space;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcombobox.FComboBox;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextarea.FScrollPane;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.TaskList;
import com.dan.oradev.user.UserWizard;
import com.dan.oradev.user.WorkPanel;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.File;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/**
 * Der gemeinsame Ablauf von „Vergrößern“, „Platz zurückgeben“ und „Entfernen“: lesen, zeigen und wählen, Schritt für Schritt
 * ausführen. Bis zum letzten Knopf liest der Dialog nur.
 *
 * @param <F> was er über den Tablespace liest
 */
public abstract class ManageView<F> extends WorkPanel {

    private static final long serialVersionUID = 1L;

    protected final String name;
    private final transient List<ConnectionProfile> dbas = new ArrayList<ConnectionProfile>();
    private final boolean known;
    private final CardLayout cards = new CardLayout();
    private final JPanel body = clear(cards);
    private final FComboBox dbaBox = new FComboBox();
    private final JLabel note = new JLabel(" ");
    private final TaskList tasks = new TaskList();
    private final JLabel outcome = new JLabel(" ");
    private final FButton worksheet = new FButton("Skript ins Worksheet");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Ansehen");

    protected transient F facts;
    protected transient StepRun run;
    private boolean refused;
    private boolean finished;
    /** Hat der Dialog an der Datenbank etwas geändert? */
    private boolean touched;

    /**
     * @param dba  Id des DBA-Profils zur Vorbelegung oder {@code null}
     * @param name der Tablespace
     */
    ManageView(ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        super(manager, host);
        this.name = name;
        fillDbas(dbaBox, dbas, dba);
        boolean found = false;
        for (ConnectionProfile p : dbas) {
            found |= p.getId().equals(dba);
        }
        this.known = found;
    }

    // ------------------------------------------------------------------ Was die Dialoge unterscheidet

    /** Beschriftung des letzten Knopfs. */
    abstract String verb();

    /** Meldung in der Fußzeile während des Laufs. */
    abstract String doing();

    abstract F read(Connection con) throws Exception;

    /** Warum es bei diesem Tablespace nicht geht; {@code null}: geht. */
    abstract String refusal(F facts);

    /** Baut die Seite nach dem Lesen neu auf. */
    abstract void show(F facts);

    /** Darf es losgehen? */
    abstract boolean ready();

    abstract StepRun createRun();

    /** Was als Skript ins Worksheet geht. */
    abstract List<String> script();

    abstract String doneText();

    /** Text, wenn der Lauf anhält. */
    abstract String haltText();

    /** Lässt sich nach einem Fehler noch zur Auswahl zurück? */
    boolean mayGoBack() {
        return true;
    }

    /** Endgültig: Der Knopf wird rot. */
    boolean isDangerous() {
        return false;
    }

    // ------------------------------------------------------------------ Dialog

    /** Zeigt den Dialog und liest gleich, wenn die Verbindung feststeht; {@code true}, wenn sich etwas geändert hat. */
    final boolean open(Window owner, String title, Dimension size) {
        if (known) {
            SwingUtilities.invokeLater(this::look);
        }
        showDialog(owner, title, FIconType.DATABASE, size);
        if (touched) {
            host.usersChanged();
        }
        return touched;
    }

    /** „Ansehen“, der letzte Knopf, „Nochmal versuchen“ oder „Fertig“. */
    public final void next() {
        if (busy) {
            return;
        }
        if (finished) {
            close.run();
        } else if (run != null) {
            go();
        } else if (facts != null) {
            if (ready()) {
                run = createRun();
                cards.show(body, "lauf");
                go();
            }
        } else {
            look();
        }
    }

    private void look() {
        final int i = dbaBox.getSelectedIndex();
        if (busy || i < 0 || i >= dbas.size()) {
            say(busy ? message.getText() : "Dafür braucht es eine Verbindung als SYSTEM oder SYS (Rolle SYSDBA).", busy ? null : ERR);
            return;
        }
        connect(dbas.get(i), pw -> work("Lese, was in " + name + " liegt …", this::read, f -> {
            String no = refusal(f);
            refused = no != null;
            if (refused) {
                note.setText("<html><body style='width:520px'>" + html(no) + "</body></html>");
                note.setForeground(WARN);
                return;
            }
            facts = f;
            show(f);
            cards.show(body, "plan");
        }, WorkPanel::needsDba));
    }

    private void go() {
        final StepRun r = run;
        touched = true;
        showTasks();
        work(doing(), con -> r.run(con, () -> SwingUtilities.invokeLater(this::showTasks)), done -> {
            finished = done;
            showTasks();
            if (done) {
                host.status(doneText());
            }
        }, text -> text);
    }

    /** Zurück zur Auswahl; die Zahlen werden neu gelesen, wenn schon etwas geschehen ist. */
    public final void back() {
        if (busy || run == null || !mayGoBack()) {
            return;
        }
        run = null;
        facts = null;
        cards.show(body, "ziel");
        look();
    }

    private void skipFailed() {
        if (!busy && run != null && run.failed() != null && run.failed().isSkippable()) {
            run.skip();
            go();
        }
    }

    private void toWorksheet() {
        StringBuilder sb = new StringBuilder("-- Tablespace ").append(name).append(": ").append(verb()).append(", mit Oracle_Developer\n-- Als DBA ausführen.\n\n");
        for (String s : script()) {
            sb.append(s).append(";\n");
        }
        host.toWorksheet(session.getProfile(), name + " " + verb(), sb.toString());
        say("Das Skript liegt in einem neuen Worksheet. Dort läuft es erst, wenn du es ausführst.", null);
    }

    private void showTasks() {
        if (run == null) {
            return;
        }
        tasks.show(run);
        outcome.setText(finished ? doneText() : run.failed() != null ? haltText() : " ");
        outcome.setForeground(finished ? OK : WARN);
        afterStep();
    }

    @Override
    protected void afterStep() {
        StepRun.Task bad = run == null ? null : run.failed();
        boolean plan = facts != null && run == null;
        next.setText(finished ? "Fertig" : bad != null ? "Nochmal versuchen" : facts != null ? verb() : "Ansehen");
        next.setVariant(isDangerous() && facts != null && !finished ? FButtonVariant.DANGER : FButtonVariant.PRIMARY);
        next.setEnabled(!busy && (finished || bad != null || run == null && (facts == null ? !dbas.isEmpty() && !refused : ready())));
        back.setVisible(bad != null && mayGoBack());
        back.setEnabled(!busy);
        worksheet.setVisible(plan);
        worksheet.setEnabled(!busy && plan && canScript());
        cancel.setVisible(!finished);
        cancel.setText(run == null && !refused ? "Abbrechen" : "Schließen");
        skip.setVisible(bad != null && bad.isSkippable());
        skip.setEnabled(!busy);
    }

    /** Gibt es etwas für ein Skript? */
    boolean canScript() {
        return ready();
    }

    @Override
    protected boolean mayClose() {
        // beim Lesen darf er zu; die Sitzung schließt sich danach selbst
        if (busy && run != null) {
            say("Bitte warten, bis der laufende Schritt fertig ist.", WARN);
            return false;
        }
        return true;
    }

    @Override
    protected void wipe() { }

    // ------------------------------------------------------------------ Aufbau

    /** Setzt die drei Seiten zusammen; {@code plan} ist die Seite der Unterklasse. */
    final void build(JComponent plan) {
        note.setFont(FTheme.getInstance().getFont(FFontRole.BODY));
        JPanel target = new Page().head(name).add(small("Der Dialog öffnet eine eigene Sitzung und liest erst einmal nur."), 0, 0)
                .head("Welche DBA-Verbindung?").add(dbaBox, 0, 16).add(note, 0, 0).done();
        plan.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));

        JPanel lauf = clear(new BorderLayout(0, 10));
        lauf.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        lauf.add(scroll(tasks), BorderLayout.CENTER);
        JPanel south = clear(new BorderLayout(0, 8));
        outcome.setFont(FTheme.getInstance().getFont(FFontRole.BODY).deriveFont(Font.BOLD));
        south.add(outcome, BorderLayout.NORTH);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        skip.setVariant(FButtonVariant.GHOST);
        actions.add(skip);
        south.add(actions, BorderLayout.CENTER);
        lauf.add(south, BorderLayout.SOUTH);

        body.add(target, "ziel");
        body.add(plan, "plan");
        body.add(lauf, "lauf");
        add(body, BorderLayout.CENTER);
        for (FButton b : new FButton[] {worksheet, cancel, back}) {
            b.setVariant(FButtonVariant.GHOST);
        }
        add(footer(worksheet, cancel, back, next), BorderLayout.SOUTH);
        dbaBox.addActionListener(e -> {
            // eine andere Datenbank kann einen anderen Tablespace dieses Namens haben
            refused = false;
            note.setText(" ");
            afterStep();
        });
        next.addActionListener(e -> next());
        back.addActionListener(e -> back());
        cancel.addActionListener(e -> close.run());
        skip.addActionListener(e -> skipFailed());
        worksheet.addActionListener(e -> toWorksheet());
        afterStep();
    }

    static FScrollPane scroll(JComponent c) {
        FScrollPane s = new FScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return s;
    }

    static JPanel titled(String title, JComponent x) {
        JPanel p = clear(new BorderLayout(0, 4));
        p.add(text(title, true), BorderLayout.NORTH);
        p.add(x, BorderLayout.CENTER);
        return p;
    }

    static void hint(JLabel l, String text, java.awt.Color color) {
        l.setText("<html><body style='width:560px'>" + html(text) + "</body></html>");
        l.setForeground(color == null ? FTheme.getInstance().getTextMuted() : color);
    }

    static FComboBox sizes(long[] mb) {
        Object[] s = new Object[mb.length];
        for (int i = 0; i < mb.length; i++) {
            s[i] = Drive.size(mb[i]);
        }
        return new FComboBox(s);
    }

    /** Läuft die Datenbank auf diesem Rechner? */
    final boolean local() {
        return session != null && UserWizard.isLocal(session.getProfile().getHost());
    }

    final Drive see(String path) {
        return local() ? host.drive(path) : null;
    }

    final boolean onDisk(String path) {
        return local() && new File(path).exists();
    }

    // ------------------------------------------------------------------ Test-Haken

    public final boolean isFinished() { return finished; }
    public final boolean isPlanShown() { return facts != null && run == null; }
    public final StepRun getRun() { return run; }
    public final FComboBox getDbaBox() { return dbaBox; }
    public final FButton getNextButton() { return next; }
    public final FButton getBackButton() { return back; }
    public final FButton getSkipButton() { return skip; }
    public final FButton getWorksheetButton() { return worksheet; }
    public final String getOutcome() { return outcome.getText(); }
    /** Warum es nicht geht; leer, wenn es geht. */
    public final String getRefusal() { return refused ? plain(note.getText()) : ""; }

    static String plain(String html) {
        return html.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim();
    }
}
