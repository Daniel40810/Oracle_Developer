package com.dan.oradev.report;

import java.awt.Color;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Ein schlanker Schreiber für Excel-Arbeitsmappen (.xlsx, Office Open XML) ohne
 * Fremdbibliothek: ein ZIP-Archiv mit den XML-Teilen der Mappe. Er kennt, was
 * ein Bericht braucht – Text, Zahlen, Datum, feste Zellformate, Spaltenbreiten,
 * fixierte Kopfzeile, Autofilter, Verweise zwischen Blättern, Druck auf
 * Seitenbreite mit wiederholter Kopfzeile. Große Tabellen werden beim Schreiben
 * aus ihrer Quelle gelesen, nicht vorher in Zellen kopiert.
 */
public final class XlsxWriter {

    /** So viele Zeilen hat ein Blatt höchstens. */
    public static final int MAX_ROWS = 1048576;
    /** So viele Zeichen fasst eine Zelle höchstens. */
    public static final int MAX_TEXT = 32767;
    /** Mehr gültige Stellen hält Excel nicht; längere Zahlen kommen als Text. */
    public static final int MAX_DIGITS = 15;

    /** Zellformate; die Reihenfolge ist die der Formate in {@code styles.xml}. */
    public enum Style {
        NONE, HEADER, TITLE, LABEL, DATE, DATETIME, DATETIME_MS, INTEGER, SECONDS, LINK, OK, ERROR, WARN, WRAP, CODE,
        TEXT_RIGHT, BOLD, CENTER, INTEGER_CENTER, STATUS_OK, STATUS_ERROR, STATUS_WARN, HEADER_RIGHT
    }

    /** Ein Zellwert. */
    public static final class Value {
        final boolean number;
        final String text;
        final Style style;

        private Value(boolean number, String text, Style style) {
            this.number = number;
            this.text = text;
            this.style = style == null ? Style.NONE : style;
        }

        /** Text (auf {@link #MAX_TEXT} Zeichen gekürzt). */
        public static Value text(String text, Style style) {
            return new Value(false, clip(text), style);
        }

        /** Zahl in Excel-Schreibweise (z. B. {@code -7.25}, {@code 1.5E10}). */
        public static Value number(String plain, Style style) {
            return new Value(true, plain, style);
        }

        public boolean isNumber() { return number; }
        public String getText() { return text; }
        public Style getStyle() { return style; }
    }

    /** Eine Tabelle, die erst beim Schreiben gelesen wird. */
    public interface RowSource {
        int rows();

        int columns();

        /** Wert der Zelle oder {@code null} für leer. */
        Value value(int row, int column);
    }

    /** Ein Blatt. */
    public final class Sheet {
        private final String name;
        private final List<Value[]> rows = new ArrayList<Value[]>();
        private final List<int[]> linkCells = new ArrayList<int[]>();
        private final List<String> linkTargets = new ArrayList<String>();
        private RowSource source;
        private double[] widths;
        private int freezeRows;
        private int filterRow;
        private int filterLastCol = -1;
        private int filterLastRow = -1;
        private int printTitleRow;
        private boolean landscape;
        private Color tab;

        Sheet(String name) {
            this.name = name;
        }

        public String getName() { return name; }

        /** Hängt eine Zeile mit festen Werten an; liefert ihre Nummer (ab 1). */
        public int addRow(Value... values) {
            rows.add(values == null ? new Value[0] : values);
            return rows.size();
        }

        /** Nummer der nächsten freien Zeile (ab 1). */
        public int nextRow() {
            return rows.size() + 1;
        }

        /** Tabelle, die nach den festen Zeilen folgt. */
        public void setSource(RowSource source) {
            this.source = source;
        }

        /** Spaltenbreiten in Zeichen. */
        public void setWidths(double... widths) {
            this.widths = widths == null ? null : widths.clone();
        }

