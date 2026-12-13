# -*- coding: utf-8 -*-
"""Daten für den CTX_DEMO-Nachtrag (Phase 27): Meldungen mit Kategorien, englische Meldungen,
Regeln für die Entitäten. Alles erfunden; Testdaten, keine Quelle.
"""

# ============================================================================ Kategorien
KATEGORIEN = [
    (1, "Wetter", "Wind, Sturm, Nebel, Eis, Gewitter, Vorhersage und Warnungen des Wetterdienstes"),
    (2, "Verkehr und Lotsen", "Fahrwasser, Schleusen, Kanal, Tonnen, Lotsen und Revierzentralen"),
    (3, "Seenot", "Notrufe, Seenotretter, Suche, Bergung, Verletzte, Havarien"),
    (4, "Hafenbetrieb", "Liegeplätze, Kräne, Umschlag, Ladung, Hafenmeister, Gebühren"),
    (5, "Fischerei", "Fang, Kutter, Netze, Quoten, Fischauktion, Fischmarkt"),
    (6, "Fähre", "Fahrplan, Überfahrt, Fahrgäste, Fahrkarten, Anleger, Ausfälle"),
]

# ============================================================================ Meldungen
# Je Kategorie 16 Meldungen; „P“ markiert die vier zum Prüfen (nicht im Training). Dazu kommen je
# Kategorie 12 weitere Lernmeldungen (_MEHR, seit dem ersten Lauf): 24 zum Lernen, 4 zum Prüfen.
# Ein paar Meldungen tragen Futter für die eigenen Entitäten-Regeln: Datum, Koordinaten,
# Schiffsnamen mit MS/FK/Kutter/Fähre/Seenotkreuzer/Tonnenleger, Leuchtfeuer-Kennungen.
_MELDUNGEN = {
    1: [
        ("", "Sturmwarnung für die Deutsche Bucht: Wind aus Nordwest 8, in Böen 10, Seegang bis vier Meter."),
        ("", "Dichter Nebel vor der Elbmündung, Sicht unter 200 Meter, der Wetterdienst rechnet mit Besserung am Mittag."),
        ("", "Orkanböen über Sylt erwartet, die Sturmflutwarnung gilt bis Sonntagmorgen."),
        ("P", "Der Wetterdienst warnt vor Sturm aus West, Windstärke 9, in Böen Orkan, hoher Seegang in der Nordsee."),
        ("", "Gewitter mit Starkregen ziehen über die Kieler Bucht, danach dreht der Wind auf West."),
        ("", "Am 14.01.2026 meldet der Wetterdienst Vereisung in der Schlei, die Eisdecke ist zehn Zentimeter dick."),
        ("", "Seewetterbericht für die westliche Ostsee: Wind Südwest 5, später 6, Schauerböen, Sicht gut."),
        ("P", "Nebel und schlechte Sicht im Wattenmeer, der Wetterdienst erwartet erst am Abend Wind und klare Sicht."),
        ("", "Starker Frost lässt Treibeis auf der Elbe entstehen, der Wetterdienst warnt vor Eisgang."),
        ("", "Schwere Sturmböen über Helgoland, Windstärke 9 aus West, die Wellen schlagen über die Mole."),
        ("", "Hochdruck sorgt für ruhiges Wetter, schwacher Wind aus Ost, Sicht über zehn Seemeilen."),
        ("P", "Gewitterwarnung für die Ostsee: Böen bis Windstärke 8, Starkregen und Hagel, danach Wind aus Nord."),
        ("", "Die Vorhersage kündigt Schneeschauer und Wind aus Nord 6 für die Nordfriesischen Inseln an."),
        ("", "Sturmflut erwartet: Das Wasser steigt zwei Meter über das mittlere Hochwasser, die Halligen melden Land unter."),
        ("", "Der Luftdruck fällt schnell, ein Tief nähert sich der Nordsee mit Sturm aus Südwest."),
        ("P", "Am 3. Dezember 2026 frischt der Wind auf Nordost 7 auf, Seegang drei Meter, Wetterdienst warnt vor Sturmböen."),
    ],
    2: [
        ("", "Der Lotse geht vor Cuxhaven an Bord, das Schiff folgt dem Fahrwasser bis Hamburg."),
        ("", "Die Schleuse Brunsbüttel ist wegen Wartung gesperrt, die Schiffe warten auf der Reede."),
        ("", "Im Nord-Ostsee-Kanal gilt für große Schiffe ein Begegnungsverbot in der Weiche Kudensee."),
        ("P", "Lotsenpflicht im Kanal: Der Kanallotse übernimmt in Brunsbüttel und begleitet das Schiff durch die Schleuse."),
        ("", "Die Revierzentrale meldet: Tonne 47 ist vertrieben, das Fahrwasser ist eingeschränkt."),
        ("", "MS Albatros fordert für die Elbe einen Lotsen an, Tiefgang zwölf Meter."),
        ("", "Im Verkehrstrennungsgebiet vor Terschelling fahren die Schiffe nach Osten dicht hintereinander."),
        ("P", "Die Revierzentrale sperrt das Fahrwasser, Tonnen werden versetzt, Schiffe mit großem Tiefgang warten auf den Lotsen."),
        ("", "Der Tonnenleger Kormoran legt neue Tonnen in der Fahrrinne nach Husum aus."),
        ("", "Wegen Baggerarbeiten ist die Fahrrinne auf halbe Breite verengt, Lotsenpflicht ab 90 Meter Länge."),
        ("", "Die Weser ist bis Bremerhaven für Schiffe mit großem Tiefgang nur bei Hochwasser befahrbar."),
        ("P", "Neue Betonnung im Fahrwasser nach Wismar, die Revierzentrale bittet alle Schiffe um Vorsicht an der Schleuse."),
        ("", "Lotsenwechsel in Kiel-Holtenau, der Kanallotse übernimmt bis Brunsbüttel."),
        ("", "Neue Leuchtfeuer-Kennung an der Einfahrt: Fl(2) R 10s statt Oc R 6s."),
        ("", "Die Verkehrszentrale Warnemünde regelt den Schiffsverkehr bei der Ausfahrt aus dem Seekanal."),
        ("P", "Der Lotse meldet der Revierzentrale: Das Fahrwasser vor der Schleuse ist frei, die Schiffe dürfen einlaufen."),
    ],
    3: [
        ("", "Seenotkreuzer Theodor-Storm läuft aus: Ein Segler ist bei Helgoland in Seenot geraten."),
        ("", "Mann über Bord vor Fehmarn, die Seenotretter suchen mit Hubschrauber und Rettungsboot."),
        ("", "Kutter Möwe meldet Wassereinbruch, die Pumpen schaffen es nicht, die Besatzung geht in die Rettungsinsel."),
        ("P", "Notruf auf Kanal 16: Ein Segelboot ist leckgeschlagen, die Seenotretter retten drei Personen aus dem Wasser."),
        ("", "Die Seenotretter bergen zwei Verletzte von einem brennenden Frachter vor Rügen."),
        ("", "Ein Surfer wird vermisst, die Suche bei Sankt Peter-Ording dauert die ganze Nacht."),
        ("", "Position des Havaristen: 54°10,5'N 008°17,3'E, Leck im Vorschiff, Schlepper angefordert."),
        ("P", "Seenotfall vor Rügen: Der Rettungshubschrauber sucht einen vermissten Angler, das Rettungsboot ist vor Ort."),
        ("", "Ein Rettungshubschrauber fliegt einen verletzten Fischer nach Kiel aus."),
        ("", "Kollision zweier Segelboote in der Kieler Förde, alle Personen gerettet."),
        ("", "Die Seenotretter schleppen ein Motorboot mit Maschinenschaden nach Laboe."),
        ("P", "Wassereinbruch auf einem Frachter, die Besatzung setzt einen Notruf ab, Seenotkreuzer und Hubschrauber sind unterwegs."),
        ("", "Am 21.08.2026 Großübung der Seenotretter: Evakuierung eines Schiffs mit 300 Personen."),
        ("", "Notsignal einer Rettungsbake bei 54°30'N 007°45'E, die Suche läuft."),
        ("", "Ein Frachter läuft vor Borkum auf Grund, Öl tritt aus, die Besatzung bleibt an Bord."),
        ("P", "Die Seenotretter retten einen Angler, der bei auflaufendem Wasser auf einer Sandbank festsaß."),
    ],
    4: [
        ("", "Liegeplatz 7 am Burchardkai ist frei, der Containerfrachter kann um sechs Uhr festmachen."),
        ("", "Die Kräne am Containerterminal stehen still, der Umschlag ruht bis morgen."),
        ("", "Der Hafenmeister weist dem Kutter einen Platz an der Kaje im Binnenhafen zu."),
        ("P", "Der Hafenmeister teilt die Liegeplätze neu ein, am Kai beginnt das Löschen der Ladung mit zwei Kränen."),
        ("", "Löschen der Ladung beginnt morgen früh, 2000 Tonnen Getreide gehen ins Silo."),
        ("", "Das Hafengeld für Sportboote steigt zur neuen Saison um zehn Prozent."),
        ("", "MS Seefalke bunkert Diesel am Tankanleger, das Bunkern dauert zwei Stunden."),
        ("P", "Containerumschlag am Terminal: Kräne laden die Container auf, der Frachter verlässt den Liegeplatz am Abend."),
        ("", "Festmacher gesucht: Der Autotransporter trifft um 22 Uhr am Liegeplatz ein."),
        ("", "Im Hafen Kiel werden neue Landstromanschlüsse für Kreuzfahrtschiffe gebaut."),
        ("", "Der Containerumschlag ist im Jahr gestiegen, das Terminal arbeitet rund um die Uhr."),
        ("P", "Ab 01.03.2026 gelten neue Liegegebühren, der Hafenmeister kassiert das Hafengeld am Kai."),
        ("", "Der Kai wird saniert, Schiffe müssen bis Ende März an die Pier im Außenhafen."),
        ("", "Schwergut im Hafen: Ein Mobilkran verlädt Teile einer Windkraftanlage."),
        ("", "Zoll und Hafenbehörde kontrollieren die Ladung des Frachters am Kai."),
        ("P", "Der Hafenmeister bittet alle Eigner, die Festmacherleinen an der Kaje zu prüfen."),
    ],
    5: [
        ("", "Die Krabbenkutter melden einen guten Fang vor Büsum, der Preis auf der Auktion steigt."),
        ("", "Die Heringsquote für die westliche Ostsee wird erneut gesenkt, viele Fischer bangen um ihre Existenz."),
        ("", "FK Seestern landet Schollen und Steinbutt in Heiligenhafen an."),
        ("P", "Die Fischer melden reichen Fang: Kutter mit Hering und Scholle laufen ein, die Fischauktion beginnt früher."),
        ("", "Die Fischauktion in Cuxhaven beginnt um fünf Uhr, gehandelt werden Kabeljau und Seelachs."),
        ("", "Muschelfischer dürfen im Nationalpark nur noch auf zugewiesenen Flächen ernten."),
        ("", "Neue Netze mit größeren Maschen sollen den Beifang von Jungfischen verringern."),
        ("P", "Die Fangquote für Dorsch sinkt, die Fischer lassen die Kutter im Hafen und flicken ihre Netze."),
        ("", "Kutter Hoffnung kehrt mit vollen Kisten Krabben nach Friedrichskoog zurück."),
        ("", "Die Fanggebiete in der Nordsee werden wegen der Windparks kleiner."),
        ("", "Am Fischmarkt in Hamburg gibt es frischen Räucheraal und Granat direkt vom Kutter."),
        ("P", "Krabbenfischer und Muschelfischer streiten über Fanggebiete, die Fischer fordern eine höhere Quote."),
        ("", "Die Fanglizenz für Dorsch wird für ein weiteres Jahr ausgesetzt."),
        ("", "Heringsschwärme vor Rügen, die Stellnetzfischer melden reiche Fänge."),
        ("", "Das Fischereiaufsichtsschiff kontrolliert Maschenweite und Fangbuch der Kutter."),
        ("P", "Fangmeldung vom 12.11.2026: Die Kutter landen 800 Kilogramm Scholle und 200 Kilogramm Kabeljau an."),
    ],
    6: [
        ("", "Die Fähre nach Amrum fällt wegen Niedrigwasser aus, die nächste Abfahrt ist um 15 Uhr."),
        ("", "Fähre Uthlande ausgebucht, für Autos gibt es erst morgen wieder Platz."),
        ("", "Neuer Fahrplan für die Überfahrt nach Helgoland, im Sommer zwei Abfahrten täglich."),
        ("P", "Die Fähre zur Insel hat Verspätung, Fahrgäste warten am Anleger, die nächste Abfahrt ist ausgebucht."),
        ("", "Die Fahrkarten für die Inselfähre gibt es jetzt auch am Automaten im Hafen."),
        ("", "Sonderfahrt zum Hafengeburtstag: Die Fähre legt um 18 Uhr am Anleger ab."),
        ("", "Die Autofähre nach Fehmarn hat Verspätung, Wartezeit am Anleger etwa eine Stunde."),
        ("P", "Neuer Fahrplan der Fähre: Fahrgäste mit Autos buchen die Überfahrt und die Fahrkarte vorher."),
        ("", "Fahrgäste nach Föhr bitte am Anleger Dagebüll einchecken, Fahrräder kosten extra."),
        ("", "Die Fähre Schleswig-Holstein läuft nach der Werftzeit wieder im Fahrplan."),
        ("", "Im Winter fährt die Fähre nach Sylt nur zweimal am Tag."),
        ("P", "Die Abfahrt der Fähre um 21 Uhr fällt aus, Fahrgäste erhalten den Preis der Fahrkarte zurück."),
        ("", "Die Fahrgastzahlen der Inselfähren steigen, in den Ferien sind viele Abfahrten ausgebucht."),
        ("", "Eine neue Elektrofähre zwischen Kiel und Laboe nimmt am 15. Mai 2026 den Betrieb auf."),
        ("", "Der Fahrplanwechsel bringt eine späte Abfahrt um 21 Uhr von Wyk nach Dagebüll."),
        ("P", "Hunde und Fahrräder auf der Fähre bitte bei der Buchung der Fahrkarte angeben."),
    ],
}


