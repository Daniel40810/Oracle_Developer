package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ändert das Passwort eines vorhandenen Benutzers überall zugleich: in der Datenbank, im Windows-Tresor bei allen
 * Verbindungen mit diesem Benutzer und als neues Blatt mit den Zugangsdaten; ältere Blätter bleiben liegen, aber mit
 * „(alt)“ im Namen. Die Sitzung gehört entweder einem DBA oder dem Benutzer selbst.
 */
public final class PasswordChange extends StepRun {

    /** Was geändert werden soll. */
    static final class Order {
        /** Das Ziel der Probeanmeldung: Host, Dienst und Benutzer. */
        ConnectionProfile login;
        char[] password = new char[0];
        /** Das bisherige Passwort, wenn der Benutzer es selbst ändert; {@code null}: Ein DBA ändert es. */
        char[] old;
        boolean unlock;
        /** Verbindungen mit diesem Benutzer, deren gemerktes Passwort mitzieht. */
        final List<ConnectionProfile> connections = new ArrayList<ConnectionProfile>();
        boolean pdf = true;
        /** Kennwort zum Öffnen des PDFs; {@code null}: ohne. */
        char[] pdfPassword;

        String user() {
            return login.getUser().trim().toUpperCase(java.util.Locale.ROOT);
        }
    }

    private final Order order;
    private final AccessFolder folder;
    private final UserWizard.Host host;
    private final long now;
    private final String user;

    private UserFacts facts;
    private volatile boolean changed;
    private volatile File pdf;

    PasswordChange(Order order, AccessFolder folder, UserWizard.Host host, long now) {
        this.order = order;
        this.folder = folder;
        this.host = host;
        this.now = now;
        this.user = order.user();
        build();
    }

    Order getOrder() { return order; }
    public String getUser() { return user; }
    /** Gilt in der Datenbank schon das neue Passwort? */
    public boolean isChanged() { return changed; }
    public File getPdf() { return pdf; }

    @Override
    protected List<char[]> secrets() {
        return Arrays.asList(order.password, order.old);
    }

    private void build() {
        if (order.pdf) {
            add("Ordner für das PDF", false, folder::ready);
        }
        add("Konto " + user, false, () -> {
            facts = UserFacts.read(con, user, order.old == null);
            if (facts == null) {
                throw new SQLException("Einen Benutzer " + user + " gibt es in dieser Datenbank nicht.");
            }
            if (facts.foreign) {
                throw new SQLException(user + " gehört zu Oracle oder zum CDB-Root. Solche Konten ändert dieser Dialog nicht.");
            }
            return facts.statusText() + (facts.expiry == null || facts.status.contains("EXPIRED") ? "" : ", Passwort galt bis " + facts.expiry);
        });
        add("Neues Passwort" + (order.unlock ? ", Konto entsperren" : ""), false, () -> {
            exec("ALTER USER " + GrantScript.ident(user) + " IDENTIFIED BY \"" + new String(order.password) + "\""
                    + (order.old == null ? "" : " REPLACE \"" + new String(order.old) + "\"") + (order.unlock ? " ACCOUNT UNLOCK" : ""));
            changed = true;
            List<String[]> r = UserCatalog.rows(con, "SELECT TO_CHAR(expiry_date, 'DD.MM.YYYY') FROM " + (order.old == null
                    ? "dba_users WHERE username = " + Sql.lit(user) : "user_users"), 1);
            facts.expiry = r.isEmpty() ? null : r.get(0)[0];
            return facts.expiry == null ? "läuft nicht ab" : "gilt bis " + facts.expiry;
        });
        add("Probeanmeldung als " + user, true, () -> {
            if (facts.isLocked() && !order.unlock) {
                return "entfällt: Das Konto ist gesperrt";
            }
            host.testLogin(order.login, order.password.clone());
            return "angemeldet und wieder abgemeldet";
        });
        for (ConnectionProfile p : order.connections) {
            if (p.isSavePassword()) {
                add("Verbindung „" + p.getName() + "“", true, () -> {
                    host.updatePassword(p, order.password.clone());
                    return "neues Passwort im Windows-Tresor";
                });
            }
        }
        if (order.pdf) {
            add("PDF mit den Zugangsdaten", true, () -> {
                File f = folder.file(AccessFolder.pdfName(user, now));
                AccessPdf.write(sheet(), host.accent(), f, now);
                pdf = f;
                return f.getName();
            });
        }
        add("Ältere Blätter", true, () -> {
            int n = 0;
            for (File f : folder.sheets(user, true)) {
                if (!f.equals(pdf)) {
                    AccessFolder.retire(f);
                    n++;
                }
            }
            return n == 0 ? "keine" : n + " mit „(alt)“ gekennzeichnet";
        });
    }

    AccessSheet sheet() {
        AccessSheet s = new AccessSheet(user, order.password, "Oracle-Benutzer" + (facts.container.isEmpty() ? "" : " in " + facts.container)
                + " · Passwort geändert mit Oracle_Developer");
        s.openPassword = order.pdfPassword;
        s.login(order.login).row("Passwort gilt", AccessSheet.validity(facts.expiry, facts.profile))
                .row("Verbindung", order.connections.isEmpty() ? "nicht in Oracle_Developer eingerichtet"
                        : WorkPanel.names(order.connections) + " in Oracle_Developer");
        facts.describe(s);
        s.section("Passwort geändert").row("Am", ReportBuilder.timestamp(now)).row("Von", facts.reader
                + (facts.container.isEmpty() ? "" : " in " + facts.container)).row("Benutzer seit", facts.created);
        return s;
    }
}
