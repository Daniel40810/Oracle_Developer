# Erklärvideos zu Oracle_Developer

Baut die Videos in `docs/videos/`. Nichts davon gehört zum Programm; `build.xml` und Oracle_Developer kennen den Ordner nicht.

| Schritt | Datei | Ergebnis |
|---|---|---|
| 0 Mitschneiden | `mitschnitt.cmd` (Windows, Doppelklick) | `daten/mitschnitt.jsonl`, `daten/kacheln/` |

**Der Mitschnitt** ersetzt beim Filmen die Datenbank. `Mitschnitt.java` startet Oracle_Developer unverändert und hängt sich zwischen
Programm und JDBC-Treiber (`Aufnahme.java`): Jede Frage und jede Antwort steht danach als eine Zeile JSON in `daten/mitschnitt.jsonl`.
- **Verbindung:** Er nimmt das vorhandene Profil für CTX_DEMO. Ein gemerktes Passwort liest er wie das Programm selbst; er zeichnet es
  nicht auf und speichert keines.
- **Nur lesen:** Was nicht `SELECT`, `WITH` oder das Abholen von `DBMS_OUTPUT` ist, weist er ab, bevor es die Datenbank erreicht.
- **Eigene Einstellungen:** Das Programm läuft mit einem leeren Datenordner unter `%TEMP%`; Layout, Historie und offene Worksheets
  bleiben, wie sie sind. Der Ordner verschwindet beim Beenden.
- **Karte:** Zum Schluss holt er die Kacheln aus `daten/kacheln.txt`, also die im Film gezeigten Ausschnitte, mit dem Kachelabruf des
  Programms. © OpenStreetMap contributors (ODbL).

Beim Filmen antwortet `Abspieler.java` aus dieser Datei. Fehlt dort eine Antwort, meldet der Dreh „NICHT IM MITSCHNITT“.
