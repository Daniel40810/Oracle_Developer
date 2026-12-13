package com.dan.oradev.text.bench;

/**
 * Was die Operator-Leiste der Werkbank mit dem Abfragefeld macht: Operatoren
 * an der Schreibmarke einfügen, das Wort an der Schreibmarke (oder die
 * Auswahl) umschließen oder ersetzen. Reine Textfunktionen, damit sie sich
 * ohne Oberfläche prüfen lassen.
 */
public final class QueryOps {

    private QueryOps() { }

    /** Ergebnis einer Bearbeitung: neuer Text und Schreibmarke. */
    public static final class Edit {
        private final String text;
        private final int caret;

        Edit(String text, int caret) {
            this.text = text;
            this.caret = Math.max(0, Math.min(caret, text.length()));
        }

        public String getText() { return text; }
        public int getCaret() { return caret; }

        @Override
        public String toString() {
            return text.substring(0, caret) + "|" + text.substring(caret);
        }
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-';
    }

    /** Anfang und Ende des Worts an der Schreibmarke (Bindestriche gehören dazu) oder der Auswahl. */
    static int[] word(String text, int start, int end) {
        int s = Math.max(0, Math.min(start, end));
        int e = Math.min(text.length(), Math.max(start, end));
        if (s != e) {
            return new int[] {s, e};
        }
        while (s > 0 && wordChar(text.charAt(s - 1))) {
            s--;
        }
        while (e < text.length() && wordChar(text.charAt(e))) {
            e++;
        }
        return new int[] {s, e};
    }

    /** Das Wort an der Schreibmarke oder die Auswahl, ohne Rand. */
    public static String wordAt(String text, int start, int end) {
        int[] w = word(text, start, end);
        return text.substring(w[0], w[1]).trim();
    }

    /** Das letzte Wort vor der Schreibmarke (für Vorschläge): nur Buchstaben und Ziffern. */
    public static String lastWord(String text, int caret) {
        int e = Math.min(Math.max(0, caret), text.length());
        while (e > 0 && !Character.isLetterOrDigit(text.charAt(e - 1))) {
            e--;
        }
        int s = e;
        while (s > 0 && Character.isLetterOrDigit(text.charAt(s - 1))) {
            s--;
        }
        return text.substring(s, e);
    }

    /** Einen Operator wie {@code AND} zwischen Wörtern einfügen; Leerzeichen werden nicht doppelt. */
    public static Edit operator(String text, int start, int end, String op) {
        int s = Math.min(start, end);
        int e = Math.max(start, end);
        String before = text.substring(0, s);
        String after = text.substring(e);
        String ins = (before.isEmpty() || before.endsWith(" ") ? "" : " ") + op + (after.startsWith(" ") ? "" : " ");
        return new Edit(before + ins + after, s + ins.length());
    }

    /** Das Wort (oder die Auswahl) mit {@code before} und {@code after} umschließen; Schreibmarke dahinter. */
    public static Edit wrap(String text, int start, int end, String before, String after) {
        int[] w = word(text, start, end);
        String inner = text.substring(w[0], w[1]);
        if (inner.isEmpty()) {
            String t = text.substring(0, w[0]) + before + after + text.substring(w[1]);
            return new Edit(t, w[0] + before.length());
        }
        String t = text.substring(0, w[0]) + before + inner + after + text.substring(w[1]);
        return new Edit(t, w[0] + before.length() + inner.length() + after.length());
    }

    /** NEAR: zwei oder mehr Wörter der Auswahl in {@code NEAR((a, b), 5)}; ohne Auswahl ein leeres Gerüst. */
    public static Edit near(String text, int start, int end) {
        int s = Math.min(start, end);
        int e = Math.max(start, end);
        String sel = text.substring(s, e).trim();
        if (sel.isEmpty()) {
            String t = text.substring(0, s) + "NEAR((, ), 5)" + text.substring(e);
            return new Edit(t, s + "NEAR((".length());
        }
        String terms = String.join(", ", sel.split("\\s+"));
        String ins = "NEAR((" + terms + "), 5)";
        return new Edit(text.substring(0, s) + ins + text.substring(e), s + ins.length());
    }

    /** {@code WITHIN abschnitt} hinter das Wort; eine Auswahl mit mehreren Wörtern kommt in Klammern. */
    public static Edit within(String text, int start, int end, String section) {
        int[] w = word(text, start, end);
        String inner = text.substring(w[0], w[1]).trim();
        String part = inner.contains(" ") ? "(" + inner + ")" : inner;
        String ins = part + " WITHIN " + section;
        return new Edit(text.substring(0, w[0]) + ins + text.substring(w[1]), w[0] + ins.length());
    }

