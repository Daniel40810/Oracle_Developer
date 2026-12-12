package com.dan.oradev.chart;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcombobox.FComboBox;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.chart.ChartAdvisor.Role;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Die Diagramm-Ansicht im Dock: oben die Art und die Vorgaben (Kategorie,
 * Verdichtung, Zeitraster, Datenbasis), in der Mitte das Diagramm, darunter
 * die Reihenliste und eine Zeile, die sagt, woher die Zahlen kommen.
 */
public final class ChartView extends JPanel {

    /** Was die Ansicht vom Programm braucht. */
    public interface Host {
        /** Runner der aktiven Verbindung oder {@code null}; über ihn verdichtet die Datenbank. */
        SqlRunner runner();

        void status(String text);
    }

    /** Wird gerufen, wenn der Benutzer im Diagramm eine Kategorie anklickt (-1: ins Leere). */
    public interface PickListener {
        void picked(ChartData data, int category);
    }

    private static final long serialVersionUID = 1L;
    private static final String NO_CATEGORY = "(keine Kategorie)";
    static final String EMPTY_TEXT = "Kein Ergebnis hier. Der Knopf „Diagramm“ unter einem Ergebnis legt es in diese Ansicht.";

    private final transient Host host;
    private final PillBar kinds = new PillBar();
    private final FComboBox categoryBox = new FComboBox();
    private final FComboBox aggBox = new FComboBox(ChartAgg.values());
    private final FComboBox bucketBox = new FComboBox(ChartBucket.values());
    private final FComboBox basisBox = new FComboBox(ChartBasis.values());
    private final JPanel header = new JPanel(new BorderLayout());
    private final WrapRow controls = new WrapRow();
    private final JLabel categoryLabel = new JLabel("Kategorie");
    private final JPanel stage = new JPanel(new BorderLayout());
    private final JLabel empty = new JLabel(EMPTY_TEXT, SwingConstants.CENTER);
    private final JPanel footer = new JPanel(new BorderLayout());
    private final JPanel line = new JPanel(new java.awt.GridLayout(2, 1));
    private final SeriesStrip strip = new SeriesStrip();
    private final JLabel title = new JLabel(" ");
    private final JLabel note = new JLabel(" ");
    private final transient Map<ChartKind, ChartFace> faces = new EnumMap<ChartKind, ChartFace>(ChartKind.class);
    private final transient Map<String, List<String[]>> cache = new HashMap<String, List<String[]>>();
    private final List<Integer> categoryColumns = new ArrayList<Integer>();
    private transient ChartFace face;
    private transient ResultCursor cursor;
    private String sourceName = "";
    private transient ChartSpec spec;
    private transient ChartData data;
    private transient Supplier<int[]> selection;
    private transient PickListener pickListener;
    private int generation;
    private boolean loading;
    private boolean updating;
    private int computedRows = -1;
    private int queries;
    private transient java.awt.Color shownPrimary;
    private transient java.awt.Color shownAccent;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();
    private final transient ResultCursor.Listener cursorListener = new ResultCursor.Listener() {
        @Override
        public void rowsAdded(int firstRow, int lastRow) {
            // erst wenn das Nachladen steht, lohnt die neue Rechnung
        }

        @Override
        public void stateChanged() {
            cursorChanged();
        }
    };

