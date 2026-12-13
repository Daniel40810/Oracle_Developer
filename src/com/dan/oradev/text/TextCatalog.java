package com.dan.oradev.text;

import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Katalogabfragen und Skripte für Oracle Text (CTXSYS) an einer Stelle.
 *
 * <p>Im eigenen Schema lesen sie die Sichten {@code CTX_USER_…}; in fremden
 * Schemata die allgemein lesbaren {@code CTX_…}-Sichten mit Besitzerspalte.
 * Text-Indizes kommen immer aus {@code ALL_INDEXES} (Indextyp von CTXSYS), weil
 * {@code CTX_USER_INDEXES} auch Policies führt.</p>
 */
public final class TextCatalog {

    /** Objektarten im Knoten „Oracle Text": Kennung im Baum und Beschriftung. */
    public static final String INDEX = "CTX_INDEX";
    public static final String PREFERENCE = "CTX_PREFERENCE";
    public static final String SECTION_GROUP = "CTX_SECTION_GROUP";
    public static final String STOPLIST = "CTX_STOPLIST";
    public static final String THESAURUS = "CTX_THESAURUS";
    public static final String INDEX_SET = "CTX_INDEX_SET";
    /** Extraktions-Policies (CTX_ENTITY); Oracle zeigt sie nur im eigenen Schema. */
    public static final String EXTRACT_POLICY = "CTX_EXTRACT_POLICY";

    public static final String[][] CATEGORIES = {
        {INDEX, "Text-Indizes"}, {PREFERENCE, "Präferenzen"}, {SECTION_GROUP, "Section Groups"},
        {STOPLIST, "Stopplisten"}, {THESAURUS, "Thesauri"}, {INDEX_SET, "Index-Sets"},
        {EXTRACT_POLICY, "Extraktions-Policies"}
    };

    /** Beschriftung des Sammelknotens. */
    public static final String NODE_LABEL = "Oracle Text";

    private static final Set<String> TYPES = new HashSet<String>(Arrays.asList(
            INDEX, PREFERENCE, SECTION_GROUP, STOPLIST, THESAURUS, INDEX_SET, EXTRACT_POLICY));

    private TextCatalog() { }

    /** Eine der Objektarten von Oracle Text. */
    public static boolean isTextType(String type) {
        return type != null && TYPES.contains(type);
    }

    /** Beschriftung einer Objektart. */
    public static String label(String type) {
        for (String[] c : CATEGORIES) {
            if (c[0].equals(type)) {
                return c[1];
            }
        }
        return type;
    }

    /** Einzahl für Titel und Statuszeile. */
    public static String typeLabel(String type) {
        switch (type) {
            case INDEX:
                return "Text-Index";
            case PREFERENCE:
                return "Präferenz";
            case SECTION_GROUP:
                return "Section Group";
            case STOPLIST:
                return "Stoppliste";
            case THESAURUS:
                return "Thesaurus";
            case INDEX_SET:
                return "Index-Set";
            case EXTRACT_POLICY:
                return "Extraktions-Policy";
            default:
                return type;
        }
    }

    /** Kürzel im Baum. */
    public static String badge(String type) {
        switch (type) {
            case INDEX:
                return "Tx";
            case PREFERENCE:
                return "Pr";
            case SECTION_GROUP:
                return "SG";
            case STOPLIST:
                return "St";
            case THESAURUS:
                return "Th";
            case INDEX_SET:
                return "IS";
            case EXTRACT_POLICY:
                return "EP";
            default:
                return "?";
        }
    }

    /** {@code LIKE}-Muster mit maskierten Platzhaltern {@code _} und {@code %} (Escape {@code \}). */
    static String likeEscaped(String text) {
        return text.replace("\\", "\\\\").replace("_", "\\_").replace("%", "\\%");
    }

    // ------------------------------------------------------------------ Baum

