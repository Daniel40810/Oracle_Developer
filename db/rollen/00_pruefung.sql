-- ============================================================================
-- Rollen DB_MDSYS, DB_ORDSYS, DB_CTXSYS – Vorab-Prüfung (liest nur)
-- Oracle_Developer, Phase 34
-- Ausführen als: DBA in der PDB, z. B. SYSTEM oder SYS in PDBORCL
--
-- Zeigt, was schon da ist, bevor 10_rollen.sql etwas anlegt: ob die Namen frei sind, welche
-- Pakete von MDSYS, ORDSYS und CTXSYS ohnehin jeder aufrufen darf (PUBLIC) oder über CTXAPP
-- kommen, und ob ORDX in dieser Datenbank installiert ist.
-- ============================================================================

PROMPT 00 Prüfung: Wo bin ich? (CONTAINER muss die PDB sein, nicht CDB$ROOT)

SELECT SYS_CONTEXT('USERENV', 'CON_NAME') AS container,
       SYS_CONTEXT('USERENV', 'SESSION_USER') AS benutzer
  FROM dual;

PROMPT 00 Prüfung: Sind die drei Namen frei? (Rollen und Benutzer teilen sich die Namen; leer = frei)

SELECT 'Rolle' AS art, role AS name FROM dba_roles WHERE role IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
UNION ALL
SELECT 'Benutzer', username FROM dba_users WHERE username IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
 ORDER BY 1, 2;

PROMPT 00 Prüfung: Wer darf die Pakete von MDSYS und CTXSYS schon aufrufen?

SELECT o.owner AS besitzer,
       o.object_name AS paket,
       o.status,
       NVL((SELECT LISTAGG(DISTINCT t.grantee, ', ') WITHIN GROUP (ORDER BY t.grantee)
              FROM dba_tab_privs t
             WHERE t.owner = o.owner
               AND t.table_name = o.object_name
               AND t.privilege = 'EXECUTE'
               AND t.grantee IN ('PUBLIC', 'CTXAPP', 'DB_CTXSYS')), '-') AS execute_an
  FROM dba_objects o
 WHERE o.object_type = 'PACKAGE'
   AND (   (o.owner = 'MDSYS'  AND o.object_name IN ('SDO_GEOM', 'SDO_UTIL', 'SDO_CS', 'SDO_TUNE',
                                                     'SDO_GEOR', 'SDO_GEOR_ADMIN', 'SDO_GEOR_UTL'))
        OR (o.owner = 'CTXSYS' AND o.object_name IN ('CTX_DDL', 'CTX_DOC', 'CTX_QUERY', 'CTX_REPORT',
                                                     'CTX_THES', 'CTX_OUTPUT', 'CTX_CLS', 'CTX_ENTITY')))
 ORDER BY o.owner, o.object_name;

PROMPT 00 Prüfung: Typen von ORDSYS, wie viele davon für PUBLIC aufrufbar sind

SELECT COUNT(*) AS typen,
       COUNT(CASE WHEN EXISTS (SELECT 1
                                 FROM dba_tab_privs t
                                WHERE t.owner = o.owner
                                  AND t.table_name = o.object_name
                                  AND t.privilege = 'EXECUTE'
                                  AND t.grantee = 'PUBLIC') THEN 1 END) AS fuer_public
  FROM dba_objects o
 WHERE o.owner = 'ORDSYS'
   AND o.object_type = 'TYPE';

PROMPT 00 Prüfung: Ist ORDX installiert? (leer = nein; DB_ORDSYS bekommt dann nur CREATE SESSION)

SELECT object_type AS art, object_name AS name, status
  FROM dba_objects
 WHERE owner = 'ORDX'
   AND (   (object_type = 'PACKAGE' AND object_name IN ('ORDX_INFO', 'ORDX_FEHLER', 'ORDX_SOURCE', 'ORDX_FORMAT',
                                                        'ORDX_IMAGE', 'ORDX_AUDIO', 'ORDX_VIDEO', 'ORDX_DOC',
                                                        'ORDX_SI', 'ORDX_MODERN'))
        OR (object_type = 'JAVA CLASS' AND object_name = 'com/dan/ordx/db/OrdxDb')
        OR (object_type = 'VIEW' AND object_name = 'ORDX_FORMATE'))
 ORDER BY 1, 2;
