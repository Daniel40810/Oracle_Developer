package com.dan.oradev.dock;

/** Ereignisse des {@link DockPane}. */
public interface DockListener {

    void viewClosed(DockView view, DockZone zone);

    void viewMoved(DockView view, DockZone from, DockZone to);

    /** Eine Ansicht ist in ihrer Zone nach vorn gekommen. */
    void viewSelected(DockView view, DockZone zone);
}
