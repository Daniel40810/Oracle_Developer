package com.dan.oradev.sql;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Eine PL/SQL-Einheit, wie sie in einer {@code CREATE}-Anweisung steht: Art,
 * Besitzer und Name. Damit lassen sich nach dem Ausführen die Kompilierfehler
 * aus {@code ALL_ERRORS} holen und auf Stellen im Text zurückrechnen.
 */
public final class CompileUnit {

    private static final Pattern HEAD = Pattern.compile(
            "(?is)^\\s*CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:NON)?EDITIONABLE\\s+)?"
            + "(PACKAGE\\s+BODY|TYPE\\s+BODY|PACKAGE|PROCEDURE|FUNCTION|TRIGGER|TYPE)\\s+"
            + "(\"[^\"]+\"|[\\w$#]+)(?:\\s*\\.\\s*(\"[^\"]+\"|[\\w$#]+))?");

    private final String owner;
    private final String name;
    private final String type;
    private final int sourceOffset;

    private CompileUnit(String owner, String name, String type, int sourceOffset) {
        this.owner = owner;
        this.name = name;
        this.type = type;
        this.sourceOffset = sourceOffset;
    }

    /** Liest Art und Name aus einer Anweisung; {@code null}, wenn sie keine PL/SQL-Einheit anlegt. */
    public static CompileUnit parse(String statement) {
        Matcher m = HEAD.matcher(statement);
        if (!m.find()) {
            return null;
        }
        String type = m.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        String first = m.group(2);
        String second = m.group(3);
        String owner = second == null ? null : unquote(first);
        String name = unquote(second == null ? first : second);
        return new CompileUnit(owner, name, type, m.start(1));
    }

    private static String unquote(String id) {
        if (id.startsWith("\"")) {
            return id.substring(1, id.length() - 1);
        }
        return id.toUpperCase(Locale.ROOT);
    }

    /** Besitzer oder {@code null}, wenn die Anweisung keinen nennt (dann gilt das aktuelle Schema). */
    public String getOwner() { return owner; }
    public String getName() { return name; }

    /** Objektart wie in {@code ALL_ERRORS.TYPE}, z. B. {@code PACKAGE BODY}. */
    public String getType() { return type; }

    /**
     * Rechnet Zeile und Spalte aus {@code ALL_ERRORS} in eine Stelle der
     * Anweisung um. Die Zählung der Datenbank beginnt beim Schlüsselwort der
     * Einheit, also hinter {@code CREATE OR REPLACE}.
     */
    public int offsetOf(String statement, int line, int column) {
        int pos = Math.min(sourceOffset, statement.length());
        for (int l = 1; l < line; l++) {
            int nl = statement.indexOf('\n', pos);
            if (nl < 0) {
                return statement.length();
            }
            pos = nl + 1;
        }
        return Math.min(statement.length(), pos + Math.max(0, column - 1));
    }

    /** Abfrage der Kompilierfehler dieser Einheit. */
    public String errorsSql() {
        String ownerExpr = owner == null ? "SYS_CONTEXT('USERENV','CURRENT_SCHEMA')" : Sql.lit(owner);
        return "SELECT line, position, text FROM all_errors WHERE owner = " + ownerExpr + " AND name = "
                + Sql.lit(name) + " AND type = " + Sql.lit(type) + " AND attribute = 'ERROR' ORDER BY sequence";
    }
}
