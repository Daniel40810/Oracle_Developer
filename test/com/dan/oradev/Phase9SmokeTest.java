package com.dan.oradev;

import com.dan.fbutton.FButton;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.map.MapModel;
import com.dan.oradev.map.MapView;
import com.dan.oradev.map.RasterLayer;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.raster.CellDecoder;
import com.dan.oradev.raster.CellType;
import com.dan.oradev.raster.FileRasterSource;
import com.dan.oradev.raster.GeoRasterSource;
import com.dan.oradev.raster.GeoRasterXml;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterGrid;
import com.dan.oradev.raster.RasterMeta;
import com.dan.oradev.raster.RasterPainter;
import com.dan.oradev.raster.RasterRef;
import com.dan.oradev.raster.RasterSource;
import com.dan.oradev.raster.RasterStyle;
import com.dan.oradev.raster.RasterView;
import com.dan.oradev.raster.TiffPixels;
import com.dan.oradev.raster.TiffTags;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 9: Raster in der Karte. Zellen lesen, Metadaten,
 * Darstellung, die beiden Quellen (GeoRaster der Datenbank, Datei), die
 * Rasterebene mit Übersicht und Ausschnitt, Ebenenliste und die Kopplung ans
 * Grid. Datenbank und GDAL sind Stellvertreter ({@link FakeDb},
 * {@link FakeGdal}); gegen die echten prüft {@link Phase9Check}.
 */
public final class Phase9SmokeTest {

    private static int passed;
    private static int failed;

    private Phase9SmokeTest() { }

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
        final File home = Files.createTempDirectory("oradev-test9").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testCells();
        testXml();
        testPainter();
        testTiffPixels(home);
        testFileSource(home);
        testGeoRasterSource();
        testLayer();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Karte und Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testCanvas(home);
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Zellen, Metadaten

