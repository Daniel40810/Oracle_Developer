package com.dan.oradev.text.bench;

import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SQL und PL/SQL der Textsuche-Werkbank (Phase 22). Die Suche läuft als
 * Abfrage mit Bindewerten; jeder Aufruf der CTX-Pakete läuft als autonomer
 * Block mit COMMIT am Ende, damit in der Sitzung des Worksheets keine
 * Transaktion offen bleibt. EXPLAIN schreibt in die Erklär-Tabelle und
 * räumt im selben Block wieder ab.
 */
public final class BenchSql {

    /** Trennt Einträge in den CLOB-Antworten der Blöcke. */
    public static final char RECORD = '\u001E';
    /** Trennt Felder innerhalb eines Eintrags. */
    public static final char FIELD = '\t';
    /** Spalte mit der ROWID am Ende jeder Trefferzeile; die Werkbank zeigt sie nicht. */
    public static final String RID = "RID__";
    /** Alias der Geometriespalte in der Suche (für die Karte). */
    public static final String GEO = "GEO__";
    /** Vorgabe für die Erklär-Tabelle (in CTX_DEMO angelegt). */
    public static final String EXPLAIN_TABLE = "CTX_ERKLAERUNG";
    /** Spalten, die eine Erklär-Tabelle für CTX_QUERY.EXPLAIN haben muss. */
    public static final List<String> EXPLAIN_COLUMNS = Collections.unmodifiableList(Arrays.asList(
            "EXPLAIN_ID", "ID", "PARENT_ID", "OPERATION", "OPTIONS", "OBJECT_NAME", "POSITION", "CARDINALITY"));

    private static final Pattern SIMPLE = Pattern.compile("[A-Z][A-Z0-9_$#]*");

    private BenchSql() { }

    /** Eine Anweisung mit ihren Bindewerten (String oder Integer) in der Reihenfolge der Fragezeichen. */
    public static final class Prepared {
        private final String sql;
        private final List<Object> binds;

        Prepared(String sql, List<Object> binds) {
            this.sql = sql;
            this.binds = Collections.unmodifiableList(new ArrayList<Object>(binds));
        }

        public String getSql() { return sql; }
        public List<Object> getBinds() { return binds; }

        @Override
        public String toString() {
            return sql + " " + binds;
        }
    }

    // ------------------------------------------------------------------ Katalog

    private static String firstColumn(String i) {
        return "(SELECT MIN(c.column_name) KEEP (DENSE_RANK FIRST ORDER BY c.column_position) FROM all_ind_columns c"
                + " WHERE c.index_owner = " + i + ".owner AND c.index_name = " + i + ".index_name)";
    }

    private static String indexes(String where) {
        return "SELECT i.owner, i.index_name, i.ityp_name, i.table_owner, i.table_name,\n"
                + "       " + firstColumn("i") + " AS spalte,\n"
                + "       i.partitioned,\n"
                + "       (SELECT COUNT(*) FROM all_tab_columns t\n"
                + "         WHERE t.owner = i.table_owner AND t.table_name = i.table_name AND t.column_name = " + firstColumn("i") + "\n"
                + "           AND (t.data_type = 'JSON' OR EXISTS (SELECT 1 FROM all_json_columns j WHERE j.owner = t.owner\n"
                + "                AND j.table_name = t.table_name AND j.column_name = t.column_name))) AS json\n"
                + "  FROM all_indexes i\n"
                + " WHERE " + where + " AND i.ityp_owner = 'CTXSYS'\n"
                + " ORDER BY i.index_name";
    }

    /** Text-Indizes eines Schemas; Zeilen für {@link BenchIndex#of(String[])}. */
    public static String indexesSql(String owner) {
        return indexes("i.owner = " + Sql.lit(owner));
    }

    /** Ein Text-Index (auch eines fremden Schemas). */
    public static String indexSql(String owner, String name) {
        return indexes("i.owner = " + Sql.lit(owner) + " AND i.index_name = " + Sql.lit(name));
    }

