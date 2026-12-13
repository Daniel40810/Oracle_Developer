package com.dan.oradev.info;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.dan.oradev.info.InfoReader.v;

/**
 * Das Gelesene als Objekte: Tabellen mit Spalten, Constraints, Indizes,
 * Triggern, dazu Sequenzen und erkanntes Autoinkrement. Grundlage für
 * {@link InfoComposer} und die Hinweise.
 */
final class InfoModel {

    static final class Table {
        String name;
        String rows;
        String analyzed;
        boolean stale;
        boolean partitioned;
        boolean iot;
        boolean temporary;
        String duration;
        String compression;
        String comment;
        boolean external;
        long bytes = -1;
        final List<Column> columns = new ArrayList<Column>();
        final List<Constraint> constraints = new ArrayList<Constraint>();
        final List<Index> indexes = new ArrayList<Index>();
        final List<Trigger> triggers = new ArrayList<Trigger>();
        String partitionInfo;

        Constraint primaryKey() {
            for (Constraint c : constraints) {
                if ("P".equals(c.type)) {
                    return c;
                }
            }
            return null;
        }
    }

    static final class Column {
        String table;
        String name;
        String dataType;
        String typeOwner;
        String charLength;
        String charUsed;
        String precision;
        String scale;
        String length;
        boolean nullable;
        boolean virtual;
        boolean identity;
        boolean defaultOnNull;
        String comment;
        String def;
        String lob;

        /** Datentyp wie in DDL, z. B. {@code VARCHAR2(50 CHAR)}, {@code NUMBER(10,2)}, {@code MDSYS.SDO_GEOMETRY}. */
        String type() {
            String t = dataType == null ? "?" : dataType;
            switch (t) {
                case "VARCHAR2":
                case "CHAR":
                    return t + "(" + charLength + ("C".equals(charUsed) ? " CHAR" : " BYTE") + ")";
                case "NVARCHAR2":
                case "NCHAR":
                    return t + "(" + charLength + ")";
                case "NUMBER":
                    if (precision == null && scale == null) {
                        return "NUMBER";
                    }
                    if (precision == null) {
                        return "NUMBER(*," + scale + ")";
                    }
                    return "NUMBER(" + precision + (scale != null && !"0".equals(scale) ? "," + scale : "") + ")";
                case "FLOAT":
                    return precision == null ? "FLOAT" : "FLOAT(" + precision + ")";
                case "RAW":
                    return "RAW(" + length + ")";
                default:
                    if (typeOwner != null && !typeOwner.isEmpty() && !"SYS".equals(typeOwner)
                            && !"PUBLIC".equals(typeOwner)) {
                        return typeOwner + "." + t;
                    }
                    return t;
            }
        }

        String typeWithFlags() {
            StringBuilder sb = new StringBuilder(type());
            if (identity) {
                sb.append(" · Identity");
            }
            if (virtual) {
                sb.append(" · virtuell");
            }
            if (defaultOnNull) {
                sb.append(" · DEFAULT ON NULL");
            }
            if (lob != null) {
                sb.append(" · ").append(lob);
            }
            return sb.toString();
        }
    }

    static final class Constraint {
        String table;
        String name;
        String type;
        String columns;
        String rOwner;
        String rTable;
        String rColumns;
        String deleteRule;
        String status;
        String validated;
        String deferrable;
        String deferred;
        String generated;
        String index;
        String condition;

        /** Systemerzeugtes NOT NULL – steht schon in der Spalte. */
        boolean isNotNullCheck() {
            return "C".equals(type) && condition != null
                    && condition.trim().matches("(?s)\"[^\"]+\" IS NOT NULL") && "GENERATED NAME".equals(generated);
        }

        String typeLabel() {
            switch (type == null ? "" : type) {
                case "P": return "Primärschlüssel";
                case "U": return "Eindeutig";
                case "R": return "Fremdschlüssel";
                case "C": return "Check";
                default: return type;
            }
        }

        String state() {
            List<String> s = new ArrayList<String>();
            if (status != null && !"ENABLED".equals(status)) {
                s.add(status);
            }
            if (validated != null && !"VALIDATED".equals(validated)) {
                s.add(validated);
            }
            if ("DEFERRABLE".equals(deferrable)) {
                s.add("DEFERRABLE " + (deferred == null ? "" : deferred));
            }
            return String.join(", ", s).trim();
        }

        List<String> columnList() {
            List<String> out = new ArrayList<String>();
            if (columns != null) {
                for (String c : columns.split(",")) {
                    if (!c.trim().isEmpty()) {
                        out.add(c.trim());
                    }
                }
            }
            return out;
        }
    }

