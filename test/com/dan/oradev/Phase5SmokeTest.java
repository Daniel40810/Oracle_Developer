package com.dan.oradev;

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
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.MapView;
import com.dan.oradev.spatial.SpatialRequest;
import com.dan.oradev.spatial.SpatialSource;
import com.dan.oradev.spatial.SpatialSql;
import com.dan.oradev.spatial.SpatialTool;
import com.dan.oradev.spatial.SpatialView;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 5 (Spatial-Werkzeuge, Messen, Kontextmenü der Karte).
 * Geprüft wird, welches SQL die Werkzeuge erzeugen und wie es durch
 * Worksheet und Karte läuft; ob Oracle dieses SQL annimmt, prüft
 * {@link Phase5DbCheck}.
 */
public final class Phase5SmokeTest {

    private static int passed;
    private static int failed;

    private Phase5SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test5").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testLiteral();
        testSql();
        testView();
        testMapTools();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Geometrie als SQL-Ausdruck

    private static Geometry geo(int gtype, Integer srid, double[] point, int[] info, double[] ord) throws Exception {
        return SdoDecoder.decode(FakeDb.sdo(gtype, srid, point, info, ord));
    }

    private static void testLiteral() throws Exception {
        System.out.println("Geometrie als SDO_GEOMETRY-Ausdruck");
        check("Punkt", geo(2001, 8307, new double[] {10.87, 54}, null, null).toSdoLiteral()
                .equals("SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.87, 54, NULL), NULL, NULL)"));
        check("Linie ohne SRID", geo(2002, null, null, new int[] {1, 2, 1}, new double[] {1, 2, 3, 4}).toSdoLiteral()
                .equals("SDO_GEOMETRY(2002, NULL, NULL, SDO_ELEM_INFO_ARRAY(1, 2, 1), SDO_ORDINATE_ARRAY(1, 2, 3, 4))"));
        Geometry hole = geo(2003, 8307, null, new int[] {1, 1003, 1, 11, 2003, 1},
                new double[] {0, 0, 10, 0, 10, 10, 0, 10, 0, 0, 3, 3, 3, 7, 7, 7, 7, 3, 3, 3});
        check("Polygon mit Loch: zweiter Ring beginnt an Stelle 11", hole.toSdoLiteral().equals(
                "SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1, 11, 2003, 1), SDO_ORDINATE_ARRAY("
                + "0, 0, 10, 0, 10, 10, 0, 10, 0, 0, 3, 3, 3, 7, 7, 7, 7, 3, 3, 3))"));
        check("Punktwolke", geo(2005, 8307, null, new int[] {1, 1, 3}, new double[] {1, 1, 2, 2, 3, 3}).toSdoLiteral()
                .equals("SDO_GEOMETRY(2005, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1, 3), SDO_ORDINATE_ARRAY(1, 1, 2, 2, 3, 3))"));
        check("Rechteck wird als gewöhnlicher Ring geschrieben", geo(2003, null, null, new int[] {1, 1003, 3},
                new double[] {1, 2, 5, 8}).toSdoLiteral().equals("SDO_GEOMETRY(2003, NULL, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), "
                + "SDO_ORDINATE_ARRAY(1, 2, 5, 2, 5, 8, 1, 8, 1, 2))"));
        check("Multipolygon und Sammlung bekommen ihren Typ", geo(2007, 8307, null, new int[] {1, 1003, 3, 5, 1003, 3},
                new double[] {0, 0, 1, 1, 5, 5, 6, 6}).toSdoLiteral().startsWith("SDO_GEOMETRY(2007, 8307, NULL, "
                + "SDO_ELEM_INFO_ARRAY(1, 1003, 1, 11, 1003, 1)")
                && geo(2004, 8307, null, new int[] {1, 1, 1, 3, 2, 1}, new double[] {9, 9, 0, 0, 1, 1}).toSdoLiteral()
                        .startsWith("SDO_GEOMETRY(2004, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1, 1, 3, 2, 1)"));
        check("Leere Geometrie wird NULL", geo(2001, 8307, null, null, null).toSdoLiteral().equals("NULL"));
    }

    // ------------------------------------------------------------------ SQL der Werkzeuge

    private static SpatialSql.Result build(SpatialTool tool, SpatialRequest r) {
        return SpatialSql.build(tool, r);
    }

    private static boolean oneStatement(String sql, SqlStatement.Kind kind) {
        List<SqlStatement> list = SqlScriptSplitter.split(sql);
        return list.size() == 1 && list.get(0).getKind() == kind;
    }

