package com.dan.oradev.film;

import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dan.oradev.space.Drive;

/**
 * Steht im Film für die Tablespaces der Datenbank und das Laufwerk darunter. Alle Namen und Größen sind erfunden. Anweisungen
 * (CREATE TABLESPACE, ALTER DATABASE DATAFILE …) ändern den Bestand wie in der Datenbank; was hier fehlt, beantwortet die
 * {@link Verwaltung}.
 */
final class Speicher {

    private static final String ORDNER = "C:\\ORACLE\\ORADATA\\ORCL\\PDBORCL\\";
    private static final double GB = 1024;
    private static final double PLATTE = 256 * GB;
    private static final double FREI = 64 * GB;

    /** Ein erfundener Tablespace mit einer Datei. */
    private static final class Bereich {
        final String name;
        double mb;
        double hoechstens;
        final double belegt;

        Bereich(String name, double mb, double hoechstens, double belegt) {
            this.name = name;
            this.mb = mb;
            this.hoechstens = hoechstens;
            this.belegt = belegt;
        }

        String art() {
            return name.equals("TEMP") ? "TEMPORARY" : name.startsWith("UNDO") ? "UNDO" : "PERMANENT";
        }

        double prozent() {
            return belegt * 100 / hoechstens;
        }

        String datei() {
            return ORDNER + name + "01.DBF";
        }
    }

    private final Map<String, Bereich> bereiche = new LinkedHashMap<>();
    /** Eigene Benutzer mit ihrem Platz in MB. */
    private final Map<String, String> benutzer = new LinkedHashMap<>();
    private final List<String[]> stuecke = new ArrayList<>();
    private final double anfang;
    private final Verwaltung verwaltung;
    /** Wie in der {@link Verwaltung}: Steht hier eine Ampel, wartet jede Anweisung auf ihr Grün. */
    volatile Semaphore ampel;

    Speicher(Verwaltung verwaltung) {
        this.verwaltung = verwaltung;
        neu("FAEHRE_DATA", 3900, 4096, 3850);
        neu("USERS", 3600, 16384, 3300);
        neu("SYSAUX", 1200, 4096, 760);
        neu("KARTEN_DATA", 6200, 16384, 2790);
        neu("SYSTEM", 700, 4096, 640);
        neu("KUTTER_DATA", 400, 2048, 300);
        neu("UNDOTBS1", 300, 4096, 120);
        neu("TEMP", 128, 4096, 4);
        benutzer.put("BOJE", "212.4");
        benutzer.put("FAEHRE", "3850");
        benutzer.put("HAFEN", "0");
        benutzer.put("KARTEN", "2790");
        benutzer.put("KUTTER", "300");
        anfang = groesse();
        // Seekarten, viele davon gelöscht: vorn mit Lücken, das hintere Drittel leer
        Random zufall = new Random(11);
        String[] namen = {"SEEKARTE", "TIEFE", "TONNE", "LICHT", "SEEKARTE_IX"};
        for (int bei = 1; bei < 3780;) {
            int laenge = 8 + zufall.nextInt(64);
            if (zufall.nextInt(10) < 7) {
                stueck(bei, laenge, namen[zufall.nextInt(namen.length)]);
            }
            bei += laenge;
        }
        stueck(3800, 24, "TONNE");
    }

    private void neu(String name, double mb, double hoechstens, double belegt) {
        bereiche.put(name, new Bereich(name, mb, hoechstens, belegt));
    }

    private void stueck(int beiMb, int mb, String name) {
        stuecke.add(new String[] {"4", Long.toString(beiMb * 128L + 1), Long.toString(mb * 128L), "KARTEN", name, name.endsWith("_IX") ? "INDEX" : "TABLE"});
    }

    private double groesse() {
        return bereiche.values().stream().mapToDouble(b -> b.mb).sum();
    }

    /** Das Laufwerk; was die Dateien freigeben, ist dort frei. */
    Drive laufwerk() {
        return new Drive("C:", (long) (PLATTE * 1048576), (long) ((FREI + anfang - groesse()) * 1048576));
    }

