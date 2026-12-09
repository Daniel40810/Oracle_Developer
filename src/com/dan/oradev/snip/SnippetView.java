package com.dan.oradev.snip;

import com.dan.fcombobox.FComboBox;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Die Bausteine als Ansicht im Dock, aufgebaut wie die Snippets im SQL
 * Developer: oben die Gruppe zur Auswahl (Abfragen, PL/SQL,
 * Zeichenfunktionen …), darunter die Liste, unten der Text des gewählten
 * Bausteins. Doppelklick oder Enter fügt ihn in den passenden Editor ein;
 * eigene Bausteine lassen sich über das Kontextmenü löschen.
 */
public final class SnippetView extends JPanel {

    /** Was mit einem Baustein geschieht; die Umsetzung liegt beim Hauptfenster. */
    public interface Handler {
        void insert(Snippet snippet);

        /** Fragt nach und löscht einen eigenen Baustein; {@code true}, wenn er weg ist. */
        boolean delete(Snippet snippet);
    }

    /** Eintrag der Gruppenauswahl. */
    private static final class Group {
        final String label;
        final Snippet.Language language;
        final String category;

        Group(String label, Snippet.Language language, String category) {
            this.label = label;
            this.language = language;
            this.category = category;
        }

        boolean matches(Snippet s) {
            return (language == null || s.getLanguage() == language) && (category == null || s.getCategory().equals(category));
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final String ALL = "Alle Schnipsel";

    private static final long serialVersionUID = 1L;

    private final transient SnippetStore store;
    private transient Handler handler;
    private final FTextfield filter = new FTextfield();
    private final FComboBox groups = new FComboBox();
    private final DefaultListModel<Snippet> model = new DefaultListModel<Snippet>();
    private final JList<Snippet> list = new JList<Snippet>(model);
    private final FScrollPane scroll = new FScrollPane(list);
    private final JPanel top = new JPanel(new BorderLayout(0, 6));
    private final JPanel bottom = new JPanel(new BorderLayout());
    private final JLabel caption = new JLabel(" ");
    private final JTextArea preview = new JTextArea();
    private final FScrollPane previewScroll = new FScrollPane(preview);
    private transient List<Snippet> all = new ArrayList<Snippet>();
    private boolean filling;
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public SnippetView(SnippetStore store) {
        super(new BorderLayout());
        this.store = store;
        filter.setLabelText("Schnipsel suchen");
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                apply();
            }
        });
        filter.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_DOWN && model.getSize() > 0) {
                    list.setSelectedIndex(Math.min(model.getSize() - 1, Math.max(0, list.getSelectedIndex() + 1)));
                    list.ensureIndexIsVisible(list.getSelectedIndex());
                } else if (e.getKeyCode() == KeyEvent.VK_UP && model.getSize() > 0) {
                    list.setSelectedIndex(Math.max(0, list.getSelectedIndex() - 1));
                    list.ensureIndexIsVisible(list.getSelectedIndex());
                } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    insertSelected();
                }
            }
        });
        groups.addActionListener(e -> {
            if (!filling) {
                apply();
            }
        });
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(42);
        list.setCellRenderer(new SnippetRow(false));
        list.addListSelectionListener(e -> showPreview());
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    insertSelected();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }
        });
        list.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    insertSelected();
                }
            }
        });
        scroll.setBorder(BorderFactory.createEmptyBorder());
        top.setBorder(BorderFactory.createEmptyBorder(6, 6, 4, 6));
        top.add(groups, BorderLayout.NORTH);
        top.add(filter, BorderLayout.CENTER);
        preview.setEditable(false);
        preview.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        previewScroll.setBorder(BorderFactory.createEmptyBorder());
        previewScroll.setPreferredSize(new Dimension(200, 170));
        caption.setBorder(BorderFactory.createEmptyBorder(5, 10, 3, 10));
        bottom.add(caption, BorderLayout.NORTH);
        bottom.add(previewScroll, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        applyTheme();
        reload();
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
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
        setBackground(OraLook.surface());
        top.setBackground(OraLook.surface());
        bottom.setBackground(OraLook.surface());
        list.setBackground(OraLook.surface());
        scroll.setBodyColor(OraLook.surface());
        caption.setForeground(OraLook.muted());
        caption.setFont(OraLook.font(FFontRole.CAPTION));
        preview.setBackground(OraLook.bg());
        preview.setForeground(OraLook.text());
        preview.setCaretColor(OraLook.text());
        preview.setFont(OraLook.mono(12f));
        previewScroll.setBodyColor(OraLook.bg());
        repaint();
    }

    /** Liest die Bausteine neu aus Programm und Datenordner und baut die Gruppenauswahl. */
    @SuppressWarnings("unchecked")
    public void reload() {
        all = store.list();
        Object before = groups.getSelectedItem();
        List<Group> items = new ArrayList<Group>();
        items.add(new Group(ALL, null, null));
        boolean own = false;
        for (Snippet.Language lang : new Snippet.Language[] {Snippet.Language.SQL, Snippet.Language.POWERSHELL}) {
            String prefix = lang == Snippet.Language.SQL ? "SQL" : "PowerShell";
            items.add(new Group(prefix + " – alle", lang, null));
            List<String> seen = new ArrayList<String>();
            for (Snippet s : all) {
                if (s.isOwn()) {
                    own = true;
                } else if (s.getLanguage() == lang && !seen.contains(s.getCategory())) {
                    seen.add(s.getCategory());
                    items.add(new Group(prefix + " – " + s.getCategory(), lang, s.getCategory()));
                }
            }
        }
        if (own) {
            items.add(new Group(Snippet.OWN, null, Snippet.OWN));
        }
        filling = true;
        try {
            groups.setModel(new DefaultComboBoxModel<Object>(items.toArray()));
            groups.setSelectedIndex(0);
            if (before != null) {
                for (Group g : items) {
                    if (g.label.equals(before.toString())) {
                        groups.setSelectedItem(g);
                    }
                }
            }
        } finally {
            filling = false;
        }
        apply();
    }

    private void apply() {
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        Object g = groups.getSelectedItem();
        Group group = g instanceof Group ? (Group) g : null;
        Snippet before = list.getSelectedValue();
        model.clear();
        for (Snippet s : all) {
            if (group != null && !group.matches(s)) {
                continue;
            }
            if (q.isEmpty() || s.getName().toLowerCase(Locale.ROOT).contains(q)
                    || s.getDescription().toLowerCase(Locale.ROOT).contains(q)
                    || s.getCategory().toLowerCase(Locale.ROOT).contains(q)
                    || s.getLanguage().getBadge().toLowerCase(Locale.ROOT).equals(q)) {
                model.addElement(s);
            }
        }
        if (before != null && model.contains(before)) {
            list.setSelectedValue(before, true);
        } else if (model.getSize() > 0) {
            list.setSelectedIndex(0);
        }
        showPreview();
    }

    private void showPreview() {
        Snippet s = list.getSelectedValue();
        if (s == null) {
            caption.setText(model.getSize() == 0 ? "Nichts gefunden" : " ");
            preview.setText("");
            return;
        }
        caption.setText(s.getCategory() + " · " + model.getSize() + " Schnipsel · Enter fügt ein");
        preview.setText(s.getText());
        preview.setCaretPosition(0);
    }

    /** Das Suchfeld, damit ein Befehl den Fokus hineinsetzen kann. */
    public FTextfield getFilter() { return filter; }

    public void setFilterText(String text) {
        filter.setText(text);
    }

    /** Die Einträge der Gruppenauswahl, wie sie dort stehen. */
    public List<String> getGroups() {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < groups.getItemCount(); i++) {
            out.add(String.valueOf(groups.getItemAt(i)));
        }
        return out;
    }

    /** Wählt eine Gruppe über ihren Text in der Auswahl; unbekannte Texte ändern nichts. */
    public void setGroup(String label) {
        for (int i = 0; i < groups.getItemCount(); i++) {
            if (String.valueOf(groups.getItemAt(i)).equals(label)) {
                groups.setSelectedIndex(i);
                return;
            }
        }
    }

    public String getGroup() {
        return String.valueOf(groups.getSelectedItem());
    }

    /** Der Text des gewählten Bausteins, wie er unten steht. */
    public String getPreviewText() { return preview.getText(); }

    public int getShownCount() { return model.getSize(); }

    public Snippet getShown(int index) {
        return model.get(index);
    }

    public Snippet getSelected() {
        return list.getSelectedValue();
    }

    public void select(int index) {
        list.setSelectedIndex(index);
    }

    /** Fügt den gewählten Baustein ein (Doppelklick, Enter). */
    public void insertSelected() {
        Snippet s = list.getSelectedValue();
        if (s != null && handler != null) {
            handler.insert(s);
        }
    }

    private void popup(MouseEvent e) {
        if (!e.isPopupTrigger() || handler == null) {
            return;
        }
        int row = list.locationToIndex(e.getPoint());
        if (row < 0 || !list.getCellBounds(row, row).contains(e.getPoint())) {
            return;
        }
        list.setSelectedIndex(row);
        final Snippet s = model.get(row);
        JPopupMenu menu = OraLook.popup();
        menu.add(OraLook.menuItem("Einfügen", () -> handler.insert(s)));
        if (s.isOwn()) {
            menu.add(OraLook.menuItem("Löschen", () -> {
                if (handler.delete(s)) {
                    reload();
                }
            }));
        }
        menu.show(list, e.getX(), e.getY());
    }
}
