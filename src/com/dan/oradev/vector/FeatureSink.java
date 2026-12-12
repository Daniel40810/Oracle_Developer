package com.dan.oradev.vector;

import com.dan.oradev.geo.Geometry;

import java.io.IOException;
import java.util.List;

/** Nimmt die Objekte eines Exports entgegen und schreibt sie in eine Datei. */
interface FeatureSink {

    /** Einmal vor dem ersten Objekt: die Namen der Felder, in der Reihenfolge der Werte. */
    void begin(List<String> names) throws IOException;

    /**
     * @param values   je Feld ein Wert: Text, Zahl oder {@code null}
     * @param geometry die Geometrie oder {@code null}
     * @param epsg     EPSG-Nummer der Geometrie; 0: unbekannt
     */
    void feature(List<Object> values, Geometry geometry, int epsg) throws IOException;

    /** Schließt die Datei ab. */
    void finish() throws IOException;

    /** Gibt die Datei frei, auch nach einem Fehler. */
    void close();
}
