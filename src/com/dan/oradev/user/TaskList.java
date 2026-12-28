package com.dan.oradev.user;

import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Rectangle;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

/** Die Schritte eines {@link StepRun} mit Haken, Ergebnis oder Fehlertext. */
public final class TaskList extends WorkPanel.Column {

    private static final long serialVersionUID = 1L;

    /** Zeichnet den Stand neu und rollt zum laufenden oder gescheiterten Schritt. */
    public void show(StepRun run) {
        FTheme th = FTheme.getInstance();
        removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        JLabel current = null;
        for (StepRun.Task t : run.getTasks()) {
            boolean failed = t.getState() == StepRun.State.FAILED;
            JLabel mark = new JLabel(mark(t.getState()));
            mark.setForeground(color(t.getState()));
            mark.setFont(th.getFont(FFontRole.BODY).deriveFont(Font.BOLD));
            JLabel label = WorkPanel.text(t.getLabel(), false);
            label.setForeground(t.getState() == StepRun.State.OPEN ? th.getTextMuted() : th.getText());
            JLabel detail = WorkPanel.small(t.getDetail().isEmpty() ? " " : failed
                    ? "<html><body style='width:330px'>" + WorkPanel.html(t.getDetail()) + "</body></html>" : t.getDetail());
            detail.setToolTipText(t.getDetail().isEmpty() ? null : t.getDetail());
            detail.setForeground(failed ? WorkPanel.ERR : th.getTextMuted());
            c.gridx = 0;
            c.weightx = 0;
            c.insets = new Insets(4, 4, 4, 10);
            add(mark, c);
            c.gridx = 1;
            c.insets = new Insets(4, 0, 4, 12);
            add(label, c);
            c.gridx = 2;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            add(detail, c);
            c.fill = GridBagConstraints.NONE;
            c.gridy++;
            if (failed || t.getState() == StepRun.State.RUNNING) {
                current = label;
            }
        }
        c.gridx = 0;
        c.weightx = 0;
        c.weighty = 1;
        add(WorkPanel.clear(new BorderLayout()), c);
        revalidate();
        repaint();
        if (current != null) {
            final JLabel j = current;
            SwingUtilities.invokeLater(() -> j.scrollRectToVisible(new Rectangle(0, 0, 10, j.getHeight() + 40)));
        }
    }

    private static String mark(StepRun.State s) {
        return s == StepRun.State.DONE ? "✓" : s == StepRun.State.FAILED ? "✗" : s == StepRun.State.SKIPPED ? "–"
                : s == StepRun.State.RUNNING ? "▸" : "·";
    }

    private static Color color(StepRun.State s) {
        return s == StepRun.State.DONE ? WorkPanel.OK : s == StepRun.State.FAILED ? WorkPanel.ERR
                : s == StepRun.State.RUNNING ? WorkPanel.WARN : FTheme.getInstance().getTextMuted();
    }
}
