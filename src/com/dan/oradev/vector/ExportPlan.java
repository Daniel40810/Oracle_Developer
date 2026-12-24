package com.dan.oradev.vector;

import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.sql.ResultCursor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Was ein Export tun wird, bevor er es tut: die Abfrage, die Zwischendatei,
 * der Aufruf von GDAL, und was dem Lauf im Weg steht.
 */
public final class ExportPlan {

    private final List<VectorPlan.Step> steps = new ArrayList<VectorPlan.Step>();
    private final List<String> hints = new ArrayList<String>();
    private final List<String> fields = new ArrayList<String>();
    private String blocker;
    private String head = "";
    private GdalInstall converter;
    private boolean convert;
    private boolean memory;
    private File file;

    private ExportPlan() { }

    /**
     * @param columns   die Spalten der Quelle, wenn sie bekannt sind (für die Liste der Felder); sonst {@code null}
     * @param connected ob eine Verbindung offen ist
     */
    public static ExportPlan build(ExportRequest r, List<ResultCursor.Column> columns, GdalSetup setup, boolean connected) {
        ExportPlan p = new ExportPlan();
        ExportSource source = r.getSource();
        ExportFormat format = r.getFormat();
        p.file = r.getFile();
        if (source == null) {
            p.blocker = "Erst eine Quelle wählen";
            return p;
        }
        p.head = source + " → " + (p.file == null ? "?" : p.file.getName()) + "  (" + format + ")";
        boolean memory = source.getKind() == ExportSource.Kind.MEMORY;
        p.memory = memory;
        p.blocker = source.problem();
        if (p.blocker == null && p.file == null) {
            p.blocker = "Zieldatei wählen";
        }
        if (p.blocker == null && (p.file.getParentFile() == null || !p.file.getAbsoluteFile().getParentFile().isDirectory())) {
            p.blocker = "Den Ordner der Zieldatei gibt es nicht";
        }
        if (p.blocker == null && p.file.isDirectory()) {
            p.blocker = "Das Ziel ist ein Ordner";
        }

        // die Felder, soweit die Spalten bekannt sind
        List<ResultCursor.Column> known = memory ? source.getColumns() : columns;
        ExportRows.Stats preview = null;
        if (known != null && !known.isEmpty()) {
            try {
                preview = ExportRows.preview(known, r.getGeometryColumn(), memory, format);
                p.fields.addAll(preview.names);
            } catch (IOException ex) {
                if (p.blocker == null) {
                    p.blocker = ex.getMessage();
                }
            }
        }

        // Schritt 1: lesen und schreiben
        String writes = format.isOwn() && r.getTargetEpsg() == 0 ? "als " + format.getLabel() + " schreiben"
                : "als GeoJSON-Zwischendatei schreiben";
        if (memory) {
            int n = source.getRows() == null ? 0 : source.getRows().size();
            p.steps.add(new VectorPlan.Step(VectorPlan.Step.Kind.SQL, n + (source.isSelection() ? " ausgewählte" : " geladene")
                    + (n == 1 ? " Zeile" : " Zeilen") + " aus dem Speicher " + writes, "-- " + source.getName()));
            if (source.isPartial()) {
                p.hints.add("Das Ergebnis ist nicht vollständig geladen: Exportiert werden die " + n
                        + " geladenen Zeilen. „" + ExportSource.Kind.QUERY + "“ liest alles");
            }
        } else {
            p.steps.add(new VectorPlan.Step(VectorPlan.Step.Kind.SQL, "Über die offene Sitzung lesen (alle Zeilen) und " + writes,
                    source.sql() + ";"));
            if (!connected && p.blocker == null) {
                p.blocker = "Nicht verbunden";
            }
        }

        // Schritt 2: GDAL, wenn das Format oder das Umrechnen es verlangt
        boolean wgs = format.needsWgs84();
        p.convert = !format.isOwn() || r.getTargetEpsg() > 0;
        if (format == ExportFormat.CSV && r.getTargetEpsg() > 0) {
            p.convert = false;
            if (p.blocker == null) {
                p.blocker = "CSV schreibt das Programm selbst und rechnet dabei nicht um: das Feld für EPSG leeren oder GeoJSON wählen";
            }
        }
        if (p.convert) {
            p.converter = VectorGdal.converter(setup);
            if (p.converter == null) {
                if (p.blocker == null) {
                    p.blocker = setup != null && !setup.isScanned() ? "Suche GDAL …" : format.isOwn() ? "Zum Umrechnen braucht es GDAL, und es ist keine Installation gefunden"
                            : format.getLabel() + " schreibt GDAL, und es ist keine Installation gefunden. Ohne GDAL gehen GeoJSON und CSV";
                }
            } else {
                int target = wgs ? 4326 : r.getTargetEpsg();
                p.steps.add(new VectorPlan.Step(VectorPlan.Step.Kind.GDAL, "Nach " + format.getLabel() + " wandeln"
                        + (target > 0 ? ", Koordinaten in EPSG:" + target : "") + " (" + p.converter.label() + ")",
                        VectorGdal.export(p.converter, new File("zwischen.geojson"), p.file == null ? new File("ziel") : p.file, format,
                                r.getLayerName(), 0, 0, 0, false).display()));
                p.hints.add("Koordinatensystem und Geometrietyp trägt der Lauf in den Aufruf ein, sobald er die Zeilen gelesen hat");
            }
        }

        // Hinweise zum Format
        if (wgs) {
            p.hints.add(format.getLabel() + " kennt nur Länge und Breite in WGS 84: GDAL rechnet um, wenn die Daten ein anderes System tragen");
        }
        if (format == ExportFormat.GPX) {
            p.hints.add("GPX fasst einzelne Punkte oder Linien; Zeilen ohne Geometrie bleiben weg. Die Höhe eines Punkts geht als Feld „"
                    + ExportRows.GPX_HEIGHT + "“ in die Datei");
        }
        if (format == ExportFormat.SHP) {
            p.hints.add("Ein Shapefile fasst eine Sorte von Geometrien und Feldnamen bis zehn Zeichen");
            if (preview != null && !preview.renamed.isEmpty()) {
                p.hints.add("Gekürzte Feldnamen: " + String.join(", ", preview.renamed));
            }
        }
        if (format == ExportFormat.CSV) {
            p.hints.add("CSV trägt kein Koordinatensystem: Die Geometrie steht als WKT in der Spalte " + WktCsvWriter.GEOMETRY_NAME);
        }
        if (preview != null && !preview.skipped.isEmpty()) {
            p.hints.add("Gehen nicht mit: " + String.join(", ", preview.skipped));
        }
        if (p.file != null && p.file.exists() && !p.file.isDirectory()) {
            p.hints.add("Die Datei " + p.file.getName() + " gibt es schon: Sie wird ersetzt");
        }
        return p;
    }

