package com.dan.oradev.tiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Der Zwischenspeicher auf der Platte: je Quelle ein Ordner, darin
 * {@code z/x/y.png} und daneben {@code y.meta} mit Ablaufzeit, ETag und
 * Last-Modified. Wie lange eine Kachel gilt, sagen die Antwortköpfe des
 * Servers ({@code Cache-Control}, {@code Expires}); ohne sie sieben Tage.
 * Wird der Speicher größer als erlaubt, gehen die am längsten nicht
 * gebrauchten Kacheln.
 */
public final class TileCache {

    /** Größe, ab der aufgeräumt wird. */
    public static final long DEFAULT_LIMIT = 256L * 1024 * 1024;
    /** So lange gilt eine Kachel, wenn der Server nichts sagt (Nutzungsregeln von OSM: mindestens sieben Tage). */
    public static final long DEFAULT_LIFETIME = 7L * 24 * 3600 * 1000;

    /** Eine gespeicherte Kachel. */
    public static final class Entry {
        private final byte[] bytes;
        private final long expires;
        private final String etag;
        private final String lastModified;
        private final String headers;

        Entry(byte[] bytes, long expires, String etag, String lastModified, String headers) {
            this.bytes = bytes;
            this.expires = expires;
            this.etag = etag;
            this.lastModified = lastModified;
            this.headers = headers == null ? "" : headers;
        }

        public byte[] getBytes() { return bytes; }
        public long getExpires() { return expires; }
        public String getEtag() { return etag; }
        public String getLastModified() { return lastModified; }
        /** Die Antwortköpfe, aus denen der Ablauf stammt ({@code Cache-Control}, {@code Age}, {@code Expires}); leer, wenn unbekannt. */
        public String getHeaders() { return headers; }

        public boolean isFresh(long now) {
            return now < expires;
        }
    }

    private final File root;
    private final long limit;
    private long size = -1;

    public TileCache(File root, long limit) {
        this.root = root;
        this.limit = limit;
    }

    /**
     * Der übliche Ort: unter Windows {@code %LOCALAPPDATA%\OracleDeveloper\Kacheln}
     * (nicht im Roaming-Profil), sonst im Datenordner des Programms.
     */
    public static File defaultRoot() {
        String home = System.getProperty(com.dan.oradev.store.AppPaths.PROP_HOME);
        String local = System.getenv("LOCALAPPDATA");
        if ((home == null || home.trim().isEmpty()) && local != null && !local.isEmpty()) {
            return new File(new File(local, "OracleDeveloper"), "Kacheln");
        }
        return com.dan.oradev.store.AppPaths.file("kacheln");
    }

    public File getRoot() {
        return root;
    }

    public long getLimit() {
        return limit;
    }

    private File dir(TileSource s) {
        return new File(root, s.getCacheId());
    }

    private File png(TileSource s, TileKey k) {
        return new File(dir(s), k.getZ() + File.separator + k.getX() + File.separator + k.getY() + ".png");
    }

    private File meta(TileSource s, TileKey k) {
        return new File(dir(s), k.getZ() + File.separator + k.getX() + File.separator + k.getY() + ".meta");
    }

