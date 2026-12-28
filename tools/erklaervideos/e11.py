"""E11 „Benutzer verwalten“ – das Drehbuch."""
from helfer import *
B=Buch('e11'); F=B.F
t0=B.anfang('E11','Benutzer verwalten','Anlegen mit dem Wizard  ·  Passwort ändern  ·  Entfernen')
F.platte(0,'start'); F.mz=[(-2,-1,(620,330))]
MENUE=(500,250,1.7); OBEN=(768,300,1.7); WIZARD=(768,432,1.18); RECHTE=(768,380,1.45); KUESTE=(925,390,1.25); NAH=(925,420,1.62); DIALOG=(768,390,1.35)
def druecke(t,n,d,danach,fade=.25):
    """Klick auf n; danach gleich das fertige Bild, ohne den Zwischenstand."""
    F.klick(t,n,d); F.platte(t-.15,'vor_'+n); F.platte(t+.12,danach,fade=fade)
def weiter(t,n): druecke(t,'weiter%d'%n,.7,'schritt%d'%n)
# ---- 1 Anlegen
t=t0-.1; F.kapitel(t0,'Benutzer anlegen'); e=F.sprich(t,'s10'); F.kamera(t+.1,1.0,*MENUE); B.klicke(t+.9,'menue',.8,.15); B.klicke(t+1.9,'neu',.6,.25); F.platte(t+2.3,'ziel',fade=.2); F.kamera(t+2.1,1.0,*OBEN); F.heb(t+3.1,t+4.3,'dba',4,.45)
z=F.reihe(t+4.5,'tippt_name',12); z=F.reihe(z+.15,'tippt_zweck',22)
t=max(e,z)+.6; F.kamera(t-.5,.9,*WIZARD); weiter(t,1)
t+=.8; e=F.sprich(t,'s11'); F.kamera(t,.9,*OBEN); B.klicke(t+1.6,'wuerfeln',.8,.2); F.heb(t+2.2,e+.2,'passwort',4,.45)
t=e+.6; F.kamera(t-.6,.9,*WIZARD); weiter(t,2)
t+=.8; e=F.sprich(t,'s12'); F.kamera(t-.1,.9,*(768,330,1.6)); B.waehle('bereich',t+.5,t+1.3,t+1.8,.25); F.heb(t+2.1,t+3.0,'bereich_name',4,.4); B.klicke(t+3.4,'dateien',.7,.2); F.kamera(t+2.9,1.0,*(768,520,1.6)); F.heb(t+3.8,e+.7,[352,525,717,55],4,.4)
t=e+1.1; F.kamera(t-.8,.9,*WIZARD); weiter(t,3)
t+=.8; e=F.sprich(t,'s13'); F.kamera(t,.9,*RECHTE); B.waehle('vorlage',t+.4,t+1.1,t+1.6,.25); B.klicke(t+3.2,'haken',.8,.2)
t=e+.9; F.kamera(t-.8,.9,*WIZARD); weiter(t,4)
t+=.8; e=F.sprich(t,'s14'); F.kamera(t,1.0,*(768,330,1.6)); F.heb(t+2.0,e+.2,'ablage',5,.5)
t=e+.6; F.kamera(t-.6,.9,*WIZARD); weiter(t,5)
t+=.8; e=F.sprich(t,'s15'); F.kamera(t,.9,*(768,400,1.35)); B.klicke(t+2.0,'anlegen',.8,.15); z=F.reihe(t+2.2,'schreibt',13,danach='angelegt',fade=.2)
b=e+2.6; B.seiten(['seite_zugang.png'],[(e-.7,.6,[(.5,.5,600,W/2,490)]),(e+.2,1.0,[(.5,.27,1240,W/2,470)])],b)
F.kamera(b-.2,.8,*WIZARD); B.klicke(b+.7,'fertig',.6,.2)
# ---- 2 Passwort ändern
t=b+1.5; F.kapitel(t,'Passwort ändern'); F.taste(t-.3,t+.9,'Alt','9'); F.platte(t+.1,'cockpit',fade=.4); F.kamera(t-.4,1.0,*GANZ); F.kamera(t+.7,1.0,*KUESTE); B.klicke(t+1.0,'benutzer',.8,.3); z=F.reihe(t+1.4,'abend',30,fade=.2)
e=F.sprich(t+1.0,'s20'); F.kamera(t+1.9,1.4,*NAH)
t=z; B.klicke(t+.15,'boje',.8,.15); F.kamera(t+.2,.8,*KUESTE); druecke(t+1.2,'aendern',.5,'passwort'); F.kamera(t+1.3,.9,*DIALOG)
t+=1.4; e=F.sprich(t,'s21'); druecke(t+1.5,'los',.8,'geaendert'); F.kamera(t+1.9,1.0,*(768,250,1.75))
F.heb(t+2.6,t+3.4,[388,230,760,24],2,.45); F.heb(t+3.4,t+4.2,[388,279,760,24],2,.45); F.heb(t+4.2,e+.4,[388,303,760,49],2,.45)
t=e+.9; F.kamera(t-.7,.8,*DIALOG); F.klick(t,'zurueck',.6); F.platte(t-.15,'vor_zurueck'); z=F.reihe(t+.12,'ruhig',30); F.kamera(t+.2,1.0,*NAH); e=F.sprich(t+.7,'s22')
# ---- 3 Entfernen
t=z; F.kapitel(t,'Benutzer entfernen'); e=F.sprich(t,'s30'); B.klicke(t+.8,'mole',.9,.15); F.kamera(t+1.0,.8,*KUESTE); B.klicke(t+2.0,'entfernen',.7,.25); F.kamera(t+2.1,.8,*DIALOG); druecke(t+3.1,'ansehen',.7,'vorschau'); F.kamera(t+3.2,.9,*(768,300,1.6)); F.heb(t+4.1,e+.9,[380,182,776,288],2,.4)
t=e+1.3; e=F.sprich(t,'s31'); F.kamera(t-.4,.9,*(768,600,1.6)); z=F.reihe(t+.9,'tippt_mole',5); B.klicke(max(z+.7,t+2.3),'endgueltig',.7,.2); z=max(z+.7,t+2.3); F.platte(z+.4,'entfernt',fade=.2); F.kamera(z+.1,.7,*(768,500,1.25))
t=max(e,z+1.2)+.4; F.klick(t,'fertig2',.6); z=F.reihe(t+.2,'nacht',30,fade=.4); F.kamera(t+.1,1.0,*KUESTE)
p1=t+2.4
ABSPANN=B.ende(p1,[(('Verbindung',),'darin steht „Neuer Benutzer“'),(('Alt','9'),'Cockpit: alle Benutzer im Blick'),(('zugangsdaten',),'bleibt auf deinem Rechner')],'E01 bis E11  ·  docs/videos',kopf='DIE GANZE REIHE')
BESCHREIBUNG=dict(titel='Benutzer verwalten',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-28',
 schlagworte=['Benutzer','CREATE USER','Wizard','Passwort','Passwortablauf','Tablespace','Quota','Directory','BFILE','Rollen','GRANT','DB_MDSYS','DB_CTXSYS','DB_ORDSYS','PDF','Zugangsdaten','.gitignore','DBA-Cockpit','DROP USER'],
 kurz=['Das Video legt mit dem Wizard einen Benutzer für ein neues Projekt an, mit Passwort, Speicherbereich, Rechten und einem PDF','für die Zugangsdaten. Danach ändert es im Cockpit ein Passwort, das bald abläuft, und entfernt einen alten Benutzer.'],
 schritte=['Im Menü „Verbindung“ den Eintrag „Neuer Benutzer …“ wählen. Oben steht, wer anlegt: SYSTEM oder SYS. Darunter Namen und Zweck eintragen.','Das vorgeschlagene Passwort übernehmen, neu erzeugen oder ein eigenes eintragen. Darunter steht, nach wie vielen Tagen es abläuft.','Tablespace und Quota wählen. „Neuer Tablespace …“ legt einen eigenen an, „Einen Ordner für Dateien freigeben“ ein Directory für BFILE.','Bei den Rechten eine Vorlage wählen und einzelne Häkchen ändern.','Festlegen, ob die Verbindung dauerhaft eingerichtet wird. Darunter steht der Ordner für das PDF und ob Git ihn ausblendet; sonst schreibt der Wizard dort nichts.','Die Anweisungen ansehen und „Anlegen“ drücken. Scheitert ein Schritt, lässt er sich wiederholen, auslassen oder alles zurücknehmen.','Mit Alt+9 das Cockpit öffnen und „Benutzer“ wählen. Türkis heißt gültig, Gelb läuft in 30 Tagen ab, ohne Licht abgelaufen oder gesperrt.','Einen Leuchtturm anklicken und „Passwort ändern …“ drücken. Das neue Passwort kommt auch in die gespeicherte Verbindung und in ein neues PDF, das alte heißt danach „(alt)“.','„Entfernen …“ zeigt zuerst Objekte, Abhängigkeiten und offene Sitzungen. Der Knopf „Endgültig entfernen“ geht erst, wenn der Name eingetippt ist. Zurückholen lässt sich der Benutzer nicht.'],
 tasten=[('Alt+9','DBA-Cockpit')],
 siehe=['E01 Rundgang','E08 Berichte und Claude-Info','E09 Plan-Graph und Cockpit'],
 nachweise=['Bilder: Oracle_Developer, Stand Dezember 2026. Alle Benutzer, Passwörter, Fristen und Größen im Abschnitt „Benutzer“, in den','Dialogen und im PDF sind erfunden; statt der Datenbank antwortet dort ein Stellvertreter. Die übrigen Zahlen im Cockpit sind ein','Mitschnitt vom Lese-Benutzer ORADEV_MON (Oracle Database 21c). Der Ordner C:\\Projekte\\Oracle_Developer ist ein Beispiel.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