    public ChartView(Host host) {
        super(new BorderLayout());
        this.host = host;
        for (ChartKind k : ChartKind.values()) {
            kinds.addPill(k.getLabel());
        }
        kinds.setListener(index -> {
            if (!updating && spec != null) {
                spec.setKind(ChartKind.values()[index]);
                reload();
            }
        });
        controls.add(categoryLabel);
        controls.add(categoryBox);
        controls.add(aggBox);
        controls.add(bucketBox);
        controls.add(basisBox);
        button("Neu lesen", this::reread).setToolTipText("Liest die Zahlen neu, auch die aus der Datenbank");
        button("Vorschlag", this::suggest).setToolTipText("Zurück zu dem Diagramm, das das Programm für dieses Ergebnis vorschlägt");
        controls.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        categoryBox.addActionListener(e -> controlChanged());
        aggBox.addActionListener(e -> controlChanged());
        bucketBox.addActionListener(e -> controlChanged());
        basisBox.addActionListener(e -> controlChanged());
        header.add(kinds, BorderLayout.NORTH);
        header.add(controls, BorderLayout.CENTER);

        stage.add(empty, BorderLayout.CENTER);
        strip.setListener(columns -> {
            if (spec != null) {
                spec.setValues(columns);
                reload();
            }
        });
        title.setBorder(BorderFactory.createEmptyBorder(2, 12, 0, 10));
        note.setBorder(BorderFactory.createEmptyBorder(0, 12, 5, 10));
        line.add(title);
        line.add(note);
        footer.add(strip, BorderLayout.NORTH);
        footer.add(line, BorderLayout.SOUTH);

        add(header, BorderLayout.NORTH);
        add(stage, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        applyTheme();
        syncControls();
    }

    private FButton button(String label, Runnable action) {
        FButton b = new FButton(label);
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(e -> action.run());
        controls.add(b);
        return b;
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
        header.setBackground(OraLook.surface());
        stage.setBackground(OraLook.bg());
        footer.setBackground(OraLook.surface());
        line.setBackground(OraLook.surface());
        categoryLabel.setForeground(OraLook.muted());
        categoryLabel.setFont(OraLook.font(FFontRole.CAPTION));
        empty.setForeground(OraLook.muted());
        empty.setFont(OraLook.font(FFontRole.BODY));
        title.setForeground(OraLook.text());
        title.setFont(OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD));
        note.setForeground(OraLook.muted());
        note.setFont(OraLook.font(FFontRole.CAPTION));
        for (ChartFace f : faces.values()) {
            f.applyTheme();
        }
        boolean recolored = !OraLook.primary().equals(shownPrimary) || !OraLook.accent().equals(shownAccent);
        shownPrimary = OraLook.primary();
        shownAccent = OraLook.accent();
        if (recolored && face != null && data != null) {
            // die Farben der Reihen hängen am Thema: nur bei einem echten Wechsel neu aufbauen
            int selected = face.getSelected();
            face.show(data);
            face.select(selected);
        }
        repaint();
    }

    // ------------------------------------------------------------------ Quelle

    /** Liefert die im Grid der Quelle gewählten Zeilen; gebraucht für „Nur die Auswahl". */
    public void setSelection(Supplier<int[]> selection) {
        this.selection = selection;
    }

    public void setPickListener(PickListener listener) {
        this.pickListener = listener;
    }

    /**
     * Zeigt ein Ergebnis mit dem Diagramm, das der {@link ChartAdvisor} dafür vorschlägt.
     *
     * @param name Name der Quelle („SQL 1", „DEMO.NETWORK_EDGES")
     * @return {@code false}, wenn sich aus dem Ergebnis kein Diagramm machen lässt
     */
    public boolean show(ResultCursor next, String name) {
        ChartSpec suggestion = ChartAdvisor.suggest(next);
        if (suggestion == null) {
            return false;
        }
        take(next, name, suggestion);
        return true;
    }

    /**
     * Ein neues Ergebnis derselben Quelle tritt an die Stelle des gezeigten.
     * Passen seine Spalten zur bisherigen Vorgabe, bleibt sie stehen; sonst gilt der Vorschlag.
     */
    public boolean replace(ResultCursor next, String name) {
        if (next == null || !ChartAdvisor.chartable(next)) {
            clear();
            return false;
        }
        ChartSpec keep = spec != null && cursor != null && sameColumns(cursor, next) ? spec : ChartAdvisor.suggest(next);
        take(next, name, keep);
        return true;
    }

    private static boolean sameColumns(ResultCursor a, ResultCursor b) {
        if (a.getColumns().size() != b.getColumns().size()) {
            return false;
        }
        for (int i = 0; i < a.getColumns().size(); i++) {
            if (!a.getColumns().get(i).getName().equals(b.getColumns().get(i).getName())
                    || a.getColumns().get(i).getSqlType() != b.getColumns().get(i).getSqlType()) {
                return false;
            }
        }
        return true;
    }

    private void take(ResultCursor next, String name, ChartSpec nextSpec) {
        if (cursor != null) {
            cursor.removeListener(cursorListener);
        }
        cursor = next;
        sourceName = name == null ? "" : name;
        spec = nextSpec.copy();
        cache.clear();
        cursor.addListener(cursorListener);
        fillCategories();
        reload();
    }

    /** Leert die Ansicht. */
    public void clear() {
        if (cursor != null) {
            cursor.removeListener(cursorListener);
        }
        generation++;
        cursor = null;
        spec = null;
        data = null;
        loading = false;
        cache.clear();
        sourceName = "";
        stage.removeAll();
        stage.add(empty, BorderLayout.CENTER);
        face = null;
        title.setText(" ");
        note.setText(" ");
        syncControls();
        stage.revalidate();
        stage.repaint();
    }

