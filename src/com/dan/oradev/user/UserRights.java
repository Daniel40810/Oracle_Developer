package com.dan.oradev.user;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Die Rechte zur Wahl im Wizard und die Vorlagen, die sie vorbelegen. */
public final class UserRights {

    /** Gruppen der Liste, in dieser Reihenfolge. */
    public enum Group {
        ROLES("Rollen"),
        PROJECT("Projektrechte (direkt, gelten auch in eigenen Packages)"),
        PACKAGES("Für eigene Packages (zusätzlich direkt, weil Rollen dort nicht gelten)"),
        COPY("Übernommen");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    /** Vorlagen. */
    public enum Template {
        FREE("Eigene Auswahl"), SPATIAL("Spatial-Projekt"), TEXT("Text-Projekt"), MULTIMEDIA("Multimedia-Projekt"),
        ALL("Alles (Spatial, Text, Multimedia)"), READER("Nur lesen"), LIKE("Wie ein vorhandener Benutzer");

        private final String label;

        Template(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /** Ein Eintrag der Liste: ein Häkchen, eine oder mehrere GRANT-Anweisungen. */
    public static final class Item {
        private final Group group;
        private final String key;
        private final String label;
        private final String hint;
        private final boolean available;
        private final List<String> grants;

        Item(Group group, String key, String label, String hint, boolean available, List<String> grants) {
            this.group = group;
            this.key = key;
            this.label = label;
            this.hint = hint == null ? "" : hint;
            this.available = available;
            this.grants = grants;
        }

        public Group getGroup() { return group; }
        /** Kennung, z. B. {@code DB_MDSYS}, {@code CREATE TABLE}, {@code CTX}. */
        public String getKey() { return key; }
        public String getLabel() { return label; }
        public String getHint() { return hint; }
        /** Wählbar? Eine Rolle, die es in der Datenbank nicht gibt, ist es nicht. */
        public boolean isAvailable() { return available; }
        /** Text je Anweisung zwischen GRANT und TO. */
        public List<String> getGrants() { return grants; }

        /** Beschriftung einer Anweisung beim Anlegen. */
        String grantLabel(String grant) {
            return group == Group.ROLES ? "Rolle " + grant : grant;
        }
    }

    static final String KEY_CTX = "CTX";
    static final String KEY_ORDX = "ORDX";
    static final String KEY_OBJECTS = "OBJEKTE";

    private final List<Item> items = new ArrayList<Item>();

    private UserRights() { }

    public List<Item> getItems() { return Collections.unmodifiableList(items); }

    /** Die Liste für eine Datenbank; {@code copy}: dazu, was von einem vorhandenen Benutzer übernommen wird. */
    public static UserRights of(UserCatalog c, UserCatalog.Copy copy) {
        UserRights r = new UserRights();
        String[] about = {"Oracle Spatial und GeoRaster", "Oracle Multimedia mit ORDX", "Oracle Text"};
        for (int i = 0; i < UserCatalog.ROLES.size(); i++) {
            String role = UserCatalog.ROLES.get(i);
            boolean there = c.hasRole(role);
            String hint = i < about.length ? about[i] + (there ? "" : " – fehlt: erst db/rollen/10_rollen.sql ausführen") : far(c, role);
            if (there || i < about.length) {
                r.items.add(new Item(Group.ROLES, role, role, hint, there, Arrays.asList(GrantScript.ident(role))));
            }
        }
        Set<String> known = new HashSet<String>();
        for (String[] p : GrantScript.PROJECT) {
            known.add(p[0]);
            r.items.add(new Item(Group.PROJECT, p[0], p[0], p[1], true, Arrays.asList(p[0])));
        }
        List<String> ctx = new ArrayList<String>();
        for (String p : c.getCtx()) {
            ctx.add("EXECUTE ON " + "CTXSYS." + p);
        }
        if (!ctx.isEmpty()) {
            r.items.add(new Item(Group.PACKAGES, KEY_CTX, "CTX-Pakete von Oracle Text", "EXECUTE auf " + ctx.size()
                    + " Pakete, etwa CTX_DDL.SYNC_INDEX aus einer Prozedur", true, ctx));
        }
        List<String> ordx = new ArrayList<String>();
        for (String p : c.getOrdx()) {
            ordx.add(p.equals("ORDX_FORMATE") ? "SELECT ON ORDX.ORDX_FORMATE" : "EXECUTE ON "
                    + (p.equals(UserCatalog.ORDX_CLASS) ? "ORDX." + Sql.name(p) : "ORDX." + p));
        }
        if (!ordx.isEmpty()) {
            r.items.add(new Item(Group.PACKAGES, KEY_ORDX, "ORDX-Pakete", ordx.size() + " Rechte wie in DB_ORDSYS", true, ordx));
        }
        if (copy != null) {
            for (String p : copy.getSystem()) {
                if (!known.contains(p)) {
                    r.items.add(new Item(Group.COPY, p, p, "Systemrecht von " + copy.getFrom(), true, Arrays.asList(p)));
                }
            }
            for (String role : copy.getRoles()) {
                if (!UserCatalog.ROLES.contains(role)) {
                    r.items.add(new Item(Group.COPY, role, "Rolle " + role, "wie " + copy.getFrom(), true,
                            Arrays.asList(GrantScript.ident(role))));
                }
            }
            if (!copy.getObjects().isEmpty()) {
                int n = copy.getObjects().size();
                r.items.add(new Item(Group.COPY, KEY_OBJECTS, n + (n == 1 ? " Objektrecht" : " Objektrechte") + " wie " + copy.getFrom(),
                        "auf Tabellen, Pakete und Directories anderer", true, new ArrayList<String>(copy.getObjects())));
            }
        }
        return r;
    }

    /** Hinweis zu DB_CONNECT: was sie über ein Anwendungsschema hinaus enthält. */
    private static String far(UserCatalog c, String role) {
        List<String> l = new ArrayList<String>();
        for (String p : c.getRolePrivileges(role)) {
            if (UserCatalog.powerful(p)) {
                l.add(p);
            }
        }
        return l.isEmpty() ? "eigene Rolle" : "enthält auch " + String.join(", ", l);
    }

    /** Welche Einträge eine Vorlage ankreuzt (Kennungen). */
    public static Set<String> preset(Template t, UserCatalog.Copy copy) {
        Set<String> s = new HashSet<String>();
        s.add("CREATE SESSION");
        if (t == Template.READER) {
            return s;
        }
        if (t == Template.LIKE) {
            if (copy != null) {
                s.addAll(copy.getSystem());
                s.addAll(copy.getRoles());
                s.add(KEY_OBJECTS);
            }
            return s;
        }
        s.addAll(InfoComposer.NEEDED);
        if (t == Template.SPATIAL || t == Template.ALL) {
            s.add("DB_MDSYS");
        }
        if (t == Template.TEXT || t == Template.ALL) {
            s.add("DB_CTXSYS");
            s.add(KEY_CTX);
        }
        if (t == Template.MULTIMEDIA || t == Template.ALL) {
            s.add("DB_ORDSYS");
            s.add(KEY_ORDX);
        }
        return s;
    }
}
