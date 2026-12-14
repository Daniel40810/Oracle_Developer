package com.dan.oradev.ps;

import com.dan.ficons.custom.FIconCustomPrompt;
import com.dan.foptionpane.FOptionPane;
import com.dan.oradev.app.AppLog;
import com.dan.oradev.app.FileChoice;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

import java.awt.Window;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verwaltet die PowerShell-Skripte der mittleren Zone: anlegen, öffnen,
 * speichern, ausführen. Ausgeführt wird immer der Text aus dem Editor in der
 * gemeinsamen Sitzung, nicht die Datei; die Ausführungsrichtlinie von
 * PowerShell bleibt dabei unberührt.
 */
public final class PsManager {

    /** Was die Verwaltung vom Hauptfenster braucht. */
    public interface Host {
        Window window();

        void status(String text);

        void hint(String text);

        /** Konsole öffnen oder nach vorn holen. */
        void showConsole();
    }

    public static final String PREFIX = "ps-";

    private final DockPane dock;
    private final PsSession session;
    private final Host host;
    private final Map<String, PsScript> scripts = new LinkedHashMap<String, PsScript>();
    private int counter;

    public PsManager(DockPane dock, PsSession session, Host host) {
        this.dock = dock;
        this.session = session;
        this.host = host;
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                scripts.remove(view.getId());
            }

            @Override
            public void viewMoved(DockView view, DockZone from, DockZone to) { }

