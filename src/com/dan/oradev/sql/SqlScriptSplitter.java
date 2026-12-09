package com.dan.oradev.sql;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Zerlegt den Text eines Worksheets in einzelne Anweisungen, so wie SQL*Plus
 * und der SQL Developer es tun: SQL endet am Semikolon, PL/SQL-Einheiten an
 * einer Zeile, die nur aus {@code /} besteht, SQL*Plus-Befehle am Zeilenende.
 * Zeichenketten (auch {@code q'[…]'}), Bezeichner in Anführungszeichen und
 * Kommentare werden dabei übersprungen.
 */
public final class SqlScriptSplitter {

    private static final Set<String> SQLPLUS = new HashSet<String>(Arrays.asList(
            "SET", "PROMPT", "SHOW", "SPOOL", "DEFINE", "UNDEFINE", "WHENEVER", "EXEC", "EXECUTE",
            "REM", "REMARK", "COLUMN", "COL", "CLEAR", "ACCEPT", "PAUSE", "EXIT", "QUIT",
            "VARIABLE", "VAR", "PRINT", "DESC", "DESCRIBE", "TTITLE", "BTITLE", "BREAK", "HOST"));
    private static final Set<String> SET_IS_SQL = new HashSet<String>(Arrays.asList(
            "TRANSACTION", "ROLE", "CONSTRAINT", "CONSTRAINTS"));
    private static final Set<String> PLSQL_UNITS = new HashSet<String>(Arrays.asList(
            "PROCEDURE", "FUNCTION", "PACKAGE", "TRIGGER", "TYPE"));
    private static final Set<String> CREATE_FILLERS = new HashSet<String>(Arrays.asList(
            "OR", "REPLACE", "EDITIONABLE", "NONEDITIONABLE", "FORCE", "NO"));
    private static final Set<String> DML = new HashSet<String>(Arrays.asList(
            "INSERT", "UPDATE", "DELETE", "MERGE"));
    private static final Set<String> TCL = new HashSet<String>(Arrays.asList(
            "COMMIT", "ROLLBACK", "SAVEPOINT"));

    private SqlScriptSplitter() { }

    public static List<SqlStatement> split(String source) {
        List<SqlStatement> out = new ArrayList<SqlStatement>();
        String s = source == null ? "" : source;
        int n = s.length();
        int i = 0;
        while (true) {
            i = skipBlank(s, i);
            if (i >= n) {
                break;
            }
            int start = i;
            if (isSlashLine(s, i)) {
                // einzelner Schrägstrich ohne Anweisung davor: nichts auszuführen
                i = lineEnd(s, i);
                continue;
            }
            List<String> words = leadingWords(s, i, 6);
            String first = words.isEmpty() ? "" : words.get(0);
            String second = words.size() > 1 ? words.get(1) : "";

            if (s.charAt(i) == '@' || (SQLPLUS.contains(first) && !("SET".equals(first) && SET_IS_SQL.contains(second)))) {
                int end = lineEnd(s, i);
                String line = s.substring(start, end).trim();
                if (line.endsWith(";")) {
                    line = line.substring(0, line.length() - 1).trim();
                }
                out.add(new SqlStatement(line, start, end, SqlStatement.Kind.SQLPLUS, first));
                i = end;
                continue;
            }

            boolean unit = isPlsqlUnit(words);
            boolean block = "BEGIN".equals(first) || "DECLARE".equals(first);
            int textEnd;
            int end;
            if (unit || block) {
                int p = i;
                int slash = -1;
                while (p < n) {
                    if (atLineStart(s, p) && isSlashLine(s, p)) {
                        slash = p;
                        break;
                    }
                    p = next(s, p);
                }
                textEnd = slash < 0 ? n : slash;
                end = slash < 0 ? n : lineEnd(s, slash);
            } else {
                int p = i;
                textEnd = -1;
                end = n;
                while (p < n) {
                    char c = s.charAt(p);
                    if (c == ';') {
                        textEnd = p;
                        end = p + 1;
                        break;
                    }
                    if (atLineStart(s, p) && isSlashLine(s, p)) {
                        textEnd = p;
                        end = lineEnd(s, p);
                        break;
                    }
                    p = next(s, p);
                }
                if (textEnd < 0) {
                    textEnd = n;
                }
            }
            String text = rtrim(s.substring(start, textEnd));
            if (!text.isEmpty()) {
                out.add(new SqlStatement(text, start, end, kindOf(first, unit, block, s.charAt(start)),
                        verbOf(words)));
            }
            i = Math.max(end, start + 1);
        }
        return out;
    }

