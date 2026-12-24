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

    // ------------------------------------------------------------------ Staffel 2

    /** E04: ein Skript für F5, mit Zwischenüberschriften. */
    static final String SKRIPT = """
            PROMPT Leuchttürme je Meer
            SELECT meer, COUNT(*) AS tuerme, MAX(hoehe) AS hoechster
              FROM leuchtturm
             GROUP BY meer
             ORDER BY meer;

            PROMPT Orte je Art
            SELECT art, COUNT(*) AS orte
              FROM ort
             GROUP BY art
             ORDER BY orte DESC, art;

            PROMPT Wind ab Stärke 8
            SELECT ausgabe, gebiet, windstaerke
              FROM seewetter
             WHERE windstaerke >= 8
             ORDER BY windstaerke DESC, ausgabe, gebiet;
            """;

    /** E04: in der zweiten Zeile fehlt ein Buchstabe. */
    static final String VERTIPPT = """
            SELECT name, meer,
                   hohe
              FROM leuchtturm
             ORDER BY hoehe DESC, name;
            """;

    /** E04: dieselbe Abfrage, richtig geschrieben. */
    static final String BERICHTIGT = VERTIPPT.replace(" hohe", " hoehe");

    /** E04: ein einzelner Turm; ihn ändert die Folge und nimmt es mit Rollback zurück. */
    static final String TURM = """
            SELECT name, hoehe
              FROM leuchtturm
             WHERE name = 'Leuchtturm List-West';
            """;

    /** E07: diese Abfrage stellt das PowerShell-Skript. */
    static final String TUERME = "SELECT name, meer, baujahr, hoehe FROM leuchtturm ORDER BY name";

    /** E07: dieselbe Tabelle mit Bindevariablen. */
    static final String TUERME_BIND = "SELECT name, hoehe FROM leuchtturm WHERE meer = :meer AND hoehe >= :hoehe ORDER BY hoehe DESC, name";

    /** E07: Wind ab einer Stärke, über eine Bindevariable. */
    static final String WIND_BIND = "SELECT ausgabe, gebiet, windstaerke FROM seewetter WHERE windstaerke >= :stark ORDER BY ausgabe, gebiet";

    /** E07: ein SQL-Fehler, den PowerShell fängt. */
    static final String FALSCH = "SELECT hohe FROM leuchtturm";

    /** E06: der Ort in der Mitte, die Umkreise und die Breiten der Puffer in Metern. Der jeweils erste Wert steht im Film, die übrigen sind Vorrat. */
    static final String MITTE = "Kiel";
    static final String[] UMKREISE = {"40000", "25000", "50000"};
    static final String[] PUFFER = {"5000", "10000", "20000"};

    /** Was E04 in Worksheets ausführt; {@link #SKRIPT} läuft als Skript, das Übrige als einzelne Anweisung. */
    static Map<String, String> worksheet() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Skript mit drei Abfragen", SKRIPT);
        m.put("Abfrage mit Tippfehler", VERTIPPT);
        m.put("Abfrage ohne Tippfehler", BERICHTIGT);
        m.put("Ein Turm", TURM);
        return m;
    }

    // ------------------------------------------------------------------

    // ------------------------------------------------------------------ Staffel 3

    /** E09: Zu diesen Abfragen holt der Mitschnitt den Ausführungsplan (F10) und das Ergebnis. */
    static Map<String, String> plaene() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Plan: Türme je Region", PLAN_REGION);
        m.put("Plan: Kreuzprodukt", PLAN_KREUZ);
        m.put("Plan: mit Verbindung", PLAN_VERBUNDEN);
        m.put("Plan: über den Schlüssel", PLAN_SCHLUESSEL);
        m.put("Plan: über den Text-Index", PLAN_TEXT);
        return m;
    }

    static final String PLAN_REGION = """
            SELECT o.region, COUNT(*) AS tuerme, MAX(l.hoehe) AS hoechster
              FROM leuchtturm l
              JOIN ort o ON o.id = l.ort_id
             GROUP BY o.region
             ORDER BY hoechster DESC, o.region;
            """;

    /** Hier fehlt die Verbindung zwischen den Tabellen: Jede Meldung trifft jede Kategorie. */
    static final String PLAN_KREUZ = """
            SELECT k.name, COUNT(*) AS meldungen
              FROM meldung m, kategorie k
             GROUP BY k.name
             ORDER BY k.name;
            """;

    /** Dieselbe Abfrage mit der Verbindung. */
    static final String PLAN_VERBUNDEN = """
            SELECT k.name, COUNT(*) AS meldungen
              FROM meldung m, kategorie k
             WHERE k.id = m.kategorie_soll
             GROUP BY k.name
             ORDER BY k.name;
            """;

    static final String PLAN_SCHLUESSEL = """
            SELECT name, hoehe
              FROM leuchtturm
             WHERE id = 7;
            """;

    static final String PLAN_TEXT = """
            SELECT id, text
              FROM meldung
             WHERE CONTAINS(text, 'Sturm') > 0
             ORDER BY id;
            """;

    /** E10: diese Tabelle geht in eine Datei. */
    static final String AUSFUHR = "ORT";
    /** E10: So könnten neue Tabellen heißen; das Programm fragt nach, ob es sie schon gibt. Angelegt wird keine. */
    static final String[] NEUE_TABELLEN = {"KUESTENORTE", "KUESTENORT", "ORTE_AN_DER_KUESTE"};
    static final String[] NEUE_RASTER = {"SATELLITENBILD", "EVEREST_LANDSAT", "HOEHEN"};

    // ------------------------------------------------------------------

    /** Alle Abfragen der ersten Staffel mit ihrem Namen, in dieser Reihenfolge. */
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
