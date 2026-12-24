package com.dan.oradev.film;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;

import javax.swing.JTable;
import javax.swing.text.JTextComponent;

import com.dan.fbarchart.FBarChart;
import com.dan.oradev.map.LayerList;
import com.dan.oradev.map.MapCanvas;

/** E02 „Eine Abfrage, drei Ansichten“: dasselbe Ergebnis als Tabelle, Diagramm und Karte nebeneinander, und wie die drei zusammenhängen. */
final class FilmE02 extends Regie {

    private FilmE02(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE02(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        parken();
        bild("start");
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());

        // ---- abfragen
        schreibe("tippen", editor, Abfragen.HOECHSTE.strip(), 4);
        strg(editor, KeyEvent.VK_ENTER);
        parken();
        ruhe(500);
        bild("ergebnis");
        JTable tabelle = holen(() -> programm.getSheets().getResultView().getTable());
        ort("tabelle", tabelle.getParent().getParent());
        ort("befehl", editor.getParent());

        // ---- Diagramm
        taste(KeyEvent.VK_F6);
        ruhe(2500); // die Balken wachsen
        bild("diagramm");
        Rectangle links = holen(() -> flaeche(programm.getConnectionsView(), null));
        Rectangle reiter = dockreiter("Diagramm");
        ziehe("umziehen", mitte(reiter), new Point(links.x + links.width / 2, links.y + links.height / 2), 1.6);
        ruhe(2500);
        parken();
        bild("umgezogen");
        Rectangle feld = holen(() -> flaeche(programm.getChartView(), null));
        Point griff = new Point(feld.x + feld.width + 5, feld.y + 300);
        ziehe("breiter", griff, new Point(griff.x + 190, griff.y), 1.2);
        ruhe(1500);
        parken();
        bild("breit");
        ort("diagramm_feld", programm.getChartView());

        // ---- Karte
        taste(KeyEvent.VK_F7);
        ruhe(1200);
        bild("karte");
        MapCanvas karte = programm.getMapView().getCanvas();
        ort("karte_feld", programm.getMapView());
        LayerList liste = programm.getMapView().getLayerList();
        Rectangle l = holen(() -> flaeche(liste, null));
        Rectangle kasten = new Rectangle(l.x + 10, l.y + l.height - 20, 16, 16);
        anklicken("hintergrund", kasten);
        karteFertig();
        parken();
        bild("osm");

        // ---- alles hängt zusammen
        FBarChart balken = holen(() -> alle(programm.getChartView(), FBarChart.class).stream().filter(FBarChart::isShowing).findFirst().orElseThrow());
        Rectangle b = holen(() -> flaeche(balken, balken.getCategoryBounds(8)));
        anklicken("balken", new Rectangle(b.x, b.y + b.height * 2 / 3, b.width, 20));
        parken();
        ruhe(1800); // das Schildchen am Balken verblasst
        bild("gewaehlt");
        ort("zeile", tabellenzeile(tabelle, holen(tabelle::getSelectedRow)));
        ort("saeule", b);
        ort("ort", stelle(karte, 8));
        Rectangle p = stelle(karte, 9);
        anklicken("punkt", p);
        ruhe(600);
        parken();
        bild("angeklickt");
        ort("zeile2", tabellenzeile(tabelle, holen(tabelle::getSelectedRow)));
        ort("saeule2", holen(() -> flaeche(balken, balken.getCategoryBounds(9))));
        Point k = holen(karte::getLocationOnScreen);
        rolle("naeher", karte, p.x + 8 - k.x, p.y + 8 - k.y, -8, 2.4);
        parken();
        karteFertig();
        bild("nah");
    }

    private static Point mitte(Rectangle r) {
        return new Point(r.x + r.width / 2 - 8, r.y + r.height / 2);
    }

    /** Die Fläche um den Punkt dieser Zeile auf der Karte. */
    private Rectangle stelle(MapCanvas karte, int zeile) throws Exception {
        Point p = holen(() -> karte.screenPointOf(programm.getMapView().getModel().getLayers().get(0), zeile));
        return flaeche(karte, new Rectangle(p.x - 8, p.y - 8, 16, 16));
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of(System.getProperty("film.mitschnitt", "mitschnitt.jsonl"));
    }
}
