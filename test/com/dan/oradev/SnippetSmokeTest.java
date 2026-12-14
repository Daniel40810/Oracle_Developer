package com.dan.oradev;

import com.dan.oradev.app.AppIcon;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.editor.SqlEditor;
import com.dan.oradev.ps.PsSession;
import com.dan.oradev.snip.Snippet;
import com.dan.oradev.snip.SnippetInsert;
import com.dan.oradev.snip.SnippetPopup;
import com.dan.oradev.snip.SnippetStore;
import com.dan.oradev.snip.SnippetView;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.steuerhaus.thema.Thema;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.SwingUtilities;

/**
 * Smoke-Test für die Schnipsel mit Standardanweisungen (Gruppen wie im SQL
 * Developer, Sprachgerüste wie in der PowerShell ISE, Auswahl an der
 * Schreibmarke mit Strg+J) und für das Programmsymbol mit Goldkante.
 */
public final class SnippetSmokeTest {

    private static int passed;
    private static int failed;

    private SnippetSmokeTest() { }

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

    private static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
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
        final File home = Files.createTempDirectory("oradev-test-snip").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());
        Thema.LABOR.anwenden();

        testLibrary(home);
        testInsert();
        testView(home);
        testIcon();
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
        } else {
            testMainWindow(home);
        }
        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    private static Snippet find(List<Snippet> all, Snippet.Language lang, String name) {
        for (Snippet s : all) {
            if (s.getLanguage() == lang && s.getName().equals(name)) {
                return s;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Bibliothek

    private static void testLibrary(File home) {
        System.out.println("Mitgelieferte Schnipsel");
        List<Snippet> all = new SnippetStore(new File(home, "leer")).list();
        Map<String, Integer> sql = new LinkedHashMap<String, Integer>();
        Map<String, Integer> ps = new LinkedHashMap<String, Integer>();
        Set<String> names = new HashSet<String>();
        boolean unique = true;
        boolean balanced = true;
        String unbalanced = "";
        for (Snippet s : all) {
            Map<String, Integer> m = s.getLanguage() == Snippet.Language.SQL ? sql : ps;
            m.put(s.getCategory(), m.containsKey(s.getCategory()) ? m.get(s.getCategory()) + 1 : 1);
            unique &= names.add(s.getLanguage() + "|" + s.getName());
            String t = s.getText();
            boolean ok = count(t, '(') == count(t, ')') && count(t, '{') == count(t, '}') && count(t, '[') == count(t, ']');
            if (s.getLanguage() == Snippet.Language.SQL) {
                ok &= count(t, '\'') % 2 == 0;
            }
            if (!ok) {
                unbalanced += " " + s.getName();
            }
            balanced &= ok;
        }
        check("SQL nach Gruppen wie im SQL Developer: " + sql, sql.keySet().equals(new java.util.LinkedHashSet<String>(Arrays.asList(
                "Abfragen", "Daten ändern", "Tabellen und Objekte", "PL/SQL", "Zeichenfunktionen", "Zahlenfunktionen",
                "Datum und Zeit", "Umwandlung und NULL", "Aggregat und Analyse", "Pseudospalten und Hinweise", "Spatial",
                "Raster", "Oracle Text", "Dictionary", "Verwaltung"))) && sql.get("Abfragen") >= 14 && sql.get("PL/SQL") >= 18 && sql.get("Tabellen und Objekte") >= 18);
        check("PowerShell nach Gruppen: " + ps, ps.keySet().equals(new java.util.LinkedHashSet<String>(Arrays.asList(
                "Sprache", "Daten und Text", "Datenbank", "Oracle am Rechner", "Dateien und System"))) && ps.get("Sprache") >= 20);
        check("Jeder Name kommt je Sprache nur einmal vor; Klammern und Hochkommas gehen auf" + unbalanced, unique && balanced);

        boolean ise = true;
        for (String n : new String[] {"Kommentarblock", "if", "if-else", "switch", "for", "foreach", "while", "do-while", "do-until",
            "function", "Cmdlet (erweiterte Funktion)", "Cmdlet (erweiterte Funktion) – vollständig", "try-catch-finally",
            "try-finally"}) {
            Snippet s = find(all, Snippet.Language.POWERSHELL, n);
            ise &= s != null && s.getCategory().equals("Sprache");
        }
        check("Die Sprachgerüste der PowerShell ISE sind da (if, switch, for, foreach, while, do, function, Cmdlet, try)", ise);
        boolean standard = true;
        for (String n : new String[] {"SELECT", "JOIN", "LEFT JOIN", "GROUP BY mit HAVING", "INSERT", "UPDATE", "DELETE", "MERGE",
            "CREATE TABLE", "CREATE INDEX", "CREATE VIEW", "CREATE SEQUENCE", "Anonymer Block", "Cursor-FOR-Schleife", "Prozedur",
            "Funktion", "Package", "Trigger", "SUBSTR", "NVL", "TO_CHAR (Zahl)", "ROW_NUMBER", "LISTAGG", "ADD_MONTHS"}) {
            standard &= find(all, Snippet.Language.SQL, n) != null;
        }
        check("Die Standardanweisungen und -funktionen von SQL und PL/SQL sind da", standard);

        boolean statements = true;
        boolean inline = true;
        String odd = "";
        for (Snippet s : all) {
            if (s.getLanguage() != Snippet.Language.SQL) {
                continue;
            }
            String c = s.getCategory();
            if (!s.isInline() && (c.equals("Abfragen") || c.equals("Daten ändern") || c.equals("Tabellen und Objekte")
                    || c.equals("Dictionary"))) {
                List<SqlStatement> list = SqlScriptSplitter.split(s.getText());
                boolean ok = !list.isEmpty() && (s.getText().endsWith(";\n") || s.getText().endsWith("/\n"));
                for (SqlStatement st : list) {
                    ok &= st.getKind() != SqlStatement.Kind.SQLPLUS;
                }
                if (!ok) {
                    odd += " " + s.getName();
                }
                statements &= ok;
            }
            if (s.isInline()) {
                inline &= !s.getText().contains("\n") && !s.getText().trim().endsWith(";");
            }
        }
        check("Anweisungen sind vollständig und ausführbar gegliedert" + odd, statements);
        check("Funktionen, Formate und Hinweise sind Ausdrücke für mitten in der Zeile, ohne Semikolon", inline
                && find(all, Snippet.Language.SQL, "SUBSTR").getText().equals("SUBSTR(text, 1, 10)"));
        Snippet seq = find(all, Snippet.Language.SQL, "Tabelle mit Sequence und Trigger");
        check("Der Schlüssel der Beispieltabelle kommt aus Sequence und Trigger", seq != null && seq.getText().contains("CREATE SEQUENCE")
                && seq.getText().contains(":NEW.id := tabelle_seq.NEXTVAL") && !seq.getText().toUpperCase().contains("IDENTITY")
                && SqlScriptSplitter.split(seq.getText()).size() == 3);
    }

    // ------------------------------------------------------------------ Einfügen

    private static void testInsert() throws Exception {
        System.out.println("Einfügen an der Schreibmarke");
        final List<Snippet> all = new SnippetStore(new File("gibt-es-nicht-oradev")).list();
        ui(() -> {
            SqlEditor ed = new SqlEditor();
            ed.setText("function Test {\n    \n}\n");
            ed.setCaretPosition("function Test {\n    ".length());
            SnippetInsert.into(ed, find(all, Snippet.Language.POWERSHELL, "foreach"));
            check("Ein Gerüst übernimmt die Einrückung der Zeile", ed.getText().equals(
                    "function Test {\n    foreach ($item in $collection) {\n        \n    }\n\n}\n"));
            check("Die Schreibmarke steht danach im Rumpf des Gerüsts", ed.getCaretPosition()
                    == "function Test {\n    foreach ($item in $collection) {\n        ".length());

            ed.setText("SELECT  FROM dual");
            ed.setCaretPosition(7);
            SnippetInsert.into(ed, find(all, Snippet.Language.SQL, "NVL"));
            check("Ein Ausdruck landet mitten in der Zeile, die Schreibmarke dahinter",
                    ed.getText().equals("SELECT NVL(wert, ersatz) FROM dual") && ed.getCaretPosition() == 24);

            ed.setText("    ");
            ed.setCaretPosition(4);
            SnippetInsert.into(ed, find(all, Snippet.Language.POWERSHELL, "Here-String"));
            check("Ein Here-String wird nicht eingerückt, sonst endete er nicht", ed.getText().contains("\n\"@\n"));

            ed.setText("alt");
            ed.select(0, 3);
            SnippetInsert.into(ed, find(all, Snippet.Language.SQL, "COMMIT"));
            check("Eine Auswahl wird ersetzt", ed.getText().equals("COMMIT;\n"));
        });
    }

    // ------------------------------------------------------------------ Ansicht

    private static void testView(File home) throws Exception {
        System.out.println("Schnipsel-Ansicht");
        final File dir = new File(home, "eigene");
        final SnippetStore store = new SnippetStore(dir);
        ui(() -> {
            SnippetView v = new SnippetView(store);
            v.setSize(320, 700);
            List<String> groups = v.getGroups();
            check("Die Gruppenauswahl: alle, dann SQL und PowerShell mit ihren Gruppen (" + groups.size() + " Einträge)",
                    groups.get(0).equals(SnippetView.ALL) && groups.get(1).equals("SQL – alle") && groups.get(2).equals("SQL – Abfragen")
                    && groups.contains("SQL – PL/SQL") && groups.contains("PowerShell – alle") && groups.contains("PowerShell – Sprache")
                    && !groups.contains(Snippet.OWN) && groups.size() == 1 + 1 + 15 + 1 + 5);
            int total = v.getShownCount();
            v.setGroup("SQL – Zeichenfunktionen");
            boolean only = v.getShownCount() >= 12 && v.getShownCount() < total;
            for (int i = 0; i < v.getShownCount(); i++) {
                only &= v.getShown(i).getCategory().equals("Zeichenfunktionen") && v.getShown(i).getLanguage() == Snippet.Language.SQL;
            }
            check("Eine Gruppe zeigt nur ihre Schnipsel", only && v.getGroup().equals("SQL – Zeichenfunktionen"));
            check("Unten steht der Text des gewählten Schnipsels", v.getSelected() != null
                    && v.getPreviewText().equals(v.getSelected().getText()) && v.getPreviewText().equals("SUBSTR(text, 1, 10)"));
            v.setFilterText("regexp");
            check("Das Suchfeld sucht innerhalb der Gruppe", v.getShownCount() == 3 && v.getShown(0).getName().equals("REGEXP_LIKE"));
            v.setFilterText("");
            v.setGroup("PowerShell – alle");
            boolean psOnly = v.getShownCount() >= 50;
            for (int i = 0; i < v.getShownCount(); i++) {
                psOnly &= v.getShown(i).getLanguage() == Snippet.Language.POWERSHELL;
            }
            check("„PowerShell – alle“ zeigt alle Gruppen dieser Sprache", psOnly);
            try {
                store.save("Mein Join", Snippet.Language.SQL, "-- zwei Tabellen\nSELECT 1 FROM dual;\n");
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
            v.reload();
            check("Eigene Schnipsel bekommen eine eigene Gruppe; die gewählte Gruppe bleibt", v.getGroups().contains(Snippet.OWN)
                    && v.getGroup().equals("PowerShell – alle"));
            v.setGroup(Snippet.OWN);
            check("und stehen dort mit ihrer Beschreibung", v.getShownCount() == 1 && v.getShown(0).getName().equals("Mein Join")
                    && v.getShown(0).getCategory().equals(Snippet.OWN) && v.getShown(0).getDescription().equals("zwei Tabellen"));
            BufferedImage img = new BufferedImage(320, 700, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = img.createGraphics();
            v.setGroup(SnippetView.ALL);
            v.doLayout();
            v.paint(g);
            g.dispose();
            check("Die Ansicht lässt sich zeichnen", img.getRGB(160, 300) != 0);
        });
    }

    // ------------------------------------------------------------------ Symbol

    private static boolean goldish(int rgb) {
        int r = rgb >> 16 & 0xFF;
        int g = rgb >> 8 & 0xFF;
        int b = rgb & 0xFF;
        return r > 150 && g > 100 && g < r && b < g - 30;
    }

    private static void testIcon() {
        System.out.println("Programmsymbol");
        BufferedImage big = AppIcon.paint(256);
        int gold = 0;
        for (int x = 0; x < 256; x++) {
            gold += goldish(big.getRGB(x, 128)) ? 1 : 0;
        }
        check("Dunkle Kachel mit abgerundeten Ecken und Goldkante links und rechts", (big.getRGB(0, 0) >>> 24) == 0
                && (big.getRGB(128, 128) >>> 24) == 255 && goldish(big.getRGB(12, 128)) && goldish(big.getRGB(243, 128))
                && gold >= 8);
        boolean all = true;
        for (AppIcon.Style st : AppIcon.Style.values()) {
            for (int size : new int[] {16, 24, 32, 48, 256}) {
                BufferedImage img = AppIcon.paint(size, st);
                int opaque = 0;
                boolean edge = false;
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        opaque += (img.getRGB(x, y) >>> 24) > 200 ? 1 : 0;
                        edge |= goldish(img.getRGB(x, y));
                    }
                }
                all &= opaque > size * size * 0.8 && edge;
            }
        }
        check("Alle drei Entwürfe zeichnen sich in jeder Größe, auch klein mit Goldkante", all);
        check("Für Fenster und Taskleiste gibt es neun Größen von 16 bis 256", AppIcon.images().size() == 9
                && AppIcon.images().get(0).getWidth() == 16 && AppIcon.images().get(8).getWidth() == 256);
    }

    // ------------------------------------------------------------------ Hauptfenster

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        final FakeDb db = new FakeDb();
        final ConnectionManager cm = new ConnectionManager((url, props) -> db.connection());
        final ProfileStore store = new ProfileStore(new File(home, "mws-conn.properties"));
        final ConnectionProfile demo = new ConnectionProfile();
        demo.setName("DEMO lokal");
        demo.setService("pdborcl");
        demo.setUser("demo");
        store.save(demo);
        final MainWindow[] w = new MainWindow[1];
        ui(() -> {
            w[0] = new MainWindow(new Settings(new File(home, "mws.properties")), store, new MemoryPasswordVault(), cm,
                    new PsSession(Collections.singletonList(Phase6SmokeTest.fake())));
            w[0].getFrame().setPreferredFrameSize(new java.awt.Dimension(1340, 840));
            w[0].show();
            check("Strg+J wählt an der Schreibmarke, Strg+Umschalt+J öffnet die Ansicht; kein Tastenkonflikt",
                    "ctrl J".equals(w[0].getBefehle().finde("snip.insert").taste)
                    && "ctrl shift J".equals(w[0].getBefehle().finde("view.snippets").taste)
                    && w[0].getBefehle().tastenFehler().isEmpty());
            check("Das Fenster trägt das Programmsymbol", w[0].getFrame().getIconImages().size() == 9);
            w[0].getBefehle().finde("snip.insert").ausfuehren();
            check("Ohne Editor öffnet Strg+J die Ansicht mit allen Schnipseln", w[0].getSnippetPopup() == null
                    && w[0].getDock().isOpen(MainWindow.VIEW_SNIPPETS) && w[0].getDock().getZoneOf(MainWindow.VIEW_SNIPPETS) == DockZone.LEFT);
        });
        ui(() -> {
            w[0].getBefehle().finde("sheet.new").ausfuehren();
            w[0].getSheets().getActive().getEditor().setText("BEGIN\n    \nEND;\n");
            w[0].getSheets().getActive().getEditor().setCaretPosition("BEGIN\n    ".length());
            w[0].getBefehle().finde("snip.insert").ausfuehren();
        });
        ui(() -> { });
        ui(() -> {
            SnippetPopup p = w[0].getSnippetPopup();
            boolean sqlOnly = p != null && p.getShownCount() >= 150;
            for (int i = 0; p != null && i < p.getShownCount(); i++) {
                sqlOnly &= p.getShown(i).getLanguage() == Snippet.Language.SQL;
            }
            check("Im Worksheet zeigt Strg+J die SQL-Schnipsel an der Schreibmarke", sqlOnly);
            if (p == null) {
                return;
            }
            java.awt.Point caret = new java.awt.Point(0, 0);
            SwingUtilities.convertPointToScreen(caret, w[0].getSheets().getActive().getEditor().getTextComponent());
            check("Die Auswahl steht unter der Zeile der Schreibmarke, innerhalb des Bildschirms", p.getBounds().y > caret.y
                    && p.getBounds().y < caret.y + 120 && p.getBounds().x >= 0);
            p.setFilterText("cursor");
            check("Tippen sucht; Treffer im Namen stehen vorn, daneben der Text: " + p.getShown(0).getName(),
                    p.getShown(0).getName().equals("Cursor-FOR-Schleife") && p.getSelected() == p.getShown(0)
                    && p.getPreviewText().startsWith("FOR r IN (SELECT id, name FROM tabelle"));
            p.insertSelected();
            String text = w[0].getSheets().getActive().getEditor().getText();
            check("Enter fügt eingerückt ein und schließt die Auswahl", w[0].getSnippetPopup() == null
                    && text.equals("BEGIN\n    FOR r IN (SELECT id, name FROM tabelle WHERE bedingung) LOOP\n"
                            + "        DBMS_OUTPUT.PUT_LINE(r.id || ': ' || r.name);\n    END LOOP;\n\nEND;\n")
                    && w[0].getStatusBar().getMessage().contains("Cursor-FOR-Schleife"));
        });
        ui(() -> {
            w[0].getBefehle().finde("ps.new").ausfuehren();
            w[0].getBefehle().finde("snip.insert").ausfuehren();
        });
        ui(() -> { });
        ui(() -> {
            SnippetPopup p = w[0].getSnippetPopup();
            boolean psOnly = p != null && p.getShownCount() >= 50;
            for (int i = 0; p != null && i < p.getShownCount(); i++) {
                psOnly &= p.getShown(i).getLanguage() == Snippet.Language.POWERSHELL;
            }
            check("Im PowerShell-Skript zeigt Strg+J die PowerShell-Schnipsel, die Sprachgerüste zuerst", psOnly
                    && p.getShown(0).getCategory().equals("Sprache"));
            if (p == null) {
                return;
            }
            p.setFilterText("for");
            check("„for“ findet for und foreach zuerst", p.getShown(0).getName().equals("for") && p.getShown(1).getName().equals("foreach"));
            p.setFilterText("try-catch");
            p.insertSelected();
            check("und das Gerüst steht im Skript", w[0].getPsManager().getActive().getEditor().getText().startsWith("try {\n    1 / 0\n} catch [DivideByZeroException] {"));
            w[0].getBefehle().finde("snip.insert").ausfuehren();
            w[0].getBefehle().finde("snip.insert").ausfuehren();
            check("Strg+J ein zweites Mal schließt die Auswahl wieder", w[0].getSnippetPopup() == null);
            w[0].getBefehle().finde("view.snippets").ausfuehren();
            SnippetView sv = w[0].getSnippetView();
            sv.setGroup("SQL – Daten ändern");
            sv.setFilterText("merge");
            int sheets = w[0].getSheets().getWorksheets().size();
            sv.insertSelected();
            check("Aus der Ansicht landet ein SQL-Schnipsel bei aktivem PowerShell-Skript in einem neuen Worksheet",
                    w[0].getSheets().getWorksheets().size() == sheets + 1
                    && w[0].getSheets().getActive().getEditor().getText().startsWith("MERGE INTO ziel z"));
            w[0].shutdown();
        });
    }
}
