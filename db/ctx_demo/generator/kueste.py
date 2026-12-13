# -*- coding: utf-8 -*-
"""Küstenarchiv – Testdaten für das Schema CTX_DEMO.

Alle Texte sind für diese Testdaten geschrieben. Orte und Koordinaten sind echt
(gerundet); Baujahre, Höhen, Kennungen, Logbücher, Wetterberichte, Funksprüche und
Hafenhandbücher sind vereinfacht oder frei erfunden und keine Quelle.
"""

# ---------------------------------------------------------------- ORT
# (id, name, art, region, länge, breite, beschreibung)
ORTE = [
    (1, "Husum", "Hafen", "Nordfriesland", 9.05, 54.48,
     "Die graue Stadt am Meer hat einen Tidehafen, in dem Krabbenkutter festmachen. "
     "Ein hoher Deich schützt die Altstadt vor der Sturmflut. "
     "Von der Hafenspitze sieht man bei klarem Wetter bis zur Hallig Südfall."),
    (2, "Westerhever", "Leuchtturm", "Eiderstedt", 8.64, 54.37,
     "Der Leuchtturm steht auf einer Warft mitten in der Salzwiese, flankiert von zwei Wärterhäusern. "
     "Früher lebte hier ein Leuchtturmwärter mit seiner Familie. "
     "Bei Niedrigwasser fällt das Watt trocken, Priele durchziehen den Sand."),
    (3, "Pellworm", "Insel", "Nordfriesland", 8.65, 54.52,
     "Die Insel liegt tiefer als der Meeresspiegel und ist ganz von einem Deich umgeben. "
     "Nach der Sturmflut von 1634 blieb nur ein Rest der alten Insel Strand übrig. "
     "Der Leuchtturm im Süden ist weithin zu sehen, Seehunde liegen auf den Sänden."),
    (4, "Hallig Hooge", "Hallig", "Nordfriesland", 8.55, 54.57,
     "Die Häuser stehen auf Warften, denn bei Landunter überspült die Flut die ganze Hallig. "
     "Der Königspesel erinnert an den Besuch eines dänischen Königs nach einer Sturmflut. "
     "Ausflugsschiffe fahren im Sommer täglich von Schlüttsiel herüber."),
    (5, "Hallig Langeneß", "Hallig", "Nordfriesland", 8.60, 54.63,
     "Langeneß ist die größte Hallig, ihre Warften reihen sich wie Perlen aneinander. "
     "Eine Lorenbahn verbindet die Hallig über den Damm mit dem Festland. "
     "Bei Sturm und Flut bleiben die Bewohner auf ihren Warften, bis das Wasser abläuft."),
    (6, "Amrum", "Insel", "Nordfriesland", 8.35, 54.65,
     "Amrum besitzt einen der breitesten Strände der Nordsee, den Kniepsand. "
     "Der rot-weiße Leuchtturm steht auf einer Düne bei Nebel. "
     "Die Fähre legt in Wittdün an, Möwen begleiten das Schiff."),
    (7, "List auf Sylt", "Hafen", "Sylt", 8.43, 55.02,
     "Im nördlichsten Hafen Deutschlands landen Austern und Krabben an. "
     "Die Fähre fährt von List hinüber nach Havneby auf Rømø. "
     "Am Ellenbogen stehen zwei kleine Leuchttürme, List-West und List-Ost."),
    (8, "Kampen", "Leuchtturm", "Sylt", 8.34, 54.95,
     "Das Rote Kliff fällt hier steil zum Strand ab. "
     "Der schwarz-weiße Leuchtturm zählt zu den ältesten der Insel; ein Leuchtturmwärter bediente einst die Lampe. "
     "Westwind treibt den Sand über die Dünen."),
    (9, "Hörnum", "Leuchtturm", "Sylt", 8.29, 54.76,
     "An der Südspitze der Insel ragt der Leuchtturm über den Hafen. "
     "Ausflugsschiffe fahren von hier zu den Seehundbänken. "
     "Die Odde, der Dünenhaken, verliert bei jeder Sturmflut Sand."),
    (10, "Helgoland", "Insel", "Deutsche Bucht", 7.89, 54.18,
     "Die rote Felseninsel liegt weit draußen in der Deutschen Bucht. "
     "Hier soll Klaus Störtebeker 1401 gefangen worden sein. "
     "Auf der Düne liegen Kegelrobben und Seehunde, die Fähre bringt Gäste aus Cuxhaven."),
    (11, "Büsum", "Hafen", "Dithmarschen", 8.86, 54.13,
     "Der Fischereihafen ist Heimat einer großen Flotte von Krabbenkuttern. "
     "Ein kleiner rot-weißer Leuchtturm markiert die Hafeneinfahrt. "
     "Bei Sturmflut wird das Sperrwerk geschlossen, der Deich hält das Wasser zurück."),
    (12, "Brunsbüttel", "Kanal", "Dithmarschen", 9.14, 53.89,
     "Hier beginnt der Nord-Ostsee-Kanal mit seinen großen Schleusen. "
     "Frachter warten auf der Elbe, bis ein Lotse an Bord kommt. "
     "Die Straße am Deich führt bis zur Aussichtsplattform an den Schleusen."),
    (13, "Cuxhaven", "Hafen", "Elbmündung", 8.70, 53.87,
     "An der Alten Liebe schauen Besucher den Schiffen auf der Elbe nach. "
     "Im alten Fischereihafen liegt ein restaurierter Ewer neben modernen Kuttern. "
     "Bei Niedrigwasser führt der Weg durch das Watt bis zur Insel Neuwerk."),
    (14, "Neuwerk", "Insel", "Elbmündung", 8.50, 53.92,
     "Der wuchtige Turm auf der Insel ist das älteste Bauwerk Hamburgs und diente lange als Leuchtturm. "
     "Ein Leuchtturmwärter hütete das Feuer, das die Schiffe vor dem Watt warnte. "
     "Wattwagen bringen Gäste bei Ebbe durch den Priel."),
    (15, "Rungholt", "Untergegangen", "Nordfriesland", 8.68, 54.47,
     "Die reiche Stadt Rungholt versank 1362 in der Sturmflut, die man die Grote Mandränke nennt. "
     "Bei Niedrigwasser tauchen im Watt manchmal Reste von Warften und Brunnen auf."),
    (16, "Hallig Südfall", "Hallig", "Nordfriesland", 8.68, 54.46,
     "Auf der kleinen Hallig gibt es nur ein einziges Haus auf einer Warft. "
     "In ihrer Nähe vermutet man die Reste von Rungholt im Watt."),
    (17, "Nordstrand", "Halbinsel", "Nordfriesland", 8.85, 54.49,
     "Nordstrand war einst eine Insel, heute verbindet ein Damm sie mit dem Festland. "
     "Der Deich wurde nach jeder großen Sturmflut erhöht. "
     "Vom Hafen Strucklahnungshörn fahren Schiffe nach Pellworm."),
    (18, "Tönning", "Hafen", "Eiderstedt", 8.94, 54.32,
     "Der historische Hafen an der Eider war einst ein wichtiger Umschlagplatz. "
     "Heute liegen hier Kutter und ein altes Segelschiff. "
     "Das Eidersperrwerk schützt das Land vor Sturmflut und Hochwasser."),
    (19, "St. Peter-Ording", "Strand", "Eiderstedt", 8.63, 54.30,
     "Pfahlbauten stehen auf hohen Stelzen im Sand, damit die Flut unter ihnen hindurchläuft. "
     "Der Strand ist so breit, dass Strandsegler über ihn fahren. "
     "Im Watt vor dem Strand suchen Austernfischer nach Nahrung."),
    (20, "Tümlauer Bucht", "Bucht", "Eiderstedt", 8.70, 54.35,
     "Die stille Bucht liegt zwischen Westerhever und St. Peter. "
     "Ein Seehund ruht auf der Sandbank, Möwen und Seeschwalben brüten in der Salzwiese."),
    (21, "Kiel", "Hafen", "Kieler Förde", 10.14, 54.32,
     "Die Landeshauptstadt liegt an der Förde; Fähren fahren von hier nach Norwegen und Schweden. "
     "Zur Kieler Woche füllt sich der Hafen mit Segelschiffen aus aller Welt. "
     "Bei Holtenau mündet der Nord-Ostsee-Kanal in die Ostsee."),
    (22, "Friedrichsort", "Leuchtturm", "Kieler Förde", 10.19, 54.39,
     "Das Leuchtfeuer auf der Spitze von Friedrichsort markiert die enge Stelle der Förde. "
     "Hier passieren alle Schiffe, die in den Kieler Hafen wollen."),
    (23, "Bülk", "Leuchtturm", "Kieler Förde", 10.20, 54.45,
     "Der Leuchtturm Bülk steht an der Einfahrt zur Kieler Förde. "
     "Bei gutem Wetter kann man über eine Wendeltreppe hinaufsteigen und weit über die Ostsee schauen."),
    (24, "Laboe", "Hafen", "Kieler Förde", 10.22, 54.40,
     "Am Strand von Laboe liegt ein U-Boot als Museum. "
     "Die Fördefähre ist schon tausendmal zwischen Laboe und Kiel gefahren. "
     "Im kleinen Hafen liegen Kutter und Segelboote."),
    (25, "Holtenau", "Kanal", "Kieler Förde", 10.15, 54.37,
     "Die Schleusen von Holtenau verbinden den Nord-Ostsee-Kanal mit der Kieler Förde. "
     "Eine schmale Strasse führt am alten Leuchtturm vorbei zur Schleuse. "
     "Lotsen wechseln hier von Bord."),
    (26, "Schleimünde", "Leuchtturm", "Schlei", 10.04, 54.67,
     "Das Leuchtfeuer auf der Lotseninsel weist den Weg aus der Schlei in die Ostsee. "
     "Die kleine Insel ist nur mit dem Boot zu erreichen."),
    (27, "Kappeln", "Hafen", "Schlei", 9.94, 54.66,
     "Der letzte Heringszaun Europas steht in der Schlei bei Kappeln. "
     "Im Museumshafen liegen alte Segelschiffe neben Kuttern."),
    (28, "Haithabu", "Siedlung", "Schlei", 9.57, 54.49,
     "Am Haddebyer Noor lag die große Handelsstadt der Wikinger. "
     "Rekonstruierte Häuser zeigen, wie Händler und Handwerker lebten. "
     "Schiffe der Wikinger fuhren von hier bis nach Skandinavien."),
    (29, "Schleswig", "Stadt", "Schlei", 9.57, 54.52,
     "Die alte Stadt an der Schlei ist Sitz des Landesmuseums. "
     "Gegenüber liegt Haithabu, die Stadt der Wikinger."),
    (30, "Falshöft", "Leuchtturm", "Angeln", 9.96, 54.78,
     "Der Leuchtturm Falshöft steht an der Außenküste von Angeln. "
     "Seit das Feuer gelöscht ist, dient er als kleines Museum. "
     "Eine Möwe kreist über der Steilküste."),
    (31, "Flensburg", "Hafen", "Flensburger Förde", 9.43, 54.79,
     "Im Museumshafen liegen historische Segelschiffe vor den Kaufmannshöfen. "
     "Einst kam hier Rum aus Westindien an."),
    (32, "Marienleuchte", "Leuchtturm", "Fehmarn", 11.24, 54.50,
     "Der Leuchtturm Marienleuchte steht an der Ostküste der Insel Fehmarn. "
     "Schiffe im Fehmarnbelt richten sich nach seinem Feuer."),
    (33, "Flügge", "Leuchtturm", "Fehmarn", 11.02, 54.44,
     "Der Leuchtturm Flügge steht im Westen der Insel im Naturschutzgebiet. "
     "Vom Umgang blickt man auf Vogelschwärme und die Ostsee."),
    (34, "Staberhuk", "Leuchtturm", "Fehmarn", 11.30, 54.40,
     "Der Leuchtturm Staberhuk steht an der Südostspitze der Insel. "
     "Die alte Chronik meldet bittere Kaelte im Winter, als Eis die Ostsee bedeckte."),
    (35, "Heiligenhafen", "Hafen", "Ostholstein", 11.00, 54.37,
     "Der Fischereihafen gehört zu den größten an der Ostsee. "
     "Kutter landen Hering und Dorsch an, eine Möwe wartet auf den Abfall."),
    (36, "Dahmeshöved", "Leuchtturm", "Ostholstein", 11.09, 54.20,
     "Das Leuchtfeuer Dahmeshöved steht auf dem Steilufer über der Lübecker Bucht. "
     "Bei Sturm aus Nordost brechen die Wellen hart am Ufer."),
    (37, "Travemünde", "Hafen", "Lübecker Bucht", 10.87, 53.96,
     "Der alte Leuchtturm von Travemünde gilt als ältester Leuchtturm Deutschlands. "
     "Große Fähren fahren nach Skandinavien, früher fuhren hier Koggen der Hanse. "
     "Die Viermastbark Passat liegt als Museumsschiff am Priwall."),
    (38, "Lübeck", "Stadt", "Lübecker Bucht", 10.69, 53.87,
     "Die Königin der Hanse schickte ihre Kogge über die ganze Ostsee. "
     "Das Holstentor erinnert an den Reichtum der Kaufleute."),
    (39, "Niendorf", "Hafen", "Lübecker Bucht", 10.81, 54.00,
     "Der kleine Niendorfer Hafen liegt an der Mündung der Aalbeek. "
     "Fischer verkaufen ihren Fang direkt vom Kutter, abends spiegeln sich die Lichter im Wasser."),
    (40, "Vineta", "Untergegangen", "Usedom", 14.05, 54.05,
     "Die sagenhafte Stadt Vineta soll vor Usedom im Meer versunken sein. "
     "Fischer berichten, an stillen Tagen läuteten Glocken aus der Tiefe."),
    (41, "Kap Arkona", "Leuchtturm", "Rügen", 13.43, 54.68,
     "Am Kap Arkona stehen der alte Schinkelturm und der neue Leuchtturm nebeneinander. "
     "Im Winter pfeift eisige Kälte über die Kreideküste."),
    (42, "Warnemünde", "Hafen", "Mecklenburg", 12.08, 54.18,
     "Der Leuchtturm am Strand von Warnemünde ist das Wahrzeichen des Seebads. "
     "Kreuzfahrtschiffe und Fähren fahren an der Mole vorbei."),
]

