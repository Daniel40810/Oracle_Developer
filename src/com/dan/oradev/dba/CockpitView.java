package com.dan.oradev.dba;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fsplitpane.FSplitPaneOrientation;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.space.Drive;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.Settings;
import com.dan.oradev.text.TextCatalog;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.math.BigDecimal;
import java.sql.Types;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Das DBA-Cockpit: Sitzungen, Sperren, Speicher, große und ungültige
 * Objekte, teure Anweisungen. Es liest über die offene Verbindung; wo dem
 * Benutzer die Rechte auf die DBA-Sichten fehlen, zeigt es die eigene Sicht.
 * Es führt selbst nichts Veränderndes aus: Eingriffe gehen als Skript ins Worksheet; für Benutzer öffnet es die
 * Dialoge der Benutzerverwaltung, die erst nach Bestätigung etwas tun.
 *
 * <p>Über dem Grid steht das Bild des gewählten Abschnitts
 * ({@link CockpitPictures}); die Trennlinie lässt sich ziehen, der Knopf
 * „Bild“ klappt es ein. Ein Klick ins Bild wählt die zugehörigen Zeilen im
 * Grid, eine Zeile im Grid zeigt sich im Bild. Solange das Cockpit offen ist,
 * merkt es sich je Auffrischung einen Messpunkt ({@link CockpitHistory}).</p>
 */
public final class CockpitView extends JPanel {

    /** Was das Cockpit vom Programm braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();

        void toWorksheet(String title, String sql);

        void status(String text);

        /** Das Grid des Cockpits ist angelegt (für die Knöpfe, die jedes Ergebnis bekommt). */
        default void gridOpened(ResultGrid grid) { }

        /** Das Schema der aktiven Verbindung oder {@code null}. */
        default String schema() { return null; }

        /** Öffnet einen Text-Index in der Objektansicht. */
        default void openTextIndex(String owner, String name) { }

        /** Öffnet einen Text-Index in der Textsuche-Werkbank. */
        default void openTextBench(String owner, String name) { }

        /**
         * Ein Verbindungsprofil mit dem Benutzer {@code owner} – bevorzugt mit demselben Ziel wie die aktive
         * Verbindung – als {Id, Name}, oder {@code null}, wenn es keins gibt.
         */
        default String[] profileFor(String owner) { return null; }

        /** Legt ein Skript in ein Worksheet des Profils; ohne Profil wie {@link #toWorksheet(String, String)}. */
        default void toWorksheet(String profileId, String title, String sql) {
            toWorksheet(title, sql);
        }

        /** Öffnet den Wizard „Neuer Tablespace“. */
        default void newTablespace() { }

        /** Öffnet „Tablespace vergrößern“ für einen Tablespace der aktiven Datenbank. */
        default void growTablespace(String name) { }

        /** Öffnet „Platz zurückgeben“ für einen Tablespace der aktiven Datenbank. */
        default void shrinkTablespace(String name) { }

        /** Öffnet „Tablespace entfernen“ für einen Tablespace der aktiven Datenbank. */
        default void dropTablespace(String name) { }

        /** Das Laufwerk mit dieser Datendatei; {@code null}, wenn die aktive Datenbank woanders läuft oder es nicht zu sehen ist. */
        default Drive drive(String path) { return null; }

        /** Öffnet den Wizard „Neuer Benutzer“. */
        default void newUser() { }

        /** Öffnet „Passwort ändern“ für einen Benutzer der aktiven Datenbank. */
        default void changePassword(String user, boolean locked) { }

