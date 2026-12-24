"""E05 „Diagramme“ – das Drehbuch."""
from helfer import *
B=Buch('e05'); F=B.F
t0=B.anfang('E05','Diagramme','Vorschlag  ·  Arten  ·  Zeit  ·  Streuung')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]; F.zeigersicht=[]
EDITOR=(745,330,1.65); DIAG=(1160,480,1.3); BUEHNE=(1209,560,1.6); BEIDE=(925,480,1.2)
def lauf(t): F.taste(t-.9,t+.6,'Strg','Eingabe')
# ---- 1 Vorschlag
t=t0-.1; F.kapitel(t0,'Vorschlag'); e=F.sprich(t,'s10'); F.kamera(t+.2,1.0,*EDITOR); z=F.reihe(t+.7,'orte',9); lauf(t+3.9); F.platte(t+4.0,'orte_ergebnis',fade=.3); F.kamera(t+3.7,1.0,*GANZ)
t=max(e,t+4.6)+.5; e=F.sprich(t,'s11',oben=True); F.taste(t+.1,t+1.5,'F6'); F.platte(t+1.0,'orte_diagramm',fade=.4); F.kamera(t+1.6,1.1,*DIAG); F.heb(t+4.4,e+.4,[934,352,102,384],1,.45)
# ---- 2 Arten
t=e+.9; F.kapitel(t,'Arten'); e=F.sprich(t,'s20',x=470); F.zeigersicht.append((t+.1,t+6.4)); F.mz.append((t-.2,t-.1,(1300,560))); B.klicke(t+2.5,'kreis',.9,.35); F.platte(t+3.0,'kreis_ruhig',fade=.5); B.klicke(t+4.7,'eisberg',.7,.35); F.platte(t+5.2,'eisberg_ruhig',fade=.5); F.kamera(t+5.6,1.4,*BUEHNE)
# ---- 3 Zeit
t=max(e,t+7.6)+.9; F.kapitel(t,'Zeit'); e=F.sprich(t,'s30',x=480); F.kamera(t-.4,1.0,*BEIDE); z=F.reihe(t-.1,'wind',14); lauf(t+2.2); F.platte(t+2.3,'wind_vorschlag',fade=.35); F.kamera(t+2.4,1.0,*DIAG)
F.zeigersicht.append((t+2.6,t+12.9)); F.mz.append((t+2.4,t+2.5,(1300,560))); B.klicke(t+3.8,'kurve',.8,.35); B.waehle('zeit',t+5.3,t+6.1,t+6.5)
u=max(e,t+7.0)+.2; e=F.sprich(u,'s31',x=495); B.waehle('tag',u+.7,u+1.4,u+1.8); B.waehle('maximum',u+2.9,u+3.7,u+4.1); F.platte(u+4.6,'wind_ruhig',fade=.4)
F.zeigersicht[-1]=(F.zeigersicht[-1][0],u+4.7)
t=max(e,u+5.0)+.1; e=F.sprich(t,'s32',oben=True); F.kamera(t-.3,1.0,*BUEHNE); F.heb(t+.9,e+.5,[1222,575,100,178],1,.45)
# ---- 4 Streuung
t=e+1.1; F.kapitel(t,'Streuung'); e=F.sprich(t,'s40',x=470); F.kamera(t-.4,1.0,*BEIDE); z=F.reihe(t-.1,'tuerme',14); lauf(t+1.9); F.platte(t+2.0,'tuerme_vorschlag',fade=.35)
t=max(e,t+3.6)+.5; e=F.sprich(t,'s41',oben=True); F.kamera(t-.3,1.0,*DIAG); F.zeigersicht.append((t-.2,t+2.0)); F.mz.append((t-.4,t-.3,(1330,520))); B.klicke(t+.9,'streuung',.8,.35); F.platte(t+1.4,'streuung_ruhig',fade=.5)
t=e+.7; e=F.sprich(t,'s42',oben=True); F.kamera(t-.4,1.0,*BEIDE); F.zeigersicht.append((t+.1,t+2.6)); F.mz.append((t-.1,t,(1200,600))); B.klicke(t+1.6,'aeltester',.9,.25); F.platte(t+2.4,'gewaehlt',fade=.3); F.heb(t+2.9,e+1.1,'zeile',2,.45)
p1=max(e,t+4.2)+1.6; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('F6',),'macht aus dem Ergebnis ein Diagramm'),(('Vorschlag',),'stellt den ersten Entwurf wieder her'),(('Klick',),'wählt die Zeile in der Tabelle')],'E06  ·  Karte und Spatial')
BESCHREIBUNG=dict(titel='Diagramme',staffel='2 - Arbeiten',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Diagramm','Balken','Kreis','Eisberg','Kurve','Streuung','Kategorie','Zeitstufe','Verdichtung','Maximum','Trendlinie','Vorschlag'],
 kurz=['Das Video macht aus drei Abfragen Diagramme: Balken aus gezählten Zeilen, eine Kurve über die Zeit und eine Streuung aus zwei Zahlen.','Es zeigt, wann der Vorschlag des Programms passt und wie du ihn änderst.'],
 schritte=['Eine Abfrage ausführen und F6 drücken. Das Programm schlägt Art, Kategorie und Verdichtung vor; ohne Zahlenspalte zählt es die Zeilen.','Oben die Art wechseln: Balken, Kurve, Prisma, Kreis, Eisberg, Streuung, Histogramm, Radar, Blasen, Gelände oder Raum.','Für Werte über die Zeit „Kurve“ wählen und als Kategorie die Datumsspalte nehmen, hier AUSGABE.','Daneben die Zeitstufe wählen, hier „je Tag“, und die Verdichtung, hier „Maximum“.','Bei zwei Zahlenspalten „Streuung“ wählen. „Gruppe“ färbt die Punkte; bis vier Gruppen bekommt jede ihre Trendlinie.','Einen Punkt oder Balken anklicken: Die Tabelle wählt die Zeilen, die dazugehören.','„Vorschlag“ stellt den ersten Entwurf wieder her, „Bild“ speichert das Diagramm.'],
 tasten=[('F6','Ergebnis als Diagramm'),('Strg+Umschalt+D','Diagramm-Ansicht öffnen')],
 siehe=['E02 Eine Abfrage, drei Ansichten','E04 Das Worksheet','E06 Karte und Spatial'],
 nachweise=[SCHLUSS[0],SCHLUSS[1].replace('zu den Leuchttürmen','zu Orten, Leuchttürmen und Seewetter')]+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
