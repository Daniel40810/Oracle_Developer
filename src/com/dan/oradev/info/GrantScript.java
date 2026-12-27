package com.dan.oradev.info;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.report.ReportBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.dan.oradev.info.InfoReader.v;

/**
 * GRANT-Skript für fehlende Rechte eines Schemas: welche Rechte zur Wahl stehen (mit Zustand und Vorbelegung) und
 * der Text des Skripts. Vergeben wird direkt an den Benutzer – Rechte aus Rollen gelten in Packages und Prozeduren
 * (Definer-Rechte) nicht. Ausgeführt wird hier nichts: Das Skript geht ins Worksheet.
 */
public final class GrantScript {

    /** Gruppen der Liste im Dialog, in dieser Reihenfolge. */
    public enum Group {
        PROJECT("Projektrechte"), SPACE("Platz"), TEXT("Oracle Text"), DIRECTORY("Directories"),
        TOOL("Für Oracle_Developer (angemeldeter Benutzer)");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Ein Recht zur Wahl. */
    public static final class Item {
        private final Group group;
        private final String label;
        private final String status;
        private final boolean present;
        private final boolean preselected;
        private final String sql;
        private final String comment;

        Item(Group group, String label, String status, boolean present, boolean preselected, String sql, String comment) {
            this.group = group;
            this.label = label;
            this.status = status;
            this.present = present;
            this.preselected = preselected && !present;
            this.sql = sql;
            this.comment = comment;
        }

        public Group getGroup() { return group; }
        public String getLabel() { return label; }
        /** Zustand für Menschen, z. B. „vorhanden (direkt)“, „über Rolle – in Packages nicht wirksam“, „fehlt“. */
        public String getStatus() { return status; }
        /** Schon direkt vorhanden – nicht wählbar. */
        public boolean isPresent() { return present; }
        /** Fehlt und wird gebraucht – im Dialog vorbelegt. */
        public boolean isPreselected() { return preselected; }
        public String getSql() { return sql; }
        public String getComment() { return comment; }
    }

    /** Projektrechte in der Reihenfolge der Liste; Kommentar im Skript. */
    public static final String[][] PROJECT = {
        {"CREATE SESSION", "anmelden"}, {"CREATE TABLE", "Tabellen anlegen"}, {"CREATE VIEW", "Views anlegen"},
        {"CREATE SEQUENCE", "Sequenzen anlegen"}, {"CREATE TRIGGER", "Trigger anlegen"},
        {"CREATE PROCEDURE", "Packages, Prozeduren, Funktionen"}, {"CREATE TYPE", "Objekttypen"},
        {"CREATE MATERIALIZED VIEW", "Materialized Views"}, {"CREATE SYNONYM", "Synonyme"},
        {"CREATE JOB", "Scheduler-Jobs"}, {"CREATE DATABASE LINK", "Datenbank-Links"}
    };

    private final String grantee;
    private final String reader;
    private final String container;
    private final String connection;
    private final List<Item> items = new ArrayList<Item>();
    private final List<String> powerfulDirect = new ArrayList<String>();
    private final List<String> powerfulViaRole = new ArrayList<String>();
    private final List<String> granteeRoles = new ArrayList<String>();
    private final List<String> systemQuota = new ArrayList<String>();
    private boolean rightsKnown;

    private GrantScript(String grantee, String reader, String container, String connection) {
        this.grantee = grantee;
        this.reader = reader;
        this.container = container;
        this.connection = connection;
    }

    public String getGrantee() { return grantee; }
    public String getReader() { return reader; }
    public String getContainer() { return container; }
    public List<Item> getItems() { return Collections.unmodifiableList(items); }
    /** Ob die Systemrechte des Schemas lesbar waren (fremdes Schema: DBA_SYS_PRIVS). */
    public boolean isRightsKnown() { return rightsKnown; }
    /** Ob es weitreichende Rechte oder Quota auf SYSTEM/SYSAUX gibt (Block „Optional zurücknehmen“). */
    public boolean hasRevokeBlock() {
        return !powerfulDirect.isEmpty() || !powerfulViaRole.isEmpty() || !systemQuota.isEmpty();
    }
    public List<String> getPowerfulDirect() { return Collections.unmodifiableList(powerfulDirect); }
    public List<String> getPowerfulViaRole() { return Collections.unmodifiableList(powerfulViaRole); }
    /** SYSTEM/SYSAUX, wenn der Benutzer dort Quota hat. */
    public List<String> getSystemQuota() { return Collections.unmodifiableList(systemQuota); }

    // ------------------------------------------------------------------ Liste der Rechte