    private static void testSql() throws Exception {
        System.out.println("SQL der Werkzeuge");
        SpatialSource table = SpatialSource.table("DEMO.NETWORK_EDGES", "DEMO.NETWORK_EDGES", "GEOMETRY", 8307, true);
        SpatialSource query = SpatialSource.query("SQL 1", "SELECT id, geom FROM strassen WHERE tempo = 30;\n", "geom", 25832, false);
        Geometry point = geo(2001, 8307, new double[] {10.87, 54}, null, null);
        String p = "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.87, 54, NULL), NULL, NULL)";

        String extent = build(SpatialTool.EXTENT, new SpatialRequest().source(table)).getSql();
        check("Ausdehnung: " + extent.trim().replace("\n", " "), extent.equals(
                "SELECT SDO_AGGR_MBR(t.GEOMETRY) AS ausdehnung, COUNT(*) AS zeilen,\n"
                + "       COUNT(CASE WHEN t.GEOMETRY IS NOT NULL THEN 1 END) AS geometrien\n  FROM DEMO.NETWORK_EDGES t;\n") && oneStatement(extent, SqlStatement.Kind.QUERY));
        String sub = build(SpatialTool.EXTENT, new SpatialRequest().source(query)).getSql();
        check("Abfrage als Quelle wird Unterabfrage, ohne ihr Semikolon", sub.contains("FROM (\n"
                + "         SELECT id, geom FROM strassen WHERE tempo = 30\n       ) t;") && sub.contains("SDO_AGGR_MBR(t.geom)")
                && oneStatement(sub, SqlStatement.Kind.QUERY));

        String validate = build(SpatialTool.VALIDATE, new SpatialRequest().source(table).tolerance("0,05")).getSql();
        check("Prüfen: Befund vorn, nur ungültige Zeilen, keine ohne Geometrie; Komma in der Toleranz wird Punkt",
                validate.startsWith("SELECT SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.GEOMETRY, 0.05) AS befund, t.*\n")
                && validate.endsWith(" WHERE t.GEOMETRY IS NOT NULL\n"
                + "   AND SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(t.GEOMETRY, 0.05) <> 'TRUE';\n")
                && oneStatement(validate, SqlStatement.Kind.QUERY));
        String measure = build(SpatialTool.MEASURE, new SpatialRequest().source(table)).getSql();
        check("Länge und Fläche hängen hinten an", measure.startsWith("SELECT t.*, SDO_GEOM.SDO_LENGTH(t.GEOMETRY, 0.05) AS laenge, "
                + "SDO_GEOM.SDO_AREA(t.GEOMETRY, 0.05) AS flaeche\n"));

        String transform = build(SpatialTool.TRANSFORM, new SpatialRequest().source(query).targetSrid("8307")).getSql();
        check("Umrechnen: die umgerechnete Geometrie steht als erste Spalte", transform.startsWith(
                "SELECT SDO_CS.TRANSFORM(t.geom, 8307) AS GEOM_8307, t.*\n  FROM (\n"));
        check("Umrechnen ohne Ziel oder ohne Ausgangs-SRID wird abgelehnt",
                build(SpatialTool.TRANSFORM, new SpatialRequest().source(query)).getProblem().startsWith("Ziel-SRID fehlt")
                && build(SpatialTool.TRANSFORM, new SpatialRequest().source(query).targetSrid("abc")).getProblem() != null
                && build(SpatialTool.TRANSFORM, new SpatialRequest().targetSrid("8307").source(
                        SpatialSource.query("SQL 2", "select * from lokal", "G", 0, false))).getProblem().contains("kein SRID"));

        String buffer = build(SpatialTool.BUFFER, new SpatialRequest().source(table).distance("100")).getSql();
        check("Puffer", buffer.equals("SELECT SDO_GEOM.SDO_BUFFER(t.GEOMETRY, 100, 0.05) AS puffer, t.*\n"
                + "  FROM DEMO.NETWORK_EDGES t;\n"));
        check("Puffer ohne Abstand oder mit 0 wird abgelehnt",
                build(SpatialTool.BUFFER, new SpatialRequest().source(table)).getProblem().startsWith("Abstand fehlt")
                && build(SpatialTool.BUFFER, new SpatialRequest().source(table).distance("0")).getProblem() != null
                && build(SpatialTool.BUFFER, new SpatialRequest().source(table).distance("10").tolerance("")).getProblem()
                        .startsWith("Toleranz fehlt"));

        String within = build(SpatialTool.WITHIN, new SpatialRequest().source(table).distance("500").reference(point)).getSql();
        check("Im Umkreis ohne Index: Funktion aus SDO_GEOM, nach Abstand sortiert", within.contains(
                " WHERE SDO_GEOM.WITHIN_DISTANCE(t.GEOMETRY, 500,\n         " + p + ",\n         0.05) = 'TRUE'\n ORDER BY abstand;")
                && within.contains("SDO_GEOM.SDO_DISTANCE(t.GEOMETRY,\n         " + p + ",\n         0.05) AS abstand")
                && !within.contains("SDO_WITHIN_DISTANCE") && oneStatement(within, SqlStatement.Kind.QUERY));
        String withinIdx = build(SpatialTool.WITHIN, new SpatialRequest().source(table).distance("500").reference(point)
                .useIndex(true)).getSql();
        check("Im Umkreis mit Index: Operator", withinIdx.contains(" WHERE SDO_WITHIN_DISTANCE(t.GEOMETRY,\n         " + p
                + ",\n         'distance=500') = 'TRUE'"));
        check("Ohne Bezugsgeometrie gibt es kein SQL, sondern den Grund", build(SpatialTool.WITHIN,
                new SpatialRequest().source(table).distance("500")).getProblem().startsWith("Bezugsgeometrie fehlt")
                && build(SpatialTool.WITHIN, new SpatialRequest().source(table).distance("500")).getSql() == null);
        String mixed = build(SpatialTool.WITHIN, new SpatialRequest().source(query).distance("5").reference(point)).getSql();
        check("Bezug und Quelle in verschiedenen Systemen: Warnung als Kommentar, weiterhin eine Anweisung",
                mixed.startsWith("-- Achtung: Die Bezugsgeometrie hat SRID 8307, die Quelle 25832.\n")
                && oneStatement(mixed, SqlStatement.Kind.QUERY));
        double[] many = new double[2 * 500];
        for (int i = 0; i < 500; i++) {
            many[2 * i] = i;
            many[2 * i + 1] = i % 2;
        }
        check("Zu große Bezugsgeometrie wird abgelehnt statt ein Riesen-SQL zu erzeugen", build(SpatialTool.NEAREST,
                new SpatialRequest().source(table).reference(geo(2002, 8307, null, new int[] {1, 2, 1}, many)))
                .getProblem().contains("500 Punkte"));

        String nearest = build(SpatialTool.NEAREST, new SpatialRequest().source(table).count("3").reference(point)).getSql();
        check("Nächste Nachbarn ohne Index: sortieren und begrenzen", nearest.contains(" WHERE t.GEOMETRY IS NOT NULL\n"
                + " ORDER BY abstand\n FETCH FIRST 3 ROWS ONLY;") && oneStatement(nearest, SqlStatement.Kind.QUERY));
        String nearestIdx = build(SpatialTool.NEAREST, new SpatialRequest().source(table).count("3").reference(point)
                .useIndex(true)).getSql();
        check("Nächste Nachbarn mit Index: SDO_NN mit Abstand", nearestIdx.startsWith("SELECT t.*, SDO_NN_DISTANCE(1) AS abstand\n")
                && nearestIdx.contains("'sdo_num_res=3', 1) = 'TRUE'\n ORDER BY abstand;"));
        check("Anzahl 0 oder Text wird abgelehnt", build(SpatialTool.NEAREST, new SpatialRequest().source(table).count("0")
                .reference(point)).getProblem().startsWith("Anzahl fehlt") && build(SpatialTool.NEAREST,
                new SpatialRequest().source(table).count("viele").reference(point)).getProblem() != null);

        double[] win = {10.8, 54.0, 10.9, 54.1};
        String window = build(SpatialTool.WINDOW, new SpatialRequest().source(table).window(win, 8307)).getSql();
        String ring = "SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), SDO_ORDINATE_ARRAY("
                + "10.8, 54, 10.9, 54, 10.9, 54.1, 10.8, 54.1, 10.8, 54))";
        check("Kartenausschnitt: Fenster als Polygon gegen den Uhrzeigersinn", window.equals("SELECT t.*\n  FROM DEMO.NETWORK_EDGES t\n"
                + " WHERE SDO_GEOM.RELATE(t.GEOMETRY, 'ANYINTERACT',\n         " + ring + ",\n         0.05) = 'TRUE';\n"));
        String windowIdx = build(SpatialTool.WINDOW, new SpatialRequest().source(table).window(win, 8307).useIndex(true)).getSql();
        check("Kartenausschnitt mit Index: SDO_ANYINTERACT", windowIdx.contains(" WHERE SDO_ANYINTERACT(t.GEOMETRY,\n         "
                + ring + ") = 'TRUE';"));
        check("Ohne Karte kein Ausschnitt; fremdes System wird angemerkt", build(SpatialTool.WINDOW,
                new SpatialRequest().source(table)).getProblem().startsWith("Kartenausschnitt fehlt")
                && build(SpatialTool.WINDOW, new SpatialRequest().source(query).window(win, 8307)).getSql()
                        .startsWith("-- Achtung: Der Kartenausschnitt hat SRID 8307, die Quelle 25832.\n"));

        String meta = build(SpatialTool.METADATA, new SpatialRequest().source(table)).getSql();
        check("Metadaten: ein PL/SQL-Block, der Ausdehnung und SRID aus den Daten liest", oneStatement(meta, SqlStatement.Kind.PLSQL)
                && meta.contains("SELECT SDO_AGGR_MBR(t.GEOMETRY), MAX(t.GEOMETRY.sdo_srid)\n    INTO v_mbr, v_srid\n"
                + "    FROM DEMO.NETWORK_EDGES t;")
                && meta.contains("DELETE FROM user_sdo_geom_metadata WHERE table_name = 'NETWORK_EDGES' AND column_name = 'GEOMETRY';")
                && meta.contains("VALUES ('NETWORK_EDGES', 'GEOMETRY', v_dim, v_srid);") && meta.contains("wktext LIKE 'GEOGCS%'")
                && meta.contains("SDO_DIM_ELEMENT('X', -180, 180, 0.05)") && meta.endsWith("END;\n/\n")
                && !meta.toUpperCase().contains("COMMIT;"));
        String index = build(SpatialTool.INDEX, new SpatialRequest().source(table)).getSql();
        check("Index: eine DDL-Anweisung mit dem Indextyp für 21c", oneStatement(index, SqlStatement.Kind.DDL)
                && index.contains("CREATE INDEX NETWORK_EDGES_GEOMETRY_SX ON DEMO.NETWORK_EDGES (GEOMETRY)\n"
                + "  INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2;"));
        String longName = build(SpatialTool.INDEX, new SpatialRequest().source(
                SpatialSource.table("eine_wirklich_sehr_lange_tabelle", "geometrie"))).getSql();
        check("Langer Tabellenname: Indexname bleibt bei 30 Zeichen", longName.contains("CREATE INDEX EINE_WIRKLICH_SEHR_LANGE_TA_SX ON"));
        check("Skripte brauchen eine Tabelle", build(SpatialTool.METADATA, new SpatialRequest().source(query)).getProblem()
                .contains("braucht eine Tabelle") && build(SpatialTool.INDEX, new SpatialRequest().source(query)).getProblem() != null);
        check("Ohne Quelle oder Spalte: Grund statt SQL", build(SpatialTool.EXTENT, new SpatialRequest()).getProblem()
                .startsWith("Quelle fehlt") && build(SpatialTool.EXTENT, new SpatialRequest().source(
                SpatialSource.table("t", ""))).getProblem().equals("Geometriespalte fehlt")
                && build(SpatialTool.EXTENT, new SpatialRequest().source(SpatialSource.table("  ", "g"))).getProblem() != null);
        String quoted = build(SpatialTool.EXTENT, new SpatialRequest().source(SpatialSource.table("t", "Geo Spalte"))).getSql();
        check("Spaltenname mit Leerzeichen wird in Anführungszeichen gesetzt", quoted.contains("SDO_AGGR_MBR(t.\"Geo Spalte\")"));
        int scripts = 0;
        for (SpatialTool t : SpatialTool.values()) {
            scripts += t.isScript() ? 1 : 0;
        }
        check("Zehn Werkzeuge, davon zwei Skripte", SpatialTool.values().length == 10 && scripts == 2
                && SpatialTool.METADATA.isScript() && SpatialTool.INDEX.isScript());
    }

