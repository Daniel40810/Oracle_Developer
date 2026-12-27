package com.dan.oradev.conn;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * Verwaltet die offenen Sitzungen (höchstens eine je Profil) und die aktive
 * Sitzung. Öffnen und Schließen laufen abseits des EDT, Ereignisse kommen auf
 * dem EDT an.
 */
public final class ConnectionManager {

    /** Ergebnis eines asynchronen Verbindungsaufbaus. */
    public interface OpenCallback {
        void opened(OraSession session);

        void failed(ConnectionProfile profile, Exception error);
    }

    private static final ConnectionFactory DRIVER_MANAGER = new ConnectionFactory() {
        @Override
        public Connection open(String url, Properties props) throws SQLException {
            return DriverManager.getConnection(url, props);
        }
    };

    private final ConnectionFactory factory;
    private final Map<String, OraSession> sessions = new LinkedHashMap<String, OraSession>();
    private final List<ConnectionListener> listeners = new CopyOnWriteArrayList<ConnectionListener>();
    private OraSession active;
    private int connectTimeoutMs = 8000;

    public ConnectionManager() {
        this(DRIVER_MANAGER);
    }

    public ConnectionManager(ConnectionFactory factory) {
        this.factory = factory;
    }

    public void addConnectionListener(ConnectionListener l) {
        listeners.add(l);
    }

    public void removeConnectionListener(ConnectionListener l) {
        listeners.remove(l);
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = Math.max(1000, connectTimeoutMs);
    }

    /** JDBC-Properties eines Profils; öffentlich, damit sie prüfbar bleiben. */
    public Properties buildProperties(ConnectionProfile profile, char[] password) {
        Properties props = new Properties();
        props.setProperty("user", profile.getUser());
        props.setProperty("password", password == null ? "" : new String(password));
        String logon = profile.getRole().getInternalLogon();
        if (logon != null) {
            props.setProperty("internal_logon", logon);
        }
        props.setProperty("oracle.net.CONNECT_TIMEOUT", Integer.toString(connectTimeoutMs));
        props.setProperty("v$session.program", "Oracle_Developer");
        return props;
    }

    /**
     * Öffnet eine Sitzung synchron. Nicht vom EDT aus rufen; dafür gibt es
     * {@link #openAsync}. Ist das Profil schon verbunden, wird die bestehende
     * Sitzung aktiv und zurückgegeben.
     */
    public OraSession open(ConnectionProfile profile, char[] password) throws SQLException {
        OraSession existing = getSession(profile.getId());
        if (existing != null) {
            setActive(existing);
            return existing;
        }
        Properties props = buildProperties(profile, password);
        Connection con;
        try {
            con = factory.open(profile.buildUrl(), props);
        } finally {
            props.remove("password");
        }
        if (con == null) {
            throw new SQLException("Kein Treiber für " + profile.buildUrl());
        }
        con.setAutoCommit(false);
        final OraSession session = new OraSession(profile.copy(), con);
        synchronized (sessions) {
            sessions.put(profile.getId(), session);
        }
        onEdt(new Runnable() {
            @Override
            public void run() {
                for (ConnectionListener l : listeners) {
                    l.sessionOpened(session);
                }
            }
        });
        setActive(session);
        return session;
    }

