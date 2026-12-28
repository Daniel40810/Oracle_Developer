package com.dan.oradev.space;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ficons.FIconType;
import com.dan.foptionpane.FOptionPane;
import com.dan.fradiobutton.FButtonGroup;
import com.dan.fradiobutton.FRadioButton;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.fwizard.DefaultFWizardModel;
import com.dan.fwizard.FWizard;
import com.dan.fwizard.FWizardStep;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.TaskList;
import com.dan.oradev.user.UserWizard;
import com.dan.oradev.user.WorkPanel;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Wizard „Neuer Tablespace“: Ziel und Name, Art, Dateien mit Blick auf das Laufwerk, Benutzer, Anlegen. Er arbeitet
 * auf einer eigenen DBA-Sitzung und führt erst nach der Zusammenfassung etwas aus.
 */
public final class SpaceWizard extends WorkPanel {

    private static final long serialVersionUID = 1L;

    private static final String[] STEPS = {"Ziel", "Art", "Dateien", "Benutzer", "Anlegen"};
    private static final long[] START = {10, 100, 500, 1024, 5120, 10240};
    private static final long[] NEXT = {10, 50, 100, 500, 1024};
    private static final long[] TOP = {1024, 2048, 4096, 8192, 16384, 32768, 65536, 131072, 262144};
    private static final String[] QUOTAS = {"unbegrenzt", "100 MB", "500 MB", "1000 MB", "5000 MB"};

    private final DefaultFWizardModel model = new DefaultFWizardModel();
    private final FWizard wizard = new FWizard();

    // 1 Ziel
    private final FComboBox dbaBox = new FComboBox();
    private final transient List<ConnectionProfile> dbaProfiles = new ArrayList<ConnectionProfile>();
    private final FTextfield name = field("Name, z. B. HAFEN_DATA");
    // 2 Art
    private final FRadioButton dataKind = new FRadioButton("Daten");
    private final FRadioButton tempKind = new FRadioButton("Temporär");
    private final Check bigBox = new Check("Eine einzige große Datei (Bigfile)");
    private final JLabel bigHint = small(" ");
    // 3 Dateien
    private final FTextfield folder = field("Ordner auf dem Datenbank-Server");
    private final FButton choose = new FButton("Wählen …");
    private final JLabel folderHint = small(" ");
    private final FComboBox startBox = sizes(START, 1);
    private final Check growBox = new Check("Wächst von selbst, wenn er voll ist");
    private final FComboBox nextBox = sizes(NEXT, 1);
    private final FComboBox topBox = sizes(TOP, 2);
    private final JLabel fileHint = small(" ");
    private final JLabel driveHead = text("Laufwerk", true);
    private final DriveGauge gauge = new DriveGauge();
    private final JLabel driveHint = small(" ");
    // 4 Benutzer
    private final JLabel usersHint = small(" ");
    private final Column usersList = new Column();
    private final transient Map<String, Row> rows = new LinkedHashMap<String, Row>();
    // 5 Anlegen
    private final CardLayout lastCards = new CardLayout();
    private final JPanel last = clear(lastCards);
    private final JLabel summary = new JLabel(" ");
    private final SqlEditor preview = new SqlEditor();
    private final TaskList taskList = new TaskList();
    private final JLabel outcome = new JLabel(" ");
    private final FButton worksheet = new FButton("Skript ins Worksheet");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton undo = new FButton("Wieder entfernen");
    // Fuß
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Weiter");

    private transient SpaceCatalog catalog;
    private transient SpaceCreator creator;
    private transient Drive drive;
    private String suggestedFolder;
    private boolean started;
    private boolean finished;
    /** Hat der Wizard an der Datenbank etwas geändert, auch wenn es wieder weg ist? */
    private boolean touched;

    /**
     * @param preferred Id des DBA-Profils zur Vorbelegung oder {@code null}
     */
    public SpaceWizard(ConnectionManager manager, UserWizard.Host host, String preferred) {
        super(manager, host);
        build();
        fillDbas(dbaBox, dbaProfiles, preferred);
        kindChosen();
        afterStep();
    }