    /** Spalten der Tabelle mit Typ, Länge und Stelle im Primärschlüssel. */
    public static String columnsSql(String owner, String table) {
        return "SELECT c.column_name, c.data_type, c.data_length,\n"
                + "       (SELECT MIN(cc.position) FROM all_constraints k JOIN all_cons_columns cc\n"
                + "            ON cc.owner = k.owner AND cc.constraint_name = k.constraint_name\n"
                + "         WHERE k.owner = c.owner AND k.table_name = c.table_name AND k.constraint_type = 'P'\n"
                + "           AND cc.column_name = c.column_name) AS pk\n"
                + "  FROM all_tab_columns c\n"
                + " WHERE c.owner = " + Sql.lit(owner) + " AND c.table_name = " + Sql.lit(table) + "\n"
                + " ORDER BY c.column_id";
    }

    /** Abschnitte eines eigenen Index für WITHIN (alle Spalten; der Name steht in der Spalte …SECTION_NAME). */
    /**
     * Abschnitte aller eigenen Text-Indizes. Ohne WHERE, weil die Spalten je
     * Version anders heißen (21c: ISC_IDX_NAME, ISC_SEC_TYPE, ISC_SEC_NAME);
     * gefiltert wird beim Lesen.
     */
    public static String sectionsSql() {
        return "SELECT * FROM ctx_user_index_sections";
    }

    public static String thesauriSql() {
        return "SELECT ths_name FROM ctx_user_thesauri ORDER BY ths_name";
    }

    public static String sqesSql() {
        return "SELECT sqe_name FROM ctx_user_sqes ORDER BY sqe_name";
    }

    /** Spalten einer Tabelle des angemeldeten Benutzers (Prüfung der Erklär-Tabelle). */
    public static String explainColumnsSql(String table) {
        return "SELECT column_name FROM user_tab_columns WHERE table_name = " + Sql.lit(table) + " ORDER BY column_id";
    }

    /** Ob der Name als Erklär-Tabelle taugt: einfacher Bezeichner in Großschrift. */
    public static boolean validTableName(String name) {
        return name != null && name.length() <= 128 && SIMPLE.matcher(name).matches();
    }

    public static String explainTableScript(String table) {
        return "-- Erklär-Tabelle für CTX_QUERY.EXPLAIN (Oracle_Developer, Textsuche-Werkbank)\n"
                + "-- Läuft erst, wenn du es ausführst. Die Werkbank schreibt hinein und räumt sofort wieder ab.\n"
                + "CREATE TABLE " + table.toLowerCase(Locale.ROOT) + " (\n"
                + "  explain_id   VARCHAR2(30),\n"
                + "  id           NUMBER,\n"
                + "  parent_id    NUMBER,\n"
                + "  operation    VARCHAR2(30),\n"
                + "  options      VARCHAR2(30),\n"
                + "  object_name  VARCHAR2(255),\n"
                + "  position     NUMBER,\n"
                + "  cardinality  NUMBER\n"
                + ");\n";
    }

    public static String examplesExistSql() {
        return "SELECT COUNT(*) FROM user_tables WHERE table_name = 'CTX_BEISPIEL'";
    }

    public static String examplesSql() {
        return "SELECT nr, modul, thema, titel, index_name, abfrage, erwartet_min, erwartet_max, pflicht, erklaerung"
                + " FROM ctx_beispiel ORDER BY nr";
    }

    // ------------------------------------------------------------------ Suche

    private static String col(String column) {
        return "t." + Sql.name(column);
    }

