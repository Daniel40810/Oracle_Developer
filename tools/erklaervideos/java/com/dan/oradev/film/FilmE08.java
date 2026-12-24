package com.dan.oradev.film;

import java.awt.Container;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.List;

import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.text.JTextComponent;

import com.dan.fcheckbox.FCheckBox;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.info.ClaudeInfo;

/** E08 „Berichte und Claude-Info“: ein Skript als PDF, dann das ganze Schema als Steckbrief für Claude. */
final class FilmE08 extends Regie {

    private FilmE08(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE08(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        datenbank.ergaenze(new Nachtrag(datenbank, "CTX_DEMO")::antwort);
        verbinden();
        JTextComponent editor = holen(() -> programm.getSheets().getActive().getEditor().getTextComponent());
        edt(() -> editor.setText(Abfragen.SKRIPT.strip()));
        ruhe(400);
        parken();
        bild("start");
        taste(KeyEvent.VK_F5);
        ruhe(700);
        parken();
        bild("ausgabe");
        strg(editor, KeyEvent.VK_P);
        ruhe(1200);
        parken();
        bild("dialog");
        ort("bericht_fenster", dialog());
        FTextfield titel = holen(() -> alle((Container) dialog(), FTextfield.class).get(0));
        edt(titel::selectAll);
        tippe("titel", titel, "Lage an der Küste");
        ort("titel_feld", titel);
        anklicken("exportieren", knopf("Exportieren"));
        ruhe(4000);
        parken();
        bild("exportiert");
        seiten("SQL", 1, 2);

        // ---- der Steckbrief für Claude
        ClaudeInfo c = programm.getClaudeInfo();
        edt(() -> c.setOpenFiles(false));
        JTree baum = holen(() -> alle(programm.getConnectionsView(), JTree.class).get(0));
        menue("verbindung", holen(() -> flaeche(baum, baum.getRowBounds(0))), "claude", "Claude-Info …");
        ruhe(2500);
        parken();
        bild("info");
        ort("info_fenster", dialog());
        FTextfield projekt = holen(() -> alle((Container) dialog(), FTextfield.class).get(0));
        tippe("projekt", projekt, "Küstenarchiv");
        JTextArea auftrag = holen(() -> alle((Container) dialog(), JTextArea.class).stream().filter(JTextArea::isEditable).findFirst().orElseThrow());
        ort("projekt_feld", projekt);
        ort("auftrag_feld", auftrag);
        schreibe("auftrag", auftrag, "Eine Suchseite für die Leuchttürme und Orte an der Küste.", 2);
        ort("beispiele", holen(() -> alle((Container) dialog(), FCheckBox.class).stream().filter(b -> b.getText().startsWith("Beispielzeilen")).findFirst().orElseThrow()));
        anklicken("erstellen", knopf("Erstellen"));
        for (int i = 0; i < 400 && (i < 5 || holen(c::isBusy)); i++) {
            ruhe(150);
        }
        parken();
        bild("fertig");
        System.out.println("Claude-Info: " + c.getLast().getPdf() + " " + c.getLast().getPages() + " Seiten, " + c.getLast().getTokens() + " Tokens, " + c.getLast().getError());
        int turm = 1;
        while (!text(c.getLast().getPdf(), turm).contains("Spalte") || !text(c.getLast().getPdf(), turm).contains("KENNUNG")) {
            turm++;
        }
        seiten("Claude-Info", 1, turm);
    }

    /** Der Text einer Seite des PDF. */
    private static String text(File pdf, int seite) throws Exception {
        Process p = new ProcessBuilder("pdftotext", "-f", "" + seite, "-l", "" + seite, "-layout", pdf.getPath(), "-").redirectErrorStream(true).start();
        return new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Malt zwei Seiten des neuesten PDF mit diesem Anfang; der Schnitt legt sie über das Programm. */
    private void seiten(String anfang, int... nummern) throws Exception {
        File pdf = java.util.Arrays.stream(new File(heim, "Dokumente").listFiles((o, n) -> n.startsWith(anfang) && n.endsWith(".pdf")))
                .max(java.util.Comparator.comparingLong(File::lastModified)).orElseThrow();
        for (int i = 0; i < nummern.length; i++) {
            String ziel = new File(ausgabe(), "seite_" + anfang.toLowerCase(java.util.Locale.ROOT).replace('-', '_') + "_" + (i + 1)).getPath();
            new ProcessBuilder("pdftoppm", "-r", "220", "-f", "" + nummern[i], "-l", "" + nummern[i], "-singlefile", "-png", pdf.getPath(), ziel).inheritIO().start().waitFor();
            System.out.println(pdf.getName() + ", Seite " + nummern[i] + " → " + ziel + ".png");
        }
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of("mitschnitt_staffel3.jsonl", "mitschnitt_staffel2.jsonl", "mitschnitt.jsonl");
    }
}