    static final class Index {
        String table;
        String name;
        String type;
        String uniqueness;
        String columns;
        String itypOwner;
        String itypName;
        String parameters;
        String status;
        String opStatus;
        boolean partitioned;
        String owner;
        String backs;

        boolean isDomain() {
            return itypName != null;
        }

        boolean isSpatial() {
            return "MDSYS".equals(itypOwner);
        }

        boolean isText() {
            return "CTXSYS".equals(itypOwner);
        }

        String kind() {
            if (isDomain()) {
                return "Domain " + itypOwner + "." + itypName;
            }
            String t = type == null ? "" : type;
            String u = "UNIQUE".equals(uniqueness) ? "eindeutig" : "";
            if (t.startsWith("FUNCTION-BASED")) {
                return (u.isEmpty() ? "" : u + ", ") + "funktionsbasiert" + (t.contains("BITMAP") ? " (Bitmap)" : "");
            }
            if (t.equals("BITMAP")) {
                return "Bitmap";
            }
            if (t.equals("IOT - TOP")) {
                return "IOT";
            }
            return u.isEmpty() ? "normal" : u;
        }

        List<String> columnList() {
            List<String> out = new ArrayList<String>();
            if (columns != null) {
                for (String c : columns.split(", ")) {
                    String n = c.trim();
                    if (n.endsWith(" DESC")) {
                        n = n.substring(0, n.length() - 5);
                    }
                    if (!n.isEmpty()) {
                        out.add(n);
                    }
                }
            }
            return out;
        }
    }

    static final class Trigger {
        String name;
        String table;
        String baseType;
        String type;
        String event;
        String status;
        String when;
        String source;
    }

    static final class Sequence {
        String name;
        String min;
        String max;
        String inc;
        String cycle;
        String order;
        String cache;
        String last;
        String usedBy;
    }

    /** Erkanntes Autoinkrement einer Spalte. */
    static final class AutoInc {
        String table;
        String column;
        String sequence;
        /** „Trigger“, „Vorgabe“ oder „Identity“. */
        String kind;
        String trigger;
        String generation;
    }

    final Map<String, Table> tables = new LinkedHashMap<String, Table>();
    /** Spalten von Views (und allem, was keine Tabelle der Liste ist). */
    final Map<String, List<Column>> otherColumns = new LinkedHashMap<String, List<Column>>();
    final List<Constraint> foreignKeys = new ArrayList<Constraint>();
    final Map<String, Sequence> sequences = new LinkedHashMap<String, Sequence>();
    final List<Trigger> triggers = new ArrayList<Trigger>();
    final List<AutoInc> autoIncs = new ArrayList<AutoInc>();
    /** Quelltext je „ART NAME“, z. B. „PACKAGE PKG_HAFEN“. */
    final Map<String, String> source = new LinkedHashMap<String, String>();
    /** Zeilen je „ART NAME“. */
    final Map<String, Long> sourceLines = new LinkedHashMap<String, Long>();
    final Map<String, String> indexExpressions = new HashMap<String, String>();

    static InfoModel of(InfoReader.Data d) {
        InfoModel m = new InfoModel();
        m.read(d);
        return m;
    }

