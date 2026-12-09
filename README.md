<p align="center">
  <img src="docs/bilder/symbol_kueste.png" width="132" alt="Symbol von Oracle_Developer">
</p>

<h1 align="center">Oracle_Developer</h1>

<p align="center">
  <b>SQL · Spatial · PowerShell</b><br>
  Eine Sitzung, drei Sprachen, eine Ergebnisfläche.
</p>

<p align="center">
  <a href="#rundgang">Rundgang</a> ·
  <a href="#tasten">Tasten</a> ·
  <a href="#bauen-und-starten">Bauen und starten</a> ·
  <a href="#prüfen">Prüfen</a> ·
  <a href="#aufbau">Aufbau</a> ·
  <a href="#grenzen">Grenzen</a>
</p>

<p align="center">
  <img src="docs/bilder/worksheet.png" width="920" alt="Worksheet mit Schemabaum und Ergebnis">
</p>

**Oracle_Developer** ist ein eigener SQL Developer für Oracle-Datenbanken. Er verbindet in einem Fenster, was sonst
drei Programme sind: das Worksheet des **Oracle SQL Developer**, Karte und Werkzeuge des **Oracle Spatial Studio**
und Skripte samt Konsole der **PowerShell ISE**. Alle drei arbeiten auf derselben Datenbank-Verbindung und legen
ihre Ergebnisse in dieselbe Fläche.

