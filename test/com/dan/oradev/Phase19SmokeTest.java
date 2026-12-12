package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.MapView;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.tiles.Basemap;
import com.dan.oradev.tiles.TileCache;
import com.dan.oradev.tiles.TileKey;
import com.dan.oradev.tiles.TileMath;
import com.dan.oradev.tiles.TileSource;
import com.dan.oradev.tiles.TileSourceDialog;
import com.dan.steuerhaus.thema.Thema;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 19: Kachelhintergrund der Karte. Kachelrechnung
 * (Länge/Breite in Mercator und SRID 3857), Quelle und User-Agent,
 * Zwischenspeicher (Cache-Control, Expires, ETag, sieben Tage, Aufräumen),
 * Abruf nur für den Ausschnitt mit Rand, bedingte Abrufe, Absage und kein Netz;
 * Zeichnen mit Ersatz aus gröberer Stufe und Abdunkeln, Namensnennung,
 * Ebenenliste mit Regler, Dialog der Adresse, Hauptfenster mit Merken. Der
 * Kachelserver ist ein Stellvertreter auf 127.0.0.1; gegen tile.openstreetmap.org
 * prüft {@link Phase19Check}.
 */
public final class Phase19SmokeTest {

    private static int passed;
    private static int failed;

    private Phase19SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
    }

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test19").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testMath();
        testSource();
        testCache(home);
        testLoader(home);
        testCanvas(home);
        testLayerList(home);
        testDialog();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Hilfen

    static double merc(double lat) {
        return Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)));
    }

    static double[] webMercator(double lon, double lat) {
        return new double[] {lon * TileMath.HALF_WORLD / 180, 6378137.0 * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2))};
    }

    /** Ein Ergebnis mit Punkten in einem SRID. */
    static ResultCursor points(int srid, double[][] pts) {
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (int i = 0; i < pts.length; i++) {
            Geometry g = new Geometry(2001, srid, Collections.singletonList(new Geometry.Part(Geometry.Part.Type.POINT,
                    new double[] {pts[i][0], pts[i][1]}, false)));
            rows.add(new Cell[] {new Cell(String.valueOf(i + 1), Cell.Kind.NUMBER), new Cell(g)});
        }
        return ResultCursor.memory("test19", Arrays.asList(new ResultCursor.Column("ID", "NUMBER", Types.NUMERIC),
                new ResultCursor.Column("GEOM", "MDSYS.SDO_GEOMETRY", Types.STRUCT)), rows);
    }

    /** Orte an der Lübecker Bucht in Länge/Breite. */
    static final double[][] BUCHT = {{10.8130, 53.9930}, {10.7620, 53.9990}, {10.7980, 54.0440}, {10.8780, 53.9740},
        {10.7150, 53.9580}, {10.8600, 54.0220}};

    private static BufferedImage paint(java.awt.Component c, int w, int h) {
        c.setSize(w, h);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static double brightness(BufferedImage img) {
        long sum = 0;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y += 3) {
            for (int x = 0; x < img.getWidth(); x += 3) {
                int p = img.getRGB(x, y);
                sum += ((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255);
                n++;
            }
        }
        return sum / (3.0 * n);
    }

    /** Anteil der Bildpunkte, die die Farbe der Kacheln einer Stufe tragen (hell oder dunkel im Schachbrett). */
    private static double share(BufferedImage img, int z) {
        Color c = FakeTileServer.colorOf(z);
        Color d = c.darker();
        int hit = 0;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y += 3) {
            for (int x = 0; x < img.getWidth(); x += 3) {
                Color p = new Color(img.getRGB(x, y));
                n++;
                if (near(p, c) || near(p, d)) {
                    hit++;
                }
            }
        }
        return hit / (double) n;
    }

    private static boolean near(Color a, Color b) {
        return Math.abs(a.getRed() - b.getRed()) + Math.abs(a.getGreen() - b.getGreen()) + Math.abs(a.getBlue() - b.getBlue()) < 40;
    }

    private static Basemap basemap(File dir, FakeTileServer srv) {
        Basemap b = new Basemap(new TileCache(dir, 64L * 1024 * 1024));
        b.setSource(TileSource.of(srv.template()));
        return b;
    }

    private static Set<String> paths(List<FakeTileServer.Request> rs) {
        Set<String> out = new HashSet<String>();
        for (FakeTileServer.Request r : rs) {
            out.add(r.path);
        }
        return out;
    }

    // ------------------------------------------------------------------ Kachelrechnung

    private static void testMath() {
        System.out.println("Kachelrechnung");
        TileKey berlin = TileMath.tileOf(13.4050, 52.5200, 10);
        TileKey niendorf = TileMath.tileOf(10.8130, 53.9930, 14);
        check("Berlin liegt in Stufe 10 in 550/335, die Welt in Stufe 0 in einer Kachel: " + berlin,
                berlin.equals(new TileKey(10, 550, 335)) && TileMath.tileOf(-170, -80, 0).equals(new TileKey(0, 0, 0))
                && TileMath.tileOf(179.99, 85, 1).equals(new TileKey(1, 1, 0)));
        boolean same = true;
        for (int z = 0; z <= 19; z++) {
            for (double[] p : BUCHT) {
                TileKey k = TileMath.tileOf(p[0], p[1], z);
                double[] m = webMercator(p[0], p[1]);
                same &= TileMath.tileOf(TileMath.Space.GEO, p[0], merc(p[1]), z).equals(k)
                        && TileMath.tileOf(TileMath.Space.WEB_MERCATOR, m[0], m[1], z).equals(k);
            }
        }
        check("Länge/Breite in Mercator wie die Karte sie zeichnet und SRID 3857 treffen in allen Stufen 0–19 dieselbe Kachel wie die"
                + " Formel der Kachelserver (Niendorf in Stufe 14: " + niendorf + ")", same);
        double edge = TileMath.top(TileMath.Space.GEO, 14, niendorf.getY());
        double left = TileMath.left(TileMath.Space.GEO, 14, niendorf.getX());
        check("Ränder einer Kachel: Der Punkt liegt zwischen linkem und rechtem, oberem und unterem Rand", left <= 10.8130
                && TileMath.left(TileMath.Space.GEO, 14, niendorf.getX() + 1) > 10.8130 && edge >= merc(53.9930)
                && TileMath.top(TileMath.Space.GEO, 14, niendorf.getY() + 1) < merc(53.9930));
        double one = TileMath.pixelsPerUnit(TileMath.Space.GEO, 12);
        check("Stufe zum Maßstab: genau eine Kachel je 256 Bildpunkte gibt 12; Kacheln von 71 % bis 141 % bleiben 12, darüber 13,"
                + " darunter 11; Grenzen 0 und 19",
                TileMath.zoomFor(TileMath.Space.GEO, one, 19) == 12 && TileMath.zoomFor(TileMath.Space.GEO, one * 1.4, 19) == 12
                && TileMath.zoomFor(TileMath.Space.GEO, one * 1.45, 19) == 13 && TileMath.zoomFor(TileMath.Space.GEO, one * 0.72, 19) == 12
                && TileMath.zoomFor(TileMath.Space.GEO, one * 0.70, 19) == 11 && TileMath.zoomFor(TileMath.Space.GEO, one * 1e9, 19) == 19
                && TileMath.zoomFor(TileMath.Space.GEO, 1e-9, 19) == 0
                && TileMath.zoomFor(TileMath.Space.WEB_MERCATOR, TileMath.pixelsPerUnit(TileMath.Space.WEB_MERCATOR, 7), 19) == 7);
        double[] m = webMercator(10.8130, 53.9930);
        double[] back = TileMath.toLonLat(TileMath.Space.WEB_MERCATOR, m[0], m[1]);
        double[] back2 = TileMath.toLonLat(TileMath.Space.GEO, 10.8130, merc(53.9930));
        check("Zurück nach Länge/Breite: " + back[0] + ", " + back[1], Math.abs(back[0] - 10.8130) < 1e-9 && Math.abs(back[1] - 53.9930) < 1e-9
                && Math.abs(back2[1] - 53.9930) < 1e-9);
        check("Web-Mercator unter 3857, 3785, 900913, 102100 und 102113; 25832 und 8307 nicht", TileMath.isWebMercator(3857)
                && TileMath.isWebMercator(3785) && TileMath.isWebMercator(900913) && TileMath.isWebMercator(102100)
                && TileMath.isWebMercator(102113) && !TileMath.isWebMercator(25832) && !TileMath.isWebMercator(8307));
        TileKey k = new TileKey(14, 8687, 5266);
        check("Eine Kachel kennt ihre gröberen und ob es sie gibt", k.ancestor(2).equals(new TileKey(12, 2171, 1316))
                && k.isValid() && !new TileKey(2, 4, 0).isValid() && !new TileKey(1, -1, 0).isValid() && k.toString().equals("14/8687/5266"));
    }

    // ------------------------------------------------------------------ Quelle

    private static void testSource() {
        System.out.println("Quelle der Kacheln");
        TileSource osm = TileSource.osm();
        check("Standard ist genau " + TileSource.OSM + ", Namensnennung „© OpenStreetMap contributors“, Stufen bis 19",
                osm.getTemplate().equals("https://tile.openstreetmap.org/{z}/{x}/{y}.png") && osm.isOsm()
                && osm.getAttribution().equals("© OpenStreetMap contributors") && osm.getMaxZoom() == 19
                && osm.uri(new TileKey(14, 8687, 5266)).toString().equals("https://tile.openstreetmap.org/14/8687/5266.png")
                && osm.getHost().equals("tile.openstreetmap.org") && osm.getName().equals("Hintergrund: OpenStreetMap")
                && TileSource.of("").isOsm() && TileSource.of(null).isOsm() && TileSource.of(TileSource.OSM).isOsm());
        check("Der User-Agent nennt das Programm und wo es zu finden ist: " + TileSource.USER_AGENT,
                TileSource.USER_AGENT.startsWith("Oracle_Developer/") && TileSource.USER_AGENT.contains("github.com/Daniel40810/Oracle_Developer")
                && !TileSource.USER_AGENT.toLowerCase().contains("java"));
        check("Abgelehnt: ohne http(s), ohne Platzhalter, OSM über http oder a./b./c.-Server",
                TileSource.problem("ftp://x.org/{z}/{x}/{y}.png").contains("https://")
                && TileSource.problem("https://x.org/{z}/{x}.png").contains("{y}")
                && TileSource.problem("http://tile.openstreetmap.org/{z}/{x}/{y}.png").contains("Nutzungsregeln")
                && TileSource.problem("https://a.tile.openstreetmap.org/{z}/{x}/{y}.png").contains("Nutzungsregeln")
                && TileSource.problem("https://tiles.example.org/{z}/{x}/{y}.png").isEmpty() && TileSource.problem("").isEmpty());
        boolean threw = false;
        try {
            TileSource.of("https://x.org/tiles.png");
        } catch (IllegalArgumentException ex) {
            threw = ex.getMessage().contains("{z}");
        }
        TileSource a = TileSource.of("https://tiles.example.org/{z}/{x}/{y}.png");
        TileSource b = TileSource.of("https://tiles.example.org/dark/{z}/{x}/{y}.png");
        check("Eine eigene Adresse: eigener Ordner im Zwischenspeicher, eigener Name, die OSM-Namensnennung bleibt: " + a.getCacheId(),
                threw && !a.isOsm() && a.getCacheId().startsWith("tiles.example.org-") && !a.getCacheId().equals(b.getCacheId())
                && a.getCacheId().equals(TileSource.of("https://tiles.example.org/{z}/{x}/{y}.png").getCacheId())
                && a.getName().equals("Hintergrund: tiles.example.org")
                && a.getAttribution().equals("© OpenStreetMap contributors · Kacheln: tiles.example.org") && osm.getCacheId().equals("osm"));
    }

    // ------------------------------------------------------------------ Zwischenspeicher

    private static Map<String, List<String>> headers(String... kv) {
        Map<String, List<String>> m = new HashMap<String, List<String>>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], Collections.singletonList(kv[i + 1]));
        }
        return m;
    }

    private static void testCache(File home) throws Exception {
        System.out.println("Zwischenspeicher");
        long now = 1_800_000_000_000L;
        check("Ablauf aus den Antwortköpfen: max-age (abzüglich Age), sonst Expires, sonst sieben Tage; no-cache heißt nachfragen",
                TileCache.expiresFrom(headers("Cache-Control", "max-age=3600"), now) == now + 3_600_000
                && TileCache.expiresFrom(headers("cache-control", "public, max-age=3600", "Age", "600"), now) == now + 3_000_000
                && TileCache.expiresFrom(headers("Expires", "Sat, 19 Dec 2026 08:00:00 GMT"), now) == 1797667200000L
                && TileCache.expiresFrom(headers(), now) == now + 7L * 24 * 3600 * 1000
                && TileCache.expiresFrom(headers("Cache-Control", "no-cache"), now) == now
                && TileCache.expiresFrom(headers("Expires", "0"), now) == now
                && TileCache.expiresFrom(headers("Cache-Control", "max-age=60", "Expires", "Sat, 19 Dec 2026 08:00:00 GMT"), now) == now + 60_000);
        File dir = new File(home, "cache-test");
        TileCache cache = new TileCache(dir, 40_000);
        TileSource s = TileSource.of("https://tiles.example.org/{z}/{x}/{y}.png");
        byte[] png = FakeTileServer.png(5, 1, 2);
        cache.write(s, new TileKey(5, 1, 2), png, now + 1000, "\"e1\"", FakeTileServer.LAST_MODIFIED);
        TileCache.Entry e = cache.read(s, new TileKey(5, 1, 2));
        check("Ablegen und Lesen: Bild, Ablauf, ETag und Last-Modified kommen zurück; im Ordner z/x/y.png", e != null
                && Arrays.equals(e.getBytes(), png) && e.getExpires() == now + 1000 && e.getEtag().equals("\"e1\"")
                && e.getLastModified().equals(FakeTileServer.LAST_MODIFIED) && e.isFresh(now) && !e.isFresh(now + 1000)
                && new File(dir, s.getCacheId() + File.separator + "5" + File.separator + "1" + File.separator + "2.png").isFile()
                && cache.read(s, new TileKey(5, 1, 3)) == null && cache.read(TileSource.osm(), new TileKey(5, 1, 2)) == null);
        cache.refresh(s, new TileKey(5, 1, 2), now + 99_000, null, null);
        TileCache.Entry r = cache.read(s, new TileKey(5, 1, 2));
        check("Nach 304: neuer Ablauf, ETag und Last-Modified bleiben", r.getExpires() == now + 99_000 && r.getEtag().equals("\"e1\"")
                && r.getLastModified().equals(FakeTileServer.LAST_MODIFIED));
        byte[] small = new byte[2000];
        File bigDir = new File(home, "cache-lru");
        TileCache big = new TileCache(bigDir, 1L << 30);
        long real = System.currentTimeMillis();
        for (int i = 0; i < 30; i++) {
            big.write(s, new TileKey(9, i, 0), small, now, null, null);
            new File(bigDir, s.getCacheId() + File.separator + "9" + File.separator + i + File.separator + "0.png")
                    .setLastModified(real - 1_000_000 + i * 1000L);
        }
        big.read(s, new TileKey(9, 2, 0));
        big.trim(32_000);
        check("Aufräumen: Es bleiben höchstens 32 000 Byte, und zwar die zuletzt gebrauchten: " + big.size() + " Byte",
                big.size() <= 32_000 && big.size() >= 30_000 && big.read(s, new TileKey(9, 2, 0)) != null
                && big.read(s, new TileKey(9, 29, 0)) != null && big.read(s, new TileKey(9, 3, 0)) == null);
        for (int i = 0; i < 10; i++) {
            cache.write(s, new TileKey(10, i, 0), small, now, null, null);
        }
        check("Über der Grenze (40 000 Byte) räumt er beim Ablegen selbst auf: " + cache.size() + " Byte", cache.size() <= 40_000
                && cache.read(s, new TileKey(10, 9, 0)) != null);
        cache.write(TileSource.osm(), new TileKey(1, 0, 0), small, now, null, null);
        long freed = cache.clear(s);
        check("Leeren trifft nur die eine Quelle: " + freed + " Byte frei", freed > 0 && cache.read(s, new TileKey(10, 9, 0)) == null
                && cache.read(TileSource.osm(), new TileKey(1, 0, 0)) != null);
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        check("Ort im Testlauf: im Datenordner (sonst unter %LOCALAPPDATA%\\OracleDeveloper\\Kacheln)",
                TileCache.defaultRoot().equals(new File(home, "kacheln")));
    }

    // ------------------------------------------------------------------ Abruf

    private static List<TileKey> block(int z, int x0, int y0, int w, int h) {
        List<TileKey> out = new ArrayList<TileKey>();
        for (int y = y0; y < y0 + h; y++) {
            for (int x = x0; x < x0 + w; x++) {
                out.add(new TileKey(z, x, y));
            }
        }
        return out;
    }

    private static void testLoader(File home) throws Exception {
        System.out.println("Abruf");
        final FakeTileServer srv = new FakeTileServer();
        File dir = new File(home, "loader");
        final Basemap b = basemap(dir, srv);
        final List<TileKey> nine = block(12, 2170, 1315, 3, 3);
        b.want(nine, 12, 9);
        Thread.sleep(200);
        check("Ausgeschaltet holt der Hintergrund nichts", srv.count() == 0 && b.getPending() == 0 && !b.isEnabled());
        b.setEnabled(true);
        srv.delay = 60;
        b.want(nine, 12, 9);
        waitFor(() -> b.isIdle() && b.getMemoryCount() == 9, 8000);
        boolean ua = true;
        boolean noCache = true;
        for (FakeTileServer.Request q : srv.getRequests()) {
            ua &= TileSource.USER_AGENT.equals(q.userAgent);
            noCache &= q.cacheControl == null && q.pragma == null && q.ifNoneMatch == null && q.accept != null && q.accept.startsWith("image/png");
        }
        check("Neun Kacheln: neun Abrufe, höchstens vier zugleich, alle mit dem User-Agent des Programms: " + srv.count() + ", "
                + srv.getMaxConcurrent() + " zugleich", srv.count() == 9 && srv.getMaxConcurrent() <= Basemap.WORKERS
                && srv.getMaxConcurrent() >= 2 && ua && b.getLoadedCount() == 9 && b.image(nine.get(4)) != null
                && b.image(nine.get(4)).getWidth() == 256);
        check("  … ohne no-cache, Pragma oder bedingte Köpfe beim ersten Mal; im Zwischenspeicher liegen neun Kacheln", noCache
                && b.getCache().size() > 0 && b.getCache().read(b.getSource(), nine.get(0)) != null);
        b.want(nine, 12, 9);
        Thread.sleep(150);
        check("Dieselben Kacheln noch einmal: kein Abruf", srv.count() == 9);

        srv.reset();
        final Basemap fresh = basemap(dir, srv);
        fresh.setEnabled(true);
        fresh.want(nine, 12, 9);
        waitFor(() -> fresh.isIdle() && fresh.getMemoryCount() == 9, 8000);
        check("Ein neuer Start mit demselben Zwischenspeicher: alle neun von der Platte, kein Abruf", srv.count() == 0
                && fresh.getDiskHits() == 9);

        // abgelaufen: sofort zeigen, im Hintergrund nachfragen
        srv.maxAge = 0;
        final List<TileKey> six = block(13, 4340, 2630, 3, 2);
        b.want(six, 13, 6);
        waitFor(() -> b.isIdle() && b.getMemoryCount() == 15, 8000);
        srv.reset();
        srv.maxAge = 3600;
        final Basemap later = basemap(dir, srv);
        later.setEnabled(true);
        later.want(six, 13, 6);
        waitFor(() -> later.isIdle() && later.getNotModifiedCount() == 6, 8000);
        boolean conditional = srv.count() == 6;
        for (FakeTileServer.Request q : srv.getRequests()) {
            conditional &= q.ifNoneMatch != null && q.ifNoneMatch.startsWith("\"t13-") && FakeTileServer.LAST_MODIFIED.equals(q.ifModifiedSince)
                    && q.status == 304;
        }
        TileCache.Entry renewed = later.getCache().read(later.getSource(), six.get(0));
        check("Abgelaufene Kacheln (max-age=0) zeigt die Karte sofort und fragt mit If-None-Match und If-Modified-Since nach: sechs Mal 304",
                conditional && later.getMemoryCount() == 6 && later.getLoadedCount() == 0 && renewed.isFresh(System.currentTimeMillis())
                && renewed.getExpires() > System.currentTimeMillis() + 3_000_000 && renewed.getHeaders().equals("Cache-Control: max-age=3600"));
        srv.reset();
        srv.version = 2;
        TileCache.Entry old = later.getCache().read(later.getSource(), six.get(1));
        long t = System.currentTimeMillis();
        later.getCache().refresh(later.getSource(), six.get(1), t - 1, null, null);
        final Basemap third = basemap(dir, srv);
        third.setEnabled(true);
        third.want(Collections.singletonList(six.get(1)), 13, 1);
        waitFor(() -> third.isIdle() && third.getLoadedCount() == 1, 8000);
        check("Hat sich die Kachel geändert (anderes ETag), kommt sie neu: 200, neu abgelegt", srv.count() == 1
                && srv.getRequests().get(0).status == 200 && old.getEtag().contains("-v1")
                && third.getCache().read(third.getSource(), six.get(1)).getEtag().contains("-v2"));

        srv.reset();
        final List<TileKey> deep = block(18, 139000, 84200, 2, 1);
        b.want(deep, 18, 2);
        waitFor(() -> b.isIdle(), 8000);
        check("Kacheln, die es nicht gibt (404), werden nicht wieder gefragt", b.isMissing(deep.get(0)) && b.isMissing(deep.get(1))
                && srv.count() == 2 && waitAndWant(b, deep) && srv.count() == 2);

        // Ein verlassener Ausschnitt wird nicht weiter geholt
        srv.reset();
        srv.delay = 150;
        List<TileKey> far = block(15, 17000, 10500, 6, 5);
        final List<TileKey> near = block(15, 17400, 10530, 2, 2);
        b.want(far, 15, 30);
        Thread.sleep(40);
        b.want(near, 15, 4);
        waitFor(() -> b.isIdle(), 8000);
        int farLoaded = 0;
        for (TileKey k : far) {
            farLoaded += b.image(k) != null ? 1 : 0;
        }
        check("Wechselt der Ausschnitt, fällt der alte aus der Warteschlange: von 30 Kacheln kamen nur die schon laufenden, "
                + farLoaded + ", die vier neuen alle", farLoaded <= Basemap.WORKERS && srv.count() <= Basemap.WORKERS + 4
                && b.image(near.get(0)) != null && b.image(near.get(3)) != null);
        srv.delay = 0;

        // Absagen
        srv.reset();
        srv.status = 403;
        b.want(block(16, 34000, 21000, 3, 1), 16, 3);
        waitFor(() -> b.isIdle() && b.isBlocked(), 8000);
        int asked = srv.count();
        b.want(block(16, 34100, 21000, 3, 1), 16, 3);
        Thread.sleep(150);
        check("Lehnt der Server ab (403), hört der Hintergrund auf zu fragen und sagt es: " + b.getProblem(), b.isBlocked()
                && b.getProblem().equals("127.0.0.1 lehnt ab (HTTP 403)") && asked <= Basemap.WORKERS && srv.count() == asked
                && b.stateText(true, "Länge/Breite (SRID 8307)").equals("127.0.0.1 lehnt ab (HTTP 403)"));
        srv.status = 429;
        srv.retryAfter = 1;
        b.retry();
        srv.reset();
        b.want(block(16, 34200, 21000, 1, 1), 16, 1);
        waitFor(() -> b.isIdle() && b.isBlocked(), 8000);
        boolean blocked = b.isBlocked() && b.getProblem().endsWith("(HTTP 429): zu viele Abrufe");
        Thread.sleep(1200);
        check("429 mit Retry-After: 1: Pause, danach fragt er wieder", blocked && !b.isBlocked());
        srv.status = 0;
        srv.retryAfter = -1;

        // Abbruch mitten im Abruf: einmal wiederholen, nicht gleich „offline“
        srv.reset();
        srv.drop.set(2);
        final List<TileKey> three = block(14, 8680, 5260, 3, 1);
        b.retry();
        b.want(three, 14, 3);
        waitFor(() -> b.isIdle() && b.image(three.get(0)) != null && b.image(three.get(1)) != null && b.image(three.get(2)) != null, 8000);
        int dropped = 0;
        for (FakeTileServer.Request q : srv.getRequests()) {
            dropped += q.status == -1 ? 1 : 0;
        }
        // Der Abrufer kann einen weiteren Fehler zählen, ohne dass der Server ihn sieht: wenn er für den nächsten Abruf
        // eine Verbindung aus seinem Vorrat nimmt, die der Server eben geschlossen hat (unter Windows beobachtet).
        // Dann holt der zweite Versuch auch diese Kachel; genau dafür ist er da.
        check("Bricht ein Abruf mitten in der Antwort ab, holt ein zweiter Versuch die Kachel; das gilt nicht als „offline“: "
                + srv.count() + " Abrufe beim Server, davon " + dropped + " abgebrochen; " + b.getErrorCount() + " Fehler beim Abrufer"
                + (b.isOffline() ? ", offline" : "") + (b.isBlocked() ? ", gesperrt" : "") + " · " + b.getLastError(),
                dropped == 2 && srv.count() >= 5 && srv.count() <= 6 && !b.isOffline() && !b.isBlocked() && b.getErrorCount() >= 2
                && b.getErrorCount() <= 3 && b.getLastError().startsWith("14/") && b.image(three.get(0)) != null
                && b.image(three.get(1)) != null && b.image(three.get(2)) != null);
        srv.reset();
        srv.drop.set(2);
        final int[] woke = new int[1];
        final long[] failedAt = new long[1];
        final Basemap pausing = basemap(new File(home, "pause"), srv);
        pausing.setPausesForTest(300, 300, 300);
        pausing.addListener(() -> {
            if (failedAt[0] > 0 && System.currentTimeMillis() >= failedAt[0] + 300) {
                woke[0]++;
            }
        });
        pausing.setEnabled(true);
        final List<TileKey> one = block(14, 8690, 5260, 1, 1);
        pausing.want(one, 14, 1);
        waitFor(() -> pausing.isIdle() && !pausing.getProblem().isEmpty(), 8000);
        failedAt[0] = System.currentTimeMillis();
        String problem = pausing.getProblem();
        pausing.want(one, 14, 1);
        Thread.sleep(100);
        int during = srv.count();
        waitFor(() -> woke[0] > 0, 3000);
        pausing.want(one, 14, 1);
        waitFor(() -> pausing.isIdle() && pausing.image(one.get(0)) != null, 8000);
        check("Scheitern beide Versuche, wartet nur diese Kachel kurz; danach weckt der Hintergrund die Karte, und sie kommt: " + problem,
                problem.startsWith("Abruf von 14/8690/5260 abgebrochen") && during == 2 && woke[0] > 0 && !pausing.isOffline()
                && pausing.image(one.get(0)) != null && srv.count() == 3);
        pausing.shutdown();

        // kein Netz
        final List<TileKey> stored = block(12, 2170, 1315, 2, 2);
        srv.stop();
        final Basemap offline = basemap(dir, srv);
        offline.setEnabled(true);
        offline.want(block(17, 69500, 42100, 2, 2), 17, 4);
        waitFor(() -> offline.isIdle() && offline.isOffline(), 8000);
        offline.want(stored, 12, 4);
        waitFor(() -> offline.isIdle() && offline.getMemoryCount() == 4, 8000);
        check("Ohne Verbindung: Pause, Hinweis, und was auf der Platte liegt, kommt trotzdem: " + offline.getProblem(),
                offline.isOffline() && offline.getProblem().startsWith("keine Verbindung zu 127.0.0.1") && offline.getMemoryCount() == 4
                && offline.stateText(true, "x").startsWith("keine Verbindung"));
        offline.retry();
        check("„Jetzt wieder versuchen“ hebt die Pause auf", !offline.isOffline() && offline.getProblem().isEmpty());
        final int[] wokeOffline = new int[1];
        offline.setPausesForTest(250, 250, 250);
        offline.addListener(() -> wokeOffline[0]++);
        offline.want(block(17, 69600, 42100, 1, 1), 17, 1);
        waitFor(() -> offline.isIdle() && offline.isOffline(), 8000);
        final int before = wokeOffline[0];
        Thread.sleep(450);
        waitFor(() -> wokeOffline[0] > before, 2000);
        check("Nach der Pause ohne Netz meldet sich der Hintergrund von selbst, damit die Karte wieder fragt", !offline.isOffline()
                && wokeOffline[0] > before);
        offline.setSource(TileSource.osm());
        check("Eine andere Quelle beginnt leer", offline.getMemoryCount() == 0 && offline.getSource().isOsm());
        b.shutdown();
        fresh.shutdown();
        later.shutdown();
        third.shutdown();
        offline.shutdown();
    }

    private static boolean waitAndWant(Basemap b, List<TileKey> keys) throws Exception {
        b.want(keys, keys.get(0).getZ(), keys.size());
        Thread.sleep(120);
        return b.isIdle();
    }

    // ------------------------------------------------------------------ Kartenfläche

    private static void testCanvas(File home) throws Exception {
        System.out.println("Kacheln in der Kartenfläche");
        final FakeTileServer srv = new FakeTileServer();
        final Basemap b = basemap(new File(home, "canvas"), srv);
        b.setDim(0);
        final MapModel model = new MapModel(b);
        final MapCanvas[] c = new MapCanvas[1];
        final MapLayer[] layer = new MapLayer[1];
        final BufferedImage[] img = new BufferedImage[4];
        final String[] link = new String[1];
        ui(() -> {
            layer[0] = model.show("bucht", "Bucht", points(8307, BUCHT));
            c[0] = new MapCanvas(model);
            c[0].setLinkHandler(s -> link[0] = s);
            img[0] = paint(c[0], 800, 500);
        });
        check("Ausgeschaltet: keine Kachel, kein Abruf, keine Namensnennung", c[0].getTilesDrawn() == 0 && srv.count() == 0
                && c[0].getAttributionBounds().isEmpty() && model.tileSpace() == TileMath.Space.GEO);
        ui(() -> {
            b.setEnabled(true);
            img[1] = paint(c[0], 800, 500);
        });
        final int z = TileMath.zoomFor(TileMath.Space.GEO, c[0].getScale(), 19);
        Rectangle attr = c[0].getAttributionBounds();
        check("Eingeschaltet steht die Namensnennung sofort unten rechts, auch bevor eine Kachel da ist: " + attr, !attr.isEmpty()
                && attr.x + attr.width <= 800 && attr.x + attr.width >= 790 && attr.y + attr.height <= 500 && attr.y + attr.height >= 490);
        waitFor(() -> b.isIdle() && b.getMemoryCount() >= b.getLastShown(), 8000);
        ui(() -> img[2] = paint(c[0], 800, 500));
        List<TileKey> wanted = b.getLastWanted();
        int shown = b.getLastShown();
        int cols = 0;
        int rows = 0;
        Set<Integer> xs = new HashSet<Integer>();
        Set<Integer> ys = new HashSet<Integer>();
        for (TileKey k : wanted.subList(0, shown)) {
            xs.add(k.getX());
            ys.add(k.getY());
        }
        cols = xs.size();
        rows = ys.size();
        boolean allZ = true;
        for (FakeTileServer.Request q : srv.getRequests()) {
            allZ &= q.path.startsWith("/" + z + "/");
        }
        check("Die Karte zeigt " + shown + " Kacheln der Stufe " + z + " (" + cols + " × " + rows + "), geholt wurden sie und ein Rand von"
                + " einer Kachel: " + srv.count() + " Abrufe", c[0].getTilesDrawn() == shown && shown == cols * rows
                && b.getLastZoom() == z && allZ && srv.count() == wanted.size() && wanted.size() <= (cols + 2) * (rows + 2)
                && wanted.size() > shown);
        check("  … die erste Kachel der Liste ist die in der Mitte", wanted.get(0).equals(TileMath.tileOf(TileMath.Space.GEO,
                c[0].getCenterX(), c[0].getCenterY(), z)));
        double share = share(img[2], z);
        check("Die Fläche trägt die Farbe der Kacheln (Originalfarben): " + Math.round(share * 100) + " %", share > 0.6
                && share(img[1], z) < 0.05);
        // die Kanten der Kacheln liegen dort, wo die Formel sie hinlegt: dort sind die dunklen Ränder der Stellvertreter-Kacheln
        TileKey first = wanted.get(0);
        final double left = TileMath.left(TileMath.Space.GEO, z, first.getX() + 1);
        int edge = (int) Math.floor((left - c[0].getCenterX()) * c[0].getScale() + 400);
        int darkAt = Math.max(darkColumn(img[2], edge - 1), darkColumn(img[2], edge));
        int darkBeside = darkColumn(img[2], edge + 7);
        check("Die Kanten der Kacheln liegen, wo die Formel sie hinlegt (Spalte " + edge + ": " + darkAt + " dunkle Punkte, daneben "
                + darkBeside + ")", darkAt > 150 && darkBeside < 60);

        // Ersatz aus gröberer Stufe beim Hineinzoomen
        srv.reset();
        srv.delay = 400;
        ui(() -> {
            model.select(layer[0], 0, null);
            c[0].zoomToSelection();
            img[3] = paint(c[0], 800, 500);
        });
        int z2 = b.getLastZoom();
        check("Hineingezoomt (Stufe " + z2 + "): Bis die Kacheln da sind, springen vergrößerte Ausschnitte der gröberen ein: "
                + c[0].getTilesStandIn() + " Ersatz, " + c[0].getTilesDrawn() + " eigene", z2 > z && c[0].getTilesStandIn() > 0
                && c[0].getTilesDrawn() == 0 && share(img[3], z) > 0.5);
        waitFor(() -> b.isIdle(), 8000);
        ui(() -> img[3] = paint(c[0], 800, 500));
        check("  … danach die eigenen", c[0].getTilesDrawn() == b.getLastShown() && c[0].getTilesStandIn() == 0 && share(img[3], z2) > 0.6);
        srv.delay = 0;

        // Abdunkeln
        final double[] light = new double[3];
        ui(() -> {
            light[0] = brightness(paint(c[0], 800, 500));
            b.setDim(60);
            light[1] = brightness(paint(c[0], 800, 500));
            b.setDim(100);
            light[2] = brightness(paint(c[0], 800, 500));
            b.setDim(60);
        });
        check("Abdunkeln: Original " + Math.round(light[0]) + ", 60 % " + Math.round(light[1]) + ", 100 % " + Math.round(light[2]),
                light[0] > light[1] + 40 && light[1] > light[2] + 15);

        // Namensnennung anklicken
        ui(() -> {
            Rectangle r = c[0].getAttributionBounds();
            c[0].click(r.x + r.width / 2, r.y + r.height / 2);
        });
        check("Ein Klick auf die Namensnennung öffnet " + link[0] + "; die Auswahl bleibt", TileSource.COPYRIGHT_PAGE.equals(link[0])
                && model.getSelectedRow() == 0);

        // SRID 3857: dieselben Punkte, dieselben Kacheln
        srv.reset();
        double[][] meters = new double[BUCHT.length][];
        for (int i = 0; i < BUCHT.length; i++) {
            meters[i] = webMercator(BUCHT[i][0], BUCHT[i][1]);
        }
        final Basemap b2 = basemap(new File(home, "canvas3857"), srv);
        b2.setEnabled(true);
        final MapModel m2 = new MapModel(b2);
        final MapCanvas[] c2 = new MapCanvas[1];
        final MapCanvas[] c3 = new MapCanvas[1];
        final Basemap b3 = basemap(new File(home, "canvas8307"), srv);
        b3.setEnabled(true);
        final MapModel m3 = new MapModel(b3);
        ui(() -> {
            m2.show("m", "Meter", points(3857, meters));
            c2[0] = new MapCanvas(m2);
            paint(c2[0], 800, 500);
            m3.show("g", "Grad", points(8307, BUCHT));
            c3[0] = new MapCanvas(m3);
            paint(c3[0], 800, 500);
        });
        check("Dieselben Orte in SRID 3857 und in Länge/Breite: dieselbe Stufe und dieselben Kacheln (" + b2.getLastWanted().size() + ")",
                m2.tileSpace() == TileMath.Space.WEB_MERCATOR && b2.getLastZoom() == b3.getLastZoom()
                && new HashSet<TileKey>(b2.getLastWanted()).equals(new HashSet<TileKey>(b3.getLastWanted())));
        waitFor(() -> b2.isIdle(), 8000);
        ui(() -> img[0] = paint(c2[0], 800, 500));
        check("  … und zeigt sie: " + c2[0].getTilesDrawn(), c2[0].getTilesDrawn() == b2.getLastShown());

        // UTM: keine Kacheln
        srv.reset();
        final Basemap b4 = basemap(new File(home, "canvasutm"), srv);
        b4.setEnabled(true);
        final MapModel m4 = new MapModel(b4);
        final MapCanvas[] c4 = new MapCanvas[1];
        ui(() -> {
            m4.show("u", "UTM", points(25832, new double[][] {{600000, 5980000}, {601000, 5981500}}));
            c4[0] = new MapCanvas(m4);
            paint(c4[0], 800, 500);
        });
        Thread.sleep(150);
        check("Eine Karte in SRID 25832 zeigt keine Kacheln, fragt nicht und hat keine Namensnennung", m4.tileSpace() == null
                && c4[0].getTilesDrawn() == 0 && srv.count() == 0 && c4[0].getAttributionBounds().isEmpty()
                && b4.stateText(m4.tileSpace() != null, m4.spaceText())
                        .equals("nicht dargestellt: Karte ist eben (SRID 25832); Kacheln nur unter Länge/Breite und SRID 3857"));
        b.shutdown();
        b2.shutdown();
        b3.shutdown();
        b4.shutdown();
        srv.stop();
    }

    /** Zahl dunkler Bildpunkte in einer Spalte (die Ränder der Kacheln des Stellvertreters sind dunkelgrau). */
    private static int darkColumn(BufferedImage img, int x) {
        if (x < 0 || x >= img.getWidth()) {
            return -1;
        }
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            Color p = new Color(img.getRGB(x, y));
            n += p.getRed() < 100 && p.getGreen() < 100 && p.getBlue() < 100 ? 1 : 0;
        }
        return n;
    }

    // ------------------------------------------------------------------ Ebenenliste

    private static void testLayerList(File home) throws Exception {
        System.out.println("Hintergrund in der Ebenenliste");
        final FakeTileServer srv = new FakeTileServer();
        final Basemap b = basemap(new File(home, "list"), srv);
        final MapModel model = new MapModel(b);
        final LayerList[] list = new LayerList[1];
        final MapCanvas[] canvas = new MapCanvas[1];
        final int[] rows = new int[3];
        final List<Runnable> edits = new ArrayList<Runnable>();
        final String[] link = new String[1];
        ui(() -> {
            list[0] = new LayerList(model);
            canvas[0] = new MapCanvas(model);
            rows[0] = list[0].basemapRow();
            rows[1] = list[0].getPreferredSize().height;
            model.show("bucht", "Bucht", points(8307, BUCHT));
            rows[2] = list[0].basemapRow();
            list[0].setBasemapActions(() -> edits.add(null), s -> link[0] = s);
            paint(list[0], 760, 56);
        });
        check("Ohne Ebenen ist die Liste leer; mit einer Ebene steht der Hintergrund zuunterst", rows[0] == -1 && rows[1] == 0
                && rows[2] == 1 && list[0].getPreferredSize().height == 56);
        check("Aus: „" + list[0].stateText(b) + "“", list[0].stateText(b).equals("aus · das Kästchen lädt Kacheln von 127.0.0.1"));
        ui(() -> {
            list[0].press(14, 28 + 12, 1);
            paint(canvas[0], 700, 400);
        });
        waitFor(() -> b.isIdle(), 8000);
        ui(() -> paint(canvas[0], 700, 400));
        check("Das Kästchen schaltet ein; die Zeile nennt Stufe und Abdunkeln: „" + list[0].stateText(b) + "“", b.isEnabled()
                && list[0].stateText(b).startsWith("Stufe " + b.getLastZoom()) && list[0].stateText(b).endsWith("abgedunkelt 60 %"));
        ui(() -> {
            list[0].press(list[0].sliderX() + list[0].sliderWidth() / 4, 28 + 14, 1);
            paint(list[0], 760, 56);
        });
        int quarter = b.getDim();
        ui(() -> list[0].press(list[0].sliderX() - 3, 28 + 14, 1));
        int left = b.getDim();
        ui(() -> list[0].press(list[0].sliderX() + list[0].sliderWidth() + 3, 28 + 14, 1));
        check("Der Regler zeigt die Stärke des Hintergrunds: ein Viertel von links → abgedunkelt " + quarter + " %, ganz links "
                + left + " %, ganz rechts Originalfarben", quarter == 75 && left == 100 && b.getDim() == 0
                && list[0].stateText(b).endsWith("Originalfarben"));
        List<String> labels = new ArrayList<String>();
        for (Object[] a : list[0].basemapActions()) {
            labels.add(a == null ? "—" : (String) a[0]);
        }
        check("Das Menü: aus-/einblenden, vier Stufen des Abdunkelns, Adresse, Zwischenspeicher leeren, Namensnennung: " + labels,
                labels.get(0).equals("Kacheln ausblenden") && labels.contains("● Originalfarben") && labels.contains("○ Abgedunkelt (60 %)")
                && labels.contains("Adresse der Kacheln …") && labels.contains("Zwischenspeicher dieser Quelle leeren")
                && labels.contains("Namensnennung und Lizenz (openstreetmap.org)") && !labels.contains("Jetzt wieder versuchen"));
        for (Object[] a : list[0].basemapActions()) {
            if (a != null && ((String) a[0]).endsWith("Abgedunkelt (60 %)")) {
                ((Runnable) a[1]).run();
            }
            if (a != null && a[0].equals("Adresse der Kacheln …")) {
                ((Runnable) a[1]).run();
            }
            if (a != null && ((String) a[0]).startsWith("Namensnennung")) {
                ((Runnable) a[1]).run();
            }
        }
        check("  … die Einträge wirken: 60 %, der Dialog der Adresse wird gerufen, die Seite der Namensnennung", b.getDim() == 60
                && edits.size() == 1 && TileSource.COPYRIGHT_PAGE.equals(link[0]));
        long before = b.getCache().size();
        for (Object[] a : list[0].basemapActions()) {
            if (a != null && a[0].equals("Zwischenspeicher dieser Quelle leeren")) {
                ((Runnable) a[1]).run();
            }
        }
        check("„Zwischenspeicher leeren“: Platte und Speicher leer (" + before + " Byte frei)", before > 0 && b.getCache().size() == 0
                && b.getMemoryCount() == 0);
        ui(() -> list[0].press(14, 28 + 12, 1));
        check("Noch ein Klick schaltet aus", !b.isEnabled());
        b.shutdown();
        srv.stop();
    }

    // ------------------------------------------------------------------ Dialog

    private static void testDialog() throws Exception {
        System.out.println("Adresse der Kacheln");
        final TileSourceDialog[] d = new TileSourceDialog[1];
        final String[] msg = new String[4];
        ui(() -> {
            d[0] = new TileSourceDialog(null, TileSource.osm());
            msg[0] = d[0].getField().getText();
            d[0].getField().setText("http://tile.openstreetmap.org/{z}/{x}/{y}.png");
            d[0].getOkButton().doClick();
            msg[1] = d[0].getMessage();
            d[0].getField().setText("https://tiles.example.org/{z}/{x}.png");
            d[0].getOkButton().doClick();
            msg[2] = d[0].getMessage();
            d[0].getStandardButton().doClick();
            msg[3] = d[0].getField().getText();
            d[0].getField().setText("https://tiles.example.org/{z}/{x}/{y}.png");
            d[0].getOkButton().doClick();
        });
        check("Der Dialog zeigt die Adresse, lehnt OSM über http und fehlende Platzhalter ab, „OpenStreetMap“ stellt den Standard her: "
                + msg[1] + " | " + msg[2], msg[0].equals(TileSource.OSM) && msg[1].contains("Nutzungsregeln") && msg[2].contains("{y}")
                && msg[3].equals(TileSource.OSM) && "https://tiles.example.org/{z}/{x}/{y}.png".equals(d[0].getResult()));
        ui(() -> {
            d[0] = new TileSourceDialog(null, TileSource.of("https://tiles.example.org/{z}/{x}/{y}.png"));
            d[0].getCancelButton().doClick();
        });
        check("Abbrechen liefert nichts", d[0].getResult() == null);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeTileServer srv = new FakeTileServer();
        final FakeDb db = new FakeDb();
        db.defaultRows = 8;
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw19-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw19.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final ResultGrid grid = w[0].getSheets().getResultView();
        final MapView map = w[0].getMapView();
        final Basemap b = map.getModel().getBasemap();
        check("Beim ersten Start ist der Hintergrund aus, Quelle OpenStreetMap, abgedunkelt 60 %", !b.isEnabled() && b.getSource().isOsm()
                && b.getDim() == 60 && w[0].getBefehle().finde("map.tiles") != null);
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM kanten gen_60;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 60, 6000);
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        waitFor(() -> map.getModel().getLayers().size() == 1 && map.getCanvas().isShowing(), 6000);
        // im Test nie zum echten Server
        ui(() -> b.setSource(TileSource.of(srv.template())));
        ui(() -> w[0].getBefehle().finde("map.tiles").ausfuehren());
        boolean tiles = waitFor(() -> {
            map.getCanvas().repaint();
            return b.isIdle() && map.getCanvas().getTilesDrawn() > 0 && map.getCanvas().getTilesDrawn() == b.getLastShown();
        }, 8000);
        check("„Kachelhintergrund“ im Menü Karte schaltet ein; die Karte zeigt " + map.getCanvas().getTilesDrawn() + " Kacheln der Stufe "
                + b.getLastZoom() + ": " + w[0].getStatusBar().getMessage(), tiles && b.isEnabled()
                && w[0].getStatusBar().getMessage().equals("Kachelhintergrund an: 127.0.0.1")
                && !map.getCanvas().getAttributionBounds().isEmpty());
        check("Die Ebenenliste hat die Zeile des Hintergrunds: " + map.getLayerList().stateText(b), map.getLayerList().basemapRow() == 1
                && map.getLayerList().stateText(b).startsWith("Stufe "));
        String fix = w[0].fixTheMapAddress();
        check("Die Adresse zum Melden eines Kartenfehlers zeigt auf die Mitte des Ausschnitts: " + fix, fix != null
                && fix.matches("https://www\\.openstreetmap\\.org/fixthemap\\?lat=54\\.0\\d+&lon=10\\.\\d+&zoom=\\d+"));
        shot(w[0].getFrame().getRootPane(), "karte_kacheln");
        ui(() -> {
            b.setDim(30);
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Beim Beenden gemerkt: an, 30 %, die eigene Adresse", saved.contains("karte.kacheln=1") && saved.contains("karte.kacheln.dunkel=30")
                && saved.contains("karte.kacheln.adresse=http\\://127.0.0.1\\:" + srv.getPort()));
        ui(() -> w[0].getFrame().dispose());
        final MainWindow[] w2 = new MainWindow[1];
        ui(() -> w2[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                new PsSession(Collections.singletonList(Phase6SmokeTest.fake()))));
        Basemap b2 = w2[0].getMapView().getModel().getBasemap();
        check("Beim nächsten Start wie zuletzt: an, 30 %, Quelle 127.0.0.1", b2.isEnabled() && b2.getDim() == 30
                && b2.getSource().getTemplate().equals(srv.template()));
        ui(() -> {
            w2[0].getBefehle().finde("map.tiles").ausfuehren();
            w2[0].shutdown();
            w2[0].getFrame().dispose();
        });
        String again = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Ausgeschaltet und gemerkt", !b2.isEnabled() && again.contains("karte.kacheln=0"));
        srv.stop();
    }

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(800);
            SwingUtilities.invokeAndWait(() -> {
                Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }
}
