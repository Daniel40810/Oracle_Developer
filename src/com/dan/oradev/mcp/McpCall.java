package com.dan.oradev.mcp;

/** Ein laufender Aufruf: wer fragt, und ob er noch gebraucht wird. */
public final class McpCall {

    private final String client;
    private final String version;
    private final boolean modern;
    private String connection;
    private boolean cancelled;
    private Runnable onCancel;

    McpCall(String client, String version, boolean modern) {
        this.client = client;
        this.version = version;
        this.modern = modern;
    }

    /** Name und Version des Programms, das fragt, so wie es sich selbst nennt. */
    public String getClient() { return client; }

    /** Die Protokoll-Fassung dieses Aufrufs. */
    public String getVersion() { return version; }

    /** {@code true} für die Fassung ohne Begrüßung (ab 2026-07-28). */
    public boolean isModern() { return modern; }

    /** Die Verbindung, um die es ging, oder {@code null}. */
    synchronized String getConnection() { return connection; }

    synchronized void setConnection(String name) {
        connection = name;
    }

    public synchronized boolean isCancelled() { return cancelled; }

    /** Was beim Abbruch zu tun ist, etwa die laufende Abfrage anhalten. Ist er schon abgebrochen, läuft es sofort. */
    public void onCancel(Runnable r) {
        boolean now;
        synchronized (this) {
            onCancel = r;
            now = cancelled;
        }
        if (now && r != null) {
            r.run();
        }
    }

    void cancel() {
        Runnable r;
        synchronized (this) {
            if (cancelled) {
                return;
            }
            cancelled = true;
            r = onCancel;
        }
        if (r != null) {
            r.run();
        }
    }
}
