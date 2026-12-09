package com.dan.oradev.dba;

import com.dan.oradev.sql.Sql;

import java.util.List;
import java.util.Locale;

/**
 * Baut aus Zeilen des Cockpits die Anweisungen, die ein DBA daraufhin
 * braucht. Die Texte gehen ins Worksheet; ausgeführt wird hier nichts.
 */
public final class CockpitScripts {

    private CockpitScripts() { }

    /** {@code ALTER SYSTEM KILL SESSION} für eine Sitzung; {@code null}, wenn SID oder SERIAL# fehlen. */
    public static String killSession(String sid, String serial, String who) {
        if (!isNumber(sid) || !isNumber(serial)) {
            return null;
        }
        return "-- Beendet die Sitzung " + sid + (who == null || who.trim().isEmpty() ? "" : " (" + who.trim() + ")")
                + ". Ihre offene Transaktion wird zurückgerollt.\n"
                + "-- Vor dem Ausführen prüfen, ob es die richtige Sitzung ist.\n"
                + "ALTER SYSTEM KILL SESSION '" + sid.trim() + "," + serial.trim() + "' IMMEDIATE;\n";
    }

    private static boolean isNumber(String s) {
        return s != null && s.trim().matches("\\d+");
    }

    /**
     * Übersetzt ungültige Objekte neu.
     *
     * @param rows Zeilen des Abschnitts „Ungültige Objekte": Besitzer, Art, Name
     */
    public static String compile(List<String[]> rows) {
        StringBuilder sb = new StringBuilder("-- Übersetzt die ungültigen Objekte neu. Was danach noch ungültig ist, hat einen echten Fehler:\n"
                + "-- SELECT owner, name, type, line, text FROM all_errors ORDER BY owner, name, sequence;\n");
        int n = 0;
        for (String[] r : rows) {
            String line = compileOne(r[0], r[1], r[2]);
            if (line != null) {
                sb.append(line).append('\n');
                n++;
            }
        }
        return n == 0 ? null : sb.toString();
    }

    static String compileOne(String owner, String type, String name) {
        if (owner == null || type == null || name == null) {
            return null;
        }
        String t = type.trim().toUpperCase(Locale.ROOT);
        String ident = Sql.ident(owner, name);
        switch (t) {
            case "PACKAGE BODY":
                return "ALTER PACKAGE " + ident + " COMPILE BODY;";
            case "TYPE BODY":
                return "ALTER TYPE " + ident + " COMPILE BODY;";
            case "PACKAGE":
                return "ALTER PACKAGE " + ident + " COMPILE SPECIFICATION;";
            case "TYPE":
                return "ALTER TYPE " + ident + " COMPILE SPECIFICATION;";
            case "PROCEDURE":
            case "FUNCTION":
            case "TRIGGER":
            case "VIEW":
            case "MATERIALIZED VIEW":
                return "ALTER " + t + " " + ident + " COMPILE;";
            case "SYNONYM":
                return "PUBLIC".equalsIgnoreCase(owner.trim()) ? "ALTER PUBLIC SYNONYM " + Sql.name(name) + " COMPILE;"
                        : "ALTER SYNONYM " + ident + " COMPILE;";
            default:
                return "-- " + t + " " + ident + ": lässt sich nicht mit ALTER … COMPILE übersetzen";
        }
    }
}
