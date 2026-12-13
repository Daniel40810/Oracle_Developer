package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitPicture;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 15 gegen die echte Datenbank dieses Rechners: Liefert
 * „Größte Objekte“ zu jedem Index und LOB seine Tabelle? Kommt die
 * Eisberg-Abfrage – mit und ohne Spatial, für alle Benutzer und für den
 * eigenen – auf dieselben Megabytes wie eine unabhängige Rechnung je
 * Tabelle? Zeichnen sich alle Bilder mit echten Zahlen, und wächst der
 * Verlauf mit jeder Auffrischung?
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines gespeicherten
 * Verbindungsprofils; ohne Angabe nimmt er DB02, wenn es das gibt, sonst fragt er.</p>
 */
public final class Phase15Check {

    private static final String PREFERRED = "DB02";

    private static int passed;
    private static int failed;

    private Phase15Check() { }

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
            CockpitView view = cockpit(runner);
            segments(runner, view);
            icebergs(runner, view);
            pictures(view);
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
        int code;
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
                a.code = error.getCode();
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 300000)) {
            a.error = "keine Antwort nach fünf Minuten";
        }
        return a;
    }

    private static double num(String v) {
        try {
            return v == null ? 0 : Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static boolean near(double a, double b) {
        // beide Seiten sind auf eine Nachkommastelle gerundet
        return Math.abs(a - b) <= 0.051;
    }

    // ------------------------------------------------------------------ Cockpit

    private static CockpitView cockpit(final SqlRunner runner) throws Exception {
        System.out.println("Cockpit");
        final CockpitView[] v = new CockpitView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new CockpitView(new CockpitView.Host() {
                @Override
                public SqlRunner runner() { return runner; }

                @Override
                public void toWorksheet(String title, String sql) { }

                @Override
                public void status(String text) { }
            });
            v[0].setSize(1300, 820);
            lay(v[0]);
            v[0].refresh();
        });
        boolean loaded = waitFor(() -> !v[0].isLoading(), 300000);
        final StringBuilder problems = new StringBuilder();
        SwingUtilities.invokeAndWait(() -> {
            for (CockpitSection s : CockpitSection.all()) {
                String p = v[0].getProblem(s.getKind());
                boolean shape = true;
                for (String[] r : v[0].getRows(s.getKind())) {
                    shape &= r.length == s.getColumns().length;
                }
                if (p != null || !shape) {
                    problems.append(' ').append(s.getTitle()).append(": ").append(p == null ? "Spalten passen nicht" : p);
                }
            }
        });
        check("Alle " + CockpitSection.all().size() + " Abschnitte antworten, „Größte Objekte“ mit der neuen Spalte TABELLE" + problems, loaded && problems.length() == 0);
        check("Nach der ersten Auffrischung hat der Verlauf einen Punkt", v[0].getHistory().size() == 1);
        SwingUtilities.invokeAndWait(() -> v[0].refresh());
        waitFor(() -> !v[0].isLoading(), 300000);
        check("nach der zweiten zwei", v[0].getHistory().size() == 2 && v[0].getHistory().last().getSessions() >= 1);
        return v[0];
    }

    private static void segments(SqlRunner runner, CockpitView v) throws Exception {
        System.out.println("Größte Objekte: Tabelle je Segment");
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.SEGMENTS);
        List<String[]> rows = v.getRows(CockpitSection.Kind.SEGMENTS);
        boolean own = v.isOwnView(CockpitSection.Kind.SEGMENTS);
        note((own ? "ohne DBA-Rechte: nur die eigenen Objekte, " : "DBA-Sicht, ") + rows.size() + " Segmente");
        int tables = 0;
        int indexes = 0;
        int lobs = 0;
        int open = 0;
        StringBuilder odd = new StringBuilder();
        for (String[] r : rows) {
            String type = r[s.column("ART")];
            String name = r[s.column("NAME")];
            String table = r[s.column("TABELLE")];
            if (type == null) {
                continue;
            }
            if (type.startsWith("TABLE")) {
                tables++;
                if (!name.equals(table)) {
                    odd.append(' ').append(name).append("→").append(table);
                }
            } else if (type.startsWith("INDEX")) {
                indexes++;
                open += table == null ? 1 : 0;
            } else if (type.startsWith("LOB")) {
                lobs++;
                open += table == null ? 1 : 0;
            }
        }
        check("Eine Tabelle nennt sich selbst, jeder Index und jedes LOB seine Tabelle (" + tables + " Tabellen, " + indexes
                + " Indizes, " + lobs + " LOBs" + (open == 0 ? "" : ", " + open + " ohne Tabelle") + ")" + odd,
                odd.length() == 0 && open == 0);
        // ein Index stichprobenhaft gegen *_INDEXES
        for (String[] r : rows) {
            if (r[s.column("ART")] != null && r[s.column("ART")].startsWith("INDEX") && r[s.column("TABELLE")] != null) {
                String sql = own ? "SELECT table_name FROM user_indexes WHERE index_name = " + Sql.lit(r[1])
                        : "SELECT CASE WHEN table_owner <> owner THEN table_owner || '.' END || table_name FROM dba_indexes"
                        + " WHERE owner = " + Sql.lit(r[0]) + " AND index_name = " + Sql.lit(r[1]);
                Answer a = query(runner, sql, 1);
                check("Stichprobe: " + r[0] + "." + r[1] + " gehört zu " + r[5], a.error == null && a.rows.size() == 1
                        && r[5].equals(a.rows.get(0)[0]));
                break;
            }
        }
    }

    // ------------------------------------------------------------------ Eisberge

    private static void icebergs(SqlRunner runner, final CockpitView v) throws Exception {
        System.out.println("Eisberge");
        boolean own = v.isOwnView(CockpitSection.Kind.SEGMENTS);
        List<boolean[]> variants = new ArrayList<boolean[]>();
        if (!own) {
            variants.add(new boolean[] {false, false});
            variants.add(new boolean[] {false, true});
        }
        variants.add(new boolean[] {true, false});
        variants.add(new boolean[] {true, true});
        for (boolean[] var : variants) {
            String label = (var[0] ? "eigene Objekte" : "alle Benutzer") + (var[1] ? ", mit Spatial" : ", ohne Spatial");
            long t0 = System.currentTimeMillis();
            Answer a = query(runner, CockpitSection.icebergSql(var[0], var[1]), CockpitSection.ICEBERGS);
            long ms = System.currentTimeMillis() - t0;
            if (a.error != null) {
                if (var[1]) {
                    note(label + ": " + a.error + " – das Cockpit fragt dann ohne Spatial");
                } else {
                    check(label + ": " + a.error, false);
                }
                continue;
            }
            boolean shape = a.rows.size() <= CockpitSection.ICEBERGS;
            double last = Double.MAX_VALUE;
            for (String[] r : a.rows) {
                shape &= r.length == CockpitSection.ICEBERG_COLUMNS.length && r[1] != null;
                double total = num(r[2]) + num(r[3]) + num(r[4]);
                shape &= total <= last + 0.3;
                last = total;
            }
            check(label + ": " + a.rows.size() + " Tabellen in " + ms + " ms, die größten zuerst"
                    + (a.rows.isEmpty() ? "" : " (vorn " + a.rows.get(0)[0] + "." + a.rows.get(0)[1] + ")"), shape);
            if (!a.rows.isEmpty()) {
                compare(runner, a.rows.get(0), var[0], var[1]);
            }
        }
        SwingUtilities.invokeAndWait(() -> v.select(CockpitSection.Kind.SEGMENTS));
        boolean done = waitFor(() -> !v.isIcebergLoading(), 300000);
        final CockpitPictures.Segments seg = (CockpitPictures.Segments) v.getPicture(CockpitSection.Kind.SEGMENTS);
        check("Das Bild „Größte Objekte“ holt die Eisberge selbst: " + seg.describe(), done && seg.getProblem() == null
                && (seg.getBergs().size() > 0 || seg.getNote() != null));
        if (!seg.getBergs().isEmpty()) {
            int[] r = seg.rowsOf(0);
            note("Zum größten Eisberg gehören " + r.length + " der " + v.getRows(CockpitSection.Kind.SEGMENTS).size()
                    + " Segmente im Grid");
        }
    }

    /** Rechnet für eine Tabelle Tabelle, Indizes und LOBs unabhängig nach. */
    private static void compare(SqlRunner runner, String[] berg, boolean own, boolean spatial) throws Exception {
        String owner = berg[0];
        String table = berg[1];
        String seg = own ? "user_segments" : "dba_segments";
        String ownerCond = own ? "" : " AND s.owner = " + Sql.lit(owner);
        String tableSql = "SELECT ROUND(SUM(s.bytes) / 1048576, 1) FROM " + seg + " s WHERE s.segment_type LIKE 'TABLE%'"
                + ownerCond + " AND s.segment_name = " + Sql.lit(table);
        String indexSql = "SELECT ROUND(SUM(s.bytes) / 1048576, 1) FROM " + seg + " s JOIN " + (own ? "user_indexes" : "dba_indexes")
                + " i ON i.index_name = s.segment_name" + (own ? "" : " AND i.owner = s.owner")
                + " WHERE s.segment_type LIKE 'INDEX%' AND i.table_name = " + Sql.lit(table)
                + (own ? "" : " AND i.table_owner = " + Sql.lit(owner));
        String lobSql = "SELECT ROUND(SUM(s.bytes) / 1048576, 1) FROM " + seg + " s JOIN " + (own ? "user_lobs" : "dba_lobs")
                + " l ON (l.segment_name = s.segment_name OR l.index_name = s.segment_name)" + (own ? "" : " AND l.owner = s.owner")
                + " WHERE s.segment_type LIKE 'LOB%' AND l.table_name = " + Sql.lit(table) + (own ? "" : " AND l.owner = " + Sql.lit(owner));
        Answer t = query(runner, tableSql, 1);
        Answer i = query(runner, indexSql, 1);
        Answer l = query(runner, lobSql, 1);
        if (t.error != null || i.error != null || l.error != null) {
            check("Nachrechnen für " + table + ": " + (t.error != null ? t.error : i.error != null ? i.error : l.error), false);
            return;
        }
        double tv = num(t.rows.get(0)[0]);
        double iv = num(i.rows.get(0)[0]);
        double lv = num(l.rows.get(0)[0]);
        String got = "Tabelle " + berg[2] + ", Indizes " + berg[3] + ", LOBs " + berg[4];
        if (!spatial || berg[5] == null) {
            check("  nachgerechnet " + table + ": " + got + " (unabhängig: " + tv + " / " + iv + " / " + lv + ")",
                    near(num(berg[2]), tv) && near(num(berg[3]), iv) && near(num(berg[4]), lv));
        } else {
            // die Spatial-Indextabellen (und ihre LOBs) zählen zu den Indizes
            List<String> mdrt = Arrays.asList(berg[5].split(","));
            StringBuilder in = new StringBuilder();
            for (String m : mdrt) {
                in.append(in.length() == 0 ? "" : ", ").append(Sql.lit(m.trim()));
            }
            String mdrtSql = "SELECT ROUND(SUM(s.bytes) / 1048576, 1) FROM " + seg + " s LEFT JOIN " + (own ? "user_lobs" : "dba_lobs")
                    + " l ON s.segment_type LIKE 'LOB%' AND (l.segment_name = s.segment_name OR l.index_name = s.segment_name)"
                    + (own ? "" : " AND l.owner = s.owner")
                    + " LEFT JOIN " + (own ? "user_indexes" : "dba_indexes") + " i ON s.segment_type LIKE 'INDEX%'"
                    + " AND i.index_name = s.segment_name" + (own ? "" : " AND i.owner = s.owner")
                    + " WHERE COALESCE(l.table_name, i.table_name, s.segment_name) IN (" + in + ")"
                    + (own ? "" : " AND s.owner = " + Sql.lit(owner));
            Answer m = query(runner, mdrtSql, 1);
            double mv = m.error == null ? num(m.rows.get(0)[0]) : Double.NaN;
            check("  nachgerechnet " + table + " samt Spatial-Index " + berg[5] + ": " + got + " (unabhängig: " + tv + " / "
                    + iv + " + " + mv + " / " + lv + ")", m.error == null && near(num(berg[2]), tv)
                    && Math.abs(num(berg[3]) - (iv + mv)) <= 0.15 && near(num(berg[4]), lv));
        }
    }

    // ------------------------------------------------------------------ Bilder

    private static void lay(Component c) {
        if (c instanceof Container) {
            ((Container) c).doLayout();
            for (Component k : ((Container) c).getComponents()) {
                lay(k);
            }
        }
    }

    private static void pictures(final CockpitView v) throws Exception {
        System.out.println("Bilder mit echten Zahlen");
        for (final CockpitSection s : CockpitSection.all()) {
            final String[] out = new String[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    v.select(s.getKind());
                    lay(v);
                    CockpitPicture p = v.getShownPicture();
                    BufferedImage img = new BufferedImage(1300, 820, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = img.createGraphics();
                    v.paint(g);
                    g.dispose();
                    out[0] = p == null ? "kein Bild" : "ok: " + p.describe();
                } catch (RuntimeException ex) {
                    out[0] = ex.toString();
                }
            });
            check(s.getTitle() + " – " + out[0], out[0].startsWith("ok: "));
        }
        final boolean[] sounder = new boolean[1];
        final String[] desc = new String[1];
        SwingUtilities.invokeAndWait(() -> {
            v.select(CockpitSection.Kind.STORAGE);
            CockpitPictures.Storage st = (CockpitPictures.Storage) v.getShownPicture();
            st.setMode(CockpitPictures.Storage.SOUNDER);
            lay(v);
            st.getSounder().renderNow();
            sounder[0] = st.getSounder().getModel().getTrackCount() <= CockpitPictures.MAX_TRACKS
                    && st.getSounder().getModel().getTrackCount() == st.getTrackNames().size();
            desc[0] = st.describe();
            st.setMode(CockpitPictures.Storage.TUBES);
        });
        check("Speicher als Echolot: " + desc[0], sounder[0]);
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
        OraSession session = new ConnectionManager().open(profile, pw.clone());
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
                "Phase 15: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
