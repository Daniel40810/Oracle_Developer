# Erklärvideos zu Oracle_Developer

Baut die Videos in `docs/videos/`. Nichts davon gehört zum Programm; `build.xml` und Oracle_Developer kennen den Ordner nicht.

| Schritt | Datei | Ergebnis |
|---|---|---|
| 0 Mitschneiden | `mitschnitt.cmd` (Windows, Doppelklick), für E04 bis E07 `mitschnitt_staffel2.cmd`, für E08 bis E10 `mitschnitt_staffel3.cmd` | `daten/mitschnitt*.jsonl`, `daten/kacheln/` |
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
| E08 Berichte und Claude-Info | `e08_oracledev_berichte` | 1:06 |
| E09 Plan-Graph und Cockpit | `e09_oracledev_plan_cockpit` | 1:19 |
| E10 Raster und Vektor | `e10_oracledev_raster_vektor` | 1:03 |
| E11 Benutzer verwalten | `e11_oracledev_benutzer` | 1:29 |
| E12 Tablespaces | `e12_oracledev_tablespaces` | 1:24 |
| E13 Claude hilft mit | `e13_oracledev_claude` | 1:14 |

`stand.py e02 12.5` malt ein einzelnes Bild. Einen Abschnitt neu: `bauen.py e02 NAME 4`, nur den Ton: `bauen.py e02 NAME ton`.
Nur der Hinweis auf die nächste Folge ändert sich: `schluss.py e02 NAME ../../docs/videos` tauscht den Abspann und lässt das übrige Bild, wie es ist. Was die Drehbücher teilen, steht in `helfer.py`.
Verschluckt die Stimme einen Namen, hilft Lautschrift im gesprochenen Text: „Claude“ steht dort als `[[klˈɔːd]]`, sonst klang es vor dem
nächsten Wort wie „Klo“. `stimme.py` prüft jeden Satz auch mit Störgeräusch, weil im Video Musik darunter liegt; `hoeren.py` prüft das fertige Video.

**Der Mitschnitt** ersetzt beim Filmen die Datenbank. `Mitschnitt.java` startet Oracle_Developer unverändert und hängt sich zwischen
Programm und JDBC-Treiber (`Aufnahme.java`): Jede Frage und jede Antwort steht danach als eine Zeile JSON in `daten/mitschnitt.jsonl`.
- **Verbindung:** Er nimmt das vorhandene Profil für CTX_DEMO. Ein gemerktes Passwort liest er wie das Programm selbst; er zeichnet es
  nicht auf und speichert keines.
- **Nur lesen:** Was nicht `SELECT`, `WITH` oder das Abholen von `DBMS_OUTPUT` ist, weist er ab, bevor es die Datenbank erreicht.
  Einzige Ausnahme sind die Ausführungspläne des dritten Laufs.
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

**Der dritte Mitschnitt** (`mitschnitt_staffel3.cmd`) ergänzt, was E08 bis E10 dazu fragen; die früheren bleiben unberührt:
- **Ausführungspläne:** fünf Abfragen, je mit Ergebnis und Plan (F10). Hier schreibt Oracle etwas: `EXPLAIN PLAN` legt den Plan in die
  Plantabelle der Sitzung, und das Programm löscht ihn gleich wieder. Durch kommen genau diese beiden Anweisungen mit der Kennung
  `ORADEV_…`, und erklärt wird nur, was selbst liest.
- **Claude-Info:** einmal wie vorbelegt, einmal mit PL/SQL-Bodies und Beispielzeilen, dazu die Rechte für das GRANT-Skript. Die DDL liest
  das Programm mit `DBMS_METADATA` in einem Block, der nichts ändert; jeder andere Block bleibt gesperrt. Die Dateien landen im leeren
  Datenordner und verschwinden mit ihm.
- **Raster und Vektor:** die Tabellenlisten, die Tabelle `ORT` für den Export und die Nachfrage, ob es die neuen Tabellennamen schon gibt.
- **Cockpit:** Danach verbindet sich das Programm mit dem Profil für `ORADEV_MON` und nimmt fünf Stände auf, in `daten/mitschnitt_staffel3_mon.jsonl`.
  Fehlt das Profil oder das Passwort, endet der Lauf ohne Cockpit und sagt es.
- **Namen:** Rechnername und Windows-Benutzer stehen in beiden Dateien als `RECHNER` und `Daniel`; bei den teuren Anweisungen fremder
  Schemata bleiben die Zahlen, ihr Text nicht. Namen von Schemata, Tablespaces und Objekten aus dem Cockpit stehen darin.
