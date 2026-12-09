package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;

/**
 * Prüft das Lesen von SDO_GEOMETRY mit dem echten Oracle-Treiber. Aufruf mit
 * dem Namen eines gespeicherten Verbindungsprofils (ohne Angabe: das erste),
 * das Passwort wird abgefragt.
 *
 * <p>Der Lauf legt im Schema des Profils die Tabelle {@code ORADEV_CHECK_G4}
 * mit neun Zeilen an und löscht sie am Ende wieder. Ein Profil mit
 * SYSDBA-Rolle wird abgelehnt.</p>
 */
public final class Phase4DbCheck {

    private static int passed;
    private static int failed;

    private Phase4DbCheck() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static final class Rec implements RunListener {
        final StringBuilder out = new StringBuilder();
        final List<ResultCursor> cursors = new ArrayList<ResultCursor>();
        final List<OraError> errors = new ArrayList<OraError>();
        volatile boolean finished;
        volatile boolean cancelled;

        @Override
        public void statementStarted(SqlStatement s, int index, int total) { }

        @Override
        public void message(Tone tone, String text) {
            out.append(tone).append(':').append(text).append('\n');
        }

        @Override
        public void resultSet(ResultCursor cursor) {
            cursors.add(cursor);
        }

        @Override
        public void statementFailed(SqlStatement s, OraError error) {
            errors.add(error);
            out.append("FEHLER:").append(error.getMessage()).append('\n');
        }

        @Override
        public void statementDone(SqlStatement s, boolean ok, long millis, int rows) { }

        @Override
        public void finished(int statements, int errs, long millis, boolean wasCancelled) {
            cancelled = wasCancelled;
            finished = true;
        }
    }

    private static Rec run(SqlRunner r, Object owner, String script, boolean asScript) throws Exception {
        Rec rec = new Rec();
        r.run(owner, SqlScriptSplitter.split(script), asScript, rec);
        await(rec, 60000);
        return rec;
    }

