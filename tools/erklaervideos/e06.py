"""E06 „Karte und Spatial“ – das Drehbuch."""
from helfer import *
B=Buch('e06'); F=B.F
t0=B.anfang('E06','Karte und Spatial','Auf die Karte  ·  Im Umkreis  ·  Puffer')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]; F.zeigersicht=[]
BAUM=(480,440,1.6); KARTE=(1100,480,1.4); KIEL=(1097,535,1.75); ENDE=(1024,466,1.5); KASTEN=(591,512,1.3); MENUE=(620,330,1.35); LINKS=(480,520,1.4)
# ---- 1 Auf die Karte
t=t0-.1; F.kapitel(t0,'Auf die Karte'); e=F.sprich(t,'s10'); F.kamera(t+.3,1.1,*BAUM); F.heb(t+1.4,t+3.6,[6,426,286,28],1,.45)
t=e+.4; e=F.sprich(t,'s11'); F.zeigersicht.append((t-.5,t+3.1)); F.mz.append((t-.8,t-.7,(420,560))); B.klicke(t+.9,'tabelle',.9,.12); B.klicke(t+2.2,'zeigen',.7,.15); F.platte(t+3.0,'karte',fade=.35); F.kamera(t+2.9,1.0,*GANZ)
t=max(e,t+4.0)+.5; e=F.sprich(t,'s12'); F.zeigersicht.append((t-.3,t+5.0)); F.mz.append((t-.6,t-.4,(1100,600))); z=B.zug('breiter',t+.6,1.2,danach='breit'); B.klicke(z+1.5,'hintergrund',.9,.2); F.platte(z+1.9,'osm',fade=.7)
# ---- 2 Im Umkreis
t=max(e,z+3.1)+.7; F.kapitel(t,'Im Umkreis'); e=F.sprich(t,'s20'); F.kamera(t-.3,1.1,*KIEL); F.zeigersicht.append((t+1.8,t+4.9)); F.mz.append((t+1.6,t+1.7,(1200,640))); B.klicke(t+3.9,'ort',1.0,.2); F.platte(t+4.6,'gewaehlt',fade=.25)
t=max(e,t+5.0)+.6; e=F.sprich(t,'s21'); F.kamera(t-.4,1.0,*MENUE); F.zeigersicht.append((t+.1,t+3.0)); F.mz.append((t-.1,t,(860,380))); B.klicke(t+.9,'spatial',.7,.12); B.klicke(t+2.2,'im_umkreis',.8,.3); F.platte(t+3.0,'werkzeug',fade=.2); F.kamera(t+2.6,1.0,*KASTEN); z=F.reihe(t+3.7,'meter',6,danach='eingestellt')
t=max(e,z)+.6; e=F.sprich(t,'s22',x=1060); F.heb(t+.4,e+.2,'vorschau',2,.45); F.zeigersicht.append((e-.2,e+1.6)); F.mz.append((e-.4,e-.3,(420,640))); B.klicke(e+.8,'umkreis',.8,.2); F.platte(e+1.4,'treffer',fade=.4); F.kamera(e+1.2,1.0,*GANZ)
t=e+2.0; e=F.sprich(t,'s23',oben=True); F.heb(t+.3,t+2.7,[315,598,436,178],2,.45); F.kamera(t+2.6,1.0,*KIEL); F.heb(t+3.8,e+.4,[1032,396,46,114],4,.45)
# ---- 3 Puffer
t=e+1.0; F.kapitel(t,'Puffer'); e=F.sprich(t,'s30',x=1060); F.kamera(t-.4,1.0,*KASTEN); F.zeigersicht.append((t-.2,t+5.7)); F.mz.append((t-.4,t-.3,(420,420))); B.waehle('puffer',t+.6,t+1.4,t+1.8); z=F.reihe(t+3.0,'meter2',6); B.klicke(max(z,t+4.4)+.5,'puffern',.8,.2); u=max(z,t+4.4)+1.1; F.platte(u,'kreise',fade=.45); F.kamera(u-.2,1.0,*GANZ)
t=max(e,u+.9)+.5; e=F.sprich(t,'s31',oben=True); F.kamera(t-.3,1.1,*KARTE); F.zeigersicht.append((t-.1,t+4.6)); F.mz.append((t-.3,t-.2,(1250,620))); z=B.rolle('naeher1',t+.7); z=B.rolle('naeher2',z+.5,danach='nah'); F.kamera(z+.3,1.0,*ENDE)
p1=max(e,z+1.6)+1.5; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('Rechtsklick',),'legt eine Tabelle auf die Karte'),(('Spatial',),'enthält zehn Werkzeuge'),(('Mausrad',),'holt die Karte näher')],'E07  ·  PowerShell')
BESCHREIBUNG=dict(titel='Karte und Spatial',staffel='2 - Arbeiten',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Karte','Spatial','SDO_GEOMETRY','OpenStreetMap','Im Umkreis','SDO_WITHIN_DISTANCE','SDO_DISTANCE','Puffer','SDO_BUFFER','SRID 8307','Kiel'],
 kurz=['Das Video legt eine Tabelle mit Koordinaten auf die Karte und sucht alle Orte im Umkreis von 40 Kilometern um Kiel.','Danach zeichnet es um jeden Ort einen Kreis von fünf Kilometern und holt die Karte näher.'],
 schritte=['Im Baum eine Tabelle mit dem Zusatz „Geo“ mit der rechten Maustaste anklicken und „Auf Karte zeigen“ wählen.','Den Rand der Karte breiter ziehen und unter der Karte das Kästchen vor „Hintergrund: OpenStreetMap“ anklicken. Die Kacheln kommen aus dem Internet.','Einen Punkt auf der Karte anklicken, hier Kiel. Er ist jetzt der Bezug für die Werkzeuge.','Im Menü Spatial „Im Umkreis“ wählen und den Abstand in Metern eintragen, hier 40000.','Die Vorschau zeigt das SQL. „Ausführen“ startet es in einem neuen Worksheet, „Ins Worksheet“ legt es dort nur ab.','Das Ergebnis steht nach Abstand sortiert in der Tabelle und als eigene Ebene auf der Karte.','Im selben Kasten „Puffer“ wählen, 5000 eintragen und ausführen: Jeder Ort bekommt einen Kreis von fünf Kilometern.','Mit dem Mausrad die Karte vergrößern. Zwei Kreise schneiden sich, wenn die Orte weniger als zehn Kilometer auseinanderliegen.'],
 tasten=[('F7','Ergebnis auf der Karte'),('Alt+6','Spatial-Werkzeuge'),('Strg+M','Strecke oder Fläche messen')],
 siehe=['E02 Eine Abfrage, drei Ansichten','E05 Diagramme','E10 Raster und Vektor'],
 nachweise=[SCHLUSS[0],SCHLUSS[1].replace('zu den Leuchttürmen','zu den Orten'),OSM]+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
