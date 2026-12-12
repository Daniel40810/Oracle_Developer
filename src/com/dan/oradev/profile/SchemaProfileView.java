package com.dan.oradev.profile;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;

/**
 * Das Schema-Profil: alle Tabellen eines Schemas auf einen Blick. Oben das
 * Bojenfeld ({@link SchemaBuoys}), darunter die Liste der Tabellen mit
 * Zeilen, Spalten, NULL-Anteilen und dem Zustand der Statistik. Alles kommt
 * aus der Optimizer-Statistik; genau gezählt wird im Profil einer Tabelle
 * (Doppelklick). „Statistik erneuern" legt ein Skript ins Worksheet.
 */
public final class SchemaProfileView extends JPanel {

    /** Was die Ansicht vom Programm braucht. */
    public interface Host {
        void status(String text);

        /** Ein Skript in ein neues Worksheet der Verbindung; ausgeführt wird es nicht. */
        void toWorksheet(String profileId, String title, String sql);

        /** Die Objektansicht einer Tabelle mit ihrem Profil öffnen. */
        void openTable(String profileId, String owner, String table);

        /** Ein Grid der Ansicht ist entstanden (Knöpfe „Diagramm", „PowerShell"). */
        default void gridOpened(ResultGrid grid) { }
    }

    private static final long serialVersionUID = 1L;

    /** Spalten der Liste. */
    public static final String[] COLUMNS = {"Tabelle", "Zeilen", "Spalten", "NULL %", "NULL max %", "ganz NULL",
        "Statistik", "Stand"};

    /** Ob neue Ansichten mit Bild öffnen (gemerkt als {@code schema.bild}). */
    private static volatile boolean pictureDefault = true;

