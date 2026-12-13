-- ============================================================================
-- CTX_DEMO – Nachtrag: Rechte auf CTX_CLS und CTX_ENTITY
-- Oracle_Developer, Phase 27 (Klassifikation, Clustering, Entitäten)
-- Ausführen als: DBA in der PDB hinter DB02 (z. B. SYSTEM), einmal vor 80_meldungen
--
-- Direkt an CTX_DEMO, weil Rollen in gespeichertem PL/SQL (Definer Rights) nicht wirken:
-- das Paket CTX_DEMO_LERNEN ruft CTX_ENTITY auf, die Skripte 81 und 82 CTX_CLS.
-- Für Neuinstallationen stehen die beiden Rechte jetzt auch in 00_anlegen.sql.
-- ============================================================================

PROMPT 05 Rechte: CTX_CLS und CTX_ENTITY für CTX_DEMO

GRANT EXECUTE ON ctxsys.ctx_cls    TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_entity TO ctx_demo;

PROMPT 05 Rechte: Kontrolle

SELECT table_name, privilege
  FROM dba_tab_privs
 WHERE grantee = 'CTX_DEMO' AND owner = 'CTXSYS'
 ORDER BY table_name;
