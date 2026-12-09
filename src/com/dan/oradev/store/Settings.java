package com.dan.oradev.store;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/** Einfache, dateigestützte Einstellungen (Fenster, Theme, Dock-Aufteilung). */
public final class Settings {

    private final File file;
    private final Properties props = new Properties();

    public Settings() {
        this(AppPaths.file("settings.properties"));
    }

    public Settings(File file) {
        this.file = file;
        load();
    }

    private void load() {
        if (!file.isFile()) {
            return;
        }
        try (InputStream in = new FileInputStream(file)) {
            props.load(in);
        } catch (IOException ex) {
            // Defekte Einstellungen dürfen den Start nicht verhindern.
            props.clear();
        }
    }

    public void save() throws IOException {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            props.store(out, "Oracle_Developer Einstellungen");
        }
        if (file.exists() && !file.delete()) {
            throw new IOException("Alte Einstellungen nicht ersetzbar: " + file);
        }
        if (!tmp.renameTo(file)) {
            throw new IOException("Einstellungen nicht speicherbar: " + file);
        }
    }

    public String get(String key, String def) {
        return props.getProperty(key, def);
    }

    public void put(String key, String value) {
        if (value == null) {
            props.remove(key);
        } else {
            props.setProperty(key, value);
        }
    }

    public int getInt(String key, int def) {
        try {
            return Integer.parseInt(props.getProperty(key, "").trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public void putInt(String key, int value) {
        props.setProperty(key, Integer.toString(value));
    }

    public double getDouble(String key, double def) {
        try {
            return Double.parseDouble(props.getProperty(key, "").trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public void putDouble(String key, double value) {
        props.setProperty(key, Double.toString(value));
    }

    public File getFile() {
        return file;
    }
}
