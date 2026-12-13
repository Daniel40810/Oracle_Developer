package com.dan.oradev.info;

import com.dan.oradev.report.PdfDoc;
import com.dan.oradev.report.PdfFont;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.report.SqlStyle;

import java.awt.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Setzt die Claude-Info als PDF (A4 hoch) im Druck-Layout der Berichte – aber
 * verlustfrei: Zellen werden ganz umbrochen statt gekürzt, Tabellen nicht in
 * Spaltengruppen geteilt (die Spalten teilen sich die Breite), lange Zeilen
 * und Codeblöcke laufen über Seiten weiter. Zeichen außerhalb von WinAnsi
 * ersetzt der PDF-Schreiber; maßgeblich bleibt die Markdown-Datei.
 */
public final class InfoPdf {

    static final float MARGIN = 42.5f;
    static final float TOP = 58f;
    static final float FOOT = 56f;
    static final float BODY = 8.8f;
    static final float BODY_LEAD = 11.4f;
    static final float CELL = 7.5f;
    static final float CELL_LEAD = 9.3f;
    static final float HEAD = 7.2f;
    static final float PAD_X = 4.2f;
    static final float PAD_Y = 3.1f;
    static final float CODE = 7.3f;
    static final float CODE_LEAD = 9.2f;

    /** Was beim Schreiben herauskam. */
    public static final class Result {
        private final int pages;
        private final long bytes;

        Result(int pages, long bytes) {
            this.pages = pages;
            this.bytes = bytes;
        }

        public int getPages() { return pages; }
        public long getBytes() { return bytes; }
    }

    private final InfoDoc info;
    private final PrintColors c;
    private final PdfDoc doc = new PdfDoc();
    private final float pw = PdfDoc.A4_SHORT;
    private final float ph = PdfDoc.A4_LONG;
    private final float left = MARGIN;
    private final float right = PdfDoc.A4_SHORT - MARGIN;
    private final float width = right - left;
    private PdfDoc.Page page;
    private float y;
    private PdfDoc.Outline h1;
    private PdfDoc.Outline h2;

    private InfoPdf(InfoDoc info, PrintColors colors) {
        this.info = info;
        this.c = colors;
    }

    /** Setzt die Info (noch nicht geschrieben). */
    public static PdfDoc layout(InfoDoc info, PrintColors colors) {
        InfoPdf p = new InfoPdf(info, colors);
        p.build();
        return p.doc;
    }

    /** Setzt die Info und schreibt sie über eine Zwischendatei. */
    public static Result write(InfoDoc info, PrintColors colors, File file) throws IOException {
        PdfDoc d = layout(info, colors);
        byte[] bytes = d.toBytes();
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
        return new Result(d.getPages().size(), bytes.length);
    }

    // ------------------------------------------------------------------ Aufbau

    private void build() {
        doc.setInfo(info.getTitle(), info.getSubtitle(), "Oracle_Developer", new Date(info.getCreatedAt()));
        newPage();
        band();
        for (InfoDoc.Node n : info.getNodes()) {
            if (n instanceof InfoDoc.Heading) {
                heading((InfoDoc.Heading) n);
            } else if (n instanceof InfoDoc.Para) {
                para((InfoDoc.Para) n);
            } else if (n instanceof InfoDoc.Facts) {
                facts((InfoDoc.Facts) n);
            } else if (n instanceof InfoDoc.Bullets) {
                bullets((InfoDoc.Bullets) n);
            } else if (n instanceof InfoDoc.Table) {
                table((InfoDoc.Table) n);
            } else if (n instanceof InfoDoc.Code) {
                code((InfoDoc.Code) n);
            }
        }
        footers();
    }

