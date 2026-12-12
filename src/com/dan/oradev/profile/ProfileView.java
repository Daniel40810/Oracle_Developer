package com.dan.oradev.profile;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.chart.ChartBins;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

/**
 * Der Abschnitt „Profil“ einer Tabelle oder View: oben je Spalte eine Zeile –
 * verschiedene Werte, Anteil NULL, kleinster und größter Wert –, darunter das
 * Bild der gewählten Spalte ({@link ColumnPicture}).
 *
 * <p>Sofort da ist, was die Optimizer-Statistik weiß. „Genau zählen“ zählt
 * alle Spalten mit einer Abfrage (bei mehr als {@link ProfileSql#COLUMNS_PER_COUNT}
 * Spalten mit mehreren) und lässt sich abbrechen; danach zählt die Datenbank für
 * die gewählte Spalte die häufigsten Werte bzw. die Verteilung nach. Alles liest nur.</p>
 */
public final class ProfileView extends JPanel {

    /** Was die Ansicht vom Programm braucht. */
    public interface Host {
        /** Der Satz rechts in der Leiste der Objektansicht. */
        void info(String text, boolean error);

        void status(String text);
    }

    private static final long serialVersionUID = 1L;

    /** Spalten der Liste. */
    public static final String[] COLUMNS = {"Nr", "Spalte", "Typ", "Verschieden", "NULL %", "Kleinster", "Größter",
        "Histogramm", "Quelle"};

    /** Unter so vielen verschiedenen Werten zeigt eine Zahl ihre Werte statt eines Histogramms. */
    public static final int FEW_VALUES = 12;

    /** Höhe von Kopf, Fußzeile und Rand der Liste neben den Zeilen. */
    private static final int LIST_EXTRA = 86;

    /** So hoch bleibt das Bild mindestens, solange die Liste noch drei Zeilen zeigt. */
    public static final int MIN_PICTURE = 210;

