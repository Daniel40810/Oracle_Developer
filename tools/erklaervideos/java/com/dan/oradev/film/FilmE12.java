package com.dan.oradev.film;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import com.dan.fsplitpane.FSplitPane;
import com.dan.fsplitpane.FSplitPaneOrientation;
import com.dan.ftuberack.FTubeRack;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.dba.CockpitPictures;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.space.GrowView;
import com.dan.oradev.space.ManageView;
import com.dan.oradev.space.ShrinkView;
import com.dan.oradev.space.SpaceWizard;
import com.dan.oradev.store.Settings;
import com.dan.oradev.user.UserWizard;

/** E12 „Tablespaces“: ein volles Glas vergrößern, ein neuer Speicherbereich mit dem Wizard, Platz an die Festplatte zurückgeben. */
final class FilmE12 extends Regie {

    private final Speicher speicher = new Speicher(new Verwaltung());
    private final Map<String, Abspieler> weitere = new HashMap<>();
    private FTubeRack glaeser;

    private FilmE12(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE12(ordner("film.ziel"), ordner("film.heim")));
    }

    // ------------------------------------------------------------------ Bestand

    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.rightzone", 0.40);
        s.putDouble("dock.bottom", 0.50);
        monitor.ergaenze(speicher.als("ORADEV_MON"));
    }

    @Override
    protected List<ConnectionProfile> weitere() {
        return List.of(profil("system", "system", "SYSTEM"));
    }

    @Override
    protected Abspieler antwortet(String benutzer) throws SQLException {
        String b = benutzer.toUpperCase(Locale.ROOT);
        if (b.equals("ORADEV_MON")) {
            return monitor;
        }
        synchronized (weitere) {
            return weitere.computeIfAbsent(b, x -> {
                try {
                    Abspieler a = new Abspieler();
                    a.ergaenze(speicher.als(b));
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

    /** Das Laufwerk im Film ist erfunden: Überall, wo das Programm eines ansieht, bekommt es dieses. */
    @SuppressWarnings("unchecked")
    private <T> void laufwerk(Object von, String feld, Class<T> art) throws Exception {
        Field f = von.getClass().getDeclaredField(feld);
        f.setAccessible(true);
        Object echt = f.get(von);
        f.set(von, Proxy.newProxyInstance(art.getClassLoader(), new Class<?>[] {art}, (p, m, a) -> {
            if (m.getName().equals("drive")) {
                return speicher.laufwerk();
            }
            try {
                m.setAccessible(true);
                return m.invoke(echt, a);
            } catch (InvocationTargetException x) {
                throw x.getCause();
            }
        }));
    }

    // ------------------------------------------------------------------ Dreh

    @Override
    void drehen() throws Exception {
        CockpitView c = programm.getCockpitView();
        laufwerk(programm, "userHost", UserWizard.Host.class);
        laufwerk(c, "host", CockpitView.Host.class);
        verbinden(monitorProfil);
        parken();
        bild("start");

        // ---- Cockpit
        befehl("view.cockpit");
        bis(() -> !c.isLoading() && !c.isIcebergLoading());
        trennlinie(c, false, 0.84);
        ruhe(300);
        trennlinie(c, true, 0.66);
        ruhe(1000);
        parken();
        bild("cockpit");
        PillBar pillen = holen(() -> alle(c, PillBar.class).stream().filter(p -> p.getPillCount() >= 7).findFirst().orElseThrow());
        glaeser = ((CockpitPictures.Storage) holen(() -> c.getPicture(CockpitSection.Kind.STORAGE))).getTubes();
        anhalten();
        pille("speicher", pillen, "Speicher");
        ruhe(500);
        ort("cockpit_feld", c);
        ort("glaeser", glaeser);
        JComponent kacheln = teil(c, "gauges");
        ort("kachel", flaeche(kacheln, new Rectangle(538, 8, 124, holen(kacheln::getHeight) - 16)));
        parken();
        fuellen("fuellt", 3.2);
        glas("voll", "FAEHRE_DATA");

        // ---- Vergrößern
        anklicken("vergroessern", c.getGrowTablespaceButton());
        GrowView g = holen(() -> alle((Container) dialog(), GrowView.class).get(0));
        da(g);
        ort("dialog", dialog());
        ort("platte", g.getGauge());
        bild("groesser");
        waehle("grenze", g.getTopBox(), eintrag(g.getTopBox(), "16 GB"));
        ruhe(700);
        parken();
        bild("gewaehlt");
        anklicken("los", g.getNextButton());
        bis(g::isFinished);
        parken();
        bild("gewachsen");
        ort("fertig1", g.getNextButton());
        fertig(g, c);
        fuellen("sinkt", 3.4);

        // ---- Neuer Tablespace
        anklicken("neu", c.getNewTablespaceButton());
        SpaceWizard w = holen(() -> alle((Container) dialog(), SpaceWizard.class).get(0));
        ort("wizard", dialog());
        parken();
        bild("ziel");
        tippe("tippt_name", w.getNameField(), "hafen_data");
        ort("name", w.getNameField());
        weiter(w, 1);
        weiter(w, 2);
        ort("dateien", w.getGauge());
        weiter(w, 3);
        anklicken("hafen", w.getUserBox("HAFEN"));
        anklicken("standard", w.getStandardBox("HAFEN"));
        anklicken("boje", w.getUserBox("BOJE"));
        waehle("quota", w.getQuotaBox("BOJE"), "500 MB");
        weiter(w, 4);
        lauf(w);
        ort("fertig2", w.getNextButton());
        edt(w::next);
        neuGelesen(c);
        fuellen("mehr", 3.0);

        // ---- Platz zurückgeben
        glas("karten", "KARTEN_DATA");
        anklicken("zurueck", c.getShrinkTablespaceButton());
        ShrinkView s = holen(() -> alle((Container) dialog(), ShrinkView.class).get(0));
        da(s);
        ort("dialog2", dialog());
        ort("streifen", s.getPicture("KARTEN_DATA01.DBF"));
        bild("streifen_da");
        anklicken("kuerzen", s.getNextButton());
        bis(s::isFinished);
        parken();
        bild("gekuerzt");
        ort("fertig3", s.getNextButton());
        fertig(s, c);
        fuellen("ruhig", 3.0);
        weitere.values().forEach(a -> a.fehlt().forEach(x -> System.out.println("KENNT DER STELLVERTRETER NICHT: " + x)));
    }

    /** Wartet, bis der Dialog gelesen hat. */
    private void da(ManageView<?> v) throws Exception {
        bis(v::isPlanShown);
        ruhe(700);
        parken();
    }

    /** Schließt den Dialog und wartet, bis das Cockpit neu gelesen hat. */
    private void fertig(ManageView<?> v, CockpitView c) throws Exception {
        edt(() -> v.next());
        neuGelesen(c);
    }

    private void neuGelesen(CockpitView c) throws Exception {
        ruhe(200);
        bis(() -> !c.isLoading());
        ruhe(500);
        parken();
    }

    private void weiter(SpaceWizard w, int schritt) throws Exception {
        anklicken("weiter" + schritt, w.getNextButton());
        bis(() -> w.getStep() == schritt);
        ruhe(600);
        parken();
        bild("schritt" + schritt);
    }

    /** Legt an und nimmt den Lauf auf: je Bild eine Anweisung. */
    private void lauf(SpaceWizard w) throws Exception {
        speicher.ampel = new Semaphore(0);
        anklicken("anlegen", w.getNextButton());
        parken();
        reihe("schreibt", 0, null);
        for (int i = 0; i < 40 && !holen(w::isFinished); i++) {
            anhaengen("schreibt");
            speicher.ampel.release();
            ruhe(120);
        }
        speicher.ampel = null;
        bis(w::isFinished);
        parken();
        bild("angelegt");
    }

    // ------------------------------------------------------------------ Gläser

    /** Hält die Uhr der Gläser an; ab jetzt stellt sie der Film. */
    private void anhalten() throws Exception {
        edt(() -> {
            try {
                javax.swing.Timer t = teil(glaeser, "animTimer");
                t.stop();
                // das Glas startet sie bei jeder Änderung neu; so schlägt sie nicht mehr
                t.setInitialDelay(Integer.MAX_VALUE);
                t.setDelay(Integer.MAX_VALUE);
                javax.swing.Timer b = teil(glaeser, "bubbleTimer");
                b.stop();
            } catch (Exception x) {
                throw new IllegalStateException(x);
            }
        });
    }

    /** Lässt die Flüssigkeit im Takt des Films steigen oder sinken. */
    private void fuellen(String name, double sekunden) throws Exception {
        Method flut = FTubeRack.class.getDeclaredMethod("tickAnimation");
        Method blasen = FTubeRack.class.getDeclaredMethod("tickBubbles");
        flut.setAccessible(true);
        blasen.setAccessible(true);
        int[] nr = {0};
        lauf(name, sekunden, (von, bis) -> edt(() -> {
            try {
                flut.invoke(glaeser);
                flut.invoke(glaeser);
                if (nr[0]++ % 5 < 2) {
                    blasen.invoke(glaeser);
                }
            } catch (ReflectiveOperationException x) {
                throw new IllegalStateException(x);
            }
        }));
    }

    /** Klickt das Glas dieses Tablespace an. */
    private void glas(String name, String bereich) throws Exception {
        anklicken(name, holen(() -> {
            for (int i = 0; i < glaeser.getModel().getTubeCount(); i++) {
                if (glaeser.getModel().getTube(i).getLabel().equals(bereich)) {
                    return flaeche(glaeser, glaeser.getTubeBounds(i));
                }
            }
            throw new IllegalArgumentException(bereich);
        }));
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
