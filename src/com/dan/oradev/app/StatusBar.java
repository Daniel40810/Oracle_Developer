package com.dan.oradev.app;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.conn.OraSession;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Statuszeile: links die letzte Meldung, rechts die aktive Sitzung und das Theme. Vor der Meldung kann ein anklickbarer Hinweis stehen,
 * der bleibt, bis er erledigt ist.
 */
public class StatusBar extends JComponent {

    private static final long serialVersionUID = 1L;

    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            repaint();
        }
    };

    /** Klick auf den Hinweis; ein Menü gehört über {@code (x, 0)}. */
    public interface NoticeHandler {
        void clicked(JComponent anchor, int x);
    }

    private static final int NOTICE_X = 8;

    private String message = "Bereit";
    private String notice = "";
    private String noticeTip;
    private transient NoticeHandler noticeHandler;
    private String sessionText = "";
    private Color sessionColor;
    private String themeName = "";
    private String position = "";

    public StatusBar() {
        setOpaque(true);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && overNotice(e)) {
                    clickNotice();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean over = overNotice(e);
                setCursor(over ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
                setToolTipText(over ? noticeTip : null);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    /** Ein bleibender Hinweis links; leer nimmt ihn weg. */
    public void setNotice(String text, String tip, NoticeHandler handler) {
        notice = text == null ? "" : text;
        noticeTip = tip;
        noticeHandler = handler;
        repaint();
    }

    public String getNotice() {
        return notice;
    }

    /** Wie ein Klick auf den Hinweis. */
    public void clickNotice() {
        if (!notice.isEmpty() && noticeHandler != null) {
            noticeHandler.clicked(this, NOTICE_X);
        }
    }

    private int noticeWidth() {
        return notice.isEmpty() ? 0 : getFontMetrics(OraLook.font(FFontRole.CAPTION)).stringWidth(notice) + 26;
    }

    private boolean overNotice(MouseEvent e) {
        return !notice.isEmpty() && e.getX() >= NOTICE_X && e.getX() < NOTICE_X + noticeWidth();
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
            g2.setClip(0, 0, Math.max(0, limit), h);
            int left = 12;
            if (!notice.isEmpty()) {
                int nw = noticeWidth();
                g2.setColor(FColors.withAlpha(OraLook.warn(), 56));
                g2.fillRoundRect(NOTICE_X, 4, nw, h - 8, h - 8, h - 8);
                g2.setColor(FColors.withAlpha(OraLook.warn(), 150));
                g2.drawRoundRect(NOTICE_X, 4, nw - 1, h - 9, h - 8, h - 8);
                g2.setColor(OraLook.text());
                g2.drawString(notice, NOTICE_X + 13, base);
                left = NOTICE_X + nw + 12;
            }
            g2.setColor(OraLook.muted());
            g2.drawString(message, left, base);
        } finally {
            g2.dispose();
        }
    }
}
