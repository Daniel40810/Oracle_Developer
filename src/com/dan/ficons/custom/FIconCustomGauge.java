package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;

/** Zeigerinstrument: Symbol für das DBA-Cockpit. */
public class FIconCustomGauge implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        BasicStroke ring = new BasicStroke(Math.max(1f, d * 0.11f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        // Offener Bogen von links unten über oben nach rechts unten
        Area shape = new Area(ring.createStrokedShape(
                new Arc2D.Float(d * 0.14f, d * 0.18f, d * 0.72f, d * 0.72f, -30f, 240f, Arc2D.OPEN)));
        BasicStroke hand = new BasicStroke(Math.max(1f, d * 0.09f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        shape.add(new Area(hand.createStrokedShape(new Line2D.Float(d * 0.5f, d * 0.54f, d * 0.68f, d * 0.34f))));
        shape.add(new Area(new Ellipse2D.Float(d * 0.41f, d * 0.45f, d * 0.18f, d * 0.18f)));
        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
    }
}