# Weitere Lernmeldungen (nach dem ersten Lauf): Mit 12 Lernmeldungen je Kategorie lernte der
# Entscheidungsbaum Einzelwörter auswendig (Zahlen, Ortsnamen) und traf nur 3 der 24 Prüfmeldungen.
# Diese Meldungen wiederholen den Fachwortschatz ihrer Kategorie, mit wenig Zahlen und Orten.
# Keine Futter für die Entitäten-Regeln (kein Datum, keine Koordinate, kein Schiffsname).
_MEHR = {
    1: [
        "Der Wetterdienst warnt vor Sturm, der Wind frischt am Nachmittag auf und dreht auf West.",
        "Böen in Sturmstärke und hoher Seegang, der Wetterdienst rät Sportbooten, im Hafen zu bleiben.",
        "Nebel am Morgen, die Sicht bleibt schlecht, erst am Mittag vertreibt der Wind den Nebel.",
        "Die Vorhersage für die Nordsee: Wind aus Nordwest, Sturmböen, später Schauer und mäßige Sicht.",
        "Gewitter mit Hagel und Sturmböen, der Wetterdienst erwartet danach abflauenden Wind.",
        "Schwacher Wind und Sonne, der Seegang geht zurück, die Sicht ist gut.",
        "Der Wetterdienst gibt eine Sturmwarnung heraus, Windstärke acht bis neun, in Böen Orkanstärke.",
        "Eisregen und Frost, der Wetterdienst warnt vor Glätte auf den Molen und vor Vereisung an Deck.",
        "Ein Tief zieht über die Ostsee, Wind und Seegang nehmen zu, die Vorhersage kündigt Sturm an.",
        "Dichter Nebel und kaum Wind, die Sicht liegt unter einer Seemeile, der Wetterdienst rät zur Vorsicht.",
        "Starkregen und Gewitter am Abend, danach klart es auf, der Wind dreht auf Nord.",
        "Die Sturmwarnung wird aufgehoben, der Wind flaut ab, der Seegang beruhigt sich bis zum Abend.",
    ],
    2: [
        "Der Lotse kommt an Bord, das Schiff läuft durch das Fahrwasser zur Schleuse.",
        "Die Revierzentrale regelt den Verkehr im Fahrwasser, große Schiffe warten auf den Lotsen.",
        "Die Schleuse ist wieder frei, die Schiffe im Kanal dürfen in die Kammer einlaufen.",
        "Tonnen im Fahrwasser sind versetzt, die Revierzentrale bittet die Schiffe um langsame Fahrt.",
        "Lotsenpflicht für Schiffe mit großem Tiefgang, der Lotse übernimmt an der Lotsenstation.",
        "Im Kanal herrscht dichter Verkehr, die Revierzentrale ordnet Wartezeiten vor der Schleuse an.",
        "Der Kanallotse geht an der Schleuse von Bord, das Schiff setzt die Fahrt ohne Lotsen fort.",
        "Die Fahrrinne wird vertieft, Schiffe mit großem Tiefgang fahren nur mit Lotsen.",
        "Begegnungsverkehr im Fahrwasser: Die Revierzentrale weist das kleinere Schiff in die Weiche.",
        "Die Schleusenkammer wird geleert, die Schiffe warten an den Dalben auf das Einlaufen.",
        "Neue Tonnen markieren das Fahrwasser, die Revierzentrale gibt die neue Betonnung bekannt.",
        "Der Lotse meldet sich bei der Revierzentrale ab, das Schiff verlässt das Revier.",
    ],
    3: [
        "Notruf über Funk: Die Seenotretter laufen aus und suchen nach einem vermissten Segler.",
        "Die Seenotretter retten zwei Personen aus einer Rettungsinsel, beide sind unterkühlt.",
        "Ein Hubschrauber unterstützt die Suche nach einem vermissten Wassersportler.",
        "Das Rettungsboot schleppt ein manövrierunfähiges Segelboot in den Hafen.",
        "Ein Verletzter wird von Bord geholt, der Rettungshubschrauber bringt ihn an Land.",
        "Die Suche nach dem vermissten Fischer geht weiter, Seenotretter und Hubschrauber sind im Einsatz.",
        "Seenotfall: Ein Boot kentert, die Besatzung treibt im Wasser, die Seenotretter sind schnell vor Ort.",
        "Notruf eines Frachters: Feuer im Maschinenraum, die Besatzung bittet um Hilfe.",
        "Die Seenotretter bergen ein gekentertes Boot und retten den Segler aus dem Wasser.",
        "Rettungsweste und Notsignal retten einem Angler das Leben, das Rettungsboot findet ihn rasch.",
        "Großeinsatz der Seenotretter: Ein Schwimmer wird vermisst, die Suche läuft mit Booten und Hubschrauber.",
        "Die Seenotretter werden alarmiert, ein Sportboot ist leckgeschlagen und droht zu sinken.",
    ],
    4: [
        "Der Hafenmeister weist dem Frachter einen Liegeplatz am Kai zu, die Ladung wird morgen gelöscht.",
        "Am Terminal laden die Kräne Container, der Umschlag läuft im Schichtbetrieb.",
        "Der Liegeplatz am Kai ist belegt, der Frachter wartet auf der Reede auf das Festmachen.",
        "Die Hafenbehörde erhöht das Hafengeld, der Hafenmeister erklärt die neuen Gebühren.",
        "Festmacher machen den Containerfrachter am Liegeplatz fest, die Kräne beginnen mit dem Löschen.",
        "Die Ladung Getreide wird am Kai in Silos gefüllt, der Umschlag dauert zwei Tage.",
        "Ein Kran fällt aus, der Containerumschlag am Terminal verzögert sich.",
        "Der Hafenmeister kontrolliert die Liegeplätze im Sportboothafen und kassiert das Hafengeld.",
        "Neue Kräne für das Terminal: Der Hafen erhöht seinen Containerumschlag.",
        "Gefährliche Ladung im Hafen: Der Hafenmeister sperrt den Kai für die Dauer des Umschlags.",
        "Der Frachter verlässt den Liegeplatz, der nächste Containerfrachter macht am Abend fest.",
        "Der Hafenmeister bittet um Anmeldung der Ladung, bevor ein Schiff am Kai festmacht.",
    ],
    5: [
        "Die Fischer laufen mit ihren Kuttern aus, der Fang von Hering ist gut.",
        "Die Fangquote für Hering steigt, die Fischer freuen sich über mehr Fang.",
        "Auf der Fischauktion erzielen Scholle und Dorsch gute Preise, die Kutter liefern früh.",
        "Die Fischer flicken ihre Netze im Hafen, wegen der Quote bleiben die Kutter liegen.",
        "Krabbenfischer melden einen schwachen Fang, die Kutter kehren früh zurück.",
        "Die Quote für Dorsch wird gekürzt, viele Fischer müssen ihre Kutter verkaufen.",
        "Frischer Fang vom Kutter: Auf dem Fischmarkt gibt es Scholle, Hering und Krabben.",
        "Die Fischereiaufsicht prüft die Netze der Kutter und die Größe der Fische im Fang.",
        "Stellnetzfischer holen ihre Netze ein, der Fang an Hering und Dorsch ist reich.",
        "Die Fischer fordern eine höhere Quote, der Fang von Scholle reicht kaum zum Leben.",
        "Auf der Fischauktion wird der Fang der Nacht versteigert, die Kutter sind schon zurück.",
        "Die Kutter fahren zum Fang auf Krabben hinaus, die Netze sind neu.",
    ],
    6: [
        "Die Fähre fällt wegen Sturm aus, die Fahrgäste warten am Anleger auf die nächste Abfahrt.",
        "Die Fahrkarten für die Fähre gibt es am Schalter und an Bord.",
        "Der Fahrplan der Fähre ändert sich, im Winter gibt es weniger Abfahrten.",
        "Die Überfahrt dauert eine Stunde, die Fahrgäste sitzen bei Sonne an Deck.",
        "Die Fähre ist ausgebucht, Fahrgäste ohne Buchung müssen auf die nächste Abfahrt warten.",
        "Verspätung der Fähre: Die Abfahrt verschiebt sich um eine halbe Stunde.",
        "Fahrgäste mit Fahrrad zahlen bei der Überfahrt einen Zuschlag auf die Fahrkarte.",
        "Die Fähre legt pünktlich am Anleger an, die Fahrgäste gehen von Bord.",
        "Im Sommer fährt die Fähre öfter, der neue Fahrplan bringt zusätzliche Abfahrten.",
        "Die Autofähre ist voll, Fahrgäste mit Auto sollten die Überfahrt rechtzeitig buchen.",
        "Die Fahrkarte gilt für Hin- und Rückfahrt mit der Fähre am selben Tag.",
        "Die Fähre hat Verspätung, die Fahrgäste warten am Anleger auf die Durchsage.",
    ],
}
for _kat, _liste in _MEHR.items():
    _MELDUNGEN[_kat] = _MELDUNGEN[_kat] + [("", _t) for _t in _liste]


