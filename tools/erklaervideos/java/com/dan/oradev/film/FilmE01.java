package com.dan.oradev.film;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.File;
import java.lang.reflect.Method;

import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import com.dan.oradev.app.StartView;

/** E01 „Rundgang“: verbinden, abfragen, Reiter verschieben, die Befehlspalette und das Thema Nautik. */
final class FilmE01 extends Regie {

    private FilmE01(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE01(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        // ---- verbinden
        parken();
        bild("start");
        StartView seite = programm.getStartView();
        Method karte = StartView.class.getDeclaredMethod("cardRect", int.class);
        karte.setAccessible(true);
        anklicken("karte", flaeche(seite, (Rectangle) karte.invoke(seite, 0)));
        bis(() -> verbindungen.getActive() != null);
        ruhig();
        parken();
        bild("verbunden");
        ruhe(5000); // die Meldung oben rechts verschwindet von selbst
        bild("bereit");
        ort("baum", programm.getConnectionsView());

        // ---- arbeiten
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());
        schreibe("tippen", editor, Abfragen.JE_MEER.strip(), 4);
        strg(editor, KeyEvent.VK_ENTER);
        parken();
        ruhe(500);
        bild("ergebnis");
        JTable tabelle = holen(() -> programm.getSheets().getResultView().getTable());
        ort("tabelle", tabelle.getParent().getParent());
        ort("befehl", editor.getParent());

        // ---- Reiter verschieben
        Rectangle r = dockreiter("Historie");
        ziehe("umziehen", new Point(r.x + r.width / 2 - 8, r.y + r.height / 2), new Point(BREITE - 60, 330), 1.6);
        ruhe(1200);
        parken();
        bild("umgezogen");
        ort("historie", new Rectangle(dockreiter("Historie")));
        anklicken("vorn", dockreiter("Ergebnis"));
        parken();
        ruhe(600);
        bild("geordnet");

        // ---- Befehlspalette
        strg(editor, KeyEvent.VK_K);
        ruhe(400);
        bild("palette");
        java.awt.Window palette = teil(programm, "palette");
        ort("palette", flaeche(palette, null));
        JTextField feld = teil(palette, "feld");
        tippe("suchen", feld, "nautik");
        bild("gefunden");
        robotEnter(feld);
        ruhe(1500);
        parken();
        bild("nautik");
    }
}
