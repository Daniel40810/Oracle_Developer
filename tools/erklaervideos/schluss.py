#!/usr/bin/env python3
"""schluss.py e10 NAME ORDNER – tauscht nur den Abspann einer fertigen Folge und mischt den Ton neu.

Für einen anderen Hinweis auf die nächste Folge. Vorher den Satz s90 sprechen und den Abspann in e10.py ändern, dann einmal
drehen: Das Drehbuch braucht aufnahme.json für seine Zeiten. Alles bis zum letzten Schlüsselbild vor dem Abspann übernimmt
das Video aus ORDNER unverändert. Beginnt der Abspann nicht mehr dort, wo er in videos.json steht, bricht das Skript ab."""
import sys,importlib,subprocess,json,math,os
from schnitt import *
ep,name,ordner=sys.argv[1:4]; m=importlib.import_module(ep); F=m.F; alt=os.path.join(ordner,name+'.mp4')
v=[x for x in json.load(open(os.path.join(ordner,'videos.json'),encoding='utf-8'))['videos'] if x['id']==ep.upper()][0]
soll=[k['ab_ms'] for k in v['kapitel'][1:]]; ist=[int(round(t*1000)) for t,_ in F.kap]+[int(round(m.ABSPANN*1000))]
assert soll==ist,('Die Zeiten passen nicht mehr zum Video',soll,ist)
neu=math.ceil(max(a for a,_,_ in F.szenen)*FPS-1e-6)                              # erstes Bild, das nur noch der Abspann ist
pk=subprocess.run(['ffprobe','-v','error','-select_streams','v','-show_entries','packet=pts_time,flags','-of','csv=p=0',alt],capture_output=True,text=True,check=True).stdout.split()
k=max(n for n in (int(round(float(z.split(',')[0])*FPS)) for z in pk if 'K' in z.split(',')[1]) if n<=neu); ende=int(round(F.dauer*FPS))
print(f'unverändert bis Bild {k}, aus dem Video bis {neu}, neu bis {ende}')
subprocess.run(['ffmpeg','-nostdin','-v','error','-y','-i',alt,'-map','0:v','-c','copy','-frames:v',str(k),F.ord+'/schluss0.mp4'],check=True)
q=subprocess.Popen(['ffmpeg','-nostdin','-v','error','-i',alt,'-vf',f'select=between(n\\,{k}\\,{neu-1}),scale=in_color_matrix=bt709:in_range=tv','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','bgr24','-'],stdout=subprocess.PIPE)
davor={}
for n in range(k,neu): davor[n]=np.frombuffer(q.stdout.read(W*H*3),np.uint8).reshape(H,W,3)
q.stdout.close(); q.wait(); bild=F.bild; F.bild=lambda t:davor.get(int(round(t*FPS))) if int(round(t*FPS)) in davor else bild(t)
F.rendern(k,ende,F.ord+'/schluss1.mp4')
open(F.ord+'/schluss.txt','w').write("file 'schluss0.mp4'\nfile 'schluss1.mp4'\n")
subprocess.run(['ffmpeg','-nostdin','-v','error','-y','-f','concat','-safe','0','-i',F.ord+'/schluss.txt','-c','copy',F.ord+'/bild.mp4'],check=True)
subprocess.run([sys.executable,os.path.join(HIER,'bauen.py'),ep,name,'ton'],check=True)
