-- ============================================================================
-- CTX_DEMO – Präferenzen, Stopplisten, Section Groups, Datastores, Policies, Index-Set
-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 10_tabellen)
-- ============================================================================

PROMPT 20 Präferenzen: vorhandene Text-Indizes und Präferenzen entfernen (Neulauf)
DECLARE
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

PROMPT Stopplisten: deutsch und mehrsprachig
BEGIN
  ctx_ddl.create_stoplist('CD_STOPP_DE', 'BASIC_STOPLIST');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'aber');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'alle');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'als');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'am');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'an');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'auch');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'auf');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'aus');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'bei');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'bin');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'bis');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'da');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'dann');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'das');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'dass');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'dem');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'den');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'der');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'des');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'die');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'doch');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'dort');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'du');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'durch');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ein');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'eine');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'einem');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'einen');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'einer');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'eines');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'er');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'es');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'für');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'hat');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'hatte');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ich');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ihr');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'im');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'in');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ins');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ist');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'mit');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'nach');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'noch');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'nur');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'ob');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'oder');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'sein');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'sich');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'sie');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'so');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'um');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'und');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'uns');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'vom');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'von');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'vor');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'war');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'waren');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'was');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'wie');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'wir');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'wird');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'wurde');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'zu');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'zum');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'zur');
  ctx_ddl.add_stopword('CD_STOPP_DE', 'über');

  ctx_ddl.create_stoplist('CD_STOPP_MULTI', 'MULTI_STOPLIST');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'aber', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'alle', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'als', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'am', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'an', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'auch', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'auf', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'aus', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'bei', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'bin', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'bis', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'da', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'dann', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'das', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'dass', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'dem', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'den', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'der', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'des', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'die', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'doch', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'dort', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'du', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'durch', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ein', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'eine', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'einem', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'einen', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'einer', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'eines', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'er', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'es', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'für', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'hat', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'hatte', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ich', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ihr', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'im', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'in', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ins', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ist', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'mit', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'nach', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'noch', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'nur', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'ob', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'oder', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'sein', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'sich', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'sie', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'so', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'um', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'und', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'uns', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'vom', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'von', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'vor', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'war', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'waren', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'was', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'wie', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'wir', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'wird', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'wurde', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'zu', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'zum', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'zur', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'über', 'GERMAN');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'a', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'an', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'and', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'are', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'as', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'at', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'be', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'but', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'by', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'for', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'from', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'had', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'has', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'he', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'her', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'his', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'in', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'into', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'is', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'it', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'its', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'of', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'on', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'or', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'that', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'the', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'their', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'there', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'they', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'this', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'to', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'was', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'we', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'were', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'when', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'which', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'who', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'will', 'ENGLISH');
  ctx_ddl.add_stopword('CD_STOPP_MULTI', 'with', 'ENGLISH');
END;
/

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
