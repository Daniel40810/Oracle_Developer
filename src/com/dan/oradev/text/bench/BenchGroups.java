package com.dan.oradev.text.bench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ergebnisse von {@code CTX_CLS.CLUSTERING} (Phase 28). Oracle schreibt sie in
 * zwei gewöhnliche Tabellen ohne Verweis auf Index oder Dokumenttabelle:
 * Dokumente (DOCID, CLUSTERID, SCORE) und Gruppen (CLUSTERID, DESCRIPT, LABEL,
 * SZE, QUALITY_SCORE, PARENT). Die Werkbank erkennt sie an den Spalten und bietet
 * ein Paar für einen Index an, wenn die DOCIDs Schlüssel seiner Tabelle sind.
 */
public final class BenchGroups {

    /** Mindestanteil der DOCIDs, die in der Tabelle des Index vorkommen müssen. */
    static final double MIN_MATCH = 0.9;

    private BenchGroups() { }

    /** Ein Clustering-Ergebnis: Dokumenttabelle und Gruppentabelle eines Schemas. */
    public static final class Source {
        private final String owner;
        private final String docTable;
        private final String groupTable;
        private final long docs;
        private final long matched;

        public Source(String owner, String docTable, String groupTable, long docs, long matched) {
            this.owner = owner;
            this.docTable = docTable;
            this.groupTable = groupTable;
            this.docs = docs;
            this.matched = matched;
        }

        public String getOwner() { return owner; }
        public String getDocTable() { return docTable; }
        public String getGroupTable() { return groupTable; }
        /** Verschiedene DOCIDs in der Dokumenttabelle. */
        public long getDocs() { return docs; }
        /** Davon in der Tabelle des Index gefunden. */
        public long getMatched() { return matched; }

        /** „CLUSTER_DOK / CLUSTER_GRUPPE“. */
        public String label() {
            return docTable + " / " + groupTable;
        }

        @Override
        public String toString() {
            return label();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Source && ((Source) o).owner.equals(owner) && ((Source) o).docTable.equals(docTable)
                    && ((Source) o).groupTable.equals(groupTable);
        }

        @Override
        public int hashCode() {
            return (owner + "." + docTable + "/" + groupTable).hashCode();
        }
    }

    /** Eine Gruppe mit der Zahl ihrer Dokumente in der Dokumenttabelle. */
    public static final class Group {
        private final int id;
        private final String label;
        private final String descript;
        private final long size;
        private final double quality;
        private final int parent;
        private final long docs;
        private boolean leaf = true;
        private String parentLabel = "";

        Group(int id, String label, String descript, long size, double quality, int parent, long docs) {
            this.id = id;
            this.label = label;
            this.descript = descript;
            this.size = size;
            this.quality = quality;
            this.parent = parent;
            this.docs = docs;
        }

        public int getId() { return id; }
        public String getLabel() { return label; }
        public String getDescript() { return descript; }
        /** SZE: Größe laut Oracle. */
        public long getSize() { return size; }
        public double getQuality() { return quality; }
        public int getParent() { return parent; }
        /** Zeilen der Dokumenttabelle mit dieser Gruppe. */
        public long getDocs() { return docs; }
        /** Ob keine andere Gruppe diese als PARENT hat. */
        public boolean isLeaf() { return leaf; }
        /** Beschriftung der Obergruppe oder leer. */
        public String getParentLabel() { return parentLabel; }

        /** Ob die Zeile keine Gruppe ist, sondern Dokumente ohne Gruppe (CLUSTERID -1 = „Sonstiges“). */
        public boolean isOther() {
            return (label == null || label.trim().isEmpty()) && (descript == null || descript.trim().isEmpty()) && id <= 0;
        }

