package com.dan.oradev.mcp;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.store.AppPaths;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Das Werkzeug des Vorversuchs. Es klärt auf dem echten Rechner, was sich im Voraus nicht sicher sagen lässt: welche
 * Protokoll-Fassung ankommt, ob Profile und Tresor lesbar sind und wohin geschriebene Dateien gelangen. Aus den Profilen nennt es
 * nur die Anzahl, von den Passwörtern nur, ob sich eines entschlüsseln lässt.
 *
 * <p>Der Bericht liegt danach auch neben dem Programm. Ob die Dateien für andere Programme sichtbar sind, sagt erst
 * {@code Phase39Vorversuch}, von außen gestartet.</p>
 */
public final class ProbeTool extends McpTool {

    /** Name aller Dateien des Vorversuchs. */
    public static final String FILE = "vorversuch.txt";
    /** Eigener Ordner unter {@code %APPDATA%}, damit nichts in den Daten des Programms landet. */
    public static final String ROAMING_DIR = "OracleDeveloper-Vorversuch";

    private final File programDir;
    private final File appData;
    private final File localAppData;
    private final File home;
    private final File data;
    private final PasswordVault vault;

    public ProbeTool() {
        this(programDir(), env("APPDATA"), env("LOCALAPPDATA"), new File(System.getProperty("user.home")), AppPaths.existingDir(),
                DpapiPasswordVault.isSupported() ? new DpapiPasswordVault(new File(AppPaths.existingDir(), "vault.properties")) : null);
    }

    /** Für Prüfungen: alle Orte vorgegeben; {@code null} heißt, den Ort gibt es nicht. */
    public ProbeTool(File programDir, File appData, File localAppData, File home, File data, PasswordVault vault) {
        super("vorversuch", "Vorversuch", "Prüft, ob Oracle_Developer von hier aus erreichbar ist: Protokoll-Fassung, Lesen der "
                + "Verbindungsprofile und des Passwort-Tresors (ohne Inhalte), Schreiben zweier kleiner Testdateien. "
                + "Aufrufen, wenn der Benutzer nach dem Vorversuch fragt, und den Bericht unverändert zeigen.", false);
        this.programDir = programDir;
        this.appData = appData;
        this.localAppData = localAppData;
        this.home = home;
        this.data = data;
        this.vault = vault;
    }

    /** Ordner für alles, was der Server später schreibt; außerhalb von {@code AppData}. */
    public static File serverDir(File home) {
        return new File(home, ".oracledeveloper");
    }

    @Override
    protected String run(Map<String, Object> args, McpCall call) {
        Date now = new Date();
        // Die Kennung verbindet den Bericht mit den Dateien: So fällt auf, wenn von außen eine ältere zu sehen ist
        String mark = "Kennung " + Long.toString(now.getTime(), 36).toUpperCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        sb.append("# Vorversuch Oracle_Developer MCP\n\n");
        sb.append(new SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(now)).append(" · ").append(mark).append("\n\n");

        sb.append("## 1 Start und Protokoll\n\n");
        line(sb, "Es fragt", call.getClient());
        line(sb, "Fassung", call.getVersion() + (call.isModern() ? " (neu, ohne Begrüßung)" : " (alt, mit Begrüßung)"));
        line(sb, "Programm", programDir == null ? "nicht aus einem Programmordner gestartet" : shorten(programDir));
        line(sb, "Umgebung", "APPDATA " + there(appData) + ", LOCALAPPDATA " + there(localAppData) + ", Java "
                + System.getProperty("java.version") + ", " + System.getProperty("os.name"));

        sb.append("\n## 2 Lesen\n\n");
        readProfiles(sb);

        sb.append("\n## 3 Schreiben\n\n");
        if (appData == null) {
            line(sb, "In AppData", "übersprungen, APPDATA ist nicht gesetzt");
        } else {
            write(sb, "In AppData", new File(new File(appData, ROAMING_DIR), FILE), mark);
            redirected(sb, mark);
        }
        write(sb, "Im Benutzerordner", new File(serverDir(home), FILE), mark);

        sb.append("\n## 4 Noch offen\n\nOb andere Programme diese Dateien sehen, zeigt `Phase39Vorversuch` in NetBeans.\n");
        if (programDir != null) {
            // zuletzt, damit der Bericht vollständig ist; sein eigener Erfolg steht nur in der Antwort
            write(sb, "Bericht neben dem Programm", new File(programDir, FILE), sb.toString());
        }
        return sb.toString();
    }

