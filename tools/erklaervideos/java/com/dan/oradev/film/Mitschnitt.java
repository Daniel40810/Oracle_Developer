package com.dan.oradev.film;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicProgressBarUI;

import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionFactory;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.ConnectionsView;
import com.dan.oradev.conn.DpapiPasswordVault;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.conn.PasswordVault;
import com.dan.oradev.conn.ProfileStore;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.geo.Geometry;
import com.dan.oradev.info.ClaudeInfo;
import com.dan.oradev.info.ClaudeInfoDialog;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.plan.PlanModel;
import com.dan.oradev.profile.ProfileView;
import com.dan.oradev.profile.SchemaProfileView;
import com.dan.oradev.raster.RasterSql;
import com.dan.oradev.raster.RasterView;
import com.dan.oradev.sheet.Worksheet;
import com.dan.oradev.spatial.SpatialRequest;
import com.dan.oradev.spatial.SpatialSource;
import com.dan.oradev.spatial.SpatialSql;
import com.dan.oradev.spatial.SpatialTool;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;
import com.dan.oradev.tiles.Basemap;
import com.dan.oradev.tiles.TileCache;
import com.dan.oradev.tiles.TileKey;
import com.dan.oradev.tiles.TileSource;
import com.dan.oradev.vector.ExportFormat;
import com.dan.oradev.vector.ExportPanel;
import com.dan.oradev.vector.ExportSource;
import com.dan.oradev.vector.VectorSql;

/**
 * Startet Oracle_Developer unverändert, verbindet sich mit CTX_DEMO und geht von selbst die Wege, die in den Folgen
 * vorkommen; dabei zeichnet er auf, was die Datenbank antwortet. Er liest nur ({@link Aufnahme} weist alles
 * andere ab), zeichnet kein Passwort auf und lässt die Einstellungen des Programms in Ruhe: Es läuft mit einem eigenen,
 * leeren Datenordner. Zum Schluss holt er die Kartenkacheln aus {@code daten/kacheln.txt}, so wie die Karte sie holt.
 * Aufruf: tools\erklaervideos\mitschnitt.cmd für E01 bis E03, mitschnitt_staffel2.cmd für das, was E04 bis E07 dazu brauchen,
 * mitschnitt_staffel3.cmd für E08 bis E10. Der dritte Lauf verbindet sich danach auch mit ORADEV_MON (Cockpit) und holt
 * als einzige Ausnahme vom Lesen Ausführungspläne; Rechnername und Windows-Benutzer stehen nicht in seinen Dateien.
 */
public final class Mitschnitt {

    static final String BENUTZER = "CTX_DEMO";
    /** Öffnet die Verbindung; im Probelauf ein Stellvertreter. */
    static ConnectionFactory treiber = DriverManager::getConnection;

    /** Der Lese-Benutzer für das Cockpit; seine Antworten kommen in eine eigene Datei. */
    static final String MONITOR = "ORADEV_MON";
    /** So steht der Rechner in den Dateien, und so der Windows-Benutzer. */
    static final String RECHNER = "RECHNER";
    static final String NUTZER = "Daniel";

    /** 1 bis 3: welche Folgen dieser Lauf bedient; jede Staffel hat ihre eigene Datei. */
    private final int staffel;
    private final Aufnahme aufnahme;
    /** Nur in Staffel 3, sonst {@code null}. */
    private final Aufnahme monitor;
    private final MainWindow programm;
    private final ConnectionManager verbindungen;
    private final File daten;
    private final JLabel zeile = new JLabel(" ");
    private final JLabel zaehler = new JLabel(" ");
    private final JProgressBar balken = new JProgressBar();
    private final JFrame anzeige = new JFrame("Mitschnitt für die Erklärvideos");
    private boolean gelaufen;
    private ProfileStore ablage;
    private String profil;
    private volatile String monitorProfil;
    /** Warum das Cockpit fehlt; leer, wenn es dabei ist. */
    private String ohne = "";

    private Mitschnitt(int staffel, File daten, Aufnahme aufnahme, Aufnahme monitor, MainWindow programm, ConnectionManager verbindungen) {
        this.staffel = staffel;
        this.daten = daten;
        this.aufnahme = aufnahme;
        this.monitor = monitor;
        this.programm = programm;
        this.verbindungen = verbindungen;
        anzeigen();
        verbindungen.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession s) {
                verbunden(s);
            }