    /** Zeigt den Wizard als Dialog; {@code true}, wenn der Tablespace angelegt ist. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, String preferred) {
        SpaceWizard w = new SpaceWizard(manager, host, preferred);
        w.showDialog(owner, "Neuer Tablespace", FIconType.DATABASE, new Dimension(880, 720));
        if (w.touched) {
            host.usersChanged();
        }
        return w.creator != null && w.creator.isCreated();
    }

    @Override
    protected void wipe() { }

    private String spaceName() {
        return name.getText().trim().toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ Schritte

    /** „Weiter“, „Anlegen“, „Nochmal versuchen“ oder „Fertig“, je nach Schritt. */
    public void next() {
        if (busy) {
            return;
        }
        switch (model.getCurrentIndex()) {
            case 0:
                leaveTarget();
                break;
            case 1:
                updateFiles();
                forward();
                break;
            case 2:
                String p = filesProblem();
                if (p != null) {
                    say(p, ERR);
                } else {
                    showUsers();
                    forward();
                }
                break;
            case 3:
                creator = new SpaceCreator(plan(), this::see);
                showSummary();
                forward();
                break;
            default:
                if (finished) {
                    close.run();
                } else {
                    create();
                }
                break;
        }
    }

    public void back() {
        if (!busy && !started && model.getCurrentIndex() > 0) {
            model.previous();
            say(" ", null);
            afterStep();
        }
    }

    private void forward() {
        model.next();
        say(" ", null);
        afterStep();
    }

    private void leaveTarget() {
        final int i = dbaBox.getSelectedIndex();
        if (i < 0 || i >= dbaProfiles.size()) {
            say("Es gibt keine Verbindung. Erst eine als SYSTEM oder SYS (Rolle SYSDBA) anlegen.", ERR);
            return;
        }
        String form = SpaceCatalog.nameForm(spaceName());
        if (form != null) {
            say(form, ERR);
            return;
        }
        connect(dbaProfiles.get(i), pw -> work("Lese Tablespaces, Dateien und Benutzer …", con -> SpaceCatalog.read(con), c -> {
            catalog = c;
            if (c.isRoot()) {
                say("Diese Verbindung steht im CDB-Root. Bitte eine auf die PDB nehmen, z. B. mit dem Dienst PDBORCL.", ERR);
                return;
            }
            String problem = c.nameProblem(spaceName());
            if (problem != null) {
                say(problem, ERR);
                return;
            }
            if (folder.getText().trim().isEmpty() || folder.getText().equals(suggestedFolder)) {
                suggestedFolder = c.getFolder();
                folder.setText(suggestedFolder);
            }
            kindChosen();
            forward();
        }, WorkPanel::needsDba));
    }

    // ------------------------------------------------------------------ Dateien

    /** Läuft die Datenbank auf diesem Rechner? Nur dann ist ihr Laufwerk zu sehen. */
    private boolean local() {
        return session != null && UserWizard.isLocal(session.getProfile().getHost());
    }

    private Drive see(String path) {
        return local() ? host.drive(path) : null;
    }

    /** Der Ordner ohne Schrägstrich am Ende. */
    private String chosenFolder() {
        String p = folder.getText().trim();
        return p.length() > 3 && (p.endsWith("\\") || p.endsWith("/")) ? p.substring(0, p.length() - 1) : p;
    }

    private static boolean isPath(String p) {
        return p.matches("[A-Za-z]:\\\\[^\\\\/:*?\"<>|].*|/[^/].*|\\\\\\\\[^\\\\]+\\\\[^\\\\]+.*") && p.indexOf('\'') < 0 && !p.contains("..");
    }

    /** Was an den Dateien nicht geht; {@code null}, wenn es passt. */
    private String filesProblem() {
        SpacePlan p = plan();
        if (p.folder != null && !isPath(p.folder)) {
            return "Bitte den vollständigen Pfad eines Ordners angeben, ohne ' und ohne „..“.";
        }
        if (p.nextMb > 0 && p.startMb > p.maxMb) {
            return "Die Anfangsgröße ist größer als die Höchstgröße.";
        }
        for (String f : p.files()) {
            if (catalog.hasFile(f)) {
                return "Die Datei " + f + " gehört schon zu einem anderen Tablespace.";
            }
            if (local() && new File(f).exists()) {
                return "Die Datei " + f + " gibt es schon auf der Platte. Oracle überschreibt sie nicht.";
            }
        }
        return drive != null && drive.getFreeMb() < p.startMb ? "Auf " + drive.getName() + " sind nur noch " + Drive.size(drive.getFreeMb()) + " frei." : null;
    }

