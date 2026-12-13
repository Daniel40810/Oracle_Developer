-- ============================================================================
-- CTX_DEMO – Pflege vorführen: SYNC, OPTIMIZE, Berichte
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: CTX_DEMO (nach 60_pruefung; ändert den Index-Zustand)
--
-- Vorher/nachher: Die Nachzügler von FUNKSPRUCH warten bis hier auf SYNC.
-- Am Ende steht ein Block, der den Wartezustand für eine neue Vorführung herstellt.
-- ============================================================================

PROMPT 70 Pflege: vorher – Nachzügler, die der Index noch nicht findet

SELECT f.id, f.gesendet, f.text
  FROM funkspruch f
 WHERE f.id > 100
   AND NOT EXISTS (SELECT 1 FROM funkspruch g
                    WHERE g.id = f.id AND CONTAINS(g.text, 'Lotse OR Nebel OR Sturm OR Winterlager') > 0)
 ORDER BY f.id;

PROMPT 70 Pflege: SYNC je Partition von FUNKSPRUCH_IX

BEGIN
  FOR p IN (SELECT partition_name FROM user_ind_partitions
             WHERE index_name = 'FUNKSPRUCH_IX' ORDER BY partition_position) LOOP
    ctx_ddl.sync_index(idx_name => 'FUNKSPRUCH_IX', part_name => p.partition_name);
    DBMS_OUTPUT.PUT_LINE('SYNC ' || p.partition_name);
  END LOOP;
END;
/

PROMPT 70 Pflege: SYNC der Indizes ohne automatische Synchronisierung

BEGIN
  ctx_ddl.sync_index(idx_name => 'DATEI_IX');
  ctx_ddl.sync_index(idx_name => 'WARNREGEL_IX');
  DBMS_OUTPUT.PUT_LINE('SYNC DATEI_IX, WARNREGEL_IX');
END;
/

PROMPT 70 Pflege: nachher – dieselbe Abfrage ist jetzt leer

SELECT f.id, f.gesendet, f.text
  FROM funkspruch f
 WHERE f.id > 100
   AND NOT EXISTS (SELECT 1 FROM funkspruch g
                    WHERE g.id = f.id AND CONTAINS(g.text, 'Lotse OR Nebel OR Sturm OR Winterlager') > 0)
 ORDER BY f.id;

PROMPT 70 Pflege: OPTIMIZE – FAST für die Partition 2026, FULL für ORT_TEXT_IX (höchstens 1 Minute)

BEGIN
  ctx_ddl.optimize_index(idx_name => 'FUNKSPRUCH_IX', optlevel => 'FAST', part_name => 'P2026');
  ctx_ddl.optimize_index(idx_name => 'ORT_TEXT_IX', optlevel => 'FULL', maxtime => 1);
  DBMS_OUTPUT.PUT_LINE('OPTIMIZE FUNKSPRUCH_IX.P2026 (FAST), ORT_TEXT_IX (FULL)');
END;
/

PROMPT 70 Pflege: Bericht – Größe von ORT_TEXT_IX

DECLARE
  l_text  CLOB := ctx_demo_dienste.groesse('ORT_TEXT_IX');
  l_pos   PLS_INTEGER := 1;
  l_ende  PLS_INTEGER;
BEGIN
  WHILE l_pos <= NVL(DBMS_LOB.GETLENGTH(l_text), 0) LOOP
    l_ende := DBMS_LOB.INSTR(l_text, CHR(10), l_pos);
    IF l_ende = 0 THEN
      l_ende := DBMS_LOB.GETLENGTH(l_text) + 1;
    END IF;
    DBMS_OUTPUT.PUT_LINE(DBMS_LOB.SUBSTR(l_text, LEAST(l_ende - l_pos, 32000), l_pos));
    l_pos := l_ende + 1;
  END LOOP;
END;
/

PROMPT 70 Pflege: Indizes und Synchronisierung

SELECT index_name, partition_name, status, domidx_opstatus
  FROM user_ind_partitions
 WHERE index_name = 'FUNKSPRUCH_IX'
 ORDER BY partition_position;

-- ----------------------------------------------------------------------------
-- Wartezustand wiederherstellen (für eine neue Vorführung oder die Werkbank):
-- Löschen wirkt sofort im Index, neu eingefügte Zeilen warten auf SYNC.
-- (Ein UPDATE reicht nicht: Seit 12.2 bleibt der alte Text bis zum SYNC auffindbar.)
-- Zum Ausführen die Kommentarzeichen entfernen.
-- ----------------------------------------------------------------------------
-- DELETE FROM funkspruch WHERE id > 100;
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (101, TO_DATE('2026-12-01 07:00', 'YYYY-MM-DD HH24:MI'), 'DCAL', q'[Lotse an Bord, Albatros läuft nach Brunsbüttel.]');
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (102, TO_DATE('2026-12-02 11:30', 'YYYY-MM-DD HH24:MI'), 'DAKS', q'[Seefalke im Nebel vor Husum.]');
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (103, TO_DATE('2026-12-03 14:45', 'YYYY-MM-DD HH24:MI'), 'DBNM', q'[Möwe meldet Sturm über der Kieler Bucht.]');
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (104, TO_DATE('2026-12-04 08:10', 'YYYY-MM-DD HH24:MI'), 'DFWS', q'[Wissemara im Winterlager, Lotse nicht nötig.]');
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (105, TO_DATE('2026-12-05 19:00', 'YYYY-MM-DD HH24:MI'), 'DCAL', q'[Albatros fordert Lotse für den Nord-Ostsee-Kanal an.]');
-- INSERT INTO funkspruch (id, gesendet, rufzeichen, text) VALUES (106, TO_DATE('2026-12-06 06:30', 'YYYY-MM-DD HH24:MI'), 'DAKS', q'[Nebel im Watt, Seefalke wartet auf Sicht.]');
-- COMMIT;
