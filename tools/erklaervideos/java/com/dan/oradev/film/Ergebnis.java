package com.dan.oradev.film;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.rowset.serial.SerialClob;

/**
 * Ein ganz gelesenes Abfrageergebnis. Der Mitschnitt gibt dem Programm genau das zurück, was er aufgezeichnet hat,
 * und das Abspielen später dasselbe noch einmal. Geometrien (SDO_GEOMETRY) gehen mit allen Attributen in die Datei.
 */
final class Ergebnis {

    /** Mehr Zeilen zeichnet der Mitschnitt je Abfrage nicht auf. */
    static final int ZEILEN = 20_000;
    private static final int ZEICHEN = 400_000;
    private static final int STUECK = 16_000;

    final List<String> namen = new ArrayList<>();
    final List<Integer> arten = new ArrayList<>();
    final List<String> typen = new ArrayList<>();
    /** Werte: String, BigDecimal, Timestamp oder null; bei BLOB nur die Länge, bei RAW die Hex-Ziffern, bei Objekten eine Map. */
    final List<Object[]> zeilen = new ArrayList<>();

    static Ergebnis lies(ResultSet rs) throws SQLException {
        Ergebnis e = new Ergebnis();
        ResultSetMetaData md = rs.getMetaData();
        int n = md.getColumnCount();
        for (int i = 1; i <= n; i++) {
            e.namen.add(md.getColumnLabel(i));
            e.arten.add(md.getColumnType(i));
            e.typen.add(md.getColumnTypeName(i));
        }
        while (e.zeilen.size() < ZEILEN && rs.next()) {
            Object[] z = new Object[n];
            for (int i = 1; i <= n; i++) {
                z[i - 1] = wert(rs, i, e.arten.get(i - 1), e.typen.get(i - 1));
            }
            e.zeilen.add(z);
        }
        return e;
    }

    private static Object wert(ResultSet rs, int i, int art, String typ) throws SQLException {
        switch (art) {
            case Types.NUMERIC, Types.DECIMAL, Types.INTEGER, Types.BIGINT, Types.SMALLINT, Types.TINYINT:
                return rs.getBigDecimal(i);
            case Types.DATE, Types.TIME, Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE, -101, -102:
                return rs.getTimestamp(i);
            case Types.CLOB, Types.NCLOB:
                return text(rs.getClob(i));
            case Types.BLOB:
                Blob b = rs.getBlob(i);
                return b == null ? null : BigDecimal.valueOf(b.length());
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY:
                byte[] r = rs.getBytes(i);
                return r == null ? null : HexFormat.of().withUpperCase().formatHex(r);
            default:
                return istObjekt(art) ? objekt(rs, i, typ) : rs.getString(i);
        }
    }

    /** Spaltenarten, die der Treiber als Objekt liefert. */
    static boolean istObjekt(int art) {
        return art == Types.STRUCT || art == Types.ARRAY || art == Types.REF || art == Types.SQLXML || art == Types.OTHER
                || art == Types.JAVA_OBJECT || art == 2007;
    }

    private static Object objekt(ResultSet rs, int i, String typ) throws SQLException {
        Object o;
        try {
            o = rs.getObject(i);
        } catch (LinkageError e) {
            return Map.of("typ", String.valueOf(typ)); // XMLType braucht eine Bibliothek, die das Programm nicht mitbringt
        }
        try {
            return o == null ? null : zerlegt(o, typ);
        } catch (SQLException | RuntimeException | LinkageError e) {
            return Map.of("typ", String.valueOf(typ));
        }
    }

