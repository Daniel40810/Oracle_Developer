-- ============================================================================
-- CTX_DEMO – Nachtrag: Klassifikation mit CTX_CLS.TRAIN (Entscheidungsbaum und SVM)
-- Oracle_Developer, Phase 27 (Klassifikation, Clustering, Entitäten)
-- Ausführen als: CTX_DEMO (nach 80_meldungen)
--
-- Lernt aus den 72 Trainingsmeldungen (MELDUNG_KATEGORIE) zwei Regelwerke:
--   KLASSE_REGEL  RULE_CLASSIFIER – lesbare Abfragen (& = UND, ~ = NICHT) mit Konfidenz
--   KLASSE_SVM    SVM_CLASSIFIER  – binäre Regeln, meist genauer, nicht lesbar
-- Auf beiden liegt ein CTXRULE-Index; eine neue Meldung ordnet MATCHES ein.
-- Neulauf: löscht die Ergebnistabellen samt Index und lernt neu (schreibt nur diese Tabellen).
-- Seit Phase 28 mit Fremdschlüsseln auf KATEGORIE (bei KLASSE_SVM nur als Angabe, wegen der Modellzeile -1).
--
-- CTX_CLS wird mit Position aufgerufen, nicht mit Namen: die Namen im Paket weichen von der
-- Dokumentation ab (benannter Aufruf mit „preference“ endete in PLS-00306). Welche Namen das Paket
-- wirklich hat, zeigt die erste Abfrage.
-- ============================================================================

PROMPT 81 Klassifikation: Parameter von CTX_CLS.TRAIN, wie das Paket sie führt

SELECT overload, position, argument_name, data_type, defaulted
  FROM all_arguments
 WHERE owner = 'CTXSYS' AND package_name = 'CTX_CLS' AND object_name = 'TRAIN'
 ORDER BY overload, position;

PROMPT 81 Klassifikation: Präferenzen

BEGIN
  FOR p IN (SELECT pre_name FROM ctx_user_preferences
             WHERE pre_name IN ('CD_KLASSE_REGEL', 'CD_KLASSE_SVM', 'CD_KLASSE_FILTER')) LOOP
    ctx_ddl.drop_preference(p.pre_name);
  END LOOP;
  -- Entscheidungsbaum: Regel nur, wenn ihre Konfidenz über THRESHOLD (Prozent) liegt;
  -- höchstens MAX_TERMS Wörter je Kategorie
  ctx_ddl.create_preference('CD_KLASSE_REGEL', 'RULE_CLASSIFIER');
  ctx_ddl.set_attribute('CD_KLASSE_REGEL', 'THRESHOLD', '50');
  ctx_ddl.set_attribute('CD_KLASSE_REGEL', 'MAX_TERMS', '100');
  -- SVM: Wörter als Merkmale, höchstens MAX_FEATURES verschiedene
  ctx_ddl.create_preference('CD_KLASSE_SVM', 'SVM_CLASSIFIER');
  ctx_ddl.set_attribute('CD_KLASSE_SVM', 'MAX_FEATURES', '1000');
  -- der CTXRULE-Index auf den SVM-Regeln braucht einen NULL_FILTER (Regeln sind BLOB)
  ctx_ddl.create_preference('CD_KLASSE_FILTER', 'NULL_FILTER');
END;
/

PROMPT 81 Klassifikation: Ergebnistabellen (Neulauf: alte samt Index weg)

