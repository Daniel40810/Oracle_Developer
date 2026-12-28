package com.dan.oradev.user;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.sql.Sql;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Was der Wizard von der Datenbank wissen muss, bevor er einen Benutzer anlegt: Container, vergebene Namen,
 * Tablespaces, Oracle-Profile mit ihrer Passwort-Laufzeit, die Rollen und ihre Inhalte. Gelesen als DBA, geschrieben
 * wird hier nichts.
 */
public final class UserCatalog {

    /** Die Rollen zur Wahl: die drei aus {@code db/rollen}, danach die eigene DB_CONNECT. */
    public static final List<String> ROLES = Collections.unmodifiableList(
            Arrays.asList("DB_MDSYS", "DB_ORDSYS", "DB_CTXSYS", "DB_CONNECT"));

    /** Öffentliche Pakete von ORDX, dazu {@link #ORDX_CLASS} und die Ansicht ORDX_FORMATE. */
    static final List<String> ORDX_PACKAGES = Arrays.asList("ORDX_INFO", "ORDX_FEHLER", "ORDX_SOURCE", "ORDX_FORMAT",
            "ORDX_IMAGE", "ORDX_AUDIO", "ORDX_VIDEO", "ORDX_DOC", "ORDX_SI", "ORDX_MODERN");
    static final String ORDX_CLASS = "com/dan/ordx/db/OrdxDb";
    static final List<String> CTX_PACKAGES = Arrays.asList("CTX_DDL", "CTX_DOC", "CTX_QUERY", "CTX_REPORT", "CTX_THES",
            "CTX_OUTPUT", "CTX_CLS", "CTX_ENTITY");

    /** Name des Oracle-Profils ohne Passwortablauf, das der Wizard bei Bedarf anlegt. */
    public static final String APP_PROFILE = "ORADEV_APP";

    private String container = "";
    private String dba = "";
    private String defaultTablespace = "USERS";
    private String tempTablespace = "TEMP";
    private String omf;
    private String dataDir;
    private final List<String> tablespaces = new ArrayList<String>();
    private final List<String> temporary = new ArrayList<String>();
    private final Set<String> allTablespaces = new HashSet<String>();
    private final Set<String> names = new HashSet<String>();
    private final Set<String> reserved = new HashSet<String>();
    private final List<String> users = new ArrayList<String>();
    private final Map<String, List<String>> roles = new LinkedHashMap<String, List<String>>();
    private final Map<String, String> profiles = new LinkedHashMap<String, String>();
    private final Set<String> directories = new HashSet<String>();
    private final List<String> ordx = new ArrayList<String>();
    private final List<String> ctx = new ArrayList<String>();

    private UserCatalog() { }

    // ------------------------------------------------------------------ Lesen

