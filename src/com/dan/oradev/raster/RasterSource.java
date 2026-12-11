package com.dan.oradev.raster;

/**
 * Woher die Karte die Zellen eines Rasters bekommt: aus einem GeoRaster der
 * Datenbank oder aus einer Datei. Gelesen wird im Hintergrund; die Antwort
 * kommt auf dem EDT.
 */
public interface RasterSource {

    /** Empfänger eines gelesenen Ausschnitts. */
    interface Callback {
        /** @param grid der Ausschnitt; {@code null}, wenn das Fenster das Raster nicht trifft */
        void done(RasterGrid grid);

        void failed(String problem);
    }

    RasterMeta getMeta();

    /**
     * Liest einen Ausschnitt.
     *
     * @param level gewünschte Auflösungsstufe: Eine Zelle des Ergebnisses fasst 2 hoch level Zellen der vollen
     *              Auflösung je Richtung. Fehlen die Pyramiden dafür, verkleinert die Quelle selbst.
     * @param minX  das Fenster in Koordinaten des Rasters
     */
    void read(int level, double minX, double minY, double maxX, double maxY, Callback callback);

    /** Skript, das dem Raster Pyramiden gibt, oder {@code null}, wenn die Quelle keine kennt. */
    String pyramidScript();

    /** Gibt frei, was die Quelle hält (Zwischendateien). */
    void dispose();
}