    /**
     * Leitet die Liste aus den gelesenen Rechten ab ({@link InfoReader#readRights}).
     *
     * @param reader der angemeldete Benutzer (für die Rechte von Oracle_Developer selbst)
     */
    public static GrantScript of(InfoReader.Data d, InfoOptions opt, String reader) {
        String[] env = first(d, "CI:env");
        GrantScript g = new GrantScript(opt.getOwner(), reader == null ? opt.getOwner() : reader,
                env == null ? "" : nz(v(env, 2)), opt.getConnection());
        g.build(d, opt);
        return g;
    }

    private void build(InfoReader.Data d, InfoOptions opt) {
        boolean own = opt.isOwn();
        InfoReader.Result privRes = d.get(own ? "CI:sessprivs" : "CI:sysprivs_f");
        rightsKnown = privRes != null && privRes.ok();
        Set<String> direct = set(d, own ? "CI:sysprivs" : "CI:sysprivs_f", 0);
        Set<String> effective = own ? set(d, "CI:sessprivs", 0) : direct;
        Set<String> roles = set(d, own ? "CI:roles" : "CI:roles_f", 0);
        granteeRoles.addAll(new TreeSet<String>(roles));
        // Projektrechte
        for (String[] p : PROJECT) {
            String priv = p[0];
            boolean needed = priv.equals("CREATE SESSION") || InfoComposer.NEEDED.contains(priv);
            String status;
            boolean present = direct.contains(priv);
            boolean pre = false;
            if (present) {
                status = "vorhanden (direkt)";
            } else if (effective.contains(priv)) {
                status = "über Rolle – in Packages nicht wirksam";
            } else if (rightsKnown) {
                status = "fehlt";
                pre = needed;
            } else {
                status = "unbekannt (Rechte nicht lesbar)";
            }
            items.add(new Item(Group.PROJECT, priv, status, present, pre,
                    "GRANT " + priv + " TO " + ident(grantee) + ";", p[1]));
        }
        // Platz
        String[] user = first(d, own ? "CI:user" : d.get("CI:user_f") != null && d.get("CI:user_f").ok()
                ? "CI:user_f" : "CI:user_all");
        String defTs = user == null ? null : v(user, 1);
        Map<String, Long> quota = new HashMap<String, Long>();
        InfoReader.Result qRes = d.get(own ? "CI:quotas" : "CI:quotas_f");
        for (String[] r : InfoModel.rows(d, own ? "CI:quotas" : "CI:quotas_f")) {
            long max = InfoReader.n(v(r, 2));
            quota.put(v(r, 0), max);
            if (InfoComposer.SYSTEM_TABLESPACES.contains(v(r, 0)) && max != 0) {
                systemQuota.add(v(r, 0));
            }
        }
        if (defTs != null) {
            Long max = quota.get(defTs);
            boolean unlimited = effective.contains("UNLIMITED TABLESPACE");
            boolean has = unlimited || max != null && max != 0;
            String status = unlimited ? "UNLIMITED TABLESPACE" : max == null || max == 0
                    ? (qRes != null && qRes.ok() ? "keine Quota" : "unbekannt")
                    : max < 0 ? "unbegrenzt" : ReportBuilder.count(max / (1024 * 1024)) + " MB";
            items.add(new Item(Group.SPACE, "Quota auf " + defTs + " (Standard-Tablespace)", status, has,
                    !has && qRes != null && qRes.ok(), "ALTER USER " + ident(grantee) + " QUOTA UNLIMITED ON "
                    + ident(defTs) + ";", "Zeilen einfügen (sonst ORA-01950); begrenzt etwa QUOTA 500M"));
        }
        // Oracle Text
        boolean text = false;
        for (String[] r : InfoModel.rows(d, "CI:registry")) {
            text |= v(r, 0) != null && v(r, 0).contains("Oracle Text");
        }
        if (text) {
            boolean ctxapp = roles.contains("CTXAPP");
            items.add(new Item(Group.TEXT, "Rolle CTXAPP", ctxapp ? "vorhanden" : "fehlt", ctxapp,
                    own && !callable(d, "CTXSYS", "CTX_DDL"), "GRANT CTXAPP TO " + ident(grantee) + ";",
                    "Oracle Text: Präferenzen, Section Groups (CTX_DDL)"));
            boolean directExec = hasObjectPriv(d, own, "CTXSYS", "CTX_DDL", "EXECUTE");
            String st = directExec ? "vorhanden (direkt)" : own && callable(d, "CTXSYS", "CTX_DDL")
                    ? "aufrufbar über Rolle – in Packages nicht wirksam" : own ? "fehlt" : "unbekannt";
            items.add(new Item(Group.TEXT, "EXECUTE auf CTXSYS.CTX_DDL", st, directExec,
                    own && !callable(d, "CTXSYS", "CTX_DDL"), "GRANT EXECUTE ON CTXSYS.CTX_DDL TO " + ident(grantee) + ";",
                    "direkt: gilt auch in Packages"));
        }
        // Directories
        for (String[] r : InfoModel.rows(d, "CI:dirs")) {
            String dir = v(r, 0);
            if (dir == null) {
                continue;
            }
            String have = objectPrivs(d, own, "SYS", dir);
            boolean both = have != null && have.contains("READ") && have.contains("WRITE");
            items.add(new Item(Group.DIRECTORY, "READ, WRITE auf Directory " + dir, have == null ? "keine direkten Rechte"
                    : "direkt: " + have, both, false, "GRANT READ, WRITE ON DIRECTORY " + ident(dir) + " TO "
                    + ident(grantee) + ";", nz(v(r, 1))));
        }
        // Oracle_Developer selbst
        boolean catalog = set(d, "CI:sessroles", 0).contains("SELECT_CATALOG_ROLE");
        items.add(new Item(Group.TOOL, "Rolle SELECT_CATALOG_ROLE für " + reader, catalog ? "vorhanden" : "fehlt",
                catalog, false, "GRANT SELECT_CATALOG_ROLE TO " + ident(reader) + ";",
                "Oracle_Developer: DDL fremder Schemata (DBMS_METADATA) und DBA_-Sichten lesen"));
        // weitreichende Rechte
        for (String p : new TreeSet<String>(effective)) {
            if (p == null || !(InfoComposer.POWERFUL.contains(p) || p.contains(" ANY "))) {
                continue;
            }
            (direct.contains(p) ? powerfulDirect : powerfulViaRole).add(p);
        }
    }

