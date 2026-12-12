package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;

/** Drei steigende Balken auf einer Grundlinie: Symbol für die Diagramm-Ansicht. */
public class FIconCustomChart implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        float w = Math.max(2f, d * 0.17f);
        float gap = d * 0.07f;
        float left = d * 0.5f - (3 * w + 2 * gap) / 2f;
        float base = d * 0.80f;
        float arc = Math.max(1f, w * 0.5f);
        float[] tops = {d * 0.52f, d * 0.36f, d * 0.16f};
        Area shape = new Area();
        for (int i = 0; i < 3; i++) {
            float x = left + i * (w + gap);
            shape.add(new Area(new RoundRectangle2D.Float(x, tops[i], w, base - tops[i], arc, arc)));
        }
        // Grundlinie
        float line = Math.max(1f, d * 0.07f);
        shape.add(new Area(new RoundRectangle2D.Float(d * 0.12f, base + d * 0.03f, d * 0.76f, line, line, line)));
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
    }
}
