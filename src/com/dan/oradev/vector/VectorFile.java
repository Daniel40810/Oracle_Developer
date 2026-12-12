package com.dan.oradev.vector;

import com.dan.oradev.gdal.Json;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Was über eine Vektordatei bekannt ist: Format, Ebenen und woher die Auskunft stammt. */
public final class VectorFile {

    private static final Pattern WKT_EPSG = Pattern.compile("(?:ID|AUTHORITY)\\[\"EPSG\",\"?(\\d+)\"?\\]\\]\\s*$");

    private final File file;
    private final String driver;
    private final List<VectorLayer> layers;
    private final String source;

    public VectorFile(File file, String driver, List<VectorLayer> layers, String source) {
        this.file = file;
        this.driver = driver == null ? "" : driver;
        this.layers = Collections.unmodifiableList(new ArrayList<VectorLayer>(layers));
        this.source = source == null ? "" : source;
    }

    public File getFile() { return file; }
    /** Kurzname des Formats bei GDAL, etwa „GPKG" oder „ESRI Shapefile". */
    public String getDriver() { return driver; }
    public List<VectorLayer> getLayers() { return layers; }
    /** Woher die Auskunft stammt: „GDAL 3.11.3" oder „selbst gelesen". */
    public String getSource() { return source; }

    public VectorLayer layer(String name) {
        for (VectorLayer l : layers) {
            if (l.getName().equals(name)) {
                return l;
            }
        }
        return layers.isEmpty() ? null : name == null || name.isEmpty() ? layers.get(0) : null;
    }

