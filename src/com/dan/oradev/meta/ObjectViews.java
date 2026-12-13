package com.dan.oradev.meta;

import com.dan.ficons.FIconType;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.TextCatalog;
import com.dan.oradev.text.TextIndexInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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

    /**
     * Öffnet die Ansicht eines Objekts oder holt die vorhandene nach vorn.
     *
     * <p>Indizes werden erst nachgeschlagen: Gehört der Indextyp CTXSYS, öffnet
     * die Ansicht eines Text-Index. Dann kommt die Ansicht etwas später, und
     * der Rückgabewert ist {@code null}; {@link #getActive()} liefert sie danach.</p>
     */
    public ObjectView open(CatalogNode node) {
        if (node.getKind() != CatalogNode.Kind.OBJECT) {
            return null;
        }
        ObjectView existing = views.get("obj:" + node.key());
        if (existing == null && ("INDEX".equals(node.getType()) || TextCatalog.INDEX.equals(node.getType()))) {
            existing = views.get("obj:" + textNode(node).key());
            if (existing == null) {
                existing = views.get("obj:" + new CatalogNode(CatalogNode.Kind.OBJECT, node.getProfileId(),
                        node.getOwner(), "INDEX", node.getName()).key());
            }
        }
        if (existing != null) {
            dock.showView(existing.getId());
            return existing;
        }
        final OraSession session = manager.getSession(node.getProfileId());
        final SqlRunner runner = runners.runner(node.getProfileId());
        if (session == null || runner == null) {
            host.status("Nicht verbunden: " + node.getName() + " lässt sich nicht öffnen");
            return null;
        }
        if ("INDEX".equals(node.getType()) || TextCatalog.INDEX.equals(node.getType())) {
            lookUpIndex(node, session, runner);
            return null;
        }
        return create(node, session, runner, null);
    }

    private static CatalogNode textNode(CatalogNode node) {
        return new CatalogNode(CatalogNode.Kind.OBJECT, node.getProfileId(), node.getOwner(), TextCatalog.INDEX, node.getName());
    }

    /** Schlägt Art und Lage eines Index nach und öffnet dann die passende Ansicht. */
    private void lookUpIndex(final CatalogNode node, final OraSession session, final SqlRunner runner) {
        final boolean own = node.getOwner().equalsIgnoreCase(session.getProfile().getUser());
        runner.query(TextCatalog.indexInfoSql(node.getOwner(), node.getName()), 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (manager.getSession(node.getProfileId()) != session) {
                    return;   // inzwischen getrennt
                }
                TextIndexInfo info = rows.isEmpty() ? null : TextIndexInfo.of(node.getOwner(), node.getName(), rows.get(0), own);
                if (info == null && TextCatalog.INDEX.equals(node.getType())) {
                    host.status("Text-Index " + node.getOwner() + "." + node.getName() + " nicht gefunden");
                    return;
                }
                create(info == null ? node : textNode(node), session, runner, info);
            }

            @Override
            public void failed(OraError error) {
                if ("INDEX".equals(node.getType()) && manager.getSession(node.getProfileId()) == session) {
                    create(node, session, runner, null);
                } else {
                    host.status(node.getOwner() + "." + node.getName() + ": " + error.firstLine());
                }
            }
        });
    }

    private ObjectView create(CatalogNode node, OraSession session, SqlRunner runner, TextIndexInfo info) {
        String id = "obj:" + node.key();
        ObjectView existing = views.get(id);
        if (existing != null) {
            dock.showView(id);
            return existing;
        }
        ObjectView view = new ObjectView(node, session, runner, host, info);
        views.put(id, view);
        dock.addView(new DockView(id, view.getTitle(), view.getComponent(), FIconType.DATABASE, true), DockZone.CENTER);
        host.status(Catalog.typeLabel(node.getType()) + " " + node.getOwner() + "." + node.getName() + " geöffnet");
        return view;
    }

    /** Die offene Ansicht eines Objekts oder {@code null} (auch Text-Indizes unter ihrer eigenen Kennung). */
    public ObjectView get(CatalogNode node) {
        ObjectView v = views.get("obj:" + node.key());
        return v != null ? v : views.get("obj:" + textNode(node).key());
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
