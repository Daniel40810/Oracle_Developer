"""Was die Drehbücher von Oracle_Developer gemeinsam haben."""
from schnitt import *; from karten import *
GANZ=(768,432,1.)

class Buch:
    """Film mit Handgriffen: Auswahllisten, Regler, Mausrad."""
    def __init__(self,nr):
        F=self.F=Film(nr); F.crf=22; self.sanft=[]
        app=F.app
        def weicher(t):
            b,k=app(t)
            for a,d,n in self.sanft:
                if a<=t<a+d: p=weich((t-a)/d); b=cv2.addWeighted(b,p,F._warp((n,1),k),1-p,0)
            return b,k
        F.app=weicher
    def auf(self,n,z,dx=0,dy=0): x,y=self.F.ort(n); return (x+dx,y+dy,z)
    def klicke(self,t,n,d=.6,fade=.35,vor=True):
        """Klick bei t mit den Bildern vor_NAME und NAME."""
        F=self.F; F.klick(t,n,d)
        if vor: F.platte(t-.15,'vor_'+n)
        F.platte(t+.1,n,fade=fade)
    def waehle(self,n,t,zeig,nimm,fade=.35):
        """Auswahlliste: aufklappen bei t, zeigen bei zeig, nehmen bei nimm."""
        F=self.F; F.klick(t,n+'_auf',.7,.6); F.platte(t-.15,'vor_'+n+'_auf'); F.platte(t+.08,n+'_auf',fade=.15); F.maus(zeig,n+'_eintrag',min(.6,zeig-t-.1),.6); F.platte(zeig-.1,n+'_zeig'); F.klick(nimm); F.platte(nimm+.1,n,fade=fade)
    def zug(self,n,t,d,danach=None,sprung=0):
        """Ziehen mit gedrückter Taste von NAME_von nach NAME_bis; liefert das Ende."""
        F=self.F; F.maus(t-.15,n+'_von',.6); z=F.reihe(t,n,danach=danach,fade=0); F.zieh(t,t+d,n+'_bis')
        if sprung: self.sanft.append((t,sprung,n))
        return z
    def rolle(self,n,t,danach=None,sprung=.4):
        """Mausrad an der Stelle NAME_hier; liefert das Ende."""
        F=self.F; F.maus(t-.15,n+'_hier',.7); z=F.reihe(t,n,danach=danach,fade=0)
        if sprung: self.sanft.append((t,sprung,n))
        return z
    def seiten(self,dateien,stand,ende,dunkel=.72):
        """Fertige Seiten aus einem PDF über dem Programm. stand: [(Zeit, Dauer, [(x, y, Breite, Mitte x, Mitte y) je Seite])];
        x, y nennen die Stelle der Seite (0..1), die in der Mitte liegt."""
        F=self.F; blatt=[Blatt(F.ord+'/'+d) for d in dateien]; davor=F.ansicht; a0=stand[0][0]
        def ansicht(t):
            b=davor(t)
            if a0<=t<ende+.5:
                a=min(weich((t-a0)/.6),1-weich((t-ende)/.5)); i=max(j for j,z in enumerate(stand) if z[0]<=t); b=cv2.convertScaleAbs(b,alpha=1-dunkel*a)
                for n,k in enumerate(blatt):
                    p=stand[i][2][n]
                    if i: v=weich((t-stand[i][0])/stand[i][1]); p=[u+(w-u)*v for u,w in zip(stand[i-1][2][n],p)]
                    x,y,w,mx,my=p; k.auf(b,mx-x*w,my-y*w*k.h/k.w+(1-a)*50,w,a)
            return b
        F.ansicht=ansicht
    def anfang(self,nr,titel,zeile,luft=.5):
        """Vorspann mit dem ersten Satz; liefert den Beginn der Handlung."""
        F=self.F; e=F.sprich(1.5,'s00'); te=e+luft; b=1.15; vor=vorspann(nr,titel,zeile)
        F.szene(0,te,vor); F.szene(te,te+b,blende(lambda s,a:vor(s,a,a,9),lambda s,a:s.ansicht(a),b)); F.kam=[(0,GANZ)]; F.zeigersicht=[(te,999)]
        return te+b
    def ende(self,p1,tasten,weiter,ab=1.1,kopf='NÄCHSTES VIDEO'):
        """Abspann ab p1."""
        F=self.F; aus=abspann(tasten,weiter,kopf); e=F.sprich(p1+ab+.3,'s90'); schluss=e+3.9
        F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55))
        F.fertig(math.ceil(schluss*FPS)/FPS); return p1
    def zeig(self,p1): F=self.F; print('Dauer %.2f'%F.dauer,[(round(a,1),n) for a,n in F.kap],'Abspann %.1f'%p1)
SCHLUSS=['Bilder: Oracle_Developer, Stand Dezember 2026; die Antworten der Datenbank sind ein Mitschnitt aus dem Schema CTX_DEMO','(Oracle Database 21c). Die Angaben zu den Leuchttürmen sind Beispieldaten.','Musik: G. Verdi, La Traviata, „Amami, Alfredo“ (1853). Noten: Mutopia Project (Mutopia-2008/04/21-1401, Satz Alberto','Corella), CC0 1.0; für diese Videos neu besetzt und mit FluidSynth und MuseScore_General eingespielt.','Stimme: Piper, deutsche Stimme „Thorsten“ (CC0). Computerstimme.']
OSM='Karte: © OpenStreetMap contributors, ODbL (openstreetmap.org/copyright).'
