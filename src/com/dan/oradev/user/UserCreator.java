package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Legt einen Benutzer nach Plan an, Schritt für Schritt: Ordner prüfen, Anweisungen ausführen, probeweise anmelden,
 * PDF schreiben, Verbindung einrichten. DDL lässt sich nicht zurückrollen; {@link #undo} entfernt, was dieser Lauf
 * angelegt hat.
 */
public final class UserCreator extends StepRun {

    /** Was der Lauf vom Programm braucht. */
    public interface Env {
        /** Meldet sich probeweise an und wieder ab; wirft, wenn es nicht geht. */
        void testLogin(ConnectionProfile profile, char[] password) throws Exception;

        /** Richtet die Verbindung dauerhaft ein, mit gemerktem Passwort. */
        void saveConnection(ConnectionProfile profile, char[] password) throws Exception;

        /** Entfernt eine eben eingerichtete Verbindung wieder. */
        void removeConnection(ConnectionProfile profile) throws Exception;

        /** Akzentfarbe für das PDF. */
        java.awt.Color accent();
    }

    private final UserPlan plan;
    private final AccessFolder folder;
    private final Env env;
    private final long now;
    private final ConnectionProfile profile;

    private boolean userCreated;
    private boolean tablespaceCreated;
    private boolean connectionSaved;
    private boolean directoryCreated;
    private boolean folderCreated;
    private String expiry;
    private volatile File pdf;

    public UserCreator(UserPlan plan, AccessFolder folder, Env env, long now) {
        this.plan = plan;
        this.folder = folder;
        this.env = env;
        this.now = now;
        this.profile = plan.toProfile();
        build();
    }

    public UserPlan getPlan() { return plan; }
    public File getPdf() { return pdf; }
    /** Das Profil der neuen Verbindung (auch wenn sie nicht dauerhaft eingerichtet wird). */
    public ConnectionProfile getProfile() { return profile; }
    public boolean isUserCreated() { return userCreated; }
    public boolean isConnectionSaved() { return connectionSaved; }
    /** Ablauf des Passworts als {@code TT.MM.JJJJ}; {@code null}: läuft nicht ab oder noch unbekannt. */
    public String getExpiry() { return expiry; }

    private void build() {
        add("Ordner für das PDF", false, folder::ready);
        for (UserPlan.Stmt s : plan.statements()) {
            if (s.getKind() == UserPlan.Kind.DIRECTORY) {
                continue;
            }
            add(s.getLabel(), s.getKind() == UserPlan.Kind.GRANT, () -> {
                exec(s.getSql());
                if (s.getKind() == UserPlan.Kind.USER) {
                    userCreated = true;
                    readExpiry();
                    return expiry == null ? "Passwort läuft nicht ab" : "Passwort gilt bis " + expiry;
                }
                tablespaceCreated |= s.getKind() == UserPlan.Kind.TABLESPACE;
                return s.getResult() == null ? null : UserCatalog.rows(con, s.getResult(), 1).get(0)[0];
            });
        }
        directory();
        add("Probeanmeldung als " + plan.getName(), true, () -> {
            env.testLogin(profile, plan.password.clone());
            return "angemeldet und wieder abgemeldet";
        });
        add("PDF mit den Zugangsdaten", true, () -> {
            File f = folder.file(plan.pdfName(now));
            AccessPdf.write(sheet(), env.accent(), f, now);
            pdf = f;
            return f.getName();
        });
        if (plan.isConnection()) {
            add("Verbindung „" + profile.getName() + "“ einrichten", true, () -> {
                env.saveConnection(profile, plan.password.clone());
                connectionSaved = true;
                return "Passwort im Windows-Tresor";
            });
        }
    }

    // ------------------------------------------------------------------ Directory

    private static final String PROBE = "oradev_probe.txt";

    private void directory() {
        if (plan.directory == null) {
            return;
        }
        final File dir = new File(plan.directoryPath);
        if (plan.directoryLocal) {
            add("Ordner " + plan.directoryPath, true, () -> {
                if (dir.isDirectory()) {
                    return "gibt es schon, bleibt unverändert";
                }
                if (!dir.mkdirs()) {
                    throw new java.io.IOException("Der Ordner lässt sich nicht anlegen. Fehlen hier Schreibrechte?");
                }
                folderCreated = true;
                return "angelegt";
            });
        }
        for (UserPlan.Stmt s : plan.statements()) {
            if (s.getKind() == UserPlan.Kind.DIRECTORY) {
                add(s.getLabel(), true, () -> {
                    if (s.getSql().startsWith("CREATE")) {
                        exec(s.getSql());
                        directoryCreated = true;
                        return plan.directoryPath;
                    }
                    if (!directoryCreated) {
                        return "entfällt: kein Directory";
                    }
                    exec(s.getSql());
                    return null;
                });
            }
        }
        if (plan.directoryLocal) {
            add("Oracle liest den Ordner", true, () -> {
                if (!directoryCreated) {
                    return "entfällt: kein Directory";
                }
                // eine Datei hineinlegen, Oracle danach fragen, Datei wieder löschen
                File probe = new File(dir, PROBE);
                if (probe.exists()) {
                    throw new java.io.IOException("Im Ordner liegt schon eine Datei " + PROBE + "; bitte entfernen.");
                }
                java.nio.file.Files.write(probe.toPath(), new byte[] {'o', 'k'});
                try {
                    String seen = UserCatalog.rows(con, "SELECT DBMS_LOB.FILEEXISTS(BFILENAME(" + Sql.lit(plan.directory) + ", " + Sql.lit(PROBE)
                            + ")) FROM dual", 1).get(0)[0];
                    if (!"1".equals(seen)) {
                        throw new SQLException("Oracle sieht die Dateien darin nicht. Das Windows-Konto des Datenbank-Dienstes braucht"
                                + " Leserechte; am einfachsten geht ein Ordner außerhalb von C:\\Users.");
                    }
                    return "ja, eine Probedatei gefunden";
                } finally {
                    probe.delete();
                }
            });
        }
    }

    // ------------------------------------------------------------------ Blatt

    /** Der Inhalt des PDFs: was dieser Lauf angelegt hat. */
    AccessSheet sheet() {
        AccessSheet s = new AccessSheet(plan.getName(), plan.password, "Oracle-Benutzer" + (plan.container.isEmpty() ? "" : " in "
                + plan.container) + " · angelegt mit Oracle_Developer");
        s.openPassword = plan.pdfPassword;
        s.login(profile).row("Passwort gilt", AccessSheet.validity(expiry, plan.profile))
                .row("Verbindung", plan.isConnection() ? "„" + profile.getName() + "“ in Oracle_Developer, Passwort im Windows-Tresor"
                        : "nicht dauerhaft eingerichtet");

        AccessSheet.Section space = s.section("Speicherplatz").row("Tablespace", plan.tablespace
                + (plan.createTablespace ? " (neu angelegt, bis " + plan.maxGb + " GB)" : ""));
        if (plan.createTablespace && !plan.dataFile.isEmpty()) {
            space.mono("Datendatei", plan.dataFile);
        }
        space.row("Quota", plan.quotaText()).row("Temporär", plan.temp);
        if (directoryCreated) {
            space.row("Directory", plan.directory + (plan.directoryWrite ? " (lesen und schreiben)" : " (lesen)")).mono("Ordner", plan.directoryPath);
        }

        List<String> roles = new ArrayList<String>();
        List<String> direct = new ArrayList<String>();
        List<String> objects = new ArrayList<String>();
        List<String> skipped = new ArrayList<String>();
        for (Task t : getTasks()) {
            if (t.getState() == State.SKIPPED) {
                skipped.add(t.getLabel());
            }
        }
        for (UserRights.Item it : plan.rights) {
            if (it.getGrants().size() == 1 && skipped.contains(it.grantLabel(it.getGrants().get(0)))) {
                continue;
            }
            if (it.getGroup() == UserRights.Group.ROLES || it.getLabel().startsWith("Rolle ")) {
                roles.add(it.getKey());
            } else if (it.getGroup() == UserRights.Group.PACKAGES || it.getKey().equals(UserRights.KEY_OBJECTS)) {
                objects.add(it.getLabel() + " (" + it.getGrants().size() + ")");
            } else {
                direct.add(it.getKey());
            }
        }
        String read = "Tabellen und Views von " + plan.readFrom + " lesen";
        if (plan.readFrom != null && !skipped.contains(read)) {
            objects.add(read);
        }
        AccessSheet.Section rights = s.section("Rechte").row("Rollen", roles.isEmpty() ? "keine" : String.join(", ", roles))
                .row("Direkt", direct.isEmpty() ? "keine" : String.join(", ", direct));
        if (!objects.isEmpty()) {
            rights.row("Objektrechte", String.join(", ", objects));
        }
        if (!skipped.isEmpty()) {
            rights.row("Ausgelassen", String.join(", ", skipped));
        }

        AccessSheet.Section made = s.section("Angelegt");
        if (!plan.purpose.isEmpty()) {
            made.row("Zweck", plan.purpose);
        }
        made.row("Am", ReportBuilder.timestamp(now)).row("Von", plan.dba + (plan.container.isEmpty() ? "" : " in " + plan.container));
        s.script = plan.script(now);
        return s;
    }

    private void readExpiry() {
        try {
            List<String[]> r = UserCatalog.rows(con, "SELECT TO_CHAR(expiry_date, 'DD.MM.YYYY') FROM dba_users WHERE username = "
                    + Sql.lit(plan.getName()), 1);
            expiry = r.isEmpty() ? null : r.get(0)[0];
        } catch (SQLException ex) {
            expiry = null;
        }
    }

    @Override
    protected List<char[]> secrets() {
        List<char[]> l = new ArrayList<char[]>();
        l.add(plan.password);
        return l;
    }

    // ------------------------------------------------------------------ Zurück

    /**
     * Entfernt, was dieser Lauf angelegt hat: Benutzer, Directory, Tablespace, Verbindung, PDF. Der Benutzer geht nur, solange
     * ihm nichts gehört; ein Oracle-Profil bleibt, weil es andere benutzen können. Liefert, was geschehen ist.
     */
    public String undo(Connection connection) throws Exception {
        con = connection;
        List<String> done = new ArrayList<String>();
        if (userCreated) {
            String n = UserCatalog.rows(con, "SELECT COUNT(*) FROM dba_objects WHERE owner = " + Sql.lit(plan.getName()), 1).get(0)[0];
            if (!"0".equals(n)) {
                throw new SQLException(plan.getName() + " besitzt schon " + n + " Objekte und bleibt darum bestehen.");
            }
            exec("DROP USER " + GrantScript.ident(plan.getName()));
            userCreated = false;
            done.add("Benutzer " + plan.getName());
        }
        if (directoryCreated) {
            exec("DROP DIRECTORY " + GrantScript.ident(plan.directory));
            directoryCreated = false;
            done.add("Directory " + plan.directory);
        }
        if (folderCreated) {
            // geht nur, solange er leer ist
            if (new File(plan.directoryPath).delete()) {
                done.add("Ordner " + plan.directoryPath);
            }
            folderCreated = false;
        }
        if (tablespaceCreated) {
            exec("DROP TABLESPACE " + GrantScript.ident(plan.getTablespace()) + " INCLUDING CONTENTS AND DATAFILES");
            tablespaceCreated = false;
            done.add("Tablespace " + plan.getTablespace());
        }
        if (connectionSaved) {
            env.removeConnection(profile);
            connectionSaved = false;
            done.add("Verbindung " + profile.getName());
        }
        if (pdf != null) {
            if (pdf.delete()) {
                done.add("PDF");
            }
            pdf = null;
        }
        reset();
        return done.isEmpty() ? "Es war noch nichts angelegt." : "Entfernt: " + String.join(", ", done) + ".";
    }
}
