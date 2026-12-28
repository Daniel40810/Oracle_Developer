package com.dan.oradev.info;

import com.dan.oradev.sql.SqlRunner;

import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * Liest über die Verbindung der Sitzung, auf deren Ausführungs-Thread
 * ({@link SqlRunner#work}). Jede Anweisung meldet sich beim {@link SqlRunner.Watch}
 * an, damit „Abbrechen“ sie stoppen kann. Werte kommen als Text, auch CLOB und LONG.
 */
public final class JdbcSource implements InfoSource {

    /** Höchstens so viele Zeilen je Abfrage; mehr hat eine Claude-Info nirgends nötig. */
    public static final int MAX_ROWS = 200000;

    private final Connection con;
    private final SqlRunner.Watch watch;

    public JdbcSource(Connection con, SqlRunner.Watch watch) {
        this.con = con;
        this.watch = watch;
    }

    @Override
    public Rows query(String sql) throws SQLException {
        try (Statement st = con.createStatement()) {
            if (watch != null) {
                watch.statement(st);
            }
            st.setFetchSize(500);
            try (ResultSet rs = st.executeQuery(sql)) {
                return read(rs);
            }
        } finally {
            if (watch != null) {
                watch.statement(null);
            }
        }
    }

    /**
     * Eine Abfrage mit Platzhaltern {@code ?} und ihren Werten als Text. Oracle übersetzt sie nur beim ersten Mal; bei den großen
     * Dictionary-Sichten dauert das länger als das Lesen.
     */
    public Rows query(String sql, List<String> binds) throws SQLException {
        try (PreparedStatement st = con.prepareStatement(sql)) {
            if (watch != null) {
                watch.statement(st);
            }
            for (int i = 0; i < binds.size(); i++) {
                st.setString(i + 1, binds.get(i));
            }
            st.setFetchSize(500);
            try (ResultSet rs = st.executeQuery()) {
                return read(rs);
            }
        } finally {
            if (watch != null) {
                watch.statement(null);
            }
        }
    }

    private static Rows read(ResultSet rs) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        int n = md == null ? 0 : md.getColumnCount();
        List<String> cols = new ArrayList<String>(n);
        for (int i = 1; i <= n; i++) {
            cols.add(md.getColumnLabel(i));
        }
        List<String[]> rows = new ArrayList<String[]>();
        while (rs.next() && rows.size() < MAX_ROWS) {
            String[] r = new String[n];
            for (int i = 0; i < n; i++) {
                r[i] = rs.getString(i + 1);
            }
            rows.add(r);
        }
        return new Rows(cols, rows);
    }

    @Override
    public String callClob(String plsql) throws SQLException {
        try (CallableStatement cs = con.prepareCall(plsql)) {
            if (watch != null) {
                watch.statement(cs);
            }
            cs.registerOutParameter(1, Types.CLOB);
            cs.execute();
            Clob c = cs.getClob(1);
            if (c == null) {
                return null;
            }
            try {
                long n = c.length();
                return n == 0 ? "" : c.getSubString(1, (int) Math.min(Integer.MAX_VALUE, n));
            } finally {
                try {
                    c.free();
                } catch (SQLException | RuntimeException | AbstractMethodError ignore) {
                    // ein temporärer CLOB verschwindet spätestens mit der Sitzung
                }
            }
        } finally {
            if (watch != null) {
                watch.statement(null);
            }
        }
    }

    @Override
    public void call(String plsql) throws SQLException {
        try (Statement st = con.createStatement()) {
            if (watch != null) {
                watch.statement(st);
            }
            st.execute(plsql);
        } finally {
            if (watch != null) {
                watch.statement(null);
            }
        }
    }
}
