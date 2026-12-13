package com.dan.oradev.meta;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.profile.ProfileView;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.text.Entities;
import com.dan.oradev.text.EntityView;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextData;
import com.dan.oradev.text.TextIndexInfo;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * Ansicht eines Datenbankobjekts in der mittleren Zone. Tabellen und Views
 * zeigen Spalten, Daten, Constraints, Indizes und DDL; PL/SQL-Einheiten ihren
 * Quelltext mit Kompilieren und Fehlerliste; Text-Indizes und die übrigen
 * Objekte von Oracle Text ihre eigenen Abschnitte (Phase 21); alles andere die DDL.
 */
public final class ObjectView {

    /** Meldungen an das Hauptfenster. */
    public interface Host {
        void status(String text);

        /** Das Daten-Grid einer Tabelle oder View ist angelegt; {@code name} ist „BESITZER.NAME". */
        default void gridOpened(ResultGrid grid, String name) { }

        /** Die Ansicht wird geschlossen. */
        default void gridClosed(ResultGrid grid) { }

        /** Ein Skript in ein neues Worksheet der Verbindung; ausgeführt wird es nicht. */
        default void toWorksheet(String profileId, String title, String sql) { }

        /** Ein anderes Objekt öffnen, z. B. einen Index aus der Pille „Indizes“ einer Tabelle. */
        default void openObject(CatalogNode node) { }

        /** Die Textsuche-Werkbank mit diesem Text-Index öffnen (Phase 22). */
        default void openTextBench(String profileId, String owner, String index) { }
    }

    /** Lädt den Inhalt eines Abschnitts auf dem Ausführungs-Thread der Sitzung. */
    private interface Loader<T> {
        T load(Connection con, SqlRunner.Watch watch) throws Exception;
    }

    private final CatalogNode node;
    private final OraSession session;
    private final SqlRunner runner;
    private final Host host;
    private final PillBar pills = new PillBar();
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final JPanel component = new JPanel(new BorderLayout());
    private final List<Section> sections = new ArrayList<Section>();
    private final List<FTheme.ThemeListener> themeListeners = new ArrayList<FTheme.ThemeListener>();
    private final TextIndexInfo textInfo;

    public ObjectView(CatalogNode node, OraSession session, SqlRunner runner, Host host) {
        this(node, session, runner, host, null);
    }

