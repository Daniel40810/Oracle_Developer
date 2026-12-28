package com.dan.oradev.conn;

import java.util.Set;

/**
 * Was der Benutzer an einer Verbindung für Claude freigibt: die vier Häkchen im Dialog „Für Claude freigeben …“. Der MCP-Server
 * liest sie vor jedem Aufruf ({@link ClaudeShares}) und kann sie nicht ändern.
 */
public enum ClaudeShare {
    /** Objekte, Spalten, Kommentare, Quelltext, DDL, Rechte, Änderungen und Ausführungspläne; keine Zeilen. */
    STRUCTURE("Struktur und Quelltext", "Struktur", "Claude liest Tabellen, Spalten, Kommentare, Vorgabewerte, Rechte, Quelltext und DDL, "
            + "vergleicht mit der letzten Claude-Info und lässt sich Ausführungspläne zeigen. Zeilen aus Tabellen liest es nicht. Passwörter "
            + "in Quelltexten erkennt die Maske nur in bekannten Schreibweisen."),
    /** Die acht Abschnitte des Cockpits. */
    COCKPIT("Cockpit", "Cockpit", "Claude liest die acht Abschnitte des Cockpits. „Sitzungen“ nennt Windows-Benutzer und Rechner, „Teure "
            + "Anweisungen“ die ersten 300 Zeichen SQL, also auch Werte darin."),
    /** Das Kapitel „Beispielzeilen“ der Claude-Info; nur zusammen mit {@link #STRUCTURE}. */
    SAMPLES("Beispielzeilen", "Beispielzeilen", "Echte Daten: je Tabelle bis zu drei Zeilen, Werte auf 200 Zeichen gekürzt. Geht nur zusammen "
            + "mit „Struktur und Quelltext“."),
    /** Skripte ablegen, die der Benutzer selbst öffnet und ausführt; liest nichts. */
    WORKSHEET("Skripte ins Worksheet", "Worksheet", "Claude legt SQL-Skripte für diese Verbindung ab. Die Statuszeile meldet sie, ein Klick "
            + "öffnet sie in einem neuen Worksheet. Ausführen kannst nur du.");

    private final String label;
    private final String shortLabel;
    private final String explanation;

    ClaudeShare(String label, String shortLabel, String explanation) {
        this.label = label;
        this.shortLabel = shortLabel;
        this.explanation = explanation;
    }

    public String getLabel() { return label; }

    /** Für den Baum und die Antworten des Servers. */
    public String getShortLabel() { return shortLabel; }

    /** Was Claude damit zu sehen bekommt; steht unter dem Häkchen. */
    public String getExplanation() { return explanation; }

    /** „Struktur, Cockpit“; leer, wenn nichts freigegeben ist. */
    public static String list(Set<ClaudeShare> shares) {
        StringBuilder sb = new StringBuilder();
        for (ClaudeShare s : values()) {
            if (shares.contains(s)) {
                sb.append(sb.length() == 0 ? "" : ", ").append(s.shortLabel);
            }
        }
        return sb.toString();
    }
}
