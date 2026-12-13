package com.dan.oradev.text.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ein Beispiel aus {@code CTX_BEISPIEL} (Phase 20). Besteht die Abfrage nur
 * aus einer Textbedingung auf einer Tabelle ({@code SELECT … FROM t WHERE
 * CONTAINS(spalte, '…') > 0 [ORDER BY …]}), löst {@link #parse} Art und
 * Abfragetext heraus; dann läuft das Beispiel in der Werkbank. Alle übrigen
 * Beispiele gehen als SQL ins Worksheet.
 */
public final class BenchExample {

    /** Ergebnis eines Laufs in der Werkbank. */
    public enum State { OPEN, OK, WRONG, SKIPPED, FAILED }

    /** Herausgelöste Textbedingung. */
    public static final class Parsed {
        private final BenchIndex.Kind kind;
        private final BenchQuery query;

        Parsed(BenchIndex.Kind kind, BenchQuery query) {
            this.kind = kind;
            this.query = query;
        }

        public BenchIndex.Kind getKind() { return kind; }
        public BenchQuery getQuery() { return query; }
    }

    private final int nr;
    private final int module;
    private final String topic;
    private final String title;
    private final String index;
    private final String sql;
    private final Integer min;
    private final Integer max;
    private final boolean required;
    private final String explanation;
    private final Parsed parsed;
    private State state = State.OPEN;
    private long found = -1;
    private String problem;

    public BenchExample(int nr, int module, String topic, String title, String index, String sql, Integer min, Integer max,
            boolean required, String explanation) {
        this.nr = nr;
        this.module = module;
        this.topic = topic == null ? "" : topic;
        this.title = title == null ? "" : title;
        this.index = index;
        this.sql = sql == null ? "" : sql;
        this.min = min;
        this.max = max;
        this.required = required;
        this.explanation = explanation == null ? "" : explanation;
        this.parsed = index == null ? null : parse(this.sql);
    }

    /** Aus einer Zeile von {@link BenchSql#examplesSql()}. */
    public static BenchExample of(String[] r) {
        return new BenchExample(num(r[0]), num(r[1]), r[2], r[3], r[4], r[5], integer(r[6]), integer(r[7]), !"N".equals(r[8]), r[9]);
    }

    private static int num(String s) {
        Integer i = integer(s);
        return i == null ? 0 : i.intValue();
    }

    private static Integer integer(String s) {
        try {
            return s == null || s.trim().isEmpty() ? null : Integer.valueOf(new java.math.BigDecimal(s.trim()).intValueExact());
        } catch (NumberFormatException | ArithmeticException ex) {
            return null;
        }
    }

    public int getNr() { return nr; }
    public int getModule() { return module; }
    public String getTopic() { return topic; }
    public String getTitle() { return title; }
    /** Name des Index (im Schema des Beispielkatalogs) oder {@code null}. */
    public String getIndex() { return index; }
    public String getSql() { return sql; }
    public Integer getMin() { return min; }
    public Integer getMax() { return max; }
    public boolean isRequired() { return required; }
    public String getExplanation() { return explanation; }
    /** Die herausgelöste Textbedingung oder {@code null}: dann nur als SQL. */
    public Parsed getParsed() { return parsed; }
    public State getState() { return state; }
    public long getFound() { return found; }
    public String getProblem() { return problem; }

    /** Erwartung als Text: „8“, „8–14“, „ab 3“. */
    public String expected() {
        if (min == null && max == null) {
            return "";
        }
        if (max == null) {
            return "ab " + min;
        }
        if (min == null || min.equals(max)) {
            return String.valueOf(max);
        }
        return min + "–" + max;
    }

    /** Ob eine gefundene Zahl der Erwartung entspricht. */
    public boolean matches(long n) {
        return (min == null || n >= min) && (max == null || n <= max);
    }

    /** Hält das Ergebnis eines Laufs fest. */
    public void record(long n) {
        found = n;
        problem = null;
        state = matches(n) ? State.OK : required ? State.WRONG : State.SKIPPED;
    }

    /** Hält einen Fehler fest; ein Beispiel, das nicht Pflicht ist, gilt als übersprungen. */
    public void fail(String message) {
        found = -1;
        problem = message;
        state = required ? State.FAILED : State.SKIPPED;
    }

    public void reset() {
        state = State.OPEN;
        found = -1;
        problem = null;
    }

    @Override
    public String toString() {
        return nr + " " + title;
    }

    // ------------------------------------------------------------------ Zerlegen

    /** Wörter, Zeichenketten (Wert ohne Hochkommas), Zahlen und Zeichen der Anweisung. */
    static final class Token {
        final char type;   // W Wort, S Zeichenkette, N Zahl, P Zeichen
        final String text;

        Token(char type, String text) {
            this.type = type;
            this.text = text;
        }

        boolean word(String w) {
            return type == 'W' && text.equalsIgnoreCase(w);
        }

        boolean sym(String s) {
            return type == 'P' && text.equals(s);
        }

        @Override
        public String toString() {
            return type + ":" + text;
        }
    }

    static List<Token> tokens(String sql) {
        List<Token> out = new ArrayList<Token>();
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '\'') {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                while (j < n) {
                    char d = sql.charAt(j);
                    if (d == '\'') {
                        if (j + 1 < n && sql.charAt(j + 1) == '\'') {
                            sb.append('\'');
                            j += 2;
                            continue;
                        }
                        break;
                    }
                    sb.append(d);
                    j++;
                }
                if (j >= n) {
                    return null;   // Zeichenkette ohne Ende
                }
                out.add(new Token('S', sb.toString()));
                i = j + 1;
            } else if (Character.isLetter(c) || c == '_' || c == '"') {
                int j = i;
                while (j < n && (Character.isLetterOrDigit(sql.charAt(j)) || "_$#.\"".indexOf(sql.charAt(j)) >= 0)) {
                    j++;
                }
                out.add(new Token('W', sql.substring(i, j)));
                i = j;
            } else if (Character.isDigit(c)) {
                int j = i;
                while (j < n && (Character.isDigit(sql.charAt(j)) || sql.charAt(j) == '.')) {
                    j++;
                }
                out.add(new Token('N', sql.substring(i, j)));
                i = j;
            } else if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                return null;   // Kommentar: nicht zerlegen
            } else if ((c == '>' || c == '<' || c == '!') && i + 1 < n && sql.charAt(i + 1) == '=') {
                out.add(new Token('P', sql.substring(i, i + 2)));
                i += 2;
            } else {
                out.add(new Token('P', String.valueOf(c)));
                i++;
            }
        }
        return out;
    }

    /**
     * Löst die Textbedingung heraus, wenn die Abfrage nur aus ihr besteht;
     * sonst {@code null}.
     */
    public static Parsed parse(String sql) {
        String s = sql.trim();
        if (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1);
        }
        List<Token> t = tokens(s);
        if (t == null || t.isEmpty() || !t.get(0).word("SELECT")) {
            return null;
        }
        int from = -1;
        int where = -1;
        int order = t.size();
        int selects = 0;
        int depth = 0;
        for (int i = 0; i < t.size(); i++) {
            Token k = t.get(i);
            if (k.sym("(")) {
                depth++;
            } else if (k.sym(")")) {
                depth--;
            } else if (k.word("SELECT")) {
                selects++;
            } else if (depth == 0 && k.word("FROM") && from < 0) {
                from = i;
            } else if (depth == 0 && k.word("WHERE") && where < 0) {
                where = i;
            } else if (depth == 0 && k.word("ORDER") && i + 1 < t.size() && t.get(i + 1).word("BY") && where >= 0) {
                order = Math.min(order, i);
            } else if (depth == 0 && (k.word("GROUP") || k.word("UNION") || k.word("CONNECT") || k.word("FETCH")
                    || k.word("OFFSET") || k.word("HAVING") || k.word("MINUS") || k.word("INTERSECT"))) {
                return null;
            }
        }
        if (selects != 1 || from < 0 || where < 0 || where < from) {
            return null;
        }
        // FROM tabelle [alias] WHERE: genau eine Tabelle
        int span = where - from - 1;
        if (span < 1 || span > 2) {
            return null;
        }
        for (int i = from + 1; i < where; i++) {
            if (t.get(i).type != 'W') {
                return null;
            }
        }
        return condition(t.subList(where + 1, order));
    }

    private static Parsed condition(List<Token> c) {
        if (c.size() < 6 || c.get(0).type != 'W' || !c.get(1).sym("(") || c.get(2).type != 'W' || !c.get(3).sym(",")) {
            return null;
        }
        String fn = c.get(0).text.toUpperCase(Locale.ROOT);
        int close = -1;
        int depth = 0;
        for (int i = 1; i < c.size(); i++) {
            if (c.get(i).sym("(")) {
                depth++;
            } else if (c.get(i).sym(")")) {
                depth--;
                if (depth == 0) {
                    close = i;
                    break;
                }
            }
        }
        if (close < 0) {
            return null;
        }
        List<Token> args = new ArrayList<Token>();   // Argumente nach der Spalte, getrennt durch Kommas
        for (int i = 4; i < close; i++) {
            Token k = c.get(i);
            boolean comma = (i - 4) % 2 == 1;
            if (comma) {
                if (!k.sym(",")) {
                    return null;
                }
            } else {
                if (k.type == 'P') {
                    return null;
                }
                args.add(k);
            }
        }
        if ((close - 4) % 2 != 1 || args.isEmpty() || args.get(0).type != 'S') {
            return null;
        }
        List<Token> rest = c.subList(close + 1, c.size());
        boolean greaterZero = rest.size() == 2 && rest.get(0).sym(">") && rest.get(1).type == 'N' && rest.get(1).text.equals("0");
        String text = args.get(0).text;
        switch (fn) {
            case "CONTAINS":
                if (!greaterZero || args.size() > 2 || (args.size() == 2 && args.get(1).type != 'N')) {
                    return null;
                }
                return new Parsed(BenchIndex.Kind.TEXT, BenchQuery.of(text));
            case "CATSEARCH":
                if (!greaterZero || args.size() != 2) {
                    return null;
                }
                Token cond = args.get(1);
                if (cond.type == 'S') {
                    return new Parsed(BenchIndex.Kind.CATALOG, new BenchQuery(text, cond.text, null));
                }
                return cond.word("NULL") ? new Parsed(BenchIndex.Kind.CATALOG, BenchQuery.of(text)) : null;
            case "MATCHES":
                if (!greaterZero || args.size() > 2 || (args.size() == 2 && args.get(1).type != 'N')) {
                    return null;
                }
                return new Parsed(BenchIndex.Kind.RULE, BenchQuery.of(text));
            case "JSON_TEXTCONTAINS":
                if (!rest.isEmpty() || args.size() != 2 || args.get(1).type != 'S') {
                    return null;
                }
                return new Parsed(BenchIndex.Kind.JSON, new BenchQuery(args.get(1).text, null, text));
            default:
                return null;
        }
    }
}
