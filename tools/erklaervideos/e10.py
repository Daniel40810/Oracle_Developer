"""E10 „Raster und Vektor“ – das Drehbuch."""
from helfer import *
B=Buch('e10'); F=B.F
t0=B.anfang('E10','Raster und Vektor','Tabelle als Kartendatei  ·  Datei auf der Karte  ·  Satellitenbild')
F.platte(0,'start'); F.mz=[(-2,-1,(1000,420))]
LEISTE=(1080,260,1.5); FORM=(600,350,1.7); PLAN=(1080,430,1.5); KARTE=(1056,512,1.6); LINKS=(620,430,1.6)
# ---- 1 Export
t=t0-.1; F.kapitel(t0,'Export'); e=F.sprich(t,'s10'); F.kamera(t+.1,1.0,*LEISTE); B.klicke(t+1.5,'vektor',1.0,.25); F.kamera(t+1.9,1.0,*FORM); B.klicke(t+3.1,'export',.8,.2); F.platte(t+3.5,'leer',fade=.2); F.heb(t+3.9,t+4.8,'quelle',3,.45); F.heb(t+4.8,e+.4,'format',3,.45)
t=e+.6; F.platte(t-.2,'bereit',fade=.3); F.kamera(t-.1,1.0,*PLAN); e=F.sprich(t+.2,'s11'); F.heb(t+.7,t+2.3,'plan',2,.4); B.klicke(t+3.0,'los',.8,.2); F.platte(t+3.6,'geschrieben',fade=.3); F.heb(t+4.0,e+.7,[742,592,372,18],3,.45)
# ---- 2 Import
t=e+1.2; F.kapitel(t,'Import'); F.kamera(t-.5,1.0,*FORM); e=F.sprich(t,'s20'); B.klicke(t+1.0,'import',.9,.2); F.platte(t+1.4,'import_leer',fade=.15); F.platte(t+2.0,'gelesen',fade=.3); F.heb(t+2.7,t+3.9,'notiz',3,.45); F.kamera(t+3.6,1.0,*(1000,330,1.55)); F.heb(t+4.4,e+.6,[776,262,520,104],3,.4)
t=e+1.0; e=F.sprich(t,'s21'); F.kamera(t-.4,1.0,*(1080,560,1.5)); B.klicke(t+.8,'ansehen',.8,.2); F.platte(t+1.4,'karte',fade=.45); F.kamera(t+1.6,1.2,*KARTE)
t=e+.8; e=F.sprich(t,'s22'); F.kamera(t-.2,1.1,*(620,560,1.75)); F.heb(t+1.2,t+3.2,[492,646,136,38],3,.45); F.heb(t+3.2,e+.5,[776,646,76,38],3,.45)
# ---- 3 Satellitenbild
t=e+1.0; F.kapitel(t,'Satellitenbild'); e=F.sprich(t,'s30'); F.kamera(t-.4,1.0,*(900,260,1.45)); B.klicke(t+1.2,'raster',.9,.2); F.platte(t+1.6,'raster_leer',fade=.2); F.platte(t+2.3,'raster_gelesen',fade=.3); F.kamera(t+1.8,1.0,*FORM); F.heb(t+3.0,e+.4,'raster_notiz',3,.45)
t=e+.8; e=F.sprich(t,'s31'); F.kamera(t-.4,1.0,*(760,500,1.35)); B.klicke(t+1.0,'aufkarte',.8,.2); F.platte(t+1.7,'everest',fade=.45); F.kamera(t+2.0,1.2,*KARTE)
t=e+1.0; e=F.sprich(t,'s32'); z=B.rolle('weiter1',t+.6); z=B.rolle('weiter2',z+.1,sprung=.25); z=B.rolle('weiter3',z+.1,sprung=.25,danach='umgebung')
p1=max(e,z)+1.4; F.kamera(p1-.8,.9,*GANZ)
ABSPANN=B.ende(p1,[(('Export',),'macht aus einer Tabelle eine Kartendatei'),(('Datei ansehen',),'zeigt sie, ohne sie zu laden'),(('Datei auf Karte',),'legt ein Bild auf die Karte')],'E11  ·  Benutzer verwalten')
BESCHREIBUNG=dict(titel='Raster und Vektor',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Vektor','Raster','GeoPackage','GeoJSON','Shapefile','GDAL','ogr2ogr','Export','Import','GeoTIFF','Satellitenbild','Landsat','Mount Everest','EPSG:32645','OpenStreetMap'],
 kurz=['Das Video schreibt eine Tabelle mit Koordinaten in ein GeoPackage und liest die Datei wieder ein, zuerst nur zum Ansehen auf der Karte.','Danach legt es ein Satellitenbild vom Mount Everest auf dieselbe Karte.'],
 schritte=['Mit dem Knopf „Vektor“ das Werkzeug öffnen und „Export“ wählen.','Quelle, Tabelle, Format und Zieldatei festlegen. GeoPackage und die meisten anderen Formate schreibt GDAL; GeoJSON und CSV gehen auch ohne.','Rechts steht der Plan mit allen Schritten. „Exportieren“ führt ihn aus.','Unter „Import“ eine Datei wählen. Das Programm nennt Zahl der Objekte, Felder und Koordinatensystem und schlägt einen Tabellennamen vor.','„Datei ansehen“ legt sie auf die Karte und ihre Felder ins Ergebnis, ohne sie zu laden.','„Tabelle anlegen“ legt das Skript ins Worksheet. Nach F5 dort liest der Knopf mit dem Pfeil die Ziele neu, und „Laden“ fügt die Zeilen ein.','Mit dem Knopf „Raster“ eine Bilddatei wählen. „Datei auf Karte“ zeigt sie; hat die Karte ein anderes Koordinatensystem, rechnet GDAL das Bild um.','Mit dem Mausrad die Karte verkleinern oder vergrößern.'],
 tasten=[('Strg+Umschalt+G','Vektor-Werkzeuge'),('Strg+Umschalt+R','Raster-Werkzeuge'),('F7','Ergebnis auf der Karte')],
 siehe=['E05 Diagramme','E06 Karte und Spatial','E11 Benutzer verwalten'],
 nachweise=[SCHLUSS[0],SCHLUSS[1].replace('zu den Leuchttürmen','zu den Orten'),OSM,'Satellitenbild: Landsat 7, 30.10.2000, U.S. Geological Survey, gemeinfrei; Ausschnitt aus den Beispieldaten von geoutils.','GDAL 3.8.4 lief beim Dreh in einer Testumgebung. Der Hintergrund „OpenStreetMap“ ist schon eingeschaltet, wenn die Karte erscheint.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
