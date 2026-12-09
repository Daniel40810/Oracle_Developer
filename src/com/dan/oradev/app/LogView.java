package com.dan.oradev.app;

import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FTheme;

import java.awt.BorderLayout;
import java.awt.Color;
import java.text.SimpleDateFormat;
import java.util.Date;

import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** Protokoll-Ansicht: zeigt die Einträge aus {@link AppLog} farbig nach Stufe. */
public class LogView extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JTextPane pane = new JTextPane();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss");
    private final transient AppLog.Listener logListener = new AppLog.Listener() {
        @Override
        public void logged(final AppLog.Entry entry) {
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    append(entry);
                }
            });
        }
    };
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            reload();
        }
    };

    public LogView() {
        super(new BorderLayout());
        pane.setEditable(false);
        pane.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 12, 8, 12));
        FScrollPane scroll = new FScrollPane(pane);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);
        reload();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        AppLog.addListener(logListener);
        FTheme.getInstance().addThemeListener(themeListener);
        reload();
    }

    @Override
    public void removeNotify() {
        AppLog.removeListener(logListener);
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    /** Baut den Inhalt aus dem Protokollpuffer neu auf (auch nach Theme-Wechsel). */
    public final void reload() {
        setBackground(OraLook.bg());
        pane.setBackground(OraLook.bg());
        pane.setCaretColor(OraLook.text());
        pane.setFont(OraLook.mono(12f));
        pane.setText("");
        for (AppLog.Entry e : AppLog.snapshot()) {
            append(e);
        }
    }

    public String getText() {
        return pane.getText();
    }

    private void append(AppLog.Entry e) {
        StyledDocument doc = pane.getStyledDocument();
        try {
            doc.insertString(doc.getLength(), clock.format(new Date(e.time)) + "  ", attr(OraLook.muted(), false));
            doc.insertString(doc.getLength(), pad(e.level.name()) + " ", attr(color(e.level), true));
            doc.insertString(doc.getLength(), e.text + "\n", attr(OraLook.text(), false));
            pane.setCaretPosition(doc.getLength());
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String pad(String s) {
        return s.length() >= 5 ? s : (s + "     ").substring(0, 5);
    }

    private static Color color(AppLog.Level level) {
        switch (level) {
            case OK:
                return OraLook.ok();
            case WARN:
                return OraLook.warn();
            case ERROR:
                return OraLook.error();
            default:
                return OraLook.primary();
        }
    }

    private static SimpleAttributeSet attr(Color c, boolean bold) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, c);
        StyleConstants.setBold(a, bold);
        return a;
    }
}