    /**
     * Anzahl der Objekte je Art in einem Schema: Zeilen (Art, Anzahl). Im
     * eigenen Schema über {@code CTX_USER_…}, sonst über {@code CTX_…}.
     * Extraktions-Policies nur im eigenen Schema.
     */
    public static String countsSql(String owner, boolean own) {
        return countsSql(owner, own, own);
    }

    /**
     * Wie {@link #countsSql(String, boolean)}; {@code policies}: mit den
     * Extraktions-Policies (Sicht {@code CTX_USER_EXTRACT_POLICIES}, erst ab 12c).
     */
    public static String countsSql(String owner, boolean own, boolean policies) {
        String o = Sql.lit(owner);
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT '").append(INDEX).append("' AS art, COUNT(*) AS anzahl FROM all_indexes WHERE owner = ")
                .append(o).append(" AND ityp_owner = 'CTXSYS'");
        if (own) {
            sb.append("\nUNION ALL SELECT '").append(PREFERENCE).append("', COUNT(*) FROM ctx_user_preferences")
                    .append("\nUNION ALL SELECT '").append(SECTION_GROUP).append("', COUNT(*) FROM ctx_user_section_groups")
                    .append("\nUNION ALL SELECT '").append(STOPLIST).append("', COUNT(*) FROM ctx_user_stoplists")
                    .append("\nUNION ALL SELECT '").append(THESAURUS).append("', COUNT(*) FROM ctx_user_thesauri")
                    .append("\nUNION ALL SELECT '").append(INDEX_SET).append("', COUNT(*) FROM ctx_user_index_sets");
            if (policies) {
                sb.append("\nUNION ALL SELECT '").append(EXTRACT_POLICY).append("', COUNT(*) FROM ctx_user_extract_policies");
            }
        } else {
            sb.append("\nUNION ALL SELECT '").append(PREFERENCE).append("', COUNT(*) FROM ctx_preferences WHERE pre_owner = ").append(o)
                    .append("\nUNION ALL SELECT '").append(SECTION_GROUP).append("', COUNT(*) FROM ctx_section_groups WHERE sgp_owner = ").append(o)
                    .append("\nUNION ALL SELECT '").append(STOPLIST).append("', COUNT(*) FROM ctx_stoplists WHERE spl_owner = ").append(o)
                    .append("\nUNION ALL SELECT '").append(THESAURUS).append("', COUNT(*) FROM ctx_thesauri WHERE ths_owner = ").append(o)
                    .append("\nUNION ALL SELECT '").append(INDEX_SET).append("', COUNT(*) FROM ctx_index_sets WHERE ixs_owner = ").append(o);
        }
        return sb.toString();
    }

    /** Ersatz, wenn die CTX-Sichten nicht lesbar sind: nur die Text-Indizes. */
    public static String indexCountSql(String owner) {
        return "SELECT '" + INDEX + "' AS art, COUNT(*) AS anzahl FROM all_indexes WHERE owner = " + Sql.lit(owner)
                + " AND ityp_owner = 'CTXSYS'";
    }