    private void newPage() {
        page = doc.addPage(pw, ph);
        y = TOP;
        if (page.getNumber() > 1) {
            String l = PdfFont.printable(info.getTitle());
            page.text(PdfFont.BOLD, 7.5f, left, 30f, l, c.accentText);
            String r = PdfFont.printable(info.getSubtitle());
            float rw = PdfFont.REGULAR.width(r, 7.2f);
            if (rw < width - PdfFont.BOLD.width(l, 7.5f) - 20f) {
                page.textRight(PdfFont.REGULAR, 7.2f, right, 30f, r, c.muted);
            }
            page.line(left, 36f, right, 36f, 0.5f, c.hairline);
        }
    }

    private float limit() {
        return ph - FOOT;
    }

    /** Sorgt für Platz; {@code true}, wenn dafür eine neue Seite begonnen wurde. */
    private boolean ensure(float h) {
        if (y + h > limit() && y > TOP + 0.5f) {
            newPage();
            return true;
        }
        return false;
    }

    private void band() {
        float top = 34f;
        float h = 70f;
        page.fillRect(left, top, width, h, c.accent);
        page.fillRect(left, top + h, width, 2.4f, PrintColors.GOLD);
        page.text(PdfFont.BOLD, 19f, left + 16f, top + 33f, PdfFont.printable(info.getTitle()), c.white);
        page.text(PdfFont.REGULAR, 9f, left + 16f, top + 52f, PdfFont.printable(info.getSubtitle()
                + " · aus Oracle_Developer"), c.bandSub);
        String date = ReportBuilder.timestamp(info.getCreatedAt());
        page.textRight(PdfFont.REGULAR, 8f, right - 16f, top + 20f, date.substring(0, Math.min(10, date.length())),
                c.bandSub);
        float wx = right - 16f - 46f;
        float wy = top + 46f;
        for (int k = 0; k < 3; k++) {
            float yy = wy + k * 5.5f;
            for (int s = 0; s < 4; s++) {
                float x0 = wx + s * 11.5f;
                Color col = k == 0 ? PrintColors.GOLD : c.bandSub;
                page.line(x0, yy, x0 + 5.75f, yy - 2.2f, 1.1f, col);
                page.line(x0 + 5.75f, yy - 2.2f, x0 + 11.5f, yy, 1.1f, col);
            }
        }
        y = top + h + 2.4f + 16f;
    }

    // ------------------------------------------------------------------ Bausteine

    private void heading(InfoDoc.Heading h) {
        String text = PdfFont.printable(h.getText());
        if (h.getLevel() == 1) {
            ensure(110f);
            if (y > TOP + 1f) {
                y += 8f;
            }
            PdfDoc.Target t = new PdfDoc.Target(page, y - 4f);
            h1 = doc.addOutline(h.getText(), t);
            h2 = null;
            page.fillRect(left, y, 3f, 16f, PrintColors.GOLD);
            for (String line : wrap(text, PdfFont.BOLD, 12.5f, width - 10f)) {
                page.text(PdfFont.BOLD, 12.5f, left + 10f, y + 12.5f, line, c.accentText);
                y += 16f;
            }
            y += 4f;
            page.line(left, y, right, y, 0.8f, c.accentSoft);
            y += 12f;
        } else if (h.getLevel() == 2) {
            ensure(70f);
            y += 4f;
            PdfDoc.Target t = new PdfDoc.Target(page, y - 3f);
            h2 = h1 == null ? doc.addOutline(h.getText(), t) : h1.add(h.getText(), t);
            for (String line : wrap(text, PdfFont.BOLD, 10.5f, width)) {
                page.text(PdfFont.BOLD, 10.5f, left, y + 10f, line, c.accentText);
                y += 13.5f;
            }
            y += 3f;
        } else {
            ensure(52f);
            y += 2f;
            PdfDoc.Target t = new PdfDoc.Target(page, y - 3f);
            if (h2 != null) {
                h2.add(h.getText(), t);
            } else if (h1 != null) {
                h1.add(h.getText(), t);
            }
            page.fillRect(left, y + 2.5f, 2f, 8f, c.accentSoft);
            for (String line : wrap(text, PdfFont.BOLD, 9.2f, width - 8f)) {
                page.text(PdfFont.BOLD, 9.2f, left + 7f, y + 9f, line, c.text);
                y += 12f;
            }
            y += 2.5f;
        }
    }

