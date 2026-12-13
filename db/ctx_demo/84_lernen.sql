-- ============================================================================
-- CTX_DEMO – Nachtrag: Paket CTX_DEMO_LERNEN (Klassifizieren, Prüfen, Entitäten)
-- Oracle_Developer, Phase 27 (Klassifikation, Clustering, Entitäten)
-- Ausführen als: CTX_DEMO (nach 81_klassifikation und 83_entitaeten)
--
-- Macht die Ergebnisse von Training und Extraktion in SELECT nutzbar – für die Beispiele (85)
-- und später für die Textsuche-Werkbank (Phase 28):
--   klassifiziere(text)          je Verfahren die passenden Kategorien mit Wert
--   beste(text, verfahren)       die Kategorie mit dem höchsten Wert (REGEL oder SVM)
--   pruefe(verfahren)            die Prüfmeldungen: Soll, Ist, richtig J/N
--   entitaeten(policy, text)     Entitäten als Zeilen: Typ, Text, Stelle, Länge, Quelle
--   entitaeten_xml(policy, text) das XML, wie CTX_ENTITY.EXTRACT es liefert
--   umschrift(text)              der Text, wie EXTRACT ihn bekommt (ä→a, ö→o, ü→u, ß→s, °→#)
-- Liest nur. CTX_ENTITY.EXTRACT läuft als autonome Transaktion (wie in CTX_DEMO_DIENSTE).
--
-- Umschrift: Nach einem Wort mit ä, ö, ü, ß oder ° verschluckt EXTRACT den folgenden Leerraum
-- (erster Lauf: „Blitz weiß rot 10 s“ → „Blitz weißrot 10 s“). Darum bekommt EXTRACT den Text Zeichen
-- für Zeichen in ASCII umgeschrieben – gleiche Länge, Fundstelle und Länge gelten auch im Original –
-- und der Fund kommt aus dem Original zurück. Die eigenen Regeln (83) stehen in derselben Umschrift.
-- ============================================================================

PROMPT 84 Lernen: Paketspezifikation

CREATE OR REPLACE PACKAGE ctx_demo_lernen AUTHID DEFINER AS

  TYPE t_klasse IS RECORD (verfahren VARCHAR2(5), kategorie_id NUMBER, kategorie VARCHAR2(40), wert NUMBER);
  TYPE t_klassen IS TABLE OF t_klasse;

  TYPE t_pruef IS RECORD (meldung_id NUMBER, soll VARCHAR2(40), ist VARCHAR2(40), richtig CHAR(1),
                          wert NUMBER, text VARCHAR2(1000));
  TYPE t_pruefs IS TABLE OF t_pruef;

  TYPE t_entitaet IS RECORD (nr NUMBER, typ VARCHAR2(100), text VARCHAR2(4000), stelle NUMBER, laenge NUMBER,
                             quelle VARCHAR2(40));
  TYPE t_entitaeten IS TABLE OF t_entitaet;

  -- Passende Kategorien beider Verfahren. REGEL: höchste Konfidenz der passenden Regeln;
  -- SVM: MATCH_SCORE des CTXRULE-Index mit Klassifikator.
  FUNCTION klassifiziere (p_text VARCHAR2) RETURN t_klassen PIPELINED;

  -- Id der Kategorie mit dem höchsten Wert oder NULL, wenn keine passt. p_verfahren: REGEL oder SVM
  FUNCTION beste (p_text VARCHAR2, p_verfahren VARCHAR2) RETURN NUMBER;

  -- Die Prüfmeldungen (TEIL = TEST) mit Soll- und gefundener Kategorie
  FUNCTION pruefe (p_verfahren VARCHAR2) RETURN t_pruefs PIPELINED;

  -- Entitäten eines Texts; p_typen grenzt ein (kommagetrennt, z. B. 'city,country');
  -- p_umschrift = 'N' gibt EXTRACT den Text unverändert (zum Vergleich)
  FUNCTION entitaeten (p_policy VARCHAR2, p_text CLOB, p_typen VARCHAR2 DEFAULT NULL,
                       p_umschrift VARCHAR2 DEFAULT 'J') RETURN t_entitaeten PIPELINED;

  FUNCTION entitaeten_xml (p_policy VARCHAR2, p_text CLOB, p_typen VARCHAR2 DEFAULT NULL,
                           p_umschrift VARCHAR2 DEFAULT 'J') RETURN CLOB;

  -- Umschrift für EXTRACT: ä→a, ö→o, ü→u, ß→s (groß ebenso), °→#, jedes andere Nicht-ASCII-Zeichen → _;
  -- gleiche Länge wie der Text
  FUNCTION umschrift (p_text VARCHAR2) RETURN VARCHAR2;

END ctx_demo_lernen;
/

PROMPT 84 Lernen: Paketrumpf

CREATE OR REPLACE PACKAGE BODY ctx_demo_lernen AS

  FUNCTION liste (p_text VARCHAR2) RETURN t_klassen IS
    l_aus t_klassen := t_klassen();
  BEGIN
    -- Regeln: eine Kategorie passt, wenn eine ihrer Abfragen auf den Text passt
    FOR z IN (SELECT r.kategorie_id, k.name, MAX(r.konfidenz) wert
                FROM klasse_regel r
                JOIN kategorie k ON k.id = r.kategorie_id
               WHERE MATCHES(r.abfrage, p_text) > 0
               GROUP BY r.kategorie_id, k.name
               ORDER BY wert DESC, r.kategorie_id) LOOP
      l_aus.EXTEND;
      l_aus(l_aus.LAST).verfahren := 'REGEL';
      l_aus(l_aus.LAST).kategorie_id := z.kategorie_id;
      l_aus(l_aus.LAST).kategorie := z.name;
      l_aus(l_aus.LAST).wert := ROUND(z.wert, 2);
    END LOOP;
    -- SVM: Score je Kategorie (der höchste, falls eine Kategorie mehrere Zeilen hat)
    FOR y IN (SELECT x.cat_id, k.name, MAX(x.sc) wert
                FROM (SELECT cat_id, MATCH_SCORE(1) sc
                        FROM klasse_svm
                       WHERE MATCHES(rule, p_text, 1) > 0) x
                JOIN kategorie k ON k.id = x.cat_id
               GROUP BY x.cat_id, k.name
               ORDER BY wert DESC, x.cat_id) LOOP
      l_aus.EXTEND;
      l_aus(l_aus.LAST).verfahren := 'SVM';
      l_aus(l_aus.LAST).kategorie_id := y.cat_id;
      l_aus(l_aus.LAST).kategorie := y.name;
      l_aus(l_aus.LAST).wert := ROUND(y.wert, 2);
    END LOOP;
    RETURN l_aus;
  END liste;

  FUNCTION klassifiziere (p_text VARCHAR2) RETURN t_klassen PIPELINED IS
    l_aus t_klassen := liste(p_text);
  BEGIN
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END klassifiziere;

  FUNCTION bester (p_liste t_klassen, p_verfahren VARCHAR2) RETURN PLS_INTEGER IS
    l_best PLS_INTEGER;
  BEGIN
    -- die Liste ist je Verfahren schon nach Wert absteigend sortiert: der erste passende gewinnt
    FOR i IN 1 .. p_liste.COUNT LOOP
      IF p_liste(i).verfahren = UPPER(p_verfahren) THEN
        l_best := i;
        EXIT;
      END IF;
    END LOOP;
    RETURN l_best;
  END bester;

  FUNCTION beste (p_text VARCHAR2, p_verfahren VARCHAR2) RETURN NUMBER IS
    l_liste t_klassen := liste(p_text);
    l_i     PLS_INTEGER := bester(l_liste, p_verfahren);
  BEGIN
    RETURN CASE WHEN l_i IS NULL THEN NULL ELSE l_liste(l_i).kategorie_id END;
  END beste;

  FUNCTION pruefe (p_verfahren VARCHAR2) RETURN t_pruefs PIPELINED IS
    l_z     t_pruef;
    l_liste t_klassen;
    l_i     PLS_INTEGER;
  BEGIN
    FOR z IN (SELECT m.id, m.text, k.name soll
                FROM meldung m JOIN kategorie k ON k.id = m.kategorie_soll
               WHERE m.teil = 'TEST'
               ORDER BY m.id) LOOP
      l_liste := liste(z.text);
      l_i := bester(l_liste, p_verfahren);
      l_z.meldung_id := z.id;
      l_z.soll := z.soll;
      l_z.ist := CASE WHEN l_i IS NULL THEN NULL ELSE l_liste(l_i).kategorie END;
      l_z.wert := CASE WHEN l_i IS NULL THEN NULL ELSE l_liste(l_i).wert END;
      l_z.richtig := CASE WHEN l_z.ist = z.soll THEN 'J' ELSE 'N' END;
      l_z.text := z.text;
      PIPE ROW (l_z);
    END LOOP;
    RETURN;
  END pruefe;

  -- EXTRACT als autonome Transaktion: CTX-Aufrufe dürfen in einer Abfrage sonst nichts schreiben
  FUNCTION extrahiere (p_policy VARCHAR2, p_text CLOB, p_typen VARCHAR2) RETURN CLOB IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_res CLOB;
  BEGIN
    DBMS_LOB.CREATETEMPORARY(l_res, TRUE);
    -- EXTRACT kennt nur Englisch; die deutsche Policy hat nur eigene Regeln und braucht keine Sprache
    -- mit Position: Policy, Dokument, Sprache, Ergebnis, Typliste
    ctx_entity.extract(p_policy, p_text, 'ENGLISH', l_res, p_typen);
    COMMIT;
    RETURN l_res;
  END extrahiere;

  FUNCTION umschrift (p_text VARCHAR2) RETURN VARCHAR2 IS
    l_t   VARCHAR2(32767) := TRANSLATE(p_text, 'äöüÄÖÜß°', 'aouAOUs#');
    l_aus VARCHAR2(32767);
    l_z   VARCHAR2(8);
  BEGIN
    FOR i IN 1 .. NVL(LENGTH(l_t), 0) LOOP
      l_z := SUBSTR(l_t, i, 1);
      -- ASCII() liefert für ein Zeichen aus mehreren Bytes eine Zahl über 127
      l_aus := l_aus || CASE WHEN ASCII(l_z) > 127 THEN '_' ELSE l_z END;
    END LOOP;
    RETURN l_aus;
  END umschrift;

  -- dieselbe Umschrift für einen CLOB, in Stücken zu 4000 Zeichen
  FUNCTION umschrift_clob (p_text CLOB) RETURN CLOB IS
    l_aus   CLOB;
    l_teil VARCHAR2(32767);
    l_pos   PLS_INTEGER := 1;
    l_len   PLS_INTEGER := DBMS_LOB.GETLENGTH(p_text);
  BEGIN
    DBMS_LOB.CREATETEMPORARY(l_aus, TRUE);
    WHILE l_pos <= l_len LOOP
      l_teil := umschrift(DBMS_LOB.SUBSTR(p_text, 4000, l_pos));
      IF l_teil IS NOT NULL THEN
        DBMS_LOB.WRITEAPPEND(l_aus, LENGTH(l_teil), l_teil);
      END IF;
      l_pos := l_pos + 4000;
    END LOOP;
    RETURN l_aus;
  END umschrift_clob;

  FUNCTION dokument (p_text CLOB, p_umschrift VARCHAR2) RETURN CLOB IS
  BEGIN
    IF NVL(UPPER(p_umschrift), 'J') = 'N' THEN
      RETURN p_text;
    END IF;
    RETURN umschrift_clob(p_text);
  END dokument;

  FUNCTION entitaeten_xml (p_policy VARCHAR2, p_text CLOB, p_typen VARCHAR2 DEFAULT NULL,
                           p_umschrift VARCHAR2 DEFAULT 'J') RETURN CLOB IS
  BEGIN
    RETURN extrahiere(p_policy, dokument(p_text, p_umschrift), p_typen);
  END entitaeten_xml;

  FUNCTION entitaeten (p_policy VARCHAR2, p_text CLOB, p_typen VARCHAR2 DEFAULT NULL,
                       p_umschrift VARCHAR2 DEFAULT 'J') RETURN t_entitaeten PIPELINED IS
    l_res CLOB;
    l_aus t_entitaeten := t_entitaeten();
  BEGIN
    IF p_text IS NULL OR DBMS_LOB.GETLENGTH(p_text) = 0 THEN
      RETURN;
    END IF;
    l_res := extrahiere(p_policy, dokument(p_text, p_umschrift), p_typen);
    IF l_res IS NULL OR DBMS_LOB.GETLENGTH(l_res) = 0 THEN
      RETURN;
    END IF;
    SELECT ROWNUM, x.typ, x.text, x.stelle, x.laenge, x.quelle
      BULK COLLECT INTO l_aus
      FROM (SELECT UPPER(e.typ) typ, e.text, e.stelle, e.laenge, e.quelle
              FROM XMLTABLE('/entities/entity' PASSING XMLTYPE(l_res)
                            COLUMNS typ    VARCHAR2(100)  PATH 'type',
                                    text   VARCHAR2(4000) PATH 'text',
                                    stelle NUMBER         PATH '@offset',
                                    laenge NUMBER         PATH '@length',
                                    quelle VARCHAR2(40)   PATH '@source') e
             ORDER BY e.stelle, e.typ) x;
    DBMS_LOB.FREETEMPORARY(l_res);
    IF NVL(UPPER(p_umschrift), 'J') <> 'N' THEN
      -- Fundstelle zählt ab 0; die Umschrift hat dieselbe Länge, also steht der Fund im Original an derselben Stelle
      FOR i IN 1 .. l_aus.COUNT LOOP
        l_aus(i).text := DBMS_LOB.SUBSTR(p_text, l_aus(i).laenge, l_aus(i).stelle + 1);
      END LOOP;
    END IF;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END entitaeten;

END ctx_demo_lernen;
/

SELECT name, type, line, position, text FROM user_errors WHERE name = 'CTX_DEMO_LERNEN' ORDER BY type, sequence;

PROMPT 84 Lernen: Probe

SELECT * FROM TABLE(ctx_demo_lernen.klassifiziere('Sturm aus Nordwest, der Wetterdienst warnt vor Orkanböen'));

SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE',
  'Am 13.12.2026 passierte MS Albatros das Feuer Fl(3) W 10s bei 54°11''N 007°53''E.'));

SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE',
  'Die Fähre Uthlande passiert das Feuer Blitz weiß rot 10 s, der Kutter Möwe meldet sich ab.'));

SELECT ctx_demo_lernen.umschrift('Fähre Uthlande, 54°10,5''N, Blitz weiß 10 s') umschrift FROM dual;
