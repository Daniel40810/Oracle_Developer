package com.dan.oradev.space;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserWizard;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Window;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Der Dialog „Platz zurückgeben“: je Datei, was darin liegt, wie weit sie sich kürzen lässt und was im Weg ist. */
public final class ShrinkView extends ManageView<ShrinkView.Facts> {

    private static final long serialVersionUID = 1L;
    private static final long[] RESERVE = {0, 100, 500, 1024, 5120};
    private static final String[] RESERVE_TEXT = {"keine", "100 MB", "500 MB", "1 GB", "5 GB"};
    /** Ein temporärer behält mindestens so viel; auf null geschrumpft wüchse er sofort wieder. */
    private static final long[] KEEP = {100, 500, 1024, 5120};

    /** Der Tablespace und wo in seinen Dateien etwas liegt. */
    static final class Facts {
        SpaceFacts space;
        SpaceMap map;
    }

    /** Eine Datei auf der Seite. */
    private final class Row {
        final SpaceMap.Strip strip;
        final Check box;
        final FileStrip picture;
        final JLabel why = small(" ");

        Row(SpaceMap.Strip strip) {
            this.strip = strip;
            this.box = new Check(strip.file.leaf());
            this.picture = new FileStrip(strip);
            box.addActionListener(e -> update());
        }
    }

    private final JLabel head = text(" ", true);
    private final JLabel today = small(" ");
    private final Column list = new Column();
    private final Check purge = new Check(" ");
    private final JLabel reserveHead = text("Luft lassen", true);
    private final FComboBox reserve = new FComboBox(RESERVE_TEXT);
    private final JLabel sum = text(" ", true);
    private final transient Map<Integer, Row> rows = new LinkedHashMap<Integer, Row>();

    public ShrinkView(ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        super(manager, host, dba, name);
        JPanel page = clear(new BorderLayout(0, 10));
        JPanel top = new Page().add(head, 0, 4).add(today, 0, 0).done();
        top.setBorder(null);
        page.add(top, BorderLayout.NORTH);
        page.add(scroll(list), BorderLayout.CENTER);
        JPanel air = clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        reserve.setPreferredSize(new Dimension(180, 40));
        air.add(reserveHead);
        air.add(reserve);
        JPanel south = clear(new BorderLayout(0, 8));
        south.add(purge, BorderLayout.NORTH);
        south.add(air, BorderLayout.CENTER);
        south.add(sum, BorderLayout.SOUTH);
        page.add(south, BorderLayout.SOUTH);
        build(page);
        purge.addActionListener(e -> update());
        reserve.addActionListener(e -> update());
    }

    /** Zeigt den Dialog; {@code true}, wenn sich etwas geändert hat. */
    public static boolean show(Window owner, ConnectionManager manager, UserWizard.Host host, String dba, String name) {
        return new ShrinkView(manager, host, dba, name).open(owner, "Platz zurückgeben", new Dimension(840, 680));
    }

    @Override
    String verb() { return "Platz zurückgeben"; }

    @Override
    String doing() { return "Gebe Platz aus " + name + " zurück …"; }

    @Override
    Facts read(Connection con) throws Exception {
        Facts f = new Facts();
        f.space = SpaceFacts.read(con, name);
        if (refusal(f) == null) {
            f.map = SpaceMap.read(con, f.space);
        }
        return f;
    }

    @Override
    String refusal(Facts f) {
        return f.space.isUndo() ? name + " ist ein Undo-Tablespace. Darin räumt die Datenbank selbst auf; dieser Dialog lässt ihn in Ruhe."
                : f.space.closed() != null ? f.space.closed() : null;
    }

    @Override
    void show(Facts f) {
        boolean temp = f.space.isTemporary();
        head.setText(name);
        hint(today, f.space.describe() + (temp ? " Sortieren braucht ihn nur vorübergehend; nach einer großen Abfrage bleibt er groß."
                : " Eine Datei lässt sich nur hinten kürzen, bis zum letzten belegten Stück."), null);
        rows.clear();
        list.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTHWEST;
        for (SpaceMap.Strip s : temp ? new ArrayList<SpaceMap.Strip>() : f.map.strips.values()) {
            Row r = new Row(s);
            rows.put(s.file.id, r);
            c.insets = new Insets(c.gridy == 0 ? 0 : 14, 0, 4, 0);
            list.add(r.box, c);
            c.gridy++;
            c.insets = new Insets(0, 26, 2, 0);
            list.add(r.picture, c);
            c.gridy++;
            list.add(r.why, c);
            c.gridy++;
        }
        c.weighty = 1;
        list.add(clear(new BorderLayout()), c);
        purge.setSelected(false);
        purge.setVisible(!temp && f.map.trashObjects > 0);
        purge.setText("Vorher den Papierkorb leeren: " + (f.map.trashObjects == 1 ? "ein gelöschtes Objekt" : ReportBuilder.count(f.map.trashObjects) + " gelöschte Objekte") + ", "
                + Drive.size(f.map.trashMb) + ". Danach ist nichts davon zurückzuholen");
        reserveHead.setText(temp ? "So viel behält er" : "Luft lassen am Ende");
        String[] t = temp ? new String[] {"100 MB", "500 MB", "1 GB", "5 GB"} : RESERVE_TEXT;
        reserve.setModel(new javax.swing.DefaultComboBoxModel<Object>(t));
        reserve.setSelectedIndex(0);
        for (Row r : rows.values()) {
            r.box.setSelected(r.strip.gain(0) > 0);
        }
        update();
        list.revalidate();
        list.repaint();
    }

