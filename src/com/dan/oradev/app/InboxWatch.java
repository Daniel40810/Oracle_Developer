package com.dan.oradev.app;

import com.dan.oradev.mcp.ScriptInbox;

import java.io.File;
import java.util.Arrays;

import javax.swing.SwingUtilities;

/**
 * Sieht regelmäßig nach, ob Claude ein Skript abgelegt hat, und meldet jede Änderung im Eingang auf dem EDT. Ein Blick in einen kleinen
 * Ordner alle zwei Sekunden: Ein Wächter des Betriebssystems bräuchte den Ordner von Anfang an und hielte ihn fest.
 */
final class InboxWatch {

    private static final int EVERY_MS = 2000;

    private final File dir;
    private final Runnable changed;
    private Thread thread;

    InboxWatch(ScriptInbox inbox, Runnable changed) {
        this.dir = inbox.getDir();
        this.changed = changed;
    }

    synchronized void start() {
        if (thread != null) {
            return;
        }
        thread = new Thread(this::watch, "oradev-eingang");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private void watch() {
        String[] last = null;
        while (!Thread.currentThread().isInterrupted()) {
            String[] now = dir.list();
            if (now != null) {
                Arrays.sort(now);
            }
            if (!Arrays.equals(now, last)) {
                last = now;
                SwingUtilities.invokeLater(changed);
            }
            try {
                Thread.sleep(EVERY_MS);
            } catch (InterruptedException ex) {
                return;
            }
        }
    }
}
