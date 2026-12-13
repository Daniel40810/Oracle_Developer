package com.dan.oradev;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.info.ClaudeInfo;
import com.dan.oradev.info.ClaudeInfoDialog;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoPdf;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSource;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 30, die Claude-Info: Lesen mit einem Stellvertreter
 * ({@link FakeInfoSource}), Hinweise für Claude, Kapitel und Inhalte,
 * Markdown (verlustfrei, UTF-8) und PDF (nichts gekürzt, Zeilen über Seiten),
 * Optionen Bodies und Beispielzeilen, fremdes Schema, Abbruch, der Dialog und
 * das Hauptfenster mit Menü und Befehl. Gegen die echte Datenbank prüft
 * {@link Phase30Check}.
 */
public final class Phase30SmokeTest {

    private static int passed;
    private static int failed;

    private Phase30SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    private interface Cond {
        boolean ok();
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

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            ui(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(15);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test30").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testParts();
            testReadOwn();
            testGeoRaster();
            testDdlFallback();
            testWriters(home);
            testLossless(home);
            testOptions();
            testForeign();
            testHints30b();
            testCancel();
            testDialog(home);
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
            } else {
                testMainWindow(home);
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

    // ------------------------------------------------------------------ Hilfen

    private static InfoOptions own() {
        return new InfoOptions("DEMO", true).setProject("Haithabu")
                .setTask("3D-Rekonstruktion der Wikingersiedlung am Haddebyer Noor.").setProfileName("DB02")
                .setConnection("localhost:1521/PDBORCL");
    }

    private static InfoDoc compose(InfoReader.Data d, InfoOptions o) {
        InfoDoc doc = InfoComposer.compose(d, o, -1);
        return InfoComposer.compose(d, o, InfoMarkdown.tokens(InfoMarkdown.render(doc)));
    }

    private static List<String> hints(InfoDoc doc) {
        boolean in = false;
        for (InfoDoc.Node n : doc.getNodes()) {
            if (n instanceof InfoDoc.Heading) {
                in = InfoComposer.HINTS.equals(((InfoDoc.Heading) n).getText());
            } else if (in && n instanceof InfoDoc.Bullets) {
                return ((InfoDoc.Bullets) n).getItems();
            }
        }
        return Collections.emptyList();
    }

    private static boolean hint(List<String> hints, String part) {
        for (String h : hints) {
            if (h.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static String squeeze(String s) {
        return s.replaceAll("\\s+", "");
    }

    private static boolean anyExecuted(FakeInfoSource s, String part) {
        for (String q : s.executed) {
            if (q.contains(part)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ Bausteine

    private static void testParts() {
        System.out.println("Bausteine");
        check("Marke einer Abfrage", "CI:env".equals(InfoSource.tag("/* CI:env */ SELECT 1 FROM dual"))
                && InfoSource.tag("SELECT 1 FROM dual") == null);
        check("Abbruch erkannt (ORA-01013)", InfoSource.isCancel(new SQLException("ORA-01013: x", "72000", 1013))
                && !InfoSource.isCancel(new SQLException("ORA-00942: x", "42000", 942)));
        InfoReader.Counts c = new InfoReader.Counts(10, 80, 2, 20, 15, 60, 300, 1200);
        long base = c.estimateTokens(false, false);
        check("Schätzung wächst mit Bodies und Beispielzeilen", base > 2500 && c.estimateTokens(true, false) > base
                && c.estimateTokens(false, true) > base && base % 100 == 0);
        String e = ClaudeInfoDialog.estimateText(c, false, false);
        check("Schätzung als Text: Tokens, Tabellen, Spalten, Quelltext", e.startsWith("Umfang: ca. ")
                && e.contains("10 Tabellen, 80 Spalten, 2 Views, Quelltext 300 Zeilen (+ 1.200 in Bodies)"));
        check("Ohne Zählung: Umfang unbekannt", ClaudeInfoDialog.estimateText(null, true, true).contains("unbekannt"));
        check("Tokens grob aus der Länge (3,5 Zeichen je Token)", InfoMarkdown.tokens(new String(new char[35000])) == 10000);
    }

    // ------------------------------------------------------------------ eigenes Schema

    private static void testReadOwn() throws Exception {
        System.out.println("Eigenes Schema lesen");
        FakeInfoSource s = new FakeInfoSource();
        final List<String> steps = new ArrayList<String>();
        InfoReader.Data d = InfoReader.read(s, own(), steps::add, () -> false);
        check("Fortschritt in Schritten, DDL als Ganzes", steps.contains("Umgebung") && steps.contains("Rechte")
                && steps.contains("DDL der 4 Tabellen") && steps.contains("DDL der 3 Indizes"));
        check("Nur gelesen: jede Abfrage beginnt mit ihrer Marke und SELECT", allSelect(s));
        check("DDL im Massenabruf: Tabellen und Indizes je ein Block, Einstellungen nur am Griff, Sitzung unberührt",
                s.calls.isEmpty() && s.clobCalls.size() == 2 && s.clobCalls.get(0).startsWith("/* CI:ddlbulk:TABLE */")
                && s.clobCalls.get(0).contains("DBMS_METADATA.SET_TRANSFORM_PARAM(th, 'SEGMENT_ATTRIBUTES', FALSE)")
                && s.clobCalls.get(0).contains("'IN (''HAFEN'',''LEUCHTTURM'',''LOGBUCH'',''PROTOKOLL'')'")
                && s.clobCalls.get(0).contains("DBMS_METADATA.FETCH_DDL(h)") && s.clobCalls.get(0).contains("? := r;")
                && s.clobCalls.get(1).startsWith("/* CI:ddlbulk:INDEX */") && s.clobCalls.get(1).contains("''HAFEN_ORT_SX''")
                && !s.clobCalls.get(1).contains("''PK_HAFEN''") && !s.clobCalls.get(1).contains("CONSTRAINTS")
                && d.getDdlNote().startsWith("Massenabruf"));
        check("Eigenes Schema über USER_-Sichten (schnell), keine ALL_-Sicht mit Besitzer für Tabellen und Indizes",
                anyExecuted(s, "FROM user_tables t") && anyExecuted(s, "FROM user_tab_cols c")
                && anyExecuted(s, "FROM user_constraints c") && anyExecuted(s, "FROM user_indexes i")
                && anyExecuted(s, "FROM user_lobs") && anyExecuted(s, "NOT EXISTS (SELECT 1 FROM user_mviews v WHERE v.mview_name")
                && !anyExecuted(s, "all_tables") && !anyExecuted(s, "all_tab_cols") && !anyExecuted(s, "all_indexes"));
        check("Directories ohne Unterabfrage auf ALL_TAB_PRIVS", !anyExecuted(s, "all_tab_privs")
                && anyExecuted(s, "/* CI:dirs */ SELECT directory_name, directory_path FROM all_directories"));
        check("Keine Daten gelesen: keine Beispielzeilen, kein FROM \"DEMO\".…", !s.ran("CI:sample:HAFEN")
                && !anyExecuted(s, "FROM \"DEMO\"."));
        check("Bodies nicht gelesen (Quelltext nur PACKAGE, TYPE, TRIGGER)", anyExecuted(s, "/* CI:source */")
                && !anyExecuted(s, "'PACKAGE BODY'"));
        check("V$PARAMETER gescheitert → MAX_STRING_SIZE per CAST geprüft", s.ran("CI:param") && s.ran("CI:maxstring"));
        check("Zwölf Sichten auf Lesbarkeit geprüft", count(s, "CI:probe:") == 12);
        check("DDL: vier Tabellen, ein Index ohne Constraint (Text- und Spatial-Index mit)",
                d.getTableDdl().size() == 4 && d.getIndexDdl().keySet().equals(new java.util.HashSet<String>(
                        Arrays.asList("HAFEN_ORT_SX", "LEUCHTTURM_HAFEN_ID_IX", "LEUCHTTURM_TX"))));

        InfoDoc doc = compose(d, own());
        List<String> h1 = doc.headings(1);
        check("Kapitel in Reihenfolge, ohne Beispielzeilen", h1.equals(Arrays.asList(InfoComposer.CH_TASK,
                InfoComposer.CH_BRIEF, InfoComposer.CH_ENV, InfoComposer.CH_RIGHTS, InfoComposer.CH_OBJECTS,
                InfoComposer.CH_TABLES, InfoComposer.CH_RELATIONS, InfoComposer.CH_CODE, InfoComposer.CH_SPATIAL,
                InfoComposer.CH_TEXT, InfoComposer.CH_DDL)));
        check("Tabellen als Abschnitte, ohne DR$-Hilfstabelle", doc.headings(2).containsAll(Arrays.asList("HAFEN",
                "LEUCHTTURM", "LOGBUCH", "PROTOKOLL")) && !doc.headings(2).contains("DR$LEUCHTTURM_TX$I"));

        List<String> hs = hints(doc);
        check("Hinweis: fehlende Rechte mit ORA-01031", hint(hs, "es fehlen CREATE VIEW, CREATE MATERIALIZED VIEW,"
                + " CREATE SYNONYM, CREATE JOB") && hint(hs, "ORA-01031"));
        check("Hinweis: DBA_- und V$-Sichten nicht lesbar", hint(hs, "DBA_-Sichten nicht lesbar (DBA_OBJECTS")
                && hint(hs, "V$-Sichten nicht lesbar (V$SESSION"));
        check("Hinweis: Quota und Längensemantik", hint(hs, "Quota auf USERS: unbegrenzt")
                && hint(hs, "Längensemantik BYTE: VARCHAR2(50) fasst 50 Bytes")
                && hint(hs, "Im Schema: 3 Textspalten mit CHAR, 2 mit BYTE"));
        check("Hinweis: MAX_STRING_SIZE erkannt und Oracle-Version", hint(hs, "MAX_STRING_SIZE = STANDARD")
                && hint(hs, "Oracle 21: kein BOOLEAN als Spaltentyp"));
        check("Hinweis: Autoinkrement über Sequence + Trigger, keine Identity", hint(hs,
                "Autoinkrement über Sequence + Trigger bei 3 Tabellen (z. B. HAFEN.ID aus HAFEN_SEQ über HAFEN_BI)")
                && hint(hs, "keine Identity-Spalten"));
        check("Hinweis: Namensmuster PK, FK, Sequenzen, Trigger", hint(hs, "Primärschlüssel PK_<TABELLE> (3 von 3)")
                && hint(hs, "Fremdschlüssel FK_<TABELLE>_<ELTERN> (2 von 2)") && hint(hs, "Sequenzen <TABELLE>_SEQ (3 von 3)")
                && hint(hs, "Trigger <TABELLE>_BI (3 von 3)"));
        check("Hinweis: Fremdschlüssel ohne Index, Tabelle ohne PK, ungültiges Objekt",
                hint(hs, "Fremdschlüssel ohne Index auf der Kindspalte: LOGBUCH(LEUCHTTURM_ID)")
                && hint(hs, "Tabellen ohne Primärschlüssel: PROTOKOLL") && hint(hs, "Ungültige Objekte: PKG_HAFEN"));
        check("Hinweis: Spatial mit SRID-Namen, Spalte ohne räumlichen Index",
                hint(hs, "SRID 8307 (Longitude / Latitude (WGS 84)) in 2 Spalten; Toleranz 0.05")
                && hint(hs, "ohne räumlichen Index") && hint(hs, "LEUCHTTURM.LAGE"));
        check("Hinweis: Oracle Text mit CTX_DDL (Rolle CTXAPP)", hint(hs, "Oracle Text: 1 Text-Index (CONTEXT 1)")
                && hint(hs, "CTX_DDL aufrufbar (Rolle CTXAPP)"));
        check("Hinweis: gemeinsame Spalten, Kommentare, Statistik, keine Daten", hint(hs, "ERSTELLT_AM (3 von 4)")
                && hint(hs, "Kommentare: 2 von 4 Tabellen") && hint(hs, "Statistik: fehlt bei 1 Tabelle, veraltet bei 1 Tabelle")
                && hint(hs, "Aus den Tabellen wurde nichts gelesen"));
        check("Kein Sammelhinweis „Nicht lesbar“ (nur V$PARAMETER fehlte)", !hint(hs, "Nicht lesbar:"));

        String md = InfoMarkdown.render(doc);
        check("Steckbrief: Schema, Verbindung ohne Passwort, Version, Umfang", md.contains(
                "- **Schema:** DEMO (eigenes Schema der Anmeldung)") && md.contains("Profil „DB02“ · localhost:1521/PDBORCL")
                && md.contains("Oracle Database 21c Enterprise Edition · 21.3.0.0.0") && md.contains("Tokens (Markdown)"));
        check("Auftrag oben mit Projekt und Ziel", md.indexOf("## Auftrag") < md.indexOf("## 1 Steckbrief")
                && md.contains("- **Projekt:** Haithabu") && md.contains("Wikingersiedlung am Haddebyer Noor"));
        check("Spaltentypen wie in DDL", md.contains("| NAME | VARCHAR2(80 CHAR) | nein |")
                && md.contains("| ID | NUMBER(10) | nein |") && md.contains("MDSYS.SDO_GEOMETRY")
                && md.contains("CLOB · SecureFile") && md.contains("VARCHAR2(4000 BYTE)") && md.contains("TIMESTAMP(6)"));
        check("Vorgaben, Check, ON DELETE CASCADE; systemerzeugtes NOT NULL weggelassen", md.contains("| SYSDATE |")
                && md.contains("baujahr BETWEEN 1500 AND 2100") && md.contains("HAFEN(ID), ON DELETE CASCADE")
                && !md.contains("SYS_C0012345"));
        check("Indizes mit Art und PARAMETERS, Hilfsindex ausgeblendet", md.contains(
                "| HAFEN_ORT_SX | Domain MDSYS.SPATIAL_INDEX_V2 | ORT | PARAMETERS ('layer_gtype=POINT') |")
                && md.contains("| PK_HAFEN | eindeutig | ID | für PK_HAFEN |") && !md.contains("DR$LEUCHTTURM_TX$X"));
        check("Zeile je Tabelle: Statistik, Größe (Tabelle + LOB), Autoinkrement", md.contains(
                "Zeilen: 14 (Statistik 2026-12-12 18:00) · Größe: 0,38 MB · Autoinkrement: ID aus LEUCHTTURM_SEQ über"
                + " Trigger LEUCHTTURM_BI") && md.contains("Zeilen: 1200 (Statistik 2026-11-01 08:00, veraltet)")
                && md.contains("Zeilen: unbekannt (keine Statistik)"));
        check("Beziehungen mit Index auf der Kindspalte", md.contains(
                "| LOGBUCH(LEUCHTTURM_ID) | LEUCHTTURM(ID) | FK_LOGBUCH_LEUCHTTURM | NO ACTION | nein |")
                && md.contains("| LEUCHTTURM(HAFEN_ID) | HAFEN(ID) | FK_LEUCHTTURM_HAFEN | CASCADE | ja |"));
        check("Auskommentiertes NEXTVAL zählt nicht", !md.contains("ALT_SEQ") && md.contains(
                "| LOGBUCH_SEQ | 1201 | 1 | NOCACHE | 1 … Standard | nein | LOGBUCH.ID (Trigger LOGBUCH_BI) |"));
        check("View mit Spalten und CREATE OR REPLACE", md.contains("Spalten: LEUCHTTURM VARCHAR2(80 CHAR), HAFEN")
                && md.contains("CREATE OR REPLACE VIEW V_LEUCHTTURM_HAFEN AS\nSELECT l.name AS leuchtturm"));
        check("Package-Spezifikation ganz, Body nur Zeilenzahl", md.contains("CREATE OR REPLACE PACKAGE pkg_hafen AS")
                && md.contains("Body: 40 Zeilen (nicht enthalten).") && !md.contains("PACKAGE BODY pkg_hafen"));
        check("Kopfzeile der Funktion aus ALL_ARGUMENTS", md.contains("FUNCTION F_ENTFERNUNG(P_VON IN MDSYS.SDO_GEOMETRY,"
                + " P_NACH IN MDSYS.SDO_GEOMETRY, P_EINHEIT IN VARCHAR2 DEFAULT …) RETURN NUMBER;"));
        check("Trigger mit CREATE OR REPLACE und WHEN", md.contains("CREATE OR REPLACE TRIGGER logbuch_bi")
                && md.contains("WHEN NEW.ID IS NULL"));
        check("Rechte: Kann-Liste mit Herkunft, Pakete, lesbare Sichten", md.contains("| CREATE TYPE | ja | über Rolle |")
                && md.contains("| CREATE VIEW | nein |  |") && md.contains("| CTXSYS.CTX_DDL | ja |")
                && md.contains("| DBA_TABLES | nein (ORA-00942) |") && md.contains("| MDSYS.CS_SRS | ja |"));
        check("Directory mit Windows-Pfad roh, Rechte aus USER_TAB_PRIVS_RECD", md.contains(
                "| CTX_DEMO_DIR | C:\\OracleDaten\\CTX_DEMO | READ |") && md.contains("| DATA_PUMP_DIR | C:\\app\\admin\\dpdump |  |")
                && md.contains("Rechte über Rollen oder PUBLIC stehen hier nicht"));
        check("Spatial: Dimensionen mit führender Null, Koordinatensystem", md.contains(
                "| HAFEN | ORT | 8307 | Longitude / Latitude (WGS 84) | X -180 … 180; Y -90 … 90 | 0.05 |"
                + " HAFEN_ORT_SX (layer_gtype=POINT) |"));
        check("Oracle Text: Index, Bausteine, Attribute, Präferenz, Stoppliste", md.contains(
                "| LEUCHTTURM_TX | CONTEXT | LEUCHTTURM.BESCHREIBUNG | INDEXED | 14 | ON COMMIT |")
                && md.contains("DATASTORE: DIRECT_DATASTORE · LEXER: BASIC_LEXER") && md.contains("| KUESTE_LEXER |")
                && md.contains("| KUESTE_STOP | BASIC | 12 |"));
        check("Kompilierfehler mit Zeile", md.contains("| PKG_HAFEN (PACKAGE BODY) | 12:5 | ERROR | PLS-00201"));
        check("DDL-Anhang: Tabelle, Index, Kommentare, Sequenzen", md.contains("CREATE TABLE \"HAFEN\"")
                && md.contains("CREATE INDEX \"LEUCHTTURM_HAFEN_ID_IX\"")
                && md.contains("COMMENT ON COLUMN HAFEN.ORT IS 'Lage → WGS84 | Punkt';")
                && md.contains("CREATE SEQUENCE LOGBUCH_SEQ START WITH 1201 INCREMENT BY 1 NOCACHE;"));
        check("Langer Kommentar vollständig (Tabelle und DDL)", count(md, FakeInfoSource.LONG_COMMENT) == 2);

        // Nachbesserung nach dem ersten Prüflauf (DB02)
        check("Spatial-Metadaten: USER_-Sicht (zeigt auch verwaiste Einträge), äußerer Join, Reihenfolge erhalten",
                anyExecuted(s, "FROM user_sdo_geom_metadata m, TABLE(m.diminfo) (+) d")
                && anyExecuted(s, "ORDER BY table_name, column_name, rn"));
        check("Verwaister Eintrag ohne Tabelle und ohne Dimensionen: Zeile, Vermerk, Warnung", md.contains(
                "| GEORASTER_TABLE | GEORASTER.SPATIALEXTENT | NULL |  | (keine) |  | Tabelle fehlt |")
                && md.contains("Ohne Tabelle (nur noch in USER_SDO_GEOM_METADATA): GEORASTER_TABLE.GEORASTER.SPATIALEXTENT")
                && hint(hs, "Einträge in USER_SDO_GEOM_METADATA ohne Tabelle: GEORASTER_TABLE.GEORASTER.SPATIALEXTENT")
                && hint(hs, "ORA-13223"));
        check("Verwaister Eintrag zählt nicht bei SRID und Toleranz", hint(hs, "SRID 8307 (Longitude / Latitude (WGS 84))"
                + " in 2 Spalten; Toleranz 0.05.") && !hint(hs, "SRID NULL"));
        check("Hilfssequenz eines räumlichen Index ausgeblendet (Liste und DDL), mit Vermerk", !md.contains("MDRS_1550F$")
                && md.contains("Ausgeblendet: 1 Hilfssequenz räumlicher Indizes (MDRS_…$)"));
        check("LOB-Segment mit Tabelle und Spalte benannt", md.contains(
                "| SYS_LOB0000075321C00006$$ (LOB von LEUCHTTURM.BESCHREIBUNG) | 0,25 MB |"));
        check("Dauer je Abfrage gemessen, Massenabruf eingeschlossen", d.getTimings().containsKey("CI:columns")
                && d.getTimings().containsKey("CI:ddlbulk:TABLE") && d.getTimings().containsKey("CI:ddlbulk:INDEX")
                && d.getTimings().size() >= 50);
        check("Anhang nennt den Weg der DDL", md.contains("> Gelesen: Massenabruf (DBMS_METADATA.OPEN/FETCH_DDL)."));
    }

    /** Scheitert der Massenabruf, liest der Leser die DDL einzeln (mit Sitzungs-Einstellung und Rückstellung). */
    private static void testDdlFallback() throws Exception {
        System.out.println("DDL einzeln als Rückfall");
        FakeInfoSource s = new FakeInfoSource();
        s.bulkFails = true;
        InfoReader.Data d = InfoReader.read(s, own(), null, null);
        String md = InfoMarkdown.render(compose(d, own()));
        check("Massenabruf gescheitert → GET_DDL je Tabelle und Index", s.clobCalls.size() == 1
                && count(s, "CI:ddl:TABLE:") == 4 && count(s, "CI:ddl:INDEX:") == 3 && d.getTableDdl().size() == 4
                && d.getDdlNote().startsWith("einzeln mit GET_DDL (Massenabruf TABLE scheiterte: ORA-06550"));
        check("Rückfall stellt DBMS_METADATA ein und danach zurück", s.calls.size() == 2
                && s.calls.get(0).contains("CI:ddlset") && s.calls.get(0).contains("'STORAGE', FALSE")
                && s.calls.get(1).contains("CI:ddlreset") && s.calls.get(1).contains("'DEFAULT', TRUE"));
        check("DDL trotzdem vollständig, Weg im Anhang genannt", md.contains("CREATE TABLE \"PROTOKOLL\"")
                && md.contains("CREATE INDEX \"LEUCHTTURM_HAFEN_ID_IX\"") && md.contains("> Gelesen: einzeln mit GET_DDL"));
    }

    /** GeoRaster-Tabelle und ihr DML-Trigger, wie GeoRaster sie anlegt. */
    private static void testGeoRaster() throws Exception {
        System.out.println("GeoRaster");
        FakeInfoSource s = new FakeInfoSource();
        s.on("CI:georaster", new String[] {"LEUCHTTURM", "BILD", "LEUCHTTURM_RDT", "7"},
                new String[] {"LEUCHTTURM_RDT", "X", "HAFEN", "1"});
        s.on("CI:triggers", new String[] {"GRDMLTR_87203_2", "HAFEN", "TABLE", "AFTER EACH ROW", "INSERT OR UPDATE OR DELETE",
            "ENABLED", null});
        InfoReader.Data d = InfoReader.read(s, own(), null, null);
        String md = InfoMarkdown.render(compose(d, own()));
        check("GeoRaster-Spalte und Rasterdatentabelle in der Zeile der Tabelle",
                md.contains("GeoRaster: BILD (7 Raster, Rasterdatentabelle LEUCHTTURM_RDT)")
                && md.contains("Rasterdatentabelle von LEUCHTTURM_RDT.X (von GeoRaster gefüllt)"));
        check("DML-Trigger von GeoRaster gekennzeichnet", md.contains("von GeoRaster angelegt, nicht selbst ändern")
                && md.contains("von GeoRaster angelegt (DML-Trigger der Rastertabelle)"));
    }

    private static boolean allSelect(FakeInfoSource s) {
        for (String q : s.executed) {
            String t = InfoSource.tag(q);
            String rest = t == null ? q : q.substring(q.indexOf("*/") + 2).trim();
            if (t == null || !rest.startsWith("SELECT")) {
                return false;
            }
        }
        return !s.executed.isEmpty();
    }

    private static int count(FakeInfoSource s, String tagPrefix) {
        int n = 0;
        for (String q : s.executed) {
            String t = InfoSource.tag(q);
            if (t != null && t.startsWith(tagPrefix)) {
                n++;
            }
        }
        return n;
    }

    private static int count(String text, String part) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(part, i)) >= 0) {
            n++;
            i += part.length();
        }
        return n;
    }

    // ------------------------------------------------------------------ Schreiber

    private static void testWriters(File home) throws Exception {
        System.out.println("Markdown und PDF");
        FakeInfoSource s = new FakeInfoSource();
        InfoReader.Data d = InfoReader.read(s, own(), null, null);
        InfoDoc doc = compose(d, own());
        File md = new File(home, "Claude-Info DEMO.md");
        File pdf = new File(home, "Claude-Info DEMO.pdf");
        long bytes = InfoMarkdown.write(doc, md);
        InfoPdf.Result r = InfoPdf.write(doc, PrintColors.of(new Color(0x1E5A7A)), pdf);
        byte[] mb = Files.readAllBytes(md.toPath());
        String text = new String(mb, StandardCharsets.UTF_8);
        check("Markdown: UTF-8 ohne BOM, Titel, Länge stimmt", bytes == mb.length && mb[0] == '#'
                && text.startsWith("# Claude-Info DEMO\n") && text.contains("Lage → WGS84 \\| Punkt"));
        check("Markdown: Zahlen rechtsbündig, Zelle mit | maskiert", text.contains("|---|---:|---:|---|---|")
                && text.contains("Leuchttürme \\| Feuer an der Küste"));
        check("Markdown: Code in Zäunen mit Sprache", text.contains("```sql\nCREATE OR REPLACE PACKAGE pkg_hafen AS"));
        check("Markdown: Warnungen markiert", text.contains("- ⚠ Rechte: es fehlen") && text.contains("- ✓ Quota auf USERS"));
        check("Keine Zwischendateien übrig", !new File(home, md.getName() + ".tmp").exists()
                && !new File(home, pdf.getName() + ".tmp").exists());

        PdfProbe p = new PdfProbe(Files.readAllBytes(pdf.toPath()));
        check("PDF gültig (Kopf, Querverweise, Ende)", p.problem == null);
        check("PDF: Seiten wie gemeldet, A4 hoch", p.pageCount() == r.getPages() && r.getPages() >= 6 && !p.landscape());
        check("PDF: Lesezeichen für Kapitel, Abschnitte und Objekte", p.outlineCount() >= 30);
        String all = p.allText();
        check("PDF: Kopf, Fuß „Seite x von y“", all.contains("Claude-Info DEMO") && all.contains("Seite 1 von "
                + r.getPages()) && all.contains("Seite " + r.getPages() + " von " + r.getPages()));
        check("PDF: Pfeil als ->, | bleibt", all.contains("Lage -> WGS84 | Punkt"));
        String sq = squeeze(all);
        check("PDF: langer Kommentar vollständig umbrochen", sq.contains(squeeze(FakeInfoSource.LONG_COMMENT)));
        boolean names = true;
        for (String n : new String[] {"HAFEN_ORT_SX", "LEUCHTTURM_HAFEN_ID_IX", "FK_LOGBUCH_LEUCHTTURM", "KUESTE_STOP",
            "F_ENTFERNUNG", "V_LEUCHTTURM_HAFEN", "CK_LEUCHTTURM_BAUJAHR", "ERSTELLT_AM", "CTX_DEMO_DIR"}) {
            names &= sq.contains(n);
        }
        check("PDF: alle Namen vorhanden", names);
    }

    /** Was nicht in eine Zeile oder Seite passt, läuft weiter – nichts wird gekürzt. */
    private static void testLossless(File home) throws Exception {
        System.out.println("Verlustfrei im PDF");
        InfoDoc doc = new InfoDoc("Claude-Info TEST", "Prüfung", System.currentTimeMillis());
        StringBuilder cell = new StringBuilder();
        for (int i = 1; i <= 300; i++) {
            cell.append("Zeile-").append(String.format("%03d", i)).append('\n');
        }
        StringBuilder code = new StringBuilder("SELECT ");
        for (int i = 0; i < 40; i++) {
            code.append("spalte_").append(i).append(", ");
        }
        code.append("ende FROM tabelle;");
        doc.h1("Lange Inhalte");
        doc.table(Arrays.asList("Name", "Inhalt"), Collections.singletonList(new String[] {"lang", cell.toString()}), null);
        doc.code("sql", code.toString());
        StringBuilder wide = new StringBuilder();
        String[] head = new String[12];
        String[] row = new String[12];
        for (int i = 0; i < 12; i++) {
            head[i] = "SPALTE_MIT_LANGEM_NAMEN_" + i;
            row[i] = "Wert_" + i + "_xxxxxxxxxxxxxxxxxxxxxxxx";
        }
        doc.table(Arrays.asList(head), Collections.singletonList(row), null);
        File pdf = new File(home, "lang.pdf");
        InfoPdf.Result r = InfoPdf.write(doc, PrintColors.of(null), pdf);
        PdfProbe p = new PdfProbe(Files.readAllBytes(pdf.toPath()));
        String sq = squeeze(p.allText());
        boolean all = true;
        for (int i = 1; i <= 300; i++) {
            all &= sq.contains("Zeile-" + String.format("%03d", i));
        }
        check("Zelle mit 300 Zeilen läuft über Seiten, alle Zeilen da", r.getPages() >= 2 && all && p.problem == null);
        check("Lange Codezeile umbrochen mit », Inhalt vollständig", p.allText().contains("»")
                && sq.replace("»", "").contains(squeeze(code.toString())));
        boolean cols = true;
        for (int i = 0; i < 12; i++) {
            cols &= sq.contains("SPALTE_MIT_LANGEM_NAMEN_" + i) && sq.contains("Wert_" + i + "_xxxxxxxxxxxxxxxxxxxxxxxx");
        }
        check("Zwölf breite Spalten ohne Spaltengruppen und ohne Kürzen", cols && !p.allText().contains("…"));
    }

    // ------------------------------------------------------------------ Optionen

    private static void testOptions() throws Exception {
        System.out.println("Bodies und Beispielzeilen");
        FakeInfoSource s = new FakeInfoSource();
        InfoOptions o = own().setBodies(true).setSamples(true);
        InfoReader.Data d = InfoReader.read(s, o, null, null);
        String md = InfoMarkdown.render(compose(d, o));
        check("Bodies: Quelltext mit PACKAGE BODY, PROCEDURE, FUNCTION gelesen", anyExecuted(s, "'PACKAGE BODY'")
                && anyExecuted(s, "'FUNCTION'"));
        check("Bodies: Package-Body und Funktion ganz im Text", md.contains("CREATE OR REPLACE PACKAGE BODY pkg_hafen AS")
                && md.contains("CREATE OR REPLACE FUNCTION f_entfernung(p_von IN SDO_GEOMETRY,")
                && !md.contains("(nicht enthalten)"));
        check("Beispielzeilen je Tabelle gelesen", s.ran("CI:sample:HAFEN") && s.ran("CI:sample:LEUCHTTURM")
                && s.ran("CI:sample:PROTOKOLL"));
        String hafen = sql(s, "CI:sample:HAFEN");
        String lt = sql(s, "CI:sample:LEUCHTTURM");
        check("Beispiel-SQL: gekürzt, Geometrie als Kurzform, CLOB über DBMS_LOB, höchstens 3 Zeilen",
                hafen.contains("SUBSTR(t.\"NAME\", 1, 200)") && hafen.contains("t.\"ORT\".sdo_gtype")
                && hafen.contains("FROM \"DEMO\".\"HAFEN\" t WHERE ROWNUM <= 3")
                && lt.contains("DBMS_LOB.SUBSTR(t.\"BESCHREIBUNG\", 200, 1)")
                && lt.contains("TO_CHAR(t.\"BAUJAHR\", 'TM9'"));
        check("Kapitel 10 gestürzt: eine Zeile je Spalte, gekürzte Werte markiert", md.contains("## 10 Beispielzeilen")
                && md.contains("| Spalte | Zeile 1 | Zeile 2 |") && md.contains("| NAME | Niendorf | Travemünde |")
                && md.contains("…[gekürzt]") && md.contains("| ORT | SDO_GEOMETRY(2001, 8307) |"));
        check("Steckbrief und Hinweis nennen die Beispielzeilen", md.contains("Beispielzeilen, je Tabelle bis zu 3")
                && !md.contains("Aus den Tabellen wurde nichts gelesen"));
    }

    private static String sql(FakeInfoSource s, String tag) {
        for (String q : s.executed) {
            if (tag.equals(InfoSource.tag(q))) {
                return q;
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ fremdes Schema

    private static void testForeign() throws Exception {
        System.out.println("Fremdes Schema");
        FakeInfoSource s = new FakeInfoSource();
        for (String t : new String[] {"CI:user_f", "CI:sysprivs_f", "CI:roles_f", "CI:quotas_f", "CI:segments_f"}) {
            s.fail(t, 942, "ORA-00942: table or view does not exist");
        }
        s.on("CI:user_all", new String[] {"DEMO", null, null, "2026-08-01", null});
        s.ddlFails = true;
        InfoOptions o = new InfoOptions("DEMO", false).setProfileName("Leser");
        InfoReader.Data d = InfoReader.read(s, o, null, null);
        InfoDoc doc = compose(d, o);
        String md = InfoMarkdown.render(doc);
        check("Über ALL_/DBA_-Sichten, ohne USER_-Rechte und ohne Sichtprüfung", s.ran("CI:sysprivs_f")
                && s.ran("CI:user_all") && !s.ran("CI:sessprivs") && !s.ran("CI:quotas") && count(s, "CI:probe:") == 0);
        check("Text-Sichten mit Besitzer statt CTX_USER_", anyExecuted(s, "FROM ctx_indexes WHERE idx_owner = 'DEMO'")
                && !anyExecuted(s, "ctx_user_indexes"));
        check("Spatial-Metadaten eines fremden Schemas über ALL_SDO_GEOM_METADATA mit Besitzer",
                anyExecuted(s, "FROM all_sdo_geom_metadata m, TABLE(m.diminfo) (+) d\n   WHERE m.owner = 'DEMO'")
                && !anyExecuted(s, "user_sdo_geom_metadata"));
        check("DDL: Massenabruf liefert nichts – Hinweis auf SELECT_CATALOG_ROLE, Sitzung unberührt",
                count(s, "CI:ddl:") == 0 && s.calls.isEmpty() && s.clobCalls.size() == 1 && d.getDdlProblem() != null
                && d.getDdlProblem().contains("DBMS_METADATA lieferte nichts")
                && d.getDdlProblem().contains("SELECT_CATALOG_ROLE"));
        check("Fremdes Schema über ALL_-Sichten mit Besitzer", anyExecuted(s, "FROM all_tables t")
                && anyExecuted(s, "t.owner = 'DEMO'") && anyExecuted(s, "FROM all_constraints c")
                && !anyExecuted(s, "user_tables"));
        check("Vermerke statt Abbruch", md.contains("(fremdes Schema, gelesen als DEMO)")
                && md.contains("Systemrechte nicht lesbar: ORA-00942") && md.contains("Fremdes Schema: Systemrechte")
                && md.contains("DDL nicht lesbar"));
        List<String> hs = hints(doc);
        check("Sammelhinweis nennt das nicht Lesbare", hint(hs, "Nicht lesbar: Segmente (ORA-00942)")
                && hint(hs, "Systemrechte (DBA_SYS_PRIVS) (ORA-00942)") && hint(hs, "DDL"));
        check("Keine Hinweise zu Rechten des Angemeldeten", !hint(hs, "es fehlen") && !hint(hs, "DBA_-Sichten"));
    }

    // ------------------------------------------------------------------ Abbruch

    // ------------------------------------------------------------------ Nachtrag 30b

    /** Schema wie ALDI: vier Tabellen, Fremdschlüssel auf gleichnamige Spalten, nur Systemnamen. */
    private static FakeInfoSource aldi() {
        FakeInfoSource s = new FakeInfoSource(false);
        s.on("CI:env", new String[] {"ALDI", "ALDI", "PDBORCL", "PDBORCL", "pdborcl", "orcl", "2026-12-13 22:47:59",
            "Europe/Berlin", "Europe/Berlin"});
        s.on("CI:version", new String[] {"Oracle Database 21c Enterprise Edition", "21.3.0.0.0", "Production"});
        s.on("CI:nls", new String[] {"NLS_CHARACTERSET", "AL32UTF8", null},
                new String[] {"NLS_COMP", "BINARY", "BINARY"},
                new String[] {"NLS_DATE_FORMAT", "DD-MON-RR", "DD.MM.RR"},
                new String[] {"NLS_LANGUAGE", "AMERICAN", "GERMAN"},
                new String[] {"NLS_LENGTH_SEMANTICS", "BYTE", "BYTE"},
                new String[] {"NLS_NUMERIC_CHARACTERS", ".,", ",."},
                new String[] {"NLS_SORT", "BINARY", "GERMAN"});
        s.on("CI:user", new String[] {"ALDI", "USERS", "TEMP", "2026-07-02", "OPEN"});
        s.on("CI:sysprivs", new String[] {"CREATE ANY TRIGGER", "NO"}, new String[] {"CREATE ANY TYPE", "NO"},
                new String[] {"CREATE TRIGGER", "NO"}, new String[] {"CREATE TYPE", "NO"});
        String[] sess = {"ALTER ANY SEQUENCE", "CREATE ANY TRIGGER", "CREATE ANY TYPE", "CREATE JOB",
            "CREATE MATERIALIZED VIEW", "CREATE PROCEDURE", "CREATE SEQUENCE", "CREATE SESSION", "CREATE SYNONYM",
            "CREATE TABLE", "CREATE TRIGGER", "CREATE TYPE", "CREATE USER", "CREATE VIEW", "SET CONTAINER"};
        String[][] sp = new String[sess.length][];
        for (int i = 0; i < sess.length; i++) {
            sp[i] = new String[] {sess[i]};
        }
        s.on("CI:sessprivs", sp);
        s.on("CI:roles", new String[] {"DB_CONNECT", "NO", "YES"});
        s.on("CI:sessroles", new String[] {"DB_CONNECT"});
        s.on("CI:quotas", new String[] {"SYSAUX", "0", "-1"}, new String[] {"SYSTEM", "0", "-1"},
                new String[] {"USERS", "655360", "-1"});
        s.on("CI:tables",
                new String[] {"ITEM_CATEGORIES", "10", "2026-07-03 06:00", "NO", "NO", null, "N", null, "USERS",
                    "DISABLED", null, null},
                new String[] {"LIST_ITEMS", "18", "2026-07-03 06:00", "NO", "NO", null, "N", null, "USERS",
                    "DISABLED", null, null},
                new String[] {"PRODUCTS", "31", "2026-07-03 06:00", "NO", "NO", null, "N", null, "USERS",
                    "DISABLED", null, null},
                new String[] {"SHOPPING_LISTS", "5", "2026-07-03 06:00", "NO", "NO", null, "N", null, "USERS",
                    "DISABLED", null, null});
        s.on("CI:columns",
                FakeInfoSource.col("ITEM_CATEGORIES", 1, "CATEGORY_ID", "NUMBER", null, null, null, null, null, "22", "N",
                        null, null),
                FakeInfoSource.col("ITEM_CATEGORIES", 2, "CATEGORY_NAME", "VARCHAR2", null, "50", "B", null, null, "50",
                        "N", null, null),
                FakeInfoSource.col("LIST_ITEMS", 1, "ITEM_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("LIST_ITEMS", 2, "LIST_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("LIST_ITEMS", 3, "PRODUCT_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("LIST_ITEMS", 4, "NOTES", "VARCHAR2", null, "500", "B", null, null, "500", "Y", null,
                        null),
                FakeInfoSource.col("PRODUCTS", 1, "PRODUCT_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("PRODUCTS", 2, "CATEGORY_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("PRODUCTS", 3, "NOTES", "VARCHAR2", null, "500", "B", null, null, "500", "Y", null,
                        null),
                FakeInfoSource.col("SHOPPING_LISTS", 1, "LIST_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                        null),
                FakeInfoSource.col("SHOPPING_LISTS", 2, "STATUS", "VARCHAR2", null, "20", "B", null, null, "20", "Y", null,
                        "'ACTIVE'"));
        s.on("CI:constraints",
                FakeInfoSource.cons("ITEM_CATEGORIES", "SYS_C0014868", "P", "CATEGORY_ID", null, null, null, null,
                        "SYS_C0014868", null),
                FakeInfoSource.cons("ITEM_CATEGORIES", "SYS_C0014869", "U", "CATEGORY_NAME", null, null, null, null,
                        "SYS_C0014869", null),
                FakeInfoSource.cons("ITEM_CATEGORIES", "SYS_C0014867", "C", "CATEGORY_NAME", null, null, null, null, null,
                        "\"CATEGORY_NAME\" IS NOT NULL"),
                FakeInfoSource.cons("LIST_ITEMS", "SYS_C0014881", "P", "ITEM_ID", null, null, null, null, "SYS_C0014881",
                        null),
                FakeInfoSource.cons("LIST_ITEMS", "SYS_C0014882", "R", "LIST_ID", "ALDI", "SHOPPING_LISTS", "LIST_ID",
                        "NO ACTION", null, null),
                FakeInfoSource.cons("LIST_ITEMS", "SYS_C0014883", "R", "PRODUCT_ID", "ALDI", "PRODUCTS", "PRODUCT_ID",
                        "NO ACTION", null, null),
                FakeInfoSource.cons("PRODUCTS", "SYS_C0014872", "P", "PRODUCT_ID", null, null, null, null, "SYS_C0014872",
                        null),
                FakeInfoSource.cons("PRODUCTS", "SYS_C0014874", "R", "CATEGORY_ID", "ALDI", "ITEM_CATEGORIES",
                        "CATEGORY_ID", "NO ACTION", null, null),
                FakeInfoSource.cons("SHOPPING_LISTS", "SYS_C0014876", "P", "LIST_ID", null, null, null, null,
                        "SYS_C0014876", null),
                FakeInfoSource.cons("SHOPPING_LISTS", "SYS_C0014875", "C", "STATUS", null, null, null, null, null,
                        "STATUS IN ('ACTIVE', 'COMPLETED', 'ARCHIVED')"));
        return s;
    }

    private static void testHints30b() throws Exception {
        System.out.println("Nachtrag 30b: Hinweise");
        FakeInfoSource s = aldi();
        InfoOptions o = new InfoOptions("ALDI", true).setProfileName("ALDI");
        List<String> hs = hints(compose(InfoReader.read(s, o, null, null), o));
        check("Fremdschlüssel-Paare zählen nicht als gemeinsame Spalten, NOTES schon",
                hint(hs, "Spalten, die in vielen Tabellen vorkommen: NOTES (2 von 4).") && !hint(hs, "CATEGORY_ID (")
                && !hint(hs, "LIST_ID (") && !hint(hs, "PRODUCT_ID ("));
        check("Systemnamen: alle 9 Constraints (NOT NULL nicht mitgezählt)",
                hint(hs, "Constraints ohne eigene Namen: alle 9 tragen Systemnamen (SYS_C…).")
                && hint(hs, "nicht über den Namen ansprechen"));
        check("Weitreichende Rechte: direkt und über Rolle getrennt",
                hint(hs, "Weitreichende Rechte, die über ein Anwendungsschema hinausgehen – direkt: CREATE ANY TRIGGER,"
                        + " CREATE ANY TYPE; über Rolle DB_CONNECT: ALTER ANY SEQUENCE, CREATE USER, SET CONTAINER."));
        check("Quota auf SYSTEM und SYSAUX als Warnung, mit Standard-Tablespace",
                hint(hs, "Quota auch auf SYSAUX unbegrenzt, SYSTEM unbegrenzt: dort gehören keine Anwendungsobjekte hin")
                && hint(hs, "(Standard ist USERS)."));
        check("NLS: Abweichungen genannt, Literale und Sortierung erklärt",
                hint(hs, "NLS: Die Sitzung von Oracle_Developer weicht von der Datenbank ab (Datum DD.MM.RR statt"
                        + " DD-MON-RR, Dezimalkomma statt Dezimalpunkt, Sprache GERMAN statt AMERICAN, Sortierung GERMAN"
                        + " statt BINARY)") && hint(hs, "DATE '2026-01-31'") && hint(hs, "NLSSORT"));
        int iRights = -1;
        int iNls = -1;
        int iNames = -1;
        for (int i = 0; i < hs.size(); i++) {
            iRights = hs.get(i).startsWith("Weitreichende") ? i : iRights;
            iNls = hs.get(i).startsWith("NLS:") ? i : iNls;
            iNames = hs.get(i).startsWith("Constraints ohne eigene Namen") ? i : iNames;
        }
        check("Gruppen: Rechte vor Umgebung vor Konventionen", iRights >= 0 && iRights < iNls && iNls < iNames);

        // Konvention über Fremdschlüssel (MANDANT_ID aus drei Tabellen)
        FakeInfoSource m = new FakeInfoSource(false);
        m.on("CI:tables",
                new String[] {"MANDANT", "3", null, "NO", "NO", null, "N", null, "USERS", "DISABLED", null, null},
                new String[] {"AUFTRAG", "3", null, "NO", "NO", null, "N", null, "USERS", "DISABLED", null, null},
                new String[] {"KUNDE", "3", null, "NO", "NO", null, "N", null, "USERS", "DISABLED", null, null},
                new String[] {"LAGER", "3", null, "NO", "NO", null, "N", null, "USERS", "DISABLED", null, null});
        List<String[]> cols = new ArrayList<String[]>();
        List<String[]> cons = new ArrayList<String[]>();
        cons.add(FakeInfoSource.cons("MANDANT", "PK_MANDANT", "P", "MANDANT_ID", null, null, null, null, "PK_MANDANT",
                null));
        for (String t : new String[] {"MANDANT", "AUFTRAG", "KUNDE", "LAGER"}) {
            cols.add(FakeInfoSource.col(t, 1, "MANDANT_ID", "NUMBER", null, null, null, null, null, "22", "N", null,
                    null));
            if (!t.equals("MANDANT")) {
                cons.add(FakeInfoSource.cons(t, "FK_" + t + "_MANDANT", "R", "MANDANT_ID", "X", "MANDANT", "MANDANT_ID",
                        "NO ACTION", null, null));
            }
        }
        m.on("CI:columns", cols.toArray(new String[0][]));
        m.on("CI:constraints", cons.toArray(new String[0][]));
        InfoOptions mo = new InfoOptions("X", true);
        List<String> mh = hints(compose(InfoReader.read(m, mo, null, null), mo));
        check("Fremdschlüssel aus drei Tabellen auf dieselbe Eltern: als Konvention genannt",
                hint(mh, "MANDANT_ID (4 von 4, Fremdschlüssel auf MANDANT)"));
        check("Ohne Systemnamen, Rechte, Quota und NLS: keine dieser Hinweise", !hint(mh, "Systemnamen")
                && !hint(mh, "Weitreichende") && !hint(mh, "Quota auch auf") && !hint(mh, "NLS:"));

        // DEMO: nur der NLS-Hinweis kommt hinzu
        FakeInfoSource demo = new FakeInfoSource();
        List<String> dh = hints(compose(InfoReader.read(demo, own(), null, null), own()));
        check("DEMO: NLS-Hinweis (Dezimalkomma), keine Systemnamen (nur NOT NULL), keine weitreichenden Rechte",
                hint(dh, "NLS: Die Sitzung von Oracle_Developer weicht von der Datenbank ab (Dezimalkomma statt"
                        + " Dezimalpunkt)") && !hint(dh, "NLSSORT") && !hint(dh, "Systemnamen")
                && !hint(dh, "Weitreichende") && hint(dh, "ERSTELLT_AM (3 von 4)"));
    }

    private static void testCancel() throws Exception {
        System.out.println("Abbruch");
        FakeInfoSource s = new FakeInfoSource();
        s.cancelAt = "CI:columns";
        boolean thrown = false;
        try {
            InfoReader.read(s, own(), null, null);
        } catch (SQLException ex) {
            thrown = ex.getErrorCode() == 1013;
        }
        check("ORA-01013 beendet das Lesen", thrown && !s.ran("CI:constraints") && s.calls.isEmpty());
        FakeInfoSource s2 = new FakeInfoSource();
        s2.cancelAt = "CI:ddlbulk:TABLE";
        thrown = false;
        try {
            InfoReader.read(s2, own(), null, null);
        } catch (SQLException ex) {
            thrown = InfoSource.isCancel(ex);
        }
        check("Abbruch im Massenabruf: Ende, an der Sitzung nichts zurückzusetzen", thrown && s2.calls.isEmpty());
        FakeInfoSource s4 = new FakeInfoSource();
        s4.bulkFails = true;
        s4.cancelAt = "CI:ddl:TABLE:LEUCHTTURM";
        thrown = false;
        try {
            InfoReader.read(s4, own(), null, null);
        } catch (SQLException ex) {
            thrown = InfoSource.isCancel(ex);
        }
        check("Abbruch mitten in der DDL einzeln setzt DBMS_METADATA trotzdem zurück", thrown
                && s4.calls.get(s4.calls.size() - 1).contains("CI:ddlreset"));
        FakeInfoSource s3 = new FakeInfoSource();
        final int[] steps = new int[1];
        thrown = false;
        try {
            InfoReader.read(s3, own(), w -> steps[0]++, () -> steps[0] >= 3);
        } catch (SQLException ex) {
            thrown = InfoSource.isCancel(ex);
        }
        check("Abbruch-Schalter wird zwischen den Abfragen beachtet", thrown && !s3.ran("CI:tables"));
    }

    // ------------------------------------------------------------------ Dialog

    private static void testDialog(File home) throws Exception {
        System.out.println("Dialog");
        final File dir = new File(home, "docs");
        dir.mkdirs();
        final InfoReader.Counts c = new InfoReader.Counts(4, 19, 1, 6, 6, 30, 60, 40);
        ui(() -> {
            ClaudeInfoDialog dlg = new ClaudeInfoDialog(null, "DEMO", true, c, new ClaudeInfoDialog.Choice("Haithabu",
                    "Ziel", false, false, dir, "Claude-Info DEMO 2026-12-13 2200", true));
            dlg.setConfirmOverwrite(false);
            check("Vorgaben übernommen", "Haithabu".equals(dlg.getProjectField().getText())
                    && "Ziel".equals(dlg.getTaskArea().getText()) && dlg.getOpenBox().isSelected()
                    && dir.getPath().equals(dlg.getDirField().getText()));
            String before = dlg.getEstimate();
            dlg.getBodiesBox().setSelected(true);
            check("Schätzung folgt dem Häkchen „Bodies“", before.contains("4 Tabellen, 19 Spalten")
                    && !before.equals(dlg.getEstimate()));
            dlg.getDirField().setText(new File(home, "gibtsnicht").getPath());
            dlg.getCreateButton().doClick();
            check("Fehlender Ordner: Hinweis, kein Ergebnis", dlg.getResult() == null
                    && dlg.getMessage().startsWith("Den Ordner gibt es nicht"));
            dlg.getDirField().setText(dir.getPath());
            dlg.getNameField().setText("Haithabu: Info.pdf");
            dlg.getCreateButton().doClick();
            ClaudeInfoDialog.Choice r = dlg.getResult();
            check("Ergebnis: Endung entfernt, Name bereinigt, zwei Dateien", r != null
                    && "Haithabu_ Info".equals(r.getBaseName()) && r.isBodies()
                    && r.getPdf().getName().equals("Haithabu_ Info.pdf")
                    && r.getMarkdown().getName().equals("Haithabu_ Info.md"));
        });
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static ConnectionProfile profile(String name, String user) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setHost("localhost");
        p.setPort(1521);
        p.setService("pdborcl");
        p.setUser(user);
        return p;
    }

    private static List<String> items(JPopupMenu m) {
        List<String> out = new ArrayList<String>();
        if (m == null) {
            return out;
        }
        for (Component c : m.getComponents()) {
            if (c instanceof JMenuItem) {
                out.add(((JMenuItem) c).getText());
            }
        }
        return out;
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mw30-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo");
        store.save(demo);
        final File sf = new File(home, "mw30.properties");
        final File dir = new File(home, "mw30-docs");
        dir.mkdirs();
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1400, 900));
            w[0].show();
            check("Befehl „Claude-Info …“ im Menü Verbindung, ohne Tastenkonflikt",
                    w[0].getBefehle().finde("conn.claudeinfo") != null && w[0].getBefehle().tastenFehler().isEmpty());
            ConnectionsView cv = w[0].getConnectionsView();
            check("Ohne Verbindung: kein Eintrag im Kontextmenü", !items(cv.popupFor(cv.nodeAt(demo.getId())))
                    .contains(ConnectionsView.CLAUDE_INFO));
            w[0].getBefehle().finde("conn.claudeinfo").ausfuehren();
            check("Ohne Verbindung: Hinweis statt Dialog", !w[0].getClaudeInfo().isBusy());
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        final ClaudeInfo ci = w[0].getClaudeInfo();
        final ClaudeInfo.Done[] done = new ClaudeInfo.Done[1];
        final ClaudeInfoDialog[] seen = new ClaudeInfoDialog[1];
        ui(() -> {
            ConnectionsView cv = w[0].getConnectionsView();
            List<String> it = items(cv.popupFor(cv.nodeAt(demo.getId())));
            check("Mit Verbindung: „Claude-Info …“ direkt hinter „Schema-Profil“", it.indexOf(ConnectionsView.CLAUDE_INFO)
                    == it.indexOf("Schema-Profil") + 1 && it.contains(ConnectionsView.CLAUDE_INFO));
            ci.setOpenFiles(false);
            ci.setDoneListener(x -> done[0] = x);
            ci.setAsker(dlg -> {
                seen[0] = dlg;
                dlg.setConfirmOverwrite(false);
                dlg.getDirField().setText(dir.getPath());
                dlg.getNameField().setText("Claude-Info DEMO");
                dlg.getProjectField().setText("Leuchtturm");
                dlg.getCreateButton().doClick();
                return dlg.getResult();
            });
            w[0].getBefehle().finde("conn.claudeinfo").ausfuehren();
        });
        check("Lauf gegen die Stellvertreter-Datenbank endet ohne Fehler", waitFor(() -> done[0] != null, 20000)
                && done[0].getError() == null);
        check("Dialog mit Schema der Anmeldung und Schätzung", seen[0] != null
                && seen[0].getDialog().getTitle().equals("Claude-Info DEMO") && seen[0].getEstimate().startsWith("Umfang"));
        check("PDF und Markdown im gewählten Ordner", new File(dir, "Claude-Info DEMO.pdf").isFile()
                && new File(dir, "Claude-Info DEMO.md").isFile() && done[0].getPages() >= 1);
        String md = new String(Files.readAllBytes(new File(dir, "Claude-Info DEMO.md").toPath()), StandardCharsets.UTF_8);
        check("Projekt aus dem Dialog steht in der Info, Profilname und Verbindung ohne Passwort",
                md.contains("- **Projekt:** Leuchtturm") && md.contains("Profil „DEMO lokal“ · localhost:1521/pdborcl")
                && !md.contains("x".repeat(1) + "@"));
        ui(() -> check("Statuszeile meldet die Dateien", w[0].getStatusBar().getMessage()
                .startsWith("Claude-Info gespeichert: Claude-Info DEMO.pdf und .md")));
        check("Keine offene Transaktion danach", !w[0].getSheets().runner(demo.getId()).hasOpenTransaction());
        check("DBMS_METADATA: so oft zurückgesetzt wie eingestellt", db.executed.stream()
                .filter(q -> q.contains("CI:ddlset")).count() == db.executed.stream()
                .filter(q -> q.contains("CI:ddlreset")).count());
        ui(() -> w[0].shutdown());
        String saved = new String(Files.readAllBytes(sf.toPath()), StandardCharsets.ISO_8859_1);
        check("Gemerkt: Ordner und Projekt je Schema", saved.contains("claudeinfo.ordner=")
                && saved.contains("claudeinfo.projekt." + demo.getId() + ".DEMO=Leuchtturm"));
        cm.close(session);
        ui(() -> w[0].getFrame().dispose());
    }
}