# ---------------------------------------------------------------- LEUCHTTURM
# (id, ort_id, name, kennung, baujahr, hoehe_m, meer, text)
LEUCHTTUERME = [
    (1, 2, "Leuchtturm Westerhever", "Unterbrochen weiß 15 s", 1907, 41, "Nordsee",
     "Wohl der bekannteste Turm Nordfrieslands. Er steht auf einer Warft in der Salzwiese, "
     "daneben die beiden Häuser der Wärter."),
    (2, 8, "Leuchtturm Kampen", "Blitz weiß 10 s", 1856, 40, "Nordsee",
     "Der Turm am Roten Kliff trägt schwarz-weiße Ringe. Sein Licht reicht weit über die Nordsee."),
    (3, 9, "Leuchtturm Hörnum", "Blitzgruppe weiß 9 s", 1907, 34, "Nordsee",
     "Rot-weiß gestreift steht er über dem Hafen. Eine Zeit lang lag im Turm sogar ein Klassenzimmer."),
    (4, 6, "Leuchtturm Amrum", "Blitz weiß 7,5 s", 1875, 42, "Nordsee",
     "Hoch auf der Düne leuchtet er über Amrum, Föhr und die Halligen."),
    (5, 3, "Leuchtturm Pellworm", "Gleichtakt weiß 6 s", 1907, 38, "Nordsee",
     "Sein Licht führt die Schiffe durch das Fahrwasser zwischen Pellworm und den Halligen."),
    (6, 10, "Leuchtturm Helgoland", "Blitz weiß 5 s", 1952, 35, "Nordsee",
     "Der Turm auf dem Oberland ist eines der stärksten Leuchtfeuer der Deutschen Bucht."),
    (7, 14, "Leuchtturm Neuwerk", "Gleichtakt weiß rot grün 6 s", 1310, 39, "Nordsee",
     "Ursprünglich ein Wehrturm gegen Seeräuber, später Leuchtturm an der Elbmündung."),
    (8, 11, "Leuchtturm Büsum", "Unterbrochen weiß rot grün 6 s", 1913, 22, "Nordsee",
     "Der kleine Turm leitet die Kutter sicher in den Hafen."),
    (9, 7, "Leuchtturm List-West", "Unterbrochen weiß rot 6 s", 1858, 13, "Nordsee",
     "Ein weißer Turm mit rotem Band am Ellenbogen."),
    (10, None, "Leuchtturm Roter Sand", "Blitz weiß rot grün 3 s", 1885, 28, "Nordsee",
     "Der Turm steht mitten im Wattenmeer vor der Wesermündung auf einem Caisson. "
     "Roter Sand gilt als erstes Offshore-Bauwerk der Welt."),
    (11, 22, "Leuchtturm Friedrichsort", "Unterbrochen weiß rot grün 4 s", 1971, 32, "Ostsee",
     "Der Turm an der Fördeenge ersetzte ein älteres Feuer."),
    (12, 23, "Leuchtturm Bülk", "Blitz weiß 3 s", 1865, 26, "Ostsee",
     "Schwarz-weiß gestreift steht er an der Einfahrt zur Kieler Förde."),
    (13, 26, "Leuchtturm Schleimünde", "Unterbrochen weiß rot grün 4 s", 1871, 14, "Ostsee",
     "Ein kleiner weißer Turm auf der Lotseninsel."),
    (14, 30, "Leuchtturm Falshöft", "Kein Feuer mehr", 1910, 25, "Ostsee",
     "Seit 1990 außer Betrieb, heute ein Museum an der Steilküste."),
    (15, 32, "Leuchtturm Marienleuchte", "Gleichtakt weiß 6 s", 1915, 36, "Ostsee",
     "Er steht neben dem Fährhafen und weist den Weg durch den Fehmarnbelt."),
    (16, 33, "Leuchtturm Flügge", "Unterbrochen weiß 4 s", 1916, 37, "Ostsee",
     "Ein schlanker Turm mit Umgang im Westen von Fehmarn."),
    (17, 34, "Leuchtturm Staberhuk", "Blitz weiß 6 s", 1904, 22, "Ostsee",
     "Der gelbe Backsteinturm steht an der Südostecke der Insel."),
    (18, 36, "Leuchtturm Dahmeshöved", "Blitzgruppe weiß 8 s", 1880, 32, "Ostsee",
     "Ein roter Backsteinturm auf dem Steilufer."),
    (19, 37, "Alter Leuchtturm Travemünde", "Kein Feuer mehr", 1539, 31, "Ostsee",
     "Der älteste erhaltene Leuchtturm Deutschlands, heute ein Museum."),
    (20, 41, "Leuchtturm Kap Arkona", "Blitzgruppe weiß 17 s", 1902, 35, "Ostsee",
     "Der neue Turm steht direkt neben dem Schinkelturm von 1827."),
    (21, 42, "Leuchtturm Warnemünde", "Unterbrochen weiß 6 s", 1898, 37, "Ostsee",
     "Wahrzeichen des Seebads, von seinem Umgang sieht man die Mole und den Strand."),
]

