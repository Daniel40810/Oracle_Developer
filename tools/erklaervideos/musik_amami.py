#!/usr/bin/env python3
"""Verdi, La Traviata, 2. Akt (1853) – „Amami, Alfredo“, leise eingespielt. Für Oracle_Developer.

Noten: Mutopia Project (Mutopia-2008/04/21-1401, Nr. 8 „Scena e duettino“, Klavierfassung N. Toledo, 1857-1869, Satz Alberto
Corella), CC0 1.0. Klang: FluidSynth mit MuseScore_General.sf3 (MIT). Aufruf: musik_amami.py traviata_amami.midi ziel.wav LÄNGE_IN_S

Takte der Vorlage: 64-67 Anlauf, 68-75 Thema zweimal, 76-79 Höhepunkt, 80-84 Abstieg und Kadenz, 85-86 Nachspiel mit Läufen,
87-91 Schluss. FORMEN sind Folgen daraus; genommen wird die, deren Tempo dem gewünschten am nächsten kommt.
Anders als das Liebesthema im Vorspiel (musik_traviata.py, E-Dur, Walzerbegleitung) steht es hier in F-Dur über Streichertremolo."""
import mido,sys,random,subprocess
roh,ziel,T=sys.argv[1],sys.argv[2],float(sys.argv[3]); random.seed(1853)
m=mido.MidiFile(roh); tpb=m.ticks_per_beat
def noten(tr):
    t=0; an={}; l=[]
    for x in tr:
        t+=x.time
        if x.type=='note_on' and x.velocity>0: an[x.note]=t
        elif x.type in('note_on','note_off') and x.note in an: a=an.pop(x.note); l.append((a/tpb,t/tpb-a/tpb,x.note))
    return l
oben,unten=[noten(t) for t in m.tracks if any(x.type=='note_on' for x in t)]
def takt(l,b): return sorted((a-4*(b-1),d,n) for a,d,n in l if 4*(b-1)-.02<=a<4*b-.02)
R=lambda a,e:list(range(a,e+1))
FORMEN=[R(72,84)+R(87,91),R(68,84)+R(87,91),R(68,91),R(66,91),R(64,91)]
NACHHALL,TEMPO=3.0,80                                   # Viertel; die Oper nimmt die Stelle breit
def schlaege(f): return (len(f)-1)*4+1
def tempo(f): return schlaege(f)*60/(T-NACHHALL)
form=min(FORMEN,key=lambda f:abs(tempo(f)/TEMPO-1)); bpm=tempo(form)
print('Takte',len(form),'Tempo %.1f'%bpm)
if not 66<=bpm<=96: print('Achtung: Für diese Länge passt keine Form gut.')
# Kanal: (Programm, Lautstärke, Lage, Hall)
GEIGE,TREM,CELLO,HORN,FLOETE,KLAR,BASS,ZUPF=range(8)
STIMMEN={GEIGE:(48,88,54,74),TREM:(44,58,70,80),CELLO:(42,72,78,66),HORN:(60,56,44,84),FLOETE:(73,58,50,78),KLAR:(71,48,60,74),BASS:(43,72,84,60),ZUPF:(45,78,72,64)}
BOGEN={68:62,69:60,70:57,71:53,72:62,73:61,74:58,75:54,76:69,77:72,78:68,79:65,80:60,81:55,82:54,83:52,84:56}
l=[]                                                    # (Schlag, Dauer, Kanal, Ton, Anschlag)
def dazu(p,d,k,n,v): l.append((max(0,p+random.uniform(-.012,.012)),d,k,n,max(1,min(110,int(v+random.uniform(-3,3))))))
for i,b in enumerate(form):
    z=4*i; o=takt(oben,b); u=takt(unten,b); v=BOGEN.get(b,50)
    if b<=67:                                           # Anlauf: Tremolo wächst, die Mittelstimme in den Celli
        v={64:34,65:38,66:44,67:52}[b]
        for h in(0,2):
            t={n for a,_,n in o if h<=a<h+2}
            for n in t: dazu(z+h,2,TREM,n,v)
            dazu(z+h,2,CELLO,min(t)-12,v+10); dazu(z+h,2,BASS,36,v)
        if b==67: dazu(z+2,2,HORN,60,v-8); dazu(z+3.5,.5,GEIGE,72,v)
        continue
    if b<=84:
        for a,d,n in o:                                 # Gesang: Geigen, beim Höhepunkt mit der Oktave darunter
            d=min(d*1.02,4-a)
            dazu(z+a,d,GEIGE,n,v)
            if b<=75: dazu(z+a,d,CELLO,n-12,v-6)
            else: dazu(z+a,d,GEIGE,n-12,v-14); dazu(z+a,d,CELLO,n-12,v-8)
            if b>=72: dazu(z+a,d,KLAR,n,v-16)
            if 76<=b<=79: dazu(z+a,d,FLOETE,n,v-16)
        ton=sorted({n for _,_,n in u})
        if b==84:                                       # Fermate vor der Kadenz: der Klang steht
            for n in ton+[52]: dazu(z,3.7,TREM,n,40)
            for n in(48,52,58): dazu(z,3.4,HORN,n,36)
            dazu(z,3.6,BASS,36,54); continue
        for n in ton: dazu(z,4,TREM,n,min(56,v-12))
        bass=ton[0]; bass-=12 if bass>=43 else 0
        dazu(z,2,BASS,bass,v-2); dazu(z+2,2,BASS,bass,v-10); dazu(z,.6,ZUPF,bass,v); dazu(z+2,.6,ZUPF,bass,v-10)
        for n in ton[1:]: dazu(z,3.9,HORN,n,max(24,v-30))
        continue
    if b<=86:                                           # Nachspiel: Flöte und Klarinette im Lauf, Bässe gezupft
        for a,d,n in o:
            if a<.1 and b==85: dazu(z,1,GEIGE,65,54); dazu(z,1,GEIGE,53,48); continue
            dazu(z+a,.34,FLOETE,n,58-(3 if a%1 else 0)); dazu(z+a,.3,KLAR,n-12,48)
        for a,d,n in u:
            if a%1<.1: dazu(z+a,.5,ZUPF,n,46 if a%2<.1 else 40)
        for n in(53,57,60): dazu(z,3.9,TREM,n,30)
        continue
    if b==91:
        for n in(53,57,60,65,69): dazu(z,3.2,GEIGE,n,48)
        for n in(53,57,60): dazu(z,3.0,HORN,n,34)
        dazu(z,3.2,BASS,29,56); dazu(z,3.2,CELLO,41,50); dazu(z,.8,ZUPF,41,56); continue
    for a,d,n in u:                                     # Schluss: absteigende Terzen über dem Orgelpunkt
        if b==87 and a<1.9: dazu(z+a,1.6,ZUPF,n,48); continue
        dazu(z+a,d,GEIGE,n+12,58-(b-87)*2); dazu(z+a,d,HORN,n,38-(b-87)*2); dazu(z+a,d,KLAR,n+12,36)
    for n in(53,57) if b%2 else(53,60): dazu(z,4,TREM,n,30-(b-87))
    dazu(z,4,BASS,29,48-(b-87)*2)
