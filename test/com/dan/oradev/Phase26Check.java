package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitHistory;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitText;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Thema;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 26 gegen die echte Datenbank: das Cockpit mit dem Lese-Benutzer
 * ORADEV_MON aus {@code db/oradev_mon}.
 *
 * <ul>
 *   <li>Rechte: genau CREATE SESSION, SELECT ANY DICTIONARY, READ ANY TABLE;
 *       die drei CTXSYS-Sichten lesbar; Zeilen sperren geht nicht (ORA-01031).</li>
 *   <li>Cockpit: alle sieben Abschnitte über die DBA-Sichten; „Oracle Text“ mit allen
 *       Text-Indizes außer in Oracles Schemata, je Index WARTEND gegen CTX_PENDING plus
 *       die $C-Tabellen des Besitzers, FEHLER gegen CTX_INDEX_ERRORS, DOKUMENTE gegen
 *       CTX_INDEXES, GROESSE_MB gegen DBA_SEGMENTS.</li>
 *   <li>Skripte für CTX_DEMO: mit dem Profil des Besitzers, lokal je Partition; die
 *       Fehler-Abfrage läuft.</li>
 *   <li>Vergleich: dieselben Zahlen wie das Cockpit von CTX_DEMO selbst (Weg aus Phase 23);
 *       DB02 sieht weiter nur sich selbst, ohne Hinweis.</li>
 * </ul>
 *
 * <p>Der Lauf liest nur. Aufruf: {@code Phase26Check [Lese-Profil [Textprofil [Fremdprofil]]]};
 * ohne Angabe ORADEV_MON, CTX_DEMO und DB02; „-“ lässt eins der beiden letzten aus. Läuft er im
 * Projektordner, legt er das Bild {@code docs/bilder/cockpit_oracle_text.png} ab (für die README).</p>
 */
public final class Phase26Check {

    private static final String MON_PROFILE = "ORADEV_MON";
    private static final String TEXT_PROFILE = "CTX_DEMO";
    private static final String OTHER_PROFILE = "DB02";
    private static final String TEXT_OWNER = "CTX_DEMO";
    private static final long WAIT = 60000;

    private static int passed;
    private static int failed;

    private static final ConnectionManager manager = new ConnectionManager();
    private static final List<SqlRunner> RUNNERS = new ArrayList<SqlRunner>();

