-- ============================================================================
-- CTX_DEMO – Paket CTX_DEMO_DIENSTE: Oracle-Text-Dienste als SQL-Funktionen
-- Oracle_Developer, Phase 20 (Oracle Text)
-- Ausführen als: CTX_DEMO (nach 40_indizes)
--
-- Macht CTX_DOC, CTX_QUERY, CTX_REPORT in SELECT nutzbar: Ausschnitt, Markierung,
-- gefilterter Text, Wörter eines Dokuments, Zerlegung ohne Index, Trefferzahl,
-- Erklärbaum, Facetten, Wörterverzeichnis, Regeln, Berichte. Grundlage für die
-- Beispiele (50) und später für die Werkbank (Phase 22) und das Cockpit (Phase 23).
--
-- Alle Funktionen laufen als autonome Transaktion: Einige CTX-Aufrufe schreiben
-- intern in Tabellen, und das wäre in einer Abfrage sonst nicht erlaubt.
-- ============================================================================

PROMPT 45 Dienste: Paketspezifikation

CREATE OR REPLACE PACKAGE ctx_demo_dienste AUTHID DEFINER AS

  TYPE t_token IS RECORD (nr NUMBER, token VARCHAR2(255), stelle NUMBER, laenge NUMBER);
  TYPE t_tokens IS TABLE OF t_token;

  TYPE t_knoten IS RECORD (id NUMBER, eltern NUMBER, operation VARCHAR2(30), optionen VARCHAR2(30),
                           objekt VARCHAR2(255), position NUMBER, kardinalitaet NUMBER);
  TYPE t_baum IS TABLE OF t_knoten;

  TYPE t_facette IS RECORD (wert VARCHAR2(400), anzahl NUMBER);
  TYPE t_facetten IS TABLE OF t_facette;

  TYPE t_wort IS RECORD (wort VARCHAR2(255), dokumente NUMBER);
  TYPE t_woerter IS TABLE OF t_wort;

  TYPE t_regel IS RECORD (id NUMBER, name VARCHAR2(60));
  TYPE t_regeln IS TABLE OF t_regel;

  -- Ausschnitt (KWIC) um die Treffer; Treffer zwischen p_start und p_ende
  FUNCTION snippet (p_index VARCHAR2, p_rowid ROWID, p_abfrage VARCHAR2,
                    p_start VARCHAR2 DEFAULT '«', p_ende VARCHAR2 DEFAULT '»') RETURN VARCHAR2;

  -- Ganzer Text mit markierten Treffern; für die Werkbank CHR(1)/CHR(2)
  FUNCTION markup (p_index VARCHAR2, p_rowid ROWID, p_abfrage VARCHAR2,
                   p_start VARCHAR2 DEFAULT '«', p_ende VARCHAR2 DEFAULT '»') RETURN CLOB;

  -- Text, wie ihn der Filter (z. B. AUTO_FILTER) liefert
  FUNCTION filtertext (p_index VARCHAR2, p_rowid ROWID) RETURN CLOB;

  -- Wörter eines indizierten Dokuments (CTX_DOC.TOKENS)
  FUNCTION tokens (p_index VARCHAR2, p_rowid ROWID) RETURN t_tokens PIPELINED;

  -- Wörter eines beliebigen Texts über eine Policy, ohne Index (CTX_DOC.POLICY_TOKENS)
  FUNCTION zerlege (p_text VARCHAR2, p_policy VARCHAR2 DEFAULT 'CD_POLICY_DE') RETURN t_tokens PIPELINED;

  -- Ausschnitt eines beliebigen Texts über eine Policy (CTX_DOC.POLICY_SNIPPET)
  FUNCTION vorschau (p_text VARCHAR2, p_abfrage VARCHAR2, p_policy VARCHAR2 DEFAULT 'CD_POLICY_DE') RETURN VARCHAR2;

  -- Trefferzahl ohne Abfrage der Tabelle (CTX_QUERY.COUNT_HITS)
  FUNCTION treffer (p_index VARCHAR2, p_abfrage VARCHAR2) RETURN NUMBER;

  -- Erklärbaum einer Abfrage (CTX_QUERY.EXPLAIN)
  FUNCTION erklaere (p_index VARCHAR2, p_abfrage VARCHAR2) RETURN t_baum PIPELINED;

  -- Treffer je Wert eines SDATA-Abschnitts (CTX_QUERY.RESULT_SET)
  FUNCTION facetten (p_index VARCHAR2, p_abfrage VARCHAR2, p_sdata VARCHAR2) RETURN t_facetten PIPELINED;

  -- Nachbarn eines Worts im Wörterverzeichnis mit Dokumentzahl (CTX_QUERY.BROWSE_WORDS)
  FUNCTION woerter (p_index VARCHAR2, p_wort VARCHAR2, p_anzahl NUMBER DEFAULT 10) RETURN t_woerter PIPELINED;

  -- Warnregeln (CTXRULE), die zu einem Text passen
  FUNCTION regeln_fuer (p_text VARCHAR2) RETURN t_regeln PIPELINED;

  -- Berichte (CTX_REPORT)
  FUNCTION beschreibung (p_index VARCHAR2) RETURN CLOB;
  FUNCTION skript (p_index VARCHAR2) RETURN CLOB;
  FUNCTION groesse (p_index VARCHAR2) RETURN CLOB;

  -- 'J', wenn ABOUT-Abfragen laufen (Wissensbasis installiert), sonst 'N'
  FUNCTION about_moeglich RETURN VARCHAR2;

