package com.dan.oradev.info;

import com.dan.oradev.report.ReportBuilder;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.dan.oradev.info.InfoModel.rows;
import static com.dan.oradev.info.InfoReader.v;

/**
 * Baut aus dem Gelesenen die Claude-Info: Steckbrief mit „Hinweisen für
 * Claude“, Umgebung, Rechte, Objekte, Tabellen, Beziehungen, Code, Spatial,
 * Oracle Text, auf Wunsch Beispielzeilen, im Anhang die DDL.
 */
public final class InfoComposer {

    /** Der Kopf der Kapitel; Tests und README nennen sie so. */
    public static final String CH_TASK = "Auftrag";
    public static final String CH_BRIEF = "1 Steckbrief";
    public static final String CH_ENV = "2 Umgebung";
    public static final String CH_RIGHTS = "3 Rechte";
    public static final String CH_OBJECTS = "4 Objekte im Überblick";
    public static final String CH_TABLES = "5 Tabellen";
    public static final String CH_RELATIONS = "6 Beziehungen";
    public static final String CH_CODE = "7 Views, Code und weitere Objekte";
    public static final String CH_SPATIAL = "8 Spatial";
    public static final String CH_TEXT = "9 Oracle Text und JSON";
    public static final String CH_SAMPLES = "10 Beispielzeilen";
    public static final String CH_DDL = "Anhang A: DDL";
    public static final String HINTS = "Hinweise für Claude";

    /** Die üblichen CREATE-Rechte für ein Projekt. */
    public static final List<String> NEEDED = Arrays.asList("CREATE TABLE", "CREATE VIEW", "CREATE SEQUENCE",
            "CREATE TRIGGER", "CREATE PROCEDURE", "CREATE TYPE", "CREATE MATERIALIZED VIEW", "CREATE SYNONYM",
            "CREATE JOB");