    /** {@code true}, wenn das Programm die Datei selbst lesen kann: GeoJSON, auch als Folge von Zeilen. */
    public static boolean isGeoJson(File f) {
        String n = f == null ? "" : f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".geojson") || n.endsWith(".json") || n.endsWith(".geojsonl") || n.endsWith(".geojsons")
                || n.endsWith(".ndjson");
    }

    public String summary() {
        if (layers.isEmpty()) {
            return file.getName() + " · " + driver + " · keine Ebene";
        }
        return (driver.isEmpty() ? "" : driver + " · ") + (layers.size() == 1 ? layers.get(0).summary() : layers.size() + " Ebenen")
                + " · " + source;
    }

    // ------------------------------------------------------------------ aus ogrinfo -json

    /**
     * Liest die Auskunft von {@code ogrinfo -json}.
     *
     * @throws IllegalArgumentException wenn der Text nicht die erwartete Form hat
     */
    public static VectorFile fromOgrJson(File file, String json, String source) {
        Object root;
        try {
            root = Json.parse(json);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Die Auskunft von ogrinfo ist kein JSON: " + ex.getMessage());
        }
        if (!(root instanceof Map) || !(((Map<?, ?>) root).get("layers") instanceof List)) {
            throw new IllegalArgumentException("Die Auskunft von ogrinfo nennt keine Ebenen");
        }
        List<VectorLayer> layers = new ArrayList<VectorLayer>();
        for (Object l : Json.list(root, "layers")) {
            String name = Json.text(l, "name");
            List<Object> geoms = Json.list(l, "geometryFields");
            Object g = geoms.isEmpty() ? null : geoms.get(0);
            String type = g == null ? "ohne Geometrie" : Json.text(g, "type");
            double[] extent = g == null ? null : Json.numbers(g, "extent");
            int epsg = 0;
            String srs = "";
            if (g != null) {
                Double code = Json.number(g, "coordinateSystem", "projjson", "id", "code");
                String authority = Json.text(g, "coordinateSystem", "projjson", "id", "authority");
                if (code != null && (authority == null || "EPSG".equalsIgnoreCase(authority))) {
                    epsg = code.intValue();
                }
                String wkt = Json.text(g, "coordinateSystem", "wkt");
                if (epsg == 0 && wkt != null) {
                    Matcher m = WKT_EPSG.matcher(wkt.trim());
                    if (m.find()) {
                        epsg = Integer.parseInt(m.group(1));
                    }
                }
                String n = Json.text(g, "coordinateSystem", "projjson", "name");
                srs = n == null ? "" : n;
            }
            Double count = Json.number(l, "featureCount");
            List<VectorField> fields = new ArrayList<VectorField>();
            for (Object f : Json.list(l, "fields")) {
                Double w = Json.number(f, "width");
                fields.add(VectorField.ofOgr(Json.text(f, "name"), Json.text(f, "type"), Json.text(f, "subType"),
                        w == null ? 0 : w.intValue()));
            }
            String t = type == null ? "" : type;
            boolean z = t.contains("3D") || t.contains("25D") || t.matches(".*[a-z]Z(M)?$") || t.endsWith(" Z") || t.endsWith(" ZM");
            layers.add(new VectorLayer(name, t, count == null ? -1 : count.longValue(), extent != null && extent.length >= 4 ? extent : null,
                    epsg, srs, z, fields));
        }
        String driver = Json.text(root, "driverShortName");
        return new VectorFile(file, driver, layers, source);
    }

    // ------------------------------------------------------------------ selbst gelesen

    /** Was sich beim Durchlesen über ein Feld zeigt. */
    private static final class Seen {
        boolean bool;
        boolean integer;
        boolean big;
        boolean real;
        boolean text;
        boolean date;
        boolean dateTime;
        boolean other;
        int maxLen;

        void add(Object v) {
            if (v == null) {
                return;
            }
            if (v instanceof Boolean) {
                bool = true;
            } else if (v instanceof Number) {
                double d = ((Number) v).doubleValue();
                if (d == Math.rint(d) && Math.abs(d) < 9e15) {
                    integer = true;
                    big |= Math.abs(d) > Integer.MAX_VALUE;
                } else {
                    real = true;
                }
                maxLen = Math.max(maxLen, VectorField.plain((Number) v).length());
            } else if (v instanceof String) {
                String s = (String) v;
                maxLen = Math.max(maxLen, s.length());
                if (VectorField.looksLikeWhen(s, false)) {
                    date = true;
                } else if (VectorField.looksLikeWhen(s, true)) {
                    dateTime = true;
                } else {
                    text = true;
                }
            } else {
                other = true;
                maxLen = Math.max(maxLen, VectorField.json(v).length());
            }
        }

        VectorField field(String name) {
            boolean number = integer || real;
            boolean when = date || dateTime;
            int sorts = (bool ? 1 : 0) + (number ? 1 : 0) + (text ? 1 : 0) + (when ? 1 : 0) + (other ? 1 : 0);
            if (sorts > 1 || text || sorts == 0) {
                return new VectorField(name, VectorField.Kind.TEXT, maxLen);
            }
            if (bool) {
                return new VectorField(name, VectorField.Kind.BOOL, 0);
            }
            if (number) {
                return new VectorField(name, real ? VectorField.Kind.REAL : big ? VectorField.Kind.LONG : VectorField.Kind.INT, 0);
            }
            if (when) {
                return new VectorField(name, dateTime ? VectorField.Kind.DATETIME : VectorField.Kind.DATE, 0);
            }
            return new VectorField(name, VectorField.Kind.OTHER, maxLen);
        }
    }

    /**
     * Liest eine GeoJSON-Datei ganz durch und leitet daraus ab, was sonst
     * GDAL sagt: Zahl der Objekte, Ausdehnung, Geometrietypen, Felder mit
     * ihren Typen. Das dauert bei großen Dateien und gehört nicht auf den EDT.
     */
    public static VectorFile scan(File file, String source) throws IOException {
        final Map<String, Seen> seen = new LinkedHashMap<String, Seen>();
        final TreeSet<Integer> kinds = new TreeSet<Integer>();
        final double[] ext = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        final boolean[] z = new boolean[1];
        final long[] broken = new long[1];
        GeoJsonReader.Header h = GeoJsonReader.read(file, (props, geometry) -> {
            for (Map.Entry<String, Object> e : props.entrySet()) {
                Seen s = seen.get(e.getKey());
                if (s == null) {
                    s = new Seen();
                    seen.put(e.getKey(), s);
                }
                s.add(e.getValue());
            }
            try {
                GeoShape shape = GeoShape.of(geometry, false);
                if (shape != null) {
                    kinds.add(shape.getKind());
                    z[0] |= shape.getDim() == 3;
                    ext[0] = Math.min(ext[0], shape.getMinX());
                    ext[1] = Math.min(ext[1], shape.getMinY());
                    ext[2] = Math.max(ext[2], shape.getMaxX());
                    ext[3] = Math.max(ext[3], shape.getMaxY());
                }
            } catch (IllegalArgumentException ex) {
                broken[0]++;
            }
            return true;
        });
        List<VectorField> fields = new ArrayList<VectorField>();
        for (Map.Entry<String, Seen> e : seen.entrySet()) {
            fields.add(e.getValue().field(e.getKey()));
        }
        String type;
        if (kinds.isEmpty()) {
            type = "ohne Geometrie";
        } else if (kinds.size() == 1) {
            type = GeoShape.kindName(kinds.first());
        } else {
            StringBuilder sb = new StringBuilder("gemischt:");
            for (Integer k : kinds) {
                sb.append(' ').append(GeoShape.kindName(k));
            }
            type = sb.toString();
        }
        String name = h.getName().isEmpty() ? file.getName().replaceFirst("\\.[A-Za-z]+$", "") : h.getName();
        VectorLayer layer = new VectorLayer(name, type, h.getFeatures(), ext[0] <= ext[2] ? ext : null, h.getEpsg(),
                h.isCrsStated() ? "" : "nach dem Standard WGS 84", z[0], fields);
        return new VectorFile(file, "GeoJSON", Collections.singletonList(layer), source
                + (broken[0] > 0 ? " · " + broken[0] + " Geometrien unlesbar" : ""));
    }
}
