package com.dan.oradev.ps;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Eine PowerShell-Sitzung: ein dauerhafter Prozess, in dem Skripte und
 * Konsoleneingaben nacheinander laufen und Variablen erhalten bleiben.
 *
 * <p>Der Prozess startet mit einem kleinen Startskript (als
 * {@code -EncodedCommand}, damit keine Skriptdatei nötig ist). Es führt jeden
 * Auftrag in einem eigenen Runspace aus und leitet dabei alle Ausgabekanäle
 * in einen Strom, damit Ausgaben, Meldungen und Fehler in der Reihenfolge
 * ankommen, in der das Skript sie schreibt. Es liest währenddessen weiter die
 * Standardeingabe und kann so einen laufenden Auftrag abbrechen, ohne die
 * Sitzung zu verlieren. Aufträge und Antworten gehen zeilenweise und
 * Base64-kodiert über die Standardkanäle; die Zeichenkodierung der Konsole
 * spielt deshalb keine Rolle.</p>
 */
public final class PsHost {

    /** Kennung am Anfang jeder Protokollzeile des Startskripts. */
    static final String MARK = "#~oradev~#";

    /** Art einer Ausgabezeile. */
    public enum Kind {
        /** Ausgabe der Pipeline. */
        OUT,
        /** Fehler. */
        ERR,
        /** Write-Warning. */
        WARN,
        /** Write-Verbose und Write-Debug. */
        VERB,
        /** Write-Host und Write-Information. */
        INFO,
        /** Zeilen, die ein Programm am Protokoll vorbei schreibt. */
        RAW
    }

    /** Ende eines Auftrags. */
    public enum State { OK, ERROR, STOPPED }

    /** Meldungen der Sitzung (auf dem EDT). */
    public interface Listener {
        /** Die Sitzung ist bereit. */
        void ready(String version, String location);

        void output(Kind kind, String text);

        /**
         * @param location Arbeitsverzeichnis der Sitzung nach dem Auftrag
         */
        void done(State state, long millis, String location);

        /** Der Prozess ist beendet oder ließ sich nicht starten. */
        void exited(String reason);
    }

    /**
     * Wer Anfragen aus der Sitzung beantwortet: SQL auf der offenen
     * Verbindung, Ergebnisse holen und zeigen. Die Aufrufe kommen auf dem EDT an.
     */
    public interface Requests {
        /**
         * @param type  SQL, GRID, SHOW, CONN oder DROP
         * @param id    Kennung der Anfrage innerhalb der Sitzung
         * @param reply Weg zurück in die Sitzung; darf von jedem Thread benutzt werden
         */
        void request(String type, String id, String payload, Reply reply);

        /** Die Sitzung ist weg (beendet oder neu gestartet); offene Anfragen sind hinfällig. */
        void sessionLost();
    }

    /** Antwortkanal einer Anfrage. Gehört zu genau einem Prozess: Nach einem Neustart verpufft er. */
    public final class Reply {
        private final int gen;
        private final String id;

        Reply(int gen, String id) {
            this.gen = gen;
            this.id = id;
        }

        /**
         * @param kind C Spalten, R Zeilen, I Hinweis, W Warnung, E Fehler (beendet die Anfrage), Z Ende
         */
        public void send(char kind, String text) {
            if (gen == generation) {
                write("ANS " + id + " " + kind + " " + Base64.getEncoder().encodeToString(
                        (text == null ? "" : text).getBytes(StandardCharsets.UTF_8)));
            }
        }

        /** {@code false}, sobald der Prozess dieser Anfrage nicht mehr läuft. */
        public boolean isAlive() {
            return gen == generation;
        }
    }