    /**
     * Systemrechte, die über ein Anwendungsschema hinausgehen (dazu jedes Recht mit „ANY“). UNLIMITED TABLESPACE steht
     * schon in der Kann-Liste und im Platz-Hinweis.
     */
    public static final Set<String> POWERFUL = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "CREATE USER", "ALTER USER", "DROP USER", "BECOME USER", "CREATE ROLE", "ALTER DATABASE", "ALTER SYSTEM",
            "AUDIT SYSTEM", "SET CONTAINER", "CREATE PLUGGABLE DATABASE", "MANAGE SCHEDULER", "CREATE EXTERNAL JOB",
            "CREATE PUBLIC SYNONYM", "DROP PUBLIC SYNONYM", "CREATE PUBLIC DATABASE LINK", "DROP PUBLIC DATABASE LINK",
            "ADMINISTER DATABASE TRIGGER", "ADMINISTER KEY MANAGEMENT", "EXEMPT ACCESS POLICY",
            "EXEMPT REDACTION POLICY", "CREATE PROFILE", "ALTER PROFILE", "DROP PROFILE", "RESTRICTED SESSION",
            "CREATE TABLESPACE", "ALTER TABLESPACE", "DROP TABLESPACE", "SYSDBA", "SYSOPER", "SYSBACKUP", "SYSDG",
            "SYSKM")));

    /** Tablespaces, in die keine Anwendungsobjekte gehören. */
    public static final List<String> SYSTEM_TABLESPACES = Arrays.asList("SYSTEM", "SYSAUX");

    private final InfoReader.Data d;
    private final InfoOptions opt;
    private final InfoModel m;
    private final InfoDoc doc;
    private final long tokens;
    private final List<String> hints = new ArrayList<String>();
    private final List<InfoDoc.Tone> tones = new ArrayList<InfoDoc.Tone>();
    private final Map<String, String> nls = new LinkedHashMap<String, String>();
    /** NLS der Sitzung, mit der gelesen wurde (Oracle_Developer). */
    private final Map<String, String> nlsSession = new LinkedHashMap<String, String>();
    private final Map<String, String> params = new LinkedHashMap<String, String>();
    private final Set<String> sessionPrivs = new HashSet<String>();
    private final Set<String> directPrivs = new HashSet<String>();
    private final Set<String> roles = new HashSet<String>();
    private final Set<String> activeRoles = new HashSet<String>();
    private String version = "";
    private int major;
    /** Vergleich mit einer früheren Claude-Info oder {@code null}. */
    private final InfoDelta delta;
    /** Marken neuer und geänderter Objekte („TABLE X“ → Text); leer ohne Vergleich. */
    private final Map<String, String> marks;
    /** Kurzfassung: nur diese Objekte zeigen; {@code null} in der vollen Info. */
    private Set<String> focus;
    /** Beim zweiten Durchgang der Kurzfassung entstehen keine Hinweise mehr. */
    private boolean quiet;

    private InfoComposer(InfoReader.Data d, InfoOptions opt, long tokens) {
        this.d = d;
        this.opt = opt;
        this.m = InfoModel.of(d);
        this.tokens = tokens;
        this.delta = opt.getBaseline() == null ? null
                : InfoDelta.compare(opt.getBaseline(), InfoSnapshot.of(d, opt, ""));
        this.marks = delta == null ? Collections.<String, String>emptyMap() : delta.marks();
        this.focus = opt.isChangesOnly() ? delta.focus() : null;
        this.doc = new InfoDoc("Claude-Info " + opt.getOwner() + (opt.isChangesOnly() ? " – Änderungen" : ""),
                opt.isChangesOnly() ? "Änderungen an einer Oracle-Datenbank für Claude"
                : "Steckbrief einer Oracle-Datenbank für Claude", opt.getCreatedAt());
    }

    /** Ob ein Objekt („TABLE X“, „VIEW V“ …) gezeigt wird – in der Kurzfassung nur neue und geänderte. */
    private boolean shown(String key) {
        return focus == null || focus.contains(key);
    }

    /** Ob die Kurzfassung ein Objekt dieser Art zeigt („VIEW “, „JOB “ …). */
    private boolean anyShown(String prefix) {
        if (focus == null) {
            return true;
        }
        for (String f : focus) {
            if (f.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Marke unter der Überschrift eines neuen oder geänderten Objekts. */
    private void mark(InfoDoc out, String key) {
        String mk = marks.get(key);
        if (mk == null) {
            return;
        }
        out.para(("neu".equals(mk) ? "Neu" : "Geändert") + " seit der Claude-Info vom " + delta.getBefore().when()
                + ("neu".equals(mk) ? "." : ": " + mk.substring("geändert: ".length()) + "."), InfoDoc.Tone.WARN);
    }

    /** Kurze Marke für Tabellenzellen: „ (neu)“, „ (geändert)“ oder leer. */
    private String tag(String key) {
        String mk = marks.get(key);
        return mk == null ? "" : "neu".equals(mk) ? " (neu)" : " (geändert)";
    }

    /**
     * Baut die Info.
     *
     * @param tokens geschätzte Tokens der Markdown-Datei für den Steckbrief, {@code -1}: noch unbekannt
     */
    public static InfoDoc compose(InfoReader.Data d, InfoOptions opt, long tokens) {
        InfoComposer c = new InfoComposer(d, opt, tokens);
        c.build();
        return c.doc;
    }

    // ------------------------------------------------------------------ Aufbau

    private void build() {
        prepare();
        if (focus != null) {
            buildChangesOnly();
            return;
        }
        doc.para("Diese Datei beschreibt das Oracle-Schema " + opt.getOwner() + " für Claude: Umgebung, Rechte,"
                + " Tabellen, Beziehungen, Code und Besonderheiten, dazu im Anhang die DDL. Erstellt von Oracle_Developer;"
                + " gelesen wurde nur das Data Dictionary" + (opt.isSamples() ? " und je Tabelle bis zu "
                + InfoOptions.SAMPLE_ROWS + " Beispielzeilen" : "") + ". Die Markdown-Datei ist maßgeblich (UTF-8,"
                + " nichts gekürzt); das PDF gleichen Namens zeigt denselben Inhalt zum Ansehen.");
        task();
        // erst alles andere, damit die Hinweise vollständig sind; dann vorn einsetzen
        InfoDoc rest = new InfoDoc(doc.getTitle(), doc.getSubtitle(), doc.getCreatedAt());
        InfoDoc main = doc;
        environment(rest);
        rights(rest);
        objects(rest);
        tables(rest);
        relations(rest);
        code(rest);
        spatial(rest);
        text(rest);
        samples(rest);
        ddl(rest);
        conventions();
        unreadable();
        sortHints();
        brief(main);
        for (InfoDoc.Node n : rest.getNodes()) {
            add(main, n);
        }
    }

    /**
     * Kurzfassung „Nur Änderungen“: Erst laufen alle Kapitel in einen Abfall, damit die Hinweise vollständig sind;
     * dann – ohne neue Hinweise – Tabellen, Code und DDL, gefiltert auf die neuen und geänderten Objekte.
     */
    private void buildChangesOnly() {
        doc.para("Diese Datei zeigt nur die Änderungen am Oracle-Schema " + opt.getOwner() + " seit der Claude-Info vom "
                + delta.getBefore().when() + (delta.getBefore().getInfoFile().isEmpty() ? ""
                : " („" + delta.getBefore().getInfoFile() + "“)") + ": Steckbrief mit Hinweisen, die Liste der Änderungen,"
                + " dazu Aufbau, Code und DDL der neuen und geänderten Objekte. Alles andere steht unverändert in der"
                + " vollen Claude-Info. Erstellt von Oracle_Developer; gelesen wurde nur das Data Dictionary. Die"
                + " Markdown-Datei ist maßgeblich; das PDF gleichen Namens zeigt denselben Inhalt.");
        task();
        InfoDoc sink = new InfoDoc(doc.getTitle(), doc.getSubtitle(), doc.getCreatedAt());
        Set<String> keep = focus;
        // erster Durchgang ohne Filter: alle Hinweise
        focus = null;
        environment(sink);
        rights(sink);
        objects(sink);
        tables(sink);
        relations(sink);
        code(sink);
        spatial(sink);
        text(sink);
        ddl(sink);
        conventions();
        unreadable();
        sortHints();
        focus = keep;
        quiet = true;
        InfoDoc rest = new InfoDoc(doc.getTitle(), doc.getSubtitle(), doc.getCreatedAt());
        tables(rest);
        code(rest);
        ddl(rest);
        quiet = false;
        brief(doc);
        for (InfoDoc.Node n : rest.getNodes()) {
            add(doc, n);
        }
    }

    private static void add(InfoDoc target, InfoDoc.Node n) {
        if (n instanceof InfoDoc.Heading) {
            InfoDoc.Heading h = (InfoDoc.Heading) n;
            if (h.getLevel() == 1) {
                target.h1(h.getText());
            } else if (h.getLevel() == 2) {
                target.h2(h.getText());
            } else {
                target.h3(h.getText());
            }
        } else if (n instanceof InfoDoc.Para) {
            target.para(((InfoDoc.Para) n).getText(), ((InfoDoc.Para) n).getTone());
        } else if (n instanceof InfoDoc.Facts) {
            target.facts(((InfoDoc.Facts) n).getPairs());
        } else if (n instanceof InfoDoc.Bullets) {
            InfoDoc.Bullets b = (InfoDoc.Bullets) n;
            List<InfoDoc.Tone> t = new ArrayList<InfoDoc.Tone>();
            for (int i = 0; i < b.getItems().size(); i++) {
                t.add(b.getTone(i));
            }
            target.bullets(b.getItems(), t);
        } else if (n instanceof InfoDoc.Table) {
            InfoDoc.Table t = (InfoDoc.Table) n;
            boolean[] num = new boolean[t.getHead().size()];
            for (int i = 0; i < num.length; i++) {
                num[i] = t.isNumeric(i);
            }
            target.table(t.getHead(), t.getRows(), num);
        } else if (n instanceof InfoDoc.Code) {
            target.code(((InfoDoc.Code) n).getLanguage(), ((InfoDoc.Code) n).getText());
        }
    }

    private void prepare() {
        for (String[] r : rows(d, "CI:nls")) {
            nls.put(v(r, 0), v(r, 1));
            if (v(r, 2) != null) {
                nlsSession.put(v(r, 0), v(r, 2));
            }
        }
        for (String[] r : rows(d, "CI:param")) {
            params.put(InfoReader.upper(v(r, 0)), v(r, 1));
        }
        if (!params.containsKey("MAX_STRING_SIZE")) {
            InfoReader.Result p = d.get("CI:maxstring");
            if (p != null) {
                params.put("MAX_STRING_SIZE", p.ok() ? "EXTENDED (erkannt)"
                        : p.error().contains("ORA-00910") ? "STANDARD (erkannt)" : null);
            }
        }
        List<String[]> ver = rows(d, "CI:version");
        if (ver.isEmpty()) {
            ver = rows(d, "CI:version_old");
        }
        for (String[] r : ver) {
            String p = v(r, 0);
            if (p != null && p.startsWith("Oracle Database")) {
                version = p.trim() + " · " + v(r, 1);
            }
        }
        if (version.isEmpty() && !ver.isEmpty()) {
            version = v(ver.get(0), 0) + " · " + v(ver.get(0), 1);
        }
        String vn = version.replaceAll("^.*· ", "");
        try {
            major = Integer.parseInt(vn.replaceAll("^(\\d+).*$", "$1"));
        } catch (NumberFormatException ex) {
            major = 0;
        }
        for (String[] r : rows(d, opt.isOwn() ? "CI:sysprivs" : "CI:sysprivs_f")) {
            directPrivs.add(v(r, 0));
        }
        for (String[] r : rows(d, "CI:sessprivs")) {
            sessionPrivs.add(v(r, 0));
        }
        if (sessionPrivs.isEmpty()) {
            sessionPrivs.addAll(directPrivs);
        }
        for (String[] r : rows(d, opt.isOwn() ? "CI:roles" : "CI:roles_f")) {
            roles.add(v(r, 0));
        }
        for (String[] r : rows(d, "CI:sessroles")) {
            activeRoles.add(v(r, 0));
        }
    }

    // ------------------------------------------------------------------ Auftrag und Steckbrief

    private void task() {
        if (opt.getProject().isEmpty() && opt.getTask().isEmpty()) {
            return;
        }
        doc.h1(CH_TASK);
        if (!opt.getProject().isEmpty()) {
            doc.facts(Collections.singletonList(new String[] {"Projekt", opt.getProject()}));
        }
        doc.para(opt.getTask());
    }

    private void brief(InfoDoc out) {
        out.h1(CH_BRIEF);
        List<String[]> f = new ArrayList<String[]>();
        String[] env = first("CI:env");
        f.add(new String[] {"Schema", opt.getOwner() + (opt.isOwn() ? " (eigenes Schema der Anmeldung)"
                : " (fremdes Schema, gelesen als " + nz(v(env, 0)) + ")")});
        String conn = opt.getProfileName().isEmpty() ? opt.getConnection()
                : "Profil „" + opt.getProfileName() + "“" + (opt.getConnection().isEmpty() ? "" : " · " + opt.getConnection());
        if (!conn.isEmpty()) {
            f.add(new String[] {"Verbindung", conn});
        }
        if (env != null) {
            f.add(new String[] {"Angemeldet als", nz(v(env, 0))});
            f.add(new String[] {"Datenbank", "DB_NAME " + nz(v(env, 3)) + " · Container " + nz(v(env, 2))
                    + " · Dienst " + nz(v(env, 4)) + " · Instanz " + nz(v(env, 5))});
        }
        if (!version.isEmpty()) {
            f.add(new String[] {"Oracle", version});
        }
        if (nls.containsKey("NLS_CHARACTERSET")) {
            f.add(new String[] {"Zeichensatz", nls.get("NLS_CHARACTERSET") + " (NCHAR " + nz(nls.get("NLS_NCHAR_CHARACTERSET"))
                    + ") · Längensemantik " + nz(nls.get("NLS_LENGTH_SEMANTICS"))});
        }
        f.add(new String[] {"Inhalt", contents()});
        f.add(new String[] {"Daten aus Tabellen", opt.isSamples() ? "Beispielzeilen, je Tabelle bis zu "
                + InfoOptions.SAMPLE_ROWS + ", Werte auf " + InfoOptions.SAMPLE_CHARS + " Zeichen gekürzt"
                : "keine – Zeilenzahlen stammen aus der Optimizer-Statistik"});
        f.add(new String[] {"PL/SQL", opt.isBodies() ? "Spezifikationen, Bodies und Trigger vollständig"
                : "Spezifikationen und Trigger vollständig, Bodies nur mit Zeilenzahl"});
        f.add(new String[] {"Erstellt", ReportBuilder.timestamp(opt.getCreatedAt()) + " mit Oracle_Developer · "
                + d.getStatements() + " Anweisungen, " + seconds(d.getMillis()) + " · nur gelesen"});
        if (tokens > 0) {
            f.add(new String[] {"Umfang", "ca. " + ReportBuilder.count(tokens) + " Tokens (Markdown)"});
        }
        if (delta != null) {
            f.add(new String[] {"Vergleich", "Claude-Info vom " + delta.getBefore().when() + " · " + delta.summary()});
        }
        out.facts(f);
        out.h2(HINTS);
        out.bullets(hints, tones);
        if (delta != null) {
            changes(out);
        }
    }

    /** Überschrift des Abschnitts mit den Änderungen. */
    public static String changesHeading(InfoSnapshot before) {
        return "Seit der Claude-Info vom " + before.when();
    }

    /** Abschnitt „Seit der Claude-Info vom …“: alles Neue, Geänderte und Entfernte als Tabelle. */
    private void changes(InfoDoc out) {
        InfoSnapshot before = delta.getBefore();
        out.h2(changesHeading(before));
        out.para("Verglichen mit dem Schnappschuss der Claude-Info vom " + before.when()
                + (before.getInfoFile().isEmpty() ? "" : " („" + before.getInfoFile() + "“)") + ". Gezählt werden Struktur,"
                + " Code (Prüfsumme des Quelltexts, auch bei Bodies), Rechte, Quotas, Spatial, Oracle Text und Umgebung –"
                + " nicht Zeilenzahlen, Statistik, belegter Platz und Stand der Sequenzen. Constraints und Indizes mit"
                + " Systemnamen (SYS_C…) werden über ihren Inhalt erkannt.", InfoDoc.Tone.MUTED);
        if (delta.isEmpty()) {
            out.para("Keine Änderungen an Struktur, Code und Rechten.");
            return;
        }
        List<String[]> rows = new ArrayList<String[]>();
        for (InfoDelta.Change c : delta.getChanges()) {
            rows.add(new String[] {c.getKind().label(), c.label(), c.objectName(), c.detail()});
        }
        out.table(Arrays.asList("Änderung", "Art", "Objekt", "Was"), rows, null);
    }

    private String contents() {
        Map<String, Long> n = new TreeMap<String, Long>();
        for (String[] r : rows(d, "CI:objcount")) {
            n.put(v(r, 0), InfoReader.n(v(r, 1)));
        }
        List<String> parts = new ArrayList<String>();
        parts.add(count(m.tables.size(), "Tabelle", "Tabellen"));
        String[][] kinds = {{"VIEW", "View", "Views"}, {"MATERIALIZED VIEW", "Materialized View", "Materialized Views"},
            {"SEQUENCE", "Sequenz", "Sequenzen"}, {"TRIGGER", "Trigger", "Trigger"}, {"PACKAGE", "Package", "Packages"},
            {"PROCEDURE", "Prozedur", "Prozeduren"}, {"FUNCTION", "Funktion", "Funktionen"}, {"TYPE", "Typ", "Typen"},
            {"SYNONYM", "Synonym", "Synonyme"}, {"INDEX", "Index", "Indizes"}};
        for (String[] k : kinds) {
            Long c = n.get(k[0]);
            if (c != null && c > 0) {
                parts.add(count(c, k[1], k[2]));
            }
        }
        return String.join(", ", parts);
    }

    /** Gruppe der nächsten Hinweise: 1 Rechte und Zugriff, 2 Umgebung, 3 Konventionen, 4 Auffälliges, 5 Daten. */
    private int group = 4;
    private final List<Integer> groups = new ArrayList<Integer>();

    private void hint(InfoDoc.Tone tone, String text) {
        if (quiet) {
            return;
        }
        hints.add(text);
        tones.add(tone);
        groups.add(group);
    }

    /** Hinweise nach Gruppen ordnen (innerhalb einer Gruppe bleibt die Reihenfolge). */
    private void sortHints() {
        List<Integer> idx = new ArrayList<Integer>();
        for (int i = 0; i < hints.size(); i++) {
            idx.add(i);
        }
        idx.sort((a, b) -> Integer.compare(groups.get(a), groups.get(b)));
        List<String> h = new ArrayList<String>();
        List<InfoDoc.Tone> t = new ArrayList<InfoDoc.Tone>();
        for (int i : idx) {
            h.add(hints.get(i));
            t.add(tones.get(i));
        }
        hints.clear();
        hints.addAll(h);
        tones.clear();
        tones.addAll(t);
    }

    // ------------------------------------------------------------------ 2 Umgebung

    private void environment(InfoDoc out) {
        group = 2;
        out.h1(CH_ENV);
        String[] env = first("CI:env");
        List<String[]> f = new ArrayList<String[]>();
        if (!version.isEmpty()) {
            f.add(new String[] {"Version", version});
        }
        if (env != null) {
            f.add(new String[] {"Zeit der Datenbank", nz(v(env, 6)) + " · Sitzung " + nz(v(env, 7)) + " · Datenbank "
                    + nz(v(env, 8))});
        }
        out.facts(f);
        failed(out, "CI:version", "Version");
        List<String> banners = new ArrayList<String>();
        for (String[] r : rows(d, "CI:registry")) {
            if (v(r, 0) != null) {
                banners.add(v(r, 0));
            }
        }
        if (!banners.isEmpty()) {
            out.h2("Installierte Komponenten");
            out.bullets(banners);
        }
        List<String[]> nl = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:nls")) {
            nl.add(new String[] {v(r, 0), v(r, 1), v(r, 2)});
        }
        out.h2("NLS");
        if (!nl.isEmpty()) {
            out.table(Arrays.asList("Parameter", "Datenbank", "Sitzung (Oracle_Developer)"), nl, null);
        }
        failed(out, "CI:nls", "NLS-Einstellungen");
        out.h2("Parameter");
        List<String[]> pr = new ArrayList<String[]>();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() != null) {
                pr.add(new String[] {e.getKey().toLowerCase(Locale.ROOT), e.getValue()});
            }
        }
        if (!pr.isEmpty()) {
            out.table(Arrays.asList("Parameter", "Wert"), pr, null);
        }
        InfoReader.Result p = d.get("CI:param");
        if (p != null && !p.ok()) {
            out.missing("V$PARAMETER nicht lesbar (" + p.error() + "); MAX_STRING_SIZE wurde mit einem CAST geprüft.");
        }
        // Hinweise zur Umgebung
        String cs = nz(nls.get("NLS_CHARACTERSET"));
        String sem = nz(nls.get("NLS_LENGTH_SEMANTICS"));
        int charCols = 0;
        int byteCols = 0;
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Column c : t.columns) {
                if ("VARCHAR2".equals(c.dataType) || "CHAR".equals(c.dataType)) {
                    if ("C".equals(c.charUsed)) {
                        charCols++;
                    } else {
                        byteCols++;
                    }
                }
            }
        }
        String inSchema = charCols + byteCols == 0 ? "" : " Im Schema: " + charCols + " Textspalten mit CHAR, "
                + byteCols + " mit BYTE.";
        if (cs.contains("UTF8") && "BYTE".equals(sem)) {
            hint(InfoDoc.Tone.PLAIN, "Zeichensatz " + cs + " mit Längensemantik BYTE: VARCHAR2(50) fasst 50 Bytes,"
                    + " Umlaute brauchen zwei – für Texte VARCHAR2(n CHAR) schreiben." + inSchema);
        } else if (!cs.isEmpty()) {
            hint(InfoDoc.Tone.PLAIN, "Zeichensatz " + cs + ", Längensemantik " + sem + "." + inSchema);
        }
        String mss = params.get("MAX_STRING_SIZE");
        if (mss != null) {
            hint(InfoDoc.Tone.PLAIN, mss.startsWith("EXTENDED")
                    ? "MAX_STRING_SIZE = EXTENDED: VARCHAR2 bis 32767 Bytes."
                    : "MAX_STRING_SIZE = STANDARD: VARCHAR2 höchstens 4000 Bytes, längere Texte als CLOB.");
        }
        String nlsHint = nlsHint(nls, nlsSession);
        if (nlsHint != null) {
            hint(InfoDoc.Tone.PLAIN, nlsHint);
        }
        if (major > 0) {
            List<String> v = new ArrayList<String>();
            if (major < 23) {
                v.add("kein BOOLEAN als Spaltentyp (erst ab 23ai)");
            }
            if (major >= 21) {
                v.add("JSON als eigener Datentyp verfügbar");
            }
            if (major >= 12) {
                v.add("Identity-Spalten und DEFAULT seq.NEXTVAL möglich");
            }
            hint(InfoDoc.Tone.PLAIN, "Oracle " + major + (v.isEmpty() ? "" : ": " + String.join("; ", v)) + ".");
        }
    }

    /**
     * Hinweis, wenn die Sitzung andere NLS-Werte hat als die Datenbank: Literale dann nie implizit umwandeln.
     * {@code null}, wenn nichts abweicht oder die Sitzungswerte fehlen.
     */
    static String nlsHint(Map<String, String> db, Map<String, String> session) {
        List<String> diff = new ArrayList<String>();
        boolean literals = false;
        boolean sort = false;
        String[][] keys = {{"NLS_DATE_FORMAT", "Datum"}, {"NLS_TIMESTAMP_FORMAT", "Zeitstempel"},
            {"NLS_NUMERIC_CHARACTERS", null}, {"NLS_LANGUAGE", "Sprache"}, {"NLS_TERRITORY", "Gebiet"},
            {"NLS_SORT", "Sortierung"}, {"NLS_COMP", "Vergleich"}};
        for (String[] k : keys) {
            String a = db.get(k[0]);
            String b = session.get(k[0]);
            if (a == null || b == null || a.equals(b)) {
                continue;
            }
            if (k[1] == null) {
                diff.add(decimal(b) + " statt " + decimal(a));
            } else {
                diff.add(k[1] + " " + b + " statt " + a);
            }
            literals |= k[0].equals("NLS_DATE_FORMAT") || k[0].equals("NLS_TIMESTAMP_FORMAT")
                    || k[0].equals("NLS_NUMERIC_CHARACTERS");
            sort |= k[0].equals("NLS_SORT") || k[0].equals("NLS_COMP");
        }
        if (diff.isEmpty()) {
            return null;
        }
        StringBuilder s = new StringBuilder("NLS: Die Sitzung von Oracle_Developer weicht von der Datenbank ab (")
                .append(String.join(", ", diff))
                .append("); jeder Client bringt eigene Werte mit (JDBC nach der Java-Locale).");
        if (literals) {
            s.append(" Datum und Zahlen darum nie implizit umwandeln: DATE '2026-01-31', TIMESTAMP '2026-01-31 12:00:00',"
                    + " TO_DATE/TO_CHAR mit Formatmaske, TO_NUMBER mit NLS-Parameter.");
        }
        if (sort) {
            s.append(" ORDER BY über Text hängt an NLS_SORT – wo die Reihenfolge zählt, NLSSORT ausdrücklich angeben.");
        }
        return s.toString();
    }

    private static String decimal(String numericChars) {
        return numericChars.startsWith(",") ? "Dezimalkomma" : numericChars.startsWith(".") ? "Dezimalpunkt"
                : numericChars.isEmpty() ? "Dezimalzeichen" : "Dezimalzeichen „" + numericChars.charAt(0) + "“";
    }

    // ------------------------------------------------------------------ 3 Rechte

    private void rights(InfoDoc out) {
        group = 1;
        out.h1(CH_RIGHTS);
        if (!opt.isOwn()) {
            out.para("Fremdes Schema: Systemrechte, Rollen und Quotas stammen aus DBA_-Sichten und fehlen, wenn diese nicht"
                    + " lesbar sind; Objektrechte nur, soweit der angemeldete Benutzer sie sehen darf. Rechte über Rollen sind"
                    + " nicht aufgelöst.", InfoDoc.Tone.MUTED);
        }
        String[] user = first(opt.isOwn() ? "CI:user" : d.get("CI:user_f") != null && d.get("CI:user_f").ok()
                ? "CI:user_f" : "CI:user_all");
        if (user != null) {
            List<String[]> f = new ArrayList<String[]>();
            f.add(new String[] {"Benutzer", nz(v(user, 0)) + (v(user, 4) == null ? "" : " · " + v(user, 4))
                    + (v(user, 3) == null ? "" : " · angelegt " + v(user, 3))});
            if (v(user, 1) != null) {
                f.add(new String[] {"Tablespaces", "Standard " + v(user, 1) + " · temporär " + nz(v(user, 2))});
            }
            out.facts(f);
        }

        out.h2("Kann-Liste");
        InfoReader.Result privs = d.get(opt.isOwn() ? "CI:sessprivs" : "CI:sysprivs_f");
        InfoReader.Result roleRes = d.get(opt.isOwn() ? "CI:roles" : "CI:roles_f");
        if (privs == null || !privs.ok()) {
            out.missing("Keine Kann-Liste: Systemrechte nicht lesbar" + (privs == null ? "" : " (" + code(privs.error()) + ")")
                    + ".");
        } else {
            List<String[]> can = new ArrayList<String[]>();
            for (String p : InfoSql.CAN_PRIVILEGES) {
                boolean has = sessionPrivs.contains(p);
                can.add(new String[] {p, has ? "ja" : "nein", !has ? "" : directPrivs.contains(p) ? "direkt" : "über Rolle"});
            }
            if (roleRes != null && roleRes.ok()) {
                for (String r : InfoSql.CAN_ROLES) {
                    boolean has = roles.contains(r);
                    can.add(new String[] {"Rolle " + r, has ? (activeRoles.contains(r) || !opt.isOwn() ? "ja"
                            : "ja, nicht aktiv") : "nein", has ? "Rolle" : ""});
                }
            }
            out.table(Arrays.asList("Recht", "vorhanden", "Herkunft"), can, null);
            if (!opt.isOwn()) {
                out.para("Nur direkt vergebene Rechte; was über Rollen kommt, ist hier nicht aufgelöst.", InfoDoc.Tone.MUTED);
            }
        }

        out.h2("Rollen");
        List<String[]> rl = new ArrayList<String[]>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:roles" : "CI:roles_f")) {
            rl.add(new String[] {v(r, 0), opt.isOwn() ? (activeRoles.contains(v(r, 0)) ? "ja" : "nein") : "",
                yes(v(r, 1)), yes(v(r, 2))});
        }
        table(out, Arrays.asList("Rolle", "aktiv", "Admin", "Standard"), rl, "keine Rollen");
        failed(out, opt.isOwn() ? "CI:roles" : "CI:roles_f", "Rollen");

        out.h2("Systemrechte");
        List<String[]> sp = new ArrayList<String[]>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:sysprivs" : "CI:sysprivs_f")) {
            sp.add(new String[] {v(r, 0), yes(v(r, 1))});
        }
        table(out, Arrays.asList("Recht (direkt vergeben)", "Admin"), sp, "keine direkt vergebenen Systemrechte");
        if (opt.isOwn()) {
            List<String> viaRole = new ArrayList<String>();
            for (String p : new java.util.TreeSet<String>(sessionPrivs)) {
                if (!directPrivs.contains(p)) {
                    viaRole.add(p);
                }
            }
            if (!viaRole.isEmpty()) {
                out.para("Über Rollen wirksam (" + viaRole.size() + "): " + String.join(", ", viaRole) + ".");
            }
        }
        failed(out, opt.isOwn() ? "CI:sysprivs" : "CI:sysprivs_f", "Systemrechte");

        out.h2("Objektrechte erhalten");
        List<String[]> rc = new ArrayList<String[]>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:recd" : "CI:recd_f")) {
            rc.add(new String[] {v(r, 0) + "." + v(r, 1), v(r, 2), v(r, 3), yes(v(r, 4))});
        }
        table(out, Arrays.asList("Objekt", "Art", "Rechte", "weitergebbar"), rc, "keine direkt erhaltenen Objektrechte");
        failed(out, opt.isOwn() ? "CI:recd" : "CI:recd_f", "Objektrechte");

        out.h2("Objektrechte vergeben");
        List<String[]> mc = new ArrayList<String[]>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:made" : "CI:made_f")) {
            mc.add(new String[] {v(r, 1), v(r, 0), v(r, 2), yes(v(r, 3))});
        }
        table(out, Arrays.asList("Objekt", "an", "Rechte", "weitergebbar"), mc, "keine");
        failed(out, opt.isOwn() ? "CI:made" : "CI:made_f", "vergebene Objektrechte");

        out.h2("Quotas");
        List<String[]> qt = new ArrayList<String[]>();
        String defTs = user == null ? null : v(user, 1);
        String defQuota = null;
        List<String> systemQuota = new ArrayList<String>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:quotas" : "CI:quotas_f")) {
            long max = InfoReader.n(v(r, 2));
            String limit = max < 0 ? "unbegrenzt" : mb(max);
            qt.add(new String[] {v(r, 0), mb(InfoReader.n(v(r, 1))), limit});
            if (v(r, 0) != null && v(r, 0).equals(defTs)) {
                defQuota = limit;
            }
            if (SYSTEM_TABLESPACES.contains(v(r, 0)) && max != 0) {
                systemQuota.add(v(r, 0) + " " + limit);
            }
        }
        table(out, Arrays.asList("Tablespace", "belegt", "Grenze"), qt, "keine Quotas eingetragen");
        failed(out, opt.isOwn() ? "CI:quotas" : "CI:quotas_f", "Quotas");

        if (opt.isOwn()) {
            out.h2("Directories");
            Map<String, String> dirPrivs = new HashMap<String, String>();
            for (String[] r : rows(d, "CI:recd")) {
                if ("DIRECTORY".equals(v(r, 2))) {
                    dirPrivs.put(v(r, 1), v(r, 3));
                }
            }
            List<String[]> dr = new ArrayList<String[]>();
            for (String[] r : rows(d, "CI:dirs")) {
                dr.add(new String[] {v(r, 0), v(r, 1), nz(dirPrivs.get(v(r, 0)))});
            }
            table(out, Arrays.asList("Directory", "Pfad", "Rechte (direkt vergeben)"), dr, "keine sichtbaren Directories");
            if (!dr.isEmpty()) {
                out.para("Rechte über Rollen oder PUBLIC stehen hier nicht; ein Directory ohne Eintrag kann trotzdem"
                        + " lesbar sein.", InfoDoc.Tone.MUTED);
            }
            failed(out, "CI:dirs", "Directories");

            out.h2("Aufrufbare Pakete");
            Set<String> callable = new HashSet<String>();
            for (String[] r : rows(d, "CI:packages")) {
                callable.add(v(r, 0) + "." + v(r, 1));
            }
            List<String[]> pk = new ArrayList<String[]>();
            for (String[] p : InfoSql.PACKAGES) {
                pk.add(new String[] {p[0] + "." + p[1], callable.contains(p[0] + "." + p[1]) ? "ja" : "nein"});
            }
            out.table(Arrays.asList("Paket", "aufrufbar"), pk, null);
            failed(out, "CI:packages", "Pakete");

            out.h2("Lesbare Sichten");
            out.para("Gilt für den angemeldeten Benutzer: Darf er diese Sichten abfragen?", InfoDoc.Tone.MUTED);
            List<String[]> pr = new ArrayList<String[]>();
            List<String> noDba = new ArrayList<String>();
            List<String> noV = new ArrayList<String>();
            for (String view : InfoSql.PROBES) {
                InfoReader.Result r = d.get("CI:probe:" + view);
                if (r == null) {
                    continue;
                }
                pr.add(new String[] {view, r.ok() ? "ja" : "nein (" + code(r.error()) + ")"});
                if (!r.ok() && view.startsWith("DBA_")) {
                    noDba.add(view);
                }
                if (!r.ok() && view.startsWith("V$")) {
                    noV.add(view);
                }
            }
            out.table(Arrays.asList("Sicht", "lesbar"), pr, null);

            // Hinweise zu den Rechten
            List<String> missing = new ArrayList<String>();
            for (String p : NEEDED) {
                if (!sessionPrivs.contains(p)) {
                    missing.add(p);
                }
            }
            if (!sessionPrivs.isEmpty()) {
                if (missing.isEmpty()) {
                    hint(InfoDoc.Tone.OK, "Rechte: alle üblichen CREATE-Rechte vorhanden (TABLE, VIEW, SEQUENCE, TRIGGER,"
                            + " PROCEDURE, TYPE, MATERIALIZED VIEW, SYNONYM, JOB).");
                } else {
                    hint(InfoDoc.Tone.WARN, "Rechte: es fehlen " + String.join(", ", missing)
                            + " – Skripte, die so etwas anlegen, scheitern mit ORA-01031.");
                }
            }
            if (sessionPrivs.contains("UNLIMITED TABLESPACE")) {
                hint(InfoDoc.Tone.OK, "Platz: UNLIMITED TABLESPACE.");
            } else if (defTs != null) {
                if (defQuota == null) {
                    hint(InfoDoc.Tone.WARN, "Keine Quota auf dem Standard-Tablespace " + defTs + ": Tabellen lassen sich"
                            + " anlegen, aber keine Zeilen einfügen (ORA-01950).");
                } else {
                    hint(InfoDoc.Tone.OK, "Quota auf " + defTs + ": " + defQuota + ".");
                }
            }
            if (!noDba.isEmpty()) {
                hint(InfoDoc.Tone.WARN, "DBA_-Sichten nicht lesbar (" + String.join(", ", noDba) + ") – in Skripten"
                        + " USER_/ALL_-Sichten verwenden.");
            } else if (!pr.isEmpty()) {
                hint(InfoDoc.Tone.OK, "DBA_-Sichten lesbar.");
            }
            if (!noV.isEmpty()) {
                hint(InfoDoc.Tone.WARN, "V$-Sichten nicht lesbar (" + String.join(", ", noV) + ").");
            }
            boolean textInstalled = false;
            for (String[] r : rows(d, "CI:registry")) {
                textInstalled |= v(r, 0) != null && v(r, 0).contains("Oracle Text");
            }
            InfoReader.Result ctx = d.get("CI:ctxidx");
            textInstalled |= ctx != null && ctx.ok();
            if (textInstalled) {
                if (callable.contains("CTXSYS.CTX_DDL")) {
                    hint(InfoDoc.Tone.OK, "Oracle Text: CTX_DDL aufrufbar" + (roles.contains("CTXAPP") ? " (Rolle CTXAPP)" : "")
                            + ".");
                } else {
                    hint(InfoDoc.Tone.WARN, "Oracle Text ist installiert, CTX_DDL aber nicht aufrufbar (Rolle CTXAPP fehlt):"
                            + " Präferenzen und Section Groups lassen sich nicht anlegen.");
                }
            }
        }
        String powerful = powerfulHint(opt.isOwn() ? sessionPrivs : directPrivs, directPrivs, roles, opt.isOwn());
        if (powerful != null) {
            hint(InfoDoc.Tone.WARN, powerful);
        }
        if (!systemQuota.isEmpty()) {
            hint(InfoDoc.Tone.WARN, "Quota auch auf " + String.join(", ", systemQuota) + ": dort gehören keine"
                    + " Anwendungsobjekte hin – in DDL keinen dieser Tablespaces angeben"
                    + (defTs == null || SYSTEM_TABLESPACES.contains(defTs) ? "." : " (Standard ist " + defTs + ")."));
        }
    }

    /**
     * Hinweis auf weitreichende Systemrechte (Liste {@link #POWERFUL} und alles mit „ANY“). {@code effective} sind die
     * wirksamen Rechte, {@code direct} die direkt vergebenen; beim fremden Schema sind beide gleich (nur direkt).
     */
    static String powerfulHint(Set<String> effective, Set<String> direct, Set<String> roles, boolean own) {
        List<String> dir = new ArrayList<String>();
        List<String> viaRole = new ArrayList<String>();
        for (String p : new java.util.TreeSet<String>(effective)) {
            if (p == null || !(POWERFUL.contains(p) || p.contains(" ANY "))) {
                continue;
            }
            if (direct.contains(p)) {
                dir.add(p);
            } else {
                viaRole.add(p);
            }
        }
        if (dir.isEmpty() && viaRole.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<String>();
        if (!dir.isEmpty()) {
            parts.add((own ? "direkt: " : "direkt vergeben: ") + limit(dir, 12));
        }
        if (!viaRole.isEmpty()) {
            List<String> r = new ArrayList<String>(new java.util.TreeSet<String>(roles));
            parts.add((r.size() == 1 ? "über Rolle " + r.get(0) : r.isEmpty() ? "über Rollen" : "über Rollen ("
                    + limit(r, 4) + ")") + ": " + limit(viaRole, 12));
        }
        return "Weitreichende Rechte, die über ein Anwendungsschema hinausgehen – " + String.join("; ", parts)
                + ". Skripte nicht darauf bauen: in einer anderen Umgebung fehlen sie meist"
                + (roles.contains("DBA") ? " (Rolle DBA)." : ".");
    }

    // ------------------------------------------------------------------ 4 Objekte

    private void objects(InfoDoc out) {
        group = 4;
        out.h1(CH_OBJECTS);
        List<String[]> oc = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:objcount")) {
            oc.add(new String[] {v(r, 0), v(r, 1), "0".equals(v(r, 2)) ? "" : v(r, 2)});
        }
        table(out, Arrays.asList("Objektart", "Anzahl", "ungültig"), oc, "keine Objekte", true);
        failed(out, "CI:objcount", "Objekte");

        List<String[]> inv = new ArrayList<String[]>();
        List<String> invNames = new ArrayList<String>();
        for (String[] r : rows(d, "CI:invalid")) {
            inv.add(new String[] {v(r, 0), v(r, 1), v(r, 2)});
            invNames.add(v(r, 1) + " (" + v(r, 0) + ")");
        }
        if (!inv.isEmpty()) {
            out.h2("Ungültige Objekte");
            out.table(Arrays.asList("Art", "Objekt", "Status"), inv, null);
            hint(InfoDoc.Tone.WARN, "Ungültige Objekte: " + limit(invNames, 8)
                    + "; Fehler in Kapitel 4.");
        }
        List<String[]> er = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:errors")) {
            if (er.size() >= 300) {
                break;
            }
            er.add(new String[] {v(r, 1) + " (" + v(r, 0) + ")", v(r, 2) + ":" + v(r, 3), v(r, 4), trimAll(v(r, 5))});
        }
        if (!er.isEmpty()) {
            out.h2("Kompilierfehler");
            out.table(Arrays.asList("Objekt", "Zeile:Spalte", "Art", "Meldung"), er, null);
        }
        // Größe
        Map<String, Long> seg = segments();
        if (!seg.isEmpty()) {
            long total = 0;
            for (long b : seg.values()) {
                total += b;
            }
            out.h2("Belegter Platz");
            List<Map.Entry<String, Long>> top = new ArrayList<Map.Entry<String, Long>>(seg.entrySet());
            top.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            List<String[]> tr = new ArrayList<String[]>();
            for (int i = 0; i < Math.min(10, top.size()); i++) {
                tr.add(new String[] {top.get(i).getKey(), mb(top.get(i).getValue())});
            }
            out.para("Zusammen " + mb(total) + " in " + seg.size() + " Segmenten; die größten:");
            out.table(Arrays.asList("Segment", "Größe"), tr, new boolean[] {false, true});
        }
        failed(out, opt.isOwn() ? "CI:segments" : "CI:segments_f", "Segmente");
    }

    /** Größe je Segmentname (Tabellen samt Partitionen, LOBs, Indizes) und Tabellengrößen ins Modell. */
    private Map<String, Long> segments() {
        Map<String, String> lobSeg = new HashMap<String, String>();
        Map<String, String> lobCol = new HashMap<String, String>();
        for (String[] r : rows(d, "CI:lobs")) {
            lobSeg.put(v(r, 3), v(r, 0));
            lobCol.put(v(r, 3), v(r, 0) + "." + v(r, 1));
        }
        Map<String, Long> seg = new LinkedHashMap<String, Long>();
        for (String[] r : rows(d, opt.isOwn() ? "CI:segments" : "CI:segments_f")) {
            String name = v(r, 0);
            if (name == null) {
                continue;
            }
            String type = nz(v(r, 1)).replace(" PARTITION", "").replace(" SUBPARTITION", "");
            String label;
            if (type.equals("LOBSEGMENT") && lobCol.containsKey(name)) {
                label = name + " (LOB von " + lobCol.get(name) + ")";
            } else if (type.equals("TABLE") && name.matches("MDRT_[0-9A-F]+\\$")) {
                label = name + " (Hilfstabelle eines räumlichen Index)";
            } else {
                label = name + " (" + type + ")";
            }
            seg.merge(label, InfoReader.n(v(r, 2)), Long::sum);
        }
        for (String[] r : rows(d, opt.isOwn() ? "CI:segments" : "CI:segments_f")) {
            String name = v(r, 0);
            String type = nz(v(r, 1));
            String table = type.startsWith("TABLE") ? name : type.startsWith("LOB") ? lobSeg.get(name) : null;
            InfoModel.Table t = table == null ? null : m.tables.get(table);
            if (t != null) {
                t.bytes = Math.max(0, t.bytes) + InfoReader.n(v(r, 2));
            }
        }
        return seg;
    }

    // ------------------------------------------------------------------ 5 Tabellen

    private void tables(InfoDoc out) {
        out.h1(CH_TABLES);
        failed(out, "CI:tables", "Tabellen");
        failed(out, "CI:columns", "Spalten");
        failed(out, "CI:constraints", "Constraints");
        failed(out, "CI:indexes", "Indizes");
        if (m.tables.isEmpty()) {
            out.missing("Das Schema hat keine Tabellen.");
            return;
        }
        List<String[]> ov = new ArrayList<String[]>();
        for (InfoModel.Table t : m.tables.values()) {
            if (!shown("TABLE " + t.name)) {
                continue;
            }
            InfoModel.Constraint pk = t.primaryKey();
            ov.add(new String[] {t.name + tag("TABLE " + t.name), t.rows == null ? "" : t.rows,
                String.valueOf(t.columns.size()), pk == null ? "" : pk.columns, oneLine(t.comment)});
        }
        if (ov.isEmpty()) {
            out.missing("Keine neuen oder geänderten Tabellen.");
            return;
        }
        out.para(focus == null ? "Übersicht (Zeilen laut Statistik):"
                : "Nur die neuen und geänderten Tabellen (Zeilen laut Statistik):");
        out.table(Arrays.asList("Tabelle", "Zeilen", "Spalten", "Primärschlüssel", "Kommentar"), ov,
                new boolean[] {false, true, true, false, false});
        for (InfoModel.Table t : m.tables.values()) {
            if (!shown("TABLE " + t.name)) {
                continue;
            }
            out.h2(t.name);
            mark(out, "TABLE " + t.name);
            out.para(t.comment);
            out.para(tableLine(t), InfoDoc.Tone.MUTED);
            List<String[]> cols = new ArrayList<String[]>();
            for (InfoModel.Column c : t.columns) {
                cols.add(new String[] {c.name, c.typeWithFlags(), c.nullable ? "ja" : "nein",
                    c.def, c.comment});
            }
            out.table(Arrays.asList("Spalte", "Typ", "NULL", "Vorgabe", "Kommentar"), cols, null);
            if (!t.constraints.isEmpty()) {
                List<String[]> cr = new ArrayList<String[]>();
                for (InfoModel.Constraint c : t.constraints) {
                    String ref = "";
                    if ("R".equals(c.type)) {
                        ref = (c.rOwner != null && !c.rOwner.equals(opt.getOwner()) ? c.rOwner + "." : "") + c.rTable
                                + "(" + nz(c.rColumns) + ")"
                                + (c.deleteRule != null && !"NO ACTION".equals(c.deleteRule) ? ", ON DELETE " + c.deleteRule : "");
                    } else if ("C".equals(c.type)) {
                        ref = nz(c.condition);
                    }
                    cr.add(new String[] {c.name, c.typeLabel(), c.columns, ref, c.state()});
                }
                out.table(Arrays.asList("Constraint", "Art", "Spalten", "Verweis / Bedingung", "Zustand"), cr, null);
            }
            if (!t.indexes.isEmpty()) {
                List<String[]> ir = new ArrayList<String[]>();
                for (InfoModel.Index x : t.indexes) {
                    List<String> note = new ArrayList<String>();
                    if (x.backs != null) {
                        note.add("für " + x.backs);
                    }
                    if (x.parameters != null) {
                        note.add("PARAMETERS ('" + x.parameters + "')");
                    }
                    if (x.partitioned) {
                        note.add("partitioniert");
                    }
                    if (x.status != null && !"VALID".equals(x.status) && !"N/A".equals(x.status)) {
                        note.add(x.status);
                    }
                    if (x.opStatus != null && !"VALID".equals(x.opStatus)) {
                        note.add("Domain " + x.opStatus);
                    }
                    ir.add(new String[] {x.name, x.kind(), x.columns, String.join(" · ", note)});
                }
                out.table(Arrays.asList("Index", "Art", "Spalten", "Hinweis"), ir, null);
            }
            if (!t.triggers.isEmpty()) {
                List<String> tg = new ArrayList<String>();
                for (InfoModel.Trigger g : t.triggers) {
                    tg.add("Trigger " + g.name + " (" + nz(g.type) + ", " + nz(g.event) + ")"
                            + ("ENABLED".equals(g.status) ? "" : " – " + g.status)
                            + (geoRasterTrigger(g.name) ? "; von GeoRaster angelegt, nicht selbst ändern" : "")
                            + "; Text in Kapitel 7");
                }
                out.bullets(tg);
            }
        }
    }

    private String tableLine(InfoModel.Table t) {
        List<String> p = new ArrayList<String>();
        if (t.rows == null) {
            p.add("Zeilen: unbekannt (keine Statistik)");
        } else {
            p.add("Zeilen: " + t.rows + " (Statistik " + nz(t.analyzed) + (t.stale ? ", veraltet" : "") + ")");
        }
        if (t.bytes >= 0) {
            p.add("Größe: " + mb(t.bytes));
        }
        if (t.temporary) {
            p.add("temporär (" + ("SYS$SESSION".equals(t.duration) ? "ON COMMIT PRESERVE ROWS" : "ON COMMIT DELETE ROWS") + ")");
        }
        if (t.external) {
            p.add("externe Tabelle");
        }
        if (t.iot) {
            p.add("indexorganisiert (IOT)");
        }
        if (t.partitionInfo != null) {
            p.add("partitioniert: " + t.partitionInfo);
        }
        if (t.compression != null && "ENABLED".equals(t.compression)) {
            p.add("komprimiert");
        }
        for (String[] r : rows(d, "CI:georaster")) {
            if (t.name.equals(v(r, 0))) {
                p.add("GeoRaster: " + v(r, 1) + " (" + nz(v(r, 3)) + " Raster, Rasterdatentabelle " + v(r, 2) + ")");
            }
            if (t.name.equals(v(r, 2))) {
                p.add("Rasterdatentabelle von " + v(r, 0) + "." + v(r, 1) + " (von GeoRaster gefüllt)");
            }
        }
        for (InfoModel.AutoInc a : m.autoIncOf(t.name)) {
            if ("Identity".equals(a.kind)) {
                p.add("Identity: " + a.column + (a.generation == null ? "" : " (GENERATED " + a.generation + ")"));
            } else if ("Trigger".equals(a.kind)) {
                p.add("Autoinkrement: " + (a.column == null ? "?" : a.column) + " aus " + a.sequence + " über Trigger "
                        + a.trigger);
            } else {
                p.add("Autoinkrement: " + a.column + " aus " + a.sequence + " (DEFAULT)");
            }
        }
        return String.join(" · ", p);
    }

    // ------------------------------------------------------------------ 6 Beziehungen

    private void relations(InfoDoc out) {
        out.h1(CH_RELATIONS);
        if (m.foreignKeys.isEmpty()) {
            out.missing("Keine Fremdschlüssel.");
        } else {
            List<String[]> fk = new ArrayList<String[]>();
            List<String> unindexed = new ArrayList<String>();
            for (InfoModel.Constraint c : m.foreignKeys) {
                boolean idx = hasIndex(m.tables.get(c.table), c.columnList());
                if (!idx) {
                    unindexed.add(c.table + "(" + c.columns + ")");
                }
                fk.add(new String[] {c.table + "(" + c.columns + ")",
                    (c.rOwner != null && !c.rOwner.equals(opt.getOwner()) ? c.rOwner + "." : "") + c.rTable + "("
                            + nz(c.rColumns) + ")",
                    c.name, c.deleteRule == null ? "" : c.deleteRule, idx ? "ja" : "nein"});
            }
            out.table(Arrays.asList("Kind (Spalten)", "Eltern (Spalten)", "Constraint", "ON DELETE", "Index auf Kind"),
                    fk, null);
            if (!unindexed.isEmpty()) {
                hint(InfoDoc.Tone.PLAIN, "Fremdschlüssel ohne Index auf der Kindspalte: " + limit(unindexed, 8) + ".");
            }
        }
        Set<String> linked = new HashSet<String>();
        for (InfoModel.Constraint c : m.foreignKeys) {
            linked.add(c.table);
            linked.add(c.rTable);
        }
        List<String> alone = new ArrayList<String>();
        for (String t : m.tables.keySet()) {
            if (!linked.contains(t)) {
                alone.add(t);
            }
        }
        if (!alone.isEmpty() && !m.foreignKeys.isEmpty()) {
            out.para("Ohne Fremdschlüssel (weder Kind noch Eltern): " + String.join(", ", alone) + ".");
        }
        List<String> noPk = new ArrayList<String>();
        for (InfoModel.Table t : m.tables.values()) {
            if (t.primaryKey() == null && !t.temporary && !t.external) {
                noPk.add(t.name);
            }
        }
        if (!noPk.isEmpty()) {
            out.para("Ohne Primärschlüssel: " + String.join(", ", noPk) + ".");
            hint(InfoDoc.Tone.PLAIN, "Tabellen ohne Primärschlüssel: " + limit(noPk, 10) + ".");
        }
    }

    private static boolean hasIndex(InfoModel.Table t, List<String> cols) {
        if (t == null || cols.isEmpty()) {
            return false;
        }
        for (InfoModel.Index x : t.indexes) {
            List<String> ic = x.columnList();
            if (ic.size() >= cols.size() && new HashSet<String>(ic.subList(0, cols.size())).equals(new HashSet<String>(cols))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 7 Code und weitere Objekte

    private void code(InfoDoc out) {
        out.h1(CH_CODE);
        if (focus != null && !anyShown("VIEW ") && !anyShown("MVIEW ") && !anyShown("SEQUENCE ")
                && !anyShown("SYNONYM ") && !anyShown("TYPE ") && !anyShown("PACKAGE ") && !anyShown("PROCEDURE ")
                && !anyShown("FUNCTION ") && !anyShown("TRIGGER ") && !anyShown("JOB ") && !anyShown("DBLINK ")) {
            out.missing("Keine neuen oder geänderten Views, Sequenzen, Typen, PL/SQL-Einheiten, Trigger oder Jobs.");
            return;
        }
        views(out);
        mviews(out);
        sequences(out);
        synonyms(out);
        types(out);
        plsql(out);
        triggers(out);
        jobs(out);
        links(out);
    }

    private void views(InfoDoc out) {
        if (!anyShown("VIEW ")) {
            return;
        }
        out.h2("Views");
        List<String[]> rs = rows(d, "CI:views");
        if (rs.isEmpty()) {
            out.missing(failText("CI:views", "Keine Views."));
            return;
        }
        for (String[] r : rs) {
            String name = v(r, 0);
            if (!shown("VIEW " + name)) {
                continue;
            }
            out.h3(name);
            mark(out, "VIEW " + name);
            out.para(v(r, 1));
            out.para("Spalten: " + columnList(m.otherColumns.get(name)), InfoDoc.Tone.MUTED);
            out.code("sql", "CREATE OR REPLACE VIEW " + name + " AS\n" + rtrim(v(r, 2)) + ";");
        }
    }

    private void mviews(InfoDoc out) {
        List<String[]> rs = rows(d, "CI:mviews");
        if (rs.isEmpty() || !anyShown("MVIEW ")) {
            return;
        }
        out.h2("Materialized Views");
        for (String[] r : rs) {
            String name = v(r, 0);
            if (!shown("MVIEW " + name)) {
                continue;
            }
            out.h3(name);
            mark(out, "MVIEW " + name);
            out.para("Refresh " + nz(v(r, 1)) + " " + nz(v(r, 2)) + " · Aufbau " + nz(v(r, 3)) + " · zuletzt "
                    + nz(v(r, 4)) + " · " + nz(v(r, 5)) + ("Y".equals(v(r, 6)) ? " · änderbar" : ""), InfoDoc.Tone.MUTED);
            out.para("Spalten: " + columnList(m.otherColumns.get(name)), InfoDoc.Tone.MUTED);
            out.code("sql", "CREATE MATERIALIZED VIEW " + name + " AS\n" + rtrim(v(r, 7)) + ";");
        }
    }

    /** Hilfssequenz eines räumlichen Index (R-Baum), z. B. {@code MDRS_1550F$}. */
    static boolean spatialHelper(String sequence) {
        return sequence != null && sequence.matches("MDRS_[0-9A-F]+\\$");
    }

    private void sequences(InfoDoc out) {
        if (!anyShown("SEQUENCE ")) {
            return;
        }
        out.h2("Sequenzen");
        int helpers = 0;
        for (String n : m.sequences.keySet()) {
            if (spatialHelper(n)) {
                helpers++;
            }
        }
        if (m.sequences.size() == helpers) {
            out.missing(failText("CI:sequences", "Keine eigenen Sequenzen."));
        }
        if (helpers > 0) {
            out.para("Ausgeblendet: " + count(helpers, "Hilfssequenz", "Hilfssequenzen") + " räumlicher Indizes (MDRS_…$),"
                    + " von Oracle Spatial gepflegt.", InfoDoc.Tone.MUTED);
        }
        if (m.sequences.size() == helpers) {
            return;
        }
        List<String[]> sr = new ArrayList<String[]>();
        for (InfoModel.Sequence s : m.sequences.values()) {
            if (spatialHelper(s.name) || !shown("SEQUENCE " + s.name)) {
                continue;
            }
            sr.add(new String[] {s.name + tag("SEQUENCE " + s.name), s.last, s.inc, "0".equals(s.cache) ? "NOCACHE" : s.cache,
                s.min + " … " + (bigMax(s.max) ? "Standard" : s.max), "Y".equals(s.cycle) ? "ja" : "nein",
                s.usedBy == null ? "" : s.usedBy});
        }
        out.table(Arrays.asList("Sequence", "nächster Wert ab", "Schritt", "Cache", "Bereich", "Zyklus", "gehört zu"), sr,
                new boolean[] {false, true, true, true, false, false, false});
    }

    private void synonyms(InfoDoc out) {
        List<String[]> sy = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:synonyms")) {
            if (shown("SYNONYM " + v(r, 1))) {
                sy.add(new String[] {v(r, 1) + tag("SYNONYM " + v(r, 1)), v(r, 2) + "." + v(r, 3)
                    + (v(r, 4) == null ? "" : "@" + v(r, 4))});
            }
        }
        List<String[]> ps = new ArrayList<String[]>();
        for (String[] r : focus != null ? new ArrayList<String[]>() : rows(d, "CI:pubsyn")) {
            ps.add(new String[] {"PUBLIC." + v(r, 1), v(r, 2) + "." + v(r, 3)});
        }
        if (sy.isEmpty() && ps.isEmpty()) {
            return;
        }
        out.h2("Synonyme");
        if (!sy.isEmpty()) {
            out.table(Arrays.asList("Synonym", "Ziel"), sy, null);
        }
        if (!ps.isEmpty()) {
            out.para("Öffentliche Synonyme auf Objekte dieses Schemas:");
            out.table(Arrays.asList("Synonym", "Ziel"), ps, null);
        }
    }

    private void types(InfoDoc out) {
        List<String[]> rs = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:types")) {
            if (shown("TYPE " + v(r, 0))) {
                rs.add(r);
            }
        }
        if (rs.isEmpty()) {
            return;
        }
        out.h2("Typen");
        List<String[]> tr = new ArrayList<String[]>();
        for (String[] r : rs) {
            tr.add(new String[] {v(r, 0) + tag("TYPE " + v(r, 0)), v(r, 1), v(r, 2), v(r, 3),
                v(r, 6) == null ? "" : v(r, 6)});
        }
        out.table(Arrays.asList("Typ", "Art", "Attribute", "Methoden", "Obertyp"), tr,
                new boolean[] {false, false, true, true, false});
        for (String[] r : rs) {
            String spec = m.source.get("TYPE " + v(r, 0));
            if (spec != null) {
                out.h3(v(r, 0));
                mark(out, "TYPE " + v(r, 0));
                out.code("sql", "CREATE OR REPLACE " + rtrim(spec) + "\n/");
                body(out, "TYPE BODY", v(r, 0));
            }
        }
    }

    private void plsql(InfoDoc out) {
        if (!anyShown("PACKAGE ") && !anyShown("PROCEDURE ") && !anyShown("FUNCTION ")) {
            return;
        }
        out.h2("PL/SQL");
        Map<String, String[]> units = new TreeMap<String, String[]>();
        Set<String> invalid = new HashSet<String>();
        for (String[] r : rows(d, "CI:invalid")) {
            invalid.add(v(r, 0) + " " + v(r, 1));
        }
        for (Map.Entry<String, Long> e : m.sourceLines.entrySet()) {
            String key = e.getKey();
            int sp = key.lastIndexOf(' ');
            String type = key.substring(0, sp);
            String name = key.substring(sp + 1);
            if (type.equals("TRIGGER") || type.startsWith("TYPE")) {
                continue;
            }
            String base = type.replace(" BODY", "");
            if (!shown(base + " " + name)) {
                continue;
            }
            String[] u = units.computeIfAbsent(base + " " + name, k -> new String[] {name, label(base), "", "", ""});
            if (type.endsWith("BODY")) {
                u[3] = String.valueOf(e.getValue());
            } else {
                u[2] = String.valueOf(e.getValue());
            }
            if (invalid.contains(type + " " + name)) {
                u[4] = u[4].isEmpty() ? "ungültig (" + type + ")" : u[4] + ", " + type;
            }
        }
        if (units.isEmpty()) {
            out.missing(failText("CI:srclines", "Keine Packages, Prozeduren oder Funktionen."));
            return;
        }
        for (Map.Entry<String, String[]> e : units.entrySet()) {
            String mk = tag(e.getKey()).trim();
            if (!mk.isEmpty()) {
                String[] u = e.getValue();
                u[4] = u[4].isEmpty() ? mk.substring(1, mk.length() - 1) : u[4] + ", " + mk.substring(1, mk.length() - 1);
            }
        }
        out.table(Arrays.asList("Einheit", "Art", "Zeilen Spezifikation", "Zeilen Body", "Status"),
                new ArrayList<String[]>(units.values()), new boolean[] {false, false, true, true, false});
        for (String[] u : units.values()) {
            if (!"Package".equals(u[1])) {
                continue;
            }
            out.h3("Package " + u[0]);
            mark(out, "PACKAGE " + u[0]);
            String spec = m.source.get("PACKAGE " + u[0]);
            if (spec != null) {
                out.code("sql", "CREATE OR REPLACE " + rtrim(spec) + "\n/");
            }
            body(out, "PACKAGE BODY", u[0]);
        }
        List<String> sigs = new ArrayList<String>();
        for (String sig : signatures()) {
            String unit = sig.replaceAll("^(PROCEDURE|FUNCTION) ([^ (;]+).*$", "$1 $2");
            if (shown(unit)) {
                sigs.add(sig);
            }
        }
        if (!sigs.isEmpty()) {
            out.h3("Prozeduren und Funktionen");
            out.code("sql", String.join("\n", sigs));
            if (opt.isBodies()) {
                for (String[] u : units.values()) {
                    String type = "Prozedur".equals(u[1]) ? "PROCEDURE" : "Funktion".equals(u[1]) ? "FUNCTION" : null;
                    String src = type == null ? null : m.source.get(type + " " + u[0]);
                    if (src != null) {
                        out.h3(u[1] + " " + u[0]);
                        out.code("sql", "CREATE OR REPLACE " + rtrim(src) + "\n/");
                    }
                }
            }
        }
        failed(out, "CI:source", "Quelltext");
    }

    private void body(InfoDoc out, String type, String name) {
        Long lines = m.sourceLines.get(type + " " + name);
        if (lines == null) {
            return;
        }
        String src = m.source.get(type + " " + name);
        if (opt.isBodies() && src != null) {
            out.code("sql", "CREATE OR REPLACE " + rtrim(src) + "\n/");
        } else {
            out.para("Body: " + lines + " Zeilen (nicht enthalten).", InfoDoc.Tone.MUTED);
        }
    }

    /** Kopfzeilen eigenständiger Prozeduren und Funktionen aus ALL_ARGUMENTS. */
    private List<String> signatures() {
        Map<String, List<String[]>> byObject = new LinkedHashMap<String, List<String[]>>();
        for (String[] r : rows(d, "CI:args")) {
            byObject.computeIfAbsent(v(r, 0) + "#" + nz(v(r, 1)), k -> new ArrayList<String[]>()).add(r);
        }
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String[]>> e : byObject.entrySet()) {
            String name = e.getKey().substring(0, e.getKey().indexOf('#'));
            String ret = null;
            List<String> params = new ArrayList<String>();
            for (String[] r : e.getValue()) {
                if ("0".equals(v(r, 2)) && v(r, 3) == null) {
                    ret = argType(r);
                } else if (v(r, 3) != null) {
                    params.add(v(r, 3) + " " + nz(v(r, 4)).replace("/", " ") + " " + argType(r)
                            + ("Y".equals(v(r, 10)) ? " DEFAULT …" : ""));
                }
            }
            out.add((ret == null ? "PROCEDURE " : "FUNCTION ") + name
                    + (params.isEmpty() ? "" : "(" + String.join(", ", params) + ")")
                    + (ret == null ? "" : " RETURN " + ret) + ";");
        }
        // ab 18c führt ALL_ARGUMENTS Prozeduren ohne Parameter nicht mehr
        Set<String> seen = new HashSet<String>();
        for (String k : byObject.keySet()) {
            seen.add(k.substring(0, k.indexOf('#')));
        }
        for (String key : m.sourceLines.keySet()) {
            if (key.startsWith("PROCEDURE ") && !seen.contains(key.substring(10))) {
                out.add("PROCEDURE " + key.substring(10) + ";");
            }
        }
        return out;
    }

    private static String argType(String[] r) {
        String typeName = v(r, 7);
        if (typeName != null) {
            return (v(r, 6) == null ? "" : v(r, 6) + ".") + typeName + (v(r, 8) == null ? "" : "." + v(r, 8));
        }
        String pls = v(r, 9);
        return pls != null ? pls : nz(v(r, 5));
    }

    private void triggers(InfoDoc out) {
        if (m.triggers.isEmpty() || !anyShown("TRIGGER ")) {
            return;
        }
        out.h2("Trigger");
        for (InfoModel.Trigger g : m.triggers) {
            if (!shown("TRIGGER " + g.name)) {
                continue;
            }
            out.h3(g.name + (g.table == null ? "" : " (" + g.table + ")"));
            mark(out, "TRIGGER " + g.name);
            out.para(nz(g.type) + " · " + nz(g.event) + " · " + nz(g.baseType) + " · " + nz(g.status)
                    + (g.when == null ? "" : " · WHEN " + g.when)
                    + (geoRasterTrigger(g.name) ? " · von GeoRaster angelegt (DML-Trigger der Rastertabelle)" : ""),
                    InfoDoc.Tone.MUTED);
            if (g.source != null) {
                out.code("sql", "CREATE OR REPLACE " + rtrim(g.source) + "\n/");
            }
        }
    }

    /** DML-Trigger, den GeoRaster für eine Tabelle mit SDO_GEORASTER-Spalte anlegt. */
    static boolean geoRasterTrigger(String name) {
        return name != null && name.startsWith("GRDMLTR_");
    }

    private void jobs(InfoDoc out) {
        List<String[]> rs = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:jobs")) {
            if (shown("JOB " + v(r, 0))) {
                rs.add(r);
            }
        }
        if (rs.isEmpty()) {
            return;
        }
        out.h2("Scheduler-Jobs");
        List<String[]> jr = new ArrayList<String[]>();
        for (String[] r : rs) {
            jr.add(new String[] {v(r, 0) + tag("JOB " + v(r, 0)), v(r, 1), yes(v(r, 2)), v(r, 3),
                v(r, 4) != null ? v(r, 4) : v(r, 5), v(r, 6), v(r, 8)});
        }
        out.table(Arrays.asList("Job", "Art", "aktiv", "Zustand", "Zeitplan", "nächster Lauf", "Aktion"), jr, null);
    }

    private void links(InfoDoc out) {
        List<String[]> rs = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:dblinks")) {
            if (shown("DBLINK " + v(r, 0))) {
                rs.add(r);
            }
        }
        if (rs.isEmpty()) {
            return;
        }
        out.h2("Datenbank-Links");
        List<String[]> lr = new ArrayList<String[]>();
        for (String[] r : rs) {
            lr.add(new String[] {v(r, 0) + tag("DBLINK " + v(r, 0)), v(r, 1), v(r, 2), v(r, 3)});
        }
        out.table(Arrays.asList("Link", "Benutzer", "Ziel", "angelegt"), lr, null);
    }

    // ------------------------------------------------------------------ 8 Spatial

    private void spatial(InfoDoc out) {
        out.h1(CH_SPATIAL);
        InfoReader.Result meta = d.get("CI:sdometa");
        if (meta != null && !meta.ok()) {
            out.missing("USER_SDO_GEOM_METADATA nicht lesbar (" + meta.error() + ") – Oracle Spatial fehlt oder ist nicht"
                    + " freigegeben.");
        }
        Map<String, String> srsNames = new HashMap<String, String>();
        for (String[] r : rows(d, "CI:srs")) {
            srsNames.put(v(r, 0), v(r, 1));
        }
        Map<String, String[]> geo = new LinkedHashMap<String, String[]>();
        Map<String, String> tolerance = new LinkedHashMap<String, String>();
        Map<String, Integer> sridUse = new LinkedHashMap<String, Integer>();
        List<String> orphans = new ArrayList<String>();
        for (String[] r : rows(d, "CI:sdometa")) {
            String key = v(r, 0) + "." + v(r, 1);
            boolean exists = m.tables.containsKey(v(r, 0)) || m.otherColumns.containsKey(v(r, 0));
            String[] g = geo.get(key);
            if (g == null) {
                String srid = v(r, 2);
                g = new String[] {v(r, 0), v(r, 1), srid == null ? "NULL" : srid,
                    srid == null ? "" : nz(srsNames.get(srid)), "", "", exists ? "" : "Tabelle fehlt"};
                geo.put(key, g);
                if (exists) {
                    sridUse.merge(srid == null ? "NULL" : srid, 1, Integer::sum);
                } else {
                    orphans.add(key);
                }
            }
            if (v(r, 3) == null && v(r, 6) == null) {
                continue;   // Eintrag ohne Dimensionen (äußerer Join)
            }
            String dim = nz(v(r, 3)) + " " + dec(v(r, 4)) + " … " + dec(v(r, 5));
            g[4] = g[4].isEmpty() ? dim : g[4] + "; " + dim;
            g[5] = g[5].isEmpty() ? dec(v(r, 6)) : g[5].contains(dec(v(r, 6))) ? g[5] : g[5] + " / " + dec(v(r, 6));
            if (exists) {
                tolerance.put(dec(v(r, 6)), "");
            }
        }
        for (String[] g : geo.values()) {
            if (g[4].isEmpty()) {
                g[4] = "(keine)";
            }
        }
        // räumliche Indizes je Tabelle und Spalte
        Set<String> indexed = new HashSet<String>();
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Index x : t.indexes) {
                if (x.isSpatial()) {
                    for (String c : x.columnList()) {
                        String key = t.name + "." + c;
                        indexed.add(key);
                        String[] g = geo.get(key);
                        if (g != null) {
                            g[6] = x.name + (x.parameters == null ? "" : " (" + x.parameters + ")");
                        }
                    }
                }
            }
        }
        List<String> noMeta = new ArrayList<String>();
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Column c : t.columns) {
                if ("SDO_GEOMETRY".equals(c.dataType) && !geo.containsKey(t.name + "." + c.name)) {
                    noMeta.add(t.name + "." + c.name);
                }
            }
        }
        if (geo.isEmpty() && noMeta.isEmpty()) {
            out.missing("Keine Geometriespalten.");
        }
        if (!orphans.isEmpty()) {
            hint(InfoDoc.Tone.WARN, "Einträge in USER_SDO_GEOM_METADATA ohne Tabelle: " + limit(orphans, 8)
                    + " – Reste gelöschter Tabellen; vor dem Anlegen einer gleichnamigen Tabelle mit Metadaten löschen"
                    + " (sonst ORA-13223).");
        }
        if (!geo.isEmpty()) {
            out.table(Arrays.asList("Tabelle", "Spalte", "SRID", "Koordinatensystem", "Dimensionen", "Toleranz",
                    "räumlicher Index"), new ArrayList<String[]>(geo.values()), null);
            if (!orphans.isEmpty()) {
                out.para("Ohne Tabelle (nur noch in USER_SDO_GEOM_METADATA): " + String.join(", ", orphans) + ".");
            }
            List<String> s = new ArrayList<String>();
            if (sridUse.isEmpty()) {
                s.add("keine Geometriespalte mit Metadaten");
            }
            for (Map.Entry<String, Integer> e : sridUse.entrySet()) {
                String n = srsNames.get(e.getKey());
                s.add("SRID " + e.getKey() + (n == null ? "" : " (" + n + ")") + " in " + e.getValue()
                        + (e.getValue() == 1 ? " Spalte" : " Spalten"));
            }
            hint(InfoDoc.Tone.PLAIN, "Spatial: " + String.join(", ", s) + (tolerance.isEmpty() ? "" : "; Toleranz "
                    + String.join(" / ", tolerance.keySet())) + ".");
            List<String> noIdx = new ArrayList<String>();
            for (String k : geo.keySet()) {
                if (!indexed.contains(k) && m.tables.containsKey(k.substring(0, k.indexOf('.')))) {
                    noIdx.add(k);
                }
            }
            if (!noIdx.isEmpty()) {
                out.para("Ohne räumlichen Index: " + String.join(", ", noIdx) + ".");
                hint(InfoDoc.Tone.PLAIN, "Geometriespalten ohne räumlichen Index (SDO_FILTER/SDO_RELATE brauchen einen): "
                        + limit(noIdx, 8) + ".");
            }
        }
        if (!noMeta.isEmpty()) {
            out.para("Geometriespalten ohne Eintrag in USER_SDO_GEOM_METADATA: " + String.join(", ", noMeta) + ".");
            hint(InfoDoc.Tone.WARN, "Geometriespalten ohne Eintrag in USER_SDO_GEOM_METADATA (kein räumlicher Index"
                    + " möglich): " + limit(noMeta, 8) + ".");
        }
        List<String[]> gr = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:georaster")) {
            gr.add(new String[] {v(r, 0), v(r, 1), v(r, 2), v(r, 3)});
        }
        if (!gr.isEmpty()) {
            out.h2("GeoRaster");
            out.table(Arrays.asList("Tabelle", "Spalte", "Rasterdatentabelle", "Raster"), gr,
                    new boolean[] {false, false, false, true});
        }
    }

    // ------------------------------------------------------------------ 9 Oracle Text und JSON

    private void text(InfoDoc out) {
        out.h1(CH_TEXT);
        out.h2("Oracle Text");
        InfoReader.Result idx = d.get("CI:ctxidx");
        if (idx == null || !idx.ok()) {
            out.missing("CTX-Sichten nicht lesbar" + (idx == null ? "" : " (" + idx.error() + ")")
                    + " – Oracle Text fehlt oder ist nicht freigegeben.");
        } else if (idx.rows().isEmpty()) {
            out.missing("Keine Text-Indizes.");
        } else {
            InfoSource.Rows r = idx.rows();
            List<String[]> ir = new ArrayList<String[]>();
            Map<String, Integer> byType = new TreeMap<String, Integer>();
            for (int i = 0; i < r.size(); i++) {
                String type = r.get(i, "IDX_TYPE");
                byType.merge(nz(type), 1, Integer::sum);
                String sync = r.get(i, "IDX_SYNC_TYPE");
                String every = r.get(i, "IDX_SYNC_INTERVAL");
                ir.add(new String[] {r.get(i, "IDX_NAME"), type, r.get(i, "IDX_TABLE") + "." + r.get(i, "IDX_TEXT_NAME"),
                    r.get(i, "IDX_STATUS"), r.get(i, "IDX_DOCID_COUNT"),
                    nz(sync) + (every == null ? "" : " " + every)});
            }
            out.table(Arrays.asList("Text-Index", "Art", "Tabelle.Spalte", "Status", "Dokumente", "Sync"), ir,
                    new boolean[] {false, false, false, false, true, false});
            List<String> ts = new ArrayList<String>();
            for (Map.Entry<String, Integer> e : byType.entrySet()) {
                ts.add(e.getKey() + " " + e.getValue());
            }
            hint(InfoDoc.Tone.PLAIN, "Oracle Text: " + count(r.size(), "Text-Index", "Text-Indizes") + " ("
                    + String.join(", ", ts)
                    + ") – Abfragen mit CONTAINS/CATSEARCH/MATCHES, Details in Kapitel 9.");
            Map<String, List<String>> objs = new LinkedHashMap<String, List<String>>();
            for (String[] o : rows(d, "CI:ctxobj")) {
                objs.computeIfAbsent(v(o, 0), k -> new ArrayList<String>()).add(v(o, 1) + ": " + v(o, 2));
            }
            if (!objs.isEmpty()) {
                List<String[]> br = new ArrayList<String[]>();
                for (Map.Entry<String, List<String>> e : objs.entrySet()) {
                    br.add(new String[] {e.getKey(), String.join(" · ", e.getValue())});
                }
                out.para("Bausteine je Index:");
                out.table(Arrays.asList("Text-Index", "Klassen und Objekte"), br, null);
            }
            List<String[]> vals = new ArrayList<String[]>();
            for (String[] o : rows(d, "CI:ctxval")) {
                vals.add(new String[] {v(o, 0), v(o, 1), v(o, 2), v(o, 3)});
            }
            if (!vals.isEmpty()) {
                out.para("Attribute der Bausteine:");
                out.table(Arrays.asList("Text-Index", "Klasse", "Attribut", "Wert"), vals, null);
            }
            textObjects(out);
        }
        out.h2("JSON");
        List<String[]> js = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:json")) {
            js.add(new String[] {v(r, 0), v(r, 1), v(r, 3), v(r, 2)});
        }
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Column c : t.columns) {
                if ("JSON".equals(c.dataType)) {
                    js.add(new String[] {t.name, c.name, "JSON", "Datentyp JSON"});
                }
            }
        }
        table(out, Arrays.asList("Tabelle", "Spalte", "Datentyp", "Format / Prüfung"), js, "Keine JSON-Spalten.");
        failed(out, "CI:json", "JSON-Spalten");
    }

    private void textObjects(InfoDoc out) {
        List<String[]> pr = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:ctxpref")) {
            pr.add(new String[] {v(r, 0), v(r, 1), v(r, 2)});
        }
        if (!pr.isEmpty()) {
            out.para("Präferenzen:");
            out.table(Arrays.asList("Präferenz", "Klasse", "Objekt"), pr, null);
        }
        Map<String, List<String>> secs = new LinkedHashMap<String, List<String>>();
        for (String[] r : rows(d, "CI:ctxsec")) {
            secs.computeIfAbsent(v(r, 0), k -> new ArrayList<String>()).add(v(r, 2) + " (" + v(r, 1)
                    + (v(r, 3) == null || v(r, 3).equals(v(r, 2)) ? "" : ", " + v(r, 3)) + ")");
        }
        List<String[]> sg = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:ctxsg")) {
            List<String> s = secs.get(v(r, 0));
            sg.add(new String[] {v(r, 0), v(r, 1), s == null ? "" : String.join(", ", s)});
        }
        if (!sg.isEmpty()) {
            out.para("Section Groups:");
            out.table(Arrays.asList("Section Group", "Art", "Abschnitte"), sg, null);
        }
        List<String[]> st = new ArrayList<String[]>();
        for (String[] r : rows(d, "CI:ctxstop")) {
            st.add(new String[] {v(r, 0), v(r, 1), v(r, 2)});
        }
        if (!st.isEmpty()) {
            out.para("Stopplisten:");
            out.table(Arrays.asList("Stoppliste", "Art", "Wörter"), st, new boolean[] {false, false, true});
        }
        List<String> more = new ArrayList<String>();
        for (String[] r : rows(d, "CI:ctxthes")) {
            more.add("Thesaurus " + v(r, 0));
        }
        for (String[] r : rows(d, "CI:ctxpol")) {
            more.add("Extraktions-Policy " + v(r, 0));
        }
        if (!more.isEmpty()) {
            out.bullets(more);
        }
    }

    // ------------------------------------------------------------------ 10 Beispielzeilen

    private void samples(InfoDoc out) {
        if (!opt.isSamples()) {
            return;
        }
        out.h1(CH_SAMPLES);
        out.para("Je Tabelle bis zu " + InfoOptions.SAMPLE_ROWS + " Zeilen in beliebiger Reihenfolge, Werte auf "
                + InfoOptions.SAMPLE_CHARS + " Zeichen gekürzt, Geometrie als SDO_GEOMETRY(GTYPE, SRID), BLOB als Größe."
                + " Gestürzt: eine Zeile je Spalte.", InfoDoc.Tone.MUTED);
        for (Map.Entry<String, InfoReader.Result> e : d.getSamples().entrySet()) {
            out.h2(e.getKey());
            InfoReader.Result r = e.getValue();
            if (!r.ok()) {
                out.missing("Nicht lesbar: " + r.error());
                continue;
            }
            if (r.rows().isEmpty()) {
                out.missing("Keine Zeilen.");
                continue;
            }
            InfoModel.Table t = m.tables.get(e.getKey());
            int n = r.rows().size();
            List<String> head = new ArrayList<String>();
            head.add("Spalte");
            for (int i = 0; i < n; i++) {
                head.add("Zeile " + (i + 1));
            }
            List<String[]> body = new ArrayList<String[]>();
            int cols = t == null ? 0 : t.columns.size();
            for (int c = 0; c < cols; c++) {
                String[] row = new String[n + 1];
                row[0] = t.columns.get(c).name;
                for (int i = 0; i < n; i++) {
                    String val = r.rows().get(i, c);
                    row[i + 1] = val != null && val.length() >= InfoOptions.SAMPLE_CHARS ? val + " …[gekürzt]" : val;
                }
                body.add(row);
            }
            out.table(head, body, null);
        }
    }

    // ------------------------------------------------------------------ Anhang DDL

    private void ddl(InfoDoc out) {
        out.h1(CH_DDL);
        out.para("Bereinigt über DBMS_METADATA (ohne Speicher-, Segment- und Tablespace-Angaben, ohne Schemanamen),"
                + " dazu die Indizes, die nicht zu einem Constraint gehören, und die Kommentare. Views, Trigger und PL/SQL"
                + " stehen in Kapitel 7.", InfoDoc.Tone.MUTED);
        if (d.getDdlNote() != null) {
            out.para("Gelesen: " + d.getDdlNote() + ".", InfoDoc.Tone.MUTED);
        }
        if (d.getDdlProblem() != null) {
            out.missing(d.getDdlProblem());
        }
        boolean anyTable = false;
        for (String table : d.getTableDdl().keySet()) {
            anyTable |= shown("TABLE " + table);
        }
        if (anyTable) {
            out.h2("Tabellen");
        }
        for (Map.Entry<String, InfoReader.Result> e : d.getTableDdl().entrySet()) {
            String table = e.getKey();
            if (!shown("TABLE " + table)) {
                continue;
            }
            out.h3(table);
            InfoReader.Result r = e.getValue();
            if (!r.ok()) {
                out.missing("DDL nicht lesbar: " + r.error());
                continue;
            }
            StringBuilder sb = new StringBuilder(trimDdl(r.rows().get(0, 0)));
            InfoModel.Table t = m.tables.get(table);
            if (t != null) {
                for (InfoModel.Index x : t.indexes) {
                    InfoReader.Result xr = d.getIndexDdl().get(x.name);
                    if (xr != null) {
                        sb.append("\n\n").append(xr.ok() ? trimDdl(xr.rows().get(0, 0))
                                : "-- Index " + x.name + ": DDL nicht lesbar (" + xr.error() + ")");
                    }
                }
                String comments = comments(t);
                if (!comments.isEmpty()) {
                    sb.append("\n\n").append(comments);
                }
            }
            out.code("sql", sb.toString());
        }
        boolean own = false;
        for (String n : m.sequences.keySet()) {
            own |= !spatialHelper(n) && shown("SEQUENCE " + n);
        }
        if (own) {
            out.h2("Sequenzen");
            StringBuilder sb = new StringBuilder();
            for (InfoModel.Sequence s : m.sequences.values()) {
                if (spatialHelper(s.name) || !shown("SEQUENCE " + s.name)) {
                    continue;
                }
                if (s.name.startsWith("ISEQ$$")) {
                    sb.append("-- ").append(s.name).append(": gehört zu einer Identity-Spalte\n");
                    continue;
                }
                sb.append("CREATE SEQUENCE ").append(s.name).append(" START WITH ").append(s.last)
                        .append(" INCREMENT BY ").append(s.inc);
                if (!"1".equals(s.min)) {
                    sb.append(" MINVALUE ").append(s.min);
                }
                if (!bigMax(s.max)) {
                    sb.append(" MAXVALUE ").append(s.max);
                }
                sb.append("0".equals(s.cache) ? " NOCACHE" : " CACHE " + s.cache);
                if ("Y".equals(s.cycle)) {
                    sb.append(" CYCLE");
                }
                if ("Y".equals(s.order)) {
                    sb.append(" ORDER");
                }
                sb.append(";\n");
            }
            out.code("sql", sb.toString().trim());
        }
    }

    private static String comments(InfoModel.Table t) {
        StringBuilder sb = new StringBuilder();
        if (t.comment != null) {
            sb.append("COMMENT ON TABLE ").append(t.name).append(" IS ").append(lit(t.comment)).append(";\n");
        }
        for (InfoModel.Column c : t.columns) {
            if (c.comment != null) {
                sb.append("COMMENT ON COLUMN ").append(t.name).append('.').append(c.name).append(" IS ")
                        .append(lit(c.comment)).append(";\n");
            }
        }
        return sb.toString().trim();
    }

    private static String trimDdl(String s) {
        if (s == null) {
            return "";
        }
        String[] lines = s.split("\r\n|\r|\n", -1);
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(rtrim(l)).append('\n');
        }
        return sb.toString().replaceAll("^\\s*\n", "").trim();
    }

    // ------------------------------------------------------------------ Konventionen

    private void conventions() {
        group = 3;
        if (m.tables.isEmpty()) {
            return;
        }
        int n = m.tables.size();
        // Autoinkrement
        List<InfoModel.AutoInc> trig = new ArrayList<InfoModel.AutoInc>();
        List<InfoModel.AutoInc> ident = new ArrayList<InfoModel.AutoInc>();
        List<InfoModel.AutoInc> dflt = new ArrayList<InfoModel.AutoInc>();
        for (InfoModel.AutoInc a : m.autoIncs) {
            ("Trigger".equals(a.kind) ? trig : "Identity".equals(a.kind) ? ident : dflt).add(a);
        }
        List<String> parts = new ArrayList<String>();
        if (!trig.isEmpty()) {
            InfoModel.AutoInc a = trig.get(0);
            parts.add("über Sequence + Trigger bei " + trig.size() + (trig.size() == 1 ? " Tabelle" : " Tabellen")
                    + " (z. B. " + a.table + "." + (a.column == null ? "?" : a.column) + " aus " + a.sequence
                    + " über " + a.trigger + ")");
        }
        if (!dflt.isEmpty()) {
            parts.add("über DEFAULT seq.NEXTVAL bei " + dflt.size());
        }
        parts.add(ident.isEmpty() ? "keine Identity-Spalten" : ident.size() + " Identity-Spalten");
        if (!trig.isEmpty() || !dflt.isEmpty() || !ident.isEmpty()) {
            hint(InfoDoc.Tone.PLAIN, "Autoinkrement " + String.join("; ", parts) + ".");
        }
        // Namen
        List<String> naming = new ArrayList<String>();
        List<String[]> pk = new ArrayList<String[]>();
        List<String[]> fk = new ArrayList<String[]>();
        List<String[]> uk = new ArrayList<String[]>();
        List<String[]> ix = new ArrayList<String[]>();
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Constraint c : t.constraints) {
                if ("P".equals(c.type) && !"GENERATED NAME".equals(c.generated)) {
                    pk.add(new String[] {c.name, t.name});
                } else if ("U".equals(c.type) && !"GENERATED NAME".equals(c.generated)) {
                    uk.add(new String[] {c.name, t.name, first(c.columnList())});
                } else if ("R".equals(c.type) && !"GENERATED NAME".equals(c.generated)) {
                    fk.add(new String[] {c.name, t.name, c.rTable});
                }
            }
            for (InfoModel.Index x : t.indexes) {
                if (x.backs == null && !x.isDomain() && !x.name.startsWith("SYS_")) {
                    ix.add(new String[] {x.name, t.name, first(x.columnList())});
                }
            }
        }
        addPattern(naming, "Primärschlüssel", pk, null);
        addPattern(naming, "Fremdschlüssel", fk, "<ELTERN>");
        addPattern(naming, "Eindeutige", uk, "<SPALTE>");
        addPattern(naming, "Indizes", ix, "<SPALTE>");
        List<String[]> sq = new ArrayList<String[]>();
        List<String[]> tg = new ArrayList<String[]>();
        for (InfoModel.AutoInc a : trig) {
            sq.add(new String[] {a.sequence, a.table, a.column});
            tg.add(new String[] {a.trigger, a.table, a.column});
        }
        addPattern(naming, "Sequenzen", sq, "<SPALTE>");
        addPattern(naming, "Trigger", tg, "<SPALTE>");
        if (!naming.isEmpty()) {
            hint(InfoDoc.Tone.PLAIN, "Namen: " + String.join(", ", naming) + ".");
        }
        String sysNames = systemNamesHint(m.tables.values());
        if (sysNames != null) {
            hint(InfoDoc.Tone.PLAIN, sysNames);
        }
        // Präfix der Tabellennamen
        Map<String, Integer> prefix = new HashMap<String, Integer>();
        for (String t : m.tables.keySet()) {
            int u = t.indexOf('_');
            if (u > 0 && u < t.length() - 1) {
                prefix.merge(t.substring(0, u + 1), 1, Integer::sum);
            }
        }
        for (Map.Entry<String, Integer> e : prefix.entrySet()) {
            if (n >= 3 && e.getValue() * 2 >= n) {
                hint(InfoDoc.Tone.PLAIN, "Tabellennamen mit Präfix " + e.getKey() + " (" + e.getValue() + " von " + n + ").");
            }
        }
        // gemeinsame Spalten
        String common = commonColumnsHint(m.tables.values());
        if (common != null) {
            hint(InfoDoc.Tone.PLAIN, common);
        }
        // Kommentare
        int tc = 0;
        int cc = 0;
        int call = 0;
        for (InfoModel.Table t : m.tables.values()) {
            if (t.comment != null) {
                tc++;
            }
            for (InfoModel.Column c : t.columns) {
                call++;
                if (c.comment != null) {
                    cc++;
                }
            }
        }
        hint(InfoDoc.Tone.PLAIN, "Kommentare: " + tc + " von " + n + " Tabellen, " + cc + " von " + call + " Spalten"
                + (call == 0 ? "" : " (" + Math.round(100.0 * cc / call) + " %)") + ".");
        // Statistik
        group = 4;
        int none = 0;
        int stale = 0;
        for (InfoModel.Table t : m.tables.values()) {
            if (t.rows == null && !t.temporary) {
                none++;
            }
            if (t.stale) {
                stale++;
            }
        }
        if (none > 0 || stale > 0) {
            hint(InfoDoc.Tone.PLAIN, "Statistik: fehlt bei " + count(none, "Tabelle", "Tabellen") + ", veraltet bei "
                    + count(stale, "Tabelle", "Tabellen") + " – dort sind die Zeilenzahlen ungenau.");
        }
        int off = 0;
        for (InfoModel.Table t : m.tables.values()) {
            for (InfoModel.Constraint c : t.constraints) {
                if (!c.state().isEmpty() && !c.state().startsWith("DEFERRABLE")) {
                    off++;
                }
            }
        }
        if (off > 0) {
            hint(InfoDoc.Tone.PLAIN, "Constraints nicht aktiv oder nicht geprüft: " + off + " (Spalte „Zustand“ in Kapitel 5).");
        }
        group = 5;
        if (!opt.isSamples()) {
            hint(InfoDoc.Tone.MUTED, "Aus den Tabellen wurde nichts gelesen; Werte und Codelisten sind daher nicht bekannt.");
        }
    }

    /**
     * Spalten, die in mindestens der Hälfte der Tabellen vorkommen (ab drei Tabellen). Ein Fremdschlüssel auf die
     * gleichnamige Spalte der Elterntabelle zählt nicht als gemeinsame Spalte – das ist die Beziehung selbst, die in
     * Kapitel 6 steht. Ausnahme: Verweisen mindestens drei Tabellen so auf dieselbe Elterntabelle (etwa MANDANT_ID),
     * ist das eine Konvention; dann steht die Spalte mit „Fremdschlüssel auf …“ da.
     */
    static String commonColumnsHint(java.util.Collection<InfoModel.Table> tables) {
        int n = tables.size();
        if (n < 3) {
            return null;
        }
        Map<String, Integer> total = new HashMap<String, Integer>();
        Map<String, Integer> plain = new HashMap<String, Integer>();
        Map<String, Map<String, Integer>> parents = new HashMap<String, Map<String, Integer>>();
        for (InfoModel.Table t : tables) {
            Map<String, String> fkSame = new HashMap<String, String>();
            for (InfoModel.Constraint c : t.constraints) {
                if (!"R".equals(c.type) || c.columns == null || c.rColumns == null) {
                    continue;
                }
                String[] mine = c.columns.split(",\\s*");
                String[] theirs = c.rColumns.split(",\\s*");
                for (int i = 0; i < mine.length && i < theirs.length; i++) {
                    if (mine[i].equals(theirs[i])) {
                        fkSame.put(mine[i], c.rTable);
                    }
                }
            }
            Set<String> seen = new HashSet<String>();
            for (InfoModel.Column c : t.columns) {
                if (!seen.add(c.name)) {
                    continue;
                }
                total.merge(c.name, 1, Integer::sum);
                String parent = fkSame.get(c.name);
                if (parent == null) {
                    plain.merge(c.name, 1, Integer::sum);
                } else {
                    parents.computeIfAbsent(c.name, k -> new HashMap<String, Integer>()).merge(parent, 1, Integer::sum);
                }
            }
        }
        List<String[]> found = new ArrayList<String[]>();
        for (Map.Entry<String, Integer> e : total.entrySet()) {
            if (e.getValue() * 2 < n) {
                continue;
            }
            String col = e.getKey();
            String parent = null;
            int kids = 0;
            for (Map.Entry<String, Integer> p : parents.getOrDefault(col, Collections.<String, Integer>emptyMap())
                    .entrySet()) {
                if (p.getValue() > kids) {
                    kids = p.getValue();
                    parent = p.getKey();
                }
            }
            if (plain.getOrDefault(col, 0) >= 2) {
                found.add(new String[] {col, String.valueOf(e.getValue()), null});
            } else if (kids >= 3) {
                found.add(new String[] {col, String.valueOf(e.getValue()), parent});
            }
        }
        if (found.isEmpty()) {
            return null;
        }
        found.sort((a, b) -> {
            int c = Integer.compare(Integer.parseInt(b[1]), Integer.parseInt(a[1]));
            return c != 0 ? c : a[0].compareTo(b[0]);
        });
        List<String> s = new ArrayList<String>();
        for (int i = 0; i < Math.min(8, found.size()); i++) {
            String[] f = found.get(i);
            s.add(f[0] + " (" + f[1] + " von " + n + (f[2] == null ? "" : ", Fremdschlüssel auf " + f[2]) + ")");
        }
        return "Spalten, die in vielen Tabellen vorkommen: " + String.join(", ", s) + ".";
    }

    /**
     * Constraints mit vom System vergebenen Namen (SYS_C…): diese Namen sind in jeder Datenbank andere.
     * {@code null}, wenn alle Constraints eigene Namen haben.
     */
    static String systemNamesHint(java.util.Collection<InfoModel.Table> tables) {
        int all = 0;
        List<String> sys = new ArrayList<String>();
        for (InfoModel.Table t : tables) {
            for (InfoModel.Constraint c : t.constraints) {
                if (c.isNotNullCheck() || c.type == null || "PURC".indexOf(c.type) < 0 || c.type.length() != 1) {
                    continue;
                }
                all++;
                if ("GENERATED NAME".equals(c.generated)) {
                    sys.add(t.name + " (" + c.typeLabel() + ")");
                }
            }
        }
        if (sys.isEmpty()) {
            return null;
        }
        String rule = " Diese Namen sind in jeder Datenbank andere – in Skripten Constraints nicht über den Namen"
                + " ansprechen; neue Constraints mit Namen anlegen (CONSTRAINT <name> PRIMARY KEY …).";
        if (sys.size() == all) {
            return "Constraints ohne eigene Namen: " + (all == 1 ? "der einzige trägt" : "alle " + all + " tragen")
                    + " Systemnamen (SYS_C…)." + rule;
        }
        return "Constraints mit Systemnamen (SYS_C…): " + sys.size() + " von " + all + " – " + limit(sys, 6) + "."
                + rule;
    }

    /**
     * Mehrheitsmuster für Namen: der Tabellenname wird zu {@code <TABELLE>}, der
     * zweite Wert (Elterntabelle bzw. erste Spalte) zu {@code <ELTERN>} bzw. {@code <SPALTE>}.
     */
    static void addPattern(List<String> out, String label, List<String[]> names, String second) {
        if (names.size() < 2) {
            return;
        }
        Map<String, Integer> count = new HashMap<String, Integer>();
        for (String[] n : names) {
            count.merge(pattern(n, second), 1, Integer::sum);
        }
        String best = null;
        int bc = 0;
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            if (e.getValue() > bc || (e.getValue() == bc && best != null && e.getKey().compareTo(best) < 0)) {
                best = e.getKey();
                bc = e.getValue();
            }
        }
        if (best != null && best.contains("<") && bc >= 2 && bc * 10 >= names.size() * 6) {
            out.add(label + " " + best + " (" + bc + " von " + names.size() + ")");
        }
    }

    /**
     * Muster eines Namens: {@code n[0]} der Name, {@code n[1]} die Tabelle (wird {@code <TABELLE>}),
     * {@code n[2]} ein zweiter Wert, der zu {@code placeholder} wird.
     */
    static String pattern(String[] n, String placeholder) {
        String p = n[0] == null ? "" : n[0];
        String table = n.length > 1 ? n[1] : null;
        String second = n.length > 2 ? n[2] : null;
        if (table != null && !table.isEmpty() && p.contains(table)) {
            p = p.replaceFirst(java.util.regex.Pattern.quote(table), "<TABELLE>");
        }
        if (placeholder != null && second != null && !second.isEmpty() && !second.equals(table) && p.contains(second)) {
            p = p.replaceFirst(java.util.regex.Pattern.quote(second), placeholder);
        }
        return p;
    }

    // ------------------------------------------------------------------ nicht Lesbares

    private static final String[][] LABELS = {
        {"CI:env", "Sitzung"}, {"CI:registry", "Komponenten"}, {"CI:tables", "Tabellen"}, {"CI:columns", "Spalten"},
        {"CI:constraints", "Constraints"}, {"CI:indexes", "Indizes"}, {"CI:triggers", "Trigger"},
        {"CI:source", "Quelltext"}, {"CI:sequences", "Sequenzen"}, {"CI:views", "Views"}, {"CI:segments", "Segmente"},
        {"CI:segments_f", "Segmente"}, {"CI:sysprivs_f", "Systemrechte (DBA_SYS_PRIVS)"},
        {"CI:roles_f", "Rollen (DBA_ROLE_PRIVS)"}, {"CI:quotas_f", "Quotas (DBA_TS_QUOTAS)"},
        {"CI:sdometa", "Spatial-Metadaten"}, {"CI:ctxidx", "Oracle Text"}, {"CI:json", "JSON-Spalten"},
        {"CI:jobs", "Scheduler-Jobs"}, {"CI:mviews", "Materialized Views"}, {"CI:identity", "Identity-Spalten"},
        {"CI:args", "Parameter"}
    };

    private void unreadable() {
        group = 1;
        List<String> s = new ArrayList<String>();
        for (String[] l : LABELS) {
            InfoReader.Result r = d.get(l[0]);
            if (r != null && !r.ok()) {
                s.add(l[1] + " (" + code(r.error()) + ")");
            }
        }
        if (d.getDdlProblem() != null) {
            s.add("DDL");
        }
        if (!s.isEmpty()) {
            hint(InfoDoc.Tone.WARN, "Nicht lesbar: " + String.join(", ", s) + ".");
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private String[] first(String tag) {
        List<String[]> r = rows(d, tag);
        return r.isEmpty() ? null : r.get(0);
    }

    private static String first(List<String> l) {
        return l.isEmpty() ? null : l.get(0);
    }

    /** Vermerk, wenn eine Abfrage scheiterte. */
    private void failed(InfoDoc out, String tag, String what) {
        InfoReader.Result r = d.get(tag);
        if (r != null && !r.ok()) {
            out.missing(what + " nicht lesbar: " + r.error());
        }
    }

    private String failText(String tag, String otherwise) {
        InfoReader.Result r = d.get(tag);
        return r != null && !r.ok() ? "Nicht lesbar: " + r.error() : otherwise;
    }

    private static void table(InfoDoc out, List<String> head, List<String[]> rows, String empty) {
        table(out, head, rows, empty, false);
    }

    private static void table(InfoDoc out, List<String> head, List<String[]> rows, String empty, boolean numbers) {
        if (rows.isEmpty()) {
            out.missing(empty);
            return;
        }
        boolean[] num = null;
        if (numbers) {
            num = new boolean[head.size()];
            Arrays.fill(num, true);
            num[0] = false;
        }
        out.table(head, rows, num);
    }

    private static String columnList(List<InfoModel.Column> cols) {
        if (cols == null || cols.isEmpty()) {
            return "unbekannt";
        }
        List<String> s = new ArrayList<String>();
        for (InfoModel.Column c : cols) {
            s.add(c.name + " " + c.type());
        }
        return String.join(", ", s);
    }

    static String label(String type) {
        switch (type) {
            case "PACKAGE": return "Package";
            case "PROCEDURE": return "Prozedur";
            case "FUNCTION": return "Funktion";
            case "TYPE": return "Typ";
            default: return type;
        }
    }

    static String count(long n, String one, String many) {
        return ReportBuilder.count(n) + " " + (n == 1 ? one : many);
    }

    static String mb(long bytes) {
        DecimalFormat f = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return f.format(bytes / 1048576.0) + " MB";
    }

    static String seconds(long millis) {
        DecimalFormat f = new DecimalFormat("#,##0.0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return f.format(millis / 1000.0) + " s";
    }

    /** Zahl aus TO_CHAR(…, 'TM9') mit führender Null. */
    static String dec(String s) {
        if (s == null) {
            return "";
        }
        if (s.startsWith(".")) {
            return "0" + s;
        }
        if (s.startsWith("-.")) {
            return "-0" + s.substring(1);
        }
        return s;
    }

    static boolean bigMax(String max) {
        return max != null && max.length() >= 27;
    }

    static String yes(String s) {
        return "YES".equals(s) || "Y".equals(s) || "TRUE".equals(s) ? "ja"
                : "NO".equals(s) || "N".equals(s) || "FALSE".equals(s) ? "nein" : nz(s);
    }

    static String code(String error) {
        if (error == null) {
            return "";
        }
        java.util.regex.Matcher mm = java.util.regex.Pattern.compile("ORA-\\d{5}").matcher(error);
        return mm.find() ? mm.group() : error;
    }

    static String nz(String s) {
        return s == null ? "" : s;
    }

    static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    static String trimAll(String s) {
        return s == null ? null : s.trim();
    }

    static String rtrim(String s) {
        if (s == null) {
            return "";
        }
        int e = s.length();
        while (e > 0 && Character.isWhitespace(s.charAt(e - 1))) {
            e--;
        }
        return s.substring(0, e);
    }

    static String lit(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    static String limit(List<String> items, int max) {
        if (items.size() <= max) {
            return String.join(", ", items);
        }
        return String.join(", ", items.subList(0, max)) + " und " + (items.size() - max) + " weitere";
    }
}
