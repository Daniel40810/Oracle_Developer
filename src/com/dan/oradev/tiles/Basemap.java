package com.dan.oradev.tiles;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/**
 * Der Kachelhintergrund der Karte: Einstellungen (an/aus, Abdunkeln, Quelle),
 * die geladenen Kacheln im Speicher und die Fäden, die sie holen.
 *
 * <p>Geholt wird nur, was die Karte gerade braucht: der sichtbare Ausschnitt
 * und ein Rand von einer Kachel ({@link #want}). Was schon auf der Platte
 * liegt und noch gilt, kommt ohne Netz; Abgelaufenes zeigt die Karte sofort
 * und fragt im Hintergrund mit {@code If-None-Match}/{@code If-Modified-Since}
 * nach. Ohne Verbindung oder bei einer Absage des Servers wartet der
 * Hintergrund eine Weile, bevor er wieder fragt.</p>
 */
public final class Basemap {

    /** Meldung an Karte und Ebenenliste (auf dem EDT). */
    public interface Listener {
        void basemapChanged();
    }

    /** Gleichzeitige Abrufe beim Server. */
    public static final int WORKERS = 4;
    /** Kacheln im Speicher (eine OSM-Kachel braucht etwa 64 KB). */
    public static final int MEMORY = 384;
    /** Wie lange nach einem Fehler beim Verbinden (kein Netz, Server unbekannt) nur der Zwischenspeicher gilt. */
    static final long OFFLINE_PAUSE = 20_000;
    /** Wie lange nach einer Absage (403, 429 …) nicht gefragt wird, wenn der Server nichts anderes sagt. */
    static final long BLOCKED_PAUSE = 5 * 60_000;
    /** Wie lange eine einzelne Kachel nach einem Fehler nicht wieder gefragt wird. */
    static final long TILE_PAUSE = 10_000;

    private final TileCache cache;
    private final List<Listener> listeners = new ArrayList<Listener>();
    private volatile TileSource source = TileSource.osm();
    private volatile boolean enabled;
    private volatile int dim = 60;

