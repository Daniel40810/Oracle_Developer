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
 * eigenen DBA-Sitzung und führt erst nach der Zusammenfassung etwas aus.
 */
public final class UserWizard extends WorkPanel {

    private static final long serialVersionUID = 1L;

    /** Was der Wizard und die übrigen Dialoge der Benutzerverwaltung vom Programm brauchen. */
    public interface Host extends UserCreator.Env {
        List<ConnectionProfile> profiles();

        /** Passwort eines Profils: gemerkt oder erfragt; {@code null} bei Abbruch. Läuft auf dem EDT. */
        char[] password(Window owner, ConnectionProfile profile);

        boolean isNameTaken(String connectionName);

        String setting(String key, String def);

        void putSetting(String key, String value);

        /** Ordner wählen; {@code null} bei Abbruch. */
        File chooseFolder(Component parent, File current);

        /** Den Ordner hinter einem Directory wählen; {@code null} bei Abbruch. */
        default File chooseFiles(Component parent, File current) {
            return chooseFolder(parent, current);
        }

        /** Eine Datei im zugehörigen Programm öffnen. */
        void openFile(File file);

        void status(String text);

        /** Der Benutzer ist angelegt; {@code claudeInfo}: danach verbinden und den Steckbrief erstellen. */
        void created(UserCreator run, boolean claudeInfo);

        /** Merkt sich das neue Passwort einer vorhandenen Verbindung. */
        default void updatePassword(ConnectionProfile profile, char[] password) throws Exception {
            throw new UnsupportedOperationException();
        }

        /** Ist diese Verbindung im Programm offen? */
        default boolean isConnected(ConnectionProfile profile) { return false; }

        /** Trennt eine offene Verbindung (offene Transaktion wird zurückgerollt). Synchron, nicht vom EDT. */
        default void disconnect(ConnectionProfile profile) { }

        /** An einem Benutzer hat sich etwas geändert: Baum und Cockpit auffrischen. */
        default void usersChanged() { }
    }

    /** Einstellung: von Hand gewählter Ordner für die PDFs. */
    public static final String FOLDER = "benutzer.ordner";
    /** Einstellung: der Ordner, unter dem die Datei-Ordner neuer Benutzer liegen. */
    public static final String FILES = "benutzer.dateien";

    private static final String[] STEPS = {"Ziel", "Passwort", "Speicherplatz", "Rechte", "Ablage", "Anlegen"};
    private static final String NEW_TABLESPACE = "Neuer Tablespace …";
    private static final String NO_SCHEMA = "keinem Schema";
    private static final String[] COLORS = {"Türkis", "Weinrot", "Messing", "Blau", "Grün", "Violett"};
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
    private final Check directoryBox = new Check("Einen Ordner für Dateien freigeben (Directory für BFILE)");
    private final Check directoryWrite = new Check("auch schreiben");
    private final FTextfield directoryName = field("Name des Directory");
    private final FTextfield directoryPath = field("Ordner auf dem Datenbank-Server");
    private final FButton directoryChoose = new FButton("Wählen …");
    private final JLabel directoryHint = small(" ");
    private final JPanel directory = clear(new BorderLayout(0, 4));
    private final JPanel newTablespace = clear(new BorderLayout(0, 4));
    // 4 Rechte
    private final FComboBox templateBox = new FComboBox(UserRights.Template.values());
    private final FComboBox likeBox = new FComboBox();
    private final FComboBox readBox = new FComboBox();
    private final JLabel likeHint = small(" ");
    private final JPanel rightsList = new Column();
    private final transient Map<UserRights.Item, Check> boxes = new LinkedHashMap<UserRights.Item, Check>();
    // 5 Ablage
    private final Check connectionBox = new Check("Verbindung dauerhaft in Oracle_Developer einrichten");
    private final FTextfield connectionName = field("Name der Verbindung");
    private final FComboBox colorBox = new FComboBox(COLORS);
    private final Check claudeBox = new Check("Danach verbinden und eine Claude-Info erstellen");
    private final FolderBox folderBox;
    private final Check protectBox = new Check("PDF mit einem Kennwort schützen");
    private final FPasswordfield pdfPassword = new FPasswordfield();
    // 6 Anlegen
    private final CardLayout lastCards = new CardLayout();
    private final JPanel last = clear(lastCards);
    private final JLabel summary = new JLabel(" ");
    private final SqlEditor preview = new SqlEditor();
    private final TaskList taskList = new TaskList();
    private final JLabel outcome = new JLabel(" ");
    private final FButton openPdf = new FButton("PDF öffnen");
    private final FButton copyPassword = new FButton("Passwort kopieren");
    private final FButton skip = new FButton("Schritt auslassen");
    private final FButton undo = new FButton("Wieder entfernen");
    // Fuß
    private final FButton cancel = new FButton("Abbrechen");
    private final FButton back = new FButton("Zurück");
    private final FButton next = new FButton("Weiter");

