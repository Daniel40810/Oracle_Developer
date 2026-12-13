-- ============================================================================
-- CTX_DEMO – Nachtrag: Fehlersuche nach dem ersten Prüflauf
-- Oracle_Developer, Phase 27 (Klassifikation, Clustering, Entitäten)
-- Ausführen als: CTX_DEMO (nach 80–85)
--
-- Liest und probiert, ändert nichts am Nachtrag. Legt nur Probe-Objekte an und räumt sie am Ende weg:
--   Tabelle PROBE_ERGEBNIS, Tabelle PROBE_REGEL samt Index, Präferenz CD_PROBE_REGEL, Policy CD_PROBE.
-- Abschnitte:
--   1 Text-Indizes: welche Zeilen in CTX_USER_INDEXES haben keinen Index in USER_INDEXES (Beispiele 102/103)
--   2 Entscheidungsbaum: die Regeln, wie viele Meldungen sie treffen, und ein Versuch mit anderen
--     Einstellungen (THRESHOLD, PRUNE_LEVEL)
--   3 Entitäten: Zustand der Regeln, was die deutsche und die englische Policy wirklich finden, und eine
--     Probe-Policy, die die Kennungsregel in kleine Teile zerlegt
-- ============================================================================

PROMPT 89 Diagnose 1: Text-Indizes in CTX_USER_INDEXES ohne Gegenstück in USER_INDEXES

SELECT c.idx_name, c.idx_type, c.idx_status, c.idx_table,
       CASE WHEN u.index_name IS NULL THEN 'nein' ELSE 'ja' END in_user_indexes
  FROM ctx_user_indexes c
  LEFT JOIN user_indexes u ON u.index_name = c.idx_name
 ORDER BY in_user_indexes, c.idx_name;

PROMPT 89 Diagnose 2a: Regeln des Entscheidungsbaums

SELECT k.name, ROUND(r.konfidenz, 1) konfidenz, r.abfrage
  FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id
 ORDER BY k.name, r.konfidenz DESC;

PROMPT 89 Diagnose 2b: Wie viele Meldungen treffen die Regeln (Lernteil gegen Prüfteil)?

SELECT m.teil,
       COUNT(*) meldungen,
       COUNT(CASE WHEN ctx_demo_lernen.beste(m.text, 'REGEL') IS NOT NULL THEN 1 END) mit_regel,
       COUNT(CASE WHEN ctx_demo_lernen.beste(m.text, 'REGEL') = m.kategorie_soll THEN 1 END) richtig_regel,
       COUNT(CASE WHEN ctx_demo_lernen.beste(m.text, 'SVM') = m.kategorie_soll THEN 1 END) richtig_svm
  FROM meldung m
 GROUP BY m.teil
 ORDER BY m.teil;

PROMPT 89 Diagnose 2c: Entscheidungsbaum mit anderen Einstellungen (Probe)

DECLARE
  PROCEDURE ddl(p_sql VARCHAR2, p_erlaubt NUMBER DEFAULT NULL) IS
  BEGIN
    EXECUTE IMMEDIATE p_sql;
  EXCEPTION
    WHEN OTHERS THEN
      IF p_erlaubt IS NULL OR SQLCODE != p_erlaubt THEN
        RAISE;
      END IF;
  END;
BEGIN
  ddl('DROP TABLE probe_ergebnis PURGE', -942);
  ddl('CREATE TABLE probe_ergebnis (lauf NUMBER, threshold NUMBER, prune_level NUMBER, regeln NUMBER, '
      || 'lern_mit_regel NUMBER, lern_richtig NUMBER, pruef_mit_regel NUMBER, pruef_richtig NUMBER, '
      || 'fehler VARCHAR2(400))');
END;
/

