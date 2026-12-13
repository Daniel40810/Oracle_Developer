-- ============================================================================
-- CTX_DEMO – Nachtrag: Clustering mit CTX_CLS.CLUSTERING (K-Means)
-- Oracle_Developer, Phase 27 (Klassifikation, Clustering, Entitäten)
-- Ausführen als: CTX_DEMO (nach 80_meldungen)
--
-- Gruppiert alle 96 Meldungen ohne Vorgabe in höchstens acht Blattgruppen. Die Kategorien
-- kennt das Verfahren nicht – Beispiel „Gruppen gegen Kategorien“ zeigt, wie gut es trifft.
-- CLUSTERING legt beide Tabellen selbst an:
--   CLUSTER_DOK     docid, clusterid (-1 = Sonstiges), score
--   CLUSTER_GRUPPE  clusterid, descript, label, sze, quality_score, parent (0 = keine)
-- Neulauf: löscht beide Tabellen und gruppiert neu (schreibt nur diese Tabellen).
--
-- CLUSTERING baut intern ein Data-Mining-Modell (drvodm.odm_genmodel). Im ersten Lauf (Sitzung
-- deutsch, Dezimalkomma) endete das mit ORA-00936 „Ausdruck fehlt“ – vermutlich setzt Oracle Text
-- Kommazahlen als Text in eine SQL-Anweisung, und ',01' ist dort kein Ausdruck. Darum läuft
-- CLUSTERING mit Dezimalpunkt; danach gilt wieder die Einstellung der Sitzung.
-- ============================================================================

PROMPT 82 Clustering: Präferenz CD_CLUSTER (KMEAN_CLUSTERING, acht Gruppen)

BEGIN
  FOR p IN (SELECT pre_name FROM ctx_user_preferences WHERE pre_name = 'CD_CLUSTER') LOOP
    ctx_ddl.drop_preference(p.pre_name);
  END LOOP;
  ctx_ddl.create_preference('CD_CLUSTER', 'KMEAN_CLUSTERING');
  -- Vorgabe wären 200 Blattgruppen – für 96 Meldungen viel zu viele
  ctx_ddl.set_attribute('CD_CLUSTER', 'CLUSTER_NUM', '8');
  ctx_ddl.set_attribute('CD_CLUSTER', 'MAX_DOCTERMS', '30');
  ctx_ddl.set_attribute('CD_CLUSTER', 'TOKEN_ON', 'TRUE');
  ctx_ddl.set_attribute('CD_CLUSTER', 'THEME_ON', 'FALSE');
END;
/

PROMPT 82 Clustering: alte Ergebnistabellen entfernen (Neulauf)

DECLARE
  PROCEDURE weg(p_tabelle VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP TABLE ' || p_tabelle || ' PURGE';
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -942 THEN
        RAISE;
      END IF;
  END;
BEGIN
  weg('cluster_dok');
  weg('cluster_gruppe');
END;
/

PROMPT 82 Clustering: gruppieren (CPU-lastig, bei 96 Meldungen wenige Sekunden)

-- Sitzung und Wörter vorab: so lässt sich ein Fehler einordnen
SELECT parameter, value FROM nls_session_parameters
 WHERE parameter IN ('NLS_LANGUAGE', 'NLS_TERRITORY', 'NLS_NUMERIC_CHARACTERS') ORDER BY parameter;

SELECT COUNT(*) woerter, COUNT(CASE WHEN n >= 2 THEN 1 END) in_zwei_oder_mehr_meldungen
  FROM (SELECT token_text, SUM(token_count) n FROM dr$meldung_ix$i WHERE token_type = 0 GROUP BY token_text);

DECLARE
  l_zeichen VARCHAR2(10);
  PROCEDURE zeichen(p_wert VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'ALTER SESSION SET NLS_NUMERIC_CHARACTERS = ''' || p_wert || '''';
  END;
BEGIN
  SELECT value INTO l_zeichen FROM nls_session_parameters WHERE parameter = 'NLS_NUMERIC_CHARACTERS';
  zeichen('.,');
  -- mit Position aufgerufen wie TRAIN in 81 (Namen im Paket können von der Dokumentation abweichen)
  ctx_cls.clustering('MELDUNG_IX',       -- Kontext-Index der Meldungen
                     'ID',               -- Schlüssel der Dokumente
                     'CLUSTER_DOK',      -- Zuordnung Dokument → Gruppe (legt CLUSTERING an)
                     'CLUSTER_GRUPPE',   -- Beschreibung der Gruppen (legt CLUSTERING an)
                     'CD_CLUSTER');      -- Präferenz KMEAN_CLUSTERING
  zeichen(l_zeichen);
EXCEPTION
  WHEN OTHERS THEN
    IF l_zeichen IS NOT NULL THEN
      zeichen(l_zeichen);
    END IF;
    RAISE;
END;
/

COMMENT ON TABLE cluster_dok IS 'Zuordnung Meldung → Gruppe aus CTX_CLS.CLUSTERING (-1 = Sonstiges)';
COMMENT ON TABLE cluster_gruppe IS 'Gruppen aus CTX_CLS.CLUSTERING: Bezeichnung, Beschreibung, Güte, Elterngruppe';

PROMPT 82 Clustering: Kontrolle

SELECT clusterid, parent, label, ROUND(quality_score, 3) guete, SUBSTR(descript, 1, 200) beschreibung
  FROM cluster_gruppe ORDER BY clusterid;

SELECT d.clusterid, k.name, COUNT(*) anzahl
  FROM cluster_dok d
  JOIN meldung m ON m.id = d.docid
  JOIN kategorie k ON k.id = m.kategorie_soll
 GROUP BY d.clusterid, k.name
 ORDER BY d.clusterid, anzahl DESC;