    private final String owner;
    private final String table;
    private final boolean view;
    private final transient SqlRunner runner;
    private final transient Host host;
    private final FButton count = new FButton("Genau zählen");
    private final FButton cancel = new FButton("Abbrechen");
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private final ResultGrid list = new ResultGrid();
    private final ColumnPicture picture = new ColumnPicture();
    private final FSplitPane split;
    private transient TableProfile profile;
    private boolean loading;
    private boolean counting;
    private String problem;
    private int generation;
    private boolean syncing;
    private boolean userDivider;
    private boolean fitting;
    /** Abbruch gewünscht: Die Zählarbeit hört vor der nächsten Abfrage auf, auch wenn die laufende schon durch ist. */
    private volatile boolean stop;
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public ProfileView(String owner, String table, boolean view, SqlRunner runner, Host host) {
        super(new BorderLayout());
        this.owner = owner;
        this.table = table;
        this.view = view;
        this.runner = runner;
        this.host = host;
        this.profile = new TableProfile(owner, table);
        count.setVariant(FButtonVariant.GHOST);
        cancel.setVariant(FButtonVariant.GHOST);
        count.setToolTipText("Zählt in allen Spalten Zeilen, NULLs, verschiedene Werte, kleinsten und größten Wert");
        cancel.setToolTipText("Bricht das Zählen ab");
        count.addActionListener(e -> count());
        cancel.addActionListener(e -> cancel());
        cancel.setVisible(false);
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        buttons.add(count);
        buttons.add(cancel);
        split = FSplitPane.verticalSplit(list, picture);
        split.setDividerPosition(0.5);
        add(buttons, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        split.addDividerListener((pane, px, f) -> {
            if (!fitting) {
                userDivider = true;
            }
        });
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fitList();
            }
        });
        list.getTable().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !syncing) {
                showSelected();
            }
        });
        picture.show(profile, null, view);
        applyTheme();
    }

    public TableProfile getProfile() { return profile; }
    public ResultGrid getList() { return list; }
    public ColumnPicture getPicture() { return picture; }
    public FButton getCountButton() { return count; }
    public FButton getCancelButton() { return cancel; }
    public FSplitPane getSplit() { return split; }
    public boolean isLoading() { return loading; }
    public boolean isCounting() { return counting; }

    /** Fehler beim Lesen der Statistik oder beim Zählen oder {@code null}. */
    public String getProblem() { return problem; }

    /** Ob gerade für eine Spalte die häufigsten Werte oder die Verteilung gezählt werden. */
    public boolean isDetailLoading() {
        for (ColumnProfile c : profile.getColumns()) {
            if (c.isDetailLoading()) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Statistik lesen

    /** Liest Spalten und Statistik neu; Gezähltes fällt weg. */
    public void load() {
        final int gen = ++generation;
        final TableProfile p = new TableProfile(owner, table);
        loading = true;
        problem = null;
        counting = false;
        updateButtons();
        host.info("liest die Statistik …", false);
        runner.query(ProfileSql.columnsSql(owner, table), 10000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen != generation) {
                    return;
                }
                p.readColumns(rows);
                readTable(p, gen);
            }

            @Override
            public void failed(OraError error) {
                if (gen == generation) {
                    loaded(p, error.firstLine());
                }
            }
        });
    }

    private void readTable(final TableProfile p, final int gen) {
        runner.query(ProfileSql.tableSql(owner, table), 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen == generation) {
                    p.readTable(rows);
                    readHistograms(p, gen);
                }
            }

            @Override
            public void failed(OraError error) {
                // ohne Tabellen-Statistik geht es weiter: Die Spalten tragen ihre eigene
                if (gen == generation) {
                    readHistograms(p, gen);
                }
            }
        });
    }

    private void readHistograms(final TableProfile p, final int gen) {
        runner.query(ProfileSql.histogramSql(owner, table), 100000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen == generation) {
                    p.readHistograms(rows);
                    loaded(p, null);
                }
            }

            @Override
            public void failed(OraError error) {
                // ohne Histogramme fehlen nur die geschätzten häufigsten Werte
                if (gen == generation) {
                    loaded(p, null);
                }
            }
        });
    }

    private void loaded(TableProfile p, String error) {
        loading = false;
        problem = error;
        profile = p;
        rebuild(initialRow());
        updateButtons();
        info();
    }

    /** Die erste Spalte, deren Bild etwas zeigt: kein Schlüssel, kein LOB. */
    private int initialRow() {
        List<ColumnProfile> cols = profile.getColumns();
        for (int i = 0; i < cols.size(); i++) {
            ColumnProfile c = cols.get(i);
            if (c.isComparable() && !c.isKeyLike()) {
                return i;
            }
        }
        return cols.isEmpty() ? -1 : 0;
    }

    // ------------------------------------------------------------------ Zählen

    /** Zählt alle Spalten genau; die Sitzung arbeitet es nach dem ab, was gerade läuft. */
    public void count() {
        if (counting || loading || profile.getColumns().isEmpty()) {
            return;
        }
        final int gen = generation;
        final List<String> sqls = ProfileSql.countSql(owner, table, profile.getColumns());
        counting = true;
        stop = false;
        problem = null;
        updateButtons();
        host.info("zählt alle Spalten" + (sqls.size() > 1 ? " in " + sqls.size() + " Abfragen" : "") + " …", false);
        runner.work(new SqlRunner.Work<List<String[]>>() {
            @Override
            public List<String[]> run(Connection con, SqlRunner.Watch watch) throws Exception {
                List<String[]> out = new ArrayList<String[]>();
                for (String sql : sqls) {
                    if (stop) {
                        throw new SQLException("ORA-01013: Abbruch der aktuellen Operation durch Benutzer angefordert", "72000", 1013);
                    }
                    out.add(readOne(con, watch, sql));
                }
                return out;
            }
        }, false, new SqlRunner.WorkCallback<List<String[]>>() {
            @Override
            public void done(List<String[]> answers) {
                if (gen != generation) {
                    return;
                }
                counting = false;
                profile.readCounts(answers);
                rebuild(list.getSelectedRow());
                updateButtons();
                info();
                host.status(table + ": " + ColumnPicture.grouped(profile.getCountRows() == null ? 0 : profile.getCountRows())
                        + " Zeilen gezählt");
            }

            @Override
            public void failed(OraError error) {
                if (gen != generation) {
                    return;
                }
                counting = false;
                updateButtons();
                if (error.getCode() == 1013) {
                    info();
                    host.status(table + ": Zählen abgebrochen");
                } else {
                    problem = error.firstLine();
                    host.info(problem, true);
                }
            }
        });
    }

    /** Bricht das Zählen ab. */
    public void cancel() {
        if (counting) {
            stop = true;
        }
        if (counting || isDetailLoading()) {
            runner.cancel();
        }
    }

    /** Liest die eine Zeile einer Zählabfrage als Text; die Anweisung lässt sich abbrechen. */
    private static String[] readOne(Connection con, SqlRunner.Watch watch, String sql) throws Exception {
        List<String[]> rows = readAll(con, watch, sql, 1);
        return rows.isEmpty() ? new String[0] : rows.get(0);
    }

    private static List<String[]> readAll(Connection con, SqlRunner.Watch watch, String sql, int max) throws Exception {
        List<String[]> out = new ArrayList<String[]>();
        try (Statement st = con.createStatement()) {
            watch.statement(st);
            try (ResultSet rs = st.executeQuery(sql)) {
                ResultSetMetaData md = rs.getMetaData();
                int n = md.getColumnCount();
                while (out.size() < max && rs.next()) {
                    String[] row = new String[n];
                    for (int i = 0; i < n; i++) {
                        row[i] = rs.getString(i + 1);
                    }
                    out.add(row);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Einzelheiten der gewählten Spalte

    private ColumnProfile selected() {
        int r = list.getSelectedRow();
        List<ColumnProfile> cols = profile.getColumns();
        return r >= 0 && r < cols.size() ? cols.get(r) : null;
    }

    /** Die gewählte Spalte oder {@code null}. */
    public ColumnProfile getSelectedColumn() {
        return selected();
    }

    /** Wählt eine Spalte der Liste. */
    public void selectColumn(int index) {
        list.selectRow(index);
        showSelected();
    }

    private void showSelected() {
        ColumnProfile c = selected();
        if (c == null && problem != null) {
            picture.showNote(problem);
            return;
        }
        picture.show(profile, c, view);
        if (c != null) {
            details(c);
        }
    }

    /** Nach dem Zählen: häufigste Werte bzw. Verteilung der Spalte, einmal je Spalte. */
    private void details(final ColumnProfile c) {
        if (!profile.isCounted() || !c.isCounted() || c.isDetailed() || c.isDetailLoading() || !c.isComparable()
                || c.getCountNonNull() == null || c.getCountNonNull() == 0) {
            return;
        }
        final int gen = generation;
        final TableProfile p = profile;
        final String sql;
        final ChartBins bins;
        final String unit;
        if (c.getKind() == ColumnProfile.Kind.ZAHL && c.getCountDistinct() != null && c.getCountDistinct() > FEW_VALUES) {
            bins = numberBins(c);
            unit = null;
            sql = bins == null ? ProfileSql.topSql(owner, table, c) : ProfileSql.binsSql(owner, table, c, bins.getLower(), bins.getStep());
        } else if (c.getKind() == ColumnProfile.Kind.DATUM && c.getCountDistinct() != null && c.getCountDistinct() > FEW_VALUES) {
            bins = null;
            unit = timeUnit(c.getLow(), c.getHigh());
            sql = ProfileSql.timeSql(owner, table, c, unit);
        } else {
            bins = null;
            unit = null;
            sql = ProfileSql.topSql(owner, table, c);
        }
        c.detailLoading = true;
        c.detailProblem = null;
        picture.show(p, selected(), view);
        runner.work(new SqlRunner.Work<List<String[]>>() {
            @Override
            public List<String[]> run(Connection con, SqlRunner.Watch watch) throws Exception {
                return readAll(con, watch, sql, 10000);
            }
        }, false, new SqlRunner.WorkCallback<List<String[]>>() {
            @Override
            public void done(List<String[]> rows) {
                c.detailLoading = false;
                if (gen != generation || p != profile) {
                    return;
                }
                c.detailed = true;
                if (bins != null) {
                    double[] edges = new double[bins.getCount() + 1];
                    for (int i = 0; i < edges.length; i++) {
                        edges[i] = bins.edge(i).doubleValue();
                    }
                    double[] counts = new double[bins.getCount()];
                    for (String[] r : rows) {
                        try {
                            int k = new BigDecimal(r[0].trim()).intValue();
                            if (k >= 0 && k < counts.length) {
                                counts[k] += Double.parseDouble(r[1].trim());
                            }
                        } catch (RuntimeException ex) {
                            // eine unlesbare Klasse fehlt im Bild
                        }
                    }
                    c.edges = edges;
                    c.binCounts = counts;
                } else {
                    c.top.clear();
                    c.top.addAll(ColumnPicture.fillTime(rows, unit));
                    c.timeUnit = unit;
                }
                if (c == selected()) {
                    picture.show(profile, c, view);
                }
            }

            @Override
            public void failed(OraError error) {
                c.detailLoading = false;
                if (gen != generation || p != profile) {
                    return;
                }
                c.detailProblem = error.getCode() == 1013 ? "Zählen abgebrochen." : error.firstLine();
                if (c == selected()) {
                    picture.show(profile, c, view);
                }
            }
        });
    }

    /** Klassen über den gezählten Bereich einer Zahlenspalte oder {@code null}, wenn er sich nicht lesen lässt. */
    static ChartBins numberBins(ColumnProfile c) {
        try {
            BigDecimal lo = new BigDecimal(c.getLow().trim());
            BigDecimal hi = new BigDecimal(c.getHigh().trim());
            return ChartBins.over(0, lo, hi, 16, Double.NaN);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Das Zeitraster einer Datumsspalte nach ihrer Spanne: Tage bis zwei Monate, Monate bis sechs Jahre, sonst Jahre. */
    static String timeUnit(String low, String high) {
        try {
            long a = Timestamp.valueOf(low.trim()).getTime();
            long b = Timestamp.valueOf(high.trim()).getTime();
            double days = (b - a) / 86400000d;
            return days <= 62 ? "DD" : days <= 6 * 366 ? "MM" : "YYYY";
        } catch (RuntimeException ex) {
            return "YYYY";
        }
    }

    // ------------------------------------------------------------------ Liste

    private void rebuild(int keep) {
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (int i = 0; i < COLUMNS.length; i++) {
            boolean num = i == 0 || i == 3 || i == 4;
            cols.add(new ResultCursor.Column(COLUMNS[i], num ? "NUMBER" : "VARCHAR2", num ? Types.NUMERIC : Types.VARCHAR));
        }
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (ColumnProfile c : profile.getColumns()) {
            Long d = c.getDistinct();
            Double nulls = profile.nullPercent(c);
            rows.add(new Cell[] {
                new Cell(String.valueOf(c.getPosition()), Cell.Kind.NUMBER),
                new Cell(c.getName(), Cell.Kind.TEXT),
                new Cell(c.getDataType(), Cell.Kind.TEXT),
                d == null ? Cell.NULL : new Cell(String.valueOf(d), Cell.Kind.NUMBER),
                nulls == null ? Cell.NULL : new Cell(new BigDecimal(nulls).setScale(1, java.math.RoundingMode.HALF_UP).toPlainString(),
                        Cell.Kind.NUMBER),
                text(c.getLow()),
                text(c.getHigh()),
                text(c.histogramLabel()),
                text(c.isCounted() ? "gezählt" : c.getAnalyzed() != null ? "Statistik " + day(c.getAnalyzed()) : null)});
        }
        ResultCursor cursor = ResultCursor.memory(this, cols, rows);
        syncing = true;
        try {
            list.showResult(cursor);
            if (keep >= 0 && keep < rows.size()) {
                list.selectRow(keep);
            }
        } finally {
            syncing = false;
        }
        fitList();
        showSelected();
    }

    /**
     * Die Liste so hoch wie ihre Zeilen, höchstens die halbe Höhe; das Bild
     * behält {@link #MIN_PICTURE}, solange die Liste dabei noch drei Zeilen
     * zeigt (weitere Spalten erreicht man durch Rollen). Nachdem der Nutzer den
     * Teiler gezogen hat, bleibt er, wo er ist.
     */
    private void fitList() {
        int h = split.getHeight() - split.getDividerWidth();
        if (userDivider || h <= 0) {
            return;
        }
        int rowH = list.getTable().getRowHeight();
        int wanted = LIST_EXTRA + Math.max(3, profile.getColumns().size()) * rowH;
        int px = Math.min(wanted, h / 2);
        if (h - px < MIN_PICTURE) {
            px = Math.max(LIST_EXTRA + 3 * rowH, h - MIN_PICTURE);
        }
        double f = Math.max(0.1, Math.min(0.9, px / (double) h));
        fitting = true;
        try {
            split.setDividerPosition(f);
        } finally {
            fitting = false;
        }
    }

    private static Cell text(String s) {
        return s == null ? Cell.NULL : new Cell(s, Cell.Kind.TEXT);
    }

    /** „2026-12-01 09:00:00“ → „01.12.2026“. */
    static String day(String stamp) {
        if (stamp == null || stamp.length() < 10) {
            return stamp;
        }
        return stamp.substring(8, 10) + "." + stamp.substring(5, 7) + "." + stamp.substring(0, 4);
    }

    /** „2026-12-01 09:00:00“ → „01.12.2026 09:00“. */
    static String moment(String stamp) {
        if (stamp == null || stamp.length() < 16) {
            return day(stamp);
        }
        return day(stamp) + " " + stamp.substring(11, 16);
    }

    // ------------------------------------------------------------------ Leiste und Knöpfe

    /** Der Satz rechts in der Leiste: Herkunft der Zahlen und Zeilen. */
    public String infoText() {
        if (problem != null) {
            return problem;
        }
        TableProfile p = profile;
        if (p.isCounted()) {
            Long stat = p.getStatRows();
            Long rows = p.getCountRows();
            return "gezählt " + p.countedTime() + " · " + ColumnPicture.grouped(rows == null ? 0 : rows) + " Zeilen"
                    + (stat != null && rows != null && !stat.equals(rows) ? " (Statistik: " + ColumnPicture.grouped(stat) + ")" : "");
        }
        if (view) {
            return "View: keine Statistik · „Genau zählen“ zählt sie aus";
        }
        if (!p.hasStatistics()) {
            return "Die Tabelle hat keine Statistik · „Genau zählen“ zählt sie aus";
        }
        return "Statistik vom " + moment(p.getStatAnalyzed()) + " · "
                + ColumnPicture.grouped(p.getStatRows() == null ? 0 : p.getStatRows()) + " Zeilen" + (p.isStale() ? " · veraltet" : "");
    }

    private void info() {
        host.info(infoText(), problem != null);
    }

    private void updateButtons() {
        count.setEnabled(!loading && !counting);
        count.setText(profile.isCounted() ? "Neu zählen" : "Genau zählen");
        cancel.setVisible(counting);
        buttons.revalidate();
        buttons.repaint();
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
        buttons.setBackground(OraLook.surface());
        picture.applyTheme();
        if (picture.isShowing() || profile != null) {
            picture.show(profile, selected(), view);
        }
    }
}
