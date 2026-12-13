# CTX_DEMO – Oracle Text zum Ausprobieren

Phase 20 von Oracle_Developer: ein eigenes Schema mit den nützlichen Möglichkeiten von Oracle Text
(CTXSYS) an einem kleinen „Küstenarchiv“. Es dient als Spielwiese und als Prüfgrundlage für die
Phasen 21 bis 23 (Objektbaum, Textsuche-Werkbank, Cockpit/Diagramm/Karte).

Orte und Koordinaten sind echt (gerundet). Baujahre, Höhen und Kennungen der Leuchttürme sind
vereinfacht; Logbücher, Wetterberichte, Funksprüche, Hafenhandbücher und der Hafen „Möwenort“ sind
erfunden. Das sind Testdaten, keine Quelle.

## Reihenfolge

| Skript | als | Inhalt |
|---|---|---|
| `00_anlegen.sql` | DBA (z. B. SYSTEM in der PDB von DB02) | Benutzer CTX_DEMO, Rechte, Directory `CTX_DEMO_DATEIEN` → `C:\OracleDaten\CTX_DEMO`. Vorher `<<PASSWORT>>` ersetzen. |
| `10_tabellen.sql` | CTX_DEMO | 13 Tabellen, Erklärtabelle, Beispielkatalog, Geometrie-Metadaten, Prozedur `ctx_demo_dossier` |
| `20_praeferenzen.sql` | CTX_DEMO | Lexer, Wortlisten, Stopplisten, Speicher, Section Groups, Datastores, Policies, Index-Set |
| `30_daten.sql` | CTX_DEMO | Küstenarchiv (rund 220 Zeilen) |
| `31_dateien.sql` | CTX_DEMO | 11 Dateien aus dem Directory als BLOB laden, 10 Dateinamen für `DATEI` |
| `35_thesaurus.sql` | CTX_DEMO | Thesaurus `KUESTE` |
| `40_indizes.sql` | CTX_DEMO | 14 Text-Indizes, 1 räumlicher Index, 6 Nachzügler-Funksprüche |
| `45_dienste.sql` | CTX_DEMO | Paket `CTX_DEMO_DIENSTE` (Snippet, Markup, Tokens, Explain, Facetten …) |
| `50_beispiele.sql` | CTX_DEMO | gespeicherte Abfrage `SQE_STURM`, Katalog `CTX_BEISPIEL` (114 Beispiele) |
| `60_pruefung.sql` | CTX_DEMO | Paket `CTX_DEMO_PRUEFUNG` und Prüflauf |
| `70_pflege.sql` | CTX_DEMO | SYNC, OPTIMIZE und Bericht vorführen (ändert den Index-Zustand) |
| `99_abbauen.sql` | CTX_DEMO, dann DBA | alles wieder entfernen |

Alle Skripte laufen im Worksheet von Oracle_Developer (nur `PROMPT`, `EXEC`, `DBMS_OUTPUT`;
kein `@`, kein `CONNECT`) und ebenso im SQL Developer. Jedes Skript ab `10` lässt sich erneut
ausführen; `10_tabellen` löscht dabei Tabellen, Daten und Text-Indizes.

Vor `31_dateien`: Der Inhalt von `dateien/` muss in `C:\OracleDaten\CTX_DEMO` liegen.

## Nachtrag: Klassifikation, Clustering, Entitäten (Phase 27)

Drei Module mehr (11–13) auf einem neuen Bestand: 168 deutsche Kurzmeldungen in sechs Kategorien
(Wetter, Verkehr und Lotsen, Seenot, Hafenbetrieb, Fischerei, Fähre) – je Kategorie 24 zum Lernen
und 4 zum Prüfen – und 15 englische Meldungen für die Entitäten. Die Skripte aus Phase 20 bleiben,
wie sie sind; nur `00_anlegen`, `60_pruefung` und `99_abbauen` sind ergänzt.