    /** Die Suchbedingung; Bindewerte kommen in {@code binds}. {@code label}: mit Label 1 für SCORE/MATCH_SCORE. */
    static String condition(BenchIndex ix, BenchQuery q, boolean label, List<Object> binds) {
        String c = col(ix.getColumn());
        switch (ix.getKind()) {
            case CATALOG:
                // Suche als Bindewert; die Bedingung (Strukturteil mit ORDER BY) als Literal, wie dokumentiert
                binds.add(q.getText());
                return "CATSEARCH(" + c + ", ?, " + (q.getCondition() == null ? "NULL" : Sql.lit(q.getCondition())) + ") > 0";
            case RULE:
                binds.add(q.getText());
                return "MATCHES(" + c + ", ?" + (label ? ", 1" : "") + ") > 0";
            case JSON:
                return "JSON_TEXTCONTAINS(" + c + ", " + Sql.lit(q.getPath()) + ", " + Sql.lit(q.getText()) + ")";
            default:
                binds.add(q.getText());
                return "CONTAINS(" + c + ", ?" + (label ? ", 1" : "") + ") > 0";
        }
    }

    private static String from(BenchIndex ix) {
        return Sql.ident(ix.getTableOwner(), ix.getTable()) + " t";
    }

    /**
     * Eine Seite Treffer: Score (bei CONTAINS und MATCHES), die gezeigten
     * Spalten und zuletzt die ROWID als {@link #RID}.
     */
    public static Prepared searchSql(BenchIndex ix, BenchQuery q, List<String> shown, int offset, int max) {
        return searchSql(ix, q, shown, null, offset, max);
    }

    /**
     * Eine Seite Treffer; mit {@code geometry} kommt die Geometriespalte der
     * Tabelle als {@link #GEO} vor der ROWID mit (für die Karte).
     */
    public static Prepared searchSql(BenchIndex ix, BenchQuery q, List<String> shown, String geometry, int offset, int max) {
        List<Object> binds = new ArrayList<Object>();
        StringBuilder sb = new StringBuilder("SELECT ");
        String score = ix.getKind() == BenchIndex.Kind.RULE ? "MATCH_SCORE(1)" : "SCORE(1)";
        if (ix.hasScore()) {
            sb.append(score).append(" AS \"Score\", ");
        }
        for (String s : shown) {
            sb.append(col(s)).append(", ");
        }
        if (geometry != null) {
            sb.append(col(geometry)).append(" AS ").append(GEO).append(", ");
        }
        sb.append("ROWIDTOCHAR(t.ROWID) AS ").append(RID).append("\n  FROM ").append(from(ix))
                .append("\n WHERE ").append(condition(ix, q, ix.hasScore(), binds));
        if (ix.hasScore()) {
            sb.append("\n ORDER BY ").append(score).append(" DESC, t.ROWID");
        }
        sb.append("\nOFFSET ? ROWS FETCH NEXT ? ROWS ONLY");
        binds.add(Integer.valueOf(offset));
        binds.add(Integer.valueOf(max));
        return new Prepared(sb.toString(), binds);
    }

    /** Zahl der Zeilen, die die Suche liefert (bei CONTAINS ohne Label, sonst gleich). */
    public static Prepared countSql(BenchIndex ix, BenchQuery q) {
        List<Object> binds = new ArrayList<Object>();
        String c = condition(ix, q, false, binds);
        return new Prepared("SELECT COUNT(*) FROM " + from(ix) + " WHERE " + c, binds);
    }

    /** Text eines Dokuments für die Vorschau ohne CTX_DOC (CATSEARCH, MATCHES, JSON); JSON hübsch eingerückt. */
    public static Prepared documentSql(BenchIndex ix, String rowid, boolean pretty) {
        String c = col(ix.getColumn());
        String what = pretty ? "JSON_SERIALIZE(" + c + " RETURNING CLOB PRETTY)" : c;
        return new Prepared("SELECT " + what + " FROM " + from(ix) + " WHERE t.ROWID = CHARTOROWID(?)",
                Collections.<Object>singletonList(rowid));
    }

    // ------------------------------------------------------------------ CTX-Pakete (autonome Blöcke)

