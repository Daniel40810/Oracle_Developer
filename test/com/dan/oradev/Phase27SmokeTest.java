package com.dan.oradev;

import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.oradev.app.FileChoice;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.text.TextCatalog;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 27: die Nachtrag-Skripte in {@code db/ctx_demo} (05, 80–85, 89) und
 * die Dateiauswahl mit Gedächtnis ({@link FileChoice}), die nebenbei dazukam.
 * Die Datenbank selbst prüft der Prüflauf {@code ctx_demo_pruefung.lauf} (Beispiele 115–149).
 */
public final class Phase27SmokeTest {

    private static int passed;
    private static int failed;

    private Phase27SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface UiTask {
        void run() throws Exception;
    }

    private static void ui(final UiTask r) throws Exception {
        final Exception[] err = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception ex) {
                err[0] = ex;
            }
        });
        if (err[0] != null) {
            throw err[0];
        }
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test27").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testScripts();
            testFileChoice(home);
            testCallSites();
            testSvmWords();
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Neu laden übersprungen (kein Bildschirm)");
            } else {
                testReload(home);
            }
        } catch (Throwable t) {
            failed++;
            System.out.println("  FEHLER Abbruch: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Skripte in db/ctx_demo

    private static String read(String path) throws Exception {
        File f = new File(path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    /** PL/SQL-Blöcke enden mit END; – sonst hat der Zerleger einen Block zu früh abgeschnitten. */
    private static boolean blocksComplete(List<SqlStatement> st) {
        for (SqlStatement s : st) {
            if (s.getKind() == SqlStatement.Kind.PLSQL || s.getVerb().startsWith("CREATE PACKAGE")) {
                String t = s.getText().trim();
                if (!t.matches("(?s).*END( [A-Za-z_]+)?;$")) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int count(List<SqlStatement> st, String verb) {
        int n = 0;
        for (SqlStatement s : st) {
            if (s.getVerb().equals(verb)) {
                n++;
            }
        }
        return n;
    }

    private static void testScripts() throws Exception {
        System.out.println("Nachtrag-Skripte");
        String[] names = {"05_rechte_nachtrag", "80_meldungen", "81_klassifikation", "82_clustering",
            "83_entitaeten", "84_lernen", "85_beispiele_nachtrag", "89_diagnose_nachtrag"};
        for (String n : names) {
            String src = read("db/ctx_demo/" + n + ".sql");
            List<SqlStatement> st = SqlScriptSplitter.split(src);
            check(n + ": vorhanden, " + st.size() + " Anweisungen, Blöcke vollständig",
                    !src.isEmpty() && !st.isEmpty() && blocksComplete(st));
        }

        String r05 = read("db/ctx_demo/05_rechte_nachtrag.sql").toUpperCase(Locale.ROOT).replaceAll("[ \\t]+", " ");
        check("05: EXECUTE auf CTX_CLS und CTX_ENTITY",
                r05.contains("CTXSYS.CTX_CLS TO CTX_DEMO") && r05.contains("CTXSYS.CTX_ENTITY TO CTX_DEMO"));

        List<SqlStatement> s80 = SqlScriptSplitter.split(read("db/ctx_demo/80_meldungen.sql"));
        check("80: 168 deutsche und 15 englische Meldungen, 6 Kategorien",
                count(s80, "INSERT") >= 168 + 15 + 6);

        String r81 = read("db/ctx_demo/81_klassifikation.sql");
        check("81: CTX_CLS.TRAIN mit Position (kein benannter Parameter)",
                r81.contains("ctx_cls.train('MELDUNG_IX'") && !r81.contains("=>"));
        check("81: Indizes mit FORCE vor den Tabellen weg",
                r81.indexOf("DROP INDEX") > 0 && r81.indexOf("FORCE") > 0
                && r81.indexOf("index_weg('klasse_svm_ix')") < r81.indexOf("weg('klasse_regel');"));
        check("81: zeigt die Parameter aus ALL_ARGUMENTS", r81.contains("all_arguments"));

        String r82 = read("db/ctx_demo/82_clustering.sql");
        check("82: CLUSTERING mit Dezimalpunkt, danach alte Einstellung zurück",
                r82.contains("zeichen('.,')") && r82.contains("zeichen(l_zeichen)")
                && r82.indexOf("zeichen('.,')") < r82.indexOf("ctx_cls.clustering("));
        check("82: CLUSTER_NUM 8", r82.contains("'CLUSTER_NUM', '8'"));

        String r83 = read("db/ctx_demo/83_entitaeten.sql");
        check("83: CTX_ENTITY mit Position, 6 eigene Regeln, 2 Stopp-Entitäten",
                !r83.contains("=>") && count(r83, "ctx_entity.add_extract_rule(") == 6
                && count(r83, "ctx_entity.add_stop_entity(") == 2);
        boolean ascii = true;
        for (String line : r83.split("\n")) {
            int a = line.indexOf("<expression>");
            int b = line.indexOf("</expression>");
            if (a >= 0 && b > a && !line.substring(a, b).matches("\\p{ASCII}*")) {
                ascii = false;
            }
        }
        check("83: Regeln in Umschrift (nur ASCII), Stopp-Entität „Kutter Mowe“",
                ascii && r83.contains("q'[Kutter Mowe]'") && r83.contains("Fahre|"));

        String r84 = read("db/ctx_demo/84_lernen.sql");
        check("84: EXTRACT mit Position", r84.contains("ctx_entity.extract(p_policy, p_text, 'ENGLISH', l_res, p_typen)"));
        check("84: Umschrift vor EXTRACT, Fund aus dem Original",
                r84.contains("TRANSLATE(p_text, 'äöüÄÖÜß°', 'aouAOUs#')")
                && r84.contains("extrahiere(p_policy, dokument(p_text, p_umschrift), p_typen)")
                && r84.contains("DBMS_LOB.SUBSTR(p_text, l_aus(i).laenge, l_aus(i).stelle + 1)"));

        List<SqlStatement> s85 = SqlScriptSplitter.split(read("db/ctx_demo/85_beispiele_nachtrag.sql"));
        check("85: 38 Beispiele (115–152) und 5 Anpassungen, wiederholbar",
                count(s85, "INSERT") == 38 && count(s85, "UPDATE") == 5
                && !read("db/ctx_demo/85_beispiele_nachtrag.sql").contains("INSTR(erklaerung, 'Nachtrag') = 0"));
        String r85 = read("db/ctx_demo/85_beispiele_nachtrag.sql");
        check("85: Grenzen als Beispiele (Koordinate vor dem Satzpunkt, Datum mit Monatsnamen), Entscheidungsbaum ab 9",
                r85.contains("Grenze: Koordinate vor dem Satzpunkt") && r85.contains("Grenze: Datum mit Monatsnamen")
                && r85.contains("pruefe('REGEL')) WHERE richtig = 'J']',\n  9, 24,"));
        check("85: Text-Indizes im Überblick bis 21 (Policies zählen mit), Personen ab 1",
                r85.contains("SET erwartet_max = 21") && r85.contains("WHERE nr = 102;")
                && r85.contains("WHERE e.typ = 'PERSON_NAME'") && r85.contains("Captain John Miller"));

        String r89 = read("db/ctx_demo/89_diagnose_nachtrag.sql");
        check("89: räumt Probe-Policy, Probe-Tabellen und Probe-Präferenz weg",
                r89.contains("drop_extract_policy('CD_PROBE')") && r89.contains("DROP TABLE probe_ergebnis")
                && r89.contains("aufraeumen;\nEND;"));

        String readme = read("db/ctx_demo/LIESMICH.md");
        check("LIESMICH: Nachtrag mit Reihenfolge, Positionsaufruf, Dezimalpunkt, Umschrift, Lernmeldungen, Diagnose",
                readme.contains("Nachtrag") && readme.contains("Aufruf mit Position")
                && readme.contains("Dezimalpunkt") && readme.contains("Umschrift vor EXTRACT")
                && readme.contains("Entscheidungsbaum gegen SVM") && readme.contains("Grenzen von EXTRACT")
                && readme.contains("89_diagnose_nachtrag.sql"));
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ Dateiauswahl mit Gedächtnis

    private static void testFileChoice(File home) throws Exception {
        System.out.println("Dateiauswahl");
        File base = Files.createTempDirectory("oradev-wahl").toFile();
        File dirA = mkdir(base, "skripte");
        File dirB = mkdir(base, "berichte");
        File dirC = mkdir(base, "worksheet");
        File dirE = mkdir(base, "neu");
        File gone = mkdir(base, "weg");

        File settingsFile = new File(home, "settings.properties");
        Settings settings = new Settings(settingsFile);
        FileChoice.setSettings(settings);
        FileChoice.clearMemory();

        check("ohne Gedächtnis: kein Startordner (Vorgabe des Dialogs)", FileChoice.startDir(FileChoice.SQL, null) == null);

        FileChoice.remember(FileChoice.SQL, new File(dirA, "89_diagnose.sql"));
        check("SQL: Ordner der gewählten Datei gemerkt", dirA.equals(FileChoice.startDir(FileChoice.SQL, null)));
        check("anderer Zweck ohne eigenen Ordner: Ordner der letzten Wahl",
                dirA.equals(FileChoice.startDir(FileChoice.CSV, null)));
        check("in den Einstellungen unter dateiwahl.sql",
                dirA.getAbsolutePath().equals(settings.get("dateiwahl.sql", null)));

        FileChoice.remember(FileChoice.CSV, new File(dirB, "ergebnis.csv"));
        check("CSV hat jetzt seinen eigenen Ordner", dirB.equals(FileChoice.startDir(FileChoice.CSV, null)));
        check("SQL bleibt bei seinem Ordner", dirA.equals(FileChoice.startDir(FileChoice.SQL, null)));
        check("ein dritter Zweck nimmt die letzte Wahl", dirB.equals(FileChoice.startDir(FileChoice.RASTER, null)));

        check("Datei des Worksheets geht vor",
                dirC.equals(FileChoice.startDir(FileChoice.SQL, new File(dirC, "alt.sql"))));
        check("Datei in einem fehlenden Ordner: gemerkter Ordner",
                dirA.equals(FileChoice.startDir(FileChoice.SQL, new File(new File(base, "gibtsnicht"), "x.sql"))));

        FileChoice.remember(FileChoice.GDAL, new File(gone, "gdalinfo.exe"));
        Files.delete(gone.toPath());
        check("gemerkter Ordner gelöscht: letzte Wahl gilt nicht mehr, Zweck fällt zurück",
                FileChoice.startDir(FileChoice.GDAL, null) == null);

        settings.save();
        Settings again = new Settings(settingsFile);
        FileChoice.setSettings(again);
        FileChoice.clearMemory();
        check("nach dem Neustart: SQL-Ordner aus den Einstellungen", dirA.equals(FileChoice.startDir(FileChoice.SQL, null)));
        check("nach dem Neustart: CSV-Ordner aus den Einstellungen", dirB.equals(FileChoice.startDir(FileChoice.CSV, null)));

        // Der Dialog selbst: ersetzt durch eine Wahl ohne Klick
        final List<FFileChooserMode> modes = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<String> titles = new ArrayList<>();
        FileChoice.setShower(fc -> {
            modes.add(fc.getMode());
            names.add(fc.getFileName());
            titles.add(fc.getTitle());
            switch (fc.getMode()) {
                case SELECT_DIRECTORY:
                    return dirE;
                case SAVE_FILE:
                    return new File(dirE, "neu.sql");
                default:
                    return new File(dirE, "offen.sql");
            }
        });
        try {
            final File[] got = new File[3];
            ui(() -> {
                got[0] = FileChoice.open(null, FileChoice.VECTOR, "Vektordatei wählen");
                got[1] = FileChoice.save(null, FileChoice.CHART, "Diagramm als Bild speichern", "bild.png");
                got[2] = FileChoice.directory(null, FileChoice.GDAL, "Ordner mit GDAL wählen");
            });
            check("Öffnen: Modus OPEN_FILE, Titel gesetzt, Datei zurück",
                    modes.get(0) == FFileChooserMode.OPEN_FILE && "Vektordatei wählen".equals(titles.get(0))
                    && new File(dirE, "offen.sql").equals(got[0]));
            check("Öffnen: Ordner für den Zweck gemerkt", dirE.equals(FileChoice.startDir(FileChoice.VECTOR, null)));
            check("Speichern: Modus SAVE_FILE mit vorgeschlagenem Namen",
                    modes.get(1) == FFileChooserMode.SAVE_FILE && "bild.png".equals(names.get(1)));
            check("Ordner wählen: der Ordner selbst wird gemerkt, nicht sein Elternordner",
                    modes.get(2) == FFileChooserMode.SELECT_DIRECTORY
                    && dirE.equals(FileChoice.startDir(FileChoice.GDAL, null)));
        } finally {
            FileChoice.setShower(null);
        }

        testDialog(again);

        FileChoice.setShower(fc -> null);
        try {
            final File[] got = new File[1];
            ui(() -> got[0] = FileChoice.open(null, FileChoice.TNS, "tnsnames.ora auswählen"));
            check("Abbrechen: nichts gewählt, nichts gemerkt",
                    got[0] == null && again.get("dateiwahl.tns", null) == null);
        } finally {
            FileChoice.setShower(null);
        }
    }

    /** Der Dialog aus FStyle: Filter des Zwecks gewählt, Farben des Themas, Speicher in den Einstellungen. */
    private static void testDialog(Settings settings) throws Exception {
        final List<FFileChooser> seen = new ArrayList<>();
        FileChoice.setShower(fc -> {
            seen.add(fc);
            return null;
        });
        try {
            ui(() -> {
                FileChoice.open(null, FileChoice.SQL, "SQL-Datei öffnen");
                FileChoice.save(null, FileChoice.CSV, "Ergebnis als CSV speichern", "ergebnis.csv");
                FileChoice.open(null, FileChoice.SQL, "Datei öffnen", FileChoice.SCRIPTS);
                FileChoice.directory(null, FileChoice.GDAL, "Ordner mit GDAL wählen");
            });
            FFileChooser open = seen.get(0);
            check("Öffnen: Filter des Zwecks ist gewählt, nimmt PL/SQL-Quellen und lässt Bilder weg",
                    open.getFilter().acceptName("paket.pkb") && open.getFilter().acceptName("A.SQL")
                    && !open.getFilter().acceptName("bild.png"));
            check("Speichern: Filter CSV gewählt, Endung und Rückfrage übernimmt der Dialog",
                    "csv".equals(seen.get(1).getFilter().getDefaultExtension()) && seen.get(1).isAutoExtension()
                    && seen.get(1).isConfirmOverwrite());
            check("Strg+O zeigt auch PowerShell-Skripte", seen.get(2).getFilter().acceptName("pflege.ps1"));
            check("der Grund des Dialogs folgt dem Thema", OraLook.bg().equals(open.getComponentPaneColor()));
            FFileChooser.getMemory().put("ffilechooser.preview", "true");
            check("der Dialog merkt sich Schalter und Größe in den Einstellungen",
                    "true".equals(settings.get("ffilechooser.preview", null)));
            FFileChooser.getMemory().put("ffilechooser.preview", null);
            check("und kann Gemerktes wieder löschen", settings.get("ffilechooser.preview", null) == null);
        } finally {
            FileChoice.setShower(null);
            for (FFileChooser fc : seen) {
                ui(fc::dispose);
            }
        }
    }

    private static File mkdir(File parent, String name) {
        File d = new File(parent, name);
        d.mkdirs();
        return d.getAbsoluteFile();
    }

    /** Alle Dateiwahlen im Programm laufen über FileChoice; Bericht und Claude-Info merken sich nur den Ordner selbst. */
    private static void testCallSites() throws Exception {
        System.out.println("Aufrufstellen");
        List<String> direct = new ArrayList<>();
        List<File> files = new ArrayList<>();
        collect(new File("src"), files);
        for (File f : files) {
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if ((src.contains("FFileChooser.show") || src.contains("new FFileChooser(") || src.contains("JFileChooser"))
                    && !f.getName().equals("FileChoice.java")) {
                direct.add(f.getName());
            }
        }
        check("jede Dateiauswahl entsteht in FileChoice, kein JFileChooser " + direct, direct.isEmpty() && !files.isEmpty());
        String main = read("src/com/dan/oradev/app/MainWindow.java");
        check("Hauptfenster reicht die Einstellungen an FileChoice", main.contains("FileChoice.setSettings(settings);"));
        String sheets = read("src/com/dan/oradev/sheet/WorksheetManager.java");
        check("Worksheet: Öffnen und Speichern unter mit Zweck SQL, Speichern beginnt im Ordner der Datei",
                sheets.contains("FileChoice.open(host.window(), FileChoice.SQL")
                && sheets.contains("FileChoice.save(host.window(), FileChoice.SQL") && sheets.contains("ws.getFile());"));
    }

    // ------------------------------------------------------------------ Wörter eines SVM-Regel-Index

    private static void testSvmWords() throws Exception {
        System.out.println("Wörter eines Regel-Index mit Klassifikator (SVM)");
        String sql = TextCatalog.featureWordsSql("CTX_DEMO", Arrays.asList("DR$KLASSE_SVM_IX$I"), "stur_", 500);
        check("Merkmale aus FEATURE_TEXT und FEATURE_COUNT, Filter groß und maskiert",
                sql.contains("SELECT feature_text, feature_count FROM \"CTX_DEMO\".\"DR$KLASSE_SVM_IX$I\"")
                && sql.contains("feature_text LIKE 'STUR\\_%' ESCAPE '\\'")
                && sql.contains("SUM(feature_count) AS \"Dokumente\"") && sql.contains("FETCH FIRST 500 ROWS ONLY"));
        String data = read("src/com/dan/oradev/text/TextData.java");
        check("Wörter-Pille erkennt den Aufbau FEATURE_TEXT/FEATURE_COUNT vor dem Katalog-Index",
                data.contains("cols.contains(\"FEATURE_TEXT\") && cols.contains(\"FEATURE_COUNT\")")
                && data.indexOf("FEATURE_TEXT") < data.indexOf("cols.contains(\"DR$TOKEN\")"));
    }

    // ------------------------------------------------------------------ Datei neu laden

    private static void write(File f, String text, long stamp) throws Exception {
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        f.setLastModified(stamp);
    }

    private static void testReload(File home) throws Exception {
        System.out.println("Datei, die schon offen ist, neu laden");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw27-conn.properties"));
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mw27.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].show();
        });
        final WorksheetManager sheets = w[0].getSheets();
        final File f = new File(Files.createTempDirectory("oradev-neu").toFile(), "85_beispiele.sql");
        long t = System.currentTimeMillis() - 60000;
        write(f, "SELECT 1 FROM dual;\n", t);
        final Worksheet[] ws = new Worksheet[2];
        ui(() -> ws[0] = sheets.openFile(f));
        check("Datei geöffnet, Stand der Platte gemerkt", ws[0] != null && !ws[0].isChangedOnDisk()
                && ws[0].getEditor().getText().contains("SELECT 1"));

        int count = sheets.getWorksheets().size();
        ui(() -> ws[1] = sheets.openFile(f));
        check("Unverändert erneut öffnen: derselbe Tab, Text bleibt", ws[1] == ws[0]
                && sheets.getWorksheets().size() == count && ws[0].getEditor().getText().contains("SELECT 1"));

        write(f, "SELECT 2 FROM dual;\n-- neu\n", t + 5000);
        check("Änderung auf der Platte bemerkt", ws[0].isChangedOnDisk());
        final int[] asked = new int[1];
        sheets.setReloadAsker(x -> {
            asked[0]++;
            return false;
        });
        ui(() -> ws[1] = sheets.openFile(f));
        check("Ohne eigene Änderungen: ohne Frage neu geladen, derselbe Tab",
                ws[1] == ws[0] && asked[0] == 0 && ws[0].getEditor().getText().contains("SELECT 2")
                && !ws[0].isDirty() && !ws[0].isChangedOnDisk());

        ui(() -> ws[0].getEditor().setText("SELECT 3 FROM dual; -- eigene Änderung\n"));
        write(f, "SELECT 4 FROM dual;\n-- wieder neu\n", t + 10000);
        ui(() -> sheets.openFile(f));
        check("Mit eigenen Änderungen: gefragt, „Behalten“ lässt das Worksheet stehen",
                asked[0] == 1 && ws[0].getEditor().getText().contains("SELECT 3") && ws[0].isDirty());

        sheets.setReloadAsker(x -> {
            asked[0]++;
            return true;
        });
        ui(() -> sheets.openFile(f));
        check("„Neu laden“ ersetzt die eigenen Änderungen durch die Datei",
                asked[0] == 2 && ws[0].getEditor().getText().contains("SELECT 4") && !ws[0].isDirty());

        ui(() -> ws[0].getEditor().setText("SELECT 5 FROM dual;\n"));
        ui(() -> sheets.save());
        check("Nach dem Speichern gilt der eigene Stand als Plattenstand",
                !ws[0].isChangedOnDisk() && !ws[0].isDirty()
                && new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("SELECT 5"));
        sheets.setReloadAsker(null);
        ui(() -> w[0].getFrame().dispose());
    }

    private static void collect(File dir, List<File> out) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        for (File f : list) {
            if (f.isDirectory()) {
                collect(f, out);
            } else if (f.getName().endsWith(".java")) {
                out.add(f);
            }
        }
    }
}
