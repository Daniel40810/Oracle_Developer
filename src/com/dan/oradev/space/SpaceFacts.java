package com.dan.oradev.space;

import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.UserCatalog;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Ein vorhandener Tablespace mit seinen Dateien, einmal gelesen. */
public final class SpaceFacts {

    /** Eine seiner Dateien. */
    static final class TsFile {
        final int id;
        final String path;
        final double mb;
        final boolean grows;
        final double maxMb;
        final double nextMb;

        TsFile(int id, String path, double mb, boolean grows, double maxMb, double nextMb) {
            this.id = id;
            this.path = path;
            this.mb = mb;
            this.grows = grows;
            this.maxMb = grows ? Math.max(mb, maxMb) : mb;
            this.nextMb = nextMb;
        }

        String leaf() {
            return SpaceFacts.leaf(path);
        }
    }

    final String name;
    final List<TsFile> files = new ArrayList<TsFile>();
    private String contents = "";
    private boolean big;
    private int blockSize = 8192;
    private String status = "";
    private double freeMb;

    private SpaceFacts(String name) {
        this.name = name;
    }

    static SpaceFacts read(Connection con, String name) throws SQLException {
        SpaceFacts f = new SpaceFacts(name);
        String where = " WHERE tablespace_name = " + Sql.lit(name);
        List<String[]> t = UserCatalog.rows(con, "SELECT contents, bigfile, block_size, status FROM dba_tablespaces" + where, 4);
        if (t.isEmpty()) {
            throw new SQLException("Einen Tablespace " + name + " gibt es in dieser Datenbank nicht.");
        }
        f.contents = t.get(0)[0];
        f.big = "YES".equals(t.get(0)[1]);
        f.blockSize = Integer.parseInt(t.get(0)[2].trim());
        f.status = t.get(0)[3];
        for (String[] r : UserCatalog.rows(con, "SELECT file_id, file_name, ROUND(bytes / 1048576, 1), autoextensible, ROUND(maxbytes / 1048576, 1), ROUND(increment_by * "
                + f.blockSize + " / 1048576, 1) FROM " + (f.isTemporary() ? "dba_temp_files" : "dba_data_files") + where + " ORDER BY file_id", 6)) {
            f.files.add(new TsFile(Integer.parseInt(r[0].trim()), r[1] == null ? "" : r[1], number(r[2]), "YES".equals(r[3]), number(r[4]), number(r[5])));
        }
        f.freeMb = number(UserCatalog.rows(con, "SELECT ROUND(NVL(SUM(" + (f.isTemporary() ? "free_space" : "bytes") + "), 0) / 1048576, 1) FROM "
                + (f.isTemporary() ? "dba_temp_free_space" : "dba_free_space") + where, 1).get(0)[0]);
        return f;
    }

    static double number(String s) {
        return s == null || s.trim().isEmpty() ? 0 : Double.parseDouble(s.trim());
    }

    static String leaf(String path) {
        return path.substring(Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/')) + 1);
    }

    public String getName() { return name; }
    public boolean isTemporary() { return "TEMPORARY".equals(contents); }
    public boolean isUndo() { return "UNDO".equals(contents); }
    public boolean isBig() { return big; }
    public int getBlockSize() { return blockSize; }

    /** Größe aller Dateien auf der Platte in MB. */
    public double sizeMb() {
        double mb = 0;
        for (TsFile f : files) {
            mb += f.mb;
        }
        return mb;
    }

    /** Bis hierhin darf er im Ganzen wachsen, in MB. */
    public double topMb() {
        double mb = 0;
        for (TsFile f : files) {
            mb += f.maxMb;
        }
        return mb;
    }

    /** Belegt in MB; was im Papierkorb liegt, zählt Oracle als frei. */
    public double usedMb() {
        return Math.max(0, sizeMb() - freeMb);
    }

    /** Größte Datei, die er haben kann, in MB. */
    long fileLimitMb() {
        long small = SpacePlan.fileLimitMb(blockSize);
        return big ? small * 1024 : small;
    }

    /** Warum sich an seinen Dateien gerade nichts ändern lässt; {@code null}: geht. */
    String closed() {
        return "ONLINE".equals(status) ? null : name + " ist " + ("READ ONLY".equals(status) ? "nur zum Lesen geöffnet" : "nicht online (" + status + ")") + ". So lässt sich nichts ändern.";
    }

    /** Eine Zeile zum Stand. */
    String describe() {
        return Drive.size(sizeMb()) + " auf der Platte, davon belegt " + Drive.size(usedMb()) + ". Darf bis " + Drive.size(topMb()) + " wachsen, in "
                + (files.size() == 1 ? "einer Datei" : files.size() + " Dateien") + (big ? " (Bigfile)" : "") + ".";
    }
}
