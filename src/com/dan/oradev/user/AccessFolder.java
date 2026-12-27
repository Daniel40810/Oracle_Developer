package com.dan.oradev.user;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Der Ordner für die Zugangsdaten: {@code zugangsdaten} im Projekt. Weil Passwörter darin stehen, wird erst
 * geschrieben, wenn feststeht, dass Git ihn nicht mitnimmt – oder dass er in keinem Git-Repository liegt.
 */
public final class AccessFolder {

    /** Name des Ordners im Projekt. */
    public static final String NAME = "zugangsdaten";

    /** Wie es um den Ordner steht. */
    public enum State {
        /** In einem Git-Repository und durch {@code .gitignore} ausgeblendet. */
        IGNORED,
        /** In keinem Git-Repository. */
        NO_GIT,
        /** Git nähme den Inhalt mit. */
        VISIBLE
    }

    private final File dir;

    public AccessFolder(File dir) {
        this.dir = dir.getAbsoluteFile();
    }

    public File getDir() { return dir; }

    // ------------------------------------------------------------------ Projektordner

    /**
     * Sucht den Projektordner aufwärts: vom Programm (die .exe liegt unter {@code exe/OracleDeveloper}, das JAR unter
     * {@code dist}) und vom Arbeitsverzeichnis (NetBeans startet im Projekt). {@code null}, wenn es keinen gibt.
     */
    public static File findProject() {
        List<File> starts = new ArrayList<File>();
        String exe = System.getProperty("jpackage.app-path");
        if (exe != null && !exe.isEmpty()) {
            starts.add(new File(exe));
        }
        try {
            starts.add(new File(AccessFolder.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (Exception | LinkageError ex) {
            // ohne Ortsangabe bleibt das Arbeitsverzeichnis
        }
        starts.add(new File(System.getProperty("user.dir", ".")));
        for (File s : starts) {
            File p = findProject(s);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    /** Der nächste Ordner aufwärts, der wie dieses NetBeans-Projekt aussieht. */
    static File findProject(File start) {
        for (File f = start.getAbsoluteFile(); f != null; f = f.getParentFile()) {
            if (new File(f, "nbproject").isDirectory() && new File(f, "build.xml").isFile()) {
                return f;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Git

    /** Der Ordner mit {@code .git} über den Zugangsdaten; {@code null} außerhalb eines Repositorys. */
    public File repository() {
        for (File f = dir; f != null; f = f.getParentFile()) {
            if (new File(f, ".git").exists()) {
                return f;
            }
        }
        return null;
    }

    public State state() {
        File repo = repository();
        if (repo == null) {
            return State.NO_GIT;
        }
        return ruleFound(repo) || gitSays(repo) ? State.IGNORED : State.VISIBLE;
    }

    /** Pfad des Ordners im Repository mit Schrägstrichen, z. B. {@code zugangsdaten}; leer für das Repository selbst. */
    private String relative(File repo) {
        String r = repo.getAbsoluteFile().toPath().relativize(dir.toPath()).toString().replace('\\', '/');
        return r;
    }

    /**
     * Ob die {@code .gitignore} im Repository den Ordner oder einen darüber ausdrücklich nennt. Muster mit Platzhaltern
     * oder Ausnahmen ({@code !}) wertet das nicht aus; dann entscheidet Git selbst.
     */
    private boolean ruleFound(File repo) {
        String rel = relative(repo);
        if (rel.isEmpty()) {
            return false;
        }
        boolean found = false;
        for (String line : lines(new File(repo, ".gitignore"))) {
            String l = line.trim();
            if (l.startsWith("!")) {
                return false;
            }
            if (l.isEmpty() || l.startsWith("#")) {
                continue;
            }
            boolean anchored = l.startsWith("/") || l.replaceAll("/$", "").contains("/");
            String p = l.replaceAll("^/", "").replaceAll("/$", "");
            if (p.isEmpty()) {
                continue;
            }
            if (anchored) {
                found |= rel.equals(p) || rel.startsWith(p + "/");
            } else {
                found |= ("/" + rel + "/").contains("/" + p + "/");
            }
        }
        return found;
    }

    private static List<String> lines(File f) {
        List<String> out = new ArrayList<String>();
        if (f.isFile()) {
            try {
                for (String l : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
                    out.add(l);
                }
            } catch (IOException ex) {
                out.clear();
            }
        }
        return out;
    }

    /** Fragt Git selbst, falls es im Pfad liegt; ohne Git gilt der Ordner als nicht ausgeblendet. */
    private boolean gitSays(File repo) {
        String rel = relative(repo);
        Process p = null;
        try {
            p = new ProcessBuilder("git", "check-ignore", "-q", (rel.isEmpty() ? "" : rel + "/") + "Probe.pdf")
                    .directory(repo).redirectErrorStream(true).start();
            p.getOutputStream().close();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException ex) {
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    /** Hängt den Ordner an die {@code .gitignore} des Repositorys an, mit deren Zeilenenden. */
    public void addRule() throws IOException {
        File repo = repository();
        if (repo == null) {
            return;
        }
        String rel = relative(repo);
        if (rel.isEmpty()) {
            throw new IOException("Das Repository selbst lässt sich nicht ausblenden. Bitte einen eigenen Ordner wählen.");
        }
        File f = new File(repo, ".gitignore");
        String old = f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
        String nl = old.contains("\r\n") ? "\r\n" : "\n";
        String add = (old.isEmpty() || old.endsWith("\n") ? "" : nl) + "/" + rel + "/" + nl;
        try (OutputStream out = new FileOutputStream(f, true)) {
            out.write(add.getBytes(StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ Schreiben

    /** Legt den Ordner an und probiert, ob er sich beschreiben lässt; wirft, wenn Git ihn mitnähme. */
    public void prepare() throws IOException {
        if (state() == State.VISIBLE) {
            throw new IOException("Git blendet den Ordner nicht aus: " + dir + ". Erst in .gitignore eintragen.");
        }
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Ordner nicht anlegbar: " + dir);
        }
        File probe = File.createTempFile("probe", ".tmp", dir);
        if (!probe.delete()) {
            probe.deleteOnExit();
        }
    }

    /** Wie {@link #prepare()}, mit einem Satz dazu für die Liste. */
    String ready() throws IOException {
        prepare();
        return state() == State.IGNORED ? "von Git ausgeblendet" : "in keinem Git-Repository";
    }

    // ------------------------------------------------------------------ Blätter

    /** Zusatz im Namen eines Blatts, dessen Passwort nicht mehr gilt. */
    static final String OLD = " (alt)";

    /** Name der PDF-Datei, z. B. {@code Zugang HAFEN 2026-12-27 2250.pdf}. */
    static String pdfName(String user, long now) {
        return "Zugang " + user.replaceAll("[^A-Z0-9_$#]", "_") + " "
                + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.GERMANY).format(new Date(now)) + ".pdf";
    }

    /** Die Blätter eines Benutzers in diesem Ordner, nach Namen; {@code valid}: ohne die alten. */
    List<File> sheets(String user, boolean valid) {
        Pattern p = Pattern.compile("Zugang " + Pattern.quote(user.replaceAll("[^A-Z0-9_$#]", "_"))
                + " \\d{4}-\\d\\d-\\d\\d \\d{4}( \\(\\d+\\))?" + (valid ? "" : "( \\(alt\\)( \\(\\d+\\))?)?") + "\\.pdf");
        List<File> out = new ArrayList<File>();
        File[] all = dir.listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.isFile() && p.matcher(f.getName()).matches()) {
                    out.add(f);
                }
            }
        }
        Collections.sort(out);
        return out;
    }

    /** Kennzeichnet ein Blatt mit „(alt)“: Es bleibt liegen, sein Passwort gilt aber nicht mehr. */
    static File retire(File sheet) throws IOException {
        String n = sheet.getName();
        File to = new AccessFolder(sheet.getParentFile()).file(n.substring(0, n.length() - 4) + OLD + ".pdf");
        if (!sheet.renameTo(to)) {
            throw new IOException(n + " lässt sich nicht umbenennen. Ist das PDF noch geöffnet?");
        }
        return to;
    }

    /** Eine noch freie Datei mit diesem Namen, sonst mit „ (2)“, „ (3)“ … */
    public File file(String name) {
        int dot = name.lastIndexOf('.');
        File f = new File(dir, name);
        for (int i = 2; f.exists(); i++) {
            f = new File(dir, name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
        }
        return f;
    }
}
