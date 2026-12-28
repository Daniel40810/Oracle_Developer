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
  <a href="#oracle-text">Oracle Text</a> ·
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
| **SQL** | Worksheet mit Hervorhebung, Skriptlauf, Ergebnis seitenweise mit Datenbalken, Historie, Schemabaum, Objektansichten mit Spaltenprofil, Schema-Profil mit Bojenfeld, PL/SQL mit Fehlerliste, Ausgabe und Ergebnis als Bericht (PDF, HTML oder Excel), das Worksheet selbst als PDF mit Zeilennummern |
| **Spatial** | Geometrien im Ergebnis erkannt, Karte mit Ebenen über einem Kachelhintergrund von OpenStreetMap, Auswahl zwischen Tabelle und Karte gekoppelt, zehn Werkzeuge, die SQL erzeugen |
| **Diagramm** | Jedes Ergebnis in elf Arten von Balken bis Gelände; die Art schlägt das Programm aus den Spalten vor, eine zweite Spalte teilt die Werte in Reihen auf, eine dritte in kleine Bilder mit gemeinsamem Maßstab, ein Datum je Stunde bis Jahr oder als Monat im Jahr und Wochentag; die Datenbank verdichtet und zählt, Auswahl zwischen Tabelle, Diagramm und Karte gekoppelt, das Diagramm als Bild |
| **Raster** | Rasterdateien als GeoRaster laden, über die Sitzung oder mit GDAL; GeoRaster und Rasterdateien als Ebene auf der Karte, mit Farbverlauf und Schummerung; Katalog der GeoRaster, GDAL-Installationen des Rechners |
| **Vektor** | Vektordateien (GeoPackage, Shapefile, GeoJSON …) als Tabelle mit `SDO_GEOMETRY` laden, über die Sitzung oder mit GDAL; Dateien ohne Laden auf Karte und im Grid ansehen; Tabellen, Abfragen und Auswahlen als GeoPackage, Shapefile, GeoJSON, KML, GPX oder CSV mit WKT exportieren |
| **PowerShell** | Skripte und Konsole in einer bleibenden Sitzung; `sql '…'` fragt die offene Verbindung ab, `Out-OraGrid` füllt die Ergebnisfläche |
| **Oracle Text** | Text-Indizes, Präferenzen, Stopplisten, Thesauri und Extraktions-Policies im Schemabaum; Textsuche-Werkbank mit Score, markierter Vorschau, Erklärbaum, Vorschlägen und Facetten; Kategorien, Gruppen und Entitäten zu jedem Treffer; Treffer mit Geometrie auf der Karte nach Score gefärbt; Übungsschema CTX_DEMO mit 152 Beispielen |
| **Claude-Info** | Steckbrief eines Schemas für Claude als PDF und Markdown: Rechte und Kann-Liste, Tabellen mit Spalten und Schlüsseln, Beziehungen, Views und PL/SQL, Spatial, Oracle Text, im Anhang die DDL – vorn „Hinweise für Claude“ mit Fallstricken und Konventionen des Schemas; dazu, was sich seit der letzten Claude-Info geändert hat (auch als Kurzfassung), und ein GRANT-Skript für fehlende Rechte |
| **Claude Desktop** | MCP-Server: Claude liest über die Verbindungen, die du dafür freigibst – Schema und Quelltext, Änderungen seit der letzten Claude-Info, Ausführungspläne, das Cockpit, auf Wunsch Beispielzeilen – und legt SQL-Skripte ins Worksheet, die du selbst ausführst; mit Protokoll |
| **Dazu** | 277 Schnipsel mit Standardanweisungen, Plan-Graph, DBA-Cockpit mit Bildern (Nixie-Röhren, Wartegraph, Reagenzgläser, Echolot, Eisberge), Wizards und Dialoge für Benutzer und Tablespaces, Befehlspalette, zwei Themen, Paketierung als `.exe` |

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
- **Bericht:** Strg+P schreibt die Ausgabe als PDF, HTML oder Excel, der Knopf „Exportieren …" im Grid das Ergebnis,
  Strg+Alt+P (Knopf „PDF") das Worksheet selbst ([Bericht: PDF, HTML, Excel](#bericht-pdf-html-excel),
  [Worksheet als PDF](#worksheet-als-pdf)).
- Verbindungen lassen sich aus einer `tnsnames.ora` übernehmen. Passwörter stehen nie in den Profilen
  ([Wo was liegt](#wo-was-liegt)).
- Offene Worksheets und Skripte sind beim nächsten Start wieder da. Öffnest du eine Datei, die schon in einem
  Worksheet offen ist und sich seitdem auf der Platte geändert hat, lädt das Worksheet sie neu; hast du dort selbst
  etwas geändert, fragt es vorher. Die Dateiauswahl kommt aus
  FStyle (Orte, Pfadleiste, Vorschau, Rückfrage vor dem Überschreiben), zeigt die passenden Dateien und beginnt im
  zuletzt benutzten Ordner ihres Zwecks.
- Hinter den Zahlen jedes Grids liegt ein **Datenbalken**. Sein Maßstab kommt aus den geladenen Zeilen und wächst
  mit „Alle laden"; die Null steht da, wo sie hingehört, negative Werte reichen rot nach links. Spalten mit
  „PROZENT", „ANTEIL" oder `_PCT` im Namen reichen bis 100. Schlüssel (`ID`, `…_ID`, `JAHR` …) bleiben ohne Balken.
  „Datenbalken im Grid" im Menü Ansicht schaltet sie für alle Grids ab; die Wahl wird gemerkt.

### Bericht: PDF, HTML, Excel

<p align="center">
  <img src="docs/bilder/bericht_pdf.png" width="920" alt="Erste und siebte Seite eines PDF-Berichts: Kopf mit Verbindung und Dauer, Anweisungen mit Ergebnis, Zusammenfassung">
</p>

„Exportieren …" in der Ausgabe (Strg+P) schreibt den letzten Lauf oder die ganze Ausgabe als Bericht. Derselbe Knopf
im Grid exportiert das Ergebnis: geladene Zeilen, alle (der Rest wird nachgeladen) oder nur die Auswahl. Der Dialog
merkt sich Format, Seitenformat und ob die Datei danach geöffnet wird.

- **PDF und HTML:** Kopf mit Verbindung, Schema, Worksheet, Zeitpunkt und Dauer; `PROMPT`-Zeilen des Skripts werden
  Zwischenüberschriften. Je Anweisung das SQL gefärbt wie im Editor, die Ergebnistabelle (Kopf auf jeder Seite,
  Zahlen rechtsbündig, lange Texte umbrochen), Meldungen, `DBMS_OUTPUT` und Fehler mit ORA-Code und Zeile; am Ende
  eine Zusammenfassung mit Verweisen auf jede Anweisung. Zu breite Tabellen kommen ins Querformat oder in
  Spaltengruppen. Das PDF schreibt das Programm selbst, ohne Fremdbibliothek, mit Lesezeichen je Anweisung.
- **Excel** (.xlsx, ebenfalls ohne Fremdbibliothek geschrieben): Aus der Ausgabe entsteht eine Mappe mit dem Blatt
  „Übersicht“ (Kopfangaben und je Anweisung Nummer, Zeile, Ergebnis, Dauer, Status und ein Verweis auf ihr Blatt),
  einem Blatt je Ergebnis und dem Blatt „SQL und Meldungen“; aus dem Grid die Blätter „Ergebnis“ und „Info“. Zahlen
  kommen als Zahlen (mehr als 15 Stellen als Text), DATE und TIMESTAMP als Excel-Datum (vor 1900 als Text),
  Geometrie als WKT, NULL als leere Zelle; Kopf fixiert, Autofilter, Kopfzeile beim Drucken auf jeder Seite.
- **Umfang:** Ein Blatt fasst bis 1 048 575 Zeilen, PDF und HTML nehmen 10 000.

#### Worksheet als PDF

<p align="center">
  <img src="docs/bilder/worksheet_pdf.png" width="920" alt="Erste und letzte Seite eines Worksheets als PDF: Kopf mit Datei, Verbindung und Zählung der Anweisungen, SQL mit Zeilennummern, Übersicht">
</p>

Speichern (Strg+S) schreibt das Worksheet wie bisher als `.sql`. „Worksheet exportieren …" (Strg+Alt+P, Knopf „PDF"
neben „Speichern") macht daraus einen Bericht im Aussehen der Ausgabe – als PDF oder HTML, ganz oder nur die
markierten Zeilen. Exportiert wird, was im Editor steht, auch Ungespeichertes; die Datei bleibt unberührt.

- **Kopf:** Datei, Verbindung des Worksheets, Stand („gespeichert …“ oder „ungespeicherte Änderungen“), Umfang,
  Anweisungen nach Art („20 Anweisungen · 8 Abfragen · 8 DDL · 4 PL/SQL“), Kodierung.
- **Text:** je Anweisung die Plakette mit Nummer, Verb, Zeile, Art und Zeilenzahl, darunter der Kasten mit dem SQL,
  gefärbt wie im Editor, und den echten Zeilennummern. Kommentare zwischen den Anweisungen bleiben an ihrer Stelle,
  `PROMPT` wird Zwischenüberschrift, `REM` Kommentar. Lange Zeilen brechen mit „»“ um; Tabulatoren springen auf
  vier Spalten.
- **Am Ende** ab vier Anweisungen die Übersicht mit Nummer, Zeile, Art und erster Zeile; ein Klick springt hin.
  Lesezeichen je Überschrift, die Anweisungen darunter.
- **Seitenformat:** „automatisch“ nimmt Hochformat und wechselt ins Querformat, wenn sonst mehr als jede zehnte
  Codezeile umbrechen müsste; Zeilen, die nur Kommentar sind, zählen dabei nicht.
- **PowerShell-Skripte** gehen auf demselben Weg: gefärbt wie im Editor, `#region`-Abschnitte werden Überschriften.

### Claude-Info für neue Projekte

„Claude-Info …" im Kontextmenü einer verbundenen Verbindung (oder eines Schemas unter „Andere Benutzer", oder im Menü
Verbindung) schreibt einen Steckbrief des Schemas, den Claude beim Anlegen eines neuen Projekts liest. Es entstehen
zwei Dateien gleichen Inhalts: ein **PDF** zum Ansehen und eine **Markdown-Datei**, die maßgeblich ist – UTF-8,
nichts gekürzt, nichts ersetzt. Am besten landen beide im Ordner `docs/` des neuen NetBeans-Projekts.

- **Dialog:** Projekt und Auftrag (stehen oben in der Info), Häkchen „PL/SQL-Bodies mitnehmen" und „Beispielzeilen
  lesen", Ordner und Dateiname, „PDF danach öffnen". Eine Zählung vorab schätzt die Größe in Tokens und folgt den
  Häkchen. Ordner und Häkchen merkt sich das Programm, Projekt und Auftrag je Verbindung und Schema.
- **Inhalt:** 1 Steckbrief mit **Hinweisen für Claude** (fehlende und weitreichende Rechte, nicht lesbare
  DBA_-/V$-Sichten, Quota – auch auf SYSTEM/SYSAUX –, Zeichensatz und Längensemantik, MAX_STRING_SIZE, NLS der Sitzung
  gegen die Datenbank, Autoinkrement über Sequence + Trigger, Namensmuster wie `PK_<TABELLE>` oder `<TABELLE>_SEQ`,
  Constraints mit Systemnamen, gemeinsame Spalten ohne bloße Fremdschlüssel-Paare, Fremdschlüssel ohne Index, Tabellen
  ohne Primärschlüssel, ungültige Objekte, SRIDs, Text-Indizes) · 2 Umgebung · 3 Rechte (Kann-Liste, Rollen, System- und Objektrechte,
  Quotas, Directories, aufrufbare Pakete, lesbare Sichten) · 4 Objekte, Kompilierfehler, Platz · 5 Tabellen mit
  Spalten, Constraints, Indizes, Triggern · 6 Beziehungen · 7 Views, Sequenzen, Synonyme, Typen, PL/SQL
  (Spezifikationen und Trigger ganz, Bodies auf Wunsch), Jobs, DB-Links · 8 Spatial · 9 Oracle Text und JSON ·
  10 Beispielzeilen (nur auf Wunsch, je Tabelle drei, Werte gekürzt) · Anhang: DDL über `DBMS_METADATA` ohne
  Speicherangaben, Indizes, Kommentare, Sequenzen.
- **Liest nur.** Das eigene Schema über die schnellen USER_-Sichten, fremde über ALL_ (wo nötig DBA_); alle Abfragen
  tragen die Marke `/* CI:… */`. Was nicht lesbar ist, steht als Vermerk in der Info statt eines Abbruchs. Die DDL kommt
  in einem Massenabruf (`DBMS_METADATA.OPEN`/`FETCH_DDL`, Einstellungen nur am Griff, nichts an der Sitzung); scheitert
  der, einzeln über `GET_DDL`, dann mit Einstellung der Sitzung und Rückstellung danach. Passwörter kommen nicht vor.
- **PDF:** dasselbe Druck-Layout wie der Bericht, aber verlustfrei – Zellen werden ganz umbrochen, Tabellen nicht in
  Spaltengruppen geteilt, lange Zeilen und Code laufen über Seiten weiter; Lesezeichen je Kapitel und Objekt.
- **Seit der letzten Claude-Info:** Jeder Lauf legt einen Schnappschuss des Schemas ab (Textdatei, „Schlüssel → Wert“;
  die letzten 20 je Profil und Schema). Im Dialog „Vergleich mit“ steht der letzte Lauf vorbelegt; die Info bekommt im
  Steckbrief eine Zeile „Vergleich“ und den Abschnitt „Seit der Claude-Info vom …“ mit allem, was neu, geändert oder
  entfernt ist, und neue und geänderte Objekte tragen im Rest eine Marke. Gezählt werden Struktur, Code (Prüfsumme des
  Quelltexts aus der Datenbank, auch bei Bodies, die nicht gelesen werden), Rechte, Quotas, Spatial, Oracle Text und
  Umgebung – nicht Zeilenzahlen, Statistik, Platz und Stand der Sequenzen. Constraints und Indizes mit Systemnamen
  (`SYS_C…`) erkennt der Vergleich über ihren Inhalt, ein neu angelegtes Schema gilt darum nicht als geändert.
- **Nur Änderungen:** Häkchen im Dialog (mit Vergleich) für ein laufendes Projekt, in dem Claude die volle Info schon
  kennt: Steckbrief mit Hinweisen, die Änderungen und Aufbau, Code und DDL der neuen und geänderten Objekte; der
  Dateiname bekommt „Änderungen“.

### Claude liest mit und schlägt vor: der MCP-Server

Ein zweites, fensterloses Programm (`OracleDeveloperMCP`) verbindet Claude Desktop mit den Verbindungen von
Oracle_Developer. Claude liest damit den Aufbau eines Schemas selbst, statt auf eine Claude-Info zu warten. Claude Desktop
startet das Programm und spricht mit ihm über die Standardkanäle; einen Netzwerk-Port öffnet es nicht.

**Freigabe je Verbindung:** Rechtsklick auf die Verbindung, „Für Claude freigeben …“. Vier Häkchen, keines vorbelegt; ohne
eins davon gibt es die Verbindung für Claude nicht, auch ihr Name bleibt verborgen. Im Baum steht die Freigabe hinter der
Anmeldung.

| Häkchen | Damit darf Claude |
|---|---|
| **Struktur und Quelltext** | Tabellen, Spalten, Kommentare, Vorgabewerte, Rechte, Quelltext, DDL und Ausführungspläne lesen – keine Zeilen |
| **Cockpit** | die acht Abschnitte des Cockpits lesen; „Sitzungen“ nennt Windows-Benutzer und Rechner, „Teure Anweisungen“ die ersten 300 Zeichen SQL |
| **Beispielzeilen** | je Tabelle bis zu drei Zeilen lesen, Werte auf 200 Zeichen gekürzt; nur zusammen mit „Struktur und Quelltext“ |
| **Skripte ins Worksheet** | SQL-Skripte für diese Verbindung ablegen; lesen darf es damit nichts |

Eine Freigabe gilt für alles, was die Anmeldung sehen darf, auch in anderen Schemata. `ORADEV_MON` darf alle Tabellen lesen:
dort nur „Cockpit“ freigeben, für ein Projekt das Profil des Schemas. SYS, SYSTEM und Anmeldungen mit einer Rolle wie SYSDBA lassen
sich nicht freigeben. „Passwort merken“ muss an sein, weil der Server nicht fragen kann. Zeigt das Profil später auf einen anderen
Benutzer, Rechner oder Dienst, gilt die Freigabe nicht mehr. Der Server liest sie vor jedem Aufruf neu und kann sie nicht ändern.

| Werkzeug | Liefert | Häkchen |
|---|---|---|
| `verbindungen` | die freigegebenen Verbindungen mit ihren Häkchen | – |
| `schemata` | die sichtbaren eigenen Schemata mit Zahl der Tabellen, Views und Programme | Struktur |
| `schema_info` | die Claude-Info: Steckbrief, Hinweise und Inhaltsverzeichnis, dann einzelne Kapitel | Struktur; Kapitel `beispielzeilen`: Beispielzeilen |
| `objekte` | Übersicht eines Schemas mit den ungültigen Objekten; Suche nach Art, Name (auch mit `*` und `?`) und Spalten | Struktur |
| `objekt` | Tabelle oder View mit Spalten, Schlüsseln in beide Richtungen, Indizes, Triggern, SRID und Abfrage; PL/SQL mit Quelltext und Kompilierfehlern; Übriges als DDL. Folgt Synonymen | Struktur |
| `aenderungen` | was sich seit der letzten Claude-Info geändert hat; einen neuen Schnappschuss legt es nicht ab | Struktur |
| `plan` | Ausführungsplan einer Anweisung mit Hinweisen auf teure Schritte | Struktur |
| `cockpit` | einer der acht Abschnitte, „Speicher“ mit freiem Platz auf dem Laufwerk; ohne DBA-Rechte die eigene Sicht | Cockpit |
| `worksheet` | nichts aus der Datenbank: Es legt ein SQL-Skript mit Titel für dich ab, siehe unten | Worksheet |

- **Führt nichts aus.** Alle Abfragen baut das Programm, jede läuft in einer Nur-Lese-Transaktion mit Rollback am Ende. SQL nimmt
  nur `plan` an: genau eine Anweisung mit SELECT, WITH, INSERT, UPDATE, DELETE oder MERGE, und nur hinter `EXPLAIN PLAN`. Weil Oracle
  den Plan in `PLAN_TABLE` ablegt, gilt dort die Nur-Lese-Sperre nicht, der Rollback schon.
- **Zügig:** Das eigene Schema liest er über die USER_-Sichten, fremde über ALL_. Ein gelesenes Schema bleibt zehn Minuten im
  Speicher, so kommt das zweite Kapitel sofort; `neu_lesen` liest neu. Eine Abfrage darf 45 Sekunden dauern, ein ganzes Schema 200.
  Was zu langsam ist, fällt weg, und die Antwort sagt es. Bricht Claude ab, hält auch die Datenbank an.
- **Lange Antworten** kommen in Teilen zu 60 000 Zeichen, geteilt vor einer Überschrift. Gekürzt wird nie stumm.
- **Passwörter** kommen aus dem Tresor und stehen in keiner Antwort; in Quelltexten, Vorgabewerten und teuren Anweisungen sind sie
  maskiert, auch in der Claude-Info und im Cockpit selbst. Die Maske erkennt bekannte Schreibweisen, nicht jedes Passwort in fremdem
  Code. Lehnt die Datenbank ein Passwort ab, versucht der Server es erst wieder, wenn ein neues gespeichert ist – sonst könnte er das
  Konto sperren.
- **Mitschrift:** je Aufruf Zeit, Werkzeug, Verbindung, Ausgang, Dauer und Größe unter `~\.oracledeveloper\protokoll`, weder Angaben noch
  Antworten. **„Claude-Anbindung …“** im Menü Verbindung zeigt die letzten Aufrufe, die Freigaben und den fertigen Eintrag.
- **Was Claude liest, steht danach im Chat** und verlässt damit den Rechner – auch Kommentare und Quelltexte.

#### Skripte von Claude

<p align="center">
  <img src="docs/bilder/claude_skript.png" width="920" alt="Ein Skript von Claude im Worksheet, noch nicht ausgeführt; in der Statuszeile wartet ein weiteres">
</p>

Mit dem Häkchen „Skripte ins Worksheet“ legt Claude ein SQL-Skript in Oracle_Developer ab, statt es nur in den Chat zu schreiben.
Links in der Statuszeile steht dann **„1 Skript von Claude“**. Ein Klick (oder „Skripte von Claude …“ im Menü Datei) öffnet es in einem
neuen Worksheet; warten mehrere, kommt eine Auswahl mit „Alle öffnen“ und „Alle verwerfen …“. Ist das Programm zu, wartet das
Skript bis zum nächsten Start.

- **Nichts läuft von selbst.** Öffnen verbindet nicht und führt nichts aus. Im Kopf des Worksheets steht „von Claude, noch nicht
  ausgeführt“, bis du etwas daraus startest, danach „von Claude“ – auch nach einem Neustart. Ein Ausführungsplan zählt nicht.
- **Nur über die richtige Verbindung.** Ein eigenes Worksheet weicht auf die aktive Verbindung aus, wenn seine nicht offen ist. Ein
  Skript von Claude tut das nie: Es nennt im Kopf, welche Verbindung fehlt, und läuft erst, wenn du sie öffnest oder oben selbst eine
  andere wählst.
- **Was du siehst, ist, was läuft.** Skripte mit unsichtbaren Zeichen oder umgedrehter Leserichtung nimmt der Server nicht an. Nach dem
  Öffnen zählt die Statuszeile die Anweisungen, etwa „3 Anweisungen: CREATE INDEX, INSERT, COMMIT“; gezählt hat das Programm.
- **Kein Rückweg:** Was der Lauf ergibt, erfährt Claude nur von dir.
- **Grenzen:** höchstens 20 wartende Skripte, je 200 000 Zeichen, nur SQL. Die Skripte liegen bis zum Öffnen lesbar unter
  `~\.oracledeveloper\eingang`; für Passwörter soll Claude darum Platzhalter wie `<<PASSWORT>>` schreiben.

#### Einrichten

Ant-Ziel **`mcp`** (wie `exe`, siehe unten), dann Doppelklick auf `exe\OracleDeveloperMCP.mcpb`; nach einem Neubau
mit neuer Version noch einmal. Vor jedem Neubau Claude Desktop ganz beenden, auch das Symbol neben der Uhr; sonst hält es die Dateien
fest.

### GRANT-Skript für fehlende Rechte

„GRANT-Skript …" (Kontextmenü hinter „Claude-Info …", Menü Verbindung) liest die Rechte des Schemas und zeigt sie zur
Wahl: Projektrechte (CREATE TABLE, VIEW, SEQUENCE, TRIGGER, PROCEDURE, TYPE, MATERIALIZED VIEW, SYNONYM, JOB,
DATABASE LINK), Quota auf dem Standard-Tablespace, bei Oracle Text CTXAPP und EXECUTE auf `CTXSYS.CTX_DDL`, READ/WRITE
auf Directories, getrennt SELECT_CATALOG_ROLE für den angemeldeten Benutzer (DDL fremder Schemata). Fehlendes ist
vorbelegt; was nur über eine Rolle kommt, steht mit „in Packages nicht wirksam“ da – vergeben wird **direkt** an den
Benutzer, weil Rechte aus Rollen in Packages und Prozeduren nicht gelten. Das Skript hat einen Kopf („als DBA
ausführen“), je Recht ein GRANT mit Kommentar, eine Kontrolle über die DBA-Sichten und – bei weitreichenden Rechten
(ANY, CREATE USER, SET CONTAINER …) oder Quota auf SYSTEM/SYSAUX – einen **auskommentierten** Block „Optional
zurücknehmen“. Es kommt in ein Worksheet mit einem DBA-Profil auf derselben Datenbank (Benutzer SYSTEM, sonst eine
SYSDBA-Anmeldung), sonst ohne Verbindung, und läuft erst, wenn man es ausführt.

### Rollen für Spatial, Multimedia und Text

`db/rollen` legt drei Rollen für eigene Benutzer an, jede mit `CREATE SESSION` und dem, was ihr Thema braucht – ohne
ANY-Rechte und ohne Quote:

| Rolle | für | enthält außer `CREATE SESSION` |
|---|---|---|
| `DB_MDSYS` | Oracle Spatial | `CREATE TABLE`, `CREATE SEQUENCE` (räumlicher Index), `CREATE TRIGGER` (GeoRaster) |
| `DB_ORDSYS` | Oracle Multimedia | die öffentlichen Pakete der Ersatz-Engine ORDX aus dem Projekt ORD_DEMO, wenn sie installiert ist |
| `DB_CTXSYS` | Oracle Text | `CTXAPP`, `CREATE JOB` (`SYNC EVERY`) und CTX-Pakete, die CTXAPP nicht mitbringt |

Die Skripte laufen als DBA im Worksheet: `00_pruefung.sql` liest nur, `10_rollen.sql` legt an (beliebig oft),
`90_kontrolle.sql` vergleicht Soll und Ist. In eigenen Packages gelten Rechte aus Rollen nicht; dort braucht es sie
zusätzlich direkt. Einzelheiten in [`db/rollen/LIESMICH.md`](db/rollen/LIESMICH.md).

### Neuer Benutzer

<p align="center">
  <img src="docs/bilder/benutzer_wizard.png" width="720" alt="Wizard „Neuer Benutzer“, Schritt Rechte mit der Vorlage „Alles“">
</p>

„Neuer Benutzer …" (Menü Verbindung, Kontextmenü an einem DBA-Profil) führt in sechs Schritten zu einem fertigen
Datenbank-Benutzer. Erst „Anlegen" am Ende führt etwas aus; bis dahin liest der Wizard nur. Er arbeitet auf einer eigenen
DBA-Sitzung, damit seine DDL keine offene Transaktion eines Worksheets festschreibt.

1. **Ziel:** DBA-Verbindung (SYSTEM oder SYS), Name und Zweck. Ob der Name frei und erlaubt ist, prüft die Datenbank.
2. **Passwort:** 20 zufällige Zeichen ohne 0, O, 1, l und I oder ein eigenes. Dazu, wann es abläuft: nach dem
   Oracle-Profil DEFAULT meist nach 180 Tagen; `ORADEV_APP` ohne Ablauf legt der Wizard bei Bedarf an.
3. **Speicherplatz:** ein vorhandener Tablespace oder ein eigener (`NAME_DATA`), Quota, temporärer Tablespace. SYSTEM und
   SYSAUX stehen nicht zur Wahl. Auf Häkchen ein Ordner für Dateien als Directory (`NAME_DATEIEN`), etwa für BFILE: Läuft
   die Datenbank auf diesem Rechner, legt der Wizard den Ordner an und fragt Oracle mit einer Probedatei, ob der
   Datenbank-Dienst ihn lesen kann.
4. **Rechte:** Vorlagen für Spatial, Text, Multimedia, alles zusammen, „Nur lesen" oder „Wie ein vorhandener Benutzer";
   danach ist jedes Häkchen frei. Projektrechte gehen direkt an den Benutzer. Beim Übernehmen bleiben ANY-Rechte,
   andere weitreichende Rechte und Rollen, die solche enthalten, weg – der Wizard nennt sie. Auf Wunsch darf der Benutzer
   die Tabellen und Views eines Schemas lesen (`READ`, ohne Sperren).
5. **Ablage:** auf Häkchen eine dauerhafte Verbindung (Passwort im Windows-Tresor), danach gleich eine Claude-Info; der
   Ordner für das PDF, wahlweise mit einem Kennwort geschützt (AES-256).
6. **Anlegen:** alle Anweisungen zum Nachlesen, dann Schritt für Schritt mit Probeanmeldung. Scheitert etwas, hält der
   Lauf an: nochmal versuchen, den Schritt auslassen oder alles wieder entfernen.

<p align="center">
  <img src="docs/bilder/zugang_pdf.png" width="460" alt="PDF mit den Zugangsdaten eines erfundenen Benutzers">
</p>

Das **PDF mit den Zugangsdaten** (im Bild ein erfundenes Beispiel) kommt nach `zugangsdaten` im Projektordner. Weil das
Passwort darin steht, schreibt der Wizard nur, wenn Git den Ordner ausblendet oder er in keinem Repository liegt; sonst
bietet er an, ihn in `.gitignore` einzutragen. Das schützt vor Git, nicht vor Sicherungen und Cloud-Ordnern.

**Passwörter in SQL** zeigen Historie, Ausgabe und Exporte nur noch als `***`: hinter `IDENTIFIED BY`, in
`manage_user('NAME', '…')`, in benannten Parametern wie `p_password => '…'` und in `CONNECT benutzer/…`. Ausgeführt wird
immer das Original. Einträge aus früheren Versionen maskiert das Programm beim ersten Start.

#### Passwort ändern, Benutzer entfernen

<p align="center">
  <img src="docs/bilder/benutzer_dialoge.png" width="920" alt="Dialoge „Passwort ändern“ und „Benutzer entfernen“ für einen erfundenen Benutzer">
</p>

**„Passwort ändern …"** (Menü Verbindung, Kontextmenü an der Verbindung, Cockpit) ändert alles zugleich: in der
Datenbank, im Windows-Tresor bei jeder Verbindung mit diesem Benutzer auf dieser Datenbank und als neues PDF; ältere
PDFs bleiben liegen und bekommen „(alt)" in den Namen. Der Benutzer ändert es selbst mit dem gemerkten Passwort; ist es
abgelaufen, vergessen oder das Konto gesperrt, macht es der DBA, auf Häkchen samt Entsperren. Lehnt Oracle das neue
Passwort ab, gilt das alte weiter und nichts ist geändert. Andere Programme, die sich mit diesem Benutzer anmelden,
brauchen das neue Passwort danach auch.

**„Benutzer entfernen …"** (Menü Verbindung, Cockpit; bewusst nicht im Kontextmenü neben „Löschen", das nur die
Verbindung löscht) liest erst: Objekte und Größe, welche Schemata davon abhängen, wer gerade angemeldet ist. Dann wählt
man, was mit weg soll – Tablespaces und Directories, die sonst niemand benutzt, Verbindungen, PDFs –, und tippt den Namen
zur Bestätigung ein. Fremde Sitzungen beendet der Dialog nur auf Häkchen, sonst hält er an. Der Ordner hinter einem
Directory bleibt mit seinen Dateien. Konten von Oracle rührt keiner der beiden Dialoge an.

Beim Verbinden sagt das Programm, wenn das Passwort des Benutzers in höchstens 30 Tagen abläuft.

### Neuer Tablespace

<p align="center">
  <img src="docs/bilder/tablespace_wizard.png" width="920" alt="Wizard „Neuer Tablespace“: Dateien mit Blick auf das Laufwerk und die Auswahl der Benutzer (erfundene Daten)">
</p>

„Neuer Tablespace …" (Cockpit „Speicher", Menü Verbindung, Kontextmenü an einem DBA-Profil) führt in fünf Schritten zu
Speicherplatz für ein Projekt. Wie bei „Neuer Benutzer" führt erst „Anlegen" etwas aus, auf einer eigenen DBA-Sitzung.

