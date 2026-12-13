package com.dan.oradev.text.bench;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fcombobox.FComboBox;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.plan.PlanCanvas;
import com.dan.oradev.plan.PlanModel;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.Entities;
import com.dan.oradev.text.EntityView;
import com.dan.oradev.text.TextData;
import com.dan.oradev.text.TextHints;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Die Textsuche-Werkbank (Phase 22): Abfragen gegen einen Text-Index
 * ausprobieren. Oben Index, Abfragefeld und Operator-Leiste, links Beispiele
 * aus {@code CTX_BEISPIEL} und der Verlauf, in der Mitte die Treffer mit
 * Score-Balken und Ausschnitt, unten zum gewählten Treffer Vorschau mit
 * markierten Fundstellen, Wörter des Dokuments, der Erklärbaum der Abfrage
 * und Vorschläge. CATSEARCH, MATCHES und JSON_TEXTCONTAINS bekommen eigene,
 * schlanke Masken. Die Werkbank liest nur.
 */
public final class TextBench extends JPanel {

    /** Was die Werkbank vom Programm braucht. */
    public interface Host {
        void status(String text);

        /** Ein Skript in ein neues Worksheet der Verbindung; ausgeführt wird es nicht. */
        default void toWorksheet(String profileId, String title, String sql) { }

        /** Gemerkter Wert (Verlauf, Erklär-Tabelle). */
        default String setting(String key, String def) { return def; }

        default void putSetting(String key, String value) { }

        /** Das Treffer-Grid ist angelegt (Knöpfe „Diagramm“, „PowerShell“). */
        default void gridOpened(ResultGrid grid) { }

        /** Wie {@link #gridOpened(ResultGrid)}, mit dem Namen der Quelle (Karte: „Textsuche INDEX“). */
        default void gridOpened(ResultGrid grid, java.util.function.Supplier<String> name) {
            gridOpened(grid);
        }

        /** Die Werkbank ist geschlossen: das Treffer-Grid abmelden (Karte, Diagramm). Ihre Ebene bleibt auf der Karte. */
        default void gridClosed(ResultGrid grid) { }
    }

    private static final long serialVersionUID = 1L;

    public static final String P_PREVIEW = "Vorschau";
    public static final String P_TOKENS = "Wörter";
    public static final String P_EXPLAIN = "Erklären";
    public static final String P_SUGGEST = "Vorschläge";
    public static final String P_FACETS = "Facetten";
    public static final String P_RULE = "Regel";
    public static final String P_DOCUMENT = "Dokument";
    /** Phase 28: Entitäten des Dokuments (CTX_ENTITY). */
    public static final String P_ENTITIES = "Entitäten";
    /** Phase 28: das Dokument gegen einen CTXRULE-Index (MATCHES). */
    public static final String P_CATEGORIES = "Kategorien";
    /** Phase 28: Clustering-Ergebnis als Blasen. */
    public static final String P_GROUPS = "Gruppen";
    /** Phase 28: Regeltabelle mit gelerntem Modell (BLOB). */
    public static final String P_MODEL = "Modell";
    public static final String S_EXAMPLES = "Beispiele";
    public static final String S_HISTORY = "Verlauf";
    /** Schlüssel der Einstellung für die Erklär-Tabelle. */
    public static final String KEY_EXPLAIN = "werkbank.erklaertabelle";
    private static final int HISTORY = 30;
    private static final String NO_DISPLAY = "(ohne Anzeigespalte)";
    private static final String FIELD_SEP = "\u001D";
    private static final String ENTRY_SEP = "\u001F";
    private static final int PREVIEW_MAX = 1_000_000;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    private final String profileId;
    private final String schema;
    private final transient SqlRunner runner;
    private final transient Host host;

