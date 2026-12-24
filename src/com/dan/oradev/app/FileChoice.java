package com.dan.oradev.app;

import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMemory;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ffilechooser.FFileChooserStyler;
import com.dan.ffilechooser.FFileFilter;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Faerber;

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
 * <p>Der Dialog selbst kommt aus FStyle: Orte, Pfadleiste, Vorschau, Rückfrage vor dem Überschreiben. {@link #setSettings}
 * gibt ihm die Farben des Themas und einen Speicher in den Einstellungen; Größe, Sortierung, die Schalter für Vorschau
 * und Verstecktes und die zuletzt benutzten Ordner ({@code ffilechooser.…}) gelten so beim nächsten Start wieder.</p>
 *
 * <p>Der Export-Dialog für Berichte und der Dialog Claude-Info merken sich ihren Ordner selbst ({@code export.ordner},
 * {@code claudeinfo.ordner}) und bauen ihren Dialog mit {@link #dialog}.</p>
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

    /** Quelltexte, die ein Worksheet öffnet. */
    private static final FFileFilter SQL_FILES = new FFileFilter("SQL und PL/SQL", "sql", "pls", "pks", "pkb", "pck", "plb",
            "prc", "fnc", "trg", "tps", "tpb", "vw");
    /** Was Oracle_Developer als Text öffnet: SQL ins Worksheet, PowerShell in seinen Editor. */
    public static final FFileFilter SCRIPTS = new FFileFilter("SQL und PowerShell", "sql", "pls", "pks", "pkb", "pck", "plb",
            "prc", "fnc", "trg", "tps", "tpb", "vw", "ps1", "psm1", "psd1");
    private static final FFileFilter SQL_SCRIPT = new FFileFilter("SQL-Skript", "sql");
    private static final FFileFilter PS_SCRIPT = new FFileFilter("PowerShell-Skript", "ps1", "psm1", "psd1");
    private static final FFileFilter CSV_FILE = new FFileFilter("CSV-Datei", "csv");
    private static final FFileFilter TNS_FILE = new FFileFilter("Oracle-Netzdatei", "ora");
    private static final FFileFilter PNG = new FFileFilter("PNG-Bild", "png");
    private static final FFileFilter RASTERS = new FFileFilter("Rasterdaten", "tif", "tiff", "jp2", "vrt", "img", "asc", "dem",
            "hgt", "nc", "ecw", "sid", "png", "jpg", "jpeg");
    private static final FFileFilter VECTORS = new FFileFilter("Vektordaten", "gpkg", "shp", "geojson", "json", "kml", "kmz",
            "gpx", "gml", "fgb", "dxf", "tab", "mif", "sqlite", "csv", "zip");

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
        FFileChooser.setMemory(s == null ? null : new SettingsMemory(s));
        FFileChooser.setDefaultStyler(new ThemeStyler());
    }

    /** Ersetzt das Zeigen des Dialogs; {@code null} stellt den echten Dialog wieder her. */
    public static void setShower(Function<FFileChooser, File> s) {
        shower = s == null ? FFileChooser::showDialog : s;
    }

    /**
     * Datei zum Öffnen wählen. Ohne eigene Filter gelten die des Zwecks; „Alle Dateien“ steht immer zur Wahl.
     */
    public static File open(Component parent, String purpose, String title, FFileFilter... filters) {
        FFileChooser fc = dialog(parent, FFileChooserMode.OPEN_FILE, title, startDir(purpose, null),
                filters.length > 0 ? filters : openFilters(purpose));
        return remember(purpose, shower.apply(fc));
    }

    /** Datei zum Speichern wählen; {@code fileName} ist der vorgeschlagene Name. */
    public static File save(Component parent, String purpose, String title, String fileName) {
        return save(parent, purpose, title, fileName, null);
    }

    /**
     * Datei zum Speichern wählen. Hat {@code current} einen vorhandenen Ordner (die Datei, die schon zum
     * Worksheet gehört), beginnt die Auswahl dort, sonst im gemerkten Ordner. Fehlt dem Namen die Endung, hängt der
     * Dialog die des gewählten Filters an und fragt erst dann, ob er eine vorhandene Datei überschreiben darf.
     */
    public static File save(Component parent, String purpose, String title, String fileName, File current,
            FFileFilter... filters) {
        FFileChooser fc = dialog(parent, FFileChooserMode.SAVE_FILE, title, startDir(purpose, current),
                filters.length > 0 ? filters : saveFilters(purpose));
        if (fileName != null) {
            fc.setFileName(fileName);
        }
        return remember(purpose, shower.apply(fc));
    }

    /** Ordner wählen. */
    public static File directory(Component parent, String purpose, String title) {
        FFileChooser fc = dialog(parent, FFileChooserMode.SELECT_DIRECTORY, title, startDir(purpose, null));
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

    private static FFileFilter[] openFilters(String purpose) {
        switch (purpose == null ? "" : purpose) {
            case SQL: return new FFileFilter[] {SQL_FILES};
            case PS: return new FFileFilter[] {PS_SCRIPT};
            case CSV: return new FFileFilter[] {CSV_FILE};
            case TNS: return new FFileFilter[] {TNS_FILE};
            case RASTER: return new FFileFilter[] {RASTERS};
            case VECTOR: return new FFileFilter[] {VECTORS};
            default: return new FFileFilter[0];
        }
    }

    private static FFileFilter[] saveFilters(String purpose) {
        switch (purpose == null ? "" : purpose) {
            case SQL: return new FFileFilter[] {SQL_SCRIPT};
            case PS: return new FFileFilter[] {PS_SCRIPT};
            case CSV: return new FFileFilter[] {CSV_FILE};
            case CHART: return new FFileFilter[] {PNG};
            default: return new FFileFilter[0];
        }
    }

    /**
     * Der fertige, noch nicht gezeigte Dialog: der eine Weg, auf dem im Programm eine Dateiauswahl entsteht.
     *
     * @param start   Ordner zum Beginnen; {@code null}: der zuletzt benutzte
     * @param filters der erste ist gewählt
     */
    public static FFileChooser dialog(Component parent, FFileChooserMode mode, String title, File start,
            FFileFilter... filters) {
        FFileChooser fc = new FFileChooser(window(parent));
        fc.setMode(mode);
        if (title != null) {
            fc.setTitle(title);
        }
        if (start != null) {
            fc.setCurrentDirectory(start);
        }
        for (FFileFilter f : filters) {
            fc.addFilter(f);
        }
        if (filters.length > 0) {
            fc.setFilter(filters[0]); // sonst bliebe „Alle Dateien“ gewählt
        }
        return fc;
    }

    /** Zeigt einen Dialog aus {@link #dialog}; Tests setzen mit {@link #setShower} einen Stellvertreter ein. */
    public static File show(FFileChooser fc) {
        return shower.apply(fc);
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

    /** Was sich der Dialog merkt, steht bei den übrigen Einstellungen und wird mit ihnen geschrieben. */
    private static final class SettingsMemory implements FFileChooserMemory {

        private final Settings values;

        SettingsMemory(Settings values) {
            this.values = values;
        }

        @Override
        public String get(String key) {
            return values.get(key, null);
        }

        @Override
        public void put(String key, String value) {
            values.put(key, value);
        }
    }

    /** Farben des Themas wie in den übrigen Dialogen; was der Färber nicht kennt, übernimmt {@link ThemeTint}. */
    private static final class ThemeStyler extends FFileChooserStyler {

        @Override
        public void apply(FFileChooser fc) {
            paneColor = OraLook.bg();
            super.apply(fc);
            Faerber.faerbe(fc.getRootPane());
            ThemeTint.tint(fc);
        }
    }
}
