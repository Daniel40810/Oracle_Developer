package com.dan.oradev.raster;

import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.ByteOrder;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Types;
import java.util.List;

/**
 * Ein GeoRaster der Datenbank als Quelle der Karte. Ausschnitte kommen mit
 * {@code SDO_GEOR.getRasterSubset} über die offene Sitzung: je Pyramidenstufe
 * ein Fenster in Koordinaten des Rasters, die Zellen als BLOB. Ohne GDAL,
 * ohne zweite Verbindung.
 */
public final class GeoRasterSource implements RasterSource {

    /** Empfänger beim Öffnen; beide Aufrufe kommen auf dem EDT an. */
    public interface OpenCallback {
        void opened(GeoRasterSource source);

        void failed(String problem);
    }

    /** Mehr Bytes holt ein einzelner Ausschnitt nicht aus der Datenbank. */
    static final long MAX_BYTES = 384L * 1024 * 1024;
    /** Oracle legt die Zellen eines GeoRaster mit dem höchstwertigen Byte zuerst ab. */
    static final ByteOrder ORDER = ByteOrder.BIG_ENDIAN;

    private final SqlRunner runner;
    private final RasterRef ref;
    private final String table;
    private final String column;
    private final boolean subByte;
    private final long ultRow;
    private final long ultCol;
    private boolean rectified = true;
    private RasterMeta meta;
    private volatile String windowMode = "";

    private GeoRasterSource(SqlRunner runner, RasterRef ref, String table, String column, GeoRasterXml xml) {
        this.runner = runner;
        this.ref = ref;
        this.table = table;
        this.column = column;
        this.subByte = CellType.isSubByte(xml.getCellDepth());
        this.ultRow = xml.getUltRow();
        this.ultCol = xml.getUltCol();
    }

    // ------------------------------------------------------------------ Öffnen

    /** Wo ein GeoRaster liegt: Tabelle und Spalte zu Rasterdatentabelle und Nummer. */
    static String locateSql(RasterRef ref) {
        return "SELECT table_name, column_name FROM user_sdo_geor_sysdata WHERE rdt_table_name = "
                + RasterSql.literal(RasterTarget.upper(ref.getRdt())) + " AND raster_id = " + ref.getRasterId();
    }

    private static String where(String column, RasterRef ref) {
        return "t." + column + ".rasterDataTable = " + RasterSql.literal(RasterTarget.upper(ref.getRdt())) + " AND t." + column
                + ".rasterID = " + ref.getRasterId();
    }

    /** SRID, ob georeferenziert und entzerrt, und die Metadaten als Text. */
    static String metaSql(String table, String column, RasterRef ref) {
        String r = "t." + column;
        return "SELECT SDO_GEOR.getModelSRID(" + r + "), SDO_GEOR.isSpatialReferenced(" + r + "), SDO_GEOR.isRectified(" + r
                + "),\n       " + r + ".metadata.getClobVal()\nFROM " + table + " t WHERE " + where(column, ref);
    }

    /** Die Ausdehnung in Koordinaten des Rasters: kleinstes und größtes X und Y. */
    static String extentSql(String table, String column, RasterRef ref) {
        return "SELECT SDO_GEOM.SDO_MIN_MBR_ORDINATE(x.g, 1), SDO_GEOM.SDO_MIN_MBR_ORDINATE(x.g, 2),\n"
                + "       SDO_GEOM.SDO_MAX_MBR_ORDINATE(x.g, 1), SDO_GEOM.SDO_MAX_MBR_ORDINATE(x.g, 2)\n"
                + "FROM (SELECT SDO_GEOR.generateSpatialExtent(t." + column + ") AS g FROM " + table + " t WHERE "
                + where(column, ref) + ") x";
    }

