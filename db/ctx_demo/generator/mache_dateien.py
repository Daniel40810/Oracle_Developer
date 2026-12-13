# -*- coding: utf-8 -*-
"""Erzeugt die Testdateien für CTX_DEMO in <ziel>/dateien."""
import json
import os
import subprocess
import sys

from PIL import Image, ImageDraw
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import Paragraph, SimpleDocTemplate, Spacer

import dateien as D

ZIEL = os.path.join(sys.argv[1] if len(sys.argv) > 1 else "out", "dateien")
os.makedirs(ZIEL, exist_ok=True)

# DejaVu (Linux) oder Arial (Windows); sonst die eingebaute Helvetica
SCHRIFT, FETT = "Helvetica", "Helvetica-Bold"
for normal, fett in (("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"),
                     ("C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/arialbd.ttf")):
    if os.path.exists(normal) and os.path.exists(fett):
        pdfmetrics.registerFont(TTFont("Text", normal))
        pdfmetrics.registerFont(TTFont("Text-Fett", fett))
        SCHRIFT, FETT = "Text", "Text-Fett"
        break
TITEL = ParagraphStyle("titel", fontName=FETT, fontSize=16, leading=20, spaceAfter=10)
HINWEIS = ParagraphStyle("hinweis", fontName=SCHRIFT, fontSize=9, leading=12, textColor="#666666", spaceAfter=12)
TEXT = ParagraphStyle("text", fontName=SCHRIFT, fontSize=11, leading=15, spaceAfter=6)


def pdf(name, zeilen):
    doc = SimpleDocTemplate(os.path.join(ZIEL, name), pagesize=A4, title=zeilen[0], author="CTX_DEMO",
                            leftMargin=60, rightMargin=60, topMargin=60, bottomMargin=60)
    inhalt = [Paragraph(zeilen[0], TITEL), Paragraph(zeilen[1], HINWEIS)]
    inhalt += [Paragraph(z, TEXT) for z in zeilen[2:]]
    doc.build(inhalt)


def docx(name, zeilen):
    js = """
const fs = require('fs');
const { Document, Packer, Paragraph, TextRun, HeadingLevel } = require('docx');
const z = %s;
const doc = new Document({
  creator: 'CTX_DEMO', title: z[0],
  styles: {
    default: { document: { run: { font: 'Arial', size: 22 } } },
    paragraphStyles: [{ id: 'Title', name: 'Title', basedOn: 'Normal', next: 'Normal',
      run: { font: 'Arial', size: 32, bold: true }, paragraph: { spacing: { before: 0, after: 160 }, keepNext: true } }]
  },
  sections: [{ children: [
    new Paragraph({ heading: HeadingLevel.TITLE, children: [new TextRun(z[0])] }),
    new Paragraph({ spacing: { after: 200 }, children: [new TextRun({ text: z[1], italics: true, color: '666666', size: 18 })] }),
    ...z.slice(2).map(t => new Paragraph({ spacing: { after: 120 }, children: [new TextRun(t)] }))
  ] }]
});
Packer.toBuffer(doc).then(b => fs.writeFileSync(%s, b));
""" % (json.dumps(zeilen, ensure_ascii=False), json.dumps(os.path.join(ZIEL, name)))
    subprocess.run(["node", "-e", js], check=True)
    subprocess.run(["zip", "-qd", os.path.join(ZIEL, name), "*/"], check=False)


def text(name, inhalt):
    with open(os.path.join(ZIEL, name), "w", encoding="utf-8", newline="\n") as f:
        f.write(inhalt)


def png(name):
    w, h = 320, 480
    img = Image.new("RGB", (w, h), (12, 30, 52))
    d = ImageDraw.Draw(img)
    d.polygon([(0, 400), (w, 380), (w, h), (0, h)], fill=(20, 60, 90))
    d.polygon([(130, 400), (190, 400), (175, 150), (145, 150)], fill=(235, 235, 235))
    for y in (190, 260, 330):
        d.polygon([(145 - (y - 150) * 15 // 250, y), (175 + (y - 150) * 15 // 250, y),
                   (175 + (y + 30 - 150) * 15 // 250, y + 30), (145 - (y + 30 - 150) * 15 // 250, y + 30)],
                  fill=(190, 30, 40))
    d.rectangle([140, 120, 180, 150], fill=(255, 210, 90))
    d.polygon([(135, 120), (185, 120), (160, 95)], fill=(190, 30, 40))
    d.polygon([(180, 128), (w, 80), (w, 170)], fill=(255, 230, 140))
    img.save(os.path.join(ZIEL, name))


pdf("leuchtfeuer_nordfriesland.pdf", D.PDF_LEUCHTFEUER)
pdf("sturmflut_1362.pdf", D.PDF_STURMFLUT)
docx("hafenordnung_moewenort.docx", D.DOCX_HAFENORDNUNG)
docx("gezeiten_moewenort.docx", D.DOCX_GEZEITEN)
text("leuchtturm_westerhever.html", D.html_westerhever())
text("seezeichen.xml", D.xml_seezeichen())
text("schiffsliste.json", D.json_schiffsliste())
text("logbuch_seefalke.txt", "\n".join(D.TXT_LOGBUCH) + "\n")
text("lighthouse_keepers.txt", "\n".join(D.TXT_KEEPERS) + "\n")
text("seefunk.txt", "\n".join(D.TXT_FUNK) + "\n")
png("leuchtturm.png")
print(sorted(os.listdir(ZIEL)))
