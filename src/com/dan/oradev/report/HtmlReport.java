package com.dan.oradev.report;

import com.dan.oradev.sql.RunListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Schreibt einen {@link Report} als eine HTML-Datei ohne äußere Abhängigkeiten:
 * gleicher Aufbau wie das PDF (Band mit Goldkante, Kopfangaben, Inhalt,
 * Anweisungen mit gefärbtem SQL, Tabellen, Zusammenfassung). Im Browser
 * scrollen breite Tabellen waagrecht; beim Drucken wiederholt sich der
 * Tabellenkopf und Zeilen werden nicht zerrissen.
 */
public final class HtmlReport {

    private final Report report;
    private final PrintColors c;
    private final StringBuilder sb = new StringBuilder(64 * 1024);

    private HtmlReport(Report report, PrintColors colors) {
        this.report = report;
        this.c = colors;
    }

    /** Der Bericht als HTML-Text. */
    public static String render(Report report, PrintColors colors) {
        HtmlReport h = new HtmlReport(report, colors);
        h.build();
        return h.sb.toString();
    }

    /** Schreibt den Bericht als UTF-8 in die Datei; liefert die Größe in Bytes. */
    public static long write(Report report, PrintColors colors, File file) throws IOException {
        byte[] bytes = render(report, colors).getBytes(StandardCharsets.UTF_8);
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

    private void build() {
        sb.append("<!DOCTYPE html>\n<html lang=\"de\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta name=\"generator\" content=\"Oracle_Developer\">\n")
                .append("<title>").append(esc(report.getTitle())).append("</title>\n<style>\n").append(css())
                .append("</style>\n</head>\n<body>\n<main>\n");
        band();
        meta();
        boolean several = report.getChapters().size() > 1;
        if (report.hasSummary() && report.getStatements() > 3 && !report.isListing()) {
            toc(several);
        }
        for (Report.Chapter ch : report.getChapters()) {
            sb.append("<section class=\"chapter\" id=\"").append(esc(ch.getAnchor())).append("\">\n");
            if (several && ch.getHeading() != null) {
                sb.append("<h2>").append(esc(ch.getHeading())).append("</h2>\n<p class=\"chmeta\">");
                boolean first = true;
                for (String[] m : ch.getMeta()) {
                    sb.append(first ? "" : "<span class=\"dot\">·</span>").append("<span>").append(esc(m[0]))
                            .append(": <b>").append(esc(m[1])).append("</b></span>");
                    first = false;
                }
                sb.append("</p>\n");
            }
            for (Report.Entry e : ch.getEntries()) {
                switch (e.getType()) {
                    case CAPTION:
                        sb.append("<h3 class=\"caption\">").append(esc(e.getText())).append("</h3>\n");
                        break;
                    case COMMENT:
                        sb.append("<div class=\"code com").append(e.isAttached() ? " att" : "").append("\">");
                        code(e);
                        sb.append("</div>\n");
                        break;
                    case CODE:
                        sb.append("<div class=\"code box\">");
                        code(e);
                        sb.append("</div>\n");
                        break;
                    case NOTE:
                        sb.append("<ul class=\"msgs note\">\n");
                        for (RunRecord.Message m : e.getMessages()) {
                            message(m);
                        }
                        sb.append("</ul>\n");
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
            sb.append("</section>\n");
        }
        if (report.hasSummary()) {
            if (report.isListing()) {
                overview();
            } else {
                summary();
            }
        }
        sb.append("<footer>Oracle_Developer · ").append(esc(report.getTitle())).append(" · erstellt ")
                .append(esc(ReportBuilder.timestamp(report.getExportedAt()))).append("</footer>\n");
        sb.append("</main>\n</body>\n</html>\n");
    }

    private String css() {
        String a = c.accentHex();
        return ":root{--accent:" + a + ";--accent-text:" + PrintColors.hex(c.accentText) + ";--tint:"
                + PrintColors.hex(c.accentTint) + ";--soft:" + PrintColors.hex(c.accentSoft) + ";--gold:"
                + PrintColors.hex(PrintColors.GOLD) + ";--text:#1F2933;--muted:#667381;--line:#D9DEE4;"
                + "--zebra:#F6F8FA;--code:#F3F5F7;--ok:#1E7A4C;--warn:#9A5B00;--err:#B3261E;--errbg:#FCEDEB;"
                + "--dbms:#2C5D8C;--gutter:#E9ECF0;--gw:calc(" + Math.max(2, PdfReport.gutterDigits(report)) + "ch + 14px)}\n"
                + "*{box-sizing:border-box}\n"
                + "html{background:#EEF1F4}\n"
                + "body{margin:0;font:13px/1.45 'Segoe UI',Helvetica,Arial,sans-serif;color:var(--text)}\n"
                + "main{max-width:1120px;margin:24px auto;background:#fff;padding:0 0 28px;"
                + "box-shadow:0 1px 3px rgba(0,0,0,.08),0 8px 24px rgba(0,0,0,.06)}\n"
                + ".band{background:var(--accent);color:#fff;padding:22px 32px 18px;position:relative;"
                + "border-bottom:3px solid var(--gold)}\n"
                + ".band h1{margin:0;font-size:24px;font-weight:700;letter-spacing:.2px}\n"
                + ".band .kind{margin-top:4px;opacity:.82;font-size:12.5px}\n"
                + ".band .date{position:absolute;right:32px;top:22px;opacity:.82;font-size:12px}\n"
                + ".band .waves{position:absolute;right:32px;bottom:14px;width:46px;height:16px}\n"
                + ".meta{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:10px 24px;"
                + "padding:18px 32px 16px;border-bottom:1px solid var(--line);margin:0}\n"
                + ".meta div{min-width:0}\n"
                + ".meta dt{font-size:10px;font-weight:700;letter-spacing:.6px;text-transform:uppercase;color:var(--muted)}\n"
                + ".meta dd{margin:2px 0 0;font-size:13px;overflow-wrap:anywhere}\n"
                + "nav.toc{padding:14px 32px 4px}\n"
                + "nav.toc h2,.summary h2{font-size:15px;color:var(--accent-text);margin:6px 0 8px;"
                + "border-left:3px solid var(--gold);padding-left:9px}\n"
                + "nav.toc ol{margin:0;padding:0;list-style:none;columns:2 360px;column-gap:28px}\n"
                + "nav.toc li{break-inside:avoid;padding:2px 0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}\n"
                + "nav.toc a{color:var(--text);text-decoration:none}\n"
                + "nav.toc a:hover{color:var(--accent)}\n"
                + "nav.toc .n{display:inline-block;min-width:34px;color:var(--muted);font-variant-numeric:tabular-nums}\n"
                + ".chapter{padding:6px 32px 0}\n"
                + ".chapter h2{font-size:17px;color:var(--accent-text);margin:22px 0 2px;border-left:3px solid var(--gold);"
                + "padding-left:10px}\n"
                + ".chmeta{color:var(--muted);font-size:12px;margin:0 0 10px 13px}\n"
                + ".chmeta .dot{margin:0 8px}\n"
                + "h3.caption{font-size:14px;color:var(--accent-text);margin:20px 0 8px;padding-bottom:4px;"
                + "border-bottom:2px solid var(--gold);display:inline-block}\n"
                + ".step{margin:16px 0 22px}\n"
                + ".head{display:flex;align-items:center;gap:10px;margin-bottom:6px}\n"
                + ".nr{background:var(--accent);color:#fff;font-weight:700;font-size:11px;border-radius:5px;"
                + "min-width:24px;padding:2px 7px;text-align:center}\n"
                + ".verb{font-weight:700}\n"
                + ".line{color:var(--muted);font-size:12px}\n"
                + ".state{margin-left:auto;font-size:12px;white-space:nowrap}\n"
                + ".state b::before{content:'';display:inline-block;width:7px;height:7px;border-radius:50%;"
                + "background:currentColor;margin-right:6px;vertical-align:1px}\n"
                + ".state .dur{color:var(--muted);margin-left:10px}\n"
                + ".ok{color:var(--ok)}.err{color:var(--err)}.warn{color:var(--warn)}\n"
                + "pre.sql{margin:0;background:var(--code);border-left:3px solid var(--soft);padding:8px 12px;"
                + "font:12px/1.45 Consolas,'Cascadia Mono','Courier New',monospace;white-space:pre-wrap;"
                + "overflow-wrap:anywhere;color:var(--text)}\n"
                + ".k{color:var(--accent-text);font-weight:700}.s{color:#9C4F00}.d{color:#1E63A8}"
                + ".c{color:#7B8794;font-style:italic}.b{color:#6B3FA0}.v{color:#2E7D32}\n"
                + ".error{margin-top:8px;background:var(--errbg);border-left:3px solid var(--err);padding:8px 12px}\n"
                + ".error .msg{color:var(--err);font-weight:700;white-space:pre-wrap}\n"
                + ".error .where{font-size:12px;margin-top:2px}\n"
                + ".error ul{margin:4px 0 0;padding-left:18px;font-size:12px}\n"
                + ".cap{color:var(--muted);font-size:11.5px;margin:10px 0 4px}\n"
                + ".tw{overflow-x:auto;max-width:100%}\n"
                + "table{border-collapse:collapse;font-size:12px;min-width:40%}\n"
                + "table.full{width:100%}\n"
                + "thead th{background:var(--tint);color:var(--accent-text);text-align:left;font-weight:700;"
                + "padding:5px 8px;border-bottom:1.5px solid var(--accent);white-space:nowrap;position:sticky;top:0}\n"
                + "td{padding:4px 8px;vertical-align:top;max-width:420px;overflow-wrap:anywhere;white-space:pre-wrap}\n"
                + "tbody tr:nth-child(even){background:var(--zebra)}\n"
                + "tbody tr:last-child td{border-bottom:1px solid var(--line)}\n"
                + "th.r,td.r{text-align:right;font-variant-numeric:tabular-nums}\n"
                + "td.null{color:#B0B8C1}\n"
                + "td.nr a{color:inherit}\n"
                + "ul.msgs{list-style:none;margin:8px 0 0;padding:0}\n"
                + "ul.msgs li{position:relative;padding:1px 0 1px 16px;white-space:pre-wrap;overflow-wrap:anywhere}\n"
                + "ul.msgs li::before{content:'';position:absolute;left:2px;top:.62em;width:6px;height:6px;"
                + "background:currentColor;border-radius:1px}\n"
                + "ul.msgs li.mono{font:11.5px/1.4 Consolas,'Courier New',monospace}\n"
                + "ul.msgs .INFO{color:var(--muted)}.OK{color:var(--text)}.OK::before{color:var(--ok)}"
                + ".WARN{color:var(--warn)}.ERROR{color:var(--err)}.DBMS{color:var(--dbms)}\n"
                + "ul.msgs li.OK::before{background:var(--ok)}\n"
                + "ul.note{margin:6px 0 12px}\n"
                + ".summary{padding:10px 32px 0}\n"
                + ".summary .line1{margin:0 0 10px}\n"
                + ".summary table{width:100%}\n"
                + ".summary td.st{font-weight:700;white-space:nowrap}\n"
                + ".code{font:12px/1.5 Consolas,'Cascadia Mono','Courier New',monospace;tab-size:4;-moz-tab-size:4}\n"
                + ".code.box{background:linear-gradient(90deg,var(--gutter) var(--gw),var(--code) var(--gw));"
                + "border-left:3px solid var(--soft);padding:6px 0}\n"
                + ".code .l{display:grid;grid-template-columns:var(--gw) 1fr}\n"
                + ".code .ln{text-align:right;padding-right:8px;color:var(--muted);font-size:11px;"
                + "-webkit-user-select:none;user-select:none}\n"
                + ".code .tx{white-space:pre-wrap;overflow-wrap:anywhere;padding:0 12px 0 10px;color:var(--text)}\n"
                + ".code.com{margin:4px 0 12px;border-left:3px solid transparent}\n"
                + ".code.com.att{margin-bottom:6px}\n"
                + ".code.com .ln{color:#A3ADB8}\n"
                + ".code .c{font-style:normal}\n"
                + ".state .art{color:var(--accent-text)}\n"
                + ".state .art::before{background:var(--soft)}\n"
                + "section.chapter>.code.box{margin:8px 0 22px}\n"
                + "footer{color:var(--muted);font-size:11px;padding:22px 32px 0;border-top:1px solid var(--line);"
                + "margin:26px 32px 0;padding-left:0}\n"
                + "@media print{html{background:#fff}main{box-shadow:none;margin:0;max-width:none}"
                + ".band,thead th,.nr,pre.sql,.code.box,.error,tbody tr:nth-child(even){-webkit-print-color-adjust:exact;"
                + "print-color-adjust:exact}"
                + "thead{display:table-header-group}tr,.head,.code .l{break-inside:avoid}.head,.code.att{break-after:avoid}"
                + ".tw{overflow:visible}td{max-width:none}thead th{position:static}"
                + "@page{size:A4;margin:14mm 12mm 16mm}}\n";
    }

    private void band() {
        String date = ReportBuilder.timestamp(report.getExportedAt());
        sb.append("<header class=\"band\"><h1>").append(esc(report.getTitle())).append("</h1><div class=\"kind\">")
                .append(esc(report.getSubtitle())).append("</div><div class=\"date\">")
                .append(esc(date.substring(0, Math.min(10, date.length())))).append("</div>")
                .append("<svg class=\"waves\" viewBox=\"0 0 46 16\" aria-hidden=\"true\">")
                .append(wave(3, "var(--gold)")).append(wave(8.5f, "rgba(255,255,255,.7)"))
                .append(wave(14, "rgba(255,255,255,.7)")).append("</svg></header>\n");
    }

    private static String wave(float y, String color) {
        StringBuilder p = new StringBuilder("<polyline fill=\"none\" stroke-width=\"1.2\" stroke=\"").append(color)
                .append("\" points=\"");
        for (int k = 0; k <= 8; k++) {
            p.append(k == 0 ? "" : " ").append(PdfDoc.n(k * 5.75f)).append(',').append(PdfDoc.n(k % 2 == 0 ? y : y - 2.2f));
        }
        return p.append("\"/>").toString();
    }

    private void meta() {
        if (report.getMeta().isEmpty()) {
            return;
        }
        sb.append("<dl class=\"meta\">\n");
        for (String[] m : report.getMeta()) {
            sb.append("<div><dt>").append(esc(m[0])).append("</dt><dd>").append(esc(m[1]).replace("\n", "<br>"))
                    .append("</dd></div>\n");
        }
        sb.append("</dl>\n");
    }

    private void toc(boolean several) {
        sb.append("<nav class=\"toc\"><h2>Inhalt</h2><ol>\n");
        for (Report.Entry e : report.statements()) {
            sb.append("<li><a href=\"#").append(esc(e.getId())).append("\"><span class=\"n\">").append(esc(e.getLabel()))
                    .append("</span><span class=\"").append(stateClass(e.getStatus())).append("\">")
                    .append(e.getStatus() == Report.Status.OK ? "" : "● ").append("</span>")
                    .append(esc(PdfReport.firstLine(e.getSql(), 90))).append("</a></li>\n");
        }
        sb.append("</ol></nav>\n");
    }

    private void statement(Report.Entry e) {
        boolean numbered = !e.getLabel().isEmpty();
        sb.append("<article class=\"step\"").append(e.getId().isEmpty() ? "" : " id=\"" + esc(e.getId()) + "\"")
                .append(">\n<div class=\"head\">");
        if (numbered) {
            sb.append("<span class=\"nr\">").append(esc(e.getLabel())).append("</span>");
        }
        String verb = e.getVerb().isEmpty() ? (numbered ? "Anweisung" : e.getSql().isEmpty() ? "Ergebnis" : "Abfrage")
                : e.getVerb();
        sb.append("<span class=\"verb\">").append(esc(verb)).append("</span>");
        if (e.getLine() > 0) {
            sb.append("<span class=\"line\">· Zeile ").append(e.getLine()).append("</span>");
        }
        if (numbered) {
            sb.append("<span class=\"state\"><b class=\"").append(stateClass(e.getStatus())).append("\">")
                    .append(esc(e.getStatus().getLabel())).append("</b>");
            if (e.getMillis() >= 0) {
                sb.append("<span class=\"dur\">").append(esc(ReportBuilder.duration(e.getMillis()))).append("</span>");
            }
            sb.append("</span>");
        }
        sb.append("</div>\n");
        if (!e.getSql().isEmpty()) {
            sb.append("<pre class=\"sql\">");
            sql(e.getSql());
            sb.append("</pre>\n");
        }
        if (e.hasError()) {
            sb.append("<div class=\"error\"><div class=\"msg\">").append(esc(e.getErrorText())).append("</div>");
            if (e.getErrorLine() > 0) {
                sb.append("<div class=\"where\">in Zeile ").append(e.getErrorLine()).append("</div>");
            }
            if (!e.getErrorDetails().isEmpty()) {
                sb.append("<ul>");
                for (String d : e.getErrorDetails()) {
                    sb.append("<li>").append(esc(d)).append("</li>");
                }
                sb.append("</ul>");
            }
            sb.append("</div>\n");
        }
        if (e.getTable() != null) {
            table(e.getTable());
        }
        if (!e.getMessages().isEmpty()) {
            sb.append("<ul class=\"msgs\">\n");
            for (RunRecord.Message m : e.getMessages()) {
                message(m);
            }
            sb.append("</ul>\n");
        }
        sb.append("</article>\n");
    }

    private void sql(String text) {
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        SqlStyle.Kind[] kinds = SqlStyle.classify(t);
        for (SqlStyle.Run r : SqlStyle.runs(t, kinds, 0, t.length())) {
            String cls = sqlClass(r.getKind());
            if (cls == null) {
                sb.append(esc(r.getText()));
            } else {
                sb.append("<span class=\"").append(cls).append("\">").append(esc(r.getText())).append("</span>");
            }
        }
    }

    private static String sqlClass(SqlStyle.Kind k) {
        switch (k) {
            case KEYWORD:
                return "k";
            case STRING:
                return "s";
            case NUMBER:
                return "d";
            case COMMENT:
                return "c";
            case BUILTIN:
                return "b";
            case BIND:
                return "v";
            default:
                return null;
        }
    }

    private void table(Report.Table t) {
        sb.append("<div class=\"cap\">Ergebnis · ").append(ReportBuilder.count(t.getAvailable()))
                .append(t.getAvailable() == 1 ? " Zeile" : " Zeilen").append(" · ").append(t.getColumns().size())
                .append(t.getColumns().size() == 1 ? " Spalte" : " Spalten");
        if (t.isShortened()) {
            sb.append(" · im Bericht die ersten ").append(ReportBuilder.count(t.getRows().size()));
        }
        if (t.hasMore()) {
            sb.append(" · weitere Zeilen in der Datenbank nicht geladen");
        }
        sb.append("</div>\n");
        if (t.getColumns().isEmpty()) {
            return;
        }
        sb.append("<div class=\"tw\"><table").append(t.getColumns().size() > 4 ? " class=\"full\"" : "")
                .append("><thead><tr>");
        for (int k = 0; k < t.getColumns().size(); k++) {
            sb.append("<th").append(t.isNumeric(k) ? " class=\"r\"" : "").append(" title=\"")
                    .append(esc(t.getTypes().get(k))).append("\">").append(esc(t.getColumns().get(k))).append("</th>");
        }
        sb.append("</tr></thead>\n<tbody>\n");
        List<String[]> rows = t.getRows();
        for (int r = 0; r < rows.size(); r++) {
            sb.append("<tr>");
            String[] row = rows.get(r);
            for (int k = 0; k < t.getColumns().size(); k++) {
                String v = k < row.length ? row[k] : null;
                boolean right = t.isNumeric(k) || t.isNumber(r, k);
                if (v == null) {
                    sb.append("<td class=\"null").append(right ? " r" : "").append("\"></td>");
                } else {
                    sb.append(right ? "<td class=\"r\">" : "<td>").append(esc(v)).append("</td>");
                }
            }
            sb.append("</tr>\n");
        }
        if (rows.isEmpty()) {
            sb.append("<tr><td colspan=\"").append(t.getColumns().size()).append("\" class=\"null\">keine Zeilen</td></tr>\n");
        }
        sb.append("</tbody></table></div>\n");
    }

    private void message(RunRecord.Message m) {
        RunListener.Tone t = m.getTone();
        boolean mono = t == RunListener.Tone.DBMS || t == RunListener.Tone.ECHO || t == RunListener.Tone.TABLE;
        sb.append("<li class=\"").append(t.name()).append(mono ? " mono" : "").append("\">").append(esc(m.getText()))
                .append("</li>\n");
    }

    // ------------------------------------------------------------------ Listing

    private void listingStatement(Report.Entry e) {
        sb.append("<article class=\"step\" id=\"").append(esc(e.getId())).append("\">\n<div class=\"head\">")
                .append("<span class=\"nr\">").append(esc(e.getLabel())).append("</span>")
                .append("<span class=\"verb\">").append(esc(e.getVerb())).append("</span>")
                .append("<span class=\"line\">· Zeile ").append(e.getLine()).append("</span>")
                .append("<span class=\"state\"><b class=\"art\">").append(esc(e.getArt())).append("</b>")
                .append("<span class=\"dur\">").append(ReportBuilder.count(e.getLines()))
                .append(e.getLines() == 1 ? " Zeile" : " Zeilen").append("</span></span></div>\n")
                .append("<div class=\"code box\">");
        code(e);
        sb.append("</div>\n</article>\n");
    }

    /** Zeilen mit echter Nummer und Färbung; Umbruch übernimmt der Browser (Nummer bleibt vorn). */
    private void code(Report.Entry e) {
        String t = e.getSql() == null ? "" : e.getSql();
        SqlStyle.Kind[] kinds = e.getKinds() != null && e.getKinds().length >= t.length() ? e.getKinds()
                : SqlStyle.classify(t);
        int pos = 0;
        int number = Math.max(1, e.getLine());
        for (String line : t.split("\n", -1)) {
            sb.append("<div class=\"l\"><span class=\"ln\">").append(number).append("</span><span class=\"tx\">");
            int end = pos + line.length();
            for (SqlStyle.Run r : SqlStyle.runs(t, kinds, pos, end)) {
                String cls = sqlClass(r.getKind());
                if (cls == null) {
                    sb.append(esc(r.getText()));
                } else {
                    sb.append("<span class=\"").append(cls).append("\">").append(esc(r.getText())).append("</span>");
                }
            }
            if (line.isEmpty()) {
                sb.append(' ');
            }
            sb.append("</span></div>");
            pos = end + 1;
            number++;
        }
    }

    private void overview() {
        sb.append("<section class=\"summary\" id=\"uebersicht\"><h2>").append(esc(report.getOverviewTitle()))
                .append("</h2><p class=\"line1\">").append(esc(report.summaryLine()))
                .append("</p>\n<div class=\"tw\"><table><thead><tr>")
                .append("<th class=\"r\">Nr</th><th class=\"r\">Zeile</th><th>Art</th><th>Anweisung</th>")
                .append("</tr></thead>\n<tbody>\n");
        for (Report.Entry e : report.statements()) {
            sb.append("<tr><td class=\"r nr\"><a href=\"#").append(esc(e.getId())).append("\">").append(esc(e.getLabel()))
                    .append("</a></td><td class=\"r\">").append(e.getLine()).append("</td><td>").append(esc(e.getArt()))
                    .append("</td><td><a href=\"#").append(esc(e.getId()))
                    .append("\" style=\"color:inherit;text-decoration:none\">")
                    .append(esc(PdfReport.firstLine(e.getSql(), 160))).append("</a></td></tr>\n");
        }
        sb.append("</tbody></table></div></section>\n");
    }

    private void summary() {
        sb.append("<section class=\"summary\" id=\"zusammenfassung\"><h2>Zusammenfassung</h2><p class=\"line1\">")
                .append(esc(report.summaryLine())).append("</p>\n<div class=\"tw\"><table><thead><tr>")
                .append("<th class=\"r\">Nr</th><th class=\"r\">Zeile</th><th>Anweisung</th><th>Ergebnis</th>")
                .append("<th class=\"r\">Dauer</th><th>Status</th></tr></thead>\n<tbody>\n");
        for (Report.Entry e : report.statements()) {
            sb.append("<tr><td class=\"r nr\"><a href=\"#").append(esc(e.getId())).append("\">").append(esc(e.getLabel()))
                    .append("</a></td><td class=\"r\">").append(e.getLine() > 0 ? String.valueOf(e.getLine()) : "")
                    .append("</td><td><a href=\"#").append(esc(e.getId())).append("\" style=\"color:inherit;text-decoration:none\">")
                    .append(esc(PdfReport.firstLine(e.getSql(), 160))).append("</a></td><td>").append(esc(e.getOutcome()))
                    .append("</td><td class=\"r\">").append(e.getMillis() >= 0 ? esc(ReportBuilder.duration(e.getMillis())) : "")
                    .append("</td><td class=\"st ").append(stateClass(e.getStatus())).append("\">")
                    .append(esc(e.getStatus().getLabel())).append("</td></tr>\n");
        }
        sb.append("</tbody></table></div></section>\n");
    }

    private static String stateClass(Report.Status s) {
        switch (s) {
            case ERROR:
                return "err";
            case CANCELLED:
            case OPEN:
                return "warn";
            default:
                return "ok";
        }
    }

    /** Maskiert für HTML (Text und Attribute). */
    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&#39;");
                    break;
                default:
                    if (ch < 32 && ch != '\n' && ch != '\t') {
                        out.append(' ');
                    } else {
                        out.append(ch);
                    }
            }
        }
        return out.toString();
    }
}
