package com.dan.oradev.mcp;

import com.dan.oradev.info.InfoSource;

import java.util.List;

/** Baut die Antworten der Werkzeuge als Markdown: Überschriften, Tabellen ohne leere Spalten, Code in Zäunen. */
final class McpText {

    /** Längere Werte in Tabellen werden gekürzt; der volle Text steht im Quelltext oder in der DDL. */
    static final int CELL_MAX = 400;

    private final StringBuilder sb = new StringBuilder();

    McpText head(int level, String text) {
        gap();
        for (int i = 0; i < level; i++) {
            sb.append('#');
        }
        sb.append(' ').append(line(text)).append("\n\n");
        return this;
    }

    McpText para(String text) {
        gap();
        sb.append(text).append('\n');
        return this;
    }

    private void gap() {
        int n = sb.length();
        if (n > 0 && !(n > 1 && sb.charAt(n - 1) == '\n' && sb.charAt(n - 2) == '\n')) {
            sb.append('\n');
        }
    }

    /** Eine Tabelle mit den Spaltennamen der Abfrage. */
    McpText table(InfoSource.Rows rows) {
        return table(rows.getColumns(), rows.getRows());
    }

    /** Spalten, die überall leer sind, fallen weg. */
    McpText table(List<String> heads, List<String[]> rows) {
        gap();
        StringBuilder top = new StringBuilder("|");
        StringBuilder rule = new StringBuilder("|");
        boolean[] keep = new boolean[heads.size()];
        for (int c = 0; c < keep.length; c++) {
            for (String[] r : rows) {
                keep[c] |= c < r.length && r[c] != null && !r[c].trim().isEmpty();
            }
            if (keep[c]) {
                top.append(' ').append(cell(heads.get(c))).append(" |");
                rule.append("---|");
            }
        }
        sb.append(top).append('\n').append(rule).append('\n');
        for (String[] r : rows) {
            sb.append('|');
            for (int c = 0; c < keep.length; c++) {
                if (keep[c]) {
                    sb.append(' ').append(cell(c < r.length ? r[c] : null)).append(" |");
                }
            }
            sb.append('\n');
        }
        return this;
    }

    /** Code in einem Zaun, der länger ist als jede Folge von Backticks darin. */
    McpText code(String text) {
        return code(text, "sql");
    }

    McpText code(String text, String language) {
        gap();
        int run = 0;
        int longest = 2;
        for (int i = 0; i < text.length(); i++) {
            run = text.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        StringBuilder fence = new StringBuilder();
        for (int i = 0; i <= longest; i++) {
            fence.append('`');
        }
        sb.append(fence).append(language).append('\n').append(text);
        if (!text.endsWith("\n")) {
            sb.append('\n');
        }
        sb.append(fence).append('\n');
        return this;
    }

    private static String cell(String s) {
        if (s == null) {
            return "";
        }
        String t = line(s).replace("|", "\\|");
        return t.length() <= CELL_MAX ? t : t.substring(0, CELL_MAX) + " …";
    }

    private static String line(String s) {
        return s.trim().replaceAll("\\s*[\\r\\n]+\\s*", " ");
    }

    int length() {
        return sb.length();
    }

    @Override
    public String toString() {
        return sb.toString().trim();
    }
}