| Skript | als | Inhalt |
|---|---|---|
| `05_rechte_nachtrag.sql` | DBA | EXECUTE auf `CTXSYS.CTX_CLS` und `CTX_ENTITY` für CTX_DEMO |
| `60_pruefung.sql` | CTX_DEMO | neu einspielen: die Zahl der Präferenzen zählt die des Nachtrags nicht mit |
| `80_meldungen.sql` | CTX_DEMO | `KATEGORIE`, `MELDUNG` (Teil TRAIN/TEST), `MELDUNG_KATEGORIE`, `MELDUNG_EN`; Index `MELDUNG_IX` |
| `81_klassifikation.sql` | CTX_DEMO | `CTX_CLS.TRAIN` mit `RULE_CLASSIFIER` (lesbare Regeln in `KLASSE_REGEL`) und `SVM_CLASSIFIER` (binär in `KLASSE_SVM`), je ein CTXRULE-Index; Fremdschlüssel auf `KATEGORIE` (seit Phase 28, bei `KLASSE_SVM` nur als Angabe) |
| `82_clustering.sql` | CTX_DEMO | `CTX_CLS.CLUSTERING` (K-Means, höchstens 8 Gruppen) in `CLUSTER_DOK` und `CLUSTER_GRUPPE` |
| `83_entitaeten.sql` | CTX_DEMO | Policies `CD_ENTITAETEN_EN` (Oracles Regeln und Wörterbuch) und `CD_ENTITAETEN_DE` (6 eigene Regeln: Leuchtfeuer-Kennung, Koordinate, Datum, Schiffsname), Stopp-Entitäten, `COMPILE` |
| `84_lernen.sql` | CTX_DEMO | Paket `CTX_DEMO_LERNEN`: `klassifiziere`, `beste`, `pruefe`, `entitaeten`, `entitaeten_xml`, `umschrift` |
| `85_beispiele_nachtrag.sql` | CTX_DEMO | Beispiele 115–152; hebt die Bereiche von fünf Beispielen aus Phase 20 an (Präferenzen, Indizes und Policies, Hilfstabellen); wiederholbar |
| `89_diagnose_nachtrag.sql` | CTX_DEMO | Fehlersuche: Regeln des Entscheidungsbaums und ein Versuch mit anderen Einstellungen, was die Policies finden, Probe-Policy für einzelne Teile einer Regel; legt nur Probe-Objekte an und räumt sie weg |

Reihenfolge: `05` (DBA), dann als CTX_DEMO `60`, `80`, `81`, `82`, `83`, `84`, `85`, dann der Prüflauf.
Training und Clustering schreiben nur ihre eigenen Ergebnistabellen; `81` und `82` lassen sich
jederzeit neu ausführen. Wer `50_beispiele` neu einspielt, spielt danach `85` neu ein.

- **Klassifikation:** Lernen aus Beispielen. Der Entscheidungsbaum schreibt Regeln als Abfragen
  (`&` UND, `~` NICHT) mit Konfidenz – man kann sie lesen und von Hand nachbessern. SVM lernt
  binäre Regeln, meist genauer. Beide liegen unter einem CTXRULE-Index; eine neue Meldung ordnet
  `MATCHES` ein. `ctx_demo_lernen.pruefe('REGEL' | 'SVM')` misst an den 24 Prüfmeldungen.
- **Clustering:** Gruppen ohne Vorgabe. Beispiel „Gruppen gegen Kategorien“ zeigt, wie nah sie den
  Kategorien kommen, die das Verfahren nie gesehen hat.
- **Entitäten:** `CTX_ENTITY.EXTRACT` kennt nur Englisch. Die deutschen Regeln sind reguläre
  Ausdrücke (die erste Klammer wird zur Entität) in einer eigenen Policy ohne das englische
  Wörterbuch. „Kutter Möwe“ ist als Stopp-Entität ausgeblendet, Wochentage in der englischen Policy.
  Oracles Wörterbuch erkennt Personen am Titel („Professor Maria Weber“), Namen hinter einer
  Berufsbezeichnung („Captain John Miller“) nicht.
