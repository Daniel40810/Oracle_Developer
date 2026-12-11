package com.dan.oradev.gdal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kleiner JSON-Leser für die Auskünfte von GDAL. Objekte werden zu
 * {@link Map}, Listen zu {@link List}, Zahlen zu {@link Double}; mehr braucht
 * {@code gdalinfo -json} nicht.
 */
public final class Json {

    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    /**
     * Liest einen JSON-Text.
     *
     * @throws IllegalArgumentException wenn der Text kein gültiges JSON ist
     */
    public static Object parse(String text) {
        Json j = new Json(text == null ? "" : text);
        j.space();
        Object v = j.value();
        j.space();
        if (j.i < j.s.length()) {
            throw j.bad("Text nach dem Ende");
        }
        return v;
    }

    private IllegalArgumentException bad(String what) {
        return new IllegalArgumentException("Kein gültiges JSON (" + what + " an Stelle " + i + ")");
    }

    private void space() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
    }

    private Object value() {
        if (i >= s.length()) {
            throw bad("vorzeitiges Ende");
        }
        char c = s.charAt(i);
        if (c == '{') {
            return object();
        }
        if (c == '[') {
            return array();
        }
        if (c == '"') {
            return string();
        }
        if (s.startsWith("true", i)) {
            i += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", i)) {
            i += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", i)) {
            i += 4;
            return null;
        }
        return number();
    }

    private Map<String, Object> object() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        i++;
        space();
        if (i < s.length() && s.charAt(i) == '}') {
            i++;
            return out;
        }
        while (true) {
            space();
            if (i >= s.length() || s.charAt(i) != '"') {
                throw bad("Name erwartet");
            }
            String key = string();
            space();
            if (i >= s.length() || s.charAt(i) != ':') {
                throw bad("Doppelpunkt erwartet");
            }
            i++;
            space();
            out.put(key, value());
            space();
            if (i < s.length() && s.charAt(i) == ',') {
                i++;
                continue;
            }
            if (i < s.length() && s.charAt(i) == '}') {
                i++;
                return out;
            }
            throw bad("Komma oder } erwartet");
        }
    }

    private List<Object> array() {
        List<Object> out = new ArrayList<Object>();
        i++;
        space();
        if (i < s.length() && s.charAt(i) == ']') {
            i++;
            return out;
        }
        while (true) {
            space();
            out.add(value());
            space();
            if (i < s.length() && s.charAt(i) == ',') {
                i++;
                continue;
            }
            if (i < s.length() && s.charAt(i) == ']') {
                i++;
                return out;
            }
            throw bad("Komma oder ] erwartet");
        }
    }

    private String string() {
        StringBuilder sb = new StringBuilder();
        i++;
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i >= s.length()) {
                break;
            }
            char e = s.charAt(i++);
            switch (e) {
                case 'n': sb.append('\n'); break;
                case 't': sb.append('\t'); break;
                case 'r': sb.append('\r'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'u':
                    if (i + 4 > s.length()) {
                        throw bad("unvollständiges \\u");
                    }
                    try {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw bad("ungültiges \\u");
                    }
                    i += 4;
                    break;
                default: sb.append(e);
            }
        }
        throw bad("Zeichenkette ohne Ende");
    }

    private Double number() {
        int start = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
            i++;
        }
        String t = s.substring(start, i);
        // GDAL schreibt fehlende Werte gelegentlich als NaN oder Infinity
        if (t.isEmpty()) {
            for (String word : new String[] {"NaN", "Infinity", "-Infinity", "nan", "inf", "-inf"}) {
                if (s.startsWith(word, i)) {
                    i += word.length();
                    return word.toLowerCase(java.util.Locale.ROOT).startsWith("n") ? Double.NaN
                            : word.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
                }
            }
            throw bad("Wert erwartet");
        }
        if (t.equals("-") && s.startsWith("Infinity", i)) {
            i += 8;
            return Double.NEGATIVE_INFINITY;
        }
        try {
            return Double.valueOf(t);
        } catch (NumberFormatException ex) {
            throw bad("Zahl erwartet");
        }
    }

    // ------------------------------------------------------------------ Zugriff

    /** Der Wert unter einem Pfad aus Namen, oder {@code null}, wenn ein Glied fehlt. */
    @SuppressWarnings("unchecked")
    public static Object at(Object root, String... path) {
        Object cur = root;
        for (String p : path) {
            if (!(cur instanceof Map)) {
                return null;
            }
            cur = ((Map<String, Object>) cur).get(p);
        }
        return cur;
    }

    public static String text(Object root, String... path) {
        Object v = at(root, path);
        return v instanceof String ? (String) v : null;
    }

    public static Double number(Object root, String... path) {
        Object v = at(root, path);
        return v instanceof Double ? (Double) v : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object root, String... path) {
        Object v = at(root, path);
        return v instanceof List ? (List<Object>) v : new ArrayList<Object>();
    }

    /** Eine Liste aus Zahlen als Feld; {@code null}, wenn sie fehlt oder etwas anderes enthält. */
    public static double[] numbers(Object root, String... path) {
        Object v = at(root, path);
        if (!(v instanceof List)) {
            return null;
        }
        List<?> l = (List<?>) v;
        double[] out = new double[l.size()];
        for (int k = 0; k < out.length; k++) {
            if (!(l.get(k) instanceof Double)) {
                return null;
            }
            out[k] = (Double) l.get(k);
        }
        return out;
    }
}
