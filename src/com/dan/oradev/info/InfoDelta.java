package com.dan.oradev.info;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Vergleich zweier {@link InfoSnapshot}s: was ist neu, was entfernt, was geändert. Spalten, Constraints und Indizes
 * einer neuen oder entfernten Tabelle werden nicht einzeln aufgeführt, sondern an der Tabelle gezählt.
 */
public final class InfoDelta {

    public enum Kind {
        NEU("neu"), GEAENDERT("geändert"), ENTFERNT("entfernt");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Eine Änderung. */
    public static final class Change {
        private final Kind kind;
        private final String category;
        private final String object;
        private final String before;
        private final String after;
        private String note;

        Change(Kind kind, String category, String object, String before, String after) {
            this.kind = kind;
            this.category = category;
            this.object = object;
            this.before = before;
            this.after = after;
        }

        public Kind getKind() { return kind; }
        /** Kategorie wie im Schnappschuss, z. B. {@code spalte}, {@code recht system}. */
        public String getCategory() { return category; }
        public String getObject() { return object; }
        public String getBefore() { return before; }
        public String getAfter() { return after; }

        /** Art für Menschen, z. B. „Spalte“, „Systemrecht“, „Package Body“. */
        public String label() {
            return InfoDelta.label(category, object);
        }

        /** Objekt ohne die Art bei Quelltext („PKG_HAFEN“ statt „PACKAGE BODY PKG_HAFEN“). */
        public String objectName() {
            if ("code".equals(category)) {
                return codeName(object);
            }
            return object;
        }

        /** Was sich geändert hat, z. B. „VARCHAR2(500 BYTE) → VARCHAR2(1000 CHAR)“. */
        public String detail() {
            if (note != null) {
                return note;
            }
            switch (kind) {
                case NEU:
                    return readable(after);
                case ENTFERNT:
                    return "war: " + readable(before);
                default:
                    return fieldDiff(before, after);
            }
        }
    }

    private final InfoSnapshot before;
    private final InfoSnapshot after;
    private final List<Change> changes = new ArrayList<Change>();

    private InfoDelta(InfoSnapshot before, InfoSnapshot after) {
        this.before = before;
        this.after = after;
    }

    public InfoSnapshot getBefore() { return before; }
    public InfoSnapshot getAfter() { return after; }
    public List<Change> getChanges() { return Collections.unmodifiableList(changes); }
    public boolean isEmpty() { return changes.isEmpty(); }

    public int count(Kind k) {
        int n = 0;
        for (Change c : changes) {
            if (c.kind == k) {
                n++;
            }
        }
        return n;
    }

    /** „7 Änderungen (3 neu, 2 geändert, 2 entfernt)“ bzw. „keine Änderungen“. */
    public String summary() {
        if (changes.isEmpty()) {
            return "keine Änderungen";
        }
        List<String> parts = new ArrayList<String>();
        for (Kind k : Kind.values()) {
            int n = count(k);
            if (n > 0) {
                parts.add(n + " " + k.label());
            }
        }
        return changes.size() + (changes.size() == 1 ? " Änderung" : " Änderungen") + " (" + String.join(", ", parts) + ")";
    }