    private transient UserCatalog catalog;
    private transient UserCatalog.Copy copy;
    private transient UserCreator creator;
    private String suggestedPath;
    private boolean started;
    private boolean finished;

    /**
     * @param preferred Id des DBA-Profils zur Vorbelegung oder {@code null}
     */
    public UserWizard(ConnectionManager manager, Host host, String preferred) {
        super(manager, host);
        folderBox = new FolderBox(this);
        build();
        fillProfiles(preferred);
        password.setText(new String(PasswordMaker.create()));
        afterStep();
    }

    /** Zeigt den Wizard als Dialog; kehrt zurück, wenn er geschlossen ist. */
    public static void show(Window owner, ConnectionManager manager, Host host, String preferred) {
        final UserWizard w = new UserWizard(manager, host, preferred);
        w.showDialog(owner, "Neuer Benutzer", FIconType.DATABASE, new Dimension(880, 720));
        if (w.finished) {
            host.created(w.creator, w.creator.getPlan().claudeInfo);
        }
    }

    @Override
    void wipe() {
        if (creator != null) {
            Arrays.fill(creator.getPlan().password, '\0');
        }
        password.setText("");
        pdfPassword.setText("");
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
            m.addElement(label(p));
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
        if (directoryName.getText().trim().isEmpty() || directoryName.getText().endsWith("_DATEIEN")) {
            directoryName.setText(user + "_DATEIEN");
        }
        if (directoryPath.getText().trim().isEmpty() || directoryPath.getText().equals(suggestedPath)) {
            String base = host.setting(FILES, "C:\\OracleDaten");
            suggestedPath = base + (base.contains("/") ? "/" : "\\") + user;
            directoryPath.setText(suggestedPath);
        }
        updateTablespace();
        updateProfileHint();
        updateDirectory();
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
        connect(dbaProfiles.get(i), pw -> readCatalog());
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
        }, WorkPanel::needsDba);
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
        String problem = directoryBox.isSelected() ? directoryProblem() : null;
        if (problem != null) {
            say(problem, ERR);
            return;
        }
        forward();
    }

    private String chosenDirectory() {
        return directoryName.getText().trim().toUpperCase(Locale.ROOT);
    }

    /** Der Ordner ohne Schrägstrich am Ende. */
    private String chosenPath() {
        String p = directoryPath.getText().trim();
        return p.length() > 3 && (p.endsWith("\\") || p.endsWith("/")) ? p.substring(0, p.length() - 1) : p;
    }

    /** Was am Directory nicht geht; {@code null}, wenn es passt. */
    private String directoryProblem() {
        String d = chosenDirectory();
        if (!d.matches("[A-Z][A-Z0-9_$#]*") || d.length() > 30) {
            return "Das Directory braucht einen Namen aus A–Z, 0–9 und _, höchstens 30 Zeichen.";
        }
        if (catalog.hasDirectory(d)) {
            return "Ein Directory " + d + " gibt es schon – bitte anders nennen.";
        }
        String p = chosenPath();
        if (!p.matches("[A-Za-z]:\\\\[^\\\\/:*?\"<>|].*|/[^/].*|\\\\\\\\[^\\\\]+\\\\[^\\\\]+.*")) {
            return "Bitte einen vollständigen Pfad zu einem eigenen Ordner angeben, z. B. C:\\OracleDaten\\" + userName() + ".";
        }
        return p.indexOf('\'') >= 0 || p.contains("..") ? "Der Pfad darf weder ' noch .. enthalten." : null;
    }

    /** Läuft die Datenbank auf diesem Rechner? */
    private boolean local() {
        return session != null && isLocal(session.getProfile().getHost());
    }

    static boolean isLocal(String host) {
        String h = host == null ? "" : host.trim();
        if (h.isEmpty() || h.equalsIgnoreCase("localhost") || h.equals("127.0.0.1") || h.equals("::1") || h.equals("[::1]")) {
            return true;
        }
        String own = System.getenv("COMPUTERNAME");
        return own != null && h.equalsIgnoreCase(own);
    }

    private void updateDirectory() {
        boolean on = directoryBox.isSelected();
        directory.setVisible(on);
        directoryWrite.setVisible(on);
        directoryChoose.setVisible(local());
        directoryHint.setText(local() ? "Fehlt der Ordner, legt ihn der Wizard an und fragt Oracle, ob es ihn lesen kann. Am besten nicht unter C:\\Users."
                : "Der Pfad gilt auf " + (session == null ? "dem Server" : session.getProfile().getHost()) + "; dort muss der Ordner schon da sein.");
        revalidate();
    }

    private void leaveRights() {
        if (template() == UserRights.Template.LIKE && copy == null) {
            say("Erst einen Benutzer wählen, dessen Rechte übernommen werden.", ERR);
            return;
        }
        for (Map.Entry<UserRights.Item, Check> e : boxes.entrySet()) {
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
        folderBox.check(() -> {
            if (folderBox.isVisibleToGit()) {
                say("Git nähme das PDF mit. Erst den Ordner in .gitignore eintragen oder einen anderen wählen.", ERR);
                return;
            }
            creator = new UserCreator(plan(), folderBox.getFolder(), host, System.currentTimeMillis());
            showSummary();
            forward();
        });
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
        for (Map.Entry<UserRights.Item, Check> e : boxes.entrySet()) {
            if (e.getValue().isSelected() && e.getKey().isAvailable()) {
                p.rights.add(e.getKey());
            }
        }
        p.readFrom = readBox.getSelectedIndex() > 0 ? String.valueOf(readBox.getSelectedItem()) : null;
        if (directoryBox.isSelected()) {
            p.directory = chosenDirectory();
            p.directoryPath = chosenPath();
            p.directoryWrite = directoryWrite.isSelected();
            p.directoryLocal = local();
        }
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
                + p.quotaText() + (p.directory == null ? "" : " · Directory " + html(p.directory)) + " · " + grants + (grants == 1 ? " Recht" : " Rechte") + " · PDF in " + html(folderBox.getFolder().getDir().getName())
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
                rememberFiles(c.getPlan());
                host.status("Benutzer " + c.getPlan().getName() + " angelegt" + (c.getPdf() == null ? "" : " · " + c.getPdf().getName()));
            }
        }, text -> text);
    }

    /** Liegt der Datei-Ordner nicht am vorgeschlagenen Ort, schlägt der nächste Wizard dessen Elternordner vor. */
    private void rememberFiles(UserPlan p) {
        int cut = Math.max(p.directoryPath.lastIndexOf('\\'), p.directoryPath.lastIndexOf('/'));
        if (p.directory != null && cut > 2) {
            host.putSetting(FILES, p.directoryPath.substring(0, cut));
        }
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
        taskList.show(creator);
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
    }

    /** Darf das Fenster zu? Nicht mitten im Anlegen; bei einem halb angelegten Benutzer nur nach Rückfrage. */
    @Override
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

    // ------------------------------------------------------------------ Anzeige

    @Override
    void afterStep() {
        int i = model.getCurrentIndex();
        back.setEnabled(!busy && !started && i > 0);
        next.setEnabled(!busy);
        next.setText(i < STEPS.length - 1 ? "Weiter" : finished ? "Fertig" : creator != null && creator.failed() != null ? "Nochmal versuchen" : "Anlegen");
        cancel.setVisible(!finished);
        cancel.setText(started ? "Schließen" : "Abbrechen");
        skip.setEnabled(!busy);
        undo.setEnabled(!busy);
        if (i == 4 && !folderBox.isKnown() && !busy) {
            folderBox.check(null);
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
            Check box = new Check(it.getLabel());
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

    private void build() {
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
        JPanel quota = clear(new BorderLayout(0, 4));
        quota.add(text("Quota", true), BorderLayout.NORTH);
        quota.add(quotaBox, BorderLayout.CENTER);
        JPanel temp = clear(new BorderLayout(0, 4));
        temp.add(text("Temporärer Tablespace", true), BorderLayout.NORTH);
        temp.add(tempBox, BorderLayout.CENTER);
        directoryChoose.setVariant(FButtonVariant.GHOST);
        directoryName.setPreferredSize(new Dimension(230, 54));
        JPanel share = clear(new BorderLayout(12, 0));
        share.add(directoryName, BorderLayout.WEST);
        share.add(pair(directoryPath, directoryChoose), BorderLayout.CENTER);
        directory.add(share, BorderLayout.CENTER);
        directory.add(directoryHint, BorderLayout.SOUTH);
        directory.setVisible(false);
        JPanel open = clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        open.add(directoryBox);
        open.add(javax.swing.Box.createHorizontalStrut(18));
        open.add(directoryWrite);
        directoryWrite.setVisible(false);
        JPanel three = new Page().head("Standard-Tablespace").add(tablespaceBox, 0, 4)
                .add(small("Hier landen Tabellen und Indizes. SYSTEM und SYSAUX stehen nicht zur Wahl."), 0, 4).add(newTablespace, 4, 0)
                .add(halves(quota, temp), 14, 4)
                .add(small("Die Quota begrenzt, wie viel Platz er belegen darf. Ohne Quota endet das erste INSERT mit ORA-01950."), 0, 0)
                .head("Dateien").add(open, 0, 6).add(directory, 0, 0).done();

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

        pdfPassword.setLabelText("Kennwort zum Öffnen des PDFs");
        pdfPassword.setEnabled(false);
        JPanel five = new Page().head("Verbindung").add(connectionBox, 0, 6).add(pair(connectionName, colorBox), 0, 4)
                .add(small("Das Passwort liegt dann verschlüsselt im Windows-Tresor (DPAPI). Ohne Häkchen bleibt im Programm nichts zurück."), 0, 6)
                .add(claudeBox, 0, 0)
                .head("PDF mit den Zugangsdaten").add(folderBox, 0, 8)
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
        directoryBox.addActionListener(e -> updateDirectory());
        directoryChoose.addActionListener(e -> {
            File f = host.chooseFiles(this, new File(chosenPath()));
            if (f != null) {
                directoryPath.setText(f.getPath());
            }
        });
        templateBox.addActionListener(e -> templateChosen());
        likeBox.addActionListener(e -> likeChosen());
        connectionBox.addActionListener(e -> updateConnection());
        protectBox.addActionListener(e -> pdfPassword.setEnabled(protectBox.isSelected()));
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

    @Override
    void paintTheme() {
        super.paintTheme();
        FTheme th = FTheme.getInstance();
        summary.setForeground(th.getText());
        summary.setFont(th.getFont(FFontRole.BODY));
        outcome.setFont(th.getFont(FFontRole.BODY).deriveFont(Font.BOLD));
    }

    // ------------------------------------------------------------------ Test-Haken

    public int getStep() { return model.getCurrentIndex(); }
    public boolean isFinished() { return finished; }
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
    public FCheckBox getDirectoryBox() { return directoryBox; }
    public FCheckBox getDirectoryWriteBox() { return directoryWrite; }
    public FTextfield getDirectoryField() { return directoryName; }
    public FTextfield getDirectoryPathField() { return directoryPath; }
    public String getDirectoryHint() { return directoryHint.getText(); }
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
    public FButton getIgnoreButton() { return folderBox.ignore; }
    public FButton getOpenButton() { return openPdf; }
    public String getPreview() { return preview.getText(); }
    public String getFolderState() { return folderBox.getStateText(); }
    public String getLikeHint() { return likeHint.getText(); }

    /** Das Häkchen eines Rechts, z. B. {@code CREATE TABLE} oder {@code DB_MDSYS}; {@code null}, wenn es keins gibt. */
    public FCheckBox getBox(String key) {
        for (Map.Entry<UserRights.Item, Check> e : boxes.entrySet()) {
            if (e.getKey().getKey().equals(key)) {
                return e.getValue();
            }
        }
        return null;
    }
}
