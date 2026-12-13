package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.grid.DataBars;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.ObjectViews;
import com.dan.oradev.profile.ColumnPicture;
import com.dan.oradev.profile.ColumnProfile;
import com.dan.oradev.profile.ProfileSql;
import com.dan.oradev.profile.ProfileView;
import com.dan.oradev.profile.TableProfile;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JTable;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 16: Datenbalken im Grid (Maßstab aus den geladenen
 * Zeilen, Schlüssel ohne Balken, Prozent bis 100, negative Werte links der
 * Null, Schalter im Menü Ansicht) und das Spaltenprofil in der Objektansicht
 * (Statistik sofort, „genau zählen“ in einer Abfrage je 200 Spalten,
 * abbrechbar, Bild der gewählten Spalte). Die Datenbank ist ein
 * Stellvertreter; gegen die echte prüft {@link Phase16Check}.
 */
public final class Phase16SmokeTest {

    private static int passed;
    private static int failed;

    private Phase16SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
    }

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(final UiTask r) throws Exception {
        final Exception[] err = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception ex) {
                err[0] = ex;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test16").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testScales();
        testBarPixels();
        testSql();
        testTableProfile();
        testTimes();
        testCurve();
        testProfileView();
        testCancelAndProblems();
        testObjectView();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        DataBars.setEnabled(true);
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Datenbalken

    private static ResultCursor.Column num(String name) {
        return new ResultCursor.Column(name, "NUMBER", Types.NUMERIC);
    }

    private static Cell n(String v) {
        return v == null ? Cell.NULL : new Cell(v, Cell.Kind.NUMBER);
    }

    /** ID, JAHR, MENGE (mit negativen Werten), ANTEIL_PROZENT, NAME, KURS (ein Wert), QUOTE_PCT (über 100). */
    private static ResultCursor sample() {
        List<ResultCursor.Column> cols = Arrays.asList(num("ID"), num("JAHR"), num("MENGE"), num("ANTEIL_PROZENT"),
                new ResultCursor.Column("NAME", "VARCHAR2", Types.VARCHAR), num("KURS"), num("QUOTE_PCT"));
        List<Cell[]> rows = new ArrayList<Cell[]>();
        String[][] v = {
            {"1", "2024", "-50", "10", "Nord", "3.5", "80"},
            {"2", "2025", "0", "40", "Süd", "3.5", "250"},
            {"3", "2026", "100", null, "West", "3.5", "120"},
            {"4", "2026", "150", "25.5", "Ost", null, "90"}};
        for (String[] r : v) {
            rows.add(new Cell[] {n(r[0]), n(r[1]), n(r[2]), n(r[3]), new Cell(r[4], Cell.Kind.TEXT), n(r[5]), n(r[6])});
        }
        return ResultCursor.memory(Phase16SmokeTest.class, cols, rows);
    }

    private static boolean near(float a, double b) {
        return Math.abs(a - b) < 1e-4;
    }

    private static void testScales() {
        System.out.println("Maßstab der Datenbalken");
        ResultCursor c = sample();
        DataBars bars = new DataBars();
        check("Schlüssel und Jahre bekommen keine Balken, Mengen schon", !DataBars.eligible(c.getColumns().get(0))
                && !DataBars.eligible(c.getColumns().get(1)) && DataBars.eligible(c.getColumns().get(2))
                && !DataBars.eligible(c.getColumns().get(4)) && !DataBars.eligible(num("EDGE_SERIAL"))
                && !DataBars.eligible(num("KUNDE_ID")));
        DataBars.Scale s = bars.scale(c, 2);
        check("Maßstab aus den geladenen Zeilen, mit der Null darin", s != null && s.getLow() == -50 && s.getHigh() == 150
                && !s.isPercent());
        float[] pos = bars.span(c, 2, c.getRow(3)[2]);
        float[] neg = bars.span(c, 2, c.getRow(0)[2]);
        float[] zero = bars.span(c, 2, c.getRow(1)[2]);
        check("Positiver Balken reicht von der Nulllinie bis zum Wert", pos != null && near(pos[0], 0.25) && near(pos[1], 1));
        check("Negativer Balken reicht vom Wert bis zur Nulllinie", neg != null && near(neg[0], 0) && near(neg[1], 0.25));
        check("Null hat einen leeren Balken", zero != null && near(zero[0], 0.25) && near(zero[1], 0.25));
        DataBars.Scale p = bars.scale(c, 3);
        float[] forty = bars.span(c, 3, c.getRow(1)[3]);
        check("Prozentspalte reicht bis 100, NULL ohne Balken", p != null && p.isPercent() && p.getHigh() == 100
                && forty != null && near(forty[1], 0.4) && bars.span(c, 3, c.getRow(2)[3]) == null);
        check("Prozentname mit Werten über 100: Maßstab aus den Werten", DataBars.percentName("QUOTE_PCT")
                && bars.scale(c, 6) != null && !bars.scale(c, 6).isPercent() && bars.scale(c, 6).getHigh() == 250);
        check("Ein einziger Wert gibt keinen Maßstab, Text und Schlüssel auch nicht", bars.scale(c, 5) == null
                && bars.span(c, 4, c.getRow(0)[4]) == null && bars.scale(c, 0) == null);
        ResultCursor other = sample();
        check("Neues Ergebnis, neuer Maßstab", bars.scale(other, 2) != s && bars.scale(other, 2).getHigh() == 150);
    }

    /** Malt die Tabelle eines Grids in ein Bild. */
    private static BufferedImage paint(final ResultGrid grid) throws Exception {
        final BufferedImage[] img = new BufferedImage[1];
        ui(() -> {
            JTable t = grid.getTable();
            t.setSize(t.getPreferredSize());
            img[0] = new BufferedImage(t.getWidth(), t.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img[0].createGraphics();
            t.paint(g);
            g.dispose();
        });
        return img[0];
    }

    /** Spalten (x) einer Zelle, in denen sich zwei Bilder unterscheiden: {erste, letzte} oder {-1, -1}. */
    private static int[] changed(BufferedImage a, BufferedImage b, Rectangle cell) {
        int first = -1;
        int last = -1;
        for (int x = cell.x + 2; x < cell.x + cell.width - 2; x++) {
            for (int y = cell.y + 3; y < cell.y + cell.height - 3; y++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    if (first < 0) {
                        first = x;
                    }
                    last = x;
                    break;
                }
            }
        }
        return new int[] {first, last};
    }

    private static void testBarPixels() throws Exception {
        System.out.println("Datenbalken im Grid");
        final ResultGrid[] grid = new ResultGrid[1];
        ui(() -> {
            grid[0] = new ResultGrid();
            grid[0].showResult(sample());
            grid[0].getTable().clearSelection();
            DataBars.setEnabled(true);
        });
        BufferedImage on = paint(grid[0]);
        ui(() -> DataBars.setEnabled(false));
        BufferedImage off = paint(grid[0]);
        ui(() -> DataBars.setEnabled(true));
        final Rectangle[] r = new Rectangle[6];
        ui(() -> {
            JTable t = grid[0].getTable();
            r[0] = t.getCellRect(3, 3, false);   // MENGE 150
            r[1] = t.getCellRect(0, 3, false);   // MENGE -50
            r[2] = t.getCellRect(3, 1, false);   // ID
            r[3] = t.getCellRect(3, 2, false);   // JAHR
            r[4] = t.getCellRect(1, 4, false);   // ANTEIL 40 %
            r[5] = t.getCellRect(2, 4, false);   // ANTEIL NULL
        });
        int[] pos = changed(on, off, r[0]);
        int[] neg = changed(on, off, r[1]);
        int quarter = r[0].x + r[0].width / 4;
        check("Abgeschaltet malt das Grid keine Balken, eingeschaltet schon", pos[0] >= 0 && neg[0] >= 0);
        check("Der Balken von 150 beginnt an der Nulllinie (ein Viertel der Zelle)",
                Math.abs(pos[0] - quarter) <= 4 && pos[1] >= r[0].x + r[0].width - 8);
        check("Der Balken von −50 liegt links der Nulllinie", neg[0] <= r[1].x + 6 && Math.abs(neg[1] - quarter) <= 4);
        check("ID und JAHR bleiben ohne Balken", changed(on, off, r[2])[0] < 0 && changed(on, off, r[3])[0] < 0);
        int[] pct = changed(on, off, r[4]);
        check("40 % füllt etwa zwei Fünftel der Zelle, NULL nichts", pct[0] >= 0
                && Math.abs(pct[1] - (r[4].x + r[4].width * 0.4)) <= 6 && changed(on, off, r[5])[0] < 0);
        int red = 0;
        for (int x = neg[0]; x <= neg[1]; x++) {
            int rgb = on.getRGB(x, r[1].y + r[1].height / 2);
            if (((rgb >> 16) & 255) > ((rgb >> 8) & 255) + 30) {
                red++;
            }
        }
        check("Negative Balken in der Fehlerfarbe", red > (neg[1] - neg[0]) / 3);
    }

    // ------------------------------------------------------------------ Abfragen

    private static List<ColumnProfile> columns(int count) {
        List<String[]> rows = new ArrayList<String[]>();
        for (int i = 1; i <= count; i++) {
            rows.add(new String[] {"C" + i, "NUMBER", String.valueOf(i), "Y", null, null, "NONE", null, null, null, null,
                null, null});
        }
        TableProfile p = new TableProfile("DEMO", "BREIT");
        p.readColumns(rows);
        return p.getColumns();
    }

    private static void testSql() {
        System.out.println("Abfragen des Profils");
        String cols = ProfileSql.columnsSql("DEMO", "NETWORK_EDGES");
        check("Spalten mit Statistik aus ALL_TAB_COLUMNS, Grenzen als Text und als Hex", cols.contains("FROM all_tab_columns WHERE owner = 'DEMO'")
                && cols.contains("UTL_RAW.CAST_TO_NUMBER(low_value)") && cols.contains("RAWTOHEX(high_value)")
                && cols.contains("'NLS_NUMERIC_CHARACTERS=''.,'''") && cols.endsWith("ORDER BY column_id"));
        check("Tabellenstatistik und Histogramme lesen nur das Dictionary",
                ProfileSql.tableSql("DEMO", "T").contains("all_tab_statistics") && ProfileSql.tableSql("DEMO", "T").contains("'TABLE'")
                && ProfileSql.histogramSql("DEMO", "T").contains("'FREQUENCY', 'TOP-FREQUENCY', 'HYBRID'")
                && ProfileSql.histogramSql("DEMO", "T").contains("TO_DATE(TRUNC(h.endpoint_value), 'J')"));
        TableProfile t = new TableProfile("DEMO", "MIX");
        t.readColumns(Arrays.asList(
            new String[] {"ID", "NUMBER", "1", "N", null, null, "NONE", null, null, null, null, null, null},
            new String[] {"NAME", "NVARCHAR2", "2", "Y", null, null, "NONE", null, null, null, null, null, null},
            new String[] {"NOTIZ", "LONG", "3", "Y", null, null, "NONE", null, null, null, null, null, null},
            new String[] {"TEXT", "CLOB", "4", "Y", null, null, "NONE", null, null, null, null, null, null},
            new String[] {"AM", "TIMESTAMP(6)", "5", "Y", null, null, "NONE", null, null, null, null, null, null},
            new String[] {"KEY", "RAW", "6", "Y", null, null, "NONE", null, null, null, null, null, null}));
        List<String> one = ProfileSql.countSql("DEMO", "MIX", t.getColumns());
        String q = one.get(0);
        check("„Genau zählen“: eine Abfrage, LONG fehlt, CLOB nur ohne NULL gezählt", one.size() == 1
                && q.startsWith("SELECT COUNT(*), COUNT(CASE WHEN PROFIL_T.\"ID\" IS NOT NULL THEN 1 END), COUNT(DISTINCT PROFIL_T.\"ID\")")
                && !q.contains("NOTIZ") && q.contains("COUNT(CASE WHEN PROFIL_T.\"TEXT\" IS NOT NULL THEN 1 END)")
                && !q.contains("MIN(PROFIL_T.\"TEXT\")") && q.endsWith("FROM \"DEMO\".\"MIX\" PROFIL_T"));
        check("Zahlen mit Punkt, Zeitpunkte als Text, NVARCHAR2 über TO_CHAR, RAW als Hex",
                q.contains("TO_CHAR(MIN(PROFIL_T.\"ID\"), 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''')")
                && q.contains("TO_CHAR(MAX(PROFIL_T.\"AM\"), 'YYYY-MM-DD HH24:MI:SS')")
                && q.contains("TO_CHAR(MIN(PROFIL_T.\"NAME\"))") && q.contains("RAWTOHEX(MAX(PROFIL_T.\"KEY\"))"));
        List<String> wide = ProfileSql.countSql("DEMO", "BREIT", columns(450));
        check("450 Spalten: drei Abfragen zu 200, 200 und 50 Spalten", wide.size() == 3
                && wide.get(0).contains("\"C200\"") && !wide.get(0).contains("\"C201\"") && wide.get(1).contains("\"C201\"")
                && wide.get(2).contains("\"C450\"") && wide.get(2).startsWith("SELECT COUNT(*), COUNT(CASE WHEN PROFIL_T.\"C401\""));
        ColumnProfile id = t.getColumns().get(0);
        check("Häufigste Werte: höchstens zwölf, häufigste zuerst", ProfileSql.topSql("DEMO", "MIX", id).endsWith("WHERE ROWNUM <= 12")
                && ProfileSql.topSql("DEMO", "MIX", id).contains("ORDER BY 2 DESC, 1"));
        check("Klassen mit negativer Untergrenze in Klammern", ProfileSql.binsSql("DEMO", "MIX", id,
                new java.math.BigDecimal("-50"), new java.math.BigDecimal("25")).startsWith(
                "SELECT FLOOR((PROFIL_T.\"ID\" - (-50)) / 25) k, COUNT(*) n FROM \"DEMO\".\"MIX\" PROFIL_T"));
        check("Zeitabschnitte je Monat", ProfileSql.timeSql("DEMO", "MIX", t.getColumns().get(4), "MM").startsWith(
                "SELECT TO_CHAR(TRUNC(PROFIL_T.\"AM\", 'MM'), 'YYYY-MM') k"));
    }

    // ------------------------------------------------------------------ Antworten lesen

    private static void testTableProfile() {
        System.out.println("Statistik und Zählung lesen");
        TableProfile p = new TableProfile("DEMO", "NETWORK_EDGES");
        p.readColumns(Arrays.asList(
            new String[] {"EDGE_ID", "NUMBER", "1", "N", "250", "0", "NONE", "250", "2026-12-01 09:00:00", "1", "250", "C102", "C20333"},
            new String[] {"STREET", "VARCHAR2", "2", "Y", "3", "50", "FREQUENCY", "200", "2026-12-01 09:00:00", "A", "C", "41", "43"},
            new String[] {"ART", "VARCHAR2", "3", "Y", "40", "0", "HYBRID", "250", "2026-12-01 09:00:00", "a", "z", "61", "7A"},
            new String[] {"AM", "DATE", "4", "Y", "200", "0", "NONE", "250", "2026-12-01 09:00:00", null, null,
                "787C0101010101", "787E0C0C130101"},
            new String[] {"KEY", "RAW", "5", "Y", "5", "0", "NONE", "250", null, null, null, "00FF", "FF00"}));
        p.readTable(Collections.singletonList(new String[] {"250", "2026-12-01 09:00:00", "YES"}));
        ColumnProfile am = p.column("AM");
        check("Spalten, Arten und Statistik gelesen", p.getColumns().size() == 5 && p.getStatRows() == 250 && p.isStale()
                && p.hasStatistics() && p.column("EDGE_ID").isKeyLike() && p.column("STREET").getKind() == ColumnProfile.Kind.TEXT
                && am.getKind() == ColumnProfile.Kind.DATUM && p.column("KEY").getKind() == ColumnProfile.Kind.ROH);
        check("Datum aus der inneren Form: kleinster und größter Wert", "2024-01-01 00:00:00".equals(am.getLow())
                && "2026-12-12 18:00:00".equals(am.getHigh()) && "00FF".equals(p.column("KEY").getLow()));
        check("Innere Form: Unsinn und vor Christus ergeben nichts", TableProfile.decodeTime("787C0D01010101") == null
                && TableProfile.decodeTime("63630101010101") == null && TableProfile.decodeTime(null) == null
                && "2026-02-28 23:59:59".equals(TableProfile.decodeTime("787E021C183C3C00000000")));
        check("NULL-Anteil aus der Statistik", Math.abs(p.nullPercent(p.column("STREET")) - 20) < 1e-9
                && p.nullPercent(p.column("EDGE_ID")) == 0 && p.column("EDGE_ID").histogramLabel().equals("keins")
                && p.column("STREET").histogramLabel().equals("Häufigkeiten"));
        p.readHistograms(Arrays.asList(
            new String[] {"STREET", "40", "A", "0", "FREQUENCY"},
            new String[] {"STREET", "140", "B", "0", "FREQUENCY"},
            new String[] {"STREET", "200", "C", "0", "FREQUENCY"},
            new String[] {"ART", "100", "f", "30", "HYBRID"},
            new String[] {"ART", "250", "z", "80", "HYBRID"}));
        List<String[]> st = p.column("STREET").getStatTop();
        check("Häufigkeiten aus den Endpunkten, auf die Zeilen mit Wert hochgerechnet", st.size() == 3
                && st.get(0)[0].equals("B") && st.get(0)[1].equals("100") && st.get(1)[0].equals("C") && st.get(1)[1].equals("60")
                && st.get(2)[1].equals("40"));
        List<String[]> hy = p.column("ART").getStatTop();
        check("Hybrid: Wiederholungen der Endpunkte", hy.size() == 2 && hy.get(0)[0].equals("z") && hy.get(0)[1].equals("80")
                && hy.get(1)[1].equals("30"));

        // 450 Zahlenspalten: je Spalte i nicht NULL i, verschieden i/2, kleinster −i, größter i
        TableProfile wide = new TableProfile("DEMO", "BREIT");
        List<String[]> rows = new ArrayList<String[]>();
        for (int i = 1; i <= 450; i++) {
            rows.add(new String[] {"C" + i, "NUMBER", String.valueOf(i), "Y", null, null, "NONE", null, null, null, null, null, null});
        }
        wide.readColumns(rows);
        List<String[]> answers = new ArrayList<String[]>();
        for (int from = 1; from <= 450; from += 200) {
            int to = Math.min(450, from + 199);
            List<String> a = new ArrayList<String>();
            a.add("1000");
            for (int i = from; i <= to; i++) {
                a.addAll(Arrays.asList(String.valueOf(i), String.valueOf(i / 2), String.valueOf(-i), String.valueOf(i)));
            }
            answers.add(a.toArray(new String[0]));
        }
        wide.readCounts(answers);
        ColumnProfile c201 = wide.column("C201");
        ColumnProfile c450 = wide.column("C450");
        check("Antworten mehrerer Zählabfragen landen bei der richtigen Spalte", wide.isCounted() && wide.getCountRows() == 1000
                && wide.column("C200").getCountNonNull() == 200 && c201.getCountNonNull() == 201 && c201.getCountDistinct() == 100
                && "-201".equals(c201.getLow()) && c450.getCountNonNull() == 450 && "450".equals(c450.getHigh()));
        check("Gezählt gilt vor der Statistik; NULL-Anteil aus der Zählung", Math.abs(wide.nullPercent(c450) - 55) < 1e-9
                && c450.isCounted() && wide.countedTime() != null && wide.getRows() == 1000);
    }

    private static void testTimes() throws Exception {
        System.out.println("Zeitabschnitte");
        List<String[]> months = ColumnPicture.fillTime(Arrays.asList(new String[] {"2024-11", "3"}, new String[] {"2025-02", "5"}), "MM");
        check("Monate ohne Zeilen werden mit 0 ergänzt", months.size() == 4 && months.get(1)[0].equals("2024-12")
                && months.get(1)[1].equals("0") && months.get(3)[1].equals("5"));
        List<String[]> days = ColumnPicture.fillTime(Arrays.asList(new String[] {"2024-02-28", "1"}, new String[] {"2024-03-01", "2"}), "DD");
        check("Tage über den Schalttag", days.size() == 3 && days.get(1)[0].equals("2024-02-29"));
        List<String[]> wild = Arrays.asList(new String[] {"0001", "1"}, new String[] {"9999", "2"});
        check("Zu lange Spannen bleiben, wie sie sind", ColumnPicture.fillTime(wild, "YYYY") == wild);
        check("Beschriftung: Tag, Monat, Jahr", ColumnPicture.timeLabel("2024-01-05", "DD").equals("05.01.24")
                && ColumnPicture.timeLabel("2025-03", "MM").equals("Mär 2025") && ColumnPicture.timeLabel("2024", "YYYY").equals("2024"));
    }

    /** Grüne Pixel der Kurve unterhalb der Nulllinie (mehr als zwei Pixel darunter). */
    private static int belowZero(final boolean clamp) throws Exception {
        final int[] out = new int[1];
        ui(() -> {
            com.dan.fcurvelinechart.FCurveLineChart chart = new com.dan.fcurvelinechart.FCurveLineChart();
            chart.setShowLegend(false);
            chart.setShowGrid(false);
            chart.setClampToZero(clamp);
            com.dan.fcurvelinechart.DefaultCurveLineChartModel m = new com.dan.fcurvelinechart.DefaultCurveLineChartModel();
            m.setCategories("a", "b", "c", "d", "e", "f");
            java.awt.Color green = new java.awt.Color(0, 255, 0);
            com.dan.fcurvelinechart.FCurveSeries s = new com.dan.fcurvelinechart.FCurveSeries("n",
                    new double[] {2, 0, 40, 0, 0, 30}, green, green);
            s.setFillArea(false);
            m.addSeries(s);
            chart.setModel(m);
            chart.setSize(600, 260);
            chart.finishAnimation();
            BufferedImage img = new BufferedImage(600, 260, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            chart.paint(g);
            g.dispose();
            int zero = chart.getZeroLineY();
            for (int y = zero + 3; y < 250; y++) {
                for (int x = 0; x < 600; x++) {
                    int rgb = img.getRGB(x, y);
                    if (((rgb >> 8) & 255) > 180 && ((rgb >> 16) & 255) < 90 && (rgb & 255) < 90) {
                        out[0]++;
                    }
                }
            }
        });
        return out[0];
    }

    private static void testCurve() throws Exception {
        System.out.println("Kurve");
        int free = belowZero(false);
        int clamped = belowZero(true);
        check("Ohne Begrenzung schwingt der Spline unter die Nulllinie (" + free + " Pixel)", free > 20);
        check("FCurveLineChart: Reihen ohne negative Werte bleiben über der Nulllinie (Standard)", clamped == 0
                && new com.dan.fcurvelinechart.FCurveLineChart().isClampToZero());
    }

    // ------------------------------------------------------------------ Profil-Ansicht

    private static final class Host implements ProfileView.Host {
        volatile String info = "";
        volatile boolean error;
        volatile String status = "";

        @Override
        public void info(String text, boolean err) {
            info = text;
            error = err;
        }

        @Override
        public void status(String text) {
            status = text;
        }
    }

    private static final class Rig {
        final FakeDb db = new FakeDb();
        final SqlRunner runner;
        final ConnectionManager mgr;
        final OraSession session;

        Rig() throws Exception {
            mgr = new ConnectionManager((url, props) -> db.connection());
            session = mgr.open(profile("DEMO lokal", "demo"), "x".toCharArray());
            runner = new SqlRunner(session);
        }

        int counts() {
            int n = 0;
            synchronized (db.executed) {
                for (String s : db.executed) {
                    if (s.contains(" PROFIL_T")) {
                        n++;
                    }
                }
            }
            return n;
        }

        void close() {
            runner.shutdown();
            mgr.close(session);
        }
    }

    private static ProfileView view(final Rig rig, final String table, final boolean isView, final Host host) throws Exception {
        final ProfileView[] v = new ProfileView[1];
        ui(() -> {
            v[0] = new ProfileView("DEMO", table, isView, rig.runner, host);
            v[0].setSize(1100, 680);
            v[0].doLayout();
            v[0].load();
        });
        waitFor(() -> !v[0].isLoading(), 4000);
        return v[0];
    }

    private static double sum(double[] v) {
        double s = 0;
        for (double d : v) {
            s += d;
        }
        return s;
    }

    private static void testProfileView() throws Exception {
        System.out.println("Spaltenprofil");
        final Rig rig = new Rig();
        final Host host = new Host();
        final ProfileView v = view(rig, "NETWORK_EDGES", false, host);
        final TableProfile p = v.getProfile();
        ui(() -> {
            check("Statistik sofort: fünf Spalten, 250 Zeilen, ohne zu zählen", p.getColumns().size() == 5
                    && v.getList().getResult().getRowCount() == 5 && rig.counts() == 0
                    && host.info.equals("Statistik vom 01.12.2026 09:00 · 250 Zeilen") && !host.error);
            ResultCursor list = v.getList().getResult();
            check("Liste: Nr, Spalte, Typ, Verschieden, NULL %, Kleinster, Größter, Histogramm, Quelle",
                    list.getColumns().size() == 9 && list.getColumns().get(4).getName().equals("NULL %")
                    && list.getRow(2)[4].getText().equals("4.0") && list.getRow(3)[5].getText().equals("2024-01-01 00:00:00")
                    && list.getRow(1)[7].getText().equals("Häufigkeiten") && list.getRow(0)[8].getText().equals("Statistik 01.12.2026")
                    && list.getRow(4)[3].getKind() == Cell.Kind.NULL);
            check("Verschieden und NULL % bekommen Datenbalken, NULL % bis 100", DataBars.eligible(list.getColumns().get(3))
                    && v.getList().getDataBars().scale(list, 4) != null && v.getList().getDataBars().scale(list, 4).isPercent()
                    && v.getList().getDataBars().scale(list, 0) == null);
            ColumnPicture pic = v.getPicture();
            pic.settle();
            check("Gewählt ist die erste Spalte, die kein Schlüssel ist; ihr Bild schätzt aus dem Histogramm",
                    v.getSelectedColumn() == p.column("STREET_NAME") && pic.getMode() == ColumnPicture.Mode.BALKEN
                    && pic.getBars().getModel().getCategoryNames().length == 8 && pic.getSource().startsWith("geschätzt")
                    && pic.getBars().getModel().getCategoryNames()[0].equals("Strandallee")
                    && pic.getFacts().startsWith("8 verschiedene · NULL 0 %"));
            v.selectColumn(2);
            check("Ohne Histogramm sagt das Bild, was „genau zählen“ bringt", pic.getMode() == ColumnPicture.Mode.HINWEIS
                    && pic.getNote().contains("kein Histogramm") && pic.getFacts().contains("12.5 … 1980.75"));
            check("Die Liste ist so hoch wie ihre Zeilen, das Bild bekommt den Rest", v.getSplit().getDividerPosition() < 0.45);
            v.getCountButton().doClick();
            check("Während des Zählens: Knopf gesperrt, Abbrechen sichtbar", v.isCounting() && !v.getCountButton().isEnabled()
                    && v.getCancelButton().isVisible() && host.info.startsWith("zählt alle Spalten"));
        });
        check("Gezählt: 252 Zeilen, in einer Abfrage", waitFor(() -> p.isCounted() && !v.isCounting(), 4000)
                && rig.counts() >= 1 && host.info.matches("gezählt \\d\\d:\\d\\d · 252 Zeilen \\(Statistik: 250\\)")
                && host.status.equals("NETWORK_EDGES: 252 Zeilen gezählt"));
        check("Die gewählte Zahlenspalte zählt die Datenbank in Klassen: Histogramm", waitFor(
                () -> v.getPicture().getMode() == ColumnPicture.Mode.HISTOGRAMM, 4000)
                && sum(p.column("LENGTH_METERS").getBinCounts()) == 241
                && p.column("LENGTH_METERS").getEdges().length == p.column("LENGTH_METERS").getBinCounts().length + 1
                && rig.counts() == 2);
        ui(() -> {
            ResultCursor list = v.getList().getResult();
            check("Liste nach dem Zählen: Quelle „gezählt“, NULL-Anteil aus der Zählung", list.getRow(0)[8].getText().equals("gezählt")
                    && list.getRow(2)[4].getText().equals("4.4") && list.getRow(2)[3].getText().equals("232")
                    && v.getCountButton().getText().equals("Neu zählen") && !v.getCancelButton().isVisible()
                    && v.getSelectedColumn() == p.column("LENGTH_METERS"));
            v.selectColumn(3);
        });
        check("Datum mit drei Jahren: Zeilen je Monat als Verlauf, Lücke mit 0", waitFor(
                () -> v.getPicture().getMode() == ColumnPicture.Mode.VERLAUF, 4000)
                && p.column("ANGELEGT").getTop().size() == 36 && p.column("ANGELEGT").getTop().get(14)[0].equals("2025-03")
                && p.column("ANGELEGT").getTop().get(14)[1].equals("0") && "MM".equals(p.column("ANGELEGT").getTimeUnit())
                && v.getPicture().getCurve().getModel().getCategories().get(0).equals("Jan 2024"));
        ui(() -> v.selectColumn(1));
        check("Text: die häufigsten Werte, gezählt", waitFor(() -> v.getPicture().getMode() == ColumnPicture.Mode.BALKEN
                && p.column("STREET_NAME").isDetailed(), 4000)
                && v.getPicture().getBars().getModel().getCategoryNames()[0].equals("Strandallee")
                && v.getPicture().getBars().getModel().getDatasets().get(0).getValues()[0] == 51
                && v.getPicture().getSource().startsWith("gezählt"));
        final int counted = rig.counts();
        ui(() -> {
            v.selectColumn(2);
            v.selectColumn(1);
            check("Schon gezählte Einzelheiten werden nicht neu abgefragt", rig.counts() == counted
                    && v.getPicture().getMode() == ColumnPicture.Mode.BALKEN);
            v.selectColumn(4);
            check("Geometrie: nur der Anteil NULL", v.getPicture().getMode() == ColumnPicture.Mode.HINWEIS
                    && v.getPicture().getNote().contains("SDO_GEOMETRY") && rig.counts() == counted);
            v.selectColumn(0);
        });
        check("Ein Schlüssel mit vielen Werten zählt seine Klassen", waitFor(() -> !v.isDetailLoading()
                && p.column("EDGE_ID").isDetailed(), 4000));
        ui(() -> v.load());
        check("Neu laden: wieder die Statistik, nichts mehr gezählt", waitFor(() -> !v.isLoading(), 4000)
                && !v.getProfile().isCounted() && v.getProfile() != p && host.info.startsWith("Statistik vom")
                && v.getCountButton().getText().equals("Genau zählen"));
        rig.close();
    }

    private static void testCancelAndProblems() throws Exception {
        System.out.println("Abbrechen, Views, Fehler");
        final Rig rig = new Rig();
        final Host host = new Host();
        final ProfileView v = view(rig, "SLEEP_TAB", false, host);
        ui(() -> v.count());
        check("Zählen hängt …", waitFor(() -> v.isCounting() && rig.db.executed.toString().contains("SLEEP_TAB\" PROFIL_T"), 4000));
        ui(() -> v.getCancelButton().doClick());
        check("… und lässt sich abbrechen; die Statistik bleibt", waitFor(() -> !v.isCounting(), 4000)
                && !v.getProfile().isCounted() && host.status.equals("SLEEP_TAB: Zählen abgebrochen")
                && host.info.startsWith("Statistik vom") && !host.error && v.getCountButton().isEnabled());

        final ProfileView quick = view(rig, "NETWORK_EDGES", false, host);
        final int before = rig.counts();
        final java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
        ui(() -> {
            // die Sitzung ist noch beschäftigt: Das Zählen steht dahinter an, als es abgebrochen wird
            rig.runner.work((con, watch) -> busy.await(4, java.util.concurrent.TimeUnit.SECONDS), false,
                    new SqlRunner.WorkCallback<Boolean>() {
                        @Override
                        public void done(Boolean value) { }

                        @Override
                        public void failed(com.dan.oradev.sql.OraError error) { }
                    });
            quick.count();
            quick.cancel();
        });
        busy.countDown();
        check("Abbrechen, während das Zählen noch ansteht: Es wird gar nicht erst gezählt", waitFor(() -> !quick.isCounting(), 4000)
                && !quick.getProfile().isCounted() && rig.counts() == before
                && host.status.equals("NETWORK_EDGES: Zählen abgebrochen"));

        rig.db.profileStale = true;
        final ProfileView stale = view(rig, "NETWORK_EDGES", false, host);
        check("Veraltete Statistik steht dabei", host.info.endsWith("250 Zeilen · veraltet") && stale.getProfile().isStale());

        rig.db.profileStats = false;
        final ProfileView vv = view(rig, "V_TEMPO30", true, host);
        ui(() -> {
            vv.selectColumn(1);
            check("View: keine Statistik, das Bild verweist auf „genau zählen“", host.info.startsWith("View: keine Statistik")
                    && vv.getPicture().getNote().startsWith("Views haben keine Statistik")
                    && vv.getList().getResult().getRow(1)[3].getKind() == Cell.Kind.NULL);
        });
        final ProfileView none = view(rig, "NETWORK_EDGES", false, host);
        check("Tabelle ohne Statistik", host.info.startsWith("Die Tabelle hat keine Statistik") && !none.getProfile().hasStatistics());
        ui(() -> none.count());
        check("Zählen geht auch ohne Statistik", waitFor(() -> none.getProfile().isCounted(), 4000)
                && host.info.matches("gezählt \\d\\d:\\d\\d · 252 Zeilen"));

        final ProfileView bad = view(rig, "FEHLER_TAB", false, host);
        check("Fehler beim Lesen: im Infofeld und im Bild", host.error && host.info.startsWith("ORA-00942")
                && bad.getProblem() != null && bad.getPicture().getNote().startsWith("ORA-00942")
                && bad.getProfile().getColumns().isEmpty());
        rig.close();
    }

    // ------------------------------------------------------------------ Objektansicht

    private static final class Status implements ObjectView.Host {
        String last = "";

        @Override
        public void status(String text) {
            last = text;
        }
    }

    private static void testObjectView() throws Exception {
        System.out.println("Objektansicht");
        final Rig rig = new Rig();
        final String id = rig.session.getProfile().getId();
        final DockPane[] dock = new DockPane[1];
        final ObjectViews[] views = new ObjectViews[1];
        final ObjectView[] ov = new ObjectView[2];
        final Status status = new Status();
        ui(() -> {
            dock[0] = new DockPane();
            dock[0].setSize(1200, 700);
            views[0] = new ObjectViews(dock[0], rig.mgr, profileId -> profileId.equals(id) ? rig.runner : null, status);
            ov[0] = views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "TABLE", "NETWORK_EDGES"));
            ov[1] = views[0].open(new CatalogNode(CatalogNode.Kind.OBJECT, id, "DEMO", "PACKAGE", "OGP_API"));
            check("Tabelle hat „Profil“ hinter „Daten“, ein Package keins", ov[0].getPills().getLabel(2).equals("Profil")
                    && ov[0].getProfileView() != null && ov[1].getProfileView() == null);
        });
        // erst die Abschnitte abwarten, die beim Öffnen laden (Spalten, Quelltext); sonst zählt ein später Start mit
        waitFor(() -> rig.db.executed.toString().contains("all_source") && rig.db.executed.toString().contains("all_tab_columns c"),
                4000);
        final int before = rig.db.executed.size();
        check("Das Profil liest erst, wenn man es wählt", waitFor(() -> rig.db.executed.size() == before, 500)
                && !rig.db.executed.toString().contains("all_tab_histograms"));
        ui(() -> ov[0].select("Profil"));
        check("Profil gewählt: Statistik im Infofeld der Objektansicht", waitFor(
                () -> ov[0].getPills().getInfo().startsWith("Statistik vom 01.12.2026"), 4000)
                && ov[0].getProfileView().getProfile().getColumns().size() == 5);
        ui(() -> ov[0].getProfileView().getCountButton().doClick());
        check("„Genau zählen“ meldet sich im Infofeld und in der Statuszeile", waitFor(
                () -> ov[0].getPills().getInfo().startsWith("gezählt"), 4000)
                && status.last.equals("NETWORK_EDGES: 252 Zeilen gezählt"));
        ui(() -> ov[0].refresh());
        check("„Neu laden“ liest das Profil neu", waitFor(() -> ov[0].getPills().getInfo().startsWith("Statistik vom")
                && !ov[0].getProfileView().getProfile().isCounted(), 4000));
        rig.close();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void shot(Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(2500);
            SwingUtilities.invokeAndWait(() -> {
                Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw16-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final File sf = new File(home, "mw16.properties");
        final MainWindow[] w = new MainWindow[1];
        final Settings first = new Settings(sf);
        first.putDouble("dock.bottom", 0.8);   // die Mitte groß, wie man es für das Profil einstellt
        ui(() -> {
            w[0] = new MainWindow(first, store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
            check("Befehl „Datenbalken im Grid“ im Menü Ansicht, eingeschaltet, ohne Tastenkonflikt",
                    w[0].getBefehle().finde("view.databars") != null && DataBars.isEnabled()
                    && w[0].getBefehle().tastenFehler().isEmpty());
        });
        cm.open(demo, "x".toCharArray());
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM gen_12;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> w[0].getSheets().getResultView().getResult() != null
                && w[0].getSheets().getResultView().getResult().getRowCount() == 12, 4000);
        shot(w[0].getFrame().getRootPane(), "datenbalken");
        ui(() -> {
            w[0].openObject(new CatalogNode(CatalogNode.Kind.OBJECT, demo.getId(), "DEMO", "TABLE", "NETWORK_EDGES"));
            w[0].getObjects().getActive().select("Profil");
        });
        final ObjectView ov = w[0].getObjects().getActive();
        check("Profil in der Objektansicht des Hauptfensters", waitFor(
                () -> ov.getPills().getInfo().startsWith("Statistik vom"), 4000) && ov.getProfileView().isShowing());
        shot(w[0].getFrame().getRootPane(), "profil_statistik");
        ui(() -> ov.getProfileView().count());
        waitFor(() -> ov.getProfileView().getProfile().isCounted(), 4000);
        ui(() -> ov.getProfileView().selectColumn(2));
        waitFor(() -> ov.getProfileView().getPicture().getMode() == ColumnPicture.Mode.HISTOGRAMM, 4000);
        shot(w[0].getFrame().getRootPane(), "profil");
        ui(() -> ov.getProfileView().selectColumn(3));
        waitFor(() -> ov.getProfileView().getPicture().getMode() == ColumnPicture.Mode.VERLAUF, 4000);
        shot(w[0].getFrame().getRootPane(), "profil_datum");
        ui(() -> {
            w[0].getBefehle().finde("view.databars").ausfuehren();
            check("Der Schalter nimmt die Balken aus allen Grids", !DataBars.isEnabled());
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Beim Beenden gemerkt: Datenbalken aus", saved.contains("grid.datenbalken=0"));
        ui(() -> {
            w[0].getFrame().dispose();
            DataBars.setEnabled(true);
        });
        final MainWindow[] w2 = new MainWindow[1];
        ui(() -> {
            w2[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            check("Beim nächsten Start sind die Balken aus wie zuletzt", !DataBars.isEnabled());
            w2[0].getBefehle().finde("view.databars").ausfuehren();
            w2[0].shutdown();
            w2[0].getFrame().dispose();
        });
        String again = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Wieder eingeschaltet und gemerkt", DataBars.isEnabled() && again.contains("grid.datenbalken=1"));
    }
}