    private void read(InfoReader.Data d) {
        for (String[] r : rows(d, "CI:tables")) {
            Table t = new Table();
            t.name = v(r, 0);
            if (t.name == null) {
                continue;
            }
            t.rows = v(r, 1);
            t.analyzed = v(r, 2);
            t.stale = "YES".equals(v(r, 3));
            t.partitioned = "YES".equals(v(r, 4));
            t.iot = "IOT".equals(v(r, 5));
            t.temporary = "Y".equals(v(r, 6));
            t.duration = v(r, 7);
            t.compression = v(r, 9);
            t.comment = v(r, 10);
            t.external = "J".equals(v(r, 11));
            tables.put(t.name, t);
        }
        Map<String, String> lobs = new HashMap<String, String>();
        for (String[] r : rows(d, "CI:lobs")) {
            lobs.put(v(r, 0) + "." + v(r, 1), "YES".equals(v(r, 2)) ? "SecureFile" : "BasicFile");
        }
        Map<String, AutoInc> identity = new HashMap<String, AutoInc>();
        for (String[] r : rows(d, "CI:identity")) {
            AutoInc a = new AutoInc();
            a.table = v(r, 0);
            a.column = v(r, 1);
            a.generation = v(r, 2);
            a.sequence = v(r, 3);
            a.kind = "Identity";
            identity.put(a.table + "." + a.column, a);
        }
        for (String[] r : rows(d, "CI:columns")) {
            Column c = new Column();
            c.table = v(r, 0);
            c.name = v(r, 2);
            c.dataType = v(r, 3);
            c.typeOwner = v(r, 4);
            c.charLength = v(r, 5);
            c.charUsed = v(r, 6);
            c.precision = v(r, 7);
            c.scale = v(r, 8);
            c.length = v(r, 9);
            c.nullable = !"N".equals(v(r, 10));
            c.virtual = "YES".equals(v(r, 11));
            c.identity = "YES".equals(v(r, 12));
            c.defaultOnNull = "YES".equals(v(r, 13));
            c.comment = v(r, 14);
            c.def = trim(v(r, 15));
            c.lob = lobs.get(c.table + "." + c.name);
            if (c.table == null || c.name == null) {
                continue;
            }
            Table t = tables.get(c.table);
            if (t != null) {
                t.columns.add(c);
            } else {
                otherColumns.computeIfAbsent(c.table, k -> new ArrayList<Column>()).add(c);
            }
        }
        for (String[] r : rows(d, "CI:parts")) {
            Table t = tables.get(v(r, 0));
            if (t != null) {
                String sub = v(r, 2);
                t.partitionInfo = v(r, 1) + (v(r, 5) == null ? "" : " (" + v(r, 5) + ")")
                        + (sub != null && !"NONE".equals(sub) ? ", Unterpartitionen " + sub : "")
                        + (v(r, 3) == null ? "" : ", " + v(r, 3) + " Partitionen")
                        + (v(r, 4) == null ? "" : ", Intervall " + v(r, 4));
            }
        }
        for (String[] r : rows(d, "CI:constraints")) {
            Constraint c = new Constraint();
            c.table = v(r, 0);
            c.name = v(r, 1);
            c.type = v(r, 2);
            c.columns = v(r, 3);
            c.rOwner = v(r, 4);
            c.rTable = v(r, 5);
            c.rColumns = v(r, 6);
            c.deleteRule = v(r, 7);
            c.status = v(r, 8);
            c.validated = v(r, 9);
            c.deferrable = v(r, 10);
            c.deferred = v(r, 11);
            c.generated = v(r, 12);
            c.index = v(r, 13);
            c.condition = v(r, 14);
            Table t = tables.get(c.table);
            if (t == null || c.isNotNullCheck()) {
                continue;
            }
            t.constraints.add(c);
            if ("R".equals(c.type)) {
                foreignKeys.add(c);
            }
        }
        for (String[] r : rows(d, "CI:indexpr")) {
            indexExpressions.put(v(r, 0) + "#" + v(r, 1), trim(v(r, 2)));
        }
        for (String[] r : rows(d, "CI:indexes")) {
            Index x = new Index();
            x.table = v(r, 0);
            x.name = v(r, 1);
            x.type = v(r, 2);
            x.uniqueness = v(r, 3);
            x.columns = v(r, 4);
            x.itypOwner = v(r, 5);
            x.itypName = v(r, 6);
            x.parameters = trim(v(r, 7));
            x.status = v(r, 8);
            x.opStatus = v(r, 9);
            x.partitioned = "YES".equals(v(r, 10));
            x.owner = v(r, 11);
            Table t = tables.get(x.table);
            if (t == null) {
                continue;
            }
            if (x.columns != null && x.columns.contains("SYS_NC")) {
                String[] parts = x.columns.split(", ");
                for (int i = 0; i < parts.length; i++) {
                    String e = indexExpressions.get(x.name + "#" + (i + 1));
                    if (parts[i].startsWith("SYS_NC") && e != null) {
                        parts[i] = e + (parts[i].endsWith(" DESC") ? " DESC" : "");
                    }
                }
                x.columns = String.join(", ", parts);
            }
            for (Constraint c : t.constraints) {
                if (("P".equals(c.type) || "U".equals(c.type)) && x.name.equals(c.index)) {
                    x.backs = c.name;
                }
            }
            t.indexes.add(x);
        }
        for (String[] r : rows(d, "CI:srclines")) {
            sourceLines.put(v(r, 1) + " " + v(r, 0), InfoReader.n(v(r, 2)));
        }
        StringBuilder sb = null;
        String key = null;
        for (String[] r : rows(d, "CI:source")) {
            String k = v(r, 0) + " " + v(r, 1);
            if (!k.equals(key)) {
                if (key != null) {
                    source.put(key, sb.toString());
                }
                key = k;
                sb = new StringBuilder();
            }
            String line = v(r, 3);
            sb.append(line == null ? "\n" : line);
            if (line != null && !line.endsWith("\n")) {
                sb.append('\n');
            }
        }
        if (key != null) {
            source.put(key, sb.toString());
        }
        for (String[] r : rows(d, "CI:triggers")) {
            Trigger g = new Trigger();
            g.name = v(r, 0);
            g.table = v(r, 1);
            g.baseType = v(r, 2);
            g.type = v(r, 3);
            g.event = trim(v(r, 4));
            g.status = v(r, 5);
            g.when = trim(v(r, 6));
            g.source = source.get("TRIGGER " + g.name);
            triggers.add(g);
            Table t = g.table == null ? null : tables.get(g.table);
            if (t != null) {
                t.triggers.add(g);
            }
        }
        for (String[] r : rows(d, "CI:sequences")) {
            Sequence s = new Sequence();
            s.name = v(r, 0);
            s.min = v(r, 1);
            s.max = v(r, 2);
            s.inc = v(r, 3);
            s.cycle = v(r, 4);
            s.order = v(r, 5);
            s.cache = v(r, 6);
            s.last = v(r, 7);
            if (s.name != null) {
                sequences.put(s.name, s);
            }
        }
        findAutoIncrement(identity);
    }

