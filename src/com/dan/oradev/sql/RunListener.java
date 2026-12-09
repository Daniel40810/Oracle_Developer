package com.dan.oradev.sql;

/** Rückmeldungen eines Laufs; alle Aufrufe kommen auf dem EDT an. */
public interface RunListener {

    /** Art einer Ausgabezeile. */
    enum Tone { INFO, OK, WARN, ERROR, DBMS, ECHO }

    void statementStarted(SqlStatement statement, int index, int total);

    /** Text für die Ausgabe-Ansicht. */
    void message(Tone tone, String text);

    /** Eine Abfrage hat ein Ergebnis geliefert; die erste Seite ist schon geladen. */
    void resultSet(ResultCursor cursor);

    void statementFailed(SqlStatement statement, OraError error);

    /** Eine Anweisung ist durch, erfolgreich oder nicht; für die Historie. */
    void statementDone(SqlStatement statement, boolean ok, long millis, int rows);

    void finished(int statements, int errors, long millis, boolean cancelled);
}
