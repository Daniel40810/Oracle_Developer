package com.dan.oradev.store;

import java.io.File;

/**
 * Ablageorte von Oracle_Developer. Alles liegt lokal, damit das Werkzeug auch
 * dann startet, wenn die Datenbank noch nicht läuft.
 *
 * <p>Standard: {@code %APPDATA%\OracleDeveloper}. Mit der System-Property
 * {@code oradev.home} lässt sich der Ort umlenken (Tests, zweite Umgebung).</p>
 */
public final class AppPaths {

    /** System-Property, die das Datenverzeichnis überschreibt. */
    public static final String PROP_HOME = "oradev.home";

    private AppPaths() { }

    public static File dataDir() {
        String override = System.getProperty(PROP_HOME);
        File dir;
        if (override != null && !override.trim().isEmpty()) {
            dir = new File(override.trim());
        } else {
            String appData = System.getenv("APPDATA");
            dir = (appData != null && !appData.isEmpty())
                    ? new File(appData, "OracleDeveloper")
                    : new File(System.getProperty("user.home"), ".oracle_developer");
        }
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IllegalStateException("Datenverzeichnis nicht anlegbar: " + dir);
        }
        return dir;
    }

    public static File file(String name) {
        return new File(dataDir(), name);
    }
}
