package com.dan.oradev.editor;

import com.dan.fcodeeditor.FSyntaxTokenizer;
import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.CaretEvent;
import javax.swing.event.CaretListener;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditEvent;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.undo.UndoManager;

/**
 * SQL-Editor des Worksheets: Zeilennummern, Hervorhebung der aktuellen Zeile,
 * Fehlermarke, Rückgängig, Einrückung. Die Syntaxfarben kommen vom
 * {@link OraSqlTokenizer}; nach jeder Eingabe wird nur der Bereich neu
 * gefärbt, in dem sich die Tokens geändert haben, nicht das ganze Dokument.
 */
public class SqlEditor extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final String INDENT = "    ";

    private final Pane pane = new Pane();
    private final Gutter gutter = new Gutter();
    private final transient FSyntaxTokenizer tokenizer;
    private final transient UndoManager undo = new UndoManager();
    private final transient List<ChangeListener> textListeners = new ArrayList<ChangeListener>();
    private final transient List<ChangeListener> caretListeners = new ArrayList<ChangeListener>();
    private final transient Map<FTokenType, SimpleAttributeSet> styles =
            new EnumMap<FTokenType, SimpleAttributeSet>(FTokenType.class);
    private final SimpleAttributeSet plain = new SimpleAttributeSet();
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    private transient List<FToken> tokens = new ArrayList<FToken>();
    private int styledLength;
    private int dirtyFrom = Integer.MAX_VALUE;
    private int dirtyTo = -1;
    private boolean styling;
    private boolean highlightQueued;
    private boolean loading;
    private int errorLine = -1;
    private int restyledChars;

    public SqlEditor() {
        this(new OraSqlTokenizer());
    }

    /** Editor mit einer anderen Hervorhebung (etwa für PowerShell). */
    public SqlEditor(FSyntaxTokenizer tokenizer) {
        super(new BorderLayout());
        this.tokenizer = tokenizer;
        pane.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        FScrollPane scroll = new FScrollPane(pane);
        scroll.setBorder(null);
        scroll.setRowHeaderView(gutter);
        add(scroll, BorderLayout.CENTER);

        pane.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                edited(e.getOffset(), e.getOffset() + e.getLength());
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                edited(e.getOffset(), e.getOffset());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // nur Attributwechsel: die eigene Färbung
            }
        });
        pane.getDocument().addUndoableEditListener(new UndoableEditListener() {
            @Override
            public void undoableEditHappened(UndoableEditEvent e) {
                if (styling || loading) {
                    return;
                }
                if (e.getEdit() instanceof AbstractDocument.DefaultDocumentEvent
                        && ((AbstractDocument.DefaultDocumentEvent) e.getEdit()).getType()
                        == DocumentEvent.EventType.CHANGE) {
                    return;
                }
                undo.addEdit(e.getEdit());
            }
        });
        pane.addCaretListener(new CaretListener() {
            @Override
            public void caretUpdate(CaretEvent e) {
                pane.repaint();
                gutter.repaint();
                fire(caretListeners);
            }
        });
        installKeys();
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

    // ------------------------------------------------------------------ Text und Schreibmarke

    public String getText() {
        try {
            return pane.getDocument().getText(0, pane.getDocument().getLength());
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Setzt den Text neu; die Rückgängig-Liste beginnt danach leer. */
    public void setText(String text) {
        loading = true;
        try {
            pane.setText(text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n'));
        } finally {
            loading = false;
        }
        undo.discardAllEdits();
        pane.setCaretPosition(0);
        highlightNow();
        fire(textListeners);
    }

    public String getSelectedText() {
        String s = pane.getSelectedText();
        return s == null || s.isEmpty() ? null : s;
    }

    public int getSelectionStart() { return pane.getSelectionStart(); }
    public int getSelectionEnd() { return pane.getSelectionEnd(); }
    public int getCaretPosition() { return pane.getCaretPosition(); }

    public void setCaretPosition(int offset) {
        pane.setCaretPosition(Math.max(0, Math.min(offset, pane.getDocument().getLength())));
    }

    public void select(int start, int end) {
        int len = pane.getDocument().getLength();
        pane.select(Math.max(0, Math.min(start, len)), Math.max(0, Math.min(end, len)));
    }

    /** Ersetzt die Auswahl bzw. fügt an der Schreibmarke ein. */
    public void insert(String text) {
        pane.replaceSelection(text);
    }

    /** Zeile der Schreibmarke, ab 1. */
    public int getCaretLine() {
        return lineOf(pane.getCaretPosition()) + 1;
    }

    /** Spalte der Schreibmarke, ab 1. */
    public int getCaretColumn() {
        Element root = pane.getDocument().getDefaultRootElement();
        int pos = pane.getCaretPosition();
        return pos - root.getElement(root.getElementIndex(pos)).getStartOffset() + 1;
    }

    public int getLineCount() {
        return pane.getDocument().getDefaultRootElement().getElementCount();
    }

    private int lineOf(int offset) {
        return pane.getDocument().getDefaultRootElement().getElementIndex(offset);
    }

    /** Markiert die Zeile zu einer Textstelle als fehlerhaft und setzt die Schreibmarke dorthin. */
    public void markError(int offset) {
        int len = pane.getDocument().getLength();
        int pos = Math.max(0, Math.min(offset, len));
        errorLine = lineOf(pos);
        pane.setCaretPosition(pos);
        scrollToCaret();
        pane.repaint();
        gutter.repaint();
    }

    public void clearError() {
        if (errorLine >= 0) {
            errorLine = -1;
            pane.repaint();
            gutter.repaint();
        }
    }

    /** Fehlerzeile ab 1 oder 0, wenn keine markiert ist. */
    public int getErrorLine() {
        return errorLine + 1;
    }

    private void scrollToCaret() {
        int line = lineOf(pane.getCaretPosition());
        int lh = pane.lineHeight();
        pane.scrollRectToVisible(new Rectangle(0, pane.getInsets().top + line * lh, 10, lh * 2));
    }

    public boolean isEditable() { return pane.isEditable(); }

    /** Nur lesend: für DDL-Ansichten und fremde Quelltexte. */
    public void setEditable(boolean editable) {
        pane.setEditable(editable);
    }

    public boolean canUndo() { return undo.canUndo(); }

    public void undo() {
        if (undo.canUndo()) {
            undo.undo();
        }
    }

    public void redo() {
        if (undo.canRedo()) {
            undo.redo();
        }
    }

    /** Eigene Bezeichner (z. B. Tabellennamen) hervorheben. */
    public void setCustomWords(Collection<String> names) {
        if (!(tokenizer instanceof OraSqlTokenizer)) {
            return;
        }
        ((OraSqlTokenizer) tokenizer).setCustomWords(names);
        tokens = new ArrayList<FToken>();
        styledLength = 0;
        highlightNow();
    }

    public void addTextListener(ChangeListener l) { textListeners.add(l); }
    public void addCaretListener(ChangeListener l) { caretListeners.add(l); }

    private void fire(List<ChangeListener> list) {
        ChangeEvent ev = new ChangeEvent(this);
        for (ChangeListener l : new ArrayList<ChangeListener>(list)) {
            l.stateChanged(ev);
        }
    }

    @Override
    public void requestFocus() {
        pane.requestFocus();
    }

    @Override
    public boolean requestFocusInWindow() {
        return pane.requestFocusInWindow();
    }

    /** Die Textkomponente, etwa um ihr den Fokus zu geben oder Tasten zu binden. */
    public JTextPane getTextComponent() {
        return pane;
    }

    // ------------------------------------------------------------------ Färbung

    private void edited(int from, int to) {
        dirtyFrom = Math.min(dirtyFrom, from);
        dirtyTo = Math.max(dirtyTo, to);
        if (errorLine >= 0) {
            errorLine = -1;
            gutter.repaint();
        }
        gutter.revalidate();
        gutter.repaint();
        if (loading) {
            return;
        }
        fire(textListeners);
        if (!highlightQueued) {
            // Während der Dokument-Benachrichtigung darf das Dokument nicht geändert werden.
            highlightQueued = true;
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    highlightNow();
                }
            });
        }
    }

    /** Färbt den Bereich neu, in dem sich die Tokens gegenüber dem letzten Stand geändert haben. */
    public final void highlightNow() {
        highlightQueued = false;
        String text = getText();
        List<FToken> now = tokenizer.tokenize(text);
        List<FToken> old = tokens;
        int len = text.length();
        int delta = len - styledLength;

        int p = 0;
        while (p < old.size() && p < now.size() && same(old.get(p), now.get(p), 0)) {
            p++;
        }
        int so = old.size() - 1;
        int sn = now.size() - 1;
        while (so >= p && sn >= p && same(old.get(so), now.get(sn), delta)) {
            so--;
            sn--;
        }
        int from = p > 0 ? now.get(p - 1).getEnd() : 0;
        int to = sn + 1 < now.size() ? now.get(sn + 1).getStart() : len;
        if (dirtyTo >= 0) {
            from = Math.min(from, dirtyFrom);
            to = Math.max(to, dirtyTo);
        }
        from = Math.max(0, Math.min(from, len));
        to = Math.max(from, Math.min(to, len));

        StyledDocument doc = pane.getStyledDocument();
        styling = true;
        try {
            if (to > from) {
                doc.setCharacterAttributes(from, to - from, plain, true);
                for (int i = firstTokenEndingAfter(now, from); i < now.size(); i++) {
                    FToken t = now.get(i);
                    if (t.getStart() >= to) {
                        break;
                    }
                    SimpleAttributeSet a = styles.get(t.getType());
                    if (a != null) {
                        doc.setCharacterAttributes(t.getStart(), t.getLength(), a, true);
                    }
                }
            }
        } finally {
            styling = false;
        }
        restyledChars = to - from;
        tokens = now;
        styledLength = len;
        dirtyFrom = Integer.MAX_VALUE;
        dirtyTo = -1;
    }

    /** Wie viele Zeichen der letzte Färbedurchlauf angefasst hat (für Tests und Messungen). */
    public int getLastRestyledChars() {
        return restyledChars;
    }

    private static boolean same(FToken a, FToken b, int shift) {
        return a.getType() == b.getType() && a.getStart() + shift == b.getStart() && a.getEnd() + shift == b.getEnd();
    }

    private static int firstTokenEndingAfter(List<FToken> list, int offset) {
        int lo = 0;
        int hi = list.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).getEnd() <= offset) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private void applyTheme() {
        Font mono = OraLook.mono(13f);
        pane.setFont(mono);
        pane.setForeground(OraLook.text());
        pane.setCaretColor(OraLook.text());
        pane.setSelectionColor(FColors.withAlpha(OraLook.primary(), 90));
        pane.setSelectedTextColor(OraLook.text());
        setBackground(OraLook.bg());

        StyleConstants.setForeground(plain, OraLook.text());
        StyleConstants.setItalic(plain, false);
        style(FTokenType.KEYWORD, FColors.blend(OraLook.primary(), Color.WHITE, 0.18f), false);
        style(FTokenType.STRING, OraLook.syntaxString(), false);
        style(FTokenType.NUMBER, OraLook.syntaxNumber(), false);
        style(FTokenType.COMMENT, OraLook.muted(), true);
        style(FTokenType.OPERATOR, FColors.blend(OraLook.text(), OraLook.muted(), 0.5f), false);
        style(FTokenType.PUNCTUATION, FColors.blend(OraLook.text(), OraLook.muted(), 0.5f), false);
        style(FTokenType.KEY, OraLook.syntaxBind(), false);
        style(FTokenType.CUSTOM, FColors.blend(OraLook.primary(), OraLook.text(), 0.55f), false);

        tokens = new ArrayList<FToken>();
        styledLength = 0;
        highlightNow();
        gutter.revalidate();
        repaint();
    }

    private void style(FTokenType type, Color color, boolean italic) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, color);
        StyleConstants.setItalic(a, italic);
        styles.put(type, a);
    }

    // ------------------------------------------------------------------ Tasten

    private void installKeys() {
        int menu = InputEvent.CTRL_DOWN_MASK;
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_Z, menu), "oradev-undo", new Runnable() {
            @Override
            public void run() {
                undo();
            }
        });
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_Y, menu), "oradev-redo", new Runnable() {
            @Override
            public void run() {
                redo();
            }
        });
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0), "oradev-tab", new Runnable() {
            @Override
            public void run() {
                pane.replaceSelection(INDENT);
            }
        });
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "oradev-enter", new Runnable() {
            @Override
            public void run() {
                newLineKeepingIndent();
            }
        });
    }

    private void bind(KeyStroke key, String name, final Runnable action) {
        pane.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        pane.getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                if (pane.isEditable()) {
                    action.run();
                }
            }
        });
    }

    private void newLineKeepingIndent() {
        Element root = pane.getDocument().getDefaultRootElement();
        Element line = root.getElement(root.getElementIndex(pane.getSelectionStart()));
        StringBuilder lead = new StringBuilder("\n");
        try {
            String text = pane.getDocument().getText(line.getStartOffset(),
                    pane.getSelectionStart() - line.getStartOffset());
            for (int i = 0; i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t'); i++) {
                lead.append(text.charAt(i));
            }
        } catch (BadLocationException ex) {
            // dann eben ohne Einrückung
        }
        pane.replaceSelection(lead.toString());
    }

    // ------------------------------------------------------------------ Textfläche und Zeilenleiste

    /** Textfläche ohne Zeilenumbruch, die aktuelle Zeile und Fehlerzeile unterlegt. */
    private final class Pane extends JTextPane {
        private static final long serialVersionUID = 1L;

        Pane() {
            setOpaque(false);
        }

        int lineHeight() {
            return getFontMetrics(getFont()).getHeight();
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return getParent() == null || getUI().getPreferredSize(this).width <= getParent().getWidth();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            g.setColor(OraLook.bg());
            g.fillRect(clip.x, clip.y, clip.width, clip.height);
            int lh = lineHeight();
            int top = getInsets().top;
            if (hasFocus() || getSelectionStart() == getSelectionEnd()) {
                g.setColor(FColors.withAlpha(OraLook.primary(), 22));
                g.fillRect(0, top + lineOf(getCaretPosition()) * lh, getWidth(), lh);
            }
            if (errorLine >= 0) {
                g.setColor(FColors.withAlpha(OraLook.error(), 60));
                g.fillRect(0, top + errorLine * lh, getWidth(), lh);
            }
            super.paintComponent(g);
        }
    }

    /** Zeilennummern links neben dem Text; die Fehlerzeile trägt einen roten Punkt. */
    private final class Gutter extends JComponent {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(pane.getFont());
            int digits = Math.max(3, Integer.toString(getLineCount()).length());
            return new Dimension(fm.charWidth('0') * digits + 26, pane.getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                OraLook.hints(g2);
                Rectangle clip = g2.getClipBounds();
                g2.setColor(OraLook.surface());
                g2.fillRect(clip.x, clip.y, clip.width, clip.height);
                g2.setColor(OraLook.hairline());
                g2.drawLine(getWidth() - 1, clip.y, getWidth() - 1, clip.y + clip.height);

                g2.setFont(pane.getFont());
                FontMetrics fm = g2.getFontMetrics();
                int lh = fm.getHeight();
                Insets in = pane.getInsets();
                int first = Math.max(0, (clip.y - in.top) / lh);
                int last = Math.min(getLineCount() - 1, (clip.y + clip.height - in.top) / lh);
                int caretLine = lineOf(pane.getCaretPosition());
                for (int line = first; line <= last; line++) {
                    String num = Integer.toString(line + 1);
                    int y = in.top + line * lh + fm.getAscent();
                    if (line == errorLine) {
                        g2.setColor(OraLook.error());
                        g2.fillOval(6, in.top + line * lh + lh / 2 - 4, 8, 8);
                    }
                    g2.setColor(line == caretLine ? OraLook.text() : OraLook.muted());
                    g2.drawString(num, getWidth() - 8 - fm.stringWidth(num), y);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
