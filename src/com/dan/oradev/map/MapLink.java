package com.dan.oradev.map;

import com.dan.fbutton.FButton;
import com.dan.oradev.gdal.GdalSetup;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.raster.FileRasterSource;
import com.dan.oradev.raster.GeoRasterSource;
import com.dan.oradev.raster.RasterFile;
import com.dan.oradev.raster.RasterRef;
import com.dan.oradev.raster.RasterSource;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * Koppelt Ergebnis-Grids und Karte. Ein Grid mit Geometriespalte bekommt den
 * Knopf „Karte"; liegt sein Ergebnis als Ebene auf der Karte, wählt eine
 * Zeile im Grid die Geometrie und ein Klick auf die Geometrie die Zeile.
 * Ein Grid mit GeoRaster-Spalte bekommt den Knopf „Raster": Er legt das
 * Raster der gewählten Zeile als Ebene auf die Karte.
 */
public final class MapLink implements MapModel.Listener {

    /** Was die Kopplung vom Hauptfenster braucht. */
    public interface Host {
        /** Kartenansicht öffnen oder nach vorn holen. */
        void showMap();

        void status(String text);

        /** Diese Meldung über die Auswahl ist überholt; steht sie noch da, gehört sie weg. */
        default void outdated(String text) { }

        /** Runner der aktiven Verbindung oder {@code null}; über ihn liest die Karte GeoRaster. */
        default SqlRunner runner() {
            return null;
        }

        /** Die GDAL-Installationen oder {@code null}; mit ihnen kommen auch Dateien auf die Karte, die kein schlichtes TIFF sind. */
        default GdalSetup gdal() {
            return null;
        }

        /** {@code true}: Ergebnisse mit Geometrie bekommen den Knopf „Export". */
        default boolean canExport() {
            return false;
        }

        /** Übergibt ein Ergebnis dem Export für Vektordateien. */
        default void exportResult(ResultCursor cursor, String name) { }
    }

    /** Längere Texte taugen nicht als Name einer Zeile in der Statuszeile. */
    private static final int NAME_LENGTH = 60;

    private final MapModel model;
    private final MapView view;
    private final Host host;
    private final List<ResultGrid> grids = new ArrayList<ResultGrid>();
    private final Map<ResultGrid, ListSelectionListener> selectionListeners =
            new IdentityHashMap<ResultGrid, ListSelectionListener>();
    private final Map<ResultGrid, FButton> rasterButtons = new IdentityHashMap<ResultGrid, FButton>();
    private final Map<ResultGrid, FButton> exportButtons = new IdentityHashMap<ResultGrid, FButton>();
    private final Set<String> pending = new HashSet<String>();
    private boolean syncing;
    /** Die letzte Meldung über eine auf der Karte gewählte Geometrie. */
    private String said = "";

    public MapLink(MapView view, Host host) {
        this.view = view;
        this.model = view.getModel();
        this.host = host;
        model.addListener(this);
    }

    /**
     * Meldet ein Grid an.
     *
     * @param name liefert den Namen der Quelle, die das Grid gerade zeigt („SQL 1", „DEMO.NETWORK_EDGES")
     * @return der Knopf „Karte" in der Fußzeile des Grids
     */
    public FButton attach(final ResultGrid grid, final Supplier<String> name) {
        final FButton button = grid.addFooterButton("Karte", () -> show(grid.getResult(), name.get()));
        button.setVisible(grid.getResult() != null && grid.getResult().geometryColumn() >= 0);
        final FButton raster = grid.addFooterButton("Raster", () -> showRasterOf(grid));
        raster.setToolTipText("Legt das GeoRaster der gewählten Zeile auf die Karte");
        raster.setVisible(grid.getResult() != null && grid.getResult().hasRasters());
        rasterButtons.put(grid, raster);
        final FButton export = host.canExport() ? grid.addFooterButton("Export", () -> host.exportResult(grid.getResult(), name.get()))
                : null;
        if (export != null) {
            export.setToolTipText("Schreibt das Ergebnis als Vektordatei: GeoPackage, Shapefile, GeoJSON, KML, GPX oder CSV mit WKT");
            export.setVisible(grid.getResult() != null && grid.getResult().geometryColumn() >= 0);
            exportButtons.put(grid, export);
        }
        grid.setResultListener(cursor -> {
            boolean geo = cursor != null && cursor.geometryColumn() >= 0;
            button.setVisible(geo);
            if (export != null) {
                export.setVisible(geo);
            }
            raster.setVisible(cursor != null && cursor.hasRasters());
            if (!geo) {
                return;
            }
            String id = name.get();
            if (pending.contains(id)) {
                show(cursor, id);
            } else if (model.find(id) != null && model.find(id).getCursor() != cursor) {
                // Die Quelle liegt schon auf der Karte: das neue Ergebnis tritt an ihre Stelle
                model.show(id, id, cursor);
                view.getCanvas().fit();
            }
        });
        ListSelectionListener l = (ListSelectionEvent e) -> {
            if (syncing || e.getValueIsAdjusting()) {
                return;
            }
            host.outdated(said);
            MapLayer layer = model.layerOf(grid.getResult());
            int row = grid.getSelectedRow();
            if (layer != null && row >= 0) {
                model.select(layer, row, grid);
            }
        };
        grid.getTable().getSelectionModel().addListSelectionListener(l);
        selectionListeners.put(grid, l);
        grids.add(grid);
        return button;
    }

