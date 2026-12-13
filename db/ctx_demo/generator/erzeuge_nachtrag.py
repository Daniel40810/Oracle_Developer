# -*- coding: utf-8 -*-
"""Erzeugt die Skripte 80, 83 und 85 des CTX_DEMO-Nachtrags (Phase 27): Meldungen,
Entitäten-Policies und Beispiele 115 ff. Prüft die eigenen Entitäten-Regeln gegen die Texte.

Aufruf: python3 erzeuge_nachtrag.py <zielordner>
"""
import os
import re
import sys

from bewerte import Index, R
from kueste import LEUCHTTUERME
from nachtrag import (KATEGORIEN, MELDUNGEN, MELDUNGEN_EN, REGELN_DE, UNSICHER, STOPP_EN, STOPP_DE, umschrift)
from erzeuge import lit, num, KOPF

ZIEL = sys.argv[1] if len(sys.argv) > 1 else "out"
ERSTES = 115
KOPF27 = KOPF.replace("Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py",
                      "Oracle_Developer, Phase 27 (Nachtrag). Erzeugt von erzeuge_nachtrag.py")


def schreibe(name, text):
    with open(os.path.join(ZIEL, name), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


# ============================================================================ Entitäten in Python nachrechnen
STOPP_PAARE = {(umschrift(n), t.upper()) for n, t, _ in STOPP_DE if n is not None}


def entitaeten_de(text):
    """Fundstellen der eigenen Regeln: Liste (regel, typ, text). Wie CTX_DEMO_LERNEN.ENTITAETEN: Regeln auf der
    Umschrift, erste Klammer, Stopp-Entitäten (in Umschrift) raus, der Fund aus dem Original."""
    out = []
    u = umschrift(text)
    assert len(u) == len(text)
    for rid, typ, ausdruck, _ in REGELN_DE:
        for m in re.finditer(ausdruck, u):
            if (m.group(1), typ.upper()) in STOPP_PAARE:
                continue
            out.append((rid, typ.upper(), text[m.start(1):m.end(1)]))
    return out


def zaehle_de(texte):
    """(sicher, höchstens): sicher ohne die Regeln, deren Treffer vom Satzerkenner abhängen."""
    alle = [e for t in texte for e in entitaeten_de(t)]
    sicher = [e for e in alle if e[0] not in UNSICHER]
    return len(sicher), len(alle), alle


# Selbstprüfung der Regeln an den Leuchtturm-Kennungen: jede deutsche Kennung muss passen
# („Kein Feuer mehr“ bei den beiden Türmen ohne Licht: keine Entität)
for lt in LEUCHTTUERME:
    gef = [e for e in entitaeten_de(lt[3]) if e[1] == "LEUCHTFEUER_KENNUNG"]
    if lt[3] == "Kein Feuer mehr":
        assert not gef, (lt[2], gef)
    else:
        assert len(gef) == 1 and gef[0][2] == lt[3], (lt[2], lt[3], gef)

I_MELDUNG = Index("MELDUNG_IX", {m[0]: m[3] for m in MELDUNGEN})

# ============================================================================ Beispiele
BEISPIELE = []


def ex(modul, thema, titel, index, sql, bereich, erklaerung, pflicht="J"):
    if isinstance(bereich, R):
        lo, hi = bereich.count()
    else:
        lo, hi = bereich
    BEISPIELE.append(dict(nr=ERSTES + len(BEISPIELE), modul=modul, thema=thema, titel=titel, index=index,
                          sql=sql.strip(), lo=lo, hi=hi, erkl=erklaerung, pflicht=pflicht))


def esc(s):
    return s.replace("'", "''")


TEST = [m for m in MELDUNGEN if m[2] == "TEST"]
TRAIN = [m for m in MELDUNGEN if m[2] == "TRAIN"]
assert len(TEST) == 24 and len(TRAIN) == 144 and len(MELDUNGEN) == 168
# drei Viertel der Prüfmeldungen
RICHTUNG = (len(TEST) * 3 + 3) // 4

# ---- Modul 11: Klassifikation
K = "Klassifikation"
ex(11, K, "Rechte auf CTX_CLS und CTX_ENTITY", None,
   "SELECT table_name, privilege FROM user_tab_privs WHERE owner = 'CTXSYS' AND table_name IN ('CTX_CLS', 'CTX_ENTITY')",
   (2, 2), "Direkt vergeben (05_rechte_nachtrag), weil das Paket CTX_DEMO_LERNEN mit den Rechten des Besitzers läuft.")
ex(11, K, "Kategorien", None, "SELECT id, name, beschreibung FROM kategorie ORDER BY id", (6, 6),
   "Sechs Kategorien; die Trainingsmeldungen sind ihnen in MELDUNG_KATEGORIE zugeordnet.")
ex(11, K, "Trainingsmeldungen je Kategorie", None,
   "SELECT k.name, COUNT(*) anzahl FROM meldung_kategorie mk JOIN kategorie k ON k.id = mk.kategorie_id "
   "GROUP BY k.name ORDER BY k.name", (6, 6), "Je Kategorie %d Meldungen zum Lernen." % (len(TRAIN) // 6))
ex(11, K, "Prüfmeldungen (nicht im Training)", None,
   "SELECT id, kategorie_soll, text FROM meldung WHERE teil = 'TEST' ORDER BY id", (len(TEST), len(TEST)),
   "Je Kategorie 4 Meldungen, die das Training nicht sieht – an ihnen misst sich das Ergebnis.")
ex(11, K, "Kontext-Index der Meldungen", "MELDUNG_IX",
   "SELECT id, text FROM meldung WHERE CONTAINS(text, 'Lotse') > 0", I_MELDUNG.t("Lotse", ["lotse"]),
   "TRAIN und CLUSTERING lesen die Wörter aus diesem Index (deutscher Lexer, Stoppliste).")
ex(11, K, "Regeln des Entscheidungsbaums", None,
   "SELECT k.name, r.abfrage, r.konfidenz FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id "
   "ORDER BY k.name, r.konfidenz DESC", (6, None),
   "RULE_CLASSIFIER schreibt lesbare Abfragen: & heißt UND, ~ heißt NICHT; dazu die Konfidenz in Prozent.")
ex(11, K, "Jede Kategorie hat Regeln", None,
   "SELECT DISTINCT kategorie_id FROM klasse_regel", (6, 6),
   "Fehlt eine Kategorie, fanden sich für sie keine Wörter über der Schwelle (THRESHOLD in CD_KLASSE_REGEL).")
ex(11, K, "Neue Meldung einordnen (Regeln)", "KLASSE_REGEL_IX",
   "SELECT DISTINCT k.name FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id "
   "WHERE MATCHES(r.abfrage, 'Der Wetterdienst warnt vor Sturm und Nebel in der Nordsee') > 0", (1, None),
   "MATCHES prüft das Dokument gegen alle gespeicherten Regeln – umgekehrt wie CONTAINS.")
ex(11, K, "SVM-Regeln (binär)", None,
   "SELECT cat_id, type, DBMS_LOB.GETLENGTH(rule) bytes FROM klasse_svm ORDER BY cat_id, type", (1, None),
   "SVM_CLASSIFIER speichert seine Regeln als BLOB; lesen kann man sie nicht, nur anwenden.")
ex(11, K, "Neue Meldung einordnen (SVM, mit Score)", "KLASSE_SVM_IX",
   "SELECT cat_id, MATCH_SCORE(1) score FROM klasse_svm "
   "WHERE MATCHES(rule, 'Die Fähre nach Föhr ist ausgebucht, Fahrgäste warten am Anleger', 1) > 0 "
   "ORDER BY score DESC", (1, None),
   "Der CTXRULE-Index mit CLASSIFIER cd_klasse_svm liefert je Kategorie einen Score.")
ex(11, K, "Beide Verfahren nebeneinander", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.klassifiziere('Krabbenkutter melden guten Fang, die Fischauktion beginnt früh'))",
   (1, None), "Je Verfahren die passenden Kategorien mit Wert (Regeln: Konfidenz, SVM: Score).")
# Der Entscheidungsbaum blieb auch mit 24 Lernmeldungen je Kategorie bei 9 von 24 (gemessen 13.12.2026):
# Gegenbeispiel zu SVM, Erwartung ab dem gemessenen Stand.
REGEL_GEMESSEN = 9
ex(11, K, "Prüfmeldungen: Regeln richtig", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.pruefe('REGEL')) WHERE richtig = 'J'", (REGEL_GEMESSEN, len(TEST)),
   "Gegenbeispiel zu SVM: Der Entscheidungsbaum hängt jede Regel an ein einzelnes Wort (für Fähre {ABFAHRTEN}, "
   "{STUNDE}, {TAG} statt {FÄHRE}; für Verkehr {FAHRT}, das auch in Überfahrt steckt). Lesbar, aber bei wenigen "
   "kurzen Texten unsicher – gemessen 9 von 24, SVM 24 von 24.")
ex(11, K, "Prüfmeldungen: SVM richtig", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.pruefe('SVM')) WHERE richtig = 'J'", (RICHTUNG, len(TEST)),
   "Richtung: mindestens drei Viertel der Prüfmeldungen landen in ihrer Kategorie.")
