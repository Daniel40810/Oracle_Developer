package com.dan.oradev.film;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import com.dan.fbeaconcoast.FBeaconCoast;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fsplitpane.FSplitPaneOrientation;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.store.Settings;
import com.dan.oradev.user.PasswordView;
import com.dan.oradev.user.RemoveView;
import com.dan.oradev.user.UserWizard;

/** E11 „Benutzer verwalten“: ein neuer Benutzer mit dem Wizard, dann Passwort ändern und Entfernen aus dem Cockpit. */
final class FilmE11 extends Regie {

    /** Der Projektordner, wie er im Bild steht. */
    private static final String GEZEIGT = "C:\\Projekte\\Oracle_Developer\\zugangsdaten";
    /** Der vorgeschlagene Ordner für Dateien; hier legt ihn der Wizard im Arbeitsverzeichnis an. */
    private static final File DATEIEN = new File("C:\\OracleDaten\\HAFEN");

    private final Verwaltung verwaltung = new Verwaltung();
    private final Map<String, Abspieler> weitere = new HashMap<>();
    private final File projekt;
    private FBeaconCoast kueste;

    private FilmE11(File ziel, File heim) {
        super(ziel, heim);
        projekt = new File(heim, "Projekte/Oracle_Developer");
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE11(ordner("film.ziel"), ordner("film.heim")));
    }

    // ------------------------------------------------------------------ Bestand

    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.rightzone", 0.40);
        s.putDouble("dock.bottom", 0.50);
        s.put(UserWizard.FOLDER, new File(projekt, "zugangsdaten").getPath());
        monitor.ergaenze(verwaltung.als("ORADEV_MON"));
        try {
            blaetter();
        } catch (java.io.IOException x) {
            throw new java.io.UncheckedIOException(x);
        }
    }

    /** Der Projektordner mit den Blättern zweier vorhandener Benutzer. */
    private void blaetter() throws java.io.IOException {
        DATEIEN.delete();
        Path ordner = projekt.toPath().resolve("zugangsdaten");
        Files.createDirectories(projekt.toPath().resolve(".git"));
        Files.createDirectories(ordner);
        for (File f : ordner.toFile().listFiles()) {
            f.delete();
        }
        Files.write(projekt.toPath().resolve(".gitignore"), "/zugangsdaten/\n".getBytes(StandardCharsets.UTF_8));
        Files.write(ordner.resolve("Zugang BOJE 2026-07-07 0915.pdf"), new byte[0]);
        Files.write(ordner.resolve("Zugang MOLE 2026-03-02 1120.pdf"), new byte[0]);
    }

    @Override
    protected List<ConnectionProfile> weitere() {
        return List.of(profil("system", "system", "SYSTEM"), profil("boje", "boje", "BOJE"), profil("mole", "mole", "MOLE"));
    }

    @Override
    protected Abspieler antwortet(String benutzer) throws SQLException {
        String b = benutzer.toUpperCase(Locale.ROOT);
        if (b.equals("ORADEV_MON")) {
            return monitor;
        }
        if (!b.equals("SYSTEM") && !verwaltung.kennt(b)) {
            throw new SQLException("ORA-01017: Benutzername/Kennwort ungültig; Anmeldung abgelehnt", "72000", 1017);
        }
        synchronized (weitere) {
            return weitere.computeIfAbsent(b, x -> {
                try {
                    Abspieler a = new Abspieler();
                    a.ergaenze(verwaltung.als(b));
                    return a;
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
        }
    }

    @Override
    protected List<String> mitschnitteMonitor() {
        return List.of("mitschnitt_staffel3_mon.jsonl");
    }

    // ------------------------------------------------------------------ Dreh

    @Override
    void drehen() throws Exception {
        verbinden(monitorProfil);
        parken();
        bild("start");

        // ---- der Wizard
        menuezeile("menue", "Verbindung", "neu", "Neuer Benutzer …");
        UserWizard w = holen(() -> alle((Container) dialog(), UserWizard.class).get(0));
        ort("wizard", dialog());
        ort("dba", w.getDbaBox());
        ort("name", w.getNameField());
        parken();
        bild("ziel");
        tippe("tippt_name", w.getNameField(), "hafen");
        tippe("tippt_zweck", w.getPurposeField(), "Liegeplätze im Hafen");
        weiter(w, 1);
        ort("passwort", w.getPasswordField());
        anklicken("wuerfeln", knopf("Neu erzeugen"));
        weiter(w, 2);
        waehle("bereich", w.getTablespaceBox(), eintrag(w.getTablespaceBox(), "Neuer Tablespace"));
        ort("bereich_name", w.getTablespaceField());
        anklicken("dateien", w.getDirectoryBox());
        ort("ordner_name", w.getDirectoryField());
        ort("ordner_pfad", w.getDirectoryPathField());
        weiter(w, 3);
        waehle("vorlage", w.getTemplateBox(), eintrag(w.getTemplateBox(), "Text-Projekt"));
        anklicken("haken", w.getBox("DB_MDSYS"));
        weiter(w, 4);
        ort("ablage", pfad(true));
        ort("verbindung", w.getConnectionBox());
        weiter(w, 5);
        ort("plan", w);
        lauf(w);
        blatt("HAFEN");
        anklicken("fertig", w.getNextButton());

        // ---- Cockpit
        CockpitView c = programm.getCockpitView();
        befehl("view.cockpit");
        bis(() -> !c.isLoading() && !c.isIcebergLoading());
        trennlinie(c, false, 0.84);
        ruhe(300);
        trennlinie(c, true, 0.66);
        ruhe(1000);
        PillBar pillen = holen(() -> alle(c, PillBar.class).stream().filter(p -> p.getPillCount() >= 7).findFirst().orElseThrow());
        kueste = ((CockpitPictures.Users) holen(() -> c.getPicture(CockpitSection.Kind.USERS))).getCoast();
        parken();
        bild("cockpit");
        pille("benutzer", pillen, "Benutzer");
        ruhe(800);
        anhalten();
        ort("cockpit_feld", c);
        ort("kueste", kueste);
        parken();
        leuchten("abend", hell("BOJE", 5.4, 6.6)); // zum Klick soll sein Licht an sein
        turm("boje", "BOJE");
        anklicken("aendern", c.getActionButton());

        // ---- Passwort ändern
        PasswordView p = holen(() -> alle((Container) dialog(), PasswordView.class).get(0));
        ruhe(600);
        pfad(false);
        ort("dialog", dialog());
        ort("wer", p.getActorBox());
        ort("neues", p.getPasswordField());
        parken();
        bild("passwort");
        anklicken("los", p.getNextButton());
        bis(p::isFinished);
        parken();
        bild("geaendert");
        anklicken("zurueck", p.getNextButton());
        bis(() -> !c.isLoading());
        ruhe(600);
        anhalten();
        parken();
        leuchten("ruhig", 3.4);

        // ---- Benutzer entfernen
        turm("mole", "MOLE");
        anklicken("entfernen", c.getRemoveUserButton());
        RemoveView r = holen(() -> alle((Container) dialog(), RemoveView.class).get(0));
        ort("dialog2", dialog());
        anklicken("ansehen", r.getNextButton());
        bis(r::isPreviewShown);
        parken();
        bild("vorschau");
        ort("bestaetigen", r.getConfirmField());
        tippe("tippt_mole", r.getConfirmField(), "MOLE");
        anklicken("endgueltig", r.getNextButton());
        bis(r::isFinished);
        parken();
        bild("entfernt");
        ort("fertig2", r.getNextButton());
        edt(r::next); // ein Bild gleich danach ginge nicht: Die Bucht hat ihre Türme noch nicht neu gezählt
        bis(() -> !c.isLoading());
        ruhe(600);
        anhalten();
        parken();
        leuchten("nacht", 3.4);
        DATEIEN.delete();
        weitere.values().forEach(a -> a.fehlt().forEach(x -> System.out.println("KENNT DER STELLVERTRETER NICHT: " + x)));
    }

    /** „Weiter“ und warten, bis dieser Schritt da ist; die Bilder heißen weiter1, weiter2 …, der fertige Schritt schritt1 … */
    private void weiter(UserWizard w, int schritt) throws Exception {
        anklicken("weiter" + schritt, w.getNextButton());
        bis(() -> w.getStep() == schritt);
        ruhe(500);
        if (schritt == 4) {
            pfad(true);
        }
        parken();
        bild("schritt" + schritt);
    }

    /** Legt an und nimmt den Lauf auf: je Bild eine Anweisung. */
    private void lauf(UserWizard w) throws Exception {
        verwaltung.ampel = new Semaphore(0);
        anklicken("anlegen", w.getNextButton());
        parken();
        reihe("schreibt", 0, null);
        for (int i = 0; i < 80 && !holen(w::isFinished); i++) {
            verwaltung.ampel.release();
            ruhe(90);
            anhaengen("schreibt");
        }
        verwaltung.ampel = null;
        bis(w::isFinished);
        parken();
        bild("angelegt");
    }

    /** Im Bild steht der Ordner eines Windows-Rechners, nicht der dieser Aufnahme. */
    private Rectangle pfad(boolean wizard) throws Exception {
        JLabel l = holen(() -> alle((Container) dialog(), JLabel.class).stream()
                .filter(x -> x.isShowing() && x.getText() != null && (x.getText().equals(GEZEIGT) || x.getText().equals(new File(projekt, "zugangsdaten").getPath())))
                .findFirst().orElseThrow());
        edt(() -> l.setText(GEZEIGT));
        ruhe(150);
        return flaeche(l.getParent().getParent(), null);
    }

    /** Die erste Seite des neuesten PDF für diesen Benutzer; der Schnitt legt sie über das Programm. */
    private void blatt(String benutzer) throws Exception {
        File pdf = Arrays.stream(new File(projekt, "zugangsdaten").listFiles((o, n) -> n.startsWith("Zugang " + benutzer) && n.endsWith(".pdf")))
                .max(Comparator.comparingLong(File::lastModified)).orElseThrow();
        String ziel = new File(ausgabe(), "seite_zugang").getPath();
        new ProcessBuilder("pdftoppm", "-r", "220", "-f", "1", "-l", "1", "-singlefile", "-png", pdf.getPath(), ziel).inheritIO().start().waitFor();
        System.out.println(pdf.getName() + " → " + ziel + ".png");
    }

    // ------------------------------------------------------------------ Leuchttürme

    /** Hält die Uhr der Bucht an; ab jetzt stellt sie der Film. */
    private void anhalten() throws Exception {
        edt(() -> {
            try {
                ((javax.swing.Timer) feld("timer").get(kueste)).stop();
                feld("adaptiveScale").setFloat(kueste, 1f);
            } catch (ReflectiveOperationException x) {
                throw new IllegalStateException(x);
            }
        });
        malen(0);
    }

    /** Dreht die Feuer um so viele Sekunden weiter und zeichnet die Bucht doppelt so fein, wie sie im Fenster steht. */
    private void malen(double sekunden) throws Exception {
        edt(() -> {
            try {
                int b = kueste.getWidth();
                int h = kueste.getHeight();
                Method strahlen = FBeaconCoast.class.getDeclaredMethod("advanceBeams", float.class);
                strahlen.setAccessible(true);
                feld("time").setFloat(kueste, feld("time").getFloat(kueste) + (float) sekunden);
                strahlen.invoke(kueste, (float) sekunden);
                kueste.setSize(b * MASS, h * MASS);
                feld("adaptiveScale").setFloat(kueste, 1f);
                kueste.renderNow();
                kueste.setSize(b, h);
                Method tuerme = FBeaconCoast.class.getDeclaredMethod("rebuildScreenBeacons", int.class, int.class);
                tuerme.setAccessible(true);
                tuerme.invoke(kueste, b, h);
                feld("lastHorizonY").setFloat(kueste, kueste.getCamera().horizonScreenY(h));
            } catch (ReflectiveOperationException x) {
                throw new IllegalStateException(x);
            }
        });
    }

    private static Field feld(String name) throws NoSuchFieldException {
        Field f = FBeaconCoast.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private void leuchten(String name, double sekunden) throws Exception {
        lauf(name, sekunden, (von, bis) -> malen(bis - von));
    }

    /** Nach wie vielen Sekunden zwischen {@code von} und {@code bis} dieses Feuer am hellsten brennt. */
    private double hell(String benutzer, double von, double bis) throws Exception {
        return holen(() -> {
            Method phase = FBeaconCoast.class.getDeclaredMethod("phaseOf", int.class);
            phase.setAccessible(true);
            int nr = 0;
            while (!kueste.getModel().getBeacon(nr).getLabel().equals(benutzer)) {
                nr++;
            }
            float jetzt = feld("time").getFloat(kueste);
            double best = von;
            float hoch = -1;
            for (double t = von; t <= bis; t += 1.0 / TAKT) {
                float h = kueste.getModel().getBeacon(nr).getRhythm().intensityAt(jetzt + (float) t, ((Number) phase.invoke(kueste, nr)).floatValue());
                if (h > hoch) {
                    hoch = h;
                    best = t;
                }
            }
            return best;
        });
    }

    /** Klickt den Leuchtturm dieses Benutzers an. */
    private void turm(String name, String benutzer) throws Exception {
        Rectangle r = holen(() -> {
            for (Object t : (Iterable<?>) feld("screenBeacons").get(kueste)) {
                Field n = t.getClass().getDeclaredField("beacon");
                Field x = t.getClass().getDeclaredField("lampX");
                Field y = t.getClass().getDeclaredField("lampY");
                Field u = t.getClass().getDeclaredField("baseY");
                for (Field f : new Field[] {n, x, y, u}) {
                    f.setAccessible(true);
                }
                if (((com.dan.fbeaconcoast.FBeacon) n.get(t)).getLabel().equals(benutzer)) {
                    return flaeche(kueste, new Rectangle(Math.round(x.getFloat(t)) - 12, Math.round(y.getFloat(t)), 24, Math.round(u.getFloat(t) - y.getFloat(t))));
                }
            }
            throw new IllegalArgumentException(benutzer);
        });
        anklicken(name, r);
    }

    /** Setzt die waagerechte Trennlinie unter dem Cockpit oder die in ihm, damit das Bild Platz hat. */
    private void trennlinie(Component cockpit, boolean innen, double anteil) throws Exception {
        for (FSplitPane t : holen(() -> alle(fenster, FSplitPane.class))) {
            boolean drin = SwingUtilities.isDescendingFrom(t, cockpit);
            if (t.isShowing() && t.getOrientation() == FSplitPaneOrientation.VERTICAL && (innen ? drin : !drin && SwingUtilities.isDescendingFrom(cockpit, t))) {
                edt(() -> t.setDividerPosition(anteil));
            }
        }
    }
}
