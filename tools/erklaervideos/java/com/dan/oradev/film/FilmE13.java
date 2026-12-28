package com.dan.oradev.film;

import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.text.JTextComponent;

import com.dan.fcheckbox.FCheckBox;
import com.dan.oradev.app.StatusBar;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.mcp.JsonWriter;
import com.dan.oradev.mcp.McpJournal;
import com.dan.oradev.mcp.McpServer;
import com.dan.oradev.mcp.McpSessions;
import com.dan.oradev.mcp.OracleDeveloperMcp;
import com.dan.oradev.mcp.ScriptInbox;
import com.dan.oradev.mcp.WorksheetTool;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

/**
 * E13 „Claude hilft mit“: die Verbindung freigeben, das Skript von Claude in der Statuszeile, im Worksheet, geändert und ausgeführt, zum
 * Schluss die Liste der Aufrufe. Das Gespräch dazwischen malt der Schnitt; das Skript legt hier das echte Werkzeug des MCP-Servers ab.
 */
final class FilmE13 extends Regie {

    private static final String TITEL = "Kommentare für LEUCHTTURM";
    private static final String SKRIPT = """
            -- Beschreibt die Spalten der Tabelle LEUCHTTURM
            COMMENT ON COLUMN leuchtturm.id      IS 'Nummer des Leuchtturms';
            COMMENT ON COLUMN leuchtturm.ort_id  IS 'Ort, an dem er steht';
            COMMENT ON COLUMN leuchtturm.name    IS 'Name des Leuchtturms';
            COMMENT ON COLUMN leuchtturm.kennung IS 'Takt und Farbe des Feuers';
            COMMENT ON COLUMN leuchtturm.baujahr IS 'Jahr der Fertigstellung';
            COMMENT ON COLUMN leuchtturm.hoehe   IS 'Höhe in Metern';
            COMMENT ON COLUMN leuchtturm.meer    IS 'Nordsee oder Ostsee';
            COMMENT ON COLUMN leuchtturm.text    IS 'Kurze Beschreibung';

            SELECT column_name, comments FROM user_col_comments WHERE table_name = 'LEUCHTTURM';
            """;
    private static final Pattern KOMMENTAR = Pattern.compile("COMMENT ON COLUMN leuchtturm\\.(\\w+)\\s+IS '([^']*)'");
    /** Uhrzeiten und Größen der Aufrufe sind gestellt, Werkzeuge und Reihenfolge die eines solchen Gesprächs. */
    private static final String AUFRUFE = "2026-12-28 09:14:02\tverbindungen\t–\tok\t3 ms\t118 Zeichen\n"
            + "2026-12-28 09:14:04\tobjekt\tCTX_DEMO\tok\t187 ms\t1362 Zeichen\n"
            + "2026-12-28 09:15:21\tworksheet\tCTX_DEMO\tok\t6 ms\t223 Zeichen\n";

    /** Was die Kommentare in der Datenbank jetzt sagen. */
    private final Map<String, String> kommentare = new LinkedHashMap<>();
    private final File eigenes;

