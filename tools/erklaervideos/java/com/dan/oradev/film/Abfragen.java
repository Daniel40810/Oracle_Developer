package com.dan.oradev.film;

import java.util.LinkedHashMap;
import java.util.Map;

/** Die Abfragen, die in den Folgen zu sehen sind; der {@link Mitschnitt} führt genau diese aus. */
final class Abfragen {

    private Abfragen() {
    }

    /** E02: Leuchttürme mit Baujahr, Höhe und Lage. JAHR gilt dem Programm als Ordnungszahl, also bleibt die Höhe der einzige Messwert. */
    static final String HOECHSTE = """
            SELECT o.name AS ort, l.baujahr AS jahr, l.hoehe, o.geometrie
              FROM leuchtturm l
              JOIN ort o ON o.id = l.ort_id
             ORDER BY l.hoehe DESC, o.name
             FETCH FIRST 12 ROWS ONLY;
            """;

    /** Dieselbe Abfrage mit allen Leuchttürmen. */
    static final String LEUCHTTUERME = """
            SELECT o.name AS ort, l.baujahr AS jahr, l.hoehe, o.geometrie
              FROM leuchtturm l
              JOIN ort o ON o.id = l.ort_id
             ORDER BY l.hoehe DESC, o.name;
            """;

    /** Höhe und Zahl der Türme je Meer. */
    static final String JE_MEER = """
            SELECT meer, COUNT(*) AS tuerme, ROUND(AVG(hoehe), 1) AS mittlere_hoehe, MIN(baujahr) AS aeltester
              FROM leuchtturm
             GROUP BY meer
             ORDER BY meer;
            """;

    /** Orte an Nord- und Ostsee mit ihrer Art. */
    static final String ORTE = """
            SELECT name, art, region, geometrie
              FROM ort
             ORDER BY region, name;
            """;

    /** Windstärke je Seegebiet über die Zeit. */
    static final String SEEWETTER = """
            SELECT ausgabe, gebiet, windstaerke
              FROM seewetter
             ORDER BY ausgabe, gebiet;
            """;

    /** Meldungen je Kategorie. */
    static final String MELDUNGEN = """
            SELECT k.name AS kategorie, COUNT(*) AS meldungen
              FROM meldung m
              JOIN kategorie k ON k.id = m.kategorie_soll
             GROUP BY k.name
             ORDER BY meldungen DESC, k.name;
            """;

    /** Alle Abfragen mit ihrem Namen, in dieser Reihenfolge. */
    static Map<String, String> alle() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Die zwölf höchsten Leuchttürme", HOECHSTE);
        m.put("Alle Leuchttürme", LEUCHTTUERME);
        m.put("Leuchttürme je Meer", JE_MEER);
        m.put("Orte", ORTE);
        m.put("Seewetter", SEEWETTER);
        m.put("Meldungen je Kategorie", MELDUNGEN);
        return m;
    }
}
