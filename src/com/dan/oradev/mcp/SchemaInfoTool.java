package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.InfoComposer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Die Claude-Info, kapitelweise: ohne „kapitel“ der Steckbrief mit den Hinweisen und ein Inhaltsverzeichnis mit Größen, sonst das Kapitel.
 * Geschrieben wird nichts, auch kein Schnappschuss.
 */
public final class SchemaInfoTool extends McpTool {

    private static final String SAMPLES = "beispielzeilen";
    /** Angabe für „kapitel“ → Überschrift in der Claude-Info. */
    private static final Map<String, String> CHAPTERS = new LinkedHashMap<String, String>();

    static {
        CHAPTERS.put("umgebung", InfoComposer.CH_ENV);
        CHAPTERS.put("rechte", InfoComposer.CH_RIGHTS);
        CHAPTERS.put("objekte", InfoComposer.CH_OBJECTS);
        CHAPTERS.put("tabellen", InfoComposer.CH_TABLES);
        CHAPTERS.put("beziehungen", InfoComposer.CH_RELATIONS);
        CHAPTERS.put("code", InfoComposer.CH_CODE);
        CHAPTERS.put("spatial", InfoComposer.CH_SPATIAL);
        CHAPTERS.put("text", InfoComposer.CH_TEXT);
        CHAPTERS.put(SAMPLES, InfoComposer.CH_SAMPLES);
        CHAPTERS.put("ddl", InfoComposer.CH_DDL);
    }

    private final McpSessions sessions;

    public SchemaInfoTool(McpSessions sessions) {
        super("schema_info", "Schema beschreiben", "Beschreibt ein ganzes Schema, für den Einstieg in ein Projekt. Ohne „kapitel“: Steckbrief, "
                + "Hinweise (Fallstricke, Konventionen, fehlende Rechte) und Inhaltsverzeichnis mit Größen. Danach die nötigen Kapitel einzeln "
                + "holen. Für ein einzelnes Objekt ist „objekt“ schneller.", true,
                ObjectsTool.connection(), Param.text("schema", "Schema; ohne Angabe das der Verbindung", false),
                Param.text("kapitel", "Nur dieses Kapitel", false, CHAPTERS.keySet().toArray(new String[0])),
                Param.flag("neu_lesen", "Neu lesen statt den Stand der letzten zehn Minuten"), McpPages.param());
        this.sessions = sessions;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        String chapter = text(args, "kapitel");
        boolean mayRead = sessions.has(p, ClaudeShare.SAMPLES);
        if (SAMPLES.equals(chapter) && !mayRead) {
            throw new Problem("An „" + p.getName() + "“ sind keine Beispielzeilen freigegeben. " + McpSessions.HOW_TO_RELEASE);
        }
        String text = sessions.read(p, call, db -> {
            String owner = text(args, "schema") == null ? db.schema() : ObjectName.part(text(args, "schema"));
            SchemaRead r = SchemaRead.of(db, owner, flag(args, "neu_lesen"));
            if (chapter == null) {
                return overview(r, mayRead);
            }
            if (SAMPLES.equals(chapter)) {
                r.needSamples(db);
            }
            String c = r.chapters(SAMPLES.equals(chapter)).get(CHAPTERS.get(chapter));
            return "# " + owner + "\n\n" + r.stamp() + "\n\n" + c;
        });
        return McpPages.page(text, number(args, "teil", 1));
    }

    private static String overview(SchemaRead r, boolean mayRead) {
        Map<String, String> all = r.chapters(false);
        List<String[]> rows = new ArrayList<String[]>();
        for (Map.Entry<String, String> c : CHAPTERS.entrySet()) {
            String text = all.get(c.getValue());
            if (text != null) {
                int parts = McpPages.split(text, McpPages.MAX).size();
                rows.add(new String[] {c.getKey(), c.getValue(), String.valueOf(text.length()), parts == 1 ? null : String.valueOf(parts)});
            } else if (c.getKey().equals(SAMPLES)) {
                rows.add(new String[] {c.getKey(), c.getValue(), mayRead ? "wird erst beim Abruf gelesen" : "nicht freigegeben", null});
            }
        }
        return "# " + r.owner() + "\n\n" + r.stamp() + "\n\n" + all.get(InfoComposer.CH_BRIEF) + "\n\n"
                + new McpText().head(2, "Kapitel").table(Arrays.asList("kapitel", "Inhalt", "Zeichen", "Teile"), rows);
    }
}
