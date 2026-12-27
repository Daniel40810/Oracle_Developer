package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.List;

/** Was der Wizard anlegen soll – und die Anweisungen dazu, in der Reihenfolge der Ausführung. */
public final class UserPlan {

    /** Art einer Anweisung. */
    public enum Kind { PROFILE, TABLESPACE, USER, GRANT, DIRECTORY }

    /** Eine Anweisung mit Beschriftung für Liste und Skript. */
    public static final class Stmt {
        private final Kind kind;
        private final String label;
        private final String sql;
        private final String result;

        Stmt(Kind kind, String label, String sql) {
            this(kind, label, sql, null);
        }

        Stmt(Kind kind, String label, String sql, String result) {
            this.kind = kind;
            this.label = label;
            this.sql = sql;
            this.result = result;
        }

        public Kind getKind() { return kind; }
        public String getLabel() { return label; }
        /** Der auszuführende Text; bei CREATE USER mit dem Passwort. */
        public String getSql() { return sql; }
        /** Abfrage, deren Antwort nach dem Ausführen in der Liste steht; {@code null}: keine. */
        String getResult() { return result; }
        /** Zum Zeigen: Passwörter maskiert. */
        public String getMasked() { return SecretMask.mask(sql); }
        /** PL/SQL braucht im Skript den Schrägstrich. */
        boolean isBlock() { return sql.startsWith("BEGIN") || sql.startsWith("DECLARE"); }
    }

    /** Quota in MB: unbegrenzt. */
    public static final int UNLIMITED = -1;

    String name = "";
    String purpose = "";
    char[] password = new char[0];
    /** Oracle-Profil; {@link UserCatalog#APP_PROFILE} wird angelegt, wenn es fehlt. */
    String profile = "DEFAULT";
    boolean createProfile;
    String tablespace = "USERS";
    boolean createTablespace;
    /** Dateiname für den neuen Tablespace; leer: Oracle Managed Files. */
    String dataFile = "";
    int maxGb = 4;
    int quotaMb = UNLIMITED;
    String temp = "TEMP";
    final List<UserRights.Item> rights = new ArrayList<UserRights.Item>();
    /** Schema, dessen Tabellen und Views der Benutzer lesen darf; {@code null}: keins. */
    String readFrom;
    /** Name des Directory für BFILE; {@code null}: keins. */
    String directory;
    /** Der Ordner dahinter, aus Sicht des Datenbank-Servers. */
    String directoryPath = "";
    boolean directoryWrite;
    /** Läuft die Datenbank auf diesem Rechner? Nur dann kann der Lauf den Ordner anlegen und prüfen. */
    boolean directoryLocal;
    boolean connection;
    String connectionName = "";
    String colorHex = "#00B5AD";
    boolean claudeInfo;
    /** Kennwort zum Öffnen des PDFs; {@code null}: ohne. */
    char[] pdfPassword;

    // Ziel der Anmeldung
    String host = "localhost";
    int port = 1521;
    String service = "";
    boolean sid;
    String container = "";
    String dba = "";

    public String getName() { return name; }
    public String getPurpose() { return purpose; }
    public String getTablespace() { return tablespace; }
    public String getProfile() { return profile; }
    public String getContainer() { return container; }
    public boolean isConnection() { return connection; }

    /** Das Verbindungsprofil des neuen Benutzers (für die Probeanmeldung und, auf Wunsch, dauerhaft). */
    public ConnectionProfile toProfile() {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(connectionName.isEmpty() ? name : connectionName);
        p.setHost(host);
        p.setPort(port);
        p.setService(service);
        p.setSid(sid);
        p.setUser(name);
        p.setRole(ConnectionRole.DEFAULT);
        p.setColorHex(colorHex);
        p.setSavePassword(true);
        return p;
    }

    /** Quota zum Lesen. */
    public String quotaText() {
        return quotaMb == UNLIMITED ? "unbegrenzt" : quotaMb == 0 ? "keine" : ReportBuilder.count(quotaMb) + " MB";
    }

