package com.dan.oradev;

import com.dan.oradev.mcp.ProbeTool;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vorversuch zu Phase 39, von außen: Sieht ein Programm, das nicht Claude Desktop gestartet hat, die Dateien des Servers?
 *
 * <p>Vorher in Claude Desktop nach dem Vorversuch fragen. Dann hier „Run File“. Zeigt den Bericht des Servers, prüft seine beiden
 * Testdateien und räumt sie weg. Das Ergebnis steht auch in {@code exe/OracleDeveloperMCP/vorversuch_aussen.txt}.</p>
 */
public final class Phase39Vorversuch {

    private Phase39Vorversuch() { }

    public static void main(String[] args) throws IOException {
        File dir = new File(args.length > 0 ? args[0] : "exe/OracleDeveloperMCP");
        String appData = System.getenv("APPDATA");
        String local = System.getenv("LOCALAPPDATA");
        String text = look(dir, appData == null ? null : new File(appData), local == null ? null : new File(local),
                new File(System.getProperty("user.home")));
        System.out.println(text);
    }

    /** Der ganze Lauf mit vorgegebenen Orten; so prüft ihn auch der Smoke-Test. */
    static String look(File dir, File appData, File localAppData, File home) throws IOException {
        File report = new File(dir, ProbeTool.FILE);
        if (!report.isFile()) {
            return "Noch kein Bericht in " + dir.getPath() + ".\nErst den Server in Claude Desktop eintragen, dort fragen:"
                    + " „Mach den Vorversuch von Oracle_Developer“, dann diesen Lauf wiederholen.";
        }
        String inside = read(report);
        Matcher m = Pattern.compile("Kennung [0-9A-Z]+").matcher(inside);
        if (!m.find()) {
            return "Der Bericht in " + report.getPath() + " ist unvollständig. Den Vorversuch in Claude Desktop wiederholen.";
        }
        String mark = m.group();
        StringBuilder sb = new StringBuilder();
        sb.append("Vorversuch von außen, ").append(mark).append("\n\n");
        File roaming = appData == null ? null : new File(new File(appData, ProbeTool.ROAMING_DIR), ProbeTool.FILE);
        File own = new File(ProbeTool.serverDir(home), ProbeTool.FILE);
        boolean roamingSeen = roaming != null && holds(roaming, mark);
        boolean ownSeen = holds(own, mark);
        File moved = ProbeTool.findRedirected(localAppData, mark);
        sb.append("  In AppData:          ").append(roaming == null ? "übersprungen, APPDATA ist nicht gesetzt" : roamingSeen
                ? "sichtbar" : moved != null ? "nicht sichtbar, umgeleitet in einen Paketordner" : "nicht sichtbar").append('\n');
        sb.append("  Im Benutzerordner:   ").append(ownSeen ? "sichtbar" : "nicht sichtbar").append("\n\n");
        sb.append("  Ergebnis: ").append(ownSeen
                ? "Der Server kann im Benutzerordner schreiben, was Oracle_Developer lesen soll."
                : "Der Benutzerordner taugt nicht als Eingang. Vor Phase 40 einen anderen Ort suchen.");
        if (roaming != null && !roamingSeen) {
            sb.append("\n  AppData bleibt für den Server nur zum Lesen.");
        }
        sb.append('\n');
        remove(roaming, mark);
        remove(moved, mark);
        remove(own, mark);
        try {
            Files.write(new File(dir, "vorversuch_aussen.txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            sb.append("  Dieses Ergebnis ließ sich nicht neben dem Programm ablegen: ").append(ex.getMessage()).append('\n');
        }
        return sb.append("\nBericht des Servers:\n\n").append(inside).toString();
    }

    private static boolean holds(File f, String mark) {
        try {
            return f.isFile() && read(f).contains(mark);
        } catch (IOException ex) {
            return false;
        }
    }

    /** Löscht nur die Testdatei dieses Laufs und ihren Ordner, wenn er danach leer ist. */
    private static void remove(File f, String mark) {
        if (f != null && holds(f, mark) && f.delete()) {
            f.getParentFile().delete();
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
