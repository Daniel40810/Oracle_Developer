package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

/** Gefaltete Karte mit Ortsmarke: Symbol für die Kartenansicht. */
public class FIconCustomMap implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        // drei Bahnen, abwechselnd nach oben und unten versetzt
        Path2D.Float shape = new Path2D.Float();
        shape.moveTo(d * 0.12f, d * 0.26f);
        shape.lineTo(d * 0.37f, d * 0.16f);
        shape.lineTo(d * 0.63f, d * 0.26f);
        shape.lineTo(d * 0.88f, d * 0.16f);
        shape.lineTo(d * 0.88f, d * 0.74f);
        shape.lineTo(d * 0.63f, d * 0.84f);
        shape.lineTo(d * 0.37f, d * 0.74f);
        shape.lineTo(d * 0.12f, d * 0.84f);
        shape.closePath();
        g2.setPaint(FIconPaint.liquidDiagonal(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
        Stroke old = g2.getStroke();
        g2.setColor(FIconPaint.alpha(FIconPaint.INK, 150));
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.05f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Float(d * 0.37f, d * 0.2f, d * 0.37f, d * 0.7f));
        g2.draw(new Line2D.Float(d * 0.63f, d * 0.3f, d * 0.63f, d * 0.8f));
        g2.setStroke(old);
        g2.setColor(FIconPaint.INK);
        float r = Math.max(1.5f, d * 0.085f);
        g2.fill(new Ellipse2D.Float(d * 0.5f - r, d * 0.48f - r, 2 * r, 2 * r));
    }
}
