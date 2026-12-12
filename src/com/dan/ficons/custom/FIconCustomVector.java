package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;

/** Eine Fläche mit vier Stützpunkten an den Ecken: Symbol für Vektordaten. */
public class FIconCustomVector implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        // ein unregelmäßiges Viereck, wie eine Flurkarte es zeigt
        float[][] p = {{0.20f, 0.30f}, {0.72f, 0.18f}, {0.82f, 0.70f}, {0.30f, 0.80f}};
        Path2D.Float poly = new Path2D.Float();
        for (int i = 0; i < p.length; i++) {
            if (i == 0) {
                poly.moveTo(p[i][0] * d, p[i][1] * d);
            } else {
                poly.lineTo(p[i][0] * d, p[i][1] * d);
            }
        }
        poly.closePath();
        float node = Math.max(2f, d * 0.20f);
        // Fläche und Stützpunkte als eine Form, damit Füllung und Glanz über alles laufen
        Area shape = new Area(poly);
        for (float[] q : p) {
            shape.add(new Area(new Ellipse2D.Float(q[0] * d - node / 2, q[1] * d - node / 2, node, node)));
        }
        g2.setPaint(FIconPaint.liquidDiagonal(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));
        // helle Kerne in den Stützpunkten und eine feine Kante dazwischen
        g2.setColor(FIconPaint.alpha(FIconPaint.INK, 215));
        float core = node * 0.46f;
        for (float[] q : p) {
            g2.fill(new Ellipse2D.Float(q[0] * d - core / 2, q[1] * d - core / 2, core, core));
        }
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.05f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(FIconPaint.alpha(FIconPaint.INK, 120));
        g2.draw(poly);
    }
}
