package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoDelta;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoPdf;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSnapshot;
import com.dan.oradev.info.JdbcSource;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;
import com.dan.steuerhaus.thema.Thema;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 31 gegen die echte Datenbank dieses Rechners – und ändert nichts an ihr. Zweimal dasselbe Schema
 * gelesen ergibt keine Änderungen; ein gezielt verfälschter Schnappschuss ergibt genau die eingebauten Änderungen,
 * mit Abschnitt, Marken und Kurzfassung. Das GRANT-Skript belegt genau die fehlenden Projektrechte vor (gegen
 * SESSION_PRIVS) und wird nicht ausgeführt: SESSION_PRIVS ist danach unverändert. Dateien nach {@code build/phase31}.
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils (ohne Angabe DB02), optional als zweites Argument
 * ein fremdes Schema.</p>
 */
public final class Phase31Check {

    private static final String PREFERRED = "DB02";
    private static final List<String> NEEDED = Arrays.asList("CREATE SESSION", "CREATE TABLE", "CREATE VIEW",
            "CREATE SEQUENCE", "CREATE TRIGGER", "CREATE PROCEDURE", "CREATE TYPE", "CREATE MATERIALIZED VIEW",
            "CREATE SYNONYM", "CREATE JOB");

    private static int passed;
    private static int failed;

    private static ConnectionManager manager = new ConnectionManager();

    private Phase31Check() { }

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
        File dir = new File("build/phase31").getAbsoluteFile();
        File snaps = new File(dir, "schnappschuesse");
        snaps.mkdirs();
        try {
            String owner = session.getCurrentSchema();
            List<String> privsBefore = names(runner, "SELECT privilege FROM session_privs ORDER BY privilege");
            own(runner, session, owner, dir, snaps);
            grant(runner, session, owner, dir);
            foreign(runner, session, owner, args.length > 1 ? args[1].toUpperCase() : null, dir);
            List<String> privsAfter = names(runner, "SELECT privilege FROM session_privs ORDER BY privilege");
            check("Nichts vergeben: SESSION_PRIVS vorher und nachher gleich (" + privsBefore.size() + ")",
                    !privsBefore.isEmpty() && privsBefore.equals(privsAfter));
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
            runner.shutdown();
        }
        System.out.println();
        System.out.println("Dateien: " + dir);
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Abfragen

    private static final class Answer {
        List<String[]> rows;
        String error;
    }