    /**
     * Die Anweisung an der Schreibmarke: die, in der sie steht, sonst die
     * letzte davor, sonst die erste danach.
     */
    public static SqlStatement statementAt(List<SqlStatement> list, int caret) {
        SqlStatement before = null;
        for (SqlStatement st : list) {
            if (caret >= st.getStart() && caret <= st.getEnd()) {
                return st;
            }
            if (st.getEnd() <= caret) {
                before = st;
            }
        }
        if (before != null) {
            return before;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    // ------------------------------------------------------------------ Einordnung

    private static boolean isPlsqlUnit(List<String> words) {
        if (words.isEmpty() || !"CREATE".equals(words.get(0))) {
            return false;
        }
        for (int k = 1; k < words.size(); k++) {
            String w = words.get(k);
            if (CREATE_FILLERS.contains(w)) {
                continue;
            }
            return PLSQL_UNITS.contains(w);
        }
        return false;
    }

    private static SqlStatement.Kind kindOf(String first, boolean unit, boolean block, char firstChar) {
        if (unit) {
            return SqlStatement.Kind.DDL;
        }
        if (block || "CALL".equals(first)) {
            return SqlStatement.Kind.PLSQL;
        }
        if ("SELECT".equals(first) || "WITH".equals(first) || firstChar == '(') {
            return SqlStatement.Kind.QUERY;
        }
        if (DML.contains(first)) {
            return SqlStatement.Kind.DML;
        }
        if (TCL.contains(first)) {
            return SqlStatement.Kind.TCL;
        }
        return SqlStatement.Kind.DDL;
    }

    private static final Set<String> OBJECT_FILLERS = new HashSet<String>(Arrays.asList(
            "OR", "REPLACE", "EDITIONABLE", "NONEDITIONABLE", "FORCE", "NO", "GLOBAL", "TEMPORARY", "PRIVATE",
            "UNIQUE", "BITMAP", "PUBLIC", "SHARDED", "DUPLICATED", "IMMUTABLE", "BLOCKCHAIN"));

    /** Verb und Objektart, z. B. {@code CREATE PACKAGE BODY}, {@code DROP TABLE}; sonst das erste Wort. */
    private static String verbOf(List<String> words) {
        if (words.isEmpty()) {
            return "";
        }
        String first = words.get(0);
        if (!("CREATE".equals(first) || "ALTER".equals(first) || "DROP".equals(first)
                || "TRUNCATE".equals(first) || "COMMENT".equals(first))) {
            return first;
        }
        for (int k = 1; k < words.size(); k++) {
            String w = words.get(k);
            if (OBJECT_FILLERS.contains(w)) {
                continue;
            }
            String next = k + 1 < words.size() ? words.get(k + 1) : "";
            if (("MATERIALIZED".equals(w) && "VIEW".equals(next))
                    || (("PACKAGE".equals(w) || "TYPE".equals(w)) && "BODY".equals(next))) {
                return first + " " + w + " " + next;
            }
            return first + " " + w;
        }
        return first;
    }

    // ------------------------------------------------------------------ Abtasten

    /** Überspringt Leerraum und Kommentare zwischen zwei Anweisungen. */
    private static int skipBlank(String s, int i) {
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
                i = lineEnd(s, i);
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                i = e < 0 ? n : e + 2;
            } else {
                break;
            }
        }
        return i;
    }

    /** Nächste Position hinter dem Element an Stelle i (Zeichenkette, Kommentar oder ein Zeichen). */
    private static int next(String s, int i) {
        int n = s.length();
        char c = s.charAt(i);
        if (c == '\'') {
            return endOfString(s, i);
        }
        if ((c == 'q' || c == 'Q') && i + 2 < n && s.charAt(i + 1) == '\'' && !isWordChar(s, i - 1)) {
            char open = s.charAt(i + 2);
            char close = open == '[' ? ']' : open == '{' ? '}' : open == '(' ? ')' : open == '<' ? '>' : open;
            int e = s.indexOf(close + "'", i + 3);
            return e < 0 ? n : e + 2;
        }
        if (c == '"') {
            int e = s.indexOf('"', i + 1);
            return e < 0 ? n : e + 1;
        }
        if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
            return lineEnd(s, i);
        }
        if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
            int e = s.indexOf("*/", i + 2);
            return e < 0 ? n : e + 2;
        }
        return i + 1;
    }

    private static int endOfString(String s, int i) {
        int n = s.length();
        int p = i + 1;
        while (p < n) {
            if (s.charAt(p) == '\'') {
                if (p + 1 < n && s.charAt(p + 1) == '\'') {
                    p += 2;
                    continue;
                }
                return p + 1;
            }
            p++;
        }
        return n;
    }

    private static boolean isWordChar(String s, int i) {
        if (i < 0 || i >= s.length()) {
            return false;
        }
        char c = s.charAt(i);
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '#';
    }

    private static boolean atLineStart(String s, int i) {
        int p = i - 1;
        while (p >= 0) {
            char c = s.charAt(p);
            if (c == '\n') {
                return true;
            }
            if (c != ' ' && c != '\t' && c != '\r') {
                return false;
            }
            p--;
        }
        return true;
    }

    /** {@code true}, wenn ab i bis zum Zeilenende nur ein Schrägstrich steht. */
    private static boolean isSlashLine(String s, int i) {
        int n = s.length();
        int p = i;
        while (p < n && (s.charAt(p) == ' ' || s.charAt(p) == '\t')) {
            p++;
        }
        if (p >= n || s.charAt(p) != '/') {
            return false;
        }
        p++;
        while (p < n && s.charAt(p) != '\n') {
            if (!Character.isWhitespace(s.charAt(p))) {
                return false;
            }
            p++;
        }
        return atLineStart(s, i);
    }

    private static int lineEnd(String s, int i) {
        int e = s.indexOf('\n', i);
        return e < 0 ? s.length() : e + 1;
    }

    /** Die ersten Wörter ab i in Großschrift; Kommentare dazwischen zählen nicht. */
    private static List<String> leadingWords(String s, int i, int max) {
        List<String> words = new ArrayList<String>();
        int n = s.length();
        int p = i;
        while (p < n && words.size() < max) {
            p = skipBlank(s, p);
            if (p >= n) {
                break;
            }
            int b = p;
            while (p < n && (Character.isLetter(s.charAt(p)) || (p > b && isWordChar(s, p)))) {
                p++;
            }
            if (p == b) {
                break;
            }
            words.add(s.substring(b, p).toUpperCase());
        }
        return words;
    }

    private static String rtrim(String t) {
        int e = t.length();
        while (e > 0 && Character.isWhitespace(t.charAt(e - 1))) {
            e--;
        }
        return t.substring(0, e);
    }
}
