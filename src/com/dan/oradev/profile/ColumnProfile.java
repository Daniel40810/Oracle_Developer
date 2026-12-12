package com.dan.oradev.profile;

import com.dan.oradev.chart.ChartAdvisor;
import com.dan.oradev.sql.ResultCursor;

import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Das Profil einer Spalte: was die Optimizer-Statistik über sie weiß und,
 * nach „genau zählen“, was die Datenbank tatsächlich gezählt hat. Gezähltes
 * hat Vorrang vor Geschätztem.
 */
public final class ColumnProfile {

    /** Was sich mit der Spalte rechnen lässt. */
    public enum Kind {
        /** Zahl: Histogramm in gleich breiten Klassen. */
        ZAHL,
        /** Datum oder Zeitpunkt: Verteilung je Tag, Monat oder Jahr. */
        DATUM,
        /** Text (auch Intervalle): häufigste Werte. */
        TEXT,
        /** RAW: häufigste Werte als Hex. */
        ROH,
        /** LOB, Objekt, Geometrie: nur NULL oder nicht. */
        ANDERES,
        /** LONG und LONG RAW: lassen sich in keinem Ausdruck verwenden. */
        LANG
    }

    private final String name;
    private final String dataType;
    private final int position;
    private final boolean nullable;
    private final Kind kind;

    // Statistik
    Long statDistinct;
    Long statNulls;
    String statLow;
    String statHigh;
    String histogram;
    Long sampleSize;
    String analyzed;
    final List<String[]> statTop = new ArrayList<String[]>();

    // gezählt
    boolean counted;
    Long countNonNull;
    Long countDistinct;
    String countLow;
    String countHigh;

    // Einzelheiten der gezählten Spalte (häufigste Werte bzw. Verteilung)
    boolean detailed;
    boolean detailLoading;
    String detailProblem;
    final List<String[]> top = new ArrayList<String[]>();
    double[] edges;
    double[] binCounts;
    String timeUnit;

    public ColumnProfile(String name, String dataType, int position, boolean nullable) {
        this.name = name;
        this.dataType = dataType == null ? "" : dataType;
        this.position = position;
        this.nullable = nullable;
        this.kind = kindOf(this.dataType);
    }

    /** Die Art einer Spalte nach ihrem Datentyp aus {@code ALL_TAB_COLUMNS}. */
    public static Kind kindOf(String dataType) {
        String t = dataType == null ? "" : dataType.trim().toUpperCase(Locale.ROOT);
        if (t.equals("NUMBER") || t.equals("FLOAT") || t.equals("BINARY_FLOAT") || t.equals("BINARY_DOUBLE")
                || t.equals("INTEGER")) {
            return Kind.ZAHL;
        }
        if (t.equals("DATE") || t.startsWith("TIMESTAMP")) {
            return Kind.DATUM;
        }
        if (t.equals("VARCHAR2") || t.equals("VARCHAR") || t.equals("CHAR") || t.equals("NVARCHAR2") || t.equals("NCHAR")
                || t.startsWith("INTERVAL")) {
            return Kind.TEXT;
        }
        if (t.equals("RAW")) {
            return Kind.ROH;
        }
        if (t.equals("LONG") || t.equals("LONG RAW")) {
            return Kind.LANG;
        }
        return Kind.ANDERES;
    }

    public String getName() { return name; }
    public String getDataType() { return dataType; }
    public int getPosition() { return position; }
    public boolean isNullable() { return nullable; }
    public Kind getKind() { return kind; }

    /** Ob sich verschiedene Werte, Minimum und Maximum zählen lassen. */
    public boolean isComparable() {
        return kind == Kind.ZAHL || kind == Kind.DATUM || kind == Kind.TEXT || kind == Kind.ROH;
    }

    /** Ob der Name einen Schlüssel oder eine Ordnungszahl verrät (ID, …_ID, NR …). */
    public boolean isKeyLike() {
        return kind == Kind.ZAHL && ChartAdvisor.keyLike(new ResultCursor.Column(name, dataType, Types.NUMERIC));
    }

    public boolean isCounted() { return counted; }

    /** Verschiedene Werte: gezählt oder laut Statistik; {@code null}, wenn unbekannt. */
    public Long getDistinct() { return counted ? countDistinct : statDistinct; }

    /** Kleinster Wert als Text: gezählt oder laut Statistik. */
    public String getLow() { return counted ? countLow : statLow; }

    public String getHigh() { return counted ? countHigh : statHigh; }

    public Long getStatDistinct() { return statDistinct; }
    public Long getStatNulls() { return statNulls; }
    public String getStatLow() { return statLow; }
    public String getStatHigh() { return statHigh; }
    public Long getCountNonNull() { return countNonNull; }
    public Long getCountDistinct() { return countDistinct; }

    /** Art des Optimizer-Histogramms (NONE, FREQUENCY, TOP-FREQUENCY, HYBRID, HEIGHT BALANCED) oder {@code null}. */
    public String getHistogram() { return histogram; }

    public String getAnalyzed() { return analyzed; }

    /** Werte und geschätzte Zeilen aus dem Histogramm der Statistik, häufigste zuerst. */
    public List<String[]> getStatTop() { return Collections.unmodifiableList(statTop); }

    /** Gezählte häufigste Werte: Wert und Zeilen. */
    public List<String[]> getTop() { return Collections.unmodifiableList(top); }

    /** Grenzen der gezählten Klassen (Zahl) oder {@code null}. */
    public double[] getEdges() { return edges; }

    public double[] getBinCounts() { return binCounts; }

    /** Zeitraster der gezählten Verteilung (DD, MM, YYYY) oder {@code null}. */
    public String getTimeUnit() { return timeUnit; }

    public boolean isDetailed() { return detailed; }
    public boolean isDetailLoading() { return detailLoading; }
    public String getDetailProblem() { return detailProblem; }

    /** Der Name des Histogramms auf Deutsch. */
    public String histogramLabel() {
        if (histogram == null) {
            return null;
        }
        switch (histogram) {
            case "FREQUENCY":
                return "Häufigkeiten";
            case "TOP-FREQUENCY":
                return "Top-Häufigkeiten";
            case "HYBRID":
                return "Hybrid";
            case "HEIGHT BALANCED":
                return "höhenbalanciert";
            case "NONE":
                return "keins";
            default:
                return histogram;
        }
    }

    @Override
    public String toString() {
        return name + " (" + dataType + ")";
    }
}
