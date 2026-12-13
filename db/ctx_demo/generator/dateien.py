# -*- coding: utf-8 -*-
"""Testdateien für DOKUMENT (BLOB, AUTO_FILTER) und DATEI (DIRECTORY_DATASTORE).

Jede Datei hat einen sichtbaren Text, den der Generator für die erwarteten Treffer
verwendet. Möwenort ist ein erfundener Hafen.
"""
import json

PDF_LEUCHTFEUER = [
    "Verzeichnis der Leuchtfeuer Nordfrieslands",
    "Testdaten für CTX_DEMO – Angaben vereinfacht, keine nautische Quelle.",
    "Westerhever: Leuchtturm auf einer Warft, Kennung unterbrochen weiß.",
    "Amrum: Leuchtturm auf der Düne, Kennung Blitz weiß.",
    "Hörnum: Leuchtturm an der Südspitze von Sylt.",
    "Pellworm: Leuchtturm im Süden der Insel.",
    "List-West und List-Ost: Leuchtfeuer am Ellenbogen.",
    "Jedes Leuchtfeuer wird vom Wasserstraßen- und Schifffahrtsamt überwacht.",
]

PDF_STURMFLUT = [
    "Chronik der Grote Mandränke",
    "Testdaten für CTX_DEMO – eine Nacherzählung, keine historische Quelle.",
    "Im Januar 1362 traf eine gewaltige Sturmflut die Küste Nordfrieslands.",
    "Die Chronisten nennen sie die Grote Mandränke, das große Ertrinken.",
    "Die Stadt Rungholt versank, viele Kirchspiele gingen verloren.",
    "Nach der Flut lagen Halligen dort, wo vorher Marschland war.",
    "Bis heute finden Wattwanderer Spuren alter Warften im Schlick.",
]

DOCX_HAFENORDNUNG = [
    "Hafenordnung Möwenort",
    "Möwenort ist ein erfundener Hafen für die Testdaten von CTX_DEMO.",
    "§ 1 Der Hafenmeister weist jedem Schiff einen Liegeplatz zu.",
    "§ 2 Das Hafengeld ist vor dem Auslaufen beim Hafenmeister zu bezahlen.",
    "§ 3 Bei Sturmwarnung sind zusätzliche Leinen auszubringen.",
    "§ 4 Feuer und offenes Licht an Bord sind im Hafenbecken verboten.",
    "§ 5 Abfälle gehören in die Container an der Mole.",
]

DOCX_GEZEITEN = [
    "Gezeitentafel Möwenort Dezember 2026",
    "Erfundene Werte für die Testdaten von CTX_DEMO, nicht für die Navigation.",
    "Die Gezeiten wechseln zweimal am Tag zwischen Hochwasser und Niedrigwasser.",
    "Bei Vollmond und Neumond tritt eine Springtide mit besonders hohem Hochwasser auf.",
    "01.12. Hochwasser 05:12 und 17:40, Niedrigwasser 11:25 und 23:50.",
    "02.12. Hochwasser 06:01 und 18:27, Niedrigwasser 12:14.",
    "Bei Sturm aus Nordwest kann das Hochwasser deutlich höher auflaufen.",
]

HTML_WESTERHEVER_TITEL = "Leuchtturm Westerhever"
HTML_WESTERHEVER_ABSAETZE = [
    "Der Leuchtturm Westerhever steht auf einer Warft in der Salzwiese von Eiderstedt.",
    "Die beiden Wärterhäuser neben dem Turm wurden früher von den Leuchtturmwärtern bewohnt.",
    "Heute ist der Turm ein beliebtes Fotomotiv und ein Wahrzeichen Nordfrieslands.",
]


def html_westerhever():
    body = "\n".join("  <p>%s</p>" % a for a in HTML_WESTERHEVER_ABSAETZE)
    return ("<!DOCTYPE html>\n<html lang=\"de\">\n<head><meta charset=\"utf-8\"><title>%s</title></head>\n"
            "<body>\n  <h1>%s</h1>\n%s\n</body>\n</html>\n") % (HTML_WESTERHEVER_TITEL, HTML_WESTERHEVER_TITEL, body)


