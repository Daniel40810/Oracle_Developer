package com.dan.oradev.mcp;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Was sich eine Sitzung über Aufrufe hinweg merkt: gelesene Schemata, teure Abfragen, Antworten in mehreren Teilen. Es verschwindet mit
 * der Sitzung, also auch, wenn der Benutzer die Freigabe zurücknimmt.
 */
final class McpMemory {

    /** Mehr hebt eine Sitzung nicht auf; das älteste fällt weg. */
    private static final int MAX = 40;

    private static final class Entry {
        final Object value;
        final long time = System.currentTimeMillis();
        final long until;

        Entry(Object value, long keepMs) {
            this.value = value;
            this.until = time + keepMs;
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<String, Entry>();

    /** Der gemerkte Wert oder {@code null}, wenn es ihn nicht oder nicht mehr gibt. */
    synchronized <T> T get(Class<T> type, String key) {
        Entry e = entries.get(key);
        return e == null || System.currentTimeMillis() > e.until || !type.isInstance(e.value) ? null : type.cast(e.value);
    }

    synchronized void put(String key, Object value, long keepMs) {
        entries.remove(key);
        entries.put(key, new Entry(value, keepMs));
        long now = System.currentTimeMillis();
        for (Iterator<Entry> it = entries.values().iterator(); it.hasNext();) {
            if (now > it.next().until || entries.size() > MAX) {
                it.remove();
            }
        }
    }

    /** Behält von den Einträgen mit diesem Anfang nur die jüngsten; für große Werte. */
    synchronized void limit(String prefix, int keep) {
        int n = 0;
        for (String k : entries.keySet()) {
            n += k.startsWith(prefix) ? 1 : 0;
        }
        for (Iterator<String> it = entries.keySet().iterator(); it.hasNext() && n > keep;) {
            if (it.next().startsWith(prefix)) {
                it.remove();
                n--;
            }
        }
    }
}
