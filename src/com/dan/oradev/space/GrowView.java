package com.dan.oradev.space;

import com.dan.fcombobox.FComboBox;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserWizard;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Der Dialog „Tablespace vergrößern“: wie groß er werden darf, was dafür geschieht und ob die Platte das hergibt. */
public final class GrowView extends ManageView<GrowView.Facts> {

    private static final long serialVersionUID = 1L;
    private static final long[] NEXT = {10, 50, 100, 500, 1024};

    /** Der Tablespace und die übrige Datenbank. */
    static final class Facts {
        SpaceFacts space;
        SpaceCatalog catalog;
    }

    private final JLabel head = text(" ", true);
    private final JLabel today = small(" ");
    private final FComboBox topBox = new FComboBox();
    private final FComboBox nextBox = sizes(NEXT);
    private final JLabel how = text(" ", false);
    private final JLabel driveHead = text("Laufwerk", true);
    private final DriveGauge gauge = new DriveGauge();
    private final JLabel driveHint = small(" ");
    private final SqlEditor preview = new SqlEditor();
    private transient long[] tops = new long[0];
    private transient List<SpaceGrow.Change> changes = Collections.emptyList();
    private transient Drive drive;

    public GrowView(ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        super(manager, host, dba, name);
        gauge.words("sofort ", "wächst um bis zu ");
        preview.setEditable(false);
        JPanel page = clear(new BorderLayout(0, 14));
        JPanel top = new Page().add(head, 0, 4).add(today, 0, 16).add(halves(titled("Künftig höchstens", topBox), titled("Wächst in Schritten von", nextBox)), 0, 8)
                .add(how, 0, 0).add(driveHead, 18, 8).add(gauge, 0, 4).add(driveHint, 0, 0).done();
        top.setBorder(null);
        page.add(top, BorderLayout.NORTH);
        page.add(titled("Das wird ausgeführt", preview), BorderLayout.CENTER);
        build(page);
        topBox.addActionListener(e -> update());
        nextBox.addActionListener(e -> update());
    }

    /** Zeigt den Dialog; {@code true}, wenn sich etwas geändert hat. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        return new GrowView(manager, host, dba, name).open(owner, "Tablespace vergrößern", new Dimension(840, 720));
    }

    @Override
    String verb() { return "Vergrößern"; }

    @Override
    String doing() { return "Vergrößere " + name + " …"; }

    @Override
    Facts read(Connection con) throws Exception {
        Facts f = new Facts();
        f.space = SpaceFacts.read(con, name);
        f.catalog = SpaceCatalog.read(con);
        return f;
    }

    @Override
    String refusal(Facts f) {
        return f.space.closed() != null ? f.space.closed() : f.space.files.isEmpty() ? "Zu " + name + " gibt es keine Dateien zu sehen." : null;
    }

    @Override
    void show(Facts f) {
        head.setText(name + " in " + f.catalog.getContainer());
        hint(today, f.space.describe(), null);
        tops = SpaceGrow.options(f.space);
        DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<Object>();
        for (long t : tops) {
            m.addElement(Drive.size(t));
        }
        topBox.setModel(m);
        topBox.setSelectedIndex(0);
        double step = f.space.files.get(f.space.files.size() - 1).nextMb;
        int at = 1;
        for (int i = 0; i < NEXT.length; i++) {
            at = NEXT[i] <= step ? i : at;
        }
        nextBox.setSelectedIndex(step < 1 ? 1 : at);
        update();
    }

    private void update() {
        if (facts == null) {
            return;
        }
        SpaceFacts s = facts.space;
        int i = topBox.getSelectedIndex();
        long target = i < 0 || i >= tops.length ? 0 : tops[i];
        changes = SpaceGrow.plan(s, target, facts.catalog.getOmf() != null, p -> facts.catalog.hasFile(p) || onDisk(p));
        hint(how, SpaceGrow.describe(s, changes), null);
        how.setForeground(com.dan.fstyle.FTheme.getInstance().getText());
        StringBuilder sb = new StringBuilder();
        for (String x : script()) {
            sb.append(x).append(";\n");
        }
        preview.setText(sb.toString());
        preview.setCaretPosition(0);

        String place = facts.catalog.getOmf() != null && SpaceGrow.added(changes) > 0 ? facts.catalog.getOmf() : s.files.get(s.files.size() - 1).path;
        drive = see(place);
        gauge.setVisible(drive != null);
        if (drive == null) {
            driveHead.setText("Laufwerk");
            hint(driveHint, local() ? "Dieses Laufwerk ist von hier aus nicht zu sehen. Bitte selbst nachsehen, ob genug frei ist."
                    : "Die Datenbank läuft auf " + session.getProfile().getHost() + ". Ihr Laufwerk ist von hier aus nicht zu sehen.", null);
        } else {
            driveHead.setText("Laufwerk " + drive.getName());
            gauge.set(drive, SpaceGrow.added(changes) * SpaceGrow.START_MB, Math.max(0, target - s.sizeMb()));
            // was die übrigen noch wachsen dürfen, ohne diesen
            double others = Math.max(0, facts.catalog.growth(place) - (s.topMb() - s.sizeMb()));
            if (gauge.left() < 0) {
                hint(driveHint, "So groß kann er hier nicht werden, die Platte ist vorher voll. Vergrößern geht trotzdem.", WARN);
            } else if (others > gauge.left()) {
                hint(driveHint, "Die anderen Dateien dieser Datenbank auf " + drive.getName() + " dürfen zusammen noch " + Drive.size(others)
                        + " wachsen. Tun sie das, ist die Platte vorher voll.", WARN);
            } else {
                hint(driveHint, "Auch wenn die anderen Dateien dieser Datenbank auf " + drive.getName() + " bis zu ihrer Grenze wachsen, passt er.", null);
            }
        }
        afterStep();
        revalidate();
    }

    @Override
    boolean ready() { return !changes.isEmpty(); }

    @Override
    StepRun createRun() {
        return new SpaceGrow(facts.space, NEXT[Math.max(0, nextBox.getSelectedIndex())], changes, this::see);
    }

    @Override
    List<String> script() {
        List<String> l = new ArrayList<String>();
        for (SpacePlan.Stmt s : SpaceGrow.statements(facts.space, NEXT[Math.max(0, nextBox.getSelectedIndex())], changes)) {
            l.add(s.sql);
        }
        return l;
    }

    @Override
    String doneText() {
        String r = ((SpaceGrow) run).getResult();
        return r.isEmpty() ? "Fertig." : r;
    }

    @Override
    String haltText() { return "Angehalten. Die Schritte mit Haken gelten schon."; }

    // ------------------------------------------------------------------ Test-Haken

    public FComboBox getTopBox() { return topBox; }
    public FComboBox getNextBox() { return nextBox; }
    public String getToday() { return plain(today.getText()); }
    public String getHow() { return plain(how.getText()); }
    public String getPreview() { return preview.getText(); }
    public String getDriveText() { return drive == null ? "" : gauge.describe(); }
    public String getDriveHint() { return plain(driveHint.getText()); }
    public JComponent getGauge() { return gauge; }
}