    // Kopf
    private final FComboBox indexBox = new FComboBox();
    private final FComboBox displayBox = new FComboBox();
    private final FButton searchButton = new FButton("Suchen");
    private final FButton cancelButton = new FButton("Abbrechen");
    private final FButton sqlButton = new FButton("Als SQL ins Worksheet");
    private final JLabel status = new JLabel(" ") {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            // lange Meldungen werden gekürzt (voller Text im Tooltip), damit die Knöpfe nicht umbrechen
            Dimension d = super.getPreferredSize();
            return new Dimension(Math.min(d.width, 280), d.height);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setToolTipText(text == null || text.trim().isEmpty() ? null : text);
        }
    };
    private final JLabel queryLabel = new JLabel("Abfrage");
    private final JTextArea query = new JTextArea(3, 40);
    private final FTextfield condition = new FTextfield();
    private final FTextfield path = new FTextfield("$");
    private final JPanel conditionRow = new JPanel(new BorderLayout(8, 0));
    private final JPanel pathRow = new JPanel(new BorderLayout(8, 0));
    private final JPanel operatorBar = new JPanel(new WrapLayout(FlowLayout.LEFT, 4, 2));
    private final FComboBox withinBox = new FComboBox();
    private final FComboBox thesaurusBox = new FComboBox();
    private final FComboBox sqeBox = new FComboBox();
    private final JLabel syntax = new JLabel(" ");
    private final JLabel hint = new JLabel(" ");
    private final JPanel header = new JPanel(new BorderLayout());
    private final JPanel topRow = new JPanel(new BorderLayout(8, 0));
    private final JPanel fields = new JPanel();

    // Mitte
    private final ResultGrid grid = new ResultGrid();
    private final FButton moreButton;
    private final JPanel detail = new JPanel(new BorderLayout());
    private final JPanel detailTop = new JPanel(new BorderLayout());
    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailBody = new JPanel(detailCards);
    private transient PillBar detailPills = new PillBar();
    private final List<String> detailLabels = new ArrayList<String>();

    // Vorschau
    private final JTextPane preview = new JTextPane();
    private final FButton prevMark = new FButton("◀ Fundstelle");
    private final FButton nextMark = new FButton("Fundstelle ▶");
    private final JLabel markLabel = new JLabel(" ");
    private final JPanel previewBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    private final JPanel previewPanel = new JPanel(new BorderLayout());
    private final List<int[]> marks = new ArrayList<int[]>();
    private int currentMark = -1;

    // Wörter, Erklären, Vorschläge
    private final ResultGrid tokensGrid = new ResultGrid();
    private final PlanCanvas explainCanvas = new PlanCanvas();
    private final FTextfield explainTable = new FTextfield();
    private final FButton explainRun = new FButton("Erklären");
    private final FButton explainCreate = new FButton("Erklär-Tabelle anlegen …");
    private final JLabel explainInfo = new JLabel(" ");
    private final JPanel explainBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    private final JPanel explainPanel = new JPanel(new BorderLayout());
    private final ResultGrid suggestGrid = new ResultGrid();
    private final BenchFacetView facetView = new BenchFacetView();

    // Phase 28: Entitäten, Kategorien, Gruppen, Modell
    private final EntityView entityView;
    private final BenchCategoryView categoryView = new BenchCategoryView();
    private final BenchGroupView groupView = new BenchGroupView();
    private final ResultGrid modelGrid = new ResultGrid();
    private transient List<String> policies = new ArrayList<String>();
    private final transient Map<BenchIndex, BenchData.Meta> ruleMetas = new java.util.HashMap<BenchIndex, BenchData.Meta>();
    /** Die Trefferliste zeigt die Dokumente dieser Gruppe ({@code null}: Ergebnis einer Suche). */
    private transient BenchGroups.Group group;
    private transient BenchGroups.Source groupSource;

    // links
    private final PillBar sidePills = new PillBar();
    private final CardLayout sideCards = new CardLayout();
    private final JPanel sideBody = new JPanel(sideCards);
    private final DefaultListModel<Object> exampleModel = new DefaultListModel<Object>();
    private final JList<Object> exampleList = new JList<Object>(exampleModel);
    private final DefaultListModel<String> historyModel = new DefaultListModel<String>();
    private final JList<String> historyList = new JList<String>(historyModel);
    private final FButton runAllButton = new FButton("Alle durchlaufen");
    private final FButton exampleSqlButton = new FButton("Als SQL");
    private final JLabel sideInfo = new JLabel(" ");
    private final JPanel sideButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    private final JPanel side = new JPanel(new BorderLayout());
    private final FSplitPane mainSplit;
    private final FSplitPane rightSplit;

    // Zustand
    private transient List<BenchIndex> indexes = new ArrayList<BenchIndex>();
    private transient BenchIndex index;
    private transient BenchData.Meta meta;
    private transient BenchQuery lastQuery;
    private transient BenchData.Hits hits;
    private transient ResultCursor hitCursor;
    private transient List<String> snippets = Collections.emptyList();
    private transient List<String> shown = new ArrayList<String>();
    private transient List<BenchExample> examples = new ArrayList<BenchExample>();
    private long hitCount = -1;
    private boolean countExact;
    private int searchGen;
    private int detailGen;
    private int metaGen;
    private int pending;
    private boolean loaded;
    private boolean updating;
    private String pendingOwner;
    private String pendingIndex;
    private String detailKey;
    /** Hinweis zur Markierung (Ersatzabfrage bei INPATH/HASPATH) oder {@code null}. */
    private String markNote;
    private String explainProblem;
    private transient Runnable afterSearch;
    private String lastStatus = "";
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public TextBench(String profileId, String schema, SqlRunner runner, Host host) {
        super(new BorderLayout());
        this.profileId = profileId;
        this.schema = schema;
        this.entityView = new EntityView(runner, null, false);
        this.runner = runner;
        this.host = host;

        // ---------------------------------------------------------- Kopf
        searchButton.setToolTipText("Sucht mit der Abfrage im gewählten Index (Enter im Abfragefeld)");
        searchButton.addActionListener(e -> search());
        for (FButton b : new FButton[] {cancelButton, sqlButton, prevMark, nextMark, explainRun, explainCreate,
            runAllButton, exampleSqlButton}) {
            b.setVariant(FButtonVariant.GHOST);
        }
        cancelButton.setToolTipText("Bricht die laufende Abfrage ab");
        cancelButton.addActionListener(e -> runner.cancel());
        sqlButton.setToolTipText("Legt die Suche als SELECT in ein neues Worksheet; ausgeführt wird nichts");
        sqlButton.addActionListener(e -> toWorksheet());
        indexBox.setToolTipText("Text-Index, in dem gesucht wird");
        indexBox.addActionListener(e -> {
            if (!updating && indexBox.getSelectedItem() instanceof IndexItem) {
                selectIndex(((IndexItem) indexBox.getSelectedItem()).index);
            }
        });
        displayBox.setToolTipText("Spalte, die neben dem Schlüssel in den Treffern steht");
        displayBox.addActionListener(e -> {
            if (!updating) {
                updateShown();
                if (lastQuery != null) {
                    search(lastQuery, null);
                }
            }
        });
        JPanel buttons = new JPanel(new WrapLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(displayBox);
        buttons.add(searchButton);
        buttons.add(cancelButton);
        buttons.add(sqlButton);
        indexBox.setPreferredSize(new Dimension(540, indexBox.getPreferredSize().height));
        topRow.setOpaque(false);
        // Index-Auswahl und Status behalten ihre Höhe, auch wenn die Knöpfe umbrechen
        JPanel indexWrap = new JPanel(new BorderLayout());
        indexWrap.setOpaque(false);
        indexWrap.add(indexBox, BorderLayout.NORTH);
        JPanel statusWrap = new JPanel(new BorderLayout());
        statusWrap.setOpaque(false);
        statusWrap.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        statusWrap.add(status, BorderLayout.NORTH);
        topRow.add(indexWrap, BorderLayout.WEST);
        topRow.add(buttons, BorderLayout.CENTER);
        topRow.add(statusWrap, BorderLayout.EAST);

        query.setLineWrap(true);
        query.setWrapStyleWord(true);
        query.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        query.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (e.isShiftDown()) {
                        query.replaceSelection("\n");
                    } else {
                        search();
                    }
                    e.consume();
                }
            }
        });
        query.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateHint();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateHint();
            }

            @Override
            public void changedUpdate(DocumentEvent e) { }
        });
        condition.setLabelText("Bedingung auf dem Index-Set, z. B. gebiet = 'Elbe' order by ausgabe desc");
        condition.addActionListener(e -> search());
        path.setLabelText("JSON-Pfad");
        path.addActionListener(e -> search());
        conditionRow.setOpaque(false);
        conditionRow.add(condition, BorderLayout.CENTER);
        pathRow.setOpaque(false);
        pathRow.add(path, BorderLayout.CENTER);

        buildOperators();
        fields.setLayout(new javax.swing.BoxLayout(fields, javax.swing.BoxLayout.Y_AXIS));
        fields.setOpaque(false);
        JPanel labelRow = new JPanel(new BorderLayout());
        labelRow.setOpaque(false);
        labelRow.add(queryLabel, BorderLayout.WEST);
        fields.add(align(labelRow));
        fields.add(align(pathRow));
        FScrollPane queryScroll = new FScrollPane(query);
        fields.add(align(queryScroll));
        fields.add(align(conditionRow));
        fields.add(align(operatorBar));
        fields.add(align(syntax));
        fields.add(align(hint));
        header.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 12));
        header.add(topRow, BorderLayout.NORTH);
        header.add(fields, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);

        // ---------------------------------------------------------- Treffer
        moreButton = grid.addFooterButton("Weitere " + BenchData.PAGE + " …", this::more);
        moreButton.setVisible(false);
        moreButton.setToolTipText("Lädt die nächsten Treffer");
        grid.getTable().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadDetail(false);
            }
        });
        host.gridOpened(grid, this::resultName);

        // ---------------------------------------------------------- Vorschau
        preview.setEditable(false);
        preview.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        preview.getCaret().setSelectionVisible(true);
        prevMark.addActionListener(e -> previousMark());
        nextMark.addActionListener(e -> nextMark());
        previewBar.add(prevMark);
        previewBar.add(nextMark);
        previewBar.add(markLabel);
        previewPanel.add(previewBar, BorderLayout.NORTH);
        previewPanel.add(new FScrollPane(preview), BorderLayout.CENTER);

        // ---------------------------------------------------------- Erklären
        explainCanvas.setEmptyText("Noch kein Erklärbaum: Pille „Erklären“ wählen oder den Knopf drücken.");
        explainCanvas.setFacts(n -> "Position " + (n.getObjectOwner().isEmpty() ? "–" : n.getObjectOwner())
                + (n.getRows() >= 0 ? "  ·  Kardinalität " + PlanModel.count(n.getRows()) : ""));
        explainTable.setText(host.setting(KEY_EXPLAIN, BenchSql.EXPLAIN_TABLE));
        explainTable.setLabelText("Erklär-Tabelle");
        explainTable.setColumns(16);
        explainTable.addActionListener(e -> explain());
        explainRun.setToolTipText("Zerlegt die Abfrage mit CTX_QUERY.EXPLAIN; die Zeilen in der Erklär-Tabelle werden sofort wieder gelöscht");
        explainRun.addActionListener(e -> explain());
        explainCreate.setToolTipText("Skript zum Anlegen der Erklär-Tabelle ins Worksheet; ausgeführt wird nichts");
        explainCreate.addActionListener(e -> host.toWorksheet(profileId, "Erklär-Tabelle " + explainTableName(),
                BenchSql.explainTableScript(explainTableName())));
        explainCreate.setVisible(false);
        explainBar.add(explainTable);
        explainBar.add(explainRun);
        explainBar.add(explainCreate);
        explainBar.add(explainInfo);
        explainPanel.add(explainBar, BorderLayout.NORTH);
        explainPanel.add(new FScrollPane(explainCanvas), BorderLayout.CENTER);

        // ---------------------------------------------------------- Vorschläge
        suggestGrid.getTable().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int r = suggestGrid.getTable().rowAtPoint(e.getPoint());
                    takeSuggestion(r < 0 ? -1 : suggestGrid.getTable().convertRowIndexToModel(r));
                }
            }
        });

        detailBody.add(previewPanel, P_PREVIEW);
        detailBody.add(tokensGrid, P_TOKENS);
        detailBody.add(explainPanel, P_EXPLAIN);
        detailBody.add(suggestGrid, P_SUGGEST);
        facetView.setListener(this::facetClicked);
        detailBody.add(facetView, P_FACETS);
        detailBody.add(entityView, P_ENTITIES);
        detailBody.add(categoryView, P_CATEGORIES);
        detailBody.add(groupView, P_GROUPS);
        detailBody.add(modelGrid, P_MODEL);
        categoryView.setListener(() -> loadDetail(true));
        groupView.setListener(this::showGroup);
        groupView.setSourceListener(src -> loadDetail(true));
        entityView.setListener(() -> {
            if (P_ENTITIES.equals(currentDetail())) {
                status(entityView.getNote(), entityView.isNoteError());
            }
        });
        detailTop.add(detailPills, BorderLayout.CENTER);
        detail.add(detailTop, BorderLayout.NORTH);
        detail.add(detailBody, BorderLayout.CENTER);

        // ---------------------------------------------------------- links
        sidePills.addPill(S_EXAMPLES);
        sidePills.addPill(S_HISTORY);
        sidePills.setListener(i -> {
            sideCards.show(sideBody, i == 0 ? S_EXAMPLES : S_HISTORY);
            sideButtons.setVisible(i == 0);
        });
        exampleList.setCellRenderer(new ExampleRenderer());
        exampleList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        ToolTipManager.sharedInstance().registerComponent(exampleList);
        exampleList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int i = exampleList.locationToIndex(e.getPoint());
                if (i < 0 || !(exampleModel.get(i) instanceof BenchExample)) {
                    return;
                }
                BenchExample ex = (BenchExample) exampleModel.get(i);
                if (e.getClickCount() == 2) {
                    exampleToWorksheet(ex);
                } else if (e.getClickCount() == 1) {
                    runExample(ex);
                }
            }
        });
        exampleList.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                Object v = exampleList.getSelectedValue();
                if (e.getKeyCode() == KeyEvent.VK_ENTER && v instanceof BenchExample) {
                    runExample((BenchExample) v);
                    e.consume();
                }
            }
        });
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyList.setCellRenderer(new HistoryRenderer());
        historyList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int i = historyList.locationToIndex(e.getPoint());
                if (i >= 0) {
                    useHistory(i);
                }
            }
        });
        runAllButton.setToolTipText("Lässt alle Beispiele mit reiner Textbedingung laufen und vergleicht die Trefferzahl");
        runAllButton.addActionListener(e -> runAllExamples());
        exampleSqlButton.setToolTipText("Das gewählte Beispiel als SQL ins Worksheet (auch Doppelklick)");
        exampleSqlButton.addActionListener(e -> {
            Object v = exampleList.getSelectedValue();
            if (v instanceof BenchExample) {
                exampleToWorksheet((BenchExample) v);
            }
        });
        sideButtons.add(runAllButton);
        sideButtons.add(exampleSqlButton);
        JPanel sideTop = new JPanel(new BorderLayout());
        sideTop.setOpaque(false);
        sideTop.add(sidePills, BorderLayout.NORTH);
        sideBody.add(new FScrollPane(exampleList), S_EXAMPLES);
        sideBody.add(new FScrollPane(historyList), S_HISTORY);
        JPanel sideBottom = new JPanel(new BorderLayout());
        sideBottom.setOpaque(false);
        sideBottom.add(sideButtons, BorderLayout.NORTH);
        sideBottom.add(sideInfo, BorderLayout.SOUTH);
        sideInfo.setBorder(BorderFactory.createEmptyBorder(2, 10, 4, 6));
        side.add(sideTop, BorderLayout.NORTH);
        side.add(sideBody, BorderLayout.CENTER);
        side.add(sideBottom, BorderLayout.SOUTH);

        rightSplit = FSplitPane.verticalSplit(grid, detail);
        rightSplit.setDividerPosition(0.42);
        mainSplit = FSplitPane.horizontalSplit(side, rightSplit);
        mainSplit.setDividerPosition(0.22);
        add(mainSplit, BorderLayout.CENTER);

        applyKind(BenchIndex.Kind.TEXT);
        updateButtons();
        applyTheme();
    }

    private static JComponent align(JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    // ------------------------------------------------------------------ Zugriff (Programm, Tests)

    public String getProfileId() { return profileId; }
    public String getSchema() { return schema; }
    public List<BenchIndex> getIndexes() { return Collections.unmodifiableList(indexes); }
    public BenchIndex getIndex() { return index; }
    public BenchData.Meta getMeta() { return meta; }
    public JTextArea getQueryField() { return query; }
    public FTextfield getConditionField() { return condition; }
    public FTextfield getPathField() { return path; }
    public ResultGrid getGrid() { return grid; }
    public ResultGrid getTokensGrid() { return tokensGrid; }
    public ResultGrid getSuggestGrid() { return suggestGrid; }
    public PlanCanvas getExplainCanvas() { return explainCanvas; }
    public FTextfield getExplainTableField() { return explainTable; }
    public FButton getExplainCreateButton() { return explainCreate; }
    public String getExplainInfo() { return explainInfo.getText(); }

    /** Zeile über der Vorschau: Fundstelle und ggf. Hinweis zur Ersatzabfrage. */
    public String getMarkInfo() { return markLabel.getText(); }
    public JTextPane getPreview() { return preview; }
    public PillBar getDetailPills() { return detailPills; }
    public PillBar getSidePills() { return sidePills; }
    public List<BenchExample> getExamples() { return Collections.unmodifiableList(examples); }
    public JList<Object> getExampleList() { return exampleList; }
    public FButton getMoreButton() { return moreButton; }
    public FComboBox getDisplayBox() { return displayBox; }
    public FComboBox getWithinBox() { return withinBox; }
    public FComboBox getThesaurusBox() { return thesaurusBox; }
    public FComboBox getSqeBox() { return sqeBox; }
    public JPanel getOperatorBar() { return operatorBar; }
    public String getStatusText() { return lastStatus; }
    public String getHint() { return hint.getText().trim(); }
    public String getSideInfo() { return sideInfo.getText().trim(); }
    /** Zahl der Treffer (gezählt oder COUNT_HITS), -1 vor der ersten Suche. */
    public long getHitCount() { return hitCount; }
    public BenchData.Hits getHits() { return hits; }
    public List<String> getShown() { return Collections.unmodifiableList(shown); }
    public List<String> getHistory() {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < historyModel.size(); i++) {
            out.add(historyModel.get(i));
        }
        return out;
    }
    /** Ob noch etwas lädt. */
    public boolean isBusy() { return pending > 0; }
    public boolean isLoaded() { return loaded; }
    /** Text der Vorschau ohne Markierungen. */
    public String getPreviewText() { return preview.getText(); }
    public int getMarkCount() { return marks.size(); }
    public int getCurrentMark() { return currentMark; }
    /** Die markierten Stellen der Vorschau als Text. */
    public List<String> getMarkedWords() {
        List<String> out = new ArrayList<String>();
        String t = preview.getText();
        for (int[] m : marks) {
            if (m[1] <= t.length()) {
                out.add(t.substring(m[0], m[1]));
            }
        }
        return out;
    }
    /** Beschriftungen der Pillen unten. */
    public List<String> getDetailLabels() { return Collections.unmodifiableList(detailLabels); }

    /** Wählt eine Pille unten über ihren Namen. */
    public boolean selectDetail(String label) {
        int i = detailLabels.indexOf(label);
        if (i < 0) {
            return false;
        }
        detailPills.select(i);
        return true;
    }

    // ------------------------------------------------------------------ Laden

    private interface Load<T> {
        T load(java.sql.Connection con, SqlRunner.Watch watch) throws Exception;
    }

    private interface Done<T> {
        void done(T value);
    }

    /** Arbeit auf dem Ausführungs-Thread; {@code failed} bekommt die erste Zeile des Fehlers. */
    private <T> void work(Load<T> load, Done<T> done, Done<String> failed) {
        pending++;
        updateButtons();
        runner.work(load::load, false, new SqlRunner.WorkCallback<T>() {
            @Override
            public void done(T value) {
                pending--;
                updateButtons();
                done.done(value);
            }

            @Override
            public void failed(OraError error) {
                pending--;
                updateButtons();
                failed.done(BenchData.brief(error.getMessage()));
            }
        });
    }

    /** Liest die Text-Indizes des Schemas und die Beispiele. */
    public void load() {
        status("lädt …", false);
        work((con, w) -> {
            Object[] r = new Object[3];
            r[0] = BenchData.indexes(con, w, schema);
            try {
                r[1] = BenchData.examples(con, w);
            } catch (java.sql.SQLException ex) {
                r[1] = new ArrayList<BenchExample>();
            }
            r[2] = Entities.policies(con, w);
            return r;
        }, r -> {
            @SuppressWarnings("unchecked")
            List<BenchIndex> list = (List<BenchIndex>) r[0];
            @SuppressWarnings("unchecked")
            List<BenchExample> ex = (List<BenchExample>) r[1];
            @SuppressWarnings("unchecked")
            List<String> pol = (List<String>) r[2];
            indexes = new ArrayList<BenchIndex>(list);
            examples = new ArrayList<BenchExample>(ex);
            policies = new ArrayList<String>(pol);
            entityView.setPolicies(policies);
            loaded = true;
            fillExamples();
            fillIndexBox();
            if (pendingIndex != null) {
                String o = pendingOwner;
                String n = pendingIndex;
                pendingOwner = null;
                pendingIndex = null;
                open(o, n);
            } else if (!indexes.isEmpty()) {
                selectIndex(indexes.get(0));
            } else {
                status("Keine Text-Indizes im Schema " + schema + ". Einen fremden Index über den Baum öffnen.", false);
            }
        }, msg -> status("Text-Indizes nicht lesbar: " + msg, true));
    }

    private void fillIndexBox() {
        updating = true;
        try {
            indexBox.removeAllItems();
            for (BenchIndex ix : indexes) {
                indexBox.addItem(new IndexItem(ix, schema));
            }
            if (index != null) {
                selectInBox(index);
            }
        } finally {
            updating = false;
        }
    }

    private void selectInBox(BenchIndex ix) {
        for (int i = 0; i < indexBox.getItemCount(); i++) {
            Object o = indexBox.getItemAt(i);
            if (o instanceof IndexItem && ((IndexItem) o).index.equals(ix)) {
                indexBox.setSelectedIndex(i);
            }
        }
    }

    /** Öffnet einen Index (auch eines fremden Schemas) in der Werkbank. */
    public void open(String owner, String name) {
        if (!loaded) {
            pendingOwner = owner;
            pendingIndex = name;
            return;
        }
        for (BenchIndex ix : indexes) {
            if (ix.getOwner().equalsIgnoreCase(owner) && ix.getName().equalsIgnoreCase(name)) {
                selectIndex(ix);
                return;
            }
        }
        work((con, w) -> BenchData.index(con, w, owner, name), ix -> {
            if (ix == null) {
                status("Text-Index " + owner + "." + name + " nicht gefunden", true);
                return;
            }
            indexes.add(ix);
            fillIndexBox();
            selectIndex(ix);
        }, msg -> status(owner + "." + name + ": " + msg, true));
    }

    /** Wechselt den Index: Maske, Anzeigespalten, Operatoren, Verlauf. */
    public void selectIndex(BenchIndex ix) {
        if (ix == null) {
            return;
        }
        boolean changed = index == null || !index.equals(ix);
        index = ix;
        updating = true;
        try {
            selectInBox(ix);
        } finally {
            updating = false;
        }
        if (!changed && meta != null) {
            return;
        }
        meta = null;
        clearResults();
        applyKind(ix.getKind());
        fillHistory();
        final int gen = ++metaGen;
        final boolean own = ix.getOwner().equalsIgnoreCase(schema);
        final String table = explainTableName();
        status(ix.qualified() + ": lädt …", false);
        work((con, w) -> BenchData.meta(con, w, ix, own, table), m -> {
            if (gen != metaGen) {
                return;
            }
            meta = m;
            explainProblem = m.getExplainProblem();
            groupView.setSources(m.getClusterings());
            if (m.getClusterings().isEmpty()) {
                groupView.empty("Kein Clustering-Ergebnis zu dieser Tabelle", false);
            }
            fillMeta();
            setDetailLabels(detailLabelsFor(ix.getKind()));
            status(ix.qualified() + " · " + ix.typeLabel() + " · " + ix.getTable() + "." + ix.getColumn(), false);
            loadDetail(true);
        }, msg -> {
            if (gen == metaGen) {
                status(ix.qualified() + ": " + msg, true);
            }
        });
    }

    /** Wählt einen Index über seinen Namen (im Schema der Werkbank oder als BESITZER.NAME). */
    public boolean selectIndex(String name) {
        for (BenchIndex ix : indexes) {
            if (ix.getName().equalsIgnoreCase(name) || ix.qualified().equalsIgnoreCase(name)) {
                selectIndex(ix);
                return true;
            }
        }
        return false;
    }

    private void fillMeta() {
        updating = true;
        try {
            displayBox.removeAllItems();
            displayBox.addItem(NO_DISPLAY);
            for (String c : meta.getDisplayCandidates()) {
                displayBox.addItem(c);
            }
            displayBox.setSelectedItem(meta.getDisplay() == null ? NO_DISPLAY : meta.getDisplay());
            withinBox.removeAllItems();
            withinBox.addItem("WITHIN …");
            for (String s : meta.getSections()) {
                withinBox.addItem(s);
            }
            withinBox.setEnabled(!meta.getSections().isEmpty());
            thesaurusBox.removeAllItems();
            thesaurusBox.addItem("Thesaurus …");
            for (String t : meta.getThesauri()) {
                for (String f : new String[] {"SYN", "BT", "NT", "RT"}) {
                    thesaurusBox.addItem(f + " · " + t);
                }
            }
            thesaurusBox.setEnabled(!meta.getThesauri().isEmpty());
            sqeBox.removeAllItems();
            sqeBox.addItem("SQE …");
            for (String s : meta.getSqes()) {
                sqeBox.addItem(s);
            }
            sqeBox.setEnabled(!meta.getSqes().isEmpty());
        } finally {
            updating = false;
        }
        updateShown();
    }

    private void updateShown() {
        shown = new ArrayList<String>();
        if (meta != null) {
            shown.addAll(meta.getKeys());
            Object d = displayBox.getSelectedItem();
            if (d instanceof String && !NO_DISPLAY.equals(d) && !shown.contains(d)) {
                shown.add((String) d);
            }
        }
    }

    /** Wählt die Anzeigespalte über ihren Namen; {@code null}: keine. */
    public void setDisplay(String column) {
        displayBox.setSelectedItem(column == null ? NO_DISPLAY : column);
    }

    // ------------------------------------------------------------------ Masken

    private void applyKind(BenchIndex.Kind kind) {
        operatorBar.setVisible(kind == BenchIndex.Kind.TEXT);
        conditionRow.setVisible(kind == BenchIndex.Kind.CATALOG);
        pathRow.setVisible(kind == BenchIndex.Kind.JSON);
        syntax.setVisible(kind != BenchIndex.Kind.TEXT);
        switch (kind) {
            case CATALOG:
                queryLabel.setText("Abfrage für CATSEARCH");
                query.setRows(2);
                syntax.setText("CATSEARCH: Wörter nebeneinander = UND, | = ODER, - = OHNE, \"…\" = Phrase, * am Ende = Wortanfang;"
                        + " Bedingung nur auf Spalten des Index-Sets. Ohne Score.");
                break;
            case RULE:
                queryLabel.setText("Text, gegen den die gespeicherten Regeln laufen (MATCHES)");
                query.setRows(5);
                syntax.setText("CTXRULE: Jede Zeile der Tabelle ist eine Abfrage; die Werkbank zeigt die Regeln, die zum Text passen.");
                break;
            case JSON:
                queryLabel.setText("Suche für JSON_TEXTCONTAINS");
                query.setRows(2);
                syntax.setText("JSON_TEXTCONTAINS: Volltext unter dem Pfad ($ = das ganze Dokument). Ohne Score.");
                break;
            default:
                queryLabel.setText("Abfrage für CONTAINS (Enter sucht, Umschalt+Enter neue Zeile)");
                query.setRows(2);
                break;
        }
        setDetailLabels(detailLabelsFor(kind));
        updateHint();
        header.revalidate();
        header.repaint();
    }

    /** Die Pillen unten je Art des Index; Facetten erst, wenn der Rahmen SDATA-Abschnitte kennt. */
    private List<String> detailLabelsFor(BenchIndex.Kind kind) {
        List<String> labels = new ArrayList<String>();
        switch (kind) {
            case TEXT:
                labels.add(P_PREVIEW);
                if (meta != null && !meta.getSdata().isEmpty()) {
                    labels.add(P_FACETS);
                }
                labels.add(P_TOKENS);
                labels.add(P_EXPLAIN);
                labels.add(P_SUGGEST);
                if (!policies.isEmpty()) {
                    labels.add(P_ENTITIES);
                }
                if (!ruleIndexes().isEmpty()) {
                    labels.add(P_CATEGORIES);
                }
                if (meta != null && !meta.getClusterings().isEmpty()) {
                    labels.add(P_GROUPS);
                }
                break;
            case CATALOG:
                labels.add(P_PREVIEW);
                labels.add(P_SUGGEST);
                break;
            case RULE:
                labels.add(isModel() ? P_MODEL : P_RULE);
                break;
            default:
                labels.add(P_DOCUMENT);
                break;
        }
        return labels;
    }

    /** Baut die Pillen unten neu, wenn sich die Liste ändert; die gewählte Pille bleibt, wenn es sie noch gibt. */
    private void setDetailLabels(List<String> labels) {
        if (labels.equals(detailLabels)) {
            return;
        }
        String was = detailLabels.isEmpty() ? null : currentDetail();
        detailLabels.clear();
        detailLabels.addAll(labels);
        detailTop.remove(detailPills);
        detailPills = new PillBar();
        for (String l : labels) {
            detailPills.addPill(l);
        }
        int keep = was == null ? -1 : labels.indexOf(was);
        if (keep > 0) {
            detailPills.select(keep);
        }
        detailPills.setListener(i -> {
            detailCards.show(detailBody, cardFor(detailLabels.get(i)));
            loadDetail(false);
        });
        detailTop.add(detailPills, BorderLayout.CENTER);
        detailCards.show(detailBody, cardFor(labels.get(Math.max(0, keep))));
        detailTop.revalidate();
        detailTop.repaint();
    }

    private static String cardFor(String label) {
        return P_RULE.equals(label) || P_DOCUMENT.equals(label) ? P_PREVIEW : label;
    }

    /** Ob der gewählte Regel-Index ein gelerntes Modell (BLOB, CTX_CLS.TRAIN mit SVM) über seiner Spalte hat. */
    private boolean isModel() {
        if (meta == null || index == null || index.getKind() != BenchIndex.Kind.RULE) {
            return false;
        }
        BenchData.Column c = meta.column(index.getColumn());
        return c != null && c.getType().equals("BLOB");
    }

    /** Die Regel-Indizes (CTXRULE), die die Werkbank kennt. */
    private List<BenchIndex> ruleIndexes() {
        List<BenchIndex> out = new ArrayList<BenchIndex>();
        for (BenchIndex ix : indexes) {
            if (ix.getKind() == BenchIndex.Kind.RULE) {
                out.add(ix);
            }
        }
        return out;
    }

    /** Die gewählte Pille unten (für Tests). */
    public String getCurrentDetail() {
        return currentDetail();
    }

    private String currentDetail() {
        int i = detailPills.getSelected();
        return i >= 0 && i < detailLabels.size() ? detailLabels.get(i) : P_PREVIEW;
    }

    // ------------------------------------------------------------------ Operator-Leiste

    private FButton op(String label, String tip, Runnable action) {
        FButton b = new FButton(label);
        b.setVariant(FButtonVariant.GHOST);
        b.setPadX(Math.min(b.getPadX(), 10));
        b.setToolTipText(tip);
        b.addActionListener(e -> {
            action.run();
            query.requestFocusInWindow();
        });
        operatorBar.add(b);
        return b;
    }

    private void apply(QueryOps.Edit e) {
        query.setText(e.getText());
        query.setCaretPosition(e.getCaret());
    }

    private void buildOperators() {
        op("UND", "AND (&): beide Wörter", () -> applyOperator("AND"));
        op("ODER", "OR (|): eines der Wörter", () -> applyOperator("OR"));
        op("OHNE", "NOT (~): das erste ohne das zweite", () -> applyOperator("NOT"));
        op("ACCUM", "ACCUM (,): je mehr Wörter, desto mehr Punkte", () -> applyOperator("ACCUM"));
        op("NEAR", "NEAR((a, b), 5): Wörter nahe beieinander; die Auswahl wird zur Wortliste", () -> applyOperator("NEAR"));
        op("FUZZY", "FUZZY(wort): ähnlich geschrieben", () -> applyOperator("FUZZY"));
        op("$ Stamm", "$wort: alle Formen des Worts", () -> applyOperator("$"));
        op("! Klang", "!wort: gleich klingend (Soundex)", () -> applyOperator("!"));
        op("% Anfang", "wort%: Wörter, die so anfangen", () -> applyOperator("%"));
        op("{ } wörtlich", "{wort}: wörtlich, z. B. mit Bindestrich", () -> applyOperator("{}"));
        for (FComboBox box : new FComboBox[] {withinBox, thesaurusBox, sqeBox}) {
            box.addActionListener(e -> {
                if (updating || box.getSelectedIndex() <= 0) {
                    return;
                }
                String item = String.valueOf(box.getSelectedItem());
                if (box == withinBox) {
                    apply(QueryOps.within(query.getText(), query.getSelectionStart(), query.getSelectionEnd(), item));
                } else if (box == thesaurusBox) {
                    String[] p = item.split(" · ", 2);
                    apply(QueryOps.thesaurus(query.getText(), query.getSelectionStart(), query.getSelectionEnd(), p[0], p[1]));
                } else {
                    apply(QueryOps.insert(query.getText(), query.getSelectionStart(), query.getSelectionEnd(), "SQE(" + item + ")"));
                }
                updating = true;
                try {
                    box.setSelectedIndex(0);
                } finally {
                    updating = false;
                }
                query.requestFocusInWindow();
            });
            operatorBar.add(box);
        }
        withinBox.addItem("WITHIN …");
        withinBox.setToolTipText("wort WITHIN abschnitt: nur in diesem Abschnitt des Dokuments");
        thesaurusBox.addItem("Thesaurus …");
        thesaurusBox.setToolTipText("SYN (Synonym), BT (Oberbegriff), NT (Unterbegriff), RT (verwandt) aus einem Thesaurus");
        sqeBox.addItem("SQE …");
        sqeBox.setToolTipText("SQE(name): eine gespeicherte Abfrage einsetzen");
        // schmal genug, dass die Leiste auf üblichen Breiten in eine Zeile passt
        int h = withinBox.getPreferredSize().height;
        withinBox.setPreferredSize(new Dimension(175, h));
        thesaurusBox.setPreferredSize(new Dimension(200, h));
        sqeBox.setPreferredSize(new Dimension(140, h));
    }

    /** Wendet einen Operator der Leiste auf das Abfragefeld an (auch für Tests). */
    public void applyOperator(String op) {
        String t = query.getText();
        int s = query.getSelectionStart();
        int e = query.getSelectionEnd();
        switch (op) {
            case "AND":
            case "OR":
            case "NOT":
            case "ACCUM":
                apply(QueryOps.operator(t, s, e, op));
                break;
            case "NEAR":
                apply(QueryOps.near(t, s, e));
                break;
            case "FUZZY":
                apply(QueryOps.wrap(t, s, e, "FUZZY(", ")"));
                break;
            case "$":
            case "!":
                apply(QueryOps.wrap(t, s, e, op, ""));
                break;
            case "%":
                apply(QueryOps.wrap(t, s, e, "", "%"));
                break;
            case "{}":
                apply(QueryOps.wrap(t, s, e, "{", "}"));
                break;
            default:
                throw new IllegalArgumentException(op);
        }
    }

    private void updateHint() {
        String h = index == null || index.getKind() == BenchIndex.Kind.TEXT ? TextHints.checkQuery(query.getText()) : null;
        hint.setText(h == null ? " " : "Hinweis: " + h);
        hint.setVisible(h != null);
    }

    // ------------------------------------------------------------------ Suche

    /** Die Suche, wie sie in den Feldern steht. */
    public BenchQuery currentQuery() {
        return new BenchQuery(query.getText().trim(), condition.getText(), path.getText());
    }

    /** Sucht mit dem Inhalt der Felder. */
    public void search() {
        search(currentQuery(), null);
    }

    private void search(BenchQuery q, Runnable done) {
        if (index == null) {
            status("Erst einen Text-Index wählen", true);
            return;
        }
        if (q.isEmpty()) {
            status("Die Abfrage ist leer", true);
            return;
        }
        if (meta == null) {
            status("Der Index lädt noch – gleich noch einmal suchen", true);
            return;
        }
        final BenchIndex ix = index;
        final List<String> cols = new ArrayList<String>(shown);
        final BenchData.Meta m = meta;
        final int gen = ++searchGen;
        lastQuery = q;
        group = null;
        groupSource = null;
        afterSearch = done;
        hits = null;
        snippets = Collections.emptyList();
        hitCount = -1;
        moreButton.setVisible(false);
        detailKey = null;
        status("sucht …", false);
        work((con, w) -> BenchData.search(con, w, ix, q, cols, m, 0, BenchData.PAGE), h -> {
            if (gen != searchGen) {
                return;
            }
            hits = h;
            countExact = !h.hasMore();
            hitCount = h.hasMore() ? -1 : h.size();
            showHits(true);
            remember(ix, q);
            statusAfterSearch();
            if (h.size() > 0) {
                updating = true;
                try {
                    grid.selectRow(0);
                } finally {
                    updating = false;
                }
            }
            if (ix.getKind() == BenchIndex.Kind.TEXT && h.size() > 0) {
                loadSnippets(gen, ix, q, new ArrayList<String>(h.getRowids()));
            }
            if (h.hasMore()) {
                work((con, w) -> BenchData.count(con, w, ix, q), n -> {
                    if (gen == searchGen) {
                        hitCount = n;
                        statusAfterSearch();
                    }
                }, msg -> { });
            }
            if (h.size() == 0) {
                noHits(gen, ix, q);
            } else {
                loadDetail(true);
            }
            Runnable after = afterSearch;
            afterSearch = null;
            if (after != null) {
                after.run();
            }
        }, msg -> {
            if (gen == searchGen) {
                hits = null;
                grid.showResult(null);
                status(msg, true);
                Runnable after = afterSearch;
                afterSearch = null;
                if (after != null) {
                    after.run();
                }
            }
        });
    }

    private void loadSnippets(int gen, BenchIndex ix, BenchQuery q, List<String> rowids) {
        work((con, w) -> BenchData.snippets(con, w, ix, q, rowids), s -> {
            if (gen == searchGen && hits != null) {
                List<String> all = new ArrayList<String>(snippets);
                all.addAll(s);
                snippets = all;
                showHits(false);
            }
        }, msg -> { });
    }

    /**
     * Zeigt die Treffer. {@code reset}: neues Ergebnis (neue Suche); sonst wächst
     * das gezeigte Ergebnis mit (weitere Seite) oder bekommt die Ausschnitte –
     * Auswahl, Vorschau und die Ebene auf der Karte bleiben dabei stehen.
     */
    private void showHits(boolean reset) {
        if (hits == null) {
            hitCursor = null;
            grid.showResult(null);
            return;
        }
        boolean withSnippet = index != null && index.getKind() == BenchIndex.Kind.TEXT;
        TextData.Table t = hits.table(withSnippet, snippets);
        updating = true;
        try {
            if (reset || hitCursor == null || grid.getResult() != hitCursor) {
                ResultCursor c = t.cursor(this);
                if (hits.getGeometryColumn() != null && index != null && index.hasScore()) {
                    c.setColorHint("Score");
                }
                hitCursor = c;
                grid.showResult(c);
            } else {
                List<com.dan.oradev.sql.Cell[]> rows = t.getRows();
                int have = Math.min(hitCursor.getRowCount(), rows.size());
                if (have > 0) {
                    hitCursor.updateRows(0, new ArrayList<com.dan.oradev.sql.Cell[]>(rows.subList(0, have)));
                }
                if (rows.size() > have) {
                    hitCursor.appendRows(new ArrayList<com.dan.oradev.sql.Cell[]>(rows.subList(have, rows.size())));
                }
            }
        } finally {
            updating = false;
        }
        moreButton.setVisible(hits.hasMore());
    }

    /** Meldet das Treffer-Grid beim Gastgeber ab (die Werkbank wird geschlossen). */
    void closed() {
        host.gridClosed(grid);
    }

    /** Das Ergebnis im Treffer-Grid (für Tests): wächst beim Nachladen mit. */
    public ResultCursor getHitCursor() { return hitCursor; }

    /** Name der Ebene auf der Karte und im Diagramm: „Textsuche INDEX“. */
    public String resultName() {
        return "Textsuche " + (index == null ? "" : index.getName());
    }

    private void statusAfterSearch() {
        if (hits == null) {
            return;
        }
        String time = String.format(Locale.GERMANY, "%.2f s", hits.getMillis() / 1000.0);
        if (group != null) {
            String q = lastQuery == null ? "" : lastQuery.getText();
            int words = q.trim().isEmpty() ? 0 : q.split(" OR ").length;
            String marked = words == 0 ? "nichts" : words <= 3 ? q : words + " Wörter der Beschreibung (" + q + ")";
            status("Gruppe „" + group.caption() + "“: " + (hits.hasMore() ? hits.size() + " geladen von " + group.getDocs()
                    : String.valueOf(hits.size())) + (hits.size() == 1 ? " Dokument" : " Dokumente") + " nach SCORE · " + time
                    + " · markiert: " + marked, false);
            return;
        }
        if (hits.size() == 0) {
            status("Keine Treffer · " + time, false);
        } else if (!hits.hasMore()) {
            status(hits.size() + (hits.size() == 1 ? " Treffer" : " Treffer") + " · " + time, false);
        } else if (hitCount >= 0) {
            status(hits.size() + " geladen von " + String.format(Locale.GERMANY, "%,d", hitCount) + " Treffern ("
                    + (index.getKind() == BenchIndex.Kind.TEXT ? "COUNT_HITS" : "gezählt") + ") · " + time, false);
        } else {
            status(hits.size() + " geladen, es gibt mehr · " + time, false);
        }
    }

    /** Lädt die nächste Seite Treffer. */
    public void more() {
        if (hits == null || !hits.hasMore() || lastQuery == null) {
            return;
        }
        final BenchIndex ix = index;
        final BenchQuery q = lastQuery;
        final List<String> cols = new ArrayList<String>(shown);
        final BenchData.Meta m = meta;
        final int gen = searchGen;
        final int offset = hits.size();
        final BenchGroups.Group g = group;
        final BenchGroups.Source src = groupSource;
        work((con, w) -> g != null ? BenchData.groupHits(con, w, ix, src, g.getId(), cols, m, offset, BenchData.PAGE)
                : BenchData.search(con, w, ix, q, cols, m, offset, BenchData.PAGE), h -> {
            if (gen != searchGen || hits == null) {
                return;
            }
            hits.append(h);
            showHits(false);
            statusAfterSearch();
            if (ix.getKind() == BenchIndex.Kind.TEXT) {
                loadSnippets(gen, ix, q, new ArrayList<String>(h.getRowids()));
            }
        }, msg -> status(msg, true));
    }

    /** Keine Treffer: ähnliche Wörter suchen und als „Meinten Sie …“ zeigen. */
    private void noHits(int gen, BenchIndex ix, BenchQuery q) {
        clearDetail();
        if (ix.getKind() == BenchIndex.Kind.RULE || ix.getKind() == BenchIndex.Kind.JSON) {
            return;
        }
        final String word = QueryOps.lastWord(q.getText(), q.getText().length());
        if (word.isEmpty()) {
            return;
        }
        final boolean own = ix.getOwner().equalsIgnoreCase(schema);
        final String thes = meta == null || meta.getThesauri().isEmpty() ? null : meta.getThesauri().get(0);
        work((con, w) -> BenchData.suggestions(con, w, ix, own, word, true, thes), t -> {
            if (gen != searchGen) {
                return;
            }
            List<String> similar = new ArrayList<String>();
            for (int i = 0; i < t.getRowCount() && similar.size() < 3; i++) {
                if ("ähnlich".equals(t.text(i, 0))) {
                    similar.add(t.text(i, 1));
                }
            }
            if (!similar.isEmpty()) {
                status("Keine Treffer – Meinten Sie: " + String.join(", ", similar) + "?", false);
            }
            suggestGrid.showResult(t.cursor(this));
            detailKey = P_SUGGEST + "|" + word;
            if (detailLabels.contains(P_SUGGEST)) {
                selectDetail(P_SUGGEST);
            }
        }, msg -> { });
    }

    private void clearResults() {
        searchGen++;
        hits = null;
        lastQuery = null;
        group = null;
        groupSource = null;
        snippets = Collections.emptyList();
        hitCount = -1;
        grid.showResult(null);
        moreButton.setVisible(false);
        clearDetail();
    }

    private void clearDetail() {
        detailKey = null;
        setPreview("", false);
        tokensGrid.showResult(null);
        facetView.empty("Erst suchen: dann zeigen die Balken die Treffer je Wert der SDATA-Abschnitte.", false);
    }

    // ------------------------------------------------------------------ Facetten

    /** Lädt die Facetten der letzten Suche über CTX_QUERY.RESULT_SET. */
    private void loadFacets(int gen) {
        final BenchQuery q = lastQuery;
        final BenchIndex ix = index;
        final BenchData.Meta m = meta;
        if (q == null || hits == null || m == null) {
            facetView.empty("Erst suchen: dann zeigen die Balken die Treffer je Wert der SDATA-Abschnitte.", false);
            return;
        }
        if (hits.size() == 0) {
            facetView.empty("Keine Treffer – nichts zu zählen.", false);
            return;
        }
        facetView.empty("zählt die Treffer je Wert …", false);
        work((con, w) -> BenchData.facets(con, w, ix, q, m.getSdata()), list -> {
            if (gen != detailGen) {
                return;
            }
            long total = list.isEmpty() ? -1 : list.get(0).getTotal();
            if (total == 0) {
                facetView.empty("Keine Treffer – nichts zu zählen.", false);
            } else {
                facetView.show(list, q.getText(), total);
            }
        }, msg -> {
            if (gen == detailGen) {
                facetView.empty("Facetten nicht möglich: " + BenchData.brief(msg), true);
            }
        });
    }

    /** Klick auf einen Balken: Eingrenzung umschalten und neu suchen. */
    private void facetClicked(BenchFacets.Bar bar) {
        if (bar.getCondition() == null) {
            status("„" + bar.getLabel() + "“ lässt sich nicht eingrenzen", false);
            return;
        }
        String text = QueryOps.toggleSdata(query.getText().trim(), bar.getCondition());
        query.setText(text);
        query.setCaretPosition(text.length());
        search();
    }

    /** Die Pille „Facetten“ (für Tests). */
    public BenchFacetView getFacetView() { return facetView; }

    // ------------------------------------------------------------------ Einzelheiten

    /** Zeile des gewählten Treffers im Ergebnis oder -1. */
    public int getSelectedHit() {
        int r = grid.getSelectedRow();
        return hits == null || r < 0 || r >= hits.size() ? -1 : r;
    }

    /** Wählt einen Treffer (für Tests und Befehle). */
    public void selectHit(int row) {
        grid.selectRow(row);
        loadDetail(false);
    }

    /** Lädt den Inhalt der Pille unten; {@code force}: auch wenn er schon da ist. */
    private void loadDetail(boolean force) {
        if (updating || index == null) {
            return;
        }
        String label = currentDetail();
        int row = getSelectedHit();
        String rowid = row < 0 ? null : hits.getRowids().get(row);
        BenchQuery q = lastQuery != null ? lastQuery : currentQuery();
        final BenchIndex ix = index;
        String key;
        switch (label) {
            case P_EXPLAIN:
                key = label + "|" + q.getText();
                break;
            case P_SUGGEST:
                key = label + "|" + QueryOps.lastWord(query.getText(), query.getCaretPosition());
                break;
            case P_FACETS:
                key = label + "|" + (lastQuery == null ? "" : lastQuery.getText()) + "|" + (hits == null ? -1 : hits.size());
                break;
            case P_GROUPS:
                key = label + "|" + (groupView.getSource() == null ? "" : groupView.getSource().label());
                break;
            case P_CATEGORIES:
                key = label + "|" + rowid + "|" + (categoryView.getRule() == null ? "" : categoryView.getRule().qualified());
                break;
            case P_ENTITIES:
            case P_MODEL:
                key = label + "|" + rowid;
                break;
            default:
                key = label + "|" + rowid + "|" + q.getText();
        }
        if (P_GROUPS.equals(label) && groupView.getSource() != null && groupView.getSource().equals(groupView.getShownSource())) {
            // die Blasen stehen schon: nicht neu aufbauen (die Animation finge von vorn an)
            detailKey = key;
            return;
        }
        if (!force && key.equals(detailKey)) {
            return;
        }
        detailKey = key;
        final int gen = ++detailGen;
        switch (label) {
            case P_TOKENS:
                if (rowid == null) {
                    tokensGrid.showResult(null);
                    return;
                }
                work((con, w) -> BenchData.tokens(con, w, ix, rowid), t -> {
                    if (gen == detailGen) {
                        tokensGrid.showResult(t.cursor(this));
                    }
                }, msg -> status("Wörter: " + msg, true));
                break;
            case P_EXPLAIN:
                explain();
                break;
            case P_SUGGEST:
                suggestions();
                break;
            case P_FACETS:
                loadFacets(gen);
                break;
            case P_ENTITIES:
                loadEntities(gen, ix, rowid);
                break;
            case P_CATEGORIES:
                loadCategories(gen, ix, rowid);
                break;
            case P_GROUPS:
                loadGroups(gen);
                break;
            case P_MODEL:
                loadModel(gen, ix, rowid);
                break;
            default:
                if (rowid == null) {
                    setPreview("", false);
                    return;
                }
                if (ix.getKind() == BenchIndex.Kind.TEXT && q.getText().trim().isEmpty()) {
                    // ohne Abfrage (z. B. Gruppe „Sonstiges“): nur der Text, nichts markiert
                    work((con, w) -> BenchData.plainText(con, w, ix, rowid), s -> {
                        if (gen == detailGen) {
                            setPreview(s, false);
                        }
                    }, msg -> {
                        if (gen == detailGen) {
                            setPreview("Vorschau nicht möglich: " + msg, false);
                        }
                    });
                } else if (ix.getKind() == BenchIndex.Kind.TEXT) {
                    work((con, w) -> BenchData.marked(con, w, ix, q, rowid), s -> {
                        if (gen == detailGen) {
                            markNote = s[1] == null ? null
                                    : "markiert mit „" + s[1] + "“ (INPATH/HASPATH markiert CTX_DOC nicht)";
                            setPreview(s[0], true);
                        }
                    }, msg -> {
                        if (gen == detailGen) {
                            setPreview("Vorschau nicht möglich: " + msg, false);
                        }
                    });
                } else {
                    work((con, w) -> BenchData.document(con, w, ix, rowid), s -> {
                        if (gen == detailGen) {
                            showDocument(s, ix.getKind() == BenchIndex.Kind.RULE ? null : q.getText());
                        }
                    }, msg -> {
                        if (gen == detailGen) {
                            setPreview("Dokument nicht lesbar: " + msg, false);
                        }
                    });
                }
        }
    }

    // ------------------------------------------------------------------ Phase 28: Entitäten, Kategorien, Gruppen, Modell

    /** Klartext des Dokuments (CTX_DOC.FILTER) in die Pille „Entitäten“, dann EXTRACT mit der gewählten Policy. */
    private void loadEntities(int gen, BenchIndex ix, String rowid) {
        if (rowid == null) {
            entityView.empty("Erst einen Treffer wählen: sein Text wird dann nach Entitäten durchsucht", false);
            return;
        }
        entityView.empty("liest den Text des Dokuments (CTX_DOC.FILTER) …", false);
        work((con, w) -> BenchData.plainText(con, w, ix, rowid), text -> {
            if (gen == detailGen) {
                entityView.setText(text);
                entityView.extract();
            }
        }, msg -> {
            if (gen == detailGen) {
                entityView.empty("Text nicht lesbar: " + msg, true);
            }
        });
    }

    /** Das Dokument des Treffers gegen den gewählten CTXRULE-Index. */
    private void loadCategories(int gen, BenchIndex ix, String rowid) {
        final List<BenchIndex> rules = ruleIndexes();
        if (rules.isEmpty()) {
            categoryView.empty("Kein CTXRULE-Index bekannt", false);
            return;
        }
        if (rowid == null) {
            categoryView.setRules(rules, categoryView.getRule() == null ? rules.get(0) : categoryView.getRule());
            categoryView.empty("Erst einen Treffer wählen: sein Dokument läuft dann gegen die Regeln (MATCHES)", false);
            return;
        }
        final BenchIndex chosen = categoryView.getRule();
        final BenchData.Meta textMeta = meta;
        categoryView.empty("prüft das Dokument gegen die Regeln …", false);
        work((con, w) -> {
            BenchIndex rule = chosen != null ? chosen : preferredRule(con, w, rules, textMeta);
            BenchData.Meta rm = ruleMeta(con, w, rule);
            String text = BenchData.plainText(con, w, ix, rowid);
            List<String> cols = new ArrayList<String>(rm.getKeys());
            if (rm.getDisplay() != null && !cols.contains(rm.getDisplay())) {
                cols.add(rm.getDisplay());
            }
            BenchData.Column rc = rm.column(rule.getColumn());
            if (rc != null && (rc.getType().equals("VARCHAR2") || rc.getType().equals("NVARCHAR2")) && !cols.contains(rc.getName())) {
                cols.add(rc.getName());
            }
            BenchData.Hits h = text.trim().isEmpty() ? null : BenchData.search(con, w, rule, BenchQuery.of(text), cols, rm, 0, 100);
            return new Object[] {rule, h, Integer.valueOf(text.length())};
        }, r -> {
            if (gen != detailGen) {
                return;
            }
            BenchIndex rule = (BenchIndex) r[0];
            BenchData.Hits h = (BenchData.Hits) r[1];
            categoryView.setRules(rules, rule);
            if (h == null) {
                categoryView.empty(rule.qualified() + ": Das Dokument hat keinen Text", false);
                return;
            }
            String best = h.size() == 0 || h.getValues().get(0).length < 2 ? null : h.getValues().get(0)[1];
            String note = h.size() == 0 ? "Keine Regel passt zum Dokument"
                    : h.size() + (h.size() == 1 ? " Regel passt" : " Regeln passen") + (h.hasMore() ? " (die ersten 100)" : "")
                    + (best == null ? "" : " · am besten: " + best);
            categoryView.show(h.table(false, Collections.<String>emptyList()), rule.qualified() + " (MATCHES, "
                    + String.format(Locale.GERMANY, "%,d", (Integer) r[2]) + " Zeichen): " + note, false);
        }, msg -> {
            if (gen == detailGen) {
                categoryView.empty(msg, true);
            }
        });
    }

    /** Rahmen eines Regel-Index (zwischengespeichert; nur auf dem Ausführungs-Thread). */
    private BenchData.Meta ruleMeta(java.sql.Connection con, SqlRunner.Watch w, BenchIndex rule) throws java.sql.SQLException {
        BenchData.Meta m;
        synchronized (ruleMetas) {
            m = ruleMetas.get(rule);
        }
        if (m == null) {
            m = BenchData.meta(con, w, rule, rule.getOwner().equalsIgnoreCase(schema), null);
            synchronized (ruleMetas) {
                ruleMetas.put(rule, m);
            }
        }
        return m;
    }

    /**
     * Vorgabe für „Kategorien“: ein Regel-Index, der über einen Fremdschlüssel
     * dieselbe Tabelle nennt wie die Tabelle des Text-Index (in CTX_DEMO: beide auf
     * KATEGORIE); darunter zuerst ein gelerntes Modell (BLOB). Sonst der erste.
     */
    private BenchIndex preferredRule(java.sql.Connection con, SqlRunner.Watch w, List<BenchIndex> rules, BenchData.Meta textMeta)
            throws java.sql.SQLException {
        java.util.Set<String> parents = new java.util.HashSet<String>();
        if (textMeta != null) {
            for (BenchLookup l : textMeta.getLookups().values()) {
                parents.add(l.getParentOwner() + "." + l.getParentTable());
            }
        }
        BenchIndex shared = null;
        for (BenchIndex rule : rules) {
            BenchData.Meta rm = ruleMeta(con, w, rule);
            boolean match = false;
            for (BenchLookup l : rm.getLookups().values()) {
                match |= parents.contains(l.getParentOwner() + "." + l.getParentTable());
            }
            if (!match) {
                continue;
            }
            BenchData.Column c = rm.column(rule.getColumn());
            if (c != null && c.getType().equals("BLOB")) {
                return rule;
            }
            if (shared == null) {
                shared = rule;
            }
        }
        return shared != null ? shared : rules.get(0);
    }

    /** Liest die Gruppen des gewählten Clustering-Ergebnisses als Blasen. */
    private void loadGroups(int gen) {
        final BenchGroups.Source src = groupView.getSource();
        if (src == null) {
            groupView.empty("Kein Clustering-Ergebnis zu dieser Tabelle", false);
            return;
        }
        groupView.empty("liest die Gruppen aus " + src.label() + " …", false);
        work((con, w) -> BenchData.groups(con, w, src), list -> {
            if (gen != detailGen) {
                return;
            }
            groupView.show(src, list);
            if (group != null && src.equals(groupSource)) {
                groupView.select(group.getId());
            }
        }, msg -> {
            if (gen == detailGen) {
                groupView.empty(src.label() + ": " + msg, true);
            }
        });
    }

    /** Eckdaten einer Zeile mit gelerntem Modell (Pille „Modell“). */
    private void loadModel(int gen, BenchIndex ix, String rowid) {
        if (rowid == null || meta == null) {
            modelGrid.showResult(null);
            return;
        }
        final BenchData.Meta m = meta;
        final boolean own = ix.getOwner().equalsIgnoreCase(schema);
        work((con, w) -> BenchData.model(con, w, ix, m, rowid, own), t -> {
            if (gen == detailGen) {
                modelGrid.showResult(t.cursor(this));
            }
        }, msg -> {
            if (gen == detailGen) {
                modelGrid.showResult(null);
                status("Modell: " + msg, true);
            }
        });
    }

    /**
     * Klick auf eine Blase: Die Trefferliste zeigt die Dokumente der Gruppe nach
     * SCORE; Vorschau und Ausschnitte markieren die Wörter ihrer Beschreibung.
     */
    void showGroup(BenchGroups.Source src, BenchGroups.Group g) {
        if (index == null || meta == null || meta.getKeys().size() != 1 || src == null || g == null) {
            return;
        }
        final BenchIndex ix = index;
        final List<String> cols = new ArrayList<String>(shown);
        final BenchData.Meta m = meta;
        final int gen = ++searchGen;
        String mq = BenchGroups.markQuery(g);
        final BenchQuery q = mq.isEmpty() ? null : BenchQuery.of(mq);
        // ohne Wörter (Gruppe „Sonstiges“): leere Abfrage, die Vorschau zeigt den Text ohne Markierung
        lastQuery = q != null ? q : BenchQuery.of("");
        group = g;
        groupSource = src;
        hits = null;
        snippets = Collections.emptyList();
        hitCount = -1;
        moreButton.setVisible(false);
        detailKey = null;
        groupView.select(g.getId());
        status("Gruppe „" + g.caption() + "“: lädt …", false);
        work((con, w) -> BenchData.groupHits(con, w, ix, src, g.getId(), cols, m, 0, BenchData.PAGE), h -> {
            if (gen != searchGen) {
                return;
            }
            hits = h;
            countExact = !h.hasMore();
            hitCount = h.hasMore() ? g.getDocs() : h.size();
            showHits(true);
            statusAfterSearch();
            if (h.size() > 0) {
                updating = true;
                try {
                    grid.selectRow(0);
                } finally {
                    updating = false;
                }
                if (q != null) {
                    loadSnippets(gen, ix, q, new ArrayList<String>(h.getRowids()));
                }
            }
            loadDetail(true);
        }, msg -> {
            if (gen == searchGen) {
                hits = null;
                grid.showResult(null);
                status("Gruppe „" + g.caption() + "“: " + msg, true);
            }
        });
    }

    /** Zeigt die Dokumente einer Gruppe über ihre Beschriftung (für Tests und Befehle). */
    public boolean showGroup(String caption) {
        for (BenchGroups.Group g : groupView.getLeaves()) {
            if (g.caption().equalsIgnoreCase(caption)) {
                showGroup(groupView.getShownSource(), g);
                return true;
            }
        }
        return false;
    }

    /** Beschriftung der Gruppe, deren Dokumente oben stehen, oder {@code null}. */
    public String getGroupCaption() { return group == null ? null : group.caption(); }
    /** Die Abfrage der letzten Suche bzw. die Markier-Abfrage der gezeigten Gruppe, oder {@code null}. */
    public BenchQuery getLastQuery() { return lastQuery; }
    /** Die Blasen der Pille „Gruppen“. */
    public com.dan.fbubblechart.FGravityBubbleChart getGroupChart() { return groupView.getChart(); }
    /** Beschriftungen der Blasen (Blattgruppen). */
    public List<String> getGroupCaptions() {
        List<String> out = new ArrayList<String>();
        for (BenchGroups.Group g : groupView.getLeaves()) {
            out.add(g.caption());
        }
        return out;
    }
    /** Alle Gruppen des gezeigten Ergebnisses (CLUSTERID, Beschriftung, Dokumente, Blatt). */
    public List<String> getGroupRows() {
        List<String> out = new ArrayList<String>();
        for (BenchGroups.Group g : groupView.getGroups()) {
            out.add(g.getId() + "|" + g.caption() + "|" + g.getDocs() + "|" + (g.isLeaf() ? "Blatt" : "Obergruppe"));
        }
        return out;
    }
    /** Die angebotenen Clustering-Ergebnisse („DOK / GRUPPE“). */
    public List<String> getGroupSources() {
        List<String> out = new ArrayList<String>();
        for (BenchGroups.Source g : groupView.getSources()) {
            out.add(g.label());
        }
        return out;
    }
    public String getGroupNote() { return groupView.getNote(); }
    public boolean isGroupNoteError() { return groupView.isNoteError(); }
    /** Hinweis über einer Blase (wie der Tooltip). */
    public String getGroupHint(int leaf) {
        List<BenchGroups.Group> l = groupView.getLeaves();
        return leaf >= 0 && leaf < l.size() ? BenchGroups.hint(l.get(leaf)) : null;
    }

    public EntityView getEntityView() { return entityView; }
    public ResultGrid getCategoryGrid() { return categoryView.getGrid(); }
    public String getCategoryNote() { return categoryView.getNote(); }
    public boolean isCategoryNoteError() { return categoryView.isNoteError(); }
    /** Der gewählte Regel-Index der Pille „Kategorien“ oder {@code null}. */
    public String getCategoryRule() { return categoryView.getRule() == null ? null : categoryView.getRule().getName(); }
    /** Wählt den Regel-Index der Pille „Kategorien“ (lädt neu). */
    public boolean selectCategoryRule(String name) { return categoryView.selectRule(name); }
    public ResultGrid getModelGrid() { return modelGrid; }
    /** Die Policies des Benutzers (Pille „Entitäten“). */
    public List<String> getPolicies() { return Collections.unmodifiableList(policies); }

    /** Zeigt einen Text; {@code markup}: Fundstellen zwischen CHR(1) und CHR(2). */
    private void setPreview(String text, boolean markup) {
        if (!markup) {
            markNote = null;
        }
        marks.clear();
        currentMark = -1;
        String t = text == null ? "" : text;
        boolean cut = t.length() > PREVIEW_MAX;
        if (cut) {
            t = t.substring(0, PREVIEW_MAX);
        }
        StringBuilder plain = new StringBuilder(t.length());
        if (markup) {
            int start = -1;
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                if (c == '\u0001') {
                    start = plain.length();
                } else if (c == '\u0002') {
                    if (start >= 0 && plain.length() > start) {
                        marks.add(new int[] {start, plain.length()});
                    }
                    start = -1;
                } else {
                    plain.append(c);
                }
            }
        } else {
            plain.append(t);
        }
        if (cut) {
            plain.append("\n… (gekürzt auf ").append(PREVIEW_MAX).append(" Zeichen)");
        }
        renderPreview(plain.toString());
    }

    /** Dokument ohne CTX_DOC; Wörter der Suche werden einfach im Text markiert (ohne Stamm, ohne Thesaurus). */
    private void showDocument(String text, String search) {
        marks.clear();
        currentMark = -1;
        String t = text == null ? "" : text;
        if (search != null) {
            marks.addAll(findWords(t, search));
        }
        renderPreview(t);
    }

    /** Stellen im Text, an denen ein Wort der Suche steht (ohne Groß/klein; mit * oder % am Ende als Wortanfang). */
    static List<int[]> findWords(String text, String search) {
        List<int[]> out = new ArrayList<int[]>();
        List<String> words = new ArrayList<String>();
        List<Boolean> prefix = new ArrayList<Boolean>();
        Matcher m = Pattern.compile("([\\p{L}\\p{N}]+)([*%]?)").matcher(search);
        while (m.find()) {
            String w = m.group(1);
            if (w.length() < 2 || w.matches("(?i)AND|OR|NOT|ACCUM|NEAR|WITHIN|FUZZY|ABOUT|MINUS")) {
                continue;
            }
            words.add(w.toLowerCase(Locale.ROOT));
            prefix.add(!m.group(2).isEmpty());
        }
        if (words.isEmpty()) {
            return out;
        }
        Matcher t = WORD.matcher(text);
        while (t.find()) {
            String w = t.group().toLowerCase(Locale.ROOT);
            for (int i = 0; i < words.size(); i++) {
                if (prefix.get(i) ? w.startsWith(words.get(i)) : w.equals(words.get(i))) {
                    out.add(new int[] {t.start(), t.end()});
                    break;
                }
            }
        }
        return out;
    }

    private void renderPreview(String plain) {
        StyledDocument doc = preview.getStyledDocument();
        try {
            doc.remove(0, doc.getLength());
            SimpleAttributeSet base = new SimpleAttributeSet();
            StyleConstants.setForeground(base, OraLook.text());
            StyleConstants.setFontFamily(base, OraLook.font(FFontRole.BODY).getFamily());
            StyleConstants.setFontSize(base, OraLook.font(FFontRole.BODY).getSize());
            doc.insertString(0, plain, base);
            SimpleAttributeSet mark = new SimpleAttributeSet();
            StyleConstants.setBackground(mark, FColors.withAlpha(OraLook.accent(), 120));
            StyleConstants.setForeground(mark, OraLook.text());
            StyleConstants.setBold(mark, true);
            for (int[] m : marks) {
                doc.setCharacterAttributes(m[0], m[1] - m[0], mark, false);
            }
        } catch (BadLocationException ex) {
            // Text und Markierungen passen immer zusammen
        }
        preview.setCaretPosition(0);
        updateMarkLabel();
        if (!marks.isEmpty()) {
            SwingUtilities.invokeLater(() -> showMark(0));
        }
    }

    private void updateMarkLabel() {
        boolean any = !marks.isEmpty();
        prevMark.setEnabled(any);
        nextMark.setEnabled(any);
        String text = !any ? (preview.getDocument().getLength() == 0 ? " " : "keine Fundstelle markiert")
                : (currentMark + 1) + " von " + marks.size() + (marks.size() == 1 ? " Fundstelle" : " Fundstellen");
        markLabel.setText(markNote == null || !any ? text : text + " · " + markNote);
        markLabel.setToolTipText(markNote);
    }

    private void showMark(int i) {
        if (marks.isEmpty()) {
            return;
        }
        currentMark = ((i % marks.size()) + marks.size()) % marks.size();
        int[] m = marks.get(currentMark);
        try {
            preview.setCaretPosition(m[0]);
            preview.moveCaretPosition(m[1]);
            Rectangle r = preview.modelToView(m[0]);
            if (r != null) {
                r.grow(0, 40);
                preview.scrollRectToVisible(r);
            }
        } catch (BadLocationException | IllegalArgumentException ex) {
            // außerhalb des Texts: nicht springen
        }
        updateMarkLabel();
    }

    public void nextMark() {
        showMark(currentMark + 1);
    }

    public void previousMark() {
        showMark(currentMark - 1);
    }

    private String explainTableName() {
        String t = explainTable.getText() == null ? "" : explainTable.getText().trim().toUpperCase(Locale.ROOT);
        return t.isEmpty() ? BenchSql.EXPLAIN_TABLE : t;
    }

    /** Erklärbaum der Abfrage im Feld (CTX_QUERY.EXPLAIN über die Erklär-Tabelle). */
    public void explain() {
        if (index == null) {
            return;
        }
        final BenchIndex ix = index;
        final BenchQuery q = lastQuery != null && lastQuery.getText().equals(query.getText().trim()) ? lastQuery : currentQuery();
        final String table = explainTableName();
        host.putSetting(KEY_EXPLAIN, table);
        if (ix.getKind() != BenchIndex.Kind.TEXT) {
            showExplainProblem("Erklären gibt es nur für CONTEXT- und SEARCH-Indizes");
            return;
        }
        if (q.isEmpty()) {
            explainCanvas.setModel(null);
            explainInfo.setText("Erst eine Abfrage schreiben");
            explainCreate.setVisible(false);
            return;
        }
        final int gen = ++detailGen;
        detailKey = P_EXPLAIN + "|" + q.getText();
        explainInfo.setText("erklärt …");
        int row = getSelectedHit();
        final String rowid = row < 0 || hits == null ? null : hits.getRowids().get(row);
        work((con, w) -> {
            String problem = BenchData.explainProblem(con, w, table);
            if (problem != null) {
                return new Object[] {problem, null, null};
            }
            // lokal partitioniert: EXPLAIN braucht eine Partition – die des gewählten Treffers, sonst die erste
            String part = BenchData.explainPartition(con, w, ix, rowid);
            return new Object[] {null, BenchData.explain(con, w, ix, q, table, part), part};
        }, r -> {
            if (gen != detailGen) {
                return;
            }
            explainProblem = (String) r[0];
            if (explainProblem != null) {
                showExplainProblem(explainProblem);
                return;
            }
            @SuppressWarnings("unchecked")
            List<String[]> rows = (List<String[]>) r[1];
            PlanModel model = PlanModel.of(rows);
            explainCanvas.setModel(model);
            explainCreate.setVisible(false);
            explainInfo.setText(rows.size() + " Knoten · CTX_QUERY.EXPLAIN über " + table
                    + (r[2] == null ? "" : " · Partition " + r[2]));
            explainInfo.setForeground(OraLook.muted());
        }, msg -> {
            if (gen == detailGen) {
                explainCanvas.setModel(null);
                explainInfo.setText(msg);
                explainInfo.setForeground(OraLook.error());
            }
        });
    }

    private void showExplainProblem(String problem) {
        explainCanvas.setModel(null);
        explainCanvas.setEmptyText(problem);
        explainInfo.setText(problem);
        explainInfo.setForeground(OraLook.warn());
        explainCreate.setVisible(problem.contains("gibt es im eigenen Schema nicht"));
    }

    private void suggestions() {
        if (index == null) {
            return;
        }
        final BenchIndex ix = index;
        final String word = QueryOps.lastWord(query.getText(), query.getCaretPosition());
        final boolean own = ix.getOwner().equalsIgnoreCase(schema);
        final boolean similar = hits != null && hits.size() == 0;
        final String thes = meta == null || meta.getThesauri().isEmpty() ? null : meta.getThesauri().get(0);
        final int gen = ++detailGen;
        work((con, w) -> BenchData.suggestions(con, w, ix, own, word, similar, thes), t -> {
            if (gen == detailGen) {
                suggestGrid.showResult(t.cursor(this));
            }
        }, msg -> status("Vorschläge: " + msg, true));
    }

    /** Übernimmt einen Vorschlag: ersetzt das Wort vor der Schreibmarke. */
    public void takeSuggestion(int row) {
        ResultCursor c = suggestGrid.getResult();
        if (c == null || row < 0 || row >= c.getRowCount()) {
            return;
        }
        String word = c.getRow(row)[1].getText();
        String t = query.getText();
        int caret = Math.min(query.getCaretPosition(), t.length());
        if (caret == 0) {
            caret = t.length();
        }
        apply(QueryOps.replaceLastWord(t, caret, word));
        query.requestFocusInWindow();
    }

    // ------------------------------------------------------------------ Verlauf

    private String historyKey(BenchIndex ix) {
        return "werkbank.verlauf." + profileId + "." + ix.key();
    }

    private static String encode(BenchQuery q) {
        return q.getText() + FIELD_SEP + (q.getCondition() == null ? "" : q.getCondition()) + FIELD_SEP + q.getPath();
    }

    private static BenchQuery decode(String s) {
        String[] f = s.split(FIELD_SEP, -1);
        return new BenchQuery(f[0], f.length > 1 ? f[1] : null, f.length > 2 ? f[2] : null);
    }

    private void fillHistory() {
        historyModel.clear();
        if (index == null) {
            return;
        }
        String v = host.setting(historyKey(index), "");
        if (v == null || v.isEmpty()) {
            return;
        }
        for (String e : v.split(ENTRY_SEP)) {
            if (!e.isEmpty()) {
                historyModel.addElement(e);
            }
        }
    }

    private void remember(BenchIndex ix, BenchQuery q) {
        if (!ix.equals(index)) {
            return;
        }
        String e = encode(q);
        historyModel.removeElement(e);
        historyModel.add(0, e);
        while (historyModel.size() > HISTORY) {
            historyModel.remove(historyModel.size() - 1);
        }
        host.putSetting(historyKey(ix), String.join(ENTRY_SEP, getHistory()));
    }

    private void useHistory(int i) {
        if (i < 0 || i >= historyModel.size()) {
            return;
        }
        fill(decode(historyModel.get(i)));
        search();
    }

    private void fill(BenchQuery q) {
        query.setText(q.getText());
        condition.setText(q.getCondition() == null ? "" : q.getCondition());
        path.setText(q.getPath());
        query.setCaretPosition(query.getText().length());
    }

    // ------------------------------------------------------------------ Beispiele

    private void fillExamples() {
        exampleModel.clear();
        String topic = null;
        for (BenchExample ex : examples) {
            if (!ex.getTopic().equals(topic)) {
                topic = ex.getTopic();
                exampleModel.addElement(topic);
            }
            exampleModel.addElement(ex);
        }
        if (examples.isEmpty()) {
            sideInfo.setText("Keine Tabelle CTX_BEISPIEL im Schema " + schema);
            runAllButton.setEnabled(false);
            exampleSqlButton.setEnabled(false);
            sidePills.select(1);
        } else {
            int pure = 0;
            for (BenchExample ex : examples) {
                if (ex.getParsed() != null) {
                    pure++;
                }
            }
            sideInfo.setText(examples.size() + " Beispiele, " + pure + " in der Werkbank, die übrigen als SQL");
            runAllButton.setEnabled(true);
            exampleSqlButton.setEnabled(true);
        }
    }

    private BenchIndex indexFor(BenchExample ex) {
        if (ex.getIndex() == null) {
            return null;
        }
        for (BenchIndex ix : indexes) {
            if (ix.getName().equalsIgnoreCase(ex.getIndex()) && ix.getOwner().equalsIgnoreCase(schema)) {
                return ix;
            }
        }
        return null;
    }

    /** Lädt ein Beispiel in die Werkbank und sucht; ohne reine Textbedingung Hinweis auf das Worksheet. */
    public void runExample(BenchExample ex) {
        BenchExample.Parsed p = ex.getParsed();
        if (p == null) {
            status("Beispiel " + ex.getNr() + " läuft nur als SQL: Doppelklick oder „Als SQL“", false);
            return;
        }
        BenchIndex ix = indexFor(ex);
        if (ix == null) {
            ex.fail("Index " + ex.getIndex() + " nicht gefunden");
            exampleList.repaint();
            status("Beispiel " + ex.getNr() + ": Index " + ex.getIndex() + " nicht gefunden", true);
            return;
        }
        Runnable go = () -> {
            fill(p.getQuery());
            search(p.getQuery(), () -> {
                if (hits != null && !hits.hasMore()) {
                    ex.record(hits.size());
                } else if (hits != null && hitCount >= 0) {
                    ex.record(hitCount);
                } else if (hits == null) {
                    ex.fail(lastStatus);
                }
                exampleList.repaint();
            });
        };
        if (!ix.equals(index) || meta == null) {
            selectIndex(ix);
            whenMeta(go);
        } else {
            go.run();
        }
    }

    /** Führt {@code r} aus, sobald der Rahmen des Index geladen ist. */
    private void whenMeta(Runnable r) {
        if (meta != null) {
            r.run();
            return;
        }
        javax.swing.Timer t = new javax.swing.Timer(30, null);
        final long end = System.currentTimeMillis() + 30000;
        t.addActionListener(e -> {
            if (meta != null) {
                t.stop();
                r.run();
            } else if (System.currentTimeMillis() > end) {
                t.stop();
            }
        });
        t.start();
    }

    /** Lässt alle Beispiele mit reiner Textbedingung laufen: Trefferzahl gegen die Erwartung. */
    public void runAllExamples() {
        int queued = 0;
        final int[] left = {0};
        final int[] ok = {0};
        final int[] wrong = {0};
        final int[] failed = {0};
        List<BenchExample> todo = new ArrayList<BenchExample>();
        for (BenchExample ex : examples) {
            if (ex.getParsed() != null) {
                ex.reset();
                todo.add(ex);
            }
        }
        left[0] = todo.size();
        exampleList.repaint();
        if (todo.isEmpty()) {
            return;
        }
        sideInfo.setText("läuft: " + todo.size() + " Beispiele …");
        for (BenchExample ex : todo) {
            BenchIndex ix = indexFor(ex);
            Runnable finish = () -> {
                exampleList.repaint();
                if (--left[0] == 0) {
                    sideInfo.setText(ok[0] + " wie erwartet, " + wrong[0] + " anders, " + failed[0] + " mit Fehler");
                    host.status("Beispiele: " + ok[0] + " wie erwartet, " + wrong[0] + " anders, " + failed[0] + " mit Fehler");
                }
            };
            if (ix == null || ix.getKind() != ex.getParsed().getKind()) {
                ex.fail(ix == null ? "Index " + ex.getIndex() + " nicht gefunden" : "Index passt nicht zur Bedingung");
                failed[0]++;
                finish.run();
                continue;
            }
            queued++;
            BenchQuery q = ex.getParsed().getQuery();
            work((con, w) -> BenchData.countRows(con, w, ix, q), n -> {
                ex.record(n);
                if (ex.getState() == BenchExample.State.OK) {
                    ok[0]++;
                } else if (ex.getState() == BenchExample.State.SKIPPED) {
                    ok[0]++;
                } else {
                    wrong[0]++;
                }
                finish.run();
            }, msg -> {
                ex.fail(msg);
                if (ex.getState() == BenchExample.State.FAILED) {
                    failed[0]++;
                } else {
                    ok[0]++;
                }
                finish.run();
            });
        }
        if (queued == 0) {
            exampleList.repaint();
        }
    }

    private void exampleToWorksheet(BenchExample ex) {
        String sql = ex.getSql().trim();
        host.toWorksheet(profileId, "Beispiel " + ex.getNr(), "-- Beispiel " + ex.getNr() + ": " + ex.getTitle()
                + (ex.expected().isEmpty() ? "" : " (erwartet " + ex.expected() + ")") + "\n"
                + (ex.getExplanation().isEmpty() ? "" : "-- " + ex.getExplanation() + "\n")
                + sql + (sql.endsWith(";") ? "\n" : ";\n"));
    }

    // ------------------------------------------------------------------ Worksheet

    /** Legt die Suche als SELECT ins Worksheet. */
    public void toWorksheet() {
        if (index == null) {
            return;
        }
        Map<String, BenchLookup> lookups = meta == null ? null : meta.getLookups();
        if (group != null && groupSource != null && meta != null && meta.getKeys().size() == 1) {
            host.toWorksheet(profileId, "Gruppe " + group.caption(), BenchSql.groupWorksheetSql(index, groupSource,
                    meta.getKeys().get(0), group, shown, lookups, schema));
            return;
        }
        BenchQuery q = currentQuery();
        if (q.isEmpty()) {
            status("Die Abfrage ist leer", true);
            return;
        }
        host.toWorksheet(profileId, "Textsuche " + index.getName(), BenchSql.worksheetSql(index, q, shown, lookups, schema));
    }

    // ------------------------------------------------------------------ Zustand und Aussehen

    private void status(String text, boolean error) {
        lastStatus = text;
        status.setText(text);
        status.setToolTipText(text);
        status.setForeground(error ? OraLook.error() : OraLook.muted());
        if (error) {
            host.status("Textsuche-Werkbank: " + text);
        }
    }

    private void updateButtons() {
        cancelButton.setEnabled(pending > 0);
        searchButton.setEnabled(index != null);
        sqlButton.setEnabled(index != null);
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
        facetView.applyTheme();
        groupView.applyTheme();
        categoryView.applyTheme();
        for (JPanel p : new JPanel[] {header, detail, detailTop, previewPanel, explainPanel, side, sideBody}) {
            p.setBackground(OraLook.bg());
        }
        for (JPanel p : new JPanel[] {previewBar, explainBar, sideButtons, operatorBar}) {
            p.setOpaque(true);
            p.setBackground(OraLook.surface());
        }
        operatorBar.setOpaque(false);
        Font caption = OraLook.font(FFontRole.CAPTION);
        for (JLabel l : new JLabel[] {status, queryLabel, syntax, markLabel, explainInfo, sideInfo}) {
            l.setFont(caption);
            if (l != status && l != explainInfo) {
                l.setForeground(OraLook.muted());
            }
        }
        hint.setFont(caption);
        hint.setForeground(OraLook.warn());
        query.setFont(OraLook.mono(13f));
        query.setBackground(OraLook.surface());
        query.setForeground(OraLook.text());
        query.setCaretColor(OraLook.primary());
        query.setSelectionColor(FColors.withAlpha(OraLook.primary(), 90));
        preview.setBackground(OraLook.surface());
        preview.setForeground(OraLook.text());
        preview.setSelectionColor(FColors.withAlpha(OraLook.primary(), 140));
        preview.setSelectedTextColor(OraLook.text());
        for (JList<?> l : new JList<?>[] {exampleList, historyList}) {
            l.setBackground(OraLook.surface());
            l.setForeground(OraLook.text());
            l.setSelectionBackground(FColors.blend(OraLook.surface(), OraLook.primary(), 0.3f));
            l.setSelectionForeground(OraLook.text());
        }
        if (preview.getDocument().getLength() > 0 && !marks.isEmpty()) {
            renderPreview(preview.getText());
        }
    }

    /**
     * FlowLayout, das umbricht und seine Höhe danach richtet (für die
     * Operator-Leiste und die Knöpfe im Kopf, damit nichts abgeschnitten wird).
     */
    static final class WrapLayout extends FlowLayout {
        private static final long serialVersionUID = 1L;

        WrapLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container target) {
            return layoutSize(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container target) {
            Dimension d = layoutSize(target, false);
            d.width -= getHgap() + 1;
            return d;
        }

        private Dimension layoutSize(java.awt.Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                java.awt.Container sized = target;
                while (sized.getSize().width == 0 && sized.getParent() != null) {
                    sized = sized.getParent();
                }
                int targetWidth = sized.getSize().width;
                if (targetWidth == 0) {
                    targetWidth = Integer.MAX_VALUE;
                }
                java.awt.Insets in = target.getInsets();
                int maxWidth = targetWidth - (in.left + in.right + getHgap() * 2);
                Dimension dim = new Dimension(0, 0);
                int rowWidth = 0;
                int rowHeight = 0;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component m = target.getComponent(i);
                    if (!m.isVisible()) {
                        continue;
                    }
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowWidth + d.width > maxWidth && rowWidth > 0) {
                        dim.width = Math.max(dim.width, rowWidth);
                        dim.height += rowHeight + getVgap();
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    if (rowWidth != 0) {
                        rowWidth += getHgap();
                    }
                    rowWidth += d.width;
                    rowHeight = Math.max(rowHeight, d.height);
                }
                dim.width = Math.max(dim.width, rowWidth);
                dim.height += rowHeight;
                dim.width += in.left + in.right + getHgap() * 2;
                dim.height += in.top + in.bottom + getVgap() * 2;
                return dim;
            }
        }
    }

    /** Eintrag der Index-Auswahl. */
    private static final class IndexItem {
        final BenchIndex index;
        final String label;

        IndexItem(BenchIndex index, String schema) {
            this.index = index;
            this.label = index.label(schema);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Beispiele: Themen als Überschrift, Beispiele mit Erwartung und Ergebnis. */
    private final class ExampleRenderer extends JPanel implements ListCellRenderer<Object> {
        private static final long serialVersionUID = 1L;
        private final JLabel left = new JLabel();
        private final JLabel right = new JLabel();

        ExampleRenderer() {
            super(new BorderLayout(8, 0));
            add(left, BorderLayout.CENTER);
            add(right, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
            setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
            if (!(value instanceof BenchExample)) {
                setOpaque(true);
                setBackground(OraLook.bg());
                left.setText(String.valueOf(value));
                left.setFont(OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD));
                left.setForeground(OraLook.muted());
                right.setText("");
                setToolTipText(null);
                return this;
            }
            BenchExample ex = (BenchExample) value;
            setOpaque(true);
            setBackground(selected ? list.getSelectionBackground() : OraLook.surface());
            left.setFont(OraLook.font(FFontRole.BODY));
            left.setForeground(ex.getParsed() == null ? OraLook.muted() : OraLook.text());
            left.setText(ex.getNr() + "  " + ex.getTitle() + (ex.getParsed() == null ? "  (SQL)" : ""));
            right.setFont(OraLook.font(FFontRole.CAPTION));
            String exp = ex.expected();
            Color c = OraLook.muted();
            String mark = "";
            switch (ex.getState()) {
                case OK:
                    c = OraLook.ok();
                    mark = "✓ " + ex.getFound();
                    break;
                case WRONG:
                    c = OraLook.error();
                    mark = "✗ " + ex.getFound() + " statt " + exp;
                    break;
                case FAILED:
                    c = OraLook.error();
                    mark = "Fehler";
                    break;
                case SKIPPED:
                    c = OraLook.warn();
                    mark = ex.getFound() >= 0 ? "○ " + ex.getFound() : "○ übersprungen";
                    break;
                default:
                    mark = exp.isEmpty() ? "" : "erwartet " + exp;
            }
            right.setForeground(c);
            right.setText(mark);
            StringBuilder tip = new StringBuilder("<html><b>").append(esc(ex.getTitle())).append("</b>");
            if (!ex.getExplanation().isEmpty()) {
                tip.append("<br>").append(esc(ex.getExplanation()));
            }
            tip.append("<br><code>").append(esc(ex.getSql())).append("</code>");
            if (ex.getProblem() != null) {
                tip.append("<br>").append(esc(ex.getProblem()));
            }
            setToolTipText(tip.append("</html>").toString());
            return this;
        }
    }

    private static String esc(String s) {
        String t = s.length() > 400 ? s.substring(0, 400) + " …" : s;
        return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Verlauf: Abfrage, bei CATSEARCH mit Bedingung, bei JSON mit Pfad. */
    private final class HistoryRenderer extends JLabel implements ListCellRenderer<String> {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<? extends String> list, String value, int index, boolean selected,
                boolean focus) {
            BenchQuery q = decode(value);
            setOpaque(true);
            setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
            setBackground(selected ? list.getSelectionBackground() : OraLook.surface());
            setForeground(OraLook.text());
            setFont(OraLook.mono(12f));
            setText(q.toString().replace('\n', ' '));
            setToolTipText(q.toString());
            return this;
        }
    }

    /** Markierte Stellen im Text eines Treffers für Tests: Wort → Anzahl. */
    public Map<String, Integer> markCounts() {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (String w : getMarkedWords()) {
            String k = w.toLowerCase(Locale.ROOT);
            out.put(k, out.containsKey(k) ? out.get(k) + 1 : 1);
        }
        return out;
    }
}
