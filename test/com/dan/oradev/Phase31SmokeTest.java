package com.dan.oradev;

import com.dan.fcheckbox.FCheckBox;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.info.ClaudeInfo;
import com.dan.oradev.info.ClaudeInfoDialog;
import com.dan.oradev.info.GrantDialog;
import com.dan.oradev.info.GrantScript;
import com.dan.oradev.info.InfoComposer;
import com.dan.oradev.info.InfoDelta;
import com.dan.oradev.info.InfoDoc;
import com.dan.oradev.info.InfoMarkdown;
import com.dan.oradev.info.InfoOptions;
import com.dan.oradev.info.InfoPdf;
import com.dan.oradev.info.InfoReader;
import com.dan.oradev.info.InfoSnapshot;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

/**
 * Phase 31: Änderungen seit der letzten Claude-Info (Schnappschuss, Vergleich, Abschnitt, Marken, Kurzfassung,
 * Dialog) und das GRANT-Skript (Liste der Rechte, Skripttext, DBA-Profil, Dialog, Worksheet ohne Ausführung).
 * Ohne Datenbank: mit {@link FakeInfoSource} und im Hauptfenster gegen {@link FakeDb}.
 */
public final class Phase31SmokeTest {

    private static int passed;
    private static int failed;

    private Phase31SmokeTest() { }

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

    private interface Cond {
        boolean ok();
    }

