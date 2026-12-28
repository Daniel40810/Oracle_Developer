package com.dan.oradev.conn;

import com.dan.oradev.store.AppPaths;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Die Freigaben für Claude in {@code mcp.properties}, getrennt von den Verbindungsprofilen. Schreiben darf nur Oracle_Developer; der
 * MCP-Server liest die Datei vor jedem Aufruf neu.
 *
 * <p>Zu jeder Freigabe gehört das Ziel, für das sie erteilt wurde (Benutzer, Rechner, Dienst). Zeigt das Profil später woandershin,
 * gilt sie nicht mehr. Im Zweifel ist nichts freigegeben: bei fehlender oder kaputter Datei, bei unbekannten Namen, bei SYS, SYSTEM und
 * jeder Anmelderolle.</p>
 */
public final class ClaudeShares {

    public static final String FILE = "mcp.properties";

    private static final String TARGET = ".ziel";

    private final File file;
    private final Properties entries = new Properties();

    public ClaudeShares() {
        this(AppPaths.file(FILE));
    }

    public ClaudeShares(File file) {
        this.file = file;
        if (file.isFile()) {
            // Files statt FileInputStream: So darf das Programm die Datei ersetzen, während der Server sie liest
            try (InputStream in = Files.newInputStream(file.toPath())) {
                entries.load(in);
            } catch (IOException | IllegalArgumentException ex) {
                entries.clear();
            }
        }
    }

    /**
     * Warum sich ein Profil nicht freigeben lässt, oder {@code null}. Gilt auch, wenn der Name in Anführungszeichen steht oder die
     * Anmeldung über einen anderen Benutzer läuft ({@code demo[system]}).
     */
    public static String blocked(ConnectionProfile p) {
        String u = p.getUser().replaceAll("[\"\\s]", "").toUpperCase(Locale.ROOT);
        return p.getRole() != ConnectionRole.DEFAULT || u.matches("(.*\\[)?SYS(TEM)?]?")
                ? "SYS, SYSTEM und Anmeldungen mit einer Rolle wie SYSDBA lassen sich nicht freigeben." : null;
    }

    /** Was an diesem Profil freigegeben ist; leer heißt, die Verbindung gibt es für Claude nicht. */
    public synchronized Set<ClaudeShare> of(ConnectionProfile p) {
        EnumSet<ClaudeShare> out = EnumSet.noneOf(ClaudeShare.class);
        String v = entries.getProperty(p.getId());
        if (v == null || blocked(p) != null || !target(p).equals(entries.getProperty(p.getId() + TARGET))) {
            return out;
        }
        for (String n : v.split(",")) {
            for (ClaudeShare s : ClaudeShare.values()) {
                if (s.name().equals(n.trim())) {
                    out.add(s);
                }
            }
        }
        return valid(out);
    }

    /** Beispielzeilen stehen in der Beschreibung des Schemas; ohne „Struktur“ gibt es sie nicht. */
    private static Set<ClaudeShare> valid(Set<ClaudeShare> s) {
        if (!s.contains(ClaudeShare.STRUCTURE)) {
            s.remove(ClaudeShare.SAMPLES);
        }
        return s;
    }

    /** Setzt die Freigabe eines Profils; eine leere Menge nimmt sie zurück. */
    public synchronized void set(ConnectionProfile p, Set<ClaudeShare> shares) throws IOException {
        Set<ClaudeShare> s = EnumSet.noneOf(ClaudeShare.class);
        s.addAll(shares);
        valid(s);
        String problem = blocked(p);
        if (problem != null && !s.isEmpty()) {
            throw new IllegalArgumentException(problem);
        }
        if (s.isEmpty()) {
            remove(p.getId());
            return;
        }
        StringBuilder names = new StringBuilder();
        for (ClaudeShare x : s) {
            names.append(names.length() == 0 ? "" : ",").append(x.name());
        }
        entries.setProperty(p.getId(), names.toString());
        entries.setProperty(p.getId() + TARGET, target(p));
        write();
    }

    /** Vergisst ein Profil, etwa weil es gelöscht wurde. */
    public synchronized void remove(String profileId) throws IOException {
        boolean had = entries.remove(profileId) != null;
        if (entries.remove(profileId + TARGET) != null || had) {
            write();
        }
    }

    /**
     * Nimmt eine Freigabe zurück, die wegen eines anderen Ziels nicht mehr gilt.
     *
     * @return {@code true}, wenn es eine gab
     */
    public synchronized boolean dropStale(ConnectionProfile p) throws IOException {
        if (entries.getProperty(p.getId()) == null || blocked(p) == null && target(p).equals(entries.getProperty(p.getId() + TARGET))) {
            return false;
        }
        remove(p.getId());
        return true;
    }

    private static String target(ConnectionProfile p) {
        return p.getUser().toUpperCase(Locale.ROOT) + '@' + p.getHost().toLowerCase(Locale.ROOT) + ':' + p.getPort() + (p.isSid() ? ':' : '/')
                + p.getService().toUpperCase(Locale.ROOT);
    }

    private void write() throws IOException {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(tmp.toPath())) {
            entries.store(out, "Oracle_Developer: Freigaben fuer Claude, je Verbindung");
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
