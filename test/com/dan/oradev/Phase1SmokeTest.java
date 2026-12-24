package com.dan.oradev;

import com.dan.ficons.FIcon;
import com.dan.ficons.custom.FIconCustomLog;
import com.dan.ficons.custom.FIconCustomPlug;
import com.dan.ficons.custom.FIconCustomUnplug;
import com.dan.oradev.app.AppLog;
import com.dan.oradev.app.CommandBar;
import com.dan.oradev.app.LogView;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.app.StartView;
import com.dan.oradev.app.StatusBar;
import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionForm;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionRole;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.MemoryPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.conn.TnsNamesParser;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.fstyle.FTheme;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Thema;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileWriter;
import java.io.Writer;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Smoke-Test für Phase 1. Läuft ohne Datenbank und ohne Bildschirm; mit
 * Bildschirm prüft er zusätzlich das Hauptfenster. Unter Windows geht der
 * Passwort-Test durch die echte DPAPI.
 *
 * <p>Start: {@code java -cp build/classes;build/test/classes;lib/* com.dan.oradev.Phase1SmokeTest}</p>
 */
public final class Phase1SmokeTest {

    private static int passed;
    private static int failed;

    private Phase1SmokeTest() { }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + what);
        } else {
            failed++;
            System.out.println("  FEHLER " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        final File home = Files.createTempDirectory("oradev-test").toFile();
        System.setProperty(AppPaths.PROP_HOME, home.getPath());

        testSettings(home);
        testProfiles(home);
        testTnsNames();
        testVault(home);
        testConnectionManager();
        testCommands();
        testIcons();
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                try {
                    testDock(home);
                    testPainting(home);
                    if (GraphicsEnvironment.isHeadless()) {
                        System.out.println("  --    Hauptfenster übersprungen (kein Bildschirm)");
                    } else {
                        testMainWindow(home);
                    }
                } catch (Exception ex) {
                    ex.printStackTrace();
                    check("Oberflächen-Tests ohne Ausnahme", false);
                }
            }
        });

        System.out.println();
        System.out.println(passed + " bestanden, " + failed + " fehlgeschlagen");
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ Ablage

    private static void testSettings(File home) throws Exception {
        System.out.println("Einstellungen");
        File f = new File(home, "s.properties");
        Settings s = new Settings(f);
        s.putInt("a", 7);
        s.putDouble("b", 0.25);
        s.put("c", "Maritim");
        s.save();
        Settings r = new Settings(f);
        check("Werte überleben Speichern und Laden",
                r.getInt("a", 0) == 7 && r.getDouble("b", 0) == 0.25 && "Maritim".equals(r.get("c", "")));
        check("Fehlende und kaputte Werte fallen auf den Standard", r.getInt("x", 3) == 3
                && r.getDouble("c", 1.5) == 1.5);
        check("Datenverzeichnis folgt oradev.home", AppPaths.dataDir().equals(home));
    }

    private static ConnectionProfile profile(String name, String user, ConnectionRole role) {
        ConnectionProfile p = new ConnectionProfile();
        p.setName(name);
        p.setHost("localhost");
        p.setPort(1521);
        p.setService("pdborcl");
        p.setUser(user);
        p.setRole(role);
        return p;
    }

    private static void testProfiles(File home) throws Exception {
        System.out.println("Profile");
        ConnectionProfile demo = profile("DEMO lokal", "demo", ConnectionRole.DEFAULT);
        check("Service-URL", "jdbc:oracle:thin:@//localhost:1521/pdborcl".equals(demo.buildUrl()));
        demo.setSid(true);
        demo.setService("orcl");
        check("SID-URL", "jdbc:oracle:thin:@localhost:1521:orcl".equals(demo.buildUrl()));
        demo.setSid(false);
        demo.setService("pdborcl");
        ConnectionProfile sys = profile("SYS", "sys", ConnectionRole.SYSDBA);
        check("Kurzform mit Rolle", "SYS@PDBORCL (SYSDBA)".equals(sys.shortLabel()));
        check("Unvollständiges Profil wird gemeldet", new ConnectionProfile().validate() != null);
        check("FDAL-Konfiguration für Standard-Profil", demo.toFDbConfig("x").getUrl().equals(demo.buildUrl()));
        boolean refused = false;
        try {
            sys.toFDbConfig("x");
        } catch (IllegalStateException ex) {
            refused = true;
        }
        check("FDAL-Konfiguration lehnt SYSDBA ab", refused);

        File f = new File(home, "c.properties");
        ProfileStore store = new ProfileStore(f);
        demo.setColorHex("#C9A227");
        demo.setSavePassword(true);
        store.save(demo);
        store.save(sys);
        ProfileStore again = new ProfileStore(f);
        ConnectionProfile back = again.find(demo.getId());
        check("Profile überleben Neuladen", again.list().size() == 2 && back != null
                && back.getName().equals("DEMO lokal") && back.getColorHex().equals("#C9A227")
                && back.isSavePassword() && again.find(sys.getId()).getRole() == ConnectionRole.SYSDBA);
        check("Liste ist nach Namen sortiert", again.list().get(0).getName().equals("DEMO lokal"));
        boolean dup = false;
        try {
            again.save(profile("demo LOKAL", "x", ConnectionRole.DEFAULT));
        } catch (IllegalArgumentException ex) {
            dup = true;
        }
        check("Doppelter Name wird abgelehnt", dup);
        back.setName("DEMO neu");
        again.save(back);
        check("Speichern mit gleicher Id ersetzt", again.list().size() == 2
                && again.find(demo.getId()).getName().equals("DEMO neu"));
        check("Löschen", again.delete(sys.getId()) && new ProfileStore(f).list().size() == 1);
        boolean pwKey = false;
        for (String line : new String(Files.readAllBytes(f.toPath()), "ISO-8859-1").split("\\r?\\n")) {
            if (line.toLowerCase().matches("[^#=]*\\.password\\s*=.*")) {
                pwKey = true;
            }
        }
        check("Profil-Datei enthält kein Passwort-Feld", !pwKey);
    }

    private static void testTnsNames() {
        System.out.println("tnsnames.ora");
        String text = "# Kommentar\n"
                + "LISTENER_ORCL =\n  (ADDRESS = (PROTOCOL = TCP)(HOST = Dan40810)(PORT = 1521))\n\n"
                + "ORACLR_CONNECTION_DATA =\n  (DESCRIPTION =\n    (ADDRESS_LIST =\n"
                + "      (ADDRESS = (PROTOCOL = IPC)(KEY = EXTPROC1521))\n    )\n"
                + "    (CONNECT_DATA =\n      (SID = CLRExtProc)\n      (PRESENTATION = RO)\n    )\n  )\n\n"
                + "ORCL =\n  (DESCRIPTION =\n    (ADDRESS = (PROTOCOL = TCP)(HOST = Dan40810)(PORT = 1521))\n"
                + "    (CONNECT_DATA =\n      (SERVER = DEDICATED)\n      (SERVICE_NAME = orcl)\n    )\n  )\n\n"
                + "PDBORCL =\n  (DESCRIPTION =\n    (ADDRESS = (PROTOCOL = TCP)(HOST = localhost)(PORT = 1521))\n"
                + "    (CONNECT_DATA =\n      (SERVER = DEDICATED)\n      (SERVICE_NAME = pdborcl)\n    )\n  )\n"
                + "ALT, ALT2 = (DESCRIPTION=(ADDRESS=(PROTOCOL=TCP)(HOST=db1)(PORT=1522))(CONNECT_DATA=(SID=XE)))\n";
        List<TnsNamesParser.TnsEntry> e = TnsNamesParser.parse(text);
        List<String> names = new ArrayList<String>();
        for (TnsNamesParser.TnsEntry x : e) {
            names.add(x.getAlias());
        }
        check("TCP-Einträge gefunden, IPC und Listener übersprungen: " + names,
                names.equals(Arrays.asList("ORCL", "PDBORCL", "ALT", "ALT2")));
        check("Host, Port und Service gelesen", e.get(1).getHost().equals("localhost") && e.get(1).getPort() == 1521
                && e.get(1).getService().equals("pdborcl") && !e.get(1).isSid());
        check("SID-Eintrag erkannt", e.get(2).isSid() && e.get(2).getService().equals("XE")
                && e.get(2).getPort() == 1522);
        ConnectionProfile p = e.get(1).toProfile("demo");
        check("Eintrag wird zum Profil", p.getName().equals("DEMO@PDBORCL") && p.validate() == null);
        check("Leere Datei ergibt leere Liste", TnsNamesParser.parse("").isEmpty());
        String base = System.getenv("ORACLE_BASE");
        if (base != null && new File(base).isDirectory()) {
            List<File> found = TnsNamesParser.locateCandidates();
            boolean sample = false;
            for (File f : found) {
                sample |= f.getPath().toLowerCase().contains("sample");
            }
            check("tnsnames.ora unter ORACLE_BASE gefunden, Beispiel-Ordner ausgelassen: " + found,
                    !found.isEmpty() && !sample);
        }
    }

    private static void testVault(File home) throws Exception {
        System.out.println("Passwort-Ablage");
        PasswordVault mem = new MemoryPasswordVault();
        mem.store("a", "geheim".toCharArray());
        check("Speicher-Ablage", Arrays.equals(mem.load("a"), "geheim".toCharArray()) && mem.load("b") == null);
        mem.remove("a");
        check("Speicher-Ablage vergisst", mem.load("a") == null);

        boolean windows = System.getProperty("os.name", "").toLowerCase().startsWith("windows");
        if (!windows) {
            // Ohne Windows prüft ein Stellvertreter-Programm wenigstens den Datenweg über die Standardeingabe.
            File fake = new File(home, "fake-ps.sh");
            try (Writer w = new FileWriter(fake)) {
                w.write("#!/bin/sh\nread line\ncase \"$4\" in\n"
                        + "  *ConvertFrom-SecureString*) echo \"ENC$line\" ;;\n"
                        + "  *) echo \"${line#ENC}\" ;;\nesac\n");
            }
            fake.setExecutable(true);
            System.setProperty(DpapiPasswordVault.PROP_POWERSHELL, fake.getPath());
        }
        File vf = new File(home, "vault.properties");
        DpapiPasswordVault vault = new DpapiPasswordVault(vf);
        char[] secret = "Pässwört §1 äöü".toCharArray();
        vault.store("id-1", secret);
        String onDisk = new String(Files.readAllBytes(vf.toPath()), "ISO-8859-1");
        check((windows ? "DPAPI" : "Datenweg") + ": Klartext steht nicht in der Datei", !onDisk.contains("sswört")
                && !onDisk.contains("Pässwört"));
        check((windows ? "DPAPI" : "Datenweg") + ": Passwort mit Umlauten kommt unverändert zurück",
                Arrays.equals(new DpapiPasswordVault(vf).load("id-1"), secret));
        vault.remove("id-1");
        check("Entfernen", new DpapiPasswordVault(vf).load("id-1") == null);
        if (!windows) {
            System.clearProperty(DpapiPasswordVault.PROP_POWERSHELL);
        }
    }

    // ------------------------------------------------------------------ Verbindungen

    /** Verbindung, die nichts tut, aber Schließen und Rollback mitzählt. */
    private static final class FakeConnection implements InvocationHandler {
        boolean closed;
        int rollbacks;
        boolean autoCommit = true;

        Connection proxy() {
            return (Connection) Proxy.newProxyInstance(Phase1SmokeTest.class.getClassLoader(),
                    new Class<?>[] {Connection.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
            String n = m.getName();
            if (n.equals("isClosed")) {
                return closed;
            }
            if (n.equals("close")) {
                closed = true;
                return null;
            }
            if (n.equals("rollback")) {
                rollbacks++;
                return null;
            }
            if (n.equals("setAutoCommit")) {
                autoCommit = (Boolean) a[0];
                return null;
            }
            if (n.equals("isValid")) {
                return !closed;
            }
            if (n.equals("createStatement")) {
                throw new SQLException("Stellvertreter ohne SQL");
            }
            Class<?> r = m.getReturnType();
            if (r == boolean.class) {
                return false;
            }
            if (r == int.class) {
                return 0;
            }
            return null;
        }
    }

    private static void testConnectionManager() throws Exception {
        System.out.println("Verbindungsmanager");
        final List<Properties> seen = new ArrayList<Properties>();
        final List<FakeConnection> made = new ArrayList<FakeConnection>();
        ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) throws SQLException {
                if (url.contains("kaputt")) {
                    throw new SQLException("ORA-12514: Listener kennt den Dienst nicht\nZweite Zeile");
                }
                Properties copy = new Properties();
                copy.putAll(props);
                seen.add(copy);
                FakeConnection fc = new FakeConnection();
                made.add(fc);
                return fc.proxy();
            }
        });
        final List<String> events = new ArrayList<String>();
        mgr.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession s) {
                events.add("auf:" + s.getProfile().getName() + ":" + SwingUtilities.isEventDispatchThread());
            }

            @Override
            public void sessionClosed(OraSession s) {
                events.add("zu:" + s.getProfile().getName());
            }

            @Override
            public void activeSessionChanged(OraSession s) {
                events.add("aktiv:" + (s == null ? "-" : s.getProfile().getName()));
            }
        });

        ConnectionProfile demo = profile("DEMO", "demo", ConnectionRole.DEFAULT);
        ConnectionProfile sys = profile("SYS", "sys", ConnectionRole.SYSDBA);
        OraSession s1 = mgr.open(demo, "pw1".toCharArray());
        check("Sitzung offen, Ereignisse auf dem EDT: " + events,
                events.equals(Arrays.asList("auf:DEMO:true", "aktiv:DEMO")) && mgr.getActive() == s1);
        check("Autocommit ist aus", !made.get(0).autoCommit);
        check("Standard-Profil ohne internal_logon", seen.get(0).getProperty("internal_logon") == null
                && "demo".equals(seen.get(0).getProperty("user")) && "pw1".equals(seen.get(0).getProperty("password")));
        OraSession s2 = mgr.open(sys, "pw2".toCharArray());
        check("SYSDBA setzt internal_logon", "sysdba".equals(seen.get(1).getProperty("internal_logon")));
        check("Zweites Öffnen desselben Profils liefert dieselbe Sitzung",
                mgr.open(demo, null) == s1 && made.size() == 2 && mgr.getActive() == s1);
        check("Sitzung lebt und beschreibt sich", s1.isAlive() && s1.describe().startsWith("DEMO@PDBORCL"));

        events.clear();
        mgr.close(s1);
        check("Schließen rollt zurück, schließt und meldet: " + events, made.get(0).closed
                && made.get(0).rollbacks == 1 && events.equals(Arrays.asList("zu:DEMO", "aktiv:SYS"))
                && !mgr.isConnected(demo.getId()) && mgr.getActive() == s2);
        mgr.closeAll();
        check("Alles geschlossen", mgr.getSessions().isEmpty() && mgr.getActive() == null && made.get(1).closed);

        ConnectionProfile bad = profile("Kaputt", "x", ConnectionRole.DEFAULT);
        bad.setService("kaputt");
        String msg = "";
        try {
            mgr.open(bad, "x".toCharArray());
        } catch (SQLException ex) {
            msg = ConnectionManager.describeError(ex);
        }
        check("Fehler kommt als erste Zeile an: " + msg, msg.equals("ORA-12514: Listener kennt den Dienst nicht")
                && mgr.getSessions().isEmpty());
        check("Verbindungskennung des Treibers wird ausgeblendet", ConnectionManager.describeError(
                new SQLException("ORA-12541: Cannot connect. (CONNECTION_ID=abc==)")).equals("ORA-12541: Cannot connect."));
        OraSession s3 = mgr.open(demo, "x".toCharArray());
        int before = events.size();
        mgr.shutdown();
        check("Programmende schließt ohne Ereignisse", made.get(made.size() - 1).closed && mgr.getSessions().isEmpty()
                && mgr.getActive() == null && events.size() == before && !s3.isAlive());
        check("Probe-Verbindung wird wieder geschlossen", mgr.test(demo, "x".toCharArray()).startsWith("DEMO@PDBORCL")
                && made.get(made.size() - 1).closed && mgr.getSessions().isEmpty());

        // Echter Oracle-Treiber gegen einen Port, auf dem nichts lauscht
        ConnectionManager real = new ConnectionManager();
        real.setConnectTimeoutMs(2000);
        ConnectionProfile nowhere = profile("Nirgendwo", "demo", ConnectionRole.DEFAULT);
        nowhere.setHost("127.0.0.1");
        nowhere.setPort(1);
        String realMsg = null;
        try {
            real.open(nowhere, "x".toCharArray());
        } catch (SQLException ex) {
            realMsg = ConnectionManager.describeError(ex);
        }
        check("Oracle-Treiber meldet unerreichbare Datenbank: " + realMsg, realMsg != null);
    }

    private static void testCommands() {
        System.out.println("Befehle");
        final int[] runs = {0};
        final boolean[] open = {false};
        Befehle reg = new Befehle();
        reg.neu("a", "Datei", "Neu", "ctrl N", new Runnable() {
            @Override
            public void run() {
                runs[0]++;
            }
        });
        reg.neu("b", "Ausführen", "Skript ausführen", "F5", new Runnable() {
            @Override
            public void run() {
                runs[0] += 10;
            }
        }).wenn(new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return open[0];
            }
        });
        reg.finde("a").ausfuehren();
        reg.finde("b").ausfuehren();
        check("Befehl läuft, gesperrter Befehl nicht", runs[0] == 1);
        open[0] = true;
        reg.finde("b").ausfuehren();
        check("Freigegebener Befehl läuft", runs[0] == 11);
        check("Suche der Befehlspalette findet nach Wortanfang", reg.suche("skr").size() == 1
                && reg.suche("skr").get(0).kennung.equals("b") && reg.tastenFehler().isEmpty());
    }

    private static void testIcons() {
        System.out.println("Icons");
        FIcon[] icons = {new FIconCustomPlug(), new FIconCustomUnplug(), new FIconCustomLog()};
        boolean allOk = true;
        for (FIcon ic : icons) {
            for (int d : new int[] {16, 32, 48}) {
                BufferedImage img = ic.toImage(d);
                int opaque = 0;
                for (int y = 0; y < d; y++) {
                    for (int x = 0; x < d; x++) {
                        if ((img.getRGB(x, y) >>> 24) > 8) {
                            opaque++;
                        }
                    }
                }
                if (opaque < 10) {
                    allOk = false;
                }
            }
        }
        check("Drei eigene Glyphs malen in 16, 32 und 48 px", allOk);
    }

    // ------------------------------------------------------------------ Oberfläche

    private static void layoutTree(Component c) {
        c.doLayout();
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                layoutTree(child);
            }
        }
    }

    private static BufferedImage paint(Component c, int w, int h) {
        c.setSize(w, h);
        layoutTree(c);
        layoutTree(c);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    private static int colors(BufferedImage img) {
        HashSet<Integer> set = new HashSet<Integer>();
        for (int y = 0; y < img.getHeight(); y += 3) {
            for (int x = 0; x < img.getWidth(); x += 3) {
                set.add(img.getRGB(x, y));
            }
        }
        return set.size();
    }

    private static void testDock(File home) throws Exception {
        System.out.println("Dock");
        Thema.LABOR.anwenden();
        DockPane dock = new DockPane();
        final List<String> events = new ArrayList<String>();
        final List<String> selected = new ArrayList<String>();
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                events.add("zu:" + view.getId() + ":" + zone);
            }

            @Override
            public void viewMoved(DockView view, DockZone from, DockZone to) {
                events.add("zieh:" + view.getId() + ":" + from + ">" + to);
            }

            @Override
            public void viewSelected(DockView view, DockZone zone) {
                selected.add(view.getId());
            }
        });
        dock.addView(new DockView("baum", "Baum", new JPanel(), null, true), DockZone.LEFT);
        dock.addView(new DockView("start", "Start", new JPanel(), null, true), DockZone.CENTER);
        dock.addView(new DockView("log", "Protokoll", new JPanel(), null, true), DockZone.BOTTOM);
        paint(dock, 1200, 700);
        check("Drei Zonen belegt", dock.getViews(DockZone.LEFT).size() == 1 && dock.getViews(DockZone.CENTER).size() == 1
                && dock.getViews(DockZone.BOTTOM).size() == 1 && dock.getViews(DockZone.RIGHT).isEmpty());
        check("Gleiche Id wird nicht doppelt eingehängt", addAgain(dock) && dock.getViews(DockZone.LEFT).size() == 1);

        check("Verschieben per Aufruf", dock.moveView("log", DockZone.RIGHT) && dock.getZoneOf("log") == DockZone.RIGHT
                && dock.getViews(DockZone.BOTTOM).isEmpty() && events.contains("zieh:log:BOTTOM>RIGHT"));
        paint(dock, 1200, 700);

        // Tab auf den unteren Fangstreifen ziehen: die leere Zone "Unten" entsteht neu
        dock.simulateDragForTest("log", new Point(600, 680));
        check("Tab-Ziehen in die leere Zone unten", dock.getZoneOf("log") == DockZone.BOTTOM
                && events.contains("zieh:log:RIGHT>BOTTOM"));
        paint(dock, 1200, 700);
        // Tab auf die belegte linke Zone ziehen
        dock.simulateDragForTest("log", new Point(60, 300));
        check("Tab-Ziehen in die belegte Zone links", dock.getZoneOf("log") == DockZone.LEFT
                && dock.getViews(DockZone.LEFT).size() == 2 && dock.getSelectedView(DockZone.LEFT).getId().equals("log"));
        selected.clear();
        check("Nach vorn holen meldet die Auswahl", dock.showView("baum")
                && dock.getSelectedView(DockZone.LEFT).getId().equals("baum") && selected.contains("baum"));
        dock.setViewTitle("baum", "* Baum");
        check("Tab-Titel ändern", "* Baum".equals(dock.getViewTitle("baum")));
        dock.setCloseGuard(new DockPane.CloseGuard() {
            @Override
            public boolean mayClose(DockView view) {
                return false;
            }
        });
        check("Programmatisches Schließen fragt den Wächter nicht", dock.isOpen("log"));
        dock.setCloseGuard(null);

        check("Schließen per Aufruf", dock.removeView("log") && !dock.isOpen("log") && events.contains("zu:log:LEFT"));
        check("Mitte bleibt stehen, wenn sie leer wird", dock.removeView("start") && paintOk(dock));

        File f = new File(home, "dock.properties");
        Settings s = new Settings(f);
        dock.saveState(s);
        s.save();
        narrowTabs();
        check("Zone einer Ansicht wird gemerkt", DockPane.storedZone(new Settings(f), "baum", DockZone.RIGHT) == DockZone.LEFT
                && DockPane.storedZone(new Settings(f), "unbekannt", DockZone.RIGHT) == DockZone.RIGHT);
    }

    /** Zu viele Reiter für die Zone: Rollpfeile im Thema, Kreuz beim Reiter, der Klick aufs Kreuz trifft. */
    private static void narrowTabs() {
        DockPane dock = new DockPane();
        for (String t : new String[] {"Verbindungen", "Diagramm", "Historie", "Protokoll"}) {
            dock.addView(new DockView(t, t, new JPanel(), null, true), DockZone.CENTER);
        }
        dock.setSize(300, 200);
        layoutDeep(dock);
        javax.swing.JTabbedPane tabs = find(dock, javax.swing.JTabbedPane.class);
        List<javax.swing.JButton> arrows = new ArrayList<javax.swing.JButton>();
        for (Component c : tabs.getComponents()) {
            if (c instanceof javax.swing.JButton && c.isVisible()) {
                arrows.add((javax.swing.JButton) c);
            }
        }
        boolean ours = arrows.size() == 2;
        for (javax.swing.JButton b : arrows) {
            BufferedImage img = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            b.paint(g);
            g.dispose();
            int rim = img.getRGB(b.getWidth() / 2, 4);
            ours &= ((rim >> 16) & 255) < 90 && ((rim >> 8) & 255) < 90; // hell wie im Look-and-Feel wäre über 200
        }
        check("Passen die Reiter nicht nebeneinander, erscheinen zwei Rollpfeile in den Farben des Themas", ours);
        int before = tabs.getBoundsAt(2).x;
        for (javax.swing.JButton b : arrows) {
            if (b.isEnabled()) {
                b.doClick(0);
                break;
            }
        }
        java.awt.Rectangle rolled = tabs.getBoundsAt(2);
        BufferedImage img = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        dock.paint(g);
        g.dispose();
        check("Ein Rollpfeil verschiebt die Reiter; die Lage für die Maus stimmt auch nach dem Malen", rolled.x != before
                && tabs.getBoundsAt(2).equals(rolled) && tabs.indexAtLocation(rolled.x + rolled.width / 2, rolled.y + rolled.height / 2) == 2);
        // Das Kreuz: helle Striche rechts neben dem Namen, dort wo der Klick es erwartet
        int bright = 0;
        for (int x = rolled.x + rolled.width - 24; x < rolled.x + rolled.width - 4; x++) {
            for (int y = rolled.y + 8; y < rolled.y + rolled.height - 8; y++) {
                int rgb = x >= 0 && x < 300 ? img.getRGB(x, y) : 0;
                bright += ((rgb >> 8) & 255) > 100 ? 1 : 0;
            }
        }
        check("Das Schließen-Kreuz rollt mit seinem Reiter mit: " + bright, bright > 8);
    }

    /** Bauteile mit festen Labor-Farben folgen dem Thema; eigene Farben bleiben, und Labor ist danach wieder wie vorher. */
    private static void tintParts() {
        com.dan.ftextfield.FTextfield field = new com.dan.ftextfield.FTextfield();
        com.dan.ftable.FTable table = new com.dan.ftable.FTable();
        com.dan.fscrollpane.FScrollPane scroll = new com.dan.fscrollpane.FScrollPane(table);
        com.dan.fcheckbox.FCheckBox box = new com.dan.fcheckbox.FCheckBox();
        com.dan.fbutton.FButton button = new com.dan.fbutton.FButton();
        java.awt.Color own = new java.awt.Color(0xE5566B);
        box.setLiquidColorTop(own);
        JPanel all = new JPanel();
        for (Component c : new Component[] {field, scroll, box, button}) {
            all.add(c);
        }
        String before = "" + field.getGlassRim() + field.getTextColor() + field.getPlaceholderColor() + table.getAccentColor()
                + table.getHeaderTopColor() + table.getRowColorB() + scroll.getAccentColor() + scroll.getRimColor() + button.getLiquidColorTop();
        com.dan.oradev.app.ThemeTint.tint(all);
        java.awt.Color gold = Thema.NAUTIK.primaer;
        check("Textfeld, Tabelle, Rollfläche und Knopf tragen in Nautik Gold", field.getLiquidColorTop().equals(gold)
                && table.getAccentColor().equals(gold) && scroll.getAccentColor().equals(gold) && button.getLiquidColorTop().equals(gold)
                && field.getGlassRim().getRed() == Thema.NAUTIK.glasRand.getRed());
        check("Eine Farbe mit eigener Bedeutung bleibt", box.getLiquidColorTop().equals(own));
        Thema.LABOR.anwenden();
        com.dan.oradev.app.ThemeTint.tint(all);
        check("Zurück in Labor sind alle Farben wie vorher", before.equals("" + field.getGlassRim() + field.getTextColor()
                + field.getPlaceholderColor() + table.getAccentColor() + table.getHeaderTopColor() + table.getRowColorB()
                + scroll.getAccentColor() + scroll.getRimColor() + button.getLiquidColorTop()));
        Thema.NAUTIK.anwenden();
        com.dan.ftextfield.FTextfield late = new com.dan.ftextfield.FTextfield();
        javax.swing.JWindow window = new javax.swing.JWindow();
        window.add(late);
        window.setSize(120, 40);
        window.setVisible(true);
        check("Was später erscheint, ist beim ersten Bild schon gefärbt", late.getLiquidColorTop().equals(gold));
        window.dispose();
    }

    /** Swing malt Rollbalken hell; die der Befehlspalette folgen dem Thema. */
    private static boolean darkPaletteBars() {
        int dark = 0;
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            javax.swing.JScrollPane pane = w instanceof com.dan.steuerhaus.ui.Befehlspalette ? find(w, javax.swing.JScrollPane.class) : null;
            if (pane != null) {
                java.awt.Color c = pane.getVerticalScrollBar().getBackground();
                if (Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())) > 90
                        || !(pane.getVerticalScrollBar().getUI() instanceof com.dan.fscrollpane.FScrollBarUI)) {
                    return false;
                }
                dark++;
            }
        }
        return dark > 0;
    }

    private static void layoutDeep(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container) {
                layoutDeep((Container) child);
            }
        }
    }

    private static <T> T find(Container c, Class<T> kind) {
        for (Component child : c.getComponents()) {
            if (kind.isInstance(child)) {
                return kind.cast(child);
            }
            T t = child instanceof Container ? find((Container) child, kind) : null;
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private static boolean addAgain(DockPane dock) {
        dock.addView(new DockView("baum", "Baum", new JPanel(), null, true), DockZone.RIGHT);
        return dock.getZoneOf("baum") == DockZone.LEFT;
    }

    private static boolean paintOk(DockPane dock) {
        return colors(paint(dock, 1200, 700)) > 1;
    }

    private static void testPainting(File home) throws Exception {
        System.out.println("Malen");
        ProfileStore store = new ProfileStore(new File(home, "paint.properties"));
        ConnectionProfile a = profile("DEMO lokal", "demo", ConnectionRole.DEFAULT);
        ConnectionProfile b = profile("SYS Wartung", "sys", ConnectionRole.SYSDBA);
        b.setColorHex("#8B0024");
        store.save(a);
        store.save(b);
        ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) {
                return new FakeConnection().proxy();
            }
        });

        for (Thema theme : Thema.values()) {
            theme.anwenden();
            StatusBar status = new StatusBar();
            status.setMessage("Bereit");
            status.setThemeName(theme.name);
            StartView start = new StartView();
            start.setAnimated(false);
            start.setProfiles(store.list(), new HashSet<String>(Arrays.asList(a.getId())));
            boolean ok = colors(paint(status, 900, 28)) > 3 && colors(paint(start, 900, 600)) > 20;
            check("Statuszeile und Startseite malen: " + theme.name, ok);
        }
        Thema.NAUTIK.anwenden();
        check("Nautik aus dem Steuerhaus stellt das FTheme ein (Messing auf Nachtblau)",
                FTheme.getInstance().getPrimary().getRGB() == 0xFFC8A04A
                && FTheme.getInstance().getBackground().getRGB() == 0xFF0B1622);
        Thema.LABOR.anwenden();

        final List<String> chosen = new ArrayList<String>();
        StartView start = new StartView();
        start.setAnimated(false);
        start.setProfiles(store.list(), null);
        start.setHandler(new StartView.Handler() {
            @Override
            public void profileChosen(ConnectionProfile p) {
                chosen.add(p.getName());
            }

            @Override
            public void newConnectionRequested() {
                chosen.add("+");
            }
        });
        paint(start, 900, 600);
        start.simulateClickForTest(new Point(60, 200));
        start.simulateClickForTest(new Point(36 + 2 * (264 + 16) + 20, 200));
        start.simulateClickForTest(new Point(5, 5));
        check("Klick auf Karte und auf „Neue Verbindung“: " + chosen, chosen.equals(Arrays.asList("DEMO lokal", "+")));

        ConnectionsView tree = new ConnectionsView(store, mgr);
        check("Baum zeigt die Profile", tree.getProfileCount() == 2 && colors(paint(tree, 260, 400)) > 3);
        tree.selectProfile(b.getId());
        check("Auswahl im Baum", tree.getSelectedProfile() != null && tree.getSelectedProfile().getId().equals(b.getId()));
        store.delete(a.getId());
        tree.refresh();
        check("Auffrischen behält die Auswahl", tree.getProfileCount() == 1 && tree.getSelectedProfile() != null);

        ConnectionForm form = new ConnectionForm();
        form.setProfile(b);
        ConnectionProfile out = form.collect();
        check("Maske gibt das Profil unverändert zurück", out.getId().equals(b.getId()) && out.getName().equals("SYS Wartung")
                && out.getRole() == ConnectionRole.SYSDBA && out.getColorHex().equals("#8B0024") && form.getPassword() == null);
        form.setPasswordText("geheim");
        check("Maske liefert das Passwort", Arrays.equals(form.getPassword(), "geheim".toCharArray()));
        form.setProfile(new ConnectionProfile());
        String problem = "";
        try {
            form.collect();
        } catch (IllegalArgumentException ex) {
            problem = ex.getMessage();
        }
        check("Leere Maske meldet, was fehlt: " + problem, problem.equals("Name fehlt"));
        check("Maske malt", colors(paint(form, 540, 440)) > 10);

        AppLog.info("Testeintrag");
        AppLog.error("Testfehler");
        LogView log = new LogView();
        check("Protokoll zeigt Einträge", log.getText().contains("Testeintrag") && log.getText().contains("ERROR")
                && colors(paint(log, 600, 200)) > 2);

        CommandBar bar = new CommandBar();
        Befehle reg = new Befehle();
        bar.add(reg.neu("x", "Datei", "Neues Worksheet", "ctrl N", new Runnable() {
            @Override
            public void run() { }
        }), new FIconCustomPlug(), "Worksheet");
        check("Befehlsleiste malt", bar.getItemCount() == 1 && colors(paint(bar, 400, 64)) > 3);
    }

    private static void testMainWindow(File home) throws Exception {
        System.out.println("Hauptfenster");
        File sf = new File(home, "main.properties");
        ProfileStore store = new ProfileStore(new File(home, "main-conn.properties"));
        ConnectionProfile demo = profile("DEMO lokal", "demo", ConnectionRole.DEFAULT);
        store.save(demo);
        ConnectionManager mgr = new ConnectionManager(new ConnectionFactory() {
            @Override
            public Connection open(String url, Properties props) {
                return new FakeConnection().proxy();
            }
        });
        MainWindow w = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
        check("Drei Ansichten in ihren Zonen", w.getDock().getZoneOf(MainWindow.VIEW_CONNECTIONS) == DockZone.LEFT
                && w.getDock().getZoneOf(MainWindow.VIEW_START) == DockZone.CENTER
                && w.getDock().getZoneOf(MainWindow.VIEW_LOG) == DockZone.BOTTOM);
        check("Befehle der Phase 1 sind registriert", w.getBefehle().finde("conn.new") != null
                && w.getBefehle().finde("view.theme") != null && w.getBefehle().finde("view.log") != null);
        check("Keine Taste ist doppelt vergeben: " + w.getBefehle().tastenFehler(), w.getBefehle().tastenFehler().isEmpty());
        w.getBefehle().finde("view.theme").ausfuehren();
        check("Themen-Befehl schaltet auf Nautik", Thema.aktuell() == Thema.NAUTIK);
        check("Die Rollbalken der Befehlspalette sind dunkel wie das Thema", darkPaletteBars());
        tintParts();
        w.getDock().removeView(MainWindow.VIEW_LOG);
        w.getBefehle().finde("view.log").ausfuehren();
        check("Ansicht-Befehl öffnet das Protokoll wieder", w.getDock().isOpen(MainWindow.VIEW_LOG));
        w.getDock().moveView(MainWindow.VIEW_LOG, DockZone.RIGHT);
        w.getDock().removeView(MainWindow.VIEW_START);

        w.getConnectionsView().selectProfile(demo.getId());
        mgr.open(demo, "x".toCharArray());
        check("Statuszeile zeigt die aktive Sitzung", w.getStatusBar().getSessionText().startsWith("DEMO@PDBORCL"));

        w.shutdown();
        Settings saved = new Settings(sf);
        check("Beenden merkt Theme, Zonen und geschlossene Ansichten", "nautik".equals(saved.get("theme", ""))
                && DockPane.storedZone(saved, MainWindow.VIEW_LOG, DockZone.BOTTOM) == DockZone.RIGHT
                && saved.getInt("view." + MainWindow.VIEW_START + ".open", 1) == 0);
        check("Beenden schließt die Sitzungen", mgr.getSessions().isEmpty());

        Thema.LABOR.anwenden();
        MainWindow again = new MainWindow(new Settings(sf), store, new MemoryPasswordVault(), mgr);
        check("Neustart stellt Thema und Aufteilung wieder her", Thema.aktuell() == Thema.NAUTIK
                && again.getDock().getZoneOf(MainWindow.VIEW_LOG) == DockZone.RIGHT
                && !again.getDock().isOpen(MainWindow.VIEW_START));
        again.shutdown();
        Thema.LABOR.anwenden();
    }
}