    /** {@code SYN(wort, thesaurus)} – ebenso BT, NT, RT. */
    public static Edit thesaurus(String text, int start, int end, String function, String thesaurus) {
        return wrap(text, start, end, function + "(", ", " + thesaurus + ")");
    }

    /** Einen fertigen Ausdruck (z. B. {@code SQE(name)}) an der Schreibmarke einfügen. */
    public static Edit insert(String text, int start, int end, String expression) {
        int s = Math.min(start, end);
        int e = Math.max(start, end);
        String before = text.substring(0, s);
        String ins = (before.isEmpty() || before.endsWith(" ") ? "" : " ") + expression;
        return new Edit(before + ins + text.substring(e), s + ins.length());
    }

    /** Das letzte Wort vor der Schreibmarke durch {@code word} ersetzen (Vorschlag übernehmen); ohne Wort anhängen. */
    public static Edit replaceLastWord(String text, int caret, String word) {
        int e = Math.min(Math.max(0, caret), text.length());
        while (e > 0 && !Character.isLetterOrDigit(text.charAt(e - 1))) {
            e--;
        }
        int s = e;
        while (s > 0 && Character.isLetterOrDigit(text.charAt(s - 1))) {
            s--;
        }
        if (s == e) {
            return insert(text, caret, caret, word);
        }
        return new Edit(text.substring(0, s) + word + text.substring(e), s + word.length());
    }

    // ---- Eingrenzungen der Facetten: SDATA-Bedingungen hinten an der Abfrage

    /** Die Abfrage, zerlegt in den Kern und die hinten mit AND angehängten SDATA-Bedingungen. */
    public static final class Narrowed {
        private final String base;
        private final java.util.List<String> conditions;

        Narrowed(String base, java.util.List<String> conditions) {
            this.base = base;
            this.conditions = conditions;
        }

        /** Die Abfrage ohne die angehängten Bedingungen. */
        public String getBase() { return base; }

        /** Die angehängten Bedingungen in ihrer Reihenfolge, je eine {@code SDATA(…)}. */
        public java.util.List<String> getConditions() { return conditions; }
    }

    /**
     * Trennt die SDATA-Bedingungen ab, die hinten mit {@code AND} an der Abfrage
     * hängen. Der Kern bleibt nie leer: Besteht die Abfrage nur aus
     * SDATA-Bedingungen, bleibt die erste der Kern.
     */
    public static Narrowed narrowed(String text) {
        String rest = text == null ? "" : text.trim();
        java.util.LinkedList<String> found = new java.util.LinkedList<String>();
        while (true) {
            int open = lastSdata(rest);
            if (open < 0) {
                break;
            }
            String before = rest.substring(0, open).trim();
            String upper = before.toUpperCase(java.util.Locale.ROOT);
            String core;
            if (upper.endsWith("&")) {
                core = before.substring(0, before.length() - 1).trim();
            } else if (upper.endsWith(" AND") || upper.endsWith(")AND") || upper.endsWith("}AND")) {
                core = before.substring(0, before.length() - 3).trim();
            } else {
                break;
            }
            if (core.isEmpty()) {
                break;
            }
            found.addFirst(normal(rest.substring(open)));
            rest = core;
        }
        return new Narrowed(rest, new java.util.ArrayList<String>(found));
    }

