package com.dan.oradev.film;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.File;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

import com.dan.ftextfield.FTextfield;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.map.MapLayer;
import com.dan.oradev.spatial.SpatialTool;
import com.dan.oradev.spatial.SpatialView;

/** E06 „Karte und Spatial“: eine Tabelle auf der Karte, was liegt im Umkreis, und ein Puffer darum. */
final class FilmE06 extends Regie {

    private FilmE06(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE06(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        // ---- eine Tabelle auf die Karte
        JTree baum = holen(() -> alle(programm.getConnectionsView(), JTree.class).get(0));
        edt(() -> programm.getConnectionsView().expand(profil.getId(), "Tabellen"));
        ruhig();
        JScrollPane rollen = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, baum);
        int nr = holen(() -> {
            for (int i = 0; i < baum.getRowCount(); i++) {
                if (String.valueOf(baum.getPathForRow(i).getLastPathComponent()).startsWith("ORT")) {
                    return i;
                }
            }
            throw new IllegalArgumentException("ORT");
        });
        edt(() -> rollen.getVerticalScrollBar().setValue(baum.getRowBounds(nr).y - rollen.getViewport().getHeight() / 3));
        parken();
        bild("start");
        menue("tabelle", holen(() -> flaeche(baum, baum.getRowBounds(nr).intersection(baum.getVisibleRect()))), "zeigen", "Auf Karte zeigen");
        ruhe(1500);
        parken();
        bild("karte");
        MapCanvas karte = programm.getMapView().getCanvas();
        Rectangle k = holen(() -> flaeche(programm.getMapView(), null));
        Point griff = new Point(k.x - 5, k.y + 260);
        ziehe("breiter", griff, new Point(griff.x - 230, griff.y), 1.2);
        ruhe(600);
        edt(karte::fit);
        parken();
        bild("breit");
        ort("karte_feld", karte);
        LayerList liste = programm.getMapView().getLayerList();
        Rectangle l = holen(() -> flaeche(liste, null));
        anklicken("hintergrund", new Rectangle(l.x + 10, l.y + l.height - 20, 16, 16));
        karteFertig();
        parken();
        bild("osm");

        // ---- im Umkreis
        anklicken("ort", stelle(karte, "ORT", Abfragen.MITTE));
        ruhe(600);
        parken();
        karteFertig();
        bild("gewaehlt");
        SpatialView werkzeug = programm.getSpatialView();
        menuezeile("spatial", "Spatial", "im_umkreis", "Im Umkreis");
        ruhe(800);
        karteFertig();
        parken();
        bild("werkzeug");
        ort("formular", werkzeug);
        FTextfield abstand = teil(werkzeug, "distance");
        ort("abstand", abstand);
        edt(() -> {
            abstand.requestFocusInWindow();
            abstand.selectAll();
        });
        tippe("meter", abstand, Abfragen.UMKREISE[0]);
        bild("eingestellt");
        ort("vorschau", (java.awt.Component) teil(werkzeug, "preview"));
        System.out.println("SQL: " + holen(werkzeug::getSql));
        anklicken("umkreis", (java.awt.Component) teil(werkzeug, "run"));
        ruhe(1500);
        parken();
        karteFertig();
        bild("treffer");
        JTable tabelle = holen(() -> programm.getSheets().getResultView().getTable());
        ort("ergebnis", tabelle.getParent().getParent());

        // ---- Puffer
        JComboBox<?> art = teil(werkzeug, "tools");
        waehle("puffer", art, SpatialTool.BUFFER);
        edt(() -> {
            abstand.requestFocusInWindow();
            abstand.selectAll();
        });
        tippe("meter2", abstand, Abfragen.PUFFER[0]);
        System.out.println("SQL: " + holen(werkzeug::getSql));
        anklicken("puffern", (java.awt.Component) teil(werkzeug, "run"));
        ruhe(1500);
        parken();
        karteFertig();
        bild("kreise");
        Rectangle p = stelle(karte, "ORT", Abfragen.MITTE);
        Point o = holen(karte::getLocationOnScreen);
        for (int i = 1; i <= 2; i++) { // jede Stufe einzeln, damit auch ihre Kacheln auf die Liste kommen
            rolle("naeher" + i, karte, p.x + 8 - o.x, p.y + 8 - o.y, -4, 1.0);
            karteFertig();
        }
        parken();
        karteFertig();
        bild("nah");
        System.out.println("Ebenen: " + holen(() -> programm.getMapView().getModel().getLayers().stream().map(MapLayer::getName).toList()));
    }

    /** Die Fläche um den Punkt mit diesem Namen in dieser Ebene. */
    private Rectangle stelle(MapCanvas karte, String ebene, String name) throws Exception {
        Point p = holen(() -> {
            MapLayer m = programm.getMapView().getModel().getLayers().stream().filter(x -> x.getName().contains(ebene)).findFirst().orElseThrow();
            for (int i = 0; i < m.getCursor().getRowCount(); i++) {
                if (name.equals(m.getCursor().getRow(i)[m.getCursor().columnNamed("NAME")].getText())) {
                    return karte.screenPointOf(m, i);
                }
            }
            throw new IllegalArgumentException(name);
        });
        return flaeche(karte, new Rectangle(p.x - 8, p.y - 8, 16, 16));
    }

    @Override
    protected List<String> mitschnitte() {
        String zweiter = System.getProperty("film.mitschnitt2", "mitschnitt_staffel2.jsonl");
        return List.of(zweiter, "mitschnitt.jsonl");
    }
}