# ---------------------------------------------------------------- LOGBUCH
# (id, schiff, jahr, kapitän, [einträge])
LOGBUECHER = [
    (1, "Seefalke", 2024, "Jens Petersen", [
        "03.05. 05:10 Auslaufen Husum, Wind Südwest 4, Sicht gut.",
        "03.05. 08:30 Fanggebiet vor Pellworm erreicht, Netze ausgebracht.",
        "03.05. 13:00 Nebel zieht auf, Sicht unter 200 Meter, Nebelhorn in Betrieb.",
        "03.05. 16:45 Nebel löst sich auf, Kurs Helgoland.",
        "04.05. 07:20 Vor Helgoland vor Anker, Fang an Bord verstaut.",
        "04.05. 11:00 Rückfahrt, Wind dreht auf Nordwest 6.",
        "04.05. 18:30 Einlaufen Husum, Krabben an die Genossenschaft geliefert.",
        "04.05. 19:00 Maschine abgestellt, Wache an Land.",
    ]),
    (2, "Möwe", 2025, "Anke Jessen", [
        "12.07. 09:00 Leinen los in Kiel, Ziel Kappeln.",
        "12.07. 11:30 Leuchtturm Bülk querab, Wind West 3.",
        "12.07. 14:00 Einfahrt in die Schlei bei Schleimünde, Lotseninsel an Steuerbord.",
        "12.07. 17:20 Festgemacht im Museumshafen Kappeln.",
        "13.07. 08:00 Gewitterwarnung im Radio, Auslaufen verschoben.",
        "13.07. 15:00 Gewitter abgezogen, Auslaufen Richtung Ostsee.",
        "13.07. 20:10 Ankern vor Schleimünde, ruhige Nacht.",
        "14.07. 12:00 Rückkehr nach Kiel.",
    ]),
    (3, "Albatros", 2025, "Hauke Carstensen", [
        "02.10. 06:00 Auslaufen Brunsbüttel, Lotse an Bord für die Elbe.",
        "02.10. 09:15 Lotse in Cuxhaven abgegeben.",
        "02.10. 12:40 Sturmwarnung für die Deutsche Bucht, Wind Nordwest 8.",
        "02.10. 15:00 Schutz gesucht in der Elbmündung.",
        "03.10. 07:30 Sturm abgeflaut, Weiterfahrt nach Helgoland.",
        "03.10. 12:00 Festgemacht im Südhafen Helgoland.",
        "04.10. 10:00 Proviant übernommen, Seenotrettungskreuzer liegt im Hafen.",
        "04.10. 14:00 Auslaufen nach Büsum.",
    ]),
    (4, "Kogge Wissemara", 2026, "Ole Hansen", [
        "21.06. 10:00 Die nachgebaute Kogge verlässt Wismar unter Segeln.",
        "21.06. 14:30 Leuchtturm Warnemünde in Sicht.",
        "22.06. 09:00 Flaute, die Mannschaft rudert ein Stück.",
        "22.06. 16:00 Wind frischt auf, Kurs auf Fehmarn.",
        "23.06. 08:00 Fehmarnbelt gequert, Leuchtturm Staberhuk an Backbord.",
        "23.06. 18:00 Einlaufen Travemünde unter dem Jubel der Zuschauer.",
    ]),
]

