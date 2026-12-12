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
    private final FComboBox binsBox = new FComboBox(new Object[] {"Klassen: automatisch", "etwa 10 Klassen",
        "etwa 20 Klassen", "etwa 40 Klassen"});
    private static final int[] BINS = {0, 10, 20, 40};
    private final JPanel header = new JPanel(new BorderLayout());
    private final WrapRow controls = new WrapRow();
    private final JLabel categoryLabel = new JLabel("Kategorie");
    private final JLabel splitLabel = new JLabel("Aufteilen");
    private final SplitLegend legend = new SplitLegend();
    private final FComboBox splitBox = new FComboBox();
    private final List<Integer> splitColumns = new ArrayList<Integer>();
    private static final String NO_SPLIT = "(nicht)";
    private final FComboBox splitBucketBox = new FComboBox(ChartBucket.values());
    private final JLabel facetLabel = new JLabel("Kleine Bilder");
    private final FComboBox facetBox = new FComboBox();
    private final List<Integer> facetColumns = new ArrayList<Integer>();
    private static final String NO_FACET = "(keine)";
    private final FComboBox facetBucketBox = new FComboBox(ChartBucket.values());
    /** Der Benutzer hat die Zeitstufe der aufteilenden Spalte selbst gewählt: kein Vorschlag mehr, bis die Spalte wechselt. */
    private boolean splitBucketChosen;
    /** Dasselbe für die Spalte der kleinen Bilder. */
    private boolean facetBucketChosen;
    private FacetGrid grid;
    private FButton imageButton;
    private FButton suggestButton;
    /** Was die Ansicht an der Vorgabe ändern musste; steht einmal in der Zeile unter dem Diagramm. */
    private String fallback = "";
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
        // elf Arten passen in der schmalen Ansicht nicht in eine Zeile
        kinds.setWrap(true);
        kinds.setListener(index -> {
            if (!updating && spec != null) {
                spec.setKind(ChartKind.values()[index]);
                reload();
            }
        });
        // Beschriftung und Auswahl bleiben beim Umbrechen zusammen
        // jede Zeitstufe steht neben ihrer Spalte
        controls.add(pair(categoryLabel, categoryBox));
        controls.add(bucketBox);
        controls.add(pair(splitLabel, splitBox));
        splitBox.setToolTipText("Eine zweite Spalte teilt die Werte in Reihen auf: je Wert dieser Spalte eine Reihe");
        controls.add(splitBucketBox);
        splitBucketBox.setToolTipText("Zeitstufe der aufteilenden Spalte. Vorgeschlagen ist die feinste, bei der die Reihen noch passen");
        controls.add(pair(facetLabel, facetBox));
        facetBox.setToolTipText("Eine weitere Spalte zerlegt das Diagramm in kleine Bilder: je Wert eines, höchstens neun,"
                + " alle mit demselben Maßstab");
        controls.add(facetBucketBox);
        facetBucketBox.setToolTipText("Zeitstufe der Spalte der kleinen Bilder. Vorgeschlagen ist die feinste, bei der höchstens neun Bilder entstehen");
        controls.add(aggBox);
        controls.add(binsBox);
        controls.add(basisBox);
        imageButton = button("Bild", this::imageMenu);
        imageButton.setToolTipText("Das Diagramm als PNG speichern oder in die Zwischenablage legen");
        button("Neu lesen", this::reread).setToolTipText("Liest die Zahlen neu, auch die aus der Datenbank");
        suggestButton = button("Vorschlag", this::suggest);
        suggestButton.setToolTipText("Zurück zu dem Diagramm, das das Programm für dieses Ergebnis vorschlägt");
        controls.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        categoryBox.addActionListener(e -> controlChanged());
        splitBox.addActionListener(e -> controlChanged());
        facetBox.addActionListener(e -> controlChanged());
        splitBucketBox.addActionListener(e -> {
            if (!updating && spec != null) {
                splitBucketChosen = true;
                spec.setSplitBucket((ChartBucket) splitBucketBox.getSelectedItem());
                reload();
            }
        });
        facetBucketBox.addActionListener(e -> {
            if (!updating && spec != null) {
                facetBucketChosen = true;
                spec.setFacetBucket((ChartBucket) facetBucketBox.getSelectedItem());
                reload();
            }
        });
        aggBox.addActionListener(e -> controlChanged());
        bucketBox.addActionListener(e -> controlChanged());
        basisBox.addActionListener(e -> controlChanged());
        binsBox.addActionListener(e -> controlChanged());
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
        footer.add(legend, BorderLayout.NORTH);
        footer.add(strip, BorderLayout.CENTER);
        footer.add(line, BorderLayout.SOUTH);

        add(header, BorderLayout.NORTH);
        add(stage, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        applyTheme();
        syncControls();
    }

    /** Eine Beschriftung mit ihrer Auswahl als ein Stück der umbrechenden Zeile; verborgen ist das Paar, wenn die Auswahl es ist. */
    private static JPanel pair(final JLabel label, final FComboBox box) {
        final JPanel p = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0)) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isVisible() {
                return box.isVisible();
            }
        };
        p.setOpaque(false);
        p.add(label);
        p.add(box);
        return p;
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
        splitLabel.setForeground(OraLook.muted());
        splitLabel.setFont(OraLook.font(FFontRole.CAPTION));
        facetLabel.setForeground(OraLook.muted());
        facetLabel.setFont(OraLook.font(FFontRole.CAPTION));
        empty.setForeground(OraLook.muted());
        empty.setFont(OraLook.font(FFontRole.BODY));
        title.setForeground(OraLook.text());
        title.setFont(OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD));
        note.setForeground(OraLook.muted());
        note.setFont(OraLook.font(FFontRole.CAPTION));
        for (ChartFace f : faces.values()) {
            f.applyTheme();
        }
        if (grid != null) {
            grid.applyTheme();
        }
        boolean recolored = !OraLook.primary().equals(shownPrimary) || !OraLook.accent().equals(shownAccent);
        shownPrimary = OraLook.primary();
        shownAccent = OraLook.accent();
        if (recolored && face != null && data != null) {
            // die Farben der Reihen hängen am Thema: nur bei einem echten Wechsel neu aufbauen
            int selected = face.getSelected();
            face.show(data);
            face.select(selected);
        } else if (recolored && isGridShown()) {
            grid.reshow();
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
        if (spec == null || nextSpec != spec) {
            // eine neue Vorgabe: Die Zeitstufen schlägt wieder das Programm vor
            splitBucketChosen = false;
            facetBucketChosen = false;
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
            DefaultComboBoxModel<Object> sm = new DefaultComboBoxModel<Object>();
            splitColumns.clear();
            sm.addElement(NO_SPLIT);
            splitColumns.add(Integer.valueOf(-1));
            if (cursor != null) {
                for (int c : ChartAdvisor.categories(cursor)) {
                    sm.addElement(cursor.getColumns().get(c).getName());
                    splitColumns.add(Integer.valueOf(c));
                }
            }
            splitBox.setModel(sm);
            DefaultComboBoxModel<Object> fm = new DefaultComboBoxModel<Object>();
            facetColumns.clear();
            fm.addElement(NO_FACET);
            facetColumns.add(Integer.valueOf(-1));
            if (cursor != null) {
                for (int c : ChartAdvisor.categories(cursor)) {
                    fm.addElement(cursor.getColumns().get(c).getName());
                    facetColumns.add(Integer.valueOf(c));
                }
            }
            facetBox.setModel(fm);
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
        if (splitBox.isVisible()) {
            // nur wo die Auswahl zu sehen ist, gilt sie; sonst bleibt die Vorgabe für später stehen
            int si = splitBox.getSelectedIndex();
            int split = si >= 0 && si < splitColumns.size() ? splitColumns.get(si) : -1;
            if (split >= 0 && split == spec.getCategory()) {
                split = -1;
            }
            if (split >= 0 && spec.getSplit() < 0 && aggBox.getSelectedItem() == ChartAgg.KEINE) {
                // aufteilen kann nur, wer verdichtet
                aggBox.setSelectedItem(ChartAgg.SUMME);
            }
            if (split != spec.getSplit()) {
                splitBucketChosen = false;
            }
            spec.setSplit(split);
        }
        if (facetBox.isVisible()) {
            int fi = facetBox.getSelectedIndex();
            int facet = fi >= 0 && fi < facetColumns.size() ? facetColumns.get(fi) : -1;
            if (facet >= 0 && (facet == spec.getCategory() || facet == spec.getSplit())) {
                facet = -1;
            }
            if (facet >= 0 && spec.getFacet() < 0 && aggBox.getSelectedItem() == ChartAgg.KEINE) {
                // kleine Bilder verdichten wie das ganze Diagramm
                aggBox.setSelectedItem(ChartAgg.SUMME);
            }
            if (facet != spec.getFacet()) {
                facetBucketChosen = false;
            }
            spec.setFacet(facet);
        }
        spec.setAgg((ChartAgg) aggBox.getSelectedItem());
        spec.setBucket((ChartBucket) bucketBox.getSelectedItem());
        spec.setBasis((ChartBasis) basisBox.getSelectedItem());
        spec.setBins(BINS[Math.max(0, binsBox.getSelectedIndex())]);
        reload();
    }

    /** Bringt die Bedienelemente auf den Stand der Vorgabe, ohne dass sie es zurückmelden. */
    private void syncControls() {
        updating = true;
        try {
            boolean on = spec != null && cursor != null;
            categoryBox.setEnabled(on);
            splitBox.setEnabled(on);
            facetBox.setEnabled(on);
            splitBucketBox.setEnabled(on);
            facetBucketBox.setEnabled(on);
            aggBox.setEnabled(on);
            basisBox.setEnabled(on);
            ChartKind kind = on ? spec.getKind() : ChartKind.BALKEN;
            boolean time = on && !kind.isRowLevel() && !kind.isDistribution() && spec.getCategory() >= 0
                    && ChartAdvisor.role(cursor.getColumns().get(spec.getCategory())) == Role.DATUM;
            String shape = shape();
            bucketBox.setVisible(time);
            // ein Streudiagramm verdichtet nicht, ein Histogramm zählt Klassen: Was nicht gilt, steht nicht da
            aggBox.setVisible(!kind.isRowLevel() && !kind.isDistribution());
            binsBox.setVisible(kind.isDistribution());
            boolean categorized = !kind.isDistribution() && kind != ChartKind.RAUM;
            categoryBox.setVisible(categorized);
            categoryLabel.setVisible(categorized);
            categoryLabel.setText(kind.isRowLevel() ? "Gruppe" : "Kategorie");
            splitBox.setVisible(kind.supportsSplit());
            splitLabel.setVisible(kind.supportsSplit());
            splitBucketBox.setVisible(on && kind.supportsSplit() && isDate(spec.getSplit()));
            facetBox.setVisible(kind.supportsFacets());
            facetLabel.setVisible(kind.supportsFacets());
            facetBucketBox.setVisible(on && kind.supportsFacets() && isDate(spec.getFacet()));
            if (on) {
                kinds.select(spec.getKind().ordinal());
                categoryBox.setSelectedIndex(Math.max(0, categoryColumns.indexOf(Integer.valueOf(spec.getCategory()))));
                splitBox.setSelectedIndex(Math.max(0, splitColumns.indexOf(Integer.valueOf(spec.getSplit()))));
                splitBucketBox.setSelectedItem(spec.getSplitBucket());
                facetBox.setSelectedIndex(Math.max(0, facetColumns.indexOf(Integer.valueOf(spec.getFacet()))));
                facetBucketBox.setSelectedItem(spec.getFacetBucket());
                aggBox.setSelectedItem(ChartCompute.effectiveAgg(spec));
                bucketBox.setSelectedItem(spec.getBucket());
                basisBox.setSelectedItem(spec.getBasis());
                int bi = 0;
                for (int i = 0; i < BINS.length; i++) {
                    bi = BINS[i] == spec.getBins() ? i : bi;
                }
                binsBox.setSelectedIndex(bi);
                List<Integer> numbers = ChartAdvisor.numbers(cursor);
                List<String> names = new ArrayList<String>();
                for (int n : numbers) {
                    names.add(cursor.getColumns().get(n).getName());
                }
                boolean splitting = ChartCompute.effectiveSplit(cursor, spec) >= 0;
                strip.setColumns(numbers, names, spec.getValues(), splitting ? 1 : spec.getKind().getMaxSeries(),
                        numbers.isEmpty() ? "Keine Zahlenspalte: Es werden Zeilen gezählt"
                                : "Keine Zahlenspalte gewählt: Es werden Zeilen gezählt");
                strip.setToolTipText(kind == ChartKind.RAUM
                        ? "Die erste gewählte Spalte geht nach rechts, die zweite nach hinten, die dritte nach oben; eine vierte färbt"
                        : kind.isRowLevel() ? "Die erste gewählte Spalte geht nach rechts, die zweite nach oben"
                        : kind == ChartKind.EISBERG ? "Die erste gewählte Spalte liegt über, die zweite unter der Wasserlinie"
                        : splitting ? "Aufgeteilt wird die eine gewählte Zahlenspalte; die Reihen sind die Werte der aufteilenden Spalte"
                        : null);
            } else {
                strip.setColumns(new ArrayList<Integer>(), new ArrayList<String>(), new int[0], 1, "");
            }
            if (!shape.equals(shape())) {
                controls.revalidate();
                controls.repaint();
            }
        } finally {
            updating = false;
        }
    }

    /** Welche Bedienelemente zu sehen sind; ändert es sich, wird die Zeile neu umbrochen. */
    private String shape() {
        return bucketBox.isVisible() + "/" + aggBox.isVisible() + "/" + binsBox.isVisible() + "/" + categoryBox.isVisible()
                + "/" + categoryLabel.getText() + "/" + splitBox.isVisible() + "/" + splitBucketBox.isVisible() + "/"
                + facetBox.isVisible() + "/" + facetBucketBox.isVisible();
    }

    private boolean isDate(int column) {
        return cursor != null && column >= 0 && column < cursor.getColumns().size()
                && ChartAdvisor.role(cursor.getColumns().get(column)) == Role.DATUM;
    }

    /** Macht die Vorgabe stimmig: nicht mehr Reihen, als die Art zeigt, und keine Spalte doppelt belegt. */
    private void normalize() {
        if (spec.getKind() == ChartKind.RAUM) {
            // drei Zahlenspalten braucht der Raum; mit zweien bleibt die Streuung in der Fläche
            int numbers = ChartAdvisor.numbers(cursor).size();
            if (numbers < 3) {
                spec.setKind(numbers >= 1 ? ChartKind.STREUUNG : ChartKind.BALKEN);
                fallback = "für den Raum fehlt eine dritte Zahlenspalte, deshalb " + spec.getKind().getLabel();
            } else {
                spec.setCategory(-1);
            }
        }
        if (spec.getSplit() >= cursor.getColumns().size() || spec.getSplit() == spec.getCategory()) {
            spec.setSplit(-1);
        }
        if (spec.getSplit() >= 0 && spec.getKind().supportsSplit() && spec.getAgg() == ChartAgg.KEINE && spec.getValues().length > 0) {
            // aufteilen kann nur, wer verdichtet
            spec.setAgg(ChartAgg.SUMME);
        }
        int facet = spec.getFacet();
        if (facet >= cursor.getColumns().size() || (facet >= 0 && (facet == spec.getCategory() || facet == spec.getSplit()))) {
            spec.setFacet(-1);
        }
        if (spec.getFacet() >= 0 && spec.getKind().supportsFacets() && spec.getAgg() == ChartAgg.KEINE && spec.getValues().length > 0) {
            spec.setAgg(ChartAgg.SUMME);
        }
        // die Zeitstufen von Reihen und Bildern: die feinste, bei der sie noch passen, solange der Benutzer nicht selbst wählt
        if (!splitBucketChosen && isDate(spec.getSplit())) {
            spec.setSplitBucket(ChartAdvisor.bucketFor(cursor, spec.getSplit(), spec.getKind().getMaxSplit()));
        }
        if (!facetBucketChosen && isDate(spec.getFacet())) {
            spec.setFacetBucket(ChartAdvisor.bucketFor(cursor, spec.getFacet(), ChartKind.MAX_FACETS));
        }
        int[] values = spec.getValues();
        List<Integer> keep = new ArrayList<Integer>();
        for (int v : values) {
            if (v != spec.getCategory() && !keep.contains(Integer.valueOf(v)) && v >= 0 && v < cursor.getColumns().size()
                    && ChartAdvisor.role(cursor.getColumns().get(v)) == Role.ZAHL) {
                keep.add(Integer.valueOf(v));
            }
        }
        int most = ChartCompute.effectiveSplit(cursor, spec) >= 0 ? 1 : spec.getKind().getMaxSeries();
        while (keep.size() > most) {
            keep.remove(keep.size() - 1);
        }
        int[] out = new int[keep.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = keep.get(i);
        }
        // Streuung und Histogramm leben von Zahlenspalten: fehlende nimmt das Programm selbst dazu
        int wanted = spec.getKind().getMinSeries();
        if (out.length < wanted) {
            List<Integer> have = new ArrayList<Integer>();
            for (int v : out) {
                have.add(Integer.valueOf(v));
            }
            List<Integer> numbers = ChartAdvisor.numbers(cursor);
            // erst die Messwerte, dann notfalls auch Schlüssel
            for (int pass = 0; pass < 2 && have.size() < wanted; pass++) {
                for (int n : numbers) {
                    boolean key = ChartAdvisor.keyLike(cursor.getColumns().get(n));
                    if (have.size() < wanted && !have.contains(Integer.valueOf(n)) && n != spec.getCategory() && (pass == 1 || !key)) {
                        have.add(Integer.valueOf(n));
                    }
                }
            }
            out = new int[have.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = have.get(i);
            }
            if (out.length == 0) {
                // gar keine Zahlenspalte: Dann bleibt nur das Zählen als Balken
                spec.setKind(ChartKind.BALKEN);
            }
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
        // eine Vorgabe von außen gilt, wie sie ist, auch in ihren Zeitstufen
        splitBucketChosen = true;
        facetBucketChosen = true;
        spec = next.copy();
        reload();
    }

    public ChartSpec getSpec() { return spec == null ? null : spec.copy(); }

    private void suggest() {
        if (cursor != null) {
            ChartSpec s = ChartAdvisor.suggest(cursor);
            if (s != null) {
                splitBucketChosen = false;
                facetBucketChosen = false;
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
        if (asks && ChartCompute.effectiveFacet(cursor, spec) >= 0) {
            // kleine Bilder fragen zweimal: das ganze Diagramm und die Bilder
            queries += cache.containsKey(ChartSql.wrap(cursor, ChartFacets.base(spec))) ? 0 : 1;
            queries += cache.containsKey(ChartSql.wrapFacets(cursor, spec)) ? 0 : 1;
        } else if (asks && !cache.containsKey(ChartSql.wrap(cursor, spec))) {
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
        } else if (kind == ChartKind.RADAR && d.getCategoryCount() < 3) {
            kind = ChartKind.BALKEN;
            extra = "  ·  ein Radar braucht mindestens drei Kategorien, deshalb Balken";
        } else if (kind == ChartKind.GELAENDE && (d.getSeriesCount() < 2 || d.getCategoryCount() < 2)) {
            kind = ChartKind.BALKEN;
            extra = "  ·  ein Gelände braucht zwei Richtungen: „Aufteilen“ oder mehrere Zahlenspalten; deshalb Balken";
        } else if (kind == ChartKind.EISBERG && d.getSeriesCount() < 2) {
            extra = "  ·  eine zweite Zahlenspalte käme unter die Wasserlinie";
        } else if (kind == ChartKind.STREUUNG && d.getSeriesCount() < 2) {
            extra = "  ·  mit einer zweiten Zahlenspalte stünde sie nach oben, die erste nach rechts";
        }
        if (!fallback.isEmpty()) {
            extra += "  ·  " + fallback;
            fallback = "";
        }
        data = d;
        if (d.hasPanels()) {
            if (grid == null) {
                grid = new FacetGrid();
                grid.setPick(this::pickedPanel);
            }
            if (!isGridShown()) {
                stage.removeAll();
                stage.add(grid, BorderLayout.CENTER);
                stage.revalidate();
            }
            face = null;
            grid.show(kind, d);
            if (kind == ChartKind.KREIS || kind == ChartKind.PRISMA) {
                extra += "  ·  " + kind.getLabel() + " zeigt Anteile je Bild; die Größen vergleichen Balken";
            }
        } else {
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
        }
        // aufgeteilte Reihen stehen nicht in der Reihenliste: Balken, Kurve und Blasen bekommen ihre Legende;
        // in kleinen Bildern steht sie einmal unter allen
        boolean ownLegend = !d.hasPanels() && (kind == ChartKind.RADAR || kind == ChartKind.GELAENDE);
        String[] splitNames = new String[d.isSplit() && !ownLegend ? d.getSeriesCount() : 0];
        for (int i = 0; i < splitNames.length; i++) {
            splitNames[i] = d.getSeriesName(i);
        }
        legend.setItems(d.getSplitName(), splitNames);
        title.setText(d.getTitle() + (sourceName.isEmpty() ? "" : "  ·  " + sourceName));
        note.setText(d.getNote() + extra);
        note.setToolTipText(d.getNote() + extra);
        int[] sel = selection == null ? null : selection.get();
        if (sel != null && sel.length > 0 && d.getSpec().getBasis() != ChartBasis.AUSWAHL) {
            selectRow(sel[0]);
        }
        stage.repaint();
    }

    private boolean isGridShown() {
        return grid != null && grid.getParent() == stage;
    }

    // ------------------------------------------------------------------ Bild

    /**
     * Das Diagramm als Bild: die Zeichenfläche, darunter Reihenliste, Titel
     * und die Zeile zur Herkunft der Zahlen. In doppelter Auflösung, damit es
     * auch vergrößert sauber bleibt. Die Arten beenden dafür ihr Einfahren;
     * nur Prisma und Eisberg malen sich, wie sie gerade stehen.
     *
     * @return {@code null}, solange kein Diagramm gezeigt wird
     */
    public java.awt.image.BufferedImage renderImage() {
        if ((face == null && !isGridShown()) || data == null || stage.getWidth() <= 0 || stage.getHeight() <= 0) {
            return null;
        }
        // das Bild zeigt den fertigen Stand, auch wenn das Diagramm gerade erst einfährt
        if (face != null) {
            face.settle();
        } else {
            grid.settle();
        }
        int scale = 2;
        int w = stage.getWidth();
        int h = stage.getHeight() + footer.getHeight();
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w * scale, h * scale,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.scale(scale, scale);
            g.setColor(OraLook.bg());
            g.fillRect(0, 0, w, h);
            stage.paint(g);
            g.translate(0, stage.getHeight());
            footer.paint(g);
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Schreibt das Diagramm als PNG. */
    public boolean saveImage(java.io.File file) throws java.io.IOException {
        java.awt.image.BufferedImage img = renderImage();
        if (img == null) {
            return false;
        }
        java.io.File target = file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".png") ? file
                : new java.io.File(file.getParentFile(), file.getName() + ".png");
        javax.imageio.ImageIO.write(img, "png", target);
        if (host != null) {
            host.status("Diagramm gespeichert: " + target.getAbsolutePath() + " (" + img.getWidth() + " × " + img.getHeight() + ")");
        }
        return true;
    }

    /** Fragt nach einer Datei und speichert das Diagramm dorthin. */
    public void chooseAndSaveImage() {
        if (data == null) {
            hint("Kein Diagramm da, das sich speichern ließe");
            return;
        }
        String name = (sourceName.isEmpty() ? "diagramm" : sourceName).replaceAll("[^\\p{L}\\p{N}_-]+", "_");
        java.io.File f = com.dan.ffilechooser.FFileChooser.showSaveDialog(javax.swing.SwingUtilities.getWindowAncestor(this),
                "Diagramm als Bild speichern", name + ".png");
        if (f == null) {
            return;
        }
        try {
            saveImage(f);
        } catch (java.io.IOException ex) {
            hint("Das Bild ließ sich nicht schreiben: " + ex.getMessage());
        }
    }

    /** Legt das Diagramm als Bild in die Zwischenablage. */
    public boolean copyImage() {
        final java.awt.image.BufferedImage img = renderImage();
        if (img == null) {
            hint("Kein Diagramm da, das sich kopieren ließe");
            return false;
        }
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.Transferable() {
                @Override
                public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                    return new java.awt.datatransfer.DataFlavor[] {java.awt.datatransfer.DataFlavor.imageFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor) {
                    return java.awt.datatransfer.DataFlavor.imageFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(java.awt.datatransfer.DataFlavor flavor)
                        throws java.awt.datatransfer.UnsupportedFlavorException {
                    if (!isDataFlavorSupported(flavor)) {
                        throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
                    }
                    return img;
                }
            }, null);
        } catch (RuntimeException ex) {
            hint("Die Zwischenablage nimmt das Bild nicht an: " + ex.getMessage());
            return false;
        }
        hint("Diagramm als Bild in der Zwischenablage (" + img.getWidth() + " × " + img.getHeight() + ")");
        return true;
    }

    private void hint(String text) {
        if (host != null) {
            host.status(text);
        }
    }

    private void imageMenu() {
        javax.swing.JPopupMenu menu = OraLook.popup();
        menu.add(OraLook.menuItem("Als PNG speichern …", this::chooseAndSaveImage));
        menu.add(OraLook.menuItem("In die Zwischenablage", this::copyImage));
        menu.show(imageButton, 0, imageButton.getHeight());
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

    /** Ein Klick in eines der kleinen Bilder: Das Grid wählt die Zeilen dieses Bildes und dieser Kategorie. */
    private void pickedPanel(int panel, int category) {
        if (data == null || !data.hasPanels() || panel >= data.getPanels().size()
                || data.getSpec().getBasis() == ChartBasis.AUSWAHL) {
            return;
        }
        grid.selectOnly(panel, category);
        if (pickListener != null) {
            pickListener.picked(data.getPanels().get(panel), category);
        }
    }

    /** Hebt die Kategorie hervor, zu der eine Zeile des Grids gehört (-1: keine); in kleinen Bildern in dem Bild der Zeile. */
    public void selectRow(int row) {
        if (data == null) {
            return;
        }
        if (face != null) {
            face.select(row < 0 ? -1 : data.categoryOfRow(row));
        } else if (isGridShown()) {
            grid.selectRow(row);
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
    public FComboBox getBinsBox() { return binsBox; }
    public FComboBox getSplitBox() { return splitBox; }
    public FComboBox getSplitBucketBox() { return splitBucketBox; }
    public FComboBox getFacetBox() { return facetBox; }
    public FComboBox getFacetBucketBox() { return facetBucketBox; }
    /** Die kleinen Bilder, solange sie zu sehen sind, sonst {@code null}. */
    public FacetGrid getGrid() { return isGridShown() ? grid : null; }
    /** Der Knopf „Vorschlag". */
    public FButton getSuggestButton() { return suggestButton; }
    public SplitLegend getLegend() { return legend; }
    /** Die Beschriftung vor der Kategorie-Auswahl: „Kategorie" oder, in der Streuung, „Gruppe". */
    public String getCategoryLabelText() { return categoryLabel.getText(); }
    /** Die Fläche, auf der das Diagramm steht. */
    public JPanel getStage() { return stage; }

    /** So oft hat die Ansicht die Datenbank verdichten lassen (für Prüfungen). */
    public int getQueryCount() { return queries; }

    /** Test-Hook: derselbe Weg wie ein Klick im Diagramm. */
    public void simulatePickForTest(int category) {
        if (face != null) {
            picked(face, category);
        }
    }

    /** Test-Hook: derselbe Weg wie ein Klick in eines der kleinen Bilder. */
    public void simulatePanelPickForTest(int panel, int category) {
        pickedPanel(panel, category);
    }
}
