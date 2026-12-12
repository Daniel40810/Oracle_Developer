package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.tiles.Basemap;
import com.dan.oradev.tiles.TileCache;
import com.dan.oradev.tiles.TileKey;
import com.dan.oradev.tiles.TileMath;
import com.dan.oradev.tiles.TileSource;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft Phase 19 gegen die echte Umgebung: gegen tile.openstreetmap.org
 * (Antwort, Bild, Cache-Köpfe, bedingter Abruf mit 304, Zahl der Abrufe) und
 * gegen die Datenbank (Punkte aus DB02 in SRID 8307, dazu dieselben Punkte
 * von Oracle nach 3857 und 25832 umgerechnet): Liegen Geometrien und Kacheln
 * übereinander, holt die Karte in 3857 dieselben Kacheln wie in Länge/Breite,
 * bleibt UTM ohne Kacheln?
 *
 * <p>Braucht eine Verbindung ins Internet. Der Lauf holt nur, was eine Karte
 * von 1000 × 700 Bildpunkten zeigt, samt Rand (etwa 40 Kacheln), in einen
 * eigenen, leeren Zwischenspeicher im Temp-Ordner. Aus der Datenbank liest
 * er nur ({@code SELECT … FROM dual}).</p>
 *
 * <p>Aufruf mit dem Namen eines gespeicherten Verbindungsprofils. Ohne Angabe
 * nimmt der Lauf das Profil DB02, wenn es eines gibt; sonst fragt er.</p>
 */
public final class Phase19Check {

    private static final String PREFERRED = "DB02";

    /** Fünf Orte an der Lübecker Bucht. */
    private static final String PLACES = "SELECT 1 AS id, 'Niendorf Hafen' AS ort, 10.8130 AS lon, 53.9930 AS lat FROM dual UNION ALL\n"
            + "SELECT 2, 'Timmendorfer Strand', 10.7790, 53.9955 FROM dual UNION ALL\n"
            + "SELECT 3, 'Scharbeutz', 10.7460, 54.0270 FROM dual UNION ALL\n"
            + "SELECT 4, 'Travemünde', 10.8740, 53.9630 FROM dual UNION ALL\n"
            + "SELECT 5, 'Neustadt in Holstein', 10.8150, 54.1070 FROM dual";

    private static String query(String srid) {
        String g = "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(p.lon, p.lat, NULL), NULL, NULL)";
        return "SELECT p.id, p.ort, p.lon, p.lat, " + (srid == null ? g : "SDO_CS.TRANSFORM(" + g + ", " + srid + ")") + " AS geom\n"
                + "  FROM (" + PLACES + ") p\n ORDER BY p.id";
    }

    private static int passed;
    private static int failed;

