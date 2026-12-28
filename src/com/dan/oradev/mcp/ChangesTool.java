package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.InfoDelta;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoSnapshot;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Vergleicht ein Schema mit seiner letzten Claude-Info. Einen Schnappschuss legt es nicht ab: Sonst verschöbe Claude den Punkt, gegen den
 * die nächste Claude-Info im Programm vergleicht.
 */
public final class ChangesTool extends McpTool {

    private final McpSessions sessions;

    public ChangesTool(McpSessions sessions) {
        super("aenderungen", "Änderungen", "Zeigt, was sich in einem Schema seit der letzten Claude-Info geändert hat, die der Benutzer in "
                + "Oracle_Developer erstellt hat: Struktur, Code, Rechte, Spatial, Oracle Text. Zeilenzahlen und Statistik zählen nicht.", true,
                ObjectsTool.connection(), Param.text("schema", "Schema; ohne Angabe das der Verbindung", false),
                Param.flag("neu_lesen", "Neu lesen statt den Stand der letzten zehn Minuten"), McpPages.param());
        this.sessions = sessions;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        String text = sessions.read(p, call, db -> {
            String owner = text(args, "schema") == null ? db.schema() : ObjectName.part(text(args, "schema"));
            // erst nachsehen, dann lesen: Ohne Vergleichspunkt wäre das Lesen umsonst
            InfoSnapshot before = last(p, owner);
            SchemaRead r = SchemaRead.of(db, owner, flag(args, "neu_lesen"));
            return compare(before, r);
        });
        return McpPages.page(text, number(args, "teil", 1));
    }

    private InfoSnapshot last(ConnectionProfile p, String owner) throws Problem {
        List<InfoSnapshot.Ref> l = InfoSnapshot.list(InfoSnapshot.dirIn(sessions.data(), p.getId(), owner));
        if (l.isEmpty()) {
            throw new Problem("Zu " + owner + " gibt es über „" + p.getName() + "“ noch keine Claude-Info, mit der sich vergleichen ließe. "
                    + "Der Benutzer erstellt sie in Oracle_Developer: verbinden, Rechtsklick auf die Verbindung, „Claude-Info …“.");
        }
        try {
            return InfoSnapshot.read(l.get(0).getFile());
        } catch (IOException | RuntimeException ex) {
            File f = l.get(0).getFile();
            throw new Problem("Der Schnappschuss der letzten Claude-Info ist nicht lesbar: " + f.getName());
        }
    }

    private static String compare(InfoSnapshot before, SchemaRead r) {
        InfoDelta d = InfoDelta.compare(before, InfoSnapshot.of(r.data(), r.options(), ""));
        InfoDoc doc = new InfoDoc("", "", 0);
        doc.para(r.stamp());
        doc.para("Verglichen mit der Claude-Info vom " + before.when() + (before.getInfoFile().isEmpty() ? "" : " („" + before.getInfoFile() + "“)")
                + (d.isEmpty() ? ": keine Änderungen an Struktur, Code und Rechten." : ": " + d.summary() + "."));
        if (!d.isEmpty()) {
            List<String[]> rows = new ArrayList<String[]>();
            for (InfoDelta.Change c : d.getChanges()) {
                rows.add(new String[] {c.getKind().label(), c.label(), c.objectName(), c.detail()});
            }
            doc.table(Arrays.asList("Änderung", "Art", "Objekt", "Was"), rows, null);
        }
        return "# Änderungen in " + r.owner() + "\n\n" + InfoMarkdown.render(doc.getNodes()).trim();
    }
}