        /** Öffnet „Benutzer entfernen“ für einen Benutzer der aktiven Datenbank. */
        default void removeUser(String user) { }
    }

    /** Stand eines Abschnitts. */
    private static final class Data {
        List<String[]> rows = new ArrayList<String[]>();
        ResultCursor cursor;
        boolean own;
        /** Nicht zu sehen: Rechte fehlen, und auch der Ersatz geht nicht oder fehlt. */
        boolean hidden;
        String problem;
        boolean loaded;
        /** Die Auffrischung, aus der die Zeilen stammen (-1: noch keine). */
        int gen = -1;
    }

    /** Anteil des Bildes an der Höhe, wenn nichts gemerkt ist. */
    public static final double PICTURE_RATIO = 0.42;
    /**
     * So hoch ist ein eingeblendetes Bild mindestens, solange dem Grid
     * {@link #MIN_GRID} bleiben; darunter wären Röhren und Instrumente nicht zu lesen.
     */
    public static final int MIN_PICTURE = 180;
    public static final int MIN_GRID = 110;
    /** Bei „Auto“ fragt das Bild „Größte Objekte“ höchstens so oft nach den Eisbergen. */
    public static final long ICEBERG_AUTO_MS = 60000;

    /** Bei „Auto“ liest der Abschnitt „Benutzer“ höchstens so oft neu. */
    public static final long USERS_AUTO_MS = 60000;

    private static final long serialVersionUID = 1L;
    private static final int AUTO_MS = 10000;

    private final transient Host host;
    private final transient Map<CockpitSection.Kind, Data> data =
            new EnumMap<CockpitSection.Kind, Data>(CockpitSection.Kind.class);
    private final Gauges gauges = new Gauges();
    private final PillBar pills = new PillBar();
    private final ResultGrid grid = new ResultGrid();
    private final JPanel header = new JPanel(new BorderLayout());
    private final JPanel buttons = new JPanel(new Rows());
    private final FButton refresh = new FButton("Aktualisieren");
    private final FButton auto = new FButton("Auto: aus");
    private final FButton action = new FButton(" ");
    private final FButton optimize = new FButton("Skript: OPTIMIZE");
    private final FButton errors = new FButton("Fehler ansehen");
    private final FButton newTablespace = new FButton("Neuer Tablespace …");
    private final FButton growTablespace = new FButton("Vergrößern …");
    private final FButton shrinkTablespace = new FButton("Platz zurückgeben …");
    private final FButton dropTablespace = new FButton("Entfernen …");
    private final FButton newUser = new FButton("Neuer Benutzer …");
    private final FButton removeUser = new FButton("Entfernen …");
    private final FButton bild = new FButton("Bild: an");
    private final JPanel pictureHolder = new JPanel(new BorderLayout());
    private final FSplitPane split;
    private final transient Map<CockpitSection.Kind, CockpitPicture> pictures =
            new EnumMap<CockpitSection.Kind, CockpitPicture>(CockpitSection.Kind.class);
    private final transient CockpitHistory history = new CockpitHistory();
    private transient SqlRunner historyRunner;
    private boolean pictureVisible = true;
    private double pictureRatio = PICTURE_RATIO;
    private boolean adjustingSplit;
    private boolean syncing;
    private int storageMode = CockpitPictures.Storage.TUBES;
    private int icebergGen = -1;
    private boolean icebergLoading;
    private long icebergTime;
    private long usersTime;
    private boolean autoTriggered;
    private boolean lastRefreshAuto;
    private final Timer timer;
    private int generation;
    private int pending;
    private String stamp = "";
    /** Das engste Laufwerk mit Datendateien und wie weit sie darauf noch wachsen dürfen (MB); {@code null}: nicht zu sehen. */
    private transient Drive disk;
    private double diskGrowth;
    /** Was der zweite Leseschritt des Abschnitts „Oracle Text“ nicht lesen konnte, oder {@code null}. */
    private String textNote;
    /** Warum „Oracle Text“ nicht über die DBA-Sichten kam, obwohl sie lesbar sind, oder {@code null}. */
    private String textHint;
    /**
     * Die Verbindung, für die feststeht, dass „Oracle Text“ nicht über die DBA-Sichten geht: Bei ihr liest jede
     * automatische Auffrischung gleich die eigenen Sichten (eine Abfrage statt drei). „Aktualisieren“ und eine
     * andere Verbindung fragen neu.
     */
    private SqlRunner textOwnOnly;
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public CockpitView(Host host) {
        super(new BorderLayout());
        this.host = host;
        for (CockpitSection s : CockpitSection.all()) {
            pills.addPill(s.getTitle());
            data.put(s.getKind(), new Data());
        }
        pills.setListener(index -> showSection());
        ghost(refresh, this::refresh);
        ghost(auto, () -> setAuto(!isAuto()));
        ghost(bild, () -> setPictureVisible(!pictureVisible));
        ghost(action, this::runAction);
        ghost(optimize, this::runOptimize);
        ghost(errors, this::runErrors);
        ghost(newTablespace, () -> host.newTablespace());
        ghost(growTablespace, () -> runTablespace(1));
        ghost(shrinkTablespace, () -> runTablespace(2));
        ghost(dropTablespace, () -> runTablespace(3));
        ghost(newUser, () -> host.newUser());
        ghost(removeUser, this::runRemoveUser);
        growTablespace.setToolTipText("Lässt den gewählten Tablespace weiter wachsen: höhere Grenze oder eine weitere Datei");
        shrinkTablespace.setToolTipText("Zeigt, wo in den Dateien etwas liegt, und kürzt sie um das freie Ende");
        dropTablespace.setToolTipText("Zeigt, was im gewählten Tablespace liegt und wer davon abhängt, und entfernt ihn nach Bestätigung");
        optimize.setToolTipText("CTX_DDL.OPTIMIZE_INDEX für den gewählten Text-Index als Skript ins Worksheet");
        errors.setToolTipText("Abfrage auf CTX_USER_INDEX_ERRORS für den gewählten Text-Index ins Worksheet");
        refresh.setToolTipText("Liest alle Abschnitte neu");
        auto.setToolTipText("Liest alle 10 Sekunden neu, solange die Verbindung frei ist");
        bild.setToolTipText("Blendet das Bild über dem Grid ein oder aus; die Trennlinie lässt sich ziehen");
        buttons.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(buttons, BorderLayout.CENTER);
        header.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                // schmaler oder breiter: vielleicht eine Reihe Knöpfe mehr oder weniger
                header.revalidate();
            }
        });
        header.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        header.add(top, BorderLayout.NORTH);
        header.add(gauges, BorderLayout.CENTER);
        header.add(pills, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);
        pictureHolder.setOpaque(true);
        split = new FSplitPane(FSplitPaneOrientation.VERTICAL, pictureHolder, grid) {
            private static final long serialVersionUID = 1L;

            @Override
            public void doLayout() {
                keepPictureReadable(this);
                super.doLayout();
            }
        };
        split.setMinimumComponentSize(0);
        split.setDividerPosition(pictureRatio);
        split.addDividerListener((pane, px, position) -> dividerMoved(position));
        add(split, BorderLayout.CENTER);
        grid.getTable().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                CockpitPicture p = getShownPicture();
                if (p != null) {
                    p.selectRow(grid.getSelectedRow());
                }
            }
        });
        grid.getTable().addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                rowMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                rowMenu(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                        && getSection().getKind() == CockpitSection.Kind.TEXT) {
                    openText(grid.getSelectedRow(), false);
                }
            }
        });
        timer = new Timer(AUTO_MS, e -> {
            SqlRunner r = host.runner();
            if (isShowing() && pending == 0 && r != null && !r.isBusy()) {
                autoTriggered = true;
                try {
                    refresh();
                } finally {
                    autoTriggered = false;
                }
            }
        });
        host.gridOpened(grid);
        applyTheme();
        showSection();
    }

    private void ghost(FButton b, Runnable r) {
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(e -> r.run());
        buttons.add(b);
    }

    public PillBar getPills() { return pills; }
    public ResultGrid getGrid() { return grid; }
    public FButton getActionButton() { return action; }

    public boolean isAuto() {
        return timer.isRunning();
    }

    public void setAuto(boolean on) {
        if (on) {
            timer.start();
        } else {
            timer.stop();
        }
        auto.setText(on ? "Auto: an" : "Auto: aus");
    }

    public CockpitSection getSection() {
        return CockpitSection.all().get(Math.max(0, pills.getSelected()));
    }

    public void select(CockpitSection.Kind kind) {
        pills.select(CockpitSection.all().indexOf(CockpitSection.of(kind)));
        showSection();
    }

    /** {@code true}, solange Abfragen unterwegs sind. */
    public boolean isLoading() { return pending > 0; }

    /** Ob ein Abschnitt aus der eigenen Sicht stammt, weil die Rechte für die DBA-Sicht fehlen. */
    public boolean isOwnView(CockpitSection.Kind kind) { return data.get(kind).own; }

    /** Ob ein Abschnitt nicht zu sehen ist: Rechte fehlen, und auch der Ersatz geht nicht oder fehlt. */
    public boolean isHidden(CockpitSection.Kind kind) { return data.get(kind).hidden; }

    /** Fehlertext eines Abschnitts oder {@code null}. */
    public String getProblem(CockpitSection.Kind kind) { return data.get(kind).problem; }

    public List<String[]> getRows(CockpitSection.Kind kind) { return data.get(kind).rows; }

    /** Die Kennzahlen über den Abschnitten als Text (für Tests und Statuszeile). */
    public String getGaugeText() { return gauges.text(); }

    // ------------------------------------------------------------------ Laden

    /** Liest alle Abschnitte neu. */
    public void refresh() {
        SqlRunner r = host.runner();
        if (r == null) {
            pills.setInfo("Nicht verbunden. Erst eine Verbindung öffnen.", true);
            return;
        }
        if (r != historyRunner) {
            // eine andere Verbindung: Ihre Messwerte gehören nicht in denselben Verlauf
            history.clear();
            historyRunner = r;
            data.get(CockpitSection.Kind.USERS).loaded = false;
        }
        final int gen = ++generation;
        lastRefreshAuto = autoTriggered;
        textNote = null;
        if (textOwnOnly != r || !autoTriggered) {
            // „Aktualisieren“ fragt neu (vielleicht sind die Rechte inzwischen da), „Auto“ nicht
            textOwnOnly = null;
            textHint = null;
        }
        List<CockpitSection> todo = new ArrayList<CockpitSection>(CockpitSection.all());
        Data users = data.get(CockpitSection.Kind.USERS);
        if (autoTriggered && users.loaded && users.problem == null && System.currentTimeMillis() - usersTime < USERS_AUTO_MS) {
            // „Auto“ liest alle zehn Sekunden; Passwörter laufen langsamer ab, und die Abfrage zählt alle Segmente
            todo.remove(CockpitSection.of(CockpitSection.Kind.USERS));
        } else {
            usersTime = System.currentTimeMillis();
        }
        pending = todo.size();
        pills.setInfo("liest …", false);
        for (CockpitSection s : todo) {
            load(s, r, false, gen);
        }
    }

    private void load(final CockpitSection s, final SqlRunner r, final boolean own, final int gen) {
        if (!own && s.getKind() == CockpitSection.Kind.TEXT && textOwnOnly == r) {
            load(s, r, true, gen);
            return;
        }
        r.query(own ? s.getOwnSql() : s.getDbaSql(), 5000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen != generation) {
                    return;
                }
                if (s.getKind() == CockpitSection.Kind.TEXT && !rows.isEmpty()) {
                    textExtra(s, rows, r, gen, own);
                } else {
                    finish(s, rows, own, null);
                }
            }

            @Override
            public void failed(OraError error) {
                if (gen != generation) {
                    return;
                }
                boolean rights = error.getCode() == 942 || error.getCode() == 1031;
                if (!own && rights && s.getOwnSql() != null && s.getKind() == CockpitSection.Kind.TEXT) {
                    textFallback(s, r, gen);
                } else if (!own && rights && s.getOwnSql() != null) {
                    load(s, r, true, gen);
                } else if (rights) {
                    finish(s, new ArrayList<String[]>(), true, null, true);
                } else {
                    finish(s, new ArrayList<String[]>(), own, error.firstLine());
                }
            }
        });
    }

    /**
     * „Oracle Text“ ist über die DBA-Sichten nicht zu lesen: Sind die
     * DBA-Sichten selbst lesbar, fehlt nur das Leserecht auf die drei
     * CTXSYS-Sichten – das sagt der Hinweis. Dann die eigenen Indizes.
     */
    private void textFallback(final CockpitSection s, final SqlRunner r, final int gen) {
        r.query(CockpitText.probeSql(), 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen == generation) {
                    textHint = CockpitText.CTXSYS_MISSING;
                    textOwnOnly = r;
                    load(s, r, true, gen);
                }
            }

            @Override
            public void failed(OraError error) {
                if (gen == generation) {
                    textHint = null;
                    textOwnOnly = r;
                    load(s, r, true, gen);
                }
            }
        });
    }

    /**
     * Zweiter Leseschritt des Abschnitts „Oracle Text“: Zeilen der
     * {@code $C}-Tabellen und Platz der {@code DR$}-Tabellen je Index – über
     * die eigenen Sichten oder, für alle Besitzer, über die DBA-Sichten.
     * Gelingt er nicht, bleiben die Zahlen der Sicht stehen.
     */
    private void textExtra(final CockpitSection s, final List<String[]> rows, SqlRunner r, final int gen, final boolean own) {
        final int oc = s.column("BESITZER");
        final int c = s.column("INDEX");
        final Map<String, List<String>> byOwner = new LinkedHashMap<String, List<String>>();
        for (String[] row : rows) {
            byOwner.computeIfAbsent(row[oc] == null ? "" : row[oc], k -> new ArrayList<String>()).add(row[c]);
        }
        SqlRunner.Work<CockpitText.Extra> work;
        if (own) {
            final String owner = byOwner.keySet().iterator().next();
            final List<String> names = byOwner.get(owner);
            work = (con, w) -> CockpitText.extra(con, w, owner, names);
        } else {
            work = (con, w) -> CockpitText.extraDba(con, w, byOwner);
        }
        r.work(work, false, new SqlRunner.WorkCallback<CockpitText.Extra>() {
            @Override
            public void done(CockpitText.Extra x) {
                if (gen == generation) {
                    textNote = x.problem;
                    finish(s, CockpitText.merge(rows, x), own, null);
                }
            }

            @Override
            public void failed(OraError error) {
                if (gen == generation) {
                    textNote = "ohne $C-Tabellen und Größe: " + error.firstLine();
                    finish(s, rows, own, null);
                }
            }
        });
    }

    /** Hinweis, warum „Oracle Text“ nicht über die DBA-Sichten kam, obwohl sie lesbar sind, oder {@code null}. */
    public String getTextHint() { return textHint; }

    /** Was der zweite Leseschritt nicht lesen konnte, oder {@code null}. */
    public String getTextNote() { return textNote; }

    private void finish(CockpitSection s, List<String[]> rows, boolean own, String problem) {
        finish(s, rows, own, problem, false);
    }

    private void finish(CockpitSection s, List<String[]> rows, boolean own, String problem, boolean hidden) {
        Data d = data.get(s.getKind());
        d.rows = rows;
        d.own = own;
        d.hidden = hidden;
        d.problem = problem;
        d.loaded = true;
        d.gen = generation;
        d.cursor = cursor(s, rows);
        if (s.getKind() == CockpitSection.Kind.STORAGE) {
            seeDisk(rows);
        }
        pending = Math.max(0, pending - 1);
        if (pending == 0) {
            stamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
            host.status("Cockpit: Stand " + stamp);
            record();
        }
        gauges.repaint();
        if (s == getSection() || pending == 0) {
            showSection();
        }
    }

    private ResultCursor cursor(CockpitSection s, List<String[]> rows) {
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (int i = 0; i < s.getColumns().length; i++) {
            boolean n = s.isNumeric(i);
            cols.add(new ResultCursor.Column(s.getColumns()[i], n ? "NUMBER" : "VARCHAR2", n ? Types.NUMERIC : Types.VARCHAR));
        }
        List<Cell[]> cells = new ArrayList<Cell[]>();
        for (String[] r : rows) {
            Cell[] row = new Cell[cols.size()];
            for (int i = 0; i < row.length; i++) {
                String v = i < r.length ? r[i] : null;
                if (v == null) {
                    row[i] = Cell.NULL;
                } else if (s.isNumeric(i)) {
                    row[i] = new Cell(number(v), Cell.Kind.NUMBER);
                } else {
                    row[i] = new Cell(v, Cell.Kind.TEXT);
                }
            }
            cells.add(row);
        }
        return ResultCursor.memory(this, cols, cells);
    }

    /** Der Treiber liefert Zahlen als Text, mitunter ohne führende Null ({@code .5}). */
    private static String number(String v) {
        try {
            return new BigDecimal(v.trim()).toPlainString();
        } catch (NumberFormatException ex) {
            return v;
        }
    }

    private void showSection() {
        CockpitSection s = getSection();
        Data d = data.get(s.getKind());
        grid.showResult(d.cursor);
        String label = null;
        switch (s.getKind()) {
            case SESSIONS:
                label = "Skript: Sitzung beenden";
                break;
            case LOCKS:
                label = "Skript: Blockierer beenden";
                break;
            case INVALID:
                label = "Skript: neu übersetzen";
                break;
            case TOP_SQL:
                label = "SQL ins Worksheet";
                break;
            case TEXT:
                label = "Skript: SYNC";
                break;
            case USERS:
                label = "Passwort ändern …";
                break;
            default:
                break;
        }
        boolean text = s.getKind() == CockpitSection.Kind.TEXT;
        optimize.setVisible(text);
        errors.setVisible(text);
        boolean storage = s.getKind() == CockpitSection.Kind.STORAGE;
        newTablespace.setVisible(storage);
        growTablespace.setVisible(storage && !d.own);
        shrinkTablespace.setVisible(storage && !d.own);
        dropTablespace.setVisible(storage && !d.own);
        boolean users = s.getKind() == CockpitSection.Kind.USERS;
        newUser.setVisible(users);
        removeUser.setVisible(users && !d.own);
        action.setVisible(label != null);
        if (label != null) {
            action.setText(label);
        }
        if (pending > 0 && !d.loaded) {
            pills.setInfo("liest …", false);
        } else if (d.problem != null) {
            pills.setInfo(d.problem, true);
        } else if (!d.loaded) {
            pills.setInfo(host.runner() == null ? "Nicht verbunden" : "„Aktualisieren“ liest die Daten", false);
        } else if (text) {
            pills.setInfo(textInfo(d), false);
        } else if (users && !d.own) {
            pills.setInfo(usersInfo(d), false);
        } else if (storage && !d.own) {
            pills.setInfo(storageInfo(d), fullest(d) != null);
        } else if (d.own) {
            pills.setInfo("ohne DBA-Rechte: " + s.getOwnNote(), false);
        } else {
            pills.setInfo(d.rows.size() + (d.rows.size() == 1 ? " Zeile" : " Zeilen") + " · Stand " + stamp, false);
        }
        buttons.revalidate();
        showPicture();
    }

    /** Die Zeile unter den Pillen für „Oracle Text“. */
    private String textInfo(Data d) {
        if (d.hidden) {
            // ORA-00942/01031 auch bei CTX_USER_INDEXES
            return "Oracle Text ist für diesen Benutzer nicht zu sehen (CTX_USER_INDEXES) · Stand " + stamp;
        }
        String tail = (textNote == null ? "" : " · " + textNote) + (textHint == null ? "" : " · " + textHint);
        if (d.rows.isEmpty()) {
            return (d.own ? "keine eigenen Text-Indizes – der Abschnitt zeigt nur die des angemeldeten Schemas"
                    : "keine Text-Indizes in den Schemata der Datenbank · über die DBA-Sichten") + " · Stand " + stamp + tail;
        }
        int withErrors = 0;
        int ec = CockpitSection.of(CockpitSection.Kind.TEXT).column("FEHLER");
        for (String[] r : d.rows) {
            withErrors += num(r[ec]) > 0 ? 1 : 0;
        }
        long waiting = CockpitText.sum(d.rows, "WARTEND");
        int n = d.rows.size();
        String what;
        if (d.own) {
            what = n + (n == 1 ? " eigener Text-Index" : " eigene Text-Indizes");
        } else {
            int owners = CockpitText.owners(d.rows);
            what = n + (n == 1 ? " Text-Index" : " Text-Indizes") + " in " + owners + (owners == 1 ? " Schema" : " Schemata");
        }
        return what + " · " + waiting + " wartend · " + withErrors + " mit Fehlern"
                + (d.own ? "" : " · über die DBA-Sichten") + " · Stand " + stamp + tail;
    }

    /** Sucht das Laufwerk mit dem wenigsten freien Platz, auf dem Dateien der Datenbank liegen. */
    private void seeDisk(List<String[]> rows) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.STORAGE);
        disk = null;
        diskGrowth = 0;
        Map<String, Double> growth = new LinkedHashMap<String, Double>();
        Map<String, String> paths = new LinkedHashMap<String, String>();
        for (String[] r : rows) {
            String path = s.column("DATEI") < r.length ? r[s.column("DATEI")] : null;
            if (path != null) {
                // liegen die Dateien eines Tablespace auf mehreren Laufwerken, zählt das der ersten
                double mb = num(r[s.column("WACHSTUM_MB")]);
                growth.merge(Drive.root(path), Double.isNaN(mb) ? 0 : mb, Double::sum);
                paths.putIfAbsent(Drive.root(path), path);
            }
        }
        for (Map.Entry<String, String> e : paths.entrySet()) {
            Drive x = host.drive(e.getValue());
            if (x != null && (disk == null || x.getFree() < disk.getFree())) {
                disk = x;
                diskGrowth = growth.get(e.getKey());
            }
        }
    }

    /** Der vollste Tablespace, wenn er zu 90 % voll ist, sonst {@code null}. */
    private static String[] fullest(Data d) {
        int pc = CockpitSection.of(CockpitSection.Kind.STORAGE).column("BELEGT_PROZENT");
        // die Zeilen kommen nach Füllstand sortiert
        return !d.rows.isEmpty() && num(d.rows.get(0)[pc]) >= 90 ? d.rows.get(0) : null;
    }

    /** Die Zeile unter den Pillen für „Speicher“: wer fast voll ist und ob die Platte mithält. */
    private String storageInfo(Data d) {
        String[] full = fullest(d);
        int pc = CockpitSection.of(CockpitSection.Kind.STORAGE).column("BELEGT_PROZENT");
        // die Warnung zuerst: Wird die Leiste eng, fällt hinten weg, was nicht passt
        return (full == null ? "" : full[0] + " ist zu " + Math.round(num(full[pc])) + " % voll · ")
                + d.rows.size() + (d.rows.size() == 1 ? " Zeile" : " Zeilen")
                + (disk == null ? "" : " · " + disk.getName() + " hat " + Drive.size(disk.getFreeMb()) + " frei, die Dateien dürfen darauf noch " + Drive.size(diskGrowth) + " wachsen")
                + " · Stand " + stamp;
    }

    /** Die Zeile unter den Pillen für „Benutzer“: wessen Passwort als Nächstes abläuft. */
    private String usersInfo(Data d) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.USERS);
        String next = "keins läuft ab";
        for (String[] r : d.rows) {
            CockpitSection.Access a = CockpitSection.access(r[s.column("STATUS")], r[s.column("TAGE")]);
            if (a == CockpitSection.Access.SOON || a == CockpitSection.Access.FINE) {
                // die Zeilen kommen nach Ablauf sortiert
                String days = number(r[s.column("TAGE")]);
                next = "als Nächstes läuft " + r[0] + ("0".equals(days) ? " heute ab" : "1".equals(days) ? " morgen ab" : " in " + days + " Tagen ab");
                break;
            }
        }
        return d.rows.size() + " Benutzer · " + next + " · Stand " + stamp;
    }

    /** Passwörter, die in {@link CockpitSection#WARN_DAYS} Tagen ablaufen, und schon abgelaufene; gesperrte Konten zählen nicht. */
    private int[] passwords() {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.USERS);
        int[] n = new int[2];
        for (String[] r : data.get(CockpitSection.Kind.USERS).rows) {
            CockpitSection.Access a = CockpitSection.access(r[s.column("STATUS")], r[s.column("TAGE")]);
            n[0] += a == CockpitSection.Access.SOON ? 1 : 0;
            n[1] += a == CockpitSection.Access.EXPIRED ? 1 : 0;
        }
        return n;
    }

    // ------------------------------------------------------------------ Verlauf

    /** Hält nach einer vollständigen Auffrischung einen Messpunkt fest. */
    private void record() {
        Data ses = data.get(CockpitSection.Kind.SESSIONS);
        if (!ses.loaded || ses.problem != null) {
            return;
        }
        CockpitSection ss = CockpitSection.of(CockpitSection.Kind.SESSIONS);
        int status = ss.column("STATUS");
        int active = 0;
        for (String[] r : ses.rows) {
            active += "ACTIVE".equalsIgnoreCase(r[status]) ? 1 : 0;
        }
        Data locks = data.get(CockpitSection.Kind.LOCKS);
        int blocked = locks.loaded && !locks.own && locks.problem == null ? locks.rows.size() : -1;
        Data st = data.get(CockpitSection.Kind.STORAGE);
        CockpitSection sts = CockpitSection.of(CockpitSection.Kind.STORAGE);
        int pc = sts.column("BELEGT_PROZENT");
        int mc = sts.column("BELEGT_MB");
        boolean percent = true;
        for (String[] r : st.rows) {
            percent &= !Double.isNaN(num(r[pc]));
        }
        Map<String, Double> storage = new LinkedHashMap<String, Double>();
        if (st.problem == null) {
            for (String[] r : st.rows) {
                double v = num(r[percent ? pc : mc]);
                if (!Double.isNaN(v) && r[0] != null) {
                    storage.put(r[0], v);
                }
            }
        }
        Data text = data.get(CockpitSection.Kind.TEXT);
        long waiting = text.loaded && !text.hidden && text.problem == null ? CockpitText.sum(text.rows, "WARTEND") : -1;
        history.record(System.currentTimeMillis(), ses.rows.size(), active, blocked, percent, storage, waiting);
    }

    /** Die Messwerte, seit das Cockpit offen ist. */
    public CockpitHistory getHistory() { return history; }

    // ------------------------------------------------------------------ Bild

    /** Das Bild eines Abschnitts; es entsteht beim ersten Zeigen. */
    public CockpitPicture getPicture(CockpitSection.Kind kind) {
        CockpitPicture p = pictures.get(kind);
        if (p == null) {
            p = CockpitPictures.create(kind);
            p.setPick(this::picked);
            if (p instanceof CockpitPictures.Storage) {
                final CockpitPictures.Storage storage = (CockpitPictures.Storage) p;
                storage.setMode(storageMode);
                storage.setModeListener(() -> storageMode = storage.getMode());
            }
            pictures.put(kind, p);
        }
        return p;
    }

    /** Das Bild, das gerade über dem Grid steht, oder {@code null} (eingeklappt). */
    public CockpitPicture getShownPicture() {
        if (!pictureVisible || pictureHolder.getComponentCount() == 0) {
            return null;
        }
        return pictures.get(getSection().getKind());
    }

    public boolean isPictureVisible() { return pictureVisible; }

    public FSplitPane getSplit() { return split; }

    public FButton getPictureButton() { return bild; }

    /** Anteil des Bildes an der Höhe, wenn es eingeblendet ist. */
    public double getPictureRatio() { return pictureRatio; }

    /** Blendet das Bild ein oder aus; ausgeblendet läuft darin nichts und es liest nichts. */
    public void setPictureVisible(boolean on) {
        pictureVisible = on;
        adjustingSplit = true;
        try {
            split.setDividerPosition(on ? Math.max(0.12, pictureRatio) : 0.0);
        } finally {
            adjustingSplit = false;
        }
        bild.setText(on ? "Bild: an" : "Bild: aus");
        showPicture();
    }

    /**
     * Ein eingeblendetes Bild bekommt mindestens {@link #MIN_PICTURE} Pixel,
     * solange dem Grid {@link #MIN_GRID} bleiben. Ganz eingeklappt bleibt eingeklappt.
     */
    private void keepPictureReadable(FSplitPane pane) {
        int total = pane.getHeight() - pane.getDividerWidth();
        double pos = pane.getDividerPosition();
        if (!pictureVisible || total <= 0 || pos <= 0.0005) {
            return;
        }
        int want = Math.min(MIN_PICTURE, total - MIN_GRID);
        if (want > 0 && pos * total < want - 0.5) {
            adjustingSplit = true;
            try {
                pane.setDividerPosition(want / (double) total);
            } finally {
                adjustingSplit = false;
            }
        }
    }

    /** Die Trennlinie wurde gezogen (oder per Pfeil eingeklappt). */
    private void dividerMoved(double position) {
        if (adjustingSplit) {
            return;
        }
        boolean visible = position > 0.03;
        if (visible) {
            pictureRatio = position;
        }
        if (visible != pictureVisible) {
            pictureVisible = visible;
            bild.setText(visible ? "Bild: an" : "Bild: aus");
            showPicture();
        }
    }

    private void showPicture() {
        if (!pictureVisible) {
            if (pictureHolder.getComponentCount() > 0) {
                // eingeklappt: Das Bild verlässt den Baum, seine Animationen halten an
                pictureHolder.removeAll();
                pictureHolder.revalidate();
                pictureHolder.repaint();
            }
            return;
        }
        CockpitSection s = getSection();
        CockpitPicture p = getPicture(s.getKind());
        JComponent c = p.getComponent();
        if (pictureHolder.getComponentCount() != 1 || pictureHolder.getComponent(0) != c) {
            pictureHolder.removeAll();
            pictureHolder.add(c, BorderLayout.CENTER);
            pictureHolder.revalidate();
            pictureHolder.repaint();
        }
        Data d = data.get(s.getKind());
        if (!d.loaded) {
            p.showHint(pending > 0 ? "liest …" : host.runner() == null ? "Nicht verbunden" : "„Aktualisieren“ liest die Daten");
            return;
        }
        if (d.problem != null) {
            p.showHint(d.problem);
            return;
        }
        p.show(d.rows, d.own, history);
        if (s.getKind() == CockpitSection.Kind.SEGMENTS) {
            icebergs((CockpitPictures.Segments) p);
        }
    }

    /** Ein Klick ins Bild: Die zugehörigen Zeilen werden im Grid gewählt. */
    private void picked(int[] rows, String what) {
        syncing = true;
        try {
            grid.selectRows(rows);
        } finally {
            syncing = false;
        }
        host.status(what + ": " + (rows.length == 0 ? "keine Zeile im Grid"
                : rows.length + (rows.length == 1 ? " Zeile" : " Zeilen") + " im Grid gewählt"));
    }

    // ------------------------------------------------------------------ Eisberge

    /** Für Tests: eine Auffrischung, wie „Auto“ sie auslöst. */
    public void simulateAutoRefreshForTest() {
        autoTriggered = true;
        try {
            refresh();
        } finally {
            autoTriggered = false;
        }
    }

    /** {@code true}, solange die Eisberg-Abfrage unterwegs ist. */
    public boolean isIcebergLoading() { return icebergLoading; }

    /**
     * Holt die Zahlen der Eisberge, sobald die Segmente dieser Auffrischung da
     * sind – nur wenn das Bild „Größte Objekte“ gezeigt wird, je Auffrischung
     * einmal, bei „Auto“ höchstens einmal in {@link #ICEBERG_AUTO_MS}.
     */
    private void icebergs(CockpitPictures.Segments p) {
        Data d = data.get(CockpitSection.Kind.SEGMENTS);
        SqlRunner r = host.runner();
        if (r == null || d.gen != generation || icebergGen == generation || icebergLoading) {
            return;
        }
        if (lastRefreshAuto && icebergTime > 0 && System.currentTimeMillis() - icebergTime < ICEBERG_AUTO_MS) {
            // „Auto“ liest alle zehn Sekunden; die Zuordnung aller Segmente ist teurer und ändert sich langsam
            icebergGen = generation;
            return;
        }
        icebergLoading = true;
        p.showLoading();
        queryIcebergs(r, d.own, true, generation);
    }

    private void queryIcebergs(final SqlRunner r, final boolean own, final boolean spatial, final int gen) {
        r.query(CockpitSection.icebergSql(own, spatial), CockpitSection.ICEBERGS, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                icebergDone(gen, rows, null);
            }

            @Override
            public void failed(OraError error) {
                if (spatial && gen == generation) {
                    // ohne Spatial (oder ohne Recht auf seine Sichten): Indextabellen bleiben eigene Eisberge
                    queryIcebergs(r, own, false, gen);
                } else {
                    icebergDone(gen, null, error.firstLine());
                }
            }
        });
    }

    private void icebergDone(int gen, List<String[]> rows, String problem) {
        icebergLoading = false;
        if (gen != generation) {
            // inzwischen neu gelesen: Die Zahlen gehören zu einem alten Stand
            if (getSection().getKind() == CockpitSection.Kind.SEGMENTS) {
                showPicture();
            }
            return;
        }
        icebergGen = gen;
        icebergTime = System.currentTimeMillis();
        CockpitPictures.Segments p = (CockpitPictures.Segments) getPicture(CockpitSection.Kind.SEGMENTS);
        if (problem != null) {
            p.showProblem("Die Segmente ließen sich nicht zuordnen: " + problem);
        } else {
            p.showBergs(rows);
        }
    }

    // ------------------------------------------------------------------ Merken

    /** Übernimmt Höhe und Zustand des Bildes und die Art des Speicher-Bildes vom letzten Mal. */
    public void restoreState(Settings s) {
        pictureRatio = Math.max(0.12, Math.min(0.85, s.getDouble("cockpit.bild.anteil", PICTURE_RATIO)));
        storageMode = s.getInt("cockpit.speicher", 0) == 1 ? CockpitPictures.Storage.SOUNDER : CockpitPictures.Storage.TUBES;
        CockpitPicture st = pictures.get(CockpitSection.Kind.STORAGE);
        if (st != null) {
            ((CockpitPictures.Storage) st).setMode(storageMode);
        }
        setPictureVisible(s.getInt("cockpit.bild", 1) == 1);
    }

    public void saveState(Settings s) {
        s.putDouble("cockpit.bild.anteil", pictureRatio);
        s.putInt("cockpit.bild", pictureVisible ? 1 : 0);
        s.putInt("cockpit.speicher", storageMode);
    }

    // ------------------------------------------------------------------ Skripte

    private String cellAt(CockpitSection s, int row, String column) {
        List<String[]> rows = data.get(s.getKind()).rows;
        int c = s.column(column);
        return row < 0 || row >= rows.size() || c < 0 ? null : rows.get(row)[c];
    }

    /** Der Knopf des Abschnitts: baut ein Skript und legt es in ein Worksheet. */
    public void runAction() {
        final CockpitSection s = getSection();
        int row = grid.getSelectedRow();
        if (s.getKind() == CockpitSection.Kind.INVALID) {
            String sql = CockpitScripts.compile(data.get(s.getKind()).rows);
            if (sql == null) {
                host.status("Es gibt keine ungültigen Objekte.");
            } else {
                host.toWorksheet("Neu übersetzen", sql);
            }
            return;
        }
        if (row < 0) {
            host.status(s.getKind() == CockpitSection.Kind.TEXT ? "Erst einen Text-Index im Cockpit wählen."
                    : s.getKind() == CockpitSection.Kind.USERS ? "Erst einen Benutzer im Cockpit wählen."
                    : "Erst eine Zeile im Cockpit wählen.");
            return;
        }
        if (s.getKind() == CockpitSection.Kind.USERS) {
            host.changePassword(cellAt(s, row, "BENUTZER"), CockpitSection.access(cellAt(s, row, "STATUS"), null) == CockpitSection.Access.LOCKED);
            return;
        }
        if (s.getKind() == CockpitSection.Kind.TEXT) {
            textScript(row, true);
            return;
        }
        if (s.getKind() == CockpitSection.Kind.SESSIONS) {
            script(CockpitScripts.killSession(cellAt(s, row, "SID"), cellAt(s, row, "SERIAL"),
                    join(cellAt(s, row, "BENUTZER"), cellAt(s, row, "PROGRAMM"))));
        } else if (s.getKind() == CockpitSection.Kind.LOCKS) {
            script(CockpitScripts.killSession(cellAt(s, row, "BLOCKIERER_SID"), cellAt(s, row, "BLOCKIERER_SERIAL"),
                    join(cellAt(s, row, "BLOCKIERER_BENUTZER"), cellAt(s, row, "BLOCKIERER_PROGRAMM"))));
        } else if (s.getKind() == CockpitSection.Kind.TOP_SQL) {
            final String id = cellAt(s, row, "SQL_ID");
            SqlRunner r = host.runner();
            if (id == null || r == null) {
                return;
            }
            r.query("SELECT sql_fulltext FROM v$sqlarea WHERE sql_id = " + Sql.lit(id) + " AND ROWNUM = 1", 1,
                    new SqlRunner.RowsCallback() {
                        @Override
                        public void rows(List<String[]> rows) {
                            if (rows.isEmpty() || rows.get(0)[0] == null) {
                                host.status("Die Anweisung " + id + " steht nicht mehr im Speicher der Datenbank.");
                            } else {
                                host.toWorksheet("Anweisung " + id, "-- SQL_ID " + id + " aus dem Cockpit\n" + rows.get(0)[0].trim() + "\n");
                            }
                        }

                        @Override
                        public void failed(OraError error) {
                            host.status("Die Anweisung ließ sich nicht lesen: " + error.firstLine());
                        }
                    });
        }
    }

    /** Die Knöpfe zum gewählten Tablespace: 1 vergrößern, 2 Platz zurückgeben, 3 entfernen. */
    private void runTablespace(int what) {
        String name = cellAt(CockpitSection.of(CockpitSection.Kind.STORAGE), grid.getSelectedRow(), "TABLESPACE");
        if (name == null) {
            host.status("Erst einen Tablespace im Cockpit wählen.");
        } else if (what == 1) {
            host.growTablespace(name);
        } else if (what == 2) {
            host.shrinkTablespace(name);
        } else {
            host.dropTablespace(name);
        }
    }

    /** Knopf „Entfernen …“ im Abschnitt „Benutzer“. */
    public void runRemoveUser() {
        String user = cellAt(CockpitSection.of(CockpitSection.Kind.USERS), grid.getSelectedRow(), "BENUTZER");
        if (user == null) {
            host.status("Erst einen Benutzer im Cockpit wählen.");
        } else {
            host.removeUser(user);
        }
    }

    /** Knopf „Skript: OPTIMIZE“ im Abschnitt „Oracle Text“. */
    public void runOptimize() {
        int row = grid.getSelectedRow();
        if (row < 0) {
            host.status("Erst einen Text-Index im Cockpit wählen.");
            return;
        }
        textScript(row, false);
    }

    /** Knopf „Fehler ansehen“: die Abfrage auf die Fehler des gewählten Text-Index ins Worksheet. */
    public void runErrors() {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        int row = grid.getSelectedRow();
        String ix = cellAt(s, row, "INDEX");
        if (ix == null) {
            host.status("Erst einen Text-Index im Cockpit wählen.");
            return;
        }
        String user = host.schema();
        String owner = ownerAt(row);
        if (!foreign(owner, user)) {
            host.toWorksheet("Fehler von " + ix, CockpitText.errorsScript(ix));
            return;
        }
        String[] p = host.profileFor(owner);
        if (p != null) {
            // mit dem Profil des Besitzers: seine eigene Sicht
            host.toWorksheet(p[0], "Fehler von " + owner + "." + ix, CockpitText.ownerHeader(owner, user, p[1])
                    + CockpitText.errorsScript(ix));
        } else {
            // lesen darf auch der Lese-Benutzer: über CTXSYS.CTX_INDEX_ERRORS
            host.toWorksheet("Fehler von " + owner + "." + ix, CockpitText.errorsScript(owner, ix));
        }
    }

    /** Besitzer des Text-Index in der Zeile; ohne Angabe der angemeldete Benutzer. */
    private String ownerAt(int row) {
        String o = cellAt(CockpitSection.of(CockpitSection.Kind.TEXT), row, "BESITZER");
        return o != null ? o : host.schema();
    }

    /** {@code true}, wenn der Index einem anderen Benutzer gehört als dem angemeldeten. */
    private static boolean foreign(String owner, String user) {
        return owner != null && user != null && !owner.equalsIgnoreCase(user);
    }

    /** SYNC- oder OPTIMIZE-Skript für die Zeile; bei lokalen Indizes je Partition. */
    private void textScript(int row, final boolean sync) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        final String ix = cellAt(s, row, "INDEX");
        final String user = host.schema();
        final String owner = ownerAt(row);
        SqlRunner r = host.runner();
        if (ix == null || owner == null || r == null) {
            host.status("Nicht verbunden.");
            return;
        }
        final boolean foreign = foreign(owner, user);
        r.query(foreign ? CockpitText.partitionsSql(owner, ix) : CockpitText.partitionsSql(ix), 100000,
                new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                List<String> parts = new ArrayList<String>();
                for (String[] p : rows) {
                    parts.add(p[0]);
                }
                String script = sync ? TextCatalog.syncScript(owner, ix, parts) : TextCatalog.optimizeScript(owner, ix, parts);
                String title = (sync ? "SYNC " : "OPTIMIZE ") + (foreign ? owner + "." : "") + ix;
                if (!foreign) {
                    host.toWorksheet(title, script);
                    return;
                }
                // pflegen darf nur der Besitzer: ins Worksheet seines Profils, sonst mit Hinweis
                String[] p = host.profileFor(owner);
                host.toWorksheet(p == null ? null : p[0], title,
                        CockpitText.ownerHeader(owner, user, p == null ? null : p[1]) + script);
            }

            @Override
            public void failed(OraError error) {
                host.status("Die Partitionen von " + ix + " ließen sich nicht lesen: " + error.firstLine());
            }
        });
    }

    /** Rechtsklick im Grid: Objektansicht oder Werkbank bei „Oracle Text“, sonst die Knöpfe von „Benutzer“ und „Speicher“. */
    private void rowMenu(MouseEvent e) {
        final CockpitSection.Kind kind = getSection().getKind();
        if (!e.isPopupTrigger() || kind != CockpitSection.Kind.TEXT && kind != CockpitSection.Kind.USERS
                && (kind != CockpitSection.Kind.STORAGE || !growTablespace.isVisible())) {
            return;
        }
        int row = grid.getTable().rowAtPoint(e.getPoint());
        if (row < 0) {
            return;
        }
        grid.selectRow(grid.getTable().convertRowIndexToModel(row));
        final int r = grid.getSelectedRow();
        JPopupMenu menu = new JPopupMenu();
        if (kind == CockpitSection.Kind.STORAGE) {
            String[] items = {"Vergrößern …", "Platz zurückgeben …", "Tablespace entfernen …"};
            for (int i = 0; i < items.length; i++) {
                final int what = i + 1;
                JMenuItem item = new JMenuItem(items[i]);
                item.addActionListener(a -> runTablespace(what));
                menu.add(item);
            }
            menu.show(e.getComponent(), e.getX(), e.getY());
            return;
        }
        if (kind == CockpitSection.Kind.USERS) {
            JMenuItem change = new JMenuItem("Passwort ändern …");
            change.addActionListener(a -> runAction());
            menu.add(change);
            if (removeUser.isVisible()) {
                JMenuItem remove = new JMenuItem("Benutzer entfernen …");
                remove.addActionListener(a -> runRemoveUser());
                menu.add(remove);
            }
            menu.show(e.getComponent(), e.getX(), e.getY());
            return;
        }
        JMenuItem view = new JMenuItem("Objektansicht");
        view.addActionListener(a -> openText(r, false));
        JMenuItem bench = new JMenuItem("In der Textsuche-Werkbank");
        bench.addActionListener(a -> openText(r, true));
        menu.add(view);
        menu.add(bench);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    /** Öffnet den Text-Index der Zeile in der Objektansicht oder der Werkbank. */
    public void openText(int row, boolean bench) {
        String ix = cellAt(CockpitSection.of(CockpitSection.Kind.TEXT), row, "INDEX");
        String owner = ownerAt(row);
        if (ix == null || owner == null) {
            return;
        }
        if (bench) {
            host.openTextBench(owner, ix);
        } else {
            host.openTextIndex(owner, ix);
        }
    }

    public FButton getOptimizeButton() { return optimize; }
    public FButton getErrorsButton() { return errors; }
    public FButton getNewTablespaceButton() { return newTablespace; }
    public FButton getGrowTablespaceButton() { return growTablespace; }
    public FButton getShrinkTablespaceButton() { return shrinkTablespace; }
    public FButton getDropTablespaceButton() { return dropTablespace; }
    public FButton getNewUserButton() { return newUser; }
    public FButton getRemoveUserButton() { return removeUser; }

    private void script(String sql) {
        if (sql == null) {
            host.status("Für diese Zeile fehlen SID und SERIAL#; ohne DBA-Sicht gibt es kein Skript.");
        } else {
            host.toWorksheet("Sitzung beenden", sql);
        }
    }

    private static String join(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        return x.isEmpty() ? y : y.isEmpty() ? x : x + ", " + y;
    }

    // ------------------------------------------------------------------ Aussehen

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        timer.stop();
        auto.setText("Auto: aus");
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        header.setBackground(OraLook.surface());
        pictureHolder.setBackground(OraLook.bg());
        for (CockpitPicture p : pictures.values()) {
            p.applyTheme();
        }
        if (split != null && !pictures.isEmpty()) {
            showPicture();
        }
        repaint();
    }

    private static double num(String v) {
        try {
            return v == null ? Double.NaN : Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    /** Knöpfe nebeneinander; reicht die Breite nicht, beginnt eine neue Reihe, statt dass der letzte verschwindet. */
    private static final class Rows implements LayoutManager {
        private static final int GAP = 8;

        @Override
        public void addLayoutComponent(String name, java.awt.Component c) { }

        @Override
        public void removeLayoutComponent(java.awt.Component c) { }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container p) {
            return preferredLayoutSize(p);
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container p) {
            return place(p, false);
        }

        @Override
        public void layoutContainer(java.awt.Container p) {
            place(p, true);
        }

        private static Dimension place(java.awt.Container p, boolean set) {
            Insets in = p.getInsets();
            int max = p.getWidth() > 0 ? p.getWidth() - in.right : Integer.MAX_VALUE;
            int x = in.left + GAP;
            int y = in.top;
            int row = 0;
            int width = 0;
            for (java.awt.Component c : p.getComponents()) {
                if (!c.isVisible()) {
                    continue;
                }
                Dimension d = c.getPreferredSize();
                if (row > 0 && x + d.width > max) {
                    x = in.left + GAP;
                    y += row + 4;
                    row = 0;
                }
                if (set) {
                    c.setBounds(x, y, d.width, d.height);
                }
                x += d.width + GAP;
                row = Math.max(row, d.height);
                width = Math.max(width, x);
            }
            return new Dimension(width + in.right, y + row + in.bottom);
        }
    }

    /** Die Kennzahlen über den Abschnitten: Sitzungen, Blockierte, Ungültige und die vollsten Tablespaces. */
    private final class Gauges extends JComponent {

        private static final long serialVersionUID = 1L;

        Gauges() {
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(400, 74);
        }

        private int sessions() {
            return data.get(CockpitSection.Kind.SESSIONS).rows.size();
        }

        private int active() {
            CockpitSection s = CockpitSection.of(CockpitSection.Kind.SESSIONS);
            int c = s.column("STATUS");
            int n = 0;
            for (String[] r : data.get(s.getKind()).rows) {
                if ("ACTIVE".equalsIgnoreCase(r[c])) {
                    n++;
                }
            }
            return n;
        }

        private int blocked() {
            return data.get(CockpitSection.Kind.LOCKS).rows.size();
        }

        private int invalid() {
            return data.get(CockpitSection.Kind.INVALID).rows.size();
        }

        String text() {
            StringBuilder sb = new StringBuilder();
            sb.append("Sitzungen ").append(sessions()).append(" (").append(active()).append(" aktiv), Blockiert ")
                    .append(blocked()).append(", Ungültig ").append(invalid());
            CockpitSection st = CockpitSection.of(CockpitSection.Kind.STORAGE);
            for (String[] r : data.get(st.getKind()).rows) {
                double pct = num(r[st.column("BELEGT_PROZENT")]);
                if (!Double.isNaN(pct)) {
                    sb.append(", ").append(r[0]).append(' ').append(Math.round(pct)).append(" %");
                }
            }
            if (disk != null) {
                sb.append(", ").append(disk.getName()).append(' ').append(Drive.size(disk.getFreeMb())).append(" frei");
            }
            return sb.toString();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                int x = 10;
                int y = 8;
                int h = getHeight() - 16;
                boolean any = data.get(CockpitSection.Kind.SESSIONS).loaded;
                x = tile(g2, x, y, h, "Sitzungen", any ? String.valueOf(sessions()) : "–", any ? active() + " aktiv" : "",
                        OraLook.primary());
                boolean locksKnown = data.get(CockpitSection.Kind.LOCKS).loaded && !data.get(CockpitSection.Kind.LOCKS).own;
                x = tile(g2, x, y, h, "Blockiert", locksKnown ? String.valueOf(blocked()) : "–",
                        locksKnown ? (blocked() == 0 ? "keine Sperre" : blocked() == 1 ? "Sitzung wartet" : "Sitzungen warten") : "ohne DBA-Sicht",
                        locksKnown && blocked() > 0 ? OraLook.error() : OraLook.ok());
                boolean inv = data.get(CockpitSection.Kind.INVALID).loaded;
                x = tile(g2, x, y, h, "Ungültig", inv ? String.valueOf(invalid()) : "–", inv ? "Objekte" : "",
                        inv && invalid() > 0 ? OraLook.warn() : OraLook.ok());
                Data users = data.get(CockpitSection.Kind.USERS);
                int[] pw = passwords();
                x = tile(g2, x, y, h, "Passwörter", users.loaded && users.problem == null ? String.valueOf(pw[0] + pw[1]) : "–",
                        !users.loaded || users.problem != null ? "" : pw[0] + pw[1] == 0 ? "alle gültig" : pw[1] == 0 ? "bald fällig" : pw[0] == 0
                                ? "abgelaufen" : "fällig, abgelaufen",
                        pw[0] + pw[1] > 0 ? OraLook.warn() : OraLook.ok());
                // nur, wenn daneben noch Platz für die Tablespaces bleibt
                if (disk != null && getWidth() - x > 132 + 150) {
                    double part = disk.getFree() / (double) disk.getTotal();
                    x = tile(g2, x, y, h, "Laufwerk " + disk.getName(), Drive.size(disk.getFreeMb()), "frei von " + Drive.size(disk.getTotal() / 1048576.0),
                            part < 0.05 ? OraLook.error() : part < 0.1 || diskGrowth > disk.getFreeMb() ? OraLook.warn() : OraLook.ok());
                }
                bars(g2, x + 6, y, getWidth() - x - 16, h);
            } finally {
                g2.dispose();
            }
        }

        private int tile(Graphics2D g2, int x, int y, int h, String label, String value, String sub, Color accent) {
            int w = 124;
            RoundRectangle2D box = new RoundRectangle2D.Double(x, y, w, h, 12, 12);
            g2.setColor(FColors.blend(OraLook.surface(), OraLook.bg(), 0.55f));
            g2.fill(box);
            g2.setColor(FColors.withAlpha(OraLook.rim(), 70));
            g2.draw(box);
            g2.setColor(accent);
            g2.fillRoundRect(x + 8, y + 10, 4, h - 20, 4, 4);
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            g2.setColor(OraLook.muted());
            g2.drawString(label, x + 20, y + 17);
            g2.setFont(OraLook.font(FFontRole.TITLE).deriveFont(Font.BOLD, 22f));
            g2.setColor(OraLook.text());
            g2.drawString(value, x + 20, y + 41);
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            g2.setColor(OraLook.muted());
            g2.drawString(sub, x + 20, y + h - 6);
            return x + w + 8;
        }

        /** Die vollsten Tablespaces als Balken; ohne Prozentangabe (eigene Sicht) nur die Größe. */
        private void bars(Graphics2D g2, int x, int y, int w, int h) {
            CockpitSection st = CockpitSection.of(CockpitSection.Kind.STORAGE);
            List<String[]> rows = data.get(st.getKind()).rows;
            if (rows.isEmpty() || w < 110) {
                return;
            }
            if (w < 300) {
                // Zu schmal für Balken: der vollste Tablespace als vierte Kachel
                String[] top = rows.get(0);
                double pct = num(top[st.column("BELEGT_PROZENT")]);
                double mb = num(top[st.column("BELEGT_MB")]);
                Color c = Double.isNaN(pct) ? OraLook.primary() : pct >= 90 ? OraLook.error() : pct >= 75 ? OraLook.warn() : OraLook.ok();
                tile(g2, x - 6, y, h, "Speicher", Double.isNaN(pct) ? (Double.isNaN(mb) ? "–" : Math.round(mb) + " MB")
                        : Math.round(pct) + " %", String.valueOf(top[0]), c);
                return;
            }
            int rowH = 16;
            int shown = Math.min(rows.size(), Math.max(1, h / rowH));
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            FontMetrics fm = g2.getFontMetrics();
            int nameW = 0;
            for (int i = 0; i < shown; i++) {
                nameW = Math.max(nameW, fm.stringWidth(String.valueOf(rows.get(i)[0])));
            }
            nameW = Math.min(nameW, 150);
            int barX = x + nameW + 10;
            int barW = Math.max(60, Math.min(260, w - nameW - 110));
            for (int i = 0; i < shown; i++) {
                String[] r = rows.get(i);
                int ty = y + i * rowH + 12;
                g2.setColor(OraLook.muted());
                g2.drawString(String.valueOf(r[0]), x, ty);
                double pct = num(r[st.column("BELEGT_PROZENT")]);
                double mb = num(r[st.column("BELEGT_MB")]);
                g2.setColor(FColors.withAlpha(OraLook.rim(), 60));
                g2.fillRoundRect(barX, ty - 8, barW, 8, 8, 8);
                String label;
                if (!Double.isNaN(pct)) {
                    Color c = pct >= 90 ? OraLook.error() : pct >= 75 ? OraLook.warn() : OraLook.ok();
                    g2.setColor(c);
                    g2.fillRoundRect(barX, ty - 8, (int) Math.max(4, Math.round(barW * Math.min(100, pct) / 100.0)), 8, 8, 8);
                    label = Math.round(pct) + " %";
                } else {
                    label = Double.isNaN(mb) ? "" : Math.round(mb) + " MB";
                }
                g2.setColor(OraLook.text());
                g2.drawString(label, barX + barW + 8, ty);
            }
        }
    }
}
