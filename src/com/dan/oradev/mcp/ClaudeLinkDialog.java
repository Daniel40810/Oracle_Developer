package com.dan.oradev.mcp;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.ficons.FIconType;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftable.FScrollPane;
import com.dan.ftable.FTable;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.conn.ClaudeShare;
import com.dan.oradev.conn.ClaudeShares;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.steuerhaus.thema.Faerber;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.DefaultTableModel;

/**
 * „Claude-Anbindung …“: was freigegeben ist, der fertige Eintrag für Claude Desktop und die letzten Aufrufe. Eingetragen wird von Hand oder
 * über die Erweiterung ({@code .mcpb}); das Programm schreibt nichts in die Konfiguration von Claude Desktop.
 */
public final class ClaudeLinkDialog {

    private static final int CALLS = 100;
    private static final String PROGRAM = "OracleDeveloperMCP";

    private final FDialog dialog;
    private final List<ConnectionProfile> profiles;
    private final ClaudeShares shares;
    private final File journal;
    private final File program;
    private final DefaultTableModel released = model("Verbindung", "Anmeldung", "Freigabe");
    private final DefaultTableModel calls = model(McpJournal.COLUMNS);
    private final JLabel releasedHint = caption(" ");
    private final JLabel callsHint = caption(" ");
    private final JLabel message = caption(" ");
    private final JTextArea entry = new JTextArea();
    private final FButton copy = new FButton("Eintrag kopieren");
    private final FButton folder = new FButton("Ordner öffnen");

