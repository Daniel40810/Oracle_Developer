package com.dan.oradev.sql;

import java.util.ArrayList;
import java.util.List;

/**
 * Findet benannte Bindevariablen ({@code :name}) in einer Anweisung und
 * ersetzt sie durch Fragezeichen, damit die Werte der Reihe nach über JDBC
 * gesetzt werden können. Zeichenketten, Bezeichner in Anführungszeichen und
 * Kommentare bleiben unberührt.
 */
public final class Binds {

    /** Ergebnis der Zerlegung. */
    public static final class Parsed {
        private final String sql;
        private final List<String> names;

        Parsed(String sql, List<String> names) {
            this.sql = sql;
            this.names = names;
        }

        /** Die Anweisung mit {@code ?} an Stelle der Bindevariablen. */
        public String getSql() { return sql; }

        /** Die Namen in der Reihenfolge ihres Vorkommens, in Großschrift; mehrfach genannte mehrfach. */
        public List<String> getNames() { return names; }
    }

    private Binds() { }

    public static Parsed parse(String source) {
        String s = source == null ? "" : source;
        int n = s.length();
        StringBuilder out = new StringBuilder(n);
        List<String> names = new ArrayList<String>();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            char next = i + 1 < n ? s.charAt(i + 1) : '\0';
            if (c == '-' && next == '-') {
                int end = s.indexOf('\n', i);
                end = end < 0 ? n : end;
                out.append(s, i, end);
                i = end;
            } else if (c == '/' && next == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.append(s, i, end);
                i = end;
            } else if ((c == 'q' || c == 'Q') && next == '\'' && i + 2 < n && !isName(i > 0 ? s.charAt(i - 1) : ' ')) {
                char open = s.charAt(i + 2);
                char close = open == '[' ? ']' : open == '(' ? ')' : open == '{' ? '}' : open == '<' ? '>' : open;
                int end = s.indexOf(close + "'", i + 3);
                end = end < 0 ? n : end + 2;
                out.append(s, i, end);
                i = end;
            } else if (c == '\'' || c == '"') {
                int j = i + 1;
                while (j < n) {
                    if (s.charAt(j) == c) {
                        if (c == '\'' && j + 1 < n && s.charAt(j + 1) == '\'') {
                            j += 2;
                            continue;
                        }
                        break;
                    }
                    j++;
                }
                int end = Math.min(n, j + 1);
                out.append(s, i, end);
                i = end;
            } else if (c == ':' && (Character.isLetter(next) || next == '_')) {
                int j = i + 1;
                while (j < n && isName(s.charAt(j))) {
                    j++;
                }
                names.add(s.substring(i + 1, j).toUpperCase(java.util.Locale.ROOT));
                out.append('?');
                i = j;
            } else {
                out.append(c);
                i++;
            }
        }
        return new Parsed(out.toString(), names);
    }

    private static boolean isName(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '#';
    }
}
