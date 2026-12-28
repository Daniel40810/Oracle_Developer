"""E09 „Plan-Graph und Cockpit“ – das Drehbuch."""
from helfer import *
B=Buch('e09'); F=B.F
t0=B.anfang('E09','Plan-Graph und Cockpit','Ausführungsplan  ·  Kreuzprodukt  ·  Lage der Datenbank')
F.platte(0,'start'); F.mz=[(-2,-1,(700,430))]; F.zeigersicht=[]
EDITOR=(560,320,1.7); GRAPH=(1130,450,1.62); LINKS=(560,512,1.4); COCKPIT=(925,430,1.28)
oben=lambda *n:[min(F.orte[k][0] for k in n),min(F.orte[k][1] for k in n),max(F.orte[k][0]+F.orte[k][2] for k in n)-min(F.orte[k][0] for k in n),max(F.orte[k][1]+F.orte[k][3] for k in n)-min(F.orte[k][1] for k in n)]
# ---- 1 Ausführungsplan
t=t0-.1; F.kapitel(t0,'Ausführungsplan'); e=F.sprich(t,'s10'); F.kamera(t+.1,1.0,*EDITOR); F.taste(t+.3,t+1.8,'F10'); F.platte(t+1.4,'plan',fade=.3); F.kamera(t+1.6,1.2,*GRAPH)
t=e+.7; F.kamera(t-.3,1.0,*(1130,505,1.5)); e=F.sprich(t,'s11'); F.heb(t+2.0,t+3.35,oben('region4','region5'),6,.5); F.heb(t+3.35,t+4.1,'region3',6,.5); F.heb(t+4.1,t+4.85,'region2',6,.5); F.heb(t+4.85,e+.5,'region1',6,.5)
t=e+.9; e=F.sprich(t,'s12'); F.kamera(t-.2,1.1,*(1080,560,2.3)); F.heb(t+.9,e+.4,[F.orte['region4'][0],F.orte['region4'][1],14,132],4,.45)
# ---- 2 Kreuzprodukt
t=e+1.0; F.kapitel(t,'Kreuzprodukt'); F.kamera(t-.4,1.0,*EDITOR); F.pl.append((t-.2,'kreuz',1,.35)); z=F.reihe(t+.1,'kreuz',13); F.taste(z+.1,z+1.4,'Strg','Eingabe'); F.platte(z+.6,'falsch',fade=.25); F.kamera(z+.5,1.0,*LINKS); t=z+.9; e=F.sprich(t,'s20',x=1470); F.heb(t+2.4,e+.3,[320,571,316,150],3,.45)
t=e+.6; F.taste(t-.1,t+1.2,'F10'); F.platte(t+.5,'warnung',fade=.3); F.kamera(t+.4,1.1,*GRAPH); e=F.sprich(t+.4,'s21'); F.heb(t+2.4,e+.4,'kreuz3',6,.5)
t=e+.8; F.kamera(t-.3,1.0,*EDITOR); e=F.sprich(t,'s22',x=1470); z=F.reihe(t+.3,'verbinden',14); F.taste(z+.1,z+1.3,'Strg','Eingabe'); F.platte(z+.5,'richtig',fade=.25); F.kamera(z+.4,1.0,*LINKS); F.heb(z+1.2,max(e,z+2.4)+.4,[320,571,316,150],3,.45)
t=max(e,z+2.4)+.8; F.taste(t-.1,t+1.1,'F10'); F.platte(t+.5,'verbunden',fade=.3); F.kamera(t+.4,1.0,*GRAPH)
# ---- 3 Cockpit
t+=2.9; F.kapitel(t,'Cockpit'); e=F.sprich(t,'s30'); F.taste(t+.1,t+1.5,'Alt','9'); F.platte(t+.7,'cockpit',fade=.5); F.kamera(t+.2,1.0,*GANZ); F.kamera(t+2.2,1.4,*COCKPIT)
F.zeigersicht.append((e-.3,999)); t=e+.6; e=F.sprich(t+.3,'s31'); B.klicke(t+.2,'speicher_pille',.9,.2); F.platte(t+.5,'speicher',fade=.35); F.kamera(t+.9,1.1,*(740,420,1.6)); F.heb(t+2.1,e+.4,[330,358,106,200],3,.5)
t=e+1.0; F.kamera(t-.3,1.0,*COCKPIT); B.klicke(t+.2,'eisberge_pille',.9,.2); z=F.reihe(t+.55,'treiben',30,fade=.3); e=F.sprich(t+.6,'s32'); F.kamera(t+.9,1.3,*(925,440,1.7))
t=max(e,z-.4)+.3; F.kamera(t-.1,1.0,*COCKPIT); B.klicke(t+.2,'teuer_pille',.9,.2); F.platte(t+.55,'teuer',fade=.35); e=F.sprich(t+.4,'s33'); F.kamera(t+1.0,1.1,*(760,430,1.6))
p1=e+1.3; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('F10',),'zeigt den Plan, ohne die Abfrage zu starten'),(('Kreuzprodukt',),'meist fehlt eine Verbindung'),(('Alt','9'),'öffnet das Cockpit')],'E10  ·  Raster und Vektor')
BESCHREIBUNG=dict(titel='Plan-Graph und Cockpit',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Ausführungsplan','EXPLAIN PLAN','Plan-Graph','DBMS_XPLAN','Kreuzprodukt','MERGE JOIN CARTESIAN','TABLE ACCESS FULL','Kosten','DBA-Cockpit','Tablespace','Sitzungen','Segmente','V$SQLAREA'],
 kurz=['Das Video liest einen Ausführungsplan als Graphen und findet mit ihm den Fehler in einer Abfrage: ein Kreuzprodukt.','Danach zeigt das DBA-Cockpit die Lage der ganzen Datenbank: Speicher, große Objekte und teure Anweisungen.'],
 schritte=['Eine Abfrage schreiben und F10 drücken. Der Plan erscheint rechts als Graph und in der Ausgabe als Text; die Abfrage läuft dabei nicht.','Den Graphen von unten nach oben lesen. Der farbige Rand einer Karte zeigt ihren Anteil an den Kosten, die Dicke einer Verbindung die geschätzte Zeilenzahl.','Auf Warnzeichen achten. „MERGE JOIN CARTESIAN“ heißt: Jede Zeile der einen Tabelle trifft jede der anderen, meist fehlt die Bedingung für die Verbindung.','Die Bedingung ergänzen, hier WHERE k.id = m.kategorie_soll, und erneut ausführen.','Für das Cockpit mit einem Benutzer verbinden, der die DBA-Sichten lesen darf, und Alt+9 drücken. Fehlen die Rechte, zeigt es nur die eigene Sicht.','Zwischen den Abschnitten wechseln: Sitzungen, Sperren, Speicher, Größte Objekte, Ungültige Objekte, Teure Anweisungen, Oracle Text.','Das Cockpit selbst ändert nichts. Eingriffe legt es als Skript ins Worksheet; für Benutzer und Tablespaces öffnet es Dialoge, die erst nach Bestätigung etwas tun.'],
 tasten=[('F10','Ausführungsplan'),('Alt+8','Plan-Graph'),('Alt+9','DBA-Cockpit'),('Strg+Eingabe','Anweisung ausführen')],
 siehe=['E04 Das Worksheet','E08 Berichte und Claude-Info','E10 Raster und Vektor','E12 Tablespaces'],
 nachweise=[SCHLUSS[0].replace('dem Schema CTX_DEMO','dem Schema CTX_DEMO,'),'im Cockpit vom Lese-Benutzer ORADEV_MON (Oracle Database 21c). Die Meldungen und Leuchttürme sind Beispieldaten.','Im Cockpit steht statt des Rechnernamens „RECHNER“.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
