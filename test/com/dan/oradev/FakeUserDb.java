package com.dan.oradev;

import com.dan.oradev.conn.ConnectionFactory;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stellvertreter für die Datenbank hinter der Benutzerverwaltung: kennt Benutzer, Rollen, Tablespaces, Directories,
 * Sitzungen, Oracle-Profile und Datendateien, legt an, ändert und entfernt, meldet einen Benutzer mit seinem Passwort an. Er prüft
 * den Ablauf, nicht das Verhalten von Oracle.
 */
final class FakeUserDb implements ConnectionFactory {

    String container = "PDBORCL";
    boolean dbaViews = true;
    boolean rolesInstalled = true;
    boolean omf;
    /** Eine Anweisung, die damit beginnt, scheitert so oft wie in {@link #failTimes} (mit {@link #failText}). */
    String failAt;
    String failText = "ORA-01031: Nicht ausreichende Berechtigungen";
    int failTimes = 1;
    /** Millisekunden je Anweisung des Anlegens. */
    int slow;

    final List<String> executed = new ArrayList<String>();
    final Map<String, String> users = new TreeMap<String, String>();
    final List<String> tablespaces = new ArrayList<String>(Arrays.asList("ORD_DEMO_DATA", "SYSAUX", "SYSTEM", "TEMP", "UNDOTBS1", "USERS"));
    final List<String> profiles = new ArrayList<String>(Arrays.asList("DEFAULT"));
    final List<String> directories = new ArrayList<String>(Arrays.asList("CTX_DEMO_DATEIEN"));
    /** Gesperrte Konten: Anmelden scheitert mit ORA-28000. */
    final List<String> locked = new ArrayList<String>();
    /** Abgelaufene Passwörter: Anmelden scheitert mit ORA-28001. */
    final List<String> expired = new ArrayList<String>();
    /** Fremde Sitzungen als {SID,SERIAL#, Benutzer, Programm}. */
    final List<String[]> sessions = new ArrayList<String[]>();
    /** Wer die Objekte eines Benutzers benutzt, als {Benutzer, Abhängiger, Anzahl}. */
    final List<String[]> dependents = new ArrayList<String[]>();
    /** Datendateien als {Tablespace, Pfad, MB, höchstens MB}. */
    final List<String[]> files = new ArrayList<String[]>(Arrays.asList(new String[][] {
        {"ORD_DEMO_DATA", ORADATA + "ORD_DEMO_DATA01.DBF", "512", "4096"}, {"SYSAUX", ORADATA + "SYSAUX01.DBF", "2048", "32767"},
        {"SYSTEM", ORADATA + "SYSTEM01.DBF", "700", "32767"}, {"TEMP", ORADATA + "TEMP01.DBF", "128", "32767"},
        {"USERS", ORADATA + "USERS01.DBF", "8960", "32767"}}));
    static final String ORADATA = "C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\";
    /** Legt die Datenbank ohne Angabe Bigfile-Tablespaces an? */
    boolean bigByDefault;
    /** Standard-Tablespace und temporärer Tablespace, soweit abweichend von USERS und TEMP. */
    final Map<String, String> homes = new TreeMap<String, String>();
    final Map<String, String> sorts = new TreeMap<String, String>();
    /** So viele Segmente liegen in dem Tablespace, nach dem gefragt wird. */
    int segments;
    /** Sieht der Datenbank-Dienst die Dateien im Directory? */
    boolean readsFolder = true;
    int objects;
    int logins;
    int open;

    FakeUserDb() {
        for (String u : new String[] {"ALDI", "CTX_DEMO", "DB02", "ORDX", "ORD_DEMO", "SYS", "SYSTEM"}) {
            users.put(u, null);
        }
    }

    @Override
    public Connection open(String url, Properties props) throws SQLException {
        final String user = props.getProperty("user").toUpperCase();
        String pw = users.get(user);
        if (!users.containsKey(user) || pw != null && !pw.equals(props.getProperty("password"))) {
            throw new SQLException("ORA-01017: Benutzername/Kennwort ungültig; Anmeldung abgelehnt");
        }
        if (locked.contains(user)) {
            throw new SQLException("ORA-28000: Account ist gesperrt");
        }
        if (expired.contains(user)) {
            throw new SQLException("ORA-28001: Kennwort ist abgelaufen");
        }
        if (pw != null) {
            logins++;
        }
        open++;
        final boolean[] closed = new boolean[1];
        return proxy(Connection.class, (p, m, a) -> {
            if (m.getName().equals("createStatement")) {
                return proxy(Statement.class, (p2, m2, a2) -> {
                    if (m2.getName().equals("execute")) {
                        execute((String) a2[0]);
                        return false;
                    }
                    return m2.getName().equals("executeQuery") ? result(query(user, (String) a2[0])) : nothing(m2);
                });
            }
            if (m.getName().equals("close") && !closed[0]) {
                closed[0] = true;
                open--;
            }
            return m.getName().equals("isClosed") ? (Object) closed[0] : nothing(m);
        });
    }