    /** Öffnet eine Sitzung im Hintergrund; der Callback läuft auf dem EDT. */
    public void openAsync(final ConnectionProfile profile, final char[] password, final OpenCallback callback) {
        new SwingWorker<OraSession, Void>() {
            @Override
            protected OraSession doInBackground() throws Exception {
                try {
                    return open(profile, password);
                } finally {
                    if (password != null) {
                        Arrays.fill(password, '\0');
                    }
                }
            }

            @Override
            protected void done() {
                try {
                    callback.opened(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    callback.failed(profile, cause instanceof Exception ? (Exception) cause : ex);
                }
            }
        }.execute();
    }

    /**
     * Öffnet eine Sitzung, die nur der Aufrufer kennt: Sie steht nicht im Baum, wird nicht aktiv und muss vom
     * Aufrufer selbst geschlossen werden. Für Werkzeuge, deren DDL keine offene Transaktion eines Worksheets
     * festschreiben darf. Synchron; nicht vom EDT aus rufen.
     */
    public OraSession openPrivate(ConnectionProfile profile, char[] password) throws SQLException {
        Properties props = buildProperties(profile, password);
        Connection con;
        try {
            con = factory.open(profile.buildUrl(), props);
        } finally {
            props.remove("password");
        }
        if (con == null) {
            throw new SQLException("Kein Treiber für " + profile.buildUrl());
        }
        con.setAutoCommit(false);
        return new OraSession(profile.copy(), con);
    }

    /**
     * Baut eine Verbindung nur zur Probe auf und schließt sie sofort wieder.
     * Synchron; nicht vom EDT aus rufen.
     */
    public String test(ConnectionProfile profile, char[] password) throws SQLException {
        Properties props = buildProperties(profile, password);
        try (Connection con = factory.open(profile.buildUrl(), props)) {
            if (con == null) {
                throw new SQLException("Kein Treiber für " + profile.buildUrl());
            }
            return new OraSession(profile.copy(), con).describe();
        } finally {
            props.remove("password");
        }
    }

    /** Schließt eine Sitzung synchron (offene Transaktion wird zurückgerollt). */
    public void close(final OraSession session) {
        if (session == null) {
            return;
        }
        boolean wasOpen;
        synchronized (sessions) {
            wasOpen = sessions.remove(session.getProfile().getId()) != null;
        }
        if (!wasOpen) {
            return;
        }
        try {
            Connection con = session.getConnection();
            if (!con.isClosed()) {
                try {
                    con.rollback();
                } catch (SQLException ignore) {
                    // Verbindung ist ohnehin weg; schließen genügt.
                }
                con.close();
            }
        } catch (SQLException | RuntimeException ignore) {
            // Beim Schließen gibt es nichts mehr zu retten.
        }
        onEdt(new Runnable() {
            @Override
            public void run() {
                for (ConnectionListener l : listeners) {
                    l.sessionClosed(session);
                }
            }
        });
        if (active == session) {
            List<OraSession> rest = getSessions();
            setActive(rest.isEmpty() ? null : rest.get(rest.size() - 1));
        }
    }

    /** Schließt eine Sitzung im Hintergrund, damit ein hängendes Netz die Oberfläche nicht einfriert. */
    public void closeAsync(final OraSession session) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                close(session);
            }
        }, "oradev-close");
        t.setDaemon(true);
        t.start();
    }

    public void closeAll() {
        for (OraSession s : getSessions()) {
            close(s);
        }
    }

    /**
     * Schließt alle Verbindungen ohne Ereignisse. Gedacht für das Programmende:
     * dort darf nichts mehr auf den EDT warten, sonst hängt der Shutdown-Hook,
     * wenn der EDT selbst das Beenden ausgelöst hat.
     */
    public void shutdown() {
        List<OraSession> open;
        synchronized (sessions) {
            open = new ArrayList<OraSession>(sessions.values());
            sessions.clear();
        }
        active = null;
        for (OraSession s : open) {
            try {
                Connection con = s.getConnection();
                if (!con.isClosed()) {
                    try {
                        con.rollback();
                    } catch (SQLException ignore) {
                        // Schließen genügt.
                    }
                    con.close();
                }
            } catch (SQLException | RuntimeException ignore) {
                // Beim Beenden gibt es nichts mehr zu retten.
            }
        }
    }

    public OraSession getSession(String profileId) {
        synchronized (sessions) {
            return sessions.get(profileId);
        }
    }

    public boolean isConnected(String profileId) {
        return getSession(profileId) != null;
    }

    public List<OraSession> getSessions() {
        synchronized (sessions) {
            return new ArrayList<OraSession>(sessions.values());
        }
    }

    public OraSession getActive() {
        return active;
    }

    public void setActive(final OraSession session) {
        if (active == session) {
            return;
        }
        active = session;
        onEdt(new Runnable() {
            @Override
            public void run() {
                for (ConnectionListener l : listeners) {
                    l.activeSessionChanged(session);
                }
            }
        });
    }

    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(r);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (java.lang.reflect.InvocationTargetException ex) {
                throw new IllegalStateException(ex.getCause());
            }
        }
    }

    /** Macht aus einer JDBC-Ausnahme eine kurze, lesbare Meldung. */
    public static String describeError(Throwable error) {
        String msg = error == null ? "" : error.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return error == null ? "Unbekannter Fehler" : error.getClass().getSimpleName();
        }
        msg = msg.trim();
        int nl = msg.indexOf('\n');
        if (nl >= 0) {
            msg = msg.substring(0, nl).trim();
        }
        // Die Verbindungskennung des Treibers hilft dem Anwender nicht weiter.
        return msg.replaceAll("\\s*\\(CONNECTION_ID=[^)]*\\)", "").trim();
    }
}
