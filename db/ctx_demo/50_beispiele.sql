-- ============================================================================
-- CTX_DEMO – Beispielkatalog CTX_BEISPIEL und gespeicherte Abfrage
-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 45_dienste)
-- ============================================================================

-- erwartet_min/erwartet_max: Trefferzahl. Festgezogen auf Daniels ersten Prüflauf (13.12.2026);
-- offen geblieben sind nur zustandsabhängige Beispiele (wartende Zeilen, Nachzügler).
-- NULL bei max = nach oben offen.
-- pflicht = 'N': hängt von der Installation ab (z. B. Wissensbasis); Fehler zählen nicht.

PROMPT 50 Beispiele: gespeicherte Abfrage SQE_STURM

BEGIN
  ctx_query.remove_sqe('SQE_STURM');
EXCEPTION
  WHEN OTHERS THEN NULL;
END;
/

BEGIN
  ctx_query.store_sqe('SQE_STURM', 'Sturm OR Orkan OR Sturmflut');
END;
/

PROMPT 50 Beispiele: Katalog füllen

DELETE FROM ctx_beispiel;

INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (1, 1, q'[Grundlage]', q'[Rolle CTXAPP ist vergeben]', NULL,
  q'[SELECT granted_role FROM user_role_privs WHERE granted_role = 'CTXAPP']',
  1, 1, 'J', q'[Die Rolle erlaubt, Präferenzen anzulegen und Text-Indizes zu bauen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (2, 1, q'[Grundlage]', q'[Rechte auf die CTX-Pakete]', NULL,
  q'[SELECT table_name, privilege FROM user_tab_privs WHERE owner = 'CTXSYS' AND table_name IN ('CTX_DDL', 'CTX_DOC', 'CTX_QUERY', 'CTX_REPORT', 'CTX_THES', 'CTX_OUTPUT')]',
  6, 6, 'J', q'[Direkte Rechte, weil Rollen in gespeichertem PL/SQL (Definer Rights) nicht gelten.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (3, 1, q'[Grundlage]', q'[Directory für die Dateien]', NULL,
  q'[SELECT directory_name, directory_path FROM all_directories WHERE directory_name = 'CTX_DEMO_DATEIEN']',
  1, 1, 'J', q'[Zeigt auf C:\OracleDaten\CTX_DEMO; lesbar für DIRECTORY_DATASTORE und BFILENAME.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (4, 1, q'[Grundlage]', q'[Version von Oracle Text]', NULL,
  q'[SELECT banner FROM all_registry_banners WHERE banner LIKE 'Oracle Text%']',
  1, 1, 'N', q'[Banner der Komponente; CTXSYS.CTX_VERSION ist für CTX_DEMO nicht lesbar.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (5, 2, q'[Präferenzen]', q'[Eigene Präferenzen]', NULL,
  q'[SELECT pre_name, pre_class, pre_object FROM ctx_user_preferences ORDER BY pre_name]',
  11, 11, 'J', q'[Lexer, Wortlisten, Speicher und Datastores aus 20_praeferenzen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (6, 2, q'[Präferenzen]', q'[Attribute des deutschen Lexers]', NULL,
  q'[SELECT prv_attribute, prv_value FROM ctx_user_preference_values WHERE prv_preference = 'CD_LEXER_DE']',
  5, 5, 'J', q'[COMPOSITE und ALTERNATE_SPELLING GERMAN, dazu MIXED_CASE, BASE_LETTER und INDEX_THEMES.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (7, 2, q'[Präferenzen]', q'[Unterlexer des Mehrsprachen-Lexers]', NULL,
  q'[SELECT * FROM ctx_user_sub_lexers]',
  3, 3, 'N', q'[default und german → CD_LEXER_DE, english → CD_LEXER_EN.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (8, 2, q'[Präferenzen]', q'[Stopplisten]', NULL,
  q'[SELECT spl_name, spl_count, spl_type FROM ctx_user_stoplists]',
  2, 2, 'J', q'[Eine deutsche BASIC_STOPLIST und eine MULTI_STOPLIST für Deutsch und Englisch.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (9, 2, q'[Präferenzen]', q'[Deutsche Stoppwörter]', NULL,
  q'[SELECT spw_word FROM ctx_user_stopwords WHERE spw_stoplist = 'CD_STOPP_DE' ORDER BY spw_word]',
  68, 68, 'J', q'[Diese Wörter landen nicht im Index.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (10, 2, q'[Präferenzen]', q'[Section Groups]', NULL,
  q'[SELECT sgp_name, sgp_type FROM ctx_user_section_groups]',
  4, 4, 'J', q'[BASIC (Leuchttürme), HTML und PATH (Handbücher), AUTO (Dateien).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (11, 2, q'[Präferenzen]', q'[Abschnitte der Leuchttürme]', NULL,
  q'[SELECT * FROM ctx_user_sections WHERE sec_section_group = 'CD_SG_LEUCHTTURM']',
  6, 6, 'J', q'[Zonen name, kennung, text und SDATA meer, baujahr, hoehe.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (12, 2, q'[Präferenzen]', q'[Policy zerlegt ein zusammengesetztes Wort]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_dienste.zerlege('Leuchtturmwärter'))]',
  4, 4, 'J', q'[POLICY_TOKENS ohne Index: Mit COMPOSITE GERMAN entstehen auch die Wortteile.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (13, 2, q'[Präferenzen]', q'[Policy und Umschrift]', NULL,
  q'[SELECT * FROM TABLE(ctx_demo_dienste.zerlege('Kälte und Kaelte'))]',
  3, 3, 'J', q'[ALTERNATE_SPELLING GERMAN behandelt ä und ae gleich; „und“ ist ein Stoppwort.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (14, 3, q'[Indexarten]', q'[Text-Indizes des Schemas]', NULL,
  q'[SELECT index_name, ityp_name, domidx_opstatus FROM user_indexes WHERE ityp_owner = 'CTXSYS' ORDER BY index_name]',
  14, 14, 'J', q'[CONTEXT, CTXCAT, CTXRULE und die Suchindizes (SEARCH INDEX).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (15, 3, q'[Indexarten]', q'[Verteilung nach Indextyp]', NULL,
  q'[SELECT ityp_name, COUNT(*) anzahl FROM user_indexes WHERE ityp_owner = 'CTXSYS' GROUP BY ityp_name]',
  4, 4, 'J', q'[Suchindizes laufen intern als eigener Indextyp oder als CONTEXT.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (16, 3, q'[Indexarten]', q'[CONTEXT: ein Wort]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0]',
  16, 16, 'J', q'[Der Grundfall: CONTAINS auf einem CONTEXT-Index.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (17, 3, q'[Indexarten]', q'[SEARCH INDEX (Kurzsyntax ab 21c)]', 'NOTIZ_IX',
  q'[SELECT id, text FROM notiz WHERE CONTAINS(text, 'Tonne') > 0]',
  3, 3, 'J', q'[CREATE SEARCH INDEX ohne Präferenzen; abgefragt wie CONTEXT.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (18, 3, q'[Indexarten]', q'[CTXCAT: Wort]', 'SEEWETTER_CAT_IX',
  q'[SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Sturm', NULL) > 0]',
  5, 5, 'J', q'[CATSEARCH auf einem transaktionalen Katalog-Index.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (19, 3, q'[Indexarten]', q'[CTXCAT: Wort und Gebiet]', 'SEEWETTER_CAT_IX',
  q'[SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Nebel', 'gebiet = ''Elbe''') > 0]',
  4, 4, 'J', q'[Die Strukturbedingung nutzt das Index-Set (Spalte gebiet).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (20, 3, q'[Indexarten]', q'[CTXCAT: Strukturbedingung mit Sortierung]', 'SEEWETTER_CAT_IX',
  q'[SELECT id, ausgabe, windstaerke, text FROM seewetter WHERE CATSEARCH(text, 'See', 'windstaerke >= 7 order by ausgabe desc') > 0]',
  6, 6, 'J', q'[Sortierung im Index-Set statt ORDER BY in SQL.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (21, 3, q'[Indexarten]', q'[CTXCAT: oder]', 'SEEWETTER_CAT_IX',
  q'[SELECT id, gebiet, text FROM seewetter WHERE CATSEARCH(text, 'Schnee | Schneeschauer', NULL) > 0]',
  4, 4, 'J', q'[CATSEARCH kennt eigene Zeichen: | für oder, - für nicht, " für Phrase.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (22, 3, q'[Indexarten]', q'[CTXRULE: welche Regel passt zu einer Meldung]', 'WARNREGEL_IX',
  q'[SELECT id, name FROM warnregel WHERE MATCHES(regel, 'Nordwest 8 bis 9, Sturm, Böen 10. See 5 Meter.') > 0]',
  3, 3, 'J', q'[MATCHES dreht die Suche um: gespeicherte Abfragen gegen ein Dokument.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (23, 3, q'[Indexarten]', q'[CTXRULE über den Dienst]', 'WARNREGEL_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.regeln_fuer((SELECT text FROM seewetter WHERE id = 29)))]',
  1, 1, 'J', q'[Die Meldung kommt als Bindevariable – so arbeitet MATCHES am sichersten.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (24, 3, q'[Indexarten]', q'[JSON: Heimathafen]', 'SCHIFF_JSON_IX',
  q'[SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.heimathafen', 'Husum')]',
  3, 3, 'J', q'[JSON-Suchindex: Volltext in einem Pfad.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (25, 3, q'[Indexarten]', q'[JSON: verschachtelter Pfad]', 'SCHIFF_JSON_IX',
  q'[SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$.besatzung.kapitaen', 'Hansen')]',
  3, 3, 'J', q'[Der Pfad reicht in das Objekt besatzung.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (26, 3, q'[Indexarten]', q'[JSON: ganzes Dokument]', 'SCHIFF_JSON_IX',
  q'[SELECT id, name FROM schiff WHERE JSON_TEXTCONTAINS(daten, '$', 'Kutter')]',
  4, 4, 'J', q'[$ sucht im ganzen JSON-Dokument.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (27, 3, q'[Indexarten]', q'[LOCAL: ein Jahr der Funksprüche]', 'FUNKSPRUCH_IX',
  q'[SELECT id, gesendet, text FROM funkspruch WHERE CONTAINS(text, 'Lotse') > 0 AND gesendet >= DATE '2025-01-01' AND gesendet < DATE '2026-01-01']',
  2, 2, 'J', q'[Partitionierter Index: nur die Partition 2025 wird gelesen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (28, 4, q'[Datenquellen]', q'[MULTI_COLUMN: Treffer im Namen]', 'LEUCHTTURM_IX',
  q'[SELECT id, name FROM leuchtturm WHERE CONTAINS(text, 'Westerhever') > 0]',
  1, 1, 'J', q'[Der Name steht nicht in der Spalte text, wird aber mit indiziert.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (29, 4, q'[Datenquellen]', q'[MULTI_COLUMN: Treffer in der Kennung]', 'LEUCHTTURM_IX',
  q'[SELECT id, name, kennung FROM leuchtturm WHERE CONTAINS(text, 'Blitz') > 0]',
  6, 6, 'J', q'[Auch die Spalte kennung gehört zum virtuellen Dokument.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (30, 4, q'[Datenquellen]', q'[DETAIL: Logbuch mit Nebel]', 'LOGBUCH_IX',
  q'[SELECT id, schiff, jahr FROM logbuch WHERE CONTAINS(inhalt, 'Nebel') > 0]',
  1, 1, 'J', q'[Die Einträge der Detailtabelle bilden ein Dokument je Logbuch.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (31, 4, q'[Datenquellen]', q'[DETAIL: Wörter aus verschiedenen Einträgen]', 'LOGBUCH_IX',
  q'[SELECT id, schiff, jahr FROM logbuch WHERE CONTAINS(inhalt, 'Lotse AND Sturmwarnung') > 0]',
  1, 1, 'J', q'[Lotse und Sturmwarnung stehen in verschiedenen Zeilen desselben Logbuchs.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (32, 4, q'[Datenquellen]', q'[USER_DATASTORE: Sage im Dossier]', 'ORT_DOSSIER_IX',
  q'[SELECT id, name FROM ort WHERE CONTAINS(dossier, 'Klabautermann') > 0]',
  1, 1, 'J', q'[Die Prozedur ctx_demo_dossier setzt Ort, Leuchttürme und Sagen zusammen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (33, 4, q'[Datenquellen]', q'[USER_DATASTORE: Wort nur in Leuchtturm oder Sage]', 'ORT_DOSSIER_IX',
  q'[SELECT id, name FROM ort WHERE CONTAINS(dossier, 'Seeräuber') > 0]',
  2, 2, 'J', q'[In der Ortsbeschreibung kommt das Wort nicht vor.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (34, 4, q'[Datenquellen]', q'[BLOB: Wort aus einem PDF]', 'DOKUMENT_IX',
  q'[SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Mandränke') > 0]',
  1, 1, 'J', q'[AUTO_FILTER holt den Text aus dem PDF.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (35, 4, q'[Datenquellen]', q'[BLOB: Wort aus einem Word-Dokument]', 'DOKUMENT_IX',
  q'[SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Hafenmeister') > 0]',
  1, 1, 'J', q'[Dasselbe für DOCX.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (36, 4, q'[Datenquellen]', q'[BLOB: XML, Text und mehr]', 'DOKUMENT_IX',
  q'[SELECT id, dateiname FROM dokument WHERE CONTAINS(inhalt, 'Tonne') > 0]',
  2, 2, 'J', q'[Treffer in XML- und Textdateien.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (37, 4, q'[Datenquellen]', q'[FORMAT IGNORE: Bild wird nicht indiziert]', 'DOKUMENT_IX',
  q'[SELECT id, dateiname, dateiformat FROM dokument WHERE dateiformat = 'IGNORE']',
  1, 1, 'J', q'[Die Formatspalte schließt das PNG vom Index aus.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (38, 4, q'[Datenquellen]', q'[DIRECTORY_DATASTORE: Datei im Ordner]', 'DATEI_IX',
  q'[SELECT id, dateiname FROM datei WHERE CONTAINS(dateiname, 'Gezeiten') > 0]',
  1, 1, 'J', q'[In der Tabelle steht nur der Dateiname; der Inhalt kommt aus dem Directory.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (39, 4, q'[Datenquellen]', q'[DIRECTORY_DATASTORE: englische Datei]', 'DATEI_IX',
  q'[SELECT id, dateiname FROM datei WHERE CONTAINS(dateiname, 'keeper') > 0]',
  1, 1, 'J', q'[Auch englische Texte, hier mit dem deutschen Lexer indiziert.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (40, 4, q'[Datenquellen]', q'[Gefilterter Text eines PDF]', 'DOKUMENT_IX',
  q'[SELECT dateiname, DBMS_LOB.GETLENGTH(ctx_demo_dienste.filtertext('DOKUMENT_IX', ROWID)) zeichen FROM dokument WHERE dateiname = 'sturmflut_1362.pdf']',
  1, 1, 'J', q'[CTX_DOC.FILTER zeigt, was AUTO_FILTER aus der Datei liest.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (41, 5, q'[Abschnitte]', q'[WITHIN: Wort nur im Text, nicht im Namen]', 'LEUCHTTURM_IX',
  q'[SELECT id, name FROM leuchtturm WHERE CONTAINS(text, 'Leuchtturm WITHIN text') > 0]',
  2, 2, 'J', q'[Ohne WITHIN träfe jeder Turm, weil das Wort im Namen steht.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (42, 5, q'[Abschnitte]', q'[WITHIN: Kennung]', 'LEUCHTTURM_IX',
  q'[SELECT id, name, kennung FROM leuchtturm WHERE CONTAINS(text, 'rot WITHIN kennung') > 0]',
  6, 6, 'J', q'[Nur Feuer mit rotem Sektor.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (43, 5, q'[Abschnitte]', q'[SDATA: Zahl]', 'LEUCHTTURM_IX',
  q'[SELECT id, name, baujahr FROM leuchtturm WHERE CONTAINS(text, 'Leuchtturm AND SDATA(baujahr < 1900)') > 0]',
  10, 10, 'J', q'[SDATA filtert im Index, ohne die Tabelle zu lesen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (44, 5, q'[Abschnitte]', q'[SDATA: Text]', 'LEUCHTTURM_IX',
  q'[SELECT id, name, meer FROM leuchtturm WHERE CONTAINS(text, 'weiß AND SDATA(meer = ''Ostsee'')') > 0]',
  9, 9, 'J', q'[Vergleich auf einem Text-SDATA.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (45, 5, q'[Abschnitte]', q'[Facetten: Treffer je Meer]', 'LEUCHTTURM_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.facetten('LEUCHTTURM_IX', 'Leuchtturm', 'meer'))]',
  2, 2, 'J', q'[CTX_QUERY.RESULT_SET zählt die Treffer je SDATA-Wert (optimized_for SEARCH).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (46, 5, q'[Abschnitte]', q'[Facetten: Treffer je Baujahr]', 'LEUCHTTURM_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.facetten('LEUCHTTURM_IX', 'Blitz', 'baujahr'))]',
  6, 6, 'J', q'[Dieselbe Abfrage nach Baujahr gruppiert.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (47, 5, q'[Abschnitte]', q'[HTML: Wort im Titel]', 'HANDBUCH_HTML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Husum WITHIN titel') > 0]',
  1, 1, 'J', q'[Zone titel = <h1>.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (48, 5, q'[Abschnitte]', q'[HTML: Wort im Hinweis]', 'HANDBUCH_HTML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Lotse WITHIN hinweis') > 0]',
  3, 3, 'J', q'[Zone hinweis = <strong>.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (49, 5, q'[Abschnitte]', q'[HTML: dasselbe Wort überall]', 'HANDBUCH_HTML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(html, 'Lotse') > 0]',
  3, 3, 'J', q'[Zum Vergleich ohne WITHIN.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (50, 5, q'[Abschnitte]', q'[XML: INPATH]', 'HANDBUCH_XML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'Sturm INPATH(/hafen/gefahren)') > 0]',
  5, 5, 'J', q'[Wort in einem bestimmten Pfad (PATH_SECTION_GROUP).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (51, 5, q'[Abschnitte]', q'[XML: HASPATH]', 'HANDBUCH_XML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'HASPATH(/hafen/tankstelle)') > 0]',
  5, 5, 'J', q'[Häfen, deren Handbuch ein Element tankstelle hat.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (52, 5, q'[Abschnitte]', q'[XML: INPATH mit Attribut]', 'HANDBUCH_XML_IX',
  q'[SELECT id, hafen FROM handbuch WHERE CONTAINS(xml, 'Steg INPATH(/hafen/liegeplaetze/liegeplatz[@art="gast"])') > 0]',
  6, 6, 'N', q'[Nur Liegeplätze mit art="gast".]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (53, 5, q'[Abschnitte]', q'[FILTER BY: Text und Spalte]', 'ORT_TEXT_IX',
  q'[SELECT id, name FROM ort WHERE CONTAINS(beschreibung, 'Warft') > 0 AND art = 'Hallig']',
  1, 1, 'J', q'[art ist FILTER-BY-Spalte: Die Bedingung wird im Index geprüft.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (54, 6, q'[Abfragen]', q'[Ein Wort]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut') > 0]',
  8, 8, 'J', q'[Mit COMPOSITE GERMAN zählen auch Wörter, in denen Sturmflut steckt.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (55, 6, q'[Abfragen]', q'[AND]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm AND Insel') > 0]',
  7, 7, 'J', q'[Beide Wörter.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (56, 6, q'[Abfragen]', q'[OR]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Hallig OR Warft') > 0]',
  5, 5, 'J', q'[Eines der Wörter.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (57, 6, q'[Abfragen]', q'[NOT]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm NOT Ostsee') > 0]',
  12, 12, 'J', q'[Ohne das zweite Wort.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (58, 6, q'[Abfragen]', q'[MINUS]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Hafen MINUS Fähre') > 0]',
  7, 7, 'J', q'[Alle mit Hafen; der Score von Fähre wird abgezogen. Fällt er auf 0, fällt der Treffer weg (hier 7 statt 8).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (59, 6, q'[Abfragen]', q'[ACCUM]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Möwe ACCUM Seehund') > 0]',
  3, 3, 'J', q'[Wie OR, aber wer beide hat, bekommt mehr Punkte.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (60, 6, q'[Abfragen]', q'[Bindestrich ohne Klammern]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Nord-Ostsee-Kanal') > 0]',
  0, 0, 'J', q'[Achtung: - ist der MINUS-Operator: Nord minus Ostsee minus Kanal. Jeder Treffer verliert seinen Score – es bleibt nichts.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (61, 6, q'[Abfragen]', q'[Bindestrich in Klammern]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, '{Nord-Ostsee-Kanal}') > 0]',
  3, 3, 'J', q'[{…} maskiert die Operatoren: Phrase Nord Ostsee Kanal.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (62, 6, q'[Abfragen]', q'[Phrase]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Deutschen Bucht') > 0]',
  1, 1, 'J', q'[Mehrere Wörter ohne Operator sind eine Phrase.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (63, 6, q'[Abfragen]', q'[NEAR]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'NEAR((Deich, Sturmflut), 6)') > 0]',
  4, 4, 'J', q'[Beide Wörter nah beieinander.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (64, 6, q'[Abfragen]', q'[NEAR mit Reihenfolge]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'NEAR((Sturmflut, Deich), 6, TRUE)') > 0]',
  1, 1, 'J', q'[Sturmflut vor Deich.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (65, 6, q'[Abfragen]', q'[Platzhalter am Ende]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Leucht%') > 0]',
  20, 20, 'J', q'[Präfix-Index (PREFIX_INDEX) beschleunigt das.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (66, 6, q'[Abfragen]', q'[Platzhalter am Anfang]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, '%turm') > 0]',
  18, 18, 'J', q'[Teilwort-Index (SUBSTRING_INDEX) beschleunigt das.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (67, 6, q'[Abfragen]', q'[Unschärfe]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, '?Leuchtturn') > 0]',
  20, 20, 'J', q'[Tippfehler: findet Leuchtturm.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (68, 6, q'[Abfragen]', q'[Stamm]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, '$fahren') > 0]',
  12, 12, 'J', q'[Deutscher Stemmer: fahren, fährt, fuhren, gefahren.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (69, 6, q'[Abfragen]', q'[Klang]', 'SAGE_IX',
  q'[SELECT id, titel FROM sage WHERE CONTAINS(text, '!Störtebecker') > 0]',
  1, 1, 'J', q'[Soundex: ähnlich klingende Namen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (70, 6, q'[Abfragen]', q'[Umschrift ae = ä]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Kaelte') > 0]',
  2, 2, 'J', q'[Findet Kälte und Kaelte (ALTERNATE_SPELLING GERMAN).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (71, 6, q'[Abfragen]', q'[Umschrift ss = ß]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Straße') > 0]',
  2, 2, 'J', q'[Findet Straße und Strasse.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (72, 6, q'[Abfragen]', q'[Wortteil]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Wärter') > 0]',
  0, 0, 'J', q'[In 21c kein Treffer: Die Abfrage nach dem bloßen Wortteil findet Leuchtturmwärter nicht, obwohl die Policy das Wort zerlegt (Beispiel 12).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (73, 6, q'[Abfragen]', q'[Gewichtung]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut*3 ACCUM Deich') > 0]',
  9, 9, 'J', q'[Sturmflut zählt dreifach.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (74, 6, q'[Abfragen]', q'[Schwelle]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut > 20') > 0]',
  0, 0, 'J', q'[Nur Treffer mit Score über 20.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (75, 6, q'[Abfragen]', q'[Sortiert nach Score]', 'ORT_TEXT_IX',
  q'[SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, 'Sturm', 1) > 0 ORDER BY SCORE(1) DESC]',
  2, 2, 'J', q'[SCORE(1) gehört zum Label 1 in CONTAINS.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (76, 6, q'[Abfragen]', q'[Query-Template mit Lockerung]', 'ORT_TEXT_IX',
  q'[SELECT id, name, SCORE(1) punkte FROM ort WHERE CONTAINS(beschreibung, '<query><textquery grammar="CONTEXT"><progression><seq>Seehund</seq><seq>Seehund%</seq><seq>?Seehund</seq></progression></textquery><score datatype="INTEGER"/></query>', 1) > 0 ORDER BY SCORE(1) DESC]',
  4, 4, 'J', q'[Erst genau, dann Präfix, dann unscharf – in einem Aufruf.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (77, 6, q'[Abfragen]', q'[Gespeicherte Abfrage (SQE)]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'SQE(SQE_STURM)') > 0]',
  10, 10, 'J', q'[SQE_STURM = Sturm OR Orkan OR Sturmflut.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (78, 6, q'[Abfragen]', q'[Englisch mit Sprache im Template]', 'SAGE_IX',
  q'[SELECT id, titel FROM sage WHERE CONTAINS(text, '<query><textquery lang="english" grammar="CONTEXT">$sail</textquery></query>') > 0]',
  1, 1, 'J', q'[lang wählt den englischen Unterlexer: sail, sailing, sailed.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (79, 6, q'[Abfragen]', q'[Beide Sprachen]', 'SAGE_IX',
  q'[SELECT id, titel, sprache FROM sage WHERE CONTAINS(text, 'Rungholt') > 0]',
  2, 2, 'J', q'[Die deutsche und die englische Sage.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (80, 6, q'[Abfragen]', q'[Englisches Wort]', 'SAGE_IX',
  q'[SELECT id, titel, sprache FROM sage WHERE CONTAINS(text, 'lighthouse') > 0]',
  1, 1, 'J', q'[Englische Sage, englischer Lexer.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (81, 6, q'[Abfragen]', q'[ABOUT (braucht die Wissensbasis)]', 'SAGE_IX',
  q'[SELECT id, titel FROM sage WHERE CONTAINS(text, '<query><textquery lang="english" grammar="CONTEXT">about(storm)</textquery></query>') > 0]',
  2, 2, 'N', q'[Nur Englisch und Französisch; ohne Wissensbasis ein Fehler.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (82, 6, q'[Abfragen]', q'[Treffer zählen ohne Abfrage]', 'ORT_TEXT_IX',
  q'[SELECT ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') treffer FROM dual WHERE ctx_demo_dienste.treffer('ORT_TEXT_IX', 'Sturmflut') = (SELECT COUNT(*) FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut') > 0)]',
  1, 1, 'J', q'[CTX_QUERY.COUNT_HITS liefert dieselbe Zahl wie die Abfrage.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (83, 6, q'[Abfragen]', q'[Abfrage erklären]', 'ORT_TEXT_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.erklaere('ORT_TEXT_IX', 'Leuchtturm AND (Sturm OR Flut)'))]',
  5, 5, 'J', q'[CTX_QUERY.EXPLAIN als Baum: Grundlage für die Werkbank in Phase 22.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (84, 7, q'[Thesaurus]', q'[Thesaurus vorhanden]', NULL,
  q'[SELECT ths_name FROM ctx_user_thesauri]',
  1, 1, 'N', q'[Thesaurus KUESTE aus 35_thesaurus.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (85, 7, q'[Thesaurus]', q'[Synonyme als Text]', NULL,
  q'[SELECT ctx_thes.syn('Leuchtturm', 'KUESTE') synonyme FROM dual]',
  1, 1, 'J', q'[CTX_THES.SYN liefert {LEUCHTTURM}|{LEUCHTFEUER}.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (86, 7, q'[Thesaurus]', q'[Unterbegriffe als Text]', NULL,
  q'[SELECT ctx_thes.nt('Schiff', 2, 'KUESTE') unterbegriffe FROM dual]',
  1, 1, 'J', q'[Zwei Stufen nach unten.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (87, 7, q'[Thesaurus]', q'[SYN in der Abfrage]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'SYN(Leuchtfeuer, KUESTE)') > 0]',
  19, 19, 'J', q'[Leuchtfeuer oder Leuchtturm.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (88, 7, q'[Thesaurus]', q'[NT: Unterbegriffe]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'NT(Schiff, 2, KUESTE)') > 0]',
  10, 10, 'J', q'[Schiff, Segelschiff, Kutter, Fähre, Frachter, Kogge, Ewer.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (89, 7, q'[Thesaurus]', q'[BT: Oberbegriff]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'BT(Kogge, 1, KUESTE)') > 0]',
  2, 2, 'J', q'[Kogge oder Segelschiff.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (90, 7, q'[Thesaurus]', q'[RT: verwandt]', 'ORT_TEXT_IX',
  q'[SELECT id, name, art FROM ort WHERE CONTAINS(beschreibung, 'RT(Watt, KUESTE)') > 0]',
  6, 6, 'J', q'[Watt oder Priel.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (91, 7, q'[Thesaurus]', q'[SYN in den Sagen]', 'SAGE_IX',
  q'[SELECT id, titel FROM sage WHERE CONTAINS(text, 'SYN(Mandränke, KUESTE)') > 0]',
  3, 3, 'J', q'[Mandränke oder Sturmflut.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (92, 8, q'[Dokumentdienste]', q'[Ausschnitt (SNIPPET)]', 'ORT_TEXT_IX',
  q'[SELECT id, name, ctx_demo_dienste.snippet('ORT_TEXT_IX', ROWID, 'Sturmflut') ausschnitt FROM ort WHERE CONTAINS(beschreibung, 'Sturmflut') > 0]',
  8, 8, 'J', q'[Treffer mit « » markiert.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (93, 8, q'[Dokumentdienste]', q'[Markierung mit CHR(1)/CHR(2)]', 'SAGE_IX',
  q'[SELECT id, ctx_demo_dienste.markup('SAGE_IX', ROWID, 'Rungholt', CHR(1), CHR(2)) text FROM sage WHERE id = 1]',
  1, 1, 'J', q'[Dieselben Trennzeichen wie im DocumentSearchStudio – für die Werkbank.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (94, 8, q'[Dokumentdienste]', q'[Markierung lesbar]', 'SAGE_IX',
  q'[SELECT id, titel, ctx_demo_dienste.markup('SAGE_IX', ROWID, 'Sturmflut') text FROM sage WHERE CONTAINS(text, 'Sturmflut') > 0]',
  3, 3, 'J', q'[Ganzer Text mit « ».]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (95, 8, q'[Dokumentdienste]', q'[Wörter eines Dokuments]', 'ORT_TEXT_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.tokens('ORT_TEXT_IX', (SELECT ROWID FROM ort WHERE id = 2)))]',
  32, 32, 'J', q'[CTX_DOC.TOKENS: so liegt Westerhever im Index.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (96, 8, q'[Dokumentdienste]', q'[Ausschnitt aus einem PDF]', 'DOKUMENT_IX',
  q'[SELECT id, dateiname, ctx_demo_dienste.snippet('DOKUMENT_IX', ROWID, 'Rungholt') ausschnitt FROM dokument WHERE CONTAINS(inhalt, 'Rungholt') > 0]',
  1, 1, 'J', q'[SNIPPET funktioniert auch auf gefilterten Dateien.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (97, 8, q'[Dokumentdienste]', q'[Vorschau ohne Index]', NULL,
  q'[SELECT ctx_demo_dienste.vorschau('Der Leuchtturmwärter sah die Sturmflut kommen.', 'Sturmflut') vorschau FROM dual]',
  1, 1, 'J', q'[CTX_DOC.POLICY_SNIPPET mit der Policy CD_POLICY_DE.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (98, 8, q'[Dokumentdienste]', q'[Wörter im Index blättern]', 'ORT_TEXT_IX',
  q'[SELECT * FROM TABLE(ctx_demo_dienste.woerter('ORT_TEXT_IX', 'leuchtturm', 10))]',
  10, 10, 'J', q'[CTX_QUERY.BROWSE_WORDS: Nachbarn im Wörterverzeichnis mit Dokumentzahl.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (99, 8, q'[Dokumentdienste]', q'[Beschreibung eines Index]', 'ORT_TEXT_IX',
  q'[SELECT ctx_demo_dienste.beschreibung('ORT_TEXT_IX') bericht FROM dual]',
  1, 1, 'J', q'[CTX_REPORT.DESCRIBE_INDEX.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (100, 8, q'[Dokumentdienste]', q'[Skript eines Index]', 'LEUCHTTURM_IX',
  q'[SELECT ctx_demo_dienste.skript('LEUCHTTURM_IX') skript FROM dual]',
  1, 1, 'J', q'[CTX_REPORT.CREATE_INDEX_SCRIPT: Präferenzen und CREATE INDEX zum Nachbauen.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (101, 8, q'[Dokumentdienste]', q'[Größe eines Index]', 'ORT_TEXT_IX',
  q'[SELECT ctx_demo_dienste.groesse('ORT_TEXT_IX') bericht FROM dual]',
  1, 1, 'J', q'[CTX_REPORT.INDEX_SIZE.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (102, 9, q'[Pflege]', q'[Text-Indizes im Überblick]', NULL,
  q'[SELECT * FROM ctx_user_indexes]',
  16, 16, 'J', q'[Status, Art und Synchronisierung je Index.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (103, 9, q'[Pflege]', q'[Synchronisierung je Index]', NULL,
  q'[SELECT idx_name, idx_type, idx_sync_type, idx_sync_interval FROM ctx_user_indexes ORDER BY idx_name]',
  16, 16, 'N', q'[ON COMMIT, EVERY oder von Hand (in 21c kein MAINTENANCE AUTO).]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (104, 9, q'[Pflege]', q'[Wartende Zeilen]', NULL,
  q'[SELECT pnd_index_name, pnd_partition_name, COUNT(*) anzahl FROM ctx_user_pending GROUP BY pnd_index_name, pnd_partition_name]',
  0, NULL, 'N', q'[Vor 70_pflege warten die Nachzügler von FUNKSPRUCH.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (105, 9, q'[Pflege]', q'[Nachzügler noch nicht im Index]', 'FUNKSPRUCH_IX',
  q'[SELECT f.id, f.text FROM funkspruch f WHERE f.id > 100 AND NOT EXISTS (SELECT 1 FROM funkspruch g WHERE g.id = f.id AND CONTAINS(g.text, 'Lotse OR Nebel OR Sturm OR Winterlager') > 0)]',
  0, 6, 'J', q'[6 vor dem SYNC in 70_pflege, danach 0.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (106, 9, q'[Pflege]', q'[Fehler beim Indizieren]', NULL,
  q'[SELECT * FROM ctx_user_index_errors]',
  0, 0, 'J', q'[Leer, wenn alle Dokumente gelesen werden konnten.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (107, 9, q'[Pflege]', q'[Hilfstabellen DR$]', NULL,
  q'[SELECT table_name FROM user_tables WHERE table_name LIKE 'DR$%' OR table_name LIKE 'DR#%' ORDER BY table_name]',
  130, 130, 'J', q'[$I Wörter, $K/$R Schlüssel, $N gelöschte Dokumente, $C wartende Änderungen …]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (108, 9, q'[Pflege]', q'[Partitionen des lokalen Index]', 'FUNKSPRUCH_IX',
  q'[SELECT partition_name, status, domidx_opstatus FROM user_ind_partitions WHERE index_name = 'FUNKSPRUCH_IX']',
  4, 4, 'J', q'[Eine Index-Partition je Tabellenpartition.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (109, 9, q'[Pflege]', q'[Job für SYNC EVERY]', 'SAGE_IX',
  q'[SELECT idx_name, idx_sync_type, idx_sync_interval, idx_sync_jobname FROM ctx_user_indexes WHERE idx_name = 'SAGE_IX' AND idx_sync_jobname IS NOT NULL]',
  1, 1, 'J', q'[Der Job für SYNC EVERY gehört seit 21c CTXSYS; USER_SCHEDULER_JOBS zeigt ihn nicht, CTX_USER_INDEXES nennt ihn.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (110, 10, q'[Text + Raum]', q'[Leuchttürme im Umkreis von 37 km um Husum]', 'ORT_TEXT_IX',
  q'[SELECT id, name, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0 AND SDO_WITHIN_DISTANCE(geometrie, SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.05, 54.48, NULL), NULL, NULL), 'distance=37 unit=KM') = 'TRUE']',
  2, 2, 'J', q'[Text und Raum in einer Abfrage – auf der Karte.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (111, 10, q'[Text + Raum]', q'[Leuchttürme nach Entfernung von Kiel]', 'ORT_TEXT_IX',
  q'[SELECT id, name, ROUND(SDO_GEOM.SDO_DISTANCE(geometrie, SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(10.14, 54.32, NULL), NULL, NULL), 0.05, 'unit=KM')) km, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Leuchtturm') > 0 ORDER BY km]',
  16, 16, 'J', q'[Sortiert nach Entfernung.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (112, 10, q'[Text + Raum]', q'[Häfen im Kasten westliche Ostsee]', 'ORT_TEXT_IX',
  q'[SELECT id, name, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Hafen') > 0 AND SDO_ANYINTERACT(geometrie, SDO_GEOMETRY(2003, 8307, NULL, SDO_ELEM_INFO_ARRAY(1, 1003, 1), SDO_ORDINATE_ARRAY(9.8, 53.8, 11.5, 53.8, 11.5, 54.8, 9.8, 54.8, 9.8, 53.8))) = 'TRUE']',
  4, 4, 'J', q'[Vieleck aus Länge/Breite (gegen den Uhrzeigersinn) als Suchfenster.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (113, 10, q'[Text + Raum]', q'[Dossier und Umkreis]', 'ORT_DOSSIER_IX',
  q'[SELECT id, name, geometrie FROM ort WHERE CONTAINS(dossier, 'Sturm') > 0 AND SDO_WITHIN_DISTANCE(geometrie, SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.05, 54.48, NULL), NULL, NULL), 'distance=45 unit=KM') = 'TRUE']',
  2, 2, 'J', q'[Auch der USER_DATASTORE lässt sich mit Spatial kombinieren.]');
INSERT INTO ctx_beispiel (nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung) VALUES (114, 10, q'[Text + Raum]', q'[Score und Entfernung]', 'ORT_TEXT_IX',
  q'[SELECT id, name, SCORE(1) punkte, ROUND(SDO_GEOM.SDO_DISTANCE(geometrie, SDO_GEOMETRY(2001, 8307, SDO_POINT_TYPE(9.05, 54.48, NULL), NULL, NULL), 0.05, 'unit=KM')) km, geometrie FROM ort WHERE CONTAINS(beschreibung, 'Hallig OR Warft', 1) > 0 ORDER BY SCORE(1) DESC]',
  5, 5, 'J', q'[Grundlage für die Score-Farbe auf der Karte (Phase 23).]');

COMMIT;

SELECT modul, thema, COUNT(*) beispiele FROM ctx_beispiel GROUP BY modul, thema ORDER BY modul;