# ---------------------------------------------------------------- SAGE
# (id, titel, sprache, ort_id, text)
SAGEN = [
    (1, "Der Untergang von Rungholt", "GERMAN", 15,
     "Rungholt war eine reiche Stadt in Nordfriesland. Ihre Bewohner wurden übermütig und verspotteten "
     "sogar den Pastor. In der Nacht zur Grote Mandränke im Januar 1362 brach die Sturmflut über die "
     "Deiche, und die Stadt versank im Meer. Noch heute erzählen die Halligleute, man höre bei ruhiger "
     "See die Glocken von Rungholt läuten."),
    (2, "Der Klabautermann", "GERMAN", 24,
     "Auf vielen Schiffen soll ein kleiner Kobold wohnen, der Klabautermann. Solange er an Bord bleibt, "
     "ist das Schiff sicher; er klopft, wenn ein Leck droht, und hilft den Matrosen bei Sturm. "
     "Verlässt er das Schiff, steht ein Unglück bevor. Ein alter Fischer aus Laboe schwor, ihn im Nebel "
     "auf der Rah gesehen zu haben."),
    (3, "Störtebeker und der goldene Mast", "GERMAN", 10,
     "Klaus Störtebeker war der berühmteste Seeräuber der Nordsee. Vor Helgoland wurde sein Schiff gestellt, "
     "und in Hamburg wurde er hingerichtet. Die Sage erzählt, der Mast seines Schiffes sei innen aus purem "
     "Gold gewesen. Manche schreiben seinen Namen auch Störtebecker."),
    (4, "Vineta", "GERMAN", 40,
     "Vineta war die reichste Stadt an der Ostsee. Ihre Tore waren aus Bronze, die Glocken aus Silber. "
     "Weil die Bewohner hochmütig wurden, versank die Stadt in einer Sturmflut. Alle hundert Jahre soll "
     "Vineta für eine Stunde aus dem Meer auftauchen."),
    (5, "Ekke Nekkepenn", "GERMAN", 9,
     "Ekke Nekkepenn ist der Meermann der Sylter Sagen. Er braut Sturm, wenn er schlechte Laune hat, und "
     "lockt Schiffe auf die Sandbänke vor Hörnum. Seine Frau Rahn wohnt am Grund der Nordsee."),
    (6, "Die Wikinger von Haithabu", "GERMAN", 28,
     "In Haithabu trafen sich Händler aus dem Norden und dem Süden. Die Wikinger brachten Pelze und "
     "Walrosszahn, aus dem Frankenreich kamen Glas und Wein. Als die Stadt brannte, zogen die Bewohner nach "
     "Schleswig. Man sagt, im Noor liege noch ein Schiff voller Silber."),
    (7, "Der Schimmelreiter", "GERMAN", 1,
     "In Sturmnächten soll an der nordfriesischen Küste ein Reiter auf einem Schimmel über den Deich "
     "jagen. Wer ihn sieht, weiß, dass der Deich in Gefahr ist. Die Geschichte erzählt vom Deichgrafen "
     "Hauke Haien, der mit Pferd und Familie in der Sturmflut unterging."),
    (8, "Der Leuchtturmwärter von Westerhever", "GERMAN", 2,
     "Ein Leuchtturmwärter in Westerhever soll in einer Sturmnacht die Lampe nicht verlassen haben, "
     "obwohl das Wasser schon bis an die Warft stand. Ein Kutter, der im Sturm trieb, fand im letzten "
     "Augenblick den Weg in die Hever. Seitdem stellen die Fischer am Jahrestag ein Licht ins Fenster."),
    (9, "The Drowned Town of Rungholt", "ENGLISH", 15,
     "Rungholt was a wealthy trading town on the North Frisian coast. According to legend its people grew "
     "proud and mocked their priest. In January 1362 a great storm flood broke the dikes and the sea "
     "swallowed the town. Fishermen say that on calm days the church bells of Rungholt can still be heard."),
    (10, "The Flying Dutchman", "ENGLISH", None,
     "Sailors tell of a ghost ship that can never make port and must sail the oceans forever. "
     "Her captain swore he would round the cape even if it took until doomsday. Whoever sights the "
     "phantom ship in a storm is said to be doomed."),
    (11, "The Lighthouse Keeper's Lantern", "ENGLISH", 2,
     "On stormy nights the keeper of the lighthouse climbed the stairs every hour to trim the wick. "
     "One winter the lantern failed, and he held a lamp in the window until dawn so that the fishing boats "
     "could find the channel."),
    (12, "Sailing to Heligoland", "ENGLISH", 10,
     "We were sailing from Cuxhaven to Heligoland when the wind freshened. The skipper had sailed these "
     "waters for thirty years and kept the boat steady. When we sighted the red cliffs, the whole crew cheered."),
]

