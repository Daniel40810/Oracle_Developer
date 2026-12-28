package com.dan.oradev.mcp;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Start des MCP-Servers: ein Programm ohne Fenster, das Claude Desktop startet und über Standardeingabe und -ausgabe bedient.
 * Es öffnet keinen Netzwerk-Port. Gebaut wird es mit dem Ant-Ziel {@code mcp} nach {@code exe/OracleDeveloperMCP}.
 *
 * <p>{@code --eintrag PFAD} schreibt stattdessen den Eintrag für die Konfiguration von Claude Desktop, {@code --paket PFAD ZIEL}
 * die Erweiterung zum Installieren per Doppelklick ({@link McpPackage}).</p>
 */
public final class OracleDeveloperMcp {

    /** Name des Servers in Claude Desktop. */
    public static final String NAME = "oracle-developer";
    public static final String VERSION = "1.0.0";

    private OracleDeveloperMcp() { }

    public static void main(String[] args) throws Exception {
        PrintStream log = new PrintStream(new FileOutputStream(FileDescriptor.err), true, "UTF-8");
        if (args.length == 2 && args[0].equals("--eintrag")) {
            new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8").println(entry(args[1]));
            return;
        }
        System.setProperty("java.awt.headless", "true");
        if (args.length == 3 && args[0].equals("--paket")) {
            McpPackage.write(args[1], tools(), new File(args[2]));
            return;
        }
        // Auf die Standardausgabe gehört nur das Protokoll. Schreibt irgendeine Bibliothek dorthin, landet es im Fehlerkanal.
        OutputStream protocol = new FileOutputStream(FileDescriptor.out);
        System.setOut(log);
        System.setErr(log);
        new McpServer(NAME, "Oracle_Developer", VERSION, instructions(), tools(), log).serve(System.in, protocol);
        // Hängt noch eine Abfrage, soll das den Prozess nicht festhalten
        System.exit(0);
    }

    static List<McpTool> tools() {
        return Collections.<McpTool>singletonList(new ProbeTool());
    }

    static String instructions() {
        return "Oracle_Developer ist ein SQL-Developer für Oracle 21c. Dieser Server ist noch ein Vorversuch mit einem einzigen "
                + "Werkzeug; die Datenbank erreicht er noch nicht. Antworten sind deutsch.";
    }

    /** Der Eintrag unter {@code mcpServers}, eingerückt zum Einfügen. */
    public static String entry(String exe) {
        Map<String, Object> command = new LinkedHashMap<String, Object>();
        command.put("command", new File(exe).getPath());
        String c = JsonWriter.write(command);
        return "    " + JsonWriter.write(NAME) + ": {\n      " + c.substring(1, c.length() - 1).replace("\":", "\": ") + "\n    }";
    }
}
