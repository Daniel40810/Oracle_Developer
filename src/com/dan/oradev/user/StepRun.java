package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.sql.SecretMask;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ein Lauf aus Schritten, die sich nicht gemeinsam zurückrollen lassen: Benutzer anlegen, Passwort ändern, Benutzer
 * entfernen, einen Tablespace anlegen. Er hält beim ersten Fehler an. Danach geht es mit {@link #run} an derselben Stelle weiter oder mit
 * {@link #skip} ohne diesen Schritt.
 *
 * <p>Läuft nicht auf dem EDT. Die Anweisungen gehen an Historie und Protokoll vorbei, weil Passwörter darin stehen.</p>
 */
public abstract class StepRun {

    /** Stand eines Schritts. */
    public enum State { OPEN, RUNNING, DONE, FAILED, SKIPPED }

    /** Ein Schritt in der Liste. */
    public static final class Task {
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

    /** Was ein Schritt tut. */
    protected interface Action {
        /** Führt den Schritt aus; liefert einen kurzen Zusatz für die Liste oder {@code null}. */
        String run() throws Exception;
    }

    /** Hört auf Fortschritt; beliebiger Thread. */
    public interface Listener {
        void changed();
    }

    private final List<Task> tasks = new ArrayList<Task>();
    /** Die Sitzung, auf der die Anweisungen laufen. */
    protected Connection con;

    /** Hängt einen Schritt an. */
    protected final void add(String label, boolean skippable, Action action) {
        tasks.add(new Task(label, skippable, action));
    }

    public List<Task> getTasks() { return Collections.unmodifiableList(tasks); }

    /** Passwörter, die in keinem Fehlertext stehen dürfen. */
    protected abstract List<char[]> secrets();

    /** Führt alle offenen Schritte aus; {@code true}, wenn keiner mehr offen ist. Hält beim ersten Fehler an. */
    public boolean run(Connection connection, Listener l) {
        con = connection;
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
                t.detail = clean(ConnectionManager.describeError(ex));
                t.state = State.FAILED;
                l.changed();
                return false;
            }
        }
        return true;
    }

    /** Oracle zitiert in Fehlertexten keine Passwörter; die Maske ist die zweite Sicherung. */
    private String clean(String text) {
        String out = SecretMask.mask(text);
        for (char[] s : secrets()) {
            if (s != null && s.length > 0 && s[0] != '\0') {
                out = out.replace(new String(s), SecretMask.MASK);
            }
        }
        return out;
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

    /** Setzt alle Schritte zurück auf Anfang. */
    protected final void reset() {
        for (Task t : tasks) {
            t.state = State.OPEN;
            t.detail = "";
        }
    }

    protected final void exec(String sql) throws SQLException {
        try (Statement st = con.createStatement()) {
            st.setEscapeProcessing(false);
            st.execute(sql);
        }
    }
}
