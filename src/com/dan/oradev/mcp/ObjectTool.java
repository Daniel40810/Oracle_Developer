package com.dan.oradev.mcp;

import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.meta.Catalog;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Beschreibt ein Objekt: Tabellen und Views mit Spalten, Schlüsseln, Indizes und Triggern, PL/SQL mit Quelltext und Fehlern, alles
 * andere mit seiner DDL. Folgt Synonymen und nennt Ähnliches, wenn es den Namen nicht gibt.
 */
public final class ObjectTool extends McpTool {

    /** So viel Quelltext liefert ein Aufruf höchstens, in Zeichen; danach geht es mit „ab_zeile“ weiter. */
    static final int SOURCE_MAX = 60000;

    /** Welche Art gemeint ist, wenn mehrere Objekte gleich heißen: die erste davon. Bodies folgen ihrer Spezifikation. */
    private static final List<String> ORDER = Arrays.asList("MATERIALIZED VIEW", "TABLE", "VIEW", "PACKAGE", "TYPE", "PROCEDURE",
            "FUNCTION", "SEQUENCE", "SYNONYM", "TRIGGER", "INDEX", "PACKAGE BODY", "TYPE BODY");
    private static final Pattern NOT_NULL = Pattern.compile("\\s*\"?[^\"]+\"? IS NOT NULL\\s*");
    private static final Pattern WRAPPED = Pattern.compile("(?is)^[^;]{0,300}?\\bwrapped\\s*\\n.*");

    private final McpSessions sessions;

    public ObjectTool(McpSessions sessions) {
        super("objekt", "Objekt ansehen", "Beschreibt ein Datenbank-Objekt. Tabelle, View: Kommentar, Spalten, Constraints, "
                + "Fremdschlüssel in beide Richtungen, Indizes, Trigger, Geometriespalten, Abfrage der View. PL/SQL: Quelltext und "
                + "Kompilierfehler; ein Package kommt mit Body. Übrige: DDL. Zeilen aus Tabellen liefert es nicht.", true,
                Param.text("name", "NAME oder SCHEMA.NAME", true), ObjectsTool.connection(),
                Param.text("art", "Nur nötig, wenn mehrere Objekte so heißen, oder für einen Body allein", false,
                        ORDER.toArray(new String[0])),
                Param.flag("ddl", "Bei Tabellen und Views auch die DDL (CREATE …)"),
                Param.number("ab_zeile", "Quelltext erst ab dieser Zeile, wenn ein früherer Aufruf ihn gekürzt hat"));
        this.sessions = sessions;
    }

    /** Ein gefundenes Objekt: Art, Status, angelegt, geändert. */
    private static final class Found {
        String owner;
        String name;
        List<String[]> kinds;

        String[] kind(String type) {
            for (String[] k : kinds) {
                if (k[0].equals(type)) {
                    return k;
                }
            }
            return null;
        }
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) throws Exception {
        ConnectionProfile p = sessions.find(text(args, "verbindung"), ClaudeShare.STRUCTURE, call);
        ObjectName wanted = ObjectName.parse(text(args, "name"));
        return sessions.read(p, call, db -> describe(db, wanted, text(args, "art"), flag(args, "ddl"), number(args, "ab_zeile", 0)));
    }