    private final Object lock = new Object();
    private final LinkedList<TileKey> queue = new LinkedList<TileKey>();
    private final Set<TileKey> inflight = new HashSet<TileKey>();
    private final Set<TileKey> missing = new HashSet<TileKey>();
    private final Map<TileKey, Long> failed = new HashMap<TileKey, Long>();
    private final Map<TileKey, BufferedImage> memory = new LinkedHashMap<TileKey, BufferedImage>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<TileKey, BufferedImage> eldest) {
            return size() > MEMORY;
        }
    };
    private final List<Thread> threads = new ArrayList<Thread>();
    private HttpClient client;
    private volatile boolean shutdown;
    private volatile long offlineUntil;
    private volatile long blockedUntil;
    private volatile long offlinePause = OFFLINE_PAUSE;
    private volatile long blockedPause = BLOCKED_PAUSE;
    private volatile long tilePause = TILE_PAUSE;
    /** Weckt die Karte, wenn eine Pause endet: Dann fragt sie nach dem, was noch fehlt. */
    private java.util.concurrent.ScheduledExecutorService wake;
    private volatile String problem = "";
    private boolean postPending;

    // für die Zeile in der Ebenenliste: was die Karte zuletzt brauchte
    private volatile int lastZoom = -1;
    private volatile int lastWanted;
    private volatile int lastShown;
    private volatile List<TileKey> lastKeys = new ArrayList<TileKey>();

    // Zähler (Prüfungen, Statuszeile)
    private volatile int requests;
    private volatile int notModified;
    private volatile int diskHits;
    private volatile int loaded;
    private volatile int lastStatus;
    private volatile String lastCacheControl;
    private volatile String lastVersion = "";
    private volatile String lastRequestHeaders = "";
    private volatile int errors;
    private volatile String lastError = "";

    public Basemap() {
        this(new TileCache(TileCache.defaultRoot(), TileCache.DEFAULT_LIMIT));
    }

    public Basemap(TileCache cache) {
        this.cache = cache;
    }

    public TileCache getCache() {
        return cache;
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void fire() {
        if (SwingUtilities.isEventDispatchThread()) {
            for (Listener l : new ArrayList<Listener>(listeners)) {
                l.basemapChanged();
            }
            return;
        }
        synchronized (lock) {
            if (postPending) {
                return;
            }
            postPending = true;
        }
        SwingUtilities.invokeLater(() -> {
            synchronized (lock) {
                postPending = false;
            }
            for (Listener l : new ArrayList<Listener>(listeners)) {
                l.basemapChanged();
            }
        });
    }

    // ------------------------------------------------------------------ Einstellungen

    public boolean isEnabled() {
        return enabled;
    }

    /** Schaltet den Hintergrund ein oder aus; aus heißt: kein Abruf mehr, Wartendes fällt weg. */
    public void setEnabled(boolean on) {
        if (enabled != on) {
            enabled = on;
            if (!on) {
                synchronized (lock) {
                    queue.clear();
                }
                lastWanted = 0;
                lastShown = 0;
            }
            fire();
        }
    }

    /** Abdunkeln in Prozent: 0 zeigt die Kacheln, wie sie sind, 100 fast schwarz. */
    public int getDim() {
        return dim;
    }

    public void setDim(int percent) {
        int p = Math.max(0, Math.min(100, percent));
        if (p != dim) {
            dim = p;
            fire();
        }
    }

    public TileSource getSource() {
        return source;
    }

    /** Eine andere Quelle: Speicher, Fehler und Warteschlange beginnen neu. */
    public void setSource(TileSource next) {
        TileSource s = next == null ? TileSource.osm() : next;
        if (s.equals(source)) {
            return;
        }
        synchronized (lock) {
            source = s;
            queue.clear();
            memory.clear();
            missing.clear();
            failed.clear();
        }
        offlineUntil = 0;
        blockedUntil = 0;
        problem = "";
        fire();
    }

    // ------------------------------------------------------------------ Kacheln

    /** Eine geladene Kachel oder {@code null}. */
    public BufferedImage image(TileKey key) {
        synchronized (lock) {
            return memory.get(key);
        }
    }

    /** {@code true}, wenn der Server sagt, dass es die Kachel nicht gibt. */
    public boolean isMissing(TileKey key) {
        synchronized (lock) {
            return missing.contains(key);
        }
    }

    /**
     * Was die Karte gerade braucht, das Wichtigste zuerst. Ersetzt die
     * Warteschlange: Kacheln eines verlassenen Ausschnitts werden nicht mehr geholt.
     *
     * @param zoom  Stufe der Kacheln (für die Ebenenliste)
     * @param shown wie viele davon zu sehen sind (der Rest ist Rand)
     */
    public void want(List<TileKey> keys, int zoom, int shown) {
        lastZoom = zoom;
        lastWanted = keys.size();
        lastShown = shown;
        lastKeys = new ArrayList<TileKey>(keys);
        if (!enabled || shutdown) {
            return;
        }
        boolean any = false;
        synchronized (lock) {
            queue.clear();
            for (TileKey k : keys) {
                if (k.isValid() && !memory.containsKey(k) && !missing.contains(k) && !inflight.contains(k)) {
                    queue.add(k);
                    any = true;
                }
            }
            if (any) {
                startWorkers();
                lock.notifyAll();
            }
        }
    }

    private void startWorkers() {
        if (!threads.isEmpty()) {
            return;
        }
        for (int i = 0; i < WORKERS; i++) {
            Thread t = new Thread(this::work, "Kacheln-" + (i + 1));
            t.setDaemon(true);
            threads.add(t);
            t.start();
        }
    }

    private void work() {
        while (true) {
            TileKey key;
            TileSource src;
            synchronized (lock) {
                while (queue.isEmpty() && !shutdown) {
                    try {
                        lock.wait();
                    } catch (InterruptedException ex) {
                        return;
                    }
                }
                if (shutdown) {
                    return;
                }
                key = queue.removeFirst();
                inflight.add(key);
                src = source;
            }
            try {
                fetch(src, key);
            } catch (RuntimeException ex) {
                problem = "Kachel " + key + ": " + ex.getMessage();
                fire();
            } finally {
                synchronized (lock) {
                    inflight.remove(key);
                    lock.notifyAll();
                }
            }
        }
    }

    private synchronized HttpClient client() {
        if (client == null) {
            HttpClient.Builder b = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2)
                    .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10));
            ProxySelector proxy = ProxySelector.getDefault();
            if (proxy != null) {
                b.proxy(proxy);
            }
            client = b.build();
        }
        return client;
    }

    private static BufferedImage decode(byte[] bytes) {
        try {
            return bytes == null || bytes.length == 0 ? null : ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private void keep(TileSource src, TileKey key, BufferedImage img) {
        synchronized (lock) {
            if (src.equals(source)) {
                memory.put(key, img);
            }
        }
        fire();
    }

    /** Holt eine Kachel: aus dem Zwischenspeicher, wenn sie dort gilt, sonst vom Server. */
    private void fetch(TileSource src, TileKey key) {
        long now = System.currentTimeMillis();
        TileCache.Entry stored = cache.read(src, key);
        if (stored != null) {
            BufferedImage img = decode(stored.getBytes());
            if (img != null) {
                keep(src, key, img);
                if (stored.isFresh(now)) {
                    diskHits++;
                    return;
                }
            } else {
                stored = null;
            }
        }
        if (now < offlineUntil || now < blockedUntil) {
            return;
        }
        synchronized (lock) {
            Long until = failed.get(key);
            if (until != null && now < until.longValue()) {
                return;
            }
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(src.uri(key)).GET().timeout(Duration.ofSeconds(20))
                .header("User-Agent", TileSource.USER_AGENT).header("Accept", "image/png,image/*;q=0.8");
        StringBuilder sent = new StringBuilder("User-Agent: ").append(TileSource.USER_AGENT);
        if (stored != null && stored.getEtag() != null) {
            b.header("If-None-Match", stored.getEtag());
            sent.append("\nIf-None-Match: ").append(stored.getEtag());
        }
        if (stored != null && stored.getLastModified() != null) {
            b.header("If-Modified-Since", stored.getLastModified());
            sent.append("\nIf-Modified-Since: ").append(stored.getLastModified());
        }
        lastRequestHeaders = sent.toString();
        HttpRequest request = b.build();
        HttpResponse<byte[]> r = null;
        IOException error = null;
        // Ein Abbruch mitten im Abruf (HTTP/2-Strom zurückgesetzt, Verbindung vom Server geschlossen) ist kein
        // fehlendes Netz: Ein zweiter Versuch auf frischer Verbindung holt die Kachel meist. Erst wenn sich gar
        // keine Verbindung aufbauen lässt, gilt der Server als nicht erreichbar.
        for (int attempt = 0; attempt < 2 && r == null; attempt++) {
            requests++;
            try {
                r = client().send(request, HttpResponse.BodyHandlers.ofByteArray());
            } catch (IOException ex) {
                error = ex;
                errors++;
                lastError = key + ": " + describe(ex);
                if (isConnectFailure(ex)) {
                    break;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (r == null) {
            if (isConnectFailure(error)) {
                offlineUntil = System.currentTimeMillis() + offlinePause;
                problem = "keine Verbindung zu " + src.getHost() + (stored != null || hasAny() ? ", Kacheln aus dem Zwischenspeicher" : "");
                wakeAfter(offlinePause);
                fire();
            } else {
                fail(key, "Abruf von " + key + " abgebrochen (" + describe(error) + ")");
            }
            return;
        }
        int code = r.statusCode();
        lastStatus = code;
        lastVersion = r.version() == HttpClient.Version.HTTP_2 ? "HTTP/2" : "HTTP/1.1";
        Map<String, List<String>> headers = r.headers().map();
        lastCacheControl = TileCache.header(headers, "cache-control");
        long expires = TileCache.expiresFrom(headers, System.currentTimeMillis());
        String etag = TileCache.header(headers, "etag");
        String modified = TileCache.header(headers, "last-modified");
        try {
            if (code == 304 && stored != null) {
                cache.refresh(src, key, expires, etag, modified, TileCache.describeHeaders(headers));
                notModified++;
                problem = "";
                fire();
                return;
            }
            if (code == 200) {
                BufferedImage img = decode(r.body());
                if (img == null) {
                    fail(key, src.getHost() + " liefert für " + key + " kein Bild");
                    return;
                }
                cache.write(src, key, r.body(), expires, etag, modified, TileCache.describeHeaders(headers));
                loaded++;
                problem = "";
                keep(src, key, img);
                return;
            }
        } catch (IOException ex) {
            // ohne Zwischenspeicher geht es weiter, nur nicht über das Programmende hinaus
            problem = "Zwischenspeicher: " + ex.getMessage();
            if (code == 200) {
                BufferedImage img = decode(r.body());
                if (img != null) {
                    keep(src, key, img);
                }
            }
            fire();
            return;
        }
        if (code == 404) {
            synchronized (lock) {
                missing.add(key);
            }
            fire();
            return;
        }
        if (code == 403 || code == 418 || code == 429 || code == 503 && TileCache.header(headers, "retry-after") != null) {
            long pause = blockedPause;
            String after = TileCache.header(headers, "retry-after");
            if (after != null) {
                try {
                    pause = Math.max(1, Long.parseLong(after.trim())) * 1000;
                } catch (NumberFormatException ex) {
                    pause = blockedPause;
                }
            }
            blockedUntil = System.currentTimeMillis() + pause;
            synchronized (lock) {
                queue.clear();
            }
            problem = src.getHost() + " lehnt ab (HTTP " + code + ")" + (code == 429 ? ": zu viele Abrufe" : "");
            wakeAfter(pause);
            fire();
            return;
        }
        fail(key, src.getHost() + " antwortet mit HTTP " + code);
    }

    private void fail(TileKey key, String text) {
        synchronized (lock) {
            failed.put(key, Long.valueOf(System.currentTimeMillis() + tilePause));
        }
        problem = text;
        wakeAfter(tilePause);
        fire();
    }

    /** {@code true}, wenn sich keine Verbindung aufbauen ließ (kein Netz, Name unbekannt, Zeitüberschreitung beim Verbinden). */
    static boolean isConnectFailure(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof java.net.ConnectException || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.NoRouteToHostException || t instanceof java.net.http.HttpConnectTimeoutException
                    || t instanceof java.nio.channels.UnresolvedAddressException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static String describe(Throwable ex) {
        if (ex == null) {
            return "unbekannt";
        }
        String m = ex.getMessage();
        return ex.getClass().getSimpleName() + (m == null || m.isEmpty() ? "" : ": " + m);
    }

    /** Meldet sich nach einer Pause, damit die Karte fehlende Kacheln von selbst nachfragt. */
    private void wakeAfter(long millis) {
        synchronized (lock) {
            if (shutdown) {
                return;
            }
            if (wake == null) {
                wake = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "Kacheln-Wecker");
                    t.setDaemon(true);
                    return t;
                });
            }
            wake.schedule(this::fire, millis + 50, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    /** Kürzere Pausen (nur für Prüfungen): nach Verbindungsfehler, nach Absage, je Kachel. */
    public void setPausesForTest(long offline, long blocked, long tile) {
        offlinePause = offline;
        blockedPause = blocked;
        tilePause = tile;
    }

    private boolean hasAny() {
        synchronized (lock) {
            return !memory.isEmpty();
        }
    }

    /** Beendet die Fäden (Programmende). */
    public void shutdown() {
        shutdown = true;
        synchronized (lock) {
            queue.clear();
            lock.notifyAll();
            if (wake != null) {
                wake.shutdownNow();
            }
        }
    }

    /** Vergisst die geladenen Kacheln und leert den Zwischenspeicher der Quelle; liefert die frei gewordenen Byte. */
    public long clearCache() {
        TileSource s = source;
        synchronized (lock) {
            memory.clear();
            missing.clear();
            failed.clear();
        }
        long freed = cache.clear(s);
        fire();
        return freed;
    }

    /** Fragt nach einer Pause wegen Netzfehler oder Absage sofort wieder. */
    public void retry() {
        offlineUntil = 0;
        blockedUntil = 0;
        synchronized (lock) {
            failed.clear();
        }
        problem = "";
        fire();
    }

    // ------------------------------------------------------------------ Auskunft

    /** Was zuletzt schiefging; leer, wenn alles läuft. */
    public String getProblem() {
        return problem;
    }

    public boolean isOffline() {
        return System.currentTimeMillis() < offlineUntil;
    }

    public boolean isBlocked() {
        return System.currentTimeMillis() < blockedUntil;
    }

    /** Wartende und laufende Abrufe. */
    public int getPending() {
        synchronized (lock) {
            return queue.size() + inflight.size();
        }
    }

    /** {@code true}, wenn nichts mehr wartet oder läuft (für Prüfungen). */
    public boolean isIdle() {
        return getPending() == 0;
    }

    public int getMemoryCount() {
        synchronized (lock) {
            return memory.size();
        }
    }

    public int getRequestCount() { return requests; }
    /** Abrufe, die mit einem Netzfehler endeten (auch wenn der zweite Versuch gelang). */
    public int getErrorCount() { return errors; }
    /** Der letzte Netzfehler mit Kachel und Art; leer ohne. */
    public String getLastError() { return lastError; }
    public int getNotModifiedCount() { return notModified; }
    public int getDiskHits() { return diskHits; }
    public int getLoadedCount() { return loaded; }
    public int getLastStatus() { return lastStatus; }
    public String getLastCacheControl() { return lastCacheControl; }
    /** Protokoll der letzten Antwort („HTTP/2“ oder „HTTP/1.1“). */
    public String getLastVersion() { return lastVersion; }
    /** Die Köpfe des letzten Abrufs, die das Programm selbst setzt (für Prüfungen). */
    public String getLastRequestHeaders() { return lastRequestHeaders; }
    public int getLastZoom() { return lastZoom; }
    /** Was die Karte zuletzt brauchte: erst die sichtbaren Kacheln, dann der Rand (für Prüfungen). */
    public List<TileKey> getLastWanted() { return new ArrayList<TileKey>(lastKeys); }
    public int getLastShown() { return lastShown; }

    /**
     * Text rechts in der Ebenenliste.
     *
     * @param supported   ob die Karte Kacheln zeigen kann
     * @param spaceText   das Koordinatensystem der Karte in Worten
     */
    public String stateText(boolean supported, String spaceText) {
        if (!enabled) {
            return "aus · das Kästchen lädt Kacheln von " + source.getHost();
        }
        if (!supported) {
            return "nicht dargestellt: Karte ist " + spaceText + "; Kacheln nur unter Länge/Breite und SRID 3857";
        }
        if (isBlocked() || isOffline()) {
            return problem;
        }
        StringBuilder sb = new StringBuilder();
        if (lastZoom >= 0) {
            sb.append("Stufe ").append(lastZoom);
        }
        int pending = getPending();
        if (pending > 0) {
            sb.append(sb.length() == 0 ? "" : " · ").append(pending).append(pending == 1 ? " Kachel lädt" : " Kacheln laden");
        }
        if (!problem.isEmpty()) {
            sb.append(sb.length() == 0 ? "" : " · ").append(problem);
        }
        sb.append(sb.length() == 0 ? "" : " · ").append(dim == 0 ? "Originalfarben" : "abgedunkelt " + dim + " %");
        return sb.toString();
    }
}
