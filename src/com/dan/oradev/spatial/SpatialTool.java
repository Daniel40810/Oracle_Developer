package com.dan.oradev.spatial;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Die Spatial-Werkzeuge. Jedes erzeugt SQL, das im Worksheet sichtbar bleibt. */
public enum SpatialTool {

    EXTENT("Ausdehnung", "Umschließendes Rechteck aller Geometrien, dazu Zeilen- und Geometriezahl"),
    VALIDATE("Geometrien prüfen", "Listet ungültige Geometrien mit dem Befund der Datenbank", Need.TOLERANCE),
    MEASURE("Länge und Fläche", "Hängt Länge und Fläche jeder Geometrie an die Zeilen", Need.TOLERANCE),
    TRANSFORM("Umrechnen", "Rechnet die Geometrien in ein anderes Koordinatensystem um", Need.SRID),
    BUFFER("Puffer", "Fläche im festen Abstand um jede Geometrie", Need.DISTANCE, Need.TOLERANCE),
    WITHIN("Im Umkreis", "Zeilen, die höchstens den Abstand von der Bezugsgeometrie entfernt liegen",
            Need.DISTANCE, Need.TOLERANCE, Need.REFERENCE, Need.INDEX_OPTION),
    NEAREST("Nächste Nachbarn", "Die Zeilen, die der Bezugsgeometrie am nächsten liegen",
            Need.COUNT, Need.TOLERANCE, Need.REFERENCE, Need.INDEX_OPTION),
    WINDOW("Im Kartenausschnitt", "Zeilen, die den sichtbaren Ausschnitt der Karte berühren",
            Need.TOLERANCE, Need.WINDOW, Need.INDEX_OPTION),
    METADATA("Metadaten eintragen", "Skript: trägt die Spalte mit Ausdehnung und SRID in USER_SDO_GEOM_METADATA ein",
            Need.TOLERANCE, Need.TABLE, Need.SCRIPT),
    INDEX("Spatial-Index anlegen", "Skript: legt den räumlichen Index auf der Spalte an", Need.TABLE, Need.SCRIPT);

    /** Was ein Werkzeug an Angaben braucht oder was es auszeichnet. */
    public enum Need {
        /** Abstand. */
        DISTANCE,
        /** Anzahl der Treffer. */
        COUNT,
        /** Ziel-SRID. */
        SRID,
        /** Toleranz. */
        TOLERANCE,
        /** Bezugsgeometrie von der Karte. */
        REFERENCE,
        /** Sichtbarer Kartenausschnitt. */
        WINDOW,
        /** Wahl zwischen Index-Operator und Funktion. */
        INDEX_OPTION,
        /** Braucht eine Tabelle; eine Abfrage als Quelle genügt nicht. */
        TABLE,
        /** Erzeugt ein Skript, das die Datenbank ändert; es wird nie von selbst ausgeführt. */
        SCRIPT
    }

    private final String title;
    private final String hint;
    private final Set<Need> needs;

    SpatialTool(String title, String hint, Need... needs) {
        this.title = title;
        this.hint = hint;
        this.needs = needs.length == 0 ? Collections.<Need>emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(Arrays.asList(needs)));
    }

    public String getTitle() { return title; }
    public String getHint() { return hint; }

    public boolean needs(Need need) {
        return needs.contains(need);
    }

    /** {@code true} bei den Werkzeugen, die nur ein Skript fürs Worksheet liefern. */
    public boolean isScript() {
        return needs.contains(Need.SCRIPT);
    }

    @Override
    public String toString() {
        return title;
    }
}