    /** Trefferzahl: Parameter 1 Ergebnis (NUMBER), 2 Index, 3 Abfrage, 4 Partition (oder NULL). */
    public static String countHitsCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "BEGIN\n"
                + "  ? := ctx_query.count_hits(index_name => ?, text_query => ?, exact => TRUE, part_name => ?);\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Ausschnitte: 1 ROWIDs mit Komma, 2 Index, 3 Abfrage, 4 Ergebnis (CLOB, je Zeile ein Eintrag mit {@link #RECORD}). */
    public static String snippetsCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_ids  VARCHAR2(32767) := ?;\n"
                + "  l_idx  VARCHAR2(400) := ?;\n"
                + "  l_q    VARCHAR2(32767) := ?;\n"
                + "  l_out  CLOB;\n"
                + "  l_pos  PLS_INTEGER := 1;\n"
                + "  l_next PLS_INTEGER;\n"
                + "  l_s    VARCHAR2(32767);\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  ctx_doc.set_key_type('ROWID');\n"
                + "  WHILE l_pos <= NVL(LENGTH(l_ids), 0) LOOP\n"
                + "    l_next := INSTR(l_ids, ',', l_pos);\n"
                + "    IF l_next = 0 THEN\n"
                + "      l_next := LENGTH(l_ids) + 1;\n"
                + "    END IF;\n"
                + "    BEGIN\n"
                + "      l_s := ctx_doc.snippet(index_name => l_idx, textkey => SUBSTR(l_ids, l_pos, l_next - l_pos),\n"
                + "                             text_query => l_q, starttag => '«', endtag => '»',\n"
                + "                             entity_translation => FALSE, separator => ' … ');\n"
                + "    EXCEPTION\n"
                + "      WHEN OTHERS THEN\n"
                + "        l_s := NULL;\n"
                + "    END;\n"
                + "    l_s := SUBSTR(REPLACE(REPLACE(l_s, CHR(30), ' '), CHR(10), ' '), 1, 2000) || CHR(30);\n"
                + "    DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "    l_pos := l_next + 1;\n"
                + "  END LOOP;\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Ganzer Text mit Markierung CHR(1)…CHR(2): 1 Index, 2 ROWID, 3 Abfrage, 4 Ergebnis (CLOB). */
    public static String markupCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_out CLOB;\n"
                + "BEGIN\n"
                + "  ctx_doc.set_key_type('ROWID');\n"
                + "  ctx_doc.markup(index_name => ?, textkey => ?, text_query => ?, restab => l_out,\n"
                + "                 plaintext => TRUE, starttag => CHR(1), endtag => CHR(2));\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Wörter eines Dokuments: 1 Index, 2 ROWID, 3 Ergebnis (CLOB: Wort TAB Stelle TAB Länge, Einträge mit RS). */
    public static String tokensCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_tab ctx_doc.token_tab;\n"
                + "  l_out CLOB;\n"
                + "  l_s   VARCHAR2(32767);\n"
                + "  i     PLS_INTEGER;\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  ctx_doc.set_key_type('ROWID');\n"
                + "  ctx_doc.tokens(index_name => ?, textkey => ?, restab => l_tab);\n"
                + "  i := l_tab.FIRST;\n"
                + "  WHILE i IS NOT NULL LOOP\n"
                + "    l_s := l_tab(i).token || CHR(9) || l_tab(i).offset || CHR(9) || l_tab(i).length || CHR(30);\n"
                + "    DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "    i := l_tab.NEXT(i);\n"
                + "  END LOOP;\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Abschnittsnamen, die in den Deskriptor von RESULT_SET dürfen. */
    public static boolean validSection(String name) {
        return name != null && name.matches("[A-Za-z][A-Za-z0-9_$#]{0,127}");
    }

