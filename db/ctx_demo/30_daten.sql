-- ============================================================================
-- CTX_DEMO – Daten des Küstenarchivs
-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 20_praeferenzen)
-- ============================================================================

-- Orte und Koordinaten echt (gerundet); Baujahre, Höhen, Kennungen, Logbücher, Wetter, Funk
-- und Hafenhandbücher vereinfacht oder erfunden – Testdaten, keine Quelle.

PROMPT 30 Daten: Küstenarchiv einfügen

-- ORT
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (1, q'[Husum]', q'[Hafen]', q'[Nordfriesland]', q'[Die graue Stadt am Meer hat einen Tidehafen, in dem Krabbenkutter festmachen. Ein hoher Deich schützt die Altstadt vor der Sturmflut. Von der Hafenspitze sieht man bei klarem Wetter bis zur Hallig Südfall.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.05, 54.48, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (2, q'[Westerhever]', q'[Leuchtturm]', q'[Eiderstedt]', q'[Der Leuchtturm steht auf einer Warft mitten in der Salzwiese, flankiert von zwei Wärterhäusern. Früher lebte hier ein Leuchtturmwärter mit seiner Familie. Bei Niedrigwasser fällt das Watt trocken, Priele durchziehen den Sand.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.64, 54.37, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (3, q'[Pellworm]', q'[Insel]', q'[Nordfriesland]', q'[Die Insel liegt tiefer als der Meeresspiegel und ist ganz von einem Deich umgeben. Nach der Sturmflut von 1634 blieb nur ein Rest der alten Insel Strand übrig. Der Leuchtturm im Süden ist weithin zu sehen, Seehunde liegen auf den Sänden.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.65, 54.52, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (4, q'[Hallig Hooge]', q'[Hallig]', q'[Nordfriesland]', q'[Die Häuser stehen auf Warften, denn bei Landunter überspült die Flut die ganze Hallig. Der Königspesel erinnert an den Besuch eines dänischen Königs nach einer Sturmflut. Ausflugsschiffe fahren im Sommer täglich von Schlüttsiel herüber.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.55, 54.57, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (5, q'[Hallig Langeneß]', q'[Hallig]', q'[Nordfriesland]', q'[Langeneß ist die größte Hallig, ihre Warften reihen sich wie Perlen aneinander. Eine Lorenbahn verbindet die Hallig über den Damm mit dem Festland. Bei Sturm und Flut bleiben die Bewohner auf ihren Warften, bis das Wasser abläuft.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.6, 54.63, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (6, q'[Amrum]', q'[Insel]', q'[Nordfriesland]', q'[Amrum besitzt einen der breitesten Strände der Nordsee, den Kniepsand. Der rot-weiße Leuchtturm steht auf einer Düne bei Nebel. Die Fähre legt in Wittdün an, Möwen begleiten das Schiff.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.35, 54.65, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (7, q'[List auf Sylt]', q'[Hafen]', q'[Sylt]', q'[Im nördlichsten Hafen Deutschlands landen Austern und Krabben an. Die Fähre fährt von List hinüber nach Havneby auf Rømø. Am Ellenbogen stehen zwei kleine Leuchttürme, List-West und List-Ost.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.43, 55.02, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (8, q'[Kampen]', q'[Leuchtturm]', q'[Sylt]', q'[Das Rote Kliff fällt hier steil zum Strand ab. Der schwarz-weiße Leuchtturm zählt zu den ältesten der Insel; ein Leuchtturmwärter bediente einst die Lampe. Westwind treibt den Sand über die Dünen.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.34, 54.95, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (9, q'[Hörnum]', q'[Leuchtturm]', q'[Sylt]', q'[An der Südspitze der Insel ragt der Leuchtturm über den Hafen. Ausflugsschiffe fahren von hier zu den Seehundbänken. Die Odde, der Dünenhaken, verliert bei jeder Sturmflut Sand.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.29, 54.76, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (10, q'[Helgoland]', q'[Insel]', q'[Deutsche Bucht]', q'[Die rote Felseninsel liegt weit draußen in der Deutschen Bucht. Hier soll Klaus Störtebeker 1401 gefangen worden sein. Auf der Düne liegen Kegelrobben und Seehunde, die Fähre bringt Gäste aus Cuxhaven.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(7.89, 54.18, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (11, q'[Büsum]', q'[Hafen]', q'[Dithmarschen]', q'[Der Fischereihafen ist Heimat einer großen Flotte von Krabbenkuttern. Ein kleiner rot-weißer Leuchtturm markiert die Hafeneinfahrt. Bei Sturmflut wird das Sperrwerk geschlossen, der Deich hält das Wasser zurück.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.86, 54.13, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (12, q'[Brunsbüttel]', q'[Kanal]', q'[Dithmarschen]', q'[Hier beginnt der Nord-Ostsee-Kanal mit seinen großen Schleusen. Frachter warten auf der Elbe, bis ein Lotse an Bord kommt. Die Straße am Deich führt bis zur Aussichtsplattform an den Schleusen.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.14, 53.89, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (13, q'[Cuxhaven]', q'[Hafen]', q'[Elbmündung]', q'[An der Alten Liebe schauen Besucher den Schiffen auf der Elbe nach. Im alten Fischereihafen liegt ein restaurierter Ewer neben modernen Kuttern. Bei Niedrigwasser führt der Weg durch das Watt bis zur Insel Neuwerk.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.7, 53.87, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (14, q'[Neuwerk]', q'[Insel]', q'[Elbmündung]', q'[Der wuchtige Turm auf der Insel ist das älteste Bauwerk Hamburgs und diente lange als Leuchtturm. Ein Leuchtturmwärter hütete das Feuer, das die Schiffe vor dem Watt warnte. Wattwagen bringen Gäste bei Ebbe durch den Priel.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.5, 53.92, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (15, q'[Rungholt]', q'[Untergegangen]', q'[Nordfriesland]', q'[Die reiche Stadt Rungholt versank 1362 in der Sturmflut, die man die Grote Mandränke nennt. Bei Niedrigwasser tauchen im Watt manchmal Reste von Warften und Brunnen auf.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.68, 54.47, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (16, q'[Hallig Südfall]', q'[Hallig]', q'[Nordfriesland]', q'[Auf der kleinen Hallig gibt es nur ein einziges Haus auf einer Warft. In ihrer Nähe vermutet man die Reste von Rungholt im Watt.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.68, 54.46, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (17, q'[Nordstrand]', q'[Halbinsel]', q'[Nordfriesland]', q'[Nordstrand war einst eine Insel, heute verbindet ein Damm sie mit dem Festland. Der Deich wurde nach jeder großen Sturmflut erhöht. Vom Hafen Strucklahnungshörn fahren Schiffe nach Pellworm.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.85, 54.49, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (18, q'[Tönning]', q'[Hafen]', q'[Eiderstedt]', q'[Der historische Hafen an der Eider war einst ein wichtiger Umschlagplatz. Heute liegen hier Kutter und ein altes Segelschiff. Das Eidersperrwerk schützt das Land vor Sturmflut und Hochwasser.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.94, 54.32, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (19, q'[St. Peter-Ording]', q'[Strand]', q'[Eiderstedt]', q'[Pfahlbauten stehen auf hohen Stelzen im Sand, damit die Flut unter ihnen hindurchläuft. Der Strand ist so breit, dass Strandsegler über ihn fahren. Im Watt vor dem Strand suchen Austernfischer nach Nahrung.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.63, 54.3, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (20, q'[Tümlauer Bucht]', q'[Bucht]', q'[Eiderstedt]', q'[Die stille Bucht liegt zwischen Westerhever und St. Peter. Ein Seehund ruht auf der Sandbank, Möwen und Seeschwalben brüten in der Salzwiese.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(8.7, 54.35, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (21, q'[Kiel]', q'[Hafen]', q'[Kieler Förde]', q'[Die Landeshauptstadt liegt an der Förde; Fähren fahren von hier nach Norwegen und Schweden. Zur Kieler Woche füllt sich der Hafen mit Segelschiffen aus aller Welt. Bei Holtenau mündet der Nord-Ostsee-Kanal in die Ostsee.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.14, 54.32, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (22, q'[Friedrichsort]', q'[Leuchtturm]', q'[Kieler Förde]', q'[Das Leuchtfeuer auf der Spitze von Friedrichsort markiert die enge Stelle der Förde. Hier passieren alle Schiffe, die in den Kieler Hafen wollen.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.19, 54.39, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (23, q'[Bülk]', q'[Leuchtturm]', q'[Kieler Förde]', q'[Der Leuchtturm Bülk steht an der Einfahrt zur Kieler Förde. Bei gutem Wetter kann man über eine Wendeltreppe hinaufsteigen und weit über die Ostsee schauen.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.2, 54.45, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (24, q'[Laboe]', q'[Hafen]', q'[Kieler Förde]', q'[Am Strand von Laboe liegt ein U-Boot als Museum. Die Fördefähre ist schon tausendmal zwischen Laboe und Kiel gefahren. Im kleinen Hafen liegen Kutter und Segelboote.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.22, 54.4, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (25, q'[Holtenau]', q'[Kanal]', q'[Kieler Förde]', q'[Die Schleusen von Holtenau verbinden den Nord-Ostsee-Kanal mit der Kieler Förde. Eine schmale Strasse führt am alten Leuchtturm vorbei zur Schleuse. Lotsen wechseln hier von Bord.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.15, 54.37, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (26, q'[Schleimünde]', q'[Leuchtturm]', q'[Schlei]', q'[Das Leuchtfeuer auf der Lotseninsel weist den Weg aus der Schlei in die Ostsee. Die kleine Insel ist nur mit dem Boot zu erreichen.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.04, 54.67, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (27, q'[Kappeln]', q'[Hafen]', q'[Schlei]', q'[Der letzte Heringszaun Europas steht in der Schlei bei Kappeln. Im Museumshafen liegen alte Segelschiffe neben Kuttern.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.94, 54.66, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (28, q'[Haithabu]', q'[Siedlung]', q'[Schlei]', q'[Am Haddebyer Noor lag die große Handelsstadt der Wikinger. Rekonstruierte Häuser zeigen, wie Händler und Handwerker lebten. Schiffe der Wikinger fuhren von hier bis nach Skandinavien.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.57, 54.49, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (29, q'[Schleswig]', q'[Stadt]', q'[Schlei]', q'[Die alte Stadt an der Schlei ist Sitz des Landesmuseums. Gegenüber liegt Haithabu, die Stadt der Wikinger.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.57, 54.52, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (30, q'[Falshöft]', q'[Leuchtturm]', q'[Angeln]', q'[Der Leuchtturm Falshöft steht an der Außenküste von Angeln. Seit das Feuer gelöscht ist, dient er als kleines Museum. Eine Möwe kreist über der Steilküste.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.96, 54.78, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (31, q'[Flensburg]', q'[Hafen]', q'[Flensburger Förde]', q'[Im Museumshafen liegen historische Segelschiffe vor den Kaufmannshöfen. Einst kam hier Rum aus Westindien an.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.43, 54.79, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (32, q'[Marienleuchte]', q'[Leuchtturm]', q'[Fehmarn]', q'[Der Leuchtturm Marienleuchte steht an der Ostküste der Insel Fehmarn. Schiffe im Fehmarnbelt richten sich nach seinem Feuer.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(11.24, 54.5, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (33, q'[Flügge]', q'[Leuchtturm]', q'[Fehmarn]', q'[Der Leuchtturm Flügge steht im Westen der Insel im Naturschutzgebiet. Vom Umgang blickt man auf Vogelschwärme und die Ostsee.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(11.02, 54.44, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (34, q'[Staberhuk]', q'[Leuchtturm]', q'[Fehmarn]', q'[Der Leuchtturm Staberhuk steht an der Südostspitze der Insel. Die alte Chronik meldet bittere Kaelte im Winter, als Eis die Ostsee bedeckte.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(11.3, 54.4, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (35, q'[Heiligenhafen]', q'[Hafen]', q'[Ostholstein]', q'[Der Fischereihafen gehört zu den größten an der Ostsee. Kutter landen Hering und Dorsch an, eine Möwe wartet auf den Abfall.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(11.0, 54.37, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (36, q'[Dahmeshöved]', q'[Leuchtturm]', q'[Ostholstein]', q'[Das Leuchtfeuer Dahmeshöved steht auf dem Steilufer über der Lübecker Bucht. Bei Sturm aus Nordost brechen die Wellen hart am Ufer.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(11.09, 54.2, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (37, q'[Travemünde]', q'[Hafen]', q'[Lübecker Bucht]', q'[Der alte Leuchtturm von Travemünde gilt als ältester Leuchtturm Deutschlands. Große Fähren fahren nach Skandinavien, früher fuhren hier Koggen der Hanse. Die Viermastbark Passat liegt als Museumsschiff am Priwall.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.87, 53.96, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (38, q'[Lübeck]', q'[Stadt]', q'[Lübecker Bucht]', q'[Die Königin der Hanse schickte ihre Kogge über die ganze Ostsee. Das Holstentor erinnert an den Reichtum der Kaufleute.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.69, 53.87, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (39, q'[Niendorf]', q'[Hafen]', q'[Lübecker Bucht]', q'[Der kleine Niendorfer Hafen liegt an der Mündung der Aalbeek. Fischer verkaufen ihren Fang direkt vom Kutter, abends spiegeln sich die Lichter im Wasser.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.81, 54.0, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (40, q'[Vineta]', q'[Untergegangen]', q'[Usedom]', q'[Die sagenhafte Stadt Vineta soll vor Usedom im Meer versunken sein. Fischer berichten, an stillen Tagen läuteten Glocken aus der Tiefe.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(14.05, 54.05, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (41, q'[Kap Arkona]', q'[Leuchtturm]', q'[Rügen]', q'[Am Kap Arkona stehen der alte Schinkelturm und der neue Leuchtturm nebeneinander. Im Winter pfeift eisige Kälte über die Kreideküste.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(13.43, 54.68, NULL), NULL, NULL));
INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (42, q'[Warnemünde]', q'[Hafen]', q'[Mecklenburg]', q'[Der Leuchtturm am Strand von Warnemünde ist das Wahrzeichen des Seebads. Kreuzfahrtschiffe und Fähren fahren an der Mole vorbei.]', SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(12.08, 54.18, NULL), NULL, NULL));

-- LEUCHTTURM
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (1, 2, q'[Leuchtturm Westerhever]', q'[Unterbrochen weiß 15 s]', 1907, 41, q'[Nordsee]', q'[Wohl der bekannteste Turm Nordfrieslands. Er steht auf einer Warft in der Salzwiese, daneben die beiden Häuser der Wärter.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (2, 8, q'[Leuchtturm Kampen]', q'[Blitz weiß 10 s]', 1856, 40, q'[Nordsee]', q'[Der Turm am Roten Kliff trägt schwarz-weiße Ringe. Sein Licht reicht weit über die Nordsee.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (3, 9, q'[Leuchtturm Hörnum]', q'[Blitzgruppe weiß 9 s]', 1907, 34, q'[Nordsee]', q'[Rot-weiß gestreift steht er über dem Hafen. Eine Zeit lang lag im Turm sogar ein Klassenzimmer.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (4, 6, q'[Leuchtturm Amrum]', q'[Blitz weiß 7,5 s]', 1875, 42, q'[Nordsee]', q'[Hoch auf der Düne leuchtet er über Amrum, Föhr und die Halligen.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (5, 3, q'[Leuchtturm Pellworm]', q'[Gleichtakt weiß 6 s]', 1907, 38, q'[Nordsee]', q'[Sein Licht führt die Schiffe durch das Fahrwasser zwischen Pellworm und den Halligen.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (6, 10, q'[Leuchtturm Helgoland]', q'[Blitz weiß 5 s]', 1952, 35, q'[Nordsee]', q'[Der Turm auf dem Oberland ist eines der stärksten Leuchtfeuer der Deutschen Bucht.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (7, 14, q'[Leuchtturm Neuwerk]', q'[Gleichtakt weiß rot grün 6 s]', 1310, 39, q'[Nordsee]', q'[Ursprünglich ein Wehrturm gegen Seeräuber, später Leuchtturm an der Elbmündung.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (8, 11, q'[Leuchtturm Büsum]', q'[Unterbrochen weiß rot grün 6 s]', 1913, 22, q'[Nordsee]', q'[Der kleine Turm leitet die Kutter sicher in den Hafen.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (9, 7, q'[Leuchtturm List-West]', q'[Unterbrochen weiß rot 6 s]', 1858, 13, q'[Nordsee]', q'[Ein weißer Turm mit rotem Band am Ellenbogen.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (10, NULL, q'[Leuchtturm Roter Sand]', q'[Blitz weiß rot grün 3 s]', 1885, 28, q'[Nordsee]', q'[Der Turm steht mitten im Wattenmeer vor der Wesermündung auf einem Caisson. Roter Sand gilt als erstes Offshore-Bauwerk der Welt.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (11, 22, q'[Leuchtturm Friedrichsort]', q'[Unterbrochen weiß rot grün 4 s]', 1971, 32, q'[Ostsee]', q'[Der Turm an der Fördeenge ersetzte ein älteres Feuer.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (12, 23, q'[Leuchtturm Bülk]', q'[Blitz weiß 3 s]', 1865, 26, q'[Ostsee]', q'[Schwarz-weiß gestreift steht er an der Einfahrt zur Kieler Förde.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (13, 26, q'[Leuchtturm Schleimünde]', q'[Unterbrochen weiß rot grün 4 s]', 1871, 14, q'[Ostsee]', q'[Ein kleiner weißer Turm auf der Lotseninsel.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (14, 30, q'[Leuchtturm Falshöft]', q'[Kein Feuer mehr]', 1910, 25, q'[Ostsee]', q'[Seit 1990 außer Betrieb, heute ein Museum an der Steilküste.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (15, 32, q'[Leuchtturm Marienleuchte]', q'[Gleichtakt weiß 6 s]', 1915, 36, q'[Ostsee]', q'[Er steht neben dem Fährhafen und weist den Weg durch den Fehmarnbelt.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (16, 33, q'[Leuchtturm Flügge]', q'[Unterbrochen weiß 4 s]', 1916, 37, q'[Ostsee]', q'[Ein schlanker Turm mit Umgang im Westen von Fehmarn.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (17, 34, q'[Leuchtturm Staberhuk]', q'[Blitz weiß 6 s]', 1904, 22, q'[Ostsee]', q'[Der gelbe Backsteinturm steht an der Südostecke der Insel.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (18, 36, q'[Leuchtturm Dahmeshöved]', q'[Blitzgruppe weiß 8 s]', 1880, 32, q'[Ostsee]', q'[Ein roter Backsteinturm auf dem Steilufer.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (19, 37, q'[Alter Leuchtturm Travemünde]', q'[Kein Feuer mehr]', 1539, 31, q'[Ostsee]', q'[Der älteste erhaltene Leuchtturm Deutschlands, heute ein Museum.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (20, 41, q'[Leuchtturm Kap Arkona]', q'[Blitzgruppe weiß 17 s]', 1902, 35, q'[Ostsee]', q'[Der neue Turm steht direkt neben dem Schinkelturm von 1827.]');
INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) VALUES (21, 42, q'[Leuchtturm Warnemünde]', q'[Unterbrochen weiß 6 s]', 1898, 37, q'[Ostsee]', q'[Wahrzeichen des Seebads, von seinem Umgang sieht man die Mole und den Strand.]');

-- LOGBUCH und LOGBUCH_EINTRAG
INSERT INTO logbuch (id, schiff, jahr, kapitaen) VALUES (1, q'[Seefalke]', 2024, q'[Jens Petersen]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 1, q'[03.05. 05:10 Auslaufen Husum, Wind Südwest 4, Sicht gut.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 2, q'[03.05. 08:30 Fanggebiet vor Pellworm erreicht, Netze ausgebracht.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 3, q'[03.05. 13:00 Nebel zieht auf, Sicht unter 200 Meter, Nebelhorn in Betrieb.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 4, q'[03.05. 16:45 Nebel löst sich auf, Kurs Helgoland.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 5, q'[04.05. 07:20 Vor Helgoland vor Anker, Fang an Bord verstaut.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 6, q'[04.05. 11:00 Rückfahrt, Wind dreht auf Nordwest 6.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 7, q'[04.05. 18:30 Einlaufen Husum, Krabben an die Genossenschaft geliefert.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (1, 8, q'[04.05. 19:00 Maschine abgestellt, Wache an Land.]');
INSERT INTO logbuch (id, schiff, jahr, kapitaen) VALUES (2, q'[Möwe]', 2025, q'[Anke Jessen]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 1, q'[12.07. 09:00 Leinen los in Kiel, Ziel Kappeln.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 2, q'[12.07. 11:30 Leuchtturm Bülk querab, Wind West 3.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 3, q'[12.07. 14:00 Einfahrt in die Schlei bei Schleimünde, Lotseninsel an Steuerbord.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 4, q'[12.07. 17:20 Festgemacht im Museumshafen Kappeln.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 5, q'[13.07. 08:00 Gewitterwarnung im Radio, Auslaufen verschoben.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 6, q'[13.07. 15:00 Gewitter abgezogen, Auslaufen Richtung Ostsee.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 7, q'[13.07. 20:10 Ankern vor Schleimünde, ruhige Nacht.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (2, 8, q'[14.07. 12:00 Rückkehr nach Kiel.]');
INSERT INTO logbuch (id, schiff, jahr, kapitaen) VALUES (3, q'[Albatros]', 2025, q'[Hauke Carstensen]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 1, q'[02.10. 06:00 Auslaufen Brunsbüttel, Lotse an Bord für die Elbe.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 2, q'[02.10. 09:15 Lotse in Cuxhaven abgegeben.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 3, q'[02.10. 12:40 Sturmwarnung für die Deutsche Bucht, Wind Nordwest 8.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 4, q'[02.10. 15:00 Schutz gesucht in der Elbmündung.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 5, q'[03.10. 07:30 Sturm abgeflaut, Weiterfahrt nach Helgoland.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 6, q'[03.10. 12:00 Festgemacht im Südhafen Helgoland.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 7, q'[04.10. 10:00 Proviant übernommen, Seenotrettungskreuzer liegt im Hafen.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (3, 8, q'[04.10. 14:00 Auslaufen nach Büsum.]');
INSERT INTO logbuch (id, schiff, jahr, kapitaen) VALUES (4, q'[Kogge Wissemara]', 2026, q'[Ole Hansen]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 1, q'[21.06. 10:00 Die nachgebaute Kogge verlässt Wismar unter Segeln.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 2, q'[21.06. 14:30 Leuchtturm Warnemünde in Sicht.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 3, q'[22.06. 09:00 Flaute, die Mannschaft rudert ein Stück.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 4, q'[22.06. 16:00 Wind frischt auf, Kurs auf Fehmarn.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 5, q'[23.06. 08:00 Fehmarnbelt gequert, Leuchtturm Staberhuk an Backbord.]');
INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (4, 6, q'[23.06. 18:00 Einlaufen Travemünde unter dem Jubel der Zuschauer.]');

-- SAGE
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (1, q'[Der Untergang von Rungholt]', q'[GERMAN]', 15, q'[Rungholt war eine reiche Stadt in Nordfriesland. Ihre Bewohner wurden übermütig und verspotteten sogar den Pastor. In der Nacht zur Grote Mandränke im Januar 1362 brach die Sturmflut über die Deiche, und die Stadt versank im Meer. Noch heute erzählen die Halligleute, man höre bei ruhiger See die Glocken von Rungholt läuten.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (2, q'[Der Klabautermann]', q'[GERMAN]', 24, q'[Auf vielen Schiffen soll ein kleiner Kobold wohnen, der Klabautermann. Solange er an Bord bleibt, ist das Schiff sicher; er klopft, wenn ein Leck droht, und hilft den Matrosen bei Sturm. Verlässt er das Schiff, steht ein Unglück bevor. Ein alter Fischer aus Laboe schwor, ihn im Nebel auf der Rah gesehen zu haben.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (3, q'[Störtebeker und der goldene Mast]', q'[GERMAN]', 10, q'[Klaus Störtebeker war der berühmteste Seeräuber der Nordsee. Vor Helgoland wurde sein Schiff gestellt, und in Hamburg wurde er hingerichtet. Die Sage erzählt, der Mast seines Schiffes sei innen aus purem Gold gewesen. Manche schreiben seinen Namen auch Störtebecker.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (4, q'[Vineta]', q'[GERMAN]', 40, q'[Vineta war die reichste Stadt an der Ostsee. Ihre Tore waren aus Bronze, die Glocken aus Silber. Weil die Bewohner hochmütig wurden, versank die Stadt in einer Sturmflut. Alle hundert Jahre soll Vineta für eine Stunde aus dem Meer auftauchen.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (5, q'[Ekke Nekkepenn]', q'[GERMAN]', 9, q'[Ekke Nekkepenn ist der Meermann der Sylter Sagen. Er braut Sturm, wenn er schlechte Laune hat, und lockt Schiffe auf die Sandbänke vor Hörnum. Seine Frau Rahn wohnt am Grund der Nordsee.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (6, q'[Die Wikinger von Haithabu]', q'[GERMAN]', 28, q'[In Haithabu trafen sich Händler aus dem Norden und dem Süden. Die Wikinger brachten Pelze und Walrosszahn, aus dem Frankenreich kamen Glas und Wein. Als die Stadt brannte, zogen die Bewohner nach Schleswig. Man sagt, im Noor liege noch ein Schiff voller Silber.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (7, q'[Der Schimmelreiter]', q'[GERMAN]', 1, q'[In Sturmnächten soll an der nordfriesischen Küste ein Reiter auf einem Schimmel über den Deich jagen. Wer ihn sieht, weiß, dass der Deich in Gefahr ist. Die Geschichte erzählt vom Deichgrafen Hauke Haien, der mit Pferd und Familie in der Sturmflut unterging.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (8, q'[Der Leuchtturmwärter von Westerhever]', q'[GERMAN]', 2, q'[Ein Leuchtturmwärter in Westerhever soll in einer Sturmnacht die Lampe nicht verlassen haben, obwohl das Wasser schon bis an die Warft stand. Ein Kutter, der im Sturm trieb, fand im letzten Augenblick den Weg in die Hever. Seitdem stellen die Fischer am Jahrestag ein Licht ins Fenster.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (9, q'[The Drowned Town of Rungholt]', q'[ENGLISH]', 15, q'[Rungholt was a wealthy trading town on the North Frisian coast. According to legend its people grew proud and mocked their priest. In January 1362 a great storm flood broke the dikes and the sea swallowed the town. Fishermen say that on calm days the church bells of Rungholt can still be heard.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (10, q'[The Flying Dutchman]', q'[ENGLISH]', NULL, q'[Sailors tell of a ghost ship that can never make port and must sail the oceans forever. Her captain swore he would round the cape even if it took until doomsday. Whoever sights the phantom ship in a storm is said to be doomed.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (11, q'[The Lighthouse Keeper's Lantern]', q'[ENGLISH]', 2, q'[On stormy nights the keeper of the lighthouse climbed the stairs every hour to trim the wick. One winter the lantern failed, and he held a lamp in the window until dawn so that the fishing boats could find the channel.]');
INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (12, q'[Sailing to Heligoland]', q'[ENGLISH]', 10, q'[We were sailing from Cuxhaven to Heligoland when the wind freshened. The skipper had sailed these waters for thirty years and kept the boat steady. When we sighted the red cliffs, the whole crew cheered.]');

-- HANDBUCH (HTML und XML)
INSERT INTO handbuch (id, hafen, html, xml) VALUES (1, q'[Husum]', q'[<html><body>
<h1>Hafenhandbuch Husum</h1>
<h2>Ansteuerung</h2>
<p>Die Ansteuerung erfolgt über die Hever und den Heverstrom. <strong>Bei Nebel ist ein Lotse dringend zu empfehlen.</strong></p>
<h2>Liegeplätze</h2>
<p>Gastlieger machen im Binnenhafen an der Schleuse fest. <strong>Der Hafen fällt bei Niedrigwasser trocken.</strong></p>
<h2>Versorgung</h2>
<p>Diesel gibt es an der Tankstelle am Außenhafen.</p>
</body></html>]', q'[<hafen name="Husum">
  <lage>Tidehafen an der Husumer Au, geschützt durch ein Sperrwerk.</lage>
  <ansteuerung>Über die Hever, Fahrwasser betonnt.</ansteuerung>
  <gefahren>Starke Strömung im Heverstrom, bei Sturm aus West hohe See.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Binnenhafen am Steg</liegeplatz>
    <liegeplatz art="fischer">Außenhafen</liegeplatz>
  </liegeplaetze>
  <tankstelle>Diesel am Außenhafen</tankstelle>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (2, q'[Büsum]', q'[<html><body>
<h1>Hafenhandbuch Büsum</h1>
<h2>Ansteuerung</h2>
<p>Die Ansteuerung führt durch die Süderpiep. <strong>Bei Sturm aus West ist die Einfahrt gefährlich.</strong></p>
<h2>Liegeplätze</h2>
<p>Für Sportboote gibt es einen eigenen Yachthafen.</p>
<h2>Versorgung</h2>
<p>Wasser und Strom am Steg.</p>
</body></html>]', q'[<hafen name="Büsum">
  <lage>Fischereihafen mit Sperrwerk an der Dithmarscher Küste.</lage>
  <ansteuerung>Süderpiep, betonnt und befeuert.</ansteuerung>
  <gefahren>Grundseen in der Süderpiep bei Sturm.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Yachthafen am Steg</liegeplatz>
    <liegeplatz art="fischer">Fischereihafen</liegeplatz>
  </liegeplaetze>
  <tankstelle>Diesel im Fischereihafen</tankstelle>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (3, q'[Kappeln]', q'[<html><body>
<h1>Hafenhandbuch Kappeln</h1>
<h2>Ansteuerung</h2>
<p>Von Schleimünde führt das Fahrwasser die Schlei hinauf. <strong>Die Klappbrücke öffnet zur vollen Stunde.</strong></p>
<h2>Liegeplätze</h2>
<p>Gastlieger finden Platz im Museumshafen.</p>
<h2>Versorgung</h2>
<p>Einkauf direkt an der Hafenpromenade.</p>
</body></html>]', q'[<hafen name="Kappeln">
  <lage>Hafen an der Schlei mit Klappbrücke.</lage>
  <ansteuerung>Schlei ab Schleimünde, betonnt.</ansteuerung>
  <gefahren>Schmales Fahrwasser, Untiefen außerhalb der Tonnen.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Museumshafen am Steg</liegeplatz>
  </liegeplaetze>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (4, q'[Laboe]', q'[<html><body>
<h1>Hafenhandbuch Laboe</h1>
<h2>Ansteuerung</h2>
<p>Die Ansteuerung von Norden ist frei. <strong>Achtung auf die Fördefähre beim Einlaufen.</strong></p>
<h2>Liegeplätze</h2>
<p>Gastplätze im Sportboothafen.</p>
</body></html>]', q'[<hafen name="Laboe">
  <lage>Kleiner Hafen am Ostufer der Kieler Förde.</lage>
  <ansteuerung>Frei von Norden.</ansteuerung>
  <gefahren>Dichter Fährverkehr und Berufsschifffahrt in der Förde.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Sportboothafen</liegeplatz>
  </liegeplaetze>
  <tankstelle>Tankstelle an der Mole</tankstelle>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (5, q'[Heiligenhafen]', q'[<html><body>
<h1>Hafenhandbuch Heiligenhafen</h1>
<h2>Ansteuerung</h2>
<p>Die Einfahrt liegt hinter dem Graswarder. <strong>Bei Sturm aus Ost steht Schwell im Hafen.</strong></p>
<h2>Liegeplätze</h2>
<p>Großer Yachthafen mit vielen Gastplätzen.</p>
<h2>Versorgung</h2>
<p>Werft und Segelmacher vor Ort.</p>
</body></html>]', q'[<hafen name="Heiligenhafen">
  <lage>Großer Fischerei- und Yachthafen an der Ostsee.</lage>
  <ansteuerung>Hinter dem Graswarder, betonnt.</ansteuerung>
  <gefahren>Schwell bei Sturm aus Ost.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Yachthafen am Steg</liegeplatz>
    <liegeplatz art="fischer">Kommunalhafen</liegeplatz>
  </liegeplaetze>
  <tankstelle>Diesel und Benzin am Kommunalhafen</tankstelle>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (6, q'[Travemünde]', q'[<html><body>
<h1>Hafenhandbuch Travemünde</h1>
<h2>Ansteuerung</h2>
<p>Die Trave ist bis Lübeck befahrbar. <strong>Großschifffahrt hat Vorrang, ein Lotse begleitet die Fähren.</strong></p>
<h2>Liegeplätze</h2>
<p>Gastlieger am Passathafen.</p>
</body></html>]', q'[<hafen name="Travemünde">
  <lage>Seehafen an der Travemündung.</lage>
  <ansteuerung>Trave, betonnt und befeuert.</ansteuerung>
  <gefahren>Großschifffahrt und Fähren im Fahrwasser.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Passathafen am Steg</liegeplatz>
  </liegeplaetze>
  <tankstelle>Diesel am Passathafen</tankstelle>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (7, q'[Niendorf]', q'[<html><body>
<h1>Hafenhandbuch Niendorf</h1>
<h2>Ansteuerung</h2>
<p>Die Einfahrt ist schmal und versandet leicht. <strong>Bei Sturm aus Ost nicht anlaufen.</strong></p>
<h2>Liegeplätze</h2>
<p>Wenige Gastplätze an der Fischerpier.</p>
</body></html>]', q'[<hafen name="Niendorf">
  <lage>Kleiner Fischereihafen an der Lübecker Bucht.</lage>
  <ansteuerung>Schmal, Wassertiefe beachten.</ansteuerung>
  <gefahren>Versandung der Einfahrt, Sturm aus Ost.</gefahren>
  <liegeplaetze>
    <liegeplatz art="fischer">Fischerpier</liegeplatz>
  </liegeplaetze>
</hafen>]');
INSERT INTO handbuch (id, hafen, html, xml) VALUES (8, q'[List]', q'[<html><body>
<h1>Hafenhandbuch List</h1>
<h2>Ansteuerung</h2>
<p>Durch das Lister Tief mit starker Strömung. <strong>Ein Lotse ist für Fremde ratsam.</strong></p>
<h2>Liegeplätze</h2>
<p>Einige Gastplätze am Steg der Austernfischer.</p>
</body></html>]', q'[<hafen name="List">
  <lage>Nördlichster Hafen Deutschlands auf Sylt.</lage>
  <ansteuerung>Lister Tief, betonnt.</ansteuerung>
  <gefahren>Starke Strömung im Lister Tief, Sturm aus West.</gefahren>
  <liegeplaetze>
    <liegeplatz art="gast">Steg am Hafenbecken</liegeplatz>
  </liegeplaetze>
</hafen>]');

-- SEEWETTER
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (1, TO_DATE('2026-11-20 06:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 6, q'[Südwest 5 bis 6, Schauerböen. See 2 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (2, TO_DATE('2026-11-20 12:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 8, q'[West 7 bis 8, Sturmböen, später Sturm aus Nordwest. See 4 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (3, TO_DATE('2026-11-20 18:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 9, q'[Nordwest 8 bis 9, Sturm, Böen 10. See 5 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (4, TO_DATE('2026-11-21 06:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 7, q'[Nordwest 6 bis 7, abnehmend. Regen.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (5, TO_DATE('2026-11-21 12:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 5, q'[West 4 bis 5, diesig, Nebel in der Elbmündung möglich.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (6, TO_DATE('2026-11-21 18:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 3, q'[Variabel 3, Nebel, Sicht unter 1000 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (7, TO_DATE('2026-11-22 06:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 4, q'[Südost 3 bis 4, Nebel löst sich auf.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (8, TO_DATE('2026-11-22 12:00', 'YYYY-MM-DD HH24:MI'), q'[Westliche Ostsee]', 6, q'[Ost 5 bis 6, Regen, später Schnee.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (9, TO_DATE('2026-11-22 18:00', 'YYYY-MM-DD HH24:MI'), q'[Westliche Ostsee]', 7, q'[Ost 6 bis 7, Schneeschauer, Vereisung möglich.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (10, TO_DATE('2026-11-23 06:00', 'YYYY-MM-DD HH24:MI'), q'[Westliche Ostsee]', 5, q'[Nordost 4 bis 5, Schnee. See 1 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (11, TO_DATE('2026-11-23 12:00', 'YYYY-MM-DD HH24:MI'), q'[Kieler Bucht]', 4, q'[Nord 3 bis 4, Sicht gut.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (12, TO_DATE('2026-11-23 18:00', 'YYYY-MM-DD HH24:MI'), q'[Kieler Bucht]', 6, q'[Nordost 5 bis 6, Regenschauer.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (13, TO_DATE('2026-11-24 06:00', 'YYYY-MM-DD HH24:MI'), q'[Kieler Bucht]', 8, q'[Nordost 7 bis 8, Sturmböen, Hochwasser an der Förde.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (14, TO_DATE('2026-11-24 12:00', 'YYYY-MM-DD HH24:MI'), q'[Belte und Sund]', 7, q'[Ost 6 bis 7, Böen 8. See 2 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (15, TO_DATE('2026-11-24 18:00', 'YYYY-MM-DD HH24:MI'), q'[Belte und Sund]', 5, q'[Ost 4 bis 5, Schnee.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (16, TO_DATE('2026-11-25 06:00', 'YYYY-MM-DD HH24:MI'), q'[Südwestliche Ostsee]', 6, q'[Südost 5 bis 6, Nebelfelder.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (17, TO_DATE('2026-11-25 12:00', 'YYYY-MM-DD HH24:MI'), q'[Südwestliche Ostsee]', 4, q'[Süd 3 bis 4, Sicht mäßig.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (18, TO_DATE('2026-11-25 18:00', 'YYYY-MM-DD HH24:MI'), q'[Südwestliche Ostsee]', 10, q'[West 9 bis 10, schwerer Sturm, Orkanböen. See 4 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (19, TO_DATE('2026-11-26 06:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 11, q'[Nordwest 10 bis 11, orkanartiger Sturm. See 7 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (20, TO_DATE('2026-11-26 12:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 12, q'[Nordwest Orkan 12, schwere See. See 9 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (21, TO_DATE('2026-11-26 18:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 9, q'[Nordwest 8 bis 9, Sturm, Sturmflut an der Elbe erwartet.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (22, TO_DATE('2026-11-27 06:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 6, q'[Nordwest 5 bis 6, abnehmend.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (23, TO_DATE('2026-12-01 06:00', 'YYYY-MM-DD HH24:MI'), q'[Kieler Bucht]', 3, q'[Südwest 2 bis 3, Nebel am Morgen.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (24, TO_DATE('2026-12-01 12:00', 'YYYY-MM-DD HH24:MI'), q'[Westliche Ostsee]', 5, q'[West 4 bis 5, Gewitter möglich.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (25, TO_DATE('2026-12-01 18:00', 'YYYY-MM-DD HH24:MI'), q'[Belte und Sund]', 6, q'[West 5 bis 6, Gewitterböen.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (26, TO_DATE('2026-12-02 06:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 4, q'[Süd 3 bis 4, Nebel in der Nacht.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (27, TO_DATE('2026-12-02 12:00', 'YYYY-MM-DD HH24:MI'), q'[Südwestliche Ostsee]', 7, q'[Nordost 6 bis 7, Eisgang in den Häfen.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (28, TO_DATE('2026-12-02 18:00', 'YYYY-MM-DD HH24:MI'), q'[Kieler Bucht]', 5, q'[Nord 4 bis 5, Schneeregen.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (29, TO_DATE('2026-12-03 06:00', 'YYYY-MM-DD HH24:MI'), q'[Elbe]', 2, q'[Schwachwindig, dichter Nebel, Sicht unter 200 Meter.]');
INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES (30, TO_DATE('2026-12-03 12:00', 'YYYY-MM-DD HH24:MI'), q'[Deutsche Bucht]', 6, q'[Südwest 5 bis 6, Regen.]');

-- WARNREGEL (Abfragen für CTXRULE)
INSERT INTO warnregel (id, name, regel) VALUES (1, q'[Sturmwarnung]', q'[Sturm OR Orkan]');
INSERT INTO warnregel (id, name, regel) VALUES (2, q'[Nebelwarnung]', q'[Nebel]');
INSERT INTO warnregel (id, name, regel) VALUES (3, q'[Gewitterwarnung]', q'[Gewitter]');
INSERT INTO warnregel (id, name, regel) VALUES (4, q'[Eiswarnung]', q'[Vereisung OR Eisgang]');
INSERT INTO warnregel (id, name, regel) VALUES (5, q'[Schneewarnung]', q'[Schnee]');
INSERT INTO warnregel (id, name, regel) VALUES (6, q'[Sturmflutwarnung]', q'[Sturmflut]');
INSERT INTO warnregel (id, name, regel) VALUES (7, q'[Nebel auf der Elbe]', q'[Nebel AND Elbmündung]');
INSERT INTO warnregel (id, name, regel) VALUES (8, q'[Hohe See]', q'[NEAR((See, Meter), 2)]');
INSERT INTO warnregel (id, name, regel) VALUES (9, q'[Wind ohne Sturm]', q'[West NOT Sturm]');
INSERT INTO warnregel (id, name, regel) VALUES (10, q'[Böen]', q'[Böen OR Sturmböen OR Orkanböen]');

-- SCHIFF (JSON)
INSERT INTO schiff (id, name, daten) VALUES (1, q'[Seefalke]', q'[{"name": "Seefalke", "typ": "Kutter", "heimathafen": "Husum", "baujahr": 1978, "besatzung": {"kapitaen": "Jens Petersen", "anzahl": 3}, "notiz": "Krabbenfang vor Pellworm"}]');
INSERT INTO schiff (id, name, daten) VALUES (2, q'[Möwe]', q'[{"name": "Möwe", "typ": "Segelschiff", "heimathafen": "Kiel", "baujahr": 1912, "besatzung": {"kapitaen": "Anke Jessen", "anzahl": 6}, "notiz": "Traditionsschiff, segelt im Sommer auf der Ostsee"}]');
INSERT INTO schiff (id, name, daten) VALUES (3, q'[Albatros]', q'[{"name": "Albatros", "typ": "Frachter", "heimathafen": "Brunsbüttel", "baujahr": 2004, "besatzung": {"kapitaen": "Hauke Carstensen", "anzahl": 12}, "notiz": "Küstenmotorschiff für Helgoland"}]');
INSERT INTO schiff (id, name, daten) VALUES (4, q'[Wissemara]', q'[{"name": "Wissemara", "typ": "Kogge", "heimathafen": "Wismar", "baujahr": 2000, "besatzung": {"kapitaen": "Ole Hansen", "anzahl": 20}, "notiz": "Nachbau einer Hansekogge"}]');
INSERT INTO schiff (id, name, daten) VALUES (5, q'[Hallig Hooge]', q'[{"name": "Hallig Hooge", "typ": "Fähre", "heimathafen": "Schlüttsiel", "baujahr": 1999, "besatzung": {"kapitaen": "Frauke Paulsen", "anzahl": 4}, "notiz": "Halligfähre"}]');
INSERT INTO schiff (id, name, daten) VALUES (6, q'[Uthlande]', q'[{"name": "Uthlande", "typ": "Fähre", "heimathafen": "Wyk", "baujahr": 2010, "besatzung": {"kapitaen": "Peter Nissen", "anzahl": 9}, "notiz": "Fähre nach Föhr und Amrum"}]');
INSERT INTO schiff (id, name, daten) VALUES (7, q'[Seeadler]', q'[{"name": "Seeadler", "typ": "Kutter", "heimathafen": "Büsum", "baujahr": 1985, "besatzung": {"kapitaen": "Jens Hansen", "anzahl": 2}, "notiz": "Krabbenkutter"}]');
INSERT INTO schiff (id, name, daten) VALUES (8, q'[Nordlicht]', q'[{"name": "Nordlicht", "typ": "Kutter", "heimathafen": "Husum", "baujahr": 1992, "besatzung": {"kapitaen": "Gerd Thomsen", "anzahl": 3}, "notiz": "Fang im Wattenmeer"}]');
INSERT INTO schiff (id, name, daten) VALUES (9, q'[Passat]', q'[{"name": "Passat", "typ": "Segelschiff", "heimathafen": "Travemünde", "baujahr": 1911, "besatzung": {"kapitaen": "keiner", "anzahl": 0}, "notiz": "Viermastbark, Museumsschiff am Priwall"}]');
INSERT INTO schiff (id, name, daten) VALUES (10, q'[Greif]', q'[{"name": "Greif", "typ": "Segelschiff", "heimathafen": "Greifswald", "baujahr": 1951, "besatzung": {"kapitaen": "Lars Möller", "anzahl": 14}, "notiz": "Ausbildungsschiff"}]');
INSERT INTO schiff (id, name, daten) VALUES (11, q'[Hermann Marwede]', q'[{"name": "Hermann Marwede", "typ": "Seenotrettungskreuzer", "heimathafen": "Helgoland", "baujahr": 2003, "besatzung": {"kapitaen": "Uwe Rasmussen", "anzahl": 9}, "notiz": "Seenotretter in der Deutschen Bucht"}]');
INSERT INTO schiff (id, name, daten) VALUES (12, q'[Elbe 1]', q'[{"name": "Elbe 1", "typ": "Feuerschiff", "heimathafen": "Cuxhaven", "baujahr": 1948, "besatzung": {"kapitaen": "keiner", "anzahl": 0}, "notiz": "Feuerschiff Bürgermeister O'Swald"}]');
INSERT INTO schiff (id, name, daten) VALUES (13, q'[Ostwind]', q'[{"name": "Ostwind", "typ": "Kutter", "heimathafen": "Heiligenhafen", "baujahr": 1988, "besatzung": {"kapitaen": "Kai Lorenzen", "anzahl": 2}, "notiz": "Dorschfang in der Ostsee"}]');
INSERT INTO schiff (id, name, daten) VALUES (14, q'[Lotsenschoner]', q'[{"name": "Lotsenschoner", "typ": "Segelschiff", "heimathafen": "Cuxhaven", "baujahr": 1906, "besatzung": {"kapitaen": "Birte Jensen", "anzahl": 8}, "notiz": "Ehemaliger Lotsenschoner"}]');
INSERT INTO schiff (id, name, daten) VALUES (15, q'[Wattenmeer]', q'[{"name": "Wattenmeer", "typ": "Ausflugsschiff", "heimathafen": "Husum", "baujahr": 2015, "besatzung": {"kapitaen": "Inken Hansen", "anzahl": 5}, "notiz": "Fahrten zu den Seehundbänken"}]');

-- NOTIZ
INSERT INTO notiz (id, text) VALUES (1, q'[Grüne Tonne an Backbord lassen, rote an Steuerbord – beim Einlaufen.]');
INSERT INTO notiz (id, text) VALUES (2, q'[Die Tonne vor Schleimünde ist verlegt worden, neue Position beachten.]');
INSERT INTO notiz (id, text) VALUES (3, q'[Hafengeld in Kappeln wird am Automaten bezahlt.]');
INSERT INTO notiz (id, text) VALUES (4, q'[Wetterbericht immer vor dem Auslaufen hören.]');
INSERT INTO notiz (id, text) VALUES (5, q'[Rettungswesten für alle Gäste an Bord prüfen.]');
INSERT INTO notiz (id, text) VALUES (6, q'[Bake bei Westerhever bei Nacht schlecht zu sehen.]');
INSERT INTO notiz (id, text) VALUES (7, q'[Seehunde auf der Sandbank nicht stören, Abstand halten.]');
INSERT INTO notiz (id, text) VALUES (8, q'[Anker hält schlecht auf Schlick, lieber an die Boje.]');
INSERT INTO notiz (id, text) VALUES (9, q'[Leuchtfeuer Bülk ist von weitem gut zu erkennen.]');
INSERT INTO notiz (id, text) VALUES (10, q'[Gelbe Tonne kennzeichnet ein Sperrgebiet.]');

-- FUNKSPRUCH (ohne die Nachzügler; die fügt 40_indizes nach dem Index ein)
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (1, TO_DATE('2024-03-02 07:10', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Seefalke läuft aus Husum aus, Kurs Pellworm.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (2, TO_DATE('2024-03-02 13:20', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Nebel vor Pellworm, wir fahren langsam.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (3, TO_DATE('2024-04-11 09:00', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Möwe verlässt Kiel, Ziel Schlei.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (4, TO_DATE('2024-05-18 16:40', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Albatros fordert Lotse für die Elbe an.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (5, TO_DATE('2024-06-21 10:15', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Sicherheitsmeldung: treibender Container nördlich Helgoland.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (6, TO_DATE('2024-07-30 22:05', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Gewitter über der Kieler Bucht, wir bleiben im Hafen.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (7, TO_DATE('2024-09-14 05:30', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Albatros passiert Brunsbüttel, Lotse an Bord.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (8, TO_DATE('2024-10-27 19:45', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Sturm aus Nordwest, Seefalke sucht Schutz in Husum.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (9, TO_DATE('2024-11-30 08:00', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Wissemara im Winterlager, keine Fahrten.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (10, TO_DATE('2024-12-12 12:00', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Eisgang auf der Elbe, Fahrt verzögert.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (11, TO_DATE('2024-12-20 15:30', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Möwe meldet Schneetreiben in der Förde.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (12, TO_DATE('2024-12-24 18:00', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Frohe Weihnachten an alle Kutter im Revier.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (13, TO_DATE('2025-02-03 07:20', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Nebel in der Elbmündung, Lotse wartet in Cuxhaven.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (14, TO_DATE('2025-03-15 11:10', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Seefalke wieder im Einsatz, Kurs Hooge.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (15, TO_DATE('2025-04-22 14:00', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Möwe segelt nach Kappeln, Wind West 4.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (16, TO_DATE('2025-05-09 09:40', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Wissemara läuft aus Wismar aus.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (17, TO_DATE('2025-06-01 06:00', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Albatros mit Fracht für Helgoland unterwegs.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (18, TO_DATE('2025-07-12 13:00', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Gewitterwarnung empfangen, Auslaufen verschoben.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (19, TO_DATE('2025-08-19 17:25', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Mann über Bord geübt, alle wohlauf.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (20, TO_DATE('2025-09-30 20:00', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Sturmwarnung Deutsche Bucht, Albatros bleibt in Büsum.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (21, TO_DATE('2025-10-02 12:40', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Sturm Nordwest 8, Schutz in der Elbmündung.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (22, TO_DATE('2025-10-03 07:30', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Lotse an Bord, Weiterfahrt nach Helgoland.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (23, TO_DATE('2025-11-11 10:00', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Wissemara geht ins Winterlager.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (24, TO_DATE('2025-12-31 23:50', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Prosit Neujahr vom Seefalken.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (25, TO_DATE('2026-01-08 08:30', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Eisgang im Nord-Ostsee-Kanal, Lotse empfiehlt Warten.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (26, TO_DATE('2026-02-14 12:15', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Möwe noch im Winterlager in Kiel.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (27, TO_DATE('2026-03-20 06:45', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Seefalke läuft aus, Nebel über dem Watt.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (28, TO_DATE('2026-04-04 15:00', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Wissemara klar zum Auslaufen.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (29, TO_DATE('2026-05-01 10:30', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Albatros übernimmt Lotse vor Brunsbüttel.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (30, TO_DATE('2026-06-21 10:00', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Wissemara verlässt Wismar unter Segeln.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (31, TO_DATE('2026-06-23 08:00', 'YYYY-MM-DD HH24:MI'), q'[DFWS]', q'[Fehmarnbelt gequert, Kurs Travemünde.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (32, TO_DATE('2026-07-15 21:30', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Gewitter über Kappeln, Möwe im Hafen.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (33, TO_DATE('2026-08-08 05:55', 'YYYY-MM-DD HH24:MI'), q'[DAKS]', q'[Seefalke vor Hooge, Fang gut.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (34, TO_DATE('2026-09-09 16:20', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Sturm aus West, Albatros ankert vor Cuxhaven.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (35, TO_DATE('2026-10-10 09:05', 'YYYY-MM-DD HH24:MI'), q'[DBNM]', q'[Möwe segelt die Schlei hinauf.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (36, TO_DATE('2026-11-26 12:00', 'YYYY-MM-DD HH24:MI'), q'[DCAL]', q'[Orkan in der Deutschen Bucht, alle Fahrten gestoppt.]');

COMMIT;

SELECT 'ORT' tabelle, COUNT(*) zeilen FROM ort
UNION ALL SELECT 'LEUCHTTURM', COUNT(*) FROM leuchtturm
UNION ALL SELECT 'LOGBUCH_EINTRAG', COUNT(*) FROM logbuch_eintrag
UNION ALL SELECT 'SAGE', COUNT(*) FROM sage
UNION ALL SELECT 'HANDBUCH', COUNT(*) FROM handbuch
UNION ALL SELECT 'SEEWETTER', COUNT(*) FROM seewetter
UNION ALL SELECT 'WARNREGEL', COUNT(*) FROM warnregel
UNION ALL SELECT 'SCHIFF', COUNT(*) FROM schiff
UNION ALL SELECT 'NOTIZ', COUNT(*) FROM notiz
UNION ALL SELECT 'FUNKSPRUCH', COUNT(*) FROM funkspruch;
