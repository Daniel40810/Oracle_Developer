package com.dan.oradev.report;

import com.dan.oradev.app.AppLog;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.store.Settings;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.swing.SwingUtilities;

/**
 * Export der Ausgabe, des Ergebnis-Grids (PDF, HTML oder Excel) und eines Worksheets
 * bzw. PowerShell-Skripts (PDF oder HTML) als Bericht: fragt
 * mit dem {@link ExportDialog}, baut den {@link Report} auf dem EDT und
 * schreibt ihn auf einem eigenen Thread. Ordner, Format, Seitenformat und
 * „öffnen“ merkt er sich in den Einstellungen.
 */
public final class ReportExport {

    /** Was der Export vom Hauptfenster braucht. */
    public interface Host {
        Window window();

        void status(String text);

        void hint(String text);
    }

    /** Was beim Schreiben herauskam (für Statuszeile und Tests). */
    public static final class Done {
        private final File file;
        private final ExportDialog.Format format;
        private final int pages;
        private final int sheets;
        private final long bytes;
        private final String error;
        private final Report report;

        Done(File file, ExportDialog.Format format, int pages, int sheets, long bytes, String error, Report report) {
            this.file = file;
            this.format = format;
            this.pages = pages;
            this.sheets = sheets;
            this.bytes = bytes;
            this.error = error;
            this.report = report;
        }

        public File getFile() { return file; }
        public ExportDialog.Format getFormat() { return format; }
        /** Seiten des PDF; 0 bei HTML und Excel. */
        public int getPages() { return pages; }
        /** Blätter der Excel-Mappe; 0 bei PDF und HTML. */
        public int getSheets() { return sheets; }
        public long getBytes() { return bytes; }
        /** Fehlermeldung oder {@code null}. */
        public String getError() { return error; }
        public Report getReport() { return report; }
    }

    static final String KEY_DIR = "export.ordner";
    static final String KEY_FORMAT = "export.format";
    static final String KEY_ORIENTATION = "export.seitenformat";
    static final String KEY_OPEN = "export.oeffnen";

    /** Zeilengrenze je Tabelle in PDF und HTML (lesbare Berichte). */
    public static final int MAX_ROWS_DOCUMENT = ReportBuilder.MAX_TABLE_ROWS;
    /** Zeilengrenze je Tabelle in Excel: ein Blatt bis zu seiner Grenze, unter der Kopfzeile. */
    public static final int MAX_ROWS_EXCEL = XlsxReport.MAX_DATA_ROWS;

    private final Host host;
    private Settings settings;
    private Function<ExportDialog, ExportDialog.Choice> asker = ExportDialog::ask;
    private Consumer<Done> doneListener;
    private boolean openFiles = true;
    private volatile Done last;

    public ReportExport(Host host) {
        this.host = host;
    }

    public void setSettings(Settings settings) {
        this.settings = settings;
    }

    /** Ersetzt das Zeigen des Dialogs (Tests füllen ihn und drücken „Exportieren“). */
    public void setAsker(Function<ExportDialog, ExportDialog.Choice> asker) {
        this.asker = asker == null ? ExportDialog::ask : asker;
    }

    /** Wird nach jedem Schreiben auf dem EDT gerufen. */
    public void setDoneListener(Consumer<Done> listener) {
        this.doneListener = listener;
    }

    /** Ob fertige Berichte mit dem Standardprogramm geöffnet werden dürfen (Tests schalten es ab). */
    public void setOpenFiles(boolean open) {
        this.openFiles = open;
    }

    /** Das Ergebnis des letzten Schreibens oder {@code null}. */
    public Done getLast() {
        return last;
    }

    // ------------------------------------------------------------------ Ausgabe