    /**
     * Das Startskript. Es darf die Variable für Pipeline-Eingaben nicht
     * verwenden: Sonst liest PowerShell selbst die Standardeingabe leer, über
     * die hier die Aufträge kommen.
     */
    static final String BOOTSTRAP = """
            $ErrorActionPreference = 'Continue'
            $mark = '#~oradev~#'
            $utf8 = New-Object System.Text.UTF8Encoding($false)
            try { [Console]::OutputEncoding = $utf8 } catch { }
            if ($PSStyle) { $PSStyle.OutputRendering = 'PlainText' }
            function Send([string]$type, [string]$id, [string]$text) {
                if ($null -eq $text) { $text = '' }
                if ($type -eq 'ERR') { $global:oradevSawError = $true }
                [Console]::Out.WriteLine($mark + ' ' + $type + ' ' + $id + ' ' + [Convert]::ToBase64String($utf8.GetBytes($text)))
            }
            function ErrText($e) {
                $t = ''
                try { $t = ($e | Out-String -Width 200).TrimEnd() } catch { $t = '' }
                if ([string]::IsNullOrWhiteSpace($t)) { $t = [string]$e }
                return $t
            }
            $rs = [System.Management.Automation.Runspaces.RunspaceFactory]::CreateRunspace()
            $rs.Open()
            $bridge = [hashtable]::Synchronized(@{})
            $bridge['inbox'] = [System.Collections.Queue]::Synchronized((New-Object System.Collections.Queue))
            $bridge['seq'] = 0
            $bridge['waiting'] = $false
            $rs.SessionStateProxy.SetVariable('oradevBridge', $bridge)
            function Ask([string]$text) {
                $p = [System.Management.Automation.PowerShell]::Create()
                $p.Runspace = $rs
                $r = ''
                try {
                    $list = $p.AddScript($text).Invoke()
                    if ($list.Count -gt 0) { $r = [string]$list[0] }
                } catch { $r = '' }
                $p.Dispose()
                return $r
            }
            function Drain {
                foreach ($o in $out.ReadAll()) {
                    $s = [string]$o
                    $kind = 'OUT'
                    if ($s.Length -ge 2 -and $s[0] -eq [char]1) {
                        $k = [string]$s[1]
                        if ($k -ceq 'E') { $kind = 'ERR' } elseif ($k -ceq 'W') { $kind = 'WARN' } elseif ($k -ceq 'V') { $kind = 'VERB' } elseif ($k -ceq 'I') { $kind = 'INFO' }
                        if ($kind -ne 'OUT') { $s = $s.Substring(2) }
                    }
                    Send $kind $id $s
                }
                foreach ($e in $ps.Streams.Error.ReadAll()) { Send 'ERR' $id (ErrText $e) }
                foreach ($w in $ps.Streams.Warning.ReadAll()) { Send 'WARN' $id ([string]$w.Message) }
                foreach ($v in $ps.Streams.Verbose.ReadAll()) { Send 'VERB' $id ([string]$v.Message) }
                foreach ($d in $ps.Streams.Debug.ReadAll()) { Send 'VERB' $id ([string]$d.Message) }
                if ($null -ne $ps.Streams.PSObject.Properties['Information']) {
                    foreach ($i in $ps.Streams.Information.ReadAll()) { Send 'INFO' $id ([string]$i.MessageData) }
                }
                [void]$ps.Streams.Progress.ReadAll()
            }
            [void](Ask 'if ($PSStyle) { $PSStyle.OutputRendering = ''PlainText'' }')
            $wrap = @'
            param($oradevBlock, $oradevWidth)
            . $oradevBlock *>&1 | ForEach-Object {
                $oradevItem = $_
                if ($oradevItem -is [System.Management.Automation.ErrorRecord]) {
                    $oradevText = ''
                    try { $oradevText = ($oradevItem | Out-String -Width 200).TrimEnd() } catch { $oradevText = '' }
                    if ([string]::IsNullOrWhiteSpace($oradevText)) { $oradevText = [string]$oradevItem }
                    foreach ($oradevLine in ($oradevText -split "`r?`n")) { [string][char]1 + 'E' + $oradevLine }
                } elseif ($oradevItem -is [System.Management.Automation.WarningRecord]) {
                    [string][char]1 + 'W' + $oradevItem.Message
                } elseif ($oradevItem -is [System.Management.Automation.VerboseRecord] -or $oradevItem -is [System.Management.Automation.DebugRecord]) {
                    [string][char]1 + 'V' + $oradevItem.Message
                } elseif ($oradevItem -is [System.Management.Automation.InformationRecord]) {
                    [string][char]1 + 'I' + [string]$oradevItem.MessageData
                } else {
                    $oradevItem
                }
            } | Out-String -Stream -Width $oradevWidth
            '@
            $reader = New-Object System.IO.StreamReader([Console]::OpenStandardInput(), $utf8)
            $pending = $reader.ReadLineAsync()
            Send 'READY' '0' ($PSVersionTable.PSVersion.ToString() + "`n" + (Ask '$PWD.Path'))
            $quit = $false
            while (-not $quit) {
                $line = $null
                try { $line = $pending.Result } catch { $line = $null }
                if ($null -eq $line) { break }
                $pending = $reader.ReadLineAsync()
                $parts = $line.Split(' ')
                if ($parts[0] -eq 'EXIT') { break }
                if ($parts[0] -eq 'DEF' -and $parts.Length -ge 2) {
                    $p = [System.Management.Automation.PowerShell]::Create()
                    $p.Runspace = $rs
                    $msg = ''
                    try {
                        [void]$p.AddScript($utf8.GetString([Convert]::FromBase64String($parts[1])), $false).Invoke()
                        foreach ($e in $p.Streams.Error) { $msg = $msg + [string]$e + "`n" }
                    } catch { $msg = [string]$_.Exception.Message }
                    $p.Dispose()
                    Send 'DEFD' '0' $msg
                    continue
                }
                if ($parts[0] -ne 'RUN' -or $parts.Length -lt 4) { continue }
                $id = $parts[1]
                $width = 160
                try { $width = [int]$parts[2] } catch { $width = 160 }
                $code = $utf8.GetString([Convert]::FromBase64String($parts[3]))
                $ps = [System.Management.Automation.PowerShell]::Create()
                $ps.Runspace = $rs
                $feed = New-Object 'System.Management.Automation.PSDataCollection[psobject]'
                $feed.Complete()
                $out = New-Object 'System.Management.Automation.PSDataCollection[psobject]'
                $state = 'OK'
                $global:oradevSawError = $false
                $bridge['waiting'] = $false
                $bridge['inbox'].Clear()
                $watch = [System.Diagnostics.Stopwatch]::StartNew()
                try {
                    $block = [scriptblock]::Create($code)
                    [void]$ps.AddScript($wrap, $false).AddArgument($block).AddArgument($width)
                    $async = $ps.BeginInvoke($feed, $out)
                    while (-not $async.IsCompleted) {
                        Drain
                        while ($pending.IsCompleted -and -not $quit) {
                            $ctl = $null
                            try { $ctl = $pending.Result } catch { $ctl = $null }
                            if ($null -eq $ctl -or $ctl -eq 'EXIT') { $quit = $true } else { $pending = $reader.ReadLineAsync() }
                            if ($quit -or $ctl -eq 'STOP') {
                                $state = 'STOPPED'
                                [void]$ps.BeginStop($null, $null)
                            } elseif ($ctl.StartsWith('ANS ') -and $bridge['waiting']) {
                                $bridge['inbox'].Enqueue($ctl)
                            }
                        }
                        if ($bridge['waiting']) { Start-Sleep -Milliseconds 5 } else { Start-Sleep -Milliseconds 25 }
                    }
                    [void]$ps.EndInvoke($async)
                } catch {
                    $ex = $_.Exception
                    while ($ex -is [System.Management.Automation.MethodInvocationException] -and $null -ne $ex.InnerException) {
                        $ex = $ex.InnerException
                    }
                    if ($ex -is [System.Management.Automation.PipelineStoppedException]) {
                        $state = 'STOPPED'
                    } else {
                        $state = 'ERROR'
                        if ($ex -is [System.Management.Automation.RuntimeException] -and $null -ne $ex.ErrorRecord) {
                            Send 'ERR' $id (ErrText $ex.ErrorRecord)
                        } else {
                            Send 'ERR' $id ([string]$ex.Message)
                        }
                    }
                }
                Drain
                if ($state -eq 'OK' -and ($global:oradevSawError -or $ps.HadErrors)) { $state = 'ERROR' }
                $ps.Dispose()
                Send 'DONE' $id ($state + "`n" + $watch.ElapsedMilliseconds + "`n" + (Ask '$PWD.Path'))
            }
            $rs.Close()
            """;

