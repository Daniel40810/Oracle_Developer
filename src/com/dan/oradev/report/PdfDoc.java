package com.dan.oradev.report;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.Deflater;

/**
 * Ein schlanker PDF-Schreiber ohne Fremdbibliothek: Seiten mit Text in den
 * Standardschriften ({@link PdfFont}), Linien, Flächen, internen Verweisen
 * und Lesezeichen. Koordinaten zählen wie auf dem Bildschirm von oben links
 * in Punkt (1/72 Zoll); umgerechnet wird beim Schreiben. Die Seiteninhalte
 * gehen komprimiert hinaus (FlateDecode), die Datei entspricht PDF 1.4.
 */
public final class PdfDoc {

    /** A4 in Punkt. */
    public static final float A4_SHORT = 595.276f;
    public static final float A4_LONG = 841.89f;

    /** Eine Seite. */
    public final class Page {
        private final int index;
        private final float width;
        private final float height;
        private final StringBuilder ops = new StringBuilder(4096);
        private final List<float[]> linkRects = new ArrayList<float[]>();
        private final List<Target> linkTargets = new ArrayList<Target>();

        Page(int index, float width, float height) {
            this.index = index;
            this.width = width;
            this.height = height;
        }

        /** Nummer der Seite ab 1. */
        public int getNumber() { return index + 1; }
        public float getWidth() { return width; }
        public float getHeight() { return height; }

        /** Gefülltes Rechteck; {@code top} von oben gemessen. */
        public void fillRect(float x, float top, float w, float h, Color color) {
            if (w <= 0 || h <= 0) {
                return;
            }
            ops.append(rgb(color)).append(" rg ").append(n(x)).append(' ').append(n(height - top - h)).append(' ')
                    .append(n(w)).append(' ').append(n(h)).append(" re f\n");
        }

        /** Gefülltes Rechteck mit runden Ecken. */
        public void fillRoundRect(float x, float top, float w, float h, float r, Color color) {
            float rr = Math.min(r, Math.min(w, h) / 2f);
            if (rr <= 0.1f) {
                fillRect(x, top, w, h, color);
                return;
            }
            float k = 0.5523f * rr;
            float x0 = x;
            float x1 = x + w;
            float y0 = height - top - h;
            float y1 = height - top;
            ops.append(rgb(color)).append(" rg\n")
                    .append(n(x0 + rr)).append(' ').append(n(y0)).append(" m\n")
                    .append(n(x1 - rr)).append(' ').append(n(y0)).append(" l\n")
                    .append(n(x1 - rr + k)).append(' ').append(n(y0)).append(' ').append(n(x1)).append(' ')
                    .append(n(y0 + rr - k)).append(' ').append(n(x1)).append(' ').append(n(y0 + rr)).append(" c\n")
                    .append(n(x1)).append(' ').append(n(y1 - rr)).append(" l\n")
                    .append(n(x1)).append(' ').append(n(y1 - rr + k)).append(' ').append(n(x1 - rr + k)).append(' ')
                    .append(n(y1)).append(' ').append(n(x1 - rr)).append(' ').append(n(y1)).append(" c\n")
                    .append(n(x0 + rr)).append(' ').append(n(y1)).append(" l\n")
                    .append(n(x0 + rr - k)).append(' ').append(n(y1)).append(' ').append(n(x0)).append(' ')
                    .append(n(y1 - rr + k)).append(' ').append(n(x0)).append(' ').append(n(y1 - rr)).append(" c\n")
                    .append(n(x0)).append(' ').append(n(y0 + rr)).append(" l\n")
                    .append(n(x0)).append(' ').append(n(y0 + rr - k)).append(' ').append(n(x0 + rr - k)).append(' ')
                    .append(n(y0)).append(' ').append(n(x0 + rr)).append(' ').append(n(y0)).append(" c\n")
                    .append("f\n");
        }

