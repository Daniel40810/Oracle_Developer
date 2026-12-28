package com.dan.oradev.mcp;

import java.util.Map;

/**
 * Schreibt JSON in einer Zeile, das Gegenstück zum Leser {@link com.dan.oradev.gdal.Json}: {@link Map} wird zum Objekt,
 * {@link Iterable} und Felder zur Liste. Zeilenumbrüche stehen immer maskiert, denn im Protokoll trennt der Umbruch die Nachrichten.
 */
public final class JsonWriter {

    /** Bis hierhin stellt ein {@code double} jede ganze Zahl genau dar. */
    private static final double EXACT = 9007199254740992.0;

    private JsonWriter() { }

    public static String write(Object value) {
        StringBuilder sb = new StringBuilder(256);
        value(sb, value);
        return sb.toString();
    }

    private static void value(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof CharSequence || v instanceof Character || v instanceof Enum) {
            string(sb, v.toString());
        } else if (v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Number) {
            number(sb, (Number) v);
        } else if (v instanceof Map) {
            object(sb, (Map<?, ?>) v);
        } else if (v instanceof Iterable) {
            list(sb, (Iterable<?>) v);
        } else if (v instanceof Object[]) {
            list(sb, java.util.Arrays.asList((Object[]) v));
        } else {
            throw new IllegalArgumentException("Nicht als JSON darstellbar: " + v.getClass().getName());
        }
    }

    private static void object(StringBuilder sb, Map<?, ?> m) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            string(sb, String.valueOf(e.getKey()));
            sb.append(':');
            value(sb, e.getValue());
        }
        sb.append('}');
    }

    private static void list(StringBuilder sb, Iterable<?> l) {
        sb.append('[');
        boolean first = true;
        for (Object o : l) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            value(sb, o);
        }
        sb.append(']');
    }

    /** Ganze Zahlen ohne Komma: Der Leser macht aus jeder Zahl ein {@code Double}, eine Kennung 1 muss aber als 1 zurückkommen. */
    private static void number(StringBuilder sb, Number n) {
        if (n instanceof Double || n instanceof Float) {
            double d = n.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                sb.append("null");
            } else if (d == Math.rint(d) && Math.abs(d) <= EXACT) {
                sb.append((long) d);
            } else {
                sb.append(d);
            }
        } else {
            sb.append(n);
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20 || c == 0x7F || c == 0x2028 || c == 0x2029 || lonely(s, i)) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    /** Eine halbe Zeichenhälfte ohne Partner; als UTF-8 würde sie zu einem Fragezeichen. */
    private static boolean lonely(String s, int i) {
        char c = s.charAt(i);
        if (Character.isHighSurrogate(c)) {
            return i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1));
        }
        return Character.isLowSurrogate(c) && (i == 0 || !Character.isHighSurrogate(s.charAt(i - 1)));
    }
}
