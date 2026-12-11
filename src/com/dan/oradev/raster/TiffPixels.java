package com.dan.oradev.raster;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Liest Zellwerte aus einem schlichten TIFF: unkomprimiert, in Streifen,
 * Bänder je Zelle hintereinander. So schreibt GDAL mit
 * {@code COMPRESS=NONE, TILED=NO, INTERLEAVE=PIXEL}; alles andere wandelt
 * das Programm vorher mit GDAL um. Gelesen wird zeilenweise mit Sprung an
 * die Stelle, die ganze Datei kommt nie in den Speicher.
 */
public final class TiffPixels {

    private static final int[] SIZE = {0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8};

    private final File file;
    private final ByteOrder order;
    private final int width;
    private final int height;
    private final int samples;
    private final CellType type;
    private final long[] stripOffsets;
    private final int rowsPerStrip;

    private TiffPixels(File file, ByteOrder order, int width, int height, int samples, CellType type, long[] stripOffsets,
                       int rowsPerStrip) {
        this.file = file;
        this.order = order;
        this.width = width;
        this.height = height;
        this.samples = samples;
        this.type = type;
        this.stripOffsets = stripOffsets;
        this.rowsPerStrip = rowsPerStrip;
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getSamples() { return samples; }
    public CellType getType() { return type; }

    /**
     * Öffnet eine Datei zum Lesen der Zellen.
     *
     * @throws IOException mit dem Grund, wenn die Datei kein schlichtes TIFF ist
     */
    public static TiffPixels open(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[8];
            if (raf.length() < 8) {
                throw new IOException("Kein TIFF: Datei zu kurz");
            }
            raf.readFully(head);
            ByteOrder order;
            if (head[0] == 'I' && head[1] == 'I') {
                order = ByteOrder.LITTLE_ENDIAN;
            } else if (head[0] == 'M' && head[1] == 'M') {
                order = ByteOrder.BIG_ENDIAN;
            } else {
                throw new IOException("Kein TIFF");
            }
            ByteBuffer hb = ByteBuffer.wrap(head).order(order);
            int magic = hb.getShort(2) & 0xFFFF;
            if (magic == 43) {
                throw new IOException("BigTIFF");
            }
            if (magic != 42) {
                throw new IOException("Kein TIFF: Kennzahl " + magic);
            }
            long ifd = hb.getInt(4) & 0xFFFFFFFFL;
            if (ifd < 8 || ifd + 2 > raf.length()) {
                throw new IOException("TIFF beschädigt: Das Verzeichnis liegt außerhalb der Datei");
            }
            raf.seek(ifd);
            byte[] cnt = new byte[2];
            raf.readFully(cnt);
            int n = ByteBuffer.wrap(cnt).order(order).getShort() & 0xFFFF;
            byte[] entries = new byte[n * 12];
            raf.readFully(entries);
            ByteBuffer eb = ByteBuffer.wrap(entries).order(order);
            int width = 0;
            int height = 0;
            int bits = 8;
            int samples = 1;
            int format = 1;
            int compression = 1;
            int planar = 1;
            int rowsPerStrip = Integer.MAX_VALUE;
            boolean tiled = false;
            long[] offsets = null;
            for (int e = 0; e < n; e++) {
                int tag = eb.getShort(e * 12) & 0xFFFF;
                int type = eb.getShort(e * 12 + 2) & 0xFFFF;
                long count = eb.getInt(e * 12 + 4) & 0xFFFFFFFFL;
                switch (tag) {
                    case 256: width = (int) longs(raf, eb, e, type, 1, order)[0]; break;
                    case 257: height = (int) longs(raf, eb, e, type, 1, order)[0]; break;
                    case 258: bits = (int) longs(raf, eb, e, type, count, order)[0]; break;
                    case 259: compression = (int) longs(raf, eb, e, type, 1, order)[0]; break;
                    case 273: offsets = longs(raf, eb, e, type, count, order); break;
                    case 277: samples = (int) longs(raf, eb, e, type, 1, order)[0]; break;
                    case 278: rowsPerStrip = (int) Math.min(Integer.MAX_VALUE, longs(raf, eb, e, type, 1, order)[0]); break;
                    case 284: planar = (int) longs(raf, eb, e, type, 1, order)[0]; break;
                    case 322: tiled = true; break;
                    case 339: format = (int) longs(raf, eb, e, type, count, order)[0]; break;
                    default: break;
                }
            }
            if (width <= 0 || height <= 0) {
                throw new IOException("TIFF beschädigt: keine Bildgröße im Verzeichnis");
            }
            if (compression != 1) {
                throw new IOException("komprimiert");
            }
            if (tiled || offsets == null) {
                throw new IOException("in Kacheln abgelegt");
            }
            if (planar == 2 && samples > 1) {
                throw new IOException("Bänder getrennt abgelegt");
            }
            CellType type = cellType(bits, format);
            if (type == null) {
                throw new IOException(bits + " Bit je Wert");
            }
            rowsPerStrip = Math.min(rowsPerStrip, height);
            if (rowsPerStrip <= 0 || (long) offsets.length * rowsPerStrip < height) {
                throw new IOException("TIFF beschädigt: Die Streifen decken das Bild nicht");
            }
            long rowBytes = (long) width * samples * type.bytes();
            long lastRows = height - (long) (offsets.length - 1) * rowsPerStrip;
            if (offsets[offsets.length - 1] + lastRows * rowBytes > raf.length()) {
                throw new IOException("TIFF beschädigt: Die Datei ist kürzer als ihr Bild");
            }
            return new TiffPixels(file, order, width, height, samples, type, offsets, rowsPerStrip);
        }
    }

