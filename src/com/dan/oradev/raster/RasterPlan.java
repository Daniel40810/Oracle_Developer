package com.dan.oradev.raster;

import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Was ein Import tun wird, Schritt für Schritt und als Text zum Lesen:
 * die GDAL-Aufrufe und das SQL. Der Plan entsteht aus dem Formular, bevor
 * irgendetwas läuft; {@link RasterImport} führt genau ihn aus.
 */
public final class RasterPlan {

    /** Ab dieser Dateigröße rät der Plan zum GDAL-Treiber. */
    static final long BIG_FILE = 256L * 1024 * 1024;
    /** Steht in der Vorschau anstelle des Passworts. */
    private static final char[] PLACEHOLDER = "PASSWORT".toCharArray();

    /** Ein Schritt des Plans. */
    public static final class Step {
        /** Was der Schritt ist. */
        public enum Kind { GDAL, SQL }

        private final Kind kind;
        private final String title;
        private final String text;

        Step(Kind kind, String title, String text) {
            this.kind = kind;
            this.title = title;
            this.text = text;
        }

        public Kind getKind() { return kind; }
        public String getTitle() { return title; }
        /** Der Aufruf oder das SQL, so wie es läuft; Geheimes ist maskiert. */
        public String getText() { return text; }
    }

    private final List<Step> steps = new ArrayList<Step>();
    private final List<String> hints = new ArrayList<String>();
    private String blocker;
    private String setupScript = "";
    private boolean prepare;
    private boolean plainPrepare;
    private String format = "TIFF";
    private GdalInstall converter;
    private GdalInstall loader;

    private RasterPlan() { }

