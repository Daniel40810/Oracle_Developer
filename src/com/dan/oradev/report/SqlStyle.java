package com.dan.oradev.report;

import com.dan.fcodeeditor.FSyntaxTokenizer;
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

    /** Druckbarer Text (WinAnsi, Tabulatoren aufgelöst) mit der Art je Zeichen. */
    public static final class Printed {
        private final String text;
        private final Kind[] kinds;

        Printed(String text, Kind[] kinds) {
            this.text = text;
            this.kinds = kinds;
        }

        public String getText() { return text; }
        public Kind[] getKinds() { return kinds; }
    }

    /** Tabulator-Abstand im Listing (Spalten), wie im Editor. */
    public static final int TAB = 4;

    private SqlStyle() { }

    /** Art je Zeichen des Textes (SQL, Tokenizer des Editors). */
    public static Kind[] classify(String sql) {
        return classify(sql, new OraSqlTokenizer());
    }

    /** Art je Zeichen des Textes mit einem beliebigen Tokenizer des Editors (z. B. PowerShell). */
    public static Kind[] classify(String text, FSyntaxTokenizer tokenizer) {
        String s = text == null ? "" : text;
        Kind[] kinds = new Kind[s.length()];
        java.util.Arrays.fill(kinds, Kind.PLAIN);
        List<FToken> tokens;
        try {
            tokens = tokenizer.tokenize(s);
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

    /**
     * Macht Text druckbar und behält die Färbung: jedes Zeichen wird einzeln ersetzt
     * ({@link PdfFont#printable(String)}), Tabulatoren springen auf die nächste Spalte
     * im Abstand {@link #TAB}. Zeilenumbrüche bleiben als {@code \n}.
     */
    public static Printed printable(String text, Kind[] kinds) {
        String s = text == null ? "" : text;
        StringBuilder sb = new StringBuilder(s.length() + 16);
        List<Kind> out = new ArrayList<Kind>(s.length() + 16);
        int col = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            Kind k = kinds != null && i < kinds.length && kinds[i] != null ? kinds[i] : Kind.PLAIN;
            if (ch == '\n') {
                sb.append('\n');
                out.add(Kind.PLAIN);
                col = 0;
                continue;
            }
            if (ch == '\r') {
                continue;
            }
            String p;
            if (ch == '\t') {
                int n = TAB - (col % TAB);
                StringBuilder sp = new StringBuilder();
                for (int t = 0; t < n; t++) {
                    sp.append(' ');
                }
                p = sp.toString();
            } else if (Character.isHighSurrogate(ch) && i + 1 < s.length()) {
                p = "?";
                i++;
            } else {
                p = PdfFont.printable(String.valueOf(ch));
            }
            sb.append(p);
            for (int t = 0; t < p.length(); t++) {
                out.add(k);
            }
            col += p.length();
        }
        return new Printed(sb.toString(), out.toArray(new Kind[0]));
    }
}
