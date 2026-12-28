package com.dan.oradev.space;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;

/** Ein Laufwerk mit seiner Größe und dem freien Platz, gesehen von diesem Rechner. */
public final class Drive {

    private final String name;
    private final long total;
    private final long free;

    /**
     * @param name  z. B. {@code C:}
     * @param total Größe in Byte
     * @param free  freier Platz in Byte
     */
    public Drive(String name, long total, long free) {
        this.name = name;
        this.total = total;
        this.free = free;
    }

    public String getName() { return name; }
    public long getTotal() { return total; }
    public long getFree() { return free; }
    public long getUsed() { return Math.max(0, total - free); }
    public long getFreeMb() { return free / 1048576; }

    /**
     * Das Laufwerk, auf dem dieser Pfad liegt oder läge; {@code null}, wenn es von hier aus nicht zu sehen ist (auch bei
     * einer Netzfreigabe). Gefragt
     * wird die Wurzel: Die Ordner von Oracle darf ein gewöhnlicher Benutzer oft nicht lesen.
     */
    public static Drive of(String path) {
        String root = root(path);
        if (root.startsWith("\\\\")) {
            // eine Freigabe, die nicht antwortet, hielte die Oberfläche sekundenlang an
            return null;
        }
        File f = root.isEmpty() ? existing(new File(path)) : new File(root + (root.endsWith(":") ? File.separator : ""));
        long total = f == null ? 0 : f.getTotalSpace();
        return total <= 0 ? null : new Drive(root.isEmpty() ? f.getPath() : root, total, f.getUsableSpace());
    }

    /** {@code C:} oder {@code \\rechner\freigabe}; leer für einen Pfad ohne Laufwerk. */
    public static String root(String path) {
        String p = path == null ? "" : path.trim();
        if (p.matches("[A-Za-z]:.*")) {
            return p.substring(0, 2).toUpperCase(Locale.ROOT);
        }
        if (p.startsWith("\\\\")) {
            String[] part = p.substring(2).split("[\\\\/]+");
            return part.length < 2 ? "" : "\\\\" + part[0] + "\\" + part[1];
        }
        return "";
    }

    /** Ist das dieser Rechner? Nur dann sind die Laufwerke der Datenbank von hier aus zu sehen. */
    public static boolean isLocal(String host) {
        String h = host == null ? "" : host.trim();
        if (h.isEmpty() || h.equalsIgnoreCase("localhost") || h.equals("127.0.0.1") || h.equals("::1") || h.equals("[::1]")) {
            return true;
        }
        String own = System.getenv("COMPUTERNAME");
        return own != null && h.equalsIgnoreCase(own);
    }

    private static File existing(File f) {
        File x = f.getAbsoluteFile();
        while (x != null && !x.exists()) {
            x = x.getParentFile();
        }
        return x;
    }

    /** Liegen beide Pfade auf demselben Laufwerk? */
    public static boolean same(String a, String b) {
        String ra = root(a);
        String rb = root(b);
        if (!ra.isEmpty() || !rb.isEmpty()) {
            return ra.equalsIgnoreCase(rb);
        }
        try {
            return Files.getFileStore(existing(new File(a)).toPath()).equals(Files.getFileStore(existing(new File(b)).toPath()));
        } catch (IOException | RuntimeException ex) {
            return true;
        }
    }

    /** Eine Größe zum Lesen: {@code 500 MB}, {@code 4 GB}, {@code 35,2 GB}. */
    public static String size(double mb) {
        if (mb < 1000) {
            return String.format(Locale.GERMANY, "%.0f MB", mb);
        }
        double gb = mb / 1024;
        if (gb >= 1000) {
            return String.format(Locale.GERMANY, "%.1f TB", gb / 1024);
        }
        return Math.abs(gb - Math.rint(gb)) < 0.05 ? String.format(Locale.GERMANY, "%.0f GB", gb) : String.format(Locale.GERMANY, "%.1f GB", gb);
    }
}
