package com.dan.oradev.map;

import com.dan.oradev.raster.RasterSource;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.tiles.Basemap;
import com.dan.oradev.tiles.TileMath;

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
    private final List<RasterLayer> rasters = new ArrayList<RasterLayer>();
    private final List<Listener> listeners = new ArrayList<Listener>();
    private MapLayer selectedLayer;
    private int selectedRow = -1;
    private int colorIndex;
    private final Basemap basemap;

    public MapModel() {
        this(new Basemap());
    }

    /** Ein Modell mit eigenem Kachelhintergrund (Tests: eigener Zwischenspeicher, eigener Server). */
    public MapModel(Basemap basemap) {
        this.basemap = basemap;
    }

    /** Der Kachelhintergrund; er liegt unter allen Ebenen und bleibt beim Leeren der Karte. */
    public Basemap getBasemap() {
        return basemap;
    }

    /**
     * Wie die Kacheln zu den Koordinaten der Karte stehen: Länge/Breite (in
     * Mercator gezeichnet) oder Web-Mercator in Metern; {@code null}, wenn die
     * Karte kein System hat oder ein anderes ebenes (dort gibt es keine Kacheln).
     */
    public TileMath.Space tileSpace() {
        if (!hasSpace()) {
            return null;
        }
        if (isGeodetic()) {
            return TileMath.Space.GEO;
        }
        return TileMath.isWebMercator(getSrid()) ? TileMath.Space.WEB_MERCATOR : null;
    }

    /** {@code true}, wenn die Liste der Ebenen etwas zeigt (dann steht auch der Hintergrund darin). */
    public boolean isEmpty() {
        return layers.isEmpty() && rasters.isEmpty();
    }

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
            if (old.getColorColumnName() != null) {
                // gefärbt nach einer Spalte: gilt auch für das neue Ergebnis, wenn es die Spalte hat
                layer.setColorBy(old.getColorColumnName(), old.getPalette());
            }
            if (selectedLayer == old) {
                clearSelection(this);
            }
            layers.set(layers.indexOf(old), layer);
            old.dispose();
        } else {
            layers.add(layer);
            if (cursor.getColorHint() != null) {
                // z. B. die Textsuche-Werkbank: nach dem Score gefärbt, hoch = gelb
                layer.setColorBy(cursor.getColorHint(), com.dan.oradev.raster.RasterStyle.Palette.SPECTRUM);
            }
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
        for (RasterLayer r : new ArrayList<RasterLayer>(rasters)) {
            remove(r);
        }
    }

    // ------------------------------------------------------------------ Raster

    /** Die Rasterebenen von unten nach oben; sie liegen alle unter den Geometrien. */
    public List<RasterLayer> getRasters() {
        return Collections.unmodifiableList(rasters);
    }

    public RasterLayer findRaster(String id) {
        for (RasterLayer r : rasters) {
            if (r.getId().equals(id)) {
                return r;
            }
        }
        return null;
    }

    /**
     * Legt eine Rasterebene an und lädt ihre Übersicht. Gibt es schon eine
     * Ebene derselben Quelle, tritt die neue an ihre Stelle und übernimmt
     * Darstellung und Sichtbarkeit.
     */
    public RasterLayer showRaster(String id, String name, RasterSource source) {
        final RasterLayer layer = new RasterLayer(id, name, source);
        layer.setChangeListener(this::fireLayers);
        RasterLayer old = findRaster(id);
        if (old != null) {
            layer.setVisible(old.isVisible());
            layer.getStyle().setPalette(old.getStyle().getPalette());
            layer.getStyle().setHillshade(old.getStyle().isHillshade());
            layer.getStyle().setOpacity(old.getStyle().getOpacity());
            rasters.set(rasters.indexOf(old), layer);
            old.dispose();
        } else {
            rasters.add(layer);
        }
        layer.start();
        fireLayers();
        return layer;
    }

    public void remove(RasterLayer layer) {
        if (rasters.remove(layer)) {
            layer.dispose();
            fireLayers();
        }
    }

    public void setVisible(RasterLayer layer, boolean visible) {
        if (layer.isVisible() != visible) {
            layer.setVisible(visible);
            fireLayers();
        }
    }

    /** Die Rasterebene, die das Koordinatensystem der Karte bestimmt: die unterste mit Georeferenz. */
    public RasterLayer getRasterLeader() {
        for (RasterLayer r : rasters) {
            if (r.getMeta().isGeoreferenced()) {
                return r;
            }
        }
        return null;
    }

    /** {@code true}, wenn die Rasterebene ins Koordinatensystem der Karte passt. */
    public boolean fits(RasterLayer layer) {
        if (!layer.getMeta().isGeoreferenced()) {
            return false;
        }
        RasterLayer lead = getRasterLeader();
        if (lead == null || lead == layer) {
            return true;
        }
        if (lead.isGeodetic() != layer.isGeodetic()) {
            return false;
        }
        return lead.isGeodetic() || lead.getSrid() == layer.getSrid();
    }

    // ------------------------------------------------------------------ Koordinatensystem

    /** {@code true}, sobald eine Ebene das Koordinatensystem der Karte festlegt. */
    public boolean hasSpace() {
        return getRasterLeader() != null || getLeader() != null;
    }

    /**
     * SRID der Karte. Raster gehen vor: Geometrien lassen sich in SQL
     * umrechnen, ein Raster nicht ohne Weiteres.
     */
    public int getSrid() {
        RasterLayer r = getRasterLeader();
        if (r != null) {
            return r.getSrid();
        }
        MapLayer lead = getLeader();
        return lead == null ? 0 : lead.getSrid();
    }

    /** Das Koordinatensystem der Karte in Worten. */
    public String spaceText() {
        if (!hasSpace()) {
            return "unbestimmt";
        }
        return spaceText(isGeodetic(), getSrid());
    }

    static String spaceText(boolean geodetic, int srid) {
        if (geodetic) {
            return "Länge/Breite (SRID " + srid + ")";
        }
        return srid == 0 ? "eben, ohne SRID" : "eben (SRID " + srid + ")";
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

    /**
     * Die unterste Ebene mit gelesener Geometrie. Sie bestimmt das
     * Koordinatensystem der Karte, solange kein Raster darauf liegt; für die
     * Karte als Ganzes gelten {@link #hasSpace()}, {@link #getSrid()} und {@link #isGeodetic()}.
     */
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
        if (!layer.isSpaceKnown()) {
            return true;
        }
        boolean geodetic;
        int srid;
        RasterLayer raster = getRasterLeader();
        if (raster != null) {
            geodetic = raster.isGeodetic();
            srid = raster.getSrid();
        } else {
            MapLayer lead = getLeader();
            if (lead == null || lead == layer) {
                return true;
            }
            geodetic = lead.isGeodetic();
            srid = lead.getSrid();
        }
        if (geodetic != layer.isGeodetic()) {
            return false;
        }
        return geodetic || srid == layer.getSrid();
    }

    /** {@code true}, wenn die Karte in Länge/Breite arbeitet. */
    public boolean isGeodetic() {
        RasterLayer raster = getRasterLeader();
        if (raster != null) {
            return raster.isGeodetic();
        }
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