    /**
     * Baut den Plan.
     *
     * @param file      die gewählte Datei oder {@code null}
     * @param target    das Ziel oder {@code null}
     * @param connected ob eine Verbindung offen ist
     * @param user      der Benutzer der Verbindung (für den Verbindungsstring von GDAL)
     */
    public static RasterPlan build(RasterFile file, RasterTarget target, RasterRequest r, GdalSetup setup,
                                   boolean connected, String user) {
        RasterPlan p = new RasterPlan();
        if (file == null) {
            p.blocker = "Erst eine Rasterdatei wählen";
            return p;
        }
        if (target == null) {
            p.blocker = "Zieltabelle fehlt";
            return p;
        }
        if (target.problem() != null) {
            p.blocker = target.problem();
            return p;
        }
        p.converter = setup == null ? null : setup.converter();
        p.loader = setup == null ? null : setup.loader();
        boolean reproject = r.getTargetEpsg() > 0 && r.getTargetEpsg() != file.getEpsg();
        String origin = file.getFile() == null ? "" : file.getFile().getName();
        File source = file.getFile() == null ? new File("datei") : file.getFile();
        File temp = new File("%TEMP%", "oradev_raster.tif");

        if (target.needsSetup()) {
            p.setupScript = RasterSql.createScript(target);
            p.blocker = (target.exists() ? target.getRdt() : target.getTable())
                    + " gibt es noch nicht: erst „Tabelle anlegen“ (das Skript geht ins Worksheet), dann laden";
        }

        if (r.getRoute() == RasterRequest.Route.SESSION) {
            boolean foreign = file.importFormat() == null;
            p.prepare = r.isNormalize() || reproject || foreign;
            p.plainPrepare = true;
            if (file.isBigTiff() && !p.prepare) {
                p.block("BigTIFF liest der Import über die Sitzung nicht: Vorstufe einschalten oder den GDAL-Treiber nehmen");
            }
            if (p.prepare && p.converter == null) {
                p.block(foreign ? "Das Format " + file.getDriver() + " muss erst umgewandelt werden, dafür fehlt GDAL"
                        : reproject ? "Umrechnen braucht GDAL; es ist keine Installation gefunden"
                        : "Die Vorstufe braucht GDAL; es ist keine Installation gefunden");
            }
            if (p.prepare && p.converter != null) {
                p.steps.add(new Step(Step.Kind.GDAL, "Vorstufe mit " + shortName(p.converter)
                        + (reproject ? ": nach EPSG:" + r.getTargetEpsg() + " umrechnen, als schlichtes GeoTIFF ablegen"
                        : ": in ein schlichtes GeoTIFF wandeln"),
                        RasterGdal.prepare(p.converter, source, temp, r, true).display()));
            }
            p.format = p.prepare ? "TIFF" : file.importFormat();
            // nach dem Umrechnen stehen Lage und Größe erst in der neuen Datei
            RasterFile shown = reproject ? withoutPosition(file) : file;
            String block = RasterSql.importBlock(target, r, shown, p.format == null ? "TIFF" : p.format, origin);
            if (reproject && r.getSrid() > 0) {
                block = "-- Die Georeferenz (SRID " + r.getSrid() + ") kommt nach dem Umrechnen aus der neuen Datei dazu\n" + block;
            }
            p.steps.add(new Step(Step.Kind.SQL, "Laden über die Sitzung nach " + target
                    + ": " + RasterSql.BIND_FILE + " ist der Inhalt der Datei. Kein Commit: F11 schreibt fest, F12 nimmt zurück", block));
            if (!p.prepare && !file.isPlainTiff() && "TIFF".equals(p.format)) {
                p.hints.add(file.isCompressed()
                        ? "Die Datei ist " + file.getCompression() + "-komprimiert. Komprimierte TIFF lehnt Oracle beim Import über "
                        + "die Sitzung ab (IMG-00705, geprüft mit DEFLATE): Die Vorstufe wandelt sie vorher."
                        : "Die Datei ist " + (file.isTiled() ? "gekachelt" : "nach Bändern getrennt abgelegt")
                        + ". Lehnt Oracle sie ab, hilft die Vorstufe.");
            }
            if (source.length() > BIG_FILE) {
                p.hints.add("Große Datei: Der Import über die Sitzung hält sie in der Datenbank im Speicher. "
                        + "Für solche Raster ist der GDAL-Treiber der bessere Weg.");
            }
            if (!connected) {
                p.block("Nicht verbunden");
            }
        } else {
            p.prepare = reproject;
            p.plainPrepare = false;
            if (p.loader == null) {
                p.block("Keine GDAL-Installation mit GeoRaster-Treiber gefunden (siehe „GDAL“)");
            }
            if (r.getGdalDatabase().isEmpty()) {
                p.block("Für GDAL fehlt die Datenbank: rechner:port/dienst oder ein Alias aus tnsnames.ora");
            }
            if (reproject && p.converter == null) {
                p.block("Umrechnen braucht GDAL; es ist keine Installation gefunden");
            }
            if (reproject && p.converter != null) {
                p.steps.add(new Step(Step.Kind.GDAL, "Vorstufe mit " + shortName(p.converter) + ": nach EPSG:"
                        + r.getTargetEpsg() + " umrechnen", RasterGdal.prepare(p.converter, source, temp, r, false).display()));
            }
            String key = null;
            if (!target.isKeyByTrigger()) {
                p.steps.add(new Step(Step.Kind.SQL, "Schlüssel der neuen Zeile bestimmen", RasterSql.nextKey(target)));
                key = "‹Schlüssel›";
            }
            if (p.loader != null) {
                p.steps.add(new Step(Step.Kind.GDAL, "Laden mit " + shortName(p.loader) + " nach " + target
                        + ". GDAL nimmt eine eigene Verbindung und schreibt selbst fest",
                        RasterGdal.load(p.loader, reproject ? temp : source, reproject ? null : file, target, r,
                                user == null || user.isEmpty() ? "BENUTZER" : user, PLACEHOLDER, key, origin).display()));
            }
            if (!connected) {
                p.block("Nicht verbunden: Benutzer und Passwort für GDAL kommen aus der Verbindung");
            }
        }
        if (file.isGeoreferenced() && r.getSrid() == 0) {
            p.hints.add("Ohne SRID bleibt das Raster ohne Georeferenz; die Karte kann es dann nicht einordnen.");
        } else if (!file.isGeoreferenced()) {
            p.hints.add("Die Datei nennt keine Lage. Das Raster bleibt ohne Georeferenz.");
        }
        return p;
    }

