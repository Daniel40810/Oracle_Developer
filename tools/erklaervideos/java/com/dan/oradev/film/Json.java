package com.dan.oradev.film;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Gerade so viel JSON, wie der Mitschnitt braucht: Map, List, String, Zahl, Wahrheitswert, null. */
final class Json {

    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    static Object lies(String text) {
        Json j = new Json(text);
        Object o = j.wert();
        j.leer();
        if (j.i != text.length()) {
            throw new IllegalArgumentException("Rest hinter dem JSON bei " + j.i);
        }
        return o;
    }

    static String schreib(Object o) {
        StringBuilder b = new StringBuilder();
        schreib(o, b);
        return b.toString();
    }

    private static void schreib(Object o, StringBuilder b) {
        if (o == null || o instanceof Boolean) {
            b.append(o);
        } else if (o instanceof BigDecimal d) {
            b.append(d.signum() == 0 ? "0" : d.toPlainString());
        } else if (o instanceof Number) {
            b.append(o);
        } else if (o instanceof Map<?, ?> m) {
            String trenn = "{";
            for (Map.Entry<?, ?> e : m.entrySet()) {
                b.append(trenn);
                text(String.valueOf(e.getKey()), b);
                b.append(':');
                schreib(e.getValue(), b);
                trenn = ",";
            }
            b.append(m.isEmpty() ? "{}" : "}");
        } else if (o instanceof List<?> l) {
            String trenn = "[";
            for (Object x : l) {
                b.append(trenn);
                schreib(x, b);
                trenn = ",";
            }
            b.append(l.isEmpty() ? "[]" : "]");
        } else {
            text(o.toString(), b);
        }
    }

    private static void text(String t, StringBuilder b) {
        b.append('"');
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 32 || c == 0x2028 || c == 0x2029 || Character.isSurrogate(c)) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
                }
            }
        }
        b.append('"');
    }

    private void leer() {
        while (i < s.length() && s.charAt(i) <= ' ') {
            i++;
        }
    }

    private Object wert() {
        leer();
        char c = s.charAt(i);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            for (leer(); s.charAt(i) != '}'; leer()) {
                if (s.charAt(i) == ',') {
                    i++;
                    leer();
                }
                String k = zeichenkette();
                leer();
                i++; // Doppelpunkt
                m.put(k, wert());
            }
            i++;
            return m;
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>();
            i++;
            for (leer(); s.charAt(i) != ']'; leer()) {
                if (s.charAt(i) == ',') {
                    i++;
                }
                l.add(wert());
            }
            i++;
            return l;
        }
        if (c == '"') {
            return zeichenkette();
        }
        int a = i;
        while (i < s.length() && ",]} \t".indexOf(s.charAt(i)) < 0) {
            i++;
        }
        String w = s.substring(a, i);
        return switch (w) {
            case "null" -> null;
            case "true" -> true;
            case "false" -> false;
            default -> new BigDecimal(w);
        };
    }

    private String zeichenkette() {
        StringBuilder b = new StringBuilder();
        i++;
        while (s.charAt(i) != '"') {
            char c = s.charAt(i++);
            if (c != '\\') {
                b.append(c);
                continue;
            }
            c = s.charAt(i++);
            switch (c) {
                case 'n' -> b.append('\n');
                case 'r' -> b.append('\r');
                case 't' -> b.append('\t');
                case 'u' -> {
                    b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                }
                default -> b.append(c);
            }
        }
        i++;
        return b.toString();
    }
}