- **Umschrift vor EXTRACT:** Nach einem Wort mit ä, ö, ü, ß oder ° verschluckt EXTRACT den folgenden
  Leerraum („Blitz weiß rot 10 s“ wurde zu „Blitz weißrot 10 s“, „Kutter Möwe meldet“ zu „Kutter
  Möwemeldet“). `CTX_DEMO_LERNEN` gibt EXTRACT darum den Text Zeichen für Zeichen umgeschrieben:
  ä→a, ö→o, ü→u, ß→s, °→#, sonst Nicht-ASCII → _. Die Länge bleibt gleich, also gilt die Fundstelle
  auch im Original, und der Fund kommt aus dem Original zurück. Die eigenen Regeln stehen in derselben
  Umschrift („Blitz weis“, „Fahre“, „54#10'N“), die Stopp-Entität heißt „Kutter Mowe“.
  `entitaeten(…, p_umschrift => 'N')` zeigt den Vergleich ohne Umschrift.
- **Aufruf mit Position:** `CTX_CLS` und `CTX_ENTITY` werden in den Skripten mit Position aufgerufen.
  Benannt nach der Dokumentation (`preference => …`) endete `CTX_CLS.TRAIN` in PLS-00306 – die Namen
  im Paket weichen ab. Die erste Abfrage in `81` zeigt, welche Namen das Paket wirklich führt.
- **Dezimalpunkt beim Clustering:** `CTX_CLS.CLUSTERING` scheiterte in einer deutschen Sitzung
  (Dezimalkomma) mit ORA-00936 in `drvodm.odm_genmodel`. `82` stellt dafür kurz
  `NLS_NUMERIC_CHARACTERS = '.,'` ein und danach den alten Wert zurück.
- **Entscheidungsbaum gegen SVM:** Mit 12 Lernmeldungen je Kategorie lernte der Entscheidungsbaum
  Einzelwörter auswendig (Zahlen, Ortsnamen) und traf nur 3 der 24 Prüfmeldungen; andere
  Einstellungen (THRESHOLD, PRUNE_LEVEL) halfen nicht. Mit 12 weiteren Lernmeldungen je Kategorie
  (Fachwortschatz) wurden es 9 von 24 – jede Regel hängt an einem einzelnen Wort (für Fähre
  `{ABFAHRTEN}`, `{STUNDE}` statt `{FÄHRE}`). SVM trifft alle 24. Der Entscheidungsbaum bleibt als
  Gegenbeispiel: lesbar, aber bei wenigen kurzen Texten unsicher (Beispiel 126 ab 9).
- **Grenzen von EXTRACT:** Eine Koordinate direkt vor dem Satzpunkt („…007°53'E.“) und ein Datum mit
  Monatsnamen („3. Dezember 2026“) findet EXTRACT nicht, obwohl die Regeln passen – vermutlich liest es
  den Punkt als Satzende bzw. Abkürzung. Die Beispiele 151 und 152 zeigen das (erwartet 0).
- **Festgezogen:** Gezählte Ergebnisse erwarten den Wert aus dem Prüflauf vom 13.12.2026
  (`generator/gemessen.py`, `GEMESSEN_NACHTRAG`); was das Training lernt, behält eine Untergrenze.
- **Fremdschlüssel auf KATEGORIE (Phase 28):** `TRAIN` schreibt nur Nummern. `81` legt danach
  `KLASSE_REGEL.KATEGORIE_ID → KATEGORIE` an. In `KLASSE_SVM` haben die Kategoriezeilen (TYPE 0) keinen BLOB;
  das gelernte Modell steht in einer eigenen Zeile mit CAT_ID -1 und TYPE 1 (13 536 Bytes am 13.12.2026). Darum
  ist `KLASSE_SVM.CAT_ID → KATEGORIE` nur eine Angabe (`DISABLE NOVALIDATE`): Oracle prüft nichts, ein
  neues TRAIN scheitert nicht daran. Die Werkbank zeigt in beiden Fällen den Namen (`KATEGORIE.NAME`).
- **Policies in CTX_USER_INDEXES:** Die Sicht führt auch Extraktions-Policies (Status NO_INDEX, Tabelle
  `DR$POLICY_TAB`): 17 Indizes und 4 Policies ergeben 21 Zeilen.

Die Prüfung läuft über die Beispiele: `CTX_DEMO_PRUEFUNG` führt auch 115–152 aus. Sie prüfen den
Aufbau (Rechte, Tabellen, Policies, Regeln) und die Richtung: Jede Kategorie hat Regeln, je
Verfahren landen mindestens 18 der 24 Prüfmeldungen richtig, jede Meldung hat eine Gruppe, die
eigenen Regeln finden, was der Generator nachgerechnet hat (`generator/erzeuge_nachtrag.py`).

## Prüflauf

```sql
SELECT * FROM TABLE(ctx_demo_pruefung.lauf);
```

Die letzte Zeile fasst zusammen: bestanden, fehlgeschlagen, übersprungen.

- **Indizes und Objekte:** Status der 14 Text-Indizes, Fehlerliste, Präferenzen, Section Groups,
  Stopplisten, Thesaurus, Index-Set, Dienste-Paket, geladene Dateien.
- **Hinweise:** wartende Zeilen, Nachzügler, ob ABOUT-Abfragen möglich sind (Wissensbasis).
- **Beispiele:** Jede Abfrage aus `CTX_BEISPIEL` läuft; die Zahl der Zeilen muss zu `erwartet_min` …
  `erwartet_max` passen. Die Werte stammen aus dem ersten Prüflauf (13.12.2026, `generator/gemessen.py`);
  nur die zustandsabhängigen Beispiele (wartende Zeilen, Nachzügler) haben einen Bereich. Der Generator
  prüft, dass jede gemessene Zahl in den aus den Daten gerechneten Bereich passt (unten ganze Wörter,
  oben auch Wortteile).
- **pflicht = 'N':** hängt von der Installation ab (z. B. Wissensbasis für ABOUT, Namen
  einzelner CTX-Sichten). Ein Fehler dort zählt als übersprungen.

## Erkenntnisse aus dem ersten Lauf (13.12.2026)

- `MINUS` zieht den Score ab; fällt er auf 0, verschwindet der Treffer (`Hafen MINUS Fähre`: 7 statt 8).
- Ein Bindestrich in der Abfrage ist `MINUS`: `Nord-Ostsee-Kanal` liefert 0 Treffer, `{Nord-Ostsee-Kanal}` die 3 richtigen.
- Die Abfrage nach einem bloßen Wortteil (`Wärter`) findet `Leuchtturmwärter` nicht, obwohl `POLICY_TOKENS` zerlegt.
- `NEAR` ist großzügiger als die strenge Lesart der Spanne (4 statt mindestens 2).
- Der Job für `SYNC EVERY` gehört `CTXSYS`; `USER_SCHEDULER_JOBS` zeigt ihn nicht, `CTX_USER_INDEXES.IDX_SYNC_JOBNAME` nennt ihn.
- `CTXSYS.CTX_VERSION` ist für CTX_DEMO nicht lesbar; die Version steht in `ALL_REGISTRY_BANNERS`.
- Die Wissensbasis ist installiert: `ABOUT(storm)` findet 2 englische Sagen.

## Synchronisierung in 21c

`MAINTENANCE AUTO` ist erst ab 23ai Standard. Hier zeigt jeder Index eine Art:

- `ON COMMIT`: die meisten Indizes, die beiden Suchindizes
- `EVERY`: `SAGE_IX` alle 5 Minuten (Scheduler-Job)
- von Hand: `DATEI_IX`, `WARNREGEL_IX`, `FUNKSPRUCH_IX`

Die sechs Funksprüche mit `id > 100` kommen in `40_indizes` erst nach dem Index dazu und warten
auf `SYNC` – gewollt, als Futter für das Cockpit. `70_pflege` synchronisiert sie; der Block am
Ende von `70_pflege` stellt den Wartezustand wieder her.

## Generator

`generator/` enthält die Python-Quellen, aus denen `20_praeferenzen`, `30_daten`, `31_dateien`,
`35_thesaurus`, `50_beispiele`, die Dateien in `dateien/` und der Nachtrag (`80_meldungen`,
`83_entitaeten`, `85_beispiele_nachtrag`; Daten in `nachtrag.py`) entstehen:

```
python3 generator/erzeuge.py .          # SQL-Skripte
python3 generator/erzeuge_nachtrag.py . # Nachtrag: 80, 83, 85
python3 generator/mache_dateien.py .    # Dateien (reportlab, Pillow, node + docx)
```
