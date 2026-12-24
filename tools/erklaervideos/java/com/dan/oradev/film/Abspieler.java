package com.dan.oradev.film;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import oracle.jdbc.OracleDatabaseException;

/** Antwortet dem Programm aus dem Mitschnitt statt aus der Datenbank. Was dort fehlt, steht am Ende in {@link #fehlt()}. */
final class Abspieler {

    /** So holt das Programm nach jeder Anweisung ab, was DBMS_OUTPUT geschrieben hat, Zeile für Zeile. */
    static final String ZEILE = "BEGIN DBMS_OUTPUT.GET_LINE(?, ?); END;";
    private static final String AUSGABE_AN = "BEGIN DBMS_OUTPUT.ENABLE(";

    private final Map<String, Map<String, Object>> antworten = new HashMap<>();
    /** Die Zeilen von DBMS_OUTPUT je Anweisung. */
    private final Map<String, List<Map<String, Object>>> ausgaben = new HashMap<>();
    private Iterator<Map<String, Object>> ausgabe = Collections.emptyIterator();
    private final Set<String> fehlt = new TreeSet<>();
    private String version = "21.0";

    /** Steht dieselbe Frage in mehreren Dateien, gilt die Antwort aus der ersten. */
    Abspieler(File... dateien) throws IOException {
        for (File d : dateien) {
            lies(d);
        }
    }

    @SuppressWarnings("unchecked")
    private void lies(File datei) throws IOException {
        String davor = "";
        try (BufferedReader r = Files.newBufferedReader(datei.toPath(), StandardCharsets.UTF_8)) {
            for (String z = r.readLine(); z != null; z = r.readLine()) {
                Map<String, Object> m = (Map<String, Object>) Json.lies(z);
                String sql = (String) m.get("sql");
                if ("version".equals(m.get("art"))) {
                    version = (String) m.get("text");
                }
                if (sql == null || sql.startsWith(AUSGABE_AN)) {
                    continue;
                }
                if (sql.equals(ZEILE)) {
                    ausgaben.computeIfAbsent(davor, x -> new ArrayList<>()).add(m);
                    continue;
                }
                davor = schluessel(sql, (List<Object>) m.get("p"));
                ausgaben.remove(davor);
                antworten.putIfAbsent(davor, m);
            }
        }
    }

    /** Eine Antwort ergänzen oder ersetzen. */
    void setze(String sql, List<Object> parameter, Map<String, Object> antwort) {
        antworten.put(schluessel(sql, parameter), antwort);
    }

