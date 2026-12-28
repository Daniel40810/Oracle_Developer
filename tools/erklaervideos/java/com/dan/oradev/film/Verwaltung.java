package com.dan.oradev.film;

import java.sql.Types;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Steht im Film für die Datenbank hinter der Benutzerverwaltung. Einen Mitschnitt gibt es dafür nicht: Er enthielte echte
 * Benutzer und Passwörter. Alle Namen, Passwörter und Fristen hier sind erfunden; die Fristen zählen ab heute, damit sie
 * bei jedem Dreh stimmen. Anweisungen (CREATE USER, GRANT, ALTER USER …) ändern den Bestand wie in der Datenbank.
 */
final class Verwaltung {

    private static final DateTimeFormatter KURZ = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter LANG = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String CONTAINER = "PDBORCL";

    /** Ein erfundener Benutzer. */
    private static final class Konto {
        String status = "OPEN";
        /** Tage bis zum Ablauf; {@code null}: läuft nicht ab. */
        Integer tage;
        String bereich = "USERS";
        long quota = -1;
        String mb = "0";
        String rollen;
        int vorTagen;
        String anmeldung;
        String[][] objekte = {};
        final List<String> rechte = new ArrayList<>();
        final TreeSet<String> rolle = new TreeSet<>();
    }

    private final Map<String, Konto> konten = new java.util.TreeMap<>();
    private final TreeSet<String> bereiche = new TreeSet<>(List.of("MOLE_DATA", "SYSAUX", "SYSTEM", "TEMP", "UNDOTBS1", "USERS"));
    private final TreeSet<String> ordner = new TreeSet<>(List.of("CTX_DEMO_DATEIEN", "MOLE_DATEIEN"));
    /** Steht hier eine Ampel, wartet jede Anweisung auf ihr Grün: So filmt die Regie den Lauf Schritt für Schritt. */
    volatile Semaphore ampel;

    Verwaltung() {
        konto("MOLE", "EXPIRED & LOCKED", -121, "MOLE_DATA", -1, "84.5", "DB_CONNECT", 301, "2026-05-17 16:42");
        konten.get("MOLE").objekte = new String[][] {{"TABLE", "21"}, {"INDEX", "12"}, {"VIEW", "3"}, {"PACKAGE", "1"}};
        konto("BOJE", "OPEN", 6, "USERS", 500, "212.4", "DB_CONNECT", 174, tag(-1) + " 18:05");
        konto("FAEHRE", "OPEN", 58, "USERS", -1, "1240.5", "DB_CONNECT, DB_MDSYS", 122, tag(-2) + " 09:31");
        konto("CTX_DEMO", "OPEN", 165, "USERS", -1, "38.2", "CTXAPP", 15, tag(-2) + " 09:41");
        konto("KUTTER", "OPEN", null, "USERS", 1000, "310.8", "DB_CONNECT", 96, tag(0) + " 07:12");
        konto("ORADEV_MON", "OPEN", null, "USERS", 0, "0", null, 15, tag(0) + " 07:30");
    }

    private void konto(String name, String status, Integer tage, String bereich, long quotaMb, String mb, String rollen, int vorTagen, String anmeldung) {
        Konto k = new Konto();
        k.status = status;
        k.tage = tage;
        k.bereich = bereich;
        k.quota = quotaMb < 0 ? -1 : quotaMb * 1048576;
        k.mb = mb;
        k.vorTagen = vorTagen;
        k.anmeldung = anmeldung;
        for (String r : rollen == null ? new String[0] : rollen.split(", ")) {
            k.rolle.add(r);
        }
        konten.put(name, k);
    }

    private static String tag(int tage) {
        return LocalDate.now().plusDays(tage).format(KURZ);
    }

    private static String datum(int tage) {
        return LocalDate.now().plusDays(tage).format(LANG);
    }

    boolean kennt(String benutzer) {
        Konto k = konten.get(benutzer.toUpperCase(java.util.Locale.ROOT));
        return k != null && !k.status.contains("LOCKED");
    }

    /** Die Antworten für den, der so angemeldet ist. */
    Function<String, Map<String, Object>> als(String benutzer) {
        String wer = benutzer.toUpperCase(java.util.Locale.ROOT);
        return sql -> {
            if (!sql.startsWith("SELECT")) {
                Semaphore a = ampel;
                if (a != null) {
                    try {
                        a.tryAcquire(20, TimeUnit.SECONDS);
                    } catch (InterruptedException x) {
                        Thread.currentThread().interrupt();
                    }
                }
                return tu(sql) ? Map.of("anzahl", 0) : null;
            }
            List<String[]> l = frage(wer, sql);
            return l == null ? null : tabelle(l);
        };
    }

    private static Map<String, Object> tabelle(List<String[]> l) {
        int n = l.isEmpty() ? 12 : l.get(0).length;
        List<Object> spalten = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            spalten.add(List.of("S" + (i + 1), Types.VARCHAR, "VARCHAR2"));
        }
        List<Object> zeilen = new ArrayList<>();
        for (String[] z : l) {
            zeilen.add(java.util.Arrays.<Object>asList((Object[]) z));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("spalten", spalten);
        m.put("zeilen", zeilen);
        return m;
    }

