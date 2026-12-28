package com.dan.oradev.conn;

import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftree.FTree;
import com.dan.oradev.meta.Catalog;
import com.dan.oradev.meta.CatalogNode;
import com.dan.oradev.text.TextCatalog;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Verbindungsbaum der linken Zone. Unter einer verbundenen Verbindung hängt
 * der Schemabaum: die Objektarten des eigenen Schemas und „Andere Benutzer".
 * Die Inhalte werden erst beim Aufklappen aus dem Katalog geladen.
 */
public class ConnectionsView extends JPanel {

    /** Was der Baum auslösen kann; die Umsetzung liegt beim Hauptfenster. */
    public interface Actions {
        void newConnection();

        void editConnection(ConnectionProfile profile);

        void deleteConnection(ConnectionProfile profile);

        void connect(ConnectionProfile profile);

        void disconnect(ConnectionProfile profile);

        /** Doppelklick auf ein Objekt des Schemabaums. */
        void openObject(CatalogNode node);

        /** Text ins aktive Worksheet einfügen (Name, SELECT). */
        void insertText(String text);

        /** Die Daten einer Tabelle oder View mit Geometriespalte auf die Karte legen. */
        default void showOnMap(CatalogNode node) { }

        /** Den Spatial-Werkzeugkasten mit dieser Tabelle öffnen. */
        default void spatialTools(CatalogNode node) { }

        /** Das Schema-Profil eines Schemas öffnen: alle Tabellen mit Zeilen, NULL-Anteilen und Statistik. */
        default void schemaProfile(String profileId, String owner) { }

        /** Die Textsuche-Werkbank öffnen, wahlweise mit einem Text-Index ({@code index} darf {@code null} sein). */
        default void textBench(String profileId, String owner, String index) { }

        /** Eine Claude-Info (PDF und Markdown) über ein Schema erstellen. */
        default void claudeInfo(String profileId, String owner) { }

        /** Ein GRANT-Skript für fehlende Rechte eines Schemas ins Worksheet legen (nicht ausführen). */
        default void grantScript(String profileId, String owner) { }

        /** Den Dialog „Für Claude freigeben …“ für dieses Profil öffnen. */
        default void shareWithClaude(ConnectionProfile profile) { }

        /** Den Wizard „Neuer Benutzer“ öffnen, mit diesem DBA-Profil vorbelegt. */
        default void newUser(String profileId) { }

        /** Den Wizard „Neuer Tablespace“ öffnen, mit diesem DBA-Profil vorbelegt. */
        default void newTablespace(String profileId) { }

        /** Das Passwort dieses Benutzers ändern: Datenbank, Tresor und PDF zusammen. */
        default void changePassword(ConnectionProfile profile) { }
    }

    /** Antwort auf eine Katalogabfrage (auf dem EDT). */
    public interface Rows {
        void rows(List<String[]> rows);

        void failed(String message);
    }

    /** Führt Katalogabfragen in der Sitzung eines Profils aus. */
    public interface CatalogLoader {
        void query(String profileId, String sql, Rows callback);
    }

    private static final long serialVersionUID = 1L;
    private static final String LOADING = "lädt …";

    private final transient ProfileStore store;
    private final transient ConnectionManager manager;
    private transient Actions actions;
    private transient CatalogLoader loader;
    private transient ClaudeShares shares;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Verbindungen");
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final FTree tree = new FTree(model);

    private final transient FTheme.ThemeListener themeListener = new FTheme.ThemeListener() {
        @Override
        public void themeChanged(FTheme theme) {
            applyTheme();
        }
    };