    private long reserveMb() {
        int i = Math.max(0, reserve.getSelectedIndex());
        return facts.space.isTemporary() ? KEEP[Math.min(i, KEEP.length - 1)] : RESERVE[Math.min(i, RESERVE.length - 1)];
    }

    private void update() {
        if (facts == null) {
            return;
        }
        // liegt am Ende etwas Gelöschtes, geht ohne Leeren vielleicht weniger
        boolean unsure = facts.map != null && facts.map.trashObjects > 0 && !purge.isSelected();
        for (Row r : rows.values()) {
            double gain = r.strip.gain(reserveMb());
            r.box.setEnabled(gain > 0);
            r.picture.set(r.box.isSelected() ? gain : 0);
            String at = r.strip.blocker();
            String text = at == null ? "Darin liegt nichts." : "Ganz hinten liegt " + at + ".";
            hint(r.why, gain > 0 ? text + " Von " + Drive.size(r.strip.file.mb) + " bleiben " + Drive.size(r.strip.target(reserveMb())) + (unsure ? ", wenn weiter hinten nichts aus dem Papierkorb liegt." : ".")
                    : text + " Hier gibt es am Ende nichts zurückzugeben.", null);
        }
        double all = gain();
        sum.setText(facts.space.isTemporary() ? "Wie viel frei wird, zeigt erst der Lauf: Was gerade sortiert wird, bleibt."
                : all > 0 ? (unsure ? "Bis zu " : "") + Drive.size(all) + " gehen an die Festplatte zurück." : "Zurzeit gibt es nichts zurückzugeben.");
        afterStep();
        repaint();
    }

    private double gain() {
        double mb = 0;
        for (Row r : rows.values()) {
            mb += r.box.isSelected() ? r.strip.gain(reserveMb()) : 0;
        }
        return mb;
    }

    private List<SpaceFacts.TsFile> chosen() {
        List<SpaceFacts.TsFile> l = new ArrayList<SpaceFacts.TsFile>();
        for (Row r : rows.values()) {
            if (r.box.isSelected() && r.strip.gain(reserveMb()) > 0) {
                l.add(r.strip.file);
            }
        }
        return l;
    }

    @Override
    boolean ready() {
        return facts != null && (facts.space.isTemporary() ? facts.space.sizeMb() > reserveMb() : gain() > 0);
    }

    @Override
    StepRun createRun() {
        return new SpaceShrink(facts.space, chosen(), purge.isVisible() && purge.isSelected(), reserveMb());
    }

    @Override
    List<String> script() {
        return SpaceShrink.statements(facts.space, facts.map, chosen(), purge.isVisible() && purge.isSelected(), reserveMb());
    }

    @Override
    String doneText() {
        double mb = ((SpaceShrink) run).getGained();
        return mb < 1 ? "Es ist nichts frei geworden." : Drive.size(mb) + " sind wieder frei.";
    }

    @Override
    String haltText() { return "Angehalten. Was schon gekürzt ist, bleibt gekürzt."; }

    // ------------------------------------------------------------------ Test-Haken

    public FCheckBox getPurgeBox() { return purge; }
    public FComboBox getReserveBox() { return reserve; }
    public String getToday() { return plain(today.getText()); }
    public String getSum() { return sum.getText(); }

    private Row row(String leaf) {
        for (Row r : rows.values()) {
            if (r.strip.file.leaf().equalsIgnoreCase(leaf)) {
                return r;
            }
        }
        return null;
    }

    /** Das Häkchen einer Datei; {@code null}, wenn es sie nicht gibt. */
    public FCheckBox getFileBox(String leaf) { return row(leaf) == null ? null : row(leaf).box; }
    public String getFileText(String leaf) { return plain(row(leaf).why.getText()); }
    public String getPictureText(String leaf) { return row(leaf).picture.describe(); }
    public JComponent getPicture(String leaf) { return row(leaf).picture; }
}
