package com.dan.oradev.meta;

import com.dan.ficons.FIconType;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.sql.SqlRunner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Öffnet und verwaltet die Objektansichten der mittleren Zone. */
public final class ObjectViews {

    /** Liefert den Runner einer Verbindung; die Umsetzung liegt bei der Worksheet-Verwaltung. */
    public interface Runners {
        SqlRunner runner(String profileId);
    }

    private final DockPane dock;
    private final ConnectionManager manager;
    private final Runners runners;
    private final ObjectView.Host host;
    private final Map<String, ObjectView> views = new LinkedHashMap<String, ObjectView>();

    public ObjectViews(DockPane dock, ConnectionManager manager, Runners runners, ObjectView.Host host) {
        this.dock = dock;
        this.manager = manager;
        this.runners = runners;
        this.host = host;
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                ObjectView v = views.remove(view.getId());
                if (v != null) {
                    v.dispose();
                }
            }

            @Override
            public void viewMoved(DockView view, DockZone from, DockZone to) { }

            @Override
            public void viewSelected(DockView view, DockZone zone) { }
        });
        manager.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession session) { }

            @Override
            public void sessionClosed(OraSession session) {
                closeAll(session.getProfile().getId());
            }

            @Override
            public void activeSessionChanged(OraSession session) { }
        });
    }

    /** Schließt die Ansichten einer Verbindung; ohne Sitzung können sie nichts mehr laden. */
    private void closeAll(String profileId) {
        for (ObjectView v : new ArrayList<ObjectView>(views.values())) {
            if (v.getNode().getProfileId().equals(profileId)) {
                dock.removeView(v.getId());
            }
        }
    }

    /** Öffnet die Ansicht eines Objekts oder holt die vorhandene nach vorn. */
    public ObjectView open(CatalogNode node) {
        if (node.getKind() != CatalogNode.Kind.OBJECT) {
            return null;
        }
        String id = "obj:" + node.key();
        ObjectView existing = views.get(id);
        if (existing != null) {
            dock.showView(id);
            return existing;
        }
        OraSession session = manager.getSession(node.getProfileId());
        SqlRunner runner = runners.runner(node.getProfileId());
        if (session == null || runner == null) {
            host.status("Nicht verbunden: " + node.getName() + " lässt sich nicht öffnen");
            return null;
        }
        ObjectView view = new ObjectView(node, session, runner, host);
        views.put(id, view);
        dock.addView(new DockView(id, view.getTitle(), view.getComponent(), FIconType.DATABASE, true), DockZone.CENTER);
        host.status(Catalog.typeLabel(node.getType()) + " " + node.getOwner() + "." + node.getName() + " geöffnet");
        return view;
    }

    /** Die Objektansicht mit der Tastatur, sonst die, die in der Mitte vorn liegt; oder {@code null}. */
    public ObjectView getActive() {
        for (ObjectView ov : views.values()) {
            if (ov.hasFocus()) {
                return ov;
            }
        }
        DockView v = dock.getSelectedView(DockZone.CENTER);
        return v == null ? null : views.get(v.getId());
    }

    public int getOpenCount() {
        return views.size();
    }
}
