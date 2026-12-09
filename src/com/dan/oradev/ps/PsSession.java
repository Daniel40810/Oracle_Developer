package com.dan.oradev.ps;

import com.dan.oradev.sheet.OutputLog;
import com.dan.oradev.sql.RunListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Die PowerShell-Sitzung des Programms: ein {@link PsHost}, sein Protokoll
 * und der Zustand, den Konsole, Skript-Tabs und Statuszeile anzeigen.
 * Skripte und Konsole teilen sich die Sitzung, wie in der ISE.
 */
public final class PsSession implements PsHost.Listener {

    /** Wer den Zustand anzeigt (auf dem EDT). */
    public interface Listener {
        /** Bereit, beschäftigt, Verzeichnis oder Version haben sich geändert. */
        void stateChanged();

        void status(String text);
    }

    private final PsHost host;
    private final OutputLog log = new OutputLog();
    private final List<Listener> listeners = new ArrayList<Listener>();
    private String location = "";
    private String label = "";
    private int width = 160;
    private PsHost.State lastState;

    public PsSession() {
        this.host = new PsHost(this);
    }

    /** Sitzung über einen bestimmten Prozess (Tests). */
    public PsSession(List<List<String>> candidates) {
        this.host = new PsHost(candidates, this);
    }

    /** Verbindet die Sitzung mit der Datenbank: Die Befehle der Brücke gibt es danach in jeder neuen Sitzung. */
    public void setBridge(PsBridge bridge) {
        host.setRequests(bridge);
        host.setTools(PsBridge.toolsScript());
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public OutputLog getLog() { return log; }
    public boolean isBusy() { return host.isBusy(); }
    public boolean isReady() { return host.isReady(); }
    public String getVersion() { return host.getVersion(); }

    /** Arbeitsverzeichnis der Sitzung; leer, solange sie noch nie lief. */
    public String getLocation() { return location; }

    /** Zustand des letzten beendeten Auftrags oder {@code null}. */
    public PsHost.State getLastState() { return lastState; }

    /** Eingabeaufforderung, wie die Konsole sie zeigt. */
    public String getPrompt() {
        return "PS " + location + ">";
    }

    /** Spaltenzahl, auf die PowerShell seine Tabellen umbricht (folgt der Breite der Konsole). */
    public void setWidth(int columns) {
        this.width = Math.max(60, Math.min(400, columns));
    }

    public int getWidth() { return width; }

    /**
     * Führt Text in der Sitzung aus.
     *
     * @param echo  was hinter der Eingabeaufforderung im Protokoll steht (die Eingabe selbst oder ein Hinweis auf das Skript)
     * @param label kurzer Name für die Statuszeile („Konsole", „PS 1")
     * @return {@code false}, wenn die Sitzung beschäftigt ist oder der Text leer
     */
    public boolean run(String code, String echo, String label) {
        if (code == null || code.trim().isEmpty()) {
            return false;
        }
        if (host.isBusy()) {
            tell("PowerShell läuft noch. Umschalt+F5 bricht ab.");
            return false;
        }
        this.label = label;
        log.append(RunListener.Tone.DBMS, getPrompt() + " " + echo);
        if (!host.run(code, width)) {
            log.append(RunListener.Tone.ERROR, "PowerShell nimmt gerade keinen Auftrag an.");
            fire();
            return false;
        }
        tell(label + ": läuft …");
        fire();
        return true;
    }

    /** Bricht den laufenden Auftrag ab. */
    public void stop() {
        if (host.isBusy()) {
            tell("PowerShell: Abbruch angefordert");
            host.stop();
        }
    }

    /** Beendet die Sitzung und startet eine neue; Variablen und Funktionen der alten sind weg. */
    public void restart() {
        log.append(RunListener.Tone.INFO, "Sitzung wird neu gestartet. Variablen und Funktionen der alten Sitzung sind weg.");
        host.restart();
        fire();
    }

    /** Startet den Prozess schon einmal, damit die Konsole Version und Verzeichnis zeigen kann. */
    public void warmUp() {
        host.start();
    }

    public void shutdown() {
        host.shutdown();
    }

    private void tell(String text) {
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.status(text);
        }
    }

    private void fire() {
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.stateChanged();
        }
    }

    // ------------------------------------------------------------------ Meldungen des Prozesses

    @Override
    public void ready(String version, String loc) {
        location = loc;
        log.append(RunListener.Tone.INFO, "PowerShell " + version + " bereit. Skripte und Konsole teilen sich diese Sitzung.");
        fire();
    }

    @Override
    public void output(PsHost.Kind kind, String text) {
        switch (kind) {
            case ERR:
                log.append(RunListener.Tone.ERROR, text);
                break;
            case WARN:
                log.append(RunListener.Tone.WARN, "WARNUNG: " + text);
                break;
            case VERB:
                log.append(RunListener.Tone.INFO, text);
                break;
            default:
                // Leerzeilen gehören zur Formatierung von Tabellen und Listen
                log.append(RunListener.Tone.ECHO, text.isEmpty() ? " " : text);
                break;
        }
    }

    @Override
    public void done(PsHost.State state, long millis, String loc) {
        lastState = state;
        if (loc != null && !loc.isEmpty()) {
            location = loc;
        }
        String took = String.format(Locale.GERMANY, "%.2f s", millis / 1000.0);
        if (state == PsHost.State.STOPPED) {
            log.append(RunListener.Tone.WARN, "Abgebrochen.");
            tell(label + ": abgebrochen");
        } else if (state == PsHost.State.ERROR) {
            tell(label + ": mit Fehlern beendet (" + took + ")");
        } else {
            tell(label + ": fertig (" + took + ")");
        }
        fire();
    }

    @Override
    public void exited(String reason) {
        log.append(RunListener.Tone.ERROR, reason);
        tell("PowerShell: " + reason);
        fire();
    }
}