    private final String profileId;
    private final String owner;
    private final transient SqlRunner runner;
    private final transient Host host;
    private final FButton refresh = new FButton("Neu lesen");
    private final FButton open = new FButton("Profil der Tabelle");
    private final FButton gather = new FButton("Statistik erneuern …");
    private final FButton pictureButton = new FButton("Bild: an");
    private final JLabel info = new JLabel(" ");
    private final JPanel bar = new JPanel(new BorderLayout());
    private final JPanel center = new JPanel(new BorderLayout());
    private final SchemaBuoys buoys = new SchemaBuoys();
    private final ResultGrid list = new ResultGrid();
    private final FSplitPane split;
    private transient SchemaProfile profile;
    private boolean loading;
    private boolean pictureVisible;
    private String problem;
    private int generation;
    private boolean syncing;
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public SchemaProfileView(String profileId, String owner, SqlRunner runner, Host host) {
        super(new BorderLayout());
        this.profileId = profileId;
        this.owner = owner;
        this.runner = runner;
        this.host = host;
        this.profile = new SchemaProfile(owner);
        for (FButton b : new FButton[] {refresh, open, gather, pictureButton}) {
            b.setVariant(FButtonVariant.GHOST);
        }
        refresh.setToolTipText("Liest die Statistik des Schemas neu");
        open.setToolTipText("Öffnet die gewählte Tabelle mit ihrem Profil (auch Doppelklick in der Liste)");
        gather.setToolTipText("Skript ins Worksheet: DBMS_STATS für die gewählten Tabellen, ohne Wahl für alle mit veralteter oder fehlender Statistik");
        pictureButton.setToolTipText("Bojenfeld ein- oder ausblenden");
        refresh.addActionListener(e -> load());
        open.addActionListener(e -> openSelected());
        gather.addActionListener(e -> gatherScript());
        pictureButton.addActionListener(e -> setPictureVisible(!pictureVisible));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(refresh);
        buttons.add(open);
        buttons.add(gather);
        buttons.add(pictureButton);
        bar.setOpaque(true);
        bar.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 12));
        bar.add(buttons, BorderLayout.WEST);
        bar.add(info, BorderLayout.EAST);
        split = FSplitPane.verticalSplit(buoys, list);
        split.setDividerPosition(0.5);
        add(bar, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        buoys.setPick(new SchemaBuoys.Pick() {
            @Override
            public void picked(SchemaProfile.Table table) {
                int i = profile.getTables().indexOf(table);
                if (i >= 0) {
                    syncing = true;
                    try {
                        list.selectRow(i);
                    } finally {
                        syncing = false;
                    }
                    updateButtons();
                    host.status(table.getName() + ": " + SchemaBuoys.info(table));
                }
            }

            @Override
            public void cleared() {
                syncing = true;
                try {
                    list.getTable().clearSelection();
                } finally {
                    syncing = false;
                }
                updateButtons();
            }
        });
        list.getTable().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                listSelectionChanged();
            }
        });
        list.getTable().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    openSelected();
                }
            }
        });
        list.getTable().getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "schemaprofil.open");
        list.getTable().getActionMap().put("schemaprofil.open", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                openSelected();
            }
        });
        host.gridOpened(list);
        setPictureVisible(pictureDefault);
        rebuild();
        applyTheme();
    }

    /** Ob neue Ansichten mit Bild öffnen. */
    public static boolean isPictureDefault() { return pictureDefault; }

    public static void setPictureDefault(boolean on) { pictureDefault = on; }

    public String getProfileId() { return profileId; }
    public String getOwner() { return owner; }
    public SchemaProfile getProfile() { return profile; }
    public ResultGrid getList() { return list; }
    public SchemaBuoys getBuoys() { return buoys; }
    public FSplitPane getSplit() { return split; }
    public FButton getRefreshButton() { return refresh; }
    public FButton getOpenButton() { return open; }
    public FButton getGatherButton() { return gather; }
    public FButton getPictureButton() { return pictureButton; }
    public boolean isLoading() { return loading; }
    public boolean isPictureVisible() { return pictureVisible; }

    /** Fehler beim Lesen oder {@code null}. */
    public String getProblem() { return problem; }

    /** Der Satz rechts in der Leiste. */
    public String getInfo() { return info.getText(); }

    // ------------------------------------------------------------------ Lesen

    /** Liest die Tabellen des Schemas neu. */
    public void load() {
        final int gen = ++generation;
        loading = true;
        problem = null;
        setInfo("liest die Statistik von " + owner + " …", false);
        updateButtons();
        runner.query(SchemaSql.tablesSql(owner), 100000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen != generation) {
                    return;
                }
                SchemaProfile p = new SchemaProfile(owner);
                p.read(rows);
                loaded(p, null);
            }

            @Override
            public void failed(OraError error) {
                if (gen == generation) {
                    loaded(new SchemaProfile(owner), error.firstLine());
                }
            }
        });
    }

    private void loaded(SchemaProfile p, String error) {
        String keep = selectedTable() == null ? null : selectedTable().getName();
        loading = false;
        problem = error;
        profile = p;
        rebuild();
        if (keep != null && p.table(keep) != null) {
            selectTable(keep);
        }
        updateButtons();
        if (error != null) {
            setInfo(error, true);
        } else {
            setInfo(summary(), false);
            host.status("Schema-Profil " + owner + ": " + summary());
        }
    }

    /** „12 Tabellen · 9 aktuell · 2 veraltet · 1 ohne Statistik". */
    public String summary() {
        int n = profile.getTables().size();
        if (n == 0) {
            return owner + " hat keine Tabellen";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(n).append(n == 1 ? " Tabelle" : " Tabellen");
        int a = profile.count(SchemaProfile.State.AKTUELL);
        int v = profile.count(SchemaProfile.State.VERALTET);
        int k = profile.count(SchemaProfile.State.KEINE);
        if (a > 0) {
            sb.append(" · ").append(a).append(" aktuell");
        }
        if (v > 0) {
            sb.append(" · ").append(v).append(" veraltet");
        }
        if (k > 0) {
            sb.append(" · ").append(k).append(" ohne Statistik");
        }
        return sb.toString();
    }

    private void setInfo(String text, boolean error) {
        info.setText(text);
        info.setForeground(error ? OraLook.error() : OraLook.muted());
    }

    // ------------------------------------------------------------------ Liste

    private static Cell num(Number v) {
        return v == null ? Cell.NULL : new Cell(v instanceof Double
                ? new BigDecimal((Double) v).setScale(1, RoundingMode.HALF_UP).toPlainString() : String.valueOf(v), Cell.Kind.NUMBER);
    }

    private static Cell text(String s) {
        return s == null ? Cell.NULL : new Cell(s, Cell.Kind.TEXT);
    }

    private void rebuild() {
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (int i = 0; i < COLUMNS.length; i++) {
            boolean n = i >= 1 && i <= 5;
            cols.add(new ResultCursor.Column(COLUMNS[i], n ? "NUMBER" : "VARCHAR2", n ? Types.NUMERIC : Types.VARCHAR));
        }
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (SchemaProfile.Table t : profile.getTables()) {
            rows.add(new Cell[] {
                text(t.getName()),
                num(t.getRows()),
                num(t.getColumns()),
                num(t.getMeanNull()),
                num(t.getMaxNull()),
                t.getState() == SchemaProfile.State.KEINE ? Cell.NULL : num(t.getAllNull()),
                text(t.stateText()),
                text(ProfileView.moment(t.getAnalyzed()))});
        }
        syncing = true;
        try {
            list.showResult(ResultCursor.memory(this, cols, rows));
        } finally {
            syncing = false;
        }
        buoys.show(profile);
        updateButtons();
    }

    /** Die gewählte Tabelle der Liste oder {@code null}. */
    public SchemaProfile.Table selectedTable() {
        int r = list.getSelectedRow();
        List<SchemaProfile.Table> ts = profile.getTables();
        return r >= 0 && r < ts.size() ? ts.get(r) : null;
    }

    /** Alle gewählten Tabellen der Liste. */
    public List<SchemaProfile.Table> selectedTables() {
        List<SchemaProfile.Table> out = new ArrayList<SchemaProfile.Table>();
        List<SchemaProfile.Table> ts = profile.getTables();
        for (int r : list.getSelectedRows()) {
            if (r >= 0 && r < ts.size()) {
                out.add(ts.get(r));
            }
        }
        return out;
    }

    /** Wählt eine Tabelle in Liste und Bild; {@code false}, wenn es sie nicht gibt. */
    public boolean selectTable(String name) {
        int i = profile.getTables().indexOf(profile.table(name));
        if (i < 0) {
            return false;
        }
        list.selectRow(i);
        listSelectionChanged();
        return true;
    }

    private void listSelectionChanged() {
        List<SchemaProfile.Table> sel = selectedTables();
        SchemaProfile.Table t = sel.size() == 1 ? sel.get(0) : null;
        boolean inPicture = buoys.select(t);
        if (t != null && !inPicture && pictureVisible) {
            host.status(t.getName() + " schwimmt nicht im Bild (" + buoys.getLegendInfo() + ")");
        }
        updateButtons();
    }

    // ------------------------------------------------------------------ Aktionen

    /** Öffnet die gewählte Tabelle mit ihrem Profil. */
    public void openSelected() {
        SchemaProfile.Table t = selectedTable();
        if (t == null) {
            host.status("Erst eine Tabelle wählen");
            return;
        }
        host.openTable(profileId, owner, t.getName());
    }

    /**
     * Legt das Skript ins Worksheet: für die gewählten Tabellen, ohne Wahl für
     * alle mit veralteter oder fehlender Statistik. Gibt das Skript zurück oder
     * {@code null}, wenn es nichts zu tun gibt.
     */
    public String gatherScript() {
        List<SchemaProfile.Table> sel = selectedTables();
        String why;
        List<SchemaProfile.Table> target;
        if (!sel.isEmpty()) {
            target = sel;
            why = "gewählt";
        } else {
            target = profile.needingStatistics();
            why = "veraltet oder ohne Statistik";
        }
        String sql = SchemaSql.gatherScript(owner, target, why);
        if (sql == null) {
            host.status("Schema-Profil " + owner + ": Keine Tabelle mit veralteter oder fehlender Statistik");
            return null;
        }
        host.toWorksheet(profileId, "Statistik " + owner, sql);
        return sql;
    }

    /** Blendet das Bojenfeld ein oder aus (die Liste bleibt). */
    public void setPictureVisible(boolean on) {
        pictureVisible = on;
        pictureDefault = on;
        center.removeAll();
        if (on) {
            split.setFirstComponent(buoys);
            split.setSecondComponent(list);
            center.add(split, BorderLayout.CENTER);
            buoys.select(selectedTables().size() == 1 ? selectedTables().get(0) : null);
        } else {
            center.add(list, BorderLayout.CENTER);
        }
        pictureButton.setText(on ? "Bild: an" : "Bild: aus");
        center.revalidate();
        center.repaint();
    }

    private void updateButtons() {
        open.setEnabled(!loading && selectedTables().size() == 1);
        refresh.setEnabled(!loading);
        gather.setEnabled(!loading && !profile.getTables().isEmpty());
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        center.setBackground(OraLook.bg());
        bar.setBackground(OraLook.surface());
        info.setFont(OraLook.font(FFontRole.CAPTION));
        if (problem == null) {
            info.setForeground(OraLook.muted());
        }
        buoys.applyTheme();
    }
}
