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

    /**
     * Das Datenverzeichnis, ohne es anzulegen. Für den MCP-Server: Was ein Programm schreibt, das Claude Desktop gestartet hat,
     * leitet Windows unter {@code %APPDATA%} womöglich um; er liest dort deshalb nur.
     */
    public static File existingDir() {
        String override = System.getProperty(PROP_HOME);
        if (override != null && !override.trim().isEmpty()) {
            return new File(override.trim());
        }
        String appData = System.getenv("APPDATA");
        return (appData != null && !appData.isEmpty())
                ? new File(appData, "OracleDeveloper")
                : new File(System.getProperty("user.home"), ".oracle_developer");
    }

    public static File dataDir() {
        File dir = existingDir();
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IllegalStateException("Datenverzeichnis nicht anlegbar: " + dir);
        }
        return dir;
    }

    public static File file(String name) {
        return new File(dataDir(), name);
    }
}
