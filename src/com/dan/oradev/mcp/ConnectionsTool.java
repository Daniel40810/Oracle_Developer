package com.dan.oradev.mcp;

import com.dan.oradev.conn.ConnectionProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Nennt die Verbindungen, die der Benutzer für Claude freigegeben hat. Zu anderen sagt es nichts. */
public final class ConnectionsTool extends McpTool {

    private final McpSessions sessions;

    public ConnectionsTool(McpSessions sessions) {
        super("verbindungen", "Verbindungen", "Nennt die Datenbank-Verbindungen aus Oracle_Developer, die der Benutzer für Claude "
                + "freigegeben hat, mit ihrer Stufe. „Struktur“: Objekte, Spalten, Quelltext und DDL. „Struktur und Daten“: "
                + "später auch Abfragen. Zuerst aufrufen. Öffnet keine Verbindung.", true);
        this.sessions = sessions;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) {
        List<ConnectionProfile> l = sessions.released();
        if (l.isEmpty()) {
            return "Keine Verbindung ist für Claude freigegeben. " + McpSessions.HOW_TO_RELEASE;
        }
        List<String[]> rows = new ArrayList<String[]>();
        for (ConnectionProfile p : l) {
            rows.add(new String[] {p.getName(), p.shortLabel(), p.getClaudeAccess().getLabel(),
                    p.isSavePassword() ? null : "Passwort nicht gemerkt, lässt sich so nicht öffnen"});
        }
        return new McpText().table(Arrays.asList("Verbindung", "Anmeldung", "Freigabe", "Hinweis"), rows).toString();
    }
}
