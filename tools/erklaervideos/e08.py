"""E08 „Berichte und Claude-Info“ – das Drehbuch."""
from helfer import *
B=Buch('e08'); F=B.F
t0=B.anfang('E08','Berichte und Claude-Info','Lauf als PDF  ·  Steckbrief des Schemas  ·  Was darin steht')
F.platte(0,'start'); F.mz=[(-2,-1,(1100,700))]; F.zeigersicht=[]
EDITOR=(745,330,1.55); UNTEN=(745,640,1.5); BERICHT=(768,432,1.75); INFO=(768,290,1.7); INFO_UNTEN=(768,590,1.7)
# ---- 1 Bericht
t=t0-.1; F.kapitel(t0,'Bericht'); e=F.sprich(t,'s10'); F.kamera(t+.1,1.0,*EDITOR); F.taste(t+1.9,t+3.3,'F5'); F.platte(t+2.7,'ausgabe',fade=.25); F.kamera(t+2.6,1.0,*UNTEN)
t=max(e,t+4.2)+.5; e=F.sprich(t,'s11'); F.taste(t+.1,t+1.5,'Strg','P'); F.platte(t+.9,'dialog',fade=.25); F.kamera(t+.7,.9,*BERICHT); z=F.reihe(t+2.3,'titel',9)
z=max(e,z)+.9; F.zeigersicht.append((z-1.1,z+.6)); B.klicke(z,'exportieren',.9,.2); F.platte(z+.5,'exportiert',fade=.3); F.kamera(z+.3,.9,*GANZ)
t=z+1.0; e=F.sprich(t,'s12'); b=max(e+.9,t+5.6)
B.seiten(['seite_sql_1.png','seite_sql_2.png'],[(t-.1,.6,[(.5,.5,636,W/2-336,482),(.5,.5,636,W/2+336,482)]),(t+2.5,1.2,[(.5,.33,1180,W/2-1580,470),(.5,.33,1180,W/2,470)])],b)
# ---- 2 Steckbrief
t=b+.9; F.kapitel(t,'Steckbrief'); e=F.sprich(t,'s20',x=1150); F.kamera(t-.5,1.0,*(400,240,1.9)); F.zeigersicht.append((t+.6,t+6.0)); B.klicke(t+2.5,'verbindung',1.2,.15); B.klicke(t+4.2,'claude',.8,.15); F.platte(t+4.7,'info',fade=.3); F.kamera(t+4.6,1.0,*INFO)
t=max(e,t+5.6)+.5; e=F.sprich(t,'s21'); z=F.reihe(t+.1,'projekt',12); z=F.reihe(z+.2,'auftrag',14)
t=max(e,z)+.6; e=F.sprich(t,'s22'); F.kamera(t-.3,1.0,*INFO_UNTEN); F.heb(t+1.6,e+.3,'beispiele',4,.45)
t=e+.7; F.zeigersicht.append((t-.7,t+1.4)); e=F.sprich(t,'s23'); B.klicke(t+.7,'erstellen',.9,.2); F.platte(t+1.3,'fertig',fade=.3); F.kamera(t+1.2,1.0,*(500,640,1.45)); F.heb(t+2.4,e+.5,[4,843,690,18],2,.45)
# ---- 3 Was darin steht
t=e+1.1; F.kapitel(t,'Was darin steht'); F.kamera(t-.2,.8,*GANZ); e=F.sprich(t+.2,'s30'); u=e+.7; f=F.sprich(u,'s31'); b=f+1.0
N=lambda *p:(p[0],p[1],p[2],p[3],p[4])
B.seiten(['seite_claude_info_1.png','seite_claude_info_2.png'],[(t-.1,.6,[N(.5,.5,660,W/2,480),N(.5,.5,660,W+500,480)]),(t+1.5,1.2,[N(.5,.60,1560,W/2,480),N(.5,.5,1200,W+900,480)]),(u-.3,1.0,[N(.5,.60,1560,-W,480),N(.5,.285,1420,W/2,480)])],b)
p1=b+.6
ABSPANN=B.ende(p1,[(('Strg','P'),'macht aus der Ausgabe einen Bericht'),(('Claude-Info',),'steht im Menü der Verbindung'),(('Beispielzeilen',),'nur hinein, wenn du sie anhakst')],'E09  ·  Plan-Graph und Cockpit')
BESCHREIBUNG=dict(titel='Berichte und Claude-Info',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Bericht','PDF','HTML','Excel','Ausgabe exportieren','Claude-Info','Claude','Markdown','Schema','Steckbrief','Beispielzeilen','GRANT-Skript','DBMS_METADATA'],
 kurz=['Das Video macht aus einem Skriptlauf einen Bericht im PDF. Danach entsteht die Claude-Info: ein Steckbrief des ganzen Schemas,','als PDF zum Ansehen und als Textdatei, die man Claude mitgibt.'],
 schritte=['Mit F5 das Skript ausführen. Die Ergebnisse stehen im Bereich „Ausgabe“.','Mit Strg+P den Dialog „Ausgabe exportieren“ öffnen, einen Titel eintragen und das Format wählen: PDF, HTML oder Excel.','„Exportieren“ schreibt den Bericht: je Anweisung das SQL und ihr Ergebnis, am Ende eine Zusammenfassung.','Die Verbindung mit der rechten Maustaste anklicken und „Claude-Info …“ wählen.','Projekt und Ziel eintragen. Beides steht in der Claude-Info ganz oben.','„Beispielzeilen lesen“ nur anhaken, wenn Claude auch Daten sehen soll. Ohne Haken liest das Programm nur das Data Dictionary.','„Erstellen“ schreibt zwei Dateien gleichen Namens: das PDF und eine Markdown-Datei. Die Markdown-Datei ist für Claude gedacht.','Sagen die Hinweise, dass Rechte fehlen, hilft im selben Menü „GRANT-Skript …“: Es stellt sie als Skript zusammen.'],
 tasten=[('F5','Skript ausführen'),('Strg+P','Ausgabe exportieren'),('Strg+Alt+P','Worksheet exportieren')],
 siehe=['E04 Das Worksheet','E09 Plan-Graph und Cockpit'],
 nachweise=SCHLUSS[:2]+['Die Definitionen der Tabellen im Anhang der Claude-Info stammen aus dem ersten Mitschnitt und sind für den Film in die Form','gebracht, in der das Programm sie sonst selbst holt; die Definitionen der Indizes sind aus dem Data Dictionary zusammengesetzt.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
