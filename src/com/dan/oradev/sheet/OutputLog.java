package com.dan.oradev.sheet;

import com.dan.fstyle.FColors;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.report.RunProtocol;
import com.dan.oradev.sql.RunListener;

import java.awt.Color;

import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/**
 * Die Ausgabe eines Worksheets: farbiger Text, den die Ausgabe-Ansicht
 * anzeigt, und daneben das Protokoll der Läufe ({@link RunProtocol}), aus
 * dem der Bericht entsteht.
 */
public final class OutputLog {

    private static final int MAX_CHARS = 400000;

    private final DefaultStyledDocument doc = new DefaultStyledDocument();
    private final RunProtocol protocol = new RunProtocol();

    /** Die Läufe seit dem letzten „Leeren“ (für den Export). */
    public RunProtocol getProtocol() {
        return protocol;
    }

    public StyledDocument getDocument() {
        return doc;
    }

    public void append(RunListener.Tone tone, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String t = text.endsWith("\n") ? text : text + "\n";
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, color(tone));
        try {
            doc.insertString(doc.getLength(), t, a);
            if (doc.getLength() > MAX_CHARS) {
                doc.remove(0, doc.getLength() - MAX_CHARS * 3 / 4);
            }
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Leert Text und Protokoll. */
    public void clear() {
        try {
            doc.remove(0, doc.getLength());
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
        protocol.clear();
    }

    public String getText() {
        try {
            return doc.getText(0, doc.getLength());
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Color color(RunListener.Tone tone) {
        switch (tone) {
            case OK:
                return OraLook.ok();
            case WARN:
                return OraLook.warn();
            case ERROR:
                return OraLook.error();
            case DBMS:
                return FColors.blend(OraLook.primary(), Color.WHITE, 0.25f);
            case INFO:
                return OraLook.muted();
            default:
                return OraLook.text();
        }
    }
}
