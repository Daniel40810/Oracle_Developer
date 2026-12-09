package com.dan.oradev.sql;

/** Kleine Helfer für SQL-Text, den das Werkzeug selbst erzeugt (Katalogabfragen). */
public final class Sql {

    private Sql() { }

    /** Zeichenketten-Literal mit verdoppelten Hochkommas. */
    public static String lit(String value) {
        return "'" + (value == null ? "" : value.replace("'", "''")) + "'";
    }

    /** Bezeichner in Anführungszeichen, damit auch Namen in Kleinschrift treffen. */
    public static String name(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    /** {@code "OWNER"."NAME"}. */
    public static String ident(String owner, String name) {
        return name(owner) + "." + name(name);
    }
}
