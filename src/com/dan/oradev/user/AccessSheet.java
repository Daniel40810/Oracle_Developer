package com.dan.oradev.user;

import com.dan.oradev.conn.ConnectionProfile;

import java.util.ArrayList;
import java.util.List;

/** Der Inhalt eines Blatts mit Zugangsdaten, unabhängig davon, ob der Benutzer neu ist oder nur sein Passwort. */
final class AccessSheet {

    /** Eine Zeile: Beschriftung und Wert; {@code mono}: in fester Schrittweite. */
    static final class Row {
        final String label;
        final String value;
        final boolean mono;

        Row(String label, String value, boolean mono) {
            this.label = label;
            this.value = value;
            this.mono = mono;
        }
    }

    /** Ein Abschnitt mit Überschrift. */
    static final class Section {
        final String title;
        final List<Row> rows = new ArrayList<Row>();

        Section(String title) {
            this.title = title;
        }

        Section row(String label, String value) {
            rows.add(new Row(label, value, false));
            return this;
        }

        Section mono(String label, String value) {
            rows.add(new Row(label, value, true));
            return this;
        }
    }

    final String user;
    final char[] password;
    /** Zeile unter dem Titel. */
    final String sub;
    /** Kennwort zum Öffnen; {@code null}: ohne. */
    char[] openPassword;
    final List<Section> sections = new ArrayList<Section>();
    /** Skript mit maskiertem Passwort für die nächste Seite; {@code null}: keins. */
    String script;

    AccessSheet(String user, char[] password, String sub) {
        this.user = user;
        this.password = password;
        this.sub = sub;
    }

    String title() {
        return "Zugang " + user;
    }

    Section section(String title) {
        Section s = new Section(title);
        sections.add(s);
        return s;
    }

    /** Der Abschnitt „Anmeldung“: Host, Dienst, JDBC-URL, SQL*Plus. */
    Section login(ConnectionProfile p) {
        return section("Anmeldung").row("Host · Port", p.getHost() + " · " + p.getPort()).row(p.isSid() ? "SID" : "Dienst", p.getService())
                .mono("JDBC-URL", p.buildUrl())
                .mono("SQL*Plus", "sqlplus " + user + "@//" + p.getHost() + ":" + p.getPort() + "/" + p.getService());
    }

    static String validity(String expiry, String profile) {
        String by = profile == null ? "" : " (Oracle-Profil " + profile + ")";
        return (expiry == null ? "ohne Ablauf" : "bis " + expiry) + by;
    }
}
