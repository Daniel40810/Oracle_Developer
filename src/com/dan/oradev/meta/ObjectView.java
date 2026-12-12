package com.dan.oradev.meta;

import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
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

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * Ansicht eines Datenbankobjekts in der mittleren Zone. Tabellen und Views
 * zeigen Spalten, Daten, Constraints, Indizes und DDL; PL/SQL-Einheiten ihren
 * Quelltext mit Kompilieren und Fehlerliste; alles andere die DDL.
 */
public final class ObjectView {

    /** Meldungen an das Hauptfenster. */
    public interface Host {
        void status(String text);

        /** Das Daten-Grid einer Tabelle oder View ist angelegt; {@code name} ist „BESITZER.NAME". */
        default void gridOpened(ResultGrid grid, String name) { }

        /** Die Ansicht wird geschlossen. */
        default void gridClosed(ResultGrid grid) { }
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

    public ObjectView(CatalogNode node, OraSession session, SqlRunner runner, Host host) {
        this.node = node;
        this.session = session;
        this.runner = runner;
        this.host = host;
        String owner = node.getOwner();
        String name = node.getName();
        String type = node.getType();

        if (Catalog.isRelation(type)) {
            add(new GridSection("Spalten", Catalog.columnsSql(owner, name)));
            add(new GridSection("Daten", Catalog.dataSql(owner, name)));
            add(new ProfileSection("Profil", "VIEW".equals(type)));
            if (!"VIEW".equals(type)) {
                add(new GridSection("Constraints", Catalog.constraintsSql(owner, name)));
                add(new GridSection("Indizes", Catalog.indexesSql(owner, name)));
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
        return current() instanceof GridSection ? ((GridSection) current()).grid.getResult() : null;
    }

    /** Grid des sichtbaren Abschnitts, wenn er eines ist. */
    public ResultGrid getCurrentGrid() {
        return current() instanceof GridSection ? ((GridSection) current()).grid : null;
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
