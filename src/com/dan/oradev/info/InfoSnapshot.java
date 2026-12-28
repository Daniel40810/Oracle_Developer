package com.dan.oradev.info;

import com.dan.oradev.store.AppPaths;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.CRC32;

import static com.dan.oradev.info.InfoReader.v;

/**
 * Schnappschuss eines Schemas für den Vergleich zweier Claude-Infos: sortierte Zeilen „Schlüssel → Wert“, abgeleitet
 * aus dem Gelesenen – ohne eigene Abfragen. Der Schlüssel nennt Art und Objekt ({@code spalte: LIST_ITEMS.NOTES}),
 * der Wert die Merkmale, getrennt durch „ · “. Constraints und Indizes stehen mit ihrem Inhalt im Schlüssel, nicht mit
 * ihrem Namen: Systemnamen ({@code SYS_C…}) wechseln, wenn ein Objekt neu angelegt wird.
 *
 * <p>Nicht im Schnappschuss: Zeilenzahlen, Statistik, belegter Platz, Stand der Sequenzen, Zeitpunkte.</p>
 *
 * <p>Abgelegt wird je Lauf eine Textdatei unter {@code <Datenverzeichnis>/claudeinfo/<Profil-ID>/<SCHEMA>/};
 * die letzten {@link #KEEP} bleiben.</p>
 */
public final class InfoSnapshot {

    /** So viele Schnappschüsse bleiben je Profil und Schema. */
    public static final int KEEP = 20;

    /** Trennt die Merkmale eines Werts. */
    public static final String FIELD = " · ";

    static final String FORMAT = "1";
    private static final String STAMP = "yyyy-MM-dd HH:mm:ss";
    private static final String FILE_STAMP = "yyyy-MM-dd HHmmss";

    private final TreeMap<String, String> entries = new TreeMap<String, String>();
    private String schema = "";
    private String profileName = "";
    private long createdAt;
    private String infoFile = "";
    private File file;

    private InfoSnapshot() { }

    public String getSchema() { return schema; }
    public String getProfileName() { return profileName; }
    public long getCreatedAt() { return createdAt; }
    /** Name der Markdown-Datei, die mit diesem Schnappschuss entstand. */
    public String getInfoFile() { return infoFile; }
    /** Datei des Schnappschusses, {@code null} solange nicht gespeichert. */
    public File getFile() { return file; }
    /** Schlüssel → Wert, sortiert. */
    public Map<String, String> getEntries() { return Collections.unmodifiableMap(entries); }

