package com.dan.oradev.dba;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.RoundRectangle2D;
import java.math.BigDecimal;
import java.sql.Types;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Timer;

/**
 * Das DBA-Cockpit: Sitzungen, Sperren, Speicher, große und ungültige
 * Objekte, teure Anweisungen. Es liest über die offene Verbindung; wo dem
 * Benutzer die Rechte auf die DBA-Sichten fehlen, zeigt es die eigene Sicht.
 * Es führt selbst nichts Veränderndes aus: Eingriffe gehen als Skript ins Worksheet.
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
    }

    /** Stand eines Abschnitts. */
    private static final class Data {
        List<String[]> rows = new ArrayList<String[]>();
        ResultCursor cursor;
        boolean own;
        String problem;
        boolean loaded;
    }

    private static final long serialVersionUID = 1L;
    private static final int AUTO_MS = 10000;

    private final transient Host host;
    private final transient Map<CockpitSection.Kind, Data> data =
            new EnumMap<CockpitSection.Kind, Data>(CockpitSection.Kind.class);
    private final Gauges gauges = new Gauges();
    private final PillBar pills = new PillBar();
    private final ResultGrid grid = new ResultGrid();
    private final JPanel header = new JPanel(new BorderLayout());
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private final FButton refresh = new FButton("Aktualisieren");
    private final FButton auto = new FButton("Auto: aus");
    private final FButton action = new FButton(" ");
    private final Timer timer;
    private int generation;
    private int pending;
    private String stamp = "";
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
        ghost(action, this::runAction);
        refresh.setToolTipText("Liest alle Abschnitte neu");
        auto.setToolTipText("Liest alle 10 Sekunden neu, solange die Verbindung frei ist");
        buttons.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(buttons, BorderLayout.WEST);
        header.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        header.add(top, BorderLayout.NORTH);
        header.add(gauges, BorderLayout.CENTER);
        header.add(pills, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        timer = new Timer(AUTO_MS, e -> {
            SqlRunner r = host.runner();
            if (isShowing() && pending == 0 && r != null && !r.isBusy()) {
                refresh();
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
        final int gen = ++generation;
        pending = CockpitSection.all().size();
        pills.setInfo("liest …", false);
        for (CockpitSection s : CockpitSection.all()) {
            load(s, r, false, gen);
        }
    }

    private void load(final CockpitSection s, final SqlRunner r, final boolean own, final int gen) {
        r.query(own ? s.getOwnSql() : s.getDbaSql(), 5000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (gen == generation) {
                    finish(s, rows, own, null);
                }
            }

            @Override
            public void failed(OraError error) {
                if (gen != generation) {
                    return;
                }
                boolean rights = error.getCode() == 942 || error.getCode() == 1031;
                if (!own && rights && s.getOwnSql() != null) {
                    load(s, r, true, gen);
                } else if (rights) {
                    finish(s, new ArrayList<String[]>(), true, null);
                } else {
                    finish(s, new ArrayList<String[]>(), own, error.firstLine());
                }
            }
        });
    }

    private void finish(CockpitSection s, List<String[]> rows, boolean own, String problem) {
        Data d = data.get(s.getKind());
        d.rows = rows;
        d.own = own;
        d.problem = problem;
        d.loaded = true;
        d.cursor = cursor(s, rows);
        pending = Math.max(0, pending - 1);
        if (pending == 0) {
            stamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
            host.status("Cockpit: Stand " + stamp);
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
            default:
                break;
        }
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
        } else if (d.own) {
            pills.setInfo("ohne DBA-Rechte: " + s.getOwnNote(), false);
        } else {
            pills.setInfo(d.rows.size() + (d.rows.size() == 1 ? " Zeile" : " Zeilen") + " · Stand " + stamp, false);
        }
        buttons.revalidate();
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
            host.status("Erst eine Zeile im Cockpit wählen.");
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
        repaint();
    }

    private static double num(String v) {
        try {
            return v == null ? Double.NaN : Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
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