1. **Ziel:** DBA-Verbindung und Name. Ob er frei ist, prüft die Datenbank.
2. **Art:** für Daten oder temporär (zum Sortieren), auf Häkchen als Bigfile mit einer einzigen großen Datei.
3. **Dateien:** Ordner (vorbelegt: der der vorhandenen Dateien), Größe am Anfang, Schritte, Höchstgröße. Fasst eine Datei
   nicht genug – bei 8-KB-Blöcken sind es 32 GB –, legt der Wizard mehrere an. Das Glas darunter zeigt das **Laufwerk**:
   was belegt ist, was der neue Tablespace nimmt und höchstens nehmen darf, was dann noch frei bleibt. Reicht der Platz nicht
   oder dürfen die vorhandenen Dateien weiter wachsen, als die Platte hergibt, sagt er es; anlegen geht trotzdem.
4. **Benutzer:** wer ihn benutzen darf, je mit eigener Quota; auf Häkchen landen dort künftig seine neuen Tabellen.
   Vorhandene Tabellen ziehen nicht um.
5. **Anlegen:** alle Anweisungen zum Nachlesen, auf Knopfdruck auch als Skript im Worksheet. Dann Schritt für Schritt;
   lehnt Oracle die Datei ab (ORA-01119), nennt der Wizard den Grund: Ordner fehlt, kein Schreibrecht, Datei schon da,
   Platte voll. „Wieder entfernen" geht im selben Lauf, solange nichts darin liegt, auch keine leere Tabelle.

Das Laufwerk ist nur zu sehen, wenn die Datenbank auf demselben Rechner läuft wie das Programm.

#### Vergrößern, Platz zurückgeben, entfernen

<p align="center">
  <img src="docs/bilder/tablespace_dialoge.png" width="920" alt="Dialoge „Tablespace vergrößern“ und „Platz zurückgeben“ (erfundene Daten)">
</p>

Im Cockpit „Speicher" einen Tablespace wählen, dann Knopf oder Rechtsklick. Jeder Dialog liest erst und zeigt, was er tun
wird; das Skript geht auf Knopfdruck auch ins Worksheet.

- **„Vergrößern …"** hebt die Höchstgröße an. Ist eine Datei mit 32 GB am Ende (bei 8-KB-Blöcken), kommt eine weitere dazu.
  Das Glas zeigt, ob die Platte das hergibt.
- **„Platz zurückgeben …"** malt jede Datei von vorn bis hinten: was belegt ist, was frei bleibt, was zurückgeht.
  Oracle kann eine Datei nur hinten kürzen, bis zum letzten belegten Stück; welches Objekt dort liegt, steht dabei. Auch
  Gelöschtes im Papierkorb hält das Ende fest, und wo es liegt, verrät Oracle nicht: Auf Häkchen leert der Dialog ihn vorher,
  sonst tastet er sich heran, so weit es geht. Vor dem Kürzen misst er noch einmal nach.
- **„Entfernen …"** zeigt, wem was darin gehört – auch leere Tabellen –, welche Fremdschlüssel und Indizes von außen daran
  hängen und welche Benutzer dort ablegen; sie ziehen in einen anderen Tablespace um und nehmen ihre Quota mit. Was Oracle ablehnen
  würde, steht vorher da, samt Abhilfe. Erst der eingetippte Name schaltet den Knopf frei. SYSTEM, SYSAUX, Undo und die
  Standard-Tablespaces der Datenbank sind tabu. Zurückholen lässt sich nichts.

### Schemabaum und Objektansichten

<p align="center">
  <img src="docs/bilder/objekt_spalten.png" width="920" alt="Objektansicht einer Tabelle">
</p>

Der Baum links lädt Tabellen, Views, Packages und die übrigen Objektarten erst beim Aufklappen. Tabellen mit
Geometriespalte tragen das Kennzeichen „Geo", ungültige Objekte stehen rot. Ein Doppelklick öffnet die Ansicht des
Objekts mit den Abschnitten **Spalten, Daten, Profil, Constraints, Indizes** und **DDL**.

Packages, Prozeduren, Funktionen und Trigger öffnen sich als Quelltext. Strg+Enter kompiliert; Fehler erscheinen
als Liste und als Markierung in der Zeile. Bei offener Transaktion kompiliert das Programm nicht, weil die
Anweisung sie festschreiben würde.

#### Spaltenprofil

<p align="center">
  <img src="docs/bilder/profil.png" width="920" alt="Spaltenprofil einer Tabelle: oben die Spalten mit Datenbalken, unten das Histogramm der gewählten Spalte">
</p>

Der Abschnitt **Profil** einer Tabelle oder View zeigt oben je Spalte, wie viele verschiedene Werte sie hat, ihren
Anteil NULL, den kleinsten und den größten Wert und die Art ihres Histogramms. Unten steht das Bild der gewählten
Spalte: eine Zahl mit vielen Werten als Histogramm mit Summenkurve, ein Datum als Zeilen je Tag, Monat oder Jahr
(bei vielen Abschnitten als Verlauf, Lücken als 0), alles andere als Balken der häufigsten Werte.

- **Sofort da** ist, was die Optimizer-Statistik weiß (`ALL_TAB_COLUMNS`, `ALL_TAB_STATISTICS`,
  `ALL_TAB_HISTOGRAMS`); das Infofeld nennt ihren Stand und ob sie veraltet ist. Hat eine Spalte ein Häufigkeits-,
  Top- oder Hybrid-Histogramm, schätzt das Bild daraus die häufigsten Werte.
- **„Genau zählen"** zählt alle Spalten mit einer Abfrage – Zeilen, Werte ohne NULL, verschiedene, kleinster und
  größter Wert; bei mehr als 200 Spalten mit einer je 200. „Abbrechen" hält sie an. Danach zählt die Datenbank für
  die gewählte Spalte die häufigsten Werte oder die Verteilung, einmal je Spalte.
- Alle Abfragen lesen nur; sie tragen den Alias `PROFIL_T`.

#### Schema-Profil

<p align="center">
  <img src="docs/bilder/schema_profil.png" width="920" alt="Schema-Profil: oben das Bojenfeld, darunter die Tabellen des Schemas mit Zeilen, NULL-Anteilen und Zustand der Statistik">
</p>

