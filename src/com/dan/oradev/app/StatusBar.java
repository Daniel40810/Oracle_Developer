package com.dan.oradev.app;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.conn.OraSession;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;

import javax.swing.JComponent;

/** Statuszeile: links die letzte Meldung, rechts die aktive Sitzung und das Theme. */
public class StatusBar extends JComponent {

    private static final long serialVersionUID = 1L;

    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            repaint();
        }
    };

    private String message = "Bereit";
    private String sessionText = "";
    private Color sessionColor;
    private String themeName = "";
    private String position = "";

    public StatusBar() {
        setOpaque(true);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message == null ? "" : message;
        repaint();
    }

    /** Nimmt eine überholte Meldung zurück, falls sie noch dasteht; jüngere Meldungen bleiben. */
    public void clear(String outdated) {
        if (outdated != null && !outdated.isEmpty() && outdated.equals(message)) {
            setMessage("Bereit");
        }
    }

    /** Zeigt die aktive Sitzung an; {@code null} heißt „nicht verbunden". */
    public void setSession(OraSession session) {
        if (session == null) {
            sessionText = "";
            sessionColor = null;
        } else {
            sessionText = session.describe();
            sessionColor = FColors.hex(session.getProfile().getColorHex());
        }
        repaint();
    }

    public String getSessionText() {
        return sessionText;
    }

    /** Zeile und Spalte des aktiven Worksheets; leer blendet die Anzeige aus. */
    public void setPosition(String position) {
        String p = position == null ? "" : position;
        if (!p.equals(this.position)) {
            this.position = p;
            repaint();
        }
    }

    public String getPosition() {
        return position;
    }

    public void setThemeName(String themeName) {
        this.themeName = themeName == null ? "" : themeName;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(400, 28);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            OraLook.hints(g2);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(OraLook.surface());
            g2.fillRect(0, 0, w, h);
            g2.setColor(OraLook.hairline());
            g2.drawLine(0, 0, w, 0);

            g2.setFont(OraLook.font(FFontRole.CAPTION));
            FontMetrics fm = g2.getFontMetrics();
            int base = (h + fm.getAscent() - fm.getDescent()) / 2;

            int right = w - 12;
            if (!themeName.isEmpty()) {
                right -= fm.stringWidth(themeName);
                g2.setColor(OraLook.muted());
                g2.drawString(themeName, right, base);
                right -= 18;
            }
            String st = sessionText.isEmpty() ? "Nicht verbunden" : sessionText;
            int stW = fm.stringWidth(st);
            int chipW = stW + 30;
            int chipX = right - chipW;
            Color dot = sessionColor == null ? OraLook.muted() : sessionColor;
            g2.setColor(FColors.withAlpha(dot, sessionColor == null ? 24 : 48));
            g2.fillRoundRect(chipX, 4, chipW, h - 8, h - 8, h - 8);
            g2.setColor(dot);
            g2.fillOval(chipX + 8, h / 2 - 4, 8, 8);
            g2.setColor(sessionColor == null ? OraLook.muted() : OraLook.text());
            g2.drawString(st, chipX + 22, base);

            int limit = chipX - 16;
            if (!position.isEmpty()) {
                int pw = fm.stringWidth(position);
                g2.setColor(OraLook.muted());
                g2.drawString(position, chipX - 18 - pw, base);
                limit = chipX - 36 - pw;
            }
            g2.setColor(OraLook.muted());
            g2.setClip(0, 0, Math.max(0, limit), h);
            g2.drawString(message, 12, base);
        } finally {
            g2.dispose();
        }
    }
}
