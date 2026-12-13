package com.dan.oradev.dba;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Was das Cockpit gemessen hat, solange es offen ist: je Auffrischung ein
 * Messpunkt mit Sitzungen, aktiven und blockierten Sitzungen und der Belegung
 * der Tablespaces. Daraus werden die Kurve der Sitzungen und das Echolot des
 * Speichers. Nichts davon wird gespeichert; eine andere Verbindung beginnt
 * einen neuen Verlauf.
 */
public final class CockpitHistory {

    /** So viele Punkte behält der Verlauf: eine Stunde bei „Auto“ (alle 10 Sekunden). */
    public static final int CAPACITY = 360;

    /** Ein Messpunkt. Fehlende Werte sind -1 bzw. fehlen in der Tabelle. */
    public static final class Point {
        private final long time;
        private final int sessions;
        private final int active;
        private final int blocked;
        private final boolean percent;
        private final Map<String, Double> storage;
        private final long textWaiting;

        Point(long time, int sessions, int active, int blocked, boolean percent, Map<String, Double> storage, long textWaiting) {
            this.time = time;
            this.sessions = sessions;
            this.active = active;
            this.blocked = blocked;
            this.percent = percent;
            this.storage = Collections.unmodifiableMap(new LinkedHashMap<String, Double>(storage));
            this.textWaiting = textWaiting;
        }

        /** Wartende Zeilen aller eigenen Text-Indizes oder -1, wenn der Abschnitt nicht zu lesen war. */
        public long getTextWaiting() { return textWaiting; }

        public long getTime() { return time; }
        public int getSessions() { return sessions; }
        public int getActive() { return active; }

        /** Blockierte Sitzungen oder -1, wenn die Sperren nicht zu sehen waren. */
        public int getBlocked() { return blocked; }

        /** {@code true}: Die Belegung ist in Prozent; sonst in MB (eigene Sicht ohne DBA-Rechte). */
        public boolean isPercent() { return percent; }

        /** Belegung je Tablespace, vollster zuerst. */
        public Map<String, Double> getStorage() { return storage; }
    }

    private final List<Point> points = new ArrayList<Point>();
    private final int capacity;

    public CockpitHistory() {
        this(CAPACITY);
    }

    public CockpitHistory(int capacity) {
        this.capacity = Math.max(2, capacity);
    }

    /** Hängt einen Messpunkt an; über der Kapazität fällt der älteste heraus. */
    public void record(long time, int sessions, int active, int blocked, boolean percent, Map<String, Double> storage) {
        record(time, sessions, active, blocked, percent, storage, -1);
    }

    /** Wie oben, dazu die wartenden Zeilen der Text-Indizes ({@code -1}: unbekannt). */
    public void record(long time, int sessions, int active, int blocked, boolean percent, Map<String, Double> storage,
            long textWaiting) {
        // ein Wechsel zwischen Prozent und MB (Rechte geändert) macht die alten Punkte unvergleichbar
        if (!points.isEmpty() && points.get(points.size() - 1).isPercent() != percent) {
            points.clear();
        }
        points.add(new Point(time, sessions, active, blocked, percent, storage, textWaiting));
        while (points.size() > capacity) {
            points.remove(0);
        }
    }

    public void clear() {
        points.clear();
    }

    public int size() { return points.size(); }

    public boolean isEmpty() { return points.isEmpty(); }

    public Point get(int index) { return points.get(index); }

    public Point last() { return points.isEmpty() ? null : points.get(points.size() - 1); }

    public int getCapacity() { return capacity; }

    /** Uhrzeiten der Punkte ({@code HH:mm:ss}), der letzte heißt „jetzt“. */
    public String[] labels() {
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss");
        String[] out = new String[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = i == out.length - 1 ? "jetzt" : f.format(new Date(points.get(i).getTime()));
        }
        return out;
    }

    public double[] sessions() {
        double[] out = new double[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = points.get(i).getSessions();
        }
        return out;
    }

    public double[] active() {
        double[] out = new double[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = points.get(i).getActive();
        }
        return out;
    }

    /** Blockierte Sitzungen je Punkt; ein Punkt ohne Sicht auf die Sperren zählt als 0. */
    public double[] blocked() {
        double[] out = new double[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.max(0, points.get(i).getBlocked());
        }
        return out;
    }

    /** Ob irgendein Punkt die Sperren sehen konnte. */
    public boolean knowsLocks() {
        for (Point p : points) {
            if (p.getBlocked() >= 0) {
                return true;
            }
        }
        return false;
    }

    /** Wartende Zeilen der Text-Indizes je Punkt; unbekannt zählt als 0. */
    public double[] textWaiting() {
        double[] out = new double[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.max(0, points.get(i).getTextWaiting());
        }
        return out;
    }

    /** Ob irgendein Punkt die Text-Indizes lesen konnte. */
    public boolean knowsText() {
        for (Point p : points) {
            if (p.getTextWaiting() >= 0) {
                return true;
            }
        }
        return false;
    }

    /** Alle Tablespaces des Verlaufs, in der Reihenfolge des letzten Punkts, dann die älteren. */
    public List<String> tablespaces() {
        Set<String> out = new LinkedHashSet<String>();
        for (int i = points.size() - 1; i >= 0; i--) {
            out.addAll(points.get(i).getStorage().keySet());
        }
        return new ArrayList<String>(out);
    }

    /** Belegung eines Tablespace in einem Punkt oder {@link Double#NaN}. */
    public double storage(int point, String tablespace) {
        Double v = points.get(point).getStorage().get(tablespace);
        return v == null ? Double.NaN : v;
    }
}