    /**
     * @param journal Ordner mit der Mitschrift des Servers
     * @param program der gebaute Server; {@code null}, wenn es ihn noch nicht gibt
     */
    public ClaudeLinkDialog(Window owner, List<ConnectionProfile> profiles, ClaudeShares shares, File journal, File program) {
        this.profiles = profiles;
        this.shares = shares;
        this.journal = journal;
        this.program = program;
        dialog = new FDialog(owner, "Claude-Anbindung", true);
        dialog.setLogoType(FIconType.DATABASE);
        FTheme th = FTheme.getInstance();

        entry.setEditable(false);
        entry.setFont(OraLook.mono(12f));
        entry.setBackground(th.getSurface());
        entry.setForeground(th.getText());
        entry.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        entry.setText(program == null ? "Der MCP-Server ist noch nicht gebaut: in NetBeans das Ant-Ziel „mcp“ starten." : OracleDeveloperMcp.entry(program.getPath()));
        FScrollPane entryScroll = new FScrollPane(entry);
        entryScroll.setBorder(BorderFactory.createEmptyBorder());
        entryScroll.setPreferredSize(new Dimension(700, 84));
        copy.setVariant(FButtonVariant.GHOST);
        folder.setVariant(FButtonVariant.GHOST);
        copy.setEnabled(program != null);
        folder.setEnabled(program != null);
        copy.addActionListener(e -> copy());
        folder.addActionListener(e -> openFolder());
        JPanel entryButtons = row(FlowLayout.LEFT);
        entryButtons.add(copy);
        entryButtons.add(folder);

        JPanel page = new JPanel(new GridBagLayout());
        page.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.fill = GridBagConstraints.BOTH;
        add(page, c, head("Freigegeben"), 0, 4, 0);
        add(page, c, releasedHint, 0, 4, 0);
        add(page, c, scroll(new FTable(released), 0.24, 0.3), 2, 16, 2);
        add(page, c, head("Eintrag für Claude Desktop"), 0, 4, 0);
        add(page, c, caption(program == null ? "Sobald er gebaut ist, steht hier der fertige Eintrag."
                : "Am einfachsten: „Ordner öffnen“, Doppelklick auf " + PROGRAM + ".mcpb. Oder von Hand unter „mcpServers“ einfügen:"), 0, 4, 0);
        add(page, c, entryScroll, 2, 6, 0);
        add(page, c, entryButtons, 0, 12, 0);
        add(page, c, head("Letzte Aufrufe"), 0, 4, 0);
        add(page, c, callsHint, 0, 4, 0);
        add(page, c, scroll(new FTable(calls), 0.21, 0.16, 0.16, 0.11, 0.12, 0.17), 2, 0, 3);

        FButton refresh = new FButton("Aktualisieren");
        refresh.setVariant(FButtonVariant.GHOST);
        refresh.addActionListener(e -> reload());
        FButton close = new FButton("Schließen");
        close.setVariant(FButtonVariant.PRIMARY);
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = row(FlowLayout.RIGHT);
        buttons.add(refresh);
        buttons.add(close);
        JPanel south = new JPanel(new BorderLayout(12, 0));
        south.setOpaque(false);
        south.add(message, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.EAST);

        JPanel content = dialog.getComponentPane();
        content.setLayout(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        content.add(page, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        dialog.setComponentPaneColor(th.getBackground());
        dialog.setPreferredDialogSize(new Dimension(780, 720));
        dialog.getRootPane().setDefaultButton(close);
        Faerber.faerbe(dialog.getRootPane());
        reload();
    }

    /** Sucht den gebauten Server: neben dem laufenden Programm oder im Projektordner; {@code null}, wenn es ihn nicht gibt. */
    public static File findProgram() {
        List<File> dirs = new ArrayList<File>();
        String app = System.getProperty("jpackage.app-path");
        if (app != null) {
            // exe/OracleDeveloper/OracleDeveloper.exe: der Server liegt daneben
            dirs.add(new File(app).getAbsoluteFile().getParentFile().getParentFile());
        }
        dirs.add(new File("exe").getAbsoluteFile());
        for (File d : dirs) {
            for (String n : new String[] {PROGRAM + ".exe", "bin/" + PROGRAM}) {
                File f = d == null ? null : new File(new File(d, PROGRAM), n);
                if (f != null && f.isFile()) {
                    return f;
                }
            }
        }
        return null;
    }

    private void reload() {
        released.setRowCount(0);
        for (ConnectionProfile p : profiles) {
            Set<ClaudeShare> s = shares.of(p);
            if (!s.isEmpty()) {
                released.addRow(new Object[] {p.getName(), p.shortLabel(), ClaudeShare.list(s)});
            }
        }
        releasedHint.setText(released.getRowCount() == 0 ? "Nichts. Claude sieht keine Verbindung; freigeben über Rechtsklick auf eine Verbindung, "
                + "„Für Claude freigeben …“." : "Ändern über Rechtsklick auf die Verbindung, „Für Claude freigeben …“.");
        calls.setRowCount(0);
        for (String[] r : McpJournal.last(journal, CALLS)) {
            calls.addRow(r);
        }
        callsHint.setText(calls.getRowCount() == 0 ? "Noch keine." : "Die neuesten zuerst, höchstens " + CALLS + ". Alle stehen in " + journal.getPath());
    }

    private void copy() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(entry.getText()), null);
            message.setText("Kopiert.");
        } catch (IllegalStateException ex) {
            message.setText("Die Zwischenablage ist gerade belegt.");
        }
    }

    private void openFolder() {
        File dir = program.getParentFile().getName().equals("bin") ? program.getParentFile().getParentFile() : program.getParentFile();
        try {
            Desktop.getDesktop().open(dir.getParentFile());
        } catch (IOException | RuntimeException ex) {
            message.setText("Der Ordner ließ sich nicht öffnen: " + dir.getParent());
        }
    }

    // ------------------------------------------------------------------ Bausteine

    private static DefaultTableModel model(String... columns) {
        return new DefaultTableModel(columns, 0) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
    }

    private static FScrollPane scroll(FTable t, double... widths) {
        t.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        t.getTableHeader().setReorderingAllowed(false);
        for (int i = 0; i < widths.length; i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth((int) (widths[i] * 720));
        }
        FScrollPane s = new FScrollPane(t);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setPreferredSize(new Dimension(700, 110));
        return s;
    }

    private static JLabel head(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FTheme.getInstance().getFont(FFontRole.BODY).deriveFont(java.awt.Font.BOLD));
        l.setForeground(FTheme.getInstance().getText());
        return l;
    }

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FTheme.getInstance().getFont(FFontRole.CAPTION));
        l.setForeground(FTheme.getInstance().getTextMuted());
        return l;
    }

    private static JPanel row(int align) {
        JPanel p = new JPanel(new FlowLayout(align, 8, 0));
        p.setOpaque(false);
        return p;
    }

    private static void add(JPanel page, GridBagConstraints c, java.awt.Component x, int above, int below, double weight) {
        c.insets = new Insets(above, 0, below, 0);
        c.weighty = weight;
        page.add(x, c);
        c.gridy++;
    }

    public void show() {
        dialog.setLocationRelativeTo(dialog.getOwner());
        dialog.setVisible(true);
    }

    // Test-Haken
    public FDialog getDialog() { return dialog; }
    public DefaultTableModel getReleased() { return released; }
    public DefaultTableModel getCalls() { return calls; }
    public String getEntry() { return entry.getText(); }
    public List<String> getHints() { return Arrays.asList(releasedHint.getText(), callsHint.getText()); }
}
