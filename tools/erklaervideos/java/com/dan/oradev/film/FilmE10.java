package com.dan.oradev.film;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

import com.dan.oradev.map.MapCanvas;
import com.dan.oradev.raster.RasterView;
import com.dan.oradev.store.Settings;
import com.dan.oradev.vector.ExportFormat;
import com.dan.oradev.vector.ExportPanel;
import com.dan.oradev.vector.VectorView;

/** E10 „Raster und Vektor“: eine Tabelle als GeoPackage, die Datei auf der Karte, dazu ein Satellitenbild. */
final class FilmE10 extends Regie {

    private FilmE10(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE10(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    protected void einstellungen(Settings s) {
        s.putDouble("dock.bottom", 0.80);
        s.putDouble("dock.rightzone", 0.45);
    }

    @Override
    void drehen() throws Exception {
        File bild = new File(heim, "Bilder/Everest_Landsat.tif");
        File orte = new File(heim, "Dokumente/kuestenorte.gpkg");
        Files.deleteIfExists(orte.toPath());
        Files.copy(new File(System.getProperty("film.werkzeug", "tools/erklaervideos"), "daten/Everest_Landsat.tif").toPath(), bild.toPath(), StandardCopyOption.REPLACE_EXISTING);
        verbinden();
        parken();
        bild("start");

        // ---- hinaus
        VectorView v = programm.getVectorView();
        ExportPanel p = v.getExportPanel();
        anklicken("vektor", new Rectangle(1294, 72, 40, 40));
        bis(() -> v.getSetup().isScanned());
        ruhig();
        ruhe(600);
        pille("export", v.getPills(), "Export");
        ruhig();
        ruhe(500);
        parken();
        bild("leer");
        ort("quelle", p.getTableBox());
        javax.swing.JComboBox<?> format = holen(() -> alle(p, javax.swing.JComboBox.class).stream()
                .filter(x -> x.getItemCount() > 0 && x.getItemAt(0) instanceof ExportFormat).findFirst().orElseThrow());
        ort("format", format);
        bis(() -> !p.isProbing());
        edt(() -> p.setFile(orte));
        ruhe(500);
        parken();
        bild("bereit");
        ort("plan", holen(() -> (Component) teil(p, "preview")));
        ort("formular", p);
        anklicken("los", p.getRunButton());
        bis(() -> !p.isBusy() && p.getLast() != null);
        ruhe(700);
        parken();
        bild("geschrieben");
        System.out.println("Ausfuhr: " + p.getLast().getMessage());

        // ---- herein
        pille("import", v.getPills(), "Import");
        ruhe(400);
        parken();
        bild("import_leer");
        edt(() -> v.setFile(orte));
        bis(() -> !v.isReading());
        ruhig();
        ruhe(900);
        parken();
        bild("gelesen");
        ort("notiz", holen(() -> (Component) teil(v, "fileNote")));
        System.out.println(v.getFileNote() + " | " + v.getHintText());
        ort("knoepfe", v.getCreateButton());
        anklicken("ansehen", v.getLookButton());
        bis(() -> !v.isLooking());
        ruhe(1500);
        MapCanvas karte = programm.getMapView().getCanvas();
        edt(() -> programm.getMapView().getModel().getBasemap().setEnabled(true));
        edt(karte::fit);
        ruhe(400);
        karteFertig();
        parken();
        karteFertig();
        bild("karte");
        ort("karte_feld", karte);

        // ---- ein Satellitenbild
        RasterView r = programm.getRasterView();
        anklicken("raster", new Rectangle(1220, 72, 40, 40));
        ruhig();
        ruhe(600);
        parken();
        bild("raster_leer");
        edt(() -> r.setFile(bild));
        bis(() -> !r.isReading());
        ruhig();
        ruhe(900);
        parken();
        bild("raster_gelesen");
        ort("raster_notiz", holen(() -> (Component) teil(r, "fileNote")));
        System.out.println(r.getFileNote());
        anklicken("aufkarte", r.getFileToMapButton());
        ruhe(5000);
        karteFertig();
        parken();
        karteFertig();
        bild("everest");
        Point o = holen(karte::getLocationOnScreen);
        Rectangle f = holen(() -> flaeche(karte, null));
        for (int i = 1; i <= 3; i++) { // jede Stufe einzeln, damit auch ihre Kacheln da sind
            rolle("weiter" + i, karte, f.x + f.width / 2 - o.x, f.y + f.height / 2 - o.y, 2, 0.8);
            karteFertig();
            bild("stufe" + i);
        }
        parken();
        karteFertig();
        bild("umgebung");
    }

    @Override
    protected List<String> mitschnitte() {
        return List.of("mitschnitt_staffel3.jsonl", "mitschnitt_staffel2.jsonl", "mitschnitt.jsonl");
    }
}
