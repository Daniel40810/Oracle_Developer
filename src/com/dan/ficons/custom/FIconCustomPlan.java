package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;

/** Drei verbundene Knoten: Symbol für den Ausführungsplan. */
public class FIconCustomPlan implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Stroke old0 = g2.getStroke();
        BasicStroke link = new BasicStroke(Math.max(1f, d * 0.08f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        Area shape = new Area(link.createStrokedShape(new Line2D.Float(d * 0.5f, d * 0.26f, d * 0.26f, d * 0.72f)));
        shape.add(new Area(link.createStrokedShape(new Line2D.Float(d * 0.5f, d * 0.26f, d * 0.74f, d * 0.72f))));
        shape.add(new Area(new Ellipse2D.Float(d * 0.36f, d * 0.10f, d * 0.28f, d * 0.28f)));
        shape.add(new Area(new Ellipse2D.Float(d * 0.12f, d * 0.60f, d * 0.28f, d * 0.28f)));
        shape.add(new Area(new Ellipse2D.Float(d * 0.60f, d * 0.60f, d * 0.28f, d * 0.28f)));
        g2.setStroke(old0);
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
    }
}