    /**
     * Objekte einer Art. Zeilen wie im übrigen Katalog: Name, Status,
     * Kennzeichen Geometrie (immer N), dazu ein Hinweis für die Zeile im Baum.
     */
    public static String objectsSql(String owner, String type, boolean own) {
        String o = Sql.lit(owner);
        switch (type) {
            case INDEX:
                return "SELECT i.index_name,\n"
                        + "       CASE WHEN i.status = 'UNUSABLE' OR i.domidx_status = 'IDXTYP_INVLD'\n"
                        + "                 OR i.domidx_opstatus = 'FAILED' THEN 'INVALID' ELSE 'VALID' END,\n"
                        + "       'N',\n"
                        + "       i.ityp_name || ' · ' || i.table_name || CASE WHEN i.partitioned = 'YES' THEN ' · lokal' END\n"
                        + "  FROM all_indexes i\n"
                        + " WHERE i.owner = " + o + " AND i.ityp_owner = 'CTXSYS'\n"
                        + " ORDER BY i.index_name";
            case PREFERENCE:
                return own
                        ? "SELECT pre_name, 'VALID', 'N', pre_class || ' · ' || pre_object FROM ctx_user_preferences"
                        + " ORDER BY pre_class, pre_name"
                        : "SELECT pre_name, 'VALID', 'N', pre_class || ' · ' || pre_object FROM ctx_preferences"
                        + " WHERE pre_owner = " + o + " ORDER BY pre_class, pre_name";
            case SECTION_GROUP:
                return own
                        ? "SELECT sgp_name, 'VALID', 'N', sgp_type FROM ctx_user_section_groups ORDER BY sgp_name"
                        : "SELECT sgp_name, 'VALID', 'N', sgp_type FROM ctx_section_groups WHERE sgp_owner = " + o
                        + " ORDER BY sgp_name";
            case STOPLIST:
                return own
                        ? "SELECT spl_name, 'VALID', 'N', spl_type || ' · ' || spl_count || ' Wörter' FROM ctx_user_stoplists"
                        + " ORDER BY spl_name"
                        : "SELECT spl_name, 'VALID', 'N', spl_type || ' · ' || spl_count || ' Wörter' FROM ctx_stoplists"
                        + " WHERE spl_owner = " + o + " ORDER BY spl_name";
            case THESAURUS:
                return own
                        ? "SELECT ths_name, 'VALID', 'N', NULL FROM ctx_user_thesauri ORDER BY ths_name"
                        : "SELECT ths_name, 'VALID', 'N', NULL FROM ctx_thesauri WHERE ths_owner = " + o + " ORDER BY ths_name";
            case INDEX_SET:
                return own
                        ? "SELECT ixs_name, 'VALID', 'N', NULL FROM ctx_user_index_sets ORDER BY ixs_name"
                        : "SELECT ixs_name, 'VALID', 'N', NULL FROM ctx_index_sets WHERE ixs_owner = " + o + " ORDER BY ixs_name";
            case EXTRACT_POLICY:
                // nur das eigene Schema: Oracle hat keine ALL-Sicht der Policies
                return own
                        ? "SELECT p.epl_name, 'VALID', 'N',\n"
                        + "       (SELECT COUNT(*) FROM ctx_user_extract_rules r WHERE r.erl_policy_name = p.epl_name)\n"
                        + "       || ' eigene Regeln · '\n"
                        + "       || (SELECT COUNT(*) FROM ctx_user_extract_stop_entities s WHERE s.ese_policy_name = p.epl_name)\n"
                        + "       || ' Stopp-Entitäten'\n"
                        + "  FROM ctx_user_extract_policies p\n"
                        + " ORDER BY p.epl_name"
                        : "SELECT NULL, NULL, NULL, NULL FROM dual WHERE 1 = 0";
            default:
                throw new IllegalArgumentException(type);
        }
    }

    // ------------------------------------------------------------------ Text-Index

    /** Art und Lage eines Index: Indextyp, partitioniert, Tabelle, Spalte. Eine Zeile oder keine. */
    public static String indexInfoSql(String owner, String name) {
        return "SELECT i.ityp_owner, i.ityp_name, i.partitioned, i.table_owner, i.table_name,\n"
                + "       (SELECT LISTAGG(c.column_name, ', ') WITHIN GROUP (ORDER BY c.column_position)\n"
                + "          FROM all_ind_columns c WHERE c.index_owner = i.owner AND c.index_name = i.index_name)\n"
                + "  FROM all_indexes i\n"
                + " WHERE i.owner = " + Sql.lit(owner) + " AND i.index_name = " + Sql.lit(name);
    }

    /** Alle Eigenschaften eines Text-Index als eine Zeile (wird im Programm gestürzt). */
    public static String indexPropertiesSql(String owner, String name, boolean own) {
        return own
                ? "SELECT * FROM ctx_user_indexes WHERE idx_name = " + Sql.lit(name)
                : "SELECT * FROM all_indexes WHERE owner = " + Sql.lit(owner) + " AND index_name = " + Sql.lit(name);
    }

