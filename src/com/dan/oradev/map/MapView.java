package com.dan.oradev.map;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.JPanel;

/** Die Kartenansicht im Dock: Kopfzeile mit Knöpfen, Kartenfläche, Ebenenliste. */
public final class MapView extends JPanel implements MapModel.Listener {

    private static final long serialVersionUID = 1L;

    private final transient MapModel model;
    private final MapCanvas canvas;
    private final LayerList layers;
    private final JPanel header = new JPanel(new BorderLayout());
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private String mouseText = "";
    private String infoText = " ";

    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public MapView(MapModel model) {
        super(new BorderLayout());
        this.model = model;
        canvas = new MapCanvas(model);
        layers = new LayerList(model);
        layers.setZoom(canvas::zoomTo);
        layers.setRasterZoom(canvas::zoomTo);
        canvas.setInfo(text -> {
            mouseText = text;
            updateInfo();
        });
        button("Alles zeigen", canvas::fit);
        button("Zur Auswahl", canvas::zoomToSelection);
        button("Messen", () -> canvas.setMeasuring(!canvas.isMeasuring()));
        button("Leeren", model::clear);
        buttons.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        header.add(buttons, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);
        add(layers, BorderLayout.SOUTH);
        model.addListener(this);
        applyTheme();
        updateInfo();
    }

    private void button(String label, Runnable action) {
        FButton b = new FButton(label);
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(e -> action.run());
        buttons.add(b);
    }

    public MapCanvas getCanvas() { return canvas; }
    public LayerList getLayerList() { return layers; }
    public MapModel getModel() { return model; }

    /** Text unten rechts in der Karte: Koordinaten unter der Maus, sonst das Koordinatensystem der Karte. */
    public String getInfoText() {
        return infoText;
    }

    private void updateInfo() {
        String text = mouseText;
        if (text == null || text.isEmpty()) {
            text = !model.hasSpace() ? " " : model.spaceText() + (model.isGeodetic() ? ", Mercator" : "");
        }
        infoText = text;
        canvas.setCornerText(text);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        FTheme.getInstance().addThemeListener(themeListener);
        applyTheme();
    }

    @Override
    public void removeNotify() {
        FTheme.getInstance().removeThemeListener(themeListener);
        super.removeNotify();
    }

    private void applyTheme() {
        setBackground(OraLook.bg());
        header.setBackground(OraLook.surface());
        repaint();
    }

    @Override
    public void layersChanged() {
        updateInfo();
        revalidate();
    }

    @Override
    public void selectionChanged(MapLayer layer, int row, Object source) {
        // die Kartenfläche und die Liste zeichnen selbst neu
    }
}