# Tempo: Atemholen vor dem Höhepunkt, die Fermate in der Kadenz und ein breiter Schluss; das übrige Stück gleicht es aus
stau=[]
for i,b in enumerate(form):
    stau+=[(4*i+3,4*i+4,.25)] if b in(75,79) else [(4*i,4*i+4,.35)] if b==84 else [(4*i,4*i+4,.12)] if b==83 or b==90 else []
def weg(s): return s+sum(max(0,min(s,e)-a)*k for a,e,k in stau)
f=(T-NACHHALL)/weg(schlaege(form)-1+.001); sek=lambda s:weg(s)*f
er=[]
for a,d,k,n,v in l: er+=[(sek(a),1,k,n,v),(sek(a+d)-.01,0,k,n,0)]
er.sort(key=lambda e:(e[0],e[1])); mid=mido.MidiFile(ticks_per_beat=480); trk=mido.MidiTrack(); mid.tracks.append(trk); trk.append(mido.MetaMessage('set_tempo',tempo=500000))
for k,(p,laut,seite,hall) in STIMMEN.items():
    k+=1 if k>8 else 0
    trk.append(mido.Message('program_change',channel=k,program=p))
    for c,w in((7,laut),(10,seite),(91,hall)): trk.append(mido.Message('control_change',channel=k,control=c,value=w))
offen={}; t=0
for s,an,k,n,v in er:
    if an: offen[k,n]=offen.get((k,n),0)+1
    else:
        offen[k,n]-=1
        if offen[k,n]>0: continue
    d=max(0,int(round(s*960))-t); t+=d; trk.append(mido.Message('note_on' if an else 'note_off',channel=k,note=n,velocity=v,time=d))
mid.save(ziel+'.mid')
sf='/usr/share/sounds/sf3/MuseScore_General_Full.sf3'
subprocess.run(['fluidsynth','-ni','-q','-g','0.7','-r','48000','-R','1','-C','0','-o','synth.reverb.room-size=0.8','-o','synth.reverb.level=0.6','-o','synth.reverb.width=0.9','-F',ziel+'.roh.wav',sf,ziel+'.mid'],check=True)
# Höhen zurück, damit die Stimme Platz hat; auf Länge schneiden und ausblenden
subprocess.run(['ffmpeg','-v','error','-y','-i',ziel+'.roh.wav','-af',f'highpass=f=45,equalizer=f=2600:t=q:w=1.1:g=-3,treble=g=-2:f=7000,apad,atrim=0:{T},afade=t=out:st={T-1.6}:d=1.6,loudnorm=I=-18.6:TP=-2:LRA=7','-ar','48000',ziel],check=True)
