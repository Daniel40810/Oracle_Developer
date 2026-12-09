package com.dan.oradev.plan;

import com.dan.fbutton.FButton;
import com.dan.fbutton.FButtonVariant;
import com.dan.fscrollpane.FScrollPane;
import com.dan.fstyle.FFontRole;
import com.dan.fstyle.FTheme;
import com.dan.oradev.app.OraLook;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

/**
 * Der Plan-Graph im Dock: Kopfzeile mit Zusammenfassung, der Graph und
 * darunter die Einzelheiten des gewählten Schritts (Bedingungen, Kosten, Hinweis).
 */
public final class PlanView extends JPanel {

    private static final long serialVersionUID = 1L;

    private final PlanCanvas canvas = new PlanCanvas();
    private final FScrollPane scroll = new FScrollPane(canvas);
    private final JPanel header = new JPanel(new BorderLayout());
    private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private final JLabel summary = new JLabel(" ");
    private final JTextArea detail = new JTextArea();
    private final FScrollPane detailScroll = new FScrollPane(detail);
    private String statementText = "";
    private final transient FTheme.ThemeListener themeListener = theme -> applyTheme();

    public PlanView() {
        super(new BorderLayout());
        button("Einpassen", canvas::fit);
        button("100 %", () -> canvas.setZoom(1.0));
        buttons.setOpaque(false);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 10));
        header.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        header.add(buttons, BorderLayout.WEST);
        header.add(summary, BorderLayout.CENTER);
        scroll.setBorder(null);
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        detailScroll.setBorder(null);
        detailScroll.setPreferredSize(new Dimension(200, 132));
        add(header, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(detailScroll, BorderLayout.SOUTH);
        canvas.setSelectionListener(this::showDetail);
        applyTheme();
        showDetail(null);
    }

    private void button(String label, Runnable action) {
        FButton b = new FButton(label);
        b.setVariant(FButtonVariant.GHOST);
        b.addActionListener(e -> action.run());
        buttons.add(b);
    }

    public PlanCanvas getCanvas() { return canvas; }
    public String getSummaryText() { return summary.getText(); }
    public String getDetailText() { return detail.getText(); }

    /**
     * Zeigt einen Plan.
     *
     * @param statement erste Zeile der Anweisung, für die Kopfzeile
     * @param rows      Zeilen der Plantabelle
     */
    public void showPlan(String statement, List<String[]> rows) {
        statementText = statement == null ? "" : statement;
        PlanModel model = PlanModel.of(rows);
        canvas.setModel(model);
        summary.setText(model.summary() + (statementText.isEmpty() ? "" : "   ·   " + statementText));
        summary.setToolTipText(statementText);
        // Erst nach dem Layout ist bekannt, wie viel Platz da ist
        SwingUtilities.invokeLater(() -> {
            canvas.fitWidth(0.75);
            if (canvas.getSelected() != null) {
                canvas.select(canvas.getSelected());
            }
        });
    }

    private void showDetail(PlanNode n) {
        if (n == null) {
            detail.setText(canvas.getModel() == null || canvas.getModel().isEmpty() ? ""
                    : "Einen Schritt anklicken: Hier stehen dann seine Bedingungen und Kosten.");
            return;
        }
        PlanModel m = canvas.getModel();
        StringBuilder sb = new StringBuilder();
        sb.append("Schritt ").append(n.getId()).append(":  ").append(n.getTitle());
        if (!n.getObjectName().isEmpty()) {
            sb.append("  auf  ").append(n.getObjectOwner().isEmpty() ? "" : n.getObjectOwner() + ".").append(n.getObjectName());
        }
        sb.append('\n');
        sb.append("Geschätzt ").append(PlanModel.count(n.getRows())).append(n.getRows() == 1 ? " Zeile" : " Zeilen");
        if (n.getBytes() >= 0) {
            sb.append(", ").append(PlanModel.bytes(n.getBytes()));
        }
        sb.append("  ·  Kosten ").append(PlanModel.count(n.getCost())).append(" aufgelaufen, davon ")
                .append(PlanModel.count(n.getOwnCost())).append(" in diesem Schritt (")
                .append(Math.round(m.share(n) * 100)).append(" % des Plans)");
        if (!n.getTime().isEmpty()) {
            sb.append("  ·  Zeit ").append(n.getTime());
        }
        sb.append('\n');
        if (!n.getAccess().isEmpty()) {
            sb.append("Zugriff: ").append(n.getAccess()).append('\n');
        }
        if (!n.getFilter().isEmpty()) {
            sb.append("Filter: ").append(n.getFilter()).append('\n');
        }
        if (!n.getPartitions().isEmpty()) {
            sb.append("Partitionen: ").append(n.getPartitions()).append('\n');
        }
        if (n.getWarning() != null) {
            sb.append("Hinweis: ").append(n.getWarning()).append('\n');
        }
        detail.setText(sb.toString().trim());
        detail.setCaretPosition(0);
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
        setBackground(OraLook.bg());
        header.setBackground(OraLook.surface());
        summary.setForeground(OraLook.muted());
        summary.setFont(OraLook.font(FFontRole.BODY));
        detail.setBackground(OraLook.surface());
        detail.setForeground(OraLook.text());
        detail.setCaretColor(OraLook.text());
        detail.setFont(OraLook.font(FFontRole.BODY));
        scroll.getViewport().setBackground(OraLook.bg());
        repaint();
    }
}
