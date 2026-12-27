package com.dan.oradev.report;

import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.SqlStatement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Das Protokoll eines Laufs im Worksheet: Verbindung, Zeitpunkt und je
 * Anweisung SQL, Ergebnis, Meldungen, Fehler und Dauer. Der Worksheet-Lauf
 * schreibt es mit, während er die Ausgabe füllt; der Bericht liest es.
 * Alle Aufrufe auf dem EDT.
 */
public final class RunRecord {

    /** Was gelaufen ist. */
    public enum Kind {
        SCRIPT("Skriptlauf"),
        STATEMENT("Anweisung"),
        PLAN("Ausführungsplan"),
        COMMIT("Commit"),
        ROLLBACK("Rollback");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    /** Eine Zeile der Ausgabe, so wie sie zu einer Anweisung gehört. */
    public static final class Message {
        private final RunListener.Tone tone;
        private final String text;

        public Message(RunListener.Tone tone, String text) {
            this.tone = tone;
            this.text = text == null ? "" : text;
        }

        public RunListener.Tone getTone() { return tone; }
        public String getText() { return text; }
    }

    /** Eine Anweisung des Laufs. */
    public static final class Step {
        private final String sql;
        private final SqlStatement.Kind kind;
        private final String verb;
        private final int line;
        private final long startedAt;
        private long millis = -1;
        private boolean done;
        private boolean ok = true;
        private boolean cancelled;
        private int rows = -1;
        private final List<Message> messages = new ArrayList<Message>();
        private int errorCode;
        private String errorText;
        private int errorLine;
        private final List<String> errorDetails = new ArrayList<String>();
        private ResultCursor result;

        Step(SqlStatement statement, int line, long startedAt) {
            this.sql = SecretMask.mask(statement.getText());
            this.kind = statement.getKind();
            this.verb = statement.getVerb() == null ? "" : statement.getVerb();
            this.line = line;
            this.startedAt = startedAt;
        }

        /** Der ausgeführte Text der Anweisung, Passwörter maskiert. */
        public String getSql() { return sql; }
        public SqlStatement.Kind getKind() { return kind; }
        public String getVerb() { return verb; }
        /** Erste Zeile der Anweisung im Worksheet (ab 1); 0, wenn unbekannt. */
        public int getLine() { return line; }
        public long getStartedAt() { return startedAt; }
        /** Dauer in Millisekunden; -1, solange sie läuft oder wenn nicht gemessen. */
        public long getMillis() { return millis; }
        public boolean isDone() { return done; }
        public boolean isOk() { return ok; }
        public boolean isCancelled() { return cancelled; }
        /** Geladene bzw. geänderte Zeilen laut Lauf; -1, wenn unbekannt. */
        public int getRows() { return rows; }
        public List<Message> getMessages() { return Collections.unmodifiableList(messages); }
        public boolean hasError() { return errorText != null; }
        /** ORA-Nummer des Fehlers; 0 ohne Nummer. */
        public int getErrorCode() { return errorCode; }
        public String getErrorText() { return errorText; }
        /** Zeile des Fehlers im Worksheet; 0, wenn unbekannt. */
        public int getErrorLine() { return errorLine; }
        /** Einzelne Fehler (Kompilierfehler), je „Zeile n: Text“. */
        public List<String> getErrorDetails() { return Collections.unmodifiableList(errorDetails); }
        /** Das Ergebnis der Abfrage oder {@code null}. */
        public ResultCursor getResult() { return result; }

        /**
         * {@code true}, wenn die Datenbank noch Zeilen bereithielt, die nicht
         * geladen sind: zur Zeit des Laufs und jetzt, oder das Ergebnis wurde
         * geschlossen, bevor alles gelesen war.
         */
        public boolean hasMoreRows() {
            if (result == null) {
                return false;
            }
            return result.hasMore() || result.isCut();
        }

        /**
         * {@code true} für SQL*Plus-Befehle ohne eigene Arbeit an der Datenbank
         * (PROMPT, REM, SET …): der Bericht zeigt sie nicht als nummerierte Anweisung.
         */
        public boolean isDirective() {
            if (kind != SqlStatement.Kind.SQLPLUS) {
                return false;
            }
            String v = verb.toUpperCase(Locale.ROOT);
            return !(v.startsWith("EXEC"));
        }

        /** {@code true} für PROMPT: der Bericht zeigt den Text als Zwischenüberschrift. */
        public boolean isPrompt() {
            return kind == SqlStatement.Kind.SQLPLUS && "PROMPT".equalsIgnoreCase(verb);
        }

        /** Text eines PROMPT-Befehls ohne das Wort selbst. */
        public String promptText() {
            String t = sql.trim();
            return t.length() > 6 ? t.substring(6).trim() : "";
        }
    }

