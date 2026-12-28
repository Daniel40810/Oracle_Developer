package com.dan.oradev.conn;

import com.dan.fdal.FDbConfig;

import java.util.UUID;

/**
 * Ein gespeichertes Verbindungsprofil. Das Passwort gehört bewusst nicht dazu,
 * es liegt (wenn gewünscht) im {@link PasswordVault}.
 */
public final class ConnectionProfile {

    public static final String DRIVER = "oracle.jdbc.OracleDriver";

    private final String id;
    private String name = "";
    private String host = "localhost";
    private int port = 1521;
    private String service = "";
    private boolean sid;
    private String user = "";
    private ConnectionRole role = ConnectionRole.DEFAULT;
    private String colorHex = "#00B5AD";
    private boolean savePassword;
    private ClaudeAccess claudeAccess = ClaudeAccess.OFF;

    public ConnectionProfile() {
        this(UUID.randomUUID().toString());
    }

    public ConnectionProfile(String id) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("id fehlt");
        }
        this.id = id;
    }

    public ConnectionProfile copy() {
        ConnectionProfile c = new ConnectionProfile(id);
        c.name = name;
        c.host = host;
        c.port = port;
        c.service = service;
        c.sid = sid;
        c.user = user;
        c.role = role;
        c.colorHex = colorHex;
        c.savePassword = savePassword;
        c.claudeAccess = claudeAccess;
        return c;
    }

    /** Thin-URL: Service-Name als {@code @//host:port/service}, SID als {@code @host:port:sid}. */
    public String buildUrl() {
        if (sid) {
            return "jdbc:oracle:thin:@" + host + ":" + port + ":" + service;
        }
        return "jdbc:oracle:thin:@//" + host + ":" + port + "/" + service;
    }

    /** Kurzform für Statuszeile und Karten, z. B. {@code DEMO@PDBORCL}. */
    public String shortLabel() {
        String u = user == null ? "" : user.toUpperCase();
        String s = service == null ? "" : service.toUpperCase();
        String base = u + "@" + s;
        return role == ConnectionRole.DEFAULT ? base : base + " (" + role.getLabel() + ")";
    }

    /** Meldet sich dieses Profil als DBA an: SYSTEM, SYS oder mit der Rolle SYSDBA? */
    public boolean isDba() {
        String u = user == null ? "" : user.trim().toUpperCase(java.util.Locale.ROOT);
        return role == ConnectionRole.SYSDBA || "SYSTEM".equals(u) || "SYS".equals(u);
    }

    /**
     * Was Claude an diesem Profil höchstens darf: alles, bei SYSTEM, SYS und jeder Anmelderolle nur den Aufbau. Zählt auch,
     * wenn der Name in Anführungszeichen steht oder die Anmeldung über einen anderen Benutzer läuft ({@code demo[system]}).
     */
    public ClaudeAccess getClaudeLimit() {
        String u = user.replaceAll("[\"\\s]", "").toUpperCase(java.util.Locale.ROOT);
        return role != ConnectionRole.DEFAULT || u.matches("(.*\\[)?SYS(TEM)?]?") ? ClaudeAccess.STRUCTURE : ClaudeAccess.DATA;
    }

    /** Liefert, was am Profil fehlt, oder {@code null}, wenn es vollständig ist. */
    public String validate() {
        if (isBlank(name)) {
            return "Name fehlt";
        }
        if (isBlank(host)) {
            return "Host fehlt";
        }
        if (port < 1 || port > 65535) {
            return "Port muss zwischen 1 und 65535 liegen";
        }
        if (isBlank(service)) {
            return sid ? "SID fehlt" : "Service-Name fehlt";
        }
        if (isBlank(user)) {
            return "Benutzer fehlt";
        }
        return null;
    }

    /**
     * Konfiguration für die FDAL-Schicht. FDAL kennt keine Anmelderolle, deshalb
     * nur für Standard-Verbindungen; SYSDBA/SYSOPER laufen über die eigene Session.
     */
    public FDbConfig toFDbConfig(String password) {
        if (role != ConnectionRole.DEFAULT) {
            throw new IllegalStateException("FDAL unterstützt keine Anmelderolle: " + role);
        }
        return FDbConfig.builder()
                .url(buildUrl())
                .user(user)
                .password(password)
                .driverClass(DRIVER)
                .build();
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name == null ? "" : name.trim(); }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host == null ? "" : host.trim(); }
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }
    public String getService() { return service; }
    public void setService(String service) { this.service = service == null ? "" : service.trim(); }
    public boolean isSid() { return sid; }
    public void setSid(boolean sid) { this.sid = sid; }
    public String getUser() { return user; }
    public void setUser(String user) { this.user = user == null ? "" : user.trim(); }
    public ConnectionRole getRole() { return role; }
    public void setRole(ConnectionRole role) { this.role = role == null ? ConnectionRole.DEFAULT : role; }
    public String getColorHex() { return colorHex; }
    public void setColorHex(String colorHex) { this.colorHex = colorHex == null ? "#00B5AD" : colorHex; }
    public boolean isSavePassword() { return savePassword; }
    public void setSavePassword(boolean savePassword) { this.savePassword = savePassword; }
    /** Die Freigabe für Claude, nie mehr als {@link #getClaudeLimit()}. */
    public ClaudeAccess getClaudeAccess() { return claudeAccess.atMost(getClaudeLimit()); }
    public void setClaudeAccess(ClaudeAccess access) { this.claudeAccess = access == null ? ClaudeAccess.OFF : access; }

    @Override
    public String toString() {
        return name;
    }
}