    /** Die aufgezeichnete Antwort, deren Abfrage so beginnt. */
    Map<String, Object> antwort(String anfang) {
        String a = anfang.replaceAll("\\s+", " ").trim();
        return antworten.entrySet().stream().filter(e -> e.getKey().startsWith(a)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Nicht aufgezeichnet: " + anfang)).getValue();
    }

    synchronized Set<String> fehlt() {
        return new TreeSet<>(fehlt);
    }

    static String schluessel(String sql, List<Object> parameter) {
        return sql.replaceAll("\\s+", " ").trim() + " | " + Json.schreib(parameter);
    }

    Connection verbindung() {
        return (Connection) Ergebnis.huelle(Connection.class, (m, a) -> switch (m.getName()) {
            case "createStatement" -> anweisung(Statement.class, null);
            case "prepareStatement" -> anweisung(PreparedStatement.class, (String) a[0]);
            case "prepareCall" -> anweisung(CallableStatement.class, (String) a[0]);
            case "isValid" -> true;
            case "getMetaData" -> Ergebnis.huelle(DatabaseMetaData.class, (x, b) -> switch (x.getName()) {
                case "getDatabaseMajorVersion" -> Integer.valueOf(version.split("\\.")[0]);
                case "getDatabaseMinorVersion" -> Integer.valueOf(version.split("\\.")[1]);
                default -> null;
            });
            default -> null;
        });
    }

    @SuppressWarnings("unchecked")
    private Object anweisung(Class<?> k, String vorbereitet) {
        Map<Integer, Object> ein = new TreeMap<>();
        Map<Integer, Integer> aus = new HashMap<>();
        Map<String, Object>[] antwort = new Map[] {null};
        boolean[] leer = {false};
        return Ergebnis.huelle(k, (m, a) -> {
            String n = m.getName();
            if (n.startsWith("set") && a != null && a.length >= 2 && a[0] instanceof Integer i) {
                ein.put(i, n.equals("setNull") ? null : a[1] instanceof Clob c ? c.getSubString(1, (int) c.length()) : a[1]);
                return null;
            }
            if (n.equals("registerOutParameter")) {
                aus.put((Integer) a[0], a[1] instanceof Integer t ? t : Types.VARCHAR);
                return null;
            }
            if (n.startsWith("execute")) {
                Map<String, Object> r = finde(vorbereitet == null ? (String) a[0] : vorbereitet, Aufnahme.werte(ein));
                antwort[0] = r;
                if (r.get("fehler") instanceof Map<?, ?> f) {
                    int nummer = Ergebnis.zahl(f.get("nummer")).intValue();
                    // an der Ursache liest das Programm ab, wo der Fehler steckt, wie beim echten Treiber
                    Throwable grund = f.get("stelle") == null ? null : new OracleDatabaseException(Ergebnis.zahl(f.get("stelle")).intValue(), nummer,
                            (String) f.get("text"), null, null);
                    throw new SQLException((String) f.get("text"), (String) f.get("status"), nummer, grund);
                }
                boolean abfrage = r.containsKey("spalten");
                return switch (n) {
                    case "executeQuery" -> Ergebnis.aus(r).alsResultSet();
                    case "execute" -> abfrage;
                    case "executeUpdate" -> anzahl(r);
                    default -> new int[] {anzahl(r)};
                };
            }
            if (n.equals("getResultSet")) {
                return Ergebnis.aus(antwort[0]).alsResultSet();
            }
            if (n.equals("getUpdateCount")) {
                return antwort[0] == null || antwort[0].containsKey("spalten") ? -1 : anzahl(antwort[0]);
            }
            if (n.equals("wasNull")) {
                return leer[0];
            }
            if (n.startsWith("get") && a != null && a.length == 1 && a[0] instanceof Integer i && aus.containsKey(i)) {
                Object w = antwort[0].get("aus") instanceof Map<?, ?> x ? x.get(String.valueOf(i)) : null;
                leer[0] = w == null;
                return Ergebnis.als(n.substring(3), w, aus.get(i));
            }
            return null;
        });
    }

    private static int anzahl(Map<String, Object> r) {
        return r.get("anzahl") == null ? 0 : Ergebnis.zahl(r.get("anzahl")).intValue();
    }

    private synchronized Map<String, Object> finde(String sql, List<Object> parameter) {
        if (sql.equals(ZEILE)) {
            return ausgabe.hasNext() ? ausgabe.next() : Map.of("aus", Map.of("2", 1)); // 1 heißt: keine weitere Zeile
        }
        if (sql.startsWith(AUSGABE_AN)) {
            return Map.of("anzahl", 0);
        }
        String s = schluessel(sql, parameter);
        ausgabe = ausgaben.getOrDefault(s, List.of()).iterator();
        Map<String, Object> r = antworten.get(s);
        if (r != null) {
            return r;
        }
        fehlt.add(s);
        if (!sql.stripLeading().regionMatches(true, 0, "SELECT", 0, 6)) {
            return new LinkedHashMap<>(Map.of("anzahl", 0));
        }
        Map<String, Object> leer = new LinkedHashMap<>();
        leer.put("spalten", new ArrayList<>());
        leer.put("zeilen", new ArrayList<>());
        return leer;
    }
}
