package com.dan.oradev.vector;

import com.dan.oradev.geo.Geometry;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Schreibt Objekte als CSV mit der Geometrie als WKT in der letzten Spalte
 * „WKT": Semikolon-getrennt, UTF-8 mit BOM, wie der CSV-Export des Ergebnisses.
 * So liest es Excel, und GDAL und QGIS erkennen die Geometriespalte am Namen.
 */
final class WktCsvWriter implements FeatureSink {

    static final String GEOMETRY_NAME = "WKT";

    private final File file;
    private Writer out;
    private int fields;

    WktCsvWriter(File file) {
        this.file = file;
    }

    @Override
    public void begin(List<String> names) throws IOException {
        out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8), 1 << 16);
        out.write('﻿');
        fields = names.size();
        for (String n : names) {
            out.write(quote(n));
            out.write(';');
        }
        out.write(GEOMETRY_NAME);
        out.write("\r\n");
    }

    @Override
    public void feature(List<Object> values, Geometry geometry, int epsg) throws IOException {
        for (int i = 0; i < fields; i++) {
            Object v = i < values.size() ? values.get(i) : null;
            if (v instanceof BigDecimal) {
                out.write(((BigDecimal) v).toPlainString());
            } else if (v instanceof Number) {
                out.write(String.valueOf(v));
            } else if (v != null) {
                out.write(quote(String.valueOf(v)));
            }
            out.write(';');
        }
        if (geometry != null && !geometry.isEmpty()) {
            out.write(quote(geometry.toWkt(true)));
        }
        out.write("\r\n");
    }

    @Override
    public void finish() throws IOException {
        out.flush();
    }

    @Override
    public void close() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException ignore) {
                // die Datei wird ohnehin verworfen oder ist fertig
            }
            out = null;
        }
    }

    static String quote(String s) {
        if (s.indexOf(';') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0 && s.indexOf(',') < 0) {
            return s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
