package com.dan.oradev.sql;

import com.dan.oradev.store.AppPaths;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Die SQL-Historie: jede ausgeführte Anweisung mit Zeit, Verbindung, Dauer
 * und Erfolg. Liegt als lesbare Textdatei ({@code history.log}) lokal, eine
 * Zeile je Eintrag, Tabulator-getrennt. Passwörter stehen maskiert darin
 * ({@link SecretMask}), auch in Einträgen aus früheren Versionen.
 */
public final class SqlHistory {

    /** Ein Eintrag der Historie. */
    public static final class Entry {
        private final long time;
        private final String connection;
        private final boolean ok;
        private final long millis;
        private final int rows;
        private final String sql;

        public Entry(long time, String connection, boolean ok, long millis, int rows, String sql) {
            this.time = time;
            this.connection = connection == null ? "" : connection;
            this.ok = ok;
            this.millis = millis;
            this.rows = rows;
            this.sql = sql == null ? "" : SecretMask.mask(sql);
        }

        public long getTime() { return time; }
        public String getConnection() { return connection; }
        public boolean isOk() { return ok; }
        public long getMillis() { return millis; }
        public int getRows() { return rows; }
        public String getSql() { return sql; }

        /** Die Anweisung in einer Zeile, Leerraum zusammengezogen. */
        public String oneLine() {
            return sql.replaceAll("\\s+", " ").trim();
        }
    }

    /** Wird gerufen, wenn sich die Historie ändert (beliebiger Thread). */
    public interface Listener {
        void historyChanged();
    }

    private static final int MAX = 2000;

    private final File file;
    private final List<Entry> entries = new ArrayList<Entry>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    public SqlHistory() {
        this(AppPaths.file("history.log"));
    }

    public SqlHistory(File file) {
        this.file = file;
        load();
    }

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    /** Hängt einen Eintrag an; eine unmittelbare Wiederholung ersetzt den letzten Eintrag. */
    public void add(Entry e) {
        synchronized (entries) {
            if (!entries.isEmpty()) {
                Entry last = entries.get(entries.size() - 1);
                if (last.sql.equals(e.sql) && last.connection.equals(e.connection)) {
                    entries.remove(entries.size() - 1);
                }
            }
            entries.add(e);
            while (entries.size() > MAX) {
                entries.remove(0);
            }
        }
        for (Listener l : listeners) {
            l.historyChanged();
        }
    }

    /** Einträge, neueste zuerst; {@code filter} sucht ohne Groß-/Kleinschreibung in SQL und Verbindung. */
    public List<Entry> list(String filter) {
        String f = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<Entry>();
        synchronized (entries) {
            for (int i = entries.size() - 1; i >= 0; i--) {
                Entry e = entries.get(i);
                if (f.isEmpty() || e.sql.toLowerCase(Locale.ROOT).contains(f)
                        || e.connection.toLowerCase(Locale.ROOT).contains(f)) {
                    out.add(e);
                }
            }
        }
        return out;
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
        for (Listener l : listeners) {
            l.historyChanged();
        }
    }

    /** Schreibt die Historie auf die Platte (beim Beenden und nach jedem Lauf). */
    public void save() throws IOException {
        List<Entry> copy;
        synchronized (entries) {
            copy = new ArrayList<Entry>(entries);
        }
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            for (Entry e : copy) {
                w.write(e.time + "\t" + escape(e.connection) + "\t" + (e.ok ? "1" : "0") + "\t" + e.millis + "\t"
                        + e.rows + "\t" + escape(e.sql));
                w.write('\n');
            }
        }
        if (file.exists() && !file.delete()) {
            throw new IOException("Historie nicht ersetzbar: " + file);
        }
        if (!tmp.renameTo(file)) {
            throw new IOException("Historie nicht speicherbar: " + file);
        }
    }

    private void load() {
        if (!file.isFile()) {
            return;
        }
        boolean secrets = false;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 6);
                if (p.length < 6) {
                    continue;
                }
                try {
                    String sql = unescape(p[5]);
                    Entry e = new Entry(Long.parseLong(p[0]), unescape(p[1]), "1".equals(p[2]),
                            Long.parseLong(p[3]), Integer.parseInt(p[4]), sql);
                    entries.add(e);
                    secrets |= !sql.equals(e.sql);
                } catch (NumberFormatException ex) {
                    // beschädigte Zeile überspringen
                }
            }
        } catch (IOException ex) {
            entries.clear();
            return;
        }
        if (secrets) {
            // Passwörter aus früheren Versionen: die Datei gleich maskiert neu schreiben
            try {
                save();
            } catch (IOException ex) {
                // beim Beenden wird die Historie ohnehin noch einmal geschrieben
            }
        }
    }

    static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "").replace("\n", "\\n");
    }

    static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
