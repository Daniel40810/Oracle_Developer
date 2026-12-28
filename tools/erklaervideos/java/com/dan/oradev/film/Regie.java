package com.dan.oradev.film;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JScrollBar;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.MenuSelectionManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.text.JTextComponent;
import javax.swing.tree.DefaultMutableTreeNode;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.tiles.TileKey;

/**
 * Regie der Erklärvideos: startet das Programm, bedient es mit Maus und Tastatur und nimmt nach jedem Schritt ein Bild
 * des Fensters auf. Die Antworten der Datenbank kommen aus dem {@link Mitschnitt}, siehe {@link Abspieler}.
 *
 * <p>Aufgenommen wird nicht der Bildschirm, sondern das Fenster malt sich {@link #MASS}-fach vergrößert in ein Bild
 * (3072 × 1728 bei 1536 × 864). Mauszeiger, Zoom, Untertitel und Ton setzt danach der Schnitt
 * ({@code tools/erklaervideos/schnitt.py}).</p>
 *
 * <p>Eine Folge ist eine Unterklasse mit {@link #drehen()}. Ausgabe: {@code platten/*.jpg} und {@code aufnahme.json} im
 * Ordner aus {@code -Dfilm.ziel}.</p>
 */
abstract class Regie {

    /** Vergrößerung der Aufnahme gegenüber der Oberfläche. */
    static final int MASS = 2;
    static final int BREITE = 1536;
    static final int HOEHE = 864;
    /** Bilder je Sekunde. */
    static final int TAKT = 30;

    private final File ziel;
    /** Der Heimordner für diese Aufnahme. */
    protected final File heim;
    private final ExecutorService schreiber = Executors.newFixedThreadPool(2);
    private final Map<String, Rectangle> orte = new LinkedHashMap<>();
    private final Map<String, Integer> reihen = new LinkedHashMap<>();
    private Robot robot;
    protected Abspieler datenbank;
    /** Antwortet dem Lese-Benutzer des Cockpits; {@code null}, wenn die Folge ihn nicht braucht. */
    protected Abspieler monitor;
    protected MainWindow programm;
    protected javax.swing.JFrame fenster;
    protected ConnectionManager verbindungen;
    protected final ConnectionProfile profil = profil("film", "CTX_DEMO", "ctx_demo");
    protected final ConnectionProfile monitorProfil = profil("monitor", "ORADEV_MON", "oradev_mon");
    /** Ob Kacheln aufgezeichnet sind; sonst zeichnet die Karte ihre eigene Küstenlinie. */
    private boolean mitKacheln;
    /** Alle Kacheln, die die Karte in dieser Folge brauchte. */
    private final java.util.Set<String> kacheln = new java.util.TreeSet<>();

    Regie(File ziel, File heim) {
        this.ziel = ziel;
        this.heim = heim;
    }

    /** Der Ordner dieser Folge. */
    protected File ausgabe() {
        return ziel;
    }

    /** Die Schritte und Bilder dieser Folge. */
    abstract void drehen() throws Exception;

