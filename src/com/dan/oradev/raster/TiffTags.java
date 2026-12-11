package com.dan.oradev.raster;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Liest den Kopf einer TIFF-Datei ohne GDAL: Größe, Zelltyp, Kompression
 * und die GeoTIFF-Angaben (Lage und EPSG-Nummer). Damit gibt es die
 * Datei-Auskunft für TIFF auch auf einem Rechner ohne GDAL.
 *
 * <p>Gelesen wird nur das erste Bild der Datei. BigTIFF wird erkannt und
 * gemeldet, aber nicht ausgelesen.</p>
 */
public final class TiffTags {

    private static final int T_WIDTH = 256;
    private static final int T_HEIGHT = 257;
    private static final int T_BITS = 258;
    private static final int T_COMPRESSION = 259;
    private static final int T_SAMPLES = 277;
    private static final int T_PLANAR = 284;
    private static final int T_TILE_WIDTH = 322;
    private static final int T_SAMPLE_FORMAT = 339;
    private static final int T_PIXEL_SCALE = 33550;
    private static final int T_TIEPOINT = 33922;
    private static final int T_TRANSFORM = 34264;
    private static final int T_GEOKEYS = 34735;
    private static final int T_NODATA = 42113;

    private static final int K_MODEL_TYPE = 1024;
    private static final int K_RASTER_TYPE = 1025;
    private static final int K_GEOGRAPHIC = 2048;
    private static final int K_PROJECTED = 3072;

    /** Bytes je Wert für die zwölf Feldtypen von TIFF. */
    private static final int[] SIZE = {0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8};

    private TiffTags() { }

