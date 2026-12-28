package com.dan.oradev.info;

import com.dan.oradev.report.ReportBuilder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Schreibt die Claude-Info als Markdown (UTF-8, ohne BOM): Überschriften,
 * Listen, Tabellen im GitHub-Stil, Code in Zäunen. Nichts wird gekürzt oder
 * ersetzt; nur „|“ und Zeilenumbrüche in Tabellenzellen werden maskiert.
 */
public final class InfoMarkdown {

    /** Zeichen je Token für die Schätzung (gemischt Deutsch, SQL, Bezeichner). */
    public static final double CHARS_PER_TOKEN = 3.5;

    private InfoMarkdown() { }

    /** Der Text der Datei. */
    public static String render(InfoDoc doc) {
        StringBuilder sb = new StringBuilder(64 * 1024);
        sb.append("# ").append(doc.getTitle()).append("\n\n");
        sb.append("*").append(doc.getSubtitle()).append(" · erstellt ")
                .append(ReportBuilder.timestamp(doc.getCreatedAt())).append(" mit Oracle_Developer*\n\n");
        return sb.append(render(doc.getNodes())).toString();
    }

    /** Einzelne Bausteine, ohne Titel und Datum. */
    public static String render(List<InfoDoc.Node> nodes) {
        StringBuilder sb = new StringBuilder(64 * 1024);
        for (InfoDoc.Node n : nodes) {
            if (n instanceof InfoDoc.Heading) {
                InfoDoc.Heading h = (InfoDoc.Heading) n;
                sb.append(repeat('#', h.getLevel() + 1)).append(' ').append(oneLine(h.getText())).append("\n\n");
            } else if (n instanceof InfoDoc.Para) {
                InfoDoc.Para p = (InfoDoc.Para) n;
                String t = p.getText().trim();
                if (p.getTone() == InfoDoc.Tone.MUTED) {
                    sb.append("> ").append(t.replace("\n", "\n> ")).append("\n\n");
                } else {
                    sb.append(t).append("\n\n");
                }
            } else if (n instanceof InfoDoc.Facts) {
                for (String[] f : ((InfoDoc.Facts) n).getPairs()) {
                    sb.append("- **").append(f[0]).append(":** ").append(oneLine(f[1])).append('\n');
                }
                sb.append('\n');
            } else if (n instanceof InfoDoc.Bullets) {
                InfoDoc.Bullets b = (InfoDoc.Bullets) n;
                for (int i = 0; i < b.getItems().size(); i++) {
                    sb.append("- ").append(mark(b.getTone(i))).append(oneLine(b.getItems().get(i))).append('\n');
                }
                sb.append('\n');
            } else if (n instanceof InfoDoc.Table) {
                table(sb, (InfoDoc.Table) n);
            } else if (n instanceof InfoDoc.Code) {
                InfoDoc.Code c = (InfoDoc.Code) n;
                String fence = fence(c.getText());
                sb.append(fence).append(c.getLanguage() == null ? "" : c.getLanguage()).append('\n')
                        .append(c.getText().replace("\r\n", "\n").replace('\r', '\n'));
                if (!c.getText().endsWith("\n")) {
                    sb.append('\n');
                }
                sb.append(fence).append("\n\n");
            }
        }
        return sb.toString();
    }

    /** Schreibt die Datei über eine Zwischendatei; liefert die Zahl der Bytes. */
    public static long write(InfoDoc doc, File file) throws IOException {
        byte[] bytes = render(doc).getBytes(StandardCharsets.UTF_8);
        File tmp = new File(file.getAbsoluteFile().getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
        }
        if (file.exists() && !file.delete()) {
            tmp.delete();
            throw new IOException("Die Datei ist noch geöffnet oder schreibgeschützt: " + file.getName());
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
            throw new IOException("Datei nicht schreibbar: " + file);
        }
        return bytes.length;
    }

    /** Geschätzte Tokens eines Textes. */
    public static long tokens(String text) {
        return Math.round(text.length() / CHARS_PER_TOKEN / 100.0) * 100;
    }

    private static void table(StringBuilder sb, InfoDoc.Table t) {
        int n = t.getHead().size();
        sb.append('|');
        for (String h : t.getHead()) {
            sb.append(' ').append(cell(h)).append(" |");
        }
        sb.append("\n|");
        for (int i = 0; i < n; i++) {
            sb.append(t.isNumeric(i) ? "---:|" : "---|");
        }
        sb.append('\n');
        for (int r = 0; r < t.getRows().size(); r++) {
            sb.append('|');
            for (int c = 0; c < n; c++) {
                sb.append(' ').append(cell(t.cell(r, c))).append(" |");
            }
            sb.append('\n');
        }
        sb.append('\n');
    }

    /** Zelle: „|“ maskiert, Zeilenumbrüche als {@code <br>}. */
    static String cell(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace("\r\n", "\n").replace('\r', '\n').trim();
        // Backslashes bleiben, wie sie sind (Windows-Pfade sollen roh lesbar bleiben)
        return t.replace("|", "\\|").replace("\n", "<br>");
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').trim();
    }

    private static String mark(InfoDoc.Tone t) {
        switch (t) {
            case WARN: return "⚠ ";
            case ERROR: return "✗ ";
            case OK: return "✓ ";
            default: return "";
        }
    }

    /** Zaun aus Backticks, länger als jede Folge von Backticks im Text. */
    static String fence(String text) {
        int longest = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '`') {
                run++;
                longest = Math.max(longest, run);
            } else {
                run = 0;
            }
        }
        return repeat('`', Math.max(3, longest + 1));
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
