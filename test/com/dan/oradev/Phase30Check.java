package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoPdf;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSql;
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
 * Prüft Phase 30 gegen die echte Datenbank dieses Rechners: Liest die
 * Claude-Info des eigenen Schemas dieselben Tabellen, Spalten, Sequenzen,
 * Views, Schlüssel, Rechte, Text-Indizes und Geometriespalten wie unabhängige
 * Abfragen auf die USER_-Sichten? Ist DBMS_METADATA danach wieder im
 * Ausgangszustand, und blieb die Sitzung ohne offene Transaktion? Dazu ein
 * kurzer Lauf für ein fremdes Schema. Die Dateien (PDF und Markdown) legt der
 * Lauf nach {@code build/phase30} – die Markdown-Datei ist die, die Claude liest.
 *
 * <p>Der Lauf liest nur. Aufruf mit dem Namen eines gespeicherten
 * Verbindungsprofils (ohne Angabe DB02), optional als zweites Argument ein
 * fremdes Schema.</p>
 */
public final class Phase30Check {

    private static final String PREFERRED = "DB02";

    private static int passed;
    private static int failed;

    private static ConnectionManager manager = new ConnectionManager();

    private Phase30Check() { }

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
        File dir = new File("build/phase30").getAbsoluteFile();
        dir.mkdirs();
        try {
            String owner = session.getCurrentSchema();
            own(runner, session, owner, dir);
            foreign(runner, session, owner, args.length > 1 ? args[1].toUpperCase() : null, dir);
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

    private static final class Run {
        InfoReader.Counts counts;
        InfoReader.Data data;
        String error;
    }

    /** Zählen und Lesen wie im Programm: auf dem Ausführungs-Thread der Sitzung. */
    private static Run read(SqlRunner runner, InfoOptions opt) throws Exception {
        final Run run = new Run();
        final boolean[] done = new boolean[2];
        SwingUtilities.invokeAndWait(() -> {
            runner.work((con, watch) -> InfoReader.counts(new JdbcSource(con, watch), opt.getOwner(), opt.isOwn()), false,
                    new SqlRunner.WorkCallback<InfoReader.Counts>() {
                        @Override
                        public void done(InfoReader.Counts value) {
                            run.counts = value;
                            done[0] = true;
                        }

                        @Override
                        public void failed(OraError error) {
                            run.error = "Zählen: " + error.firstLine();
                            done[0] = true;
                        }
                    });
            runner.work((con, watch) -> InfoReader.read(new JdbcSource(con, watch), opt, null, null), false,
                    new SqlRunner.WorkCallback<InfoReader.Data>() {
                        @Override
                        public void done(InfoReader.Data value) {
                            run.data = value;
                            done[1] = true;
                        }

                        @Override
                        public void failed(OraError error) {
                            run.error = "Lesen: " + error.firstLine();
                            done[1] = true;
                        }
                    });
        });
        if (!waitFor(() -> done[0] && done[1], 600000)) {
            run.error = "keine Antwort nach zehn Minuten";
        }
        return run;
    }

    // ------------------------------------------------------------------ eigenes Schema

    private static void own(SqlRunner runner, OraSession session, String owner, File dir) throws Exception {
        System.out.println("Claude-Info " + owner + " (eigenes Schema, mit Bodies)");
        InfoOptions opt = new InfoOptions(owner, true).setBodies(true)
                .setProject("Prüflauf Phase 30").setTask("Claude-Info gegen die echte Datenbank.")
                .setProfileName(session.getProfile().getName())
                .setConnection(session.getProfile().getHost() + ":" + session.getProfile().getPort() + "/"
                        + session.getProfile().getService());
        long t0 = System.currentTimeMillis();
        Run run = read(runner, opt);
        check("Zählen und Lesen ohne Abbruch" + (run.error == null ? "" : ": " + run.error), run.error == null
                && run.data != null && run.counts != null);
        if (run.data == null) {
            return;
        }
        note(run.data.getStatements() + " Anweisungen in " + (System.currentTimeMillis() - t0) + " ms");
        timings(run.data, new File(dir, "Zeiten " + owner + ".txt"));
        InfoDoc doc = InfoComposer.compose(run.data, opt, -1);
        long tokens = InfoMarkdown.tokens(InfoMarkdown.render(doc));
        doc = InfoComposer.compose(run.data, opt, tokens);
        File md = new File(dir, "Claude-Info " + owner + ".md");
        File pdf = new File(dir, "Claude-Info " + owner + ".pdf");
        InfoMarkdown.write(doc, md);
        InfoPdf.Result r = InfoPdf.write(doc, PrintColors.of(null), pdf);
        String text = new String(Files.readAllBytes(md.toPath()), StandardCharsets.UTF_8);
        PdfProbe probe = new PdfProbe(Files.readAllBytes(pdf.toPath()));
        check("PDF gültig, " + r.getPages() + " Seiten; Markdown ca. " + tokens + " Tokens",
                probe.problem == null && probe.pageCount() == r.getPages());
        long est = run.counts.estimateTokens(true, false);
        note("Schätzung im Dialog: " + est + " Tokens, geschrieben: " + tokens);
        check("Schätzung liegt in der richtigen Größenordnung (Faktor 3)", est * 3 >= tokens && tokens * 3 >= est);

        String o = Sql.lit(owner);
        List<String> tables = names(runner, "SELECT t.table_name FROM user_tables t WHERE t.nested = 'NO'"
                + " AND t.secondary = 'N' AND t.dropped = 'NO' AND (t.iot_type IS NULL OR t.iot_type = 'IOT')"
                + " AND t.table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND t.table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " AND NOT EXISTS (SELECT 1 FROM user_mviews v WHERE v.mview_name = t.table_name) ORDER BY 1");
        check("Zählung im Dialog: " + run.counts.tables + " Tabellen (USER_TABLES ohne Hilfstabellen: " + tables.size()
                + ")", run.counts.tables >= tables.size());
        List<String> missing = new ArrayList<String>();
        for (String t : tables) {
            if (!text.contains("\n### " + t + "\n")) {
                missing.add(t);
            }
        }
        check("Jede Tabelle hat ihren Abschnitt (" + tables.size() + ")" + (missing.isEmpty() ? "" : ", fehlt: " + missing),
                missing.isEmpty());
        // Spalten je Tabelle
        Answer cols = query(runner, "SELECT table_name, column_name FROM user_tab_cols WHERE hidden_column = 'NO'"
                + " ORDER BY table_name, column_id");
        int colCount = 0;
        List<String> colMissing = new ArrayList<String>();
        Set<String> tableSet = new HashSet<String>(tables);
        for (String[] c : cols.rows == null ? new ArrayList<String[]>() : cols.rows) {
            if (!tableSet.contains(c[0])) {
                continue;
            }
            colCount++;
            String section = section(text, "\n### " + c[0] + "\n");
            if (!section.contains("\n| " + c[1] + " | ")) {
                colMissing.add(c[0] + "." + c[1]);
            }
        }
        check("Jede Spalte steht in der Tabelle ihres Abschnitts (" + colCount + ")"
                + (colMissing.isEmpty() ? "" : ", fehlt: " + first(colMissing)), colMissing.isEmpty() && cols.rows != null);
        List<String> seqs = names(runner, "SELECT sequence_name FROM user_sequences"
                + " WHERE NOT REGEXP_LIKE(sequence_name, '^MDRS_[0-9A-F]+\\$$') ORDER BY 1");
        check("Jede eigene Sequenz steht in der Liste (" + seqs.size() + ")", containsAll(text, seqs, "| ", " |"));
        List<String> helpers = names(runner, "SELECT sequence_name FROM user_sequences"
                + " WHERE REGEXP_LIKE(sequence_name, '^MDRS_[0-9A-F]+\\$$')");
        check("Hilfssequenzen räumlicher Indizes ausgeblendet (" + helpers.size() + ")", !text.contains("| MDRS_")
                && !text.contains("CREATE SEQUENCE MDRS_") && (helpers.isEmpty() || text.contains("Ausgeblendet: "
                + helpers.size() + " Hilfssequenz")));
        List<String> views = names(runner, "SELECT view_name FROM user_views ORDER BY 1");
        check("Jede View hat ihren Abschnitt mit CREATE OR REPLACE (" + views.size() + ")",
                containsAll(text, views, "\n#### ", "\n") && containsAll(text, views, "CREATE OR REPLACE VIEW ", " AS\n"));
        List<String> pks = new ArrayList<String>();
        List<String> fks = new ArrayList<String>();
        Answer keys = query(runner, "SELECT constraint_name, table_name, constraint_type FROM user_constraints"
                + " WHERE constraint_type IN ('P','R') ORDER BY 1");
        for (String[] k : keys.rows == null ? new ArrayList<String[]>() : keys.rows) {
            if (tableSet.contains(k[1])) {
                ("P".equals(k[2]) ? pks : fks).add(k[0]);
            }
        }
        check("Jeder Primärschlüssel steht da (" + pks.size() + ")", containsAll(text, pks, "| ", " | Primärschlüssel |"));
        check("Jeder Fremdschlüssel steht in den Beziehungen (" + fks.size() + ")",
                containsAll(section(text, "\n## 6 Beziehungen\n"), fks, " | ", " | "));
        List<String> trg = names(runner, "SELECT trigger_name FROM user_triggers ORDER BY 1");
        check("Jeder Trigger hat seinen Text (" + trg.size() + ")", containsAll(text, trg, "\n#### ", ""));
        List<String> pkgs = names(runner, "SELECT object_name FROM user_objects WHERE object_type = 'PACKAGE' ORDER BY 1");
        check("Jedes Package mit Spezifikation (" + pkgs.size() + ")", containsAll(text, pkgs, "#### Package ", "\n"));

        // Rechte
        List<String> sp = names(runner, "SELECT privilege FROM session_privs");
        int yes = 0;
        for (String p : InfoSql.CAN_PRIVILEGES) {
            boolean has = sp.contains(p);
            if (text.contains("| " + p + " | " + (has ? "ja" : "nein") + " |")) {
                yes++;
            }
        }
        check("Kann-Liste stimmt mit SESSION_PRIVS (" + yes + " von " + InfoSql.CAN_PRIVILEGES.size() + ")",
                yes == InfoSql.CAN_PRIVILEGES.size());
        Answer dba = query(runner, "SELECT COUNT(*) FROM (SELECT 1 FROM dba_tables WHERE ROWNUM = 1)");
        check("Lesbarkeit von DBA_TABLES wie im eigenen Versuch (" + (dba.error == null ? "lesbar" : "nicht lesbar") + ")",
                text.contains("| DBA_TABLES | " + (dba.error == null ? "ja |" : "nein (")));

        // Hinweise aus Nachtrag 30b
        String hintText = section(text, "\n### Hinweise für Claude\n");
        List<String> strong = new ArrayList<String>();
        for (String p : sp) {
            if (InfoComposer.POWERFUL.contains(p) || p.contains(" ANY ")) {
                strong.add(p);
            }
        }
        check("Hinweis „Weitreichende Rechte“ genau dann, wenn SESSION_PRIVS solche hat (" + strong.size() + ")",
                strong.isEmpty() != hintText.contains("Weitreichende Rechte"));
        List<String> sysQuota = names(runner, "SELECT tablespace_name FROM user_ts_quotas"
                + " WHERE tablespace_name IN ('SYSTEM', 'SYSAUX') AND max_bytes <> 0");
        check("Hinweis „Quota auch auf SYSTEM/SYSAUX“ genau dann, wenn eingetragen " + sysQuota,
                sysQuota.isEmpty() != hintText.contains("Quota auch auf"));
        List<String> nlsDiff = names(runner, "SELECT d.parameter FROM nls_database_parameters d"
                + " JOIN nls_session_parameters s ON s.parameter = d.parameter"
                + " WHERE d.parameter IN ('NLS_DATE_FORMAT', 'NLS_TIMESTAMP_FORMAT', 'NLS_NUMERIC_CHARACTERS',"
                + " 'NLS_LANGUAGE', 'NLS_TERRITORY', 'NLS_SORT', 'NLS_COMP') AND s.value <> d.value");
        check("Hinweis „NLS: Die Sitzung … weicht ab“ genau dann, wenn NLS abweicht " + nlsDiff,
                nlsDiff.isEmpty() != hintText.contains("NLS: Die Sitzung"));
        List<String> sysNamed = names(runner, "SELECT c.constraint_name FROM user_constraints c"
                + " JOIN user_tables t ON t.table_name = c.table_name"
                + " WHERE c.generated = 'GENERATED NAME' AND c.constraint_type IN ('P', 'U', 'R')"
                + " AND t.secondary = 'N' AND t.nested = 'NO' AND t.dropped = 'NO'"
                + " AND t.table_name NOT LIKE 'MDRT\\_%$' ESCAPE '\\' AND t.table_name NOT LIKE 'MDXT\\_%$' ESCAPE '\\'"
                + " AND t.table_name NOT IN (SELECT mview_name FROM user_mviews)");
        if (!sysNamed.isEmpty()) {
            check("Hinweis „Systemnamen (SYS_C…)“ steht da (" + sysNamed.size() + " PK/UK/FK mit Systemnamen)",
                    hintText.contains("Systemnamen (SYS_C…)"));
        }

        // Spatial und Text
        Answer geo = query(runner, "SELECT table_name, column_name FROM user_sdo_geom_metadata ORDER BY 1, 2");
        if (geo.rows == null) {
            note("USER_SDO_GEOM_METADATA nicht lesbar: " + geo.error);
        } else {
            List<String> gm = new ArrayList<String>();
            for (String[] g : geo.rows) {
                if (!section(text, "\n## 8 Spatial\n").contains("| " + g[0] + " | " + g[1] + " | ")) {
                    gm.add(g[0] + "." + g[1]);
                }
            }
            check("Jede Geometriespalte aus USER_SDO_GEOM_METADATA steht in Kapitel 8 (" + geo.rows.size() + ")"
                    + (gm.isEmpty() ? "" : ", fehlt: " + gm), gm.isEmpty());
        }
        Answer ctx = query(runner, "SELECT idx_name FROM ctx_user_indexes ORDER BY 1");
        if (ctx.rows == null) {
            note("CTX_USER_INDEXES nicht lesbar: " + ctx.error);
        } else {
            List<String> ti = new ArrayList<String>();
            for (String[] x : ctx.rows) {
                ti.add(x[0]);
            }
            check("Jeder Text-Index steht in Kapitel 9 (" + ti.size() + ")",
                    containsAll(section(text, "\n## 9 Oracle Text und JSON\n"), ti, "| ", " | "));
        }

        // DDL und Rückstellung
        note("DDL: " + run.data.getDdlNote());
        if (run.data.getDdlProblem() != null) {
            note("DDL: " + run.data.getDdlProblem());
        }
        check("DDL je Tabelle im Anhang (" + tables.size() + ")", run.data.getDdlProblem() == null
                && containsAll(section(text, "\n## Anhang A: DDL\n"), tables, "\n#### ", "\n"));
        String heap = null;
        Answer h = query(runner, "SELECT table_name FROM user_tables WHERE temporary = 'N' AND iot_type IS NULL"
                + " AND secondary = 'N' AND nested = 'NO' AND table_name NOT LIKE 'BIN$%'"
                + " AND table_name NOT IN (SELECT table_name FROM user_external_tables) AND ROWNUM = 1");
        if (h.rows != null && !h.rows.isEmpty()) {
            heap = h.rows.get(0)[0];
        }
        if (heap != null) {
            Answer d = query(runner, "SELECT DBMS_METADATA.GET_DDL('TABLE', " + Sql.lit(heap) + ", " + o + ") FROM dual");
            String ddl = d.rows == null || d.rows.isEmpty() ? "" : d.rows.get(0)[0];
            String inInfo = section(section(text, "\n## Anhang A: DDL\n"), "\n#### " + heap + "\n");
            check("DBMS_METADATA danach wieder im Ausgangszustand (" + heap + ": mit Segment-Angaben,"
                    + " in der Info ohne)", (ddl.contains("PCTFREE") || ddl.contains("TABLESPACE")
                    || ddl.contains("SEGMENT CREATION")) && !inInfo.contains("PCTFREE") && !inInfo.contains("TABLESPACE"));
        }
        check("Keine Passwörter: weder PASSWORD noch IDENTIFIED BY im Text", !text.toUpperCase().contains("IDENTIFIED BY")
                && !text.toUpperCase().contains("PASSWORD"));
        note("Hinweise für Claude:");
        boolean in = false;
        for (String line : text.split("\n")) {
            if (line.startsWith("### Hinweise für Claude")) {
                in = true;
            } else if (in && line.startsWith("## ")) {
                break;
            } else if (in && line.startsWith("- ")) {
                System.out.println("          " + line);
            }
        }
    }

    /**
     * Die langsamsten Abfragen und die Summen je Gruppe (DDL, Sichtprüfungen), für die nächste Verbesserung; dazu alle
     * Zeiten in {@code file} (absteigend, mit Zahl der Aufrufe), damit Claude sie direkt lesen kann.
     */
    private static void timings(InfoReader.Data data, File file) {
        writeTimings(data, file);
        java.util.Map<String, Long> groups = new java.util.TreeMap<String, Long>();
        java.util.Map<String, Integer> sizes = new java.util.TreeMap<String, Integer>();
        List<java.util.Map.Entry<String, Long>> single = new ArrayList<java.util.Map.Entry<String, Long>>();
        long total = 0;
        for (java.util.Map.Entry<String, Long> e : data.getTimings().entrySet()) {
            String k = e.getKey();
            total += e.getValue();
            String g = k.startsWith("CI:ddl:TABLE:") ? "DDL je Tabelle (einzeln)" : k.startsWith("CI:ddl:INDEX:")
                    ? "DDL je Index (einzeln)"
                    : k.startsWith("CI:probe:") ? "Sichtprüfungen" : k.startsWith("CI:sample:") ? "Beispielzeilen" : null;
            if (g != null) {
                groups.merge(g, e.getValue(), Long::sum);
                sizes.merge(g, 1, Integer::sum);
            } else {
                single.add(e);
            }
        }
        single.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        note("Dauer der Abfragen zusammen " + total + " ms; die langsamsten:");
        for (int i = 0; i < Math.min(12, single.size()); i++) {
            System.out.println(String.format("          %7d ms  %s", single.get(i).getValue(), single.get(i).getKey()));
        }
        for (java.util.Map.Entry<String, Long> e : groups.entrySet()) {
            System.out.println(String.format("          %7d ms  %s (%d Aufrufe)", e.getValue(), e.getKey(),
                    sizes.get(e.getKey())));
        }
    }

    /** Alle Zeiten je Marke als Textdatei: Dauer, Aufrufe, Marke; oben die Summen. */
    private static void writeTimings(InfoReader.Data data, File file) {
        List<java.util.Map.Entry<String, Long>> all = new ArrayList<java.util.Map.Entry<String, Long>>(
                data.getTimings().entrySet());
        all.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long total = 0;
        for (java.util.Map.Entry<String, Long> e : all) {
            total += e.getValue();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# Zeiten der Claude-Info, ").append(new java.util.Date()).append('\n');
        sb.append("# Lesen gesamt ").append(data.getMillis()).append(" ms, davon in Abfragen ").append(total)
                .append(" ms; ").append(data.getStatements()).append(" Anweisungen; DDL: ")
                .append(data.getDdlNote()).append('\n');
        sb.append("#      ms  Aufrufe  Marke\n");
        for (java.util.Map.Entry<String, Long> e : all) {
            Integer c = data.getCalls().get(e.getKey());
            sb.append(String.format("%8d  %7d  %s%n", e.getValue(), c == null ? 1 : c, e.getKey()));
        }
        try {
            Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            note("Alle Zeiten: " + file);
        } catch (java.io.IOException ex) {
            note("Zeiten nicht geschrieben: " + ex.getMessage());
        }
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
        System.out.println("Claude-Info " + other + " (fremdes Schema, gelesen als " + owner + ")");
        InfoOptions opt = new InfoOptions(other, false).setProfileName(session.getProfile().getName());
        Run run = read(runner, opt);
        check("Lesen ohne Abbruch" + (run.error == null ? "" : ": " + run.error), run.error == null && run.data != null);
        if (run.data == null) {
            return;
        }
        timings(run.data, new File(dir, "Zeiten " + other + ".txt"));
        InfoDoc doc = InfoComposer.compose(run.data, opt, -1);
        File md = new File(dir, "Claude-Info " + other + ".md");
        InfoMarkdown.write(doc, md);
        InfoPdf.write(doc, PrintColors.of(null), new File(dir, "Claude-Info " + other + ".pdf"));
        String text = new String(Files.readAllBytes(md.toPath()), StandardCharsets.UTF_8);
        List<String> visible = names(runner, "SELECT table_name FROM all_tables WHERE owner = " + Sql.lit(other)
                + " AND secondary = 'N' AND nested = 'NO' AND dropped = 'NO' AND ROWNUM <= 20");
        List<String> miss = new ArrayList<String>();
        for (String t : visible) {
            if (!text.contains("\n### " + t + "\n")) {
                miss.add(t);
            }
        }
        check("Sichtbare Tabellen stehen da (" + visible.size() + " geprüft)" + (miss.isEmpty() ? "" : ", fehlt: " + miss),
                miss.isEmpty());
        check("Als fremdes Schema gekennzeichnet, Kapitel vollständig", text.contains("(fremdes Schema, gelesen als")
                && doc.headings(1).containsAll(Arrays.asList(InfoComposer.CH_BRIEF, InfoComposer.CH_RIGHTS,
                        InfoComposer.CH_TABLES, InfoComposer.CH_DDL)));
        if (run.data.getDdlProblem() != null) {
            note("DDL des fremden Schemas: " + run.data.getDdlProblem());
        }
    }

    // ------------------------------------------------------------------ Hilfen

    /** Text eines Abschnitts: ab der Überschrift bis zur nächsten gleich hohen oder höheren. */
    private static String section(String text, String heading) {
        int a = text.indexOf(heading);
        if (a < 0) {
            return "";
        }
        int level = heading.trim().indexOf(' ');
        int b = a + heading.length();
        while (true) {
            int n = text.indexOf("\n#", b);
            if (n < 0) {
                return text.substring(a);
            }
            int hashes = 0;
            while (n + 1 + hashes < text.length() && text.charAt(n + 1 + hashes) == '#') {
                hashes++;
            }
            if (hashes <= level && n + 1 + hashes < text.length() && text.charAt(n + 1 + hashes) == ' ') {
                return text.substring(a, n);
            }
            b = n + 1;
        }
    }

    private static boolean containsAll(String text, List<String> names, String before, String after) {
        for (String n : names) {
            if (!text.contains(before + n + after)) {
                note("nicht gefunden: " + before.trim() + n + after.trim());
                return false;
            }
        }
        return true;
    }

    private static String first(List<String> l) {
        return l.size() <= 5 ? l.toString() : l.subList(0, 5) + " und " + (l.size() - 5) + " weitere";
    }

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
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 30: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