ex(11, K, "Prüfmeldungen im Vergleich", None,
   "SELECT r.meldung_id, r.soll, r.ist regel, s.ist svm, r.text FROM TABLE(ctx_demo_lernen.pruefe('REGEL')) r "
   "JOIN TABLE(ctx_demo_lernen.pruefe('SVM')) s ON s.meldung_id = r.meldung_id ORDER BY r.meldung_id",
   (len(TEST), len(TEST)), "Soll und Ergebnis beider Verfahren je Prüfmeldung.")

# ---- Modul 12: Clustering
C = "Clustering"
ex(12, C, "Gruppen mit Beschreibung", None,
   "SELECT clusterid, label, descript, quality_score, parent FROM cluster_gruppe ORDER BY clusterid", (2, None),
   "CTX_CLS.CLUSTERING legt die Tabelle selbst an: Bezeichnung, Beschreibung (Wörter), Güte, Elterngruppe.")
ex(12, C, "Höchstens acht Blattgruppen", None,
   "SELECT DISTINCT clusterid FROM cluster_dok WHERE clusterid > 0", (2, 8),
   "CLUSTER_NUM = 8 in CD_CLUSTER begrenzt die Zahl der Blattgruppen.")
ex(12, C, "Jede Meldung zugeordnet", None,
   "SELECT docid FROM cluster_dok GROUP BY docid", (len(MELDUNGEN), len(MELDUNGEN)),
   "Alle %d Meldungen; eine Gruppe -1 heißt „Sonstiges“." % len(MELDUNGEN))
