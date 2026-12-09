package com.dan.oradev.conn;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

/** Öffnet die physische Verbindung; austauschbar, damit Tests ohne Datenbank laufen. */
public interface ConnectionFactory {

    Connection open(String url, Properties props) throws SQLException;
}