    /** Die Bausteine (Präferenzen und ihre Attribute), mit denen der Index gebaut ist; nur im eigenen Schema. */
    public static String indexValuesSql(String name) {
        return "SELECT ixv_class, ixv_object, ixv_attribute, ixv_value FROM ctx_user_index_values"
                + " WHERE ixv_index_name = " + Sql.lit(name) + " ORDER BY ixv_class, ixv_attribute";
    }

    /** Die Klassen und Objekte ohne Attribute (z. B. ein Lexer ohne eigene Einstellungen). */
    public static String indexObjectsSql(String name) {
        return "SELECT ixo_class, ixo_object FROM ctx_user_index_objects WHERE ixo_index_name = " + Sql.lit(name)
                + " ORDER BY ixo_class";
    }

    /** Zeichen, die in einem regulären Ausdruck von Oracle eine Bedeutung haben, maskiert. */
    static String regexEscaped(String text) {
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            if ("\\.^$|?*+()[]{}".indexOf(c) >= 0) {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Muster (regulärer Ausdruck, in Oracle und Java gleich) für die Namen der
     * Hilfstabellen eines Text-Index: {@code DR$NAME$X}; bei lokalen Indizes je
     * Partition seit 18c {@code DR$NAME#0001$X}, bis 12.2 (und in migrierten
     * Indizes) {@code DR#NAME0001$X}. In CTX_DEMO (21c) gefunden: das neue Muster.
     */
    public static List<String> auxPatterns(String name) {
        String n = regexEscaped(name);
        return Arrays.asList("^DR\\$" + n + "\\$[A-Z0-9]+$", "^DR\\$" + n + "#[^$]+\\$[A-Z0-9]+$",
                "^DR#" + n + ".{4}\\$[A-Z0-9]+$");
    }

    /** Die Hilfstabellen eines Text-Index nach {@link #auxPatterns(String)}. */
    public static String auxTablesSql(String owner, String name) {
        StringBuilder sb = new StringBuilder();
        for (String p : auxPatterns(name)) {
            sb.append(sb.length() == 0 ? "" : " OR ").append("REGEXP_LIKE(table_name, ").append(Sql.lit(p)).append(")");
        }
        return "SELECT table_name FROM all_tables WHERE owner = " + Sql.lit(owner)
                + " AND table_name LIKE 'DR%' AND (" + sb + ") ORDER BY table_name";
    }

    /** Spalten einer Hilfstabelle, um ihren Aufbau zu erkennen. */
    public static String columnsSql(String owner, String table) {
        return "SELECT column_name FROM all_tab_columns WHERE owner = " + Sql.lit(owner) + " AND table_name = "
                + Sql.lit(table) + " ORDER BY column_id";
    }

    /**
     * Häufigste Wörter aus den Wörtertabellen ({@code $I}) eines Index:
     * Wort und Zahl der Dokumente. {@code tables} sind die {@code $I}-Tabellen
     * mit der Spalte {@code TOKEN_TEXT}; {@code filter} schränkt auf Wörter ein,
     * die so anfangen (leer: alle).
     */
    public static String wordsSql(String owner, List<String> tables, String filter, int max) {
        StringBuilder u = new StringBuilder();
        for (String t : tables) {
            if (u.length() > 0) {
                u.append("\n        UNION ALL\n");
            }
            u.append("        SELECT token_text, token_count FROM ").append(Sql.ident(owner, t))
                    .append(" WHERE token_type = 0");
            if (filter != null && !filter.trim().isEmpty()) {
                u.append(" AND token_text LIKE ").append(Sql.lit(likeEscaped(filter.trim().toUpperCase(java.util.Locale.ROOT)) + "%"))
                        .append(" ESCAPE '\\'");
            }
        }
        return "SELECT token_text AS \"Wort\", SUM(token_count) AS \"Dokumente\"\n"
                + "  FROM (\n" + u + "\n       )\n"
                + " GROUP BY token_text\n"
                + " ORDER BY 2 DESC, 1\n"
                + " FETCH FIRST " + max + " ROWS ONLY";
    }

    /**
     * Merkmale eines CTXRULE-Index mit Klassifikator (SVM): Seine {@code $I}-Tabelle hat statt
     * {@code TOKEN_*} die Spalten {@code FEATURE_TEXT}, {@code FEATURE_TYPE}, {@code FEATURE_ID},
     * {@code FEATURE_SCORE}, {@code FEATURE_FIRST}, {@code FEATURE_LAST}, {@code FEATURE_COUNT},
     * {@code FEATURE_INFO} (gemessen 13.12.2026, Oracle 21c). Wort und Zahl wie bei {@link #wordsSql}.
     */
    public static String featureWordsSql(String owner, List<String> tables, String filter, int max) {
        StringBuilder u = new StringBuilder();
        for (String t : tables) {
            if (u.length() > 0) {
                u.append("\n        UNION ALL\n");
            }
            u.append("        SELECT feature_text, feature_count FROM ").append(Sql.ident(owner, t));
            if (filter != null && !filter.trim().isEmpty()) {
                u.append(" WHERE feature_text LIKE ")
                        .append(Sql.lit(likeEscaped(filter.trim().toUpperCase(java.util.Locale.ROOT)) + "%"))
                        .append(" ESCAPE '\\'");
            }
        }
        return "SELECT feature_text AS \"Wort\", SUM(feature_count) AS \"Dokumente\"\n"
                + "  FROM (\n" + u + "\n       )\n"
                + " GROUP BY feature_text\n"
                + " ORDER BY 2 DESC, 1\n"
                + " FETCH FIRST " + max + " ROWS ONLY";
    }

    /** Wartende Zeilen laut {@code CTX_USER_PENDING}; nur im eigenen Schema. */
    public static String pendingSql(String name) {
        return "SELECT pnd_partition_name, ROWIDTOCHAR(pnd_rowid), TO_CHAR(pnd_timestamp, 'YYYY-MM-DD HH24:MI:SS')"
                + " FROM ctx_user_pending WHERE pnd_index_name = " + Sql.lit(name) + " ORDER BY pnd_timestamp";
    }

    /** Fehler beim Indizieren; nur im eigenen Schema. */
    public static String errorsSql(String name) {
        return "SELECT TO_CHAR(err_timestamp, 'YYYY-MM-DD HH24:MI:SS'), err_textkey, err_text FROM ctx_user_index_errors"
                + " WHERE err_index_name = " + Sql.lit(name) + " ORDER BY err_timestamp DESC";
    }

    /** Zeilen in einer {@code $C}-Tabelle (wartende Änderungen ab COMPATIBLE 20). */
    public static String countSql(String owner, String table) {
        return "SELECT COUNT(*) FROM " + Sql.ident(owner, table);
    }

    /** Partitionen eines lokalen Text-Index. */
    public static String partitionsSql(String owner, String name) {
        return "SELECT partition_name AS \"Partition\", partition_position AS \"Position\", status AS \"Status\",\n"
                + "       domidx_opstatus AS \"Domain-Status\", parameters AS \"Parameter\"\n"
                + "  FROM all_ind_partitions\n"
                + " WHERE index_owner = " + Sql.lit(owner) + " AND index_name = " + Sql.lit(name) + "\n"
                + " ORDER BY partition_position";
    }

    /** Partitionsnamen in ihrer Reihenfolge (für Skripte). */
    public static String partitionNamesSql(String owner, String name) {
        return "SELECT partition_name FROM all_ind_partitions WHERE index_owner = " + Sql.lit(owner)
                + " AND index_name = " + Sql.lit(name) + " ORDER BY partition_position";
    }

    /** Vollständiger Name für die CTX-Pakete: {@code BESITZER.NAME}. */
    public static String qualified(String owner, String name) {
        return owner + "." + name;
    }

    /** PL/SQL-Aufruf eines Berichts aus {@code CTX_REPORT} mit dem Ergebnis als CLOB im ersten Parameter. */
    public static String reportCall(String function) {
        return "BEGIN ? := ctx_report." + function + "(?); END;";
    }

    /** PL/SQL-Block, der einen Thesaurus als Text (Format von ctxload) in den ersten Parameter legt. */
    public static String thesaurusExportCall() {
        return "DECLARE c CLOB; BEGIN DBMS_LOB.CREATETEMPORARY(c, TRUE); ctx_thes.export_thesaurus(?, c); ? := c; END;";
    }

    // ------------------------------------------------------------------ Andere Objekte

    /** Attribute einer Präferenz. */
    public static String preferenceValuesSql(String owner, String name, boolean own) {
        return own
                ? "SELECT prv_attribute AS \"Attribut\", prv_value AS \"Wert\" FROM ctx_user_preference_values"
                + " WHERE prv_preference = " + Sql.lit(name) + " ORDER BY prv_attribute"
                : "SELECT prv_attribute AS \"Attribut\", prv_value AS \"Wert\" FROM ctx_preference_values"
                + " WHERE prv_owner = " + Sql.lit(owner) + " AND prv_preference = " + Sql.lit(name) + " ORDER BY prv_attribute";
    }

    /** Klasse und Typ einer Präferenz (für das Skript): eine Zeile. */
    public static String preferenceSql(String owner, String name, boolean own) {
        return own
                ? "SELECT pre_class, pre_object FROM ctx_user_preferences WHERE pre_name = " + Sql.lit(name)
                : "SELECT pre_class, pre_object FROM ctx_preferences WHERE pre_owner = " + Sql.lit(owner)
                + " AND pre_name = " + Sql.lit(name);
    }

    /** Unterlexer eines MULTI_LEXER (alle Spalten; die Namen schwanken zwischen den Versionen). */
    public static String subLexersSql(String owner, boolean own) {
        return own ? "SELECT * FROM ctx_user_sub_lexers"
                : "SELECT * FROM ctx_sub_lexers WHERE slx_owner = " + Sql.lit(owner);
    }

    /** Abschnitte einer Section Group. */
    public static String sectionsSql(String owner, String name, boolean own) {
        return own
                ? "SELECT * FROM ctx_user_sections WHERE sec_section_group = " + Sql.lit(name)
                : "SELECT * FROM ctx_sections WHERE sec_owner = " + Sql.lit(owner) + " AND sec_section_group = " + Sql.lit(name);
    }

    /** Wörter einer Stoppliste. */
    public static String stopwordsSql(String owner, String name, boolean own) {
        return own
                ? "SELECT * FROM ctx_user_stopwords WHERE spw_stoplist = " + Sql.lit(name) + " ORDER BY spw_word"
                : "SELECT * FROM ctx_stopwords WHERE spw_owner = " + Sql.lit(owner) + " AND spw_stoplist = "
                + Sql.lit(name) + " ORDER BY spw_word";
    }

    /** Phrasen eines Thesaurus. */
    public static String thesaurusPhrasesSql(String owner, String name, boolean own) {
        return own
                ? "SELECT * FROM ctx_user_thes_phrases WHERE thp_thesaurus = " + Sql.lit(name)
                : "SELECT * FROM ctx_thes_phrases WHERE thp_owner = " + Sql.lit(owner) + " AND thp_thesaurus = " + Sql.lit(name);
    }

    /** Teilindizes eines Index-Sets. */
    public static String indexSetIndexesSql(String owner, String name, boolean own) {
        return own
                ? "SELECT * FROM ctx_user_index_set_indexes WHERE ixx_index_set_name = " + Sql.lit(name)
                : "SELECT * FROM ctx_index_set_indexes WHERE ixx_index_set_owner = " + Sql.lit(owner)
                + " AND ixx_index_set_name = " + Sql.lit(name);
    }

    // ------------------------------------------------------------------ Skripte

    private static String quote(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    /**
     * Skript für {@code CTX_DDL.SYNC_INDEX}: bei lokalen Indizes je Partition
     * ein Aufruf. Ausgeführt wird es erst im Worksheet.
     */
    public static String syncScript(String owner, String name, List<String> partitions) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- SYNC für ").append(qualified(owner, name)).append(" (Oracle_Developer, Oracle Text)\n")
                .append("-- Übernimmt die wartenden Änderungen in den Index. Läuft erst, wenn du es ausführst.\n")
                .append("BEGIN\n");
        if (partitions == null || partitions.isEmpty()) {
            sb.append("  ctx_ddl.sync_index(idx_name => ").append(quote(qualified(owner, name))).append(");\n");
        } else {
            for (String p : partitions) {
                sb.append("  ctx_ddl.sync_index(idx_name => ").append(quote(qualified(owner, name)))
                        .append(", part_name => ").append(quote(p)).append(");\n");
            }
        }
        sb.append("END;\n/\n");
        return sb.toString();
    }

    /**
     * Skript für {@code CTX_DDL.OPTIMIZE_INDEX} mit FAST; FULL (mit Zeitgrenze)
     * und REBUILD stehen als Kommentar daneben.
     */
    public static String optimizeScript(String owner, String name, List<String> partitions) {
        String q = quote(qualified(owner, name));
        List<String> parts = partitions == null || partitions.isEmpty() ? Arrays.asList((String) null) : partitions;
        StringBuilder sb = new StringBuilder();
        sb.append("-- OPTIMIZE für ").append(qualified(owner, name)).append(" (Oracle_Developer, Oracle Text)\n")
                .append("-- FAST fügt Wortlisten zusammen; FULL räumt auch gelöschte Dokumente aus (hier höchstens 10 Minuten);\n")
                .append("-- REBUILD baut die Wörtertabelle neu. Läuft erst, wenn du es ausführst.\n")
                .append("BEGIN\n");
        for (String p : parts) {
            String part = p == null ? "" : ", part_name => " + quote(p);
            sb.append("  ctx_ddl.optimize_index(idx_name => ").append(q).append(", optlevel => 'FAST'").append(part).append(");\n");
            sb.append("  -- ctx_ddl.optimize_index(idx_name => ").append(q).append(", optlevel => 'FULL', maxtime => 10")
                    .append(part).append(");\n");
            sb.append("  -- ctx_ddl.optimize_index(idx_name => ").append(q).append(", optlevel => 'REBUILD'").append(part).append(");\n");
        }
        sb.append("END;\n/\n");
        return sb.toString();
    }

    /**
     * Skript, das eine Präferenz mit ihren Attributen neu anlegt.
     * {@code attributes}: Paare aus Attribut und Wert.
     */
    public static String preferenceScript(String name, String object, List<String[]> attributes) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- Präferenz ").append(name).append(" neu anlegen (Oracle_Developer, Oracle Text)\n")
                .append("BEGIN\n")
                .append("  ctx_ddl.create_preference(").append(quote(name)).append(", ").append(quote(object)).append(");\n");
        for (String[] a : attributes) {
            sb.append("  ctx_ddl.set_attribute(").append(quote(name)).append(", ").append(quote(a[0])).append(", ")
                    .append(quote(a[1] == null ? "" : a[1])).append(");\n");
        }
        sb.append("END;\n/\n");
        return sb.toString();
    }

    /** Die Art-Spalten der Hilfstabellen, an denen ihr Aufbau zu erkennen ist. */
    public static List<String> wordTables(List<String[]> auxTables) {
        List<String> out = new ArrayList<String>();
        for (String[] r : auxTables) {
            if (r[0] != null && r[0].endsWith("$I")) {
                out.add(r[0]);
            }
        }
        return out;
    }

    /** Die {@code $C}-Tabellen (wartende Änderungen) unter den Hilfstabellen. */
    public static List<String> pendingTables(List<String[]> auxTables) {
        List<String> out = new ArrayList<String>();
        for (String[] r : auxTables) {
            if (r[0] != null && r[0].endsWith("$C")) {
                out.add(r[0]);
            }
        }
        return out;
    }
}