    /**
     * Exportiert das Protokoll der Ausgabe eines Worksheets.
     *
     * @param protocol  die Läufe
     * @param sheetName Name des Worksheets
     * @param sheetFile Datei des Worksheets oder {@code null}
     */
    public void exportOutput(RunProtocol protocol, String sheetName, File sheetFile) {
        if (protocol == null || protocol.isEmpty()) {
            host.hint("In der Ausgabe steht noch kein Lauf. Erst etwas ausführen, dann exportieren.");
            return;
        }
        final List<RunRecord> all = protocol.getRuns();
        RunRecord last = all.get(all.size() - 1);
        List<String> scopes = new ArrayList<String>();
        scopes.add("Letzter Lauf · " + count(last.statementCount(), "Anweisung", "Anweisungen"));
        if (all.size() > 1) {
            scopes.add("Ganze Ausgabe · " + all.size() + " Läufe");
        }
        String title = sheetFile != null ? baseName(sheetFile.getName()) : sheetName;
        int errors = last.errorCount();
        String intro = "Bericht über die Ausgabe von " + sheetName + ": je Anweisung SQL, Ergebnis, Meldungen und Fehler,"
                + " am Ende eine Zusammenfassung. Letzter Lauf: " + count(last.statementCount(), "Anweisung", "Anweisungen")
                + ", " + (errors == 0 ? "keine Fehler" : errors + " Fehler") + "."
                + (protocol.getDropped() > 0 ? " Die ältesten " + protocol.getDropped() + " Läufe sind nicht mehr im Protokoll." : "");
        final ExportDialog.Choice choice = ask("Ausgabe exportieren", intro, scopes.toArray(new String[0]), title);
        if (choice == null) {
            return;
        }
        List<RunRecord> runs = new ArrayList<RunRecord>();
        if (choice.getScope() == 1 && all.size() > 1) {
            runs.addAll(all);
        } else {
            runs.add(last);
        }
        String scope = choice.getScope() == 1 && all.size() > 1 ? "ganze Ausgabe · " + all.size() + " Läufe" : "letzter Lauf";
        Report r = ReportBuilder.ofRuns(choice.getTitle(), runs, scope, System.currentTimeMillis(), colors().accentHex(),
                maxRows(choice.getFormat()));
        write(r, choice);
    }

    // ------------------------------------------------------------------ Ergebnis-Grid

    /**
     * Exportiert ein Ergebnis aus dem Grid.
     *
     * @param cursor     das gezeigte Ergebnis
     * @param selection  gewählte Zeilen (Modell-Indizes), leer ohne Auswahl
     * @param connection Verbindung als Text oder {@code null}
     * @param user       Schema oder {@code null}
     * @param source     Herkunft, z. B. der Name des Worksheets
     * @param loadAll    lädt die übrigen Zeilen und ruft danach das Runnable (oder {@code null})
     */
    public void exportResult(final ResultCursor cursor, int[] selection, final String connection, final String user,
            final String source, Consumer<Runnable> loadAll) {
        if (cursor == null) {
            host.hint("Kein Ergebnis zum Exportieren");
            return;
        }
        List<String> scopes = new ArrayList<String>();
        final List<Integer> kinds = new ArrayList<Integer>();
        scopes.add("Geladene Zeilen · " + ReportBuilder.count(cursor.getRowCount()));
        kinds.add(0);
        if (cursor.hasMore() && loadAll != null) {
            scopes.add("Alle Zeilen · Rest wird nachgeladen");
            kinds.add(1);
        }
        final int[] sel = selection == null ? new int[0] : selection.clone();
        java.util.Arrays.sort(sel);
        if (sel.length > 0) {
            scopes.add("Nur die Auswahl · " + count(sel.length, "Zeile", "Zeilen"));
            kinds.add(2);
        }
        String title = source == null || source.isEmpty() ? "Ergebnis" : "Ergebnis " + source;
        String intro = "Bericht über das Ergebnis im Grid: Abfrage, Tabelle mit Kopf auf jeder Seite, Zahlen rechtsbündig."
                + " Als Excel-Mappe mit echten Zahlen und Datumswerten, fixiertem Kopf und Filter."
                + (cursor.hasMore() ? " Die Datenbank hält noch weitere Zeilen bereit." : "");
        final ExportDialog.Choice choice = ask("Ergebnis exportieren", intro, scopes.toArray(new String[0]), title);
        if (choice == null) {
            return;
        }
        final int kind = kinds.get(Math.max(0, Math.min(kinds.size() - 1, choice.getScope())));
        Runnable build = () -> {
            Report r = ReportBuilder.ofResult(choice.getTitle(), cursor, kind == 2 ? sel : null, connection, user, source,
                    System.currentTimeMillis(), colors().accentHex(), maxRows(choice.getFormat()));
            write(r, choice);
        };
        if (kind == 1 && cursor.hasMore()) {
            host.status("Lade restliche Zeilen für den Bericht …");
            loadAll.accept(build);
        } else {
            build.run();
        }
    }