        /** Beschriftung für die Blase: LABEL, sonst die ersten Wörter der Beschreibung. */
        public String caption() {
            if (label != null && !label.trim().isEmpty()) {
                return label.trim();
            }
            if (isOther()) {
                return id == -1 ? "Sonstiges" : "ohne Gruppe (" + id + ")";
            }
            List<String> t = terms(descript, 2);
            return t.isEmpty() ? "Gruppe " + id : String.join(" ", t).toLowerCase(Locale.ROOT);
        }
    }

    /** Markiert Blätter und trägt die Beschriftung der Obergruppe ein. */
    static List<Group> link(List<Group> groups) {
        for (Group g : groups) {
            for (Group c : groups) {
                if (c != g && c.parent == g.id) {
                    g.leaf = false;
                }
            }
        }
        for (Group g : groups) {
            for (Group p : groups) {
                if (p.id == g.parent && p != g) {
                    g.parentLabel = p.caption();
                }
            }
        }
        return groups;
    }

    /** Die Blattgruppen, nach Zahl der Dokumente absteigend. */
    public static List<Group> leaves(List<Group> groups) {
        List<Group> out = new ArrayList<Group>();
        for (Group g : groups) {
            if (g.isLeaf()) {
                out.add(g);
            }
        }
        out.sort((a, b) -> a.isOther() != b.isOther() ? (a.isOther() ? 1 : -1) : Long.compare(b.getDocs(), a.getDocs()));
        return out;
    }

    private static final Pattern TERM = Pattern.compile("[\\p{L}][\\p{L}\\p{N}_-]*");

    /**
     * Die ersten {@code max} Wörter einer Beschreibung (DESCRIPT, z. B.
     * „SEENOT(0.31),KUTTER(0.22)“ oder „seenot, kutter“), ohne Gewichte.
     */
    public static List<String> terms(String descript, int max) {
        if (descript == null) {
            return Collections.emptyList();
        }
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = TERM.matcher(descript);
        while (m.find() && out.size() < max) {
            out.add(m.group().toUpperCase(Locale.ROOT));
        }
        return new ArrayList<String>(out);
    }

    /** Höchstens so viele Wörter der Beschreibung kommen in die Abfrage zum Markieren. */
    static final int MARK_TERMS = 30;

    /**
     * Abfrage, mit der Vorschau und Ausschnitte die Wörter einer Gruppe markieren:
     * die Wörter der Beschreibung (höchstens {@value #MARK_TERMS}), wörtlich und mit
     * ODER verbunden. Nur die ersten fünf reichten nicht: In CTX_DEMO enthielt das
     * beste Dokument der größten Gruppe keins davon (Phase28Check, 13.12.2026).
     */
    public static String markQuery(Group g) {
        List<String> t = terms(g.getDescript(), MARK_TERMS);
        if (t.isEmpty()) {
            t = terms(g.getLabel(), 3);
        }
        StringBuilder sb = new StringBuilder();
        for (String w : t) {
            sb.append(sb.length() == 0 ? "" : " OR ").append('{').append(w.toLowerCase(Locale.ROOT)).append('}');
        }
        return sb.toString();
    }

    /** Hinweis zu einer Gruppe: Beschreibung, Güte, Obergruppe. */
    public static String hint(Group g) {
        if (g.isOther()) {
            return g.caption() + ": " + g.getDocs() + (g.getDocs() == 1 ? " Dokument" : " Dokumente")
                    + " ohne Gruppe (CLUSTERID " + g.getId() + ")";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(g.caption()).append(": ").append(g.getDocs()).append(g.getDocs() == 1 ? " Dokument" : " Dokumente");
        sb.append(" · Güte ").append(String.format(Locale.GERMANY, "%.2f", g.getQuality()));
        if (!g.getParentLabel().isEmpty()) {
            sb.append(" · in „").append(g.getParentLabel()).append("“");
        }
        if (g.getDescript() != null && !g.getDescript().trim().isEmpty()) {
            String d = g.getDescript().trim();
            sb.append(" · ").append(d.length() > 160 ? d.substring(0, 160) + " …" : d);
        }
        return sb.toString();
    }
}
