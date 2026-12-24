"""E02 „Eine Abfrage, drei Ansichten“ – das Drehbuch."""
from helfer import *
B=Buch('e02'); F=B.F
t0=B.anfang('E02','Eine Abfrage, drei Ansichten','Abfragen  ·  Diagramm  ·  Karte  ·  Zusammenspiel')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]
EDITOR=(745,330,1.65); TABELLE=(745,660,1.65); RECHTS=(1010,445,1.3); KARTE=(1060,560,1.55); NAH=(1100,520,1.7)
HOEHEN=[545,628,72,168]; GEO=[812,593,246,172]
# ---- 1 Abfragen
t=t0-.1; F.kapitel(t0,'Abfragen'); e=F.sprich(t,'s10'); F.kamera(t+.3,1.0,*EDITOR); z=F.reihe(t+.9,'tippen',11); F.zeigersicht=[(F.zeigersicht[0][0],t+.8)]
t=max(e,z)+.4; e=F.sprich(t,'s11'); F.taste(t+.1,t+1.7,'Strg','Eingabe'); F.kamera(t+1.0,1.0,*GANZ); F.platte(t+1.5,'ergebnis',fade=.3)
t=max(e,t+2.2)+.6; e=F.sprich(t,'s12'); F.kamera(t-.1,1.1,*TABELLE); F.heb(t+1.7,e+.3,HOEHEN,2,.45)
# ---- 2 Diagramm
t=e+.8; F.kapitel(t,'Diagramm'); e=F.sprich(t,'s20',x=560); F.taste(t+.1,t+1.6,'F6'); F.kamera(t-.2,1.0,*GANZ); F.platte(t+1.1,'diagramm',fade=.35); F.kamera(t+1.9,1.1,*RECHTS)
t=max(e,t+4)+.7; e=F.sprich(t,'s21'); F.kamera(t-.4,.9,*GANZ); F.zeigersicht.append((t-.3,t+7.4)); F.mz.append((t-.6,t-.4,(900,420)))
z=B.zug('umziehen',t+1.2,1.6,danach='umgezogen'); z=B.zug('breiter',z+1.2,1.2,danach='breit')
# ---- 3 Karte
t=max(e,z)+1.1; F.kapitel(t,'Karte'); e=F.sprich(t,'s30',oben=True); F.taste(t+.1,t+1.6,'F7'); F.platte(t+1.1,'karte',fade=.35); F.kamera(t+1.8,1.1,*RECHTS); F.heb(t+3.1,e+.3,GEO,2,.45)
t=max(e,t+4)+.7; e=F.sprich(t,'s31',x=480); F.kamera(t-.6,1.0,*KARTE); F.zeigersicht.append((t-.2,t+2.6)); F.mz.append((t-.5,t-.3,(980,700))); B.klicke(t+.9,'hintergrund',.8,.2); F.platte(t+1.4,'osm',fade=.7)
# ---- 4 Zusammenspiel
t=max(e,t+4.2)+.9; F.kapitel(t,'Zusammenspiel'); e=F.sprich(t,'s40',oben=True); F.kamera(t-.3,1.1,*GANZ); F.zeigersicht.append((t+.6,t+3.4)); F.mz.append((t+.3,t+.5,(560,560))); B.klicke(t+2.0,'balken',.9,.25); F.platte(t+2.9,'gewaehlt',fade=.3); F.heb(t+3.6,t+4.7,'zeile',2,.4); F.heb(t+4.8,e+1.0,'ort',7,.4)
t=e+1.6; e=F.sprich(t,'s41',oben=True); F.zeigersicht.append((t+.6,t+4.0)); F.mz.append((t+.3,t+.5,(1330,600))); B.klicke(t+2.4,'punkt',.9,.25); F.platte(t+3.7,'angeklickt',fade=.3); F.heb(t+4.2,t+5.1,'zeile2',2,.4); F.heb(t+5.2,e+.9,'saeule2',2,.4)
t=e+1.5; e=F.sprich(t,'s42'); F.kamera(t-.4,1.0,*NAH); F.zeigersicht.append((t+.2,t+4.4)); F.mz.append((t,t+.1,(1380,560))); z=B.rolle('naeher',t+1.0,danach='nah')
p1=max(e,z)+1.7; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('F6',),'zeigt das Ergebnis als Diagramm'),(('F7',),'zeigt es auf der Karte'),(('Klick',),'wählt in allen drei Ansichten')],'E03  ·  Tabellen verstehen')
BESCHREIBUNG=dict(titel='Eine Abfrage, drei Ansichten',staffel='1 - Einstieg',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Worksheet','SELECT','Ergebnis','Datenbalken','Diagramm','Karte','SDO_GEOMETRY','OpenStreetMap','Dock','Auswahl','Leuchtturm'],
 kurz=['Das Video führt eine Abfrage aus und zeigt ihr Ergebnis nebeneinander als Tabelle, als Diagramm und auf der Karte.','Ein Klick in einer der drei Ansichten wählt dieselbe Zeile auch in den beiden anderen.'],
 schritte=['Im Worksheet eine Abfrage schreiben, die einen Namen, eine Zahl und eine Spalte vom Typ SDO_GEOMETRY liefert.','Mit Strg+Eingabe ausführen. Das Ergebnis erscheint unten; Balken in den Zahlenspalten zeigen die Größe der Werte.','F6 drücken: Das Ergebnis erscheint als Diagramm. Die Art und die Spalten schlägt das Programm vor, beides lässt sich ändern.','Den Reiter „Diagramm“ mit gedrückter Maustaste nach links ziehen und den Rand des Bereichs verschieben, bis alles Platz hat.','F7 drücken: Dieselben Zeilen erscheinen auf der Karte.','Unter der Karte das Kästchen vor „Hintergrund: OpenStreetMap“ anklicken. Die Kacheln kommen aus dem Internet; der Regler daneben dunkelt sie ab.','Einen Balken, eine Zeile oder einen Punkt anklicken: Die beiden anderen Ansichten wählen dasselbe.','Mit dem Mausrad die Karte vergrößern oder verkleinern.'],
 tasten=[('Strg+Eingabe','Anweisung an der Schreibmarke ausführen'),('F6','Ergebnis als Diagramm'),('F7','Ergebnis auf der Karte')],
 siehe=['E01 Rundgang','E03 Tabellen verstehen','E05 Diagramme','E06 Karte und Spatial'],
 nachweise=SCHLUSS[:2]+[OSM]+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
