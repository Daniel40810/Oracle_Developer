package com.dan.oradev.film;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Setzt für die Claude-Info zusammen, was der dritte Mitschnitt nicht enthält: die DDL aller Tabellen und Indizes auf
 * einen Schlag und die Beispielzeilen. Beides steht in anderer Form im ersten Mitschnitt: Dort hat dieselbe Datenbank die
 * DDL jeder Tabelle einzeln geliefert (mit Speicherangaben, die hier wegfallen) und jede Tabelle Zeile für Zeile. Die DDL
 * der Indizes entsteht aus ihren Angaben im Wörterbuch.
 */
final class Nachtrag {

    private static final Pattern NAMEN = Pattern.compile("'NAME_EXPR', '((?:[^']|'')*+)'");
    private static final Pattern NAME = Pattern.compile("'((?:[^']|'')*+)'");
    private static final int ZEILEN = 3;

    private final Abspieler datenbank;
    private final String schema;

    Nachtrag(Abspieler datenbank, String schema) {
        this.datenbank = datenbank;
        this.schema = schema;
    }

    /** Die Antwort auf diese Frage oder {@code null}, wenn sie nicht hierher gehört. */
    Map<String, Object> antwort(String sql) {
        if (sql.startsWith("/* CI:ddlbulk:TABLE */")) {
            return ddl(sql, this::tabelle);
        }
        if (sql.startsWith("/* CI:ddlbulk:INDEX */")) {
            return ddl(sql, this::index);
        }
        Matcher m = Pattern.compile("(?s)/\\* CI:sample:(\\S+) \\*/ SELECT .*").matcher(sql);
        return m.matches() ? beispiel(m.group(1)) : null;
    }

    private interface Quelle {
        String zu(String name);
    }

    private static Map<String, Object> ddl(String sql, Quelle quelle) {
        Matcher filter = NAMEN.matcher(sql);
        if (!filter.find()) {
            throw new IllegalArgumentException(sql);
        }
        StringBuilder alles = new StringBuilder();
        for (Matcher n = NAME.matcher(filter.group(1).replace("''", "'")); n.find();) {
            alles.append('\u0001').append(n.group(1)).append('\u0002').append(quelle.zu(n.group(1)));
        }
        return Map.of("aus", Map.of("1", alles.toString()));
    }

    /** Wie {@code DBMS_METADATA} ohne SEGMENT_ATTRIBUTES, STORAGE, TABLESPACE und EMIT_SCHEMA. */
    private String tabelle(String name) {
        String t = (String) zeilen("SELECT DBMS_METADATA.GET_DDL('TABLE', '" + name + "', '" + schema + "') FROM dual").get(0).get(0);
        return t.replaceAll("(?s) (?:LOB \\(|VARRAY )\"[^\\n]*? STORE AS (?:SECUREFILE|BASICFILE)?.*$", "")
                .replaceAll("STORAGE\\([^)]*\\)", "").replaceAll("TABLESPACE \"[^\"]*\"", "").replaceAll("SEGMENT CREATION (?:IMMEDIATE|DEFERRED)", "")
                .replaceAll("PCT(?:FREE|USED|THRESHOLD) \\d+|INITRANS \\d+|MAXTRANS \\d+|COMPUTE STATISTICS|NOCOMPRESS|NOLOGGING|LOGGING", "")
                .replace("\"" + schema + "\".", "").replaceAll("[ ]{3,}(?=ENABLE)", "  ").replaceAll("(?m)[ \\t]+$", "").replaceAll("\\n{2,}", "\n")
                .replaceAll("USING INDEX\\s+ENABLE", "USING INDEX  ENABLE").stripTrailing() + " ;";
    }

    private String index(String name) {
        for (List<Object> z : zeilen("/* CI:indexes */")) {
            if (name.equals(z.get(1))) {
                String spalten = "\"" + String.valueOf(z.get(4)).replace(", ", "\", \"") + "\"";
                return "\n  CREATE " + ("UNIQUE".equals(z.get(3)) ? "UNIQUE " : "") + "INDEX \"" + name + "\" ON \"" + z.get(0) + "\" (" + spalten + ")"
                        + (z.get(6) == null ? "" : " \n   INDEXTYPE IS \"" + z.get(5) + "\".\"" + z.get(6) + "\" ")
                        + (z.get(7) == null ? "" : " PARAMETERS ('" + String.valueOf(z.get(7)).replace("'", "''") + "')") + ";";
            }
        }
        throw new IllegalArgumentException("Index " + name);
    }

    /** Die ersten Zeilen einer Tabelle, jede Spalte als kurzer Text. */
    private Map<String, Object> beispiel(String tabelle) {
        Map<String, Object> alle = datenbank.antwort("SELECT * FROM \"" + schema + "\".\"" + tabelle + "\"");
        List<?> spalten = (List<?>) alle.get("spalten");
        List<Object> kopf = new ArrayList<>();
        List<Object> aus = new ArrayList<>();
        for (Object s : spalten) {
            kopf.add(List.of(((List<?>) s).get(0), java.sql.Types.VARCHAR, "VARCHAR2"));
        }
        List<?> zeilen = (List<?>) alle.get("zeilen");
        for (Object z : zeilen.subList(0, Math.min(ZEILEN, zeilen.size()))) {
            List<Object> neu = new ArrayList<>();
            for (int i = 0; i < spalten.size(); i++) {
                neu.add(kurz(((List<?>) z).get(i), String.valueOf(((List<?>) spalten.get(i)).get(2)).toUpperCase(Locale.ROOT)));
            }
            aus.add(neu);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("spalten", kopf);
        r.put("zeilen", aus);
        return r;
    }

    private static String kurz(Object wert, String typ) {
        if (wert == null) {
            return null;
        }
        if (typ.endsWith("SDO_GEOMETRY")) {
            List<?> w = (List<?>) ((Map<?, ?>) wert).get("werte");
            return "SDO_GEOMETRY(" + w.get(0) + ", " + (w.get(1) == null ? "NULL" : w.get(1)) + ")";
        }
        String t = String.valueOf(wert);
        return switch (typ) {
            case "BLOB" -> "BLOB, " + t + " Bytes";
            case "RAW" -> t.substring(0, Math.min(64, t.length()));
            case "DATE" -> t.substring(0, Math.min(19, t.length()));
            default -> t.substring(0, Math.min(200, t.length()));
        };
    }

    @SuppressWarnings("unchecked")
    private List<List<Object>> zeilen(String anfang) {
        return (List<List<Object>>) datenbank.antwort(anfang).get("zeilen");
    }
}
