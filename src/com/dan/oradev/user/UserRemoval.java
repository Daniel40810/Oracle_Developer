package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Entfernt einen Benutzer mit allem, was ihm gehört, und räumt hinter ihm auf: eigener Tablespace, Directory,
 * Verbindungen, Blätter mit den Zugangsdaten. Vorher zeigt {@link Preview}, was verschwindet und wer davon abhängt.
 */
public final class UserRemoval extends StepRun {

    /** Eine offene Sitzung des Benutzers. */
    static final class Session {
        final String id;
        final String text;

        Session(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    /** Etwas, das nur dieser Benutzer benutzt und mit weg kann. */
    static final class Extra {
        final boolean tablespace;
        final String name;
        final String text;
        /** Trägt es den Namen des Benutzers? Dann stammt es wahrscheinlich von ihm. */
        final boolean own;

        Extra(boolean tablespace, String name, String text, boolean own) {
            this.tablespace = tablespace;
            this.name = name;
            this.text = text;
            this.own = own;
        }
    }

    /** Was über den Benutzer zu wissen ist, bevor er geht. Nur gelesen. */
    static final class Preview {
        final String user;
        UserFacts facts;
        /** Warum er nicht entfernt werden darf; {@code null}: Er darf. */
        String refusal;
        int objects;
        String kinds = "";
        double megabytes;
        final List<Session> sessions = new ArrayList<Session>();
        final List<String> dependents = new ArrayList<String>();
        final List<Extra> extras = new ArrayList<Extra>();

        Preview(String user) {
            this.user = user;
        }
    }

    // ------------------------------------------------------------------ Lesen

    static Preview preview(Connection con, String user) throws SQLException {
        Preview p = new Preview(user);
        p.facts = UserFacts.read(con, user, true);
        if (p.facts == null) {
            p.refusal = "Einen Benutzer " + user + " gibt es in dieser Datenbank nicht.";
            return p;
        }
        if (p.facts.foreign) {
            p.refusal = user + " gehört zu Oracle oder zum CDB-Root und bleibt.";
            return p;
        }
        if (user.equals(p.facts.reader)) {
            p.refusal = "Als " + user + " bist du selbst angemeldet. Bitte mit einem anderen DBA.";
            return p;
        }
        String who = Sql.lit(user);
        List<String> kinds = new ArrayList<String>();
        for (String[] r : UserCatalog.rows(con, "SELECT object_type, COUNT(*) FROM dba_objects WHERE owner = " + who
                + " GROUP BY object_type ORDER BY COUNT(*) DESC, object_type", 2)) {
            p.objects += Integer.parseInt(r[1]);
            kinds.add(r[1] + " " + r[0]);
        }
        p.kinds = String.join(", ", kinds);
        String mb = UserCatalog.rows(con, "SELECT ROUND(NVL(SUM(bytes), 0) / 1048576, 1) FROM dba_segments WHERE owner = " + who, 1).get(0)[0];
        p.megabytes = Double.parseDouble(mb);
        p.sessions.addAll(sessions(con, user));
        for (String[] r : UserCatalog.rows(con, "SELECT owner, COUNT(DISTINCT type || ' ' || name) FROM dba_dependencies WHERE referenced_owner = " + who
                + " AND owner <> " + who + " GROUP BY owner ORDER BY owner", 2)) {
            p.dependents.add("PUBLIC".equals(r[0]) ? "öffentliche Synonyme (" + r[1] + ")" : r[0] + " (" + r[1] + ("1".equals(r[1]) ? " Objekt)" : " Objekte)"));
        }
        for (String[] r : UserCatalog.rows(con, "SELECT owner || '.' || table_name FROM dba_constraints WHERE constraint_type = 'R' AND r_owner = " + who
                + " AND owner <> " + who + " ORDER BY 1", 1)) {
            p.dependents.add("Fremdschlüssel in " + r[0]);
        }
        // Tablespaces, in denen nur er etwas hat: keine Segmente, Quotas oder Standard-Zuordnungen anderer
        for (String[] r : UserCatalog.rows(con, "SELECT t.tablespace_name, (SELECT ROUND(SUM(f.bytes) / 1048576) FROM dba_data_files f"
                + " WHERE f.tablespace_name = t.tablespace_name) FROM dba_tablespaces t WHERE t.contents = 'PERMANENT'"
                + " AND t.tablespace_name NOT IN ('SYSTEM', 'SYSAUX')"
                + " AND t.tablespace_name NOT IN (SELECT property_value FROM database_properties WHERE property_name = 'DEFAULT_PERMANENT_TABLESPACE')"
                + " AND (t.tablespace_name = " + Sql.lit(p.facts.tablespace) + " OR t.tablespace_name IN (SELECT s.tablespace_name FROM dba_segments s"
                + " WHERE s.owner = " + who + "))"
                + " AND NOT EXISTS (SELECT 1 FROM dba_segments s WHERE s.tablespace_name = t.tablespace_name AND s.owner <> " + who + ")"
                + " AND NOT EXISTS (SELECT 1 FROM dba_users u WHERE u.default_tablespace = t.tablespace_name AND u.username <> " + who + ")"
                + " AND NOT EXISTS (SELECT 1 FROM dba_ts_quotas q WHERE q.tablespace_name = t.tablespace_name AND q.username <> " + who + ")"
                + " ORDER BY t.tablespace_name", 2)) {
            p.extras.add(new Extra(true, r[0], "Tablespace " + r[0] + " samt Datendatei" + (r[1] == null ? "" : ", " + ReportBuilder.count(Long.parseLong(r[1])) + " MB"),
                    r[0].startsWith(user + "_")));
        }
        // Directories, auf die sonst niemand ein Recht hat; wer eins anlegt, bekommt seine Rechte von selbst
        for (String[] r : UserCatalog.rows(con, "SELECT d.directory_name, d.directory_path FROM dba_directories d WHERE EXISTS (SELECT 1 FROM dba_tab_privs g"
                + " WHERE g.table_name = d.directory_name AND g.type = 'DIRECTORY' AND g.grantee = " + who + ")"
                + " AND NOT EXISTS (SELECT 1 FROM dba_tab_privs g WHERE g.table_name = d.directory_name AND g.type = 'DIRECTORY'"
                + " AND g.grantee NOT IN (" + who + ", 'SYS', 'SYSTEM', " + Sql.lit(p.facts.reader) + ")) ORDER BY d.directory_name", 2)) {
            p.extras.add(new Extra(false, r[0], "Directory " + r[0] + " – der Ordner " + r[1] + " bleibt mit seinen Dateien", r[0].startsWith(user + "_")));
        }
        return p;
    }

    private static List<Session> sessions(Connection con, String user) throws SQLException {
        List<Session> out = new ArrayList<Session>();
        for (String[] r : UserCatalog.rows(con, "SELECT sid || ',' || serial#, sid, program, osuser, machine, status, TO_CHAR(logon_time, 'DD.MM. HH24:MI')"
                + " FROM v$session WHERE type = 'USER' AND username = " + Sql.lit(user) + " AND status <> 'KILLED' ORDER BY logon_time", 7)) {
            out.add(new Session(r[0], "Sitzung " + r[1] + ": " + (r[2] == null ? "unbekanntes Programm" : r[2]) + ", " + r[3] + " auf " + r[4]
                    + ", seit " + r[6] + ("ACTIVE".equals(r[5]) ? ", arbeitet gerade" : "")));
        }
        return out;
    }

    // ------------------------------------------------------------------ Lauf

    /** Was außer dem Benutzer weg soll. */
    static final class Choice {
        boolean killSessions;
        final List<Extra> extras = new ArrayList<Extra>();
        /** Verbindungen mit diesem Benutzer: Offene werden immer getrennt. */
        final List<ConnectionProfile> open = new ArrayList<ConnectionProfile>();
        final List<ConnectionProfile> connections = new ArrayList<ConnectionProfile>();
        final List<File> sheets = new ArrayList<File>();
    }

    /** Pause zwischen zwei Versuchen, solange Oracle eine Sitzung noch abräumt. */
    static int waitMs = 1000;
    private static final int TRIES = 12;

    private final Preview preview;
    private final Choice choice;
    private final UserWizard.Host host;
    private volatile boolean removed;

    UserRemoval(Preview preview, Choice choice, UserWizard.Host host) {
        this.preview = preview;
        this.choice = choice;
        this.host = host;
        build();
    }

    public String getUser() { return preview.user; }
    /** Ist der Benutzer schon weg? Dann bleibt nur noch das Aufräumen. */
    public boolean isRemoved() { return removed; }

    @Override
    List<char[]> secrets() {
        return Collections.emptyList();
    }

    private void build() {
        final String user = preview.user;
        for (ConnectionProfile p : choice.open) {
            add("Verbindung „" + p.getName() + "“ trennen", false, () -> {
                host.disconnect(p);
                return null;
            });
        }
        add("Offene Sitzungen", false, () -> {
            List<Session> l = sessions(con, user);
            if (l.isEmpty()) {
                return "keine";
            }
            int killed = 0;
            for (int i = 0; i < TRIES && !l.isEmpty(); i++) {
                if (choice.killSessions) {
                    for (Session s : l) {
                        killed += kill(s) ? 1 : 0;
                    }
                }
                // eine eben getrennte Verbindung braucht einen Moment, bis Oracle sie abgeräumt hat
                if (choice.killSessions || !choice.open.isEmpty()) {
                    Thread.sleep(waitMs);
                    l = sessions(con, user);
                } else {
                    break;
                }
            }
            if (!l.isEmpty()) {
                throw new SQLException((l.size() == 1 ? "Eine Sitzung ist" : l.size() + " Sitzungen sind") + " noch offen – " + l.get(0).text
                        + ". Dort abmelden und nochmal versuchen, oder zurück und „Offene Sitzungen beenden“ ankreuzen.");
            }
            return killed == 0 ? "keine mehr" : killed + " beendet";
        });
        add("Benutzer " + user + (preview.objects == 0 ? "" : " mit " + ReportBuilder.count(preview.objects) + (preview.objects == 1 ? " Objekt" : " Objekten")),
                false, () -> {
            String sql = "DROP USER " + GrantScript.ident(user) + " CASCADE";
            for (int i = 1; ; i++) {
                try {
                    exec(sql);
                    break;
                } catch (SQLException ex) {
                    // ORA-01940: angemeldet; eine beendete Sitzung kann noch einen Moment zählen
                    if (i >= TRIES || !String.valueOf(ex.getMessage()).contains("ORA-01940")) {
                        throw ex;
                    }
                    Thread.sleep(waitMs);
                }
            }
            removed = true;
            return "entfernt";
        });
        for (Extra x : choice.extras) {
            if (x.tablespace) {
                add("Tablespace " + x.name, true, () -> {
                    String n = UserCatalog.rows(con, "SELECT COUNT(*) FROM dba_segments WHERE tablespace_name = " + Sql.lit(x.name), 1).get(0)[0];
                    if (!"0".equals(n)) {
                        throw new SQLException("Darin liegen noch " + n + " Segmente anderer. Der Tablespace bleibt besser.");
                    }
                    exec("DROP TABLESPACE " + GrantScript.ident(x.name) + " INCLUDING CONTENTS AND DATAFILES");
                    return "samt Datendatei entfernt";
                });
            } else {
                add("Directory " + x.name, true, () -> {
                    exec("DROP DIRECTORY " + GrantScript.ident(x.name));
                    return "entfernt, der Ordner bleibt";
                });
            }
        }
        for (ConnectionProfile p : choice.connections) {
            add("Verbindung „" + p.getName() + "“", true, () -> {
                host.removeConnection(p);
                return "samt Passwort aus dem Programm entfernt";
            });
        }
        for (File f : choice.sheets) {
            add(f.getName(), true, () -> {
                if (f.exists() && !f.delete()) {
                    throw new IOException("Die Datei lässt sich nicht löschen. Ist das PDF noch geöffnet?");
                }
                return "gelöscht";
            });
        }
    }

    /** Beendet eine Sitzung; {@code false}, wenn sie schon weg oder zum Beenden vorgemerkt ist. */
    private boolean kill(Session s) throws SQLException {
        try {
            exec("ALTER SYSTEM KILL SESSION '" + s.id + "' IMMEDIATE");
            return true;
        } catch (SQLException ex) {
            String m = String.valueOf(ex.getMessage());
            if (m.contains("ORA-00030") || m.contains("ORA-00031")) {
                return false;
            }
            throw ex;
        }
    }
}
