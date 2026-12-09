package com.dan.oradev.map;

import com.dan.oradev.sql.ResultCursor;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Die Ebenen der Karte und die Auswahl; die Karte, die Ebenenliste und die Grids hören zu. */
public final class MapModel {

    /** Meldungen des Modells (auf dem EDT). */
    public interface Listener {
        /** Ebenen kamen dazu, gingen weg, wurden ein- oder ausgeblendet oder bekamen Zeilen. */
        void layersChanged();

        /**
         * @param source wer die Auswahl gesetzt hat (Karte, Grid …), damit der Auslöser sich nicht selbst antwortet
         */
        void selectionChanged(MapLayer layer, int row, Object source);
    }

    /** Farben neuer Ebenen, gut zu unterscheiden auf dunklem Grund. */
    private static final int[] PALETTE = {0x2EC4B6, 0xF4B942, 0xFF6B6B, 0xA78BFA, 0x9BE564, 0x4CC9F0, 0xF472B6,
        0xFB923C};

    private final List<MapLayer> layers = new ArrayList<MapLayer>();
    private final List<Listener> listeners = new ArrayList<Listener>();
    private MapLayer selectedLayer;
    private int selectedRow = -1;
    private int colorIndex;

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Die Ebenen von unten nach oben. */
    public List<MapLayer> getLayers() {
        return Collections.unmodifiableList(layers);
    }

    public MapLayer find(String id) {
        for (MapLayer l : layers) {
            if (l.getId().equals(id)) {
                return l;
            }
        }
        return null;
    }

    public MapLayer layerOf(ResultCursor cursor) {
        for (MapLayer l : layers) {
            if (l.getCursor() == cursor) {
                return l;
            }
        }
        return null;
    }

    /**
     * Legt eine Ebene für ein Ergebnis an. Gibt es schon eine Ebene derselben
     * Quelle, tritt die neue an ihre Stelle und übernimmt Farbe und Sichtbarkeit.
     *
     * @return die Ebene oder {@code null}, wenn das Ergebnis keine Geometriespalte hat
     */
    public MapLayer show(String id, String name, ResultCursor cursor) {
        int column = cursor == null ? -1 : cursor.geometryColumn();
        if (column < 0) {
            return null;
        }
        MapLayer old = find(id);
        if (old != null && old.getCursor() == cursor) {
            return old;
        }
        Color color = old != null ? old.getColor() : new Color(PALETTE[colorIndex++ % PALETTE.length]);
        final MapLayer layer = new MapLayer(id, name, cursor, column, color);
        layer.setChangeListener(this::fireLayers);
        if (old != null) {
            layer.setVisible(old.isVisible());
            if (selectedLayer == old) {
                clearSelection(this);
            }
            layers.set(layers.indexOf(old), layer);
            old.dispose();
        } else {
            layers.add(layer);
        }
        fireLayers();
        return layer;
    }

    public void remove(MapLayer layer) {
        if (layers.remove(layer)) {
            if (selectedLayer == layer) {
                clearSelection(this);
            }
            layer.dispose();
            fireLayers();
        }
    }

    public void clear() {
        for (MapLayer l : new ArrayList<MapLayer>(layers)) {
            remove(l);
        }
    }

    public void setVisible(MapLayer layer, boolean visible) {
        if (layer.isVisible() != visible) {
            layer.setVisible(visible);
            if (!visible && selectedLayer == layer) {
                clearSelection(this);
            }
            fireLayers();
        }
    }

    /** Die Ebene, deren Koordinatensystem die Karte bestimmt: die unterste mit gelesener Geometrie. */
    public MapLayer getLeader() {
        for (MapLayer l : layers) {
            if (l.isSpaceKnown()) {
                return l;
            }
        }
        return null;
    }

    /**
     * {@code true}, wenn die Ebene ins Koordinatensystem der Karte passt.
     * Umgerechnet wird nicht: Grad passt zu Grad, ein ebenes System nur zu sich selbst.
     */
    public boolean fits(MapLayer layer) {
        MapLayer lead = getLeader();
        if (lead == null || lead == layer || !layer.isSpaceKnown()) {
            return true;
        }
        if (lead.isGeodetic() != layer.isGeodetic()) {
            return false;
        }
        return lead.isGeodetic() || lead.getSrid() == layer.getSrid();
    }

    /** {@code true}, wenn die Karte in Länge/Breite arbeitet. */
    public boolean isGeodetic() {
        MapLayer lead = getLeader();
        return lead != null && lead.isGeodetic();
    }

    public MapLayer getSelectedLayer() { return selectedLayer; }
    public int getSelectedRow() { return selectedRow; }

    /** Wählt die Zeile einer Ebene; das Grid und die Karte ziehen nach. */
    public void select(MapLayer layer, int row, Object source) {
        if (layer == selectedLayer && row == selectedRow) {
            return;
        }
        selectedLayer = layer;
        selectedRow = layer == null ? -1 : row;
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.selectionChanged(selectedLayer, selectedRow, source);
        }
    }

    public void clearSelection(Object source) {
        select(null, -1, source);
    }

    private void fireLayers() {
        for (Listener l : new ArrayList<Listener>(listeners)) {
            l.layersChanged();
        }
    }
}