    private void block(String text) {
        // der erste Grund zählt; das Anlegen der Tabelle steht dabei hinter allem anderen zurück
        if (blocker == null || !setupScript.isEmpty() && blocker.contains("gibt es noch nicht")) {
            blocker = text;
        }
    }

    private static RasterFile withoutPosition(RasterFile f) {
        RasterFile c = new RasterFile(f.getFile(), f.getSource());
        c.setDriver("GTiff", "GeoTIFF");
        c.setSize(f.getWidth(), f.getHeight());
        for (RasterFile.Band b : f.getBands()) {
            c.addBand(b);
        }
        return c;
    }

    static String shortName(GdalInstall g) {
        return "GDAL " + (g.getVersion().isEmpty() ? "?" : g.getVersion());
    }

    public List<Step> getSteps() { return Collections.unmodifiableList(steps); }
    /** Hinweise, die den Lauf nicht verhindern. */
    public List<String> getHints() { return Collections.unmodifiableList(hints); }
    /** Warum der Plan nicht laufen kann, oder {@code null}. */
    public String getBlocker() { return blocker; }
    public boolean isRunnable() { return blocker == null && !steps.isEmpty(); }
    /** Skript, das die fehlende Tabelle anlegt; leer, wenn nichts fehlt. */
    public String getSetupScript() { return setupScript; }
    /** Läuft vor dem Laden eine Vorstufe? */
    public boolean hasPrepare() { return prepare; }
    /** Die Vorstufe erzeugt die schlichte Form für den Import über die Sitzung. */
    public boolean isPlainPrepare() { return plainPrepare; }
    /** Das Format für {@code importFrom}. */
    public String getFormat() { return format; }
    public GdalInstall getConverter() { return converter; }
    public GdalInstall getLoader() { return loader; }

    /**
     * Der Plan als Text für die Vorschau: Überschriften und GDAL-Aufrufe als
     * SQL-Kommentare, das SQL selbst unverändert.
     */
    public String preview() {
        StringBuilder sb = new StringBuilder();
        if (!setupScript.isEmpty()) {
            sb.append("-- Vorher anlegen (Knopf „Tabelle anlegen“ legt dieses Skript ins Worksheet):\n");
            for (String line : setupScript.split("\n")) {
                sb.append("--   ").append(line).append('\n');
            }
            sb.append('\n');
        }
        int n = 1;
        for (Step s : steps) {
            sb.append("-- ").append(n++).append(". ").append(s.getTitle()).append('\n');
            if (s.getKind() == Step.Kind.GDAL) {
                sb.append("--    ").append(s.getText()).append('\n');
            } else {
                sb.append(s.getText()).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString().trim() + (sb.length() == 0 ? "" : "\n");
    }

    /** Das SQL des Plans fürs Worksheet: wie die Vorschau, der Ladeblock mit einem Vermerk zu seinem Platzhalter. */
    public String worksheetText() {
        StringBuilder sb = new StringBuilder();
        if (!setupScript.isEmpty()) {
            sb.append(setupScript).append('\n');
        }
        int n = 1;
        for (Step s : steps) {
            sb.append("-- ").append(n++).append(". ").append(s.getTitle()).append('\n');
            if (s.getKind() == Step.Kind.GDAL) {
                sb.append("--    ").append(s.getText()).append('\n');
            } else if (s.getText().contains(RasterSql.BIND_FILE)) {
                sb.append("-- Dieser Block läuft nur aus dem Werkzeug „Raster“: Es hängt die Datei an ").append(RasterSql.BIND_FILE)
                        .append(".\n");
                for (String line : s.getText().split("\n")) {
                    sb.append("-- ").append(line).append('\n');
                }
            } else {
                sb.append(s.getText()).append(";\n");
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