- **Lücke im Lauf vom 24.12.2026:** Die DDL aller Tabellen auf einen Schlag und die Beispielzeilen fehlen in dieser Aufzeichnung. Der
  Schreibschutz brach an der langen Namensliste ab, und der Lauf wartete zweimal fünf Minuten vergeblich; das ist behoben. Beim Dreh von
  E08 setzt `Nachtrag.java` beides aus dem ersten Mitschnitt zusammen. Ein neuer Lauf enthielte es wieder selbst, der Nachtrag käme dann nicht zum Zug.
- **Kacheln:** die 286 aus `daten/kacheln_staffel3.txt`, rund um den Mount Everest.

Beim Filmen antwortet `Abspieler.java` aus diesen Dateien. Fehlt dort eine Antwort, meldet der Dreh „NICHT IM MITSCHNITT“.

**Die Regie** (`Regie.java`) startet das Programm mit leeren Einstellungen und bedient es mit Maus und Tastatur. Ein Dreh dauert
ein bis zwei Minuten und schreibt nebenbei `kacheln.txt`: die Liste der Kacheln, die dabei zu sehen waren.
In E03 beginnt das Programm mit einem höheren mittleren Bereich, und die Wellen des Bojenfelds laufen im Takt des Films; in E05 ist der
rechte Bereich von Anfang an breiter. Einiges ist nachgestellt oder gestellt; was davon den Inhalt betrifft, steht auch in den Beschreibungen:
- **E04:** `UPDATE`, der Wert danach und das Rollback. Der Mitschnitt liest nur, die Antworten setzt `FilmE04` mit `Abspieler.setze`.
- **E07:** der Pfad `C:\Users\Daniel` in der Eingabezeile. Gedreht wird unter Linux mit echter PowerShell 7
  (`FILM_JAVA=-Doradev.powershell=/pfad/zu/pwsh bash drehen.sh E07`); die Abfragen beantwortet auch hier der Mitschnitt.
- **E08:** die DDL im Anhang der Claude-Info, siehe oben. Die gezeigten Seiten malt `pdftoppm` aus den PDF, die das Programm beim Dreh schreibt.
- **E09:** Die fünf Stände des Cockpits folgen im Film schneller aufeinander als im Mitschnitt. Die Eisberge laufen im Takt des Films.
- **E10:** Das Satellitenbild ist `daten/Everest_Landsat.tif`, Landsat 7, 30.10.2000, U.S. Geological Survey, gemeinfrei, aus
  [geoutils-data](https://github.com/GlacioHack/geoutils-data). Export und Umrechnen brauchen GDAL (`apt install gdal-bin`).
- **E11:** die ganze Benutzerverwaltung. Einen Mitschnitt gibt es dafür mit Absicht nicht, er enthielte echte Benutzer und Passwörter.
  Stattdessen antwortet `Verwaltung.java`: sechs erfundene Benutzer, deren Fristen ab dem Tag des Drehs zählen; `CREATE USER`, `ALTER USER`
  und `DROP USER` ändern den Bestand. Das Passwort im Bild würfelt das Programm bei jedem Dreh neu. Der Ordner der Zugangsdaten liegt beim
  Dreh im Heimordner der Aufnahme, im Bild steht `C:\Projekte\Oracle_Developer\zugangsdaten`. Die Leuchtfeuer drehen sich im Takt des
  Films. Die übrigen Zahlen im Cockpit kommen aus dem dritten Mitschnitt; der kennt den Abschnitt „Benutzer“ noch nicht.
- **E12:** alle Tablespaces, ihre Dateien, die Benutzer und das Laufwerk. Auch hier antwortet ein Stellvertreter, `Speicher.java`;
  `CREATE TABLESPACE` und `ALTER DATABASE DATAFILE` ändern seinen Bestand, und was eine Datei zurückgibt, ist auf dem Laufwerk frei.
  Das erfundene Laufwerk schiebt `FilmE12` dem Programm unter, sonst stünde dort das der Aufnahme. Die Gläser füllen sich im Takt des Films.
- **E13:** das Gespräch mit Claude. Es ist nachgestellt und sieht mit Absicht nicht aus wie Claude Desktop; dass die acht Spalten von
  LEUCHTTURM keinen Kommentar haben, stimmt mit dem ersten Mitschnitt überein. Das Skript legt `FilmE13` mit dem echten Werkzeug des
  MCP-Servers (`WorksheetTool`) in den Eingang im Heimordner der Aufnahme, von dort holt es das Programm wie sonst auch. Auf die acht
  `COMMENT` und die Kontrollabfrage antwortet ein Stellvertreter. Die drei Zeilen unter „Letzte Aufrufe“ und die Windows-Pfade sind gestellt.
- **E09 neu drehen:** Der Abschnitt „Speicher“ fragt seit Phase 38 mehr ab, als der Mitschnitt enthält. `FilmE09` beantwortet ihn aus der
  alten Aufzeichnung und lässt die neuen Spalten leer. Im Video vom Dezember 2026 ist nur der Abspann neu, das Bild davor zeigt den Stand
  vor Phase 36.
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
