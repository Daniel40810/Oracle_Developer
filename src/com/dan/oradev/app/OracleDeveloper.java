package com.dan.oradev.app;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.store.Settings;

import javax.swing.SwingUtilities;

/**
 * Einstiegspunkt von Oracle_Developer.
 *
 * <p>Phase 1: Fensterhülle, Dock und Verbindungsmanager. Phase 2: Worksheet
 * mit Editor, Ausführen, Ergebnis-Grid, Ausgabe und Historie. Phase 3:
 * Schemabaum, Objektansichten und PL/SQL-Compile; die Hülle nutzt seither den
 * Steuerhaus-Kern. Phase 4: Geometrie-Erkennung im Ergebnis, Karte mit Ebenen
 * und gekoppelter Auswahl zwischen Grid und Karte. Phase 5: Spatial-Werkzeuge,
 * die SQL erzeugen, Messen und Kontextmenü auf der Karte. Phase 6: PowerShell
 * mit gemeinsamer Sitzung für Skripte und Konsole, dazu Schnipsel. Phase 7:
 * Brücke zwischen SQL und PowerShell (eine Verbindung, eine Ergebnisfläche),
 * Plan-Graph, DBA-Cockpit und das Ant-Ziel {@code exe} für die Paketierung.</p>
 */
public final class OracleDeveloper {

    private OracleDeveloper() { }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                AppLog.error("Unerwarteter Fehler: " + e);
                e.printStackTrace();
            }
        });
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                Settings settings = new Settings();
                PasswordVault vault = DpapiPasswordVault.isSupported()
                        ? new DpapiPasswordVault()
                        : new MemoryPasswordVault();
                MainWindow window = new MainWindow(settings, new ProfileStore(), vault, new ConnectionManager());
                window.show();
            }
        });
    }
}
