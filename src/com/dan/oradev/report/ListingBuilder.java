package com.dan.oradev.report;

import com.dan.oradev.ps.PsTokenizer;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Baut aus dem Text eines Worksheets (oder PowerShell-Skripts) einen
 * {@link Report} im Listing-Aufbau: Kopfangaben, je Anweisung ein Eintrag mit
 * Nummer, Art und Zeile, Kommentare an ihrer Stelle, PROMPT als
 * Zwischenüberschrift; im PowerShell-Skript werden {@code #region}-Abschnitte zu
 * Überschriften. Die Färbung kommt aus dem Tokenizer des Editors und wird über
 * den ganzen Text bestimmt, damit Kommentare und Zeichenketten über mehrere
 * Zeilen richtig bleiben. Nichts davon braucht die Datenbank.
 */
public final class ListingBuilder {

    /** Sprache des Textes. */
    public enum Language {
        SQL("Worksheet", "ganzes Worksheet"),
        POWERSHELL("PowerShell-Skript", "ganzes Skript");

        private final String kind;
        private final String whole;

        Language(String kind, String whole) {
            this.kind = kind;
            this.whole = whole;
        }

        /** Art des Berichts: „Worksheet“, „PowerShell-Skript“. */
        public String getKind() { return kind; }

        /** Umfang ohne Markierung: „ganzes Worksheet“. */
        public String getWhole() { return whole; }
    }

    /** Was exportiert wird: Text samt Angaben zum Worksheet. */
    public static final class Source {
        private final Language language;
        private final String name;
        private final String text;
        private File file;
        private boolean dirty;
        private String connection = "";
        private String charset = "";
        private int selStart;
        private int selEnd;

        public Source(Language language, String name, String text) {
            this.language = language == null ? Language.SQL : language;
            this.name = name == null ? "" : name;
            this.text = normalize(text);
        }

        public Source file(File f) {
            this.file = f;
            return this;
        }

        public Source dirty(boolean d) {
            this.dirty = d;
            return this;
        }

        /** Verbindung als Text („Profil · BENUTZER@DIENST“), leer ohne Verbindung. */
        public Source connection(String c) {
            this.connection = c == null ? "" : c.trim();
            return this;
        }

        /** Kodierung der Datei als Text, z. B. „UTF-8“. */
        public Source charset(String c) {
            this.charset = c == null ? "" : c;
            return this;
        }

        /** Markierung im Editor (Zeichen, ausschließendes Ende). */
        public Source selection(int start, int end) {
            int a = Math.max(0, Math.min(text.length(), Math.min(start, end)));
            int b = Math.max(0, Math.min(text.length(), Math.max(start, end)));
            this.selStart = a;
            this.selEnd = b;
            return this;
        }

        public Language getLanguage() { return language; }
        public String getName() { return name; }
        public String getText() { return text; }
        public File getFile() { return file; }
        public boolean isDirty() { return dirty; }
        public String getConnection() { return connection; }
        public String getCharset() { return charset; }

        /** {@code true}, wenn etwas anderes als Leerraum markiert ist. */
        public boolean hasSelection() {
            return selEnd > selStart && !text.substring(selStart, selEnd).trim().isEmpty();
        }

        /** Erste und letzte Zeile der Markierung (ab 1); {@code null} ohne Markierung. */
        public int[] selectionLines() {
            if (!hasSelection()) {
                return null;
            }
            // das letzte markierte Zeichen entscheidet: endet die Markierung am Anfang einer Zeile, ist es der
            // Zeilenumbruch davor – diese Zeile gehört dann nicht mehr dazu
            int[] starts = lineStarts(text);
            return new int[] {lineOf(starts, selStart), lineOf(starts, Math.max(selStart, selEnd - 1))};
        }

        /** Zahl der Zeilen des ganzen Textes bis zur letzten mit Inhalt. */
        public int lineCount() {
            return countLines(trimEnd(text));
        }
    }

    private static final Pattern PROMPT = Pattern.compile("(?i)^\\s*PROMPT\\b\\s?(.*)$");
    private static final Pattern REGION = Pattern.compile("(?i)^\\s*#region\\b[ \\t]*(.*)$");
    private static final Pattern END_REGION = Pattern.compile("(?i)^\\s*#endregion\\b.*$");

    private ListingBuilder() { }

    /**
     * Baut den Bericht.
     *
     * @param title         Titel im Band
     * @param src           Text und Angaben
     * @param selectionOnly nur die markierten Zeilen (ganze Zeilen, echte Nummern)
     * @param now           Zeitpunkt des Exports
     * @param accent        Akzentfarbe als #RRGGBB
     */
    public static Report build(String title, Source src, boolean selectionOnly, long now, String accent) {
        Report r = new Report();
        r.listing = true;
        r.title = title == null || title.trim().isEmpty() ? src.getName() : title.trim();
        r.kind = src.getLanguage().getKind();
        r.subtitle = r.kind + " · aus Oracle_Developer";
        r.exportedAt = now;
        r.accentHex = accent == null ? r.accentHex : accent;
        r.connection = src.getLanguage() == Language.SQL ? src.getConnection() : "";
        r.overviewTitle = "Übersicht";

        String text = src.getText();
        int firstLine = 1;
        int[] sel = selectionOnly ? src.selectionLines() : null;
        if (sel != null) {
            int[] starts = lineStarts(text);
            int a = starts[sel[0] - 1];
            int b = sel[1] < starts.length ? starts[sel[1]] - 1 : text.length();
            text = text.substring(a, Math.max(a, b));
            firstLine = sel[0];
        }
        if (src.getLanguage() == Language.SQL) {
            text = SecretMask.mask(text);
        }
        int lines = countLines(trimEnd(text));

        Report.Chapter ch = new Report.Chapter();
        ch.anchor = "listing";
        r.chapters.add(ch);
        Map<SqlStatement.Kind, Integer> counts = new EnumMap<SqlStatement.Kind, Integer>(SqlStatement.Kind.class);
        int regions = 0;
        if (src.getLanguage() == Language.POWERSHELL) {
            regions = powershell(ch, text, firstLine - 1);
        } else {
            sql(ch, text, firstLine - 1, counts);
        }
        int statements = 0;
        for (Integer v : counts.values()) {
            statements += v;
        }
        r.statements = statements;
        r.summary = src.getLanguage() == Language.SQL && statements >= 4;
        r.listingCounts = src.getLanguage() == Language.SQL ? countsText(statements, counts)
                : regions == 0 ? "keine Abschnitte" : regions + (regions == 1 ? " Abschnitt" : " Abschnitte") + " (#region)";

        // Kopfangaben
        File f = src.getFile();
        r.meta.add(new String[] {"Datei", f != null ? f.getPath() : src.getName() + " · nicht gespeichert"});
        if (src.getLanguage() == Language.SQL) {
            r.meta.add(new String[] {"Verbindung", src.getConnection().isEmpty() ? "keine" : src.getConnection()});
        }
        r.meta.add(new String[] {"Stand", state(src)});
        String scope = sel != null
                ? "Markierung · " + (sel[0] == sel[1] ? "Zeile " + sel[0] : "Zeile " + sel[0] + "–" + sel[1])
                : src.getLanguage().getWhole();
        r.meta.add(new String[] {"Umfang", scope + " · " + ReportBuilder.count(lines) + (lines == 1 ? " Zeile" : " Zeilen")});
        r.meta.add(new String[] {src.getLanguage() == Language.SQL ? "Anweisungen" : "Abschnitte",
            src.getLanguage() == Language.SQL ? countsLines(r.listingCounts) : r.listingCounts});
        if (!src.getCharset().isEmpty()) {
            r.meta.add(new String[] {"Kodierung", src.getCharset()});
        }
        r.meta.add(new String[] {"Exportiert", ReportBuilder.timestamp(now)});
        return r;
    }

    // ------------------------------------------------------------------ SQL

    private static void sql(Report.Chapter ch, String t, int lineBase, Map<SqlStatement.Kind, Integer> counts) {
        SqlStyle.Kind[] kinds = SqlStyle.classify(t);
        int[] starts = lineStarts(t);
        List<SqlStatement> list = SqlScriptSplitter.split(t);
        int pos = 0;
        int n = 0;
        for (SqlStatement st : list) {
            int s = Math.max(pos, st.getStart());
            int e = Math.max(s, Math.min(t.length(), st.getEnd()));
            // Einrückung der ersten Zeile mitnehmen
            int ls = lineStartAt(t, s);
            if (ls >= pos && t.substring(ls, s).trim().isEmpty()) {
                s = ls;
            }
            e = extendEnd(t, e);
            gap(ch, t, kinds, starts, pos, s, lineBase, true);
            pos = e;

            String seg = trimEnd(t.substring(s, e));
            if (seg.trim().isEmpty()) {
                continue;
            }
            int line = lineBase + lineOf(starts, s);
            if (st.getKind() == SqlStatement.Kind.SQLPLUS) {
                String verb = st.getVerb();
                if ("REM".equals(verb) || "REMARK".equals(verb)) {
                    Report.Entry c = entry(Report.EntryType.COMMENT, seg, line);
                    c.kinds = new SqlStyle.Kind[seg.length()];
                    Arrays.fill(c.kinds, SqlStyle.Kind.COMMENT);
                    c.attached = nextLineFilled(t, e);
                    ch.entries.add(c);
                    continue;
                }
                if ("PROMPT".equals(verb)) {
                    Matcher m = PROMPT.matcher(st.getText());
                    String cap = m.matches() ? m.group(1).trim() : "";
                    if (!cap.isEmpty()) {
                        Report.Entry c = new Report.Entry(Report.EntryType.CAPTION);
                        c.text = cap;
                        c.line = line;
                        ch.entries.add(c);
                    }
                    continue;
                }
            }
            n++;
            Report.Entry e1 = entry(Report.EntryType.STATEMENT, seg, line);
            e1.kinds = Arrays.copyOfRange(kinds, s, s + seg.length());
            e1.label = String.valueOf(n);
            e1.id = "z" + n;
            e1.art = art(st.getKind());
            e1.verb = st.getVerb().isEmpty() ? e1.art : st.getVerb();
            ch.entries.add(e1);
            Integer old = counts.get(st.getKind());
            counts.put(st.getKind(), old == null ? 1 : old + 1);
        }
        gap(ch, t, kinds, starts, pos, t.length(), lineBase, false);
    }

    /**
     * Ende einer Anweisung: ohne Zeilenumbruch, aber mit einem Kommentar dahinter in derselben Zeile und einer
     * Zeile „/“ direkt darunter (SQL*Plus führt sie sonst noch einmal aus – im Listing gehört sie dazu).
     */
    private static int extendEnd(String t, int e) {
        int n = t.length();
        if (e > 0 && e <= n && t.charAt(e - 1) == '\n') {
            e--;
        }
        int le = t.indexOf('\n', e);
        if (le < 0) {
            le = n;
        }
        String rest = t.substring(e, le).trim();
        if (rest.isEmpty() || rest.startsWith("--")) {
            e = le;
        }
        if (e < n && t.charAt(e) == '\n') {
            int ns = e + 1;
            int ne = t.indexOf('\n', ns);
            if (ne < 0) {
                ne = n;
            }
            if ("/".equals(t.substring(ns, ne).trim())) {
                e = ne;
            }
        }
        return e;
    }

    /** Text zwischen zwei Anweisungen: Kommentarzeilen in Gruppen, Leerzeilen trennen sie. */
    private static void gap(Report.Chapter ch, String t, SqlStyle.Kind[] kinds, int[] starts, int from, int to,
            int lineBase, boolean beforeStatement) {
        if (from >= to) {
            return;
        }
        int i = from;
        int gs = -1;
        int ge = -1;
        while (i < to) {
            int le = t.indexOf('\n', i);
            if (le < 0 || le > to) {
                le = to;
            }
            if (t.substring(i, le).trim().isEmpty()) {
                if (gs >= 0) {
                    ch.entries.add(comment(t, kinds, starts, gs, ge, lineBase, false));
                    gs = -1;
                }
            } else {
                if (gs < 0) {
                    gs = i;
                }
                ge = le;
            }
            i = le + 1;
        }
        if (gs >= 0) {
            // keine Leerzeile bis zur nächsten Anweisung: der Kommentar gehört zu ihr
            ch.entries.add(comment(t, kinds, starts, gs, ge, lineBase, beforeStatement));
        }
    }

    private static Report.Entry comment(String t, SqlStyle.Kind[] kinds, int[] starts, int a, int b, int lineBase,
            boolean attached) {
        String seg = trimEnd(t.substring(a, b));
        Report.Entry c = entry(Report.EntryType.COMMENT, seg, lineBase + lineOf(starts, a));
        c.kinds = Arrays.copyOfRange(kinds, a, a + seg.length());
        c.attached = attached;
        return c;
    }

    /** {@code true}, wenn die Zeile hinter der Stelle {@code e} (Zeilenende) Inhalt hat. */
    private static boolean nextLineFilled(String t, int e) {
        int s = t.indexOf('\n', e);
        if (s < 0) {
            return false;
        }
        int le = t.indexOf('\n', s + 1);
        return !t.substring(s + 1, le < 0 ? t.length() : le).trim().isEmpty();
    }

    private static String art(SqlStatement.Kind k) {
        switch (k) {
            case QUERY:
                return "Abfrage";
            case DML:
                return "DML";
            case DDL:
                return "DDL";
            case PLSQL:
                return "PL/SQL";
            case TCL:
                return "TCL";
            default:
                return "SQL*Plus";
        }
    }

    /** „20 Anweisungen · 12 Abfragen · 5 DDL · 3 PL/SQL · 1 TCL · 2 SQL*Plus“ (nur Arten, die vorkommen). */
    static String countsText(int total, Map<SqlStatement.Kind, Integer> counts) {
        if (total == 0) {
            return "keine Anweisungen";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(ReportBuilder.count(total)).append(total == 1 ? " Anweisung" : " Anweisungen");
        for (SqlStatement.Kind k : new SqlStatement.Kind[] {SqlStatement.Kind.QUERY, SqlStatement.Kind.DML,
            SqlStatement.Kind.DDL, SqlStatement.Kind.PLSQL, SqlStatement.Kind.TCL, SqlStatement.Kind.SQLPLUS}) {
            Integer v = counts.get(k);
            if (v == null || v == 0) {
                continue;
            }
            sb.append(" · ").append(ReportBuilder.count(v)).append(' ');
            sb.append(k == SqlStatement.Kind.QUERY ? (v == 1 ? "Abfrage" : "Abfragen") : art(k));
        }
        return sb.toString();
    }

    /**
     * Die Zählung für den Kopf in Zeilen: erst die Summe, dann je drei Arten („9 Anweisungen“ / „4 Abfragen · 1 DML ·
     * 1 DDL“ / „1 PL/SQL · 1 TCL · 1 SQL*Plus“) – so bricht nichts mitten zwischen Zahl und Art.
     */
    static String countsLines(String counts) {
        String[] parts = counts.split(" · ");
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            sb.append((i - 1) % 3 == 0 ? "\n" : " · ").append(parts[i]);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ PowerShell

    /** Abschnitte aus {@code #region}; liefert ihre Zahl. */
    private static int powershell(Report.Chapter ch, String t, int lineBase) {
        SqlStyle.Kind[] kinds = SqlStyle.classify(t, new PsTokenizer());
        int[] starts = lineStarts(t);
        int regions = 0;
        int box = 0;
        int i = 0;
        int n = t.length();
        while (i <= n) {
            int le = t.indexOf('\n', i);
            if (le < 0) {
                le = n;
            }
            String line = t.substring(i, le);
            Matcher m = REGION.matcher(line);
            boolean region = m.matches() && isCommentAt(kinds, i + line.indexOf('#'));
            boolean end = !region && END_REGION.matcher(line).matches() && isCommentAt(kinds, i + line.indexOf('#'));
            if (region || end) {
                code(ch, t, kinds, starts, box, i, lineBase);
                if (region) {
                    regions++;
                    Report.Entry c = new Report.Entry(Report.EntryType.CAPTION);
                    String name = m.group(1).trim();
                    c.text = name.isEmpty() ? "Abschnitt" : name;
                    c.line = lineBase + lineOf(starts, i);
                    ch.entries.add(c);
                }
                box = Math.min(n, le + 1);
            }
            if (le >= n) {
                break;
            }
            i = le + 1;
        }
        code(ch, t, kinds, starts, box, n, lineBase);
        return regions;
    }

    private static boolean isCommentAt(SqlStyle.Kind[] kinds, int i) {
        return i >= 0 && i < kinds.length && kinds[i] == SqlStyle.Kind.COMMENT;
    }

    /** Ein Kasten Code ohne Nummer; Leerzeilen am Anfang und Ende fallen weg. */
    private static void code(Report.Chapter ch, String t, SqlStyle.Kind[] kinds, int[] starts, int a, int b,
            int lineBase) {
        if (a >= b) {
            return;
        }
        // führende Leerzeilen überspringen
        int s = a;
        while (s < b) {
            int le = t.indexOf('\n', s);
            if (le < 0 || le > b) {
                le = b;
            }
            if (!t.substring(s, le).trim().isEmpty()) {
                break;
            }
            s = le + 1;
        }
        if (s >= b) {
            return;
        }
        String seg = trimEnd(t.substring(s, b));
        if (seg.trim().isEmpty()) {
            return;
        }
        Report.Entry c = entry(Report.EntryType.CODE, seg, lineBase + lineOf(starts, s));
        c.kinds = Arrays.copyOfRange(kinds, s, s + seg.length());
        ch.entries.add(c);
    }

    // ------------------------------------------------------------------ Hilfen

    private static Report.Entry entry(Report.EntryType type, String seg, int line) {
        Report.Entry e = new Report.Entry(type);
        e.sql = seg;
        e.line = line;
        e.lines = countLines(seg);
        return e;
    }

    private static String state(Source src) {
        File f = src.getFile();
        if (f == null) {
            return "noch nicht gespeichert";
        }
        if (src.isDirty()) {
            return "ungespeicherte Änderungen";
        }
        if (f.isFile()) {
            return "gespeichert · " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date(f.lastModified()));
        }
        return "gespeichert";
    }

    /** Zeilenumbrüche als {@code \n}. */
    static String normalize(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** Schneidet Leerraum und leere Zeilen am Ende ab (Zeichen davor bleiben an ihrer Stelle). */
    static String trimEnd(String s) {
        int e = s.length();
        while (e > 0 && Character.isWhitespace(s.charAt(e - 1))) {
            e--;
        }
        return s.substring(0, e);
    }

    static int countLines(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        int n = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    /** Anfänge der Zeilen (Zeichenpositionen). */
    static int[] lineStarts(String t) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0);
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == '\n') {
                out.add(i + 1);
            }
        }
        int[] a = new int[out.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = out.get(i);
        }
        return a;
    }

    /** Zeile (ab 1) einer Position. */
    static int lineOf(int[] starts, int pos) {
        int lo = 0;
        int hi = starts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (starts[mid] <= pos) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo + 1;
    }

    static int lineOf(String t, int pos) {
        return lineOf(lineStarts(t), pos);
    }

    private static int lineStartAt(String t, int pos) {
        int p = Math.min(pos, t.length());
        while (p > 0 && t.charAt(p - 1) != '\n') {
            p--;
        }
        return p;
    }
}