    /** Anfang der SDATA-Bedingung, mit der {@code text} endet, oder -1. */
    private static int lastSdata(String text) {
        if (!text.endsWith(")")) {
            return -1;
        }
        // die öffnende Klammer zur letzten schließenden, Zeichenketten in '…' überspringen
        int depth = 0;
        boolean quoted = false;
        for (int i = text.length() - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
            } else if (!quoted && c == ')') {
                depth++;
            } else if (!quoted && c == '(') {
                depth--;
                if (depth == 0) {
                    int k = i;
                    while (k > 0 && text.charAt(k - 1) == ' ') {
                        k--;
                    }
                    if (k >= 5 && text.substring(k - 5, k).equalsIgnoreCase("SDATA")
                            && (k == 5 || !wordChar(text.charAt(k - 6)))) {
                        return k - 5;
                    }
                    return -1;
                }
            }
        }
        return -1;
    }

    /** Einheitliche Schreibweise einer Bedingung: {@code SDATA(}, einfache Leerzeichen außerhalb von Zeichenketten. */
    private static String normal(String condition) {
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        String c = condition.trim();
        int open = c.indexOf('(');
        sb.append("SDATA(");
        boolean space = false;
        for (int i = open + 1; i < c.length(); i++) {
            char ch = c.charAt(i);
            if (ch == '\'') {
                quoted = !quoted;
            }
            if (!quoted && Character.isWhitespace(ch)) {
                space = true;
                continue;
            }
            if (space && sb.charAt(sb.length() - 1) != '(' && ch != ')') {
                sb.append(' ');
            }
            space = false;
            sb.append(ch);
        }
        return sb.toString();
    }

    /** Die Bedingungen einer Eingrenzung (eine oder zwei SDATA-Bedingungen, mit AND verbunden). */
    static java.util.List<String> parts(String condition) {
        Narrowed n = narrowed(condition);
        java.util.List<String> out = new java.util.ArrayList<String>();
        out.add(normal(n.getBase()));
        out.addAll(n.getConditions());
        return out;
    }

    /** Der Abschnitt einer Bedingung {@code SDATA(abschnitt …)} in Großbuchstaben. */
    static String section(String condition) {
        String c = normal(condition).substring("SDATA(".length());
        int e = 0;
        while (e < c.length() && (Character.isLetterOrDigit(c.charAt(e)) || c.charAt(e) == '_' || c.charAt(e) == '$'
                || c.charAt(e) == '#')) {
            e++;
        }
        return c.substring(0, e).toUpperCase(java.util.Locale.ROOT);
    }

    /** Vergleichsschlüssel: ohne Leerzeichen und in Großbuchstaben, Zeichenketten in '…' unverändert. */
    static String key(String condition) {
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < condition.length(); i++) {
            char ch = condition.charAt(i);
            if (ch == '\'') {
                quoted = !quoted;
            }
            if (quoted || ch == '\'') {
                sb.append(ch);
            } else if (!Character.isWhitespace(ch)) {
                sb.append(Character.toUpperCase(ch));
            }
        }
        return sb.toString();
    }

    private static boolean containsAll(java.util.List<String> have, java.util.List<String> wanted) {
        for (String w : wanted) {
            boolean in = false;
            for (String h : have) {
                in |= key(h).equals(key(w));
            }
            if (!in) {
                return false;
            }
        }
        return true;
    }

    /** {@code true}, wenn die Abfrage mit dieser Eingrenzung endet (Balken hervorheben). */
    public static boolean isNarrowedBy(String text, String condition) {
        return condition != null && containsAll(narrowed(text).getConditions(), parts(condition));
    }

    /**
     * Schaltet eine Eingrenzung um: steht sie schon hinten an der Abfrage, fällt
     * sie weg; sonst ersetzt sie die Eingrenzungen desselben Abschnitts und kommt
     * mit {@code AND} hinzu. Ein Kern mit OR oder ACCUM kommt dabei in Klammern.
     */
    public static String toggleSdata(String text, String condition) {
        Narrowed n = narrowed(text);
        java.util.List<String> want = parts(condition);
        java.util.List<String> keep = new java.util.ArrayList<String>(n.getConditions());
        if (containsAll(keep, want)) {
            java.util.Iterator<String> it = keep.iterator();
            while (it.hasNext()) {
                String k = it.next();
                for (String w : want) {
                    if (key(k).equals(key(w))) {
                        it.remove();
                        break;
                    }
                }
            }
        } else {
            java.util.Set<String> sections = new java.util.HashSet<String>();
            for (String w : want) {
                sections.add(section(w));
            }
            java.util.Iterator<String> it = keep.iterator();
            while (it.hasNext()) {
                if (sections.contains(section(it.next()))) {
                    it.remove();
                }
            }
            keep.addAll(want);
        }
        String base = n.getBase();
        if (keep.isEmpty()) {
            return base;
        }
        StringBuilder sb = new StringBuilder(needsParens(base) ? "(" + base + ")" : base);
        for (String k : keep) {
            sb.append(" AND ").append(k);
        }
        return sb.toString();
    }

    /** {@code true}, wenn ein Operator mit schwächerer Bindung als AND auf oberster Ebene steht. */
    static boolean needsParens(String base) {
        int depth = 0;
        boolean quoted = false;
        String u = base.toUpperCase(java.util.Locale.ROOT);
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
            } else if (quoted) {
                continue;
            } else if (c == '(' || c == '{') {
                depth++;
            } else if (c == ')' || c == '}') {
                depth--;
            } else if (depth == 0) {
                if (c == '|' || c == ',') {
                    return true;
                }
                if ((i == 0 || !wordChar(u.charAt(i - 1)))
                        && (word(u, i, "OR") || word(u, i, "ACCUM"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean word(String u, int at, String w) {
        int e = at + w.length();
        return u.startsWith(w, at) && (e == u.length() || !wordChar(u.charAt(e)));
    }
}
