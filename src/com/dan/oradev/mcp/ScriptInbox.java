package com.dan.oradev.mcp;

import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.gdal.Json;
import com.dan.oradev.sql.SqlStatement;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Der Eingang für Skripte von Claude: Der MCP-Server legt je Skript eine Datei in {@code ~/.oracledeveloper/eingang}, Oracle_Developer
 * meldet sie und nimmt sie heraus, wenn der Benutzer sie öffnet. Zwischen beiden gibt es sonst keine Verbindung, darum wartet ein Skript
 * auch, während das Programm zu ist.
 *
 * <p>Der Ordner liegt außerhalb von {@code %APPDATA%}: Was ein von Claude Desktop gestartetes Programm dort schreibt, sieht
 * Oracle_Developer nicht ({@link McpJournal}).</p>
 */
public final class ScriptInbox {

    /** Mehr Skripte warten nicht zugleich. */
    public static final int MAX_WAITING = 20;
    /** Größtes Skript, das der Server annimmt. */
    public static final int MAX_CHARS = 200000;
    public static final int MAX_TITLE = 80;

    /** Größere Dateien stammen nicht vom Server; ein Zeichen braucht in JSON höchstens sechs Byte. */
    private static final long MAX_BYTES = MAX_CHARS * 6L + 10000;
    private static final String SUFFIX = ".json";
    /** So viele Arten von Anweisungen nennt {@link #describe}. */
    private static final int MAX_VERBS = 8;

    /** Ein wartendes Skript. */
    public static final class Script {
        private final String id;
        private final String title;
        private final String sql;
        private final String profileId;
        private final String connection;
        private final long time;

        Script(String id, String title, String sql, String profileId, String connection, long time) {
            this.id = id;
            this.title = title;
            this.sql = sql;
            this.profileId = profileId;
            this.connection = connection;
            this.time = time;
        }

        public String getTitle() { return title; }
        public String getSql() { return sql; }

        /** Das Profil, für das Claude das Skript geschrieben hat. */
        public String getProfileId() { return profileId; }

        /** Name dieses Profils, als das Skript ankam. */
        public String getConnection() { return connection; }

        public long getTime() { return time; }
    }

    private final File dir;
    /** Schon gelesene Dateien; eine Datei ändert sich nach dem Ablegen nicht mehr. */
    private final Map<String, Script> known = new LinkedHashMap<String, Script>();
    private final Set<String> broken = new HashSet<String>();
    private final Set<String> taken = new HashSet<String>();
    private final List<String> news = new ArrayList<String>();

    public ScriptInbox(File dir) {
        this.dir = dir;
    }

    public static File dirIn(File home) {
        return new File(McpJournal.serverDir(home), "eingang");
    }

    public File getDir() { return dir; }

    // ------------------------------------------------------------------ Server

