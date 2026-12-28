package com.dan.oradev.app;

import com.dan.fframe.FFrame;
import com.dan.ficons.FIcon;
import com.dan.ficons.FIconType;
import com.dan.ficons.custom.FIconCustomChart;
import com.dan.ficons.custom.FIconCustomCheck;
import com.dan.ficons.custom.FIconCustomFolder;
import com.dan.ficons.custom.FIconCustomLog;
import com.dan.ficons.custom.FIconCustomMap;
import com.dan.ficons.custom.FIconCustomGauge;
import com.dan.ficons.custom.FIconCustomPlan;
import com.dan.ficons.custom.FIconCustomPlay;
import com.dan.ficons.custom.FIconCustomPdf;
import com.dan.ficons.custom.FIconCustomPlug;
import com.dan.ficons.custom.FIconCustomPrompt;
import com.dan.ficons.custom.FIconCustomRaster;
import com.dan.ficons.custom.FIconCustomVector;
import com.dan.ficons.custom.FIconCustomScript;
import com.dan.ficons.custom.FIconCustomSheet;
import com.dan.ficons.custom.FIconCustomStop;
import com.dan.ficons.custom.FIconCustomUndo;
import com.dan.ficons.custom.FIconCustomUnplug;
import com.dan.foptionpane.FOptionPane;
import com.dan.fscrollpane.FScrollBarUI;
import com.dan.fscrollpane.FScrollPane;
import com.dan.ftoast.FToast;
import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShareDialog;
import com.dan.oradev.conn.ClaudeShares;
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
import com.dan.oradev.info.ClaudeInfo;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.user.UserCreator;
import com.dan.oradev.space.Drive;
import com.dan.oradev.space.DropView;
import com.dan.oradev.space.GrowView;
import com.dan.oradev.space.ShrinkView;
import com.dan.oradev.space.SpaceWizard;
import com.dan.oradev.user.PasswordView;
import com.dan.oradev.user.RemoveView;
import com.dan.oradev.user.UserWizard;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.profile.SchemaProfileView;
import com.dan.oradev.profile.SchemaProfiles;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.bench.TextBench;
import com.dan.oradev.text.bench.TextBenches;
import com.dan.oradev.grid.DataBars;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.chart.ChartLink;
import com.dan.oradev.chart.ChartView;
import com.dan.oradev.map.MapLink;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.MapView;
import com.dan.oradev.mcp.ClaudeLinkDialog;
import com.dan.oradev.mcp.McpJournal;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.spatial.SpatialSource;
import com.dan.oradev.spatial.SpatialTool;
import com.dan.oradev.spatial.SpatialView;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitText;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.plan.PlanView;
import com.dan.oradev.ps.PsBridge;
import com.dan.oradev.ps.PsConsoleView;
import com.dan.oradev.ps.PsManager;
import com.dan.oradev.ps.PsScript;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterRef;
import com.dan.oradev.raster.RasterSql;
import com.dan.oradev.raster.RasterTarget;
import com.dan.oradev.raster.RasterView;
import com.dan.oradev.vector.VectorView;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetInsert;
import com.dan.oradev.snip.SnippetPopup;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.snip.SnippetView;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.steuerhaus.thema.Thema;
import com.dan.steuerhaus.ui.Befehlspalette;
import com.dan.steuerhaus.ui.Menueleiste;
import com.dan.steuerhaus.ui.Tasten;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.KeyStroke;

/**
 * Das Hauptfenster: FFrame-Hülle, Menüleiste, Befehlsleiste, Dock und Statuszeile.
 * Befehle, Tasten, Befehlspalette, Menüleiste und Themen kommen aus dem
 * Steuerhaus-Kern ({@code com.dan.steuerhaus}); Dock und Ansichten sind eigene.
 */
public final class MainWindow implements ConnectionsView.Actions {

    public static final String VIEW_START = "start";
    public static final String VIEW_MAP = "map";
    public static final String VIEW_SPATIAL = "spatial";
    public static final String VIEW_CONSOLE = "psconsole";
    public static final String VIEW_SNIPPETS = "snippets";
    /** Gewählte Gruppe der Schnipsel-Ansicht, z. B. „SQL – Raster“. */
    static final String KEY_SNIPPET_GROUP = "schnipsel.gruppe";
    public static final String VIEW_PLAN = "plan";
    public static final String VIEW_COCKPIT = "cockpit";
    public static final String VIEW_RASTER = "raster";
    public static final String VIEW_VECTOR = "vector";
    public static final String VIEW_CHART = "chart";

    /** „SELECT * FROM tabelle": eine solche Ebene gilt den Werkzeugen als Tabelle, alles andere als Abfrage. */
    private static final Pattern PLAIN_TABLE = Pattern.compile("(?is)^\\s*select\\s+\\*\\s+from\\s+([\\w$#.\"]+)\\s*;?\\s*$");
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
    private final ClaudeShares claudeShares = new ClaudeShares();
    private Function<ClaudeShareDialog, Set<ClaudeShare>> shareAsker = ClaudeShareDialog::ask;
    private BooleanSupplier discardAsker = this::askDiscard;
    private final ScriptInbox inbox = new ScriptInbox(ScriptInbox.dirIn(new File(System.getProperty("user.home"))));
    private final InboxWatch inboxWatch = new InboxWatch(inbox, this::checkInbox);
    /** Skripte von Claude, die auf einen Klick warten. */
    private List<ScriptInbox.Script> waiting = new ArrayList<ScriptInbox.Script>();
    private final ConnectionsView connectionsView;
    private final StartView startView = new StartView();
    private final FScrollPane startScroll = new FScrollPane(startView);
    private final LogView logView = new LogView();
    private final SqlHistory history = new SqlHistory();
    private final WorksheetManager sheets;
    private final ObjectViews objects;
    private final SchemaProfiles schemaProfiles;
    private final ClaudeInfo claudeInfo;
    private final TextBenches textBenches;
    private final MapView mapView;
    private final MapLink mapLink;
    private final ChartView chartView;
    private final ChartLink chartLink;
    private final SpatialView spatialView;
    private final PsSession psSession;
    private final PsManager psManager;
    private final PsConsoleView consoleView;
    private final PsBridge psBridge;
    private final PlanView planView = new PlanView();
    private final CockpitView cockpitView;
    private final GdalSetup gdalSetup;
    private final RasterView rasterView;
    private final VectorView vectorView;
    private final SnippetStore snippetStore = new SnippetStore();
    private final SnippetView snippetView;
    private SnippetPopup snippetPopup;
    private Menueleiste menu;
    private Befehlspalette palette;
    private Tasten tasten;

    public MainWindow(Settings settings, ProfileStore store, PasswordVault vault, ConnectionManager manager) {
        this(settings, store, vault, manager, new PsSession());
    }

