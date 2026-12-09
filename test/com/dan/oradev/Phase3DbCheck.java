package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft die Katalogabfragen und das Kompilieren der Phase 3 gegen die echte
 * Datenbank. Aufruf mit dem Namen eines gespeicherten Verbindungsprofils
 * (ohne Angabe: das erste), das Passwort wird abgefragt.
 *
 * <p>Der Lauf legt im Schema des Profils die Tabelle {@code ORADEV_CHECK_T3}
 * und die Prozedur {@code ORADEV_CHECK_P3} an und löscht beide am Ende
 * wieder. Sonst liest er nur. Ein Profil mit SYSDBA-Rolle wird abgelehnt.</p>
 */
public final class Phase3DbCheck {

    private static int passed;
    private static int failed;

    private Phase3DbCheck() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static final class Rec implements RunListener {
        final StringBuilder out = new StringBuilder();
        final List<ResultCursor> cursors = new ArrayList<ResultCursor>();
        final List<OraError> errors = new ArrayList<OraError>();
        volatile boolean finished;
        volatile boolean cancelled;

        @Override
        public void statementStarted(SqlStatement s, int index, int total) { }

        @Override
        public void message(Tone tone, String text) {
            out.append(tone).append(':').append(text).append('\n');
        }

        @Override
        public void resultSet(ResultCursor cursor) {
            cursors.add(cursor);
        }

        @Override
        public void statementFailed(SqlStatement s, OraError error) {
            errors.add(error);
            out.append("FEHLER:").append(error.getMessage()).append('\n');
        }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

        @Override
        public void finished(int statements, int errs, long millis, boolean wasCancelled) {
            cancelled = wasCancelled;
            finished = true;
        }
    }

    private static Rec run(SqlRunner r, Object owner, String script, boolean asScript) throws Exception {
        Rec rec = new Rec();
        r.run(owner, SqlScriptSplitter.split(script), asScript, rec);
        await(rec, 60000);
        return rec;
    }

