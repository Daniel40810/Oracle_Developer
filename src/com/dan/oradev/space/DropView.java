package com.dan.oradev.space;

import com.dan.fcombobox.FComboBox;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserWizard;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Window;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Der Dialog „Tablespace entfernen“: was darin liegt und wem es gehört, wer davon abhängt, wohin seine Benutzer umziehen;
 * den Namen zur Bestätigung eintippen. Erst dann läuft ein {@link SpaceDrop}.
 */
public final class DropView extends ManageView<SpaceDrop.Preview> {

    private static final long serialVersionUID = 1L;
    /** So viele Zeilen je Aufzählung, dann „und n weitere“. */
    private static final int LINES = 8;

    private final Column page = new Column();
    private final FComboBox targetBox = new FComboBox();
    private final FTextfield confirm = field("Zum Bestätigen den Namen eintippen");

    public DropView(ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        super(manager, host, dba, name);
        JPanel look = clear(new BorderLayout(0, 10));
        look.add(scroll(page), BorderLayout.CENTER);
        JPanel sure = clear(new BorderLayout(0, 4));
        sure.add(confirm, BorderLayout.CENTER);
        JLabel warn = small("Das lässt sich nicht zurückholen, auch nicht aus dem Papierkorb. Im Zweifel vorher mit expdp sichern.");
        warn.setForeground(WARN);
        sure.add(warn, BorderLayout.SOUTH);
        look.add(sure, BorderLayout.SOUTH);
        build(look);
        confirm.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { afterStep(); }

            @Override
            public void removeUpdate(DocumentEvent e) { afterStep(); }

            @Override
            public void changedUpdate(DocumentEvent e) { afterStep(); }
        });
    }

    /** Zeigt den Dialog; {@code true}, wenn sich etwas geändert hat. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        return new DropView(manager, host, dba, name).open(owner, "Tablespace entfernen", new Dimension(840, 740));
    }

    @Override
    String verb() { return "Endgültig entfernen"; }

    @Override
    String doing() { return "Entferne " + name + " …"; }

    @Override
    boolean isDangerous() { return true; }

    @Override
    SpaceDrop.Preview read(Connection con) throws Exception {
        return SpaceDrop.preview(con, name);
    }

    @Override
    String refusal(SpaceDrop.Preview p) { return p.refusal; }

    // ------------------------------------------------------------------ Vorschau

    @Override
    void show(SpaceDrop.Preview p) {
        confirm.setText("");
        page.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        boolean temp = p.facts.isTemporary();
        head(c, name + (temp ? " (temporär)" : ""));
        line(c, p.facts.describe(), null);
        if (!p.blockers.isEmpty()) {
            head(c, "So geht es noch nicht");
            lines(c, p.blockers, WARN);
        }
        head(c, "Das verschwindet");
        if (temp) {
            line(c, "Nur der Platz: In einem temporären Tablespace bleibt nichts liegen.", null);
        } else if (p.objects == 0 && p.trashObjects == 0) {
            line(c, "Keine Objekte: Der Tablespace ist leer.", null);
        } else {
            for (Map.Entry<String, SpaceDrop.Share> e : p.owners.entrySet()) {
                line(c, "Von " + e.getKey() + ": " + e.getValue().text(), WARN);
            }
            if (p.owners.isEmpty() && p.trashObjects == 0) {
                line(c, ReportBuilder.count(p.objects) + (p.objects == 1 ? " Objekt" : " Objekte"), WARN);
            }
            if (p.owners.size() == 1 && p.homes.size() == 1 && p.owners.containsKey(p.homes.get(0).user)) {
                line(c, "Alles gehört " + p.homes.get(0).user + ". Soll auch der Benutzer weg, nimm „Benutzer entfernen“; das räumt den Tablespace mit auf.", null);
            }
        }
        if (p.trashObjects > 0) {
            line(c, "Im Papierkorb: " + (p.trashObjects == 1 ? "ein gelöschtes Objekt" : ReportBuilder.count(p.trashObjects) + " gelöschte Objekte") + " ("
                    + (p.trashMb < 1 ? "unter 1 MB" : Drive.size(p.trashMb)) + "). Danach ist nichts davon zurückzuholen.", null);
        }
        line(c, p.facts.files.size() == 1 ? "Die Datei " + p.facts.files.get(0).path : p.facts.files.size() + " Dateien, die erste ist "
                + (p.facts.files.isEmpty() ? "–" : p.facts.files.get(0).path), null);
        if (!p.domains.isEmpty()) {
            head(c, "Diese Indizes müssen vorher einzeln weg");
            List<String> l = new ArrayList<String>();
            for (SpaceDrop.Domain d : p.domains) {
                l.add(d.owner + "." + d.index + " auf " + d.table + (d.outside ? ". Die Tabelle bleibt, aber ohne diesen Index" : ""));
            }
            lines(c, l, null);
        }
        if (!temp) {
            head(c, "Davon hängt ab");
            List<String> l = new ArrayList<String>();
            for (String s : p.foreignKeys) {
                l.add("Fremdschlüssel von " + s + ". Er fällt weg, die Tabelle bleibt.");
            }
            for (String s : p.lostIndexes) {
                l.add("Index " + s + ". Er verschwindet, die Tabelle liegt woanders und bleibt.");
            }
            if (l.isEmpty()) {
                line(c, "Keine Tabelle außerhalb.", null);
            } else {
                lines(c, l, WARN);
            }
        }
        if (!p.homes.isEmpty()) {
            head(c, temp ? "Diese Benutzer sortieren hier" : "Diese Benutzer legen neue Tabellen hier ab");
            StringBuilder sb = new StringBuilder();
            for (SpaceDrop.Home h : p.homes) {
                sb.append(sb.length() == 0 ? "" : ", ").append(h.user);
            }
            line(c, sb.toString(), null);
            if (p.targets.isEmpty()) {
                line(c, "Es gibt keinen anderen Tablespace für sie. Danach können sie nichts mehr anlegen.", WARN);
            } else {
                DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
                for (String t : p.targets) {
                    m.addElement(t);
                }
                targetBox.setModel(m);
                targetBox.setSelectedIndex(0);
                add(c, titled(temp ? "Sie sortieren künftig in" : "Sie legen künftig ab in", targetBox), 8);
                line(c, temp ? "Ohne neuen Platz scheiterte jede größere Sortierung." : "Wer dort noch keine Quota hat, bekommt dieselbe wie hier.", null);
            }
        }
        c.weighty = 1;
        page.add(clear(new BorderLayout()), c);
        confirm.setEnabled(p.blockers.isEmpty());
        page.revalidate();
        page.repaint();
        SwingUtilities.invokeLater(() -> page.scrollRectToVisible(new java.awt.Rectangle(0, 0, 1, 1)));
    }

    private void lines(GridBagConstraints c, List<String> l, Color color) {
        for (int i = 0; i < Math.min(LINES, l.size()); i++) {
            line(c, l.get(i), color);
        }
        if (l.size() > LINES) {
            line(c, "und " + (l.size() - LINES) + " weitere", color);
        }
    }

    private void head(GridBagConstraints c, String text) {
        c.insets = new Insets(c.gridy == 0 ? 0 : 14, 0, 3, 0);
        page.add(text(text, true), c);
        c.gridy++;
    }

    private void line(GridBagConstraints c, String text, Color color) {
        JLabel l = small(" ");
        hint(l, text, color);
        add(c, l, 1);
    }

    private void add(GridBagConstraints c, JComponent x, int above) {
        c.insets = new Insets(above, 0, 1, 0);
        page.add(x, c);
        c.gridy++;
    }

    // ------------------------------------------------------------------ Lauf

    @Override
    boolean ready() {
        return facts != null && facts.blockers.isEmpty() && name.equalsIgnoreCase(confirm.getText().trim());
    }

    @Override
    boolean canScript() {
        return facts != null && facts.blockers.isEmpty();
    }

    private String target() {
        return facts.homes.isEmpty() || facts.targets.isEmpty() ? null : facts.targets.get(Math.max(0, targetBox.getSelectedIndex()));
    }

    @Override
    StepRun createRun() {
        return new SpaceDrop(facts, target(), local());
    }

    @Override
    List<String> script() {
        return SpaceDrop.statements(facts, target());
    }

    @Override
    boolean mayGoBack() {
        return run == null || !((SpaceDrop) run).isRemoved();
    }

    @Override
    String doneText() {
        List<String> left = ((SpaceDrop) run).getLeft();
        return name + " ist entfernt." + (left.isEmpty() ? "" : " Von Hand löschen: " + String.join(", ", left));
    }

    @Override
    String haltText() {
        return ((SpaceDrop) run).isRemoved() ? "Angehalten. " + name + " ist weg, das Aufräumen ist noch nicht fertig." : "Angehalten. " + name + " ist noch da.";
    }

    // ------------------------------------------------------------------ Test-Haken

    public FTextfield getConfirmField() { return confirm; }
    public FComboBox getTargetBox() { return targetBox; }
    public SpaceDrop getDrop() { return (SpaceDrop) run; }

    /** Der Text der Vorschau, Zeile für Zeile. */
    public String getPreviewText() {
        StringBuilder sb = new StringBuilder();
        for (java.awt.Component x : page.getComponents()) {
            if (x instanceof JLabel) {
                sb.append(plain(((JLabel) x).getText())).append('\n');
            }
        }
        return sb.toString();
    }
}