ex(12, C, "Gruppen gegen Kategorien", None,
   "SELECT d.clusterid, k.name, COUNT(*) anzahl FROM cluster_dok d JOIN meldung m ON m.id = d.docid "
   "JOIN kategorie k ON k.id = m.kategorie_soll GROUP BY d.clusterid, k.name ORDER BY d.clusterid, anzahl DESC",
   (6, None), "Clustering kennt die Kategorien nicht – hier sieht man, wie gut seine Gruppen zu ihnen passen.")
ex(12, C, "Meldungen einer Gruppe", None,
   "SELECT m.id, m.text, d.score FROM cluster_dok d JOIN meldung m ON m.id = d.docid "
   "WHERE d.clusterid = (SELECT MIN(clusterid) FROM cluster_dok WHERE clusterid > 0) ORDER BY d.score DESC",
   (1, None), "Score: wie nah eine Meldung ihrer Gruppe ist.")
ex(12, C, "Sonstiges (Gruppe -1)", None,
   "SELECT docid FROM cluster_dok WHERE clusterid = -1", (0, None),
   "Meldungen, die keiner Gruppe recht passen.")

# ---- Modul 13: Entitäten
E = "Entitäten"
ex(13, E, "Extraktions-Policies", None,
   "SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name", (2, 2),
   "CD_ENTITAETEN_EN mit Oracles Regeln und Wörterbuch, CD_ENTITAETEN_DE nur mit eigenen Regeln.")
ex(13, E, "Eigene Regeln", None,
   "SELECT erl_rule_id, erl_type, erl_status, erl_comments FROM ctx_user_extract_rules "
   "WHERE erl_policy_name = 'CD_ENTITAETEN_DE' ORDER BY erl_rule_id", (len(REGELN_DE), len(REGELN_DE)),
   "Reguläre Ausdrücke; die erste Klammer wird zur Entität. Gelten erst nach CTX_ENTITY.COMPILE.")
ex(13, E, "Stopp-Entitäten", None,
   "SELECT ese_policy_name, ese_name, ese_type, ese_status FROM ctx_user_extract_stop_entities",
   (len(STOPP_EN) + len(STOPP_DE), len(STOPP_EN) + len(STOPP_DE)),
   "Blenden einen Namen, einen Typ oder ein Paar aus beidem aus.")
