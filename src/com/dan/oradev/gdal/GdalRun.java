package com.dan.oradev.gdal;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;

/**
 * Ein laufender GDAL-Aufruf. Der Prozess bekommt die Umgebung seiner
 * Installation ({@link GdalInstall#applyEnvironment}), seine Ausgabe kommt
 * zeilenweise und maskiert an, der Fortschritt aus der Punktezeile von GDAL
 * als Prozentzahl. Ein Absturz von GDAL trifft nur diesen Prozess.
 */
public final class GdalRun {

    /** Empfänger; bei {@link #start} kommen alle Aufrufe auf dem EDT an. */
    public interface Listener {
        /** Eine Ausgabezeile; {@code error}: sie kam über den Fehlerkanal. */
        void line(boolean error, String text);

        /** Fortschritt in Prozent, 0 bis 100. */
        void progress(int percent);

        void finished(Result result);
    }

    /** Wie ein Aufruf ausging. */
    public static final class Result {
        private final int exitCode;
        private final boolean cancelled;
        private final boolean timedOut;
        private final long millis;
        private final String out;
        private final String err;
        private final String startProblem;

        Result(int exitCode, boolean cancelled, boolean timedOut, long millis, String out, String err, String startProblem) {
            this.exitCode = exitCode;
            this.cancelled = cancelled;
            this.timedOut = timedOut;
            this.millis = millis;
            this.out = out;
            this.err = err;
            this.startProblem = startProblem;
        }

        public int getExitCode() { return exitCode; }
        public boolean isCancelled() { return cancelled; }
        public boolean isTimedOut() { return timedOut; }
        public long getMillis() { return millis; }
        /** Die Standardausgabe ohne die Fortschrittszeile, maskiert. */
        public String getOut() { return out; }
        /** Der Fehlerkanal, maskiert. */
        public String getErr() { return err; }
        /** Warum der Prozess gar nicht startete, oder {@code null}. */
        public String getStartProblem() { return startProblem; }

        public boolean isOk() {
            return startProblem == null && !cancelled && !timedOut && exitCode == 0;
        }

        /** Erste Fehlerzeile von GDAL oder eine eigene Erklärung; leer bei Erfolg. */
        public String problem() {
            if (startProblem != null) {
                return startProblem;
            }
            if (cancelled) {
                return "Abgebrochen";
            }
            if (timedOut) {
                return "Keine Antwort in der vorgesehenen Zeit";
            }
            if (exitCode == 0) {
                return "";
            }
            for (String l : err.split("\n")) {
                if (l.startsWith("ERROR") || l.startsWith("FAILURE")) {
                    return l.trim();
                }
            }
            String first = err.trim().isEmpty() ? out.trim() : err.trim();
            int nl = first.indexOf('\n');
            first = nl < 0 ? first : first.substring(0, nl);
            return first.isEmpty() ? "Beendet mit Code " + exitCode : first.trim();
        }
    }

    private static final int KEEP = 4 * 1024 * 1024;

    private final GdalCommand command;
    private volatile Process process;
    private volatile boolean cancelled;

    private GdalRun(GdalCommand command) {
        this.command = command;
    }

    public GdalCommand getCommand() { return command; }

    /**
     * Startet den Aufruf im Hintergrund.
     *
     * @param others Programmordner der anderen Installationen (sie fallen aus dem Suchpfad)
     */
    public static GdalRun start(GdalCommand command, Collection<File> others, final Listener listener) {
        final GdalRun run = new GdalRun(command);
        final Listener onEdt = new Listener() {
            @Override
            public void line(final boolean error, final String text) {
                SwingUtilities.invokeLater(() -> listener.line(error, text));
            }

            @Override
            public void progress(final int percent) {
                SwingUtilities.invokeLater(() -> listener.progress(percent));
            }

            @Override
            public void finished(final Result result) {
                SwingUtilities.invokeLater(() -> listener.finished(result));
            }
        };
        Thread t = new Thread(() -> onEdt.finished(run.execute(others, onEdt, 0)), "oradev-gdal-" + command.getProgram());
        t.setDaemon(true);
        t.start();
        return run;
    }

    /**
     * Führt den Aufruf aus und wartet auf sein Ende; für kurze Auskünfte
     * (Version, Treiberliste, Datei-Info). Nicht auf dem EDT aufrufen.
     *
     * @param timeoutMs danach wird der Prozess beendet; 0 = ohne Grenze
     */
    public static Result capture(GdalCommand command, Collection<File> others, int timeoutMs) {
        return new GdalRun(command).execute(others, null, timeoutMs);
    }

