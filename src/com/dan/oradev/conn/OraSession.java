package com.dan.oradev.conn;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Eine offene Datenbank-Sitzung: genau eine dedizierte JDBC-Verbindung mit
 * eigenem Transaktionszustand, so wie ein Worksheet sie braucht.
 */
public final class OraSession {

    private final ConnectionProfile profile;
    private final Connection connection;
    private final long openedAt = System.currentTimeMillis();
    private String databaseVersion = "";
    private String currentSchema = "";
    private String containerName = "";
    private String instanceName = "";

    OraSession(ConnectionProfile profile, Connection connection) {
        this.profile = profile;
        this.connection = connection;
        readEnvironment();
    }

    private void readEnvironment() {
        try {
            DatabaseMetaData md = connection.getMetaData();
            if (md != null) {
                databaseVersion = md.getDatabaseMajorVersion() + "." + md.getDatabaseMinorVersion();
            }
        } catch (SQLException | RuntimeException ex) {
            databaseVersion = "";
        }
        String sql = "SELECT SYS_CONTEXT('USERENV','CURRENT_SCHEMA'),"
                + " SYS_CONTEXT('USERENV','CON_NAME'),"
                + " SYS_CONTEXT('USERENV','INSTANCE_NAME') FROM dual";
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                currentSchema = nz(rs.getString(1));
                containerName = nz(rs.getString(2));
                instanceName = nz(rs.getString(3));
            }
        } catch (SQLException | RuntimeException ex) {
            // Umgebung ist reine Anzeige; ohne sie bleibt die Sitzung nutzbar.
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Prüft mit kurzem Timeout, ob die Verbindung noch steht. */
    public boolean isAlive() {
        try {
            return !connection.isClosed() && connection.isValid(2);
        } catch (SQLException | RuntimeException ex) {
            return false;
        }
    }

    /** Einzeiler für Statuszeile und Protokoll. */
    public String describe() {
        StringBuilder sb = new StringBuilder(profile.shortLabel());
        if (!containerName.isEmpty()) {
            sb.append(" · ").append(containerName);
        }
        if (!databaseVersion.isEmpty()) {
            sb.append(" · Oracle ").append(databaseVersion);
        }
        return sb.toString();
    }

    public ConnectionProfile getProfile() { return profile; }
    public Connection getConnection() { return connection; }
    public long getOpenedAt() { return openedAt; }
    public String getDatabaseVersion() { return databaseVersion; }
    public String getCurrentSchema() { return currentSchema; }
    public String getContainerName() { return containerName; }
    public String getInstanceName() { return instanceName; }
}
