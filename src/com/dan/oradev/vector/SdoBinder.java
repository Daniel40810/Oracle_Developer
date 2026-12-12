package com.dan.oradev.vector;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Macht aus einer {@link GeoShape} ein {@code SDO_GEOMETRY}, das sich als
 * Bindewert einfügen lässt. Die beiden Zahlenfelder des Typs kann nur der
 * Oracle-Treiber anlegen ({@code createOracleArray}); das Programm ruft die
 * Methode über ihren Namen, damit es ohne feste Bindung an den Treiber
 * übersetzt.
 */
public final class SdoBinder {

    private final Connection con;
    private final Object owner;
    private final Method createArray;

    /**
     * @throws SQLException wenn die Verbindung keine Oracle-Felder anlegen kann
     */
    public SdoBinder(Connection con) throws SQLException {
        this.con = con;
        Object target = con;
        Method m = null;
        try {
            Class<?> oracle = Class.forName("oracle.jdbc.OracleConnection");
            if (!oracle.isInstance(con) && con.isWrapperFor(oracle)) {
                target = con.unwrap(oracle);
            }
            if (oracle.isInstance(target)) {
                m = oracle.getMethod("createOracleArray", String.class, Object.class);
            }
        } catch (ReflectiveOperationException | SQLException | RuntimeException | LinkageError ex) {
            m = null;
        }
        if (m == null) {
            // eine Verbindung, die die Methode unter einer anderen Schnittstelle anbietet
            for (Class<?> i : con.getClass().getInterfaces()) {
                try {
                    m = i.getMethod("createOracleArray", String.class, Object.class);
                    target = con;
                    break;
                } catch (NoSuchMethodException ex) {
                    m = null;
                }
            }
        }
        if (m == null) {
            throw new SQLException("Diese Verbindung kann kein SDO_GEOMETRY anlegen: createOracleArray fehlt");
        }
        this.owner = target;
        this.createArray = m;
    }

    private Object array(String type, Object values) throws SQLException {
        try {
            return createArray.invoke(owner, type, values);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof SQLException) {
                throw (SQLException) cause;
            }
            throw new SQLException(String.valueOf(cause), cause);
        } catch (IllegalAccessException | RuntimeException ex) {
            throw new SQLException("Feld vom Typ " + type + " ließ sich nicht anlegen: " + ex.getMessage(), ex);
        }
    }

    /**
     * @param srid das Koordinatensystem der Koordinaten; 0: keins
     * @return das Objekt für {@code setObject}
     */
    public Object struct(GeoShape s, int srid) throws SQLException {
        Object point = null;
        Object info = null;
        Object ord = null;
        if (s.isPoint()) {
            double[] p = s.getOrdinates();
            point = con.createStruct("MDSYS.SDO_POINT_TYPE", new Object[] {Double.valueOf(p[0]), Double.valueOf(p[1]),
                p.length > 2 ? Double.valueOf(p[2]) : null});
        } else {
            info = array("MDSYS.SDO_ELEM_INFO_ARRAY", s.getElemInfo());
            ord = array("MDSYS.SDO_ORDINATE_ARRAY", s.getOrdinates());
        }
        return con.createStruct("MDSYS.SDO_GEOMETRY", new Object[] {BigDecimal.valueOf(s.getGtype()),
            srid > 0 ? BigDecimal.valueOf(srid) : null, point, info, ord});
    }
}