        /** Oberste Zeilen fixieren. */
        public void setFreezeRows(int rows) {
            this.freezeRows = rows;
        }

        /**
         * Autofilter ab der Kopfzeile {@code headerRow} bis zur letzten Zeile (oder {@code lastRow}, wenn &gt; 0)
         * über die Spalten 1 bis {@code lastColumn}.
         */
        public void setAutoFilter(int headerRow, int lastColumn, int lastRow) {
            this.filterRow = headerRow;
            this.filterLastCol = lastColumn;
            this.filterLastRow = lastRow;
        }

        /** Diese Zeile wird beim Drucken auf jeder Seite wiederholt. */
        public void setPrintTitleRow(int row) {
            this.printTitleRow = row;
        }

        /** Querformat beim Drucken. */
        public void setLandscape(boolean landscape) {
            this.landscape = landscape;
        }

        public void setTabColor(Color color) {
            this.tab = color;
        }

        /** Verweis von einer Zelle (Zeile und Spalte ab 1) auf ein anderes Blatt. */
        public void link(int row, int column, String targetSheet) {
            linkCells.add(new int[] {row, column});
            linkTargets.add(targetSheet);
        }

        int lastRow() {
            return rows.size() + (source == null ? 0 : source.rows());
        }

        int lastColumn() {
            int n = source == null ? 0 : source.columns();
            for (Value[] r : rows) {
                n = Math.max(n, r.length);
            }
            return Math.max(1, n);
        }

        boolean hasFilter() {
            return filterRow > 0 && filterLastCol > 0;
        }

        String filterRange() {
            int last = Math.min(MAX_ROWS, filterLastRow > 0 ? filterLastRow : lastRow());
            return "$A$" + filterRow + ":$" + column(filterLastCol) + "$" + Math.max(filterRow, last);
        }
    }

    private final List<Sheet> sheets = new ArrayList<Sheet>();
    private final Set<String> names = new HashSet<String>();
    private final PrintColors colors;
    private String title = "";
    private String footer = "";
    private Date created = new Date();

    public XlsxWriter(PrintColors colors) {
        this.colors = colors == null ? PrintColors.of(null) : colors;
    }

    /** Titel der Mappe (Dokumenteigenschaften) und Text links in der Fußzeile beim Drucken. */
    public void setInfo(String title, String footer, Date created) {
        this.title = title == null ? "" : title;
        this.footer = footer == null ? "" : footer;
        this.created = created == null ? new Date() : created;
    }

    /** Neues Blatt; der Name wird für Excel bereinigt und eindeutig gemacht. */
    public Sheet addSheet(String wanted) {
        String n = sheetName(wanted, names);
        names.add(n.toLowerCase(Locale.ROOT));
        Sheet s = new Sheet(n);
        sheets.add(s);
        return s;
    }

    public List<Sheet> getSheets() {
        return sheets;
    }

    // ------------------------------------------------------------------ Schreiben