    private void readProfiles(StringBuilder sb) {
        File file = new File(data, "connections.properties");
        if (!file.isFile()) {
            line(sb, "Profile", "nicht gefunden in " + shorten(data));
            return;
        }
        List<ConnectionProfile> profiles;
        try {
            profiles = new ProfileStore(file).list();
        } catch (RuntimeException ex) {
            line(sb, "Profile", "nicht lesbar: " + ex.getClass().getSimpleName());
            return;
        }
        List<ConnectionProfile> saved = new ArrayList<ConnectionProfile>();
        for (ConnectionProfile p : profiles) {
            if (p.isSavePassword()) {
                saved.add(p);
            }
        }
        line(sb, "Profile", profiles.isEmpty() ? "Datei gefunden, aber kein Profil darin" : "lesbar, " + profiles.size()
                + ", davon mit gemerktem Passwort " + saved.size());
        if (vault == null) {
            line(sb, "Tresor", "übersprungen, den gibt es nur unter Windows");
        } else if (saved.isEmpty()) {
            line(sb, "Tresor", "übersprungen, kein Passwort gemerkt");
        } else {
            long t0 = System.nanoTime();
            String result = "kein Eintrag zu einem Profil";
            for (ConnectionProfile p : saved) {
                try {
                    char[] secret = vault.load(p.getId());
                    if (secret == null) {
                        continue;
                    }
                    Arrays.fill(secret, '\0');
                    result = "entschlüsselt";
                } catch (Exception ex) {
                    result = "nicht lesbar: " + ex.getMessage();
                }
                break;
            }
            line(sb, "Tresor", result + String.format(Locale.GERMANY, " (%.1f s)", (System.nanoTime() - t0) / 1e9));
        }
    }

    private void write(StringBuilder sb, String what, File file, String text) {
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Files.write(file.toPath(), (text + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ex) {
            line(sb, what, "nicht möglich: " + ex.getClass().getSimpleName() + " bei " + shorten(file));
            return;
        }
        String real;
        try {
            real = shorten(file.toPath().toRealPath().toFile());
        } catch (IOException | RuntimeException ex) {
            real = "unbekannt";
        }
        line(sb, what, shorten(file) + (real.equalsIgnoreCase(shorten(file)) ? "" : ", tatsächlich " + real));
    }

    /** Sucht die Datei dort, wohin Windows die Schreibzugriffe eines Paket-Programms umleitet. */
    private void redirected(StringBuilder sb, String mark) {
        File found = findRedirected(localAppData, mark);
        line(sb, "Umgeleitet", found == null ? "nein, in keinem Paketordner gefunden" : "ja, nach " + shorten(found));
    }

    /** Die umgeleitete Datei mit diesem Text, oder {@code null}. */
    public static File findRedirected(File localAppData, String mark) {
        File[] packages = localAppData == null ? null : new File(localAppData, "Packages").listFiles();
        if (packages == null) {
            return null;
        }
        for (File p : packages) {
            File f = new File(p, "LocalCache/Roaming/" + ROAMING_DIR + "/" + FILE);
            try {
                if (f.isFile() && new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains(mark)) {
                    return f;
                }
            } catch (IOException | RuntimeException ex) {
                // ein fremder Paketordner; nicht lesbar heißt hier nicht unserer
            }
        }
        return null;
    }

    private static void line(StringBuilder sb, String what, String value) {
        sb.append("- **").append(what).append(":** ").append(value).append('\n');
    }

    private static String there(File dir) {
        return dir == null ? "fehlt" : dir.isDirectory() ? "vorhanden" : "zeigt ins Leere";
    }

    /** Der Pfad ohne den Namen des Benutzers. */
    private String shorten(File f) {
        String p = f.getAbsolutePath();
        String real = home.getAbsolutePath();
        try {
            real = home.toPath().toRealPath().toString();
        } catch (IOException | RuntimeException ex) {
            // den Ordner gibt es nicht; dann zählt die Schreibweise, die da ist
        }
        for (String h : new String[] {home.getAbsolutePath(), real}) {
            if (p.regionMatches(true, 0, h, 0, h.length())) {
                return "~" + p.substring(h.length());
            }
        }
        return p;
    }

    private static File env(String name) {
        String v = System.getenv(name);
        return v == null || v.trim().isEmpty() ? null : new File(v);
    }

    /** Der Ordner der .exe; {@code null}, wenn das Programm ohne sie läuft (dann startet es {@code java}). */
    private static File programDir() {
        String app = System.getProperty("jpackage.app-path");
        return app == null ? null : new File(app).getAbsoluteFile().getParentFile();
    }
}
