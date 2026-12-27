package com.dan.oradev;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.sql.Sql;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import javax.imageio.ImageIO;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;

/**
 * Prüft Phase 34 gegen die echte Datenbank: die Rollen DB_MDSYS, DB_ORDSYS und DB_CTXSYS aus
 * {@code db/rollen}.
 *
 * <ul>
 *   <li>Inhalt der Rollen, Soll gegen Ist: genau die vorgesehenen Rechte, keine ANY-Rechte, nichts weitergebbar.</li>
 *   <li>Je Rolle ein Wegwerf-Benutzer, der <b>nur</b> diese Rolle bekommt: Er meldet sich an und arbeitet mit dem
 *       Thema – Tabelle, räumlicher Index und GeoRaster; ORDX samt Java-Engine; Präferenz, Text-Index mit
 *       SYNC EVERY und CONTAINS.</li>
 *   <li>Rechte aus der Rolle gelten in einer eigenen Prozedur nicht, direkt vergebene schon – der Grund für
 *       „Paketrechte zusätzlich direkt“ im Wizard (Phase 35).</li>
 *   <li>Ohne die Rolle ist auch die Anmeldung weg (ORA-01045).</li>
 * </ul>
 *
 * <p>Scheitert ein Schritt mit der Rolle allein, probiert der Lauf ihn noch einmal mit dem Recht direkt und schreibt
 * dazu, ob es dann geht. Das ist nur Auskunft; der Schritt bleibt ein Fehler.</p>
 *
 * <p><b>Der Lauf schreibt:</b> Er legt die Benutzer {@code ORADEV_P34_MD}, {@code ORADEV_P34_ORD} und
 * {@code ORADEV_P34_CTX} an und entfernt sie am Ende wieder, auch nach einem Fehler. Ihre Passwörter entstehen
 * zufällig, stehen nur im Speicher und in keiner Ausgabe. Die Rollen ändert der Lauf nicht. Er braucht ein
 * DBA-Profil (SYSTEM oder SYSDBA) auf der PDB. Aufruf: {@code Phase34Check [DBA-Profil]}; ohne Angabe das
 * DBA-Profil zur Datenbank von DB02.</p>
 */
public final class Phase34Check {

    static final String MD = "ORADEV_P34_MD";
    static final String ORD = "ORADEV_P34_ORD";
    static final String CTX = "ORADEV_P34_CTX";
    private static final String[] USERS = {MD, ORD, CTX};
    static final String[] ROLES = {"DB_MDSYS", "DB_ORDSYS", "DB_CTXSYS"};
    private static final String TARGET_PROFILE = "DB02";

    static final String[] ORDX_PACKAGES = {"ORDX_AUDIO", "ORDX_DOC", "ORDX_FEHLER", "ORDX_FORMAT", "ORDX_IMAGE",
        "ORDX_INFO", "ORDX_MODERN", "ORDX_SI", "ORDX_SOURCE", "ORDX_VIDEO"};
    static final String ORDX_CLASS = "com/dan/ordx/db/OrdxDb";
    static final String[] CTX_PACKAGES = {"CTX_CLS", "CTX_DDL", "CTX_DOC", "CTX_ENTITY", "CTX_OUTPUT", "CTX_QUERY",
        "CTX_REPORT", "CTX_THES"};

    private int passed;
    private int failed;
    private final ConnectionManager manager;
    private final ConnectionProfile dbaProfile;
    /** Wartezeit zwischen zwei Versuchen, einen noch angemeldeten Benutzer zu entfernen. */
    long retryMillis = 1000;
    private Connection dba;

    Phase34Check(ConnectionManager manager, ConnectionProfile dbaProfile) {
        this.manager = manager;
        this.dbaProfile = dbaProfile;
    }

    int getPassed() { return passed; }
    int getFailed() { return failed; }

