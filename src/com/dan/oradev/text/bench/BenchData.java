package com.dan.oradev.text.bench;

import com.dan.oradev.geo.Geometry;
import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextData;
import com.dan.oradev.text.TextIndexInfo;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Liest für die Textsuche-Werkbank auf dem Ausführungs-Thread der Sitzung
 * (über {@link SqlRunner#work}). Die Aufrufe der CTX-Pakete laufen als
 * autonome Blöcke aus {@link BenchSql}.
 */
public final class BenchData {

    /** So viele Treffer lädt eine Seite. */
    public static final int PAGE = 200;

    private BenchData() { }

    // ------------------------------------------------------------------ Grundlagen

    /** Bindet die Werte; gibt die angelegten temporären CLOBs zurück (nach der Abfrage mit {@link #free} freigeben). */
    private static List<java.sql.Clob> bind(PreparedStatement ps, List<Object> binds) throws SQLException {
        List<java.sql.Clob> temp = new ArrayList<java.sql.Clob>();
        for (int i = 0; i < binds.size(); i++) {
            Object b = binds.get(i);
            if (b instanceof Integer) {
                ps.setInt(i + 1, (Integer) b);
            } else if (b instanceof BenchSql.LongText) {
                java.sql.Clob c = ps.getConnection().createClob();
                temp.add(c);
                c.setString(1, b.toString());
                ps.setClob(i + 1, c);
            } else {
                ps.setString(i + 1, b == null ? null : b.toString());
            }
        }
        return temp;
    }

    private static void free(List<java.sql.Clob> temp) {
        for (java.sql.Clob c : temp) {
            try {
                c.free();
            } catch (SQLException | RuntimeException ex) {
                // schon frei oder Sitzung weg
            }
        }
    }

    /** Zeilen einer vorbereiteten Anweisung als Text. */
    static List<String[]> query(Connection con, SqlRunner.Watch watch, BenchSql.Prepared p, int max) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        try (PreparedStatement ps = con.prepareStatement(p.getSql())) {
            if (watch != null) {
                watch.statement(ps);
            }
            List<java.sql.Clob> temp = bind(ps, p.getBinds());
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                while (out.size() < max && rs.next()) {
                    String[] r = new String[n];
                    for (int c = 0; c < n; c++) {
                        r[c] = TextData.value(rs, c + 1);
                    }
                    out.add(r);
                }
            } finally {
                free(temp);
            }
        }
        return out;
    }

    /**
     * Wie {@link #query}, die vorletzte Spalte ist aber eine SDO_GEOMETRY: Sie
     * kommt als {@link Geometry} in {@code geometries} (unlesbar: {@code null}),
     * in der Zeile steht dort {@code null}.
     */
    static List<String[]> queryWithGeometry(Connection con, SqlRunner.Watch watch, BenchSql.Prepared p, int max,
            List<Geometry> geometries) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        try (PreparedStatement ps = con.prepareStatement(p.getSql())) {
            if (watch != null) {
                watch.statement(ps);
            }
            List<java.sql.Clob> temp = bind(ps, p.getBinds());
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                while (out.size() < max && rs.next()) {
                    String[] r = new String[n];
                    for (int c = 0; c < n; c++) {
                        if (c == n - 2) {
                            Geometry g = null;
                            try {
                                g = SdoDecoder.decode(rs.getObject(c + 1));
                            } catch (SQLException | RuntimeException | LinkageError ex) {
                                // unlesbare Geometrie: der Treffer bleibt, nur ohne Punkt auf der Karte
                            }
                            geometries.add(g);
                        } else {
                            r[c] = TextData.value(rs, c + 1);
                        }
                    }
                    out.add(r);
                }
            } finally {
                free(temp);
            }
        }
        return out;
    }

    /** Führt einen Block aus, dessen letzter Parameter ein CLOB ist; die übrigen sind Zeichenketten oder Zahlen. */
    static String clobCall(Connection con, SqlRunner.Watch watch, String sql, Object... in) throws SQLException {
        try (CallableStatement cs = con.prepareCall(sql)) {
            if (watch != null) {
                watch.statement(cs);
            }
            for (int i = 0; i < in.length; i++) {
                if (in[i] instanceof Integer) {
                    cs.setInt(i + 1, (Integer) in[i]);
                } else {
                    cs.setString(i + 1, in[i] == null ? null : in[i].toString());
                }
            }
            cs.registerOutParameter(in.length + 1, Types.CLOB);
            cs.execute();
            String s = TextData.text(cs.getClob(in.length + 1));
            return s == null ? "" : s;
        }
    }

    /** Einträge einer CLOB-Antwort (getrennt mit {@link BenchSql#RECORD}). */
    static List<String> records(String clob) {
        List<String> out = new ArrayList<String>();
        if (clob == null || clob.isEmpty()) {
            return out;
        }
        int start = 0;
        for (int i = 0; i < clob.length(); i++) {
            if (clob.charAt(i) == BenchSql.RECORD) {
                out.add(clob.substring(start, i));
                start = i + 1;
            }
        }
        if (start < clob.length()) {
            out.add(clob.substring(start));
        }
        return out;
    }

    static String[] fields(String record, int n) {
        String[] f = record.split(String.valueOf(BenchSql.FIELD), -1);
        return f.length >= n ? f : Arrays.copyOf(f, n);
    }

    // ------------------------------------------------------------------ Indizes und Rahmen

    /** Text-Indizes eines Schemas. */
    public static List<BenchIndex> indexes(Connection con, SqlRunner.Watch watch, String owner) throws SQLException {
        List<BenchIndex> out = new ArrayList<BenchIndex>();
        for (String[] r : TextData.rows(con, watch, BenchSql.indexesSql(owner), 1000)) {
            out.add(BenchIndex.of(r));
        }
        return out;
    }

    /** Ein Text-Index oder {@code null}. */
    public static BenchIndex index(Connection con, SqlRunner.Watch watch, String owner, String name) throws SQLException {
        List<String[]> r = TextData.rows(con, watch, BenchSql.indexSql(owner, name), 1);
        return r.isEmpty() ? null : BenchIndex.of(r.get(0));
    }

    /** Eine Spalte der Tabelle. */
    public static final class Column {
        private final String name;
        private final String type;
        private final int length;
        private final int keyPosition;

        Column(String name, String type, int length, int keyPosition) {
            this.name = name;
            this.type = type == null ? "" : type;
            this.length = length;
            this.keyPosition = keyPosition;
        }

        public String getName() { return name; }
        public String getType() { return type; }
        public int getLength() { return length; }
        /** Stelle im Primärschlüssel ab 1, sonst 0. */
        public int getKeyPosition() { return keyPosition; }

        public boolean isNumber() {
            return type.equals("NUMBER") || type.equals("FLOAT") || type.startsWith("BINARY_");
        }

        public boolean isShort() {
            return (type.equals("VARCHAR2") || type.equals("NVARCHAR2") || type.equals("CHAR") || type.equals("NCHAR"))
                    && length <= 200;
        }

        /** Ob die Spalte als Anzeigespalte taugt (einfacher Wert). */
        public boolean isScalar() {
            return isShort() || isNumber() || type.equals("DATE") || type.startsWith("TIMESTAMP");
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Was die Werkbank zu einem Index braucht: Spalten, Schlüssel, Abschnitte, Thesauri, SQEs, Erklär-Tabelle. */
    public static final class Meta {
        private final List<Column> columns = new ArrayList<Column>();
        private final List<String> keys = new ArrayList<String>();
        private final List<String> displayCandidates = new ArrayList<String>();
        private String display;
        private final List<String> sections = new ArrayList<String>();
        private final List<String[]> sdata = new ArrayList<String[]>();
        private String geometry;
        private final List<String> thesauri = new ArrayList<String>();
        private final List<String> sqes = new ArrayList<String>();
        private String explainProblem;
        private final Map<String, BenchLookup> lookups = new java.util.LinkedHashMap<String, BenchLookup>();
        private final List<BenchGroups.Source> clusterings = new ArrayList<BenchGroups.Source>();

        public List<Column> getColumns() { return columns; }
        /** Spalten des Primärschlüssels in ihrer Reihenfolge (höchstens drei). */
        public List<String> getKeys() { return keys; }
        public List<String> getDisplayCandidates() { return displayCandidates; }
        /** Vorgeschlagene Anzeigespalte oder {@code null}. */
        public String getDisplay() { return display; }
        public List<String> getSections() { return sections; }
        /** SDATA-Abschnitte für die Facetten: Name und Datentyp (VARCHAR2, NUMBER, DATE, RAW). */
        public List<String[]> getSdata() { return sdata; }
        /** Die erste SDO_GEOMETRY-Spalte der Tabelle oder {@code null}: Treffer lassen sich auf die Karte legen. */
        public String getGeometry() { return geometry; }
        public List<String> getThesauri() { return thesauri; }
        public List<String> getSqes() { return sqes; }
        /** Warum EXPLAIN nicht geht, oder {@code null}. */
        public String getExplainProblem() { return explainProblem; }

        /** Anzeigespalten über Fremdschlüssel: Beschriftung („KATEGORIE.NAME“) → Verweis (Phase 28). */
        public Map<String, BenchLookup> getLookups() { return lookups; }

        /** Die Unterabfragen der Verweise für die Suche: Beschriftung → Ausdruck. */
        public Map<String, String> expressions() {
            Map<String, String> m = new java.util.LinkedHashMap<String, String>();
            for (Map.Entry<String, BenchLookup> e : lookups.entrySet()) {
                m.put(e.getKey(), e.getValue().expression());
            }
            return m;
        }

        /** Clustering-Ergebnisse, deren DOCIDs Schlüssel dieser Tabelle sind (Phase 28). */
        public List<BenchGroups.Source> getClusterings() { return clusterings; }

        public Column column(String name) {
            for (Column c : columns) {
                if (c.getName().equals(name)) {
                    return c;
                }
            }
            return null;
        }
    }

    /** Liest den Rahmen eines Index; Teile, die nicht lesbar sind, bleiben leer. */
    public static Meta meta(Connection con, SqlRunner.Watch watch, BenchIndex ix, boolean own, String explainTable)
            throws SQLException {
        Meta m = new Meta();
        List<Column> keyed = new ArrayList<Column>();
        for (String[] r : TextData.rows(con, watch, BenchSql.columnsSql(ix.getTableOwner(), ix.getTable()), 2000)) {
            Column c = new Column(r[0], r[1], parse(r[2]), parse(r[3]));
            m.columns.add(c);
            if (c.getKeyPosition() > 0) {
                keyed.add(c);
            }
        }
        keyed.sort((a, b) -> Integer.compare(a.getKeyPosition(), b.getKeyPosition()));
        for (Column c : keyed) {
            if (m.keys.size() < 3) {
                m.keys.add(c.getName());
            }
        }
        String fallback = null;
        for (Column c : m.columns) {
            // die Textspalte selbst nur, wenn sie kurz ist (z. B. ein Name); lange Texte zeigt der Ausschnitt
            if (m.keys.contains(c.getName()) || !c.isScalar() || (c.getName().equals(ix.getColumn()) && !c.isShort())) {
                continue;
            }
            m.displayCandidates.add(c.getName());
            if (m.display == null && c.isShort() && !c.getType().endsWith("CHAR")) {
                m.display = c.getName();
            } else if (fallback == null && c.isShort() && c.getLength() >= 2) {
                fallback = c.getName();
            }
        }
        if (m.display == null) {
            m.display = fallback;
        }
        lookups(con, watch, ix, m);
        for (Column c : m.columns) {
            if (m.geometry == null && c.getType().toUpperCase(Locale.ROOT).endsWith("SDO_GEOMETRY")) {
                m.geometry = c.getName();
            }
        }
        if (own && ix.getKind() == BenchIndex.Kind.TEXT) {
            try (Statement st = new Statement(con, watch, BenchSql.sectionsSql())) {
                ResultSetMetaData md = st.rs.getMetaData();
                int idxCol = -1;
                int col = -1;
                int typeCol = -1;
                int dataCol = -1;
                for (int c = 1; c <= md.getColumnCount(); c++) {
                    String name = md.getColumnName(c).toUpperCase(Locale.ROOT);
                    if (name.endsWith("IDX_NAME") || name.endsWith("INDEX_NAME")) {
                        idxCol = c;
                    } else if (name.endsWith("SEC_NAME") || name.endsWith("SECTION_NAME")) {
                        col = c;
                    } else if (name.endsWith("SEC_TYPE") || name.endsWith("SECTION_TYPE")) {
                        typeCol = c;
                    } else if (name.endsWith("DATATYPE")) {
                        dataCol = c;
                    }
                }
                Set<String> seen = new LinkedHashSet<String>();
                Set<String> facets = new LinkedHashSet<String>();
                while (idxCol > 0 && col > 0 && st.rs.next()) {
                    String s = st.rs.getString(col);
                    String type = typeCol > 0 ? st.rs.getString(typeCol) : null;
                    if (!ix.getName().equalsIgnoreCase(st.rs.getString(idxCol)) || s == null || s.trim().isEmpty()) {
                        continue;
                    }
                    if (withinSection(type)) {
                        seen.add(s.trim());
                    } else if (facetSection(type) && BenchSql.validSection(s.trim()) && facets.add(s.trim().toUpperCase(Locale.ROOT))) {
                        String dt = dataCol > 0 ? st.rs.getString(dataCol) : null;
                        m.sdata.add(new String[] {s.trim(), dt == null ? "VARCHAR2" : dt.trim().toUpperCase(Locale.ROOT)});
                    }
                }
                m.sections.addAll(seen);
            } catch (SQLException ex) {
                // ohne Abschnitte: WITHIN bleibt ohne Auswahl
            }
        }
        if (ix.getKind() == BenchIndex.Kind.TEXT) {
            try {
                for (String[] r : TextData.rows(con, watch, BenchSql.thesauriSql(), 200)) {
                    m.thesauri.add(r[0]);
                }
            } catch (SQLException ex) {
                // ohne Thesauri
            }
            try {
                for (String[] r : TextData.rows(con, watch, BenchSql.sqesSql(), 200)) {
                    m.sqes.add(r[0]);
                }
            } catch (SQLException ex) {
                // ohne gespeicherte Abfragen
            }
            m.explainProblem = explainProblem(con, watch, explainTable);
            if (m.keys.size() == 1) {
                m.clusterings.addAll(clusterings(con, watch, ix, m.keys.get(0)));
            }
        } else {
            m.explainProblem = "Erklären gibt es nur für CONTEXT- und SEARCH-Indizes";
        }
        return m;
    }

    /** Bis zu dieser Länge (Bytes) zählt eine eigene Anzeigespalte als Kürzel (z. B. TEIL): dann ist der Name über den Verweis besser. */
    static final int NAME_LENGTH = 20;

    /**
     * Anzeigespalten über einspaltige Fremdschlüssel. Ein Verweis wird
     * Vorgabe, wenn die Tabelle keine eigene Anzeigespalte hat oder nur ein
     * Kürzel (höchstens {@value #NAME_LENGTH} Bytes). Ohne Lesbarkeit der
     * Constraints bleibt alles wie vorher.
     */
    private static void lookups(Connection con, SqlRunner.Watch watch, BenchIndex ix, Meta m) {
        List<String[]> rows;
        try {
            rows = TextData.rows(con, watch, BenchSql.lookupsSql(ix.getTableOwner(), ix.getTable()), 100);
        } catch (SQLException ex) {
            return;
        }
        for (String[] r : rows) {
            if (r.length < 5 || r[0] == null || r[4] == null) {
                continue;
            }
            String label = r[2] + "." + r[4];
            if (m.lookups.containsKey(label) || m.column(label) != null) {
                label = r[0] + "." + r[4];
            }
            if (m.lookups.containsKey(label)) {
                continue;
            }
            m.lookups.put(label, new BenchLookup(label, r[0], r[1], r[2], r[3], r[4]));
            m.displayCandidates.add(label);
        }
        if (m.lookups.isEmpty()) {
            return;
        }
        Column own = m.display == null ? null : m.column(m.display);
        if (own == null || own.getLength() <= NAME_LENGTH) {
            m.display = m.lookups.keySet().iterator().next();
        }
    }

    /**
     * Clustering-Ergebnisse im Schema der Tabelle, deren DOCIDs zu {@code key}
     * passen: mindestens {@value BenchGroups#MIN_MATCH} der DOCIDs in der Tabelle,
     * jede Gruppe in der Gruppentabelle, und die Tabelle höchstens doppelt so groß
     * wie das Ergebnis (sonst trifft eine Nummernspalte nur zufällig).
     */
    static List<BenchGroups.Source> clusterings(Connection con, SqlRunner.Watch watch, BenchIndex ix, String key) {
        List<BenchGroups.Source> out = new ArrayList<BenchGroups.Source>();
        String owner = ix.getTableOwner();
        List<String[]> pairs;
        try {
            pairs = TextData.rows(con, watch, BenchSql.clusterCandidatesSql(owner), 50);
        } catch (SQLException ex) {
            return out;
        }
        for (String[] p : pairs) {
            if (p[0] == null || p[1] == null || p[0].equals(p[1])) {
                continue;
            }
            try {
                List<String[]> r = TextData.rows(con, watch, BenchSql.clusterMatchSql(owner, p[0], p[1], ix, key), 1);
                if (r.isEmpty()) {
                    continue;
                }
                long docs = parse(r.get(0)[0]);
                long matched = parse(r.get(0)[1]);
                long unknown = parse(r.get(0)[2]);
                long rows = parse(r.get(0)[3]);
                if (docs > 0 && matched >= BenchGroups.MIN_MATCH * docs && unknown == 0 && rows <= 2 * docs) {
                    out.add(new BenchGroups.Source(owner, p[0], p[1], docs, matched));
                }
            } catch (SQLException ex) {
                // DOCID passt nicht zum Schlüssel (z. B. Text statt Zahl): kein Angebot
            }
        }
        return out;
    }

    /** Ob ein Abschnitt Facetten liefert: nur echte SDATA-Abschnitte (RESULT_SET gruppiert nach ihnen). */
    static boolean facetSection(String type) {
        return type != null && type.trim().equalsIgnoreCase("SDATA");
    }

    /**
     * Facetten einer Abfrage: je SDATA-Abschnitt die Treffer je Wert über
     * {@code CTX_QUERY.RESULT_SET}; bei lokal partitioniertem Index je Partition
     * gelesen und zusammengezählt. Ein Abschnitt, den RESULT_SET nicht gruppieren
     * kann, bricht alle ab – die Werkbank zeigt dann den Fehler in der Pille.
     */
    public static List<BenchFacets.Facet> facets(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q,
            List<String[]> sdata) throws SQLException {
        List<BenchFacets.Facet> out = new ArrayList<BenchFacets.Facet>();
        if (sdata.isEmpty() || ix.getKind() != BenchIndex.Kind.TEXT) {
            return out;
        }
        StringBuilder list = new StringBuilder();
        for (String[] sd : sdata) {
            if (BenchSql.validSection(sd[0])) {
                list.append(list.length() == 0 ? "" : ",").append(sd[0]);
            }
        }
        List<String> parts = ix.isPartitioned() ? partitions(con, watch, ix) : java.util.Collections.<String>singletonList(null);
        long total = 0;
        Map<String, Map<String, Long>> counts = new java.util.HashMap<String, Map<String, Long>>();
        Map<String, String> problems = new java.util.HashMap<String, String>();
        for (String part : parts) {
            for (String rec : records(clobCall(con, watch, BenchSql.facetsCall(), ix.qualified(), q.getText(), list.toString(), part))) {
                String[] f = fields(rec, 3);
                if ("!".equals(f[0])) {
                    problems.put(String.valueOf(f[1]).toUpperCase(Locale.ROOT), brief(f[2]));
                    continue;
                }
                long n = 0;
                try {
                    n = Long.parseLong(f[2].trim());
                } catch (RuntimeException ex) {
                    // ohne Zahl
                }
                if ("*".equals(f[0])) {
                    total += n;
                } else {
                    counts.computeIfAbsent(f[0].toUpperCase(Locale.ROOT), k -> new java.util.LinkedHashMap<String, Long>())
                            .merge(f[1] == null ? "" : f[1], Long.valueOf(n), Long::sum);
                }
            }
        }
        if (problems.size() == sdata.size()) {
            // kein Abschnitt ließ sich zählen: als Fehler der ganzen Pille
            throw new SQLException(problems.values().iterator().next(), "99999", 20000);
        }
        for (String[] sd : sdata) {
            String problem = problems.get(sd[0].toUpperCase(Locale.ROOT));
            if (problem != null) {
                out.add(BenchFacets.failed(sd[0], sd[1], problem));
                continue;
            }
            List<String[]> values = new ArrayList<String[]>();
            Map<String, Long> byValue = counts.get(sd[0].toUpperCase(Locale.ROOT));
            if (byValue != null) {
                for (Map.Entry<String, Long> e : byValue.entrySet()) {
                    values.add(new String[] {e.getKey().isEmpty() ? null : e.getKey(), String.valueOf(e.getValue())});
                }
            }
            out.add(BenchFacets.build(sd[0], sd[1], values, total));
        }
        return out;
    }

    /**
     * Ob WITHIN mit einem Abschnitt dieser Art geht: SDATA und MDATA haben eigene
     * Operatoren, NDATA und STOP-Abschnitte lassen sich nicht eingrenzen.
     */
    static boolean withinSection(String type) {
        if (type == null) {
            return true;
        }
        String t = type.toUpperCase(Locale.ROOT);
        return !(t.contains("SDATA") || t.contains("MDATA") || t.contains("NDATA") || t.contains("STOP"));
    }

    /** Warum die Erklär-Tabelle nicht taugt, oder {@code null}. */
    public static String explainProblem(Connection con, SqlRunner.Watch watch, String table) throws SQLException {
        if (!BenchSql.validTableName(table)) {
            return "„" + table + "“ ist kein einfacher Tabellenname";
        }
        List<String> cols = new ArrayList<String>();
        for (String[] r : TextData.rows(con, watch, BenchSql.explainColumnsSql(table), 100)) {
            cols.add(r[0]);
        }
        if (cols.isEmpty()) {
            return "Die Erklär-Tabelle " + table + " gibt es im eigenen Schema nicht";
        }
        List<String> missing = new ArrayList<String>();
        for (String c : BenchSql.EXPLAIN_COLUMNS) {
            if (!cols.contains(c)) {
                missing.add(c);
            }
        }
        return missing.isEmpty() ? null : "Der Erklär-Tabelle " + table + " fehlen Spalten: " + String.join(", ", missing);
    }

    private static int parse(String s) {
        try {
            return s == null || s.trim().isEmpty() ? 0 : new java.math.BigDecimal(s.trim()).intValue();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Hilfe für SELECT * mit Zugriff auf die Metadaten. */
    private static final class Statement implements AutoCloseable {
        final java.sql.Statement st;
        final ResultSet rs;

        Statement(Connection con, SqlRunner.Watch watch, String sql) throws SQLException {
            st = con.createStatement();
            if (watch != null) {
                watch.statement(st);
            }
            ResultSet r;
            try {
                r = st.executeQuery(sql);
            } catch (SQLException ex) {
                st.close();
                throw ex;
            }
            rs = r;
        }

        @Override
        public void close() throws SQLException {
            try {
                rs.close();
            } finally {
                st.close();
            }
        }
    }

    // ------------------------------------------------------------------ Suche

    /** Eine Seite Treffer. */
    public static final class Hits {
        private final List<String> columns = new ArrayList<String>();
        private final List<Boolean> numeric = new ArrayList<Boolean>();
        private final List<String[]> values = new ArrayList<String[]>();
        private final List<String> rowids = new ArrayList<String>();
        private final List<Geometry> geometries = new ArrayList<Geometry>();
        private String geometryColumn;
        private boolean more;
        private long millis;

        public List<String> getColumns() { return columns; }
        public List<String[]> getValues() { return values; }
        public List<String> getRowids() { return rowids; }
        /** Ob es weitere Treffer gibt. */
        public boolean hasMore() { return more; }
        public long getMillis() { return millis; }
        public int size() { return values.size(); }
        /** Name der Geometriespalte oder {@code null}, wenn die Treffer keine Geometrie tragen. */
        public String getGeometryColumn() { return geometryColumn; }
        /** Geometrie je Treffer (Einträge {@code null} ohne Geometrie); leer ohne Geometriespalte. */
        public List<Geometry> getGeometries() { return geometries; }

        /** Hängt eine weitere Seite an. */
        public void append(Hits next) {
            values.addAll(next.values);
            rowids.addAll(next.rowids);
            geometries.addAll(next.geometries);
            more = next.more;
            millis += next.millis;
        }

        /** Die Treffer als Grid; {@code snippets} füllt die Spalte „Ausschnitt“ (nur bei CONTAINS), sonst leer. */
        public TextData.Table table(boolean withSnippet, List<String> snippets) {
            List<String> names = new ArrayList<String>(columns);
            if (withSnippet) {
                names.add("Ausschnitt");
            }
            TextData.Table t = new TextData.Table(names.toArray(new String[0]));
            for (int i = 0; i < numeric.size(); i++) {
                if (numeric.get(i)) {
                    t.numberColumn(i);
                }
            }
            int snippetAt = withSnippet ? columns.size() : -1;
            if (geometryColumn != null) {
                names.add(geometryColumn);
                t = new TextData.Table(names.toArray(new String[0]));
                for (int i = 0; i < numeric.size(); i++) {
                    if (numeric.get(i)) {
                        t.numberColumn(i);
                    }
                }
                t.geometryColumn(names.size() - 1);
            }
            for (int r = 0; r < values.size(); r++) {
                Object[] row = new Object[names.size()];
                System.arraycopy(values.get(r), 0, row, 0, values.get(r).length);
                if (snippetAt >= 0) {
                    row[snippetAt] = snippets != null && r < snippets.size() ? snippets.get(r) : null;
                }
                if (geometryColumn != null) {
                    row[row.length - 1] = r < geometries.size() ? geometries.get(r) : null;
                }
                t.add(row);
            }
            return t;
        }
    }

    /** Eine Seite Treffer ab {@code offset}; {@code shown}: Schlüssel und Anzeigespalte. */
    public static Hits search(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, List<String> shown, Meta meta,
            int offset, int max) throws SQLException {
        long t0 = System.currentTimeMillis();
        String geo = meta == null ? null : meta.getGeometry();
        BenchSql.Prepared p = BenchSql.searchSql(ix, q, shown, meta == null ? null : meta.expressions(), geo, offset, max + 1);
        return hits(con, watch, p, ix.hasScore(), shown, meta, geo, max, t0);
    }

    /** Die Dokumente einer Clustering-Gruppe als Treffer, nach SCORE der Zuordnung (Phase 28). */
    public static Hits groupHits(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchGroups.Source s, int cluster,
            List<String> shown, Meta meta, int offset, int max) throws SQLException {
        long t0 = System.currentTimeMillis();
        String geo = meta.getGeometry();
        BenchSql.Prepared p = BenchSql.groupHitsSql(ix, s, meta.getKeys().get(0), cluster, shown, meta.expressions(), geo,
                offset, max + 1);
        return hits(con, watch, p, true, shown, meta, geo, max, t0);
    }

    private static Hits hits(Connection con, SqlRunner.Watch watch, BenchSql.Prepared p, boolean score, List<String> shown,
            Meta meta, String geo, int max, long t0) throws SQLException {
        Hits h = new Hits();
        h.geometryColumn = geo;
        if (score) {
            h.columns.add("Score");
            h.numeric.add(Boolean.TRUE);
        }
        for (String s : shown) {
            h.columns.add(s);
            Column c = meta == null ? null : meta.column(s);
            h.numeric.add(c != null && c.isNumber());
        }
        List<Geometry> geos = new ArrayList<Geometry>();
        List<String[]> rows = geo == null ? query(con, watch, p, max + 1) : queryWithGeometry(con, watch, p, max + 1, geos);
        int keep = geo == null ? 1 : 2;
        for (int i = 0; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (h.values.size() == max) {
                h.more = true;
                break;
            }
            h.values.add(Arrays.copyOf(r, r.length - keep));
            h.rowids.add(r[r.length - 1]);
            if (geo != null) {
                h.geometries.add(geos.get(i));
            }
        }
        h.millis = System.currentTimeMillis() - t0;
        return h;
    }

    /** Ausschnitte (KWIC) für die Treffer; bei Fehlern leer. */
    public static List<String> snippets(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, List<String> rowids)
            throws SQLException {
        if (rowids.isEmpty() || ix.getKind() != BenchIndex.Kind.TEXT) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<String>();
        // in Gruppen, damit die Liste der ROWIDs in eine Zeichenkette passt
        for (int from = 0; from < rowids.size(); from += 500) {
            List<String> part = rowids.subList(from, Math.min(rowids.size(), from + 500));
            List<String> got = records(clobCall(con, watch, BenchSql.snippetsCall(), String.join(",", part), ix.qualified(),
                    q.getText()));
            // INPATH/HASPATH markiert CTX_DOC nicht: dann mit WITHIN bzw. nur den Wörtern
            for (String mq : BenchSql.markQueries(q.getText())) {
                if (anyMarked(got, "«")) {
                    break;
                }
                got = records(clobCall(con, watch, BenchSql.snippetsCall(), String.join(",", part), ix.qualified(), mq));
            }
            for (int i = 0; i < part.size(); i++) {
                out.add(i < got.size() ? got.get(i) : "");
            }
        }
        return out;
    }

    /**
     * Zahl der Treffer: bei CONTAINS über CTX_QUERY.COUNT_HITS, sonst (und
     * wenn COUNT_HITS die Abfrage nicht nimmt) über COUNT(*) mit derselben Bedingung.
     */
    public static long count(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q) throws SQLException {
        if (ix.getKind() == BenchIndex.Kind.TEXT) {
            try {
                if (!ix.isPartitioned()) {
                    return countHits(con, watch, ix, q, null);
                }
                // lokal partitioniert: COUNT_HITS je Partition, zusammengezählt
                long sum = 0;
                for (String p : partitions(con, watch, ix)) {
                    sum += countHits(con, watch, ix, q, p);
                }
                return sum;
            } catch (SQLException ex) {
                // z. B. Abfrage-Vorlage: zählen wie die Suche
            }
        }
        return countRows(con, watch, ix, q);
    }

    /** CTX_QUERY.COUNT_HITS, bei {@code part} für eine Index-Partition. */
    public static long countHits(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, String part)
            throws SQLException {
        try (CallableStatement cs = con.prepareCall(BenchSql.countHitsCall())) {
            if (watch != null) {
                watch.statement(cs);
            }
            cs.registerOutParameter(1, Types.NUMERIC);
            cs.setString(2, ix.qualified());
            cs.setString(3, q.getText());
            cs.setString(4, part);
            cs.execute();
            return cs.getLong(1);
        }
    }

    /** Partitionen eines lokal partitionierten Index; sonst leer. */
    public static List<String> partitions(Connection con, SqlRunner.Watch watch, BenchIndex ix) throws SQLException {
        List<String> out = new ArrayList<String>();
        if (!ix.isPartitioned()) {
            return out;
        }
        for (String[] r : query(con, watch, BenchSql.partitionsSql(ix), 100000)) {
            out.add(r[0]);
        }
        return out;
    }

    /**
     * Partition für Erklären bei lokal partitioniertem Index: die des
     * gewählten Treffers, sonst die erste; {@code null}, wenn nicht partitioniert.
     */
    public static String explainPartition(Connection con, SqlRunner.Watch watch, BenchIndex ix, String rowid) throws SQLException {
        if (!ix.isPartitioned()) {
            return null;
        }
        if (rowid != null) {
            try {
                List<String[]> r = query(con, watch, BenchSql.hitPartitionSql(ix, rowid), 1);
                if (!r.isEmpty() && r.get(0)[0] != null) {
                    return r.get(0)[0];
                }
            } catch (SQLException ex) {
                // dann die erste Partition
            }
        }
        List<String> parts = partitions(con, watch, ix);
        return parts.isEmpty() ? null : parts.get(0);
    }

    /** Zahl der Zeilen, die die Suche liefert (wie {@code SELECT COUNT(*)} mit derselben Bedingung). */
    public static long countRows(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q) throws SQLException {
        List<String[]> r = query(con, watch, BenchSql.countSql(ix, q), 1);
        return r.isEmpty() || r.get(0)[0] == null ? 0 : Long.parseLong(r.get(0)[0].trim());
    }

    // ------------------------------------------------------------------ Einzelner Treffer

    /** Ganzer Text mit Fundstellen zwischen CHR(1) und CHR(2) (CTX_DOC.MARKUP). */
    public static String markup(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, String rowid)
            throws SQLException {
        return marked(con, watch, ix, q, rowid)[0];
    }

    /**
     * Wie {@link #markup}, dazu die Abfrage, mit der markiert wurde: bei
     * INPATH/HASPATH (markiert CTX_DOC nicht) die erste Ersatzabfrage aus
     * {@link BenchSql#markQueries}, die etwas markiert; sonst {@code null}.
     */
    public static String[] marked(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, String rowid)
            throws SQLException {
        String s = clobCall(con, watch, BenchSql.markupCall(), ix.qualified(), rowid, q.getText());
        if (s.indexOf('\u0001') >= 0) {
            return new String[] {s, null};
        }
        for (String mq : BenchSql.markQueries(q.getText())) {
            String m = clobCall(con, watch, BenchSql.markupCall(), ix.qualified(), rowid, mq);
            if (m.indexOf('\u0001') >= 0) {
                return new String[] {m, mq};
            }
        }
        return new String[] {s, null};
    }

    private static boolean anyMarked(List<String> texts, String mark) {
        for (String t : texts) {
            if (t != null && t.contains(mark)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Kurze Fehlermeldung: die erste Zeile, bei Oracle Text statt des
     * nichtssagenden „ORA-20000: Oracle Text-Fehler:“ die DRG-Zeilen.
     */
    public static String brief(String message) {
        if (message == null || message.trim().isEmpty()) {
            return "";
        }
        String[] lines = message.trim().split("\\r?\\n");
        String first = lines[0].trim();
        List<String> drg = new ArrayList<String>();
        for (String l : lines) {
            String t = l.trim();
            if (t.startsWith("DRG-") && drg.size() < 2) {
                drg.add(t);
            }
        }
        if (drg.isEmpty() || first.startsWith("DRG-")) {
            return first;
        }
        String code = first.matches("^ORA-\\d{5}.*") ? first.substring(0, 9) + ": " : "";
        return code + String.join(" · ", drg);
    }

    /** Der Text eines Dokuments ohne CTX_DOC (CATSEARCH, MATCHES, JSON; JSON hübsch eingerückt, wenn möglich). */
    public static String document(Connection con, SqlRunner.Watch watch, BenchIndex ix, String rowid) throws SQLException {
        if (ix.getKind() == BenchIndex.Kind.JSON) {
            try {
                List<String[]> r = query(con, watch, BenchSql.documentSql(ix, rowid, true), 1);
                return r.isEmpty() || r.get(0)[0] == null ? "" : r.get(0)[0];
            } catch (SQLException ex) {
                // nicht hübsch: wie gespeichert
            }
        }
        List<String[]> r = query(con, watch, BenchSql.documentSql(ix, rowid, false), 1);
        return r.isEmpty() || r.get(0)[0] == null ? "" : r.get(0)[0];
    }

    /** Klartext eines Dokuments über CTX_DOC.FILTER (auch PDF, Word, HTML ohne Tags). */
    public static String plainText(Connection con, SqlRunner.Watch watch, BenchIndex ix, String rowid) throws SQLException {
        return clobCall(con, watch, BenchSql.filterCall(), ix.qualified(), rowid);
    }

    /** Die Gruppen eines Clustering-Ergebnisses; Blätter markiert, Obergruppen eingetragen. */
    public static List<BenchGroups.Group> groups(Connection con, SqlRunner.Watch watch, BenchGroups.Source s) throws SQLException {
        List<BenchGroups.Group> out = new ArrayList<BenchGroups.Group>();
        for (String[] r : TextData.rows(con, watch, BenchSql.groupsSql(s), 5000)) {
            out.add(new BenchGroups.Group((int) parse(r[0]), r[1], r[2], parse(r[3]), parseDouble(r[4]),
                    r[5] == null ? 0 : (int) parse(r[5]), parse(r[6])));
        }
        return BenchGroups.link(out);
    }

    private static double parseDouble(String s) {
        try {
            return s == null ? 0 : Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * Eine Zeile einer Regeltabelle mit Klassifikator (BLOB): ihre Spalten, die
     * Größe des Modells, Klassifikator und Merkmale des Index. Der BLOB selbst ist
     * binär und nicht lesbar.
     */
    public static TextData.Table model(Connection con, SqlRunner.Watch watch, BenchIndex ix, Meta meta, String rowid,
            boolean own) throws SQLException {
        TextData.Table t = new TextData.Table("Eigenschaft", "Wert");
        List<String> cols = new ArrayList<String>();
        for (Column c : meta.getColumns()) {
            if (c.isScalar()) {
                cols.add(c.getName());
            }
        }
        List<String[]> r = query(con, watch, BenchSql.modelSql(ix, cols, rowid), 1);
        if (r.isEmpty()) {
            t.note("Zeile nicht gefunden", true);
            return t;
        }
        for (int i = 0; i < cols.size(); i++) {
            t.add(cols.get(i), r.get(0)[i]);
        }
        String bytes = r.get(0)[cols.size()];
        t.add("Modell (" + ix.getColumn() + ")", bytes == null ? "leer – die Zeile steht nur für ihre Kategorie"
                : String.format(Locale.GERMANY, "%,d Bytes", parse(bytes)) + " · binär, nicht lesbar");
        try {
            // wo das gelernte Modell steht (SVM_CLASSIFIER: eine eigene Zeile, CAT_ID -1, TYPE 1)
            for (String[] m : TextData.rows(con, watch, BenchSql.modelRowsSql(ix, cols), 5)) {
                StringBuilder where = new StringBuilder();
                for (int i = 0; i < cols.size(); i++) {
                    where.append(where.length() == 0 ? "" : " · ").append(cols.get(i)).append(' ').append(m[i] == null ? "NULL" : m[i]);
                }
                t.add("Gelerntes Modell", where + ": " + String.format(Locale.GERMANY, "%,d Bytes", parse(m[cols.size()]))
                        + " · binär, nicht lesbar");
            }
        } catch (SQLException ex) {
            // ohne Angabe
        }
        if (own) {
            try {
                for (String[] o : TextData.rows(con, watch, BenchSql.indexObjectsSql(ix.getName()), 20)) {
                    if (o[0] != null && o[0].toUpperCase(Locale.ROOT).contains("CLASSIFIER")) {
                        t.add("Klassifikator", o[1]);
                    }
                }
            } catch (SQLException ex) {
                // ohne Angabe
            }
        }
        try {
            List<String[]> f = TextData.rows(con, watch, "SELECT COUNT(*) FROM " + com.dan.oradev.sql.Sql.ident(ix.getOwner(),
                    "DR$" + ix.getName() + "$I"), 1);
            t.add("Merkmale im Index", f.isEmpty() ? null : f.get(0)[0] + " (DR$" + ix.getName() + "$I, im Objektbaum unter „Wörter“)");
        } catch (SQLException ex) {
            // Hilfstabelle nicht lesbar
        }
        t.note("Gelerntes Modell (CTX_CLS.TRAIN): MATCHES wendet es an; die Werkbank zeigt nur seine Eckdaten", false);
        return t;
    }

    /** Wörter eines Dokuments, wie sie im Index liegen (CTX_DOC.TOKENS): Nr, Wort, Stelle, Länge. */
    public static TextData.Table tokens(Connection con, SqlRunner.Watch watch, BenchIndex ix, String rowid) throws SQLException {
        TextData.Table t = new TextData.Table("Nr", "Wort", "Stelle", "Länge");
        t.numberColumn(0);
        t.numberColumn(2);
        t.numberColumn(3);
        int n = 0;
        for (String rec : records(clobCall(con, watch, BenchSql.tokensCall(), ix.qualified(), rowid))) {
            String[] f = fields(rec, 3);
            t.add(++n, f[0], f[1], f[2]);
        }
        t.note(n + (n == 1 ? " Wort" : " Wörter") + " im Index (CTX_DOC.TOKENS)", false);
        return t;
    }

    /**
     * Erklärbaum (CTX_QUERY.EXPLAIN) als Zeilen für den Plan-Graph:
     * id, parent_id, operation, options, Position (im Feld des Besitzers,
     * das die Karte nicht zeigt), object_name, alias, cost, rows
     * (= cardinality), … – 18 Felder, wie {@code PlanModel.of} sie liest.
     */
    public static List<String[]> explain(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, String table)
            throws SQLException {
        return explain(con, watch, ix, q, table, null);
    }

    /** Erklärbaum; {@code part}: Index-Partition bei lokal partitioniertem Index, sonst {@code null}. */
    public static List<String[]> explain(Connection con, SqlRunner.Watch watch, BenchIndex ix, BenchQuery q, String table,
            String part) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        for (String rec : records(clobCall(con, watch, BenchSql.explainCall(table), ix.qualified(), q.getText(), part))) {
            String[] f = fields(rec, 7);
            String[] r = new String[18];
            r[0] = f[0];
            r[1] = f[1] == null || f[1].isEmpty() ? null : f[1];
            r[2] = f[2];
            r[3] = f[3];
            r[4] = f[5];
            r[5] = f[4];
            r[6] = "";
            r[7] = "";
            r[8] = f[6];
            out.add(r);
        }
        return out;
    }

    // ------------------------------------------------------------------ Vorschläge

    /** Vorschläge zum Wort: Wortanfang ($I), Nachbarn (BROWSE_WORDS), ähnliche Wörter, Synonyme. Spalten Art, Wort, Dokumente. */
    public static TextData.Table suggestions(Connection con, SqlRunner.Watch watch, BenchIndex ix, boolean own, String word,
            boolean similar, String thesaurus) {
        TextData.Table t = new TextData.Table("Art", "Wort", "Dokumente");
        t.numberColumn(2);
        List<String> problems = new ArrayList<String>();
        if (word == null || word.trim().isEmpty()) {
            t.note("Ein Wort ins Abfragefeld schreiben: Vorschläge gelten dem Wort vor der Schreibmarke", false);
            return t;
        }
        String w = word.trim();
        TextIndexInfo info = new TextIndexInfo(ix.getOwner(), ix.getName(), ix.getIndexType(), ix.isPartitioned(),
                ix.getTableOwner(), ix.getTable(), ix.getColumn(), own);
        if (similar && ix.getKind() == BenchIndex.Kind.TEXT) {
            try {
                List<String> tables = TextCatalog.wordTables(TextData.auxTables(con, watch, info));
                if (!tables.isEmpty()) {
                    for (String[] r : TextData.rows(con, watch, BenchSql.similarSql(ix.getOwner(), tables, w, 10), 10)) {
                        t.add("ähnlich", r[0], r[1]);
                    }
                }
            } catch (SQLException ex) {
                problems.add("ähnliche Wörter: " + brief(ex.getMessage()));
            }
        }
        try {
            TextData.Table words = TextData.words(con, watch, info, w, 15);
            for (int i = 0; i < words.getRowCount(); i++) {
                t.add("beginnt so", words.text(i, 0), words.text(i, 1));
            }
        } catch (SQLException ex) {
            problems.add("Wortanfang: " + brief(ex.getMessage()));
        }
        if (ix.getKind() == BenchIndex.Kind.TEXT) {
            try {
                for (String[] f : neighbours(con, watch, ix, w, 10)) {
                    t.add("Nachbar", f[0], f[1]);
                }
            } catch (SQLException ex) {
                problems.add("BROWSE_WORDS: " + brief(ex.getMessage()));
            }
        }
        if (thesaurus != null && !thesaurus.isEmpty()) {
            try {
                List<String[]> r = query(con, watch, new BenchSql.Prepared(BenchSql.synonymsSql(), Arrays.<Object>asList(w, thesaurus)), 1);
                for (String s : synonyms(r.isEmpty() ? null : r.get(0)[0])) {
                    if (!s.equalsIgnoreCase(w)) {
                        t.add("Synonym (" + thesaurus + ")", s, null);
                    }
                }
            } catch (SQLException ex) {
                problems.add("Thesaurus: " + brief(ex.getMessage()));
            }
        }
        String note = t.getRowCount() + " Vorschläge zu „" + w + "“";
        t.note(problems.isEmpty() ? note : note + " – " + String.join("; ", problems), !problems.isEmpty());
        return t;
    }

    /**
     * Nachbarn eines Worts aus BROWSE_WORDS (Wort, Dokumente). Bei lokal
     * partitioniertem Index je Partition gelesen, Dokumente zusammengezählt
     * und die {@code num} Wörter um das Wort herum genommen.
     */
    static List<String[]> neighbours(Connection con, SqlRunner.Watch watch, BenchIndex ix, String word, int num)
            throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        if (!ix.isPartitioned()) {
            for (String rec : records(clobCall(con, watch, BenchSql.browseCall(), ix.qualified(), word, Integer.valueOf(num), null))) {
                out.add(fields(rec, 2));
            }
            return out;
        }
        java.util.TreeMap<String, Long> all = new java.util.TreeMap<String, Long>();
        for (String p : partitions(con, watch, ix)) {
            for (String rec : records(clobCall(con, watch, BenchSql.browseCall(), ix.qualified(), word, Integer.valueOf(num), p))) {
                String[] f = fields(rec, 2);
                long n = 0;
                try {
                    n = Long.parseLong(f[1].trim());
                } catch (RuntimeException ex) {
                    // ohne Zahl
                }
                all.merge(f[0], Long.valueOf(n), Long::sum);
            }
        }
        List<String> words = new ArrayList<String>(all.keySet());
        int at = 0;
        String seed = word.toUpperCase(Locale.ROOT);
        while (at < words.size() && words.get(at).toUpperCase(Locale.ROOT).compareTo(seed) < 0) {
            at++;
        }
        int from = Math.max(0, Math.min(at - num / 2, words.size() - num));
        for (int i = from; i < Math.min(words.size(), from + num); i++) {
            out.add(new String[] {words.get(i), String.valueOf(all.get(words.get(i)))});
        }
        return out;
    }

    /** Zerlegt {@code {A}|{B}} aus CTX_THES.SYN in die Wörter. */
    public static List<String> synonyms(String syn) {
        List<String> out = new ArrayList<String>();
        if (syn == null) {
            return out;
        }
        for (String part : syn.split("\\|")) {
            String s = part.trim();
            if (s.startsWith("{") && s.endsWith("}")) {
                s = s.substring(1, s.length() - 1);
            }
            if (!s.isEmpty() && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Beispiele

    /** Beispiele aus CTX_BEISPIEL, wenn das eigene Schema die Tabelle hat; sonst leer. */
    public static List<BenchExample> examples(Connection con, SqlRunner.Watch watch) throws SQLException {
        List<BenchExample> out = new ArrayList<BenchExample>();
        List<String[]> exists = TextData.rows(con, watch, BenchSql.examplesExistSql(), 1);
        if (exists.isEmpty() || exists.get(0)[0] == null || "0".equals(exists.get(0)[0].trim())) {
            return out;
        }
        for (String[] r : TextData.rows(con, watch, BenchSql.examplesSql(), 10000)) {
            out.add(BenchExample.of(r));
        }
        return out;
    }
}