DECLARE
  TYPE t_zahlen IS TABLE OF NUMBER;
  -- Lauf 1 = Einstellung aus 81 (zum Vergleich); PRUNE_LEVEL höher = stärker beschnitten, allgemeinere Regeln
  l_threshold   t_zahlen := t_zahlen(50, 50, 20, 20, 10);
  l_prune_level t_zahlen := t_zahlen(75, 100, 75, 100, 100);
  l_regeln      NUMBER;
  l_lern_mit    NUMBER;
  l_lern_ok     NUMBER;
  l_pruef_mit   NUMBER;
  l_pruef_ok    NUMBER;
  l_beste       NUMBER;
  l_fehler      VARCHAR2(400);

  PROCEDURE ddl(p_sql VARCHAR2, p_erlaubt NUMBER DEFAULT NULL) IS
  BEGIN
    EXECUTE IMMEDIATE p_sql;
  EXCEPTION
    WHEN OTHERS THEN
      IF p_erlaubt IS NULL OR SQLCODE != p_erlaubt THEN
        RAISE;
      END IF;
  END;

  PROCEDURE aufraeumen IS
  BEGIN
    ddl('DROP INDEX probe_regel_ix FORCE', -1418);
    ddl('DROP TABLE probe_regel PURGE', -942);
    FOR p IN (SELECT pre_name FROM ctx_user_preferences WHERE pre_name = 'CD_PROBE_REGEL') LOOP
      ctx_ddl.drop_preference(p.pre_name);
    END LOOP;
  END;
BEGIN
  FOR i IN 1 .. l_threshold.COUNT LOOP
    l_regeln := NULL;
    l_lern_mit := 0;
    l_lern_ok := 0;
    l_pruef_mit := 0;
    l_pruef_ok := 0;
    l_fehler := NULL;
    BEGIN
      aufraeumen;
      ctx_ddl.create_preference('CD_PROBE_REGEL', 'RULE_CLASSIFIER');
      ctx_ddl.set_attribute('CD_PROBE_REGEL', 'THRESHOLD', TO_CHAR(l_threshold(i)));
      ctx_ddl.set_attribute('CD_PROBE_REGEL', 'PRUNE_LEVEL', TO_CHAR(l_prune_level(i)));
      ddl('CREATE TABLE probe_regel (kategorie_id NUMBER, abfrage VARCHAR2(4000), konfidenz NUMBER)');
      ctx_cls.train('MELDUNG_IX', 'ID', 'MELDUNG_KATEGORIE', 'MELDUNG_ID', 'KATEGORIE_ID',
                    'PROBE_REGEL', 'KATEGORIE_ID', 'ABFRAGE', 'KONFIDENZ', 'CD_PROBE_REGEL');
      EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM probe_regel' INTO l_regeln;
      ddl('CREATE INDEX probe_regel_ix ON probe_regel (abfrage) INDEXTYPE IS CTXSYS.CTXRULE '
          || 'PARAMETERS (''LEXER CD_LEXER_DE WORDLIST CD_WORTLISTE_CAT'')');
      FOR m IN (SELECT id, teil, kategorie_soll, text FROM meldung ORDER BY id) LOOP
        -- Kategorie der passenden Regel mit der höchsten Konfidenz (wie ctx_demo_lernen.beste)
        EXECUTE IMMEDIATE
          'SELECT MAX(kategorie_id) KEEP (DENSE_RANK FIRST ORDER BY konfidenz DESC, kategorie_id) '
          || 'FROM probe_regel WHERE MATCHES(abfrage, :t) > 0'
          INTO l_beste USING m.text;
        IF m.teil = 'TRAIN' THEN
          IF l_beste IS NOT NULL THEN
            l_lern_mit := l_lern_mit + 1;
          END IF;
          IF l_beste = m.kategorie_soll THEN
            l_lern_ok := l_lern_ok + 1;
          END IF;
        ELSE
          IF l_beste IS NOT NULL THEN
            l_pruef_mit := l_pruef_mit + 1;
          END IF;
          IF l_beste = m.kategorie_soll THEN
            l_pruef_ok := l_pruef_ok + 1;
          END IF;
        END IF;
      END LOOP;
    EXCEPTION
      WHEN OTHERS THEN
        l_fehler := SUBSTR(SQLERRM, 1, 400);
    END;
    INSERT INTO probe_ergebnis
    VALUES (i, l_threshold(i), l_prune_level(i), l_regeln, l_lern_mit, l_lern_ok, l_pruef_mit, l_pruef_ok,
            l_fehler);
    COMMIT;
  END LOOP;
  aufraeumen;
