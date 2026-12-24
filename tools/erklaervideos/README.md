# Erklärvideos zu Oracle_Developer

Baut die Videos in `docs/videos/`. Nichts davon gehört zum Programm; `build.xml` und Oracle_Developer kennen den Ordner nicht.

| Schritt | Datei | Ergebnis |
|---|---|---|
| 0 Mitschneiden | `mitschnitt.cmd` (Windows, Doppelklick), für E04 bis E07 `mitschnitt_staffel2.cmd` | `daten/mitschnitt.jsonl`, `daten/mitschnitt_staffel2.jsonl`, `daten/kacheln/` |
| 1 Sprechen | `stimme.py e02` liest `e02_text.json` | `e02/ton/*.wav` (liegen bei) |
| 2 Filmen | `drehen.sh E02` startet `java/com/dan/oradev/film/FilmE02.java` | `e02/platten/*.jpg`, `e02/aufnahme.json` |
| 3 Drehbuch | `e02.py` | wann welches Bild, Zeiger, Zoom, Untertitel; dazu der Text der Beschreibung |
| 4 Schneiden | `bauen.py e02 e02_oracledev_ansichten` | beide MP4, mit und ohne Stimme |
| 5 Beschreiben | `beschreibung.py e02 NAME ../../docs/videos` | `NAME.txt`, Eintrag in `videos.json` |

| Folge | Name | Dauer |
|---|---|---|
| E01 Rundgang | `e01_oracledev_rundgang` | 1:03 |
| E02 Eine Abfrage, drei Ansichten | `e02_oracledev_ansichten` | 1:14 |
| E03 Tabellen verstehen | `e03_oracledev_tabellen` | 1:15 |
| E04 Das Worksheet | `e04_oracledev_worksheet` | 1:21 |
| E05 Diagramme | `e05_oracledev_diagramme` | 1:12 |
| E06 Karte und Spatial | `e06_oracledev_spatial` | 1:12 |
| E07 PowerShell | `e07_oracledev_powershell` | 1:11 |

`stand.py e02 12.5` malt ein einzelnes Bild. Einen Abschnitt neu: `bauen.py e02 NAME 4`. Was die Drehbücher teilen, steht in `helfer.py`.

**Der Mitschnitt** ersetzt beim Filmen die Datenbank. `Mitschnitt.java` startet Oracle_Developer unverändert und hängt sich zwischen
Programm und JDBC-Treiber (`Aufnahme.java`): Jede Frage und jede Antwort steht danach als eine Zeile JSON in `daten/mitschnitt.jsonl`.
- **Verbindung:** Er nimmt das vorhandene Profil für CTX_DEMO. Ein gemerktes Passwort liest er wie das Programm selbst; er zeichnet es
  nicht auf und speichert keines.
- **Nur lesen:** Was nicht `SELECT`, `WITH` oder das Abholen von `DBMS_OUTPUT` ist, weist er ab, bevor es die Datenbank erreicht.
- **Eigene Einstellungen:** Das Programm läuft mit einem leeren Datenordner unter `%TEMP%`; Layout, Historie und offene Worksheets
  bleiben, wie sie sind. Der Ordner verschwindet beim Beenden.
- **Dauer:** Der erste Lauf brauchte 22 Minuten, weil er auch 126 Hilfstabellen von Data Mining und Oracle Text (`DM$…`, `DR$…`)
  öffnete. Die lässt er jetzt aus.
- **Karte:** Zum Schluss holt er die Kacheln aus `daten/kacheln.txt`, also die im Film gezeigten Ausschnitte, mit dem Kachelabruf des
  Programms.

**Der zweite Mitschnitt** (`mitschnitt_staffel2.cmd`) ergänzt, was E04 bis E07 dazu fragen, in einer eigenen Datei; der erste bleibt unberührt:
- **Worksheet:** ein Skript mit drei Abfragen, eine Abfrage mit Tippfehler samt Fehlerstelle, dieselbe berichtigt, ein einzelner Turm.
- **Karte:** „Im Umkreis“, „Puffer“ und „Nächste Nachbarn“ rund um Kiel; das SQL baut `SpatialSql` des Programms.
- **PowerShell:** vier Abfragen mit und ohne Bindevariablen und ein SQL-Fehler, über dieselbe Brücke wie `Invoke-OraSql`, aber ohne PowerShell zu starten.
- **Kacheln:** die 190 aus `daten/kacheln_staffel2.txt`, die der erste Lauf noch nicht geholt hat.
- Zwei Fehlermeldungen (ORA-00904) gehören dazu.

Beim Filmen antwortet `Abspieler.java` aus diesen Dateien. Fehlt dort eine Antwort, meldet der Dreh „NICHT IM MITSCHNITT“.

**Die Regie** (`Regie.java`) startet das Programm mit leeren Einstellungen und bedient es mit Maus und Tastatur. Ein Dreh dauert
ein bis zwei Minuten und schreibt nebenbei `kacheln.txt`: die Liste der Kacheln, die dabei zu sehen waren.
In E03 beginnt das Programm mit einem höheren mittleren Bereich, und die Wellen des Bojenfelds laufen im Takt des Films; in E05 ist der
rechte Bereich von Anfang an breiter. Zwei Dinge sind nachgestellt, und die Beschreibungen sagen es:
- **E04:** `UPDATE`, der Wert danach und das Rollback. Der Mitschnitt liest nur, die Antworten setzt `FilmE04` mit `Abspieler.setze`.
- **E07:** der Pfad `C:\Users\Daniel` in der Eingabezeile. Gedreht wird unter Linux mit echter PowerShell 7
  (`FILM_JAVA=-Doradev.powershell=/pfad/zu/pwsh bash drehen.sh E07`); die Abfragen beantwortet auch hier der Mitschnitt.
Mit `FILM_JAVA=-Dfilm.probe=true` wartet der Dreh nicht auf fehlende Kacheln, sondern schreibt nur ihre Liste.

**Umgebung:** `einrichten.sh` holt alles Nötige unter Ubuntu: JDK 21, Xvfb (`-screen 0 3072x1728x24`, Oberfläche mit
`uiScale=2`), ffmpeg, fluidsynth, die Schriften Inter und Selawik, die Python-Bibliotheken und im Ordner `FILM_MODELLE` die Stimme
und die Spracherkennung. Das Programm malt mit Segoe UI; unter Ubuntu vertritt sie die maßgleiche Selawik unter diesem Namen, ergänzt um Zeichen wie ≥ und →, die ihr fehlen.
Name der App, Musik und Klasse stehen in `reihe.json`.

**Rechte**
- **Musik:** Giuseppe Verdi, La Traviata, „Amami, Alfredo“ (1853), gemeinfrei. Noten: Mutopia Project (Mutopia-2008/04/21-1401, Satz
  Alberto Corella), CC0 1.0, in `traviata_amami.midi`; Klang MuseScore_General (MIT)
- **Karte im Bild:** © OpenStreetMap contributors, ODbL. Die Namensnennung bleibt im Bild und steht in jeder Beschreibung mit Karte
- **Daten im Bild:** Beispielschema CTX_DEMO
- **Stimme:** Thorsten (CC0)
