package com.dan.oradev.gdal;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Findet die GDAL-Installationen des Rechners und fragt jede, was sie kann:
 * Version und Treiber. Gesucht wird im Suchpfad, an den Orten der gängigen
 * Windows-Pakete und in den Ordnern, die der Benutzer selbst genannt hat.
 */
public final class GdalFinder {

    /** Eine Zeile aus {@code --formats}, etwa {@code   GTiff -raster- (rw+vs): GeoTIFF}. */
    private static final Pattern DRIVER = Pattern.compile("^\\s+(\\S+)\\s+-([^-]+)-\\s+\\(([^)]*)\\):\\s*(.*)$");
    /** Ein Plugin, das zu einer anderen GDAL-Version gehört oder dem eine Bibliothek fehlt. */
    private static final Pattern NOT_REGISTERED = Pattern.compile("did not register a driver (\\S+)");

    private static final int TIMEOUT_MS = 20000;

    private GdalFinder() { }

    /**
     * Die Ordner, in denen GDAL liegen könnte, ohne Doppelte und in der
     * Reihenfolge: eigene Angaben, Suchpfad, bekannte Orte.
     *
     * @param extra vom Benutzer genannte Ordner
     * @param env   die Umgebung des Programms
     */
    public static List<File> candidates(Collection<File> extra, Map<String, String> env) {
        Set<String> seen = new LinkedHashSet<String>();
        List<File> out = new ArrayList<File>();
        if (extra != null) {
            for (File f : extra) {
                add(out, seen, f);
                // wer den Hauptordner eines Pakets nennt, meint dessen bin
                add(out, seen, new File(f, "bin"));
            }
        }
        String pathKey = GdalInstall.findKey(env, "PATH");
        if (pathKey != null) {
            for (String p : env.get(pathKey).split(Pattern.quote(File.pathSeparator))) {
                if (!p.trim().isEmpty()) {
                    add(out, seen, new File(p.trim()));
                }
            }
        }
        if (GdalInstall.windows()) {
            Set<String> roots = new LinkedHashSet<String>();
            for (String var : new String[] {"ProgramFiles", "ProgramW6432", "ProgramFiles(x86)"}) {
                String key = GdalInstall.findKey(env, var);
                if (key != null && !env.get(key).trim().isEmpty()) {
                    roots.add(env.get(key).trim());
                }
            }
            for (String root : roots) {
                add(out, seen, new File(root, "GDAL"));
                File[] subs = new File(root).listFiles();
                if (subs != null) {
                    for (File s : subs) {
                        if (s.isDirectory() && s.getName().toUpperCase(java.util.Locale.ROOT).startsWith("QGIS")) {
                            add(out, seen, new File(s, "bin"));
                        }
                    }
                }
            }
            add(out, seen, new File("C:\\OSGeo4W\\bin"));
            add(out, seen, new File("C:\\OSGeo4W64\\bin"));
        } else {
            add(out, seen, new File("/usr/bin"));
            add(out, seen, new File("/usr/local/bin"));
            add(out, seen, new File("/opt/homebrew/bin"));
        }
        return out;
    }

    private static void add(List<File> out, Set<String> seen, File dir) {
        if (dir == null || !GdalInstall.exe(dir, "gdalinfo").isFile()) {
            return;
        }
        String key = dir.getAbsolutePath();
        try {
            key = dir.getCanonicalPath();
        } catch (java.io.IOException ex) {
            // dann eben der Pfad, wie er dasteht
        }
        if (GdalInstall.windows()) {
            key = key.toLowerCase(java.util.Locale.ROOT);
        }
        if (seen.add(key)) {
            out.add(dir);
        }
    }

    /** Alle Installationen aus den Kandidaten, ungeprüft. */
    public static List<GdalInstall> installs(Collection<File> extra, Map<String, String> env) {
        List<GdalInstall> out = new ArrayList<GdalInstall>();
        for (File dir : candidates(extra, env)) {
            GdalInstall g = GdalInstall.at(dir);
            if (g != null) {
                out.add(g);
            }
        }
        return out;
    }

    /**
     * Fragt eine Installation nach Version und Treibern. Wartet auf die
     * Antworten; nicht auf dem EDT aufrufen.
     *
     * @param others Programmordner der anderen Installationen
     */
    public static void probe(GdalInstall g, Collection<File> others) {
        GdalRun.Result v = GdalRun.capture(new GdalCommand(g, "gdalinfo").arg("--version"), others, TIMEOUT_MS);
        g.setProbed();
        if (!v.isOk() || !v.getOut().contains("GDAL")) {
            g.setProblem(v.problem().isEmpty() ? "gdalinfo --version lieferte keine Version" : v.problem());
            return;
        }
        for (String l : v.getOut().split("\n")) {
            if (l.contains("GDAL")) {
                g.setVersionLine(l);
                break;
            }
        }
        readDrivers(g, GdalRun.capture(new GdalCommand(g, "gdalinfo").arg("--formats"), others, TIMEOUT_MS));
        if (g.has("ogrinfo")) {
            readDrivers(g, GdalRun.capture(new GdalCommand(g, "ogrinfo").arg("--formats"), others, TIMEOUT_MS));
        }
    }

    private static void readDrivers(GdalInstall g, GdalRun.Result r) {
        for (String l : r.getOut().split("\n")) {
            Matcher m = DRIVER.matcher(l);
            if (m.matches()) {
                g.addDriver(new GdalInstall.Driver(m.group(1), m.group(2).trim(), m.group(3).trim(), m.group(4).trim()));
            }
        }
        boolean proj = false;
        for (String l : (r.getErr() + "\n" + r.getOut()).split("\n")) {
            Matcher m = NOT_REGISTERED.matcher(l);
            if (m.find()) {
                String w = "Plugin für " + m.group(1) + " ließ sich nicht laden";
                if (!g.getWarnings().contains(w)) {
                    g.addWarning(w);
                }
            } else if (l.contains("PROJ:") && l.contains("no database context")) {
                proj = true;
            }
        }
        String w = "PROJ-Datenbank nicht gefunden";
        if (proj && !g.getWarnings().contains(w)) {
            g.addWarning(w);
        }
    }
}