    private boolean check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
        return ok;
    }

    private static void note(String what) {
        System.out.println("  --    " + what);
    }

    // ------------------------------------------------------------------ Start

    public static void main(String[] args) {
        int code;
        try {
            code = start(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            System.out.println();
            System.out.println("Abgebrochen: " + t);
            code = 2;
        }
        System.exit(code);
    }

    private static int start(String[] args) throws Exception {
        List<ConnectionProfile> all = new ProfileStore().list();
        ConnectionProfile profile = args.length > 0 ? find(all, args[0]) : dbaFor(all);
        if (profile == null) {
            System.out.println(args.length > 0 ? "Kein Verbindungsprofil „" + args[0] + "“."
                    : "Kein DBA-Profil gefunden. In Oracle_Developer eine Verbindung als SYSTEM (oder SYS mit Rolle SYSDBA)"
                    + " auf PDBORCL anlegen oder ihren Namen als Argument angeben.");
            return 1;
        }
        if (!mayWrite(profile)) {
            System.out.println("Abgelehnt: nichts geprüft, nichts geändert.");
            return 1;
        }
        char[] pw = askPassword(profile);
        if (pw == null || pw.length == 0) {
            System.out.println("Ohne Datenbank gibt es in diesem Lauf nichts zu prüfen.");
            return 1;
        }
        Phase34Check c = new Phase34Check(new ConnectionManager(), profile);
        try {
            c.run(pw);
        } finally {
            Arrays.fill(pw, '\0');
        }
        System.out.println();
        System.out.println(c.passed + " bestanden, " + c.failed + " fehlgeschlagen");
        return c.failed == 0 ? 0 : 1;
    }

    private static ConnectionProfile find(List<ConnectionProfile> all, String name) {
        for (ConnectionProfile p : all) {
            if (p.getName().equalsIgnoreCase(name.trim())) {
                return p;
            }
        }
        return null;
    }

    /** Das DBA-Profil auf der Datenbank von DB02, sonst das erste, das es zu irgendeinem Profil gibt. */
    static ConnectionProfile dbaFor(List<ConnectionProfile> all) {
        ConnectionProfile target = find(all, TARGET_PROFILE);
        ConnectionProfile dba = target == null ? null : GrantScript.dbaProfile(all, target);
        for (int i = 0; dba == null && i < all.size(); i++) {
            dba = GrantScript.dbaProfile(all, all.get(i));
        }
        return dba;
    }

    private static boolean mayWrite(ConnectionProfile p) {
        String text = "Der Prüflauf möchte in " + p.getName() + " (" + p.shortLabel() + ") schreiben:\n\n"
                + "Er legt drei Wegwerf-Benutzer an (" + String.join(", ", USERS) + "),\n"
                + "gibt jedem nur seine Rolle, probiert als dieser Benutzer Spatial, ORDX und Oracle Text aus\n"
                + "und entfernt am Ende alle drei wieder (DROP USER … CASCADE).\n"
                + "Gibt es sie schon (Rest eines abgebrochenen Laufs), werden sie vorher entfernt.\n"
                + "Andere Benutzer und die Rollen selbst bleiben unverändert.\n\n"
                + "Fortfahren?";
        if (System.console() != null) {
            String a = System.console().readLine("%s [j/N] ", text.replace("\n\n", "\n"));
            return a != null && a.trim().toLowerCase(Locale.ROOT).startsWith("j");
        }
        return JOptionPane.showConfirmDialog(null, text, "Phase 34: Rollen prüfen", JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private static char[] askPassword(ConnectionProfile p) {
        if (System.console() != null) {
            return System.console().readPassword("Passwort für %s (%s): ", p.getName(), p.shortLabel());
        }
        JPasswordField field = new JPasswordField(20);
        int ok = JOptionPane.showConfirmDialog(null, field, "Passwort für " + p.getName() + " (" + p.shortLabel() + ")",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        return ok == JOptionPane.OK_OPTION ? field.getPassword() : null;
    }

    // ------------------------------------------------------------------ Ablauf

    void run(char[] dbaPassword) throws Exception {
        OraSession session = manager.open(dbaProfile, dbaPassword.clone());
        dba = session.getConnection();
        System.out.println("Verbunden: " + session.describe());
        boolean cleanup = false;
        try {
            if (!check("Die Sitzung steht in einer PDB, nicht im CDB-Root: " + session.getContainerName(),
                    !"CDB$ROOT".equals(session.getContainerName()))) {
                return;
            }
            if (!rolesPresent()) {
                System.out.println();
                System.out.println("Erst db/rollen/10_rollen.sql als DBA ausführen (siehe db/rollen/LIESMICH.md).");
                return;
            }
            List<String> before = roleState();
            content();
            cleanup = true;
            dropUsers(false);
            spatial();
            multimedia();
            text();
            check("Die Rollen sind unverändert (" + before.size() + " Rechte)", before.equals(roleState()));
        } finally {
            if (cleanup) {
                System.out.println("Aufräumen");
                dropUsers(true);
            }
            manager.close(session);
        }
    }

    // ------------------------------------------------------------------ Rollen: Soll gegen Ist

    private static String in(String... names) {
        StringBuilder sb = new StringBuilder("(");
        for (String n : names) {
            sb.append(sb.length() > 1 ? ", " : "").append(Sql.lit(n));
        }
        return sb.append(')').toString();
    }

    private boolean rolesPresent() throws SQLException {
        System.out.println("Rollen");
        List<String> have = list(dba, "SELECT role FROM dba_roles WHERE role IN " + in(ROLES) + " ORDER BY role");
        return check("Alle drei Rollen sind da: " + have, have.size() == 3);
    }

    private List<String> privs(String role) throws SQLException {
        return list(dba, "SELECT privilege FROM dba_sys_privs WHERE grantee = " + Sql.lit(role) + " ORDER BY privilege");
    }

    private List<String> roleState() throws SQLException {
        return list(dba, "SELECT grantee || ' ' || privilege || ' ' || admin_option FROM dba_sys_privs WHERE grantee IN " + in(ROLES)
                + " UNION ALL SELECT grantee || ' ' || granted_role || ' ' || admin_option FROM dba_role_privs WHERE grantee IN "
                + in(ROLES) + " UNION ALL SELECT grantee || ' ' || privilege || ' ' || owner || '.' || table_name || ' ' || grantable"
                + " FROM dba_tab_privs WHERE grantee IN " + in(ROLES) + " ORDER BY 1");
    }

    private void content() throws SQLException {
        List<String> md = privs("DB_MDSYS");
        check("DB_MDSYS: genau CREATE SESSION, TABLE, SEQUENCE, TRIGGER: " + md,
                md.equals(Arrays.asList("CREATE SEQUENCE", "CREATE SESSION", "CREATE TABLE", "CREATE TRIGGER")));
        List<String> ord = privs("DB_ORDSYS");
        check("DB_ORDSYS: genau CREATE SESSION: " + ord, ord.equals(Arrays.asList("CREATE SESSION")));
        List<String> ctx = privs("DB_CTXSYS");
        check("DB_CTXSYS: genau CREATE JOB und CREATE SESSION: " + ctx, ctx.equals(Arrays.asList("CREATE JOB", "CREATE SESSION")));
        List<String> granted = list(dba, "SELECT grantee || ' ' || granted_role FROM dba_role_privs WHERE grantee IN " + in(ROLES)
                + " ORDER BY 1");
        check("Rollen in Rollen: nur CTXAPP in DB_CTXSYS: " + granted, granted.equals(Arrays.asList("DB_CTXSYS CTXAPP")));
        String passOn = one(dba, "SELECT (SELECT COUNT(*) FROM dba_sys_privs WHERE admin_option = 'YES' AND grantee IN " + in(ROLES)
                + ") + (SELECT COUNT(*) FROM dba_tab_privs WHERE grantable = 'YES' AND grantee IN " + in(ROLES) + ") FROM dual");
        check("Nichts davon ist weitergebbar", "0".equals(passOn));

        TreeSet<String> want = new TreeSet<String>(list(dba, "SELECT object_name FROM dba_objects WHERE owner = 'ORDX' AND ("
                + "(object_type = 'PACKAGE' AND object_name IN " + in(ORDX_PACKAGES) + ") OR (object_type = 'JAVA CLASS' AND object_name = "
                + Sql.lit(ORDX_CLASS) + ") OR (object_type = 'VIEW' AND object_name = 'ORDX_FORMATE'))"));
        TreeSet<String> have = new TreeSet<String>(list(dba,
                "SELECT table_name FROM dba_tab_privs WHERE owner = 'ORDX' AND grantee = 'DB_ORDSYS'"));
        if (want.isEmpty()) {
            note("ORDX ist hier nicht installiert: DB_ORDSYS enthält nur CREATE SESSION");
        }
        check("DB_ORDSYS: Rechte auf genau die " + want.size() + " öffentlichen Objekte von ORDX", want.equals(have));
        List<String> open = list(dba, "SELECT object_name FROM dba_objects o WHERE owner = 'CTXSYS' AND object_type = 'PACKAGE'"
                + " AND object_name IN " + in(CTX_PACKAGES) + " AND NOT EXISTS (SELECT 1 FROM dba_tab_privs t WHERE t.owner = o.owner"
                + " AND t.table_name = o.object_name AND t.privilege = 'EXECUTE' AND t.grantee IN ('PUBLIC', 'CTXAPP', 'DB_CTXSYS'))"
                + " ORDER BY 1");
        check("DB_CTXSYS: kein CTX-Paket bleibt ohne EXECUTE" + (open.isEmpty() ? "" : ": " + open), open.isEmpty());
    }

    // ------------------------------------------------------------------ Wegwerf-Benutzer

    private interface Step {
        void run() throws SQLException;
    }

    /** Zufälliges Passwort, 24 Zeichen, mit Groß- und Kleinbuchstaben, Ziffer und Unterstrich. */
    static char[] randomPassword() {
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
        SecureRandom rnd = new SecureRandom();
        char[] pw = new char[24];
        for (int i = 0; i < pw.length; i++) {
            pw[i] = letters.charAt(rnd.nextInt(letters.length()));
        }
        pw[0] = 'P';
        pw[1] = 'w';
        pw[2] = '7';
        pw[3] = '_';
        return pw;
    }

    private ConnectionProfile userProfile(String user) {
        ConnectionProfile p = new ConnectionProfile("p34-" + user);
        p.setName(user);
        p.setHost(dbaProfile.getHost());
        p.setPort(dbaProfile.getPort());
        p.setService(dbaProfile.getService());
        p.setSid(dbaProfile.isSid());
        p.setUser(user);
        p.setRole(ConnectionRole.DEFAULT);
        return p;
    }

    /** Legt den Benutzer mit Platz auf dem Standard-Tablespace an, gibt ihm nur die Rolle und meldet ihn an. */
    private OraSession newUser(String user, String role, char[] pw) throws SQLException {
        String ts = one(dba, "SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE'");
        if (ts == null || "SYSTEM".equals(ts) || "SYSAUX".equals(ts)) {
            ts = "USERS";
        }
        exec(dba, "CREATE USER " + user + " IDENTIFIED BY \"" + new String(pw) + "\" DEFAULT TABLESPACE " + Sql.name(ts)
                + " QUOTA 100M ON " + Sql.name(ts));
        exec(dba, "GRANT " + role + " TO " + user);
        String direct = one(dba, "SELECT COUNT(*) FROM dba_sys_privs WHERE grantee = " + Sql.lit(user));
        OraSession s;
        try {
            s = manager.open(userProfile(user), pw.clone());
        } catch (SQLException ex) {
            check(user + " meldet sich nur mit " + role + " an: " + line(ex), false);
            return null;
        }
        List<String> roles = list(s.getConnection(), "SELECT role FROM session_roles ORDER BY role");
        check(user + " meldet sich nur mit " + role + " an (kein Recht direkt), aktiv: " + roles, "0".equals(direct) && roles.contains(role));
        return s;
    }

    /** Ein Schritt, der mit der Rolle allein gehen soll; scheitert er, die Gegenprobe mit dem Recht direkt. */
    private boolean withRole(String what, String user, Step step, String... directGrants) {
        try {
            step.run();
            return check(what, true);
        } catch (SQLException ex) {
            check(what + ": " + line(ex), false);
        }
        String rights = String.join(", ", directGrants);
        try {
            for (String g : directGrants) {
                exec(dba, "GRANT " + g + " TO " + user);
            }
            step.run();
            note("Mit " + rights + " direkt geht es – die Rolle allein reicht hier nicht");
            return true;
        } catch (SQLException ex) {
            note("Auch mit " + rights + " direkt nicht: " + line(ex));
            return false;
        }
    }

    // ------------------------------------------------------------------ MDSYS

    private void spatial() throws SQLException {
        System.out.println("DB_MDSYS: Oracle Spatial");
        char[] pw = randomPassword();
        OraSession s = newUser(MD, "DB_MDSYS", pw);
        if (s == null) {
            return;
        }
        final Connection c = s.getConnection();
        try {
            boolean table = withRole("Tabelle mit SDO_GEOMETRY und Sequence anlegen", MD, () -> {
                quiet(c, "DROP TABLE p34_ort PURGE");
                quiet(c, "DROP SEQUENCE p34_ort_seq");
                exec(c, "CREATE TABLE p34_ort (id NUMBER PRIMARY KEY, name VARCHAR2(60 CHAR), geom MDSYS.SDO_GEOMETRY)");
                exec(c, "CREATE SEQUENCE p34_ort_seq");
            }, "CREATE TABLE", "CREATE SEQUENCE");
            if (table) {
                exec(c, "INSERT INTO user_sdo_geom_metadata (table_name, column_name, diminfo, srid) VALUES ('P34_ORT', 'GEOM',"
                        + " MDSYS.SDO_DIM_ARRAY(MDSYS.SDO_DIM_ELEMENT('LON', -180, 180, 0.05), MDSYS.SDO_DIM_ELEMENT('LAT', -90, 90, 0.05)), 8307)");
                insertPlace(c, "Timmendorfer Strand", "10.78", "53.99");
                insertPlace(c, "Westerhever", "8.64", "54.37");
                c.commit();
                withRole("Räumlicher Index", MD, () -> {
                    quiet(c, "DROP INDEX p34_ort_sx FORCE");
                    exec(c, "CREATE INDEX p34_ort_sx ON p34_ort (geom) INDEXTYPE IS MDSYS.SPATIAL_INDEX_V2");
                }, "CREATE TABLE", "CREATE SEQUENCE");
                String near = answer(c, "SELECT MAX(name) || ' ' || COUNT(*) FROM p34_ort WHERE SDO_WITHIN_DISTANCE(geom,"
                        + " MDSYS.SDO_GEOMETRY(2001, 8307, MDSYS.SDO_POINT_TYPE(10.8, 54, NULL), NULL, NULL), 'distance=20 unit=KM') = 'TRUE'");
                check("Suche über den Index, 20 km um 10,8° O 54° N: " + near, "Timmendorfer Strand 1".equals(near));
            }
            withRole("GeoRaster für das Schema einschalten", MD,
                    () -> exec(c, "BEGIN MDSYS.SDO_GEOR_ADMIN.enableGeoRaster; END;"), "CREATE TRIGGER");
            String on = answer(c, "SELECT MDSYS.SDO_GEOR_ADMIN.isGeoRasterEnabled FROM dual");
            check("GeoRaster ist eingeschaltet: " + on, on != null && on.toUpperCase(Locale.ROOT).startsWith("TRUE"));
            quiet(c, "BEGIN MDSYS.SDO_GEOR_ADMIN.disableGeoRaster; END;");
            quiet(c, "DROP TABLE p34_ort PURGE");
            quiet(c, "DELETE FROM user_sdo_geom_metadata WHERE table_name = 'P34_ORT'");
            c.commit();
        } finally {
            manager.close(s);
        }
        exec(dba, "REVOKE DB_MDSYS FROM " + MD);
        try {
            manager.close(manager.open(userProfile(MD), pw.clone()));
            check("Ohne die Rolle keine Anmeldung mehr", false);
        } catch (SQLException ex) {
            check("Ohne die Rolle keine Anmeldung mehr: " + line(ex), String.valueOf(ex.getMessage()).contains("ORA-01045"));
        }
    }

    private static void insertPlace(Connection c, String name, String lon, String lat) throws SQLException {
        exec(c, "INSERT INTO p34_ort (id, name, geom) VALUES (p34_ort_seq.NEXTVAL, " + Sql.lit(name)
                + ", MDSYS.SDO_GEOMETRY(2001, 8307, MDSYS.SDO_POINT_TYPE(" + lon + ", " + lat + ", NULL), NULL, NULL))");
    }

    // ------------------------------------------------------------------ ORDSYS

    private void multimedia() throws Exception {
        System.out.println("DB_ORDSYS: Oracle Multimedia und ORDX");
        OraSession s = newUser(ORD, "DB_ORDSYS", randomPassword());
        if (s == null) {
            return;
        }
        final Connection c = s.getConnection();
        try {
            String types = answer(c, "SELECT COUNT(*) FROM all_types WHERE owner = 'ORDSYS' AND type_name IN"
                    + " ('ORDIMAGE', 'ORDAUDIO', 'ORDVIDEO', 'ORDDOC')");
            check("Die vier Medientypen von ORDSYS sind sichtbar: " + types, "4".equals(types));
            if ("0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = 'ORDX'"))) {
                note("ORDX ist hier nicht installiert: Paket und Engine nicht geprüft");
                return;
            }
            final String[] got = new String[2];
            withRole("Paket ORDX_INFO aufrufen", ORD, () -> got[0] = one(c, "SELECT ordx.ordx_info.version FROM dual"),
                    "EXECUTE ON ordx.ordx_info");
            note("ORDX " + got[0]);
            withRole("Ansicht ORDX_FORMATE lesen", ORD, () -> one(c, "SELECT COUNT(*) FROM ordx.ordx_formate"),
                    "SELECT ON ordx.ordx_formate");
            withRole("ORDImage über ORDX_IMAGE anlegen", ORD,
                    () -> exec(c, "DECLARE l_bild ORDSYS.ORDImage; BEGIN l_bild := ordx.ordx_image.init; END;"),
                    "EXECUTE ON ordx.ordx_image");
            // die Pakete laufen mit den Rechten des Aufrufers: die OJVM sucht die Java-Klasse mit seinen Rechten
            final String png = hexPng();
            withRole("Java-Engine: ein PNG erkennen (Klasse OrdxDb über die Rolle)", ORD, () -> {
                got[1] = one(c, "SELECT ordx.ordx_format.erkennen(TO_BLOB(HEXTORAW('" + png + "')), 'probe.png') FROM dual");
                if (got[1] == null || !got[1].contains("\"format\":\"PNG") || got[1].contains("\"FEHLER\"")) {
                    throw new SQLException("Antwort: " + got[1]);
                }
            }, "EXECUTE ON ordx.ordx_format", "EXECUTE ON ordx.\"" + ORDX_CLASS + "\"");
        } finally {
            manager.close(s);
        }
    }

    private static String hexPng() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB), "png", out);
        StringBuilder sb = new StringBuilder();
        for (byte b : out.toByteArray()) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ CTXSYS

    private void text() throws SQLException {
        System.out.println("DB_CTXSYS: Oracle Text");
        OraSession s = newUser(CTX, "DB_CTXSYS", randomPassword());
        if (s == null) {
            return;
        }
        final Connection c = s.getConnection();
        try {
            String all = one(dba, "SELECT COUNT(*) FROM dba_objects WHERE owner = 'CTXSYS' AND object_type = 'PACKAGE' AND object_name IN "
                    + in(CTX_PACKAGES));
            String seen = answer(c, "SELECT COUNT(*) FROM all_objects WHERE owner = 'CTXSYS' AND object_type = 'PACKAGE' AND object_name IN "
                    + in(CTX_PACKAGES));
            check("Alle CTX-Pakete aufrufbar: " + seen + " von " + all, all != null && all.equals(seen));
            boolean lexer = withRole("Präferenz mit CTX_DDL anlegen", CTX, () -> {
                quiet(c, "BEGIN ctxsys.ctx_ddl.drop_preference('P34_LEXER'); END;");
                exec(c, "BEGIN ctxsys.ctx_ddl.create_preference('P34_LEXER', 'BASIC_LEXER');"
                        + " ctxsys.ctx_ddl.set_attribute('P34_LEXER', 'MIXED_CASE', 'NO'); END;");
            }, "EXECUTE ON ctxsys.ctx_ddl");
            if (!lexer) {
                return;
            }
            // allgemeine Projektrechte vergibt der Wizard direkt; hier braucht es eine Tabelle und eine Prozedur
            exec(dba, "GRANT CREATE TABLE, CREATE PROCEDURE TO " + CTX);
            exec(c, "CREATE TABLE p34_text (id NUMBER PRIMARY KEY, inhalt VARCHAR2(400 CHAR))");
            exec(c, "INSERT INTO p34_text VALUES (1, 'Der Leuchtturm steht seit 1906 auf der Warft')");
            c.commit();
            boolean index = withRole("Text-Index mit SYNC EVERY (braucht CREATE JOB)", CTX, () -> {
                quiet(c, "DROP INDEX p34_text_ix FORCE");
                exec(c, "CREATE INDEX p34_text_ix ON p34_text (inhalt) INDEXTYPE IS CTXSYS.CONTEXT"
                        + " PARAMETERS ('LEXER P34_LEXER SYNC (EVERY \"FREQ=DAILY;INTERVAL=1\")')");
            }, "CREATE JOB");
            if (!index) {
                return;
            }
            exec(c, "INSERT INTO p34_text VALUES (2, 'Nebel über der Hallig, der Leuchtturm bleibt unsichtbar')");
            c.commit();
            withRole("Index mit CTX_DDL.SYNC_INDEX auffrischen", CTX,
                    () -> exec(c, "BEGIN ctxsys.ctx_ddl.sync_index('P34_TEXT_IX'); END;"), "EXECUTE ON ctxsys.ctx_ddl");
            String hits = answer(c, "SELECT COUNT(*) FROM p34_text WHERE CONTAINS(inhalt, 'leuchtturm', 1) > 0");
            check("CONTAINS findet beide Zeilen: " + hits, "2".equals(hits));
            ownProcedure(c);
            quiet(c, "DROP INDEX p34_text_ix FORCE");
        } finally {
            manager.close(s);
        }
    }

    /** Eine Prozedur mit Definer-Rechten sieht die Rechte aus der Rolle nicht, direkt vergebene schon. */
    private void ownProcedure(Connection c) throws SQLException {
        if (!"0".equals(one(dba, "SELECT COUNT(*) FROM dba_tab_privs WHERE grantee = " + Sql.lit(CTX)
                + " AND owner = 'CTXSYS' AND table_name = 'CTX_DDL'"))) {
            note("CTX_DDL ist aus einer Gegenprobe schon direkt vergeben: eigene Prozedur nicht geprüft");
            return;
        }
        exec(c, "CREATE OR REPLACE PROCEDURE p34_sync AS BEGIN ctxsys.ctx_ddl.sync_index('P34_TEXT_IX'); END;");
        String status = "SELECT status FROM user_objects WHERE object_name = 'P34_SYNC'";
        String error = answer(c, "SELECT MIN(text) KEEP (DENSE_RANK FIRST ORDER BY sequence) FROM user_errors WHERE name = 'P34_SYNC'");
        check("In einer eigenen Prozedur gilt die Rolle nicht, wie von Oracle vorgesehen: " + error, "INVALID".equals(answer(c, status)));
        exec(dba, "GRANT EXECUTE ON ctxsys.ctx_ddl TO " + CTX);
        exec(c, "ALTER PROCEDURE p34_sync COMPILE");
        boolean valid = "VALID".equals(answer(c, status));
        if (valid) {
            exec(c, "BEGIN p34_sync; END;");
        }
        check("Mit EXECUTE direkt übersetzt und läuft sie", valid);
    }

    // ------------------------------------------------------------------ Aufräumen

    /** Entfernt die Wegwerf-Benutzer; am Ende des Laufs ({@code report}) mit Prüfung, vorher still. */
    private void dropUsers(boolean report) throws SQLException {
        for (OraSession s : manager.getSessions()) {
            if (Arrays.asList(USERS).contains(s.getProfile().getUser())) {
                manager.close(s);
            }
        }
        for (String u : USERS) {
            if ("0".equals(one(dba, "SELECT COUNT(*) FROM dba_users WHERE username = " + Sql.lit(u)))) {
                continue;
            }
            if (!report) {
                note(u + " ist von einem abgebrochenen Lauf übrig und wird entfernt");
            }
            SQLException last = null;
            for (int i = 0; i < 15; i++) {
                try {
                    exec(dba, "DROP USER " + u + " CASCADE");
                    last = null;
                    break;
                } catch (SQLException ex) {
                    last = ex;
                    // ORA-01940: Oracle räumt die eben geschlossene Sitzung noch ab
                    if (!String.valueOf(ex.getMessage()).contains("ORA-01940")) {
                        break;
                    }
                    try {
                        Thread.sleep(retryMillis);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (last != null) {
                System.out.println("  --    Von Hand entfernen: DROP USER " + u + " CASCADE;  (" + line(last) + ")");
            }
        }
        if (report) {
            List<String> left = list(dba, "SELECT username FROM dba_users WHERE username IN " + in(USERS) + " ORDER BY username");
            check("Kein Wegwerf-Benutzer ist übrig" + (left.isEmpty() ? "" : ": " + left), left.isEmpty());
            String meta = answer(dba, "SELECT COUNT(*) FROM mdsys.sdo_geom_metadata_table WHERE sdo_owner IN " + in(USERS));
            check("Keine Spatial-Metadaten übrig: " + meta, "0".equals(meta));
        }
    }

    // ------------------------------------------------------------------ JDBC

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.setEscapeProcessing(false);
            st.execute(sql);
        }
    }

    /** Für Reste, die es vielleicht nicht gibt. */
    private static void quiet(Connection c, String sql) {
        try {
            exec(c, sql);
        } catch (SQLException ignore) {
            // nichts da, nichts zu tun
        }
    }

    private static List<String> list(Connection c, String sql) throws SQLException {
        List<String> out = new ArrayList<String>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    private static String one(Connection c, String sql) throws SQLException {
        List<String> l = list(c, sql);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Wie {@link #one}, der Fehler als Antwort – für Prüfungen, die ihn anzeigen. */
    private static String answer(Connection c, String sql) {
        try {
            return one(c, sql);
        } catch (SQLException ex) {
            return line(ex);
        }
    }

    private static String line(SQLException ex) {
        return ConnectionManager.describeError(ex);
    }
}
