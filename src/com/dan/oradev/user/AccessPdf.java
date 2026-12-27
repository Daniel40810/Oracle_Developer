package com.dan.oradev.user;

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
 * Zeichnet ein {@link AccessSheet}: Band wie in den Berichten, darunter Benutzer und Passwort groß, dann die Abschnitte;
 * auf der nächsten Seite, wenn es eins gibt, das Skript mit maskiertem Passwort.
 */
final class AccessPdf {

    private static final float LEFT = 42.5f;
    private static final float RIGHT = PdfDoc.A4_SHORT - 42.5f;
    private static final float WIDTH = RIGHT - LEFT;
    private static final float LABEL = 132f;
    private static final float LIMIT = PdfDoc.A4_LONG - 56f;

    private final PdfDoc doc = new PdfDoc();
    private final PrintColors c;
    private final AccessSheet sheet;
    private final String title;
    private PdfDoc.Page page;
    private float y;

    private AccessPdf(AccessSheet sheet, Color accent) {
        this.sheet = sheet;
        this.c = PrintColors.of(accent);
        this.title = sheet.title();
    }

    /** Schreibt das PDF; über eine Zwischendatei, damit nie ein halbes liegen bleibt. */
    static void write(AccessSheet sheet, Color accent, File file, long now) throws IOException {
        PdfDoc d = layout(sheet, accent, now);
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            d.write(out);
        } catch (IOException ex) {
            tmp.delete();
            throw ex;
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
            throw new IOException("Datei nicht schreibbar: " + file);
        }
    }

    static PdfDoc layout(AccessSheet sheet, Color accent, long now) {
        AccessPdf p = new AccessPdf(sheet, accent);
        p.build(now);
        return p.doc;
    }

    private void build(long now) {
        doc.setInfo(title, "Zugangsdaten", "Oracle_Developer", new Date(now));
        doc.setOpenPassword(sheet.openPassword);
        page = doc.addPage(PdfDoc.A4_SHORT, PdfDoc.A4_LONG);
        band(now);
        doc.addOutline("Zugangsdaten", new PdfDoc.Target(page, 0));
        warning();
        credentials();
        for (AccessSheet.Section s : sheet.sections) {
            heading(s.title);
            for (AccessSheet.Row r : s.rows) {
                row(r.label, r.value, r.mono);
            }
        }
        if (sheet.script != null) {
            script(sheet.script);
        }
        footers();
    }

    private void band(long now) {
        float top = 34f;
        float h = 70f;
        page.fillRect(LEFT, top, WIDTH, h, c.accent);
        page.fillRect(LEFT, top + h, WIDTH, 2.4f, PrintColors.GOLD);
        page.text(PdfFont.BOLD, 19f, LEFT + 16f, top + 33f, fit(title, PdfFont.BOLD, 19f, WIDTH - 130f), c.white);
        page.text(PdfFont.REGULAR, 9f, LEFT + 16f, top + 52f, sheet.sub, c.bandSub);
        page.textRight(PdfFont.REGULAR, 8f, RIGHT - 16f, top + 20f, ReportBuilder.timestamp(now).substring(0, 10), c.bandSub);
        y = top + h + 18f;
    }

    private void warning() {
        page.fillRoundRect(LEFT, y, WIDTH, 22f, 4f, c.errorBg);
        page.fillRect(LEFT, y, 3f, 22f, c.error);
        page.text(PdfFont.BOLD, 8.6f, LEFT + 12f, y + 14.4f, "Enthält ein Passwort im Klartext:", c.error);
        page.text(PdfFont.REGULAR, 8.6f, LEFT + 12f + PdfFont.BOLD.width("Enthält ein Passwort im Klartext: ", 8.6f), y + 14.4f,
                "nicht weitergeben und nicht in ein Repository einchecken.", c.text);
        y += 22f + 14f;
    }

    private void credentials() {
        float h = 78f;
        page.fillRoundRect(LEFT, y, WIDTH, h, 6f, c.accentTint);
        page.fillRect(LEFT, y + 6f, 3f, h - 12f, c.accent);
        big("Benutzer", sheet.user, y + 28f);
        big("Passwort", new String(sheet.password), y + 60f);
        y += h + 6f;
    }

    private void big(String label, String value, float baseline) {
        page.text(PdfFont.BOLD, 8.6f, LEFT + 16f, baseline - 1f, label, c.accentText);
        float size = 17f;
        while (size > 9f && PdfFont.MONO_BOLD.width(value, size) > WIDTH - 110f) {
            size -= 0.5f;
        }
        page.text(PdfFont.MONO_BOLD, size, LEFT + 88f, baseline, value, c.text);
    }

    private void heading(String text) {
        ensure(40f);
        y += 20f;
        page.text(PdfFont.BOLD, 11f, LEFT, y, text, c.accentText);
        page.fillRect(LEFT, y + 5f, 26f, 1.4f, PrintColors.GOLD);
        page.line(LEFT + 26f, y + 5.7f, RIGHT, y + 5.7f, 0.5f, c.hairline);
        y += 10f;
    }

    private void row(String label, String value, boolean mono) {
        PdfFont f = mono ? PdfFont.MONO : PdfFont.REGULAR;
        float size = mono ? 8.8f : 9.4f;
        List<String> lines = wrap(value, f, size, WIDTH - LABEL);
        ensure(lines.size() * 12.4f + 4f);
        y += 13.4f;
        page.text(PdfFont.REGULAR, 9.4f, LEFT, y, label, c.muted);
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                y += 12.4f;
            }
            page.text(f, size, LEFT + LABEL, y, lines.get(i), c.text);
        }
        y += 2f;
    }

    private void ensure(float h) {
        if (y + h > LIMIT) {
            next();
        }
    }

    private void next() {
        page = doc.addPage(PdfDoc.A4_SHORT, PdfDoc.A4_LONG);
        page.text(PdfFont.BOLD, 7.5f, LEFT, 30f, title, c.accentText);
        page.line(LEFT, 36f, RIGHT, 36f, 0.5f, c.hairline);
        y = 48f;
    }

    /** Das Skript gefärbt wie im Editor; lange Zeilen brechen mit „»“ um. */
    private void script(String sql) {
        next();
        doc.addOutline("Skript", new PdfDoc.Target(page, 40f));
        heading("Skript");
        page.text(PdfFont.REGULAR, 8.6f, LEFT, y + 8f, "Dieselben Anweisungen zum Nachlesen oder für eine andere Datenbank. *** steht"
                + " für das Passwort.", c.muted);
        y += 20f;
        SqlStyle.Printed p = SqlStyle.printable(sql, SqlStyle.classify(sql));
        String text = p.getText();
        SqlStyle.Kind[] kinds = p.getKinds();
        float size = 8f;
        float lead = 10.4f;
        float unit = PdfFont.MONO.width("0", size);
        int max = (int) ((WIDTH - 20f) / unit);
        int from = 0;
        while (from <= text.length()) {
            int end = text.indexOf('\n', from);
            if (end < 0) {
                end = text.length();
            }
            int a = from;
            boolean first = true;
            do {
                int room = first ? max : max - 2;
                int b = Math.min(end, a + room);
                if (b < end) {
                    int s = text.lastIndexOf(' ', b);
                    b = s > a + room / 2 ? s + 1 : b;
                }
                if (y + lead > LIMIT) {
                    next();
                }
                page.fillRect(LEFT, y, WIDTH, lead, c.codeBg);
                page.fillRect(LEFT, y, 2f, lead, c.accentSoft);
                float x = LEFT + 10f;
                if (!first) {
                    page.text(PdfFont.MONO, size, x, y + 7.6f, "»", c.muted);
                    x += 2 * unit;
                }
                for (SqlStyle.Run r : SqlStyle.runs(text, kinds, a, b)) {
                    page.text(r.getKind() == SqlStyle.Kind.KEYWORD ? PdfFont.MONO_BOLD : PdfFont.MONO, size, x, y + 7.6f, r.getText(), color(r.getKind()));
                    x += r.getText().length() * unit;
                }
                y += lead;
                a = b;
                first = false;
            } while (a < end);
            from = end + 1;
        }
    }

    private Color color(SqlStyle.Kind k) {
        switch (k) {
            case KEYWORD:
                return c.sqlKeyword;
            case STRING:
                return c.sqlString;
            case NUMBER:
                return c.sqlNumber;
            case COMMENT:
                return c.sqlComment;
            case BUILTIN:
                return c.sqlBuiltin;
            case BIND:
                return c.sqlBind;
            default:
                return c.text;
        }
    }

    private void footers() {
        List<PdfDoc.Page> pages = doc.getPages();
        for (PdfDoc.Page p : pages) {
            float b = PdfDoc.A4_LONG - 30f;
            p.line(LEFT, b - 10f, RIGHT, b - 10f, 0.5f, c.hairline);
            p.text(PdfFont.REGULAR, 7.4f, LEFT, b, "Vertraulich · " + title, c.muted);
            p.textRight(PdfFont.REGULAR, 7.4f, RIGHT, b, "Seite " + p.getNumber() + " von " + pages.size(), c.muted);
        }
    }

    private static List<String> wrap(String value, PdfFont f, float size, float width) {
        List<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : PdfFont.printable(value).split(" ")) {
            String w = word;
            if (line.length() > 0 && f.width(line + " " + w, size) > width) {
                out.add(line.toString());
                line.setLength(0);
            }
            while (f.width(w, size) > width) {
                int k = w.length();
                while (k > 1 && f.width(w.substring(0, k), size) > width) {
                    k--;
                }
                out.add(w.substring(0, k));
                w = w.substring(k);
            }
            line.append(line.length() > 0 ? " " : "").append(w);
        }
        if (line.length() > 0 || out.isEmpty()) {
            out.add(line.toString());
        }
        return out;
    }

    private static String fit(String s, PdfFont f, float size, float width) {
        String t = PdfFont.printable(s);
        while (t.length() > 1 && f.width(t, size) > width) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }
}
