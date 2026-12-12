package com.dan.oradev.tiles;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Woher die Kacheln kommen: eine Adresse mit den Platzhaltern {@code {z}},
 * {@code {x}} und {@code {y}}. Ohne eigene Angabe ist es der Standard von
 * OpenStreetMap, genau in der Form, die dessen Nutzungsregeln verlangen.
 */
public final class TileSource {

    /** Die Adresse, die die Nutzungsregeln von tile.openstreetmap.org vorschreiben. */
    public static final String OSM = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
    /** Namensnennung, die zu den Daten von OpenStreetMap gehört. */
    public static final String ATTRIBUTION = "© OpenStreetMap contributors";
    /** Wohin ein Klick auf die Namensnennung führt. */
    public static final String COPYRIGHT_PAGE = "https://www.openstreetmap.org/copyright";
    /**
     * Ein eigener, gleichbleibender User-Agent, der das Programm nennt; die
     * Nutzungsregeln sperren allgemeine Kennungen von Bibliotheken.
     */
    public static final String USER_AGENT = "Oracle_Developer/1.19 (+https://github.com/Daniel40810/Oracle_Developer)";
    /** Feinste Stufe des OSM-Standards. */
    public static final int OSM_MAX_ZOOM = 19;

    private final String template;

    private TileSource(String template) {
        this.template = template;
    }

    /** Der Standard: tile.openstreetmap.org. */
    public static TileSource osm() {
        return new TileSource(OSM);
    }

    /**
     * Eine Quelle aus einer Adresse; leer heißt Standard.
     *
     * @throws IllegalArgumentException mit dem Grund, wenn die Adresse nicht taugt
     */
    public static TileSource of(String template) {
        String t = template == null ? "" : template.trim();
        if (t.isEmpty()) {
            return osm();
        }
        String problem = problem(t);
        if (!problem.isEmpty()) {
            throw new IllegalArgumentException(problem);
        }
        return new TileSource(t);
    }

    /** Was an einer Adresse nicht stimmt; leer, wenn sie taugt. */
    public static String problem(String template) {
        String t = template == null ? "" : template.trim();
        if (t.isEmpty()) {
            return "";
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return "Die Adresse muss mit https:// (oder http://) beginnen";
        }
        for (String p : new String[] {"{z}", "{x}", "{y}"}) {
            if (!t.contains(p)) {
                return "Der Platzhalter " + p + " fehlt";
            }
        }
        if (lower.startsWith("http://tile.openstreetmap.org/") || lower.matches("https?://[abc]\\.tile\\.openstreetmap\\.org/.*")) {
            return "Für OpenStreetMap gilt nur " + OSM + " (so verlangen es die Nutzungsregeln)";
        }
        try {
            URI u = URI.create(t.replace("{z}", "0").replace("{x}", "0").replace("{y}", "0"));
            if (u.getHost() == null || u.getHost().isEmpty()) {
                return "In der Adresse fehlt der Server";
            }
        } catch (IllegalArgumentException ex) {
            return "Die Adresse lässt sich nicht lesen: " + ex.getMessage();
        }
        return "";
    }

    public String getTemplate() {
        return template;
    }

    /** {@code true} für tile.openstreetmap.org. */
    public boolean isOsm() {
        return OSM.equals(template);
    }

    /** Die Adresse einer Kachel. */
    public URI uri(TileKey key) {
        return URI.create(template.replace("{z}", String.valueOf(key.getZ())).replace("{x}", String.valueOf(key.getX()))
                .replace("{y}", String.valueOf(key.getY())));
    }

    /** Der Server, etwa {@code tile.openstreetmap.org}. */
    public String getHost() {
        try {
            String h = uri(new TileKey(0, 0, 0)).getHost();
            return h == null ? template : h;
        } catch (IllegalArgumentException ex) {
            return template;
        }
    }

    /** Name in der Ebenenliste. */
    public String getName() {
        return isOsm() ? "Hintergrund: OpenStreetMap" : "Hintergrund: " + getHost();
    }

    /** Was unten rechts auf der Karte steht, solange Kacheln zu sehen sind. */
    public String getAttribution() {
        return isOsm() ? ATTRIBUTION : ATTRIBUTION + " · Kacheln: " + getHost();
    }

    public int getMaxZoom() {
        return OSM_MAX_ZOOM;
    }

    /**
     * Name des Ordners im Zwischenspeicher: je Adresse ein eigener, damit
     * Kacheln verschiedener Quellen sich nicht mischen.
     */
    public String getCacheId() {
        if (isOsm()) {
            return "osm";
        }
        String host = getHost().replaceAll("[^A-Za-z0-9.-]", "_");
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(template.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(host).append('-');
            for (int i = 0; i < 4; i++) {
                sb.append(String.format(Locale.ROOT, "%02x", d[i] & 0xFF));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            return host + "-" + Integer.toHexString(template.hashCode());
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof TileSource && ((TileSource) o).template.equals(template);
    }

    @Override
    public int hashCode() {
        return template.hashCode();
    }

    @Override
    public String toString() {
        return template;
    }
}