    // ------------------------------------------------------------------ Anweisungen

    private static final Pattern NEU = Pattern.compile("CREATE USER (\\S+) IDENTIFIED BY .*?DEFAULT TABLESPACE (\\S+).*", Pattern.DOTALL);
    private static final Pattern RECHT = Pattern.compile("GRANT (.+) TO (\\S+)", Pattern.DOTALL);

    private boolean tu(String sql) {
        String[] w = sql.split("\\s+");
        Matcher m = NEU.matcher(sql);
        if (m.matches()) {
            konto(m.group(1), "OPEN", sql.contains("PROFILE ORADEV_APP") ? null : 180, m.group(2), -1, "0", null, 0, null);
        } else if (sql.startsWith("ALTER USER ")) {
            konten.get(w[2]).tage = 180;
        } else if (sql.startsWith("DROP USER ")) {
            konten.remove(w[2]);
        } else if (sql.startsWith("CREATE TABLESPACE ")) {
            bereiche.add(w[2]);
        } else if (sql.startsWith("DROP TABLESPACE ")) {
            bereiche.remove(w[2]);
        } else if (sql.startsWith("CREATE DIRECTORY ")) {
            ordner.add(w[2]);
        } else if (sql.startsWith("DROP DIRECTORY ")) {
            ordner.remove(w[2]);
        } else if ((m = RECHT.matcher(sql)).matches()) {
            Konto k = konten.get(m.group(2));
            if (m.group(1).startsWith("DB_")) {
                k.rolle.add(m.group(1));
            } else {
                k.rechte.add(m.group(1));
            }
        } else {
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ Fragen

    private static String[] z(String... werte) {
        return werte;
    }

    private static String wert(String sql, String davor) {
        int p = sql.indexOf(davor + "'") + davor.length() + 1;
        return sql.substring(p, sql.indexOf('\'', p));
    }

    private List<String[]> frage(String wer, String sql) {
        List<String[]> l = new ArrayList<>();
        if (sql.contains("'CURRENT_SCHEMA'")) {
            l.add(z(wer, CONTAINER, "orcl"));
        } else if (sql.startsWith("SELECT SYS_CONTEXT('USERENV', 'CON_NAME'), SYS_CONTEXT('USERENV', 'SESSION_USER')")) {
            l.add(z(CONTAINER, wer));
        } else if (sql.contains("FROM dba_users u LEFT JOIN")) {
            cockpit(l);
        } else if (sql.startsWith("SELECT account_status, ")) {
            Konto k = konten.get(sql.contains("FROM user_users") ? wer : wert(sql, "username = "));
            boolean dba = sql.contains("FROM dba_users");
            if (k != null) {
                l.add(z(k.status, k.tage == null ? null : datum(k.tage), dba ? "DEFAULT" : null, k.bereich, "TEMP", "N", "NO", datum(-k.vorTagen),
                        !dba || k.anmeldung == null ? null : LocalDate.parse(k.anmeldung.substring(0, 10)).format(LANG) + k.anmeldung.substring(10)));
            }
        } else if (sql.startsWith("SELECT TO_CHAR(expiry_date, 'DD.MM.YYYY')")) {
            Konto k = konten.get(sql.contains("FROM user_users") ? wer : wert(sql, "username = "));
            l.add(z(k.tage == null ? null : datum(k.tage)));
        } else if (sql.contains("_ts_quotas") && sql.startsWith("SELECT tablespace_name, max_bytes")) {
            Konto k = konten.get(sql.contains("FROM user_") ? wer : wert(sql, "username = "));
            if (k.quota != 0) {
                l.add(z(k.bereich, Long.toString(k.quota)));
            }
        } else if (sql.startsWith("SELECT granted_role FROM user_role_privs") || sql.startsWith("SELECT granted_role FROM dba_role_privs WHERE grantee = '")) {
            for (String r : konten.get(sql.contains("FROM user_") ? wer : wert(sql, "grantee = ")).rolle) {
                l.add(z(r));
            }
        } else if (sql.startsWith("SELECT privilege FROM user_sys_privs") || sql.startsWith("SELECT privilege FROM dba_sys_privs WHERE grantee = '")
                || sql.startsWith("SELECT privilege, COUNT(*) FROM")) {
            return l; // direkt bekam hier niemand etwas
        } else if (sql.contains("FROM database_properties WHERE property_name IN")) {
            l.add(z("DEFAULT_PERMANENT_TABLESPACE", "USERS"));
            l.add(z("DEFAULT_TEMP_TABLESPACE", "TEMP"));
        } else if (sql.startsWith("SELECT tablespace_name, contents, status FROM dba_tablespaces")) {
            for (String t : bereiche) {
                l.add(z(t, t.equals("TEMP") ? "TEMPORARY" : t.startsWith("UNDO") ? "UNDO" : "PERMANENT", "ONLINE"));
            }
        } else if (sql.startsWith("SELECT username, oracle_maintained")) {
            for (String u : konten.keySet()) {
                l.add(z(u, "N"));
            }
            l.add(z("SYS", "Y"));
            l.add(z("SYSTEM", "Y"));
        } else if (sql.startsWith("SELECT role FROM dba_roles")) {
            for (String r : new String[] {"CTXAPP", "DBA", "DB_CONNECT", "DB_CTXSYS", "DB_MDSYS", "DB_ORDSYS"}) {
                l.add(z(r));
            }
        } else if (sql.startsWith("SELECT grantee, privilege FROM dba_sys_privs")) {
            for (String r : new String[] {"DB_CONNECT", "DB_CTXSYS", "DB_MDSYS", "DB_ORDSYS"}) {
                l.add(z(r, "CREATE SESSION"));
            }
        } else if (sql.contains("v$reserved_words")) {
            l.add(z("TABLE"));
            l.add(z("USER"));
        } else if (sql.startsWith("SELECT profile, limit FROM dba_profiles")) {
            l.add(z("DEFAULT", "180"));
            l.add(z("ORADEV_APP", "UNLIMITED"));
        } else if (sql.contains("db_create_file_dest")) {
            l.add(z((String) null));
        } else if (sql.startsWith("SELECT file_name FROM dba_data_files")) {
            l.add(z("C:\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\USERS01.DBF"));
        } else if (sql.startsWith("SELECT directory_name FROM dba_directories")) {
            for (String d : ordner) {
                l.add(z(d));
            }
        } else if (sql.startsWith("SELECT owner, object_name FROM dba_objects WHERE (owner = 'CTXSYS'")) {
            for (String p : new String[] {"CTX_CLS", "CTX_DDL", "CTX_DOC", "CTX_ENTITY", "CTX_OUTPUT", "CTX_QUERY", "CTX_REPORT", "CTX_THES"}) {
                l.add(z("CTXSYS", p));
            }
        } else if (sql.contains("DBMS_LOB.FILEEXISTS")) {
            l.add(z("1"));
        } else {
            return entfernen(sql);
        }
        return l;
    }

    /** Was „Benutzer entfernen“ wissen will. */
    private List<String[]> entfernen(String sql) {
        List<String[]> l = new ArrayList<>();
        if (sql.startsWith("SELECT object_type, COUNT(*) FROM dba_objects")) {
            l.addAll(List.of(konten.get(wert(sql, "owner = ")).objekte));
        } else if (sql.startsWith("SELECT ROUND(NVL(SUM(bytes), 0)")) {
            l.add(z(konten.get(wert(sql, "owner = ")).mb));
        } else if (sql.startsWith("SELECT owner, COUNT(DISTINCT type")) {
            if ("MOLE".equals(wert(sql, "referenced_owner = "))) {
                l.add(z("KUTTER", "2"));
            }
        } else if (sql.startsWith("SELECT t.tablespace_name, ")) {
            String t = wert(sql, "s.owner = ") + "_DATA";
            if (bereiche.contains(t)) {
                l.add(z(t, "150"));
            }
        } else if (sql.startsWith("SELECT d.directory_name, ")) {
            String d = wert(sql, "g.grantee = ") + "_DATEIEN";
            if (ordner.contains(d)) {
                l.add(z(d, "C:\\OracleDaten\\" + d.replace("_DATEIEN", "")));
            }
        } else if (sql.startsWith("SELECT (SELECT COUNT(*) FROM dba_segments WHERE tablespace_name")) {
            l.add(z("0"));
        } else if (!sql.startsWith("SELECT sid || ',' || serial#") && !sql.contains("FROM dba_constraints WHERE constraint_type = 'R'")) {
            return null;
        }
        return l;
    }

    private void cockpit(List<String[]> l) {
        List<Map.Entry<String, Konto>> alle = new ArrayList<>(konten.entrySet());
        alle.sort(java.util.Comparator.comparingInt((Map.Entry<String, Konto> e) -> e.getValue().tage == null ? Integer.MAX_VALUE : e.getValue().tage)
                .thenComparing(Map.Entry::getKey));
        for (Map.Entry<String, Konto> e : alle) {
            Konto k = e.getValue();
            l.add(z(e.getKey(), k.status, k.tage == null ? null : tag(k.tage), k.tage == null ? null : k.tage.toString(), k.tage == null ? "ORADEV_APP" : "DEFAULT",
                    k.bereich, k.quota < 0 ? "unbegrenzt" : k.quota == 0 ? "keine" : k.quota / 1048576 + " MB", k.mb,
                    k.rolle.isEmpty() ? null : String.join(", ", k.rolle), k.anmeldung, e.getKey().equals("ORADEV_MON") ? "1" : "0", tag(-k.vorTagen)));
        }
    }
}
