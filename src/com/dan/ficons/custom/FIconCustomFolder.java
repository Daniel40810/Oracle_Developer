package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Mappe: Symbol für „Datei öffnen". */
public class FIconCustomFolder implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Area shape = new Area(new RoundRectangle2D.Float(d * 0.12f, d * 0.30f, d * 0.76f, d * 0.52f, d * 0.14f, d * 0.14f));
        shape.add(new Area(new RoundRectangle2D.Float(d * 0.12f, d * 0.18f, d * 0.36f, d * 0.24f, d * 0.12f, d * 0.12f)));
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
        Stroke old = g2.getStroke();
        g2.setColor(FIconPaint.INK);
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.09f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Float(d * 0.22f, d * 0.46f, d * 0.78f, d * 0.46f));
        g2.setStroke(old);
    }
}