    /** Die gespeicherte Kachel oder {@code null}; sie gilt damit als gerade gebraucht. */
    public Entry read(TileSource s, TileKey k) {
        File f = png(s, k);
        File m = meta(s, k);
        if (!f.isFile() || !m.isFile()) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            Properties p = new Properties();
            try (InputStream in = new FileInputStream(m)) {
                p.load(in);
            }
            long expires = Long.parseLong(p.getProperty("expires", "0"));
            // die Zeit des letzten Gebrauchs: Danach räumt der Speicher auf
            if (!f.setLastModified(System.currentTimeMillis())) {
                // ohne Schreibrecht bleibt die alte Zeit; das schadet nur der Reihenfolge beim Aufräumen
                f.getName();
            }
            return new Entry(bytes, expires, p.getProperty("etag"), p.getProperty("lastModified"), p.getProperty("headers"));
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    /** Legt eine Kachel ab (ersetzt eine vorhandene). */
    public void write(TileSource s, TileKey k, byte[] bytes, long expires, String etag, String lastModified) throws IOException {
        write(s, k, bytes, expires, etag, lastModified, null);
    }

    /** Legt eine Kachel ab und merkt sich, aus welchen Antwortköpfen ihr Ablauf stammt. */
    public void write(TileSource s, TileKey k, byte[] bytes, long expires, String etag, String lastModified, String headers)
            throws IOException {
        File f = png(s, k);
        File d = f.getParentFile();
        if (!d.isDirectory() && !d.mkdirs() && !d.isDirectory()) {
            throw new IOException("Ordner nicht anlegbar: " + d);
        }
        long before = f.isFile() ? f.length() : 0;
        File tmp = new File(d, k.getY() + ".png.part");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        writeMeta(s, k, expires, etag, lastModified, headers);
        grow(bytes.length - before);
    }

    /** Nach einer Antwort 304: Die Kachel bleibt, ihre Ablaufzeit und Kennungen werden erneuert. */
    public void refresh(TileSource s, TileKey k, long expires, String etag, String lastModified) throws IOException {
        refresh(s, k, expires, etag, lastModified, null);
    }

    /** Wie {@link #refresh(TileSource, TileKey, long, String, String)}, mit den Antwortköpfen der 304. */
    public void refresh(TileSource s, TileKey k, long expires, String etag, String lastModified, String headers) throws IOException {
        Entry old = read(s, k);
        writeMeta(s, k, expires, etag != null ? etag : old == null ? null : old.getEtag(),
                lastModified != null ? lastModified : old == null ? null : old.getLastModified(), headers);
    }

    private void writeMeta(TileSource s, TileKey k, long expires, String etag, String lastModified, String headers) throws IOException {
        Properties p = new Properties();
        p.setProperty("expires", String.valueOf(expires));
        p.setProperty("fetched", String.valueOf(System.currentTimeMillis()));
        if (headers != null && !headers.isEmpty()) {
            p.setProperty("headers", headers);
        }
        if (etag != null) {
            p.setProperty("etag", etag);
        }
        if (lastModified != null) {
            p.setProperty("lastModified", lastModified);
        }
        File m = meta(s, k);
        File tmp = new File(m.getParentFile(), k.getY() + ".meta.part");
        try (OutputStream out = new FileOutputStream(tmp)) {
            p.store(out, s.getTemplate());
        }
        Files.move(tmp.toPath(), m.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Größe aller Kacheln im Speicher in Byte. */
    public synchronized long size() {
        if (size < 0) {
            size = 0;
            for (File f : pngs()) {
                size += f.length();
            }
        }
        return size;
    }

    private synchronized void grow(long delta) {
        if (size < 0) {
            size();
        } else {
            size += delta;
        }
        if (size > limit) {
            trim((long) (limit * 0.8));
        }
    }

    /** Löscht die am längsten nicht gebrauchten Kacheln, bis höchstens {@code target} Byte bleiben. */
    public synchronized void trim(long target) {
        List<File> all = pngs();
        Collections.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long total = 0;
        for (File f : all) {
            total += f.length();
        }
        for (File f : all) {
            if (total <= target) {
                break;
            }
            long len = f.length();
            File m = new File(f.getParentFile(), f.getName().replace(".png", ".meta"));
            if (f.delete()) {
                total -= len;
                m.delete();
            }
        }
        size = total;
    }

    /** Leert den Speicher einer Quelle; liefert, wie viele Byte frei wurden. */
    public synchronized long clear(TileSource s) {
        long freed = 0;
        List<File> files = new ArrayList<File>();
        collect(dir(s), files, false);
        for (File f : files) {
            long len = f.getName().endsWith(".png") ? f.length() : 0;
            if (f.delete()) {
                freed += len;
            }
        }
        size = -1;
        return freed;
    }

    private List<File> pngs() {
        List<File> out = new ArrayList<File>();
        collect(root, out, true);
        return out;
    }

    private static void collect(File dir, List<File> out, boolean onlyPng) {
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File k : kids) {
            if (k.isDirectory()) {
                collect(k, out, onlyPng);
            } else if (!onlyPng || k.getName().endsWith(".png")) {
                out.add(k);
            }
        }
    }

    // ------------------------------------------------------------------ Ablaufzeit

    /**
     * Bis wann eine Antwort gilt: {@code Cache-Control: max-age} (abzüglich
     * {@code Age}), sonst {@code Expires}, sonst sieben Tage. {@code no-cache}
     * und {@code no-store} heißen: vor jedem Gebrauch nachfragen.
     */
    public static long expiresFrom(Map<String, List<String>> headers, long now) {
        String cc = header(headers, "cache-control");
        if (cc != null) {
            String l = cc.toLowerCase(Locale.ROOT);
            if (l.contains("no-store") || l.contains("no-cache")) {
                return now;
            }
            for (String part : l.split(",")) {
                String p = part.trim();
                if (p.startsWith("max-age=")) {
                    try {
                        long sec = Long.parseLong(p.substring(8).trim().replace("\"", ""));
                        long age = 0;
                        String a = header(headers, "age");
                        if (a != null) {
                            try {
                                age = Long.parseLong(a.trim());
                            } catch (NumberFormatException ex) {
                                age = 0;
                            }
                        }
                        return now + Math.max(0, sec - age) * 1000;
                    } catch (NumberFormatException ex) {
                        break;
                    }
                }
            }
        }
        String exp = header(headers, "expires");
        if (exp != null) {
            try {
                return ZonedDateTime.parse(exp.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
            } catch (RuntimeException ex) {
                // ungültig („0", „-1"): gilt als abgelaufen
                return now;
            }
        }
        return now + DEFAULT_LIFETIME;
    }

    /** Die Köpfe, die über den Ablauf entscheiden, als eine Zeile (für Auskunft und Prüfungen). */
    public static String describeHeaders(Map<String, List<String>> headers) {
        StringBuilder sb = new StringBuilder();
        for (String name : new String[] {"Cache-Control", "Age", "Expires"}) {
            String v = header(headers, name);
            if (v != null) {
                sb.append(sb.length() == 0 ? "" : ", ").append(name).append(": ").append(v);
            }
        }
        return sb.toString();
    }

    /** Erster Wert eines Antwortkopfs, ohne auf Groß- und Kleinschreibung zu achten. */
    public static String header(Map<String, List<String>> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }
}
