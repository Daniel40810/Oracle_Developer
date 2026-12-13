package com.dan.oradev.text;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hinweise zu Abfragen mit Oracle Text, die ohne Fehler, aber anders als
 * gemeint laufen. Bisher: der Bindestrich in {@code CONTAINS}, der dort der
 * MINUS-Operator ist ({@code 'Nord-Ostsee-Kanal'} wird zu Nord minus Ostsee
 * minus Kanal und liefert oft gar nichts). Gefunden in Phase 20 an CTX_DEMO.
 */
public final class TextHints {

    /** {@code CONTAINS(spalte, '…'} – die erste Zeichenkette nach dem ersten Argument. */
    private static final Pattern CONTAINS = Pattern.compile("(?is)\\bCONTAINS\\s*\\(\\s*[^,()']+?,\\s*'((?:[^']|'')*)'");

    /** Bindestrich zwischen zwei Buchstaben oder Ziffern. */
    private static final Pattern HYPHEN = Pattern.compile("[\\p{L}\\p{N}]+(?:-[\\p{L}\\p{N}]+)+");

    private TextHints() { }

    /** Ein Hinweis zur Anweisung oder {@code null}. */
    public static String check(String sql) {
        if (sql == null || sql.toUpperCase(Locale.ROOT).indexOf("CONTAINS") < 0) {
            return null;
        }
        Matcher m = CONTAINS.matcher(sql);
        while (m.find()) {
            String query = m.group(1).replace("''", "'");
            String word = hyphenOutsideBraces(query);
            if (word != null) {
                return "Hinweis Oracle Text: In CONTAINS ist „-“ der MINUS-Operator. „" + word + "“ sucht "
                        + word.replace("-", " minus ") + " und liefert oft nichts. Für das Wort mit Bindestrich {"
                        + word + "} schreiben.";
            }
        }
        return null;
    }

    /**
     * Hinweis zu einer Abfragezeichenkette für CONTAINS, wie sie in der
     * Textsuche-Werkbank eingegeben wird (ohne SQL drumherum), oder {@code null}.
     */
    public static String checkQuery(String query) {
        String word = query == null ? null : hyphenOutsideBraces(query);
        return word == null ? null : "In CONTAINS ist „-“ der MINUS-Operator: „" + word + "“ sucht "
                + word.replace("-", " minus ") + ". Für das Wort mit Bindestrich {" + word + "} schreiben.";
    }

    /** Das erste Wort mit Bindestrich außerhalb von {@code {…}}, sonst {@code null}. */
    static String hyphenOutsideBraces(String query) {
        StringBuilder outside = new StringBuilder();
        int depth = 0;
        for (char c : query.toCharArray()) {
            if (c == '{') {
                depth++;
                outside.append(' ');
            } else if (c == '}') {
                depth = Math.max(0, depth - 1);
                outside.append(' ');
            } else {
                outside.append(depth > 0 ? ' ' : c);
            }
        }
        Matcher h = HYPHEN.matcher(outside);
        return h.find() ? h.group() : null;
    }
}
