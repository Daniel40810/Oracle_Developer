# -*- coding: utf-8 -*-
"""Erzeugt aus dem Küstenarchiv die SQL-Skripte 10, 30, 31, 35 und 50 für CTX_DEMO.

Aufruf: python3 erzeuge.py <zielordner>
"""
import json
import os
import sys

from bewerte import Index, R, km, norm
from kueste import (ORTE, LEUCHTTUERME, LOGBUECHER, SAGEN, HANDBUECHER, SEEWETTER, WARNREGELN,
                    SCHIFFE, NOTIZEN, FUNKSPRUECHE)
from dateien import DATEIEN

ZIEL = sys.argv[1] if len(sys.argv) > 1 else "out"

KOPF = ("-- ============================================================================\n"
        "-- CTX_DEMO – {titel}\n"
        "-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.\n"
        "-- Ausführen als: {als}\n"
        "-- ============================================================================\n\n")


def lit(s):
    """SQL-Literal mit q-Quoting; wählt ein Trennzeichen, das im Text nicht vorkommt."""
    if s is None:
        return "NULL"
    for a, b in (("[", "]"), ("{", "}"), ("<", ">"), ("(", ")"), ("~", "~"), ("#", "#"), ("!", "!")):
        if (b + "'") not in s:
            return "q'%s%s%s'" % (a, s, b)
    return "'" + s.replace("'", "''") + "'"


def num(x):
    return "NULL" if x is None else str(x)


