package com.dan.oradev.conn;

/** Anmelderolle einer Verbindung ({@code AS SYSDBA} usw.). */
public enum ConnectionRole {
    DEFAULT("Standard", null),
    SYSDBA("SYSDBA", "sysdba"),
    SYSOPER("SYSOPER", "sysoper");

    private final String label;
    private final String internalLogon;

    ConnectionRole(String label, String internalLogon) {
        this.label = label;
        this.internalLogon = internalLogon;
    }

    public String getLabel() {
        return label;
    }

    /** Wert für die JDBC-Property {@code internal_logon}, {@code null} bei Standard. */
    public String getInternalLogon() {
        return internalLogon;
    }

    @Override
    public String toString() {
        return label;
    }
}
