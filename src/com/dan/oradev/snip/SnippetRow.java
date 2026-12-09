package com.dan.oradev.snip;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;

/** Listenzeile eines Bausteins: Kürzel der Sprache, Name, darunter Gruppe und Beschreibung. */
final class SnippetRow extends JComponent implements ListCellRenderer<Snippet> {

    private static final long serialVersionUID = 1L;

    private final boolean withCategory;
    private transient Snippet snippet;
    private boolean selected;

    /**
     * @param withCategory ob die Gruppe vor der Beschreibung steht (sinnvoll, wenn die Liste mehrere Gruppen mischt)
     */
    SnippetRow(boolean withCategory) {
        this.withCategory = withCategory;
    }

    @Override
    public Component getListCellRendererComponent(JList<? extends Snippet> l, Snippet value, int index, boolean isSelected,
                                                  boolean cellHasFocus) {
        snippet = value;
        selected = isSelected;
        return this;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int h = getHeight();
            if (selected) {
                g2.setColor(FColors.withAlpha(OraLook.primary(), 60));
                g2.fillRoundRect(4, 2, getWidth() - 8, h - 4, 10, 10);
            }
            boolean ps = snippet.getLanguage() == Snippet.Language.POWERSHELL;
            g2.setColor(FColors.withAlpha(ps ? OraLook.primary() : OraLook.accent(), 90));
            g2.fillRoundRect(10, 11, 30, h - 22, 6, 6);
            g2.setFont(OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD, 10f));
            FontMetrics bf = g2.getFontMetrics();
            String badge = snippet.getLanguage().getBadge();
            g2.setColor(OraLook.text());
            g2.drawString(badge, 10 + (30 - bf.stringWidth(badge)) / 2, (h + bf.getAscent() - bf.getDescent()) / 2);
            Font body = OraLook.font(FFontRole.BODY);
            g2.setFont(snippet.isOwn() ? body.deriveFont(Font.BOLD) : body);
            g2.setColor(OraLook.text());
            g2.drawString(cut(g2.getFontMetrics(), snippet.getName(), getWidth() - 58), 50, h / 2 - 2);
            g2.setFont(OraLook.font(FFontRole.CAPTION));
            g2.setColor(OraLook.muted());
            String second = withCategory ? snippet.getCategory() + " · " + snippet.getDescription() : snippet.getDescription();
            g2.drawString(cut(g2.getFontMetrics(), second, getWidth() - 58), 50, h / 2 + 13);
        } finally {
            g2.dispose();
        }
    }

    private static String cut(FontMetrics fm, String s, int width) {
        if (width <= 10 || fm.stringWidth(s) <= width) {
            return s;
        }
        String t = s;
        while (t.length() > 1 && fm.stringWidth(t + "…") > width) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }
}
