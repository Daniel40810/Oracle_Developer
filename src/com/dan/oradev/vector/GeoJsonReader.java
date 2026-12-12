package com.dan.oradev.vector;

import com.dan.oradev.gdal.Json;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Liest GeoJSON Objekt für Objekt, ohne die Datei als Ganzes in den Speicher
 * zu holen: eine FeatureCollection, ein einzelnes Feature oder eine Folge
 * davon, eines je Zeile. So lassen sich auch große Dateien laden.
 */
public final class GeoJsonReader {

    /** Empfänger der Objekte in der Reihenfolge der Datei. */
    public interface Sink {
        /**
         * @param properties die Attribute; nie {@code null}
         * @param geometry   das Geometrie-Objekt oder {@code null}
         * @return {@code false} beendet das Lesen
         */
        boolean feature(Map<String, Object> properties, Object geometry) throws IOException;
    }

    /** Was die Datei über sich sagt. */
    public static final class Header {
        int epsg = 4326;
        boolean crsStated;
        String name = "";
        long features;
        boolean stopped;

        /** EPSG-Nummer des Koordinatensystems; ohne Angabe gilt nach dem Standard WGS 84 (4326). */
        public int getEpsg() { return epsg; }
        /** {@code true}, wenn die Datei ihr Koordinatensystem nennt. */
        public boolean isCrsStated() { return crsStated; }
        public String getName() { return name; }
        /** Wie viele Objekte an den Empfänger gingen. */
        public long getFeatures() { return features; }
        /** {@code true}, wenn der Empfänger vor dem Ende aufgehört hat. */
        public boolean isStopped() { return stopped; }
    }

    private GeoJsonReader() { }

    /**
     * Liest die Datei und reicht jedes Objekt weiter.
     *
     * @throws IOException bei Lesefehlern und bei Text, der kein JSON ist
     */
    public static Header read(File file, Sink sink) throws IOException {
        try (Reader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 1 << 16)) {
            return read(in, sink);
        }
    }

    static Header read(Reader in, Sink sink) throws IOException {
        Header h = new Header();
        StringBuilder top = new StringBuilder();
        StringBuilder feature = new StringBuilder();
        StringBuilder key = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        boolean inFeatures = false;
        String lastKey = null;
        boolean keyPending = false;
        char[] buf = new char[1 << 15];
        int n;
        while ((n = in.read(buf)) >= 0) {
            for (int i = 0; i < n; i++) {
                char ch = buf[i];
                boolean capturing = inFeatures && depth >= 3;
                if (inString) {
                    if (capturing) {
                        feature.append(ch);
                    } else if (!inFeatures) {
                        top.append(ch);
                    }
                    if (escape) {
                        escape = false;
                    } else if (ch == '\\') {
                        escape = true;
                    } else if (ch == '"') {
                        inString = false;
                        if (depth == 1 && !inFeatures) {
                            lastKey = key.toString();
                        }
                    } else if (depth == 1 && !inFeatures && key.length() < 64) {
                        key.append(ch);
                    }
                    continue;
                }
                if (ch == '"') {
                    inString = true;
                    key.setLength(0);
                    if (capturing) {
                        feature.append(ch);
                    } else if (!inFeatures) {
                        top.append(ch);
                    }
                    continue;
                }
                if (ch == '{' || ch == '[') {
                    if (ch == '[' && depth == 1 && keyPending && "features".equals(lastKey) && !inFeatures) {
                        inFeatures = true;
                        depth++;
                        top.append("[]");
                        continue;
                    }
                    depth++;
                    if (inFeatures) {
                        if (depth >= 3) {
                            feature.append(ch);
                        }
                    } else {
                        top.append(ch);
                    }
                    continue;
                }
                if (ch == '}' || ch == ']') {
                    depth--;
                    if (depth < 0) {
                        throw new IOException("Kein gültiges JSON: schließende Klammer ohne öffnende");
                    }
                    if (inFeatures) {
                        if (depth >= 2) {
                            feature.append(ch);
                            if (depth == 2) {
                                boolean go = emit(parse(feature), sink, h);
                                feature.setLength(0);
                                if (!go) {
                                    h.stopped = true;
                                    return h;
                                }
                            }
                        } else {
                            inFeatures = false;
                            keyPending = false;
                        }
                        continue;
                    }
                    top.append(ch);
                    if (depth == 0) {
                        Object o = parse(top);
                        top.setLength(0);
                        lastKey = null;
                        keyPending = false;
                        if (!head(o, sink, h)) {
                            h.stopped = true;
                            return h;
                        }
                    }
                    continue;
                }
                if (depth == 1 && !inFeatures) {
                    if (ch == ':') {
                        keyPending = true;
                    } else if (ch == ',') {
                        keyPending = false;
                    }
                }
                if (depth == 0) {
                    // zwischen den Objekten einer Folge: Leerraum und Trennzeichen
                    if (!Character.isWhitespace(ch) && ch != 0x1E && ch != 0xFEFF) {
                        throw new IOException("Kein GeoJSON: Die Datei beginnt nicht mit einem Objekt");
                    }
                    continue;
                }
                if (capturing) {
                    feature.append(ch);
                } else if (!inFeatures) {
                    top.append(ch);
                }
            }
        }
        if (depth != 0 || inString) {
            throw new IOException("Die Datei endet mitten im JSON");
        }
        return h;
    }

    private static Object parse(StringBuilder text) throws IOException {
        try {
            return Json.parse(text.toString());
        } catch (RuntimeException ex) {
            throw new IOException("Kein gültiges JSON: " + ex.getMessage());
        }
    }

    /** Ein Objekt der obersten Ebene: der Kopf einer FeatureCollection, ein einzelnes Feature oder eine bloße Geometrie. */
    private static boolean head(Object o, Sink sink, Header h) throws IOException {
        if (!(o instanceof Map)) {
            return true;
        }
        Map<?, ?> m = (Map<?, ?>) o;
        String type = String.valueOf(m.get("type"));
        if ("Feature".equals(type)) {
            return emit(o, sink, h);
        }
        if ("FeatureCollection".equals(type)) {
            if (m.get("name") instanceof String) {
                h.name = (String) m.get("name");
            }
            String crs = Json.text(o, "crs", "properties", "name");
            if (crs != null) {
                h.crsStated = true;
                h.epsg = epsgOf(crs);
            }
            return true;
        }
        if (m.containsKey("coordinates") || m.containsKey("geometries")) {
            h.features++;
            return sink.feature(new java.util.LinkedHashMap<String, Object>(), o);
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean emit(Object o, Sink sink, Header h) throws IOException {
        if (!(o instanceof Map)) {
            return true;
        }
        Map<?, ?> m = (Map<?, ?>) o;
        Object p = m.get("properties");
        h.features++;
        return sink.feature(p instanceof Map ? (Map<String, Object>) p : new java.util.LinkedHashMap<String, Object>(),
                m.get("geometry"));
    }

    /** EPSG-Nummer aus einer Angabe wie {@code urn:ogc:def:crs:EPSG::25832}; CRS84 ist 4326; Unbekanntes 0. */
    static int epsgOf(String crs) {
        String c = crs == null ? "" : crs.trim().toUpperCase(java.util.Locale.ROOT);
        if (c.endsWith("CRS84") || c.endsWith("CRS84H")) {
            return 4326;
        }
        int at = c.lastIndexOf("EPSG");
        if (at < 0) {
            return 0;
        }
        String digits = c.substring(at + 4).replaceAll("^[^0-9]*", "");
        try {
            return digits.matches("\\d{1,7}") ? Integer.parseInt(digits) : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