# ---------------------------------------------------------------- HANDBUCH (HTML + XML)
# (id, hafen, titel_h1, [(kapitel_h2, absatz, hinweis_strong)], xml_dict)
HANDBUECHER = [
    (1, "Husum", "Hafenhandbuch Husum",
     [("Ansteuerung", "Die Ansteuerung erfolgt über die Hever und den Heverstrom.",
       "Bei Nebel ist ein Lotse dringend zu empfehlen."),
      ("Liegeplätze", "Gastlieger machen im Binnenhafen an der Schleuse fest.", "Der Hafen fällt bei Niedrigwasser trocken."),
      ("Versorgung", "Diesel gibt es an der Tankstelle am Außenhafen.", "")],
     {"lage": "Tidehafen an der Husumer Au, geschützt durch ein Sperrwerk.",
      "ansteuerung": "Über die Hever, Fahrwasser betonnt.",
      "gefahren": "Starke Strömung im Heverstrom, bei Sturm aus West hohe See.",
      "liegeplaetze": [("gast", "Binnenhafen am Steg"), ("fischer", "Außenhafen")],
      "tankstelle": "Diesel am Außenhafen"}),
    (2, "Büsum", "Hafenhandbuch Büsum",
     [("Ansteuerung", "Die Ansteuerung führt durch die Süderpiep.", "Bei Sturm aus West ist die Einfahrt gefährlich."),
      ("Liegeplätze", "Für Sportboote gibt es einen eigenen Yachthafen.", ""),
      ("Versorgung", "Wasser und Strom am Steg.", "")],
     {"lage": "Fischereihafen mit Sperrwerk an der Dithmarscher Küste.",
      "ansteuerung": "Süderpiep, betonnt und befeuert.",
      "gefahren": "Grundseen in der Süderpiep bei Sturm.",
      "liegeplaetze": [("gast", "Yachthafen am Steg"), ("fischer", "Fischereihafen")],
      "tankstelle": "Diesel im Fischereihafen"}),
    (3, "Kappeln", "Hafenhandbuch Kappeln",
     [("Ansteuerung", "Von Schleimünde führt das Fahrwasser die Schlei hinauf.", "Die Klappbrücke öffnet zur vollen Stunde."),
      ("Liegeplätze", "Gastlieger finden Platz im Museumshafen.", ""),
      ("Versorgung", "Einkauf direkt an der Hafenpromenade.", "")],
     {"lage": "Hafen an der Schlei mit Klappbrücke.",
      "ansteuerung": "Schlei ab Schleimünde, betonnt.",
      "gefahren": "Schmales Fahrwasser, Untiefen außerhalb der Tonnen.",
      "liegeplaetze": [("gast", "Museumshafen am Steg")]}),
    (4, "Laboe", "Hafenhandbuch Laboe",
     [("Ansteuerung", "Die Ansteuerung von Norden ist frei.", "Achtung auf die Fördefähre beim Einlaufen."),
      ("Liegeplätze", "Gastplätze im Sportboothafen.", "")],
     {"lage": "Kleiner Hafen am Ostufer der Kieler Förde.",
      "ansteuerung": "Frei von Norden.",
      "gefahren": "Dichter Fährverkehr und Berufsschifffahrt in der Förde.",
      "liegeplaetze": [("gast", "Sportboothafen")],
      "tankstelle": "Tankstelle an der Mole"}),
    (5, "Heiligenhafen", "Hafenhandbuch Heiligenhafen",
     [("Ansteuerung", "Die Einfahrt liegt hinter dem Graswarder.", "Bei Sturm aus Ost steht Schwell im Hafen."),
      ("Liegeplätze", "Großer Yachthafen mit vielen Gastplätzen.", ""),
      ("Versorgung", "Werft und Segelmacher vor Ort.", "")],
     {"lage": "Großer Fischerei- und Yachthafen an der Ostsee.",
      "ansteuerung": "Hinter dem Graswarder, betonnt.",
      "gefahren": "Schwell bei Sturm aus Ost.",
      "liegeplaetze": [("gast", "Yachthafen am Steg"), ("fischer", "Kommunalhafen")],
      "tankstelle": "Diesel und Benzin am Kommunalhafen"}),
    (6, "Travemünde", "Hafenhandbuch Travemünde",
     [("Ansteuerung", "Die Trave ist bis Lübeck befahrbar.", "Großschifffahrt hat Vorrang, ein Lotse begleitet die Fähren."),
      ("Liegeplätze", "Gastlieger am Passathafen.", "")],
     {"lage": "Seehafen an der Travemündung.",
      "ansteuerung": "Trave, betonnt und befeuert.",
      "gefahren": "Großschifffahrt und Fähren im Fahrwasser.",
      "liegeplaetze": [("gast", "Passathafen am Steg")],
      "tankstelle": "Diesel am Passathafen"}),
    (7, "Niendorf", "Hafenhandbuch Niendorf",
     [("Ansteuerung", "Die Einfahrt ist schmal und versandet leicht.", "Bei Sturm aus Ost nicht anlaufen."),
      ("Liegeplätze", "Wenige Gastplätze an der Fischerpier.", "")],
     {"lage": "Kleiner Fischereihafen an der Lübecker Bucht.",
      "ansteuerung": "Schmal, Wassertiefe beachten.",
      "gefahren": "Versandung der Einfahrt, Sturm aus Ost.",
      "liegeplaetze": [("fischer", "Fischerpier")]}),
    (8, "List", "Hafenhandbuch List",
     [("Ansteuerung", "Durch das Lister Tief mit starker Strömung.", "Ein Lotse ist für Fremde ratsam."),
      ("Liegeplätze", "Einige Gastplätze am Steg der Austernfischer.", "")],
     {"lage": "Nördlichster Hafen Deutschlands auf Sylt.",
      "ansteuerung": "Lister Tief, betonnt.",
      "gefahren": "Starke Strömung im Lister Tief, Sturm aus West.",
      "liegeplaetze": [("gast", "Steg am Hafenbecken")]}),
]

