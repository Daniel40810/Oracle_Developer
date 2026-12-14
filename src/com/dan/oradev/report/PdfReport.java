package com.dan.oradev.report;

import com.dan.oradev.sql.RunListener;

import java.awt.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Setzt einen {@link Report} als PDF: A4, hell und schlicht für den Druck.
 * Seite 1 beginnt mit einem Band in der Akzentfarbe samt Goldkante und den
 * Kopfangaben; jede Anweisung bekommt Nummer, SQL (gefärbt wie im Editor),
 * Fehler, Ergebnistabelle und Meldungen. Tabellenköpfe wiederholen sich auf
 * jeder Seite, Zahlen stehen rechtsbündig, lange Texte werden umbrochen und
 * nach vier Zeilen gekürzt; zu breite Tabellen werden in Spaltengruppen
 * geteilt. Am Ende steht die Zusammenfassung mit Verweisen auf die
 * Anweisungen; Lesezeichen führen zu jeder Anweisung.
 */
public final class PdfReport {

    /** Seitenformat. */
    public enum Orientation {
        AUTO("automatisch"), PORTRAIT("Hochformat"), LANDSCAPE("Querformat");

        private final String label;

        Orientation(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Was beim Schreiben herauskam. */
    public static final class Result {
        private final int pages;
        private final boolean landscape;
        private final long bytes;

        Result(int pages, boolean landscape, long bytes) {
            this.pages = pages;
            this.landscape = landscape;
            this.bytes = bytes;
        }

        public int getPages() { return pages; }
        public boolean isLandscape() { return landscape; }
        public long getBytes() { return bytes; }
    }

    static final float MARGIN = 42.5f;
    static final float TOP = 58f;
    static final float FOOT = 56f;

    static final float CELL_SIZE = 7.6f;
    static final float CELL_LEAD = 9.4f;
    static final float PAD_X = 4.5f;
    static final float PAD_Y = 3.3f;
    static final int CELL_LINES = 4;
    static final float CELL_CAP = 240f;
    /** Spalten bis zu dieser Breite bleiben beim Einpassen möglichst ganz. */
    static final float SHORT_COLUMN = 100f;
    /** So viel Breite bekommt eine lange Textspalte mindestens, bevor kurze Spalten gekappt werden. */
    static final float FLEX_FLOOR = 60f;
    /** So schmal darf eine Fließtext-Spalte beim Einteilen in Gruppen höchstens werden. */
    static final float COMFORT = 72f;
    /** Namen ohne Leerzeichen bis zu dieser Breite bleiben ganz und werden als erste Spalte wiederholt. */
    static final float KEEP_NAME = 160f;
    static final float SQL_SIZE = 8f;
    static final float SQL_LEAD = 10.2f;
    static final float MSG_SIZE = 8.4f;
    static final float MSG_LEAD = 10.6f;
    /** Zeilennummern im Listing. */
    static final float NUM_SIZE = 7f;
    /** Ab diesem Anteil umbrochener Codezeilen setzt „automatisch“ ein Listing quer (mehr als jede zehnte). */
    static final int WRAP_SHARE = 10;
    /** Graues Band hinter den Zeilennummern. */
    static final Color GUTTER = new Color(0xE9ECF0);

    private final Report report;
    private final PrintColors c;
    private final PdfDoc doc = new PdfDoc();
    private final boolean landscape;
    private final float pw;
    private final float ph;
    private final float left;
    private final float right;
    private final float width;
    private PdfDoc.Page page;
    private float y;
    private final Map<String, PdfDoc.Target> targets = new HashMap<String, PdfDoc.Target>();
    private PdfDoc.Outline chapterOutline;
    /** Listing: Lesezeichen der letzten Zwischenüberschrift (Anweisungen hängen darunter). */
    private PdfDoc.Outline captionOutline;
    /** Listing: Stellen der Zeilennummern. */
    private final int digits;

    private PdfReport(Report report, PrintColors colors, Orientation o) {
        this.report = report;
        this.c = colors;
        this.landscape = o == Orientation.LANDSCAPE || (o != Orientation.PORTRAIT && needsLandscape(report));
        this.pw = landscape ? PdfDoc.A4_LONG : PdfDoc.A4_SHORT;
        this.ph = landscape ? PdfDoc.A4_SHORT : PdfDoc.A4_LONG;
        this.left = MARGIN;
        this.right = pw - MARGIN;
        this.width = right - left;
        this.digits = report.isListing() ? gutterDigits(report) : 0;
    }

    /** Setzt den Bericht und liefert das fertige Dokument (noch nicht geschrieben). */
    public static PdfDoc layout(Report report, PrintColors colors, Orientation orientation) {
        PdfReport r = new PdfReport(report, colors, orientation);
        r.build();
        return r.doc;
    }

    /** Setzt den Bericht und schreibt ihn in die Datei. */
    public static Result write(Report report, PrintColors colors, Orientation orientation, File file) throws IOException {
        PdfReport r = new PdfReport(report, colors, orientation);
        r.build();
        byte[] bytes = r.doc.toBytes();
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
        return new Result(r.doc.getPages().size(), r.landscape, bytes.length);
    }

    /** {@code true}, wenn eine Tabelle des Berichts im Hochformat nicht ohne Kürzen in die Breite passt. */
    public static boolean needsLandscape(Report report) {
        if (report.isListing()) {
            return listingNeedsLandscape(report);
        }
        float portrait = PdfDoc.A4_SHORT - 2 * MARGIN;
        for (Report.Table t : report.tables()) {
            float[] nat = naturalWidths(t.getColumns(), t.getRows());
            float sum = 0;
            for (float w : nat) {
                sum += w;
            }
            if (sum > portrait + 0.5f) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Aufbau

    private void build() {
        doc.setInfo(report.getTitle(), report.getKind(), "Oracle_Developer", new Date(report.getExportedAt()));
        newPage();
        band();
        metaGrid(report.getMeta());
        boolean several = report.getChapters().size() > 1;
        for (Report.Chapter ch : report.getChapters()) {
            if (several) {
                chapterHeading(ch);
            } else {
                chapterOutline = null;
            }
            List<Report.Entry> entries = ch.getEntries();
            for (int i = 0; i < entries.size(); i++) {
                Report.Entry e = entries.get(i);
                switch (e.getType()) {
                    case CAPTION:
                        caption(e);
                        break;
                    case NOTE:
                        note(e);
                        break;
                    case COMMENT:
                        listingComment(e, i + 1 < entries.size() ? entries.get(i + 1) : null);
                        break;
                    case CODE:
                        listingCode(e);
                        break;
                    default:
                        if (report.isListing()) {
                            listingStatement(e);
                        } else {
                            statement(e);
                        }
                        break;
                }
            }
        }
        if (report.hasSummary()) {
            if (report.isListing()) {
                overview();
            } else {
                summary();
            }
        }
        footers();
    }

    private void newPage() {
        page = doc.addPage(pw, ph);
        y = TOP;
        if (page.getNumber() > 1) {
            String l = PdfFont.printable(report.getTitle());
            float rw = width * 0.5f;
            page.text(PdfFont.BOLD, 7.5f, left, 30f, ellipsize(l, PdfFont.BOLD, 7.5f, width - rw - 12), c.accentText);
            String r = report.getKind() + (report.getConnection().isEmpty() ? "" : " · " + report.getConnection())
                    + (report.getStarted().isEmpty() ? "" : " · " + report.getStarted());
            page.textRight(PdfFont.REGULAR, 7.2f, right, 30f, ellipsize(PdfFont.printable(r), PdfFont.REGULAR, 7.2f, rw),
                    c.muted);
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
        String title = ellipsize(PdfFont.printable(report.getTitle()), PdfFont.BOLD, 19f, width - 150f);
        page.text(PdfFont.BOLD, 19f, left + 16f, top + 33f, title, c.white);
        page.text(PdfFont.REGULAR, 9f, left + 16f, top + 52f,
                ellipsize(PdfFont.printable(report.getSubtitle()), PdfFont.REGULAR, 9f, width - 150f), c.bandSub);
        String date = ReportBuilder.timestamp(report.getExportedAt());
        page.textRight(PdfFont.REGULAR, 8f, right - 16f, top + 20f, date.substring(0, Math.min(10, date.length())),
                c.bandSub);
        // kleine Wellen als Zeichen des Programms (Küste)
        float wx = right - 16f - 46f;
        float wy = top + 46f;
        for (int k = 0; k < 3; k++) {
            float yy = wy + k * 5.5f;
            for (int s = 0; s < 4; s++) {
                float x0 = wx + s * 11.5f;
                page.line(x0, yy, x0 + 5.75f, yy - 2.2f, 1.1f, k == 0 ? PrintColors.GOLD : c.bandSub);
                page.line(x0 + 5.75f, yy - 2.2f, x0 + 11.5f, yy, 1.1f, k == 0 ? PrintColors.GOLD : c.bandSub);
            }
        }
        y = top + h + 2.4f + 16f;
    }

    private void metaGrid(List<String[]> meta) {
        if (meta.isEmpty()) {
            return;
        }
        int cols = landscape ? 4 : 3;
        float cw = width / cols;
        int i = 0;
        while (i < meta.size()) {
            float rowH = 0;
            List<List<String>> values = new ArrayList<List<String>>();
            for (int k = 0; k < cols && i + k < meta.size(); k++) {
                // im Listing darf die Zählung der Anweisungen drei Zeilen haben
                List<String> lines = wrap(meta.get(i + k)[1], PdfFont.REGULAR, 9.2f, cw - 14f, report.isListing() ? 3 : 2);
                values.add(lines);
                rowH = Math.max(rowH, 12f + lines.size() * 11.5f);
            }
            ensure(rowH + 4f);
            for (int k = 0; k < values.size(); k++) {
                float x = left + k * cw;
                page.text(PdfFont.BOLD, 6.8f, x, y + 7f, meta.get(i + k)[0].toUpperCase(java.util.Locale.GERMANY),
                        c.muted);
                float by = y + 18.5f;
                for (String line : values.get(k)) {
                    page.text(PdfFont.REGULAR, 9.2f, x, by, line, c.text);
                    by += 11.5f;
                }
            }
            y += rowH + 6f;
            i += cols;
        }
        page.line(left, y, right, y, 0.6f, c.hairline);
        y += 16f;
    }

    private void chapterHeading(Report.Chapter ch) {
        // Überschrift nicht allein unten auf der Seite: Platz für sie und den Anfang des ersten Eintrags
        ensure(150f);
        if (y > TOP + 1f) {
            y += 6f;
        }
        PdfDoc.Target t = new PdfDoc.Target(page, y - 4f);
        chapterOutline = doc.addOutline(ch.getHeading(), t);
        page.fillRect(left, y, 3f, 16f, PrintColors.GOLD);
        page.text(PdfFont.BOLD, 12.5f, left + 10f, y + 12.5f, ch.getHeading(), c.accentText);
        y += 22f;
        StringBuilder sb = new StringBuilder();
        for (String[] m : ch.getMeta()) {
            if (sb.length() > 0) {
                sb.append("   ·   ");
            }
            sb.append(m[0]).append(": ").append(m[1]);
        }
        for (String line : wrap(sb.toString(), PdfFont.REGULAR, 8f, width - 10f, 3)) {
            page.text(PdfFont.REGULAR, 8f, left + 10f, y + 7f, line, c.muted);
            y += 10.5f;
        }
        y += 4f;
        page.line(left, y, right, y, 0.8f, c.accentSoft);
        y += 14f;
    }

    private PdfDoc.Outline outline(String title, PdfDoc.Target t) {
        return chapterOutline != null ? chapterOutline.add(title, t) : doc.addOutline(title, t);
    }

    private void caption(Report.Entry e) {
        List<String> lines = wrap(e.getText(), PdfFont.BOLD, 10.5f, width, 3);
        // mit dem Anfang der folgenden Anweisung zusammen halten
        ensure(18f + lines.size() * 13f + 75f);
        y += 4f;
        PdfDoc.Target t = new PdfDoc.Target(page, y - 4f);
        if (report.isListing()) {
            captionOutline = doc.addOutline(PdfFont.printable(e.getText()), t);
        } else {
            outline(PdfFont.printable(e.getText()), t);
        }
        for (String line : lines) {
            page.text(PdfFont.BOLD, 10.5f, left, y + 10f, line, c.accentText);
            y += 13f;
        }
        page.fillRect(left, y + 1f, 36f, 1.6f, PrintColors.GOLD);
        y += 12f;
    }

    private void note(Report.Entry e) {
        for (RunRecord.Message m : e.getMessages()) {
            message(m);
        }
        y += 6f;
    }

    // ------------------------------------------------------------------ Anweisung

    private void statement(Report.Entry e) {
        boolean numbered = !e.getLabel().isEmpty();
        SqlLines sql = SqlLines.of(e.getSql(), monoChars(width - 14f));
        int firstLines = sql.count() <= 8 ? sql.count() : 3;
        float keep = 22f + (firstLines > 0 ? 10f + firstLines * SQL_LEAD : 0f) + 8f;
        if (e.getTable() != null && sql.count() <= 8 && !e.hasError()) {
            keep += 12f + 40f;
        }
        ensure(keep);
        float headTop = y;
        PdfDoc.Target target = new PdfDoc.Target(page, Math.max(0f, headTop - 6f));
        if (!e.getId().isEmpty()) {
            targets.put(e.getId(), target);
        }
        float x = left;
        if (numbered) {
            String label = e.getLabel();
            float bw = Math.max(18f, PdfFont.BOLD.width(label, 8.2f) + 10f);
            page.fillRoundRect(left, y, bw, 15f, 3.5f, c.accent);
            page.text(PdfFont.BOLD, 8.2f, left + (bw - PdfFont.BOLD.width(label, 8.2f)) / 2f, y + 10.7f, label, c.white);
            x = left + bw + 8f;
            outline(label + "  " + firstLine(e.getSql(), 70), target);
        } else if (!e.getSql().isEmpty()) {
            outline("Abfrage", target);
        }
        String verb = e.getVerb().isEmpty() ? (numbered ? "Anweisung" : e.getSql().isEmpty() ? "Ergebnis" : "Abfrage")
                : e.getVerb();
        page.text(PdfFont.BOLD, 9.6f, x, y + 11f, verb, c.text);
        float vx = x + PdfFont.BOLD.width(PdfFont.printable(verb), 9.6f);
        if (e.getLine() > 0) {
            page.text(PdfFont.REGULAR, 8.6f, vx + 6f, y + 11f, "·  Zeile " + e.getLine(), c.muted);
        }
        if (numbered) {
            String dur = e.getMillis() >= 0 ? ReportBuilder.duration(e.getMillis()) : "";
            float dw = dur.isEmpty() ? 0f : PdfFont.REGULAR.width(PdfFont.printable(dur), 8.4f);
            if (!dur.isEmpty()) {
                page.textRight(PdfFont.REGULAR, 8.4f, right, y + 11f, dur, c.muted);
            }
            String st = e.getStatus().getLabel();
            Color sc = statusColor(e.getStatus());
            float sx = right - dw - (dur.isEmpty() ? 0f : 10f);
            page.textRight(PdfFont.BOLD, 8.4f, sx, y + 11f, st, sc);
            float sw = PdfFont.BOLD.width(PdfFont.printable(st), 8.4f);
            page.fillRoundRect(sx - sw - 10f, y + 5f, 5f, 5f, 2.5f, sc);
        }
        y += 21f;

        if (sql.count() > 0) {
            sqlBox(sql);
            y += 7f;
        }
        if (e.hasError()) {
            errorBox(e);
            y += 7f;
        }
        if (e.getTable() != null) {
            resultTable(e.getTable());
        }
        for (RunRecord.Message m : e.getMessages()) {
            message(m);
        }
        y += 14f;
    }

    private void sqlBox(SqlLines sql) {
        float pad = 5f;
        float ix = left + 10f;
        float cw = PdfFont.MONO.charWidth('M', SQL_SIZE);
        ensure(pad + SQL_LEAD);
        page.fillRect(left, y, width, pad, c.codeBg);
        page.fillRect(left, y, 2.2f, pad, c.accentSoft);
        y += pad;
        for (int i = 0; i < sql.count(); i++) {
            if (ensure(SQL_LEAD + (i == sql.count() - 1 ? pad : 0f))) {
                page.fillRect(left, y, width, 3f, c.codeBg);
                page.fillRect(left, y, 2.2f, 3f, c.accentSoft);
                y += 3f;
            }
            page.fillRect(left, y, width, SQL_LEAD, c.codeBg);
            page.fillRect(left, y, 2.2f, SQL_LEAD, c.accentSoft);
            float x = ix + (sql.continued(i) ? 2 * cw : 0f);
            for (SqlStyle.Run r : sql.runs(i)) {
                PdfFont f = r.getKind() == SqlStyle.Kind.KEYWORD ? PdfFont.MONO_BOLD : PdfFont.MONO;
                page.text(f, SQL_SIZE, x, y + 7.7f, r.getText(), sqlColor(r.getKind()));
                x += r.getText().length() * cw;
            }
            if (sql.continued(i)) {
                page.text(PdfFont.MONO, SQL_SIZE, ix, y + 7.7f, "»", c.muted);
            }
            y += SQL_LEAD;
        }
        page.fillRect(left, y, width, pad, c.codeBg);
        page.fillRect(left, y, 2.2f, pad, c.accentSoft);
        y += pad;
    }

    private void errorBox(Report.Entry e) {
        float pad = 6f;
        float inner = width - 20f;
        List<String> head = wrap(e.getErrorText(), PdfFont.BOLD, 8.6f, inner, 6);
        List<String> rest = new ArrayList<String>();
        if (e.getErrorLine() > 0) {
            rest.add("in Zeile " + e.getErrorLine());
        }
        for (String d : e.getErrorDetails()) {
            rest.addAll(wrap(d, PdfFont.REGULAR, 8.2f, inner, 4));
        }
        float h = pad * 2 + head.size() * 11f + rest.size() * 10.4f;
        ensure(Math.min(h, 120f));
        float top = y;
        float boxTop = y;
        page.fillRect(left, y, width, pad, c.errorBg);
        y += pad;
        for (String line : head) {
            if (ensure(11f)) {
                boxTop = y;
            }
            page.fillRect(left, y, width, 11f, c.errorBg);
            page.text(PdfFont.BOLD, 8.6f, left + 12f, y + 8.2f, line, c.error);
            y += 11f;
        }
        for (String line : rest) {
            if (ensure(10.4f)) {
                boxTop = y;
            }
            page.fillRect(left, y, width, 10.4f, c.errorBg);
            page.text(PdfFont.REGULAR, 8.2f, left + 12f, y + 7.8f, line, c.text);
            y += 10.4f;
        }
        page.fillRect(left, y, width, pad, c.errorBg);
        y += pad;
        page.fillRect(left, Math.max(boxTop, top), 2.4f, y - Math.max(boxTop, top), c.error);
    }

    private void message(RunRecord.Message m) {
        RunListener.Tone t = m.getTone();
        boolean mono = t == RunListener.Tone.DBMS || t == RunListener.Tone.ECHO || t == RunListener.Tone.TABLE;
        PdfFont f = mono ? PdfFont.MONO : PdfFont.REGULAR;
        float size = mono ? 7.6f : MSG_SIZE;
        float lead = mono ? 9.4f : MSG_LEAD;
        Color col = toneColor(t);
        List<String> lines = mono ? monoWrap(m.getText(), monoChars(width - 12f, size), 400)
                : wrap(m.getText(), f, size, width - 12f, 12);
        boolean first = true;
        for (String line : lines) {
            ensure(lead);
            if (first) {
                page.fillRect(left + 1.5f, y + lead / 2f - 2.4f, 3.6f, 3.6f, col);
                first = false;
            }
            page.text(f, size, left + 12f, y + lead - 2.6f, line, mono ? (t == RunListener.Tone.DBMS ? c.dbms : c.text)
                    : col == c.muted ? c.muted : t == RunListener.Tone.OK ? c.text : col);
            y += lead;
        }
        y += 1.5f;
    }

    // ------------------------------------------------------------------ Tabellen

    private void resultTable(Report.Table t) {
        StringBuilder cap = new StringBuilder("Ergebnis · ");
        cap.append(ReportBuilder.count(t.getAvailable())).append(t.getAvailable() == 1 ? " Zeile" : " Zeilen");
        cap.append(" · ").append(t.getColumns().size()).append(t.getColumns().size() == 1 ? " Spalte" : " Spalten");
        if (t.isShortened()) {
            cap.append(" · im Bericht die ersten ").append(ReportBuilder.count(t.getRows().size()));
        }
        if (t.hasMore()) {
            cap.append(" · weitere Zeilen in der Datenbank nicht geladen");
        }
        ensure(12f + 40f);
        page.text(PdfFont.REGULAR, 7.8f, left, y + 7f, cap.toString(), c.muted);
        y += 12f;
        if (t.getColumns().isEmpty()) {
            return;
        }
        if (t.getRows().isEmpty()) {
            Spec s = new Spec(t.getColumns(), t.getRows());
            s.numeric = numericFlags(t);
            drawTable(s);
            ensure(14f);
            page.text(PdfFont.ITALIC, 8f, left + PAD_X, y + 9f, "keine Zeilen", c.muted);
            y += 16f;
            return;
        }
        Spec s = new Spec(t.getColumns(), t.getRows());
        s.numeric = numericFlags(t);
        s.table = t;
        drawTable(s);
        y += 4f;
    }

    private static boolean[] numericFlags(Report.Table t) {
        boolean[] f = new boolean[t.getColumns().size()];
        for (int i = 0; i < f.length; i++) {
            f[i] = t.isNumeric(i);
        }
        return f;
    }

    /** Beschreibung einer Tabelle zum Zeichnen. */
    private final class Spec {
        final List<String> headers;
        final List<String[]> rows;
        boolean[] numeric;
        Report.Table table;
        int maxLines = CELL_LINES;
        Color[] rowColors;
        int colorColumn = -1;
        PdfDoc.Target[] links;
        int boldColumn = -1;
        /** Spalte, die übrige Breite bekommt (Tabelle über die ganze Breite), oder -1. */
        int stretchColumn = -1;

        Spec(List<String> headers, List<String[]> rows) {
            this.headers = headers;
            this.rows = rows;
        }

        boolean right(int row, int col) {
            if (numeric != null && col < numeric.length && numeric[col]) {
                return true;
            }
            return table != null && table.isNumber(row, col);
        }
    }

    private void drawTable(Spec s) {
        int n = s.headers.size();
        float[] nat = naturalWidths(s.headers, s.rows);
        float[] min = minWidths(s.headers, nat);
        boolean[] prose = proseColumns(n, s.rows);
        List<int[]> groups = groups(nat, min, prose, width);
        for (int g = 0; g < groups.size(); g++) {
            int[] cols = groups.get(g);
            if (groups.size() > 1) {
                ensure(12f + 40f);
                int a = cols[0] == 0 && g > 0 && cols.length > 1 ? cols[1] : cols[0];
                int b = cols[cols.length - 1];
                String cap = "Spalten " + (a + 1) + "–" + (b + 1) + " von " + n
                        + (g > 0 && cols[0] == 0 ? " · erste Spalte wiederholt" : "");
                page.text(PdfFont.ITALIC, 7.6f, left, y + 7f, cap, c.muted);
                y += 11f;
            }
            float[] w = fit(cols, nat, min, prose, width);
            if (s.stretchColumn >= 0) {
                float sum = 0;
                for (float v : w) {
                    sum += v;
                }
                for (int k = 0; k < cols.length; k++) {
                    if (cols[k] == s.stretchColumn && sum < width) {
                        w[k] += width - sum;
                    }
                }
            }
            drawGroup(s, cols, w);
            if (g < groups.size() - 1) {
                y += 8f;
            }
        }
    }

    private void drawGroup(Spec s, int[] cols, float[] w) {
        float total = 0;
        for (float v : w) {
            total += v;
        }
        List<List<String>> head = new ArrayList<List<String>>();
        int hl = 1;
        for (int k = 0; k < cols.length; k++) {
            List<String> lines = wrap(s.headers.get(cols[k]), PdfFont.BOLD, CELL_SIZE, w[k] - 2 * PAD_X, 3);
            head.add(lines);
            hl = Math.max(hl, lines.size());
        }
        float headH = hl * CELL_LEAD + 2 * PAD_Y + 1f;
        float firstH = s.rows.isEmpty() ? 0f : rowHeight(s, 0, cols, w);
        ensure(headH + firstH);
        header(s, cols, w, head, headH, total);
        for (int r = 0; r < s.rows.size(); r++) {
            List<List<String>> cells = new ArrayList<List<String>>();
            int lines = 1;
            for (int k = 0; k < cols.length; k++) {
                String v = s.rows.get(r)[cols[k]];
                PdfFont f = k < cols.length && cols[k] == s.boldColumn ? PdfFont.BOLD : PdfFont.REGULAR;
                List<String> l = v == null ? java.util.Collections.<String>emptyList()
                        : wrap(v, f, CELL_SIZE, w[k] - 2 * PAD_X, s.maxLines);
                cells.add(l);
                lines = Math.max(lines, l.size());
            }
            float rh = lines * CELL_LEAD + 2 * PAD_Y;
            if (y + rh > limit()) {
                newPage();
                header(s, cols, w, head, headH, total);
            }
            if (r % 2 == 1) {
                page.fillRect(left, y, total, rh, c.zebra);
            }
            float x = left;
            for (int k = 0; k < cols.length; k++) {
                int col = cols[k];
                Color color = c.text;
                PdfFont f = col == s.boldColumn ? PdfFont.BOLD : PdfFont.REGULAR;
                if (s.rowColors != null && col == s.colorColumn && s.rowColors[r] != null) {
                    color = s.rowColors[r];
                    f = PdfFont.BOLD;
                }
                float by = y + PAD_Y + CELL_LEAD - 2.3f;
                for (String line : cells.get(k)) {
                    if (s.right(r, col)) {
                        page.textRight(f, CELL_SIZE, x + w[k] - PAD_X, by, line, color);
                    } else {
                        page.text(f, CELL_SIZE, x + PAD_X, by, line, color);
                    }
                    by += CELL_LEAD;
                }
                x += w[k];
            }
            if (s.links != null && r < s.links.length && s.links[r] != null) {
                page.link(left, y, total, rh, s.links[r]);
            }
            y += rh;
        }
        page.line(left, y, left + total, y, 0.6f, c.hairline);
        y += 2f;
    }

    private float rowHeight(Spec s, int r, int[] cols, float[] w) {
        int lines = 1;
        for (int k = 0; k < cols.length; k++) {
            String v = s.rows.get(r)[cols[k]];
            if (v != null) {
                lines = Math.max(lines, wrap(v, PdfFont.REGULAR, CELL_SIZE, w[k] - 2 * PAD_X, s.maxLines).size());
            }
        }
        return lines * CELL_LEAD + 2 * PAD_Y;
    }

    private void header(Spec s, int[] cols, float[] w, List<List<String>> head, float headH, float total) {
        page.fillRect(left, y, total, headH, c.accentTint);
        page.line(left, y + headH, left + total, y + headH, 0.9f, c.accent);
        float x = left;
        for (int k = 0; k < cols.length; k++) {
            float by = y + PAD_Y + CELL_LEAD - 2.3f;
            for (String line : head.get(k)) {
                if (s.right(-1, cols[k])) {
                    page.textRight(PdfFont.BOLD, CELL_SIZE, x + w[k] - PAD_X, by, line, c.accentText);
                } else {
                    page.text(PdfFont.BOLD, CELL_SIZE, x + PAD_X, by, line, c.accentText);
                }
                by += CELL_LEAD;
            }
            x += w[k];
        }
        y += headH;
    }

    /** Natürliche Spaltenbreiten: Kopf und längste Zelle (aus den ersten 400 Zeilen), gedeckelt. */
    static float[] naturalWidths(List<String> headers, List<String[]> rows) {
        int n = headers.size();
        float[] w = new float[n];
        float[] head = new float[n];
        for (int k = 0; k < n; k++) {
            head[k] = PdfFont.BOLD.width(PdfFont.printable(headers.get(k)), CELL_SIZE);
        }
        int sample = Math.min(rows.size(), 400);
        for (int r = 0; r < sample; r++) {
            String[] row = rows.get(r);
            for (int k = 0; k < n && k < row.length; k++) {
                String v = row[k];
                if (v == null || v.isEmpty()) {
                    continue;
                }
                float lw = 0;
                for (String part : v.split("\r\n|\r|\n")) {
                    lw = Math.max(lw, PdfFont.REGULAR.width(PdfFont.printable(part), CELL_SIZE));
                    if (lw >= CELL_CAP) {
                        break;
                    }
                }
                w[k] = Math.max(w[k], Math.min(lw, CELL_CAP));
            }
        }
        for (int k = 0; k < n; k++) {
            // Ist der Inhalt schmaler als der Kopf, darf der Kopf an „_“ oder Leerzeichen umbrechen
            float h = head[k];
            if (w[k] < h) {
                float part = 0;
                for (String p : PdfFont.printable(headers.get(k)).split("(?<=[_ ])")) {
                    part = Math.max(part, PdfFont.BOLD.width(p, CELL_SIZE));
                }
                h = Math.max(part, w[k]);
            }
            w[k] = Math.min(Math.max(Math.max(w[k], h), 14f), CELL_CAP) + 2 * PAD_X + 0.5f;
        }
        return w;
    }

    /** Mindestbreiten: längstes Wort des Kopfes, wenigstens 34 pt, höchstens die natürliche Breite. */
    static float[] minWidths(List<String> headers, float[] natural) {
        float[] m = new float[natural.length];
        for (int k = 0; k < natural.length; k++) {
            float word = 0;
            for (String part : PdfFont.printable(headers.get(k)).split("(?<=[_ ])")) {
                word = Math.max(word, PdfFont.BOLD.width(part, CELL_SIZE));
            }
            m[k] = Math.min(natural[k], Math.max(34f, Math.min(word + 2 * PAD_X + 0.5f, 90f)));
        }
        return m;
    }

    /**
     * Spalten, deren Werte meist Leerzeichen enthalten (Fließtext): sie dürfen
     * umbrechen. Namen und Kennungen ohne Leerzeichen sollen ganz bleiben.
     */
    static boolean[] proseColumns(int n, List<String[]> rows) {
        boolean[] out = new boolean[n];
        int sample = Math.min(rows.size(), 400);
        for (int k = 0; k < n; k++) {
            int values = 0;
            int spaced = 0;
            for (int r = 0; r < sample; r++) {
                String[] row = rows.get(r);
                String v = k < row.length ? row[k] : null;
                if (v == null || v.isEmpty()) {
                    continue;
                }
                values++;
                if (v.trim().indexOf(' ') > 0 || v.indexOf('\n') >= 0) {
                    spaced++;
                }
            }
            out[k] = values > 0 && spaced * 2 >= values;
        }
        return out;
    }

    /**
     * Breite, die eine Spalte in ihrer Gruppe mindestens haben soll: kurze
     * Spalten und Namen ohne Leerzeichen (bis {@link #KEEP_NAME}) ganz,
     * Fließtext wenigstens {@link #COMFORT}, lange Namen wenigstens 110 pt.
     */
    static float comfort(float natural, float minimum, boolean prose) {
        if (keep(natural, prose)) {
            return natural;
        }
        return Math.min(natural, Math.max(minimum, prose ? COMFORT : 110f));
    }

    /** {@code true}, wenn eine Spalte nicht schmaler als ihre natürliche Breite werden soll. */
    static boolean keep(float natural, boolean prose) {
        return natural <= SHORT_COLUMN || (!prose && natural <= KEEP_NAME);
    }

    /**
     * Teilt die Spalten in Gruppen, die je in die Breite passen, so dass jede
     * Spalte bequem lesbar bleibt ({@link #comfort}). Ab der zweiten Gruppe
     * steht die erste Spalte noch einmal vorn, wenn sie nicht zu breit ist. Die
     * Gruppen werden gleichmäßig gefüllt – keine letzte Gruppe mit einer Spalte.
     */
    static List<int[]> groups(float[] natural, float[] minimum, boolean[] prose, float width) {
        int n = natural.length;
        float[] min = new float[n];
        float sum = 0;
        for (int i = 0; i < n; i++) {
            min[i] = comfort(natural[i], minimum[i], prose != null && i < prose.length && prose[i]);
            sum += min[i];
        }
        if (sum <= width + 0.5f || n <= 1) {
            List<int[]> out = new ArrayList<int[]>();
            int[] all = new int[n];
            for (int i = 0; i < n; i++) {
                all[i] = i;
            }
            out.add(all);
            return out;
        }
        boolean repeatKey = natural[0] <= KEEP_NAME;
        List<int[]> best = greedy(min, repeatKey, width, width);
        int count = best.size();
        // kleinste Füllung, die mit ebenso vielen Gruppen auskommt: gleichmäßig verteilt
        float lo = 0f;
        float hi = width;
        for (int it = 0; it < 30; it++) {
            float mid = (lo + hi) / 2f;
            List<int[]> g = greedy(min, repeatKey, mid, width);
            if (g != null && g.size() <= count) {
                hi = mid;
                best = g;
            } else {
                lo = mid;
            }
        }
        return best;
    }

    /**
     * Füllt Gruppen der Reihe nach bis {@code capacity}; eine Spalte, die
     * allein breiter ist, bekommt eine eigene Gruppe. {@code null}, wenn eine
     * Spalte bei dieser Füllung nicht unterkommt, obwohl sie in die Breite passt.
     */
    private static List<int[]> greedy(float[] min, boolean repeatKey, float capacity, float width) {
        List<int[]> out = new ArrayList<int[]>();
        List<Integer> cur = new ArrayList<Integer>();
        float used = 0;
        boolean seeded = false;
        for (int i = 0; i < min.length; i++) {
            if (!cur.isEmpty() && used + min[i] > capacity + 0.5f) {
                if (seeded && cur.size() == 1) {
                    // nur die wiederholte erste Spalte: ohne sie weiter
                    cur.clear();
                    used = 0;
                    seeded = false;
                } else {
                    out.add(toArray(cur));
                    cur.clear();
                    used = 0;
                    seeded = false;
                    if (repeatKey && min[0] + min[i] <= capacity + 0.5f) {
                        cur.add(0);
                        used = min[0];
                        seeded = true;
                    }
                }
            }
            if (cur.isEmpty() && min[i] > capacity + 0.5f && min[i] <= width + 0.5f && capacity < width) {
                return null;
            }
            cur.add(i);
            used += min[i];
        }
        if (!cur.isEmpty()) {
            out.add(toArray(cur));
        }
        return out;
    }

    private static int[] toArray(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = list.get(i);
        }
        return a;
    }

    /**
     * Breiten einer Gruppe: passt sie natürlich, bleibt es dabei (ab 62 % der
     * Seitenbreite auf die volle Breite gedehnt). Sonst bleiben kurze Spalten
     * und Namen ganz, die übrigen teilen sich den Rest nach ihrer natürlichen
     * Breite; reicht auch das nicht, werden die breitesten Spalten gleichmäßig
     * gekappt.
     */
    static float[] fit(int[] cols, float[] natural, float[] min, boolean[] prose, float width) {
        float[] w = new float[cols.length];
        float sum = 0;
        for (int k = 0; k < cols.length; k++) {
            w[k] = natural[cols[k]];
            sum += w[k];
        }
        if (sum <= width) {
            if (sum > width * 0.62f) {
                float f = width / sum;
                for (int k = 0; k < w.length; k++) {
                    w[k] *= f;
                }
            }
            return w;
        }
        boolean[] fixed = new boolean[cols.length];
        float[] floor = new float[cols.length];
        float fixedSum = 0;
        float floorSum = 0;
        int flexCount = 0;
        for (int k = 0; k < cols.length; k++) {
            boolean pr = prose != null && cols[k] < prose.length && prose[cols[k]];
            fixed[k] = keep(natural[cols[k]], pr);
            if (fixed[k]) {
                fixedSum += natural[cols[k]];
            } else {
                floor[k] = Math.min(natural[cols[k]], Math.max(min[cols[k]], pr ? FLEX_FLOOR : 100f));
                floorSum += floor[k];
                flexCount++;
            }
        }
        float rest = width - fixedSum;
        if (flexCount > 0 && rest >= floorSum) {
            float[] out = new float[cols.length];
            boolean[] done = new boolean[cols.length];
            // Anteile nach natürlicher Breite; wer unter seine Untergrenze fiele, bekommt sie fest
            for (int round = 0; round <= cols.length; round++) {
                float share = rest;
                float nat = 0;
                for (int k = 0; k < cols.length; k++) {
                    if (!fixed[k] && !done[k]) {
                        nat += natural[cols[k]];
                    } else if (!fixed[k]) {
                        share -= out[k];
                    }
                }
                boolean changed = false;
                for (int k = 0; k < cols.length; k++) {
                    if (!fixed[k] && !done[k] && share * natural[cols[k]] / nat < floor[k]) {
                        out[k] = floor[k];
                        done[k] = true;
                        changed = true;
                    }
                }
                if (!changed) {
                    for (int k = 0; k < cols.length; k++) {
                        if (!fixed[k] && !done[k]) {
                            out[k] = share * natural[cols[k]] / nat;
                        }
                    }
                    break;
                }
            }
            for (int k = 0; k < cols.length; k++) {
                if (fixed[k]) {
                    out[k] = natural[cols[k]];
                }
            }
            return out;
        }
        float lo = 0;
        float hi = 0;
        for (int k = 0; k < cols.length; k++) {
            hi = Math.max(hi, natural[cols[k]]);
        }
        for (int it = 0; it < 40; it++) {
            float mid = (lo + hi) / 2f;
            float s2 = 0;
            for (int k = 0; k < cols.length; k++) {
                s2 += Math.max(min[cols[k]], Math.min(natural[cols[k]], mid));
            }
            if (s2 > width) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        float s3 = 0;
        for (int k = 0; k < cols.length; k++) {
            w[k] = Math.max(min[cols[k]], Math.min(natural[cols[k]], lo));
            s3 += w[k];
        }
        if (s3 < width) {
            // Rest an die gekappten Spalten verteilen, damit die Tabelle die Breite genau füllt
            float spare = width - s3;
            int capped = 0;
            for (int k = 0; k < cols.length; k++) {
                if (natural[cols[k]] > w[k] + 0.01f) {
                    capped++;
                }
            }
            for (int k = 0; k < cols.length && capped > 0; k++) {
                if (natural[cols[k]] > w[k] + 0.01f) {
                    w[k] += spare / capped;
                }
            }
        }
        return w;
    }

    // ------------------------------------------------------------------ Listing (Worksheet, PowerShell-Skript)

    /** Stellen der Zeilennummern: so viele wie die größte Nummer, mindestens zwei. */
    static int gutterDigits(Report report) {
        int max = 1;
        for (Report.Chapter ch : report.getChapters()) {
            for (Report.Entry e : ch.getEntries()) {
                max = Math.max(max, e.getLine() + Math.max(1, e.getLines()) - 1);
            }
        }
        return Math.max(2, String.valueOf(max).length());
    }

    /** Linke Kante des Codes im Listing (hinter den Zeilennummern). */
    static float codeOffset(int digits) {
        return 8f + digits * PdfFont.MONO.charWidth('0', NUM_SIZE) + 11f;
    }

    /** Zeichen je Zeile im Listing für eine Satzbreite. */
    static int listingChars(float width, int digits) {
        return monoChars(width - codeOffset(digits) - 6f);
    }

    /**
     * {@code true}, wenn hoch mehr als jede zehnte Codezeile des Listings umbrochen würde; Zeilen, die nur
     * Kommentar sind, zählen nicht.
     */
    static boolean listingNeedsLandscape(Report report) {
        int digits = gutterDigits(report);
        int chars = listingChars(PdfDoc.A4_SHORT - 2 * MARGIN, digits);
        int total = 0;
        int longer = 0;
        for (Report.Chapter ch : report.getChapters()) {
            for (Report.Entry e : ch.getEntries()) {
                if (e.getType() != Report.EntryType.STATEMENT && e.getType() != Report.EntryType.COMMENT
                        && e.getType() != Report.EntryType.CODE) {
                    continue;
                }
                if (e.getType() == Report.EntryType.COMMENT) {
                    continue;
                }
                SqlStyle.Kind[] k = e.getKinds() != null ? e.getKinds() : SqlStyle.classify(e.getSql());
                SqlStyle.Printed p = SqlStyle.printable(e.getSql(), k);
                String text = p.getText();
                int pos = 0;
                for (String line : text.split("\n", -1)) {
                    // Zeilen, die nur Kommentar sind, brechen ruhig um und zählen nicht
                    boolean code = false;
                    for (int i = 0; i < line.length() && !code; i++) {
                        code = line.charAt(i) != ' ' && p.getKinds()[pos + i] != SqlStyle.Kind.COMMENT;
                    }
                    if (code) {
                        total++;
                        if (rtrim(line).length() > chars) {
                            longer++;
                        }
                    }
                    pos += line.length() + 1;
                }
            }
        }
        return longer > 0 && longer * WRAP_SHARE > total;
    }

    private float codeX() {
        return left + codeOffset(digits);
    }

    private PdfDoc.Outline listingOutline(String title, PdfDoc.Target t) {
        return captionOutline != null ? captionOutline.add(title, t) : doc.addOutline(title, t);
    }

    private CodeLines codeLines(Report.Entry e) {
        return new CodeLines(e.getSql(), e.getKinds(), e.getLine(), listingChars(width, digits));
    }

    /** Anweisung im Listing: Plakette mit Nummer, Art und Zeile, darunter der Code mit Zeilennummern. */
    private void listingStatement(Report.Entry e) {
        CodeLines code = codeLines(e);
        int firstLines = code.count() <= 8 ? code.count() : 3;
        ensure(21f + 10f + firstLines * SQL_LEAD);
        float headTop = y;
        PdfDoc.Target target = new PdfDoc.Target(page, Math.max(0f, headTop - 6f));
        targets.put(e.getId(), target);
        String label = e.getLabel();
        float bw = Math.max(18f, PdfFont.BOLD.width(label, 8.2f) + 10f);
        page.fillRoundRect(left, y, bw, 15f, 3.5f, c.accent);
        page.text(PdfFont.BOLD, 8.2f, left + (bw - PdfFont.BOLD.width(label, 8.2f)) / 2f, y + 10.7f, label, c.white);
        float x = left + bw + 8f;
        listingOutline(label + "  " + firstLine(e.getSql(), 70), target);
        String verb = PdfFont.printable(e.getVerb());
        String lines = ReportBuilder.count(e.getLines()) + (e.getLines() == 1 ? " Zeile" : " Zeilen");
        float lw = PdfFont.REGULAR.width(lines, 8.4f);
        String art = PdfFont.printable(e.getArt());
        float aw = PdfFont.BOLD.width(art, 8.4f);
        float rightBlock = lw + 10f + aw + 10f;
        verb = ellipsize(verb, PdfFont.BOLD, 9.6f, width - (x - left) - rightBlock - 80f);
        page.text(PdfFont.BOLD, 9.6f, x, y + 11f, verb, c.text);
        float vx = x + PdfFont.BOLD.width(verb, 9.6f);
        page.text(PdfFont.REGULAR, 8.6f, vx + 6f, y + 11f, "·  Zeile " + e.getLine(), c.muted);
        page.textRight(PdfFont.REGULAR, 8.4f, right, y + 11f, lines, c.muted);
        float ax = right - lw - 10f;
        page.textRight(PdfFont.BOLD, 8.4f, ax, y + 11f, art, c.accentText);
        page.fillRoundRect(ax - aw - 10f, y + 5f, 5f, 5f, 2.5f, c.accentSoft);
        y += 21f;
        codeBox(code);
        y += 13f;
    }

    /** Kommentarzeilen zwischen den Anweisungen: an ihrer Stelle, mit Zeilennummern, ohne Kasten. */
    private void listingComment(Report.Entry e, Report.Entry next) {
        CodeLines code = codeLines(e);
        float h = code.count() * SQL_LEAD;
        if (e.isAttached() && next != null && next.getType() == Report.EntryType.STATEMENT) {
            // nicht allein unten auf der Seite: mit dem Kopf und dem Anfang der Anweisung zusammen
            int nextLines = Math.min(3, Math.max(1, next.getLines()));
            ensure(Math.min(h, 6 * SQL_LEAD) + 4f + 21f + 10f + nextLines * SQL_LEAD);
        } else {
            ensure(Math.min(h, 3 * SQL_LEAD));
        }
        for (int i = 0; i < code.count(); i++) {
            ensure(SQL_LEAD);
            codeLine(code, i, false);
            y += SQL_LEAD;
        }
        y += e.isAttached() ? 5f : 10f;
    }

    /** Code ohne Nummer (Abschnitt eines PowerShell-Skripts). */
    private void listingCode(Report.Entry e) {
        CodeLines code = codeLines(e);
        ensure(10f + Math.min(code.count(), 4) * SQL_LEAD);
        codeBox(code);
        y += 14f;
    }

    /** Kasten wie in der Ausgabe, links ein graues Band mit den Zeilennummern. */
    private void codeBox(CodeLines code) {
        float pad = 5f;
        float gw = codeX() - left - 5f;
        ensure(pad + SQL_LEAD);
        boxSlice(pad, gw);
        y += pad;
        for (int i = 0; i < code.count(); i++) {
            boolean last = i == code.count() - 1;
            if (ensure(SQL_LEAD + (last ? pad : 0f))) {
                boxSlice(3f, gw);
                y += 3f;
            }
            boxSlice(SQL_LEAD, gw);
            codeLine(code, i, true);
            y += SQL_LEAD;
        }
        boxSlice(pad, gw);
        y += pad;
    }

    private void boxSlice(float h, float gutterWidth) {
        page.fillRect(left, y, width, h, c.codeBg);
        page.fillRect(left + 2.2f, y, gutterWidth - 2.2f, h, GUTTER);
        page.fillRect(left, y, 2.2f, h, c.accentSoft);
    }

    /** Eine Zeile mit Nummer (bzw. „»“ bei der Fortsetzung) und gefärbtem Code. */
    private void codeLine(CodeLines code, int i, boolean boxed) {
        float cw = PdfFont.MONO.charWidth('M', SQL_SIZE);
        float base = y + 7.7f;
        float numRight = codeX() - 11f;
        if (code.number(i) > 0) {
            page.textRight(PdfFont.MONO, NUM_SIZE, numRight, base, String.valueOf(code.number(i)),
                    boxed ? c.muted : PrintColors.blend(c.muted, Color.WHITE, 0.2f));
        } else {
            page.textRight(PdfFont.MONO, NUM_SIZE, numRight, base, "»", PrintColors.blend(c.muted, Color.WHITE, 0.3f));
        }
        float x = codeX() + (code.continued(i) ? 2 * cw : 0f);
        for (SqlStyle.Run r : code.runs(i)) {
            PdfFont f = r.getKind() == SqlStyle.Kind.KEYWORD ? PdfFont.MONO_BOLD : PdfFont.MONO;
            page.text(f, SQL_SIZE, x, base, r.getText(), sqlColor(r.getKind()));
            x += r.getText().length() * cw;
        }
    }

    /** Übersicht am Ende des Listings: je Anweisung Nummer, Zeile, Art und erste Zeile, mit Verweis. */
    private void overview() {
        List<Report.Entry> list = report.statements();
        if (limit() - y < 160f) {
            newPage();
        } else {
            y += 10f;
        }
        PdfDoc.Target t = new PdfDoc.Target(page, Math.max(0f, y - 6f));
        doc.addOutline(report.getOverviewTitle(), t);
        page.fillRect(left, y, 3f, 17f, PrintColors.GOLD);
        page.text(PdfFont.BOLD, 13f, left + 10f, y + 13f, report.getOverviewTitle(), c.accentText);
        y += 26f;
        for (String line : wrap(report.summaryLine(), PdfFont.REGULAR, 9.6f, width, 2)) {
            page.text(PdfFont.REGULAR, 9.6f, left, y + 8f, line, c.text);
            y += 12f;
        }
        y += 6f;
        List<String> headers = java.util.Arrays.asList("Nr", "Zeile", "Art", "Anweisung");
        List<String[]> rows = new ArrayList<String[]>();
        PdfDoc.Target[] links = new PdfDoc.Target[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Report.Entry e = list.get(i);
            rows.add(new String[] {e.getLabel(), String.valueOf(e.getLine()), e.getArt(), firstLine(e.getSql(), 160)});
            links[i] = targets.get(e.getId());
        }
        Spec s = new Spec(headers, rows);
        s.numeric = new boolean[] {true, true, false, false};
        s.maxLines = 2;
        s.links = links;
        s.stretchColumn = 3;
        drawTable(s);
        ensure(12f);
        page.text(PdfFont.ITALIC, 7.4f, left, y + 9f, "Ein Klick auf eine Zeile springt zur Anweisung.", c.muted);
        y += 14f;
    }

    // ------------------------------------------------------------------ Zusammenfassung

    private void summary() {
        List<Report.Entry> list = report.statements();
        if (limit() - y < 160f) {
            newPage();
        } else {
            y += 10f;
        }
        PdfDoc.Target t = new PdfDoc.Target(page, Math.max(0f, y - 6f));
        doc.addOutline("Zusammenfassung", t);
        page.fillRect(left, y, 3f, 17f, PrintColors.GOLD);
        page.text(PdfFont.BOLD, 13f, left + 10f, y + 13f, "Zusammenfassung", c.accentText);
        y += 26f;
        page.text(PdfFont.REGULAR, 9.6f, left, y + 8f, report.summaryLine(), c.text);
        y += 18f;
        List<String> headers = java.util.Arrays.asList("Nr", "Zeile", "Anweisung", "Ergebnis", "Dauer", "Status");
        List<String[]> rows = new ArrayList<String[]>();
        Color[] colors = new Color[list.size()];
        PdfDoc.Target[] links = new PdfDoc.Target[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Report.Entry e = list.get(i);
            rows.add(new String[] {e.getLabel(), e.getLine() > 0 ? String.valueOf(e.getLine()) : "",
                firstLine(e.getSql(), 160), e.getOutcome(), e.getMillis() >= 0 ? ReportBuilder.duration(e.getMillis()) : "",
                e.getStatus().getLabel()});
            colors[i] = statusColor(e.getStatus());
            links[i] = targets.get(e.getId());
        }
        Spec s = new Spec(headers, rows);
        s.numeric = new boolean[] {true, true, false, false, true, false};
        s.maxLines = 2;
        s.rowColors = colors;
        s.colorColumn = 5;
        s.links = links;
        s.stretchColumn = 2;
        drawTable(s);
        ensure(12f);
        page.text(PdfFont.ITALIC, 7.4f, left, y + 9f, "Ein Klick auf eine Zeile springt zur Anweisung.", c.muted);
        y += 14f;
    }

    // ------------------------------------------------------------------ Fußzeilen

    private void footers() {
        int total = doc.getPages().size();
        String leftText = PdfFont.printable("Oracle_Developer · " + report.getTitle() + " · erstellt "
                + ReportBuilder.timestamp(report.getExportedAt()));
        for (PdfDoc.Page p : doc.getPages()) {
            float fy = p.getHeight() - 40f;
            p.line(MARGIN, fy, p.getWidth() - MARGIN, fy, 0.5f, c.hairline);
            String pg = "Seite " + p.getNumber() + " von " + total;
            float pgw = PdfFont.REGULAR.width(pg, 7.2f);
            p.text(PdfFont.REGULAR, 7.2f, MARGIN, fy + 12f,
                    ellipsize(leftText, PdfFont.REGULAR, 7.2f, p.getWidth() - 2 * MARGIN - pgw - 20f), c.muted);
            p.textRight(PdfFont.REGULAR, 7.2f, p.getWidth() - MARGIN, fy + 12f, pg, c.muted);
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private Color statusColor(Report.Status s) {
        switch (s) {
            case ERROR:
                return c.error;
            case CANCELLED:
            case OPEN:
                return c.warn;
            default:
                return c.ok;
        }
    }

    private Color toneColor(RunListener.Tone t) {
        switch (t) {
            case OK:
                return c.ok;
            case WARN:
                return c.warn;
            case ERROR:
                return c.error;
            case DBMS:
                return c.dbms;
            case INFO:
                return c.muted;
            default:
                return c.accentSoft;
        }
    }

    private Color sqlColor(SqlStyle.Kind k) {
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

    private static int monoChars(float w) {
        return monoChars(w, SQL_SIZE);
    }

    private static int monoChars(float w, float size) {
        return Math.max(20, (int) Math.floor(w / PdfFont.MONO.charWidth('M', size)));
    }

    /** Erste Zeile eines Textes, gekürzt. */
    static String firstLine(String text, int max) {
        String t = text == null ? "" : text.trim();
        int nl = t.indexOf('\n');
        if (nl >= 0) {
            t = t.substring(0, nl).trim() + " …";
        }
        t = PdfFont.printable(t).replaceAll("\\s+", " ");
        return t.length() <= max ? t : t.substring(0, Math.max(1, max - 1)) + "…";
    }

    /** Kürzt mit „…“, bis der Text in die Breite passt. */
    static String ellipsize(String text, PdfFont f, float size, float maxW) {
        if (f.width(text, size) <= maxW) {
            return text;
        }
        String t = text;
        while (!t.isEmpty() && f.width(t + "…", size) > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t.trim() + "…";
    }

    /**
     * Bricht Text für eine Breite um, an Leerzeichen, sonst mitten im Wort;
     * nach {@code maxLines} Zeilen endet er mit „…“.
     */
    static List<String> wrap(String raw, PdfFont f, float size, float maxW, int maxLines) {
        List<String> out = new ArrayList<String>();
        boolean cut = false;
        String[] paras = (raw == null ? "" : raw).split("\r\n|\r|\n", -1);
        outer:
        for (String rawPara : paras) {
            String para = PdfFont.printable(rawPara);
            if (para.trim().isEmpty()) {
                if (out.size() >= maxLines) {
                    cut = true;
                    break;
                }
                out.add("");
                continue;
            }
            int i = 0;
            while (i < para.length()) {
                if (out.size() >= maxLines) {
                    cut = true;
                    break outer;
                }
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
        if (cut && !out.isEmpty()) {
            String last = out.get(out.size() - 1);
            out.set(out.size() - 1, ellipsize(last + "…", f, size, maxW));
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out;
    }

    /**
     * Stelle für einen Umbruch vor {@code end}: am letzten Leerzeichen, sonst
     * hinter „_“, „-“, „/“, „,“, „;“ oder „.“ – findet sich nichts, mitten im Wort.
     */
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

    private static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') {
            e--;
        }
        return s.substring(0, e);
    }

    /** Bricht dicktengleichen Text nach Zeichen um (Meldungen aus DBMS_OUTPUT, Ausführungsplan). */
    static List<String> monoWrap(String raw, int chars, int maxLines) {
        List<String> out = new ArrayList<String>();
        for (String line : (raw == null ? "" : raw).split("\r\n|\r|\n", -1)) {
            String p = PdfFont.printable(line);
            if (p.isEmpty()) {
                out.add("");
            }
            for (int i = 0; i < p.length(); i += chars) {
                out.add(p.substring(i, Math.min(p.length(), i + chars)));
            }
            if (out.size() >= maxLines) {
                break;
            }
        }
        while (out.size() > 1 && out.get(out.size() - 1).trim().isEmpty()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    /**
     * Code des Listings, umbrochen auf eine Zeichenzahl: je Zeile die echte Nummer (0 bei der Fortsetzung)
     * und die Färbung, die der Builder aus dem ganzen Text gewonnen hat.
     */
    static final class CodeLines {
        private final String text;
        private final SqlStyle.Kind[] kinds;
        /** je Zeile: Anfang, Ende, Fortsetzung (0/1), Nummer. */
        private final List<int[]> lines = new ArrayList<int[]>();

        CodeLines(String code, SqlStyle.Kind[] codeKinds, int firstLine, int chars) {
            SqlStyle.Kind[] k = codeKinds != null ? codeKinds : SqlStyle.classify(code);
            SqlStyle.Printed p = SqlStyle.printable(code, k);
            this.text = p.getText();
            this.kinds = p.getKinds();
            int pos = 0;
            int number = Math.max(1, firstLine);
            for (String raw : text.split("\n", -1)) {
                int start = pos;
                int end = pos + rtrim(raw).length();
                if (end - start <= chars) {
                    lines.add(new int[] {start, end, 0, number});
                } else {
                    int i = start;
                    boolean first = true;
                    while (i < end) {
                        int room = first ? chars : chars - 2;
                        int e = Math.min(end, i + room);
                        if (e < end) {
                            int sp = text.lastIndexOf(' ', e);
                            if (sp > i + room / 2) {
                                e = sp + 1;
                            }
                        }
                        lines.add(new int[] {i, e, first ? 0 : 1, first ? number : 0});
                        i = e;
                        first = false;
                    }
                }
                pos += raw.length() + 1;
                number++;
            }
            while (lines.size() > 1) {
                int[] l = lines.get(lines.size() - 1);
                if (text.substring(l[0], l[1]).trim().isEmpty()) {
                    lines.remove(lines.size() - 1);
                } else {
                    break;
                }
            }
        }

        int count() {
            return lines.size();
        }

        boolean continued(int i) {
            return lines.get(i)[2] == 1;
        }

        /** Echte Zeilennummer, 0 bei einer Fortsetzung. */
        int number(int i) {
            return lines.get(i)[3];
        }

        List<SqlStyle.Run> runs(int i) {
            int[] l = lines.get(i);
            return SqlStyle.runs(text, kinds, l[0], l[1]);
        }

        String line(int i) {
            int[] l = lines.get(i);
            return text.substring(l[0], l[1]);
        }
    }

    /** SQL, umbrochen auf eine Zeichenzahl, mit der Färbung je Zeichen. */
    static final class SqlLines {
        private final String text;
        private final SqlStyle.Kind[] kinds;
        private final List<int[]> lines = new ArrayList<int[]>();

        private SqlLines(String text, int chars) {
            this.text = text;
            this.kinds = SqlStyle.classify(text);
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
                        if (e < end) {
                            int sp = text.lastIndexOf(' ', e);
                            if (sp > i + room / 2) {
                                e = sp + 1;
                            }
                        }
                        lines.add(new int[] {i, e, first ? 0 : 1});
                        i = e;
                        first = false;
                    }
                }
                pos = end + 1;
            }
            while (!lines.isEmpty()) {
                int[] l = lines.get(lines.size() - 1);
                if (text.substring(l[0], l[1]).trim().isEmpty()) {
                    lines.remove(lines.size() - 1);
                } else {
                    break;
                }
            }
        }

        /** SQL druckbar gemacht (Zeilenumbrüche bleiben, Tabulatoren werden Leerzeichen). */
        static SqlLines of(String sql, int chars) {
            String[] parts = (sql == null ? "" : sql).split("\r\n|\r|\n", -1);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    sb.append('\n');
                }
                sb.append(rtrim(PdfFont.printable(parts[i])));
            }
            String t = sb.toString();
            while (t.startsWith("\n")) {
                t = t.substring(1);
            }
            return new SqlLines(t, chars);
        }

        int count() {
            return lines.size();
        }

        boolean continued(int i) {
            return lines.get(i)[2] == 1;
        }

        List<SqlStyle.Run> runs(int i) {
            int[] l = lines.get(i);
            return SqlStyle.runs(text, kinds, l[0], l[1]);
        }

        String line(int i) {
            int[] l = lines.get(i);
            return text.substring(l[0], l[1]);
        }
    }
}
