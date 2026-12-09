package com.dan.oradev.ps;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.sheet.OutputView;

import java.awt.BorderLayout;
import java.awt.FontMetrics;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * Die PowerShell-Konsole: oben das Protokoll der Sitzung, unten eine
 * Eingabezeile mit der Eingabeaufforderung. Enter führt aus, Pfeil hoch und
 * runter blättern durch die bisherigen Eingaben.
 */
public final class PsConsoleView extends JPanel implements PsSession.Listener {

    private static final long serialVersionUID = 1L;
    private static final int MAX_HISTORY = 200;

    private final transient PsSession session;
    private final OutputView output = new OutputView();
    private final JLabel prompt = new JLabel("PS >");
    private final JTextField input = new JTextField();
    private final JPanel row = new JPanel(new BorderLayout(8, 0));
    private final transient List<String> history = new ArrayList<String>();
    private int historyAt;

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public PsConsoleView(PsSession session) {
        super(new BorderLayout());
        this.session = session;
        output.showLog(session.getLog(), "PowerShell");
        row.setBorder(BorderFactory.createEmptyBorder(6, 12, 8, 12));
        row.add(prompt, BorderLayout.WEST);
        row.add(input, BorderLayout.CENTER);
        input.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        input.addActionListener(e -> submit());
        input.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_UP) {
                    recall(-1);
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_DOWN) {
                    recall(1);
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    input.setText("");
                    historyAt = history.size();
                }
            }
        });
        add(output, BorderLayout.CENTER);
        add(row, BorderLayout.SOUTH);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateWidth();
            }
        });
        session.addListener(this);
        applyTheme();
        stateChanged();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
        updateWidth();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        row.setBackground(FColors.blend(OraLook.bg(), OraLook.surface(), 0.5f));
        prompt.setFont(OraLook.mono(13f));
        prompt.setForeground(OraLook.primary());
        input.setFont(OraLook.mono(13f));
        input.setOpaque(false);
        input.setForeground(OraLook.text());
        input.setCaretColor(OraLook.text());
        input.setSelectionColor(FColors.withAlpha(OraLook.primary(), 110));
        input.setSelectedTextColor(OraLook.text());
        repaint();
    }

    /** Meldet der Sitzung, wie viele Zeichen in eine Zeile der Konsole passen. */
    private void updateWidth() {
        FontMetrics fm = getFontMetrics(OraLook.mono(12f));
        int w = getWidth() - 40;
        if (w > 100 && fm.charWidth('m') > 0) {
            session.setWidth(w / fm.charWidth('m'));
        }
    }

    /** Die Eingabezeile, damit Befehle den Fokus hineinsetzen können. */
    public JTextField getInput() { return input; }

    public String getPromptText() { return prompt.getText(); }

    /** Text des Protokolls (für Tests). */
    public String getTranscript() {
        return session.getLog().getText();
    }

    /** Führt die Eingabezeile aus (Enter). */
    public void submit() {
        String text = input.getText();
        if (text.trim().isEmpty()) {
            return;
        }
        if (session.run(text, text, "Konsole")) {
            if (history.isEmpty() || !history.get(history.size() - 1).equals(text)) {
                history.add(text);
                if (history.size() > MAX_HISTORY) {
                    history.remove(0);
                }
            }
            historyAt = history.size();
            input.setText("");
        }
    }

    /** Blättert in den bisherigen Eingaben: -1 zurück, +1 vor. */
    public void recall(int step) {
        if (history.isEmpty()) {
            return;
        }
        historyAt = Math.max(0, Math.min(history.size(), historyAt + step));
        input.setText(historyAt == history.size() ? "" : history.get(historyAt));
    }

    @Override
    public void stateChanged() {
        prompt.setText(session.getPrompt());
        String v = session.getVersion();
        output.setInfoText(session.isBusy() ? "läuft … Umschalt+F5 bricht ab"
                : session.isReady() ? "PowerShell " + v + " · Enter führt aus, Pfeil hoch holt frühere Eingaben"
                : "PowerShell startet mit der ersten Eingabe");
    }

    @Override
    public void status(String text) {
        // die Statuszeile des Hauptfensters zeigt es
    }
}
