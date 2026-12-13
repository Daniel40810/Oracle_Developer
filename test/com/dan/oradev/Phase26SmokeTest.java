package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.dba.CockpitHistory;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitText;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.steuerhaus.thema.Thema;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 26: der Cockpit-Abschnitt „Oracle Text“ über die
 * DBA-Sichten (Lese-Benutzer ORADEV_MON). Geprüft werden die Skripte in
 * {@code db/oradev_mon}, die Abfragen (BESITZER, DBA-Weg, Ersatz), der zweite
 * Leseschritt je Besitzer (gleichnamige Indizes in zwei Schemata), das Profil
 * des Besitzers für Skripte, das Cockpit mit dem Stellvertreter in allen drei
 * Lagen (DBA-Sichten mit CTXSYS-Rechten, DBA-Sichten ohne, keine) und das Bild.
 * Gegen die echte Datenbank prüft {@link Phase26Check}.
 */
public final class Phase26SmokeTest {

    private static int passed;
    private static int failed;

    private Phase26SmokeTest() { }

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

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test26").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testScripts();
            testSql();
            testProfiles();
            testCockpit();
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Skripte in db/oradev_mon

    private static String read(String path) throws Exception {
        File f = new File(path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    private static void testScripts() throws Exception {
        System.out.println("Skripte für ORADEV_MON");
        String create = read("db/oradev_mon/00_anlegen.sql");
        String drop = read("db/oradev_mon/99_abbauen.sql");
        String readme = read("db/oradev_mon/LIESMICH.md");
        check("Drei Dateien da: 00_anlegen.sql, 99_abbauen.sql, LIESMICH.md", !create.isEmpty() && !drop.isEmpty() && !readme.isEmpty());
        List<SqlStatement> st = SqlScriptSplitter.split(create);
        List<String> grants = new ArrayList<String>();
        int selects = 0;
        int creates = 0;
        for (SqlStatement s : st) {
            String t = s.getText().replaceAll("\\s+", " ").trim();
            String up = t.toUpperCase();
            if (up.startsWith("GRANT ")) {
                grants.add(up);
            } else if (up.startsWith("SELECT ")) {
                selects++;
            } else if (up.startsWith("CREATE USER ")) {
                creates++;
            }
        }
        check("Ein CREATE USER mit Platzhalter <<PASSWORT>>, ohne Quote und ohne Tablespace", creates == 1
                && create.contains("CREATE USER oradev_mon IDENTIFIED BY <<PASSWORT>>;") && !create.toUpperCase().contains("QUOTA")
                && !create.toUpperCase().contains("DEFAULT TABLESPACE"));
        check("Genau sechs Rechte: CREATE SESSION, SELECT ANY DICTIONARY, READ ANY TABLE, READ auf drei CTXSYS-Sichten: " + grants,
                grants.equals(Arrays.asList("GRANT CREATE SESSION TO ORADEV_MON", "GRANT SELECT ANY DICTIONARY TO ORADEV_MON",
                        "GRANT READ ANY TABLE TO ORADEV_MON", "GRANT READ ON CTXSYS.CTX_INDEXES TO ORADEV_MON",
                        "GRANT READ ON CTXSYS.CTX_PENDING TO ORADEV_MON", "GRANT READ ON CTXSYS.CTX_INDEX_ERRORS TO ORADEV_MON")));
        // nur die Anweisungen, nicht die Kommentare
        StringBuilder all = new StringBuilder();
        for (SqlStatement s : st) {
            all.append(s.getText().replaceAll("--[^\n]*", "").replaceAll("\\s+", " ").toUpperCase()).append(" ; ");
        }
        String up = all.toString();
        check("Nichts, was schreibt oder sperrt: kein SELECT ANY TABLE, keine Rolle, kein CREATE TABLE, kein EXECUTE",
                !up.contains("GRANT SELECT ANY TABLE") && !up.contains(" DBA ") && !up.contains("CTXAPP") && !up.contains("RESOURCE")
                && !up.contains("CREATE TABLE") && !up.contains("GRANT EXECUTE") && !up.contains("UNLIMITED"));
        check("Kontrolle am Ende: " + selects + " Abfragen auf DBA_USERS, DBA_SYS_PRIVS, DBA_TAB_PRIVS, DBA_ROLE_PRIVS",
                selects == 4 && up.contains("FROM DBA_SYS_PRIVS") && up.contains("FROM DBA_TAB_PRIVS") && up.contains("FROM DBA_ROLE_PRIVS"));
        boolean plain = true;
        for (SqlStatement s : st) {
            String t = s.getText().trim().toUpperCase();
            plain &= !t.startsWith("@") && !t.startsWith("CONNECT") && !t.startsWith("DEFINE");
        }
        check("Läuft im Worksheet (kein @, CONNECT, DEFINE)", plain);
        check("Abbauen nur auskommentiert; LIESMICH nennt das Profil „ORADEV_MON“ und READ ANY TABLE",
                drop.contains("-- DROP USER oradev_mon;") && !drop.replaceAll("(?m)^--.*$", "").toUpperCase().contains("DROP USER")
                && readme.contains("„ORADEV_MON“") && readme.contains("READ ANY TABLE"));
    }

    // ------------------------------------------------------------------ Abfragen

    private static void testSql() {
        System.out.println("Abfragen");
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        String dba = s.getDbaSql().toLowerCase();
        String own = s.getOwnSql().toLowerCase();
        check("Elf Spalten, BESITZER vorn: " + String.join(", ", s.getColumns()), s.getColumns().length == 11
                && s.column("BESITZER") == 0 && s.column("INDEX") == 1 && s.column("GROESSE_MB") == 10 && s.isNumeric(s.column("WARTEND")));
        check("DBA-Weg: DBA_INDEXES mit CTXSYS.CTX_INDEXES, CTX_PENDING und CTX_INDEX_ERRORS je Besitzer",
                dba.startsWith("select i.owner,") && dba.contains("from dba_indexes i")
                && dba.contains("left join ctxsys.ctx_indexes c on c.idx_owner = i.owner and c.idx_name = i.index_name")
                && dba.contains("ctxsys.ctx_pending p where p.pnd_index_owner = i.owner")
                && dba.contains("ctxsys.ctx_index_errors e where e.err_index_owner = i.owner")
                && dba.contains("dba_ind_columns") && dba.contains("dba_json_columns jc where jc.owner = i.table_owner"));
        check("Ohne Oracles eigene Schemata, sortiert nach Besitzer und Index",
                dba.contains("i.owner in (select username from dba_users where oracle_maintained = 'n')")
                && dba.endsWith("order by i.owner, i.index_name"));
        check("Ersatz: eigene Sichten wie in Phase 23, BESITZER = USER, keine DBA- oder CTXSYS-Sicht",
                own.startsWith("select user,") && own.contains("from user_indexes i") && own.contains("ctx_user_indexes c")
                && !own.contains("dba_") && !own.contains("ctxsys."));
        check("Probe auf die DBA-Sichten", CockpitText.probeSql().equals("SELECT COUNT(*) FROM dba_indexes WHERE ROWNUM = 1"));
        String seg = CockpitText.segmentsSql(Arrays.asList("CTX_DEMO", "DEMO")).toLowerCase();
        check("Größe über DBA_TABLES, DBA_SEGMENTS, DBA_INDEXES, DBA_LOBS, nur für die Besitzer der Zeilen",
                seg.contains("from dba_tables t") && seg.contains("s.owner = t.owner and s.segment_name = t.table_name")
                && seg.contains("from dba_indexes x") && seg.contains("from dba_lobs l") && seg.contains("in ('ctx_demo', 'demo')")
                && seg.endsWith("group by owner, name") && !seg.contains("user_"));
        List<String[]> ct = new ArrayList<String[]>();
        ct.add(new String[] {"CTX_DEMO", "DR$FUNK_IX$C"});
        ct.add(new String[] {"DEMO", "DR$FUNK_IX#0001$C"});
        String count = CockpitText.countSql(ct);
        check("$C-Zählung mit Besitzer: " + count,
                count.equals("SELECT 'CTX_DEMO', 'DR$FUNK_IX$C', COUNT(*) FROM \"CTX_DEMO\".\"DR$FUNK_IX$C\" UNION ALL"
                        + " SELECT 'DEMO', 'DR$FUNK_IX#0001$C', COUNT(*) FROM \"DEMO\".\"DR$FUNK_IX#0001$C\""));
        check("Partitionen eines fremden Index über DBA_IND_PARTITIONS",
                CockpitText.partitionsSql("CTX_DEMO", "FUNK_IX").equals("SELECT partition_name FROM dba_ind_partitions"
                        + " WHERE index_owner = 'CTX_DEMO' AND index_name = 'FUNK_IX' ORDER BY partition_position"));

        CockpitText.Extra x = new CockpitText.Extra();
        x.waiting.put(CockpitText.key("CTX_DEMO", "FUNK_IX"), 4L);
        x.waiting.put(CockpitText.key("DEMO", "FUNK_IX"), 3L);
        x.bytes.put(CockpitText.key("CTX_DEMO", "FUNK_IX"), 2162688L);
        List<String[]> rows = new ArrayList<String[]>();
        rows.add(new String[] {"CTX_DEMO", "FUNK_IX", "CONTEXT", "FUNKSPRUCH", "TEXT", "INDEXED", "von Hand", "40", "1", "0", null});
        rows.add(new String[] {"DEMO", "FUNK_IX", "CONTEXT", "FUNKSPRUCH", "TEXT", "INDEXED", "von Hand", "3", "0", "1", null});
        List<String[]> m = CockpitText.merge(rows, x);
        check("Gleichnamige Indizes in zwei Schemata bleiben getrennt: CTX_DEMO 1+4, 2,1 MB; DEMO 0+3, ohne Größe",
                "5".equals(m.get(0)[8]) && "2.1".equals(m.get(0)[10]) && "3".equals(m.get(1)[8]) && m.get(1)[10] == null
                && CockpitText.owners(m) == 2);
        String err = CockpitText.errorsScript("CTX_DEMO", "FUNK_IX");
        check("Fehler eines fremden Index über CTXSYS.CTX_INDEX_ERRORS mit Besitzer",
                err.contains("FROM ctxsys.ctx_index_errors") && err.contains("err_index_owner = 'CTX_DEMO'")
                && err.contains("err_index_name = 'FUNK_IX'"));
        String h1 = CockpitText.ownerHeader("CTX_DEMO", "ORADEV_MON", "CTX_DEMO lokal");
        String h2 = CockpitText.ownerHeader("CTX_DEMO", "ORADEV_MON", null);
        check("Kopfzeilen: mit Profil des Besitzers bzw. „Als CTX_DEMO ausführen“, beide als SQL-Kommentar",
                h1.startsWith("-- Worksheet mit dem Profil „CTX_DEMO lokal“") && h2.startsWith("-- Als CTX_DEMO ausführen")
                && h2.contains("ORADEV_MON liest nur") && allComments(h1) && allComments(h2));
    }

    private static boolean allComments(String text) {
        for (String line : text.split("\n")) {
            if (!line.startsWith("-- ")) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ Profil des Besitzers

    private static ConnectionProfile profile(String name, String user, String host, String service) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setHost(host);
        p.setPort(1521);
        p.setService(service);
        p.setUser(user);
        return p;
    }

    private static void testProfiles() {
        System.out.println("Profil des Besitzers");
        ConnectionProfile mon = profile("ORADEV_MON", "ORADEV_MON", "localhost", "PDBORCL");
        ConnectionProfile other = profile("CTX_DEMO woanders", "ctx_demo", "server2", "PDBORCL");
        ConnectionProfile sys = profile("CTX_DEMO als SYSDBA", "CTX_DEMO", "localhost", "PDBORCL");
        sys.setRole(ConnectionRole.SYSDBA);
        ConnectionProfile right = profile("CTX_DEMO lokal", "ctx_demo", "LOCALHOST", "pdborcl");
        List<ConnectionProfile> all = Arrays.asList(mon, other, sys, right);
        check("Gleicher Benutzer (Groß/klein egal), gleiches Ziel, ohne SYSDBA: „CTX_DEMO lokal“",
                CockpitText.profileFor(all, mon, "CTX_DEMO") == right);
        check("Kein Profil für DB02; anderes Ziel zählt nicht",
                CockpitText.profileFor(all, mon, "DB02") == null
                && CockpitText.profileFor(Arrays.asList(mon, other, sys), mon, "CTX_DEMO") == null);
    }

    // ------------------------------------------------------------------ Cockpit

    private static final class Host implements CockpitView.Host {
        SqlRunner runner;
        final List<String[]> scripts = Collections.synchronizedList(new ArrayList<String[]>());
        final List<String> opened = new ArrayList<String>();
        final Map<String, String[]> profiles = new HashMap<String, String[]>();
        String status = "";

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
            return profiles.get(owner);
        }

        @Override
        public void status(String text) {
            status = text;
        }

        @Override
        public String schema() { return "DEMO"; }

        @Override
        public void openTextIndex(String owner, String name) {
            opened.add("Objekt " + owner + "." + name);
        }

        @Override
        public void openTextBench(String owner, String name) {
            opened.add("Werkbank " + owner + "." + name);
        }
    }

    private static int rowOf(List<String[]> rows, String owner, String index) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.TEXT);
        for (int i = 0; i < rows.size(); i++) {
            if (owner.equals(rows.get(i)[s.column("BESITZER")]) && index.equals(rows.get(i)[s.column("INDEX")])) {
                return i;
            }
        }
        return -1;
    }

