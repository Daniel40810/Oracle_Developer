package com.dan.oradev.text;

import com.dan.oradev.geo.Geometry;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Liest die Inhalte der Oracle-Text-Ansichten über JDBC. Alle Methoden laufen
 * auf dem Ausführungs-Thread einer Sitzung ({@link SqlRunner#work}) und lesen
 * nur. Was eine Sicht nicht hergibt (fremdes Schema, fehlende Rechte), wird
 * zur Zeile oder zum Hinweis, nicht zum Abbruch.
 */
public final class TextData {

    /** Ergebnis für ein Grid im Speicher, dazu ein Hinweis für die Pillenleiste. */
    public static final class Table {
        private final List<ResultCursor.Column> columns = new ArrayList<ResultCursor.Column>();
        private final List<Cell[]> rows = new ArrayList<Cell[]>();
        private String note = "";
        private boolean noteError;

        public Table(String... names) {
            for (String n : names) {
                columns.add(new ResultCursor.Column(n, "VARCHAR2", Types.VARCHAR));
            }
        }

        public void numberColumn(int index) {
            ResultCursor.Column c = columns.get(index);
            columns.set(index, new ResultCursor.Column(c.getName(), "NUMBER", Types.NUMERIC));
        }

        /** Macht eine Spalte zur Geometriespalte; ihre Werte sind {@link Geometry} oder {@code null}. */
        public void geometryColumn(int index) {
            ResultCursor.Column c = columns.get(index);
            columns.set(index, new ResultCursor.Column(c.getName(), "MDSYS.SDO_GEOMETRY", Types.STRUCT));
        }

        public void add(Object... values) {
            Cell[] row = new Cell[columns.size()];
            for (int i = 0; i < row.length; i++) {
                Object v = i < values.length ? values[i] : null;
                if (v instanceof Cell) {
                    row[i] = (Cell) v;
                } else if (v instanceof Geometry) {
                    row[i] = new Cell((Geometry) v);
                } else if (v == null || v.toString().isEmpty()) {
                    row[i] = Cell.NULL;
                } else if (columns.get(i).getSqlType() == Types.NUMERIC) {
                    row[i] = new Cell(v.toString(), Cell.Kind.NUMBER);
                } else {
                    row[i] = new Cell(v.toString(), Cell.Kind.TEXT);
                }
            }
            rows.add(row);
        }

        public List<ResultCursor.Column> getColumns() { return columns; }
        public List<Cell[]> getRows() { return rows; }
        public int getRowCount() { return rows.size(); }

        /** Text einer Zelle (für Tests und die Statuszeile). */
        public String text(int row, int column) {
            return rows.get(row)[column].getText();
        }

        public String getNote() { return note; }
        public boolean isNoteError() { return noteError; }

        public void note(String text, boolean error) {
            note = text;
            noteError = error;
        }

        /** Als Cursor für das Grid; {@code owner} ist der Abschnitt, dem das Ergebnis gehört. */
        public ResultCursor cursor(Object owner) {
            return ResultCursor.memory(owner, columns, rows);
        }
    }

    /** Deutsche Namen der häufigsten Eigenschaften aus {@code CTX_USER_INDEXES} und {@code ALL_INDEXES}. */
    private static final Map<String, String> LABELS = new HashMap<String, String>();

    static {
        String[] pairs = {
            "IDX_NAME", "Name", "IDX_TABLE_OWNER", "Tabellenbesitzer", "IDX_TABLE", "Tabelle", "IDX_TEXT_NAME", "Spalte",
            "IDX_KEY_NAME", "Schlüssel", "IDX_TYPE", "Art", "IDX_STATUS", "Status", "IDX_DOCID_COUNT", "Dokumente",
            "IDX_LANGUAGE_COLUMN", "Sprachspalte", "IDX_FORMAT_COLUMN", "Formatspalte", "IDX_FORMAT_COLUMNS", "Formatspalte",
            "IDX_CHARSET_COLUMN", "Zeichensatzspalte", "IDX_SYNC_TYPE", "Synchronisierung", "IDX_SYNC_INTERVAL", "Intervall",
            "IDX_SYNC_JOBNAME", "Job (gehört CTXSYS)", "IDX_SYNC_MEMORY", "Speicher für SYNC", "IDX_SYNC_PARA_DEGREE",
            "Parallelität beim SYNC", "IDX_ID", "Interne Nummer", "IDX_OPTION", "Optionen", "IDX_CONFIGURATION_COLUMN",
            "Konfigurationsspalte", "IDX_MAINTENANCE", "Pflege",
            "INDEX_NAME", "Name", "INDEX_TYPE", "Art", "TABLE_OWNER", "Tabellenbesitzer", "TABLE_NAME", "Tabelle",
            "ITYP_OWNER", "Indextyp-Besitzer", "ITYP_NAME", "Indextyp", "PARAMETERS", "Parameter", "STATUS", "Status",
            "DOMIDX_STATUS", "Domain-Status", "DOMIDX_OPSTATUS", "Domain-Betrieb", "PARTITIONED", "Partitioniert",
            "LAST_ANALYZED", "Statistik vom", "TABLESPACE_NAME", "Tablespace"
        };
        for (int i = 0; i < pairs.length; i += 2) {
            LABELS.put(pairs[i], pairs[i + 1]);
        }
    }

    /** Bedeutung der Hilfstabellen nach ihrer Endung. */
    private static final Map<String, String> AUX = new HashMap<String, String>();

    static {
        AUX.put("I", "Wörter mit ihren Fundstellen");
        AUX.put("X", "Index über die Wörter");
        AUX.put("K", "Dokumentnummer → Zeile");
        AUX.put("R", "Zeile → Dokumentnummer");
        AUX.put("N", "gelöschte Dokumente bis zum OPTIMIZE");
        AUX.put("C", "wartende Änderungen (COMPATIBLE ≥ 20)");
        AUX.put("G", "Zwischenstufe für schnelle Änderungen");
        AUX.put("S", "SDATA-Werte");
        AUX.put("D", "Dokumentdaten");
        AUX.put("U", "Aktualisierungen");
    }

    private TextData() { }

    // ------------------------------------------------------------------ Grundlagen

    /** Alle Zeilen einer Abfrage als Text; CLOBs werden gelesen. */
    public static List<String[]> rows(Connection con, SqlRunner.Watch watch, String sql, int max) throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        try (Statement st = con.createStatement()) {
            if (watch != null) {
                watch.statement(st);
            }
            try (ResultSet rs = st.executeQuery(sql)) {
                int n = rs.getMetaData().getColumnCount();
                while (rs.next() && out.size() < max) {
                    String[] r = new String[n];
                    for (int c = 0; c < n; c++) {
                        r[c] = value(rs, c + 1);
                    }
                    out.add(r);
                }
            }
        }
        return out;
    }

    /** Wert einer Spalte als Text; CLOBs werden gelesen. */
    public static String value(ResultSet rs, int c) throws SQLException {
        int t = rs.getMetaData().getColumnType(c);
        if (t == Types.CLOB || t == Types.NCLOB) {
            Clob cl = rs.getClob(c);
            return text(cl);
        }
        return rs.getString(c);
    }

    /** Inhalt eines CLOB (danach freigegeben) oder {@code null}. */
    public static String text(Clob cl) throws SQLException {
        if (cl == null) {
            return null;
        }
        try {
            long len = cl.length();
            return len == 0 ? "" : cl.getSubString(1, (int) Math.min(len, Integer.MAX_VALUE));
        } finally {
            cl.free();
        }
    }

    /** Erste Zeile einer Fehlermeldung. */
    public static String first(Exception ex) {
        String m = ex.getMessage() == null ? ex.toString() : ex.getMessage().trim();
        int nl = m.indexOf('\n');
        return nl < 0 ? m : m.substring(0, nl).trim();
    }

    /** Ein Bericht aus {@code CTX_REPORT} als Text. */
    static String report(Connection con, SqlRunner.Watch watch, String function, String argument) throws SQLException {
        try (CallableStatement cs = con.prepareCall(TextCatalog.reportCall(function))) {
            if (watch != null) {
                watch.statement(cs);
            }
            cs.registerOutParameter(1, Types.CLOB);
            cs.setString(2, argument);
            cs.execute();
            String s = text(cs.getClob(1));
            return s == null ? "" : s;
        }
    }

    // ------------------------------------------------------------------ Text-Index

    /** Hilfstabellen eines Index; leer, wenn sie nicht lesbar sind. */
    public static List<String[]> auxTables(Connection con, SqlRunner.Watch watch, TextIndexInfo info) throws SQLException {
        return rows(con, watch, TextCatalog.auxTablesSql(info.getOwner(), info.getName()), 1000);
    }

    /**
     * Übersicht: Eigenschaften des Index (gestürzt), seine Bausteine und
     * Hilfstabellen. Spalten Bereich, Eigenschaft, Wert.
     */
    public static Table overview(Connection con, SqlRunner.Watch watch, TextIndexInfo info) throws SQLException {
        Table t = new Table("Bereich", "Eigenschaft", "Wert");
        t.add("Index", "Name", info.qualified());
        t.add("Index", "Indextyp", "CTXSYS." + info.getIndexType());
        t.add("Index", "Tabelle", info.getTableOwner() + "." + info.getTable()
                + (info.getColumns() == null ? "" : " (" + info.getColumns() + ")"));
        if (info.isPartitioned()) {
            t.add("Index", "Partitioniert", "lokal, eine Index-Partition je Tabellenpartition");
        }
        String sql = TextCatalog.indexPropertiesSql(info.getOwner(), info.getName(), info.isOwn());
        try (Statement st = con.createStatement()) {
            if (watch != null) {
                watch.statement(st);
            }
            try (ResultSet rs = st.executeQuery(sql)) {
                ResultSetMetaData md = rs.getMetaData();
                if (rs.next()) {
                    for (int c = 1; c <= md.getColumnCount(); c++) {
                        String col = md.getColumnName(c).toUpperCase(Locale.ROOT);
                        String v = value(rs, c);
                        if (v == null || v.isEmpty() || "IDX_NAME".equals(col) || "INDEX_NAME".equals(col)
                                || "OWNER".equals(col) || "IDX_OWNER".equals(col)) {
                            continue;
                        }
                        String label = LABELS.containsKey(col) ? LABELS.get(col) : col;
                        t.add(info.isOwn() ? "CTX_USER_INDEXES" : "ALL_INDEXES", label, v.trim());
                    }
                }
            }
        } catch (SQLException ex) {
            t.add("Index", "Eigenschaften nicht lesbar", first(ex));
        }
        if (info.isOwn()) {
            try {
                List<String[]> objects = rows(con, watch, TextCatalog.indexObjectsSql(info.getName()), 200);
                List<String[]> values = rows(con, watch, TextCatalog.indexValuesSql(info.getName()), 1000);
                for (String[] o : objects) {
                    boolean any = false;
                    for (String[] v : values) {
                        if (eq(v[0], o[0]) && eq(v[1], o[1])) {
                            t.add("Baustein", o[0] + " · " + o[1], v[2] + " = " + (v[3] == null ? "" : v[3]));
                            any = true;
                        }
                    }
                    if (!any) {
                        t.add("Baustein", o[0] + " · " + o[1], "");
                    }
                }
            } catch (SQLException ex) {
                t.add("Baustein", "nicht lesbar", first(ex));
            }
        }
        try {
            for (String[] a : auxTables(con, watch, info)) {
                String name = a[0];
                int d = name.lastIndexOf('$');
                String meaning = d < 0 ? "" : AUX.get(name.substring(d + 1));
                t.add("Hilfstabelle", name, meaning == null ? "" : meaning);
            }
        } catch (SQLException ex) {
            t.add("Hilfstabelle", "nicht lesbar", first(ex));
        }
        t.note(info.isOwn() ? "Eigenschaften, Bausteine und Hilfstabellen des Index"
                : "Fremdes Schema: Eigenschaften aus ALL_INDEXES, Bausteine nur für den Besitzer", false);
        return t;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /**
     * Häufigste Wörter aus den {@code $I}-Tabellen; {@code filter}: Wörter, die
     * so anfangen. Spalten Wort, Dokumente.
     */
    public static Table words(Connection con, SqlRunner.Watch watch, TextIndexInfo info, String filter, int max)
            throws SQLException {
        Table t = new Table("Wort", "Dokumente");
        t.numberColumn(1);
        List<String> tables;
        try {
            tables = TextCatalog.wordTables(auxTables(con, watch, info));
        } catch (SQLException ex) {
            t.note("Hilfstabellen nicht lesbar: " + first(ex), true);
            return t;
        }
        if (tables.isEmpty()) {
            t.note("Keine Wörtertabelle ($I) sichtbar" + (info.isOwn() ? "" : " – fremdes Schema ohne Leserecht"), true);
            return t;
        }
        List<String> standard = new ArrayList<String>();
        List<String> features = new ArrayList<String>();
        String catalog = null;
        String catalogType = null;
        for (String table : tables) {
            List<String> cols = new ArrayList<String>();
            for (String[] r : rows(con, watch, TextCatalog.columnsSql(info.getOwner(), table), 100)) {
                cols.add(r[0]);
            }
            if (cols.contains("TOKEN_TEXT") && cols.contains("TOKEN_COUNT") && cols.contains("TOKEN_TYPE")) {
                standard.add(table);
            } else if (cols.contains("FEATURE_TEXT") && cols.contains("FEATURE_COUNT")) {
                features.add(table);
            } else if (cols.contains("DR$TOKEN") && catalog == null) {
                catalog = table;
                catalogType = cols.contains("DR$TOKEN_TYPE") ? "DR$TOKEN_TYPE" : null;
            }
        }
        String sql;
        String note;
        if (!standard.isEmpty()) {
            sql = TextCatalog.wordsSql(info.getOwner(), standard, filter, max);
            note = "Wörter mit der Zahl ihrer Dokumente" + (standard.size() > 1 ? " aus " + standard.size() + " Partitionen" : "");
        } else if (!features.isEmpty()) {
            sql = TextCatalog.featureWordsSql(info.getOwner(), features, filter, max);
            note = "Regel-Index mit Klassifikator (SVM): Merkmale des gelernten Modells mit FEATURE_COUNT";
        } else if (catalog != null) {
            sql = catalogWordsSql(info.getOwner(), catalog, catalogType, filter, max);
            note = "Katalog-Index: Einträge je Wort";
        } else {
            t.note("Aufbau der Wörtertabelle unbekannt", true);
            return t;
        }
        try {
            for (String[] r : rows(con, watch, sql, max)) {
                t.add(r[0], r[1]);
            }
            t.note(t.getRowCount() == 0 ? (filter == null || filter.isEmpty() ? "Keine Wörter im Index"
                    : "Kein Wort fängt mit „" + filter.trim() + "“ an") : note, false);
        } catch (SQLException ex) {
            t.note("Wörter nicht lesbar: " + first(ex), true);
        }
        return t;
    }

    /** Wörter eines CTXCAT-Index (andere Spalten als bei CONTEXT). */
    static String catalogWordsSql(String owner, String table, String typeColumn, String filter, int max) {
        StringBuilder w = new StringBuilder();
        if (typeColumn != null) {
            w.append(" WHERE ").append(typeColumn).append(" = 0");
        }
        if (filter != null && !filter.trim().isEmpty()) {
            w.append(w.length() == 0 ? " WHERE " : " AND ").append("dr$token LIKE ")
                    .append(com.dan.oradev.sql.Sql.lit(TextCatalog.likeEscaped(filter.trim().toUpperCase(Locale.ROOT)) + "%"))
                    .append(" ESCAPE '\\'");
        }
        return "SELECT dr$token AS \"Wort\", COUNT(*) AS \"Dokumente\" FROM "
                + com.dan.oradev.sql.Sql.ident(owner, table) + w
                + " GROUP BY dr$token ORDER BY 2 DESC, 1 FETCH FIRST " + max + " ROWS ONLY";
    }

    /** Wartende Zeilen ({@code CTX_USER_PENDING} und {@code $C}) und Fehler. Spalten Art, Partition, Zeile, Zeit, Text. */
    public static Table pending(Connection con, SqlRunner.Watch watch, TextIndexInfo info) throws SQLException {
        Table t = new Table("Art", "Partition", "Zeile / Schlüssel", "Zeit", "Text");
        int waiting = 0;
        long inC = 0;
        int errors = 0;
        List<String> problems = new ArrayList<String>();
        if (info.isOwn()) {
            try {
                for (String[] r : rows(con, watch, TextCatalog.pendingSql(info.getName()), 5000)) {
                    t.add("wartet", r[0], r[1], r[2], "");
                    waiting++;
                }
            } catch (SQLException ex) {
                problems.add("CTX_USER_PENDING: " + first(ex));
            }
        }
        try {
            for (String table : TextCatalog.pendingTables(auxTables(con, watch, info))) {
                List<String[]> c = rows(con, watch, TextCatalog.countSql(info.getOwner(), table), 1);
                long n = c.isEmpty() || c.get(0)[0] == null ? 0 : Long.parseLong(c.get(0)[0]);
                inC += n;
                t.add("wartet ($C)", partitionOf(table, info.getName()), table, "", n + (n == 1 ? " Eintrag" : " Einträge"));
            }
        } catch (SQLException ex) {
            problems.add("$C-Tabellen: " + first(ex));
        }
        if (info.isOwn()) {
            try {
                for (String[] r : rows(con, watch, TextCatalog.errorsSql(info.getName()), 5000)) {
                    t.add("Fehler", "", r[1], r[0], r[2]);
                    errors++;
                }
            } catch (SQLException ex) {
                problems.add("CTX_USER_INDEX_ERRORS: " + first(ex));
            }
        }
        String summary = waiting + " wartend laut CTX_USER_PENDING, " + inC + " in $C, " + errors + " Fehler";
        if (!info.isOwn()) {
            summary = inC + " in $C; Warteliste und Fehler sieht nur der Besitzer";
        }
        if (!problems.isEmpty()) {
            t.note(summary + " – " + String.join("; ", problems), true);
        } else {
            t.note(summary, errors > 0);
        }
        return t;
    }

    /** Nummer der Partition aus {@code DR$NAME#0001$C} (seit 18c) oder {@code DR#NAME0001$C}; leer bei {@code DR$NAME$C}. */
    public static String partitionOf(String table, String index) {
        for (String prefix : new String[] {"DR$" + index + "#", "DR#" + index}) {
            if (table.startsWith(prefix)) {
                int d = table.lastIndexOf('$');
                return d > prefix.length() ? table.substring(prefix.length(), d) : "";
            }
        }
        return "";
    }

    /** Bericht: {@code DESCRIBE_INDEX} und {@code INDEX_SIZE}. */
    public static String report(Connection con, SqlRunner.Watch watch, TextIndexInfo info) {
        StringBuilder sb = new StringBuilder();
        String q = info.qualified();
        for (String[] part : Arrays.asList(new String[] {"describe_index", "Beschreibung (CTX_REPORT.DESCRIBE_INDEX)"},
                new String[] {"index_size", "Größe (CTX_REPORT.INDEX_SIZE)"})) {
            sb.append("-- ").append(part[1]).append('\n');
            try {
                sb.append(report(con, watch, part[0], q).trim());
            } catch (SQLException ex) {
                sb.append("-- nicht verfügbar: ").append(first(ex));
            }
            sb.append("\n\n");
        }
        return sb.toString().trim() + "\n";
    }

    /** Skript zum Nachbauen ({@code CREATE_INDEX_SCRIPT}). */
    public static String script(Connection con, SqlRunner.Watch watch, TextIndexInfo info) throws SQLException {
        return report(con, watch, "create_index_script", info.qualified()).trim() + "\n";
    }

    /** Partitionsnamen eines lokalen Index in ihrer Reihenfolge. */
    public static List<String> partitions(Connection con, SqlRunner.Watch watch, String owner, String name)
            throws SQLException {
        List<String> out = new ArrayList<String>();
        for (String[] r : rows(con, watch, TextCatalog.partitionNamesSql(owner, name), 10000)) {
            out.add(r[0]);
        }
        return out;
    }

    // ------------------------------------------------------------------ Andere Objekte

    /** Thesaurus als Text im Format von ctxload ({@code CTX_THES.EXPORT_THESAURUS}). */
    public static String thesaurus(Connection con, SqlRunner.Watch watch, String owner, String name, boolean own)
            throws SQLException {
        try (CallableStatement cs = con.prepareCall(TextCatalog.thesaurusExportCall())) {
            if (watch != null) {
                watch.statement(cs);
            }
            cs.setString(1, name);
            cs.registerOutParameter(2, Types.CLOB);
            cs.execute();
            String s = text(cs.getClob(2));
            return s == null ? "" : s;
        }
    }

    /** Skript zum Neuanlegen einer Präferenz mit ihren Attributen. */
    public static String preferenceScript(Connection con, SqlRunner.Watch watch, String owner, String name, boolean own)
            throws SQLException {
        List<String[]> pre = rows(con, watch, TextCatalog.preferenceSql(owner, name, own), 1);
        if (pre.isEmpty()) {
            return "-- Präferenz " + name + " nicht gefunden\n";
        }
        List<String[]> attrs = rows(con, watch, TextCatalog.preferenceValuesSql(owner, name, own), 1000);
        return TextCatalog.preferenceScript(name, pre.get(0)[1], attrs);
    }
}
