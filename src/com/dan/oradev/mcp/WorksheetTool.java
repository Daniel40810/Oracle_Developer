package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Legt ein SQL-Skript für den Benutzer in Oracle_Developer ab ({@link ScriptInbox}). Das einzige Werkzeug, das etwas schreibt, und es
 * schreibt nur diese eine Datei: Es öffnet keine Verbindung und führt nichts aus.
 */
public final class WorksheetTool extends McpTool {

    private final McpSessions sessions;
    private final ScriptInbox inbox;

    public WorksheetTool(McpSessions sessions, ScriptInbox inbox) {
        super("worksheet", "Skript ins Worksheet", "Legt ein SQL-Skript in Oracle_Developer ab. Das Programm meldet es in der Statuszeile und "
                + "öffnet es auf Klick in einem neuen Worksheet; ausführen kann es nur der Benutzer. Ist das Programm zu, wartet das Skript bis "
                + "zum nächsten Start. Was der Lauf ergibt, erfährst du nur vom Benutzer. Ein Skript je Aufgabe, keine Zwischenstände.", false,
                Param.text("titel", "Was das Skript tut, in einer Zeile mit höchstens " + ScriptInbox.MAX_TITLE + " Zeichen; so heißt das Worksheet", true),
                Param.text("sql", "Das Skript: Anweisungen enden mit Semikolon, PL/SQL-Einheiten mit einer Zeile, in der nur / steht. Ohne COMMIT "
                        + "bleibt nach INSERT, UPDATE, DELETE und MERGE die Transaktion offen. Passwörter nur als Platzhalter: <<PASSWORT>>", true),
                Param.text("verbindung", "Für welche Verbindung das Skript ist, Name aus „verbindungen“; darf fehlen, wenn „"
                        + ClaudeShare.WORKSHEET.getShortLabel() + "“ nur an einer freigegeben ist", false));
        this.sessions = sessions;
        this.inbox = inbox;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.WORKSHEET, call);
        String title = text(args, "titel");
        if (title.length() > ScriptInbox.MAX_TITLE) {
            throw new Problem("„titel“ hat " + title.length() + " Zeichen, höchstens " + ScriptInbox.MAX_TITLE + " gehen. Erklärungen gehören als Kommentar ins Skript.");
        }
        checkVisible("titel", title);
        title = ScriptInbox.cleanTitle(title);
        if (title.isEmpty()) {
            throw new Problem("„titel“ ist leer.");
        }
        String sql = ((String) args.get("sql")).replace("\r\n", "\n").replace('\r', '\n').trim();
        if (sql.length() > ScriptInbox.MAX_CHARS) {
            throw new Problem("Das Skript hat " + sql.length() + " Zeichen, höchstens " + ScriptInbox.MAX_CHARS + " gehen.");
        }
        checkVisible("sql", sql);
        List<SqlStatement> l = SqlScriptSplitter.split(sql);
        if (l.isEmpty()) {
            throw new Problem("Darin steht keine Anweisung, nur Leerraum oder Kommentar.");
        }
        try {
            inbox.put(title, sql + "\n", p);
        } catch (IOException ex) {
            throw new Problem("Das Skript ließ sich nicht ablegen: " + ex.getMessage());
        }
        McpText t = new McpText().para("„" + title + "“ liegt für „" + p.getName() + "“ bereit, ausgeführt ist nichts. " + ScriptInbox.describe(l) + ".");
        t.para("Oracle_Developer meldet es in der Statuszeile unten links; ist das Programm zu, beim nächsten Start.");
        StringBuilder skipped = new StringBuilder();
        for (SqlStatement s : l) {
            if (!SqlRunner.understands(s)) {
                skipped.append(skipped.length() == 0 ? "" : ", ").append('„').append(s.firstLine(40)).append('“');
            }
        }
        if (skipped.length() > 0) {
            t.para("Diese SQL*Plus-Befehle überspringt das Worksheet: " + skipped + ".");
        }
        return t.toString();
    }

    /**
     * Der Benutzer soll lesen können, was er ausführt. Zeichen, die nichts zeigen oder die Leserichtung umdrehen, lehnt das Werkzeug
     * darum ab, statt sie still zu entfernen.
     */
    static void checkVisible(String name, String text) throws Problem {
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
            } else if (hidden(c)) {
                throw new Problem(String.format("„%s“ enthält in Zeile %d das unsichtbare Zeichen U+%04X. Der Benutzer soll sehen, was er ausführt; bitte ohne.",
                        name, line, (int) c));
            }
        }
    }

    private static boolean hidden(char c) {
        // 0xDB40 leitet die unsichtbaren Etikettzeichen ab U+E0000 ein
        return c < ' ' && c != '\t' || c >= 0x7F && c < 0xA0 || c == 0xAD || c == 0xDB40 || c == 0x200B || c == 0x200E || c == 0x200F || c >= 0x2028 && c <= 0x202E
                || c >= 0x2060 && c <= 0x2069 || c == 0xFEFF;
    }
}