    private static void await(Rec rec, long timeout) throws Exception {
        long end = System.currentTimeMillis() + timeout;
        while (!rec.finished && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() { }
        });
    }

    public static void main(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = null;
        for (ConnectionProfile p : store.list()) {
            if (args.length == 0 || p.getName().equalsIgnoreCase(args[0])) {
                profile = p;
                break;
            }
        }
        if (profile == null) {
            System.out.println("Kein passendes Verbindungsprofil. Erst in Oracle_Developer eine Verbindung anlegen.");
            System.exit(2);
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen; der Test legt eine Tabelle und eine Prozedur an.");
            System.exit(2);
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
            System.exit(2);
        }

        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        ConnectionManager mgr = new ConnectionManager();
        OraSession session = mgr.open(profile, pw);
        final String schema = session.getCurrentSchema();
        System.out.println("Verbunden: " + session.describe() + ", Schema " + schema);
        final SqlRunner runner = new SqlRunner(session);
        Object owner = new Object();
        try {
            run(runner, owner, "BEGIN EXECUTE IMMEDIATE 'DROP TABLE oradev_check_t3 PURGE'; EXCEPTION WHEN OTHERS THEN NULL; END;\n/", true);
            run(runner, owner, "BEGIN EXECUTE IMMEDIATE 'DROP PROCEDURE oradev_check_p3'; EXCEPTION WHEN OTHERS THEN NULL; END;\n/", true);
            Rec ddl = run(runner, owner, "CREATE TABLE oradev_check_t3 (id NUMBER CONSTRAINT oradev_check_t3_pk PRIMARY KEY,"
                    + " name VARCHAR2(40 CHAR) DEFAULT 'x' NOT NULL, betrag NUMBER(10,2), ort SDO_GEOMETRY,"
                    + " CONSTRAINT oradev_check_t3_ck CHECK (betrag >= 0));\n"
                    + "COMMENT ON COLUMN oradev_check_t3.name IS 'Name zum Prüfen';", true);
            check("Prüftabelle angelegt: " + ddl.out.toString().trim().replace('\n', ' '), ddl.errors.isEmpty());

            List<String[]> users = query(runner, Catalog.usersSql());
            boolean self = false;
            for (String[] u : users == null ? new ArrayList<String[]>() : users) {
                self |= u[0].equals(schema);
            }
            check("Benutzerliste: " + (users == null ? "Fehler" : users.size() + " Schemata") + ", das eigene dabei,"
                    + " Oracle-eigene zuletzt", users != null && self && "Y".equals(users.get(users.size() - 1)[1]));

            for (String[] c : Catalog.CATEGORIES) {
                List<String[]> rows = query(runner, Catalog.objectsSql(schema, c[0]));
                check("Objektliste " + c[1] + ": " + (rows == null ? "Fehler " + lastError : rows.size() + " Objekte"), rows != null);
                if (rows != null && "TABLE".equals(c[0])) {
                    String[] mine = null;
                    for (String[] r : rows) {
                        if (r[0].equals("ORADEV_CHECK_T3")) {
                            mine = r;
                        }
                    }
                    check("Prüftabelle steht in der Liste, gültig und als Geo-Tabelle erkannt", mine != null
                            && "VALID".equals(mine[1]) && "J".equals(mine[2]));
                }
            }
            List<String[]> names = query(runner, Catalog.namesSql());
            check("Namen für den Editor: " + (names == null ? "Fehler " + lastError : names.size() + " Tabellen und Views"),
                    names != null && !names.isEmpty());

            Rec cols = run(runner, owner, Catalog.columnsSql(schema, "ORADEV_CHECK_T3"), false);
            ResultCursor cc = cols.cursors.isEmpty() ? null : cols.cursors.get(0);
            check("Spalten: " + (cc == null || !cols.errors.isEmpty() ? cols.out.toString().trim() : describe(cc)), cols.errors.isEmpty() && cc != null && cc.getRowCount() == 4
                    && cc.getRow(1)[1].getText().equals("NAME") && cc.getRow(1)[2].getText().equals("VARCHAR2(40 CHAR)")
                    && cc.getRow(1)[3].getText().equals("nein") && cc.getRow(1)[4].getText().equals("Name zum Prüfen")
                    && cc.getRow(1)[5].getText().trim().equals("'x'") && cc.getRow(2)[2].getText().equals("NUMBER(10,2)")
                    && cc.getRow(3)[2].getText().equals("SDO_GEOMETRY"));
            Rec cons = run(runner, owner, Catalog.constraintsSql(schema, "ORADEV_CHECK_T3"), false);
            ResultCursor kc = cons.cursors.isEmpty() ? null : cons.cursors.get(0);
            check("Constraints: " + (kc == null ? cons.out.toString().trim() : describe(kc)), cons.errors.isEmpty() && kc != null && kc.getRowCount() >= 3
                    && kc.getRow(0)[0].getText().equals("ORADEV_CHECK_T3_PK") && kc.getRow(0)[1].getText().equals("Primärschlüssel")
                    && kc.getRow(0)[2].getText().equals("ID"));
            Rec idx = run(runner, owner, Catalog.indexesSql(schema, "ORADEV_CHECK_T3"), false);
            ResultCursor ic = idx.cursors.isEmpty() ? null : idx.cursors.get(0);
            check("Indizes: " + (ic == null ? idx.out.toString().trim() : describe(ic)), idx.errors.isEmpty() && ic != null && ic.getRowCount() == 1
                    && ic.getRow(0)[2].getText().equals("UNIQUE") && ic.getRow(0)[3].getText().equals("ID"));
            Rec data = run(runner, owner, Catalog.dataSql(schema, "ORADEV_CHECK_T3"), false);
            check("Daten: leere Tabelle lässt sich abfragen" + (data.errors.isEmpty() ? "" : ", aber: "
                    + data.errors.get(0).firstLine()), data.errors.isEmpty() && !data.cursors.isEmpty()
                    && data.cursors.get(0).getColumns().size() == 4);
            List<String[]> tddl = query(runner, Catalog.ddlSql(schema, "ORADEV_CHECK_T3", "TABLE"));
            check("DDL der Tabelle aus DBMS_METADATA: " + (tddl == null ? "Fehler " + lastError
                    : tddl.get(0)[0].trim().split("\\n")[0]), tddl != null && tddl.get(0)[0].trim().startsWith("CREATE TABLE"));

            String bad = "CREATE OR REPLACE PROCEDURE oradev_check_p3 IS\nBEGIN\n    gibt_es_nicht;\nEND oradev_check_p3;\n/\n";
            Rec b = run(runner, owner, bad, true);
            OraError e = b.errors.isEmpty() ? null : b.errors.get(0);
            check("Prozedur mit Fehler: " + (e == null ? b.out.toString().trim() : e.getDetails().toString()), e != null
                    && e.getCode() == 24344 && !e.getDetails().isEmpty() && e.getDetails().get(0).getLine() == 3
                    && e.getDetails().toString().contains("PLS-00201"));
            check("Fehlerstelle zeigt im Text auf das Wort", e != null && !e.getDetails().isEmpty()
                    && bad.startsWith("gibt_es_nicht", e.getDetails().get(0).getOffset()));
            List<String[]> inv = query(runner, Catalog.objectsSql(schema, "PROCEDURE"));
            boolean invalid = false;
            for (String[] r : inv == null ? new ArrayList<String[]>() : inv) {
                invalid |= r[0].equals("ORADEV_CHECK_P3") && "INVALID".equals(r[1]);
            }
            check("Die fehlerhafte Prozedur steht als ungültig in der Liste", invalid);
            Rec g = run(runner, owner, bad.replace("gibt_es_nicht", "NULL"), true);
            check("Korrigierte Prozedur: " + g.out.toString().trim(), g.errors.isEmpty()
                    && g.out.toString().contains("PROCEDURE ORADEV_CHECK_P3 kompiliert"));
            List<String[]> source = query(runner, Catalog.sourceSql(schema, "ORADEV_CHECK_P3", "PROCEDURE"));
            StringBuilder text = new StringBuilder();
            for (String[] r : source == null ? new ArrayList<String[]>() : source) {
                text.append(r[0]);
            }
            check("Quelltext aus ALL_SOURCE beginnt beim Schlüsselwort und hat vier Zeilen: "
                    + text.toString().trim().replace("\n", " | "), source != null && source.size() == 4
                    && text.toString().startsWith("PROCEDURE oradev_check_p3 IS\n"));
            Rec again = run(runner, owner, "CREATE OR REPLACE " + text.toString().trim() + "\n/\n", true);
            check("Der so geladene Quelltext lässt sich unverändert wieder kompilieren", again.errors.isEmpty()
                    && again.out.toString().contains("kompiliert"));
            List<String[]> pddl = query(runner, Catalog.ddlSql(schema, "ORADEV_CHECK_P3", "PROCEDURE"));
            check("DDL der Prozedur aus DBMS_METADATA", pddl != null && pddl.get(0)[0].contains("ORADEV_CHECK_P3"));
        } finally {
            Rec d1 = run(runner, owner, "DROP TABLE oradev_check_t3 PURGE;", true);
            Rec d2 = run(runner, owner, "DROP PROCEDURE oradev_check_p3;", true);
            check("Aufgeräumt: Tabelle und Prozedur gelöscht", d1.errors.isEmpty() && d2.errors.isEmpty());
            runner.shutdown();
            mgr.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static String lastError = "";

    /** Katalogabfrage als Textzeilen; {@code null} bei einem Fehler. */
    private static List<String[]> query(SqlRunner runner, String sql) throws Exception {
        final List<String[]> out = new ArrayList<String[]>();
        final boolean[] state = new boolean[2];
        runner.query(sql, 20000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                out.addAll(rows);
                state[0] = true;
            }

            @Override
            public void failed(OraError error) {
                lastError = error.firstLine();
                state[0] = true;
                state[1] = true;
            }
        });
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end) {
            final boolean[] done = new boolean[1];
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    done[0] = state[0];
                }
            });
            if (done[0]) {
                break;
            }
            Thread.sleep(20);
        }
        return state[1] || !state[0] ? null : out;
    }

    private static String describe(ResultCursor c) {
        StringBuilder sb = new StringBuilder(c.getRowCount() + " Zeilen");
        for (int i = 0; i < Math.min(4, c.getRowCount()); i++) {
            sb.append(i == 0 ? ": " : " | ");
            for (int k = 0; k < c.getRow(i).length; k++) {
                sb.append(k == 0 ? "" : ", ").append(c.getRow(i)[k].getText());
            }
        }
        return sb.toString();
    }
}