    /** {@code true}, wenn die Datei mit einem TIFF-Kopf beginnt. */
    public static boolean looksLikeTiff(File file) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (raf.length() < 8) {
                return false;
            }
            byte[] h = new byte[4];
            raf.readFully(h);
            boolean little = h[0] == 'I' && h[1] == 'I';
            boolean big = h[0] == 'M' && h[1] == 'M';
            int magic = little ? (h[2] & 0xFF) | (h[3] & 0xFF) << 8 : (h[3] & 0xFF) | (h[2] & 0xFF) << 8;
            return (little || big) && (magic == 42 || magic == 43);
        } catch (IOException ex) {
            return false;
        }
    }

    /**
     * Liest den Kopf.
     *
     * @throws IOException wenn die Datei kein TIFF ist oder sich nicht lesen lässt
     */
    public static RasterFile read(File file) throws IOException {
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
                throw new IOException("Kein TIFF: Der Kopf beginnt weder mit II noch mit MM");
            }
            ByteBuffer hb = ByteBuffer.wrap(head).order(order);
            int magic = hb.getShort(2) & 0xFFFF;
            RasterFile out = new RasterFile(file, "TIFF-Kopf");
            out.setDriver("GTiff", "GeoTIFF");
            if (magic == 43) {
                out.setBigTiff(true);
                return out;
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
            boolean tiled = false;
            int planar = 1;
            double[] scale = null;
            double[] tie = null;
            double[] matrix = null;
            double[] keys = null;
            String noData = null;
            for (int e = 0; e < n; e++) {
                int tag = eb.getShort(e * 12) & 0xFFFF;
                int type = eb.getShort(e * 12 + 2) & 0xFFFF;
                long count = eb.getInt(e * 12 + 4) & 0xFFFFFFFFL;
                switch (tag) {
                    case T_WIDTH: width = (int) first(raf, eb, e, type, count, order); break;
                    case T_HEIGHT: height = (int) first(raf, eb, e, type, count, order); break;
                    case T_BITS: bits = (int) first(raf, eb, e, type, count, order); break;
                    case T_SAMPLES: samples = (int) first(raf, eb, e, type, count, order); break;
                    case T_SAMPLE_FORMAT: format = (int) first(raf, eb, e, type, count, order); break;
                    case T_COMPRESSION: compression = (int) first(raf, eb, e, type, count, order); break;
                    case T_TILE_WIDTH: tiled = true; break;
                    case T_PLANAR: planar = (int) first(raf, eb, e, type, count, order); break;
                    case T_PIXEL_SCALE: scale = values(raf, eb, e, type, count, order); break;
                    case T_TIEPOINT: tie = values(raf, eb, e, type, count, order); break;
                    case T_TRANSFORM: matrix = values(raf, eb, e, type, count, order); break;
                    case T_GEOKEYS: keys = values(raf, eb, e, type, count, order); break;
                    case T_NODATA: noData = ascii(raf, eb, e, count, order); break;
                    default: break;
                }
            }
            if (width <= 0 || height <= 0) {
                throw new IOException("TIFF beschädigt: keine Bildgröße im Verzeichnis");
            }
            out.setSize(width, height);
            out.setTiled(tiled);
            out.setCompression(compressionName(compression));
            out.setInterleave(planar == 2 ? "BAND" : "PIXEL");
            Double no = null;
            if (noData != null) {
                try {
                    no = Double.valueOf(noData.trim());
                } catch (NumberFormatException ex) {
                    no = null;
                }
            }
            String type = cellType(bits, format);
            for (int b = 1; b <= Math.max(1, samples); b++) {
                out.addBand(new RasterFile.Band(b, type, no, "", tiled ? 0 : width, 0));
            }

            int modelType = 0;
            boolean pixelIsPoint = false;
            int geographic = 0;
            int projected = 0;
            if (keys != null && keys.length >= 4) {
                int nKeys = (int) keys[3];
                for (int k = 0; k < nKeys && 4 + k * 4 + 3 < keys.length; k++) {
                    int id = (int) keys[4 + k * 4];
                    int location = (int) keys[4 + k * 4 + 1];
                    int value = (int) keys[4 + k * 4 + 3];
                    if (location != 0) {
                        continue;
                    }
                    if (id == K_MODEL_TYPE) {
                        modelType = value;
                    } else if (id == K_RASTER_TYPE) {
                        pixelIsPoint = value == 2;
                    } else if (id == K_GEOGRAPHIC) {
                        geographic = value;
                    } else if (id == K_PROJECTED) {
                        projected = value;
                    }
                }
            }
            // 32767 heißt „selbst definiert": dann gibt es keine Nummer
            int epsg = modelType == 1 || (projected > 0 && projected != 32767) ? projected : geographic;
            out.setEpsg(epsg > 0 && epsg != 32767 ? epsg : 0);

            double[] gt = null;
            if (matrix != null && matrix.length >= 8) {
                gt = new double[] {matrix[3], matrix[0], matrix[1], matrix[7], matrix[4], matrix[5]};
            } else if (scale != null && scale.length >= 2 && tie != null && tie.length >= 6) {
                gt = new double[] {tie[3] - tie[0] * scale[0], scale[0], 0, tie[4] + tie[1] * scale[1], 0, -scale[1]};
            }
            // die Einheitsabbildung ist keine Lage: so schreibt GDAL Dateien ohne Georeferenz
            if (gt != null && gt[0] == 0 && gt[1] == 1 && gt[2] == 0 && gt[3] == 0 && gt[4] == 0 && Math.abs(gt[5]) == 1) {
                gt = null;
            }
            if (gt != null && pixelIsPoint) {
                // die Koordinate meint die Zellmitte; die Abbildung hier meint die linke obere Ecke
                gt[0] -= gt[1] / 2 + gt[2] / 2;
                gt[3] -= gt[4] / 2 + gt[5] / 2;
            }
            out.setGeoTransform(gt);
            return out;
        }
    }

    private static String cellType(int bits, int format) {
        if (format == 3) {
            return bits == 64 ? "Float64" : "Float32";
        }
        if (format == 2) {
            return bits == 8 ? "Int8" : bits == 16 ? "Int16" : "Int32";
        }
        return bits <= 8 ? "Byte" : bits == 16 ? "UInt16" : "UInt32";
    }

    private static String compressionName(int code) {
        switch (code) {
            case 1: return "";
            case 5: return "LZW";
            case 6: case 7: return "JPEG";
            case 8: case 32946: return "DEFLATE";
            case 32773: return "PACKBITS";
            case 34925: return "LZMA";
            case 50000: return "ZSTD";
            case 50001: return "WEBP";
            default: return "Kompression " + code;
        }
    }

    private static long first(RandomAccessFile raf, ByteBuffer eb, int e, int type, long count, ByteOrder order)
            throws IOException {
        // mit der wahren Anzahl lesen: Bei mehreren Werten stehen sie nicht im Eintrag, sondern an anderer Stelle
        double[] v = values(raf, eb, e, type, count, order);
        return v.length == 0 ? 0 : (long) v[0];
    }

    /** Die Werte eines Eintrags; sie stehen im Eintrag selbst, wenn sie in vier Bytes passen, sonst an der genannten Stelle. */
    private static double[] values(RandomAccessFile raf, ByteBuffer eb, int e, int type, long count, ByteOrder order)
            throws IOException {
        if (type < 1 || type >= SIZE.length || count <= 0 || count > 1000000) {
            return new double[0];
        }
        int size = SIZE[type];
        int n = (int) count;
        ByteBuffer data;
        if ((long) size * n <= 4) {
            byte[] raw = new byte[4];
            for (int i = 0; i < 4; i++) {
                raw[i] = eb.get(e * 12 + 8 + i);
            }
            data = ByteBuffer.wrap(raw).order(order);
        } else {
            long offset = eb.getInt(e * 12 + 8) & 0xFFFFFFFFL;
            if (offset + (long) size * n > raf.length()) {
                return new double[0];
            }
            byte[] raw = new byte[size * n];
            raf.seek(offset);
            raf.readFully(raw);
            data = ByteBuffer.wrap(raw).order(order);
        }
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            switch (type) {
                case 1: case 2: case 7: out[i] = data.get(i) & 0xFF; break;
                case 6: out[i] = data.get(i); break;
                case 3: out[i] = data.getShort(i * 2) & 0xFFFF; break;
                case 8: out[i] = data.getShort(i * 2); break;
                case 4: out[i] = data.getInt(i * 4) & 0xFFFFFFFFL; break;
                case 9: out[i] = data.getInt(i * 4); break;
                case 11: out[i] = data.getFloat(i * 4); break;
                case 12: out[i] = data.getDouble(i * 8); break;
                case 5: {
                    long num = data.getInt(i * 8) & 0xFFFFFFFFL;
                    long den = data.getInt(i * 8 + 4) & 0xFFFFFFFFL;
                    out[i] = den == 0 ? 0 : (double) num / den;
                    break;
                }
                case 10: {
                    int num = data.getInt(i * 8);
                    int den = data.getInt(i * 8 + 4);
                    out[i] = den == 0 ? 0 : (double) num / den;
                    break;
                }
                default: out[i] = 0;
            }
        }
        return out;
    }

    private static String ascii(RandomAccessFile raf, ByteBuffer eb, int e, long count, ByteOrder order) throws IOException {
        double[] v = values(raf, eb, e, 2, count, order);
        byte[] b = new byte[v.length];
        int n = 0;
        for (double d : v) {
            if (d == 0) {
                break;
            }
            b[n++] = (byte) d;
        }
        return new String(b, 0, n, StandardCharsets.US_ASCII);
    }
}
