package com.dan.oradev.text;

import com.dan.oradev.sql.Sql;
import com.dan.oradev.sql.SqlRunner;

import java.io.StringReader;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Entitäten mit {@code CTX_ENTITY}: Extraktions-Policies lesen, Text untersuchen,
 * Ergebnis als Zeilen und als markierter Text.
 *
 * <p>{@code CTX_ENTITY.EXTRACT} kennt nur Englisch. Nach einem Wort mit ä, ö, ü, ß
 * oder ° verschluckt es den folgenden Leerraum (gemessen 13.12.2026, Oracle 21c):
 * Aus „Blitz weiß rot 10 s“ wurde „Blitz weißrot 10 s“. Mit {@linkplain #umschrift
 * Umschrift} bekommt EXTRACT den Text Zeichen für Zeichen in ASCII; die Länge bleibt
 * gleich, also gelten Fundstelle und Länge auch im Original, und der Fund kommt aus
 * dem Original.</p>
 *
 * <p>Die Sichten der Policies gibt es nur für das eigene Schema
 * ({@code CTX_USER_EXTRACT_…}); EXTRACT nimmt die Policies des angemeldeten Benutzers.</p>
 */
public final class Entities {

    private Entities() { }

    /** Eine gefundene Entität. {@code offset} zählt ab 0 im untersuchten Text. */
    public static final class Entity {
        private final int nr;
        private final String type;
        private final String text;
        private final int offset;
        private final int length;
        private final String source;
        private final String rule;

        Entity(int nr, String type, String text, int offset, int length, String source, String rule) {
            this.nr = nr;
            this.type = type;
            this.text = text;
            this.offset = offset;
            this.length = length;
            this.source = source;
            this.rule = rule;
        }

        public int getNr() { return nr; }
        /** Typ in Großbuchstaben (CITY, SCHIFFSNAME …). */
        public String getType() { return type; }
        public String getText() { return text; }
        public int getOffset() { return offset; }
        public int getLength() { return length; }
        /** Herkunft laut Oracle: SuppliedDictionary, SuppliedRule, UserRule … */
        public String getSource() { return source; }
        /** Nummer der eigenen Regel oder leer. */
        public String getRule() { return rule; }
    }

    // ------------------------------------------------------------------ Umschrift

