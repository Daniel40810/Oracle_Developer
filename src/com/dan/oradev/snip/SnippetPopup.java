package com.dan.oradev.snip;

import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.ftextfield.FTextfield;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Die Auswahl an der Schreibmarke, wie Strg+J in der PowerShell ISE: eine
 * Liste der Bausteine für die Sprache des Editors, daneben der Text des
 * gewählten. Tippen sucht, Pfeiltasten wählen, Enter oder Tab fügt ein, Esc
 * schließt.
 */
public final class SnippetPopup {

    private final JDialog dialog;
    private final FTextfield filter = new FTextfield();
    private final DefaultListModel<Snippet> model = new DefaultListModel<Snippet>();
    private final JList<Snippet> list = new JList<Snippet>(model);
    private final JTextArea preview = new JTextArea();
    private final JLabel caption = new JLabel(" ");
    private final List<Snippet> all;
    private final Consumer<Snippet> onInsert;

    private SnippetPopup(Window owner, String title, List<Snippet> snippets, Consumer<Snippet> onInsert) {
        this.all = new ArrayList<Snippet>(snippets);
        this.onInsert = onInsert;
        dialog = new JDialog(owner);
        dialog.setUndecorated(true);
        dialog.setModalityType(JDialog.ModalityType.MODELESS);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(OraLook.surface());
        root.setBorder(BorderFactory.createLineBorder(FColors.withAlpha(OraLook.primary(), 170)));
        filter.setLabelText(title + ": tippen zum Suchen");
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(BorderFactory.createEmptyBorder(6, 6, 4, 6));
        top.add(filter, BorderLayout.CENTER);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(40);
        list.setCellRenderer(new SnippetRow(true));
        list.setBackground(OraLook.surface());
        list.setFocusable(false);
        FScrollPane listScroll = new FScrollPane(list);
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        listScroll.setBodyColor(OraLook.surface());
        listScroll.setPreferredSize(new Dimension(330, 300));

        preview.setEditable(false);
        preview.setFocusable(false);
        preview.setFont(OraLook.mono(12f));
        preview.setBackground(OraLook.bg());
        preview.setForeground(OraLook.text());
        preview.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        FScrollPane previewScroll = new FScrollPane(preview);
        previewScroll.setBorder(BorderFactory.createEmptyBorder());
        previewScroll.setBodyColor(OraLook.bg());
        caption.setFont(OraLook.font(FFontRole.CAPTION));
        caption.setForeground(OraLook.muted());
        caption.setBorder(BorderFactory.createEmptyBorder(4, 10, 5, 10));
        JPanel right = new JPanel(new BorderLayout());
        right.setBackground(OraLook.bg());
        right.add(previewScroll, BorderLayout.CENTER);
        right.add(caption, BorderLayout.SOUTH);

        root.add(top, BorderLayout.NORTH);
        root.add(listScroll, BorderLayout.WEST);
        root.add(right, BorderLayout.CENTER);
        dialog.setContentPane(root);
        dialog.setSize(780, 360);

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
                int n = model.getSize();
                int page = Math.max(1, list.getVisibleRowCount() - 1);
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN:
                        move(Math.min(n - 1, list.getSelectedIndex() + 1));
                        e.consume();
                        break;
                    case KeyEvent.VK_UP:
                        move(Math.max(0, list.getSelectedIndex() - 1));
                        e.consume();
                        break;
                    case KeyEvent.VK_PAGE_DOWN:
                        move(Math.min(n - 1, list.getSelectedIndex() + page));
                        e.consume();
                        break;
                    case KeyEvent.VK_PAGE_UP:
                        move(Math.max(0, list.getSelectedIndex() - page));
                        e.consume();
                        break;
                    case KeyEvent.VK_ENTER:
                    case KeyEvent.VK_TAB:
                        insertSelected();
                        e.consume();
                        break;
                    case KeyEvent.VK_ESCAPE:
                        close();
                        e.consume();
                        break;
                    default:
                        break;
                }
            }
        });
        // Tab soll einfügen statt den Fokus weiterzugeben
        filter.setFocusTraversalKeysEnabled(false);
        list.addListSelectionListener(e -> showPreview());
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    insertSelected();
                }
            }
        });
        dialog.addWindowFocusListener(new WindowFocusListener() {
            @Override
            public void windowGainedFocus(WindowEvent e) { }

            @Override
            public void windowLostFocus(WindowEvent e) {
                close();
            }
        });
        apply();
    }

    /**
     * Zeigt die Auswahl.
     *
     * @param below     Bildschirmpunkt unter der Schreibmarke (linke untere Ecke der Zeile)
     * @param lineHeight Höhe der Zeile, damit die Auswahl bei Platzmangel darüber statt darunter aufgeht
     * @param title     Sprache für die Beschriftung des Suchfelds
     * @param onInsert  bekommt den gewählten Baustein; die Auswahl ist dann schon geschlossen
     */
    public static SnippetPopup show(Window owner, Point below, int lineHeight, String title, List<Snippet> snippets,
                                    Consumer<Snippet> onInsert) {
        SnippetPopup p = new SnippetPopup(owner, title, snippets, onInsert);
        Rectangle screen = new Rectangle(0, 0, 1 << 14, 1 << 14);
        GraphicsConfiguration gc = owner == null ? null : owner.getGraphicsConfiguration();
        if (gc != null) {
            screen = gc.getBounds();
        }
        int w = p.dialog.getWidth();
        int h = p.dialog.getHeight();
        int x = Math.max(screen.x + 4, Math.min(below.x, screen.x + screen.width - w - 4));
        int y = below.y + 2;
        if (y + h > screen.y + screen.height - 4) {
            y = Math.max(screen.y + 4, below.y - lineHeight - h - 2);
        }
        p.dialog.setLocation(x, y);
        p.dialog.setVisible(true);
        p.filter.requestFocusInWindow();
        return p;
    }

    private void move(int index) {
        if (index >= 0 && index < model.getSize()) {
            list.setSelectedIndex(index);
            list.ensureIndexIsVisible(index);
        }
    }

    private void apply() {
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        Snippet before = list.getSelectedValue();
        model.clear();
        // Treffer im Namen zuerst, dann die übrigen: Wer „for“ tippt, will for und foreach vor allem anderen
        List<Snippet> rest = new ArrayList<Snippet>();
        for (Snippet s : all) {
            String name = s.getName().toLowerCase(Locale.ROOT);
            if (q.isEmpty() || name.startsWith(q)) {
                model.addElement(s);
            } else if (name.contains(q) || s.getCategory().toLowerCase(Locale.ROOT).contains(q)
                    || s.getDescription().toLowerCase(Locale.ROOT).contains(q)) {
                rest.add(s);
            }
        }
        for (Snippet s : rest) {
            model.addElement(s);
        }
        if (before != null && model.contains(before) && q.isEmpty()) {
            list.setSelectedValue(before, true);
        } else if (model.getSize() > 0) {
            list.setSelectedIndex(0);
            list.ensureIndexIsVisible(0);
        }
        showPreview();
    }

    private void showPreview() {
        Snippet s = list.getSelectedValue();
        preview.setText(s == null ? "" : s.getText());
        preview.setCaretPosition(0);
        caption.setText(s == null ? "Nichts gefunden" : s.getDescription());
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    public void close() {
        if (dialog.isDisplayable()) {
            dialog.dispose();
        }
    }

    /** Fügt den gewählten Baustein ein und schließt die Auswahl (Enter, Tab, Doppelklick). */
    public void insertSelected() {
        Snippet s = list.getSelectedValue();
        close();
        if (s != null) {
            onInsert.accept(s);
        }
    }

    public void setFilterText(String text) {
        filter.setText(text);
    }

    public int getShownCount() { return model.getSize(); }

    public Snippet getShown(int index) {
        return model.get(index);
    }

    public Snippet getSelected() {
        return list.getSelectedValue();
    }

    public String getPreviewText() { return preview.getText(); }

    /** Lage der Auswahl auf dem Bildschirm. */
    public Rectangle getBounds() {
        return dialog.getBounds();
    }
}