    private void para(InfoDoc.Para p) {
        PdfFont f = p.getTone() == InfoDoc.Tone.MUTED ? PdfFont.ITALIC : PdfFont.REGULAR;
        Color col = toneColor(p.getTone(), c.text);
        float x = left;
        float w = width;
        if (p.getTone() == InfoDoc.Tone.MUTED) {
            x += 8f;
            w -= 8f;
        }
        List<String> lines = wrap(p.getText(), f, BODY, w);
        ensure(Math.min(lines.size(), 2) * BODY_LEAD);
        for (String line : lines) {
            ensure(BODY_LEAD);
            if (p.getTone() == InfoDoc.Tone.MUTED) {
                page.fillRect(left, y + 1f, 1.6f, BODY_LEAD, c.hairline);
            }
            page.text(f, BODY, x, y + 8.8f, line, col);
            y += BODY_LEAD;
        }
        y += 5f;
    }

    private void facts(InfoDoc.Facts f) {
        float kw = 118f;
        for (String[] pair : f.getPairs()) {
            List<String> lines = wrap(pair[1], PdfFont.REGULAR, BODY, width - kw - 6f);
            ensure(Math.min(lines.size(), 3) * BODY_LEAD + 2f);
            page.text(PdfFont.BOLD, 7.6f, left, y + 8.6f, PdfFont.printable(pair[0]), c.muted);
            for (String line : lines) {
                if (ensure(BODY_LEAD)) {
                    page.text(PdfFont.BOLD, 7.6f, left, y + 8.6f, PdfFont.printable(pair[0]) + " (Forts.)", c.muted);
                }
                page.text(PdfFont.REGULAR, BODY, left + kw, y + 8.8f, line, c.text);
                y += BODY_LEAD;
            }
            y += 2.5f;
        }
        y += 5f;
    }

    private void bullets(InfoDoc.Bullets b) {
        for (int i = 0; i < b.getItems().size(); i++) {
            InfoDoc.Tone tone = b.getTone(i);
            List<String> lines = wrap(b.getItems().get(i), PdfFont.REGULAR, BODY, width - 14f);
            ensure(Math.min(lines.size(), 2) * BODY_LEAD);
            Color dot = tone == InfoDoc.Tone.PLAIN ? c.accent : toneColor(tone, c.accent);
            page.fillRoundRect(left + 2f, y + 4.2f, 4.2f, 4.2f, 2.1f, dot);
            for (String line : lines) {
                ensure(BODY_LEAD);
                page.text(PdfFont.REGULAR, BODY, left + 14f, y + 8.8f, line, toneColor(tone, c.text));
                y += BODY_LEAD;
            }
            y += 2.5f;
        }
        y += 4f;
    }

    // ------------------------------------------------------------------ Tabellen

    private void table(InfoDoc.Table t) {
        int n = t.getHead().size();
        if (n == 0) {
            return;
        }
        float[] w = widths(t, width);
        List<List<String>> head = new ArrayList<List<String>>();
        int headLines = 1;
        for (int i = 0; i < n; i++) {
            List<String> l = wrap(t.getHead().get(i), PdfFont.BOLD, HEAD, w[i] - 2 * PAD_X);
            head.add(l);
            headLines = Math.max(headLines, l.size());
        }
        float headH = headLines * CELL_LEAD + 2 * PAD_Y;
        // Kopf nicht allein unten auf der Seite
        ensure(headH + CELL_LEAD + 2 * PAD_Y);
        header(head, w, headH);
        for (int r = 0; r < t.getRows().size(); r++) {
            List<List<String>> cells = new ArrayList<List<String>>();
            int lines = 1;
            for (int i = 0; i < n; i++) {
                List<String> l = wrap(t.cell(r, i), PdfFont.REGULAR, CELL, w[i] - 2 * PAD_X);
                cells.add(l);
                lines = Math.max(lines, l.size());
            }
            int from = 0;
            boolean zebra = r % 2 == 1;
            while (from < lines) {
                float room = limit() - y - 2 * PAD_Y;
                int fit = (int) Math.floor(room / CELL_LEAD);
                int rest = lines - from;
                boolean wholeFitsOnNewPage = rest * CELL_LEAD + 2 * PAD_Y <= limit() - TOP - headH;
                if (fit < rest && (fit < 1 || (from == 0 && wholeFitsOnNewPage))) {
                    newPage();
                    header(head, w, headH);
                    continue;
                }
                int count = Math.min(fit, rest);
                drawRow(t, cells, w, from, count, zebra);
                from += count;
                if (from < lines) {
                    newPage();
                    header(head, w, headH);
                }
            }
        }
        y += 8f;
    }

