package com.dan.oradev.report;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;

/**
 * Die fünf Standardschriften des PDF-Schreibers mit ihren Breiten. Sie stecken
 * in jedem PDF-Betrachter, darum bettet der Schreiber nichts ein. Text geht als
 * WinAnsi (Windows-1252) hinaus: Umlaute, ß, „…“, –, € und · gehen, Zeichen
 * außerhalb davon werden ersetzt ({@link #printable(String)}).
 */
public enum PdfFont {

    REGULAR("F1", "Helvetica"),
    BOLD("F2", "Helvetica-Bold"),
    ITALIC("F3", "Helvetica-Oblique"),
    MONO("F4", "Courier"),
    MONO_BOLD("F5", "Courier-Bold");

    private static final Charset WIN_ANSI = Charset.forName("windows-1252");
    /** WinAnsi-Codes 0x80–0x9F: €, „, …, –, —, ‘, ’, “, ”, • und die übrigen. */
    private static final Map<Character, Integer> HIGH = new HashMap<Character, Integer>();

    static {
        for (int b = 0x80; b < 0xA0; b++) {
            String s = new String(new byte[] {(byte) b}, WIN_ANSI);
            char c = s.charAt(0);
            if (c != '\uFFFD' && c >= 0x100) {
                HIGH.put(c, b);
            }
        }
    }

    private final String resource;
    private final String baseFont;

    PdfFont(String resource, String baseFont) {
        this.resource = resource;
        this.baseFont = baseFont;
    }

    /** Name der Schrift in den Ressourcen einer Seite ({@code /F1} …). */
    public String getResource() { return resource; }

    /** PostScript-Name der Standardschrift. */
    public String getBaseFont() { return baseFont; }

    public boolean isMono() {
        return this == MONO || this == MONO_BOLD;
    }

    /** Breite eines Textes in Punkt; der Text sollte schon {@link #printable(String) druckbar} sein. */
    public float width(String text, float size) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        if (isMono()) {
            return text.length() * 600f * size / 1000f;
        }
        short[] w = this == BOLD ? HELVETICA_BOLD : HELVETICA;
        long sum = 0;
        for (int i = 0; i < text.length(); i++) {
            int k = code(text.charAt(i));
            sum += w[k < 0 ? '?' : k];
        }
        return sum * size / 1000f;
    }

    /** Breite eines einzelnen (druckbaren) Zeichens in Punkt. */
    public float charWidth(char c, float size) {
        if (isMono()) {
            return 600f * size / 1000f;
        }
        int k = code(c);
        short[] w = this == BOLD ? HELVETICA_BOLD : HELVETICA;
        return w[k < 0 ? '?' : k] * size / 1000f;
    }

    /**
     * Ersetzt, was WinAnsi nicht kennt: Pfeile und Vergleichszeichen durch ihre
     * ASCII-Form, Tabulatoren durch vier Leerzeichen, Steuerzeichen durch ein
     * Leerzeichen, alles Übrige durch „?“.
     */
    public static String printable(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                sb.append("    ");
            } else if (c == ' ') {
                sb.append(' ');
            } else if (c == '​' || c == '﻿') {
                continue;
            } else if (c < 32 || (c >= 0x7F && c < 0xA0)) {
                sb.append(' ');
            } else if (c >= 32 && c < 0x7F) {
                sb.append(c);
            } else if (Character.isHighSurrogate(c) && i + 1 < text.length()) {
                sb.append('?');
                i++;
            } else {
                String r = replacement(c);
                if (r != null) {
                    sb.append(r);
                } else if (code(c) >= 0) {
                    sb.append(c);
                } else {
                    sb.append('?');
                }
            }
        }
        return sb.toString();
    }

    private static String replacement(char c) {
        switch (c) {
            case '→': return "->";
            case '←': return "<-";
            case '↔': return "<->";
            case '⇒': return "=>";
            case '≥': return ">=";
            case '≤': return "<=";
            case '≠': return "!=";
            case '≈': return "~";
            case '▸': case '▶': case '►': return ">";
            case '▾': case '▼': return "v";
            case '✓': case '✔': return "ok";
            case '✗': case '✘': return "x";
            case '─': case '━': case '═': return "-";
            case '│': case '┃': case '║': return "|";
            case '┌': case '┐': case '└': case '┘': case '├': case '┤':
            case '┬': case '┴': case '┼': return "+";
            case '∅': return "-";
            case '−': return "-";
            case '‑': return "-";
            case ' ': case ' ': case ' ': case ' ': return " ";
            default: return null;
        }
    }

    /** WinAnsi-Code eines Zeichens oder -1, wenn WinAnsi es nicht kennt. */
    static int code(char c) {
        if (c < 0x80 || (c >= 0xA0 && c <= 0xFF)) {
            return c;
        }
        Integer k = HIGH.get(c);
        return k == null ? -1 : k;
    }

    /** Text als WinAnsi-Bytes; nicht druckbare Zeichen vorher ersetzt. */
    public static byte[] encode(String text) {
        String p = printable(text);
        byte[] out = new byte[p.length()];
        for (int i = 0; i < p.length(); i++) {
            int k = code(p.charAt(i));
            out[i] = (byte) (k < 0 ? '?' : k);
        }
        return out;
    }

    /** Breiten von Helvetica je WinAnsi-Code (1/1000 em). */
    private static final short[] HELVETICA = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
        1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
        333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
        556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584, 761,
        556, 0, 222, 556, 333, 1000, 556, 556, 333, 1000, 667, 333, 1000, 0, 611, 0,
        0, 222, 222, 333, 333, 350, 556, 1000, 333, 1000, 500, 333, 944, 0, 500, 667,
        278, 333, 556, 556, 556, 556, 260, 556, 333, 737, 370, 556, 584, 333, 737, 333,
        400, 584, 333, 333, 333, 556, 537, 278, 333, 333, 365, 556, 834, 834, 834, 611,
        667, 667, 667, 667, 667, 667, 1000, 722, 667, 667, 667, 667, 278, 278, 278, 278,
        722, 722, 778, 778, 778, 778, 778, 584, 778, 722, 722, 722, 722, 667, 667, 611,
        556, 556, 556, 556, 556, 556, 889, 500, 556, 556, 556, 556, 278, 278, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 584, 611, 556, 556, 556, 556, 500, 556, 500,
    };

    /** Breiten von Helvetica-Bold je WinAnsi-Code (1/1000 em). */
    private static final short[] HELVETICA_BOLD = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
        975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
        333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
        611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584, 761,
        556, 0, 278, 556, 500, 1000, 556, 556, 333, 1000, 667, 333, 1000, 0, 611, 0,
        0, 278, 278, 500, 500, 350, 556, 1000, 333, 1000, 556, 333, 944, 0, 500, 667,
        278, 333, 556, 556, 556, 556, 280, 556, 333, 737, 370, 556, 584, 333, 737, 333,
        400, 584, 333, 333, 333, 611, 556, 278, 333, 333, 365, 556, 834, 834, 834, 611,
        722, 722, 722, 722, 722, 722, 1000, 722, 667, 667, 667, 667, 278, 278, 278, 278,
        722, 722, 778, 778, 778, 778, 778, 584, 778, 722, 722, 722, 722, 667, 667, 611,
        556, 556, 556, 556, 556, 556, 889, 556, 556, 556, 556, 556, 278, 278, 278, 278,
        611, 611, 611, 611, 611, 611, 611, 584, 611, 611, 611, 611, 611, 556, 611, 556,
    };
}