    private static boolean callable(InfoReader.Data d, String owner, String name) {
        for (String[] r : InfoModel.rows(d, "CI:packages")) {
            if (owner.equals(v(r, 0)) && name.equals(v(r, 1))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasObjectPriv(InfoReader.Data d, boolean own, String owner, String name, String priv) {
        String p = objectPrivs(d, own, owner, name);
        return p != null && Arrays.asList(p.split(",\\s*")).contains(priv);
    }

    private static String objectPrivs(InfoReader.Data d, boolean own, String owner, String name) {
        for (String[] r : InfoModel.rows(d, own ? "CI:recd" : "CI:recd_f")) {
            if (owner.equals(v(r, 0)) && name.equals(v(r, 1))) {
                return v(r, 3);
            }
        }
        return null;
    }

    private static Set<String> set(InfoReader.Data d, String tag, int col) {
        Set<String> s = new HashSet<String>();
        for (String[] r : InfoModel.rows(d, tag)) {
            if (v(r, col) != null) {
                s.add(v(r, col));
            }
        }
        return s;
    }

    private static String[] first(InfoReader.Data d, String tag) {
        List<String[]> r = InfoModel.rows(d, tag);
        return r.isEmpty() ? null : r.get(0);
    }

    // ------------------------------------------------------------------ Skript

    /**
     * Der Text des Skripts.
     *
     * @param chosen die gewählten Rechte (Reihenfolge wie in der Liste)
     * @param revoke Block „Optional zurücknehmen“ (auskommentiert) anhängen
     */
    public String script(List<Item> chosen, boolean revoke, long createdAt) {
        StringBuilder sb = new StringBuilder();
        String g = ident(grantee);
        sb.append("-- GRANT-Skript für ").append(grantee).append(" – erstellt ").append(ReportBuilder.timestamp(createdAt))
                .append(" mit Oracle_Developer\n");
        if (!container.isEmpty() || !connection.isEmpty()) {
            sb.append("-- Datenbank: ").append(container.isEmpty() ? connection : container
                    + (connection.isEmpty() ? "" : " (" + connection + ")")).append('\n');
        }
        sb.append("-- Als DBA ausführen, z. B. als SYSTEM").append(container.isEmpty() ? "" : " in der PDB " + container)
                .append(" – ").append(grantee).append(" selbst darf das nicht (ORA-01031).\n");
        sb.append("-- Vergeben wird direkt an den Benutzer: Rechte aus Rollen gelten in Packages und Prozeduren nicht.\n");
        if (!container.isEmpty()) {
            sb.append("-- Steht die Sitzung im CDB-Root, zuerst: ALTER SESSION SET CONTAINER = ").append(container)
                    .append(";\n");
        }
        Group current = null;
        for (Item it : chosen) {
            if (it.group != current) {
                current = it.group;
                sb.append("\n-- ").append(current.label()).append('\n');
            }
            sb.append(pad(it.sql, 56)).append(" -- ").append(it.comment).append('\n');
        }
        if (!chosen.isEmpty()) {
            String lit = "'" + grantee.replace("'", "''") + "'";
            sb.append("\n-- Kontrolle (als DBA)\n");
            sb.append("SELECT privilege, admin_option FROM dba_sys_privs WHERE grantee = ").append(lit)
                    .append(" ORDER BY privilege;\n");
            sb.append("SELECT granted_role FROM dba_role_privs WHERE grantee = ").append(lit)
                    .append(" ORDER BY granted_role;\n");
            sb.append("SELECT tablespace_name, max_bytes FROM dba_ts_quotas WHERE username = ").append(lit)
                    .append(" ORDER BY tablespace_name;\n");
            sb.append("SELECT owner, table_name, privilege FROM dba_tab_privs WHERE grantee = ").append(lit)
                    .append(" ORDER BY owner, table_name, privilege;\n");
        }
        if (revoke && hasRevokeBlock()) {
            sb.append("\n-- ----------------------------------------------------------------------------------\n");
            sb.append("-- Optional zurücknehmen: weitreichende Rechte (bewusst auskommentiert)\n");
            if (!powerfulDirect.isEmpty()) {
                sb.append("-- Direkt vergeben:\n");
                for (String p : powerfulDirect) {
                    sb.append("-- REVOKE ").append(p).append(" FROM ").append(g).append(";\n");
                }
            }
            if (!powerfulViaRole.isEmpty()) {
                sb.append("-- Über ").append(granteeRoles.size() == 1 ? "Rolle " + granteeRoles.get(0)
                        : "Rollen" + (granteeRoles.isEmpty() ? "" : " (" + String.join(", ", granteeRoles) + ")"))
                        .append(": ").append(String.join(", ", powerfulViaRole)).append(".\n");
                sb.append("-- In der Rolle zurückzunehmen träfe alle ihre Inhaber. Welche Rolle ein Recht trägt:\n");
                sb.append("-- SELECT role, privilege FROM role_sys_privs WHERE privilege IN (")
                        .append(quoted(powerfulViaRole)).append(");\n");
                if (granteeRoles.size() == 1) {
                    for (String p : powerfulViaRole) {
                        sb.append("-- REVOKE ").append(p).append(" FROM ").append(ident(granteeRoles.get(0))).append(";\n");
                    }
                }
            }
            if (!systemQuota.isEmpty()) {
                sb.append("-- Quota auf ").append(String.join(", ", systemQuota))
                        .append(": dort gehören keine Anwendungsobjekte hin.\n");
                for (String ts : systemQuota) {
                    sb.append("-- ALTER USER ").append(g).append(" QUOTA 0 ON ").append(ident(ts)).append(";\n");
                }
            }
        }
        return sb.toString();
    }

    private static String quoted(List<String> l) {
        List<String> q = new ArrayList<String>();
        for (String s : l) {
            q.add("'" + s.replace("'", "''") + "'");
        }
        return String.join(", ", q);
    }

    private static String pad(String s, int width) {
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < width) {
            sb.append(' ');
        }
        return sb.toString();
    }

    /** Bezeichner wie gespeichert: groß ohne Anführungszeichen, sonst in Anführungszeichen. */
    public static String ident(String name) {
        if (name == null) {
            return "\"\"";
        }
        return name.matches("[A-Z][A-Z0-9_$#]*") ? name : "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    // ------------------------------------------------------------------ Verbindung für das Worksheet

    /**
     * Ein DBA-Profil auf derselben Datenbank (Host, Port, Dienst): zuerst Benutzer SYSTEM, dann eine
     * SYSDBA-Anmeldung, dann SYS. {@code null}, wenn es keins gibt.
     */
    public static ConnectionProfile dbaProfile(List<ConnectionProfile> all, ConnectionProfile target) {
        if (all == null || target == null) {
            return null;
        }
        ConnectionProfile best = null;
        int rank = Integer.MAX_VALUE;
        for (ConnectionProfile p : all) {
            if (p == null || p.getId().equals(target.getId()) || !sameTarget(p, target)) {
                continue;
            }
            String u = p.getUser() == null ? "" : p.getUser().trim().toUpperCase(Locale.ROOT);
            int r = "SYSTEM".equals(u) && p.getRole() == ConnectionRole.DEFAULT ? 0
                    : p.getRole() == ConnectionRole.SYSDBA ? 1 : "SYS".equals(u) ? 2 : Integer.MAX_VALUE;
            if (r < rank) {
                rank = r;
                best = p;
            }
        }
        return best;
    }

    /** Zeigen zwei Profile auf dieselbe Datenbank (Host, Port, Dienst)? */
    public static boolean sameTarget(ConnectionProfile a, ConnectionProfile b) {
        return a.getPort() == b.getPort() && String.valueOf(a.getHost()).trim().equalsIgnoreCase(
                String.valueOf(b.getHost()).trim()) && String.valueOf(a.getService()).trim().equalsIgnoreCase(
                String.valueOf(b.getService()).trim());
    }
}
