package com.dan.oradev;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Schreibt kleine GeoTIFF-Dateien für die Prüfläufe: ein Band, unkomprimiert,
 * ein Streifen, mit Lage und EPSG-Nummer. Die Dateien sind gültiges TIFF 6.0
 * und lassen sich von GDAL wie von Oracle lesen.
 */
public final class TestTiff {

    private TestTiff() { }

    private static final class Entry {
        final int tag;
        final int type;
        final int count;
        final byte[] data;

        Entry(int tag, int type, int count, byte[] data) {
            this.tag = tag;
            this.type = type;
            this.count = count;
            this.data = data;
        }
    }

    private static byte[] shorts(int... v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int x : v) {
            b.putShort((short) x);
        }
        return b.array();
    }

    private static byte[] longs(long... v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (long x : v) {
            b.putInt((int) x);
        }
        return b.array();
    }

    private static byte[] doubles(double... v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (double x : v) {
            b.putDouble(x);
        }
        return b.array();
    }

    /**
     * Ein Höhenraster als Float32.
     *
     * @param originX  X der linken oberen Ecke
     * @param originY  Y der linken oberen Ecke
     * @param cell     Zellgröße in Einheiten des Koordinatensystems
     * @param epsg     EPSG-Nummer; 0: ohne Georeferenz
     * @param noData   Wert für „keine Daten" oder {@code null}
     */
    public static void writeFloat(File file, int width, int height, double originX, double originY, double cell,
                                  int epsg, Double noData) throws IOException {
        ByteBuffer px = ByteBuffer.allocate(width * height * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // ein sanfter Hügel, an einer Ecke ohne Daten
                double dx = (x - width / 2.0) / width;
                double dy = (y - height / 2.0) / height;
                float v = (float) (120 * Math.exp(-6 * (dx * dx + dy * dy)));
                if (noData != null && x < 2 && y < 2) {
                    v = noData.floatValue();
                }
                px.putFloat(v);
            }
        }
        write(file, width, height, 32, 3, px.array(), originX, originY, cell, epsg, noData);
    }

    /** Ein Graustufenbild mit 8 Bit. */
    public static void writeByte(File file, int width, int height, double originX, double originY, double cell, int epsg)
            throws IOException {
        byte[] px = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                px[y * width + x] = (byte) ((x * 255 / Math.max(1, width - 1) + y * 255 / Math.max(1, height - 1)) / 2);
            }
        }
        write(file, width, height, 8, 1, px, originX, originY, cell, epsg, null);
    }

    /** Ein Farbbild mit drei Bändern zu 8 Bit, Zelle für Zelle hintereinander. */
    public static void writeRgb(File file, int width, int height, double originX, double originY, double cell, int epsg)
            throws IOException {
        byte[] px = new byte[width * height * 3];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = (y * width + x) * 3;
                px[i] = (byte) (x * 255 / Math.max(1, width - 1));
                px[i + 1] = (byte) (y * 255 / Math.max(1, height - 1));
                px[i + 2] = (byte) 128;
            }
        }
        write(file, width, height, 8, 1, 3, px, originX, originY, cell, epsg, null);
    }

    private static void write(File file, int width, int height, int bits, int sampleFormat, byte[] pixels,
                              double originX, double originY, double cell, int epsg, Double noData) throws IOException {
        write(file, width, height, bits, sampleFormat, 1, pixels, originX, originY, cell, epsg, noData);
    }

    private static void write(File file, int width, int height, int bits, int sampleFormat, int samples, byte[] pixels,
                              double originX, double originY, double cell, int epsg, Double noData) throws IOException {
        List<Entry> entries = new ArrayList<Entry>();
        entries.add(new Entry(256, 4, 1, longs(width)));
        entries.add(new Entry(257, 4, 1, longs(height)));
        int[] perSample = new int[samples];
        java.util.Arrays.fill(perSample, bits);
        entries.add(new Entry(258, 3, samples, shorts(perSample)));
        entries.add(new Entry(259, 3, 1, shorts(1)));
        entries.add(new Entry(262, 3, 1, shorts(samples == 3 ? 2 : 1)));
        entries.add(new Entry(273, 4, 1, null));
        entries.add(new Entry(277, 3, 1, shorts(samples)));
        entries.add(new Entry(278, 4, 1, longs(height)));
        entries.add(new Entry(279, 4, 1, longs(pixels.length)));
        entries.add(new Entry(284, 3, 1, shorts(1)));
        int[] formats = new int[samples];
        java.util.Arrays.fill(formats, sampleFormat);
        entries.add(new Entry(339, 3, samples, shorts(formats)));
        if (epsg > 0) {
            boolean geographic = epsg == 4326 || epsg == 4258 || epsg == 8307;
            entries.add(new Entry(33550, 12, 3, doubles(cell, cell, 0)));
            entries.add(new Entry(33922, 12, 6, doubles(0, 0, 0, originX, originY, 0)));
            // Kopf, dann Modelltyp, Rastertyp (Fläche) und die Nummer des Systems
            entries.add(new Entry(34735, 3, 16, shorts(1, 1, 0, 3,
                    1024, 0, 1, geographic ? 2 : 1,
                    1025, 0, 1, 1,
                    geographic ? 2048 : 3072, 0, 1, epsg)));
        }
        if (noData != null) {
            String text = (noData == Math.rint(noData) ? String.valueOf(noData.longValue()) : String.valueOf(noData)) + "\0";
            entries.add(new Entry(42113, 2, text.length(), text.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        }
        int n = entries.size();
        int ifdOffset = 8;
        int ifdSize = 2 + n * 12 + 4;
        int extra = ifdOffset + ifdSize;
        // Werte, die nicht in vier Bytes passen, liegen hinter dem Verzeichnis, auf gerader Adresse
        int[] valueOffset = new int[n];
        int cursor = extra;
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            if (e.data != null && e.data.length > 4) {
                valueOffset[i] = cursor;
                cursor += e.data.length + (e.data.length & 1);
            }
        }
        int pixelOffset = cursor;
        ByteBuffer out = ByteBuffer.allocate(pixelOffset + pixels.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(ifdOffset);
        out.putShort((short) n);
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            out.putShort((short) e.tag).putShort((short) e.type).putInt(e.count);
            if (e.tag == 273) {
                out.putInt(pixelOffset);
            } else if (e.data.length > 4) {
                out.putInt(valueOffset[i]);
            } else {
                byte[] four = new byte[4];
                System.arraycopy(e.data, 0, four, 0, e.data.length);
                out.put(four);
            }
        }
        out.putInt(0);
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            if (e.data != null && e.data.length > 4) {
                out.position(valueOffset[i]);
                out.put(e.data);
            }
        }
        out.position(pixelOffset);
        out.put(pixels);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(out.array());
        }
    }
}