            @Override
            public void viewSelected(DockView view, DockZone zone) { }
        });
        final DockPane.CloseGuard before = dock.getCloseGuard();
        dock.setCloseGuard(view -> {
            PsScript s = scripts.get(view.getId());
            if (s == null) {
                return before == null || before.mayClose(view);
            }
            if (!s.isDirty() || s.getEditor().getText().trim().isEmpty()) {
                return true;
            }
            return FOptionPane.showConfirmDialog(PsManager.this.host.window(), "Änderungen in „" + s.getName() + "“ verwerfen?",
                    "Skript schließen", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
        });
    }

    public List<PsScript> getScripts() {
        return new ArrayList<PsScript>(scripts.values());
    }

    /** {@code true}, wenn die Ansicht ein PowerShell-Skript ist. */
    public boolean isScript(String viewId) {
        return scripts.containsKey(viewId);
    }

    /** Text und Angaben eines Skripts für den Export als Bericht (Text so, wie er im Editor steht). */
    public static com.dan.oradev.report.ListingBuilder.Source listingSource(PsScript s) {
        String cs = s.getCharset().displayName() + (s.hasBom() ? " mit BOM" : "");
        return new com.dan.oradev.report.ListingBuilder.Source(com.dan.oradev.report.ListingBuilder.Language.POWERSHELL,
                s.getName(), s.getEditor().getText()).file(s.getFile()).dirty(s.isDirty()).charset(cs)
                .selection(s.getEditor().getSelectionStart(), s.getEditor().getSelectionEnd());
    }

    /** Das Skript, das in der Mitte vorn liegt, oder {@code null}. */
    public PsScript getActive() {
        DockView v = dock.getSelectedView(DockZone.CENTER);
        return v == null ? null : scripts.get(v.getId());
    }

    public PsScript newScript() {
        counter++;
        final PsScript s = new PsScript(PREFIX + counter, counter);
        scripts.put(s.getId(), s);
        s.getEditor().addTextListener(e -> dock.setViewTitle(s.getId(), s.getTitle()));
        dock.addView(new DockView(s.getId(), s.getTitle(), s.getEditor(), new FIconCustomPrompt(), true), DockZone.CENTER);
        s.getEditor().requestFocusInWindow();
        return s;
    }

    // ------------------------------------------------------------------ Dateien

    /** Liest eine Skriptdatei: UTF-8 und UTF-16 an der Marke, sonst UTF-8, ersatzweise Windows-1252. */
    static String read(File file, PsScript into) throws IOException {
        byte[] b = Files.readAllBytes(file.toPath());
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            into.setEncoding(StandardCharsets.UTF_8, true);
            return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            into.setEncoding(StandardCharsets.UTF_16LE, true);
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
            into.setEncoding(StandardCharsets.UTF_8, false);
            return text;
        } catch (CharacterCodingException ex) {
            Charset ansi = Charset.forName("windows-1252");
            into.setEncoding(ansi, false);
            return new String(b, ansi);
        }
    }

    static void write(File file, PsScript s) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (s.hasBom() && s.getCharset().equals(StandardCharsets.UTF_8)) {
            out.write(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        } else if (s.hasBom() && s.getCharset().equals(StandardCharsets.UTF_16LE)) {
            out.write(new byte[] {(byte) 0xFF, (byte) 0xFE});
        }
        // Windows-Zeilenenden, wie PowerShell-Werkzeuge sie schreiben
        out.write(s.getEditor().getText().replace("\r\n", "\n").replace("\n", "\r\n").getBytes(s.getCharset()));
        Files.write(file.toPath(), out.toByteArray());
    }

    /** {@code true} bei den Endungen, die als PowerShell gelten. */
    public static boolean isPowerShellFile(File f) {
        String n = f.getName().toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".ps1") || n.endsWith(".psm1") || n.endsWith(".psd1");
    }

    /** Öffnet eine Datei oder holt ihr schon offenes Skript nach vorn. */
    public PsScript open(File file) throws IOException {
        for (PsScript s : scripts.values()) {
            if (file.equals(s.getFile())) {
                dock.showView(s.getId());
                return s;
            }
        }
        PsScript s = newScript();
        String text = read(file, s).replace("\r\n", "\n").replace('\r', '\n');
        s.setFile(file);
        s.load(text);
        dock.setViewTitle(s.getId(), s.getTitle());
        host.status(file.getName() + " geöffnet");
        return s;
    }

    /** Speichert das aktive Skript; ohne Datei fragt es nach einem Namen. */
    public boolean save() {
        PsScript s = getActive();
        if (s == null) {
            host.hint("Kein PowerShell-Skript vorn");
            return false;
        }
        return s.getFile() == null ? saveAs() : saveTo(s, s.getFile());
    }

    public boolean saveAs() {
        PsScript s = getActive();
        if (s == null) {
            host.hint("Kein PowerShell-Skript vorn");
            return false;
        }
        File f = FileChoice.save(host.window(), FileChoice.PS, "Skript speichern",
                s.getFile() != null ? s.getFile().getName() : "skript" + s.getNumber() + ".ps1", s.getFile());
        if (f == null) {
            return false;
        }
        if (f.getName().indexOf('.') < 0) {
            f = new File(f.getParentFile(), f.getName() + ".ps1");
        }
        return saveTo(s, f);
    }

    public boolean saveTo(PsScript s, File f) {
        try {
            write(f, s);
            s.setFile(f);
            s.markSaved();
            dock.setViewTitle(s.getId(), s.getTitle());
            host.status(f.getName() + " gespeichert");
            return true;
        } catch (IOException | java.nio.file.InvalidPathException ex) {
            host.hint("Speichern fehlgeschlagen: " + ex.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ Ausführen

    private static int lines(String text) {
        return text.isEmpty() ? 0 : text.split("\n", -1).length - (text.endsWith("\n") ? 1 : 0);
    }

    /** F5: die Auswahl, sonst das ganze Skript. */
    public boolean runScript() {
        PsScript s = getActive();
        if (s == null) {
            return false;
        }
        String selection = s.getEditor().getSelectedText();
        if (selection != null && !selection.trim().isEmpty()) {
            return start(s, selection, true);
        }
        return start(s, s.getEditor().getText(), false);
    }

    /** Strg+Enter: die Auswahl, sonst die Zeile an der Schreibmarke (wie F8 in der ISE). */
    public boolean runSelection() {
        PsScript s = getActive();
        if (s == null) {
            return false;
        }
        String selection = s.getEditor().getSelectedText();
        if (selection != null && !selection.trim().isEmpty()) {
            return start(s, selection, true);
        }
        String text = s.getEditor().getText();
        int caret = Math.max(0, Math.min(text.length(), s.getEditor().getCaretPosition()));
        int from = text.lastIndexOf('\n', caret - 1) + 1;
        int to = text.indexOf('\n', caret);
        String line = text.substring(from, to < 0 ? text.length() : to);
        if (line.trim().isEmpty()) {
            host.hint("Die Zeile an der Schreibmarke ist leer");
            return false;
        }
        return start(s, line, true);
    }

    private boolean start(PsScript s, String code, boolean part) {
        if (code.trim().isEmpty()) {
            host.hint("Das Skript ist leer");
            return false;
        }
        String oneLine = code.trim();
        String echo = oneLine.indexOf('\n') < 0 && oneLine.length() <= 120 ? oneLine
                : "# " + (part ? "Auswahl aus " : "") + s.getName() + " (" + lines(code) + " Zeilen)";
        host.showConsole();
        return session.run(code, echo, s.getName());
    }

    // ------------------------------------------------------------------ Sitzung merken

    /** Merkt die offenen Skripte; ungespeicherte Texte landen im Datenordner. */
    public void saveSession(Settings settings) throws IOException {
        File dir = AppPaths.file("scripts");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Ordner nicht anlegbar: " + dir);
        }
        int old = settings.getInt("scripts.count", 0);
        for (int i = 0; i < old; i++) {
            settings.put("scripts." + i + ".file", null);
            settings.put("scripts." + i + ".text", null);
        }
        int i = 0;
        for (PsScript s : scripts.values()) {
            String text = s.getEditor().getText();
            if (s.getFile() == null && text.trim().isEmpty()) {
                continue;
            }
            settings.put("scripts." + i + ".file", s.getFile() == null ? null : s.getFile().getPath());
            if (s.getFile() == null || s.isDirty()) {
                File store = new File(dir, "script-" + i + ".ps1");
                Files.write(store.toPath(), text.getBytes(StandardCharsets.UTF_8));
                settings.put("scripts." + i + ".text", store.getName());
            }
            i++;
        }
        settings.putInt("scripts.count", i);
    }

    /** Stellt die gemerkten Skripte wieder her. */
    public int restoreSession(Settings settings) {
        File dir = AppPaths.file("scripts");
        int n = settings.getInt("scripts.count", 0);
        int restored = 0;
        for (int i = 0; i < n; i++) {
            String path = settings.get("scripts." + i + ".file", null);
            String textFile = settings.get("scripts." + i + ".text", null);
            try {
                PsScript s = null;
                if (path != null && new File(path).isFile()) {
                    s = open(new File(path));
                }
                if (textFile != null && new File(dir, textFile).isFile()) {
                    String text = new String(Files.readAllBytes(new File(dir, textFile).toPath()), StandardCharsets.UTF_8);
                    if (s == null) {
                        s = newScript();
                    }
                    s.getEditor().setText(text);
                    dock.setViewTitle(s.getId(), s.getTitle());
                }
                if (s != null) {
                    restored++;
                }
            } catch (IOException ex) {
                AppLog.warn("Skript nicht wiederhergestellt: " + ex.getMessage());
            }
        }
        return restored;
    }
}
