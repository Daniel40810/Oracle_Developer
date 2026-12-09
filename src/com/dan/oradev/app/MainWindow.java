package com.dan.oradev.app;

import com.dan.fframe.FFrame;
import com.dan.ficons.FIcon;
import com.dan.ficons.FIconType;
import com.dan.ficons.custom.FIconCustomCheck;
import com.dan.ficons.custom.FIconCustomFolder;
import com.dan.ficons.custom.FIconCustomLog;
import com.dan.ficons.custom.FIconCustomPlan;
import com.dan.ficons.custom.FIconCustomPlay;
import com.dan.ficons.custom.FIconCustomPlug;
import com.dan.ficons.custom.FIconCustomScript;
import com.dan.ficons.custom.FIconCustomSheet;
import com.dan.ficons.custom.FIconCustomStop;
import com.dan.ficons.custom.FIconCustomUndo;
import com.dan.ficons.custom.FIconCustomUnplug;
import com.dan.ffilechooser.FFileChooser;
import com.dan.foptionpane.FOptionPane;
import com.dan.fscrollpane.FScrollPane;
import com.dan.ftoast.FToast;
import com.dan.oradev.conn.ConnectionDialog;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.PasswordPrompt;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.conn.TnsNamesParser;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.steuerhaus.thema.Thema;
import com.dan.steuerhaus.ui.Befehlspalette;
import com.dan.steuerhaus.ui.Menueleiste;
import com.dan.steuerhaus.ui.Tasten;

import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;

/**
 * Das Hauptfenster: FFrame-Hülle, Menüleiste, Befehlsleiste, Dock und Statuszeile.
 * Befehle, Tasten, Befehlspalette, Menüleiste und Themen kommen aus dem
 * Steuerhaus-Kern ({@code com.dan.steuerhaus}); Dock und Ansichten sind eigene.
 */
public final class MainWindow implements ConnectionsView.Actions {

    public static final String VIEW_START = "start";
    public static final String VIEW_CONNECTIONS = "connections";
    public static final String VIEW_LOG = "log";

    private final Settings settings;
    private final ProfileStore store;
    private final PasswordVault vault;
    private final ConnectionManager manager;
    private final Befehle befehle = new Befehle();
    private final AtomicBoolean shutDown = new AtomicBoolean();

    private final FFrame frame = new FFrame("Oracle_Developer");
    private final DockPane dock = new DockPane();
    private final StatusBar status = new StatusBar();
    private final CommandBar commandBar = new CommandBar();
    private final ConnectionsView connectionsView;
    private final StartView startView = new StartView();
    private final FScrollPane startScroll = new FScrollPane(startView);
    private final LogView logView = new LogView();
    private final SqlHistory history = new SqlHistory();
    private final WorksheetManager sheets;
    private final ObjectViews objects;
    private Menueleiste menu;
    private Befehlspalette palette;
    private Tasten tasten;

