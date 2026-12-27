package com.dan.oradev.user;

import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Was die Datenbank über einen vorhandenen Benutzer weiß: Status, Ablauf, Speicherplatz, Rechte. Nur gelesen. */
final class UserFacts {

    String container = "";
    /** Wer liest, also wer angemeldet ist. */
    String reader = "";
    String status = "";
    /** {@code TT.MM.JJJJ}; {@code null}: kein Ablauf. */
    String expiry;
    /** Oracle-Profil; {@code null}, wenn der Benutzer selbst liest (USER_USERS nennt es nicht). */
    String profile;
    String tablespace = "";
    String temp = "";
    String created = "";
    /** Letzte Anmeldung; {@code null}: nie oder nicht bekannt. */
    String lastLogin;
    /** Von Oracle mitgeliefert oder im CDB-Root angelegt: tabu. */
    boolean foreign;
    final List<String> quotas = new ArrayList<String>();
    final List<String> roles = new ArrayList<String>();
    final List<String> direct = new ArrayList<String>();
    final List<String> objects = new ArrayList<String>();

    private UserFacts() { }

    /**
     * Liest einen Benutzer.
     *
     * @param dba über die DBA-Sichten; sonst liest der angemeldete Benutzer sich selbst
     * @return {@code null}, wenn es ihn nicht gibt
     */
    static UserFacts read(Connection con, String user, boolean dba) throws SQLException {
        UserFacts f = new UserFacts();
        String[] me = UserCatalog.rows(con, "SELECT SYS_CONTEXT('USERENV', 'CON_NAME'), SYS_CONTEXT('USERENV', 'SESSION_USER') FROM dual", 2).get(0);
        f.container = me[0] == null ? "" : me[0];
        f.reader = me[1] == null ? "" : me[1];
        String who = Sql.lit(user);
        List<String[]> rows = UserCatalog.rows(con, "SELECT account_status, TO_CHAR(expiry_date, 'DD.MM.YYYY'), " + (dba ? "profile" : "NULL")
                + ", default_tablespace, temporary_tablespace, oracle_maintained, common, TO_CHAR(created, 'DD.MM.YYYY'), "
                + (dba ? "TO_CHAR(last_login, 'DD.MM.YYYY HH24:MI')" : "NULL") + " FROM " + (dba ? "dba_users" : "user_users")
                + " WHERE username = " + who, 9);
        if (rows.isEmpty()) {
            return null;
        }
        String[] r = rows.get(0);
        f.status = r[0];
        f.expiry = r[1];
        f.profile = r[2];
        f.tablespace = r[3];
        f.temp = r[4];
        f.foreign = !"N".equals(r[5]) || "YES".equals(r[6]);
        f.created = r[7];
        f.lastLogin = r[8];
        for (String[] q : UserCatalog.rows(con, "SELECT tablespace_name, max_bytes FROM " + (dba ? "dba_ts_quotas WHERE username = " + who
                : "user_ts_quotas") + " ORDER BY tablespace_name", 2)) {
            long max = Long.parseLong(q[1]);
            f.quotas.add(q[0] + " " + (max < 0 ? "unbegrenzt" : ReportBuilder.count(max / 1048576) + " MB"));
        }
        for (String[] x : UserCatalog.rows(con, "SELECT granted_role FROM " + (dba ? "dba_role_privs WHERE grantee = " : "user_role_privs WHERE username = ")
                + who + " ORDER BY granted_role", 1)) {
            f.roles.add(x[0]);
        }
        for (String[] x : UserCatalog.rows(con, "SELECT privilege FROM " + (dba ? "dba_sys_privs WHERE grantee = " : "user_sys_privs WHERE username = ")
                + who + " ORDER BY privilege", 1)) {
            f.direct.add(x[0]);
        }
        for (String[] x : UserCatalog.rows(con, "SELECT privilege, COUNT(*) FROM " + (dba ? "dba_tab_privs WHERE grantee = " + who : "user_tab_privs_recd")
                + " GROUP BY privilege ORDER BY privilege", 2)) {
            f.objects.add(x[1] + " × " + x[0]);
        }
        return f;
    }

    boolean isLocked() {
        return status != null && status.contains("LOCKED");
    }

    /** Der Status zum Lesen. */
    String statusText() {
        if (isLocked()) {
            return status.contains("TIMED") ? "nach Fehlversuchen gesperrt" : "gesperrt";
        }
        return status != null && status.contains("GRACE") ? "Passwort abgelaufen, Schonfrist bis " + expiry
                : status != null && status.contains("EXPIRED") ? "Passwort abgelaufen" : "offen";
    }

    /** Abschnitte „Speicherplatz“ und „Rechte“ für das Blatt. */
    void describe(AccessSheet s) {
        s.section("Speicherplatz").row("Tablespace", tablespace).row("Quota", direct.contains("UNLIMITED TABLESPACE") ? "unbegrenzt in allen Tablespaces"
                : quotas.isEmpty() ? "keine" : String.join(", ", quotas)).row("Temporär", temp);
        AccessSheet.Section r = s.section("Rechte").row("Rollen", roles.isEmpty() ? "keine" : String.join(", ", roles))
                .row("Direkt", direct.isEmpty() ? "keine" : String.join(", ", direct));
        if (!objects.isEmpty()) {
            r.row("Objektrechte", String.join(", ", objects));
        }
    }
}
