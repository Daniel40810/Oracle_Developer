package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/** Pfeil zurück im Kreis: Symbol für „Rollback". */
public class FIconCustomUndo implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Shape shape = new Ellipse2D.Float(d * 0.12f, d * 0.12f, d * 0.76f, d * 0.76f);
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
        Path2D.Float arrow = new Path2D.Float();
        arrow.moveTo(d * 0.44f, d * 0.34f);
        arrow.lineTo(d * 0.32f, d * 0.46f);
        arrow.lineTo(d * 0.44f, d * 0.58f);
        g2.draw(arrow);
        Path2D.Float arc = new Path2D.Float();
        arc.moveTo(d * 0.32f, d * 0.46f);
        arc.lineTo(d * 0.56f, d * 0.46f);
        arc.curveTo(d * 0.72f, d * 0.46f, d * 0.72f, d * 0.68f, d * 0.56f, d * 0.68f);
        arc.lineTo(d * 0.46f, d * 0.68f);
        g2.draw(arc);
        g2.setStroke(old);
    }
}
