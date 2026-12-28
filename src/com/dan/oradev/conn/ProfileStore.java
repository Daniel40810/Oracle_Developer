package com.dan.oradev.conn;

import com.dan.oradev.store.AppPaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

/** Lokale Ablage der Verbindungsprofile ({@code connections.properties}). */
public final class ProfileStore {

    private static final String KEY_IDS = "ids";

    private final File file;
    private final List<ConnectionProfile> profiles = new ArrayList<ConnectionProfile>();

    public ProfileStore() {
        this(AppPaths.file("connections.properties"));
    }

    public ProfileStore(File file) {
        this.file = file;
        load();
    }

    /** Sortierte Kopie aller Profile. */
    public synchronized List<ConnectionProfile> list() {
        List<ConnectionProfile> out = new ArrayList<ConnectionProfile>();
        for (ConnectionProfile p : profiles) {
            out.add(p.copy());
        }
        Collections.sort(out, new Comparator<ConnectionProfile>() {
            @Override
            public int compare(ConnectionProfile a, ConnectionProfile b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    public synchronized ConnectionProfile find(String id) {
        for (ConnectionProfile p : profiles) {
            if (p.getId().equals(id)) {
                return p.copy();
            }
        }
        return null;
    }

    public synchronized boolean isNameTaken(String name, String exceptId) {
        for (ConnectionProfile p : profiles) {
            if (p.getName().equalsIgnoreCase(name) && !p.getId().equals(exceptId)) {
                return true;
            }
        }
        return false;
    }

    /** Legt ein Profil an oder ersetzt das mit derselben Id. */
    public synchronized void save(ConnectionProfile profile) throws IOException {
        String problem = profile.validate();
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        if (isNameTaken(profile.getName(), profile.getId())) {
            throw new IllegalArgumentException("Name bereits vergeben: " + profile.getName());
        }
        ConnectionProfile copy = profile.copy();
        int idx = indexOf(copy.getId());
        if (idx >= 0) {
            profiles.set(idx, copy);
        } else {
            profiles.add(copy);
        }
        persist();
    }

    public synchronized boolean delete(String id) throws IOException {
        int idx = indexOf(id);
        if (idx < 0) {
            return false;
        }
        profiles.remove(idx);
        persist();
        return true;
    }

    private int indexOf(String id) {
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).getId().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private void load() {
        profiles.clear();
        if (!file.isFile()) {
            return;
        }
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(file)) {
            p.load(in);
        } catch (IOException ex) {
            return;
        }
        for (String id : p.getProperty(KEY_IDS, "").split(",")) {
            id = id.trim();
            if (id.isEmpty()) {
                continue;
            }
            ConnectionProfile c = new ConnectionProfile(id);
            c.setName(p.getProperty(id + ".name", ""));
            c.setHost(p.getProperty(id + ".host", "localhost"));
            c.setPort(parseInt(p.getProperty(id + ".port"), 1521));
            c.setService(p.getProperty(id + ".service", ""));
            c.setSid(Boolean.parseBoolean(p.getProperty(id + ".sid", "false")));
            c.setUser(p.getProperty(id + ".user", ""));
            c.setRole(parseRole(p.getProperty(id + ".role")));
            c.setColorHex(p.getProperty(id + ".color", "#00B5AD"));
            c.setSavePassword(Boolean.parseBoolean(p.getProperty(id + ".savePassword", "false")));
            c.setClaudeAccess(ClaudeAccess.parse(p.getProperty(id + ".claude")));
            profiles.add(c);
        }
    }

    private void persist() throws IOException {
        Properties p = new Properties();
        StringBuilder ids = new StringBuilder();
        for (ConnectionProfile c : profiles) {
            String id = c.getId();
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(id);
            p.setProperty(id + ".name", c.getName());
            p.setProperty(id + ".host", c.getHost());
            p.setProperty(id + ".port", Integer.toString(c.getPort()));
            p.setProperty(id + ".service", c.getService());
            p.setProperty(id + ".sid", Boolean.toString(c.isSid()));
            p.setProperty(id + ".user", c.getUser());
            p.setProperty(id + ".role", c.getRole().name());
            p.setProperty(id + ".color", c.getColorHex());
            p.setProperty(id + ".savePassword", Boolean.toString(c.isSavePassword()));
            p.setProperty(id + ".claude", c.getClaudeAccess().name());
        }
        p.setProperty(KEY_IDS, ids.toString());
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            p.store(out, "Oracle_Developer Verbindungsprofile (ohne Passwoerter)");
        }
        if (file.exists() && !file.delete()) {
            throw new IOException("Profil-Datei nicht ersetzbar: " + file);
        }
        if (!tmp.renameTo(file)) {
            throw new IOException("Profil-Datei nicht speicherbar: " + file);
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (RuntimeException ex) {
            return def;
        }
    }

    private static ConnectionRole parseRole(String s) {
        try {
            return ConnectionRole.valueOf(s);
        } catch (RuntimeException ex) {
            return ConnectionRole.DEFAULT;
        }
    }
}