    /** Schreibt die Mappe; der Strom bleibt offen. */
    public void write(OutputStream target) throws IOException {
        if (sheets.isEmpty()) {
            addSheet("Blatt");
        }
        ZipOutputStream zip = new ZipOutputStream(target, StandardCharsets.UTF_8);
        zip.setLevel(6);
        Writer w = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8), 1 << 16);
        put(zip, w, "[Content_Types].xml", contentTypes());
        put(zip, w, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>"
                + "</Relationships>");
        put(zip, w, "docProps/core.xml", core());
        put(zip, w, "docProps/app.xml", app());
        put(zip, w, "xl/workbook.xml", workbook());
        put(zip, w, "xl/_rels/workbook.xml.rels", workbookRels());
        put(zip, w, "xl/styles.xml", styles());
        for (int i = 0; i < sheets.size(); i++) {
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + (i + 1) + ".xml"));
            writeSheet(w, sheets.get(i), i == 0);
            w.flush();
            zip.closeEntry();
        }
        zip.finish();
        zip.flush();
    }

    private static void put(ZipOutputStream zip, Writer w, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        w.write(content);
        w.flush();
        zip.closeEntry();
    }

    private String contentTypes() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                + "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>");
        for (int i = 0; i < sheets.size(); i++) {
            sb.append("<Override PartName=\"/xl/worksheets/sheet").append(i + 1)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        return sb.append("</Types>").toString();
    }

    private String core() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String d = f.format(created);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\""
                + " xmlns:dcmitype=\"http://purl.org/dc/dcmitype/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + "<dc:title>" + esc(title) + "</dc:title><dc:creator>Oracle_Developer</dc:creator>"
                + "<dcterms:created xsi:type=\"dcterms:W3CDTF\">" + d + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + d + "</dcterms:modified>"
                + "</cp:coreProperties>";
    }

    private String app() {
        StringBuilder titles = new StringBuilder();
        for (Sheet s : sheets) {
            titles.append("<vt:lpstr>").append(esc(s.name)).append("</vt:lpstr>");
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\""
                + " xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\">"
                + "<Application>Oracle_Developer</Application><DocSecurity>0</DocSecurity><ScaleCrop>false</ScaleCrop>"
                + "<HeadingPairs><vt:vector size=\"2\" baseType=\"variant\"><vt:variant><vt:lpstr>Arbeitsblätter</vt:lpstr>"
                + "</vt:variant><vt:variant><vt:i4>" + sheets.size() + "</vt:i4></vt:variant></vt:vector></HeadingPairs>"
                + "<TitlesOfParts><vt:vector size=\"" + sheets.size() + "\" baseType=\"lpstr\">" + titles
                + "</vt:vector></TitlesOfParts></Properties>";
    }

    private String workbook() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<workbookPr date1904=\"false\"/><bookViews><workbookView activeTab=\"0\"/></bookViews><sheets>");
        for (int i = 0; i < sheets.size(); i++) {
            sb.append("<sheet name=\"").append(esc(sheets.get(i).name)).append("\" sheetId=\"").append(i + 1)
                    .append("\" r:id=\"rId").append(i + 1).append("\"/>");
        }
        sb.append("</sheets>");
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < sheets.size(); i++) {
            Sheet s = sheets.get(i);
            if (s.hasFilter()) {
                names.append("<definedName name=\"_xlnm._FilterDatabase\" localSheetId=\"").append(i)
                        .append("\" hidden=\"1\">").append(esc(quoted(s.name))).append('!').append(s.filterRange())
                        .append("</definedName>");
            }
            if (s.printTitleRow > 0) {
                names.append("<definedName name=\"_xlnm.Print_Titles\" localSheetId=\"").append(i).append("\">")
                        .append(esc(quoted(s.name))).append("!$").append(s.printTitleRow).append(":$")
                        .append(s.printTitleRow).append("</definedName>");
            }
        }
        if (names.length() > 0) {
            sb.append("<definedNames>").append(names).append("</definedNames>");
        }
        return sb.append("</workbook>").toString();
    }

    private String workbookRels() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        for (int i = 0; i < sheets.size(); i++) {
            sb.append("<Relationship Id=\"rId").append(i + 1)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                    .append(i + 1).append(".xml\"/>");
        }
        sb.append("<Relationship Id=\"rId").append(sheets.size() + 1)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
        return sb.append("</Relationships>").toString();
    }

    /** Formate in der Reihenfolge von {@link Style}. */
    private String styles() {
        String accent = argb(colors.accent);
        String accentText = argb(colors.accentText);
        String tint = argb(colors.accentTint);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<numFmts count=\"4\">"
                + "<numFmt numFmtId=\"164\" formatCode=\"dd.mm.yyyy\"/>"
                + "<numFmt numFmtId=\"165\" formatCode=\"dd.mm.yyyy hh:mm:ss\"/>"
                + "<numFmt numFmtId=\"166\" formatCode=\"dd.mm.yyyy hh:mm:ss.000\"/>"
                + "<numFmt numFmtId=\"167\" formatCode=\"0.00\"/>"
                + "</numFmts>"
                + "<fonts count=\"10\">"
                + font(false, false, 11, "FF1F2933", "Calibri")      // 0 normal
                + font(true, false, 11, accentText, "Calibri")        // 1 Kopf
                + font(true, false, 16, accent, "Calibri")            // 2 Titel
                + font(false, false, 10, "FF667381", "Calibri")      // 3 Beschriftung
                + font(false, true, 11, "FF1E63A8", "Calibri")       // 4 Verweis
                + font(true, false, 11, "FF1E7A4C", "Calibri")       // 5 OK
                + font(true, false, 11, "FFB3261E", "Calibri")       // 6 Fehler
                + font(true, false, 11, "FF9A5B00", "Calibri")       // 7 Warnung
                + font(false, false, 10, "FF1F2933", "Consolas")     // 8 Code
                + font(true, false, 11, "FF1F2933", "Calibri")       // 9 fett
                + "</fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"" + tint + "\"/><bgColor indexed=\"64\"/></patternFill></fill>"
                + "</fills>"
                + "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>"
                + "<border><left/><right/><top/><bottom style=\"medium\"><color rgb=\"" + accent + "\"/></bottom><diagonal/></border>"
                + "</borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\">"
                + "<alignment vertical=\"top\"/></xf></cellStyleXfs>"
                + "<cellXfs count=\"" + Style.values().length + "\">"
                + xf(0, 0, 0, 0, null, false, 0)          // NONE
                + xf(0, 1, 2, 1, null, true, 0)           // HEADER (senkrecht mittig, s. u.)
                + xf(0, 2, 0, 0, null, false, 0)          // TITLE
                + xf(0, 3, 0, 0, null, false, 0)          // LABEL
                + xf(164, 0, 0, 0, null, false, 0)        // DATE
                + xf(165, 0, 0, 0, null, false, 0)        // DATETIME
                + xf(166, 0, 0, 0, null, false, 0)        // DATETIME_MS
                + xf(1, 0, 0, 0, null, false, 0)          // INTEGER
                + xf(167, 0, 0, 0, null, false, 0)        // SECONDS
                + xf(0, 4, 0, 0, "left", false, 1)        // LINK
                + xf(0, 5, 0, 0, null, false, 0)          // OK
                + xf(0, 6, 0, 0, null, true, 0)           // ERROR
                + xf(0, 7, 0, 0, null, true, 0)           // WARN
                + xf(0, 0, 0, 0, null, true, 0)           // WRAP
                + xf(0, 8, 0, 0, null, true, 0)           // CODE
                + xf(0, 0, 0, 0, "right", false, 0)       // TEXT_RIGHT
                + xf(0, 9, 0, 0, null, false, 0)          // BOLD
                + xf(0, 0, 0, 0, "center", false, 0)      // CENTER
                + xf(1, 0, 0, 0, "center", false, 0)      // INTEGER_CENTER
                + xf(0, 5, 0, 0, "center", false, 0)      // STATUS_OK
                + xf(0, 6, 0, 0, "center", false, 0)      // STATUS_ERROR
                + xf(0, 7, 0, 0, "center", false, 0)      // STATUS_WARN
                + xf(0, 1, 2, 1, "right", true, 0)        // HEADER_RIGHT
                + "</cellXfs>"
                + "<cellStyles count=\"1\"><cellStyle name=\"Standard\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                + "</styleSheet>";
    }

    private static String font(boolean bold, boolean underline, int size, String argb, String name) {
        return "<font>" + (bold ? "<b/>" : "") + (underline ? "<u/>" : "") + "<sz val=\"" + size + "\"/><color rgb=\""
                + argb + "\"/><name val=\"" + name + "\"/><family val=\"" + ("Consolas".equals(name) ? 3 : 2) + "\"/></font>";
    }

    /** Ein Zellformat; alle stehen oben in der Zelle, der Tabellenkopf mittig. */
    private static String xf(int numFmt, int font, int fill, int border, String horizontal, boolean wrap, int indent) {
        StringBuilder sb = new StringBuilder("<xf numFmtId=\"").append(numFmt).append("\" fontId=\"").append(font)
                .append("\" fillId=\"").append(fill).append("\" borderId=\"").append(border).append("\" xfId=\"0\"");
        if (numFmt != 0) {
            sb.append(" applyNumberFormat=\"1\"");
        }
        if (font != 0) {
            sb.append(" applyFont=\"1\"");
        }
        if (fill != 0) {
            sb.append(" applyFill=\"1\"");
        }
        if (border != 0) {
            sb.append(" applyBorder=\"1\"");
        }
        sb.append(" applyAlignment=\"1\"><alignment");
        if (horizontal != null) {
            sb.append(" horizontal=\"").append(horizontal).append('"');
        }
        sb.append(" vertical=\"").append(fill != 0 ? "center" : "top").append('"');
        if (wrap) {
            sb.append(" wrapText=\"1\"");
        }
        if (indent > 0) {
            sb.append(" indent=\"").append(indent).append('"');
        }
        return sb.append("/></xf>").toString();
    }

    private void writeSheet(Writer w, Sheet s, boolean first) throws IOException {
        int lastRow = Math.max(1, Math.min(MAX_ROWS, s.lastRow()));
        int lastCol = s.lastColumn();
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">");
        w.write("<sheetPr>");
        if (s.tab != null) {
            w.write("<tabColor rgb=\"" + argb(s.tab) + "\"/>");
        }
        w.write("<pageSetUpPr fitToPage=\"1\"/></sheetPr>");
        w.write("<dimension ref=\"A1:" + column(lastCol) + lastRow + "\"/>");
        w.write("<sheetViews><sheetView workbookViewId=\"0\"" + (first ? " tabSelected=\"1\"" : "") + ">");
        if (s.freezeRows > 0) {
            String tl = "A" + (s.freezeRows + 1);
            w.write("<pane ySplit=\"" + s.freezeRows + "\" topLeftCell=\"" + tl
                    + "\" activePane=\"bottomLeft\" state=\"frozen\"/><selection pane=\"bottomLeft\" activeCell=\"" + tl
                    + "\" sqref=\"" + tl + "\"/>");
        }
        w.write("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/>");
        if (s.widths != null && s.widths.length > 0) {
            w.write("<cols>");
            for (int i = 0; i < s.widths.length; i++) {
                double wd = Math.max(2, Math.min(255, s.widths[i]));
                w.write("<col min=\"" + (i + 1) + "\" max=\"" + (i + 1) + "\" width=\""
                        + String.format(Locale.ROOT, "%.2f", wd) + "\" customWidth=\"1\"/>");
            }
            w.write("</cols>");
        }
        w.write("<sheetData>");
        int r = 0;
        for (Value[] row : s.rows) {
            r++;
            writeRow(w, r, row);
        }
        if (s.source != null) {
            int cols = s.source.columns();
            Value[] buf = new Value[cols];
            int n = Math.min(s.source.rows(), MAX_ROWS - r);
            for (int i = 0; i < n; i++) {
                for (int k = 0; k < cols; k++) {
                    buf[k] = s.source.value(i, k);
                }
                r++;
                writeRow(w, r, buf);
            }
        }
        w.write("</sheetData>");
        if (s.hasFilter()) {
            w.write("<autoFilter ref=\"" + s.filterRange().replace("$", "") + "\"/>");
        }
        if (!s.linkCells.isEmpty()) {
            w.write("<hyperlinks>");
            for (int i = 0; i < s.linkCells.size(); i++) {
                int[] c = s.linkCells.get(i);
                w.write("<hyperlink ref=\"" + column(c[1]) + c[0] + "\" location=\""
                        + esc(quoted(s.linkTargets.get(i)) + "!A1") + "\" display=\"" + esc(s.linkTargets.get(i)) + "\"/>");
            }
            w.write("</hyperlinks>");
        }
        w.write("<pageMargins left=\"0.5\" right=\"0.5\" top=\"0.6\" bottom=\"0.7\" header=\"0.3\" footer=\"0.3\"/>");
        w.write("<pageSetup paperSize=\"9\" orientation=\"" + (s.landscape ? "landscape" : "portrait")
                + "\" fitToWidth=\"1\" fitToHeight=\"0\"/>");
        String left = (footer.length() > 180 ? footer.substring(0, 179) + "\u2026" : footer).replace("&", "&&");
        if (!left.isEmpty() && Character.isDigit(left.charAt(0))) {
            left = " " + left; // sonst läse Excel die Ziffern als Schriftgröße hinter „&8“
        }
        w.write("<headerFooter><oddFooter>" + esc("&L&8" + left + "&R&8Seite &P von &N") + "</oddFooter></headerFooter>");
        w.write("</worksheet>");
    }

    private static void writeRow(Writer w, int r, Value[] row) throws IOException {
        boolean any = false;
        for (Value v : row) {
            if (v != null) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        StringBuilder sb = new StringBuilder(64 + row.length * 24);
        sb.append("<row r=\"").append(r).append("\">");
        for (int k = 0; k < row.length; k++) {
            Value v = row[k];
            if (v == null) {
                continue;
            }
            sb.append("<c r=\"").append(column(k + 1)).append(r).append('"');
            if (v.style != Style.NONE) {
                sb.append(" s=\"").append(v.style.ordinal()).append('"');
            }
            if (v.number) {
                sb.append("><v>").append(v.text).append("</v></c>");
            } else {
                sb.append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(esc(v.text)).append("</t></is></c>");
            }
        }
        sb.append("</row>");
        w.write(sb.toString());
    }

    // ------------------------------------------------------------------ Hilfen

    /** Spaltenbuchstaben zur Nummer ab 1: 1 → A, 27 → AA, 16384 → XFD. */
    public static String column(int n) {
        StringBuilder sb = new StringBuilder();
        int x = n;
        while (x > 0) {
            int m = (x - 1) % 26;
            sb.insert(0, (char) ('A' + m));
            x = (x - 1) / 26;
        }
        return sb.toString();
    }

    /**
     * Blattname für Excel: ohne {@code [ ] : * ? / \}, höchstens 31 Zeichen, nicht leer, nicht mit Hochkomma am
     * Rand, eindeutig (ohne Groß-/Kleinschreibung) – sonst mit „ (2)“ usw.
     */
    public static String sheetName(String wanted, Set<String> taken) {
        String n = wanted == null ? "" : wanted.replaceAll("[\\[\\]:*?/\\\\]", "_").replaceAll("\\p{Cntrl}", " ").trim();
        while (n.startsWith("'")) {
            n = n.substring(1);
        }
        while (n.endsWith("'")) {
            n = n.substring(0, n.length() - 1);
        }
        if (n.isEmpty()) {
            n = "Blatt";
        }
        if (n.length() > 31) {
            n = n.substring(0, 31).trim();
        }
        String base = n;
        int k = 2;
        while (taken != null && taken.contains(n.toLowerCase(Locale.ROOT))) {
            String suffix = " (" + k++ + ")";
            n = (base.length() + suffix.length() > 31 ? base.substring(0, 31 - suffix.length()) : base) + suffix;
        }
        return n;
    }

    /** Blattname in Formeln: in Hochkommas, Hochkommas verdoppelt. */
    static String quoted(String sheet) {
        return "'" + sheet.replace("'", "''") + "'";
    }

    private static final Pattern DATE = Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})(?:[ T](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?)?$");

    /**
     * Excel-Zahl eines Zeitpunkts aus „yyyy-MM-dd[ HH:mm:ss[.SSS]]“ oder {@code null}, wenn der Text kein solcher
     * Zeitpunkt ist oder vor dem 1.3.1900 liegt (davor zählt Excel wegen des falschen Schalttags 1900 anders).
     */
    public static String dateSerial(String text) {
        if (text == null) {
            return null;
        }
        Matcher m = DATE.matcher(text.trim());
        if (!m.matches()) {
            return null;
        }
        try {
            LocalDate d = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
            if (d.isBefore(LocalDate.of(1900, 3, 1))) {
                return null;
            }
            long days = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), d);
            if (m.group(4) == null) {
                return Long.toString(days);
            }
            int h = Integer.parseInt(m.group(4));
            int mi = Integer.parseInt(m.group(5));
            int sec = m.group(6) == null ? 0 : Integer.parseInt(m.group(6));
            String frac = m.group(7) == null ? "" : m.group(7);
            LocalDateTime t = d.atTime(h, mi, sec);
            long nanos = frac.isEmpty() ? 0 : Long.parseLong((frac + "000000000").substring(0, 9));
            BigDecimal dayPart = BigDecimal.valueOf(t.toLocalTime().toSecondOfDay()).multiply(BigDecimal.valueOf(1000000000L))
                    .add(BigDecimal.valueOf(nanos)).divide(BigDecimal.valueOf(86400L * 1000000000L), 12, java.math.RoundingMode.HALF_UP);
            return BigDecimal.valueOf(days).add(dayPart).stripTrailingZeros().toPlainString();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** {@code true}, wenn der Zeitpunkt eine Uhrzeit hat; {@code 2}, wenn auch Millisekunden. */
    public static int timePart(String text) {
        Matcher m = text == null ? null : DATE.matcher(text.trim());
        if (m == null || !m.matches() || m.group(4) == null) {
            return 0;
        }
        return m.group(7) != null && !m.group(7).replace("0", "").isEmpty() ? 2 : 1;
    }

    /**
     * Zahl in Excel-Schreibweise oder {@code null}, wenn Excel sie nicht genau halten kann (mehr als 15 gültige
     * Stellen, Unendlich, NaN) oder der Text keine Zahl ist.
     */
    public static String numberText(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }
        try {
            BigDecimal bd = new BigDecimal(t);
            BigDecimal st = bd.signum() == 0 ? BigDecimal.ZERO : bd.stripTrailingZeros();
            if (st.precision() > MAX_DIGITS) {
                return null;
            }
            if (Math.abs(st.scale()) > 300) {
                return null;
            }
            String plain = st.toPlainString();
            return plain.length() <= 30 ? plain : st.toString().replace("E+", "E");
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** {@code true}, wenn die Zahl ganzzahlig ist (für das Format „0“ statt „Standard“). */
    public static boolean isInteger(String plain) {
        return plain != null && plain.indexOf('.') < 0 && plain.indexOf('E') < 0 && plain.indexOf('e') < 0;
    }

    private static String clip(String text) {
        String t = text == null ? "" : text;
        if (t.length() > MAX_TEXT) {
            t = t.substring(0, MAX_TEXT - 1) + "…";
        }
        return t;
    }

    /** Maskiert für XML und lässt Zeichen weg, die XML 1.0 nicht erlaubt. */
    static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                default:
                    if (c == '\t' || c == '\n' || c == '\r') {
                        sb.append(c);
                    } else if (c < 0x20 || c == 0xFFFE || c == 0xFFFF) {
                        continue;
                    } else if (Character.isHighSurrogate(c)) {
                        if (i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                            sb.append(c).append(s.charAt(++i));
                        }
                    } else if (Character.isLowSurrogate(c)) {
                        continue;
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static String argb(Color c) {
        return String.format(Locale.ROOT, "FF%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }
}
