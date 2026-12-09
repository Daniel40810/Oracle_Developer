package com.dan.oradev.conn;

/** Ereignisse des {@link ConnectionManager}; alle Aufrufe kommen auf dem EDT an. */
public interface ConnectionListener {

    void sessionOpened(OraSession session);

    void sessionClosed(OraSession session);

    /** @param session die neue aktive Sitzung oder {@code null} */
    void activeSessionChanged(OraSession session);
}
