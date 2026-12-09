package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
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
 * Prüft den SQL-Kern gegen die echte Datenbank. Aufruf mit dem Namen eines
 * gespeicherten Verbindungsprofils (ohne Angabe: das erste), das Passwort
 * wird abgefragt.
 *
 * <p>Der Lauf legt im Schema des Profils die Tabelle {@code ORADEV_CHECK_TMP}
 * an, füllt sie mit 450 Zeilen und löscht sie am Ende wieder. Ein Profil mit
 * SYSDBA-Rolle wird abgelehnt.</p>
 */
public final class Phase2DbCheck {

    private static int passed;
    private static int failed;

    private Phase2DbCheck() { }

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
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen; der Test legt eine Tabelle an.");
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
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        final SqlRunner runner = new SqlRunner(session);
        Object owner = new Object();
        try {
            run(runner, owner, "BEGIN EXECUTE IMMEDIATE 'DROP TABLE oradev_check_tmp PURGE'; EXCEPTION WHEN OTHERS THEN NULL; END;\n/", true);
            Rec ddl = run(runner, owner, "CREATE TABLE oradev_check_tmp (id NUMBER PRIMARY KEY, name VARCHAR2(40), "
                    + "angelegt DATE, betrag NUMBER(10,2), notiz CLOB, ort SDO_GEOMETRY);", true);
            check("CREATE TABLE: " + ddl.out.toString().trim(), ddl.errors.isEmpty() && ddl.out.toString().contains("CREATE TABLE ausgeführt"));

            Rec ins = run(runner, owner, "INSERT INTO oradev_check_tmp\nSELECT level, 'Zeile ' || level, DATE '2026-07-01' + level, "
                    + "level / 4, CASE WHEN MOD(level, 3) = 0 THEN NULL ELSE TO_CLOB('Notiz ' || level) END,\n"
                    + "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.78 + level / 10000, 54.0, NULL), NULL, NULL)\n"
                    + "FROM dual CONNECT BY level <= 450;", true);
            check("INSERT meldet 450 Zeilen und eine offene Transaktion", ins.out.toString().contains("450 Zeilen eingefügt")
                    && runner.hasOpenTransaction());

            Rec sel = run(runner, owner, "SELECT * FROM oradev_check_tmp ORDER BY id", false);
            final ResultCursor c = sel.cursors.isEmpty() ? null : sel.cursors.get(0);
            check("SELECT: erste Seite mit 200 Zeilen, weitere vorhanden", c != null && c.getRowCount() == 200 && c.hasMore());
            if (c != null) {
                check("Zellen: " + c.getRow(0)[0] + " | " + c.getRow(0)[1] + " | " + c.getRow(0)[2] + " | " + c.getRow(0)[3]
                        + " | " + c.getRow(0)[4] + " | " + c.getRow(2)[4].getKind() + " | " + c.getRow(0)[5],
                        c.getRow(0)[0].getText().equals("1") && c.getRow(0)[2].getText().equals("2026-07-02")
                        && c.getRow(0)[3].getText().equals("0.25") && c.getRow(0)[4].getText().equals("Notiz 1")
                        && c.getRow(2)[4].isNull() && c.getRow(0)[5].getText().contains("SDO_GEOMETRY"));
                SwingUtilities.invokeAndWait(new Runnable() {
                    @Override
                    public void run() {
                        runner.fetchAll(c, null);
                    }
                });
                long end = System.currentTimeMillis() + 30000;
                while (c.hasMore() && System.currentTimeMillis() < end) {
                    Thread.sleep(20);
                }
                check("Alle laden: 450 Zeilen, vollständig", c.getRowCount() == 450 && !c.hasMore());
            }

            Rec out = run(runner, owner, "BEGIN\n  DBMS_OUTPUT.PUT_LINE('Hallo aus PL/SQL');\n  DBMS_OUTPUT.PUT_LINE(q'[mit 'Hochkomma']');\nEND;\n/", false);
            check("DBMS-Output: " + out.out.toString().replace('\n', ' ').trim(), out.out.toString().contains("DBMS:Hallo aus PL/SQL\nmit 'Hochkomma'"));

            Rec err = run(runner, owner, "SELECT id,\n       gibt_es_nicht\n  FROM oradev_check_tmp", false);
            check("Fehler mit ORA-Nummer und Fehlerstelle: " + (err.errors.isEmpty() ? "-" : err.errors.get(0).firstLine()
                    + " @" + err.errors.get(0).getPosition()), err.errors.size() == 1 && err.errors.get(0).getCode() == 904
                    && err.errors.get(0).getPosition() == "SELECT id,\n       ".length());

            final Rec plan = new Rec();
            runner.explain(SqlScriptSplitter.split("SELECT * FROM oradev_check_tmp WHERE id = 7").get(0), plan);
            await(plan, 30000);
            check("Ausführungsplan kommt an", plan.errors.isEmpty() && plan.out.toString().contains("ORADEV_CHECK_TMP"));

            final Rec slow = new Rec();
            runner.run(owner, SqlScriptSplitter.split("BEGIN DBMS_SESSION.SLEEP(30); END;\n/"), false, slow);
            Thread.sleep(1500);
            long t0 = System.currentTimeMillis();
            runner.cancel();
            await(slow, 20000);
            check("Abbruch einer laufenden Anweisung nach " + (System.currentTimeMillis() - t0) + " ms: "
                    + (slow.errors.isEmpty() ? "-" : slow.errors.get(0).firstLine()), slow.finished && slow.cancelled
                    && slow.errors.size() == 1 && System.currentTimeMillis() - t0 < 15000);

            final Rec rb = new Rec();
            runner.rollback(rb);
            await(rb, 20000);
            Rec cnt = run(runner, owner, "SELECT COUNT(*) FROM oradev_check_tmp", false);
            check("Rollback nimmt die 450 Zeilen zurück", !cnt.cursors.isEmpty() && cnt.cursors.get(0).getRow(0)[0].getText().equals("0")
                    && !runner.hasOpenTransaction());
        } finally {
            Rec drop = run(runner, owner, "DROP TABLE oradev_check_tmp PURGE;", true);
            System.out.println(drop.errors.isEmpty() ? "  Tabelle ORADEV_CHECK_TMP wieder gelöscht"
                    : "  ACHTUNG: ORADEV_CHECK_TMP nicht gelöscht: " + drop.errors.get(0).firstLine());
            runner.shutdown();
            mgr.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }
}
