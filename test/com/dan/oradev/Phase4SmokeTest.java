package com.dan.oradev;

import com.dan.fbutton.FButton;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapLink;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.MapView;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 4 (Geometrie-Erkennung, Karte, Ebenen, gekoppelte
 * Auswahl). Läuft ohne Datenbank gegen {@link FakeDb}, die Geometrien so
 * liefert, wie JDBC es tut; ob der Oracle-Treiber das genauso macht, prüft
 * {@link Phase4DbCheck}.
 */
public final class Phase4SmokeTest {

    private static int passed;
    private static int failed;

    private Phase4SmokeTest() { }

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

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test4").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testDecoder();
        testCells();
        testModel();
        testCanvas();
        testCoupling();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ SDO_GEOMETRY lesen

    private static Geometry geo(int gtype, Integer srid, double[] point, int[] info, double[] ord) throws Exception {
        return SdoDecoder.decode(FakeDb.sdo(gtype, srid, point, info, ord));
    }

    private static boolean onCircle(double[] xy, double mx, double my, double r) {
        for (int i = 0; i + 1 < xy.length; i += 2) {
            if (Math.abs(Math.hypot(xy[i] - mx, xy[i + 1] - my) - r) > 1e-9) {
                return false;
            }
        }
        return true;
    }

    private static void testDecoder() throws Exception {
        System.out.println("SDO_GEOMETRY lesen");
        Geometry p = geo(2001, 8307, new double[] {10.87, 54.0}, null, null);
        check("Punkt aus SDO_POINT: " + p.describe(), p.getKind() == Geometry.Kind.POINT && p.getPointCount() == 1
                && p.getSrid() == 8307 && p.describe().equals("Punkt (10.87, 54) · SRID 8307")
                && p.toWkt().equals("POINT (10.87 54)"));
        Geometry p2 = geo(2001, null, null, new int[] {1, 1, 1}, new double[] {3, 4});
        check("Punkt aus den Ordinaten, ohne SRID", p2.getPointCount() == 1 && p2.getSrid() == 0
                && p2.describe().equals("Punkt (3, 4)"));
        Geometry mp = geo(2005, 8307, null, new int[] {1, 1, 3}, new double[] {1, 1, 2, 2, 3, 3});
        check("Punktwolke: " + mp.describe(), mp.describe().equals("Multipunkt · 3 Punkte · SRID 8307")
                && mp.toWkt().equals("MULTIPOINT ((1 1), (2 2), (3 3))"));
        Geometry l3 = geo(3002, 8307, null, new int[] {1, 2, 1}, new double[] {1, 2, 99, 3, 4, 98, 5, 6, 97});
        check("Dreidimensionale Linie: Z fällt weg", l3.getKind() == Geometry.Kind.LINE && l3.getPointCount() == 3
                && l3.toWkt().equals("LINESTRING (1 2, 3 4, 5 6)") && l3.getMaxX() == 5 && l3.getMinY() == 2);
        Geometry hole = geo(2003, 8307, null, new int[] {1, 1003, 1, 11, 2003, 1},
                new double[] {0, 0, 10, 0, 10, 10, 0, 10, 0, 0, 3, 3, 3, 7, 7, 7, 7, 3, 3, 3});
        check("Polygon mit Loch: " + hole.describe(), hole.getKind() == Geometry.Kind.POLYGON
                && hole.getParts().size() == 2 && !hole.getParts().get(0).isHole() && hole.getParts().get(1).isHole()
                && hole.describe().equals("Polygon · 2 Ringe · 10 Punkte · SRID 8307")
                && hole.toWkt().equals("POLYGON ((0 0, 10 0, 10 10, 0 10, 0 0), (3 3, 3 7, 7 7, 7 3, 3 3))"));
        Geometry rect = geo(2003, null, null, new int[] {1, 1003, 3}, new double[] {1, 2, 5, 8});
        check("Rechteck aus zwei Ecken wird zum geschlossenen Ring", rect.getPointCount() == 5
                && rect.toWkt().equals("POLYGON ((1 2, 5 2, 5 8, 1 8, 1 2))"));
        Geometry circle = geo(2003, null, null, new int[] {1, 1003, 4}, new double[] {2, 0, 0, 2, -2, 0});
        check("Kreis aus drei Punkten: geschlossen, alle Stützpunkte auf dem Radius", circle.getPointCount() == 73
                && onCircle(circle.getParts().get(0).getXy(), 0, 0, 2) && Math.abs(circle.getMinX() + 2) < 1e-9
                && Math.abs(circle.getMaxY() - 2) < 1e-9);
        Geometry arc = geo(2002, null, null, new int[] {1, 2, 2}, new double[] {1, 0, 0, 1, -1, 0});
        double[] a = arc.getParts().get(0).getXy();
        check("Bogen läuft über den Zwischenpunkt (oben herum)", a.length > 10 && onCircle(a, 0, 0, 1) && a[0] == 1
                && a[a.length - 2] == -1 && a[a.length - 1] == 0 && arc.getMinY() >= -1e-12 && arc.getMaxY() > 0.99);
        Geometry arcDown = geo(2002, null, null, new int[] {1, 2, 2}, new double[] {1, 0, 0, -1, -1, 0});
        check("Derselbe Bogen mit Zwischenpunkt unten läuft unten herum", arcDown.getMaxY() <= 1e-12
                && arcDown.getMinY() < -0.99);
        Geometry compound = geo(2002, null, null, new int[] {1, 4, 2, 1, 2, 1, 3, 2, 2},
                new double[] {0, 0, 1, 0, 2, 1, 3, 0});
        double[] c = compound.getParts().get(0).getXy();
        int ones = 0;
        for (int i = 0; i + 1 < c.length; i += 2) {
            ones += c[i] == 1 && c[i + 1] == 0 ? 1 : 0;
        }
        check("Zusammengesetzte Linie: gerades Stück plus Bogen, Nahtpunkt nur einmal", compound.getParts().size() == 1
                && c[0] == 0 && c[1] == 0 && c[c.length - 2] == 3 && c[c.length - 1] == 0 && ones == 1 && c.length > 12
                && compound.getMaxY() > 0.99);
        Geometry cpoly = geo(2003, null, null, new int[] {1, 1005, 2, 1, 2, 1, 5, 2, 2},
                new double[] {0, 0, 4, 0, 4, 2, 2, 4, 0, 2, 0, 0});
        check("Zusammengesetztes Polygon wird ein Ring", cpoly.getKind() == Geometry.Kind.POLYGON
                && cpoly.getParts().size() == 1 && cpoly.getPointCount() > 8);
        Geometry multi = geo(2007, 8307, null, new int[] {1, 1003, 1, 11, 1003, 3},
                new double[] {0, 0, 1, 0, 1, 1, 0, 1, 0, 0, 5, 5, 6, 6});
        check("Multipolygon: " + multi.describe(), multi.describe().equals("Multipolygon · 2 Flächen · 10 Punkte · SRID 8307")
                && multi.toWkt().startsWith("MULTIPOLYGON (((0 0, 1 0, 1 1, 0 1, 0 0)), ((5 5, 6 5, 6 6, 5 6, 5 5)))"));
        Geometry mixed = geo(2004, 8307, null, new int[] {1, 1, 1, 3, 2, 1}, new double[] {9, 9, 0, 0, 1, 1});
        check("Sammlung aus Punkt und Linie: " + mixed.describe(), mixed.getKind() == Geometry.Kind.MIXED
                && mixed.describe().startsWith("Sammlung · 2 Teile")
                && mixed.toWkt().equals("GEOMETRYCOLLECTION (POINT (9 9), LINESTRING (0 0, 1 1))"));
        Geometry empty = geo(2001, 8307, null, null, null);
        check("Geometrie ohne Punkt und Ordinaten ist leer, kein Fehler", empty != null && empty.isEmpty()
                && empty.describe().startsWith("Leere Geometrie"));
        Geometry broken = geo(2002, null, null, new int[] {7, 2, 1}, new double[] {0, 0, 1, 1});
        check("Verweis hinter das Ende der Ordinaten bricht nicht ab", broken != null && broken.isEmpty());
        check("Kein Struct, kein Ergebnis; Typname wird erkannt", SdoDecoder.decode("x") == null
                && SdoDecoder.decode(null) == null && SdoDecoder.isGeometryType("MDSYS.SDO_GEOMETRY")
                && SdoDecoder.isGeometryType("sdo_geometry") && !SdoDecoder.isGeometryType("VARCHAR2")
                && !SdoDecoder.isGeometryType(null));
    }

