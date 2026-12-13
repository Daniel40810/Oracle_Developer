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

## Prüflauf

```sql
SELECT * FROM TABLE(ctx_demo_pruefung.lauf);
```

Die letzte Zeile fasst zusammen: bestanden, fehlgeschlagen, übersprungen.

- **Indizes und Objekte:** Status der 14 Text-Indizes, Fehlerliste, Präferenzen, Section Groups,
  Stopplisten, Thesaurus, Index-Set, Dienste-Paket, geladene Dateien.
- **Hinweise:** wartende Zeilen, Nachzügler, ob ABOUT-Abfragen möglich sind (Wissensbasis).
- **Beispiele:** Jede Abfrage aus `CTX_BEISPIEL` läuft; die Zahl der Zeilen muss im Bereich
  `erwartet_min` … `erwartet_max` liegen. Der Bereich ist aus den Daten gerechnet: unten die
  sicheren Treffer (ganze Wörter), oben auch Treffer über Wortteile zusammengesetzter Wörter.
  Nach dem ersten Lauf lassen sich die Bereiche auf die echten Zahlen festziehen.
- **pflicht = 'N':** hängt von der Installation ab (z. B. Wissensbasis für ABOUT, Namen
  einzelner CTX-Sichten). Ein Fehler dort zählt als übersprungen.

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
`35_thesaurus`, `50_beispiele` und die Dateien in `dateien/` entstehen:

```
python3 generator/erzeuge.py .          # SQL-Skripte
python3 generator/mache_dateien.py .    # Dateien (reportlab, Pillow, node + docx)
```