    public static UserCatalog read(Connection con) throws SQLException {
        UserCatalog c = new UserCatalog();
        String[] me = rows(con, "SELECT SYS_CONTEXT('USERENV', 'CON_NAME'), SYS_CONTEXT('USERENV', 'SESSION_USER') FROM dual", 2).get(0);
        c.container = me[0] == null ? "" : me[0];
        c.dba = me[1] == null ? "" : me[1];
        for (String[] r : rows(con, "SELECT property_name, property_value FROM database_properties WHERE property_name IN"
                + " ('DEFAULT_PERMANENT_TABLESPACE', 'DEFAULT_TEMP_TABLESPACE')", 2)) {
            if (r[1] != null && r[0].startsWith("DEFAULT_PERM")) {
                c.defaultTablespace = r[1];
            } else if (r[1] != null) {
                c.tempTablespace = r[1];
            }
        }
        for (String[] r : rows(con, "SELECT tablespace_name, contents, status FROM dba_tablespaces ORDER BY tablespace_name", 3)) {
            c.allTablespaces.add(r[0]);
            if ("TEMPORARY".equals(r[1])) {
                c.temporary.add(r[0]);
            } else if ("PERMANENT".equals(r[1]) && "ONLINE".equals(r[2]) && !InfoComposer.SYSTEM_TABLESPACES.contains(r[0])) {
                c.tablespaces.add(r[0]);
            }
        }
        for (String[] r : rows(con, "SELECT username, oracle_maintained FROM dba_users ORDER BY username", 2)) {
            c.names.add(r[0]);
            if ("N".equals(r[1])) {
                c.users.add(r[0]);
            }
        }
        for (String[] r : rows(con, "SELECT role FROM dba_roles", 1)) {
            c.names.add(r[0]);
            if (ROLES.contains(r[0])) {
                c.roles.put(r[0], new ArrayList<String>());
            }
        }
        for (String[] r : rows(con, "SELECT grantee, privilege FROM dba_sys_privs WHERE grantee IN " + in(ROLES)
                + " ORDER BY grantee, privilege", 2)) {
            if (c.roles.containsKey(r[0])) {
                c.roles.get(r[0]).add(r[1]);
            }
        }
        for (String[] r : rows(con, "SELECT keyword FROM v$reserved_words WHERE reserved = 'Y'", 1)) {
            c.reserved.add(r[0]);
        }
        Map<String, String> life = new LinkedHashMap<String, String>();
        for (String[] r : rows(con, "SELECT profile, limit FROM dba_profiles WHERE resource_name = 'PASSWORD_LIFE_TIME'"
                + " AND profile <> 'ORA_STIG_PROFILE' AND profile <> 'ORA_CIS_PROFILE' ORDER BY CASE profile WHEN 'DEFAULT' THEN 0 ELSE 1 END, profile", 2)) {
            life.put(r[0], r[1]);
        }
        for (Map.Entry<String, String> e : life.entrySet()) {
            c.profiles.put(e.getKey(), "DEFAULT".equals(e.getValue()) ? life.get("DEFAULT") : e.getValue());
        }
        for (String[] r : rows(con, "SELECT value FROM v$parameter WHERE name = 'db_create_file_dest'", 1)) {
            c.omf = r[0] == null || r[0].trim().isEmpty() ? null : r[0].trim();
        }
        for (String[] r : rows(con, "SELECT file_name FROM dba_data_files WHERE tablespace_name IN ("
                + Sql.lit(c.defaultTablespace) + ", 'SYSTEM') ORDER BY CASE tablespace_name WHEN 'SYSTEM' THEN 1 ELSE 0 END, file_id", 1)) {
            if (c.dataDir == null && r[0] != null) {
                int p = Math.max(r[0].lastIndexOf('\\'), r[0].lastIndexOf('/'));
                c.dataDir = p < 0 ? "" : r[0].substring(0, p + 1);
            }
        }
        for (String[] r : rows(con, "SELECT directory_name FROM dba_directories", 1)) {
            c.directories.add(r[0]);
        }
        for (String[] r : rows(con, "SELECT owner, object_name FROM dba_objects WHERE (owner = 'CTXSYS' AND object_type = 'PACKAGE'"
                + " AND object_name IN " + in(CTX_PACKAGES) + ") OR (owner = 'ORDX' AND ((object_type = 'PACKAGE' AND object_name IN "
                + in(ORDX_PACKAGES) + ") OR (object_type = 'JAVA CLASS' AND object_name = " + Sql.lit(ORDX_CLASS)
                + ") OR (object_type = 'VIEW' AND object_name = 'ORDX_FORMATE'))) ORDER BY owner, object_name", 2)) {
            ("ORDX".equals(r[0]) ? c.ordx : c.ctx).add(r[1]);
        }
        return c;
    }

    static String in(List<String> values) {
        StringBuilder sb = new StringBuilder("(");
        for (String v : values) {
            sb.append(sb.length() > 1 ? ", " : "").append(Sql.lit(v));
        }
        return sb.append(')').toString();
    }