    // ------------------------------------------------------------------ Zellen und Cursor

    private static final class Rec implements RunListener {
        final List<ResultCursor> cursors = new ArrayList<ResultCursor>();
        boolean finished;

        @Override
        public void statementStarted(SqlStatement s, int index, int total) { }

        @Override
        public void message(Tone tone, String text) { }

        @Override
        public void resultSet(ResultCursor cursor) {
            cursors.add(cursor);
        }

        @Override
        public void statementFailed(SqlStatement s, OraError error) { }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

        @Override
        public void finished(int statements, int errs, long millis, boolean cancelled) {
            finished = true;
        }
    }

    /** Führt eine Abfrage aus und liefert ihr Ergebnis; jeder Aufruf bekommt einen eigenen Besitzer. */
    private static ResultCursor query(final SqlRunner runner, final String sql) throws Exception {
        final Rec rec = new Rec();
        ui(() -> runner.run(new Object(), SqlScriptSplitter.split(sql), false, rec));
        waitFor(() -> rec.finished, 5000);
        return rec.cursors.isEmpty() ? null : rec.cursors.get(0);
    }

    private static SqlRunner runner(FakeDb db) throws Exception {
        ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        OraSession session = mgr.open(profile("DEMO", "demo"), "x".toCharArray());
        return new SqlRunner(session);
    }