Das **Schema-Profil** zeigt alle Tabellen eines Schemas auf einen Blick. Es öffnet über „Schema-Profil" im Menü
Ansicht (eigenes Schema) oder im Kontextmenü einer Verbindung, eines Schemas unter „Andere Benutzer" oder des
Knotens „Tabellen". Alle Zahlen kommen aus der Optimizer-Statistik; genau gezählt wird im Profil einer Tabelle, das
ein Doppelklick (oder Enter, oder „Profil der Tabelle") öffnet.

- **Die Liste:** je Tabelle Zeilen, Spalten, Anteil NULL (der Anteil leerer Zellen), der höchste Anteil einer Spalte,
  Spalten ganz ohne Wert, Zustand und Stand der Statistik, mit Datenbalken.
- **Das Bojenfeld darüber:** je Tabelle eine Boje. Der **Tiefgang** sind die Zeilen (logarithmisch), die **Farbe** der
  Anteil leerer Zellen (unter 10 %, 10–30 %, ab 30 %, ohne Statistik), das **Licht** der Zustand der Statistik: an =
  aktuell, Blitz = veraltet, aus = keine. Ein Klick auf eine Boje wählt ihre Zeile und umgekehrt; überfahren zeigt
  Zahlen und Zustand. Bei mehr als 36 Tabellen schwimmen die mit veralteter oder fehlender Statistik und dann die
  größten. „Bild: aus" lässt nur die Liste stehen; das merkt sich das Programm.
- **„Statistik erneuern …"** legt für die gewählten Tabellen – ohne Wahl für alle mit veralteter oder fehlender
  Statistik – je einen Block `DBMS_STATS.GATHER_TABLE_STATS` in ein neues Worksheet der Verbindung. Gesperrte
  Statistik steht dort nur als Kommentar. Ausgeführt wird nichts, bis du es startest.

### Karte

<p align="center">
  <img src="docs/bilder/karte.png" width="920" alt="Karte mit zwei Ebenen neben Worksheet und Ergebnis">
</p>

Enthält ein Ergebnis eine Spalte vom Typ `SDO_GEOMETRY`, legt F7 es als Ebene auf die Karte. Jede Abfrage wird eine
eigene Ebene mit eigener Farbe.

- Eine Zeile im Ergebnis wählt ihre Geometrie auf der Karte und umgekehrt; die Statuszeile nennt die auf der Karte gewählte Zeile.
- Verschieben, Zoomen, „Alles zeigen", „Zur Auswahl", Messen von Strecken (Strg+M).
- Punkte, Linien, Flächen mit Löchern, Rechtecke, Kreise und Bögen werden gelesen, ohne Oracle-Bibliotheken auf
  dem Klassenpfad.
- Im Baum bringt „Auf Karte zeigen" eine Tabelle direkt auf die Karte.
- Rechtsklick auf eine Ebene: „Farbe nach Spalte“ färbt jedes Objekt nach einer Zahlenspalte mit einem Farbverlauf;
  die Ebenenliste zeigt den Verlauf mit kleinstem und größtem Wert. Treffer der Textsuche-Werkbank kommen gleich nach
  Score gefärbt auf die Karte.

**Kachelhintergrund**

<p align="center">
  <img src="docs/bilder/karte_kacheln.png" width="920" alt="Orte an der Lübecker Bucht aus der Datenbank über abgedunkelten Kacheln von OpenStreetMap">
</p>

Unter den Ebenen kann die Karte Kacheln von OpenStreetMap zeigen. Eingeschaltet wird der Hintergrund mit dem
Kästchen in seiner Zeile, der untersten der Ebenenliste, oder mit Karte › Kachelhintergrund. Beim ersten Start ist er
aus, denn jeder Ausschnitt geht an den Kachelserver. Danach merkt sich das Programm den Schalter.

| | |
|---|---|
| Woher | `https://tile.openstreetmap.org/{z}/{x}/{y}.png`; im Menü der Zeile („Adresse der Kacheln …“) lässt sich eine andere Vorlage mit `{z}`, `{x}`, `{y}` eintragen, etwa ein eigener Kachelserver |
| Unter welchen Daten | Länge/Breite (8307, 4326 …): Die Karte zeichnet sie schon in Mercator, also genau im Raster der Kacheln. Dazu Web-Mercator (SRID 3857). Bei anderen ebenen Systemen (UTM …) bleibt die Karte ohne Kacheln, die Zeile sagt warum |
| Stufe | die zum Maßstab passende; eine Kachel wird auf 71 % bis 141 % ihrer Größe gezeichnet. Bis eine Kachel da ist, steht ein vergrößerter Ausschnitt einer gröberen an ihrer Stelle |
| Aussehen | abgedunkelt in der Farbe des Meeres, damit die Ebenen vorn bleiben; der Regler in der Zeile stellt die Stärke des Hintergrunds ein, links fast schwarz, rechts Originalfarben; das Menü hat vier Stufen |
| Namensnennung | „© OpenStreetMap contributors“ unten rechts, solange der Hintergrund an ist; ein Klick öffnet openstreetmap.org/copyright. Das Kartenmenü (Rechtsklick) meldet einen Fehler in der Karte bei openstreetmap.org (fixthemap) |
| Zwischenspeicher | `%LOCALAPPDATA%\OracleDeveloper\Kacheln`, je Adresse ein Ordner, bis 256 MB; was am längsten nicht gebraucht wurde, geht zuerst. Wie lange eine Kachel gilt, sagen die Antwortköpfe des Servers (`Cache-Control`, `Expires`), sonst sieben Tage. Abgelaufene Kacheln zeigt die Karte sofort und fragt mit `If-None-Match`/`If-Modified-Since` nach. Das Menü leert ihn |
| Abruf | nur der Ausschnitt und ein Rand von einer Kachel, das Wichtigste zuerst, höchstens vier zugleich, mit eigenem User-Agent (`Oracle_Developer/… (+github.com/Daniel40810/Oracle_Developer)`). Wechselt der Ausschnitt, fällt Wartendes weg |
| Ohne Netz, bei Absage | Bricht ein Abruf mitten in der Antwort ab, holt ein zweiter Versuch die Kachel; scheitert auch er, wartet nur diese Kachel zehn Sekunden. Lässt sich keine Verbindung aufbauen, kommt, was im Zwischenspeicher liegt, sonst bleibt die grobe Küstenlinie; nach 20 Sekunden fragt der Hintergrund wieder. Lehnt der Server ab (403, 429), wartet er (fünf Minuten oder so lange, wie `Retry-After` sagt). Endet eine Pause, fragt die Karte von selbst nach dem, was noch fehlt; „Jetzt wieder versuchen“ im Menü hebt die Pause sofort auf |

So verlangen es die [Nutzungsregeln von tile.openstreetmap.org](https://operations.osmfoundation.org/policies/tiles/):
eigener User-Agent, sichtbare Namensnennung, Zwischenspeicher nach den Antwortköpfen, kein Vorabladen ganzer Gebiete
und keine Nutzung ohne Netz. Darum lädt das Programm nichts auf Vorrat.

**Raster auf der Karte**

<p align="center">
  <img src="docs/bilder/karte_raster.png" width="920" alt="Ein GeoRaster aus dem Ergebnis als Ebene auf der Karte">
</p>

Enthält ein Ergebnis eine Spalte vom Typ `SDO_GEORASTER`, steht unter dem Grid der Knopf „Raster". Er legt das
Raster der gewählten Zeile als Ebene auf die Karte, unter die Geometrien. Dasselbe geht aus den „Einzelheiten" des
Rasterkatalogs (Spalten `RDT` und `RASTER_ID`) und für Dateien mit „Datei auf Karte" in der Rasteransicht.

| | |
|---|---|
| Woher die Zellen kommen | `SDO_GEOR.getRasterSubset` über die offene Sitzung: je Blick ein Fenster in Koordinaten des Rasters, auf der Pyramidenstufe, die zum Zoom passt. Ohne GDAL, ohne zweite Verbindung |
| Was geladen wird | zuerst eine Übersicht des ganzen Rasters, beim Hineinzoomen der sichtbare Ausschnitt mit etwas Rand. Schieben im Rand lädt nichts nach |
| Ein Band | Farbverlauf (Höhe, Grau, Spektrum, Labor) über den Wertebereich der Übersicht, dazu Schummerung mit Licht von Nordwesten |
| Drei und mehr Bänder | die ersten drei als Rot, Grün, Blau |
| Ebenenliste | Rechtsklick auf die Zeile des Rasters: Farbverlauf, Schummerung, Deckkraft, Zoom, Entfernen |
| Unter der Maus | Koordinaten und der Zellwert |

- **Koordinatensystem:** Liegt ein Raster auf der Karte, bestimmt es ihr Koordinatensystem. Geometrien in einem
  anderen System meldet die Ebenenliste mit „Doppelklick rechnet um" (Werkzeug „Umrechnen" mit dem SRID des
  Rasters). Raster in Länge/Breite zeichnet die Karte in Mercator.
- **Pyramiden:** Ohne Pyramiden muss die Datenbank für jede Übersicht das ganze Raster liefern; ab etwa 380 MB
  lehnt das Programm ab und nennt den Grund. Das Menü der Ebene legt das Skript für
  `SDO_GEOR.generatePyramid` ins Worksheet.
- **Dateien:** Ein unkomprimiertes TIFF in Streifen liest das Programm selbst. Alles andere wandelt GDAL vorher
  in eine Zwischendatei um; hat die Karte schon ein anderes Koordinatensystem, rechnet GDAL die Datei dafür um.
- **Nach dem Laden** zeigt „Geladenes auf Karte" in der Rasteransicht das eben geladene GeoRaster.
- **Ohne Georeferenz** kommt ein Raster nicht auf die Karte; die Meldung nennt `SDO_GEOR.georeference`.

### Diagramm

<p align="center">
  <img src="docs/bilder/diagramm.png" width="920" alt="Ein Ergebnis als Balkendiagramm; die gewählte Straße ist im Grid und im Diagramm hervorgehoben">
</p>

Unter jedem Ergebnis steht der Knopf „Diagramm" (F6 für das Ergebnis, das gerade vorn liegt). Er legt das Ergebnis
in die Diagramm-Ansicht und schlägt aus den Spalten eine Darstellung vor:

| Ergebnis | Vorschlag |
|---|---|
| Text und Zahlen | Balken je Wert der Textspalte; bei höchstens neun Werten und einer Zahl das Prisma |
| Datum und Zahlen, Text wie `2026-07` | Kurve über die Zeit, mit dem Zeitraster, das lesbar viele Punkte ergibt |
| kein Messwert | Zeilen zählen je Wert der Textspalte |
| nur Messwerte in vielen Zeilen | zwei Spalten gegeneinander als Streuung; eine Spalte allein als Histogramm |
| Schlüssel (`ID`, `…_ID`, `JAHR` …) | gelten nicht als Messwert, können aber Kategorie sein |

<p align="center">
  <img src="docs/bilder/diagramm_arten.png" width="920" alt="Dasselbe Ergebnis als Prisma, Kreis, Eisberg und Kurve">
</p>

- **Arten:** Balken, Kurve, Prisma, Kreis, Eisberg, Streuung, Histogramm, Radar, Blasen, Gelände und Raum aus
  FStyle. Beim Eisberg liegt die erste Zahlenspalte über, die zweite unter der Wasserlinie.

<p align="center">
  <img src="docs/bilder/diagramm_verteilung.png" width="920" alt="Streuung mit Trendlinien, Histogramm mit Mittelwert und Summenkurve, Balken und Kurve mit Werten unter null">
</p>

- **Streuung:** Jede Zeile ist ein Punkt, die erste gewählte Zahlenspalte geht nach rechts, die zweite nach oben;
  mit nur einer steht die Zeilennummer rechts. Die Kategorie heißt hier „Gruppe" und färbt die Punkte: sieben
  Gruppen bekommen eine eigene Farbe, der Rest heißt „Übrige". Bis vier Gruppen zeichnet jede ihre Trendlinie.
  Ein Klick in die Legende blendet eine Gruppe aus. Verdichtet wird nicht; Zeilen, denen eine der beiden Zahlen
  fehlt, bleiben weg, und die Zeile unter dem Diagramm nennt ihre Zahl.
- **Histogramm:** Die Verteilung einer Zahlenspalte in gleich breiten Klassen mit runden Grenzen, dazu der
  Mittelwert als Marke und die Summenkurve. „Klassen" stellt ein, wie viele es etwa werden (automatisch nach der
  Zahl der Werte, etwa 10, 20 oder 40); die runde Breite entscheidet, wie viele es sind. Eine Klasse reicht von
  ihrer unteren Grenze bis unter die obere. Zeilen ohne Wert zählen nicht, ihre Zahl steht unter dem Diagramm.
- **Unter null:** Balken hängen bei negativen Werten unter der Nulllinie, Kurven laufen darunter weiter. Prisma
  und Kreis zeigen Anteile und zählen negative Werte als 0, der Eisberg stellt sie auf 0; die Zeile unter dem
  Diagramm sagt es.

<p align="center">
  <img src="docs/bilder/diagramm_weitere.png" width="920" alt="Radar mit der Wertetafel einer gewählten Achse, Blasen in vier Gruppen, Gelände über Monate und Orte, Kugeln im Raum">
</p>

- **Aufteilen:** Eine zweite Spalte teilt die Werte in Reihen auf: „Summe GAESTE je ORT, aufgeteilt nach ART"
  ergibt je Art eine Reihe, also eine Kreuztabelle. Das gibt es für Balken, Kurve, Radar, Blasen und Gelände.
  Gerechnet wird dann mit der ersten Zahlenspalte (ohne Zahlenspalte werden Zeilen gezählt), eine fehlende Zelle
  zählt 0. Ein Datum teilt in der Zeitstufe auf, die neben ihm steht: Vorgeschlagen ist die feinste, bei der die
  Reihen noch passen (Stunde nur bei echten Uhrzeiten, dann Tag, Kalenderwoche, Monat, Quartal, sonst Jahr). Wer
  selbst eine Stufe wählt, behält sie, auch wenn die Art wechselt, bis er eine andere Spalte zum Aufteilen nimmt.
  Text steht nach der Größe der Reihen, Zahlen und Zeiten aufsteigend. Mehr
  als sechs Reihen zeigen Balken, Kurve und Radar nicht (Blasen vier, das Gelände 40): Bei Summe und Anzahl fasst
  die letzte den Rest zusammen, sonst fallen die kleinsten weg; von Zahlen und Zeiten bleiben die letzten. Die
  Zeile unter dem Diagramm sagt es. Für Balken, Kurve und Blasen steht die Legende der Reihen über der Reihenliste.
- **Kleine Bilder:** Eine weitere Spalte zerlegt das Diagramm in je ein Bild je Wert, im Raster zu höchstens drei
  Spalten, für Balken, Kurve, Prisma, Kreis, Eisberg, Radar und Blasen, auch zusammen mit „Aufteilen". Alle Bilder
  haben die Kategorien und Reihen des ganzen Diagramms (fehlt ein Wert, steht 0 da; was im Ganzen unter „Übrige"
  fällt, fällt in jedem Bild darunter) und einen gemeinsamen Maßstab: dieselbe Achse bei Balken und Kurve, dieselbe
  Skala beim Radar, dieselbe Größe für denselben Wert bei Blasen und Eisberg. Prisma und Kreis zeigen Anteile je
  Bild; die Zeile unter dem Diagramm sagt es. Über jedem Bild steht sein Wert, die Legende der Reihen steht einmal
  darunter. Höchstens neun Bilder: Bei Summe und Anzahl zeigt das Programm acht und fasst den Rest unter
  „Übrige (n)" zusammen, sonst zeigt es neun und lässt den Rest weg; Text steht nach Größe, Zahlen und Zeiten
  aufsteigend, von ihnen bleiben die letzten. Ist die Spalte ein Datum, steht ihre Zeitstufe daneben; vorgeschlagen
  ist die feinste mit höchstens neun Bildern. Ein Klick in ein Bild wählt im Grid die Zeilen dieses Werts und dieser Kategorie, die
  Statuszeile nennt beide; eine Zeile im Grid hebt ihre Kategorie nur in ihrem Bild hervor.

<p align="center">
  <img src="docs/bilder/diagramm_kleine_bilder.png" width="920" alt="Links Balken je Ort, aufgeteilt nach Art, in vier Bildern je Quartal; rechts die Gäste je Monat im Jahr als Kurven, ein Bild je Ort, alle mit derselben Achse">
</p>

- **Radar:** Je Kategorie eine Achse (mindestens drei, höchstens zwölf), je Reihe ein Vieleck. Alle Achsen teilen
  eine runde Skala. Ein Klick auf eine Achse zeigt die Werte aller Reihen in einer Tafel, ein Klick in die Legende
  blendet eine Reihe aus.
- **Blasen:** Jede Zelle mit einem Wert über null ist eine Blase, ihre Fläche der Wert. Mit mehreren Reihen trägt
  jede Reihe eine Farbe und ihre Blasen ziehen sich an. Der Mauszeiger zieht die Blasen an, Ziehen stößt sie weg.
- **Gelände:** Die Kreuztabelle als Landschaft: Kategorien nebeneinander, Reihen hintereinander, der Wert ist die
  Höhe. Es braucht zwei Richtungen, also „Aufteilen" oder mehrere Zahlenspalten. Ziehen dreht, das Mausrad holt
  heran, ein Doppelklick stellt die Ansicht zurück.
- **Raum:** Jede Zeile eine Kugel, wie die Streuung, nur mit drei Zahlenspalten: die erste nach rechts, die zweite
  nach hinten, die dritte nach oben. Eine vierte färbt die Kugeln, sonst färbt die Höhe. Ziehen dreht, das Mausrad
  holt heran. Höchstens 2000 geladene Zeilen.