    /** „13.12.2026 23:10“. */
    public String when() {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date(createdAt));
    }

    // ------------------------------------------------------------------ Aufbau aus dem Gelesenen

    /**
     * Baut den Schnappschuss aus einer gelesenen Claude-Info.
     *
     * @param infoFile Name der Markdown-Datei (für die Auswahl im Dialog), darf leer sein
     */
    public static InfoSnapshot of(InfoReader.Data d, InfoOptions opt, String infoFile) {
        InfoSnapshot s = new InfoSnapshot();
        s.schema = opt.getOwner();
        s.profileName = opt.getProfileName();
        s.createdAt = opt.getCreatedAt();
        s.infoFile = infoFile == null ? "" : infoFile;
        new Builder(s, d, opt).build();
        return s;
    }

    private static final class Builder {
        private final InfoSnapshot s;
        private final InfoReader.Data d;
        private final InfoOptions opt;
        private final InfoModel m;
        private final Map<String, Integer> seen = new HashMap<String, Integer>();

        Builder(InfoSnapshot s, InfoReader.Data d, InfoOptions opt) {
            this.s = s;
            this.d = d;
            this.opt = opt;
            this.m = InfoModel.of(d);
        }

        private void put(String category, String object, List<String> fields) {
            put(category, object, fields.isEmpty() ? "–" : String.join(FIELD, fields));
        }

        private void put(String category, String object, String value) {
            String key = category + ": " + clean(object);
            int n = seen.merge(key, 1, Integer::sum);
            if (n > 1) {
                key = key + " #" + n;
            }
            s.entries.put(key, clean(value));
        }

        void build() {
            environment();
            tables();
            code();
            rights();
            spatial();
            text();
        }

        private void environment() {
            for (String[] r : rows("CI:version").isEmpty() ? rows("CI:version_old") : rows("CI:version")) {
                if (v(r, 0) != null && v(r, 0).startsWith("Oracle Database")) {
                    put("umgebung", "Version", v(r, 0).trim() + FIELD + nz(v(r, 1)));
                }
            }
            Map<String, String> nls = new TreeMap<String, String>();
            for (String[] r : rows("CI:nls")) {
                if (v(r, 0) != null) {
                    nls.put(v(r, 0), v(r, 1));
                }
            }
            if (nls.containsKey("NLS_CHARACTERSET")) {
                put("umgebung", "Zeichensatz", nls.get("NLS_CHARACTERSET") + FIELD + "NCHAR "
                        + nz(nls.get("NLS_NCHAR_CHARACTERSET")) + FIELD + "Längensemantik " + nz(nls.get("NLS_LENGTH_SEMANTICS")));
            }
            for (Map.Entry<String, String> e : nls.entrySet()) {
                String k = e.getKey();
                if (!k.equals("NLS_CHARACTERSET") && !k.equals("NLS_NCHAR_CHARACTERSET")
                        && !k.equals("NLS_LENGTH_SEMANTICS") && !k.equals("NLS_RDBMS_VERSION")) {
                    put("umgebung", k, nz(e.getValue()));
                }
            }
            String mss = null;
            for (String[] r : rows("CI:param")) {
                if ("max_string_size".equalsIgnoreCase(v(r, 0))) {
                    mss = v(r, 1);
                }
            }
            InfoReader.Result probe = d.get("CI:maxstring");
            if (mss == null && probe != null) {
                mss = probe.ok() ? "EXTENDED" : probe.error().contains("ORA-00910") ? "STANDARD" : null;
            }
            if (mss != null) {
                put("umgebung", "MAX_STRING_SIZE", mss.toUpperCase(Locale.ROOT));
            }
        }

        private void tables() {
            for (InfoModel.Table t : m.tables.values()) {
                List<String> f = new ArrayList<String>();
                if (t.partitioned) {
                    f.add("partitioniert" + (t.partitionInfo == null ? "" : " " + t.partitionInfo));
                }
                if (t.iot) {
                    f.add("IOT");
                }
                if (t.temporary) {
                    f.add("temporär" + (t.duration == null ? "" : " " + t.duration));
                }
                if (t.external) {
                    f.add("extern");
                }
                if (t.compression != null && !"DISABLED".equals(t.compression)) {
                    f.add("Komprimierung " + t.compression);
                }
                if (t.comment != null) {
                    f.add("Kommentar: " + t.comment);
                }
                put("tabelle", t.name, f.isEmpty() ? "normal" : String.join(FIELD, f));
                for (InfoModel.Column c : t.columns) {
                    List<String> cf = new ArrayList<String>();
                    cf.add(c.type());
                    cf.add(c.nullable ? "NULL erlaubt" : "NOT NULL");
                    if (c.def != null) {
                        cf.add("Vorgabe " + c.def);
                    }
                    if (c.identity) {
                        cf.add("Identity");
                    }
                    if (c.virtual) {
                        cf.add("virtuell");
                    }
                    if (c.defaultOnNull) {
                        cf.add("DEFAULT ON NULL");
                    }
                    if (c.lob != null) {
                        cf.add(c.lob);
                    }
                    if (c.comment != null) {
                        cf.add("Kommentar: " + c.comment);
                    }
                    put("spalte", t.name + "." + c.name, cf);
                }
                for (InfoModel.Constraint c : t.constraints) {
                    put("constraint", t.name + FIELD + constraintSignature(c, opt.getOwner()), constraintValue(c));
                }
                for (InfoModel.Index x : t.indexes) {
                    if (x.backs != null) {
                        continue;
                    }
                    String sig = "(" + nz(x.columns) + ") " + x.kind();
                    List<String> xf = new ArrayList<String>();
                    xf.add(systemName(x.name) ? "Systemname" : "Name " + x.name);
                    if (x.parameters != null) {
                        xf.add("Parameter " + x.parameters);
                    }
                    if (x.partitioned) {
                        xf.add("partitioniert");
                    }
                    put("index", t.name + FIELD + sig, xf);
                }
            }
        }

        private void code() {
            Map<String, String> sums = new HashMap<String, String>();
            for (String[] r : rows("CI:srclines")) {
                String key = v(r, 1) + " " + v(r, 0);
                sums.put(key, nz(v(r, 2)) + " Zeilen" + (v(r, 3) == null ? "" : FIELD + "Prüfsumme " + crc(v(r, 3))));
                if (!"TRIGGER".equals(v(r, 1))) {
                    put("code", key, sums.get(key));
                }
            }
            for (String[] r : rows("CI:views")) {
                List<String> f = new ArrayList<String>();
                f.add("Spalten " + columnNames(m.otherColumns.get(v(r, 0))));
                f.add("Text " + crc(v(r, 2)));
                if (v(r, 1) != null) {
                    f.add("Kommentar: " + v(r, 1));
                }
                put("view", v(r, 0), f);
            }
            for (String[] r : rows("CI:mviews")) {
                put("mview", v(r, 0), "Refresh " + nz(v(r, 1)) + " " + nz(v(r, 2)) + FIELD + "Aufbau " + nz(v(r, 3))
                        + FIELD + "Abfrage " + crc(v(r, 7)));
            }
            for (InfoModel.Sequence q : m.sequences.values()) {
                if (InfoComposer.spatialHelper(q.name) || q.name.startsWith("ISEQ$$")) {
                    continue;
                }
                put("sequenz", q.name, "Schritt " + nz(q.inc) + FIELD + "Cache " + nz(q.cache) + FIELD + "Bereich "
                        + nz(q.min) + " … " + nz(q.max) + FIELD + ("Y".equals(q.cycle) ? "Zyklus" : "ohne Zyklus")
                        + ("Y".equals(q.order) ? FIELD + "ORDER" : ""));
            }
            for (InfoModel.Trigger g : m.triggers) {
                List<String> f = new ArrayList<String>();
                f.add("Tabelle " + nz(g.table));
                f.add(nz(g.type));
                f.add(nz(g.event));
                f.add(nz(g.status));
                if (g.when != null) {
                    f.add("WHEN " + g.when);
                }
                String sum = sums.get("TRIGGER " + g.name);
                if (sum != null) {
                    f.add(sum);
                }
                put("trigger", g.name, f);
            }
            for (String[] r : rows("CI:synonyms")) {
                put("synonym", v(r, 1), nz(v(r, 2)) + "." + nz(v(r, 3)) + (v(r, 4) == null ? "" : "@" + v(r, 4)));
            }
            for (String[] r : rows("CI:jobs")) {
                List<String> f = new ArrayList<String>();
                f.add(nz(v(r, 1)));
                f.add("TRUE".equals(v(r, 2)) ? "aktiv" : "nicht aktiv");
                if (v(r, 4) != null) {
                    f.add("Zeitplan " + v(r, 4));
                }
                if (v(r, 5) != null) {
                    f.add("Wiederholung " + v(r, 5));
                }
                f.add("Aktion " + crc(v(r, 8)));
                put("job", v(r, 0), f);
            }
            for (String[] r : rows("CI:dblinks")) {
                put("dblink", v(r, 0), nz(v(r, 1)) + " @ " + nz(v(r, 2)));
            }
        }

        private void rights() {
            Set<String> direct = new HashSet<String>();
            Map<String, String> admin = new HashMap<String, String>();
            for (String[] r : rows(opt.isOwn() ? "CI:sysprivs" : "CI:sysprivs_f")) {
                direct.add(v(r, 0));
                admin.put(v(r, 0), v(r, 1));
            }
            Set<String> all = new TreeSet<String>();
            for (String p : direct) {
                if (p != null) {
                    all.add(p);
                }
            }
            if (opt.isOwn()) {
                for (String[] r : rows("CI:sessprivs")) {
                    all.add(v(r, 0));
                }
            }
            for (String p : all) {
                if (p == null) {
                    continue;
                }
                put("recht system", p, direct.contains(p) ? "direkt" + ("YES".equals(admin.get(p)) ? FIELD
                        + "mit ADMIN OPTION" : "") : "über Rolle");
            }
            for (String[] r : rows(opt.isOwn() ? "CI:roles" : "CI:roles_f")) {
                put("recht rolle", v(r, 0), "Admin " + yesNo(v(r, 1)) + FIELD + "Standard " + yesNo(v(r, 2)));
            }
            for (String[] r : rows(opt.isOwn() ? "CI:recd" : "CI:recd_f")) {
                put("recht erhalten", nz(v(r, 0)) + "." + nz(v(r, 1)), nz(v(r, 2)) + FIELD + nz(v(r, 3))
                        + FIELD + "weitergebbar " + yesNo(v(r, 4)));
            }
            for (String[] r : rows(opt.isOwn() ? "CI:made" : "CI:made_f")) {
                put("recht vergeben", nz(v(r, 1)) + " an " + nz(v(r, 0)), nz(v(r, 2)) + FIELD + "weitergebbar "
                        + yesNo(v(r, 3)));
            }
            for (String[] r : rows(opt.isOwn() ? "CI:quotas" : "CI:quotas_f")) {
                long max = InfoReader.n(v(r, 2));
                put("quota", v(r, 0), max < 0 ? "unbegrenzt" : max + " Bytes");
            }
            if (opt.isOwn()) {
                for (String[] r : rows("CI:dirs")) {
                    put("directory", v(r, 0), nz(v(r, 1)));
                }
            }
        }

        private void spatial() {
            Map<String, List<String>> dims = new LinkedHashMap<String, List<String>>();
            Map<String, String> srid = new HashMap<String, String>();
            for (String[] r : rows("CI:sdometa")) {
                String k = nz(v(r, 0)) + "." + nz(v(r, 1));
                srid.put(k, v(r, 2));
                List<String> l = dims.computeIfAbsent(k, x -> new ArrayList<String>());
                if (v(r, 3) != null) {
                    l.add(v(r, 3) + " " + nz(v(r, 4)) + " … " + nz(v(r, 5)) + " / " + nz(v(r, 6)));
                }
            }
            for (Map.Entry<String, List<String>> e : dims.entrySet()) {
                put("geometrie", e.getKey(), "SRID " + (srid.get(e.getKey()) == null ? "–" : srid.get(e.getKey()))
                        + FIELD + (e.getValue().isEmpty() ? "ohne Dimensionen" : String.join("; ", e.getValue())));
            }
        }

        private void text() {
            InfoReader.Result idx = d.get("CI:ctxidx");
            if (idx != null && idx.ok()) {
                InfoSource.Rows rs = idx.rows();
                Map<String, List<String>> objects = new HashMap<String, List<String>>();
                for (String[] r : rows("CI:ctxobj")) {
                    objects.computeIfAbsent(nz(v(r, 0)), x -> new ArrayList<String>()).add(v(r, 1) + "=" + v(r, 2));
                }
                Map<String, StringBuilder> values = new HashMap<String, StringBuilder>();
                for (String[] r : rows("CI:ctxval")) {
                    values.computeIfAbsent(nz(v(r, 0)), x -> new StringBuilder()).append(v(r, 1)).append('.')
                            .append(v(r, 2)).append('=').append(v(r, 3)).append('\n');
                }
                for (int i = 0; i < rs.size(); i++) {
                    String name = rs.get(i, "IDX_NAME");
                    if (name == null) {
                        continue;
                    }
                    List<String> f = new ArrayList<String>();
                    f.add(nz(rs.get(i, "IDX_TABLE")) + "." + nz(rs.get(i, "IDX_TEXT_NAME")));
                    f.add(nz(rs.get(i, "IDX_TYPE")));
                    List<String> o = objects.get(name);
                    if (o != null) {
                        f.add(String.join(", ", o));
                    }
                    StringBuilder vals = values.get(name);
                    if (vals != null) {
                        f.add("Einstellungen " + crc(vals.toString()));
                    }
                    put("textindex", name, f);
                }
            }
            for (String[] r : rows("CI:json")) {
                put("json", nz(v(r, 0)) + "." + nz(v(r, 1)), nz(v(r, 2)) + FIELD + nz(v(r, 3)));
            }
        }

        private List<String[]> rows(String tag) {
            return InfoModel.rows(d, tag);
        }
    }

    /** Inhalt eines Constraints für den Schlüssel: Art, Spalten, Ziel bzw. Bedingung – ohne Namen. */
    static String constraintSignature(InfoModel.Constraint c, String owner) {
        StringBuilder sb = new StringBuilder(c.typeLabel()).append(" (").append(nz(c.columns)).append(")");
        if ("R".equals(c.type)) {
            sb.append(" → ").append(c.rOwner != null && !c.rOwner.equals(owner) ? c.rOwner + "." : "")
                    .append(nz(c.rTable)).append("(").append(nz(c.rColumns)).append(")");
        } else if ("C".equals(c.type) && c.condition != null) {
            sb.append(" ").append(c.condition);
        }
        return sb.toString();
    }

    private static String constraintValue(InfoModel.Constraint c) {
        List<String> f = new ArrayList<String>();
        f.add("GENERATED NAME".equals(c.generated) || systemName(c.name) ? "Systemname" : "Name " + c.name);
        if ("R".equals(c.type) && c.deleteRule != null && !"NO ACTION".equals(c.deleteRule)) {
            f.add("ON DELETE " + c.deleteRule);
        }
        if (!c.state().isEmpty()) {
            f.add(c.state());
        }
        return String.join(FIELD, f);
    }

    static boolean systemName(String name) {
        return name != null && name.matches("SYS_C\\d+");
    }

    private static String columnNames(List<InfoModel.Column> cols) {
        if (cols == null || cols.isEmpty()) {
            return "–";
        }
        List<String> n = new ArrayList<String>();
        for (InfoModel.Column c : cols) {
            n.add(c.name + " " + c.type());
        }
        return String.join(", ", n);
    }

    private static String yesNo(String v) {
        return "YES".equals(v) || "Y".equals(v) ? "ja" : "nein";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** Leerraum zusammengezogen, keine Zeilenumbrüche und Tabulatoren (eine Zeile je Eintrag in der Datei). */
    static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    /** Prüfsumme (CRC32, acht Hex-Ziffern) eines Texts; Zeilenenden und Leerraum am Zeilenende zählen nicht. */
    static String crc(String text) {
        if (text == null) {
            return "–";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\r\n|\r|\n", -1)) {
            sb.append(line.replaceAll("\\s+$", "")).append('\n');
        }
        CRC32 c = new CRC32();
        c.update(sb.toString().trim().getBytes(StandardCharsets.UTF_8));
        return String.format("%08x", c.getValue());
    }

    // ------------------------------------------------------------------ Datei

    /** Ordner der Schnappschüsse eines Profils und Schemas (wird angelegt). */
    public static File dir(String profileId, String schema) {
        File d = dirIn(AppPaths.dataDir(), profileId, schema);
        if (!d.isDirectory()) {
            d.mkdirs();
        }
        return d;
    }

    /** Derselbe Ordner in einem bestimmten Datenverzeichnis, ohne ihn anzulegen; für den MCP-Server, der dort nur liest. */
    public static File dirIn(File dataDir, String profileId, String schema) {
        return new File(new File(new File(dataDir, "claudeinfo"), safe(profileId)), safe(schema));
    }

    private static String safe(String s) {
        String t = s == null ? "" : s.replaceAll("[^A-Za-z0-9_$#.-]", "_");
        return t.isEmpty() ? "_" : t;
    }

    /** Schreibt den Schnappschuss als Textdatei (über eine .tmp-Datei). */
    public void write(File f) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# Claude-Info-Schnappschuss (Oracle_Developer) – Schlüssel und Wert durch Tabulator getrennt\n");
        sb.append("# format: ").append(FORMAT).append('\n');
        sb.append("# schema: ").append(clean(schema)).append('\n');
        sb.append("# profil: ").append(clean(profileName)).append('\n');
        sb.append("# erstellt: ").append(new SimpleDateFormat(STAMP, Locale.ROOT).format(new Date(createdAt))).append('\n');
        sb.append("# info: ").append(clean(infoFile)).append('\n');
        for (Map.Entry<String, String> e : entries.entrySet()) {
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        File tmp = new File(f.getPath() + ".tmp");
        Files.write(tmp.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        file = f;
    }

    /** Liest einen Schnappschuss. */
    public static InfoSnapshot read(File f) throws IOException {
        InfoSnapshot s = new InfoSnapshot();
        s.file = f;
        for (String line : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("# ")) {
                int c = line.indexOf(": ");
                if (c < 0) {
                    continue;
                }
                String k = line.substring(2, c).trim();
                String v = line.substring(c + 2).trim();
                switch (k) {
                    case "schema": s.schema = v; break;
                    case "profil": s.profileName = v; break;
                    case "info": s.infoFile = v; break;
                    case "erstellt":
                        try {
                            s.createdAt = new SimpleDateFormat(STAMP, Locale.ROOT).parse(v).getTime();
                        } catch (ParseException ex) {
                            s.createdAt = f.lastModified();
                        }
                        break;
                    default:
                        break;
                }
                continue;
            }
            int tab = line.indexOf('\t');
            if (tab > 0) {
                s.entries.put(line.substring(0, tab), line.substring(tab + 1));
            }
        }
        if (s.createdAt == 0) {
            s.createdAt = f.lastModified();
        }
        return s;
    }

    /** Speichert unter {@code dir} (Dateiname nach Zeitpunkt) und räumt auf, bis {@link #KEEP} bleiben. */
    public File save(File dir) throws IOException {
        File f = new File(dir, new SimpleDateFormat(FILE_STAMP, Locale.ROOT).format(new Date(createdAt)) + ".txt");
        write(f);
        prune(dir, KEEP);
        return f;
    }

    /** Löscht die ältesten Schnappschüsse, bis höchstens {@code keep} bleiben. */
    static void prune(File dir, int keep) {
        List<File> all = files(dir);
        for (int i = keep; i < all.size(); i++) {
            if (!all.get(i).delete()) {
                all.get(i).deleteOnExit();
            }
        }
    }

    /** Schnappschuss-Dateien eines Ordners, neueste zuerst. */
    static List<File> files(File dir) {
        List<File> out = new ArrayList<File>();
        File[] fs = dir == null ? null : dir.listFiles((x, n) -> n.matches("\\d{4}-\\d{2}-\\d{2} \\d{6}\\.txt"));
        if (fs != null) {
            Collections.addAll(out, fs);
        }
        out.sort((a, b) -> b.getName().compareTo(a.getName()));
        return out;
    }

    /** Eintrag der Auswahl „Vergleich mit“: Datei und Beschriftung, gelesen wird erst bei Bedarf. */
    public static final class Ref {
        private final File file;
        private final String label;

        Ref(File file, String label) {
            this.file = file;
            this.label = label;
        }

        public File getFile() { return file; }

        @Override
        public String toString() { return label; }
    }

    /** Die vorhandenen Schnappschüsse eines Ordners, neueste zuerst, als Einträge für den Dialog. */
    public static List<Ref> list(File dir) {
        List<Ref> out = new ArrayList<Ref>();
        for (File f : files(dir)) {
            String label;
            try {
                InfoSnapshot s = read(f);
                label = "Claude-Info vom " + s.when() + (s.infoFile.isEmpty() ? "" : " (" + s.infoFile + ")");
            } catch (IOException ex) {
                label = f.getName();
            }
            out.add(new Ref(f, label));
        }
        return out;
    }

}
