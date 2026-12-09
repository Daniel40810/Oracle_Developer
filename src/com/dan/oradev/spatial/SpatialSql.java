package com.dan.oradev.spatial;

import com.dan.oradev.geo.Geometry;
import com.dan.oradev.sql.Sql;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Baut das SQL der Spatial-Werkzeuge. Ohne Spatial-Index arbeiten die
 * Werkzeuge mit den Funktionen aus SDO_GEOM (voller Tabellendurchlauf, aber
 * überall lauffähig); mit Index nehmen sie die Operatoren.
 */
public final class SpatialSql {

    /** Größte Bezugsgeometrie, die noch als Ausdruck ins SQL geschrieben wird. */
    public static final int MAX_REFERENCE_POINTS = 400;

    /** Ergebnis: das SQL oder der Grund, warum es keins gibt. */
    public static final class Result {
        private final String sql;
        private final String problem;

        Result(String sql, String problem) {
            this.sql = sql;
            this.problem = problem;
        }

        public String getSql() { return sql; }

        /** Was fehlt oder nicht passt, oder {@code null}. */
        public String getProblem() { return problem; }

        public boolean isOk() { return problem == null; }
    }

    private SpatialSql() { }

    private static Result fail(String problem) {
        return new Result(null, problem);
    }

    /** Zahl aus einem Eingabefeld (Komma oder Punkt) als SQL-Zahl, oder {@code null}. */
    static String number(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().replace(',', '.');
        if (t.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(t).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Bezeichner ohne Anführungszeichen, wenn er einfach ist, sonst mit. */
    static String id(String name) {
        return name.matches("[A-Za-z][A-Za-z0-9_$#]*") ? name : Sql.name(name);
    }

    private static String from(SpatialSource s) {
        if (s.isTable()) {
            return s.getTable() + " t";
        }
        return "(\n" + indent(s.getQuery(), "         ") + "\n       ) t";
    }

    private static String indent(String text, String by) {
        return by + text.replace("\r", "").replace("\n", "\n" + by);
    }

    /** Fensterpolygon aus dem Kartenausschnitt, gegen den Uhrzeigersinn. */
    static String window(double[] w, int srid) {
        String a = Geometry.number(w[0]);
        String b = Geometry.number(w[1]);
        String c = Geometry.number(w[2]);
        String d = Geometry.number(w[3]);
        return "SDO_GEOMETRY(2003, " + (srid == 0 ? "NULL" : String.valueOf(srid)) + ", NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1),"
                + " SDO_ORDINATE_ARRAY(" + a + ", " + b + ", " + c + ", " + b + ", " + c + ", " + d + ", " + a + ", " + d
                + ", " + a + ", " + b + "))";
    }

    /** Tabellenname ohne Schema, in Großschrift, wie er im Katalog steht. */
    static String bareTable(String table) {
        String t = table.trim();
        int dot = t.lastIndexOf('.');
        String name = dot >= 0 ? t.substring(dot + 1) : t;
        return name.startsWith("\"") && name.endsWith("\"") && name.length() > 1
                ? name.substring(1, name.length() - 1) : name.toUpperCase(Locale.ROOT);
    }

    public static Result build(SpatialTool tool, SpatialRequest r) {
        SpatialSource s = r.getSource();
        if (s == null || (s.isTable() ? s.getTable().isEmpty() : s.getQuery().isEmpty())) {
            return fail("Quelle fehlt: eine Ebene wählen oder Tabelle und Geometriespalte eintragen");
        }
        if (s.getColumn().isEmpty()) {
            return fail("Geometriespalte fehlt");
        }
        if (tool.needs(SpatialTool.Need.TABLE) && !s.isTable()) {
            return fail("„" + tool.getTitle() + "“ braucht eine Tabelle; eine Abfrage als Quelle genügt nicht");
        }
        String col = "t." + id(s.getColumn());
        String tol = number(r.getTolerance());
        if (tool.needs(SpatialTool.Need.TOLERANCE) && (tol == null || new BigDecimal(tol).signum() <= 0)) {
            return fail("Toleranz fehlt (größer als 0, etwa 0.05)");
        }
        String dist = number(r.getDistance());
        if (tool.needs(SpatialTool.Need.DISTANCE) && (dist == null || new BigDecimal(dist).signum() <= 0)) {
            return fail("Abstand fehlt (größer als 0)");
        }
        String ref = null;
        String note = "";
        if (tool.needs(SpatialTool.Need.REFERENCE)) {
            Geometry g = r.getReference();
            if (g == null || g.isEmpty()) {
                return fail("Bezugsgeometrie fehlt: erst auf der Karte eine Geometrie wählen");
            }
            if (g.getPointCount() > MAX_REFERENCE_POINTS) {
                return fail("Die Bezugsgeometrie hat " + g.getPointCount() + " Punkte; als Ausdruck im SQL gehen höchstens "
                        + MAX_REFERENCE_POINTS);
            }
            ref = g.toSdoLiteral();
            if (s.isSpaceKnown() && g.getSrid() != s.getSrid()) {
                note = "-- Achtung: Die Bezugsgeometrie hat SRID " + sridText(g.getSrid()) + ", die Quelle "
                        + sridText(s.getSrid()) + ".\n";
            }
        }
        String from = from(s);
        switch (tool) {
            case EXTENT:
                // Gezählt wird über CASE: COUNT direkt auf einer Objektspalte nimmt nicht jede Version an
                return ok("SELECT SDO_AGGR_MBR(" + col + ") AS ausdehnung, COUNT(*) AS zeilen,\n       COUNT(CASE WHEN " + col
                        + " IS NOT NULL THEN 1 END) AS geometrien\n  FROM " + from + ";\n");
            case VALIDATE: {
                String v = "SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(" + col + ", " + tol + ")";
                // Für eine fehlende Geometrie liefert die Funktion den Text 'NULL'; solche Zeilen sind nicht ungültig.
                return ok("SELECT " + v + " AS befund, t.*\n  FROM " + from + "\n WHERE " + col + " IS NOT NULL\n   AND " + v
                        + " <> 'TRUE';\n");
            }
            case MEASURE:
                return ok("SELECT t.*, SDO_GEOM.SDO_LENGTH(" + col + ", " + tol + ") AS laenge, SDO_GEOM.SDO_AREA(" + col + ", "
                        + tol + ") AS flaeche\n  FROM " + from + ";\n");
            case TRANSFORM: {
                String target = number(r.getTargetSrid());
                if (target == null || !target.matches("\\d+")) {
                    return fail("Ziel-SRID fehlt (eine Zahl, etwa 8307 oder 25832)");
                }
                if (s.isSpaceKnown() && s.getSrid() == 0) {
                    return fail("Die Geometrien haben kein SRID; ohne Ausgangssystem lässt sich nicht umrechnen");
                }
                return ok("SELECT SDO_CS.TRANSFORM(" + col + ", " + target + ") AS " + alias(s.getColumn(), target)
                        + ", t.*\n  FROM " + from + ";\n");
            }
            case BUFFER:
                return ok("SELECT SDO_GEOM.SDO_BUFFER(" + col + ", " + dist + ", " + tol + ") AS puffer, t.*\n  FROM " + from
                        + ";\n");
            case WITHIN: {
                String where = r.isUseIndex()
                        ? "SDO_WITHIN_DISTANCE(" + col + ",\n         " + ref + ",\n         'distance=" + dist + "') = 'TRUE'"
                        : "SDO_GEOM.WITHIN_DISTANCE(" + col + ", " + dist + ",\n         " + ref + ",\n         " + tol
                        + ") = 'TRUE'";
                return ok(note + "SELECT t.*,\n       SDO_GEOM.SDO_DISTANCE(" + col + ",\n         " + ref + ",\n         " + tol
                        + ") AS abstand\n  FROM " + from + "\n WHERE " + where + "\n ORDER BY abstand;\n");
            }
            case NEAREST: {
                String n = number(r.getCount());
                if (n == null || !n.matches("[1-9]\\d{0,5}")) {
                    return fail("Anzahl fehlt (eine ganze Zahl ab 1)");
                }
                if (r.isUseIndex()) {
                    return ok(note + "SELECT t.*, SDO_NN_DISTANCE(1) AS abstand\n  FROM " + from + "\n WHERE SDO_NN(" + col
                            + ",\n         " + ref + ",\n         'sdo_num_res=" + n + "', 1) = 'TRUE'\n ORDER BY abstand;\n");
                }
                return ok(note + "SELECT t.*,\n       SDO_GEOM.SDO_DISTANCE(" + col + ",\n         " + ref + ",\n         " + tol
                        + ") AS abstand\n  FROM " + from + "\n WHERE " + col + " IS NOT NULL\n ORDER BY abstand\n FETCH FIRST "
                        + n + " ROWS ONLY;\n");
            }
            case WINDOW: {
                double[] w = r.getWindow();
                if (w == null || w.length < 4 || !(w[0] < w[2]) || !(w[1] < w[3])) {
                    return fail("Kartenausschnitt fehlt: die Karte öffnen und den Ausschnitt einstellen");
                }
                String win = window(w, r.getWindowSrid());
                String where = r.isUseIndex() ? "SDO_ANYINTERACT(" + col + ",\n         " + win + ") = 'TRUE'"
                        : "SDO_GEOM.RELATE(" + col + ", 'ANYINTERACT',\n         " + win + ",\n         " + tol + ") = 'TRUE'";
                String warn = s.isSpaceKnown() && r.getWindowSrid() != s.getSrid()
                        ? "-- Achtung: Der Kartenausschnitt hat SRID " + sridText(r.getWindowSrid()) + ", die Quelle "
                        + sridText(s.getSrid()) + ".\n" : "";
                return ok(warn + "SELECT t.*\n  FROM " + from + "\n WHERE " + where + ";\n");
            }
            case METADATA:
                return ok(metadata(s, tol));
            case INDEX: {
                String bare = bareTable(s.getTable());
                String name = bare + "_" + s.getColumn().toUpperCase(Locale.ROOT) + "_SX";
                if (name.length() > 30) {
                    name = name.substring(0, 27) + "_SX";
                }
                return ok("-- Voraussetzung: Die Spalte steht in USER_SDO_GEOM_METADATA (Werkzeug „Metadaten eintragen“).\n"
                        + "CREATE INDEX " + id(name) + " ON " + s.getTable() + " (" + id(s.getColumn()) + ")\n"
                        + "  INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2;\n");
            }
            default:
                return fail("Unbekanntes Werkzeug");
        }
    }

    private static Result ok(String sql) {
        return new Result(sql, null);
    }

    private static String sridText(int srid) {
        return srid == 0 ? "keins" : String.valueOf(srid);
    }

    private static String alias(String column, String target) {
        String a = column.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_") + "_" + target;
        return id(a.matches("[A-Z].*") ? a : "G_" + a);
    }

    /**
     * Skript, das Ausdehnung und SRID aus den Daten liest und die Spalte in
     * USER_SDO_GEOM_METADATA einträgt. Bei Länge/Breite gelten die festen
     * Grenzen der Erde, sonst die Ausdehnung der Daten.
     */
    private static String metadata(SpatialSource s, String tol) {
        String col = "t." + id(s.getColumn());
        String table = Sql.lit(bareTable(s.getTable()));
        String column = Sql.lit(s.getColumn().startsWith("\"") ? s.getColumn().replace("\"", "")
                : s.getColumn().toUpperCase(Locale.ROOT));
        return "-- Trägt die Geometriespalte in USER_SDO_GEOM_METADATA ein (eigenes Schema, die Tabelle braucht Daten).\n"
                + "-- Ein vorhandener Eintrag wird ersetzt. Danach mit Commit (F11) festschreiben.\n"
                + "DECLARE\n"
                + "  v_mbr  SDO_GEOMETRY;\n"
                + "  v_srid NUMBER;\n"
                + "  v_geo  NUMBER := 0;\n"
                + "  v_dim  SDO_DIM_ARRAY;\n"
                + "BEGIN\n"
                + "  SELECT SDO_AGGR_MBR(" + col + "), MAX(" + col + ".sdo_srid)\n"
                + "    INTO v_mbr, v_srid\n"
                + "    FROM " + s.getTable() + " t;\n"
                + "  IF v_srid IS NOT NULL THEN\n"
                + "    SELECT COUNT(*) INTO v_geo FROM mdsys.cs_srs WHERE srid = v_srid AND wktext LIKE 'GEOGCS%';\n"
                + "  END IF;\n"
                + "  IF v_geo > 0 THEN\n"
                + "    v_dim := SDO_DIM_ARRAY(SDO_DIM_ELEMENT('X', -180, 180, " + tol + "),\n"
                + "                           SDO_DIM_ELEMENT('Y', -90, 90, " + tol + "));\n"
                + "  ELSE\n"
                + "    v_dim := SDO_DIM_ARRAY(\n"
                + "      SDO_DIM_ELEMENT('X', SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 1), SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 1), " + tol + "),\n"
                + "      SDO_DIM_ELEMENT('Y', SDO_GEOM.SDO_MIN_MBR_ORDINATE(v_mbr, 2), SDO_GEOM.SDO_MAX_MBR_ORDINATE(v_mbr, 2), " + tol + "));\n"
                + "  END IF;\n"
                + "  DELETE FROM user_sdo_geom_metadata WHERE table_name = " + table + " AND column_name = " + column + ";\n"
                + "  INSERT INTO user_sdo_geom_metadata (table_name, column_name, diminfo, srid)\n"
                + "  VALUES (" + table + ", " + column + ", v_dim, v_srid);\n"
                + "END;\n"
                + "/\n";
    }
}