    private static CellType cellType(int bits, int format) {
        if (format == 3) {
            return bits == 32 ? CellType.F32 : bits == 64 ? CellType.F64 : null;
        }
        boolean signed = format == 2;
        switch (bits) {
            case 8: return signed ? CellType.S8 : CellType.U8;
            case 16: return signed ? CellType.S16 : CellType.U16;
            case 32: return signed ? CellType.S32 : CellType.U32;
            default: return null;
        }
    }

    private static long[] longs(RandomAccessFile raf, ByteBuffer eb, int entry, int type, long count, ByteOrder order)
            throws IOException {
        int size = type > 0 && type < SIZE.length ? SIZE[type] : 0;
        if (size == 0 || count <= 0 || count > 50_000_000L) {
            throw new IOException("TIFF beschädigt: unlesbarer Eintrag im Verzeichnis");
        }
        int n = (int) count;
        ByteBuffer data;
        if ((long) n * size <= 4) {
            byte[] inline = new byte[4];
            for (int i = 0; i < 4; i++) {
                inline[i] = eb.get(entry * 12 + 8 + i);
            }
            data = ByteBuffer.wrap(inline).order(order);
        } else {
            long at = eb.getInt(entry * 12 + 8) & 0xFFFFFFFFL;
            byte[] buf = new byte[n * size];
            raf.seek(at);
            raf.readFully(buf);
            data = ByteBuffer.wrap(buf).order(order);
        }
        long[] out = new long[n];
        for (int i = 0; i < n; i++) {
            switch (size) {
                case 1: out[i] = data.get(i) & 0xFF; break;
                case 2: out[i] = data.getShort(i * 2) & 0xFFFF; break;
                case 4: out[i] = data.getInt(i * 4) & 0xFFFFFFFFL; break;
                default: out[i] = data.getLong(i * 8); break;
            }
        }
        return out;
    }

    /**
     * Liest einen Ausschnitt.
     *
     * @param row0  erste Zeile, {@code row1} letzte (einschließlich); ebenso die Spalten
     * @param step  nur jede step-te Zeile und Spalte
     * @param bands wie viele Bänder, vom ersten an
     * @return je Band die Werte, {@code CellDecoder.kept(Zeilen, step)} mal {@code CellDecoder.kept(Spalten, step)}
     */
    public float[][] read(int row0, int row1, int col0, int col1, int step, int bands) throws IOException {
        int s = Math.max(1, step);
        int rows = row1 - row0 + 1;
        int cols = col1 - col0 + 1;
        int outRows = CellDecoder.kept(rows, s);
        int outCols = CellDecoder.kept(cols, s);
        int nb = Math.min(bands, samples);
        float[][] out = new float[nb][outRows * outCols];
        int cell = samples * type.bytes();
        long rowBytes = (long) width * cell;
        byte[] line = new byte[cols * cell];
        ByteBuffer buf = ByteBuffer.wrap(line).order(order);
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            for (int r = row0, or = 0; r <= row1; r += s, or++) {
                long at = stripOffsets[r / rowsPerStrip] + (long) (r % rowsPerStrip) * rowBytes + (long) col0 * cell;
                raf.seek(at);
                raf.readFully(line);
                int base = or * outCols;
                for (int c = 0, oc = 0; c < cols; c += s, oc++) {
                    for (int b = 0; b < nb; b++) {
                        out[b][base + oc] = CellDecoder.sample(buf, c * cell + b * type.bytes(), type);
                    }
                }
            }
        }
        return out;
    }
}