ex(13, E, "Englisch: alle Entitäten", None,
   "SELECT m.id, e.typ, e.text, e.quelle FROM meldung_en m, "
   "TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e ORDER BY m.id, e.stelle", (10, None),
   "EXTRACT kennt nur Englisch: Personen, Städte, Länder, Firmen, Datum, Uhrzeit, E-Mail, Web …")
ex(13, E, "Englisch: Typen", None,
   "SELECT e.typ, COUNT(*) anzahl FROM meldung_en m, "
   "TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e GROUP BY e.typ ORDER BY anzahl DESC", (4, None),
   "Die Typnamen kommen in Großbuchstaben zurück.")
ex(13, E, "Englisch: Personen", None,
   "SELECT m.id, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e "
   "WHERE e.typ = 'PERSON_NAME'", (1, None),
   "Oracle erkennt eine Person am Titel („Professor Maria Weber“). Namen hinter einer Berufsbezeichnung "
   "(„Captain John Miller“, „Harbour master Peter Hansen“) erkennt das Wörterbuch nicht, nur den Beruf "
   "(PERSON_JOBTITLE).")
ex(13, E, "Englisch: E-Mail und Web", None,
   "SELECT m.id, e.typ, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e "
   "WHERE e.typ IN ('EMAIL_ADDRESS', 'URL')", (2, None),
   "Zwei E-Mail-Adressen; www.example.org erkennt das Wörterbuch nicht als Web-Adresse.")
ex(13, E, "Englisch: nur Städte (Typliste)", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', "
   "'The ferry from Copenhagen to Oslo stopped in Kiel.', 'city'))", (1, None),
   "Die Typliste grenzt EXTRACT auf die genannten Typen ein.")
ex(13, E, "Stopp-Entität: keine Wochentage", None,
   "SELECT m.id, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e "
   "WHERE e.typ = 'DAY'", (0, 0), "Monday und Friday stehen in den Meldungen, die Stopp-Entität blendet den Typ aus.")

lt_lo, lt_hi, _ = zaehle_de([lt[3] for lt in LEUCHTTUERME])
ex(13, E, "Deutsch: Kennungen der Leuchttürme", None,
   "SELECT l.name, e.typ, e.text FROM leuchtturm l, "
   "TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', l.kennung)) e ORDER BY l.id", (lt_lo, lt_hi),
   "Eigene Regel für Kennungen wie „Blitz weiß 10 s“ – Oracles Regeln kennen keine Leuchtfeuer. Die Regel "
   "steht in Umschrift („weis“), weil EXTRACT nach ß den Leerraum verschluckt.")
m_lo, m_hi, m_alle = zaehle_de([m[3] for m in MELDUNGEN])
typen = sorted({e[1] for e in m_alle})
typen_sicher = sorted({e[1] for e in m_alle if e[0] not in UNSICHER})
ex(13, E, "Deutsch: Typen in den Meldungen", None,
   "SELECT e.typ, COUNT(*) anzahl FROM meldung m, "
   "TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e GROUP BY e.typ", (len(typen_sicher), len(typen)),
   "Kennung, Koordinate, Datum, Schiffsname.")
ex(13, E, "Deutsch: alle Fundstellen", None,
   "SELECT m.id, e.typ, e.text FROM meldung m, "
   "TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e ORDER BY m.id, e.stelle", (m_lo, m_hi),
   "Ohne die ausgeschriebenen Daten („3. Dezember 2026“) – die findet EXTRACT nicht (Beispiel „Grenze: Datum mit "
   "Monatsnamen“).")
schiffe = [e for e in m_alle if e[1] == "SCHIFFSNAME"]
ex(13, E, "Deutsch: Schiffsnamen", None,
   "SELECT m.id, e.text FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e "
   "WHERE e.typ = 'SCHIFFSNAME'", (len(schiffe), len(schiffe)),
   "MS, FK, Kutter, Fähre, Seenotkreuzer, Tonnenleger vor einem großgeschriebenen Namen; "
   "„Kutter Möwe“ ist Stopp-Entität (in Umschrift „Kutter Mowe“).")
# Die Koordinate steht nicht am Satzende: „…'E.“ findet EXTRACT nicht (Beispiel „Grenze: Koordinate vor dem Satzpunkt“)
SATZ = "Am 13.12.2026 passierte MS Albatros das Feuer Fl(3) W 10s bei 54°11'N 007°53'E auf Ostkurs."
s_lo, s_hi, _ = zaehle_de([SATZ])
ex(13, E, "Deutsch: ein Satz, vier Typen", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', '%s'))" % esc(SATZ), (s_lo, s_hi),
   "Datum, Schiffsname, Kennung und Koordinate in einem Satz.")