    /** Liest eine Abfrage ganz, alle Spalten als Text. */
    public static List<String[]> rows(Connection con, String sql, int columns) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String[] r = new String[columns];
                for (int i = 0; i < columns; i++) {
                    r[i] = rs.getString(i + 1);
                }
                out.add(r);
            }
        }
        return out;
    }

    /**
     * Wie viele Objekte in einem Tablespace liegen. Zählt auch leere Tabellen: Oracle gibt ihnen erst mit der ersten Zeile
     * ein Segment, {@code DROP TABLESPACE … INCLUDING CONTENTS} nimmt sie trotzdem mit.
     */
    public static long contents(Connection con, String tablespace) throws SQLException {
        String where = " WHERE tablespace_name = " + Sql.lit(tablespace);
        StringBuilder sb = new StringBuilder("SELECT (SELECT COUNT(*) FROM dba_segments").append(where).append(')');
        for (String view : new String[] {"dba_tables", "dba_indexes", "dba_lobs", "dba_tab_partitions", "dba_tab_subpartitions", "dba_ind_partitions"}) {
            sb.append(" + (SELECT COUNT(*) FROM ").append(view).append(where).append(" AND segment_created = 'NO')");
        }
        return Long.parseLong(rows(con, sb.append(" FROM dual").toString(), 1).get(0)[0]);
    }

    // ------------------------------------------------------------------ Rechte eines vorhandenen Benutzers

    /** Rechte eines Benutzers, bereinigt zum Übernehmen für einen neuen. */
    public static final class Copy {
        private final String from;
        private final Set<String> system = new TreeSet<String>();
        private final Set<String> roles = new TreeSet<String>();
        private final List<String> objects = new ArrayList<String>();
        private final Set<String> skipped = new TreeSet<String>();

        Copy(String from) {
            this.from = from;
        }

        public String getFrom() { return from; }
        /** Systemrechte, die übernommen werden (direkt oder aus einer weggelassenen Rolle). */
        public Set<String> getSystem() { return system; }
        public Set<String> getRoles() { return roles; }
        /** Objektrechte als Text hinter GRANT, z. B. {@code READ ON "X"."T"}. */
        public List<String> getObjects() { return objects; }
        /** Was wegbleibt: ANY-Rechte, weitreichende Rechte und Rollen, die solche enthalten. */
        public Set<String> getSkipped() { return skipped; }
    }

    static boolean powerful(String privilege) {
        return privilege.contains(" ANY ") || InfoComposer.POWERFUL.contains(privilege) || "UNLIMITED TABLESPACE".equals(privilege);
    }

    /** Liest die Rechte von {@code user}; weitreichende bleiben weg, mit Vermerk. */
    public static Copy copy(Connection con, String user) throws SQLException {
        Copy c = new Copy(user);
        String who = Sql.lit(user);
        for (String[] r : rows(con, "SELECT privilege FROM dba_sys_privs WHERE grantee = " + who + " ORDER BY privilege", 1)) {
            (powerful(r[0]) ? c.skipped : c.system).add(r[0]);
        }
        Set<String> project = new HashSet<String>();
        for (String[] p : GrantScript.PROJECT) {
            project.add(p[0]);
        }
        for (String[] r : rows(con, "SELECT granted_role FROM dba_role_privs WHERE grantee = " + who + " ORDER BY granted_role", 1)) {
            List<String> inside = new ArrayList<String>();
            boolean far = "DBA".equals(r[0]);
            for (String[] p : rows(con, "SELECT privilege FROM dba_sys_privs WHERE grantee IN (SELECT " + Sql.lit(r[0]) + " FROM dual"
                    + " UNION SELECT granted_role FROM dba_role_privs START WITH grantee = " + Sql.lit(r[0])
                    + " CONNECT BY NOCYCLE PRIOR granted_role = grantee) ORDER BY privilege", 1)) {
                inside.add(p[0]);
                far |= powerful(p[0]);
            }
            if (!far) {
                c.roles.add(r[0]);
                continue;
            }
            c.skipped.add("Rolle " + r[0]);
            for (String p : inside) {
                // was der Benutzer an Projektrechten über die Rolle hatte, bekommt der neue direkt
                if (project.contains(p) && !"DBA".equals(r[0])) {
                    c.system.add(p);
                }
            }
        }
        for (String[] r : rows(con, "SELECT privilege, owner, table_name, type FROM dba_tab_privs WHERE grantee = " + who
                + " AND type <> 'USER' ORDER BY owner, table_name, privilege", 4)) {
            c.objects.add(r[0] + " ON " + ("DIRECTORY".equals(r[3]) ? "DIRECTORY " + Sql.name(r[2]) : Sql.ident(r[1], r[2])));
        }
        return c;
    }

    // ------------------------------------------------------------------ Auskunft

    /** Was am Namen nicht geht; {@code null}, wenn er frei und gültig ist. */
    public String nameProblem(String name) {
        String n = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
        String form = nameForm(n);
        if (form != null) {
            return form;
        }
        if (reserved.contains(n)) {
            return n + " ist ein reserviertes Wort von Oracle.";
        }
        if (names.contains(n)) {
            return "Es gibt schon einen Benutzer oder eine Rolle " + n + ".";
        }
        return null;
    }

    /** Die Form des Namens, ohne Datenbank prüfbar. */
    public static String nameForm(String name) {
        String n = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
        if (n.isEmpty()) {
            return "Der Benutzer braucht einen Namen.";
        }
        if (n.startsWith("C##")) {
            return "C##-Namen sind für gemeinsame Benutzer im CDB-Root; hier entsteht ein Benutzer der PDB.";
        }
        if (!n.matches("[A-Z][A-Z0-9_$#]*")) {
            return "Der Name darf nur A–Z, 0–9, _, $ und # enthalten und beginnt mit einem Buchstaben.";
        }
        if (n.length() > 30) {
            return "Bitte höchstens 30 Zeichen: Ältere Werkzeuge kürzen längere Namen.";
        }
        return null;
    }

    public boolean isRoot() { return "CDB$ROOT".equals(container); }
    public String getContainer() { return container; }
    public String getDba() { return dba; }
    /** Vorbelegung: der Standard-Tablespace der Datenbank, wenn er zur Wahl steht, sonst USERS oder der erste. */
    public String getDefaultTablespace() {
        return tablespaces.contains(defaultTablespace) || tablespaces.isEmpty() ? defaultTablespace
                : tablespaces.contains("USERS") ? "USERS" : tablespaces.get(0);
    }
    public String getTempTablespace() { return tempTablespace; }
    /** Dauerhafte Tablespaces, die online sind, ohne SYSTEM und SYSAUX. */
    public List<String> getTablespaces() { return Collections.unmodifiableList(tablespaces); }
    public List<String> getTemporary() { return Collections.unmodifiableList(temporary); }
    public boolean hasTablespace(String name) { return allTablespaces.contains(name); }
    public boolean hasDirectory(String name) { return directories.contains(name); }
    /** Eigene Benutzer (nicht von Oracle mitgeliefert). */
    public List<String> getUsers() { return Collections.unmodifiableList(users); }
    public boolean hasRole(String role) { return roles.containsKey(role); }
    /** Systemrechte einer der Rollen zur Wahl. */
    public List<String> getRolePrivileges(String role) {
        return roles.containsKey(role) ? Collections.unmodifiableList(roles.get(role)) : Collections.<String>emptyList();
    }
    /** Oracle-Profile mit ihrer Passwort-Laufzeit in Tagen oder {@code UNLIMITED}; DEFAULT zuerst. */
    public Map<String, String> getProfiles() { return Collections.unmodifiableMap(profiles); }
    public List<String> getOrdx() { return Collections.unmodifiableList(ordx); }
    public List<String> getCtx() { return Collections.unmodifiableList(ctx); }

    /** DATAFILE-Klausel eines neuen Tablespace: bei Oracle Managed Files ohne Namen, sonst neben den vorhandenen. */
    public String dataFile(String tablespace) {
        return omf != null ? "" : (dataDir == null ? "" : dataDir) + tablespace + "01.DBF";
    }

    /** Wo die Datei eines neuen Tablespace liegen wird, zum Lesen. */
    public String dataFileText(String tablespace) {
        return omf != null ? omf + " (Oracle vergibt den Dateinamen)" : dataFile(tablespace);
    }
}
