"""E12 „Tablespaces“ – das Drehbuch."""
from helfer import *
B=Buch('e12'); F=B.F
t0=B.anfang('E12','Tablespaces','Vergrößern  ·  Neu anlegen  ·  Platz zurückgeben')
F.platte(0,'start'); F.mz=[(-2,-1,(700,520))]
COCKPIT=(925,390,1.25); GLAESER=(700,400,1.75); DIALOG=(768,380,1.32); WIZARD=(768,432,1.18); OBEN=(768,300,1.7); STREIFEN=(768,290,1.72)
def druecke(t,n,d,danach,fade=.25):
    """Klick auf n; danach gleich das fertige Bild, ohne den Zwischenstand."""
    F.klick(t,n,d); F.platte(t-.15,'vor_'+n); F.platte(t+.12,danach,fade=fade)
def weiter(t,n): druecke(t,'weiter%d'%n,.7,'schritt%d'%n)
# ---- 1 Vergrößern
t=t0-.1; F.kapitel(t0,'Ein volles Glas'); F.taste(t-.1,t+1.2,'Alt','9'); F.platte(t+.4,'cockpit',fade=.4); F.kamera(t+.5,1.0,*COCKPIT); B.klicke(t+1.6,'speicher',.8,.2)
z=F.reihe(t+1.95,'fuellt',30,fade=.2); e=F.sprich(t+1.9,'s10'); F.kamera(t+2.3,1.4,*GLAESER); F.heb(t+4.2,e+.3,[322,360,88,196],4,.45)
t=max(e,z)+.7; B.klicke(t,'voll',.6,.15); F.kamera(t+.2,.9,*(925,300,1.4)); B.klicke(t+1.3,'vergroessern',.8,.2); F.platte(t+1.7,'groesser',fade=.2); F.kamera(t+1.6,.9,*DIALOG)
t+=2.0; e=F.sprich(t,'s11'); F.kamera(t+1.1,.9,*(768,270,1.65)); B.waehle('grenze',t+1.8,t+2.6,t+3.1,.25); F.platte(t+3.5,'gewaehlt',fade=.3); F.heb(t+3.7,e+.9,'platte',6,.45)
t=e+1.3; F.kamera(t-.8,.9,*(768,432,1.2)); druecke(t,'los',.8,'gewachsen'); F.klick(t+1.6,'fertig1',.6); z=F.reihe(t+1.75,'sinkt',30,fade=.25); F.kamera(t+1.7,1.1,*GLAESER); e=F.sprich(t+2.5,'s12')
# ---- 2 Neuer Tablespace
t=max(e,z)+.5; F.kapitel(t,'Neuer Speicherbereich'); F.kamera(t-.4,.9,*COCKPIT); e=F.sprich(t,'s20'); B.klicke(t+.9,'neu',.8,.2); F.platte(t+1.3,'ziel',fade=.2); F.kamera(t+1.2,.9,*OBEN); z=F.reihe(t+2.3,'tippt_name',11)
t=max(e,z)+.6; F.kamera(t-.6,.8,*WIZARD); weiter(t,1); weiter(t+1.3,2)
t+=2.0; e=F.sprich(t,'s21'); F.kamera(t-.2,.9,*(768,380,1.5)); F.heb(t+.9,e+.5,'dateien',6,.45)
t=e+1.0; F.kamera(t-.7,.8,*WIZARD); weiter(t,3)
t+=.7; e=F.sprich(t,'s22'); F.kamera(t-.1,.9,*(768,300,1.5)); B.klicke(t+.9,'hafen',.6,.15); B.klicke(t+1.7,'standard',.5,.15); B.klicke(t+2.5,'boje',.6,.15); B.waehle('quota',t+3.4,t+4.0,t+4.5,.2)
t=max(e,t+4.8)+.8; F.kamera(t-.7,.8,*WIZARD); weiter(t,4)
t+=.7; e=F.sprich(t,'s23'); F.kamera(t-.1,.9,*(768,330,1.45))
t=e+.7; F.kamera(t-.6,.8,*(768,420,1.2)); B.klicke(t,'anlegen',.7,.15); z=F.reihe(t+.25,'schreibt',4,danach='angelegt',fade=.2); F.klick(z+1.0,'fertig2',.6); z=F.reihe(z+1.15,'mehr',30,fade=.25); F.kamera(z-2.9,1.0,*COCKPIT)
# ---- 3 Platz zurückgeben
t=z+.1; F.kapitel(t,'Platz zurückgeben'); e=F.sprich(t,'s30'); B.klicke(t+.9,'karten',.8,.15); B.klicke(t+2.2,'zurueck',.8,.2); F.platte(t+2.6,'streifen_da',fade=.2); F.kamera(t+2.5,1.1,*STREIFEN); F.heb(t+3.4,e+.2,[408,254,746,30],4,.4)
t=e+.6; e=F.sprich(t,'s31'); F.heb(t+.2,t+1.7,[408,254,460,30],3,.45); F.heb(t+1.9,e+.3,[866,254,288,30],3,.45)
t=e+.6; e=F.sprich(t,'s32'); F.heb(t+.8,t+2.2,[846,254,44,30],4,.4); F.kamera(t+2.0,1.0,*(768,432,1.2)); druecke(t+3.4,'kuerzen',.8,'gekuerzt'); F.kamera(t+3.7,.9,*(768,330,1.35))
t=e+1.3; F.kamera(t-.6,.8,*(768,432,1.2)); F.klick(t,'fertig3',.7); z=F.reihe(t+.2,'ruhig',30,fade=.3); F.kamera(t+.3,1.0,*(860,330,1.5)); F.heb(t+1.2,t+2.7,'kachel',4,.45)
p1=t+2.9
ABSPANN=B.ende(p1,[(('Vergrößern',),'mehr Platz für ein volles Glas'),(('Neuer Tablespace',),'ein eigener Bereich je Projekt'),(('Platz zurückgeben',),'kürzt die Datei auf der Festplatte')],'E01 bis E12  ·  docs/videos',kopf='DIE GANZE REIHE')
BESCHREIBUNG=dict(titel='Tablespaces',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-28',
 schlagworte=['Tablespace','Speicherplatz','Datendatei','CREATE TABLESPACE','ALTER DATABASE DATAFILE','AUTOEXTEND','MAXSIZE','RESIZE','Quota','Bigfile','Wizard','Laufwerk','Papierkorb','ORA-03297','DROP TABLESPACE','DBA-Cockpit'],
 kurz=['Das Video findet im Cockpit einen Tablespace, der fast voll ist, und gibt ihm mehr Platz. Dann legt es mit dem Wizard einen','neuen für ein Projekt an und kürzt eine Datendatei, in der viel gelöscht wurde. Das Laufwerk ist dabei immer im Blick.'],
 schritte=['Mit Alt+9 das Cockpit öffnen und „Speicher“ wählen. Rot heißt: zu mindestens 90 % voll. Die Kachel „Laufwerk“ zeigt, wie viel auf der Festplatte frei ist.','Ein Glas anklicken und „Vergrößern …“ drücken. Bei „Künftig höchstens“ die neue Grenze wählen; das Glas darunter zeigt, was auf dem Laufwerk frei bleibt.','Bei 8-KB-Blöcken fasst eine Datei höchstens 32 GB. Soll es mehr sein, legt das Programm weitere Dateien an.','„Neuer Tablespace …“ öffnet den Wizard: Name, Art, Dateien, Benutzer, Anlegen.','Bei den Benutzern festlegen, wer hineinschreiben darf, mit welcher Quota und wessen neue Tabellen hier landen. Vorhandene Tabellen ziehen nicht um.','Die Anweisungen ansehen und „Anlegen“ drücken. „Wieder entfernen“ geht im selben Lauf, solange nichts darin liegt.','Einen Tablespace anklicken und „Platz zurückgeben …“ drücken. Das Bild zeigt die Datei von vorn bis hinten; gekürzt wird bis zum letzten belegten Stück.','Liegt Gelöschtes noch im Papierkorb, hält es die Datei fest. Der Dialog kann ihn auf Häkchen leeren; danach ist nichts davon zurückzuholen.','„Entfernen …“ löscht einen Tablespace mit allem, was darin liegt, und zeigt es vorher. Der Knopf geht erst, wenn der Name eingetippt ist.'],
 tasten=[('Alt+9','DBA-Cockpit')],
 siehe=['E01 Rundgang','E09 Plan-Graph und Cockpit','E11 Benutzer verwalten'],
 nachweise=['Bilder: Oracle_Developer, Stand Dezember 2026. Alle Tablespaces, Benutzer, Größen und das Laufwerk sind erfunden; statt der','Datenbank antwortet dort ein Stellvertreter. Die übrigen Zahlen im Cockpit sind ein Mitschnitt vom Lese-Benutzer ORADEV_MON','(Oracle Database 21c).']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
