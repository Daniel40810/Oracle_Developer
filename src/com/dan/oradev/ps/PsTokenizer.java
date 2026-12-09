package com.dan.oradev.ps;

import com.dan.fcodeeditor.FSyntaxTokenizer;
import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Zerlegt PowerShell für die Hervorhebung: Kommentare (auch Blockkommentare),
 * Zeichenketten samt Here-Strings, Variablen, Schlüsselwörter, Cmdlets nach
 * dem Muster Verb-Substantiv, Operatoren wie {@code -eq} und Typangaben.
 */
public final class PsTokenizer implements FSyntaxTokenizer {

    private static final Set<String> KEYWORDS = new HashSet<String>(Arrays.asList(
            "begin", "break", "catch", "class", "continue", "data", "do", "dynamicparam", "else", "elseif", "end", "enum",
            "exit", "filter", "finally", "for", "foreach", "function", "hidden", "if", "in", "param", "process", "return",
            "static", "switch", "throw", "trap", "try", "until", "using", "while", "workflow"));

    private static final Set<String> OPERATORS = new HashSet<String>(Arrays.asList(
            "eq", "ne", "gt", "ge", "lt", "le", "like", "notlike", "match", "notmatch", "contains", "notcontains", "in",
            "notin", "replace", "split", "join", "and", "or", "not", "xor", "band", "bor", "bxor", "bnot", "is", "isnot",
            "as", "f", "ieq", "ceq", "ine", "cne", "ilike", "clike", "imatch", "cmatch", "shl", "shr"));

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    @Override
    public List<FToken> tokenize(String text) {
        List<FToken> out = new ArrayList<FToken>();
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            int start = i;
            if (c == '<' && i + 1 < n && text.charAt(i + 1) == '#') {
                int end = text.indexOf("#>", i + 2);
                i = end < 0 ? n : end + 2;
                out.add(new FToken(start, i, FTokenType.COMMENT));
            } else if (c == '#') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
                out.add(new FToken(start, i, FTokenType.COMMENT));
            } else if (c == '@' && i + 1 < n && (text.charAt(i + 1) == '\'' || text.charAt(i + 1) == '"')
                    && lineEndsAfter(text, i + 2)) {
                // Here-String: endet an einer Zeile, die mit '@ oder "@ beginnt
                String close = "\n" + text.charAt(i + 1) + "@";
                int end = text.indexOf(close, i + 2);
                i = end < 0 ? n : end + close.length();
                out.add(new FToken(start, i, FTokenType.STRING));
            } else if (c == '\'') {
                i++;
                while (i < n) {
                    if (text.charAt(i) == '\'') {
                        if (i + 1 < n && text.charAt(i + 1) == '\'') {
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    i++;
                }
                out.add(new FToken(start, i, FTokenType.STRING));
            } else if (c == '"') {
                i++;
                while (i < n) {
                    char d = text.charAt(i);
                    if (d == '`' && i + 1 < n) {
                        i += 2;
                        continue;
                    }
                    if (d == '"') {
                        if (i + 1 < n && text.charAt(i + 1) == '"') {
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    i++;
                }
                out.add(new FToken(start, i, FTokenType.STRING));
            } else if (c == '$') {
                i++;
                if (i < n && text.charAt(i) == '{') {
                    int end = text.indexOf('}', i);
                    i = end < 0 ? n : end + 1;
                } else {
                    while (i < n && (word(text.charAt(i)) || text.charAt(i) == ':' && i + 1 < n && word(text.charAt(i + 1))
                            || text.charAt(i) == '?' && i == start + 1 || text.charAt(i) == '^' && i == start + 1)) {
                        i++;
                    }
                }
                out.add(new FToken(start, i, i - start > 1 ? FTokenType.KEY : FTokenType.OPERATOR));
            } else if (c == '[' && typeEnd(text, i) > 0) {
                i = typeEnd(text, i);
                out.add(new FToken(start, i, FTokenType.CUSTOM));
            } else if (c == '-' && i + 1 < n && Character.isLetter(text.charAt(i + 1))
                    && (i == 0 || !word(text.charAt(i - 1)))) {
                i++;
                while (i < n && Character.isLetter(text.charAt(i))) {
                    i++;
                }
                String op = text.substring(start + 1, i).toLowerCase(Locale.ROOT);
                // -eq und Verwandte sind Operatoren, alles andere ist ein Parametername
                out.add(new FToken(start, i, OPERATORS.contains(op) ? FTokenType.OPERATOR : FTokenType.PUNCTUATION));
            } else if (Character.isDigit(c)) {
                while (i < n && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '.' && i + 1 < n
                        && Character.isDigit(text.charAt(i + 1)))) {
                    i++;
                }
                out.add(new FToken(start, i, FTokenType.NUMBER));
            } else if (Character.isLetter(c) || c == '_') {
                boolean dash = false;
                while (i < n && (word(text.charAt(i)) || text.charAt(i) == '-' && i + 1 < n
                        && Character.isLetter(text.charAt(i + 1)) && !dash)) {
                    dash |= text.charAt(i) == '-';
                    i++;
                }
                String w = text.substring(start, i);
                if (dash) {
                    out.add(new FToken(start, i, FTokenType.CUSTOM));
                } else if (KEYWORDS.contains(w.toLowerCase(Locale.ROOT))) {
                    out.add(new FToken(start, i, FTokenType.KEYWORD));
                } else {
                    out.add(new FToken(start, i, FTokenType.PLAIN));
                }
            } else {
                i++;
                out.add(new FToken(start, i, "{}()[];,.".indexOf(c) >= 0 ? FTokenType.PUNCTUATION : FTokenType.OPERATOR));
            }
        }
        return out;
    }

    /** {@code true}, wenn nach der Position bis zum Zeilenende nichts mehr steht (Bedingung für Here-Strings). */
    private static boolean lineEndsAfter(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                return true;
            }
            if (c != ' ' && c != '\t' && c != '\r') {
                return false;
            }
        }
        return false;
    }

    /** Ende einer Typangabe wie {@code [int]} oder {@code [System.IO.File]}, sonst -1. */
    private static int typeEnd(String text, int from) {
        int i = from + 1;
        int n = text.length();
        if (i >= n || !Character.isLetter(text.charAt(i))) {
            return -1;
        }
        while (i < n && (word(text.charAt(i)) || text.charAt(i) == '.' || text.charAt(i) == '[' && i + 1 < n
                && text.charAt(i + 1) == ']' || text.charAt(i) == ']' && text.charAt(i - 1) == '[')) {
            i++;
        }
        return i < n && text.charAt(i) == ']' ? i + 1 : -1;
    }
}