    private int readyTimeoutMs = 30000;
    private int stopTimeoutMs = 3000;

    private final List<List<String>> candidates;
    private final Listener listener;
    private Process process;
    private BufferedWriter toProcess;
    private boolean ready;
    private boolean busy;
    private boolean closing;
    private volatile int generation;
    private Requests requests;
    private String tools;
    private int runId;
    private String pendingCode;
    private int pendingWidth;
    private String version = "";
    private String location = "";
    private Timer readyTimer;
    private Timer stopTimer;
    private final StringBuilder errTail = new StringBuilder();

    /** Sitzung mit dem PowerShell dieses Rechners: PowerShell 7, wenn vorhanden, sonst Windows PowerShell. */
    public PsHost(Listener listener) {
        this(defaultCandidates(), listener);
    }

    /**
     * @param candidates vollständige Befehlszeilen, die der Reihe nach versucht werden
     */
    public PsHost(List<List<String>> candidates, Listener listener) {
        this.candidates = candidates;
        this.listener = listener;
    }

    /** Die Programme, die als PowerShell in Frage kommen; {@code oradev.powershell} legt eines fest. */
    static List<List<String>> defaultCandidates() {
        List<List<String>> out = new ArrayList<List<String>>();
        String fixed = System.getProperty("oradev.powershell");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<String> exes = fixed != null && !fixed.trim().isEmpty() ? Arrays.asList(fixed.trim())
                : windows ? Arrays.asList("pwsh.exe", "powershell.exe") : Arrays.asList("pwsh");
        for (String exe : exes) {
            out.add(commandLine(exe));
        }
        return out;
    }

