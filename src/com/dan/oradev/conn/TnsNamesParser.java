package com.dan.oradev.conn;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest die TCP-Einträge einer {@code tnsnames.ora}. Einträge ohne Host oder
 * ohne Service-Name/SID (IPC, reine Listener-Adressen) werden übersprungen.
 */
public final class TnsNamesParser {

    /** Ein Alias aus der tnsnames.ora. */
    public static final class TnsEntry {
        private final String alias;
        private final String host;
        private final int port;
        private final String service;
        private final boolean sid;

        TnsEntry(String alias, String host, int port, String service, boolean sid) {
            this.alias = alias;
            this.host = host;
            this.port = port;
            this.service = service;
            this.sid = sid;
        }

        public String getAlias() { return alias; }
        public String getHost() { return host; }
        public int getPort() { return port; }
        public String getService() { return service; }
        public boolean isSid() { return sid; }

        /** Profil-Rohling; Benutzer und Passwort trägt der Anwender nach. */
        public ConnectionProfile toProfile(String user) {
            ConnectionProfile p = new ConnectionProfile();
            p.setName(user == null || user.isEmpty() ? alias : user.toUpperCase() + "@" + alias);
            p.setHost(host);
            p.setPort(port);
            p.setService(service);
            p.setSid(sid);
            p.setUser(user);
            return p;
        }

        @Override
        public String toString() {
            return alias + " (" + host + ":" + port + "/" + service + ")";
        }
    }

    private static final Pattern HOST = param("HOST");
    private static final Pattern PORT = param("PORT");
    private static final Pattern SERVICE = param("SERVICE_NAME");
    private static final Pattern SID = param("SID");
    private static final Pattern PROTOCOL = param("PROTOCOL");

    private TnsNamesParser() { }

    private static Pattern param(String key) {
        return Pattern.compile("\\(\\s*" + key + "\\s*=\\s*([^()\\s]+)\\s*\\)", Pattern.CASE_INSENSITIVE);
    }

    public static List<TnsEntry> parse(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        return parse(new String(bytes, StandardCharsets.ISO_8859_1));
    }

    public static List<TnsEntry> parse(String text) {
        List<TnsEntry> out = new ArrayList<TnsEntry>();
        String src = stripComments(text);
        int i = 0;
        int n = src.length();
        while (i < n) {
            int eq = src.indexOf('=', i);
            if (eq < 0) {
                break;
            }
            String aliases = src.substring(i, eq).trim();
            int open = src.indexOf('(', eq);
            if (open < 0) {
                break;
            }
            int depth = 0;
            int end = open;
            for (; end < n; end++) {
                char c = src.charAt(end);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
            }
            if (end >= n) {
                break;
            }
            String body = src.substring(open, end + 1);
            addEntries(out, aliases, body);
            i = end + 1;
        }
        return out;
    }

    private static void addEntries(List<TnsEntry> out, String aliases, String body) {
        String protocol = first(PROTOCOL, body);
        if (protocol != null && !"TCP".equalsIgnoreCase(protocol) && !"TCPS".equalsIgnoreCase(protocol)) {
            return;
        }
        String host = first(HOST, body);
        String service = first(SERVICE, body);
        String sid = first(SID, body);
        if (host == null || (service == null && sid == null)) {
            return;
        }
        int port = 1521;
        String portText = first(PORT, body);
        if (portText != null) {
            try {
                port = Integer.parseInt(portText);
            } catch (NumberFormatException ex) {
                return;
            }
        }
        for (String alias : aliases.split(",")) {
            alias = alias.trim();
            if (alias.isEmpty() || !alias.matches("[A-Za-z0-9_.$#-]+")) {
                continue;
            }
            out.add(new TnsEntry(alias, host, port, service != null ? service : sid, service == null));
        }
    }

    private static String first(Pattern p, String body) {
        Matcher m = p.matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static String stripComments(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (String line : text.split("\\r?\\n")) {
            int hash = line.indexOf('#');
            sb.append(hash < 0 ? line : line.substring(0, hash)).append('\n');
        }
        return sb.toString();
    }

    /**
     * Sucht gängige Ablageorte: {@code TNS_ADMIN}, {@code ORACLE_HOME}, dazu
     * die Oracle-Homes unterhalb von {@code ORACLE_BASE} bzw. {@code C:\Oracle}.
     */
    public static List<File> locateCandidates() {
        Set<File> found = new LinkedHashSet<File>();
        String tnsAdmin = System.getenv("TNS_ADMIN");
        if (tnsAdmin != null) {
            addIfFile(found, new File(tnsAdmin, "tnsnames.ora"));
        }
        String home = System.getenv("ORACLE_HOME");
        if (home != null) {
            addIfFile(found, new File(home, "network/admin/tnsnames.ora"));
        }
        List<File> roots = new ArrayList<File>();
        String base = System.getenv("ORACLE_BASE");
        if (base != null) {
            roots.add(new File(base));
        }
        roots.add(new File("C:\\Oracle"));
        for (File root : roots) {
            scanBase(found, root);
        }
        return new ArrayList<File>(found);
    }

    /**
     * Prüft nur die üblichen Stellen unter einer Oracle-Base, statt den ganzen
     * Baum zu durchsuchen: {@code <base>/<home>/network/admin} und
     * {@code <base>/<x>/homes/<home>/network/admin}.
     */
    private static void scanBase(Set<File> found, File base) {
        File[] children = base.listFiles();
        if (children == null) {
            return;
        }
        for (File c : children) {
            if (!c.isDirectory()) {
                continue;
            }
            addIfFile(found, new File(c, "network/admin/tnsnames.ora"));
            File[] homes = new File(c, "homes").listFiles();
            if (homes != null) {
                for (File h : homes) {
                    addIfFile(found, new File(h, "network/admin/tnsnames.ora"));
                }
            }
        }
    }

    private static void addIfFile(Set<File> found, File f) {
        if (f.isFile()) {
            found.add(f);
        }
    }
}