    private static Answer query(SqlRunner runner, String sql) throws Exception {
        final Answer a = new Answer();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.query(sql, 100000, new SqlRunner.RowsCallback() {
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

    private static List<String> names(SqlRunner runner, String sql) throws Exception {
        Answer a = query(runner, sql);
        List<String> out = new ArrayList<String>();
        if (a.rows != null) {
            for (String[] r : a.rows) {
                out.add(r[0]);
            }
        } else {
            note("Abfrage gescheitert: " + a.error);
        }
        return out;
    }

    private interface Job<T> {
        T run(JdbcSource src) throws Exception;
    }

    /** Läuft wie im Programm auf dem Ausführungs-Thread der Sitzung. */
    private static <T> T work(SqlRunner runner, Job<T> job) throws Exception {
        final Object[] out = new Object[1];
        final String[] err = new String[1];
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.work((con, watch) -> {
            try {
                return job.run(new JdbcSource(con, watch));
            } catch (java.sql.SQLException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new java.sql.SQLException(ex);
            }
        }, false, new SqlRunner.WorkCallback<T>() {
            @Override
            public void done(T value) {
                out[0] = value;
                done[0] = true;
            }

            @Override
            public void failed(OraError error) {
                err[0] = error.firstLine();
                done[0] = true;
            }
        }));
        if (!waitFor(() -> done[0], 600000)) {
            throw new IllegalStateException("keine Antwort nach zehn Minuten");
        }
        if (err[0] != null) {
            throw new IllegalStateException(err[0]);
        }
        @SuppressWarnings("unchecked")
        T t = (T) out[0];
        return t;
    }

    private static InfoOptions options(OraSession session, String owner, boolean own) {
        return new InfoOptions(owner, own).setProfileName(session.getProfile().getName())
                .setConnection(session.getProfile().getHost() + ":" + session.getProfile().getPort() + "/"
                        + session.getProfile().getService()).setCreatedAt(System.currentTimeMillis());
    }

    private static InfoDelta.Change find(InfoDelta d, InfoDelta.Kind k, String category, String object) {
        for (InfoDelta.Change c : d.getChanges()) {
            if (c.getKind() == k && c.getCategory().equals(category) && c.getObject().equals(object)) {
                return c;
            }
        }
        return null;
    }

    private static void write(InfoDoc doc, File dir, String name) throws Exception {
        InfoMarkdown.write(doc, new File(dir, name + ".md"));
        InfoPdf.write(doc, PrintColors.of(null), new File(dir, name + ".pdf"));
    }

    // ------------------------------------------------------------------ eigenes Schema

    private static void own(SqlRunner runner, OraSession session, String owner, File dir, File snaps) throws Exception {
        System.out.println("Änderungen seit der letzten Claude-Info: " + owner);
        final InfoOptions o1 = options(session, owner, true);
        InfoReader.Data d1 = work(runner, src -> InfoReader.read(src, o1, null, null));
        long t0 = System.nanoTime();
        InfoSnapshot s1 = InfoSnapshot.of(d1, o1, "Lauf 1.md");
        long ms = (System.nanoTime() - t0) / 1000000L;
        File f1 = s1.save(snaps);
        note("Schnappschuss: " + s1.getEntries().size() + " Einträge in " + ms + " ms, " + f1.length() + " Bytes");
        Thread.sleep(1100);
        final InfoOptions o2 = options(session, owner, true);
        InfoReader.Data d2 = work(runner, src -> InfoReader.read(src, o2, null, null));
        InfoSnapshot s2 = InfoSnapshot.of(d2, o2, "Lauf 2.md");
        s2.save(snaps);
        InfoDelta same = InfoDelta.compare(s1, s2);
        check("Zweimal gelesen: keine Änderungen" + (same.isEmpty() ? "" : " – " + same.summary()), same.isEmpty());
        for (InfoDelta.Change c : same.getChanges()) {
            note("  " + c.getKind().label() + " " + c.label() + " " + c.getObject() + ": " + c.detail());
        }
        check("Datei wieder gelesen: dieselben Einträge", InfoSnapshot.read(f1).getEntries().equals(s1.getEntries()));

        List<String> tables = names(runner, "SELECT table_name FROM user_tables WHERE secondary = 'N' AND nested = 'NO'"
                + " AND dropped = 'NO' AND (iot_type IS NULL OR iot_type = 'IOT')"
                + " AND table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " AND table_name NOT IN (SELECT mview_name FROM user_mviews)");
        List<String> missing = new ArrayList<String>();
        for (String t : tables) {
            if (!s2.getEntries().containsKey("tabelle: " + t)) {
                missing.add(t);
            }
        }
        check("Jede Tabelle aus USER_TABLES im Schnappschuss (" + tables.size() + ")" + (missing.isEmpty() ? ""
                : ", fehlt: " + missing), missing.isEmpty());
        List<String> units = names(runner, "SELECT type || ' ' || name FROM user_source WHERE type <> 'TRIGGER'"
                + " AND name NOT LIKE 'BIN$%' GROUP BY type, name");
        List<String> noSum = new ArrayList<String>();
        for (String u : units) {
            if (!s2.getEntries().getOrDefault("code: " + u, "").contains("Prüfsumme ")) {
                noSum.add(u);
            }
        }
        check("Jede PL/SQL-Einheit mit Prüfsumme aus der Datenbank (" + units.size() + ")" + (noSum.isEmpty() ? ""
                : ", ohne: " + noSum), noSum.isEmpty());

        // verfälschter Schnappschuss: genau diese vier Änderungen
        String text = new String(Files.readAllBytes(f1.toPath()), StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        String removedColumn = null;
        String changedCode = null;
        for (String line : text.split("\n")) {
            if (removedColumn == null && line.startsWith("spalte: ")) {
                removedColumn = line.substring(8, line.indexOf('\t'));
                continue;
            }
            if (changedCode == null && line.startsWith("code: ") && line.matches(".*Prüfsumme [0-9a-f]{8}$")) {
                changedCode = line.substring(6, line.indexOf('\t'));
                line = line.substring(0, line.length() - 8) + (line.endsWith("00000000") ? "11111111" : "00000000");
            }
            sb.append(line).append('\n');
        }
        sb.append("recht system: CREATE PLUGGABLE DATABASE\tdirekt\n");
        sb.append("tabelle: PHASE31_GIBTS_NICHT\tnormal\n");
        sb.append("spalte: PHASE31_GIBTS_NICHT.ID\tNUMBER · NOT NULL\n");
        File fake = new File(snaps, "verfaelscht.txt");
        Files.write(fake.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        InfoSnapshot base = InfoSnapshot.read(fake);
        InfoDelta d = InfoDelta.compare(base, s2);
        boolean pluggable = s2.getEntries().containsKey("recht system: CREATE PLUGGABLE DATABASE");
        int expected = (removedColumn == null ? 0 : 1) + (changedCode == null ? 0 : 1) + (pluggable ? 0 : 1) + 1;
        check("Verfälschter Schnappschuss: genau " + expected + " Änderungen (" + d.summary() + ")",
                d.getChanges().size() == expected);
        if (removedColumn != null) {
            check("Fehlende Spalte " + removedColumn + " gilt als neu", find(d, InfoDelta.Kind.NEU, "spalte", removedColumn)
                    != null);
        }
        if (changedCode != null) {
            InfoDelta.Change c = find(d, InfoDelta.Kind.GEAENDERT, "code", changedCode);
            check("Andere Prüfsumme bei " + changedCode + ": „Quelltext geändert“", c != null
                    && c.detail().equals("Quelltext geändert"));
        } else {
            note("Kein PL/SQL im Schema – Prüfsummen-Fall übersprungen");
        }
        InfoDelta.Change gone = find(d, InfoDelta.Kind.ENTFERNT, "tabelle", "PHASE31_GIBTS_NICHT");
        check("Erfundene Tabelle gilt als entfernt, ihre Spalte nicht einzeln", gone != null
                && gone.detail().equals("war: 1 Spalte") && find(d, InfoDelta.Kind.ENTFERNT, "spalte",
                "PHASE31_GIBTS_NICHT.ID") == null);

        // Dokument mit Vergleich und Kurzfassung
        InfoOptions full = options(session, owner, true).setBaseline(base);
        InfoDoc doc = InfoComposer.compose(d2, full, -1);
        String md = InfoMarkdown.render(doc);
        check("Abschnitt „" + InfoComposer.changesHeading(base) + "“ mit der Tabelle der Änderungen",
                md.contains("### " + InfoComposer.changesHeading(base) + "\n")
                && md.contains("| entfernt | Tabelle | PHASE31_GIBTS_NICHT | war: 1 Spalte |"));
        if (removedColumn != null) {
            String table = removedColumn.substring(0, removedColumn.indexOf('.'));
            check("Marke unter der Tabelle " + table, md.contains("### " + table + "\n\nGeändert seit der Claude-Info vom "));
            InfoOptions shortOpt = options(session, owner, true).setBaseline(base).setChangesOnly(true);
            InfoDoc kd = InfoComposer.compose(d2, shortOpt, -1);
            List<String> others = new ArrayList<String>();
            for (String t : tables) {
                if (!t.equals(table) && kd.headings(2).contains(t)) {
                    others.add(t);
                }
            }
            check("Kurzfassung: nur " + table + " unter den Tabellen" + (others.isEmpty() ? "" : ", dazu: " + others),
                    kd.headings(2).contains(table) && others.isEmpty());
            check("Kurzfassung: dieselben Hinweise wie die volle Info", hints(kd).equals(hints(doc)));
            write(kd, dir, "Claude-Info " + owner + " Änderungen");
        }
        write(doc, dir, "Claude-Info " + owner + " mit Vergleich");
    }

    private static List<String> hints(InfoDoc doc) {
        boolean in = false;
        for (InfoDoc.Node n : doc.getNodes()) {
            if (n instanceof InfoDoc.Heading) {
                in = InfoComposer.HINTS.equals(((InfoDoc.Heading) n).getText());
            } else if (in && n instanceof InfoDoc.Bullets) {
                return ((InfoDoc.Bullets) n).getItems();
            }
        }
        return new ArrayList<String>();
    }

    // ------------------------------------------------------------------ GRANT-Skript

    private static void grant(SqlRunner runner, OraSession session, String owner, File dir) throws Exception {
        System.out.println("GRANT-Skript: " + owner);
        final InfoOptions o = options(session, owner, true);
        InfoReader.Data d = work(runner, src -> InfoReader.readRights(src, o));
        GrantScript g = GrantScript.of(d, o, session.getProfile().getUser().toUpperCase());
        Set<String> sess = new HashSet<String>(names(runner, "SELECT privilege FROM session_privs"));
        Set<String> direct = new HashSet<String>(names(runner, "SELECT privilege FROM user_sys_privs"));
        List<String> wrongPre = new ArrayList<String>();
        List<String> wrongPresent = new ArrayList<String>();
        List<GrantScript.Item> pre = new ArrayList<GrantScript.Item>();
        for (GrantScript.Item it : g.getItems()) {
            if (it.getGroup() != GrantScript.Group.PROJECT) {
                if (it.isPreselected()) {
                    pre.add(it);
                }
                continue;
            }
            boolean shouldPre = NEEDED.contains(it.getLabel()) && !sess.contains(it.getLabel());
            if (it.isPreselected() != shouldPre) {
                wrongPre.add(it.getLabel());
            }
            if (it.isPresent() != direct.contains(it.getLabel())) {
                wrongPresent.add(it.getLabel());
            }
            if (it.isPreselected()) {
                pre.add(it);
            }
        }
        check("Vorbelegt genau die fehlenden Projektrechte (gegen SESSION_PRIVS)" + (wrongPre.isEmpty() ? ""
                : ", falsch: " + wrongPre), wrongPre.isEmpty());
        check("„vorhanden“ genau bei direkt vergebenen Rechten (USER_SYS_PRIVS)" + (wrongPresent.isEmpty() ? ""
                : ", falsch: " + wrongPresent), wrongPresent.isEmpty());
        String sql = g.script(pre, true, System.currentTimeMillis());
        boolean all = true;
        for (GrantScript.Item it : pre) {
            all &= sql.contains(it.getSql());
        }
        boolean live = false;
        for (String line : sql.split("\n")) {
            live |= !line.startsWith("--") && (line.contains("REVOKE") || line.contains("QUOTA 0"));
        }
        check("Skript: je vorbelegtem Recht ein GRANT (" + pre.size() + "), nichts Zurücknehmendes ohne Kommentar",
                all && !live && sql.startsWith("-- GRANT-Skript für " + owner));
        note("Weitreichend direkt: " + g.getPowerfulDirect() + "; über Rollen: " + g.getPowerfulViaRole()
                + "; Quota SYSTEM/SYSAUX: " + g.getSystemQuota());
        Files.write(new File(dir, "GRANT " + owner + ".sql").toPath(), sql.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ fremdes Schema

    private static void foreign(SqlRunner runner, OraSession session, String owner, String wanted, File dir)
            throws Exception {
        String other = wanted;
        if (other == null) {
            Answer a = query(runner, "SELECT owner FROM (SELECT t.owner, COUNT(*) n FROM all_tables t JOIN all_users u"
                    + " ON u.username = t.owner WHERE u.oracle_maintained = 'N' AND t.owner <> " + Sql.lit(owner)
                    + " GROUP BY t.owner ORDER BY n DESC, t.owner) WHERE ROWNUM = 1");
            other = a.rows == null || a.rows.isEmpty() ? null : a.rows.get(0)[0];
        }
        if (other == null) {
            note("Kein fremdes Schema mit sichtbaren Tabellen – Lauf für ein fremdes Schema übersprungen");
            return;
        }
        final String schema = other;
        System.out.println("Fremdes Schema: " + schema + " (gelesen als " + owner + ")");
        final InfoOptions o1 = options(session, schema, false);
        InfoSnapshot s1 = InfoSnapshot.of(work(runner, src -> InfoReader.read(src, o1, null, null)), o1, "");
        final InfoOptions o2 = options(session, schema, false);
        InfoSnapshot s2 = InfoSnapshot.of(work(runner, src -> InfoReader.read(src, o2, null, null)), o2, "");
        InfoDelta d = InfoDelta.compare(s1, s2);
        check("Zweimal gelesen: keine Änderungen (" + s2.getEntries().size() + " Einträge)", d.isEmpty());
        final InfoOptions og = options(session, schema, false);
        GrantScript g = GrantScript.of(work(runner, src -> InfoReader.readRights(src, og)), og,
                session.getProfile().getUser().toUpperCase());
        String sql = g.script(new ArrayList<GrantScript.Item>(), true, System.currentTimeMillis());
        check("GRANT-Skript für " + schema + " entsteht (Systemrechte " + (g.isRightsKnown() ? "lesbar" : "nicht lesbar")
                + ")", sql.startsWith("-- GRANT-Skript für " + schema));
        Files.write(new File(dir, "GRANT " + schema + ".sql").toPath(), sql.getBytes(StandardCharsets.UTF_8));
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
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 31: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