        /** Linie von (x1, top1) nach (x2, top2). */
        public void line(float x1, float top1, float x2, float top2, float lineWidth, Color color) {
            ops.append(rgb(color)).append(" RG ").append(n(lineWidth)).append(" w ")
                    .append(n(x1)).append(' ').append(n(height - top1)).append(" m ")
                    .append(n(x2)).append(' ').append(n(height - top2)).append(" l S\n");
        }

        /** Text mit der Grundlinie {@code baseline} von oben gemessen. */
        public void text(PdfFont font, float size, float x, float baseline, String text, Color color) {
            if (text == null || text.isEmpty()) {
                return;
            }
            ops.append("BT ").append(rgb(color)).append(" rg /").append(font.getResource()).append(' ').append(n(size))
                    .append(" Tf ").append(n(x)).append(' ').append(n(height - baseline)).append(" Td ");
            literal(ops, PdfFont.encode(text));
            ops.append(" Tj ET\n");
        }

        /** Rechtsbündiger Text: endet bei {@code right}. */
        public void textRight(PdfFont font, float size, float right, float baseline, String text, Color color) {
            text(font, size, right - font.width(PdfFont.printable(text), size), baseline, text, color);
        }

        /** Klickbare Fläche, die zu einer Stelle im Dokument springt. */
        public void link(float x, float top, float w, float h, Target target) {
            if (target == null) {
                return;
            }
            linkRects.add(new float[] {x, height - top - h, x + w, height - top});
            linkTargets.add(target);
        }

        int linkCount() {
            return linkRects.size();
        }
    }

    /** Eine Stelle im Dokument: Seite und Höhe von oben. */
    public static final class Target {
        private final Page page;
        private final float top;

        public Target(Page page, float top) {
            this.page = page;
            this.top = top;
        }

        public Page getPage() { return page; }
        public float getTop() { return top; }
    }

    /** Ein Lesezeichen in der Seitenleiste des Betrachters. */
    public static final class Outline {
        private final String title;
        private final Target target;
        private final List<Outline> children = new ArrayList<Outline>();

        Outline(String title, Target target) {
            this.title = title;
            this.target = target;
        }

        /** Hängt ein Lesezeichen darunter. */
        public Outline add(String title, Target target) {
            Outline o = new Outline(title, target);
            children.add(o);
            return o;
        }

        public String getTitle() { return title; }
        public List<Outline> getChildren() { return children; }
    }

    private final List<Page> pages = new ArrayList<Page>();
    private final List<Outline> outlines = new ArrayList<Outline>();
    private String title = "";
    private String subject = "";
    private String creator = "Oracle_Developer";
    private Date created = new Date();
    private char[] openPassword;

    /** Hängt eine Seite an. */
    public Page addPage(float width, float height) {
        Page p = new Page(pages.size(), width, height);
        pages.add(p);
        return p;
    }

    public List<Page> getPages() {
        return pages;
    }

    /** Lesezeichen der obersten Ebene. */
    public Outline addOutline(String title, Target target) {
        Outline o = new Outline(title, target);
        outlines.add(o);
        return o;
    }

    public List<Outline> getOutlines() {
        return outlines;
    }

    public void setInfo(String title, String subject, String creator, Date created) {
        this.title = title == null ? "" : title;
        this.subject = subject == null ? "" : subject;
        this.creator = creator == null ? "" : creator;
        this.created = created == null ? new Date() : created;
    }

    /**
     * Kennwort zum Öffnen: Inhalt, Titel und Lesezeichen werden mit AES-256 verschlüsselt ({@link PdfCrypt}).
     * {@code null} oder leer: ohne Schutz.
     */
    public void setOpenPassword(char[] password) {
        this.openPassword = password == null || password.length == 0 ? null : password.clone();
    }

    // ------------------------------------------------------------------ Schreiben