    private static String cell(List<String[]> rows, String owner, String index, String column) {
        int r = rowOf(rows, owner, index);
        return r < 0 ? null : rows.get(r)[CockpitSection.of(CockpitSection.Kind.TEXT).column(column)];
    }

    private static boolean executed(FakeDb db, String part) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.toUpperCase().contains(part) && !s.toUpperCase().startsWith("SELECT")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean queried(FakeDb db, String part) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.toLowerCase().contains(part)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int executedCount(FakeDb db) {
        synchronized (db.executed) {
            return db.executed.size();
        }
    }

    /** Abfragen des Abschnitts „Oracle Text“ seit {@code from}: DBA-Abfrage, Probe, eigene Abfrage. */
    private static int textQueries(FakeDb db, int from) {
        int n = 0;
        synchronized (db.executed) {
            for (int i = from; i < db.executed.size(); i++) {
                String u = db.executed.get(i).toUpperCase();
                n += u.contains("CTXSYS.CTX_INDEXES C") || u.contains("CTX_USER_INDEXES C")
                        || u.equals("SELECT COUNT(*) FROM DBA_INDEXES WHERE ROWNUM = 1") ? 1 : 0;
            }
        }
        return n;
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

    private static void testCockpit() throws Exception {
        System.out.println("Cockpit über die DBA-Sichten");
        final FakeDb db = new FakeDb();
        db.text = true;
        db.textDba = true;
        final Host host = new Host();
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName("ORADEV_MON");
        p.setService("pdborcl");
        p.setUser("demo");
        OraSession session = cm.open(p, "x".toCharArray());
        host.runner = new SqlRunner(session);
        final CockpitView[] v = new CockpitView[1];
        final JFrame[] f = new JFrame[1];
        ui(() -> {
            v[0] = new CockpitView(host);
            f[0] = new JFrame();
            f[0].setContentPane(v[0]);
            f[0].setSize(1500, 900);
            f[0].setVisible(true);
            v[0].refresh();
        });
        check("Alle sieben Abschnitte gelesen", waitFor(() -> !v[0].isLoading(), 8000));
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            check("Sieben Text-Indizes aus zwei Schemata, über die DBA-Sichten (" + rows.size() + ")", rows.size() == 7
                    && !v[0].isOwnView(CockpitSection.Kind.TEXT) && !v[0].isHidden(CockpitSection.Kind.TEXT)
                    && v[0].getProblem(CockpitSection.Kind.TEXT) == null && v[0].getTextHint() == null);
            check("Wartend je Besitzer: CTX_DEMO.FUNK_IX 0+4, LEUCHTTURM_IX 2+1; DEMO.FUNK_IX 0+3+0, EDGES 1+2: "
                    + cell(rows, "CTX_DEMO", "FUNK_IX", "WARTEND") + ", " + cell(rows, "CTX_DEMO", "LEUCHTTURM_IX", "WARTEND") + ", "
                    + cell(rows, "DEMO", "FUNK_IX", "WARTEND") + ", " + cell(rows, "DEMO", "EDGES_TEXT_IX", "WARTEND"),
                    "4".equals(cell(rows, "CTX_DEMO", "FUNK_IX", "WARTEND")) && "3".equals(cell(rows, "CTX_DEMO", "LEUCHTTURM_IX", "WARTEND"))
                    && "3".equals(cell(rows, "DEMO", "FUNK_IX", "WARTEND")) && "3".equals(cell(rows, "DEMO", "EDGES_TEXT_IX", "WARTEND")));
            check("Größe aus DBA_SEGMENTS je Besitzer: CTX_DEMO.FUNK_IX 2,1, LEUCHTTURM_IX 1,1, DEMO.FUNK_IX 0,6, EDGES 1,1",
                    "2.1".equals(cell(rows, "CTX_DEMO", "FUNK_IX", "GROESSE_MB")) && "1.1".equals(cell(rows, "CTX_DEMO", "LEUCHTTURM_IX", "GROESSE_MB"))
                    && "0.6".equals(cell(rows, "DEMO", "FUNK_IX", "GROESSE_MB")) && "1.1".equals(cell(rows, "DEMO", "EDGES_TEXT_IX", "GROESSE_MB")));
            check("Zweiter Schritt über DBA_SEGMENTS und die $C-Tabellen mit Besitzer, nicht über USER_SEGMENTS",
                    queried(db, "from dba_lobs l") && queried(db, "from \"ctx_demo\".\"dr$funk_ix$c\"")
                    && !queried(db, "from user_lobs l"));
            v[0].select(CockpitSection.Kind.TEXT);
            v[0].setPictureVisible(true);
            check("Zeile unter den Pillen: " + v[0].getPills().getInfo(), v[0].getPills().getInfo()
                    .startsWith("7 Text-Indizes in 2 Schemata · 13 wartend · 1 mit Fehlern · über die DBA-Sichten · Stand "));
            CockpitHistory.Point last = v[0].getHistory().last();
            check("Verlauf merkt die wartenden Zeilen aller Schemata", last != null && last.getTextWaiting() == 13);
        });
        final CockpitPictures.Text[] pic = new CockpitPictures.Text[1];
        check("Bild: Gläser mit „BESITZER.INDEX“, Fehler zuerst, dann die meisten wartenden", waitFor(() -> {
            pic[0] = (CockpitPictures.Text) v[0].getPicture(CockpitSection.Kind.TEXT);
            return pic[0] != null && pic[0].getTubeNames().size() == 7;
        }, 4000) && pic[0].getTubeNames().subList(0, 4).equals(Arrays.asList("DEMO.FUNK_IX", "CTX_DEMO.FUNK_IX",
                "CTX_DEMO.LEUCHTTURM_IX", "DEMO.EDGES_TEXT_IX")));
        shot(f[0].getRootPane(), "cockpit_oracle_text_dba");

