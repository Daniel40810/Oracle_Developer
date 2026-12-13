-- ============================================================================
-- CTX_DEMO – Nachtrag: Beispiele 115 ff. (Module 11–13) und angepasste Bereiche
-- Oracle_Developer, Phase 27 (Nachtrag). Erzeugt von erzeuge_nachtrag.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 84_lernen; nach jedem Neulauf von 50_beispiele erneut)
-- ============================================================================

-- Die Bereiche sind gerechnet (Regeln, Zählungen) oder als Richtung gesetzt (Klassifikation,
-- Clustering, Oracles Wörterbuch); nach dem ersten Lauf lassen sie sich festziehen.

PROMPT 85 Beispiele: Nachtrag ersetzen

DELETE FROM ctx_beispiel WHERE nr >= 115;

INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (115, 11, q'[Klassifikation]', q'[Rechte auf CTX_CLS und CTX_ENTITY]', NULL,
  q'[SELECT table_name, privilege FROM user_tab_privs WHERE owner = 'CTXSYS' AND table_name IN ('CTX_CLS', 'CTX_ENTITY')]',
  2, 2, 'J', q'[Direkt vergeben (05_rechte_nachtrag), weil das Paket CTX_DEMO_LERNEN mit den Rechten des Besitzers läuft.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (116, 11, q'[Klassifikation]', q'[Kategorien]', NULL,
  q'[SELECT id, name, beschreibung FROM kategorie ORDER BY id]',
  6, 6, 'J', q'[Sechs Kategorien; die Trainingsmeldungen sind ihnen in MELDUNG_KATEGORIE zugeordnet.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (117, 11, q'[Klassifikation]', q'[Trainingsmeldungen je Kategorie]', NULL,
  q'[SELECT k.name, COUNT(*) anzahl FROM meldung_kategorie mk JOIN kategorie k ON k.id = mk.kategorie_id GROUP BY k.name ORDER BY k.name]',
  6, 6, 'J', q'[Je Kategorie 24 Meldungen zum Lernen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (118, 11, q'[Klassifikation]', q'[Prüfmeldungen (nicht im Training)]', NULL,
  q'[SELECT id, kategorie_soll, text FROM meldung WHERE teil = 'TEST' ORDER BY id]',
  24, 24, 'J', q'[Je Kategorie 4 Meldungen, die das Training nicht sieht – an ihnen misst sich das Ergebnis.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (119, 11, q'[Klassifikation]', q'[Kontext-Index der Meldungen]', 'MELDUNG_IX',
  q'[SELECT id, text FROM meldung WHERE CONTAINS(text, 'Lotse') > 0]',
  5, 5, 'J', q'[TRAIN und CLUSTERING lesen die Wörter aus diesem Index (deutscher Lexer, Stoppliste).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (120, 11, q'[Klassifikation]', q'[Regeln des Entscheidungsbaums]', NULL,
  q'[SELECT k.name, r.abfrage, r.konfidenz FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id ORDER BY k.name, r.konfidenz DESC]',
  6, NULL, 'J', q'[RULE_CLASSIFIER schreibt lesbare Abfragen: & heißt UND, ~ heißt NICHT; dazu die Konfidenz in Prozent.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (121, 11, q'[Klassifikation]', q'[Jede Kategorie hat Regeln]', NULL,
  q'[SELECT DISTINCT kategorie_id FROM klasse_regel]',
  6, 6, 'J', q'[Fehlt eine Kategorie, fanden sich für sie keine Wörter über der Schwelle (THRESHOLD in CD_KLASSE_REGEL).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (122, 11, q'[Klassifikation]', q'[Neue Meldung einordnen (Regeln)]', 'KLASSE_REGEL_IX',
  q'[SELECT DISTINCT k.name FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id WHERE MATCHES(r.abfrage, 'Der Wetterdienst warnt vor Sturm und Nebel in der Nordsee') > 0]',
  1, NULL, 'J', q'[MATCHES prüft das Dokument gegen alle gespeicherten Regeln – umgekehrt wie CONTAINS.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (123, 11, q'[Klassifikation]', q'[SVM-Regeln (binär)]', NULL,
  q'[SELECT cat_id, type, DBMS_LOB.GETLENGTH(rule) bytes FROM klasse_svm ORDER BY cat_id, type]',
  1, NULL, 'J', q'[SVM_CLASSIFIER speichert seine Regeln als BLOB; lesen kann man sie nicht, nur anwenden.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (124, 11, q'[Klassifikation]', q'[Neue Meldung einordnen (SVM, mit Score)]', 'KLASSE_SVM_IX',
  q'[SELECT cat_id, MATCH_SCORE(1) score FROM klasse_svm WHERE MATCHES(rule, 'Die Fähre nach Föhr ist ausgebucht, Fahrgäste warten am Anleger', 1) > 0 ORDER BY score DESC]',
  1, NULL, 'J', q'[Der CTXRULE-Index mit CLASSIFIER cd_klasse_svm liefert je Kategorie einen Score.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (125, 11, q'[Klassifikation]', q'[Beide Verfahren nebeneinander]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.klassifiziere('Krabbenkutter melden guten Fang, die Fischauktion beginnt früh'))]',
  1, NULL, 'J', q'[Je Verfahren die passenden Kategorien mit Wert (Regeln: Konfidenz, SVM: Score).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (126, 11, q'[Klassifikation]', q'[Prüfmeldungen: Regeln richtig]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.pruefe('REGEL')) WHERE richtig = 'J']',
  9, 24, 'J', q'[Gegenbeispiel zu SVM: Der Entscheidungsbaum hängt jede Regel an ein einzelnes Wort (für Fähre {ABFAHRTEN}, {STUNDE}, {TAG} statt {FÄHRE}; für Verkehr {FAHRT}, das auch in Überfahrt steckt). Lesbar, aber bei wenigen kurzen Texten unsicher – gemessen 9 von 24, SVM 24 von 24.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (127, 11, q'[Klassifikation]', q'[Prüfmeldungen: SVM richtig]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.pruefe('SVM')) WHERE richtig = 'J']',
  18, 24, 'J', q'[Richtung: mindestens drei Viertel der Prüfmeldungen landen in ihrer Kategorie.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (128, 11, q'[Klassifikation]', q'[Prüfmeldungen im Vergleich]', NULL,
  q'[SELECT r.meldung_id, r.soll, r.ist regel, s.ist svm, r.text FROM TABLE(ctx_demo_lernen.pruefe('REGEL')) r JOIN TABLE(ctx_demo_lernen.pruefe('SVM')) s ON s.meldung_id = r.meldung_id ORDER BY r.meldung_id]',
  24, 24, 'J', q'[Soll und Ergebnis beider Verfahren je Prüfmeldung.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (129, 12, q'[Clustering]', q'[Gruppen mit Beschreibung]', NULL,
  q'[SELECT clusterid, label, descript, quality_score, parent FROM cluster_gruppe ORDER BY clusterid]',
  2, NULL, 'J', q'[CTX_CLS.CLUSTERING legt die Tabelle selbst an: Bezeichnung, Beschreibung (Wörter), Güte, Elterngruppe.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (130, 12, q'[Clustering]', q'[Höchstens acht Blattgruppen]', NULL,
  q'[SELECT DISTINCT clusterid FROM cluster_dok WHERE clusterid > 0]',
  2, 8, 'J', q'[CLUSTER_NUM = 8 in CD_CLUSTER begrenzt die Zahl der Blattgruppen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (131, 12, q'[Clustering]', q'[Jede Meldung zugeordnet]', NULL,
  q'[SELECT docid FROM cluster_dok GROUP BY docid]',
  168, 168, 'J', q'[Alle 168 Meldungen; eine Gruppe -1 heißt „Sonstiges“.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (132, 12, q'[Clustering]', q'[Gruppen gegen Kategorien]', NULL,
  q'[SELECT d.clusterid, k.name, COUNT(*) anzahl FROM cluster_dok d JOIN meldung m ON m.id = d.docid JOIN kategorie k ON k.id = m.kategorie_soll GROUP BY d.clusterid, k.name ORDER BY d.clusterid, anzahl DESC]',
  6, NULL, 'J', q'[Clustering kennt die Kategorien nicht – hier sieht man, wie gut seine Gruppen zu ihnen passen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (133, 12, q'[Clustering]', q'[Meldungen einer Gruppe]', NULL,
  q'[SELECT m.id, m.text, d.score FROM cluster_dok d JOIN meldung m ON m.id = d.docid WHERE d.clusterid = (SELECT MIN(clusterid) FROM cluster_dok WHERE clusterid > 0) ORDER BY d.score DESC]',
  1, NULL, 'J', q'[Score: wie nah eine Meldung ihrer Gruppe ist.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (134, 12, q'[Clustering]', q'[Sonstiges (Gruppe -1)]', NULL,
  q'[SELECT docid FROM cluster_dok WHERE clusterid = -1]',
  0, NULL, 'J', q'[Meldungen, die keiner Gruppe recht passen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (135, 13, q'[Entitäten]', q'[Extraktions-Policies]', NULL,
  q'[SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name]',
  2, 2, 'J', q'[CD_ENTITAETEN_EN mit Oracles Regeln und Wörterbuch, CD_ENTITAETEN_DE nur mit eigenen Regeln.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (136, 13, q'[Entitäten]', q'[Eigene Regeln]', NULL,
  q'[SELECT erl_rule_id, erl_type, erl_status, erl_comments FROM ctx_user_extract_rules WHERE erl_policy_name = 'CD_ENTITAETEN_DE' ORDER BY erl_rule_id]',
  6, 6, 'J', q'[Reguläre Ausdrücke; die erste Klammer wird zur Entität. Gelten erst nach CTX_ENTITY.COMPILE.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (137, 13, q'[Entitäten]', q'[Stopp-Entitäten]', NULL,
  q'[SELECT ese_policy_name, ese_name, ese_type, ese_status FROM ctx_user_extract_stop_entities]',
  2, 2, 'J', q'[Blenden einen Namen, einen Typ oder ein Paar aus beidem aus.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (138, 13, q'[Entitäten]', q'[Englisch: alle Entitäten]', NULL,
  q'[SELECT m.id, e.typ, e.text, e.quelle FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e ORDER BY m.id, e.stelle]',
  38, 38, 'J', q'[EXTRACT kennt nur Englisch: Personen, Städte, Länder, Firmen, Datum, Uhrzeit, E-Mail, Web …]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (139, 13, q'[Entitäten]', q'[Englisch: Typen]', NULL,
  q'[SELECT e.typ, COUNT(*) anzahl FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e GROUP BY e.typ ORDER BY anzahl DESC]',
  16, 16, 'J', q'[Die Typnamen kommen in Großbuchstaben zurück.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (140, 13, q'[Entitäten]', q'[Englisch: Personen]', NULL,
  q'[SELECT m.id, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e WHERE e.typ = 'PERSON_NAME']',
  1, 1, 'J', q'[Oracle erkennt eine Person am Titel („Professor Maria Weber“). Namen hinter einer Berufsbezeichnung („Captain John Miller“, „Harbour master Peter Hansen“) erkennt das Wörterbuch nicht, nur den Beruf (PERSON_JOBTITLE).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (141, 13, q'[Entitäten]', q'[Englisch: E-Mail und Web]', NULL,
  q'[SELECT m.id, e.typ, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e WHERE e.typ IN ('EMAIL_ADDRESS', 'URL')]',
  2, 2, 'J', q'[Zwei E-Mail-Adressen; www.example.org erkennt das Wörterbuch nicht als Web-Adresse.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (142, 13, q'[Entitäten]', q'[Englisch: nur Städte (Typliste)]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', 'The ferry from Copenhagen to Oslo stopped in Kiel.', 'city'))]',
  2, 2, 'J', q'[Die Typliste grenzt EXTRACT auf die genannten Typen ein.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (143, 13, q'[Entitäten]', q'[Stopp-Entität: keine Wochentage]', NULL,
  q'[SELECT m.id, e.text FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e WHERE e.typ = 'DAY']',
  0, 0, 'J', q'[Monday und Friday stehen in den Meldungen, die Stopp-Entität blendet den Typ aus.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (144, 13, q'[Entitäten]', q'[Deutsch: Kennungen der Leuchttürme]', NULL,
  q'[SELECT l.name, e.typ, e.text FROM leuchtturm l, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', l.kennung)) e ORDER BY l.id]',
  19, 19, 'J', q'[Eigene Regel für Kennungen wie „Blitz weiß 10 s“ – Oracles Regeln kennen keine Leuchtfeuer. Die Regel steht in Umschrift („weis“), weil EXTRACT nach ß den Leerraum verschluckt.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (145, 13, q'[Entitäten]', q'[Deutsch: Typen in den Meldungen]', NULL,
  q'[SELECT e.typ, COUNT(*) anzahl FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e GROUP BY e.typ]',
  4, 4, 'J', q'[Kennung, Koordinate, Datum, Schiffsname.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (146, 13, q'[Entitäten]', q'[Deutsch: alle Fundstellen]', NULL,
  q'[SELECT m.id, e.typ, e.text FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e ORDER BY m.id, e.stelle]',
  16, 16, 'J', q'[Ohne die ausgeschriebenen Daten („3. Dezember 2026“) – die findet EXTRACT nicht (Beispiel „Grenze: Datum mit Monatsnamen“).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (147, 13, q'[Entitäten]', q'[Deutsch: Schiffsnamen]', NULL,
  q'[SELECT m.id, e.text FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e WHERE e.typ = 'SCHIFFSNAME']',
  8, 8, 'J', q'[MS, FK, Kutter, Fähre, Seenotkreuzer, Tonnenleger vor einem großgeschriebenen Namen; „Kutter Möwe“ ist Stopp-Entität (in Umschrift „Kutter Mowe“).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (148, 13, q'[Entitäten]', q'[Deutsch: ein Satz, vier Typen]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', 'Am 13.12.2026 passierte MS Albatros das Feuer Fl(3) W 10s bei 54°11''N 007°53''E auf Ostkurs.'))]',
  4, 4, 'J', q'[Datum, Schiffsname, Kennung und Koordinate in einem Satz.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (149, 13, q'[Entitäten]', q'[Rohes Ergebnis als XML]', NULL,
  q'[SELECT ctx_demo_lernen.entitaeten_xml('CD_ENTITAETEN_EN', 'Captain John Miller arrived in Hamburg on Monday.') xml FROM dual]',
  1, 1, 'J', q'[So liefert CTX_ENTITY.EXTRACT: <entities><entity offset … length … source …>.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (150, 13, q'[Entitäten]', q'[Umschrift vor EXTRACT]', NULL,
  q'[SELECT ctx_demo_lernen.umschrift('Fähre Uthlande vor Föhr, Position 54°10,5''N, Kennung Blitz weiß 10 s') umschrift FROM dual]',
  1, 1, 'J', q'[Nach ä, ö, ü, ß oder ° verschluckt EXTRACT den folgenden Leerraum. Darum schreibt CTX_DEMO_LERNEN den Text vorher Zeichen für Zeichen um (gleiche Länge) und holt den Fund aus dem Original zurück.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (151, 13, q'[Entitäten]', q'[Grenze: Koordinate vor dem Satzpunkt]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', 'Der Havarist liegt bei 54°11''N 007°53''E.'))]',
  0, 0, 'J', q'[Die Regel passt, EXTRACT findet trotzdem nichts, wenn der Satzpunkt direkt folgt („…'E.“); mit Komma oder einem Wort danach schon. Vermutlich liest EXTRACT „E.“ als Abkürzung. Gemessen 13.12.2026.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (152, 13, q'[Entitäten]', q'[Grenze: Datum mit Monatsnamen]', NULL,
  q'[SELECT m.id, e.typ, e.text FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e WHERE m.id IN (84, 91) AND e.typ = 'DATUM']',
  0, 0, 'J', q'[Regel 5 passt auf „15. Mai 2026“ und „3. Dezember 2026“, EXTRACT findet sie nicht. Vermutlich hält der Satzerkenner „15.“ für ein Satzende, und eine Regel gilt nur innerhalb eines Satzes. Gemessen 13.12.2026.]');