    /**
     * @param textInfo bei einem Text-Index seine Art und Lage (vorab gelesen), sonst {@code null}
     */
    public ObjectView(CatalogNode node, OraSession session, SqlRunner runner, Host host, TextIndexInfo textInfo) {
        this.node = node;
        this.session = session;
        this.runner = runner;
        this.host = host;
        this.textInfo = textInfo;
        final String owner = node.getOwner();
        final String name = node.getName();
        String type = node.getType();
        final boolean own = owner.equalsIgnoreCase(session.getProfile().getUser());

        if (TextCatalog.INDEX.equals(type) && textInfo != null) {
            addTextIndex(textInfo);
        } else if (TextCatalog.PREFERENCE.equals(type)) {
            add(new GridSection("Attribute", TextCatalog.preferenceValuesSql(owner, name, own)));
            add(new WorkTextSection("Skript", (con, w) -> TextData.preferenceScript(con, w, owner, name, own),
                    "Präferenz " + name, "Skript zum Neuanlegen, nur lesend"));
        } else if (TextCatalog.SECTION_GROUP.equals(type)) {
            add(new GridSection("Abschnitte", TextCatalog.sectionsSql(owner, name, own)));
        } else if (TextCatalog.STOPLIST.equals(type)) {
            add(new GridSection("Wörter", TextCatalog.stopwordsSql(owner, name, own)));
        } else if (TextCatalog.THESAURUS.equals(type)) {
            add(new WorkTextSection("Inhalt", (con, w) -> TextData.thesaurus(con, w, owner, name, own),
                    "Thesaurus " + name, "CTX_THES.EXPORT_THESAURUS im Format von ctxload"));
            add(new GridSection("Phrasen", TextCatalog.thesaurusPhrasesSql(owner, name, own)));
        } else if (TextCatalog.INDEX_SET.equals(type)) {
            add(new GridSection("Indizes", TextCatalog.indexSetIndexesSql(owner, name, own)));
        } else if (TextCatalog.EXTRACT_POLICY.equals(type)) {
            add(new GridSection("Regeln", Entities.rulesSql(name)));
            add(new GridSection("Stopp-Entitäten", Entities.stopEntitiesSql(name)));
            add(new GridSection("Eigenschaften", Entities.valuesSql(name)));
            add(new EntitySection("Probe", name));
            add(new WorkTextSection("Skript", (con, w) -> Entities.script(con, w, name),
                    "Extraktions-Policy " + name, "Skript zum Neuanlegen (CTX_ENTITY mit Position), nur lesend"));
        } else if (TextCatalog.INDEX.equals(type)) {
            add(new DdlSection("DDL", "INDEX"));
        } else if (Catalog.isRelation(type)) {
            add(new GridSection("Spalten", Catalog.columnsSql(owner, name)));
            add(new GridSection("Daten", Catalog.dataSql(owner, name)));
            add(new ProfileSection("Profil", "VIEW".equals(type)));
            if (!"VIEW".equals(type)) {
                add(new GridSection("Constraints", Catalog.constraintsSql(owner, name)));
                GridSection indexes = new GridSection("Indizes", Catalog.indexesSql(owner, name));
                add(indexes);
                openIndexOnDoubleClick(indexes.grid);
            }
            add(new DdlSection("DDL", type));
        } else if ("PACKAGE".equals(type) || "TYPE".equals(type)) {
            add(new SourceSection("Spezifikation", type));
            add(new SourceSection("Body", type + " BODY"));
        } else if (Catalog.isSource(type)) {
            add(new SourceSection("Quelltext", type));
        } else {
            add(new DdlSection("DDL", type));
        }

        pills.setListener(new PillBar.Listener() {
            @Override
            public void selected(int index) {
                show(index);
            }
        });
        component.add(pills, BorderLayout.NORTH);
        component.add(body, BorderLayout.CENTER);
        show(0);
    }

    private void add(Section s) {
        sections.add(s);
        pills.addPill(s.label);
        body.add(s.component(), s.label);
    }

    // ------------------------------------------------------------------ Oracle Text

    /** Abschnitte eines Text-Index: Übersicht, Wörter, Wartend/Fehler, Partitionen, Bericht, Skript. */
    private void addTextIndex(final TextIndexInfo info) {
        WorkGridSection overview = new WorkGridSection("Übersicht", (con, w) -> TextData.overview(con, w, info));
        add(overview);
        overview.grid.addFooterButton("SYNC-Skript …", this::syncScript)
                .setToolTipText("Skript ins Worksheet: CTX_DDL.SYNC_INDEX, bei lokalen Indizes je Partition");
        overview.grid.addFooterButton("OPTIMIZE-Skript …", this::optimizeScript)
                .setToolTipText("Skript ins Worksheet: CTX_DDL.OPTIMIZE_INDEX (FAST, dazu FULL und REBUILD als Kommentar)");
        overview.grid.addFooterButton("In der Werkbank", this::openTextBench)
                .setToolTipText("Öffnet die Textsuche-Werkbank mit diesem Index");
        add(new WordsSection("Wörter", info));
        WorkGridSection pending = new WorkGridSection("Wartend/Fehler", (con, w) -> TextData.pending(con, w, info));
        add(pending);
        pending.grid.addFooterButton("SYNC-Skript …", this::syncScript);
        if (info.isPartitioned()) {
            add(new GridSection("Partitionen", TextCatalog.partitionsSql(info.getOwner(), info.getName())));
        }
        add(new WorkTextSection("Bericht", (con, w) -> TextData.report(con, w, info), null,
                "CTX_REPORT: Beschreibung und Größe, nur lesend"));
        add(new WorkTextSection("Skript", (con, w) -> TextData.script(con, w, info), "Index " + info.qualified(),
                "CTX_REPORT.CREATE_INDEX_SCRIPT: Präferenzen und CREATE INDEX zum Nachbauen"));
    }

