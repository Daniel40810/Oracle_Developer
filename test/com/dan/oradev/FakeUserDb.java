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
 * Stellvertreter für die Datenbank hinter dem Wizard „Neuer Benutzer“: kennt Benutzer, Rollen, Tablespaces und
 * Oracle-Profile, legt an und entfernt, meldet den neuen Benutzer mit seinem Passwort an. Er prüft den Ablauf, nicht
 * das Verhalten von Oracle.
 */
final class FakeUserDb implements ConnectionFactory {

    String container = "PDBORCL";
    boolean dbaViews = true;
    boolean rolesInstalled = true;
    boolean omf;
    /** Eine Anweisung, die damit beginnt, scheitert so oft wie in {@link #failTimes} (ORA-01031). */
    String failAt;
    int failTimes = 1;
    /** Millisekunden je Anweisung des Anlegens. */
    int slow;

    final List<String> executed = new ArrayList<String>();
    final Map<String, String> users = new TreeMap<String, String>();
    final List<String> tablespaces = new ArrayList<String>(Arrays.asList("ORD_DEMO_DATA", "SYSAUX", "SYSTEM", "TEMP", "UNDOTBS1", "USERS"));
    final List<String> profiles = new ArrayList<String>(Arrays.asList("DEFAULT"));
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
            throw new SQLException("ORA-01031: Nicht ausreichende Berechtigungen");
        }
        executed.add(sql);
        Matcher m = Pattern.compile("CREATE USER (\\S+) IDENTIFIED BY \"([^\"]+)\"").matcher(sql);
        if (m.lookingAt()) {
            users.put(m.group(1), m.group(2));
        } else if (sql.startsWith("DROP USER ")) {
            users.remove(sql.substring(10));
        } else if (sql.startsWith("CREATE TABLESPACE ")) {
            tablespaces.add(sql.split(" ")[2]);
        } else if (sql.startsWith("DROP TABLESPACE ")) {
            tablespaces.remove(sql.split(" ")[2]);
        } else if (sql.startsWith("CREATE PROFILE ")) {
            profiles.add(sql.split(" ")[2]);
        }
    }

    private static String[] r(String... cells) {
        return cells;
    }

    private List<String[]> query(String user, String sql) throws SQLException {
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