ex(13, E, "Rohes Ergebnis als XML", None,
   "SELECT ctx_demo_lernen.entitaeten_xml('CD_ENTITAETEN_EN', 'Captain John Miller arrived in Hamburg on Monday.') xml "
   "FROM dual", (1, 1), "So liefert CTX_ENTITY.EXTRACT: <entities><entity offset … length … source …>.")
ex(13, E, "Umschrift vor EXTRACT", None,
   "SELECT ctx_demo_lernen.umschrift('Fähre Uthlande vor Föhr, Position 54°10,5''N, Kennung Blitz weiß 10 s') "
   "umschrift FROM dual", (1, 1),
   "Nach ä, ö, ü, ß oder ° verschluckt EXTRACT den folgenden Leerraum. Darum schreibt CTX_DEMO_LERNEN den Text "
   "vorher Zeichen für Zeichen um (gleiche Länge) und holt den Fund aus dem Original zurück.")

# Grenzen, gemessen im dritten Prüflauf (13.12.2026): Die Regeln passen, EXTRACT findet trotzdem nichts.
GRENZE_PUNKT = "Der Havarist liegt bei 54°11'N 007°53'E."
assert [e for e in entitaeten_de(GRENZE_PUNKT) if e[1] == "KOORDINATE"], "Regel muss in Python passen"
ex(13, E, "Grenze: Koordinate vor dem Satzpunkt", None,
   "SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', '%s'))" % esc(GRENZE_PUNKT), (0, 0),
   "Die Regel passt, EXTRACT findet trotzdem nichts, wenn der Satzpunkt direkt folgt („…'E.“); mit Komma oder "
   "einem Wort danach schon. Vermutlich liest EXTRACT „E.“ als Abkürzung. Gemessen 13.12.2026.")
MONATS_IDS = sorted({m[0] for m in MELDUNGEN for e in entitaeten_de(m[3]) if e[0] == 5})
assert len(MONATS_IDS) == 2, MONATS_IDS
ex(13, E, "Grenze: Datum mit Monatsnamen", None,
   "SELECT m.id, e.typ, e.text FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e "
   "WHERE m.id IN (%s) AND e.typ = 'DATUM'" % ", ".join(str(i) for i in MONATS_IDS), (0, 0),
   "Regel 5 passt auf „15. Mai 2026“ und „3. Dezember 2026“, EXTRACT findet sie nicht. Vermutlich hält der "
   "Satzerkenner „15.“ für ein Satzende, und eine Regel gilt nur innerhalb eines Satzes. Gemessen 13.12.2026.")

# ============================================================================ Festziehen
# Gezählte Ergebnisse aus dem dritten Prüflauf werden zum erwarteten Wert (wie in Phase 20). Was das Training
# lernt (Regeln, SVM-Zeilen, Gruppen, Treffer der Verfahren), behält seine Untergrenze; ebenso die Richtung.
from gemessen import GEMESSEN_NACHTRAG

GELERNT = {120, 122, 123, 124, 125, 126, 127, 129, 130, 132, 133, 134}
GEAENDERT_NACHTRAG = {148}
ABWEICHUNG = []
for b in BEISPIELE:
    n = GEMESSEN_NACHTRAG.get(b["nr"])
    if n is None or b["nr"] in GELERNT or b["nr"] in GEAENDERT_NACHTRAG:
        continue
    if not (n >= b["lo"] and (b["hi"] is None or n <= b["hi"])):
        ABWEICHUNG.append((b["nr"], b["titel"], b["lo"], b["hi"], n))
    b["lo"] = b["hi"] = n
assert not ABWEICHUNG, ABWEICHUNG

# Beispiele aus Phase 20, deren Zahl der Nachtrag erhöht (Präferenzen, Indizes, Hilfstabellen)
AENDERUNGEN = [
    (5, 15, "Mit dem Nachtrag (Module 11–13) 15: dazu CD_KLASSE_REGEL, CD_KLASSE_SVM, CD_KLASSE_FILTER, CD_CLUSTER."),
    (14, 17, "Mit dem Nachtrag 17: dazu MELDUNG_IX, KLASSE_REGEL_IX, KLASSE_SVM_IX."),
    (102, 21, "Mit dem Nachtrag 21: drei Text-Indizes mehr und zwei Extraktions-Policies "
              "(CTX_USER_INDEXES führt Policies mit, Status NO_INDEX)."),
    (103, 21, "Mit dem Nachtrag 21: drei Text-Indizes mehr und zwei Extraktions-Policies "
              "(CTX_USER_INDEXES führt Policies mit, Status NO_INDEX)."),
    (107, None, "Mit dem Nachtrag mehr: Hilfstabellen der drei neuen Indizes."),
]