    private static String describe(McpDb db, ObjectName wanted, String art, boolean ddl, int fromLine) throws SQLException, Problem {
        String note = null;
        Found f = find(db, wanted.owner == null ? db.schema() : wanted.owner, wanted);
        if (f == null && wanted.owner == null) {
            Found target = synonym(db, "PUBLIC", wanted.name);
            if (target != null) {
                note = wanted.name + " ist ein öffentliches Synonym für " + target.owner + "." + target.name + ".";
                f = target;
            }
        }
        if (f == null) {
            throw new Problem(missing(db, wanted));
        }
        if (f.kind("SYNONYM") != null && (art == null && f.kinds.size() == 1)) {
            Found target = synonym(db, f.owner, f.name);
            if (target != null) {
                note = f.owner + "." + f.name + " ist ein Synonym für " + target.owner + "." + target.name + ".";
                f = target;
            }
        }
        String type = choose(f, art);
        if (fromLine > 0 && !Catalog.isSource(type)) {
            throw new Problem("„ab_zeile“ gibt es nur bei Quelltext; " + f.owner + "." + f.name + " ist: " + Catalog.typeLabel(type) + ".");
        }
        McpText t = new McpText().head(1, f.owner + "." + f.name + " (" + label(type) + ")");
        if (note != null) {
            t.para(note);
        }
        String[] k = f.kind(type);
        t.para((k[1] == null || k[1].equals("VALID") ? "" : "Status: " + (k[1].equals("INVALID") ? "ungültig" : k[1]) + " · ")
                + "Angelegt " + k[2] + " · Geändert " + k[3]);
        String[] body = f.kind(type + " BODY");
        if (body != null && "INVALID".equals(body[1])) {
            t.para("Der Body ist ungültig, zuletzt geändert " + body[3] + ".");
        }
        StringBuilder also = new StringBuilder();
        for (String[] o : f.kinds) {
            // eine Materialized View steht auch als Tabelle im Katalog, ein Body gehört zu seiner Spezifikation
            if (!o[0].equals(type) && !o[0].equals(type + " BODY") && !(type.equals("MATERIALIZED VIEW") && o[0].equals("TABLE"))) {
                also.append(also.length() == 0 ? "" : ", ").append(o[0]);
            }
        }
        if (also.length() > 0) {
            t.para("Unter demselben Namen gibt es noch: " + also + ". Mit „art“ auswählen.");
        }
        if (Catalog.isRelation(type)) {
            relation(db, t, f, type);
            if (ddl) {
                ddl(db, t, f, type);
            }
        } else if (Catalog.isSource(type)) {
            source(db, t, f, type, art, fromLine);
        } else {
            ddl(db, t, f, type);
        }
        return t.toString();
    }

    // ------------------------------------------------------------------ Finden

    private static Found find(McpDb db, String owner, ObjectName wanted) throws SQLException {
        Found f = find(db, owner, wanted.name);
        return f != null || wanted.exact.equals(wanted.name) ? f : find(db, owner, wanted.exact);
    }

    private static Found find(McpDb db, String owner, String name) throws SQLException {
        InfoSource.Rows r = db.query(db.sql(owner).find(name));
        if (r.isEmpty()) {
            return null;
        }
        Found f = new Found();
        f.owner = owner;
        f.name = name;
        f.kinds = r.getRows();
        return f;
    }

    /** Das Objekt hinter einem Synonym; {@code null}, wenn es keins gibt, es über einen Datenbank-Link geht oder nicht sichtbar ist. */
    private static Found synonym(McpDb db, String owner, String name) throws SQLException {
        String o = owner;
        String n = name;
        // Ein Synonym darf auf ein Synonym zeigen; im Kreis laufen soll das hier nicht
        for (int i = 0; i < 5; i++) {
            InfoSource.Rows r = db.query(db.sql(o).synonym(n));
            if (r.isEmpty() || r.get(0, 0) == null || r.get(0, 2) != null) {
                return null;
            }
            o = r.get(0, 0);
            n = r.get(0, 1);
            Found f = find(db, o, n);
            if (f == null || f.kind("SYNONYM") == null) {
                return f;
            }
        }
        return null;
    }

