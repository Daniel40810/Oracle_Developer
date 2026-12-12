package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.profile.SchemaBuoys;
import com.dan.oradev.profile.SchemaProfile;
import com.dan.oradev.profile.SchemaProfileView;
import com.dan.oradev.profile.SchemaSql;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 17 gegen die echte Datenbank dieses Rechners: Liest das
 * Schema-Profil des eigenen Schemas dieselben Tabellen, Zeilen, Zustände und
 * Spaltenzahlen wie unabhängige Abfragen auf {@code USER_TABLES},
 * {@code USER_TAB_STATISTICS} und {@code USER_TAB_COLUMNS}? Stimmen die
 * NULL-Anteile mit einer Nachrechnung im Programm überein? Schwimmen die
 * richtigen Tabellen, entsteht das Skript für die richtigen (ohne es
 * auszuführen), und lässt sich ein fremdes Schema lesen?
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines gespeicherten
 * Verbindungsprofils; ohne Angabe nimmt er DB02, wenn es das gibt, sonst fragt er.</p>
 */
public final class Phase17Check {

    private static final String PREFERRED = "DB02";

    private static int passed;
    private static int failed;

    private static ConnectionManager manager = new ConnectionManager();

    private Phase17Check() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
    }

    private interface Cond {
        boolean ok();
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        Thema.LABOR.anwenden();
        OraSession session = connect(args);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        SqlRunner runner = new SqlRunner(session);
        try {
            String owner = session.getCurrentSchema();
            SchemaProfileView v = own(runner, session.getProfile().getId(), owner);
            if (v != null && !v.getProfile().getTables().isEmpty()) {
                compare(runner, v);
                picture(v);
                script(v);
            }
            foreign(runner, session.getProfile().getId(), owner);
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
            runner.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Abfragen

    /** Ergebnis einer Abfrage oder ihr Fehler. */
    private static final class Answer {
        List<String[]> rows;
        String error;
    }

    private static Answer query(SqlRunner runner, String sql, int max) throws Exception {
        final Answer a = new Answer();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query(sql, max, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                a.rows = rows;
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                a.error = error.firstLine();
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 300000)) {
            a.error = "keine Antwort nach fünf Minuten";
        }
        return a;
    }

    private static boolean same(Long a, String b) {
        if (a == null || b == null) {
            return a == null && (b == null || b.trim().isEmpty());
        }
        try {
            return new BigDecimal(b.trim()).longValue() == a.longValue();
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static Double num(String s) {
        try {
            return s == null ? null : Double.valueOf(s.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void lay(Component c) {
        if (c instanceof Container) {
            ((Container) c).doLayout();
            for (Component k : ((Container) c).getComponents()) {
                lay(k);
            }
        }
    }

    // ------------------------------------------------------------------ Schema-Profil

    private static final class Host implements SchemaProfileView.Host {
        volatile String status = "";
        volatile String script;
        volatile String opened;

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            script = sql;          // nur aufheben: ausgeführt wird hier nichts
        }

        @Override
        public void openTable(String profileId, String owner, String table) {
            opened = owner + "." + table;
        }
    }

    private static final Host HOST = new Host();

    private static SchemaProfileView open(SqlRunner runner, String profileId, String owner, Host host) throws Exception {
        final SchemaProfileView[] v = new SchemaProfileView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new SchemaProfileView(profileId, owner, runner, host);
            v[0].setSize(1300, 820);
            lay(v[0]);
            v[0].load();
        });
        waitFor(() -> !v[0].isLoading(), 300000);
        SwingUtilities.invokeAndWait(() -> lay(v[0]));
        return v[0];
    }

    private static SchemaProfileView own(SqlRunner runner, String profileId, String owner) throws Exception {
        System.out.println("Eigenes Schema " + owner);
        long t0 = System.currentTimeMillis();
        SchemaProfileView v = open(runner, profileId, owner, HOST);
        SchemaProfile p = v.getProfile();
        check("Gelesen in " + (System.currentTimeMillis() - t0) / 1000.0 + " s: " + v.getInfo(),
                v.getProblem() == null && !v.isLoading());
        if (p.getTables().isEmpty()) {
            note("das Schema hat keine Tabellen; weiter mit einem fremden Schema");
        }
        return v;
    }

    private static void compare(SqlRunner runner, SchemaProfileView v) throws Exception {
        System.out.println("Gegenprobe je Tabelle");
        SchemaProfile p = v.getProfile();
        Answer tables = query(runner, "SELECT t.table_name, t.num_rows, s.stale_stats, s.stattype_locked,"
                + " TO_CHAR(t.last_analyzed, 'YYYY-MM-DD HH24:MI:SS')"
                + " FROM user_tables t LEFT JOIN user_tab_statistics s ON s.table_name = t.table_name AND s.object_type = 'TABLE'"
                + " WHERE t.temporary = 'N' AND t.nested = 'NO' AND t.secondary = 'N' AND t.dropped = 'NO'"
                + " AND (t.iot_type IS NULL OR t.iot_type = 'IOT')"
                + " AND t.table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND t.table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " ORDER BY t.table_name", 100000);
        if (tables.error != null) {
            check("USER_TABLES lesen: " + tables.error, false);
            return;
        }
        boolean names = tables.rows.size() == p.getTables().size();
        StringBuilder odd = new StringBuilder();
        for (int i = 0; names && i < tables.rows.size(); i++) {
            String[] r = tables.rows.get(i);
            SchemaProfile.Table t = p.getTables().get(i);
            names &= r[0].equals(t.getName());
            boolean stale = "YES".equals(r[2]);
            SchemaProfile.State want = r[4] == null ? SchemaProfile.State.KEINE
                    : stale ? SchemaProfile.State.VERALTET : SchemaProfile.State.AKTUELL;
            boolean ok = same(t.getRows(), r[4] == null ? null : r[1]) && t.getState() == want
                    && t.isLocked() == (r[3] != null && !r[3].trim().isEmpty());
            if (!ok && odd.length() < 400) {
                odd.append(' ').append(t.getName()).append(": ").append(t.getRows()).append('/').append(t.getState())
                        .append(" statt ").append(r[1]).append('/').append(want);
            }
        }
        check("Dieselben " + tables.rows.size() + " Tabellen in derselben Reihenfolge wie USER_TABLES", names);
        check("Zeilen, Zustand und Sperre der Statistik je Tabelle wie USER_TABLES/USER_TAB_STATISTICS" + odd, names && odd.length() == 0);

        // Spalten und NULL-Anteile im Programm nachgerechnet
        Answer cols = query(runner, "SELECT c.table_name, c.num_nulls, c.last_analyzed, t.num_rows FROM user_tab_columns c"
                + " JOIN user_tables t ON t.table_name = c.table_name ORDER BY c.table_name, c.column_id", 1000000);
        if (cols.error != null) {
            check("USER_TAB_COLUMNS lesen: " + cols.error, false);
            return;
        }
        Map<String, double[]> agg = new HashMap<String, double[]>();   // Spalten, mit Statistik, ganz NULL, max, Summe, Zahl
        for (String[] r : cols.rows) {
            double[] a = agg.get(r[0]);
            if (a == null) {
                a = new double[] {0, 0, 0, -1, 0, 0};
                agg.put(r[0], a);
            }
            a[0]++;
            if (r[2] != null) {
                a[1]++;
            }
            Double rowsOf = num(r[3]);
            Double nullsOf = num(r[1]);
            if (nullsOf != null && rowsOf != null && rowsOf > 0) {
                double rows = rowsOf;
                double nulls = nullsOf;
                double share = Math.min(1, nulls / rows);
                if (nulls >= rows) {
                    a[2]++;
                }
                a[3] = Math.max(a[3], share);
                a[4] += share;
                a[5]++;
            }
        }
        StringBuilder bad = new StringBuilder();
        int compared = 0;
        for (SchemaProfile.Table t : p.getTables()) {
            double[] a = agg.get(t.getName());
            if (a == null) {
                continue;
            }
            compared++;
            boolean ok = t.getColumns() == (int) a[0] && t.getColumnsWithStats() == (int) a[1];
            if (t.getState() != SchemaProfile.State.KEINE) {
                Double max = a[5] == 0 ? null : round(100 * a[3]);
                Double mean = a[5] == 0 ? null : round(100 * a[4] / a[5]);
                ok &= t.getAllNull() == (int) a[2] && near(t.getMaxNull(), max) && near(t.getMeanNull(), mean);
            }
            if (!ok && bad.length() < 400) {
                bad.append(' ').append(t.getName()).append(": ").append(t.getColumns()).append('/').append(t.getAllNull())
                        .append('/').append(t.getMaxNull()).append('/').append(t.getMeanNull());
            }
        }
        check("Spalten, Spalten ganz NULL, höchster und mittlerer NULL-Anteil wie nachgerechnet (" + compared + " Tabellen)" + bad,
                bad.length() == 0 && compared == p.getTables().size());
        note(p.count(SchemaProfile.State.VERALTET) + " veraltet, " + p.count(SchemaProfile.State.KEINE)
                + " ohne Statistik; NULL-Stufen: " + levels(p));
    }

    private static String levels(SchemaProfile p) {
        int[] n = new int[SchemaProfile.NullLevel.values().length];
        for (SchemaProfile.Table t : p.getTables()) {
            n[t.getNullLevel().ordinal()]++;
        }
        StringBuilder sb = new StringBuilder();
        for (SchemaProfile.NullLevel l : SchemaProfile.NullLevel.values()) {
            sb.append(sb.length() == 0 ? "" : ", ").append(l.getLabel()).append(' ').append(n[l.ordinal()]);
        }
        return sb.toString();
    }

    private static Double round(double v) {
        return new BigDecimal(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static boolean near(Double a, Double b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        return Math.abs(a - b) <= 0.11;     // die Datenbank rundet aus NUMBER, das Programm aus double
    }

    private static void picture(final SchemaProfileView v) throws Exception {
        System.out.println("Bojenfeld");
        final SchemaProfile p = v.getProfile();
        final List<SchemaProfile.Table> shown = v.getBuoys().getShown();
        int need = p.needingStatistics().size();
        boolean problems = true;
        for (SchemaProfile.Table t : p.needingStatistics()) {
            problems &= shown.contains(t) || need > SchemaBuoys.MAX_BUOYS;
        }
        check(shown.size() + " von " + p.getTables().size() + " Tabellen schwimmen, alle mit Handlungsbedarf darunter"
                + " (Legende: " + v.getBuoys().getLegendInfo() + ")",
                shown.size() == Math.min(SchemaBuoys.MAX_BUOYS, p.getTables().size()) && problems);
        final SchemaProfile.Table first = shown.isEmpty() ? null : shown.get(shown.size() - 1);
        final Point[] at = new Point[1];
        final String[] picked = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            v.getBuoys().getField().setAnimated(false);
            v.getBuoys().getField().renderNow();
            at[0] = first == null ? null : v.getBuoys().getField().getBuoyLocation(shown.size() - 1);
            if (at[0] != null) {
                v.getBuoys().getField().simulateClickForTest(at[0].x, at[0].y);
                picked[0] = v.selectedTable() == null ? null : v.selectedTable().getName();
            }
        });
        check("Das Feld zeichnet die echten Tabellen; Klick auf die vorderste Boje (" + (first == null ? "-" : first.getName())
                + ") wählt ihre Zeile", first != null && at[0] != null && first.getName().equals(picked[0]));
        SwingUtilities.invokeAndWait(() -> v.getOpenButton().doClick());
        check("„Profil der Tabelle“ würde " + HOST.opened + " öffnen", first != null
                && (p.getOwner() + "." + first.getName()).equals(HOST.opened));
    }

    private static void script(final SchemaProfileView v) throws Exception {
        System.out.println("Skript (wird nicht ausgeführt)");
        SchemaProfile p = v.getProfile();
        SwingUtilities.invokeAndWait(() -> {
            v.getList().getTable().clearSelection();
            HOST.script = null;
            v.gatherScript();
        });
        List<SchemaProfile.Table> need = p.needingStatistics();
        if (need.isEmpty()) {
            check("Keine Tabelle mit veralteter oder fehlender Statistik: kein Skript", HOST.script == null);
            return;
        }
        boolean ok = HOST.script != null;
        for (SchemaProfile.Table t : need) {
            String block = "tabname => " + Sql.lit(t.getName());
            ok &= t.isLocked() ? !HOST.script.contains(block) && HOST.script.contains("--   " + t.getName())
                    : HOST.script.contains(block);
        }
        int blocks = HOST.script == null ? 0 : HOST.script.split("DBMS_STATS.GATHER_TABLE_STATS", -1).length - 1;
        check("Skript für die " + need.size() + " Tabellen mit Handlungsbedarf, " + blocks + " Blöcke, gesperrte nur als Kommentar",
                ok && blocks == need.size() - countLocked(need));
    }

    private static int countLocked(List<SchemaProfile.Table> ts) {
        int n = 0;
        for (SchemaProfile.Table t : ts) {
            if (t.isLocked()) {
                n++;
            }
        }
        return n;
    }

    private static void foreign(SqlRunner runner, String profileId, String own) throws Exception {
        System.out.println("Fremdes Schema");
        Answer a = query(runner, "SELECT owner, COUNT(*) FROM all_tables WHERE owner <> " + Sql.lit(own)
                + " AND temporary = 'N' AND nested = 'NO' AND secondary = 'N' AND dropped = 'NO'"
                + " AND (iot_type IS NULL OR iot_type = 'IOT')"
                + " AND table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " GROUP BY owner ORDER BY COUNT(*) DESC, owner", 1);
        if (a.error != null || a.rows.isEmpty()) {
            note(a.error != null ? a.error : "keine fremden Tabellen sichtbar: übersprungen");
            return;
        }
        String other = a.rows.get(0)[0];
        Host host = new Host();
        long t0 = System.currentTimeMillis();
        SchemaProfileView v = open(runner, profileId, other, host);
        check(other + ": " + v.getInfo() + " in " + (System.currentTimeMillis() - t0) / 1000.0 + " s, so viele Tabellen wie ALL_TABLES ("
                + a.rows.get(0)[1] + ")", v.getProblem() == null
                && same((long) v.getProfile().getTables().size(), a.rows.get(0)[1]));
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = choose(store.list(), args.length == 0 ? null : args[0]);
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil gewählt. Erst in Oracle_Developer eine Verbindung anlegen"
                    + (args.length == 0 ? "." : " oder den Namen prüfen: „" + args[0] + "“ gibt es nicht."));
            return null;
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s: ", profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.shortLabel(),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        OraSession session = manager.open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    /** Das Profil, gegen das geprüft wird: das genannte; ohne Angabe DB02, sonst das einzige; bei mehreren fragt der Lauf. */
    private static ConnectionProfile choose(List<ConnectionProfile> profiles, String wanted) {
        String name = wanted;
        if (name == null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(PREFERRED)) {
                    name = PREFERRED;
                }
            }
        }
        if (name != null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(name.trim())) {
                    return p;
                }
            }
            return null;
        }
        if (profiles.size() <= 1) {
            return profiles.isEmpty() ? null : profiles.get(0);
        }
        String[] labels = new String[profiles.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = profiles.get(i).getName() + "  (" + profiles.get(i).shortLabel() + ")";
        }
        if (System.console() != null) {
            for (int i = 0; i < labels.length; i++) {
                System.console().printf("  %d  %s%n", i + 1, labels[i]);
            }
            String a = System.console().readLine("Gegen welche Verbindung prüfen? Nummer: ");
            try {
                int n = Integer.parseInt(a == null ? "" : a.trim());
                return n >= 1 && n <= labels.length ? profiles.get(n - 1) : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 17: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
