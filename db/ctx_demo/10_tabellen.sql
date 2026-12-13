-- ============================================================================
-- CTX_DEMO – Tabellen des Küstenarchivs, Geometrie-Metadaten, Dossier-Prozedur
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: CTX_DEMO (nach 00_anlegen)
-- Neulauf: löscht zuerst die Tabellen und damit alle Text-Indizes und Daten.
-- ============================================================================

PROMPT 10 Tabellen: vorhandene Tabellen entfernen (Neulauf)

DECLARE
  PROCEDURE weg(p_tabelle VARCHAR2) IS
  BEGIN
    EXECUTE IMMEDIATE 'DROP TABLE ' || p_tabelle || ' CASCADE CONSTRAINTS PURGE';
  EXCEPTION
    WHEN OTHERS THEN
      IF SQLCODE != -942 THEN
        RAISE;
      END IF;
  END;
BEGIN
  weg('ctx_beispiel');
  weg('ctx_erklaerung');
  weg('funkspruch');
  weg('notiz');
  weg('schiff');
  weg('warnregel');
  weg('seewetter');
  weg('datei');
  weg('dokument');
  weg('handbuch');
  weg('sage');
  weg('logbuch_eintrag');
  weg('logbuch');
  weg('leuchtturm');
  weg('ort');
  DELETE FROM user_sdo_geom_metadata WHERE table_name = 'ORT';
  COMMIT;
END;
/

PROMPT 10 Tabellen: ORT mit Geometrie, Beschreibung und Hilfsspalte für das Dossier

CREATE TABLE ort (
  id            NUMBER(4)      PRIMARY KEY,
  name          VARCHAR2(60)   NOT NULL,
  art           VARCHAR2(20)   NOT NULL,
  region        VARCHAR2(30),
  beschreibung  CLOB,
  dossier       CHAR(1)        DEFAULT 'x' NOT NULL,
  geometrie     SDO_GEOMETRY
);
COMMENT ON TABLE ort IS 'Orte an Nord- und Ostsee (Testdaten CTX_DEMO)';
COMMENT ON COLUMN ort.dossier IS 'Hilfsspalte für ORT_DOSSIER_IX (USER_DATASTORE); ändern stößt die Neuindizierung an';

CREATE TABLE leuchtturm (
  id       NUMBER(4)     PRIMARY KEY,
  ort_id   NUMBER(4)     REFERENCES ort,
  name     VARCHAR2(60)  NOT NULL,
  kennung  VARCHAR2(60),
  baujahr  NUMBER(4),
  hoehe    NUMBER(3),
  meer     VARCHAR2(10)  CHECK (meer IN ('Nordsee', 'Ostsee')),
  text     VARCHAR2(1000)
);
COMMENT ON TABLE leuchtturm IS 'Leuchttürme; Baujahr, Höhe und Kennung vereinfacht (Testdaten)';

CREATE TABLE logbuch (
  id        NUMBER(4)     PRIMARY KEY,
  schiff    VARCHAR2(40)  NOT NULL,
  jahr      NUMBER(4),
  kapitaen  VARCHAR2(60),
  inhalt    CHAR(1)       DEFAULT 'x' NOT NULL
);
COMMENT ON COLUMN logbuch.inhalt IS 'Hilfsspalte für LOGBUCH_IX (DETAIL_DATASTORE)';

CREATE TABLE logbuch_eintrag (
  logbuch_id  NUMBER(4)      REFERENCES logbuch,
  zeile       NUMBER(4),
  text        VARCHAR2(1000),
  PRIMARY KEY (logbuch_id, zeile)
);

CREATE TABLE sage (
  id       NUMBER(4)     PRIMARY KEY,
  titel    VARCHAR2(100) NOT NULL,
  sprache  VARCHAR2(10)  NOT NULL CHECK (sprache IN ('GERMAN', 'ENGLISH')),
  ort_id   NUMBER(4)     REFERENCES ort,
  text     CLOB
);
COMMENT ON COLUMN sage.sprache IS 'Sprachspalte für den MULTI_LEXER (LANGUAGE COLUMN)';

CREATE TABLE handbuch (
  id     NUMBER(4)     PRIMARY KEY,
  hafen  VARCHAR2(60)  NOT NULL,
  html   CLOB,
  xml    CLOB
);

CREATE TABLE dokument (
  id         NUMBER(4)      PRIMARY KEY,
  dateiname  VARCHAR2(100)  NOT NULL,
  dateiformat VARCHAR2(10)  NOT NULL CHECK (dateiformat IN ('BINARY', 'TEXT', 'IGNORE')),
  mime       VARCHAR2(100),
  inhalt     BLOB
);
COMMENT ON COLUMN dokument.dateiformat IS 'FORMAT COLUMN für AUTO_FILTER: BINARY, TEXT oder IGNORE';

CREATE TABLE datei (
  id         NUMBER(4)       PRIMARY KEY,
  dateiname  VARCHAR2(260)   NOT NULL
);
COMMENT ON TABLE datei IS 'Nur Dateinamen; den Inhalt liest DIRECTORY_DATASTORE aus CTX_DEMO_DATEIEN';

CREATE TABLE seewetter (
  id           NUMBER(4)       PRIMARY KEY,
  ausgabe      DATE            NOT NULL,
  gebiet       VARCHAR2(30)    NOT NULL,
  windstaerke  NUMBER(2)       NOT NULL,
  text         VARCHAR2(1000)  NOT NULL
);
COMMENT ON TABLE seewetter IS 'Seewetterberichte (erfunden) für den Katalog-Index CTXCAT';

