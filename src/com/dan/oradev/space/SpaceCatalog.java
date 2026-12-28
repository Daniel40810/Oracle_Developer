package com.dan.oradev.space;

import com.dan.oradev.user.UserCatalog;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Was der Wizard „Neuer Tablespace“ von der Datenbank wissen muss, einmal gelesen. */
public final class SpaceCatalog {

    /** Eine Datei eines Tablespace. */
    public static final class DataFile {
        final String tablespace;
        final String path;
        final double mb;
        /** Bis hierhin darf sie von selbst wachsen; ohne Wachstum ihre Größe. */
        final double maxMb;

        DataFile(String tablespace, String path, double mb, double maxMb) {
            this.tablespace = tablespace;
            this.path = path;
            this.mb = mb;
            this.maxMb = Math.max(mb, maxMb);
        }

        double growth() { return maxMb - mb; }
    }

    /** Ein eigener Benutzer und wo seine Tabellen heute landen. */
    public static final class User {
        final String name;
        final String tablespace;
        final String temporary;
        final boolean unlimited;
        final double mb;

        User(String name, String tablespace, String temporary, boolean unlimited, double mb) {
            this.name = name;
            this.tablespace = tablespace;
            this.temporary = temporary;
            this.unlimited = unlimited;
            this.mb = mb;
        }

        public String getName() { return name; }
        public String getTablespace() { return tablespace; }
    }

    private String container = "";
    private String dba = "";
    private String defaultTablespace = "USERS";
    private boolean bigByDefault;
    private int blockSize = 8192;
    private String omf;
    private String folder = "";
    private final Set<String> names = new HashSet<String>();
    private final Set<String> reserved = new HashSet<String>();
    private final List<DataFile> files = new ArrayList<DataFile>();
    private final List<User> users = new ArrayList<User>();

    private SpaceCatalog() { }

    public static SpaceCatalog read(Connection con) throws SQLException {
        SpaceCatalog c = new SpaceCatalog();
        String[] me = UserCatalog.rows(con, "SELECT SYS_CONTEXT('USERENV', 'CON_NAME'), SYS_CONTEXT('USERENV', 'SESSION_USER') FROM dual", 2).get(0);
        c.container = me[0] == null ? "" : me[0];
        c.dba = me[1] == null ? "" : me[1];
        for (String[] r : UserCatalog.rows(con, "SELECT property_name, property_value FROM database_properties WHERE property_name IN"
                + " ('DEFAULT_PERMANENT_TABLESPACE', 'DEFAULT_TBS_TYPE')", 2)) {
            if (r[1] != null && r[0].startsWith("DEFAULT_PERM")) {
                c.defaultTablespace = r[1];
            } else {
                c.bigByDefault |= "BIGFILE".equals(r[1]);
            }
        }
        for (String[] r : UserCatalog.rows(con, "SELECT name, value FROM v$parameter WHERE name IN ('db_block_size', 'db_create_file_dest')", 2)) {
            if (r[1] == null || r[1].trim().isEmpty()) {
                continue;
            }
            if ("db_block_size".equals(r[0])) {
                c.blockSize = Integer.parseInt(r[1].trim());
            } else {
                c.omf = r[1].trim();
            }
        }
        for (String[] r : UserCatalog.rows(con, "SELECT tablespace_name FROM dba_tablespaces", 1)) {
            c.names.add(r[0]);
        }
        for (String[] r : UserCatalog.rows(con, "SELECT keyword FROM v$reserved_words WHERE reserved = 'Y'", 1)) {
            c.reserved.add(r[0]);
        }
        for (String[] r : UserCatalog.rows(con, "SELECT tablespace_name, file_name, ROUND(bytes / 1048576, 1), ROUND(DECODE(autoextensible, 'YES', maxbytes, bytes) / 1048576, 1)"
                + " FROM (SELECT tablespace_name, file_name, bytes, maxbytes, autoextensible FROM dba_data_files"
                + " UNION ALL SELECT tablespace_name, file_name, bytes, maxbytes, autoextensible FROM dba_temp_files) ORDER BY tablespace_name, file_name", 4)) {
            c.files.add(new DataFile(r[0], r[1] == null ? "" : r[1], number(r[2]), number(r[3])));
        }
        c.folder = c.omf != null ? c.omf : c.usualFolder();
        for (String[] r : UserCatalog.rows(con, "SELECT u.username, u.default_tablespace, u.temporary_tablespace, NVL2(p.grantee, 'J', 'N'), NVL(s.mb, 0) FROM dba_users u"
                + " LEFT JOIN dba_sys_privs p ON p.grantee = u.username AND p.privilege = 'UNLIMITED TABLESPACE'"
                + " LEFT JOIN (SELECT owner, ROUND(SUM(bytes) / 1048576, 1) mb FROM dba_segments GROUP BY owner) s ON s.owner = u.username"
                + " WHERE u.oracle_maintained = 'N' AND u.common = 'NO' ORDER BY u.username", 5)) {
            c.users.add(new User(r[0], r[1], r[2], "J".equals(r[3]), number(r[4])));
        }
        return c;
    }

