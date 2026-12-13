package com.dan.oradev.report;

import com.dan.fcodeeditor.FToken;
import com.dan.oradev.editor.OraSqlTokenizer;

import java.util.ArrayList;
import java.util.List;

/**
 * Färbt SQL für den Bericht: je Zeichen eine Art, gewonnen mit dem
 * Tokenizer des Editors ({@link OraSqlTokenizer}), damit SQL im Bericht so
 * aussieht wie im Worksheet – nur auf hellem Grund.
 */
public final class SqlStyle {

    /** Art eines Zeichens. */
    public enum Kind { PLAIN, KEYWORD, STRING, NUMBER, COMMENT, BUILTIN, BIND }

    /** Ein Stück einer Zeile mit einer Art. */
    public static final class Run {
        private final String text;
        private final Kind kind;

        Run(String text, Kind kind) {
            this.text = text;
            this.kind = kind;
        }

        public String getText() { return text; }
        public Kind getKind() { return kind; }
    }

    private SqlStyle() { }

    /** Art je Zeichen des Textes. */
    public static Kind[] classify(String sql) {
        String s = sql == null ? "" : sql;
        Kind[] kinds = new Kind[s.length()];
        java.util.Arrays.fill(kinds, Kind.PLAIN);
        List<FToken> tokens;
        try {
            tokens = new OraSqlTokenizer().tokenize(s);
        } catch (RuntimeException ex) {
            return kinds;
        }
        for (FToken t : tokens) {
            Kind k = kind(t);
            if (k == Kind.PLAIN) {
                continue;
            }
            for (int i = Math.max(0, t.getStart()); i < Math.min(s.length(), t.getEnd()); i++) {
                kinds[i] = k;
            }
        }
        return kinds;
    }

    private static Kind kind(FToken t) {
        switch (t.getType()) {
            case KEYWORD:
                return Kind.KEYWORD;
            case STRING:
                return Kind.STRING;
            case NUMBER:
                return Kind.NUMBER;
            case COMMENT:
                return Kind.COMMENT;
            case CUSTOM:
                return Kind.BUILTIN;
            case KEY:
                return Kind.BIND;
            default:
                return Kind.PLAIN;
        }
    }

    /** Zerlegt einen Ausschnitt {@code [from, to)} in Stücke gleicher Art. */
    public static List<Run> runs(String text, Kind[] kinds, int from, int to) {
        List<Run> out = new ArrayList<Run>();
        int i = from;
        while (i < to) {
            Kind k = kinds[i];
            int j = i + 1;
            while (j < to && kinds[j] == k) {
                j++;
            }
            out.add(new Run(text.substring(i, j), k));
            i = j;
        }
        return out;
    }
}
