package com.dan.oradev.conn;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FPasswordfield;
import com.dan.ftextfield.FTextfield;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Eingabemaske für ein Verbindungsprofil; ohne Dialog-Rahmen, damit sie prüfbar bleibt. */
public class ConnectionForm extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Farbmarken zur Auswahl: Türkis, Weinrot, Messing, Blau, Grün, Violett. */
    public static final String[] TAG_COLORS = {
        "#00B5AD", "#8B0024", "#C9A227", "#3B82C4", "#4CC38A", "#9B6BD3"
    };

    private static final Color WARN = new Color(0xC9A227);

    private final FTextfield name = field("Name");
    private final FTextfield host = field("Host");
    private final FTextfield port = field("Port");
    private final FTextfield service = field("Service-Name / SID");
    private final FComboBox serviceKind = new FComboBox(new Object[] {"Service-Name", "SID"});
    private final FTextfield user = field("Benutzer");
    private final FComboBox role = new FComboBox(ConnectionRole.values());
    private final FPasswordfield password = new FPasswordfield();
    private final FCheckBox savePassword = new FCheckBox("Passwort merken");
    private final TagPicker tagPicker = new TagPicker();
    private final FComboBox claude = new FComboBox(ClaudeAccess.values());
    private final FLabel claudeHint = new FLabel(" ");
    private final FLabel status = new FLabel(" ");

    private String profileId;

    public ConnectionForm() {
        super(new GridBagLayout());
        setOpaque(false);
        password.setLabelText("Passwort");
        status.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));

        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 6, 6, 6);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        c.gridy = 0; c.gridx = 0; c.gridwidth = 2;
        add(name, c);
        c.gridwidth = 1;

        c.gridy = 1; c.gridx = 0; c.weightx = 1;
        add(host, c);
        c.gridx = 1; c.weightx = 0.4;
        add(port, c);

        c.gridy = 2; c.gridx = 0; c.weightx = 1;
        add(service, c);
        c.gridx = 1; c.weightx = 0.4;
        add(serviceKind, c);

        c.gridy = 3; c.gridx = 0; c.weightx = 1;
        add(user, c);
        c.gridx = 1; c.weightx = 0.4;
        add(role, c);

        c.gridy = 4; c.gridx = 0; c.weightx = 1;
        add(password, c);
        c.gridx = 1; c.weightx = 0.4;
        add(savePassword, c);

        c.gridy = 5; c.gridx = 0; c.gridwidth = 2; c.weightx = 1;
        add(claude, c);
        c.gridy = 6;
        c.insets = new Insets(0, 10, 6, 6);
        add(claudeHint, c);

        c.gridy = 7;
        c.insets = new Insets(6, 6, 6, 6);
        add(tagPicker, c);

        c.gridy = 8;
        add(status, c);

        // Füllzeile: hält die Felder oben, wenn der Dialog höher ist als die Maske
        c.gridy = 9; c.weighty = 1; c.fill = GridBagConstraints.BOTH;
        JPanel filler = new JPanel();
        filler.setOpaque(false);
        add(filler, c);

        claudeHint.setHorizontalAlignment(FLabel.LEFT);
        claudeHint.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        claude.addActionListener(e -> showClaudeHint());
        role.addActionListener(e -> showClaudeHint());
        savePassword.addActionListener(e -> showClaudeHint());
        user.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { showClaudeHint(); }

            @Override
            public void removeUpdate(DocumentEvent e) { showClaudeHint(); }

            @Override
            public void changedUpdate(DocumentEvent e) { }
        });

        setProfile(new ConnectionProfile());
    }

    private static FTextfield field(String label) {
        FTextfield f = new FTextfield();
        f.setLabelText(label);
        return f;
    }

    /** Füllt die Maske; das Passwortfeld bleibt leer. */
    public void setProfile(ConnectionProfile p) {
        profileId = p.getId();
        name.setText(p.getName());
        host.setText(p.getHost());
        port.setText(Integer.toString(p.getPort()));
        service.setText(p.getService());
        serviceKind.setSelectedIndex(p.isSid() ? 1 : 0);
        user.setText(p.getUser());
        role.setSelectedItem(p.getRole());
        savePassword.setSelected(p.isSavePassword());
        tagPicker.setSelectedColor(p.getColorHex());
        claude.setSelectedItem(p.getClaudeAccess());
        showClaudeHint();
        password.setText("");
        setStatus(" ", null);
    }

    /**
     * Liest die Maske in ein Profil.
     *
     * @throws IllegalArgumentException mit lesbarer Meldung, wenn etwas fehlt
     */
    public ConnectionProfile collect() {
        ConnectionProfile p = new ConnectionProfile(profileId);
        p.setName(name.getText());
        p.setHost(host.getText());
        try {
            p.setPort(Integer.parseInt(port.getText().trim()));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Port muss eine Zahl sein");
        }
        p.setService(service.getText());
        p.setSid(serviceKind.getSelectedIndex() == 1);
        p.setUser(user.getText());
        p.setRole(selectedRole());
        p.setSavePassword(savePassword.isSelected());
        p.setClaudeAccess(selectedAccess());
        p.setColorHex(tagPicker.getSelectedColor());
        String problem = p.validate();
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        return p;
    }

    private ConnectionRole selectedRole() {
        Object r = role.getSelectedItem();
        return r instanceof ConnectionRole ? (ConnectionRole) r : ConnectionRole.DEFAULT;
    }

    private ClaudeAccess selectedAccess() {
        Object a = claude.getSelectedItem();
        return a instanceof ClaudeAccess ? (ClaudeAccess) a : ClaudeAccess.OFF;
    }

    /** Sagt unter der Auswahl, was sie bedeutet und was ihr noch fehlt. */
    private void showClaudeHint() {
        ConnectionProfile p = new ConnectionProfile();
        p.setUser(user.getText());
        p.setRole(selectedRole());
        ClaudeAccess chosen = selectedAccess();
        String text;
        boolean warn = false;
        if (chosen == ClaudeAccess.OFF) {
            text = "Claude sieht diese Verbindung nicht.";
        } else if (chosen != chosen.atMost(p.getClaudeLimit())) {
            text = "Bei SYSTEM, SYS und Anmelderollen gilt höchstens „Struktur“; so wird gespeichert.";
            warn = true;
        } else if (!savePassword.isSelected()) {
            text = "Dafür muss „Passwort merken“ an sein; Claude kann nicht nach dem Passwort fragen.";
            warn = true;
        } else if (chosen == ClaudeAccess.STRUCTURE) {
            text = "Claude liest Objekte, Spalten, Quelltext und DDL, keine Zeilen.";
        } else {
            text = "Wie „Struktur“; lesende Abfragen kommen mit dem Werkzeug „abfrage“ dazu.";
        }
        claudeHint.setText(text);
        claudeHint.setForeground(warn ? WARN : FTheme.getInstance().getTextMuted());
    }

    /** Der Hinweis unter der Freigabe für Claude (Tests). */
    public String getClaudeHint() {
        return claudeHint.getText();
    }

    /** Eingegebenes Passwort; leeres Feld ergibt {@code null}. */
    public char[] getPassword() {
        char[] pw = password.getPassword();
        return pw == null || pw.length == 0 ? null : pw;
    }

    public void setPasswordText(String text) {
        password.setText(text);
    }

    public void setStatus(String text, Color color) {
        status.setText(text == null || text.isEmpty() ? " " : text);
        status.setForeground(color == null ? FTheme.getInstance().getTextMuted() : color);
    }

    public String getStatusText() {
        return status.getText();
    }

    public FTextfield getNameField() {
        return name;
    }

    /** Reihe runder Farbmarken; die gewählte trägt einen Ring. */
    private static final class TagPicker extends JComponent {
        private static final long serialVersionUID = 1L;
        private static final int D = 22;
        private static final int STEP = 34;
        private static final int LABEL_W = 96;

        private String selected = TAG_COLORS[0];

        TagPicker() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int idx = (e.getX() - LABEL_W + (STEP - D) / 2) / STEP;
                    if (e.getX() >= LABEL_W - 6 && idx >= 0 && idx < TAG_COLORS.length) {
                        selected = TAG_COLORS[idx];
                        repaint();
                    }
                }
            });
        }

        String getSelectedColor() {
            return selected;
        }

        void setSelectedColor(String hex) {
            selected = hex == null ? TAG_COLORS[0] : hex;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(LABEL_W + TAG_COLORS.length * STEP, 36);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FTheme t = FTheme.getInstance();
                g2.setFont(t.getFont(FFontRole.CAPTION));
                g2.setColor(t.getTextMuted());
                int base = (getHeight() + g2.getFontMetrics().getAscent() - g2.getFontMetrics().getDescent()) / 2;
                g2.drawString("Farbmarke", 4, base);
                int y = (getHeight() - D) / 2;
                for (int i = 0; i < TAG_COLORS.length; i++) {
                    int x = LABEL_W + i * STEP;
                    Color col = FColors.hex(TAG_COLORS[i]);
                    g2.setColor(col);
                    g2.fillOval(x, y, D, D);
                    if (TAG_COLORS[i].equalsIgnoreCase(selected)) {
                        g2.setStroke(new BasicStroke(2f));
                        g2.setColor(t.getText());
                        g2.drawOval(x - 4, y - 4, D + 8, D + 8);
                    }
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