    /**
     * Umschrift für EXTRACT: ä→a, ö→o, ü→u, ß→s (groß ebenso), °→#, jedes andere
     * Zeichen außerhalb von ASCII → _. Gleiche Länge wie der Text (wie
     * {@code CTX_DEMO_LERNEN.UMSCHRIFT}).
     */
    public static String umschrift(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case 'ä':
                    sb.append('a');
                    break;
                case 'ö':
                    sb.append('o');
                    break;
                case 'ü':
                    sb.append('u');
                    break;
                case 'Ä':
                    sb.append('A');
                    break;
                case 'Ö':
                    sb.append('O');
                    break;
                case 'Ü':
                    sb.append('U');
                    break;
                case 'ß':
                    sb.append('s');
                    break;
                case '°':
                    sb.append('#');
                    break;
                default:
                    sb.append(c < 128 ? c : '_');
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ SQL

    /** Policies des angemeldeten Benutzers. */
    public static String policiesSql() {
        return "SELECT epl_name FROM ctx_user_extract_policies ORDER BY epl_name";
    }

    /** Eigene Regeln einer Policy. */
    public static String rulesSql(String policy) {
        return "SELECT erl_rule_id AS \"Nr\", erl_type AS \"Typ\", erl_language AS \"Sprache\", erl_status AS \"Status\",\n"
                + "       erl_comments AS \"Kommentar\", erl_rule AS \"Regel\"\n"
                + "  FROM ctx_user_extract_rules\n"
                + " WHERE erl_policy_name = " + Sql.lit(policy) + "\n"
                + " ORDER BY erl_rule_id";
    }

    /** Stopp-Entitäten einer Policy. */
    public static String stopEntitiesSql(String policy) {
        return "SELECT ese_name AS \"Name\", ese_type AS \"Typ\", ese_status AS \"Status\", ese_comments AS \"Kommentar\"\n"
                + "  FROM ctx_user_extract_stop_entities\n"
                + " WHERE ese_policy_name = " + Sql.lit(policy) + "\n"
                + " ORDER BY ese_type, ese_name";
    }

    /** Eigenschaften einer Policy (Lexer, Oracles Regeln und Wörterbuch). */
    public static String valuesSql(String policy) {
        return "SELECT epv_class AS \"Klasse\", epv_object AS \"Objekt\", epv_attribute AS \"Attribut\", epv_value AS \"Wert\"\n"
                + "  FROM ctx_user_extract_policy_values\n"
                + " WHERE epv_policy_name = " + Sql.lit(policy) + "\n"
                + " ORDER BY epv_class, epv_attribute";
    }

    /**
     * EXTRACT als autonomer Block (CTX-Aufrufe sollen in der Sitzung keine Transaktion
     * öffnen): 1 Policy, 2 Text (CLOB), 3 Typliste oder NULL, 4 Ergebnis (CLOB).
     * Mit Position aufgerufen – die Parameternamen im Paket weichen von der Doku ab.
     */
    public static String extractCall() {
        return "DECLARE\n"
                + "  PRAGMA AUTONOMOUS_TRANSACTION;\n"
                + "  l_out CLOB;\n"
                + "BEGIN\n"
                + "  DBMS_LOB.CREATETEMPORARY(l_out, TRUE);\n"
                + "  ctx_entity.extract(?, ?, 'ENGLISH', l_out, ?);\n"
                + "  ? := l_out;\n"
                + "  COMMIT;\n"
                + "END;";
    }

    // ------------------------------------------------------------------ Lesen

    /** Policies des angemeldeten Benutzers; leer, wenn die Sicht fehlt oder nicht lesbar ist. */
    public static List<String> policies(Connection con, SqlRunner.Watch watch) {
        List<String> out = new ArrayList<String>();
        try {
            for (String[] r : TextData.rows(con, watch, policiesSql(), 500)) {
                out.add(r[0]);
            }
        } catch (SQLException ex) {
            return Collections.emptyList();
        }
        return out;
    }

    /** Das rohe XML von EXTRACT für {@code text}; {@code types} grenzt ein (kommagetrennt) oder ist leer. */
    public static String extractXml(Connection con, SqlRunner.Watch watch, String policy, String text, String types)
            throws SQLException {
        try (CallableStatement cs = con.prepareCall(extractCall())) {
            if (watch != null) {
                watch.statement(cs);
            }
            cs.setString(1, policy);
            String t = text == null ? "" : text;
            if (t.length() > 30000) {
                cs.setCharacterStream(2, new StringReader(t), t.length());
            } else {
                cs.setString(2, t);
            }
            cs.setString(3, types == null || types.trim().isEmpty() ? null : types.trim());
            cs.registerOutParameter(4, Types.CLOB);
            cs.execute();
            String s = TextData.text(cs.getClob(4));
            return s == null ? "" : s;
        }
    }

    /**
     * Entitäten eines Texts. Mit {@code umschrift} bekommt EXTRACT den umgeschriebenen
     * Text, die Funde kommen aus dem Original.
     */
    public static List<Entity> extract(Connection con, SqlRunner.Watch watch, String policy, String text, String types,
            boolean umschrift) throws Exception {
        String original = text == null ? "" : text;
        String sent = umschrift ? umschrift(original) : original;
        return parse(extractXml(con, watch, policy, sent, types), umschrift ? original : null);
    }

    /**
     * Liest das XML von EXTRACT ({@code <entities><entity id offset length source ruleid>
     * <text/><type/></entity>…}). Mit {@code original} kommt der Text jedes Funds aus dem
     * Original (gleiche Stelle und Länge), sonst aus dem XML. Sortiert nach Stelle.
     */
    public static List<Entity> parse(String xml, String original) throws Exception {
        List<Entity> out = new ArrayList<Entity>();
        if (xml == null || xml.trim().isEmpty()) {
            return out;
        }
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        f.setExpandEntityReferences(false);
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignore) {
            // ältere Parser kennen das Merkmal nicht
        }
        DocumentBuilder b = f.newDocumentBuilder();
        Document d = b.parse(new org.xml.sax.InputSource(new StringReader(xml.trim())));
        NodeList list = d.getElementsByTagName("entity");
        List<Object[]> raw = new ArrayList<Object[]>();
        for (int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);
            int offset = number(e.getAttribute("offset"));
            int length = number(e.getAttribute("length"));
            String text = child(e, "text");
            String type = child(e, "type");
            if (original != null && offset >= 0 && length > 0 && offset + length <= original.length()) {
                text = original.substring(offset, offset + length);
            }
            raw.add(new Object[] {Integer.valueOf(offset), Integer.valueOf(length), text,
                type == null ? "" : type.trim().toUpperCase(Locale.ROOT), e.getAttribute("source"), e.getAttribute("ruleid")});
        }
        raw.sort((a, c) -> {
            int x = Integer.compare((Integer) a[0], (Integer) c[0]);
            return x != 0 ? x : String.valueOf(a[3]).compareTo(String.valueOf(c[3]));
        });
        int nr = 0;
        for (Object[] r : raw) {
            out.add(new Entity(++nr, (String) r[3], (String) r[2], (Integer) r[0], (Integer) r[1], (String) r[4],
                    (String) r[5]));
        }
        return out;
    }

    private static int number(String s) {
        try {
            return s == null || s.trim().isEmpty() ? -1 : Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static String child(Element e, String name) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.ELEMENT_NODE && name.equals(n.getNodeName())) {
                return n.getTextContent();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Darstellung

    /** Die Funde als Grid: Nr, Typ, Text, Stelle, Länge, Quelle, Regel. */
    public static TextData.Table table(List<Entity> list) {
        TextData.Table t = new TextData.Table("Nr", "Typ", "Text", "Stelle", "Länge", "Quelle", "Regel");
        t.numberColumn(0);
        t.numberColumn(3);
        t.numberColumn(4);
        for (Entity e : list) {
            t.add(e.getNr(), e.getType(), e.getText(), e.getOffset(), e.getLength(), e.getSource(), e.getRule());
        }
        return t;
    }

    /**
     * Der Text mit den Funden zwischen CHR(1) und CHR(2) – wie die Vorschau der
     * Werkbank sie liest. Überlappende Funde markieren den ersten.
     */
    public static String markup(String text, List<Entity> list) {
        String t = text == null ? "" : text;
        StringBuilder sb = new StringBuilder(t.length() + list.size() * 2);
        int pos = 0;
        for (Entity e : list) {
            int s = e.getOffset();
            int end = s + e.getLength();
            if (s < pos || s < 0 || end > t.length() || e.getLength() <= 0) {
                continue;
            }
            sb.append(t, pos, s).append('\u0001').append(t, s, end).append('\u0002');
            pos = end;
        }
        sb.append(t.substring(Math.min(pos, t.length())));
        return sb.toString();
    }

    /** Kurzfassung: „7 Entitäten in 4 Typen“. */
    public static String summary(List<Entity> list) {
        java.util.Set<String> types = new java.util.TreeSet<String>();
        for (Entity e : list) {
            types.add(e.getType());
        }
        int n = list.size();
        return n == 0 ? "Keine Entitäten gefunden"
                : n + (n == 1 ? " Entität" : " Entitäten") + " in " + types.size() + (types.size() == 1 ? " Typ" : " Typen")
                        + ": " + String.join(", ", types);
    }

    // ------------------------------------------------------------------ Skript

    /** Skript zum Neuanlegen einer Policy: Policy, eigene Regeln, Stopp-Entitäten, COMPILE. */
    public static String script(Connection con, SqlRunner.Watch watch, String policy) throws SQLException {
        String lexer = null;
        String rules = null;
        String dictionary = null;
        for (String[] r : TextData.rows(con, watch, valuesSql(policy), 200)) {
            String attr = r[2] == null ? "" : r[2].toUpperCase(Locale.ROOT);
            String value = r[3];
            String cls = r[0] == null ? "" : r[0].toUpperCase(Locale.ROOT);
            if (cls.contains("LEXER") && lexer == null && r[1] != null && !r[1].trim().isEmpty()) {
                lexer = r[1].trim();
            }
            if (attr.contains("RULE")) {
                rules = value;
            } else if (attr.contains("DICTIONARY")) {
                dictionary = value;
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("-- Extraktions-Policy ").append(policy).append(" neu anlegen (Oracle_Developer, nur lesend erzeugt)\n");
        sb.append("-- CTX_ENTITY mit Position aufgerufen: Die Namen im Paket weichen von der Dokumentation ab.\n");
        sb.append("-- EXTRACT kennt nur Englisch; nach ä, ö, ü, ß und ° verschluckt es den folgenden Leerraum –\n");
        sb.append("-- Regeln für deutschen Text darum in Umschrift (ä→a, ö→o, ü→u, ß→s, °→#).\n\n");
        sb.append("BEGIN\n");
        sb.append("  -- Policy, Lexer (NULL = AUTO_LEXER), Oracles Regeln, Oracles Wörterbuch\n");
        if (lexer != null && !lexer.equalsIgnoreCase("AUTO_LEXER")) {
            sb.append("  -- laut CTX_USER_EXTRACT_POLICY_VALUES mit Lexer ").append(lexer)
                    .append(": dessen Präferenz an Stelle des NULL eintragen\n");
        }
        sb.append("  ctx_entity.create_extract_policy(").append(Sql.lit(policy)).append(", NULL, ")
                .append(bool(rules)).append(", ").append(bool(dictionary)).append(");\n");
        if (rules == null || dictionary == null) {
            sb.append("  -- Oracles Regeln/Wörterbuch nicht in CTX_USER_EXTRACT_POLICY_VALUES gefunden: TRUE ist die Vorgabe\n");
        }
        for (String[] r : TextData.rows(con, watch, rulesSql(policy), 2000)) {
            sb.append("  ctx_entity.add_extract_rule(").append(Sql.lit(policy)).append(", ").append(r[0]).append(",\n    ")
                    .append(quoted(ruleXml(r[5], r[1], r[4]))).append(");\n");
        }
        for (String[] r : TextData.rows(con, watch, stopEntitiesSql(policy), 2000)) {
            sb.append("  ctx_entity.add_stop_entity(").append(Sql.lit(policy)).append(", ")
                    .append(r[0] == null ? "NULL" : quoted(r[0])).append(", ")
                    .append(r[1] == null ? "NULL" : quoted(r[1]))
                    .append(r[3] == null ? "" : ",\n    " + quoted(r[3])).append(");\n");
        }
        sb.append("  ctx_entity.compile(").append(Sql.lit(policy)).append(");\n");
        sb.append("END;\n/\n");
        return sb.toString();
    }

    /**
     * Die Regel als XML für ADD_EXTRACT_RULE. Oracle führt den Kommentar einer Regel
     * in einer eigenen Spalte (ERL_COMMENTS); fehlt er im gespeicherten Text, kommt er
     * vor {@code </rule>} wieder hinein. Ist der gespeicherte Text kein XML (nur der
     * Ausdruck), wird die Regel aus Ausdruck, Typ und Kommentar gebaut.
     */
    static String ruleXml(String rule, String type, String comments) {
        String r = rule == null ? "" : rule.trim();
        String c = comments == null || comments.trim().isEmpty() ? null : comments.trim();
        if (!r.startsWith("<rule")) {
            return "<rule><expression>" + r + "</expression><type>" + (type == null ? "" : type.trim()) + "</type>"
                    + (c == null ? "" : "<comments>" + c + "</comments>") + "</rule>";
        }
        if (c != null && !r.contains("<comments>") && r.endsWith("</rule>")) {
            return r.substring(0, r.length() - "</rule>".length()) + "<comments>" + c + "</comments></rule>";
        }
        return r;
    }

    private static String bool(String v) {
        if (v == null) {
            return "TRUE";
        }
        String t = v.trim().toUpperCase(Locale.ROOT);
        return t.startsWith("N") || t.startsWith("F") || t.equals("0") ? "FALSE" : "TRUE";
    }

    /** Literal mit q'[…]', wenn der Text Hochkommas enthält und kein „]'“. */
    static String quoted(String s) {
        if (s == null) {
            return "NULL";
        }
        if (s.indexOf('\'') >= 0 && !s.contains("]'")) {
            return "q'[" + s + "]'";
        }
        return Sql.lit(s);
    }
}