# ============================================================================ SQL schreiben
def sql_80():
    s = [KOPF27.format(titel="Nachtrag: Meldungen mit Kategorien, englische Meldungen, MELDUNG_IX",
                       als="CTX_DEMO (nach 05_rechte_nachtrag)")]
    s.append("-- Neulauf: löscht die Tabellen des Nachtrags samt Index und Daten. Danach 81 bis 85 neu.\n\n")
    s.append("PROMPT 80 Meldungen: vorhandene Tabellen entfernen (Neulauf)\n\n")
    s.append("DECLARE\n  PROCEDURE weg(p_tabelle VARCHAR2) IS\n  BEGIN\n"
             "    EXECUTE IMMEDIATE 'DROP TABLE ' || p_tabelle || ' CASCADE CONSTRAINTS PURGE';\n"
             "  EXCEPTION\n    WHEN OTHERS THEN\n      IF SQLCODE != -942 THEN\n        RAISE;\n      END IF;\n  END;\n"
             "BEGIN\n  weg('meldung_kategorie');\n  weg('meldung');\n  weg('meldung_en');\n  weg('kategorie');\nEND;\n/\n\n")
    s.append("PROMPT 80 Meldungen: Tabellen\n\n")
    s.append("CREATE TABLE kategorie (\n"
             "  id            NUMBER(2)      PRIMARY KEY,\n"
             "  name          VARCHAR2(40)   NOT NULL,\n"
             "  beschreibung  VARCHAR2(400)\n);\n"
             "COMMENT ON TABLE kategorie IS 'Kategorien der Meldungen (Klassifikation, CTX_CLS)';\n\n")
    s.append("CREATE TABLE meldung (\n"
             "  id              NUMBER(4)       PRIMARY KEY,\n"
             "  kategorie_soll  NUMBER(2)       NOT NULL REFERENCES kategorie,\n"
             "  teil            VARCHAR2(5)     NOT NULL CHECK (teil IN ('TRAIN', 'TEST')),\n"
             "  text            VARCHAR2(1000)  NOT NULL\n);\n"
             "COMMENT ON TABLE meldung IS 'Kurzmeldungen von der Küste (erfunden): Trainings- und Prüfteil';\n"
             "COMMENT ON COLUMN meldung.kategorie_soll IS 'Richtige Kategorie; für TEST nur zum Vergleich, nicht im Training';\n"
             "COMMENT ON COLUMN meldung.teil IS 'TRAIN: in MELDUNG_KATEGORIE und im Training; TEST: nur zum Prüfen';\n\n")
    s.append("CREATE TABLE meldung_kategorie (\n"
             "  meldung_id    NUMBER(4)  NOT NULL REFERENCES meldung,\n"
             "  kategorie_id  NUMBER(2)  NOT NULL REFERENCES kategorie,\n"
             "  PRIMARY KEY (meldung_id, kategorie_id)\n) ORGANIZATION INDEX;\n"
             "COMMENT ON TABLE meldung_kategorie IS 'Kategorientabelle für CTX_CLS.TRAIN (nur Trainingsmeldungen)';\n\n")
    s.append("CREATE TABLE meldung_en (\n"
             "  id     NUMBER(4)       PRIMARY KEY,\n"
             "  titel  VARCHAR2(100)   NOT NULL,\n"
             "  text   VARCHAR2(1000)  NOT NULL\n);\n"
             "COMMENT ON TABLE meldung_en IS 'Englische Meldungen (erfunden) für CTX_ENTITY mit Oracles Wörterbuch';\n\n")
    s.append("PROMPT 80 Meldungen: Daten\n\n")
    for k in KATEGORIEN:
        s.append("INSERT INTO kategorie (id, name, beschreibung) VALUES (%d, %s, %s);\n" % (k[0], lit(k[1]), lit(k[2])))
    s.append("\n")
    for m in MELDUNGEN:
        s.append("INSERT INTO meldung (id, kategorie_soll, teil, text) VALUES (%d, %d, '%s', %s);\n"
                 % (m[0], m[1], m[2], lit(m[3])))
    s.append("\nINSERT INTO meldung_kategorie (meldung_id, kategorie_id)\n"
             "  SELECT id, kategorie_soll FROM meldung WHERE teil = 'TRAIN';\n\n")
    for m in MELDUNGEN_EN:
        s.append("INSERT INTO meldung_en (id, titel, text) VALUES (%d, %s, %s);\n" % (m[0], lit(m[1]), lit(m[2])))
    s.append("\nCOMMIT;\n\n")
    s.append("PROMPT 80 Meldungen: MELDUNG_IX – CONTEXT, Grundlage für TRAIN und CLUSTERING\n\n")
    s.append("CREATE INDEX meldung_ix ON meldung (text)\n  INDEXTYPE IS CTXSYS.CONTEXT\n"
             "  PARAMETERS ('LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de');\n\n")
    s.append("PROMPT 80 Meldungen: Kontrolle\n\n")
    s.append("SELECT k.name, m.teil, COUNT(*) anzahl FROM meldung m JOIN kategorie k ON k.id = m.kategorie_soll\n"
             " GROUP BY k.name, m.teil ORDER BY k.name, m.teil;\n")
    s.append("SELECT index_name, domidx_status, domidx_opstatus FROM user_indexes WHERE index_name = 'MELDUNG_IX';\n")
    return "".join(s)


