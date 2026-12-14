-- GRANT-Skript für ALDI – erstellt 13.12.2026 23:51:59 mit Oracle_Developer
-- Datenbank: PDBORCL (localhost:1521/PDBORCL)
-- Als DBA ausführen, z. B. als SYSTEM in der PDB PDBORCL – ALDI selbst darf das nicht (ORA-01031).
-- Vergeben wird direkt an den Benutzer: Rechte aus Rollen gelten in Packages und Prozeduren nicht.
-- Steht die Sitzung im CDB-Root, zuerst: ALTER SESSION SET CONTAINER = PDBORCL;

-- Oracle Text
GRANT CTXAPP TO ALDI;                                    -- Oracle Text: Präferenzen, Section Groups (CTX_DDL)
GRANT EXECUTE ON CTXSYS.CTX_DDL TO ALDI;                 -- direkt: gilt auch in Packages

-- Kontrolle (als DBA)
SELECT privilege, admin_option FROM dba_sys_privs WHERE grantee = 'ALDI' ORDER BY privilege;
SELECT granted_role FROM dba_role_privs WHERE grantee = 'ALDI' ORDER BY granted_role;
SELECT tablespace_name, max_bytes FROM dba_ts_quotas WHERE username = 'ALDI' ORDER BY tablespace_name;
SELECT owner, table_name, privilege FROM dba_tab_privs WHERE grantee = 'ALDI' ORDER BY owner, table_name, privilege;

-- ----------------------------------------------------------------------------------
-- Optional zurücknehmen: weitreichende Rechte (bewusst auskommentiert)
-- Direkt vergeben:
-- REVOKE CREATE ANY TRIGGER FROM ALDI;
-- REVOKE CREATE ANY TYPE FROM ALDI;
-- Über Rolle DB_CONNECT: ALTER ANY MATERIALIZED VIEW, ALTER ANY SEQUENCE, CREATE ANY SEQUENCE, CREATE USER, MANAGE SCHEDULER, SET CONTAINER.
-- In der Rolle zurückzunehmen träfe alle ihre Inhaber. Welche Rolle ein Recht trägt:
-- SELECT role, privilege FROM role_sys_privs WHERE privilege IN ('ALTER ANY MATERIALIZED VIEW', 'ALTER ANY SEQUENCE', 'CREATE ANY SEQUENCE', 'CREATE USER', 'MANAGE SCHEDULER', 'SET CONTAINER');
-- REVOKE ALTER ANY MATERIALIZED VIEW FROM DB_CONNECT;
-- REVOKE ALTER ANY SEQUENCE FROM DB_CONNECT;
-- REVOKE CREATE ANY SEQUENCE FROM DB_CONNECT;
-- REVOKE CREATE USER FROM DB_CONNECT;
-- REVOKE MANAGE SCHEDULER FROM DB_CONNECT;
-- REVOKE SET CONTAINER FROM DB_CONNECT;
-- Quota auf SYSAUX, SYSTEM: dort gehören keine Anwendungsobjekte hin.
-- ALTER USER ALDI QUOTA 0 ON SYSAUX;
-- ALTER USER ALDI QUOTA 0 ON SYSTEM;
