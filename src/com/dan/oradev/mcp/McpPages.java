package com.dan.oradev.mcp;

import java.util.ArrayList;
import java.util.List;

/**
 * Teilt lange Antworten. Geteilt wird vor einer Überschrift; passt ein Abschnitt allein nicht, dann zwischen zwei Zeilen, und der neue Teil
 * wiederholt den Kopf der Tabelle oder öffnet den Code-Zaun neu. Gekürzt wird nichts.
 */
final class McpPages {

    /** So lang wird ein Teil höchstens, in Zeichen. */
    static final int MAX = 60000;

    private McpPages() { }

    /** Die Teile eines Markdown-Textes; mindestens einer. Eine einzelne Zeile bleibt ganz, auch wenn sie länger ist. */
    static List<String> split(String text, int max) {
        List<String> out = new ArrayList<String>();
        if (text.length() <= max) {
            out.add(text);
            return out;
        }
        StringBuilder page = new StringBuilder();
        for (String section : sections(text)) {
            if (page.length() > 0 && page.length() + section.length() > max) {
                out.add(page.toString().trim());
                page.setLength(0);
            }
            if (section.length() <= max) {
                page.append(section);
                continue;
            }
            List<String> parts = lines(section, max);
            for (int i = 0; i < parts.size() - 1; i++) {
                out.add(parts.get(i).trim());
            }
            page.append(parts.get(parts.size() - 1));
        }
        if (page.toString().trim().length() > 0) {
            out.add(page.toString().trim());
        }
        return out;
    }

    /** Zerlegt vor jeder Überschrift; ein # im Code zählt nicht. */
    private static List<String> sections(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        String fence = null;
        for (String line : text.split("(?<=\n)")) {
            if (fence == null && line.matches("(?s)#{1,6} .*") && sb.length() > 0) {
                out.add(sb.toString());
                sb.setLength(0);
            }
            fence = fence(fence, line);
            sb.append(line);
        }
        out.add(sb.toString());
        return out;
    }

    private static List<String> lines(String section, int max) {
        List<String> out = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        String fence = null;
        String opening = "";
        String head = "";
        String previous = "";
        boolean fresh = true;
        for (String line : section.split("(?<=\n)")) {
            if (!fresh && sb.length() + line.length() > max) {
                boolean closing = fence != null && line.trim().equals(fence);
                if (!closing) {
                    if (fence != null) {
                        sb.append(fence).append('\n');
                    }
                    out.add(sb.toString());
                    sb.setLength(0);
                    sb.append(fence != null ? opening : line.startsWith("|") ? head : "");
                }
            }
            if (fence == null && line.startsWith("|---") || fence == null && line.startsWith("|:--")) {
                head = previous + line;
            } else if (!line.startsWith("|")) {
                head = "";
            }
            String now = fence(fence, line);
            if (fence == null && now != null) {
                opening = line;
            }
            fence = now;
            sb.append(line);
            previous = line;
            fresh = false;
        }
        out.add(sb.toString());
        return out;
    }

    /** Der offene Zaun nach dieser Zeile, {@code null} außerhalb. */
    private static String fence(String open, String line) {
        String t = line.trim();
        int n = 0;
        while (n < t.length() && t.charAt(n) == '`') {
            n++;
        }
        if (open == null) {
            return n >= 3 && line.startsWith("`") ? t.substring(0, n) : null;
        }
        return t.equals(open) ? null : open;
    }

    /** Ein Teil mit dem Hinweis auf den nächsten. */
    static String page(String text, int number) throws McpTool.Problem {
        List<String> l = split(text, MAX);
        if (number > l.size()) {
            throw new McpTool.Problem("Teil " + number + " gibt es nicht; die Antwort hat " + (l.size() == 1 ? "nur einen Teil." : l.size() + " Teile."));
        }
        if (l.size() == 1) {
            return l.get(0);
        }
        return "Teil " + number + " von " + l.size() + (number < l.size() ? "; weiter mit „teil“: " + (number + 1) : "") + ".\n\n" + l.get(number - 1);
    }

    static McpTool.Param param() {
        return McpTool.Param.number("teil", "Welcher Teil einer langen Antwort, ab 1");
    }
}