- **Vorgaben:** Kategorie, „Aufteilen", „Kleine Bilder", Verdichtung (Zeilen einzeln, Summe, Anzahl, Mittelwert,
  Minimum, Maximum) und neben jeder Datumsspalte ihre Zeitstufe: genau, je Stunde, Tag, Kalenderwoche, Monat,
  Quartal oder Jahr, dazu die Zyklen Monat im Jahr (Jan bis Dez) und Wochentag (Mo bis So), die alle Jahre bzw.
  Wochen übereinanderlegen. Die Kalenderwoche ist die ISO-Woche („2025 KW 01" beginnt am 30. Dezember 2024).
  Als Kategorie schlägt das Programm die Stunde vor, wenn die Uhrzeiten wirklich verschieden sind und genug Punkte
  ergeben. Die Reihenliste unter dem Diagramm nimmt Zahlenspalten dazu oder heraus. „Vorschlag" stellt den
  Vorschlag wieder her.
- **Woher die Zahlen kommen:** Ist das Ergebnis ganz geladen, rechnet das Programm. Fehlen noch Zeilen, verdichtet
  die Datenbank: Die Abfrage des Ergebnisses läuft noch einmal, umhüllt von `GROUP BY`. Für ein Histogramm fragt
  sie zweimal: erst nach kleinstem und größtem Wert, daraus entstehen die Klassen, dann zählt sie je Klasse.
  Für eine Kreuztabelle gruppiert sie nach beiden Spalten zugleich. Für kleine Bilder fragt sie zweimal: nach dem
  ganzen Diagramm, das Kategorien und Reihen festlegt, und gruppiert dazu nach der Spalte der Bilder. Die Zeitstufen
  bildet sie mit Formatmasken, die nicht vom NLS-Gebiet der Sitzung abhängen (ISO-Woche, Wochentag als Abstand zum
  Montag). Die Zeile unter dem Diagramm sagt, was gilt.
  „Geladene Zeilen" und „Nur die Auswahl" bleiben beim Grid, ebenso Streuung, Raum und jedes Diagramm mit „Zeilen
  einzeln": „Alle laden" im Grid holt den Rest.
- **Viele Kategorien:** Jede Art zeigt nur so viele, wie lesbar sind (Balken und Blasen 24, Prisma, Kreis und
  Eisberg 9, Radar 12, Gelände 60, Kurve 366, Streuung 5000 Punkte, Raum 2000). Bei Summe und Anzahl fasst die
  letzte Kategorie den Rest zusammen.
- **Gekoppelt:** Ein Klick auf eine Kategorie wählt ihre Zeilen im Grid, eine Zeile im Grid hebt ihre Kategorie
  hervor. In der Streuung und im Raum ist das ein Punkt und seine Zeile, im Histogramm eine Klasse und die Zeilen,
  deren Wert in ihr liegt. Im Gelände und bei den Blasen wählt ein Klick die Zeilen der Kategorie, nicht nur die
  der einen Zelle. Liegt das Ergebnis auch auf der Karte, folgt sie: Balken anklicken, Geometrie leuchtet.
- **Als Bild:** Der Knopf „Bild" speichert das Diagramm samt Reihenliste, Titel und der Zeile zur Herkunft der
  Zahlen als PNG in doppelter Auflösung oder legt es in die Zwischenablage (auch Ansicht › Diagramm als Bild
  speichern).
- Läuft die Abfrage neu, tritt ihr Ergebnis im Diagramm an die Stelle des alten; die Vorgaben bleiben.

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

### Raster und GDAL

<p align="center">
  <img src="docs/bilder/raster.png" width="920" alt="Werkzeugkasten Raster mit dem Plan eines Imports">
</p>

Strg+Umschalt+R öffnet den Werkzeugkasten für Raster. Er lädt eine Rasterdatei als `SDO_GEORASTER` und zeigt vorher
den ganzen Plan: jeden GDAL-Aufruf und das SQL.

| Abschnitt | Inhalt |
|---|---|
| Import | Datei wählen, Auskunft lesen (Größe, Bänder, Zelltyp, EPSG-Nummer, NODATA), Ziel und Weg wählen, laden |
| Verlauf | Was die Läufe gemeldet haben, mit den Ausgaben von GDAL |
| Katalog | Tabellen des Schemas mit GeoRaster-Spalte; „Einzelheiten" und „Prüfen" legen ihre Abfrage ins Worksheet |
| GDAL | Die Installationen des Rechners: Version, Treiber, Aufgabe |

**Zwei Wege in die Datenbank:**

| | Über die Sitzung | Über den GDAL-Treiber |
|---|---|---|
| Wie | Die Datei geht als BLOB über die offene Verbindung; `SDO_GEOR.importFrom` liest sie in der Datenbank | `gdal_translate -of GeoRaster` schreibt über eine eigene Verbindung |
| Braucht | nur die Verbindung | ein GDAL mit GeoRaster-Treiber und das Passwort der Verbindung |
| Transaktion | die der Worksheets: F11 schreibt fest, F12 nimmt zurück | GDAL schreibt selbst fest |
| Liest | TIFF, PNG, BMP, GIF; alles andere wandelt die Vorstufe | alles, was GDAL liest |
| Gedacht für | kleine und mittlere Raster | große Raster |

- **Georeferenz und NODATA:** Lage, SRID und der Wert für „keine Daten" kommen aus der Datei-Auskunft. Der Weg
  über die Sitzung setzt sie mit `SDO_GEOR.georeference` und `SDO_GEOR.addNODATA`; die Zahlen stehen im Plan.
- **Vorstufe:** GDAL wandelt eine Datei vorher in ein unkomprimiertes GeoTIFF in Streifen und rechnet sie auf
  Wunsch in ein anderes Koordinatensystem um („Umrechnen nach EPSG"). Komprimierte TIFF lehnt Oracle beim Import
  über die Sitzung ab (IMG-00705); für sie ist die Vorstufe vorbelegt.
- **Neue Tabelle:** „Tabelle anlegen" legt das Skript ins Worksheet: Tabelle mit Sequence und Trigger,
  Rasterdatentabelle. Geladen wird erst, wenn es die Tabelle gibt.
- **Passwort:** Der GeoRaster-Treiber verlangt es im Verbindungsstring. In Vorschau und Verlauf steht `***`. Es
  kommt aus dem Tresor oder wird einmal erfragt.
- **Mehrere GDAL nebeneinander:** Jeder Lauf bekommt die Umgebung seiner Installation (Suchpfad,
  `GDAL_DRIVER_PATH`, `GDAL_DATA`, `PROJ_LIB`). Systemweit gesetzte Variablen einer anderen Installation stören so
  nicht. Für Auskunft und Vorstufe nimmt das Programm die neueste Installation, fürs Laden eine mit
  GeoRaster-Treiber. Dazu setzt es `NLS_LANG` auf Punkt als Dezimalzeichen und UTF-8: Mit deutschem Gebiet
  scheitert der GeoRaster-Treiber sonst am NODATA-Wert (ORA-06502), und Umlaute kämen verstümmelt an.
- **Ohne GDAL** bleibt der Weg über die Sitzung für TIFF: Die Auskunft kommt dann aus dem Kopf der Datei.

### Vektordateien laden

<p align="center">
  <img src="docs/bilder/vektor.png" width="920" alt="Werkzeugkasten Vektor mit dem Plan eines Imports">
</p>

Strg+Umschalt+G öffnet den Werkzeugkasten für Vektordaten. Er lädt eine Ebene einer Vektordatei – GeoPackage,
Shapefile, GeoJSON und alles andere, was GDAL liest – in eine Tabelle mit `SDO_GEOMETRY` und zeigt vorher den
ganzen Plan: jeden GDAL-Aufruf, das `INSERT`, die Zuordnung der Felder zu Spalten.

**Zwei Wege in die Datenbank:**

| | Über die Sitzung | GDAL direkt |
|---|---|---|
| Wie | GDAL wandelt die Ebene in eine GeoJSON-Zwischendatei; das Programm liest sie Objekt für Objekt und fügt über die offene Verbindung ein | `ogr2ogr -f OCI` schreibt über eine eigene Verbindung |
| Braucht | die Verbindung; GDAL nur, wenn die Datei kein GeoJSON ist | ein GDAL mit Oracle-Treiber und das Passwort der Verbindung |
| Transaktion | die der Worksheets: F11 schreibt fest, F12 nimmt zurück. Scheitert eine Zeile oder brichst du ab, nimmt der Lauf seine eigenen Zeilen zurück (Savepoint) | GDAL schreibt selbst fest |
| Neue Tabelle | „Tabelle anlegen" legt das Skript ins Worksheet: Tabelle, Sequence, Trigger. Geladen wird erst, wenn es die Tabelle gibt | GDAL legt sie an, mit seiner Typwahl; danach bietet „Schlüssel-Skript" Sequence und Trigger an |
| Vorhandene Tabelle | jede mit Geometriespalte; hat sie einen Schlüssel, muss ein Trigger ihn füllen | nur mit ganzzahlig erklärtem Schlüssel (`NUMBER(n)`, `INTEGER`). Ein bloßes `NUMBER` hält der Oracle-Treiber von GDAL für ein gewöhnliches Pflichtfeld und weist jede Zeile ab; der Plan sperrt den Weg dann vorher |
| Schlüssel | vergibt der Trigger | vergibt GDAL (größter + 1), am Trigger vorbei; steht die Sequence danach hinter dem größten Schlüssel, zieht ein Skript sie nach |
| Umrechnen | Oracle beim Einfügen (`SDO_CS.TRANSFORM`) | GDAL (`-t_srs`) |
| Gedacht für | den Alltag: kleine und mittlere Dateien, Kontrolle über Typen und Transaktion | große Dateien |

- **Felder und Spalten:** Aus Feldnamen werden Spaltennamen: groß, Umlaute ausgeschrieben, Sonderzeichen zu
  Unterstrichen, reservierte Wörter mit angehängtem Unterstrich (`Straße-Nr` → `STRASSE_NR`, `date` → `DATE_`).
  Ganzzahlen werden `NUMBER(10)` oder `NUMBER(19)`, Kommazahlen `NUMBER`, Wahrheitswerte `NUMBER(1)`, Text
  `VARCHAR2(n CHAR)` oder `CLOB`, Datum `DATE`, Zeitpunkt `TIMESTAMP`; Listen und Verschachteltes kommen als
  JSON-Text an. In eine vorhandene Tabelle gehen nur Felder mit gleichnamiger Spalte; die übrigen nennt der Plan.
- **Geometrien:** Punkte, Linien, Flächen, ihre Mehrfachformen und Sammlungen, mit oder ohne Höhe („Höhen
  weglassen" macht sie flach). Oracle verlangt äußere Ringe gegen den Uhrzeigersinn, Löcher im Uhrzeigersinn und
  geschlossene Ringe; das Programm dreht und schließt, wo die Datei es anders hält, und nennt die Zahl am Ende.
- **Koordinatensystem:** „SRID der Datei" kommt aus der Datei-Auskunft, „SRID in der Tabelle" ist frei. Weichen
  beide ab, wird umgerechnet. 4326 und 8307 gelten als dasselbe System (WGS 84 bei EPSG und bei Oracle).
- **Metadaten und Index:** Der Weg über die Sitzung trägt die Geometriespalte in `USER_SDO_GEOM_METADATA` ein,
  in derselben Transaktion (bei Grad mit den Grenzen der Erde, sonst mit der Ausdehnung der Daten und Rand). Den
  Spatial-Index legt das Programm nicht selbst an: `CREATE INDEX` schreibt fest. „Index-Skript" legt ihn ins
  Worksheet.
- **Datei ansehen:** zeigt die gewählte Ebene auf der Karte und im Ergebnis-Grid, ohne etwas zu laden – bis zu
  20 000 Objekte, gekoppelt wie ein Abfrageergebnis. „Geladenes auf Karte" fragt nach einem Import die Tabelle ab.
- **Passwort (GDAL direkt):** Der Oracle-Treiber verlangt es im Verbindungsstring. In Vorschau und Verlauf steht
  `***`. Es kommt aus dem Tresor oder wird einmal erfragt.
- **Ohne GDAL** liest das Programm GeoJSON selbst: Auskunft, Ansehen und der Weg über die Sitzung gehen dann für
  `.geojson` und `.json`, auch als Folge von Objekten mit einem je Zeile.

### Vektordateien exportieren

<p align="center">
  <img src="docs/bilder/vektor_export.png" width="920" alt="Abschnitt Export mit dem Plan eines Exports">
</p>

Der Abschnitt „Export" im Werkzeugkasten Vektor schreibt Geometrien mit ihren Attributen in eine Datei. Er liest nur:
Nichts wird festgeschrieben, kein DDL. Dorthin führen auch der Knopf „Export" in der Fußzeile jedes Ergebnisses mit
Geometrie und „Ebene exportieren …" im Menü einer Kartenebene (Rechtsklick).

| Quelle | Was in die Datei geht |
|---|---|
| Tabelle oder View | alle Zeilen, auf Wunsch mit Bedingung; gelesen über die offene Sitzung |
| Abfrage des Ergebnisses | Die Abfrage läuft für den Export neu und wird ganz gelesen, nicht nur die geladenen Seiten |
| Geladene Zeilen | was schon im Speicher liegt: ein Ergebnis, eine Kartenebene, eine angesehene Datei – ganz oder nur die ausgewählten Zeilen |

| Format | Schreibt | Besonderheit |
|---|---|---|
| GeoPackage | GDAL | fasst alles: gemischte Typen, Höhen, Zeilen ohne Geometrie |
| Shapefile | GDAL | eine Sorte von Geometrien je Datei; Feldnamen bis zehn Zeichen, das Programm kürzt sie selbst und zeigt sie im Plan |
| GeoJSON | das Programm | geht ohne GDAL; SRID 8307 steht als WGS 84 (CRS84) in der Datei |
| KML | GDAL | nur WGS 84: GDAL rechnet um |
| GPX | GDAL | nur WGS 84, nur einzelne Punkte oder Linien; die Höhe eines Punkts geht als `ele` in die Datei |
| CSV mit WKT | das Programm | geht ohne GDAL; Semikolon, UTF-8 mit BOM, die Geometrie in der Spalte `WKT`; kein Koordinatensystem |

- **Ablauf:** Zeilen lesen → GeoJSON-Zwischendatei → GDAL wandelt ins Zielformat. Der Plan zeigt die Abfrage, die
  Felder und den GDAL-Aufruf vorher; den Geometrietyp und das Koordinatensystem trägt der Lauf ein, sobald er
  gelesen hat. Geschrieben wird in einen Arbeitsordner; erst wenn alles gelungen ist, kommt die Datei an ihr Ziel.
  Scheitert der Lauf oder brichst du ab, bleibt eine vorhandene Zieldatei, wie sie war.
- **Über die Sitzung:** Der Export liest mit der Verbindung der Worksheets und sieht deshalb auch, was noch nicht
  festgeschrieben ist. Ein Passwort braucht er nicht.
- **Attribute:** Zahlen exakt, `DATE` als Tag oder Zeitpunkt, `TIMESTAMP` als Zeitpunkt nach ISO 8601 (GDAL erkennt
  daraus wieder Datumsfelder), `CLOB` als Text. `BLOB`, `RAW`, Objektspalten und weitere Geometriespalten bleiben
  weg; der Plan nennt sie.
- **Geometrie:** Höhen bleiben erhalten. Bögen, Kreise und Rechtecke kommen als Stützpunkte in die Datei. Hat die
  Quelle mehrere Geometriespalten, wählt „Geometriespalte" eine; leer nimmt die erste.
- **Koordinatensystem:** Die Datei behält das System der Daten. „EPSG der Datei" rechnet um; das macht GDAL. Tragen
  die Zeilen verschiedene SRID, entsteht keine Datei: Eine Abfrage mit `SDO_CS.TRANSFORM` vereinheitlicht sie.

### Oracle Text

<p align="center">
  <img src="docs/bilder/werkbank_suche.png" width="920" alt="Textsuche-Werkbank: Abfrage, Operator-Leiste, Treffer mit Score-Balken und Ausschnitt, Vorschau mit markierten Fundstellen">
</p>

Für Oracle Text (CTXSYS) hat das Programm einen eigenen Zweig im Schemabaum, die **Textsuche-Werkbank** und einen
Abschnitt im [Cockpit](#plan-graph-und-dba-cockpit). Alles davon liest nur: Die Aufrufe von `CTX_DOC`, `CTX_QUERY`
und `CTX_ENTITY` laufen als autonome Blöcke und berühren die Transaktion des Worksheets nicht; SYNC, OPTIMIZE,
Training und Clustering entstehen als Skript im Worksheet. Zum Ausprobieren gibt es das Übungsschema
[CTX_DEMO](#übungsschema-ctx_demo).

#### Im Schemabaum

<p align="center">
  <img src="docs/bilder/text_index_woerter.png" width="920" alt="Objektansicht eines Text-Index mit den häufigsten Wörtern seiner Wörtertabelle">
</p>

Unter jedem Schema steht der Knoten **„Oracle Text“** mit sieben Arten, jede mit ihrer Zahl. Ein Doppelklick öffnet
die Ansicht des Objekts; ein Text-Index öffnet sich auch aus der Pille „Indizes“ seiner Tabelle.

| Art | Abschnitte |
|---|---|
| Text-Index | **Übersicht** (Indextyp, Tabelle und Spalte, die Bausteine aus den Präferenzen, Hilfstabellen `DR$…`; Knöpfe „SYNC-Skript …“, „OPTIMIZE-Skript …“, „In der Werkbank“) · **Wörter** aus der Wörtertabelle, häufigste zuerst, mit Suchfeld, bis 500 · **Wartend/Fehler** · **Partitionen** bei lokalen Indizes · **Bericht** (`CTX_REPORT`: Beschreibung und Größe) · **Skript** (`CTX_REPORT.CREATE_INDEX_SCRIPT`: Präferenzen und `CREATE INDEX` zum Nachbauen) |
| Präferenz | Attribute · Skript |
| Section Group | Abschnitte |
| Stoppliste | Wörter |
| Thesaurus | Inhalt · Phrasen |
| Index-Set | Indizes |
| Extraktions-Policy | Regeln mit Kommentar · Stopp-Entitäten · Eigenschaften (Lexer; ob Oracles eigene Regeln und sein Wörterbuch mitlaufen) · **Probe** · Skript zum Nachbauen |

Die **Probe** einer Extraktions-Policy lässt `CTX_ENTITY.EXTRACT` auf einen Text los, den man eintippt; vorbelegt
ist ein Satz in der Sprache der Policy. Die Funde stehen als Tabelle mit Typ, Text, Stelle, Länge, Quelle und Regel
und markiert im Text; ein Klick springt zur Fundstelle, ein Feld schränkt die Typen ein. „Umschrift“ gibt EXTRACT den
Text mit ä→a, ö→o, ü→u, ß→s, °→# (siehe [Grenzen](#grenzen)); der Fund kommt aus dem Original zurück.

Der Editor hebt `CONTAINS`, `SCORE`, `CATSEARCH`, `MATCHES`, `JSON_TEXTCONTAINS` und die CTX-Pakete hervor. Steht in
der Abfragezeichenkette von `CONTAINS` ein Bindestrich zwischen zwei Wörtern, sagt die Ausgabe (und in der Werkbank
die Statuszeile), dass Oracle ihn als MINUS liest – `'Nord-Ostsee-Kanal'` findet dann oft nichts –, und schlägt
`{Nord-Ostsee-Kanal}` vor.

#### Textsuche-Werkbank

Die Werkbank probiert Abfragen an einem Text-Index aus, eine Werkbank je Verbindung. Strg+Umschalt+F öffnet sie;
mit einem bestimmten Index „In der Textsuche-Werkbank“ im Menü des Baums und des Cockpits oder „In der Werkbank“ in
der Objektansicht. Oben wählt man den Index und die **Anzeigespalte**, die neben dem Score steht; verweist eine
Spalte über einen Fremdschlüssel auf eine andere Tabelle, steht auch deren Name zur Wahl (etwa `KATEGORIE.NAME`).
Enter sucht, Umschalt+Enter beginnt eine neue Zeile.

- **Operator-Leiste:** UND, ODER, OHNE, ACCUM, NEAR, FUZZY, `$` Stamm, `!` Klang, `%` Anfang, `{ }` wörtlich; dazu
  WITHIN mit den Abschnitten des Index, die Beziehungen eines Thesaurus (SYN, BT, NT, RT) und gespeicherte Abfragen
  (SQE). Ein Knopf wendet den Operator auf die Auswahl im Abfragefeld an.
- **Treffer:** Score als Balken, Schlüssel, Anzeigespalte und ein Ausschnitt mit markierter Fundstelle
  (`CTX_DOC.SNIPPET`); je 200 Zeilen, „Weitere …“ holt die nächsten, `CTX_QUERY.COUNT_HITS` nennt die Gesamtzahl.
  „Als SQL ins Worksheet“ legt die Abfrage mit `CONTAINS` und `SCORE` ins Worksheet.
- **Masken:** Bei einem CTXCAT-Index kommt zur Abfrage von `CATSEARCH` das Feld für die Bedingung auf den Spalten des
  Index-Sets. Bei einem CTXRULE-Index tippt man einen Text; Treffer sind die gespeicherten Regeln, die `MATCHES` zu
  ihm findet, und die Pille „Regel“ zeigt die gewählte. Bei einem JSON-Suchindex gibt es Suche und Pfad für
  `JSON_TEXTCONTAINS`, die Pille „Dokument“ zeigt das JSON des Treffers.
- **Beispiele und Verlauf:** Links stehen die Beispiele aus `CTX_BEISPIEL`, wenn das Schema die Tabelle hat; was eine
  reine Textbedingung ist, läuft in der Werkbank, die übrigen öffnen als SQL. „Alle durchlaufen“ vergleicht jede
  Trefferzahl mit der erwarteten. Der Verlauf merkt sich die letzten 30 Abfragen je Index.

Unter den Treffern zeigen Pillen den gewählten Treffer und die Abfrage von verschiedenen Seiten:

| Pille | Zeigt |
|---|---|
| Vorschau | das ganze Dokument mit markierten Fundstellen (`CTX_DOC.MARKUP`), „◀ Fundstelle“ und „Fundstelle ▶“ springen |
| Wörter | wie Oracle das Dokument in Wörter zerlegt (`CTX_DOC.TOKENS`) |
| Erklären | die Abfrage als Baum, wie Oracle sie ausführt (`CTX_QUERY.EXPLAIN`); die Erklär-Tabelle legt „Erklär-Tabelle anlegen …“ als Skript an |
| Vorschläge | ähnlich geschriebene Wörter, Wörter mit demselben Anfang, Nachbarn in der Wörtertabelle, Synonyme aus dem Thesaurus; findet eine Abfrage nichts, fragt die Statuszeile „Meinten Sie …“ |
| Facetten | je SDATA-Abschnitt ein Balkenbild der Treffer (`CTX_QUERY.RESULT_SET`): Text nach Anzahl, Zahlen und Datum in Klassen mit runden Grenzen. Ein Klick hängt `AND SDATA(…)` an die Abfrage und sucht neu, ein zweiter nimmt es wieder heraus |
| Entitäten, Kategorien, Gruppen, Modell | siehe [unten](#klassifikation-clustering-entitäten) |

<p align="center">
  <img src="docs/bilder/werkbank_facetten.png" width="920" alt="Facetten der Leuchttürme nach Meer, Baujahr und Höhe, eingegrenzt auf ein Meer">
</p>

Hat die Tabelle eine Spalte `SDO_GEOMETRY`, liest die Suche sie mit: Der Knopf „Karte“ unter den Treffern legt sie
auf die Karte, gefärbt nach Score (hoch = gelb), und ein Klick auf einen Punkt zeigt die Vorschau seines Treffers.
Lädt „Weitere …“ nach, wächst die Ebene mit.

#### Klassifikation, Clustering, Entitäten

<p align="center">
  <img src="docs/bilder/werkbank_gruppen.png" width="920" alt="Pille Gruppen: Blasen der Clustering-Gruppen, Treffer einer Gruppe nach Score">
</p>

Was `CTX_CLS` und `CTX_ENTITY` erzeugen, zeigt die Werkbank zu jedem Treffer. Gelernt und gruppiert wird im Skript;
die Werkbank liest die Ergebnistabellen.

- **Kategorien:** Das Dokument des gewählten Treffers läuft mit `MATCHES` gegen einen Regel-Index des Schemas
  (CTXRULE, wählbar; ein gelerntes Modell ist vorgewählt). Die Pille zeigt, welche Regeln oder Kategorien passen,
  mit `MATCH_SCORE`, die beste zuerst; lange Dokumente gehen als CLOB an `MATCHES`. Öffnet man den Regel-Index eines
  SVM-Modells selbst in der Werkbank, zeigt die Pille **Modell** die Zeilen der Regeltabelle, das binäre Modell als
  eigene Zeile.
- **Gruppen:** Liegt im Schema das Ergebnis von `CTX_CLS.CLUSTERING` (Tabellen mit Dokument, Gruppe und Score, mit
  Beschreibung und Obergruppe), zeigt die Pille jede Gruppe als Blase, die Größe nach der Zahl der Dokumente, die
  Farbe nach der Obergruppe. Ein Klick füllt die Trefferliste mit den Dokumenten der Gruppe nach Score, die Vorschau
  markiert die Wörter ihrer Beschreibung; „Als SQL ins Worksheet“ schreibt die Abfrage dazu. Dokumente, die das
  Clustering keiner Gruppe zuordnet (CLUSTERID −1), stehen unter „Sonstiges“.
- **Entitäten:** `CTX_DOC.FILTER` macht aus dem Treffer Text, `CTX_ENTITY.EXTRACT` sucht darin mit der gewählten
  Policy; Funde stehen markiert im Text und als Tabelle. „Umschrift“ wie in der Probe.

<table align="center">
  <tr>
    <td align="center"><img src="docs/bilder/werkbank_entitaeten.png" width="456" alt="Pille Entitäten: Schiffsname im Treffer gefunden"><br><sub>Entitäten eines Treffers</sub></td>
    <td align="center"><img src="docs/bilder/policy_probe.png" width="456" alt="Probe einer Extraktions-Policy mit Koordinate, Datum, Schiffsname und Leuchtfeuer-Kennung"><br><sub>Probe einer Extraktions-Policy</sub></td>
  </tr>
</table>

Fünfzig Schnipsel der Gruppe „Oracle Text“ helfen beim Schreiben: Abfragen mit `CONTAINS` und seinen Operatoren,
`CATSEARCH`, `MATCHES` und `JSON_TEXTCONTAINS`, Ausschnitt und Markierung, Indizes, Lexer, Stopplisten und Thesaurus
anlegen, SYNC und OPTIMIZE, Abfragen aufs Dictionary, Bericht, Klassifikation, Clustering und Extraktion.

#### Übungsschema CTX_DEMO

`db/ctx_demo` legt das Schema CTX_DEMO an, ein kleines **Küstenarchiv**: Orte, Leuchttürme, Logbücher, Wetterberichte,
Funksprüche, Hafenhandbücher, Dateien aus einem Directory und 168 Kurzmeldungen in sechs Kategorien. Darauf liegen
17 Text-Indizes: CONTEXT mit eigenem, Mehrspalten-, Detail- und Verzeichnis-Datastore, mit HTML, XML, BLOB,
Mehrsprachen-Lexer, SDATA-Abschnitten und lokal partitioniert; SEARCH INDEX, auch für JSON; CTXCAT mit Index-Set;
CTXRULE für Warnregeln und die gelernten Klassen. Dazu ein Thesaurus, Klassifikation, Clustering und zwei
Extraktions-Policies. Die Tabelle `CTX_BEISPIEL` hält 152 Beispiele mit der erwarteten Trefferzahl; das Paket
`CTX_DEMO_DIENSTE` gibt Ausschnitt, Markup, Wörter, Trefferzahl, Erklärbaum und Facetten als Abfrage zurück.

Reihenfolge, Rechte und Eigenheiten stehen in [`db/ctx_demo/LIESMICH.md`](db/ctx_demo/LIESMICH.md). Alle Skripte laufen
im Worksheet. Ob alles stimmt, sagt der Prüflauf als CTX_DEMO:

```sql
SELECT * FROM TABLE(ctx_demo_pruefung.lauf);
```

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

Die Ansicht links (Strg+Umschalt+J) zeigt alle 277 Schnipsel nach Gruppen, wie die Snippets im SQL Developer:

- **SQL:** Abfragen · Daten ändern · Tabellen und Objekte · PL/SQL · Zeichenfunktionen · Zahlenfunktionen ·
  Datum und Zeit · Umwandlung und NULL · Aggregat und Analyse · Pseudospalten und Hinweise · Spatial · Raster ·
  Oracle Text · Dictionary · Verwaltung
- **PowerShell:** Sprache (if, switch, for, foreach, while, do, function, Cmdlet, try …) · Daten und Text ·
  Datenbank · Oracle am Rechner · Dateien und System

Die Gruppe **Raster** enthält „GeoRaster einrichten (einschalten, Rastertabelle, RDT)“: die drei Schritte, bevor das
erste Raster geladen wird, in einem Schnipsel – `SDO_GEOR_ADMIN.isGeoRasterEnabled` und `enableGeoRaster` (einmal
je Schema, als Besitzer mit CREATE TRIGGER), die Rastertabelle mit `SDO_GEORASTER` und die Rasterdatentabelle
`OF SDO_RASTER`. Namen anpassen, dann mit F5 als Skript ausführen.

Die Gruppe **Verwaltung** enthält „manage_user (Schema anlegen)“: den Aufruf der eigenen Prozedur `manage_user`
(Oracle 21c, Dienst PDBORCL, Rolle DB_CONNECT) mit Schemaname und Passwort als leeren Zeichenketten zum Ausfüllen.

Die Ansicht merkt sich ihre Gruppe über einen Neustart, und in jeder Randzone kommt der Reiter wieder nach vorn,
der beim Beenden vorn lag.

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

Das **Cockpit** (Alt+9) liest Sitzungen, Sperren, Speicher, größte Objekte, ungültige Objekte, teure Anweisungen,
die Text-Indizes von Oracle Text und die Benutzer. Fehlen dem Benutzer die Rechte auf die DBA-Sichten, zeigt es die eigene Sicht statt
eines Fehlers. Es führt nichts Veränderndes aus: „Sitzung beenden", „neu übersetzen", SYNC und OPTIMIZE legen ein
Skript ins Worksheet; für Benutzer öffnet es die Dialoge von oben.

Der Abschnitt **„Oracle Text“** zeigt je Text-Index Art, Tabelle, Status, Pflege, Dokumente, wartende Zeilen (aus der
Warteliste und den `$C`-Tabellen), Fehler und Größe; das Bild darüber ist ein Ständer mit einem Reagenzglas je Index,
gefüllt nach dem Anteil wartender Zeilen, rot bei Fehlern. Ein Doppelklick öffnet den Index in der Objektansicht, das
Kontextmenü in der Textsuche-Werkbank.

<p align="center">
  <img src="docs/bilder/cockpit_oracle_text.png" width="920" alt="Cockpit-Abschnitt Oracle Text mit einem Reagenzglas je Text-Index">
</p>

Für den vollen Blick gibt es den **Lese-Benutzer `ORADEV_MON`** (`db/oradev_mon`, als DBA einmal anlegen, dann ein
Profil „ORADEV_MON“): Er sieht die DBA- und V$-Sichten, darf alle Tabellen lesen, aber keine Zeilen sperren
(`READ ANY TABLE`), und liest die drei Sichten von Oracle Text, die sonst nur CTXSYS sieht. Mit ihm zeigt „Oracle
Text“ die Indizes aller Schemata außer Oracles eigenen, mit Besitzer, Wartend aus `CTX_PENDING` und den
`$C`-Tabellen, Fehlern aus `CTX_INDEX_ERRORS` und der Größe aus `DBA_SEGMENTS`. Pflegen darf einen Text-Index nur sein
Besitzer: Das SYNC- oder OPTIMIZE-Skript für einen fremden Index öffnet darum in einem Worksheet mit dem Profil des
Besitzers, wenn es eins gibt, sonst mit dem Hinweis, als wer es auszuführen ist.

Der Abschnitt **„Benutzer“** zeigt je eigenem Benutzer Status, Ablauf des Passworts in Tagen, Oracle-Profil,
Tablespace, Quota, belegten Platz, Rollen, letzte Anmeldung und offene Sitzungen, mit dem nächsten Ablauf zuerst.
Die Kachel „Passwörter“ zählt, was in 30 Tagen abläuft oder schon abgelaufen ist.

<p align="center">
  <img src="docs/bilder/cockpit_benutzer.png" width="920" alt="Cockpit-Abschnitt Benutzer: ein Leuchtturm je Benutzer (erfundene Daten)">
</p>

Über dem Grid steht zu jedem Abschnitt ein **Bild**. Die Trennlinie lässt sich ziehen, der Knopf „Bild" klappt es
ein; Höhe und Zustand merkt sich das Programm.

<p align="center">
  <img src="docs/bilder/cockpit.png" width="920" alt="DBA-Cockpit mit dem Bild der Sitzungen: Nixie-Röhren, Partikel-Instrument und Verlauf">
</p>

- **Sitzungen:** Nixie-Röhren zählen sie, ein Partikel-Instrument zeigt die aktiven, die Kurve den Verlauf, seit das
  Cockpit offen ist – je Auffrischung ein Punkt, mit „Auto" alle zehn Sekunden, höchstens eine Stunde lang.
- **Sperren:** ein Wartegraph, links der Blockierer, rechts, wer auf ihn wartet. Die Größe eines Knotens ist die
  Wartezeit, die an ihm hängt.
- **Speicher:** wahlweise Reagenzgläser – der Füllstand je Tablespace, gelb ab 75 %, rot ab 90 % – oder ein Echolot:
  je Tablespace eine Spur über die Zeit, der Grund ist die Belegung, das Wasser darüber der freie Platz. Gemessen wird
  gegen die Höchstgröße, nicht gegen die Festplatte; die steht daneben als Kachel, mit dem Platz, den die Dateien noch
  beanspruchen dürfen. Ab 90 % warnt die Zeile unter den Pillen. Vier Knöpfe legen Tablespaces an, vergrößern,
  verkleinern und entfernen sie.
- **Größte Objekte:** je Tabelle ein Eisberg, über Wasser die Tabelle, darunter Indizes und LOBs. Eine eigene
  Abfrage ordnet alle Segmente ihrer Tabelle zu, auch die Indextabellen räumlicher Indizes (`MDRT_…$`). Sie läuft
  nur, wenn das Bild zu sehen ist, und mit „Auto" höchstens einmal in der Minute. Im Grid nennt die Spalte TABELLE,
  wozu ein Index oder LOB gehört.
- **Ungültige Objekte:** Balken je Objektart. **Teure Anweisungen:** die zehn mit der längsten Laufzeit, daneben
  die CPU-Zeit.
- **Benutzer:** ein Leuchtturm je Benutzer, höchstens zwölf. Festes Feuer (F): Das Passwort läuft nicht ab;
  Gleichtakt (Iso): es läuft später ab; gelbes Funkelfeuer (Q): in 30 Tagen; erloschen: abgelaufen oder gesperrt. Der
  Strahl reicht so weit, wie der Benutzer Platz belegt.

Ein Klick ins Bild wählt die zugehörigen Zeilen im Grid – ein Glas seinen Tablespace, ein Eisberg die Segmente
seiner Tabelle, ein Knoten seine Sperren –, eine Zeile im Grid hebt ihr Gegenstück im Bild hervor.

<p align="center">
  <img src="docs/bilder/cockpit_bilder.png" width="920" alt="Die Bilder der übrigen Abschnitte: Wartegraph, Reagenzgläser, Echolot, Eisberge, Balken der ungültigen Objekte und der teuren Anweisungen">
</p>

### Themen und Bedienung

<p align="center">
  <img src="docs/bilder/thema_nautik.png" width="920" alt="Thema Nautik">
</p>

Zwei Themen, **Labor** und **Nautik**, wechseln mit Strg+T. Jede Ansicht ist ein Reiter, der sich in eine der vier
Zonen links, Mitte, unten und rechts ziehen lässt; die Anordnung wird gemerkt, auch welcher Reiter in einer Zone
vorn liegt. Strg+T färbt alles um, auch Eingabefelder, Tabellen, Rollbalken und offene Dialoge. Die Befehlspalette
(Strg+K) findet jeden Befehl über seinen Namen.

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
| Strg+Umschalt+R | Raster-Werkzeuge | | Strg+Umschalt+G | Vektor-Werkzeuge |
| F6 | Ergebnis als Diagramm | | Strg+Umschalt+D | Diagramm-Ansicht |
| Strg+P | Ausgabe als Bericht (PDF, HTML, Excel) | | Strg+Umschalt+F | Textsuche-Werkbank |
| Strg+Umschalt+S | Speichern unter | | Strg+Alt+P | Worksheet als Bericht (PDF, HTML) |

In der Werkbank sucht Enter, Umschalt+Enter beginnt eine neue Zeile im Abfragefeld.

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
| `mcp.properties` | Freigaben für Claude je Verbindung, mit dem Ziel, für das sie gelten |
| `vault.properties` | Passwörter, nur bei „Passwort merken", verschlüsselt über Windows DPAPI für den angemeldeten Benutzer |
| `settings.properties` | Fenster, Zonen, Thema, offene Ansichten und der vordere Reiter je Zone (`dock.front.LEFT`, `dock.front.BOTTOM`, `dock.front.RIGHT`), Gruppe der Schnipsel-Ansicht (`schnipsel.gruppe`), Datenbalken an oder aus, Bild im Schema-Profil an oder aus, von Hand genannte GDAL-Ordner (`gdal.dirs`), zuletzt benutzte Ordner der Dateiauswahl je Zweck (`dateiwahl.sql`, `dateiwahl.csv` …, `dateiwahl.letzte`), ihre Größe, Sortierung und Schalter (`ffilechooser.…`); Bericht: Ordner, Format, Seitenformat und Öffnen danach (`export.ordner`, `export.format`, `export.seitenformat`, `export.oeffnen`); Cockpit: Bild an oder aus, seine Höhe, Reagenzgläser oder Echolot (`cockpit.bild`, `cockpit.bild.anteil`, `cockpit.speicher`); Kachelhintergrund: Schalter, Stärke, Adresse (`karte.kacheln`, `karte.kacheln.dunkel`, `karte.kacheln.adresse`); Werkbank: Name der Erklär-Tabelle (`werkbank.erklaertabelle`) und Verlauf je Profil und Index (`werkbank.verlauf.<Profil>.<Schema>.<Index>`); Claude-Info: Ordner, Häkchen und Öffnen (`claudeinfo.ordner`, `claudeinfo.bodies`, `claudeinfo.beispiele`, `claudeinfo.oeffnen`), Projekt und Auftrag je Profil und Schema (`claudeinfo.projekt.<Profil>.<Schema>`, `claudeinfo.auftrag.<Profil>.<Schema>`) |
| `claudeinfo\<Profil-ID>\<Schema>` | Schnappschüsse der Claude-Info (eine Textdatei je Lauf, die letzten 20) für „Seit der letzten Claude-Info“ |
| `history.log` | Historie der Anweisungen, Passwörter maskiert |
| `sheets`, `scripts` | ungespeicherte Worksheets und Skripte der letzten Sitzung |
| `snippets` | eigene Schnipsel |

Der MCP-Server liest dort nur. Was er schreibt, liegt unter `%USERPROFILE%\.oracledeveloper`: die Mitschrift `protokoll\mcp-JJJJ-MM.log`
und in `eingang` die Skripte, die du noch nicht geöffnet hast.
Schriebe er nach `%APPDATA%`, leitete Windows die Dateien in den Paketordner von Claude Desktop um, und andere Programme
sähen sie nicht.

Die PDFs mit Zugangsdaten liegen nicht dort, sondern in `zugangsdaten` im Projektordner (nicht im Repository); ohne
Projektordner unter `%APPDATA%\OracleDeveloper\zugangsdaten`. Einen anderen Ordner merkt sich `benutzer.ordner` in den
Einstellungen, den Oberordner für Datei-Ordner (sonst `C:\OracleDaten`) `benutzer.dateien`.

Die System-Property `oradev.home` lenkt den Ordner um, `oradev.powershell` legt ein bestimmtes PowerShell fest.

---

## Prüfen

Jede Klasse läuft in NetBeans mit Umschalt+F6 und endet mit „n bestanden, 0 fehlgeschlagen".

**Ohne Datenbank, ohne PowerShell und ohne GDAL** – Stellvertreter antworten an ihrer Stelle:

| Klasse | Prüft | Prüfungen |
|---|---|---|
| `Phase1SmokeTest` | Fenster, Dock (auch schmale Zonen: Rollpfeile im Thema, Schließen-Kreuz beim gerollten Reiter), Rollbalken der Befehlspalette, Farben der Bauteile je Thema, Verbindungen | 83 |
| `Phase2SmokeTest` | Worksheet, Ausführen, Ergebnis, Historie | 88 |
| `Phase3SmokeTest` | Schemabaum, Objektansichten, Kompilieren | 73 |
| `Phase4SmokeTest` | Geometrien, Karte, gekoppelte Auswahl | 82 |
| `Phase5SmokeTest` | Spatial-Werkzeuge | 79 |
| `Phase6SmokeTest` | PowerShell-Sitzung, Skripte, Konsole | 85 |
| `Phase7SmokeTest` | Brücke, Plan-Graph (auch Zoom am Touchpad), Cockpit | 78 |
| `Phase8SmokeTest` | GDAL-Unterbau, Datei-Auskunft, Importwege, Werkzeugkasten Raster | 120 |
| `Phase9SmokeTest` | Zellen lesen, Darstellung, GeoRaster und Datei als Quelle, Rasterebene, Karte, Kopplung ans Grid | 127 |
| `Phase10SmokeTest` | Geometrien für Oracle, GeoJSON lesen, Felder und Spalten, Datei-Auskunft, Plan, Import auf beiden Wegen, Datei ansehen, Werkzeugkasten Vektor | 106 |
| `Phase11SmokeTest` | Höhen im Geometrie-Leser, GeoJSON und CSV schreiben, Formate, Quellen, Plan, Export aus Abfrage und Speicher, Abschnitt Export | 88 |
| `Phase12SmokeTest` | Vorschlag aus den Spalten, Rechenkern, die verdichtende Abfrage, Speicher oder Datenbank, Auswahl und Klick in den FStyle-Diagrammen, Diagramm-Ansicht, Kopplung an Grid und Karte, Statuszeile nennt die jüngste Auswahl | 75 |
| `Phase13SmokeTest` | FScatterChart und FHistogram, Balken und Kurve unter null, Streuung und Histogramm im Rechenkern, die zählende Abfrage, Speicher oder Datenbank, beide Arten in der Diagramm-Ansicht, Diagramm als Bild | 73 |
| `Phase14SmokeTest` | Auswahl und Klick in FRadarChart, FGravityBubbleChart, FDataTerrain und FPhongScatter3D, „Aufteilen" im Rechenkern, die Abfrage mit zwei Schlüsseln, Speicher oder Datenbank, Radar, Blasen, Gelände und Raum in der Diagramm-Ansicht | 58 |
| `Phase15SmokeTest` | Auswahl, Klick und Test-Haken in FTubeRack, FDepthSounder, FIcebergChart und FNetworkGraph, ganzzahlige Achse in FBarChart; Verlauf, Eisberg-Abfrage, die sechs Bilder des Cockpits mit Kopplung ans Grid, Einklappen und Merken, eigene Sicht ohne DBA-Rechte | 69 |
| `Phase16SmokeTest` | Datenbalken: Maßstab, Schlüssel, Prozent, negative Werte, Pixel im Grid, Schalter und Merken; Spaltenprofil: Abfragen, Statistik und Zählung lesen (auch über 200 Spalten), Zeitabschnitte, Ansicht mit Liste und Bild, Abbrechen, View, ohne Statistik, Fehler, Pille in der Objektansicht; Kurve von FCurveLineChart nicht unter null | 72 |
| `Phase17SmokeTest` | Kegel, Kegelstumpf und Reagenzglas in `MeshFactory` samt Komponenten, die sie brauchen; FBuoyField mit Auswahl, Test-Haken, logarithmischem Tiefgang, Bildrate und Pause im Verborgenen; Schema-Profil: Abfrage, Skript, Antwort lesen, welche Tabellen schwimmen, Bild und Liste gekoppelt, Profil der Tabelle öffnen, Fehler, Verwaltung der Ansichten, Hauptfenster | 59 |
| `Phase18SmokeTest` | Zeitstufen: Speicher gegen die Formatmasken für 80 Zeitpunkte (KW 53, KW 1 im Dezember, Schalttag, jede Stunde), Beschriftungen, Reihenfolge, Vorschlag je Zahl der Reihen und Bilder; kleine Bilder im Speicher (Ordnung, „Übrige", Mittelwert, Rest der Kategorien und Reihen, Zeilen, „Nur die Auswahl"), aus der Datenbank mit zwei Abfragen gegen den Speicher, Bereich in FBarChart und FCurveLineChart, Bezug in Blasen und Eisberg, gemeinsamer Maßstab der Darstellungen, Raster, Hauptfenster | 73 |
| `Phase19SmokeTest` | Kachelrechnung (Länge/Breite in Mercator und 3857 gegen die Formel der Kachelserver, Stufe zum Maßstab), Quelle und User-Agent, Zwischenspeicher (Ablauf aus den Antwortköpfen, ETag, Aufräumen, Leeren), Abruf von einem Kachelserver auf 127.0.0.1 (nur Ausschnitt und Rand, höchstens vier zugleich, 304, 404, Absage, abgebrochene Antwort mit zweitem Versuch, kein Netz, Wecken nach einer Pause, Wechsel des Ausschnitts), Zeichnen mit Ersatz aus gröberer Stufe, Kanten, Abdunkeln, Namensnennung, 3857 und UTM, Ebenenliste mit Regler und Menü, Dialog der Adresse, Hauptfenster mit Merken | 65 |
| `Phase21SmokeTest` | Oracle Text im Schemabaum: Katalogabfragen und Skripte, Hinweis zum Bindestrich in `CONTAINS`, Schnipsel „Oracle Text“ und Hervorhebung der CTX-Pakete, Knoten „Oracle Text“ mit sieben Arten, Ansichten für Text-Index, Präferenz, Section Group, Stoppliste und Thesaurus, Weg über die Pille „Indizes“, Hauptfenster | 66 |
| `Phase22SmokeTest` | Textsuche-Werkbank: SQL und Blöcke, Zerlegen der Beispiele aus `CTX_BEISPIEL`, Operator-Leiste, Treffer mit Score und Ausschnitt, Vorschau mit Fundstellen, Wörter, Erklärbaum, Vorschläge, „Meinten Sie …“, Seiten, Anzeigespalte, Verlauf, Beispiele, Masken für CATSEARCH, MATCHES und JSON, ein fremder Index, Hauptfenster | 83 |
| `Phase23SmokeTest` | Cockpit-Abschnitt „Oracle Text“ (Wartend aus Sicht und `$C`-Tabellen, Größe aus den Segmenten, Fehler, Skripte, Reagenzgläser); Facetten (RESULT_SET, Klassen, Eingrenzen per Klick, lokal partitionierter Index); „Farbe nach Spalte“ auf der Karte, Treffer der Werkbank nach Score, wachsendes Ergebnis | 65 |
| `Phase24SmokeTest` | Bericht: Schriftbreiten und WinAnsi, PDF-Schreiber (Querverweise, Lesezeichen, Verweise), Umbruch, Spaltengruppen, Hoch- und Querformat, SQL-Färbung, Bericht aus dem Protokoll, PDF und HTML lesen; Protokoll im Worksheet-Lauf, Export-Dialog, Knöpfe in Ausgabe und Grid (Auswahl, alle Zeilen), Obergrenze des Protokolls, Namen ganz und gleichmäßige Spaltengruppen, Hauptfenster | 79 |
| `Phase25SmokeTest` | Excel-Mappe: Spaltenbuchstaben, Blattnamen (verbotene Zeichen, eindeutig, 31 Zeichen), Datum als Excel-Zahl, Zahlen bis 15 Stellen, XML-Maskierung; Schreiber (fixierter Kopf, Autofilter, Druck, Verweise, 200 000 Zeilen aus der Quelle); Mappe der Ausgabe und aus dem Grid zurückgelesen; Zeilengrenze je Format (1,1 Mio. Zeilen füllen ein Blatt); Export-Dialog mit „Excel“, nicht schreibbare Datei; Hauptfenster; Programmende bei blockiertem EDT | 46 |
| `Phase26SmokeTest` | Cockpit über die DBA-Sichten: Skripte in `db/oradev_mon` (genau sechs Rechte, nichts Schreibendes), Abfragen mit BESITZER, DBA-Weg und Ersatz, zweiter Leseschritt je Besitzer (gleichnamige Indizes in zwei Schemata), Profil des Besitzers, Skripte für fremde Indizes mit und ohne Profil, Bild mit Besitzer; DBA-Sichten mit und ohne CTXSYS-Recht, ohne DBA-Sichten; „Auto“ merkt sich den Weg, „Aktualisieren“ fragt neu | 44 |
| `Phase27SmokeTest` | Nachtrag in `db/ctx_demo` (05, 80–85, 89): Blöcke vollständig, CTX_CLS und CTX_ENTITY mit Position, Clustering mit Dezimalpunkt, Regeln in Umschrift und Umschrift vor EXTRACT, 38 Beispiele (mit zwei Grenzen), Bereiche wiederholbar angepasst; Dateiauswahl mit Gedächtnis: Ordner je Zweck, letzte Wahl als Rückfall, Ordner der Datei geht vor, gelöschte Ordner übergangen, nach dem Neustart aus den Einstellungen, Abbrechen merkt nichts; Filter des Zwecks gewählt, Farben des Themas, Schalter in den Einstellungen; jede Dateiauswahl entsteht in `FileChoice`, kein `JFileChooser`; Wörter eines SVM-Regel-Index (FEATURE_*); offene Datei neu laden: unverändert bleibt, auf der Platte geändert lädt neu, eigene Änderungen nur nach Rückfrage, Speichern setzt den Stand | 59 |
| `Phase28SmokeTest` | Klassifikation, Clustering und Entitäten im Programm: Umschrift und Lesen des EXTRACT-Ergebnisses (Fund aus dem Original), Markierung; SQL für Verweise über Fremdschlüssel, langes Dokument für MATCHES als CLOB, Clustering-Ergebnis an den Spalten erkannt; Kategorie „Extraktions-Policies“ im Schemabaum, Objektansicht mit Regeln, Stopp-Entitäten, Eigenschaften, Probe (Umschrift an/aus, Typen, Sprung zur Fundstelle) und Skript; Werkbank: Anzeigespalte KATEGORIE.NAME, Pillen „Entitäten“ (CTX_DOC.FILTER, Policy wählbar), „Kategorien“ (Modell vorgewählt), „Gruppen“ (Blasen, Hinweis, Klick füllt die Trefferliste, Vorschau markiert, SQL, „Sonstiges“), „Modell“ beim SVM-Index; neun Schnipsel; Fremdschlüssel in `81` | 64 |
| `Phase30SmokeTest` | Claude-Info: Lesen mit einem Stellvertreter (nur SELECT, Marken, Sichtprüfungen, DDL mit Einstellen und Zurücksetzen von `DBMS_METADATA`), Hinweise für Claude (Rechte, Sichten, Quota, Zeichensatz, Autoinkrement, Namensmuster, Fremdschlüssel ohne Index, Spatial, Oracle Text), Kapitel und Inhalte, Markdown (UTF-8, maskierte Zellen) und PDF (gültig, Lesezeichen, nichts gekürzt, Zellen und Code über Seiten), Bodies und Beispielzeilen, fremdes Schema mit Vermerken, Abbruch, Dialog mit Schätzung, Hauptfenster mit Kontextmenü und Befehl; verwaiste Spatial-Metadaten, Hilfssequenzen räumlicher Indizes, GeoRaster-Tabellen und ihre Trigger; DDL im Massenabruf mit Rückfall, eigenes Schema über USER_-Sichten; Nachtrag 30b mit einem Schema wie ALDI: Fremdschlüssel-Paare keine gemeinsamen Spalten (außer aus drei Tabellen auf dieselbe Eltern), Systemnamen, weitreichende Rechte, Quota auf SYSTEM/SYSAUX, NLS der Sitzung | 118 |
| `Phase31SmokeTest` | Seit der letzten Claude-Info und GRANT-Skript: Schnappschuss (Spalten, Constraints über den Inhalt, Quelltext mit Prüfsumme, Rechte, Spatial, Text; ohne Zeilenzahlen, Statistik, Sequenzstand), Datei schreiben und lesen, die letzten 20, Vergleich (neu, geändert, entfernt; neue Systemnamen keine Änderung; Spalten neuer Tabellen gezählt), Abschnitt, Marken und Kurzfassung (dieselben Hinweise), Dialog mit Vergleichsauswahl und Platz für den Auftrag; GRANT: vorhanden / über Rolle / fehlt, Vorbelegung, Skript mit Kopf, Kontrolle und auskommentiertem „Optional zurücknehmen“, fremdes Schema, DBA-Profil, Dialog; Hauptfenster: zwei Läufe mit Vergleich, Worksheet ohne und mit DBA-Verbindung, nichts ausgeführt | 86 |
| `SnippetSmokeTest` | Schnipsel und Programmsymbol | 36 |
| `Phase32SmokeTest` | Schnipsel „GeoRaster einrichten“ in der Gruppe „Raster“ (Prüfung und Einschalten, Rastertabelle, RDT; vier Anweisungen als Skript; Gruppe in der Ansicht hinter „Spatial“); Hauptfenster über drei Neustarts: vorderer Reiter je Zone und Gruppe der Ansicht gemerkt, unbekannte Gruppe zurück auf „Alle Schnipsel“; Nachtrag 32b: „manage_user (Schema anlegen)“ in der Gruppe „Verwaltung“ (Text wörtlich, ein PL/SQL-Block bis zum „/“, letzte SQL-Gruppe) | 18 |
| `Phase33SmokeTest` | Worksheet als Bericht: Anweisungen mit Nummer, Art und Zeile (auch zwei in einer Zeile, `/` unter DDL und PL/SQL, Kommentar dahinter), Kommentare an ihrer Stelle, PROMPT als Überschrift, REM, nichts geht verloren, Windows-Zeilenenden; Markierung mit echten Nummern; PowerShell mit `#region`; PDF (Kopf, Plaketten, Zeilennummern lückenlos über Seiten, Umbruch mit „»“, Tabulator, WinAnsi, Übersicht mit Verweisen, Lesezeichen unter der Überschrift, hoch/quer/automatisch, Kommentare zählen nicht); HTML; Dialog nur mit PDF und HTML; Hauptfenster mit Strg+Alt+P, Knopf „PDF“, Datei unberührt, Markierung, PowerShell-Skript, leeres Worksheet. Legt Beispiele nach `build/phase33` | 66 |
| `Phase34SmokeTest` | Skripte in `db/rollen`: genau die vorgesehenen Rechte, nichts Weitreichendes, wiederholbar, Prüfung und Kontrolle lesen nur, Abbauen auskommentiert; Ablauf von `Phase34Check` mit einem Stellvertreter: Rolle reicht nicht, Abbruch mittendrin, Reste eines früheren Laufs, noch angemeldeter Benutzer, CDB-Root, fehlende Rollen, ohne ORDX – kein Wegwerf-Benutzer bleibt, kein Passwort in der Ausgabe | 33 |
| `Phase35SmokeTest` | Wizard „Neuer Benutzer“ mit einem Stellvertreter von Schritt 1 bis zum PDF: Namen, Passwort, Tablespace, Vorlagen, „Wie ein vorhandener Benutzer“, Ordner erst nach dem Eintrag in `.gitignore`, Anweisungen, Probeanmeldung, Verbindung; anhalten, nochmal versuchen, auslassen, wieder entfernen; kein DBA, CDB-Root, fehlende Rollen; Passwörter in Historie (auch alten Einträgen) und Exporten maskiert; Passwort-Erzeuger; PDF mit Kennwort; Hauptfenster mit Befehl, Kontextmenü und Tresor | 86 |
| `Phase36SmokeTest` | Benutzer verwalten mit Stellvertretern: Directory im Wizard (Pfade, Leseprobe, anderer Rechner, wieder entfernen); „Passwort ändern“ selbst und als DBA, Tresor nur auf dieser Datenbank, PDFs mit „(alt)“, abgelaufen, gesperrt, abgelehnt, Tresor gestört; „Benutzer entfernen“ mit Vorschau, Bestätigung, fremden Sitzungen, Aufräumen; Cockpit-Abschnitt mit Bild, Knöpfen und „Auto“, auch wenn es weniger Benutzer werden; Hinweis auf den Ablauf beim Verbinden | 76 |
| `Phase37SmokeTest` | Wizard „Neuer Tablespace“ mit einem Stellvertreter: Namen, Daten, temporär, Bigfile, Oracle Managed Files, mehrere Dateien ab 32 GB; ein erfundenes Laufwerk mit genug, zu wenig und gar keinem Platz, andere Rechner; Ordner und vorhandene Dateien; Quota und Standard je Benutzer; alle Anweisungen Wort für Wort; ORA-01119 mit vier Ursachen, nochmal versuchen, auslassen, zurück zum Plan, wieder entfernen; Knopf im Cockpit, Befehl, Kontextmenü, Skript im Worksheet | 77 |
| `Phase38SmokeTest` | Tablespaces verwalten mit einem Stellvertreter: „Vergrößern“ (Grenze, weitere Dateien, Bigfile, temporär, Oracle Managed Files, volle Platte, kein Schreibrecht); „Platz zurückgeben“ (letztes Stück, Papierkorb, Luft, mehrere Dateien, ORA-03297 mit neuem Messen, temporär); „Entfernen“ (tabu, was Oracle ablehnt, Vorschau, Bestätigung, inzwischen Dazugekommenes, Text-Index, Umzug mit Quota, temporär in Benutzung); alle Anweisungen Wort für Wort; Cockpit mit Laufwerk, Warnung ab 90 %, Knöpfen, auch schmal | 73 |
| `Phase39SmokeTest` | MCP-Server: Protokoll in der neuen und der alten Fassung, kaputte Anfragen, Abbruch bis in die Datenbank, nichts Fremdes auf der Standardausgabe, als eigener Prozess; Eintrag und Erweiterung für Claude Desktop; Freigabe mit vier Häkchen in eigener Datei (SYS, SYSTEM und Rollen gesperrt, anderes Ziel hebt sie auf, kaputte Datei heißt nichts freigegeben), beide Dialoge und der Einbau ins Hauptfenster; nur Freigegebenes sichtbar, fehlendes Häkchen, Nur-Lese-Transaktion und Rollback, eine Sitzung je Profil, zurückgenommene Freigabe, abgelehntes Passwort nur einmal; Teilen langer Antworten ohne Verlust; alle acht lesenden Werkzeuge mit Stellvertretern: `schema_info` wörtlich wie die Claude-Info und aus dem Speicher, `aenderungen` ohne neuen Schnappschuss, `plan` lehnt DDL, PL/SQL und zwei Anweisungen ab, `cockpit` mit Rückfall ohne DBA-Rechte; Mitschrift ohne Angaben und Antworten | 176 |
| `Phase40SmokeTest` | „Skript ins Worksheet“: viertes Häkchen; das Werkzeug mit allem, was es ablehnt (nicht freigegeben, keine Anweisung, zu lang, unsichtbare Zeichen, mehr als 20 wartende); der Eingang mit halben, kaputten und schon geöffneten Dateien, als eigener Prozess; Hinweis in der Statuszeile, Auswahl, Verwerfen; das Worksheet: neu, nichts läuft von selbst, kein Ausweichen auf die aktive Verbindung bei F5, Strg+Enter, F10 und Commit, Herkunft über den Neustart | 70 |

**Gegen die echte Umgebung** – das Passwort wird abgefragt, Profile mit SYSDBA-Rolle werden abgelehnt (außer von
`Phase34Check` bis `Phase38Check`, die einen DBA brauchen):

| Klasse | Prüft | Ändert |
|---|---|---|
| `Phase2DbCheck` | Ausführen, Ergebnis, Plan | legt die Tabelle `ORADEV_CHECK_TMP` an und löscht sie wieder |
| `Phase3DbCheck` | Katalog, Objektansichten, Kompilieren | legt `ORADEV_CHECK_T3` und die Prozedur `ORADEV_CHECK_P3` an und löscht beide wieder |
| `Phase4DbCheck` | Lesen von `SDO_GEOMETRY` | legt `ORADEV_CHECK_G4` an und löscht sie wieder |
| `Phase5DbCheck` | das SQL der Spatial-Werkzeuge | legt `ORADEV_CHECK_S5` mit Metadaten und Index an und räumt sie wieder ab |
| `Phase6PsCheck` | die Sitzung gegen das echte PowerShell | nichts |
| `Phase7Check` | Brücke, Plan-Graph und Cockpit gegen PowerShell und Datenbank | nichts |
| `Phase8Check` | GDAL-Installationen, Datei-Auskunft, Vorstufe; Katalog; beide Importwege | fragt vor dem Schreiben; legt dann `ORADEV_P8_CHECK` mit Rasterdatentabelle, Sequence und Trigger an, lädt zwei kleine Raster und räumt alles wieder ab |
| `Phase9Check` | Dateien als Quelle der Karte; die vorhandenen GeoRaster, gelesen wie von der Karte; Zellwerte und Lage gegen Raster mit bekanntem Inhalt, auf Stufe 0 und in den Pyramiden | fragt vor dem Schreiben; legt dann `ORADEV_P9_CHECK` mit Rasterdatentabelle, Sequence und Trigger an, lädt vier kleine Raster und räumt alles wieder ab |
| `Phase10Check` | Vektordateien gegen das echte GDAL (GeoPackage, Shapefile, Auskunft, Zwischendatei); Import über die Sitzung und über GDAL: Werte, Umlaute, Koordinaten, Umrechnen, Gültigkeit der Geometrien laut Oracle, Metadaten, Index, Schlüssel | fragt vor dem Schreiben; legt dann Tabellen `ORADEV_P10_…` mit Sequence, Trigger, Metadaten und Index an, lädt kleine Dateien und räumt alles wieder ab |
| `Phase11Check` | Export aus dem Speicher in jedes Format, mit GDAL zurückgelesen: Anzahl, Koordinatensystem, Felder, Werte, Koordinaten, Höhen, Umrechnen; Export aus Tabelle und Abfrage, auch nicht Festgeschriebenes; Kreis und Rechteck; dass der Export nichts festschreibt | fragt vor dem Schreiben; legt dann `ORADEV_P11_ORTE` und `ORADEV_P11_HOEHEN` mit Sequence und Trigger an, lädt kleine Dateien ohne festzuschreiben und räumt alles wieder ab |
| `Phase12Check` | Diagramm: Die Datenbank verdichtet 18 Vorgaben über 1000 erzeugte Zeilen (NULL, Dezimalstellen, Minus, Datum, Zeitpunkt, `BINARY_DOUBLE`), das Programm rechnet dieselben ganz geladen nach; Formen der Abfrage (Kommentar am Ende, `WITH`, Namen in Anführungszeichen, Spalten ohne Alias, gleichnamige Spalten); `ALL_OBJECTS` | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase13Check` | Histogramm: Die Datenbank zählt acht Verteilungen über 1000 erzeugte Zeilen (Dezimalstellen, Werte genau auf Klassengrenzen, Minus, NULL), das Programm zählt dieselben ganz geladen nach; `BINARY_DOUBLE`; Formen der Abfrage, sehr kleine und sehr große Werte, eine Spalte ohne Wert, gleichnamige Spalten; Streuung aus geladenen Zeilen; negative Summen für Balken und Kurve; `ALL_OBJECTS` | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase14Check` | Aufteilen: Die Datenbank verdichtet zwölf Kreuztabellen über 1000 erzeugte Zeilen (NULL in beiden Richtungen, Datum und Zahl als aufteilende Spalte, gekürzte Reihen, Minimum mit negativen Werten), das Programm rechnet dieselben ganz geladen nach; `BINARY_DOUBLE` als aufteilende Spalte; Formen der Abfrage, gleichnamige Spalten; Raum aus geladenen Zeilen; `ALL_OBJECTS` | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase15Check` | Cockpit: alle Abschnitte samt neuer Spalte TABELLE, Stichprobe gegen `*_INDEXES`; die Eisberg-Abfrage in allen Fassungen (alle Benutzer und eigene, mit und ohne Spatial), die größte Tabelle unabhängig nachgerechnet; die sechs Bilder mit echten Zahlen; der Verlauf | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase16Check` | Spaltenprofil an einer eigenen Tabelle mit Statistik: kleinster und größter Wert gegen `DBMS_STATS.CONVERT_RAW_VALUE`, geschätzte häufigste Werte; „Genau zählen" gegen eigene Abfragen je Spalte; Histogramm, Zeitabschnitte und häufigste Werte gegen die Zahl der Werte; Abbrechen; Pille in der Objektansicht; eine View | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` und sucht die Tabelle selbst, als zweite Angabe lässt sie sich nennen |
| `Phase17Check` | Schema-Profil des eigenen Schemas gegen `USER_TABLES`, `USER_TAB_STATISTICS` und `USER_TAB_COLUMNS`: Tabellen, Zeilen, Zustand und Sperre der Statistik, Spalten, NULL-Anteile nachgerechnet; welche Tabellen schwimmen, Klick ins Bild; das Skript für die Tabellen mit Handlungsbedarf (wird nicht ausgeführt); ein fremdes Schema | nichts; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase18Check` | Zeitstufen: Die Datenbank verdichtet alle neun Stufen für DATE mit und ohne Uhrzeit und TIMESTAMP über 1500 erzeugte Zeilen (Jahreswechsel mit KW 53 und KW 1), das Programm rechnet sie ganz geladen nach; sechs Kreuztabellen nach Quartal, Wochentag, Monat im Jahr, Woche, Tag und Stunde; sechs Diagramme mit kleinen Bildern (NULL, „Übrige", Mittelwert, mit Aufteilen) gegen den Speicher; Woche und Wochentag unter dem NLS-Gebiet AMERICA | nichts; stellt nur das NLS-Gebiet der eigenen Sitzung kurz um und zurück; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase19Check` | Kacheln von tile.openstreetmap.org (Bild, User-Agent, Ablauf aus den Antwortköpfen, bedingter Abruf); fünf Orte aus der Datenbank in 8307 über den Kacheln: Zahl der Abrufe, echte Karte, jeder Ort in seiner Kachel; dieselben Orte von Oracle nach 3857 (dieselben Kacheln, in Stufe 18 dieselbe Kachel je Ort) und nach 25832 (keine Kacheln). Braucht Internet; etwa 40 Abrufe in einen eigenen Zwischenspeicher im Temp-Ordner | nichts in der Datenbank; schreibt `docs/bilder/karte_kacheln.png`, wenn der Lauf im Projektordner startet; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase21Check` | Oracle Text im Schemabaum gegen CTX_DEMO: Zahlen des Knotens gegen eigene Abfragen; jeder Text-Index mit Übersicht, Wörtern, Wartend/Fehler, Bericht und Skript ohne Fehler, Wörter, Partitionen und Warteliste gegen das Dictionary, SYNC-Skript je Partition; Präferenzen, Section Groups, Stopplisten, Thesaurus, Index-Set, Extraktions-Policies; die Abfrage-Schnipsel mit CTX_DEMO; Hinweis zum Bindestrich; CTX_DEMO als fremdes Schema aus DB02 | nichts (SYNC und OPTIMIZE nur als Text); ohne Angabe nimmt der Lauf die Profile CTX_DEMO und DB02; legt `docs/bilder/text_index_woerter.png` ab |
| `Phase22Check` | Textsuche-Werkbank gegen CTX_DEMO: jedes Beispiel mit reiner Textbedingung gegen die erwartete Zahl und das eigene SQL des Beispiels; Treffer, Score, Ausschnitte, Markierungen, Wörter, Erklärbaum, Nachbarn und COUNT_HITS gegen `CTX_DEMO_DIENSTE`; Masken für CATSEARCH, MATCHES und JSON; die besonderen Datenquellen (Mehrspalten, Detail, eigener Datastore, BLOB, Verzeichnis, HTML, XML, Mehrsprachen, lokal partitioniert); das SQL fürs Worksheet nachgezählt; ein Index aus CTX_DEMO als fremder Index aus DB02 | nichts (CTX-Aufrufe als autonome Blöcke); ohne Angabe nimmt der Lauf die Profile CTX_DEMO und DB02; legt `docs/bilder/werkbank_suche.png` ab |
| `Phase23Check` | Cockpit „Oracle Text“ je Index gegen `CTX_USER_PENDING` + `$C`, `CTX_USER_INDEX_ERRORS`, `CTX_USER_INDEXES`, `USER_SEGMENTS`, Skripte je Partition; DB02 ohne Text-Indizes mit Hinweis; Facetten von LEUCHTTURM_IX gegen `CTX_DEMO_DIENSTE.FACETTEN` (Beispiele 45 und 46), Eingrenzen gegen `CONTAINS` mit SDATA; Karte „Hallig OR Warft“ gefärbt in der Reihenfolge der Scores | nichts; ohne Angabe nimmt der Lauf die Profile CTX_DEMO und DB02; legt `docs/bilder/werkbank_facetten.png` ab |
| `Phase24Check` | Bericht: ein Skript mit Umlauten, NULL, Datum, 250 Zeilen, einer breiten Abfrage, einem Fehler, `DBMS_OUTPUT`, einem absichtlichen PL/SQL-Fehler, Geometrie und CLOB; das Protokoll gegen das Skript, PDF (automatisch und hoch) und HTML geschrieben und gelesen; aus dem Grid die Auswahl und alle 450 Zeilen | nichts; am Ende ein ROLLBACK ohne Änderung; die Berichte bleiben in `build/phase24`; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase25Check` | Excel: ein Skript mit Ganzzahl, Dezimalzahl, 20 Stellen, 1,5E10, sehr kleiner Zahl, BINARY_DOUBLE unendlich und NaN, DATE mit und ohne Uhrzeit, TIMESTAMP mit Millisekunden, einem Datum von 1362, Umlauten und NULL, dazu 250 Zeilen, `USER_OBJECTS`, ein Fehler, `DBMS_OUTPUT`, Geometrie und CLOB; die Ausgabe als Mappe geschrieben und Zelle für Zelle gelesen; aus dem Grid alle 12 000 Zeilen (mehr als ein PDF fasst) | nichts; am Ende ein ROLLBACK ohne Änderung; die Mappen bleiben in `build/phase25` zum Öffnen in Excel; ohne Angabe nimmt der Lauf das Profil `DB02` |
| `Phase26Check` | Cockpit mit dem Lese-Benutzer `ORADEV_MON`: genau drei Systemrechte, CTXSYS-Sichten lesbar, Sperren unmöglich (ORA-01031); alle acht Abschnitte über die DBA-Sichten; „Oracle Text“ je Index gegen `CTX_PENDING` + `$C`, `CTX_INDEX_ERRORS`, `CTX_INDEXES`, `DBA_SEGMENTS`; SYNC/OPTIMIZE/Fehler für CTX_DEMO mit dem Profil des Besitzers; dieselben Zahlen wie das Cockpit von CTX_DEMO selbst; DB02 ohne Hinweis | nichts; braucht `db/oradev_mon/00_anlegen.sql` und das Profil „ORADEV_MON“; ohne Angabe nimmt der Lauf ORADEV_MON, CTX_DEMO und DB02; legt `docs/bilder/cockpit_oracle_text.png` ab |
| `Phase28Check` | Klassifikation, Clustering und Entitäten gegen CTX_DEMO samt Nachtrag: Policies und Fremdschlüssel (`81` neu ausführen); Objektansicht beider Policies gegen die CTX_USER_EXTRACT-Sichten, Probe mit und ohne Umschrift gegen `CTX_DEMO_LERNEN.ENTITAETEN`, Skript gegen `83`; Werkbank auf MELDUNG_IX: KATEGORIE.NAME als Anzeigespalte gegen einen JOIN, Entitäten der ersten zehn Treffer gegen das Paket, beste Kategorie gegen MATCHES im SQL, Blasen gegen CLUSTER_GRUPPE, Klick gegen CLUSTER_DOK, SQL im Worksheet nachgezählt; übrige Text-Indizes ohne Gruppen; KLASSE_SVM_IX mit „Modell“, KLASSE_REGEL_IX mit „Regel“ | nichts (EXTRACT, FILTER und MARKUP als autonome Blöcke); ohne Angabe nimmt der Lauf das Profil CTX_DEMO; legt `docs/bilder/policy_probe.png`, `werkbank_entitaeten.png` und `werkbank_gruppen.png` ab |
| `Phase30Check` | Claude-Info des eigenen Schemas (mit Bodies) gegen `USER_TABLES`, `USER_TAB_COLS`, `USER_SEQUENCES`, `USER_VIEWS`, `USER_CONSTRAINTS`, `USER_TRIGGERS`, Packages, `SESSION_PRIVS`, `USER_SDO_GEOM_METADATA` und `CTX_USER_INDEXES`; DDL je Tabelle ohne Speicherangaben, `DBMS_METADATA` danach wieder im Ausgangszustand; Schätzung gegen die geschriebene Größe; Hinweise auf weitreichende Rechte, Quota auf SYSTEM/SYSAUX, NLS und Systemnamen genau dann, wenn die Datenbank sie hergibt; ein fremdes Schema | nichts; schreibt PDF, Markdown und alle Zeiten je Abfrage (`Zeiten <SCHEMA>.txt`) nach `build/phase30`; ohne Angabe nimmt der Lauf das Profil `DB02`, als zweite Angabe ein fremdes Schema |
| `Phase31Check` | Zweimal gelesen ohne Änderungen (eigenes und fremdes Schema); jede Tabelle aus `USER_TABLES` und jede PL/SQL-Einheit mit Prüfsumme im Schnappschuss; ein gezielt verfälschter Schnappschuss ergibt genau die eingebauten Änderungen, mit Abschnitt, Marke und Kurzfassung; GRANT-Skript: vorbelegt genau die fehlenden Projektrechte (gegen `SESSION_PRIVS`), „vorhanden“ genau bei `USER_SYS_PRIVS` | nichts – `SESSION_PRIVS` vorher und nachher gleich; schreibt Info mit Vergleich, Kurzfassung, GRANT-Skripte und Schnappschüsse nach `build/phase31`; Profil wie `Phase30Check` |
| `Phase34Check` | die Rollen aus `db/rollen`: Inhalt Soll gegen Ist; je Rolle ein Wegwerf-Benutzer, der nur diese Rolle hat und damit arbeitet (Tabelle, räumlicher Index und GeoRaster; ORDX samt Java-Engine; Präferenz, Text-Index mit `SYNC EVERY`, `CONTAINS`); in einer eigenen Prozedur gilt die Rolle nicht, ein direktes Recht schon; ohne Rolle keine Anmeldung (ORA-01045) | braucht ein DBA-Profil (SYSTEM oder SYSDBA); fragt vor dem Schreiben; legt dann `ORADEV_P34_MD`, `ORADEV_P34_ORD` und `ORADEV_P34_CTX` an und entfernt sie wieder |
| `Phase35Check` | Der Wizard legt zwei Benutzer an: „Alles“ mit eigenem Tablespace (Tablespaces, Quota, Rollen, System- und Paketrechte Soll gegen Ist; als Benutzer Tabelle und eigene Prozedur mit `CTX_DDL`) und „Nur lesen“ auf CTX_DEMO (liest, sperrt und ändert nichts); „Wie ein vorhandener Benutzer“ für alle eigenen Benutzer gelesen; Historie ohne lesbare Passwörter | braucht ein DBA-Profil; fragt vor dem Schreiben; legt dann `ORADEV_P35_A`, `ORADEV_P35_B`, den Tablespace `ORADEV_P35_DATA` und bei Bedarf das Oracle-Profil `ORADEV_APP` an und entfernt alles wieder; legt `docs/bilder/benutzer_wizard.png` ab |
| `Phase36Check` | Ein Benutzer von Anfang bis Ende: Wizard mit Tablespace und Directory, eine Datei als BFILE gelesen; Passwort selbst geändert und als DBA nach einer Sperre, das alte geht nicht mehr; Cockpit-Abschnitt „Benutzer“ als DBA und als er selbst; „Benutzer entfernen“ hält bei einer offenen Sitzung an, beendet sie auf Häkchen und räumt auf; für ORDX und ALDI nur die Vorschau | braucht ein DBA-Profil; fragt vor dem Schreiben; legt dann `ORADEV_P36`, den Tablespace `ORADEV_P36_DATA`, das Directory `ORADEV_P36_DATEIEN` und den Ordner `C:\OracleDaten\ORADEV_P36` an und entfernt alles wieder |
| `Phase37Check` | Der Wizard „Neuer Tablespace“ liest Dateien, Wachstum und Laufwerk (unabhängig nachgerechnet); ein Tablespace mit 10 MB samt Quota und Standard für einen Wegwerf-Benutzer, dessen neue Tabelle dort landet; zurücknehmen geht erst, wenn er ganz leer ist (auch eine leere Tabelle ohne Segment hält ihn), danach ist die Datei von der Platte; ein temporärer Bigfile-Tablespace; ein Ordner, den es nicht gibt, mit Erklärung zu ORA-01119 | braucht ein DBA-Profil; fragt vor dem Schreiben; legt dann `ORADEV_P37`, `ORADEV_P37_DATA` und `ORADEV_P37_TEMP` an und entfernt alles wieder |
| `Phase38Check` | Cockpit „Speicher“ gegen unabhängige Summen; für jeden vorhandenen Tablespace nur die Vorschau von „Platz zurückgeben“ und „Entfernen“, mit Zeiten; ein eigener: Grenze anheben, zweite Datei, füllen, erst ohne und dann mit geleertem Papierkorb kürzen, entfernen trotz leerer Tabelle, Text-Index, Fremdschlüssel und Index von außen; der Benutzer zieht mit seiner Quota um; ein temporärer, verkleinert und entfernt | braucht ein DBA-Profil; fragt vor dem Schreiben; legt dann `ORADEV_P38`, `ORADEV_P38_DATA` und `ORADEV_P38_TEMP` (zusammen unter 400 MB) an und entfernt alles wieder |
| `Phase39Check` | die acht lesenden Werkzeuge des MCP-Servers ohne Claude Desktop, mit dem gemerkten Passwort, gegen unabhängige Abfragen: Übersicht, ungültige Objekte, Spaltensuche; `schema_info` mit allen Kapiteln (Beispielzeilen liest er, zeigt sie aber nicht); `aenderungen` gegen einen eben erstellten Schnappschuss und gegen die letzte Claude-Info; jede Tabelle, View, PL/SQL-Einheit, Sequenz und jeder Index des Schemas (höchstens 60 je Gruppe); ein Synonym, ein fremdes Schema; `plan`, auch von einem DELETE, das danach nichts gelöscht hat; alle Abschnitte des Cockpits, mit `ORADEV_MON` auch über die DBA-Sichten; Oracle sperrt in der Nur-Lese-Transaktion wirklich (ORA-01456); keine offene Transaktion, Profile und Schnappschüsse unverändert; das gebaute Programm, falls vorhanden | nichts, auch keine Freigabe: Der Lauf arbeitet mit einer Kopie des Profils; ohne Angabe nimmt er das Profil `DB02` |
| `Phase40Check` | ein Skript geht durch das Werkzeug in den Eingang, die Statuszeile meldet es, ein Klick öffnet es; ohne Verbindung läuft es nicht, nach dem Verbinden auch nicht von selbst, auf Befehl mit dem richtigen Ergebnis; das gebaute Programm mit dem echten Eingang, wenn das Profil für Skripte freigegeben ist; Bild für diese README | nichts in der Datenbank; ein Skript im echten Eingang, das der Lauf gleich wieder herausnimmt; Einstellungen und offene Worksheets bleiben. Nimmt das gemerkte Passwort, ohne Angabe das Profil `DB02` |

**In der Datenbank** – der Prüflauf des Übungsschemas, als CTX_DEMO im Worksheet:

| Aufruf | Prüft | Prüfungen |
|---|---|---|
| `SELECT * FROM TABLE(ctx_demo_pruefung.lauf)` | Text-Indizes gültig und ohne Fehler beim Indizieren, Präferenzen, Section Groups, Stopplisten, Thesaurus, Index-Set, Dienste-Paket, geladene Dateien; jedes der 152 Beispiele aus `CTX_BEISPIEL` (auch Klassifikation, Clustering und Entitäten) gegen seine erwartete Trefferzahl | 174 |

---

## Aufbau

Alles liegt unter `com.dan.oradev`; Bezeichner sind englisch, Kommentare und Oberfläche deutsch.

| Paket | Inhalt |
|---|---|
| `app` | Hauptfenster, Befehle, Statuszeile, Startseite, Programmsymbol |
| `conn` | Profile, Verbindungsverwaltung, Passwort-Tresor, Schemabaum, Freigabe für Claude (`ClaudeShares`, `ClaudeShareDialog`) |
| `user` | Benutzer verwalten: Wizard „Neuer Benutzer“ (Lesen der Datenbank, Rechte und Vorlagen, Plan, Directory), „Passwort ändern“, „Benutzer entfernen“, Läufe Schritt für Schritt, Passwort-Erzeuger, Ordner mit Git-Prüfung, PDF |
| `space` | Tablespaces: Wizard „Neuer Tablespace“ (Lesen der Datenbank, Plan mit Dateien und Anweisungen, Lauf), das Laufwerk und sein Bild; „Vergrößern“, „Platz zurückgeben“ mit dem Bild jeder Datei und „Entfernen“ mit Vorschau |
| `dock` | Zonen mit verschiebbaren Reitern |
| `sql` | Ausführung auf einem Faden je Sitzung, Skriptzerlegung, Ergebnis, Fehler, Bindevariablen, Ausführungsplan (`ExplainPlan`) |
| `editor`, `grid`, `sheet` | Editor mit Hervorhebung, Ergebnis-Grid mit Datenbalken, Worksheets, Ausgabe, Historie |
| `meta` | Katalogabfragen und Objektansichten |
| `profile` | Spaltenprofil: Abfragen auf Statistik und zum Zählen, Lesen der Antworten (Grenzen aus `LOW_VALUE`/`HIGH_VALUE`, Histogramme), Ansicht mit Liste und Bild; Schema-Profil: Abfrage je Schema, Skript `DBMS_STATS`, Bojenfeld, Ansicht und ihre Verwaltung |
| `geo`, `map`, `spatial` | Lesen von `SDO_GEOMETRY`, Karte mit Ebenen für Geometrien und Raster, Werkzeuge |
| `tiles` | Kachelhintergrund: Kachelrechnung, Quelle mit Vorlage und User-Agent, Zwischenspeicher auf der Platte, Abruf im Hintergrund, Dialog der Adresse |
| `chart` | Vorschlag aus den Spalten, Zeitstufen, Rechenkern mit Kreuztabelle und kleinen Bildern, Klassen des Histogramms, verdichtende und zählende Abfrage, die elf Darstellungen um FStyle-Komponenten, Raster der kleinen Bilder, Diagramm-Ansicht, Kopplung an die Grids |
| `gdal` | GDAL-Installationen finden und prüfen, Umgebung je Lauf, Prozesslauf mit Fortschritt, JSON-Leser |
| `raster` | Datei-Auskunft, TIFF-Kopf, SQL für GeoRaster, Plan und Ausführung eines Imports, Werkzeugkasten; Zellen lesen aus GeoRaster und TIFF, Farbverlauf und Schummerung |
| `vector` | Datei-Auskunft für Vektordateien, GeoJSON-Leser, Geometrien als `SDO_GEOMETRY`, Felder und Zieltabelle, SQL, Plan und Ausführung eines Imports; GeoJSON- und CSV-Schreiber, Formate, Quellen, Plan und Ausführung eines Exports; Werkzeugkasten |
| `ps` | PowerShell-Prozess, Sitzung, Konsole, Skripte, Brücke |
| `snip` | Schnipsel: Bibliothek, Ansicht, Auswahl an der Schreibmarke |
| `text` | Oracle Text im Schemabaum: Katalogabfragen und Skripte (`TextCatalog`), Daten der Objektansichten, Hinweise zu Abfragen, Extraktions-Policies mit Probe und Umschrift |
| `text.bench` | Textsuche-Werkbank: Indizes und Masken, SQL und autonome Blöcke, Beispiele, Operator-Leiste, Facetten, Verweise über Fremdschlüssel, Kategorien, Gruppen aus dem Clustering |
| `plan`, `dba` | Plan-Graph, Cockpit mit Bildern und Verlauf; Lesen mit Rückfall auf die eigenen Sichten ohne Oberfläche (`CockpitReader`) |
| `report` | Protokoll der Läufe, Bericht aus Protokoll oder Ergebnis, Listing eines Worksheets oder PowerShell-Skripts, eigener PDF-Schreiber (Standardschriften, WinAnsi, Lesezeichen), Setzen mit Umbruch und Spaltengruppen, HTML-Bericht, eigener Excel-Schreiber (.xlsx), Export-Dialog |
| `info` | Claude-Info: Abfragen mit Marken, Leser (fehlertolerant, abbrechbar), Modell mit erkanntem Autoinkrement, Aufbau samt Hinweisen und Namensmustern, Markdown-Schreiber, verlustfreier PDF-Setzer, Dialog mit Schätzung und Vergleichsauswahl; Schnappschuss und Vergleich (`InfoSnapshot`, `InfoDelta`); GRANT-Skript mit Dialog (`GrantScript`, `GrantDialog`) |
| `mcp` | MCP-Server für Claude Desktop: Protokollkern in zwei Fassungen, neun Werkzeuge, Sitzungen freigegebener Verbindungen in Nur-Lese-Transaktionen, Eingang für Skripte (`ScriptInbox`), Mitschrift, Erweiterung `.mcpb`, Dialog „Claude-Anbindung …“ |
| `store` | Ablageorte und Einstellungen |

**PowerShell-Sitzung:** ein dauerhafter Prozess mit einem kleinen Startskript. Aufträge und Antworten gehen
zeilenweise und Base64-kodiert über die Standardkanäle; die Zeichenkodierung der Konsole spielt deshalb keine Rolle.
Ein Abbruch stoppt den laufenden Auftrag in der Sitzung; reagiert sie nach drei Sekunden nicht, wird der Prozess
beendet und neu gestartet.

**GDAL:** läuft als eigener Prozess, nie als Bibliothek im Programm. Ein Absturz von GDAL trifft nur den Lauf. Das
Programm steuert die klassischen Programme (`gdalinfo -json`, `gdal_translate`, `gdalwarp`, `ogr2ogr`), die es in
jedem Stand gibt. Die Auskunft über Vektordateien (`ogrinfo -json`) gibt es erst ab GDAL 3.7.

**Grundsatz:** Das Programm führt nichts Veränderndes aus, das du nicht selbst ausgelöst hast. Werkzeuge, Cockpit
und Schnipsel, die etwas ändern, erzeugen Text; PowerShell-Rezepte dieser Art tragen `-WhatIf`.

---

## Grenzen

- **Karte:** Geometrien verschiedener Koordinatensysteme werden nicht am Bildschirm umgerechnet; dafür gibt es das
  Werkzeug „Umrechnen". Gemessen wird auf der Kugel.
- **Kachelhintergrund:** nur unter Länge/Breite und Web-Mercator (3857); unter UTM und anderen ebenen Systemen gibt
  es keine Kacheln (dort hilft „Umrechnen" nach 8307). Nur Rasterkacheln im Web-Mercator-Raster (`{z}/{x}/{y}`), keine
  Vektorkacheln, kein WMS. Ohne Netz zeigt die Karte nur, was schon im Zwischenspeicher liegt; Gebiete vorab
  herunterladen gibt es nicht, weil die Nutzungsregeln von OpenStreetMap es verbieten. Jenseits von 85° Breite zeichnet
  die Karte nicht. Die Karte zoomt stufenlos, die Kacheln in Stufen: Zwischen zwei Stufen sind sie etwas vergrößert
  oder verkleinert.
- **Raster auf der Karte:** Raster werden nicht am Bildschirm umgerechnet: Ein GeoRaster in einem anderen
  Koordinatensystem als die Karte wird nicht dargestellt (Dateien rechnet GDAL um). Jedes Raster liegt
  achsparallel in seiner Ausdehnung; ein gedrehtes, nicht entzerrtes läge schief. Der Farbverlauf spannt sich
  über den Wertebereich der Übersicht, einzelne Ausreißer in voller Auflösung können darüber hinausgehen. Dateien
  haben keine Pyramiden: Für Übersichten liest das Programm jede n-te Zelle, ohne zu mitteln. Den Verweis einer
  GeoRaster-Zelle auf ihre Rasterdatentabelle holt das Programm mit einem kurzen Weg zur Datenbank je Zeile, weil
  der Treiber die Attribute ohne `xdb6.jar` nicht hergibt.
- **Raster laden:** Der Import über die Sitzung hält die
  Datei in der Datenbank im Speicher und liest kein BigTIFF; `SDO_GEOR.importFrom` führt Oracle ab Version 23 als
  abgekündigt. Beim Weg über den GDAL-Treiber steht das Passwort für die Dauer des Laufs in der Befehlszeile des
  Prozesses, und ein Passwort mit `/`, `@`, Komma, Anführungszeichen oder Leerraum kann der Treiber nicht trennen.
  Eine Tabelle, deren Raster verschiedene SRID haben, bekommt keinen räumlichen Index auf der Ausdehnung.
- **Vektordateien laden:** Der Weg über die Sitzung liest Zahlen aus GeoJSON: Ganzzahlen jenseits von 2^53
  verlieren dabei Stellen. Bögen kommen als Linienzüge an. Geometrien mit Höhen in einem System für Länge/Breite
  (SRID 8307, 4326) speichert Oracle, hält sie bei der Gültigkeitsprüfung aber für falsch (ORA-13029); der Plan
  weist darauf hin, „Höhen weglassen" vermeidet es. „GDAL direkt" hängt nur an Tabellen mit ganzzahlig erklärtem
  Schlüssel an; die Tabellen aus „Tabelle anlegen" haben `ID NUMBER` und wachsen über die Sitzung. Den Spatial-Index gibt es nur als Skript. Beim Weg „GDAL direkt" steht das Passwort für die Dauer des Laufs in der
  Befehlszeile des Prozesses, ein Passwort mit `/`, `@`, `:`, Anführungszeichen oder Leerraum kann der Treiber
  nicht trennen, und Typen und Namen der Spalten einer neuen Tabelle wählt GDAL. „Datei ansehen" zeigt höchstens
  20 000 Objekte und hält sie im Speicher.
- **Vektordateien exportieren:** nur über die Sitzung, nicht mit GDAL unmittelbar aus der Datenbank. Aus dem
  Speicher gehen nur die geladenen Zeilen, und von einem `CLOB` liegt dort nur der Anfang: Die Spalte bleibt dann
  weg; „Abfrage des Ergebnisses" liest beides ganz. Aufgelöste Bögen und Kreise tragen keine Höhen. CSV rechnet
  nicht um. Bei einem Shapefile bleiben fremde Begleitdateien gleichen Namens (etwa `.qix`) liegen, wenn eine
  vorhandene Datei ersetzt wird. Wie KML und GPX die Felder benennen, bestimmt GDAL (`NAME` wird der Name des
  Objekts, übrige Felder stehen bei GPX als Erweiterung). Ein SRID, das keine EPSG-Nummer ist, kennt GDAL nicht;
  nur 8307 übersetzt das Programm (nach 4326).
- **Diagramm:** Die Ansicht zeigt ein Ergebnis zur Zeit. Prisma, Kreis und Eisberg haben keinen Bereich unter
  null. Verdichtet oder zählt die Datenbank, läuft die Abfrage des Ergebnisses noch einmal (für ein Histogramm
  zweimal); lehnt Oracle die umhüllte Abfrage ab (etwa bei zwei Spalten gleichen Namens), gelten die geladenen
  Zeilen. Zum Verdichten dient die aktive Verbindung. Ein Klick auf eine Kategorie wählt nur Zeilen, die das Grid
  schon geladen hat. Die Streuung zeigt nur geladene Zeilen, höchstens 5000. Die Klassen eines Histogramms sind
  gleich breit; eine logarithmische Teilung gibt es nicht. Bei `BINARY_FLOAT` und `BINARY_DOUBLE` rechnet die
  Datenbank binär: Ein Wert genau auf einer Klassengrenze kann dort in der Nachbarklasse landen. Das Bild ist ein
  PNG; als Vektorgrafik lässt sich das Diagramm nicht speichern. „Aufteilen" kennt eine zweite Spalte, kleine
  Bilder eine dritte; mehr Richtungen gibt es nicht. Den Vorschlag macht das Programm ohne „Aufteilen" und ohne
  kleine Bilder; diese Spalten wählt man selbst. Kleine Bilder gibt es höchstens neun, nicht für Streuung,
  Histogramm, Gelände und Raum; Prisma und Kreis haben keinen gemeinsamen Maßstab. Die Kalenderwoche ist immer die
  ISO-Woche, der Wochentag beginnt am Montag; andere Zählweisen gibt es nicht. Ein Zyklus (Monat im Jahr,
  Wochentag) wird beim Aufteilen gekürzt wie jedes Datum: Von sieben Wochentagen zeigen Balken die letzten sechs.
  Radar und Blasen haben keinen Bereich unter null: Das Radar legt seine Mitte dann auf eine
  runde Zahl unter dem kleinsten Wert, Blasen gibt es nur für Werte über null. Prisma und Eisberg malen sich im Bild, wie sie gerade stehen.
- **PowerShell:** keine Rückfragen (`Read-Host` meldet einen Fehler). Es läuft der Text des Editors, nicht die
  Datei: `$PSScriptRoot` ist leer, das Profil wird nicht geladen. Programme, die auf Eingaben warten, hängen bis zum
  Abbruch; `$null |` davor hilft. Windows PowerShell 5.1 ist vorgesehen, aber nicht geprüft.
- **Plan:** Für Abfragen auf Dictionary-Sichten verlangt Oracle Rechte auf die Tabellen dahinter (ORA-01039);
  ein Hinweis in der Ausgabe erklärt es.
- **Cockpit:** nur lesend; ohne DBA-Rechte bleiben Sperren und teure Anweisungen leer, und „Oracle Text“ zeigt nur
  die eigenen Text-Indizes. Fehlt `ORADEV_MON` nur das Leserecht auf die CTXSYS-Sichten, sagt das die Zeile unter den
  Pillen.
- **Neuer Benutzer:** legt nur Benutzer der PDB an, keine gemeinsamen (`C##`). DDL lässt sich nicht zurückrollen;
  „Wieder entfernen" gibt es nur im selben Lauf und nur, solange der Benutzer keine Objekte hat. „Nur lesen" gilt für
  die Tabellen und Views, die es beim Anlegen gibt; Views auf Tabellen Dritter, die ihr Besitzer nicht weitergeben darf,
  bleiben aus. „Benutzer entfernen" sichert nichts; das macht bei Bedarf vorher `expdp`. Ein ungespeichertes Worksheet liegt unter `sheets` im Wortlaut, auch mit einem Passwort darin.
- **Neuer Tablespace:** kennt Blockgröße, Extents und Segmentverwaltung nur in der Vorgabe von Oracle; Verschlüsselung und
  Undo-Tablespaces legt er nicht an. „Wie weit die anderen Dateien noch wachsen dürfen" zählt nur die Dateien der
  angemeldeten PDB, nicht die des CDB-Root und anderer PDBs. Ein Netzlaufwerk (`\\rechner\freigabe`) zeigt er nicht.
- **MCP-Server:** braucht Claude Desktop auf diesem Rechner. Er zeigt, was die Anmeldung sehen darf; DDL fremder Schemata braucht
  SELECT_CATALOG_ROLE. Beim einzelnen Objekt (`objekt`) fehlen im eigenen Schema Trigger und Indizes, die ein anderer Benutzer an
  deine Tabellen gehängt hat; Oracle Text und GeoRaster beschreibt es nur über Indizes und DDL, ausführlich stehen sie in den Kapiteln
  `text` und `spatial` von `schema_info`. Listen von `objekte` enden bei 500 Zeilen. SQL führt der Server nicht aus.
- **Tablespaces verwalten:** Objekte, die am Ende einer Datei im Weg liegen, nennt „Platz zurückgeben", zieht sie aber nicht um.
  Dateien verschieben, Offline und Nur-Lesen gibt es nicht. Den Undo-Tablespace verkleinert und entfernt das Programm nicht.
  Liegen die Dateien eines Tablespace auf mehreren Laufwerken, zählt das Cockpit sein Wachstum zu dem der ersten.
- **Oracle Text:** `CTX_ENTITY.EXTRACT` kennt nur Englisch; deutsche Funde gibt es nur über eigene Regeln, und nach
  ä, ö, ü, ß oder ° verschluckt EXTRACT den folgenden Leerraum – darum die Umschrift, in der auch die Regeln stehen
  müssen. Eine Koordinate direkt vor dem Satzpunkt und Monatsnamen im Datum finden die Regeln von CTX_DEMO nicht.
  Extraktions-Policies zeigt der Baum nur im eigenen Schema; Oracle hat für sie nur die `CTX_USER_…`-Sichten.
  Clustering-Ergebnisse erkennt die Werkbank an ihren Spalten, im Schema der Tabelle: Mindestens 90 % der
  Dokumentnummern müssen Schlüssel der Tabelle sein, jede Gruppe muss in der Gruppentabelle stehen, und die Tabelle
  darf höchstens doppelt so viele Zeilen haben, wie das Ergebnis Dokumente nennt. Die Wörter einer Beschreibung
  stehen nicht in jedem Dokument der Gruppe; bei Sammelgruppen markiert die Vorschau darum oft nichts. Training und
  Clustering gibt es nur als Skript. Erklären zeigt bei einem lokal partitionierten Index den Baum für eine Partition
  (die des gewählten Treffers). `INPATH` und `HASPATH` markiert `CTX_DOC` nicht; die Vorschau markiert dann mit
  `WITHIN` des letzten Elements oder nur die Wörter. Facetten gibt es nur für SDATA-Abschnitte mit Namen.
- **Datenbalken:** Der Maßstab gilt für die geladenen Zeilen; nach „Alle laden" kann sich die Länge eines Balkens
  ändern. Ob eine Spalte ein Schlüssel ist, schließt das Programm aus ihrem Namen.
- **Spaltenprofil:** Die Statistik ist so alt wie ihr letzter Lauf; Oracle hält bei Text nur den Anfang des
  kleinsten und größten Werts fest, bei Zeitpunkten zeigt das Profil keine Bruchteile von Sekunden. Geschätzte
  häufigste Werte gibt es nur aus Häufigkeits-, Top- und Hybrid-Histogrammen. „Genau zählen" liest die ganze
  Tabelle oder View und zählt je Spalte die verschiedenen Werte; bei großen Tabellen dauert das. `LONG`-Spalten
  zählt es nicht, LOBs und Objekttypen nur auf NULL. Es läuft auf der Sitzung der Verbindung, hinter dem, was dort
  gerade läuft; „Abbrechen" hält die laufende Anweisung dieser Sitzung an.
- **Schema-Profil:** zeigt, was die Statistik weiß. „Veraltet" meldet Oracle erst, wenn es die Änderungen an einer
  Tabelle verbucht hat, also mit Verzögerung. Es zeigt nur Tabellen, die der Benutzer in `ALL_TABLES` sieht; temporäre,
  verschachtelte, Tabellen von Indizes (auch `MDRT_…$`, `MDXT_…$`) und der Papierkorb fehlen. Das Bojenfeld rechnet
  jedes Bild auf dem Prozessor: höchstens 36 Bojen, 24 Bilder je Sekunde, und nur, solange es zu sehen ist.
- **Oberfläche:** Bei schmalem Fenster rollt die Reiterleiste links, statt umzubrechen.
- **`Steuerhaus.jar`** in `lib` ist eine Kopie und muss nach Änderungen an Steuerhaus von Hand erneuert werden.
