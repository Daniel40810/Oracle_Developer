#!/bin/bash
# einrichten.sh [MODELLORDNER] – holt, was der Baukasten braucht (Ubuntu/Debian, als root). Vorhandenes bleibt.
# Danach: export FILM_MODELLE=MODELLORDNER; Bildschirme mit  Xvfb :8 -screen 0 3072x1728x24 &
set -e
M=${1:-$HOME/film-modelle}; mkdir -p "$M"
command -v Xvfb >/dev/null && command -v fluidsynth >/dev/null && command -v ffmpeg >/dev/null && command -v gdalinfo >/dev/null && fc-list | grep -qi 'Inter' && [ -f /usr/share/sounds/sf3/MuseScore_General_Full.sf3 ] ||
  { apt-get update -q; apt-get install -y -q xvfb ffmpeg fluidsynth musescore-general-soundfont fonts-inter poppler-utils gdal-bin openjdk-21-jdk; }
python3 -c "import cv2,cairocffi,soundfile,mido,sherpa_onnx,numpy" 2>/dev/null || pip install --break-system-packages -q opencv-python-headless cairocffi soundfile mido sherpa-onnx numpy
python3 -c "import piper_tts" 2>/dev/null || python3 -c "import piper" 2>/dev/null || pip install --break-system-packages -q piper-tts
S=https://github.com/k2-fsa/sherpa-onnx/releases/download
[ -d "$M/vits-piper-de_DE-thorsten-high" ] || curl -sSL $S/tts-models/vits-piper-de_DE-thorsten-high.tar.bz2 | tar xj -C "$M"
[ -d "$M/sherpa-onnx-whisper-small" ] || curl -sSL $S/asr-models/sherpa-onnx-whisper-small.tar.bz2 | tar xj -C "$M"
fc-list | grep -qi selawik || { curl -sSL -o "$M/selawik.zip" https://github.com/microsoft/Selawik/releases/download/1.01/Selawik_Release.zip
  mkdir -p /usr/share/fonts/truetype/selawik; python3 -m zipfile -e "$M/selawik.zip" "$M/selawik"; find "$M/selawik" -name '*.ttf' -exec cp {} /usr/share/fonts/truetype/selawik/ \;; fc-cache -f; }
# Oracle_Developer malt mit „Segoe UI“; hier vertritt sie die maßgleiche Selawik unter diesem Namen, nur auf diesem Rechner
python3 -c "import fontTools" 2>/dev/null || pip install --break-system-packages -q fonttools
fc-list | grep -q 'Segoe UI' || { python3 - <<'P'
import glob,os
from fontTools.ttLib import TTFont
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.cu2quPen import Cu2QuPen
from fontTools.pens.transformPen import TransformPen
def ergaenze(t,fett):
    # Zeichen, die Segoe UI hat und Selawik nicht, aus Inter und DejaVu Sans
    such=lambda n: TTFont(glob.glob('/usr/share/fonts/**/'+n,recursive=True)[0])
    for q in(such('Inter-Bold.otf' if fett else 'Inter-Regular.otf'),such('DejaVuSans-Bold.ttf' if fett else 'DejaVuSans.ttf')):
        g=q.getGlyphSet(); c=q.getBestCmap(); f=t['head'].unitsPerEm/q['head'].unitsPerEm
        for z in '→○●↻≥≤✓✗─◀▶⚠':
            if ord(z) in t.getBestCmap() or ord(z) not in c: continue
            n='film%04X'%ord(z); stift=TTGlyphPen(None); g[c[ord(z)]].draw(TransformPen(Cu2QuPen(stift,1.,reverse_direction=q.sfntVersion=='OTTO'),(f,0,0,f,0,0)))
            t.setGlyphOrder(t.getGlyphOrder()+[n]); b=stift.glyph(); t['glyf'].glyphs[n]=b; b.recalcBounds(t['glyf']); t['hmtx'].metrics[n]=(round(g[c[ord(z)]].width*f),getattr(b,'xMin',0))
            for k in t['cmap'].tables:
                if k.isUnicode(): k.cmap[ord(z)]=n
os.makedirs('/usr/share/fonts/truetype/film',exist_ok=True)
for datei,stil in(('selawk.ttf',''),('selawkb.ttf',' Bold')):
    t=TTFont(glob.glob('/usr/share/fonts/**/'+datei,recursive=True)[0])
    for n in t['name'].names:
        if n.nameID in(1,16): n.string='Segoe UI'
        if n.nameID==4: n.string='Segoe UI'+stil
        if n.nameID==6: n.string='SegoeUI'+stil.replace(' ','-')
    ergaenze(t,bool(stil)); t.save('/usr/share/fonts/truetype/film/film'+stil.strip()+'.ttf')
P
  fc-cache -f; }
echo "bereit; FILM_MODELLE=$M"
