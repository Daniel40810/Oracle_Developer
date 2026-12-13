-- ============================================================================
-- CTX_DEMO – Thesaurus KUESTE
-- Oracle_Developer, Phase 20 (Oracle Text). Erzeugt von erzeuge.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO
-- ============================================================================

PROMPT 35 Thesaurus: KUESTE anlegen

BEGIN
  ctx_thes.drop_thesaurus('KUESTE');
EXCEPTION
  WHEN OTHERS THEN NULL;
END;
/

BEGIN
  ctx_thes.create_thesaurus('KUESTE', FALSE);
  -- Synonyme
  ctx_thes.create_relation('KUESTE', 'Leuchtturm', 'SYN', 'Leuchtfeuer');
  ctx_thes.create_relation('KUESTE', 'Sturmflut', 'SYN', 'Mandränke');
  ctx_thes.create_relation('KUESTE', 'Wikinger', 'SYN', 'Nordmänner');
  -- Ober- und Unterbegriffe: 'Schiff' NT 'Segelschiff' heißt: Segelschiff ist ein Unterbegriff von Schiff
  ctx_thes.create_relation('KUESTE', 'Schiff', 'NT', 'Segelschiff');
  ctx_thes.create_relation('KUESTE', 'Schiff', 'NT', 'Kutter');
  ctx_thes.create_relation('KUESTE', 'Schiff', 'NT', 'Fähre');
  ctx_thes.create_relation('KUESTE', 'Schiff', 'NT', 'Frachter');
  ctx_thes.create_relation('KUESTE', 'Segelschiff', 'NT', 'Kogge');
  ctx_thes.create_relation('KUESTE', 'Segelschiff', 'NT', 'Ewer');
  ctx_thes.create_relation('KUESTE', 'Seezeichen', 'NT', 'Leuchtturm');
  ctx_thes.create_relation('KUESTE', 'Seezeichen', 'NT', 'Tonne');
  ctx_thes.create_relation('KUESTE', 'Seezeichen', 'NT', 'Bake');
  -- verwandte Begriffe
  ctx_thes.create_relation('KUESTE', 'Watt', 'RT', 'Priel');
  ctx_thes.create_relation('KUESTE', 'Deich', 'RT', 'Warft');
END;
/

SELECT ctx_thes.syn('Leuchtturm', 'KUESTE') synonyme, ctx_thes.nt('Schiff', 2, 'KUESTE') unterbegriffe FROM dual;
