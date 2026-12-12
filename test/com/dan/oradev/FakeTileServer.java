package com.dan.oradev;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

/**
 * Ein Kachelserver für Tests auf 127.0.0.1: liefert für {@code /z/x/y.png}
 * ein 256er-PNG (Farbe nach Stufe, Schachbrett, Beschriftung), mit
 * {@code Cache-Control}, {@code ETag} und {@code Last-Modified}, beantwortet
 * bedingte Abrufe mit 304 und merkt sich jeden Abruf samt seinen Köpfen. Er
 * kann langsam antworten, ablehnen (403, 429) oder ganz schweigen.
 */
public final class FakeTileServer {

    /** Ein Abruf, wie er ankam. */
    public static final class Request {
        public final String path;
        public final String userAgent;
        public final String ifNoneMatch;
        public final String ifModifiedSince;
        public final String cacheControl;
        public final String pragma;
        public final String accept;
        public final int status;

        Request(String path, String userAgent, String ifNoneMatch, String ifModifiedSince, String cacheControl, String pragma,
                String accept, int status) {
            this.path = path;
            this.userAgent = userAgent;
            this.ifNoneMatch = ifNoneMatch;
            this.ifModifiedSince = ifModifiedSince;
            this.cacheControl = cacheControl;
            this.pragma = pragma;
            this.accept = accept;
            this.status = status;
        }
    }

    public static final String LAST_MODIFIED = "Sat, 12 Dec 2026 08:00:00 GMT";

    private final HttpServer server;
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<Request>());
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger maxRunning = new AtomicInteger();
    /** Sekunden für {@code Cache-Control: max-age}; negativ: kein Cache-Control. */
    public volatile int maxAge = 86400;
    /** Verzögerung jeder Antwort in Millisekunden. */
    public volatile int delay;
    /** Statt einer Kachel diese Antwort (0: normal). */
    public volatile int status;
    /** {@code Retry-After} bei 429/503, in Sekunden; negativ: keiner. */
    public volatile int retryAfter = -1;
    /** Ab dieser Stufe gibt es keine Kacheln (404). */
    public volatile int maxZoom = 17;
    /** Version der Kacheln: Ändert sie sich, passt das ETag nicht mehr. */
    public volatile int version = 1;
    /** So viele der nächsten Abrufe brechen mitten in der Antwort ab (die Verbindung geht zu). */
    public final AtomicInteger drop = new AtomicInteger();

    public FakeTileServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(16, r -> {
            Thread t = new Thread(r, "Kachelserver");
            t.setDaemon(true);
            return t;
        }));
        server.start();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    /** Die Adresse für {@link com.dan.oradev.tiles.TileSource#of}. */
    public String template() {
        return "http://127.0.0.1:" + getPort() + "/{z}/{x}/{y}.png";
    }

    public void stop() {
        server.stop(0);
    }

    public List<Request> getRequests() {
        synchronized (requests) {
            return new ArrayList<Request>(requests);
        }
    }

    public int count() {
        return requests.size();
    }

    public void reset() {
        requests.clear();
        maxRunning.set(0);
    }

    /** Wie viele Abrufe höchstens gleichzeitig liefen. */
    public int getMaxConcurrent() {
        return maxRunning.get();
    }

    private static String etag(int z, int x, int y, int version) {
        return "\"t" + z + "-" + x + "-" + y + "-v" + version + "\"";
    }

    private void handle(HttpExchange ex) throws IOException {
        int now = running.incrementAndGet();
        maxRunning.accumulateAndGet(now, Math::max);
        try {
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            String path = ex.getRequestURI().getPath();
            if (drop.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                // angekündigt sind 1000 Byte, es kommen zehn: beim Abrufer ein Fehler mitten in der Antwort
                requests.add(new Request(path, ex.getRequestHeaders().getFirst("User-Agent"), null, null, null, null,
                        ex.getRequestHeaders().getFirst("Accept"), -1));
                ex.sendResponseHeaders(200, 1000);
                OutputStream out = ex.getResponseBody();
                out.write(new byte[10]);
                out.flush();
                return;
            }
            String[] p = path.replace(".png", "").split("/");
            int code;
            byte[] body = new byte[0];
            if (status != 0) {
                code = status;
                if (retryAfter >= 0) {
                    ex.getResponseHeaders().add("Retry-After", String.valueOf(retryAfter));
                }
            } else if (p.length != 4) {
                code = 400;
            } else {
                int z = Integer.parseInt(p[1]);
                int x = Integer.parseInt(p[2]);
                int y = Integer.parseInt(p[3]);
                String tag = etag(z, x, y, version);
                if (z > maxZoom) {
                    code = 404;
                } else if (tag.equals(ex.getRequestHeaders().getFirst("If-None-Match"))) {
                    code = 304;
                    header(ex, tag);
                } else {
                    code = 200;
                    body = png(z, x, y);
                    ex.getResponseHeaders().add("Content-Type", "image/png");
                    header(ex, tag);
                }
            }
            requests.add(new Request(path, ex.getRequestHeaders().getFirst("User-Agent"), ex.getRequestHeaders().getFirst("If-None-Match"),
                    ex.getRequestHeaders().getFirst("If-Modified-Since"), ex.getRequestHeaders().getFirst("Cache-Control"),
                    ex.getRequestHeaders().getFirst("Pragma"), ex.getRequestHeaders().getFirst("Accept"), code));
            ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(body);
                }
            }
        } finally {
            running.decrementAndGet();
            ex.close();
        }
    }

    private void header(HttpExchange ex, String tag) {
        ex.getResponseHeaders().add("ETag", tag);
        ex.getResponseHeaders().add("Last-Modified", LAST_MODIFIED);
        if (maxAge >= 0) {
            ex.getResponseHeaders().add("Cache-Control", "max-age=" + maxAge);
        }
    }

    /** Farbe der Kacheln einer Stufe (Tests prüfen Bildpunkte darauf). */
    public static Color colorOf(int z) {
        float hue = (z * 0.137f) % 1f;
        return Color.getHSBColor(hue, 0.55f, 0.95f);
    }

    static byte[] png(int z, int x, int y) throws IOException {
        BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        Color c = colorOf(z);
        g.setColor(c);
        g.fillRect(0, 0, 256, 256);
        g.setColor(c.darker());
        for (int i = 0; i < 256; i += 64) {
            for (int j = 0; j < 256; j += 64) {
                if (((i + j) / 64) % 2 == 0) {
                    g.fillRect(i, j, 32, 32);
                }
            }
        }
        g.setColor(Color.DARK_GRAY);
        g.drawRect(0, 0, 255, 255);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.drawString(z + "/" + x + "/" + y, 70, 140);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
