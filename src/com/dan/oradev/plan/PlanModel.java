package com.dan.oradev.plan;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ein Ausführungsplan als Baum. Gebaut aus den Zeilen der Plantabelle
 * (Spalten wie in {@code SqlRunner.PLAN_COLUMNS}); rechnet die eigenen Kosten
 * je Schritt aus, markiert auffällige Schritte und legt die Lage im Graphen fest.
 */
public final class PlanModel {

    /** Ab so vielen geschätzten Zeilen fällt ein vollständiger Tabellendurchlauf auf. */
    static final double FULL_SCAN_ROWS = 10000;

    private final List<PlanNode> nodes = new ArrayList<PlanNode>();
    private PlanNode root;
    private int columns;
    private int rowCount;
    private double maxOwnCost;
    private double maxRows;

    private PlanModel() { }

    public static PlanModel of(List<String[]> rows) {
        PlanModel m = new PlanModel();
        Map<Integer, PlanNode> byId = new HashMap<Integer, PlanNode>();
        for (String[] r : rows) {
            if (r == null || r.length < 17 || r[0] == null) {
                continue;
            }
            String partitions = s(r[15]).isEmpty() && s(r[16]).isEmpty() ? "" : s(r[15]) + " – " + s(r[16]);
            PlanNode n = new PlanNode((int) num(r[0]), r[1] == null ? -1 : (int) num(r[1]), s(r[2]), s(r[3]), s(r[4]), s(r[5]),
                    s(r[6]), num(r[7]), num(r[8]), num(r[9]), r.length > 17 ? num(r[17]) : -1, seconds(r[12]), s(r[13]),
                    s(r[14]), partitions);
            m.nodes.add(n);
            byId.put(n.getId(), n);
        }
        for (PlanNode n : m.nodes) {
            PlanNode p = n.getParentId() < 0 ? null : byId.get(n.getParentId());
            if (p == null || p == n) {
                if (m.root == null) {
                    m.root = n;
                }
            } else {
                n.setParent(p);
                p.getChildren().add(n);
            }
        }
        for (PlanNode n : m.nodes) {
            double below = 0;
            for (PlanNode c : n.getChildren()) {
                below += Math.max(0, c.getCost());
            }
            n.setOwnCost(Math.max(0, Math.max(0, n.getCost()) - below));
            m.maxOwnCost = Math.max(m.maxOwnCost, n.getOwnCost());
            m.maxRows = Math.max(m.maxRows, n.getRows());
            n.setWarning(warningFor(n));
        }
        if (m.root != null) {
            int[] next = {0};
            m.place(m.root, 0, next);
            m.rowCount = next[0];
        }
        return m;
    }

    /**
     * Jeder Schritt bekommt eine eigene Zeile, seine Zulieferer stehen
     * eingerückt darunter: dieselbe Reihenfolge und Einrückung wie im
     * Text-Plan von DBMS_XPLAN, nur als Graph.
     */
    private void place(PlanNode n, int depth, int[] next) {
        n.column = depth;
        n.row = next[0]++;
        columns = Math.max(columns, depth + 1);
        for (PlanNode c : n.getChildren()) {
            place(c, depth + 1, next);
        }
    }

    private static String warningFor(PlanNode n) {
        String op = n.getOperation().toUpperCase(Locale.ROOT);
        String opt = n.getOptions().toUpperCase(Locale.ROOT);
        if (op.contains("CARTESIAN") || opt.contains("CARTESIAN")) {
            return "Kartesisches Produkt: Zwischen den beiden Quellen fehlt eine Verknüpfungsbedingung, oder der Optimierer "
                    + "erwartet auf einer Seite nur eine Zeile.";
        }
        if (op.equals("TABLE ACCESS") && opt.contains("FULL") && n.getRows() >= FULL_SCAN_ROWS) {
            return "Vollständiger Tabellendurchlauf über geschätzt " + count(n.getRows()) + " Zeilen. Wenn nur wenige davon "
                    + "gebraucht werden, hilft ein Index auf den Spalten der Bedingung.";
        }
        if (op.equals("FILTER") && n.getChildren().size() > 1) {
            return "FILTER mit Unterabfrage: Die Unterabfrage läuft womöglich einmal je Zeile der ersten Quelle.";
        }
        if (n.getTempSpace() > 0) {
            return "Braucht Platz im temporären Tablespace (" + bytes(n.getTempSpace()) + "): Die Sortierung oder der "
                    + "Hash-Join passt voraussichtlich nicht in den Arbeitsspeicher.";
        }
        return null;
    }

    public boolean isEmpty() { return root == null; }
    public PlanNode getRoot() { return root; }
    public List<PlanNode> getNodes() { return nodes; }

    /** Tiefe des Baums in Einrückungsstufen. */
    public int getColumns() { return columns; }

    /** Zeilen im Graphen (Zahl der Schritte). */
    public int getRowCount() { return rowCount; }
    public double getMaxOwnCost() { return maxOwnCost; }
    public double getMaxRows() { return maxRows; }

    /** Anteil der eigenen Kosten eines Schritts an den Gesamtkosten, 0 bis 1. */
    public double share(PlanNode n) {
        double total = root == null ? 0 : Math.max(0, root.getCost());
        return total <= 0 ? 0 : Math.min(1, n.getOwnCost() / total);
    }

    public int getWarningCount() {
        int c = 0;
        for (PlanNode n : nodes) {
            if (n.getWarning() != null) {
                c++;
            }
        }
        return c;
    }

    /** Eine Zeile Zusammenfassung für die Kopfzeile. */
    public String summary() {
        if (root == null) {
            return "Kein Plan";
        }
        int w = getWarningCount();
        return nodes.size() + (nodes.size() == 1 ? " Schritt" : " Schritte") + ", Kosten " + count(root.getCost())
                + ", geschätzt " + count(root.getRows()) + (root.getRows() == 1 ? " Zeile" : " Zeilen")
                + (w == 0 ? "" : ", " + w + (w == 1 ? " Hinweis" : " Hinweise"));
    }

    // ------------------------------------------------------------------ Zahlen

    private static String s(String v) {
        return v == null ? "" : v.trim();
    }

    private static double num(String v) {
        if (v == null || v.trim().isEmpty()) {
            return -1;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** Die Plantabelle führt die geschätzte Dauer in Sekunden. */
    private static String seconds(String v) {
        double t = num(v);
        if (t < 0) {
            return "";
        }
        long sec = Math.round(t);
        return String.format(Locale.ROOT, "%02d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60);
    }

    /** Zahl mit Tausenderpunkten; große Werte gekürzt (1,2 Mio.). */
    public static String count(double v) {
        if (v < 0) {
            return "–";
        }
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.GERMANY);
        if (v >= 1e9) {
            return new DecimalFormat("#,##0.#", sym).format(v / 1e9) + " Mrd.";
        }
        if (v >= 1e6) {
            return new DecimalFormat("#,##0.#", sym).format(v / 1e6) + " Mio.";
        }
        return new DecimalFormat("#,##0", sym).format(v);
    }

    public static String bytes(double v) {
        if (v < 0) {
            return "–";
        }
        DecimalFormat f = new DecimalFormat("#,##0.#", new DecimalFormatSymbols(Locale.GERMANY));
        if (v >= 1024.0 * 1024 * 1024) {
            return f.format(v / (1024.0 * 1024 * 1024)) + " GB";
        }
        if (v >= 1024.0 * 1024) {
            return f.format(v / (1024.0 * 1024)) + " MB";
        }
        if (v >= 1024) {
            return f.format(v / 1024) + " KB";
        }
        return f.format(v) + " Bytes";
    }
}