def _meldungen():
    out = []
    nr = 0
    # verzahnt: erst die erste Meldung jeder Kategorie, dann die zweite …, damit die Ids gemischt sind;
    # die ersten 96 Ids sind dieselben wie vor dem Nachtrag der weiteren Lernmeldungen
    for k in range(len(_MELDUNGEN[1])):
        for kat in sorted(_MELDUNGEN):
            nr += 1
            teil, text = _MELDUNGEN[kat][k]
            out.append((nr, kat, "TEST" if teil == "P" else "TRAIN", text))
    return out


# (id, kategorie, teil, text)
MELDUNGEN = _meldungen()

# ============================================================================ Englische Meldungen
MELDUNGEN_EN = [
    (1, "Engine trouble",
     "Captain John Miller of North Sea Shipping Ltd. reported engine trouble near Hamburg on December 13, 2026."),
    (2, "Arrival in Rotterdam",
     "The Port of Rotterdam expects the vessel at 8:00 AM on Monday. Contact the harbour office at harbour@example.org."),
    (3, "Search ended",
     "Coast Guard officer Anna Larsen said the search off the coast of Denmark ended at 6:30 PM."),
    (4, "Timetable",
     "For timetable changes visit www.example.org or call (555) 123-4567."),
    (5, "Fog in the Skagerrak",
     "The ferry from Copenhagen to Oslo was delayed by 45 minutes due to fog in the Skagerrak."),
    (6, "Fuel prices",
     "Fuel prices rose by 12% in January, the shipping company Baltic Lines Inc. said in London."),
    (7, "Storm flood study",
     "Professor Maria Weber of the University of Kiel presented a study on storm floods in Germany."),
    (8, "Tall ship",
     "On July 4 the tall ship Albatross will leave Bremerhaven for New York."),
    (9, "Herring quotas",
     "The European Union and Norway agreed on new herring quotas for the North Sea."),
    (10, "Lock closed",
     "Harbour master Peter Hansen closed the lock at Brunsbuettel for two hours on Friday."),
    (11, "Aground",
     "A container ship operated by Ocean Freight Corporation ran aground near Rotterdam on March 3, 2026."),
    (12, "Rescue",
     "Rescuers from the Red Cross brought 30 passengers ashore in Kiel."),
    (13, "Pilot station",
     "The new pilot station opens in Cuxhaven at 10:00 AM on January 15, 2027. Questions to pilots@example.org."),
    (14, "Ferry tickets",
     "Tickets for the Heligoland ferry cost 60 euros, children travel for half price."),
    (15, "Lighthouse keeper",
     "Lighthouse keeper James Wilson retired after 30 years on the island of Heligoland."),
]

