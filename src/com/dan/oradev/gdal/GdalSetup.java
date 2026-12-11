package com.dan.oradev.gdal;

import com.dan.oradev.store.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

/**
 * Die GDAL-Installationen, mit denen das Programm arbeitet, und die Wahl,
 * welche wofür genommen wird: die neueste für Auskunft und Umwandlung, eine
 * mit GeoRaster-Treiber fürs Laden in die Datenbank.
 */
public final class GdalSetup {

    /** Einstellung: vom Benutzer genannte Ordner, durch {@code |} getrennt. */
    public static final String KEY_DIRS = "gdal.dirs";

    private final Settings settings;
    private final Supplier<List<GdalInstall>> source;
    private volatile List<GdalInstall> installs = Collections.emptyList();
    private volatile boolean scanned;
    private boolean scanning;
    private final List<Runnable> waiting = new ArrayList<Runnable>();

    public GdalSetup(final Settings settings) {
        this.settings = settings;
        this.source = () -> GdalFinder.installs(extraDirs(), System.getenv());
    }

    /** Für Prüfläufe: Die Installationen kommen aus der Quelle statt von der Platte. */
    public GdalSetup(Settings settings, Supplier<List<GdalInstall>> source) {
        this.settings = settings;
        this.source = source;
    }

    /** Die vom Benutzer genannten Ordner. */
    public List<File> extraDirs() {
        List<File> out = new ArrayList<File>();
        String all = settings == null ? "" : settings.get(KEY_DIRS, "");
        for (String p : all.split("\\|")) {
            if (!p.trim().isEmpty()) {
                out.add(new File(p.trim()));
            }
        }
        return out;
    }

    /** Merkt sich einen Ordner; {@code false}, wenn dort kein GDAL liegt. */
    public boolean addDir(File dir) {
        File bin = GdalInstall.at(dir) != null ? dir : new File(dir, "bin");
        if (GdalInstall.at(bin) == null) {
            return false;
        }
        List<File> dirs = extraDirs();
        for (File f : dirs) {
            if (GdalInstall.same(f, bin)) {
                return true;
            }
        }
        dirs.add(bin);
        StringBuilder sb = new StringBuilder();
        for (File f : dirs) {
            if (sb.length() > 0) {
                sb.append('|');
            }
            sb.append(f.getPath());
        }
        settings.put(KEY_DIRS, sb.toString());
        return true;
    }

    /** Sucht und prüft alle Installationen. Wartet auf die Antworten; nicht auf dem EDT aufrufen. */
    public void scan() {
        List<GdalInstall> found = new ArrayList<GdalInstall>(source.get());
        List<File> bins = new ArrayList<File>();
        for (GdalInstall g : found) {
            bins.add(g.getBinDir());
        }
        for (GdalInstall g : found) {
            if (!g.isProbed()) {
                GdalFinder.probe(g, othersOf(g, bins));
            }
        }
        // die neueste zuerst
        Collections.sort(found, (a, b) -> b.compareVersion(a));
        installs = Collections.unmodifiableList(found);
        scanned = true;
    }

    /** Sucht im Hintergrund; {@code done} kommt auf dem EDT. Läuft schon eine Suche, wartet {@code done} auf sie. */
    public void scanAsync(final Runnable done) {
        synchronized (waiting) {
            if (done != null) {
                waiting.add(done);
            }
            if (scanning) {
                return;
            }
            scanning = true;
        }
        Thread t = new Thread(() -> {
            try {
                scan();
            } catch (RuntimeException ex) {
                installs = Collections.emptyList();
                scanned = true;
            }
            final List<Runnable> run;
            synchronized (waiting) {
                run = new ArrayList<Runnable>(waiting);
                waiting.clear();
                scanning = false;
            }
            SwingUtilities.invokeLater(() -> {
                for (Runnable r : run) {
                    r.run();
                }
            });
        }, "oradev-gdal-scan");
        t.setDaemon(true);
        t.start();
    }

    /** {@code true}, sobald einmal gesucht wurde. */
    public boolean isScanned() { return scanned; }

    public List<GdalInstall> getInstalls() { return installs; }

    private static List<File> othersOf(GdalInstall g, Collection<File> bins) {
        List<File> out = new ArrayList<File>();
        for (File f : bins) {
            if (!GdalInstall.same(f, g.getBinDir())) {
                out.add(f);
            }
        }
        return out;
    }

    /** Programmordner aller anderen Installationen: Sie fallen bei einem Lauf aus dem Suchpfad. */
    public List<File> othersOf(GdalInstall g) {
        List<File> bins = new ArrayList<File>();
        for (GdalInstall i : installs) {
            bins.add(i.getBinDir());
        }
        return othersOf(g, bins);
    }

    /** Die neueste benutzbare Installation mit dem Programm, oder {@code null}. */
    public GdalInstall newestWith(String program) {
        for (GdalInstall g : installs) {
            if (g.isUsable() && g.has(program)) {
                return g;
            }
        }
        return null;
    }

    /** Für Auskunft und Umwandlung von Dateien: die neueste Installation. */
    public GdalInstall converter() {
        return newestWith("gdal_translate");
    }

    /** Fürs Laden in die Datenbank: die neueste Installation, deren GeoRaster-Treiber schreiben kann. */
    public GdalInstall loader() {
        for (GdalInstall g : installs) {
            if (g.isUsable() && g.hasGeoRaster() && g.has("gdal_translate")) {
                return g;
            }
        }
        return null;
    }

    /**
     * Was an der Umgebung des Rechners auffällt: systemweite Variablen, die
     * auf eine bestimmte Installation zeigen. Das Programm setzt sie je Lauf
     * selbst; die Zeilen erklären, warum dieselben Befehle in einer Konsole
     * anders ausgehen können.
     */
    public List<String> environmentNotes(Map<String, String> env) {
        List<String> out = new ArrayList<String>();
        if (installs.size() < 2) {
            return out;
        }
        for (String name : GdalInstall.BOUND) {
            String key = GdalInstall.findKey(env, name);
            if (key != null && !env.get(key).trim().isEmpty()) {
                out.add(name + "=" + env.get(key).trim());
            }
        }
        return out;
    }
}
