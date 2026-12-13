-- ============================================================================
-- CTX_DEMO – Nachtrag: Meldungen mit Kategorien, englische Meldungen, MELDUNG_IX
-- Oracle_Developer, Phase 27 (Nachtrag). Erzeugt von erzeuge_nachtrag.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 05_rechte_nachtrag)
-- ============================================================================

-- Neulauf: löscht die Tabellen des Nachtrags samt Index und Daten. Danach 81 bis 85 neu.

PROMPT 80 Meldungen: vorhandene Tabellen entfernen (Neulauf)

DECLARE
  PROCEDURE weg(p_tabelle VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP TABLE ' || p_tabelle || ' CASCADE CONSTRAINTS PURGE';
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -942 THEN
        RAISE;
      END IF;
  END;
BEGIN
  weg('meldung_kategorie');
  weg('meldung');
  weg('meldung_en');
  weg('kategorie');
END;
/

PROMPT 80 Meldungen: Tabellen

CREATE TABLE kategorie (
  id            NUMBER(2)      PRIMARY KEY,
  name          VARCHAR2(40)   NOT NULL,
  beschreibung  VARCHAR2(400)
);
COMMENT ON TABLE kategorie IS 'Kategorien der Meldungen (Klassifikation, CTX_CLS)';

CREATE TABLE meldung (
  id              NUMBER(4)       PRIMARY KEY,
  kategorie_soll  NUMBER(2)       NOT NULL REFERENCES kategorie,
  teil            VARCHAR2(5)     NOT NULL CHECK (teil IN ('TRAIN', 'TEST')),
  text            VARCHAR2(1000)  NOT NULL
);
COMMENT ON TABLE meldung IS 'Kurzmeldungen von der Küste (erfunden): Trainings- und Prüfteil';
COMMENT ON COLUMN meldung.kategorie_soll IS 'Richtige Kategorie; für TEST nur zum Vergleich, nicht im Training';
COMMENT ON COLUMN meldung.teil IS 'TRAIN: in MELDUNG_KATEGORIE und im Training; TEST: nur zum Prüfen';

CREATE TABLE meldung_kategorie (
  meldung_id    NUMBER(4)  NOT NULL REFERENCES meldung,
  kategorie_id  NUMBER(2)  NOT NULL REFERENCES kategorie,
  PRIMARY KEY (meldung_id, kategorie_id)
) ORGANIZATION INDEX;
COMMENT ON TABLE meldung_kategorie IS 'Kategorientabelle für CTX_CLS.TRAIN (nur Trainingsmeldungen)';

CREATE TABLE meldung_en (
  id     NUMBER(4)       PRIMARY KEY,
  titel  VARCHAR2(100)   NOT NULL,
  text   VARCHAR2(1000)  NOT NULL
);
COMMENT ON TABLE meldung_en IS 'Englische Meldungen (erfunden) für CTX_ENTITY mit Oracles Wörterbuch';

PROMPT 80 Meldungen: Daten

INSERT INTO kategorie (id, name, beschreibung) VALUES (1, q'[Wetter]', q'[Wind, Sturm, Nebel, Eis, Gewitter, Vorhersage und Warnungen des Wetterdienstes]');
INSERT INTO kategorie (id, name, beschreibung) VALUES (2, q'[Verkehr und Lotsen]', q'[Fahrwasser, Schleusen, Kanal, Tonnen, Lotsen und Revierzentralen]');
INSERT INTO kategorie (id, name, beschreibung) VALUES (3, q'[Seenot]', q'[Notrufe, Seenotretter, Suche, Bergung, Verletzte, Havarien]');
INSERT INTO kategorie (id, name, beschreibung) VALUES (4, q'[Hafenbetrieb]', q'[Liegeplätze, Kräne, Umschlag, Ladung, Hafenmeister, Gebühren]');
INSERT INTO kategorie (id, name, beschreibung) VALUES (5, q'[Fischerei]', q'[Fang, Kutter, Netze, Quoten, Fischauktion, Fischmarkt]');
INSERT INTO kategorie (id, name, beschreibung) VALUES (6, q'[Fähre]', q'[Fahrplan, Überfahrt, Fahrgäste, Fahrkarten, Anleger, Ausfälle]');

INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (1, 1, 'TRAIN', q'[Sturmwarnung für die Deutsche Bucht: Wind aus Nordwest 8, in Böen 10, Seegang bis vier Meter.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (2, 2, 'TRAIN', q'[Der Lotse geht vor Cuxhaven an Bord, das Schiff folgt dem Fahrwasser bis Hamburg.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (3, 3, 'TRAIN', q'[Seenotkreuzer Theodor-Storm läuft aus: Ein Segler ist bei Helgoland in Seenot geraten.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (4, 4, 'TRAIN', q'[Liegeplatz 7 am Burchardkai ist frei, der Containerfrachter kann um sechs Uhr festmachen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (5, 5, 'TRAIN', q'[Die Krabbenkutter melden einen guten Fang vor Büsum, der Preis auf der Auktion steigt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (6, 6, 'TRAIN', q'[Die Fähre nach Amrum fällt wegen Niedrigwasser aus, die nächste Abfahrt ist um 15 Uhr.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (7, 1, 'TRAIN', q'[Dichter Nebel vor der Elbmündung, Sicht unter 200 Meter, der Wetterdienst rechnet mit Besserung am Mittag.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (8, 2, 'TRAIN', q'[Die Schleuse Brunsbüttel ist wegen Wartung gesperrt, die Schiffe warten auf der Reede.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (9, 3, 'TRAIN', q'[Mann über Bord vor Fehmarn, die Seenotretter suchen mit Hubschrauber und Rettungsboot.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (10, 4, 'TRAIN', q'[Die Kräne am Containerterminal stehen still, der Umschlag ruht bis morgen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (11, 5, 'TRAIN', q'[Die Heringsquote für die westliche Ostsee wird erneut gesenkt, viele Fischer bangen um ihre Existenz.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (12, 6, 'TRAIN', q'[Fähre Uthlande ausgebucht, für Autos gibt es erst morgen wieder Platz.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (13, 1, 'TRAIN', q'[Orkanböen über Sylt erwartet, die Sturmflutwarnung gilt bis Sonntagmorgen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (14, 2, 'TRAIN', q'[Im Nord-Ostsee-Kanal gilt für große Schiffe ein Begegnungsverbot in der Weiche Kudensee.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (15, 3, 'TRAIN', q'[Kutter Möwe meldet Wassereinbruch, die Pumpen schaffen es nicht, die Besatzung geht in die Rettungsinsel.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (16, 4, 'TRAIN', q'[Der Hafenmeister weist dem Kutter einen Platz an der Kaje im Binnenhafen zu.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (17, 5, 'TRAIN', q'[FK Seestern landet Schollen und Steinbutt in Heiligenhafen an.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (18, 6, 'TRAIN', q'[Neuer Fahrplan für die Überfahrt nach Helgoland, im Sommer zwei Abfahrten täglich.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (19, 1, 'TEST', q'[Der Wetterdienst warnt vor Sturm aus West, Windstärke 9, in Böen Orkan, hoher Seegang in der Nordsee.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (20, 2, 'TEST', q'[Lotsenpflicht im Kanal: Der Kanallotse übernimmt in Brunsbüttel und begleitet das Schiff durch die Schleuse.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (21, 3, 'TEST', q'[Notruf auf Kanal 16: Ein Segelboot ist leckgeschlagen, die Seenotretter retten drei Personen aus dem Wasser.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (22, 4, 'TEST', q'[Der Hafenmeister teilt die Liegeplätze neu ein, am Kai beginnt das Löschen der Ladung mit zwei Kränen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (23, 5, 'TEST', q'[Die Fischer melden reichen Fang: Kutter mit Hering und Scholle laufen ein, die Fischauktion beginnt früher.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (24, 6, 'TEST', q'[Die Fähre zur Insel hat Verspätung, Fahrgäste warten am Anleger, die nächste Abfahrt ist ausgebucht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (25, 1, 'TRAIN', q'[Gewitter mit Starkregen ziehen über die Kieler Bucht, danach dreht der Wind auf West.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (26, 2, 'TRAIN', q'[Die Revierzentrale meldet: Tonne 47 ist vertrieben, das Fahrwasser ist eingeschränkt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (27, 3, 'TRAIN', q'[Die Seenotretter bergen zwei Verletzte von einem brennenden Frachter vor Rügen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (28, 4, 'TRAIN', q'[Löschen der Ladung beginnt morgen früh, 2000 Tonnen Getreide gehen ins Silo.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (29, 5, 'TRAIN', q'[Die Fischauktion in Cuxhaven beginnt um fünf Uhr, gehandelt werden Kabeljau und Seelachs.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (30, 6, 'TRAIN', q'[Die Fahrkarten für die Inselfähre gibt es jetzt auch am Automaten im Hafen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (31, 1, 'TRAIN', q'[Am 14.01.2026 meldet der Wetterdienst Vereisung in der Schlei, die Eisdecke ist zehn Zentimeter dick.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (32, 2, 'TRAIN', q'[MS Albatros fordert für die Elbe einen Lotsen an, Tiefgang zwölf Meter.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (33, 3, 'TRAIN', q'[Ein Surfer wird vermisst, die Suche bei Sankt Peter-Ording dauert die ganze Nacht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (34, 4, 'TRAIN', q'[Das Hafengeld für Sportboote steigt zur neuen Saison um zehn Prozent.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (35, 5, 'TRAIN', q'[Muschelfischer dürfen im Nationalpark nur noch auf zugewiesenen Flächen ernten.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (36, 6, 'TRAIN', q'[Sonderfahrt zum Hafengeburtstag: Die Fähre legt um 18 Uhr am Anleger ab.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (37, 1, 'TRAIN', q'[Seewetterbericht für die westliche Ostsee: Wind Südwest 5, später 6, Schauerböen, Sicht gut.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (38, 2, 'TRAIN', q'[Im Verkehrstrennungsgebiet vor Terschelling fahren die Schiffe nach Osten dicht hintereinander.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (39, 3, 'TRAIN', q'[Position des Havaristen: 54°10,5'N 008°17,3'E, Leck im Vorschiff, Schlepper angefordert.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (40, 4, 'TRAIN', q'[MS Seefalke bunkert Diesel am Tankanleger, das Bunkern dauert zwei Stunden.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (41, 5, 'TRAIN', q'[Neue Netze mit größeren Maschen sollen den Beifang von Jungfischen verringern.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (42, 6, 'TRAIN', q'[Die Autofähre nach Fehmarn hat Verspätung, Wartezeit am Anleger etwa eine Stunde.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (43, 1, 'TEST', q'[Nebel und schlechte Sicht im Wattenmeer, der Wetterdienst erwartet erst am Abend Wind und klare Sicht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (44, 2, 'TEST', q'[Die Revierzentrale sperrt das Fahrwasser, Tonnen werden versetzt, Schiffe mit großem Tiefgang warten auf den Lotsen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (45, 3, 'TEST', q'[Seenotfall vor Rügen: Der Rettungshubschrauber sucht einen vermissten Angler, das Rettungsboot ist vor Ort.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (46, 4, 'TEST', q'[Containerumschlag am Terminal: Kräne laden die Container auf, der Frachter verlässt den Liegeplatz am Abend.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (47, 5, 'TEST', q'[Die Fangquote für Dorsch sinkt, die Fischer lassen die Kutter im Hafen und flicken ihre Netze.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (48, 6, 'TEST', q'[Neuer Fahrplan der Fähre: Fahrgäste mit Autos buchen die Überfahrt und die Fahrkarte vorher.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (49, 1, 'TRAIN', q'[Starker Frost lässt Treibeis auf der Elbe entstehen, der Wetterdienst warnt vor Eisgang.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (50, 2, 'TRAIN', q'[Der Tonnenleger Kormoran legt neue Tonnen in der Fahrrinne nach Husum aus.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (51, 3, 'TRAIN', q'[Ein Rettungshubschrauber fliegt einen verletzten Fischer nach Kiel aus.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (52, 4, 'TRAIN', q'[Festmacher gesucht: Der Autotransporter trifft um 22 Uhr am Liegeplatz ein.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (53, 5, 'TRAIN', q'[Kutter Hoffnung kehrt mit vollen Kisten Krabben nach Friedrichskoog zurück.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (54, 6, 'TRAIN', q'[Fahrgäste nach Föhr bitte am Anleger Dagebüll einchecken, Fahrräder kosten extra.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (55, 1, 'TRAIN', q'[Schwere Sturmböen über Helgoland, Windstärke 9 aus West, die Wellen schlagen über die Mole.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (56, 2, 'TRAIN', q'[Wegen Baggerarbeiten ist die Fahrrinne auf halbe Breite verengt, Lotsenpflicht ab 90 Meter Länge.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (57, 3, 'TRAIN', q'[Kollision zweier Segelboote in der Kieler Förde, alle Personen gerettet.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (58, 4, 'TRAIN', q'[Im Hafen Kiel werden neue Landstromanschlüsse für Kreuzfahrtschiffe gebaut.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (59, 5, 'TRAIN', q'[Die Fanggebiete in der Nordsee werden wegen der Windparks kleiner.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (60, 6, 'TRAIN', q'[Die Fähre Schleswig-Holstein läuft nach der Werftzeit wieder im Fahrplan.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (61, 1, 'TRAIN', q'[Hochdruck sorgt für ruhiges Wetter, schwacher Wind aus Ost, Sicht über zehn Seemeilen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (62, 2, 'TRAIN', q'[Die Weser ist bis Bremerhaven für Schiffe mit großem Tiefgang nur bei Hochwasser befahrbar.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (63, 3, 'TRAIN', q'[Die Seenotretter schleppen ein Motorboot mit Maschinenschaden nach Laboe.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (64, 4, 'TRAIN', q'[Der Containerumschlag ist im Jahr gestiegen, das Terminal arbeitet rund um die Uhr.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (65, 5, 'TRAIN', q'[Am Fischmarkt in Hamburg gibt es frischen Räucheraal und Granat direkt vom Kutter.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (66, 6, 'TRAIN', q'[Im Winter fährt die Fähre nach Sylt nur zweimal am Tag.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (67, 1, 'TEST', q'[Gewitterwarnung für die Ostsee: Böen bis Windstärke 8, Starkregen und Hagel, danach Wind aus Nord.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (68, 2, 'TEST', q'[Neue Betonnung im Fahrwasser nach Wismar, die Revierzentrale bittet alle Schiffe um Vorsicht an der Schleuse.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (69, 3, 'TEST', q'[Wassereinbruch auf einem Frachter, die Besatzung setzt einen Notruf ab, Seenotkreuzer und Hubschrauber sind unterwegs.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (70, 4, 'TEST', q'[Ab 01.03.2026 gelten neue Liegegebühren, der Hafenmeister kassiert das Hafengeld am Kai.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (71, 5, 'TEST', q'[Krabbenfischer und Muschelfischer streiten über Fanggebiete, die Fischer fordern eine höhere Quote.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (72, 6, 'TEST', q'[Die Abfahrt der Fähre um 21 Uhr fällt aus, Fahrgäste erhalten den Preis der Fahrkarte zurück.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (73, 1, 'TRAIN', q'[Die Vorhersage kündigt Schneeschauer und Wind aus Nord 6 für die Nordfriesischen Inseln an.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (74, 2, 'TRAIN', q'[Lotsenwechsel in Kiel-Holtenau, der Kanallotse übernimmt bis Brunsbüttel.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (75, 3, 'TRAIN', q'[Am 21.08.2026 Großübung der Seenotretter: Evakuierung eines Schiffs mit 300 Personen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (76, 4, 'TRAIN', q'[Der Kai wird saniert, Schiffe müssen bis Ende März an die Pier im Außenhafen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (77, 5, 'TRAIN', q'[Die Fanglizenz für Dorsch wird für ein weiteres Jahr ausgesetzt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (78, 6, 'TRAIN', q'[Die Fahrgastzahlen der Inselfähren steigen, in den Ferien sind viele Abfahrten ausgebucht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (79, 1, 'TRAIN', q'[Sturmflut erwartet: Das Wasser steigt zwei Meter über das mittlere Hochwasser, die Halligen melden Land unter.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (80, 2, 'TRAIN', q'[Neue Leuchtfeuer-Kennung an der Einfahrt: Fl(2) R 10s statt Oc R 6s.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (81, 3, 'TRAIN', q'[Notsignal einer Rettungsbake bei 54°30'N 007°45'E, die Suche läuft.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (82, 4, 'TRAIN', q'[Schwergut im Hafen: Ein Mobilkran verlädt Teile einer Windkraftanlage.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (83, 5, 'TRAIN', q'[Heringsschwärme vor Rügen, die Stellnetzfischer melden reiche Fänge.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (84, 6, 'TRAIN', q'[Eine neue Elektrofähre zwischen Kiel und Laboe nimmt am 15. Mai 2026 den Betrieb auf.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (85, 1, 'TRAIN', q'[Der Luftdruck fällt schnell, ein Tief nähert sich der Nordsee mit Sturm aus Südwest.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (86, 2, 'TRAIN', q'[Die Verkehrszentrale Warnemünde regelt den Schiffsverkehr bei der Ausfahrt aus dem Seekanal.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (87, 3, 'TRAIN', q'[Ein Frachter läuft vor Borkum auf Grund, Öl tritt aus, die Besatzung bleibt an Bord.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (88, 4, 'TRAIN', q'[Zoll und Hafenbehörde kontrollieren die Ladung des Frachters am Kai.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (89, 5, 'TRAIN', q'[Das Fischereiaufsichtsschiff kontrolliert Maschenweite und Fangbuch der Kutter.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (90, 6, 'TRAIN', q'[Der Fahrplanwechsel bringt eine späte Abfahrt um 21 Uhr von Wyk nach Dagebüll.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (91, 1, 'TEST', q'[Am 3. Dezember 2026 frischt der Wind auf Nordost 7 auf, Seegang drei Meter, Wetterdienst warnt vor Sturmböen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (92, 2, 'TEST', q'[Der Lotse meldet der Revierzentrale: Das Fahrwasser vor der Schleuse ist frei, die Schiffe dürfen einlaufen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (93, 3, 'TEST', q'[Die Seenotretter retten einen Angler, der bei auflaufendem Wasser auf einer Sandbank festsaß.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (94, 4, 'TEST', q'[Der Hafenmeister bittet alle Eigner, die Festmacherleinen an der Kaje zu prüfen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (95, 5, 'TEST', q'[Fangmeldung vom 12.11.2026: Die Kutter landen 800 Kilogramm Scholle und 200 Kilogramm Kabeljau an.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (96, 6, 'TEST', q'[Hunde und Fahrräder auf der Fähre bitte bei der Buchung der Fahrkarte angeben.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (97, 1, 'TRAIN', q'[Der Wetterdienst warnt vor Sturm, der Wind frischt am Nachmittag auf und dreht auf West.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (98, 2, 'TRAIN', q'[Der Lotse kommt an Bord, das Schiff läuft durch das Fahrwasser zur Schleuse.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (99, 3, 'TRAIN', q'[Notruf über Funk: Die Seenotretter laufen aus und suchen nach einem vermissten Segler.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (100, 4, 'TRAIN', q'[Der Hafenmeister weist dem Frachter einen Liegeplatz am Kai zu, die Ladung wird morgen gelöscht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (101, 5, 'TRAIN', q'[Die Fischer laufen mit ihren Kuttern aus, der Fang von Hering ist gut.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (102, 6, 'TRAIN', q'[Die Fähre fällt wegen Sturm aus, die Fahrgäste warten am Anleger auf die nächste Abfahrt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (103, 1, 'TRAIN', q'[Böen in Sturmstärke und hoher Seegang, der Wetterdienst rät Sportbooten, im Hafen zu bleiben.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (104, 2, 'TRAIN', q'[Die Revierzentrale regelt den Verkehr im Fahrwasser, große Schiffe warten auf den Lotsen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (105, 3, 'TRAIN', q'[Die Seenotretter retten zwei Personen aus einer Rettungsinsel, beide sind unterkühlt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (106, 4, 'TRAIN', q'[Am Terminal laden die Kräne Container, der Umschlag läuft im Schichtbetrieb.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (107, 5, 'TRAIN', q'[Die Fangquote für Hering steigt, die Fischer freuen sich über mehr Fang.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (108, 6, 'TRAIN', q'[Die Fahrkarten für die Fähre gibt es am Schalter und an Bord.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (109, 1, 'TRAIN', q'[Nebel am Morgen, die Sicht bleibt schlecht, erst am Mittag vertreibt der Wind den Nebel.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (110, 2, 'TRAIN', q'[Die Schleuse ist wieder frei, die Schiffe im Kanal dürfen in die Kammer einlaufen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (111, 3, 'TRAIN', q'[Ein Hubschrauber unterstützt die Suche nach einem vermissten Wassersportler.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (112, 4, 'TRAIN', q'[Der Liegeplatz am Kai ist belegt, der Frachter wartet auf der Reede auf das Festmachen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (113, 5, 'TRAIN', q'[Auf der Fischauktion erzielen Scholle und Dorsch gute Preise, die Kutter liefern früh.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (114, 6, 'TRAIN', q'[Der Fahrplan der Fähre ändert sich, im Winter gibt es weniger Abfahrten.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (115, 1, 'TRAIN', q'[Die Vorhersage für die Nordsee: Wind aus Nordwest, Sturmböen, später Schauer und mäßige Sicht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (116, 2, 'TRAIN', q'[Tonnen im Fahrwasser sind versetzt, die Revierzentrale bittet die Schiffe um langsame Fahrt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (117, 3, 'TRAIN', q'[Das Rettungsboot schleppt ein manövrierunfähiges Segelboot in den Hafen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (118, 4, 'TRAIN', q'[Die Hafenbehörde erhöht das Hafengeld, der Hafenmeister erklärt die neuen Gebühren.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (119, 5, 'TRAIN', q'[Die Fischer flicken ihre Netze im Hafen, wegen der Quote bleiben die Kutter liegen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (120, 6, 'TRAIN', q'[Die Überfahrt dauert eine Stunde, die Fahrgäste sitzen bei Sonne an Deck.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (121, 1, 'TRAIN', q'[Gewitter mit Hagel und Sturmböen, der Wetterdienst erwartet danach abflauenden Wind.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (122, 2, 'TRAIN', q'[Lotsenpflicht für Schiffe mit großem Tiefgang, der Lotse übernimmt an der Lotsenstation.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (123, 3, 'TRAIN', q'[Ein Verletzter wird von Bord geholt, der Rettungshubschrauber bringt ihn an Land.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (124, 4, 'TRAIN', q'[Festmacher machen den Containerfrachter am Liegeplatz fest, die Kräne beginnen mit dem Löschen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (125, 5, 'TRAIN', q'[Krabbenfischer melden einen schwachen Fang, die Kutter kehren früh zurück.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (126, 6, 'TRAIN', q'[Die Fähre ist ausgebucht, Fahrgäste ohne Buchung müssen auf die nächste Abfahrt warten.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (127, 1, 'TRAIN', q'[Schwacher Wind und Sonne, der Seegang geht zurück, die Sicht ist gut.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (128, 2, 'TRAIN', q'[Im Kanal herrscht dichter Verkehr, die Revierzentrale ordnet Wartezeiten vor der Schleuse an.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (129, 3, 'TRAIN', q'[Die Suche nach dem vermissten Fischer geht weiter, Seenotretter und Hubschrauber sind im Einsatz.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (130, 4, 'TRAIN', q'[Die Ladung Getreide wird am Kai in Silos gefüllt, der Umschlag dauert zwei Tage.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (131, 5, 'TRAIN', q'[Die Quote für Dorsch wird gekürzt, viele Fischer müssen ihre Kutter verkaufen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (132, 6, 'TRAIN', q'[Verspätung der Fähre: Die Abfahrt verschiebt sich um eine halbe Stunde.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (133, 1, 'TRAIN', q'[Der Wetterdienst gibt eine Sturmwarnung heraus, Windstärke acht bis neun, in Böen Orkanstärke.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (134, 2, 'TRAIN', q'[Der Kanallotse geht an der Schleuse von Bord, das Schiff setzt die Fahrt ohne Lotsen fort.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (135, 3, 'TRAIN', q'[Seenotfall: Ein Boot kentert, die Besatzung treibt im Wasser, die Seenotretter sind schnell vor Ort.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (136, 4, 'TRAIN', q'[Ein Kran fällt aus, der Containerumschlag am Terminal verzögert sich.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (137, 5, 'TRAIN', q'[Frischer Fang vom Kutter: Auf dem Fischmarkt gibt es Scholle, Hering und Krabben.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (138, 6, 'TRAIN', q'[Fahrgäste mit Fahrrad zahlen bei der Überfahrt einen Zuschlag auf die Fahrkarte.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (139, 1, 'TRAIN', q'[Eisregen und Frost, der Wetterdienst warnt vor Glätte auf den Molen und vor Vereisung an Deck.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (140, 2, 'TRAIN', q'[Die Fahrrinne wird vertieft, Schiffe mit großem Tiefgang fahren nur mit Lotsen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (141, 3, 'TRAIN', q'[Notruf eines Frachters: Feuer im Maschinenraum, die Besatzung bittet um Hilfe.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (142, 4, 'TRAIN', q'[Der Hafenmeister kontrolliert die Liegeplätze im Sportboothafen und kassiert das Hafengeld.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (143, 5, 'TRAIN', q'[Die Fischereiaufsicht prüft die Netze der Kutter und die Größe der Fische im Fang.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (144, 6, 'TRAIN', q'[Die Fähre legt pünktlich am Anleger an, die Fahrgäste gehen von Bord.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (145, 1, 'TRAIN', q'[Ein Tief zieht über die Ostsee, Wind und Seegang nehmen zu, die Vorhersage kündigt Sturm an.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (146, 2, 'TRAIN', q'[Begegnungsverkehr im Fahrwasser: Die Revierzentrale weist das kleinere Schiff in die Weiche.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (147, 3, 'TRAIN', q'[Die Seenotretter bergen ein gekentertes Boot und retten den Segler aus dem Wasser.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (148, 4, 'TRAIN', q'[Neue Kräne für das Terminal: Der Hafen erhöht seinen Containerumschlag.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (149, 5, 'TRAIN', q'[Stellnetzfischer holen ihre Netze ein, der Fang an Hering und Dorsch ist reich.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (150, 6, 'TRAIN', q'[Im Sommer fährt die Fähre öfter, der neue Fahrplan bringt zusätzliche Abfahrten.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (151, 1, 'TRAIN', q'[Dichter Nebel und kaum Wind, die Sicht liegt unter einer Seemeile, der Wetterdienst rät zur Vorsicht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (152, 2, 'TRAIN', q'[Die Schleusenkammer wird geleert, die Schiffe warten an den Dalben auf das Einlaufen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (153, 3, 'TRAIN', q'[Rettungsweste und Notsignal retten einem Angler das Leben, das Rettungsboot findet ihn rasch.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (154, 4, 'TRAIN', q'[Gefährliche Ladung im Hafen: Der Hafenmeister sperrt den Kai für die Dauer des Umschlags.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (155, 5, 'TRAIN', q'[Die Fischer fordern eine höhere Quote, der Fang von Scholle reicht kaum zum Leben.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (156, 6, 'TRAIN', q'[Die Autofähre ist voll, Fahrgäste mit Auto sollten die Überfahrt rechtzeitig buchen.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (157, 1, 'TRAIN', q'[Starkregen und Gewitter am Abend, danach klart es auf, der Wind dreht auf Nord.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (158, 2, 'TRAIN', q'[Neue Tonnen markieren das Fahrwasser, die Revierzentrale gibt die neue Betonnung bekannt.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (159, 3, 'TRAIN', q'[Großeinsatz der Seenotretter: Ein Schwimmer wird vermisst, die Suche läuft mit Booten und Hubschrauber.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (160, 4, 'TRAIN', q'[Der Frachter verlässt den Liegeplatz, der nächste Containerfrachter macht am Abend fest.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (161, 5, 'TRAIN', q'[Auf der Fischauktion wird der Fang der Nacht versteigert, die Kutter sind schon zurück.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (162, 6, 'TRAIN', q'[Die Fahrkarte gilt für Hin- und Rückfahrt mit der Fähre am selben Tag.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (163, 1, 'TRAIN', q'[Die Sturmwarnung wird aufgehoben, der Wind flaut ab, der Seegang beruhigt sich bis zum Abend.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (164, 2, 'TRAIN', q'[Der Lotse meldet sich bei der Revierzentrale ab, das Schiff verlässt das Revier.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (165, 3, 'TRAIN', q'[Die Seenotretter werden alarmiert, ein Sportboot ist leckgeschlagen und droht zu sinken.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (166, 4, 'TRAIN', q'[Der Hafenmeister bittet um Anmeldung der Ladung, bevor ein Schiff am Kai festmacht.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (167, 5, 'TRAIN', q'[Die Kutter fahren zum Fang auf Krabben hinaus, die Netze sind neu.]');
INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (168, 6, 'TRAIN', q'[Die Fähre hat Verspätung, die Fahrgäste warten am Anleger auf die Durchsage.]');

INSERT INTO meldung_kategorie (meldung_id, kategorie_id)
  SELECT id, kategorie_soll FROM meldung WHERE teil = 'TRAIN';

INSERT INTO meldung_en (id, titel, text) VALUES (1, q'[Engine trouble]', q'[Captain John Miller of North Sea Shipping Ltd. reported engine trouble near Hamburg on December 13, 2026.]');
INSERT INTO meldung_en (id, titel, text) VALUES (2, q'[Arrival in Rotterdam]', q'[The Port of Rotterdam expects the vessel at 8:00 AM on Monday. Contact the harbour office at harbour@example.org.]');
INSERT INTO meldung_en (id, titel, text) VALUES (3, q'[Search ended]', q'[Coast Guard officer Anna Larsen said the search off the coast of Denmark ended at 6:30 PM.]');
INSERT INTO meldung_en (id, titel, text) VALUES (4, q'[Timetable]', q'[For timetable changes visit www.example.org or call (555) 123-4567.]');
INSERT INTO meldung_en (id, titel, text) VALUES (5, q'[Fog in the Skagerrak]', q'[The ferry from Copenhagen to Oslo was delayed by 45 minutes due to fog in the Skagerrak.]');
INSERT INTO meldung_en (id, titel, text) VALUES (6, q'[Fuel prices]', q'[Fuel prices rose by 12% in January, the shipping company Baltic Lines Inc. said in London.]');
INSERT INTO meldung_en (id, titel, text) VALUES (7, q'[Storm flood study]', q'[Professor Maria Weber of the University of Kiel presented a study on storm floods in Germany.]');
INSERT INTO meldung_en (id, titel, text) VALUES (8, q'[Tall ship]', q'[On July 4 the tall ship Albatross will leave Bremerhaven for New York.]');
INSERT INTO meldung_en (id, titel, text) VALUES (9, q'[Herring quotas]', q'[The European Union and Norway agreed on new herring quotas for the North Sea.]');
INSERT INTO meldung_en (id, titel, text) VALUES (10, q'[Lock closed]', q'[Harbour master Peter Hansen closed the lock at Brunsbuettel for two hours on Friday.]');
INSERT INTO meldung_en (id, titel, text) VALUES (11, q'[Aground]', q'[A container ship operated by Ocean Freight Corporation ran aground near Rotterdam on March 3, 2026.]');
INSERT INTO meldung_en (id, titel, text) VALUES (12, q'[Rescue]', q'[Rescuers from the Red Cross brought 30 passengers ashore in Kiel.]');
INSERT INTO meldung_en (id, titel, text) VALUES (13, q'[Pilot station]', q'[The new pilot station opens in Cuxhaven at 10:00 AM on January 15, 2027. Questions to pilots@example.org.]');
INSERT INTO meldung_en (id, titel, text) VALUES (14, q'[Ferry tickets]', q'[Tickets for the Heligoland ferry cost 60 euros, children travel for half price.]');
INSERT INTO meldung_en (id, titel, text) VALUES (15, q'[Lighthouse keeper]', q'[Lighthouse keeper James Wilson retired after 30 years on the island of Heligoland.]');

COMMIT;

PROMPT 80 Meldungen: MELDUNG_IX – CONTEXT, Grundlage für TRAIN und CLUSTERING

CREATE INDEX meldung_ix ON meldung (text)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de');

PROMPT 80 Meldungen: Kontrolle

SELECT k.name, m.teil, COUNT(*) anzahl FROM meldung m JOIN kategorie k ON k.id = m.kategorie_soll
 GROUP BY k.name, m.teil ORDER BY k.name, m.teil;
SELECT index_name, domidx_status, domidx_opstatus FROM user_indexes WHERE index_name = 'MELDUNG_IX';
