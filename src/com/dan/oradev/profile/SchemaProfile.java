package com.dan.oradev.profile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Das Schema-Profil: je Tabelle eines Schemas, was die Optimizer-Statistik
 * über Zeilen und NULL-Anteile weiß und in welchem Zustand sie ist.
 */
public final class SchemaProfile {

    /** Zustand der Statistik einer Tabelle. */
    public enum State {
        AKTUELL("aktuell"),
        VERALTET("veraltet"),
        KEINE("keine");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    /** Stufe des NULL-Anteils (Anteil leerer Zellen) einer Tabelle. */
    public enum NullLevel {
        KAUM("kaum NULL", "leer < 10 %"),
        TEILS("teils NULL", "10–30 %"),
        VIEL("viel NULL", "≥ 30 %"),
        UNBEKANNT("NULL unbekannt", "ohne Statistik");

        private final String label;
        private final String range;

        NullLevel(String label, String range) {
            this.label = label;
            this.range = range;
        }

        public String getLabel() { return label; }
        public String getRange() { return range; }
    }

    /** Ab diesem Anteil leerer Zellen gilt eine Tabelle als „teils NULL". */
    public static final double TEILS = 10;
    /** Ab diesem Anteil als „viel NULL". */
    public static final double VIEL = 30;

    /** Eine Tabelle des Schemas. */
    public static final class Table {
        private final String name;
        private Long rows;
        private String analyzed;
        private State state = State.KEINE;
        private boolean locked;
        private int columns;
        private int columnsWithStats;
        private int allNull;
        private Double maxNull;
        private Double meanNull;

        Table(String name) {
            this.name = name;
        }

        public String getName() { return name; }

        /** Zeilen laut Statistik oder {@code null}. */
        public Long getRows() { return rows; }

        /** Stand der Statistik ({@code YYYY-MM-DD HH24:MI:SS}) oder {@code null}. */
        public String getAnalyzed() { return analyzed; }
        public State getState() { return state; }

        /** Statistik gesperrt ({@code DBMS_STATS.LOCK_TABLE_STATS}): Erneuern übergeht sie. */
        public boolean isLocked() { return locked; }
        public int getColumns() { return columns; }

        /** Spalten, für die es eine Statistik gibt. */
        public int getColumnsWithStats() { return columnsWithStats; }

        /** Spalten, die in jeder Zeile NULL sind (laut Statistik, Tabelle nicht leer). */
        public int getAllNull() { return allNull; }

        /** Höchster Anteil NULL einer Spalte in Prozent oder {@code null}. */
        public Double getMaxNull() { return maxNull; }

        /** Mittlerer Anteil NULL über die Spalten in Prozent – der Anteil leerer Zellen – oder {@code null}. */
        public Double getMeanNull() { return meanNull; }

        /** Ob die Statistik fehlt oder veraltet ist. */
        public boolean needsStatistics() {
            return state != State.AKTUELL;
        }

        public NullLevel getNullLevel() {
            if (meanNull == null) {
                return NullLevel.UNBEKANNT;
            }
            return meanNull >= VIEL ? NullLevel.VIEL : meanNull >= TEILS ? NullLevel.TEILS : NullLevel.KAUM;
        }

        /** Der Zustand als Text der Liste, etwa „veraltet · gesperrt". */
        public String stateText() {
            return state.getLabel() + (locked ? " · gesperrt" : "");
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final String owner;
    private final List<Table> tables = new ArrayList<Table>();

    public SchemaProfile(String owner) {
        this.owner = owner;
    }

    public String getOwner() { return owner; }

    public List<Table> getTables() {
        return Collections.unmodifiableList(tables);
    }

    public Table table(String name) {
        for (Table t : tables) {
            if (t.name.equals(name)) {
                return t;
            }
        }
        return null;
    }

    /** Tabellen in diesem Zustand. */
    public int count(State s) {
        int n = 0;
        for (Table t : tables) {
            if (t.state == s) {
                n++;
            }
        }
        return n;
    }

    /** Tabellen mit fehlender oder veralteter Statistik, in ihrer Reihenfolge. */
    public List<Table> needingStatistics() {
        List<Table> out = new ArrayList<Table>();
        for (Table t : tables) {
            if (t.needsStatistics()) {
                out.add(t);
            }
        }
        return out;
    }

    private static Long longOf(String s) {
        try {
            return s == null || s.trim().isEmpty() ? null : Long.valueOf(new BigDecimal(s.trim()).longValue());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Double doubleOf(String s) {
        try {
            return s == null || s.trim().isEmpty() ? null : Double.valueOf(s.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int intOf(String s) {
        Long v = longOf(s);
        return v == null ? 0 : v.intValue();
    }

    /** Liest die Antwort von {@link SchemaSql#tablesSql}. */
    public void read(List<String[]> rows) {
        tables.clear();
        for (String[] r : rows) {
            Table t = new Table(r[0]);
            t.rows = longOf(r[1]);
            t.analyzed = r[2] == null || r[2].trim().isEmpty() ? null : r[2].trim();
            t.state = t.analyzed == null ? State.KEINE : "YES".equalsIgnoreCase(r[3]) ? State.VERALTET : State.AKTUELL;
            t.locked = r[4] != null && !r[4].trim().isEmpty();
            t.columns = intOf(r[5]);
            t.columnsWithStats = intOf(r[6]);
            t.allNull = intOf(r[7]);
            t.maxNull = doubleOf(r[8]);
            t.meanNull = doubleOf(r[9]);
            if (t.state == State.KEINE) {
                // ohne Tabellenstatistik sagen alte Spaltenwerte nichts, und Zeilen gibt es keine
                t.rows = null;
                t.maxNull = null;
                t.meanNull = null;
                t.allNull = 0;
            }
            tables.add(t);
        }
    }
}