    /** Die fertige Datei als Bytes. */
    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        write(out);
        return out.toByteArray();
    }

    /** Schreibt die Datei. */
    public void write(OutputStream target) throws IOException {
        if (pages.isEmpty()) {
            addPage(A4_SHORT, A4_LONG);
        }
        PdfCrypt crypt = openPassword == null ? null : new PdfCrypt(openPassword);
        Writer w = new Writer(crypt);
        int fonts = PdfFont.values().length;
        // Nummern vergeben: 1 Katalog, 2 Seitenbaum, Schriften, je Seite Seite + Inhalt (+ Verweise), Info, Lesezeichen
        int next = 3;
        int fontFirst = next;
        next += fonts;
        int[] pageObj = new int[pages.size()];
        int[] contentObj = new int[pages.size()];
        int[][] annotObj = new int[pages.size()][];
        for (int i = 0; i < pages.size(); i++) {
            pageObj[i] = next++;
            contentObj[i] = next++;
            annotObj[i] = new int[pages.get(i).linkCount()];
            for (int k = 0; k < annotObj[i].length; k++) {
                annotObj[i][k] = next++;
            }
        }
        int infoObj = next++;
        List<Outline> flat = new ArrayList<Outline>();
        flatten(outlines, flat);
        int outlineRoot = flat.isEmpty() ? 0 : next++;
        int[] outlineObj = new int[flat.size()];
        for (int i = 0; i < flat.size(); i++) {
            outlineObj[i] = next++;
        }
        int cryptObj = crypt == null ? 0 : next++;
        int size = next;

        w.raw((crypt == null ? "%PDF-1.4" : "%PDF-1.7") + "\n%âãÏÓ\n");
        w.obj(1, "<< /Type /Catalog /Pages 2 0 R" + (crypt == null ? "" : " " + PdfCrypt.EXTENSION) + (outlineRoot > 0 ? " /Outlines " + outlineRoot
                + " 0 R /PageMode /UseOutlines" : "") + " >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) {
            kids.append(i == 0 ? "" : " ").append(pageObj[i]).append(" 0 R");
        }
        w.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>");
        StringBuilder fontRes = new StringBuilder("<<");
        for (PdfFont f : PdfFont.values()) {
            int id = fontFirst + f.ordinal();
            w.obj(id, "<< /Type /Font /Subtype /Type1 /BaseFont /" + f.getBaseFont() + " /Encoding /WinAnsiEncoding >>");
            fontRes.append(" /").append(f.getResource()).append(' ').append(id).append(" 0 R");
        }
        fontRes.append(" >>");
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            StringBuilder annots = new StringBuilder();
            for (int k = 0; k < annotObj[i].length; k++) {
                annots.append(k == 0 ? "" : " ").append(annotObj[i][k]).append(" 0 R");
            }
            w.obj(pageObj[i], "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + n(p.width) + " " + n(p.height) + "]"
                    + " /Resources << /Font " + fontRes + " /ProcSet [/PDF /Text] >>"
                    + " /Contents " + contentObj[i] + " 0 R"
                    + (annotObj[i].length > 0 ? " /Annots [" + annots + "]" : "") + " >>");
            byte[] raw = p.ops.toString().getBytes(StandardCharsets.ISO_8859_1);
            byte[] packed = deflate(raw);
            w.stream(contentObj[i], "/Filter /FlateDecode", packed);
            for (int k = 0; k < annotObj[i].length; k++) {
                float[] r = p.linkRects.get(k);
                Target t = p.linkTargets.get(k);
                w.obj(annotObj[i][k], "<< /Type /Annot /Subtype /Link /Rect [" + n(r[0]) + " " + n(r[1]) + " " + n(r[2])
                        + " " + n(r[3]) + "] /Border [0 0 0] /Dest " + dest(t, pageObj) + " >>");
            }
        }
        w.obj(infoObj, "<< /Title " + utf16(title) + (subject.isEmpty() ? "" : " /Subject " + utf16(subject))
                + " /Creator " + utf16(creator) + " /Producer (com.dan.oradev.report.PdfDoc)"
                + " /CreationDate (" + pdfDate(created) + ") >>");
        if (outlineRoot > 0) {
            w.obj(outlineRoot, "<< /Type /Outlines /First " + outlineObj[0] + " 0 R /Last "
                    + outlineObj[indexOf(flat, outlines.get(outlines.size() - 1))] + " 0 R /Count " + outlines.size() + " >>");
            writeOutlines(w, outlines, outlineRoot, flat, outlineObj, pageObj);
        }

        if (crypt != null) {
            w.plain(cryptObj, crypt.dictionary());
        }

        long xref = w.size();
        StringBuilder x = new StringBuilder();
        x.append("xref\n0 ").append(size).append('\n');
        x.append("0000000000 65535 f \n");
        for (int i = 1; i < size; i++) {
            x.append(String.format(Locale.ROOT, "%010d 00000 n \n", w.offset(i)));
        }
        String id = documentId();
        x.append("trailer\n<< /Size ").append(size).append(" /Root 1 0 R /Info ").append(infoObj).append(" 0 R")
                .append(crypt == null ? "" : " /Encrypt " + cryptObj + " 0 R").append(" /ID [<").append(id).append("> <").append(id).append(">] >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        w.raw(x.toString());
        target.write(w.bytes());
        target.flush();
    }

    private static void flatten(List<Outline> list, List<Outline> out) {
        for (Outline o : list) {
            out.add(o);
            flatten(o.children, out);
        }
    }

    private static int indexOf(List<Outline> flat, Outline o) {
        for (int i = 0; i < flat.size(); i++) {
            if (flat.get(i) == o) {
                return i;
            }
        }
        return -1;
    }

    private static int countAll(Outline o) {
        int n = o.children.size();
        for (Outline c : o.children) {
            n += countAll(c);
        }
        return n;
    }

    private void writeOutlines(Writer w, List<Outline> level, int parent, List<Outline> flat, int[] ids, int[] pageObj) {
        for (int i = 0; i < level.size(); i++) {
            Outline o = level.get(i);
            int id = ids[indexOf(flat, o)];
            StringBuilder sb = new StringBuilder("<< /Title ").append(utf16(o.title)).append(" /Parent ").append(parent)
                    .append(" 0 R");
            if (i > 0) {
                sb.append(" /Prev ").append(ids[indexOf(flat, level.get(i - 1))]).append(" 0 R");
            }
            if (i < level.size() - 1) {
                sb.append(" /Next ").append(ids[indexOf(flat, level.get(i + 1))]).append(" 0 R");
            }
            if (!o.children.isEmpty()) {
                sb.append(" /First ").append(ids[indexOf(flat, o.children.get(0))]).append(" 0 R /Last ")
                        .append(ids[indexOf(flat, o.children.get(o.children.size() - 1))]).append(" 0 R /Count -")
                        .append(countAll(o));
            }
            if (o.target != null) {
                sb.append(" /Dest ").append(dest(o.target, pageObj));
            }
            sb.append(" >>");
            w.obj(id, sb.toString());
            writeOutlines(w, o.children, id, flat, ids, pageObj);
        }
    }

    private String dest(Target t, int[] pageObj) {
        Page p = t.page;
        float y = p.height - Math.max(0f, t.top);
        return "[" + pageObj[p.index] + " 0 R /XYZ 0 " + n(y) + " null]";
    }

    private String documentId() {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update(title.getBytes(StandardCharsets.UTF_8));
            md.update(Long.toString(created.getTime()).getBytes(StandardCharsets.US_ASCII));
            md.update(Long.toString(System.nanoTime()).getBytes(StandardCharsets.US_ASCII));
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) {
                sb.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            return "00000000000000000000000000000000";
        }
    }

    private static byte[] deflate(byte[] raw) {
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            d.setInput(raw);
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, raw.length / 3));
            byte[] buf = new byte[8192];
            while (!d.finished()) {
                int k = d.deflate(buf);
                out.write(buf, 0, k);
            }
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    // ------------------------------------------------------------------ Hilfen

    /** Zahl ohne überflüssige Nachkommastellen, Punkt als Dezimaltrenner. */
    static String n(float v) {
        if (Math.abs(v - Math.round(v)) < 0.005f) {
            return Long.toString(Math.round(v));
        }
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    private static String rgb(Color c) {
        return c3(c.getRed()) + " " + c3(c.getGreen()) + " " + c3(c.getBlue());
    }

    private static String c3(int v) {
        if (v <= 0) {
            return "0";
        }
        if (v >= 255) {
            return "1";
        }
        String s = String.format(Locale.ROOT, "%.3f", v / 255f);
        while (s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.startsWith("0") ? s.substring(1) : s;
    }

    /** Zeichenkette als PDF-Literal; Bytes außerhalb von ASCII oktal, damit der Inhalt reines ASCII bleibt. */
    static void literal(StringBuilder sb, byte[] bytes) {
        sb.append('(');
        for (byte b : bytes) {
            int v = b & 0xFF;
            if (v == '(' || v == ')' || v == '\\') {
                sb.append('\\').append((char) v);
            } else if (v < 32 || v > 126) {
                sb.append('\\');
                String o = Integer.toOctalString(v);
                for (int k = o.length(); k < 3; k++) {
                    sb.append('0');
                }
                sb.append(o);
            } else {
                sb.append((char) v);
            }
        }
        sb.append(')');
    }

    /** Text als UTF-16BE mit Byte-Order-Mark in Hex-Form (für Titel und Lesezeichen mit Umlauten). */
    static String utf16(String text) {
        StringBuilder sb = new StringBuilder("<FEFF");
        String t = text == null ? "" : text;
        for (int i = 0; i < t.length(); i++) {
            sb.append(String.format(Locale.ROOT, "%04X", (int) t.charAt(i)));
        }
        return sb.append('>').toString();
    }

    static String pdfDate(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.ROOT);
        TimeZone tz = TimeZone.getDefault();
        f.setTimeZone(tz);
        int off = tz.getOffset(d.getTime()) / 60000;
        String sign = off >= 0 ? "+" : "-";
        off = Math.abs(off);
        return "D:" + f.format(d) + sign + String.format(Locale.ROOT, "%02d'%02d'", off / 60, off % 60);
    }

    /** Sammelt die Objekte und merkt sich ihre Lage für die Querverweistabelle. */
    private static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        private final java.util.Map<Integer, Long> offsets = new java.util.HashMap<Integer, Long>();

        void raw(String s) {
            byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
            out.write(b, 0, b.length);
        }

        private final PdfCrypt crypt;

        Writer(PdfCrypt crypt) {
            this.crypt = crypt;
        }

        void obj(int id, String body) {
            plain(id, crypt == null ? body : crypt.strings(body));
        }

        /** Ein Objekt, dessen Zeichenketten unverschlüsselt bleiben (das Encrypt-Objekt selbst). */
        void plain(int id, String body) {
            offsets.put(id, (long) out.size());
            raw(id + " 0 obj\n" + body + "\nendobj\n");
        }

        void stream(int id, String dict, byte[] content) {
            byte[] data = crypt == null ? content : crypt.encrypt(content);
            offsets.put(id, (long) out.size());
            raw(id + " 0 obj\n<< " + dict + " /Length " + data.length + " >>\nstream\n");
            out.write(data, 0, data.length);
            raw("\nendstream\nendobj\n");
        }

        long offset(int id) {
            Long o = offsets.get(id);
            if (o == null) {
                throw new IllegalStateException("PDF-Objekt " + id + " fehlt");
            }
            return o;
        }

        long size() {
            return out.size();
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}
