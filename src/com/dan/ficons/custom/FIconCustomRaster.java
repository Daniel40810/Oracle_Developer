package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Neun Zellen im Quadrat, drei davon hell wie ein Höhenzug: Symbol für Rasterdaten. */
public class FIconCustomRaster implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        float pad = d * 0.14f;
        float gap = Math.max(1f, d * 0.05f);
        float cell = (d - 2 * pad - 2 * gap) / 3f;
        // die neun Zellen als eine Form, damit Füllung und Glanz über alle laufen
        Area cells = new Area();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                float x = pad + col * (cell + gap);
                float y = pad + row * (cell + gap);
                float arc = cell * 0.35f;
                cells.add(new Area(new RoundRectangle2D.Float(x, y, cell, cell, arc, arc)));
            }
        }
        g2.setPaint(FIconPaint.liquidDiagonal(pad, pad, d - 2 * pad, d - 2 * pad));
        g2.fill(cells);
        Shape oldClip = g2.getClip();
        g2.clip(cells);
        FIconPaint.shine(g2, pad, pad, d - 2 * pad, d - 2 * pad);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, cells, Math.max(1f, d * 0.04f));
        // die Diagonale von links unten nach rechts oben: helle Zellen
        g2.setColor(FIconPaint.alpha(FIconPaint.INK, 215));
        float inset = cell * 0.24f;
        for (int k = 0; k < 3; k++) {
            float x = pad + k * (cell + gap) + inset;
            float y = pad + (2 - k) * (cell + gap) + inset;
            g2.fill(new Rectangle2D.Float(x, y, cell - 2 * inset, cell - 2 * inset));
        }
    }
}