    /** Der Knopf „Raster" eines angemeldeten Grids oder {@code null}. */
    /** Der Knopf „Export" eines angemeldeten Grids oder {@code null}. */
    public FButton getExportButton(ResultGrid grid) {
        return exportButtons.get(grid);
    }

    public FButton getRasterButton(ResultGrid grid) {
        return rasterButtons.get(grid);
    }

    /** Meldet ein Grid ab (geschlossene Objektansicht). Seine Ebene bleibt auf der Karte. */
    public void detach(ResultGrid grid) {
        grids.remove(grid);
        rasterButtons.remove(grid);
        exportButtons.remove(grid);
        ListSelectionListener l = selectionListeners.remove(grid);
        if (l != null) {
            grid.getTable().getSelectionModel().removeListSelectionListener(l);
        }
        grid.setResultListener(null);
    }

    /** Merkt vor: Das nächste Ergebnis dieser Quelle soll auf die Karte. */
    public void request(String name) {
        pending.add(name);
    }

    /**
     * Legt ein Ergebnis als Ebene auf die Karte und öffnet sie.
     *
     * @return die Ebene oder {@code null}, wenn das Ergebnis keine Geometriespalte hat
     */
    public MapLayer show(ResultCursor cursor, String name) {
        pending.remove(name);
        if (cursor == null) {
            host.status("Kein Ergebnis für die Karte");
            return null;
        }
        MapLayer layer = model.show(name, name, cursor);
        if (layer == null) {
            host.status("Dieses Ergebnis hat keine Geometriespalte (SDO_GEOMETRY)");
            return null;
        }
        host.showMap();
        view.getCanvas().fit();
        if (!model.fits(layer)) {
            host.status(name + " wird nicht dargestellt: " + LayerList.space(layer) + ", die Karte ist "
                    + model.spaceText() + ". In SQL mit SDO_CS.TRANSFORM umrechnen.");
        } else {
            host.status(name + " auf der Karte: " + view.getLayerList().stateText(layer));
        }
        return layer;
    }

    // ------------------------------------------------------------------ Raster

    private static String firstLine(String text) {
        String t = text == null ? "" : text.trim();
        int nl = t.indexOf('\n');
        t = nl < 0 ? t : t.substring(0, nl).trim();
        return t.length() <= 110 ? t : t.substring(0, 109) + "…";
    }

    /** Legt das GeoRaster der gewählten Zeile eines Grids auf die Karte; bei genau einer Zeile braucht es keine Auswahl. */
    public void showRasterOf(ResultGrid grid) {
        ResultCursor cursor = grid.getResult();
        if (cursor == null || !cursor.hasRasters()) {
            host.status("Dieses Ergebnis hat keine GeoRaster-Spalte");
            return;
        }
        int row = grid.getSelectedRow();
        if (row < 0 && cursor.getRowCount() == 1) {
            row = 0;
        }
        if (row < 0) {
            host.status("Erst eine Zeile wählen: Jede Zeile ist ein eigenes Raster");
            return;
        }
        String[] ref = cursor.rasterOf(row);
        long id;
        try {
            id = ref == null ? -1 : Long.parseLong(ref[1]);
        } catch (NumberFormatException ex) {
            id = -1;
        }
        if (id < 0) {
            int col = cursor.rasterColumn();
            if (col >= 0 && !cursor.getRow(row)[col].isNull() && cursor.getRasterProblem() != null) {
                // das Raster ist da, aber weder Treiber noch Datenbank haben verraten, wo seine Zellen liegen
                String name = cursor.getColumns().get(col).getName();
                host.status("Der Verweis des GeoRaster ließ sich nicht lesen (" + firstLine(cursor.getRasterProblem())
                        + "). Abhilfe: in der Abfrage t." + name + ".rasterDataTable AS rdt und t." + name
                        + ".rasterID AS raster_id mit ausgeben");
            } else {
                host.status("Die Zeile " + (row + 1) + " trägt kein GeoRaster");
            }
            return;
        }
        showRaster(new RasterRef(ref[0], id), null);
    }

    /**
     * Öffnet ein GeoRaster über die aktive Verbindung und legt es als Ebene auf die Karte.
     *
     * @param label Name der Ebene; {@code null}: Tabelle und Nummer des Rasters
     */
    public void showRaster(final RasterRef ref, String label) {
        SqlRunner runner = host.runner();
        if (runner == null) {
            host.status("Nicht verbunden: Ein GeoRaster liest die Karte über die Verbindung");
            return;
        }
        host.status("Raster " + ref + " wird geöffnet …");
        GeoRasterSource.open(runner, ref, label, new GeoRasterSource.OpenCallback() {
            @Override
            public void opened(GeoRasterSource source) {
                add("raster:" + ref.getRdt().toUpperCase(java.util.Locale.ROOT) + ":" + ref.getRasterId(), source);
            }

            @Override
            public void failed(String problem) {
                host.status("Raster nicht geöffnet: " + problem);
            }
        });
    }