    /** Vergleicht zwei Schnappschüsse desselben Schemas. */
    public static InfoDelta compare(InfoSnapshot before, InfoSnapshot after) {
        InfoDelta delta = new InfoDelta(before, after);
        Map<String, String> a = before.getEntries();
        Map<String, String> b = after.getEntries();
        Set<String> newTables = new LinkedHashSet<String>();
        Set<String> goneTables = new LinkedHashSet<String>();
        for (String k : b.keySet()) {
            if (!a.containsKey(k) && k.startsWith("tabelle: ")) {
                newTables.add(k.substring(9));
            }
        }
        for (String k : a.keySet()) {
            if (!b.containsKey(k) && k.startsWith("tabelle: ")) {
                goneTables.add(k.substring(9));
            }
        }
        Map<String, int[]> parts = new HashMap<String, int[]>();
        List<String> keys = new ArrayList<String>(new java.util.TreeSet<String>(union(a.keySet(), b.keySet())));
        for (String k : keys) {
            String va = a.get(k);
            String vb = b.get(k);
            if (va != null && va.equals(vb)) {
                continue;
            }
            int c = k.indexOf(": ");
            String category = c < 0 ? k : k.substring(0, c);
            String object = c < 0 ? "" : k.substring(c + 2);
            String table = tableOf(category, object);
            if (table != null && (va == null ? newTables : vb == null ? goneTables : Collections.<String>emptySet())
                    .contains(table)) {
                int[] p = parts.computeIfAbsent(table, x -> new int[3]);
                p["spalte".equals(category) ? 0 : "constraint".equals(category) ? 1 : 2]++;
                continue;
            }
            Kind kind = va == null ? Kind.NEU : vb == null ? Kind.ENTFERNT : Kind.GEAENDERT;
            delta.changes.add(new Change(kind, category, object, va, vb));
        }
        for (Change ch : delta.changes) {
            if ("tabelle".equals(ch.category) && ch.kind != Kind.GEAENDERT) {
                int[] p = parts.get(ch.object);
                if (p != null) {
                    String counts = p[0] + (p[0] == 1 ? " Spalte" : " Spalten")
                            + (p[1] > 0 ? ", " + p[1] + (p[1] == 1 ? " Constraint" : " Constraints") : "")
                            + (p[2] > 0 ? ", " + p[2] + (p[2] == 1 ? " Index" : " Indizes") : "");
                    String v = ch.kind == Kind.NEU ? ch.after : ch.before;
                    ch.note = (ch.kind == Kind.ENTFERNT ? "war: " : "") + counts
                            + ("normal".equals(v) ? "" : InfoSnapshot.FIELD + v);
                }
            }
        }
        delta.changes.sort((x, y) -> {
            int c = Integer.compare(x.kind.ordinal(), y.kind.ordinal());
            if (c != 0) {
                return c;
            }
            c = Integer.compare(order(x.category), order(y.category));
            return c != 0 ? c : x.object.compareTo(y.object);
        });
        return delta;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> u = new LinkedHashSet<String>(a);
        u.addAll(b);
        return u;
    }

    private static final List<String> ORDER = Arrays.asList("tabelle", "spalte", "constraint", "index", "view", "mview",
            "sequenz", "trigger", "code", "synonym", "job", "dblink", "geometrie", "textindex", "json", "recht system",
            "recht rolle", "recht erhalten", "recht vergeben", "quota", "directory", "umgebung");

    private static int order(String category) {
        int i = ORDER.indexOf(category);
        return i < 0 ? ORDER.size() : i;
    }

    /** Tabelle eines Eintrags zu Spalte, Constraint oder Index, sonst {@code null}. */
    static String tableOf(String category, String object) {
        if ("spalte".equals(category)) {
            int dot = object.indexOf('.');
            return dot < 0 ? null : object.substring(0, dot);
        }
        if ("constraint".equals(category) || "index".equals(category)) {
            int sep = object.indexOf(InfoSnapshot.FIELD);
            return sep < 0 ? null : object.substring(0, sep);
        }
        return null;
    }

    private static final Map<String, String> LABELS = new LinkedHashMap<String, String>();

    static {
        LABELS.put("tabelle", "Tabelle");
        LABELS.put("spalte", "Spalte");
        LABELS.put("constraint", "Constraint");
        LABELS.put("index", "Index");
        LABELS.put("view", "View");
        LABELS.put("mview", "Materialized View");
        LABELS.put("sequenz", "Sequenz");
        LABELS.put("trigger", "Trigger");
        LABELS.put("synonym", "Synonym");
        LABELS.put("job", "Scheduler-Job");
        LABELS.put("dblink", "DB-Link");
        LABELS.put("geometrie", "Geometriespalte");
        LABELS.put("textindex", "Text-Index");
        LABELS.put("json", "JSON-Spalte");
        LABELS.put("recht system", "Systemrecht");
        LABELS.put("recht rolle", "Rolle");
        LABELS.put("recht erhalten", "Objektrecht erhalten");
        LABELS.put("recht vergeben", "Objektrecht vergeben");
        LABELS.put("quota", "Quota");
        LABELS.put("directory", "Directory");
        LABELS.put("umgebung", "Umgebung");
    }

