package com.dan.oradev.mcp;

import com.dan.oradev.sql.SecretMask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;

/**
 * Das Protokoll des MCP-Servers: jeder Aufruf mit Zeit, Werkzeug, Ausgang, Dauer, Größe der Antwort und den Angaben, je Monat eine
 * Textdatei in {@code ~/.oracledeveloper/protokoll}, Tabulator-getrennt. Passwörter stehen maskiert darin, Antworten gar nicht.
 *
 * <p>Der Ordner liegt mit Absicht außerhalb von {@code %APPDATA%}: Was ein Programm dort schreibt, das Claude Desktop gestartet hat,
 * leitet Windows in einen Paketordner um.</p>
 */
public final class McpJournal {

    private final File dir;

    public McpJournal(File dir) {
        this.dir = dir;
    }

    /** Ordner für alles, was der Server schreibt. */
    public static File serverDir(File home) {
        return new File(home, ".oracledeveloper");
    }

    public static File journalDir(File home) {
        return new File(serverDir(home), "protokoll");
    }

    synchronized void add(String tool, Map<String, Object> args, String outcome, long ms, int chars) throws IOException {
        Date now = new Date();
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(now) + '\t' + tool + '\t' + outcome + '\t' + ms + " ms\t"
                + chars + " Zeichen\t" + SecretMask.mask(JsonWriter.write(args)) + '\n';
        Files.createDirectories(dir.toPath());
        Files.write(new File(dir, "mcp-" + new SimpleDateFormat("yyyy-MM").format(now) + ".log").toPath(),
                line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
