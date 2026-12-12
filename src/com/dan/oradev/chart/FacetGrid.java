package com.dan.oradev.chart;

import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Kleine Bilder: je Wert einer Spalte ein Diagramm derselben Art, im Raster
 * zu höchstens drei Spalten. Alle Bilder haben dieselben Kategorien und
 * Reihen und, wo die Art es kennt, einen gemeinsamen Maßstab. Über jedem
 * steht sein Wert.
 */
public final class FacetGrid extends JPanel {

    private static final long serialVersionUID = 1L;

    /** Wird gerufen, wenn der Benutzer in einem Bild eine Kategorie anklickt. */
    public interface Pick {
        void picked(int panel, int category);
    }

    private final transient List<ChartFace> faces = new ArrayList<ChartFace>();
    private final List<JLabel> heads = new ArrayList<JLabel>();
    private final List<JPanel> cells = new ArrayList<JPanel>();
    private transient ChartKind kind;
    private transient ChartData whole;
    private transient Pick pick;

    public FacetGrid() {
        super(new GridLayout(1, 1, 6, 6));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        applyTheme();
    }

    public void setPick(Pick pick) {
        this.pick = pick;
    }

    /** Spalten des Rasters für so viele Bilder: zwei bis vier in zwei, sonst drei. */
    public static int columns(int panels) {
        return panels <= 1 ? 1 : panels == 2 ? 2 : panels == 3 ? 3 : panels == 4 ? 2 : 3;
    }

    /** Zeigt die Bilder des Diagramms in der Art {@code shown}. */
    public void show(ChartKind shown, ChartData data) {
        List<ChartData> panels = data.getPanels();
        if (shown != kind) {
            faces.clear();
            heads.clear();
            cells.clear();
            kind = shown;
        }
        while (faces.size() < panels.size()) {
            final int index = faces.size();
            ChartFace f = ChartFaces.create(shown);
            f.setPick(category -> {
                if (pick != null) {
                    pick.picked(index, category);
                }
            });
            JLabel head = new JLabel(" ");
            head.setBorder(BorderFactory.createEmptyBorder(3, 8, 2, 8));
            JPanel cell = new JPanel(new BorderLayout());
            cell.add(head, BorderLayout.NORTH);
            cell.add(f.getComponent(), BorderLayout.CENTER);
            faces.add(f);
            heads.add(head);
            cells.add(cell);
        }
        while (faces.size() > panels.size()) {
            int last = faces.size() - 1;
            faces.remove(last);
            heads.remove(last);
            cells.remove(last);
        }
        whole = data;
        int cols = columns(panels.size());
        int rows = Math.max(1, (panels.size() + cols - 1) / cols);
        removeAll();
        setLayout(new GridLayout(rows, cols, 6, 6));
        for (JPanel cell : cells) {
            add(cell);
        }
        for (int i = panels.size(); i < rows * cols; i++) {
            JPanel filler = new JPanel();
            filler.setOpaque(false);
            add(filler);
        }
        boolean shares = shown == ChartKind.KREIS || shown == ChartKind.PRISMA;
        for (int i = 0; i < panels.size(); i++) {
            ChartFace f = faces.get(i);
            f.setCompact(true);
            f.setScale(shares ? null : data);
            f.show(panels.get(i));
            heads.get(i).setText(data.getPanelNames().get(i));
            heads.get(i).setToolTipText(panels.get(i).getFacetText());
        }
        applyTheme();
        revalidate();
        repaint();
    }

    /** Hebt in einem Bild eine Kategorie hervor und in allen anderen keine. */
    public void selectOnly(int panel, int category) {
        for (int i = 0; i < faces.size(); i++) {
            faces.get(i).select(i == panel ? category : -1);
        }
    }

    /** Hebt in jedem Bild die Kategorie hervor, zu der die Zeile gehört; meist steht sie nur in einem. */
    public void selectRow(int row) {
        if (whole == null) {
            return;
        }
        List<ChartData> panels = whole.getPanels();
        for (int i = 0; i < faces.size() && i < panels.size(); i++) {
            faces.get(i).select(row < 0 ? -1 : panels.get(i).categoryOfRow(row));
        }
    }

    void settle() {
        for (ChartFace f : faces) {
            f.settle();
        }
    }

    /** Baut die Bilder neu auf (nach einem Wechsel der Farben), die Auswahl bleibt. */
    void reshow() {
        if (whole == null || kind == null) {
            return;
        }
        int[] selected = new int[faces.size()];
        for (int i = 0; i < selected.length; i++) {
            selected[i] = faces.get(i).getSelected();
        }
        show(kind, whole);
        for (int i = 0; i < selected.length && i < faces.size(); i++) {
            faces.get(i).select(selected[i]);
        }
    }

    void applyTheme() {
        setBackground(OraLook.bg());
        for (JPanel cell : cells) {
            cell.setBackground(OraLook.bg());
            cell.setBorder(BorderFactory.createLineBorder(FColors.withAlpha(OraLook.rim(), 60)));
        }
        Font font = OraLook.font(FFontRole.CAPTION).deriveFont(Font.BOLD);
        for (JLabel head : heads) {
            head.setFont(font);
            head.setForeground(OraLook.text());
        }
        for (ChartFace f : faces) {
            f.applyTheme();
        }
    }

    // ------------------------------------------------------------------ Auskunft

    /** Die Darstellungen der Bilder, in der Reihenfolge der Bilder. */
    public List<ChartFace> getFaces() {
        return java.util.Collections.unmodifiableList(faces);
    }

    /** Die Überschriften der Bilder. */
    public List<String> getHeads() {
        List<String> out = new ArrayList<String>();
        for (JLabel h : heads) {
            out.add(h.getText());
        }
        return out;
    }

    /** Die Zelle eines Bildes (Überschrift und Diagramm). */
    public JComponent getCell(int panel) {
        return cells.get(panel);
    }

    public int getColumns() {
        return ((GridLayout) getLayout()).getColumns();
    }

    public ChartKind getKind() {
        return kind;
    }
}