-- erst die Indizes mit FORCE (ein Index im Zustand FAILED hält sonst die Tabelle fest), dann die Tabellen
DECLARE
  PROCEDURE index_weg(p_index VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP INDEX ' || p_index || ' FORCE';
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -1418 THEN
        RAISE;
      END IF;
  END;
  PROCEDURE weg(p_tabelle VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP TABLE ' || p_tabelle || ' PURGE';
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -942 THEN
        RAISE;
      END IF;
  END;
BEGIN
  index_weg('klasse_regel_ix');
  index_weg('klasse_svm_ix');
  weg('klasse_regel');
  weg('klasse_svm');
END;
/

CREATE TABLE klasse_regel (
  kategorie_id  NUMBER,
  abfrage       VARCHAR2(4000),
  konfidenz     NUMBER
);
COMMENT ON TABLE klasse_regel IS 'Regeln aus CTX_CLS.TRAIN mit RULE_CLASSIFIER (Abfrage und Konfidenz je Kategorie)';

-- Spalten genau so, wie CTX_CLS.TRAIN sie für SVM_CLASSIFIER erwartet
CREATE TABLE klasse_svm (
  cat_id  NUMBER,
  type    NUMBER(3) NOT NULL,
  rule    BLOB
);
COMMENT ON TABLE klasse_svm IS 'Regeln aus CTX_CLS.TRAIN mit SVM_CLASSIFIER (binär; TYPE 0 = Regel, 1 = sonstiges)';

PROMPT 81 Klassifikation: Training mit dem Entscheidungsbaum (RULE_CLASSIFIER)

-- zehn Argumente = Form mit Regeltabelle
BEGIN
  ctx_cls.train('MELDUNG_IX',          -- Kontext-Index der Dokumenttabelle
                'ID',                  -- Schlüssel der Dokumente
                'MELDUNG_KATEGORIE',   -- Zuordnung Dokument → Kategorie (nur Trainingsteil)
                'MELDUNG_ID',          -- ihre Dokumentspalte
                'KATEGORIE_ID',        -- ihre Kategoriespalte
                'KLASSE_REGEL',        -- Ergebnistabelle
                'KATEGORIE_ID',        -- ihre Kategoriespalte
                'ABFRAGE',             -- ihre Abfragespalte
                'KONFIDENZ',           -- ihre Konfidenzspalte
                'CD_KLASSE_REGEL');    -- Präferenz RULE_CLASSIFIER
END;
/

PROMPT 81 Klassifikation: Training mit SVM (SVM_CLASSIFIER)

-- sieben Argumente = Form mit binären Regeln
BEGIN
  ctx_cls.train('MELDUNG_IX',          -- Kontext-Index der Dokumenttabelle
                'ID',                  -- Schlüssel der Dokumente
                'MELDUNG_KATEGORIE',   -- Zuordnung Dokument → Kategorie (nur Trainingsteil)
                'MELDUNG_ID',          -- ihre Dokumentspalte
                'KATEGORIE_ID',        -- ihre Kategoriespalte
                'KLASSE_SVM',          -- Ergebnistabelle (CAT_ID, TYPE, RULE)
                'CD_KLASSE_SVM');      -- Präferenz SVM_CLASSIFIER
END;
/

PROMPT 81 Klassifikation: Fremdschlüssel auf KATEGORIE (Phase 28)

-- TRAIN schreibt nur Nummern. Mit Fremdschlüssel zeigt ein Werkzeug den Namen der Kategorie – die
-- Werkbank von Oracle_Developer nimmt ihn als Anzeigespalte (KATEGORIE.NAME statt KATEGORIE_ID).
ALTER TABLE klasse_regel ADD CONSTRAINT klasse_regel_kategorie_fk FOREIGN KEY (kategorie_id) REFERENCES kategorie;

-- KLASSE_SVM: Die Kategoriezeilen (TYPE 0) tragen die Nummer der Kategorie, das gelernte Modell selbst steht
-- in einer eigenen Zeile mit CAT_ID -1 und TYPE 1 (gemessen 13.12.2026). Ein geprüfter Fremdschlüssel ginge
-- darum nicht – und ein zweites TRAIN in dieselbe Tabelle scheiterte an ihm. Der Fremdschlüssel ist deshalb nur
-- eine Angabe (DISABLE NOVALIDATE): Oracle prüft nichts, Werkzeuge sehen trotzdem den Verweis. RELY ginge nur,
-- wenn auch der Primärschlüssel von KATEGORIE RELY wäre (ORA-25158, 13.12.2026) – für die Angabe unnötig.
ALTER TABLE klasse_svm ADD CONSTRAINT klasse_svm_kategorie_fk FOREIGN KEY (cat_id) REFERENCES kategorie
  DISABLE NOVALIDATE;

PROMPT 81 Klassifikation: CTXRULE-Indizes auf den Regeln

-- gleicher Lexer wie MELDUNG_IX, damit eine neue Meldung so zerlegt wird wie die Trainingsmeldungen
CREATE INDEX klasse_regel_ix ON klasse_regel (abfrage)
  INDEXTYPE IS CTXSYS.CTXRULE
  PARAMETERS ('LEXER CD_LEXER_DE WORDLIST CD_WORTLISTE_CAT');

CREATE INDEX klasse_svm_ix ON klasse_svm (rule)
  INDEXTYPE IS CTXSYS.CTXRULE
  PARAMETERS ('LEXER CD_LEXER_DE FILTER CD_KLASSE_FILTER CLASSIFIER CD_KLASSE_SVM');

PROMPT 81 Klassifikation: Kontrolle

SELECT k.name, COUNT(*) regeln, ROUND(MAX(r.konfidenz)) beste_konfidenz
  FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id
 GROUP BY k.name ORDER BY k.name;

SELECT k.name, r.konfidenz, r.abfrage
  FROM klasse_regel r JOIN kategorie k ON k.id = r.kategorie_id
 ORDER BY k.name, r.konfidenz DESC;

SELECT cat_id, type, DBMS_LOB.GETLENGTH(rule) bytes FROM klasse_svm ORDER BY cat_id, type;

SELECT constraint_name, table_name, r_constraint_name, status, validated, rely FROM user_constraints
 WHERE table_name IN ('KLASSE_REGEL', 'KLASSE_SVM') AND constraint_type = 'R' ORDER BY constraint_name;

-- die Zeile des Modells: einzige Zeile ohne Kategorie
SELECT s.cat_id, s.type, DBMS_LOB.GETLENGTH(s.rule) bytes FROM klasse_svm s
 WHERE NOT EXISTS (SELECT 1 FROM kategorie k WHERE k.id = s.cat_id);

SELECT index_name, domidx_status, domidx_opstatus FROM user_indexes
 WHERE index_name IN ('KLASSE_REGEL_IX', 'KLASSE_SVM_IX') ORDER BY index_name;

SELECT err_index_name, err_text FROM ctx_user_index_errors
 WHERE err_index_name IN ('KLASSE_REGEL_IX', 'KLASSE_SVM_IX');