    private static String missing(McpDb db, ObjectName wanted) throws SQLException {
        String owner = wanted.owner == null ? db.schema() : wanted.owner;
        StringBuilder sb = new StringBuilder("„" + owner + "." + wanted.name + "“ gibt es nicht, oder die Verbindung darf es nicht sehen.");
        String like = wanted.name.replace("*", "").replace("?", "");
        // Zuletzt verkürzt suchen: findet auch, was am Ende anders heißt (KUNDE für KUNDEN)
        for (String s : new String[] {like, like.length() > 4 ? like.substring(0, like.length() - 1) : like}) {
            InfoSource.Rows near = s.isEmpty() ? null : db.query(db.sql(owner).search(null, McpSql.like(s), false, 10));
            if (near != null && !near.isEmpty()) {
                sb.append(" Ähnlich:");
                for (int i = 0; i < near.size(); i++) {
                    sb.append(i == 0 ? " " : ", ").append(near.get(i, 0)).append(" (").append(near.get(i, 1)).append(')');
                }
                return sb.append('.').toString();
            }
        }
        return sb.toString();
    }

    private static String choose(Found f, String art) throws Problem {
        if (art != null) {
            if (f.kind(art) == null) {
                StringBuilder sb = new StringBuilder();
                for (String[] k : f.kinds) {
                    sb.append(sb.length() == 0 ? "" : ", ").append(k[0]);
                }
                throw new Problem(f.owner + "." + f.name + " gibt es nicht als " + art + ", nur als: " + sb + ".");
            }
            return art;
        }
        for (String t : ORDER) {
            if (f.kind(t) != null) {
                return t;
            }
        }
        return f.kinds.get(0)[0];
    }

    private static String label(String type) {
        return type.endsWith(" BODY") ? Catalog.typeLabel(type.substring(0, type.length() - 5)) + ", Body" : Catalog.typeLabel(type);
    }

    // ------------------------------------------------------------------ Tabellen und Views

    private static void relation(McpDb db, McpText t, Found f, String type) throws SQLException {
        McpSql sql = db.sql(f.owner);
        InfoSource.Rows comment = db.query(sql.comment(f.name));
        if (comment.get(0, 0) != null) {
            t.para("Kommentar: " + comment.get(0, 0).trim());
        }
        InfoSource.Rows cols = db.query(sql.columns(f.name));
        t.head(2, "Spalten");
        if (cols.isEmpty()) {
            t.para("Keine sichtbar; eine View, die nie gültig war, hat keine.");
        } else {
            t.table(cols);
        }

        boolean spatial = false;
        for (int i = 0; i < cols.size(); i++) {
            spatial |= String.valueOf(cols.get(i, 2)).startsWith("SDO_GEOMETRY");
        }
        if (spatial) {
            section(db, t, "Geometriespalten", sql.geometry(f.name), "Keine Metadaten in USER_SDO_GEOM_METADATA.");
        }

        constraints(db, t, f, sql);
        indexes(db, t, f, sql);
        section(db, t, "Trigger", sql.triggers(f.name), null);
        errors(db, t, f, null);

        if (!type.equals("TABLE")) {
            StringBuilder problem = new StringBuilder();
            InfoSource.Rows q = db.optional(sql.viewText(f.name, type.equals("MATERIALIZED VIEW")), problem);
            t.head(2, "Abfrage");
            if (q.get(0, 0) != null) {
                t.code(cut(q.get(0, 0).trim(), SOURCE_MAX));
            } else {
                t.para("Nicht lesbar" + (problem.length() == 0 ? "." : ": " + problem));
            }
        }
    }