    private void fillCategories() {
        updating = true;
        try {
            DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
            categoryColumns.clear();
            m.addElement(NO_CATEGORY);
            categoryColumns.add(Integer.valueOf(-1));
            if (cursor != null) {
                for (int c : ChartAdvisor.categories(cursor)) {
                    m.addElement(cursor.getColumns().get(c).getName());
                    categoryColumns.add(Integer.valueOf(c));
                }
            }
            categoryBox.setModel(m);
        } finally {
            updating = false;
        }
    }

    // ------------------------------------------------------------------ Vorgaben

    private void controlChanged() {
        if (updating || spec == null) {
            return;
        }
        int ci = categoryBox.getSelectedIndex();
        spec.setCategory(ci >= 0 && ci < categoryColumns.size() ? categoryColumns.get(ci) : -1);
        spec.setAgg((ChartAgg) aggBox.getSelectedItem());
        spec.setBucket((ChartBucket) bucketBox.getSelectedItem());
        spec.setBasis((ChartBasis) basisBox.getSelectedItem());
        reload();
    }

    /** Bringt die Bedienelemente auf den Stand der Vorgabe, ohne dass sie es zurückmelden. */
    private void syncControls() {
        updating = true;
        try {
            boolean on = spec != null && cursor != null;
            categoryBox.setEnabled(on);
            aggBox.setEnabled(on);
            basisBox.setEnabled(on);
            boolean time = on && spec.getCategory() >= 0
                    && ChartAdvisor.role(cursor.getColumns().get(spec.getCategory())) == Role.DATUM;
            boolean wasVisible = bucketBox.isVisible();
            bucketBox.setVisible(time);
            if (on) {
                kinds.select(spec.getKind().ordinal());
                categoryBox.setSelectedIndex(Math.max(0, categoryColumns.indexOf(Integer.valueOf(spec.getCategory()))));
                aggBox.setSelectedItem(ChartCompute.effectiveAgg(spec));
                bucketBox.setSelectedItem(spec.getBucket());
                basisBox.setSelectedItem(spec.getBasis());
                List<Integer> numbers = ChartAdvisor.numbers(cursor);
                List<String> names = new ArrayList<String>();
                for (int n : numbers) {
                    names.add(cursor.getColumns().get(n).getName());
                }
                strip.setColumns(numbers, names, spec.getValues(), spec.getKind().getMaxSeries(),
                        numbers.isEmpty() ? "Keine Zahlenspalte: Es werden Zeilen gezählt"
                                : "Keine Zahlenspalte gewählt: Es werden Zeilen gezählt");
            } else {
                strip.setColumns(new ArrayList<Integer>(), new ArrayList<String>(), new int[0], 1, "");
            }
            if (wasVisible != time) {
                controls.revalidate();
            }
        } finally {
            updating = false;
        }
    }

    /** Macht die Vorgabe stimmig: nicht mehr Reihen, als die Art zeigt, und keine Spalte doppelt belegt. */
    private void normalize() {
        int[] values = spec.getValues();
        List<Integer> keep = new ArrayList<Integer>();
        for (int v : values) {
            if (v != spec.getCategory() && !keep.contains(Integer.valueOf(v)) && v >= 0 && v < cursor.getColumns().size()
                    && ChartAdvisor.role(cursor.getColumns().get(v)) == Role.ZAHL) {
                keep.add(Integer.valueOf(v));
            }
        }
        while (keep.size() > spec.getKind().getMaxSeries()) {
            keep.remove(keep.size() - 1);
        }
        int[] out = new int[keep.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = keep.get(i);
        }
        spec.setValues(out);
        if (out.length == 0) {
            spec.setAgg(ChartAgg.ANZAHL);
        }
        if (spec.getCategory() >= cursor.getColumns().size()) {
            spec.setCategory(-1);
        }
    }

    /** Setzt eine Vorgabe von außen und rechnet neu. */
    public void setSpec(ChartSpec next) {
        if (cursor == null || next == null) {
            return;
        }
        spec = next.copy();
        reload();
    }

    public ChartSpec getSpec() { return spec == null ? null : spec.copy(); }

    private void suggest() {
        if (cursor != null) {
            ChartSpec s = ChartAdvisor.suggest(cursor);
            if (s != null) {
                spec = s;
                reload();
            }
        }
    }

    private void reread() {
        cache.clear();
        reload();
    }

    /** Rechnet mit der geltenden Vorgabe neu (nach einer anderen Auswahl im Grid, nach „Alle laden"). */
    public void refresh() {
        if (cursor != null && spec != null) {
            reload();
        }
    }