    public ConnectionsView(ProfileStore store, ConnectionManager manager) {
        super(new BorderLayout());
        this.store = store;
        this.manager = manager;

        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(0);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new RowRenderer());
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent event) {
                Object last = event.getPath().getLastPathComponent();
                CatalogNode cn = catalogOf(last);
                if (cn != null && !cn.isLoaded()) {
                    load((DefaultMutableTreeNode) last);
                }
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent event) { }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && actions != null) {
                    Object node = nodeAt(e);
                    ConnectionProfile p = profileOf(node);
                    CatalogNode cn = catalogOf(node);
                    if (p != null) {
                        actions.connect(p);
                    } else if (cn != null && cn.getKind() == CatalogNode.Kind.OBJECT) {
                        actions.openObject(cn);
                    }
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybePopup(e);
            }
        });
        manager.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession session) {
                attach(session);
            }

            @Override
            public void sessionClosed(OraSession session) {
                detach(session.getProfile().getId());
            }

            @Override
            public void activeSessionChanged(OraSession session) {
                tree.repaint();
            }
        });

        FScrollPane scroll = new FScrollPane(tree);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);
        applyTheme();
        refresh();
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

    public void setActions(Actions actions) {
        this.actions = actions;
    }

    public void setCatalogLoader(CatalogLoader loader) {
        this.loader = loader;
    }

    private void applyTheme() {
        FTheme t = FTheme.getInstance();
        setBackground(t.getBackground());
        tree.setBackgroundColor(t.getBackground());
        tree.setBackground(t.getBackground());
        tree.setColorScheme(t.getPrimary(), t.getAccent());
        repaint();
    }

    // ------------------------------------------------------------------ Profile

    /**
     * Gleicht die Profilknoten mit der Ablage ab. Bestehende Knoten bleiben
     * erhalten, damit ein aufgeklappter Schemabaum nicht zuklappt.
     */
    public final void refresh() {
        ConnectionProfile before = getSelectedProfile();
        Map<String, DefaultMutableTreeNode> existing = new HashMap<String, DefaultMutableTreeNode>();
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) root.getChildAt(i);
            existing.put(profileOf(n).getId(), n);
        }
        List<ConnectionProfile> wanted = store.list();
        boolean changed = wanted.size() != root.getChildCount();
        for (int i = 0; i < wanted.size() && !changed; i++) {
            ConnectionProfile have = profileOf(root.getChildAt(i));
            changed = !have.getId().equals(wanted.get(i).getId());
        }
        if (changed) {
            List<TreePath> expanded = expandedPaths();
            root.removeAllChildren();
            for (ConnectionProfile p : wanted) {
                DefaultMutableTreeNode n = existing.get(p.getId());
                if (n == null) {
                    n = new DefaultMutableTreeNode(p);
                } else {
                    n.setUserObject(p);
                }
                root.add(n);
            }
            model.reload();
            for (TreePath path : expanded) {
                tree.expandPath(path);
            }
        } else {
            for (int i = 0; i < wanted.size(); i++) {
                DefaultMutableTreeNode n = (DefaultMutableTreeNode) root.getChildAt(i);
                n.setUserObject(wanted.get(i));
                model.nodeChanged(n);
            }
        }
        if (before != null) {
            selectProfile(before.getId());
        }
        tree.repaint();
    }

    private List<TreePath> expandedPaths() {
        List<TreePath> out = new ArrayList<TreePath>();
        java.util.Enumeration<TreePath> en = tree.getExpandedDescendants(new TreePath(root));
        while (en != null && en.hasMoreElements()) {
            out.add(en.nextElement());
        }
        return out;
    }

    public int getProfileCount() {
        return root.getChildCount();
    }

    /** Das gewählte Profil; bei einem Knoten des Schemabaums das Profil darüber. */
    public ConnectionProfile getSelectedProfile() {
        TreePath path = tree.getSelectionPath();
        if (path == null || path.getPathCount() < 2) {
            return null;
        }
        return profileOf(path.getPathComponent(1));
    }

    public void selectProfile(String id) {
        DefaultMutableTreeNode n = profileNode(id);
        if (n != null) {
            tree.setSelectionPath(new TreePath(n.getPath()));
        }
    }

    private DefaultMutableTreeNode profileNode(String id) {
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) root.getChildAt(i);
            ConnectionProfile p = profileOf(n);
            if (p != null && p.getId().equals(id)) {
                return n;
            }
        }
        return null;
    }

    private static ConnectionProfile profileOf(Object node) {
        if (node instanceof DefaultMutableTreeNode) {
            Object u = ((DefaultMutableTreeNode) node).getUserObject();
            if (u instanceof ConnectionProfile) {
                return (ConnectionProfile) u;
            }
        }
        return null;
    }

    private static CatalogNode catalogOf(Object node) {
        if (node instanceof DefaultMutableTreeNode) {
            Object u = ((DefaultMutableTreeNode) node).getUserObject();
            if (u instanceof CatalogNode) {
                return (CatalogNode) u;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Schemabaum

    /** Das Schema, in dem eine Sitzung arbeitet. */
    private static String schemaOf(OraSession session) {
        return session.getCurrentSchema().isEmpty() ? session.getProfile().getUser().toUpperCase() : session.getCurrentSchema();
    }

    /** Hängt nach dem Verbinden die Objektarten des eigenen Schemas und „Andere Benutzer" ein. */
    private void attach(OraSession session) {
        String id = session.getProfile().getId();
        DefaultMutableTreeNode pn = profileNode(id);
        if (pn == null) {
            return;
        }
        pn.removeAllChildren();
        String schema = session.getCurrentSchema().isEmpty() ? session.getProfile().getUser().toUpperCase()
                : session.getCurrentSchema();
        addCategories(pn, id, schema);
        CatalogNode users = new CatalogNode(CatalogNode.Kind.USERS, id, schema, null, "Andere Benutzer");
        pn.add(placeholder(new DefaultMutableTreeNode(users), id));
        model.nodeStructureChanged(pn);
        tree.expandPath(new TreePath(pn.getPath()));
        probeText(pn, id, schema);
    }

    private void detach(String profileId) {
        DefaultMutableTreeNode pn = profileNode(profileId);
        if (pn != null) {
            pn.removeAllChildren();
            model.nodeStructureChanged(pn);
        }
        tree.repaint();
    }

    private void addCategories(DefaultMutableTreeNode parent, String profileId, String owner) {
        for (String[] c : Catalog.CATEGORIES) {
            CatalogNode cn = new CatalogNode(CatalogNode.Kind.CATEGORY, profileId, owner, c[0], c[1]);
            parent.add(placeholder(new DefaultMutableTreeNode(cn), profileId));
        }
    }

    /** Ein Hinweis-Kind macht den Knoten aufklappbar, bevor er geladen ist. */
    private static DefaultMutableTreeNode placeholder(DefaultMutableTreeNode node, String profileId) {
        node.add(new DefaultMutableTreeNode(new CatalogNode(CatalogNode.Kind.INFO, profileId, null, null, LOADING)));
        return node;
    }

    private void load(final DefaultMutableTreeNode node) {
        final CatalogNode cn = catalogOf(node);
        cn.setLoaded(true);
        final String id = cn.getProfileId();
        if (cn.getKind() == CatalogNode.Kind.SCHEMA) {
            node.removeAllChildren();
            addCategories(node, id, cn.getName());
            model.nodeStructureChanged(node);
            probeText(node, id, cn.getName());
            return;
        }
        if (cn.getKind() == CatalogNode.Kind.TEXT) {
            probeText((DefaultMutableTreeNode) node.getParent(), id, cn.getOwner());
            return;
        }
        if (loader == null) {
            setInfo(node, "Kein Katalogzugriff");
            return;
        }
        final boolean users = cn.getKind() == CatalogNode.Kind.USERS;
        final boolean text = !users && TextCatalog.isTextType(cn.getType());
        String sql = users ? Catalog.usersSql()
                : text ? TextCatalog.objectsSql(cn.getOwner(), cn.getType(), isOwn(id, cn.getOwner()))
                : Catalog.objectsSql(cn.getOwner(), cn.getType());
        loader.query(id, sql, new Rows() {
            @Override
            public void rows(List<String[]> rows) {
                node.removeAllChildren();
                int n = 0;
                for (String[] r : rows) {
                    if (users) {
                        if (r[0].equalsIgnoreCase(cn.getOwner())) {
                            continue;
                        }
                        CatalogNode s = new CatalogNode(CatalogNode.Kind.SCHEMA, id, r[0], null, r[0]);
                        s.setMaintained("Y".equals(r[1]));
                        node.add(placeholder(new DefaultMutableTreeNode(s), id));
                    } else {
                        CatalogNode o = new CatalogNode(CatalogNode.Kind.OBJECT, id, cn.getOwner(), cn.getType(), r[0]);
                        o.setInvalid(r[1] != null && !"VALID".equals(r[1]));
                        o.setSpatial("J".equals(r[2]));
                        if (text && r.length > 3) {
                            o.setNote(r[3]);
                        }
                        o.setLoaded(true);
                        node.add(new DefaultMutableTreeNode(o));
                    }
                    n++;
                }
                if (!users) {
                    cn.setCount(n);
                }
                if (n == 0) {
                    node.add(new DefaultMutableTreeNode(new CatalogNode(CatalogNode.Kind.INFO, id, null, null, "keine")));
                }
                model.nodeStructureChanged(node);
            }

            @Override
            public void failed(String message) {
                cn.setLoaded(false);
                setInfo(node, message);
            }
        });
    }

    // ------------------------------------------------------------------ Oracle Text

    /** Ob das Schema dem angemeldeten Benutzer gehört: Dann gelten die Sichten {@code CTX_USER_…}. */
    private boolean isOwn(String profileId, String owner) {
        OraSession s = manager.getSession(profileId);
        return s != null && owner != null && owner.equalsIgnoreCase(s.getProfile().getUser());
    }

    /**
     * Fragt, ob ein Schema Objekte von Oracle Text hat, und hängt dann den
     * Knoten „Oracle Text" mit den vorhandenen Arten hinter die Objektarten.
     * Sind die CTX-Sichten nicht lesbar, zählen nur die Text-Indizes.
     */
    private void probeText(final DefaultMutableTreeNode parent, final String profileId, final String owner) {
        if (loader == null || parent == null) {
            return;
        }
        final boolean own = isOwn(profileId, owner);
        loader.query(profileId, TextCatalog.countsSql(owner, own), new Rows() {
            @Override
            public void rows(List<String[]> rows) {
                showText(parent, profileId, owner, rows);
            }

            @Override
            public void failed(String message) {
                if (own) {
                    // vor 12c gibt es CTX_USER_EXTRACT_POLICIES nicht: ohne die Policies noch einmal
                    loader.query(profileId, TextCatalog.countsSql(owner, true, false), new Rows() {
                        @Override
                        public void rows(List<String[]> rows) {
                            showText(parent, profileId, owner, rows);
                        }

                        @Override
                        public void failed(String message2) {
                            indexesOnly(parent, profileId, owner);
                        }
                    });
                } else {
                    indexesOnly(parent, profileId, owner);
                }
            }
        });
    }

    /** Letzter Versuch, wenn die CTX-Sichten nicht lesbar sind: nur die Text-Indizes. */
    private void indexesOnly(final DefaultMutableTreeNode parent, final String profileId, final String owner) {
        loader.query(profileId, TextCatalog.indexCountSql(owner), new Rows() {
            @Override
            public void rows(List<String[]> rows) {
                showText(parent, profileId, owner, rows);
            }

            @Override
            public void failed(String message) {
                showText(parent, profileId, owner, java.util.Collections.<String[]>emptyList());
            }
        });
    }

    private void showText(DefaultMutableTreeNode parent, String profileId, String owner, List<String[]> rows) {
        if (parent.getRoot() != root) {
            return;   // inzwischen getrennt oder neu aufgebaut
        }
        Map<String, Integer> counts = new HashMap<String, Integer>();
        int total = 0;
        for (String[] r : rows) {
            int n = 0;
            try {
                n = r[1] == null ? 0 : Integer.parseInt(r[1].trim());
            } catch (NumberFormatException ex) {
                n = 0;
            }
            if (r[0] != null && TextCatalog.isTextType(r[0]) && n > 0) {
                counts.put(r[0], n);
                total += n;
            }
        }
        DefaultMutableTreeNode existing = null;
        int lastCategory = -1;
        for (int i = 0; i < parent.getChildCount(); i++) {
            CatalogNode c = catalogOf(parent.getChildAt(i));
            if (c != null && c.getKind() == CatalogNode.Kind.TEXT) {
                existing = (DefaultMutableTreeNode) parent.getChildAt(i);
            } else if (c != null && c.getKind() == CatalogNode.Kind.CATEGORY) {
                lastCategory = i;
            }
        }
        if (total == 0) {
            if (existing != null) {
                model.removeNodeFromParent(existing);
            }
            return;
        }
        DefaultMutableTreeNode tn = existing;
        if (tn == null) {
            CatalogNode t = new CatalogNode(CatalogNode.Kind.TEXT, profileId, owner, null, TextCatalog.NODE_LABEL);
            tn = new DefaultMutableTreeNode(t);
        }
        ((CatalogNode) tn.getUserObject()).setLoaded(true);
        tn.removeAllChildren();
        for (String[] c : TextCatalog.CATEGORIES) {
            Integer n = counts.get(c[0]);
            if (n != null) {
                CatalogNode cn = new CatalogNode(CatalogNode.Kind.CATEGORY, profileId, owner, c[0], c[1]);
                cn.setCount(n);
                tn.add(placeholder(new DefaultMutableTreeNode(cn), profileId));
            }
        }
        if (existing == null) {
            model.insertNodeInto(tn, parent, lastCategory + 1);
        } else {
            model.nodeStructureChanged(tn);
        }
    }

    private void setInfo(DefaultMutableTreeNode node, String text) {
        CatalogNode cn = catalogOf(node);
        node.removeAllChildren();
        node.add(new DefaultMutableTreeNode(new CatalogNode(CatalogNode.Kind.INFO, cn.getProfileId(), null, null, text)));
        model.nodeStructureChanged(node);
    }

    /** Lädt einen Sammelknoten neu aus dem Katalog. */
    private void reload(DefaultMutableTreeNode node) {
        CatalogNode cn = catalogOf(node);
        if (cn == null || cn.getKind() == CatalogNode.Kind.OBJECT || cn.getKind() == CatalogNode.Kind.INFO) {
            return;
        }
        cn.setLoaded(false);
        cn.setCount(-1);
        setInfo(node, LOADING);
        load(node);
        tree.expandPath(new TreePath(node.getPath()));
    }

    // ------------------------------------------------------------------ Zugriff über Namen (Befehle, Tests)

    private DefaultMutableTreeNode findNode(String profileId, String... names) {
        DefaultMutableTreeNode n = profileNode(profileId);
        for (String name : names) {
            DefaultMutableTreeNode next = null;
            for (int i = 0; n != null && i < n.getChildCount(); i++) {
                CatalogNode c = catalogOf(n.getChildAt(i));
                if (c != null && c.getName().equals(name)) {
                    next = (DefaultMutableTreeNode) n.getChildAt(i);
                    break;
                }
            }
            n = next;
        }
        return n;
    }

    /** Klappt den Knoten am Pfad auf (und lädt ihn dabei, wie ein Mausklick). */
    public boolean expand(String profileId, String... names) {
        DefaultMutableTreeNode n = findNode(profileId, names);
        if (n == null) {
            return false;
        }
        tree.expandPath(new TreePath(n.getPath()));
        return true;
    }

    /** Beschriftungen der Kinder eines Knotens, so wie der Baum sie zeigt. */
    public List<String> childLabels(String profileId, String... names) {
        List<String> out = new ArrayList<String>();
        DefaultMutableTreeNode n = findNode(profileId, names);
        for (int i = 0; n != null && i < n.getChildCount(); i++) {
            CatalogNode c = catalogOf(n.getChildAt(i));
            out.add(c == null ? String.valueOf(n.getChildAt(i)) : c.label());
        }
        return out;
    }

    /** Der Katalogknoten am Pfad oder {@code null}. */
    public CatalogNode find(String profileId, String... names) {
        return catalogOf(findNode(profileId, names));
    }

    // ------------------------------------------------------------------ Maus

    private Object nodeAt(MouseEvent e) {
        TreePath path = tree.getPathForLocation(e.getX(), e.getY());
        if (path == null) {
            int row = tree.getClosestRowForLocation(e.getX(), e.getY());
            java.awt.Rectangle b = row < 0 ? null : tree.getRowBounds(row);
            if (b != null && e.getY() >= b.y && e.getY() < b.y + b.height && e.getX() >= b.x) {
                path = tree.getPathForRow(row);
            }
        }
        return path == null ? null : path.getLastPathComponent();
    }

    /** Zeigt am Profil, was für Claude freigegeben ist. */
    public void setShares(ClaudeShares shares) {
        this.shares = shares;
        repaint();
    }

    /** Zweite Zeile eines Profils; eine Freigabe für Claude steht mit dabei, damit sie nicht in Vergessenheit gerät. */
    public String caption(ConnectionProfile p) {
        String s = shares == null ? "" : ClaudeShare.list(shares.of(p));
        return s.isEmpty() ? p.shortLabel() : p.shortLabel() + " · Claude: " + s;
    }

    /** Beschriftung des Menüeintrags für die Claude-Info. */
    public static final String CLAUDE_INFO = "Claude-Info …";

    /** Beschriftung des Menüeintrags am Profil für die Freigabe über den MCP-Server. */
    public static final String SHARE_WITH_CLAUDE = "Für Claude freigeben …";

    /** Beschriftung des Menüeintrags für das GRANT-Skript. */
    public static final String GRANT_SCRIPT = "GRANT-Skript …";

    /** Menüpunkt am Profil eines DBA (SYSTEM, SYS oder Rolle SYSDBA). */
    public static final String NEW_USER = "Neuer Benutzer …";
    /** Ebenso am Profil eines DBA. */
    public static final String NEW_TABLESPACE = "Neuer Tablespace …";
    /** Beschriftung des Kontextmenüpunkts am Profil eines eigenen Benutzers. */
    public static final String CHANGE_PASSWORD = "Passwort ändern …";

    private void maybePopup(MouseEvent e) {
        if (!e.isPopupTrigger() || actions == null) {
            return;
        }
        JPopupMenu menu = popupFor(nodeAt(e));
        if (menu != null) {
            menu.show(tree, e.getX(), e.getY());
        }
    }

    /**
     * Das Kontextmenü eines Knotens (Profil, Schema, Kategorie, Objekt) oder {@code null}
     * ohne Aktionen; für Tests auch ohne Mausklick.
     */
    public JPopupMenu popupFor(final Object node) {
        if (actions == null) {
            return null;
        }
        final ConnectionProfile p = profileOf(node);
        final CatalogNode cn = catalogOf(node);
        JPopupMenu menu = new JPopupMenu();
        if (node instanceof DefaultMutableTreeNode) {
            tree.setSelectionPath(new TreePath(((DefaultMutableTreeNode) node).getPath()));
        }
        if (p != null) {
            menu.add(item(manager.isConnected(p.getId()) ? "Trennen" : "Verbinden", new Runnable() {
                @Override
                public void run() {
                    if (manager.isConnected(p.getId())) {
                        actions.disconnect(p);
                    } else {
                        actions.connect(p);
                    }
                }
            }));
            final OraSession open = manager.getSession(p.getId());
            if (open != null) {
                menu.add(item("Schema-Profil", new Runnable() {
                    @Override
                    public void run() {
                        actions.schemaProfile(p.getId(), schemaOf(open));
                    }
                }));
                menu.add(item(CLAUDE_INFO, new Runnable() {
                    @Override
                    public void run() {
                        actions.claudeInfo(p.getId(), schemaOf(open));
                    }
                }));
                menu.add(item(GRANT_SCRIPT, new Runnable() {
                    @Override
                    public void run() {
                        actions.grantScript(p.getId(), schemaOf(open));
                    }
                }));
            }
            if (p.isDba()) {
                menu.add(item(NEW_USER, new Runnable() {
                    @Override
                    public void run() {
                        actions.newUser(p.getId());
                    }
                }));
                menu.add(item(NEW_TABLESPACE, new Runnable() {
                    @Override
                    public void run() {
                        actions.newTablespace(p.getId());
                    }
                }));
            } else if (p.getRole() == ConnectionRole.DEFAULT) {
                menu.add(item(CHANGE_PASSWORD, new Runnable() {
                    @Override
                    public void run() {
                        actions.changePassword(p);
                    }
                }));
            }
            menu.add(item(SHARE_WITH_CLAUDE, new Runnable() {
                @Override
                public void run() {
                    actions.shareWithClaude(p);
                }
            }));
            menu.add(item("Bearbeiten", new Runnable() {
                @Override
                public void run() {
                    actions.editConnection(p);
                }
            }));
            menu.add(item("Löschen", new Runnable() {
                @Override
                public void run() {
                    actions.deleteConnection(p);
                }
            }));
        } else if (cn != null && cn.getKind() == CatalogNode.Kind.OBJECT) {
            menu.add(item("Öffnen", new Runnable() {
                @Override
                public void run() {
                    actions.openObject(cn);
                }
            }));
            menu.add(item("Name ins Worksheet", new Runnable() {
                @Override
                public void run() {
                    actions.insertText(cn.getOwner() + "." + cn.getName());
                }
            }));
            if (cn.isSpatial()) {
                menu.add(item("Auf Karte zeigen", new Runnable() {
                    @Override
                    public void run() {
                        actions.showOnMap(cn);
                    }
                }));
                menu.add(item("Spatial-Werkzeuge …", new Runnable() {
                    @Override
                    public void run() {
                        actions.spatialTools(cn);
                    }
                }));
            }
            if (TextCatalog.INDEX.equals(cn.getType())) {
                menu.add(item("In der Textsuche-Werkbank", new Runnable() {
                    @Override
                    public void run() {
                        actions.textBench(cn.getProfileId(), cn.getOwner(), cn.getName());
                    }
                }));
            }
            if (Catalog.isRelation(cn.getType())) {
                menu.add(item("SELECT ins Worksheet", new Runnable() {
                    @Override
                    public void run() {
                        actions.insertText("SELECT *\n  FROM " + cn.getOwner() + "." + cn.getName() + ";\n");
                    }
                }));
            }
        } else if (cn != null && cn.getKind() != CatalogNode.Kind.INFO) {
            if (cn.getKind() == CatalogNode.Kind.TEXT || (cn.getKind() == CatalogNode.Kind.CATEGORY
                    && TextCatalog.INDEX.equals(cn.getType()))) {
                menu.add(item("Textsuche-Werkbank", new Runnable() {
                    @Override
                    public void run() {
                        actions.textBench(cn.getProfileId(), cn.getOwner(), null);
                    }
                }));
            }
            if (cn.getKind() == CatalogNode.Kind.SCHEMA
                    || (cn.getKind() == CatalogNode.Kind.CATEGORY && "TABLE".equals(cn.getType()))) {
                final String owner = cn.getKind() == CatalogNode.Kind.SCHEMA ? cn.getName() : cn.getOwner();
                menu.add(item("Schema-Profil", new Runnable() {
                    @Override
                    public void run() {
                        actions.schemaProfile(cn.getProfileId(), owner);
                    }
                }));
            }
            if (cn.getKind() == CatalogNode.Kind.SCHEMA) {
                menu.add(item(CLAUDE_INFO, new Runnable() {
                    @Override
                    public void run() {
                        actions.claudeInfo(cn.getProfileId(), cn.getName());
                    }
                }));
                menu.add(item(GRANT_SCRIPT, new Runnable() {
                    @Override
                    public void run() {
                        actions.grantScript(cn.getProfileId(), cn.getName());
                    }
                }));
            }
            menu.add(item("Aktualisieren", new Runnable() {
                @Override
                public void run() {
                    reload((DefaultMutableTreeNode) node);
                }
            }));
        }
        if (p != null || cn == null) {
            menu.add(item("Neue Verbindung", new Runnable() {
                @Override
                public void run() {
                    actions.newConnection();
                }
            }));
        }
        FTheme t = FTheme.getInstance();
        menu.setBackground(t.getSurface());
        menu.setBorder(BorderFactory.createLineBorder(FColors.withAlpha(t.getGlassRim(), 60)));
        return menu;
    }

    /** Der Knoten am Pfad (Profil, darunter Namen) für {@link #popupFor(Object)} oder {@code null}. */
    public Object nodeAt(String profileId, String... names) {
        return findNode(profileId, names);
    }

    private static JMenuItem item(String text, final Runnable action) {
        FTheme t = FTheme.getInstance();
        JMenuItem mi = new JMenuItem(text);
        mi.setOpaque(true);
        mi.setBackground(t.getSurface());
        mi.setForeground(t.getText());
        mi.setFont(t.getFont(FFontRole.BODY));
        mi.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 16));
        mi.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
        return mi;
    }

    // ------------------------------------------------------------------ Zeilen malen

    /**
     * Malt eine Zeile: Profile zweizeilig mit Zustandspunkt, Katalogknoten
     * einzeilig mit einem Kürzel der Objektart.
     */
    private final class RowRenderer extends JComponent implements TreeCellRenderer {
        private static final long serialVersionUID = 1L;

        private transient ConnectionProfile profile;
        private transient CatalogNode cat;
        private boolean selected;

        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            profile = profileOf(value);
            cat = catalogOf(value);
            selected = sel;
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            FTheme t = FTheme.getInstance();
            if (profile != null) {
                FontMetrics fm = getFontMetrics(t.getFont(FFontRole.BODY));
                return new Dimension(Math.max(120, 46 + Math.max(fm.stringWidth(profile.getName()),
                        fm.stringWidth(caption(profile)))), 40);
            }
            if (cat != null) {
                FontMetrics fm = getFontMetrics(t.getFont(FFontRole.BODY));
                FontMetrics cf = getFontMetrics(t.getFont(FFontRole.CAPTION));
                return new Dimension(40 + fm.stringWidth(cat.label() + (cat.isInvalid() ? " (ungültig)" : "")
                        + (cat.isSpatial() ? "  Geo" : ""))
                        + (cat.getNote() == null ? 0 : 10 + cf.stringWidth(cat.getNote())), 24);
            }
            return new Dimension(80, 24);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                if (profile != null) {
                    paintProfile(g2);
                } else if (cat != null) {
                    paintCatalog(g2);
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintProfile(Graphics2D g2) {
            FTheme t = FTheme.getInstance();
            boolean on = manager.isConnected(profile.getId());
            OraSession act = manager.getActive();
            boolean isActive = act != null && act.getProfile().getId().equals(profile.getId());
            Color tag = FColors.hex(profile.getColorHex());
            int h = getHeight();
            int cx = 14;
            int cy = h / 2;
            if (on) {
                g2.setColor(FColors.withAlpha(tag, 70));
                g2.fillOval(cx - 9, cy - 9, 18, 18);
                g2.setColor(tag);
                g2.fillOval(cx - 5, cy - 5, 10, 10);
            } else {
                g2.setStroke(new BasicStroke(1.4f));
                g2.setColor(FColors.blend(tag, t.getText(), 0.35f));
                g2.drawOval(cx - 5, cy - 5, 10, 10);
            }
            g2.setFont(t.getFont(FFontRole.BODY).deriveFont(isActive ? Font.BOLD : Font.PLAIN));
            g2.setColor(t.getText());
            g2.drawString(profile.getName(), 32, h / 2 - 2);
            g2.setFont(t.getFont(FFontRole.CAPTION));
            g2.setColor(selected ? FColors.withAlpha(t.getText(), 200) : t.getTextMuted());
            g2.drawString(caption(profile), 32, h / 2 + 13);
        }

        private void paintCatalog(Graphics2D g2) {
            FTheme t = FTheme.getInstance();
            int h = getHeight();
            int x = 4;
            Font body = t.getFont(FFontRole.BODY);
            Color textColor = t.getText();
            switch (cat.getKind()) {
                case OBJECT: {
                    // Kürzel der Objektart in einem kleinen Feld; Geo-Tabellen in der Akzentfarbe
                    Color badge = cat.isSpatial() ? t.getAccent() : t.getPrimary();
                    g2.setColor(FColors.withAlpha(badge, cat.isSpatial() ? 110 : 60));
                    g2.fillRoundRect(x, 4, 22, h - 8, 6, 6);
                    g2.setFont(t.getFont(FFontRole.CAPTION).deriveFont(Font.BOLD, 10f));
                    FontMetrics bf = g2.getFontMetrics();
                    String b = Catalog.badge(cat.getType());
                    g2.setColor(t.getText());
                    g2.drawString(b, x + (22 - bf.stringWidth(b)) / 2, (h + bf.getAscent() - bf.getDescent()) / 2);
                    x += 30;
                    if (cat.isInvalid()) {
                        textColor = new Color(0xE5566B);
                    }
                    break;
                }
                case INFO:
                    textColor = t.getTextMuted();
                    body = body.deriveFont(Font.ITALIC);
                    x += 4;
                    break;
                case SCHEMA:
                    textColor = cat.isMaintained() ? t.getTextMuted() : t.getText();
                    x += 4;
                    break;
                default:
                    textColor = selected ? t.getText() : FColors.blend(t.getText(), t.getTextMuted(), 0.35f);
                    x += 4;
                    break;
            }
            g2.setFont(body);
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(textColor);
            String label = cat.label() + (cat.isInvalid() ? " (ungültig)" : "");
            int base = (h + fm.getAscent() - fm.getDescent()) / 2;
            g2.drawString(label, x, base);
            if (cat.isSpatial()) {
                // Tabellen mit Geometriespalte: Vorgriff auf die Karte der Phase 4
                g2.setFont(t.getFont(FFontRole.CAPTION));
                g2.setColor(FColors.blend(t.getAccent(), t.getText(), 0.45f));
                g2.drawString("Geo", x + fm.stringWidth(label) + 8, base);
            } else if (cat.getNote() != null) {
                // Oracle Text: Art der Präferenz, Indextyp und Tabelle …
                g2.setFont(t.getFont(FFontRole.CAPTION));
                g2.setColor(selected ? FColors.withAlpha(t.getText(), 190) : t.getTextMuted());
                g2.drawString(cat.getNote(), x + fm.stringWidth(label) + 10, base);
            }
        }
    }
}