    private static double number(String s) {
        return s == null || s.trim().isEmpty() ? 0 : Double.parseDouble(s.trim());
    }

    /** Der Ordner des Standard-Tablespace, sonst der von SYSTEM, sonst der erste. */
    private String usualFolder() {
        String system = null;
        String first = null;
        for (DataFile f : files) {
            int p = Math.max(f.path.lastIndexOf('\\'), f.path.lastIndexOf('/'));
            if (p < 0) {
                continue;
            }
            String dir = f.path.substring(0, p);
            if (f.tablespace.equals(defaultTablespace)) {
                return dir;
            }
            system = "SYSTEM".equals(f.tablespace) ? dir : system;
            first = first == null ? dir : first;
        }
        return system != null ? system : first == null ? "" : first;
    }

    // ------------------------------------------------------------------ Auskunft

    /** Was am Namen nicht geht; {@code null}, wenn er frei und gültig ist. */
    public String nameProblem(String name) {
        String n = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
        String form = nameForm(n);
        return form != null ? form : reserved.contains(n) ? n + " ist ein reserviertes Wort von Oracle."
                : names.contains(n) ? "Einen Tablespace " + n + " gibt es schon." : null;
    }

    /** Die Form des Namens, ohne Datenbank prüfbar. */
    static String nameForm(String n) {
        return n.isEmpty() ? "Der Tablespace braucht einen Namen."
                : !n.matches("[A-Z][A-Z0-9_$#]*") ? "Der Name darf nur A–Z, 0–9, _, $ und # enthalten und beginnt mit einem Buchstaben."
                : n.length() > 30 ? "Bitte höchstens 30 Zeichen." : null;
    }

    public boolean isRoot() { return "CDB$ROOT".equals(container); }
    public String getContainer() { return container; }
    public String getDba() { return dba; }
    /** Legt diese Datenbank ohne Angabe Bigfile-Tablespaces an? */
    public boolean isBigByDefault() { return bigByDefault; }
    public int getBlockSize() { return blockSize; }
    /** Ordner, in dem Oracle die Dateien selbst benennt (Oracle Managed Files); {@code null}: abgeschaltet. */
    public String getOmf() { return omf; }
    /** Vorbelegung: der Ordner der vorhandenen Dateien, ohne Schrägstrich am Ende. */
    public String getFolder() { return folder; }
    public List<User> getUsers() { return Collections.unmodifiableList(users); }
    public int count() { return names.size(); }

    /** Gehört eine Datei mit diesem Pfad schon zur Datenbank? */
    public boolean hasFile(String path) {
        for (DataFile f : files) {
            if (f.path.equalsIgnoreCase(path)) {
                return true;
            }
        }
        return false;
    }

    /** Liegt schon eine Datei der Datenbank in diesem Ordner? */
    boolean knowsFolder(String dir) {
        for (DataFile f : files) {
            int p = Math.max(f.path.lastIndexOf('\\'), f.path.lastIndexOf('/'));
            if (p >= 0 && f.path.substring(0, p).equalsIgnoreCase(dir)) {
                return true;
            }
        }
        return false;
    }

    /** Um so viele MB dürfen die vorhandenen Dateien auf dem Laufwerk dieses Pfads noch von selbst wachsen. */
    public double growth(String path) {
        double mb = 0;
        for (DataFile f : files) {
            mb += Drive.same(f.path, path) ? f.growth() : 0;
        }
        return mb;
    }

    /** Größte Datei eines gewöhnlichen Tablespace in MB: 4 194 303 Blöcke. */
    public long fileLimitMb() {
        return SpacePlan.fileLimitMb(blockSize);
    }
}
