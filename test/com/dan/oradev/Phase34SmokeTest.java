package com.dan.oradev;

import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Smoke-Test für Phase 34: die Skripte in {@code db/rollen} (genau die vorgesehenen Rechte, wiederholbar, nur
 * lesende Prüfungen, Abbauen auskommentiert) und der Ablauf von {@link Phase34Check} mit einem Stellvertreter, der
 * Benutzer, Rollen und Rechte führt: alles gut, Rolle reicht nicht, Abbruch mittendrin, Reste eines früheren Laufs,
 * CDB-Root, fehlende Rollen, ohne ORDX. In jedem Fall bleibt kein Wegwerf-Benutzer übrig, und kein Passwort steht
 * in der Ausgabe. Gegen die echte Datenbank prüft {@link Phase34Check}.
 */
public final class Phase34SmokeTest {

    private static int passed;
    private static int failed;

    private Phase34SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    public static void main(String[] args) {
        try {
            testScripts();
            testHelpers();
            testRun();
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Skripte in db/rollen

    private static String read(String path) throws Exception {
        File f = new File(path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    /** Die Anweisungen ohne SQL*Plus-Zeilen, ohne Kommentare, Leerraum zusammengezogen. */
    private static List<String> statements(String script) {
        List<String> out = new ArrayList<String>();
        for (SqlStatement s : SqlScriptSplitter.split(script)) {
            if (s.getKind() != SqlStatement.Kind.SQLPLUS) {
                out.add(s.getText().replaceAll("--[^\n]*", "").replaceAll("\\s+", " ").trim());
            }
        }
        return out;
    }

    private static boolean onlyReads(List<String> statements) {
        for (String s : statements) {
            String up = s.toUpperCase(Locale.ROOT);
            if (!(up.startsWith("SELECT ") || up.startsWith("WITH ")) || up.contains("FOR UPDATE")) {
                return false;
            }
        }
        return !statements.isEmpty();
    }

    private static void testScripts() throws Exception {
        System.out.println("Skripte in db/rollen");
        String test = read("db/rollen/00_pruefung.sql");
        String make = read("db/rollen/10_rollen.sql");
        String control = read("db/rollen/90_kontrolle.sql");
        String drop = read("db/rollen/99_abbauen.sql");
        String readme = read("db/rollen/LIESMICH.md");
        check("Fünf Dateien da", !test.isEmpty() && !make.isEmpty() && !control.isEmpty() && !drop.isEmpty() && !readme.isEmpty());

        List<String> st = statements(make);
        List<String> grants = new ArrayList<String>();
        List<String> blocks = new ArrayList<String>();
        for (String s : st) {
            (s.startsWith("GRANT ") ? grants : blocks).add(s);
        }
        check("Fest vergeben genau vier GRANT: " + grants, grants.equals(Arrays.asList(
                "GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE TRIGGER TO db_mdsys",
                "GRANT CREATE SESSION TO db_ordsys",
                "GRANT CREATE SESSION, CREATE JOB TO db_ctxsys",
                "GRANT ctxapp TO db_ctxsys")));
        boolean session = true;
        for (String r : Phase34Check.ROLES) {
            boolean one = false;
            for (String g : grants) {
                one |= g.startsWith("GRANT CREATE SESSION") && g.endsWith(" TO " + r.toLowerCase(Locale.ROOT));
            }
            session &= one;
        }
        check("Jede der drei Rollen bekommt CREATE SESSION", session);
        check("Dazu drei Blöcke, jeder vollständig bis END", blocks.size() == 3 && blocks.get(0).startsWith("DECLARE") && blocks.get(0).endsWith("END;")
                && blocks.get(1).endsWith("END;") && blocks.get(2).endsWith("END;"));
        String code = st.toString().toUpperCase(Locale.ROOT);
        check("Nichts Weitreichendes: kein ANY, kein UNLIMITED, keine DBA-Rolle, kein ADMIN/GRANT OPTION, kein PUBLIC als Empfänger",
                !code.contains(" ANY ") && !code.contains("UNLIMITED") && !code.contains(" DBA ") && !code.contains("WITH ADMIN")
                && !code.contains("WITH GRANT") && !code.contains("TO PUBLIC") && !code.contains("CREATE USER"));
        check("Wiederholbar: CREATE ROLE nur, wenn es weder Rolle noch Benutzer dieses Namens gibt; im CDB-Root bricht es ab",
                blocks.get(0).contains("FROM dba_roles WHERE role = p_name") && blocks.get(0).contains("FROM dba_users WHERE username = p_name")
                && blocks.get(0).contains("'CREATE ROLE ' || p_name") && blocks.get(0).contains("= 'CDB$ROOT'")
                && code.split("CREATE ROLE").length == 2);
        boolean calls = true;
        for (String r : Phase34Check.ROLES) {
            calls &= blocks.get(0).contains("rolle('" + r + "')");
        }
        check("Der Block legt genau die drei Rollen an", calls && blocks.get(0).split("rolle\\('").length == 4);
        check("ORDX: zehn Pakete, Java-Klasse und Ansicht wie im Prüflauf; fehlt ORDX, nur eine Meldung",
                names(blocks.get(1), "ORDX_[A-Z]+").equals(with(Phase34Check.ORDX_PACKAGES, "ORDX_FORMATE"))
                && blocks.get(1).contains("'" + Phase34Check.ORDX_CLASS + "'") && blocks.get(1).contains("IF l_ordx = 0 THEN"));
        check("Oracle Text: acht Pakete wie im Prüflauf, ergänzt nur ohne EXECUTE für PUBLIC und CTXAPP",
                names(blocks.get(2), "CTX_[A-Z]+").equals(with(Phase34Check.CTX_PACKAGES)) && blocks.get(2).contains("IN ('PUBLIC', 'CTXAPP')")
                && blocks.get(2).indexOf("l_rechte > 0") < blocks.get(2).indexOf("GRANT EXECUTE"));

        String all = test + make + control + drop;
        boolean plain = !all.contains("&");
        for (SqlStatement s : SqlScriptSplitter.split(all)) {
            String t = s.getText().trim().toUpperCase(Locale.ROOT);
            plain &= !t.startsWith("@") && !t.startsWith("CONNECT") && !t.startsWith("DEFINE") && !t.startsWith("ACCEPT");
        }
        check("Alle Skripte laufen im Worksheet (kein @, CONNECT, DEFINE, &)", plain);
        check("Vorab-Prüfung und Kontrolle lesen nur: " + statements(test).size() + " und " + statements(control).size() + " Abfragen",
                onlyReads(statements(test)) && statements(test).size() == 5 && onlyReads(statements(control)) && statements(control).size() == 3);
        check("Die Vorab-Prüfung sieht sich dieselben Pakete an", names(test, "ORDX_[A-Z]+").equals(with(Phase34Check.ORDX_PACKAGES, "ORDX_FORMATE"))
                && names(test, "CTX_[A-Z]+").equals(with(Phase34Check.CTX_PACKAGES)));
        String soll = statements(control).get(0);
        check("Kontrolle: Soll wie vergeben (acht Zeilen)", soll.split("FROM dual").length == 9 && soll.contains("'DB_MDSYS', 'CREATE TRIGGER'")
                && soll.contains("'DB_CTXSYS', 'CREATE JOB'") && soll.contains("'DB_CTXSYS', 'Rolle CTXAPP'") && soll.contains("'DB_ORDSYS', 'CREATE SESSION'"));
        check("Abbauen: DROP ROLE nur auskommentiert, davor die Abfrage, wem danach die Anmeldung fehlt",
                onlyReads(statements(drop)) && drop.contains("-- DROP ROLE db_mdsys;") && drop.contains("-- DROP ROLE db_ordsys;")
                && drop.contains("-- DROP ROLE db_ctxsys;") && drop.contains("anmelden_danach"));
        check("LIESMICH nennt die Reihenfolge, die Grenze in Packages und die fehlende Quote", readme.indexOf("00_pruefung.sql")
                < readme.indexOf("10_rollen.sql") && readme.contains("90_kontrolle.sql") && readme.contains("Definer-Rechte")
                && readme.contains("ORA-01950") && readme.contains("ORA-01045"));
        check(".gitignore kennt den Ordner für die Zugangsdaten schon (Phase 35)",
                Arrays.asList(read(".gitignore").split("\\r?\\n")).contains("/zugangsdaten/"));
    }

    private static Set<String> names(String text, String regex) {
        Set<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile("'(" + regex + ")'").matcher(text);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    private static Set<String> with(String[] names, String... more) {
        Set<String> out = new TreeSet<String>(Arrays.asList(names));
        out.addAll(Arrays.asList(more));
        return out;
    }

    // ------------------------------------------------------------------ Passwort und Profil

    private static ConnectionProfile profile(String name, String user, String service, ConnectionRole role) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setUser(user);
        p.setService(service);
        p.setRole(role);
        return p;
    }

    private static void testHelpers() {
        System.out.println("Passwort und DBA-Profil");
        Set<String> seen = new HashSet<String>();
        boolean form = true;
        for (int i = 0; i < 2000; i++) {
            String pw = new String(Phase34Check.randomPassword());
            seen.add(pw);
            form &= pw.length() == 24 && pw.matches("[A-Za-z0-9_]+") && pw.matches(".*[A-Z].*") && pw.matches(".*[a-z].*") && pw.matches(".*[0-9].*");
        }
        check("Zufallspasswort: 24 Zeichen (Oracle erlaubt 30 Bytes), Groß, Klein, Ziffer, Unterstrich; 2000 verschiedene",
                form && seen.size() == 2000);
        ConnectionProfile db02 = profile("DB02", "DB02", "PDBORCL", ConnectionRole.DEFAULT);
        ConnectionProfile sys = profile("System", "SYS", "PDBORCL", ConnectionRole.SYSDBA);
        ConnectionProfile other = profile("Andere", "SYSTEM", "ORCLPDB", ConnectionRole.DEFAULT);
        check("DBA-Profil zur Datenbank von DB02: SYS als SYSDBA auf PDBORCL, nicht SYSTEM auf einer anderen",
                Phase34Check.dbaFor(Arrays.asList(other, db02, sys)) == sys);
        check("Ohne DBA-Profil keins", Phase34Check.dbaFor(Arrays.asList(db02)) == null);
    }

    // ------------------------------------------------------------------ Ablauf mit Stellvertreter

    /** Was ein Lauf ergab. */
    private static final class Outcome {
        Phase34Check run;
        String output;
        Throwable error;
    }

    private static Outcome go(Oracle db) {
        Outcome o = new Outcome();
        o.run = new Phase34Check(new ConnectionManager(db), profile("System", "SYS", "PDBORCL", ConnectionRole.SYSDBA));
        o.run.retryMillis = 1;
        PrintStream before = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buf, true, "UTF-8"));
            o.run.run("geheim".toCharArray());
        } catch (Throwable t) {
            o.error = t;
        } finally {
            System.setOut(before);
        }
        o.output = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        return o;
    }

    private static boolean clean(Oracle db, Outcome o) {
        boolean secret = false;
        for (String pw : db.passwordsSeen) {
            secret |= o.output.contains(pw);
        }
        return db.users.isEmpty() && db.open == 0 && !secret;
    }

    private static void testRun() {
        System.out.println("Ablauf des Prüflaufs mit Stellvertreter");
        Oracle db = new Oracle();
        Outcome o = go(db);
        if (o.error != null || o.run.getFailed() > 0) {
            System.out.println(o.output);
        }
        check("Alles in Ordnung: " + o.run.getPassed() + " bestanden, " + o.run.getFailed() + " fehlgeschlagen",
                o.error == null && o.run.getFailed() == 0 && o.run.getPassed() == 33);
        check("Drei Wegwerf-Benutzer angelegt und wieder entfernt, alle Sitzungen zu, kein Passwort in der Ausgabe",
                db.created.equals(Arrays.asList(Phase34Check.MD, Phase34Check.ORD, Phase34Check.CTX)) && clean(db, o));
        boolean own = true;
        for (String s : db.dbaWrites) {
            own &= s.matches("(?s)(CREATE USER|DROP USER) ORADEV_P34_.*|(GRANT|REVOKE) .* (TO|FROM) ORADEV_P34_(MD|ORD|CTX)");
        }
        check("Der DBA schreibt nur an den drei Benutzern (" + db.dbaWrites.size() + " Anweisungen)", own && db.dbaWrites.size() == 12);
        check("Vor der Gegenprobe hat jeder nur seine Rolle", db.dbaWrites.contains("GRANT DB_MDSYS TO ORADEV_P34_MD")
                && db.dbaWrites.contains("GRANT DB_ORDSYS TO ORADEV_P34_ORD") && db.dbaWrites.contains("GRANT DB_CTXSYS TO ORADEV_P34_CTX"));

        db = new Oracle();
        db.indexNeedsDirect = true;
        o = go(db);
        check("Reicht die Rolle für den räumlichen Index nicht: ein Fehler, dazu die Auskunft, dass es direkt geht",
                o.error == null && o.run.getFailed() == 1 && o.output.contains("FEHLER Räumlicher Index: ORA-29855")
                && o.output.contains("Mit CREATE TABLE, CREATE SEQUENCE direkt geht es"));
        check("Danach aufgeräumt", clean(db, o));

        db = new Oracle();
        db.javaFails = true;
        o = go(db);
        check("Findet die OJVM die Klasse nicht: ein Fehler, auch direkt nicht",
                o.run.getFailed() == 1 && o.output.contains("ORA-29540") && o.output.contains("direkt nicht: ORA-29540") && clean(db, o));

        db = new Oracle();
        db.extra = "SELECT ANY TABLE";
        o = go(db);
        check("Ein zusätzliches Recht in DB_MDSYS fällt auf", o.run.getFailed() == 1 && o.output.contains("FEHLER DB_MDSYS: genau")
                && clean(db, o));

        db = new Oracle();
        db.breakAt = "INSERT INTO p34_text";
        o = go(db);
        check("Bricht der Lauf mittendrin ab, sind die Benutzer trotzdem weg", o.error instanceof SQLException && db.created.size() == 3
                && clean(db, o) && o.output.contains("Kein Wegwerf-Benutzer ist übrig"));

        db = new Oracle();
        db.busyDrops = 4;
        o = go(db);
        check("ORA-01940 (Sitzung noch da): wartet und versucht es wieder", o.error == null && o.run.getFailed() == 0 && clean(db, o));

        db = new Oracle();
        db.users.put(Phase34Check.CTX, new TreeSet<String>());
        o = go(db);
        check("Rest eines abgebrochenen Laufs wird vorher entfernt", o.run.getFailed() == 0 && clean(db, o)
                && o.output.contains(Phase34Check.CTX + " ist von einem abgebrochenen Lauf übrig"));

        db = new Oracle();
        db.container = "CDB$ROOT";
        o = go(db);
        check("Im CDB-Root: nichts angelegt", o.run.getFailed() == 1 && db.dbaWrites.isEmpty() && db.open == 0);

        db = new Oracle();
        db.roles = Arrays.asList("DB_MDSYS");
        o = go(db);
        check("Fehlen Rollen: nichts angelegt, Hinweis auf 10_rollen.sql", o.run.getFailed() == 1 && db.dbaWrites.isEmpty()
                && o.output.contains("10_rollen.sql"));

        db = new Oracle();
        db.ordx = false;
        o = go(db);
        check("Ohne ORDX: übersprungen mit Hinweis, kein Fehler", o.error == null && o.run.getFailed() == 0
                && o.output.contains("ORDX ist hier nicht installiert") && clean(db, o));
    }

    /**
     * Ein Stellvertreter für Oracle, gerade groß genug für den Prüflauf: führt Benutzer, Rechte und Sitzungen und
     * weist ab, wofür das Recht fehlt. Er prüft den Ablauf, nicht das Verhalten von Oracle.
     */
    private static final class Oracle implements ConnectionFactory {
        String container = "PDBORCL";
        List<String> roles = Arrays.asList("DB_CTXSYS", "DB_MDSYS", "DB_ORDSYS");
        boolean ordx = true;
        boolean indexNeedsDirect;
        boolean javaFails;
        String extra;
        String breakAt;
        int busyDrops;

        final Map<String, Set<String>> users = new TreeMap<String, Set<String>>();
        final Map<String, String> passwords = new TreeMap<String, String>();
        final List<String> passwordsSeen = new ArrayList<String>();
        final List<String> created = new ArrayList<String>();
        final List<String> dbaWrites = new ArrayList<String>();
        int open;
        boolean procValid;

        @Override
        public Connection open(String url, Properties props) throws SQLException {
            final String user = props.getProperty("user");
            if (!"SYS".equals(user)) {
                if (!users.containsKey(user) || !props.getProperty("password").equals(passwords.get(user))) {
                    throw new SQLException("ORA-01017: Benutzername/Kennwort ungültig; Anmeldung abgelehnt");
                }
                if (!has(user, "CREATE SESSION")) {
                    throw new SQLException("ORA-01045: Benutzer " + user + " hat keine Berechtigung CREATE SESSION; Anmeldung abgelehnt");
                }
            }
            open++;
            final boolean[] closed = new boolean[1];
            return proxy(Connection.class, (p, m, a) -> {
                if (m.getName().equals("createStatement")) {
                    return statement(user);
                }
                if (m.getName().equals("close") && !closed[0]) {
                    closed[0] = true;
                    open--;
                }
                return m.getName().equals("isClosed") ? (Object) closed[0] : nothing(m);
            });
        }

        private boolean has(String user, String priv) {
            Set<String> g = users.get(user);
            if (g.contains(priv)) {
                return true;
            }
            for (String r : g) {
                if (contents(r).contains(priv)) {
                    return true;
                }
            }
            return false;
        }

        private List<String> contents(String role) {
            List<String> l = new ArrayList<String>();
            if ("DB_MDSYS".equals(role)) {
                l.addAll(Arrays.asList("CREATE SEQUENCE", "CREATE SESSION", "CREATE TABLE", "CREATE TRIGGER"));
                if (extra != null) {
                    l.add(extra);
                }
            } else if ("DB_ORDSYS".equals(role)) {
                l.add("CREATE SESSION");
            } else if ("DB_CTXSYS".equals(role)) {
                l.addAll(Arrays.asList("CREATE JOB", "CREATE SESSION"));
            }
            return l;
        }

        private Statement statement(final String user) {
            return proxy(Statement.class, (p, m, a) -> {
                if (m.getName().equals("execute")) {
                    execute(user, (String) a[0]);
                    return false;
                }
                if (m.getName().equals("executeQuery")) {
                    return result(query(user, (String) a[0]));
                }
                return nothing(m);
            });
        }

        private void need(String user, String priv) throws SQLException {
            if (!has(user, priv)) {
                throw new SQLException("ORA-01031: Nicht ausreichende Berechtigungen");
            }
        }

        private void execute(String user, String sql) throws SQLException {
            if (breakAt != null && sql.startsWith(breakAt)) {
                throw new SQLException("ORA-03113: Kommunikationskanal hat Dateiende erreicht");
            }
            if ("SYS".equals(user)) {
                dba(sql);
            } else if (sql.startsWith("CREATE TABLE")) {
                need(user, "CREATE TABLE");
            } else if (sql.startsWith("CREATE SEQUENCE")) {
                need(user, "CREATE SEQUENCE");
            } else if (sql.contains("SPATIAL_INDEX_V2")) {
                if (indexNeedsDirect && !users.get(user).contains("CREATE SEQUENCE")) {
                    throw new SQLException("ORA-29855: Fehler bei der Ausführung der Routine ODCIINDEXCREATE");
                }
            } else if (sql.contains("INDEXTYPE IS CTXSYS.CONTEXT")) {
                need(user, "CREATE JOB");
            } else if (sql.contains("enableGeoRaster")) {
                need(user, "CREATE TRIGGER");
            } else if (sql.contains("ctx_ddl.create_preference") && !users.get(user).contains("DB_CTXSYS")) {
                throw new SQLException("ORA-06550: PLS-00201: Bezeichner 'CTXSYS.CTX_DDL' muss deklariert werden");
            } else if (sql.contains("PROCEDURE p34_sync")) {
                need(user, "CREATE PROCEDURE");
                procValid = users.get(user).contains("EXECUTE ON ctxsys.ctx_ddl");
            }
        }

        private void dba(String sql) throws SQLException {
            Matcher m = Pattern.compile("CREATE USER (\\w+) IDENTIFIED BY \"([^\"]+)\" DEFAULT TABLESPACE \"USERS\" QUOTA 100M ON \"USERS\"").matcher(sql);
            if (m.matches()) {
                users.put(m.group(1), new TreeSet<String>());
                passwords.put(m.group(1), m.group(2));
                passwordsSeen.add(m.group(2));
                created.add(m.group(1));
                dbaWrites.add("CREATE USER " + m.group(1));
                return;
            }
            m = Pattern.compile("DROP USER (\\w+) CASCADE").matcher(sql);
            if (m.matches()) {
                if (busyDrops > 0) {
                    busyDrops--;
                    throw new SQLException("ORA-01940: Benutzer, der gerade angemeldet ist, kann nicht entfernt werden");
                }
                dbaWrites.add(sql);
                users.remove(m.group(1));
                return;
            }
            m = Pattern.compile("(GRANT|REVOKE) (.+) (?:TO|FROM) (\\w+)").matcher(sql);
            if (!m.matches()) {
                throw new SQLException("ORA-00900: Ungültige SQL-Anweisung: " + sql);
            }
            dbaWrites.add(sql);
            for (String right : m.group(2).split(", ")) {
                if (m.group(1).equals("GRANT")) {
                    users.get(m.group(3)).add(right);
                } else {
                    users.get(m.group(3)).remove(right);
                }
            }
        }

        private static List<String> rows(Object... v) {
            List<String> l = new ArrayList<String>();
            for (Object o : v) {
                l.add(String.valueOf(o));
            }
            return l;
        }

        private List<String> query(String user, String sql) throws SQLException {
            if (sql.contains("CURRENT_SCHEMA")) {
                return rows(user + "\t" + container + "\torcl");
            }
            if (sql.startsWith("SELECT role FROM dba_roles")) {
                return roles;
            }
            if (sql.contains("|| admin_option FROM dba_sys_privs")) {
                return rows("DB_MDSYS " + contents("DB_MDSYS"), "DB_ORDSYS " + contents("DB_ORDSYS"), "DB_CTXSYS " + contents("DB_CTXSYS"));
            }
            Matcher m = Pattern.compile("SELECT privilege FROM dba_sys_privs WHERE grantee = '(\\w+)' ORDER BY privilege").matcher(sql);
            if (m.matches()) {
                return contents(m.group(1));
            }
            if (sql.startsWith("SELECT grantee || ' ' || granted_role FROM dba_role_privs")) {
                return rows("DB_CTXSYS CTXAPP");
            }
            if (sql.contains("admin_option = 'YES'")) {
                return rows(0);
            }
            if (sql.startsWith("SELECT object_name FROM dba_objects WHERE owner = 'ORDX'")
                    || sql.startsWith("SELECT table_name FROM dba_tab_privs WHERE owner = 'ORDX'")) {
                return ordx ? new ArrayList<String>(with(Phase34Check.ORDX_PACKAGES, Phase34Check.ORDX_CLASS, "ORDX_FORMATE")) : rows();
            }
            if (sql.startsWith("SELECT object_name FROM dba_objects o WHERE owner = 'CTXSYS'")) {
                return rows();
            }
            if (sql.contains("DEFAULT_PERMANENT_TABLESPACE")) {
                return rows("USERS");
            }
            m = Pattern.compile("SELECT COUNT\\(\\*\\) FROM dba_sys_privs WHERE grantee = '(\\w+)'").matcher(sql);
            if (m.matches()) {
                int n = 0;
                for (String g : users.get(m.group(1))) {
                    n += g.startsWith("CREATE ") ? 1 : 0;
                }
                return rows(n);
            }
            m = Pattern.compile("SELECT COUNT\\(\\*\\) FROM dba_users WHERE username = '(\\w+)'").matcher(sql);
            if (m.matches()) {
                return rows("ORDX".equals(m.group(1)) ? (ordx ? 1 : 0) : users.containsKey(m.group(1)) ? 1 : 0);
            }
            if (sql.startsWith("SELECT username FROM dba_users WHERE username IN")) {
                return new ArrayList<String>(users.keySet());
            }
            if (sql.contains("sdo_geom_metadata_table")) {
                return rows(0);
            }
            if (sql.startsWith("SELECT role FROM session_roles")) {
                return new ArrayList<String>(users.get(user));
            }
            if (sql.contains("SDO_WITHIN_DISTANCE")) {
                return rows("Timmendorfer Strand 1");
            }
            if (sql.contains("isGeoRasterEnabled")) {
                return rows("TRUE");
            }
            if (sql.contains("FROM all_types")) {
                return rows(4);
            }
            if (sql.contains("ordx_info.version")) {
                return rows("1.0.0");
            }
            if (sql.contains("ordx.ordx_formate")) {
                return rows(40);
            }
            if (sql.contains("ordx_format.erkennen")) {
                if (javaFails) {
                    throw new SQLException("ORA-29540: Klasse com/dan/ordx/db/OrdxDb ist nicht vorhanden");
                }
                return rows("{\"status\":\"OK\",\"art\":\"BILD\",\"format\":\"PNGF\",\"endung\":\"png\"}");
            }
            if (sql.contains("FROM dba_objects WHERE owner = 'CTXSYS'") || sql.contains("FROM all_objects WHERE owner = 'CTXSYS'")) {
                return rows(8);
            }
            if (sql.contains("CONTAINS(inhalt")) {
                return rows(2);
            }
            if (sql.contains("table_name = 'CTX_DDL'")) {
                return rows(users.get(Phase34Check.CTX).contains("EXECUTE ON ctxsys.ctx_ddl") ? 1 : 0);
            }
            if (sql.contains("FROM user_errors")) {
                return rows("PLS-00201: Bezeichner 'CTXSYS.CTX_DDL' muss deklariert werden");
            }
            if (sql.contains("FROM user_objects WHERE object_name = 'P34_SYNC'")) {
                return rows(procValid ? "VALID" : "INVALID");
            }
            throw new SQLException("Der Stellvertreter kennt diese Abfrage nicht: " + sql);
        }

        private static ResultSet result(final List<String> rows) {
            final int[] at = {-1};
            return proxy(ResultSet.class, (p, m, a) -> {
                if (m.getName().equals("next")) {
                    return ++at[0] < rows.size();
                }
                if (m.getName().equals("getString")) {
                    String[] cells = rows.get(at[0]).split("\t");
                    int i = (Integer) a[0] - 1;
                    return i < cells.length ? cells[i] : null;
                }
                return nothing(m);
            });
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(Class<T> type, InvocationHandler h) {
            return (T) Proxy.newProxyInstance(Phase34SmokeTest.class.getClassLoader(), new Class<?>[] {type}, h);
        }

        private static Object nothing(Method m) {
            Class<?> r = m.getReturnType();
            return r == boolean.class ? (Object) Boolean.FALSE : r == int.class ? (Object) Integer.valueOf(0) : null;
        }
    }
}
