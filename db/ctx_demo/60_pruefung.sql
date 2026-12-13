-- ============================================================================
-- CTX_DEMO – Prüfpaket CTX_DEMO_PRUEFUNG
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: CTX_DEMO (nach 50_beispiele)
--
-- Prüflauf:  SELECT * FROM TABLE(ctx_demo_pruefung.lauf);
--
-- Prüft die Objekte (Indizes, Präferenzen, Section Groups, Stopplisten, Thesaurus,
-- Index-Set), meldet wartende Zeilen und die Wissensbasis und führt jedes Beispiel
-- aus CTX_BEISPIEL aus: gefundene Zeilen gegen den erwarteten Bereich.
-- Liest nur – der Lauf ändert nichts (außer der Hilfstabelle CTX_ERKLAERUNG kurzzeitig).
-- ============================================================================

PROMPT 60 Prüfung: Paketspezifikation

CREATE OR REPLACE PACKAGE ctx_demo_pruefung AUTHID DEFINER AS

  TYPE t_zeile IS RECORD (
    nr        NUMBER,
    bereich   VARCHAR2(30),
    titel     VARCHAR2(200),
    erwartet  VARCHAR2(40),
    gefunden  VARCHAR2(40),
    ergebnis  VARCHAR2(20),
    hinweis   VARCHAR2(4000)
  );
  TYPE t_tab IS TABLE OF t_zeile;

  FUNCTION lauf RETURN t_tab PIPELINED;

END ctx_demo_pruefung;
/

PROMPT 60 Prüfung: Paketrumpf

