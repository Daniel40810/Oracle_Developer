package com.dan.oradev.vector;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ein Attributfeld einer Vektordatei und die Spalte, die in Oracle daraus wird. */
public final class VectorField {

    /** Was das Feld enthält. */
    public enum Kind { INT, LONG, REAL, BOOL, TEXT, DATE, DATETIME, OTHER }

    private static final Pattern WHEN = Pattern.compile(
            "(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})(?:[T ](\\d{1,2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?)?\\s*(?:Z|[+-]\\d{2}(?::?\\d{2})?)?");

    private final String name;
    private final Kind kind;
    private final int width;
    private String column;

    /**
     * @param width bei Text die größte Länge in Zeichen; 0: unbekannt
     */
    public VectorField(String name, Kind kind, int width) {
        this.name = name == null ? "" : name;
        this.kind = kind;
        this.width = Math.max(0, width);
        this.column = VectorTarget.launder(this.name);
    }

    /** Das Feld nach den Angaben von GDAL: Typ, Untertyp und Breite. */
    public static VectorField ofOgr(String name, String type, String subType, int width) {
        String t = type == null ? "" : type.trim();
        Kind k;
        if ("Integer".equals(t)) {
            k = "Boolean".equals(subType) ? Kind.BOOL : Kind.INT;
        } else if ("Integer64".equals(t)) {
            k = Kind.LONG;
        } else if ("Real".equals(t)) {
            k = Kind.REAL;
        } else if ("String".equals(t) || "Time".equals(t)) {
            k = Kind.TEXT;
        } else if ("Date".equals(t)) {
            k = Kind.DATE;
        } else if ("DateTime".equals(t)) {
            k = Kind.DATETIME;
        } else {
            k = Kind.OTHER;
        }
        return new VectorField(name, k, k == Kind.TEXT ? width : 0);
    }

    /** Name des Felds in der Datei. */
    public String getName() { return name; }
    public Kind getKind() { return kind; }
    public int getWidth() { return width; }
    /** Name der Spalte in Oracle: groß, ohne Sonderzeichen, kein reserviertes Wort. */
    public String getColumn() { return column; }
    void setColumn(String column) { this.column = column; }

    /** Der Spaltentyp für CREATE TABLE. */
    public String oracleType() {
        switch (kind) {
            case INT: return "NUMBER(10)";
            case LONG: return "NUMBER(19)";
            case REAL: return "NUMBER";
            case BOOL: return "NUMBER(1)";
            case DATE: return "DATE";
            case DATETIME: return "TIMESTAMP";
            case TEXT:
                if (width > 4000) {
                    return "CLOB";
                }
                return "VARCHAR2(" + (width == 0 ? 4000 : roomy(width)) + " CHAR)";
            default: return "VARCHAR2(4000 CHAR)";
        }
    }

    /** Etwas Luft über der größten gefundenen Länge, auf eine runde Zahl. */
    private static int roomy(int w) {
        for (int step : new int[] {20, 50, 100, 255, 500, 1000, 2000, 4000}) {
            if (w <= step) {
                return step;
            }
        }
        return 4000;
    }

    /** Der JDBC-Typ für {@code setNull}. */
    public int sqlType() {
        switch (kind) {
            case INT:
            case LONG:
            case REAL:
            case BOOL: return Types.NUMERIC;
            case DATE:
            case DATETIME: return Types.TIMESTAMP;
            default: return Types.VARCHAR;
        }
    }