    private Phase26Check() { }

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
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println();
            System.out.println("Abgebrochen: " + t);
            System.exit(2);
        }
    }

    private static ConnectionProfile find(List<ConnectionProfile> all, String name) {
        for (ConnectionProfile p : all) {
            if (p.getName().equalsIgnoreCase(name.trim())) {
                return p;
            }
        }
        return null;
    }

    private static void run(String[] args) throws Exception {
        Thema.LABOR.anwenden();
        ProfileStore store = new ProfileStore();
        String monName = args.length > 0 ? args[0] : MON_PROFILE;
        String textName = args.length > 1 ? args[1] : TEXT_PROFILE;
        String otherName = args.length > 2 ? args[2] : OTHER_PROFILE;
        ConnectionProfile monProfile = find(store.list(), monName);
        if (monProfile == null) {
            System.out.println("Kein Verbindungsprofil „" + monName + "“. Erst db/oradev_mon/00_anlegen.sql ausführen"
                    + " und in Oracle_Developer das Profil anlegen (siehe db/oradev_mon/LIESMICH.md).");
            System.exit(1);
        }
        OraSession mon = connect(monProfile);
        if (mon == null) {
            System.out.println();
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            System.exit(1);
        }
        ConnectionProfile textProfile = "-".equals(textName) ? null : find(store.list(), textName);
        OraSession text = textProfile == null ? null : connect(textProfile);
        ConnectionProfile otherProfile = "-".equals(otherName) ? null : find(store.list(), otherName);
        OraSession other = otherProfile == null ? null : connect(otherProfile);
        SqlRunner runner = runner(mon);
        try {
            rights(mon, runner);
            List<String[]> rows = cockpit(store, monProfile, mon, runner);
            if (text != null) {
                compare(text, runner(text), rows);
            } else {
                note("Vergleich mit CTX_DEMO übersprungen" + ("-".equals(textName) ? "" : ": kein Profil „" + textName + "“ oder kein Passwort"));
            }
            if (other != null) {
                cockpitOther(other, runner(other));
            } else {
                note("Zweites Schema übersprungen" + ("-".equals(otherName) ? "" : ": kein Profil „" + otherName + "“ oder kein Passwort"));
            }
            check("Der Lauf hat nur gelesen: keine offene Transaktion", noneOpen());
        } finally {
            for (SqlRunner r : RUNNERS) {
                r.shutdown();
            }
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static SqlRunner runner(OraSession session) {
        SqlRunner r = new SqlRunner(session);
        RUNNERS.add(r);
        return r;
    }

    private static boolean noneOpen() {
        for (SqlRunner r : RUNNERS) {
            if (r.hasOpenTransaction()) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ Abfragen

    private static final class Answer {
        List<String[]> rows;
        String error;

        String first() {
            return rows == null || rows.isEmpty() ? null : rows.get(0)[0];
        }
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

    private static long count(SqlRunner runner, String sql) throws Exception {
        Answer a = query(runner, sql, 1);
        if (a.error != null) {
            note(sql.replace('\n', ' ') + ": " + a.error);
            return -1;
        }
        return num(a.first());
    }

    private static long num(String v) {
        try {
            return v == null ? 0 : new BigDecimal(v.trim()).longValue();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static String lit(String s) {
        return Sql.lit(s);
    }

    private static int col(String name) {
        return CockpitSection.of(CockpitSection.Kind.TEXT).column(name);
    }

    // ------------------------------------------------------------------ Rechte

    private static void rights(OraSession mon, SqlRunner runner) throws Exception {
        System.out.println("Rechte von " + mon.getCurrentSchema());
        check("Angemeldet als ORADEV_MON", "ORADEV_MON".equalsIgnoreCase(mon.getCurrentSchema()));
        Answer privs = query(runner, "SELECT privilege FROM session_privs ORDER BY privilege", 100);
        List<String> list = new ArrayList<String>();
        for (String[] r : privs.rows == null ? new ArrayList<String[]>() : privs.rows) {
            list.add(r[0]);
        }
        check("Genau drei Systemrechte: " + list, list.equals(Arrays.asList("CREATE SESSION", "READ ANY TABLE", "SELECT ANY DICTIONARY")));
        for (String v : new String[] {"ctxsys.ctx_indexes", "ctxsys.ctx_pending", "ctxsys.ctx_index_errors"}) {
            Answer a = query(runner, "SELECT COUNT(*) FROM " + v, 1);
            check(v.toUpperCase(Locale.ROOT) + " lesbar" + (a.error == null ? " (" + a.first() + " Zeilen)" : ": " + a.error), a.error == null);
        }
        Answer roles = query(runner, "SELECT COUNT(*) FROM session_roles", 1);
        check("Keine Rolle", roles.error == null && num(roles.first()) == 0);
        Answer lock = query(runner, "SELECT 1 FROM " + Sql.ident(TEXT_OWNER, "CTX_BEISPIEL") + " WHERE ROWNUM = 1 FOR UPDATE", 1);
        check("Zeilen sperren geht nicht (READ ANY TABLE): " + (lock.error == null ? "gesperrt!" : lock.error),
                lock.error != null && lock.error.contains("01031"));
        Answer read = query(runner, "SELECT COUNT(*) FROM " + Sql.ident(TEXT_OWNER, "CTX_BEISPIEL"), 1);
        check("Lesen geht: CTX_DEMO.CTX_BEISPIEL hat " + read.first() + " Zeilen", read.error == null && num(read.first()) > 0);
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class Host implements CockpitView.Host {
        final SqlRunner runner;
        final String schema;
        final ProfileStore store;
        final ConnectionProfile active;
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        volatile String status = "";

        Host(SqlRunner runner, String schema, ProfileStore store, ConnectionProfile active) {
            this.runner = runner;
            this.schema = schema;
            this.store = store;
            this.active = active;
        }

        @Override
        public SqlRunner runner() { return runner; }

        @Override
        public void toWorksheet(String title, String sql) {
            scripts.add(new String[] {null, title, sql});
        }

        @Override
        public void toWorksheet(String profileId, String title, String sql) {
            scripts.add(new String[] {profileId, title, sql});
        }

        @Override
        public String[] profileFor(String owner) {
            if (store == null) {
                return null;
            }
            ConnectionProfile p = CockpitText.profileFor(store.list(), active, owner);
            return p == null ? null : new String[] {p.getId(), p.getName()};
        }

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public String schema() { return schema; }
    }

    private static CockpitView cockpitView(final Host host, final String title, final JFrame[] frame) throws Exception {
        final CockpitView[] v = new CockpitView[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            JFrame f = new JFrame("Phase26Check · Cockpit " + title);
            f.setContentPane(v[0]);
            f.setSize(1500, 950);
            f.setVisible(true);
            if (frame != null) {
                frame[0] = f;
            }
            v[0].refresh();
        });
        waitFor(() -> !v[0].isLoading(), 300000);
        return v[0];
    }

    /** Hilfstabellen eines Index, unabhängig vom Programm erkannt: DR$X$*, DR$X#nnnn$*, DR#Xnnnn$*. */
    private static List<String> auxTables(List<String> all, String index) {
        Pattern p = Pattern.compile("DR\\$" + Pattern.quote(index) + "(#[0-9]{4})?\\$[A-Z]+|DR#" + Pattern.quote(index) + "[0-9A-Z]{4}\\$[A-Z]+");
        List<String> out = new ArrayList<String>();
        for (String t : all) {
            if (p.matcher(t).matches()) {
                out.add(t);
            }
        }
        return out;
    }

    private static List<String[]> cockpit(ProfileStore store, ConnectionProfile monProfile, OraSession mon, SqlRunner runner)
            throws Exception {
        System.out.println("Cockpit über die DBA-Sichten (" + mon.getCurrentSchema() + ")");
        final Host host = new Host(runner, mon.getCurrentSchema(), store, monProfile);
        final JFrame[] frame = new JFrame[1];
        final CockpitView v = cockpitView(host, mon.getCurrentSchema(), frame);
        StringBuilder sections = new StringBuilder();
        boolean allDba = true;
        for (CockpitSection s : CockpitSection.all()) {
            boolean dba = !v.isOwnView(s.getKind()) && !v.isHidden(s.getKind()) && v.getProblem(s.getKind()) == null;
            allDba &= dba;
            sections.append(sections.length() == 0 ? "" : ", ").append(s.getTitle()).append(dba ? "" : " (eigene Sicht/Fehler: "
                    + v.getProblem(s.getKind()) + ")");
        }
        check("Alle sieben Abschnitte über die DBA-Sichten: " + sections, allDba);

        final List<String[]> rows = v.getRows(CockpitSection.Kind.TEXT);
        long expected = count(runner, "SELECT COUNT(*) FROM dba_indexes WHERE ityp_owner = 'CTXSYS' AND index_type = 'DOMAIN'"
                + " AND owner IN (SELECT username FROM dba_users WHERE oracle_maintained = 'N')");
        long ctxDemo = count(runner, "SELECT COUNT(*) FROM dba_indexes WHERE ityp_owner = 'CTXSYS' AND index_type = 'DOMAIN'"
                + " AND owner = " + lit(TEXT_OWNER));
        int ctxRows = 0;
        for (String[] r : rows) {
            ctxRows += TEXT_OWNER.equals(r[col("BESITZER")]) ? 1 : 0;
        }
        check("„Oracle Text“: " + rows.size() + " Text-Indizes, DBA_INDEXES zählt " + expected + "; davon CTX_DEMO " + ctxRows
                + " (erwartet " + ctxDemo + ")" + (v.getTextNote() == null ? "" : " · Hinweis: " + v.getTextNote()),
                rows.size() == expected && ctxRows == ctxDemo && ctxDemo > 0 && v.getTextNote() == null && v.getTextHint() == null);

        int waitOk = 0;
        int errOk = 0;
        int docOk = 0;
        int sizeOk = 0;
        long totalWaiting = 0;
        StringBuilder bad = new StringBuilder();
        java.util.Map<String, List<String>> tablesByOwner = new java.util.HashMap<String, List<String>>();
        for (String[] r : rows) {
            String owner = r[col("BESITZER")];
            String ix = r[col("INDEX")];
            List<String> all = tablesByOwner.get(owner);
            if (all == null) {
                all = new ArrayList<String>();
                Answer t = query(runner, "SELECT table_name FROM dba_tables WHERE owner = " + lit(owner)
                        + " AND (table_name LIKE 'DR$%' OR table_name LIKE 'DR#%')", 100000);
                for (String[] x : t.rows == null ? new ArrayList<String[]>() : t.rows) {
                    all.add(x[0]);
                }
                tablesByOwner.put(owner, all);
            }
            String where = " WHERE pnd_index_owner = " + lit(owner) + " AND pnd_index_name = " + lit(ix);
            long pending = count(runner, "SELECT COUNT(*) FROM ctxsys.ctx_pending" + where);
            long inC = 0;
            List<String> aux = auxTables(all, ix);
            for (String t : aux) {
                if (t.endsWith("$C")) {
                    inC += count(runner, "SELECT COUNT(*) FROM " + Sql.ident(owner, t));
                }
            }
            long waiting = num(r[col("WARTEND")]);
            totalWaiting += waiting;
            if (waiting == pending + inC) {
                waitOk++;
            } else {
                bad.append(" ").append(owner).append('.').append(ix).append(" wartend ").append(waiting).append(" statt ")
                        .append(pending).append('+').append(inC);
            }
            long errors = count(runner, "SELECT COUNT(*) FROM ctxsys.ctx_index_errors WHERE err_index_owner = " + lit(owner)
                    + " AND err_index_name = " + lit(ix));
            if (num(r[col("FEHLER")]) == errors) {
                errOk++;
            } else {
                bad.append(" ").append(owner).append('.').append(ix).append(" Fehler ").append(r[col("FEHLER")]).append(" statt ").append(errors);
            }
            Answer docs = query(runner, "SELECT idx_docid_count FROM ctxsys.ctx_indexes WHERE idx_owner = " + lit(owner)
                    + " AND idx_name = " + lit(ix), 1);
            String d = docs.first();
            if (String.valueOf(d).equals(String.valueOf(r[col("DOKUMENTE")]))) {
                docOk++;
            } else {
                bad.append(" ").append(owner).append('.').append(ix).append(" Dokumente ").append(r[col("DOKUMENTE")]).append(" statt ").append(d);
            }
            long bytes = 0;
            if (!aux.isEmpty()) {
                StringBuilder in = new StringBuilder();
                for (String t : aux) {
                    in.append(in.length() == 0 ? "" : ", ").append(lit(t));
                }
                String o = lit(owner);
                bytes = count(runner, "SELECT NVL(SUM(bytes), 0) FROM dba_segments WHERE owner = " + o + " AND (segment_name IN (" + in + ")"
                        + " OR segment_name IN (SELECT index_name FROM dba_indexes WHERE table_owner = " + o + " AND table_name IN (" + in + "))"
                        + " OR segment_name IN (SELECT segment_name FROM dba_lobs WHERE owner = " + o + " AND table_name IN (" + in + "))"
                        + " OR segment_name IN (SELECT index_name FROM dba_lobs WHERE owner = " + o + " AND table_name IN (" + in + ")))");
            }
            String size = r[col("GROESSE_MB")];
            double mb = bytes / 1048576.0;
            boolean sizeFits = bytes == 0 ? size == null || num(size) == 0
                    : size != null && Math.abs(Double.parseDouble(size) - mb) <= 0.051;
            if (sizeFits) {
                sizeOk++;
            } else {
                bad.append(" ").append(owner).append('.').append(ix).append(" Größe ").append(size).append(" statt ")
                        .append(String.format(Locale.ROOT, "%.2f", mb));
            }
        }
        check("WARTEND = CTX_PENDING + Zeilen der $C-Tabellen des Besitzers bei " + waitOk + "/" + rows.size(), waitOk == rows.size());
        check("FEHLER = CTX_INDEX_ERRORS bei " + errOk + "/" + rows.size(), errOk == rows.size());
        check("DOKUMENTE = CTX_INDEXES.IDX_DOCID_COUNT bei " + docOk + "/" + rows.size(), docOk == rows.size());
        check("GROESSE_MB = DBA_SEGMENTS (Tabellen, Indizes, LOBs der DR-Tabellen) bei " + sizeOk + "/" + rows.size(), sizeOk == rows.size());
        if (bad.length() > 0) {
            note("Abweichungen:" + bad);
        }
        ui(() -> {
            v.select(CockpitSection.Kind.TEXT);
            v.setPictureVisible(true);
        });
        int owners = CockpitText.owners(rows);
        final long tw = totalWaiting;
        String info = v.getPills().getInfo();
        check("Zeile unter den Pillen: " + info, info.startsWith(rows.size() + (rows.size() == 1 ? " Text-Index in " : " Text-Indizes in ")
                + owners + (owners == 1 ? " Schema · " : " Schemata · ") + tw + " wartend · ") && info.contains("über die DBA-Sichten"));
        CockpitHistory.Point last = v.getHistory().last();
        check("Verlauf: " + tw + " wartend", last != null && last.getTextWaiting() == tw);
        final CockpitPictures.Text[] pic = new CockpitPictures.Text[1];
        check("Bild: ein Reagenzglas je Index (höchstens zwölf)" + (owners > 1 ? ", mit Besitzer" : ""), waitFor(() -> {
            pic[0] = (CockpitPictures.Text) v.getPicture(CockpitSection.Kind.TEXT);
            return pic[0] != null && pic[0].getTubeNames().size() == Math.min(12, rows.size());
        }, 10000) && (owners == 1 || pic[0].getTubeNames().get(0).contains(".")));
        if (pic[0] != null) {
            note(pic[0].describe());
        }
        picture(frame[0]);
        scripts(v, host, runner, rows, monProfile, store);
        return rows;
    }

    /** Legt das Bild für die README ab, wenn der Lauf im Projektordner startet. */
    private static void picture(JFrame frame) {
        File dir = new File("docs/bilder");
        if (frame == null || !dir.isDirectory()) {
            note("Bild nicht abgelegt (kein Ordner docs/bilder im Arbeitsverzeichnis)");
            return;
        }
        try {
            Thread.sleep(2500);
            final java.awt.Component c = frame.getRootPane();
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            File f = new File(dir, "cockpit_oracle_text.png");
            javax.imageio.ImageIO.write(img, "png", f);
            note("Bild für die README: " + f.getPath());
        } catch (Exception ex) {
            note("Bild nicht geschrieben: " + ex.getMessage());
        }
    }

    private static String[] script(Host host, String title) {
        synchronized (host.scripts) {
            for (String[] s : host.scripts) {
                if (s[1].equals(title)) {
                    return s;
                }
            }
        }
        return null;
    }

    private static int rowOf(List<String[]> rows, String owner, String index) {
        for (int i = 0; i < rows.size(); i++) {
            if (owner.equals(rows.get(i)[col("BESITZER")]) && index.equals(rows.get(i)[col("INDEX")])) {
                return i;
            }
        }
        return -1;
    }

    private static void scripts(final CockpitView v, final Host host, SqlRunner runner, List<String[]> rows,
            ConnectionProfile monProfile, ProfileStore store) throws Exception {
        String local = null;
        String plain = null;
        for (String[] r : rows) {
            if (!TEXT_OWNER.equals(r[col("BESITZER")])) {
                continue;
            }
            String art = r[col("ART")];
            if (local == null && art != null && art.contains("lokal")) {
                local = r[col("INDEX")];
            } else if (plain == null && "CONTEXT".equals(art)) {
                plain = r[col("INDEX")];
            }
        }
        ConnectionProfile owner = CockpitText.profileFor(store.list(), monProfile, TEXT_OWNER);
        String head = owner == null ? "-- Als " + TEXT_OWNER + " ausführen" : "-- Worksheet mit dem Profil „" + owner.getName() + "“";
        note(owner == null ? "Kein Profil mit dem Benutzer CTX_DEMO auf demselben Ziel: Skripte mit Hinweis im aktuellen Worksheet"
                : "Profil des Besitzers: „" + owner.getName() + "“");
        if (local != null) {
            final String ix = local;
            final int row = rowOf(rows, TEXT_OWNER, ix);
            long parts = count(runner, "SELECT COUNT(*) FROM dba_ind_partitions WHERE index_owner = " + lit(TEXT_OWNER)
                    + " AND index_name = " + lit(ix));
            ui(() -> {
                v.getGrid().selectRow(row);
                v.runAction();
            });
            boolean ok = waitFor(() -> script(host, "SYNC " + TEXT_OWNER + "." + ix) != null, WAIT);
            String[] s = ok ? script(host, "SYNC " + TEXT_OWNER + "." + ix) : new String[] {null, "", ""};
            int lines = s[2].split("part_name => ", -1).length - 1;
            check("SYNC für " + TEXT_OWNER + "." + ix + ": je Partition eine Zeile (" + lines + " von " + parts + "), "
                    + (owner == null ? "mit Hinweis" : "im Worksheet von „" + owner.getName() + "“"),
                    ok && lines == parts && parts > 0 && s[2].startsWith(head)
                    && (owner == null ? s[0] == null : owner.getId().equals(s[0]))
                    && s[2].contains("ctx_ddl.sync_index(idx_name => '" + TEXT_OWNER + "." + ix + "'"));
        } else {
            note("Kein lokal partitionierter Text-Index in CTX_DEMO");
        }
        if (plain != null) {
            final String ix = plain;
            final int row = rowOf(rows, TEXT_OWNER, ix);
            ui(() -> {
                v.getGrid().selectRow(row);
                v.runOptimize();
                v.runErrors();
            });
            waitFor(() -> script(host, "OPTIMIZE " + TEXT_OWNER + "." + ix) != null
                    && script(host, "Fehler von " + TEXT_OWNER + "." + ix) != null, WAIT);
            String[] opt = script(host, "OPTIMIZE " + TEXT_OWNER + "." + ix);
            String[] err = script(host, "Fehler von " + TEXT_OWNER + "." + ix);
            check("OPTIMIZE und Fehler-Abfrage für " + TEXT_OWNER + "." + ix, opt != null && err != null && opt[2].startsWith(head)
                    && opt[2].contains("ctx_ddl.optimize_index") && (owner == null ? err[2].contains("ctxsys.ctx_index_errors")
                    : err[2].contains("ctx_user_index_errors")));
            String direct = CockpitText.errorsScript(TEXT_OWNER, ix);
            String sql = direct.substring(direct.indexOf("\nSELECT") + 1).replace(";", "").trim();
            Answer a = query(runner, sql, 100);
            check("Die Fehler-Abfrage über CTXSYS.CTX_INDEX_ERRORS läuft als ORADEV_MON ("
                    + (a.error == null ? a.rows.size() + " Zeilen" : a.error) + ")", a.error == null);
        }
    }

    // ------------------------------------------------------------------ Vergleich

    private static final String[] SAME = {"ART", "TABELLE", "SPALTE", "STATUS", "PFLEGE", "DOKUMENTE", "WARTEND", "FEHLER", "GROESSE_MB"};

    private static void compare(OraSession text, SqlRunner runner, List<String[]> dbaRows) throws Exception {
        System.out.println("Vergleich mit dem Cockpit von " + text.getCurrentSchema() + " (eigene Sichten, Weg aus Phase 23)");
        Host host = new Host(runner, text.getCurrentSchema(), null, null);
        CockpitView v = cockpitView(host, text.getCurrentSchema(), null);
        List<String[]> own = v.getRows(CockpitSection.Kind.TEXT);
        check("Eigene Sichten (keine DBA-Rechte), " + own.size() + " Text-Indizes, ohne Hinweis",
                v.isOwnView(CockpitSection.Kind.TEXT) && !v.isHidden(CockpitSection.Kind.TEXT) && v.getTextHint() == null
                && v.getProblem(CockpitSection.Kind.TEXT) == null);
        int same = 0;
        StringBuilder bad = new StringBuilder();
        String owner = text.getCurrentSchema();
        for (String[] r : own) {
            int k = rowOf(dbaRows, owner, r[col("INDEX")]);
            if (k < 0) {
                bad.append(" ").append(r[col("INDEX")]).append(" fehlt im DBA-Weg");
                continue;
            }
            String[] d = dbaRows.get(k);
            boolean eq = owner.equals(r[col("BESITZER")]);
            for (String c : SAME) {
                if (!String.valueOf(r[col(c)]).equals(String.valueOf(d[col(c)]))) {
                    eq = false;
                    bad.append(" ").append(r[col("INDEX")]).append(' ').append(c).append(' ').append(r[col(c)]).append('/').append(d[col(c)]);
                }
            }
            same += eq ? 1 : 0;
        }
        int dbaCount = 0;
        for (String[] d : dbaRows) {
            dbaCount += owner.equals(d[col("BESITZER")]) ? 1 : 0;
        }
        check("Dieselben Indizes und Zahlen in beiden Wegen: " + same + "/" + own.size() + " (DBA-Weg " + dbaCount + ")",
                same == own.size() && own.size() == dbaCount && same > 0);
        if (bad.length() > 0) {
            note("Abweichungen (eigene/DBA):" + bad);
        }
    }

    private static void cockpitOther(OraSession other, SqlRunner runner) throws Exception {
        System.out.println("Cockpit „Oracle Text“ (" + other.getCurrentSchema() + ", ohne DBA-Rechte)");
        Host host = new Host(runner, other.getCurrentSchema(), null, null);
        CockpitView v = cockpitView(host, other.getCurrentSchema(), null);
        long own = count(runner, "SELECT COUNT(*) FROM user_indexes WHERE ityp_owner = 'CTXSYS' AND index_type = 'DOMAIN'");
        ui(() -> v.select(CockpitSection.Kind.TEXT));
        String info = v.getPills().getInfo();
        check("Nur die eigenen Indizes (" + v.getRows(CockpitSection.Kind.TEXT).size() + ", USER_INDEXES: " + own + "), kein Hinweis: " + info,
                v.getProblem(CockpitSection.Kind.TEXT) == null && v.getRows(CockpitSection.Kind.TEXT).size() == own
                && v.getTextHint() == null && (v.isOwnView(CockpitSection.Kind.TEXT) || v.isHidden(CockpitSection.Kind.TEXT))
                && (own > 0 || info.startsWith("keine eigenen Text-Indizes") || info.startsWith("Oracle Text ist für diesen Benutzer nicht zu sehen")));
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(ConnectionProfile profile) throws Exception {
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Profil " + profile.getName() + ": bitte ohne SYSDBA/SYSOPER.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s (%s): ", profile.getName(), profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.getName() + " (" + profile.shortLabel() + ")",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        OraSession session = manager.open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }
}
