"""E13 „Claude hilft mit“ – das Drehbuch."""
from helfer import *
B=Buch('e13'); F=B.F
t0=B.anfang('E13','Claude hilft mit','Freigeben  ·  Fragen  ·  Skript ins Worksheet')
F.platte(0,'start'); F.mz=[(-2,-1,(700,420))]
BAUM=(400,240,1.9); DIALOG=(768,420,1.35); ECKE=(400,640,1.75); BLATT=(940,330,1.5); ZEILE=(860,300,1.8); LAUF=(946,500,1.3); LISTE=(768,560,1.45)

# ---- Das Gespräch: nachgestellt, in den Farben der Reihe
@functools.lru_cache(None)
def blase(wer,t,maxb=900):
    px=38; z=umbruch(t,px,maxb); b=max(max(breite(x,px) for x in z),breite(wer,22,True,3.))+72; h=52*len(z)+74; f=GOLD if wer=='DU' else TUERKIS
    s,c=leinwand(b+8,h+8); rund(c,4,4,b,h,24); farbe(c,(0x10,0x2C,0x45) if wer=='DU' else (6,15,26),.95); c.fill_preserve(); farbe(c,f,.75); c.set_line_width(1.8); c.stroke()
    text(c,wer,40,4+36,22,f,True,1.,3.)
    for i,x in enumerate(z): text(c,x,40,4+36+48+52*i,px)
    return Flicken(s)
@functools.lru_cache(None)
def aufruf(t,werkzeug):
    px=27; b=breite(t,px)+breite(werkzeug,px,True)+96; s,c=leinwand(b+8,56); rund(c,4,4,b,46,23); farbe(c,TUERKIS,.16); c.fill()
    c.arc(4+26,27,7,0,2*math.pi); farbe(c,TUERKIS); c.fill(); text(c,t,50,36.5,px,GRAU); text(c,werkzeug,50+breite(t,px)+18,36.5,px,CREME,True); return Flicken(s)
LINKS,RECHTS=330,1590
STUECKE=[(.5,blase('DU','Welche Spalten der Tabelle LEUCHTTURM haben keinen Kommentar?'),RECHTS,128,True),(2.3,aufruf('liest die Tabelle','objekt'),LINKS,286,False),
 (3.4,blase('CLAUDE','Keine der acht Spalten hat einen. Beschrieben ist nur die Tabelle selbst.'),LINKS,348,False),
 (7.2,blase('DU','Schreib mir die Kommentare als Skript.'),RECHTS,548,True),(8.9,aufruf('legt ein Skript ab','worksheet'),LINKS,690,False),(9.9,blase('CLAUDE','Es liegt in Oracle_Developer bereit. Ausgeführt ist nichts.'),LINKS,752,False)]
def gespraech(s,t,abs_):
    b=himmel().copy(); meer(b,abs_,930); z=zeile('nachgestelltes Gespräch',24,GRAU); z.auf(b,LINKS+4,92,raus((t-.2)/.6))
    for a,p,x,y,rechts in STUECKE: v=raus((t-a)/.55); p.auf(b,x-p.w if rechts else x,y+26*(1-v),v)
    return b