# ---------------------------------------------------------------- SEEWETTER (CTXCAT)
# (id, ausgabe 'YYYY-MM-DD HH24:MI', gebiet, windstärke, text)
SEEWETTER = [
    (1, "2026-11-20 06:00", "Deutsche Bucht", 6, "Südwest 5 bis 6, Schauerböen. See 2 Meter."),
    (2, "2026-11-20 12:00", "Deutsche Bucht", 8, "West 7 bis 8, Sturmböen, später Sturm aus Nordwest. See 4 Meter."),
    (3, "2026-11-20 18:00", "Deutsche Bucht", 9, "Nordwest 8 bis 9, Sturm, Böen 10. See 5 Meter."),
    (4, "2026-11-21 06:00", "Deutsche Bucht", 7, "Nordwest 6 bis 7, abnehmend. Regen."),
    (5, "2026-11-21 12:00", "Elbe", 5, "West 4 bis 5, diesig, Nebel in der Elbmündung möglich."),
    (6, "2026-11-21 18:00", "Elbe", 3, "Variabel 3, Nebel, Sicht unter 1000 Meter."),
    (7, "2026-11-22 06:00", "Elbe", 4, "Südost 3 bis 4, Nebel löst sich auf."),
    (8, "2026-11-22 12:00", "Westliche Ostsee", 6, "Ost 5 bis 6, Regen, später Schnee."),
    (9, "2026-11-22 18:00", "Westliche Ostsee", 7, "Ost 6 bis 7, Schneeschauer, Vereisung möglich."),
    (10, "2026-11-23 06:00", "Westliche Ostsee", 5, "Nordost 4 bis 5, Schnee. See 1 Meter."),
    (11, "2026-11-23 12:00", "Kieler Bucht", 4, "Nord 3 bis 4, Sicht gut."),
    (12, "2026-11-23 18:00", "Kieler Bucht", 6, "Nordost 5 bis 6, Regenschauer."),
    (13, "2026-11-24 06:00", "Kieler Bucht", 8, "Nordost 7 bis 8, Sturmböen, Hochwasser an der Förde."),
    (14, "2026-11-24 12:00", "Belte und Sund", 7, "Ost 6 bis 7, Böen 8. See 2 Meter."),
    (15, "2026-11-24 18:00", "Belte und Sund", 5, "Ost 4 bis 5, Schnee."),
    (16, "2026-11-25 06:00", "Südwestliche Ostsee", 6, "Südost 5 bis 6, Nebelfelder."),
    (17, "2026-11-25 12:00", "Südwestliche Ostsee", 4, "Süd 3 bis 4, Sicht mäßig."),
    (18, "2026-11-25 18:00", "Südwestliche Ostsee", 10, "West 9 bis 10, schwerer Sturm, Orkanböen. See 4 Meter."),
    (19, "2026-11-26 06:00", "Deutsche Bucht", 11, "Nordwest 10 bis 11, orkanartiger Sturm. See 7 Meter."),
    (20, "2026-11-26 12:00", "Deutsche Bucht", 12, "Nordwest Orkan 12, schwere See. See 9 Meter."),
    (21, "2026-11-26 18:00", "Elbe", 9, "Nordwest 8 bis 9, Sturm, Sturmflut an der Elbe erwartet."),
    (22, "2026-11-27 06:00", "Elbe", 6, "Nordwest 5 bis 6, abnehmend."),
    (23, "2026-12-01 06:00", "Kieler Bucht", 3, "Südwest 2 bis 3, Nebel am Morgen."),
    (24, "2026-12-01 12:00", "Westliche Ostsee", 5, "West 4 bis 5, Gewitter möglich."),
    (25, "2026-12-01 18:00", "Belte und Sund", 6, "West 5 bis 6, Gewitterböen."),
    (26, "2026-12-02 06:00", "Deutsche Bucht", 4, "Süd 3 bis 4, Nebel in der Nacht."),
    (27, "2026-12-02 12:00", "Südwestliche Ostsee", 7, "Nordost 6 bis 7, Eisgang in den Häfen."),
    (28, "2026-12-02 18:00", "Kieler Bucht", 5, "Nord 4 bis 5, Schneeregen."),
    (29, "2026-12-03 06:00", "Elbe", 2, "Schwachwindig, dichter Nebel, Sicht unter 200 Meter."),
    (30, "2026-12-03 12:00", "Deutsche Bucht", 6, "Südwest 5 bis 6, Regen."),
]

