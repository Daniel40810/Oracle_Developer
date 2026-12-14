package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;

/** Blatt mit Eselsohr und Codezeilen: Symbol für „Worksheet exportieren“ (PDF). */
public class FIconCustomPdf implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        float l = d * 0.18f;
        float t = d * 0.10f;
        float r = d * 0.82f;
        float b = d * 0.90f;
        float ear = d * 0.20f;

        GeneralPath page = new GeneralPath();
        page.moveTo(l, t);
        page.lineTo(r - ear, t);
        page.lineTo(r, t + ear);
        page.lineTo(r, b);
        page.lineTo(l, b);
        page.closePath();
        Shape shape = page;

        g2.setPaint(FIconPaint.liquid(d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f));
        g2.fill(shape);
        Shape oldClip = g2.getClip();
        g2.clip(shape);
        FIconPaint.shine(g2, d * 0.1f, d * 0.1f, d * 0.8f, d * 0.8f);
        g2.setClip(oldClip);
        FIconPaint.rim(g2, shape, Math.max(1f, d * 0.04f));

        // umgeschlagene Ecke
        GeneralPath fold = new GeneralPath();
        fold.moveTo(r - ear, t);
        fold.lineTo(r - ear, t + ear);
        fold.lineTo(r, t + ear);
        fold.closePath();
        g2.setColor(FIconPaint.INK);
        g2.fill(fold);

        // Codezeilen, eingerückt wie ein Skript
        Stroke old = g2.getStroke();
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.08f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        float x0 = d * 0.31f;
        g2.draw(new Line2D.Float(x0, d * 0.47f, d * 0.66f, d * 0.47f));
        g2.draw(new Line2D.Float(x0 + d * 0.09f, d * 0.61f, d * 0.70f, d * 0.61f));
        g2.draw(new Line2D.Float(x0, d * 0.75f, d * 0.54f, d * 0.75f));
        g2.setStroke(old);
    }
}