    static String label(String category, String object) {
        if ("code".equals(category)) {
            return codeType(object);
        }
        String l = LABELS.get(category);
        return l == null ? category : l;
    }

    private static final String[][] CODE_TYPES = {
        {"PACKAGE BODY ", "Package Body"}, {"TYPE BODY ", "Typ-Body"}, {"PACKAGE ", "Package"},
        {"PROCEDURE ", "Prozedur"}, {"FUNCTION ", "Funktion"}, {"TYPE ", "Typ"}, {"JAVA SOURCE ", "Java-Quelle"}
    };

    static String codeType(String object) {
        for (String[] t : CODE_TYPES) {
            if (object.startsWith(t[0])) {
                return t[1];
            }
        }
        int sp = object.lastIndexOf(' ');
        return sp < 0 ? "Quelltext" : object.substring(0, sp);
    }

    static String codeName(String object) {
        for (String[] t : CODE_TYPES) {
            if (object.startsWith(t[0])) {
                return object.substring(t[0].length());
            }
        }
        int sp = object.lastIndexOf(' ');
        return sp < 0 ? object : object.substring(sp + 1);
    }

    /**
     * Unterschied zweier Werte Merkmal für Merkmal: gleich viele weggefallene und neue Merkmale werden paarweise als
     * „alt → neu“ gezeigt, sonst als „entfällt: …“ und „dazu: …“. Eine geänderte Prüfsumme heißt „Quelltext geändert“.
     */
    static String fieldDiff(String before, String after) {
        List<String> a = fields(before);
        List<String> b = fields(after);
        List<String> gone = new ArrayList<String>(a);
        gone.removeAll(b);
        List<String> come = new ArrayList<String>(b);
        come.removeAll(a);
        List<String> out = new ArrayList<String>();
        if (gone.size() == come.size()) {
            for (int i = 0; i < gone.size(); i++) {
                out.add(pair(gone.get(i), come.get(i)));
            }
        } else {
            for (String g : gone) {
                out.add("entfällt: " + g);
            }
            for (String c : come) {
                out.add("dazu: " + c);
            }
        }
        if (out.isEmpty()) {
            return "Reihenfolge der Merkmale";
        }
        return String.join("; ", out);
    }

    private static String pair(String g, String c) {
        if (g.startsWith("Prüfsumme ") && c.startsWith("Prüfsumme ")
                || g.startsWith("Text ") && c.startsWith("Text ")
                || g.startsWith("Abfrage ") && c.startsWith("Abfrage ")
                || g.startsWith("Aktion ") && c.startsWith("Aktion ")
                || g.startsWith("Einstellungen ") && c.startsWith("Einstellungen ")) {
            String what = g.substring(0, g.indexOf(' '));
            return "Prüfsumme".equals(what) ? "Quelltext geändert" : what + " geändert";
        }
        return g + " → " + c;
    }

    /** Ein Wert ohne die Prüfsummen (nur für den Vergleich da, für Menschen ohne Aussage). */
    static String readable(String v) {
        List<String> out = new ArrayList<String>();
        for (String f : fields(v)) {
            if (!f.matches("(Prüfsumme|Text|Abfrage|Aktion|Einstellungen) ([0-9a-f]{8}|–)")) {
                out.add(f);
            }
        }
        return out.isEmpty() ? "–" : String.join(InfoSnapshot.FIELD, out);
    }

