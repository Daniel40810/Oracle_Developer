package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;

/** Durchgestrichener Stecker: Symbol für „Trennen". */
public class FIconCustomUnplug implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Shape plug = FIconCustomPlug.plugShape(dim);
        g2.setPaint(FIconPaint.liquid(d * 0.22f, d * 0.10f, d * 0.56f, d * 0.80f));
        g2.fill(plug);
        FIconPaint.rim(g2, plug, Math.max(1f, d * 0.04f));

        Stroke old = g2.getStroke();
        Line2D slash = new Line2D.Float(d * 0.16f, d * 0.84f, d * 0.84f, d * 0.16f);
        g2.setColor(FIconPaint.DARK_HOLE);
        g2.setStroke(new BasicStroke(Math.max(2f, d * 0.20f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(slash);
        g2.setColor(FIconPaint.INK);
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.09f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(slash);
        g2.setStroke(old);
    }
}