    /** Constraints, dann die Fremdschlüssel in beide Richtungen. */
    private static void constraints(McpDb db, McpText t, Found f, McpSql sql) throws SQLException {
        List<String[]> all = db.query(sql.constraints(f.name)).getRows();
        if (all.isEmpty()) {
            return;
        }
        Map<String, String> columns = joined(db.query(sql.constraintColumns(f.name)));
        List<String[]> plain = new ArrayList<String[]>();
        List<String[]> foreign = new ArrayList<String[]>();
        Set<String> keys = new LinkedHashSet<String>();
        for (String[] r : all) {
            String type = r[1];
            if ("R".equals(type)) {
                foreign.add(r);
                continue;
            }
            if ("P".equals(type) || "U".equals(type)) {
                keys.add(r[0]);
            }
            // NOT NULL steht schon bei den Spalten
            if (!"C".equals(type) || r[6] == null || !NOT_NULL.matcher(r[6]).matches()) {
                plain.add(new String[] {r[0], "P".equals(type) ? "Primärschlüssel" : "U".equals(type) ? "Eindeutig" : "C".equals(type) ? "Check"
                        : type, columns.get(r[0]), r[6], unless(r[5], "ENABLED")});
            }
        }
        if (!plain.isEmpty()) {
            t.head(2, "Constraints").table(Arrays.asList("Constraint", "Art", "Spalten", "Bedingung", "Status"), plain);
        }
        if (!foreign.isEmpty()) {
            Map<String, String[]> targets = lookUp(db, foreign, 2, 3);
            List<String[]> rows = new ArrayList<String[]>();
            for (String[] r : foreign) {
                String[] k = targets.get(r[2] + "." + r[3]);
                rows.add(new String[] {r[0], columns.get(r[0]), r[2] + "." + (k == null ? "(nicht sichtbar, " + r[3] + ")" : k[0]),
                        k == null ? null : k[1], unless(r[4], "NO ACTION"), unless(r[5], "ENABLED")});
            }
            t.head(2, "Fremdschlüssel").table(Arrays.asList("Fremdschlüssel", "Spalten", "Nach", "Zielspalten", "Beim Löschen", "Status"), rows);
        }
        if (!keys.isEmpty()) {
            incoming(db, t, sql, keys, columns);
        }
    }

    /** Fremdschlüssel anderer Tabellen, die auf diese Schlüssel zeigen. */
    private static void incoming(McpDb db, McpText t, McpSql sql, Set<String> keys, Map<String, String> columns) throws SQLException {
        List<String[]> in = new ArrayList<String[]>(db.query(sql.referencing(keys)).getRows());
        StringBuilder problem = new StringBuilder();
        for (String[] r : db.remembered(sql.referencingFromOutside(), problem).getRows()) {
            if (keys.contains(r[3])) {
                in.add(r);
            }
        }
        if (in.isEmpty() && problem.length() == 0) {
            return;
        }
        t.head(2, "Verweise anderer Tabellen hierher");
        if (!in.isEmpty()) {
            Map<String, String[]> from = lookUp(db, in, 1, 0);
            List<String[]> rows = new ArrayList<String[]>();
            for (String[] r : in) {
                String[] k = from.get(r[1] + "." + r[0]);
                rows.add(new String[] {r[0], r[1] + "." + r[2], k == null ? null : k[1], columns.get(r[3]), unless(r[4], "NO ACTION"),
                        unless(r[5], "ENABLED")});
            }
            t.table(Arrays.asList("Fremdschlüssel", "Von", "Spalten", "Zielspalten", "Beim Löschen", "Status"), rows);
        }
        if (problem.length() > 0) {
            t.para("Verweise aus anderen Schemata fehlen hier: " + problem + ".");
        }
    }

    /**
     * Tabelle und Spalten zu Constraints, je Schema eine Abfrage: „BESITZER.CONSTRAINT“ → Tabelle, Spalten.
     *
     * @param owner Spalte mit dem Besitzer in {@code rows}
     * @param name  Spalte mit dem Constraint
     */
    private static Map<String, String[]> lookUp(McpDb db, List<String[]> rows, int owner, int name) throws SQLException {
        Map<String, Set<String>> wanted = new LinkedHashMap<String, Set<String>>();
        for (String[] r : rows) {
            wanted.computeIfAbsent(r[owner], k -> new LinkedHashSet<String>()).add(r[name]);
        }
        Map<String, String[]> out = new LinkedHashMap<String, String[]>();
        for (Map.Entry<String, Set<String>> e : wanted.entrySet()) {
            for (String[] r : db.query(db.sql(e.getKey()).columnsOf(e.getValue())).getRows()) {
                String[] k = out.computeIfAbsent(e.getKey() + "." + r[0], x -> new String[] {r[2], null});
                k[1] = k[1] == null ? r[1] : k[1] + ", " + r[1];
            }
        }
        return out;
    }

