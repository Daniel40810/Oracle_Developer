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
}
