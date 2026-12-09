package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Quadrat: Symbol für „Abbrechen". */
public class FIconCustomStop implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Shape shape = new RoundRectangle2D.Float(d * 0.2f, d * 0.2f, d * 0.6f, d * 0.6f, d * 0.16f, d * 0.16f);
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
    }
}
