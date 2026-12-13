-- ============================================================================
-- CTX_DEMO – Dateien aus dem Directory laden
-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 30_daten)
-- ============================================================================

-- Die Dateien liegen in C:\OracleDaten\CTX_DEMO (Directory CTX_DEMO_DATEIEN).
-- DOKUMENT bekommt den Inhalt als BLOB, DATEI nur den Dateinamen (DIRECTORY_DATASTORE).

PROMPT 31 Dateien: BLOBs laden und Dateinamen eintragen

DECLARE
  PROCEDURE laden(p_id NUMBER, p_name VARCHAR2, p_format VARCHAR2, p_mime VARCHAR2) IS
    l_blob BLOB;
    l_file BFILE := BFILENAME('CTX_DEMO_DATEIEN', p_name);
    l_ziel INTEGER := 1;
    l_quelle INTEGER := 1;
  BEGIN
    INSERT INTO dokument (id, dateiname, dateiformat, mime, inhalt)
    VALUES (p_id, p_name, p_format, p_mime, EMPTY_BLOB())
    RETURNING inhalt INTO l_blob;
    DBMS_LOB.FILEOPEN(l_file, DBMS_LOB.FILE_READONLY);
    DBMS_LOB.LOADBLOBFROMFILE(l_blob, l_file, DBMS_LOB.LOBMAXSIZE, l_ziel, l_quelle);
    DBMS_LOB.FILECLOSE(l_file);
    DBMS_OUTPUT.PUT_LINE(RPAD(p_name, 34) || DBMS_LOB.GETLENGTH(l_blob) || ' Bytes');
  EXCEPTION
    WHEN OTHERS THEN
      IF DBMS_LOB.FILEISOPEN(l_file) = 1 THEN
        DBMS_LOB.FILECLOSE(l_file);
      END IF;
      RAISE_APPLICATION_ERROR(-20001, p_name || ': ' || SQLERRM);
  END;
BEGIN
  DELETE FROM dokument;
  DELETE FROM datei;
  laden(1, 'leuchtfeuer_nordfriesland.pdf', 'BINARY', 'application/pdf');
  laden(2, 'sturmflut_1362.pdf', 'BINARY', 'application/pdf');
  laden(3, 'hafenordnung_moewenort.docx', 'BINARY', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document');
  laden(4, 'gezeiten_moewenort.docx', 'BINARY', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document');
  laden(5, 'leuchtturm_westerhever.html', 'BINARY', 'text/html');
  laden(6, 'seezeichen.xml', 'BINARY', 'application/xml');
  laden(7, 'schiffsliste.json', 'BINARY', 'application/json');
  laden(8, 'logbuch_seefalke.txt', 'BINARY', 'text/plain');
  laden(9, 'lighthouse_keepers.txt', 'BINARY', 'text/plain');
  laden(10, 'seefunk.txt', 'BINARY', 'text/plain');
  laden(11, 'leuchtturm.png', 'IGNORE', 'image/png');

  INSERT INTO datei (id, dateiname) VALUES (1, 'leuchtfeuer_nordfriesland.pdf');
  INSERT INTO datei (id, dateiname) VALUES (2, 'sturmflut_1362.pdf');
  INSERT INTO datei (id, dateiname) VALUES (3, 'hafenordnung_moewenort.docx');
  INSERT INTO datei (id, dateiname) VALUES (4, 'gezeiten_moewenort.docx');
  INSERT INTO datei (id, dateiname) VALUES (5, 'leuchtturm_westerhever.html');
  INSERT INTO datei (id, dateiname) VALUES (6, 'seezeichen.xml');
  INSERT INTO datei (id, dateiname) VALUES (7, 'schiffsliste.json');
  INSERT INTO datei (id, dateiname) VALUES (8, 'logbuch_seefalke.txt');
  INSERT INTO datei (id, dateiname) VALUES (9, 'lighthouse_keepers.txt');
  INSERT INTO datei (id, dateiname) VALUES (10, 'seefunk.txt');
  COMMIT;
END;
/

SELECT id, dateiname, dateiformat, DBMS_LOB.GETLENGTH(inhalt) bytes FROM dokument ORDER BY id;