    // ------------------------------------------------------------------ Werkzeugkasten

    private static final class Host implements SpatialView.Host {
        final List<SpatialSource> sources = new ArrayList<SpatialSource>();
        Geometry selected;
        Geometry center;
        double[] window;
        int srid = 8307;
        final List<String> sent = new ArrayList<String>();

        @Override
        public List<SpatialSource> sources() {
            return sources;
        }

        @Override
        public Geometry selectedGeometry() {
            return selected;
        }

        @Override
        public Geometry mapCenter() {
            return center;
        }

        @Override
        public double[] mapWindow() {
            return window;
        }

        @Override
        public int mapSrid() {
            return srid;
        }

        @Override
        public void toWorksheet(String title, String sql, boolean run) {
            sent.add((run ? "RUN " : "TEXT ") + title + "|" + sql);
        }
    }

    private static void testView() throws Exception {
        System.out.println("Werkzeugkasten");
        final Geometry point = geo(2001, 8307, new double[] {10.87, 54}, null, null);
        final Geometry mid = geo(2001, 8307, new double[] {10.5, 53.5}, null, null);
        ui(() -> {
            Host host = new Host();
            SpatialView v = new SpatialView(host);
            v.setSize(300, 640);
            check("Ohne Ebene: Tabelle von Hand, Grund statt SQL", v.getSql().isEmpty() && v.getProblem().startsWith("Quelle fehlt")
                    && v.getTool() == SpatialTool.EXTENT && !v.isRunEnabled());
            v.setTable("demo.network_edges", "geometry");
            check("Tabelle von Hand: SQL erscheint", v.getSql().contains("FROM demo.network_edges t;")
                    && v.getProblem() == null && v.isRunEnabled() && v.isRunVisible());
            check("Ausdehnung braucht keine weiteren Felder", !v.shows("Abstand") && !v.shows("Toleranz") && !v.shows("Bezug")
                    && !v.shows("Index"));
            v.setTool(SpatialTool.WITHIN);
            check("Im Umkreis zeigt Abstand, Toleranz, Bezug und die Index-Wahl", v.shows("Abstand") && v.shows("Toleranz")
                    && v.shows("Bezug") && v.shows("Index") && !v.shows("Anzahl") && !v.shows("Ziel-SRID")
                    && v.getProblem().startsWith("Abstand fehlt"));
            v.setDistance("250");
            check("Bezug fehlt, solange auf der Karte nichts gewählt ist", v.getProblem().startsWith("Bezugsgeometrie fehlt"));
            host.selected = point;
            v.refresh();
            check("Gewählte Geometrie der Karte wird Bezug", v.getSql().contains("SDO_POINT_TYPE(10.87, 54, NULL)")
                    && v.getSql().contains("WITHIN_DISTANCE(t.geometry, 250,"));
            host.center = mid;
            v.setReferenceCenter(true);
            check("Wahlweise die Kartenmitte", v.getSql().contains("SDO_POINT_TYPE(10.5, 53.5, NULL)"));
            v.setUseIndex(true);
            check("Haken „Spatial-Index nutzen“ stellt auf den Operator um", v.getSql().contains("SDO_WITHIN_DISTANCE(t.geometry,"));
            v.setUseIndex(false);

            host.sources.add(SpatialSource.query("SQL 2", "SELECT * FROM utm WHERE x > 0", "GEOM", 25832, false));
            host.sources.add(SpatialSource.table("DEMO.NETWORK_NODES", "\"DEMO\".\"NETWORK_NODES\"", "GEOMETRY", 8307, true));
            v.reloadSources();
            check("Neue Ebenen stören die Handeingabe nicht", v.getTableText().equals("demo.network_edges"));
            check("Ebene als Quelle füllt Tabelle und Spalte", v.setSource("DEMO.NETWORK_NODES")
                    && v.getTableText().equals("\"DEMO\".\"NETWORK_NODES\"") && v.getColumnText().equals("GEOMETRY")
                    && v.getSql().contains("FROM \"DEMO\".\"NETWORK_NODES\" t"));
            check("Abfrage-Ebene: Unterabfrage, Toleranz für ebene Systeme", v.setSource("SQL 2") && v.getTableText().isEmpty()
                    && v.getSql().contains("SELECT * FROM utm WHERE x > 0\n       ) t") && v.getTolerance().equals("0.005"));
            check("Unbekannte Ebene wird nicht gewählt", !v.setSource("gibt es nicht"));
            v.setTool(SpatialTool.METADATA);
            check("Skript-Werkzeug: kein „Ausführen“, Abfrage als Quelle wird abgelehnt", !v.isRunVisible()
                    && v.getProblem().contains("braucht eine Tabelle") && !v.send(false) && host.sent.isEmpty());
            v.setSource("DEMO.NETWORK_NODES");
            check("Skript geht nur als Text ins Worksheet, auch wenn „ausführen“ verlangt wird", v.send(true)
                    && host.sent.size() == 1 && host.sent.get(0).startsWith("TEXT Metadaten eintragen|-- Trägt")
                    && host.sent.get(0).contains("FROM \"DEMO\".\"NETWORK_NODES\" t;")
                    && host.sent.get(0).contains("table_name = 'NETWORK_NODES'"));
            v.setTool(SpatialTool.BUFFER);
            v.setDistance("50");
            check("Abfrage-Werkzeug wird mit Ausführung übergeben", v.send(true) && host.sent.size() == 2
                    && host.sent.get(1).startsWith("RUN Puffer|SELECT SDO_GEOM.SDO_BUFFER(t.GEOMETRY, 50, "));
            v.setTool(SpatialTool.WINDOW);
            check("Kartenausschnitt fehlt ohne Karte", v.getProblem().startsWith("Kartenausschnitt fehlt"));
            host.window = new double[] {10.8, 54, 10.9, 54.1};
            v.refresh();
            check("Mit Karte steht das Fenster im SQL", v.getSql().contains("SDO_ORDINATE_ARRAY(10.8, 54, 10.9, 54,"));
            v.setTool(SpatialTool.TRANSFORM);
            v.setTargetSrid("25832");
            check("Umrechnen zeigt nur das Ziel-SRID", v.shows("Ziel-SRID") && !v.shows("Toleranz") && !v.shows("Abstand")
                    && v.getSql().startsWith("SELECT SDO_CS.TRANSFORM(t.GEOMETRY, 25832) AS GEOMETRY_25832, t.*"));
            BufferedImage img = new BufferedImage(300, 640, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            v.doLayout();
            v.paint(g);
            g.dispose();
            check("Der Werkzeugkasten lässt sich zeichnen", img.getRGB(5, 5) != 0);
        });
    }

    // ------------------------------------------------------------------ Karte: Ausschnitt, Messen, Rechtsklick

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

    private static ResultCursor query(final SqlRunner runner, final String sql) throws Exception {
        final Rec rec = new Rec();
        ui(() -> runner.run(new Object(), SqlScriptSplitter.split(sql), false, rec));
        waitFor(() -> rec.finished, 5000);
        return rec.cursors.isEmpty() ? null : rec.cursors.get(0);
    }

    private static void paint(MapCanvas canvas) {
        BufferedImage img = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        canvas.paint(g);
        g.dispose();
    }

    private static double haversine(double lon1, double lat1, double lon2, double lat2) {
        double a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(Math.toRadians(lon2 - lon1) / 2), 2);
        return 2 * 6371008.8 * Math.asin(Math.sqrt(a));
    }

