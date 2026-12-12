package com.dan.oradev.vector;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JPanel;

/**
 * Eine Reihe von Knöpfen, rechtsbündig. Reicht die Breite nicht, bricht sie in
 * weitere Zeilen um und wird entsprechend höher: Neben der Karte ist die
 * Ansicht schmal, und kein Knopf darf dabei verschwinden.
 */
final class ButtonRow extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int GAP = 8;
    private int laidOutFor = -1;

    ButtonRow() {
        setOpaque(false);
        setLayout(new Rows());
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        if (width != laidOutFor) {
            // die Höhe hängt an der Breite: nach einer Breitenänderung neu fragen lassen
            laidOutFor = width;
            revalidate();
        }
    }

    /** Die sichtbaren Knöpfe, zeilenweise so verteilt, dass jede Zeile in {@code width} passt. */
    private List<List<Component>> rows(int width) {
        List<List<Component>> rows = new ArrayList<List<Component>>();
        List<Component> row = new ArrayList<Component>();
        int used = 0;
        for (Component c : getComponents()) {
            if (!c.isVisible()) {
                continue;
            }
            int w = c.getPreferredSize().width;
            if (!row.isEmpty() && used + GAP + w > width) {
                rows.add(row);
                row = new ArrayList<Component>();
                used = 0;
            }
            used += (row.isEmpty() ? 0 : GAP) + w;
            row.add(c);
        }
        if (!row.isEmpty()) {
            rows.add(row);
        }
        return rows;
    }

    private static int height(List<Component> row) {
        int h = 0;
        for (Component c : row) {
            h = Math.max(h, c.getPreferredSize().height);
        }
        return h;
    }

    /** @return wie viele Zeilen die Knöpfe gerade belegen */
    int getRowCount() {
        Insets in = getInsets();
        return rows(Math.max(1, getWidth() - in.left - in.right - 2 * GAP)).size();
    }

    private final class Rows implements LayoutManager {

        @Override
        public void addLayoutComponent(String name, Component comp) { }

        @Override
        public void removeLayoutComponent(Component comp) { }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            Insets in = getInsets();
            // vor der ersten Anordnung ist die Breite unbekannt: dann gilt eine Zeile
            int width = getWidth() <= 0 ? Integer.MAX_VALUE / 2 : Math.max(1, getWidth() - in.left - in.right - 2 * GAP);
            int h = 0;
            int w = 0;
            List<List<Component>> rows = rows(width);
            for (List<Component> row : rows) {
                h += height(row);
                int rw = 0;
                for (Component c : row) {
                    rw += c.getPreferredSize().width + GAP;
                }
                w = Math.max(w, rw + GAP);
            }
            h += Math.max(0, rows.size() - 1) * (GAP / 2);
            return new Dimension(getWidth() <= 0 ? w : Math.min(w, getWidth()), h + in.top + in.bottom);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return new Dimension(10, preferredLayoutSize(parent).height);
        }

        @Override
        public void layoutContainer(Container parent) {
            Insets in = getInsets();
            int width = Math.max(1, getWidth() - in.left - in.right - 2 * GAP);
            int y = in.top;
            for (List<Component> row : rows(width)) {
                int rh = height(row);
                int total = -GAP;
                for (Component c : row) {
                    total += c.getPreferredSize().width + GAP;
                }
                int x = Math.max(in.left + GAP, getWidth() - in.right - GAP - total);
                for (Component c : row) {
                    Dimension d = c.getPreferredSize();
                    int cw = Math.min(d.width, Math.max(10, getWidth() - in.right - GAP - x));
                    c.setBounds(x, y + (rh - d.height) / 2, cw, d.height);
                    x += d.width + GAP;
                }
                y += rh + GAP / 2;
            }
        }
    }
}
