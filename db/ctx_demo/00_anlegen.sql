-- ============================================================================
-- CTX_DEMO – Benutzer, Rechte und Directory anlegen
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: DBA in der PDB hinter DB02 (z. B. SYSTEM)
--
-- Vorher:
--   1. Unten <<PASSWORT>> durch ein eigenes Passwort ersetzen (ohne die spitzen Klammern).
--      Im Repository steht absichtlich nur der Platzhalter; so wie er ist, schlägt CREATE USER fehl.
--   2. Den Ordner C:\OracleDaten\CTX_DEMO mit den Dateien aus db/ctx_demo/dateien füllen.
-- ============================================================================

PROMPT 00 Anlegen: Benutzer CTX_DEMO

CREATE USER ctx_demo IDENTIFIED BY <<PASSWORT>>
  DEFAULT TABLESPACE users
  QUOTA UNLIMITED ON users;

PROMPT 00 Anlegen: Systemrechte (CREATE JOB für SYNC EVERY)

GRANT CREATE SESSION, CREATE TABLE, CREATE VIEW, CREATE SEQUENCE, CREATE PROCEDURE,
      CREATE TRIGGER, CREATE TYPE, CREATE JOB
   TO ctx_demo;

PROMPT 00 Anlegen: Rolle CTXAPP und direkte Rechte auf die CTX-Pakete

GRANT ctxapp TO ctx_demo;

-- Direkt, weil Rollen in gespeichertem PL/SQL (Definer Rights) nicht wirken:
-- die Pakete CTX_DEMO_DIENSTE, CTX_DEMO_PRUEFUNG und CTX_DEMO_LERNEN rufen diese Pakete auf.
GRANT EXECUTE ON ctxsys.ctx_ddl    TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_doc    TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_query  TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_report TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_thes   TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_output TO ctx_demo;
-- seit Phase 27 (Nachtrag: Klassifikation, Clustering, Entitäten), siehe 05_rechte_nachtrag.sql
GRANT EXECUTE ON ctxsys.ctx_cls    TO ctx_demo;
GRANT EXECUTE ON ctxsys.ctx_entity TO ctx_demo;

PROMPT 00 Anlegen: Directory für DIRECTORY_DATASTORE und BFILENAME

CREATE OR REPLACE DIRECTORY ctx_demo_dateien AS 'C:\OracleDaten\CTX_DEMO';
GRANT READ ON DIRECTORY ctx_demo_dateien TO ctx_demo;

PROMPT 00 Anlegen: Kontrolle

SELECT username, default_tablespace, account_status FROM dba_users WHERE username = 'CTX_DEMO';
SELECT directory_name, directory_path FROM dba_directories WHERE directory_name = 'CTX_DEMO_DATEIEN';
SELECT granted_role FROM dba_role_privs WHERE grantee = 'CTX_DEMO';
