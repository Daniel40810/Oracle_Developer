package com.dan.oradev;

import com.dan.fcodeeditor.FToken;
import com.dan.fcodeeditor.FTokenType;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.ps.PsConsoleView;
import com.dan.oradev.ps.PsHost;
import com.dan.oradev.ps.PsManager;
import com.dan.oradev.ps.PsScript;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.ps.PsTokenizer;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.snip.SnippetView;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 6 (PowerShell-Sitzung, Skripte, Konsole, Schnipsel).
 * Der PowerShell-Prozess ist hier der Stellvertreter {@link FakePsHost}, der
 * dasselbe Protokoll spricht; das echte Startskript prüft {@link Phase6PsCheck}.
 */
public final class Phase6SmokeTest {

    private static int passed;
    private static int failed;

    private Phase6SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
    }

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    /** Befehlszeile für den Stellvertreter-Prozess. */
    static List<String> fake(String... args) {
        // Der Prozess startet im Benutzerordner; ein Klassenpfad mit relativen Einträgen muss deshalb absolut werden
        StringBuilder cp = new StringBuilder();
        for (String e : System.getProperty("java.class.path").split(File.pathSeparator)) {
            cp.append(cp.length() == 0 ? "" : File.pathSeparator).append(new File(e).getAbsolutePath());
        }
        List<String> cmd = new ArrayList<String>(Arrays.asList(
                new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp", cp.toString(),
                "com.dan.oradev.FakePsHost"));
        cmd.addAll(Arrays.asList(args));
        return cmd;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test6").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testTokenizer();
        testBootstrap();
        testHost();
        testSessionAndConsole();
        testScripts(home);
        testSnippets(home);
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Hervorhebung

    private static FTokenType typeOf(List<FToken> tokens, String text, String part) {
        int at = text.indexOf(part);
        for (FToken t : tokens) {
            if (t.getStart() == at && t.getEnd() == at + part.length()) {
                return t.getType();
            }
        }
        return null;
    }

    private static void testTokenizer() {
        System.out.println("Hervorhebung für PowerShell");
        PsTokenizer tk = new PsTokenizer();
        String code = "# Kommentar mit 'Hochkomma'\n"
                + "<# Block\n   über zwei Zeilen #>\n"
                + "function Get-Groesse { param([int]$Anzahl = 5) }\n"
                + "$dateien = Get-ChildItem -Path $env:TEMP -Recurse | Where-Object { $_.Length -gt 1024 }\n"
                + "if ($dateien.Count -eq 0) { Write-Host 'nichts, ''gar'' nichts' } else { \"Zahl: `\"$($dateien.Count)`\"\" }\n"
                + "$text = @'\nSELECT * FROM dual; # kein Kommentar\n'@\n"
                + "${mit leerzeichen} = [System.IO.Path]::GetTempPath()\n";
        List<FToken> t = tk.tokenize(code);
        boolean ordered = true;
        for (int i = 1; i < t.size(); i++) {
            ordered &= t.get(i).getStart() >= t.get(i - 1).getEnd();
        }
        check("Tokens liegen hintereinander und überlappen nicht", ordered && !t.isEmpty()
                && t.get(t.size() - 1).getEnd() <= code.length());
        check("Zeilen- und Blockkommentar", typeOf(t, code, "# Kommentar mit 'Hochkomma'") == FTokenType.COMMENT
                && typeOf(t, code, "<# Block\n   über zwei Zeilen #>") == FTokenType.COMMENT);
        check("Schlüsselwörter, auch in anderer Schreibweise", typeOf(t, code, "function") == FTokenType.KEYWORD
                && typeOf(t, code, "param") == FTokenType.KEYWORD && typeOf(t, code, "if") == FTokenType.KEYWORD
                && typeOf(tk.tokenize("ForEach ($x in $y) {}"), "ForEach ($x in $y) {}", "ForEach") == FTokenType.KEYWORD);
        check("Cmdlets nach dem Muster Verb-Substantiv", typeOf(t, code, "Get-ChildItem") == FTokenType.CUSTOM
                && typeOf(t, code, "Where-Object") == FTokenType.CUSTOM && typeOf(t, code, "Get-Groesse") == FTokenType.CUSTOM);
        check("Variablen: einfach, mit Laufwerk, automatisch, in Klammern", typeOf(t, code, "$dateien") == FTokenType.KEY
                && typeOf(t, code, "$env:TEMP") == FTokenType.KEY && typeOf(t, code, "$_") == FTokenType.KEY
                && typeOf(t, code, "${mit leerzeichen}") == FTokenType.KEY && typeOf(t, code, "$Anzahl") == FTokenType.KEY);
        check("Vergleichsoperator ist Operator, Parametername nicht", typeOf(t, code, "-gt") == FTokenType.OPERATOR
                && typeOf(t, code, "-eq") == FTokenType.OPERATOR && typeOf(t, code, "-Path") == FTokenType.PUNCTUATION
                && typeOf(t, code, "-Recurse") == FTokenType.PUNCTUATION);
        check("Zeichenketten: verdoppeltes Hochkomma, Gravis vor Anführungszeichen",
                typeOf(t, code, "'nichts, ''gar'' nichts'") == FTokenType.STRING
                && typeOf(t, code, "\"Zahl: `\"$($dateien.Count)`\"\"") == FTokenType.STRING);
        check("Here-String reicht bis zur Schlussmarke, das # darin ist kein Kommentar",
                typeOf(t, code, "@'\nSELECT * FROM dual; # kein Kommentar\n'@") == FTokenType.STRING);
        check("Typangaben und Zahlen", typeOf(t, code, "[int]") == FTokenType.CUSTOM
                && typeOf(t, code, "[System.IO.Path]") == FTokenType.CUSTOM && typeOf(t, code, "1024") == FTokenType.NUMBER);
        String open = "\"offen bis zum Ende\n<# auch offen";
        List<FToken> o = tk.tokenize(open);
        check("Offene Zeichenkette und offener Blockkommentar brechen nicht ab", o.size() == 1
                && o.get(0).getEnd() == open.length() && tk.tokenize("").isEmpty() && !tk.tokenize("$").isEmpty());
    }

    // ------------------------------------------------------------------ Startskript

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            n += s.charAt(i) == c ? 1 : 0;
        }
        return n;
    }

    private static void testBootstrap() throws Exception {
        System.out.println("Startskript");
        java.lang.reflect.Field f = PsHost.class.getDeclaredField("BOOTSTRAP");
        f.setAccessible(true);
        String script = (String) f.get(null);
        check("Klammern im Startskript gehen auf", count(script, '{') == count(script, '}')
                && count(script, '(') == count(script, ')') && count(script, '[') == count(script, ']')
                && count(script, '"') % 2 == 0);
        check("Der eingebettete Skripttext beginnt und endet am Zeilenanfang, und alle Kanäle laufen in einen Strom",
                script.contains("\n$wrap = @'\n") && script.contains("\n'@\n") && script.contains(". $oradevBlock *>&1 |"));
        check("Das Startskript fasst die Pipeline-Eingabe nicht an (sonst läse PowerShell die Aufträge weg)",
                !script.toLowerCase().contains("$input") && !script.contains("[Console]::In.")
                && script.contains("OpenStandardInput") && script.contains("ReadLineAsync"));
        check("Keine Tabulatoren und keine Zeichen außerhalb von ASCII im Startskript", script.indexOf('\t') < 0
                && script.chars().allMatch(c -> c < 128));
        java.lang.reflect.Method m = PsHost.class.getDeclaredMethod("commandLine", String.class);
        m.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<String> cmd = (List<String>) m.invoke(null, "powershell.exe");
        String encoded = cmd.get(cmd.size() - 1);
        check("Aufruf ohne Profil, ohne Rückfragen, ohne Skriptdatei und ohne Eingriff in die Ausführungsrichtlinie",
                cmd.get(0).equals("powershell.exe") && cmd.contains("-NoProfile") && cmd.contains("-NonInteractive")
                && cmd.get(cmd.size() - 2).equals("-EncodedCommand") && !cmd.toString().toLowerCase().contains("executionpolicy")
                && !cmd.contains("-File"));
        check("Das Startskript steht als UTF-16 in Base64 und passt in eine Windows-Befehlszeile (" + encoded.length() + " Zeichen)",
                new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_16LE).equals(script)
                && encoded.length() < 30000);
    }

    // ------------------------------------------------------------------ Prozess

    private static final class Rec implements PsHost.Listener {
        final List<String> out = new ArrayList<String>();
        final List<String> done = new ArrayList<String>();
        final List<String> exits = new ArrayList<String>();
        int ready;
        String version = "";
        String location = "";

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
        public void done(PsHost.State state, long millis, String loc) {
            done.add(state + "@" + loc);
        }

        @Override
        public void exited(String reason) {
            exits.add(reason);
        }
    }

    private static boolean runAndWait(final PsHost host, final Rec rec, final String code) throws Exception {
        final int before = rec.done.size();
        final boolean[] accepted = new boolean[1];
        ui(() -> accepted[0] = host.run(code, 120));
        return accepted[0] && waitFor(() -> rec.done.size() > before, 8000);
    }

    private static void testHost() throws Exception {
        System.out.println("PowerShell-Prozess");
        final Rec rec = new Rec();
        final PsHost[] h = new PsHost[1];
        ui(() -> {
            h[0] = new PsHost(Arrays.asList(Arrays.asList("gibt-es-nicht-oradev"), fake()), rec);
            check("Vor dem ersten Auftrag läuft kein Prozess", !h[0].isRunning() && !h[0].isReady() && !h[0].isBusy());
        });
        check("Erster Auftrag startet den Prozess (zweites Programm, das erste fehlt) und läuft, sobald er bereit ist",
                runAndWait(h[0], rec, "$x = 5\n$x\nWrite-Output 'Größe: 5 €'") && rec.ready == 1 && rec.version.equals("7.9.9")
                && rec.location.equals("/home/fake") && rec.out.equals(Arrays.asList("OUT:5", "OUT:Größe: 5 €"))
                && rec.done.get(0).equals("OK@/home/fake"));
        rec.out.clear();
        check("Variablen bleiben in der Sitzung", runAndWait(h[0], rec, "$x") && rec.out.equals(Arrays.asList("OUT:5")));
        rec.out.clear();
        check("Warnung, ausführliche Meldung, Write-Host und Fehler kommen getrennt an", runAndWait(h[0], rec,
                "Write-Warning 'Achtung'\nWrite-Verbose 'Detail'\nWrite-Host 'Hallo'\nWrite-Error 'kaputt'\nWrite-Output 'weiter'")
                && rec.out.equals(Arrays.asList("WARN:Achtung", "VERB:Detail", "INFO:Hallo", "ERR:kaputt", "OUT:weiter"))
                && rec.done.get(rec.done.size() - 1).startsWith("ERROR@"));
        rec.out.clear();
        check("Abbrechender Fehler beendet den Auftrag, die Sitzung bleibt", runAndWait(h[0], rec, "throw 'Schluss'\n'nie'")
                && rec.out.equals(Arrays.asList("ERR:Schluss")) && rec.done.get(rec.done.size() - 1).startsWith("ERROR@")
                && h[0].isReady());
        rec.out.clear();
        check("Zeile am Protokoll vorbei wird als Ausgabe gezeigt; Farbsequenzen fallen weg", runAndWait(h[0], rec,
                "raw \u001B[32mgrün\u001B[0m direkt\nGet-Width") && rec.out.equals(Arrays.asList("RAW:grün direkt", "OUT:120")));
        check("Verzeichniswechsel kommt mit dem Ende des Auftrags an", runAndWait(h[0], rec, "Set-Location 'C:\\Oracle'")
                && rec.done.get(rec.done.size() - 1).equals("OK@C:\\Oracle") && h[0].getLocation().equals("C:\\Oracle"));
        check("Leerer Text läuft als leerer Auftrag durch", runAndWait(h[0], rec, ""));

        final int doneBefore = rec.done.size();
        final boolean[] second = new boolean[1];
        ui(() -> {
            h[0].run("Start-Sleep 30", 120);
            second[0] = h[0].run("$x", 120);
            check("Während ein Auftrag läuft, wird kein zweiter angenommen", h[0].isBusy() && !second[0]);
        });
        Thread.sleep(200);
        long t0 = System.currentTimeMillis();
        ui(() -> h[0].stop());
        check("Abbrechen beendet den Auftrag in der laufenden Sitzung", waitFor(() -> rec.done.size() > doneBefore, 4000)
                && rec.done.get(rec.done.size() - 1).startsWith("STOPPED@") && System.currentTimeMillis() - t0 < 2500
                && h[0].isReady() && rec.ready == 1);
        rec.out.clear();
        check("Nach dem Abbruch ist die Variable noch da", runAndWait(h[0], rec, "$x") && rec.out.equals(Arrays.asList("OUT:5")));

        final int doneHang = rec.done.size();
        ui(() -> {
            h[0].setTimeouts(30000, 500);
            h[0].run("hang", 120);
        });
        Thread.sleep(150);
        rec.out.clear();
        ui(() -> h[0].stop());
        check("Reagiert der Auftrag nicht, wird der Prozess beendet und neu gestartet, mit Hinweis", waitFor(
                () -> rec.done.size() > doneHang && rec.ready == 2, 8000) && rec.done.get(rec.done.size() - 1).startsWith("STOPPED@")
                && rec.out.size() == 1 && rec.out.get(0).startsWith("ERR:Der Abbruch griff nicht"));
        rec.out.clear();
        check("Die neue Sitzung kennt die alte Variable nicht mehr", runAndWait(h[0], rec, "$x")
                && rec.out.equals(Arrays.asList("OUT:")));

        final int doneExit = rec.done.size();
        ui(() -> h[0].run("exit-host", 120));
        check("Stirbt der Prozess mitten im Auftrag, endet der Auftrag als Fehler und die Sitzung meldet es", waitFor(
                () -> rec.done.size() > doneExit && rec.exits.size() == 1, 5000) && rec.done.get(rec.done.size() - 1).startsWith("ERROR@")
                && rec.exits.get(0).contains("Code 3") && !h[0].isRunning());
        rec.out.clear();
        check("Der nächste Auftrag startet von selbst eine neue Sitzung", runAndWait(h[0], rec, "'wieder da'")
                && rec.ready == 3 && rec.out.equals(Arrays.asList("OUT:wieder da")));
        ui(() -> h[0].shutdown());
        Thread.sleep(300);
        check("Beenden schließt den Prozess, ohne es als Absturz zu melden", !h[0].isRunning() && rec.exits.size() == 1);

        final Rec none = new Rec();
        ui(() -> {
            PsHost missing = new PsHost(Collections.singletonList(Arrays.asList("gibt-es-nicht-oradev")), none);
            boolean accepted = missing.run("'x'", 120);
            check("Kein PowerShell auf dem Rechner: klare Meldung statt Hängen", !accepted && none.exits.size() == 1
                    && none.exits.get(0).startsWith("PowerShell ließ sich nicht starten") && none.done.isEmpty());
        });
        final Rec broken = new Rec();
        final PsHost[] b = new PsHost[1];
        ui(() -> {
            b[0] = new PsHost(Collections.singletonList(fake("kaputt")), broken);
            b[0].run("'x'", 120);
        });
        check("Scheitert das Startskript, steht die Meldung von PowerShell in der Anzeige", waitFor(() -> broken.exits.size() == 1, 5000)
                && broken.exits.get(0).contains("sofort beendet") && broken.exits.get(0).contains("Syntaxfehler in Zeile 1"));
        final Rec mute = new Rec();
        final PsHost[] m = new PsHost[1];
        ui(() -> {
            m[0] = new PsHost(Collections.singletonList(fake("stumm")), mute);
            m[0].setTimeouts(700, 3000);
            m[0].run("'x'", 120);
        });
        check("Meldet sich der Prozess nicht, gibt die Sitzung nach der Wartezeit auf", waitFor(() -> mute.exits.size() == 1, 5000)
                && mute.exits.get(0).startsWith("PowerShell meldet sich nicht") && !m[0].isRunning());
    }

    // ------------------------------------------------------------------ Sitzung und Konsole

    private static final class Said implements PsSession.Listener {
        final List<String> status = new ArrayList<String>();
        int changes;

        @Override
        public void stateChanged() {
            changes++;
        }

        @Override
        public void status(String text) {
            status.add(text);
        }
    }

    private static void testSessionAndConsole() throws Exception {
        System.out.println("Sitzung und Konsole");
        final PsSession[] s = new PsSession[1];
        final PsConsoleView[] c = new PsConsoleView[1];
        final Said said = new Said();
        ui(() -> {
            s[0] = new PsSession(Collections.singletonList(fake()));
            s[0].addListener(said);
            c[0] = new PsConsoleView(s[0]);
            c[0].setSize(900, 300);
            check("Vor dem Start zeigt die Konsole eine leere Eingabeaufforderung", c[0].getPromptText().equals("PS >")
                    && c[0].getTranscript().isEmpty());
            c[0].getInput().setText("   ");
            c[0].submit();
            check("Leere Eingabe tut nichts", c[0].getTranscript().isEmpty() && !s[0].isBusy());
            c[0].getInput().setText("$name = 'Niendorf'");
            c[0].submit();
        });
        check("Eingabe läuft, das Feld ist danach leer, das Protokoll zeigt Eingabeaufforderung und Eingabe", waitFor(
                () -> s[0].getLastState() == PsHost.State.OK && !s[0].isBusy(), 8000) && c[0].getInput().getText().isEmpty()
                && c[0].getTranscript().contains("PS > $name = 'Niendorf'\n") && c[0].getTranscript().contains("PowerShell 7.9.9 bereit")
                && c[0].getPromptText().equals("PS /home/fake>"));
        ui(() -> {
            c[0].getInput().setText("$name");
            c[0].submit();
        });
        check("Ausgabe steht unter der Eingabe", waitFor(() -> c[0].getTranscript().contains("PS /home/fake> $name\nNiendorf\n")
                && !s[0].isBusy(), 5000));
        ui(() -> {
            c[0].getInput().setText("Set-Location 'C:\\Oracle'");
            c[0].submit();
        });
        check("Verzeichniswechsel ändert die Eingabeaufforderung", waitFor(() -> c[0].getPromptText().equals("PS C:\\Oracle>")
                && !s[0].isBusy(), 5000));
        ui(() -> {
            c[0].recall(-1);
            boolean last = c[0].getInput().getText().equals("Set-Location 'C:\\Oracle'");
            c[0].recall(-1);
            c[0].recall(-1);
            c[0].recall(-1);
            boolean first = c[0].getInput().getText().equals("$name = 'Niendorf'");
            c[0].recall(1);
            boolean secondLine = c[0].getInput().getText().equals("$name");
            c[0].recall(1);
            c[0].recall(1);
            check("Pfeil hoch und runter blättern durch die Eingaben, am Ende steht wieder das leere Feld", last && first
                    && secondLine && c[0].getInput().getText().isEmpty());
            c[0].getInput().setText("Write-Error 'geht nicht'");
            c[0].submit();
        });
        check("Fehler stehen im Protokoll, die Statuszeile meldet es", waitFor(() -> s[0].getLastState() == PsHost.State.ERROR
                && !s[0].isBusy(), 5000) && c[0].getTranscript().contains("geht nicht\n")
                && said.status.get(said.status.size() - 1).startsWith("Konsole: mit Fehlern beendet"));
        final int statusBefore = said.status.size();
        ui(() -> {
            c[0].getInput().setText("Start-Sleep 30");
            c[0].submit();
            c[0].getInput().setText("$name");
            c[0].submit();
            check("Läuft ein Auftrag, bleibt die nächste Eingabe stehen und die Statuszeile sagt, warum",
                    c[0].getInput().getText().equals("$name") && said.status.get(said.status.size() - 1).startsWith("PowerShell läuft noch"));
            s[0].stop();
        });
        check("Abbrechen meldet sich im Protokoll und in der Statuszeile", waitFor(() -> s[0].getLastState() == PsHost.State.STOPPED
                && !s[0].isBusy(), 5000) && c[0].getTranscript().contains("Abgebrochen.\n") && said.status.size() > statusBefore
                && said.status.get(said.status.size() - 1).equals("Konsole: abgebrochen"));
        ui(() -> {
            s[0].setWidth(20);
            boolean low = s[0].getWidth() == 60;
            s[0].setWidth(133);
            check("Spaltenzahl folgt der Konsole, mit Unter- und Obergrenze", low && s[0].getWidth() == 133);
            s[0].run("Get-Width", "Get-Width", "Test");
        });
        check("PowerShell bekommt die Spaltenzahl mitgeteilt", waitFor(() -> c[0].getTranscript().contains("> Get-Width\n133\n"), 5000));
        ui(() -> s[0].shutdown());
    }

    // ------------------------------------------------------------------ Skripte

    private static final class Host implements PsManager.Host {
        final List<String> said = new ArrayList<String>();
        int consoles;

        @Override
        public Window window() {
            return null;
        }

        @Override
        public void status(String text) {
            said.add(text);
        }

        @Override
        public void hint(String text) {
            said.add("HINWEIS " + text);
        }

        @Override
        public void showConsole() {
            consoles++;
        }
    }

    private static void testScripts(final File home) throws Exception {
        System.out.println("PowerShell-Skripte");
        final PsSession[] session = new PsSession[1];
        final PsManager[] mgr = new PsManager[1];
        final DockPane[] dock = new DockPane[1];
        final Host host = new Host();
        final PsScript[] s = new PsScript[3];
        final File file = new File(home, "groesse pruefen.ps1");
        ui(() -> {
            session[0] = new PsSession(Collections.singletonList(fake()));
            dock[0] = new DockPane();
            dock[0].setSize(1000, 600);
            mgr[0] = new PsManager(dock[0], session[0], host);
            check("Ohne Skript gibt es nichts auszuführen", mgr[0].getActive() == null && !mgr[0].runScript()
                    && !mgr[0].runSelection());
            s[0] = mgr[0].newScript();
            check("Neues Skript liegt in der Mitte und heißt „PS 1“", mgr[0].getActive() == s[0]
                    && dock[0].getZoneOf(s[0].getId()) == DockZone.CENTER && s[0].getName().equals("PS 1")
                    && dock[0].getViewTitle(s[0].getId()).equals("PS 1") && !s[0].isDirty() && mgr[0].isScript(s[0].getId()));
            s[0].getEditor().setText("$a = 'eins'\n$b = 'zwei'\n$a\n");
            check("Tippen setzt den Stern in den Reiter", s[0].isDirty() && dock[0].getViewTitle(s[0].getId()).equals("* PS 1"));
            s[0].getEditor().setCaretPosition(3);
            mgr[0].runSelection();
        });
        check("Strg+Enter führt die Zeile an der Schreibmarke aus und holt die Konsole", waitFor(
                () -> session[0].getLastState() == PsHost.State.OK && !session[0].isBusy(), 8000) && host.consoles == 1
                && session[0].getLog().getText().contains("> $a = 'eins'\n"));
        ui(() -> {
            s[0].getEditor().select(s[0].getEditor().getText().indexOf("$a\n"), s[0].getEditor().getText().length());
            mgr[0].runSelection();
        });
        check("Mit Auswahl läuft die Auswahl; die Variable aus dem ersten Lauf ist noch da", waitFor(
                () -> session[0].getLog().getText().contains("> $a\neins\n") && !session[0].isBusy(), 5000));
        ui(() -> {
            s[0].getEditor().select(0, 0);
            mgr[0].runScript();
        });
        check("F5 führt das ganze Skript aus; im Protokoll steht ein Hinweis statt des ganzen Textes", waitFor(
                () -> session[0].getLog().getText().contains("> # PS 1 (3 Zeilen)\neins\n") && !session[0].isBusy(), 5000));
        ui(() -> {
            s[0].getEditor().setText("\n$a\n");
            s[0].getEditor().setCaretPosition(0);
            boolean ran = mgr[0].runSelection();
            check("Leere Zeile an der Schreibmarke: Hinweis statt Lauf", !ran && host.said.get(host.said.size() - 1).startsWith("HINWEIS Die Zeile"));
            s[0].getEditor().setText("Write-Output 'Größe: 5 €'\n");
            check("Speichern unter einem Namen", mgr[0].saveTo(s[0], file) && !s[0].isDirty() && s[0].getName().equals("groesse pruefen.ps1")
                    && dock[0].getViewTitle(s[0].getId()).equals("groesse pruefen.ps1"));
        });
        byte[] bytes = Files.readAllBytes(file.toPath());
        check("Datei: UTF-8 mit BOM und Windows-Zeilenenden, damit Windows PowerShell die Umlaute liest", (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF
                && new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).equals("Write-Output 'Größe: 5 €'\r\n"));
        final File ansi = new File(home, "alt.ps1");
        Files.write(ansi.toPath(), "# Größe\r\n'ä'\r\n".getBytes("windows-1252"));
        final File utf16 = new File(home, "ise.ps1");
        java.io.ByteArrayOutputStream u = new java.io.ByteArrayOutputStream();
        u.write(new byte[] {(byte) 0xFF, (byte) 0xFE});
        u.write("'ö' # ISE\r\n".getBytes(StandardCharsets.UTF_16LE));
        Files.write(utf16.toPath(), u.toByteArray());
        ui(() -> {
            try {
                check("Dieselbe Datei öffnet kein zweites Mal", mgr[0].open(file) == s[0] && mgr[0].getScripts().size() == 1);
                s[1] = mgr[0].open(ansi);
                check("Datei ohne BOM in Windows-1252 wird richtig gelesen", s[1].getEditor().getText().equals("# Größe\n'ä'\n")
                        && !s[1].isDirty() && s[1].getName().equals("alt.ps1"));
                s[2] = mgr[0].open(utf16);
                check("UTF-16-Datei, wie die ISE sie schreibt, wird richtig gelesen", s[2].getEditor().getText().equals("'ö' # ISE\n"));
                s[1].getEditor().insert("# neu\n");
                mgr[0].saveTo(s[1], ansi);
            } catch (java.io.IOException ex) {
                check("Dateien öffnen: " + ex, false);
            }
        });
        check("Beim Speichern bleibt die Kodierung der Datei erhalten", new String(Files.readAllBytes(ansi.toPath()), "windows-1252")
                .equals("# neu\r\n# Größe\r\n'ä'\r\n"));
        check("Endungen: .ps1, .psm1 und .psd1 gelten als PowerShell, .sql nicht", PsManager.isPowerShellFile(new File("a.PS1"))
                && PsManager.isPowerShellFile(new File("m.psm1")) && PsManager.isPowerShellFile(new File("d.psd1"))
                && !PsManager.isPowerShellFile(new File("x.sql")));

        final File sf = new File(home, "ps-session.properties");
        ui(() -> {
            try {
                PsScript fresh = mgr[0].newScript();
                fresh.getEditor().setText("'ungespeichert'\n");
                s[2].getEditor().insert("# geändert\n");
                Settings st = new Settings(sf);
                mgr[0].saveSession(st);
                st.save();
            } catch (java.io.IOException ex) {
                check("Sitzung merken: " + ex, false);
            }
        });
        ui(() -> {
            DockPane d2 = new DockPane();
            d2.setSize(1000, 600);
            PsManager m2 = new PsManager(d2, session[0], host);
            int n = m2.restoreSession(new Settings(sf));
            List<PsScript> list = m2.getScripts();
            check("Offene Skripte kommen wieder: Dateien, ungespeicherte Änderungen und namenlose Texte", n == 4 && list.size() == 4
                    && list.get(0).getName().equals("groesse pruefen.ps1") && !list.get(0).isDirty()
                    && list.get(2).getEditor().getText().startsWith("# geändert\n") && list.get(2).isDirty()
                    && list.get(3).getFile() == null && list.get(3).getEditor().getText().equals("'ungespeichert'\n"));
            dock[0].removeView(s[1].getId());
            check("Geschlossenes Skript ist aus der Verwaltung", mgr[0].getScripts().size() == 3 && !mgr[0].isScript(s[1].getId()));
            session[0].shutdown();
        });
    }

    // ------------------------------------------------------------------ Schnipsel

    private static void testSnippets(final File home) throws Exception {
        System.out.println("Schnipsel");
        final File dir = new File(home, "schnipsel-test");
        final SnippetStore store = new SnippetStore(dir);
        List<Snippet> all = store.list();
        int ps = 0;
        int sql = 0;
        boolean sane = true;
        boolean careful = true;
        PsTokenizer tk = new PsTokenizer();
        for (Snippet s : all) {
            ps += s.getLanguage() == Snippet.Language.POWERSHELL ? 1 : 0;
            sql += s.getLanguage() == Snippet.Language.SQL ? 1 : 0;
            // Ausdrücke für mitten in der Zeile (SQL-Funktionen, Formate) enden ohne Zeilenwechsel, alles andere mit
            sane &= !s.getName().isEmpty() && !s.getDescription().isEmpty() && !s.isOwn()
                    && (s.getText().endsWith("\n") || s.getLanguage() == Snippet.Language.SQL);
            if (s.getLanguage() == Snippet.Language.POWERSHELL) {
                sane &= !tk.tokenize(s.getText()).isEmpty();
                String t = s.getText();
                // Was Dienste oder Dateien verändert, darf nicht ohne -WhatIf mitgeliefert werden
                if (t.matches("(?s).*\\b(Restart|Stop|Start|Remove|Set)-(Service|Item)\\b.*")) {
                    careful &= t.contains("-WhatIf");
                }
            }
        }
        check("Mitgeliefert: " + ps + " für PowerShell, " + sql + " für SQL, alle mit Namen und Beschreibung", ps >= 12 && sql >= 4 && sane);
        check("Mitgelieferte Schnipsel, die etwas verändern, tragen -WhatIf", careful);
        check("Ohne Ordner gibt es nur die mitgelieferten, und der Ordner entsteht nicht von selbst", !dir.exists());

        Snippet own = store.save("  Tabellen: zaehlen / pruefen?  ", Snippet.Language.SQL, "-- Zeilen je Tabelle\nSELECT COUNT(*) FROM t;");
        check("Eigener Schnipsel: Datei im Ordner, Name ohne unerlaubte Zeichen, Beschreibung aus der ersten Kommentarzeile",
                own != null && own.isOwn() && own.getFile().getName().equals("Tabellen_ zaehlen _ pruefen_.sql")
                && own.getDescription().equals("Zeilen je Tabelle") && own.getText().endsWith("FROM t;\n")
                && own.getFile().getParentFile().equals(dir));
        Snippet own2 = store.save("Dienste", Snippet.Language.POWERSHELL, "Get-Service\n");
        List<Snippet> now = store.list();
        check("Eigene stehen vor den mitgelieferten, nach Namen sortiert", now.size() == all.size() + 2 && now.get(0).getName().equals("Dienste")
                && now.get(0).getDescription().equals("Eigener Schnipsel") && now.get(1).getName().startsWith("Tabellen")
                && !now.get(2).isOwn());
        boolean rejected = false;
        try {
            store.save(" ?/ ", Snippet.Language.SQL, "x");
            store.save("...", Snippet.Language.SQL, "x");
        } catch (java.io.IOException ex) {
            rejected = true;
        }
        check("Name ohne verwendbares Zeichen wird abgelehnt", rejected || new File(dir, "___.sql").exists());
        check("Mitgelieferte lassen sich nicht löschen, eigene schon", !store.delete(all.get(0)) && store.delete(own2)
                && !own2.getFile().exists() && store.list().size() >= all.size() + 1);

        ui(() -> {
            SnippetView v = new SnippetView(store);
            v.setSize(300, 600);
            final List<Snippet> inserted = new ArrayList<Snippet>();
            v.setHandler(new SnippetView.Handler() {
                @Override
                public void insert(Snippet snippet) {
                    inserted.add(snippet);
                }

                @Override
                public boolean delete(Snippet snippet) {
                    return store.delete(snippet);
                }
            });
            int total = v.getShownCount();
            v.setFilterText("oracle");
            int oracle = v.getShownCount();
            v.setFilterText("sql");
            int sqlOnly = v.getShownCount();
            v.setFilterText("gibt es nicht");
            int none = v.getShownCount();
            v.insertSelected();
            v.setFilterText("listener");
            v.insertSelected();
            check("Suchfeld filtert nach Name, Beschreibung und Sprache; Enter fügt den gewählten ein", total == store.list().size()
                    && oracle >= 3 && oracle < total && sqlOnly >= 5 && none == 0 && inserted.size() == 1
                    && inserted.get(0).getName().equals("Listener-Status") && inserted.get(0).getText().equals("$null | lsnrctl status\n"));
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(300, 600, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            v.setFilterText("");
            v.doLayout();
            v.paint(g);
            g.dispose();
            check("Die Liste lässt sich zeichnen", img.getRGB(150, 300) != 0);
        });
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw6-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final File sf = new File(home, "mw6.properties");
        final MainWindow[] w = new MainWindow[1];
        final PsSession[] session = new PsSession[1];
        ui(() -> {
            session[0] = new PsSession(Collections.singletonList(fake()));
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm, session[0]);
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1300, 820));
            w[0].show();
            boolean all = true;
            for (String id : new String[] {"ps.new", "view.console", "ps.restart", "view.snippets", "snip.save"}) {
                all &= w[0].getBefehle().finde(id) != null;
            }
            check("PowerShell-Befehle sind registriert, ohne Tastenkonflikt", all && w[0].getBefehle().tastenFehler().isEmpty()
                    && "ctrl shift J".equals(w[0].getBefehle().finde("view.snippets").taste)
                    && "ctrl J".equals(w[0].getBefehle().finde("snip.insert").taste));
            check("Beim Start läuft noch kein PowerShell-Prozess", !session[0].isReady() && !w[0].getDock().isOpen(MainWindow.VIEW_CONSOLE));
        });
        cm.open(demo, "x".toCharArray());
        final PsScript[] ps = new PsScript[1];
        final int sqlBefore = db.executed.size();
        ui(() -> {
            w[0].getBefehle().finde("ps.new").ausfuehren();
            ps[0] = w[0].getPsManager().getActive();
            ps[0].getEditor().setText("$ort = 'Niendorf'\n$ort\n");
            ps[0].getEditor().setCaretPosition(0);
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Strg+Enter im PowerShell-Skript läuft in PowerShell, nicht in der Datenbank, und öffnet die Konsole unten", waitFor(
                () -> session[0].getLastState() == PsHost.State.OK && !session[0].isBusy(), 8000) && db.executed.size() == sqlBefore
                && w[0].getDock().isOpen(MainWindow.VIEW_CONSOLE) && w[0].getDock().getZoneOf(MainWindow.VIEW_CONSOLE) == DockZone.BOTTOM
                && w[0].getConsoleView().getTranscript().contains("> $ort = 'Niendorf'\n"));
        ui(() -> w[0].getBefehle().finde("run.script").ausfuehren());
        check("F5 führt das ganze Skript aus", waitFor(() -> w[0].getConsoleView().getTranscript().contains("(2 Zeilen)\nNiendorf\n")
                && !session[0].isBusy(), 5000) && w[0].getStatusBar().getMessage().startsWith("PS 1: fertig"));
        ui(() -> {
            ps[0].getEditor().setText("Start-Sleep 30\n");
            w[0].getBefehle().finde("run.script").ausfuehren();
        });
        waitFor(() -> session[0].isBusy(), 3000);
        ui(() -> w[0].getBefehle().finde("run.cancel").ausfuehren());
        check("Umschalt+F5 bricht den PowerShell-Lauf ab", waitFor(() -> session[0].getLastState() == PsHost.State.STOPPED
                && !session[0].isBusy(), 5000));

        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].insertText("SELECT * FROM network_edges;\n");
            w[0].getBefehle().finde("run.statement").ausfuehren();
        });
        check("Liegt ein Worksheet vorn, geht dieselbe Taste an die Datenbank", waitFor(() -> db.executed.size() > sqlBefore
                && db.executed.get(db.executed.size() - 1).startsWith("SELECT * FROM network_edges"), 5000)
                && w[0].getPsManager().getActive() == null);
        final SnippetView sv = w[0].getSnippetView();
        ui(() -> {
            w[0].getBefehle().finde("view.snippets").ausfuehren();
            check("Strg+Umschalt+J öffnet die Schnipsel links", w[0].getDock().isOpen(MainWindow.VIEW_SNIPPETS)
                    && w[0].getDock().getZoneOf(MainWindow.VIEW_SNIPPETS) == DockZone.LEFT && sv.getShownCount() >= 16);
            int scripts = w[0].getPsManager().getScripts().size();
            sv.setFilterText("Freier Plattenplatz");
            sv.insertSelected();
            PsScript target = w[0].getPsManager().getActive();
            check("PowerShell-Schnipsel bei aktivem Worksheet: ein neues Skript nimmt ihn auf", target != null
                    && w[0].getPsManager().getScripts().size() == scripts + 1
                    && target.getEditor().getText().startsWith("Get-PSDrive -PSProvider FileSystem"));
            int sheets = w[0].getSheets().getWorksheets().size();
            sv.setFilterText("Ungültige Objekte");
            sv.insertSelected();
            check("SQL-Schnipsel bei aktivem PowerShell-Skript: ein neues Worksheet nimmt ihn auf",
                    w[0].getSheets().getWorksheets().size() == sheets + 1 && w[0].getPsManager().getActive() == null
                    && w[0].getSheets().getActive().getEditor().getText().contains("FROM user_objects"));
            check("Eigener Schnipsel erscheint sofort in der Liste", w[0].saveSnippet("Mein Test", Snippet.Language.POWERSHELL,
                    "# nur ein Test\nGet-Date\n") && w[0].getStatusBar().getMessage().contains("gespeichert"));
            sv.setFilterText("Mein Test");
            check("und trägt die Beschreibung aus seiner ersten Zeile", sv.getShownCount() == 1 && sv.getShown(0).isOwn()
                    && sv.getShown(0).getDescription().equals("nur ein Test"));
            w[0].getBefehle().finde("ps.restart").ausfuehren();
        });
        check("„Sitzung neu starten“ bringt eine neue Sitzung", waitFor(() -> session[0].isReady()
                && w[0].getConsoleView().getTranscript().contains("Sitzung wird neu gestartet"), 8000));
        ui(() -> w[0].shutdown());
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Offene Skripte, Konsole und Schnipsel werden gemerkt", saved.contains("scripts.count=2")
                && saved.contains("view.psconsole.open=1") && saved.contains("view.snippets.open=1"));
        check("Der Schnipsel-Ordner liegt im Datenordner", new File(home, "snippets/Mein Test.ps1").isFile());
    }
}