    /** Beendet den Prozess samt allem, was er selbst gestartet hat. */
    public void cancel() {
        cancelled = true;
        Process p = process;
        if (p != null) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        }
    }

    public boolean isRunning() {
        Process p = process;
        return p != null && p.isAlive();
    }

    private Result execute(Collection<File> others, final Listener listener, int timeoutMs) {
        long t0 = System.currentTimeMillis();
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final Process p;
        try {
            ProcessBuilder pb = new ProcessBuilder(command.commandLine());
            command.getInstall().applyEnvironment(pb.environment(), others);
            pb.directory(new File(System.getProperty("java.io.tmpdir", ".")));
            p = pb.start();
        } catch (IOException | RuntimeException ex) {
            return new Result(-1, false, false, 0, "", "", command.getProgram() + " ließ sich nicht starten: "
                    + command.mask(String.valueOf(ex.getMessage())));
        }
        process = p;
        if (cancelled) {
            p.destroyForcibly();
        }
        try {
            p.getOutputStream().close();
        } catch (IOException ignore) {
            // GDAL liest ohnehin nichts von der Eingabe
        }
        Thread tOut = new Thread(() -> pump(p.getInputStream(), false, out, listener), "oradev-gdal-out");
        Thread tErr = new Thread(() -> pump(p.getErrorStream(), true, err, listener), "oradev-gdal-err");
        tOut.setDaemon(true);
        tErr.setDaemon(true);
        tOut.start();
        tErr.start();
        boolean timedOut = false;
        int code = -1;
        try {
            if (timeoutMs > 0) {
                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    timedOut = true;
                    p.descendants().forEach(ProcessHandle::destroyForcibly);
                    p.destroyForcibly();
                    p.waitFor(2, TimeUnit.SECONDS);
                }
            } else {
                p.waitFor();
            }
            tOut.join(3000);
            tErr.join(3000);
            if (!p.isAlive()) {
                code = p.exitValue();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
        }
        String o;
        String e;
        synchronized (out) {
            o = out.toString();
        }
        synchronized (err) {
            e = err.toString();
        }
        return new Result(code, cancelled, timedOut, System.currentTimeMillis() - t0, o, e, null);
    }

    /**
     * Liest einen Kanal. GDAL schreibt seinen Fortschritt als eine wachsende
     * Zeile ({@code 0...10...20}) ohne Zeilenende; deshalb zeichenweise.
     */
    private void pump(InputStream in, boolean error, StringBuilder keep, Listener listener) {
        StringBuilder line = new StringBuilder();
        int lastPercent = -1;
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            char[] buf = new char[2048];
            int n;
            while ((n = r.read(buf)) >= 0) {
                for (int i = 0; i < n; i++) {
                    char c = buf[i];
                    if (c == '\r') {
                        continue;
                    }
                    if (c == '\n') {
                        // kam die Fortschrittszeile samt ihrem Ende in einem Stück, zählt ihr Stand trotzdem
                        if (!error && listener != null) {
                            int percent = percentOf(line);
                            if (percent > lastPercent) {
                                lastPercent = percent;
                                listener.progress(percent);
                            }
                        }
                        emit(line.toString(), error, keep, listener);
                        line.setLength(0);
                        continue;
                    }
                    line.append(c);
                }
                if (!error && listener != null) {
                    int percent = percentOf(line);
                    if (percent > lastPercent) {
                        lastPercent = percent;
                        listener.progress(percent);
                    }
                }
            }
        } catch (IOException ex) {
            // Kanal zu: der Prozess ist beendet oder wurde abgebrochen
        }
        if (line.length() > 0) {
            emit(line.toString(), error, keep, listener);
        }
    }

    private void emit(String raw, boolean error, StringBuilder keep, Listener listener) {
        if (!error && listener != null && percentOf(raw) >= 0) {
            // die Fortschrittszeile ist als Prozentzahl schon gemeldet; beim stillen Lesen bleibt jede Zeile, wie sie ist
            String rest = raw.replaceFirst("^[0-9.]+( - done\\.)?", "").trim();
            if (rest.isEmpty()) {
                return;
            }
            raw = rest;
        }
        String text = command.mask(raw);
        synchronized (keep) {
            if (keep.length() < KEEP) {
                keep.append(text).append('\n');
            }
        }
        if (listener != null) {
            listener.line(error, text);
        }
    }

    /**
     * Prozentzahl aus der Fortschrittszeile von GDAL: je Zahl oder Punkt
     * 2,5 Prozent. Alles andere ergibt -1.
     */
    public static int percentOf(CharSequence line) {
        int ticks = 0;
        int i = 0;
        int n = line.length();
        if (n == 0 || line.charAt(0) != '0') {
            return -1;
        }
        while (i < n) {
            char c = line.charAt(i);
            if (c == '.') {
                ticks++;
                i++;
            } else if (c >= '0' && c <= '9') {
                while (i < n && line.charAt(i) >= '0' && line.charAt(i) <= '9') {
                    i++;
                }
                ticks++;
            } else {
                break;
            }
        }
        String rest = line.subSequence(i, n).toString();
        if (!rest.isEmpty() && !" - done.".startsWith(rest)) {
            return -1;
        }
        // die Zeile „0" allein kann auch eine gewöhnliche Ausgabe sein; erst ab dem ersten Punkt gilt sie
        if (ticks < 2) {
            return -1;
        }
        return Math.min(100, (int) Math.round((ticks - 1) * 2.5));
    }
}