    // ------------------------------------------------------------------ Worksheet, PowerShell-Skript

    /** Formate für ein Worksheet: PDF und HTML (Excel hätte hier nichts zu zeigen). */
    public static final ExportDialog.Format[] LISTING_FORMATS = {ExportDialog.Format.PDF, ExportDialog.Format.HTML};

    /**
     * Exportiert den Text eines Worksheets oder PowerShell-Skripts als Bericht (PDF oder HTML): gefärbt wie im
     * Editor, mit Zeilennummern; im Worksheet je Anweisung Nummer und Art. Exportiert wird, was im Editor steht –
     * die Datei des Worksheets bleibt unberührt.
     */
    public void exportListing(ListingBuilder.Source src) {
        boolean ps = src != null && src.getLanguage() == ListingBuilder.Language.POWERSHELL;
        if (src == null || src.getText().trim().isEmpty()) {
            host.hint(ps ? "Das Skript ist leer – nichts zu exportieren." : "Das Worksheet ist leer – nichts zu exportieren.");
            return;
        }
        List<String> scopes = new ArrayList<String>();
        String whole = src.getLanguage().getWhole();
        scopes.add(Character.toUpperCase(whole.charAt(0)) + whole.substring(1) + " · "
                + count(src.lineCount(), "Zeile", "Zeilen"));
        final int[] sel = src.selectionLines();
        if (sel != null) {
            scopes.add("Nur die Markierung · " + (sel[0] == sel[1] ? "Zeile " + sel[0] : "Zeile " + sel[0] + "–" + sel[1]));
        }
        String title = src.getFile() != null ? baseName(src.getFile().getName()) : src.getName();
        String intro = (ps
                ? "Das PowerShell-Skript als Bericht: gefärbt wie im Editor, mit Zeilennummern, #region-Abschnitte als"
                        + " Überschriften."
                : "Das Worksheet als Bericht: SQL gefärbt wie im Editor, mit Zeilennummern, je Anweisung Nummer und Art,"
                        + " PROMPT als Überschrift, am Ende eine Übersicht.")
                + " Exportiert wird, was im Editor steht; die Datei bleibt, wie sie ist."
                + (src.isDirty() ? " Es gibt ungespeicherte Änderungen – sie kommen mit in den Bericht." : "");
        // eigener Dateiname, damit der Bericht nicht mit dem Export der Ausgabe desselben Worksheets zusammenfällt
        final ExportDialog.Choice choice = ask(ps ? "Skript exportieren" : "Worksheet exportieren", intro,
                scopes.toArray(new String[0]), title, LISTING_FORMATS, (ps ? "Skript " : "Worksheet ") + title);
        if (choice == null) {
            return;
        }
        boolean selectionOnly = sel != null && choice.getScope() == 1;
        Report r = ListingBuilder.build(choice.getTitle(), src, selectionOnly, System.currentTimeMillis(),
                colors().accentHex());
        write(r, choice);
    }

    // ------------------------------------------------------------------ gemeinsam

    /** Zeilengrenze je Tabelle für das Format. */
    public static int maxRows(ExportDialog.Format format) {
        return format == ExportDialog.Format.XLSX ? MAX_ROWS_EXCEL : MAX_ROWS_DOCUMENT;
    }

    private ExportDialog.Choice ask(String heading, String intro, String[] scopes, String title) {
        return ask(heading, intro, scopes, title, ExportDialog.Format.values(), title);
    }