    private static boolean waitFor(final Cond c, long timeoutMs) throws Exception {
        long end = System.currentTimeMillis() + timeoutMs;
        final boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            SwingUtilities.invokeAndWait(() -> ok[0] = c.ok());
            if (ok[0]) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test31").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();
        try {
            testSnapshot(home);
            testDelta();
            testDocument(home);
            testDialog(home);
            testGrant();
            testGrantDialog();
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

    private static InfoOptions own(long at) {
        return new InfoOptions("DEMO", true).setProfileName("DB02").setConnection("localhost:1521/PDBORCL")
                .setCreatedAt(at);
    }

    private static final long T1 = 1765660200000L; // 13.12.2025 22:10 UTC
    private static final long T2 = T1 + 86400000L;

    private static InfoSnapshot snap(FakeInfoSource s, long at, String file) throws Exception {
        InfoOptions o = own(at);
        return InfoSnapshot.of(InfoReader.read(s, o, null, null), o, file);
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

    /**
     * Das DEMO-Schema einen Tag später: PROTOKOLL entfernt, WRACK neu (mit Primärschlüssel), HAFEN.NAME breiter,
     * LOGBUCH.WETTER neu, Body von PKG_HAFEN geändert, View V_WRACK neu, CREATE VIEW über Rolle dazu. Dazu Dinge, die
     * nicht zählen dürfen: Zeilenzahl und Statistik von HAFEN, Stand der Sequenzen, belegter Platz.
     */
    private static FakeInfoSource later() {
        FakeInfoSource b = new FakeInfoSource();
        List<String[]> tables = new ArrayList<String[]>();
        for (String[] r : b.rowsOf("CI:tables")) {
            if ("PROTOKOLL".equals(r[0])) {
                continue;
            }
            if ("HAFEN".equals(r[0])) {
                r[1] = "7";
                r[2] = "2026-12-14 06:00";
                r[3] = "YES";
            }
            tables.add(r);
        }
        tables.add(new String[] {"WRACK", "0", null, null, "NO", null, "N", null, "USERS", "DISABLED", null, null});
        b.on("CI:tables", tables.toArray(new String[0][]));
        List<String[]> cols = new ArrayList<String[]>();
        for (String[] r : b.rowsOf("CI:columns")) {
            if ("PROTOKOLL".equals(r[0])) {
                continue;
            }
            if ("HAFEN".equals(r[0]) && "NAME".equals(r[2])) {
                r[5] = "120";
            }
            cols.add(r);
        }
        cols.add(FakeInfoSource.col("LOGBUCH", 6, "WETTER", "VARCHAR2", null, "40", "C", null, null, "160", "Y", null,
                null));
        cols.add(FakeInfoSource.col("WRACK", 1, "ID", "NUMBER", null, null, null, "10", "0", "22", "N", null, null));
        cols.add(FakeInfoSource.col("WRACK", 2, "NAME", "VARCHAR2", null, "80", "C", null, null, "320", "N", null, null));
        cols.add(FakeInfoSource.col("WRACK", 3, "GESUNKEN", "DATE", null, null, null, null, null, "7", "Y", null, null));
        cols.add(FakeInfoSource.col("V_WRACK", 1, "NAME", "VARCHAR2", null, "80", "C", null, null, "320", "N", null,
                null));
        b.on("CI:columns", cols.toArray(new String[0][]));
        List<String[]> cons = b.rowsOf("CI:constraints");
        cons.add(FakeInfoSource.cons("WRACK", "PK_WRACK", "P", "ID", null, null, null, null, "PK_WRACK", null));
        b.on("CI:constraints", cons.toArray(new String[0][]));
        List<String[]> src = new ArrayList<String[]>();
        for (String[] r : b.rowsOf("CI:srclines")) {
            if ("PKG_HAFEN".equals(r[0]) && "PACKAGE BODY".equals(r[1])) {
                r[3] = "171044839999";
            }
            src.add(r);
        }
        b.on("CI:srclines", src.toArray(new String[0][]));
        List<String[]> views = b.rowsOf("CI:views");
        views.add(new String[] {"V_WRACK", null, "SELECT name FROM wrack\n"});
        b.on("CI:views", views.toArray(new String[0][]));
        List<String[]> sp = b.rowsOf("CI:sessprivs");
        sp.add(new String[] {"CREATE VIEW"});
        b.on("CI:sessprivs", sp.toArray(new String[0][]));
        List<String[]> seq = new ArrayList<String[]>();
        for (String[] r : b.rowsOf("CI:sequences")) {
            r[7] = String.valueOf(Long.parseLong(r[7]) + 500);
            seq.add(r);
        }
        b.on("CI:sequences", seq.toArray(new String[0][]));
        List<String[]> segs = new ArrayList<String[]>();
        for (String[] r : b.rowsOf("CI:segments")) {
            r[2] = String.valueOf(Long.parseLong(r[2]) * 4);
            segs.add(r);
        }
        b.on("CI:segments", segs.toArray(new String[0][]));
        return b;
    }

    private static InfoDelta.Change find(InfoDelta d, InfoDelta.Kind k, String category, String object) {
        for (InfoDelta.Change c : d.getChanges()) {
            if (c.getKind() == k && c.getCategory().equals(category) && c.getObject().equals(object)) {
                return c;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Schnappschuss

    private static void testSnapshot(File home) throws Exception {
        System.out.println("Schnappschuss");
        InfoSnapshot s = snap(new FakeInfoSource(), T1, "Claude-Info DEMO 2025-12-13 2310.md");
        Map<String, String> e = s.getEntries();
        check("Spalte mit Typ, NULL und Kommentar", "VARCHAR2(80 CHAR) · NOT NULL · Kommentar: Name des Hafens"
                .equals(e.get("spalte: HAFEN.NAME")));
        check("Fremdschlüssel über den Inhalt, mit Namen und ON DELETE", ("Name FK_LEUCHTTURM_HAFEN · ON DELETE CASCADE")
                .equals(e.get("constraint: LEUCHTTURM · Fremdschlüssel (HAFEN_ID) → HAFEN(ID)")));
        boolean notNull = false;
        for (String k : e.keySet()) {
            notNull |= k.contains("IS NOT NULL");
        }
        check("Systemerzeugtes NOT NULL nicht als Constraint", !notNull);
        check("Index ohne Constraint über Spalten und Art; Index des Primärschlüssels nicht eigens",
                e.containsKey("index: LEUCHTTURM · (HAFEN_ID) normal") && !e.containsKey("index: HAFEN · (ID) eindeutig"));
        check("Quelltext mit Zeilen und Prüfsumme, auch beim Body", e.getOrDefault("code: PACKAGE BODY PKG_HAFEN", "")
                .startsWith("40 Zeilen · Prüfsumme ") && e.containsKey("code: FUNCTION F_ENTFERNUNG"));
        check("Trigger mit Tabelle, Ereignis und Prüfsumme", e.getOrDefault("trigger: HAFEN_BI", "")
                .startsWith("Tabelle HAFEN · BEFORE EACH ROW · INSERT · ENABLED · 5 Zeilen · Prüfsumme "));
        check("Sequenz ohne Stand; Hilfssequenz MDRS_…$ fehlt", "Schritt 1 · Cache 20 · Bereich 1 … 9999999999999999999999999999 · ohne Zyklus"
                .equals(e.get("sequenz: HAFEN_SEQ")) && !e.containsKey("sequenz: MDRS_1550F$"));
        check("Rechte: direkt / über Rolle, Rolle, Quota", "direkt".equals(e.get("recht system: CREATE TABLE"))
                && "über Rolle".equals(e.get("recht system: CREATE OPERATOR"))
                && "Admin nein · Standard ja".equals(e.get("recht rolle: CTXAPP"))
                && "unbegrenzt".equals(e.get("quota: USERS")));
        check("Spatial, Oracle Text, Umgebung", e.getOrDefault("geometrie: HAFEN.ORT", "").startsWith("SRID 8307 · X -180 … 180")
                && e.getOrDefault("textindex: LEUCHTTURM_TX", "").startsWith("LEUCHTTURM.BESCHREIBUNG · CONTEXT")
                && "STANDARD".equals(e.get("umgebung: MAX_STRING_SIZE")));
        boolean counts = false;
        for (String v : e.values()) {
            counts |= v.contains("1200") || v.contains("2026-11-01");
        }
        check("Keine Zeilenzahlen und keine Statistik (LOGBUCH: 1200 Zeilen)", !counts
                && "normal".equals(e.get("tabelle: LOGBUCH")));

        File dir = new File(home, "snaps");
        dir.mkdirs();
        File f = s.save(dir);
        InfoSnapshot r = InfoSnapshot.read(f);
        check("Datei: Name nach Zeitpunkt, wieder gelesen gleich", f.getName().matches("\\d{4}-\\d{2}-\\d{2} \\d{6}\\.txt")
                && r.getEntries().equals(e) && "DEMO".equals(r.getSchema()) && "DB02".equals(r.getProfileName())
                && r.getInfoFile().equals("Claude-Info DEMO 2025-12-13 2310.md") && r.when().equals(s.when()));
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        check("Datei lesbar: Kopf mit #, Schlüssel und Wert durch Tabulator", text.startsWith("# Claude-Info-Schnappschuss")
                && text.contains("\nspalte: HAFEN.NAME\tVARCHAR2(80 CHAR)"));
        for (int i = 1; i <= 22; i++) {
            snap(new FakeInfoSource(), T1 + i * 60000L, "x" + i + ".md").save(dir);
        }
        List<InfoSnapshot.Ref> refs = InfoSnapshot.list(dir);
        check("Höchstens " + InfoSnapshot.KEEP + " bleiben, die neuesten zuerst", refs.size() == InfoSnapshot.KEEP
                && refs.get(0).toString().contains("(x22.md)") && refs.get(19).toString().contains("(x3.md)"));
        check("Eintrag im Dialog: „Claude-Info vom TT.MM.JJJJ hh:mm (Datei)“", refs.get(0).toString()
                .matches("Claude-Info vom \\d\\d\\.\\d\\d\\.\\d{4} \\d\\d:\\d\\d \\(x22\\.md\\)"));
        File pd = InfoSnapshot.dir("1234-abcd", "DEMO");
        check("Ordner je Profil-ID und Schema unter dem Datenverzeichnis", pd.isDirectory()
                && pd.getPath().startsWith(new File(home, "claudeinfo").getPath())
                && pd.getPath().endsWith("1234-abcd" + File.separator + "DEMO"));
    }

    // ------------------------------------------------------------------ Vergleich

    private static void testDelta() throws Exception {
        System.out.println("Vergleich");
        InfoSnapshot a = snap(new FakeInfoSource(), T1, "a.md");
        InfoSnapshot a2 = snap(new FakeInfoSource(), T2, "a2.md");
        check("Zweimal dasselbe: keine Änderungen", InfoDelta.compare(a, a2).isEmpty()
                && "keine Änderungen".equals(InfoDelta.compare(a, a2).summary()));

        // Systemnamen wechseln, wenn ein Schema neu angelegt wird
        FakeInfoSource x = Phase30SmokeTest.aldi();
        InfoOptions ox = new InfoOptions("ALDI", true).setCreatedAt(T1);
        InfoSnapshot s1 = InfoSnapshot.of(InfoReader.read(x, ox, null, null), ox, "");
        List<String[]> cons = new ArrayList<String[]>();
        for (String[] r : x.rowsOf("CI:constraints")) {
            r[1] = r[1].replace("SYS_C00148", "SYS_C00999");
            cons.add(r);
        }
        x.on("CI:constraints", cons.toArray(new String[0][]));
        InfoSnapshot s2 = InfoSnapshot.of(InfoReader.read(x, ox, null, null), ox, "");
        check("Neue Systemnamen (SYS_C…) sind keine Änderung", InfoDelta.compare(s1, s2).isEmpty());

        InfoDelta d = InfoDelta.compare(a, snap(later(), T2, "b.md"));
        InfoDelta.Change wrack = find(d, InfoDelta.Kind.NEU, "tabelle", "WRACK");
        check("Neue Tabelle mit gezählten Spalten und Constraint, Spalten nicht einzeln", wrack != null
                && wrack.detail().equals("3 Spalten, 1 Constraint") && find(d, InfoDelta.Kind.NEU, "spalte", "WRACK.ID") == null);
        InfoDelta.Change prot = find(d, InfoDelta.Kind.ENTFERNT, "tabelle", "PROTOKOLL");
        check("Entfernte Tabelle: „war: 2 Spalten“", prot != null && prot.detail().equals("war: 2 Spalten"));
        InfoDelta.Change name = find(d, InfoDelta.Kind.GEAENDERT, "spalte", "HAFEN.NAME");
        check("Geänderte Spalte: nur das geänderte Merkmal", name != null
                && name.detail().equals("VARCHAR2(80 CHAR) → VARCHAR2(120 CHAR)"));
        check("Neue Spalte einer bestehenden Tabelle", find(d, InfoDelta.Kind.NEU, "spalte", "LOGBUCH.WETTER") != null);
        InfoDelta.Change body = find(d, InfoDelta.Kind.GEAENDERT, "code", "PACKAGE BODY PKG_HAFEN");
        check("Body per Prüfsumme: „Quelltext geändert“", body != null && body.detail().equals("Quelltext geändert")
                && body.label().equals("Package Body") && body.objectName().equals("PKG_HAFEN"));
        check("Neue View und neues Recht über Rolle", find(d, InfoDelta.Kind.NEU, "view", "V_WRACK") != null
                && find(d, InfoDelta.Kind.NEU, "recht system", "CREATE VIEW") != null);
        boolean noise = false;
        for (InfoDelta.Change c : d.getChanges()) {
            noise |= c.getCategory().equals("sequenz") || c.getObject().equals("HAFEN") || c.getCategory().equals("tabelle")
                    && c.getKind() == InfoDelta.Kind.GEAENDERT;
        }
        check("Zeilenzahl, Statistik, Sequenzstand und Platz zählen nicht", !noise);
        check("Genau sieben Änderungen, neu vor geändert vor entfernt", d.getChanges().size() == 7
                && d.getChanges().get(0).getKind() == InfoDelta.Kind.NEU
                && d.getChanges().get(6).getKind() == InfoDelta.Kind.ENTFERNT
                && d.summary().equals("7 Änderungen (4 neu, 2 geändert, 1 entfernt)"));
        Map<String, String> marks = d.marks();
        check("Marken: neue Tabelle, geänderte Tabelle, Package, View", "neu".equals(marks.get("TABLE WRACK"))
                && marks.getOrDefault("TABLE HAFEN", "").startsWith("geändert: Spalte NAME geändert (VARCHAR2(80 CHAR)")
                && marks.getOrDefault("TABLE LOGBUCH", "").equals("geändert: Spalte WETTER neu")
                && "geändert: Package Body: Quelltext geändert".equals(marks.get("PACKAGE PKG_HAFEN"))
                && "neu".equals(marks.get("VIEW V_WRACK")) && !marks.containsKey("TABLE PROTOKOLL"));
    }

    // ------------------------------------------------------------------ Dokument

    private static void testDocument(File home) throws Exception {
        System.out.println("Abschnitt, Marken und Kurzfassung");
        InfoSnapshot a = snap(new FakeInfoSource(), T1, "Claude-Info DEMO alt.md");
        FakeInfoSource b = later();
        InfoOptions o = own(T2).setBaseline(a);
        InfoReader.Data d = InfoReader.read(b, o, null, null);
        InfoDoc doc = compose(d, o);
        String md = InfoMarkdown.render(doc);
        String head = "### " + InfoComposer.changesHeading(a) + "\n";
        int iHints = md.indexOf("### " + InfoComposer.HINTS + "\n");
        int iChanges = md.indexOf(head);
        int iEnv = md.indexOf("## " + InfoComposer.CH_ENV + "\n");
        check("Abschnitt „Seit der Claude-Info vom …“ zwischen Hinweisen und Umgebung", iHints > 0 && iChanges > iHints
                && iEnv > iChanges);
        check("Zeile „Vergleich“ im Steckbrief", md.contains("- **Vergleich:** Claude-Info vom " + a.when()
                + " · 7 Änderungen (4 neu, 2 geändert, 1 entfernt)"));
        check("Tabelle der Änderungen mit Art, Objekt und Was", md.contains("| neu | Tabelle | WRACK | 3 Spalten, 1 Constraint |")
                && md.contains("| geändert | Spalte | HAFEN.NAME | VARCHAR2(80 CHAR) → VARCHAR2(120 CHAR) |")
                && md.contains("| geändert | Package Body | PKG_HAFEN | Quelltext geändert |")
                && md.contains("| entfernt | Tabelle | PROTOKOLL | war: 2 Spalten |"));
        check("Marken unter den Überschriften", md.contains("### WRACK\n\nNeu seit der Claude-Info vom " + a.when() + ".")
                && md.contains("### HAFEN\n\nGeändert seit der Claude-Info vom " + a.when() + ": Spalte NAME geändert")
                && md.contains("#### V_WRACK\n\nNeu seit der Claude-Info vom ")
                && md.contains("#### Package PKG_HAFEN\n\nGeändert seit der Claude-Info vom " + a.when()
                + ": Package Body: Quelltext geändert."));
        check("Marke in Tabellenzellen (Übersicht, PL/SQL-Status)", md.contains("| WRACK (neu) |")
                && md.contains("| PKG_HAFEN | Package | 6 | 40 | ungültig (PACKAGE BODY), geändert |"));
        check("Ohne Änderung keine Marke", !md.contains("### LEUCHTTURM\n\nGeändert") && !md.contains("### LEUCHTTURM\n\nNeu"));

        InfoOptions same = own(T2).setBaseline(a);
        String mdSame = InfoMarkdown.render(compose(InfoReader.read(new FakeInfoSource(), same, null, null), same));
        check("Ohne Änderungen: „Keine Änderungen an Struktur, Code und Rechten.“", mdSame.contains(head)
                && mdSame.contains("Keine Änderungen an Struktur, Code und Rechten.")
                && mdSame.contains("· keine Änderungen\n"));
        InfoOptions none = own(T2);
        String mdNone = InfoMarkdown.render(compose(InfoReader.read(new FakeInfoSource(), none, null, null), none));
        check("Ohne Vergleich weder Zeile noch Abschnitt", !mdNone.contains("**Vergleich:**")
                && !mdNone.contains("Seit der Claude-Info vom"));

        // Kurzfassung
        InfoOptions k = own(T2).setBaseline(a).setChangesOnly(true);
        InfoDoc kd = compose(InfoReader.read(later(), k, null, null), k);
        String kmd = InfoMarkdown.render(kd);
        check("Kurzfassung: eigener Titel", kd.getTitle().equals("Claude-Info DEMO – Änderungen")
                && kmd.startsWith("# Claude-Info DEMO – Änderungen\n"));
        check("Kurzfassung: nur Steckbrief, Tabellen, Code, DDL", kd.headings(1).equals(Arrays.asList(
                InfoComposer.CH_BRIEF, InfoComposer.CH_TABLES, InfoComposer.CH_CODE, InfoComposer.CH_DDL)));
        check("Kurzfassung: nur neue und geänderte Tabellen", kd.headings(2).containsAll(Arrays.asList("HAFEN", "LOGBUCH",
                "WRACK")) && !kd.headings(2).contains("LEUCHTTURM") && !kd.headings(2).contains("PROTOKOLL"));
        check("Kurzfassung: Code nur für Neues und Geändertes", kmd.contains("#### V_WRACK\n")
                && !kmd.contains("#### V_LEUCHTTURM_HAFEN\n") && kmd.contains("#### Package PKG_HAFEN\n")
                && !kmd.contains("### Trigger\n") && !kmd.contains("### Sequenzen\n"));
        check("Kurzfassung: DDL nur der neuen und geänderten Tabellen", kmd.contains("#### WRACK\n")
                && !kmd.contains("#### LEUCHTTURM\n"));
        InfoOptions full = own(T2).setBaseline(a);
        List<String> fullHints = hints(compose(InfoReader.read(later(), full, null, null), full));
        check("Kurzfassung: dieselben Hinweise wie die volle Info", hints(kd).equals(fullHints) && !fullHints.isEmpty());
        check("Kurzfassung nur mit Vergleich", !own(T2).setChangesOnly(true).isChangesOnly());
        File pdf = new File(home, "kurz.pdf");
        InfoPdf.Result r = InfoPdf.write(kd, PrintColors.of(null), pdf);
        check("Kurzfassung als PDF", pdf.isFile() && r.getPages() >= 1);
    }

    // ------------------------------------------------------------------ Dialog

    private static void testDialog(File home) throws Exception {
        System.out.println("Dialog");
        File dir = new File(home, "dlg-snaps");
        dir.mkdirs();
        snap(new FakeInfoSource(), T1, "alt.md").save(dir);
        snap(new FakeInfoSource(), T2, "neu.md").save(dir);
        final List<InfoSnapshot.Ref> refs = InfoSnapshot.list(dir);
        final ClaudeInfoDialog.Choice start = new ClaudeInfoDialog.Choice("", "", false, false, home,
                "Claude-Info DEMO 2026-12-14 0930", false);
        ui(() -> {
            ClaudeInfoDialog dlg = new ClaudeInfoDialog(null, "DEMO", true, null, start, refs);
            dlg.setConfirmOverwrite(false);
            check("Vergleich: neueste vorbelegt, dazu „ohne Vergleich“", dlg.getCompareBox().getItemCount() == 3
                    && dlg.getCompareBox().getSelectedItem() == refs.get(0)
                    && ClaudeInfoDialog.WITHOUT.equals(dlg.getCompareBox().getItemAt(2)));
            check("„Nur Änderungen“ wählbar, aus", dlg.getChangesBox().isEnabled() && !dlg.getChangesBox().isSelected());
            dlg.getChangesBox().setSelected(true);
            check("„Nur Änderungen“ ändert den Vorschlag des Dateinamens und die Schätzung",
                    dlg.getNameField().getText().equals("Claude-Info DEMO Änderungen 2026-12-14 0930")
                    && dlg.getEstimate().contains("nur die Änderungen"));
            dlg.getCompareBox().setSelectedItem(ClaudeInfoDialog.WITHOUT);
            check("„ohne Vergleich“: Häkchen aus und gesperrt, Name zurück", !dlg.getChangesBox().isSelected()
                    && !dlg.getChangesBox().isEnabled() && dlg.getNameField().getText().equals("Claude-Info DEMO 2026-12-14 0930"));
            dlg.getCompareBox().setSelectedIndex(1);
            dlg.getChangesBox().setSelected(true);
            dlg.getCreateButton().doClick();
            ClaudeInfoDialog.Choice c = dlg.getResult();
            check("Wahl: Vergleich mit dem älteren Lauf, Kurzfassung", c != null && c.getBaseline() == refs.get(1)
                    && c.isChangesOnly() && c.getMarkdown().getName().equals("Claude-Info DEMO Änderungen 2026-12-14 0930.md"));
            ClaudeInfoDialog empty = new ClaudeInfoDialog(null, "DEMO", true, null, start,
                    Collections.<InfoSnapshot.Ref>emptyList());
            check("Ohne Schnappschuss: Auswahl gesperrt mit Hinweis, Kurzfassung nicht wählbar",
                    !empty.getCompareBox().isEnabled() && ClaudeInfoDialog.NONE.equals(empty.getCompareBox().getSelectedItem())
                    && !empty.getChangesBox().isEnabled());
            int line = empty.getTaskArea().getFontMetrics(empty.getTaskArea().getFont()).getHeight();
            int full = taskHeight(empty, empty.getDialog().getHeight());
            int low = taskHeight(empty, 700);
            check("„Auftrag / Ziel“ zeigt vier Zeilen, auf einem niedrigen Bildschirm noch zwei (" + full + " und " + low + " Punkte)",
                    full >= 4 * line && low >= 2 * line);
            empty.getDialog().dispose();
            // so groß wie CTX_DEMO und deutlich größer: Die Zeile ist breiter als der Dialog
            for (InfoReader.Counts big : new InfoReader.Counts[] {new InfoReader.Counts(115, 1410, 53, 329, 232, 600, 139, 640),
                    new InfoReader.Counts(1234, 23456, 1234, 9999, 9999, 30000, 123456, 234567)}) {
                ClaudeInfoDialog dlg2 = new ClaudeInfoDialog(null, "DEMO", true, big, start, refs);
                taskHeight(dlg2, dlg2.getDialog().getHeight());
                check("Der Umfang ist ganz zu lesen: " + dlg2.getEstimate(), dlg2.getEstimate().endsWith("in Bodies)") && dlg2.isEstimateWhole());
                dlg2.getDialog().dispose();
            }
        });
    }

    /** Sichtbare Höhe des Textfelds „Auftrag / Ziel“ in einem so hohen Dialog. */
    private static int taskHeight(ClaudeInfoDialog dlg, int height) {
        dlg.getDialog().addNotify();
        dlg.getDialog().setSize(dlg.getDialog().getWidth(), height);
        dlg.getDialog().validate();
        return dlg.getTaskArea().getParent().getHeight();
    }

    // ------------------------------------------------------------------ GRANT-Skript

    private static GrantScript.Item item(GrantScript g, String label) {
        for (GrantScript.Item it : g.getItems()) {
            if (it.getLabel().equals(label)) {
                return it;
            }
        }
        return null;
    }

    private static void testGrant() throws Exception {
        System.out.println("GRANT-Skript");
        InfoOptions oa = new InfoOptions("ALDI", true).setConnection("localhost:1521/PDBORCL");
        GrantScript a = GrantScript.of(InfoReader.readRights(Phase30SmokeTest.aldi(), oa), oa, "ALDI");
        check("Direkt vorhanden: nicht wählbar", item(a, "CREATE TRIGGER").isPresent()
                && item(a, "CREATE TRIGGER").getStatus().equals("vorhanden (direkt)"));
        check("Über Rolle: Hinweis „in Packages nicht wirksam“, nicht vorbelegt", !item(a, "CREATE TABLE").isPresent()
                && !item(a, "CREATE TABLE").isPreselected()
                && item(a, "CREATE TABLE").getStatus().equals("über Rolle – in Packages nicht wirksam"));
        check("Fehlt, aber kein Projektrecht: nicht vorbelegt", item(a, "CREATE DATABASE LINK").getStatus().equals("fehlt")
                && !item(a, "CREATE DATABASE LINK").isPreselected());
        check("Quota unbegrenzt: vorhanden", item(a, "Quota auf USERS (Standard-Tablespace)").isPresent());
        check("Weitreichende Rechte: direkt und über Rolle, Quota auf SYSTEM/SYSAUX", a.hasRevokeBlock()
                && a.getPowerfulDirect().equals(Arrays.asList("CREATE ANY TRIGGER", "CREATE ANY TYPE"))
                && a.getPowerfulViaRole().equals(Arrays.asList("ALTER ANY SEQUENCE", "CREATE USER", "SET CONTAINER"))
                && a.getSystemQuota().equals(Arrays.asList("SYSAUX", "SYSTEM")));
        String sql = a.script(Arrays.asList(item(a, "CREATE DATABASE LINK"), item(a, "CREATE TABLE")), true, T2);
        check("Kopf: Datenbank, als DBA, direkt, Container", sql.startsWith("-- GRANT-Skript für ALDI – erstellt ")
                && sql.contains("-- Datenbank: PDBORCL (localhost:1521/PDBORCL)\n")
                && sql.contains("-- Als DBA ausführen, z. B. als SYSTEM in der PDB PDBORCL – ALDI selbst darf das nicht (ORA-01031).")
                && sql.contains("-- Steht die Sitzung im CDB-Root, zuerst: ALTER SESSION SET CONTAINER = PDBORCL;"));
        check("GRANT je Recht mit Kommentar, direkt an den Benutzer", sql.contains("\n-- Projektrechte\n")
                && sql.contains("GRANT CREATE DATABASE LINK TO ALDI;") && sql.contains("-- Datenbank-Links")
                && sql.contains("GRANT CREATE TABLE TO ALDI;"));
        check("Kontrolle über die DBA-Sichten", sql.contains("SELECT privilege, admin_option FROM dba_sys_privs WHERE"
                + " grantee = 'ALDI' ORDER BY privilege;"));
        check("„Optional zurücknehmen“ nur auskommentiert", sql.contains("-- REVOKE CREATE ANY TRIGGER FROM ALDI;")
                && sql.contains("-- REVOKE CREATE USER FROM DB_CONNECT;") && sql.contains("-- ALTER USER ALDI QUOTA 0 ON SYSTEM;")
                && sql.contains("-- SELECT role, privilege FROM role_sys_privs WHERE privilege IN ("));
        boolean liveRevoke = false;
        for (String line : sql.split("\n")) {
            liveRevoke |= !line.startsWith("--") && (line.contains("REVOKE") || line.contains("QUOTA 0"));
        }
        check("Kein REVOKE und kein QUOTA 0 ohne Kommentarzeichen", !liveRevoke);
        check("Ohne Block: kein „Optional zurücknehmen“", !a.script(Collections.singletonList(item(a, "CREATE TABLE")),
                false, T2).contains("Optional zurücknehmen"));

        InfoOptions od = new InfoOptions("DEMO", true);
        GrantScript d = GrantScript.of(InfoReader.readRights(new FakeInfoSource(), od), od, "DEMO");
        List<String> pre = new ArrayList<String>();
        for (GrantScript.Item it : d.getItems()) {
            if (it.isPreselected()) {
                pre.add(it.getLabel());
            }
        }
        check("DEMO: fehlende Projektrechte vorbelegt", pre.equals(Arrays.asList("CREATE VIEW", "CREATE MATERIALIZED VIEW",
                "CREATE SYNONYM", "CREATE JOB")));
        check("Oracle Text: CTXAPP vorhanden, CTX_DDL nur über Rolle", item(d, "Rolle CTXAPP").isPresent()
                && item(d, "EXECUTE auf CTXSYS.CTX_DDL").getStatus().equals("aufrufbar über Rolle – in Packages nicht wirksam"));
        check("Directories mit direkten Rechten", item(d, "READ, WRITE auf Directory CTX_DEMO_DIR").getStatus()
                .equals("direkt: READ") && item(d, "READ, WRITE auf Directory DATA_PUMP_DIR").getStatus()
                .equals("keine direkten Rechte"));
        GrantScript.Item tool = item(d, "Rolle SELECT_CATALOG_ROLE für DEMO");
        check("Für Oracle_Developer: SELECT_CATALOG_ROLE, nicht vorbelegt", tool != null && !tool.isPreselected()
                && tool.getGroup() == GrantScript.Group.TOOL);

        InfoOptions of = new InfoOptions("DEMO", false);
        FakeInfoSource fs = new FakeInfoSource();
        fs.fail("CI:sysprivs_f", 942, "ORA-00942: table or view does not exist");
        GrantScript f = GrantScript.of(InfoReader.readRights(fs, of), of, "LESER");
        boolean anyPre = false;
        for (GrantScript.Item it : f.getItems()) {
            anyPre |= it.isPreselected() && it.getGroup() == GrantScript.Group.PROJECT;
        }
        check("Fremdes Schema ohne DBA_SYS_PRIVS: nichts vorbelegt, „unbekannt“", !f.isRightsKnown() && !anyPre
                && item(f, "CREATE TABLE").getStatus().startsWith("unbekannt"));
        check("SELECT_CATALOG_ROLE für den Angemeldeten, nicht für das Schema",
                item(f, "Rolle SELECT_CATALOG_ROLE für LESER") != null
                && f.script(Collections.singletonList(item(f, "Rolle SELECT_CATALOG_ROLE für LESER")), false, T2)
                .contains("GRANT SELECT_CATALOG_ROLE TO LESER;"));

        ConnectionProfile target = profile("ALDI", "aldi", "localhost");
        ConnectionProfile sys = profile("SYSTEM", "system", "localhost");
        ConnectionProfile sysdba = profile("SYS als SYSDBA", "sys", "localhost");
        sysdba.setRole(ConnectionRole.SYSDBA);
        ConnectionProfile other = profile("SYSTEM anderswo", "system", "server2");
        check("DBA-Profil: zuerst SYSTEM auf derselben Datenbank", GrantScript.dbaProfile(Arrays.asList(target, other,
                sysdba, sys), target) == sys);
        check("DBA-Profil: sonst SYSDBA; anderer Host zählt nicht; sonst keins", GrantScript.dbaProfile(
                Arrays.asList(target, other, sysdba), target) == sysdba
                && GrantScript.dbaProfile(Arrays.asList(target, other), target) == null);
    }

    private static void testGrantDialog() throws Exception {
        System.out.println("GRANT-Dialog");
        InfoOptions od = new InfoOptions("DEMO", true);
        final GrantScript d = GrantScript.of(InfoReader.readRights(new FakeInfoSource(), od), od, "DEMO");
        ui(() -> {
            GrantDialog dlg = new GrantDialog(null, d, null);
            boolean same = true;
            for (Map.Entry<GrantScript.Item, FCheckBox> e : dlg.getBoxes().entrySet()) {
                same &= e.getValue().isSelected() == e.getKey().isPreselected()
                        && e.getValue().isEnabled() == !e.getKey().isPresent();
            }
            check("Häkchen wie vorbelegt, Vorhandenes gesperrt", same && dlg.getBoxes().size() == d.getItems().size());
            for (FCheckBox b : dlg.getBoxes().values()) {
                b.setSelected(false);
            }
            dlg.getCreateButton().doClick();
            check("Nichts gewählt: Hinweis, kein Ergebnis", dlg.getResult() == null
                    && dlg.getMessage().startsWith("Nichts gewählt"));
            dlg.getBoxes().get(item(d, "CREATE VIEW")).setSelected(true);
            dlg.getCreateButton().doClick();
            check("Wahl: genau das Angekreuzte", dlg.getResult() != null && dlg.getResult().getItems().size() == 1
                    && dlg.getResult().getItems().get(0).getLabel().equals("CREATE VIEW") && !dlg.getResult().isRevoke());
        });
        InfoOptions oa = new InfoOptions("ALDI", true);
        final GrantScript a = GrantScript.of(InfoReader.readRights(Phase30SmokeTest.aldi(), oa), oa, "ALDI");
        ui(() -> {
            GrantDialog dlg = new GrantDialog(null, a, "SYSTEM");
            check("Weitreichende Rechte: Block vorbelegt", dlg.getRevokeBox().isSelected());
            for (FCheckBox b : dlg.getBoxes().values()) {
                b.setSelected(false);
            }
            dlg.getCreateButton().doClick();
            check("Nur der Block „Optional zurücknehmen“ reicht für ein Skript", dlg.getResult() != null
                    && dlg.getResult().getItems().isEmpty() && dlg.getResult().isRevoke());
        });
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static ConnectionProfile profile(String name, String user, String host) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setHost(host);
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
        final ProfileStore store = new ProfileStore(new File(home, "mw31-conn.properties"));
        final ConnectionProfile demo = profile("DEMO lokal", "demo", "localhost");
        store.save(demo);
        final File sf = new File(home, "mw31.properties");
        final File dir = new File(home, "mw31-docs");
        dir.mkdirs();
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new Dimension(1400, 900));
            w[0].show();
            check("Befehl „GRANT-Skript …“ im Menü Verbindung, ohne Tastenkonflikt",
                    w[0].getBefehle().finde("conn.grantscript") != null && w[0].getBefehle().tastenFehler().isEmpty());
        });
        final OraSession session = cm.open(demo, "x".toCharArray());
        final ClaudeInfo ci = w[0].getClaudeInfo();
        final ClaudeInfo.Done[] done = new ClaudeInfo.Done[1];
        final ClaudeInfoDialog[] seen = new ClaudeInfoDialog[1];
        ui(() -> {
            ConnectionsView cv = w[0].getConnectionsView();
            List<String> it = items(cv.popupFor(cv.nodeAt(demo.getId())));
            check("Kontextmenü: „GRANT-Skript …“ direkt hinter „Claude-Info …“", it.contains(ConnectionsView.GRANT_SCRIPT)
                    && it.indexOf(ConnectionsView.GRANT_SCRIPT) == it.indexOf(ConnectionsView.CLAUDE_INFO) + 1);
            ci.setOpenFiles(false);
            ci.setDoneListener(x -> done[0] = x);
            ci.setAsker(dlg -> {
                seen[0] = dlg;
                dlg.setConfirmOverwrite(false);
                dlg.getDirField().setText(dir.getPath());
                dlg.getNameField().setText("Claude-Info DEMO eins");
                dlg.getCreateButton().doClick();
                return dlg.getResult();
            });
            ci.open(demo.getId(), null);
        });
        check("Erster Lauf: ohne früheren Schnappschuss, Vergleich gesperrt", waitFor(() -> done[0] != null, 20000)
                && done[0].getError() == null && !seen[0].getCompareBox().isEnabled() && done[0].getDelta() == null);
        File snapDir = InfoSnapshot.dir(demo.getId(), "DEMO");
        check("Schnappschuss gespeichert unter claudeinfo/<Profil-ID>/DEMO", done[0].getSnapshot() != null
                && done[0].getSnapshot().isFile() && done[0].getSnapshot().getParentFile().equals(snapDir)
                && InfoSnapshot.read(done[0].getSnapshot()).getInfoFile().equals("Claude-Info DEMO eins.md"));
        Thread.sleep(1100);
        done[0] = null;
        ui(() -> {
            ci.setAsker(dlg -> {
                seen[0] = dlg;
                dlg.setConfirmOverwrite(false);
                dlg.getDirField().setText(dir.getPath());
                dlg.getChangesBox().setSelected(true);
                dlg.getNameField().setText("Claude-Info DEMO zwei");
                dlg.getCreateButton().doClick();
                return dlg.getResult();
            });
            ci.open(demo.getId(), null);
        });
        check("Zweiter Lauf: Vergleich mit dem ersten vorbelegt, keine Änderungen", waitFor(() -> done[0] != null, 20000)
                && done[0].getError() == null && seen[0].getCompareBox().isEnabled() && done[0].getDelta() != null
                && done[0].getDelta().isEmpty());
        String md2 = new String(Files.readAllBytes(new File(dir, "Claude-Info DEMO zwei.md").toPath()), StandardCharsets.UTF_8);
        check("Kurzfassung geschrieben: Titel, „keine Änderungen“", md2.startsWith("# Claude-Info DEMO – Änderungen\n")
                && md2.contains("Keine Änderungen an Struktur, Code und Rechten."));
        ui(() -> check("Statuszeile nennt den Vergleich", w[0].getStatusBar().getMessage()
                .contains(" · seit ") && w[0].getStatusBar().getMessage().endsWith(": keine Änderungen")));
        check("Zwei Schnappschüsse im Ordner", InfoSnapshot.list(snapDir).size() == 2);

        // GRANT-Skript ohne DBA-Profil: Worksheet ohne Verbindung
        final GrantDialog[] gd = new GrantDialog[1];
        final int before = db.executed.size();
        ui(() -> {
            ci.setGrantAsker(dlg -> {
                gd[0] = dlg;
                for (Map.Entry<GrantScript.Item, FCheckBox> e : dlg.getBoxes().entrySet()) {
                    e.getValue().setSelected(e.getKey().getLabel().equals("CREATE VIEW"));
                }
                dlg.getCreateButton().doClick();
                return dlg.getResult();
            });
            w[0].getBefehle().finde("conn.grantscript").ausfuehren();
        });
        check("GRANT-Skript: Dialog gezeigt, Skript erzeugt", waitFor(() -> ci.getLastGrant() != null, 20000)
                && gd[0] != null && ci.getLastGrant().contains("GRANT CREATE VIEW TO DEMO;"));
        final Worksheet[] ws = new Worksheet[1];
        ui(() -> {
            ws[0] = w[0].getSheets().getActive();
            check("Worksheet mit dem Skript, ohne Verbindung (kein DBA-Profil)", ws[0] != null
                    && ws[0].getEditor().getText().contains("GRANT CREATE VIEW TO DEMO;") && ws[0].getProfileId() == null);
            check("Statuszeile: steht im Worksheet, läuft erst beim Ausführen", w[0].getStatusBar().getMessage()
                    .contains("ohne Verbindung – als DBA verbinden") && w[0].getStatusBar().getMessage()
                    .endsWith("Es läuft erst, wenn du es ausführst."));
        });
        boolean ran = false;
        synchronized (db.executed) {
            for (String q : db.executed.subList(before, db.executed.size())) {
                ran |= q.toUpperCase().contains("GRANT ") && !q.contains("/* CI:");
            }
        }
        check("Nichts ausgeführt: kein GRANT an die Datenbank", !ran);

        // mit DBA-Profil auf derselben Datenbank
        final ConnectionProfile system = profile("SYSTEM lokal", "system", "localhost");
        store.save(system);
        ci.setGrantAsker(dlg -> {
            for (Map.Entry<GrantScript.Item, FCheckBox> e : dlg.getBoxes().entrySet()) {
                e.getValue().setSelected(e.getKey().getLabel().equals("CREATE VIEW"));
            }
            dlg.getCreateButton().doClick();
            return dlg.getResult();
        });
        ui(() -> ci.grantScript(demo.getId(), null));
        check("Mit SYSTEM-Profil: Worksheet an SYSTEM gebunden", waitFor(() -> {
            Worksheet a = w[0].getSheets().getActive();
            return a != null && a != ws[0] && system.getId().equals(a.getProfileId());
        }, 20000));
        ui(() -> w[0].shutdown());
        cm.close(session);
        ui(() -> w[0].getFrame().dispose());
    }
}
