"""E03 „Tabellen verstehen“ – das Drehbuch."""
from helfer import *
B=Buch('e03'); F=B.F
t0=B.anfang('E03','Tabellen verstehen','Öffnen  ·  Profil  ·  Überblick')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]
BAUM=(500,420,1.5); OBJEKT=(921,440,1.25); MEER=(925,372,1.7); LISTE=(925,452,1.35)
def doppel(t,n,d=.7,fade=.3,vor=True): B.klicke(t,n,d,fade,vor); F.kl.append(t+.2)
# ---- 1 Öffnen
t=t0-.1; F.kapitel(t0,'Öffnen'); e=F.sprich(t,'s10'); F.kamera(t+.2,1.0,*BAUM); F.zeigersicht=[(F.zeigersicht[0][0],t+5.9)]; doppel(t+1.5,'tabellen',.9); z=B.rolle('rollen',t+2.7,danach='gerollt'); doppel(z+.9,'oeffnen'); F.platte(z+1.9,'spalten',fade=.2)
t=max(e,z+1.5)+.4; e=F.sprich(t,'s11'); F.kamera(t-.2,1.1,*OBJEKT); F.heb(t+1.0,e+.5,[318,216,588,228],2,.45)
t=e+.8; e=F.sprich(t,'s12'); F.zeigersicht.append((t-.2,t+1.9)); F.mz.append((t-.4,t-.3,(640,470))); B.klicke(t+.9,'daten',.8,.3); F.platte(t+2.0,'zeilen',fade=.2)
# ---- 2 Profil
t=e+1.0; F.kapitel(t,'Profil'); e=F.sprich(t,'s20'); F.zeigersicht.append((t-.5,t+1.3)); F.mz.append((t-.8,t-.7,(640,470))); B.klicke(t+.4,'profil',.7,.3); F.platte(t+1.4,'geschaetzt',fade=.25)
F.heb(t+1.9,t+3.2,[566,283,110,158],1,.45); F.heb(t+3.2,t+4.2,[678,283,80,158],1,.45); F.heb(t+4.2,e+.4,[760,283,772,158],1,.45)
t=e+.9; e=F.sprich(t,'s21'); F.zeigersicht.append((t+1.2,t+4.4)); F.mz.append((t+.9,t+1.0,(640,520))); B.klicke(t+2.7,'zaehlen',.9,.3); F.platte(t+3.6,'gezaehlt',fade=.5)
t=max(e,t+4.6)+.5; e=F.sprich(t,'s22',oben=True); F.zeigersicht.append((t+.1,t+2.0)); F.mz.append((t-.2,t-.1,(560,520))); B.klicke(t+1.0,'baujahr',.8,.3); F.platte(t+1.7,'jahre',fade=.5); F.heb(t+3.6,e+.4,[1230,540,166,102],2,.45)
t=e+.9; e=F.sprich(t,'s23',oben=True); F.zeigersicht.append((t,t+1.9)); F.mz.append((t-.3,t-.2,(700,520))); B.klicke(t+.9,'meer',.7,.3); F.platte(t+1.6,'meere',fade=.5)
# ---- 3 Überblick
t=max(e,t+3.2)+.9; F.kapitel(t,'Überblick'); e=F.sprich(t,'s30'); F.kamera(t-.4,1.0,*GANZ); F.zeigersicht.append((t+.1,t+3.6)); F.mz.append((t-.2,t-.1,(620,420))); B.klicke(t+1.2,'ansicht',.9,.12); B.klicke(t+2.6,'schema',.8,.35); F.platte(t+3.4,'ueberblick',fade=.3)
t=max(e,t+3.6)+.4; e=F.sprich(t,'s31'); F.kamera(t-.2,1.2,*MEER); z=F.reihe(t+.1,'wasser',30)
t=max(e+.3,z-.3); e=F.sprich(t,'s32'); F.kamera(t,1.0,*LISTE); F.zeigersicht.append((t+.2,t+2.2)); F.mz.append((t-.1,t,(960,560))); B.klicke(t+1.3,'boje',.9,.25)
hin=max(e,t+4.2)+2.3
for i in range(180):
    if t+1.9+i/30<hin+.1: F.pl.append((t+1.9+i/30,'wasser2',i+1,.25 if i==0 else 0))
F.heb(t+2.4,t+4.0,'zeile',2,.4)
t=hin-1.5; e=F.sprich(t,'s33'); F.zeigersicht.append((t+.2,hin+1.0)); F.mz.append((t-.1,t,(960,560))); doppel(hin,'hinein',.9,vor=False); F.platte(hin+1.0,'nah',fade=.3); F.kamera(hin+.6,1.1,*OBJEKT)
p1=max(e,hin+1.2)+2.0; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('Doppelklick',),'öffnet eine Tabelle im Baum'),(('Profil',),'beschreibt jede Spalte'),(('Ansicht',),'enthält das Schema-Profil')],'E04  ·  Das Worksheet')
BESCHREIBUNG=dict(titel='Tabellen verstehen',staffel='1 - Einstieg',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Tabelle','Schemabaum','Objektansicht','Spalten','Daten','Profil','Spaltenprofil','Statistik','Histogramm','NULL','Schema-Profil','Bojenfeld','DBMS_STATS'],
 kurz=['Das Video öffnet eine Tabelle aus dem Baum und liest aus ihrem Profil, was in den Spalten steckt.','Danach zeigt das Schema-Profil alle Tabellen auf einmal, als Bojen auf dem Meer und als Liste.'],
 schritte=['Im Baum „Tabellen“ mit einem Doppelklick aufklappen und eine Tabelle mit einem Doppelklick öffnen, hier LEUCHTTURM.','„Spalten“ nennt Namen, Typ und Länge, „Daten“ zeigt die Zeilen.','„Profil“ wählen: je Spalte die Zahl verschiedener Werte, der Anteil NULL, der kleinste und der größte Wert. Diese Angaben kommen aus der Optimizer-Statistik.','„Genau zählen“ liest die Tabelle selbst und ersetzt die Schätzungen.','Eine Spalte anklicken: Darunter erscheint ihr Bild, bei Zahlen ein Histogramm, bei wenigen Werten die häufigsten.','Im Menü Ansicht „Schema-Profil“ wählen. Jede Boje ist eine Tabelle: Der Tiefgang zeigt die Zeilen, die Farbe den Anteil leerer Felder, das Licht den Stand der Statistik.','Eine Boje anklicken wählt ihre Zeile in der Liste; ein Doppelklick auf die Zeile öffnet das Profil dieser Tabelle.'],
 tasten=[('Doppelklick','Tabelle im Baum öffnen, Profil aus der Liste öffnen'),('Strg+K','Befehlspalette, dort „Schema-Profil“ eingeben')],
 siehe=['E01 Rundgang','E02 Eine Abfrage, drei Ansichten','E04 Das Worksheet'],
 nachweise=SCHLUSS)
if __name__=='__main__': B.zeig(p1)
