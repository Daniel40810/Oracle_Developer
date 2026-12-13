package com.dan.oradev;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Liest ein PDF des eigenen Schreibers so weit, wie die Tests es brauchen:
 * Querverweistabelle prüfen, Seiten zählen, Text der Seiten (WinAnsi)
 * herauslösen, Lesezeichen und Verweise zählen. Kein allgemeiner PDF-Leser.
 */
final class PdfProbe {

    private static final Charset WIN_ANSI = Charset.forName("windows-1252");

    final byte[] bytes;
    final String raw;
    final List<String> pages = new ArrayList<String>();
    String problem;

    PdfProbe(byte[] bytes) {
        this.bytes = bytes;
        this.raw = new String(bytes, StandardCharsets.ISO_8859_1);
        problem = checkXref();
        Matcher m = Pattern.compile("(\\d+) 0 obj\n<< /Filter /FlateDecode /Length (\\d+) >>\nstream\n").matcher(raw);
        while (m.find()) {
            int start = m.end();
            int len = Integer.parseInt(m.group(2));
            pages.add(text(inflate(bytes, start, len)));
        }
    }

    /** {@code null}, wenn Kopf, Querverweise und Ende stimmen; sonst was nicht stimmt. */
    private String checkXref() {
        if (!raw.startsWith("%PDF-1.4\n")) {
            return "Kopf fehlt";
        }
        if (!raw.endsWith("%%EOF\n")) {
            return "Ende fehlt";
        }
        int sx = raw.lastIndexOf("startxref\n");
        if (sx < 0) {
            return "startxref fehlt";
        }
        int xref = Integer.parseInt(raw.substring(sx + 10, raw.indexOf('\n', sx + 10)).trim());
        if (!raw.startsWith("xref\n", xref)) {
            return "startxref zeigt nicht auf die Tabelle";
        }
        String[] lines = raw.substring(xref).split("\n");
        String[] head = lines[1].split(" ");
        int size = Integer.parseInt(head[1]);
        for (int i = 1; i < size; i++) {
            String e = lines[2 + i];
            int off = Integer.parseInt(e.substring(0, 10));
            if (!raw.startsWith(i + " 0 obj\n", off)) {
                return "Objekt " + i + " steht nicht an Stelle " + off;
            }
        }
        if (!raw.contains("/Size " + size + " ")) {
            return "Größe im Trailer falsch";
        }
        return null;
    }

    int pageCount() {
        Matcher m = Pattern.compile("/Type /Page /Parent").matcher(raw);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    boolean landscape() {
        return raw.contains("/MediaBox [0 0 841.89 595.28]");
    }

    int outlineCount() {
        Matcher m = Pattern.compile("/Title <FEFF[0-9A-F]*> /Parent").matcher(raw);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    int linkCount() {
        Matcher m = Pattern.compile("/Subtype /Link").matcher(raw);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    /** Text aller Seiten hintereinander. */
    String allText() {
        StringBuilder sb = new StringBuilder();
        for (String p : pages) {
            sb.append(p).append('\n');
        }
        return sb.toString();
    }

    private static byte[] inflate(byte[] all, int start, int len) {
        Inflater inf = new Inflater();
        try {
            inf.setInput(all, start, len);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!inf.finished()) {
                int k = inf.inflate(buf);
                if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                out.write(buf, 0, k);
            }
            return out.toByteArray();
        } catch (java.util.zip.DataFormatException ex) {
            return new byte[0];
        } finally {
            inf.end();
        }
    }

    /** Text der Zeichenketten vor {@code Tj}, je Aufruf eine Zeile. */
    private static String text(byte[] content) {
        String s = new String(content, StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while ((i = s.indexOf('(', i)) >= 0) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int k = i + 1;
            while (k < s.length() && s.charAt(k) != ')') {
                char ch = s.charAt(k);
                if (ch == '\\' && k + 1 < s.length()) {
                    char nx = s.charAt(k + 1);
                    if (nx >= '0' && nx <= '7') {
                        int v = Integer.parseInt(s.substring(k + 1, k + 4), 8);
                        b.write(v);
                        k += 4;
                        continue;
                    }
                    b.write(nx);
                    k += 2;
                    continue;
                }
                b.write(ch);
                k++;
            }
            if (s.startsWith(" Tj", k + 1)) {
                out.append(new String(b.toByteArray(), WIN_ANSI)).append('\n');
            }
            i = k + 1;
        }
        return out.toString();
    }
}
