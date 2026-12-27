package com.dan.oradev.user;

import com.dan.fDialog.FDialog;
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
import com.dan.fwizard.DefaultFWizardModel;
import com.dan.fwizard.FWizard;
import com.dan.fwizard.FWizardStep;
import com.dan.oradev.conn.ConnectionForm;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * Der Wizard „Neuer Benutzer“: Ziel und Name, Passwort, Speicherplatz, Rechte, Ablage, Anlegen. Er arbeitet auf einer
 * eigenen DBA-Sitzung, damit seine DDL nichts festschreibt, was in einem Worksheet noch offen ist, und führt erst nach
 * der Zusammenfassung etwas aus.
 */
public final class UserWizard extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Was der Wizard vom Programm braucht. */
    public interface Host extends UserCreator.Env {
        List<ConnectionProfile> profiles();

        /** Passwort eines Profils: gemerkt oder erfragt; {@code null} bei Abbruch. Läuft auf dem EDT. */
        char[] password(Window owner, ConnectionProfile profile);

        boolean isNameTaken(String connectionName);

        String setting(String key, String def);

        void putSetting(String key, String value);

        /** Ordner wählen; {@code null} bei Abbruch. */
        File chooseFolder(Component parent, File current);

        /** Eine Datei im zugehörigen Programm öffnen. */
        void openFile(File file);

        void status(String text);

        /** Der Benutzer ist angelegt; {@code claudeInfo}: danach verbinden und den Steckbrief erstellen. */
        void created(UserCreator run, boolean claudeInfo);
    }

    /** Einstellung: von Hand gewählter Ordner für die PDFs. */
    public static final String FOLDER = "benutzer.ordner";

    private static final String[] STEPS = {"Ziel", "Passwort", "Speicherplatz", "Rechte", "Ablage", "Anlegen"};
    private static final String NEW_TABLESPACE = "Neuer Tablespace …";
    private static final String NO_SCHEMA = "keinem Schema";
    private static final String[] COLORS = {"Türkis", "Weinrot", "Messing", "Blau", "Grün", "Violett"};
    private static final Color WARN = new Color(0xE8A33D);
    private static final Color ERR = new Color(0xE5534B);
    private static final Color OK = new Color(0x4CC38A);

    private final transient ConnectionManager manager;
    private final transient Host host;
    private transient Runnable close = () -> { };

    private final DefaultFWizardModel model = new DefaultFWizardModel();
    private final FWizard wizard = new FWizard();

    // 1 Ziel
    private final FComboBox dbaBox = new FComboBox();
    private final transient List<ConnectionProfile> dbaProfiles = new ArrayList<ConnectionProfile>();
    private final FTextfield name = field("Benutzername, z. B. HAFEN");
    private final FTextfield purpose = field("Wofür? Projekt oder Zweck (freiwillig, steht im PDF)");
    // 2 Passwort
    private final FTextfield password = field("Passwort");
    private final FButton generate = new FButton("Neu erzeugen");
    private final FComboBox profileBox = new FComboBox();
    private final JLabel profileHint = small(" ");
    private final transient List<String> profileNames = new ArrayList<String>();
    // 3 Speicherplatz
    private final FComboBox tablespaceBox = new FComboBox();
    private final FTextfield tablespaceName = field("Name des neuen Tablespace");
    private final FComboBox maxBox = new FComboBox(new Object[] {"bis 1 GB", "bis 4 GB", "bis 16 GB", "bis 31 GB"});
    private final JLabel fileHint = small(" ");
    private final FComboBox quotaBox = new FComboBox(new Object[] {"unbegrenzt", "100 MB", "500 MB", "1000 MB", "5000 MB", "keine Quota"});
    private final FComboBox tempBox = new FComboBox();
    private final JPanel newTablespace = clear(new BorderLayout(0, 4));
    // 4 Rechte
    private final FComboBox templateBox = new FComboBox(UserRights.Template.values());
    private final FComboBox likeBox = new FComboBox();
    private final FComboBox readBox = new FComboBox();
    private final JLabel likeHint = small(" ");
    private final JPanel rightsList = new Column();
    private final transient Map<UserRights.Item, FCheckBox> boxes = new LinkedHashMap<UserRights.Item, FCheckBox>();
    // 5 Ablage
    private final FCheckBox connectionBox = new FCheckBox("Verbindung dauerhaft in Oracle_Developer einrichten");
    private final FTextfield connectionName = field("Name der Verbindung");
    private final FComboBox colorBox = new FComboBox(COLORS);
    private final FCheckBox claudeBox = new FCheckBox("Danach verbinden und eine Claude-Info erstellen");
    private final JLabel folderLabel = new JLabel(" ");
    private final JLabel folderState = small(" ");
    private final FButton folderButton = new FButton("Anderer Ordner …");
    private final FButton ignoreButton = new FButton("In .gitignore eintragen");
    private final FCheckBox protectBox = new FCheckBox("PDF mit einem Kennwort schützen");
    private final FPasswordfield pdfPassword = new FPasswordfield();
    // 6 Anlegen
    private final CardLayout lastCards = new CardLayout();
    private final JPanel last = clear(lastCards);
    private final JLabel summary = new JLabel(" ");
    private final SqlEditor preview = new SqlEditor();
    private final JPanel taskList = new Column();
    private final JLabel outcome = new JLabel(" ");
    private final FButton openPdf = new FButton("PDF öffnen");
    private final FButton copyPassword = new FButton("Passwort kopieren");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton undo = new FButton("Wieder entfernen");
    // Fuß
    private final JLabel message = new JLabel(" ");
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Weiter");

    private transient OraSession session;
    private transient SqlRunner runner;
    private String sessionProfile;
    private transient UserCatalog catalog;
    private transient UserCatalog.Copy copy;
    private transient UserCreator creator;
    private transient AccessFolder folder;
    private boolean busy;
    private boolean started;
    private boolean finished;
    private boolean closed;

    /**
     * @param preferred Id des DBA-Profils zur Vorbelegung oder {@code null}
     */
    public UserWizard(ConnectionManager manager, Host host, String preferred) {
        super(new BorderLayout());
        this.manager = manager;
        this.host = host;
        String saved = host.setting(FOLDER, "");
        File project = AccessFolder.findProject();
        folder = new AccessFolder(!saved.isEmpty() ? new File(saved) : project != null ? new File(project, AccessFolder.NAME)
                : new File(com.dan.oradev.store.AppPaths.dataDir(), AccessFolder.NAME));
        build();
        fillProfiles(preferred);
        password.setText(new String(PasswordMaker.create()));
        afterStep();
    }

    /** Zeigt den Wizard als Dialog; kehrt zurück, wenn er geschlossen ist. */
    public static void show(Window owner, ConnectionManager manager, Host host, String preferred) {
        final UserWizard w = new UserWizard(manager, host, preferred);
        final FDialog dialog = new FDialog(owner, "Neuer Benutzer", true) {
            private static final long serialVersionUID = 1L;

            @Override
            public void dispose() {
                // auch das Kreuz oben fragt nach, wenn der Benutzer erst halb angelegt ist
                if (w.mayClose()) {
                    super.dispose();
                }
            }
        };
        dialog.setLogoType(FIconType.DATABASE);
        w.close = dialog::dispose;
        dialog.getComponentPane().setLayout(new BorderLayout());
        dialog.getComponentPane().add(w, BorderLayout.CENTER);
        dialog.setComponentPaneColor(FTheme.getInstance().getBackground());
        dialog.setPreferredDialogSize(new Dimension(880, 720));
        Faerber.faerbe(dialog.getRootPane());
        w.paintTheme();
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        w.dispose();
        if (w.finished) {
            host.created(w.creator, w.creator.getPlan().claudeInfo);
        }
    }

    /** Schließt die eigene Sitzung und löscht die Passwörter aus dem Speicher; läuft noch etwas, danach. */
    public void dispose() {
        closed = true;
        if (busy) {
            return;
        }
        closeSession();
        if (creator != null) {
            Arrays.fill(creator.getPlan().password, '\0');
        }
        password.setText("");
        pdfPassword.setText("");
    }

    private void closeSession() {
        final OraSession s = session;
        final SqlRunner r = runner;
        session = null;
        runner = null;
        sessionProfile = null;
        if (r != null) {
            r.shutdown();
        }
        if (s != null) {
            Thread t = new Thread(() -> {
                try {
                    s.getConnection().close();
                } catch (Exception ex) {
                    // beim Schließen gibt es nichts mehr zu retten
                }
            }, "oradev-benutzer-schliessen");
            t.setDaemon(true);
            t.start();
        }
    }

    // ------------------------------------------------------------------ Vorbelegung

    private void fillProfiles(String preferred) {
        List<ConnectionProfile> rest = new ArrayList<ConnectionProfile>();
        for (ConnectionProfile p : host.profiles()) {
            (p.isDba() ? dbaProfiles : rest).add(p);
        }
        dbaProfiles.addAll(rest);
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        int at = 0;
        for (int i = 0; i < dbaProfiles.size(); i++) {
            ConnectionProfile p = dbaProfiles.get(i);
            m.addElement(p.getName() + "  ·  " + p.shortLabel());
            if (p.getId().equals(preferred)) {
                at = i;
            }
        }
        dbaBox.setModel(m);
        if (!dbaProfiles.isEmpty()) {
            dbaBox.setSelectedIndex(at);
        }
    }

    /** Nach dem Lesen der Datenbank: Auswahllisten füllen, getroffene Wahl nach Möglichkeit behalten. */
    private void fillFromCatalog() {
        String user = userName();
        // Oracle-Profile
        Object before = profileNames.isEmpty() ? null : profileNames.get(Math.max(0, profileBox.getSelectedIndex()));
        profileNames.clear();
        DefaultComboBoxModel<Object> pm = new DefaultComboBoxModel<Object>();
        for (Map.Entry<String, String> e : catalog.getProfiles().entrySet()) {
            profileNames.add(e.getKey());
            pm.addElement(e.getKey() + " – " + life(e.getValue()));
        }
        if (!catalog.getProfiles().containsKey(UserCatalog.APP_PROFILE)) {
            profileNames.add(UserCatalog.APP_PROFILE);
            pm.addElement(UserCatalog.APP_PROFILE + " – kein Ablauf (wird angelegt)");
        }
        profileBox.setModel(pm);
        profileBox.setSelectedIndex(Math.max(0, profileNames.indexOf(before)));
        // Speicherplatz
        Object ts = tablespaceBox.getSelectedItem();
        DefaultComboBoxModel<Object> tm = new DefaultComboBoxModel<Object>();
        for (String t : catalog.getTablespaces()) {
            tm.addElement(t);
        }
        tm.addElement(NEW_TABLESPACE);
        tablespaceBox.setModel(tm);
        tablespaceBox.setSelectedItem(ts != null && tm.getIndexOf(ts) >= 0 ? ts : catalog.getDefaultTablespace());
        if (tablespaceName.getText().trim().isEmpty() || tablespaceName.getText().endsWith("_DATA")) {
            tablespaceName.setText(user + "_DATA");
        }
        DefaultComboBoxModel<Object> temp = new DefaultComboBoxModel<Object>();
        for (String t : catalog.getTemporary()) {
            temp.addElement(t);
        }
        tempBox.setModel(temp);
        tempBox.setSelectedItem(catalog.getTempTablespace());
        // Rechte
        DefaultComboBoxModel<Object> like = new DefaultComboBoxModel<Object>();
        DefaultComboBoxModel<Object> read = new DefaultComboBoxModel<Object>();
        read.addElement(NO_SCHEMA);
        for (String u : catalog.getUsers()) {
            like.addElement(u);
            read.addElement(u);
        }
        likeBox.setModel(like);
        readBox.setModel(read);
        copy = null;
        showRights();
        if (connectionName.getText().trim().isEmpty()) {
            connectionName.setText(user);
        }
        updateTablespace();
        updateProfileHint();
    }

    private static String life(String days) {
        return days == null || "UNLIMITED".equals(days) ? "kein Ablauf" : "Passwort läuft nach " + days + " Tagen ab";
    }

    private String userName() {
        return name.getText().trim().toUpperCase(Locale.ROOT);
    }

    private UserRights.Template template() {
        return (UserRights.Template) templateBox.getSelectedItem();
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
                String p = PasswordMaker.problem(password.getText().toCharArray(), userName());
                if (p != null) {
                    say(p, ERR);
                } else {
                    forward();
                }
                break;
            case 2:
                leaveSpace();
                break;
            case 3:
                leaveRights();
                break;
            case 4:
                leaveStorage();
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
        String form = UserCatalog.nameForm(userName());
        if (form != null) {
            say(form, ERR);
            return;
        }
        final ConnectionProfile p = dbaProfiles.get(i);
        if (session != null && p.getId().equals(sessionProfile)) {
            readCatalog();
            return;
        }
        final char[] pw = host.password(SwingUtilities.getWindowAncestor(this), p);
        if (pw == null || pw.length == 0) {
            say("Ohne Passwort für " + p.getName() + " geht es nicht weiter.", WARN);
            return;
        }
        closeSession();
        begin("Verbinde mit " + p.shortLabel() + " …");
        new SwingWorker<OraSession, Void>() {
            @Override
            protected OraSession doInBackground() throws Exception {
                try {
                    return manager.openPrivate(p, pw);
                } finally {
                    Arrays.fill(pw, '\0');
                }
            }

            @Override
            protected void done() {
                try {
                    session = get();
                    runner = new SqlRunner(session);
                    sessionProfile = p.getId();
                    end();
                    if (!closed) {
                        readCatalog();
                    }
                } catch (Exception ex) {
                    end();
                    say("Anmeldung gescheitert: " + ConnectionManager.describeError(ex.getCause() != null ? ex.getCause() : ex), ERR);
                }
            }
        }.execute();
    }

    private void readCatalog() {
        work("Lese Benutzer, Tablespaces und Rollen …", con -> UserCatalog.read(con), c -> {
            catalog = c;
            if (c.isRoot()) {
                say("Diese Verbindung steht im CDB-Root. Bitte eine auf die PDB nehmen, z. B. mit dem Dienst PDBORCL.", ERR);
                return;
            }
            String problem = c.nameProblem(userName());
            if (problem != null) {
                say(problem, ERR);
                return;
            }
            fillFromCatalog();
            forward();
        }, text -> text.contains("ORA-00942") ? "Dieser Benutzer darf die DBA-Sichten nicht lesen. Bitte SYSTEM oder SYS (Rolle SYSDBA) nehmen." : text);
    }

    private boolean newTablespaceChosen() {
        return NEW_TABLESPACE.equals(tablespaceBox.getSelectedItem());
    }

    private String chosenTablespace() {
        return newTablespaceChosen() ? tablespaceName.getText().trim().toUpperCase(Locale.ROOT) : String.valueOf(tablespaceBox.getSelectedItem());
    }

    private void leaveSpace() {
        if (newTablespaceChosen()) {
            String t = chosenTablespace();
            if (!t.matches("[A-Z][A-Z0-9_$#]*") || t.length() > 30) {
                say("Der Tablespace braucht einen Namen aus A–Z, 0–9 und _, höchstens 30 Zeichen.", ERR);
                return;
            }
            if (catalog.hasTablespace(t)) {
                say("Den Tablespace " + t + " gibt es schon – oben auswählen oder anders nennen.", ERR);
                return;
            }
        }
        forward();
    }

    private void leaveRights() {
        if (template() == UserRights.Template.LIKE && copy == null) {
            say("Erst einen Benutzer wählen, dessen Rechte übernommen werden.", ERR);
            return;
        }
        for (Map.Entry<UserRights.Item, FCheckBox> e : boxes.entrySet()) {
            if (e.getValue().isSelected() && (e.getKey().getKey().equals("CREATE SESSION") || e.getKey().getGroup() == UserRights.Group.ROLES)) {
                forward();
                return;
            }
        }
        say("Ohne CREATE SESSION und ohne eine der Rollen könnte sich " + userName() + " nicht anmelden.", ERR);
    }

    private void leaveStorage() {
        if (connectionBox.isSelected()) {
            String n = connectionName.getText().trim();
            if (n.isEmpty()) {
                say("Die Verbindung braucht einen Namen.", ERR);
                return;
            }
            if (host.isNameTaken(n)) {
                say("Eine Verbindung „" + n + "“ gibt es schon.", ERR);
                return;
            }
        }
        if (protectBox.isSelected() && pdfPassword.getPassword().length < 6) {
            say("Das Kennwort für das PDF braucht mindestens 6 Zeichen.", ERR);
            return;
        }
        checkFolder(() -> {
            if (folderKind == AccessFolder.State.VISIBLE) {
                say("Git nähme das PDF mit. Erst den Ordner in .gitignore eintragen oder einen anderen wählen.", ERR);
                return;
            }
            creator = new UserCreator(plan(), folder, host, System.currentTimeMillis());
            showSummary();
            forward();
        });
    }

    private transient AccessFolder.State folderKind;

    /** Fragt im Hintergrund, ob Git den Ordner ausblendet (das kann einen Aufruf von Git kosten). */
    private void checkFolder(final Runnable then) {
        final AccessFolder f = folder;
        begin("Prüfe den Ordner …");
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
                folderKind = s;
                showFolder();
                end();
                say(" ", null);
                if (then != null) {
                    then.run();
                }
            }
        }.execute();
    }

    private void showFolder() {
        folderLabel.setText(folder.getDir().getPath());
        folderLabel.setToolTipText(folder.getDir().getPath());
        ignoreButton.setVisible(folderKind == AccessFolder.State.VISIBLE);
        if (folderKind == null) {
            folderState.setText(" ");
        } else if (folderKind == AccessFolder.State.IGNORED) {
            folderState.setText("✓ Git blendet den Ordner aus; das Passwort kommt nicht ins Repository");
            folderState.setForeground(OK);
        } else if (folderKind == AccessFolder.State.NO_GIT) {
            folderState.setText("✓ Der Ordner liegt in keinem Git-Repository");
            folderState.setForeground(OK);
        } else {
            folderState.setText("Git nähme den Inhalt mit – so schreibt der Wizard dort nichts");
            folderState.setForeground(WARN);
        }
    }

    /** Baut den Plan aus den Eingaben. */
    UserPlan plan() {
        ConnectionProfile d = session.getProfile();
        UserPlan p = new UserPlan();
        p.name = userName();
        p.purpose = purpose.getText().trim();
        p.password = password.getText().toCharArray();
        p.profile = profileNames.get(Math.max(0, profileBox.getSelectedIndex()));
        p.createProfile = !catalog.getProfiles().containsKey(p.profile);
        p.tablespace = chosenTablespace();
        p.createTablespace = newTablespaceChosen();
        p.dataFile = p.createTablespace ? catalog.dataFile(p.tablespace) : "";
        p.maxGb = number(maxBox, 4);
        p.quotaMb = quotaBox.getSelectedIndex() == 0 ? UserPlan.UNLIMITED : quotaBox.getSelectedIndex() == quotaBox.getItemCount() - 1 ? 0
                : number(quotaBox, 500);
        p.temp = String.valueOf(tempBox.getSelectedItem());
        for (Map.Entry<UserRights.Item, FCheckBox> e : boxes.entrySet()) {
            if (e.getValue().isSelected() && e.getKey().isAvailable()) {
                p.rights.add(e.getKey());
            }
        }
        p.readFrom = readBox.getSelectedIndex() > 0 ? String.valueOf(readBox.getSelectedItem()) : null;
        p.connection = connectionBox.isSelected();
        p.connectionName = p.connection ? connectionName.getText().trim() : p.name;
        p.colorHex = ConnectionForm.TAG_COLORS[Math.max(0, colorBox.getSelectedIndex())];
        p.claudeInfo = p.connection && claudeBox.isSelected();
        p.pdfPassword = protectBox.isSelected() ? pdfPassword.getPassword() : null;
        p.host = d.getHost();
        p.port = d.getPort();
        p.service = d.getService();
        p.sid = d.isSid();
        p.container = catalog.getContainer();
        p.dba = catalog.getDba();
        return p;
    }

    private static int number(FComboBox box, int def) {
        String digits = String.valueOf(box.getSelectedItem()).replaceAll("[^0-9]", "");
        return digits.isEmpty() ? def : Integer.parseInt(digits);
    }

    private void showSummary() {
        UserPlan p = creator.getPlan();
        int grants = 0;
        for (UserPlan.Stmt s : p.statements()) {
            grants += s.getKind() == UserPlan.Kind.GRANT ? 1 : 0;
        }
        summary.setText("<html><b>" + html(p.name) + "</b> in " + html(p.container) + " · Tablespace " + html(p.tablespace) + ", Quota "
                + p.quotaText() + " · " + grants + (grants == 1 ? " Recht" : " Rechte") + " · PDF in " + html(folder.getDir().getName())
                + (p.pdfPassword == null ? "" : ", mit Kennwort") + (p.connection ? " · Verbindung „" + html(p.connectionName) + "“" : "")
                + "<br>Erst „Anlegen“ führt das aus. *** steht für das Passwort.</html>");
        preview.setText(p.script(System.currentTimeMillis()));
        preview.setCaretPosition(0);
        lastCards.show(last, "plan");
    }

    // ------------------------------------------------------------------ Anlegen

    private void create() {
        started = true;
        lastCards.show(last, "lauf");
        showTasks();
        final UserCreator c = creator;
        work("Lege " + c.getPlan().getName() + " an …", con -> c.run(con, () -> SwingUtilities.invokeLater(this::showTasks)), done -> {
            finished = done;
            showTasks();
            if (done) {
                host.status("Benutzer " + c.getPlan().getName() + " angelegt" + (c.getPdf() == null ? "" : " · " + c.getPdf().getName()));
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
        final UserCreator c = creator;
        work("Entferne " + c.getPlan().getName() + " wieder …", c::undo, text -> {
            started = false;
            finished = false;
            showSummary();
            afterStep();
            say(text + " Mit „Zurück“ lässt sich der Plan ändern.", null);
        }, text -> text);
    }

    private void showTasks() {
        if (creator == null) {
            return;
        }
        FTheme th = FTheme.getInstance();
        taskList.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        Component current = null;
        for (UserCreator.Task t : creator.getTasks()) {
            JLabel mark = new JLabel(mark(t.getState()));
            mark.setForeground(color(t.getState()));
            mark.setFont(th.getFont(FFontRole.BODY).deriveFont(Font.BOLD));
            JLabel label = text(t.getLabel(), false);
            label.setForeground(t.getState() == UserCreator.State.OPEN ? th.getTextMuted() : th.getText());
            JLabel detail = small(t.getDetail().isEmpty() ? " " : t.getState() == UserCreator.State.FAILED
                    ? "<html><body style='width:330px'>" + html(t.getDetail()) + "</body></html>" : t.getDetail());
            detail.setForeground(t.getState() == UserCreator.State.FAILED ? ERR : th.getTextMuted());
            c.gridx = 0;
            c.weightx = 0;
            c.insets = new Insets(4, 4, 4, 10);
            taskList.add(mark, c);
            c.gridx = 1;
            c.insets = new Insets(4, 0, 4, 18);
            taskList.add(label, c);
            c.gridx = 2;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            taskList.add(detail, c);
            c.fill = GridBagConstraints.NONE;
            c.gridy++;
            if (t.getState() == UserCreator.State.RUNNING || t.getState() == UserCreator.State.FAILED) {
                current = label;
            }
        }
        c.gridx = 0;
        c.weightx = 0;
        c.weighty = 1;
        taskList.add(clear(new BorderLayout()), c);
        UserCreator.Task bad = creator.failed();
        if (finished) {
            outcome.setText(creator.getPlan().getName() + " ist angelegt." + (creator.getPdf() == null
                    ? " Es gibt kein PDF – das Passwort jetzt notieren: " + new String(creator.getPlan().password) : " Die Zugangsdaten stehen in „"
                    + creator.getPdf().getName() + "“."));
            outcome.setForeground(creator.getPdf() == null ? WARN : OK);
        } else if (bad != null) {
            outcome.setText(creator.isUserCreated() ? "Angehalten. " + creator.getPlan().getName() + " gibt es schon, aber noch nicht vollständig."
                    : "Angehalten. Der Benutzer ist noch nicht angelegt.");
            outcome.setForeground(WARN);
        } else {
            outcome.setText(" ");
        }
        openPdf.setVisible(finished && creator.getPdf() != null);
        copyPassword.setVisible(finished || creator.isUserCreated());
        skip.setVisible(bad != null && bad.isSkippable());
        undo.setVisible(bad != null);
        afterStep();
        taskList.revalidate();
        taskList.repaint();
        if (current instanceof JComponent) {
            final JComponent j = (JComponent) current;
            SwingUtilities.invokeLater(() -> j.scrollRectToVisible(new java.awt.Rectangle(0, 0, 10, j.getHeight() + 40)));
        }
    }

    private static String mark(UserCreator.State s) {
        return s == UserCreator.State.DONE ? "✓" : s == UserCreator.State.FAILED ? "✗" : s == UserCreator.State.SKIPPED ? "–"
                : s == UserCreator.State.RUNNING ? "▸" : "·";
    }

    private static Color color(UserCreator.State s) {
        return s == UserCreator.State.DONE ? OK : s == UserCreator.State.FAILED ? ERR : s == UserCreator.State.RUNNING ? WARN
                : FTheme.getInstance().getTextMuted();
    }

    /** Darf das Fenster zu? Nicht mitten im Anlegen; bei einem halb angelegten Benutzer nur nach Rückfrage. */
    boolean mayClose() {
        if (!started || finished || closed) {
            return true;
        }
        if (busy) {
            say("Bitte warten, bis der laufende Schritt fertig ist.", WARN);
            return false;
        }
        return creator == null || !creator.isUserCreated() || FOptionPane.showConfirmDialog(this, creator.getPlan().getName()
                + " ist angelegt, aber nicht vollständig.\nTrotzdem schließen? Der Benutzer bleibt dann so in der Datenbank.",
                "Neuer Benutzer", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    // ------------------------------------------------------------------ Hintergrund

    private interface Job<T> {
        T run(java.sql.Connection con) throws Exception;
    }

    private <T> void work(String what, final Job<T> job, final Consumer<T> then, final java.util.function.UnaryOperator<String> error) {
        if (runner == null) {
            say("Die DBA-Verbindung ist geschlossen.", ERR);
            return;
        }
        begin(what);
        runner.work((con, watch) -> job.run(con), false, new SqlRunner.WorkCallback<T>() {
            @Override
            public void done(T value) {
                end();
                say(" ", null);
                if (!closed) {
                    then.accept(value);
                }
                afterStep();
            }

            @Override
            public void failed(OraError e) {
                end();
                say(error.apply(e.firstLine()), ERR);
                afterStep();
            }
        });
    }

    private void begin(String what) {
        busy = true;
        say(what, null);
        afterStep();
    }

    private void end() {
        busy = false;
        if (closed) {
            dispose();
        }
        afterStep();
    }

    private void say(String text, Color color) {
        message.setText(text == null || text.isEmpty() ? " " : text);
        message.setToolTipText(color == null ? null : text);
        message.setForeground(color == null ? FTheme.getInstance().getTextMuted() : color);
    }

    private void afterStep() {
        int i = model.getCurrentIndex();
        back.setEnabled(!busy && !started && i > 0);
        next.setEnabled(!busy);
        next.setText(i < STEPS.length - 1 ? "Weiter" : finished ? "Fertig" : creator != null && creator.failed() != null ? "Nochmal versuchen" : "Anlegen");
        cancel.setVisible(!finished);
        cancel.setText(started ? "Schließen" : "Abbrechen");
        skip.setEnabled(!busy);
        undo.setEnabled(!busy);
        if (i == 4 && folderKind == null && !busy) {
            checkFolder(null);
        }
    }

    // ------------------------------------------------------------------ Kopplungen

    private void updateTablespace() {
        newTablespace.setVisible(newTablespaceChosen());
        if (catalog != null && newTablespaceChosen()) {
            fileHint.setText("Beginnt mit 100 MB und wächst. Datei: " + catalog.dataFileText(chosenTablespace()));
        }
        revalidate();
    }

    private void updateProfileHint() {
        int i = profileBox.getSelectedIndex();
        if (catalog == null || i < 0 || i >= profileNames.size()) {
            return;
        }
        String days = catalog.getProfiles().get(profileNames.get(i));
        boolean expires = days != null && !"UNLIMITED".equals(days);
        profileHint.setText(expires ? "Nach " + days + " Tagen verlangt Oracle ein neues Passwort; eine gespeicherte Verbindung scheitert dann."
                : "Das Passwort gilt, bis du es änderst.");
        profileHint.setForeground(expires ? WARN : FTheme.getInstance().getTextMuted());
    }

    private void templateChosen() {
        boolean like = template() == UserRights.Template.LIKE;
        likeBox.setVisible(like);
        likeHint.setText(" ");
        if (template() == UserRights.Template.READER) {
            quotaBox.setSelectedIndex(quotaBox.getItemCount() - 1);
            say("Nur lesen: Die Quota steht jetzt auf „keine Quota“. Unten das Schema wählen, das gelesen wird.", null);
        } else {
            say(" ", null);
        }
        copy = null;
        if (like) {
            likeChosen();
        } else {
            showRights();
        }
    }

    private void likeChosen() {
        final String user = likeBox.getSelectedItem() == null ? null : String.valueOf(likeBox.getSelectedItem());
        if (user == null || template() != UserRights.Template.LIKE || busy) {
            return;
        }
        work("Lese die Rechte von " + user + " …", con -> UserCatalog.copy(con, user), c -> {
            copy = c;
            likeHint.setText(c.getSkipped().isEmpty() ? "Alle Rechte von " + user + " übernommen"
                    : "Bewusst weggelassen: " + String.join(", ", c.getSkipped()));
            likeHint.setForeground(c.getSkipped().isEmpty() ? FTheme.getInstance().getTextMuted() : WARN);
            likeHint.setToolTipText(likeHint.getText());
            showRights();
        }, text -> text);
    }

    private void showRights() {
        if (catalog == null) {
            return;
        }
        FTheme th = FTheme.getInstance();
        Set<String> on = UserRights.preset(template(), copy);
        boxes.clear();
        rightsList.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.WEST;
        UserRights.Group group = null;
        for (UserRights.Item it : UserRights.of(catalog, copy).getItems()) {
            if (it.getGroup() != group) {
                group = it.getGroup();
                JLabel head = text(group.getLabel(), true);
                c.gridx = 0;
                c.gridwidth = 2;
                c.insets = new Insets(c.gridy == 0 ? 0 : 10, 0, 4, 0);
                rightsList.add(head, c);
                c.gridy++;
                c.gridwidth = 1;
            }
            FCheckBox box = new FCheckBox(it.getLabel());
            box.setSelected(it.isAvailable() && on.contains(it.getKey()));
            box.setEnabled(it.isAvailable());
            boxes.put(it, box);
            JLabel hint = small(it.getHint());
            hint.setForeground(it.isAvailable() && !it.getHint().startsWith("enthält auch") ? th.getTextMuted() : WARN);
            hint.setToolTipText(it.getHint());
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(0, 8, 1, 16);
            rightsList.add(box, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, 0, 1, 0);
            rightsList.add(hint, c);
            c.gridy++;
        }
        c.gridx = 0;
        c.weightx = 0;
        c.weighty = 1;
        rightsList.add(clear(new BorderLayout()), c);
        rightsList.revalidate();
        rightsList.repaint();
    }

    private void updateConnection() {
        boolean on = connectionBox.isSelected();
        connectionName.setEnabled(on);
        colorBox.setEnabled(on);
        claudeBox.setEnabled(on);
        if (!on) {
            claudeBox.setSelected(false);
        }
    }

    // ------------------------------------------------------------------ Aufbau

    private static FTextfield field(String label) {
        FTextfield f = new FTextfield();
        f.setLabelText(label);
        return f;
    }

    private static JLabel small(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        l.setForeground(FTheme.getInstance().getTextMuted());
        return l;
    }

    private static JPanel clear(java.awt.LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    private static String html(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Liste im Rollbereich, so breit wie dieser: gerollt wird nur nach unten. */
    private static final class Column extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;

        Column() {
            super(new GridBagLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return 18; }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return Math.max(18, r.height - 18); }

        @Override
        public boolean getScrollableTracksViewportWidth() { return true; }

        @Override
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static JLabel text(String t, boolean bold) {
        JLabel l = new JLabel(t);
        Font f = FTheme.getInstance().getFont(FFontRole.BODY);
        l.setFont(bold ? f.deriveFont(Font.BOLD) : f);
        l.setForeground(FTheme.getInstance().getText());
        return l;
    }

    /** Eine Seite aus Zeilen; am Ende bleibt Luft. */
    private static final class Page {
        final JPanel panel = clear(new GridBagLayout());
        private final GridBagConstraints c = new GridBagConstraints();

        Page() {
            panel.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
            c.gridx = 0;
            c.gridy = 0;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.anchor = GridBagConstraints.NORTHWEST;
        }

        Page head(String text) {
            return add(text(text, true), c.gridy == 0 ? 0 : 16, 6);
        }

        Page add(JComponent x, int above, int below) {
            c.insets = new Insets(above, 0, below, 0);
            panel.add(x, c);
            c.gridy++;
            return this;
        }

        JPanel done() {
            c.weighty = 1;
            c.fill = GridBagConstraints.BOTH;
            panel.add(clear(new BorderLayout()), c);
            return panel;
        }
    }

    private static JPanel pair(JComponent left, JComponent right) {
        JPanel p = clear(new BorderLayout(12, 0));
        p.add(left, BorderLayout.CENTER);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    private void build() {
        setOpaque(true);
        setBackground(FTheme.getInstance().getBackground());
        setBorder(BorderFactory.createEmptyBorder(14, 22, 16, 22));

        JPanel one = new Page().head("Wer legt an?").add(dbaBox, 0, 4)
                .add(small("Ein DBA auf der Datenbank, in der der Benutzer entstehen soll. Der Wizard öffnet dafür eine eigene Sitzung."), 0, 0)
                .head("Wer entsteht?").add(name, 0, 4)
                .add(small("Wird großgeschrieben. Rollen und Benutzer teilen sich die Namen; ob er frei ist, prüft „Weiter“."), 0, 10)
                .add(purpose, 0, 0).done();

        generate.setVariant(FButtonVariant.GHOST);
        password.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 15));
        JPanel two = new Page().head("Passwort").add(pair(password, generate), 0, 4)
                .add(small("Vorgeschlagen: 20 zufällige Zeichen ohne 0, O, 1, l und I, damit es sich abtippen lässt. Eigene gehen auch (8 bis 30)."), 0, 0)
                .head("Wie lange gilt es?").add(profileBox, 0, 4).add(profileHint, 0, 0).done();

        newTablespace.add(pair(tablespaceName, maxBox), BorderLayout.CENTER);
        newTablespace.add(fileHint, BorderLayout.SOUTH);
        maxBox.setSelectedIndex(1);
        maxBox.setPreferredSize(new Dimension(170, 54));
        colorBox.setPreferredSize(new Dimension(170, 54));
        JPanel three = new Page().head("Standard-Tablespace").add(tablespaceBox, 0, 4)
                .add(small("Hier landen Tabellen und Indizes. SYSTEM und SYSAUX stehen nicht zur Wahl."), 0, 6).add(newTablespace, 4, 4)
                .head("Quota").add(quotaBox, 0, 4).add(small("Wie viel Platz er dort belegen darf. Ohne Quota endet das erste INSERT mit ORA-01950."), 0, 0)
                .head("Temporärer Tablespace").add(tempBox, 0, 0).done();

        JPanel four = clear(new BorderLayout(0, 8));
        four.setBorder(BorderFactory.createEmptyBorder(14, 2, 0, 2));
        JPanel top = clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 4, 10);
        top.add(text("Vorlage", true), c);
        c.weightx = 1;
        top.add(templateBox, c);
        top.add(likeBox, c);
        c.gridy = 1;
        c.gridx = 1;
        c.gridwidth = 2;
        top.add(likeHint, c);
        four.add(top, BorderLayout.NORTH);
        FScrollPane scroll = new FScrollPane(rightsList);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        four.add(scroll, BorderLayout.CENTER);
        JPanel read = clear(new BorderLayout(10, 0));
        read.add(text("Liest Tabellen und Views von", true), BorderLayout.WEST);
        read.add(readBox, BorderLayout.CENTER);
        four.add(read, BorderLayout.SOUTH);
        likeBox.setVisible(false);

        folderButton.setVariant(FButtonVariant.GHOST);
        ignoreButton.setVariant(FButtonVariant.PRIMARY);
        ignoreButton.setVisible(false);
        pdfPassword.setLabelText("Kennwort zum Öffnen des PDFs");
        pdfPassword.setEnabled(false);
        JPanel buttons = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(ignoreButton);
        buttons.add(folderButton);
        JPanel five = new Page().head("Verbindung").add(connectionBox, 0, 6).add(pair(connectionName, colorBox), 0, 4)
                .add(small("Das Passwort liegt dann verschlüsselt im Windows-Tresor (DPAPI). Ohne Häkchen bleibt im Programm nichts zurück."), 0, 6)
                .add(claudeBox, 0, 0)
                .head("PDF mit den Zugangsdaten").add(pair(folderLabel, buttons), 0, 2).add(folderState, 0, 8)
                .add(protectBox, 0, 6).add(pdfPassword, 0, 4)
                .add(small("Im PDF steht das Passwort lesbar. .gitignore schützt vor Git, nicht vor Sicherungen und Cloud-Ordnern."), 0, 0).done();
        connectionBox.setSelected(true);

        preview.setEditable(false);
        JPanel planCard = clear(new BorderLayout(0, 10));
        planCard.add(summary, BorderLayout.NORTH);
        planCard.add(preview, BorderLayout.CENTER);
        JPanel runCard = clear(new BorderLayout(0, 10));
        FScrollPane tasks = new FScrollPane(taskList);
        tasks.setBorder(BorderFactory.createEmptyBorder());
        tasks.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        runCard.add(tasks, BorderLayout.CENTER);
        JPanel south = clear(new BorderLayout(0, 8));
        south.add(outcome, BorderLayout.NORTH);
        JPanel actions = clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        openPdf.setVariant(FButtonVariant.PRIMARY);
        for (FButton b : new FButton[] {copyPassword, skip, undo}) {
            b.setVariant(FButtonVariant.GHOST);
        }
        for (FButton b : new FButton[] {openPdf, copyPassword, skip, undo}) {
            b.setVisible(false);
            actions.add(b);
        }
        south.add(actions, BorderLayout.CENTER);
        runCard.add(south, BorderLayout.SOUTH);
        last.setBorder(BorderFactory.createEmptyBorder(16, 2, 0, 2));
        last.add(planCard, "plan");
        last.add(runCard, "lauf");

        JComponent[] pages = {one, two, three, four, five, last};
        for (int i = 0; i < STEPS.length; i++) {
            model.addStep(new FWizardStep(STEPS[i], pages[i]));
        }
        wizard.setModel(model);
        wizard.setAnimated(false);
        hideOwnButtons(wizard);
        add(wizard, BorderLayout.CENTER);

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

        next.addActionListener(e -> next());
        back.addActionListener(e -> back());
        cancel.addActionListener(e -> close.run());
        name.addActionListener(e -> next());
        purpose.addActionListener(e -> next());
        password.addActionListener(e -> next());
        generate.addActionListener(e -> password.setText(new String(PasswordMaker.create())));
        profileBox.addActionListener(e -> updateProfileHint());
        tablespaceBox.addActionListener(e -> updateTablespace());
        tablespaceName.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) { updateTablespace(); }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) { updateTablespace(); }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) { updateTablespace(); }
        });
        templateBox.addActionListener(e -> templateChosen());
        likeBox.addActionListener(e -> likeChosen());
        connectionBox.addActionListener(e -> updateConnection());
        protectBox.addActionListener(e -> pdfPassword.setEnabled(protectBox.isSelected()));
        folderButton.addActionListener(e -> {
            File f = host.chooseFolder(this, folder.getDir());
            if (f != null) {
                folder = new AccessFolder(f);
                host.putSetting(FOLDER, folder.getDir().getPath());
                checkFolder(null);
            }
        });
        ignoreButton.addActionListener(e -> {
            try {
                folder.addRule();
                checkFolder(null);
            } catch (java.io.IOException ex) {
                say(ConnectionManager.describeError(ex), ERR);
            }
        });
        openPdf.addActionListener(e -> host.openFile(creator.getPdf()));
        copyPassword.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(new String(creator.getPlan().password)), null);
            say("Das Passwort liegt in der Zwischenablage.", null);
        });
        skip.addActionListener(e -> skipFailed());
        undo.addActionListener(e -> undoAll());
        updateConnection();
        paintTheme();
    }

    /** Die Schalterzeile von {@link FWizard} selbst: Hier fragt „Weiter“ erst die Datenbank. */
    private static void hideOwnButtons(FWizard w) {
        for (Component x : w.getComponents()) {
            if (x instanceof Container && hasButton((Container) x)) {
                x.setVisible(false);
                return;
            }
        }
    }

    private static boolean hasButton(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof FButton && ("Weiter".equals(((FButton) k).getText()) || "Zurück".equals(((FButton) k).getText()))
                    || k instanceof Container && hasButton((Container) k)) {
                return true;
            }
        }
        return false;
    }

    private void paintTheme() {
        FTheme th = FTheme.getInstance();
        setBackground(th.getBackground());
        summary.setForeground(th.getText());
        folderLabel.setForeground(th.getText());
        folderLabel.setFont(th.getFont(FFontRole.BODY));
        summary.setFont(th.getFont(FFontRole.BODY));
        message.setFont(th.getFont(FFontRole.CAPTION));
        outcome.setFont(th.getFont(FFontRole.BODY).deriveFont(Font.BOLD));
    }

    // ------------------------------------------------------------------ Test-Haken

    public int getStep() { return model.getCurrentIndex(); }
    public boolean isBusy() { return busy; }
    public boolean isFinished() { return finished; }
    public String getMessage() { return message.getText(); }
    public String getOutcome() { return outcome.getText(); }
    public UserCreator getCreator() { return creator; }
    public UserCatalog getCatalog() { return catalog; }
    public FTextfield getNameField() { return name; }
    public FTextfield getPurposeField() { return purpose; }
    public FTextfield getPasswordField() { return password; }
    public FTextfield getTablespaceField() { return tablespaceName; }
    public FTextfield getConnectionField() { return connectionName; }
    public FComboBox getDbaBox() { return dbaBox; }
    public FComboBox getProfileBox() { return profileBox; }
    public FComboBox getTablespaceBox() { return tablespaceBox; }
    public FComboBox getQuotaBox() { return quotaBox; }
    public FComboBox getTemplateBox() { return templateBox; }
    public FComboBox getLikeBox() { return likeBox; }
    public FComboBox getReadBox() { return readBox; }
    public FCheckBox getConnectionBox() { return connectionBox; }
    public FCheckBox getClaudeBox() { return claudeBox; }
    public FCheckBox getProtectBox() { return protectBox; }
    public FPasswordfield getPdfPasswordField() { return pdfPassword; }
    public FButton getNextButton() { return next; }
    public FButton getBackButton() { return back; }
    public FButton getSkipButton() { return skip; }
    public FButton getUndoButton() { return undo; }
    public FButton getIgnoreButton() { return ignoreButton; }
    public FButton getOpenButton() { return openPdf; }
    public String getPreview() { return preview.getText(); }
    public String getFolderState() { return folderState.getText(); }
    public String getLikeHint() { return likeHint.getText(); }
    public void setCloser(Runnable r) { close = r; }

    /** Das Häkchen eines Rechts, z. B. {@code CREATE TABLE} oder {@code DB_MDSYS}; {@code null}, wenn es keins gibt. */
    public FCheckBox getBox(String key) {
        for (Map.Entry<UserRights.Item, FCheckBox> e : boxes.entrySet()) {
            if (e.getKey().getKey().equals(key)) {
                return e.getValue();
            }
        }
        return null;
    }
}
