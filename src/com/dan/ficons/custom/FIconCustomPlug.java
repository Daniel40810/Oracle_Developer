package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** Stecker: Symbol für „Verbinden". */
public class FIconCustomPlug implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        Shape plug = plugShape(dim);
        float d = dim;
        g2.setPaint(FIconPaint.liquid(d * 0.22f, d * 0.10f, d * 0.56f, d * 0.80f));
        g2.fill(plug);
        Shape oldClip = g2.getClip();
        g2.clip(plug);
        FIconPaint.shine(g2, d * 0.22f, d * 0.10f, d * 0.56f, d * 0.80f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, plug, Math.max(1f, d * 0.04f));
    }

    /** Körper, zwei Kontaktstifte und Kabel als eine Fläche. */
    static Shape plugShape(int dim) {
        float d = dim;
        Area a = new Area(new RoundRectangle2D.Float(d * 0.24f, d * 0.34f, d * 0.52f, d * 0.32f,
                d * 0.16f, d * 0.16f));
        float pw = Math.max(1.5f, d * 0.10f);
        a.add(new Area(new Rectangle2D.Float(d * 0.34f - pw / 2f, d * 0.12f, pw, d * 0.26f)));
        a.add(new Area(new Rectangle2D.Float(d * 0.66f - pw / 2f, d * 0.12f, pw, d * 0.26f)));
        BasicStroke cable = new BasicStroke(Math.max(1.5f, d * 0.12f),
                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        a.add(new Area(cable.createStrokedShape(new Line2D.Float(d * 0.5f, d * 0.62f, d * 0.5f, d * 0.88f))));
        return a;
    }
}
