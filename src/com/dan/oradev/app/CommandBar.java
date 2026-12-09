package com.dan.oradev.app;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconButtonStyler;
import com.dan.ficons.FIconComponent;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.Befehl;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Befehlsleiste unter der Menüleiste: Symbol mit Beschriftung für die häufigen
 * Befehle. Jeder Eintrag ist ein {@link Befehl} aus dem Register des Steuerhauses.
 */
public class CommandBar extends JPanel {

    private static final long serialVersionUID = 1L;

    private final List<JLabel> captions = new ArrayList<JLabel>();
    private final List<Component> dividers = new ArrayList<Component>();
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    public CommandBar() {
        super(new FlowLayout(FlowLayout.LEFT, 4, 4));
        setOpaque(true);
        applyTheme();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    /** Hängt einen Befehl mit Symbol und kurzer Beschriftung an. */
    public void add(Befehl befehl, FIcon icon, String caption) {
        add(new Item(befehl, icon, caption));
        applyTheme();
    }

    /** Senkrechter Trennstrich zwischen zwei Gruppen. */
    public void addDivider() {
        Divider d = new Divider();
        dividers.add(d);
        add(d);
    }

    public int getItemCount() {
        return captions.size();
    }

    private void applyTheme() {
        setBackground(OraLook.surface());
        for (JLabel l : captions) {
            l.setFont(OraLook.font(FFontRole.CAPTION));
            l.setForeground(OraLook.muted());
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        g.setColor(OraLook.hairline());
        g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
    }

    /** Taste eines Befehls in lesbarer Form, z. B. {@code ctrl shift N} als „Strg+Umschalt+N". */
    static String describeShortcut(String taste) {
        if (taste == null || taste.trim().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : taste.trim().split("\\s+")) {
            String p = part.equalsIgnoreCase("ctrl") ? "Strg" : part.equalsIgnoreCase("shift") ? "Umschalt"
                    : part.equalsIgnoreCase("alt") ? "Alt" : part.equalsIgnoreCase("ENTER") ? "Enter" : part;
            sb.append(sb.length() == 0 ? "" : "+").append(p);
        }
        return sb.toString();
    }

    /** Ein Befehl: Symbol oben, Beschriftung darunter; die ganze Fläche ist klickbar. */
    private final class Item extends JPanel {
        private static final long serialVersionUID = 1L;

        private final JLabel caption;

        Item(final Befehl command, FIcon glyph, String text) {
            super(new BorderLayout(0, 0));
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            FIconComponent icon = new FIconComponent();
            icon.setIcon(glyph);
            FIconButtonStyler.toolbar().apply(icon);
            icon.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    command.ausfuehren();
                }
            });
            JPanel iconHolder = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
            iconHolder.setOpaque(false);
            iconHolder.add(icon);

            caption = new JLabel(text, SwingConstants.CENTER);
            captions.add(caption);

            String shortcut = describeShortcut(command.taste);
            String tip = shortcut.isEmpty() ? command.name : command.name + " (" + shortcut + ")";
            setToolTipText(tip);
            icon.setToolTipText(tip);
            caption.setToolTipText(tip);

            MouseAdapter click = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    command.ausfuehren();
                }
            };
            addMouseListener(click);
            caption.addMouseListener(click);

            add(iconHolder, BorderLayout.CENTER);
            add(caption, BorderLayout.SOUTH);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(Math.max(68, d.width + 10), d.height + 2);
        }
    }

    /** Senkrechter Trennstrich zwischen zwei Gruppen. */
    private static final class Divider extends Component {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(13, 44);
        }

        @Override
        public void paint(Graphics g) {
            Graphics2D g2 = (Graphics2D) g;
            g2.setColor(OraLook.hairline());
            g2.drawLine(getWidth() / 2, 4, getWidth() / 2, getHeight() - 4);
        }
    }
}