    private ExportDialog.Choice ask(String heading, String intro, String[] scopes, String title,
            ExportDialog.Format[] formats, String fileBase) {
        ExportDialog.Format format = ExportDialog.Format.PDF;
        PdfReport.Orientation orientation = PdfReport.Orientation.AUTO;
        boolean open = true;
        File dir = defaultDir();
        if (settings != null) {
            try {
                format = ExportDialog.Format.valueOf(settings.get(KEY_FORMAT, "PDF"));
            } catch (IllegalArgumentException ex) {
                format = ExportDialog.Format.PDF;
            }
            try {
                orientation = PdfReport.Orientation.valueOf(settings.get(KEY_ORIENTATION, "AUTO"));
            } catch (IllegalArgumentException ex) {
                orientation = PdfReport.Orientation.AUTO;
            }
            open = settings.getInt(KEY_OPEN, 1) == 1;
            String d = settings.get(KEY_DIR, null);
            if (d != null && new File(d).isDirectory()) {
                dir = new File(d);
            }
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(new Date());
        File file = new File(dir, ExportDialog.safeName(fileBase) + " " + stamp + "." + format.getExtension());
        ExportDialog d = new ExportDialog(host.window(), heading, intro, scopes,
                new ExportDialog.Choice(title, format, 0, orientation, file, open), formats);
        ExportDialog.Choice c = asker.apply(d);
        if (c != null && settings != null) {
            settings.put(KEY_FORMAT, c.getFormat().name());
            settings.put(KEY_ORIENTATION, c.getOrientation().name());
            settings.putInt(KEY_OPEN, c.isOpen() ? 1 : 0);
            if (c.getFile().getParentFile() != null) {
                settings.put(KEY_DIR, c.getFile().getParentFile().getPath());
            }
        }
        return c;
    }

    private static File defaultDir() {
        File home = new File(System.getProperty("user.home", "."));
        for (String name : new String[] {"Documents", "Dokumente"}) {
            File d = new File(home, name);
            if (d.isDirectory()) {
                return d;
            }
        }
        return home;
    }

    /** Farben aus dem aktuellen Thema (Akzent = Primärfarbe des Programms). */
    public static PrintColors colors() {
        try {
            return PrintColors.of(OraLook.primary());
        } catch (RuntimeException ex) {
            return PrintColors.of(null);
        }
    }

    private void write(final Report report, final ExportDialog.Choice choice) {
        final PrintColors colors = colors();
        host.status("Schreibe Bericht " + choice.getFile().getName() + " …");
        Thread t = new Thread(() -> {
            Done done;
            try {
                if (choice.getFormat() == ExportDialog.Format.PDF) {
                    PdfReport.Result res = PdfReport.write(report, colors, choice.getOrientation(), choice.getFile());
                    done = new Done(choice.getFile(), choice.getFormat(), res.getPages(), 0, res.getBytes(), null, report);
                } else if (choice.getFormat() == ExportDialog.Format.XLSX) {
                    int sheets = XlsxReport.write(report, colors, choice.getFile());
                    done = new Done(choice.getFile(), choice.getFormat(), 0, sheets, choice.getFile().length(), null,
                            report);
                } else {
                    long bytes = HtmlReport.write(report, colors, choice.getFile());
                    done = new Done(choice.getFile(), choice.getFormat(), 0, 0, bytes, null, report);
                }
            } catch (IOException | RuntimeException ex) {
                AppLog.warn("Bericht nicht geschrieben: " + ex);
                done = new Done(choice.getFile(), choice.getFormat(), 0, 0, 0, ex.getMessage() == null ? ex.toString()
                        : ex.getMessage(), report);
            }
            final Done fDone = done;
            SwingUtilities.invokeLater(() -> finished(fDone, choice.isOpen()));
        }, "oradev-bericht");
        t.setDaemon(true);
        t.start();
    }

    private void finished(Done done, boolean open) {
        last = done;
        if (done.getError() != null) {
            host.hint("Bericht nicht geschrieben: " + done.getError());
        } else {
            String size = done.getBytes() < 1024 ? done.getBytes() + " Bytes"
                    : ReportBuilder.count(Math.max(1, Math.round(done.getBytes() / 1024.0))) + " KB";
            host.status("Bericht gespeichert: " + done.getFile().getName() + " ("
                    + (done.getPages() > 0 ? count(done.getPages(), "Seite", "Seiten") + ", " : "")
                    + (done.getSheets() > 0 ? count(done.getSheets(), "Blatt", "Blätter") + ", " : "") + size + ")");
            if (open && openFiles) {
                openFile(done.getFile());
            }
        }
        if (doneListener != null) {
            doneListener.accept(done);
        }
    }

    private void openFile(File f) {
        if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported()
                || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                Desktop.getDesktop().open(f);
            } catch (IOException | RuntimeException ex) {
                SwingUtilities.invokeLater(() -> host.hint("Bericht gespeichert, aber nicht geöffnet: " + ex.getMessage()));
            }
        }, "oradev-bericht-oeffnen");
        t.setDaemon(true);
        t.start();
    }

    private static String count(int n, String one, String many) {
        return ReportBuilder.count(n) + " " + (n == 1 ? one : many);
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
