package com.dan.oradev.sheet;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.StyledDocument;

/** Ausgabe-Ansicht: Skriptausgabe, Rückmeldungen und DBMS-Output des aktiven Worksheets. */
public class OutputView extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JTextPane pane = new JTextPane();
    private final JLabel info = new JLabel(" ");
    private final JPanel footer = new JPanel(new BorderLayout());
    private final FButton export = new FButton("Exportieren …");
    private transient OutputLog log;
    private transient Runnable exportAction;
    private final transient ChangeListener protocolListener = e -> syncExport();
    private final transient DocumentListener follow = new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent e) {
            pane.setCaretPosition(pane.getDocument().getLength());
        }

        @Override
        public void removeUpdate(DocumentEvent e) { }

        @Override
        public void changedUpdate(DocumentEvent e) { }
    };
    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    public OutputView() {
        super(new BorderLayout());
        pane.setEditable(false);
        pane.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        FScrollPane scroll = new FScrollPane(pane);
        scroll.setBorder(null);

        FButton clear = new FButton("Leeren");
        clear.setVariant(FButtonVariant.GHOST);
        clear.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (log != null) {
                    log.clear();
                }
            }
        });
        export.setVariant(FButtonVariant.GHOST);
        export.setToolTipText("Die Läufe dieser Ausgabe als Bericht speichern (PDF, HTML oder Excel)");
        export.setVisible(false);
        export.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (exportAction != null) {
                    exportAction.run();
                }
            }
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(export);
        buttons.add(clear);
        info.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));
        footer.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 6));
        footer.add(info, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);

        add(scroll, BorderLayout.CENTER);
        add(footer, BorderLayout.SOUTH);
        applyTheme();
        showLog(null, null);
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

    /** Zeigt die Ausgabe eines Worksheets; {@code null} zeigt eine leere Fläche. */
    public void showLog(OutputLog next, String title) {
        if (log != null) {
            log.getDocument().removeDocumentListener(follow);
            log.getProtocol().removeChangeListener(protocolListener);
        }
        log = next;
        if (next != null) {
            next.getProtocol().addChangeListener(protocolListener);
        }
        syncExport();
        StyledDocument doc = next == null ? new DefaultStyledDocument() : next.getDocument();
        pane.setDocument(doc);
        if (next != null) {
            doc.addDocumentListener(follow);
        }
        pane.setCaretPosition(doc.getLength());
        info.setText(next == null ? "Kein Worksheet aktiv" : "Ausgabe von " + title);
    }

    /**
     * Knopf „Exportieren …“: zeigt ihn und legt fest, was er tut. Ohne Aktion
     * (Konsole) bleibt er verborgen; ohne Lauf im Protokoll ist er gesperrt.
     */
    public void setExportAction(Runnable action) {
        exportAction = action;
        export.setVisible(action != null);
        syncExport();
    }

    public FButton getExportButton() {
        return export;
    }

    private void syncExport() {
        export.setEnabled(exportAction != null && log != null && !log.getProtocol().isEmpty());
    }

    /** Text links in der Fußzeile (die Konsole zeigt dort den Zustand der Sitzung). */
    public void setInfoText(String text) {
        info.setText(text);
    }

    public String getText() {
        return pane.getText();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        pane.setBackground(OraLook.bg());
        pane.setForeground(OraLook.text());
        pane.setCaretColor(OraLook.text());
        pane.setFont(OraLook.mono(12f));
        footer.setBackground(OraLook.surface());
        info.setForeground(OraLook.muted());
        info.setFont(OraLook.font(FFontRole.CAPTION));
        repaint();
    }
}