    /** Dateinamen, Laufwerk und Hinweise nach jeder Änderung neu. */
    private void updateFiles() {
        if (catalog == null) {
            return;
        }
        SpacePlan p = plan();
        boolean omf = catalog.getOmf() != null;
        folder.setEnabled(!omf);
        choose.setVisible(local() && !omf);
        nextBox.setEnabled(growBox.isSelected());
        topBox.setEnabled(growBox.isSelected());
        // ein Ordner ohne vorhandene Datei: Gibt es ihn? Vor diesem Rechner verbergen darf er sich trotzdem
        boolean unseen = local() && !omf && isPath(chosenFolder()) && !catalog.knowsFolder(chosenFolder()) && !new File(chosenFolder()).isDirectory();
        hint(folderHint, omf ? "Oracle verwaltet die Dateien hier selbst und vergibt auch ihre Namen."
                : unseen ? "Diesen Ordner sehe ich von hier aus nicht. Oracle legt keine Ordner an." : "Vorbelegt ist der Ordner, in dem die anderen Dateien liegen.",
                unseen ? WARN : null);
        List<String> files = p.files();
        String limit = Drive.size(catalog.fileLimitMb() + 1);
        fileHint.setText(p.fileCount() == 1 ? files.isEmpty() ? "Eine Datei; den Namen vergibt Oracle." : "Eine Datei: " + leaf(files.get(0))
                : p.fileCount() + " Dateien, weil eine höchstens " + limit + " fasst" + (files.isEmpty() ? "." : ": " + leaf(files.get(0)) + " bis "
                + leaf(files.get(files.size() - 1))));
        String place = p.folder == null ? catalog.getOmf() : p.folder;
        drive = place == null || place.isEmpty() ? null : see(place);
        gauge.setVisible(drive != null);
        if (drive == null) {
            driveHead.setText("Laufwerk");
            hint(driveHint, local() ? "Dieses Laufwerk ist von hier aus nicht zu sehen. Bitte selbst nachsehen, ob genug frei ist."
                    : "Die Datenbank läuft auf " + (session == null ? "einem anderen Rechner" : session.getProfile().getHost())
                    + ". Ihr Laufwerk ist von hier aus nicht zu sehen.", null);
        } else {
            driveHead.setText("Laufwerk " + drive.getName());
            gauge.set(drive, p.startMb, p.top());
            double others = catalog.growth(place);
            if (gauge.left() < 0) {
                hint(driveHint, "So groß kann er hier nicht werden, die Platte ist vorher voll. Anlegen geht trotzdem.", WARN);
            } else if (others > gauge.left()) {
                hint(driveHint, "Die anderen Dateien dieser Datenbank auf " + drive.getName() + " dürfen zusammen noch " + Drive.size(others)
                        + " wachsen. Tun sie das, ist die Platte vorher voll.", WARN);
            } else {
                hint(driveHint, "Auch wenn die anderen Dateien dieser Datenbank auf " + drive.getName() + " bis zu ihrer Grenze wachsen, passt er.", null);
            }
        }
        revalidate();
    }

    private static void hint(JLabel l, String text, Color color) {
        l.setText(text);
        l.setToolTipText(text);
        l.setForeground(color == null ? FTheme.getInstance().getTextMuted() : color);
    }

