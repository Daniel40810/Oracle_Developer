package com.dan.oradev.dock;

import com.dan.ficons.FIcon;

import javax.swing.JComponent;

/** Eine Ansicht im Dock: eindeutige Id, Titel und Inhalt. */
public final class DockView {

    private final String id;
    private final String title;
    private final JComponent component;
    private final FIcon icon;
    private final boolean closeable;

    public DockView(String id, String title, JComponent component, FIcon icon, boolean closeable) {
        if (id == null || id.isEmpty() || component == null) {
            throw new IllegalArgumentException("id und component sind Pflicht");
        }
        this.id = id;
        this.title = title == null ? id : title;
        this.component = component;
        this.icon = icon;
        this.closeable = closeable;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public JComponent getComponent() { return component; }
    public FIcon getIcon() { return icon; }
    public boolean isCloseable() { return closeable; }
}