# ---------------------------------------------------------------- WARNREGEL (CTXRULE)
# (id, name, regel)
WARNREGELN = [
    (1, "Sturmwarnung", "Sturm OR Orkan"),
    (2, "Nebelwarnung", "Nebel"),
    (3, "Gewitterwarnung", "Gewitter"),
    (4, "Eiswarnung", "Vereisung OR Eisgang"),
    (5, "Schneewarnung", "Schnee"),
    (6, "Sturmflutwarnung", "Sturmflut"),
    (7, "Nebel auf der Elbe", "Nebel AND Elbmündung"),
    (8, "Hohe See", "NEAR((See, Meter), 2)"),
    (9, "Wind ohne Sturm", "West NOT Sturm"),
    (10, "Böen", "Böen OR Sturmböen OR Orkanböen"),
]

# ---------------------------------------------------------------- SCHIFF (JSON)
SCHIFFE = [
    (1, "Seefalke", {"name": "Seefalke", "typ": "Kutter", "heimathafen": "Husum", "baujahr": 1978,
                     "besatzung": {"kapitaen": "Jens Petersen", "anzahl": 3}, "notiz": "Krabbenfang vor Pellworm"}),
    (2, "Möwe", {"name": "Möwe", "typ": "Segelschiff", "heimathafen": "Kiel", "baujahr": 1912,
                 "besatzung": {"kapitaen": "Anke Jessen", "anzahl": 6}, "notiz": "Traditionsschiff, segelt im Sommer auf der Ostsee"}),
    (3, "Albatros", {"name": "Albatros", "typ": "Frachter", "heimathafen": "Brunsbüttel", "baujahr": 2004,
                     "besatzung": {"kapitaen": "Hauke Carstensen", "anzahl": 12}, "notiz": "Küstenmotorschiff für Helgoland"}),
    (4, "Wissemara", {"name": "Wissemara", "typ": "Kogge", "heimathafen": "Wismar", "baujahr": 2000,
                      "besatzung": {"kapitaen": "Ole Hansen", "anzahl": 20}, "notiz": "Nachbau einer Hansekogge"}),
    (5, "Hallig Hooge", {"name": "Hallig Hooge", "typ": "Fähre", "heimathafen": "Schlüttsiel", "baujahr": 1999,
                         "besatzung": {"kapitaen": "Frauke Paulsen", "anzahl": 4}, "notiz": "Halligfähre"}),
    (6, "Uthlande", {"name": "Uthlande", "typ": "Fähre", "heimathafen": "Wyk", "baujahr": 2010,
                     "besatzung": {"kapitaen": "Peter Nissen", "anzahl": 9}, "notiz": "Fähre nach Föhr und Amrum"}),
    (7, "Seeadler", {"name": "Seeadler", "typ": "Kutter", "heimathafen": "Büsum", "baujahr": 1985,
                     "besatzung": {"kapitaen": "Jens Hansen", "anzahl": 2}, "notiz": "Krabbenkutter"}),
    (8, "Nordlicht", {"name": "Nordlicht", "typ": "Kutter", "heimathafen": "Husum", "baujahr": 1992,
                      "besatzung": {"kapitaen": "Gerd Thomsen", "anzahl": 3}, "notiz": "Fang im Wattenmeer"}),
    (9, "Passat", {"name": "Passat", "typ": "Segelschiff", "heimathafen": "Travemünde", "baujahr": 1911,
                   "besatzung": {"kapitaen": "keiner", "anzahl": 0}, "notiz": "Viermastbark, Museumsschiff am Priwall"}),
    (10, "Greif", {"name": "Greif", "typ": "Segelschiff", "heimathafen": "Greifswald", "baujahr": 1951,
                   "besatzung": {"kapitaen": "Lars Möller", "anzahl": 14}, "notiz": "Ausbildungsschiff"}),
    (11, "Hermann Marwede", {"name": "Hermann Marwede", "typ": "Seenotrettungskreuzer", "heimathafen": "Helgoland",
                             "baujahr": 2003, "besatzung": {"kapitaen": "Uwe Rasmussen", "anzahl": 9},
                             "notiz": "Seenotretter in der Deutschen Bucht"}),
    (12, "Elbe 1", {"name": "Elbe 1", "typ": "Feuerschiff", "heimathafen": "Cuxhaven", "baujahr": 1948,
                    "besatzung": {"kapitaen": "keiner", "anzahl": 0}, "notiz": "Feuerschiff Bürgermeister O'Swald"}),
    (13, "Ostwind", {"name": "Ostwind", "typ": "Kutter", "heimathafen": "Heiligenhafen", "baujahr": 1988,
                     "besatzung": {"kapitaen": "Kai Lorenzen", "anzahl": 2}, "notiz": "Dorschfang in der Ostsee"}),
    (14, "Lotsenschoner", {"name": "Lotsenschoner", "typ": "Segelschiff", "heimathafen": "Cuxhaven", "baujahr": 1906,
                           "besatzung": {"kapitaen": "Birte Jensen", "anzahl": 8}, "notiz": "Ehemaliger Lotsenschoner"}),
    (15, "Wattenmeer", {"name": "Wattenmeer", "typ": "Ausflugsschiff", "heimathafen": "Husum", "baujahr": 2015,
                        "besatzung": {"kapitaen": "Inken Hansen", "anzahl": 5}, "notiz": "Fahrten zu den Seehundbänken"}),
]

