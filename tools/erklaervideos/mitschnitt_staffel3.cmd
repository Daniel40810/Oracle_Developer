@echo off
rem Oracle_Developer: dritter Mitschnitt, fuer die Folgen E08 Berichte und Claude-Info, E09 Plan-Graph und Cockpit, E10 Raster und Vektor.
rem Aufruf: Doppelklick genuegt. Ablauf wie in mitschnitt.cmd: Oracle_Developer startet, verbindet sich mit CTX_DEMO, der Rest laeuft von selbst.
rem Danach verbindet es sich mit dem Profil fuer ORADEV_MON (nur fuer das Cockpit); ist kein Passwort gemerkt, fragt es danach.
rem Ergebnis: tools\erklaervideos\daten\mitschnitt_staffel3.jsonl, daten\mitschnitt_staffel3_mon.jsonl (Cockpit) und die Kacheln
rem           aus daten\kacheln_staffel3.txt. Die frueheren Mitschnitte bleiben, wie sie sind.
rem Gelesen wird auch hier nur, mit einer Ausnahme: Fuer fuenf Ausfuehrungsplaene schreibt Oracle den Plan in die Plantabelle der Sitzung
rem (EXPLAIN PLAN); das Programm loescht ihn gleich wieder. Die DDL fuer die Claude-Info liest es mit DBMS_METADATA.
rem Rechnername und Windows-Benutzer stehen nicht in den Dateien, der Text teurer Anweisungen fremder Schemata auch nicht.
rem Namen von Schemata, Tablespaces und Objekten aus dem Cockpit stehen darin.
call "%~dp0mitschnitt.cmd" staffel3
