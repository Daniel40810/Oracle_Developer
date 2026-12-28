package com.dan.oradev.info;

import com.dan.oradev.sql.SecretMask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Die Claude-Info unabhängig vom Format: eine Folge von Bausteinen
 * (Überschriften, Absätze, Angaben, Listen, Tabellen, Code). {@link InfoMarkdown}
 * und {@link InfoPdf} schreiben sie; beide lassen nichts weg.
 *
 * <p>Passwörter in Quelltexten, Vorgabewerten und Kommentaren ersetzt schon der Aufbau ({@link SecretMask}): Die Claude-Info ist dafür
 * da, den Rechner zu verlassen.</p>
 */
public final class InfoDoc {

    /** Tönung eines Hinweises. */
    public enum Tone { PLAIN, OK, WARN, ERROR, MUTED }

    /** Ein Baustein. */
    public interface Node { }

    /** Überschrift; Ebene 1 = Kapitel, 2 = Abschnitt, 3 = Objekt. */
    public static final class Heading implements Node {
        private final int level;
        private final String text;

        Heading(int level, String text) {
            this.level = level;
            this.text = text;
        }

        public int getLevel() { return level; }
        public String getText() { return text; }
    }

    /** Ein Absatz. */
    public static final class Para implements Node {
        private final String text;
        private final Tone tone;

        Para(String text, Tone tone) {
            this.text = text;
            this.tone = tone;
        }

        public String getText() { return text; }
        public Tone getTone() { return tone; }
    }

    /** Angaben als Paare „Name: Wert“. */
    public static final class Facts implements Node {
        private final List<String[]> pairs;

        Facts(List<String[]> pairs) {
            this.pairs = Collections.unmodifiableList(new ArrayList<String[]>(pairs));
        }

        public List<String[]> getPairs() { return pairs; }
    }

    /** Eine Liste mit Tönung je Punkt. */
    public static final class Bullets implements Node {
        private final List<String> items;
        private final List<Tone> tones;

        Bullets(List<String> items, List<Tone> tones) {
            this.items = Collections.unmodifiableList(new ArrayList<String>(items));
            this.tones = Collections.unmodifiableList(new ArrayList<Tone>(tones));
        }

        public List<String> getItems() { return items; }
        public Tone getTone(int i) { return i < tones.size() ? tones.get(i) : Tone.PLAIN; }
    }

    /** Eine Tabelle; {@code null} in einer Zelle heißt leer. */
    public static final class Table implements Node {
        private final List<String> head;
        private final List<String[]> rows;
        private final boolean[] numeric;

        Table(List<String> head, List<String[]> rows, boolean[] numeric) {
            this.head = Collections.unmodifiableList(new ArrayList<String>(head));
            this.rows = Collections.unmodifiableList(new ArrayList<String[]>(rows));
            this.numeric = numeric == null ? new boolean[head.size()] : numeric.clone();
        }

        public List<String> getHead() { return head; }
        public List<String[]> getRows() { return rows; }
        public boolean isNumeric(int c) { return c < numeric.length && numeric[c]; }

        public String cell(int r, int c) {
            String[] row = rows.get(r);
            return c < row.length ? row[c] : null;
        }
    }

    /** Quelltext oder DDL; {@code language} z. B. „sql“. */
    public static final class Code implements Node {
        private final String language;
        private final String text;

        Code(String language, String text) {
            this.language = language;
            this.text = text;
        }

        public String getLanguage() { return language; }
        public String getText() { return text; }
    }

    private final String title;
    private final String subtitle;
    private final long createdAt;
    private final List<Node> nodes = new ArrayList<Node>();

    public InfoDoc(String title, String subtitle, long createdAt) {
        this.title = title;
        this.subtitle = subtitle;
        this.createdAt = createdAt;
    }

    public String getTitle() { return title; }
    public String getSubtitle() { return subtitle; }
    public long getCreatedAt() { return createdAt; }
    public List<Node> getNodes() { return Collections.unmodifiableList(nodes); }

    // ------------------------------------------------------------------ Aufbau

    public InfoDoc h1(String text) {
        nodes.add(new Heading(1, text));
        return this;
    }

    public InfoDoc h2(String text) {
        nodes.add(new Heading(2, text));
        return this;
    }

    public InfoDoc h3(String text) {
        nodes.add(new Heading(3, text));
        return this;
    }

    public InfoDoc para(String text) {
        return para(text, Tone.PLAIN);
    }

    public InfoDoc para(String text, Tone tone) {
        if (text != null && !text.trim().isEmpty()) {
            nodes.add(new Para(SecretMask.mask(text), tone));
        }
        return this;
    }

    /** Absatz für etwas, das nicht lesbar war oder fehlt. */
    public InfoDoc missing(String text) {
        return para(text, Tone.MUTED);
    }

    public InfoDoc facts(List<String[]> pairs) {
        if (!pairs.isEmpty()) {
            nodes.add(new Facts(masked(pairs)));
        }
        return this;
    }

    public InfoDoc bullets(List<String> items, List<Tone> tones) {
        if (!items.isEmpty()) {
            List<String> l = new ArrayList<String>();
            for (String i : items) {
                l.add(SecretMask.mask(i));
            }
            nodes.add(new Bullets(l, tones));
        }
        return this;
    }

    public InfoDoc bullets(List<String> items) {
        return bullets(items, Collections.<Tone>emptyList());
    }

    public InfoDoc table(List<String> head, List<String[]> rows, boolean[] numeric) {
        nodes.add(new Table(head, masked(rows), numeric));
        return this;
    }

    public InfoDoc code(String language, String text) {
        if (text != null && !text.trim().isEmpty()) {
            nodes.add(new Code(language, SecretMask.mask(text)));
        }
        return this;
    }

    private static List<String[]> masked(List<String[]> rows) {
        List<String[]> out = new ArrayList<String[]>(rows.size());
        for (String[] r : rows) {
            String[] m = new String[r.length];
            for (int i = 0; i < m.length; i++) {
                m[i] = SecretMask.mask(r[i]);
            }
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------ Abfragen für Tests und Status

    /** Alle Überschriften einer Ebene. */
    public List<String> headings(int level) {
        List<String> out = new ArrayList<String>();
        for (Node n : nodes) {
            if (n instanceof Heading && ((Heading) n).getLevel() == level) {
                out.add(((Heading) n).getText());
            }
        }
        return out;
    }
}
