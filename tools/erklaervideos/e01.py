"""E01 „Rundgang“ – das Drehbuch."""
from helfer import *
B=Buch('e01'); F=B.F
t0=B.anfang('E01','Rundgang','Verbinden  ·  Arbeiten  ·  Befehle  ·  Aussehen')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]
SEITE=(640,360,1.6); BAUM=(480,400,1.55); EDITOR=(745,350,1.5); PALETTE=(768,385,1.6)
# ---- 1 Verbinden
t=t0-.1; F.kapitel(t0,'Verbinden'); e=F.sprich(t,'s10'); F.kamera(t+.3,1.0,*SEITE); F.zeigersicht=[(F.zeigersicht[0][0],t+5.2)]; B.klicke(t+3.3,'karte',1.0,.35); F.kamera(t+4.2,1.0,*GANZ)
t=max(e,t+5.2)+.5; e=F.sprich(t,'s11'); F.kamera(t-.1,1.1,*BAUM); F.platte(t+.3,'bereit',fade=.4); F.heb(t+1.3,e+.4,[3,222,298,312],2,.45)
# ---- 2 Arbeiten
t=e+.9; F.kapitel(t,'Arbeiten'); e=F.sprich(t,'s20'); F.kamera(t-.4,1.1,*EDITOR); z=F.reihe(t+.2,'tippen',15); F.taste(z+.1,z+1.5,'Strg','Eingabe'); F.kamera(z+.7,1.0,*GANZ); F.platte(z+1.2,'ergebnis',fade=.3); F.heb(z+1.9,z+3.2,[317,595,456,92],2,.4)
t=max(e,z+3.3)+.6; e=F.sprich(t,'s30'); F.zeigersicht.append((t,t+8.2)); F.mz.append((t-.4,t-.2,(900,640))); z=B.zug('umziehen',t+1.5,1.6,danach='umgezogen')
t=max(e,z)+.7; e=F.sprich(t,'s31'); B.klicke(t+1.0,'vorn',.8,.25); F.platte(t+2.0,'geordnet',fade=.25)
# ---- 3 Befehle
t=max(e,t+2.4)+.9; F.kapitel(t,'Befehle'); e=F.sprich(t,'s40'); F.taste(t+.1,t+1.7,'Strg','K'); F.platte(t+1.0,'palette',fade=.2); F.kamera(t+1.6,1.0,*PALETTE); F.heb(t+3.3,e+.4,[960,196,98,356],2,.45)
t=e+.7; e=F.sprich(t,'s41'); z=F.reihe(t+.5,'suchen',4.5,danach='gefunden')
# ---- 4 Aussehen
t=max(e,z)+.8; F.kapitel(t,'Aussehen'); e=F.sprich(t,'s42'); F.taste(t+.1,t+1.3,'Eingabe'); F.platte(t+.9,'nautik',fade=.9); F.kamera(t+.9,1.2,*GANZ)
t=e+.9; e=F.sprich(t,'s43')
p1=e+1.5
ABSPANN=B.ende(p1,[(('Strg','K'),'findet jeden Befehl'),(('Strg','Eingabe'),'führt die Abfrage aus'),(('Strg','T'),'wechselt das Thema')],'E02  ·  Eine Abfrage, drei Ansichten')
BESCHREIBUNG=dict(titel='Rundgang',staffel='1 - Einstieg',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Rundgang','Verbindung','Startseite','Schemabaum','Worksheet','Ergebnis','Reiter','Dock','Historie','Befehlspalette','Thema','Labor','Nautik'],
 kurz=['Das Video zeigt den ersten Weg durch Oracle_Developer: anmelden, abfragen, die Fläche einrichten.','Dazu die Befehlspalette, die jeden Befehl findet, und das Thema Nautik.'],
 schritte=['Auf der Startseite die Karte der Verbindung anklicken. Ist kein Passwort gemerkt, fragt das Programm danach.','Links im Baum steht das Schema; eine Gruppe lädt ihren Inhalt erst beim Aufklappen.','Im Worksheet eine Abfrage schreiben und mit Strg+Eingabe ausführen. Das Ergebnis erscheint darunter.','Einen Reiter mit gedrückter Maustaste ziehen. Die Fläche, auf der er landet, leuchtet auf; am leeren rechten Rand entsteht ein neuer Bereich.','Strg+K öffnet die Befehlspalette. Ein paar Buchstaben eingeben und mit der Eingabetaste ausführen, zum Beispiel „nautik“.','Strg+T wechselt zwischen den Themen Labor und Nautik.'],
 tasten=[('Strg+Eingabe','Anweisung an der Schreibmarke ausführen'),('Strg+K','Befehlspalette'),('Strg+T','Thema wechseln'),('F8','Historie')],
 siehe=['E02 Eine Abfrage, drei Ansichten','E03 Tabellen verstehen','E04 Das Worksheet'],
 nachweise=SCHLUSS)
if __name__=='__main__': B.zeig(p1)
