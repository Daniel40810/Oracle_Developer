package com.dan.oradev.raster;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Liest Zellwerte aus einem Bytestrom: Zeile für Zeile, je Zelle die Bänder
 * hintereinander (BIP). Auf Wunsch behält der Leser nur jede n-te Zeile und
 * Spalte; so bleibt der Speicher klein, wenn ein Raster ohne Pyramiden in
 * voller Auflösung ankommt.
 */
public final class CellDecoder {

    private CellDecoder() { }

    /** Ein Wert aus dem Puffer als {@code float}. */
    static float sample(ByteBuffer b, int at, CellType type) {
        switch (type) {
            case U8: return b.get(at) & 0xFF;
            case S8: return b.get(at);
            case U16: return b.getShort(at) & 0xFFFF;
            case S16: return b.getShort(at);
            case U32: return b.getInt(at) & 0xFFFFFFFFL;
            case S32: return b.getInt(at);
            case F32: return b.getFloat(at);
            default: return (float) b.getDouble(at);
        }
    }

    /**
     * Liest {@code rows} mal {@code cols} Zellen mit {@code bands} Bändern.
     *
     * @param step nur jede step-te Zeile und Spalte behalten; 1: alle
     * @return je Band die Werte; Größe {@code kept(rows, step)} mal {@code kept(cols, step)}
     * @throws IOException wenn der Strom vorher endet
     */
    public static float[][] decode(InputStream in, int rows, int cols, int bands, CellType type, ByteOrder order, int step)
            throws IOException {
        int s = Math.max(1, step);
        int outRows = kept(rows, s);
        int outCols = kept(cols, s);
        float[][] out = new float[bands][outRows * outCols];
        int cell = bands * type.bytes();
        byte[] row = new byte[cols * cell];
        ByteBuffer buf = ByteBuffer.wrap(row).order(order);
        for (int r = 0; r < rows; r++) {
            readFully(in, row);
            if (r % s != 0) {
                continue;
            }
            int base = (r / s) * outCols;
            for (int c = 0, oc = 0; c < cols; c += s, oc++) {
                int at = c * cell;
                for (int b = 0; b < bands; b++) {
                    out[b][base + oc] = sample(buf, at + b * type.bytes(), type);
                }
            }
        }
        return out;
    }

    /** Wie viele Zeilen oder Spalten bleiben, wenn nur jede step-te behalten wird. */
    public static int kept(int n, int step) {
        return (n + step - 1) / step;
    }

    static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) {
                throw new EOFException("Die Rasterdaten enden vorzeitig: " + off + " von " + buf.length + " Bytes einer Zeile");
            }
            off += n;
        }
    }
}
