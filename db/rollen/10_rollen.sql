-- ============================================================================
-- Rollen DB_MDSYS, DB_ORDSYS, DB_CTXSYS – anlegen und füllen
-- Oracle_Developer, Phase 34
-- Ausführen als: DBA in der PDB, z. B. SYSTEM oder SYS in PDBORCL
--
-- Drei Rollen für eigene Benutzer, die mit Oracle Spatial (MDSYS), Oracle Multimedia (ORDSYS)
-- und Oracle Text (CTXSYS) arbeiten. Oracles eigene Konten bleiben unberührt. Jede Rolle enthält
-- CREATE SESSION und das, was ihr Thema braucht – nicht mehr: keine ANY-Rechte, keine Quote.
-- Allgemeine Rechte (CREATE VIEW, CREATE PROCEDURE …) bekommt der Benutzer direkt.
--
-- Rechte aus Rollen gelten nicht in gespeicherten Prozeduren und Packages (Definer-Rechte). Wer
-- CTX_DDL oder ORDX aus eigenen Packages aufruft, braucht EXECUTE zusätzlich direkt.
--
-- Beliebig oft ausführbar: vorhandene Rollen bleiben, Rechte werden ergänzt.
-- ============================================================================

PROMPT 10 Rollen: anlegen

DECLARE
  PROCEDURE rolle(p_name VARCHAR2) IS
    l_rollen   PLS_INTEGER;
    l_benutzer PLS_INTEGER;
  BEGIN
    SELECT COUNT(*) INTO l_rollen FROM dba_roles WHERE role = p_name;
    SELECT COUNT(*) INTO l_benutzer FROM dba_users WHERE username = p_name;
    IF l_benutzer > 0 THEN
      RAISE_APPLICATION_ERROR(-20002, 'Es gibt schon einen Benutzer ' || p_name || '; die Rolle kann nicht so heißen.');
    ELSIF l_rollen > 0 THEN
      DBMS_OUTPUT.PUT_LINE('vorhanden  ' || p_name);
    ELSE
      EXECUTE IMMEDIATE 'CREATE ROLE ' || p_name;
      DBMS_OUTPUT.PUT_LINE('angelegt   ' || p_name);
    END IF;
  END rolle;
BEGIN
  IF SYS_CONTEXT('USERENV', 'CON_NAME') = 'CDB$ROOT' THEN
    RAISE_APPLICATION_ERROR(-20001, 'Die Sitzung steht im CDB-Root. Erst in die PDB wechseln: '
      || 'ALTER SESSION SET CONTAINER = PDBORCL');
  END IF;
  rolle('DB_MDSYS');
  rolle('DB_ORDSYS');
  rolle('DB_CTXSYS');
END;
/

PROMPT 10 Rollen: DB_MDSYS – anmelden, Tabellen, Sequenzen (räumlicher Index), Trigger (GeoRaster)

GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE TRIGGER TO db_mdsys;

PROMPT 10 Rollen: DB_ORDSYS – anmelden

GRANT CREATE SESSION TO db_ordsys;

PROMPT 10 Rollen: DB_ORDSYS – ORDX (die Typen und Pakete von ORDSYS darf ohnehin jeder benutzen)

DECLARE
  TYPE t_namen IS TABLE OF VARCHAR2(128);
  c_pakete CONSTANT t_namen := t_namen('ORDX_INFO', 'ORDX_FEHLER', 'ORDX_SOURCE', 'ORDX_FORMAT', 'ORDX_IMAGE',
                                       'ORDX_AUDIO', 'ORDX_VIDEO', 'ORDX_DOC', 'ORDX_SI', 'ORDX_MODERN');
  l_ordx PLS_INTEGER;

  PROCEDURE erteilen(p_recht VARCHAR2, p_art VARCHAR2, p_name VARCHAR2) IS
    l_da PLS_INTEGER;
  BEGIN
    SELECT COUNT(*) INTO l_da
      FROM dba_objects
     WHERE owner = 'ORDX' AND object_type = p_art AND object_name = p_name;
    IF l_da = 0 THEN
      DBMS_OUTPUT.PUT_LINE('fehlt      ORDX.' || p_name || ' (' || p_art || ')');
    ELSE
      EXECUTE IMMEDIATE 'GRANT ' || p_recht || ' ON ordx."' || p_name || '" TO db_ordsys';
      DBMS_OUTPUT.PUT_LINE('erteilt    ' || p_recht || ' auf ORDX.' || p_name);
    END IF;
  END erteilen;
BEGIN
  SELECT COUNT(*) INTO l_ordx FROM dba_users WHERE username = 'ORDX';
  IF l_ordx = 0 THEN
    DBMS_OUTPUT.PUT_LINE('ORDX ist hier nicht installiert: DB_ORDSYS enthält nur CREATE SESSION.');
  ELSE
    FOR i IN 1 .. c_pakete.COUNT LOOP
      erteilen('EXECUTE', 'PACKAGE', c_pakete(i));
    END LOOP;
    -- Einstiegsklasse der Java-Engine: die Pakete laufen mit den Rechten des Aufrufers
    erteilen('EXECUTE', 'JAVA CLASS', 'com/dan/ordx/db/OrdxDb');
    erteilen('SELECT', 'VIEW', 'ORDX_FORMATE');
  END IF;
END;
/

PROMPT 10 Rollen: DB_CTXSYS – anmelden, Jobs (SYNC EVERY), Oracles Rolle CTXAPP

GRANT CREATE SESSION, CREATE JOB TO db_ctxsys;
GRANT ctxapp TO db_ctxsys;

PROMPT 10 Rollen: DB_CTXSYS – Pakete, die weder PUBLIC noch CTXAPP aufrufen darf

DECLARE
  TYPE t_namen IS TABLE OF VARCHAR2(128);
  c_pakete CONSTANT t_namen := t_namen('CTX_DDL', 'CTX_DOC', 'CTX_QUERY', 'CTX_REPORT', 'CTX_THES', 'CTX_OUTPUT',
                                       'CTX_CLS', 'CTX_ENTITY');
  l_da     PLS_INTEGER;
  l_rechte PLS_INTEGER;
BEGIN
  FOR i IN 1 .. c_pakete.COUNT LOOP
    SELECT COUNT(*) INTO l_da
      FROM dba_objects
     WHERE owner = 'CTXSYS' AND object_type = 'PACKAGE' AND object_name = c_pakete(i);
    SELECT COUNT(*) INTO l_rechte
      FROM dba_tab_privs
     WHERE owner = 'CTXSYS' AND table_name = c_pakete(i) AND privilege = 'EXECUTE'
       AND grantee IN ('PUBLIC', 'CTXAPP');
    IF l_da = 0 THEN
      DBMS_OUTPUT.PUT_LINE('fehlt      CTXSYS.' || c_pakete(i));
    ELSIF l_rechte > 0 THEN
      DBMS_OUTPUT.PUT_LINE('schon da   CTXSYS.' || c_pakete(i) || ' (über PUBLIC oder CTXAPP)');
    ELSE
      EXECUTE IMMEDIATE 'GRANT EXECUTE ON ctxsys.' || c_pakete(i) || ' TO db_ctxsys';
      DBMS_OUTPUT.PUT_LINE('erteilt    EXECUTE auf CTXSYS.' || c_pakete(i));
    END IF;
  END LOOP;
END;
/

PROMPT 10 Rollen: fertig. Weiter mit 90_kontrolle.sql, danach Phase34Check in NetBeans.