CREATE OR REPLACE PACKAGE BODY ctx_demo_pruefung AS

  c_ok    CONSTANT VARCHAR2(20) := 'bestanden';
  c_fehl  CONSTANT VARCHAR2(20) := 'fehlgeschlagen';
  c_skip  CONSTANT VARCHAR2(20) := 'übersprungen';
  c_info  CONSTANT VARCHAR2(20) := 'Info';

  TYPE t_namen IS TABLE OF VARCHAR2(128);

  g_ok   PLS_INTEGER;
  g_fehl PLS_INTEGER;
  g_skip PLS_INTEGER;

  FUNCTION zeile (p_nr NUMBER, p_bereich VARCHAR2, p_titel VARCHAR2, p_erwartet VARCHAR2,
                  p_gefunden VARCHAR2, p_ergebnis VARCHAR2, p_hinweis VARCHAR2 DEFAULT NULL) RETURN t_zeile IS
    z t_zeile;
  BEGIN
    z.nr := p_nr;
    z.bereich := p_bereich;
    z.titel := SUBSTR(p_titel, 1, 200);
    z.erwartet := SUBSTR(p_erwartet, 1, 40);
    z.gefunden := SUBSTR(p_gefunden, 1, 40);
    z.ergebnis := p_ergebnis;
    z.hinweis := SUBSTR(p_hinweis, 1, 4000);
    IF p_ergebnis = c_ok THEN
      g_ok := g_ok + 1;
    ELSIF p_ergebnis = c_fehl THEN
      g_fehl := g_fehl + 1;
    ELSIF p_ergebnis = c_skip THEN
      g_skip := g_skip + 1;
    END IF;
    RETURN z;
  END zeile;

  FUNCTION zaehle (p_sql VARCHAR2) RETURN NUMBER IS
    l_n NUMBER;
  BEGIN
    EXECUTE IMMEDIATE p_sql INTO l_n;
    RETURN l_n;
  END zaehle;

  FUNCTION bereich_text (p_min NUMBER, p_max NUMBER) RETURN VARCHAR2 IS
  BEGIN
    IF p_max IS NULL THEN
      RETURN '>= ' || p_min;
    ELSIF p_min = p_max THEN
      RETURN TO_CHAR(p_min);
    ELSE
      RETURN p_min || '–' || p_max;
    END IF;
  END bereich_text;

  -- Objektprüfung: Anzahl aus einer Dictionary-Abfrage gegen den erwarteten Wert
  FUNCTION objekt (p_nr NUMBER, p_titel VARCHAR2, p_sql VARCHAR2, p_erwartet NUMBER) RETURN t_zeile IS
    l_n NUMBER;
  BEGIN
    l_n := zaehle(p_sql);
    RETURN zeile(p_nr, 'Objekte', p_titel, TO_CHAR(p_erwartet), TO_CHAR(l_n),
                 CASE WHEN l_n = p_erwartet THEN c_ok ELSE c_fehl END);
  EXCEPTION
    WHEN OTHERS THEN
      RETURN zeile(p_nr, 'Objekte', p_titel, TO_CHAR(p_erwartet), NULL, c_fehl, SQLERRM);
  END objekt;

  FUNCTION lauf RETURN t_tab PIPELINED IS
    l_indizes t_namen := t_namen('ORT_TEXT_IX', 'ORT_DOSSIER_IX', 'LEUCHTTURM_IX', 'LOGBUCH_IX', 'SAGE_IX',
                                 'HANDBUCH_HTML_IX', 'HANDBUCH_XML_IX', 'DOKUMENT_IX', 'DATEI_IX',
                                 'SEEWETTER_CAT_IX', 'WARNREGEL_IX', 'SCHIFF_JSON_IX', 'NOTIZ_IX', 'FUNKSPRUCH_IX');
    l_nr      NUMBER := 0;
    l_status  VARCHAR2(200);
    l_n       NUMBER;
    l_text    VARCHAR2(4000);
    l_ok      BOOLEAN;
  BEGIN
    g_ok := 0;
    g_fehl := 0;
    g_skip := 0;

    -- ---------------------------------------------------------------- Indizes
    FOR k IN 1 .. l_indizes.COUNT LOOP
      l_nr := l_nr + 1;
      BEGIN
        SELECT x.status || '/' || NVL(x.domidx_status, '-') || '/' || NVL(x.domidx_opstatus, '-')
          INTO l_status
          FROM user_indexes x
         WHERE x.index_name = l_indizes(k);
        l_ok := l_status NOT LIKE '%FAILED%' AND l_status NOT LIKE '%UNUSABLE%' AND l_status NOT LIKE '%IDXTYP_INVLD%';
        IF l_ok THEN
          SELECT COUNT(*) INTO l_n
            FROM user_ind_partitions p
           WHERE p.index_name = l_indizes(k)
             AND (p.status = 'UNUSABLE' OR p.domidx_opstatus = 'FAILED');
          l_ok := l_n = 0;
        END IF;
        PIPE ROW (zeile(l_nr, 'Indizes', l_indizes(k), 'gültig', l_status, CASE WHEN l_ok THEN c_ok ELSE c_fehl END));
      EXCEPTION
        WHEN NO_DATA_FOUND THEN
          PIPE ROW (zeile(l_nr, 'Indizes', l_indizes(k), 'gültig', 'fehlt', c_fehl));
      END;
    END LOOP;

    -- ---------------------------------------------------------------- Objekte (dynamisch: CTX-Sichten)
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Fehler beim Indizieren (CTX_USER_INDEX_ERRORS)',
                     'SELECT COUNT(*) FROM ctx_user_index_errors', 0));
    l_nr := l_nr + 1;
    -- ohne die Präferenzen des Nachtrags (Phase 27: Klassifikation und Clustering)
    PIPE ROW (objekt(l_nr, 'Präferenzen', 'SELECT COUNT(*) FROM ctx_user_preferences WHERE pre_name NOT IN '
                     || '(''CD_KLASSE_REGEL'', ''CD_KLASSE_SVM'', ''CD_KLASSE_FILTER'', ''CD_CLUSTER'')', 11));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Section Groups', 'SELECT COUNT(*) FROM ctx_user_section_groups', 4));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Stopplisten', 'SELECT COUNT(*) FROM ctx_user_stoplists', 2));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Thesaurus KUESTE',
                     'SELECT COUNT(*) FROM ctx_user_thesauri WHERE ths_name = ''KUESTE''', 1));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Index-Set CD_SET_SEEWETTER',
                     'SELECT COUNT(*) FROM ctx_user_index_sets WHERE ixs_name = ''CD_SET_SEEWETTER''', 1));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Paket CTX_DEMO_DIENSTE gültig',
                     'SELECT COUNT(*) FROM user_objects WHERE object_name = ''CTX_DEMO_DIENSTE'' AND status = ''VALID''', 2));
    l_nr := l_nr + 1;
    PIPE ROW (objekt(l_nr, 'Dateien geladen (DOKUMENT)',
                     'SELECT COUNT(*) FROM dokument WHERE DBMS_LOB.GETLENGTH(inhalt) > 0', 11));

    -- ---------------------------------------------------------------- Hinweise
    l_nr := l_nr + 1;
    BEGIN
      EXECUTE IMMEDIATE q'[SELECT LISTAGG(ort || ': ' || n, ', ') WITHIN GROUP (ORDER BY ort)
                             FROM (SELECT pnd_index_name || NVL2(pnd_partition_name, '.' || pnd_partition_name, '') ort,
                                          COUNT(*) n
                                     FROM ctx_user_pending
                                    GROUP BY pnd_index_name, pnd_partition_name)]' INTO l_text;
      PIPE ROW (zeile(l_nr, 'Hinweis', 'Wartende Zeilen (CTX_USER_PENDING)', NULL, NVL(l_text, 'keine'), c_info,
                      'Vor 70_pflege warten die 6 Nachzügler von FUNKSPRUCH; mit COMPATIBLE >= 20 '
                      || 'stehen sie in DR$…$C (die Sicht zeigt sie womöglich nicht).'));
    EXCEPTION
      WHEN OTHERS THEN
        PIPE ROW (zeile(l_nr, 'Hinweis', 'Wartende Zeilen (CTX_USER_PENDING)', NULL, NULL, c_info, SQLERRM));
    END;
    l_nr := l_nr + 1;
    SELECT COUNT(*) INTO l_n FROM funkspruch WHERE id > 100;
    PIPE ROW (zeile(l_nr, 'Hinweis', 'Nachzügler in FUNKSPRUCH', NULL, TO_CHAR(l_n), c_info,
                    'Ob sie schon im Index sind, zeigt Beispiel „Nachzügler noch nicht im Index“.'));
    l_nr := l_nr + 1;
    PIPE ROW (zeile(l_nr, 'Hinweis', 'ABOUT-Abfragen (Wissensbasis)', NULL,
                    CASE ctx_demo_dienste.about_moeglich WHEN 'J' THEN 'möglich' ELSE 'nicht möglich' END, c_info,
                    'Die Wissensbasis (Englisch/Französisch) kommt mit den Oracle Database Examples.'));

    -- ---------------------------------------------------------------- Beispiele
    FOR b IN (SELECT nr, modul, thema, titel, abfrage, erwartet_min, erwartet_max, pflicht
                FROM ctx_beispiel ORDER BY nr) LOOP
      BEGIN
        EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM (' || b.abfrage || ')' INTO l_n;
        l_ok := l_n >= b.erwartet_min AND (b.erwartet_max IS NULL OR l_n <= b.erwartet_max);
        PIPE ROW (zeile(1000 + b.nr, b.modul || ' ' || b.thema, b.titel, bereich_text(b.erwartet_min, b.erwartet_max),
                        TO_CHAR(l_n), CASE WHEN l_ok THEN c_ok ELSE c_fehl END));
      EXCEPTION
        WHEN OTHERS THEN
          PIPE ROW (zeile(1000 + b.nr, b.modul || ' ' || b.thema, b.titel,
                          bereich_text(b.erwartet_min, b.erwartet_max), NULL,
                          CASE b.pflicht WHEN 'N' THEN c_skip ELSE c_fehl END, SQLERRM));
      END;
    END LOOP;

    -- ---------------------------------------------------------------- Ergebnis
    PIPE ROW (zeile(9999, 'Ergebnis', g_ok || ' bestanden, ' || g_fehl || ' fehlgeschlagen, '
                    || g_skip || ' übersprungen', NULL, NULL,
                    CASE WHEN g_fehl = 0 THEN c_ok ELSE c_fehl END));
    -- die Ergebniszeile selbst nicht mitzählen
    RETURN;
  END lauf;

END ctx_demo_pruefung;
/

SELECT name, type, line, position, text FROM user_errors WHERE name = 'CTX_DEMO_PRUEFUNG' ORDER BY type, sequence;

PROMPT 60 Prüfung: Prüflauf

SELECT * FROM TABLE(ctx_demo_pruefung.lauf);