    private static final Pattern NEXTVAL = Pattern.compile("(?i)\"?([A-Z0-9_$#]+)\"?\\s*\\.\\s*NEXTVAL");
    private static final Pattern ASSIGN = Pattern.compile(
            "(?i):NEW\\s*\\.\\s*\"?([A-Z0-9_$#]+)\"?\\s*:=\\s*(?:\"?[A-Z0-9_$#]+\"?\\s*\\.\\s*)?\"?([A-Z0-9_$#]+)\"?\\s*\\.\\s*NEXTVAL");
    private static final Pattern INTO = Pattern.compile(
            "(?is)\"?([A-Z0-9_$#]+)\"?\\s*\\.\\s*NEXTVAL\\s+INTO\\s+:NEW\\s*\\.\\s*\"?([A-Z0-9_$#]+)\"?");

    /** Sequence + Trigger, Vorgabe {@code seq.NEXTVAL} und Identity-Spalten. */
    private void findAutoIncrement(Map<String, AutoInc> identity) {
        autoIncs.addAll(identity.values());
        for (Trigger g : triggers) {
            if (g.source == null || g.table == null) {
                continue;
            }
            String src = stripComments(g.source);
            String seq = null;
            String col = null;
            Matcher a = ASSIGN.matcher(src);
            Matcher b = INTO.matcher(src);
            if (a.find()) {
                col = a.group(1);
                seq = a.group(2);
            } else if (b.find()) {
                seq = b.group(1);
                col = b.group(2);
            } else {
                Matcher n = NEXTVAL.matcher(src);
                if (n.find()) {
                    seq = n.group(1);
                }
            }
            if (seq == null) {
                continue;
            }
            seq = seq.toUpperCase(Locale.ROOT);
            if (col == null) {
                Table t = tables.get(g.table);
                Constraint pk = t == null ? null : t.primaryKey();
                if (pk != null && pk.columnList().size() == 1) {
                    col = pk.columnList().get(0);
                }
            }
            AutoInc ai = new AutoInc();
            ai.table = g.table;
            ai.column = col == null ? null : col.toUpperCase(Locale.ROOT);
            ai.sequence = seq;
            ai.kind = "Trigger";
            ai.trigger = g.name;
            autoIncs.add(ai);
        }
        for (Table t : tables.values()) {
            for (Column c : t.columns) {
                if (c.def == null) {
                    continue;
                }
                Matcher n = NEXTVAL.matcher(c.def);
                if (n.find()) {
                    AutoInc ai = new AutoInc();
                    ai.table = t.name;
                    ai.column = c.name;
                    ai.sequence = n.group(1).toUpperCase(Locale.ROOT);
                    ai.kind = c.identity ? "Identity" : "Vorgabe";
                    if (!c.identity) {
                        autoIncs.add(ai);
                    }
                }
            }
        }
        for (AutoInc ai : autoIncs) {
            Sequence s = ai.sequence == null ? null : sequences.get(ai.sequence);
            if (s != null) {
                String use = ai.table + (ai.column == null ? "" : "." + ai.column)
                        + ("Trigger".equals(ai.kind) ? " (Trigger " + ai.trigger + ")"
                        : "Identity".equals(ai.kind) ? " (Identity)" : " (Vorgabe)");
                s.usedBy = s.usedBy == null ? use : s.usedBy + "; " + use;
            }
        }
    }

    /** Entfernt Kommentare aus PL/SQL, damit auskommentierte NEXTVAL nicht zählen. */
    static String stripComments(String s) {
        return s.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("--[^\n]*", " ");
    }

    List<AutoInc> autoIncOf(String table) {
        List<AutoInc> out = new ArrayList<AutoInc>();
        for (AutoInc a : autoIncs) {
            if (table.equals(a.table)) {
                out.add(a);
            }
        }
        return out;
    }

    static List<String[]> rows(InfoReader.Data d, String tag) {
        InfoReader.Result r = d.get(tag);
        return r == null ? new ArrayList<String[]>() : r.rows().getRows();
    }

    static String trim(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
