package com.dan.oradev.conn;

/**
 * Was Claude über den MCP-Server mit einer Verbindung darf. Einstellen lässt es sich nur im Verbindungsdialog; der Server liest
 * die Einstellung vor jedem Aufruf und kann sie nicht ändern.
 */
public enum ClaudeAccess {
    /** Die Verbindung gibt es für Claude nicht. */
    OFF("aus"),
    /** Objekte, Spalten, Quelltext und DDL, keine Zeilen. */
    STRUCTURE("Struktur"),
    /** Dazu lesende Abfragen. */
    DATA("Struktur und Daten");

    private final String label;

    ClaudeAccess(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Die kleinere der beiden Stufen. */
    public ClaudeAccess atMost(ClaudeAccess limit) {
        return compareTo(limit) <= 0 ? this : limit;
    }

    /** Liest den gespeicherten Namen; Unbekanntes gilt als nicht freigegeben. */
    static ClaudeAccess parse(String s) {
        for (ClaudeAccess a : values()) {
            if (a.name().equals(s)) {
                return a;
            }
        }
        return OFF;
    }

    @Override
    public String toString() {
        return "Claude: " + label;
    }
}
