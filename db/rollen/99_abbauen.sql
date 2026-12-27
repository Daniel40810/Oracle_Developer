-- ============================================================================
-- Rollen DB_MDSYS, DB_ORDSYS, DB_CTXSYS – wieder entfernen
-- Oracle_Developer, Phase 34
-- Ausführen als: DBA in der PDB, z. B. SYSTEM oder SYS in PDBORCL
--
-- DROP ROLE nimmt die Rolle allen Inhabern weg. Wer CREATE SESSION nur über diese Rolle hat, kann
-- sich danach nicht mehr anmelden (ORA-01045). Darum zuerst die Abfrage ansehen; zum Entfernen
-- die Kommentarzeichen vor DROP ROLE löschen.
-- ============================================================================

PROMPT 99 Abbauen: Inhaber der Rollen und ob ihnen danach eine Anmeldung bleibt

SELECT r.grantee AS inhaber,
       LISTAGG(r.granted_role, ', ') WITHIN GROUP (ORDER BY r.granted_role) AS rollen,
       CASE WHEN EXISTS (SELECT 1 FROM dba_sys_privs p
                          WHERE p.grantee = r.grantee AND p.privilege = 'CREATE SESSION') THEN 'ja, direkt'
            WHEN EXISTS (SELECT 1
                           FROM dba_role_privs a
                           JOIN dba_sys_privs p ON p.grantee = a.granted_role AND p.privilege = 'CREATE SESSION'
                          WHERE a.grantee = r.grantee
                            AND a.granted_role NOT IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')) THEN 'ja, über eine andere Rolle'
            ELSE 'NEIN' END AS anmelden_danach
  FROM dba_role_privs r
  JOIN dba_users u ON u.username = r.grantee
 WHERE r.granted_role IN ('DB_MDSYS', 'DB_ORDSYS', 'DB_CTXSYS')
 GROUP BY r.grantee
 ORDER BY r.grantee;

-- DROP ROLE db_mdsys;
-- DROP ROLE db_ordsys;
-- DROP ROLE db_ctxsys;
