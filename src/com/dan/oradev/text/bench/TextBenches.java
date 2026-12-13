package com.dan.oradev.text.bench;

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

/** Öffnet und verwaltet die Textsuche-Werkbänke in der mittleren Zone, eine je Verbindung. */
public final class TextBenches {

    /** Liefert den Runner einer Verbindung. */
    public interface Runners {
        SqlRunner runner(String profileId);
    }

    private final DockPane dock;
    private final ConnectionManager manager;
    private final Runners runners;
    private final TextBench.Host host;
    private final Map<String, TextBench> benches = new LinkedHashMap<String, TextBench>();

    public TextBenches(DockPane dock, ConnectionManager manager, Runners runners, TextBench.Host host) {
        this.dock = dock;
        this.manager = manager;
        this.runners = runners;
        this.host = host;
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                TextBench b = benches.remove(view.getId());
                if (b != null) {
                    b.closed();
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
                String id = idOf(session.getProfile().getId());
                if (benches.containsKey(id)) {
                    dock.removeView(id);
                    TextBench b = benches.remove(id);
                    if (b != null) {
                        b.closed();
                    }
                }
            }

            @Override
            public void activeSessionChanged(OraSession session) { }
        });
    }

    /** Kennung der Ansicht; mit Doppelpunkt, damit das Dock sie nicht in den Einstellungen merkt. */
    public static String idOf(String profileId) {
        return "textbench:" + profileId;
    }

    /** Öffnet die Werkbank einer Verbindung oder holt die vorhandene nach vorn. */
    public TextBench open(String profileId) {
        return open(profileId, null, null);
    }

    /**
     * Öffnet die Werkbank und wählt einen Index; {@code owner}/{@code index}
     * dürfen {@code null} sein (dann der erste Index des eigenen Schemas).
     */
    public TextBench open(String profileId, String owner, String index) {
        String id = idOf(profileId);
        TextBench bench = benches.get(id);
        if (bench == null) {
            OraSession session = manager.getSession(profileId);
            SqlRunner runner = runners.runner(profileId);
            if (session == null || runner == null) {
                host.status("Nicht verbunden: Die Textsuche-Werkbank lässt sich nicht öffnen");
                return null;
            }
            String schema = session.getCurrentSchema().isEmpty() ? session.getProfile().getUser().toUpperCase()
                    : session.getCurrentSchema();
            bench = new TextBench(profileId, schema, runner, host);
            benches.put(id, bench);
            dock.addView(new DockView(id, "Textsuche " + session.getProfile().getName(), bench, FIconType.SEARCH, true),
                    DockZone.CENTER);
            if (index != null) {
                bench.open(owner == null ? schema : owner, index);
            }
            bench.load();
        } else {
            dock.showView(id);
            if (index != null) {
                bench.open(owner == null ? bench.getSchema() : owner, index);
            }
        }
        return bench;
    }

    /** Die Werkbank, die in der Mitte vorn liegt, oder {@code null}. */
    public TextBench getActive() {
        DockView v = dock.getSelectedView(DockZone.CENTER);
        return v == null ? null : benches.get(v.getId());
    }

    /** Die Werkbank einer Verbindung oder {@code null}. */
    public TextBench get(String profileId) {
        return benches.get(idOf(profileId));
    }

    public int getOpenCount() {
        return benches.size();
    }

    /** Alle offenen Werkbänke (für das Thema und Tests). */
    public java.util.List<TextBench> all() {
        return new ArrayList<TextBench>(benches.values());
    }
}