    /**
     * Öffnet ein GeoRaster: sucht Tabelle und Spalte, liest Metadaten und Ausdehnung.
     *
     * @param label Name für Ebenenliste und Meldungen; {@code null}: Tabelle und Nummer
     */
    public static void open(final SqlRunner runner, final RasterRef ref, final String label, final OpenCallback callback) {
        if (runner == null) {
            callback.failed("Nicht verbunden");
            return;
        }
        if (ref == null || !ref.isValid()) {
            callback.failed("Kein gültiger Verweis auf ein GeoRaster");
            return;
        }
        runner.query(locateSql(ref), 5, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (rows.isEmpty() || rows.get(0)[0] == null || rows.get(0)[1] == null) {
                    callback.failed("Das GeoRaster " + ref + " steht nicht in USER_SDO_GEOR_SYSDATA: "
                            + "Es gehört einem anderen Schema oder ist nicht eingetragen");
                    return;
                }
                final String table = rows.get(0)[0];
                final String column = rows.get(0)[1];
                if (!RasterTarget.isName(table) || !RasterTarget.isName(column)) {
                    callback.failed("Tabelle oder Spalte des GeoRaster haben keinen einfachen Namen: " + table + "." + column);
                    return;
                }
                readMeta(runner, ref, table, column, label, callback);
            }

            @Override
            public void failed(OraError error) {
                callback.failed(error.firstLine());
            }
        });
    }

    private static void readMeta(final SqlRunner runner, final RasterRef ref, final String table, final String column,
                                 final String label, final OpenCallback callback) {
        runner.query(metaSql(table, column, ref), 2, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (rows.isEmpty()) {
                    callback.failed("Das GeoRaster " + ref + " gibt es in " + table + " nicht mehr");
                    return;
                }
                String[] r = rows.get(0);
                final GeoRasterXml xml;
                try {
                    xml = GeoRasterXml.parse(r[3]);
                } catch (IllegalArgumentException ex) {
                    callback.failed(ex.getMessage());
                    return;
                }
                final int srid = (int) number(r[0], 0);
                final boolean referenced = "TRUE".equalsIgnoreCase(r[1]);
                final String name = label != null && !label.isEmpty() ? label : table + " · " + ref.getRasterId();
                final GeoRasterSource source = new GeoRasterSource(runner, ref, table, column, xml);
                source.rectified = !"FALSE".equalsIgnoreCase(r[2]);
                if (!referenced) {
                    source.meta = new RasterMeta(name, xml.getRows(), xml.getCols(), xml.getBands(), xml.getCellType(),
                            xml.getNoData(), xml.getMaxLevel(), srid, null);
                    callback.opened(source);
                    return;
                }
                runner.query(extentSql(table, column, ref), 2, new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> ext) {
                        double[] e = null;
                        if (!ext.isEmpty() && ext.get(0)[0] != null) {
                            String[] x = ext.get(0);
                            e = new double[] {number(x[0], 0), number(x[1], 0), number(x[2], 0), number(x[3], 0)};
                        }
                        source.meta = new RasterMeta(name, xml.getRows(), xml.getCols(), xml.getBands(), xml.getCellType(),
                                xml.getNoData(), xml.getMaxLevel(), srid, e);
                        callback.opened(source);
                    }

                    @Override
                    public void failed(OraError error) {
                        callback.failed("Die Ausdehnung ließ sich nicht bestimmen: " + error.firstLine());
                    }
                });
            }

            @Override
            public void failed(OraError error) {
                callback.failed(error.firstLine());
            }
        });
    }

    private static double number(String s, double fallback) {
        try {
            return Double.parseDouble(s == null ? "" : s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ Angaben

    @Override
    public RasterMeta getMeta() { return meta; }
    public RasterRef getRef() { return ref; }
    public String getTable() { return table; }
    public String getColumn() { return column; }
    /**
     * {@code false}, wenn Oracle das Raster als nicht entzerrt führt. Die
     * Karte legt jedes Raster achsparallel in seine Ausdehnung; ein gedrehtes
     * liegt dann schief.
     */
    public boolean isRectified() { return rectified; }

    /**
     * Wie Oracle beim letzten Lesen das Fenster einer Pyramidenstufe gemeldet
     * hat: „Stufe" (im Zellraum der Stufe) oder „Stufe 0"; leer, solange
     * nichts gelesen ist. Für die Prüfläufe.
     */
    public String getWindowMode() { return windowMode; }

    /** Die Ebenen, die gelesen werden: bei drei und mehr Bändern die ersten drei (Rot, Grün, Blau), sonst die erste. */
    int bandsRead() {
        return meta.getBands() >= 3 ? 3 : 1;
    }

    @Override
    public String pyramidScript() {
        return "DECLARE\n"
                + "  gr SDO_GEORASTER;\n"
                + "BEGIN\n"
                + "  SELECT t." + column + " INTO gr FROM " + table + " t WHERE " + where(column, ref) + " FOR UPDATE;\n"
                + "  SDO_GEOR.generatePyramid(gr, 'resampling=BILINEAR');\n"
                + "  UPDATE " + table + " t SET t." + column + " = gr WHERE " + where(column, ref) + ";\n"
                + "END;\n/\n";
    }

    @Override
    public void dispose() {
        // nichts zu räumen: Jeder Ausschnitt gibt seinen BLOB selbst frei
    }

    // ------------------------------------------------------------------ Lesen

    /** Der Block, der einen Ausschnitt holt: Stufe und Fenster hinein, BLOB und gemeldetes Zellfenster heraus. */
    String subsetBlock() {
        String layers = bandsRead() == 3 ? "1-3" : "1";
        String storage = "interleaving=BIP,compression=NONE" + (subByte ? ",celldepth=8BIT_U" : "");
        return "DECLARE\n"
                + "  gr  SDO_GEORASTER;\n"
                + "  lb  BLOB;\n"
                + "  win SDO_NUMBER_ARRAY;\n"
                + "BEGIN\n"
                + "  SELECT t." + column + " INTO gr FROM " + table + " t WHERE " + where(column, ref) + ";\n"
                + "  DBMS_LOB.createTemporary(lb, TRUE);\n"
                + "  SDO_GEOR.getRasterSubset(gr, ?,\n"
                + "      SDO_GEOMETRY(2003, " + (meta.getSrid() > 0 ? String.valueOf(meta.getSrid()) : "NULL") + ", NULL,\n"
                + "          SDO_ELEM_INFO_ARRAY(1, 1003, 3), SDO_ORDINATE_ARRAY(?, ?, ?, ?)),\n"
                + "      " + RasterSql.literal(layers) + ", lb, win, " + RasterSql.literal(storage) + ");\n"
                + "  ? := lb;\n"
                + "  IF win IS NOT NULL THEN\n"
                + "    ? := win(1);\n"
                + "    ? := win(2);\n"
                + "    ? := win(3);\n"
                + "    ? := win(4);\n"
                + "  END IF;\n"
                + "END;";
    }

    /** Was aus einem gemeldeten Zellfenster und der Länge des BLOB folgt. */
    static final class Shape {
        int rows;
        int cols;
        double originX;
        double originY;
        String mode;
    }

    /**
     * Bestimmt Größe und Lage eines gelesenen Ausschnitts. Oracle meldet
     * das Zellfenster; ob im Zellraum der Pyramidenstufe oder der Stufe 0,
     * sagt die Dokumentation nicht. Die Zahl der gelieferten Zellen
     * entscheidet es.
     *
     * @param cells gelieferte Zellen je Band
     * @return die Form oder {@code null}, wenn keine Lesart zur Zahl der Zellen passt
     */
    static Shape shape(RasterMeta meta, int level, long r1, long c1, long r2, long c2, long cells) {
        long rows = r2 - r1 + 1;
        long cols = c2 - c1 + 1;
        long scale = 1L << level;
        double cw = meta.cellWidth();
        double ch = meta.cellHeight();
        Shape s = new Shape();
        if (rows > 0 && cols > 0 && rows * cols == cells) {
            s.rows = (int) rows;
            s.cols = (int) cols;
            s.originX = meta.getMinX() + c1 * cw * scale;
            s.originY = meta.getMaxY() - r1 * ch * scale;
            s.mode = "Stufe";
            return s;
        }
        if (level > 0 && rows > 0 && cols > 0) {
            long[] rowChoices = {rows / scale, (rows + scale - 1) / scale, r2 / scale - r1 / scale + 1};
            long[] colChoices = {cols / scale, (cols + scale - 1) / scale, c2 / scale - c1 / scale + 1};
            for (long rc : rowChoices) {
                for (long cc : colChoices) {
                    if (rc > 0 && cc > 0 && rc * cc == cells) {
                        s.rows = (int) rc;
                        s.cols = (int) cc;
                        s.originX = meta.getMinX() + c1 * cw;
                        s.originY = meta.getMaxY() - r1 * ch;
                        s.mode = "Stufe 0";
                        return s;
                    }
                }
            }
        }
        return null;
    }

    @Override
    public void read(final int level, double minX, double minY, double maxX, double maxY, final Callback callback) {
        if (meta == null || !meta.isGeoreferenced()) {
            callback.failed("Das Raster hat keine Georeferenz");
            return;
        }
        final int dbLevel = Math.max(0, Math.min(level, meta.getMaxLevel()));
        final int step = 1 << Math.min(12, Math.max(0, level - dbLevel));
        final double cw = meta.cellWidth() * (1L << dbLevel);
        final double ch = meta.cellHeight() * (1L << dbLevel);
        // aufs Raster beschneiden und um einen Hauch einrücken: Ein Fenster genau auf der Zellkante holt sonst die Nachbarzeile mit
        final double x0 = Math.max(minX, meta.getMinX()) + cw * 0.01;
        final double x1 = Math.min(maxX, meta.getMaxX()) - cw * 0.01;
        final double y0 = Math.max(minY, meta.getMinY()) + ch * 0.01;
        final double y1 = Math.min(maxY, meta.getMaxY()) - ch * 0.01;
        if (x1 <= x0 || y1 <= y0) {
            callback.done(null);
            return;
        }
        final int bands = bandsRead();
        final CellType type = meta.getCellType();
        double estimate = ((x1 - x0) / cw + 1) * ((y1 - y0) / ch + 1) * bands * type.bytes();
        if (estimate > MAX_BYTES) {
            callback.failed("Der Ausschnitt wäre " + Math.round(estimate / (1024 * 1024)) + " MB groß"
                    + (dbLevel < level ? ": Dem Raster fehlen die Pyramiden für diesen Blick. Weiter hineinzoomen oder "
                    + "Pyramiden anlegen (Menü der Ebene)" : ": weiter hineinzoomen"));
            return;
        }
        final String block = subsetBlock();
        runner.work((con, watch) -> {
            Blob blob = null;
            try (CallableStatement cs = con.prepareCall(block)) {
                cs.setInt(1, dbLevel);
                cs.setDouble(2, x0);
                cs.setDouble(3, y0);
                cs.setDouble(4, x1);
                cs.setDouble(5, y1);
                cs.registerOutParameter(6, Types.BLOB);
                for (int i = 7; i <= 10; i++) {
                    cs.registerOutParameter(i, Types.NUMERIC);
                }
                watch.statement(cs);
                cs.execute();
                blob = cs.getBlob(6);
                long r1 = cs.getLong(7);
                boolean noWindow = cs.wasNull();
                long c1 = cs.getLong(8);
                long r2 = cs.getLong(9);
                long c2 = cs.getLong(10);
                long length = blob == null ? 0 : blob.length();
                if (noWindow || length == 0) {
                    return null;
                }
                long perCell = (long) bands * type.bytes();
                Shape s = length % perCell == 0 ? shape(meta, dbLevel, r1, c1, r2, c2, length / perCell) : null;
                if (s != null) {
                    // Zellfenster auf die linke obere Zelle des Rasters beziehen; sie liegt fast immer bei (0, 0)
                    s.originX -= ultCol * meta.cellWidth();
                    s.originY += ultRow * meta.cellHeight();
                }
                if (s == null) {
                    throw new IllegalStateException("Die Antwort der Datenbank passt nicht zusammen: Fenster (" + r1 + ", " + c1
                            + ") bis (" + r2 + ", " + c2 + ") auf Stufe " + dbLevel + ", " + length + " Bytes für " + bands
                            + (bands == 1 ? " Band " : " Bänder ") + type.oracleName());
                }
                windowMode = dbLevel == 0 ? windowMode : s.mode;
                float[][] data;
                try (InputStream in = new BufferedInputStream(blob.getBinaryStream(), 1 << 16)) {
                    data = CellDecoder.decode(in, s.rows, s.cols, bands, type, ORDER, step);
                } catch (OutOfMemoryError ex) {
                    throw new IllegalStateException("Zu wenig Speicher für diesen Ausschnitt (" + length / (1024 * 1024)
                            + " MB): weiter hineinzoomen");
                }
                return new RasterGrid(CellDecoder.kept(s.rows, step), CellDecoder.kept(s.cols, step), data, s.originX, s.originY,
                        cw * step, ch * step, meta.getNoData(), dbLevel + Integer.numberOfTrailingZeros(step));
            } finally {
                if (blob != null) {
                    try {
                        blob.free();
                    } catch (java.sql.SQLException | RuntimeException ignore) {
                        // der temporäre BLOB endet spätestens mit der Sitzung
                    }
                }
            }
        }, false, new SqlRunner.WorkCallback<RasterGrid>() {
            @Override
            public void done(RasterGrid grid) {
                callback.done(grid);
            }

            @Override
            public void failed(OraError error) {
                callback.failed(error.firstLine());
            }
        });
    }
}
