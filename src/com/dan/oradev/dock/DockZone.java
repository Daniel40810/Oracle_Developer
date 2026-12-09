package com.dan.oradev.dock;

/** Die vier festen Zonen des Docks. */
public enum DockZone {
    LEFT("Links"),
    CENTER("Mitte"),
    BOTTOM("Unten"),
    RIGHT("Rechts");

    private final String label;

    DockZone(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static DockZone parse(String name, DockZone def) {
        try {
            return valueOf(name);
        } catch (RuntimeException ex) {
            return def;
        }
    }
}
