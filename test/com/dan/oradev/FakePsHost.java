package com.dan.oradev;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Stellvertreter für den PowerShell-Prozess: spricht dasselbe Protokoll wie
 * das Startskript von {@code PsHost}, versteht aber nur eine Handvoll
 * Anweisungen. Damit lassen sich die Abläufe der Oberfläche auf jedem
 * Rechner prüfen; ob das echte Startskript läuft, prüft {@code Phase6PsCheck}.
 */
public final class FakePsHost {

    private static final String MARK = "#~oradev~#";
    private static final String EOF = "\u0000EOF";

    private FakePsHost() { }

    private static PrintStream out;

    private static void send(String type, String id, String text) {
        out.println(MARK + " " + type + " " + id + " "
                + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
        out.flush();
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static int requests;
    private static boolean stopSeen;
    private static boolean quit;

    /**
     * Schickt eine Anfrage an das Programm und sammelt die Antwortzeilen bis
     * zum Ende (Z) oder Fehler (E). Jede Antwort steht als „Art Text" in der Liste.
     * Kommt währenddessen STOP, wird die Anfrage fallen gelassen.
     */
    private static java.util.List<String> ask(BlockingQueue<String> lines, String type, String... payloads) throws Exception {
        String req = String.valueOf(++requests);
        for (String payload : payloads) {
            send(type, req, payload);
        }
        java.util.List<String> answers = new java.util.ArrayList<String>();
        while (true) {
            String l = lines.take();
            if (l.equals("STOP") || l.equals("EXIT") || l.equals(EOF)) {
                stopSeen = true;
                quit = !l.equals("STOP");
                send("DROP", req, "");
                return answers;
            }
            String[] f = l.split(" ");
            if (f.length < 3 || !f[0].equals("ANS") || !f[1].equals(req)) {
                continue;
            }
            String text = f.length > 3 ? new String(Base64.getDecoder().decode(f[3]), StandardCharsets.UTF_8) : "";
            answers.add(f[2] + " " + text);
            if (f[2].equals("Z") || f[2].equals("E")) {
                return answers;
            }
        }
    }

    /** Gibt Antworten so aus, wie die echten Befehle es täten; liefert die Zahl der Zeilen, -1 bei Fehler. */
    private static int print(java.util.List<String> answers, String id, String command, boolean quiet) {
        int rows = 0;
        for (String a : answers) {
            char kind = a.charAt(0);
            String text = a.substring(2);
            if (kind == 'E') {
                send("ERR", id, command + ": " + text);
                return -1;
            } else if (kind == 'I') {
                send("INFO", id, text);
            } else if (kind == 'W') {
                send("WARN", id, text);
            } else if (kind == 'C' && !quiet) {
                StringBuilder sb = new StringBuilder();
                for (String c : text.split("\n")) {
                    sb.append(sb.length() == 0 ? "" : " | ").append(c.replace('\t', ':'));
                }
                send("OUT", id, sb.toString());
            } else if (kind == 'R') {
                for (String row : text.split(String.valueOf((char) 30))) {
                    rows++;
                    if (!quiet) {
                        StringBuilder sb = new StringBuilder();
                        for (String cell : row.split(String.valueOf((char) 31), -1)) {
                            sb.append(sb.length() == 0 ? "" : " | ").append(cell.equals("N") ? "(null)" : cell.substring(1));
                        }
                        send("OUT", id, sb.toString());
                    }
                }
            }
        }
        return rows;
    }

    private static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2 && (t.startsWith("'") && t.endsWith("'") || t.startsWith("\"") && t.endsWith("\""))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    public static void main(String[] args) throws Exception {
        out = new PrintStream(System.out, true, "UTF-8");
        final BlockingQueue<String> lines = new LinkedBlockingQueue<String>();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII))) {
                String l;
                while ((l = r.readLine()) != null) {
                    lines.add(l);
                }
            } catch (Exception ex) {
                // Ende
            }
            lines.add(EOF);
        });
        reader.setDaemon(true);
        reader.start();
        if (args.length > 0 && args[0].equals("stumm")) {
            Thread.sleep(600000);
        }
        if (args.length > 0 && args[0].equals("kaputt")) {
            System.err.println("Startskript: Syntaxfehler in Zeile 1");
            System.exit(1);
        }
        Map<String, String> vars = new HashMap<String, String>();
        String cwd = "/home/fake";
        String version = "7.9.9";
        // Für Bildschirmfotos: Verzeichnis und Version wie auf einem Windows-Rechner
        for (String a : args) {
            if (a.startsWith("cwd=")) {
                cwd = a.substring(4);
            } else if (a.startsWith("version=")) {
                version = a.substring(8);
            }
        }
        send("READY", "0", version + "\n" + cwd);
        while (true) {
            String line = lines.take();
            if (line.equals(EOF) || line.equals("EXIT")) {
                return;
            }
            String[] f = line.split(" ");
            if (f[0].equals("DEF") && f.length > 1) {
                vars.put("oradevTools", new String(Base64.getDecoder().decode(f[1]), StandardCharsets.UTF_8));
                send("DEFD", "0", "");
                continue;
            }
            if (!f[0].equals("RUN") || f.length < 4) {
                continue;
            }
            stopSeen = false;
            String id = f[1];
            String code = new String(Base64.getDecoder().decode(f[3]), StandardCharsets.UTF_8);
            long t0 = System.currentTimeMillis();
            String state = "OK";
            // Wie in PowerShell: Eine Zeile, die mit dem Pipeline-Zeichen endet, geht in der nächsten weiter
            for (String raw : code.replaceAll("\\|[ \\t]*\n[ \\t]*", "| ").split("\n")) {
                String c = raw.trim();
                if (c.isEmpty() || c.startsWith("#")) {
                    continue;
                }
                if (c.startsWith("Start-Sleep")) {
                    long until = System.currentTimeMillis() + 1000L * Integer.parseInt(c.substring(11).trim());
                    boolean stopped = false;
                    while (System.currentTimeMillis() < until && !stopped) {
                        String ctl = lines.poll(25, TimeUnit.MILLISECONDS);
                        if (ctl != null && (ctl.equals("STOP") || ctl.equals("EXIT") || ctl.equals(EOF))) {
                            stopped = true;
                            if (!ctl.equals("STOP")) {
                                return;
                            }
                        }
                    }
                    if (stopped) {
                        state = "STOPPED";
                        break;
                    }
                } else if (c.equals("Get-Tools")) {
                    String tools = vars.containsKey("oradevTools") ? vars.get("oradevTools") : "";
                    send("OUT", id, "Befehle: " + (tools.contains("function global:Invoke-OraSql") ? "Invoke-OraSql " : "")
                            + (tools.contains("function global:Out-OraGrid") ? "Out-OraGrid " : "")
                            + (tools.contains("Set-Alias -Name sql") ? "sql" : ""));
                } else if (c.matches("(\\$\\w+\\s*=\\s*)?(sql|Invoke-OraSql) .*")) {
                    // sql '<Anweisung>' [-Bind @{ name = wert; … }] [-MaxRows n], wahlweise mit Zuweisung
                    String var = c.startsWith("$") ? c.substring(1, c.indexOf('=')).trim() : null;
                    String rest = c.substring(c.indexOf(c.contains("Invoke-OraSql") ? "Invoke-OraSql" : "sql")).replaceFirst("^\\S+\\s+", "");
                    char q = rest.charAt(0);
                    int close = rest.indexOf(q, 1);
                    String sql = rest.substring(1, close);
                    String opts = rest.substring(close + 1);
                    StringBuilder payload = new StringBuilder();
                    java.util.regex.Matcher mr = java.util.regex.Pattern.compile("-MaxRows\\s+(\\d+)").matcher(opts);
                    payload.append("M ").append(mr.find() ? mr.group(1) : "0");
                    java.util.regex.Matcher mb = java.util.regex.Pattern.compile("-Bind\\s+@\\{([^}]*)\\}").matcher(opts);
                    if (mb.find()) {
                        for (String pair : mb.group(1).split(";")) {
                            if (pair.trim().isEmpty()) {
                                continue;
                            }
                            String name = pair.substring(0, pair.indexOf('=')).trim();
                            String value = pair.substring(pair.indexOf('=') + 1).trim();
                            String type = value.equals("$null") ? "Z" : value.matches("-?[0-9.]+") ? "N" : "S";
                            payload.append("\nB ").append(b64(name)).append(' ').append(type).append(' ')
                                    .append(type.equals("Z") ? "-" : b64(unquote(value)));
                        }
                    }
                    payload.append("\nS ").append(b64(sql));
                    int rows = print(ask(lines, "SQL", payload.toString()), id, "Invoke-OraSql", var != null);
                    if (var != null && rows >= 0) {
                        vars.put(var, String.valueOf(rows));
                    }
                    if (rows < 0) {
                        state = "ERROR";
                    }
                } else if (c.contains("Get-OraGrid")) {
                    java.util.regex.Matcher mt = java.util.regex.Pattern.compile("-Token\\s+(\\d+)").matcher(c);
                    int rows = print(ask(lines, "GRID", mt.find() ? mt.group(1) : "0"), id, "Get-OraGrid", c.startsWith("$"));
                    if (c.startsWith("$") && rows >= 0) {
                        vars.put("ergebnis", String.valueOf(rows));
                    }
                    if (rows < 0) {
                        state = "ERROR";
                    }
                } else if (c.startsWith("'$ergebnis: '")) {
                    send("OUT", id, "$ergebnis: " + (vars.containsKey("ergebnis") ? vars.get("ergebnis") : "0") + " Zeilen");
                } else if (c.equals("Get-OraConnection")) {
                    if (print(ask(lines, "CONN", ""), id, "Get-OraConnection", false) < 0) {
                        state = "ERROR";
                    }
                } else if (c.matches("Get-Demo\\s*\\|\\s*Out-OraGrid.*")) {
                    // drei Objekte mit Text, Zahl und Zeitpunkt, wie Out-OraGrid sie schickt
                    String title = c.contains("'") ? c.substring(c.indexOf('\'') + 1, c.lastIndexOf('\'')) : "PowerShell";
                    char us = (char) 31;
                    char rs = (char) 30;
                    String rows = "VOracleServiceORCL" + us + "V4812" + us + "V2026-12-09 03:10:00.000" + rs
                            + "VOracleOraDB21Home1TNSListener" + us + "V2044" + us + "N" + rs
                            + "VOracleVssWriterORCL" + us + "N" + us + "V2026-12-08 22:00:05.250";
                    if (print(ask(lines, "SHOW", "R\n" + rows, "C\n" + title + "\nName\tS\nPID\tN\nGestartet\tD", "Z"),
                            id, "Out-OraGrid", false) < 0) {
                        state = "ERROR";
                    }
                } else if (c.matches("Get-Process.*\\|\\s*Out-OraGrid.*")) {
                    // Prozesse mit Name, Id und Startzeit, wie Select-Object Name, Id, StartTime sie liefert
                    String title = c.contains("Out-OraGrid '") ? c.substring(c.indexOf("Out-OraGrid '") + 13, c.lastIndexOf('\'')) : "PowerShell";
                    char us = (char) 31;
                    char rs = (char) 30;
                    String rows = "Voracle" + us + "V4812" + us + "V2026-12-09 03:10:00.000" + rs
                            + "VTNSLSNR" + us + "V2044" + us + "V2026-12-09 03:09:41.000" + rs
                            + "Vomtsreco" + us + "V5120" + us + "V2026-12-09 03:10:12.000";
                    if (print(ask(lines, "SHOW", "R\n" + rows, "C\n" + title + "\nName\tS\nId\tN\nStartTime\tD", "Z"),
                            id, "Out-OraGrid", false) < 0) {
                        state = "ERROR";
                    }
                } else if (c.equals("hang")) {
                    Thread.sleep(600000);
                } else if (c.equals("exit-host")) {
                    System.exit(3);
                } else if (c.matches("\\$\\w+\\s*=.*")) {
                    vars.put(c.substring(1, c.indexOf('=')).trim(), unquote(c.substring(c.indexOf('=') + 1)));
                } else if (c.matches("\\$\\w+")) {
                    send("OUT", id, vars.containsKey(c.substring(1)) ? vars.get(c.substring(1)) : "");
                } else if (c.startsWith("Write-Output ")) {
                    send("OUT", id, unquote(c.substring(13)));
                } else if (c.startsWith("Write-Error ")) {
                    send("ERR", id, unquote(c.substring(12)));
                    state = "ERROR";
                } else if (c.startsWith("Write-Warning ")) {
                    send("WARN", id, unquote(c.substring(14)));
                } else if (c.startsWith("Write-Verbose ")) {
                    send("VERB", id, unquote(c.substring(14)));
                } else if (c.startsWith("Write-Host ")) {
                    send("INFO", id, unquote(c.substring(11)));
                } else if (c.startsWith("Set-Location ")) {
                    cwd = unquote(c.substring(13));
                } else if (c.startsWith("throw ")) {
                    send("ERR", id, unquote(c.substring(6)));
                    state = "ERROR";
                    break;
                } else if (c.startsWith("raw ")) {
                    out.println(c.substring(4));
                } else if (c.equals("Get-Width")) {
                    send("OUT", id, f[2]);
                } else if (c.startsWith("Get-Rows ")) {
                    int n = Integer.parseInt(c.substring(9).trim());
                    for (int i = 1; i <= n; i++) {
                        send("OUT", id, "Zeile " + i);
                    }
                } else if (c.startsWith("'") || c.startsWith("\"")) {
                    send("OUT", id, unquote(c));
                } else {
                    send("ERR", id, "Die Benennung \"" + c + "\" wurde nicht erkannt.");
                    state = "ERROR";
                }
                if (quit) {
                    return;
                }
                if (stopSeen) {
                    state = "STOPPED";
                    break;
                }
            }
            send("DONE", id, state + "\n" + (System.currentTimeMillis() - t0) + "\n" + cwd);
        }
    }
}
