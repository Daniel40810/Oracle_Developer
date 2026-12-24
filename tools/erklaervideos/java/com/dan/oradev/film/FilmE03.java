package com.dan.oradev.film;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.File;
import java.util.List;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

import com.dan.fbuoyfield.FBuoyField;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.meta.ObjectView;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.profile.ProfileView;
import com.dan.oradev.profile.SchemaProfile;
import com.dan.oradev.profile.SchemaProfileView;
import com.dan.oradev.store.Settings;

/** E03 „Tabellen verstehen“: Objektansicht, Spaltenprofil und Schema-Profil mit dem Bojenfeld. */
final class FilmE03 extends Regie {

    private static final String TABELLE = "LEUCHTTURM";
    private static final String BOJE = "MELDUNG";

    private FilmE03(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE03(ordner("film.ziel"), ordner("film.heim")));
    }

    /** Die Mitte bekommt mehr Platz als sonst; so weit zieht man den Teiler auch von Hand. */
    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.bottom", 0.80);
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        parken();
        bild("start");

        // ---- öffnen
        JTree baum = holen(() -> alle(programm.getConnectionsView(), JTree.class).get(0));
        doppelt("tabellen", zweig(baum, x -> String.valueOf(x).startsWith("Tabellen")));
        JScrollPane rollen = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, baum);
        int nr = holen(() -> zeile(baum, TABELLE));
        int weg = holen(() -> baum.getRowBounds(nr).y - rollen.getViewport().getViewPosition().y - rollen.getViewport().getHeight() / 5);
        rollbalken("rollen", programm.getConnectionsView(), rollen.getVerticalScrollBar(), weg, 1.4);
        bild("gerollt");
        doppelt("oeffnen", holen(() -> flaeche(baum, baum.getRowBounds(nr).intersection(baum.getVisibleRect()))));
        parken();
        bild("spalten");
        CatalogNode n = holen(() -> programm.getConnectionsView().find(profil.getId(), "Tabellen", TABELLE));
        ObjectView v = programm.getObjects().get(n);
        PillBar pillen = v.getPills();
        ort("pillen", pillen);
        pille("daten", pillen, "Daten");
        parken();
        bild("zeilen");

        // ---- Profil
        pille("profil", pillen, "Profil");
        ruhe(900);
        parken();
        bild("geschaetzt");
        ProfileView p = v.getProfileView();
        ort("liste", p.getList());
        ort("bild_feld", p.getPicture());
        anklicken("zaehlen", p.getCountButton());
        ruhe(1200);
        parken();
        bild("gezaehlt");
        JTable liste = p.getList().getTable();
        anklicken("baujahr", spalte(liste, "BAUJAHR"));
        ruhe(1000);
        edt(p.getPicture()::settle);
        parken();
        bild("jahre");
        ort("bild_feld2", p.getPicture());
        edt(() -> liste.scrollRectToVisible(liste.getCellRect(liste.getRowCount() - 1, 0, true)));
        ruhe(200);
        anklicken("meer", spalte(liste, "MEER"));
        ruhe(1000);
        edt(p.getPicture()::settle);
        parken();
        bild("meere");

        // ---- Überblick
        JMenu ansicht = holen(() -> alle(fenster, JMenu.class).stream().filter(m -> "Ansicht".equals(m.getText())).findFirst().orElseThrow());
        anklicken("ansicht", ansicht);
        JMenuItem punkt = holen(() -> List.of(ansicht.getMenuComponents()).stream().filter(JMenuItem.class::isInstance).map(JMenuItem.class::cast)
                .filter(m -> "Schema-Profil".equals(m.getText())).findFirst().orElseThrow());
        anklicken("schema", punkt);
        ruhe(1500);
        parken();
        SchemaProfileView s = holen(() -> alle(fenster, SchemaProfileView.class).get(0));
        FBuoyField feld = s.getBuoys().getField();
        edt(() -> {
            s.getSplit().setDividerPosition(0.56); // mehr Meer, weniger Liste
            feld.setRenderScale(1f);
        });
        ruhe(800);
        List<SchemaProfile.Table> bojen = holen(() -> s.getBuoys().getShown());
        System.out.println("Bojen: " + bojen.stream().map(SchemaProfile.Table::getName).toList());
        edt(() -> feld.setAnimated(false));
        bild("ueberblick");
        ort("feld", feld);
        ort("tabellenliste", s.getList());
        wellen("wasser", feld, 7);
        int boje = holen(() -> stelle(bojen, BOJE));
        Point b = holen(() -> feld.getBuoyLocation(boje));
        anklicken("boje", flaeche(feld, new Rectangle(b.x - 9, b.y - 9, 18, 18)));
        parken();
        System.out.println("Gewählt: " + holen(() -> s.selectedTable() == null ? null : s.selectedTable().getName()));
        JTable tabellen = s.getList().getTable();
        ort("zeile", tabellenzeile(tabellen, holen(tabellen::getSelectedRow)));
        wellen("wasser2", feld, 6);
        bild("gewaehlt");
        doppelt("hinein", tabellenzeile(tabellen, holen(tabellen::getSelectedRow)));
        ruhe(1500);
        parken();
        bild("nah");
    }

    private void pille(String name, PillBar pillen, String titel) throws Exception {
        anklicken(name, holen(() -> {
            for (int i = 0; i < pillen.getPillCount(); i++) {
                if (titel.equals(pillen.getLabel(i))) {
                    return flaeche(pillen, pillen.getPillBounds(i));
                }
            }
            throw new IllegalArgumentException(titel);
        }));
    }

    /** Die Wellen laufen im Takt des Films, nicht im Takt des Rechners. */
    private void wellen(String name, FBuoyField feld, double sekunden) throws Exception {
        float ab = holen(feld::getWaveTime);
        lauf(name, sekunden, (von, bis) -> edt(() -> {
            feld.setWaveTime(ab + (float) bis);
            feld.renderNow();
        }));
    }

    private static int stelle(List<SchemaProfile.Table> l, String name) {
        for (int i = 0; i < l.size(); i++) {
            if (name.equals(l.get(i).getName())) {
                return i;
            }
        }
        throw new IllegalArgumentException(name + " hat keine Boje");
    }

    private static int zeile(JTree baum, String name) {
        for (int i = 0; i < baum.getRowCount(); i++) {
            if (String.valueOf(baum.getPathForRow(i).getLastPathComponent()).equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException(name);
    }

    /** Die Zeile der Profil-Liste zu dieser Spalte. */
    private static Rectangle spalte(JTable liste, String name) throws Exception {
        int nr = holen(() -> {
            for (int z = 0; z < liste.getRowCount(); z++) {
                for (int s = 0; s < 4; s++) {
                    if (name.equals(String.valueOf(liste.getValueAt(z, s)))) {
                        return z;
                    }
                }
            }
            throw new IllegalArgumentException(name);
        });
        return tabellenzeile(liste, nr);
    }
}
