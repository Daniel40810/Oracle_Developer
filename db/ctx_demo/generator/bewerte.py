# -*- coding: utf-8 -*-
"""Schätzt für jedes Beispiel den Bereich der Trefferzahl (min, max).

min: Treffer, die Oracle Text sicher findet (ganze Wörter, gleiche Schreibweise
     nach Umschrift ä=ae, ö=oe, ü=ue, ß=ss, ohne Groß-/Kleinschreibung).
max: Treffer, die höchstens möglich sind (Teilwort irgendwo im Text, also auch
     Wortteile zusammengesetzter Wörter). Für Stamm-, Unschärfe- und Klangsuche
     ist max die Zahl aller Dokumente des Index.
Liegt die echte Zahl dazwischen, gilt das Beispiel als bestanden. Nach dem ersten
Lauf bei Daniel lassen sich die Bereiche auf die echten Werte festziehen.
"""
import math
import re
import unicodedata


def norm(s):
    s = (s or "").lower()
    s = s.replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
    s = unicodedata.normalize("NFKD", s)
    return "".join(c for c in s if not unicodedata.combining(c))


def tokens(text):
    return re.findall(r"[^\W_]+", norm(text))


class R(object):
    """Bereich als Paar von Mengen: sicher gefunden (lo) und höchstens gefunden (hi)."""

    def __init__(self, lo, hi):
        self.lo = set(lo)
        self.hi = set(hi)
        assert self.lo <= self.hi, (self.lo - self.hi)

    def __and__(self, o):
        return R(self.lo & o.lo, self.hi & o.hi)

    def __or__(self, o):
        return R(self.lo | o.lo, self.hi | o.hi)

    def __sub__(self, o):            # a NOT b
        return R(self.lo - o.hi, self.hi - o.lo)

    def where(self, ids):            # SQL-Bedingung neben CONTAINS
        ids = set(ids)
        return R(self.lo & ids, self.hi & ids)

    def count(self):
        return len(self.lo), len(self.hi)


class Index(object):
    """Dokumente eines Index: id -> Text; optional Abschnitte id -> {name: [texte]}."""

    def __init__(self, name, docs, sections=None, sicher=None, wortdocs=None):
        self.name = name
        self.docs = dict(docs)
        self.sections = sections or {}
        # sicher: ids, die der Index gewiss schon enthält (Nachzügler fehlen dort vielleicht)
        self.sicher = set(self.docs) if sicher is None else set(sicher)
        # wortdocs: Text, der gewiss als Wörter im Index steht (ohne SDATA, Tags, Attribute)
        wd = dict(docs) if wortdocs is None else dict(wortdocs)
        self.tok = {i: tokens(wd.get(i, "")) for i in self.docs}
        self.raw = {i: norm(t) for i, t in self.docs.items()}

    @property
    def alle(self):
        return set(self.docs)

    # ------------------------------------------------------------ Bausteine
    def t(self, wort, teile=None, auch=None):
        """Ein Wort. teile: Wortteile eines zusammengesetzten Worts (Abfrage könnte zerlegt werden).
        auch: weitere Schreibweisen, die sicher gleich behandelt werden."""
        formen = [norm(wort)] + [norm(a) for a in (auch or [])]
        lo = {i for i in self.sicher if any(f in self.tok[i] for f in formen)}
        hi = {i for i in self.docs if any(f in self.raw[i] for f in formen)}
        if teile:
            tl = [norm(x) for x in teile]
            hi |= {i for i in self.docs if all(x in self.raw[i] for x in tl)}
        return R(lo, hi)

    def phrase(self, woerter):
        w = [norm(x) for x in woerter.split()]
        lo = set()
        for i in self.sicher:
            tk = self.tok[i]
            for k in range(len(tk) - len(w) + 1):
                if tk[k:k + len(w)] == w:
                    lo.add(i)
                    break
        hi = {i for i in self.docs if all(x in self.raw[i] for x in w)}
        return R(lo, hi)

    def near(self, a, b, abstand, geordnet=False):
        a, b = norm(a), norm(b)
        lo = set()
        for i in self.sicher:
            tk = self.tok[i]
            pa = [k for k, x in enumerate(tk) if x == a]
            pb = [k for k, x in enumerate(tk) if x == b]
            for p in pa:
                for q in pb:
                    if geordnet and not p < q:
                        continue
                    if abs(p - q) + 1 <= abstand:      # strenge Lesart: ganze Spanne
                        lo.add(i)
        hi = {i for i in self.docs if a in self.raw[i] and b in self.raw[i]}
        return R(lo, hi)

    def anfang(self, praefix):
        p = norm(praefix)
        lo = {i for i in self.sicher if any(x.startswith(p) for x in self.tok[i])}
        hi = {i for i in self.docs if p in self.raw[i]}
        return R(lo, hi)

    def ende(self, suffix):
        s = norm(suffix)
        lo = {i for i in self.sicher if any(x.endswith(s) for x in self.tok[i])}
        hi = {i for i in self.docs if s in self.raw[i]}
        return R(lo, hi)

    def offen(self, unten):
        """Stamm, Unschärfe, Klang, ABOUT: unten sicher, oben alles."""
        return R(unten.lo, self.alle)

    def within(self, wort, abschnitt):
        f = norm(wort)
        lo, hi = set(), set()
        for i, secs in self.sections.items():
            texte = secs.get(abschnitt, [])
            if any(f in tokens(x) for x in texte) and i in self.sicher:
                lo.add(i)
            if any(f in norm(x) for x in texte):
                hi.add(i)
        return R(lo, hi)

    def hat(self, abschnitt):
        ids = {i for i, secs in self.sections.items() if secs.get(abschnitt)}
        return R(ids & self.sicher, ids)


def km(lon1, lat1, lon2, lat2):
    r = 6371.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))
