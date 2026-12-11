package com.dan.oradev.raster;

import com.dan.oradev.gdal.GdalCommand;
import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalRun;
import com.dan.oradev.gdal.GdalSetup;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import javax.swing.SwingUtilities;

/**
 * Eine Rasterdatei als Quelle der Karte. Ein schlichtes TIFF liest das
 * Programm selbst; alles andere (komprimiert, gekachelt, andere Formate, ein
 * anderes Koordinatensystem als die Karte) wandelt GDAL vorher in eine
 * Zwischendatei um. Dateien haben keine Pyramiden: Für Übersichten liest das
 * Programm nur jede n-te Zeile und Spalte.
 */
public final class FileRasterSource implements RasterSource {

    /** Empfänger beim Öffnen; beide Aufrufe kommen auf dem EDT an. */
    public interface OpenCallback {
        void opened(FileRasterSource source);

        void failed(String problem);
    }

    /** Mehr Werte holt ein einzelner Ausschnitt nicht in den Speicher. */
    static final long MAX_VALUES = 48L * 1000 * 1000;

    private final File original;
    private final ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "oradev-rasterdatei");
        t.setDaemon(true);
        return t;
    });
    private volatile File data;
    private volatile boolean temporary;
    private volatile TiffPixels pixels;
    private volatile RasterMeta meta;
    private volatile GdalRun run;
    private volatile boolean disposed;
    private String note = "";

    private FileRasterSource(File original) {
        this.original = original;
    }

    /**
     * Öffnet eine Datei für die Karte.
     *
     * @param info       was über die Datei bekannt ist (aus {@link RasterGdal#inspect})
     * @param setup      die GDAL-Installationen; {@code null}: Es gibt keine
     * @param targetEpsg Koordinatensystem der Karte, in das die Datei umgerechnet werden soll; 0: so lassen
     * @return die Quelle; {@link #dispose()} bricht ein laufendes Umwandeln ab
     */
    public static FileRasterSource open(final File file, final RasterFile info, final GdalSetup setup, final int targetEpsg,
                                        final OpenCallback callback) {
        final FileRasterSource src = new FileRasterSource(file);
        if (info == null || !info.isGeoreferenced()) {
            SwingUtilities.invokeLater(() -> callback.failed("Die Datei hat keine Georeferenz und kann nicht auf die Karte"));
            return src;
        }
        double[] gt = info.getGeoTransform();
        final boolean rotated = gt[2] != 0 || gt[4] != 0 || gt[1] <= 0 || gt[5] >= 0;
        final boolean warp = targetEpsg > 0 && info.getEpsg() > 0 && targetEpsg != info.getEpsg();
        src.submit(() -> {
            String reason;
            if (rotated) {
                reason = "gedreht";
            } else if (warp) {
                reason = "anderes Koordinatensystem";
            } else {
                try {
                    TiffPixels px = TiffPixels.open(file);
                    src.finish(file, false, px, info, "", callback);
                    return;
                } catch (IOException ex) {
                    reason = ex.getMessage() == null ? "nicht lesbar" : ex.getMessage();
                }
            }
            final String why = reason;
            SwingUtilities.invokeLater(() -> src.convert(info, setup, warp ? targetEpsg : rotated ? info.getEpsg() : 0, why, callback));
        });
        return src;
    }

    private void submit(Runnable r) {
        try {
            reader.execute(r);
        } catch (RejectedExecutionException ex) {
            // die Quelle ist schon freigegeben
        }
    }

    /** Lässt GDAL eine schlichte Zwischendatei schreiben (EDT). */
    private void convert(RasterFile info, GdalSetup setup, final int epsg, String why, final OpenCallback callback) {
        if (disposed) {
            return;
        }
        GdalInstall g = setup == null ? null : setup.converter();
        if (g == null) {
            callback.failed("Diese Datei braucht GDAL für die Karte (" + why + "), und es ist keine Installation gefunden. "
                    + "Ohne GDAL liest das Programm nur unkomprimierte TIFF in Streifen");
            return;
        }
        final File out;
        try {
            out = File.createTempFile("oradev-karte-", ".tif");
            out.deleteOnExit();
        } catch (IOException ex) {
            callback.failed("Zwischendatei ließ sich nicht anlegen: " + ex.getMessage());
            return;
        }
        RasterRequest request = new RasterRequest().targetEpsg(epsg).resampling(RasterRequest.Resampling.BILINEAR);
        GdalCommand cmd = RasterGdal.prepare(g, original, out, request, true);
        final String done = epsg > 0 && epsg != info.getEpsg() ? "nach EPSG:" + epsg + " umgerechnet" : "mit GDAL umgewandelt";
        run = GdalRun.start(cmd, setup.othersOf(g), new GdalRun.Listener() {
            @Override
            public void line(boolean error, String text) { }

            @Override
            public void progress(int percent) { }

            @Override
            public void finished(final GdalRun.Result result) {
                run = null;
                if (disposed || result.isCancelled()) {
                    discard(out);
                    return;
                }
                if (!result.isOk()) {
                    discard(out);
                    callback.failed("GDAL konnte die Datei nicht umwandeln: " + result.problem());
                    return;
                }
                submit(() -> {
                    try {
                        RasterFile converted = TiffTags.read(out);
                        TiffPixels px = TiffPixels.open(out);
                        finish(out, true, px, converted, done, callback);
                    } catch (IOException ex) {
                        discard(out);
                        final String msg = ex.getMessage();
                        SwingUtilities.invokeLater(() -> callback.failed("Die umgewandelte Datei ließ sich nicht lesen: " + msg));
                    }
                });
            }
        });
    }

    private static void discard(File f) {
        if (f != null && !f.delete()) {
            f.deleteOnExit();
        }
    }

    private void finish(File file, boolean temp, TiffPixels px, RasterFile info, String how, final OpenCallback callback) {
        double[] extent = info.getExtent();
        int bands = px.getSamples();
        final RasterMeta m = new RasterMeta(original.getName(), px.getHeight(), px.getWidth(), bands, px.getType(), info.getNoData(),
                -1, info.getEpsg(), extent);
        this.data = file;
        this.temporary = temp;
        this.pixels = px;
        this.note = how;
        this.meta = m;
        if (disposed) {
            if (temp) {
                discard(file);
            }
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (!m.isGeoreferenced()) {
                callback.failed("Die Datei hat keine Georeferenz und kann nicht auf die Karte");
            } else {
                callback.opened(FileRasterSource.this);
            }
        });
    }

    @Override
    public RasterMeta getMeta() { return meta; }
    public File getFile() { return original; }
    /** Wie die Datei auf die Karte kam: leer (direkt gelesen), „mit GDAL umgewandelt" oder „nach EPSG:… umgerechnet". */
    public String getNote() { return note; }
    /** {@code true}, wenn GDAL eine Zwischendatei geschrieben hat. */
    public boolean isConverted() { return temporary; }

    int bandsRead() {
        return meta.getBands() >= 3 ? 3 : 1;
    }

    @Override
    public void read(final int level, final double minX, final double minY, final double maxX, final double maxY,
                     final Callback callback) {
        final RasterMeta m = meta;
        final TiffPixels px = pixels;
        if (m == null || px == null) {
            callback.failed("Die Datei ist nicht geöffnet");
            return;
        }
        submit(() -> {
            try {
                final RasterGrid grid = readNow(m, px, level, minX, minY, maxX, maxY);
                SwingUtilities.invokeLater(() -> callback.done(grid));
            } catch (IOException | RuntimeException ex) {
                final String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                SwingUtilities.invokeLater(() -> callback.failed(msg));
            }
        });
    }

    private RasterGrid readNow(RasterMeta m, TiffPixels px, int level, double minX, double minY, double maxX, double maxY)
            throws IOException {
        int step = 1 << Math.max(0, Math.min(14, level));
        double cw = m.cellWidth();
        double ch = m.cellHeight();
        double x0 = Math.max(minX, m.getMinX());
        double x1 = Math.min(maxX, m.getMaxX());
        double y0 = Math.max(minY, m.getMinY());
        double y1 = Math.min(maxY, m.getMaxY());
        if (x1 <= x0 || y1 <= y0) {
            return null;
        }
        int col0 = clamp((int) Math.floor((x0 - m.getMinX()) / cw), m.getCols());
        int col1 = clamp((int) Math.ceil((x1 - m.getMinX()) / cw) - 1, m.getCols());
        int row0 = clamp((int) Math.floor((m.getMaxY() - y1) / ch), m.getRows());
        int row1 = clamp((int) Math.ceil((m.getMaxY() - y0) / ch) - 1, m.getRows());
        // auf das Raster der Stufe einrasten, damit Nachbarausschnitte dieselben Zellen treffen
        col0 -= col0 % step;
        row0 -= row0 % step;
        col1 = Math.max(col1, col0);
        row1 = Math.max(row1, row0);
        int bands = bandsRead();
        long values = (long) CellDecoder.kept(row1 - row0 + 1, step) * CellDecoder.kept(col1 - col0 + 1, step) * bands;
        if (values > MAX_VALUES) {
            throw new IOException("Der Ausschnitt wäre " + values / 1000000 + " Millionen Werte groß: weiter hineinzoomen");
        }
        float[][] v = px.read(row0, row1, col0, col1, step, bands);
        return new RasterGrid(CellDecoder.kept(row1 - row0 + 1, step), CellDecoder.kept(col1 - col0 + 1, step), v,
                m.getMinX() + col0 * cw, m.getMaxY() - row0 * ch, cw * step, ch * step, m.getNoData(), level);
    }

    private static int clamp(int v, int n) {
        return Math.max(0, Math.min(n - 1, v));
    }

    @Override
    public String pyramidScript() {
        return null;
    }

    @Override
    public void dispose() {
        disposed = true;
        GdalRun r = run;
        if (r != null) {
            r.cancel();
        }
        final File f = data;
        final boolean temp = temporary;
        submit(() -> {
            if (temp) {
                discard(f);
            }
        });
        reader.shutdown();
    }
}