    private Phase19Check() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
    }

    private interface Cond {
        boolean ok();
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(50);
        }
        return false;
    }

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("oradev-check19-kacheln").toFile();
        System.out.println("Zwischenspeicher dieses Laufs: " + dir);
        int requests = 0;
        Basemap direct = new Basemap(new TileCache(dir, TileCache.DEFAULT_LIMIT));
        try {
            requests += osm(direct);
        } finally {
            direct.shutdown();
        }
        OraSession session = connect(args);
        if (session == null) {
            System.out.println();
            System.out.println("Ohne Datenbank bleibt es bei den Prüfungen gegen tile.openstreetmap.org.");
            System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
            System.exit(1);
        }
        SqlRunner runner = new SqlRunner(session);
        try {
            requests += map(runner, dir);
            check("Der Lauf hat nur gelesen: Die Sitzung hat keine offene Transaktion", !runner.hasOpenTransaction());
        } finally {
            runner.shutdown();
        }
        note("Abrufe bei tile.openstreetmap.org in diesem Lauf: " + requests);
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Teil 1: tile.openstreetmap.org

    private static int osm(final Basemap b) throws Exception {
        System.out.println("tile.openstreetmap.org");
        b.setEnabled(true);
        final TileKey world = new TileKey(0, 0, 0);
        b.want(Collections.singletonList(world), 0, 1);
        boolean got = waitFor(() -> b.isIdle() && (b.image(world) != null || !b.getProblem().isEmpty()), 30000);
        BufferedImage img = b.image(world);
        check("Die Welt in Stufe 0 kommt als Bild von 256 × 256 (HTTP " + b.getLastStatus() + ", " + b.getLastVersion() + ")"
                + (b.getProblem().isEmpty() ? "" : ": " + b.getProblem()), got && img != null && img.getWidth() == 256 && img.getHeight() == 256
                && b.getLastStatus() == 200);
        if (img == null) {
            note("Ohne Verbindung zu tile.openstreetmap.org lässt sich der Rest nicht prüfen. Netz und Proxy prüfen.");
            return b.getRequestCount();
        }
        check("Gesendet wurde der eigene User-Agent: " + b.getLastRequestHeaders().replace('\n', ' '),
                b.getLastRequestHeaders().startsWith("User-Agent: " + TileSource.USER_AGENT));
        TileCache.Entry e = b.getCache().read(b.getSource(), world);
        long now = System.currentTimeMillis();
        check("Abgelegt mit dem Ablauf aus den Antwortköpfen (Cache-Control: " + b.getLastCacheControl() + ", gilt noch "
                + (e == null ? "?" : (e.getExpires() - now) / 60000 + " min") + ", ETag " + (e == null ? "?" : e.getEtag()) + ")",
                e != null && e.isFresh(now) && (e.getEtag() != null || e.getLastModified() != null));
        // abgelaufen stellen: Die nächste Frage muss bedingt sein
        b.getCache().refresh(b.getSource(), world, now - 1000, null, null);
        final Basemap again = new Basemap(b.getCache());
        try {
            again.setEnabled(true);
            again.want(Collections.singletonList(world), 0, 1);
            waitFor(() -> again.isIdle() && (again.getNotModifiedCount() + again.getLoadedCount() > 0 || !again.getProblem().isEmpty()), 30000);
            boolean conditional = again.getLastRequestHeaders().contains("If-None-Match") || again.getLastRequestHeaders().contains("If-Modified-Since");
            check("Abgelaufen: Die Karte zeigt die Kachel aus dem Zwischenspeicher und fragt bedingt nach; Antwort HTTP " + again.getLastStatus()
                    + (again.getLastStatus() == 304 ? " (nicht geändert)" : ""), conditional && again.image(world) != null
                    && (again.getLastStatus() == 304 || again.getLastStatus() == 200));
            TileCache.Entry renewed = again.getCache().read(again.getSource(), world);
            check("  … danach gilt sie wieder (noch " + (renewed == null ? "?" : (renewed.getExpires() - System.currentTimeMillis()) / 60000)
                    + " min)", renewed != null && renewed.isFresh(System.currentTimeMillis()));
            return b.getRequestCount() + again.getRequestCount();
        } finally {
            again.shutdown();
        }
    }

    // ------------------------------------------------------------------ Teil 2: Karte mit Punkten aus der Datenbank

    private static final class Opened {
        ResultCursor cursor;
        String error;
    }

    private static Opened open(final SqlRunner runner, final String sql) throws Exception {
        final Opened out = new Opened();
        final boolean[] done = new boolean[1];
        SwingUtilities.invokeAndWait(() -> runner.run(new Object(), Collections.singletonList(new SqlStatement(sql, 0, sql.length(),
                SqlStatement.Kind.QUERY, "SELECT")), false, new RunListener() {
                    @Override
                    public void statementStarted(SqlStatement statement, int index, int total) { }

                    @Override
                    public void message(Tone tone, String text) { }

                    @Override
                    public void resultSet(ResultCursor cursor) {
                        out.cursor = cursor;
                    }

                    @Override
                    public void statementFailed(SqlStatement statement, OraError error) {
                        out.error = error.firstLine();
                    }

                    @Override
                    public void statementDone(SqlStatement statement, boolean ok, long millis, int rows) { }

                    @Override
                    public void finished(int statements, int errors, long millis, boolean cancelled) {
                        done[0] = true;
                    }
                }));
        if (!waitFor(() -> done[0], 60000)) {
            out.error = "keine Antwort nach einer Minute";
        }
        return out;
    }

    private static BufferedImage paint(MapCanvas c) {
        c.setSize(1000, 700);
        BufferedImage img = new BufferedImage(1000, 700, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static int colors(BufferedImage img) {
        Set<Integer> s = new HashSet<Integer>();
        for (int y = 0; y < img.getHeight(); y += 4) {
            for (int x = 0; x < img.getWidth(); x += 4) {
                s.add(img.getRGB(x, y) & 0xF8F8F8);
            }
        }
        return s.size();
    }

    private static int map(SqlRunner runner, File dir) throws Exception {
        System.out.println("Karte mit Punkten aus der Datenbank");
        Opened geo = open(runner, query(null));
        Opened merc = open(runner, query("3857"));
        Opened utm = open(runner, query("25832"));
        if (geo.cursor == null || merc.cursor == null || utm.cursor == null) {
            check("Die Abfragen der Orte laufen: " + geo.error + " / " + merc.error + " / " + utm.error, false);
            return 0;
        }
        check("Fünf Orte in SRID 8307, von Oracle auch nach 3857 und 25832 umgerechnet", geo.cursor.getRowCount() == 5
                && merc.cursor.getRowCount() == 5 && utm.cursor.getRowCount() == 5);

        final Basemap b = new Basemap(new TileCache(dir, TileCache.DEFAULT_LIMIT));
        final Basemap b3 = new Basemap(new TileCache(dir, TileCache.DEFAULT_LIMIT));
        final Basemap bu = new Basemap(new TileCache(dir, TileCache.DEFAULT_LIMIT));
        try {
            b.setDim(0);
            final MapModel m = new MapModel(b);
            final MapModel m3 = new MapModel(b3);
            final MapModel mu = new MapModel(bu);
            final MapCanvas[] c = new MapCanvas[3];
            final MapLayer[] layer = new MapLayer[1];
            ui(() -> {
                layer[0] = m.show("orte", "Orte", geo.cursor);
                m3.show("orte3857", "Orte 3857", merc.cursor);
                mu.show("orte25832", "Orte 25832", utm.cursor);
                c[0] = new MapCanvas(m);
                c[1] = new MapCanvas(m3);
                c[2] = new MapCanvas(mu);
                b.setEnabled(true);
                b3.setEnabled(true);
                bu.setEnabled(true);
                paint(c[0]);
            });
            // wie im Programm: Die Karte zeichnet neu, solange Kacheln fehlen (nach einer Pause fragt sie wieder)
            boolean loaded = waitFor(() -> {
                paint(c[0]);
                if (!b.isIdle()) {
                    return false;
                }
                for (TileKey k : b.getLastWanted()) {
                    if (b.image(k) == null && !b.isMissing(k)) {
                        return false;
                    }
                }
                return true;
            }, 90000);
            final BufferedImage[] img = new BufferedImage[1];
            ui(() -> img[0] = paint(c[0]));
            int z = b.getLastZoom();
            List<TileKey> wanted = b.getLastWanted();
            check("Länge/Breite: " + c[0].getTilesDrawn() + " Kacheln der Stufe " + z + " zu sehen, alle " + wanted.size()
                    + " für Ausschnitt und Rand geholt mit " + b.getRequestCount() + " Abrufen" + (b.getProblem().isEmpty() ? "" : " · " + b.getProblem()),
                    loaded && c[0].getTilesDrawn() == b.getLastShown() && b.getRequestCount() <= wanted.size() + b.getErrorCount()
                    && wanted.size() <= 60);
            if (b.getErrorCount() > 0) {
                note(b.getErrorCount() + " Abruf(e) brachen mit einem Netzfehler ab und wurden wiederholt; zuletzt " + b.getLastError());
            }
            check("Die Karte zeigt eine echte Karte, kein leeres Meer: " + colors(img[0]) + " Farbtöne", colors(img[0]) > 60);
            File out = new File(dir, "phase19-karte.png");
            javax.imageio.ImageIO.write(img[0], "png", out);
            note("Bild der Karte: " + out);
            // dasselbe abgedunkelt wie im Programm, für die README (nur, wenn der Lauf im Projektordner steht)
            File bilder = new File("docs" + File.separator + "bilder");
            if (bilder.isDirectory()) {
                final BufferedImage[] dark = new BufferedImage[1];
                ui(() -> {
                    b.setDim(60);
                    dark[0] = paint(c[0]);
                    b.setDim(0);
                });
                File readme = new File(bilder, "karte_kacheln.png");
                javax.imageio.ImageIO.write(dark[0], "png", readme);
                note("Bild für die README: " + readme.getAbsolutePath());
            }

            // jeder Punkt liegt in der Kachel, die die Formel der Kachelserver für ihn nennt
            StringBuilder off = new StringBuilder();
            for (int row = 0; row < 5; row++) {
                double lon = Double.parseDouble(geo.cursor.getRow(row)[2].getText());
                double lat = Double.parseDouble(geo.cursor.getRow(row)[3].getText());
                TileKey k = TileMath.tileOf(lon, lat, z);
                Point p = c[0].screenPointOf(layer[0], row);
                double left = (TileMath.left(TileMath.Space.GEO, z, k.getX()) - c[0].getCenterX()) * c[0].getScale() + 500;
                double right = (TileMath.left(TileMath.Space.GEO, z, k.getX() + 1) - c[0].getCenterX()) * c[0].getScale() + 500;
                double top = 350 - (TileMath.top(TileMath.Space.GEO, z, k.getY()) - c[0].getCenterY()) * c[0].getScale();
                double bottom = 350 - (TileMath.top(TileMath.Space.GEO, z, k.getY() + 1) - c[0].getCenterY()) * c[0].getScale();
                if (p == null || p.x < Math.floor(left) - 1 || p.x > Math.ceil(right) + 1 || p.y < Math.floor(top) - 1 || p.y > Math.ceil(bottom) + 1) {
                    off.append(' ').append(geo.cursor.getRow(row)[1].getText());
                }
            }
            check("Jeder Ort liegt auf der Karte in der Kachel, die die Formel der Kachelserver für ihn nennt" + off, off.length() == 0);

            // Was der Server schon als abgelaufen gemeldet hat, fragt die zweite Karte bedingt nach; der Rest kommt von der Platte
            long now = System.currentTimeMillis();
            List<String> stale = new java.util.ArrayList<String>();
            int soon = 0;
            for (TileKey k : wanted) {
                TileCache.Entry e = b.getCache().read(b.getSource(), k);
                if (e == null || !e.isFresh(now)) {
                    stale.add(k + (e == null ? " fehlt" : " (" + e.getHeaders() + ")"));
                }
                if (e == null || !e.isFresh(now + 60_000)) {
                    soon++;
                }
            }
            final int strictStale = stale.size();
            final int soonStale = soon;
            ui(() -> paint(c[1]));
            boolean same = new HashSet<TileKey>(b3.getLastWanted()).equals(new HashSet<TileKey>(wanted)) && b3.getLastZoom() == z;
            check("SRID 3857 aus Oracle: dieselbe Stufe und dieselben " + wanted.size() + " Kacheln wie in Länge/Breite", same
                    && m3.tileSpace() == TileMath.Space.WEB_MERCATOR);
            StringBuilder deep = new StringBuilder();
            for (int row = 0; row < 5; row++) {
                double lon = Double.parseDouble(geo.cursor.getRow(row)[2].getText());
                double lat = Double.parseDouble(geo.cursor.getRow(row)[3].getText());
                com.dan.oradev.geo.Geometry g = merc.cursor.getRow(row)[4].getGeometry();
                double[] xy = g.getParts().get(0).getXy();
                TileKey a = TileMath.tileOf(lon, lat, 18);
                TileKey k = TileMath.tileOf(TileMath.Space.WEB_MERCATOR, xy[0], xy[1], 18);
                if (!a.equals(k)) {
                    deep.append(' ').append(a).append('≠').append(k);
                }
            }
            check("  … und in Stufe 18 (Kacheln von etwa 90 m) liegt jeder Ort aus Oracles 3857 in derselben Kachel wie nach der Formel" + deep,
                    deep.length() == 0);
            waitFor(() -> {
                paint(c[1]);
                if (!b3.isIdle()) {
                    return false;
                }
                for (TileKey k : b3.getLastWanted()) {
                    if (b3.image(k) == null && !b3.isMissing(k)) {
                        return false;
                    }
                }
                return true;
            }, 90000);
            ui(() -> paint(c[1]));
            if (!stale.isEmpty()) {
                note("Vom Server schon als abgelaufen gemeldet (" + stale.size() + "): " + String.join("; ", stale));
            }
            int asked = b3.getRequestCount() - b3.getErrorCount();
            check("  … und zeigt sie aus dem Zwischenspeicher (" + b3.getDiskHits() + "); neu gefragt, bedingt, nur nach den "
                    + strictStale + " laut Server abgelaufenen: " + b3.getRequestCount() + " Abrufe, " + b3.getNotModifiedCount()
                    + " × 304, " + b3.getLoadedCount() + " × neu", c[1].getTilesDrawn() == b3.getLastShown()
                    && b3.getRequestCount() >= strictStale && b3.getRequestCount() <= soonStale + b3.getErrorCount()
                    && b3.getNotModifiedCount() + b3.getLoadedCount() == asked && b3.getDiskHits() >= wanted.size() - soonStale);

            ui(() -> paint(c[2]));
            Thread.sleep(300);
            final String[] state = new String[1];
            ui(() -> state[0] = new LayerList(mu).stateText(bu));
            check("SRID 25832 (UTM): keine Kacheln, kein Abruf, die Ebenenliste sagt warum: " + state[0], mu.tileSpace() == null
                    && c[2].getTilesDrawn() == 0 && bu.getRequestCount() == 0 && state[0].startsWith("nicht dargestellt: Karte ist eben (SRID 25832)"));
            note("Protokoll der Antworten: " + b.getLastVersion() + ", Cache-Control: " + b.getLastCacheControl());
            return b.getRequestCount() + b3.getRequestCount() + bu.getRequestCount();
        } finally {
            b.shutdown();
            b3.shutdown();
            bu.shutdown();
        }
    }

    // ------------------------------------------------------------------ Verbindung

    private static OraSession connect(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = choose(store.list(), args.length == 0 ? null : args[0]);
        if (profile == null) {
            System.out.println("Kein Verbindungsprofil gewählt. Erst in Oracle_Developer eine Verbindung anlegen"
                    + (args.length == 0 ? "." : " oder den Namen prüfen: „" + args[0] + "“ gibt es nicht."));
            return null;
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen.");
            return null;
        }
        char[] pw;
        if (System.console() != null) {
            pw = System.console().readPassword("Passwort für %s: ", profile.shortLabel());
        } else {
            JPasswordField field = new JPasswordField(20);
            int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + profile.shortLabel(),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            pw = ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
        }
        if (pw == null || pw.length == 0) {
            return null;
        }
        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        OraSession session = new ConnectionManager().open(profile, pw.clone());
        Arrays.fill(pw, '\0');
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        return session;
    }

    /** Das Profil, gegen das geprüft wird: das genannte; ohne Angabe DB02, sonst das einzige; bei mehreren fragt der Lauf. */
    private static ConnectionProfile choose(List<ConnectionProfile> profiles, String wanted) {
        String name = wanted;
        if (name == null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(PREFERRED)) {
                    name = PREFERRED;
                }
            }
        }
        if (name != null) {
            for (ConnectionProfile p : profiles) {
                if (p.getName().equalsIgnoreCase(name.trim())) {
                    return p;
                }
            }
            return null;
        }
        if (profiles.size() <= 1) {
            return profiles.isEmpty() ? null : profiles.get(0);
        }
        String[] labels = new String[profiles.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = profiles.get(i).getName() + "  (" + profiles.get(i).shortLabel() + ")";
        }
        if (System.console() != null) {
            for (int i = 0; i < labels.length; i++) {
                System.console().printf("  %d  %s%n", i + 1, labels[i]);
            }
            String a = System.console().readLine("Gegen welche Verbindung prüfen? Nummer: ");
            try {
                int n = Integer.parseInt(a == null ? "" : a.trim());
                return n >= 1 && n <= labels.length ? profiles.get(n - 1) : null;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        Object picked = JOptionPane.showInputDialog(null, "Gegen welche Verbindung soll der Lauf prüfen?",
                "Phase 19: Verbindung wählen", JOptionPane.QUESTION_MESSAGE, null, labels, labels[0]);
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(picked)) {
                return profiles.get(i);
            }
        }
        return null;
    }
}
