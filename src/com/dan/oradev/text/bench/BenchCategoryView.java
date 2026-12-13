package com.dan.oradev.text.bench;

import com.dan.fcombobox.FComboBox;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.text.TextData;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Pille „Kategorien“ der Werkbank (Phase 28): das Dokument des gewählten
 * Treffers gegen einen CTXRULE-Index (MATCHES mit MATCH_SCORE) – welche
 * gespeicherten Regeln bzw. welche Kategorien des gelernten Modells passen.
 */
final class BenchCategoryView extends JPanel {

    private static final long serialVersionUID = 1L;

    private final FComboBox ruleBox = new FComboBox();
    private final JLabel note = new JLabel(" ");
    private final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    private final ResultGrid grid = new ResultGrid();
    private transient List<BenchIndex> rules = Collections.emptyList();
    private transient Runnable listener;
    private boolean updating;
    private boolean noteError;

    BenchCategoryView() {
        super(new BorderLayout());
        ruleBox.setToolTipText("CTXRULE-Index, dessen Regeln gegen das Dokument laufen (MATCHES)");
        ruleBox.setPreferredSize(new Dimension(260, ruleBox.getPreferredSize().height));
        ruleBox.addActionListener(e -> {
            if (!updating && listener != null) {
                listener.run();
            }
        });
        grid.setLoader(new ResultGrid.Loader() {
            @Override
            public void fetchMore(ResultCursor cursor) { }

            @Override
            public void fetchAll(ResultCursor cursor, Runnable done) {
                done.run();
            }
        });
        bar.add(ruleBox);
        bar.add(note);
        add(bar, BorderLayout.NORTH);
        add(grid, BorderLayout.CENTER);
        applyTheme();
    }

    void setListener(Runnable l) {
        listener = l;
    }

    /** Die Regel-Indizes zur Auswahl; {@code preferred} wird gewählt, wenn noch keiner gewählt ist. */
    void setRules(List<BenchIndex> list, BenchIndex preferred) {
        BenchIndex was = getRule();
        rules = new ArrayList<BenchIndex>(list);
        updating = true;
        try {
            ruleBox.removeAllItems();
            for (BenchIndex ix : rules) {
                ruleBox.addItem(new Item(ix));
            }
            BenchIndex pick = was != null && rules.contains(was) ? was : preferred;
            for (int i = 0; i < ruleBox.getItemCount(); i++) {
                if (((Item) ruleBox.getItemAt(i)).index.equals(pick)) {
                    ruleBox.setSelectedIndex(i);
                }
            }
        } finally {
            updating = false;
        }
    }

    /** Der gewählte Regel-Index oder {@code null}. */
    BenchIndex getRule() {
        Object o = ruleBox.getSelectedItem();
        return o instanceof Item ? ((Item) o).index : null;
    }

    /** Wählt einen Regel-Index über seinen Namen. */
    boolean selectRule(String name) {
        for (int i = 0; i < ruleBox.getItemCount(); i++) {
            BenchIndex ix = ((Item) ruleBox.getItemAt(i)).index;
            if (ix.getName().equalsIgnoreCase(name) || ix.qualified().equalsIgnoreCase(name)) {
                ruleBox.setSelectedIndex(i);
                return true;
            }
        }
        return false;
    }

    List<BenchIndex> getRules() { return Collections.unmodifiableList(rules); }

    void show(TextData.Table t, String text, boolean error) {
        grid.showResult(t == null ? null : t.cursor(this));
        setNote(text, error);
    }

    void empty(String text, boolean error) {
        grid.showResult(null);
        setNote(text, error);
    }

    private void setNote(String text, boolean error) {
        note.setText(text);
        noteError = error;
        note.setForeground(error ? OraLook.error() : OraLook.muted());
    }

    ResultGrid getGrid() { return grid; }
    String getNote() { return note.getText(); }
    boolean isNoteError() { return noteError; }

    void applyTheme() {
        setBackground(OraLook.bg());
        bar.setBackground(OraLook.surface());
        note.setFont(OraLook.font(FFontRole.CAPTION));
        note.setForeground(noteError ? OraLook.error() : OraLook.muted());
        note.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
    }

    /** Eintrag der Auswahl: Name, bei fremdem Schema mit Besitzer. */
    private static final class Item {
        private final BenchIndex index;

        Item(BenchIndex index) {
            this.index = index;
        }

        @Override
        public String toString() {
            return index.qualified();
        }
    }
}
