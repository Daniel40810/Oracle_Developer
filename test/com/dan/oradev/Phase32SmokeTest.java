package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.sheet.WorksheetManager;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.snip.SnippetView;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

import javax.swing.SwingUtilities;

/**
 * Phase 32: Der Schnipsel „GeoRaster einrichten“ in der neuen Gruppe „Raster“; das Hauptfenster merkt sich über einen
 * Neustart, welcher Reiter in den Randzonen vorn lag und welche Gruppe die Schnipsel-Ansicht zeigte. Nachtrag 32b: Daniels
 * Schnipsel „manage_user (Schema anlegen)“ in der Gruppe „Verwaltung“.
 */
public final class Phase32SmokeTest {

    private static int passed;
    private static int failed;

    private Phase32SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((ok ? "  ok    " : "  FEHLER ") + what);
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
        final File home = Files.createTempDirectory("oradev-test32").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testSnippet(home);
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
            } else {
                testRestart(home);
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

    // ------------------------------------------------------------------ Nachtrag 32b: manage_user

    /** Daniels Schnipsel, wörtlich (Tabulatoren und Leerzeichen wie geschickt), dazu das „/“. */
    static final String MANAGE_USER = "BEGIN\n"
            + "    -- Oracle21C\n"
            + "\t-- Servicename: \"PDBORCL\"\n"
            + "    -- ROLE: \"DB_CONNECT\"\n"
            + "\t-- Schema anlegen (Schemaname, Password)\n"
            + "\t\tmanage_user('', '');\n"
            + "END;\n"
            + "/\n";

    private static void testManageUser(final SnippetStore store) throws Exception {
        System.out.println("Nachtrag 32b: manage_user");
        Snippet mu = null;
        int inGroup = 0;
        for (Snippet s : store.list()) {
            if ("Verwaltung".equals(s.getCategory())) {
                inGroup++;
                if ("manage_user (Schema anlegen)".equals(s.getName())) {
                    mu = s;
                }
            }
        }
        check("Gruppe „Verwaltung“ mit „manage_user (Schema anlegen)“", mu != null && inGroup == 1
                && mu.getLanguage() == Snippet.Language.SQL && !mu.isOwn() && !mu.isInline());
        check("Text wörtlich wie geschickt, mit „/“ am Ende", mu != null && MANAGE_USER.equals(mu.getText()));
        List<SqlStatement> parts = SqlScriptSplitter.split(mu == null ? "" : mu.getText() + "SELECT 1 FROM dual;\n");
        check("Als Skript ein PL/SQL-Block, der am „/“ endet (eine Abfrage dahinter bleibt eigene Anweisung)",
                parts.size() == 2 && parts.get(0).getKind() == SqlStatement.Kind.PLSQL
                && parts.get(0).getText().contains("manage_user('', '');")
                && parts.get(1).getKind() == SqlStatement.Kind.QUERY);
        final List<String>[] groups = new List[1];
        final int[] shown = new int[1];
        ui(() -> {
            SnippetView v = new SnippetView(store);
            groups[0] = v.getGroups();
            v.setGroup("SQL – Verwaltung");
            shown[0] = v.getShownCount();
        });
        check("Gruppenauswahl: „SQL – Verwaltung“ als letzte SQL-Gruppe hinter „SQL – Dictionary“, zeigt einen Schnipsel",
                groups[0].indexOf("SQL – Verwaltung") == groups[0].indexOf("SQL – Dictionary") + 1
                && groups[0].indexOf("SQL – Verwaltung") + 1 == groups[0].indexOf("PowerShell – alle") && shown[0] == 1);
    }

    // ------------------------------------------------------------------ Schnipsel

    private static final String NAME = "GeoRaster einrichten (einschalten, Rastertabelle, RDT)";

    private static void testSnippet(File home) throws Exception {
        System.out.println("Raster-Schnipsel");
        SnippetStore store = new SnippetStore(new File(home, "keine-eigenen"));
        Snippet raster = null;
        int inGroup = 0;
        for (Snippet s : store.list()) {
            if ("Raster".equals(s.getCategory())) {
                inGroup++;
                if (NAME.equals(s.getName())) {
                    raster = s;
                }
            }
        }
        check("Gruppe „Raster“ mit dem Eintrag „" + NAME + "“", raster != null && inGroup == 1
                && raster.getLanguage() == Snippet.Language.SQL && !raster.isOwn() && !raster.isInline());
        String t = raster == null ? "" : raster.getText();
        check("1. Einschalten mit Prüfung davor (SDO_GEOR_ADMIN, einmal je Schema)",
                t.contains("SELECT SDO_GEOR_ADMIN.isGeoRasterEnabled FROM dual;")
                && t.contains("EXECUTE SDO_GEOR_ADMIN.enableGeoRaster;")
                && t.indexOf("isGeoRasterEnabled") < t.indexOf("enableGeoRaster;") && t.contains("CREATE TRIGGER"));
        check("2. Rastertabelle mit SDO_GEORASTER und Primärschlüssel", t.contains("CREATE TABLE rastertabelle (")
                && t.contains("raster  SDO_GEORASTER,") && t.contains("CONSTRAINT rastertabelle_pk PRIMARY KEY (id)"));
        check("3. Rasterdatentabelle OF SDO_RASTER mit Schlüssel und SecureFile-LOB",
                t.contains("CREATE TABLE rastertabelle_rdt OF SDO_RASTER (")
                && t.contains("PRIMARY KEY (rasterID, pyramidLevel, bandBlockNumber, rowBlockNumber, columnBlockNumber)")
                && t.contains("LOB (rasterBlock) STORE AS SECUREFILE (NOCACHE NOLOGGING);"));
        List<?> parts = SqlScriptSplitter.split(t);
        check("Als Skript vier Anweisungen: Prüfung, EXECUTE, zwei CREATE TABLE (" + parts.size() + ")", parts.size() == 4);
        final List<String>[] groups = new List[1];
        final int[] shown = new int[1];
        ui(() -> {
            SnippetView v = new SnippetView(store);
            groups[0] = v.getGroups();
            v.setGroup("SQL – Raster");
            shown[0] = v.getShownCount();
        });
        check("Gruppenauswahl: „SQL – Raster“ direkt hinter „SQL – Spatial“", groups[0].indexOf("SQL – Raster")
                == groups[0].indexOf("SQL – Spatial") + 1 && groups[0].contains("SQL – Raster"));
        check("Gruppe „SQL – Raster“ zeigt genau den einen Schnipsel", shown[0] == 1);
        testManageUser(store);
    }

    // ------------------------------------------------------------------ Neustart

    private static MainWindow open(File home, File sf, ProfileStore store) throws Exception {
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), new ConnectionManager(),
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1400, 900));
            w[0].show();
        });
        return w[0];
    }

    private static void close(MainWindow w) throws Exception {
        ui(() -> {
            w.shutdown();
            w.getFrame().dispose();
        });
    }

    private static String front(MainWindow w, DockZone zone) {
        DockView v = w.getDock().getSelectedView(zone);
        return v == null ? null : v.getId();
    }

    private static void testRestart(File home) throws Exception {
        System.out.println("Neustart");
        final File sf = new File(home, "mw32.properties");
        final ProfileStore store = new ProfileStore(new File(home, "mw32-conn.properties"));

        final MainWindow w1 = open(home, sf, store);
        final DockZone[] zone = new DockZone[1];
        ui(() -> {
            w1.getBefehle().finde("view.snippets").ausfuehren();
            zone[0] = w1.getDock().getZoneOf(MainWindow.VIEW_SNIPPETS);
            w1.getSnippetView().setGroup("SQL – Raster");
            w1.getDock().showView(WorksheetManager.VIEW_OUTPUT);
        });
        check("Vorher: Schnipsel offen und vorn in ihrer Zone (" + zone[0] + "), Gruppe „SQL – Raster“, Ausgabe vorn",
                MainWindow.VIEW_SNIPPETS.equals(front(w1, zone[0])) && w1.getSnippetView().getGroup().equals("SQL – Raster")
                && WorksheetManager.VIEW_OUTPUT.equals(front(w1, w1.getDock().getZoneOf(WorksheetManager.VIEW_OUTPUT))));
        close(w1);
        String saved = new String(Files.readAllBytes(sf.toPath()), "ISO-8859-1");
        check("Gespeichert: vorderer Reiter je Zone und Gruppe", saved.contains(DockPane.FRONT + zone[0].name() + "="
                + MainWindow.VIEW_SNIPPETS) && saved.contains("schnipsel.gruppe="));

        final MainWindow w2 = open(home, sf, store);
        final String[] got = new String[3];
        ui(() -> {
            got[0] = front(w2, zone[0]);
            got[1] = w2.getSnippetView().getGroup();
            got[2] = front(w2, w2.getDock().getZoneOf(WorksheetManager.VIEW_OUTPUT));
        });
        check("Nach dem Neustart: Schnipsel wieder vorn (" + got[0] + ")", MainWindow.VIEW_SNIPPETS.equals(got[0]));
        check("Nach dem Neustart: Gruppe „SQL – Raster“ gewählt (" + got[1] + ")", "SQL – Raster".equals(got[1]));
        check("Nach dem Neustart: Ausgabe statt Ergebnis vorn (" + got[2] + ")", WorksheetManager.VIEW_OUTPUT.equals(got[2]));
        ui(() -> {
            w2.getDock().showView(MainWindow.VIEW_CONNECTIONS);
            w2.getSnippetView().setGroup(SnippetView.ALL);
        });
        close(w2);

        final MainWindow w3 = open(home, sf, store);
        ui(() -> {
            got[0] = front(w3, w3.getDock().getZoneOf(MainWindow.VIEW_CONNECTIONS));
            got[1] = w3.getSnippetView().getGroup();
        });
        check("Wieder umgestellt: Verbindungen vorn, „Alle Schnipsel“", MainWindow.VIEW_CONNECTIONS.equals(got[0])
                && SnippetView.ALL.equals(got[1]));
        close(w3);

        // unbekannte Gruppe (etwa nach Umbenennen): zurück auf alle
        Settings s = new Settings(sf);
        s.put("schnipsel.gruppe", "SQL – gibt es nicht");
        s.save();
        final MainWindow w4 = open(home, sf, store);
        ui(() -> got[1] = w4.getSnippetView().getGroup());
        check("Unbekannte Gruppe in den Einstellungen: „Alle Schnipsel“", SnippetView.ALL.equals(got[1]));
        close(w4);
    }
}
