# ORADEV_MON – Lese-Benutzer für das Cockpit

Phase 26 von Oracle_Developer. Mit einem gewöhnlichen Benutzer (DB02, CTX_DEMO) zeigt das Cockpit nur,
was dieser Benutzer selbst sehen darf – im Abschnitt „Oracle Text“ nur die eigenen Text-Indizes. Mit
ORADEV_MON liest es über die DBA-Sichten: alle Sitzungen, Sperren, Tablespaces, Segmente, ungültigen
Objekte, teuren Anweisungen und die Text-Indizes aller Schemata (ohne Oracles eigene).

ORADEV_MON liest nur. Er hat keine Quote, kein Schreibrecht und keine Rolle.

| Recht | wofür |
|---|---|
| `CREATE SESSION` | anmelden |
| `SELECT ANY DICTIONARY` | `DBA_…`- und `V$…`-Sichten (alle Abschnitte des Cockpits) |
| `READ ANY TABLE` | wartende Zeilen in den `$C`-Tabellen fremder Text-Indizes zählen; anders als `SELECT ANY TABLE` ohne Sperren |
| `READ` auf `CTXSYS.CTX_INDEXES`, `CTX_PENDING`, `CTX_INDEX_ERRORS` | Zustand, Pflege, Dokumente, Wartend und Fehler der Text-Indizes; diese Sichten sieht sonst nur CTXSYS |

## Einrichten

1. In `00_anlegen.sql` den Platzhalter `<<PASSWORT>>` ersetzen.
2. Das Skript als DBA in der PDB hinter DB02 ausführen (z. B. als SYSTEM, im Worksheet von
   Oracle_Developer oder im SQL Developer). Die Kontrolle am Ende zeigt drei Systemrechte und drei
   Objektrechte.
3. In Oracle_Developer ein Verbindungsprofil **„ORADEV_MON“** anlegen: gleicher Rechner, Port und
   Dienst wie DB02, Benutzer `ORADEV_MON`, Rolle „Standard“.

## Was das Cockpit damit zeigt

- „Oracle Text“ hat vorn die Spalte BESITZER; die Zeile unter den Pillen sagt „über die DBA-Sichten“.
- SYNC, OPTIMIZE und „Fehler ansehen“ für einen fremden Index: ORADEV_MON darf den Index nicht
  pflegen (das dürfen nur sein Besitzer und CTXSYS). Gibt es ein Profil mit dem Benutzer des
  Besitzers (z. B. CTX_DEMO), öffnet das Skript in einem Worksheet dieses Profils; sonst im Worksheet
  der aktuellen Verbindung mit dem Hinweis, als wer es auszuführen ist.
- Fehlt nur das Leserecht auf die CTXSYS-Sichten, zeigt der Abschnitt die eigenen Indizes und sagt,
  was fehlt.

## Entfernen

`99_abbauen.sql` als DBA (Kommentarzeichen entfernen), danach das Profil löschen.
