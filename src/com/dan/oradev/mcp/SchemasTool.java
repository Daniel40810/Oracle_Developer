package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;

import java.util.Map;

/** Nennt die Schemata, die eine Verbindung sieht, mit ihrem Umfang. Oracles eigene fehlen. */
public final class SchemasTool extends McpTool {

    private final McpSessions sessions;

    public SchemasTool(McpSessions sessions) {
        super("schemata", "Schemata", "Nennt die Schemata, in denen die Verbindung etwas sehen darf, mit der Zahl der Tabellen, Views und "
                + "Programme. Oracles eigene Schemata fehlen.", true, ObjectsTool.connection());
        this.sessions = sessions;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        return sessions.read(p, call, db -> new McpText().head(1, "Schemata über „" + p.getName() + "“")
                .table(db.query(McpSql.schemas(db.user()))).toString());
    }
}