    /**
     * @param psSession die PowerShell-Sitzung; Tests geben eine mit Stellvertreter-Prozess herein
     */
    public MainWindow(Settings settings, ProfileStore store, PasswordVault vault, ConnectionManager manager,
                      PsSession psSession) {
        this.psSession = psSession;
        this.settings = settings;
        FileChoice.setSettings(settings);
        this.store = store;
        this.vault = vault;
        this.manager = manager;
        themeFromSettings().anwenden();
        this.connectionsView = new ConnectionsView(store, manager);
        connectionsView.setActions(this);
        connectionsView.setShares(claudeShares);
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

            @Override
            public String[] profile(String profileId) {
                ConnectionProfile p = store.find(profileId);
                return p == null ? null : new String[] {p.getName(), p.shortLabel()};
            }

            @Override
            public void planReady(SqlStatement statement, List<String[]> rows) {
                if (rows.isEmpty()) {
                    // Ohne Zeilen aus der Plantabelle bleibt der Text in der Ausgabe die Auskunft
                    return;
                }
                openView(VIEW_PLAN);
                planView.showPlan(statement.firstLine(110), rows);
            }
        });
        sheets.setSettings(settings);
        this.mapView = new MapView(new MapModel());
        this.mapLink = new MapLink(mapView, new MapLink.Host() {
            @Override
            public void showMap() {
                openView(VIEW_MAP);
            }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void outdated(String text) {
                status.clear(text);
            }

            @Override
            public SqlRunner runner() {
                OraSession s = manager.getActive();
                return s == null ? null : sheets.runner(s.getProfile().getId());
            }

            @Override
            public GdalSetup gdal() {
                // dieselben Installationen, die die Rasteransicht zeigt
                return rasterView.getSetup();
            }

            @Override
            public boolean canExport() {
                return true;
            }

            @Override
            public void exportResult(ResultCursor cursor, String name) {
                openVectorExport(cursor, name, false);
            }
        });
        mapLink.attach(sheets.getResultView(),
                () -> sheets.getActive() == null ? "Ergebnis" : sheets.getActive().getName());
        this.chartView = new ChartView(new ChartView.Host() {
            @Override
            public SqlRunner runner() {
                OraSession s = manager.getActive();
                return s == null ? null : sheets.runner(s.getProfile().getId());
            }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }
        });
        this.chartLink = new ChartLink(chartView, new ChartLink.Host() {
            @Override
            public void showChart() {
                openView(VIEW_CHART);
            }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void outdated(String text) {
                status.clear(text);
            }
        });
        chartLink.attach(sheets.getResultView(),
                () -> sheets.getActive() == null ? "Ergebnis" : sheets.getActive().getName());
        this.spatialView = new SpatialView(new SpatialHost());
        this.psManager = new PsManager(dock, psSession, new PsManager.Host() {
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
            public void showConsole() {
                openView(VIEW_CONSOLE);
            }
        });
        this.consoleView = new PsConsoleView(psSession);
        this.psBridge = new PsBridge(new PsBridge.Backend() {
            @Override
            public SqlRunner runner() {
                SqlRunner r = sheets.getActiveRunner();
                if (r == null && manager.getActive() != null) {
                    r = sheets.runner(manager.getActive().getProfile().getId());
                }
                return r;
            }

            @Override
            public ResultCursor currentGrid() {
                ObjectView ov = objects.getActive();
                ResultCursor c = ov == null ? null : ov.getCurrentResult();
                return c != null ? c : sheets.getResultView().getResult();
            }

            @Override
            public void show(String title, ResultCursor cursor) {
                sheets.showForeign(cursor);
                openView(WorksheetManager.VIEW_RESULT);
                status.setMessage("PowerShell → Ergebnis: „" + title + "“, " + cursor.getRowCount()
                        + (cursor.getRowCount() == 1 ? " Zeile" : " Zeilen"));
            }

            @Override
            public void changed() {
                sheets.refreshTransactionState();
            }
        });
        psSession.setBridge(psBridge);
        this.cockpitView = new CockpitView(new CockpitView.Host() {
            @Override
            public SqlRunner runner() {
                OraSession s = manager.getActive();
                return s == null ? null : sheets.runner(s.getProfile().getId());
            }

            @Override
            public void toWorksheet(String title, String sql) {
                Worksheet ws = sheets.newWorksheet(null);
                ws.getEditor().insert(sql);
                status.setMessage(title + ": Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void gridOpened(ResultGrid grid) {
                chartLink.attach(grid, () -> "Cockpit");
                addPowerShellButton(grid);
            }

            @Override
            public String schema() {
                OraSession s = manager.getActive();
                return s == null ? null : s.getCurrentSchema();
            }

            @Override
            public void openTextIndex(String owner, String name) {
                OraSession s = manager.getActive();
                if (s != null) {
                    objects.open(new CatalogNode(CatalogNode.Kind.OBJECT, s.getProfile().getId(), owner, TextCatalog.INDEX, name));
                }
            }

            @Override
            public void openTextBench(String owner, String name) {
                OraSession s = manager.getActive();
                if (s != null) {
                    textBenches.open(s.getProfile().getId(), owner, name);
                }
            }

            @Override
            public String[] profileFor(String owner) {
                OraSession s = manager.getActive();
                ConnectionProfile p = CockpitText.profileFor(store.list(), s == null ? null : s.getProfile(), owner);
                return p == null ? null : new String[] {p.getId(), p.getName()};
            }

            @Override
            public void toWorksheet(String profileId, String title, String sql) {
                Worksheet ws = sheets.newWorksheet(profileId);
                ws.getEditor().insert(sql);
                status.setMessage(title + ": Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }

            @Override
            public void newTablespace() {
                MainWindow.this.newTablespace(dbaFor(null));
            }

            @Override
            public void growTablespace(String name) {
                GrowView.show(frame, manager, userHost, dbaFor(null), name);
            }

            @Override
            public void shrinkTablespace(String name) {
                ShrinkView.show(frame, manager, userHost, dbaFor(null), name);
            }

            @Override
            public void dropTablespace(String name) {
                DropView.show(frame, manager, userHost, dbaFor(null), name);
            }

            @Override
            public Drive drive(String path) {
                OraSession s = manager.getActive();
                return s != null && UserWizard.isLocal(s.getProfile().getHost()) ? Drive.of(path) : null;
            }

            @Override
            public void newUser() {
                MainWindow.this.newUser(dbaFor(null));
            }

            @Override
            public void changePassword(String user, boolean locked) {
                OraSession s = manager.getActive();
                if (s == null) {
                    return;
                }
                // Benutzer aus der Liste, Datenbank der aktiven Verbindung; gibt es ein Profil dafür, dieses
                ConnectionProfile p = CockpitText.profileFor(store.list(), s.getProfile(), user);
                if (p == null) {
                    p = new ConnectionProfile();
                    p.setName(user);
                    p.setHost(s.getProfile().getHost());
                    p.setPort(s.getProfile().getPort());
                    p.setService(s.getProfile().getService());
                    p.setSid(s.getProfile().isSid());
                    p.setUser(user);
                }
                PasswordView.show(frame, manager, userHost, p, locked);
            }

            @Override
            public void removeUser(String user) {
                MainWindow.this.removeUser(user);
            }
        });
        cockpitView.restoreState(settings);
        DataBars.setEnabled(settings.getInt("grid.datenbalken", 1) == 1);
        this.gdalSetup = new GdalSetup(settings);
        this.rasterView = new RasterView(new RasterHost(), gdalSetup);
        this.vectorView = new VectorView(new VectorHost(), gdalSetup);
        addPowerShellButton(sheets.getResultView());
        psSession.addListener(new PsSession.Listener() {
            @Override
            public void stateChanged() { }

            @Override
            public void status(String text) {
                status.setMessage(text);
            }
        });
        this.snippetView = new SnippetView(snippetStore);
        snippetView.setGroup(settings.get(KEY_SNIPPET_GROUP, SnippetView.ALL));
        snippetView.setHandler(new SnippetView.Handler() {
            @Override
            public void insert(Snippet snippet) {
                insertSnippet(snippet);
            }

            @Override
            public boolean delete(Snippet snippet) {
                return deleteSnippet(snippet);
            }
        });
        mapView.getModel().addListener(new MapModel.Listener() {
            @Override
            public void layersChanged() {
                spatialView.reloadSources();
            }

            @Override
            public void selectionChanged(MapLayer layer, int row, Object source) {
                spatialView.refresh();
            }
        });
        mapView.getCanvas().setViewListener(spatialView::viewChanged);
        mapView.getCanvas().setContextHandler(this::mapMenu);
        restoreBasemap();
        mapView.getCanvas().setLinkHandler(this::openLink);
        mapView.getLayerList().setBasemapActions(this::editTileSource, this::openLink);
        mapView.getLayerList().setFix(this::offerTransform);
        mapView.getLayerList().setExport(layer -> openVectorExport(layer.getCursor(), layer.getName(), true));
        mapView.getLayerList().setScriptTarget(sql -> {
            Worksheet ws = sheets.newWorksheet(null);
            ws.getEditor().insert(sql);
            status.setMessage("Pyramiden: Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
        });
        this.objects = new ObjectViews(dock, manager, sheets::runner, new ObjectView.Host() {
            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void gridOpened(ResultGrid grid, String name) {
                mapLink.attach(grid, () -> name);
                chartLink.attach(grid, () -> name);
                addPowerShellButton(grid);
            }

            @Override
            public void gridClosed(ResultGrid grid) {
                mapLink.detach(grid);
                chartLink.detach(grid);
            }

            @Override
            public void toWorksheet(String profileId, String title, String sql) {
                Worksheet ws = sheets.newWorksheet(profileId);
                ws.getEditor().insert(sql);
                status.setMessage(title + ": Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }

            @Override
            public void openObject(CatalogNode node) {
                objects.open(node);
            }

            @Override
            public void openTextBench(String profileId, String owner, String index) {
                textBenches.open(profileId, owner, index);
            }
        });
        SchemaProfileView.setPictureDefault(settings.getInt("schema.bild", 1) == 1);
        this.schemaProfiles = new SchemaProfiles(dock, manager, sheets::runner, new SchemaProfileView.Host() {
            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void toWorksheet(String profileId, String title, String sql) {
                Worksheet ws = sheets.newWorksheet(profileId);
                ws.getEditor().insert(sql);
                status.setMessage(title + ": Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }

            @Override
            public void openTable(String profileId, String owner, String table) {
                ObjectView ov = objects.open(new CatalogNode(CatalogNode.Kind.OBJECT, profileId, owner, "TABLE", table));
                if (ov != null) {
                    ov.select("Profil");
                }
            }

            @Override
            public void gridOpened(ResultGrid grid) {
                chartLink.attach(grid, () -> "Schema-Profil");
                addPowerShellButton(grid);
            }
        });
        this.claudeInfo = new ClaudeInfo(manager, sheets::runner, new ClaudeInfo.Host() {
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
            public String setting(String key, String def) {
                return settings.get(key, def);
            }

            @Override
            public void putSetting(String key, String value) {
                settings.put(key, value);
            }

            @Override
            public String[] dbaProfile(String profileId) {
                ConnectionProfile target = null;
                for (ConnectionProfile p : store.list()) {
                    if (p.getId().equals(profileId)) {
                        target = p;
                    }
                }
                ConnectionProfile dba = GrantScript.dbaProfile(store.list(), target);
                return dba == null ? null : new String[] {dba.getId(), dba.getName()};
            }

            @Override
            public String toWorksheet(String profileId, String sql) {
                Worksheet ws = profileId == null ? sheets.newWorksheetUnbound() : sheets.newWorksheet(profileId);
                ws.getEditor().insert(sql);
                return ws.getName();
            }
        });
        this.textBenches = new TextBenches(dock, manager, sheets::runner, new TextBench.Host() {
            @Override
            public void status(String text) {
                status.setMessage(text);
            }

            @Override
            public void toWorksheet(String profileId, String title, String sql) {
                Worksheet ws = sheets.newWorksheet(profileId);
                ws.getEditor().insert(sql);
                status.setMessage(title + ": Das SQL steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }

            @Override
            public String setting(String key, String def) {
                return settings.get(key, def);
            }

            @Override
            public void putSetting(String key, String value) {
                settings.put(key, value);
            }

            @Override
            public void gridOpened(ResultGrid grid, java.util.function.Supplier<String> name) {
                // Treffer mit Geometrie auf die Karte: nach dem Score gefärbt
                mapLink.attach(grid, name);
                chartLink.attach(grid, name);
                addPowerShellButton(grid);
            }

            @Override
            public void gridClosed(ResultGrid grid) {
                mapLink.detach(grid);
                chartLink.detach(grid);
            }
        });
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
        neu("sheet.open", "Datei", "Öffnen …", "ctrl O", this::openAny)
                .hilfe("SQL-Dateien öffnen als Worksheet, .ps1 als PowerShell-Skript");
        neu("sheet.claude", "Datei", "Skripte von Claude …", null, () -> openWaiting(status, 8))
                .hilfe("Öffnet, was Claude über den MCP-Server abgelegt hat, je Skript in einem neuen Worksheet; ausgeführt wird dabei nichts");
        neu("sheet.save", "Datei", "Speichern", "ctrl S", () -> {
            if (psManager.getActive() != null) {
                psManager.save();
            } else {
                sheets.save();
            }
        });
        neu("sheet.saveAs", "Datei", "Speichern unter …", "ctrl shift S", () -> {
            if (psManager.getActive() != null) {
                psManager.saveAs();
            } else {
                sheets.saveAs();
            }
        });
        neu("sheet.exportSheet", "Datei", "Worksheet exportieren …", "ctrl alt P", this::exportSheet)
                .hilfe("Das Worksheet (oder PowerShell-Skript) als Bericht: PDF oder HTML, gefärbt wie im Editor, "
                        + "mit Zeilennummern, je Anweisung Nummer und Art. Speichern bleibt davon unberührt");
        neu("sheet.exportOutput", "Datei", "Ausgabe exportieren …", "ctrl P", () -> {
            openView(WorksheetManager.VIEW_OUTPUT);
            sheets.exportOutput();
        }).hilfe("Die Läufe der Ausgabe als Bericht: PDF, HTML oder Excel, je Anweisung SQL, Ergebnis, Meldungen und Fehler");
        neu("sheet.exportResult", "Datei", "Ergebnis exportieren …", null, sheets::exportResult)
                .hilfe("Das Ergebnis im Grid als Bericht: PDF, HTML oder Excel-Mappe mit echten Zahlen und Datumswerten");
        neu("app.exit", "Datei", "Beenden", null, () -> {
            shutdown();
            frame.dispose();
            System.exit(0);
        });

        neu("snip.insert", "Bearbeiten", "Schnipsel einfügen …", "ctrl J", this::chooseSnippet)
                .hilfe("Auswahl an der Schreibmarke wie in der ISE: Standardanweisungen für die Sprache des Editors. "
                        + "Tippen sucht, Enter fügt ein");
        neu("snip.save", "Bearbeiten", "Auswahl als Schnipsel speichern", null, this::saveSnippet);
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
        neu("conn.newuser", "Verbindung", "Neuer Benutzer …", null, () -> newUser(null))
                .hilfe("Wizard für einen neuen Datenbank-Benutzer: Passwort, Tablespace, Rollen und Rechte; schreibt ein PDF mit"
                        + " den Zugangsdaten und richtet auf Wunsch die Verbindung ein. Braucht eine DBA-Verbindung (SYSTEM oder SYS)");
        neu("conn.password", "Verbindung", "Passwort ändern …", null, () -> {
            ConnectionProfile p = connectionsView.getSelectedProfile();
            if (p == null && manager.getActive() != null) {
                p = manager.getActive().getProfile();
            }
            if (p == null) {
                hint("Bitte zuerst eine Verbindung auswählen");
            } else {
                changePassword(p);
            }
        }).hilfe("Neues Passwort für den Benutzer der gewählten Verbindung: in der Datenbank, im Windows-Tresor und als neues PDF"
                + " mit den Zugangsdaten");
        neu("conn.removeuser", "Verbindung", "Benutzer entfernen …", null, () -> removeUser(null))
                .hilfe("Zeigt, was einem Datenbank-Benutzer gehört und wer davon abhängt, und entfernt ihn nach Bestätigung samt"
                        + " Verbindung und PDF. Braucht eine DBA-Verbindung (SYSTEM oder SYS)");
        neu("conn.newtablespace", "Verbindung", "Neuer Tablespace …", null, () -> newTablespace(null))
                .hilfe("Wizard für einen neuen Tablespace: Dateien mit Blick auf das Laufwerk, wer ihn benutzt, mit welcher Quota."
                        + " Braucht eine DBA-Verbindung (SYSTEM oder SYS)");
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
            if (psManager.getActive() != null) {
                psManager.runSelection();
            } else if (ov != null && ov.isSourceShowing()) {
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
        neu("run.script", "Ausführen", "Skript ausführen", "F5", () -> {
            if (psManager.getActive() != null) {
                psManager.runScript();
            } else {
                sheets.runScript();
            }
        }).hilfe("SQL: Auswahl oder ganzes Worksheet als Skript. PowerShell: Auswahl oder ganzes Skript");
        neu("run.cancel", "Ausführen", "Abbrechen", "shift F5", () -> {
            Worksheet ws = sheets.getActive();
            boolean psFront = psManager.getActive() != null || consoleView.getInput().isFocusOwner();
            if (psSession.isBusy() && (psFront || ws == null || !ws.isRunning())) {
                psSession.stop();
            } else {
                sheets.cancel();
            }
        });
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
            SchemaProfileView sp = schemaProfiles.getActive();
            ObjectView ov = objects.getActive();
            if (sp != null) {
                sp.load();
            } else if (ov == null) {
                hint("Keine Objektansicht vorn");
            } else {
                ov.refresh();
            }
        });
        neu("view.schemaprofile", "Ansicht", "Schema-Profil", null, () -> {
            OraSession s = manager.getActive();
            if (s == null) {
                hint("Nicht verbunden: Erst eine Verbindung öffnen");
                return;
            }
            String schema = s.getCurrentSchema().isEmpty() ? s.getProfile().getUser().toUpperCase() : s.getCurrentSchema();
            schemaProfiles.open(s.getProfile().getId(), schema);
        }).hilfe("Alle Tabellen des eigenen Schemas auf einen Blick: Zeilen, NULL-Anteile, Zustand der Statistik; im Baum auch für andere Schemata");
        neu("conn.claudeinfo", "Verbindung", "Claude-Info …", null, () -> {
            OraSession s = manager.getActive();
            if (s == null) {
                hint("Nicht verbunden: Erst eine Verbindung öffnen");
                return;
            }
            claudeInfo.open(s.getProfile().getId(), null);
        }).hilfe("Steckbrief des Schemas für Claude als PDF und Markdown: Rechte, Tabellen, Beziehungen, Code, Spatial,"
                + " Oracle Text, DDL – mit „Hinweisen für Claude“ und den Änderungen seit der letzten Claude-Info;"
                + " im Baum auch für andere Schemata");
        neu("conn.claude", "Verbindung", "Claude-Anbindung …", null, () -> new ClaudeLinkDialog(frame, store.list(), claudeShares,
                McpJournal.journalDir(new File(System.getProperty("user.home"))), ClaudeLinkDialog.findProgram()).show())
                .hilfe("MCP-Server für Claude Desktop: was an welcher Verbindung freigegeben ist, der fertige Eintrag und die letzten Aufrufe;"
                        + " freigegeben wird im Baum, je Verbindung");
        neu("conn.grantscript", "Verbindung", "GRANT-Skript …", null, () -> {
            OraSession s = manager.getActive();
            if (s == null) {
                hint("Nicht verbunden: Erst eine Verbindung öffnen");
                return;
            }
            claudeInfo.grantScript(s.getProfile().getId(), null);
        }).hilfe("Fehlende Rechte des Schemas als GRANT-Skript ins Worksheet (direkt an den Benutzer, mit Kontrolle und"
                + " auskommentiertem „Optional zurücknehmen“) – läuft erst, wenn du es ausführst");
        neu("view.textbench", "Ansicht", "Textsuche-Werkbank", "ctrl shift F", () -> {
            OraSession s = manager.getActive();
            if (s == null) {
                hint("Nicht verbunden: Erst eine Verbindung öffnen");
                return;
            }
            textBenches.open(s.getProfile().getId());
        }).hilfe("Oracle-Text-Abfragen ausprobieren: Treffer mit Score, markierte Fundstellen, Erklärbaum, Vorschläge, Beispielkatalog");
        neu("view.map", "Ansicht", "Karte", "alt 5", () -> openView(VIEW_MAP));
        neu("theme.labor", "Ansicht/Thema", "Labor", null, () -> setTheme(Thema.LABOR))
                .schalter(() -> Thema.aktuell() == Thema.LABOR);
        neu("theme.nautik", "Ansicht/Thema", "Nautik", null, () -> setTheme(Thema.NAUTIK))
                .schalter(() -> Thema.aktuell() == Thema.NAUTIK);
        neu("view.theme", "Ansicht", "Thema wechseln", "ctrl T",
                () -> setTheme(Thema.aktuell() == Thema.LABOR ? Thema.NAUTIK : Thema.LABOR));
        neu("view.palette", "Ansicht", "Befehlspalette", "ctrl K", () -> palette.oeffnen());
        neu("map.add", "Karte", "Ergebnis auf Karte", "F7", this::resultToMap)
                .hilfe("Legt das sichtbare Ergebnis mit Geometriespalte als Ebene auf die Karte");
        neu("map.fit", "Karte", "Alles zeigen", null, () -> {
            openView(VIEW_MAP);
            mapView.getCanvas().fit();
        });
        neu("map.selection", "Karte", "Zur Auswahl zoomen", null, () -> {
            openView(VIEW_MAP);
            if (!mapView.getCanvas().zoomToSelection()) {
                hint("Keine Geometrie gewählt. Zeile im Grid oder Geometrie auf der Karte anklicken.");
            }
        });
        neu("map.clear", "Karte", "Karte leeren", null, () -> mapView.getModel().clear());
        neu("map.tiles", "Karte", "Kachelhintergrund (OpenStreetMap)", null, () -> {
            com.dan.oradev.tiles.Basemap b = mapView.getModel().getBasemap();
            b.setEnabled(!b.isEnabled());
            if (b.isEnabled()) {
                openView(VIEW_MAP);
                status.setMessage(mapView.getModel().tileSpace() != null ? "Kachelhintergrund an: " + b.getSource().getHost()
                        : "Kachelhintergrund an; er erscheint unter Daten in Länge/Breite oder SRID 3857");
            }
        }).schalter(() -> mapView.getModel().getBasemap().isEnabled())
                .hilfe("Kacheln von OpenStreetMap unter den Ebenen der Karte; nur für den gezeigten Ausschnitt, mit Zwischenspeicher");
        neu("map.measure", "Karte", "Messen", "ctrl M", () -> {
            openView(VIEW_MAP);
            mapView.getCanvas().setMeasuring(!mapView.getCanvas().isMeasuring());
        }).schalter(() -> mapView.getCanvas().isMeasuring());
        neu("view.chart", "Ansicht", "Diagramm", "ctrl shift D", () -> openView(VIEW_CHART))
                .hilfe("Die Diagramm-Ansicht. F6 legt das sichtbare Ergebnis hinein");
        neu("chart.add", "Ansicht", "Ergebnis als Diagramm", "F6", this::resultToChart)
                .hilfe("Zeigt das sichtbare Ergebnis als Diagramm; die Art schlägt das Programm aus den Spalten vor");
        neu("chart.image", "Ansicht", "Diagramm als Bild speichern …", null, () -> chartView.chooseAndSaveImage())
                .hilfe("Schreibt das gezeigte Diagramm als PNG; der Knopf „Bild“ in der Ansicht legt es auch in die Zwischenablage");
        neu("view.databars", "Ansicht", "Datenbalken im Grid", null, () -> DataBars.setEnabled(!DataBars.isEnabled()))
                .schalter(DataBars::isEnabled)
                .hilfe("Balken hinter den Zahlen jedes Grids; ihr Maßstab kommt aus den geladenen Zeilen");
        neu("view.plan", "Ansicht", "Plan-Graph", "alt 8", () -> openView(VIEW_PLAN))
                .hilfe("Der Ausführungsplan als Graph. F10 im Worksheet füllt ihn");
        neu("view.cockpit", "Ansicht", "DBA-Cockpit", "alt 9", () -> {
            openView(VIEW_COCKPIT);
            cockpitView.refresh();
        }).hilfe("Sitzungen, Sperren, Speicher, ungültige Objekte und teure Anweisungen der verbundenen Datenbank");
        neu("view.spatial", "Ansicht", "Spatial-Werkzeuge", "alt 6", () -> openView(VIEW_SPATIAL));
        neu("ps.new", "PowerShell", "Neues PowerShell-Skript", "ctrl shift P", psManager::newScript);
        neu("view.console", "PowerShell", "Konsole", "alt 7", () -> {
            openView(VIEW_CONSOLE);
            psSession.warmUp();
            consoleView.getInput().requestFocusInWindow();
        }).hilfe("Eingabezeile der gemeinsamen PowerShell-Sitzung");
        neu("ps.restart", "PowerShell", "Sitzung neu starten", null, () -> {
            openView(VIEW_CONSOLE);
            psSession.restart();
        }).hilfe("Beendet den PowerShell-Prozess und startet einen neuen; Variablen sind danach weg");
        neu("view.snippets", "Ansicht", "Schnipsel", "ctrl shift J", () -> {
            openView(VIEW_SNIPPETS);
            snippetView.getFilter().requestFocusInWindow();
        }).hilfe("Alle Textbausteine für SQL und PowerShell nach Gruppen, mit Vorschau; Enter fügt ein");
        neu("ps.result", "PowerShell", "Ergebnis nach PowerShell", "ctrl shift E", () -> {
            ObjectView ov = objects.getActive();
            toPowerShell(ov != null && ov.getCurrentGrid() != null && ov.getCurrentResult() != null
                    ? ov.getCurrentGrid() : sheets.getResultView());
        }).hilfe("Legt das sichtbare Ergebnis als $ergebnis in die PowerShell-Sitzung, eine Eigenschaft je Spalte");
        neu("view.raster", "Ansicht", "Raster-Werkzeuge", "ctrl shift R", () -> openRaster(RasterView.PILL_IMPORT))
                .hilfe("Rasterdateien als GeoRaster laden, über die Sitzung oder mit GDAL; Katalog und GDAL-Installationen");
        neu("raster.import", "Raster", "Rasterdatei laden …", null, () -> openRaster(RasterView.PILL_IMPORT))
                .hilfe("Datei wählen, Plan lesen, laden: Jeder GDAL-Aufruf und das SQL stehen vorher da");
        neu("raster.catalog", "Raster", "GeoRaster-Katalog", null, () -> openRaster(RasterView.PILL_CATALOG))
                .hilfe("Die Tabellen des Schemas mit GeoRaster-Spalte; Einzelheiten und Prüfung als Abfrage im Worksheet");
        neu("raster.gdal", "Raster", "GDAL-Installationen", null, () -> openRaster(RasterView.PILL_GDAL))
                .hilfe("Welche GDAL-Stände der Rechner hat und welcher wofür genommen wird");
        neu("view.vector", "Ansicht", "Vektor-Werkzeuge", "ctrl shift G", this::openVector)
                .hilfe("Vektordateien ansehen oder als Tabelle mit SDO_GEOMETRY laden, über die Sitzung oder mit GDAL");
        neu("vector.import", "Vektor", "Vektordatei laden …", null, this::openVector)
                .hilfe("Datei wählen, Plan lesen, laden: Felder, Spalten, jeder GDAL-Aufruf und das SQL stehen vorher da");
        neu("vector.look", "Vektor", "Vektordatei ansehen", null, () -> {
            openVector();
            vectorView.lookAtFile();
        }).hilfe("Zeigt die gewählte Datei auf der Karte und im Ergebnis-Grid, ohne sie zu laden");
        neu("vector.export", "Vektor", "Als Vektordatei exportieren …", null, () -> openVectorExport(null, null, false))
                .hilfe("Tabelle, Abfrage oder geladene Zeilen als GeoPackage, Shapefile, GeoJSON, KML, GPX oder CSV mit WKT schreiben");
        for (final SpatialTool tool : SpatialTool.values()) {
            neu("spatial." + tool.name().toLowerCase(java.util.Locale.ROOT), "Spatial", tool.getTitle(), null,
                    () -> openTool(tool)).hilfe(tool.getHint());
        }
    }

    // ------------------------------------------------------------------ PowerShell und Schnipsel

    /** Strg+Alt+P: das Worksheet bzw. das PowerShell-Skript vorn als Bericht exportieren. */
    private void exportSheet() {
        PsScript ps = psManager.getActive();
        if (ps != null) {
            sheets.getReportExport().exportListing(PsManager.listingSource(ps));
        } else {
            sheets.exportWorksheet();
        }
    }

    /** Strg+O: Die Endung entscheidet, ob die Datei als Worksheet oder als PowerShell-Skript aufgeht. */
    private void addPowerShellButton(final ResultGrid grid) {
        grid.addFooterButton("PowerShell", () -> toPowerShell(grid))
                .setToolTipText("Ergebnis als $ergebnis in die PowerShell-Sitzung legen (Strg+Umschalt+E)");
    }

    /** Übergibt das Ergebnis eines Grids als {@code $ergebnis} an die PowerShell-Sitzung. */
    private void toPowerShell(final ResultGrid grid) {
        if (grid.getResult() == null) {
            hint("Kein Ergebnis da. Erst eine Abfrage ausführen.");
            return;
        }
        if (psSession.isBusy()) {
            hint("PowerShell läuft noch. Umschalt+F5 bricht ab.");
            return;
        }
        // Erst alle Zeilen laden: In PowerShell soll das ganze Ergebnis stehen, nicht nur die erste Seite
        grid.whenComplete(() -> {
            ResultCursor c = grid.getResult();
            if (c == null) {
                return;
            }
            int token = psBridge.offer(c);
            openView(VIEW_CONSOLE);
            psSession.run("$global:ergebnis = @(Get-OraGrid -Token " + token + ")\n"
                    + "'$ergebnis: ' + $ergebnis.Count + ' Zeilen, ' + " + c.getColumns().size() + " + ' Spalten'",
                    "Ergebnis → $ergebnis", "Ergebnis nach PowerShell");
        });
    }

    private void openAny() {
        File f = FileChoice.open(frame, FileChoice.SQL, "Datei öffnen", FileChoice.SCRIPTS);
        if (f == null) {
            return;
        }
        if (PsManager.isPowerShellFile(f)) {
            try {
                psManager.open(f);
            } catch (IOException ex) {
                hint("Öffnen fehlgeschlagen: " + ex.getMessage());
            }
        } else {
            sheets.openFile(f);
        }
    }

    /** Fügt einen Schnipsel in den Editor seiner Sprache ein; liegt keiner vorn, entsteht ein neuer. */
    public void insertSnippet(Snippet snippet) {
        if (snippet.getLanguage() == Snippet.Language.POWERSHELL) {
            PsScript s = psManager.getActive();
            if (s == null) {
                s = psManager.newScript();
            }
            SnippetInsert.into(s.getEditor(), snippet);
            dock.showView(s.getId());
            s.getEditor().requestFocusInWindow();
        } else {
            Worksheet ws = psManager.getActive() != null ? null : sheets.getActive();
            if (ws == null) {
                ws = sheets.newWorksheet(null);
            }
            SnippetInsert.into(ws.getEditor(), snippet);
            dock.showView(ws.getId());
            ws.getEditor().requestFocusInWindow();
        }
        status.setMessage("Schnipsel „" + snippet.getName() + "“ eingefügt");
    }

    /**
     * Strg+J: die Auswahl der Bausteine an der Schreibmarke des aktiven
     * Editors, in dessen Sprache. Ohne Editor öffnet sich die Ansicht mit allen.
     */
    private void chooseSnippet() {
        if (snippetPopup != null && snippetPopup.isShowing()) {
            snippetPopup.close();
            return;
        }
        PsScript ps = psManager.getActive();
        Worksheet ws = ps == null ? sheets.getActive() : null;
        final SqlEditor editor = ps != null ? ps.getEditor() : ws != null ? ws.getEditor() : null;
        if (editor == null) {
            openView(VIEW_SNIPPETS);
            snippetView.getFilter().requestFocusInWindow();
            return;
        }
        Snippet.Language language = ps != null ? Snippet.Language.POWERSHELL : Snippet.Language.SQL;
        List<Snippet> fitting = new java.util.ArrayList<Snippet>();
        for (Snippet s : snippetStore.list()) {
            if (s.getLanguage() == language) {
                fitting.add(s);
            }
        }
        javax.swing.JTextPane pane = editor.getTextComponent();
        java.awt.Point below = new java.awt.Point(0, 0);
        int lineHeight = pane.getFontMetrics(pane.getFont()).getHeight();
        try {
            java.awt.geom.Rectangle2D r = pane.modelToView2D(pane.getCaretPosition());
            if (r != null) {
                below = new java.awt.Point((int) r.getX(), (int) (r.getY() + r.getHeight()));
                lineHeight = (int) Math.ceil(r.getHeight());
            }
        } catch (javax.swing.text.BadLocationException ex) {
            // ohne Lage der Schreibmarke geht die Auswahl oben links im Editor auf
        }
        javax.swing.SwingUtilities.convertPointToScreen(below, pane);
        snippetPopup = SnippetPopup.show(frame, below, lineHeight, language == Snippet.Language.SQL ? "SQL" : "PowerShell",
                fitting, chosen -> {
                    SnippetInsert.into(editor, chosen);
                    editor.requestFocusInWindow();
                    status.setMessage("Schnipsel „" + chosen.getName() + "“ eingefügt");
                });
    }

    /** Speichert die Auswahl (sonst den ganzen Text) des aktiven Editors als eigenen Schnipsel. */
    private void saveSnippet() {
        PsScript ps = psManager.getActive();
        Worksheet ws = ps == null ? sheets.getActive() : null;
        if (ps == null && ws == null) {
            hint("Kein Editor vorn, aus dem sich ein Schnipsel speichern ließe");
            return;
        }
        SqlEditor editor = ps != null ? ps.getEditor() : ws.getEditor();
        String text = editor.getSelectedText();
        if (text == null || text.trim().isEmpty()) {
            text = editor.getText();
        }
        if (text.trim().isEmpty()) {
            hint("Der Editor ist leer");
            return;
        }
        String name = FOptionPane.showInputDialog(frame, "Name des Schnipsels:", "Schnipsel speichern",
                FOptionPane.QUESTION_MESSAGE);
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        saveSnippet(name, ps != null ? Snippet.Language.POWERSHELL : Snippet.Language.SQL, text);
    }

    /** Legt einen eigenen Schnipsel im Datenordner ab und zeigt ihn in der Liste. */
    public boolean saveSnippet(String name, Snippet.Language language, String text) {
        try {
            Snippet s = snippetStore.save(name, language, text);
            snippetView.reload();
            status.setMessage("Schnipsel „" + s.getName() + "“ gespeichert");
            return true;
        } catch (IOException ex) {
            hint("Schnipsel nicht gespeichert: " + ex.getMessage());
            return false;
        }
    }

    private boolean deleteSnippet(Snippet snippet) {
        int answer = FOptionPane.showConfirmDialog(frame, "Schnipsel „" + snippet.getName() + "“ löschen?", "Löschen",
                FOptionPane.YES_NO_OPTION);
        if (answer != FOptionPane.YES_OPTION) {
            return false;
        }
        boolean gone = snippetStore.delete(snippet);
        status.setMessage(gone ? "Schnipsel „" + snippet.getName() + "“ gelöscht" : "Schnipsel ließ sich nicht löschen");
        return gone;
    }

    // ------------------------------------------------------------------ Raster

    /** Öffnet den Werkzeugkasten für Raster mit einem seiner Abschnitte. */
    public void openRaster(int pill) {
        boolean wasOpen = dock.isOpen(VIEW_RASTER);
        openView(VIEW_RASTER);
        rasterView.getPills().select(pill);
        if (!wasOpen) {
            rasterView.connectionChanged();
        }
    }

    /** Öffnet den Werkzeugkasten für Vektordaten. */
    public void openVector() {
        boolean wasOpen = dock.isOpen(VIEW_VECTOR);
        openView(VIEW_VECTOR);
        vectorView.selectPill(VectorView.PILL_IMPORT);
        if (!wasOpen) {
            vectorView.connectionChanged();
        }
    }

    /**
     * Öffnet den Abschnitt „Export" des Werkzeugkastens für Vektordaten.
     *
     * @param cursor das Ergebnis, das exportiert werden soll; {@code null}: Der Abschnitt nimmt, was die Ergebnisfläche zeigt
     * @param layer  {@code true}: die Zeilen einer Kartenebene, so wie sie im Speicher liegen
     */
    public void openVectorExport(ResultCursor cursor, String name, boolean layer) {
        // vor dem Öffnen festhalten: Liegt die Ansicht Vektor gleich vor dem Worksheet, zeigt die Ergebnisfläche dessen Ergebnis nicht mehr
        ResultCursor subject = cursor != null ? cursor : sheets.getResultView().getResult();
        String subjectName = cursor != null ? name : sheets.getActive() == null ? "Ergebnis" : sheets.getActive().getName();
        boolean wasOpen = dock.isOpen(VIEW_VECTOR);
        openView(VIEW_VECTOR);
        if (!wasOpen) {
            vectorView.connectionChanged();
        }
        if (subject == null) {
            vectorView.selectPill(VectorView.PILL_EXPORT);
            vectorView.getExportPanel().takeCurrent();
            return;
        }
        // das Ergebnis bleibt in der Ergebnisfläche stehen, damit sich dort Zeilen für „nur die Auswahl" wählen lassen
        sheets.showForeign(subject);
        if (layer) {
            vectorView.exportLayer(subject, subjectName);
        } else {
            vectorView.exportResult(subject, subjectName);
        }
    }

    /** Was der Werkzeugkasten für Vektordaten braucht; Verbindung, Passwort und Worksheets teilt er mit dem für Raster. */
    private final class VectorHost implements VectorView.Host {

        private final RasterHost shared = new RasterHost();

        @Override
        public SqlRunner runner() {
            return shared.runner();
        }

        @Override
        public String user() {
            return shared.user();
        }

        @Override
        public String gdalDatabase() {
            return shared.gdalDatabase();
        }

        @Override
        public char[] password() {
            return shared.password();
        }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            shared.toWorksheet(title, sql, run);
        }

        @Override
        public void status(String text) {
            status.setMessage(text);
        }

        @Override
        public java.awt.Window window() {
            return shared.window();
        }

        @Override
        public void changed() {
            sheets.refreshTransactionState();
        }

        @Override
        public ResultCursor currentResult() {
            return sheets.getResultView().getResult();
        }

        @Override
        public String resultName() {
            return sheets.getActive() == null ? "Ergebnis" : sheets.getActive().getName();
        }

        @Override
        public int[] selectedRows(ResultCursor cursor) {
            if (cursor == null) {
                return null;
            }
            ResultGrid grid = sheets.getResultView();
            if (grid.getResult() == cursor) {
                int[] rows = grid.getTable().getSelectedRows();
                if (rows.length > 0) {
                    return rows;
                }
            }
            // sonst die Auswahl der Karte, wenn sie in dieser Ebene liegt
            com.dan.oradev.map.MapLayer selected = mapView.getModel().getSelectedLayer();
            if (selected != null && selected.getCursor() == cursor && mapView.getModel().getSelectedRow() >= 0) {
                return new int[] {mapView.getModel().getSelectedRow()};
            }
            return null;
        }

        @Override
        public boolean confirmReplace(java.io.File file) {
            return FOptionPane.showConfirmDialog(frame, "Die Datei „" + file.getName() + "“ gibt es schon. Ersetzen?", "Exportieren",
                    FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
        }

        @Override
        public void showFile(String name, ResultCursor cursor) {
            sheets.showForeign(cursor);
            openView(WorksheetManager.VIEW_RESULT);
            mapLink.show(cursor, name);
        }

        @Override
        public void tableToMap(final String table) {
            SqlRunner r = runner();
            if (r == null) {
                status.setMessage("Nicht verbunden");
                return;
            }
            r.run(new Object(), com.dan.oradev.sql.SqlScriptSplitter.split("SELECT * FROM " + table), false, new RunListener() {
                @Override
                public void statementStarted(com.dan.oradev.sql.SqlStatement st, int index, int total) { }

                @Override
                public void message(Tone tone, String text) { }

                @Override
                public void resultSet(ResultCursor cursor) {
                    mapLink.show(cursor, table);
                }

                @Override
                public void statementFailed(com.dan.oradev.sql.SqlStatement st, OraError error) {
                    status.setMessage(table + " nicht auf der Karte: " + error.firstLine());
                }

                @Override
                public void statementDone(com.dan.oradev.sql.SqlStatement st, boolean ok, long millis, int rows) { }

                @Override
                public void finished(int statements, int errors, long millis, boolean cancelled) { }
            });
        }
    }

    /** Was der Werkzeugkasten für Raster von Verbindung und Worksheets braucht. */
    private final class RasterHost implements RasterView.Host {
        @Override
        public SqlRunner runner() {
            OraSession s = manager.getActive();
            return s == null ? null : sheets.runner(s.getProfile().getId());
        }

        @Override
        public String user() {
            OraSession s = manager.getActive();
            return s == null ? "" : s.getProfile().getUser();
        }

        @Override
        public String gdalDatabase() {
            OraSession s = manager.getActive();
            if (s == null) {
                return null;
            }
            ConnectionProfile p = s.getProfile();
            // rechner:port/dienst braucht keine tnsnames.ora; eine SID lässt sich so nicht nennen, dann bleibt ihr Name als Alias
            return p.isSid() || p.getHost().isEmpty() ? p.getService() : p.getHost() + ":" + p.getPort() + "/" + p.getService();
        }

        @Override
        public char[] password() {
            OraSession s = manager.getActive();
            if (s == null) {
                return null;
            }
            ConnectionProfile p = s.getProfile();
            if (p.isSavePassword()) {
                try {
                    char[] pw = vault.load(p.getId());
                    if (pw != null && pw.length > 0) {
                        return pw;
                    }
                } catch (Exception ex) {
                    AppLog.warn("Gemerktes Passwort nicht lesbar: " + ConnectionManager.describeError(ex));
                }
            }
            // nicht gemerkt: einmal fragen, nichts ablegen
            return PasswordPrompt.ask(frame, p);
        }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            Worksheet ws = sheets.newWorksheet(null);
            ws.getEditor().insert(sql);
            if (run) {
                sheets.run(ws);
            } else {
                status.setMessage(title + ": steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
            }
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
        public Window window() {
            return frame;
        }

        @Override
        public void changed() {
            sheets.refreshTransactionState();
        }

        @Override
        public void toMap(File file, RasterFile info) {
            mapLink.showFile(file, info);
        }

        @Override
        public void loadedToMap(final RasterTarget target, final String id) {
            SqlRunner r = runner();
            if (r == null) {
                status.setMessage("Nicht verbunden");
                return;
            }
            r.query(RasterSql.refOf(target, id), 2, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    try {
                        if (rows.isEmpty() || rows.get(0)[0] == null) {
                            status.setMessage("In " + target.getTable() + " gibt es kein Raster mit " + target.getIdColumn() + " = " + id);
                            return;
                        }
                        mapLink.showRaster(new RasterRef(rows.get(0)[0], Long.parseLong(rows.get(0)[1].trim())),
                                target.getTable() + " · " + id);
                    } catch (NumberFormatException ex) {
                        status.setMessage("Der Verweis auf das Raster ließ sich nicht lesen");
                    }
                }

                @Override
                public void failed(OraError error) {
                    status.setMessage("Raster nicht gefunden: " + error.firstLine());
                }
            });
        }
    }

    // ------------------------------------------------------------------ Spatial-Werkzeuge

    /** Öffnet den Werkzeugkasten mit einem Werkzeug. */
    public void openTool(SpatialTool tool) {
        openView(VIEW_SPATIAL);
        spatialView.reloadSources();
        spatialView.setTool(tool);
        spatialView.refresh();
    }

    /** Was der Werkzeugkasten von Karte und Worksheets braucht. */
    private final class SpatialHost implements SpatialView.Host {
        @Override
        public List<SpatialSource> sources() {
            List<SpatialSource> out = new ArrayList<SpatialSource>();
            List<MapLayer> layers = mapView.getModel().getLayers();
            for (int i = layers.size() - 1; i >= 0; i--) {
                MapLayer l = layers.get(i);
                ResultCursor c = l.getCursor();
                String sql = c.getStatement() == null ? "" : c.getStatement().getText();
                String column = c.getColumns().get(l.getColumn()).getName();
                Matcher m = PLAIN_TABLE.matcher(sql);
                if (m.matches()) {
                    out.add(SpatialSource.table(l.getName(), m.group(1), column, l.getSrid(), l.isGeodetic()));
                } else {
                    out.add(SpatialSource.query(l.getName(), sql, column, l.getSrid(), l.isGeodetic()));
                }
            }
            return out;
        }

        @Override
        public Geometry selectedGeometry() {
            MapLayer l = mapView.getModel().getSelectedLayer();
            MapLayer.Feature f = l == null ? null : l.getFeature(mapView.getModel().getSelectedRow());
            return f == null ? null : f.getGeometry();
        }

        @Override
        public Geometry mapCenter() {
            double[] c = mapView.getCanvas().getCenterPoint();
            if (c == null) {
                return null;
            }
            return new Geometry(2001, mapSrid(), java.util.Collections.singletonList(
                    new Geometry.Part(Geometry.Part.Type.POINT, new double[] {round(c[0]), round(c[1])}, false)));
        }

        @Override
        public double[] mapWindow() {
            double[] w = mapView.getCanvas().getWindow();
            if (w == null || !dock.isOpen(VIEW_MAP)) {
                return null;
            }
            return new double[] {round(w[0]), round(w[1]), round(w[2]), round(w[3])};
        }

        @Override
        public int mapSrid() {
            return mapView.getModel().getSrid();
        }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            Worksheet ws = sheets.newWorksheet(null);
            ws.getEditor().insert(sql);
            if (run) {
                mapLink.request(ws.getName());
                sheets.run(ws);
            } else {
                status.setMessage(title + ": SQL steht in " + ws.getName());
            }
        }

        /** Koordinaten aus dem Kartenausschnitt auf sieben Stellen: genug für Zentimeter, lesbar im SQL. */
        private double round(double v) {
            return Math.abs(v) > 1e9 ? v : Math.round(v * 1e7) / 1e7;
        }
    }

    /** Doppelklick auf eine nicht dargestellte Ebene: Umrechnen ins System der Karte anbieten. */
    private void offerTransform(MapLayer layer) {
        if (!mapView.getModel().hasSpace()) {
            return;
        }
        int srid = mapView.getModel().getSrid();
        openTool(SpatialTool.TRANSFORM);
        spatialView.setSource(layer.getName());
        spatialView.setTargetSrid(String.valueOf(srid));
        status.setMessage(layer.getName() + " lässt sich nach SRID " + srid + " umrechnen: „Ausführen“ im Werkzeug");
    }

    // ------------------------------------------------------------------ Kachelhintergrund

    /** Stellt den Kachelhintergrund her, wie er beim letzten Beenden war; beim ersten Mal ist er aus. */
    private void restoreBasemap() {
        com.dan.oradev.tiles.Basemap b = mapView.getModel().getBasemap();
        String address = settings.get("karte.kacheln.adresse", "");
        try {
            b.setSource(com.dan.oradev.tiles.TileSource.of(address));
        } catch (IllegalArgumentException ex) {
            status.setMessage("Adresse der Kacheln verworfen (" + ex.getMessage() + "); es gilt OpenStreetMap");
        }
        b.setDim(settings.getInt("karte.kacheln.dunkel", 60));
        b.setEnabled(settings.getInt("karte.kacheln", 0) == 1);
    }

    private void saveBasemap() {
        com.dan.oradev.tiles.Basemap b = mapView.getModel().getBasemap();
        settings.putInt("karte.kacheln", b.isEnabled() ? 1 : 0);
        settings.putInt("karte.kacheln.dunkel", b.getDim());
        settings.put("karte.kacheln.adresse", b.getSource().isOsm() ? "" : b.getSource().getTemplate());
    }

    /** Fragt die Adresse der Kacheln ab und übernimmt sie. */
    private void editTileSource() {
        com.dan.oradev.tiles.Basemap b = mapView.getModel().getBasemap();
        com.dan.oradev.tiles.TileSource next = com.dan.oradev.tiles.TileSourceDialog.ask(frame, b.getSource());
        if (next != null && !next.equals(b.getSource())) {
            b.setSource(next);
            status.setMessage("Kacheln kommen jetzt von " + next.getHost() + (next.isOsm() ? " (Standard)" : ""));
        }
    }

    /** Öffnet eine Webseite im Browser des Systems. */
    private void openLink(String address) {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(address));
                status.setMessage("Im Browser geöffnet: " + address);
                return;
            }
        } catch (IOException | RuntimeException ex) {
            status.setMessage("Browser nicht erreichbar (" + ex.getMessage() + "): " + address);
            return;
        }
        status.setMessage("Kein Browser erreichbar: " + address);
    }

    /** Die Seite von OpenStreetMap, auf der man einen Fehler in der Karte meldet, für die Mitte des Ausschnitts. */
    public String fixTheMapAddress() {
        com.dan.oradev.tiles.TileMath.Space space = mapView.getModel().tileSpace();
        double[] c = mapView.getCanvas().getCenterPoint();
        if (space == null || c == null) {
            return null;
        }
        double[] ll = space == com.dan.oradev.tiles.TileMath.Space.GEO ? c
                : com.dan.oradev.tiles.TileMath.toLonLat(space, c[0], c[1]);
        int zoom = Math.max(1, Math.min(19, mapView.getModel().getBasemap().getLastZoom()));
        return String.format(java.util.Locale.ROOT, "https://www.openstreetmap.org/fixthemap?lat=%.5f&lon=%.5f&zoom=%d", ll[1], ll[0],
                zoom);
    }

    /** Rechtsklick auf die Karte. */
    private void mapMenu(java.awt.Point at, Object[] hit) {
        JPopupMenu menu = OraLook.popup();
        MapLayer l = hit == null ? null : (MapLayer) hit[0];
        final MapLayer.Feature f = l == null ? null : l.getFeature(((Integer) hit[1]).intValue());
        if (f != null) {
            menu.add(OraLook.menuItem("WKT kopieren", () -> copy(f.getGeometry().toWkt(), "WKT")));
            menu.add(OraLook.menuItem("SDO_GEOMETRY ins Worksheet", () -> sheets.insertText(f.getGeometry().toSdoLiteral())));
            menu.add(OraLook.menuItem("Im Umkreis suchen …", () -> openTool(SpatialTool.WITHIN)));
            menu.add(OraLook.menuItem("Nächste Nachbarn …", () -> openTool(SpatialTool.NEAREST)));
            menu.add(OraLook.menuItem("Zur Auswahl zoomen", () -> mapView.getCanvas().zoomToSelection()));
        }
        menu.add(OraLook.menuItem("Zeilen im Kartenausschnitt …", () -> openTool(SpatialTool.WINDOW)));
        menu.add(OraLook.menuItem(mapView.getCanvas().isMeasuring() ? "Messen beenden" : "Messen",
                () -> mapView.getCanvas().setMeasuring(!mapView.getCanvas().isMeasuring())));
        menu.add(OraLook.menuItem("Alles zeigen", () -> mapView.getCanvas().fit()));
        final String fix = mapView.getModel().getBasemap().isEnabled() && mapView.getModel().getBasemap().getSource().isOsm()
                ? fixTheMapAddress() : null;
        if (fix != null) {
            menu.addSeparator();
            menu.add(OraLook.menuItem("Fehler in der Karte melden (openstreetmap.org) …", () -> openLink(fix)));
        }
        menu.show(mapView.getCanvas(), at.x, at.y);
    }

    private void copy(String text, String what) {
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
            status.setMessage(what + " in der Zwischenablage (" + text.length() + " Zeichen)");
        } catch (RuntimeException ex) {
            status.setMessage("Zwischenablage nicht erreichbar: " + ex.getMessage());
        }
    }

    @Override
    public void spatialTools(final CatalogNode node) {
        final String name = node.getOwner() + "." + node.getName();
        openView(VIEW_SPATIAL);
        spatialView.reloadSources();
        if (spatialView.setSource(name)) {
            return;
        }
        spatialView.setTable(name, "");
        SqlRunner r = sheets.runner(node.getProfileId());
        if (r == null) {
            return;
        }
        // Die Geometriespalte aus dem Katalog nachtragen
        r.query("SELECT column_name FROM all_tab_columns WHERE owner = " + Sql.lit(node.getOwner()) + " AND table_name = "
                + Sql.lit(node.getName()) + " AND data_type = 'SDO_GEOMETRY' ORDER BY column_id", 1,
                new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> rows) {
                        if (!rows.isEmpty() && name.equals(spatialView.getTableText()) && spatialView.getColumnText().isEmpty()) {
                            spatialView.setTable(name, rows.get(0)[0]);
                        }
                    }

                    @Override
                    public void failed(OraError error) {
                        status.setMessage("Geometriespalte nicht ermittelt: " + error.firstLine());
                    }
                });
    }

    /** F6: das Ergebnis, das gerade vorn liegt (Daten einer Objektansicht, sonst das Worksheet), als Diagramm. */
    private void resultToChart() {
        ObjectView ov = objects.getActive();
        ResultGrid grid = ov == null ? null : ov.getCurrentGrid();
        if (grid == null || grid.getResult() == null) {
            grid = sheets.getResultView();
        }
        if (grid.getResult() == null) {
            hint("Kein Ergebnis da. Erst eine Abfrage ausführen.");
        } else {
            chartLink.show(grid);
        }
    }

    /** F7: das Ergebnis, das gerade vorn liegt (Daten einer Objektansicht, sonst das Worksheet), auf die Karte. */
    private void resultToMap() {
        ObjectView ov = objects.getActive();
        ResultCursor c = ov == null ? null : ov.getCurrentResult();
        String name = ov == null ? null : ov.getLayerName();
        if (c == null || c.geometryColumn() < 0) {
            Worksheet ws = sheets.getActive();
            c = sheets.getResultView().getResult();
            name = ws == null ? "Ergebnis" : ws.getName();
        }
        if (c == null) {
            hint("Kein Ergebnis da. Erst eine Abfrage mit Geometriespalte ausführen.");
        } else if (mapLink.show(c, name) == null) {
            hint("Dieses Ergebnis hat keine Geometriespalte (SDO_GEOMETRY).");
        }
    }

    @Override
    public void showOnMap(CatalogNode node) {
        ObjectView ov = objects.open(node);
        if (ov == null || !ov.select("Daten")) {
            return;
        }
        if (ov.getCurrentResult() != null) {
            mapLink.show(ov.getCurrentResult(), ov.getLayerName());
        } else {
            mapLink.request(ov.getLayerName());
        }
    }

    private void build() {
        frame.setLogoType(FIconType.DATABASE);
        // Fenster und Taskleiste tragen dasselbe Symbol wie die .exe
        frame.setIconImages(AppIcon.images());

        bar("conn.new", FIconType.ADD, "Verbindung");
        bar("conn.connect", new FIconCustomPlug(), "Verbinden");
        bar("conn.disconnect", new FIconCustomUnplug(), "Trennen");
        commandBar.addDivider();
        bar("sheet.new", new FIconCustomSheet(), "Worksheet");
        bar("ps.new", new FIconCustomPrompt(), "PS-Skript");
        bar("sheet.open", new FIconCustomFolder(), "Öffnen");
        bar("sheet.save", FIconType.SAVE, "Speichern");
        bar("sheet.exportSheet", new FIconCustomPdf(), "PDF");
        commandBar.addDivider();
        bar("run.statement", new FIconCustomPlay(), "Anweisung");
        bar("run.script", new FIconCustomScript(), "Skript");
        bar("run.cancel", new FIconCustomStop(), "Abbrechen");
        bar("run.plan", new FIconCustomPlan(), "Plan");
        bar("tx.commit", new FIconCustomCheck(), "Commit");
        bar("tx.rollback", new FIconCustomUndo(), "Rollback");
        commandBar.addDivider();
        bar("map.add", new FIconCustomMap(), "Karte");
        bar("chart.add", new FIconCustomChart(), "Diagramm");
        bar("view.raster", new FIconCustomRaster(), "Raster");
        bar("view.vector", new FIconCustomVector(), "Vektor");
        bar("view.cockpit", new FIconCustomGauge(), "Cockpit");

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
        if (settings.getInt("view." + VIEW_MAP + ".open", 0) == 1) {
            openView(VIEW_MAP);
        }
        for (String id : new String[] {VIEW_SPATIAL, VIEW_CONSOLE, VIEW_SNIPPETS, VIEW_PLAN, VIEW_COCKPIT, VIEW_RASTER, VIEW_VECTOR, VIEW_CHART}) {
            if (settings.getInt("view." + id + ".open", 0) == 1) {
                openView(id);
            }
        }
        dock.showView(WorksheetManager.VIEW_RESULT);
        dock.restoreState(settings);
        int restored = sheets.restoreSession(settings) + psManager.restoreSession(settings);
        if (restored == 0) {
            dock.showView(VIEW_START);
        }
        dock.restoreFront(settings);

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
            tintScrollBars(palette);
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
        ThemeTint.install();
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
                warnExpiry(session);
            }

            @Override
            public void sessionClosed(OraSession session) {
                AppLog.info("Getrennt: " + session.getProfile().shortLabel());
                refreshProfiles();
            }

            @Override
            public void activeSessionChanged(OraSession session) {
                status.setSession(session);
                if (dock.isOpen(VIEW_RASTER)) {
                    rasterView.connectionChanged();
                }
                if (dock.isOpen(VIEW_VECTOR)) {
                    vectorView.connectionChanged();
                }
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
        inboxWatch.start();
    }

    // ------------------------------------------------------------------ Skripte von Claude

    /** Sieht in den Eingang und bringt den Hinweis in der Statuszeile auf den Stand; meldet, was neu ist. */
    public void checkInbox() {
        if (shutDown.get()) {
            return;
        }
        List<ScriptInbox.Script> before = waiting;
        waiting = inbox.list();
        for (String p : inbox.problems()) {
            AppLog.warn("Eingang: " + p);
        }
        ScriptInbox.Script last = null;
        for (ScriptInbox.Script s : waiting) {
            if (!before.contains(s)) {
                AppLog.info("Skript von Claude für " + s.getConnection() + ": " + s.getTitle());
                last = s;
            }
        }
        int n = waiting.size();
        status.setNotice(n == 0 ? "" : n == 1 ? "1 Skript von Claude" : n + " Skripte von Claude",
                n == 1 ? "In einem neuen Worksheet öffnen" : "Auswählen und in einem neuen Worksheet öffnen", this::openWaiting);
        if (last != null) {
            status.setMessage("„" + last.getTitle() + "“ für " + last.getConnection() + " – ein Klick links öffnet es, ausgeführt wird nichts");
        }
    }

    /** Eines öffnet sich gleich, bei mehreren kommt eine Auswahl. */
    private void openWaiting(JComponent anchor, int x) {
        checkInbox();
        if (waiting.isEmpty()) {
            hint("Es wartet kein Skript von Claude");
        } else if (waiting.size() == 1) {
            openScript(waiting.get(0));
        } else {
            JPopupMenu m = waitingMenu();
            m.show(anchor, x, -m.getPreferredSize().height);
        }
    }

    private JPopupMenu waitingMenu() {
        JPopupMenu m = OraLook.popup();
        String today = new SimpleDateFormat("dd.MM.").format(new Date());
        for (ScriptInbox.Script s : waiting) {
            Date d = new Date(s.getTime());
            String day = new SimpleDateFormat("dd.MM.").format(d);
            m.add(OraLook.menuItem("„" + s.getTitle() + "“ · " + s.getConnection() + " · " + (day.equals(today) ? "" : day + " ")
                    + new SimpleDateFormat("HH:mm").format(d), () -> openScript(s)));
        }
        m.addSeparator();
        m.add(OraLook.menuItem("Alle öffnen", () -> {
            for (ScriptInbox.Script s : new ArrayList<ScriptInbox.Script>(waiting)) {
                openScript(s);
            }
        }));
        m.add(OraLook.menuItem("Alle verwerfen …", () -> {
            if (discardAsker.getAsBoolean()) {
                for (ScriptInbox.Script s : waiting) {
                    inbox.take(s);
                }
                status.setMessage("Verworfen, was von Claude wartete");
                checkInbox();
            }
        }));
        return m;
    }

    private boolean askDiscard() {
        return FOptionPane.showConfirmDialog(frame, waiting.size() + " Skripte von Claude ungelesen verwerfen?", "Verwerfen",
                FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    /** Öffnet ein Skript in einem neuen Worksheet für seine Verbindung. Es verbindet nicht und führt nichts aus. */
    private void openScript(ScriptInbox.Script s) {
        if (!inbox.take(s)) {
            hint("„" + s.getTitle() + "“ ist schon geöffnet");
            checkInbox();
            return;
        }
        ConnectionProfile p = s.getProfileId() == null ? null : store.find(s.getProfileId());
        sheets.openFromClaude(s.getTitle(), s.getSql(), p == null ? null : p.getId());
        checkInbox();
        status.setMessage(ScriptInbox.describe(SqlScriptSplitter.split(s.getSql())) + (p == null
                ? ". Die Verbindung „" + s.getConnection() + "“ gibt es nicht mehr, oben im Worksheet eine wählen."
                : ". Es läuft erst, wenn du es ausführst."));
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
        } else if (VIEW_MAP.equals(id)) {
            dock.addView(new DockView(id, "Karte", mapView, new FIconCustomMap(), true),
                    DockPane.storedZone(settings, id, DockZone.RIGHT));
        } else if (VIEW_CONSOLE.equals(id)) {
            dock.addView(new DockView(id, "PowerShell", consoleView, new FIconCustomPrompt(), true),
                    DockPane.storedZone(settings, id, DockZone.BOTTOM));
        } else if (VIEW_SNIPPETS.equals(id)) {
            dock.addView(new DockView(id, "Schnipsel", snippetView, new FIconCustomScript(), true),
                    DockPane.storedZone(settings, id, DockZone.LEFT));
        } else if (VIEW_PLAN.equals(id)) {
            dock.addView(new DockView(id, "Plan", planView, new FIconCustomPlan(), true),
                    DockPane.storedZone(settings, id, DockZone.RIGHT));
        } else if (VIEW_COCKPIT.equals(id)) {
            dock.addView(new DockView(id, "Cockpit", cockpitView, new FIconCustomGauge(), true),
                    DockPane.storedZone(settings, id, DockZone.CENTER));
        } else if (VIEW_RASTER.equals(id)) {
            dock.addView(new DockView(id, "Raster", rasterView, new FIconCustomRaster(), true),
                    DockPane.storedZone(settings, id, DockZone.CENTER));
        } else if (VIEW_VECTOR.equals(id)) {
            dock.addView(new DockView(id, "Vektor", vectorView, new FIconCustomVector(), true),
                    DockPane.storedZone(settings, id, DockZone.CENTER));
        } else if (VIEW_SPATIAL.equals(id)) {
            dock.addView(new DockView(id, "Spatial", spatialView, new FIconCustomMap(), true),
                    DockPane.storedZone(settings, id, DockZone.LEFT));
        } else if (VIEW_CHART.equals(id)) {
            dock.addView(new DockView(id, "Diagramm", chartView, new FIconCustomChart(), true),
                    DockPane.storedZone(settings, id, DockZone.RIGHT));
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
        ThemeTint.tint(frame.getRootPane());
        ThemeTint.tintOtherWindows(frame);
        if (palette != null) {
            tintScrollBars(palette);
        }
        startScroll.setBodyColor(OraLook.bg());
        status.setThemeName(t.name);
        frame.repaint();
    }

    /** Gibt gewöhnlichen Rollbalken das Aussehen der übrigen; Swing malt sie hell, die Befehlspalette bringt so einen mit. */
    private static void tintScrollBars(Container c) {
        for (Component child : c.getComponents()) {
            if (child instanceof JScrollBar) {
                JScrollBar bar = (JScrollBar) child;
                boolean upright = bar.getOrientation() == JScrollBar.VERTICAL;
                bar.setUI(new FScrollBarUI(OraLook.primary()));
                bar.setBackground(OraLook.surface());
                bar.setPreferredSize(upright ? new Dimension(10, 0) : new Dimension(0, 10));
            } else if (child instanceof Container) {
                tintScrollBars((Container) child);
            }
        }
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
            checkShare(p);
        } catch (Exception ex) {
            fail("Profil nicht gespeichert", ex);
        }
        refreshProfiles();
        connectionsView.selectProfile(p.getId());
    }

    /** Eine Freigabe für Claude gilt für ein Ziel und braucht das gemerkte Passwort; ändert sich eins davon, ist sie weg. */
    private void checkShare(ConnectionProfile p) throws IOException {
        boolean lost = claudeShares.dropStale(p);
        if (!lost && !p.isSavePassword() && !claudeShares.of(p).isEmpty()) {
            claudeShares.remove(p.getId());
            lost = true;
        }
        if (lost) {
            hint("„" + p.getName() + "“ ist für Claude nicht mehr freigegeben: Anmeldung, Ziel oder „Passwort merken“ haben sich geändert.");
        }
    }

    @Override
    public void shareWithClaude(ConnectionProfile profile) {
        ConnectionProfile saved = store.find(profile.getId());
        ConnectionProfile p = saved == null ? profile : saved;
        applyShare(p, shareAsker.apply(new ClaudeShareDialog(frame, p, claudeShares.of(p))));
    }

    /** Speichert die Häkchen; {@code null}: abgebrochen. */
    private void applyShare(ConnectionProfile p, Set<ClaudeShare> chosen) {
        if (chosen == null) {
            return;
        }
        try {
            claudeShares.set(p, chosen);
            String what = ClaudeShare.list(chosen);
            AppLog.info("Freigabe für Claude: " + p.getName() + ": " + (what.isEmpty() ? "keine" : what));
            status.setMessage(what.isEmpty() ? "„" + p.getName() + "“ ist für Claude nicht freigegeben"
                    : "„" + p.getName() + "“ für Claude freigegeben: " + what);
        } catch (IOException | RuntimeException ex) {
            fail("Freigabe nicht gespeichert", ex);
        }
        refreshProfiles();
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
            claudeShares.remove(profile.getId());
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
    /** So viele Tage vorher sagt das Programm beim Verbinden, dass ein Passwort abläuft. */
    private static final int WARN_DAYS = CockpitSection.WARN_DAYS;

    /** Läuft das Passwort dieses Benutzers bald ab? Dann ein Hinweis beim Verbinden. */
    private void warnExpiry(final OraSession session) {
        final ConnectionProfile p = session.getProfile();
        SqlRunner r = sheets.runner(p.getId());
        if (r == null || !PasswordView.isFor(p)) {
            return;
        }
        r.query("SELECT TRUNC(expiry_date) - TRUNC(SYSDATE) FROM user_users WHERE expiry_date < SYSDATE + " + WARN_DAYS, 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                String text = rows.isEmpty() ? null : expiryText(p.getUser().toUpperCase(java.util.Locale.ROOT), rows.get(0)[0]);
                if (text != null) {
                    AppLog.warn(text);
                    status.setMessage(text);
                    FToast.warning(frame, text);
                }
            }

            @Override
            public void failed(OraError error) {
                // nur ein Hinweis: Ohne Antwort bleibt er aus
            }
        });
    }

    /** Text zum Ablauf in {@code days} Tagen; {@code null}, wenn die Angabe keine Zahl ist. */
    static String expiryText(String user, String days) {
        if (days == null || !days.trim().matches("-?\\d+")) {
            return null;
        }
        int d = Integer.parseInt(days.trim());
        return "Das Passwort von " + user + (d < 0 ? " ist abgelaufen" : d == 0 ? " läuft heute ab" : d == 1 ? " läuft morgen ab"
                : " läuft in " + d + " Tagen ab") + ". Menü Verbindung, „Passwort ändern …“";
    }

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
    public void schemaProfile(String profileId, String owner) {
        schemaProfiles.open(profileId, owner);
    }

    @Override
    public void textBench(String profileId, String owner, String index) {
        textBenches.open(profileId, owner, index);
    }

    @Override
    public void claudeInfo(String profileId, String owner) {
        claudeInfo.open(profileId, owner);
    }

    @Override
    public void grantScript(String profileId, String owner) {
        claudeInfo.grantScript(profileId, owner);
    }

    /** Öffnet den Wizard „Neuer Benutzer“; {@code profileId}: das DBA-Profil zur Vorbelegung, sonst passend zur aktiven Verbindung. */
    @Override
    public void newUser(String profileId) {
        UserWizard.show(frame, manager, userHost, profileId != null ? profileId : dbaFor(connectionsView.getSelectedProfile()));
    }

    /** Öffnet den Wizard „Neuer Tablespace“; {@code profileId} wie bei {@link #newUser}. */
    @Override
    public void newTablespace(String profileId) {
        SpaceWizard.show(frame, manager, userHost, profileId != null ? profileId : dbaFor(connectionsView.getSelectedProfile()));
    }

    /** Id des DBA-Profils zur Datenbank dieses Profils, ohne Angabe zu der der aktiven Verbindung; {@code null}, wenn es keins gibt. */
    private String dbaFor(ConnectionProfile profile) {
        ConnectionProfile p = profile == null && manager.getActive() != null ? manager.getActive().getProfile() : profile;
        ConnectionProfile best = p == null ? null : GrantScript.dbaProfile(store.list(), p);
        return p != null && p.isDba() ? p.getId() : best == null ? null : best.getId();
    }

    /** Öffnet „Passwort ändern“ für den Benutzer eines Profils. */
    @Override
    public void changePassword(ConnectionProfile profile) {
        if (!PasswordView.isFor(profile)) {
            hint("Konten von Oracle ändert dieser Dialog nicht. Bitte die Verbindung des eigenen Benutzers wählen.");
            return;
        }
        PasswordView.show(frame, manager, userHost, profile, false);
    }

    /** Öffnet „Benutzer entfernen“; {@code user}: vorbelegt, sonst der Benutzer der gewählten Verbindung. */
    private void removeUser(String user) {
        ConnectionProfile p = connectionsView.getSelectedProfile();
        String name = user != null ? user : p != null && PasswordView.isFor(p) ? p.getUser().toUpperCase(java.util.Locale.ROOT) : null;
        RemoveView.show(frame, manager, userHost, dbaFor(user != null ? null : p), name);
    }

    private final UserWizard.Host userHost = new UserHost();

    /** Was die Dialoge der Benutzerverwaltung vom Hauptfenster brauchen. */
    private final class UserHost implements UserWizard.Host {
        @Override
        public List<ConnectionProfile> profiles() {
            return store.list();
        }

        @Override
        public char[] password(Window owner, ConnectionProfile profile) {
            if (profile.isSavePassword()) {
                try {
                    char[] pw = vault.load(profile.getId());
                    if (pw != null && pw.length > 0) {
                        return pw;
                    }
                } catch (Exception ex) {
                    AppLog.warn("Gemerktes Passwort nicht lesbar: " + ConnectionManager.describeError(ex));
                }
            }
            return PasswordPrompt.ask(owner == null ? frame : owner, profile);
        }

        @Override
        public boolean isNameTaken(String connectionName) {
            return store.isNameTaken(connectionName, null);
        }

        @Override
        public String setting(String key, String def) {
            return settings.get(key, def);
        }

        @Override
        public void putSetting(String key, String value) {
            settings.put(key, value);
        }

        @Override
        public File chooseFolder(java.awt.Component parent, File current) {
            return FileChoice.directory(parent, "benutzer", "Ordner für die Zugangsdaten");
        }

        @Override
        public File chooseFiles(java.awt.Component parent, File current) {
            return FileChoice.directory(parent, "directory", "Ordner für Dateien (Directory)");
        }

        @Override
        public File chooseDataFolder(java.awt.Component parent, File current) {
            return FileChoice.directory(parent, "datendateien", "Ordner für die Datendateien");
        }

        @Override
        public void toWorksheet(ConnectionProfile profile, String title, String sql) {
            Worksheet ws = sheets.newWorksheet(profile.getId());
            ws.getEditor().insert(sql);
            status.setMessage(title + ": Das Skript steht in " + ws.getName() + ". Es läuft erst, wenn du es ausführst.");
        }

        @Override
        public void openFile(final File file) {
            Thread t = new Thread(() -> {
                try {
                    java.awt.Desktop.getDesktop().open(file);
                } catch (java.io.IOException | RuntimeException ex) {
                    javax.swing.SwingUtilities.invokeLater(() -> hint("PDF nicht geöffnet: " + ex.getMessage()));
                }
            }, "oradev-benutzer-oeffnen");
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void status(String text) {
            status.setMessage(text);
            AppLog.info(text);
        }

        @Override
        public java.awt.Color accent() {
            return OraLook.primary();
        }

        @Override
        public void testLogin(ConnectionProfile profile, char[] password) throws Exception {
            manager.test(profile, password);
        }

        @Override
        public void saveConnection(ConnectionProfile profile, char[] password) throws Exception {
            store.save(profile);
            try {
                vault.store(profile.getId(), password);
            } catch (Exception ex) {
                store.delete(profile.getId());
                throw ex;
            }
        }

        @Override
        public void removeConnection(ConnectionProfile profile) throws Exception {
            store.delete(profile.getId());
            vault.remove(profile.getId());
            claudeShares.remove(profile.getId());
        }

        @Override
        public void updatePassword(ConnectionProfile profile, char[] password) throws Exception {
            vault.store(profile.getId(), password);
        }

        @Override
        public boolean isConnected(ConnectionProfile profile) {
            return manager.isConnected(profile.getId());
        }

        @Override
        public void disconnect(ConnectionProfile profile) {
            manager.close(manager.getSession(profile.getId()));
        }

        @Override
        public void usersChanged() {
            refreshProfiles();
            if (dock.isOpen(VIEW_COCKPIT)) {
                cockpitView.refresh();
            }
        }

        @Override
        public void created(UserCreator run, boolean claude) {
            refreshProfiles();
            if (!run.isConnectionSaved()) {
                return;
            }
            final String id = run.getProfile().getId();
            connectionsView.selectProfile(id);
            if (claude) {
                afterConnect(id, () -> claudeInfo.open(id, null));
                connect(store.find(id));
            }
        }
    }

    /** Führt etwas aus, sobald diese Verbindung offen ist (einmal). */
    private void afterConnect(final String profileId, final Runnable then) {
        final long until = System.currentTimeMillis() + 120000;
        manager.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession session) {
                if (System.currentTimeMillis() > until) {
                    // die erste Anmeldung scheiterte; später von Hand verbunden gilt der Wunsch nicht mehr
                    manager.removeConnectionListener(this);
                } else if (profileId.equals(session.getProfile().getId())) {
                    manager.removeConnectionListener(this);
                    // erst nach den übrigen Hörern: Baum und Worksheet gehören schon zur neuen Sitzung
                    javax.swing.SwingUtilities.invokeLater(() -> javax.swing.SwingUtilities.invokeLater(then));
                }
            }

            @Override
            public void sessionClosed(OraSession session) { }

            @Override
            public void activeSessionChanged(OraSession session) { }
        });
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
                : FileChoice.open(frame, FileChoice.TNS, "tnsnames.ora auswählen");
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
        inboxWatch.stop();
        try {
            dock.saveState(settings);
            cockpitView.saveState(settings);
            settings.put(KEY_SNIPPET_GROUP, snippetView.getGroup());
            settings.putInt("grid.datenbalken", DataBars.isEnabled() ? 1 : 0);
            settings.putInt("schema.bild", SchemaProfileView.isPictureDefault() ? 1 : 0);
            saveBasemap();
            settings.put("theme", Thema.aktuell().schluessel());
            settings.putInt("window.width", frame.getWidth());
            settings.putInt("window.height", frame.getHeight());
            for (String id : new String[] {VIEW_START, VIEW_CONNECTIONS, VIEW_LOG, WorksheetManager.VIEW_RESULT,
                WorksheetManager.VIEW_OUTPUT, WorksheetManager.VIEW_HISTORY, VIEW_MAP, VIEW_SPATIAL, VIEW_CONSOLE,
                VIEW_SNIPPETS, VIEW_PLAN, VIEW_COCKPIT, VIEW_RASTER, VIEW_VECTOR, VIEW_CHART}) {
                settings.putInt("view." + id + ".open", dock.isOpen(id) ? 1 : 0);
            }
            sheets.saveSession(settings);
            psManager.saveSession(settings);
            settings.save();
            history.save();
        } catch (IOException | RuntimeException ex) {
            System.err.println("Einstellungen nicht gespeichert: " + ex.getMessage());
        }
        sheets.shutdown();
        mapView.getModel().getBasemap().shutdown();
        psSession.shutdown();
        manager.shutdown();
        if (tasten != null) {
            tasten.abmelden();
        }
        if (palette != null && javax.swing.SwingUtilities.isEventDispatchThread()) {
            // Nur auf dem EDT: Außerhalb wartet dispose() auf den EDT. Im Shutdown-Hook kann der unter Windows in der
            // Eingabemethode hängen (WInputMethod.getOpenStatus) – dann warteten Hook und Programmende ewig. Der
            // Prozess endet dort ohnehin, die Palette muss nicht geschlossen werden.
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
    public SchemaProfiles getSchemaProfiles() { return schemaProfiles; }
    public ClaudeInfo getClaudeInfo() { return claudeInfo; }
    /** Ersetzt das Zeigen des Dialogs „Für Claude freigeben …“ (Tests). */
    public void setShareAsker(Function<ClaudeShareDialog, Set<ClaudeShare>> asker) { shareAsker = asker; }
    public ClaudeShares getClaudeShares() { return claudeShares; }
    /** Die Auswahl, die bei mehreren wartenden Skripten von Claude aufgeht (Tests). */
    public JPopupMenu getWaitingMenu() { return waitingMenu(); }
    /** Ersetzt die Rückfrage vor „Alle verwerfen“ (Tests). */
    public void setDiscardAsker(BooleanSupplier asker) { discardAsker = asker; }
    /** Anschluss des Wizards „Neuer Benutzer“ (Tests). */
    public UserWizard.Host getUserHost() { return userHost; }
    public TextBenches getTextBenches() { return textBenches; }
    public MapView getMapView() { return mapView; }
    public MapLink getMapLink() { return mapLink; }
    public ChartView getChartView() { return chartView; }
    public ChartLink getChartLink() { return chartLink; }
    public SpatialView getSpatialView() { return spatialView; }
    public PsManager getPsManager() { return psManager; }
    public PsSession getPsSession() { return psSession; }
    public PsConsoleView getConsoleView() { return consoleView; }
    public SnippetView getSnippetView() { return snippetView; }

    /** Die Auswahl an der Schreibmarke, solange sie offen ist; sonst {@code null}. */
    public SnippetPopup getSnippetPopup() {
        return snippetPopup != null && snippetPopup.isShowing() ? snippetPopup : null;
    }
    public PsBridge getPsBridge() { return psBridge; }
    public PlanView getPlanView() { return planView; }
    public CockpitView getCockpitView() { return cockpitView; }
    public RasterView getRasterView() { return rasterView; }
    public VectorView getVectorView() { return vectorView; }
    public GdalSetup getGdalSetup() { return gdalSetup; }
}