    /** Befehlszeile für ein PowerShell-Programm mit dem Startskript. */
    static List<String> commandLine(String exe) {
        String encoded = Base64.getEncoder().encodeToString(BOOTSTRAP.getBytes(StandardCharsets.UTF_16LE));
        return Arrays.asList(exe, "-NoLogo", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded);
    }

    /**
     * Wartezeiten: wie lange der Start dauern darf und wie lange ein Abbruch
     * Zeit hat, bevor der Prozess beendet wird (Vorgabe 30 und 3 Sekunden).
     */
    public void setTimeouts(int readyMs, int stopMs) {
        this.readyTimeoutMs = readyMs;
        this.stopTimeoutMs = stopMs;
    }

    /** Legt fest, wer Anfragen aus der Sitzung beantwortet. */
    public void setRequests(Requests requests) {
        this.requests = requests;
    }

    /**
     * PowerShell-Text, der in jeder neuen Sitzung als Erstes läuft (die
     * Befehle der Brücke). Er passt nicht in die Befehlszeile des Prozesses
     * und kommt deshalb über die Standardeingabe.
     */
    public void setTools(String script) {
        this.tools = script;
    }

    public boolean isReady() { return ready; }
    public boolean isBusy() { return busy; }
    public boolean isRunning() { return process != null && process.isAlive(); }
    public String getVersion() { return version; }

    /** Arbeitsverzeichnis der Sitzung nach dem letzten Auftrag. */
    public String getLocation() { return location; }

