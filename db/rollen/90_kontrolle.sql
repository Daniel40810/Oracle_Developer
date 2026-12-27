-- ============================================================================
-- Rollen DB_MDSYS, DB_ORDSYS, DB_CTXSYS – Kontrolle (liest nur)
-- Oracle_Developer, Phase 34
-- Ausführen als: DBA in der PDB, z. B. SYSTEM oder SYS in PDBORCL
-- ============================================================================

PROMPT 90 Kontrolle: Systemrechte und Rollen, Soll gegen Ist (STAND soll überall „ok“ sein)

WITH soll AS (
  SELECT 'DB_MDSYS' AS rolle, 'CREATE SESSION' AS recht FROM dual UNION ALL
  SELECT 'DB_MDSYS',  'CREATE TABLE'    FROM dual UNION ALL
  SELECT 'DB_MDSYS',  'CREATE SEQUENCE' FROM dual UNION ALL
  SELECT 'DB_MDSYS',  'CREATE TRIGGER'  FROM dual UNION ALL
  SELECT 'DB_ORDSYS', 'CREATE SESSION'  FROM dual UNION ALL
  SELECT 'DB_CTXSYS', 'CREATE SESSION'  FROM dual UNION ALL
  SELECT 'DB_CTXSYS', 'CREATE JOB'      FROM dual UNION ALL
  SELECT 'DB_CTXSYS', 'Rolle CTXAPP'    FROM dual
), ist AS (
  SELECT grantee AS rolle, privilege AS recht
    FROM dba_sys_privs
   WHERE grantee IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
  UNION ALL
  SELECT grantee, 'Rolle ' || granted_role
    FROM dba_role_privs
   WHERE grantee IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
)
SELECT NVL(s.rolle, i.rolle) AS rolle,
       NVL(s.recht, i.recht) AS recht,
       CASE WHEN i.recht IS NULL THEN 'FEHLT' WHEN s.recht IS NULL THEN 'zusätzlich' ELSE 'ok' END AS stand
  FROM soll s
  FULL OUTER JOIN ist i ON i.rolle = s.rolle AND i.recht = s.recht
 ORDER BY 1, 2;

PROMPT 90 Kontrolle: Objektrechte der Rollen (DB_ORDSYS: zwölf, wenn ORDX installiert ist)

SELECT grantee AS rolle, owner AS besitzer, table_name AS objekt, type AS art, privilege AS recht
  FROM dba_tab_privs
 WHERE grantee IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
 ORDER BY grantee, owner, table_name;

PROMPT 90 Kontrolle: Wer hat die Rollen? (wer sie angelegt hat, bekommt sie von Oracle selbst)

SELECT granted_role AS rolle, grantee AS inhaber, default_role AS standard, admin_option AS admin
  FROM dba_role_privs
 WHERE granted_role IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
 ORDER BY granted_role, grantee;
