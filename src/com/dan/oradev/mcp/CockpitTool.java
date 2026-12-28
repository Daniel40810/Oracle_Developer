package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.dba.CockpitReader;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.space.Drive;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** Ein Abschnitt des Cockpits, so wie ihn das Programm zeigt. */
public final class CockpitTool extends McpTool {

    /** So lange hält ein in Teilen geholter Abschnitt still, damit Teil 2 zu Teil 1 passt. */
    private static final long KEEP_MS = 600000;

    private final McpSessions sessions;

    public CockpitTool(McpSessions sessions) {
        super("cockpit", "Cockpit", "Zeigt einen Abschnitt des DBA-Cockpits, frisch gelesen: Sitzungen; Sperren (wer wen blockiert); Speicher "
                + "(Füllstand der Tablespaces, freier Platz auf dem Laufwerk); größte Objekte; ungültige Objekte; teure Anweisungen; Oracle Text "
                + "(Pflege, Fehler); Benutzer (Ablauf der Passwörter, Quota). Ohne DBA-Rechte zeigt es, was der Benutzer selbst sieht, und sagt "
                + "das.", true,
                Param.text("abschnitt", "Welcher Abschnitt", true, titles()), ObjectsTool.connection(), McpPages.param());
        this.sessions = sessions;
    }

    private static String[] titles() {
        List<String> l = new ArrayList<String>();
        for (CockpitSection s : CockpitSection.all()) {
            l.add(s.getTitle());
        }
        return l.toArray(new String[0]);
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.COCKPIT, call);
        String title = text(args, "abschnitt");
        int part = number(args, "teil", 1);
        String text = sessions.read(p, call, db -> {
            String key = "cockpit " + title;
            String t = part > 1 ? db.memory().get(String.class, key) : null;
            if (t == null) {
                t = show(db, p, title);
                db.memory().put(key, t, KEEP_MS);
            }
            return t;
        });
        return McpPages.page(text, part);
    }

    private static String show(McpDb db, ConnectionProfile p, String title) throws Problem {
        CockpitSection s = null;
        for (CockpitSection x : CockpitSection.all()) {
            s = x.getTitle().equals(title) ? x : s;
        }
        CockpitReader.Result r = CockpitReader.read(db.connection(), db.watch(), s, false);
        if (r.getProblem() != null) {
            throw new Problem("„" + title + "“ ist über „" + p.getName() + "“ nicht lesbar: " + r.getProblem());
        }
        McpText t = new McpText().head(1, title);
        t.para("Über „" + p.getName() + "“, Stand " + new SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(new Date()) + ".");
        if (r.isHidden()) {
            return t.para("Nicht zu sehen: " + s.getOwnNote() + ".").toString();
        }
        if (r.isOwn()) {
            t.para("Ohne DBA-Rechte: " + s.getOwnNote() + ".");
        }
        if (r.getHint() != null) {
            t.para("Hinweis: " + r.getHint() + ".");
        }
        if (s.getKind() == CockpitSection.Kind.STORAGE && Drive.isLocal(p.getHost())) {
            CockpitReader.Disk d = CockpitReader.disk(r.getRows(), Drive::of);
            if (d != null) {
                t.para("Laufwerk " + d + ".");
            }
        }
        if (r.getRows().isEmpty()) {
            return t.para("Keine Einträge.").toString();
        }
        t.table(Arrays.asList(s.getColumns()), numbers(s, r.getRows()));
        if (r.getRows().size() >= CockpitReader.MAX_ROWS) {
            t.para("Es gibt noch mehr; gelesen sind die ersten " + CockpitReader.MAX_ROWS + ".");
        }
        return (r.getNote() == null ? t : t.para("Hinweis: " + r.getNote() + ".")).toString();
    }

    /** Der Treiber liefert Zahlen mitunter ohne führende Null ({@code .5}). */
    private static List<String[]> numbers(CockpitSection s, List<String[]> rows) {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] r : rows) {
            String[] c = r.clone();
            for (int i = 0; i < c.length; i++) {
                if (s.isNumeric(i) && c[i] != null) {
                    c[i] = c[i].replaceFirst("^(-?)\\.", "$10.");
                }
            }
            out.add(c);
        }
        return out;
    }
}
