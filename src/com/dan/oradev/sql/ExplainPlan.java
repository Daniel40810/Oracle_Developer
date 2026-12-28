package com.dan.oradev.sql;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;

/**
 * Der Ausführungsplan einer Anweisung: als Text von {@code DBMS_XPLAN} und als Zeilen der Plantabelle. Die Anweisung selbst läuft
 * dabei nicht. Für F10 im Worksheet und das Werkzeug „plan“ des MCP-Servers.
 */
public final class ExplainPlan {

    /** ORA-01039: Ausführen darf der Benutzer die Abfrage, erklären lassen aber nicht. */
    public static final int NO_RIGHTS = 1039;
    /** Was ORA-01039 bedeutet; ohne Hinweis verwirrt der Fehler. */
    public static final String NO_RIGHTS_HINT = "Die Abfrage liest Dictionary-Sichten (USER_…, ALL_…) oder fremde Views. "
            + "Ausführen darfst du sie, aber für den Plan verlangt Oracle Leserechte auf die Tabellen dahinter. "
            + "Mit eigenen Tabellen klappt F10; für Dictionary-Sichten braucht der Benutzer SELECT ANY DICTIONARY.";

    private static final int MAX_STEPS = 5000;

    private final String text;
    private final List<String[]> rows;
    private final String problem;

    private ExplainPlan(String text, List<String[]> rows, String problem) {
        this.text = text;
        this.rows = rows;
        this.problem = problem;
    }

    /** Der Plan, wie ihn {@code DBMS_XPLAN.DISPLAY} schreibt. */
    public String getText() { return text; }

    /** Die Zeilen der Plantabelle ({@link SqlRunner#PLAN_COLUMNS}); {@code null}, wenn nicht verlangt oder nicht lesbar. */
    public List<String[]> getRows() { return rows; }

    /** Warum die Plantabelle nicht lesbar war, oder {@code null}. */
    public String getProblem() { return problem; }

    /**
     * Lässt Oracle den Plan erstellen, liest ihn und räumt seine Zeilen wieder aus der Plantabelle.
     *
     * @param watch    erfährt die laufende Anweisung, damit sie sich abbrechen lässt; darf fehlen
     * @param withRows auch die Zeilen der Plantabelle lesen
     */
    public static ExplainPlan of(Connection con, SqlRunner.Watch watch, String sql, boolean withRows) throws SQLException {
        // Eigene Kennung, damit genau dieser Plan gelesen und danach wieder entfernt wird
        String id = "ORADEV_" + Long.toString(System.nanoTime() & 0xFFFFFFFFFFL, 36).toUpperCase(Locale.ROOT);
        Statement st = con.createStatement();
        try {
            if (watch != null) {
                watch.statement(st);
            }
            st.execute("EXPLAIN PLAN SET STATEMENT_ID = '" + id + "' FOR " + sql);
            StringBuilder sb = new StringBuilder();
            try (ResultSet rs = st.executeQuery("SELECT plan_table_output FROM TABLE(DBMS_XPLAN.DISPLAY('PLAN_TABLE', '" + id
                    + "', 'TYPICAL'))")) {
                while (rs.next()) {
                    sb.append(rs.getString(1)).append('\n');
                }
            }
            List<String[]> rows = null;
            String problem = null;
            if (withRows) {
                try {
                    rows = SqlRunner.readAll(con, "SELECT " + SqlRunner.PLAN_COLUMNS + " FROM plan_table WHERE statement_id = '" + id
                            + "' ORDER BY id", MAX_STEPS);
                } catch (SQLException | RuntimeException ex) {
                    problem = OraError.of(ex).firstLine();
                }
            }
            try {
                st.execute("DELETE FROM plan_table WHERE statement_id = '" + id + "'");
            } catch (SQLException | RuntimeException ex) {
                // Die Zeilen liegen in der Plantabelle der Sitzung; sie stören nicht.
            }
            return new ExplainPlan(sb.toString(), rows, problem);
        } finally {
            if (watch != null) {
                watch.statement(null);
            }
            try {
                st.close();
            } catch (SQLException | RuntimeException ex) {
                // nichts mehr zu retten
            }
        }
    }
}