# ---------------------------------------------------------------- NOTIZ (SEARCH INDEX)
NOTIZEN = [
    (1, "Grüne Tonne an Backbord lassen, rote an Steuerbord – beim Einlaufen."),
    (2, "Die Tonne vor Schleimünde ist verlegt worden, neue Position beachten."),
    (3, "Hafengeld in Kappeln wird am Automaten bezahlt."),
    (4, "Wetterbericht immer vor dem Auslaufen hören."),
    (5, "Rettungswesten für alle Gäste an Bord prüfen."),
    (6, "Bake bei Westerhever bei Nacht schlecht zu sehen."),
    (7, "Seehunde auf der Sandbank nicht stören, Abstand halten."),
    (8, "Anker hält schlecht auf Schlick, lieber an die Boje."),
    (9, "Leuchtfeuer Bülk ist von weitem gut zu erkennen."),
    (10, "Gelbe Tonne kennzeichnet ein Sperrgebiet."),
]

# ---------------------------------------------------------------- FUNKSPRUCH (LOCAL)
# (id, gesendet 'YYYY-MM-DD HH24:MI', rufzeichen, text, nachzügler)
FUNKSPRUECHE = [
    (1, "2024-03-02 07:10", "DAKS", "Seefalke läuft aus Husum aus, Kurs Pellworm.", False),
    (2, "2024-03-02 13:20", "DAKS", "Nebel vor Pellworm, wir fahren langsam.", False),
    (3, "2024-04-11 09:00", "DBNM", "Möwe verlässt Kiel, Ziel Schlei.", False),
    (4, "2024-05-18 16:40", "DCAL", "Albatros fordert Lotse für die Elbe an.", False),
    (5, "2024-06-21 10:15", "DAKS", "Sicherheitsmeldung: treibender Container nördlich Helgoland.", False),
    (6, "2024-07-30 22:05", "DBNM", "Gewitter über der Kieler Bucht, wir bleiben im Hafen.", False),
    (7, "2024-09-14 05:30", "DCAL", "Albatros passiert Brunsbüttel, Lotse an Bord.", False),
    (8, "2024-10-27 19:45", "DAKS", "Sturm aus Nordwest, Seefalke sucht Schutz in Husum.", False),
    (9, "2024-11-30 08:00", "DFWS", "Wissemara im Winterlager, keine Fahrten.", False),
    (10, "2024-12-12 12:00", "DCAL", "Eisgang auf der Elbe, Fahrt verzögert.", False),
    (11, "2024-12-20 15:30", "DBNM", "Möwe meldet Schneetreiben in der Förde.", False),
    (12, "2024-12-24 18:00", "DAKS", "Frohe Weihnachten an alle Kutter im Revier.", False),
    (13, "2025-02-03 07:20", "DCAL", "Nebel in der Elbmündung, Lotse wartet in Cuxhaven.", False),
    (14, "2025-03-15 11:10", "DAKS", "Seefalke wieder im Einsatz, Kurs Hooge.", False),
    (15, "2025-04-22 14:00", "DBNM", "Möwe segelt nach Kappeln, Wind West 4.", False),
    (16, "2025-05-09 09:40", "DFWS", "Wissemara läuft aus Wismar aus.", False),
    (17, "2025-06-01 06:00", "DCAL", "Albatros mit Fracht für Helgoland unterwegs.", False),
    (18, "2025-07-12 13:00", "DBNM", "Gewitterwarnung empfangen, Auslaufen verschoben.", False),
    (19, "2025-08-19 17:25", "DAKS", "Mann über Bord geübt, alle wohlauf.", False),
    (20, "2025-09-30 20:00", "DCAL", "Sturmwarnung Deutsche Bucht, Albatros bleibt in Büsum.", False),
    (21, "2025-10-02 12:40", "DCAL", "Sturm Nordwest 8, Schutz in der Elbmündung.", False),
    (22, "2025-10-03 07:30", "DCAL", "Lotse an Bord, Weiterfahrt nach Helgoland.", False),
    (23, "2025-11-11 10:00", "DFWS", "Wissemara geht ins Winterlager.", False),
    (24, "2025-12-31 23:50", "DAKS", "Prosit Neujahr vom Seefalken.", False),
    (25, "2026-01-08 08:30", "DCAL", "Eisgang im Nord-Ostsee-Kanal, Lotse empfiehlt Warten.", False),
    (26, "2026-02-14 12:15", "DBNM", "Möwe noch im Winterlager in Kiel.", False),
    (27, "2026-03-20 06:45", "DAKS", "Seefalke läuft aus, Nebel über dem Watt.", False),
    (28, "2026-04-04 15:00", "DFWS", "Wissemara klar zum Auslaufen.", False),
    (29, "2026-05-01 10:30", "DCAL", "Albatros übernimmt Lotse vor Brunsbüttel.", False),
    (30, "2026-06-21 10:00", "DFWS", "Wissemara verlässt Wismar unter Segeln.", False),
    (31, "2026-06-23 08:00", "DFWS", "Fehmarnbelt gequert, Kurs Travemünde.", False),
    (32, "2026-07-15 21:30", "DBNM", "Gewitter über Kappeln, Möwe im Hafen.", False),
    (33, "2026-08-08 05:55", "DAKS", "Seefalke vor Hooge, Fang gut.", False),
    (34, "2026-09-09 16:20", "DCAL", "Sturm aus West, Albatros ankert vor Cuxhaven.", False),
    (35, "2026-10-10 09:05", "DBNM", "Möwe segelt die Schlei hinauf.", False),
    (36, "2026-11-26 12:00", "DCAL", "Orkan in der Deutschen Bucht, alle Fahrten gestoppt.", False),
    # Nachzügler: erst nach dem Anlegen des Index eingefügt, warten auf SYNC
    (101, "2026-12-01 07:00", "DCAL", "Lotse an Bord, Albatros läuft nach Brunsbüttel.", True),
    (102, "2026-12-02 11:30", "DAKS", "Seefalke im Nebel vor Husum.", True),
    (103, "2026-12-03 14:45", "DBNM", "Möwe meldet Sturm über der Kieler Bucht.", True),
    (104, "2026-12-04 08:10", "DFWS", "Wissemara im Winterlager, Lotse nicht nötig.", True),
    (105, "2026-12-05 19:00", "DCAL", "Albatros fordert Lotse für den Nord-Ostsee-Kanal an.", True),
    (106, "2026-12-06 06:30", "DAKS", "Nebel im Watt, Seefalke wartet auf Sicht.", True),
]
