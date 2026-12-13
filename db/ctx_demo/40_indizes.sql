-- ============================================================================
-- CTX_DEMO – 14 Text-Indizes und ein räumlicher Index
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: CTX_DEMO (nach 35_thesaurus)
--
-- Synchronisierung in 21c (MAINTENANCE AUTO gibt es erst ab 23ai):
--   ON COMMIT  – sofort mit der Transaktion
--   EVERY      – Scheduler-Job (braucht CREATE JOB), hier SAGE_IX alle 5 Minuten
--   MANUAL     – von Hand mit CTX_DDL.SYNC_INDEX (DATEI_IX, WARNREGEL_IX, FUNKSPRUCH_IX)
-- Am Ende kommen sechs Funksprüche dazu, die absichtlich auf SYNC warten (siehe 70_pflege).
-- ============================================================================

PROMPT 40 Indizes: vorhandene Indizes entfernen (Neulauf)

DECLARE
  PROCEDURE weg(p_index VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP INDEX ' || p_index;
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -1418 THEN
        RAISE;
      END IF;
  END;
BEGIN
  FOR i IN (SELECT index_name FROM user_indexes WHERE ityp_owner IN ('CTXSYS', 'MDSYS')) LOOP
    weg('"' || i.index_name || '"');
  END LOOP;
  DELETE FROM funkspruch WHERE id > 100;
  COMMIT;
END;
/

PROMPT 40 Indizes: ORT_GEOM_SIX (räumlich, für Text + Raum)

CREATE INDEX ort_geom_six ON ort (geometrie)
  INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2
  PARAMETERS ('layer_gtype=POINT');

PROMPT 40 Indizes: ORT_TEXT_IX – CONTEXT, deutscher Lexer, FILTER BY art

CREATE INDEX ort_text_ix ON ort (beschreibung)
  INDEXTYPE IS CTXSYS.CONTEXT
  FILTER BY art
  PARAMETERS ('LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de STORAGE cd_speicher SYNC (ON COMMIT)');

PROMPT 40 Indizes: ORT_DOSSIER_IX – USER_DATASTORE (Prozedur ctx_demo_dossier)

CREATE INDEX ort_dossier_ix ON ort (dossier)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('DATASTORE cd_ds_dossier LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: LEUCHTTURM_IX – MULTI_COLUMN_DATASTORE, Zonen und SDATA

CREATE INDEX leuchtturm_ix ON leuchtturm (text)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('DATASTORE cd_ds_leuchtturm SECTION GROUP cd_sg_leuchtturm LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: LOGBUCH_IX – DETAIL_DATASTORE (Einträge je Logbuch)

CREATE INDEX logbuch_ix ON logbuch (inhalt)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('DATASTORE cd_ds_logbuch LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: SAGE_IX – MULTI_LEXER mit Sprachspalte, SYNC EVERY 5 Minuten

CREATE INDEX sage_ix ON sage (text)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('LEXER cd_lexer_multi LANGUAGE COLUMN sprache WORDLIST cd_wortliste_auto STOPLIST cd_stopp_multi SYNC (EVERY "FREQ=MINUTELY;INTERVAL=5")');

PROMPT 40 Indizes: HANDBUCH_HTML_IX – HTML_SECTION_GROUP

CREATE INDEX handbuch_html_ix ON handbuch (html)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('SECTION GROUP cd_sg_html LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: HANDBUCH_XML_IX – PATH_SECTION_GROUP

CREATE INDEX handbuch_xml_ix ON handbuch (xml)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('SECTION GROUP cd_sg_xml LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: DOKUMENT_IX – BLOB mit AUTO_FILTER und Formatspalte

CREATE INDEX dokument_ix ON dokument (inhalt)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('FILTER ctxsys.auto_filter FORMAT COLUMN dateiformat SECTION GROUP cd_sg_auto LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (ON COMMIT)');

PROMPT 40 Indizes: DATEI_IX – DIRECTORY_DATASTORE, SYNC von Hand

CREATE INDEX datei_ix ON datei (dateiname)
  INDEXTYPE IS CTXSYS.CONTEXT
  PARAMETERS ('DATASTORE cd_ds_datei FILTER ctxsys.auto_filter SECTION GROUP cd_sg_auto LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (MANUAL)');

PROMPT 40 Indizes: SEEWETTER_CAT_IX – CTXCAT mit Index-Set

CREATE INDEX seewetter_cat_ix ON seewetter (text)
  INDEXTYPE IS CTXSYS.CTXCAT
  PARAMETERS ('INDEX SET cd_set_seewetter LEXER cd_lexer_de WORDLIST cd_wortliste_cat STOPLIST cd_stopp_de');

PROMPT 40 Indizes: WARNREGEL_IX – CTXRULE (gespeicherte Abfragen)

CREATE INDEX warnregel_ix ON warnregel (regel)
  INDEXTYPE IS CTXSYS.CTXRULE
  PARAMETERS ('LEXER cd_lexer_de WORDLIST cd_wortliste_cat');

PROMPT 40 Indizes: SCHIFF_JSON_IX – JSON-Suchindex

CREATE SEARCH INDEX schiff_json_ix ON schiff (daten) FOR JSON;

PROMPT 40 Indizes: NOTIZ_IX – SEARCH INDEX in Kurzsyntax

CREATE SEARCH INDEX notiz_ix ON notiz (text) PARAMETERS ('SYNC (ON COMMIT)');

PROMPT 40 Indizes: FUNKSPRUCH_IX – lokal partitioniert, SYNC von Hand

CREATE INDEX funkspruch_ix ON funkspruch (text)
  INDEXTYPE IS CTXSYS.CONTEXT
  LOCAL
  PARAMETERS ('LEXER cd_lexer_de WORDLIST cd_wortliste_de STOPLIST cd_stopp_de SYNC (MANUAL)');

PROMPT 40 Indizes: Nachzügler – sechs Funksprüche nach dem Index, sie warten auf SYNC

INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (101, TO_DATE('2026-12-01 07:00', 'YYYY-MM-DD HH24:MI'), 'DCAL', q'[Lotse an Bord, Albatros läuft nach Brunsbüttel.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (102, TO_DATE('2026-12-02 11:30', 'YYYY-MM-DD HH24:MI'), 'DAKS', q'[Seefalke im Nebel vor Husum.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (103, TO_DATE('2026-12-03 14:45', 'YYYY-MM-DD HH24:MI'), 'DBNM', q'[Möwe meldet Sturm über der Kieler Bucht.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (104, TO_DATE('2026-12-04 08:10', 'YYYY-MM-DD HH24:MI'), 'DFWS', q'[Wissemara im Winterlager, Lotse nicht nötig.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (105, TO_DATE('2026-12-05 19:00', 'YYYY-MM-DD HH24:MI'), 'DCAL', q'[Albatros fordert Lotse für den Nord-Ostsee-Kanal an.]');
INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (106, TO_DATE('2026-12-06 06:30', 'YYYY-MM-DD HH24:MI'), 'DAKS', q'[Nebel im Watt, Seefalke wartet auf Sicht.]');
COMMIT;

PROMPT 40 Indizes: Kontrolle

SELECT index_name, ityp_owner, ityp_name, domidx_status, domidx_opstatus, status
  FROM user_indexes
 WHERE ityp_owner IN ('CTXSYS', 'MDSYS')
 ORDER BY index_name;

SELECT err_index_name, err_timestamp, err_textkey, err_text FROM ctx_user_index_errors;
