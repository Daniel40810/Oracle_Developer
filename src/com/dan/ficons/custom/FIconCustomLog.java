package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

/** Blatt mit Zeilen: Symbol für das Protokoll. */
public class FIconCustomLog implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        float x = d * 0.16f, y = d * 0.14f, w = d * 0.68f, h = d * 0.72f;
        Shape sheet = new RoundRectangle2D.Float(x, y, w, h, d * 0.16f, d * 0.16f);
        g2.setPaint(FIconPaint.liquid(x, y, w, h));
        g2.fill(sheet);
        Shape oldClip = g2.getClip();
        g2.clip(sheet);
        FIconPaint.shine(g2, x, y, w, h);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, sheet, Math.max(1f, d * 0.04f));

        Stroke old = g2.getStroke();
        g2.setColor(FIconPaint.INK);
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.08f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Float(d * 0.30f, d * 0.34f, d * 0.70f, d * 0.34f));
        g2.draw(new Line2D.Float(d * 0.30f, d * 0.50f, d * 0.60f, d * 0.50f));
        g2.draw(new Line2D.Float(d * 0.30f, d * 0.66f, d * 0.66f, d * 0.66f));
        g2.setStroke(old);
    }
}
