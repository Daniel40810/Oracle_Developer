"""E07 „PowerShell“ – das Drehbuch."""
from helfer import *
B=Buch('e07'); F=B.F
t0=B.anfang('E07','PowerShell','Abfragen  ·  Auswerten  ·  Werte übergeben  ·  Konsole')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]; F.zeigersicht=[]
EDITOR=(745,330,1.65); UNTEN=(745,640,1.6); BEIDE=(925,470,1.22); LEISTE=(560,330,1.5); KONSOLE=(745,660,1.6)
# ---- 1 Abfragen
t=t0-.1; F.kapitel(t0,'Abfragen'); e=F.sprich(t,'s10'); F.kamera(t+.2,1.0,*LEISTE); F.zeigersicht.append((t0-.6,t+3.0)); B.klicke(t+2.0,'neu',1.0,.2); F.platte(t+2.8,'skript',fade=.2)
t=max(e,t+3.2)+.4; e=F.sprich(t,'s11'); F.kamera(t-.3,1.0,*EDITOR); z=F.reihe(t+.3,'abfrage',9)
# ---- 2 Auswerten
t=max(e,z)+.8; F.kapitel(t,'Auswerten'); e=F.sprich(t,'s20'); z=F.reihe(t+.2,'auswerten',12)
t=max(e,z)+.6; e=F.sprich(t,'s21'); F.taste(t+.1,t+1.5,'F5'); F.platte(t+1.2,'gelaufen',fade=.3); F.kamera(t+.9,1.1,*BEIDE); F.heb(t+2.3,t+3.7,[386,356,260,18],2,.45); F.kamera(t+3.5,1.0,*UNTEN); F.heb(t+4.3,e+.6,[315,598,350,84],2,.45)
t=e+1.0; e=F.sprich(t,'s22',x=570); F.taste(t+.3,t+1.8,'F6'); F.kamera(t-.2,1.0,*GANZ); F.platte(t+1.4,'diagramm',fade=.4); F.kamera(t+2.0,1.1,1200,500,1.45)
# ---- 3 Werte übergeben
t=max(e,t+4.4)+.9; F.kapitel(t,'Werte übergeben'); e=F.sprich(t,'s30'); F.kamera(t-.5,1.0,*EDITOR); F.pl.append((t-.35,'binden',1,.35)); z=F.reihe(t+.1,'binden',9); F.heb(t+4.6,e+.6,[376,202,420,17],2,.4)
t=max(e,z)+1.0; F.taste(t-.5,t+.9,'F5'); F.platte(t+.6,'gebunden',fade=.3); F.kamera(t+.3,1.0,*KONSOLE); e=F.sprich(t+.8,'s31',oben=True); F.heb(t+2.0,e+.5,[318,664,240,68],2,.45)
# ---- 4 Konsole
t=e+1.0; F.kapitel(t,'Konsole'); e=F.sprich(t,'s40',oben=True); z=F.reihe(t+.8,'zaehlen',9); F.taste(z+.1,z+1.3,'Eingabe'); F.platte(z+.6,'zaehlen_fertig',fade=.15)
t=max(e,z+1.6)+.6; e=F.sprich(t,'s41',oben=True); z=F.reihe(t+.1,'fehler',20); F.taste(z+.1,z+1.3,'Eingabe'); F.platte(z+.6,'fehler_fertig',fade=.15); F.heb(z+1.1,max(e,z+2.8)+.3,[318,698,420,18],2,.45)
p1=max(e,z+2.8)+1.2; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('sql',),'fragt die Datenbank und liefert Objekte'),(('Out-OraGrid',),'legt Objekte in die Tabelle'),(('-Bind',),'übergibt Werte getrennt vom Text')],'E08  ·  Berichte und Claude-Info')
BESCHREIBUNG=dict(titel='PowerShell',staffel='2 - Arbeiten',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['PowerShell','sql','Invoke-OraSql','Out-OraGrid','Bindevariable','Group-Object','Measure-Object','Konsole','try','catch','ORA-00904'],
 kurz=['Das Video holt Zeilen aus der Datenbank in ein PowerShell-Skript, wertet sie dort aus und legt das Ergebnis zurück in die Tabelle.','Danach übergibt es Werte über Bindevariablen und fängt in der Konsole einen SQL-Fehler auf.'],
 schritte=['Mit dem Knopf „PS-Skript“ ein neues Skript öffnen.','Mit sql \'SELECT …\' eine Abfrage ausführen und einer Variablen zuweisen. Jede Zeile ist ein Objekt mit einer Eigenschaft je Spalte.','Die Objekte mit den üblichen Befehlen auswerten, hier Group-Object und Measure-Object.','Das Ergebnis mit | Out-OraGrid \'Titel\' in die Ergebnisfläche legen. F5 führt das Skript aus, F6 macht daraus ein Diagramm.','Werte mit -Bind übergeben: im SQL :meer und :hoehe schreiben und dahinter @{ meer = \'Ostsee\'; hoehe = 35 }.','In der Konsole unten weiterarbeiten: Sie teilt sich die Sitzung und damit die Variablen mit dem Skript.','Einen SQL-Fehler mit try { … } catch { … } abfangen; $_ enthält die Meldung der Datenbank.'],
 tasten=[('F5','Skript oder Auswahl ausführen'),('Strg+Eingabe','Zeile ausführen'),('Strg+Umschalt+P','neues PowerShell-Skript'),('Strg+Umschalt+E','Ergebnis als $ergebnis nach PowerShell'),('Alt+7','Konsole')],
 siehe=['E04 Das Worksheet','E05 Diagramme','E08 Berichte und Claude-Info'],
 nachweise=SCHLUSS[:2]+['PowerShell 7.4 lief beim Dreh in einer Testumgebung; der Pfad C:\\Users\\Daniel in der Eingabezeile ist ein Beispiel.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