    /**
     * Legt eine Rasterdatei als Ebene auf die Karte. Hat die Karte schon ein
     * anderes Koordinatensystem, rechnet GDAL die Datei dafür um.
     */
    public void showFile(final File file, RasterFile info) {
        int target = 0;
        if (info != null && info.getEpsg() > 0 && info.getExtent() != null && model.hasSpace()) {
            double[] e = info.getExtent();
            boolean fileGeodetic = MapLayer.isGeodetic(info.getEpsg(), e[0], e[1], e[2], e[3]);
            if (model.isGeodetic()) {
                target = fileGeodetic ? 0 : 4326;
            } else if (model.getSrid() > 0 && model.getSrid() != info.getEpsg()) {
                target = model.getSrid();
            }
        }
        host.status(file.getName() + " wird für die Karte geöffnet" + (target > 0 ? " und nach EPSG:" + target + " umgerechnet" : "") + " …");
        FileRasterSource.open(file, info, host.gdal(), target, new FileRasterSource.OpenCallback() {
            @Override
            public void opened(FileRasterSource source) {
                add("datei:" + file.getAbsolutePath(), source);
            }

            @Override
            public void failed(String problem) {
                host.status(file.getName() + " nicht auf der Karte: " + problem);
            }
        });
    }

    private RasterLayer add(String id, RasterSource source) {
        String name = source.getMeta().getLabel();
        if (!source.getMeta().isGeoreferenced()) {
            host.status(name + " hat keine Georeferenz und kann nicht auf die Karte. "
                    + "SDO_GEOR.georeference gibt einem GeoRaster seine Lage");
            source.dispose();
            return null;
        }
        RasterLayer layer = model.showRaster(id, name, source);
        host.showMap();
        if (!model.fits(layer)) {
            host.status(name + " wird nicht dargestellt: " + LayerList.space(layer) + ", die Karte ist " + model.spaceText());
            return layer;
        }
        if (view.getCanvas().getWidth() > 0) {
            view.getCanvas().zoomTo(layer);
        } else {
            view.getCanvas().fit();
        }
        String note = source instanceof FileRasterSource && !((FileRasterSource) source).getNote().isEmpty()
                ? " (" + ((FileRasterSource) source).getNote() + ")" : "";
        host.status(name + " auf der Karte: " + source.getMeta().summary() + note);
        return layer;
    }

    @Override
    public void layersChanged() {
        // nichts: die Grids hängen nur an der Auswahl
    }

    @Override
    public void selectionChanged(MapLayer layer, int row, Object source) {
        boolean inGrid = false;
        syncing = true;
        try {
            for (ResultGrid g : new ArrayList<ResultGrid>(grids)) {
                if (g == source || g.getResult() == null) {
                    continue;
                }
                if (layer != null && g.getResult() == layer.getCursor()) {
                    g.selectRow(row);
                    inGrid = true;
                } else if (model.layerOf(g.getResult()) != null) {
                    // Die Auswahl liegt woanders oder ist aufgehoben: kein Grid zeigt eine veraltete
                    g.getTable().clearSelection();
                }
            }
        } finally {
            syncing = false;
        }
        if (source == view.getCanvas()) {
            said = layer == null ? "Auswahl aufgehoben" : (inGrid ? "Zeile " + (row + 1) + " im Grid gewählt"
                    : layer.getName() + ": Zeile " + (row + 1) + " auf der Karte gewählt") + nameOf(layer.getCursor(), row);
            host.status(said);
        }
    }

    /** Woran man die Zeile erkennt: ihr erster kurzer Text, sonst ihr erster Wert, als „  ·  ORT = Kap Arkona“; sonst leer. */
    private static String nameOf(ResultCursor cursor, int row) {
        if (cursor == null || row < 0 || row >= cursor.getRowCount()) {
            return "";
        }
        Cell[] cells = cursor.getRow(row);
        int best = -1;
        for (int i = 0; i < cells.length; i++) {
            Cell c = cells[i];
            boolean value = c.getKind() == Cell.Kind.TEXT || c.getKind() == Cell.Kind.NUMBER || c.getKind() == Cell.Kind.DATE;
            if (!value || c.getText().isEmpty() || c.getText().length() > NAME_LENGTH || c.getText().indexOf('\n') >= 0) {
                continue;
            }
            if (c.getKind() == Cell.Kind.TEXT) {
                best = i;
                break;
            }
            if (best < 0) {
                best = i;
            }
        }
        return best < 0 ? "" : "  ·  " + cursor.getColumns().get(best).getName() + " = " + cells[best].getText();
    }
}
