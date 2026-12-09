package com.dan.oradev.plan;

import java.util.ArrayList;
import java.util.List;

/** Ein Schritt eines Ausführungsplans, so wie er in der Plantabelle steht. */
public final class PlanNode {

    private final int id;
    private final int parentId;
    private final String operation;
    private final String options;
    private final String objectOwner;
    private final String objectName;
    private final String alias;
    private final double cost;
    private final double rows;
    private final double bytes;
    private final double tempSpace;
    private final String time;
    private final String access;
    private final String filter;
    private final String partitions;
    private final List<PlanNode> children = new ArrayList<PlanNode>();
    private PlanNode parent;
    private double ownCost;
    private String warning;

    // Lage im Graphen (Spalte = Einrückung nach Tiefe, Zeile von oben)
    int column;
    int row;

    PlanNode(int id, int parentId, String operation, String options, String objectOwner, String objectName, String alias,
             double cost, double rows, double bytes, double tempSpace, String time, String access, String filter,
             String partitions) {
        this.id = id;
        this.parentId = parentId;
        this.operation = operation;
        this.options = options;
        this.objectOwner = objectOwner;
        this.objectName = objectName;
        this.alias = alias;
        this.cost = cost;
        this.rows = rows;
        this.bytes = bytes;
        this.tempSpace = tempSpace;
        this.time = time;
        this.access = access;
        this.filter = filter;
        this.partitions = partitions;
    }

    public int getId() { return id; }
    public int getParentId() { return parentId; }
    public PlanNode getParent() { return parent; }
    public List<PlanNode> getChildren() { return children; }

    /** Operation mit Option, z. B. {@code TABLE ACCESS FULL}. */
    public String getTitle() {
        return options.isEmpty() ? operation : operation + " " + options;
    }

    public String getOperation() { return operation; }
    public String getOptions() { return options; }
    public String getObjectName() { return objectName; }
    public String getObjectOwner() { return objectOwner; }
    public String getAlias() { return alias; }

    /** Aufgelaufene Kosten bis zu diesem Schritt (wie die Plantabelle sie führt); -1, wenn unbekannt. */
    public double getCost() { return cost; }

    /** Kosten, die dieser Schritt selbst beiträgt: seine Kosten abzüglich der seiner Zulieferer. */
    public double getOwnCost() { return ownCost; }

    /** Geschätzte Zeilenzahl; -1, wenn unbekannt. */
    public double getRows() { return rows; }
    public double getBytes() { return bytes; }
    public double getTempSpace() { return tempSpace; }
    public String getTime() { return time; }
    public String getAccess() { return access; }
    public String getFilter() { return filter; }
    public String getPartitions() { return partitions; }

    /** Hinweis auf einen Schritt, der oft teuer ist, oder {@code null}. */
    public String getWarning() { return warning; }

    public int getColumn() { return column; }
    public int getRow() { return row; }

    void setParent(PlanNode p) {
        parent = p;
    }

    void setOwnCost(double v) {
        ownCost = v;
    }

    void setWarning(String w) {
        warning = w;
    }

    @Override
    public String toString() {
        return id + " " + getTitle() + (objectName.isEmpty() ? "" : " " + objectName);
    }
}
