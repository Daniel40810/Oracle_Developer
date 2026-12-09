package com.dan.oradev.app;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;

import javax.swing.BorderFactory;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;


/** Kurzwege zum aktuellen {@link FTheme}; die App-Flächen lesen ihre Farben nur hier. */
public final class OraLook {

    private static String monoFamily;

    private OraLook() { }

    private static FTheme t() {
        return FTheme.getInstance();
    }

    public static Color bg() { return t().getBackground(); }
    public static Color surface() { return t().getSurface(); }
    public static Color primary() { return t().getPrimary(); }
    public static Color accent() { return t().getAccent(); }
    public static Color text() { return t().getText(); }
    public static Color muted() { return t().getTextMuted(); }
    public static Color rim() { return t().getGlassRim(); }

    /** Feine Trennlinie passend zum Theme. */
    public static Color hairline() {
        return FColors.withAlpha(t().getGlassRim(), 60);
    }

    /** Kontextmenü in den Farben des Themas. */
    public static JPopupMenu popup() {
        JPopupMenu menu = new JPopupMenu();
        menu.setBackground(surface());
        menu.setBorder(BorderFactory.createLineBorder(FColors.withAlpha(rim(), 60)));
        return menu;
    }

    /** Menüeintrag in den Farben des Themas. */
    public static JMenuItem menuItem(String text, Runnable action) {
        JMenuItem mi = new JMenuItem(text);
        mi.setOpaque(true);
        mi.setBackground(surface());
        mi.setForeground(text());
        mi.setFont(font(FFontRole.BODY));
        mi.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 16));
        mi.addActionListener(e -> action.run());
        return mi;
    }

    public static Color ok() { return new Color(0x4CC38A); }
    public static Color warn() { return new Color(0xE8A33D); }
    public static Color error() { return new Color(0xE5566B); }

    private static boolean nautik() {
        return Thema.aktuell() == Thema.NAUTIK;
    }

    /** Farben des Editors für Zeichenketten, Zahlen und Bind-Variablen, je Thema. */
    public static Color syntaxString() { return new Color(nautik() ? 0x78BEDC : 0xE2A35A); }
    public static Color syntaxNumber() { return new Color(nautik() ? 0xD98C6A : 0x7FC3DF); }
    public static Color syntaxBind() { return new Color(nautik() ? 0xB9C7A0 : 0xB48EE8); }

    public static Font font(FFontRole role) {
        return t().getFont(role);
    }

    /** Dicktengleiche Schrift für Protokoll und (später) Editor. */
    public static Font mono(float size) {
        if (monoFamily == null) {
            monoFamily = Font.MONOSPACED;
            if (!GraphicsEnvironment.isHeadless()) {
                String[] wanted = {"JetBrains Mono", "Cascadia Mono", "Consolas"};
                String[] have = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
                outer:
                for (String w : wanted) {
                    for (String h : have) {
                        if (h.equalsIgnoreCase(w)) {
                            monoFamily = h;
                            break outer;
                        }
                    }
                }
            }
        }
        return new Font(monoFamily, Font.PLAIN, 12).deriveFont(size);
    }

    public static void hints(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }
}
