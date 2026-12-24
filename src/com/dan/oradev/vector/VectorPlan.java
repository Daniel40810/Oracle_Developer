package com.dan.oradev.vector;

import com.dan.oradev.gdal.GdalInstall;
import com.dan.oradev.gdal.GdalSetup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Was ein Import tun wird, bevor er es tut: die Schritte in ihrer
 * Reihenfolge, die Zuordnung der Felder zu Spalten, Hinweise und der Grund,
 * wenn es so nicht geht.
 */
public final class VectorPlan {

    /** Ein Schritt des Plans. */
    public static final class Step {

        /** Wer den Schritt ausführt. */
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
        /** Der Aufruf oder die Anweisung; Passwörter sind maskiert. */
        public String getText() { return text; }
    }

    private final List<Step> steps = new ArrayList<Step>();
    private final List<String> hints = new ArrayList<String>();
    private final List<VectorField> fields = new ArrayList<VectorField>();
    private final List<String> skipped = new ArrayList<String>();
    private String blocker;
    private String setupScript;
    private String head = "";
    private int sourceSrid;
    private int targetSrid;
    private int transformTo;
    private boolean convert;
    private boolean metadata;
    private String insertSql = "";
    private GdalInstall converter;
    private GdalInstall loader;
    private VectorLayer layer;

    private VectorPlan() { }