    private void header(List<List<String>> head, float[] w, float headH) {
        page.fillRect(left, y, sum(w), headH, c.accentTint);
        page.line(left, y + headH, left + sum(w), y + headH, 0.8f, c.accentSoft);
        float x = left;
        for (int i = 0; i < w.length; i++) {
            float by = y + PAD_Y + 7.2f;
            for (String l : head.get(i)) {
                page.text(PdfFont.BOLD, HEAD, x + PAD_X, by, l, c.accentText);
                by += CELL_LEAD;
            }
            x += w[i];
        }
        y += headH;
    }

    private void drawRow(InfoDoc.Table t, List<List<String>> cells, float[] w, int from, int count, boolean zebra) {
        float h = count * CELL_LEAD + 2 * PAD_Y;
        if (zebra) {
            page.fillRect(left, y, sum(w), h, c.zebra);
        }
        float x = left;
        for (int i = 0; i < w.length; i++) {
            List<String> l = cells.get(i);
            float by = y + PAD_Y + 7.3f;
            for (int k = from; k < Math.min(l.size(), from + count); k++) {
                if (t.isNumeric(i)) {
                    page.textRight(PdfFont.REGULAR, CELL, x + w[i] - PAD_X, by, l.get(k), c.text);
                } else {
                    page.text(PdfFont.REGULAR, CELL, x + PAD_X, by, l.get(k), c.text);
                }
                by += CELL_LEAD;
            }
            x += w[i];
        }
        page.line(left, y + h, left + sum(w), y + h, 0.4f, c.hairline);
        y += h;
    }

    /**
     * Spaltenbreiten: natürliche Breite (längste Zeile), Mindestbreite (längstes
     * Wort, höchstens 130 pt). Passt alles, wird die breiteste Spalte bis zur
     * vollen Breite gestreckt; sonst werden die breiten Spalten auf eine
     * gemeinsame Obergrenze gekappt (die schmalen bleiben ganz).
     */
    static float[] widths(InfoDoc.Table t, float width) {
        int n = t.getHead().size();
        float[] nat = new float[n];
        float[] min = new float[n];
        for (int i = 0; i < n; i++) {
            nat[i] = measure(t.getHead().get(i), PdfFont.BOLD, HEAD, false);
            min[i] = Math.min(measure(t.getHead().get(i), PdfFont.BOLD, HEAD, true), 90f);
        }
        for (int r = 0; r < t.getRows().size(); r++) {
            for (int i = 0; i < n; i++) {
                String s = t.cell(r, i);
                if (s == null) {
                    continue;
                }
                nat[i] = Math.max(nat[i], measure(s, PdfFont.REGULAR, CELL, false));
                min[i] = Math.max(min[i], Math.min(measure(s, PdfFont.REGULAR, CELL, true), 130f));
            }
        }
        float sumNat = 0;
        for (int i = 0; i < n; i++) {
            nat[i] += 2 * PAD_X + 1f;
            min[i] = Math.max(Math.min(min[i] + 2 * PAD_X + 1f, nat[i]), 24f);
            sumNat += nat[i];
        }
        float[] w = new float[n];
        if (sumNat <= width) {
            // die letzte Textspalte bekommt den Rest, damit die Tabelle die volle Breite hat
            System.arraycopy(nat, 0, w, 0, n);
            int last = n - 1;
            for (int i = n - 1; i >= 0; i--) {
                if (!t.isNumeric(i)) {
                    last = i;
                    break;
                }
            }
            w[last] += width - sumNat;
            return w;
        }
        float sumMin = 0;
        for (float m : min) {
            sumMin += m;
        }
        if (sumMin >= width) {
            for (int i = 0; i < n; i++) {
                w[i] = min[i] * width / sumMin;
            }
            return w;
        }
        // Obergrenze suchen: Summe von max(min, min(nat, cap)) == width
        float lo = 0;
        float hi = width;
        for (int k = 0; k < 40; k++) {
            float cap = (lo + hi) / 2;
            float s = 0;
            for (int i = 0; i < n; i++) {
                s += Math.max(min[i], Math.min(nat[i], cap));
            }
            if (s > width) {
                hi = cap;
            } else {
                lo = cap;
            }
        }
        float s = 0;
        for (int i = 0; i < n; i++) {
            w[i] = Math.max(min[i], Math.min(nat[i], lo));
            s += w[i];
        }
        // Rest (Rundung) der breitesten Spalte geben
        int widest = 0;
        for (int i = 1; i < n; i++) {
            if (w[i] > w[widest]) {
                widest = i;
            }
        }
        w[widest] += width - s;
        return w;
    }