    public MainWindow(Settings settings, ProfileStore store, PasswordVault vault, ConnectionManager manager) {
        this.settings = settings;
        this.store = store;
        this.vault = vault;
        this.manager = manager;
        themeFromSettings().anwenden();
        this.connectionsView = new ConnectionsView(store, manager);
        connectionsView.setActions(this);
        startScroll.setBorder(null);
        this.sheets = new WorksheetManager(dock, manager, history, new WorksheetManager.Host() {
            @Override
            public Window window() {
                return frame;
            }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void hint(String text) {
                MainWindow.this.hint(text);
            }

            @Override
            public void showView(String id) {
                openView(id);
            }

            @Override
            public void caretMoved(String positionText) {
                status.setPosition(positionText);
            }
        });
        this.objects = new ObjectViews(dock, manager, sheets::runner, status::setMessage);
        connectionsView.setCatalogLoader((profileId, sql, callback) -> {
            SqlRunner r = sheets.runner(profileId);
            if (r == null) {
                callback.failed("Nicht verbunden");
                return;
            }
            r.query(sql, 20000, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    callback.rows(rows);
                }

                @Override
                public void failed(OraError error) {
                    callback.failed(error.firstLine());
                }
            });
        });
        registerCommands();
        build();
        wire();
        refreshProfiles();
    }

    /** Liest das gemerkte Thema; die Namen der Phasen 1 und 2 werden übersetzt. */
    private Thema themeFromSettings() {
        String name = settings.get("theme", "labor");
        if ("MARITIM".equalsIgnoreCase(name)) {
            return Thema.NAUTIK;
        }
        return Thema.zu(name);
    }

    // ------------------------------------------------------------------ Befehle

    /** Solange ein modaler Dialog offen ist, ruhen die Befehle (ihre Tasten gelten fensterweit). */
    private static boolean modalOpen() {
        for (Window w : Window.getWindows()) {
            if (w instanceof Dialog && w.isShowing() && ((Dialog) w).isModal()) {
                return true;
            }
        }
        return false;
    }

    private Befehl neu(String kennung, String gruppe, String name, String taste, Runnable aktion) {
        BooleanSupplier frei = () -> !modalOpen();
        return befehle.neu(kennung, gruppe, name, taste, aktion).wenn(frei);
    }

    private void registerCommands() {
        neu("sheet.new", "Datei", "Neues Worksheet", "ctrl N", () -> sheets.newWorksheet(null));
        neu("sheet.open", "Datei", "Öffnen …", "ctrl O", sheets::openFile);
        neu("sheet.save", "Datei", "Speichern", "ctrl S", sheets::save);
        neu("sheet.saveAs", "Datei", "Speichern unter …", "ctrl shift S", sheets::saveAs);
        neu("app.exit", "Datei", "Beenden", null, () -> {
            shutdown();
            frame.dispose();
            System.exit(0);
        });

        neu("conn.new", "Verbindung", "Neue Verbindung …", "ctrl shift N", this::newConnection);
        neu("conn.connect", "Verbindung", "Verbinden", null, () -> {
            ConnectionProfile p = requireSelection();
            if (p != null) {
                connect(p);
            }
        });
        neu("conn.disconnect", "Verbindung", "Trennen", null, () -> {
            ConnectionProfile p = connectionsView.getSelectedProfile();
            if (p == null && manager.getActive() != null) {
                p = manager.getActive().getProfile();
            }
            if (p == null) {
                hint("Keine Verbindung ausgewählt");
            } else {
                disconnect(p);
            }
        });
        neu("conn.edit", "Verbindung", "Bearbeiten …", null, () -> {
            ConnectionProfile p = requireSelection();
            if (p != null) {
                editConnection(p);
            }
        });
        neu("conn.delete", "Verbindung", "Löschen …", null, () -> {
            ConnectionProfile p = requireSelection();
            if (p != null) {
                deleteConnection(p);
            }
        });
        neu("conn.import", "Verbindung", "tnsnames.ora importieren …", null, this::importTnsNames);

        neu("run.statement", "Ausführen", "Anweisung ausführen", "ctrl ENTER", () -> {
            ObjectView ov = objects.getActive();
            if (ov != null && ov.isSourceShowing()) {
                ov.compile();
            } else {
                sheets.runStatement();
            }
        }).hilfe("Die Auswahl, sonst die Anweisung an der Schreibmarke; in einem Quelltext: kompilieren. Auch F9");
        neu("run.compile", "Ausführen", "Kompilieren", null, () -> {
            ObjectView ov = objects.getActive();
            if (ov != null && ov.isSourceShowing()) {
                ov.compile();
            } else {
                hint("Kein Quelltext vorn. Im Baum ein Package, eine Prozedur oder Funktion öffnen.");
            }
        });
        neu("run.script", "Ausführen", "Skript ausführen", "F5", sheets::runScript);
        neu("run.cancel", "Ausführen", "Abbrechen", "shift F5", sheets::cancel);
        neu("run.plan", "Ausführen", "Ausführungsplan", "F10", sheets::explain);
        neu("tx.commit", "Ausführen", "Commit", "F11", sheets::commit);
        neu("tx.rollback", "Ausführen", "Rollback", "F12", sheets::rollback);

        neu("view.start", "Ansicht", "Start", "alt 0", () -> openView(VIEW_START));
        neu("view.connections", "Ansicht", "Verbindungen", "alt 1", () -> openView(VIEW_CONNECTIONS));
        neu("view.log", "Ansicht", "Protokoll", "alt 2", () -> openView(VIEW_LOG));
        neu("view.result", "Ansicht", "Ergebnis", "alt 3", () -> openView(WorksheetManager.VIEW_RESULT));
        neu("view.output", "Ansicht", "Ausgabe", "alt 4", () -> openView(WorksheetManager.VIEW_OUTPUT));
        neu("view.history", "Ansicht", "Historie", "F8", () -> openView(WorksheetManager.VIEW_HISTORY));
        neu("obj.refresh", "Ansicht", "Objekt neu laden", null, () -> {
            ObjectView ov = objects.getActive();
            if (ov == null) {
                hint("Keine Objektansicht vorn");
            } else {
                ov.refresh();
            }
        });
        neu("theme.labor", "Ansicht/Thema", "Labor", null, () -> setTheme(Thema.LABOR))
                .schalter(() -> Thema.aktuell() == Thema.LABOR);
        neu("theme.nautik", "Ansicht/Thema", "Nautik", null, () -> setTheme(Thema.NAUTIK))
                .schalter(() -> Thema.aktuell() == Thema.NAUTIK);
        neu("view.theme", "Ansicht", "Thema wechseln", "ctrl T",
                () -> setTheme(Thema.aktuell() == Thema.LABOR ? Thema.NAUTIK : Thema.LABOR));
        neu("view.palette", "Ansicht", "Befehlspalette", "ctrl K", () -> palette.oeffnen());
    }

    private void build() {
        frame.setLogoType(FIconType.DATABASE);

        bar("conn.new", FIconType.ADD, "Verbindung");
        bar("conn.connect", new FIconCustomPlug(), "Verbinden");
        bar("conn.disconnect", new FIconCustomUnplug(), "Trennen");
        commandBar.addDivider();
        bar("sheet.new", new FIconCustomSheet(), "Worksheet");
        bar("sheet.open", new FIconCustomFolder(), "Öffnen");
        bar("sheet.save", FIconType.SAVE, "Speichern");
        commandBar.addDivider();
        bar("run.statement", new FIconCustomPlay(), "Anweisung");
        bar("run.script", new FIconCustomScript(), "Skript");
        bar("run.cancel", new FIconCustomStop(), "Abbrechen");
        bar("run.plan", new FIconCustomPlan(), "Plan");
        bar("tx.commit", new FIconCustomCheck(), "Commit");
        bar("tx.rollback", new FIconCustomUndo(), "Rollback");

        if (settings.getInt("view." + VIEW_CONNECTIONS + ".open", 1) == 1) {
            openView(VIEW_CONNECTIONS);
        }
        if (settings.getInt("view." + VIEW_START + ".open", 1) == 1) {
            openView(VIEW_START);
        }
        for (String id : new String[] {WorksheetManager.VIEW_RESULT, WorksheetManager.VIEW_OUTPUT,
            WorksheetManager.VIEW_HISTORY, VIEW_LOG}) {
            if (settings.getInt("view." + id + ".open", 1) == 1) {
                openView(id);
            }
        }
        dock.showView(WorksheetManager.VIEW_RESULT);
        dock.restoreState(settings);
        if (sheets.restoreSession(settings) == 0) {
            dock.showView(VIEW_START);
        }

        menu = new Menueleiste(befehle);
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(menu, BorderLayout.NORTH);
        north.add(commandBar, BorderLayout.CENTER);

        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        root.add(north, BorderLayout.NORTH);
        root.add(dock, BorderLayout.CENTER);
        root.add(status, BorderLayout.SOUTH);

        // Tasten und Palette brauchen einen Bildschirm; ohne (reine Prüfläufe) bleiben sie weg.
        if (!GraphicsEnvironment.isHeadless()) {
            palette = new Befehlspalette(frame, befehle);
            tasten = Tasten.anmelden(befehle);
        }
        // F9 führt wie im SQL Developer ebenfalls die Anweisung aus.
        frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0), "run.statement.f9");
        frame.getRootPane().getActionMap().put("run.statement.f9", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                befehle.finde("run.statement").ausfuehren();
            }
        });

        int w = Math.max(900, settings.getInt("window.width", 1320));
        int h = Math.max(600, settings.getInt("window.height", 820));
        frame.setPreferredFrameSize(new Dimension(w, h));
        Thema.beiWechsel(this::afterTheme);
        afterTheme();
    }

    private void bar(String kennung, FIcon icon, String caption) {
        commandBar.add(befehle.finde(kennung), icon, caption);
    }

    private void wire() {
        manager.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession session) {
                AppLog.ok("Verbunden: " + session.describe());
                refreshProfiles();
                loadNames(session);
            }

            @Override
            public void sessionClosed(OraSession session) {
                AppLog.info("Getrennt: " + session.getProfile().shortLabel());
                refreshProfiles();
            }

            @Override
            public void activeSessionChanged(OraSession session) {
                status.setSession(session);
            }
        });
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                status.setMessage(view.getTitle() + " geschlossen");
            }

            @Override
            public void viewMoved(DockView view, DockZone from, DockZone to) {
                status.setMessage(view.getTitle() + " nach " + to.getLabel() + " verschoben");
            }

            @Override
            public void viewSelected(DockView view, DockZone zone) {
                // nichts zu tun; die Worksheet-Verwaltung hört selbst mit
            }
        });
        startView.setHandler(new StartView.Handler() {
            @Override
            public void profileChosen(ConnectionProfile profile) {
                connectionsView.selectProfile(profile.getId());
                connect(profile);
            }

            @Override
            public void newConnectionRequested() {
                newConnection();
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                shutdown();
            }
        });
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                shutdown();
            }
        }, "oradev-shutdown"));
    }

    public void show() {
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        AppLog.info("Oracle_Developer gestartet, " + store.list().size() + " Verbindungsprofile, Passwort-Ablage: "
                + (vault.isPersistent() ? "Windows-DPAPI" : "nur für diesen Programmlauf"));
    }

    // ------------------------------------------------------------------ Ansichten und Theme

    /** Öffnet eine der festen Ansichten oder holt sie nach vorn. */
    public void openView(String id) {
        if (dock.isOpen(id)) {
            dock.showView(id);
            return;
        }
        if (VIEW_CONNECTIONS.equals(id)) {
            dock.addView(new DockView(id, "Verbindungen", connectionsView, FIconType.DATABASE, true),
                    DockPane.storedZone(settings, id, DockZone.LEFT));
        } else if (VIEW_LOG.equals(id)) {
            dock.addView(new DockView(id, "Protokoll", logView, new FIconCustomLog(), true),
                    DockPane.storedZone(settings, id, DockZone.BOTTOM));
        } else if (WorksheetManager.VIEW_RESULT.equals(id)) {
            dock.addView(new DockView(id, "Ergebnis", sheets.getResultView(), FIconType.DATABASE, true),
                    DockPane.storedZone(settings, id, DockZone.BOTTOM));
        } else if (WorksheetManager.VIEW_OUTPUT.equals(id)) {
            dock.addView(new DockView(id, "Ausgabe", sheets.getOutputView(), new FIconCustomLog(), true),
                    DockPane.storedZone(settings, id, DockZone.BOTTOM));
        } else if (WorksheetManager.VIEW_HISTORY.equals(id)) {
            dock.addView(new DockView(id, "Historie", sheets.getHistoryView(), FIconType.SEARCH, true),
                    DockPane.storedZone(settings, id, DockZone.BOTTOM));
        } else if (VIEW_START.equals(id)) {
            dock.addView(new DockView(id, "Start", startScroll, FIconType.DATABASE, true),
                    DockPane.storedZone(settings, id, DockZone.CENTER));
        }
    }

    /** Stellt das Thema um; alles Weitere läuft über {@link Thema#beiWechsel}. */
    public void setTheme(Thema next) {
        next.anwenden();
        AppLog.info("Thema: " + next.name);
    }

    /** Nach jedem Themenwechsel: Fenster, Menüleiste und was dem FTheme nicht von selbst folgt. */
    private void afterTheme() {
        if (shutDown.get()) {
            return;
        }
        Thema t = Thema.aktuell();
        Faerber.fenster(frame, t);
        if (menu != null) {
            menu.bauen();
        }
        Faerber.faerbe(frame.getRootPane());
        startScroll.setBodyColor(OraLook.bg());
        status.setThemeName(t.name);
        frame.repaint();
    }

    private void refreshProfiles() {
        connectionsView.refresh();
        Set<String> on = new HashSet<String>();
        for (OraSession s : manager.getSessions()) {
            on.add(s.getProfile().getId());
        }
        startView.setProfiles(store.list(), on);
    }

    // ------------------------------------------------------------------ Verbindungen

    private ConnectionProfile requireSelection() {
        ConnectionProfile p = connectionsView.getSelectedProfile();
        if (p == null) {
            hint("Bitte zuerst eine Verbindung auswählen");
        }
        return p;
    }

    private void hint(String text) {
        status.setMessage(text);
        FToast.info(frame, text);
    }

    @Override
    public void newConnection() {
        ConnectionDialog dlg = new ConnectionDialog(frame, "Neue Verbindung", new ConnectionProfile(), store, manager);
        applyDialogResult(dlg.showDialog());
    }

    @Override
    public void editConnection(ConnectionProfile profile) {
        ConnectionProfile current = store.find(profile.getId());
        ConnectionDialog dlg = new ConnectionDialog(frame, "Verbindung bearbeiten",
                current != null ? current : profile, store, manager);
        applyDialogResult(dlg.showDialog());
    }

    private void applyDialogResult(ConnectionDialog.Result result) {
        if (result == null) {
            return;
        }
        ConnectionProfile p = result.getProfile();
        try {
            store.save(p);
            if (!p.isSavePassword()) {
                vault.remove(p.getId());
            } else if (result.getPassword() != null) {
                vault.store(p.getId(), result.getPassword());
            }
            AppLog.info("Profil gespeichert: " + p.getName());
            status.setMessage("Profil gespeichert: " + p.getName());
        } catch (Exception ex) {
            fail("Profil nicht gespeichert", ex);
        }
        refreshProfiles();
        connectionsView.selectProfile(p.getId());
    }

    @Override
    public void deleteConnection(ConnectionProfile profile) {
        int answer = FOptionPane.showConfirmDialog(frame,
                "Verbindung „" + profile.getName() + "“ löschen?", "Löschen", FOptionPane.YES_NO_OPTION);
        if (answer != FOptionPane.YES_OPTION) {
            return;
        }
        OraSession open = manager.getSession(profile.getId());
        if (open != null) {
            manager.closeAsync(open);
        }
        try {
            store.delete(profile.getId());
            vault.remove(profile.getId());
            AppLog.info("Profil gelöscht: " + profile.getName());
            status.setMessage("Profil gelöscht: " + profile.getName());
        } catch (Exception ex) {
            fail("Profil nicht gelöscht", ex);
        }
        refreshProfiles();
    }

    @Override
    public void connect(final ConnectionProfile profile) {
        OraSession open = manager.getSession(profile.getId());
        if (open != null) {
            manager.setActive(open);
            status.setMessage("Aktiv: " + open.getProfile().shortLabel());
            return;
        }
        char[] pw = null;
        if (profile.isSavePassword()) {
            try {
                pw = vault.load(profile.getId());
            } catch (Exception ex) {
                AppLog.warn("Gemerktes Passwort nicht lesbar: " + ConnectionManager.describeError(ex));
            }
        }
        if (pw == null) {
            pw = PasswordPrompt.ask(frame, profile);
            if (pw == null) {
                return;
            }
            if (profile.isSavePassword()) {
                try {
                    vault.store(profile.getId(), pw);
                } catch (Exception ex) {
                    AppLog.warn("Passwort nicht gemerkt: " + ConnectionManager.describeError(ex));
                }
            }
        }
        status.setMessage("Verbinde mit " + profile.shortLabel() + " …");
        manager.openAsync(profile, pw, new ConnectionManager.OpenCallback() {
            @Override
            public void opened(OraSession session) {
                status.setMessage("Verbunden: " + session.describe());
                FToast.success(frame, "Verbunden: " + session.getProfile().shortLabel());
                openWorksheetFor(session);
            }

            @Override
            public void failed(ConnectionProfile p, Exception error) {
                fail("Verbindung zu " + p.shortLabel() + " fehlgeschlagen", error);
            }
        });
    }

    /** Holt die Tabellen- und View-Namen des Schemas, damit der Editor sie hervorhebt. */
    private void loadNames(OraSession session) {
        final String id = session.getProfile().getId();
        SqlRunner r = sheets.runner(id);
        if (r == null) {
            return;
        }
        r.query(Catalog.namesSql(), 20000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                List<String> names = new ArrayList<String>();
                for (String[] row : rows) {
                    names.add(row[0]);
                }
                sheets.setCustomWords(id, names);
            }

            @Override
            public void failed(OraError error) {
                AppLog.warn("Objektnamen nicht geladen: " + error.firstLine());
            }
        });
    }

    @Override
    public void openObject(CatalogNode node) {
        objects.open(node);
    }

    @Override
    public void insertText(String text) {
        sheets.insertText(text);
    }

    /** Nach dem Verbinden: ein Worksheet für die Sitzung, wenn noch keines an ihr hängt. */
    private void openWorksheetFor(OraSession session) {
        String id = session.getProfile().getId();
        for (Worksheet ws : sheets.getWorksheets()) {
            if (id.equals(ws.getProfileId())) {
                dock.showView(ws.getId());
                return;
            }
        }
        sheets.newWorksheet(id);
    }

    @Override
    public void disconnect(ConnectionProfile profile) {
        OraSession open = manager.getSession(profile.getId());
        if (open == null) {
            hint(profile.getName() + " ist nicht verbunden");
            return;
        }
        status.setMessage("Trenne " + profile.shortLabel() + " …");
        manager.closeAsync(open);
    }

    private void importTnsNames() {
        List<File> candidates = TnsNamesParser.locateCandidates();
        File file = candidates.size() == 1
                ? candidates.get(0)
                : FFileChooser.showOpenDialog(frame, "tnsnames.ora auswählen");
        if (file == null) {
            return;
        }
        List<TnsNamesParser.TnsEntry> entries;
        try {
            entries = TnsNamesParser.parse(file);
        } catch (IOException ex) {
            fail("tnsnames.ora nicht lesbar", ex);
            return;
        }
        if (entries.isEmpty()) {
            hint("Keine TCP-Einträge in " + file.getName());
            return;
        }
        String user = FOptionPane.showInputDialog(frame,
                entries.size() + " Einträge in " + file.getPath() + ". Benutzer für die neuen Profile:",
                "tnsnames importieren", FOptionPane.QUESTION_MESSAGE);
        if (user == null || user.trim().isEmpty()) {
            return;
        }
        int added = 0;
        for (TnsNamesParser.TnsEntry e : entries) {
            ConnectionProfile p = e.toProfile(user.trim());
            if (store.isNameTaken(p.getName(), p.getId())) {
                continue;
            }
            try {
                store.save(p);
                added++;
            } catch (Exception ex) {
                AppLog.warn("Eintrag " + e.getAlias() + " übersprungen: " + ConnectionManager.describeError(ex));
            }
        }
        AppLog.info("tnsnames-Import aus " + file.getPath() + ": " + added + " von " + entries.size() + " neu");
        status.setMessage(added + " Profile importiert");
        refreshProfiles();
    }

    private void fail(String what, Throwable error) {
        String text = what + ": " + ConnectionManager.describeError(error);
        AppLog.error(text);
        status.setMessage(text);
        FToast.error(frame, text);
        openView(VIEW_LOG);
    }

    // ------------------------------------------------------------------ Ende

    /** Sichert Einstellungen und schließt alle Sitzungen; mehrfacher Aufruf ist unschädlich. */
    public void shutdown() {
        if (!shutDown.compareAndSet(false, true)) {
            return;
        }
        try {
            dock.saveState(settings);
            settings.put("theme", Thema.aktuell().schluessel());
            settings.putInt("window.width", frame.getWidth());
            settings.putInt("window.height", frame.getHeight());
            for (String id : new String[] {VIEW_START, VIEW_CONNECTIONS, VIEW_LOG, WorksheetManager.VIEW_RESULT,
                WorksheetManager.VIEW_OUTPUT, WorksheetManager.VIEW_HISTORY}) {
                settings.putInt("view." + id + ".open", dock.isOpen(id) ? 1 : 0);
            }
            sheets.saveSession(settings);
            settings.save();
            history.save();
        } catch (IOException | RuntimeException ex) {
            System.err.println("Einstellungen nicht gespeichert: " + ex.getMessage());
        }
        sheets.shutdown();
        manager.shutdown();
        if (tasten != null) {
            tasten.abmelden();
        }
        if (palette != null) {
            palette.dispose();
        }
    }

    public FFrame getFrame() { return frame; }
    public DockPane getDock() { return dock; }
    public StatusBar getStatusBar() { return status; }
    public Befehle getBefehle() { return befehle; }
    public ConnectionsView getConnectionsView() { return connectionsView; }
    public StartView getStartView() { return startView; }
    public WorksheetManager getSheets() { return sheets; }
    public SqlHistory getHistory() { return history; }
    public ObjectViews getObjects() { return objects; }
}
