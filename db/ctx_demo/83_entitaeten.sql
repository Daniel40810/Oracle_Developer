-- ============================================================================
-- CTX_DEMO – Nachtrag: Entitäten – Policies, eigene Regeln, Stopp-Entitäten
-- Oracle_Developer, Phase 27 (Nachtrag). Erzeugt von erzeuge_nachtrag.py – nicht von Hand ändern.
-- Ausführen als: CTX_DEMO (nach 80_meldungen)
-- ============================================================================

-- CTX_ENTITY.EXTRACT kennt nur Englisch. Darum zwei Policies:
--   CD_ENTITAETEN_EN  Oracles Regeln und Wörterbuch (Personen, Städte, Datum, E-Mail …)
--   CD_ENTITAETEN_DE  nur eigene Regeln (reguläre Ausdrücke) – das englische Wörterbuch
--                     gäbe auf deutschem Text Fehltreffer.
-- ADD_EXTRACT_RULE und ADD_STOP_ENTITY schreiben selbst ein COMMIT; wirksam erst nach COMPILE.
-- Die deutschen Regeln stehen in Umschrift (ä→a, ö→o, ü→u, ß→s, °→#): Nach diesen Zeichen verschluckt
-- EXTRACT den folgenden Leerraum. CTX_DEMO_LERNEN schreibt den Text vor EXTRACT ebenso um.

PROMPT 83 Entitäten: vorhandene Policies entfernen (Neulauf)

BEGIN
  FOR p IN (SELECT epl_name FROM ctx_user_extract_policies
             WHERE epl_name IN ('CD_ENTITAETEN_EN', 'CD_ENTITAETEN_DE')) LOOP
    ctx_entity.drop_extract_policy(p.epl_name);
  END LOOP;
END;
/

PROMPT 83 Entitäten: Policies

BEGIN
  -- mit Position (Namen im Paket können von der Dokumentation abweichen):
  -- Policy, Lexer (NULL = AUTO_LEXER), Oracles Regeln, Oracles Wörterbuch
  ctx_entity.create_extract_policy('CD_ENTITAETEN_EN', NULL, TRUE, TRUE);
  ctx_entity.create_extract_policy('CD_ENTITAETEN_DE', NULL, FALSE, FALSE);
END;
/

PROMPT 83 Entitäten: eigene Regeln für CD_ENTITAETEN_DE

BEGIN
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 1,
    q'[<rule><expression>((Blitzgruppe|Blitz|Unterbrochen|Gleichtakt|Funkel|Festfeuer)( (weis|rot|grun))+ [0-9]+(,[0-9]+)? s)</expression><type>leuchtfeuer_kennung</type><comments>Kennung in deutscher Schreibweise, z. B. Blitz weiß 10 s (Umschrift: Blitz weis 10 s)</comments></rule>]');
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 2,
    q'[<rule><expression>((Oc|Fl|Iso|Q|VQ|Mo)(\([0-9]+\))?( [WRG]+)? [0-9]+(,[0-9]+)?s)</expression><type>leuchtfeuer_kennung</type><comments>Internationale Kennung, z. B. Fl(2) R 10s</comments></rule>]');
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 3,
    q'[<rule><expression>([0-9]{1,2}#[0-9]{1,2}(,[0-9]+)?'[NS] [0-9]{1,3}#[0-9]{1,2}(,[0-9]+)?'[EOW])</expression><type>koordinate</type><comments>Position in Grad und Minuten, z. B. 54°10,5'N 008°17,3'E (Umschrift: 54#10,5'N 008#17,3'E)</comments></rule>]');
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 4,
    q'[<rule><expression>([0-9]{1,2}\.[0-9]{1,2}\.[0-9]{4})</expression><type>datum</type><comments>Datum in Ziffern, z. B. 13.12.2026</comments></rule>]');
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 5,
    q'[<rule><expression>([0-9]{1,2}\. (Januar|Februar|Marz|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember) [0-9]{4})</expression><type>datum</type><comments>Datum mit Monatsnamen, z. B. 3. Dezember 2026 (März in Umschrift: Marz)</comments></rule>]');
  ctx_entity.add_extract_rule('CD_ENTITAETEN_DE', 6,
    q'[<rule><expression>((MS|FK|SK|Kutter|Fahre|Seenotkreuzer|Tonnenleger) [A-Z][a-z]+(-[A-Z][a-z]+)?)</expression><type>schiffsname</type><comments>Schiffsname nach Kürzel oder Schiffsart, z. B. MS Seefalke, Fähre Uthlande (Umschrift: Fahre Uthlande)</comments></rule>]');
END;
/

PROMPT 83 Entitäten: Stopp-Entitäten

BEGIN
  -- mit Position: Policy, Name (NULL = jeder), Typ (NULL = jeder), Kommentar
  ctx_entity.add_stop_entity('CD_ENTITAETEN_EN', NULL, q'[day]',
                             q'[Wochentage nicht als Entität ausgeben]');
  -- Kutter Möwe in Umschrift, so sieht EXTRACT den Text
  ctx_entity.add_stop_entity('CD_ENTITAETEN_DE', q'[Kutter Mowe]', q'[schiffsname]',
                             q'[Probe: dieser Schiffsname wird ausgeblendet]');
END;
/

PROMPT 83 Entitäten: übersetzen (COMPILE)

BEGIN
  ctx_entity.compile('CD_ENTITAETEN_EN');
  ctx_entity.compile('CD_ENTITAETEN_DE');
END;
/

PROMPT 83 Entitäten: Kontrolle

SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name;
SELECT erl_policy_name, erl_rule_id, erl_type, erl_status FROM ctx_user_extract_rules ORDER BY 1, 2;
SELECT ese_policy_name, ese_name, ese_type, ese_status FROM ctx_user_extract_stop_entities ORDER BY 1;
