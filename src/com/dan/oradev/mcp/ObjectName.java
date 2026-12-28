package com.dan.oradev.mcp;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ein Objektname, wie Claude ihn nennt: {@code NAME}, {@code SCHEMA.NAME}, auch in Anführungszeichen. */
final class ObjectName {

    private static final Pattern FORM = Pattern.compile("\\s*(?:(\"[^\"]+\"|[^\".]+)\\s*\\.\\s*)?(\"[^\"]+\"|[^\".]+)\\s*");

    /** {@code null}, wenn kein Schema dabei steht. */
    final String owner;
    final String name;
    /** Der Name genau so, wie er dasteht; für Objekte in Kleinschrift ohne Anführungszeichen. */
    final String exact;

    private ObjectName(String owner, String name, String exact) {
        this.owner = owner;
        this.name = name;
        this.exact = exact;
    }

    static ObjectName parse(String text) throws McpTool.Problem {
        Matcher m = FORM.matcher(text);
        if (!m.matches()) {
            throw new McpTool.Problem("„" + text + "“ ist kein Objektname. Erwartet wird NAME oder SCHEMA.NAME.");
        }
        String n = m.group(2).trim();
        return new ObjectName(m.group(1) == null ? null : part(m.group(1)), part(n), n.startsWith("\"") ? part(n) : n);
    }

    /** Ein Teil des Namens nach den Regeln von Oracle: in Anführungszeichen wörtlich, sonst groß. */
    static String part(String s) {
        String t = s.trim();
        return t.length() > 2 && t.startsWith("\"") && t.endsWith("\"") ? t.substring(1, t.length() - 1) : t.toUpperCase(Locale.ROOT);
    }
}
