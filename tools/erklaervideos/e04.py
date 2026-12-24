"""E04 „Das Worksheet“ – das Drehbuch."""
from helfer import *
B=Buch('e04'); F=B.F
t0=B.anfang('E04','Das Worksheet','Skript  ·  Fehler  ·  Rollback  ·  Helfer')
F.platte(0,'start'); F.mz=[(-2,-1,(900,640))]; F.zeigersicht=[]
EDITOR=(745,330,1.65); AUSGABE=(745,640,1.6); TABELLE=(745,640,1.6); BEIDE=(925,470,1.22)
def lauf(t): F.taste(t-.9,t+.6,'Strg','Eingabe')
# ---- 1 Skript
t=t0-.1; F.kapitel(t0,'Skript'); e=F.sprich(t,'s10'); F.kamera(t+.2,1.0,*EDITOR); z=F.reihe(t+.7,'skript',11)
t=max(e,z)+.5; e=F.sprich(t,'s11'); F.taste(t+.1,t+1.7,'F5'); F.platte(t+1.3,'ausgabe',fade=.3); F.kamera(t+1.0,1.1,*AUSGABE)
t=max(e,t+2.3)+.5; e=F.sprich(t,'s12',oben=True); F.heb(t+.5,t+2.6,[318,612,560,138],1,.4); F.heb(t+2.8,e+.4,[318,749,330,31],1,.45)
# ---- 2 Fehler
t=e+.9; F.kapitel(t,'Fehler'); e=F.sprich(t,'s20'); F.kamera(t-.4,1.0,*EDITOR); z=F.reihe(t-.1,'vertippt',12); lauf(t+3.0); F.platte(t+3.1,'fehler',fade=.25); F.heb(t+3.7,e+.5,[366,231,820,17],2,.45)
t=e+.9; e=F.sprich(t,'s21',oben=True); F.kamera(t-.3,1.0,*AUSGABE); F.heb(t+.9,e+.3,[318,732,470,18],2,.45)
t=e+.8; e=F.sprich(t,'s22'); F.kamera(t-.4,1.0,*EDITOR); F.platte(t+.9,'e'); lauf(t+2.7); F.platte(t+2.9,'berichtigt',fade=.3); F.kamera(t+2.6,1.0,*BEIDE)
# ---- 3 Rollback
t=max(e,t+3.9)+.9; F.kapitel(t,'Rollback'); e=F.sprich(t,'s30'); F.kamera(t-.3,1.0,*EDITOR); z=F.reihe(t+.3,'aendern',10); lauf(max(e,z)+.9); u=max(e,z)+1.0; F.platte(u,'geaendert',fade=.25)
t=u+.7; e=F.sprich(t,'s31'); F.kamera(t-.3,1.0,945,400,1.3); F.heb(t+.8,t+3.6,'transaktion',2,.5)
F.kamera(t+3.4,1.0,*BEIDE); F.zeigersicht.append((t+3.5,t+5.6)); F.mz.append((t+3.3,t+3.4,(720,420))); B.klicke(t+4.5,'zweite',.8,.12); lauf(t+5.8); u=t+5.9; F.platte(u,'vierzehn',fade=.25); F.heb(u+.4,u+1.7,'hoehe',2,.45)
t=max(e,u+1.8)+.5; e=F.sprich(t,'s32',oben=True); F.taste(t+1.6,t+3.0,'F12'); F.platte(t+2.7,'zurueck',fade=.25); lauf(t+4.2); F.platte(t+4.3,'dreizehn',fade=.25); F.heb(t+4.7,e+.7,'hoehe',2,.45)
# ---- 4 Helfer
t=e+1.2; F.kapitel(t,'Helfer'); e=F.sprich(t,'s40',oben=True); F.taste(t-.1,t+1.3,'F8'); F.platte(t+.8,'historie',fade=.3); F.kamera(t+.8,1.0,*TABELLE); F.zeigersicht.append((t+1.6,t+4.2)); F.mz.append((t+1.4,t+1.5,(900,560))); B.klicke(t+3.3,'holen',.9,.15); F.kl.append(t+3.5); F.platte(t+3.9,'geholt',fade=.25); F.kamera(t+3.9,1.0,*BEIDE)
t=max(e,t+5.0)+.7; e=F.sprich(t,'s41'); F.kamera(t-.3,1.0,*(745,400,1.5)); z=F.reihe(t-.5,'komma',14); F.taste(t+.5,t+2.0,'Strg','J'); F.platte(t+1.5,'schnipsel',fade=.25); z=F.reihe(t+2.7,'suchen',6,danach='gefunden'); F.taste(t+4.1,t+5.5,'Eingabe'); F.platte(t+5.1,'eingefuegt',fade=.2); F.heb(t+5.7,max(e,t+6.6)+.6,[366,248,560,17],2,.45)
p1=max(e,t+6.6)+1.3; F.kamera(p1-.7,.8,*GANZ)
ABSPANN=B.ende(p1,[(('F5',),'führt das ganze Skript aus'),(('F12',),'nimmt Änderungen zurück'),(('Strg','J'),'öffnet fertige Bausteine')],'E05  ·  Diagramme')
BESCHREIBUNG=dict(titel='Das Worksheet',staffel='2 - Arbeiten',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-24',
 schlagworte=['Worksheet','SQL','Skript','PROMPT','Ausgabe','Fehlerstelle','ORA-00904','UPDATE','Transaktion','Commit','Rollback','Historie','Schnipsel'],
 kurz=['Das Video führt im Worksheet ein Skript aus, findet einen Tippfehler, ändert einen Wert und nimmt die Änderung zurück.','Zum Schluss holt es eine Abfrage aus der Historie und fügt einen fertigen Baustein ein.'],
 schritte=['Mehrere Anweisungen in ein Worksheet schreiben, jede mit Semikolon am Ende. Eine Zeile mit PROMPT davor wird zur Überschrift in der Ausgabe.','F5 führt das ganze Skript aus. Die Ausgabe zeigt jedes Ergebnis als Text und am Ende die Zahl der Anweisungen und Fehler.','Strg+Eingabe führt nur die Anweisung an der Schreibmarke aus. Bei einem Fehler färbt sich die Zeile rot, die Ausgabe nennt Zeile und Meldung der Datenbank.','Den Fehler berichtigen und noch einmal ausführen.','Nach einer Änderung steht rechts über dem Editor „offene Transaktion“. Bis zum Commit sieht nur die eigene Sitzung die Änderung.','F11 schreibt die Änderung fest (Commit), F12 nimmt sie zurück (Rollback).','F8 öffnet die Historie mit Dauer, Zeilenzahl und Erfolg. Ein Doppelklick fügt die Anweisung an der Schreibmarke ein.','Strg+J öffnet die Schnipsel: ein Suchwort tippen, mit den Pfeiltasten wählen, mit der Eingabetaste einfügen und die Platzhalter ersetzen.'],
 tasten=[('F5','Skript ausführen'),('Strg+Eingabe','Anweisung an der Schreibmarke ausführen'),('F11','Commit'),('F12','Rollback'),('F8','Historie'),('Strg+J','Schnipsel an der Schreibmarke')],
 siehe=['E02 Eine Abfrage, drei Ansichten','E05 Diagramme','E08 Berichte und Claude-Info'],
 nachweise=SCHLUSS[:2]+['Der Mitschnitt liest nur. Die Änderung am Leuchtturm List-West, der Wert 14 und das Rollback sind deshalb nachgestellt;','an der Datenbank wurde dafür nichts geändert.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
