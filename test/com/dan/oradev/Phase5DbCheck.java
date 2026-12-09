package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.spatial.SpatialRequest;
import com.dan.oradev.spatial.SpatialSource;
import com.dan.oradev.spatial.SpatialSql;
import com.dan.oradev.spatial.SpatialTool;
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
 * Prüft das SQL der Spatial-Werkzeuge gegen die echte Datenbank. Aufruf mit
 * dem Namen eines gespeicherten Verbindungsprofils (ohne Angabe: das erste),
 * das Passwort wird abgefragt.
 *
 * <p>Der Lauf legt im Schema des Profils die Tabelle {@code ORADEV_CHECK_S5}
 * an, trägt sie in USER_SDO_GEOM_METADATA ein, legt einen Spatial-Index an
 * und räumt am Ende alles wieder ab. Ein Profil mit SYSDBA-Rolle wird
 * abgelehnt.</p>
 */
public final class Phase5DbCheck {

    private static int passed;
    private static int failed;

    private Phase5DbCheck() { }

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
            System.out.println("Bitte ein Profil ohne SYSDBA/SYSOPER wählen; der Test legt eine Tabelle und einen Index an.");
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
        SpatialSource src = SpatialSource.table("ORADEV_CHECK_S5", "ORADEV_CHECK_S5", "GEOM", 8307, true);
        Geometry ref = new Geometry(2001, 8307, java.util.Collections.singletonList(
                new Geometry.Part(Geometry.Part.Type.POINT, new double[] {10.80, 54.00}, false)));
        try {
            run(runner, owner, "BEGIN EXECUTE IMMEDIATE 'DROP TABLE oradev_check_s5 PURGE'; EXCEPTION WHEN OTHERS THEN NULL; END;\n/", true);
            run(runner, owner, "DELETE FROM user_sdo_geom_metadata WHERE table_name = 'ORADEV_CHECK_S5';", true);
            String pt = "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(%s, NULL), NULL, NULL)";
            Rec ddl = run(runner, owner, "CREATE TABLE oradev_check_s5 (id NUMBER PRIMARY KEY, name VARCHAR2(40), geom SDO_GEOMETRY);\n"
                    + "INSERT INTO oradev_check_s5 VALUES (1, 'P1', " + String.format(pt, "10.80, 54.00") + ");\n"
                    + "INSERT INTO oradev_check_s5 VALUES (2, 'P2', " + String.format(pt, "10.803, 54.00") + ");\n"
                    + "INSERT INTO oradev_check_s5 VALUES (3, 'P3', " + String.format(pt, "10.80, 54.003") + ");\n"
                    + "INSERT INTO oradev_check_s5 VALUES (4, 'P4', " + String.format(pt, "10.82, 54.02") + ");\n"
                    + "INSERT INTO oradev_check_s5 VALUES (5, 'P5', " + String.format(pt, "10.87, 54.00") + ");\n"
                    + "INSERT INTO oradev_check_s5 VALUES (6, 'Linie', SDO_GEOMETRY(2002, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 2, 1), "
                    + "SDO_ORDINATE_ARRAY(10.80, 54.00, 10.81, 54.00)));\n"
                    + "INSERT INTO oradev_check_s5 VALUES (7, 'Fläche', SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), "
                    + "SDO_ORDINATE_ARRAY(10.82, 54.00, 10.83, 54.00, 10.83, 54.01, 10.82, 54.01, 10.82, 54.00)));\n"
                    + "INSERT INTO oradev_check_s5 VALUES (8, 'ohne', NULL);\n"
                    + "INSERT INTO oradev_check_s5 VALUES (9, 'Schleife', SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), "
                    + "SDO_ORDINATE_ARRAY(10.84, 54.00, 10.85, 54.01, 10.85, 54.00, 10.84, 54.01, 10.84, 54.00)));\n", true);
            check("Prüftabelle mit neun Zeilen angelegt" + first(ddl), ddl.errors.isEmpty());

            Rec val = tool(runner, SpatialTool.VALIDATE, new SpatialRequest().source(src));
            ResultCursor vc = cursor(val);
            check("Geometrien prüfen: genau die überkreuzte Fläche fällt auf" + first(val) + (vc == null || vc.getRowCount() == 0 ? ""
                    : ", Befund " + text(vc, 0, "BEFUND")), vc != null && vc.getRowCount() == 1 && text(vc, 0, "NAME").equals("Schleife")
                    && text(vc, 0, "BEFUND").matches("13\\d{3}.*"));
            Rec del = run(runner, owner, "DELETE FROM oradev_check_s5 WHERE id = 9;", true);
            check("Ungültige Zeile entfernt", del.errors.isEmpty());

            Rec ext = tool(runner, SpatialTool.EXTENT, new SpatialRequest().source(src));
            ResultCursor ec = cursor(ext);
            Geometry mbr = ec == null || ec.getRowCount() == 0 ? null : ec.getRow(0)[0].getGeometry();
            check("Ausdehnung" + first(ext) + (mbr == null ? "" : ": " + mbr.toWkt()), mbr != null && Math.abs(mbr.getMinX() - 10.80) < 1e-9
                    && Math.abs(mbr.getMaxX() - 10.87) < 1e-9 && Math.abs(mbr.getMinY() - 54.00) < 1e-9
                    && Math.abs(mbr.getMaxY() - 54.02) < 1e-9 && text(ec, 0, "ZEILEN").equals("8") && text(ec, 0, "GEOMETRIEN").equals("7"));

            Rec mea = tool(runner, SpatialTool.MEASURE, new SpatialRequest().source(src));
            ResultCursor mc = cursor(mea);
            int line = row(mc, "Linie");
            int area = row(mc, "Fläche");
            check("Länge und Fläche" + first(mea) + (line < 0 ? "" : ": Linie " + text(mc, line, "LAENGE") + " m, Fläche "
                    + text(mc, area, "FLAECHE") + " m²"), line >= 0 && area >= 0 && num(mc, line, "LAENGE") > 640
                    && num(mc, line, "LAENGE") < 670 && num(mc, area, "FLAECHE") > 600000 && num(mc, area, "FLAECHE") < 850000);

            Rec tra = tool(runner, SpatialTool.TRANSFORM, new SpatialRequest().source(src).targetSrid("25832"));
            ResultCursor tc = cursor(tra);
            int p5 = row(tc, "P5");
            Geometry utm = p5 < 0 ? null : tc.getRow(p5)[0].getGeometry();
            check("Umrechnen nach UTM 32 (SRID 25832)" + first(tra) + (utm == null ? "" : ": P5 wird " + utm.describe()), utm != null
                    && utm.getSrid() == 25832 && utm.getMinX() > 615000 && utm.getMinX() < 630000 && utm.getMinY() > 5975000
                    && utm.getMinY() < 5995000 && tc.geometryColumn() == 0);

            Rec buf = tool(runner, SpatialTool.BUFFER, new SpatialRequest().source(src).distance("100"));
            ResultCursor bc = cursor(buf);
            int p1 = row(bc, "P1");
            Geometry b1 = p1 < 0 ? null : bc.getRow(p1)[0].getGeometry();
            check("Puffer 100 m" + first(buf) + (b1 == null ? "" : ": um P1 " + b1.describe()), b1 != null && bc.getRowCount() == 8
                    && b1.getKind() == Geometry.Kind.POLYGON && b1.getMinX() < 10.80 && b1.getMaxX() > 10.80
                    && b1.getMaxX() - b1.getMinX() < 0.01);

            double[] win = {10.795, 53.995, 10.805, 54.005};
            for (int pass = 0; pass < 2; pass++) {
                boolean idx = pass == 1;
                String how = idx ? " mit Index" : " ohne Index";
                if (idx) {
                    Rec meta = runScript(runner, SpatialTool.METADATA, new SpatialRequest().source(src));
                    Rec rows = run(runner, new Object(), "SELECT srid FROM user_sdo_geom_metadata WHERE table_name = 'ORADEV_CHECK_S5'"
                            + " AND column_name = 'GEOM'", false);
                    check("Skript „Metadaten eintragen“" + first(meta), meta.errors.isEmpty() && cursor(rows) != null
                            && cursor(rows).getRowCount() == 1 && cursor(rows).getRow(0)[0].getText().equals("8307"));
                    Rec index = runScript(runner, SpatialTool.INDEX, new SpatialRequest().source(src));
                    check("Skript „Spatial-Index anlegen“" + first(index) + ": " + index.out.toString().trim().replace('\n', ' '),
                            index.errors.isEmpty());
                }
                Rec wit = tool(runner, SpatialTool.WITHIN, new SpatialRequest().source(src).distance("500").reference(ref).useIndex(idx));
                ResultCursor wc = cursor(wit);
                int p2 = row(wc, "P2");
                check("Im Umkreis von 500 m" + how + first(wit) + (wc == null ? "" : ": " + names(wc)), wc != null
                        && wc.getRowCount() == 4 && p2 >= 0 && num(wc, p2, "ABSTAND") > 190 && num(wc, p2, "ABSTAND") < 202
                        && num(wc, 0, "ABSTAND") == 0 && row(wc, "P3") >= 0 && row(wc, "Linie") >= 0 && row(wc, "P4") < 0);
                Rec nea = tool(runner, SpatialTool.NEAREST, new SpatialRequest().source(src).count("3").reference(ref).useIndex(idx));
                ResultCursor nc = cursor(nea);
                check("Drei nächste Nachbarn" + how + first(nea) + (nc == null ? "" : ": " + names(nc)), nc != null
                        && nc.getRowCount() == 3 && text(nc, 2, "NAME").equals("P2") && num(nc, 0, "ABSTAND") == 0
                        && num(nc, 1, "ABSTAND") == 0);
                Rec wnd = tool(runner, SpatialTool.WINDOW, new SpatialRequest().source(src).window(win, 8307).useIndex(idx));
                ResultCursor xc = cursor(wnd);
                check("Im Kartenausschnitt" + how + first(wnd) + (xc == null ? "" : ": " + names(xc)), xc != null
                        && xc.getRowCount() == 4 && row(xc, "P1") >= 0 && row(xc, "P2") >= 0 && row(xc, "P3") >= 0
                        && row(xc, "Linie") >= 0);
            }
            SpatialSource sub = SpatialSource.query("Abfrage", "SELECT id, name, geom FROM oradev_check_s5 WHERE id <= 5;", "GEOM", 8307, true);
            Rec q = tool(runner, SpatialTool.WITHIN, new SpatialRequest().source(sub).distance("500").reference(ref));
            check("Abfrage als Quelle (Unterabfrage)" + first(q), cursor(q) != null && cursor(q).getRowCount() == 3);
        } finally {
            Rec drop = run(runner, owner, "DROP TABLE oradev_check_s5 PURGE;\n"
                    + "DELETE FROM user_sdo_geom_metadata WHERE table_name = 'ORADEV_CHECK_S5';", true);
            final Rec commit = new Rec();
            runner.commit(commit);
            await(commit, 20000);
            check("Aufgeräumt: Tabelle, Index und Metadaten entfernt" + first(drop), drop.errors.isEmpty());
            runner.shutdown();
            mgr.shutdown();
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** Führt das SQL eines Abfrage-Werkzeugs aus, so wie der Werkzeugkasten es erzeugt. */
    private static Rec tool(SqlRunner runner, SpatialTool tool, SpatialRequest request) throws Exception {
        SpatialSql.Result r = SpatialSql.build(tool, request);
        if (!r.isOk()) {
            Rec rec = new Rec();
            rec.out.append("kein SQL: ").append(r.getProblem());
            rec.errors.add(new OraError(0, r.getProblem(), -1, java.util.Collections.<OraError.Detail>emptyList()));
            return rec;
        }
        return run(runner, new Object(), r.getSql(), false);
    }

    private static Rec runScript(SqlRunner runner, SpatialTool tool, SpatialRequest request) throws Exception {
        return run(runner, new Object(), SpatialSql.build(tool, request).getSql(), true);
    }

    private static ResultCursor cursor(Rec rec) {
        return rec.cursors.isEmpty() ? null : rec.cursors.get(0);
    }

    private static String first(Rec rec) {
        return rec.errors.isEmpty() ? "" : " – " + rec.errors.get(0).firstLine();
    }

    private static int column(ResultCursor c, String name) {
        for (int i = 0; i < c.getColumns().size(); i++) {
            if (c.getColumns().get(i).getName().equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    private static String text(ResultCursor c, int row, String name) {
        int i = c == null ? -1 : column(c, name);
        return i < 0 || row < 0 || row >= c.getRowCount() ? "" : c.getRow(row)[i].getText();
    }

    private static double num(ResultCursor c, int row, String name) {
        String t = text(c, row, name);
        try {
            return t.isEmpty() ? Double.NaN : Double.parseDouble(t);
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    /** Zeile mit diesem Wert in der Spalte NAME oder -1. */
    private static int row(ResultCursor c, String name) {
        for (int r = 0; c != null && r < c.getRowCount(); r++) {
            if (text(c, r, "NAME").equals(name)) {
                return r;
            }
        }
        return -1;
    }

    private static String names(ResultCursor c) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < c.getRowCount(); r++) {
            sb.append(r == 0 ? "" : ", ").append(text(c, r, "NAME"));
        }
        return sb.toString();
    }
}
