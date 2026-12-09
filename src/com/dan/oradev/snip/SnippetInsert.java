package com.dan.oradev.snip;

import com.dan.oradev.editor.SqlEditor;

/**
 * Fügt einen Baustein an der Schreibmarke ein, so wie die ISE es tut:
 * mehrzeilige Gerüste übernehmen die Einrückung der Zeile, und die
 * Schreibmarke steht danach an der ersten leeren Stelle des Gerüsts.
 */
public final class SnippetInsert {

    private SnippetInsert() { }

    /** Der Text, wie er bei dieser Einrückung eingefügt wird. */
    static String indented(String text, String indent) {
        // Here-Strings enden nur, wenn ihr Schlusszeichen ganz vorn steht: nicht einrücken
        if (indent.isEmpty() || !text.contains("\n") || text.contains("@\"") || text.contains("@'")) {
            return text;
        }
        boolean endsWithBreak = text.endsWith("\n");
        String body = endsWithBreak ? text.substring(0, text.length() - 1) : text;
        StringBuilder sb = new StringBuilder();
        String[] lines = body.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sb.append('\n');
                if (!lines[i].isEmpty()) {
                    sb.append(indent);
                }
            }
            sb.append(lines[i]);
        }
        return endsWithBreak ? sb.append('\n').toString() : sb.toString();
    }

    /** Stelle im eingefügten Text, an der weitergeschrieben wird: Ende der ersten Zeile, die nur aus Einrückung besteht; sonst -1. */
    static int placeholder(String inserted) {
        int from = 0;
        while (from < inserted.length()) {
            int nl = inserted.indexOf('\n', from);
            int end = nl < 0 ? inserted.length() : nl;
            String line = inserted.substring(from, end);
            if (!line.isEmpty() && line.trim().isEmpty() && from > 0) {
                return end;
            }
            if (nl < 0) {
                break;
            }
            from = nl + 1;
        }
        return -1;
    }

    /** Fügt den Baustein in den Editor ein; eine Auswahl wird ersetzt. */
    public static void into(SqlEditor editor, Snippet snippet) {
        String all = editor.getText();
        int start = Math.min(editor.getSelectionStart(), all.length());
        int lineStart = all.lastIndexOf('\n', start - 1) + 1;
        String before = all.substring(lineStart, start);
        int ws = 0;
        while (ws < before.length() && (before.charAt(ws) == ' ' || before.charAt(ws) == '\t')) {
            ws++;
        }
        String text = snippet.isInline() ? snippet.getText() : indented(snippet.getText(), before.substring(0, ws));
        editor.insert(text);
        int at = snippet.isInline() ? -1 : placeholder(text);
        if (at >= 0) {
            editor.setCaretPosition(start + at);
        }
    }
}