PROMPT 85 Beispiele: Bereiche aus Phase 20, die der Nachtrag erhöht

-- wiederholbar: ein früher angehängter Satz „Mit dem Nachtrag …“ wird ersetzt, nicht verdoppelt
UPDATE ctx_beispiel SET erwartet_max = 15,
       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0
                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)
                                ELSE erklaerung END || ' ' || q'[Mit dem Nachtrag (Module 11–13) 15: dazu CD_KLASSE_REGEL, CD_KLASSE_SVM, CD_KLASSE_FILTER, CD_CLUSTER.]', 1, 1000)
 WHERE nr = 5;
UPDATE ctx_beispiel SET erwartet_max = 17,
       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0
                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)
                                ELSE erklaerung END || ' ' || q'[Mit dem Nachtrag 17: dazu MELDUNG_IX, KLASSE_REGEL_IX, KLASSE_SVM_IX.]', 1, 1000)
 WHERE nr = 14;
UPDATE ctx_beispiel SET erwartet_max = 21,
       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0
                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)
                                ELSE erklaerung END || ' ' || q'[Mit dem Nachtrag 21: drei Text-Indizes mehr und zwei Extraktions-Policies (CTX_USER_INDEXES führt Policies mit, Status NO_INDEX).]', 1, 1000)
 WHERE nr = 102;
UPDATE ctx_beispiel SET erwartet_max = 21,
       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0
                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)
                                ELSE erklaerung END || ' ' || q'[Mit dem Nachtrag 21: drei Text-Indizes mehr und zwei Extraktions-Policies (CTX_USER_INDEXES führt Policies mit, Status NO_INDEX).]', 1, 1000)
 WHERE nr = 103;
UPDATE ctx_beispiel SET erwartet_max = NULL,
       erklaerung = SUBSTR(CASE WHEN INSTR(erklaerung, ' Mit dem Nachtrag') > 0
                                THEN SUBSTR(erklaerung, 1, INSTR(erklaerung, ' Mit dem Nachtrag') - 1)
                                ELSE erklaerung END || ' ' || q'[Mit dem Nachtrag mehr: Hilfstabellen der drei neuen Indizes.]', 1, 1000)
 WHERE nr = 107;

COMMIT;

SELECT modul, thema, COUNT(*) beispiele FROM ctx_beispiel WHERE nr >= 115 GROUP BY modul, thema ORDER BY modul;
