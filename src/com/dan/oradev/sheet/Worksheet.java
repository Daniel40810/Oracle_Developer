package com.dan.oradev.sheet;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.sql.ResultCursor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Ein Worksheet: Editor, Bindung an ein Verbindungsprofil, die eigene Ausgabe
 * und das zuletzt geladene Ergebnis.
 */
public final class Worksheet {

    /** Klick auf die Verbindungsanzeige im Kopf des Worksheets. */
    public interface HeaderHandler {
        void chooseConnection(Worksheet sheet, JComponent anchor, int x, int y);
    }

    private final String id;
    private final int number;
    private final SqlEditor editor = new SqlEditor();
    private final OutputLog output = new OutputLog();
    private final Header header = new Header();
    private final JPanel component = new JPanel(new BorderLayout());

    private File file;
    private Charset charset = StandardCharsets.UTF_8;
    private String profileId;
    private String savedText = "";
    /** Zeitstempel und Größe der Datei beim Öffnen oder Speichern; -1: unbekannt. */
    private long diskModified = -1;
    private long diskLength = -1;
    private ResultCursor result;
    private boolean running;
    private String connectionLabel = "";
    private Color connectionColor;
    private String stateText = "";
    private HeaderHandler headerHandler;
    private Object customWordsOwner;

    Worksheet(String id, int number) {
        this.id = id;
        this.number = number;
        component.add(header, BorderLayout.NORTH);
        component.add(editor, BorderLayout.CENTER);
    }

    public String getId() { return id; }
    public int getNumber() { return number; }
    public SqlEditor getEditor() { return editor; }
    public OutputLog getOutput() { return output; }
    public JComponent getComponent() { return component; }

    public File getFile() { return file; }
    public void setFile(File file) { this.file = file; }
    public Charset getCharset() { return charset; }
    public void setCharset(Charset charset) { this.charset = charset; }

    /** Id des Verbindungsprofils, an das dieses Worksheet gebunden ist, oder {@code null}. */
    public String getProfileId() { return profileId; }
    public void setProfileId(String profileId) { this.profileId = profileId; }

    /** Die Wortliste, mit der der Editor zuletzt gefüttert wurde (vermeidet doppeltes Setzen). */
    Object getCustomWordsOwner() { return customWordsOwner; }
    void setCustomWordsOwner(Object owner) { this.customWordsOwner = owner; }

    public ResultCursor getResult() { return result; }
    public void setResult(ResultCursor result) { this.result = result; }

    public boolean isRunning() { return running; }

    /** Name ohne Änderungsmarke: Dateiname oder „SQL n". */
    public String getName() {
        return file != null ? file.getName() : "SQL " + number;
    }

    /** Tab-Titel; ungespeicherte Änderungen tragen einen Stern davor. */
    public String getTitle() {
        return isDirty() ? "* " + getName() : getName();
    }

    public boolean isDirty() {
        return !editor.getText().equals(savedText);
    }

    /** Merkt den aktuellen Text als gespeicherten Stand. */
    public void markSaved() {
        savedText = editor.getText();
    }

    /** Lädt Text als gespeicherten Stand (Datei geöffnet). */
    public void load(String text) {
        editor.setText(text);
        savedText = editor.getText();
    }

    /** Merkt Zeitstempel und Größe der Datei, wie sie jetzt auf der Platte liegt (nach Öffnen oder Speichern). */
    public void rememberDisk() {
        if (file != null && file.isFile()) {
            diskModified = file.lastModified();
            diskLength = file.length();
        } else {
            diskModified = -1;
            diskLength = -1;
        }
    }

    /** Wurde die Datei seit dem Öffnen oder Speichern auf der Platte geändert (anderer Zeitstempel oder Größe)? */
    public boolean isChangedOnDisk() {
        return file != null && file.isFile() && (file.lastModified() != diskModified || file.length() != diskLength);
    }

    void setHeaderHandler(HeaderHandler handler) {
        this.headerHandler = handler;
    }

    /** Aktualisiert die Verbindungsanzeige; {@code color == null} heißt „nicht verbunden". */
    void showConnection(String label, Color color) {
        connectionLabel = label == null ? "" : label;
        connectionColor = color;
        header.repaint();
    }

    void setRunning(boolean running, String text) {
        this.running = running;
        this.stateText = text == null ? "" : text;
        header.repaint();
    }

    void setStateText(String text) {
        this.stateText = text == null ? "" : text;
        header.repaint();
    }

    public String getStateText() { return stateText; }
    public String getConnectionLabel() { return connectionLabel; }

    /** Kopfzeile des Worksheets: links die Verbindung (anklickbar), rechts der Zustand. */
    private final class Header extends JComponent {
        private static final long serialVersionUID = 1L;
        private int chipWidth;

        private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
            @Override
            public void themeChanged(FTheme theme) {
                repaint();
            }
        };

        Header() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Verbindung dieses Worksheets wählen");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (headerHandler != null && e.getX() <= chipWidth + 16) {
                        headerHandler.chooseConnection(Worksheet.this, Header.this, 8, getHeight());
                    }
                }
            });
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

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 28);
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
                g2.drawLine(0, h - 1, w, h - 1);

                g2.setFont(OraLook.font(FFontRole.CAPTION));
                FontMetrics fm = g2.getFontMetrics();
                int base = (h + fm.getAscent() - fm.getDescent()) / 2;
                boolean on = connectionColor != null;
                String label = on ? connectionLabel : "Nicht verbunden";
                chipWidth = fm.stringWidth(label) + 48;
                Color dot = on ? connectionColor : OraLook.muted();
                g2.setColor(FColors.withAlpha(dot, on ? 48 : 24));
                g2.fillRoundRect(8, 4, chipWidth, h - 9, h - 9, h - 9);
                g2.setColor(dot);
                g2.fillOval(16, h / 2 - 4, 8, 8);
                g2.setColor(on ? OraLook.text() : OraLook.muted());
                g2.drawString(label, 30, base);
                int tx = 30 + fm.stringWidth(label) + 8;
                g2.setColor(OraLook.muted());
                g2.fillPolygon(new int[] {tx, tx + 8, tx + 4}, new int[] {h / 2 - 3, h / 2 - 3, h / 2 + 2}, 3);

                if (!stateText.isEmpty()) {
                    g2.setColor(running ? OraLook.warn() : OraLook.muted());
                    g2.drawString(stateText, w - 12 - fm.stringWidth(stateText), base);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
