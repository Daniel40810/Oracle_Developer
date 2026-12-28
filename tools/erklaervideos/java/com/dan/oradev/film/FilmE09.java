package com.dan.oradev.film;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.File;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import com.dan.ficebergchart.FIcebergChart;
import com.dan.fsplitpane.FSplitPane;
import com.dan.fsplitpane.FSplitPaneOrientation;
import com.dan.oradev.app.MainWindow;
import com.dan.oradev.dba.CockpitSection;
import com.dan.oradev.dba.CockpitView;
import com.dan.oradev.meta.PillBar;
import com.dan.oradev.plan.PlanCanvas;
import com.dan.oradev.store.Settings;

/** E09 „Plan-Graph und Cockpit“: wie Oracle eine Abfrage ausführt, ein Kreuzprodukt, und die Lage der Datenbank. */
final class FilmE09 extends Regie {

    private FilmE09(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE09(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.rightzone", 0.40);
        s.putDouble("dock.bottom", 0.50);
        monitor.ergaenze(sql -> sql.contains("dba_tablespace_usage_metrics") ? speicher() : null);
    }

    /** Seit Phase 38 fragt der Abschnitt „Speicher“ auch nach den Dateien; aufgezeichnet ist die Frage davor. Diese Spalten bleiben leer. */
    private Map<String, Object> speicher() {
        Map<String, Object> alt = monitor.antwort("SELECT m.tablespace_name, t.contents");
        List<Object> spalten = new ArrayList<>((List<?>) alt.get("spalten"));
        List<Object> zeilen = new ArrayList<>();
        for (Object z : (List<?>) alt.get("zeilen")) {
            List<Object> neu = new ArrayList<>((List<?>) z);
            neu.addAll(Arrays.asList(null, null, null, null));
            zeilen.add(neu);
        }
        for (int i = 0; i < 4; i++) {
            spalten.add(List.of("X" + i, Types.VARCHAR, "VARCHAR2"));
        }
        Map<String, Object> m = new LinkedHashMap<>(alt);
        m.put("spalten", spalten);
        m.put("zeilen", zeilen);
        return m;
    }

    @Override
    void drehen() throws Exception {
        verbinden();
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());

        // ---- ein Plan
        edt(() -> editor.setText(Abfragen.PLAN_REGION.strip()));
        ruhe(300);
        parken();
        bild("start");
        plan(editor);
        bild("plan");
        PlanCanvas graph = programm.getPlanView().getCanvas();
        ort("graph", graph.getParent());
        karten("region", graph);

        // ---- ein Kreuzprodukt
        schreibe("kreuz", editor, Abfragen.PLAN_KREUZ.strip(), 6);
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(500);
        parken();
        bild("falsch");
        ort("ergebnis", programm.getSheets().getResultView());
        plan(editor);
        bild("warnung");
        karten("kreuz", graph);
        String mit = Abfragen.PLAN_VERBUNDEN.strip();
        String ohne = Abfragen.PLAN_KREUZ.strip();
        int stelle = ohne.indexOf("\n GROUP BY");
        String zeile = mit.substring(mit.indexOf("\n WHERE"), mit.indexOf("\n GROUP BY"));
        edt(() -> editor.setCaretPosition(stelle));
        tippe("verbinden", editor, zeile);
        strg(editor, KeyEvent.VK_ENTER);
        ruhe(500);
        parken();
        bild("richtig");
        plan(editor);
        bild("verbunden");
        karten("verbunden", graph);

        // ---- Cockpit: angemeldet ist der Lese-Benutzer, für den Plan ist jetzt kein Platz nötig
        verbinden(monitorProfil);
        edt(() -> programm.getDock().removeView(MainWindow.VIEW_PLAN));
        CockpitView c = programm.getCockpitView();
        befehl("view.cockpit");
        String sitzungen = CockpitSection.of(CockpitSection.Kind.SESSIONS).getDbaSql();
        for (Map<String, Object> stand : List.copyOf(monitor.staende(sitzungen))) { // die fünf Stände des Mitschnitts nacheinander
            monitor.setze(sitzungen, List.of(), stand);
            edt(c::refresh);
            ruhig();
            ruhe(900);
        }
        bis(() -> !c.isLoading() && !c.isIcebergLoading());
        trennlinie(c, false, 0.84);
        ruhe(300);
        trennlinie(c, true, 0.66);
        ruhe(1500);
        parken();
        bild("cockpit");
        ort("cockpit_feld", c);
        PillBar pillen = holen(() -> alle(c, PillBar.class).stream().filter(p -> p.getPillCount() >= 7).findFirst().orElseThrow());
        abschnitt("speicher", pillen, CockpitSection.Kind.STORAGE);
        abschnitt("eisberge", pillen, CockpitSection.Kind.SEGMENTS);
        FIcebergChart berge = holen(() -> alle(c, FIcebergChart.class).get(0));
        ort("berge", berge);
        float ab = holen(berge::getWaveTime);
        lauf("treiben", 6.6, (von, bis) -> edt(() -> {
            berge.setWaveTime(ab + (float) bis);
            berge.renderNow();
        }));
        abschnitt("teuer", pillen, CockpitSection.Kind.TOP_SQL);
    }

    private void abschnitt(String name, PillBar pillen, CockpitSection.Kind k) throws Exception {
        pille(name + "_pille", pillen, CockpitSection.of(k).getTitle());
        ruhe(1800);
        parken();
        bild(name);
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

    /** F10 und warten, bis der Graph steht. */
    private void plan(JTextComponent editor) throws Exception {
        edt(editor::requestFocusInWindow);
        taste(KeyEvent.VK_F10);
        ruhig();
        ruhe(700);
        parken();
    }

    /** Merkt sich, wo die Schritte des Plans liegen. */
    private void karten(String name, PlanCanvas graph) throws Exception {
        int n = holen(() -> graph.getModel().getNodes().size());
        for (int i = 0; i < n; i++) {
            int nr = i;
            Rectangle r = holen(() -> graph.bounds(graph.getModel().getNodes().get(nr)));
            ort(name + i, flaeche(graph, r));
        }
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of("mitschnitt_staffel3.jsonl", "mitschnitt_staffel2.jsonl", "mitschnitt.jsonl");
    }

    @Override
    protected List<String> mitschnitteMonitor() {
        return List.of("mitschnitt_staffel3_mon.jsonl");
    }
}