# ============================================================================ Eigene Entitäten-Regeln (deutsch)
# CTX_ENTITY verschluckt nach einem Wort mit ä, ö, ü, ß oder ° den folgenden Leerraum (gemessen im
# ersten Lauf: „Blitz weiß rot 10 s“ wurde zu „Blitz weißrot 10 s“, „Kutter Möwe meldet“ zu „Kutter
# Möwemeldet“). Darum schreibt CTX_DEMO_LERNEN den Text vor EXTRACT Zeichen für Zeichen um (gleiche
# Länge, die Fundstellen bleiben gültig) und holt den Fund aus dem Original zurück. Die Regeln stehen
# deshalb in der Umschrift: ä→a, ö→o, ü→u, ß→s, °→#, jedes andere Nicht-ASCII-Zeichen → _.
UMSCHRIFT = str.maketrans("äöüÄÖÜß°", "aouAOUs#")


def umschrift(text):
    """Wie ctx_demo_lernen.umschrift: gleiche Länge, nur ASCII."""
    t = text.translate(UMSCHRIFT)
    return "".join(c if ord(c) < 128 else "_" for c in t)


# POSIX-Ausdrücke ohne \d und ohne (?:) – nur Klammern, [0-9], Alternativen; die erste
# Klammer umfasst den ganzen Treffer (sie wird zur Entität). Groß/klein zählt. Alles in Umschrift.
MONATE = "Januar|Februar|Marz|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember"
REGELN_DE = [
    (1, "leuchtfeuer_kennung",
     r"((Blitzgruppe|Blitz|Unterbrochen|Gleichtakt|Funkel|Festfeuer)( (weis|rot|grun))+ [0-9]+(,[0-9]+)? s)",
     "Kennung in deutscher Schreibweise, z. B. Blitz weiß 10 s (Umschrift: Blitz weis 10 s)"),
    (2, "leuchtfeuer_kennung",
     r"((Oc|Fl|Iso|Q|VQ|Mo)(\([0-9]+\))?( [WRG]+)? [0-9]+(,[0-9]+)?s)",
     "Internationale Kennung, z. B. Fl(2) R 10s"),
    (3, "koordinate",
     r"([0-9]{1,2}#[0-9]{1,2}(,[0-9]+)?'[NS] [0-9]{1,3}#[0-9]{1,2}(,[0-9]+)?'[EOW])",
     "Position in Grad und Minuten, z. B. 54°10,5'N 008°17,3'E (Umschrift: 54#10,5'N 008#17,3'E)"),
    (4, "datum",
     r"([0-9]{1,2}\.[0-9]{1,2}\.[0-9]{4})",
     "Datum in Ziffern, z. B. 13.12.2026"),
    (5, "datum",
     r"([0-9]{1,2}\. (" + MONATE + ") [0-9]{4})",
     "Datum mit Monatsnamen, z. B. 3. Dezember 2026 (März in Umschrift: Marz)"),
    (6, "schiffsname",
     r"((MS|FK|SK|Kutter|Fahre|Seenotkreuzer|Tonnenleger) [A-Z][a-z]+(-[A-Z][a-z]+)?)",
     "Schiffsname nach Kürzel oder Schiffsart, z. B. MS Seefalke, Fähre Uthlande (Umschrift: Fahre Uthlande)"),
]
for _r in REGELN_DE:
    assert all(ord(c) < 128 for c in _r[2]), _r
# Regel 5 hängt davon ab, ob der Satzerkenner „3.“ als Satzende liest – in der Rechnung „unsicher“.
UNSICHER = {5}

# Stopp-Entitäten: blenden aus, was die Policy sonst fände
STOPP_EN = [(None, "day", "Wochentage nicht als Entität ausgeben")]
# Namen wie im Text; 83 schreibt sie in Umschrift („Kutter Mowe“), denn so sieht EXTRACT den Text.
STOPP_DE = [("Kutter Möwe", "schiffsname", "Probe: dieser Schiffsname wird ausgeblendet")]