    private void execute(String sql) throws SQLException {
        if (slow > 0) {
            try {
                Thread.sleep(slow);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (failAt != null && sql.startsWith(failAt) && failTimes-- > 0) {
            throw new SQLException(failText);
        }
        if (sql.startsWith("DROP USER ") && sql.endsWith(" CASCADE")) {
            for (String[] s : sessions) {
                if (sql.equals("DROP USER " + s[1] + " CASCADE")) {
                    throw new SQLException("ORA-01940: Ein gerade angemeldeter Benutzer kann nicht gelöscht werden");
                }
            }
        }
        executed.add(sql);
        Matcher m = Pattern.compile("CREATE USER (\\S+) IDENTIFIED BY \"([^\"]+)\"").matcher(sql);
        Matcher alter = Pattern.compile("ALTER USER (\\S+) IDENTIFIED BY \"([^\"]+)\"").matcher(sql);
        Matcher space = Pattern.compile("CREATE (?:BIGFILE |SMALLFILE )?(?:TEMPORARY )?TABLESPACE (\\S+)\\s+(?:DATA|TEMP)FILE(.*)", Pattern.DOTALL).matcher(sql);
        Matcher home = Pattern.compile("ALTER USER (\\S+) (DEFAULT|TEMPORARY) TABLESPACE (\\S+)").matcher(sql);
        if (m.lookingAt()) {
            users.put(m.group(1), m.group(2));
        } else if (alter.lookingAt()) {
            users.put(alter.group(1), alter.group(2));
            expired.remove(alter.group(1));
            if (sql.endsWith("ACCOUNT UNLOCK")) {
                locked.remove(alter.group(1));
            }
        } else if (sql.startsWith("DROP USER ")) {
            users.remove(sql.split(" ")[2]);
        } else if (sql.startsWith("ALTER SYSTEM KILL SESSION '")) {
            final String id = sql.substring(27, sql.indexOf('\'', 27));
            sessions.removeIf(s -> s[0].equals(id));
        } else if (sql.startsWith("CREATE DIRECTORY ")) {
            directories.add(sql.split(" ")[2]);
        } else if (sql.startsWith("DROP DIRECTORY ")) {
            directories.remove(sql.split(" ")[2]);
        } else if (space.matches()) {
            tablespaces.add(space.group(1));
            Matcher f = Pattern.compile("(?:'([^']+)'\\s+)?SIZE (\\d+)([MG])(?: AUTOEXTEND ON NEXT \\S+ MAXSIZE (\\d+)([MG]))?").matcher(space.group(2));
            while (f.find()) {
                int mb = Integer.parseInt(f.group(2)) * (f.group(3).equals("G") ? 1024 : 1);
                files.add(new String[] {space.group(1), f.group(1) == null ? "C:\\OracleDaten\\OMF\\O1_MF_" + files.size() + ".DBF" : f.group(1), Integer.toString(mb),
                    f.group(4) == null ? Integer.toString(mb) : Integer.toString(Integer.parseInt(f.group(4)) * (f.group(5).equals("G") ? 1024 : 1))});
            }
        } else if (home.matches()) {
            (home.group(2).equals("DEFAULT") ? homes : sorts).put(home.group(1), home.group(3));
        } else if (sql.startsWith("DROP TABLESPACE ")) {
            tablespaces.remove(sql.split(" ")[2]);
            files.removeIf(f -> f[0].equals(sql.split(" ")[2]));
        } else if (sql.startsWith("CREATE PROFILE ")) {
            profiles.add(sql.split(" ")[2]);
        }
    }

    private static String[] r(String... cells) {
        return cells;
    }

    /**
     * ORA-00937: Gruppenfunktionen stehen neben einer Spalte oder Unterabfrage, und ein {@code GROUP BY} fehlt. Der
     * Stellvertreter nähme so eine Abfrage sonst an, die Datenbank nicht.
     */
    static boolean mixesGroups(String sql) {
        String s = sql.replaceAll("'[^']*'", "''");
        if (!s.startsWith("SELECT ")) {
            return false;
        }
        int depth = 0;
        int from = -1;
        List<String> items = new ArrayList<String>();
        int start = 7;
        for (int i = 7; i < s.length() && from < 0; i++) {
            char c = s.charAt(i);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth == 0 && (c == ',' || s.startsWith(" FROM ", i))) {
                items.add(s.substring(start, i));
                start = i + 1;
                from = c == ',' ? -1 : i;
            }
        }
        if (from < 0) {
            return false;
        }
        boolean group = false;
        boolean single = false;
        for (String item : items) {
            StringBuilder own = new StringBuilder();
            int inner = -1;
            depth = 0;
            for (int i = 0; i < item.length(); i++) {
                char c = item.charAt(i);
                if (inner < 0 && item.startsWith("(SELECT ", i)) {
                    inner = depth;
                }
                depth += c == '(' ? 1 : c == ')' ? -1 : 0;
                if (inner < 0) {
                    own.append(c);
                } else if (depth == inner) {
                    inner = -1;
                    own.append("spalte");
                }
            }
            boolean g = Pattern.compile("\\b(COUNT|SUM|MIN|MAX|AVG)\\(").matcher(own).find();
            group |= g;
            single |= !g && Pattern.compile("[a-z]").matcher(own).find();
        }
        StringBuilder rest = new StringBuilder();
        depth = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth == 0) {
                rest.append(c);
            }
        }
        return group && single && rest.indexOf(" GROUP BY ") < 0;
    }

    private List<String[]> query(String user, String sql) throws SQLException {
        if (mixesGroups(sql)) {
            throw new SQLException("ORA-00937: keine Gruppenfunktion für Einzelgruppe", "42000", 937);
        }
        List<String[]> l = new ArrayList<String[]>();
        if (sql.contains("CURRENT_SCHEMA")) {
            l.add(r(user, container, "orcl"));
            return l;
        }
        if (sql.contains("'SESSION_USER'")) {
            l.add(r(container, user));
            return l;
        }
        if (!dbaViews && sql.contains("dba_")) {
            throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden");
        }
        if (sql.contains("FROM user_") || sql.contains("FROM dba_users WHERE username = ") && sql.contains("account_status")) {
            return facts(user, sql);
        }
        if (sql.startsWith("SELECT directory_name FROM dba_directories")) {
            for (String d : directories) {
                l.add(r(d));
            }
            return l;
        }
        if (space(sql, l)) {
            return l;
        }
        List<String[]> removal = removal(sql);
        if (removal != null) {
            return removal;
        }
        if (sql.contains("' lesbar'")) {
            l.add(r("41 von 42 lesbar"));
        } else if (sql.contains("database_properties")) {
            l.add(r("DEFAULT_PERMANENT_TABLESPACE", "USERS"));
            l.add(r("DEFAULT_TEMP_TABLESPACE", "TEMP"));
        } else if (sql.contains("FROM dba_tablespaces")) {
            for (String t : tablespaces) {
                l.add(r(t, t.equals("TEMP") ? "TEMPORARY" : t.startsWith("UNDO") ? "UNDO" : "PERMANENT", "ONLINE"));
            }
        } else if (sql.startsWith("SELECT username, oracle_maintained")) {
            for (String u : users.keySet()) {
                l.add(r(u, u.startsWith("SYS") ? "Y" : "N"));
            }
        } else if (sql.startsWith("SELECT role FROM dba_roles")) {
            for (String x : rolesInstalled ? new String[] {"DBA", "CTXAPP", "DB_CONNECT", "DB_MDSYS", "DB_ORDSYS", "DB_CTXSYS"}
                    : new String[] {"DBA", "CTXAPP", "DB_CONNECT"}) {
                l.add(r(x));
            }
        } else if (sql.startsWith("SELECT grantee, privilege FROM dba_sys_privs")) {
            for (String p : new String[] {"CREATE ANY SEQUENCE", "CREATE SESSION", "CREATE TABLE", "CREATE USER", "CREATE VIEW", "SET CONTAINER"}) {
                l.add(r("DB_CONNECT", p));
            }
        } else if (sql.contains("v$reserved_words")) {
            l.add(r("TABLE"));
            l.add(r("USER"));
        } else if (sql.contains("dba_profiles")) {
            for (String p : profiles) {
                l.add(r(p, p.equals("DEFAULT") ? "180" : "UNLIMITED"));
            }
        } else if (sql.contains("db_create_file_dest")) {
            l.add(r(omf ? "C:\\OracleDaten\\OMF" : null));
        } else if (sql.contains("dba_data_files")) {
            l.add(r("C:\\APP\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\USERS01.DBF"));
        } else if (sql.startsWith("SELECT owner, object_name FROM dba_objects")) {
            for (String p : new String[] {"CTX_CLS", "CTX_DDL", "CTX_DOC", "CTX_ENTITY", "CTX_OUTPUT", "CTX_QUERY", "CTX_REPORT", "CTX_THES"}) {
                l.add(r("CTXSYS", p));
            }
            for (String p : new String[] {"ORDX_FORMAT", "ORDX_FORMATE", "ORDX_INFO", "com/dan/ordx/db/OrdxDb"}) {
                l.add(r("ORDX", p));
            }
        } else if (sql.contains("expiry_date")) {
            l.add(r(executed.toString().contains("PROFILE ORADEV_APP\n") || executed.toString().contains("PROFILE ORADEV_APP,") ? null : "25.06.2027"));
        } else if (sql.startsWith("SELECT COUNT(*) FROM dba_objects WHERE owner")) {
            l.add(r(Integer.toString(objects)));
        } else if (sql.startsWith("SELECT privilege FROM dba_sys_privs WHERE grantee = 'ALDI'")) {
            for (String p : new String[] {"CREATE ANY TRIGGER", "CREATE CLUSTER", "CREATE TRIGGER"}) {
                l.add(r(p));
            }
        } else if (sql.startsWith("SELECT granted_role FROM dba_role_privs WHERE grantee = 'ALDI'")) {
            l.add(r("DB_CONNECT"));
            l.add(r("CTXAPP"));
        } else if (sql.startsWith("SELECT privilege FROM dba_sys_privs WHERE grantee IN (SELECT 'DB_CONNECT'")) {
            for (String p : new String[] {"CREATE ANY SEQUENCE", "CREATE SESSION", "CREATE TABLE", "CREATE USER", "CREATE VIEW"}) {
                l.add(r(p));
            }
        } else if (sql.startsWith("SELECT privilege, owner, table_name, type FROM dba_tab_privs WHERE grantee = 'ALDI'")) {
            l.add(r("EXECUTE", "CTXSYS", "CTX_DDL", "PACKAGE"));
            l.add(r("READ", "SYS", "CTX_DEMO_DATEIEN", "DIRECTORY"));
        } else if (!sql.contains("dba_sys_privs") && !sql.contains("dba_role_privs") && !sql.contains("dba_tab_privs")) {
            throw new SQLException("Der Stellvertreter kennt diese Abfrage nicht: " + sql);
        }
        return l;
    }

    /** Fragen, die „Neuer Tablespace“ stellt; {@code false}: keine davon. */
    private boolean space(String sql, List<String[]> l) {
        if (sql.contains("'DEFAULT_TBS_TYPE'")) {
            l.add(r("DEFAULT_PERMANENT_TABLESPACE", "USERS"));
            l.add(r("DEFAULT_TBS_TYPE", bigByDefault ? "BIGFILE" : "SMALLFILE"));
        } else if (sql.contains("'db_block_size'")) {
            l.add(r("db_block_size", "8192"));
            l.add(r("db_create_file_dest", omf ? "C:\\OracleDaten\\OMF" : null));
        } else if (sql.contains("UNION ALL SELECT tablespace_name, file_name")) {
            l.addAll(files);
        } else if (sql.contains("NVL2(p.grantee")) {
            for (String u : users.keySet()) {
                if (!u.startsWith("SYS")) {
                    l.add(r(u, homes.containsKey(u) ? homes.get(u) : "USERS", sorts.containsKey(u) ? sorts.get(u) : "TEMP", u.equals("ALDI") ? "J" : "N",
                            u.equals("ALDI") ? "1240.5" : "38"));
                }
            }
        } else if (sql.startsWith("SELECT (SELECT status FROM dba_tablespaces")) {
            String name = literal(sql, "tablespace_name = ");
            double mb = 0;
            int n = 0;
            for (String[] f : files) {
                if (f[0].equals(name)) {
                    mb += Double.parseDouble(f[2]);
                    n++;
                }
            }
            l.add(r(tablespaces.contains(name) ? "ONLINE" : null, Integer.toString(n), n == 0 ? null : Long.toString(Math.round(mb))));
        } else {
            return false;
        }
        return true;
    }

    private static String literal(String sql, String before) {
        int p = sql.indexOf(before + "'") + before.length() + 1;
        return sql.substring(p, sql.indexOf('\'', p));
    }

    /** Auskunft über einen vorhandenen Benutzer: als DBA oder über sich selbst. */
    private List<String[]> facts(String user, String sql) {
        List<String[]> l = new ArrayList<String[]>();
        boolean self = sql.contains("FROM user_");
        String who = self ? user : literal(sql, "username = ");
        if (sql.contains("account_status")) {
            if (users.containsKey(who)) {
                boolean oracle = who.startsWith("SYS");
                l.add(r(locked.contains(who) ? "LOCKED" : expired.contains(who) ? "EXPIRED" : "OPEN", "08.01.2027", self ? null : "DEFAULT", "USERS", "TEMP",
                        oracle ? "Y" : "N", oracle ? "YES" : "NO", "12.07.2026", self ? null : "27.12.2026 21:02"));
            }
        } else if (sql.contains("expiry_date")) {
            l.add(r("25.06.2027"));
        } else if (sql.contains("user_ts_quotas")) {
            l.add(r("USERS", "-1"));
        } else if (sql.contains("user_role_privs")) {
            l.add(r("DB_CONNECT"));
        } else if (sql.contains("user_sys_privs")) {
            l.add(r("CREATE TABLE"));
        } else if (sql.contains("user_tab_privs_recd")) {
            l.add(r("EXECUTE", "8"));
        }
        return l;
    }

    /** Fragen, die „Benutzer entfernen“ stellt; {@code null}: keine davon. */
    private List<String[]> removal(String sql) {
        List<String[]> l = new ArrayList<String[]>();
        if (sql.startsWith("SELECT tablespace_name, max_bytes FROM dba_ts_quotas")) {
            l.add(r("USERS", "524288000"));
        } else if (sql.startsWith("SELECT privilege, COUNT(*) FROM dba_tab_privs")) {
            l.add(r("EXECUTE", "8"));
        } else if (sql.startsWith("SELECT object_type, COUNT(*) FROM dba_objects")) {
            if (objects > 0) {
                l.add(r("TABLE", Integer.toString(objects - 1)));
                l.add(r("PACKAGE", "1"));
            }
        } else if (sql.startsWith("SELECT ROUND(NVL(SUM(bytes), 0)")) {
            l.add(r(objects == 0 ? "0" : "1240.5"));
        } else if (sql.contains("FROM v$session")) {
            for (String[] s : sessions) {
                if (s[1].equals(literal(sql, "username = "))) {
                    l.add(r(s[0], s[0].split(",")[0], s[2], "dan", "NIENDORF-PC", "INACTIVE", "27.12. 21:02"));
                }
            }
        } else if (sql.contains("FROM dba_dependencies")) {
            for (String[] d : dependents) {
                if (d[0].equals(literal(sql, "referenced_owner = "))) {
                    l.add(r(d[1], d[2]));
                }
            }
        } else if (sql.contains("FROM dba_constraints")) {
            return l;
        } else if (sql.startsWith("SELECT t.tablespace_name, ")) {
            String own = literal(sql, "s.owner = ") + "_DATA";
            if (tablespaces.contains(own)) {
                l.add(r(own, "150"));
            }
        } else if (sql.startsWith("SELECT d.directory_name, ")) {
            String own = literal(sql, "g.grantee = ") + "_DATEIEN";
            if (directories.contains(own)) {
                l.add(r(own, "C:\\OracleDaten\\" + own.replace("_DATEIEN", "")));
            }
        } else if (sql.startsWith("SELECT (SELECT COUNT(*) FROM dba_segments WHERE tablespace_name") && sql.contains("FROM dba_tables WHERE") && sql.contains("segment_created = 'NO'")) {
            l.add(r(Integer.toString(segments)));
        } else if (sql.contains("DBMS_LOB.FILEEXISTS")) {
            l.add(r(readsFolder ? "1" : "0"));
        } else {
            return null;
        }
        return l;
    }

    private static ResultSet result(final List<String[]> rows) {
        final int[] at = {-1};
        return proxy(ResultSet.class, (p, m, a) -> {
            if (m.getName().equals("next")) {
                return ++at[0] < rows.size();
            }
            return m.getName().equals("getString") ? rows.get(at[0])[(Integer) a[0] - 1] : nothing(m);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler h) {
        return (T) Proxy.newProxyInstance(FakeUserDb.class.getClassLoader(), new Class<?>[] {type}, h);
    }

    private static Object nothing(Method m) {
        Class<?> r = m.getReturnType();
        return r == boolean.class ? (Object) Boolean.FALSE : r == int.class ? (Object) Integer.valueOf(0) : null;
    }
}