    /** Name in Spalte 1, Spalten der Reihe nach in Spalte 2: Name → „A, B“. */
    private static Map<String, String> joined(InfoSource.Rows rows) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String[] r : rows.getRows()) {
            out.merge(r[0], String.valueOf(r[1]), (a, b) -> a + ", " + b);
        }
        return out;
    }

    private static void indexes(McpDb db, McpText t, Found f, McpSql sql) throws SQLException {
        StringBuilder problem = new StringBuilder();
        List<String[]> all = db.optional(sql.indexes(f.name), problem).getRows();
        Map<String, String> columns = all.isEmpty() ? null : joined(db.optional(sql.indexColumns(f.name), problem));
        if (problem.length() > 0) {
            t.head(2, "Indizes").para("Nicht lesbar: " + problem);
        }
        if (!all.isEmpty()) {
            List<String[]> rows = new ArrayList<String[]>();
            for (String[] r : all) {
                rows.add(new String[] {r[6] == null ? r[0] : r[6] + "." + r[0], r[1], r[2], columns.get(r[0]), r[3], r[4], r[5]});
            }
            if (problem.length() == 0) {
                t.head(2, "Indizes");
            }
            t.table(Arrays.asList("Index", "Art", "Eindeutig", "Spalten", "Indextyp", "Status", "Domain-Status"), rows);
        }
    }

    /** Der Wert, wenn er etwas sagt; der Normalfall bleibt leer. */
    private static String unless(String value, String normal) {
        return normal.equals(value) ? null : value;
    }

    /** Ein Abschnitt aus einer Abfrage. Ohne Zeilen erscheint er nur, wenn {@code empty} etwas dazu sagt, oder wenn sie scheiterte. */
    private static void section(McpDb db, McpText t, String title, McpSql.Query q, String empty) throws SQLException {
        StringBuilder problem = new StringBuilder();
        InfoSource.Rows r = db.optional(q, problem);
        if (problem.length() > 0) {
            t.head(2, title).para("Nicht lesbar: " + problem);
        } else if (!r.isEmpty()) {
            t.head(2, title).table(r);
        } else if (empty != null) {
            t.head(2, title).para(empty);
        }
    }

    // ------------------------------------------------------------------ Quelltext

    private static void source(McpDb db, McpText t, Found f, String type, String art, int fromLine) throws SQLException, Problem {
        if (type.equals("TRIGGER")) {
            InfoSource.Rows r = db.query(db.sql(f.owner).trigger(f.name));
            if (!r.isEmpty()) {
                t.para("Hängt an " + r.get(0, 0) + ", " + ("ENABLED".equals(r.get(0, 1)) ? "eingeschaltet" : "ausgeschaltet") + ".");
            }
        }
        List<String> parts = new ArrayList<String>();
        parts.add(type);
        if (art == null && f.kind(type + " BODY") != null) {
            parts.add(type + " BODY");
        }
        if (fromLine > 0 && parts.size() > 1) {
            throw new Problem("Zu „ab_zeile“ gehört hier „art“: " + parts.get(0) + " oder " + parts.get(1) + ".");
        }
        int left = SOURCE_MAX;
        List<List<String[]>> texts = new ArrayList<List<String[]>>();
        for (String part : parts) {
            List<String[]> lines = db.query(db.sql(f.owner).source(f.name, part)).getRows();
            texts.add(lines);
            left -= unit(t, part, lines, Math.max(1, fromLine), Math.max(4000, left), parts.size() > 1);
        }
        errors(db, t, f, new Lines(parts, texts));
        if (art != null && f.kind(type + " BODY") != null) {
            t.para("Es gibt auch einen Body: „art“ " + type + " BODY.");
        }
    }

    /** Eine Einheit, so weit der Platz reicht; Rückgabe: verbrauchte Zeichen. */
    private static int unit(McpText t, String type, List<String[]> lines, int from, int room, boolean titled) throws Problem {
        int n = lines.size();
        if (n == 0) {
            t.head(2, titled ? label(type) : "Quelltext").para("Nicht sichtbar; dafür braucht die Verbindung mehr Rechte.");
            return 0;
        }
        if (from > n) {
            throw new Problem("Der Quelltext hat nur " + n + " Zeilen.");
        }
        StringBuilder start = new StringBuilder();
        for (int i = 0; i < Math.min(5, n); i++) {
            start.append(lines.get(i)[0] == null ? "\n" : lines.get(i)[0]);
        }
        if (WRAPPED.matcher(start).matches()) {
            t.head(2, titled ? label(type) : "Quelltext").para("Verschlüsselt (wrapped), nicht lesbar.");
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        int to = from - 1;
        while (to < n) {
            String s = lines.get(to)[0] == null ? "\n" : lines.get(to)[0];
            if (to >= from && sb.length() + s.length() > room) {
                break;
            }
            sb.append(s);
            to++;
        }
        boolean whole = from == 1 && to == n;
        t.head(2, (titled ? label(type) : "Quelltext") + (whole ? "" : ", Zeile " + from + " bis " + to + " von " + n));
        t.code(sb.toString());
        if (to < n) {
            t.para("Gekürzt. Weiter mit „art“ " + type + " und „ab_zeile“ " + (to + 1) + ".");
        }
        return sb.length();
    }

    /** Der gelesene Quelltext, damit zu einem Fehler die Zeile dastehen kann. */
    private static final class Lines {
        private final List<String> parts;
        private final List<List<String[]>> texts;

        Lines(List<String> parts, List<List<String[]>> texts) {
            this.parts = parts;
            this.texts = texts;
        }

        boolean covers(String type) {
            return parts.contains(type);
        }

        String at(String type, String line) {
            int i = parts.indexOf(type);
            int n;
            try {
                n = Integer.parseInt(line);
            } catch (NumberFormatException ex) {
                return null;
            }
            return i < 0 || n < 1 || n > texts.get(i).size() ? null : texts.get(i).get(n - 1)[0];
        }
    }

    private static void errors(McpDb db, McpText t, Found f, Lines source) throws SQLException {
        InfoSource.Rows r = db.query(db.sql(f.owner).errors(f.name));
        List<String[]> rows = new ArrayList<String[]>();
        for (String[] e : r.getRows()) {
            if (source == null || source.covers(e[0])) {
                rows.add(new String[] {e[0], e[1], e[2], "WARNING".equals(e[3]) ? "Warnung" : "Fehler", e[4],
                        source == null ? null : source.at(e[0], e[1])});
            }
        }
        if (!rows.isEmpty()) {
            t.head(2, "Kompilierfehler").table(Arrays.asList("Einheit", "Zeile", "Spalte", "Art", "Meldung", "Quelltext dort"), rows);
        }
    }

    // ------------------------------------------------------------------ DDL

    private static void ddl(McpDb db, McpText t, Found f, String type) throws SQLException {
        StringBuilder problem = new StringBuilder();
        String s = db.ddl(f.owner, f.name, type, problem);
        t.head(2, "DDL");
        if (s != null) {
            t.code(cut(s, SOURCE_MAX));
        } else {
            t.para("Nicht lesbar" + (problem.length() == 0 ? "." : ": " + problem) + " Für fremde Schemata braucht die Verbindung die Rolle "
                    + "SELECT_CATALOG_ROLE; „GRANT-Skript …“ in Oracle_Developer bereitet sie vor.");
        }
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "\n-- … gekürzt, insgesamt " + s.length() + " Zeichen";
    }
}
