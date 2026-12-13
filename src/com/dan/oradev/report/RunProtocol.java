package com.dan.oradev.report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

/**
 * Die Läufe eines Worksheets seit dem letzten „Leeren“, höchstens
 * {@link #MAX_RUNS}; die ältesten fallen heraus. Gehört zur Ausgabe des
 * Worksheets. Nur auf dem EDT.
 */
public final class RunProtocol {

    /** So viele Läufe merkt sich die Ausgabe. */
    public static final int MAX_RUNS = 50;
    /**
     * So viele Ergebniszeilen halten die gemerkten Läufe zusammen höchstens;
     * darüber fallen die ältesten Läufe heraus (der jüngste bleibt immer).
     */
    public static final int MAX_ROWS = 250000;

    private final List<RunRecord> runs = new ArrayList<RunRecord>();
    private final List<ChangeListener> listeners = new ArrayList<ChangeListener>();
    private int dropped;

    /** Nimmt einen neuen Lauf auf. */
    public void add(RunRecord run) {
        runs.add(run);
        trim();
        fire();
    }

    /** Meldet, dass ein Lauf fertig ist (für Knöpfe, die erst danach etwas anbieten). */
    public void changed() {
        trim();
        fire();
    }

    private void trim() {
        while (runs.size() > MAX_RUNS) {
            runs.remove(0);
            dropped++;
        }
        long rows = 0;
        for (RunRecord r : runs) {
            rows += rowsOf(r);
        }
        while (runs.size() > 1 && rows > MAX_ROWS) {
            rows -= rowsOf(runs.remove(0));
            dropped++;
        }
    }

    private static long rowsOf(RunRecord run) {
        long n = 0;
        for (RunRecord.Step s : run.getSteps()) {
            if (s.getResult() != null) {
                n += s.getResult().getRowCount();
            }
        }
        return n;
    }

    public void clear() {
        runs.clear();
        dropped = 0;
        fire();
    }

    public List<RunRecord> getRuns() {
        return Collections.unmodifiableList(new ArrayList<RunRecord>(runs));
    }

    public boolean isEmpty() {
        return runs.isEmpty();
    }

    /** Der jüngste Lauf oder {@code null}. */
    public RunRecord last() {
        return runs.isEmpty() ? null : runs.get(runs.size() - 1);
    }

    /** Wie viele ältere Läufe schon herausgefallen sind. */
    public int getDropped() {
        return dropped;
    }

    public void addChangeListener(ChangeListener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public void removeChangeListener(ChangeListener l) {
        listeners.remove(l);
    }

    private void fire() {
        ChangeEvent e = new ChangeEvent(this);
        for (ChangeListener l : new ArrayList<ChangeListener>(listeners)) {
            l.stateChanged(e);
        }
    }
}