CREATE TABLE warnregel (
  id     NUMBER(4)      PRIMARY KEY,
  name   VARCHAR2(60)   NOT NULL,
  regel  VARCHAR2(400)  NOT NULL
);
COMMENT ON TABLE warnregel IS 'Gespeicherte Abfragen für CTXRULE / MATCHES';

CREATE TABLE schiff (
  id     NUMBER(4)     PRIMARY KEY,
  name   VARCHAR2(60)  NOT NULL,
  daten  CLOB          CONSTRAINT schiff_daten_json CHECK (daten IS JSON)
);

CREATE TABLE notiz (
  id    NUMBER(4)       PRIMARY KEY,
  text  VARCHAR2(1000)  NOT NULL
);

CREATE TABLE funkspruch (
  id          NUMBER(6)       PRIMARY KEY,
  gesendet    DATE            NOT NULL,
  rufzeichen  VARCHAR2(20),
  text        VARCHAR2(1000)  NOT NULL
)
PARTITION BY RANGE (gesendet) (
  PARTITION p2024 VALUES LESS THAN (DATE '2025-01-01'),
  PARTITION p2025 VALUES LESS THAN (DATE '2026-01-01'),
  PARTITION p2026 VALUES LESS THAN (DATE '2027-01-01'),
  PARTITION pmax  VALUES LESS THAN (MAXVALUE)
);
COMMENT ON TABLE funkspruch IS 'Funksprüche je Jahr partitioniert; lokaler Text-Index mit SYNC von Hand';

PROMPT 10 Tabellen: Erklärtabelle für CTX_QUERY.EXPLAIN

CREATE TABLE ctx_erklaerung (
  explain_id   VARCHAR2(30),
  id           NUMBER,
  parent_id    NUMBER,
  operation    VARCHAR2(30),
  options      VARCHAR2(30),
  object_name  VARCHAR2(255),
  position     NUMBER,
  cardinality  NUMBER
);

PROMPT 10 Tabellen: Beispielkatalog

CREATE TABLE ctx_beispiel (
  nr            NUMBER(4)       PRIMARY KEY,
  modul         NUMBER(2)       NOT NULL,
  thema         VARCHAR2(40)    NOT NULL,
  titel         VARCHAR2(120)   NOT NULL,
  index_name    VARCHAR2(128),
  abfrage       CLOB            NOT NULL,
  erwartet_min  NUMBER,
  erwartet_max  NUMBER,
  pflicht       CHAR(1)         DEFAULT 'J' NOT NULL CHECK (pflicht IN ('J', 'N')),
  erklaerung    VARCHAR2(1000)
);
COMMENT ON TABLE ctx_beispiel IS 'Beispiele zu Oracle Text: Abfrage und erwartete Trefferzahl (Bereich)';
COMMENT ON COLUMN ctx_beispiel.pflicht IS 'N: hängt von der Installation ab; ein Fehler zählt nicht als fehlgeschlagen';

PROMPT 10 Tabellen: Geometrie-Metadaten (WGS 84)

INSERT INTO user_sdo_geom_metadata (table_name, column_name, diminfo, srid)
VALUES ('ORT', 'GEOMETRIE',
        SDO_DIM_ARRAY(SDO_DIM_ELEMENT('X', -180, 180, 0.05),
                      SDO_DIM_ELEMENT('Y', -90, 90, 0.05)),
        8307);
COMMIT;

PROMPT 10 Tabellen: Prozedur für den USER_DATASTORE (Dossier je Ort)

-- Setzt für einen Ort ein Dokument zusammen: Name und Art, Beschreibung,
-- dazu die Leuchttürme und Sagen des Orts. Kein COMMIT, kein DDL (Regel für USER_DATASTORE).
-- Ändert sich die Prozedur, muss ORT_DOSSIER_IX neu gebaut werden.
CREATE OR REPLACE PROCEDURE ctx_demo_dossier (r IN ROWID, c IN OUT NOCOPY CLOB) IS
  PROCEDURE dazu(p_text VARCHAR2) IS
  BEGIN
    IF p_text IS NOT NULL THEN
      DBMS_LOB.WRITEAPPEND(c, LENGTH(p_text) + 1, p_text || CHR(10));
    END IF;
  END;
BEGIN
  FOR o IN (SELECT id, name, art, beschreibung FROM ort WHERE ROWID = r) LOOP
    dazu(o.name || ' (' || o.art || ')');
    IF o.beschreibung IS NOT NULL AND DBMS_LOB.GETLENGTH(o.beschreibung) > 0 THEN
      DBMS_LOB.APPEND(c, o.beschreibung);
      dazu(' ');
    END IF;
    FOR l IN (SELECT name, kennung, text FROM leuchtturm WHERE ort_id = o.id ORDER BY id) LOOP
      dazu(l.name);
      dazu(l.kennung);
      dazu(l.text);
    END LOOP;
    FOR s IN (SELECT titel, text FROM sage WHERE ort_id = o.id ORDER BY id) LOOP
      dazu(s.titel);
      IF s.text IS NOT NULL AND DBMS_LOB.GETLENGTH(s.text) > 0 THEN
        DBMS_LOB.APPEND(c, s.text);
        dazu(' ');
      END IF;
    END LOOP;
  END LOOP;
END ctx_demo_dossier;
/

SELECT table_name, partitioned FROM user_tables ORDER BY table_name;