    private static void testCells() throws Exception {
        System.out.println("Geometrie-Erkennung im Ergebnis");
        final SqlRunner runner = runner(new FakeDb());
        final ResultCursor lines = query(runner, "SELECT * FROM network_edges");
        Cell cell = lines.getRow(0)[5];
        check("Geometriespalte wird erkannt und gelesen: " + cell.getText(), lines.geometryColumn() == 5
                && cell.getKind() == Cell.Kind.GEOMETRY && cell.getGeometry() != null
                && cell.getGeometry().getKind() == Geometry.Kind.LINE && cell.getGeometry().getSrid() == 8307
                && cell.getText().equals("Linie · 3 Punkte · SRID 8307") && lines.getRow(0)[1].getGeometry() == null);
        ResultCursor nodes = query(runner, "SELECT * FROM network_nodes");
        check("Punkte: " + nodes.getRow(1)[5].getText(), nodes.getRow(1)[5].getText().equals("Punkt (10.82, 54.01) · SRID 8307"));
        ResultCursor gaps = query(runner, "SELECT * FROM ohne_geom");
        check("Zeile ohne Geometrie bleibt NULL", !gaps.getRow(0)[5].isNull() && gaps.getRow(1)[5].isNull());
        final ResultCursor users = query(runner, "SELECT username FROM all_users");
        check("Ergebnis ohne Geometriespalte: keine erkannt", users.geometryColumn() == -1);

        final ResultCursor big = query(runner, "SELECT * FROM gen_450");
        final int[] calls = new int[2];
        ui(() -> {
            for (int i = 0; i < 2; i++) {
                final int k = i;
                big.addListener(new ResultCursor.Listener() {
                    @Override
                    public void rowsAdded(int firstRow, int lastRow) {
                        calls[k]++;
                    }

                    @Override
                    public void stateChanged() { }
                });
            }
            runner.fetchMore(big, 200);
        });
        check("Zwei Zuhörer am selben Ergebnis erfahren beide vom Nachladen", waitFor(() -> big.getRowCount() == 400, 4000)
                && calls[0] == 1 && calls[1] == 1);
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Ebenen

    private static void testModel() throws Exception {
        System.out.println("Ebenen");
        final SqlRunner runner = runner(new FakeDb());
        final ResultCursor edges = query(runner, "SELECT * FROM network_edges");
        final ResultCursor edges2 = query(runner, "SELECT * FROM network_edges WHERE 1 = 1");
        final ResultCursor nodes = query(runner, "SELECT * FROM network_nodes");
        final ResultCursor utm = query(runner, "SELECT * FROM utm_linien");
        final ResultCursor local = query(runner, "SELECT * FROM lokal_punkte");
        final ResultCursor gaps = query(runner, "SELECT * FROM ohne_geom");
        final ResultCursor users = query(runner, "SELECT username FROM all_users");
        final ResultCursor big = query(runner, "SELECT * FROM gen_450");
        final MapModel model = new MapModel();
        final int[] events = new int[2];
        final MapLayer[] big1 = new MapLayer[1];
        ui(() -> {
            model.addListener(new MapModel.Listener() {
                @Override
                public void layersChanged() {
                    events[0]++;
                }

                @Override
                public void selectionChanged(MapLayer layer, int row, Object source) {
                    events[1]++;
                }
            });
            check("Ergebnis ohne Geometriespalte ergibt keine Ebene", model.show("x", "x", users) == null
                    && model.show("x", "x", null) == null && model.getLayers().isEmpty());
            MapLayer l = model.show("SQL 1", "SQL 1", edges);
            check("Ebene aus einem Ergebnis: drei Linien in Länge/Breite", l != null && l.getFeatureCount() == 3
                    && l.getRowCount() == 3 && l.isSpaceKnown() && l.isGeodetic() && l.getSrid() == 8307
                    && Math.abs(l.getMinX() - 10.804) < 1e-9 && Math.abs(l.getMaxX() - 10.816) < 1e-9
                    && model.getLeader() == l && model.isGeodetic() && events[0] == 1);
            check("Breite steht in Mercator, die Länge bleibt", l.getMinY() > 54.0 && l.getMinY() != 54.002
                    && Math.abs(l.getFeature(0).getGeometry().getMinY() - 54.002) < 1e-9);
            check("Dasselbe Ergebnis noch einmal ergibt keine zweite Ebene", model.show("SQL 1", "SQL 1", edges) == l
                    && model.getLayers().size() == 1);
            Color first = l.getColor();
            model.setVisible(l, false);
            MapLayer again = model.show("SQL 1", "SQL 1", edges2);
            check("Neues Ergebnis derselben Quelle ersetzt die Ebene, Farbe und Sichtbarkeit bleiben",
                    again != l && model.getLayers().size() == 1 && again.getColor().equals(first) && !again.isVisible()
                    && model.layerOf(edges) == null && model.layerOf(edges2) == again);
            model.setVisible(again, true);
            MapLayer n = model.show("DEMO.NETWORK_NODES", "DEMO.NETWORK_NODES", nodes);
            check("Zweite Quelle: eigene Ebene, andere Farbe, liegt oben", model.getLayers().size() == 2
                    && model.getLayers().get(1) == n && !n.getColor().equals(first) && model.fits(n));
            MapLayer u = model.show("SQL 2", "SQL 2", utm);
            MapLayer lo = model.show("SQL 3", "SQL 3", local);
            check("Ebenes System passt nicht auf die Gradkarte und wird nicht umgerechnet", !u.isGeodetic()
                    && u.getSrid() == 25832 && !model.fits(u) && !lo.isGeodetic() && lo.getSrid() == 0 && !model.fits(lo)
                    && model.fits(again));
            model.remove(again);
            model.remove(n);
            check("Ohne die Grad-Ebenen bestimmt die unterste übrige die Karte", model.getLeader() == u
                    && !model.isGeodetic() && model.fits(u) && !model.fits(lo) && u.getMinY() == 5980050.0);
            MapLayer g = model.show("SQL 4", "SQL 4", gaps);
            check("Zeilen ohne Geometrie zählen als Zeile, nicht als Geometrie", g.getRowCount() == 3
                    && g.getFeatureCount() == 2 && g.getFeature(1) == null && g.getFeature(0) != null);
            model.select(u, 1, "test");
            model.select(u, 1, "test");
            check("Auswahl wird einmal gemeldet; Entfernen der Ebene hebt sie auf", events[1] == 1
                    && model.getSelectedLayer() == u && model.getSelectedRow() == 1);
            model.remove(u);
            check("Nach dem Entfernen ist nichts gewählt", model.getSelectedLayer() == null && model.getSelectedRow() == -1
                    && events[1] == 2);
            model.clear();
            check("Leeren räumt alle Ebenen ab", model.getLayers().isEmpty() && model.getLeader() == null);
            big1[0] = model.show("SQL 5", "SQL 5", big);
            check("Großes Ergebnis: die Ebene zeigt die geladenen 200 Zeilen", big1[0].getFeatureCount() == 200);
            runner.fetchMore(big, 200);
        });
        final int before = events[0];
        check("Nachladen im Grid lässt die Ebene mitwachsen", waitFor(() -> big1[0].getFeatureCount() == 400, 4000)
                && events[0] > before);
        ui(() -> {
            model.remove(big1[0]);
            runner.fetchMore(big, 200);
        });
        check("Eine entfernte Ebene hört dem Ergebnis nicht mehr zu", waitFor(() -> big.getRowCount() == 450, 4000)
                && big1[0].getFeatureCount() == 400);
        check("Mercator hin und zurück ergibt wieder die Breite", Math.abs(inverse(54.0) - 54.0) < 1e-9
                && Math.abs(inverse(-33.5) + 33.5) < 1e-9);
        runner.shutdown();
    }

    private static double inverse(double lat) throws Exception {
        java.lang.reflect.Method m = MapLayer.class.getDeclaredMethod("mercator", double.class);
        java.lang.reflect.Method i = MapLayer.class.getDeclaredMethod("inverseMercator", double.class);
        m.setAccessible(true);
        i.setAccessible(true);
        return (Double) i.invoke(null, m.invoke(null, lat));
    }

    // ------------------------------------------------------------------ Kartenfläche

    private static BufferedImage paint(MapCanvas canvas) {
        BufferedImage img = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        canvas.paint(g);
        g.dispose();
        return img;
    }

    private static boolean inside(MapCanvas c, Point p) {
        return p != null && p.x > 10 && p.y > 10 && p.x < c.getWidth() - 10 && p.y < c.getHeight() - 10;
    }

    private static void testCanvas() throws Exception {
        System.out.println("Kartenfläche");
        final SqlRunner runner = runner(new FakeDb());
        final ResultCursor edges = query(runner, "SELECT * FROM network_edges");
        final ResultCursor nodes = query(runner, "SELECT * FROM network_nodes");
        final ResultCursor areas = query(runner, "SELECT * FROM flaechen");
        final ResultCursor utm = query(runner, "SELECT * FROM utm_linien");
        ui(() -> {
            MapModel model = new MapModel();
            MapView view = new MapView(model);
            MapCanvas canvas = view.getCanvas();
            canvas.setSize(640, 420);
            BufferedImage blank = paint(canvas);
            check("Leere Karte zeichnet ihren Hinweis", blank != null && canvas.hit(100, 100) == null
                    && view.getInfoText().trim().isEmpty());
            MapLayer l = model.show("SQL 1", "SQL 1", edges);
            canvas.fit();
            BufferedImage img = paint(canvas);
            Point p0 = canvas.screenPointOf(l, 0);
            Point p2 = canvas.screenPointOf(l, 2);
            check("„Alles zeigen“ holt alle Geometrien ins Bild: " + p0 + " " + p2, inside(canvas, p0) && inside(canvas, p2)
                    && p2.x - p0.x > 200);
            int line = img.getRGB(p0.x, p0.y) & 0xFFFFFF;
            int corner = img.getRGB(3, canvas.getHeight() / 2) & 0xFFFFFF;
            check("Die Linie ist in der Ebenenfarbe gezeichnet", line != corner
                    && Math.abs(((line >> 16) & 0xFF) - l.getColor().getRed()) < 60
                    && Math.abs((line & 0xFF) - l.getColor().getBlue()) < 60);
            Object[] h = canvas.hit(p2.x, p2.y);
            check("Treffer auf der Linie nennt Ebene und Zeile; daneben nichts", h != null && h[0] == l
                    && ((Integer) h[1]).intValue() == 2 && canvas.hit(p2.x, p2.y + 3) != null
                    && canvas.hit(p2.x, p2.y + 40) == null);
            canvas.click(p2.x, p2.y);
            check("Klick wählt die Geometrie", model.getSelectedLayer() == l && model.getSelectedRow() == 2);
            BufferedImage sel = paint(canvas);
            check("Die gewählte Linie wird hell hervorgehoben", (sel.getRGB(p2.x, p2.y) & 0xFFFFFF) != (img.getRGB(p2.x, p2.y) & 0xFFFFFF)
                    && ((sel.getRGB(p2.x, p2.y) >> 8) & 0xFF) > 200);
            canvas.click(p2.x, p2.y + 60);
            check("Klick ins Leere hebt die Auswahl auf", model.getSelectedLayer() == null);
            check("Koordinaten unter der Maus in Grad: " + canvasText(canvas, p0),
                    canvasText(canvas, p0).matches("10\\.80\\d+° O, 54\\.00\\d+° N")
                    && view.getInfoText().equals("Länge/Breite (SRID 8307), Mercator"));

            MapLayer n = model.show("DEMO.NETWORK_NODES", "DEMO.NETWORK_NODES", nodes);
            MapLayer f = model.show("DEMO.FLAECHEN", "DEMO.FLAECHEN", areas);
            canvas.fit();
            paint(canvas);
            Point node = canvas.screenPointOf(n, 1);
            Object[] hn = canvas.hit(node.x + 2, node.y - 2);
            check("Punkt wird auch knapp daneben getroffen", hn != null && hn[0] == n && ((Integer) hn[1]).intValue() == 1);
            Point mid = canvas.screenPointOf(f, 2);
            Point ring = canvas.screenPointOf(f, 1);
            Object[] inHole = canvas.hit(mid.x, mid.y);
            Object[] inArea = canvas.hit(ring.x, ring.y);
            check("Fläche wird im Inneren getroffen, im Loch nicht", inArea != null && inArea[0] == f
                    && ((Integer) inArea[1]).intValue() == 1 && inHole == null);
            double s0 = canvas.getScale();
            double cx0 = canvas.getCenterX();
            canvas.dispatchEvent(new java.awt.event.MouseWheelEvent(canvas, java.awt.event.MouseEvent.MOUSE_WHEEL,
                    System.currentTimeMillis(), 0, node.x, node.y, 0, false,
                    java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2));
            Point after = canvas.screenPointOf(n, 1);
            check("Mausrad zoomt um die Mausposition", canvas.getScale() > s0 * 1.5 && Math.abs(after.x - node.x) <= 1
                    && Math.abs(after.y - node.y) <= 1 && canvas.getCenterX() != cx0);
            canvas.dispatchEvent(new java.awt.event.MouseEvent(canvas, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, after.x, after.y, 0, false));
            List<String> tip = canvas.hoverLines();
            check("Hinweisfeld nennt Ebene, Zeile und Spaltenwerte: " + tip, tip.size() >= 3
                    && tip.get(0).equals("DEMO.NETWORK_NODES · Zeile 2") && tip.get(1).startsWith("ID  2")
                    && !tip.toString().contains("GEOMETRY"));
            paint(canvas);
            model.select(n, 2, "grid");
            canvas.zoomToSelection();
            Point z = canvas.screenPointOf(n, 2);
            check("„Zur Auswahl“ stellt die Geometrie in die Mitte", Math.abs(z.x - 320) <= 1 && Math.abs(z.y - 210) <= 1);
            model.select(n, 0, "grid");
            Point moved = canvas.screenPointOf(n, 0);
            check("Auswahl von außen außerhalb des Ausschnitts schiebt die Karte hin", inside(canvas, moved));
            paint(canvas);

            LayerList list = view.getLayerList();
            list.setSize(640, list.getPreferredSize().height);
            // seit Phase 19 steht zuunterst noch die Zeile des Kachelhintergrunds
            check("Ebenenliste: eine Zeile je Ebene, Zustand in Worten", list.getPreferredSize().height == 4 * 28
                    && list.stateText(n).equals("3 Geometrien") && list.stateText(l).equals("3 Geometrien"));
            BufferedImage li = new BufferedImage(640, 84, BufferedImage.TYPE_INT_ARGB);
            Graphics2D lg = li.createGraphics();
            list.paint(lg);
            lg.dispose();
            list.press(18, 14, 1);
            check("Kästchen blendet die oberste Ebene aus", !f.isVisible() && n.isVisible()
                    && canvas.hit(ring.x, ring.y) == null);
            list.press(18, 14, 1);
            final MapLayer[] zoomed = new MapLayer[1];
            list.setZoom(x -> zoomed[0] = x);
            list.press(200, 28 + 14, 2);
            check("Doppelklick auf eine Zeile zoomt auf diese Ebene", f.isVisible() && zoomed[0] == n);
            list.press(640 - 10, 14, 1);
            check("Kreuz entfernt die Ebene", model.getLayers().size() == 2 && model.find("DEMO.FLAECHEN") == null);

            MapLayer u = model.show("SQL 2", "SQL 2", utm);
            check("Nicht passende Ebene: die Liste nennt den Grund",
                    list.stateText(u).equals("nicht dargestellt: eben (SRID 25832), Karte ist Länge/Breite (SRID 8307)"));
            model.remove(l);
            model.remove(n);
            canvas.fit();
            paint(canvas);
            Point up = canvas.screenPointOf(u, 0);
            check("Ebene Karte: eben gezeichnet, Koordinaten als x und y: " + canvasText(canvas, up), inside(canvas, up)
                    && canvas.hit(up.x, up.y) != null && canvasText(canvas, up).startsWith("x 6001")
                    && view.getInfoText().equals("eben (SRID 25832)"));
        });
        runner.shutdown();
    }

    /** Koordinatentext an einem Bildpunkt, über die Mausbewegung wie im Betrieb. */
    private static String canvasText(MapCanvas canvas, Point p) {
        final String[] got = new String[1];
        canvas.setInfo(t -> got[0] = t);
        canvas.dispatchEvent(new java.awt.event.MouseEvent(canvas, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, p.x, p.y, 0, false));
        return got[0];
    }

    // ------------------------------------------------------------------ Kopplung Grid und Karte

    private static void testCoupling() throws Exception {
        System.out.println("Gekoppelte Auswahl");
        final SqlRunner runner = runner(new FakeDb());
        final ResultCursor edges = query(runner, "SELECT * FROM network_edges");
        final ResultCursor edges2 = query(runner, "SELECT * FROM network_edges WHERE 2 = 2");
        final ResultCursor users = query(runner, "SELECT username FROM all_users");
        final ResultCursor nodes = query(runner, "SELECT * FROM network_nodes");
        ui(() -> {
            MapModel model = new MapModel();
            MapView view = new MapView(model);
            MapCanvas canvas = view.getCanvas();
            canvas.setSize(640, 420);
            final List<String> said = new ArrayList<String>();
            final int[] opened = new int[1];
            MapLink link = new MapLink(view, new MapLink.Host() {
                @Override
                public void showMap() {
                    opened[0]++;
                }

                @Override
                public void status(String text) {
                    said.add(text);
                }
            });
            ResultGrid grid = new ResultGrid();
            grid.setSize(700, 300);
            final String[] name = {"SQL 1"};
            FButton button = link.attach(grid, () -> name[0]);
            check("Ohne Ergebnis kein Knopf „Karte“", !button.isVisible());
            grid.showResult(users);
            boolean hidden = !button.isVisible();
            grid.showResult(edges);
            check("Knopf „Karte“ erscheint nur bei einem Ergebnis mit Geometriespalte", hidden && button.isVisible()
                    && model.getLayers().isEmpty());
            check("Ergebnis ohne Geometrie: Hinweis statt Ebene", link.show(users, "SQL 9") == null
                    && said.get(said.size() - 1).contains("keine Geometriespalte") && opened[0] == 0);
            button.doClick();
            MapLayer l = model.find("SQL 1");
            check("Knopf legt das Ergebnis als Ebene auf die Karte und öffnet sie", l != null && l.getCursor() == edges
                    && opened[0] == 1 && said.get(said.size() - 1).equals("SQL 1 auf der Karte: 3 Geometrien"));
            BufferedImage img = new BufferedImage(640, 420, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            canvas.paint(g);
            g.dispose();

            grid.selectRow(1);
            check("Zeile im Grid wählen wählt die Geometrie", model.getSelectedLayer() == l && model.getSelectedRow() == 1);
            Point p = canvas.screenPointOf(l, 2);
            canvas.click(p.x, p.y);
            check("Klick auf die Geometrie wählt die Zeile im Grid", grid.getSelectedRow() == 2
                    && grid.getTable().isRowSelected(2) && !grid.getTable().isRowSelected(1)
                    && model.getSelectedRow() == 2);
            canvas.click(p.x, p.y + 80);
            check("Klick ins Leere hebt auch die Auswahl im Grid auf", grid.getTable().getSelectedRowCount() == 0
                    && model.getSelectedLayer() == null);

            grid.showResult(edges2);
            MapLayer l2 = model.find("SQL 1");
            check("Neue Ausführung derselben Quelle ersetzt die Ebene von selbst", l2 != null && l2 != l
                    && l2.getCursor() == edges2 && model.getLayers().size() == 1 && l2.getColor().equals(l.getColor()));
            name[0] = "SQL 2";
            grid.showResult(nodes);
            check("Eine andere Quelle kommt nicht ungefragt auf die Karte", model.getLayers().size() == 1);
            grid.selectRow(0);
            check("Zeigt das Grid ein Ergebnis ohne Ebene, bleibt die Karte unberührt", model.getSelectedLayer() == null);
            grid.showResult(null);
            link.request("SQL 2");
            grid.showResult(nodes);
            check("Vorgemerkte Quelle kommt mit ihrem nächsten Ergebnis auf die Karte", model.find("SQL 2") != null
                    && model.getLayers().size() == 2 && opened[0] == 2);
            link.detach(grid);
            grid.selectRow(2);
            check("Abgemeldetes Grid steuert die Karte nicht mehr; die Ebene bleibt", model.getSelectedLayer() == null
                    && model.find("SQL 2") != null);
        });
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw4-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final File sf = new File(home, "mw4.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1300, 820));
            w[0].show();
            check("Kartenbefehle sind registriert, F7 und Alt+5 ohne Tastenkonflikt",
                    w[0].getBefehle().finde("map.add") != null && "F7".equals(w[0].getBefehle().finde("map.add").taste)
                    && w[0].getBefehle().finde("view.map") != null && w[0].getBefehle().finde("map.clear") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
            check("Die Karte ist anfangs zu", !w[0].getDock().isOpen(MainWindow.VIEW_MAP));
        });
        mgr.open(demo, "x".toCharArray());
        final MapModel model = w[0].getMapView().getModel();
        final MapCanvas canvas = w[0].getMapView().getCanvas();
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].getBefehle().finde("map.add").ausfuehren();
            check("F7 ohne Ergebnis: Hinweis, keine Karte", !w[0].getDock().isOpen(MainWindow.VIEW_MAP)
                    && w[0].getStatusBar().getMessage().startsWith("Kein Ergebnis"));
            w[0].insertText("SELECT * FROM network_edges;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        final ResultGrid grid = w[0].getSheets().getResultView();
        check("Abfrage mit Geometriespalte läuft", waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 3, 4000));
        final String sheet = w[0].getSheets().getActive().getName();
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        check("F7 öffnet die Karte rechts und legt das Ergebnis als Ebene „" + sheet + "“ darauf", waitFor(
                () -> w[0].getDock().isOpen(MainWindow.VIEW_MAP) && model.find(sheet) != null, 4000)
                && w[0].getDock().getZoneOf(MainWindow.VIEW_MAP) == DockZone.RIGHT
                && model.find(sheet).getFeatureCount() == 3
                && w[0].getStatusBar().getMessage().equals(sheet + " auf der Karte: 3 Geometrien"));
        check("Die Karte hat neben Editor und Grid Platz bekommen", waitFor(() -> canvas.getWidth() > 300
                && canvas.getHeight() > 300 && inside(canvas, canvas.screenPointOf(model.find(sheet), 2)), 4000));
        ui(() -> grid.selectRow(1));
        check("Zeile im Ergebnis-Grid wählt die Geometrie auf der Karte", model.getSelectedLayer() == model.find(sheet)
                && model.getSelectedRow() == 1);
        ui(() -> {
            Point p = canvas.screenPointOf(model.find(sheet), 0);
            canvas.click(p.x, p.y);
        });
        check("Klick auf der Karte wählt die Zeile im Ergebnis-Grid", grid.getSelectedRow() == 0);

        final ConnectionsView tree = w[0].getConnectionsView();
        ui(() -> tree.expand(id, "Tabellen"));
        waitFor(() -> tree.childLabels(id, "Tabellen").size() == 3, 4000);
        ui(() -> w[0].showOnMap(tree.find(id, "Tabellen", "NETWORK_NODES")));
        check("„Auf Karte zeigen“ im Baum öffnet die Daten der Tabelle und legt sie als Ebene dazu", waitFor(
                () -> model.find("DEMO.NETWORK_NODES") != null && model.find("DEMO.NETWORK_NODES").getFeatureCount() == 3,
                4000) && model.getLayers().size() == 2 && w[0].getObjects().getActive() != null
                && w[0].getObjects().getActive().getCurrentResult() != null);
        check("Die Karte zeigt nach dem Hinzufügen beide Ebenen", waitFor(() -> {
            Point p = canvas.screenPointOf(model.find("DEMO.NETWORK_NODES"), 2);
            Object[] h = inside(canvas, p) ? canvas.hit(p.x, p.y) : null;
            return h != null && h[0] == model.find("DEMO.NETWORK_NODES");
        }, 4000));
        ui(() -> {
            Point p = canvas.screenPointOf(model.find("DEMO.NETWORK_NODES"), 2);
            canvas.click(p.x, p.y);
        });
        final ResultGrid dataGrid = w[0].getObjects().getActive().getCurrentGrid();
        check("Klick auf einen Punkt wählt die Zeile im Daten-Grid der Objektansicht; das Worksheet-Grid gibt seine ab",
                model.getSelectedLayer() == model.find("DEMO.NETWORK_NODES") && dataGrid != null
                && dataGrid.getSelectedRow() == 2 && grid.getSelectedRow() == -1);
        ui(() -> {
            w[0].getBefehle().finde("map.clear").ausfuehren();
            check("„Karte leeren“ räumt die Ebenen ab", model.getLayers().isEmpty());
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        check("Offene Karte und ihre Zone werden gemerkt", saved.contains("view.map.open=1")
                && saved.contains("dock.zone.map=RIGHT"));
    }
}