Geschrieben in Java 21 mit Swing, auf den eigenen Bibliotheken [**FStyle**](https://github.com/Daniel40810/FStyle)
(Oberfläche) und [**Steuerhaus**](https://github.com/Daniel40810/Steuerhaus) (Befehle, Tasten, Menü, Themen).

| Bereich | Was es kann |
|---|---|
| **SQL** | Worksheet mit Hervorhebung, Skriptlauf, Ergebnis seitenweise, Historie, Schemabaum, Objektansichten, PL/SQL mit Fehlerliste |
| **Spatial** | Geometrien im Ergebnis erkannt, Karte mit Ebenen, Auswahl zwischen Tabelle und Karte gekoppelt, zehn Werkzeuge, die SQL erzeugen |
| **PowerShell** | Skripte und Konsole in einer bleibenden Sitzung; `sql '…'` fragt die offene Verbindung ab, `Out-OraGrid` füllt die Ergebnisfläche |
| **Dazu** | 225 Schnipsel mit Standardanweisungen, Plan-Graph, DBA-Cockpit, Befehlspalette, zwei Themen, Paketierung als `.exe` |

> Die Bilder zeigen Beispieldaten aus der Test-Datenbank des Projekts.

---

## Rundgang

### Worksheet und Ergebnis

Das Worksheet führt die Anweisung an der Schreibmarke aus (Strg+Enter) oder alles als Skript (F5). Abfragen kommen
seitenweise ins Ergebnis, zweihundert Zeilen auf einmal; „Alle laden" holt den Rest, „CSV" schreibt ihn in eine
Datei. Die Ausgabe zeigt Rückmeldungen, `DBMS_OUTPUT` und Fehler mit Fundstelle; ein Fehler wird im Editor markiert.

- Jedes Worksheet hat seine Verbindung; eine offene Transaktion steht in seiner Kopfzeile, Commit und Rollback
  liegen auf F11 und F12.
- Die Historie (F8) merkt sich jede Anweisung mit Dauer und Zeilenzahl.
- Verbindungen lassen sich aus einer `tnsnames.ora` übernehmen. Passwörter stehen nie in den Profilen
  ([Wo was liegt](#wo-was-liegt)).
- Offene Worksheets und Skripte sind beim nächsten Start wieder da.

### Schemabaum und Objektansichten

<p align="center">
  <img src="docs/bilder/objekt_spalten.png" width="920" alt="Objektansicht einer Tabelle">
</p>

Der Baum links lädt Tabellen, Views, Packages und die übrigen Objektarten erst beim Aufklappen. Tabellen mit
Geometriespalte tragen das Kennzeichen „Geo", ungültige Objekte stehen rot. Ein Doppelklick öffnet die Ansicht des
Objekts mit den Abschnitten **Spalten, Daten, Constraints, Indizes** und **DDL**.

Packages, Prozeduren, Funktionen und Trigger öffnen sich als Quelltext. Strg+Enter kompiliert; Fehler erscheinen
als Liste und als Markierung in der Zeile. Bei offener Transaktion kompiliert das Programm nicht, weil die
Anweisung sie festschreiben würde.

### Karte

<p align="center">
  <img src="docs/bilder/karte.png" width="920" alt="Karte mit zwei Ebenen neben Worksheet und Ergebnis">
</p>

Enthält ein Ergebnis eine Spalte vom Typ `SDO_GEOMETRY`, legt F7 es als Ebene auf die Karte. Jede Abfrage wird eine
eigene Ebene mit eigener Farbe.

- Eine Zeile im Ergebnis wählt ihre Geometrie auf der Karte und umgekehrt.
- Verschieben, Zoomen, „Alles zeigen", „Zur Auswahl", Messen von Strecken (Strg+M).
- Punkte, Linien, Flächen mit Löchern, Rechtecke, Kreise und Bögen werden gelesen, ohne Oracle-Bibliotheken auf
  dem Klassenpfad.
- Im Baum bringt „Auf Karte zeigen" eine Tabelle direkt auf die Karte.

### Spatial-Werkzeuge

<p align="center">
  <img src="docs/bilder/spatial.png" width="920" alt="Werkzeug Im Umkreis mit erzeugtem SQL">
</p>

Zehn Werkzeuge bauen das SQL für wiederkehrende Aufgaben und zeigen es vor dem Ausführen an. Quelle ist eine Ebene
der Karte oder eine Tabelle; Bezug ist die gewählte Geometrie, die Kartenmitte oder der sichtbare Ausschnitt.

| Werkzeug | Ergebnis |
|---|---|
| Ausdehnung | Umschließendes Rechteck aller Geometrien, dazu Zeilen- und Geometriezahl |
| Geometrien prüfen | Ungültige Geometrien mit dem Befund der Datenbank |
| Länge und Fläche | Länge und Fläche je Zeile |
| Umrechnen | Geometrien in einem anderen Koordinatensystem |
| Puffer | Fläche im festen Abstand um jede Geometrie |
| Im Umkreis | Zeilen im Abstand um die Bezugsgeometrie |
| Nächste Nachbarn | Die nächstgelegenen Zeilen mit Abstand |
| Im Kartenausschnitt | Zeilen, die den sichtbaren Ausschnitt berühren |
| Metadaten eintragen | Skript für `USER_SDO_GEOM_METADATA` |
| Spatial-Index anlegen | Skript für den räumlichen Index |

Die beiden letzten verändern die Datenbank. Sie gehen deshalb immer als Skript ins Worksheet und laufen erst,
wenn du sie dort ausführst.

### PowerShell und die Brücke zur Datenbank

<p align="center">
  <img src="docs/bilder/powershell.png" width="920" alt="PowerShell-Skript, Konsole und Ergebnis aus Out-OraGrid">
</p>

Skripte und Konsole teilen sich eine PowerShell-Sitzung, die über Läufe hinweg bestehen bleibt: Variablen und
Funktionen aus einem Skript sind in der Konsole da und umgekehrt. F5 führt die Auswahl oder das ganze Skript aus,
Strg+Enter die Zeile, Umschalt+F5 bricht ab, ohne die Sitzung zu verlieren. Ausgaben, Warnungen und Fehler stehen
in der Reihenfolge, in der das Skript sie schreibt.

In jeder Sitzung gibt es vier Befehle, die PowerShell mit der offenen Datenbank-Verbindung verbinden:

| Befehl | Wirkung |
|---|---|
| `sql '…'` (lang: `Invoke-OraSql`) | Führt eine Anweisung in der Sitzung und Transaktion der Worksheets aus. Jede Zeile kommt als Objekt mit einer Eigenschaft je Spalte, Zahlen und Zeitpunkte mit ihrem Typ. |
| `… \| Out-OraGrid 'Titel'` | Legt beliebige PowerShell-Objekte in die Ergebnisfläche. |
| `Get-OraGrid` | Holt das sichtbare Ergebnis als Objekte. Der Knopf „PowerShell" unter jedem Ergebnis legt es als `$ergebnis` in die Sitzung (Strg+Umschalt+E). |
| `Get-OraConnection` | Verbindung, Benutzer, Schema, Version, offene Transaktion. |

```powershell
# Werte über Bindevariablen übergeben statt sie in den Text zu kleben
sql 'SELECT object_name, status FROM user_objects WHERE object_name LIKE :muster AND created > :seit' `
    -Bind @{ muster = 'A%'; seit = (Get-Date).AddYears(-1) } |
    Where-Object STATUS -ne 'VALID' |
    Export-Csv "$HOME\ungueltig.csv" -Delimiter ';' -Encoding UTF8 -NoTypeInformation
```

Ein SQL-Fehler verhält sich wie bei einem Cmdlet: Er steht rot in der Konsole, `try`/`catch` fängt ihn, das Skript
läuft sonst weiter.

### Schnipsel

<p align="center">
  <img src="docs/bilder/schnipsel.png" width="920" alt="Schnipsel-Auswahl an der Schreibmarke und Ansicht mit Gruppen">
</p>

**Strg+J** öffnet an der Schreibmarke die Auswahl für die Sprache des Editors, wie in der PowerShell ISE: tippen
sucht, Enter fügt ein, daneben steht der Text. Mehrzeilige Gerüste übernehmen die Einrückung der Zeile.

Die Ansicht links (Strg+Umschalt+J) zeigt alle 225 Schnipsel nach Gruppen, wie die Snippets im SQL Developer:

- **SQL:** Abfragen · Daten ändern · Tabellen und Objekte · PL/SQL · Zeichenfunktionen · Zahlenfunktionen ·
  Datum und Zeit · Umwandlung und NULL · Aggregat und Analyse · Pseudospalten und Hinweise · Spatial · Dictionary
- **PowerShell:** Sprache (if, switch, for, foreach, while, do, function, Cmdlet, try …) · Daten und Text ·
  Datenbank · Oracle am Rechner · Dateien und System

„Auswahl als Schnipsel speichern" im Menü Bearbeiten legt eigene an. Sie liegen als `.sql`- und `.ps1`-Dateien
im Datenordner; eine Kommentarzeile ganz oben ist ihre Beschreibung.

### Plan-Graph und DBA-Cockpit

<p align="center">
  <img src="docs/bilder/plan_cockpit.png" width="920" alt="DBA-Cockpit in der Mitte, Plan-Graph rechts">
</p>

**F10** erklärt die Anweisung an der Schreibmarke. Der Text-Plan steht in der Ausgabe, rechts erscheint derselbe
Plan als Graph: Schritte eingerückt wie im Text-Plan, die Dicke der Verbindungen nach geschätzter Zeilenzahl, der
farbige Rand nach Anteil an den Kosten. Große Tabellendurchläufe, kartesische Produkte und Schritte mit Platzbedarf
im TEMP tragen ein Warnzeichen; ein Klick zeigt Bedingungen und Hinweis.

Das **Cockpit** (Alt+9) liest Sitzungen, Sperren, Speicher, größte Objekte, ungültige Objekte und teure Anweisungen.
Fehlen dem Benutzer die Rechte auf die DBA-Sichten, zeigt es die eigene Sicht statt eines Fehlers. Es führt nichts
Veränderndes aus: „Sitzung beenden" und „neu übersetzen" legen ein Skript ins Worksheet.

### Themen und Bedienung

<p align="center">
  <img src="docs/bilder/thema_nautik.png" width="920" alt="Thema Nautik">
</p>

Zwei Themen, **Labor** und **Nautik**, wechseln mit Strg+T. Jede Ansicht ist ein Reiter, der sich in eine der vier
Zonen links, Mitte, unten und rechts ziehen lässt; die Anordnung wird gemerkt. Die Befehlspalette (Strg+K) findet
jeden Befehl über seinen Namen.

---

## Tasten

| Taste | Befehl | | Taste | Befehl |
|---|---|---|---|---|
| Strg+Enter, F9 | Anweisung ausführen, Quelltext kompilieren | | F7 | Ergebnis auf Karte |
| F5 | Skript ausführen | | Strg+M | Messen |
| Umschalt+F5 | Abbrechen | | Strg+J | Schnipsel an der Schreibmarke |
| F10 | Ausführungsplan mit Graph | | Strg+Umschalt+J | Schnipsel-Ansicht |
| F11 / F12 | Commit / Rollback | | Strg+Umschalt+E | Ergebnis nach PowerShell |
| F8 | Historie | | Strg+Umschalt+P | Neues PowerShell-Skript |
| Strg+N / O / S | Neu, Öffnen, Speichern | | Strg+Umschalt+N | Neue Verbindung |
| Strg+K | Befehlspalette | | Strg+T | Thema wechseln |

Ansichten: Alt+0 Start · Alt+1 Verbindungen · Alt+2 Protokoll · Alt+3 Ergebnis · Alt+4 Ausgabe · Alt+5 Karte ·
Alt+6 Spatial · Alt+7 PowerShell-Konsole · Alt+8 Plan-Graph · Alt+9 Cockpit

---

## Bauen und starten

**Voraussetzungen**

- JDK 21 und NetBeans (das Projekt baut mit Ant)
- Windows mit PowerShell 7 oder Windows PowerShell 5.1; geprüft mit PowerShell 7.6
- eine erreichbare Oracle-Datenbank; geprüft mit 21c

**Bibliotheken** – der Ordner `lib` ist nicht im Repository und braucht diese Dateien:

| Datei | Herkunft |
|---|---|
| `FStyle.jar` | eigene Komponentenbibliothek, Projekt [FStyle](https://github.com/Daniel40810/FStyle) |
| `Steuerhaus.jar` | Projekt [Steuerhaus](https://github.com/Daniel40810/Steuerhaus), nach dem Bauen `dist/Steuerhaus.jar` |
| `ojdbc11.jar` | JDBC-Treiber von Oracle |
| `sdoapi.jar`, `sdogr.jar`, `sdoutl.jar` | Oracle Spatial; im Projekt eingetragen, vom Code bisher nicht benutzt |

**Starten:** in NetBeans „Clean and Build", dann Run. Einstiegspunkt ist `com.dan.oradev.app.OracleDeveloper`.

**Als .exe:** im Fenster „Files" Rechtsklick auf `build.xml` → Run Target → Other Targets → **`exe`**. Es entsteht der
Ordner `exe\OracleDeveloper` mit `OracleDeveloper.exe` und eigener Java-Laufzeit, rund 180 MB. Der Zielrechner
braucht kein Java; der Ordner gehört als Ganzes zusammen. Ein Installationsprogramm entsteht nicht.

**Symbol:** Drei Entwürfe liegen in `packaging`. Welcher gilt, steht in `AppIcon.DEFAULT`; danach `AppIconExport`
laufen lassen und `exe` neu bauen.

<table align="center">
  <tr>
    <td align="center"><img src="docs/bilder/symbol_kueste.png" width="96" alt="Küste"><br><sub>Küste</sub></td>
    <td align="center"><img src="docs/bilder/symbol_dreiklang.png" width="96" alt="Dreiklang"><br><sub>Dreiklang</sub></td>
    <td align="center"><img src="docs/bilder/symbol_schlicht.png" width="96" alt="Schlicht"><br><sub>Schlicht</sub></td>
  </tr>
</table>

### Wo was liegt

Alles liegt lokal unter `%APPDATA%\OracleDeveloper`, damit das Programm auch ohne laufende Datenbank startet:

| Datei oder Ordner | Inhalt |
|---|---|
| `connections.properties` | Verbindungsprofile, ohne Passwörter |
| `vault.properties` | Passwörter, nur bei „Passwort merken", verschlüsselt über Windows DPAPI für den angemeldeten Benutzer |
| `settings.properties` | Fenster, Zonen, Thema, offene Ansichten |
| `history.log` | Historie der Anweisungen |
| `sheets`, `scripts` | ungespeicherte Worksheets und Skripte der letzten Sitzung |
| `snippets` | eigene Schnipsel |

Die System-Property `oradev.home` lenkt den Ordner um, `oradev.powershell` legt ein bestimmtes PowerShell fest.

---

## Prüfen

Jede Klasse läuft in NetBeans mit Umschalt+F6 und endet mit „n bestanden, 0 fehlgeschlagen".

**Ohne Datenbank und ohne PowerShell** – Stellvertreter antworten an ihrer Stelle:

| Klasse | Prüft | Prüfungen |
|---|---|---|
| `Phase1SmokeTest` | Fenster, Dock, Verbindungen | 75 |
| `Phase2SmokeTest` | Worksheet, Ausführen, Ergebnis, Historie | 88 |
| `Phase3SmokeTest` | Schemabaum, Objektansichten, Kompilieren | 73 |
| `Phase4SmokeTest` | Geometrien, Karte, gekoppelte Auswahl | 82 |
| `Phase5SmokeTest` | Spatial-Werkzeuge | 79 |
| `Phase6SmokeTest` | PowerShell-Sitzung, Skripte, Konsole | 85 |
| `Phase7SmokeTest` | Brücke, Plan-Graph, Cockpit | 76 |
| `SnippetSmokeTest` | Schnipsel und Programmsymbol | 36 |

**Gegen die echte Umgebung** – das Passwort wird abgefragt, Profile mit SYSDBA-Rolle werden abgelehnt:

| Klasse | Prüft | Ändert |
|---|---|---|
| `Phase2DbCheck` | Ausführen, Ergebnis, Plan | legt die Tabelle `ORADEV_CHECK_TMP` an und löscht sie wieder |
| `Phase3DbCheck` | Katalog, Objektansichten, Kompilieren | legt `ORADEV_CHECK_T3` und die Prozedur `ORADEV_CHECK_P3` an und löscht beide wieder |
| `Phase4DbCheck` | Lesen von `SDO_GEOMETRY` | legt `ORADEV_CHECK_G4` an und löscht sie wieder |
| `Phase5DbCheck` | das SQL der Spatial-Werkzeuge | legt `ORADEV_CHECK_S5` mit Metadaten und Index an und räumt sie wieder ab |
| `Phase6PsCheck` | die Sitzung gegen das echte PowerShell | nichts |
| `Phase7Check` | Brücke, Plan-Graph und Cockpit gegen PowerShell und Datenbank | nichts |

---

## Aufbau

Alles liegt unter `com.dan.oradev`; Bezeichner sind englisch, Kommentare und Oberfläche deutsch.

| Paket | Inhalt |
|---|---|
| `app` | Hauptfenster, Befehle, Statuszeile, Startseite, Programmsymbol |
| `conn` | Profile, Verbindungsverwaltung, Passwort-Tresor, Schemabaum |
| `dock` | Zonen mit verschiebbaren Reitern |
| `sql` | Ausführung auf einem Faden je Sitzung, Skriptzerlegung, Ergebnis, Fehler, Bindevariablen |
| `editor`, `grid`, `sheet` | Editor mit Hervorhebung, Ergebnis-Grid, Worksheets, Ausgabe, Historie |
| `meta` | Katalogabfragen und Objektansichten |
| `geo`, `map`, `spatial` | Lesen von `SDO_GEOMETRY`, Karte mit Ebenen, Werkzeuge |
| `ps` | PowerShell-Prozess, Sitzung, Konsole, Skripte, Brücke |
| `snip` | Schnipsel: Bibliothek, Ansicht, Auswahl an der Schreibmarke |
| `plan`, `dba` | Plan-Graph, Cockpit |
| `store` | Ablageorte und Einstellungen |

**PowerShell-Sitzung:** ein dauerhafter Prozess mit einem kleinen Startskript. Aufträge und Antworten gehen
zeilenweise und Base64-kodiert über die Standardkanäle; die Zeichenkodierung der Konsole spielt deshalb keine Rolle.
Ein Abbruch stoppt den laufenden Auftrag in der Sitzung; reagiert sie nach drei Sekunden nicht, wird der Prozess
beendet und neu gestartet.

**Grundsatz:** Das Programm führt nichts Veränderndes aus, das du nicht selbst ausgelöst hast. Werkzeuge, Cockpit
und Schnipsel, die etwas ändern, erzeugen Text; PowerShell-Rezepte dieser Art tragen `-WhatIf`.

---

## Grenzen

- **Karte:** kein Kachelhintergrund, nur eine grobe Küstenlinie zur Orientierung. Geometrien verschiedener
  Koordinatensysteme werden nicht am Bildschirm umgerechnet; dafür gibt es das Werkzeug „Umrechnen". Gemessen wird
  auf der Kugel.
- **PowerShell:** keine Rückfragen (`Read-Host` meldet einen Fehler). Es läuft der Text des Editors, nicht die
  Datei: `$PSScriptRoot` ist leer, das Profil wird nicht geladen. Programme, die auf Eingaben warten, hängen bis zum
  Abbruch; `$null |` davor hilft. Windows PowerShell 5.1 ist vorgesehen, aber nicht geprüft.
- **Plan:** Für Abfragen auf Dictionary-Sichten verlangt Oracle Rechte auf die Tabellen dahinter (ORA-01039);
  ein Hinweis in der Ausgabe erklärt es.
- **Cockpit:** nur lesend; ohne DBA-Rechte bleiben Sperren und teure Anweisungen leer.
- **Oberfläche:** Bei schmalem Fenster rollt die Reiterleiste links, statt umzubrechen.
- **`Steuerhaus.jar`** in `lib` ist eine Kopie und muss nach Änderungen an Steuerhaus von Hand erneuert werden.