    private static String leaf(String path) {
        return path.substring(Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/')) + 1);
    }

    private void kindChosen() {
        long limit = catalog == null ? SpacePlan.fileLimitMb(8192) : catalog.fileLimitMb();
        bigHint.setText("Ohne Häkchen fasst eine Datei höchstens " + Drive.size(limit + 1) + "; reicht das nicht, legt der Wizard mehrere an und du kannst"
                + " später weitere hinzufügen.");
        updateFiles();
    }

    // ------------------------------------------------------------------ Benutzer

    /** Ein Benutzer in der Liste; Quota und Standard erscheinen erst mit dem Häkchen. */
    private final class Row {
        final SpaceCatalog.User user;
        final Check box;
        final FComboBox quota = new FComboBox(QUOTAS);
        final Check standard = new Check("neue Tabellen hierhin");
        final JPanel more = new JPanel(new BorderLayout(10, 0)) {
            private static final long serialVersionUID = 1L;

            @Override
            public Dimension getMinimumSize() { return getPreferredSize(); }
        };

        Row(SpaceCatalog.User user) {
            this.user = user;
            this.box = new Check(user.name);
            quota.setPreferredSize(new Dimension(180, 40));
            more.setOpaque(false);
            more.add(standard, BorderLayout.CENTER);
            more.add(quota, BorderLayout.EAST);
            more.setVisible(false);
            box.addActionListener(e -> {
                more.setVisible(box.isSelected() && !tempKind.isSelected());
                usersList.revalidate();
            });
        }

        String hint() {
            return tempKind.isSelected() ? "sortiert heute in " + user.temporary : "legt heute in " + user.tablespace + " ab, belegt " + Drive.size(user.mb)
                    + (user.unlimited ? "; darf ohnehin überall" : "");
        }
    }

    private void showUsers() {
        boolean temp = tempKind.isSelected();
        usersHint.setText(temp ? "Angekreuzte Benutzer sortieren künftig hier. Ohne Häkchen bleibt alles, wie es ist."
                : "Ohne Quota darf niemand etwas hineinlegen. Vorhandene Tabellen ziehen nicht um.");
        Map<String, Row> old = new LinkedHashMap<String, Row>(rows);
        rows.clear();
        usersList.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        for (SpaceCatalog.User u : catalog.getUsers()) {
            Row r = new Row(u);
            Row before = old.get(u.name);
            if (before != null) {
                r.quota.setSelectedIndex(before.quota.getSelectedIndex());
                r.standard.setSelected(before.standard.isSelected());
                r.box.set(before.box.isSelected());
            }
            rows.put(u.name, r);
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(2, 0, 2, 14);
            usersList.add(r.box, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(2, 0, 2, 0);
            JLabel today = small(r.hint());
            today.setToolTipText(r.hint());
            // wird es eng, kürzt sich dieser Satz, nicht die Auswahl daneben
            today.setMinimumSize(new Dimension(40, today.getPreferredSize().height));
            usersList.add(today, c);
            c.gridx = 2;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            usersList.add(r.more, c);
            c.gridy++;
        }
        if (rows.isEmpty()) {
            usersList.add(small("In dieser Datenbank gibt es noch keine eigenen Benutzer."), c);
            c.gridy++;
        }
        c.gridx = 0;
        c.weighty = 1;
        usersList.add(clear(new BorderLayout()), c);
        usersList.revalidate();
        usersList.repaint();
    }

    // ------------------------------------------------------------------ Plan

    /** Baut den Plan aus den Eingaben. */
    private SpacePlan plan() {
        SpacePlan p = new SpacePlan();
        p.name = spaceName();
        p.temporary = tempKind.isSelected();
        p.big = bigBox.isSelected();
        p.sayKind = !p.big && catalog.isBigByDefault();
        p.folder = catalog.getOmf() != null ? null : chosenFolder();
        p.startMb = START[Math.max(0, startBox.getSelectedIndex())];
        p.nextMb = growBox.isSelected() ? NEXT[Math.max(0, nextBox.getSelectedIndex())] : 0;
        p.maxMb = TOP[Math.max(0, topBox.getSelectedIndex())];
        p.blockSize = catalog.getBlockSize();
        p.container = catalog.getContainer();
        p.dba = catalog.getDba();
        for (Row r : rows.values()) {
            if (r.box.isSelected()) {
                SpacePlan.Use u = new SpacePlan.Use(r.user);
                u.quotaMb = r.quota.getSelectedIndex() <= 0 ? SpacePlan.UNLIMITED : Integer.parseInt(QUOTAS[r.quota.getSelectedIndex()].replaceAll("[^0-9]", ""));
                u.standard = r.standard.isSelected();
                p.uses.add(u);
            }
        }
        return p;
    }

    private void showSummary() {
        SpacePlan p = creator.getPlan();
        summary.setText("<html><b>" + html(p.name) + "</b> in " + html(p.container) + " · " + (p.temporary ? "temporär" : "für Daten") + (p.big ? ", Bigfile" : "")
                + " · " + SpacePlan.fileWord(p.fileCount()) + (p.fileCount() == 1 ? " mit " : " mit zusammen ") + Drive.size(p.startMb) + (p.nextMb == 0 ? ", wächst nicht" : ", wächst bis " + Drive.size(p.top()))
                + " · " + (p.uses.isEmpty() ? "noch kein Benutzer" : ReportBuilder.count(p.uses.size()) + " Benutzer")
                + "<br>Erst „Anlegen“ führt das aus.</html>");
        preview.setText(p.script(System.currentTimeMillis()));
        preview.setCaretPosition(0);
        lastCards.show(last, "plan");
    }

    // ------------------------------------------------------------------ Anlegen

    private void create() {
        started = true;
        touched = true;
        lastCards.show(last, "lauf");
        showTasks();
        final SpaceCreator c = creator;
        work("Lege " + c.getPlan().getName() + " an …", con -> c.run(con, () -> SwingUtilities.invokeLater(this::showTasks)), done -> {
            finished = done;
            showTasks();
            if (done) {
                host.status("Tablespace " + c.getPlan().getName() + " angelegt");
            }
        }, text -> text);
    }

    private void skipFailed() {
        if (!busy && creator != null && creator.failed() != null && creator.failed().isSkippable()) {
            creator.skip();
            create();
        }
    }

    private void undoAll() {
        if (busy || creator == null) {
            return;
        }
        final SpaceCreator c = creator;
        work("Entferne " + c.getPlan().getName() + " wieder …", c::undo, text -> {
            started = false;
            finished = false;
            host.status(text);
            showSummary();
            afterStep();
            say(text + " Mit „Zurück“ lässt sich der Plan ändern.", null);
        }, text -> text);
    }

    private void toWorksheet() {
        host.toWorksheet(session.getProfile(), "Tablespace " + creator.getPlan().getName(), creator.getPlan().script(System.currentTimeMillis()));
        say("Das Skript liegt in einem neuen Worksheet. Dort läuft es erst, wenn du es ausführst.", null);
    }

    private void showTasks() {
        if (creator == null) {
            return;
        }
        taskList.show(creator);
        StepRun.Task bad = creator.failed();
        String n = creator.getPlan().getName();
        if (finished) {
            outcome.setText(n + " ist angelegt.");
            outcome.setForeground(OK);
        } else if (bad != null) {
            outcome.setText(creator.isCreated() ? "Angehalten. " + n + " gibt es schon, aber noch nicht alles ist zugeteilt." : "Angehalten. " + n + " ist noch nicht angelegt.");
            outcome.setForeground(WARN);
        } else {
            outcome.setText(" ");
        }
        afterStep();
    }

    /** Darf das Fenster zu? Nicht mitten im Anlegen; halb fertig nur nach Rückfrage. */
    @Override
    protected boolean mayClose() {
        if (!started || finished || closed) {
            return true;
        }
        if (busy) {
            say("Bitte warten, bis der laufende Schritt fertig ist.", WARN);
            return false;
        }
        return creator == null || !creator.isCreated() || FOptionPane.showConfirmDialog(this, creator.getPlan().getName()
                + " ist angelegt, aber noch nicht allen zugeteilt.\nTrotzdem schließen? Der Tablespace bleibt dann so in der Datenbank.",
                "Neuer Tablespace", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    @Override
    protected void afterStep() {
        int i = model.getCurrentIndex();
        StepRun.Task bad = creator == null ? null : creator.failed();
        back.setEnabled(!busy && !started && i > 0);
        next.setEnabled(!busy);
        next.setText(i < STEPS.length - 1 ? "Weiter" : finished ? "Fertig" : bad != null ? "Nochmal versuchen" : "Anlegen");
        cancel.setVisible(!finished);
        cancel.setText(started ? "Schließen" : "Abbrechen");
        worksheet.setEnabled(!busy);
        skip.setVisible(started && bad != null && bad.isSkippable());
        skip.setEnabled(!busy);
        boolean there = creator != null && creator.isCreated();
        undo.setText(there ? "Wieder entfernen" : "Zurück zum Plan");
        undo.setVisible(started && (bad != null || finished && there));
        undo.setEnabled(!busy);
    }

    // ------------------------------------------------------------------ Aufbau

    private static FComboBox sizes(long[] mb, int selected) {
        Object[] s = new Object[mb.length];
        for (int i = 0; i < mb.length; i++) {
            s[i] = Drive.size(mb[i]);
        }
        FComboBox b = new FComboBox(s);
        b.setSelectedIndex(selected);
        return b;
    }

    private static JPanel titled(String title, JComponent x) {
        JPanel p = clear(new BorderLayout(0, 4));
        p.add(text(title, true), BorderLayout.NORTH);
        p.add(x, BorderLayout.CENTER);
        return p;
    }

    /** Eine Erklärung, eingerückt unter ihrem Knopf. */
    private static JLabel below(String text) {
        JLabel l = small(text);
        l.setBorder(BorderFactory.createEmptyBorder(0, 26, 0, 0));
        return l;
    }

    private void build() {
        JPanel one = new Page().head("Wer legt an?").add(dbaBox, 0, 4)
                .add(small("Ein DBA auf der Datenbank, in der der Tablespace entstehen soll. Der Wizard öffnet dafür eine eigene Sitzung."), 0, 0)
                .head("Wie soll er heißen?").add(name, 0, 4)
                .add(small("Wird großgeschrieben. Üblich ist der Name des Projekts mit _DATA; ob er frei ist, prüft „Weiter“."), 0, 0).done();

        FButtonGroup group = new FButtonGroup();
        group.add(dataKind);
        group.add(tempKind);
        dataKind.setSelected(true);
        bigHint.setBorder(BorderFactory.createEmptyBorder(0, 26, 0, 0));
        JPanel two = new Page().head("Wofür?").add(dataKind, 0, 0).add(below("Tabellen, Indizes, LOBs. Das ist der gewöhnliche Fall."), 0, 10)
                .add(tempKind, 0, 0).add(below("Platz zum Sortieren und für große Abfragen. Darin bleibt nichts liegen."), 0, 0)
                .head("Dateien").add(bigBox, 0, 0).add(bigHint, 0, 14)
                .add(small("Fest eingestellt: Oracle wählt die Größe der Extents selbst und verwaltet freien Platz automatisch."), 0, 0).done();

        choose.setVariant(FButtonVariant.GHOST);
        growBox.setSelected(true);
        JPanel three = clear(new GridLayout(1, 3, 16, 0));
        three.add(titled("Am Anfang", startBox));
        three.add(titled("Wächst in Schritten von", nextBox));
        three.add(titled("Höchstens", topBox));
        JPanel files = new Page().head("Wo?").add(pair(folder, choose), 0, 4).add(folderHint, 0, 14).add(three, 0, 6).add(growBox, 0, 2).add(fileHint, 0, 0)
                .add(driveHead, 18, 8).add(gauge, 0, 4).add(driveHint, 0, 0).done();

        JPanel four = clear(new BorderLayout(0, 8));
        four.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        JPanel top = clear(new BorderLayout(0, 6));
        top.add(text("Wer benutzt ihn?", true), BorderLayout.NORTH);
        top.add(usersHint, BorderLayout.CENTER);
        four.add(top, BorderLayout.NORTH);
        four.add(scroll(usersList), BorderLayout.CENTER);

        preview.setEditable(false);
        JPanel planCard = clear(new BorderLayout(0, 10));
        planCard.add(summary, BorderLayout.NORTH);
        planCard.add(preview, BorderLayout.CENTER);
        JPanel runCard = clear(new BorderLayout(0, 10));
        runCard.add(scroll(taskList), BorderLayout.CENTER);
        runCard.add(outcome, BorderLayout.SOUTH);
        lastCards.setVgap(0);
        last.add(planCard, "plan");
        last.add(runCard, "lauf");
        JPanel five = clear(new BorderLayout(0, 8));
        five.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        five.add(last, BorderLayout.CENTER);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        for (FButton b : new FButton[] {worksheet, skip, undo}) {
            b.setVariant(FButtonVariant.GHOST);
            actions.add(b);
        }
        five.add(actions, BorderLayout.SOUTH);

        JComponent[] pages = {one, two, files, four, five};
        for (int i = 0; i < STEPS.length; i++) {
            model.addStep(new FWizardStep(STEPS[i], pages[i]));
        }
        wizard.setModel(model);
        wizard.setAnimated(false);
        hideOwnButtons(wizard);
        add(wizard, BorderLayout.CENTER);
        cancel.setVariant(FButtonVariant.GHOST);
        back.setVariant(FButtonVariant.GHOST);
        next.setVariant(FButtonVariant.PRIMARY);
        add(footer(cancel, back, next), BorderLayout.SOUTH);

        next.addActionListener(e -> next());
        back.addActionListener(e -> back());
        cancel.addActionListener(e -> close.run());
        name.addActionListener(e -> next());
        folder.addActionListener(e -> next());
        for (FComboBox b : new FComboBox[] {startBox, nextBox, topBox}) {
            b.addActionListener(e -> updateFiles());
        }
        growBox.addActionListener(e -> updateFiles());
        folder.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { updateFiles(); }

            @Override
            public void removeUpdate(DocumentEvent e) { updateFiles(); }

            @Override
            public void changedUpdate(DocumentEvent e) { updateFiles(); }
        });
        choose.addActionListener(e -> {
            File f = host.chooseDataFolder(this, new File(chosenFolder()));
            if (f != null) {
                folder.setText(f.getPath());
            }
        });
        worksheet.addActionListener(e -> toWorksheet());
        skip.addActionListener(e -> skipFailed());
        undo.addActionListener(e -> undoAll());
        paintTheme();
    }

    private static FScrollPane scroll(JComponent c) {
        FScrollPane s = new FScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return s;
    }

    @Override
    protected void paintTheme() {
        super.paintTheme();
        FTheme th = FTheme.getInstance();
        summary.setForeground(th.getText());
        summary.setFont(th.getFont(FFontRole.BODY));
        outcome.setFont(th.getFont(FFontRole.BODY).deriveFont(Font.BOLD));
        for (FRadioButton b : new FRadioButton[] {dataKind, tempKind}) {
            b.textColor = th.getText();
            b.setFont(th.getFont(FFontRole.BODY));
        }
    }

    // ------------------------------------------------------------------ Test-Haken

    public int getStep() { return model.getCurrentIndex(); }
    public boolean isFinished() { return finished; }
    public String getOutcome() { return outcome.getText(); }
    public SpaceCreator getCreator() { return creator; }
    public SpaceCatalog getCatalog() { return catalog; }
    public FComboBox getDbaBox() { return dbaBox; }
    public FTextfield getNameField() { return name; }
    public FRadioButton getDataButton() { return dataKind; }
    public FRadioButton getTempButton() { return tempKind; }
    public FCheckBox getBigBox() { return bigBox; }
    public FTextfield getFolderField() { return folder; }
    public String getFolderHint() { return folderHint.getText(); }
    public FComboBox getStartBox() { return startBox; }
    public FCheckBox getGrowBox() { return growBox; }
    public FComboBox getNextBox() { return nextBox; }
    public FComboBox getTopBox() { return topBox; }
    public String getFileHint() { return fileHint.getText(); }
    /** Das Laufwerk in Worten; leer, wenn es nicht zu sehen ist. */
    public String getDriveText() { return drive == null ? "" : gauge.describe(); }
    public String getDriveHint() { return driveHint.getText(); }
    public JComponent getGauge() { return gauge; }
    public String getPreview() { return preview.getText(); }
    public FButton getNextButton() { return next; }
    public FButton getBackButton() { return back; }
    public FButton getSkipButton() { return skip; }
    public FButton getUndoButton() { return undo; }
    public FButton getWorksheetButton() { return worksheet; }

    /** Das Häkchen eines Benutzers; {@code null}, wenn er nicht in der Liste steht. */
    public FCheckBox getUserBox(String user) { return rows.containsKey(user) ? rows.get(user).box : null; }
    public FComboBox getQuotaBox(String user) { return rows.get(user).quota; }
    public FCheckBox getStandardBox(String user) { return rows.get(user).standard; }
    public List<String> getUserNames() { return new ArrayList<String>(rows.keySet()); }
}