END;
/

-- 72 Lernmeldungen, 24 Prüfmeldungen; „mit_regel“ = irgendeine Regel passt, „richtig“ = die beste passt zur Kategorie
SELECT * FROM probe_ergebnis ORDER BY lauf;

DROP TABLE probe_ergebnis PURGE;

PROMPT 89 Diagnose 3a: Zustand der Extraktionsregeln

SELECT erl_policy_name, erl_rule_id, erl_type, erl_status, erl_language
  FROM ctx_user_extract_rules
 ORDER BY erl_policy_name, erl_rule_id;

PROMPT 89 Diagnose 3b: Was die deutsche Policy in den Meldungen findet

SELECT m.id, e.typ, e.text, e.stelle
  FROM meldung m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_DE', m.text)) e
 ORDER BY m.id, e.stelle;

PROMPT 89 Diagnose 3c: Rohes XML der deutschen Policy zu drei Texten

SELECT 1 nr, ctx_demo_lernen.entitaeten_xml('CD_ENTITAETEN_DE',
         'Neue Leuchtfeuer-Kennung an der Einfahrt: Fl(2) R 10s statt Oc R 6s.') xml FROM dual
UNION ALL
SELECT 2, ctx_demo_lernen.entitaeten_xml('CD_ENTITAETEN_DE', 'Blitz weiß 10 s') FROM dual
UNION ALL
SELECT 3, ctx_demo_lernen.entitaeten_xml('CD_ENTITAETEN_DE',
         'Am 3. Dezember 2026 frischt der Wind auf Nordost 7 auf.') FROM dual;

PROMPT 89 Diagnose 3d: Probe-Policy CD_PROBE – die Kennungsregel in Teilen

-- Jede Probe hat ein eigenes Kennwort vor der Klammer (Ka, Kb …), damit sich die Regeln nicht überdecken.
-- Ohne Umschrift ('N'): Die Probe zeigt, was EXTRACT mit ä, ö, ü, ß macht (Befund des ersten Laufs).
-- Die Entität ist die erste Klammer; das Kennwort davor ist nur Umgebung (wie im Beispiel von Oracle).
BEGIN
  FOR p IN (SELECT epl_name FROM ctx_user_extract_policies WHERE epl_name = 'CD_PROBE') LOOP
    ctx_entity.drop_extract_policy(p.epl_name);
  END LOOP;
  ctx_entity.create_extract_policy('CD_PROBE', NULL, FALSE, FALSE);
  -- a: wörtlich mit ß
  ctx_entity.add_extract_rule('CD_PROBE', 1,
    q'[<rule><expression>Ka (Blitz weiß 10 s)</expression><type>probe_a</type></rule>]');
  -- b: ß durch [^ ]+ ersetzt
  ctx_entity.add_extract_rule('CD_PROBE', 2,
    q'[<rule><expression>Kb (Blitz [^ ]+ 10 s)</expression><type>probe_b</type></rule>]');
  -- c: Zahl als [0-9]+
  ctx_entity.add_extract_rule('CD_PROBE', 3,
    q'[<rule><expression>Kc (Blitz [^ ]+ [0-9]+ s)</expression><type>probe_c</type></rule>]');
  -- d: wiederholte Gruppe wie bei „weiß rot grün“
  ctx_entity.add_extract_rule('CD_PROBE', 4,
    q'[<rule><expression>Kd (Blitz( [^ ]+)+ [0-9]+ s)</expression><type>probe_d</type></rule>]');
  -- e: Auswahl am Anfang wie bei „Blitz|Funkel“
  ctx_entity.add_extract_rule('CD_PROBE', 5,
    q'[<rule><expression>Ke ((Blitz|Funkel) [^ ]+ [0-9]+ s)</expression><type>probe_e</type></rule>]');
  -- f: maskierte Klammern wie bei „Fl(2)“
  ctx_entity.add_extract_rule('CD_PROBE', 6,
    q'[<rule><expression>Kf (Fl\([0-9]+\) R [0-9]+s)</expression><type>probe_f</type></rule>]');
  -- g: internationale Kennung ohne Klammern
  ctx_entity.add_extract_rule('CD_PROBE', 7,
    q'[<rule><expression>Kg (Oc R [0-9]+s)</expression><type>probe_g</type></rule>]');
  -- h, i: nur Zahl und s, mit und ohne Leerzeichen
  ctx_entity.add_extract_rule('CD_PROBE', 8,
    q'[<rule><expression>Kh ([0-9]+ s)</expression><type>probe_h</type></rule>]');
  ctx_entity.add_extract_rule('CD_PROBE', 9,
    q'[<rule><expression>Ki ([0-9]+s)</expression><type>probe_i</type></rule>]');
  -- j: wie a, aber ss statt ß
  ctx_entity.add_extract_rule('CD_PROBE', 10,
    q'[<rule><expression>Kj (Blitz weiss 10 s)</expression><type>probe_j</type></rule>]');
  -- k: wie a, aber ohne das s am Ende
  ctx_entity.add_extract_rule('CD_PROBE', 11,
    q'[<rule><expression>Kk (Blitz weiß 10)</expression><type>probe_k</type></rule>]');
  -- Typnamen: lang mit Unterstrich, kurz, lang ohne Unterstrich, mittel mit Unterstrich
  ctx_entity.add_extract_rule('CD_PROBE', 12,
    q'[<rule><expression>Typ1 (eins)</expression><type>leuchtfeuer_kennung</type></rule>]');
  ctx_entity.add_extract_rule('CD_PROBE', 13,
    q'[<rule><expression>Typ2 (zwei)</expression><type>kennung</type></rule>]');
  ctx_entity.add_extract_rule('CD_PROBE', 14,
    q'[<rule><expression>Typ3 (drei)</expression><type>leuchtfeuerkennung</type></rule>]');
  ctx_entity.add_extract_rule('CD_PROBE', 15,
    q'[<rule><expression>Typ4 (vier)</expression><type>feuer_kennung</type></rule>]');
  ctx_entity.compile('CD_PROBE');