    private FilmE13(File ziel, File heim) {
        super(ziel, heim);
        eigenes = McpJournal.serverDir(heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE13(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.left", 0.27);
        s.putDouble("dock.bottom", 0.60);
        try {
            leeren(eigenes.toPath());
            // Claude-Anbindung sucht den gebauten Server neben dem laufenden Programm
            Path server = heim.toPath().resolve("exe/OracleDeveloperMCP/OracleDeveloperMCP.exe");
            Files.createDirectories(server.getParent());
            Files.write(server, new byte[0]);
            System.setProperty("jpackage.app-path", new File(heim, "exe/OracleDeveloper/OracleDeveloper.exe").getPath());
        } catch (IOException x) {
            throw new UncheckedIOException(x);
        }
        datenbank.ergaenze(this::antwort);
    }

    private static void leeren(Path p) throws IOException {
        if (Files.exists(p)) {
            try (Stream<Path> alle = Files.walk(p)) {
                for (Path x : (Iterable<Path>) alle.sorted(Comparator.reverseOrder())::iterator) {
                    Files.delete(x);
                }
            }
        }
    }

    /** COMMENT merkt sich den Text, die Kontrollabfrage liest ihn wieder. */
    private Map<String, Object> antwort(String sql) {
        Matcher m = KOMMENTAR.matcher(sql);
        if (m.matches()) {
            kommentare.put(m.group(1).toUpperCase(), m.group(2));
            return Map.of("anzahl", 0);
        }
        if (!sql.startsWith("SELECT column_name, comments FROM user_col_comments")) {
            return null;
        }
        List<Object> zeilen = new ArrayList<>();
        kommentare.forEach((s, k) -> zeilen.add(List.of(s, k)));
        return Map.of("spalten", List.of(List.of("COLUMN_NAME", Types.VARCHAR, "VARCHAR2"), List.of("COMMENTS", Types.VARCHAR, "VARCHAR2")), "zeilen", zeilen);
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        parken();
        bild("start");

        // ---- Freigeben
        JTree baum = holen(() -> alle(programm.getConnectionsView(), JTree.class).get(0));
        Rectangle zeile = holen(() -> flaeche(baum, baum.getRowBounds(0)));
        menue("verbindung", zeile, "freigeben", ConnectionsView.SHARE_WITH_CLAUDE);
        ruhe(600);
        parken();
        bild("freigabe");
        ort("freigabe_fenster", dialog());
        anklicken("struktur", haken("Struktur und Quelltext"));
        anklicken("skripte", haken("Skripte ins Worksheet"));
        ort("beispiele", haken("Beispielzeilen"));
        anklicken("speichern", knopf("Speichern"));
        parken();
        bild("freigegeben");
        ort("baumzeile", holen(() -> flaeche(baum, baum.getRowBounds(0).intersection(baum.getVisibleRect()))));

        // ---- Das Skript von Claude
        StatusBar leiste = programm.getStatusBar();
        edt(() -> leiste.setMessage("Bereit"));
        ruhe(200);
        bild("wartet");
        ablegen();
        bis(() -> !leiste.getNotice().isEmpty());
        parken();
        bild("gemeldet");
        Method breite = StatusBar.class.getDeclaredMethod("noticeWidth");
        breite.setAccessible(true);
        int b = holen(() -> (Integer) breite.invoke(leiste));
        ort("leiste", leiste);
        anklicken("hinweis", flaeche(leiste, new Rectangle(8, 4, b, 20)));
        Worksheet blatt = holen(() -> programm.getSheets().getActive());
        parken();
        bild("geoeffnet");
        JComponent kopf = holen(() -> (JComponent) blatt.getComponent().getComponent(0));
        int marke = teil(kopf, "chipWidth");
        ort("herkunft", flaeche(kopf, new Rectangle(8 + marke + 8, 3, 200, 22)));
        JTextComponent editor = holen(() -> blatt.getEditor().getTextComponent());
        ort("blatt", blatt.getEditor());
        ort("zeilen", holen(() -> flaeche(editor, new Rectangle(0, 0, 640, editor.modelToView2D(editor.getDocument().getLength()).getBounds().y))));

        // ---- Ändern und ausführen
        int stelle = editor.getText().replace("\r", "").indexOf("Höhe") + 4;
        ort("stelle", holen(() -> {
            Rectangle r = editor.modelToView2D(stelle).getBounds();
            return flaeche(editor, new Rectangle(r.x, r.y, 0, r.height));
        }));
        edt(() -> {
            editor.requestFocusInWindow();
            editor.setCaretPosition(stelle);
        });
        ruhe(200);
        bild("davor");
        tippe("aendern", editor, " des Turms");
        ort("geaendert", holen(() -> {
            Rectangle r = editor.modelToView2D(stelle).getBounds();
            return flaeche(editor, new Rectangle(r.x - 330, r.y, 560, r.height));
        }));
        taste(KeyEvent.VK_F5);
        ruhe(900);
        parken();
        bild("gelaufen");
        ort("ausgabe_feld", programm.getSheets().getOutputView());

        // ---- Die Liste der Aufrufe
        Files.createDirectories(McpJournal.journalDir(heim).toPath());
        Files.write(new File(McpJournal.journalDir(heim), "mcp-2026-12.log").toPath(), AUFRUFE.getBytes(StandardCharsets.UTF_8));
        menuezeile("menue", "Verbindung", "anbindung_auf", "Claude-Anbindung …");
        gezeigtePfade((Container) dialog());
        parken();
        bild("anbindung");
        ort("anbindung_fenster", dialog());
        ort("aufrufe", holen(() -> alle((Container) dialog(), com.dan.ftable.FTable.class).stream().filter(t -> t.getColumnCount() == McpJournal.COLUMNS.length).findFirst().orElseThrow()));
    }

    private FCheckBox haken(String text) throws Exception {
        return holen(() -> alle((Container) dialog(), FCheckBox.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow());
    }

    /** Ruft „worksheet“ so auf, wie Claude es über den Server tut: Freigabe, Prüfung und Eingang sind die echten. */
    private void ablegen() throws Exception {
        ByteArrayOutputStream aus = new ByteArrayOutputStream();
        McpServer server = new McpServer(OracleDeveloperMcp.NAME, "Oracle_Developer", OracleDeveloperMcp.VERSION, "", List.of(new WorksheetTool(
                new McpSessions(AppPaths.dataDir(), new MemoryPasswordVault(), (url, p) -> datenbank.verbindung()), new ScriptInbox(ScriptInbox.dirIn(heim)))), new PrintStream(new ByteArrayOutputStream()));
        Map<String, Object> angaben = new LinkedHashMap<>();
        angaben.put("titel", TITEL);
        angaben.put("sql", SKRIPT);
        String frage = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"worksheet\",\"arguments\":" + JsonWriter.write(angaben)
                + ",\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + McpServer.MODERN + "\",\"io.modelcontextprotocol/clientCapabilities\":{}}}}\n";
        server.serve(new ByteArrayInputStream(frage.getBytes(StandardCharsets.UTF_8)), aus);
        System.out.println("Antwort an Claude: " + aus.toString(StandardCharsets.UTF_8).trim());
    }

    /** Im Bild stehen Pfade eines Windows-Rechners, nicht die der Aufnahme. */
    private void gezeigtePfade(Container dialog) throws Exception {
        edt(() -> {
            for (JTextArea a : alle(dialog, JTextArea.class)) {
                if (a.getText().contains("mcpServers") || a.getText().contains("command")) {
                    a.setText(OracleDeveloperMcp.entry("C:\\Projekte\\Oracle_Developer\\exe\\OracleDeveloperMCP\\OracleDeveloperMCP.exe"));
                }
            }
            for (JLabel l : alle(dialog, JLabel.class)) {
                if (l.getText() != null && l.getText().contains(heim.getPath())) {
                    l.setText(l.getText().replace(McpJournal.journalDir(heim).getPath(), "C:\\Users\\Daniel\\.oracledeveloper\\protokoll"));
                }
            }
        });
        ruhe(200);
    }
}