    /**
     * Baut den Plan.
     *
     * @param connected ob eine Verbindung offen ist
     * @param user      Benutzer der Verbindung, für den Aufruf von GDAL
     */
    public static VectorPlan build(VectorFile file, VectorTarget target, VectorRequest r, GdalSetup setup, boolean connected,
                                   String user) {
        VectorPlan p = new VectorPlan();
        if (file == null) {
            p.blocker = "Erst eine Vektordatei wählen";
            return p;
        }
        VectorLayer layer = file.layer(r.getLayer());
        p.layer = layer;
        if (layer == null) {
            p.blocker = file.getLayers().isEmpty() ? "Die Datei hat keine Ebene" : "Die Ebene „" + r.getLayer() + "“ gibt es in der Datei nicht";
            return p;
        }
        if (target == null) {
            p.blocker = "Ziel fehlt";
            return p;
        }
        boolean session = r.getRoute() == VectorRequest.Route.SESSION;
        p.sourceSrid = r.getSourceSrid() > 0 ? r.getSourceSrid() : layer.getEpsg();
        p.targetSrid = r.getTargetSrid() > 0 ? r.getTargetSrid() : p.sourceSrid;
        boolean differs = p.sourceSrid > 0 && p.targetSrid > 0 && !VectorSql.sameSystem(p.sourceSrid, p.targetSrid);
        p.head = file.getFile().getName() + (file.getLayers().size() > 1 ? " · Ebene " + layer.getName() : "") + " → " + target
                + "  (" + r.getRoute() + ")";
        // Felder: bei einer vorhandenen Tabelle nur, wofür es eine Spalte gibt
        p.fields.addAll(target.accepted(layer.getFields()));
        for (VectorField f : layer.getFields()) {
            if (!p.fields.contains(f)) {
                p.skipped.add(f.getName());
            }
        }
        if (target.problem(r.getRoute()) != null) {
            p.blocker = target.problem(r.getRoute());
        }
        if (!target.exists() && target.problem() == null) {
            p.setupScript = VectorSql.createScript(target, layer.getFields());
        }
        if (p.sourceSrid == 0) {
            p.hints.add("Die Datei nennt kein Koordinatensystem: SRID der Koordinaten eintragen, sonst bleiben die Geometrien ohne SRID");
        }
        if (layer.hasZ() && !r.isDropZ()) {
            p.hints.add("Die Ebene trägt Höhen: Die Geometrien werden dreidimensional gespeichert");
            if (VectorSql.isGeodetic(p.targetSrid)) {
                p.hints.add("Höhen mit SRID " + p.targetSrid + " (Länge/Breite) weist Oracles Gültigkeitsprüfung ab (ORA-13029): "
                        + "„Höhen weglassen“ wählen, wenn die Geometrien geprüft werden sollen");
            }
        }
        if (!p.skipped.isEmpty() && target.exists()) {
            p.hints.add("Ohne passende Spalte, nicht geladen: " + String.join(", ", p.skipped));
        }

        if (session) {
            p.convert = !VectorFile.isGeoJson(file.getFile());
            if (p.convert) {
                p.converter = VectorGdal.converter(setup);
                if (p.converter == null && p.blocker == null) {
                    p.blocker = setup != null && !setup.isScanned() ? "Suche GDAL …"
                            : "Dieses Format braucht GDAL zum Umwandeln, und es ist keine Installation gefunden. "
                                    + "Ohne GDAL lädt das Programm nur GeoJSON";
                }
                if (p.converter != null) {
                    p.steps.add(new Step(Step.Kind.GDAL, "Datei nach GeoJSON umwandeln (" + p.converter.label() + ")",
                            VectorGdal.toGeoJson(p.converter, file.getFile(), layer.getName(), new java.io.File("zwischen.geojson"))
                                    .display()));
                }
            }
            p.transformTo = differs ? p.targetSrid : 0;
            p.insertSql = VectorSql.insert(target, p.fields, p.transformTo);
            p.steps.add(new Step(Step.Kind.SQL, "Zeilen einfügen, " + r.getBatchSize() + " je Stapel; die Transaktion bleibt offen",
                    p.insertSql + ";"));
            p.metadata = r.isMetadata() && !target.hasMetadata();
            if (p.metadata) {
                p.steps.add(new Step(Step.Kind.SQL, "Geometriespalte in USER_SDO_GEOM_METADATA eintragen",
                        VectorSql.metadataBlock(target, layer.hasZ() && !r.isDropZ()) + "\n/"));
            }
            if (differs) {
                p.hints.add("Oracle rechnet beim Einfügen von SRID " + p.sourceSrid + " nach " + p.targetSrid + " um (SDO_CS.TRANSFORM)");
            }
            if (!target.exists() && p.blocker == null) {
                p.blocker = "Erst die Tabelle " + target.getTable() + " anlegen: „Tabelle anlegen“";
            }
        } else {
            p.loader = VectorGdal.loader(setup);
            if (p.blocker == null) {
                if (p.loader == null) {
                    p.blocker = "Keine GDAL-Installation mit Oracle-Treiber (OCI) und ogr2ogr gefunden";
                } else if (r.getGdalDatabase().isEmpty()) {
                    p.blocker = "Für GDAL fehlt die Datenbank, etwa localhost:1521/PDBORCL";
                }
            }
            if (p.loader != null) {
                p.steps.add(new Step(Step.Kind.GDAL, (target.exists() ? "GDAL hängt an die Tabelle an" : "GDAL legt die Tabelle an und lädt")
                        + " (" + p.loader.label() + "), eigene Verbindung, schreibt stapelweise fest",
                        VectorGdal.load(p.loader, file.getFile(), layer, target, r, user == null ? "" : user, "***".toCharArray())
                                .display()));
            }
            p.setupScript = null;
            if (target.exists() && p.blocker == null) {
                p.hints.add("GDAL vergibt die Schlüssel beim Anhängen selbst (größter + 1), am Trigger vorbei. Steht die Sequence "
                        + "danach dahinter, zieht „Schlüssel-Skript“ sie nach");
            }
            if (!target.exists()) {
                p.hints.add("GDAL legt die Tabelle selbst an, mit seiner Typwahl und dem Schlüssel " + target.getIdColumn()
                        + ". Sequence und Trigger kommen danach als Skript: „Schlüssel-Skript“");
            }
            p.hints.add("Das Passwort der Verbindung geht im Aufruf an GDAL; Anzeige und Protokoll zeigen ***");
        }
        if (!target.hasIndex()) {
            p.hints.add(session ? "Nach dem Laden fehlt noch der Spatial-Index: „Index-Skript“ legt ihn ins Worksheet"
                    : "GDAL legt bei einer neuen Tabelle den Spatial-Index selbst an");
        }
        if (!connected && p.blocker == null) {
            p.blocker = "Nicht verbunden";
        }
        return p;
    }