    public List<VectorPlan.Step> getSteps() { return Collections.unmodifiableList(steps); }
    public List<String> getHints() { return Collections.unmodifiableList(hints); }
    /** Die Namen der Felder in der Datei, soweit die Spalten der Quelle bekannt waren. */
    public List<String> getFields() { return Collections.unmodifiableList(fields); }
    public String getBlocker() { return blocker; }
    public boolean isRunnable() { return blocker == null; }
    /** {@code true}: Nach dem Lesen wandelt GDAL die Zwischendatei. */
    public boolean needsConvert() { return convert; }
    public GdalInstall getConverter() { return converter; }
    public File getFile() { return file; }

    /** Der Plan als kommentierter Text für die Vorschau. */
    public String preview() {
        StringBuilder sb = new StringBuilder();
        if (!head.isEmpty()) {
            sb.append("-- ").append(head).append('\n');
        }
        if (!fields.isEmpty()) {
            sb.append("-- Felder: ").append(String.join(", ", fields)).append('\n');
        }
        if (blocker != null) {
            sb.append("-- So nicht: ").append(blocker).append('\n');
        }
        for (int i = 0; i < steps.size(); i++) {
            VectorPlan.Step s = steps.get(i);
            sb.append('\n').append("-- Schritt ").append(i + 1).append(" (").append(s.getKind() == VectorPlan.Step.Kind.GDAL ? "GDAL" : memory ? "Speicher" : "SQL")
                    .append("): ").append(s.getTitle()).append('\n');
            if (s.getKind() == VectorPlan.Step.Kind.GDAL) {
                sb.append("-- ").append(s.getText()).append('\n');
            } else {
                sb.append(s.getText()).append('\n');
            }
        }
        if (!hints.isEmpty()) {
            sb.append('\n');
            for (String h : hints) {
                sb.append("-- ").append(h).append('\n');
            }
        }
        return sb.toString();
    }
}
