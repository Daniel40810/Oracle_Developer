package com.dan.oradev.profile;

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

/** Öffnet und verwaltet die Schema-Profile in der mittleren Zone, eines je Verbindung und Schema. */
public final class SchemaProfiles {

    /** Liefert den Runner einer Verbindung. */
    public interface Runners {
        SqlRunner runner(String profileId);
    }

    private final DockPane dock;
    private final ConnectionManager manager;
    private final Runners runners;
    private final SchemaProfileView.Host host;
    private final Map<String, SchemaProfileView> views = new LinkedHashMap<String, SchemaProfileView>();

    public SchemaProfiles(DockPane dock, ConnectionManager manager, Runners runners, SchemaProfileView.Host host) {
        this.dock = dock;
        this.manager = manager;
        this.runners = runners;
        this.host = host;
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                views.remove(view.getId());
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
                String id = session.getProfile().getId();
                for (SchemaProfileView v : new ArrayList<SchemaProfileView>(views.values())) {
                    if (v.getProfileId().equals(id)) {
                        dock.removeView(idOf(id, v.getOwner()));
                    }
                }
            }

            @Override
            public void activeSessionChanged(OraSession session) { }
        });
    }

    /** Kennung der Ansicht; mit Doppelpunkt, damit das Dock sie nicht in den Einstellungen merkt. */
    public static String idOf(String profileId, String owner) {
        return "schema:" + profileId + ":" + owner;
    }

    /** Öffnet das Profil eines Schemas und liest es, oder holt das vorhandene nach vorn. */
    public SchemaProfileView open(String profileId, String owner) {
        String id = idOf(profileId, owner);
        SchemaProfileView existing = views.get(id);
        if (existing != null) {
            dock.showView(id);
            return existing;
        }
        OraSession session = manager.getSession(profileId);
        SqlRunner runner = runners.runner(profileId);
        if (session == null || runner == null) {
            host.status("Nicht verbunden: Das Schema-Profil von " + owner + " lässt sich nicht öffnen");
            return null;
        }
        SchemaProfileView view = new SchemaProfileView(profileId, owner, runner, host);
        views.put(id, view);
        dock.addView(new DockView(id, "Profil " + owner, view, FIconType.DATABASE, true), DockZone.CENTER);
        view.load();
        return view;
    }

    /** Das Schema-Profil, das in der Mitte vorn liegt, oder {@code null}. */
    public SchemaProfileView getActive() {
        DockView v = dock.getSelectedView(DockZone.CENTER);
        return v == null ? null : views.get(v.getId());
    }

    public int getOpenCount() {
        return views.size();
    }
}