    private static void await(Rec rec, long timeout) throws Exception {
        long end = System.currentTimeMillis() + timeout;
        while (!rec.finished && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() { }
        });
    }

    public static void main(String[] args) throws Exception {
        ProfileStore store = new ProfileStore();
        ConnectionProfile profile = null;
        for (ConnectionProfile p : store.list()) {
            if (args.length == 0 || p.getName().equalsIgnoreCase(args[0])) {
                profile = p;
                break;
            }
        }
        if (profile == null) {
            System.out.println("Kein passendes Verbindungsprofil. Erst in Oracle_Developer eine Verbindung anlegen.");
            System.exit(2);
        }
        if (profile.getRole() != com.dan.oradev.conn.ConnectionRole.DEFAULT) {
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen; der Test legt eine Tabelle an.");
            System.exit(2);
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
            System.exit(2);
        }

        System.out.println("Prüfe gegen " + profile.shortLabel() + " …");
        ConnectionManager mgr = new ConnectionManager();
        OraSession session = mgr.open(profile, pw);
        System.out.println("Verbunden: " + session.describe() + ", Schema " + session.getCurrentSchema());
        final SqlRunner runner = new SqlRunner(session);
        Object owner = new Object();
        try {
            run(runner, owner, "BEGIN EXECUTE IMMEDIATE 'DROP TABLE oradev_check_g4 PURGE'; EXCEPTION WHEN OTHERS THEN NULL; END;\n/", true);
            String g = "MDSYS.SDO_GEOMETRY";
            String e = "MDSYS.SDO_ELEM_INFO_ARRAY";
            String o = "MDSYS.SDO_ORDINATE_ARRAY";
            Rec ddl = run(runner, owner, "CREATE TABLE oradev_check_g4 (id NUMBER PRIMARY KEY, name VARCHAR2(40), geom " + g + ");\n"
                    + "INSERT INTO oradev_check_g4 VALUES (1, 'Punkt', " + g + "(2001, 8307, MDSYS.SDO_POINT_TYPE(10.87, 54, NULL), NULL, NULL));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (2, 'Linie', " + g + "(2002, 8307, NULL, " + e + "(1, 2, 1), "
                    + o + "(10.8, 54, 10.81, 54.01, 10.82, 54)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (3, 'Polygon mit Loch', " + g + "(2003, 8307, NULL, " + e
                    + "(1, 1003, 1, 11, 2003, 1), " + o + "(10.8, 54, 10.9, 54, 10.9, 54.1, 10.8, 54.1, 10.8, 54, "
                    + "10.83, 54.03, 10.83, 54.07, 10.87, 54.07, 10.87, 54.03, 10.83, 54.03)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (4, 'Rechteck', " + g + "(2003, NULL, NULL, " + e + "(1, 1003, 3), "
                    + o + "(1, 2, 5, 8)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (5, 'Kreis', " + g + "(2003, NULL, NULL, " + e + "(1, 1003, 4), "
                    + o + "(2, 0, 0, 2, -2, 0)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (6, 'Punktwolke', " + g + "(2005, 8307, NULL, " + e + "(1, 1, 3), "
                    + o + "(10.8, 54, 10.81, 54.01, 10.82, 54.02)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (7, 'Gerade plus Bogen', " + g + "(2002, NULL, NULL, " + e
                    + "(1, 4, 2, 1, 2, 1, 3, 2, 2), " + o + "(0, 0, 1, 0, 2, 1, 3, 0)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (8, 'Linie 3D', " + g + "(3002, NULL, NULL, " + e + "(1, 2, 1), "
                    + o + "(1, 2, 99, 3, 4, 98)));\n"
                    + "INSERT INTO oradev_check_g4 VALUES (9, 'ohne', NULL);\n", true);
            check("Prüftabelle mit neun Zeilen angelegt" + (ddl.errors.isEmpty() ? "" : ": " + ddl.errors.get(0).firstLine()),
                    ddl.errors.isEmpty());

            Rec sel = run(runner, owner, "SELECT id, name, geom FROM oradev_check_g4 ORDER BY id", false);
            ResultCursor c = sel.cursors.isEmpty() ? null : sel.cursors.get(0);
            check("Abfrage liefert neun Zeilen, die Geometriespalte wird am Typnamen erkannt: "
                    + (c == null ? sel.out.toString().trim() : c.getColumns().get(2).getTypeName()), sel.errors.isEmpty()
                    && c != null && c.getRowCount() == 9 && c.geometryColumn() == 2);
            if (c != null && c.getRowCount() == 9) {
                String[] expect = {
                    "POINT (10.87 54)",
                    "LINESTRING (10.8 54, 10.81 54.01, 10.82 54)",
                    "POLYGON ((10.8 54, 10.9 54, 10.9 54.1, 10.8 54.1, 10.8 54), (10.83 54.03, 10.83 54.07, 10.87 54.07, 10.87 54.03, 10.83 54.03))",
                    "POLYGON ((1 2, 5 2, 5 8, 1 8, 1 2))",
                    null,
                    "MULTIPOINT ((10.8 54), (10.81 54.01), (10.82 54.02))",
                    null,
                    "LINESTRING (1 2, 3 4)"};
                for (int i = 0; i < 8; i++) {
                    Cell cell = c.getRow(i)[2];
                    Geometry geo = cell.getGeometry();
                    String name = c.getRow(i)[1].getText();
                    if (geo == null) {
                        check(name + ": nicht gelesen, Zelle zeigt " + cell.getText(), false);
                        continue;
                    }
                    boolean ok = cell.getKind() == Cell.Kind.GEOMETRY && (expect[i] == null || expect[i].equals(geo.toWkt()));
                    if (i == 4) {
                        ok &= geo.getPointCount() == 73 && Math.abs(geo.getMinX() + 2) < 1e-9 && Math.abs(geo.getMaxY() - 2) < 1e-9;
                    }
                    if (i == 6) {
                        ok &= geo.getKind() == Geometry.Kind.LINE && geo.getParts().size() == 1 && geo.getPointCount() > 6
                                && geo.getMinX() == 0 && geo.getMaxX() == 3 && geo.getMaxY() > 0.99;
                    }
                    ok &= geo.getSrid() == (i < 3 || i == 5 ? 8307 : 0);
                    check(name + ": " + cell.getText() + (expect[i] != null && !expect[i].equals(geo.toWkt())
                            ? " – WKT ist " + geo.toWkt() : ""), ok);
                }
                check("Zeile ohne Geometrie bleibt NULL", c.getRow(8)[2].isNull());
            }

            Rec geoOnly = run(runner, new Object(), "SELECT id, name, geom FROM oradev_check_g4 WHERE id <= 3 ORDER BY id", false);
            MapModel model = new MapModel();
            MapLayer layer = geoOnly.cursors.isEmpty() ? null : model.show("Prüfung", "Prüfung", geoOnly.cursors.get(0));
            check("Kartenebene aus dem Ergebnis: drei Geometrien in Länge/Breite", layer != null
                    && layer.getFeatureCount() == 3 && layer.isGeodetic() && layer.getSrid() == 8307
                    && Math.abs(layer.getMinX() - 10.8) < 1e-9 && Math.abs(layer.getMaxX() - 10.9) < 1e-9);

            Rec buf = run(runner, new Object(), "SELECT MDSYS.SDO_GEOM.SDO_BUFFER(MDSYS.SDO_GEOMETRY(2001, 8307, "
                    + "MDSYS.SDO_POINT_TYPE(10.87, 54, NULL), NULL, NULL), 100, 0.05) AS puffer FROM dual", false);
            Geometry b = buf.cursors.isEmpty() || buf.cursors.get(0).getRowCount() == 0 ? null
                    : buf.cursors.get(0).getRow(0)[0].getGeometry();
            check("Berechnete Geometrie (100-m-Puffer um einen Punkt): "
                    + (b == null ? buf.out.toString().trim() : b.describe()), b != null
                    && b.getKind() == Geometry.Kind.POLYGON && b.getPointCount() >= 8 && b.getSrid() == 8307
                    && b.getMinX() > 10.86 && b.getMaxX() < 10.88 && b.getMinY() > 53.99 && b.getMaxY() < 54.01);
        } finally {
            Rec drop = run(runner, owner, "DROP TABLE oradev_check_g4 PURGE;", true);
            check("Aufgeräumt: Tabelle gelöscht", drop.errors.isEmpty());
            runner.shutdown();
            mgr.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }
}
