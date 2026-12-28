package com.dan.oradev.mcp;

import com.dan.oradev.app.AppIcon;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

/**
 * Die Erweiterung für Claude Desktop ({@code .mcpb}): ein kleines Archiv, das per Doppelklick installiert wird und den Server
 * einträgt. So muss niemand die Konfigurationsdatei suchen, die es unter Windows doppelt geben kann.
 *
 * <p>Das Programm steckt nicht darin, nur sein Pfad. Es bliebe sonst bei jeder Änderung eine alte Kopie von fast 200 MB liegen, und
 * die läge im Ordner von Claude, den Windows für andere Programme womöglich verbirgt.</p>
 */
public final class McpPackage {

    private static final String NOTE = "server/LIESMICH.txt";

    private McpPackage() { }

    /** Die Beschreibung der Erweiterung, wie Claude Desktop sie vor dem Installieren zeigt. */
    public static String manifest(String exe, List<McpTool> tools) {
        Map<String, Object> command = new LinkedHashMap<String, Object>();
        command.put("command", new File(exe).getPath());
        command.put("args", Collections.emptyList());
        Map<String, Object> server = new LinkedHashMap<String, Object>();
        server.put("type", "binary");
        server.put("entry_point", NOTE);
        server.put("mcp_config", command);
        List<Object> list = new ArrayList<Object>();
        for (McpTool t : tools) {
            Map<String, Object> one = new LinkedHashMap<String, Object>();
            one.put("name", t.getName());
            one.put("description", t.describe().get("title"));
            list.add(one);
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("manifest_version", "0.3");
        m.put("name", OracleDeveloperMcp.NAME);
        m.put("display_name", "Oracle_Developer");
        m.put("version", OracleDeveloperMcp.VERSION);
        m.put("description", "Verbindet Claude mit Oracle_Developer auf diesem Rechner.");
        m.put("author", Collections.singletonMap("name", "Dan"));
        m.put("icon", "icon.png");
        m.put("server", server);
        m.put("tools", list);
        m.put("compatibility", Collections.singletonMap("platforms", Collections.singletonList("win32")));
        return JsonWriter.write(m);
    }

    /** Schreibt das Archiv; ein vorhandenes ersetzt es. */
    public static void write(String exe, List<McpTool> tools, File target) throws IOException {
        ByteArrayOutputStream icon = new ByteArrayOutputStream();
        ImageIO.write(AppIcon.paint(512), "png", icon);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(target))) {
            add(zip, "manifest.json", manifest(exe, tools).getBytes(StandardCharsets.UTF_8));
            add(zip, "icon.png", icon.toByteArray());
            add(zip, NOTE, ("Diese Erweiterung enthält das Programm nicht. Claude Desktop startet es hier:\r\n" + new File(exe).getPath()
                    + "\r\nWird der Ordner verschoben, das Ant-Ziel „mcp“ neu laufen lassen und die Erweiterung neu installieren.\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void add(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }
}
