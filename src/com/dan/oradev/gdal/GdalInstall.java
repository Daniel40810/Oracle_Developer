package com.dan.oradev.gdal;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Eine GDAL-Installation: der Ordner mit den Programmen, dazu die Ordner für
 * Plugins, Daten und PROJ, die zu genau dieser Installation gehören.
 *
 * <p>Auf einem Rechner liegen oft mehrere Stände nebeneinander (ein eigenes
 * GDAL, das von QGIS). Systemweite Variablen wie {@code GDAL_DRIVER_PATH}
 * gelten dann für alle und lassen ein GDAL die Plugins eines anderen laden.
 * Deshalb baut {@link #applyEnvironment} für jeden Lauf eine eigene Umgebung.</p>
 */
public final class GdalInstall {

    /** Variablen, die auf eine bestimmte Installation zeigen und deshalb je Lauf neu gesetzt werden. */
    static final String[] BOUND = {"GDAL_DRIVER_PATH", "GDAL_DATA", "PROJ_LIB", "PROJ_DATA"};

    /** Ein Treiber aus der Liste von {@code --formats}. */
    public static final class Driver {
        private final String name;
        private final String kind;
        private final String flags;
        private final String title;

        Driver(String name, String kind, String flags, String title) {
            this.name = name;
            this.kind = kind;
            this.flags = flags;
            this.title = title;
        }

        public String getName() { return name; }
        /** {@code raster}, {@code vector}, {@code raster,vector} oder {@code unknown kind}. */
        public String getKind() { return kind; }
        /** Etwa {@code rw+s}: lesen, schreiben, anlegen, Unterdatensätze. */
        public String getFlags() { return flags; }
        public String getTitle() { return title; }

        public boolean canRead() { return flags.indexOf('r') >= 0; }
        public boolean canWrite() { return flags.indexOf('w') >= 0; }

        /** Ein Platzhalter für ein Plugin, das sich nicht laden ließ, ist nicht benutzbar. */
        public boolean isUsable() {
            return canRead() && !kind.contains("unknown");
        }
    }

    private final File binDir;
    private final File pluginDir;
    private final File dataDir;
    private final File projDir;
    private final List<String> launcher;

    private String versionLine = "";
    private String version = "";
    private String problem;
    private boolean probed;
    private final Map<String, Driver> rasterDrivers = new LinkedHashMap<String, Driver>();
    private final Map<String, Driver> vectorDrivers = new LinkedHashMap<String, Driver>();
    private final List<String> warnings = new ArrayList<String>();

    private GdalInstall(File binDir, File pluginDir, File dataDir, File projDir, List<String> launcher) {
        this.binDir = binDir;
        this.pluginDir = pluginDir;
        this.dataDir = dataDir;
        this.projDir = projDir;
        this.launcher = launcher;
    }

    /**
     * Die Installation in einem Ordner oder {@code null}, wenn dort kein
     * {@code gdalinfo} liegt. Plugin-, Daten- und PROJ-Ordner werden an den
     * Stellen gesucht, an denen die gängigen Pakete sie ablegen.
     */
    public static GdalInstall at(File binDir) {
        if (binDir == null || !exe(binDir, "gdalinfo").isFile()) {
            return null;
        }
        File root = binDir.getParentFile();
        File plugins = firstDir(new File(binDir, "gdalplugins"), sub(root, "apps/gdal/lib/gdalplugins"),
                sub(root, "lib/gdalplugins"), sub(root, "apps/gdal/share/gdal/gdalplugins"));
        File data = firstDir(new File(binDir, "gdal-data"), sub(root, "apps/gdal/share/gdal"), sub(root, "share/gdal"));
        File proj = firstDir(new File(binDir, "projlib"), sub(root, "share/proj"), sub(root, "apps/proj/share/proj"));
        return new GdalInstall(binDir, plugins, data, proj, null);
    }

    /**
     * Eine Installation, deren Programme über eine vorangestellte
     * Befehlszeile laufen (Prüfläufe mit einem Stellvertreter): aus
     * {@code gdalinfo -json x} wird {@code launcher… gdalinfo -json x}.
     */
    public static GdalInstall launched(File binDir, List<String> launcher) {
        return new GdalInstall(binDir, null, null, null, new ArrayList<String>(launcher));
    }

    private static File sub(File root, String path) {
        return root == null ? null : new File(root, path.replace('/', File.separatorChar));
    }

    private static File firstDir(File... candidates) {
        for (File f : candidates) {
            if (f != null && f.isDirectory()) {
                return f;
            }
        }
        return null;
    }

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static File exe(File dir, String program) {
        return new File(dir, windows() ? program + ".exe" : program);
    }

    // ------------------------------------------------------------------ Programme

    public File getBinDir() { return binDir; }
    public File getPluginDir() { return pluginDir; }
    public File getDataDir() { return dataDir; }
    public File getProjDir() { return projDir; }

    /** {@code true}, wenn die Installation das Programm mitbringt. */
    public boolean has(String program) {
        return launcher != null || exe(binDir, program).isFile();
    }

    /** Das neue, einheitliche Programm {@code gdal} (ab 3.11). */
    public boolean hasNewCli() {
        return launcher == null ? has("gdal") : atLeast(3, 11);
    }

    /** Anfang der Befehlszeile für ein Programm dieser Installation. */
    public List<String> command(String program) {
        List<String> out = new ArrayList<String>();
        if (launcher != null) {
            out.addAll(launcher);
            out.add(program);
        } else {
            out.add(exe(binDir, program).getPath());
        }
        return out;
    }

    // ------------------------------------------------------------------ Umgebung

    /**
     * Richtet die Umgebung eines Prozesses auf diese Installation aus: Die
     * Variablen, die auf eine Installation zeigen, werden entfernt und, wo
     * diese Installation eigene Ordner hat, auf sie gesetzt. Ihr Programmordner
     * kommt an den Anfang des Suchpfads; die Ordner der anderen Installationen
     * fallen heraus, damit keine fremden Bibliotheken geladen werden.
     *
     * @param env    die Umgebung des Prozesses; wird geändert
     * @param others Programmordner der anderen bekannten Installationen
     */
    public void applyEnvironment(Map<String, String> env, Collection<File> others) {
        for (String name : BOUND) {
            removeKey(env, name);
        }
        if (pluginDir != null) {
            env.put("GDAL_DRIVER_PATH", pluginDir.getPath());
        }
        if (dataDir != null) {
            env.put("GDAL_DATA", dataDir.getPath());
        }
        if (projDir != null) {
            env.put("PROJ_LIB", projDir.getPath());
            env.put("PROJ_DATA", projDir.getPath());
        }
        env.put("NLS_LANG", nlsLang(env));
        String key = findKey(env, "PATH");
        String old = key == null ? "" : env.get(key);
        StringBuilder path = new StringBuilder(binDir.getPath());
        for (String part : old.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            String p = part.trim();
            if (p.isEmpty() || same(new File(p), binDir)) {
                continue;
            }
            boolean foreign = false;
            if (others != null) {
                for (File o : others) {
                    if (same(new File(p), o)) {
                        foreign = true;
                        break;
                    }
                }
            }
            if (!foreign) {
                path.append(File.pathSeparator).append(p);
            }
        }
        env.put(key == null ? "PATH" : key, path.toString());
    }

    /**
     * Die Spracheinstellung für den Oracle-Client, den die Oracle-Treiber von
     * GDAL benutzen: die Sprache bleibt, Zahlen bekommen den Punkt als
     * Dezimalzeichen, Text geht als UTF-8.
     *
     * <p>Der GeoRaster-Treiber übergibt manche Zahlen als Text mit Punkt
     * (den NODATA-Wert). Mit deutschem Gebiet erwartet die Datenbank ein
     * Komma und meldet ORA-06502; der Wert fehlt dann am Raster. GDAL selbst
     * arbeitet in UTF-8, deshalb auch der Zeichensatz.</p>
     */
    static String nlsLang(Map<String, String> env) {
        String key = findKey(env, "NLS_LANG");
        String old = key == null ? "" : env.get(key).trim();
        int cut = old.indexOf('_');
        String language = cut > 0 ? old.substring(0, cut)
                : "de".equals(Locale.getDefault().getLanguage()) ? "GERMAN" : "AMERICAN";
        if (key != null && !"NLS_LANG".equals(key)) {
            env.remove(key);
        }
        return language + "_AMERICA.AL32UTF8";
    }

    /**
     * Systemweite Variablen, die auf eine andere Installation zeigen als auf
     * diese: der Grund, warum das Programm die Umgebung je Lauf selbst setzt.
     * Leer, wenn nichts im Weg steht.
     */
    public List<String> foreignSettings(Map<String, String> env) {
        List<String> out = new ArrayList<String>();
        for (String name : BOUND) {
            String key = findKey(env, name);
            String value = key == null ? null : env.get(key);
            if (value == null || value.trim().isEmpty()) {
                continue;
            }
            File own = "GDAL_DRIVER_PATH".equals(name) ? pluginDir : "GDAL_DATA".equals(name) ? dataDir : projDir;
            if (own == null || !same(new File(value.trim()), own)) {
                out.add(name + "=" + value.trim());
            }
        }
        return out;
    }

    static String findKey(Map<String, String> env, String name) {
        if (env.containsKey(name)) {
            return name;
        }
        for (String k : env.keySet()) {
            if (k.equalsIgnoreCase(name)) {
                return k;
            }
        }
        return null;
    }

    private static void removeKey(Map<String, String> env, String name) {
        String k;
        while ((k = findKey(env, name)) != null) {
            env.remove(k);
        }
    }

    /** Zwei Pfade meinen denselben Ordner; unter Windows ohne Rücksicht auf die Schreibweise. */
    static boolean same(File a, File b) {
        String x = strip(a.getAbsolutePath());
        String y = strip(b.getAbsolutePath());
        return windows() ? x.equalsIgnoreCase(y) : x.equals(y);
    }

    private static String strip(String path) {
        String p = path;
        while (p.length() > 1 && (p.endsWith("/") || p.endsWith("\\"))) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
    }

    // ------------------------------------------------------------------ Befund

    public boolean isProbed() { return probed; }
    /** Warum die Installation nicht benutzbar ist, oder {@code null}. */
    public String getProblem() { return problem; }
    public boolean isUsable() { return probed && problem == null; }
    /** Etwa {@code 3.4.1}; leer, solange nicht geprüft. */
    public String getVersion() { return version; }
    public String getVersionLine() { return versionLine; }
    public Map<String, Driver> getRasterDrivers() { return Collections.unmodifiableMap(rasterDrivers); }
    public Map<String, Driver> getVectorDrivers() { return Collections.unmodifiableMap(vectorDrivers); }
    /** Meldungen der Installation beim Auflisten ihrer Treiber, etwa Plugins, die sich nicht laden ließen. */
    public List<String> getWarnings() { return Collections.unmodifiableList(warnings); }

    void setVersionLine(String line) {
        versionLine = line == null ? "" : line.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("GDAL\\s+(\\d+(?:\\.\\d+)*)").matcher(versionLine);
        version = m.find() ? m.group(1) : "";
    }

    void setProblem(String text) { problem = text; }
    void setProbed() { probed = true; }
    void addWarning(String text) { warnings.add(text); }

    void addDriver(Driver d) {
        // gdalinfo nennt nur Raster, ogrinfo nur Vektor; ein Treiber für beides steht in beiden Listen
        if (d.getKind().contains("raster") || d.getKind().contains("unknown")) {
            rasterDrivers.put(key(d.getName()), d);
        }
        if (d.getKind().contains("vector")) {
            vectorDrivers.put(key(d.getName()), d);
        }
    }

    private static String key(String name) {
        return name.toUpperCase(Locale.ROOT);
    }

    /** Der Rastertreiber dieses Namens, wenn er benutzbar ist; sonst {@code null}. */
    public Driver raster(String name) {
        Driver d = rasterDrivers.get(key(name));
        return d != null && d.isUsable() ? d : null;
    }

    public Driver vector(String name) {
        Driver d = vectorDrivers.get(key(name));
        return d != null && d.isUsable() ? d : null;
    }

    /** Kann diese Installation in Oracle GeoRaster schreiben? */
    public boolean hasGeoRaster() {
        Driver d = raster("GeoRaster");
        return d != null && d.canWrite();
    }

    /** Der Vektortreiber für Oracle Spatial. */
    public boolean hasOci() {
        return vector("OCI") != null;
    }

    /** Die Zahlen der Version, etwa {3, 4, 1}. */
    public int[] versionNumbers() {
        String[] parts = version.isEmpty() ? new String[0] : version.split("\\.");
        int[] out = new int[3];
        for (int i = 0; i < out.length && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ex) {
                out[i] = 0;
            }
        }
        return out;
    }

    public boolean atLeast(int major, int minor) {
        int[] v = versionNumbers();
        return v[0] > major || (v[0] == major && v[1] >= minor);
    }

    /** Vergleicht nach Version; die neuere ist größer. */
    public int compareVersion(GdalInstall o) {
        int[] a = versionNumbers();
        int[] b = o.versionNumbers();
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return a[i] < b[i] ? -1 : 1;
            }
        }
        return 0;
    }

    /** Kurzname für Listen und Meldungen, etwa „GDAL 3.4.1 (C:\Program Files\GDAL)". */
    public String label() {
        return "GDAL " + (version.isEmpty() ? "?" : version) + " (" + binDir.getPath() + ")";
    }

    @Override
    public String toString() {
        return label();
    }
}