    private final Kind kind;
    private final String sheetName;
    private final String fileName;
    private final String profileName;
    private final String connection;
    private final String user;
    private final long startedAt;
    private long millis = -1;
    private boolean finished;
    private boolean cancelled;
    private final List<Step> steps = new ArrayList<Step>();
    private final List<Message> messages = new ArrayList<Message>();
    private Step current;

    /**
     * @param kind        Art des Laufs
     * @param sheetName   Name des Worksheets (Titel im Dock)
     * @param fileName    Datei des Worksheets oder {@code null}
     * @param profileName Name des Verbindungsprofils
     * @param connection  Kurzform der Verbindung, z. B. {@code CTX_DEMO@PDBORCL}
     * @param user        angemeldeter Benutzer (Schema)
     * @param startedAt   Beginn in Millisekunden seit 1970
     */
    public RunRecord(Kind kind, String sheetName, String fileName, String profileName, String connection, String user,
            long startedAt) {
        this.kind = kind;
        this.sheetName = sheetName == null ? "" : sheetName;
        this.fileName = fileName;
        this.profileName = profileName == null ? "" : profileName;
        this.connection = connection == null ? "" : connection;
        this.user = user == null ? "" : user.toUpperCase(Locale.ROOT);
        this.startedAt = startedAt;
    }

    public Kind getKind() { return kind; }
    public String getSheetName() { return sheetName; }
    public String getFileName() { return fileName; }
    public String getProfileName() { return profileName; }
    public String getConnection() { return connection; }
    public String getUser() { return user; }
    public long getStartedAt() { return startedAt; }
    /** Gesamtdauer in Millisekunden; -1, solange der Lauf nicht fertig ist. */
    public long getMillis() { return millis; }
    public boolean isFinished() { return finished; }
    public boolean isCancelled() { return cancelled; }
    public List<Step> getSteps() { return Collections.unmodifiableList(steps); }
    /** Meldungen ohne Anweisung (Commit, Rollback). */
    public List<Message> getMessages() { return Collections.unmodifiableList(messages); }

    /** Anweisungen, die der Bericht nummeriert (ohne PROMPT, REM, SET …). */
    public int statementCount() {
        int n = 0;
        for (Step s : steps) {
            if (!s.isDirective()) {
                n++;
            }
        }
        return n;
    }

    /** Anweisungen mit Fehler (ohne abgebrochene). */
    public int errorCount() {
        int n = 0;
        for (Step s : steps) {
            if (s.hasError() && !s.isCancelled()) {
                n++;
            }
        }
        for (Message m : messages) {
            if (m.getTone() == RunListener.Tone.ERROR) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ vom Lauf gerufen

    /** Eine Anweisung beginnt. */
    public Step begin(SqlStatement statement, int line) {
        current = new Step(statement, line, System.currentTimeMillis());
        steps.add(current);
        return current;
    }

    /** Meldung zur laufenden Anweisung, ohne Anweisung zum Lauf. */
    public void message(RunListener.Tone tone, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (current != null) {
            current.messages.add(new Message(tone, stripNewline(text)));
        } else {
            messages.add(new Message(tone, stripNewline(text)));
        }
    }

    /** Die laufende Anweisung hat ein Ergebnis geliefert (erste Seite geladen). */
    public void result(ResultCursor cursor) {
        if (current != null && cursor != null) {
            current.result = cursor;
        }
    }

    /**
     * Die laufende Anweisung ist gescheitert.
     *
     * @param code      ORA-Nummer oder 0
     * @param text      Fehlermeldung
     * @param line      Zeile im Worksheet oder 0
     * @param details   Einzelfehler, z. B. „Zeile 4: PLS-00201 …“
     * @param cancelled vom Benutzer abgebrochen
     */
    public void failed(int code, String text, int line, List<String> details, boolean cancelled) {
        if (current == null) {
            messages.add(new Message(RunListener.Tone.ERROR, text));
            return;
        }
        current.ok = false;
        current.cancelled = cancelled;
        current.errorCode = code;
        current.errorText = text == null ? "Fehler" : text;
        current.errorLine = line;
        if (details != null) {
            current.errorDetails.addAll(details);
        }
    }

    /** Die laufende Anweisung ist durch. */
    public void done(boolean ok, long millis, int rows) {
        if (current == null) {
            return;
        }
        current.done = true;
        current.ok = ok && current.errorText == null;
        current.millis = millis;
        current.rows = rows;
    }

    /** Der Lauf ist zu Ende. */
    public void finish(long millis, boolean cancelled) {
        this.millis = millis;
        this.cancelled = cancelled;
        this.finished = true;
        for (Step s : steps) {
            if (!s.done) {
                s.done = true;
                if (s.millis < 0 && steps.size() == 1) {
                    s.millis = millis;
                }
            }
        }
        current = null;
    }

    private static String stripNewline(String text) {
        String t = text;
        while (t.endsWith("\n") || t.endsWith("\r")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }
}