    static void start(Callable<Regie> r) throws Exception {
        int ende = 1;
        try {
            Regie x = r.call();
            x.aufbauen();
            x.drehen();
            x.abschliessen();
            ende = 0;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        System.exit(ende);
    }

    static File ordner(String property) {
        String p = System.getProperty(property);
        if (p == null || p.isBlank()) {
            throw new IllegalArgumentException("-D" + property + " fehlt");
        }
        File f = new File(p);
        f.mkdirs();
        return f;
    }

    private void aufbauen() throws Exception {
        new File(ziel, "platten").mkdirs();
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        Locale.setDefault(Locale.GERMANY);
        ToolTipManager.sharedInstance().setEnabled(false);
        robot = new Robot();
        robot.setAutoDelay(4);
        robot.mouseMove(BREITE / 2, HOEHE - 2);
        File daten = new File(System.getProperty("film.werkzeug", "tools/erklaervideos"), "daten");
        datenbank = new Abspieler(dateien(daten, mitschnitte()));
        monitor = mitschnitteMonitor().isEmpty() ? null : new Abspieler(dateien(daten, mitschnitteMonitor()));
        System.setProperty(AppPaths.PROP_HOME, new File(heim, ".oracle_developer").getPath());
        kachelnBereitlegen(new File(daten, "kacheln"));
        ProfileStore ablage = new ProfileStore(AppPaths.file("connections.properties"));
        ablage.save(profil);
        MemoryPasswordVault tresor = new MemoryPasswordVault();
        tresor.store(profil.getId(), "film".toCharArray());
        if (monitor != null) {
            ablage.save(monitorProfil);
            tresor.store(monitorProfil.getId(), "film".toCharArray());
        }
        for (ConnectionProfile p : weitere()) {
            ablage.save(p);
            tresor.store(p.getId(), "film".toCharArray());
        }
        verbindungen = new ConnectionManager((url, props) -> antwortet(props.getProperty("user", "")).verbindung());
        Settings einstellungen = new Settings();
        einstellungen(einstellungen);
        edt(() -> {
            programm = new MainWindow(einstellungen, ablage, tresor, verbindungen);
            programm.getFrame().setPreferredFrameSize(new java.awt.Dimension(BREITE, HOEHE));
            programm.show();
            programm.getFrame().setBounds(0, 0, BREITE, HOEHE);
            fenster = programm.getFrame();
        });
        ruhe(1500);
        parken();
    }

    /** Weitere Verbindungen, die das Programm in dieser Folge schon kennt. */
    protected List<ConnectionProfile> weitere() {
        return List.of();
    }

    /** Wer diesem Benutzer antwortet, wenn er sich anmeldet. */
    protected Abspieler antwortet(String benutzer) throws java.sql.SQLException {
        return monitor != null && monitorProfil.getUser().equalsIgnoreCase(benutzer) ? monitor : datenbank;
    }

    /** Einstellungen, mit denen das Programm in dieser Folge startet. */
    protected void einstellungen(Settings s) {
    }

    /** Die aufgezeichneten Kacheln kommen in den Zwischenspeicher des Programms und gelten dort lange; ins Netz geht der Film nicht. */
    private void kachelnBereitlegen(File von) throws IOException {
        File nach = new File(AppPaths.dataDir(), "kacheln/osm");
        mitKacheln = von.isDirectory();
        if (!mitKacheln) {
            return;
        }
        try (java.util.stream.Stream<java.nio.file.Path> alle = Files.walk(von.toPath())) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) alle.filter(x -> x.toString().endsWith(".png"))::iterator) {
                java.nio.file.Path ziel = nach.toPath().resolve(von.toPath().relativize(p).toString());
                Files.createDirectories(ziel.getParent());
                Files.copy(p, ziel, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(ziel.resolveSibling(ziel.getFileName().toString().replace(".png", ".meta")), "expires=" + (System.currentTimeMillis() + 90L * 24 * 3600 * 1000) + "\n");
            }
        }
    }

    /** Die Dateien, aus denen die Datenbank dieser Folge antwortet. */
    protected List<String> mitschnitte() {
        return List.of("mitschnitt.jsonl");
    }

    /** Die Dateien, aus denen der Lese-Benutzer des Cockpits Antworten bekommt; leer, wenn die Folge ihn nicht zeigt. */
    protected List<String> mitschnitteMonitor() {
        return List.of();
    }

    private static File[] dateien(File ordner, List<String> namen) {
        return namen.stream().map(n -> new File(ordner, n)).toArray(File[]::new);
    }

    /** Das Verbindungsprofil, das im Film zu sehen ist. Ein echtes Passwort braucht es nicht: Es antwortet der Mitschnitt. */
    protected static ConnectionProfile profil(String kennung, String name, String benutzer) {
        ConnectionProfile p = new ConnectionProfile(kennung);
        p.setName(name);
        p.setHost("localhost");
        p.setPort(1521);
        p.setService("PDBORCL");
        p.setUser(benutzer);
        p.setSavePassword(true);
        return p;
    }

    private void abschliessen() throws Exception {
        schreiber.shutdown();
        schreiber.awaitTermination(5, TimeUnit.MINUTES);
        StringBuilder s = new StringBuilder("{\n  \"mass\": ").append(MASS).append(",\n  \"breite\": ").append(BREITE).append(",\n  \"hoehe\": ")
                .append(HOEHE).append(",\n  \"reihen\": {");
        String trenn = "\n";
        for (Map.Entry<String, Integer> e : reihen.entrySet()) {
            s.append(trenn).append("    \"").append(e.getKey()).append("\": ").append(e.getValue());
            trenn = ",\n";
        }
        s.append("\n  },\n  \"orte\": {");
        trenn = "\n";
        for (Map.Entry<String, Rectangle> e : orte.entrySet()) {
            Rectangle r = e.getValue();
            s.append(trenn).append(String.format(Locale.ROOT, "    \"%s\": [%d, %d, %d, %d]", e.getKey(), r.x, r.y, r.width, r.height));
            trenn = ",\n";
        }
        s.append("\n  }\n}\n");
        Files.write(new File(ziel, "aufnahme.json").toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println(reihen.values().stream().mapToInt(Integer::intValue).sum() + " Bilder, " + orte.size() + " Orte");
        if (!kacheln.isEmpty()) {
            Files.write(new File(ziel, "kacheln.txt").toPath(), kacheln, StandardCharsets.UTF_8);
        }
        datenbank.fehlt().forEach(x -> System.out.println("NICHT IM MITSCHNITT: " + x));
        if (monitor != null) {
            monitor.fehlt().forEach(x -> System.out.println("NICHT IM MITSCHNITT (Cockpit): " + x));
        }
    }

    // ------------------------------------------------------------------ Programm

    /** Verbindet wie ein Klick auf die Karte der Startseite, ohne ihn zu zeigen. */
    protected void verbinden() throws Exception {
        verbinden(profil);
    }

    protected void verbinden(ConnectionProfile p) throws Exception {
        edt(() -> programm.connect(p));
        bis(() -> verbindungen.getActive() != null && verbindungen.getActive().getProfile().getId().equals(p.getId()));
        ruhig();
        ruhe(5000); // die Meldung oben rechts verschwindet von selbst
    }

    protected void befehl(String kennung) throws Exception {
        edt(() -> programm.getBefehle().finde(kennung).ausfuehren());
        ruhig();
    }

    /** Die Fläche eines Reiters in einer Zone des Fensters. */
    protected Rectangle dockreiter(String titel) throws Exception {
        for (JTabbedPane t : holen(() -> alle(fenster, JTabbedPane.class))) {
            int i = holen(() -> t.isShowing() ? t.indexOfTab(titel) : -1);
            if (i >= 0) {
                return holen(() -> flaeche(t, t.getBoundsAt(i)));
            }
        }
        throw new IllegalArgumentException("Kein Reiter " + titel);
    }

    /** Wartet, bis die Sitzung nichts mehr zu tun hat und alles angezeigt ist. */
    protected void ruhig() throws Exception {
        for (int ruhig = 0; ruhig < 4;) {
            boolean frei = holen(() -> {
                OraSession s = verbindungen.getActive();
                SqlRunner r = s == null ? null : programm.getSheets().runner(s.getProfile().getId());
                return r == null || !r.isBusy();
            });
            ruhig = frei ? ruhig + 1 : 0;
            ruhe(40);
        }
        ruhe(250);
    }

    /** Wartet, bis die Karte alle Kacheln hat, die sie für dieses Bild braucht, und merkt sich, welche das sind. */
    protected void karteFertig() throws Exception {
        com.dan.oradev.tiles.Basemap b = programm.getMapView().getModel().getBasemap();
        for (int i = 0; i < (mitKacheln && !Boolean.getBoolean("film.probe") ? 60 : 1); i++) { // im Probedreh zählt nur die Liste
            foto();
            List<TileKey> braucht = teil(b, "lastKeys");
            for (TileKey k : braucht) {
                kacheln.add(k.getZ() + "/" + k.getX() + "/" + k.getY());
            }
            if (!b.isEnabled() || braucht.stream().allMatch(k -> !k.isValid() || b.image(k) != null)) {
                return;
            }
            ruhe(100);
        }
        if (mitKacheln) {
            System.out.println("Karte: Kacheln fehlen noch");
        }
    }

    // ------------------------------------------------------------------ Aufnehmen

    /** Ein Bild des ruhenden Fensters unter diesem Namen. */
    protected void bild(String name) throws Exception {
        reihen.put(name, 0);
        aufnehmen(name);
        System.out.println("Bild " + name);
    }

    /** Noch ein Bild an eine Reihe, die schon läuft. */
    protected void anhaengen(String name) throws Exception {
        aufnehmen(name);
    }

    private void aufnehmen(String name) throws Exception {
        BufferedImage b = foto();
        int nr = reihen.merge(name, 1, Integer::sum);
        File f = new File(new File(ziel, "platten"), String.format("%s_%03d.jpg", name, nr));
        schreiber.submit(() -> {
            ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (OutputStream o = Files.newOutputStream(f.toPath()); ImageOutputStream io = ImageIO.createImageOutputStream(o)) {
                ImageWriteParam p = w.getDefaultWriteParam();
                p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(0.95f);
                w.setOutput(io);
                w.write(null, new IIOImage(b, null, null), p);
            } catch (IOException x) {
                x.printStackTrace();
            } finally {
                w.dispose();
            }
        });
    }

    /** Hauptfenster und alles, was darüber offen ist, vergrößert gemalt. */
    private BufferedImage foto() throws Exception {
        BufferedImage b = new BufferedImage(BREITE * MASS, HOEHE * MASS, BufferedImage.TYPE_3BYTE_BGR);
        holen(() -> {
            Graphics2D g = b.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(new Color(0x07101A));
            g.fillRect(0, 0, b.getWidth(), b.getHeight());
            g.scale(MASS, MASS);
            malen(g, fenster);
            // erst, was über dem Hauptfenster aufklappt, dann die Dialoge, darüber deren Auswahllisten
            for (int ebene = 0; ebene < 3; ebene++) {
                for (Window w : Window.getWindows()) {
                    int e = w instanceof Dialog ? 1 : w.getOwner() instanceof Dialog ? 2 : 0;
                    if (w.isShowing() && w != fenster && e == ebene) {
                        malen(g, w);
                    }
                }
            }
            g.dispose();
            return null;
        });
        return b;
    }

    private static void malen(Graphics2D g, Window w) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.translate(w.getX(), w.getY());
        if (w instanceof RootPaneContainer c) {
            JRootPane r = c.getRootPane();
            g2.translate(r.getX(), r.getY());
            r.paint(g2);
        } else {
            w.paint(g2);
        }
        g2.dispose();
    }

    // ------------------------------------------------------------------ Orte

    /** Merkt sich eine Fläche in Koordinaten des Fensters. */
    protected void ort(String name, Rectangle r) {
        orte.put(name, r);
    }

    protected Rectangle ort(String name, Component c) throws Exception {
        Rectangle r = flaeche(c, null);
        ort(name, r);
        return r;
    }

    /** Ein Punkt in einem Bauteil, als Fläche ohne Ausdehnung. */
    protected Rectangle punkt(String name, Component c, double x, double y) throws Exception {
        Rectangle r = flaeche(c, new Rectangle((int) Math.round(x), (int) Math.round(y), 0, 0));
        ort(name, r);
        return r;
    }

    /** Die Fläche eines Bauteils oder eines Teils davon auf dem Schirm (gleich Fenster: Es beginnt bei 0, 0). */
    protected static Rectangle flaeche(Component c, Rectangle teil) throws Exception {
        return holen(() -> {
            Rectangle r = teil == null ? new Rectangle(0, 0, c.getWidth(), c.getHeight()) : new Rectangle(teil);
            Point p = c.getLocationOnScreen();
            r.translate(p.x, p.y);
            return r;
        });
    }

    /** Alle Bauteile dieser Klasse unter {@code c}. */
    protected static <T extends Component> List<T> alle(Container c, Class<T> k) {
        List<T> l = new ArrayList<>();
        for (Component x : c.getComponents()) {
            if (k.isInstance(x)) {
                l.add(k.cast(x));
            }
            if (x instanceof Container y) {
                l.addAll(alle(y, k));
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ Bedienen

    /** Wartet, bis ein anderes Fenster als dieses oben liegt. */
    protected Window naechstes(Window bisher) throws Exception {
        for (int i = 0; i < 200; i++) {
            Window w = holen(Regie::dialog);
            if (w != bisher) {
                ruhe(500);
                return w;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("Es kommt kein anderes Fenster");
    }

    /** Wartet, bis eine Bedingung im Oberflächen-Thread gilt. */
    protected void bis(java.util.concurrent.Callable<Boolean> bedingung) throws Exception {
        for (int i = 0; i < 1200; i++) {
            if (holen(bedingung)) {
                ruhe(300);
                return;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("Darauf wartet die Regie vergeblich");
    }

    /** Der sichtbare Knopf im obersten Fenster, sonst im Hauptfenster, dessen Aufschrift so beginnt. */
    protected Component knopf(String anfang) throws Exception {
        return holen(() -> alle(dialog() == null ? fenster : (Container) dialog(), AbstractButton.class).stream()
                .filter(b -> b.isShowing() && b.getText() != null && b.getText().startsWith(anfang)).findFirst().orElseThrow());
    }

    /** Stellt den Mauszeiger an den unteren Rand, wo er nichts berührt. */
    protected void parken() throws Exception {
        robot.mouseMove(BREITE / 2, HOEHE - 2);
        ruhe(120);
        ruhig();
    }

    /** Klickt an der Stelle, an der der Mauszeiger steht. */
    protected void druecke() throws Exception {
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        ruhe(120);
        ruhig();
    }

    /** Ein Schritt einer Bewegung: vom Anteil {@code von} bis zum Anteil {@code bis} des ganzen Weges. */
    protected interface Schritt {
        void gehe(double von, double bis) throws Exception;
    }

    /**
     * Eine Bewegung von {@code sekunden} Dauer, Bild für Bild: weich anfahren, weich anhalten. Das erste Bild zeigt den
     * Anfang, das letzte das Ende; dieselbe Kurve fährt {@code Film.zieh} im Schnitt.
     */
    protected void fahrt(String name, double sekunden, Schritt schritt) throws Exception {
        int n = (int) Math.round(sekunden * TAKT);
        reihen.put(name, 0);
        double vorher = 0;
        for (int i = 0; i <= n; i++) {
            double q = (double) i / n;
            double p = q * q * (3 - 2 * q);
            if (i > 0) {
                schritt.gehe(vorher, p);
            }
            vorher = p;
            ruhe(30);
            karteFertig();
            aufnehmen(name);
        }
        System.out.println("Fahrt " + name + ": " + (n + 1));
    }

    /** Zieht mit gedrückter Maustaste von einer Stelle zur anderen; die Stellen heißen NAME_von und NAME_bis. */
    protected void ziehe(String name, Point von, Point bis, double sekunden) throws Exception {
        ort(name + "_von", new Rectangle(von.x, von.y, 0, 0));
        ort(name + "_bis", new Rectangle(bis.x, bis.y, 0, 0));
        robot.mouseMove(von.x, von.y);
        ruhe(300);
        bild("vor_" + name);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        fahrt(name, sekunden, (a, b) -> robot.mouseMove((int) Math.round(von.x + (bis.x - von.x) * b), (int) Math.round(von.y + (bis.y - von.y) * b)));
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        ruhe(400);
        ruhig();
        karteFertig();
    }

    /** Vergrößert mit dem Mausrad; die Stelle heißt NAME_hier. */
    protected void rolle(String name, Component c, double x, double y, double rasten, double sekunden) throws Exception {
        Rectangle r = punkt(name + "_hier", c, x, y);
        robot.mouseMove(r.x, r.y);
        ruhe(300);
        fahrt(name, sekunden, (a, b) -> edt(() -> c.dispatchEvent(new java.awt.event.MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0,
                (int) Math.round(x), (int) Math.round(y), r.x, r.y, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 0, rasten * (b - a)))));
    }

    /** Drückt eine Taste, wie sie auf der Tastatur liegt. */
    protected void taste(int taste) throws Exception {
        robot.keyPress(taste);
        robot.keyRelease(taste);
        ruhe(150);
        ruhig();
    }

    /** Zeigt auf ein Bauteil, nimmt das auf (vor_NAME), klickt und nimmt das Ergebnis auf (NAME); merkt sich die Stelle. */
    protected void anklicken(String name, Component c) throws Exception {
        anklicken(name, flaeche(c, null));
    }

    protected void anklicken(String name, Rectangle r) throws Exception {
        ort(name, r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(450);
        bild("vor_" + name);
        druecke();
        ruhe(350);
        bild(name);
    }

    /** Wie {@link #anklicken}, mit Doppelklick. */
    protected void doppelt(String name, Rectangle r) throws Exception {
        ort(name, r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(450);
        bild("vor_" + name);
        for (int i = 0; i < 2; i++) {
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
            ruhe(40);
        }
        ruhig();
        ruhe(350);
        bild(name);
    }

    /** Klickt eine Pille an, zum Beispiel die Diagrammart. */
    protected void pille(String name, com.dan.oradev.meta.PillBar pillen, String titel) throws Exception {
        anklicken(name, holen(() -> {
            for (int i = 0; i < pillen.getPillCount(); i++) {
                if (titel.equals(pillen.getLabel(i))) {
                    return flaeche(pillen, pillen.getPillBounds(i));
                }
            }
            throw new IllegalArgumentException(titel);
        }));
    }

    /** Öffnet ein Menü der Menüzeile (NAME) und wählt einen Eintrag (EINTRAG). */
    protected void menuezeile(String name, String menue, String eintrag, String text) throws Exception {
        JMenu m = holen(() -> alle(fenster, JMenu.class).stream().filter(x -> menue.equals(x.getText())).findFirst().orElseThrow());
        anklicken(name, m);
        anklicken(eintrag, holen(() -> java.util.Arrays.stream(m.getMenuComponents()).filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
                .filter(x -> text.equals(x.getText())).findFirst().orElseThrow()));
    }

    /** Rechtsklick (vor_NAME, NAME mit offenem Menü), dann den Eintrag wählen (EINTRAG_zeig, EINTRAG). */
    protected void menue(String name, Rectangle r, String eintrag, String text) throws Exception {
        ort(name, r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(450);
        bild("vor_" + name);
        robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
        ruhe(500);
        bild(name);
        JMenuItem p = holen(() -> {
            for (Object o : MenuSelectionManager.defaultManager().getSelectedPath()) {
                if (o instanceof JPopupMenu m) {
                    for (Component c : m.getComponents()) {
                        if (c instanceof JMenuItem i && text.equals(i.getText())) {
                            return i;
                        }
                    }
                }
            }
            throw new IllegalArgumentException("Nicht im Menü: " + text);
        });
        anklicken(eintrag, p);
    }

    /** Rollt weich um so viele Bildpunkte; der Zeiger steht dabei an der Stelle NAME_hier. */
    protected void rollbalken(String name, Component ueber, JScrollBar balken, int weg, double sekunden) throws Exception {
        Rectangle r = holen(() -> flaeche(ueber, null));
        Rectangle hier = new Rectangle(r.x + r.width / 2, r.y + r.height / 2, 0, 0);
        ort(name + "_hier", hier);
        robot.mouseMove(hier.x, hier.y);
        ruhe(300);
        int von = holen(balken::getValue);
        fahrt(name, sekunden, (a, b) -> edt(() -> balken.setValue(von + (int) Math.round(weg * b))));
    }

    /** Eine Reihe von Bildern im Takt des Films; {@code je} stellt vor jedem die Uhr weiter, von Sekunde zu Sekunde (etwa für Wellen). */
    protected void lauf(String name, double sekunden, Schritt je) throws Exception {
        int n = (int) Math.round(sekunden * TAKT);
        reihen.put(name, 0);
        for (int i = 0; i < n; i++) {
            je.gehe((double) i / TAKT, (double) (i + 1) / TAKT);
            aufnehmen(name);
        }
        System.out.println("Lauf " + name + ": " + n);
    }

    /** Schließt alle Fenster über dem Hauptfenster. */
    protected void schliessen() throws Exception {
        edt(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof Dialog && w.isVisible()) {
                    w.dispose();
                }
            }
        });
        ruhe(150);
        ruhig();
    }

    /** Das oberste Fenster über dem Hauptfenster. */
    protected static Window dialog() {
        Window oben = null;
        for (Window w : Window.getWindows()) {
            if (w instanceof Dialog && w.isShowing()) {
                oben = w;
            }
        }
        return oben;
    }

    /** Tippt an der Schreibmarke in dieses Feld; nach jedem Zeichen ein Bild der Reihe NAME. */
    protected void tippe(String name, JTextComponent feld, String text) throws Exception {
        reihen.put(name, 0);
        edt(feld::requestFocusInWindow);
        ruhe(150);
        for (int i = 0; i < text.length(); i++) {
            String zeichen = text.substring(i, i + 1);
            edt(() -> feld.replaceSelection(zeichen));
            ruhe(60);
            aufnehmen(name);
        }
        System.out.println("Getippt " + name + ": " + text);
    }

    /** Wie {@link #tippe}, für lange Texte: mehrere Zeichen je Bild. */
    protected void schreibe(String name, JTextComponent feld, String text, int zeichen) throws Exception {
        reihen.put(name, 0);
        edt(() -> {
            feld.setText("");
            feld.requestFocusInWindow();
        });
        ruhe(150);
        for (int i = 0; i < text.length(); i += zeichen) {
            String stueck = text.substring(i, Math.min(text.length(), i + zeichen));
            edt(() -> feld.replaceSelection(stueck));
            ruhe(60);
            aufnehmen(name);
        }
        System.out.println("Geschrieben " + name + ": " + reihen.get(name) + " Bilder");
    }

    protected interface Stueck {
        void tu(int nr) throws Exception;
    }

    /** So viele Bilder der Reihe NAME, vor jedem ein Schritt. */
    protected void reihe(String name, int anzahl, Stueck je) throws Exception {
        reihen.put(name, 0);
        for (int i = 0; i < anzahl; i++) {
            je.tu(i);
            ruhe(60);
            aufnehmen(name);
        }
        System.out.println("Reihe " + name + ": " + anzahl + " Bilder");
    }

    /** Drückt Strg und diese Taste in diesem Feld. */
    protected void strg(Component feld, int taste) throws Exception {
        edt(feld::requestFocusInWindow);
        ruhe(150);
        robot.keyPress(KeyEvent.VK_CONTROL);
        robot.keyPress(taste);
        robot.keyRelease(taste);
        robot.keyRelease(KeyEvent.VK_CONTROL);
        ruhe(150);
        ruhig();
    }

    /** Drückt die Eingabetaste in diesem Feld. */
    protected void robotEnter(Component feld) throws Exception {
        edt(feld::requestFocusInWindow);
        ruhe(150);
        robot.keyPress(KeyEvent.VK_ENTER);
        robot.keyRelease(KeyEvent.VK_ENTER);
        ruhe(150);
        ruhig();
    }

    /** Der Eintrag einer Auswahlliste, dessen Text so beginnt. */
    protected static Object eintrag(JComboBox<?> box, String anfang) throws Exception {
        return holen(() -> {
            for (int i = 0; i < box.getItemCount(); i++) {
                if (String.valueOf(box.getItemAt(i)).startsWith(anfang)) {
                    return box.getItemAt(i);
                }
            }
            throw new IllegalArgumentException(anfang + " steht nicht zur Wahl");
        });
    }

    /** Die Fläche eines Reiters. */
    protected static Rectangle reiter(JTabbedPane reiter, String titel) throws Exception {
        return holen(() -> flaeche(reiter, reiter.getBoundsAt(reiter.indexOfTab(titel))));
    }

    /** Die Zeile eines Baums, deren Eintrag das erfüllt, in Sicht gerollt. */
    protected static Rectangle zweig(JTree baum, Predicate<Object> eintrag) throws Exception {
        int nr = holen(() -> {
            for (int i = 0; i < baum.getRowCount(); i++) {
                if (eintrag.test(((DefaultMutableTreeNode) baum.getPathForRow(i).getLastPathComponent()).getUserObject())) {
                    return i;
                }
            }
            throw new IllegalArgumentException("Steht nicht im Baum");
        });
        edt(() -> baum.scrollRowToVisible(nr));
        ruhe(100);
        return holen(() -> flaeche(baum, baum.getRowBounds(nr).intersection(baum.getVisibleRect())));
    }

    /** Der Schalter mit dieser Aufschrift. */
    protected static <T extends AbstractButton> T schalter(Container in, String text, Class<T> art) throws Exception {
        return holen(() -> alle(in, art).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow());
    }

    /** Die Fläche einer Zeile einer Tabelle, über alle Spalten. */
    protected static Rectangle tabellenzeile(JTable t, int zeile) throws Exception {
        return holen(() -> {
            Rectangle r = t.getCellRect(zeile, 0, true).union(t.getCellRect(zeile, t.getColumnCount() - 1, true));
            return flaeche(t, r.intersection(t.getVisibleRect()));
        });
    }

    /** Wählt in einer Auswahlliste: aufklappen (NAME_auf), auf den Eintrag zeigen (NAME_zeig), nehmen (NAME). */
    protected void waehle(String name, JComboBox<?> box, Object eintrag) throws Exception {
        anklicken(name + "_auf", box);
        JList<?> liste = holen(() -> ((ComboPopup) box.getUI().getAccessibleChild(box, 0)).getList());
        Rectangle r = holen(() -> {
            for (int i = 0; i < liste.getModel().getSize(); i++) {
                if (String.valueOf(liste.getModel().getElementAt(i)).equals(String.valueOf(eintrag))) {
                    liste.ensureIndexIsVisible(i);
                    return flaeche(liste, liste.getCellBounds(i, i));
                }
            }
            throw new IllegalArgumentException(eintrag + " steht nicht zur Wahl");
        });
        ort(name + "_eintrag", r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(300);
        bild(name + "_zeig");
        druecke();
        parken(); // sonst leuchtet auf, was nach dem Zuklappen unter dem Zeiger liegt
        ruhe(300);
        bild(name);
    }

    /** Ein Bauteil, das das Programm für sich behält. */
    @SuppressWarnings("unchecked")
    protected static <T> T teil(Object von, String name) throws Exception {
        return (T) feld(von.getClass(), name).get(von);
    }

    private static Field feld(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException x) {
                // weiter oben suchen
            }
        }
        throw new NoSuchFieldException(name);
    }

    // ------------------------------------------------------------------ Warten

    protected static void ruhe(long ms) throws Exception {
        Thread.sleep(ms);
        edt(() -> { });
    }

    protected static void edt(Runnable r) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeAndWait(r);
        }
    }

    protected static <T> T holen(Callable<T> c) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return c.call();
        }
        Object[] o = new Object[1];
        Exception[] f = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                o[0] = c.call();
            } catch (Exception x) {
                f[0] = x;
            }
        });
        if (f[0] != null) {
            throw f[0];
        }
        @SuppressWarnings("unchecked")
        T t = (T) o[0];
        return t;
    }
}