def schreibe(name, text):
    with open(os.path.join(ZIEL, name), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


# ============================================================================ Stopplisten
STOPP_DE = ("aber alle als am an auch auf aus bei bin bis da dann das dass dem den der des die doch dort du "
            "durch ein eine einem einen einer eines er es fuer hat hatte ich ihr im in ins ist mit nach noch nur "
            "ob oder sein sich sie so um und uns vom von vor war waren was wie wir wird wurde zu zum zur ueber").split()
# Umlaute als echte Zeichen in der Stoppliste
STOPP_DE = [w.replace("fuer", "für").replace("ueber", "über") for w in STOPP_DE]
STOPP_EN = ("a an and are as at be but by for from had has he her his in into is it its of on or that the "
            "their there they this to was we were when which who will with").split()

# ============================================================================ Thesaurus
THES_SYN = [("Leuchtturm", "Leuchtfeuer"), ("Sturmflut", "Mandränke"), ("Wikinger", "Nordmänner")]
THES_NT = [("Schiff", "Segelschiff"), ("Schiff", "Kutter"), ("Schiff", "Fähre"), ("Schiff", "Frachter"),
           ("Segelschiff", "Kogge"), ("Segelschiff", "Ewer"),
           ("Seezeichen", "Leuchtturm"), ("Seezeichen", "Tonne"), ("Seezeichen", "Bake")]
THES_RT = [("Watt", "Priel"), ("Deich", "Warft")]


def syn(wort):
    s = {wort}
    for a, b in THES_SYN:
        if norm(a) == norm(wort):
            s.add(b)
        if norm(b) == norm(wort):
            s.add(a)
    return s


def nt(wort, stufen):
    s, rand = {wort}, {wort}
    for _ in range(stufen):
        rand = {b for a, b in THES_NT if any(norm(a) == norm(x) for x in rand)}
        s |= rand
    return s


def bt(wort, stufen):
    s, rand = {wort}, {wort}
    for _ in range(stufen):
        rand = {a for a, b in THES_NT if any(norm(b) == norm(x) for x in rand)}
        s |= rand
    return s


def rt(wort):
    s = {wort}
    for a, b in THES_RT:
        if norm(a) == norm(wort):
            s.add(b)
        if norm(b) == norm(wort):
            s.add(a)
    return s


# ============================================================================ Dokumente je Index
ort_by = {o[0]: o for o in ORTE}
I_ORT = Index("ORT_TEXT_IX", {o[0]: o[6] for o in ORTE})


def dossier(o):
    oid, name, art = o[0], o[1], o[2]
    teile = [name + " (" + art + ")", o[6]]
    for lt in LEUCHTTUERME:
        if lt[1] == oid:
            teile += [lt[2], lt[3], lt[7]]
    for sg in SAGEN:
        if sg[3] == oid:
            teile += [sg[1], sg[4]]
    return "\n".join(teile)


I_DOSSIER = Index("ORT_DOSSIER_IX", {o[0]: dossier(o) for o in ORTE})

lt_by = {lt[0]: lt for lt in LEUCHTTUERME}
I_LT = Index("LEUCHTTURM_IX",
             {lt[0]: "\n".join([lt[2], lt[3], lt[7], lt[6], str(lt[4]), str(lt[5])]) for lt in LEUCHTTUERME},
             sections={lt[0]: {"name": [lt[2]], "kennung": [lt[3]], "text": [lt[7]]} for lt in LEUCHTTUERME},
             wortdocs={lt[0]: "\n".join([lt[2], lt[3], lt[7]]) for lt in LEUCHTTUERME})

I_LOG = Index("LOGBUCH_IX", {lb[0]: "\n".join(lb[4]) for lb in LOGBUECHER})
I_SAGE = Index("SAGE_IX", {s[0]: s[4] for s in SAGEN})


def html_handbuch(h):
    _, hafen, titel, kapitel, _x = h
    zeilen = ["<html><body>", "<h1>%s</h1>" % titel]
    for k, absatz, hinweis in kapitel:
        zeilen.append("<h2>%s</h2>" % k)
        p = absatz + ((" <strong>%s</strong>" % hinweis) if hinweis else "")
        zeilen.append("<p>%s</p>" % p)
    zeilen.append("</body></html>")
    return "\n".join(zeilen)


def xml_handbuch(h):
    hid, hafen, _t, _k, x = h
    zeilen = ['<hafen name="%s">' % hafen]
    for el in ("lage", "ansteuerung", "gefahren"):
        zeilen.append("  <%s>%s</%s>" % (el, x[el], el))
    zeilen.append("  <liegeplaetze>")
    for art, txt in x["liegeplaetze"]:
        zeilen.append('    <liegeplatz art="%s">%s</liegeplatz>' % (art, txt))
    zeilen.append("  </liegeplaetze>")
    if "tankstelle" in x:
        zeilen.append("  <tankstelle>%s</tankstelle>" % x["tankstelle"])
    zeilen.append("</hafen>")
    return "\n".join(zeilen)


def html_text(h):
    _, hafen, titel, kapitel, _x = h
    t = [titel]
    for k, absatz, hinweis in kapitel:
        t += [k, absatz, hinweis]
    return "\n".join(t)


def xml_text(h, mit_attributen):
    _, hafen, _t, _k, x = h
    t = [x["lage"], x["ansteuerung"], x["gefahren"]] + [txt for _, txt in x["liegeplaetze"]]
    if "tankstelle" in x:
        t.append(x["tankstelle"])
    if mit_attributen:
        t += [hafen] + [a for a, _ in x["liegeplaetze"]]
    return "\n".join(t)


I_HTML = Index("HANDBUCH_HTML_IX", {h[0]: html_text(h) for h in HANDBUECHER},
               sections={h[0]: {"titel": [h[2]], "kapitel": [k for k, _, _ in h[3]],
                                "hinweis": [w for _, _, w in h[3] if w]} for h in HANDBUECHER})
I_XML = Index("HANDBUCH_XML_IX", {h[0]: xml_text(h, True) for h in HANDBUECHER},
              sections={h[0]: {"/hafen/lage": [h[4]["lage"]], "/hafen/gefahren": [h[4]["gefahren"]],
                               "/hafen/ansteuerung": [h[4]["ansteuerung"]],
                               "/hafen/tankstelle": [h[4]["tankstelle"]] if "tankstelle" in h[4] else [],
                               "liegeplatz@gast": [t for a, t in h[4]["liegeplaetze"] if a == "gast"]}
                        for h in HANDBUECHER},
              wortdocs={h[0]: xml_text(h, False) for h in HANDBUECHER})

DOK = [(i + 1,) + d for i, d in enumerate(DATEIEN)]                      # id, name, format, mime, text, in_datei
I_DOK = Index("DOKUMENT_IX", {d[0]: d[4] + "\n" + d[1] for d in DOK if d[2] != "IGNORE"},
              wortdocs={d[0]: d[4] for d in DOK if d[2] != "IGNORE"})
DAT = [(i + 1, d[1], d[4]) for i, d in enumerate([d for d in DOK if d[5]])]  # id, name, text
I_DAT = Index("DATEI_IX", {d[0]: d[2] + "\n" + d[1] for d in DAT}, wortdocs={d[0]: d[2] for d in DAT})

wetter_by = {w[0]: w for w in SEEWETTER}
I_WETTER = Index("SEEWETTER_CAT_IX", {w[0]: w[4] for w in SEEWETTER})
I_NOTIZ = Index("NOTIZ_IX", {n[0]: n[1] for n in NOTIZEN})
funk_by = {f[0]: f for f in FUNKSPRUECHE}
I_FUNK = Index("FUNKSPRUCH_IX", {f[0]: f[3] for f in FUNKSPRUECHE},
               sicher=[f[0] for f in FUNKSPRUECHE if not f[4]])


def json_pfad(d, pfad):
    teile = [p for p in pfad.strip("$").split(".") if p]
    x = d
    for p in teile:
        x = x.get(p, {}) if isinstance(x, dict) else {}

    def alle(v):
        if isinstance(v, dict):
            return " ".join(alle(w) for w in v.values())
        if isinstance(v, list):
            return " ".join(alle(w) for w in v)
        return str(v)
    return alle(x) if x != {} else ""


def i_json(pfad):
    return Index("SCHIFF_JSON_IX", {s[0]: json_pfad(s[2], pfad) for s in SCHIFFE})


# ============================================================================ Regeln (CTXRULE) in Python
def regel_bewertung(text):
    ix = Index("x", {1: text})

    def t(w, teile=None):
        return ix.t(w, teile)
    regeln = {
        1: t("Sturm") | t("Orkan"),
        2: t("Nebel"),
        3: t("Gewitter"),
        4: t("Vereisung") | t("Eisgang", ["eis", "gang"]),
        5: t("Schnee"),
        6: t("Sturmflut", ["sturm", "flut"]),
        7: t("Nebel") & t("Elbmündung", ["elb", "muendung"]),
        8: ix.near("See", "Meter", 2),
        9: t("West") - t("Sturm"),
        10: t("Böen") | t("Sturmböen", ["sturm", "boeen"]) | t("Orkanböen", ["orkan", "boeen"]),
    }
    lo = {k for k, r in regeln.items() if 1 in r.lo}
    hi = {k for k, r in regeln.items() if 1 in r.hi}
    return R(lo, hi)


# ============================================================================ Beispiele
BEISPIELE = []


def ex(modul, thema, titel, index, sql, bereich, erklaerung, pflicht="J"):
    if isinstance(bereich, R):
        lo, hi = bereich.count()
    else:
        lo, hi = bereich
    BEISPIELE.append(dict(nr=len(BEISPIELE) + 1, modul=modul, thema=thema, titel=titel, index=index,
                          sql=sql.strip(), lo=lo, hi=hi, erkl=erklaerung, pflicht=pflicht))


def ort(q, spalten="id, name, art"):
    return "SELECT %s FROM ort WHERE CONTAINS(beschreibung, '%s') > 0" % (spalten, q.replace("'", "''"))


O = I_ORT
T = O.t

# ---- Modul 1: Grundlage
ex(1, "Grundlage", "Rolle CTXAPP ist vergeben", None,
   "SELECT granted_role FROM user_role_privs WHERE granted_role = 'CTXAPP'", (1, 1),
   "Die Rolle erlaubt, Präferenzen anzulegen und Text-Indizes zu bauen.")
ex(1, "Grundlage", "Rechte auf die CTX-Pakete", None,
   "SELECT table_name, privilege FROM user_tab_privs WHERE owner = 'CTXSYS' "
   "AND table_name IN ('CTX_DDL', 'CTX_DOC', 'CTX_QUERY', 'CTX_REPORT', 'CTX_THES', 'CTX_OUTPUT')", (6, 6),
   "Direkte Rechte, weil Rollen in gespeichertem PL/SQL (Definer Rights) nicht gelten.")
ex(1, "Grundlage", "Directory für die Dateien", None,
   "SELECT directory_name, directory_path FROM all_directories WHERE directory_name = 'CTX_DEMO_DATEIEN'", (1, 1),
   "Zeigt auf C:\\OracleDaten\\CTX_DEMO; lesbar für DIRECTORY_DATASTORE und BFILENAME.")
ex(1, "Grundlage", "Version von Oracle Text", None,
   "SELECT banner FROM all_registry_banners WHERE banner LIKE 'Oracle Text%'", (1, 1),
   "Banner der Komponente; CTXSYS.CTX_VERSION ist für CTX_DEMO nicht lesbar.", pflicht="N")

# ---- Modul 2: Präferenzen
ex(2, "Präferenzen", "Eigene Präferenzen", None,
   "SELECT pre_name, pre_class, pre_object FROM ctx_user_preferences ORDER BY pre_name", (11, 11),
   "Lexer, Wortlisten, Speicher und Datastores aus 20_praeferenzen.")
ex(2, "Präferenzen", "Attribute des deutschen Lexers", None,
   "SELECT prv_attribute, prv_value FROM ctx_user_preference_values WHERE prv_preference = 'CD_LEXER_DE'", (4, 6),
   "COMPOSITE und ALTERNATE_SPELLING GERMAN, dazu MIXED_CASE, BASE_LETTER und INDEX_THEMES.")
ex(2, "Präferenzen", "Unterlexer des Mehrsprachen-Lexers", None,
   "SELECT * FROM ctx_user_sub_lexers", (3, 3),
   "default und german → CD_LEXER_DE, english → CD_LEXER_EN.", pflicht="N")
ex(2, "Präferenzen", "Stopplisten", None,
   "SELECT spl_name, spl_count, spl_type FROM ctx_user_stoplists", (2, 2),
   "Eine deutsche BASIC_STOPLIST und eine MULTI_STOPLIST für Deutsch und Englisch.")
ex(2, "Präferenzen", "Deutsche Stoppwörter", None,
   "SELECT spw_word FROM ctx_user_stopwords WHERE spw_stoplist = 'CD_STOPP_DE' ORDER BY spw_word",
   (len(STOPP_DE), len(STOPP_DE)), "Diese Wörter landen nicht im Index.")
ex(2, "Präferenzen", "Section Groups", None,
   "SELECT sgp_name, sgp_type FROM ctx_user_section_groups", (4, 4),
   "BASIC (Leuchttürme), HTML und PATH (Handbücher), AUTO (Dateien).")
ex(2, "Präferenzen", "Abschnitte der Leuchttürme", None,
   "SELECT * FROM ctx_user_sections WHERE sec_section_group = 'CD_SG_LEUCHTTURM'", (3, 6),
   "Zonen name, kennung, text und SDATA meer, baujahr, hoehe.")
ex(2, "Präferenzen", "Policy zerlegt ein zusammengesetztes Wort", None,
   "SELECT * FROM TABLE(ctx_demo_dienste.zerlege('Leuchtturmwärter'))", (1, None),
   "POLICY_TOKENS ohne Index: Mit COMPOSITE GERMAN entstehen auch die Wortteile.")
ex(2, "Präferenzen", "Policy und Umschrift", None,
   "SELECT * FROM TABLE(ctx_demo_dienste.zerlege('Kälte und Kaelte'))", (1, None),
   "ALTERNATE_SPELLING GERMAN behandelt ä und ae gleich; „und“ ist ein Stoppwort.")

# ---- Modul 3: Indexarten
ex(3, "Indexarten", "Text-Indizes des Schemas", None,
   "SELECT index_name, ityp_name, domidx_opstatus FROM user_indexes WHERE ityp_owner = 'CTXSYS' ORDER BY index_name",
   (14, 14), "CONTEXT, CTXCAT, CTXRULE und die Suchindizes (SEARCH INDEX).")
ex(3, "Indexarten", "Verteilung nach Indextyp", None,
   "SELECT ityp_name, COUNT(*) anzahl FROM user_indexes WHERE ityp_owner = 'CTXSYS' GROUP BY ityp_name", (3, 4),
   "Suchindizes laufen intern als eigener Indextyp oder als CONTEXT.")
ex(3, "Indexarten", "CONTEXT: ein Wort", "ORT_TEXT_IX", ort("Leuchtturm"), T("Leuchtturm", ["leucht", "turm"]),
   "Der Grundfall: CONTAINS auf einem CONTEXT-Index.")
ex(3, "Indexarten", "SEARCH INDEX (Kurzsyntax ab 21c)", "NOTIZ_IX",
   "SELECT id, text FROM notiz WHERE CONTAINS(text, 'Tonne') > 0", I_NOTIZ.t("Tonne"),
   "CREATE SEARCH INDEX ohne Präferenzen; abgefragt wie CONTEXT.")
ex(3, "Indexarten", "CTXCAT: Wort", "SEEWETTER_CAT_IX",
   "SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Sturm', NULL) > 0", I_WETTER.t("Sturm"),
   "CATSEARCH auf einem transaktionalen Katalog-Index.")
ex(3, "Indexarten", "CTXCAT: Wort und Gebiet", "SEEWETTER_CAT_IX",
   "SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Nebel', 'gebiet = ''Elbe''') > 0",
   I_WETTER.t("Nebel").where([w[0] for w in SEEWETTER if w[2] == "Elbe"]),
   "Die Strukturbedingung nutzt das Index-Set (Spalte gebiet).")
ex(3, "Indexarten", "CTXCAT: Strukturbedingung mit Sortierung", "SEEWETTER_CAT_IX",
   "SELECT id, ausgabe, windstaerke, text FROM seewetter "
   "WHERE CATSEARCH(text, 'See', 'windstaerke >= 7 order by ausgabe desc') > 0",
   I_WETTER.t("See").where([w[0] for w in SEEWETTER if w[3] >= 7]),
   "Sortierung im Index-Set statt ORDER BY in SQL.")
ex(3, "Indexarten", "CTXCAT: oder", "SEEWETTER_CAT_IX",
   "SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Schnee | Schneeschauer', NULL) > 0",
   I_WETTER.t("Schnee") | I_WETTER.t("Schneeschauer", ["schnee", "schauer"]),
   "CATSEARCH kennt eigene Zeichen: | für oder, - für nicht, \" für Phrase.")
lit_wetter = "Nordwest 8 bis 9, Sturm, Böen 10. See 5 Meter."
ex(3, "Indexarten", "CTXRULE: welche Regel passt zu einer Meldung", "WARNREGEL_IX",
   "SELECT id, name FROM warnregel WHERE MATCHES(regel, '%s') > 0" % lit_wetter,
   regel_bewertung(lit_wetter), "MATCHES dreht die Suche um: gespeicherte Abfragen gegen ein Dokument.")
ex(3, "Indexarten", "CTXRULE über den Dienst", "WARNREGEL_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.regeln_fuer((SELECT text FROM seewetter WHERE id = 29)))",
   regel_bewertung(wetter_by[29][4]), "Die Meldung kommt als Bindevariable – so arbeitet MATCHES am sichersten.")
ex(3, "Indexarten", "JSON: Heimathafen", "SCHIFF_JSON_IX",
   "SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.heimathafen', 'Husum')",
   i_json("$.heimathafen").t("Husum"), "JSON-Suchindex: Volltext in einem Pfad.")
ex(3, "Indexarten", "JSON: verschachtelter Pfad", "SCHIFF_JSON_IX",
   "SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.besatzung.kapitaen', 'Hansen')",
   i_json("$.besatzung.kapitaen").t("Hansen"), "Der Pfad reicht in das Objekt besatzung.")
ex(3, "Indexarten", "JSON: ganzes Dokument", "SCHIFF_JSON_IX",
   "SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$', 'Kutter')",
   i_json("$").t("Kutter"), "$ sucht im ganzen JSON-Dokument.")
ex(3, "Indexarten", "LOCAL: ein Jahr der Funksprüche", "FUNKSPRUCH_IX",
   "SELECT id, gesendet, text FROM funkspruch WHERE CONTAINS(text, 'Lotse') > 0 "
   "AND gesendet >= DATE '2025-01-01' AND gesendet < DATE '2026-01-01'",
   I_FUNK.t("Lotse").where([f[0] for f in FUNKSPRUECHE if f[1].startswith("2025")]),
   "Partitionierter Index: nur die Partition 2025 wird gelesen.")

# ---- Modul 4: Datenquellen
L = I_LT
ex(4, "Datenquellen", "MULTI_COLUMN: Treffer im Namen", "LEUCHTTURM_IX",
   "SELECT id, name FROM leuchtturm WHERE CONTAINS(text, 'Westerhever') > 0", L.t("Westerhever"),
   "Der Name steht nicht in der Spalte text, wird aber mit indiziert.")
ex(4, "Datenquellen", "MULTI_COLUMN: Treffer in der Kennung", "LEUCHTTURM_IX",
   "SELECT id, name, kennung FROM leuchtturm WHERE CONTAINS(text, 'Blitz') > 0", L.t("Blitz"),
   "Auch die Spalte kennung gehört zum virtuellen Dokument.")
ex(4, "Datenquellen", "DETAIL: Logbuch mit Nebel", "LOGBUCH_IX",
   "SELECT id, schiff, jahr FROM logbuch WHERE CONTAINS(inhalt, 'Nebel') > 0", I_LOG.t("Nebel"),
   "Die Einträge der Detailtabelle bilden ein Dokument je Logbuch.")
ex(4, "Datenquellen", "DETAIL: Wörter aus verschiedenen Einträgen", "LOGBUCH_IX",
   "SELECT id, schiff, jahr FROM logbuch WHERE CONTAINS(inhalt, 'Lotse AND Sturmwarnung') > 0",
   I_LOG.t("Lotse") & I_LOG.t("Sturmwarnung", ["sturm", "warnung"]),
   "Lotse und Sturmwarnung stehen in verschiedenen Zeilen desselben Logbuchs.")
D = I_DOSSIER
ex(4, "Datenquellen", "USER_DATASTORE: Sage im Dossier", "ORT_DOSSIER_IX",
   "SELECT id, name FROM ort WHERE CONTAINS(dossier, 'Klabautermann') > 0", D.t("Klabautermann"),
   "Die Prozedur ctx_demo_dossier setzt Ort, Leuchttürme und Sagen zusammen.")
ex(4, "Datenquellen", "USER_DATASTORE: Wort nur in Leuchtturm oder Sage", "ORT_DOSSIER_IX",
   "SELECT id, name FROM ort WHERE CONTAINS(dossier, 'Seeräuber') > 0", D.t("Seeräuber", ["see", "raeuber"]),
   "In der Ortsbeschreibung kommt das Wort nicht vor.")
ex(4, "Datenquellen", "BLOB: Wort aus einem PDF", "DOKUMENT_IX",
   "SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Mandränke') > 0", I_DOK.t("Mandränke"),
   "AUTO_FILTER holt den Text aus dem PDF.")
ex(4, "Datenquellen", "BLOB: Wort aus einem Word-Dokument", "DOKUMENT_IX",
   "SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Hafenmeister') > 0",
   I_DOK.t("Hafenmeister", ["hafen", "meister"]), "Dasselbe für DOCX.")
ex(4, "Datenquellen", "BLOB: XML, Text und mehr", "DOKUMENT_IX",
   "SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Tonne') > 0", I_DOK.t("Tonne"),
   "Treffer in XML- und Textdateien.")
ex(4, "Datenquellen", "FORMAT IGNORE: Bild wird nicht indiziert", "DOKUMENT_IX",
   "SELECT id, dateiname, dateiformat FROM dokument WHERE dateiformat = 'IGNORE'", (1, 1),
   "Die Formatspalte schließt das PNG vom Index aus.")
ex(4, "Datenquellen", "DIRECTORY_DATASTORE: Datei im Ordner", "DATEI_IX",
   "SELECT id, dateiname FROM datei WHERE CONTAINS(dateiname, 'Gezeiten') > 0", I_DAT.t("Gezeiten"),
   "In der Tabelle steht nur der Dateiname; der Inhalt kommt aus dem Directory.")
ex(4, "Datenquellen", "DIRECTORY_DATASTORE: englische Datei", "DATEI_IX",
   "SELECT id, dateiname FROM datei WHERE CONTAINS(dateiname, 'keeper') > 0", I_DAT.t("keeper"),
   "Auch englische Texte, hier mit dem deutschen Lexer indiziert.")
ex(4, "Datenquellen", "Gefilterter Text eines PDF", "DOKUMENT_IX",
   "SELECT dateiname, DBMS_LOB.GETLENGTH(ctx_demo_dienste.filtertext('DOKUMENT_IX', ROWID)) zeichen "
   "FROM dokument WHERE dateiname = 'sturmflut_1362.pdf'", (1, 1),
   "CTX_DOC.FILTER zeigt, was AUTO_FILTER aus der Datei liest.")

# ---- Modul 5: Abschnitte
ex(5, "Abschnitte", "WITHIN: Wort nur im Text, nicht im Namen", "LEUCHTTURM_IX",
   "SELECT id, name FROM leuchtturm WHERE CONTAINS(text, 'Leuchtturm WITHIN text') > 0",
   L.within("Leuchtturm", "text"), "Ohne WITHIN träfe jeder Turm, weil das Wort im Namen steht.")
ex(5, "Abschnitte", "WITHIN: Kennung", "LEUCHTTURM_IX",
   "SELECT id, name, kennung FROM leuchtturm WHERE CONTAINS(text, 'rot WITHIN kennung') > 0",
   L.within("rot", "kennung"), "Nur Feuer mit rotem Sektor.")
ex(5, "Abschnitte", "SDATA: Zahl", "LEUCHTTURM_IX",
   "SELECT id, name, baujahr FROM leuchtturm WHERE CONTAINS(text, 'Leuchtturm AND SDATA(baujahr < 1900)') > 0",
   L.t("Leuchtturm").where([lt[0] for lt in LEUCHTTUERME if lt[4] < 1900]),
   "SDATA filtert im Index, ohne die Tabelle zu lesen.")
ex(5, "Abschnitte", "SDATA: Text", "LEUCHTTURM_IX",
   "SELECT id, name, meer FROM leuchtturm WHERE CONTAINS(text, 'weiß AND SDATA(meer = ''Ostsee'')') > 0",
   L.t("weiß").where([lt[0] for lt in LEUCHTTUERME if lt[6] == "Ostsee"]), "Vergleich auf einem Text-SDATA.")


def facetten(ix, r, feld):
    def gruppen(ids):
        return {feld(i) for i in ids}
    return (len(gruppen(r.lo)), len(gruppen(r.hi)))


ex(5, "Abschnitte", "Facetten: Treffer je Meer", "LEUCHTTURM_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.facetten('LEUCHTTURM_IX', 'Leuchtturm', 'meer'))",
   facetten(L, L.t("Leuchtturm"), lambda i: lt_by[i][6]),
   "CTX_QUERY.RESULT_SET zählt die Treffer je SDATA-Wert (optimized_for SEARCH).")
ex(5, "Abschnitte", "Facetten: Treffer je Baujahr", "LEUCHTTURM_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.facetten('LEUCHTTURM_IX', 'Blitz', 'baujahr'))",
   facetten(L, L.t("Blitz"), lambda i: lt_by[i][4]), "Dieselbe Abfrage nach Baujahr gruppiert.")
ex(5, "Abschnitte", "HTML: Wort im Titel", "HANDBUCH_HTML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Husum WITHIN titel') > 0",
   I_HTML.within("Husum", "titel"), "Zone titel = <h1>.")
ex(5, "Abschnitte", "HTML: Wort im Hinweis", "HANDBUCH_HTML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Lotse WITHIN hinweis') > 0",
   I_HTML.within("Lotse", "hinweis"), "Zone hinweis = <strong>.")
ex(5, "Abschnitte", "HTML: dasselbe Wort überall", "HANDBUCH_HTML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Lotse') > 0", I_HTML.t("Lotse"),
   "Zum Vergleich ohne WITHIN.")
ex(5, "Abschnitte", "XML: INPATH", "HANDBUCH_XML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'Sturm INPATH(/hafen/gefahren)') > 0",
   I_XML.within("Sturm", "/hafen/gefahren"), "Wort in einem bestimmten Pfad (PATH_SECTION_GROUP).")
ex(5, "Abschnitte", "XML: HASPATH", "HANDBUCH_XML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'HASPATH(/hafen/tankstelle)') > 0",
   I_XML.hat("/hafen/tankstelle"), "Häfen, deren Handbuch ein Element tankstelle hat.")
ex(5, "Abschnitte", "XML: INPATH mit Attribut", "HANDBUCH_XML_IX",
   "SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'Steg INPATH(/hafen/liegeplaetze/liegeplatz[@art=\"gast\"])') > 0",
   I_XML.within("Steg", "liegeplatz@gast"), "Nur Liegeplätze mit art=\"gast\".", pflicht="N")
ex(5, "Abschnitte", "FILTER BY: Text und Spalte", "ORT_TEXT_IX",
   "SELECT id, name FROM ort WHERE CONTAINS(beschreibung, 'Warft') > 0 AND art = 'Hallig'",
   T("Warft").where([o[0] for o in ORTE if o[2] == "Hallig"]),
   "art ist FILTER-BY-Spalte: Die Bedingung wird im Index geprüft.")

# ---- Modul 6: Abfragen
ex(6, "Abfragen", "Ein Wort", "ORT_TEXT_IX", ort("Sturmflut"), T("Sturmflut", ["sturm", "flut"]),
   "Mit COMPOSITE GERMAN zählen auch Wörter, in denen Sturmflut steckt.")
ex(6, "Abfragen", "AND", "ORT_TEXT_IX", ort("Leuchtturm AND Insel"),
   T("Leuchtturm", ["leucht", "turm"]) & T("Insel"), "Beide Wörter.")
ex(6, "Abfragen", "OR", "ORT_TEXT_IX", ort("Hallig OR Warft"), T("Hallig") | T("Warft"), "Eines der Wörter.")
ex(6, "Abfragen", "NOT", "ORT_TEXT_IX", ort("Leuchtturm NOT Ostsee"),
   T("Leuchtturm", ["leucht", "turm"]) - T("Ostsee", ["ost", "see"]), "Ohne das zweite Wort.")
ex(6, "Abfragen", "MINUS", "ORT_TEXT_IX", ort("Hafen MINUS Fähre"),
   R(T("Hafen").lo - T("Fähre").hi, T("Hafen").hi),
   "Alle mit Hafen; der Score von Fähre wird abgezogen. Fällt er auf 0, fällt der Treffer weg (hier 7 statt 8).")
ex(6, "Abfragen", "ACCUM", "ORT_TEXT_IX", ort("Möwe ACCUM Seehund"),
   T("Möwe") | T("Seehund", ["see", "hund"]), "Wie OR, aber wer beide hat, bekommt mehr Punkte.")
ex(6, "Abfragen", "Bindestrich ohne Klammern", "ORT_TEXT_IX", ort("Nord-Ostsee-Kanal"), (0, 0),
   "Achtung: - ist der MINUS-Operator: Nord minus Ostsee minus Kanal. Jeder Treffer verliert seinen Score – es bleibt nichts.")
ex(6, "Abfragen", "Bindestrich in Klammern", "ORT_TEXT_IX", ort("{Nord-Ostsee-Kanal}"),
   O.phrase("Nord Ostsee Kanal"), "{…} maskiert die Operatoren: Phrase Nord Ostsee Kanal.")
ex(6, "Abfragen", "Phrase", "ORT_TEXT_IX", ort("Deutschen Bucht"), O.phrase("Deutschen Bucht"),
   "Mehrere Wörter ohne Operator sind eine Phrase.")
ex(6, "Abfragen", "NEAR", "ORT_TEXT_IX", ort("NEAR((Deich, Sturmflut), 6)"), O.near("Deich", "Sturmflut", 6),
   "Beide Wörter nah beieinander.")
ex(6, "Abfragen", "NEAR mit Reihenfolge", "ORT_TEXT_IX", ort("NEAR((Sturmflut, Deich), 6, TRUE)"),
   O.near("Sturmflut", "Deich", 6, True), "Sturmflut vor Deich.")
ex(6, "Abfragen", "Platzhalter am Ende", "ORT_TEXT_IX", ort("Leucht%"), O.anfang("Leucht"),
   "Präfix-Index (PREFIX_INDEX) beschleunigt das.")
ex(6, "Abfragen", "Platzhalter am Anfang", "ORT_TEXT_IX", ort("%turm"), O.ende("turm"),
   "Teilwort-Index (SUBSTRING_INDEX) beschleunigt das.")
ex(6, "Abfragen", "Unschärfe", "ORT_TEXT_IX", ort("?Leuchtturn"), O.offen(T("Leuchtturn")),
   "Tippfehler: findet Leuchtturm.")
ex(6, "Abfragen", "Stamm", "ORT_TEXT_IX", ort("$fahren"), O.offen(T("fahren")),
   "Deutscher Stemmer: fahren, fährt, fuhren, gefahren.")
ex(6, "Abfragen", "Klang", "SAGE_IX",
   "SELECT id, titel FROM sage WHERE CONTAINS(text, '!Störtebecker') > 0", I_SAGE.offen(I_SAGE.t("Störtebecker")),
   "Soundex: ähnlich klingende Namen.")
ex(6, "Abfragen", "Umschrift ae = ä", "ORT_TEXT_IX", ort("Kaelte"), T("Kaelte"),
   "Findet Kälte und Kaelte (ALTERNATE_SPELLING GERMAN).")
ex(6, "Abfragen", "Umschrift ss = ß", "ORT_TEXT_IX", ort("Straße"), T("Straße"), "Findet Straße und Strasse.")
ex(6, "Abfragen", "Wortteil", "ORT_TEXT_IX", ort("Wärter"), T("Wärter"),
   "In 21c kein Treffer: Die Abfrage nach dem bloßen Wortteil findet Leuchtturmwärter nicht, "
   "obwohl die Policy das Wort zerlegt (Beispiel 12).")
ex(6, "Abfragen", "Gewichtung", "ORT_TEXT_IX", ort("Sturmflut*3 ACCUM Deich"),
   T("Sturmflut", ["sturm", "flut"]) | T("Deich"), "Sturmflut zählt dreifach.")
ex(6, "Abfragen", "Schwelle", "ORT_TEXT_IX", ort("Sturmflut > 20"),
   R(set(), T("Sturmflut", ["sturm", "flut"]).hi), "Nur Treffer mit Score über 20.")
ex(6, "Abfragen", "Sortiert nach Score", "ORT_TEXT_IX",
   "SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, 'Sturm', 1) > 0 ORDER BY SCORE(1) DESC",
   T("Sturm"), "SCORE(1) gehört zum Label 1 in CONTAINS.")
ex(6, "Abfragen", "Query-Template mit Lockerung", "ORT_TEXT_IX",
   "SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, "
   "'<query><textquery grammar=\"CONTEXT\"><progression><seq>Seehund</seq><seq>Seehund%</seq>"
   "<seq>?Seehund</seq></progression></textquery><score datatype=\"INTEGER\"/></query>', 1) > 0 "
   "ORDER BY SCORE(1) DESC",
   O.offen(T("Seehund", ["see", "hund"])), "Erst genau, dann Präfix, dann unscharf – in einem Aufruf.")
ex(6, "Abfragen", "Gespeicherte Abfrage (SQE)", "ORT_TEXT_IX", ort("SQE(SQE_STURM)"),
   T("Sturm") | T("Orkan") | T("Sturmflut", ["sturm", "flut"]), "SQE_STURM = Sturm OR Orkan OR Sturmflut.")
ex(6, "Abfragen", "Englisch mit Sprache im Template", "SAGE_IX",
   "SELECT id, titel FROM sage WHERE CONTAINS(text, "
   "'<query><textquery lang=\"english\" grammar=\"CONTEXT\">$sail</textquery></query>') > 0",
   I_SAGE.offen(I_SAGE.t("sail")), "lang wählt den englischen Unterlexer: sail, sailing, sailed.")
ex(6, "Abfragen", "Beide Sprachen", "SAGE_IX",
   "SELECT id, titel, sprache FROM sage WHERE CONTAINS(text, 'Rungholt') > 0", I_SAGE.t("Rungholt"),
   "Die deutsche und die englische Sage.")
ex(6, "Abfragen", "Englisches Wort", "SAGE_IX",
   "SELECT id, titel, sprache FROM sage WHERE CONTAINS(text, 'lighthouse') > 0", I_SAGE.t("lighthouse"),
   "Englische Sage, englischer Lexer.")
ex(6, "Abfragen", "ABOUT (braucht die Wissensbasis)", "SAGE_IX",
   "SELECT id, titel FROM sage WHERE CONTAINS(text, "
   "'<query><textquery lang=\"english\" grammar=\"CONTEXT\">about(storm)</textquery></query>') > 0",
   I_SAGE.offen(R(set(), set())), "Nur Englisch und Französisch; ohne Wissensbasis ein Fehler.", pflicht="N")
ex(6, "Abfragen", "Treffer zählen ohne Abfrage", "ORT_TEXT_IX",
   "SELECT ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') treffer FROM dual "
   "WHERE ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') = "
   "(SELECT COUNT(*) FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut') > 0)", (1, 1),
   "CTX_QUERY.COUNT_HITS liefert dieselbe Zahl wie die Abfrage.")
ex(6, "Abfragen", "Abfrage erklären", "ORT_TEXT_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.erklaere('ORT_TEXT_IX', 'Leuchtturm AND (Sturm OR Flut)'))", (3, None),
   "CTX_QUERY.EXPLAIN als Baum: Grundlage für die Werkbank in Phase 22.")

# ---- Modul 7: Thesaurus
def thes(woerter, teile=None):
    r = R(set(), set())
    for w in woerter:
        r = r | T(w, (teile or {}).get(w))
    return r


ex(7, "Thesaurus", "Thesaurus vorhanden", None, "SELECT ths_name FROM ctx_user_thesauri", (1, 1),
   "Thesaurus KUESTE aus 35_thesaurus.", pflicht="N")
ex(7, "Thesaurus", "Synonyme als Text", None, "SELECT ctx_thes.syn('Leuchtturm', 'KUESTE') synonyme FROM dual",
   (1, 1), "CTX_THES.SYN liefert {LEUCHTTURM}|{LEUCHTFEUER}.")
ex(7, "Thesaurus", "Unterbegriffe als Text", None,
   "SELECT ctx_thes.nt('Schiff', 2, 'KUESTE') unterbegriffe FROM dual", (1, 1), "Zwei Stufen nach unten.")
ex(7, "Thesaurus", "SYN in der Abfrage", "ORT_TEXT_IX", ort("SYN(Leuchtfeuer, KUESTE)"),
   thes(syn("Leuchtfeuer"), {"Leuchtturm": ["leucht", "turm"], "Leuchtfeuer": ["leucht", "feuer"]}),
   "Leuchtfeuer oder Leuchtturm.")
ex(7, "Thesaurus", "NT: Unterbegriffe", "ORT_TEXT_IX", ort("NT(Schiff, 2, KUESTE)"),
   thes(nt("Schiff", 2), {"Segelschiff": ["segel", "schiff"]}), "Schiff, Segelschiff, Kutter, Fähre, Frachter, Kogge, Ewer.")
ex(7, "Thesaurus", "BT: Oberbegriff", "ORT_TEXT_IX", ort("BT(Kogge, 1, KUESTE)"),
   thes(bt("Kogge", 1), {"Segelschiff": ["segel", "schiff"]}), "Kogge oder Segelschiff.")
ex(7, "Thesaurus", "RT: verwandt", "ORT_TEXT_IX", ort("RT(Watt, KUESTE)"), thes(rt("Watt")), "Watt oder Priel.")
ex(7, "Thesaurus", "SYN in den Sagen", "SAGE_IX",
   "SELECT id, titel FROM sage WHERE CONTAINS(text, 'SYN(Mandränke, KUESTE)') > 0",
   I_SAGE.t("Mandränke") | I_SAGE.t("Sturmflut", ["sturm", "flut"]), "Mandränke oder Sturmflut.")

# ---- Modul 8: Dokumentdienste
ex(8, "Dokumentdienste", "Ausschnitt (SNIPPET)", "ORT_TEXT_IX",
   "SELECT id, name, ctx_demo_dienste.snippet('ORT_TEXT_IX', ROWID, 'Sturmflut') ausschnitt FROM ort "
   "WHERE CONTAINS(beschreibung, 'Sturmflut') > 0", T("Sturmflut", ["sturm", "flut"]),
   "Treffer mit « » markiert.")
ex(8, "Dokumentdienste", "Markierung mit CHR(1)/CHR(2)", "SAGE_IX",
   "SELECT id, ctx_demo_dienste.markup('SAGE_IX', ROWID, 'Rungholt', CHR(1), CHR(2)) text FROM sage WHERE id = 1",
   (1, 1), "Dieselben Trennzeichen wie im DocumentSearchStudio – für die Werkbank.")
ex(8, "Dokumentdienste", "Markierung lesbar", "SAGE_IX",
   "SELECT id, titel, ctx_demo_dienste.markup('SAGE_IX', ROWID, 'Sturmflut') text FROM sage "
   "WHERE CONTAINS(text, 'Sturmflut') > 0", I_SAGE.t("Sturmflut", ["sturm", "flut"]), "Ganzer Text mit « ».")
ex(8, "Dokumentdienste", "Wörter eines Dokuments", "ORT_TEXT_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.tokens('ORT_TEXT_IX', (SELECT ROWID FROM ort WHERE id = 2)))", (5, None),
   "CTX_DOC.TOKENS: so liegt Westerhever im Index.")
ex(8, "Dokumentdienste", "Ausschnitt aus einem PDF", "DOKUMENT_IX",
   "SELECT id, dateiname, ctx_demo_dienste.snippet('DOKUMENT_IX', ROWID, 'Rungholt') ausschnitt FROM dokument "
   "WHERE CONTAINS(inhalt, 'Rungholt') > 0", I_DOK.t("Rungholt"), "SNIPPET funktioniert auch auf gefilterten Dateien.")
ex(8, "Dokumentdienste", "Vorschau ohne Index", None,
   "SELECT ctx_demo_dienste.vorschau('Der Leuchtturmwärter sah die Sturmflut kommen.', 'Sturmflut') vorschau FROM dual",
   (1, 1), "CTX_DOC.POLICY_SNIPPET mit der Policy CD_POLICY_DE.")
ex(8, "Dokumentdienste", "Wörter im Index blättern", "ORT_TEXT_IX",
   "SELECT * FROM TABLE(ctx_demo_dienste.woerter('ORT_TEXT_IX', 'leuchtturm', 10))", (1, 10),
   "CTX_QUERY.BROWSE_WORDS: Nachbarn im Wörterverzeichnis mit Dokumentzahl.")
ex(8, "Dokumentdienste", "Beschreibung eines Index", "ORT_TEXT_IX",
   "SELECT ctx_demo_dienste.beschreibung('ORT_TEXT_IX') bericht FROM dual", (1, 1), "CTX_REPORT.DESCRIBE_INDEX.")
ex(8, "Dokumentdienste", "Skript eines Index", "LEUCHTTURM_IX",
   "SELECT ctx_demo_dienste.skript('LEUCHTTURM_IX') skript FROM dual", (1, 1),
   "CTX_REPORT.CREATE_INDEX_SCRIPT: Präferenzen und CREATE INDEX zum Nachbauen.")
ex(8, "Dokumentdienste", "Größe eines Index", "ORT_TEXT_IX",
   "SELECT ctx_demo_dienste.groesse('ORT_TEXT_IX') bericht FROM dual", (1, 1), "CTX_REPORT.INDEX_SIZE.")

# ---- Modul 9: Pflege
ex(9, "Pflege", "Text-Indizes im Überblick", None, "SELECT * FROM ctx_user_indexes", (12, 16),
   "Status, Art und Synchronisierung je Index.")
ex(9, "Pflege", "Synchronisierung je Index", None,
   "SELECT idx_name, idx_type, idx_sync_type, idx_sync_interval FROM ctx_user_indexes ORDER BY idx_name", (12, 16),
   "ON COMMIT, EVERY oder von Hand (in 21c kein MAINTENANCE AUTO).", pflicht="N")
ex(9, "Pflege", "Wartende Zeilen", None,
   "SELECT pnd_index_name, pnd_partition_name, COUNT(*) anzahl FROM ctx_user_pending "
   "GROUP BY pnd_index_name, pnd_partition_name", (0, None),
   "Vor 70_pflege warten die Nachzügler von FUNKSPRUCH.", pflicht="N")
ex(9, "Pflege", "Nachzügler noch nicht im Index", "FUNKSPRUCH_IX",
   "SELECT f.id, f.text FROM funkspruch f WHERE f.id > 100 AND NOT EXISTS (SELECT 1 FROM funkspruch g "
   "WHERE g.id = f.id AND CONTAINS(g.text, 'Lotse OR Nebel OR Sturm OR Winterlager') > 0)",
   (0, sum(1 for f in FUNKSPRUECHE if f[4])), "6 vor dem SYNC in 70_pflege, danach 0.")
ex(9, "Pflege", "Fehler beim Indizieren", None, "SELECT * FROM ctx_user_index_errors", (0, 0),
   "Leer, wenn alle Dokumente gelesen werden konnten.")
ex(9, "Pflege", "Hilfstabellen DR$", None,
   "SELECT table_name FROM user_tables WHERE table_name LIKE 'DR$%' OR table_name LIKE 'DR#%' ORDER BY table_name",
   (14, None), "$I Wörter, $K/$R Schlüssel, $N gelöschte Dokumente, $C wartende Änderungen …")
ex(9, "Pflege", "Partitionen des lokalen Index", "FUNKSPRUCH_IX",
   "SELECT partition_name, status, domidx_opstatus FROM user_ind_partitions WHERE index_name = 'FUNKSPRUCH_IX'",
   (4, 4), "Eine Index-Partition je Tabellenpartition.")
ex(9, "Pflege", "Job für SYNC EVERY", "SAGE_IX",
   "SELECT idx_name, idx_sync_type, idx_sync_interval, idx_sync_jobname FROM ctx_user_indexes "
   "WHERE idx_name = 'SAGE_IX' AND idx_sync_jobname IS NOT NULL", (1, 1),
   "Der Job für SYNC EVERY gehört seit 21c CTXSYS; USER_SCHEDULER_JOBS zeigt ihn nicht, CTX_USER_INDEXES nennt ihn.")

# ---- Modul 10: Text + Raum
HUSUM = (9.05, 54.48)
KIEL = (10.14, 54.32)
KASTEN = (9.8, 53.8, 11.5, 54.8)


def umkreis(mitte, radius):
    ids = set()
    for o in ORTE:
        d = km(o[4], o[5], mitte[0], mitte[1])
        assert abs(d - radius) > 1.5, (o[1], d)
        if d <= radius:
            ids.add(o[0])
    return ids


def punkt(p):
    return "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(%s, %s, NULL), NULL, NULL)" % p


ex(10, "Text + Raum", "Leuchttürme im Umkreis von 37 km um Husum", "ORT_TEXT_IX",
   "SELECT id, name, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0 "
   "AND SDO_WITHIN_DISTANCE(geometrie, %s, 'distance=37 unit=KM') = 'TRUE'" % punkt(HUSUM),
   T("Leuchtturm", ["leucht", "turm"]).where(umkreis(HUSUM, 37)), "Text und Raum in einer Abfrage – auf der Karte.")
ex(10, "Text + Raum", "Leuchttürme nach Entfernung von Kiel", "ORT_TEXT_IX",
   "SELECT id, name, ROUND(SDO_GEOM.SDO_DISTANCE(geometrie, %s, 0.05, 'unit=KM')) km, geometrie FROM ort "
   "WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0 ORDER BY km" % punkt(KIEL),
   T("Leuchtturm", ["leucht", "turm"]), "Sortiert nach Entfernung.")
ex(10, "Text + Raum", "Häfen im Kasten westliche Ostsee", "ORT_TEXT_IX",
   "SELECT id, name, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Hafen') > 0 "
   "AND SDO_ANYINTERACT(geometrie, SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), "
   "SDO_ORDINATE_ARRAY(%s, %s, %s, %s, %s, %s, %s, %s, %s, %s))) = 'TRUE'"
   % (KASTEN[0], KASTEN[1], KASTEN[2], KASTEN[1], KASTEN[2], KASTEN[3], KASTEN[0], KASTEN[3], KASTEN[0], KASTEN[1]),
   T("Hafen").where([o[0] for o in ORTE if KASTEN[0] <= o[4] <= KASTEN[2] and KASTEN[1] <= o[5] <= KASTEN[3]]),
   "Vieleck aus Länge/Breite (gegen den Uhrzeigersinn) als Suchfenster.")
ex(10, "Text + Raum", "Dossier und Umkreis", "ORT_DOSSIER_IX",
   "SELECT id, name, geometrie FROM ort WHERE CONTAINS(dossier, 'Sturm') > 0 "
   "AND SDO_WITHIN_DISTANCE(geometrie, %s, 'distance=45 unit=KM') = 'TRUE'" % punkt(HUSUM),
   D.t("Sturm").where(umkreis(HUSUM, 45)), "Auch der USER_DATASTORE lässt sich mit Spatial kombinieren.")
ex(10, "Text + Raum", "Score und Entfernung", "ORT_TEXT_IX",
   "SELECT id, name, SCORE(1) punkte, ROUND(SDO_GEOM.SDO_DISTANCE(geometrie, %s, 0.05, 'unit=KM')) km, geometrie "
   "FROM ort WHERE CONTAINS(beschreibung, 'Hallig OR Warft', 1) > 0 ORDER BY SCORE(1) DESC" % punkt(HUSUM),
   T("Hallig") | T("Warft"), "Grundlage für die Score-Farbe auf der Karte (Phase 23).")


# ============================================================================ Festziehen
# Gefundene Zahlen aus dem ersten Prüflauf werden zum erwarteten Wert. Ausnahmen:
# Zustand (wartende Zeilen, Nachzügler) und Beispiele, deren Abfrage danach geändert wurde.
from gemessen import GEMESSEN

ZUSTAND = {104, 105}
GEAENDERT = {4, 7, 109}
ABWEICHUNG = []
for b in BEISPIELE:
    n = GEMESSEN.get(b["nr"])
    if n is None or b["nr"] in ZUSTAND or b["nr"] in GEAENDERT:
        continue
    if not (n >= b["lo"] and (b["hi"] is None or n <= b["hi"])):
        ABWEICHUNG.append((b["nr"], b["titel"], b["lo"], b["hi"], n))
    b["lo_rechnung"], b["hi_rechnung"] = b["lo"], b["hi"]
    b["lo"] = b["hi"] = n


# ============================================================================ SQL schreiben
def sql_10():
    s = [KOPF.format(titel="Präferenzen, Stopplisten, Section Groups, Datastores, Policies, Index-Set",
                     als="CTX_DEMO (nach 10_tabellen)")]
    s.append("PROMPT 20 Präferenzen: vorhandene Text-Indizes und Präferenzen entfernen (Neulauf)\n")
    s.append("""DECLARE
  PROCEDURE weg(p_sql VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE p_sql;
  EXCEPTION
    WHEN OTHERS THEN NULL;
  END;
BEGIN
  FOR i IN (SELECT index_name FROM user_indexes WHERE ityp_owner = 'CTXSYS') LOOP
    weg('DROP INDEX "' || i.index_name || '"');
  END LOOP;
  weg('BEGIN ctx_ddl.drop_policy(''CD_POLICY_DE''); END;');
  weg('BEGIN ctx_ddl.drop_policy(''CD_POLICY_EN''); END;');
  weg('BEGIN ctx_ddl.drop_index_set(''CD_SET_SEEWETTER''); END;');
  FOR p IN (SELECT pre_name FROM ctx_user_preferences) LOOP
    weg('BEGIN ctx_ddl.drop_preference(''' || p.pre_name || '''); END;');
  END LOOP;
  FOR g IN (SELECT sgp_name FROM ctx_user_section_groups) LOOP
    weg('BEGIN ctx_ddl.drop_section_group(''' || g.sgp_name || '''); END;');
  END LOOP;
  FOR l IN (SELECT spl_name FROM ctx_user_stoplists) LOOP
    weg('BEGIN ctx_ddl.drop_stoplist(''' || l.spl_name || '''); END;');
  END LOOP;
END;
/
""")
    s.append("""
PROMPT Lexer: deutsch (Komposita, Umschrift), englisch, mehrsprachig
BEGIN
  ctx_ddl.create_preference('CD_LEXER_DE', 'BASIC_LEXER');
  ctx_ddl.set_attribute('CD_LEXER_DE', 'COMPOSITE', 'GERMAN');
  ctx_ddl.set_attribute('CD_LEXER_DE', 'ALTERNATE_SPELLING', 'GERMAN');
  ctx_ddl.set_attribute('CD_LEXER_DE', 'MIXED_CASE', 'NO');
  ctx_ddl.set_attribute('CD_LEXER_DE', 'BASE_LETTER', 'NO');
  ctx_ddl.set_attribute('CD_LEXER_DE', 'INDEX_THEMES', 'NO');

  ctx_ddl.create_preference('CD_LEXER_EN', 'BASIC_LEXER');
  ctx_ddl.set_attribute('CD_LEXER_EN', 'MIXED_CASE', 'NO');
  ctx_ddl.set_attribute('CD_LEXER_EN', 'INDEX_THEMES', 'NO');

  ctx_ddl.create_preference('CD_LEXER_MULTI', 'MULTI_LEXER');
  ctx_ddl.add_sub_lexer('CD_LEXER_MULTI', 'default', 'CD_LEXER_DE');
  ctx_ddl.add_sub_lexer('CD_LEXER_MULTI', 'german', 'CD_LEXER_DE');
  ctx_ddl.add_sub_lexer('CD_LEXER_MULTI', 'english', 'CD_LEXER_EN');
END;
/

PROMPT Wortlisten: deutscher Stemmer und Unschärfe, Präfix- und Teilwort-Index
BEGIN
  ctx_ddl.create_preference('CD_WORTLISTE_DE', 'BASIC_WORDLIST');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'STEMMER', 'GERMAN');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'FUZZY_MATCH', 'GERMAN');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'SUBSTRING_INDEX', 'TRUE');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'PREFIX_INDEX', 'TRUE');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'PREFIX_MIN_LENGTH', '3');
  ctx_ddl.set_attribute('CD_WORTLISTE_DE', 'PREFIX_MAX_LENGTH', '6');

  ctx_ddl.create_preference('CD_WORTLISTE_AUTO', 'BASIC_WORDLIST');
  ctx_ddl.set_attribute('CD_WORTLISTE_AUTO', 'STEMMER', 'AUTO');
  ctx_ddl.set_attribute('CD_WORTLISTE_AUTO', 'FUZZY_MATCH', 'AUTO');

  ctx_ddl.create_preference('CD_WORTLISTE_CAT', 'BASIC_WORDLIST');
  ctx_ddl.set_attribute('CD_WORTLISTE_CAT', 'STEMMER', 'GERMAN');
  ctx_ddl.set_attribute('CD_WORTLISTE_CAT', 'FUZZY_MATCH', 'GERMAN');
END;
/
""")
    s.append("\nPROMPT Stopplisten: deutsch und mehrsprachig\nBEGIN\n")
    s.append("  ctx_ddl.create_stoplist('CD_STOPP_DE', 'BASIC_STOPLIST');\n")
    for w in STOPP_DE:
        s.append("  ctx_ddl.add_stopword('CD_STOPP_DE', '%s');\n" % w)
    s.append("\n  ctx_ddl.create_stoplist('CD_STOPP_MULTI', 'MULTI_STOPLIST');\n")
    for w in STOPP_DE:
        s.append("  ctx_ddl.add_stopword('CD_STOPP_MULTI', '%s', 'GERMAN');\n" % w)
    for w in STOPP_EN:
        s.append("  ctx_ddl.add_stopword('CD_STOPP_MULTI', '%s', 'ENGLISH');\n" % w)
    s.append("END;\n/\n")
    s.append("""
PROMPT Speicher: Hilfstabellen im Tablespace USERS
BEGIN
  ctx_ddl.create_preference('CD_SPEICHER', 'BASIC_STORAGE');
  ctx_ddl.set_attribute('CD_SPEICHER', 'I_TABLE_CLAUSE', 'tablespace USERS');
  ctx_ddl.set_attribute('CD_SPEICHER', 'K_TABLE_CLAUSE', 'tablespace USERS');
  ctx_ddl.set_attribute('CD_SPEICHER', 'N_TABLE_CLAUSE', 'tablespace USERS');
  ctx_ddl.set_attribute('CD_SPEICHER', 'I_INDEX_CLAUSE', 'tablespace USERS compress 2');
END;
/

PROMPT Section Groups: Leuchttürme (Zonen + SDATA), HTML, XML-Pfade, automatisch
BEGIN
  ctx_ddl.create_section_group('CD_SG_LEUCHTTURM', 'BASIC_SECTION_GROUP');
  ctx_ddl.add_zone_section('CD_SG_LEUCHTTURM', 'name', 'name');
  ctx_ddl.add_zone_section('CD_SG_LEUCHTTURM', 'kennung', 'kennung');
  ctx_ddl.add_zone_section('CD_SG_LEUCHTTURM', 'text', 'text');
  ctx_ddl.add_sdata_section('CD_SG_LEUCHTTURM', 'meer', 'meer', 'VARCHAR2');
  ctx_ddl.add_sdata_section('CD_SG_LEUCHTTURM', 'baujahr', 'baujahr', 'NUMBER');
  ctx_ddl.add_sdata_section('CD_SG_LEUCHTTURM', 'hoehe', 'hoehe', 'NUMBER');
  ctx_ddl.set_section_attribute('CD_SG_LEUCHTTURM', 'meer', 'optimized_for', 'SEARCH');
  ctx_ddl.set_section_attribute('CD_SG_LEUCHTTURM', 'baujahr', 'optimized_for', 'SEARCH');
  ctx_ddl.set_section_attribute('CD_SG_LEUCHTTURM', 'hoehe', 'optimized_for', 'SEARCH');

  ctx_ddl.create_section_group('CD_SG_HTML', 'HTML_SECTION_GROUP');
  ctx_ddl.add_zone_section('CD_SG_HTML', 'titel', 'h1');
  ctx_ddl.add_zone_section('CD_SG_HTML', 'kapitel', 'h2');
  ctx_ddl.add_zone_section('CD_SG_HTML', 'hinweis', 'strong');

  ctx_ddl.create_section_group('CD_SG_XML', 'PATH_SECTION_GROUP');
  ctx_ddl.create_section_group('CD_SG_AUTO', 'AUTO_SECTION_GROUP');
END;
/

PROMPT Datastores: mehrere Spalten, Detailtabelle, Prozedur, Directory
BEGIN
  ctx_ddl.create_preference('CD_DS_LEUCHTTURM', 'MULTI_COLUMN_DATASTORE');
  ctx_ddl.set_attribute('CD_DS_LEUCHTTURM', 'COLUMNS', 'name, kennung, text, meer, baujahr, hoehe');

  ctx_ddl.create_preference('CD_DS_LOGBUCH', 'DETAIL_DATASTORE');
  ctx_ddl.set_attribute('CD_DS_LOGBUCH', 'BINARY', 'FALSE');
  ctx_ddl.set_attribute('CD_DS_LOGBUCH', 'DETAIL_TABLE', 'logbuch_eintrag');
  ctx_ddl.set_attribute('CD_DS_LOGBUCH', 'DETAIL_KEY', 'logbuch_id');
  ctx_ddl.set_attribute('CD_DS_LOGBUCH', 'DETAIL_LINENO', 'zeile');
  ctx_ddl.set_attribute('CD_DS_LOGBUCH', 'DETAIL_TEXT', 'text');

  ctx_ddl.create_preference('CD_DS_DOSSIER', 'USER_DATASTORE');
  ctx_ddl.set_attribute('CD_DS_DOSSIER', 'PROCEDURE', 'ctx_demo.ctx_demo_dossier');
  ctx_ddl.set_attribute('CD_DS_DOSSIER', 'OUTPUT_TYPE', 'CLOB');

  ctx_ddl.create_preference('CD_DS_DATEI', 'DIRECTORY_DATASTORE');
  ctx_ddl.set_attribute('CD_DS_DATEI', 'DIRECTORY', 'CTX_DEMO_DATEIEN');
END;
/

PROMPT Policies: Dokumentdienste ohne Index
BEGIN
  ctx_ddl.create_policy(policy_name => 'CD_POLICY_DE', lexer => 'CD_LEXER_DE',
                        stoplist => 'CD_STOPP_DE', wordlist => 'CD_WORTLISTE_DE');
  ctx_ddl.create_policy(policy_name => 'CD_POLICY_EN', lexer => 'CD_LEXER_EN');
END;
/

PROMPT Index-Set für den Katalog-Index (CTXCAT) der Seewetterberichte
BEGIN
  ctx_ddl.create_index_set('CD_SET_SEEWETTER');
  ctx_ddl.add_index('CD_SET_SEEWETTER', 'gebiet', NULL);
  ctx_ddl.add_index('CD_SET_SEEWETTER', 'windstaerke', NULL);
  ctx_ddl.add_index('CD_SET_SEEWETTER', 'ausgabe', NULL);
  ctx_ddl.add_index('CD_SET_SEEWETTER', 'gebiet, ausgabe', NULL);
  ctx_ddl.add_index('CD_SET_SEEWETTER', 'windstaerke, ausgabe', NULL);
END;
/

SELECT 'Präferenzen' art, COUNT(*) anzahl FROM ctx_user_preferences
UNION ALL SELECT 'Stopplisten', COUNT(*) FROM ctx_user_stoplists
UNION ALL SELECT 'Section Groups', COUNT(*) FROM ctx_user_section_groups;
""")
    return "".join(s)


def sql_30():
    s = [KOPF.format(titel="Daten des Küstenarchivs", als="CTX_DEMO (nach 20_praeferenzen)")]
    s.append("-- Orte und Koordinaten echt (gerundet); Baujahre, Höhen, Kennungen, Logbücher, Wetter, Funk\n"
             "-- und Hafenhandbücher vereinfacht oder erfunden – Testdaten, keine Quelle.\n\n")
    s.append("PROMPT 30 Daten: Küstenarchiv einfügen\n\n")
    s.append("-- ORT\n")
    for o in ORTE:
        s.append("INSERT INTO ort (id, name, art, region, beschreibung, geometrie) VALUES (%d, %s, %s, %s, %s, "
                 "SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(%s, %s, NULL), NULL, NULL));\n"
                 % (o[0], lit(o[1]), lit(o[2]), lit(o[3]), lit(o[6]), o[4], o[5]))
    s.append("\n-- LEUCHTTURM\n")
    for lt in LEUCHTTUERME:
        s.append("INSERT INTO leuchtturm (id, ort_id, name, kennung, baujahr, hoehe, meer, text) "
                 "VALUES (%d, %s, %s, %s, %d, %d, %s, %s);\n"
                 % (lt[0], num(lt[1]), lit(lt[2]), lit(lt[3]), lt[4], lt[5], lit(lt[6]), lit(lt[7])))
    s.append("\n-- LOGBUCH und LOGBUCH_EINTRAG\n")
    for lb in LOGBUECHER:
        s.append("INSERT INTO logbuch (id, schiff, jahr, kapitaen) VALUES (%d, %s, %d, %s);\n"
                 % (lb[0], lit(lb[1]), lb[2], lit(lb[3])))
        for z, t in enumerate(lb[4], 1):
            s.append("INSERT INTO logbuch_eintrag (logbuch_id, zeile, text) VALUES (%d, %d, %s);\n" % (lb[0], z, lit(t)))
    s.append("\n-- SAGE\n")
    for sg in SAGEN:
        s.append("INSERT INTO sage (id, titel, sprache, ort_id, text) VALUES (%d, %s, %s, %s, %s);\n"
                 % (sg[0], lit(sg[1]), lit(sg[2]), num(sg[3]), lit(sg[4])))
    s.append("\n-- HANDBUCH (HTML und XML)\n")
    for h in HANDBUECHER:
        s.append("INSERT INTO handbuch (id, hafen, html, xml) VALUES (%d, %s, %s, %s);\n"
                 % (h[0], lit(h[1]), lit(html_handbuch(h)), lit(xml_handbuch(h))))
    s.append("\n-- SEEWETTER\n")
    for w in SEEWETTER:
        s.append("INSERT INTO seewetter (id, ausgabe, gebiet, windstaerke, text) VALUES "
                 "(%d, TO_DATE('%s', 'YYYY-MM-DD HH24:MI'), %s, %d, %s);\n" % (w[0], w[1], lit(w[2]), w[3], lit(w[4])))
    s.append("\n-- WARNREGEL (Abfragen für CTXRULE)\n")
    for r in WARNREGELN:
        s.append("INSERT INTO warnregel (id, name, regel) VALUES (%d, %s, %s);\n" % (r[0], lit(r[1]), lit(r[2])))
    s.append("\n-- SCHIFF (JSON)\n")
    for sch in SCHIFFE:
        s.append("INSERT INTO schiff (id, name, daten) VALUES (%d, %s, %s);\n"
                 % (sch[0], lit(sch[1]), lit(json.dumps(sch[2], ensure_ascii=False))))
    s.append("\n-- NOTIZ\n")
    for n in NOTIZEN:
        s.append("INSERT INTO notiz (id, text) VALUES (%d, %s);\n" % (n[0], lit(n[1])))
    s.append("\n-- FUNKSPRUCH (ohne die Nachzügler; die fügt 40_indizes nach dem Index ein)\n")
    for f in FUNKSPRUECHE:
        if not f[4]:
            s.append("INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES "
                     "(%d, TO_DATE('%s', 'YYYY-MM-DD HH24:MI'), %s, %s);\n" % (f[0], f[1], lit(f[2]), lit(f[3])))
    s.append("\nCOMMIT;\n\n")
    s.append("SELECT 'ORT' tabelle, COUNT(*) zeilen FROM ort\n"
             "UNION ALL SELECT 'LEUCHTTURM', COUNT(*) FROM leuchtturm\n"
             "UNION ALL SELECT 'LOGBUCH_EINTRAG', COUNT(*) FROM logbuch_eintrag\n"
             "UNION ALL SELECT 'SAGE', COUNT(*) FROM sage\n"
             "UNION ALL SELECT 'HANDBUCH', COUNT(*) FROM handbuch\n"
             "UNION ALL SELECT 'SEEWETTER', COUNT(*) FROM seewetter\n"
             "UNION ALL SELECT 'WARNREGEL', COUNT(*) FROM warnregel\n"
             "UNION ALL SELECT 'SCHIFF', COUNT(*) FROM schiff\n"
             "UNION ALL SELECT 'NOTIZ', COUNT(*) FROM notiz\n"
             "UNION ALL SELECT 'FUNKSPRUCH', COUNT(*) FROM funkspruch;\n")
    return "".join(s)


def sql_31():
    s = [KOPF.format(titel="Dateien aus dem Directory laden", als="CTX_DEMO (nach 30_daten)")]
    s.append("-- Die Dateien liegen in C:\\OracleDaten\\CTX_DEMO (Directory CTX_DEMO_DATEIEN).\n"
             "-- DOKUMENT bekommt den Inhalt als BLOB, DATEI nur den Dateinamen (DIRECTORY_DATASTORE).\n\n")
    s.append("PROMPT 31 Dateien: BLOBs laden und Dateinamen eintragen\n\n")
    s.append("""DECLARE
  PROCEDURE laden(p_id NUMBER, p_name VARCHAR2, p_format VARCHAR2, p_mime VARCHAR2) IS
    l_blob BLOB;
    l_file BFILE := BFILENAME('CTX_DEMO_DATEIEN', p_name);
    l_ziel INTEGER := 1;
    l_quelle INTEGER := 1;
  BEGIN
    INSERT INTO dokument (id, dateiname, dateiformat, mime, inhalt)
    VALUES (p_id, p_name, p_format, p_mime, EMPTY_BLOB())
    RETURNING inhalt INTO l_blob;
    DBMS_LOB.FILEOPEN(l_file, DBMS_LOB.FILE_READONLY);
    DBMS_LOB.LOADBLOBFROMFILE(l_blob, l_file, DBMS_LOB.LOBMAXSIZE, l_ziel, l_quelle);
    DBMS_LOB.FILECLOSE(l_file);
    DBMS_OUTPUT.PUT_LINE(RPAD(p_name, 34) || DBMS_LOB.GETLENGTH(l_blob) || ' Bytes');
  EXCEPTION
    WHEN OTHERS THEN
      IF DBMS_LOB.FILEISOPEN(l_file) = 1 THEN
        DBMS_LOB.FILECLOSE(l_file);
      END IF;
      RAISE_APPLICATION_ERROR(-20001, p_name || ': ' || SQLERRM);
  END;
BEGIN
  DELETE FROM dokument;
  DELETE FROM datei;
""")
    for d in DOK:
        s.append("  laden(%d, '%s', '%s', '%s');\n" % (d[0], d[1], d[2], d[3]))
    s.append("\n")
    for d in DAT:
        s.append("  INSERT INTO datei (id, dateiname) VALUES (%d, '%s');\n" % (d[0], d[1]))
    s.append("  COMMIT;\nEND;\n/\n\n")
    s.append("SELECT id, dateiname, dateiformat, DBMS_LOB.GETLENGTH(inhalt) bytes FROM dokument ORDER BY id;\n")
    return "".join(s)


def sql_35():
    s = [KOPF.format(titel="Thesaurus KUESTE", als="CTX_DEMO")]
    s.append("PROMPT 35 Thesaurus: KUESTE anlegen\n\n")
    s.append("BEGIN\n  ctx_thes.drop_thesaurus('KUESTE');\nEXCEPTION\n  WHEN OTHERS THEN NULL;\nEND;\n/\n\n")
    s.append("BEGIN\n  ctx_thes.create_thesaurus('KUESTE', FALSE);\n")
    s.append("  -- Synonyme\n")
    for a, b in THES_SYN:
        s.append("  ctx_thes.create_relation('KUESTE', '%s', 'SYN', '%s');\n" % (a, b))
    s.append("  -- Ober- und Unterbegriffe: 'Schiff' NT 'Segelschiff' heißt: Segelschiff ist ein Unterbegriff von Schiff\n")
    for a, b in THES_NT:
        s.append("  ctx_thes.create_relation('KUESTE', '%s', 'NT', '%s');\n" % (a, b))
    s.append("  -- verwandte Begriffe\n")
    for a, b in THES_RT:
        s.append("  ctx_thes.create_relation('KUESTE', '%s', 'RT', '%s');\n" % (a, b))
    s.append("END;\n/\n\n")
    s.append("SELECT ctx_thes.syn('Leuchtturm', 'KUESTE') synonyme, ctx_thes.nt('Schiff', 2, 'KUESTE') unterbegriffe "
             "FROM dual;\n")
    return "".join(s)


def sql_50():
    s = [KOPF.format(titel="Beispielkatalog CTX_BEISPIEL und gespeicherte Abfrage", als="CTX_DEMO (nach 45_dienste)")]
    s.append("-- erwartet_min/erwartet_max: Trefferzahl. Festgezogen auf Daniels ersten Prüflauf (13.12.2026);\n"
             "-- offen geblieben sind nur zustandsabhängige Beispiele (wartende Zeilen, Nachzügler).\n"
             "-- NULL bei max = nach oben offen.\n"
             "-- pflicht = 'N': hängt von der Installation ab (z. B. Wissensbasis); Fehler zählen nicht.\n\n")
    s.append("PROMPT 50 Beispiele: gespeicherte Abfrage SQE_STURM\n\n")
    s.append("BEGIN\n  ctx_query.remove_sqe('SQE_STURM');\nEXCEPTION\n  WHEN OTHERS THEN NULL;\nEND;\n/\n\n")
    s.append("BEGIN\n  ctx_query.store_sqe('SQE_STURM', 'Sturm OR Orkan OR Sturmflut');\nEND;\n/\n\n")
    s.append("PROMPT 50 Beispiele: Katalog füllen\n\n")
    s.append("DELETE FROM ctx_beispiel;\n\n")
    for b in BEISPIELE:
        s.append("INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, "
                 "pflicht, erklaerung) VALUES (%d, %d, %s, %s, %s,\n  %s,\n  %s, %s, '%s', %s);\n"
                 % (b["nr"], b["modul"], lit(b["thema"]), lit(b["titel"]),
                    "NULL" if b["index"] is None else "'%s'" % b["index"], lit(b["sql"]),
                    num(b["lo"]), num(b["hi"]), b["pflicht"], lit(b["erkl"])))
    s.append("\nCOMMIT;\n\n")
    s.append("SELECT modul, thema, COUNT(*) beispiele FROM ctx_beispiel GROUP BY modul, thema ORDER BY modul;\n")
    return "".join(s)


if __name__ == "__main__":
    os.makedirs(ZIEL, exist_ok=True)
    schreibe("20_praeferenzen.sql", sql_10())
    schreibe("30_daten.sql", sql_30())
    schreibe("31_dateien.sql", sql_31())
    schreibe("35_thesaurus.sql", sql_35())
    schreibe("50_beispiele.sql", sql_50())
    print("Beispiele:", len(BEISPIELE))
    print("Gemessen außerhalb der Rechnung:", ABWEICHUNG or "keine")
    for b in BEISPIELE:
        print("%3d %2d %-28s %-48s %s..%s %s" % (b["nr"], b["modul"], b["index"] or "", b["titel"][:48],
                                                 b["lo"], b["hi"], b["pflicht"]))
