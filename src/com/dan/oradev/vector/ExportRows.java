package com.dan.oradev.vector;

import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Liest die Zeilen eines Exports – aus einem offenen Ergebnis der Datenbank
 * oder aus dem Speicher – und reicht sie als Objekte weiter. Dabei entscheidet
 * sich, welche Spalten mitgehen: Zahlen, Text, Datum und Zeitpunkt ja,
 * Binärdaten und Objekte nein.
 */
final class ExportRows {

    /** Sorten von Geometrien, wie die Formate sie unterscheiden. */
    static final int POINT = 1;
    static final int MULTIPOINT = 2;
    static final int LINE = 4;
    static final int MULTILINE = 8;
    static final int POLYGON = 16;
    static final int COLLECTION = 32;

    /** So heißt bei GPX das Feld mit der Höhe eines Wegpunkts. */
    static final String GPX_HEIGHT = "ele";

    /** Wie eine Spalte in die Datei geht. */
    private enum How { NUMBER, FLOAT, TEXT, DATE, WHEN, CLOB, GEOMETRY, SKIP }

    /** Was beim Lesen herauskam. */
    static final class Stats {
        long rows;
        long written;
        long withoutGeometry;
        /** Die gefundenen Sorten, als Summe der Konstanten oben. */
        int sorts;
        /** SRID der ersten Geometrie; 0: keine oder ohne SRID. */
        int srid;
        /** Ein zweites SRID, wenn die Zeilen nicht einheitlich sind; sonst 0. */
        int otherSrid;
        boolean z;
        boolean cancelled;
        /** Ob schon eine Geometrie gesehen wurde. */
        boolean any;
        /** GPX: Die Höhe eines Punkts geht als zusätzliches Feld „ele" in die Datei. */
        boolean pointHeights;
        String geometryColumn;
        /** Die Namen der Felder, wie sie in der Datei stehen. */
        List<String> names = new ArrayList<String>();
        /** Spalten, die nicht mitgehen, mit dem Grund. */
        List<String> skipped = new ArrayList<String>();
        /** Für Shapefiles gekürzte Namen: „LANGER_NAME → LANGER_NAM". */
        List<String> renamed = new ArrayList<String>();
    }

    /** Wird während des Lesens gefragt und unterrichtet. */
    interface Watch {
        boolean cancelled();

        void rows(long count);
    }

    private ExportRows() { }

    // ------------------------------------------------------------------ Spalten