    /**
     * Legt ein Skript ab. Es erscheint erst unter seinem Namen, wenn es ganz geschrieben ist.
     *
     * @throws IOException auch dann, wenn schon {@link #MAX_WAITING} warten
     */
    synchronized void put(String title, String sql, ConnectionProfile p) throws IOException {
        Files.createDirectories(dir.toPath());
        if (names().length >= MAX_WAITING) {
            throw new IOException("Es warten schon " + MAX_WAITING + " Skripte. Der Benutzer muss erst welche öffnen oder verwerfen.");
        }
        long now = System.currentTimeMillis();
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("titel", title);
        m.put("verbindung", p.getName());
        m.put("profil", p.getId());
        m.put("zeit", now);
        m.put("sql", sql);
        String name = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date(now)) + "-" + UUID.randomUUID().toString().substring(0, 8);
        File tmp = new File(dir, name + ".tmp");
        File target = new File(dir, name + SUFFIX);
        Files.write(tmp.toPath(), JsonWriter.write(m).getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp.toPath(), target.toPath());
        }
    }

    // ------------------------------------------------------------------ Oracle_Developer

    /** Die wartenden Skripte, ältestes zuerst. Legt nichts an. */
    public synchronized List<Script> list() {
        List<Script> out = new ArrayList<Script>();
        List<String> names = Arrays.asList(names());
        known.keySet().retainAll(names);
        broken.retainAll(names);
        for (String n : names) {
            if (taken.contains(n) || broken.contains(n)) {
                continue;
            }
            Script s = known.get(n);
            if (s == null) {
                s = read(n);
                if (s == null) {
                    continue;
                }
                known.put(n, s);
            }
            out.add(s);
        }
        return out;
    }

    /** Was seit dem letzten Aufruf an unlesbaren Dateien dazugekommen ist, je eine Meldung. */
    public synchronized List<String> problems() {
        List<String> out = new ArrayList<String>(news);
        news.clear();
        return out;
    }

    /**
     * Nimmt ein Skript heraus.
     *
     * @return {@code false}, wenn es schon weg ist, etwa weil ein zweites Fenster es geöffnet hat
     */
    public synchronized boolean take(Script s) {
        if (!taken.add(s.id)) {
            return false;
        }
        known.remove(s.id);
        try {
            return Files.deleteIfExists(new File(dir, s.id).toPath());
        } catch (IOException ex) {
            // Die Datei hält gerade jemand fest. Gelesen ist sie; in diesem Programmlauf erscheint sie nicht wieder.
            news.add(s.id + " ließ sich nicht löschen: " + ex.getMessage());
            return true;
        }
    }

    private String[] names() {
        String[] n = dir.list((d, name) -> name.endsWith(SUFFIX));
        if (n == null) {
            return new String[0];
        }
        Arrays.sort(n);
        return n;
    }

    private Script read(String name) {
        File f = new File(dir, name);
        try {
            if (f.length() > MAX_BYTES) {
                throw new IllegalArgumentException("zu groß");
            }
            Object o = Json.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            String sql = Json.text(o, "sql");
            if (sql == null || sql.trim().isEmpty()) {
                throw new IllegalArgumentException("ohne SQL");
            }
            Double time = Json.number(o, "zeit");
            String title = cleanTitle(Json.text(o, "titel"));
            String connection = Json.text(o, "verbindung");
            return new Script(name, title.isEmpty() ? "Skript" : title, sql, Json.text(o, "profil"), connection == null ? "?" : connection,
                    time == null ? f.lastModified() : time.longValue());
        } catch (IOException ex) {
            // gerade gesperrt oder eben geöffnet: beim nächsten Nachsehen noch einmal
            return null;
        } catch (IllegalArgumentException | StackOverflowError ex) {
            broken.add(name);
            news.add(f.getPath() + " ist kein Skript von Claude: " + ex.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------ Texte

    /**
     * Ein Titel in einer Zeile. Ohne spitze Klammer am Anfang, denn mit {@code <html>} fingen Reiter und Menüs an, ihn als Seite zu
     * setzen und Bilder darin zu laden.
     */
    static String cleanTitle(String title) {
        String t = title == null ? "" : title.replaceAll("[\\s\\p{Cntrl}]+", " ").replaceFirst("^[\\s<]+", "").trim();
        return t.length() <= MAX_TITLE ? t : t.substring(0, MAX_TITLE - 1).trim() + "…";
    }

    /** „3 Anweisungen: CREATE TABLE, INSERT (2)“; gezählt vom Programm, nicht von Claude behauptet. */
    public static String describe(List<SqlStatement> statements) {
        Map<String, Integer> verbs = new LinkedHashMap<String, Integer>();
        for (SqlStatement s : statements) {
            verbs.merge(s.getVerb().isEmpty() ? "?" : s.getVerb(), 1, Integer::sum);
        }
        StringBuilder sb = new StringBuilder().append(statements.size()).append(statements.size() == 1 ? " Anweisung: " : " Anweisungen: ");
        int n = 0;
        for (Map.Entry<String, Integer> e : verbs.entrySet()) {
            if (n == MAX_VERBS) {
                return sb.append(", …").toString();
            }
            sb.append(n++ == 0 ? "" : ", ").append(e.getKey()).append(e.getValue() == 1 ? "" : " (" + e.getValue() + ")");
        }
        return sb.toString();
    }
}
