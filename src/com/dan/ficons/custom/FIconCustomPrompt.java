package com.dan.ficons.custom;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** Konsolenfenster mit Eingabezeichen: Symbol für PowerShell. */
public class FIconCustomPrompt implements FIcon {

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        float d = dim;
        Shape shape = new RoundRectangle2D.Float(d * 0.1f, d * 0.18f, d * 0.8f, d * 0.64f, d * 0.2f, d * 0.2f);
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
        Path2D.Float chevron = new Path2D.Float();
        chevron.moveTo(d * 0.27f, d * 0.37f);
        chevron.lineTo(d * 0.42f, d * 0.5f);
        chevron.lineTo(d * 0.27f, d * 0.63f);
        g2.draw(chevron);
        g2.draw(new Line2D.Float(d * 0.52f, d * 0.63f, d * 0.72f, d * 0.63f));
        g2.setStroke(old);
    }
}
