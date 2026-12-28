package com.dan.oradev.space;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCatalog;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Entfernt einen Tablespace mit allem darin und seinen Dateien. Vorher liest eine {@link Preview}, wem etwas darin gehört,
 * wer davon abhängt und was Oracle nicht zulässt.
 */
public final class SpaceDrop extends StepRun {

    /** Was in einem Tablespace einem Benutzer gehört. */
    static final class Share {
        final Map<String, Integer> kinds = new LinkedHashMap<String, Integer>();
        double mb;
        /** Tabellen ohne eine einzige Zeile: Sie belegen keinen Platz, sind danach aber auch weg. */
        int empty;

        String text() {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Integer> e : kinds.entrySet()) {
                sb.append(sb.length() == 0 ? "" : ", ").append(amount(e.getKey(), e.getValue()));
            }
            if (empty > 0) {
                sb.append(sb.length() == 0 ? "" : ", ").append(empty == 1 ? "eine leere Tabelle" : ReportBuilder.count(empty) + " leere Tabellen");
            }
            return sb + (mb > 0 ? " (" + (mb < 1 ? "unter 1 MB" : Drive.size(mb)) + ")" : "");
        }

        private static String amount(String kind, int n) {
            String many = kind.equals("Tabelle") ? "Tabellen" : kind.equals("Index") ? "Indizes" : kind.equals("LOB") ? "LOBs" : kind.equals("LOB-Index") ? "LOB-Indizes" : kind;
            return ReportBuilder.count(n) + " " + (n == 1 ? kind : many);
        }
    }

    /** Ein Benutzer, dessen neue Tabellen bisher hier landen oder der hier sortiert. */
    static final class Home {
        final String user;
        /** Quota hier in Byte; -1 unbegrenzt, 0 keine. */
        final long quota;
        final boolean unlimited;
        /** Tablespaces, in denen er eine Quota hat. */
        final List<String> elsewhere = new ArrayList<String>();

        Home(String user, long quota, boolean unlimited) {
            this.user = user;
            this.quota = quota;
            this.unlimited = unlimited;
        }
    }

    /** Ein Text- oder räumlicher Index, der vorher weg muss. */
    static final class Domain {
        final String owner;
        final String index;
        final String type;
        final String table;
        /** Bleibt seine Tabelle stehen? */
        final boolean outside;

        Domain(String owner, String index, String type, String table, boolean outside) {
            this.owner = owner;
            this.index = index;
            this.type = type;
            this.table = table;
            this.outside = outside;
        }
    }

    /** Alles, was vor dem Entfernen zu wissen ist. */
    public static final class Preview {
        SpaceFacts facts;
        /** Warum es gar nicht geht; {@code null}: geht. */
        String refusal;
        long objects;
        /** Gelöschtes, das noch im Papierkorb liegt. */
        int trashObjects;
        double trashMb;
        final Map<String, Share> owners = new TreeMap<String, Share>();
        /** Was Oracle erst anders haben will. */
        final List<String> blockers = new ArrayList<String>();
        final List<String> foreignKeys = new ArrayList<String>();
        final List<String> lostIndexes = new ArrayList<String>();
        final List<Domain> domains = new ArrayList<Domain>();
        final List<Home> homes = new ArrayList<Home>();
        /** Wohin die Benutzer ausweichen können; der Standard der Datenbank zuerst. */
        final List<String> targets = new ArrayList<String>();

        public String getRefusal() { return refusal; }
        public long getObjects() { return objects; }
    }

    private final Preview preview;
    private final String target;
    private final boolean local;
    private boolean removed;
    /** Dateien, die nach dem Entfernen noch auf der Platte liegen. */
    private final List<String> left = new ArrayList<String>();

    /**
     * @param target Tablespace, in dem die Benutzer künftig ablegen oder sortieren; {@code null}, wenn es keine gibt
     * @param local  Sind die Dateien von diesem Rechner aus zu sehen?
     */
    SpaceDrop(Preview preview, String target, boolean local) {
        this.preview = preview;
        this.target = target;
        this.local = local;
        build();
    }

    @Override
    protected List<char[]> secrets() {
        return Collections.emptyList();
    }

    public boolean isRemoved() { return removed; }
    public List<String> getLeft() { return Collections.unmodifiableList(left); }

    // ------------------------------------------------------------------ Vorschau

    static Preview preview(Connection con, String name) throws SQLException {
        Preview p = new Preview();
        p.facts = SpaceFacts.read(con, name);
        String x = Sql.lit(name);
        String standard = null;
        String sort = null;
        for (String[] r : UserCatalog.rows(con, "SELECT property_name, property_value FROM database_properties WHERE property_name IN"
                + " ('DEFAULT_PERMANENT_TABLESPACE', 'DEFAULT_TEMP_TABLESPACE')", 2)) {
            standard = r[0].startsWith("DEFAULT_PERM") ? r[1] : standard;
            sort = r[0].startsWith("DEFAULT_TEMP") ? r[1] : sort;
        }
        p.refusal = Arrays.asList("SYSTEM", "SYSAUX").contains(name) ? name + " gehört zur Datenbank selbst und bleibt."
                : p.facts.isUndo() ? name + " ist ein Undo-Tablespace. Den braucht die Datenbank zum Zurückrollen."
                : name.equals(standard) ? name + " ist der Standard-Tablespace der Datenbank und bleibt."
                : name.equals(sort) ? name + " ist der temporäre Standard-Tablespace der Datenbank und bleibt." : null;
        if (p.refusal != null) {
            return p;
        }
        boolean temp = p.facts.isTemporary();
        for (String[] r : UserCatalog.rows(con, "SELECT tablespace_name FROM dba_tablespaces WHERE contents = '" + (temp ? "TEMPORARY" : "PERMANENT")
                + "' AND tablespace_name NOT IN ('SYSTEM', 'SYSAUX', " + x + ") ORDER BY tablespace_name", 1)) {
            p.targets.add(r[0].equals(temp ? sort : standard) ? 0 : p.targets.size(), r[0]);
        }
        homes(con, p, x);
        if (!temp) {
            contents(con, p, x);
            dependents(con, p, x);
        }
        return p;
    }

    private static void homes(Connection con, Preview p, String x) throws SQLException {
        String who = p.facts.isTemporary() ? "u.temporary_tablespace" : "u.default_tablespace";
        Map<String, Home> by = new LinkedHashMap<String, Home>();
        for (String[] r : UserCatalog.rows(con, "SELECT u.username, NVL(q.max_bytes, 0), NVL2(s.grantee, 'J', 'N') FROM dba_users u LEFT JOIN dba_ts_quotas q ON q.username = u.username"
                + " AND q.tablespace_name = " + x + " LEFT JOIN dba_sys_privs s ON s.grantee = u.username AND s.privilege = 'UNLIMITED TABLESPACE' WHERE " + who + " = " + x
                + " ORDER BY u.username", 3)) {
            Home h = new Home(r[0], (long) SpaceFacts.number(r[1]), "J".equals(r[2]));
            by.put(h.user, h);
            p.homes.add(h);
        }
        if (!by.isEmpty() && !p.facts.isTemporary()) {
            for (String[] r : UserCatalog.rows(con, "SELECT username, tablespace_name FROM dba_ts_quotas WHERE max_bytes <> 0 AND tablespace_name <> " + x
                    + " AND username IN (SELECT username FROM dba_users WHERE default_tablespace = " + x + ")", 2)) {
                if (by.containsKey(r[0])) {
                    by.get(r[0]).elsewhere.add(r[1]);
                }
            }
        }
    }

    private static void contents(Connection con, Preview p, String x) throws SQLException {
        p.objects = UserCatalog.contents(con, p.facts.name);
        double[] bin = SpaceMap.trash(con, p.facts);
        p.trashObjects = (int) bin[0];
        p.trashMb = bin[1];
        for (String[] r : UserCatalog.rows(con, "SELECT s.owner, s.segment_type, COUNT(*), ROUND(SUM(s.bytes) / 1048576, 1) FROM dba_segments s WHERE s.tablespace_name = " + x
                // LOBs heißen im Papierkorb weiter SYS_LOB…, am Namen BIN$ sind sie nicht zu erkennen
                + " AND NOT EXISTS (SELECT 1 FROM dba_recyclebin b WHERE b.owner = s.owner AND b.object_name = s.segment_name)"
                + " GROUP BY s.owner, s.segment_type ORDER BY s.owner, DECODE(s.segment_type, 'TABLE', 0, 1), s.segment_type", 4)) {
            Share s = p.owners.computeIfAbsent(r[0], k -> new Share());
            s.kinds.merge(SpaceMap.kind(r[1]), Integer.parseInt(r[2].trim()), Integer::sum);
            s.mb += SpaceFacts.number(r[3]);
        }
        for (String[] r : UserCatalog.rows(con, "SELECT owner, COUNT(*) FROM dba_tables WHERE tablespace_name = " + x + " AND segment_created = 'NO' GROUP BY owner", 2)) {
            p.owners.computeIfAbsent(r[0], k -> new Share()).empty = Integer.parseInt(r[1].trim());
        }
    }

    /** Wer von außen daran hängt. Oracle lehnt manches ab; besser steht es hier, als dass der Lauf daran scheitert. */
    private static void dependents(Connection con, Preview p, String x) throws SQLException {
        for (String[] r : UserCatalog.rows(con, "SELECT c.owner || '.' || c.table_name, p.owner || '.' || p.table_name FROM dba_constraints c JOIN dba_constraints p ON p.owner = c.r_owner"
                + " AND p.constraint_name = c.r_constraint_name JOIN dba_tables t ON t.owner = p.owner AND t.table_name = p.table_name LEFT JOIN dba_tables o ON o.owner = c.owner"
                + " AND o.table_name = c.table_name WHERE c.constraint_type = 'R' AND t.tablespace_name = " + x + " AND NVL(o.tablespace_name, '-') <> " + x + " ORDER BY 1", 2)) {
            p.foreignKeys.add(r[0] + " auf " + r[1]);
        }
        // Tabelle woanders, Index hier: Ein gewöhnlicher verschwindet, einen für Schlüssel lässt Oracle nicht los
        for (String[] r : UserCatalog.rows(con, "SELECT i.owner || '.' || i.index_name, i.table_owner || '.' || i.table_name, (SELECT COUNT(*) FROM dba_constraints c"
                + " WHERE c.constraint_type IN ('P', 'U') AND c.index_name = i.index_name AND NVL(c.index_owner, c.owner) = i.owner) FROM dba_indexes i JOIN dba_tables t"
                + " ON t.owner = i.table_owner AND t.table_name = i.table_name WHERE i.tablespace_name = " + x + " AND i.index_type NOT LIKE 'IOT%' AND i.index_type <> 'LOB'"
                + " AND t.partitioned = 'NO' AND t.iot_type IS NULL AND t.tablespace_name <> " + x + " ORDER BY 1", 3)) {
            if ("0".equals(r[2].trim())) {
                p.lostIndexes.add(r[0] + " auf " + r[1]);
            } else {
                p.blockers.add("Der Index " + r[0] + " trägt einen Schlüssel von " + r[1] + ", und die Tabelle liegt woanders. Erst umziehen: ALTER INDEX " + r[0] + " REBUILD TABLESPACE …");
            }
        }
        for (String[] r : UserCatalog.rows(con, "SELECT l.owner || '.' || l.table_name, l.column_name FROM dba_lobs l JOIN dba_tables t ON t.owner = l.owner AND t.table_name = l.table_name"
                + " WHERE l.tablespace_name = " + x + " AND t.partitioned = 'NO' AND t.tablespace_name <> " + x + " ORDER BY 1, 2", 2)) {
            p.blockers.add("Die LOBs der Spalte " + r[1] + " von " + r[0] + " liegen hier, die Tabelle woanders. Erst umziehen: ALTER TABLE " + r[0] + " MOVE LOB (" + r[1]
                    + ") STORE AS (TABLESPACE …)");
        }
        for (String[] r : UserCatalog.rows(con, "SELECT table_owner || '.' || table_name FROM dba_tab_partitions GROUP BY table_owner, table_name HAVING COUNT(CASE WHEN tablespace_name = "
                + x + " THEN 1 END) BETWEEN 1 AND COUNT(*) - 1 ORDER BY 1", 1)) {
            p.blockers.add("Von der Tabelle " + r[0] + " liegt nur ein Teil der Partitionen hier. Erst die Partitionen umziehen: ALTER TABLE " + r[0] + " MOVE PARTITION …");
        }
        // ORA-29857: Text- und räumliche Indizes müssen vorher einzeln weg
        for (String[] r : UserCatalog.rows(con, "SELECT i.owner, i.index_name, i.ityp_name, i.table_owner || '.' || i.table_name, CASE WHEN t.tablespace_name = " + x
                + " THEN 'I' ELSE 'A' END FROM dba_indexes i LEFT JOIN dba_tables t ON t.owner = i.table_owner AND t.table_name = i.table_name WHERE i.index_type = 'DOMAIN'"
                + " AND (t.tablespace_name = " + x + " OR EXISTS (SELECT 1 FROM dba_secondary_objects s JOIN dba_tables y ON y.owner = s.secondary_object_owner"
                + " AND y.table_name = s.secondary_object_name WHERE s.index_owner = i.owner AND s.index_name = i.index_name AND (y.tablespace_name = " + x
                + " OR EXISTS (SELECT 1 FROM dba_indexes z WHERE z.table_owner = y.owner AND z.table_name = y.table_name AND z.tablespace_name = " + x + ")))) ORDER BY 1, 2", 5)) {
            p.domains.add(new Domain(r[0], r[1], r[2], r[3], "A".equals(r[4])));
        }
    }

    // ------------------------------------------------------------------ Anweisungen

    static String dropSql(SpaceFacts f) {
        return "DROP TABLESPACE " + GrantScript.ident(f.name) + (f.isTemporary() ? " INCLUDING CONTENTS AND DATAFILES" : " DROP QUOTA INCLUDING CONTENTS AND DATAFILES CASCADE CONSTRAINTS");
    }

    static String domainSql(Domain d) {
        return "DROP INDEX " + GrantScript.ident(d.owner) + "." + GrantScript.ident(d.index) + " FORCE";
    }

    /** Der Umzug eines Benutzers; seine Quota nimmt er mit, wenn er am neuen Ort sonst nichts ablegen dürfte. */
    static String homeSql(SpaceFacts f, Home h, String target) {
        String t = GrantScript.ident(target);
        return "ALTER USER " + GrantScript.ident(h.user) + (f.isTemporary() ? " TEMPORARY" : " DEFAULT") + " TABLESPACE " + t
                + (movesQuota(f, h, target) ? " QUOTA " + (h.quota < 0 ? "UNLIMITED" : Math.max(1, h.quota / 1048576) + "M") + " ON " + t : "");
    }

    static boolean movesQuota(SpaceFacts f, Home h, String target) {
        return !f.isTemporary() && !h.unlimited && h.quota != 0 && !h.elsewhere.contains(target);
    }

    static List<String> statements(Preview p, String target) {
        List<String> l = new ArrayList<String>();
        for (Domain d : p.domains) {
            l.add(domainSql(d));
        }
        l.add(dropSql(p.facts));
        for (Home h : p.homes) {
            if (target != null) {
                l.add(homeSql(p.facts, h, target));
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ Lauf

    private void build() {
        final SpaceFacts f = preview.facts;
        if (f.isTemporary()) {
            // Oracle meldet das nicht, sondern wartet, bis der Letzte fertig ist
            add("Niemand sortiert gerade darin", true, () -> {
                String n = UserCatalog.rows(con, "SELECT COUNT(*) FROM v$tempseg_usage WHERE tablespace = " + Sql.lit(f.name), 1).get(0)[0];
                if (!"0".equals(n.trim())) {
                    throw new SQLException("Gerade benutzen ihn noch " + n.trim() + " Sortierungen anderer Sitzungen. Das Entfernen würde so lange warten.");
                }
                return null;
            });
        } else {
            add("Seit der Vorschau ist nichts dazugekommen", false, () -> {
                long n = UserCatalog.contents(con, f.name);
                if (n > preview.objects) {
                    throw new SQLException("Inzwischen liegen " + ReportBuilder.count(n - preview.objects) + " Objekte mehr darin. Bitte „Zurück“ und noch einmal ansehen.");
                }
                return n == 0 ? "er ist leer" : null;
            });
        }
        for (final Domain d : preview.domains) {
            add("Index " + d.owner + "." + d.index, false, () -> {
                exec(domainSql(d));
                return null;
            });
        }
        add("Tablespace " + f.name + " mit Dateien", false, () -> {
            exec(dropSql(f));
            removed = true;
            return "entfernt";
        });
        for (final Home h : preview.homes) {
            if (target != null) {
                add(h.user + (f.isTemporary() ? " sortiert künftig in " : " legt künftig in ") + target + (f.isTemporary() ? "" : " ab"), true, () -> {
                    exec(homeSql(f, h, target));
                    return movesQuota(f, h, target) ? "mit derselben Quota" : null;
                });
            }
        }
        if (local) {
            add("Die Dateien sind von der Platte", true, () -> {
                left.clear();
                for (SpaceFacts.TsFile x : f.files) {
                    // Windows gibt sie manchmal erst etwas später frei
                    for (int i = 0; i < 20 && new File(x.path).exists(); i++) {
                        Thread.sleep(150);
                    }
                    if (new File(x.path).exists()) {
                        left.add(x.path);
                    }
                }
                return left.isEmpty() ? null : "noch da: " + String.join(", ", left);
            });
        }
    }
}
