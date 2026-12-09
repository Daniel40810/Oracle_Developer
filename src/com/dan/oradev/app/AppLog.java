package com.dan.oradev.app;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Kleines Ereignisprotokoll der App; die Protokoll-Ansicht hört hier mit. */
public final class AppLog {

    public enum Level { INFO, OK, WARN, ERROR }

    /** Ein Protokolleintrag. */
    public static final class Entry {
        public final long time;
        public final Level level;
        public final String text;

        Entry(long time, Level level, String text) {
            this.time = time;
            this.level = level;
            this.text = text;
        }
    }

    /** Wird bei jedem neuen Eintrag gerufen (beliebiger Thread). */
    public interface Listener {
        void logged(Entry entry);
    }

    private static final int MAX = 500;
    private static final List<Entry> ENTRIES = new ArrayList<Entry>();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<Listener>();

    private AppLog() { }

    public static void info(String text) { log(Level.INFO, text); }
    public static void ok(String text) { log(Level.OK, text); }
    public static void warn(String text) { log(Level.WARN, text); }
    public static void error(String text) { log(Level.ERROR, text); }

    public static void log(Level level, String text) {
        Entry e = new Entry(System.currentTimeMillis(), level, text == null ? "" : text);
        synchronized (ENTRIES) {
            ENTRIES.add(e);
            if (ENTRIES.size() > MAX) {
                ENTRIES.remove(0);
            }
        }
        for (Listener l : LISTENERS) {
            l.logged(e);
        }
    }

    public static List<Entry> snapshot() {
        synchronized (ENTRIES) {
            return new ArrayList<Entry>(ENTRIES);
        }
    }

    public static void addListener(Listener l) { LISTENERS.add(l); }
    public static void removeListener(Listener l) { LISTENERS.remove(l); }
}