    /**
     * Macht aus einem Wert der Datei den Wert für die Spalte.
     *
     * @param value Zahl, Text, Wahrheitswert, Liste oder Objekt aus dem JSON; {@code null} bleibt {@code null}
     * @throws IllegalArgumentException wenn der Wert nicht zum Typ des Felds passt
     */
    public Object convert(Object value) {
        if (value == null) {
            return null;
        }
        switch (kind) {
            case INT:
            case LONG:
            case REAL:
                if (value instanceof Number) {
                    double d = ((Number) value).doubleValue();
                    if (Double.isNaN(d) || Double.isInfinite(d)) {
                        return null;
                    }
                    return kind == Kind.REAL ? (Object) new BigDecimal(String.valueOf(d)) : (Object) Long.valueOf(Math.round(d));
                }
                if (value instanceof Boolean) {
                    return Long.valueOf(((Boolean) value).booleanValue() ? 1 : 0);
                }
                try {
                    String s = value.toString().trim();
                    return s.isEmpty() ? null : new BigDecimal(s);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Feld " + name + ": „" + value + "“ ist keine Zahl");
                }
            case BOOL:
                if (value instanceof Boolean) {
                    return Long.valueOf(((Boolean) value).booleanValue() ? 1 : 0);
                }
                if (value instanceof Number) {
                    return Long.valueOf(((Number) value).doubleValue() != 0 ? 1 : 0);
                }
                return Long.valueOf("true".equalsIgnoreCase(value.toString().trim()) || "1".equals(value.toString().trim()) ? 1 : 0);
            case DATE:
            case DATETIME: {
                Timestamp t = when(value.toString());
                if (t == null) {
                    if (value.toString().trim().isEmpty()) {
                        return null;
                    }
                    throw new IllegalArgumentException("Feld " + name + ": „" + value + "“ ist kein Datum");
                }
                return t;
            }
            case TEXT:
                return value instanceof Number ? plain((Number) value) : value instanceof Map || value instanceof List
                        ? json(value) : value.toString();
            default:
                return value instanceof String ? value : json(value);
        }
    }

    /** Liest ein Datum mit oder ohne Uhrzeit, mit Strich oder Schrägstrich; eine Zeitzone am Ende wird überlesen. */
    static Timestamp when(String text) {
        Matcher m = WHEN.matcher(text == null ? "" : text.trim());
        if (!m.matches()) {
            return null;
        }
        try {
            LocalDate d = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            if (m.group(4) == null) {
                return Timestamp.valueOf(d.atStartOfDay());
            }
            int nanos = m.group(7) == null ? 0 : Integer.parseInt((m.group(7) + "000000000").substring(0, 9));
            return Timestamp.valueOf(LocalDateTime.of(d.getYear(), d.getMonthValue(), d.getDayOfMonth(), Integer.parseInt(m.group(4)),
                    Integer.parseInt(m.group(5)), m.group(6) == null ? 0 : Integer.parseInt(m.group(6)), nanos));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** {@code true}, wenn der Text ein Datum ist; {@code time} sagt, ob eine Uhrzeit dabei sein darf. */
    static boolean looksLikeWhen(String text, boolean time) {
        Matcher m = WHEN.matcher(text == null ? "" : text.trim());
        return m.matches() && (time || m.group(4) == null) && when(text) != null;
    }

    static String plain(Number n) {
        double d = n.doubleValue();
        if (d == Math.rint(d) && Math.abs(d) < 1e15) {
            return String.valueOf((long) d);
        }
        return new BigDecimal(String.valueOf(d)).toPlainString();
    }

    /** Ein Wert als JSON-Text: für Listen und Objekte, die in eine Textspalte gehen. */
    static String json(Object v) {
        StringBuilder sb = new StringBuilder();
        json(sb, v);
        return sb.toString();
    }

    private static void json(StringBuilder sb, Object v) {
        if (v == null || v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Number) {
            sb.append(plain((Number) v));
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                json(sb, String.valueOf(e.getKey()));
                sb.append(':');
                json(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                json(sb, o);
            }
            sb.append(']');
        } else {
            sb.append('"');
            for (char ch : v.toString().toCharArray()) {
                if (ch == '"' || ch == '\\') {
                    sb.append('\\').append(ch);
                } else if (ch < 0x20) {
                    sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                } else {
                    sb.append(ch);
                }
            }
            sb.append('"');
        }
    }

    /** Etwa „name → NAME VARCHAR2(100 CHAR)". */
    @Override
    public String toString() {
        return name + " → " + column + " " + oracleType();
    }
}