    /**
     * Facetten über {@code CTX_QUERY.RESULT_SET}: 1 Index, 2 Abfrage, 3 SDATA-Abschnitte
     * (durch Komma getrennt, nur geprüfte Namen), 4 Partition (oder NULL), 5 Ergebnis
     * (CLOB: Sätze {@code Abschnitt TAB Wert TAB Anzahl}, getrennt durch CHR(30);
     * ein Satz {@code * TAB TAB Trefferzahl}; scheitert ein Abschnitt, etwa weil er
     * nicht für die Suche optimiert ist, {@code ! TAB Abschnitt TAB Meldung}). Je
     * Abschnitt ein Aufruf, damit die Zuordnung nicht vom Aufbau des Ergebnisses
     * abhängt und ein Abschnitt die übrigen nicht mitreißt.
     */
    public static String facetsCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_index VARCHAR2(400)   := ?;\n"
                + "  l_query VARCHAR2(32767) := ?;\n"
                + "  l_list  VARCHAR2(4000)  := ?;\n"
                + "  l_part  VARCHAR2(128)   := ?;\n"
                + "  l_rs    CLOB;\n"
                + "  l_out   CLOB;\n"
                + "  l_sec   VARCHAR2(128);\n"
                + "  l_s     VARCHAR2(32767);\n"
                + "  l_total NUMBER;\n"
                + "  l_at    PLS_INTEGER := 1;\n"
                + "  l_next  PLS_INTEGER;\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  LOOP\n"
                + "    l_next := INSTR(l_list, ',', l_at);\n"
                + "    l_sec := TRIM(SUBSTR(l_list, l_at, CASE WHEN l_next = 0 THEN LENGTH(l_list) + 1 ELSE l_next END - l_at));\n"
                + "    IF l_sec IS NOT NULL THEN\n"
                + "      BEGIN\n"
                + "        DBMS_LOB.CREATETEMPORARY(l_rs, TRUE);\n"
                + "        ctx_query.result_set(index_name => l_index, query => l_query,\n"
                + "          result_set_descriptor => '<ctx_result_set_descriptor><count/><group sdata=\"' || l_sec\n"
                + "            || '\"><count exact=\"true\"/></group></ctx_result_set_descriptor>',\n"
                + "          result_set => l_rs, part_name => l_part);\n"
                + "        IF l_total IS NULL THEN\n"
                + "          SELECT x.n INTO l_total FROM XMLTABLE('/ctx_result_set' PASSING XMLTYPE(l_rs)\n"
                + "            COLUMNS n NUMBER PATH 'count') x;\n"
                + "          l_s := '*' || CHR(9) || CHR(9) || l_total || CHR(30);\n"
                + "          DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "        END IF;\n"
                + "        FOR r IN (SELECT x.wert, x.anzahl FROM XMLTABLE('/ctx_result_set/groups/group' PASSING XMLTYPE(l_rs)\n"
                + "                    COLUMNS wert VARCHAR2(4000) PATH '@value', anzahl NUMBER PATH 'count') x) LOOP\n"
                + "          l_s := l_sec || CHR(9) || r.wert || CHR(9) || r.anzahl || CHR(30);\n"
                + "          DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "        END LOOP;\n"
                + "        DBMS_LOB.FREETEMPORARY(l_rs);\n"
                + "      EXCEPTION\n"
                + "        WHEN OTHERS THEN\n"
                + "          l_s := '!' || CHR(9) || l_sec || CHR(9) || REPLACE(SUBSTR(SQLERRM, 1, 1000), CHR(10), ' ') || CHR(30);\n"
                + "          DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "          IF DBMS_LOB.ISTEMPORARY(l_rs) = 1 THEN\n"
                + "            DBMS_LOB.FREETEMPORARY(l_rs);\n"
                + "          END IF;\n"
                + "      END;\n"
                + "    END IF;\n"
                + "    EXIT WHEN l_next = 0;\n"
                + "    l_at := l_next + 1;\n"
                + "  END LOOP;\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Nachbarn im Wörterverzeichnis: 1 Index, 2 Wort, 3 Anzahl, 4 Partition (oder NULL), 5 Ergebnis (CLOB: Wort TAB Dokumente). */
    public static String browseCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_tab ctx_query.browse_tab;\n"
                + "  l_out CLOB;\n"
                + "  l_s   VARCHAR2(32767);\n"
                + "  i     PLS_INTEGER;\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  ctx_query.browse_words(?, ?, l_tab, ?, ctx_query.browse_around, ?);\n"
                + "  i := l_tab.FIRST;\n"
                + "  WHILE i IS NOT NULL LOOP\n"
                + "    l_s := l_tab(i).word || CHR(9) || l_tab(i).doc_count || CHR(30);\n"
                + "    DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "    i := l_tab.NEXT(i);\n"
                + "  END LOOP;\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /**
     * Erklärbaum über die Erklär-Tabelle {@code table} des angemeldeten
     * Benutzers: 1 Index, 2 Abfrage, 3 Partition (oder NULL), 4 Ergebnis (CLOB: id, parent_id,
     * operation, options, object_name, position, cardinality). Die Zeilen
     * werden im selben Block gelöscht.
     */
    public static String explainCall(String table) {
        if (!validTableName(table)) {
            throw new IllegalArgumentException(table);
        }
        String t = Sql.name(table);
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_id   VARCHAR2(30) := SUBSTR(RAWTOHEX(SYS_GUID()), 1, 30);\n"
                + "  l_out  CLOB;\n"
                + "  l_s    VARCHAR2(32767);\n"
                + "  c      SYS_REFCURSOR;\n"
                + "  v_id   NUMBER;\n"
                + "  v_par  NUMBER;\n"
                + "  v_op   VARCHAR2(400);\n"
                + "  v_opt  VARCHAR2(400);\n"
                + "  v_obj  VARCHAR2(4000);\n"
                + "  v_pos  NUMBER;\n"
                + "  v_card NUMBER;\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  ctx_query.explain(index_name => ?, text_query => ?, explain_table => " + Sql.lit(table) + ",\n"
                + "                    sharelevel => 1, explain_id => l_id, part_name => ?);\n"
                + "  OPEN c FOR 'SELECT id, parent_id, operation, options, object_name, position, cardinality FROM " + t
                + " WHERE explain_id = :1 ORDER BY id' USING l_id;\n"
                + "  LOOP\n"
                + "    FETCH c INTO v_id, v_par, v_op, v_opt, v_obj, v_pos, v_card;\n"
                + "    EXIT WHEN c%NOTFOUND;\n"
                + "    l_s := v_id || CHR(9) || v_par || CHR(9) || v_op || CHR(9) || v_opt || CHR(9)\n"
                + "           || TRANSLATE(v_obj, CHR(9) || CHR(10) || CHR(30), '   ') || CHR(9) || v_pos || CHR(9) || v_card || CHR(30);\n"
                + "    DBMS_LOB.WRITEAPPEND(l_out, LENGTH(l_s), l_s);\n"
                + "  END LOOP;\n"
                + "  CLOSE c;\n"
                + "  EXECUTE IMMEDIATE 'DELETE FROM " + t + " WHERE explain_id = :1' USING l_id;\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    /** Partitionen eines lokal partitionierten Index in ihrer Reihenfolge. */
    public static Prepared partitionsSql(BenchIndex ix) {
        return new Prepared("SELECT partition_name FROM all_ind_partitions\n WHERE index_owner = ? AND index_name = ?\n"
                + " ORDER BY partition_position", Arrays.<Object>asList(ix.getOwner(), ix.getName()));
    }

    /**
     * Index-Partition, in der die Zeile eines Treffers liegt: über die
     * Tabellen-Partition der ROWID und dieselbe Stelle beim lokalen Index.
     */
    public static Prepared hitPartitionSql(BenchIndex ix, String rowid) {
        return new Prepared("SELECT ip.partition_name\n"
                + "  FROM all_objects o\n"
                + "  JOIN all_tab_partitions tp ON tp.table_owner = o.owner AND tp.table_name = o.object_name\n"
                + "                            AND tp.partition_name = o.subobject_name\n"
                + "  JOIN all_ind_partitions ip ON ip.index_owner = ? AND ip.index_name = ?\n"
                + "                            AND ip.partition_position = tp.partition_position\n"
                + " WHERE o.data_object_id = DBMS_ROWID.ROWID_OBJECT(CHARTOROWID(?))\n"
                + "   AND o.object_type = 'TABLE PARTITION'",
                Arrays.<Object>asList(ix.getOwner(), ix.getName(), rowid));
    }

    private static final Pattern PATH_OP = Pattern.compile("(?i)\\b(INPATH|HASPATH)\\s*\\(");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_.:\\-]*");
    private static final String OPS = "(?:AND|OR|NOT|MINUS|ACCUM|&|\\||~|,)";