        // Skripte: fremder Index mit Profil des Besitzers, ohne Profil, eigener Index
        host.profiles.put("CTX_DEMO", new String[] {"p-ctx", "CTX_DEMO lokal"});
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            v[0].getGrid().selectRow(rowOf(rows, "CTX_DEMO", "FUNK_IX"));
            v[0].runAction();
            v[0].runErrors();
        });
        check("SYNC für CTX_DEMO.FUNK_IX: Worksheet mit dem Profil des Besitzers, Kopfzeile, qualifizierter Name",
                waitFor(() -> script(host, "SYNC CTX_DEMO.FUNK_IX") != null, 4000)
                && "p-ctx".equals(script(host, "SYNC CTX_DEMO.FUNK_IX")[0])
                && script(host, "SYNC CTX_DEMO.FUNK_IX")[2].startsWith("-- Worksheet mit dem Profil „CTX_DEMO lokal“")
                && script(host, "SYNC CTX_DEMO.FUNK_IX")[2].contains("ctx_ddl.sync_index(idx_name => 'CTX_DEMO.FUNK_IX');")
                && queried(db, "from dba_ind_partitions where index_owner = 'ctx_demo'"));
        String[] err = script(host, "Fehler von CTX_DEMO.FUNK_IX");
        check("Fehler ansehen mit Profil des Besitzers: dessen eigene Sicht", err != null && "p-ctx".equals(err[0])
                && err[2].contains("FROM ctx_user_index_errors"));
        host.profiles.clear();
        host.scripts.clear();
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            v[0].getGrid().selectRow(rowOf(rows, "CTX_DEMO", "LEUCHTTURM_IX"));
            v[0].runOptimize();
            v[0].runErrors();
        });
        check("Ohne Profil des Besitzers: aktuelle Verbindung, Kopfzeile „Als CTX_DEMO ausführen“",
                waitFor(() -> script(host, "OPTIMIZE CTX_DEMO.LEUCHTTURM_IX") != null, 4000)
                && script(host, "OPTIMIZE CTX_DEMO.LEUCHTTURM_IX")[0] == null
                && script(host, "OPTIMIZE CTX_DEMO.LEUCHTTURM_IX")[2].startsWith("-- Als CTX_DEMO ausführen")
                && script(host, "OPTIMIZE CTX_DEMO.LEUCHTTURM_IX")[2].contains("ctx_ddl.optimize_index(idx_name => 'CTX_DEMO.LEUCHTTURM_IX'"));
        err = script(host, "Fehler von CTX_DEMO.LEUCHTTURM_IX");
        check("Fehler ohne Profil: über CTXSYS.CTX_INDEX_ERRORS (darf der Lese-Benutzer), ohne Kopfzeile",
                err != null && err[0] == null && err[2].contains("FROM ctxsys.ctx_index_errors")
                && err[2].contains("err_index_owner = 'CTX_DEMO'") && !err[2].contains("ausführen:"));
        host.scripts.clear();
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            v[0].getGrid().selectRow(rowOf(rows, "DEMO", "FUNK_IX"));
            v[0].runAction();
        });
        check("Eigener Index im DBA-Weg: wie bisher, je Partition, ohne Kopfzeile",
                waitFor(() -> script(host, "SYNC FUNK_IX") != null, 4000) && script(host, "SYNC FUNK_IX")[0] == null
                && script(host, "SYNC FUNK_IX")[2].contains("part_name => 'P1'") && script(host, "SYNC FUNK_IX")[2].startsWith("-- SYNC für DEMO.FUNK_IX"));
        check("Ausgeführt wurde nichts", !executed(db, "SYNC_INDEX") && !executed(db, "OPTIMIZE_INDEX")
                && !host.runner.hasOpenTransaction());
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            v[0].openText(rowOf(rows, "CTX_DEMO", "LEUCHTTURM_IX"), false);
            v[0].openText(rowOf(rows, "DEMO", "EDGES_TEXT_IX"), true);
            check("Objektansicht und Werkbank mit dem Besitzer der Zeile (" + host.opened + ")",
                    host.opened.equals(Arrays.asList("Objekt CTX_DEMO.LEUCHTTURM_IX", "Werkbank DEMO.EDGES_TEXT_IX")));
        });
        ui(() -> {
            List<String[]> rows = v[0].getRows(CockpitSection.Kind.TEXT);
            int funk = rowOf(rows, "CTX_DEMO", "FUNK_IX");
            v[0].getGrid().selectRow(funk);
        });
        Thread.sleep(200);
        check("Zeile im Grid zeigt sich im Bild am richtigen Glas (gleichnamige Indizes)",
                waitFor(() -> pic[0].getTubes().getSelectedIndex() == 1, 2000));

        // nur DBA-Sichten, ohne Leserecht auf CTXSYS: eigene Indizes mit Hinweis
        db.textDba = false;
        ui(() -> v[0].refresh());
        check("DBA-Sichten lesbar, CTXSYS-Sichten nicht: eigene Indizes, Hinweis auf das fehlende Recht",
                waitFor(() -> !v[0].isLoading(), 8000) && v[0].getRows(CockpitSection.Kind.TEXT).size() == 5
                && v[0].isOwnView(CockpitSection.Kind.TEXT) && CockpitText.CTXSYS_MISSING.equals(v[0].getTextHint()));
        ui(() -> check("Zeile unter den Pillen nennt den Hinweis: " + v[0].getPills().getInfo(),
                v[0].getPills().getInfo().startsWith("5 eigene Text-Indizes · 6 wartend · 1 mit Fehlern · Stand ")
                && v[0].getPills().getInfo().contains("fehlt das Leserecht auf CTXSYS.CTX_INDEXES")));
        check("Gläser ohne Besitzer, solange es nur einer ist", waitFor(() -> pic[0].getTubeNames().size() == 5
                && pic[0].getTubeNames().get(0).equals("FUNK_IX"), 4000));

        // „Auto“ merkt sich den Weg: eine Abfrage statt drei, der Hinweis bleibt
        final int before = executedCount(db);
        ui(() -> v[0].simulateAutoRefreshForTest());
        check("„Auto“ liest bei derselben Verbindung gleich die eigenen Sichten (keine DBA-Abfrage, keine Probe), Hinweis bleibt",
                waitFor(() -> !v[0].isLoading(), 8000) && textQueries(db, before) == 1
                && CockpitText.CTXSYS_MISSING.equals(v[0].getTextHint()));
        final int before2 = executedCount(db);
        ui(() -> v[0].refresh());
        check("„Aktualisieren“ fragt neu: DBA-Abfrage, Probe, eigene Sicht",
                waitFor(() -> !v[0].isLoading(), 8000) && textQueries(db, before2) == 3);

        // gar keine DBA-Sichten (DB02): wie in Phase 23, ohne Hinweis
        db.dba = false;
        ui(() -> v[0].refresh());
        check("Ohne DBA-Sichten (wie DB02): eigene Indizes, kein Hinweis", waitFor(() -> !v[0].isLoading(), 8000)
                && v[0].getRows(CockpitSection.Kind.TEXT).size() == 5 && v[0].isOwnView(CockpitSection.Kind.TEXT)
                && v[0].getTextHint() == null);

        // DBA-Weg, aber das eigene Schema hat keine Text-Indizes: nur CTX_DEMO
        db.dba = true;
        db.textDba = true;
        db.text = false;
        ui(() -> v[0].refresh());
        check("Nur CTX_DEMO hat Text-Indizes: zwei Zeilen, „in 1 Schema“", waitFor(() -> !v[0].isLoading(), 8000)
                && v[0].getRows(CockpitSection.Kind.TEXT).size() == 2 && !v[0].isOwnView(CockpitSection.Kind.TEXT)
                && v[0].getPills().getInfo().startsWith("2 Text-Indizes in 1 Schema · 7 wartend · 0 mit Fehlern · über die DBA-Sichten"));
        check("Ein Besitzer: Gläser nur mit dem Indexnamen", waitFor(() -> pic[0].getTubeNames().equals(
                Arrays.asList("FUNK_IX", "LEUCHTTURM_IX")), 4000));
        ui(() -> f[0].dispose());
        host.runner.shutdown();
    }

    private static void shot(java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            Thread.sleep(1500);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }
}