    /** Startet den Prozess, wenn er nicht läuft. */
    public void start() {
        if (isRunning() || closing) {
            return;
        }
        ready = false;
        busy = false;
        IOException last = null;
        for (List<String> command : candidates) {
            try {
                ProcessBuilder pb = new ProcessBuilder(command);
                pb.directory(new File(System.getProperty("user.home", ".")));
                process = pb.start();
                last = null;
                break;
            } catch (IOException ex) {
                last = ex;
            }
        }
        if (process == null || last != null) {
            process = null;
            pendingCode = null;
            listener.exited("PowerShell ließ sich nicht starten: " + (last == null ? "kein Programm gefunden" : last.getMessage()));
            return;
        }
        final int gen = ++generation;
        final Process p = process;
        toProcess = new BufferedWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.US_ASCII));
        errTail.setLength(0);
        Thread out = new Thread(() -> readOutput(p, gen), "oradev-ps-out");
        out.setDaemon(true);
        out.start();
        Thread err = new Thread(() -> readErrors(p, gen), "oradev-ps-err");
        err.setDaemon(true);
        err.start();
        readyTimer = new Timer(readyTimeoutMs, e -> {
            if (gen == generation && !ready && isRunning()) {
                String tail = errTail.toString().trim();
                kill();
                pendingCode = null;
                listener.exited("PowerShell meldet sich nicht" + (tail.isEmpty() ? "" : ": " + tail));
            }
        });
        readyTimer.setRepeats(false);
        readyTimer.start();
    }

    /**
     * Führt Text in der Sitzung aus. Läuft der Prozess noch nicht, startet er
     * und der Auftrag folgt, sobald die Sitzung bereit ist.
     *
     * @param width Spaltenzahl, auf die PowerShell Tabellen umbricht
     * @return {@code false}, wenn gerade ein Auftrag läuft
     */
    public boolean run(String code, int width) {
        if (busy || pendingCode != null || closing) {
            return false;
        }
        if (!isRunning() || !ready) {
            pendingCode = code;
            pendingWidth = width;
            start();
            return isRunning();
        }
        send(code, width);
        return true;
    }

    private void send(String code, int width) {
        busy = true;
        runId++;
        String payload = Base64.getEncoder().encodeToString(code.getBytes(StandardCharsets.UTF_8));
        // Ein leerer Auftrag hätte kein viertes Feld; ein Leerzeichen als Skript tut nichts
        if (payload.isEmpty()) {
            payload = Base64.getEncoder().encodeToString(" ".getBytes(StandardCharsets.UTF_8));
        }
        write("RUN " + runId + " " + Math.max(40, Math.min(500, width)) + " " + payload);
    }

    private synchronized void write(String line) {
        try {
            if (toProcess == null) {
                return;
            }
            toProcess.write(line);
            toProcess.write("\n");
            toProcess.flush();
        } catch (IOException ex) {
            // Der Prozess ist weg; der Lesefaden meldet das Ende
        }
    }

    /**
     * Bricht den laufenden Auftrag ab. Reagiert die Sitzung nicht, wird der
     * Prozess beendet und neu gestartet; Variablen der Sitzung sind dann verloren.
     */
    public void stop() {
        if (!busy || !isRunning()) {
            return;
        }
        write("STOP");
        final int gen = generation;
        final int id = runId;
        if (stopTimer != null) {
            stopTimer.stop();
        }
        stopTimer = new Timer(stopTimeoutMs, e -> {
            if (gen == generation && busy && id == runId) {
                kill();
                busy = false;
                listener.output(Kind.ERR, "Der Abbruch griff nicht. Die Sitzung wurde beendet und startet neu; ihre Variablen sind verloren.");
                listener.done(State.STOPPED, 0, location);
                start();
            }
        });
        stopTimer.setRepeats(false);
        stopTimer.start();
    }

    /** Beendet die Sitzung und startet eine neue. */
    public void restart() {
        kill();
        boolean was = busy;
        busy = false;
        pendingCode = null;
        if (was) {
            listener.done(State.STOPPED, 0, location);
        }
        start();
    }

    /** Beendet den Prozess endgültig (Programmende). */
    public void shutdown() {
        closing = true;
        if (isRunning()) {
            write("EXIT");
        }
        kill();
    }

    private void kill() {
        generation++;
        ready = false;
        if (readyTimer != null) {
            readyTimer.stop();
        }
        if (stopTimer != null) {
            stopTimer.stop();
        }
        Process p = process;
        process = null;
        if (requests != null) {
            requests.sessionLost();
        }
        if (p != null) {
            // Auch gestartete Programme (ping, sqlplus …) beenden, sonst bleiben sie hängen
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        }
    }

    // ------------------------------------------------------------------ Lesefäden

    private static String decode(String payload) {
        try {
            return new String(Base64.getDecoder().decode(payload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return payload;
        }
    }

    /** Entfernt Farbsequenzen, falls PowerShell sie trotz Klartext-Einstellung schreibt. */
    static String plain(String text) {
        return text.replaceAll("\u001B\\[[0-9;]*[A-Za-z]", "");
    }

    private void readOutput(final Process p, final int gen) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                final String l = line;
                SwingUtilities.invokeLater(() -> {
                    if (gen == generation) {
                        handle(l);
                    }
                });
            }
        } catch (IOException ex) {
            // Ende des Prozesses
        }
        int code = -1;
        try {
            code = p.waitFor();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        final int exit = code;
        SwingUtilities.invokeLater(() -> {
            if (gen == generation) {
                ended(exit);
            }
        });
    }

    private void readErrors(final Process p, final int gen) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                final String l = plain(line);
                SwingUtilities.invokeLater(() -> {
                    if (gen == generation) {
                        if (errTail.length() < 2000) {
                            errTail.append(l).append('\n');
                        }
                        if (ready) {
                            listener.output(Kind.ERR, l);
                        }
                    }
                });
            }
        } catch (IOException ex) {
            // Ende des Prozesses
        }
    }

    private void handle(String line) {
        if (!line.startsWith(MARK + " ")) {
            listener.output(Kind.RAW, plain(line));
            return;
        }
        String[] f = line.split(" ", 4);
        String type = f.length > 1 ? f[1] : "";
        String text = plain(decode(f.length > 3 ? f[3] : ""));
        if ("READY".equals(type)) {
            String[] v = text.split("\n", 2);
            version = v[0].trim();
            location = v.length > 1 ? v[1].trim() : "";
            ready = true;
            if (readyTimer != null) {
                readyTimer.stop();
            }
            if (tools != null && !tools.isEmpty()) {
                write("DEF " + Base64.getEncoder().encodeToString(tools.getBytes(StandardCharsets.UTF_8)));
            }
            listener.ready(version, location);
            if (pendingCode != null) {
                String code = pendingCode;
                pendingCode = null;
                send(code, pendingWidth);
            }
            return;
        }
        if ("DONE".equals(type)) {
            if (!busy || !String.valueOf(runId).equals(f.length > 2 ? f[2] : "")) {
                return;
            }
            String[] v = text.split("\n", 3);
            State state = State.ERROR;
            try {
                state = State.valueOf(v[0].trim());
            } catch (IllegalArgumentException ex) {
                // unbekannter Zustand gilt als Fehler
            }
            long millis = 0;
            try {
                millis = v.length > 1 ? Long.parseLong(v[1].trim()) : 0;
            } catch (NumberFormatException ex) {
                // ohne Dauer
            }
            if (v.length > 2 && !v[2].trim().isEmpty()) {
                location = v[2].trim();
            }
            busy = false;
            if (stopTimer != null) {
                stopTimer.stop();
            }
            listener.done(state, millis, location);
            return;
        }
        if ("DEFD".equals(type)) {
            if (!text.trim().isEmpty()) {
                listener.output(Kind.ERR, "Die Datenbank-Befehle (Invoke-OraSql, Out-OraGrid …) ließen sich nicht einrichten: "
                        + text.trim());
            }
            return;
        }
        if ("SQL".equals(type) || "GRID".equals(type) || "SHOW".equals(type) || "CONN".equals(type) || "DROP".equals(type)) {
            Reply reply = new Reply(generation, f.length > 2 ? f[2] : "0");
            if (requests == null) {
                reply.send('E', "Diese Sitzung hat keine Verbindung zu Oracle Developer.");
            } else {
                // Nutzdaten ohne das Entfernen von Farbsequenzen: Es ist Text des Skripts, keine Anzeige
                requests.request(type, f.length > 2 ? f[2] : "0", decode(f.length > 3 ? f[3] : ""), reply);
            }
            return;
        }
        try {
            listener.output(Kind.valueOf(type), text);
        } catch (IllegalArgumentException ex) {
            listener.output(Kind.RAW, text);
        }
    }

    private void ended(int exitCode) {
        if (requests != null) {
            requests.sessionLost();
        }
        boolean wasBusy = busy;
        boolean wasReady = ready;
        process = null;
        ready = false;
        busy = false;
        pendingCode = null;
        if (readyTimer != null) {
            readyTimer.stop();
        }
        if (closing) {
            return;
        }
        if (wasBusy) {
            listener.done(State.ERROR, 0, location);
        }
        String tail = errTail.toString().trim();
        listener.exited(wasReady ? "Die PowerShell-Sitzung ist beendet (Code " + exitCode + "). Der nächste Auftrag startet eine neue."
                : "PowerShell hat sich sofort beendet (Code " + exitCode + ")" + (tail.isEmpty() ? "" : ": " + tail));
    }
}
