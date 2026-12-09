package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Dreieck vor Zeilen: Symbol für „Skript ausführen". */
public class FIconCustomScript implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Area shape = new Area(new RoundRectangle2D.Float(d * 0.46f, d * 0.18f, d * 0.42f, d * 0.12f, d * 0.1f, d * 0.1f));
        shape.add(new Area(new RoundRectangle2D.Float(d * 0.60f, d * 0.44f, d * 0.28f, d * 0.12f, d * 0.1f, d * 0.1f)));
        shape.add(new Area(new RoundRectangle2D.Float(d * 0.46f, d * 0.70f, d * 0.42f, d * 0.12f, d * 0.1f, d * 0.1f)));
        Path2D.Float tri = new Path2D.Float();
        tri.moveTo(d * 0.12f, d * 0.24f);
        tri.lineTo(d * 0.52f, d * 0.50f);
        tri.lineTo(d * 0.12f, d * 0.76f);
        tri.closePath();
        shape.add(new Area(tri));
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
    }
}
