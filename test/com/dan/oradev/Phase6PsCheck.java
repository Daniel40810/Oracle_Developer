package com.dan.oradev;

import com.dan.oradev.ps.PsHost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.SwingUtilities;

/**
 * Prüft die PowerShell-Sitzung gegen das echte PowerShell dieses Rechners
 * (PowerShell 7, wenn vorhanden, sonst Windows PowerShell). Der Lauf braucht
 * keine Datenbank und ändert nichts am Rechner: Er rechnet, schreibt Texte,
 * wechselt in der Sitzung das Verzeichnis und bricht einen Wartebefehl ab.
 *
 * <p>Mit {@code -Doradev.powershell=powershell.exe} lässt sich ein bestimmtes
 * Programm festlegen.</p>
 */
public final class Phase6PsCheck {

    private static int passed;
    private static int failed;

    private Phase6PsCheck() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
    }

    private static final class Rec implements PsHost.Listener {
        final List<String> out = new ArrayList<String>();
        final List<String> exits = new ArrayList<String>();
        int ready;
        int done;
        String version = "";
        String location = "";
        PsHost.State state;
        long millis;

        @Override
        public void ready(String v, String loc) {
            ready++;
            version = v;
            location = loc;
        }

        @Override
        public void output(PsHost.Kind kind, String text) {
            out.add(kind + ":" + text);
        }

        @Override
        public void done(PsHost.State s, long ms, String loc) {
            done++;
            state = s;
            millis = ms;
            location = loc;
        }

        @Override
        public void exited(String reason) {
            exits.add(reason);
        }
    }

    private interface Cond {
        boolean ok();
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    private static PsHost host;
    private static Rec rec;

    /** Führt Text aus und wartet auf das Ende; {@code false}, wenn es in der Zeit nicht kommt. */
    private static boolean run(final String code, long timeoutMs) throws Exception {
        final int before = rec.done;
        final boolean[] accepted = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            rec.out.clear();
            accepted[0] = host.run(code, 100);
        });
        return accepted[0] && waitFor(() -> rec.done > before, timeoutMs);
    }

    private static String shown() {
        String s = rec.out.toString();
        return s.length() > 300 ? s.substring(0, 300) + " …" : s;
    }

    private static boolean has(String entry) {
        return rec.out.contains(entry);
    }

    private static boolean hasKind(String kind, String part) {
        for (String s : rec.out) {
            if (s.startsWith(kind + ":") && s.contains(part)) {
                return true;
            }
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        rec = new Rec();
        SwingUtilities.invokeAndWait(() -> {
            host = new PsHost(rec);
            host.start();
        });
        long t0 = System.currentTimeMillis();
        boolean up = waitFor(() -> rec.ready == 1 || !rec.exits.isEmpty(), 35000);
        check("PowerShell startet und meldet sich" + (rec.exits.isEmpty() ? "" : ": " + rec.exits.get(0)), up && rec.ready == 1);
        if (rec.ready != 1) {
            System.out.println();
            System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
            System.exit(1);
        }
        System.out.println("  PowerShell " + rec.version + ", Start in " + (System.currentTimeMillis() - t0) + " ms, Verzeichnis " + rec.location);

        boolean ok = run("$x = 5\n$x * 2", 15000);
        check("Rechnen: " + shown(), ok && rec.state == PsHost.State.OK && has("OUT:10"));
        ok = run("$x", 15000);
        check("Variablen bleiben zwischen den Aufträgen: " + shown() + " (" + rec.millis + " ms)", ok && has("OUT:5"));
        ok = run("'Größe: 5 €'", 15000);
        check("Umlaute und Eurozeichen kommen unverändert zurück: " + shown(), ok && has("OUT:Größe: 5 €"));
        ok = run("[pscustomobject]@{ Name = 'A'; Wert = 1 }, [pscustomobject]@{ Name = 'B'; Wert = 2 } | Format-Table -AutoSize", 15000);
        check("Tabellen kommen formatiert, ohne Farbsequenzen: " + shown(), ok && hasKind("OUT", "Name") && hasKind("OUT", "Wert")
                && hasKind("OUT", "B") && !rec.out.toString().contains("\u001B"));
        ok = run("Write-Warning 'w1'\nWrite-Verbose 'v1' -Verbose\nWrite-Host 'h1'\nWrite-Error 'e1'\n'weiter'", 15000);
        check("Warnung, ausführliche Meldung, Write-Host und Fehler kommen getrennt an: " + shown(), ok && has("WARN:w1")
                && has("VERB:v1") && has("INFO:h1") && hasKind("ERR", "e1") && has("OUT:weiter") && rec.state == PsHost.State.ERROR);
        int errAt = -1;
        for (int i = 0; i < rec.out.size(); i++) {
            if (errAt < 0 && rec.out.get(i).startsWith("ERR:")) {
                errAt = i;
            }
        }
        check("und zwar in der Reihenfolge, in der das Skript sie schreibt", rec.out.indexOf("WARN:w1") == 0
                && rec.out.indexOf("VERB:v1") == 1 && rec.out.indexOf("INFO:h1") == 2 && errAt == 3
                && rec.out.indexOf("OUT:weiter") == rec.out.size() - 1);
        ok = run("'a'\nWrite-Host 'b'\n'c'\nWrite-Warning 'd'\n'e'", 15000);
        check("Ausgabe und Meldungen im Wechsel bleiben in ihrer Reihenfolge: " + shown(), ok && rec.state == PsHost.State.OK
                && rec.out.equals(java.util.Arrays.asList("OUT:a", "INFO:b", "OUT:c", "WARN:d", "OUT:e")));
        ok = run("throw 'Schluss'\n'nie'", 15000);
        check("Abbrechender Fehler: Meldung da, der Rest läuft nicht: " + shown(), ok && hasKind("ERR", "Schluss") && !has("OUT:nie")
                && rec.state == PsHost.State.ERROR);
        ok = run("if (", 15000);
        check("Syntaxfehler wird gemeldet statt die Sitzung zu beenden: " + shown(), ok && rec.state == PsHost.State.ERROR
                && !rec.out.isEmpty() && rec.out.get(0).startsWith("ERR:") && host.isReady());
        ok = run("function Get-Doppelt($n) { $n * 2 }", 15000) && run("Get-Doppelt 21", 15000);
        check("Funktionen bleiben in der Sitzung: " + shown(), ok && has("OUT:42"));
        String before = rec.location;
        ok = run("Set-Location ([System.IO.Path]::GetTempPath())", 15000);
        check("Verzeichniswechsel kommt an: " + rec.location, ok && !rec.location.isEmpty() && !rec.location.equals(before));
        ok = run("1..2000", 30000);
        check("2000 Zeilen kommen vollständig und in der Reihenfolge (" + rec.out.size() + " Zeilen, " + rec.millis + " ms)", ok
                && rec.out.size() == 2000 && rec.out.get(0).equals("OUT:1") && rec.out.get(1999).equals("OUT:2000"));
        ok = run("[pscustomobject]@{ Lang = 'x' * 350; Kurz = 1 } | Format-Table", 15000);
        boolean narrow = !rec.out.isEmpty();
        int widest = 0;
        for (String s : rec.out) {
            narrow &= s.length() <= 4 + 100;
            widest = Math.max(widest, s.length() - 4);
        }
        check("Tabellen halten die mitgeteilte Breite von 100 Spalten ein (breiteste Zeile: " + widest + ")", ok && narrow
                && hasKind("OUT", "xxxxxxxx"));
        ok = run("'y' * 350", 15000);
        check("Eine lange Textzeile bleibt eine Zeile; die Konsole bricht sie selbst um (" + rec.out.size() + " Zeilen)", ok
                && rec.out.size() == 1 && rec.out.get(0).length() == 4 + 350);
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            ok = run("cmd /c echo nativ", 15000);
            check("Ausgabe eines gestarteten Programms kommt an: " + shown(), ok && has("OUT:nativ"));
        }
        StringBuilder big = new StringBuilder("$summe = 0\n");
        for (int i = 1; i <= 400; i++) {
            big.append("$summe += ").append(i).append("   # Zeile ").append(i).append(" mit Umlaut ä\n");
        }
        big.append("$summe\n");
        ok = run(big.toString(), 30000);
        check("Langes Skript (400 Zeilen) läuft als ein Auftrag: " + shown(), ok && has("OUT:80200"));

        long r0 = System.currentTimeMillis();
        ok = run("Read-Host 'Eingabe'", 8000);
        check("Read-Host wartet nicht endlos, sondern meldet einen Fehler (" + (System.currentTimeMillis() - r0) + " ms): " + shown(),
                ok && rec.state == PsHost.State.ERROR);
        if (!ok) {
            SwingUtilities.invokeAndWait(() -> host.stop());
            waitFor(() -> !host.isBusy() && host.isReady(), 15000);
        }

        final int doneBefore = rec.done;
        final int readyBefore = rec.ready;
        SwingUtilities.invokeAndWait(() -> {
            rec.out.clear();
            host.run("Start-Sleep -Seconds 30\n'nie'", 100);
        });
        Thread.sleep(700);
        long s0 = System.currentTimeMillis();
        SwingUtilities.invokeAndWait(() -> host.stop());
        boolean stopped = waitFor(() -> rec.done > doneBefore, 10000);
        long took = System.currentTimeMillis() - s0;
        check("Abbrechen beendet den laufenden Auftrag (" + took + " ms): " + shown(), stopped && rec.state == PsHost.State.STOPPED
                && !has("OUT:nie"));
        waitFor(() -> host.isReady() && !host.isBusy(), 15000);
        ok = run("$x", 15000);
        check("Der Abbruch hat die Sitzung behalten, die Variable ist noch da: " + shown()
                + (rec.ready > readyBefore ? " (die Sitzung wurde neu gestartet)" : ""), ok && has("OUT:5") && rec.ready == readyBefore);

        SwingUtilities.invokeAndWait(() -> host.shutdown());
        Thread.sleep(800);
        check("Beenden schließt den Prozess", !host.isRunning() && rec.exits.isEmpty());
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }
}