    /** Die vorab gelesenen Angaben zum Text-Index oder {@code null}. */
    public TextIndexInfo getTextInfo() {
        return textInfo;
    }

    /** Öffnet die Textsuche-Werkbank mit diesem Text-Index. */
    public void openTextBench() {
        if (textInfo != null) {
            host.openTextBench(node.getProfileId(), textInfo.getOwner(), textInfo.getName());
        }
    }

    /** SYNC-Skript für diesen Text-Index ins Worksheet. */
    public void syncScript() {
        textScript(true);
    }

    /** OPTIMIZE-Skript für diesen Text-Index ins Worksheet. */
    public void optimizeScript() {
        textScript(false);
    }

    private void textScript(final boolean sync) {
        final TextIndexInfo info = textInfo;
        if (info == null) {
            return;
        }
        final String title = (sync ? "SYNC " : "OPTIMIZE ") + info.qualified();
        if (!info.isPartitioned()) {
            host.toWorksheet(node.getProfileId(), title, sync ? TextCatalog.syncScript(info.getOwner(), info.getName(), null)
                    : TextCatalog.optimizeScript(info.getOwner(), info.getName(), null));
            return;
        }
        runner.work((con, w) -> TextData.partitions(con, w, info.getOwner(), info.getName()), false,
                new SqlRunner.WorkCallback<List<String>>() {
                    @Override
                    public void done(List<String> parts) {
                        host.toWorksheet(node.getProfileId(), title,
                                sync ? TextCatalog.syncScript(info.getOwner(), info.getName(), parts)
                                        : TextCatalog.optimizeScript(info.getOwner(), info.getName(), parts));
                    }

                    @Override
                    public void failed(OraError error) {
                        host.status(title + ": Partitionen nicht lesbar – " + error.firstLine());
                    }
                });
    }

