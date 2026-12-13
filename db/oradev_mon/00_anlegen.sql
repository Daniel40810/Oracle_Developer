-- ============================================================================
-- ORADEV_MON – Lese-Benutzer für das Cockpit von Oracle_Developer
-- Oracle_Developer, Phase 26 (Cockpit über die DBA-Sichten)
-- Ausführen als: DBA in der PDB hinter DB02 (z. B. SYSTEM)
--
-- ORADEV_MON liest nur: Er sieht die Sichten des Data Dictionary (DBA_…, V$…), darf alle
-- Tabellen lesen (für die wartenden Zeilen in den $C-Tabellen fremder Text-Indizes) und
-- liest drei Sichten von Oracle Text, die sonst nur CTXSYS sieht. Er bekommt keinen
-- Speicherplatz (keine Quote), kein Schreibrecht und keine Rolle.
--
-- READ ANY TABLE statt SELECT ANY TABLE: sieht dasselbe, kann aber keine Zeilen sperren
-- (kein SELECT … FOR UPDATE, kein LOCK TABLE).
--
-- Vorher: Unten <<PASSWORT>> durch ein eigenes Passwort ersetzen (ohne die spitzen Klammern).
-- Im Repository steht absichtlich nur der Platzhalter; so wie er ist, schlägt CREATE USER fehl.
-- ============================================================================

PROMPT 00 ORADEV_MON: Benutzer anlegen

CREATE USER oradev_mon IDENTIFIED BY <<PASSWORT>>;

PROMPT 00 ORADEV_MON: Anmelden, Data Dictionary, alle Tabellen lesen

GRANT CREATE SESSION        TO oradev_mon;
GRANT SELECT ANY DICTIONARY TO oradev_mon;
GRANT READ ANY TABLE        TO oradev_mon;

PROMPT 00 ORADEV_MON: Sichten von Oracle Text (sonst nur für CTXSYS)

GRANT READ ON ctxsys.ctx_indexes      TO oradev_mon;
GRANT READ ON ctxsys.ctx_pending      TO oradev_mon;
GRANT READ ON ctxsys.ctx_index_errors TO oradev_mon;

PROMPT 00 ORADEV_MON: Kontrolle

SELECT username, account_status, default_tablespace FROM dba_users WHERE username = 'ORADEV_MON';
SELECT privilege FROM dba_sys_privs WHERE grantee = 'ORADEV_MON' ORDER BY privilege;
SELECT owner, table_name, privilege FROM dba_tab_privs WHERE grantee = 'ORADEV_MON' ORDER BY table_name;
SELECT granted_role FROM dba_role_privs WHERE grantee = 'ORADEV_MON';