    private static List<String> fields(String v) {
        return v == null || v.isEmpty() ? new ArrayList<String>()
                : new ArrayList<String>(Arrays.asList(v.split(java.util.regex.Pattern.quote(InfoSnapshot.FIELD))));
    }

    // ------------------------------------------------------------------ für das Dokument

    /**
     * Neue und geänderte Objekte als Schlüssel der Claude-Info, z. B. {@code TABLE LIST_ITEMS}, {@code VIEW V},
     * {@code PACKAGE PKG}, {@code TRIGGER T}: Diese zeigt die Kurzfassung, und sie tragen im Dokument eine Marke.
     */
    public Set<String> focus() {
        return marks().keySet();
    }

    /** Schlüssel wie {@link #focus()} → „neu“ bzw. „geändert: Spalte NOTES (…); …“. */
    public Map<String, String> marks() {
        Map<String, List<String>> parts = new LinkedHashMap<String, List<String>>();
        Map<String, Boolean> fresh = new LinkedHashMap<String, Boolean>();
        for (Change c : changes) {
            String key = focusKey(c);
            if (key == null) {
                continue;
            }
            boolean own = isObjectEntry(c);
            boolean body = "code".equals(c.category) && c.label().endsWith("Body");
            if (own && !body && c.kind == Kind.ENTFERNT) {
                continue;
            }
            if (own && !body && c.kind == Kind.NEU) {
                fresh.put(key, Boolean.TRUE);
                parts.computeIfAbsent(key, x -> new ArrayList<String>());
                continue;
            }
            List<String> l = parts.computeIfAbsent(key, x -> new ArrayList<String>());
            String what;
            if ("code".equals(c.category)) {
                what = c.label() + (c.kind == Kind.GEAENDERT ? ": " + c.detail() : " " + c.kind.label());
            } else if (own) {
                what = c.detail();
            } else {
                what = c.label() + " " + shortObject(c) + " " + c.kind.label()
                        + (c.kind == Kind.GEAENDERT ? " (" + c.detail() + ")" : "");
            }
            l.add(what);
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, List<String>> e : parts.entrySet()) {
            out.put(e.getKey(), Boolean.TRUE.equals(fresh.get(e.getKey())) ? "neu"
                    : "geändert: " + String.join("; ", e.getValue()));
        }
        return out;
    }

    private static boolean isObjectEntry(Change c) {
        return !"spalte".equals(c.category) && !"constraint".equals(c.category) && !"index".equals(c.category);
    }

    private static String shortObject(Change c) {
        String table = tableOf(c.category, c.object);
        if (table == null) {
            return c.object;
        }
        if ("spalte".equals(c.category)) {
            return c.object.substring(table.length() + 1);
        }
        return c.object.substring(table.length() + InfoSnapshot.FIELD.length());
    }

    /** Schlüssel des Objekts, zu dem eine Änderung gehört; {@code null} für Rechte, Quotas, Umgebung usw. */
    static String focusKey(Change c) {
        String table = tableOf(c.category, c.object);
        if (table != null) {
            return "TABLE " + table;
        }
        switch (c.category) {
            case "tabelle": return "TABLE " + c.object;
            case "view": return "VIEW " + c.object;
            case "mview": return "MVIEW " + c.object;
            case "sequenz": return "SEQUENCE " + c.object;
            case "trigger": return "TRIGGER " + c.object;
            case "synonym": return "SYNONYM " + c.object;
            case "job": return "JOB " + c.object;
            case "dblink": return "DBLINK " + c.object;
            case "code":
                String type = codeType(c.object);
                String name = codeName(c.object);
                if (type.startsWith("Package")) {
                    return "PACKAGE " + name;
                }
                if (type.startsWith("Typ")) {
                    return "TYPE " + name;
                }
                if ("Prozedur".equals(type)) {
                    return "PROCEDURE " + name;
                }
                if ("Funktion".equals(type)) {
                    return "FUNCTION " + name;
                }
                return null;
            default:
                return null;
        }
    }
}
