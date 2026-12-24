package com.dan.oradev.film;

import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;

import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import com.dan.oradev.ps.PsConsoleView;
import com.dan.oradev.ps.PsScript;
import com.dan.oradev.ps.PsSession;

/** E07 „PowerShell“: Zeilen aus der Datenbank als Objekte, zurück ins Grid, Bindevariablen und Fehler. */
final class FilmE07 extends Regie {

    static final String SKRIPT = """
            $tuerme = sql '%s'

            $tuerme | Group-Object MEER | ForEach-Object {
                $hoehen = $_.Group | Measure-Object HOEHE -Average -Maximum
                [pscustomobject]@{
                    Meer     = $_.Name
                    Türme    = $_.Count
                    Mittel   = [math]::Round($hoehen.Average, 1)
                    Höchster = $hoehen.Maximum
                }
            } | Out-OraGrid 'Türme je Meer'
            """.formatted(Abfragen.TUERME);

    static final String BINDEN = """
            $hoch = sql '%s' `
                -Bind @{ meer = 'Ostsee'; hoehe = 35 }
            $hoch | Format-Table
            """.formatted(Abfragen.TUERME_BIND);

    private FilmE07(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE07(ordner("film.ziel"), ordner("film.heim")));
    }

    /** Unter Windows stünde hier dieser Pfad; gedreht wird unter Linux. */
    private static final String VORLAUF = "$global:PWD = [pscustomobject]@{ Path = 'C:\\Users\\Daniel' }";

    @Override
    void drehen() throws Exception {
        verbinden();
        PsSession sitzung = programm.getPsSession();
        edt(() -> sitzung.run(VORLAUF, null, "Vorlauf"));
        bis(sitzung::isReady);
        fertig();
        edt(() -> {
            sitzung.getLog().clear();
            programm.getStatusBar().setMessage("Bereit");
        });
        parken();
        bild("start");
        anklicken("neu", new Rectangle(322, 72, 40, 40));
        ruhe(600);
        parken();
        bild("skript");
        PsScript s = holen(() -> programm.getPsManager().getScripts().get(0));
        JTextComponent editor = s.getEditor().getTextComponent();
        ort("befehl", editor.getParent());

        // ---- abfragen und auswerten
        int erste = SKRIPT.indexOf('\n') + 1;
        schreibe("abfrage", editor, SKRIPT.substring(0, erste), 4);
        weiter("auswerten", editor, SKRIPT.substring(erste).stripTrailing(), 5);
        taste(KeyEvent.VK_F5);
        fertig();
        bild("gelaufen");
        JTable t = holen(() -> programm.getSheets().getResultView().getTable());
        System.out.println("Grid: " + holen(t::getRowCount) + " Zeilen, " + holen(t::getColumnCount) + " Spalten");
        ort("tabelle", programm.getSheets().getResultView());
        taste(KeyEvent.VK_F6);
        ruhe(3500);
        parken();
        bild("diagramm");
        ort("diagramm_feld", programm.getChartView());
        System.out.println(holen(programm.getChartView()::getTitleText));
        edt(() -> programm.getDock().removeView("chart"));
        anklicken("konsole", dockreiter("PowerShell"));

        // ---- Bindevariablen
        schreibe("binden", editor, BINDEN.strip(), 4);
        taste(KeyEvent.VK_F5);
        fertig();
        bild("gebunden");
        PsConsoleView k = programm.getConsoleView();
        ort("konsole_feld", k);

        // ---- Konsole
        JTextField zeile = k.getInput();
        ort("eingabe", zeile);
        konsole(k, zeile, "zaehlen", "$tuerme.Count");
        konsole(k, zeile, "fehler", "try { sql 'SELECT hohe FROM leuchtturm' } catch { 'Aufgefangen: ' + $_ }");
        System.out.println(holen(k::getTranscript));
    }

    /** Schreibt am Ende weiter; mehrere Zeichen je Bild. */
    private void weiter(String name, JTextComponent feld, String text, int zeichen) throws Exception {
        reihe(name, (text.length() + zeichen - 1) / zeichen, i -> edt(() -> feld.replaceSelection(text.substring(i * zeichen, Math.min(text.length(), (i + 1) * zeichen)))));
    }

    private void konsole(PsConsoleView k, JTextField zeile, String name, String befehl) throws Exception {
        tippe(name, zeile, befehl);
        robotEnter(zeile);
        fertig();
        bild(name + "_fertig");
    }

    private void fertig() throws Exception {
        ruhe(400);
        bis(() -> !programm.getPsSession().isBusy());
        ruhig();
        ruhe(500);
        parken();
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of(System.getProperty("film.mitschnitt2", "mitschnitt_staffel2.jsonl"), "mitschnitt.jsonl");
    }
}