    /** Die Antworten für den, der so angemeldet ist. */
    Function<String, Map<String, Object>> als(String wer) {
        Function<String, Map<String, Object>> sonst = verwaltung.als(wer);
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
                return tu(sql) ? Map.of("anzahl", 0) : sonst.apply(sql);
            }
            List<String[]> l = frage(sql);
            return l == null ? sonst.apply(sql) : tabelle(l);
        };
    }

    private static Map<String, Object> tabelle(List<String[]> l) {
        List<Object> spalten = new ArrayList<>();
        for (int i = 0; i < (l.isEmpty() ? 9 : l.get(0).length); i++) {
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

    private static final Pattern NEU = Pattern.compile("CREATE TABLESPACE (\\S+)\\s+DATAFILE.*?SIZE (\\d+)([MG]).*?MAXSIZE (\\d+)([MG]).*", Pattern.DOTALL);
    private static final Pattern GRENZE = Pattern.compile("ALTER DATABASE DATAFILE '([^']+)'\\s+AUTOEXTEND ON NEXT \\S+ MAXSIZE (\\d+)([MG])", Pattern.DOTALL);
    private static final Pattern KUERZEN = Pattern.compile("ALTER DATABASE DATAFILE '([^']+)' RESIZE (\\d+)([MG])");

    private boolean tu(String sql) {
        Matcher m = NEU.matcher(sql);
        if (m.matches()) {
            neu(m.group(1), mb(m, 2), mb(m, 4), 1);
        } else if ((m = GRENZE.matcher(sql)).matches()) {
            datei(m.group(1)).hoechstens = mb(m, 2);
        } else if ((m = KUERZEN.matcher(sql)).matches()) {
            datei(m.group(1)).mb = mb(m, 2);
        } else {
            return sql.matches("ALTER USER \\S+ (QUOTA|DEFAULT TABLESPACE) .*");
        }
        return true;
    }

    private static double mb(Matcher m, int gruppe) {
        return Double.parseDouble(m.group(gruppe)) * (m.group(gruppe + 1).equals("G") ? GB : 1);
    }

    private Bereich datei(String pfad) {
        return bereiche.values().stream().filter(b -> b.datei().equals(pfad)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ Fragen

    private static String[] z(String... werte) {
        return werte;
    }

    private static String zahl(double d) {
        return d == Math.rint(d) ? Long.toString((long) d) : String.format(Locale.ROOT, "%.1f", d);
    }

    /** Der Tablespace, nach dem eine Abfrage fragt. */
    private Bereich gefragt(String sql) {
        Matcher m = Pattern.compile("tablespace_name = '([^']+)'").matcher(sql);
        return m.find() ? bereiche.get(m.group(1)) : null;
    }

    private List<String[]> frage(String sql) {
        List<String[]> l = new ArrayList<>();
        Bereich b = gefragt(sql);
        if (sql.contains("dba_tablespace_usage_metrics")) {
            bereiche.values().stream().sorted(java.util.Comparator.comparingDouble(Bereich::prozent).reversed()).forEach(x -> l.add(z(x.name, x.art(), zahl(Math.rint(x.belegt)),
                    zahl(x.hoechstens), String.format(Locale.ROOT, "%.1f", x.prozent()), zahl(x.mb), "1", zahl(x.hoechstens - x.mb), x.datei())));
        } else if (sql.contains("'DEFAULT_TBS_TYPE'")) {
            l.add(z("DEFAULT_PERMANENT_TABLESPACE", "USERS"));
            l.add(z("DEFAULT_TBS_TYPE", "SMALLFILE"));
        } else if (sql.contains("'db_block_size'")) {
            l.add(z("db_block_size", "8192"));
        } else if (sql.startsWith("SELECT tablespace_name FROM dba_tablespaces")) {
            bereiche.keySet().forEach(x -> l.add(z(x)));
        } else if (sql.startsWith("SELECT tablespace_name, file_name, ROUND(bytes")) {
            bereiche.values().forEach(x -> l.add(z(x.name, x.datei(), zahl(x.mb), zahl(x.hoechstens))));
        } else if (sql.contains("NVL2(p.grantee, 'J', 'N')")) {
            benutzer.forEach((u, mb) -> l.add(z(u, bereiche.containsKey(u + "_DATA") && !u.equals("HAFEN") ? u + "_DATA" : "USERS", "TEMP", "N", mb)));
        } else if (sql.startsWith("SELECT contents, bigfile, block_size, status") && b != null) {
            l.add(z(b.art(), "NO", "8192", "ONLINE"));
        } else if (sql.startsWith("SELECT file_id, file_name, ") && b != null) {
            l.add(z(b.name.equals("KARTEN_DATA") ? "4" : "7", b.datei(), zahl(b.mb), "YES", zahl(b.hoechstens), "50"));
        } else if (sql.contains("FROM dba_free_space WHERE") && b != null) {
            l.add(z(zahl(b.mb - b.belegt)));
        } else if (sql.startsWith("SELECT file_id, block_id, blocks, ")) {
            l.addAll(stuecke);
        } else if (sql.contains("FROM dba_recyclebin")) {
            l.add(z("0", "0"));
        } else if (sql.startsWith("SELECT COUNT(*), ROUND(SUM(DECODE(autoextensible") && b != null) {
            l.add(z("1", zahl(b.hoechstens)));
        } else if (sql.startsWith("SELECT (SELECT status FROM dba_tablespaces") && b != null) {
            l.add(z("ONLINE", "1", zahl(b.mb)));
        } else {
            return null;
        }
        return l;
    }
}
