package com.dan.oradev.text.bench;

/**
 * Eine Suche der Werkbank: die Abfragezeichenkette, bei CATSEARCH die
 * Bedingung auf dem Index-Set, bei JSON_TEXTCONTAINS der Pfad. Bei MATCHES
 * ist der Text das Dokument, gegen das die Regeln laufen.
 */
public final class BenchQuery {

    private final String text;
    private final String condition;
    private final String path;

    public BenchQuery(String text, String condition, String path) {
        this.text = text == null ? "" : text;
        this.condition = condition == null || condition.trim().isEmpty() ? null : condition.trim();
        this.path = path == null || path.trim().isEmpty() ? "$" : path.trim();
    }

    public static BenchQuery of(String text) {
        return new BenchQuery(text, null, null);
    }

    public String getText() { return text; }
    /** Bedingung für CATSEARCH oder {@code null}. */
    public String getCondition() { return condition; }
    /** JSON-Pfad, ohne Angabe {@code $}. */
    public String getPath() { return path; }

    public boolean isEmpty() {
        return text.trim().isEmpty();
    }

    @Override
    public String toString() {
        return text + (condition == null ? "" : " | " + condition) + ("$".equals(path) ? "" : " @ " + path);
    }
}