SEEZEICHEN = [
    ("tonne", "Grüne Tonne", "Steuerbordseite des Fahrwassers"),
    ("tonne", "Rote Tonne", "Backbordseite des Fahrwassers"),
    ("tonne", "Gelbe Tonne", "Sperrgebiet oder Sonderzeichen"),
    ("bake", "Bake", "Festes Seezeichen an Land oder im Watt"),
    ("leuchtfeuer", "Leuchtfeuer", "Lichtsignal mit eigener Kennung"),
]


def xml_seezeichen():
    zeilen = ["<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "<seezeichen>"]
    for art, name, bedeutung in SEEZEICHEN:
        zeilen.append("  <zeichen art=\"%s\"><name>%s</name><bedeutung>%s</bedeutung></zeichen>" % (art, name, bedeutung))
    zeilen.append("</seezeichen>")
    return "\n".join(zeilen) + "\n"


SCHIFFSLISTE = {
    "titel": "Schiffsliste Möwenort",
    "schiffe": [
        {"name": "Seeschwalbe", "typ": "Kutter", "laenge_m": 17},
        {"name": "Austernfischer", "typ": "Ausflugsschiff", "laenge_m": 24},
        {"name": "Strandläufer", "typ": "Segelschiff", "laenge_m": 12},
    ],
}


def json_schiffsliste():
    return json.dumps(SCHIFFSLISTE, ensure_ascii=False, indent=2) + "\n"


TXT_LOGBUCH = [
    "Logbuch Seefalke, Auszug (Testdaten)",
    "Auslaufen Husum bei Sonnenaufgang, Wind Südwest 4.",
    "Vor Pellworm dichter Nebel, Nebelhorn in Betrieb.",
    "Kurs Helgoland, Lotse nicht nötig.",
    "Einlaufen Husum am Abend, Fang abgeliefert.",
]

TXT_KEEPERS = [
    "Lighthouse keepers of the North Sea (test data)",
    "A lighthouse keeper lived with his family next to the tower.",
    "Every evening he lit the lamp and wound the clockwork.",
    "During a storm he stayed awake all night to watch the light.",
    "Today all lighthouses on this coast are automated.",
]

TXT_FUNK = [
    "Seefunk: wichtige Rufe (Testdaten)",
    "Mayday – Notruf bei unmittelbarer Gefahr für Schiff oder Menschen.",
    "Pan-Pan – Dringlichkeitsmeldung.",
    "Sécurité – Sicherheitsmeldung, zum Beispiel eine Sturmwarnung oder eine treibende Tonne.",
    "Buchstabieralphabet: Alfa, Bravo, Charlie, Delta, Echo, Foxtrot.",
]

# (dateiname, format für DOKUMENT, mime, sichtbarer Text, in DATEI?)
DATEIEN = [
    ("leuchtfeuer_nordfriesland.pdf", "BINARY", "application/pdf", "\n".join(PDF_LEUCHTFEUER), True),
    ("sturmflut_1362.pdf", "BINARY", "application/pdf", "\n".join(PDF_STURMFLUT), True),
    ("hafenordnung_moewenort.docx", "BINARY",
     "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "\n".join(DOCX_HAFENORDNUNG), True),
    ("gezeiten_moewenort.docx", "BINARY",
     "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "\n".join(DOCX_GEZEITEN), True),
    ("leuchtturm_westerhever.html", "BINARY", "text/html",
     HTML_WESTERHEVER_TITEL + "\n" + HTML_WESTERHEVER_TITEL + "\n" + "\n".join(HTML_WESTERHEVER_ABSAETZE), True),
    ("seezeichen.xml", "BINARY", "application/xml",
     "\n".join("%s %s" % (n, b) for _, n, b in SEEZEICHEN), True),
    ("schiffsliste.json", "BINARY", "application/json", json_schiffsliste(), True),
    ("logbuch_seefalke.txt", "BINARY", "text/plain", "\n".join(TXT_LOGBUCH), True),
    ("lighthouse_keepers.txt", "BINARY", "text/plain", "\n".join(TXT_KEEPERS), True),
    ("seefunk.txt", "BINARY", "text/plain", "\n".join(TXT_FUNK), True),
    ("leuchtturm.png", "IGNORE", "image/png", "", False),
]
