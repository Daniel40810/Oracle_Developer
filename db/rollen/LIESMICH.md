# Rollen DB_MDSYS, DB_ORDSYS, DB_CTXSYS

Phase 34 von Oracle_Developer. Drei Rollen für eigene Benutzer, die mit Oracle Spatial, Oracle Multimedia
und Oracle Text arbeiten. Oracles eigene Konten MDSYS, ORDSYS und CTXSYS bleiben unberührt. Jede Rolle
enthält `CREATE SESSION` und das, was ihr Thema braucht: keine ANY-Rechte, keine Quote, nichts weitergebbar.

| Rolle | Rechte | wofür |
|---|---|---|
| `DB_MDSYS` | `CREATE SESSION` | anmelden |
| | `CREATE TABLE`, `CREATE SEQUENCE` | Tabellen mit `SDO_GEOMETRY`; der räumliche Index legt eigene Tabellen und eine Sequence an |
| | `CREATE TRIGGER` | GeoRaster für das Schema einschalten (`SDO_GEOR_ADMIN.enableGeoRaster`) |
| `DB_ORDSYS` | `CREATE SESSION` | anmelden |
| | `EXECUTE` auf zehn ORDX-Pakete und die Java-Klasse `com/dan/ordx/db/OrdxDb`, `SELECT` auf `ORDX_FORMATE` | die Ersatz-Engine aus dem Projekt ORD_DEMO; die Typen und Pakete von ORDSYS selbst darf ohnehin jeder benutzen |
| `DB_CTXSYS` | `CREATE SESSION` | anmelden |
| | Oracles Rolle `CTXAPP` | Präferenzen, Section Groups, Stopplisten; `CTX_DDL` und die übrigen Pakete |
| | `CREATE JOB` | Text-Index mit `SYNC (EVERY …)` |
| | `EXECUTE` auf CTX-Pakete, die weder PUBLIC noch CTXAPP aufrufen darf | das Skript prüft alle acht und ergänzt nur, was fehlt |

## Einrichten

Als DBA in der PDB (SYSTEM oder SYS in PDBORCL), im Worksheet von Oracle_Developer:

1. `00_pruefung.sql` – liest nur: Sind die Namen frei, was darf PUBLIC schon, ist ORDX da?
2. `10_rollen.sql` – legt die Rollen an und füllt sie. Beliebig oft ausführbar; kommt ORDX später dazu,
   einfach noch einmal laufen lassen.
3. `90_kontrolle.sql` – Soll gegen Ist; in der Spalte STAND soll überall „ok“ stehen.
4. `Phase34Check` in NetBeans (Umschalt+F6) – probiert jede Rolle mit einem Wegwerf-Benutzer aus und räumt
   wieder auf.

Einem Benutzer geben: `GRANT db_mdsys TO name;` – ab Phase 35 übernimmt das der Wizard.

## Gut zu wissen

- **Rollen gelten nicht in eigenen Packages und Prozeduren** (Definer-Rechte). Wer dort `CTX_DDL` oder ORDX
  aufruft, braucht das Recht zusätzlich direkt, etwa `GRANT EXECUTE ON ctxsys.ctx_ddl TO name;`.
- **Kein Speicherplatz:** Eine Quote lässt sich nicht über eine Rolle vergeben. Der Benutzer braucht sie selbst,
  sonst endet das erste `INSERT` mit ORA-01950.
- **`DB_ORDSYS` und `DB_CTXSYS` enthalten kein `CREATE TABLE`.** Allgemeine Rechte wie `CREATE TABLE`, `CREATE VIEW`
  oder `CREATE PROCEDURE` bekommt der Benutzer direkt.
- **Anmelden hängt an der Rolle:** Hat ein Benutzer `CREATE SESSION` nur über diese Rollen, kann er sich nicht mehr
  anmelden (ORA-01045), wenn die letzte entzogen wird oder keine Standardrolle mehr ist.
- Wer die Rollen anlegt (SYSTEM oder SYS), bekommt sie von Oracle automatisch selbst, mit ADMIN OPTION.

## Entfernen

`99_abbauen.sql` zeigt zuerst, wer die Rollen hat und ob ihm danach eine Anmeldung bleibt; `DROP ROLE` steht
darunter auskommentiert.