            @Override
            public void sessionClosed(OraSession s) {
            }

            @Override
            public void activeSessionChanged(OraSession s) {
            }
        });
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        File daten = new File(args.length > 0 ? args[0] : "tools/erklaervideos/daten").getAbsoluteFile();
        // zweites Argument „staffel2“ oder „staffel3“; ohne ist es die erste
        int staffel = args.length > 1 && args[1].matches("staffel[23]") ? args[1].charAt(7) - '0' : 1;
        File echt = AppPaths.dataDir(); // hier liegen die Verbindungen; ab jetzt schreibt das Programm in einen leeren Ordner
        Path eigen = Files.createTempDirectory("oradev-mitschnitt");
        System.setProperty(AppPaths.PROP_HOME, eigen.toString());
        if (new File(echt, "connections.properties").isFile()) {
            Files.copy(new File(echt, "connections.properties").toPath(), eigen.resolve("connections.properties"));
        }
        PasswordVault tresor = nurLesend(DpapiPasswordVault.isSupported() ? new DpapiPasswordVault(new File(echt, "vault.properties")) : null);
        Aufnahme a = new Aufnahme(new File(daten, staffel == 1 ? "mitschnitt.jsonl" : "mitschnitt_staffel" + staffel + ".jsonl"));
        Aufnahme b = staffel == 3 ? schonend(new Aufnahme(new File(daten, "mitschnitt_staffel3_mon.jsonl"))) : null;
        if (staffel == 3) {
            schonend(a).erlaubePlan();
            b.bearbeite(Mitschnitt::fremdeAnweisungen);
        }
        ConnectionManager cm = new ConnectionManager((url, props) -> {
            Connection c = treiber.open(url, props);
            String wer = benutzer(props);
            return BENUTZER.equalsIgnoreCase(wer) ? a.verbindung(c) : b != null && MONITOR.equalsIgnoreCase(wer) ? b.verbindung(c) : c;
        });
        SwingUtilities.invokeLater(() -> {
            ProfileStore ablage = new ProfileStore();
            MainWindow w = new MainWindow(new Settings(), ablage, tresor, cm);
            w.getFrame().setPreferredFrameSize(new Dimension(1536, 864));
            w.show();
            aufraeumen(w, eigen);
            new Mitschnitt(staffel, daten, a, b, w, cm).los(ablage);
        });
    }

    /** Mit dem Programmfenster endet auch der Mitschnitt, und sein eigener Datenordner verschwindet. */
    private static void aufraeumen(MainWindow w, Path eigen) {
        w.getFrame().addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                new Thread(() -> System.exit(0), "mitschnitt-ende").start();
            }
        });
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            w.shutdown();
            try (Stream<Path> alles = Files.walk(eigen)) {
                alles.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException | UncheckedIOException x) {
                System.err.println("Der Ordner " + eigen + " blieb stehen: " + x.getMessage());
            }
        }, "mitschnitt-aufraeumen"));
    }

    /** Das Cockpit und die Rechte nennen Rechner und Windows-Benutzer; in die Datei kommen dafür neutrale Namen. */
    private static Aufnahme schonend(Aufnahme a) {
        a.schone(System.getenv("COMPUTERNAME"), RECHNER).schone(System.getenv("USERDOMAIN"), RECHNER);
        try {
            String name = InetAddress.getLocalHost().getHostName();
            a.schone(name, RECHNER).schone(name.replaceFirst("\\..*", ""), RECHNER);
        } catch (UnknownHostException e) {
            System.err.println("Rechnername nicht zu ermitteln: " + e.getMessage());
        }
        return a.schone(System.getProperty("user.name"), NUTZER);
    }

    /** Von den teuren Anweisungen anderer Schemata bleiben die Zahlen, ihr Text nicht. */
    private static void fremdeAnweisungen(String sql, List<List<Object>> zeilen) {
        CockpitSection teuer = CockpitSection.of(CockpitSection.Kind.TOP_SQL);
        if (!sql.equals(teuer.getDbaSql())) {
            return;
        }
        int schema = teuer.column("SCHEMA");
        int text = teuer.column("SQL_TEXT");
        for (List<Object> z : zeilen) {
            if (!BENUTZER.equals(z.get(schema)) && !MONITOR.equals(z.get(schema))) {
                z.set(text, "(Anweisung eines anderen Schemas)");
            }
        }
    }

    private static String benutzer(Properties p) {
        String u = p.getProperty("user", "").trim();
        return u.startsWith("\"") && u.endsWith("\"") && u.length() > 1 ? u.substring(1, u.length() - 1) : u;
    }

    /** Gemerkte Passwörter darf das Programm lesen wie sonst auch, aber der Mitschnitt speichert und löscht keine. */
    private static PasswordVault nurLesend(PasswordVault echt) {
        return new PasswordVault() {
            @Override
            public boolean isPersistent() {
                return false;
            }

            @Override
            public void store(String id, char[] passwort) {
            }

            @Override
            public char[] load(String id) throws Exception {
                return echt == null ? null : echt.load(id);
            }

            @Override
            public void remove(String id) {
            }
        };
    }

    private void anzeigen() {
        zeile.setFont(zeile.getFont().deriveFont(Font.BOLD, 15f));
        zeile.setForeground(new Color(0xF4EBD6));
        zaehler.setForeground(new Color(0xB7C4CE));
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBackground(new Color(0x0B1A28));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        balken.setUI(new BasicProgressBarUI());
        balken.setBorderPainted(false);
        balken.setBackground(new Color(0x1D3346));
        balken.setForeground(new Color(0xE3B34C));
        balken.setPreferredSize(new Dimension(100, 10));
        JPanel mitte = new JPanel(new BorderLayout());
        mitte.setOpaque(false);
        mitte.add(balken, BorderLayout.NORTH);
        p.add(zeile, BorderLayout.NORTH);
        p.add(mitte, BorderLayout.CENTER);
        p.add(zaehler, BorderLayout.SOUTH);
        anzeige.setContentPane(p);
        anzeige.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        anzeige.setAlwaysOnTop(true);
        anzeige.setFocusableWindowState(false);
        anzeige.setSize(new Dimension(600, 140));
        Rectangle r = programm.getFrame().getGraphicsConfiguration().getBounds();
        anzeige.setLocation(r.x + r.width - 640, r.y + r.height - 240);
        anzeige.setVisible(true);
    }

    // ------------------------------------------------------------------ Ablauf

    /** Verbindet von selbst, wenn es ein Profil für CTX_DEMO gibt; sonst sagt die Anzeige, was fehlt. */
    private void los(ProfileStore verzeichnis) {
        ablage = verzeichnis;
        for (ConnectionProfile p : ablage.list()) {
            if (BENUTZER.equalsIgnoreCase(p.getUser().replace("\"", ""))) {
                sage("Verbinde mit „" + p.getName() + "“ …", "Ist kein Passwort gemerkt, fragt das Programm danach.");
                SwingUtilities.invokeLater(() -> programm.connect(p));
                return;
            }
        }
        sage("Bitte oben links eine Verbindung für " + BENUTZER + " anlegen.", "Der Mitschnitt beginnt, sobald sie steht.");
    }

    private void sage(String oben, String unten) {
        SwingUtilities.invokeLater(() -> {
            zeile.setText(oben);
            if (unten != null) {
                zaehler.setText(unten);
            }
        });
    }

    private void verbunden(OraSession s) {
        if (gelaufen) {
            if (monitor != null && MONITOR.equalsIgnoreCase(s.getProfile().getUser().replace("\"", ""))) {
                monitorProfil = s.getProfile().getId();
            }
            return;
        }
        if (!BENUTZER.equalsIgnoreCase(s.getProfile().getUser().replace("\"", ""))) {
            sage("Das ist " + s.getProfile().getUser() + ". Bitte mit " + BENUTZER + " verbinden.", null);
            return;
        }
        gelaufen = true;
        profil = s.getProfile().getId();
        Thread t = new Thread(() -> aufnehmen(s), "mitschnitt");
        t.setDaemon(true);
        t.start();
    }

    private void aufnehmen(OraSession s) {
        long t0 = System.currentTimeMillis();
        aufnahme.notiz("schema", s.getCurrentSchema() + " · Oracle " + s.getDatabaseVersion());
        Object[][] abschnitte = staffel == 3 ? new Object[][] {
            {"Ausführungspläne", (Teil) this::plaene}, {"Claude-Info", (Teil) () -> claudeInfo(s.getCurrentSchema())},
            {"Vektor und Raster", (Teil) this::vektorUndRaster}, {"Cockpit", (Teil) this::cockpit},
            {"Kartenkacheln", (Teil) this::kacheln}} : staffel == 2 ? new Object[][] {
            {"Worksheet", (Teil) this::worksheet}, {"Umkreis und Puffer", (Teil) this::umkreis},
            {"PowerShell", (Teil) this::powershell}, {"Kartenkacheln", (Teil) this::kacheln}} : new Object[][] {
            {"Schemabaum", (Teil) this::baum}, {"Tabellen und Views", (Teil) this::tabellen},
            {"Quelltexte", (Teil) this::quelltexte}, {"Schema-Profil", (Teil) () -> schemaProfil(s.getCurrentSchema())},
            {"Abfragen", (Teil) this::abfragen}, {"Kartenkacheln", (Teil) this::kacheln}};
        SwingUtilities.invokeLater(() -> balken.setMaximum(abschnitte.length));
        for (int i = 0; i < abschnitte.length; i++) {
            int fertig = i;
            String name = (String) abschnitte[i][0];
            aufnahme.notiz("abschnitt", name);
            sage("Mitschnitt läuft: " + name, null);
            SwingUtilities.invokeLater(() -> balken.setValue(fertig));
            versuch(name, (Teil) abschnitte[i][1]);
        }
        long sekunden = (System.currentTimeMillis() - t0) / 1000;
        boolean gut = true;
        double mb = 0;
        for (Aufnahme a : aufnahmen()) {
            if (a.anzahl() > 0) {
                a.notiz("ende", a.anzahl() + " Antworten in " + sekunden + " s");
            }
            gut &= a.schreibt();
            a.schluss();
            mb += a.datei().length() / 1048576.0;
        }
        int fehler = aufnahmen().stream().mapToInt(Aufnahme::fehler).sum();
        System.out.println("Fertig: " + antworten() + " Antworten, " + fehler + " davon Fehlermeldungen, " + geholt + " Kacheln, " + sekunden + " s" + (ohne.isEmpty() ? "" : ", ohne Cockpit: " + ohne));
        SwingUtilities.invokeLater(() -> balken.setValue(balken.getMaximum()));
        sage(gut ? (ohne.isEmpty() ? "Fertig" : "Fertig, aber ohne Cockpit") + ". Du kannst das Programm jetzt schließen." : "Die Datei ließ sich nicht schreiben: " + aufnahme.datei(),
                (ohne.isEmpty() ? "" : ohne + ". ") + String.format(Locale.GERMANY, "%,d Antworten, %.1f MB, %d von %d Kacheln", antworten(), mb, geholt, gebraucht));
    }

    private List<Aufnahme> aufnahmen() {
        return monitor == null ? List.of(aufnahme) : List.of(aufnahme, monitor);
    }

    private int antworten() {
        return aufnahmen().stream().mapToInt(Aufnahme::anzahl).sum();
    }

    private interface Teil {
        void los() throws Exception;
    }

    /** Ein Fehler in einem Teil hält die übrigen nicht auf; er steht ohnehin im Mitschnitt. */
    private void versuch(String was, Teil teil) {
        try {
            teil.los();
        } catch (Exception | LinkageError t) {
            System.err.println(was + ": " + String.valueOf(t.getMessage()).lines().findFirst().orElse(t.toString()));
        }
        sage(zeile.getText(), String.format(Locale.GERMANY, "%,d Antworten, zuletzt: %s", antworten(), was));
    }

    // ------------------------------------------------------------------ Teile

    /** Jede Objektart im Baum aufklappen; „Andere Benutzer“ bleibt zu. */
    private void baum() throws Exception {
        ConnectionsView v = programm.getConnectionsView();
        for (String[] art : Catalog.CATEGORIES) {
            versuch(art[1], () -> {
                edt(() -> v.expand(profil, art[1]));
                ruhe();
            });
        }
        String text = "Oracle Text";
        if (holen(() -> v.expand(profil, text))) {
            ruhe();
            for (String mitZahl : holen(() -> v.childLabels(profil, text))) {
                String art = mitZahl.replaceFirst(" \\(\\d+\\)$", "");
                versuch(art, () -> {
                    edt(() -> v.expand(profil, text, art));
                    ruhe();
                });
            }
        }
    }

    /** Tabellen, die Oracle selbst anlegt (Data Mining, Oracle Text, Spatial): zu Hunderten da, in keinem Film geöffnet. */
    private static final Pattern HILFSTABELLE = Pattern.compile("(DM|DR|MDRT_|MDRS_|MDXT_|SYS_|BIN)\\w*\\$.*");

    private List<CatalogNode> objekte(String art) throws Exception {
        ConnectionsView v = programm.getConnectionsView();
        List<CatalogNode> l = new ArrayList<>();
        for (String name : holen(() -> v.childLabels(profil, art))) {
            if (HILFSTABELLE.matcher(name).matches()) {
                continue;
            }
            CatalogNode n = holen(() -> v.find(profil, art, name));
            if (n != null && n.getKind() == CatalogNode.Kind.OBJECT) {
                l.add(n);
            }
        }
        return l;
    }

    /** Alle Abschnitte jeder Tabelle: Spalten, Daten, Profil mit jeder Spalte (geschätzt und gezählt), Constraints, Indizes, DDL. */
    private void tabellen() throws Exception {
        for (String art : new String[] {"Tabellen", "Views", "Materialized Views"}) {
            for (CatalogNode n : objekte(art)) {
                versuch(n.getName(), () -> oeffne(n));
            }
        }
    }

    private void quelltexte() throws Exception {
        for (String art : new String[] {"Packages", "Prozeduren", "Funktionen", "Trigger", "Typen"}) {
            for (CatalogNode n : objekte(art)) {
                versuch(n.getName(), () -> oeffne(n));
            }
        }
    }

    private void oeffne(CatalogNode n) throws Exception {
        edt(() -> programm.openObject(n));
        ruhe();
        ObjectView v = holen(() -> programm.getObjects().get(n));
        if (v == null) {
            return;
        }
        int anzahl = holen(() -> v.getPills().getPillCount());
        for (int i = 0; i < anzahl; i++) {
            int nr = i;
            edt(() -> v.getPills().select(nr));
            ruhe();
        }
        ProfileView p = holen(v::getProfileView);
        if (p != null) {
            spalten(p);
            edt(p::count);
            ruhe();
            spalten(p);
        }
        edt(() -> programm.getDock().removeView(v.getId()));
        ruhe();
    }

    private void spalten(ProfileView p) throws Exception {
        int n = holen(() -> p.getProfile() == null ? 0 : p.getProfile().getColumns().size());
        for (int i = 0; i < n; i++) {
            int nr = i;
            edt(() -> p.selectColumn(nr));
            ruhe();
        }
    }

    private void schemaProfil(String schema) throws Exception {
        edt(() -> programm.schemaProfile(profil, schema));
        ruhe();
        SchemaProfileView v = holen(() -> programm.getSchemaProfiles().getActive());
        System.out.println("Schema-Profil: " + (v == null ? "nicht geöffnet" : v.getProblem() == null ? "gelesen" : v.getProblem()));
    }

    /** Die Abfragen der Folgen in einem Worksheet, so wie sie dort stehen. */
    private void abfragen() throws Exception {
        for (Map.Entry<String, String> a : Abfragen.alle().entrySet()) {
            versuch(a.getKey(), () -> fuehreAus(a.getKey(), a.getValue(), false));
        }
    }

    /** Führt den Text in einem neuen Worksheet aus, als einzelne Anweisung oder als Skript. */
    private ResultCursor fuehreAus(String name, String sql, boolean skript) throws Exception {
        Worksheet w = holen(() -> programm.getSheets().newWorksheet(profil));
        edt(() -> {
            w.getEditor().setText(sql);
            if (skript) {
                programm.getSheets().runScript();
            } else {
                programm.getSheets().run(w);
            }
        });
        ruhe();
        ResultCursor r = holen(w::getResult);
        System.out.println(name + ": " + (r == null ? "kein Ergebnis" : holen(r::getRowCount) + " Zeilen"));
        if (r == null) {
            System.out.println(holen(() -> w.getOutput().getText()));
        }
        return r;
    }

    // ------------------------------------------------------------------ Staffel 2

    /** E04: ein Skript, eine Abfrage mit Tippfehler und dieselbe berichtigt. */
    private void worksheet() throws Exception {
        for (Map.Entry<String, String> a : Abfragen.worksheet().entrySet()) {
            versuch(a.getKey(), () -> fuehreAus(a.getKey(), a.getValue(), a.getValue().startsWith("PROMPT")));
        }
    }

    /** E06: was die Spatial-Werkzeuge rund um einen Ort fragen; das SQL baut das Programm selbst. */
    private void umkreis() throws Exception {
        String tabelle = "\"" + BENUTZER + "\".\"ORT\"";
        ResultCursor orte = fuehreAus("Orte für die Karte", "SELECT * FROM " + tabelle, false);
        Geometry mitte = holen(() -> {
            for (int i = 0; i < orte.getRowCount(); i++) {
                if (Abfragen.MITTE.equals(orte.getRow(i)[orte.columnNamed("NAME")].getText())) {
                    return orte.getRow(i)[orte.geometryColumn()].getGeometry();
                }
            }
            throw new IllegalStateException(Abfragen.MITTE + " steht nicht in " + tabelle);
        });
        SpatialSource quelle = SpatialSource.table("ORT", tabelle, "GEOMETRIE", mitte.getSrid(), true);
        for (String m : Abfragen.UMKREISE) {
            spatial(SpatialTool.WITHIN, new SpatialRequest().source(quelle).tolerance("0.05").reference(mitte).distance(m), m + " m");
        }
        for (String m : Abfragen.PUFFER) {
            spatial(SpatialTool.BUFFER, new SpatialRequest().source(quelle).tolerance("0.05").distance(m), m + " m");
        }
        spatial(SpatialTool.NEAREST, new SpatialRequest().source(quelle).tolerance("0.05").reference(mitte).count("6"), "6 Orte");
    }

    private void spatial(SpatialTool werkzeug, SpatialRequest frage, String was) {
        String name = werkzeug.getTitle() + ", " + was;
        versuch(name, () -> {
            SpatialSql.Result r = SpatialSql.build(werkzeug, frage);
            if (!r.isOk()) {
                throw new IllegalStateException(r.getProblem());
            }
            fuehreAus(name, r.getSql(), false);
        });
    }

    /** E07: die Abfragen aus PowerShell über dieselbe Brücke; PowerShell selbst braucht der Mitschnitt nicht. */
    private void powershell() throws Exception {
        bruecke(Abfragen.TUERME, List.of());
        bruecke(Abfragen.TUERME_BIND, List.of(new SqlRunner.Bind("meer", 'S', "Ostsee"), new SqlRunner.Bind("hoehe", 'N', "35")));
        bruecke(Abfragen.TUERME_BIND, List.of(new SqlRunner.Bind("meer", 'S', "Nordsee"), new SqlRunner.Bind("hoehe", 'N', "35")));
        bruecke(Abfragen.WIND_BIND, List.of(new SqlRunner.Bind("stark", 'N', "8")));
        bruecke(Abfragen.FALSCH, List.of());
    }

    private void bruecke(String sql, List<SqlRunner.Bind> werte) throws Exception {
        SqlRunner r = holen(() -> programm.getSheets().runner(profil));
        r.bridge(SqlScriptSplitter.split(sql).get(0), werte, 0, new SqlRunner.BridgeSink() {
            @Override
            public void columns(List<ResultCursor.Column> spalten) {
            }

            @Override
            public boolean rows(List<String[]> zeilen) {
                return true;
            }

            @Override
            public void info(String text) {
            }

            @Override
            public void failed(OraError fehler) {
                System.out.println("Brücke: " + fehler.firstLine());
            }

            @Override
            public void done(int zeilen, long millis) {
                System.out.println("Brücke: " + zeilen + " Zeilen");
            }
        });
        ruhe();
    }

    // ------------------------------------------------------------------ Staffel 3

    /** E09: je Abfrage F10 und das Ergebnis. Der Plan steht kurz in der Plantabelle der Sitzung, dann löscht ihn das Programm. */
    private void plaene() throws Exception {
        for (Map.Entry<String, String> a : Abfragen.plaene().entrySet()) {
            versuch(a.getKey(), () -> {
                fuehreAus(a.getKey(), a.getValue(), false);
                edt(() -> programm.getSheets().explain());
                ruhe();
                PlanModel m = holen(() -> programm.getPlanView().getCanvas().getModel());
                System.out.println("  Plan: " + (m == null ? "keiner" : m.getNodes().size() + " Schritte"));
            });
        }
    }

    /** E08: die Claude-Info ohne und mit PL/SQL-Bodies und Beispielzeilen, dazu die Rechte für das GRANT-Skript. */
    private void claudeInfo(String schema) throws Exception {
        ClaudeInfo c = programm.getClaudeInfo();
        File ordner = new File(AppPaths.dataDir(), "claude-info"); // im eigenen Datenordner, er verschwindet am Ende
        Files.createDirectories(ordner.toPath());
        edt(() -> c.setOpenFiles(false));
        for (boolean alles : new boolean[] {false, true}) {
            edt(() -> {
                c.setAsker(d -> new ClaudeInfoDialog.Choice("Küstenarchiv", "", alles, alles, ordner, "Claude-Info " + schema, false));
                programm.claudeInfo(profil, null);
            });
            for (long bis = System.currentTimeMillis() + 300_000; System.currentTimeMillis() < bis;) {
                ruhe();
                if (!holen(c::isBusy)) {
                    break;
                }
            }
            ClaudeInfo.Done f = c.getLast();
            System.out.println("Claude-Info " + (alles ? "mit allem" : "wie vorbelegt") + ": "
                    + (f == null ? "nicht entstanden" : f.getError() != null ? f.getError() : f.getPages() + " Seiten"));
        }
        edt(() -> {
            c.setGrantAsker(d -> null);
            programm.grantScript(profil, null);
        });
        ruhe();
    }

    /** E10: was Vektor- und Rasterwerkzeuge fragen; die Datei des Exports verschwindet mit dem eigenen Datenordner. */
    private void vektorUndRaster() throws Exception {
        edt(() -> programm.openVectorExport(null, null, false));
        ruhe();
        ExportPanel p = programm.getVectorView().getExportPanel();
        edt(() -> {
            p.setKind(ExportSource.Kind.TABLE);
            p.selectTable(Abfragen.AUSFUHR);
            p.setFormat(ExportFormat.GEOJSON);
            p.setFile(new File(AppPaths.dataDir(), "kuestenorte.geojson"));
        });
        ruhe();
        edt(() -> p.getRunButton().doClick());
        for (long bis = System.currentTimeMillis() + 60_000; holen(p::isBusy) && System.currentTimeMillis() < bis;) {
            Thread.sleep(100);
        }
        ruhe();
        System.out.println("Export: " + (p.getLast() == null ? "nicht gelaufen" : p.getLast().getMessage()));
        SqlRunner r = holen(() -> programm.getSheets().runner(profil));
        for (String t : Abfragen.NEUE_TABELLEN) {
            frage(r, VectorSql.targetProbe(t));
        }
        edt(() -> programm.openRaster(RasterView.PILL_IMPORT));
        ruhe();
        for (String t : Abfragen.NEUE_RASTER) {
            frage(r, RasterSql.targetProbe(t, "RASTER"));
        }
    }

    private void frage(SqlRunner r, String sql) throws Exception {
        edt(() -> r.query(sql, 2000, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> zeilen) {
            }

            @Override
            public void failed(OraError fehler) {
                System.out.println("Nachfrage: " + fehler.firstLine());
            }
        }));
        ruhe();
    }

    /** E09: das Cockpit mit dem Lese-Benutzer, in fünf Ständen im Abstand weniger Sekunden, damit der Verlauf lebt. */
    private void cockpit() throws Exception {
        ConnectionProfile p = holen(() -> ablage.list().stream().filter(x -> MONITOR.equalsIgnoreCase(x.getUser().replace("\"", "")))
                .findFirst().orElse(null));
        if (p == null) {
            ohne = "Es gibt kein Profil für " + MONITOR;
            System.out.println("Kein Profil für " + MONITOR);
            return;
        }
        sage("Verbinde mit „" + p.getName() + "“ …", "Ist kein Passwort gemerkt, fragt das Programm danach.");
        SwingUtilities.invokeLater(() -> programm.connect(p));
        long bis = System.currentTimeMillis() + 180_000;
        for (int still = 0; monitorProfil == null && still < 100 && System.currentTimeMillis() < bis; Thread.sleep(200)) {
            // solange ein Fenster nach dem Passwort fragt, zählt die Zeit nicht
            still = holen(() -> Stream.of(Window.getWindows()).anyMatch(w -> w instanceof Dialog d && d.isShowing() && d.isModal())) ? 0 : still + 1;
        }
        if (monitorProfil == null) {
            ohne = MONITOR + " ließ sich nicht verbinden";
            System.out.println(MONITOR + " nicht verbunden");
            return;
        }
        ruhe();
        CockpitView c = programm.getCockpitView();
        for (int stand = 1; stand <= 5; stand++) {
            int nr = stand;
            sage("Mitschnitt läuft: Cockpit", "Stand " + nr + " von 5");
            edt(() -> {
                if (nr == 1) {
                    programm.getBefehle().finde("view.cockpit").ausfuehren();
                } else {
                    c.refresh();
                }
            });
            ruhe();
            if (nr == 1) {
                for (CockpitSection.Kind k : CockpitSection.Kind.values()) {
                    edt(() -> c.select(k));
                    ruhe();
                    System.out.println("Cockpit " + k + ": " + holen(() -> c.getProblem(k) != null ? c.getProblem(k)
                            : c.getRows(k).size() + " Zeilen" + (c.isOwnView(k) ? ", nur eigene Sicht" : "")));
                }
                edt(() -> c.select(CockpitSection.Kind.SESSIONS));
            }
            Thread.sleep(3000);
        }
    }

    // ------------------------------------------------------------------ Karte

    private int geholt;
    private int gebraucht;

    /** Holt die Kacheln der gezeigten Ausschnitte über den Kachelhintergrund des Programms, mit seinem Takt und seiner Kennung. */
    private void kacheln() throws Exception {
        List<TileKey> alle = new ArrayList<>();
        for (String z : Files.readAllLines(new File(daten, staffel == 1 ? "kacheln.txt" : "kacheln_staffel" + staffel + ".txt").toPath(), StandardCharsets.UTF_8)) {
            if (!z.isBlank()) {
                String[] t = z.trim().split("/");
                alle.add(new TileKey(Integer.parseInt(t[0]), Integer.parseInt(t[1]), Integer.parseInt(t[2])));
            }
        }
        gebraucht = alle.size();
        Basemap b = new Basemap();
        b.setSource(TileSource.of(System.getProperty("film.kachelquelle", ""))); // leer heißt OpenStreetMap
        b.setEnabled(true);
        List<TileKey> offen = alle;
        long zuletzt = System.currentTimeMillis();
        for (long takt = 0; !offen.isEmpty() && System.currentTimeMillis() - zuletzt < 60_000; takt++) {
            if (takt % 20 == 0) {
                b.want(offen, offen.get(0).getZ(), offen.size());
            }
            Thread.sleep(250);
            int vorher = offen.size();
            offen = alle.stream().filter(k -> b.image(k) == null && !b.isMissing(k)).toList();
            if (offen.size() < vorher) {
                zuletzt = System.currentTimeMillis();
            }
            int fertig = alle.size() - offen.size();
            sage(zeile.getText(), fertig + " von " + alle.size() + " Kacheln");
        }
        b.setEnabled(false);
        File von = new File(TileCache.defaultRoot(), b.getSource().getCacheId());
        for (TileKey k : alle) {
            Path p = von.toPath().resolve(k.getZ() + "/" + k.getX() + "/" + k.getY() + ".png");
            if (Files.isRegularFile(p)) {
                Path nach = daten.toPath().resolve("kacheln/" + k.getZ() + "/" + k.getX() + "/" + k.getY() + ".png");
                Files.createDirectories(nach.getParent());
                Files.copy(p, nach, StandardCopyOption.REPLACE_EXISTING);
                geholt++;
            }
        }
        System.out.println("Kacheln: " + geholt + " von " + gebraucht);
    }

    // ------------------------------------------------------------------ Warten

    /** Wartet, bis das Programm nichts mehr nachlädt. */
    private void ruhe() throws Exception {
        for (int ruhig = 0, vorher = -1; ruhig < 3;) {
            Thread.sleep(40);
            boolean frei = holen(() -> {
                SqlRunner r = programm.getSheets().runner(monitorProfil == null ? profil : monitorProfil);
                return r == null || !r.isBusy();
            });
            int jetzt = antworten();
            ruhig = frei && jetzt == vorher ? ruhig + 1 : 0;
            vorher = jetzt;
        }
    }

    private static void edt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static <T> T holen(Callable<T> c) throws Exception {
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