END ctx_demo_dienste;
/

PROMPT 45 Dienste: Paketrumpf

CREATE OR REPLACE PACKAGE BODY ctx_demo_dienste AS

  FUNCTION snippet (p_index VARCHAR2, p_rowid ROWID, p_abfrage VARCHAR2,
                    p_start VARCHAR2 DEFAULT '«', p_ende VARCHAR2 DEFAULT '»') RETURN VARCHAR2 IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_text VARCHAR2(32767);
  BEGIN
    ctx_doc.set_key_type('ROWID');
    l_text := ctx_doc.snippet(index_name         => p_index,
                              textkey            => ROWIDTOCHAR(p_rowid),
                              text_query         => p_abfrage,
                              starttag           => p_start,
                              endtag             => p_ende,
                              entity_translation => FALSE,
                              separator          => ' … ');
    COMMIT;
    RETURN SUBSTRB(l_text, 1, 4000);
  END snippet;

  FUNCTION markup (p_index VARCHAR2, p_rowid ROWID, p_abfrage VARCHAR2,
                   p_start VARCHAR2 DEFAULT '«', p_ende VARCHAR2 DEFAULT '»') RETURN CLOB IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_text CLOB;
  BEGIN
    ctx_doc.set_key_type('ROWID');
    ctx_doc.markup(index_name => p_index,
                   textkey    => ROWIDTOCHAR(p_rowid),
                   text_query => p_abfrage,
                   restab     => l_text,
                   plaintext  => TRUE,
                   starttag   => p_start,
                   endtag     => p_ende);
    COMMIT;
    RETURN l_text;
  END markup;

  FUNCTION filtertext (p_index VARCHAR2, p_rowid ROWID) RETURN CLOB IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_text CLOB;
  BEGIN
    ctx_doc.set_key_type('ROWID');
    ctx_doc.filter(index_name => p_index,
                   textkey    => ROWIDTOCHAR(p_rowid),
                   restab     => l_text,
                   plaintext  => TRUE);
    COMMIT;
    RETURN l_text;
  END filtertext;

  FUNCTION liste (p_tab ctx_doc.token_tab) RETURN t_tokens IS
    l_aus t_tokens := t_tokens();
    i     PLS_INTEGER := p_tab.FIRST;
  BEGIN
    WHILE i IS NOT NULL LOOP
      l_aus.EXTEND;
      l_aus(l_aus.LAST).nr := l_aus.LAST;
      l_aus(l_aus.LAST).token := p_tab(i).token;
      l_aus(l_aus.LAST).stelle := p_tab(i).offset;
      l_aus(l_aus.LAST).laenge := p_tab(i).length;
      i := p_tab.NEXT(i);
    END LOOP;
    RETURN l_aus;
  END liste;

  FUNCTION tokens (p_index VARCHAR2, p_rowid ROWID) RETURN t_tokens PIPELINED IS
    l_aus t_tokens;
    PROCEDURE holen IS
      PRAGMA AUTONOMOUS_TRANSACTION;
      l_tab ctx_doc.token_tab;
    BEGIN
      ctx_doc.set_key_type('ROWID');
      ctx_doc.tokens(index_name => p_index, textkey => ROWIDTOCHAR(p_rowid), restab => l_tab);
      COMMIT;
      l_aus := liste(l_tab);
    END holen;
  BEGIN
    holen;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END tokens;

  FUNCTION zerlege (p_text VARCHAR2, p_policy VARCHAR2 DEFAULT 'CD_POLICY_DE') RETURN t_tokens PIPELINED IS
    l_aus t_tokens;
    PROCEDURE holen IS
      PRAGMA AUTONOMOUS_TRANSACTION;
      l_tab ctx_doc.token_tab;
      l_doc VARCHAR2(32767) := p_text;
    BEGIN
      ctx_doc.policy_tokens(policy_name => p_policy, document => l_doc, restab => l_tab);
      COMMIT;
      l_aus := liste(l_tab);
    END holen;
  BEGIN
    holen;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END zerlege;

  FUNCTION vorschau (p_text VARCHAR2, p_abfrage VARCHAR2, p_policy VARCHAR2 DEFAULT 'CD_POLICY_DE') RETURN VARCHAR2 IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_doc  VARCHAR2(32767) := p_text;
    l_text VARCHAR2(32767);
  BEGIN
    l_text := ctx_doc.policy_snippet(policy_name        => p_policy,
                                     document           => l_doc,
                                     text_query         => p_abfrage,
                                     starttag           => '«',
                                     endtag             => '»',
                                     entity_translation => FALSE,
                                     separator          => ' … ');
    COMMIT;
    RETURN SUBSTRB(l_text, 1, 4000);
  END vorschau;

  FUNCTION treffer (p_index VARCHAR2, p_abfrage VARCHAR2) RETURN NUMBER IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_n NUMBER;
  BEGIN
    l_n := ctx_query.count_hits(index_name => p_index, text_query => p_abfrage, exact => TRUE);
    COMMIT;
    RETURN l_n;
  END treffer;

  FUNCTION erklaere (p_index VARCHAR2, p_abfrage VARCHAR2) RETURN t_baum PIPELINED IS
    l_aus t_baum := t_baum();
    PROCEDURE holen IS
      PRAGMA AUTONOMOUS_TRANSACTION;
      l_id VARCHAR2(30) := SUBSTR(RAWTOHEX(SYS_GUID()), 1, 30);
    BEGIN
      ctx_query.explain(index_name    => p_index,
                        text_query    => p_abfrage,
                        explain_table => 'CTX_ERKLAERUNG',
                        sharelevel    => 1,
                        explain_id    => l_id);
      SELECT id, parent_id, operation, options, object_name, position, cardinality
        BULK COLLECT INTO l_aus
        FROM ctx_erklaerung
       WHERE explain_id = l_id
       ORDER BY id;
      DELETE FROM ctx_erklaerung WHERE explain_id = l_id;
      COMMIT;
    END holen;
  BEGIN
    holen;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END erklaere;

  FUNCTION facetten (p_index VARCHAR2, p_abfrage VARCHAR2, p_sdata VARCHAR2) RETURN t_facetten PIPELINED IS
    l_aus t_facetten := t_facetten();
    PROCEDURE holen IS
      PRAGMA AUTONOMOUS_TRANSACTION;
      l_rs   CLOB;
      l_desc CLOB := '<ctx_result_set_descriptor><count/><group sdata="' || p_sdata
                     || '"><count exact="true"/></group></ctx_result_set_descriptor>';
    BEGIN
      DBMS_LOB.CREATETEMPORARY(l_rs, TRUE);
      ctx_query.result_set(index_name            => p_index,
                           query                 => p_abfrage,
                           result_set_descriptor => l_desc,
                           result_set            => l_rs);
      COMMIT;
      SELECT x.wert, x.anzahl
        BULK COLLECT INTO l_aus
        FROM XMLTABLE('/ctx_result_set/groups/group' PASSING XMLTYPE(l_rs)
                      COLUMNS wert   VARCHAR2(400) PATH '@value',
                              anzahl NUMBER        PATH 'count') x;
      DBMS_LOB.FREETEMPORARY(l_rs);
    END holen;
  BEGIN
    holen;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END facetten;

  FUNCTION woerter (p_index VARCHAR2, p_wort VARCHAR2, p_anzahl NUMBER DEFAULT 10) RETURN t_woerter PIPELINED IS
    l_aus t_woerter := t_woerter();
    PROCEDURE holen IS
      PRAGMA AUTONOMOUS_TRANSACTION;
      l_tab ctx_query.browse_tab;
      i     PLS_INTEGER;
    BEGIN
      ctx_query.browse_words(p_index, p_wort, l_tab, p_anzahl, ctx_query.browse_around);
      COMMIT;
      i := l_tab.FIRST;
      WHILE i IS NOT NULL LOOP
        l_aus.EXTEND;
        l_aus(l_aus.LAST).wort := l_tab(i).word;
        l_aus(l_aus.LAST).dokumente := l_tab(i).doc_count;
        i := l_tab.NEXT(i);
      END LOOP;
    END holen;
  BEGIN
    holen;
    FOR i IN 1 .. l_aus.COUNT LOOP
      PIPE ROW (l_aus(i));
    END LOOP;
    RETURN;
  END woerter;

  FUNCTION regeln_fuer (p_text VARCHAR2) RETURN t_regeln PIPELINED IS
    l_zeile t_regel;
  BEGIN
    FOR r IN (SELECT id, name FROM warnregel WHERE MATCHES(regel, p_text) > 0 ORDER BY id) LOOP
      l_zeile.id := r.id;
      l_zeile.name := r.name;
      PIPE ROW (l_zeile);
    END LOOP;
    RETURN;
  END regeln_fuer;

  -- CTX_REPORT dynamisch: Das Paket kompiliert auch, falls sich eine Signatur unterscheidet.
  FUNCTION bericht (p_aufruf VARCHAR2, p_index VARCHAR2) RETURN CLOB IS
    PRAGMA AUTONOMOUS_TRANSACTION;
    l_text CLOB;
  BEGIN
    EXECUTE IMMEDIATE 'BEGIN :r := ' || p_aufruf || '(:i); END;' USING OUT l_text, IN p_index;
    COMMIT;
    RETURN l_text;
  END bericht;

  FUNCTION beschreibung (p_index VARCHAR2) RETURN CLOB IS
  BEGIN
    RETURN bericht('ctx_report.describe_index', p_index);
  END beschreibung;

  FUNCTION skript (p_index VARCHAR2) RETURN CLOB IS
  BEGIN
    RETURN bericht('ctx_report.create_index_script', p_index);
  END skript;

  FUNCTION groesse (p_index VARCHAR2) RETURN CLOB IS
  BEGIN
    RETURN bericht('ctx_report.index_size', p_index);
  END groesse;

  FUNCTION about_moeglich RETURN VARCHAR2 IS
    l_n NUMBER;
  BEGIN
    EXECUTE IMMEDIATE q'[SELECT COUNT(*) FROM sage WHERE CONTAINS(text,
      '<query><textquery lang="english" grammar="CONTEXT">about(storm)</textquery></query>') > 0]' INTO l_n;
    RETURN 'J';
  EXCEPTION
    WHEN OTHERS THEN
      RETURN 'N';
  END about_moeglich;

END ctx_demo_dienste;
/

SELECT name, type, line, position, text FROM user_errors WHERE name = 'CTX_DEMO_DIENSTE' ORDER BY type, sequence;

SELECT object_name, object_type, status FROM user_objects WHERE object_name = 'CTX_DEMO_DIENSTE';