def regel_xml(typ, ausdruck, kommentar):
    return "<rule><expression>%s</expression><type>%s</type><comments>%s</comments></rule>" % (ausdruck, typ, kommentar)


def sql_83():
    s = [KOPF27.format(titel="Nachtrag: Entitäten – Policies, eigene Regeln, Stopp-Entitäten",
                       als="CTX_DEMO (nach 80_meldungen)")]
    s.append("-- CTX_ENTITY.EXTRACT kennt nur Englisch. Darum zwei Policies:\n"
             "--   CD_ENTITAETEN_EN  Oracles Regeln und Wörterbuch (Personen, Städte, Datum, E-Mail …)\n"
             "--   CD_ENTITAETEN_DE  nur eigene Regeln (reguläre Ausdrücke) – das englische Wörterbuch\n"
             "--                     gäbe auf deutschem Text Fehltreffer.\n"
             "-- ADD_EXTRACT_RULE und ADD_STOP_ENTITY schreiben selbst ein COMMIT; wirksam erst nach COMPILE.\n"
             "-- Die deutschen Regeln stehen in Umschrift (ä→a, ö→o, ü→u, ß→s, °→#): Nach diesen Zeichen verschluckt\n"
             "-- EXTRACT den folgenden Leerraum. CTX_DEMO_LERNEN schreibt den Text vor EXTRACT ebenso um.\n\n")
    s.append("PROMPT 83 Entitäten: vorhandene Policies entfernen (Neulauf)\n\n")
    s.append("BEGIN\n  FOR p IN (SELECT epl_name FROM ctx_user_extract_policies\n"
             "             WHERE epl_name IN ('CD_ENTITAETEN_EN', 'CD_ENTITAETEN_DE')) LOOP\n"
             "    ctx_entity.drop_extract_policy(p.epl_name);\n  END LOOP;\nEND;\n/\n\n")
    s.append("PROMPT 83 Entitäten: Policies\n\n")
    s.append("BEGIN\n"
             "  -- mit Position (Namen im Paket können von der Dokumentation abweichen):\n"
             "  -- Policy, Lexer (NULL = AUTO_LEXER), Oracles Regeln, Oracles Wörterbuch\n"
             "  ctx_entity.create_extract_policy('CD_ENTITAETEN_EN', NULL, TRUE, TRUE);\n"
             "  ctx_entity.create_extract_policy('CD_ENTITAETEN_DE', NULL, FALSE, FALSE);\nEND;\n/\n\n")
    s.append("PROMPT 83 Entitäten: eigene Regeln für CD_ENTITAETEN_DE\n\n")
    s.append("BEGIN\n")
    for rid, typ, ausdruck, kommentar in REGELN_DE:
        s.append("  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', %d,\n    %s);\n"
                 % (rid, lit(regel_xml(typ, ausdruck, kommentar))))
    s.append("END;\n/\n\n")
    s.append("PROMPT 83 Entitäten: Stopp-Entitäten\n\n")
    s.append("BEGIN\n")
    s.append("  -- mit Position: Policy, Name (NULL = jeder), Typ (NULL = jeder), Kommentar\n")
    for pol, liste in (("CD_ENTITAETEN_EN", STOPP_EN), ("CD_ENTITAETEN_DE", STOPP_DE)):
        for name, typ, kommentar in liste:
            if name is not None and umschrift(name) != name:
                s.append("  -- %s in Umschrift, so sieht EXTRACT den Text\n" % name)
            s.append("  ctx_entity.add_stop_entity('%s', %s, %s,\n"
                     "                             %s);\n"
                     % (pol, lit(None if name is None else umschrift(name)), lit(typ), lit(kommentar)))
    s.append("END;\n/\n\n")
    s.append("PROMPT 83 Entitäten: übersetzen (COMPILE)\n\n")
    s.append("BEGIN\n  ctx_entity.compile('CD_ENTITAETEN_EN');\n  ctx_entity.compile('CD_ENTITAETEN_DE');\nEND;\n/\n\n")
    s.append("PROMPT 83 Entitäten: Kontrolle\n\n")
    s.append("SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name;\n")
    s.append("SELECT erl_policy_name, erl_rule_id, erl_type, erl_status FROM ctx_user_extract_rules ORDER BY 1, 2;\n")
    s.append("SELECT ese_policy_name, ese_name, ese_type, ese_status FROM ctx_user_extract_stop_entities ORDER BY 1;\n")
    return "".join(s)