    private static void testCells() throws Exception {
        System.out.println("Zellen lesen");
        ByteBuffer b = ByteBuffer.allocate(2 * 3 * 2).order(ByteOrder.BIG_ENDIAN);
        for (int v : new int[] {1, 256, 65535, 7, 8, 9}) {
            b.putShort((short) v);
        }
        float[][] u16 = CellDecoder.decode(new ByteArrayInputStream(b.array()), 2, 3, 1, CellType.U16, ByteOrder.BIG_ENDIAN, 1);
        check("16 Bit ohne Vorzeichen, höchstwertiges Byte zuerst", Arrays.equals(u16[0], new float[] {1, 256, 65535, 7, 8, 9}));
        float[][] s16 = CellDecoder.decode(new ByteArrayInputStream(b.array()), 2, 3, 1, CellType.S16, ByteOrder.BIG_ENDIAN, 1);
        check("Dieselben Bytes mit Vorzeichen: 65535 wird -1", s16[0][2] == -1 && s16[0][1] == 256);
        ByteBuffer f = ByteBuffer.allocate(4 * 4 * 4).order(ByteOrder.BIG_ENDIAN);
        for (int i = 0; i < 16; i++) {
            f.putFloat(i * 1.5f);
        }
        float[][] every = CellDecoder.decode(new ByteArrayInputStream(f.array()), 4, 4, 1, CellType.F32, ByteOrder.BIG_ENDIAN, 2);
        check("Jede zweite Zeile und Spalte: aus 4 x 4 werden 2 x 2, und zwar die richtigen",
                Arrays.equals(every[0], new float[] {0f, 3f, 12f, 15f}) && CellDecoder.kept(5, 2) == 3 && CellDecoder.kept(4, 4) == 1);
        byte[] rgb = {10, 20, 30, (byte) 200, (byte) 210, (byte) 220};
        float[][] bip = CellDecoder.decode(new ByteArrayInputStream(rgb), 1, 2, 3, CellType.U8, ByteOrder.BIG_ENDIAN, 1);
        check("Drei Bänder je Zelle hintereinander werden auf drei Bänder verteilt", bip.length == 3 && bip[0][0] == 10
                && bip[1][0] == 20 && bip[2][0] == 30 && bip[0][1] == 200 && bip[2][1] == 220);
        ByteBuffer d = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN);
        d.putDouble(Math.PI).putDouble(-2.5);
        float[][] f64 = CellDecoder.decode(new ByteArrayInputStream(d.array()), 1, 2, 1, CellType.F64, ByteOrder.BIG_ENDIAN, 1);
        check("64-Bit-Gleitkomma wird gelesen", Math.abs(f64[0][0] - Math.PI) < 1e-6 && f64[0][1] == -2.5f);
        boolean eof = false;
        try {
            CellDecoder.decode(new ByteArrayInputStream(new byte[5]), 2, 3, 1, CellType.U16, ByteOrder.BIG_ENDIAN, 1);
        } catch (IOException ex) {
            eof = ex.getMessage().contains("enden vorzeitig");
        }
        check("Zu wenige Bytes: Fehler statt halber Daten", eof);
        check("Zelltypen von Oracle: 1BIT gilt beim Lesen als 8BIT_U, Unbekanntes als unbekannt", CellType.ofOracle("32BIT_REAL") == CellType.F32
                && CellType.ofOracle("1BIT") == CellType.U8 && CellType.isSubByte("4BIT") && !CellType.isSubByte("8BIT_U")
                && CellType.ofOracle("128BIT") == null && CellType.ofGdal("UInt16") == CellType.U16);
    }

    private static void testXml() {
        System.out.println("Metadaten eines GeoRaster");
        String xml = "<georasterMetadata xmlns=\"http://xmlns.oracle.com/spatial/georaster\">\n"
                + "  <objectInfo>\n    <rasterType>21001</rasterType>\n    <isBlank>false</isBlank>\n  </objectInfo>\n"
                + "  <rasterInfo>\n    <cellRepresentation>UNDEFINED</cellRepresentation>\n    <cellDepth>16BIT_S</cellDepth>\n"
                + "    <NODATA>\n      <value>-32768</value>\n    </NODATA>\n    <totalDimensions>3</totalDimensions>\n"
                + "    <dimensionSize type=\"ROW\">\n      <size>4000</size>\n    </dimensionSize>\n"
                + "    <dimensionSize type=\"COLUMN\">\n      <size>6000</size>\n    </dimensionSize>\n"
                + "    <dimensionSize type=\"BAND\">\n      <size>4</size>\n    </dimensionSize>\n"
                + "    <ULTCoordinate>\n      <row>0</row>\n      <column>0</column>\n      <band>0</band>\n    </ULTCoordinate>\n"
                + "    <blocking>\n      <type>REGULAR</type>\n      <totalRowBlocks>8</totalRowBlocks>\n    </blocking>\n"
                + "    <interleaving>BIP</interleaving>\n    <pyramid>\n      <type>DECREASE</type>\n"
                + "      <resampling>BILINEAR</resampling>\n      <maxLevel>5</maxLevel>\n    </pyramid>\n"
                + "    <compression>\n      <type>DEFLATE</type>\n    </compression>\n  </rasterInfo>\n</georasterMetadata>";
        GeoRasterXml x = GeoRasterXml.parse(xml);
        check("Größe, Bänder, Zelltyp, Pyramidenstufen, NODATA und Kompression aus dem XML von Oracle", x.getRows() == 4000
                && x.getCols() == 6000 && x.getBands() == 4 && x.getCellType() == CellType.S16 && x.getMaxLevel() == 5
                && x.getNoData() != null && x.getNoData() == -32768 && "DEFLATE".equals(x.getCompression()) && x.getUltRow() == 0);
        GeoRasterXml plain = GeoRasterXml.parse("<a><cellDepth>8BIT_U</cellDepth><dimensionSize type=\"ROW\"><size>10</size>"
                + "</dimensionSize><dimensionSize type=\"COLUMN\"><size>20</size></dimensionSize><pyramid><type>NONE</type></pyramid></a>");
        check("Ohne Bänder, Pyramiden und NODATA: ein Band, Stufe 0, kein Wert", plain.getBands() == 1 && plain.getMaxLevel() == 0
                && plain.getNoData() == null);
        boolean thrown = false;
        try {
            GeoRasterXml.parse("<a><cellDepth>8BIT_U</cellDepth></a>");
        } catch (IllegalArgumentException ex) {
            thrown = ex.getMessage().contains("keine Größe");
        }
        check("Metadaten ohne Größe werden gemeldet", thrown);
        RasterMeta m = new RasterMeta("X", 4000, 6000, 1, CellType.F32, null, 0, 25832, new double[] {600000, 6000000, 660000, 6040000});
        check("Zellgröße aus Ausdehnung und Größe; die Zusammenfassung nennt fehlende Pyramiden", m.cellWidth() == 10 && m.cellHeight() == 10
                && m.summary().equals("6000 × 4000 · 1 Band Float32 · SRID 25832 · ohne Pyramiden") && m.isGeoreferenced());
        RasterMeta none = new RasterMeta("Y", 10, 10, 3, CellType.U8, null, -1, 0, null);
        check("Ohne Ausdehnung gilt ein Raster als nicht georeferenziert; Dateien nennen keine Pyramiden", !none.isGeoreferenced()
                && none.summary().equals("10 × 10 · 3 Bänder Byte · ohne Georeferenz") && !none.knowsPyramids());
    }

    // ------------------------------------------------------------------ Darstellung

    private static RasterGrid plane(int n, double slopeX, double slopeY, Double noData) {
        float[] v = new float[n * n];
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) {
                // X nach Osten, Zeilen nach Süden: slopeY ist die Steigung nach Norden
                v[r * n + c] = (float) (100 + slopeX * c * 10 + slopeY * (n - 1 - r) * 10);
            }
        }
        return new RasterGrid(n, n, new float[][] {v}, 0, n * 10, 10, 10, noData, 0);
    }

    private static int brightness(int argb) {
        return ((argb >> 16) & 0xFF) + ((argb >> 8) & 0xFF) + (argb & 0xFF);
    }

    private static void testPainter() {
        System.out.println("Darstellung");
        RasterStyle style = new RasterStyle();
        style.setHillshade(false);
        style.setPalette(RasterStyle.Palette.GRAY);
        float[] v = {0, 50, 100, -9999};
        RasterGrid g = new RasterGrid(2, 2, new float[][] {v}, 0, 20, 10, 10, Double.valueOf(-9999), 0);
        float[] range = RasterPainter.range(g);
        BufferedImage img = RasterPainter.render(g, style, range, false, 1, 1, 1);
        check("Der Wertebereich lässt die Zellen ohne Daten aus", range[0] == 0 && range[1] == 100);
        check("Grauverlauf: Minimum dunkel, Maximum hell, die Mitte dazwischen", brightness(img.getRGB(0, 0)) < 60
                && brightness(img.getRGB(0, 1)) > 700 && brightness(img.getRGB(1, 0)) > 300 && brightness(img.getRGB(1, 0)) < 450);
        check("Zellen ohne Daten bleiben durchsichtig, alle anderen decken", (img.getRGB(1, 1) >>> 24) == 0 && (img.getRGB(0, 0) >>> 24) == 255);
        style.setPalette(RasterStyle.Palette.HEIGHT);
        BufferedImage hy = RasterPainter.render(g, style, range, false, 1, 1, 1);
        check("Der Farbverlauf Höhe beginnt grün und endet fast weiß", (hy.getRGB(0, 0) & 0xFFFFFF) == 0x2F6F5E
                && (hy.getRGB(0, 1) & 0xFFFFFF) == 0xF5F3EE);

        float[] r = {0, 255};
        float[] gr = {128, 0};
        float[] bl = {255, 64};
        RasterGrid color = new RasterGrid(1, 2, new float[][] {r, gr, bl}, 0, 10, 10, 10, null, 0);
        BufferedImage ci = RasterPainter.render(color, style, new float[] {0, 255}, true, 1, 1, 1);
        check("Drei Bänder zu 8 Bit werden unverändert Rot, Grün, Blau", (ci.getRGB(0, 0) & 0xFFFFFF) == 0x0080FF
                && (ci.getRGB(1, 0) & 0xFFFFFF) == 0xFF0040);
        float[] hi = {0, 1000};
        RasterGrid wide = new RasterGrid(1, 2, new float[][] {hi, hi, hi}, 0, 10, 10, 10, null, 0);
        BufferedImage wi = RasterPainter.render(wide, style, RasterPainter.range(wide), false, 1, 1, 1);
        check("Breitere Zelltypen werden auf ihren Wertebereich gespreizt", (wi.getRGB(0, 0) & 0xFFFFFF) == 0 && (wi.getRGB(1, 0) & 0xFFFFFF) == 0xFFFFFF);

        style.setPalette(RasterStyle.Palette.GRAY);
        style.setHillshade(true);
        // gleiche Höhe in der Mitte, aber einmal fällt der Hang nach Nordwesten (zum Licht), einmal nach Südosten
        RasterGrid toLight = plane(9, 1, -1, null);
        RasterGrid away = plane(9, -1, 1, null);
        float[] fixed = {0, 400};
        int lit = brightness(RasterPainter.render(toLight, style, fixed, false, 1, 1, 1).getRGB(4, 4));
        int shadow = brightness(RasterPainter.render(away, style, fixed, false, 1, 1, 1).getRGB(4, 4));
        style.setHillshade(false);
        int flat = brightness(RasterPainter.render(toLight, style, fixed, false, 1, 1, 1).getRGB(4, 4));
        check("Schummerung: Der Hang zum Licht (Nordwesten) ist heller als ohne, der abgewandte dunkler (" + lit + " > " + flat
                + " > " + shadow + ")", lit > flat && flat > shadow);
        style.setHillshade(true);
        RasterGrid level = plane(9, 0, 0, null);
        int even = brightness(RasterPainter.render(level, style, fixed, false, 1, 1, 1).getRGB(4, 4));
        check("Ebenes Gelände behält mit Schummerung seine Farbe", Math.abs(even - flat) <= 3);
        RasterGrid gentle = plane(9, -0.05, 0.05, null);
        int soft = brightness(RasterPainter.render(gentle, style, fixed, false, 1, 1, 1).getRGB(4, 4));
        int strong = brightness(RasterPainter.render(gentle, style, fixed, false, 1, 1, 4).getRGB(4, 4));
        check("Überhöhung verstärkt den Schatten eines sanften Hangs (" + strong + " < " + soft + ")", strong < soft - 10);
        style.setOpacity(0.02f);
        check("Die Deckkraft bleibt zwischen 10 und 100 Prozent", style.getOpacity() == 0.1f);
    }

    // ------------------------------------------------------------------ Dateien

    private static float hill(int x, int y, int width, int height) {
        double dx = (x - width / 2.0) / width;
        double dy = (y - height / 2.0) / height;
        return (float) (120 * Math.exp(-6 * (dx * dx + dy * dy)));
    }

    private static void testTiffPixels(File home) throws Exception {
        System.out.println("Zellen aus einem TIFF");
        File tif = new File(home, "hoehe.tif");
        TestTiff.writeFloat(tif, 400, 300, 620000, 5990000, 10, 25832, -9999.0);
        TiffPixels px = TiffPixels.open(tif);
        check("Schlichtes TIFF öffnet: Größe, ein Band, Float32", px.getWidth() == 400 && px.getHeight() == 300 && px.getSamples() == 1
                && px.getType() == CellType.F32);
        float[][] all = px.read(0, 299, 0, 399, 1, 1);
        check("Alle Zellen stimmen mit der geschriebenen Funktion überein", all[0][150 * 400 + 200] == hill(200, 150, 400, 300)
                && all[0][299 * 400 + 399] == hill(399, 299, 400, 300) && all[0][0] == -9999f && all[0][2 * 400 + 5] == hill(5, 2, 400, 300));
        float[][] part = px.read(100, 139, 200, 259, 1, 1);
        check("Ein Ausschnitt beginnt an der richtigen Zeile und Spalte", part[0].length == 40 * 60 && part[0][0] == hill(200, 100, 400, 300)
                && part[0][39 * 60 + 59] == hill(259, 139, 400, 300));
        float[][] thin = px.read(0, 299, 0, 399, 8, 1);
        check("Mit Schritt 8 bleibt jede achte Zeile und Spalte", thin[0].length == 38 * 50 && thin[0][1] == hill(8, 0, 400, 300)
                && thin[0][50 + 2] == hill(16, 8, 400, 300));
        File rgb = new File(home, "bild.tif");
        TestTiff.writeRgb(rgb, 30, 20, 620000, 5990000, 10, 25832);
        TiffPixels cp = TiffPixels.open(rgb);
        float[][] c = cp.read(0, 19, 0, 29, 1, 3);
        check("Farbbild: drei Bänder, je Zelle hintereinander", cp.getSamples() == 3 && cp.getType() == CellType.U8 && c.length == 3
                && c[0][29] == 255 && c[1][19 * 30] == 255 && c[2][7] == 128 && c[0][0] == 0);
        String why = "";
        try {
            TiffPixels.open(packed(home, tif));
        } catch (IOException ex) {
            why = ex.getMessage();
        }
        check("Ein komprimiertes TIFF lehnt der eigene Leser ab und sagt warum", "komprimiert".equals(why));
        File text = new File(home, "kein.tif");
        Files.write(text.toPath(), "ncols 4\nnrows 3\n".getBytes("UTF-8"));
        boolean no = false;
        try {
            TiffPixels.open(text);
        } catch (IOException ex) {
            no = true;
        }
        check("Was kein TIFF ist, wird abgelehnt", no);
    }

    /** Eine Kopie, deren Verzeichnis LZW behauptet: So sieht der Leser ein komprimiertes TIFF. */
    private static File packed(File home, File tif) throws IOException {
        byte[] bytes = Files.readAllBytes(tif.toPath());
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int ifd = b.getInt(4);
        int n = b.getShort(ifd) & 0xFFFF;
        for (int e = 0; e < n; e++) {
            int at = ifd + 2 + e * 12;
            if ((b.getShort(at) & 0xFFFF) == 259) {
                b.putShort(at + 8, (short) 5);
            }
        }
        File out = new File(home, "gepackt.tif");
        Files.write(out.toPath(), bytes);
        return out;
    }

    private static GdalSetup fakeSetup(File home, File log) {
        final List<GdalInstall> list = new ArrayList<GdalInstall>();
        list.add(FakeGdal.install(new File(home, "progs/QGIS 3.44.3/bin"), "3.11.3", false, false, "", log));
        GdalSetup s = new GdalSetup(new Settings(new File(home, "gdal9.properties")), () -> list);
        s.scan();
        return s;
    }

    /** Wartet auf das Öffnen einer Datei; Ergebnis ist die Quelle oder der Fehlertext. */
    private static Object[] openFile(File file, RasterFile info, GdalSetup setup, int epsg) throws Exception {
        final Object[] result = new Object[2];
        FileRasterSource.open(file, info, setup, epsg, new FileRasterSource.OpenCallback() {
            @Override
            public void opened(FileRasterSource source) {
                result[0] = source;
            }

            @Override
            public void failed(String problem) {
                result[1] = problem;
            }
        });
        waitFor(() -> result[0] != null || result[1] != null, 20000);
        return result;
    }

    private static final class Got implements RasterSource.Callback {
        RasterGrid grid;
        String problem;
        boolean done;

        @Override
        public void done(RasterGrid g) {
            grid = g;
            done = true;
        }

        @Override
        public void failed(String p) {
            problem = p;
            done = true;
        }
    }

    private static Got read(RasterSource s, int level, double x0, double y0, double x1, double y1) throws Exception {
        final Got got = new Got();
        ui(() -> s.read(level, x0, y0, x1, y1, got));
        waitFor(() -> got.done, 20000);
        return got;
    }

    private static void testFileSource(File home) throws Exception {
        System.out.println("Datei als Quelle");
        File tif = new File(home, "hoehe.tif");
        RasterFile info = TiffTags.read(tif);
        Object[] o = openFile(tif, info, null, 0);
        FileRasterSource src = (FileRasterSource) o[0];
        check("Ein schlichtes GeoTIFF öffnet ohne GDAL", src != null && !src.isConverted() && src.getNote().isEmpty());
        RasterMeta m = src.getMeta();
        check("Lage, SRID und NODATA stammen aus der Datei", m.getSrid() == 25832 && m.getMinX() == 620000 && m.getMaxY() == 5990000
                && m.getMaxX() == 624000 && m.getMinY() == 5987000 && m.getNoData() == -9999 && m.cellWidth() == 10 && !m.knowsPyramids());
        Got all = read(src, 0, 0, 0, 1e9, 1e9);
        check("Ein Fenster über alles hinaus liefert das ganze Raster", all.grid != null && all.grid.getCols() == 400 && all.grid.getRows() == 300
                && all.grid.getOriginX() == 620000 && all.grid.getOriginY() == 5990000 && all.grid.value(0, 150, 200) == hill(200, 150, 400, 300));
        Got part = read(src, 0, 622005, 5988505, 622995, 5988995);
        check("Ein Fenster liefert genau die Zellen, die es berührt, und sagt, wo sie liegen", part.grid != null && part.grid.getCols() == 100
                && part.grid.getRows() == 50 && part.grid.getOriginX() == 622000 && part.grid.getOriginY() == 5989000
                && part.grid.value(0, 0, 0) == hill(200, 100, 400, 300) && part.grid.getCellWidth() == 10);
        Got coarse = read(src, 2, 621015, 5987000, 624000, 5989985);
        check("Stufe 2 liest jede vierte Zelle und rastet auf das Gitter der Stufe ein", coarse.grid != null && coarse.grid.getLevel() == 2
                && coarse.grid.getCellWidth() == 40 && coarse.grid.getOriginX() == 621000 && coarse.grid.getOriginY() == 5990000
                && coarse.grid.value(0, 1, 1) == hill(104, 4, 400, 300));
        Got outside = read(src, 0, 100, 100, 200, 200);
        check("Ein Fenster neben dem Raster liefert nichts, ohne Fehler", outside.done && outside.grid == null && outside.problem == null);

        File packed = new File(home, "gepackt.tif");
        Object[] noGdal = openFile(packed, info, null, 0);
        check("Komprimiert und kein GDAL: klare Absage mit Grund", noGdal[0] == null && String.valueOf(noGdal[1]).contains("braucht GDAL")
                && String.valueOf(noGdal[1]).contains("komprimiert"));
        File log = new File(home, "aufrufe9.log");
        GdalSetup setup = fakeSetup(home, log);
        Object[] conv = openFile(packed, info, setup, 0);
        FileRasterSource cs = (FileRasterSource) conv[0];
        String calls = log.isFile() ? new String(Files.readAllBytes(log.toPath()), "UTF-8") : "";
        check("Mit GDAL wird die Datei in ein schlichtes TIFF umgewandelt", cs != null && cs.isConverted()
                && "mit GDAL umgewandelt".equals(cs.getNote()) && calls.contains("gdal_translate") && calls.contains("COMPRESS=NONE")
                && calls.contains("TILED=NO"));
        Got cg = cs == null ? new Got() : read(cs, 0, 0, 0, 1e9, 1e9);
        check("Die umgewandelte Datei liefert Zellen", cg.grid != null && cg.grid.getCols() == 40 && cg.grid.getRows() == 30);
        Object[] warp = openFile(tif, info, setup, 4326);
        FileRasterSource ws = (FileRasterSource) warp[0];
        calls = new String(Files.readAllBytes(log.toPath()), "UTF-8");
        check("Anderes Koordinatensystem als die Karte: gdalwarp rechnet um, die Quelle meldet das neue System", ws != null
                && ws.getMeta().getSrid() == 4326 && "nach EPSG:4326 umgerechnet".equals(ws.getNote()) && calls.contains("gdalwarp")
                && calls.contains("EPSG:4326") && ws.getMeta().getMinX() == 10.5);
        File tmpDir = new File(System.getProperty("java.io.tmpdir"));
        final int before = count(tmpDir);
        ui(() -> {
            src.dispose();
            if (cs != null) {
                cs.dispose();
            }
            if (ws != null) {
                ws.dispose();
            }
        });
        check("Freigeben räumt die Zwischendateien weg", waitFor(() -> count(tmpDir) == before - 2, 5000));
        RasterFile bare = TiffTags.read(tif);
        File plainNo = new File(home, "ohne-lage.tif");
        TestTiff.writeFloat(plainNo, 20, 20, 0, 0, 1, 0, null);
        Object[] noRef = openFile(plainNo, TiffTags.read(plainNo), setup, 0);
        check("Eine Datei ohne Georeferenz kommt nicht auf die Karte", noRef[0] == null && String.valueOf(noRef[1]).contains("keine Georeferenz")
                && bare.isGeoreferenced());
    }

    private static int count(File dir) {
        String[] names = dir.list((d, n) -> n.startsWith("oradev-karte-"));
        return names == null ? 0 : names.length;
    }

    // ------------------------------------------------------------------ GeoRaster

    private static OraSession open(FakeDb db, String name) throws Exception {
        ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setService("pdborcl");
        p.setUser("demo");
        return cm.open(p, "x".toCharArray());
    }

    private static Object[] openRaster(SqlRunner runner, long id, String rdt) throws Exception {
        final Object[] result = new Object[2];
        ui(() -> GeoRasterSource.open(runner, new RasterRef(rdt, id), null, new GeoRasterSource.OpenCallback() {
            @Override
            public void opened(GeoRasterSource source) {
                result[0] = source;
            }

            @Override
            public void failed(String problem) {
                result[1] = problem;
            }
        }));
        waitFor(() -> result[0] != null || result[1] != null, 8000);
        return result;
    }

    private static void testGeoRasterSource() throws Exception {
        System.out.println("GeoRaster als Quelle");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "raster9"));
        Object[] o = openRaster(runner, 1, "gr_simple_rdt");
        final GeoRasterSource src = (GeoRasterSource) o[0];
        check("Das GeoRaster wird über Rasterdatentabelle und Nummer gefunden", src != null && "GR_SIMPLE".equals(src.getTable())
                && "RASTER".equals(src.getColumn()));
        RasterMeta m = src.getMeta();
        check("Größe, Zelltyp, SRID, Ausdehnung, Pyramidenstufen und NODATA sind gelesen", m.getRows() == 1600 && m.getCols() == 2400
                && m.getCellType() == CellType.F32 && m.getSrid() == 25832 && m.getMinX() == 620000 && m.getMaxY() == 5990000
                && m.getMaxLevel() == 2 && m.getNoData() == -9999 && m.cellWidth() == 2.5 && "GR_SIMPLE · 1".equals(m.getLabel()));
        final FakeDb.FakeRaster fr = db.rasters.get(1L);

        Got part = read(src, 0, 622000, 5988000, 622100, 5988050);
        check("Stufe 0: Der Ausschnitt deckt das Fenster und liegt auf dem Zellgitter", part.grid != null && part.grid.getCols() == 40
                && part.grid.getRows() == 20 && part.grid.getOriginX() == 622000 && part.grid.getOriginY() == 5988050
                && part.grid.getCellWidth() == 2.5 && part.grid.getLevel() == 0);
        check("Die Werte sind die der Zellen an dieser Stelle (höchstwertiges Byte zuerst)", part.grid != null
                && part.grid.value(0, 0, 0) == (float) fr.value(780, 800, 0) && part.grid.value(0, 19, 39) == (float) fr.value(799, 839, 0));
        String block = db.executed.get(db.executed.size() - 1);
        check("Gelesen wird mit SDO_GEOR.getRasterSubset: Fenster als Rechteck im SRID des Rasters, ein Band, ohne Kompression",
                block.contains("SDO_GEOR.getRasterSubset(gr, ?,") && block.contains("SDO_GEOMETRY(2003, 25832, NULL")
                && block.contains("SDO_ELEM_INFO_ARRAY(1, 1003, 3)") && block.contains("'1', lb, win, 'interleaving=BIP,compression=NONE'")
                && block.contains("DBMS_LOB.createTemporary(lb, TRUE)") && block.contains("rasterDataTable = 'GR_SIMPLE_RDT'"));

        Got lvl2 = read(src, 2, 620000, 5986000, 626000, 5990000);
        check("Stufe 2 liest die Pyramide: ein Sechzehntel der Zellen, viermal so große Zellen", lvl2.grid != null && lvl2.grid.getCols() == 600
                && lvl2.grid.getRows() == 400 && lvl2.grid.getCellWidth() == 10 && lvl2.grid.getLevel() == 2
                && lvl2.grid.getOriginX() == 620000 && lvl2.grid.getOriginY() == 5990000
                && lvl2.grid.value(0, 100, 200) == (float) fr.value(400, 800, 0) && "Stufe".equals(src.getWindowMode()));
        db.rasterWindowMode = "Stufe 0";
        Got other = read(src, 2, 621000, 5987000, 623000, 5989000);
        db.rasterWindowMode = "Stufe";
        Got same = read(src, 2, 621000, 5987000, 623000, 5989000);
        check("Meldet die Datenbank das Zellfenster einer Stufe in Zellen der Stufe 0, kommt dasselbe heraus", other.grid != null
                && same.grid != null && other.grid.getCols() == same.grid.getCols() && other.grid.getRows() == same.grid.getRows()
                && other.grid.getOriginX() == same.grid.getOriginX() && other.grid.getOriginY() == same.grid.getOriginY()
                && Arrays.equals(other.grid.getBand(0), same.grid.getBand(0)) && same.grid.getOriginX() == 621000);
        int reads = db.rasterReads.size();
        Got deep = read(src, 4, 620000, 5986000, 626000, 5990000);
        String last = db.rasterReads.get(db.rasterReads.size() - 1);
        check("Stufe 4 gibt es nicht: Gelesen wird die höchste vorhandene (2), das Programm verkleinert selbst", deep.grid != null
                && deep.grid.getLevel() == 4 && deep.grid.getCols() == 150 && deep.grid.getRows() == 100 && deep.grid.getCellWidth() == 40
                && last.startsWith("1 2 ") && db.rasterReads.size() == reads + 1
                && deep.grid.value(0, 10, 20) == (float) fr.value(160, 320, 0));
        Got corner = read(src, 0, 620000, 5989990, 620030, 5990000);
        check("NODATA reist mit: Die Ecke ohne Daten gilt als leer", corner.grid != null && corner.grid.isNoData(corner.grid.value(0, 0, 0))
                && !corner.grid.isNoData(corner.grid.value(0, 0, 9)));
        Got outside = read(src, 0, 100, 100, 200, 200);
        check("Ein Fenster neben dem Raster fragt die Datenbank gar nicht erst", outside.done && outside.grid == null
                && db.rasterReads.size() == reads + 2);
        check("Jeder temporäre BLOB ist wieder freigegeben", db.openBlobs == 0);

        final GeoRasterSource rgb = (GeoRasterSource) openRaster(runner, 5, "GR_SIMPLE_RDT")[0];
        Got c = read(rgb, 0, 621000, 5987000, 624000, 5989000);
        String rgbBlock = db.executed.get(db.executed.size() - 1);
        check("Farbbild: die ersten drei Ebenen, je Zelle hintereinander", c.grid != null && c.grid.getBandCount() == 3
                && rgbBlock.contains("'1-3'") && c.grid.value(0, 0, 299) == 255 && c.grid.value(1, 199, 0) == 255 && c.grid.value(2, 50, 50) == 128);
        final GeoRasterSource geo = (GeoRasterSource) openRaster(runner, 4, "GR_SIMPLE_RDT")[0];
        Got g = read(geo, 0, 10.75, 54.0, 10.76, 54.01);
        final FakeDb.FakeRaster f4 = db.rasters.get(4L);
        check("16 Bit ohne Vorzeichen in Grad: Werte und Lage stimmen", g.grid != null && g.grid.getCols() == 40 && g.grid.getRows() == 40
                && Math.abs(g.grid.getOriginX() - 10.75) < 1e-9 && Math.abs(g.grid.getOriginY() - 54.01) < 1e-9
                && g.grid.value(0, 0, 0) == (float) f4.value(160, 200, 0));
        final GeoRasterSource bare = (GeoRasterSource) openRaster(runner, 6, "GR_SIMPLE_RDT")[0];
        Got b = bare == null ? new Got() : read(bare, 0, 0, 0, 10, 10);
        check("Ein Raster ohne Georeferenz öffnet, gilt aber als nicht darstellbar", bare != null && !bare.getMeta().isGeoreferenced()
                && b.problem != null && b.problem.contains("keine Georeferenz"));
        Object[] missing = openRaster(runner, 77, "GR_SIMPLE_RDT");
        check("Ein unbekanntes Raster wird gemeldet", missing[0] == null && String.valueOf(missing[1]).contains("USER_SDO_GEOR_SYSDATA"));
        Object[] bad = openRaster(runner, 1, "x; drop table y");
        check("Ein Verweis mit unsauberem Tabellennamen geht nicht an die Datenbank", bad[0] == null
                && String.valueOf(bad[1]).contains("Kein gültiger Verweis"));

        FakeDb.FakeRaster huge = new FakeDb.FakeRaster();
        huge.id = 9;
        huge.rows = 60000;
        huge.cols = 60000;
        huge.srid = 25832;
        huge.extent = new double[] {500000, 5900000, 560000, 5960000};
        db.rasters.put(9L, huge);
        final GeoRasterSource big = (GeoRasterSource) openRaster(runner, 9, "GR_SIMPLE_RDT")[0];
        int before = db.rasterReads.size();
        Got tooBig = read(big, 6, 500000, 5900000, 560000, 5960000);
        check("Großes Raster ohne Pyramiden: keine Gigabytes über die Leitung, sondern der Rat zu Pyramiden", tooBig.problem != null
                && tooBig.problem.contains("fehlen die Pyramiden") && db.rasterReads.size() == before);
        final MapModel bigModel = new MapModel();
        final RasterLayer[] bl = new RasterLayer[1];
        ui(() -> bl[0] = bigModel.showRaster("raster:9", "Groß", big));
        check("Als Ebene: Die Übersicht scheitert mit diesem Rat, aber hineingezoomt lädt der Ausschnitt trotzdem", waitFor(
                () -> !bl[0].isLoading() && bl[0].getProblem().contains("fehlen die Pyramiden"), 5000) && bl[0].getOverview() == null);
        ui(() -> bl[0].ensure(530000, 5930000, 530800, 5930600, 1));
        check("  … und danach ist die Meldung weg, der Wertebereich stammt aus dem Ausschnitt", waitFor(() -> !bl[0].isLoading()
                && bl[0].getDetail() != null, 5000) && bl[0].getProblem().isEmpty() && bl[0].getRange() != null
                && bl[0].getDetail().getLevel() == 0 && bl[0].getDetail().getCols() > 800);
        ui(bigModel::clear);
        check("Das Pyramiden-Skript sperrt die Zeile, baut die Pyramiden und schreibt zurück, ohne COMMIT", big.pyramidScript().contains(
                "FOR UPDATE") && big.pyramidScript().contains("SDO_GEOR.generatePyramid(gr, 'resampling=BILINEAR')")
                && big.pyramidScript().contains("rasterID = 9") && !big.pyramidScript().toUpperCase().contains("COMMIT"));
        db.rasterReadError = "ORA-13464: Fehler beim Laden von GeoRaster-Daten";
        Got err = read(src, 0, 622000, 5988000, 622100, 5988050);
        check("Ein Fehler der Datenbank kommt als Meldung an, der BLOB bleibt nicht liegen", err.problem != null
                && err.problem.contains("ORA-13464") && db.openBlobs == 0);
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Rasterebene und Modell

    private static GeoRasterSource source(SqlRunner runner, long id) throws Exception {
        return (GeoRasterSource) openRaster(runner, id, "GR_SIMPLE_RDT")[0];
    }

    private static boolean idle(RasterLayer l) {
        return !l.isLoading();
    }

    private static void testLayer() throws Exception {
        System.out.println("Rasterebene");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "ebene9"));
        final MapModel model = new MapModel();
        final int[] changes = new int[1];
        ui(() -> model.addListener(new MapModel.Listener() {
            @Override
            public void layersChanged() {
                changes[0]++;
            }

            @Override
            public void selectionChanged(MapLayer layer, int row, Object source) { }
        }));
        final GeoRasterSource s1 = source(runner, 1);
        final RasterLayer[] l = new RasterLayer[1];
        ui(() -> l[0] = model.showRaster("raster:1", "Höhen", s1));
        check("Die Ebene lädt zuerst eine Übersicht des ganzen Rasters auf einer groben Stufe", waitFor(() -> l[0].getOverview() != null, 5000)
                && l[0].getOverview().getLevel() == 2 && l[0].getOverview().getCols() == 600 && l[0].getReadCount() == 1);
        check("Der Wertebereich für den Farbverlauf stammt aus der Übersicht, ohne NODATA", l[0].getRange() != null
                && l[0].getRange()[0] > -20 && l[0].getRange()[1] > 110 && l[0].getRange()[1] <= 135);
        check("Das Raster bestimmt das Koordinatensystem der Karte", model.hasSpace() && model.getSrid() == 25832 && !model.isGeodetic()
                && "eben (SRID 25832)".equals(model.spaceText()) && model.fits(l[0]));

        ui(() -> l[0].ensure(620000, 5986000, 626000, 5990000, 10));
        check("Ganz herausgezoomt reicht die Übersicht: kein weiteres Lesen", l[0].getReadCount() == 1 && l[0].getDetail() == null);
        ui(() -> l[0].ensure(622000, 5988000, 623000, 5988600, 2.5));
        check("Näher heran: Die Ebene holt den sichtbaren Ausschnitt in voller Auflösung, mit Rand", waitFor(() -> l[0].getDetail() != null
                && idle(l[0]), 5000) && l[0].getDetail().getLevel() == 0 && l[0].getDetail().getMinX() == 621800
                && l[0].getDetail().getMaxX() == 623200 && l[0].getReadCount() == 2);
        ui(() -> l[0].ensure(622100, 5988050, 623100, 5988650, 2.5));
        check("Ein kleiner Schritt bleibt im Rand: kein neues Lesen", l[0].getReadCount() == 2);
        ui(() -> l[0].ensure(624000, 5988000, 625000, 5988600, 2.5));
        check("Ein großer Schritt lädt den neuen Ausschnitt", waitFor(() -> idle(l[0]) && l[0].getReadCount() == 3, 5000)
                && l[0].getDetail().getMinX() == 623800);
        ui(() -> l[0].ensure(622000, 5987000, 625000, 5989000, 5));
        check("Halb herausgezoomt: Stufe 1", waitFor(() -> idle(l[0]) && l[0].getReadCount() == 4, 5000) && l[0].getDetail().getLevel() == 1
                && l[0].getDetail().getCellWidth() == 5);
        ui(() -> l[0].ensure(620000, 5986000, 626000, 5990000, 12));
        check("Wieder ganz heraus: Der Ausschnitt wird verworfen, die Übersicht trägt", l[0].getDetail() == null && l[0].getReadCount() == 4);

        db.rasterReadMillis = 150;
        ui(() -> {
            l[0].ensure(620500, 5986500, 621000, 5986800, 2.5);
            l[0].ensure(621500, 5986500, 622000, 5986800, 2.5);
            l[0].ensure(622500, 5986500, 623000, 5986800, 2.5);
            l[0].ensure(623500, 5986500, 624000, 5986800, 2.5);
        });
        check("Vier Wünsche kurz nacheinander: Nur der erste und der letzte werden gelesen", waitFor(() -> idle(l[0])
                && l[0].getDetail() != null && l[0].getDetail().getMinX() == 623400, 5000) && l[0].getReadCount() == 6);
        db.rasterReadMillis = 0;
        float[] at = l[0].valueAt(623600, 5986600);
        check("Der Zellwert an einer Stelle kommt aus dem feinsten Bild", at != null && at.length == 1
                && at[0] == (float) db.rasters.get(1L).value(1360, 1440, 0) && l[0].valueAt(100, 100) == null);
        check("In der Ecke ohne Daten gibt es keinen Wert", l[0].valueAt(620005, 5989995) == null);

        db.rasterReadError = "ORA-01555: Snapshot zu alt";
        ui(() -> l[0].ensure(620500, 5989000, 621000, 5989300, 2.5));
        check("Scheitert das Lesen, nennt die Ebene den Grund und zeigt weiter die Übersicht", waitFor(() -> idle(l[0])
                && l[0].getProblem().contains("ORA-01555"), 5000) && l[0].getOverview() != null);
        ui(() -> l[0].ensure(620500, 5989000, 621000, 5989300, 2.5));
        check("Der nächste Versuch gelingt, die Meldung verschwindet", waitFor(() -> idle(l[0]) && l[0].getProblem().isEmpty(), 5000));

        // Geometrien dazu
        final ResultCursor[] utm = new ResultCursor[1];
        final ResultCursor[] deg = new ResultCursor[1];
        runQuery(runner, "SELECT * FROM utm", utm);
        runQuery(runner, "SELECT * FROM network_edges", deg);
        final MapLayer[] v = new MapLayer[2];
        ui(() -> {
            v[0] = model.show("UTM", "UTM", utm[0]);
            v[1] = model.show("Grad", "Grad", deg[0]);
        });
        check("Geometrien im SRID des Rasters passen, Länge/Breite nicht: Das Raster führt", model.fits(v[0]) && !model.fits(v[1])
                && model.getLeader() == v[0]);
        final GeoRasterSource s4 = source(runner, 4);
        final GeoRasterSource s5 = source(runner, 5);
        final RasterLayer[] more = new RasterLayer[2];
        ui(() -> {
            more[0] = model.showRaster("raster:4", "Grad-Raster", s4);
            more[1] = model.showRaster("raster:5", "Luftbild", s5);
        });
        check("Ein zweites Raster in Grad passt nicht zum ersten, eines im selben SRID schon", !model.fits(more[0]) && model.fits(more[1])
                && more[0].isGeodetic() && more[1].isColorImage() && !l[0].isColorImage());
        check("Das Farbbild braucht keine Stufe: Seine Übersicht ist schon die volle Auflösung", waitFor(() -> more[1].getOverview() != null, 5000)
                && more[1].getOverview().getLevel() == 0 && more[1].getOverview().getBandCount() == 3);
        ui(() -> model.remove(l[0]));
        ui(() -> model.remove(more[1]));
        check("Ohne das erste Raster führt das in Grad: Jetzt passen die Geometrien in Länge/Breite", model.isGeodetic()
                && model.getSrid() == 4326 && model.fits(v[1]) && !model.fits(v[0]) && model.fits(more[0])
                && "Länge/Breite (SRID 4326)".equals(model.spaceText()));
        ui(() -> {
            more[0].setPalette(RasterStyle.Palette.SPECTRUM);
            more[0].setOpacity(0.5f);
            more[0].setHillshade(false);
        });
        final GeoRasterSource again = source(runner, 4);
        final RasterLayer[] repl = new RasterLayer[1];
        ui(() -> repl[0] = model.showRaster("raster:4", "Grad-Raster", again));
        check("Dieselbe Quelle noch einmal ersetzt die Ebene und behält ihre Darstellung", model.getRasters().size() == 1
                && repl[0] != more[0] && repl[0].getStyle().getPalette() == RasterStyle.Palette.SPECTRUM
                && repl[0].getStyle().getOpacity() == 0.5f && !repl[0].getStyle().isHillshade());
        ui(model::clear);
        check("Leeren nimmt Geometrien und Raster von der Karte", model.getRasters().isEmpty() && model.getLayers().isEmpty() && !model.hasSpace());
        check("Die Karte hat bei jedem Schritt Bescheid bekommen", changes[0] > 15);
        runner.shutdown();
    }

    private static void runQuery(SqlRunner runner, String sql, final ResultCursor[] out) throws Exception {
        final Object owner = new Object();
        ui(() -> runner.run(owner, com.dan.oradev.sql.SqlScriptSplitter.split(sql), false, new com.dan.oradev.sql.RunListener() {
            @Override
            public void statementStarted(com.dan.oradev.sql.SqlStatement st, int index, int total) { }

            @Override
            public void message(Tone tone, String text) { }

            @Override
            public void resultSet(ResultCursor cursor) {
                out[0] = cursor;
            }

            @Override
            public void statementFailed(com.dan.oradev.sql.SqlStatement st, com.dan.oradev.sql.OraError error) { }

            @Override
            public void statementDone(com.dan.oradev.sql.SqlStatement st, boolean ok, long millis, int rows) { }

            @Override
            public void finished(int statements, int errors, long millis, boolean cancelled) { }
        }));
        waitFor(() -> out[0] != null, 5000);
    }

    // ------------------------------------------------------------------ Karte

    private static void shot(final java.awt.Component c, String name) {
        String dir = System.getProperty("oradev.shots");
        if (dir == null || dir.isEmpty()) {
            return;
        }
        try {
            final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Thread.sleep(600);
            SwingUtilities.invokeAndWait(() -> {
                java.awt.Graphics2D g = img.createGraphics();
                c.paint(g);
                g.dispose();
            });
            javax.imageio.ImageIO.write(img, "png", new File(dir, name + ".png"));
        } catch (Exception ex) {
            System.out.println("  --    Bild " + name + " nicht geschrieben: " + ex.getMessage());
        }
    }

    private static BufferedImage paint(final java.awt.Component c) throws Exception {
        final BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        ui(() -> {
            java.awt.Graphics2D g = img.createGraphics();
            c.paint(g);
            g.dispose();
        });
        return img;
    }

    private static int dist(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
    }

    private static void testCanvas(File home) throws Exception {
        System.out.println("Karte mit Raster");
        final FakeDb db = new FakeDb();
        final SqlRunner runner = new SqlRunner(open(db, "karte9"));
        final MapModel model = new MapModel();
        final MapView[] view = new MapView[1];
        final javax.swing.JFrame[] frame = new javax.swing.JFrame[1];
        final List<String> scripts = new ArrayList<String>();
        ui(() -> {
            view[0] = new MapView(model);
            view[0].getLayerList().setScriptTarget(scripts::add);
            frame[0] = new javax.swing.JFrame("Karte");
            frame[0].setContentPane(view[0]);
            frame[0].setSize(900, 700);
            frame[0].setVisible(true);
        });
        final MapCanvas canvas = view[0].getCanvas();
        final LayerList list = view[0].getLayerList();
        waitFor(() -> canvas.getWidth() > 300, 3000);
        BufferedImage empty = paint(canvas);
        final int sea = empty.getRGB(5, canvas.getHeight() / 2);
        final GeoRasterSource s1 = source(runner, 1);
        final RasterLayer[] l = new RasterLayer[1];
        ui(() -> {
            l[0] = model.showRaster("raster:1", "Höhen", s1);
            canvas.fit();
        });
        check("Übersicht geladen, die Karte zeigt das ganze Raster", waitFor(() -> l[0].getOverview() != null && !l[0].isLoading(), 5000));
        BufferedImage img = paint(canvas);
        final int w = canvas.getWidth();
        final int h = canvas.getHeight();
        int center = img.getRGB(w / 2, h / 2);
        check("In der Mitte liegt das Raster, am Rand das Meer", dist(center, sea) > 120 && dist(img.getRGB(3, 3), sea) < 12);
        final int[] corner = new int[4];
        ui(() -> {
            double[] win = canvas.getWindow();
            double scale = canvas.getScale();
            corner[0] = (int) Math.round(w / 2.0 + (620000 - (win[0] + win[2]) / 2) * scale);
            corner[1] = (int) Math.round(w / 2.0 + (626000 - (win[0] + win[2]) / 2) * scale);
            corner[2] = (int) Math.round(h / 2.0 - (5990000 - (win[1] + win[3]) / 2) * scale);
            corner[3] = (int) Math.round(h / 2.0 - (5986000 - (win[1] + win[3]) / 2) * scale);
        });
        // neben der Mitte messen: Durch die Mitte laufen Gitterlinien
        final int my = h / 2 + 9;
        final int mx = w / 2 + 9;
        check("Das Bild liegt genau in der Ausdehnung des Rasters: innen Raster, einen Schritt außen Meer",
                dist(img.getRGB(corner[0] + 12, my), sea) > 40 && dist(img.getRGB(corner[0] - 4, my), sea) < 12
                && dist(img.getRGB(corner[1] - 4, my), sea) > 40 && dist(img.getRGB(corner[1] + 4, my), sea) < 12
                && dist(img.getRGB(mx, corner[2] + 4), sea) > 40 && dist(img.getRGB(mx, corner[2] - 4), sea) < 12
                && dist(img.getRGB(mx, corner[3] - 4), sea) > 40 && dist(img.getRGB(mx, corner[3] + 4), sea) < 12);
        ui(() -> l[0].setHillshade(false));
        BufferedImage flat = paint(canvas);
        // der Hügel: in der Mitte am höchsten, also am weitesten im Farbverlauf
        int mid = flat.getRGB(mx, my);
        int edge = flat.getRGB(corner[0] + 12, my);
        check("Der Farbverlauf folgt der Höhe: Die Mitte ist hell (Gipfel), der Rand grün (Tal)", brightness(mid) > brightness(edge) + 150
                && ((edge >> 8) & 0xFF) > ((edge >> 16) & 0xFF));
        ui(() -> l[0].setPalette(RasterStyle.Palette.GRAY));
        check("Ein anderer Farbverlauf malt das Bild neu", dist(paint(canvas).getRGB(corner[0] + 12, my), edge) > 60);
        ui(() -> l[0].setOpacity(0.5f));
        int half = paint(canvas).getRGB(mx, my);
        ui(() -> l[0].setOpacity(1f));
        int full = paint(canvas).getRGB(mx, my);
        check("Halbe Deckkraft mischt das Raster mit dem Grund", dist(half, full) > 60 && dist(half, sea) > 60);
        final String[] info = new String[1];
        ui(() -> canvas.dispatchEvent(new java.awt.event.MouseEvent(canvas, java.awt.event.MouseEvent.MOUSE_MOVED, System.currentTimeMillis(),
                0, w / 2, h / 2, 0, false)));
        ui(() -> info[0] = view[0].getInfoText());
        check("Unter der Maus stehen Koordinaten und der Zellwert (" + info[0] + ")", info[0].startsWith("x 623") && info[0].contains(" · Wert 1"));

        int reads = l[0].getReadCount();
        ui(() -> canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, w / 2, h / 2,
                0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -9)));
        check("Hineinzoomen lädt nach kurzer Pause von selbst den Ausschnitt in feinerer Auflösung", waitFor(() -> l[0].getDetail() != null
                && !l[0].isLoading(), 5000) && l[0].getReadCount() == reads + 1 && l[0].getDetail().getLevel() == 0);
        final double[] win = new double[4];
        ui(() -> System.arraycopy(canvas.getWindow(), 0, win, 0, 4));
        check("Geladen ist der sichtbare Ausschnitt mit Rand, nicht das ganze Raster", l[0].getDetail().getMinX() <= win[0]
                && l[0].getDetail().getMaxX() >= win[2] && l[0].getDetail().getCols() < 2400 && l[0].getDetail().getCols() > 100);
        int zoomed = paint(canvas).getRGB(w / 2, h / 2);
        check("Auch hineingezoomt deckt das Raster die Karte", dist(zoomed, sea) > 120);
        ui(() -> l[0].setPalette(RasterStyle.Palette.HEIGHT));
        ui(() -> l[0].setHillshade(true));
        shot(view[0], "karte_raster_detail");

        // Ebenenliste
        final ResultCursor[] utm = new ResultCursor[1];
        runQuery(runner, "SELECT * FROM utm", utm);
        final GeoRasterSource s5 = source(runner, 5);
        final RasterLayer[] photo = new RasterLayer[1];
        ui(() -> {
            model.show("Wege", "Wege", utm[0]);
            photo[0] = model.showRaster("raster:5", "Luftbild", s5);
        });
        waitFor(() -> photo[0].getOverview() != null && !photo[0].isLoading(), 5000);
        // seit Phase 19 steht zuunterst noch die Zeile des Kachelhintergrunds
        check("Ebenenliste: Geometrien oben, darunter die Raster, das zuletzt geladene zuerst", list.rowOf(photo[0]) == 1 && list.rowOf(l[0]) == 2
                && list.getPreferredSize().height == 4 * 28 && list.basemapRow() == 3);
        check("Die Zeile eines Rasters sagt, was es ist", list.stateText(l[0]).equals("2400 × 1600 · 1 Band Float32 · SRID 25832 · 2 Pyramidenstufen")
                && list.stateText(photo[0]).startsWith("300 × 200 · 3 Bänder Byte"));
        ui(() -> list.press(15, 1 * 28 + 10, 1));
        check("Das Kästchen blendet ein Raster aus", !photo[0].isVisible());
        ui(() -> list.press(15, 1 * 28 + 10, 1));
        List<String> labels = new ArrayList<String>();
        final List<Object[]> acts = new ArrayList<Object[]>();
        ui(() -> acts.addAll(list.rasterActions(l[0])));
        for (Object[] a : acts) {
            labels.add(a == null ? "-" : (String) a[0]);
        }
        check("Menü eines Höhenrasters: Farbverläufe, Schummerung, Deckkraft, Zoom, Pyramiden, Entfernen (" + labels.size() + " Einträge)",
                labels.contains("● Farbverlauf Höhe") && labels.contains("○ Farbverlauf Grau") && labels.contains("Schummerung aus")
                && labels.contains("● Deckkraft 100 %") && labels.contains("Auf das Raster zoomen")
                && labels.contains("Pyramiden neu anlegen: Skript ins Worksheet") && labels.contains("Entfernen"));
        final List<Object[]> photoActs = new ArrayList<Object[]>();
        ui(() -> photoActs.addAll(list.rasterActions(photo[0])));
        boolean noPalette = true;
        for (Object[] a : photoActs) {
            noPalette &= a == null || !((String) a[0]).contains("Farbverlauf") && !((String) a[0]).contains("Schummerung");
        }
        check("Ein Farbbild hat weder Farbverlauf noch Schummerung im Menü", noPalette && photoActs.size() >= 6);
        ui(() -> {
            for (Object[] a : acts) {
                if (a != null && ((String) a[0]).startsWith("Pyramiden")) {
                    ((Runnable) a[1]).run();
                }
                if (a != null && ((String) a[0]).equals("○ Farbverlauf Spektrum")) {
                    ((Runnable) a[1]).run();
                }
            }
        });
        check("Das Pyramiden-Skript geht ans Worksheet; der Farbverlauf wechselt", scripts.size() == 1
                && scripts.get(0).contains("SDO_GEOR.generatePyramid") && l[0].getStyle().getPalette() == RasterStyle.Palette.SPECTRUM);
        ui(() -> list.press(100, 1 * 28 + 10, 2));
        final double[] zw = new double[4];
        ui(() -> System.arraycopy(canvas.getWindow(), 0, zw, 0, 4));
        check("Doppelklick auf ein Raster zoomt die Karte auf seine Ausdehnung", zw[0] < 621000 && zw[2] > 624000 && zw[0] > 620000 && zw[2] < 626000);
        waitFor(() -> !l[0].isLoading() && !photo[0].isLoading(), 3000);
        Thread.sleep(400);
        waitFor(() -> !l[0].isLoading() && !photo[0].isLoading(), 3000);
        BufferedImage both = paint(canvas);
        int pm = both.getRGB(w / 2, h / 2);
        check("Das Farbbild liegt über dem Höhenraster und zeigt seine Farben (Blau 128)", Math.abs((pm & 0xFF) - 128) < 12);
        shot(view[0], "karte_raster");
        ui(() -> list.press(list.getWidth() - 10, 1 * 28 + 10, 1));
        check("Das Kreuz entfernt das Raster", model.getRasters().size() == 1 && model.getRasters().get(0) == l[0]);

        // Länge/Breite: Mercator
        ui(model::clear);
        final GeoRasterSource s4 = source(runner, 4);
        final RasterLayer[] g = new RasterLayer[1];
        ui(() -> {
            g[0] = model.showRaster("raster:4", "Grad", s4);
            canvas.fit();
        });
        waitFor(() -> g[0].getOverview() != null && !g[0].isLoading(), 5000);
        Thread.sleep(350);
        waitFor(() -> !g[0].isLoading(), 3000);
        BufferedImage geo = paint(canvas);
        final int[] top = new int[2];
        ui(() -> {
            // Bildzeile der Oberkante (54,05° N) und der Mitte in Mercator
            double mercTop = Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(54.05) / 2)));
            top[0] = (int) Math.round(h / 2.0 - (mercTop - canvas.getCenterY()) * canvas.getScale());
            double mercMid = Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(54.00) / 2)));
            top[1] = (int) Math.round(h / 2.0 - (mercMid - canvas.getCenterY()) * canvas.getScale());
        });
        ui(() -> canvas.dispatchEvent(new java.awt.event.MouseEvent(canvas, java.awt.event.MouseEvent.MOUSE_EXITED, System.currentTimeMillis(),
                0, -5, -5, 0, false)));
        final String[] space = new String[1];
        ui(() -> space[0] = view[0].getInfoText());
        check("Raster in Grad: Die Karte zeichnet Mercator, das Bild sitzt auf seiner Oberkante (" + space[0] + ")",
                space[0].equals("Länge/Breite (SRID 4326), Mercator") && dist(geo.getRGB(mx, top[0] + 4), sea) > 40
                && dist(geo.getRGB(mx, top[0] - 4), sea) < 12);
        ui(() -> g[0].setHillshade(false));
        geo = paint(canvas);
        // der Gipfel ist im Farbverlauf eine helle Kappe: ihre Mitte suchen
        int best = 0;
        for (int y = top[0] + 2; y < h - 40; y++) {
            best = Math.max(best, brightness(geo.getRGB(mx, y)));
        }
        int first = -1;
        int lastY = -1;
        for (int y = top[0] + 2; y < h - 40; y++) {
            if (brightness(geo.getRGB(mx, y)) >= best - 2) {
                first = first < 0 ? y : first;
                lastY = y;
            }
        }
        int peak = (first + lastY) / 2;
        check("Der Gipfel in der Mitte der Breite (54,00° N) liegt auf seiner Mercator-Zeile (Zeile " + peak + ", erwartet " + top[1] + ")",
                Math.abs(peak - top[1]) <= 3);
        ui(() -> frame[0].dispose());
        runner.shutdown();
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw9-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw9.properties");
        final MainWindow[] w = new MainWindow[1];
        final GdalSetup setup = fakeSetup(home, null);
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getRasterView().setSetup(setup);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1500, 950));
            w[0].show();
        });
        cm.open(demo, "x".toCharArray());
        final MapModel model = w[0].getMapView().getModel();
        final ResultGrid grid = w[0].getSheets().getResultView();
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT rid, raster FROM gr_simple;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Abfrage mit GeoRaster-Spalte läuft", waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 5, 5000));
        final ResultCursor c = grid.getResult();
        Cell cell = c.getRow(0)[1];
        check("Das Grid zeigt, wo die Zellen des Rasters liegen, statt nur den Typnamen", cell.isRaster()
                && "GeoRaster GR_SIMPLE_RDT · 1".equals(cell.getText()) && cell.getRasterId() == 1 && c.rasterColumn() == 1
                && c.getRow(4)[1].isNull());
        final FButton rasterButton = w[0].getMapLink().getRasterButton(grid);
        check("Unter dem Grid steht „Raster“, aber nicht „Karte“ (keine Geometriespalte)", rasterButton != null && rasterButton.isVisible()
                && c.geometryColumn() < 0);
        ui(() -> {
            grid.getTable().clearSelection();
            rasterButton.doClick();
        });
        check("Mehrere Zeilen, keine gewählt: Hinweis, keine Karte", w[0].getStatusBar().getMessage().startsWith("Erst eine Zeile wählen")
                && model.getRasters().isEmpty());
        ui(() -> {
            grid.selectRow(4);
            rasterButton.doClick();
        });
        check("Eine Zeile ohne Raster wird gemeldet", w[0].getStatusBar().getMessage().contains("trägt kein GeoRaster"));
        ui(() -> {
            grid.selectRow(3);
            rasterButton.doClick();
        });
        check("Ein Raster ohne Georeferenz kommt nicht auf die Karte; die Meldung nennt den Weg", waitFor(
                () -> w[0].getStatusBar().getMessage().contains("hat keine Georeferenz"), 5000) && model.getRasters().isEmpty()
                && w[0].getStatusBar().getMessage().contains("SDO_GEOR.georeference"));
        ui(() -> {
            grid.selectRow(0);
            rasterButton.doClick();
        });
        check("„Raster“ öffnet die Karte und legt das Raster der gewählten Zeile als Ebene darauf", waitFor(
                () -> w[0].getDock().isOpen(MainWindow.VIEW_MAP) && model.getRasters().size() == 1
                && model.getRasters().get(0).getOverview() != null, 6000)
                && "GR_SIMPLE · 1".equals(model.getRasters().get(0).getName())
                && w[0].getStatusBar().getMessage().startsWith("GR_SIMPLE · 1 auf der Karte: 2400 × 1600"));
        final RasterLayer first = model.getRasters().get(0);
        final MapCanvas canvas = w[0].getMapView().getCanvas();
        check("Die Karte zeigt das Raster und lädt den passenden Ausschnitt", waitFor(() -> canvas.getWidth() > 200 && !first.isLoading()
                && canvas.getWindow() != null && canvas.getWindow()[0] < 620000.1 && canvas.getWindow()[2] > 625999.9, 6000));
        shot(w[0].getFrame().getRootPane(), "karte_raster_grid");
        ui(() -> rasterButton.doClick());
        check("Dieselbe Zeile noch einmal ersetzt die Ebene, statt eine zweite anzulegen", waitFor(() -> model.getRasters().size() == 1
                && model.getRasters().get(0) != first && model.getRasters().get(0).getOverview() != null, 6000));

        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM utm;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().geometryColumn() >= 0, 5000);
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        check("Geometrien im SRID des Rasters liegen darüber; „Raster“ verschwindet bei einem Ergebnis ohne GeoRaster", waitFor(
                () -> model.getLayers().size() == 1 && model.fits(model.getLayers().get(0)), 5000) && !rasterButton.isVisible());
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM network_edges;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().getRowCount() == 3 && grid.getResult().geometryColumn() >= 0
                && w[0].getSheets().getActive() != null && grid.getResult().getStatement() != null
                && grid.getResult().getStatement().getText().toLowerCase().contains("network_edges"), 5000);
        ui(() -> w[0].getBefehle().finde("map.add").ausfuehren());
        check("Geometrien in Länge/Breite passen nicht zum Raster: Die Ebenenliste bietet das Umrechnen ins SRID des Rasters an", waitFor(
                () -> model.getLayers().size() == 2 && !model.fits(model.getLayers().get(1)), 5000)
                && w[0].getMapView().getLayerList().stateText(model.getLayers().get(1)).contains("Karte ist eben (SRID 25832)")
                && w[0].getMapView().getLayerList().stateText(model.getLayers().get(1)).contains("Doppelklick rechnet um"));
        shot(w[0].getFrame().getRootPane(), "karte_raster_hauptfenster");

        // der echte Treiber gibt die Attribute eines SDO_GEORASTER ohne xdb6.jar nicht her
        db.rasterStructMode = 1;
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT rid, raster FROM gr_simple;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Gibt der Treiber die Attribute nicht her, fragt das Programm die Datenbank: Die Zellen tragen den Verweis trotzdem", waitFor(
                () -> grid.getResult() != null && grid.getResult().rasterColumn() == 1 && grid.getResult().getRowCount() == 5
                && grid.getResult().getRow(2)[1].isRaster(), 5000) && grid.getResult().getRow(2)[1].getRasterId() == 5
                && "GR_SIMPLE_RDT".equals(grid.getResult().getRow(2)[1].getRasterTable()) && db.rasterRefCalls == 4
                && grid.getResult().getRasterProblem() == null && grid.getResult().getRow(4)[1].isNull());
        db.rasterStructMode = 2;
        db.rasterRefCalls = 0;
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT rid, raster FROM gr_simple;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        waitFor(() -> grid.getResult() != null && grid.getResult().rasterColumn() == 1 && grid.getResult().getRowCount() == 5
                && grid.getResult().getRasterProblem() != null, 5000);
        ui(() -> {
            grid.selectRow(0);
            rasterButton.doClick();
        });
        check("Scheitert auch das, bleibt das Grid benutzbar, fragt nur einmal und nennt die Abhilfe über RDT und RASTER_ID",
                "[MDSYS.SDO_GEORASTER]".equals(grid.getResult().getRow(0)[1].getText()) && db.rasterRefCalls == 1
                && w[0].getStatusBar().getMessage().contains("ließ sich nicht lesen (ORA-06550")
                && w[0].getStatusBar().getMessage().contains("t.RASTER.rasterDataTable AS rdt"));
        db.rasterStructMode = 0;

        // Einzelheiten aus dem Katalog: RDT und RASTER_ID als gewöhnliche Spalten
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText(com.dan.oradev.raster.RasterSql.details(com.dan.oradev.raster.RasterTarget.existing("GR_SIMPLE", "RASTER",
                    Arrays.asList(new String[] {"C", "RID", "NUMBER", "1"}, new String[] {"C", "RASTER", "SDO_GEORASTER", "2"},
                            new String[] {"P", "RID", null, "1"}, new String[] {"R", "GR_SIMPLE_RDT", null, "0"}))) + ";\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Die Einzelheiten aus dem Katalog tragen RDT und RASTER_ID: Auch dort steht „Raster“", waitFor(() -> grid.getResult() != null
                && grid.getResult().columnNamed("RASTER_ID") >= 0 && rasterButton.isVisible(), 5000));
        ui(() -> {
            grid.selectRow(2);
            rasterButton.doClick();
        });
        check("Die Zeile des Farbbilds kommt als zweite Rasterebene auf die Karte", waitFor(() -> model.getRasters().size() == 2
                && model.getRasters().get(1).isColorImage() && model.getRasters().get(1).getOverview() != null, 6000));

        // Pyramiden-Skript aus der Ebenenliste
        final int sheetsBefore = w[0].getSheets().getWorksheets().size();
        ui(() -> {
            for (Object[] a : w[0].getMapView().getLayerList().rasterActions(model.getRasters().get(0))) {
                if (a != null && ((String) a[0]).startsWith("Pyramiden")) {
                    ((Runnable) a[1]).run();
                }
            }
        });
        check("Das Pyramiden-Skript steht in einem neuen Worksheet und läuft nicht von selbst", w[0].getSheets().getWorksheets().size()
                == sheetsBefore + 1 && w[0].getSheets().getActive().getEditor().getText().contains("SDO_GEOR.generatePyramid")
                && w[0].getStatusBar().getMessage().contains("läuft erst, wenn du es ausführst") && !executedContains(db, "generatePyramid"));

        // Datei auf die Karte, aus der Rasteransicht
        ui(() -> w[0].getBefehle().finde("view.raster").ausfuehren());
        final RasterView rv = w[0].getRasterView();
        waitFor(() -> !rv.isReading() && !rv.isBusy(), 8000);
        check("Ohne Datei ist „Datei auf Karte“ aus; „Geladenes auf Karte“ gibt es noch nicht", !rv.getFileToMapButton().isEnabled()
                && !rv.getLoadedToMapButton().isVisible());
        final File tif = new File(home, "Karte_Hoehe.tif");
        TestTiff.writeFloat(tif, 300, 200, 621000, 5989000, 10, 25832, -9999.0);
        ui(() -> rv.setFile(tif));
        check("Datei gewählt: „Datei auf Karte“ ist an", waitFor(() -> !rv.isReading() && rv.getFileInfo() != null
                && rv.getFileToMapButton().isEnabled(), 10000));
        ui(() -> rv.getFileToMapButton().doClick());
        check("Die Datei liegt als Rasterebene auf der Karte, im SRID der Karte ohne Umweg über GDAL", waitFor(
                () -> model.findRaster("datei:" + tif.getAbsolutePath()) != null
                && model.findRaster("datei:" + tif.getAbsolutePath()).getOverview() != null, 8000)
                && model.fits(model.findRaster("datei:" + tif.getAbsolutePath()))
                && w[0].getStatusBar().getMessage().startsWith("Karte_Hoehe.tif auf der Karte: 300 × 200"));
        final File deg = new File(home, "Karte_Grad.tif");
        TestTiff.writeFloat(deg, 60, 40, 10.7, 54.05, 0.001, 4326, null);
        ui(() -> rv.setFile(deg));
        waitFor(() -> !rv.isReading() && rv.getFileInfo() != null && rv.getFileInfo().getEpsg() == 4326, 10000);
        ui(() -> rv.getFileToMapButton().doClick());
        check("Eine Datei in Grad rechnet GDAL für die Karte nach SRID 25832 um", waitFor(
                () -> model.findRaster("datei:" + deg.getAbsolutePath()) != null, 10000)
                && model.findRaster("datei:" + deg.getAbsolutePath()).getSrid() == 25832
                && model.fits(model.findRaster("datei:" + deg.getAbsolutePath()))
                && w[0].getStatusBar().getMessage().contains("nach EPSG:25832 umgerechnet"));
        ui(() -> rv.setFile(tif));
        waitFor(() -> !rv.isReading() && rv.getFileInfo() != null && rv.getLoadButton().isEnabled(), 10000);
        ui(() -> rv.getLoadButton().doClick());
        check("Nach dem Laden erscheint „Geladenes auf Karte“ und ist gleich bedienbar", waitFor(() -> !rv.isBusy()
                && rv.getLoadedToMapButton().isVisible(), 10000) && rv.getLoadedToMapButton().isEnabled());
        final int rastersBefore = model.getRasters().size();
        ui(() -> rv.getLoadedToMapButton().doClick());
        check("Es legt die neue Zeile der Zieltabelle als Ebene auf die Karte", waitFor(() -> model.findRaster("raster:GR_SIMPLE_RDT:1") != null
                && model.findRaster("raster:GR_SIMPLE_RDT:1").getName().equals("GR_SIMPLE · 42"), 6000)
                && model.getRasters().size() == rastersBefore && executedContains(db, ".rasterDataTable, t.RASTER.rasterID FROM GR_SIMPLE t WHERE t.RID = 42"));
        ui(() -> w[0].getBefehle().finde("map.clear").ausfuehren());
        check("„Karte leeren“ nimmt auch die Raster weg", model.getRasters().isEmpty() && model.getLayers().isEmpty());
        ui(() -> {
            w[0].shutdown();
            w[0].getFrame().dispose();
        });
    }

    private static boolean executedContains(FakeDb db, String part) {
        synchronized (db.executed) {
            for (String s : db.executed) {
                if (s.contains(part)) {
                    return true;
                }
            }
        }
        return false;
    }
}