# ---- 1 Freigeben
t=t0-.1; F.kapitel(t0,'Freigeben'); e=F.sprich(t+.1,'s10'); F.kamera(t+.1,1.0,*BAUM); B.klicke(t+1.5,'verbindung',.9,.15); B.klicke(t+2.7,'freigeben',.7,.15); F.platte(t+3.05,'freigabe',fade=.3); F.kamera(t+3.0,1.0,*DIALOG)
t=e+.6; e=F.sprich(t,'s11'); B.klicke(t+1.1,'struktur',.7,.15); B.klicke(t+2.2,'skripte',.7,.15); F.heb(t+3.1,e+.3,[462,414,596,62],4,.45)
t=e+.9; B.klicke(t,'speichern',.7,.2); F.platte(t+.45,'freigegeben',fade=.3); F.kamera(t+.4,1.0,*BAUM); e=F.sprich(t+.9,'s12'); F.heb(t+1.5,e+.5,'baumzeile',4,.45)
# ---- 2 Fragen
c0=e+.7; F.kapitel(c0+.5,'Fragen'); u=1.0; F.szene(c0,c0+u,blende(lambda s,a:s.ansicht(a),lambda s,a:gespraech(s,a-c0-.5,a),u)); e=F.sprich(c0+1.0,'s20'); e=F.sprich(c0+.5+7.0,'s21')
c1=c0+.5+13.0; F.szene(c0+u,c1,lambda s,t,a,d:gespraech(s,a-c0-.5,a)); F.szene(c1,c1+u,blende(lambda s,a:gespraech(s,a-c0-.5,a),lambda s,a:s.ansicht(a),u)); F.zeigersicht=[(t0-1.15,c0+u),(c1,999)]
F.platte(c0+u+1,'wartet'); F.kamera(c0+u+1,.1,*GANZ); F.maus(c0+u+3,[700,560,0,0],.5)
# ---- 3 Das Skript
t=c1+u+.1; F.kapitel(t-.2,'Das Skript'); e=F.sprich(t,'s30',oben=True); F.kamera(t+.6,1.2,*ECKE); F.platte(t+2.2,'gemeldet',fade=.25); F.heb(t+2.7,e+.3,'hinweis',4,.45)
t=e+.9; B.klicke(t,'hinweis',.8,.25); F.platte(t+.4,'geoeffnet',fade=.2); F.kamera(t+.35,1.1,*BLATT); e=F.sprich(t+.7,'s31'); F.heb(t+2.1,e+.3,'herkunft',4,.45)
t=e+.6; e=F.sprich(t,'s32'); F.kamera(t-.1,1.0,*ZEILE); F.klick(t+1.7,'stelle',.8); F.platte(t+1.75,'davor',fade=.1); z=F.reihe(t+2.2,'aendern',10)
t=max(e,z)+.6; e=F.sprich(t,'s33',x=1330); F.kamera(t-.3,1.0,*LAUF); F.taste(t+.1,t+1.4,'F5',x=1330); F.platte(t+.7,'gelaufen',fade=.35)
F.heb(t+1.9,e+.3,[416,183,196,22],4,.4)
# ---- 4 Nachsehen
t=e+1.0; F.kapitel(t,'Nachsehen'); F.kamera(t-.5,1.0,*(400,250,1.6)); B.klicke(t+.9,'menue',.9,.15); B.klicke(t+2.1,'anbindung_auf',.7,.15); F.platte(t+2.35,'anbindung',fade=.3); F.kamera(t+2.3,1.0,*LISTE); e=F.sprich(t+2.0,'s40'); F.heb(t+3.7,e+.6,'aufrufe',4,.45)
p1=e+1.2
ABSPANN=B.ende(p1,[(('Für Claude freigeben',),'bestimmt, was Claude sehen darf'),(('1 Skript von Claude',),'ein Klick öffnet es im Worksheet'),(('F5',),'ausführen kannst nur du')],'E01 bis E13  ·  docs/videos',kopf='DIE GANZE REIHE')
BESCHREIBUNG=dict(titel='Claude hilft mit',staffel='3 - Vertiefen',stand='Oracle_Developer, Dezember 2026',erstellt='2026-12-28',
 schlagworte=['Claude','Claude Desktop','MCP','MCP-Server','Freigabe','Für Claude freigeben','Skript ins Worksheet','Worksheet','Statuszeile','Claude-Anbindung','Mitschrift','COMMENT ON COLUMN','Kommentare','Data Dictionary'],
 kurz=['Das Video gibt eine Verbindung für Claude frei: Aufbau lesen und Skripte ablegen, sonst nichts. Eine Frage im Chat bringt eine','Lücke ans Licht, Claude legt ein Skript dafür ab, und das Programm meldet es. Gelesen, geändert und gestartet wird es von Hand.'],
 schritte=['Einmal einrichten: Ant-Ziel „mcp“ laufen lassen, dann „OracleDeveloperMCP.mcpb“ im Ordner „exe“ doppelklicken. Claude Desktop fragt nach.','Rechtsklick auf die Verbindung, „Für Claude freigeben …“. Vier Häkchen: Struktur und Quelltext, Cockpit, Beispielzeilen, Skripte ins Worksheet. Keines ist vorbelegt; das Passwort muss gemerkt sein.','In Claude Desktop fragen. Claude liest nur, was freigegeben ist; Zeilen aus Tabellen nur mit „Beispielzeilen“. Ausführen kann es nichts.','Um ein Skript bitten. Links in der Statuszeile steht dann „1 Skript von Claude“. Ist das Programm zu, wartet das Skript bis zum nächsten Start.','Auf den Hinweis klicken: Das Skript öffnet sich in einem neuen Worksheet, im Kopf steht „von Claude, noch nicht ausgeführt“. Warten mehrere, kommt eine Auswahl.','Lesen, ändern, mit F5 starten. Es läuft nur über die Verbindung, für die es gedacht ist; ist sie nicht offen, sagt das Programm es und führt nichts aus.','Menü „Verbindung“, „Claude-Anbindung …“ zeigt, was freigegeben ist, und die letzten 100 Aufrufe mit Zeit, Werkzeug, Verbindung und Dauer, ohne Inhalte.','Zurücknehmen: dieselben Häkchen wieder entfernen. Das gilt ab dem nächsten Aufruf.'],
 tasten=[('F5','Skript ausführen'),('F10','Ausführungsplan; zählt nicht als ausgeführt')],
 siehe=['E04 Das Worksheet','E08 Berichte und Claude-Info','E12 Tablespaces'],
 nachweise=['Bilder: Oracle_Developer, Stand Dezember 2026, mit dem Schema CTX_DEMO. Das Gespräch mit Claude ist nachgestellt und zeigt nicht das','Fenster von Claude Desktop; dass die acht Spalten von LEUCHTTURM keinen Kommentar haben, stimmt mit dem Mitschnitt aus CTX_DEMO','(Oracle Database 21c) überein. Das Skript geht im Film durch das echte Werkzeug des MCP-Servers; auf COMMENT und die','Kontrollabfrage antwortet ein Stellvertreter. Die Liste der Aufrufe und die Pfade sind gestellt.']+SCHLUSS[2:])
if __name__=='__main__': B.zeig(p1)