    /** Ob die Abfrage INPATH oder HASPATH enthält. */
    public static boolean hasPath(String query) {
        return query != null && PATH_OP.matcher(query).find();
    }

    /**
     * Abfragen zum Markieren, wenn die Abfrage INPATH oder HASPATH enthält
     * (CTX_DOC markiert dann nichts): erst mit {@code WITHIN} und dem letzten
     * Element des Pfads, dann nur die Wörter ohne Pfad. Leer, wenn die
     * Abfrage keinen Pfad-Operator hat (dann markiert sie selbst).
     */
    public static List<String> markQueries(String query) {
        List<String> out = new ArrayList<String>();
        if (!hasPath(query)) {
            return out;
        }
        String within = tidy(replacePaths(query, true));
        String plain = tidy(replacePaths(query, false));
        if (!within.isEmpty()) {
            out.add(within);
        }
        if (!plain.isEmpty() && !out.contains(plain)) {
            out.add(plain);
        }
        return out;
    }

    /** Ersetzt INPATH(p) durch „WITHIN letztes-Element“ ({@code within}) oder entfernt es; HASPATH(p) fällt weg. */
    private static String replacePaths(String q, boolean within) {
        StringBuilder sb = new StringBuilder();
        int pos = 0;
        Matcher m = PATH_OP.matcher(q);
        while (m.find(pos)) {
            int open = m.end() - 1;
            int close = closing(q, open);
            if (close < 0) {
                break;
            }
            sb.append(q, pos, m.start());
            if (within && m.group(1).equalsIgnoreCase("INPATH")) {
                String name = lastStep(q.substring(open + 1, close));
                if (name != null) {
                    sb.append(" WITHIN ").append(name).append(' ');
                }
            }
            sb.append(' ');
            pos = close + 1;
        }
        sb.append(q.substring(pos));
        return sb.toString();
    }