def sql_85():
    s = [KOPF27.format(titel="Nachtrag: Beispiele %d ff. (Module 11–13) und angepasste Bereiche" % ERSTES,
                       als="CTX_DEMO (nach 84_lernen; nach jedem Neulauf von 50_beispiele erneut)")]
    s.append("-- Die Bereiche sind gerechnet (Regeln, Zählungen) oder als Richtung gesetzt (Klassifikation,\n"
             "-- Clustering, Oracles Wörterbuch); nach dem ersten Lauf lassen sie sich festziehen.\n\n")
    s.append("PROMPT 85 Beispiele: Nachtrag ersetzen\n\n")
    s.append("DELETE FROM ctx_beispiel WHERE nr >= %d;\n\n" % ERSTES)
    for b in BEISPIELE:
        s.append("INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, "
                 "pflicht, erklaerung) VALUES (%d, %d, %s, %s, %s,\n  %s,\n  %s, %s, '%s', %s);\n"
                 % (b["nr"], b["modul"], lit(b["thema"]), lit(b["titel"]),
                    "NULL" if b["index"] is None else "'%s'" % b["index"], lit(b["sql"]),
                    num(b["lo"]), num(b["hi"]), b["pflicht"], lit(b["erkl"])))
    s.append("\nPROMPT 85 Beispiele: Bereiche aus Phase 20, die der Nachtrag erhöht\n\n")
    s.append("-- wiederholbar: ein früher angehängter Satz „Mit dem Nachtrag …“ wird ersetzt, nicht verdoppelt\n")
    for nr, hi, text in AENDERUNGEN:
        assert text.startswith("Mit dem Nachtrag")
        s.append("UPDATE ctx_beispiel SET erwartet_max = %s,\n"
                 "       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0\n"
                 "                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)\n"
                 "                                ELSE erklaerung END || ' ' || %s, 1, 1000)\n"
                 " WHERE nr = %d;\n" % (num(hi), lit(text), nr))
    s.append("\nCOMMIT;\n\n")
    s.append("SELECT modul, thema, COUNT(*) beispiele FROM ctx_beispiel WHERE nr >= %d GROUP BY modul, thema ORDER BY modul;\n"
             % ERSTES)
    return "".join(s)


if __name__ == "__main__":
    os.makedirs(ZIEL, exist_ok=True)
    schreibe("80_meldungen.sql", sql_80())
    schreibe("83_entitaeten.sql", sql_83())
    schreibe("85_beispiele_nachtrag.sql", sql_85())
    print("Meldungen:", len(MELDUNGEN), "davon Prüfung", len(TEST), "– Richtung ab", RICHTUNG)
    print("Englische Meldungen:", len(MELDUNGEN_EN))
    print("Beispiele:", BEISPIELE[0]["nr"], "bis", BEISPIELE[-1]["nr"])
    print("Eigene Entitäten in den Meldungen:")
    for e in m_alle:
        print("   Regel %d %-20s %s" % e)
    for b in BEISPIELE:
        print("%3d %2d %-16s %-44s %s..%s" % (b["nr"], b["modul"], b["index"] or "", b["titel"][:44], b["lo"], b["hi"]))