END;
/

SELECT erl_rule_id, erl_type, erl_status FROM ctx_user_extract_rules
 WHERE erl_policy_name = 'CD_PROBE' ORDER BY erl_rule_id;

WITH t AS (
  SELECT 1 nr, 'Ka Blitz weiß 10 s heute.' text FROM dual UNION ALL
  SELECT 2, 'Ka Blitz weiß 10 s' FROM dual UNION ALL
  SELECT 3, 'Kb Blitz weiß 10 s heute.' FROM dual UNION ALL
  SELECT 4, 'Kc Blitz weiß 10 s heute.' FROM dual UNION ALL
  SELECT 5, 'Kd Blitz weiß rot 10 s heute.' FROM dual UNION ALL
  SELECT 6, 'Ke Funkel weiß 10 s heute.' FROM dual UNION ALL
  SELECT 7, 'Kf Fl(2) R 10s heute.' FROM dual UNION ALL
  SELECT 8, 'Kg Oc R 6s heute.' FROM dual UNION ALL
  SELECT 9, 'Kh 10 s heute.' FROM dual UNION ALL
  SELECT 10, 'Ki 10s heute.' FROM dual UNION ALL
  SELECT 11, 'Kj Blitz weiss 10 s heute.' FROM dual UNION ALL
  SELECT 12, 'Kk Blitz weiß 10 heute.' FROM dual UNION ALL
  SELECT 13, 'Typ1 eins. Typ2 zwei. Typ3 drei. Typ4 vier.' FROM dual
)
SELECT t.nr, t.text, e.typ, e.text gefunden
  FROM t
  OUTER APPLY (SELECT x.typ, x.text FROM TABLE(ctx_demo_lernen.entitaeten('CD_PROBE', t.text, NULL, 'N')) x) e
 ORDER BY t.nr, e.typ;

BEGIN
  ctx_entity.drop_extract_policy('CD_PROBE');
END;
/

PROMPT 89 Diagnose 3e: Was die englische Policy findet

SELECT m.id, e.typ, e.text
  FROM meldung_en m, TABLE(ctx_demo_lernen.entitaeten('CD_ENTITAETEN_EN', m.text)) e
 ORDER BY m.id, e.stelle;