    /** Alle Anweisungen in der Reihenfolge der Ausführung. */
    public List<Stmt> statements() {
        List<Stmt> out = new ArrayList<Stmt>();
        String user = GrantScript.ident(name);
        if (createProfile) {
            out.add(new Stmt(Kind.PROFILE, "Oracle-Profil " + profile + " (Passwort läuft nicht ab)",
                    "CREATE PROFILE " + GrantScript.ident(profile) + " LIMIT PASSWORD_LIFE_TIME UNLIMITED"));
        }
        if (createTablespace) {
            out.add(new Stmt(Kind.TABLESPACE, "Tablespace " + tablespace, "CREATE TABLESPACE " + GrantScript.ident(tablespace)
                    + " DATAFILE" + (dataFile.isEmpty() ? "" : " " + Sql.lit(dataFile))
                    + " SIZE 100M AUTOEXTEND ON NEXT 50M MAXSIZE " + maxGb + "G"));
        }
        StringBuilder sb = new StringBuilder("CREATE USER ").append(user).append(" IDENTIFIED BY \"").append(password)
                .append("\"\n  DEFAULT TABLESPACE ").append(GrantScript.ident(tablespace))
                .append("\n  TEMPORARY TABLESPACE ").append(GrantScript.ident(temp));
        if (quotaMb != 0) {
            sb.append("\n  QUOTA ").append(quotaMb == UNLIMITED ? "UNLIMITED" : quotaMb + "M").append(" ON ")
                    .append(GrantScript.ident(tablespace));
        }
        if (!"DEFAULT".equals(profile)) {
            sb.append("\n  PROFILE ").append(GrantScript.ident(profile));
        }
        out.add(new Stmt(Kind.USER, "Benutzer " + name, sb.toString()));
        for (UserRights.Item it : rights) {
            for (String g : it.getGrants()) {
                out.add(new Stmt(Kind.GRANT, it.grantLabel(g), "GRANT " + g + " TO " + user));
            }
        }
        if (readFrom != null) {
            String lit = Sql.lit(readFrom);
            // ohne Hilfstabellen von Indizes und verschachtelte Tabellen: die lassen sich nicht einzeln freigeben
            String list = "SELECT table_name AS name FROM dba_tables\n"
                    + "             WHERE owner = " + lit + " AND nested = 'NO' AND secondary = 'N' AND dropped = 'NO'\n"
                    + "               AND (iot_type IS NULL OR iot_type = 'IOT')\n"
                    + "            UNION\n"
                    + "            SELECT view_name FROM dba_views WHERE owner = " + lit;
            out.add(new Stmt(Kind.GRANT, "Tabellen und Views von " + readFrom + " lesen", "DECLARE\n"
                    + "  -- View auf Tabellen anderer, die ihr Besitzer nicht weitergeben darf: auslassen\n"
                    + "  nicht_weitergebbar EXCEPTION;\n"
                    + "  PRAGMA EXCEPTION_INIT(nicht_weitergebbar, -1720);\n"
                    + "BEGIN\n"
                    + "  FOR t IN (" + list + ") LOOP\n"
                    + "    BEGIN\n"
                    + "      EXECUTE IMMEDIATE 'GRANT READ ON " + Sql.name(readFrom).replace("'", "''") + ".\"' || t.name || '\" TO " + user + "';\n"
                    + "    EXCEPTION\n"
                    + "      WHEN nicht_weitergebbar THEN NULL;\n"
                    + "    END;\n"
                    + "  END LOOP;\n"
                    + "END;",
                    "SELECT (SELECT COUNT(*) FROM dba_tab_privs WHERE grantee = " + Sql.lit(name) + " AND owner = " + lit
                    + " AND privilege = 'READ') || ' von ' || (SELECT COUNT(*) FROM (" + list + ")) || ' lesbar' FROM dual"));
        }
        if (directory != null) {
            String d = GrantScript.ident(directory);
            out.add(new Stmt(Kind.DIRECTORY, "Directory " + directory, "CREATE DIRECTORY " + d + " AS " + Sql.lit(directoryPath)));
            out.add(new Stmt(Kind.DIRECTORY, directoryRights() + " auf " + directory, "GRANT " + directoryRights() + " ON DIRECTORY " + d + " TO " + user));
        }
        return out;
    }

    String directoryRights() {
        return directoryWrite ? "READ, WRITE" : "READ";
    }

    /** Das Skript zum Zeigen und fürs PDF: dieselben Anweisungen, das Passwort maskiert. */
    public String script(long now) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- Benutzer ").append(name).append(" in ").append(container.isEmpty() ? service : container).append(" – ")
                .append(ReportBuilder.timestamp(now)).append(" mit Oracle_Developer\n");
        if (!purpose.isEmpty()) {
            sb.append("-- Zweck: ").append(purpose.replace('\n', ' ')).append('\n');
        }
        sb.append("-- Als DBA ausführen; *** steht für das Passwort.\n");
        Kind last = null;
        for (Stmt s : statements()) {
            if (s.getKind() != last) {
                sb.append('\n');
                last = s.getKind();
            }
            sb.append(s.getMasked()).append(s.isBlock() ? "\n/\n" : ";\n");
        }
        return sb.toString();
    }

    /** Name der PDF-Datei, z. B. {@code Zugang HAFEN 2026-12-27 2250.pdf}. */
    String pdfName(long now) {
        return AccessFolder.pdfName(name, now);
    }
}
