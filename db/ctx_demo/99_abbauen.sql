-- ============================================================================
-- CTX_DEMO – alles wieder abbauen
-- Oracle_Developer, Phase 20 (Oracle Text)
--
-- Teil A als CTX_DEMO: Tabellen (mit allen Text-Indizes), Präferenzen, Section Groups,
--                      Stopplisten, Index-Set, Policies, Thesaurus und SQE entfernen;
--                      dazu der Nachtrag (Phase 27): CTX_DEMO_LERNEN, Extraktions-Policies,
--                      Meldungen, Ergebnisse von Klassifikation und Clustering.
-- Teil B als DBA:      Benutzer und Directory löschen.
-- Die Dateien in C:\OracleDaten\CTX_DEMO bleiben liegen.
-- ============================================================================

-- ---------------------------------------------------------------------------- Teil A (CTX_DEMO)
PROMPT 99 Abbauen, Teil A: Objekte von Oracle Text in CTX_DEMO entfernen

DECLARE
  PROCEDURE weg(p_sql VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE p_sql;
    DBMS_OUTPUT.PUT_LINE('ok    ' || p_sql);
  EXCEPTION
    WHEN OTHERS THEN
      DBMS_OUTPUT.PUT_LINE('offen ' || p_sql || ' – ' || SQLERRM);
  END;
BEGIN
  -- Nachtrag (Phase 27): Paket, Policies, Ergebnis- und Datentabellen
  weg('DROP PACKAGE ctx_demo_lernen');
  FOR p IN (SELECT epl_name FROM ctx_user_extract_policies) LOOP
    weg('BEGIN ctx_entity.drop_extract_policy(''' || p.epl_name || '''); END;');
  END LOOP;
  FOR t IN (SELECT table_name FROM user_tables
             WHERE table_name IN ('KLASSE_REGEL', 'KLASSE_SVM', 'CLUSTER_DOK', 'CLUSTER_GRUPPE',
                                  'MELDUNG_KATEGORIE', 'MELDUNG', 'MELDUNG_EN', 'KATEGORIE')) LOOP
    weg('DROP TABLE "' || t.table_name || '" CASCADE CONSTRAINTS PURGE');
  END LOOP;
  FOR t IN (SELECT table_name FROM user_tables
             WHERE table_name IN ('CTX_BEISPIEL', 'CTX_ERKLAERUNG', 'FUNKSPRUCH', 'NOTIZ', 'SCHIFF', 'WARNREGEL',
                                  'SEEWETTER', 'DATEI', 'DOKUMENT', 'HANDBUCH', 'SAGE', 'LOGBUCH_EINTRAG',
                                  'LOGBUCH', 'LEUCHTTURM', 'ORT')) LOOP
    weg('DROP TABLE "' || t.table_name || '" CASCADE CONSTRAINTS PURGE');
  END LOOP;
  weg('DELETE FROM user_sdo_geom_metadata WHERE table_name = ''ORT''');
  weg('BEGIN ctx_query.remove_sqe(''SQE_STURM''); END;');
  weg('BEGIN ctx_ddl.drop_policy(''CD_POLICY_DE''); END;');
  weg('BEGIN ctx_ddl.drop_policy(''CD_POLICY_EN''); END;');
  weg('BEGIN ctx_ddl.drop_index_set(''CD_SET_SEEWETTER''); END;');
  weg('BEGIN ctx_thes.drop_thesaurus(''KUESTE''); END;');
  FOR p IN (SELECT pre_name FROM ctx_user_preferences) LOOP
    weg('BEGIN ctx_ddl.drop_preference(''' || p.pre_name || '''); END;');
  END LOOP;
  FOR g IN (SELECT sgp_name FROM ctx_user_section_groups) LOOP
    weg('BEGIN ctx_ddl.drop_section_group(''' || g.sgp_name || '''); END;');
  END LOOP;
  FOR l IN (SELECT spl_name FROM ctx_user_stoplists) LOOP
    weg('BEGIN ctx_ddl.drop_stoplist(''' || l.spl_name || '''); END;');
  END LOOP;
  COMMIT;
END;
/

-- ---------------------------------------------------------------------------- Teil B (DBA)
-- Als DBA in der PDB hinter DB02 ausführen. Zum Ausführen die Kommentarzeichen entfernen.
-- DROP USER ctx_demo CASCADE;
-- DROP DIRECTORY ctx_demo_dateien;
