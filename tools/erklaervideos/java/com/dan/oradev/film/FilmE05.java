package com.dan.oradev.film;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;

import javax.swing.JTable;
import javax.swing.text.JTextComponent;

import com.dan.fscatterchart.FScatterChart;
import com.dan.oradev.chart.ChartView;
import com.dan.oradev.store.Settings;

/** E05 „Diagramme“: eine Kurve je Seegebiet, kleine Bilder, dann Art und Verteilung an den Leuchttürmen. */
final class FilmE05 extends Regie {

    private FilmE05(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE05(ordner("film.ziel"), ordner("film.heim")));
    }

    /** Der rechte Bereich ist von Anfang an breiter, als hätte man ihn schon einmal aufgezogen. */
    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.rightzone", 0.46);
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        parken();
        bild("start");
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());

        // ---- ein Vorschlag
        frage("orte", editor, Abfragen.ORTE);
        bild("orte_ergebnis");
        ort("tabelle", programm.getSheets().getResultView());
        taste(KeyEvent.VK_F6);
        ChartView d = programm.getChartView();
        ruhig("orte_diagramm", d);
        ort("diagramm", d);
        ort("buehne", d.getStage());

        // ---- andere Arten
        pille("kreis", d.getKinds(), "Kreis");
        ruhig("kreis_ruhig", d);
        pille("eisberg", d.getKinds(), "Eisberg");
        ruhig("eisberg_ruhig", d);

        // ---- über die Zeit
        frage("wind", editor, Abfragen.SEEWETTER);
        ruhig("wind_vorschlag", d);
        pille("kurve", d.getKinds(), "Kurve");
        ruhe(600);
        waehle("zeit", d.getCategoryBox(), eintrag(d.getCategoryBox(), "AUSGABE"));
        ruhe(600);
        waehle("tag", d.getBucketBox(), eintrag(d.getBucketBox(), "je Tag"));
        ruhe(600);
        waehle("maximum", d.getAggBox(), eintrag(d.getAggBox(), "Maximum"));
        ruhig("wind_ruhig", d);

        // ---- zwei Zahlen gegeneinander
        frage("tuerme", editor, TUERME);
        ruhig("tuerme_vorschlag", d);
        pille("streuung", d.getKinds(), "Streuung");
        ruhig("streuung_ruhig", d);
        FScatterChart s = holen(() -> alle(d, FScatterChart.class).stream().filter(FScatterChart::isShowing).findFirst().orElseThrow());
        Point p = null;
        for (int g = 0; g < 2; g++) {
            for (int i = 0; i < 12; i++) {
                int gg = g;
                int ii = i;
                Point q = holen(() -> {
                    try {
                        return s.getPointLocation(gg, ii);
                    } catch (RuntimeException x) {
                        return null;
                    }
                });
                if (q != null && (p == null || q.x < p.x)) {
                    p = q; // ganz links steht der älteste
                }
            }
        }
        anklicken("aeltester", flaeche(s, new Rectangle(p.x - 6, p.y - 6, 12, 12)));
        ruhe(1200);
        parken();
        bild("gewaehlt");
        JTable t = holen(() -> programm.getSheets().getResultView().getTable());
        ort("zeile", tabellenzeile(t, holen(t::getSelectedRow)));
        System.out.println("Gewählt: " + holen(() -> t.getValueAt(t.getSelectedRow(), 1)));
    }

    /** Dieselbe Frage wie in E07, über drei Zeilen geschrieben. */
    static final String TUERME = "SELECT name, meer, baujahr, hoehe\n  FROM leuchtturm\n ORDER BY name;";

    private void frage(String name, JTextComponent editor, String sql) throws Exception {
        schreibe(name, editor, sql.strip(), 4);
        strg(editor, KeyEvent.VK_ENTER);
        parken();
        ruhe(300);
    }

    /** Wartet, bis das Diagramm ausgezeichnet ist, und nimmt es auf. */
    private void ruhig(String name, ChartView d) throws Exception {
        ruhe(3500);
        parken();
        bild(name);
        System.out.println(name + ": " + holen(d::getTitleText));
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of(System.getProperty("film.mitschnitt2", "mitschnitt_staffel2.jsonl"), "mitschnitt.jsonl");
    }
}