    private static How how(int sqlType, String typeName) {
        if (SdoDecoder.isGeometryType(typeName)) {
            return How.GEOMETRY;
        }
        switch (sqlType) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT:
                return How.NUMBER;
            case Types.FLOAT:
            case Types.DOUBLE:
            case Types.REAL:
            case 100:
            case 101:
                return How.FLOAT;
            case Types.CHAR:
            case Types.VARCHAR:
            case Types.LONGVARCHAR:
            case Types.NCHAR:
            case Types.NVARCHAR:
            case Types.LONGNVARCHAR:
            case Types.ROWID:
            case Types.BOOLEAN:
                return How.TEXT;
            case Types.DATE:
                return How.DATE;
            case Types.TIMESTAMP:
                // der Oracle-Treiber meldet DATE-Spalten als TIMESTAMP; der Typname verrät die Spalte
                return "DATE".equalsIgnoreCase(typeName) ? How.DATE : How.WHEN;
            case -101:
            case -102:
                return How.WHEN;
            case Types.CLOB:
            case Types.NCLOB:
                return How.CLOB;
            default:
                return How.SKIP;
        }
    }

    /** Legt fest, welche Spalten mitgehen und welche die Geometrie ist. */
    private static How[] choose(List<String> names, List<How> hows, List<String> typeNames, String wanted, boolean memory,
                                ExportFormat format, Stats stats) throws IOException {
        How[] out = hows.toArray(new How[0]);
        int geometry = -1;
        List<String> geometries = new ArrayList<String>();
        for (int i = 0; i < out.length; i++) {
            if (out[i] == How.GEOMETRY) {
                geometries.add(names.get(i));
                if (geometry < 0 && (wanted == null || wanted.isEmpty() || wanted.equalsIgnoreCase(names.get(i)))) {
                    geometry = i;
                }
            }
        }
        if (geometries.isEmpty()) {
            throw new IOException("Die Quelle hat keine Spalte vom Typ SDO_GEOMETRY");
        }
        if (geometry < 0) {
            throw new IOException("Die Geometriespalte " + wanted.toUpperCase(Locale.ROOT) + " gibt es in der Quelle nicht; vorhanden: "
                    + String.join(", ", geometries));
        }
        stats.geometryColumn = names.get(geometry);
        List<String> kept = new ArrayList<String>();
        for (int i = 0; i < out.length; i++) {
            if (i == geometry) {
                continue;
            }
            if (out[i] == How.GEOMETRY) {
                out[i] = How.SKIP;
                stats.skipped.add(names.get(i) + " (weitere Geometriespalte)");
            } else if (out[i] == How.CLOB && memory) {
                // im Speicher liegt von einem CLOB nur der Anfang
                out[i] = How.SKIP;
                stats.skipped.add(names.get(i) + " (CLOB, im Speicher nur der Anfang)");
            } else if (out[i] == How.SKIP) {
                stats.skipped.add(names.get(i) + " (" + typeNames.get(i) + ")");
            } else {
                kept.add(names.get(i));
            }
        }
        if (format == ExportFormat.SHP) {
            List<String> shortened = ExportFormat.shortNames(kept);
            for (int i = 0; i < kept.size(); i++) {
                if (!kept.get(i).equals(shortened.get(i))) {
                    stats.renamed.add(kept.get(i) + " → " + shortened.get(i));
                }
            }
            kept = shortened;
        }
        if (format == ExportFormat.GPX) {
            // GPX nimmt die Höhe eines Wegpunkts aus dem Feld „ele", nicht aus der Koordinate; bei Linien dagegen aus den Punkten
            boolean has = false;
            for (String k : kept) {
                has |= k.equalsIgnoreCase(GPX_HEIGHT);
            }
            if (!has) {
                kept = new ArrayList<String>(kept);
                kept.add(GPX_HEIGHT);
                stats.pointHeights = true;
            }
        }
        stats.names = kept;
        return out;
    }

    /**
     * Die Namen der Felder, wie sie für diese Spalten in der Datei stünden, und was nicht mitgeht: für den Plan,
     * bevor etwas gelesen ist.
     */
    static Stats preview(List<ResultCursor.Column> columns, String wanted, boolean memory, ExportFormat format) throws IOException {
        Stats stats = new Stats();
        List<String> names = new ArrayList<String>();
        List<How> hows = new ArrayList<How>();
        List<String> types = new ArrayList<String>();
        for (ResultCursor.Column c : columns) {
            names.add(c.getName());
            hows.add(how(c.getSqlType(), c.getTypeName()));
            types.add(c.getTypeName());
        }
        choose(names, hows, types, wanted, memory, format, stats);
        return stats;
    }

    // ------------------------------------------------------------------ Lesen

    private static void note(Stats stats, Geometry g, ExportFormat format) {
        String type = GeoJsonWriter.typeOf(g);
        if (type == null) {
            stats.withoutGeometry++;
            return;
        }
        stats.sorts |= "Point".equals(type) ? POINT : "MultiPoint".equals(type) ? MULTIPOINT : "LineString".equals(type) ? LINE
                : "MultiLineString".equals(type) ? MULTILINE : "GeometryCollection".equals(type) ? COLLECTION : POLYGON;
        stats.z |= g.hasZ();
        if (!stats.any) {
            stats.any = true;
            stats.srid = g.getSrid();
        } else if (g.getSrid() != stats.srid && stats.otherSrid == 0) {
            stats.otherSrid = g.getSrid() == 0 ? -1 : g.getSrid();
        }
    }

    private static void emit(FeatureSink sink, Stats stats, List<Object> values, Geometry g, ExportFormat format) throws IOException {
        stats.rows++;
        Geometry geometry = g != null && g.isEmpty() ? null : g;
        note(stats, geometry, format);
        if (geometry == null && format == ExportFormat.GPX) {
            // GPX kennt kein Objekt ohne Ort
            return;
        }
        if (stats.pointHeights) {
            Geometry.Part first = geometry == null || geometry.getParts().isEmpty() ? null : geometry.getParts().get(0);
            values.add(first != null && first.getType() == Geometry.Part.Type.POINT && first.getZ() != null
                    && !Double.isNaN(first.getZ()[0]) ? Double.valueOf(first.getZ()[0]) : null);
        }
        sink.feature(values, geometry, geometry == null ? 0 : VectorSql.epsgFor(geometry.getSrid()));
        stats.written++;
    }

    /** Liest ein offenes Ergebnis der Datenbank bis zum Ende. */
    static Stats read(ResultSet rs, String wantedGeometry, ExportFormat format, FeatureSink sink, Watch watch)
            throws SQLException, IOException {
        Stats stats = new Stats();
        ResultSetMetaData meta = rs.getMetaData();
        int n = meta.getColumnCount();
        List<String> names = new ArrayList<String>();
        List<How> hows = new ArrayList<How>();
        List<String> types = new ArrayList<String>();
        for (int i = 1; i <= n; i++) {
            names.add(meta.getColumnLabel(i));
            String typeName = meta.getColumnTypeName(i);
            hows.add(how(meta.getColumnType(i), typeName));
            types.add(typeName == null ? "?" : typeName);
        }
        How[] how = choose(names, hows, types, wantedGeometry, false, format, stats);
        sink.begin(stats.names);
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd");
        SimpleDateFormat second = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss");
        List<Object> values = new ArrayList<Object>();
        while (rs.next()) {
            if (watch.cancelled()) {
                stats.cancelled = true;
                return stats;
            }
            values.clear();
            Geometry g = null;
            for (int i = 0; i < n; i++) {
                switch (how[i]) {
                    case NUMBER:
                        values.add(rs.getBigDecimal(i + 1));
                        break;
                    case FLOAT: {
                        double d = rs.getDouble(i + 1);
                        values.add(rs.wasNull() ? null : Double.valueOf(d));
                        break;
                    }
                    case TEXT:
                    case CLOB:
                        values.add(rs.getString(i + 1));
                        break;
                    case DATE:
                    case WHEN: {
                        Timestamp t = rs.getTimestamp(i + 1);
                        values.add(t == null ? null : when(t, how[i] == How.DATE, day, second));
                        break;
                    }
                    case GEOMETRY:
                        g = SdoDecoder.decode(rs.getObject(i + 1));
                        break;
                    default:
                        break;
                }
            }
            emit(sink, stats, values, g, format);
            if (stats.rows % 5000 == 0) {
                watch.rows(stats.rows);
            }
        }
        sink.finish();
        return stats;
    }

    /** Ein Datum ohne Uhrzeit als Tag, sonst als Zeitpunkt nach ISO 8601: So erkennt GDAL beides wieder. */
    private static String when(Timestamp t, boolean dateColumn, SimpleDateFormat day, SimpleDateFormat second) {
        String s = second.format(t);
        if (dateColumn && s.endsWith("T00:00:00")) {
            return day.format(t);
        }
        int millis = t.getNanos() / 1000000;
        return millis == 0 ? s : s + String.format(".%03d", millis);
    }

    /** Schreibt Zeilen aus dem Speicher. */
    static Stats read(List<ResultCursor.Column> columns, List<Cell[]> rows, String wantedGeometry, ExportFormat format,
                      FeatureSink sink, Watch watch) throws IOException {
        Stats stats = new Stats();
        int n = columns.size();
        List<String> names = new ArrayList<String>();
        List<How> hows = new ArrayList<How>();
        List<String> types = new ArrayList<String>();
        for (ResultCursor.Column c : columns) {
            names.add(c.getName());
            hows.add(how(c.getSqlType(), c.getTypeName()));
            types.add(c.getTypeName() == null ? "?" : c.getTypeName());
        }
        How[] how = choose(names, hows, types, wantedGeometry, true, format, stats);
        sink.begin(stats.names);
        List<Object> values = new ArrayList<Object>();
        for (Cell[] row : rows) {
            if (watch.cancelled()) {
                stats.cancelled = true;
                return stats;
            }
            values.clear();
            Geometry g = null;
            for (int i = 0; i < n && i < row.length; i++) {
                Cell c = row[i];
                boolean empty = c == null || c.isNull();
                switch (how[i]) {
                    case NUMBER:
                    case FLOAT:
                        values.add(empty ? null : number(c.getText()));
                        break;
                    case TEXT:
                        values.add(empty ? null : c.getText());
                        break;
                    case DATE:
                    case WHEN:
                        values.add(empty ? null : iso(c.getText()));
                        break;
                    case GEOMETRY:
                        g = empty ? null : c.getGeometry();
                        break;
                    default:
                        break;
                }
            }
            emit(sink, stats, values, g, format);
            if (stats.rows % 5000 == 0) {
                watch.rows(stats.rows);
            }
        }
        sink.finish();
        return stats;
    }

    /** Die Zahl einer Zelle; was sich nicht als Zahl lesen lässt, bleibt Text. */
    static Object number(String text) {
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException ex) {
            return text;
        }
    }

    /** Aus der Anzeige „2020-01-02 03:04:05" wird „2020-01-02T03:04:05"; ein bloßer Tag bleibt. */
    static String iso(String text) {
        String t = text.trim();
        return t.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(\\.\\d+)?") ? t.replace(' ', 'T') : t;
    }

    /** Die gefundenen Sorten in Worten, etwa „Punkt und Linie". */
    static String sortNames(int sorts) {
        List<String> out = new ArrayList<String>();
        if ((sorts & POINT) != 0) {
            out.add("Punkt");
        }
        if ((sorts & MULTIPOINT) != 0) {
            out.add("Mehrfachpunkt");
        }
        if ((sorts & (LINE | MULTILINE)) != 0) {
            out.add("Linie");
        }
        if ((sorts & POLYGON) != 0) {
            out.add("Fläche");
        }
        if ((sorts & COLLECTION) != 0) {
            out.add("Sammlung");
        }
        return out.isEmpty() ? "keine Geometrie" : String.join(" und ", out);
    }
}