    private static void testMapTools() throws Exception {
        System.out.println("Karte: Ausschnitt, Messen, Rechtsklick");
        final FakeDb db = new FakeDb();
        ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        OraSession session = mgr.open(profile("DEMO", "demo"), "x".toCharArray());
        final SqlRunner runner = new SqlRunner(session);
        final ResultCursor nodes = query(runner, "SELECT * FROM network_nodes");
        final ResultCursor utm = query(runner, "SELECT * FROM utm_linien");
        final ResultCursor local = query(runner, "SELECT * FROM lokal_punkte");
        ui(() -> {
            MapModel model = new MapModel();
            MapView view = new MapView(model);
            MapCanvas canvas = view.getCanvas();
            canvas.setSize(640, 420);
            check("Ohne Ebene gibt es weder Ausschnitt noch Mitte", canvas.getWindow() == null && canvas.getCenterPoint() == null);
            final int[] moves = new int[1];
            canvas.setViewListener(() -> moves[0]++);
            MapLayer n = model.show("N", "N", nodes);
            canvas.fit();
            paint(canvas);
            double[] w = canvas.getWindow();
            double[] c = canvas.getCenterPoint();
            check("Ausschnitt in Länge und Breite umschließt die Daten: " + java.util.Arrays.toString(w), w != null
                    && w[0] < 10.81 && w[2] > 10.83 && w[1] < 54.005 && w[3] > 54.015 && w[1] > 53 && w[3] < 55
                    && Math.abs(c[0] - 10.82) < 1e-6 && Math.abs(c[1] - 54.01) < 1e-3 && moves[0] >= 1);

            final List<Object[]> context = new ArrayList<Object[]>();
            canvas.setContextHandler((at, hit) -> context.add(hit));
            Point p0 = canvas.screenPointOf(n, 0);
            Point p2 = canvas.screenPointOf(n, 2);
            canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, p2.x, p2.y, 1,
                    true, MouseEvent.BUTTON3));
            check("Rechtsklick auf eine Geometrie wählt sie und meldet den Treffer", context.size() == 1 && context.get(0) != null
                    && context.get(0)[0] == n && model.getSelectedRow() == 2);
            canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 5, 5, 1,
                    true, MouseEvent.BUTTON3));
            check("Rechtsklick ins Leere meldet keinen Treffer und lässt die Auswahl stehen", context.size() == 2
                    && context.get(1) == null && model.getSelectedRow() == 2);

            model.clearSelection("test");
            canvas.setMeasuring(true);
            canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, p0.x, p0.y, 1,
                    false, MouseEvent.BUTTON1));
            canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, p0.x, p0.y, 1,
                    false, MouseEvent.BUTTON1));
            check("Beim Messen setzt ein Klick einen Messpunkt und wählt nichts", canvas.getMeasurePointCount() == 1
                    && model.getSelectedLayer() == null && canvas.getMeasuredLength() == 0);
            canvas.measureClick(p2.x, p2.y, true);
            double expected = haversine(10.81, 54.005, 10.83, 54.015);
            check("Strecke zwischen zwei Punkten in Metern auf der Kugel: " + Math.round(canvas.getMeasuredLength()) + " m, erwartet "
                    + Math.round(expected) + " m", Math.abs(canvas.getMeasuredLength() - expected) < expected * 0.02
                    && canvas.measureText().startsWith("Strecke 1,") && canvas.measureText().endsWith(" km"));
            paint(canvas);
            canvas.measureClick(p0.x, p0.y, false);
            check("Nach dem Doppelklick beginnt der nächste Klick eine neue Messung", canvas.getMeasurePointCount() == 1);
            canvas.setMeasuring(false);
            check("Ausschalten räumt die Messung ab", !canvas.isMeasuring() && canvas.getMeasurePointCount() == 0);

            MapLayer u = model.show("U", "U", utm);
            MapLayer lo = model.show("L", "L", local);
            LayerList list = view.getLayerList();
            list.setSize(640, list.getPreferredSize().height);
            final List<MapLayer> fixed = new ArrayList<MapLayer>();
            final List<MapLayer> zoomed = new ArrayList<MapLayer>();
            list.setZoom(zoomed::add);
            check("Ohne Umrechnen-Angebot nennt die Liste nur den Grund", !list.stateText(u).contains("Doppelklick"));
            list.setFix(fixed::add);
            check("Nicht dargestellte Ebene mit SRID bietet das Umrechnen an, die ohne SRID nicht",
                    list.stateText(u).endsWith(" · Doppelklick rechnet um") && !list.stateText(lo).contains("Doppelklick"));
            list.press(200, 28 + 14, 2);
            list.press(200, 14, 2);
            list.press(200, 2 * 28 + 14, 2);
            check("Doppelklick: Umrechnen bei der passenden Ebene, sonst Zoom", fixed.equals(Collections.singletonList(u))
                    && zoomed.size() == 2 && zoomed.get(0) == lo && zoomed.get(1) == n);

            model.remove(n);
            model.remove(lo);
            canvas.fit();
            paint(canvas);
            double[] pw = canvas.getWindow();
            check("Ebener Ausschnitt in den Einheiten des Systems", pw != null && pw[0] < 600100 && pw[2] > 600380
                    && pw[1] < 5980050 && pw[3] > 5980170);
            canvas.setMeasuring(true);
            Point a = canvas.screenPointOf(u, 0);
            canvas.measureClick(a.x, a.y, false);
            canvas.measureClick(a.x + 100, a.y, true);
            check("Ebene Strecke: Pixel durch Maßstab, ohne Meter-Angabe", Math.abs(canvas.getMeasuredLength()
                    - 100 / canvas.getScale()) < 1e-6 && canvas.measureText().endsWith("(Einheiten des Systems)"));
        });
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager mgr = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw5-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final String id = demo.getId();
        final File sf = new File(home, "mw5.properties");
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1300, 820));
            w[0].show();
            int tools = 0;
            for (SpatialTool t : SpatialTool.values()) {
                tools += w[0].getBefehle().finde("spatial." + t.name().toLowerCase()) != null ? 1 : 0;
            }
            check("Zehn Werkzeug-Befehle, „Messen“ und die Ansicht sind registriert, ohne Tastenkonflikt", tools == 10
                    && w[0].getBefehle().finde("map.measure") != null && w[0].getBefehle().finde("view.spatial") != null
                    && w[0].getBefehle().tastenFehler().isEmpty());
        });
        mgr.open(demo, "x".toCharArray());
        final SpatialView sv = w[0].getSpatialView();
        final MapModel model = w[0].getMapView().getModel();
        final MapCanvas canvas = w[0].getMapView().getCanvas();
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM network_edges;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> w[0].getSheets().getResultView().getResult() != null, 4000);
        final String first = w[0].getSheets().getActive().getName();
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        waitFor(() -> model.find(first) != null && canvas.getWidth() > 200 && canvas.getWindow() != null, 4000);
        ui(() -> w[0].getBefehle().finde("spatial.buffer").ausfuehren());
        check("Werkzeug-Befehl öffnet den Werkzeugkasten links mit dem Werkzeug", w[0].getDock().isOpen(MainWindow.VIEW_SPATIAL)
                && w[0].getDock().getZoneOf(MainWindow.VIEW_SPATIAL) == DockZone.LEFT && sv.getTool() == SpatialTool.BUFFER);
        check("Die Ebene aus „SELECT * FROM tabelle“ gilt als Tabelle mit ihrer Geometriespalte", sv.getTableText().equals("network_edges")
                && sv.getColumnText().equals("GEOMETRY") && sv.getProblem().startsWith("Abstand fehlt"));
        final int sheetsBefore = w[0].getSheets().getWorksheets().size();
        final int executed = db.executed.size();
        ui(() -> {
            sv.setDistance("100");
            sv.send(true);
        });
        check("„Ausführen“: neues Worksheet mit dem SQL, ausgeführt, Ergebnis als eigene Ebene auf der Karte", waitFor(
                () -> model.getLayers().size() == 2, 4000) && w[0].getSheets().getWorksheets().size() == sheetsBefore + 1
                && db.executed.get(executed).equals("SELECT SDO_GEOM.SDO_BUFFER(t.GEOMETRY, 100, 0.05) AS puffer, t.*\n"
                + "  FROM network_edges t")
                && w[0].getSheets().getActive().getEditor().getText().startsWith("SELECT SDO_GEOM.SDO_BUFFER("));
        final int executed2 = db.executed.size();
        ui(() -> {
            w[0].openTool(SpatialTool.INDEX);
            sv.setSource(first);
            sv.send(true);
        });
        Thread.sleep(300);
        check("Skript-Werkzeug: SQL steht im neuen Worksheet, ausgeführt wird nichts", db.executed.size() == executed2
                && w[0].getSheets().getActive().getEditor().getText().contains("INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2;")
                && w[0].getStatusBar().getMessage().startsWith("Spatial-Index anlegen: SQL steht in "));

        ui(() -> {
            w[0].openTool(SpatialTool.WINDOW);
            sv.setSource(first);
        });
        final String win1 = sv.getSql();
        check("Kartenausschnitt kommt aus der offenen Karte, im SRID der Karte", win1.contains("SDO_GEOMETRY(2003, 8307, NULL,")
                && win1.contains("'ANYINTERACT'"));
        ui(() -> {
            w[0].openView(MainWindow.VIEW_SPATIAL);
            Point p = canvas.screenPointOf(model.find(first), 1);
            canvas.dispatchEvent(new java.awt.event.MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
                    p.x, p.y, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2));
        });
        check("Zoomen der Karte zieht das Fenster im SQL nach", waitFor(() -> !sv.getSql().equals(win1)
                && sv.getSql().contains("SDO_GEOMETRY(2003, 8307"), 3000));

        ui(() -> {
            w[0].openTool(SpatialTool.NEAREST);
            sv.setSource(first);
            Point p = canvas.screenPointOf(model.find(first), 0);
            canvas.click(p.x, p.y);
        });
        check("Auf der Karte gewählte Geometrie wird sofort Bezug des Werkzeugs", sv.getProblem() == null
                && sv.getSql().contains("SDO_GEOMETRY(2002, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 2, 1), SDO_ORDINATE_ARRAY("
                + "10.804, 54.002, 10.806, 54.003, 10.808, 54.002))") && sv.getSql().contains("FETCH FIRST 5 ROWS ONLY"));

        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM utm_linien WHERE 1 = 1;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        final String utmSheet = w[0].getSheets().getActive().getName();
        waitFor(() -> w[0].getSheets().getResultView().getResult() != null
                && w[0].getSheets().getResultView().getResult().getStatement().getText().contains("utm_linien"), 4000);
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        final LayerList list = w[0].getMapView().getLayerList();
        check("Ebene in anderem System: Status und Liste bieten das Umrechnen an", waitFor(() -> model.find(utmSheet) != null, 4000)
                && !model.fits(model.find(utmSheet)) && list.stateText(model.find(utmSheet)).endsWith("Doppelklick rechnet um"));
        ui(() -> list.press(200, 14, 2));
        check("Doppelklick öffnet „Umrechnen“ mit dieser Ebene und dem SRID der Karte", sv.getTool() == SpatialTool.TRANSFORM
                && sv.getProblem() == null && sv.getSql().startsWith("SELECT SDO_CS.TRANSFORM(t.GEOMETRY, 8307) AS GEOMETRY_8307, t.*\n"
                + "  FROM (\n         SELECT * FROM utm_linien WHERE 1 = 1\n       ) t;"));

        final ConnectionsView tree = w[0].getConnectionsView();
        ui(() -> tree.expand(id, "Tabellen"));
        waitFor(() -> tree.childLabels(id, "Tabellen").size() == 3, 4000);
        ui(() -> {
            w[0].openTool(SpatialTool.EXTENT);
            w[0].spatialTools(tree.find(id, "Tabellen", "NETWORK_NODES"));
        });
        check("„Spatial-Werkzeuge …“ im Baum trägt die Tabelle ein und holt die Geometriespalte aus dem Katalog", waitFor(
                () -> sv.getColumnText().equals("GEOMETRY"), 4000) && sv.getTableText().equals("DEMO.NETWORK_NODES")
                && sv.getSql().contains("FROM DEMO.NETWORK_NODES t;"));

        ui(() -> {
            w[0].getBefehle().finde("map.measure").ausfuehren();
            check("Befehl „Messen“ schaltet das Messen ein", canvas.isMeasuring());
            w[0].getBefehle().finde("map.measure").ausfuehren();
            check("und wieder aus", !canvas.isMeasuring());
            w[0].shutdown();
        });
        String saved = new String(Files.readAllBytes(sf.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        check("Offener Werkzeugkasten wird gemerkt", saved.contains("view.spatial.open=1") && saved.contains("dock.zone.spatial=LEFT"));
    }
}
