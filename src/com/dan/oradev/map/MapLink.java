package com.dan.oradev.map;

import com.dan.fbutton.FButton;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.ResultCursor;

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
 */
public final class MapLink implements MapModel.Listener {

    /** Was die Kopplung vom Hauptfenster braucht. */
    public interface Host {
        /** Kartenansicht öffnen oder nach vorn holen. */
        void showMap();

        void status(String text);
    }

    private final MapModel model;
    private final MapView view;
    private final Host host;
    private final List<ResultGrid> grids = new ArrayList<ResultGrid>();
    private final Map<ResultGrid, ListSelectionListener> selectionListeners =
            new IdentityHashMap<ResultGrid, ListSelectionListener>();
    private final Set<String> pending = new HashSet<String>();
    private boolean syncing;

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
        grid.setResultListener(cursor -> {
            boolean geo = cursor != null && cursor.geometryColumn() >= 0;
            button.setVisible(geo);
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

    /** Meldet ein Grid ab (geschlossene Objektansicht). Seine Ebene bleibt auf der Karte. */
    public void detach(ResultGrid grid) {
        grids.remove(grid);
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
                    + LayerList.space(model.getLeader()) + ". In SQL mit SDO_CS.TRANSFORM umrechnen.");
        } else {
            host.status(name + " auf der Karte: " + view.getLayerList().stateText(layer));
        }
        return layer;
    }

    @Override
    public void layersChanged() {
        // nichts: die Grids hängen nur an der Auswahl
    }

    @Override
    public void selectionChanged(MapLayer layer, int row, Object source) {
        syncing = true;
        try {
            for (ResultGrid g : new ArrayList<ResultGrid>(grids)) {
                if (g == source || g.getResult() == null) {
                    continue;
                }
                if (layer != null && g.getResult() == layer.getCursor()) {
                    g.selectRow(row);
                } else if (model.layerOf(g.getResult()) != null) {
                    // Die Auswahl liegt woanders oder ist aufgehoben: kein Grid zeigt eine veraltete
                    g.getTable().clearSelection();
                }
            }
        } finally {
            syncing = false;
        }
    }
}