    /** Breite der längsten Zeile bzw. (words) des längsten Wortes. */
    static float measure(String text, PdfFont f, float size, boolean words) {
        float max = 0;
        for (String line : text.split("\r\n|\r|\n", -1)) {
            String p = PdfFont.printable(line);
            if (words) {
                for (String wd : p.split(" ")) {
                    max = Math.max(max, f.width(wd, size));
                }
            } else {
                max = Math.max(max, f.width(p, size));
            }
        }
        return max;
    }

    private static float sum(float[] w) {
        float s = 0;
        for (float v : w) {
            s += v;
        }
        return s;
    }

    // ------------------------------------------------------------------ Code

    private void code(InfoDoc.Code code) {
        String[] raw = code.getText().replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(rtrim(PdfFont.printable(raw[i])));
        }
        String text = sb.toString().replaceAll("\n+$", "");
        SqlStyle.Kind[] kinds = "sql".equals(code.getLanguage()) ? SqlStyle.classify(text) : null;
        float cw = PdfFont.MONO.charWidth('M', CODE);
        float ix = left + 10f;
        int chars = Math.max(20, (int) Math.floor((right - 6f - ix) / cw));
        // Zeilen: {Anfang, Ende, fortgesetzt}
        List<int[]> lines = new ArrayList<int[]>();
        int pos = 0;
        for (String line : text.split("\n", -1)) {
            int start = pos;
            int end = pos + line.length();
            if (line.length() <= chars) {
                lines.add(new int[] {start, end, 0});
            } else {
                int i = start;
                boolean first = true;
                while (i < end) {
                    int room = first ? chars : chars - 2;
                    int e = Math.min(end, i + room);
                    lines.add(new int[] {i, e, first ? 0 : 1});
                    i = e;
                    first = false;
                }
            }
            pos = end + 1;
        }
        float pad = 4.5f;
        ensure(pad + CODE_LEAD * Math.min(3, lines.size()));
        page.fillRect(left, y, width, pad, c.codeBg);
        page.fillRect(left, y, 2.2f, pad, c.accentSoft);
        y += pad;
        for (int k = 0; k < lines.size(); k++) {
            if (ensure(CODE_LEAD)) {
                page.fillRect(left, y, width, 3f, c.codeBg);
                page.fillRect(left, y, 2.2f, 3f, c.accentSoft);
                y += 3f;
            }
            int[] l = lines.get(k);
            page.fillRect(left, y, width, CODE_LEAD, c.codeBg);
            page.fillRect(left, y, 2.2f, CODE_LEAD, c.accentSoft);
            float x = ix + (l[2] == 1 ? 2 * cw : 0f);
            if (kinds == null) {
                page.text(PdfFont.MONO, CODE, x, y + 7f, text.substring(l[0], l[1]), c.text);
            } else {
                for (SqlStyle.Run r : SqlStyle.runs(text, kinds, l[0], l[1])) {
                    PdfFont f = r.getKind() == SqlStyle.Kind.KEYWORD ? PdfFont.MONO_BOLD : PdfFont.MONO;
                    page.text(f, CODE, x, y + 7f, r.getText(), sqlColor(r.getKind()));
                    x += r.getText().length() * cw;
                }
            }
            if (l[2] == 1) {
                page.text(PdfFont.MONO, CODE, ix, y + 7f, "»", c.muted);
            }
            y += CODE_LEAD;
        }
        page.fillRect(left, y, width, pad, c.codeBg);
        page.fillRect(left, y, 2.2f, pad, c.accentSoft);
        y += pad + 8f;
    }

    // ------------------------------------------------------------------ Fuß

    private void footers() {
        int total = doc.getPages().size();
        String leftText = PdfFont.printable("Oracle_Developer · " + info.getTitle() + " · erstellt "
                + ReportBuilder.timestamp(info.getCreatedAt()));
        for (PdfDoc.Page p : doc.getPages()) {
            float fy = p.getHeight() - 40f;
            p.line(MARGIN, fy, p.getWidth() - MARGIN, fy, 0.5f, c.hairline);
            p.text(PdfFont.REGULAR, 7.2f, MARGIN, fy + 12f, leftText, c.muted);
            p.textRight(PdfFont.REGULAR, 7.2f, p.getWidth() - MARGIN, fy + 12f, "Seite " + p.getNumber() + " von " + total,
                    c.muted);
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private Color toneColor(InfoDoc.Tone t, Color plain) {
        switch (t) {
            case OK: return c.ok;
            case WARN: return c.warn;
            case ERROR: return c.error;
            case MUTED: return c.muted;
            default: return plain;
        }
    }

    private Color sqlColor(SqlStyle.Kind k) {
        switch (k) {
            case KEYWORD: return c.sqlKeyword;
            case STRING: return c.sqlString;
            case NUMBER: return c.sqlNumber;
            case COMMENT: return c.sqlComment;
            case BUILTIN: return c.sqlBuiltin;
            case BIND: return c.sqlBind;
            default: return c.text;
        }
    }

    /**
     * Bricht Text für eine Breite um: an Leerzeichen, sonst hinter „_ - / , ; . )“,
     * sonst mitten im Wort. Ohne Zeilengrenze – nichts geht verloren.
     */
    static List<String> wrap(String raw, PdfFont f, float size, float maxW) {
        List<String> out = new ArrayList<String>();
        for (String rawPara : (raw == null ? "" : raw).split("\r\n|\r|\n", -1)) {
            String para = PdfFont.printable(rawPara);
            if (para.trim().isEmpty()) {
                out.add("");
                continue;
            }
            int i = 0;
            while (i < para.length()) {
                int end = i;
                float w = 0;
                while (end < para.length()) {
                    float cw = f.charWidth(para.charAt(end), size);
                    if (w + cw > maxW && end > i) {
                        break;
                    }
                    w += cw;
                    end++;
                }
                if (end < para.length()) {
                    end = breakAt(para, i, end);
                }
                out.add(rtrim(para.substring(i, end)));
                i = end;
                while (i < para.length() && para.charAt(i) == ' ') {
                    i++;
                }
            }
        }
        while (out.size() > 1 && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out;
    }

    static int breakAt(String para, int start, int end) {
        int sp = para.lastIndexOf(' ', end);
        if (sp > start) {
            return sp;
        }
        for (int k = end - 1; k > start; k--) {
            char ch = para.charAt(k - 1);
            if (ch == '_' || ch == '-' || ch == '/' || ch == ',' || ch == ';' || ch == '.' || ch == ')') {
                return k;
            }
        }
        return end;
    }

    static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') {
            e--;
        }
        return s.substring(0, e);
    }
}
