package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.plan.PlanModel;
import com.dan.oradev.plan.PlanNode;
import com.dan.oradev.sql.ExplainPlan;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Zeigt den Ausführungsplan einer Anweisung. Das einzige Werkzeug, das SQL entgegennimmt, und es führt nichts davon aus: Die Anweisung
 * steht immer hinter {@code EXPLAIN PLAN … FOR}, und mehr als eine lehnt es ab.
 */
public final class PlanTool extends McpTool {

    private static final List<String> VERBS = Arrays.asList("SELECT", "WITH", "INSERT", "UPDATE", "DELETE", "MERGE");

    private final McpSessions sessions;

    public PlanTool(McpSessions sessions) {
        super("plan", "Ausführungsplan", "Zeigt den Ausführungsplan einer SQL-Anweisung und Hinweise auf teure Schritte: Kreuzprodukt, "
                + "Durchlauf einer großen Tabelle, wiederholte Unterabfrage, Platz im temporären Tablespace. Die Anweisung wird nicht ausgeführt; "
                + "Zeilenzahlen sind Schätzungen des Optimizers.", true,
                Param.text("sql", "Genau eine Anweisung: " + String.join(", ", VERBS) + ". Bindevariablen (:name) dürfen vorkommen", true),
                ObjectsTool.connection());
        this.sessions = sessions;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        String sql = check(text(args, "sql"));
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        return sessions.plan(p, call, db -> {
            try {
                return show(db.explain(sql), sql);
            } catch (SQLException ex) {
                OraError e = OraError.of(ex);
                if (e.getCode() == ExplainPlan.NO_RIGHTS) {
                    throw new Problem(e.firstLine() + ". Die Anweisung liest Dictionary-Sichten (USER_…, ALL_…) oder fremde Views. Für den Plan "
                            + "verlangt Oracle Leserechte auf die Tabellen dahinter, bei Dictionary-Sichten SELECT ANY DICTIONARY.");
                }
                throw ex;
            }
        });
    }

    /** Die eine Anweisung ohne Abschlusszeichen; alles andere lehnt er ab. */
    static String check(String text) throws Problem {
        List<SqlStatement> l = SqlScriptSplitter.split(text);
        if (l.size() != 1) {
            throw new Problem(l.isEmpty() ? "Darin steht keine Anweisung." : "Das sind " + l.size() + " Anweisungen; „plan“ nimmt genau eine.");
        }
        SqlStatement s = l.get(0);
        String verb = s.getVerb().split(" ")[0];
        if (!VERBS.contains(verb) || s.getKind() != SqlStatement.Kind.QUERY && s.getKind() != SqlStatement.Kind.DML) {
            throw new Problem("„plan“ nimmt nur Anweisungen, die mit " + String.join(", ", VERBS) + " beginnen; diese beginnt mit „" + verb + "“.");
        }
        return s.getText();
    }

    private static String show(ExplainPlan plan, String sql) {
        McpText t = new McpText().head(1, "Ausführungsplan");
        t.para("Die Anweisung wurde nicht ausgeführt.");
        if (plan.getRows() != null) {
            PlanModel m = PlanModel.of(plan.getRows());
            if (!m.isEmpty()) {
                t.para(m.summary() + ".");
                if (m.getWarningCount() > 0) {
                    t.head(2, "Hinweise");
                    StringBuilder sb = new StringBuilder();
                    for (PlanNode n : m.getNodes()) {
                        if (n.getWarning() != null) {
                            sb.append(sb.length() == 0 ? "" : "\n").append("- Schritt ").append(n.getId()).append(", ").append(n.getTitle())
                                    .append(n.getObjectName().isEmpty() ? "" : " " + n.getObjectName()).append(": ").append(n.getWarning());
                        }
                    }
                    t.para(sb.toString());
                }
            }
        } else if (plan.getProblem() != null) {
            t.para("Hinweise auf teure Schritte fehlen, die Plantabelle war nicht lesbar: " + plan.getProblem());
        }
        t.head(2, "Plan").code(plan.getText().trim(), "");
        if (sql.indexOf(':') >= 0) {
            t.para("Zu Bindevariablen kennt Oracle hier weder Wert noch Typ; der wirkliche Plan kann anders aussehen.");
        }
        return t.toString();
    }
}
