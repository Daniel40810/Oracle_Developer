package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.Sql;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Legt einen Benutzer nach Plan an, Schritt für Schritt: Ordner prüfen, Anweisungen ausführen, probeweise anmelden,
 * PDF schreiben, Verbindung einrichten. DDL lässt sich nicht zurückrollen; darum hält der Lauf beim ersten Fehler an.
 * Danach geht es mit {@link #run} an derselben Stelle weiter, mit {@link #skip} ohne diesen Schritt, oder
 * {@link #undo} entfernt, was dieser Lauf angelegt hat.
 *
 * <p>Läuft nicht auf dem EDT. Die Anweisungen gehen an Historie und Protokoll vorbei: Im CREATE USER steht das
 * Passwort.</p>
 */
public final class UserCreator {

    /** Stand eines Schritts. */
    public enum State { OPEN, RUNNING, DONE, FAILED, SKIPPED }

    /** Ein Schritt in der Liste. */
    public final class Task {
        private final String label;
        private final boolean skippable;
        private final Action action;
        private volatile State state = State.OPEN;
        private volatile String detail = "";

        Task(String label, boolean skippable, Action action) {
            this.label = label;
            this.skippable = skippable;
            this.action = action;
        }

        public String getLabel() { return label; }
        public State getState() { return state; }
        /** Ergebnis oder Fehlertext. */
        public String getDetail() { return detail; }
        /** Darf der Schritt entfallen, wenn er scheitert? Ein einzelnes Recht ja, der Benutzer selbst nicht. */
        public boolean isSkippable() { return skippable; }
    }

    private interface Action {
        /** Führt den Schritt aus; liefert einen kurzen Zusatz für die Liste oder {@code null}. */
        String run() throws Exception;
    }

    /** Was der Lauf vom Programm braucht. */
    public interface Env {
        /** Meldet sich probeweise an und wieder ab; wirft, wenn es nicht geht. */
        void testLogin(ConnectionProfile profile, char[] password) throws Exception;

        /** Richtet die Verbindung dauerhaft ein, mit gemerktem Passwort. */
        void saveConnection(ConnectionProfile profile, char[] password) throws Exception;

        /** Entfernt eine eben eingerichtete Verbindung wieder. */
        void removeConnection(ConnectionProfile profile) throws Exception;

        /** Akzentfarbe für das PDF. */
        java.awt.Color accent();
    }

    /** Hört auf Fortschritt; beliebiger Thread. */
    public interface Listener {
        void changed();
    }

    private final UserPlan plan;
    private final AccessFolder folder;
    private final Env env;
    private final long now;
    private final List<Task> tasks = new ArrayList<Task>();
    private final ConnectionProfile profile;

    private Connection dba;
    private boolean userCreated;
    private boolean tablespaceCreated;
    private boolean connectionSaved;
    private String expiry;
    private volatile File pdf;

    public UserCreator(UserPlan plan, AccessFolder folder, Env env, long now) {
        this.plan = plan;
        this.folder = folder;
        this.env = env;
        this.now = now;
        this.profile = plan.toProfile();
        build();
    }

    public UserPlan getPlan() { return plan; }
    public List<Task> getTasks() { return Collections.unmodifiableList(tasks); }
    public File getPdf() { return pdf; }
    /** Das Profil der neuen Verbindung (auch wenn sie nicht dauerhaft eingerichtet wird). */
    public ConnectionProfile getProfile() { return profile; }
    public boolean isUserCreated() { return userCreated; }
    public boolean isConnectionSaved() { return connectionSaved; }
    /** Ablauf des Passworts als {@code TT.MM.JJJJ}; {@code null}: läuft nicht ab oder noch unbekannt. */
    public String getExpiry() { return expiry; }

    private void build() {
        tasks.add(new Task("Ordner für das PDF", false, () -> {
            folder.prepare();
            return folder.state() == AccessFolder.State.IGNORED ? "von Git ausgeblendet" : "in keinem Git-Repository";
        }));
        for (UserPlan.Stmt s : plan.statements()) {
            tasks.add(new Task(s.getLabel(), s.getKind() == UserPlan.Kind.GRANT, () -> {
                exec(s.getSql());
                if (s.getKind() == UserPlan.Kind.USER) {
                    userCreated = true;
                    readExpiry();
                    return expiry == null ? "Passwort läuft nicht ab" : "Passwort gilt bis " + expiry;
                }
                tablespaceCreated |= s.getKind() == UserPlan.Kind.TABLESPACE;
                return s.getResult() == null ? null : UserCatalog.rows(dba, s.getResult(), 1).get(0)[0];
            }));
        }
        tasks.add(new Task("Probeanmeldung als " + plan.getName(), true, () -> {
            env.testLogin(profile, plan.password.clone());
            return "angemeldet und wieder abgemeldet";
        }));
        tasks.add(new Task("PDF mit den Zugangsdaten", true, () -> {
            File f = folder.file(plan.pdfName(now));
            AccessPdf.write(plan, this, env.accent(), f, now);
            pdf = f;
            return f.getName();
        }));
        if (plan.isConnection()) {
            tasks.add(new Task("Verbindung „" + profile.getName() + "“ einrichten", true, () -> {
                env.saveConnection(profile, plan.password.clone());
                connectionSaved = true;
                return "Passwort im Windows-Tresor";
            }));
        }
    }

    private void readExpiry() {
        try {
            List<String[]> r = UserCatalog.rows(dba, "SELECT TO_CHAR(expiry_date, 'DD.MM.YYYY') FROM dba_users WHERE username = "
                    + Sql.lit(plan.getName()), 1);
            expiry = r.isEmpty() ? null : r.get(0)[0];
        } catch (SQLException ex) {
            expiry = null;
        }
    }

    // ------------------------------------------------------------------ Ablauf

    /** Führt alle offenen Schritte aus; {@code true}, wenn keiner mehr offen ist. Hält beim ersten Fehler an. */
    public boolean run(Connection con, Listener l) {
        dba = con;
        for (Task t : tasks) {
            if (t.state == State.DONE || t.state == State.SKIPPED) {
                continue;
            }
            t.state = State.RUNNING;
            t.detail = "";
            l.changed();
            try {
                String d = t.action.run();
                t.detail = d == null ? "" : d;
                t.state = State.DONE;
                l.changed();
            } catch (Exception ex) {
                // Oracle zitiert in Fehlertexten keine Passwörter; die Maske ist die zweite Sicherung
                t.detail = SecretMask.mask(ConnectionManager.describeError(ex)).replace(new String(plan.password), SecretMask.MASK);
                t.state = State.FAILED;
                l.changed();
                return false;
            }
        }
        return true;
    }

    /** Der Schritt, an dem der Lauf hält; {@code null}, wenn keiner. */
    public Task failed() {
        for (Task t : tasks) {
            if (t.state == State.FAILED) {
                return t;
            }
        }
        return null;
    }

    public boolean isFinished() {
        for (Task t : tasks) {
            if (t.state != State.DONE && t.state != State.SKIPPED) {
                return false;
            }
        }
        return true;
    }

    /** Lässt den gescheiterten Schritt aus; danach {@link #run} aufrufen. */
    public void skip() {
        Task t = failed();
        if (t != null && t.skippable) {
            t.state = State.SKIPPED;
        }
    }

    /**
     * Entfernt, was dieser Lauf angelegt hat: Verbindung, PDF, Benutzer, Tablespace. Der Benutzer geht nur, solange
     * ihm nichts gehört; ein Oracle-Profil bleibt, weil es andere benutzen können. Liefert, was geschehen ist.
     */
    public String undo(Connection con) throws Exception {
        dba = con;
        List<String> done = new ArrayList<String>();
        if (userCreated) {
            String n = UserCatalog.rows(con, "SELECT COUNT(*) FROM dba_objects WHERE owner = " + Sql.lit(plan.getName()), 1).get(0)[0];
            if (!"0".equals(n)) {
                throw new SQLException(plan.getName() + " besitzt schon " + n + " Objekte und bleibt darum bestehen.");
            }
            exec("DROP USER " + GrantScript.ident(plan.getName()));
            userCreated = false;
            done.add("Benutzer " + plan.getName());
        }
        if (tablespaceCreated) {
            exec("DROP TABLESPACE " + GrantScript.ident(plan.getTablespace()) + " INCLUDING CONTENTS AND DATAFILES");
            tablespaceCreated = false;
            done.add("Tablespace " + plan.getTablespace());
        }
        if (connectionSaved) {
            env.removeConnection(profile);
            connectionSaved = false;
            done.add("Verbindung " + profile.getName());
        }
        if (pdf != null) {
            if (pdf.delete()) {
                done.add("PDF");
            }
            pdf = null;
        }
        for (Task t : tasks) {
            t.state = State.OPEN;
            t.detail = "";
        }
        return done.isEmpty() ? "Es war noch nichts angelegt." : "Entfernt: " + String.join(", ", done) + ".";
    }

    private void exec(String sql) throws SQLException {
        try (Statement st = dba.createStatement()) {
            st.setEscapeProcessing(false);
            st.execute(sql);
        }
    }
}