    /** Stelle der schließenden Klammer zu {@code open}; Anführungszeichen und eckige Klammern beachtet. */
    private static int closing(String s, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                depth--;
                if (depth == 0) {
                    return c == ')' ? i : -1;
                }
            }
        }
        return -1;
    }

    /** Letztes Element eines Pfads ohne Bedingungen in [..]; {@code null} bei Attributen oder Unklarem. */
    private static String lastStep(String path) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                if (depth > 0) {
                    quote = c;
                }
                continue;
            }
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (depth == 0) {
                sb.append(c);
            }
        }
        String[] steps = sb.toString().trim().split("/");
        String last = steps.length == 0 ? "" : steps[steps.length - 1].trim();
        return NAME.matcher(last).matches() ? last : null;
    }

    /** Räumt nach dem Entfernen auf: leere Klammern, doppelte und überstehende Operatoren, Leerraum. */
    static String tidy(String q) {
        String s = q.replaceAll("\\s+", " ").trim();
        String before;
        do {
            before = s;
            s = s.replaceAll("\\(\\s*\\)", " ").replaceAll("\\s+", " ").trim();
            s = s.replaceAll("(?i)(^|\\s)" + OPS + "(\\s+" + OPS + ")+(?=\\s|$)", "$1$2").trim();
            s = s.replaceAll("(?i)(\\()\\s*" + OPS + "\\s+", "$1").replaceAll("(?i)\\s+" + OPS + "\\s*(\\))", "$1");
            s = s.replaceAll("(?i)^" + OPS + "(\\s+|$)", "").replaceAll("(?i)(^|\\s+)" + OPS + "$", "").trim();
        } while (!s.equals(before));
        return s;
    }

    /** Synonyme aus einem Thesaurus: 1 Wort, 2 Thesaurus. Ergebnis wie {@code {A}|{B}}. */
    public static String synonymsSql() {
        return "SELECT ctx_thes.syn(?, ?) FROM dual";
    }

    /**
     * Ähnlich geschriebene Wörter aus den Wörtertabellen ($I) über
     * UTL_MATCH (Jaro-Winkler ab 85): „Meinten Sie …“ bei 0 Treffern.
     */
    public static String similarSql(String owner, List<String> wordTables, String word, int max) {
        String w = Sql.lit(word.toUpperCase(Locale.ROOT));
        StringBuilder u = new StringBuilder();
        for (String t : wordTables) {
            if (u.length() > 0) {
                u.append("\n                 UNION ALL ");
            }
            u.append("SELECT token_text, token_count FROM ").append(Sql.ident(owner, t)).append(" WHERE token_type = 0");
        }
        return "SELECT w AS \"Wort\", d AS \"Dokumente\" FROM (\n"
                + "  SELECT token_text AS w, SUM(token_count) AS d, MAX(UTL_MATCH.JARO_WINKLER_SIMILARITY(token_text, " + w + ")) AS s\n"
                + "    FROM (" + u + ")\n"
                + "   WHERE ABS(LENGTH(token_text) - " + word.length() + ") <= 3\n"
                + "     AND token_text <> " + w + "\n"
                + "     AND UTL_MATCH.JARO_WINKLER_SIMILARITY(token_text, " + w + ") >= 85\n"
                + "   GROUP BY token_text)\n"
                + " ORDER BY s DESC, d DESC, w\n"
                + " FETCH FIRST " + max + " ROWS ONLY";
    }

    // ------------------------------------------------------------------ Worksheet

    /** Bezeichner fürs Worksheet: einfache Namen klein, sonst in Anführungszeichen. */
    static String nice(String name) {
        return SIMPLE.matcher(name).matches() ? name.toLowerCase(Locale.ROOT) : Sql.name(name);
    }

    /** Die Suche als lesbare SELECT mit Literalen, zum Weiterarbeiten im Worksheet. */
    public static String worksheetSql(BenchIndex ix, BenchQuery q, List<String> shown, String sessionSchema) {
        String c = "t." + nice(ix.getColumn());
        String table = (ix.getTableOwner().equalsIgnoreCase(sessionSchema) ? "" : nice(ix.getTableOwner()) + ".") + nice(ix.getTable());
        StringBuilder sb = new StringBuilder("-- Textsuche-Werkbank: ").append(ix.qualified()).append(" (")
                .append(ix.getKind().getOperator()).append(")\nSELECT ");
        String score = ix.getKind() == BenchIndex.Kind.RULE ? "MATCH_SCORE(1)" : "SCORE(1)";
        if (ix.hasScore()) {
            sb.append(score).append(" AS punkte, ");
        }
        for (String s : shown) {
            sb.append("t.").append(nice(s)).append(", ");
        }
        sb.append(c).append("\n  FROM ").append(table).append(" t\n WHERE ");
        switch (ix.getKind()) {
            case CATALOG:
                sb.append("CATSEARCH(").append(c).append(", ").append(Sql.lit(q.getText())).append(", ")
                        .append(q.getCondition() == null ? "NULL" : Sql.lit(q.getCondition())).append(") > 0");
                break;
            case RULE:
                sb.append("MATCHES(").append(c).append(", ").append(Sql.lit(q.getText())).append(", 1) > 0");
                break;
            case JSON:
                sb.append("JSON_TEXTCONTAINS(").append(c).append(", ").append(Sql.lit(q.getPath())).append(", ")
                        .append(Sql.lit(q.getText())).append(")");
                break;
            default:
                sb.append("CONTAINS(").append(c).append(", ").append(Sql.lit(q.getText())).append(", 1) > 0");
        }
        if (ix.hasScore()) {
            sb.append("\n ORDER BY punkte DESC");
        }
        return sb.append(";\n").toString();
    }
}