    public List<Step> getSteps() { return Collections.unmodifiableList(steps); }
    public List<String> getHints() { return Collections.unmodifiableList(hints); }
    /** Die Felder, die geladen werden, in der Reihenfolge der Bindewerte. */
    public List<VectorField> getFields() { return Collections.unmodifiableList(fields); }
    /** Namen der Felder, für die es im Ziel keine Spalte gibt. */
    public List<String> getSkipped() { return Collections.unmodifiableList(skipped); }
    /** Warum der Plan so nicht läuft; {@code null}, wenn er läuft. */
    public String getBlocker() { return blocker; }
    public boolean isRunnable() { return blocker == null && !steps.isEmpty(); }
    /** Skript, das die Zieltabelle anlegt; {@code null}, wenn es sie gibt oder GDAL sie anlegt. */
    public String getSetupScript() { return setupScript; }
    public VectorLayer getLayer() { return layer; }
    /** SRID der Koordinaten in der Datei; 0: unbekannt. */
    public int getSourceSrid() { return sourceSrid; }
    /** SRID der Geometrien in der Tabelle. */
    public int getTargetSrid() { return targetSrid; }
    /** SRID, in das Oracle beim Einfügen umrechnet; 0: gar nicht. */
    public int getTransformTo() { return transformTo; }
    /** {@code true}, wenn GDAL die Datei erst nach GeoJSON umwandeln muss. */
    public boolean needsConvert() { return convert; }
    public boolean writesMetadata() { return metadata; }
    public String getInsertSql() { return insertSql; }
    public GdalInstall getConverter() { return converter; }
    public GdalInstall getLoader() { return loader; }

    private void fieldTable(StringBuilder sb) {
        int w = 4;
        int cw = 6;
        for (VectorField f : fields) {
            w = Math.max(w, f.getName().length());
            cw = Math.max(cw, f.getColumn().length());
        }
        for (VectorField f : fields) {
            sb.append("--   ").append(String.format("%-" + w + "s → %-" + cw + "s %s", f.getName(), f.getColumn(), f.oracleType()))
                    .append('\n');
        }
    }

    /** Der Plan zum Lesen: Kopf, Felder, Schritte, Hinweise. */
    public String preview() {
        StringBuilder sb = new StringBuilder();
        if (!head.isEmpty()) {
            sb.append("-- ").append(head).append('\n');
        }
        if (layer != null) {
            sb.append("-- ").append(layer.summary()).append('\n');
            sb.append("-- Koordinaten: ").append(sourceSrid > 0 ? "SRID " + sourceSrid : "ohne Angabe").append(" → ")
                    .append(targetSrid > 0 ? "SRID " + targetSrid : "ohne SRID").append('\n');
            if (!fields.isEmpty()) {
                sb.append("-- Felder → Spalten\n");
                fieldTable(sb);
            }
        }
        if (blocker != null) {
            sb.append("-- So nicht: ").append(blocker).append('\n');
        }
        int n = 0;
        for (Step s : steps) {
            sb.append("\n-- Schritt ").append(++n).append(" (").append(s.getKind()).append("): ").append(s.getTitle()).append('\n');
            if (s.getKind() == Step.Kind.GDAL) {
                sb.append("-- ").append(s.getText()).append('\n');
            } else {
                sb.append(s.getText()).append('\n');
            }
        }
        for (String h : hints) {
            sb.append("\n-- Hinweis: ").append(h);
        }
        if (!hints.isEmpty()) {
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Was sich im Worksheet ausführen lässt: das Skript für die Tabelle, sonst der Plan als Kommentar. */
    public String worksheetText() {
        return setupScript != null ? setupScript : preview();
    }
}
