package com.dan.oradev.app;

import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ffilechooser.FFileFilter;
import com.dan.oradev.store.Settings;

import java.awt.Component;
import java.awt.Window;
import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.swing.SwingUtilities;

/**
 * Dateiauswahl mit Gedächtnis: Je Zweck (SQL-Dateien, CSV, Raster …) merkt sie sich den Ordner der
 * letzten Wahl und öffnet beim nächsten Mal dort. Gibt es für einen Zweck noch keinen Ordner, nimmt
 * sie den Ordner der letzten Wahl überhaupt; ohne beides den Startordner des {@link FFileChooser}.
 *
 * <p>Die Ordner stehen in den Einstellungen ({@code dateiwahl.<zweck>}, {@code dateiwahl.letzte}) und
 * werden mit ihnen beim Programmende geschrieben. Ein Ordner, den es nicht mehr gibt, wird übergangen.</p>
 *
 * <p>Der Export-Dialog für Berichte merkt sich seinen Ordner schon selbst ({@code export.ordner}).</p>
 */
public final class FileChoice {

    /** SQL-Dateien und Worksheets (Öffnen, Speichern unter). */
    public static final String SQL = "sql";
    /** PowerShell-Skripte. */
    public static final String PS = "ps";
    /** Ergebnis als CSV. */
    public static final String CSV = "csv";
    /** tnsnames.ora. */
    public static final String TNS = "tns";
    /** Rasterdateien. */
    public static final String RASTER = "raster";
    /** Ordner mit GDAL. */
    public static final String GDAL = "gdal";
    /** Vektordateien zum Lesen. */
    public static final String VECTOR = "vektor";
    /** Ziel des Vektor-Exports. */
    public static final String VECTOR_EXPORT = "vektor.export";
    /** Diagramm als Bild. */
    public static final String CHART = "diagramm";

    static final String PREFIX = "dateiwahl.";
    static final String LAST = "letzte";

    private static volatile Settings settings;
    /** Ordner ohne Einstellungen (Tests, Start vor dem Hauptfenster). */
    private static final Map<String, String> MEMORY = new ConcurrentHashMap<>();
    /** Zeigt den Dialog; Tests ersetzen das, um ohne Klicks zu wählen. */
    private static volatile Function<FFileChooser, File> shower = FFileChooser::showDialog;

    private FileChoice() { }

    /** Die Einstellungen, in denen die Ordner stehen (das Hauptfenster setzt sie beim Start). */
    public static void setSettings(Settings s) {
        settings = s;
    }

    /** Ersetzt das Zeigen des Dialogs; {@code null} stellt den echten Dialog wieder her. */
    public static void setShower(Function<FFileChooser, File> s) {
        shower = s == null ? FFileChooser::showDialog : s;
    }

    /** Datei zum Öffnen wählen. */
    public static File open(Component parent, String purpose, String title) {
        return open(parent, purpose, title, null);
    }

    /** Datei zum Öffnen wählen, mit Filter. */
    public static File open(Component parent, String purpose, String title, FFileFilter filter) {
        FFileChooser fc = chooser(parent, FFileChooserMode.OPEN_FILE, title, startDir(purpose, null));
        if (filter != null) {
            fc.addFilter(filter);
        }
        return remember(purpose, shower.apply(fc));
    }

    /** Datei zum Speichern wählen; {@code fileName} ist der vorgeschlagene Name. */
    public static File save(Component parent, String purpose, String title, String fileName) {
        return save(parent, purpose, title, fileName, null);
    }

    /**
     * Datei zum Speichern wählen. Hat {@code current} einen vorhandenen Ordner (die Datei, die schon zum
     * Worksheet gehört), beginnt die Auswahl dort, sonst im gemerkten Ordner.
     */
    public static File save(Component parent, String purpose, String title, String fileName, File current) {
        FFileChooser fc = chooser(parent, FFileChooserMode.SAVE_FILE, title, startDir(purpose, current));
        if (fileName != null) {
            fc.setFileName(fileName);
        }
        return remember(purpose, shower.apply(fc));
    }

    /** Ordner wählen. */
    public static File directory(Component parent, String purpose, String title) {
        FFileChooser fc = chooser(parent, FFileChooserMode.SELECT_DIRECTORY, title, startDir(purpose, null));
        File dir = shower.apply(fc);
        if (dir != null) {
            // gemerkt wird der gewählte Ordner selbst, nicht sein Elternordner
            put(purpose, dir.getAbsoluteFile());
        }
        return dir;
    }

    /**
     * Ordner, in dem die Auswahl beginnt: der von {@code current}, wenn es ihn gibt; sonst der gemerkte
     * des Zwecks; sonst der der letzten Wahl überhaupt; sonst {@code null} (Startordner des Dialogs).
     */
    public static File startDir(String purpose, File current) {
        if (current != null) {
            File dir = current.isDirectory() ? current : current.getParentFile();
            if (dir != null && dir.isDirectory()) {
                return dir;
            }
        }
        File dir = stored(purpose);
        return dir != null ? dir : stored(LAST);
    }

    /** Merkt sich den Ordner einer gewählten Datei für den Zweck und als letzte Wahl; gibt die Datei zurück. */
    public static File remember(String purpose, File chosen) {
        if (chosen != null) {
            File dir = chosen.getAbsoluteFile().getParentFile();
            if (dir != null) {
                put(purpose, dir);
            }
        }
        return chosen;
    }

    private static void put(String purpose, File dir) {
        String path = dir.getAbsolutePath();
        for (String key : new String[] {purpose, LAST}) {
            if (key == null) {
                continue;
            }
            MEMORY.put(key, path);
            Settings s = settings;
            if (s != null) {
                s.put(PREFIX + key, path);
            }
        }
    }

    private static File stored(String key) {
        if (key == null) {
            return null;
        }
        Settings s = settings;
        String path = s != null ? s.get(PREFIX + key, null) : null;
        if (path == null) {
            path = MEMORY.get(key);
        }
        if (path == null || path.trim().isEmpty()) {
            return null;
        }
        File dir = new File(path.trim());
        return dir.isDirectory() ? dir : null;
    }

    private static FFileChooser chooser(Component parent, FFileChooserMode mode, String title, File start) {
        FFileChooser fc = new FFileChooser(window(parent));
        fc.setMode(mode);
        if (title != null) {
            fc.setTitle(title);
        }
        if (start != null) {
            fc.setCurrentDirectory(start);
        }
        return fc;
    }

    private static Window window(Component c) {
        if (c == null) {
            return null;
        }
        return c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
    }

    /** Für Tests: vergisst alle Ordner, die nicht in Einstellungen stehen. */
    public static void clearMemory() {
        MEMORY.clear();
    }
}