    private static Object zerlegt(Object o, String typ) throws SQLException {
        if (o == null || o instanceof String || o instanceof BigDecimal) {
            return o;
        }
        if (o instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (o instanceof Struct s) {
            m.put("typ", s.getSQLTypeName());
            m.put("werte", zerlegt(s.getAttributes()));
        } else if (o instanceof Array a) {
            Object f = a.getArray();
            m.put("feld", zerlegt(f instanceof Object[] x ? x : Arrays.stream((double[]) f).boxed().toArray()));
        } else {
            m.put("typ", String.valueOf(typ));
        }
        return m;
    }

    private static List<Object> zerlegt(Object[] werte) throws SQLException {
        List<Object> l = new ArrayList<>();
        for (Object x : werte) {
            l.add(zerlegt(x, null));
        }
        return l;
    }

    static String text(Clob c) throws SQLException {
        if (c == null) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        long ganz = Math.min(c.length(), ZEICHEN);
        while (b.length() < ganz) {
            String stueck = c.getSubString(b.length() + 1L, (int) Math.min(STUECK, ganz - b.length()));
            if (stueck == null || stueck.isEmpty()) {
                break;
            }
            b.append(stueck);
        }
        return b.toString();
    }

    static Clob clob(String s) throws SQLException {
        return s == null ? null : new SerialClob(s.toCharArray());
    }

    static BigDecimal zahl(Object o) {
        return o == null ? null : o instanceof BigDecimal d ? d : new BigDecimal(o.toString().trim());
    }

    static String zeichen(Object o) {
        return o == null ? null : o instanceof BigDecimal d ? (d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString()) : o.toString();
    }

    // ------------------------------------------------------------------ Datei

    void nach(Map<String, Object> m) {
        List<Object> sp = new ArrayList<>();
        for (int i = 0; i < namen.size(); i++) {
            sp.add(List.of(namen.get(i), arten.get(i), typen.get(i) == null ? "" : typen.get(i)));
        }
        m.put("spalten", sp);
        List<Object> zs = new ArrayList<>();
        for (Object[] z : zeilen) {
            List<Object> l = new ArrayList<>();
            for (Object o : z) {
                l.add(o instanceof Timestamp t ? t.toString() : o);
            }
            zs.add(l);
        }
        m.put("zeilen", zs);
    }

    @SuppressWarnings("unchecked")
    static Ergebnis aus(Map<String, Object> m) {
        Ergebnis e = new Ergebnis();
        for (Object o : (List<Object>) m.get("spalten")) {
            List<Object> l = (List<Object>) o;
            e.namen.add((String) l.get(0));
            e.arten.add(zahl(l.get(1)).intValue());
            e.typen.add((String) l.get(2));
        }
        for (Object o : (List<Object>) m.get("zeilen")) {
            Object[] z = ((List<Object>) o).toArray();
            for (int i = 0; i < z.length; i++) {
                int a = e.arten.get(i);
                if (z[i] instanceof String s && (a == Types.DATE || a == Types.TIME || a == Types.TIMESTAMP || a == Types.TIMESTAMP_WITH_TIMEZONE || a == -101 || a == -102)) {
                    z[i] = Timestamp.valueOf(s);
                }
            }
            e.zeilen.add(z);
        }
        return e;
    }

    // ------------------------------------------------------------------ für das Programm

    ResultSet alsResultSet() {
        int[] zeile = {-1};
        boolean[] leer = {false};
        return (ResultSet) huelle(ResultSet.class, (m, a) -> {
            String name = m.getName();
            if (name.startsWith("get") && a != null && a.length >= 1 && (a[0] instanceof Integer || a[0] instanceof String)) {
                int i = a[0] instanceof Integer n ? n - 1 : spalte((String) a[0]);
                Object o = zeilen.get(zeile[0])[i];
                leer[0] = o == null;
                return oderNull(als(name.substring(3), o, arten.get(i)));
            }
            return switch (name) {
                case "next" -> ++zeile[0] < zeilen.size();
                case "wasNull" -> leer[0];
                case "findColumn" -> spalte((String) a[0]) + 1;
                case "getMetaData" -> spalten();
                case "getRow" -> zeile[0] + 1;
                default -> null;
            };
        });
    }

    /** Steht für ein NULL aus der Datenbank; ein bloßes null heißt „kennt der Stellvertreter nicht“. */
    private static final Object NICHTS = new Object();

    private static Object oderNull(Object o) {
        return o == null ? NICHTS : o;
    }

    static Object als(String art, Object o, int typ) throws SQLException {
        return switch (art) {
            case "String", "NString" -> zeichen(o);
            case "Int" -> o == null ? 0 : zahl(o).intValue();
            case "Long" -> o == null ? 0L : zahl(o).longValue();
            case "Double" -> o == null ? 0d : zahl(o).doubleValue();
            case "BigDecimal" -> zahl(o);
            case "Timestamp" -> o;
            case "Date" -> o == null ? null : new Date(((Timestamp) o).getTime());
            case "Clob" -> clob(zeichen(o));
            case "Blob" -> o == null ? null : huelle(Blob.class, (m, a) -> "length".equals(m.getName()) ? (Object) zahl(o).longValue() : null);
            case "Bytes" -> o == null ? null : HexFormat.of().parseHex((String) o);
            case "Object" -> typ == Types.CLOB || typ == Types.NCLOB ? clob((String) o) : zusammen(o);
            default -> throw new SQLException("Mitschnitt kennt get" + art + " nicht");
        };
    }

    /** Aus der Map in der Datei wird wieder ein Objekt mit Attributen, wie es der Treiber liefert. */
    private static Object zusammen(Object o) {
        if (!(o instanceof Map<?, ?> m)) {
            return o;
        }
        if (m.get("feld") instanceof List<?> f) {
            Object[] werte = f.stream().map(Ergebnis::zusammen).toArray();
            return huelle(Array.class, (x, a) -> "getArray".equals(x.getName()) ? werte : null);
        }
        String typ = String.valueOf(m.get("typ"));
        if (!(m.get("werte") instanceof List<?> w)) {
            return "[" + typ + "]";
        }
        Object[] werte = w.stream().map(Ergebnis::zusammen).toArray();
        return huelle(Struct.class, (x, a) -> switch (x.getName()) {
            case "getAttributes" -> werte;
            case "getSQLTypeName" -> typ;
            default -> null;
        });
    }

    private int spalte(String name) throws SQLException {
        for (int i = 0; i < namen.size(); i++) {
            if (namen.get(i).equalsIgnoreCase(name)) {
                return i;
            }
        }
        throw new SQLException("Ungültiger Spaltenname: " + name, "99999", 17006);
    }

    private ResultSetMetaData spalten() {
        return (ResultSetMetaData) huelle(ResultSetMetaData.class, (m, a) -> switch (m.getName()) {
            case "getColumnCount" -> namen.size();
            case "getColumnLabel", "getColumnName" -> namen.get((Integer) a[0] - 1);
            case "getColumnType" -> arten.get((Integer) a[0] - 1);
            case "getColumnTypeName" -> typen.get((Integer) a[0] - 1);
            default -> null;
        });
    }

    /** Ein Stellvertreter für JDBC: Was {@code g} mit null beantwortet, spielt für den Mitschnitt keine Rolle. */
    static Object huelle(Class<?> k, Aufnahme.Griff g) {
        return Proxy.newProxyInstance(Ergebnis.class.getClassLoader(), new Class<?>[] {k}, (p, m, a) -> {
            Object o = m.getDeclaringClass() == Object.class ? null : g.ruf(m, a);
            return o == NICHTS ? null : o != null ? o : sonst(p, m, a);
        });
    }

    /** Schließen, Einstellungen, Object-Methoden. */
    private static Object sonst(Object p, Method m, Object[] a) {
        return switch (m.getName()) {
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            case "toString" -> m.getDeclaringClass().getSimpleName() + " (Mitschnitt)";
            default -> {
                Class<?> r = m.getReturnType();
                yield r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null;
            }
        };
    }
}
