package com.dan.oradev.mcp;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Das Protokoll des MCP-Servers: je Aufruf Zeit, Werkzeug, Verbindung, Ausgang, Dauer und Größe der Antwort, je Monat eine Textdatei in
 * {@code ~/.oracledeveloper/protokoll}, Tabulator-getrennt. Weder Angaben noch Antworten stehen darin.
 *
 * <p>Der Ordner liegt mit Absicht außerhalb von {@code %APPDATA%}: Was ein Programm dort schreibt, das Claude Desktop gestartet hat,
 * leitet Windows in einen Paketordner um.</p>
 */
public final class McpJournal {

    /** Die Spalten einer Zeile. */
    public static final String[] COLUMNS = {"Zeit", "Werkzeug", "Verbindung", "Ausgang", "Dauer", "Antwort"};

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

    synchronized void add(String tool, String connection, String outcome, long ms, int chars) throws IOException {
        Date now = new Date();
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(now) + '\t' + tool + '\t'
                + (connection == null ? "–" : connection.replaceAll("\\s", " ")) + '\t' + outcome + '\t' + ms + " ms\t" + chars + " Zeichen\n";
        Files.createDirectories(dir.toPath());
        Files.write(new File(dir, "mcp-" + new SimpleDateFormat("yyyy-MM").format(now) + ".log").toPath(),
                line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /** Die letzten Aufrufe, neueste zuerst; leer, wenn es noch keine gibt. */
    public static List<String[]> last(File dir, int max) {
        List<String[]> out = new ArrayList<String[]>();
        File[] files = dir.listFiles((d, n) -> n.matches("mcp-\\d{4}-\\d{2}\\.log"));
        if (files == null) {
            return out;
        }
        Arrays.sort(files, Collections.reverseOrder());
        for (File f : files) {
            List<String> lines;
            try {
                lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                continue;
            }
            for (int i = lines.size() - 1; i >= 0; i--) {
                String[] r = lines.get(i).split("\t", -1);
                if (r.length == COLUMNS.length) {
                    out.add(r);
                    if (out.size() == max) {
                        return out;
                    }
                }
            }
        }
        return out;
    }
}