    /** Doppelklick auf eine Zeile der Pille „Indizes“ öffnet den Index (Text-Indizes in ihrer eigenen Ansicht). */
    private void openIndexOnDoubleClick(final ResultGrid grid) {
        final JTable table = grid.getTable();
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                int view = table.rowAtPoint(e.getPoint());
                openIndexRow(grid, view < 0 ? -1 : table.convertRowIndexToModel(view));
            }
        });
    }

    /** Öffnet den Index in Zeile {@code row} der Pille „Indizes“ (auch für Tests). */
    public boolean openIndexRow(ResultGrid grid, int row) {
        ResultCursor c = grid.getResult();
        if (c == null || row < 0 || row >= c.getRowCount()) {
            return false;
        }
        int col = c.columnNamed("Index");
        if (col < 0) {
            return false;
        }
        String index = c.getRow(row)[col].getText();
        if (index == null || index.isEmpty()) {
            return false;
        }
        host.openObject(new CatalogNode(CatalogNode.Kind.OBJECT, node.getProfileId(), node.getOwner(), "INDEX", index));
        return true;
    }

    private void show(int index) {
        Section s = sections.get(index);
        cards.show(body, s.label);
        if (!s.loaded) {
            s.loaded = true;
            s.load();
        } else {
            pills.setInfo(s.info, s.infoError);
        }
    }

    public CatalogNode getNode() { return node; }
    public JComponent getComponent() { return component; }

    /** Kennung der Ansicht im Dock. */
    public String getId() {
        return "obj:" + node.key();
    }

    public String getTitle() {
        return node.getName();
    }

    /** Name der Quelle für die Karte: „BESITZER.NAME". */
    public String getLayerName() {
        return node.getOwner() + "." + node.getName();
    }

    public PillBar getPills() { return pills; }

    /** Wählt einen Abschnitt über seinen Namen (für Tests und Befehle). */
    public boolean select(String label) {
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i).label.equals(label)) {
                pills.select(i);
                return true;
            }
        }
        return false;
    }

    private Section current() {
        return sections.get(pills.getSelected());
    }

    /** {@code true}, wenn gerade ein Quelltext-Abschnitt vorn liegt. */
    public boolean isSourceShowing() {
        return current() instanceof SourceSection;
    }

    /** Lädt den sichtbaren Abschnitt neu. */
    public void refresh() {
        current().load();
    }

    /** Kompiliert den sichtbaren Quelltext. */
    public void compile() {
        if (current() instanceof SourceSection) {
            ((SourceSection) current()).compile();
        }
    }

    /** Ergebnis des sichtbaren Abschnitts, wenn er ein Grid ist (für Tests). */
    public ResultCursor getCurrentResult() {
        ResultGrid g = getCurrentGrid();
        return g == null ? null : g.getResult();
    }

    /** Grid des sichtbaren Abschnitts, wenn er eines ist. */
    public ResultGrid getCurrentGrid() {
        if (current() instanceof GridSection) {
            return ((GridSection) current()).grid;
        }
        return current() instanceof WorkGridSection ? ((WorkGridSection) current()).grid : null;
    }

    /** Ob der sichtbare Abschnitt noch lädt. */
    public boolean isCurrentLoading() {
        return "lädt …".equals(current().info);
    }

    /** Hinweis des sichtbaren Abschnitts (rechts in der Pillenleiste). */
    public String getCurrentInfo() {
        return current().info;
    }

    /** Ob der Hinweis des sichtbaren Abschnitts ein Fehler ist. */
    public boolean isCurrentInfoError() {
        return current().infoError;
    }

    /** Das Suchfeld der Pille „Wörter“ eines Text-Index oder {@code null}. */
    public FTextfield getWordFilter() {
        for (Section s : sections) {
            if (s instanceof WordsSection) {
                return ((WordsSection) s).filter;
            }
        }
        return null;
    }

    /** Die Probe einer Extraktions-Policy oder {@code null}. */
    public EntityView getEntityView() {
        for (Section s : sections) {
            if (s instanceof EntitySection) {
                return ((EntitySection) s).view;
            }
        }
        return null;
    }

    /** Das Spaltenprofil, wenn die Ansicht eines hat (Tabellen und Views). */
    public ProfileView getProfileView() {
        for (Section s : sections) {
            if (s instanceof ProfileSection) {
                return ((ProfileSection) s).view;
            }
        }
        return null;
    }

    /** Editor des sichtbaren Abschnitts, wenn er Text zeigt. */
    public SqlEditor getCurrentEditor() {
        Section s = current();
        if (s instanceof SourceSection) {
            return ((SourceSection) s).editor;
        }
        if (s instanceof WorkTextSection) {
            return ((WorkTextSection) s).editor;
        }
        return s instanceof DdlSection ? ((DdlSection) s).editor : null;
    }

    /** Fehlerzeilen des sichtbaren Quelltext-Abschnitts. */
    public List<String> getCurrentErrors() {
        if (!(current() instanceof SourceSection)) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<String>();
        DefaultListModel<OraError.Detail> m = ((SourceSection) current()).errorModel;
        for (int i = 0; i < m.size(); i++) {
            out.add(m.get(i).toString());
        }
        return out;
    }

    /** {@code true}, wenn die Tastatur gerade in dieser Ansicht steht. */
    public boolean hasFocus() {
        java.awt.Component f = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return f != null && javax.swing.SwingUtilities.isDescendingFrom(f, component);
    }

    /** Schließt die offenen Ergebnisse dieser Ansicht. */
    public void dispose() {
        for (FTheme.ThemeListener l : themeListeners) {
            FTheme.getInstance().removeThemeListener(l);
        }
        themeListeners.clear();
        for (Section s : sections) {
            if (s instanceof GridSection) {
                runner.closeCursor(s);
                host.gridClosed(((GridSection) s).grid);
            } else if (s instanceof WordsSection) {
                ((WordsSection) s).timer.stop();
                host.gridClosed(((WordsSection) s).grid);
            }
        }
    }

    private void info(Section s, String text, boolean error) {
        s.info = text;
        s.infoError = error;
        if (s == current()) {
            pills.setInfo(text, error);
        }
    }

    // ------------------------------------------------------------------ Abschnitte

    private abstract class Section {
        final String label;
        boolean loaded;
        String info = "";
        boolean infoError;

        Section(String label) {
            this.label = label;
        }

        abstract JComponent component();

        abstract void load();
    }

    /** Das Spaltenprofil: Statistik sofort, „genau zählen“ auf Knopfdruck. */
    private final class ProfileSection extends Section {
        private final ProfileView view;

        ProfileSection(String label, boolean isView) {
            super(label);
            final ProfileSection self = this;
            view = new ProfileView(node.getOwner(), node.getName(), isView, runner, new ProfileView.Host() {
                @Override
                public void info(String text, boolean error) {
                    ObjectView.this.info(self, text, error);
                }

                @Override
                public void status(String text) {
                    host.status(text);
                }
            });
        }

        @Override
        JComponent component() {
            return view;
        }

        @Override
        void load() {
            view.load();
        }
    }

    /** Abschnitt, der das Ergebnis einer Abfrage als Grid zeigt. */
    private final class GridSection extends Section {
        private final String sql;
        private final ResultGrid grid = new ResultGrid();

        GridSection(String label, String sql) {
            super(label);
            this.sql = sql;
            grid.setLoader(new ResultGrid.Loader() {
                @Override
                public void fetchMore(ResultCursor cursor) {
                    runner.fetchMore(cursor, SqlRunner.PAGE_SIZE);
                }

                @Override
                public void fetchAll(ResultCursor cursor, Runnable done) {
                    runner.fetchAll(cursor, done);
                }
            });
            if ("Daten".equals(label)) {
                host.gridOpened(grid, getLayerName());
            }
        }

        @Override
        JComponent component() {
            return grid;
        }

        @Override
        void load() {
            info(this, "lädt …", false);
            final GridSection self = this;
            List<SqlStatement> st = SqlScriptSplitter.split(sql);
            runner.run(this, st, false, new RunListener() {
                @Override
                public void statementStarted(SqlStatement s, int index, int total) { }

                @Override
                public void message(Tone tone, String text) { }

                @Override
                public void resultSet(ResultCursor cursor) {
                    grid.showResult(cursor);
                    info(self, node.getOwner() + "." + node.getName(), false);
                }

                @Override
                public void statementFailed(SqlStatement s, OraError error) {
                    info(self, error.firstLine(), true);
                }

                @Override
                public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

                @Override
                public void finished(int statements, int errors, long millis, boolean cancelled) { }
            });
        }
    }

    /** Abschnitt mit einem Grid, dessen Zeilen das Programm selbst liest (Oracle Text). */
    private class WorkGridSection extends Section {
        final ResultGrid grid = new ResultGrid();
        private Loader<TextData.Table> loader;
        private int generation;

        WorkGridSection(String label, Loader<TextData.Table> loader) {
            super(label);
            this.loader = loader;
            grid.setLoader(new ResultGrid.Loader() {
                @Override
                public void fetchMore(ResultCursor cursor) { }

                @Override
                public void fetchAll(ResultCursor cursor, Runnable done) {
                    done.run();
                }
            });
        }

        void setLoader(Loader<TextData.Table> loader) {
            this.loader = loader;
        }

        @Override
        JComponent component() {
            return grid;
        }

        @Override
        void load() {
            info(this, "lädt …", false);
            final WorkGridSection self = this;
            final int gen = ++generation;
            runner.work(loader::load, false, new SqlRunner.WorkCallback<TextData.Table>() {
                @Override
                public void done(TextData.Table t) {
                    if (gen != generation) {
                        return;   // eine neuere Abfrage ist unterwegs
                    }
                    grid.showResult(t.cursor(self));
                    info(self, t.getNote().isEmpty() ? node.getOwner() + "." + node.getName() : t.getNote(), t.isNoteError());
                }

                @Override
                public void failed(OraError error) {
                    if (gen == generation) {
                        info(self, error.firstLine(), true);
                    }
                }
            });
        }
    }

    /** Die häufigsten Wörter eines Text-Index mit Suchfeld; Datenbalken zeigen die Dokumentzahl. */
    private final class WordsSection extends WorkGridSection {
        private static final int MAX = 500;
        private final FTextfield filter = new FTextfield();
        private final JPanel panel = new JPanel(new BorderLayout());
        private final JPanel top = new JPanel(new BorderLayout());
        private final Timer timer;

        WordsSection(String label, final TextIndexInfo info) {
            super(label, null);
            setLoader((con, w) -> TextData.words(con, w, info, filter.getText(), MAX));
            filter.setLabelText("Wörter, die so anfangen");
            timer = new Timer(350, e -> load());
            timer.setRepeats(false);
            filter.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    timer.restart();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    timer.restart();
                }

                @Override
                public void changedUpdate(DocumentEvent e) { }
            });
            top.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 12));
            top.add(filter, BorderLayout.CENTER);
            panel.add(top, BorderLayout.NORTH);
            panel.add(grid, BorderLayout.CENTER);
            styleTop();
            FTheme.ThemeListener l = theme -> styleTop();
            themeListeners.add(l);
            FTheme.getInstance().addThemeListener(l);
            host.gridOpened(grid, getLayerName());
        }

        private void styleTop() {
            top.setBackground(OraLook.bg());
            panel.setBackground(OraLook.bg());
        }

        @Override
        JComponent component() {
            return panel;
        }
    }

    /** Abschnitt mit Text, den das Programm liest (Bericht, Skript, Thesaurus); auf Wunsch mit „Ins Worksheet“. */
    private final class WorkTextSection extends Section {
        private final SqlEditor editor = new SqlEditor();
        private final Loader<String> loader;
        private final String done;
        private final JPanel panel = new JPanel(new BorderLayout());
        private final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));

        /**
         * @param worksheetTitle Titel für „Ins Worksheet“; {@code null}: kein Knopf
         * @param doneInfo       Hinweis nach dem Laden
         */
        WorkTextSection(String label, Loader<String> loader, final String worksheetTitle, String doneInfo) {
            super(label);
            this.loader = loader;
            this.done = doneInfo;
            editor.setEditable(false);
            panel.add(editor, BorderLayout.CENTER);
            if (worksheetTitle != null) {
                FButton to = new FButton("Ins Worksheet");
                to.setVariant(FButtonVariant.GHOST);
                to.setToolTipText("Legt den Text in ein neues Worksheet dieser Verbindung; ausgeführt wird nichts");
                to.addActionListener(e -> host.toWorksheet(node.getProfileId(), worksheetTitle, editor.getText()));
                bar.add(to);
                panel.add(bar, BorderLayout.SOUTH);
            }
            styleBar();
            FTheme.ThemeListener l = theme -> styleBar();
            themeListeners.add(l);
            FTheme.getInstance().addThemeListener(l);
        }

        private void styleBar() {
            bar.setBackground(OraLook.surface());
        }

        @Override
        JComponent component() {
            return panel;
        }

        @Override
        void load() {
            info(this, "lädt …", false);
            final WorkTextSection self = this;
            runner.work(loader::load, false, new SqlRunner.WorkCallback<String>() {
                @Override
                public void done(String text) {
                    editor.setText(text == null ? "" : text);
                    info(self, done, false);
                }

                @Override
                public void failed(OraError error) {
                    editor.setText("");
                    info(self, error.firstLine(), true);
                }
            });
        }
    }

    /** Probe einer Extraktions-Policy: Text eintippen, Entitäten suchen (CTX_ENTITY.EXTRACT). */
    private final class EntitySection extends Section {
        private final EntityView view;
        private boolean ran;

        EntitySection(String label, String policy) {
            super(label);
            view = new EntityView(runner, policy, true);
            final EntitySection self = this;
            view.setListener(() -> info(self, view.getNote(), view.isNoteError()));
        }

        @Override
        JComponent component() {
            return view;
        }

        @Override
        void load() {
            if (!ran) {
                ran = true;
                view.extract();
            }
            info(this, view.isBusy() ? "sucht Entitäten …" : view.getNote(), view.isNoteError());
        }
    }

    /** Abschnitt mit der DDL aus DBMS_METADATA, nur lesend. */
    private final class DdlSection extends Section {
        private final String type;
        private final SqlEditor editor = new SqlEditor();

        DdlSection(String label, String type) {
            super(label);
            this.type = type;
            editor.setEditable(false);
        }

        @Override
        JComponent component() {
            return editor;
        }

        @Override
        void load() {
            info(this, "lädt …", false);
            final DdlSection self = this;
            runner.query(Catalog.ddlSql(node.getOwner(), node.getName(), type), 1, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    String ddl = rows.isEmpty() || rows.get(0)[0] == null ? "" : rows.get(0)[0].trim();
                    editor.setText(ddl);
                    info(self, "DDL aus DBMS_METADATA, nur lesend", false);
                }

                @Override
                public void failed(OraError error) {
                    info(self, error.firstLine(), true);
                }
            });
        }
    }

    /** Abschnitt mit dem Quelltext einer PL/SQL-Einheit, Kompilieren und Fehlerliste. */
    private final class SourceSection extends Section {
        private final String type;
        private final SqlEditor editor = new SqlEditor();
        private final DefaultListModel<OraError.Detail> errorModel = new DefaultListModel<OraError.Detail>();
        private final JList<OraError.Detail> errorList = new JList<OraError.Detail>(errorModel);
        private final FScrollPane errorScroll = new FScrollPane(errorList);
        private final JPanel panel = new JPanel(new BorderLayout());
        private final boolean ownSchema;
        private boolean compiling;
        private int shift;

        SourceSection(String label, String type) {
            super(label);
            this.type = type;
            String current = session.getCurrentSchema().isEmpty() ? session.getProfile().getUser()
                    : session.getCurrentSchema();
            ownSchema = current.equalsIgnoreCase(node.getOwner());
            editor.setEditable(ownSchema);
            errorList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            errorList.setFixedCellHeight(22);
            errorList.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
            errorList.addListSelectionListener(new ListSelectionListener() {
                @Override
                public void valueChanged(ListSelectionEvent e) {
                    OraError.Detail d = errorList.getSelectedValue();
                    if (d != null && !e.getValueIsAdjusting()) {
                        editor.markError(shift + d.getOffset());
                    }
                }
            });
            errorScroll.setBorder(BorderFactory.createEmptyBorder());
            errorScroll.setPreferredSize(new Dimension(200, 110));
            errorScroll.setVisible(false);
            panel.add(editor, BorderLayout.CENTER);
            panel.add(errorScroll, BorderLayout.SOUTH);
            styleList();
            FTheme.ThemeListener l = new FTheme.ThemeListener() {
                @Override
                public void themeChanged(FTheme theme) {
                    styleList();
                }
            };
            themeListeners.add(l);
            FTheme.getInstance().addThemeListener(l);
        }

        private void styleList() {
            errorList.setBackground(OraLook.surface());
            errorList.setForeground(OraLook.error());
            errorList.setSelectionBackground(OraLook.error());
            errorList.setSelectionForeground(OraLook.bg());
            errorList.setFont(OraLook.font(FFontRole.BODY));
            errorScroll.setBodyColor(OraLook.surface());
        }

        @Override
        JComponent component() {
            return panel;
        }

        @Override
        void load() {
            info(this, "lädt …", false);
            final SourceSection self = this;
            runner.query(Catalog.sourceSql(node.getOwner(), node.getName(), type), 200000, new SqlRunner.RowsCallback() {
                @Override
                public void rows(List<String[]> rows) {
                    showErrors(Collections.<OraError.Detail>emptyList());
                    if (rows.isEmpty()) {
                        editor.setText("");
                        editor.setEditable(false);
                        info(self, "Body".equals(label) ? "Kein Body vorhanden oder für diese Sitzung nicht sichtbar"
                                : "Kein Quelltext sichtbar", false);
                        return;
                    }
                    StringBuilder sb = new StringBuilder("CREATE OR REPLACE ");
                    for (String[] r : rows) {
                        sb.append(r[0] == null ? "" : r[0]);
                    }
                    String text = sb.toString();
                    while (text.endsWith("\n") || text.endsWith(" ")) {
                        text = text.substring(0, text.length() - 1);
                    }
                    editor.setText(text + "\n/\n");
                    editor.setEditable(ownSchema);
                    info(self, ownSchema ? "Strg+Enter kompiliert" : "Nur lesend: gehört " + node.getOwner()
                            + ", Sitzung ist " + session.getProfile().getUser().toUpperCase(), false);
                }

                @Override
                public void failed(OraError error) {
                    info(self, error.firstLine(), true);
                }
            });
        }

        void compile() {
            if (!ownSchema || !editor.isEditable()) {
                host.status("Nur lesend: " + node.getOwner() + "." + node.getName());
                return;
            }
            if (compiling) {
                return;
            }
            if (runner.hasOpenTransaction()) {
                // CREATE OR REPLACE ist DDL und würde die offene Transaktion der Sitzung stillschweigend festschreiben.
                info(this, "Offene Transaktion: erst Commit (F11) oder Rollback (F12), Kompilieren schreibt sie sonst fest",
                        true);
                host.status("Nicht kompiliert: offene Transaktion in dieser Verbindung");
                return;
            }
            List<SqlStatement> list = SqlScriptSplitter.split(editor.getText());
            if (list.isEmpty()) {
                host.status("Kein Quelltext zum Kompilieren");
                return;
            }
            final SqlStatement st = list.get(0);
            final SourceSection self = this;
            shift = st.getStart();
            compiling = true;
            editor.clearError();
            info(this, "kompiliert …", false);
            runner.run(this, Collections.singletonList(st), false, new RunListener() {
                private boolean failed;

                @Override
                public void statementStarted(SqlStatement s, int index, int total) { }

                @Override
                public void message(Tone tone, String text) { }

                @Override
                public void resultSet(ResultCursor cursor) { }

                @Override
                public void statementFailed(SqlStatement s, OraError error) {
                    failed = true;
                    if (error.getDetails().isEmpty()) {
                        showErrors(Collections.singletonList(new OraError.Detail(1, 1, error.firstLine(),
                                Math.max(0, error.getPosition()))));
                        info(self, error.firstLine(), true);
                    } else {
                        showErrors(error.getDetails());
                        int n = error.getDetails().size();
                        info(self, n + " Kompilierfehler", true);
                    }
                    editor.markError(shift + Math.max(0, error.getPosition()));
                }

                @Override
                public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

                @Override
                public void finished(int statements, int errors, long millis, boolean cancelled) {
                    compiling = false;
                    if (!failed) {
                        showErrors(Collections.<OraError.Detail>emptyList());
                        info(self, "Kompiliert ohne Fehler", false);
                    }
                    host.status(node.getOwner() + "." + node.getName() + (failed ? ": Kompilierfehler" : ": kompiliert"));
                }
            });
        }

        private void showErrors(List<OraError.Detail> errors) {
            errorModel.clear();
            for (OraError.Detail d : errors) {
                errorModel.addElement(d);
            }
            errorScroll.setVisible(!errors.isEmpty());
            panel.revalidate();
            panel.repaint();
        }
    }
}
