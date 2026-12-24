package com.dan.oradev.film;

import java.awt.event.KeyEvent;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JTable;
import javax.swing.text.JTextComponent;

/** E04 „Worksheet“: ein Skript mit F5, ein Fehler mit Fundstelle, Ändern und Zurücknehmen, Historie, Schnipsel. */
final class FilmE04 extends Regie {

    /** Der Mitschnitt liest nur; diese Änderung und den Wert danach stellt die Regie nach. */
    static final String AENDERN = "UPDATE leuchtturm\n   SET hoehe = 14\n WHERE name = 'Leuchtturm List-West';\n";

    private FilmE04(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE04(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        parken();
        bild("start");
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());
        ort("befehl", editor.getParent());

        // ---- ein Skript
        schreibe("skript", editor, Abfragen.SKRIPT.strip(), 12);
        taste(KeyEvent.VK_F5);
        ruhe(500);
        parken();
        bild("ausgabe");
        ort("ausgabe_feld", programm.getSheets().getOutputView());

        // ---- ein Fehler
        schreibe("vertippt", editor, Abfragen.VERTIPPT.strip(), 5);
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(500);
        parken();
        bild("fehler");
        int stelle = Abfragen.VERTIPPT.indexOf(" hohe") + 1;
        edt(() -> editor.setCaretPosition(stelle + 2));
        tippe("e", editor, "e");
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(500);
        parken();
        bild("berichtigt");

        // ---- ändern und zurück
        String turm = Abfragen.TURM.strip();
        Map<String, Object> vorher = datenbank.antwort(ohnePunkt(turm));
        schreibe("aendern", editor, AENDERN + "\n" + turm, 6);
        edt(() -> editor.setCaretPosition(3));
        datenbank.setze(ohnePunkt(AENDERN), List.of(), Map.of("anzahl", 1));
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(400);
        parken();
        bild("geaendert");
        java.awt.Rectangle kopf = holen(() -> flaeche(editor.getParent(), null));
        ort("transaktion", new java.awt.Rectangle(kopf.x + kopf.width - 105, kopf.y - 24, 100, 20));
        Map<String, Object> nachher = new LinkedHashMap<>(vorher);
        nachher.put("zeilen", List.of(List.of("Leuchtturm List-West", 14)));
        datenbank.setze(ohnePunkt(turm), List.of(), nachher);
        java.awt.geom.Rectangle2D stelle2 = holen(() -> editor.modelToView2D(AENDERN.length() + 14));
        anklicken("zweite", flaeche(editor, new java.awt.Rectangle((int) stelle2.getX(), (int) stelle2.getY(), 10, 14)));
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(400);
        parken();
        bild("vierzehn");
        JTable ergebnis = holen(() -> programm.getSheets().getResultView().getTable());
        ort("hoehe", tabellenzeile(ergebnis, 0));
        taste(KeyEvent.VK_F12);
        datenbank.setze(ohnePunkt(turm), List.of(), vorher);
        ruhe(400);
        bild("zurueck");
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(400);
        parken();
        bild("dreizehn");

        // ---- Historie
        strg(editor, KeyEvent.VK_N);
        ruhe(300);
        taste(KeyEvent.VK_F8);
        ruhe(500);
        bild("historie");
        JTable liste = holen(() -> alle(programm.getSheets().getHistoryView(), JTable.class).get(0));
        ort("historie_feld", programm.getSheets().getHistoryView());
        doppelt("holen", tabellenzeile(liste, 2));
        parken();
        bild("geholt");

        // ---- Schnipsel
        JTextComponent zweiter = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());
        edt(() -> zweiter.setCaretPosition(zweiter.getText().replace("\r", "").indexOf(" hoehe") + 6));
        tippe("komma", zweiter, ",\n       ");
        strg(zweiter, KeyEvent.VK_J);
        ruhe(600);
        bild("schnipsel");
        javax.swing.JTextField suche = holen(() -> alle((java.awt.Container) dialog(), javax.swing.JTextField.class).get(0));
        tippe("suchen", suche, "rang");
        ruhe(300);
        bild("gefunden");
        ort("auswahl", dialog());
        robotEnter(suche);
        parken();
        bild("eingefuegt");
    }

    private static String ohnePunkt(String sql) {
        String s = sql.strip();
        return s.endsWith(";") ? s.substring(0, s.length() - 1) : s;
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of(System.getProperty("film.mitschnitt2", "mitschnitt_staffel2.jsonl"), "mitschnitt.jsonl");
    }
}
