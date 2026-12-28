package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.meta.Catalog;

import java.sql.SQLException;
import java.util.Map;

/** Sucht in einem Schema: ohne Angaben eine Übersicht, sonst eine Liste nach Art, Name oder nur Ungültiges. */
public final class ObjectsTool extends McpTool {

    static final int MAX_ROWS = 500;
    private static final int MAX_COLUMNS = 200;

    private final McpSessions sessions;

    public ObjectsTool(McpSessions sessions) {
        super("objekte", "Objekte suchen", "Durchsucht ein Datenbank-Schema. Ohne „art“, „suche“ und „ungueltig“ kommt eine Übersicht: "
                + "Zahl der Objekte je Art und alle ungültigen. Sonst eine Liste mit Kommentar, höchstens " + MAX_ROWS + " Zeilen. "
                + "„suche“ allein findet auch Spalten. Den Aufbau eines Objekts liefert „objekt“.", true,
                connection(), Param.text("schema", "Schema; ohne Angabe das der Verbindung", false),
                Param.text("art", "Nur diese Objektart; bei PACKAGE und TYPE mit Body", false, types()),
                Param.text("suche", "Teil des Namens, oder ein Muster mit * und ?", false),
                Param.flag("ungueltig", "Nur ungültige Objekte, mit dem ersten Kompilierfehler"));
        this.sessions = sessions;
    }

    static Param connection() {
        return Param.text("verbindung", "Name der Verbindung aus „verbindungen“; darf fehlen, wenn nur eine freigegeben ist", false);
    }

    private static String[] types() {
        String[] t = new String[Catalog.CATEGORIES.length];
        for (int i = 0; i < t.length; i++) {
            t[i] = Catalog.CATEGORIES[i][0];
        }
        return t;
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        String type = text(args, "art");
        String search = text(args, "suche");
        boolean invalid = flag(args, "ungueltig");
        return sessions.read(p, call, db -> {
            String owner = text(args, "schema") == null ? db.schema() : ObjectName.part(text(args, "schema"));
            return type == null && search == null && !invalid ? overview(db, owner) : list(db, owner, type, search, invalid);
        });
    }

    private static String overview(McpDb db, String owner) throws SQLException {
        McpSql sql = db.sql(owner);
        InfoSource.Rows counts = db.query(sql.counts());
        McpText t = new McpText().head(1, "Schema " + owner);
        if (counts.isEmpty()) {
            return t.para("Keine Objekte. Entweder ist das Schema leer, es gibt es nicht, oder die Verbindung darf nichts darin sehen.")
                    .toString();
        }
        t.table(counts);
        InfoSource.Rows bad = db.query(sql.search(null, null, true, MAX_ROWS + 1));
        if (bad.isEmpty()) {
            t.para("Kein Objekt ist ungültig.");
        } else {
            t.head(2, "Ungültig");
            rows(t, bad, MAX_ROWS);
        }
        return t.toString();
    }

    private static String list(McpDb db, String owner, String type, String search, boolean invalid) throws SQLException {
        McpSql sql = db.sql(owner);
        String like = search == null ? null : McpSql.like(search);
        McpText t = new McpText().head(1, "Objekte in " + owner);
        InfoSource.Rows found = db.query(sql.search(type, like, invalid, MAX_ROWS + 1));
        if (found.isEmpty()) {
            t.para(invalid && type == null && search == null ? "Kein Objekt ist ungültig." : "Kein Objekt passt dazu.");
        } else {
            rows(t, found, MAX_ROWS);
        }
        if (like != null && type == null && !invalid) {
            InfoSource.Rows cols = db.query(sql.columnSearch(like, MAX_COLUMNS + 1));
            if (!cols.isEmpty()) {
                t.head(2, "Spalten mit diesem Namen");
                rows(t, cols, MAX_COLUMNS);
            }
        }
        return t.toString();
    }

    private static void rows(McpText t, InfoSource.Rows r, int max) {
        boolean more = r.size() > max;
        t.table(r.getColumns(), more ? r.getRows().subList(0, max) : r.getRows());
        if (more) {
            t.para("Es gibt noch mehr; gezeigt sind die ersten " + max + ". Mit „art“ oder „suche“ eingrenzen.");
        }
    }
}