    private void reload() {
        if (cursor == null || spec == null) {
            return;
        }
        normalize();
        syncControls();
        final int gen = ++generation;
        computedRows = cursor.getRowCount();
        SqlRunner runner = host == null ? null : host.runner();
        boolean asks = ChartLoader.needsDatabase(cursor, spec, runner);
        if (asks && !cache.containsKey(ChartSql.wrap(cursor, spec))) {
            queries++;
        }
        final boolean[] waited = new boolean[1];
        loading = ChartLoader.load(cursor, spec.copy(), selection == null ? null : selection.get(), runner, cache, d -> {
            if (gen == generation) {
                loading = false;
                apply(d);
                if (waited[0] && host != null) {
                    host.status(sourceName + " als Diagramm: " + d.getNote());
                }
            }
        });
        waited[0] = loading;
        if (loading) {
            note.setText("Die Datenbank verdichtet …");
        }
    }

    private void cursorChanged() {
        if (cursor == null || data == null || cursor.isLoading() || cursor.getRowCount() == computedRows) {
            return;
        }
        if (loading) {
            // die Antwort der Datenbank steht noch aus; sie hängt die dann geladenen Zeilen selbst an
            return;
        }
        if (data.isFromDatabase() && cursor.hasMore()) {
            // die Zahlen gelten schon für alles; nur die neu geladenen Zeilen finden ihre Kategorie
            computedRows = cursor.getRowCount();
            data.attach(cursor);
            return;
        }
        reload();
    }

    private void apply(ChartData d) {
        ChartKind kind = d.getSpec().getKind();
        String extra = "";
        if (kind == ChartKind.KURVE && d.getCategoryCount() < 2) {
            kind = ChartKind.BALKEN;
            extra = "  ·  für eine Kurve zu wenig Punkte, deshalb Balken";
        } else if (kind == ChartKind.EISBERG && d.getSeriesCount() < 2) {
            extra = "  ·  eine zweite Zahlenspalte käme unter die Wasserlinie";
        }
        data = d;
        ChartFace next = faces.get(kind);
        if (next == null) {
            next = ChartFaces.create(kind);
            final ChartFace made = next;
            next.setPick(category -> picked(made, category));
            faces.put(kind, next);
        }
        if (next != face) {
            stage.removeAll();
            stage.add(next.getComponent(), BorderLayout.CENTER);
            face = next;
            stage.revalidate();
        }
        face.show(d);
        title.setText(d.getTitle() + (sourceName.isEmpty() ? "" : "  ·  " + sourceName));
        note.setText(d.getNote() + extra);
        note.setToolTipText(d.getNote() + extra);
        int[] sel = selection == null ? null : selection.get();
        if (sel != null && sel.length > 0 && d.getSpec().getBasis() != ChartBasis.AUSWAHL) {
            face.select(d.categoryOfRow(sel[0]));
        }
        stage.repaint();
    }

    // ------------------------------------------------------------------ Auswahl

    private void picked(ChartFace from, int category) {
        // bei „Nur die Auswahl" bestimmt das Grid das Diagramm; der umgekehrte Weg würde es sofort wieder umrechnen
        if (from != face || data == null || data.getSpec().getBasis() == ChartBasis.AUSWAHL) {
            return;
        }
        // nach einem echten Klick steht die Auswahl schon; so gilt sie auch, wenn der Anstoß von außen kam
        face.select(category);
        if (pickListener != null) {
            pickListener.picked(data, category);
        }
    }

    /** Hebt die Kategorie hervor, zu der eine Zeile des Grids gehört (-1: keine). */
    public void selectRow(int row) {
        if (face != null && data != null) {
            face.select(row < 0 ? -1 : data.categoryOfRow(row));
        }
    }

    // ------------------------------------------------------------------ Auskunft

    /** Das gezeigte Ergebnis oder {@code null}. */
    public ResultCursor getResult() { return cursor; }
    public String getSourceName() { return sourceName; }
    public ChartData getData() { return data; }
    public ChartFace getFace() { return face; }
    public boolean isLoading() { return loading; }
    public String getTitleText() { return title.getText(); }
    public String getNoteText() { return note.getText(); }
    public PillBar getKinds() { return kinds; }
    public SeriesStrip getStrip() { return strip; }
    public FComboBox getCategoryBox() { return categoryBox; }
    public FComboBox getAggBox() { return aggBox; }
    public FComboBox getBucketBox() { return bucketBox; }
    public FComboBox getBasisBox() { return basisBox; }

    /** So oft hat die Ansicht die Datenbank verdichten lassen (für Prüfungen). */
    public int getQueryCount() { return queries; }

    /** Test-Hook: derselbe Weg wie ein Klick im Diagramm. */
    public void simulatePickForTest(int category) {
        if (face != null) {
            picked(face, category);
        }
    }
}
