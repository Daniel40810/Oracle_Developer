package com.dan.oradev.chart;

import com.dan.oradev.geo.SdoDecoder;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.ResultCursor;

import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Schlägt für ein Ergebnis ein Diagramm vor. Er sieht nur auf die Spaltentypen
 * und die geladenen Zeilen: Text wird zur Kategorie, ein Datum zur Zeitachse,
 * Zahlen werden zu Reihen; Schlüsselspalten (ID, …_ID, JAHR) sind keine Messwerte.
 * Ein Ergebnis aus lauter Messwerten mit vielen Zeilen wird ein Streudiagramm,
 * eine einzelne Messwertspalte ein Histogramm.
 */
public final class ChartAdvisor {

    /** Was eine Spalte für ein Diagramm sein kann. */
    public enum Role { ZAHL, DATUM, TEXT, ANDERES }

    /** So viele geladene Zeilen sieht sich der Vorschlag höchstens an. */
    private static final int SAMPLE = 2000;

    private static final Set<String> KEY_NAMES = new HashSet<String>(Arrays.asList("ID", "NR", "NO", "SID", "SERIAL#",
            "JAHR", "YEAR", "MONAT", "MONTH", "QUARTAL", "QUARTER", "WOCHE", "WEEK", "KW", "TAG", "DAY", "PLZ", "SRID",
            "ROWNUM", "RN", "LFDNR", "POS", "POSITION"));

    /** Text, der wie ein Datum, ein Monat oder ein Jahr aussieht und sich deshalb wie die Zeit ordnet. */
    private static final Pattern TIME_TEXT = Pattern.compile("\\d{4}(-\\d{2}(-\\d{2}([ T]\\d{2}:\\d{2}(:\\d{2})?)?)?)?");

    private ChartAdvisor() { }

    public static Role role(ResultCursor.Column column) {
        if (SdoDecoder.isGeometryType(column.getTypeName()) || ResultCursor.isRasterType(column.getTypeName())) {
            return Role.ANDERES;
        }
        switch (column.getSqlType()) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT:
            case Types.FLOAT:
            case Types.DOUBLE:
            case Types.REAL:
            case 100:
            case 101:
                return Role.ZAHL;
            case Types.DATE:
            case Types.TIMESTAMP:
            case -101:
            case -102:
                return Role.DATUM;
            case Types.CHAR:
            case Types.VARCHAR:
            case Types.LONGVARCHAR:
            case Types.NCHAR:
            case Types.NVARCHAR:
            case Types.LONGNVARCHAR:
            case Types.BOOLEAN:
                return Role.TEXT;
            default:
                return Role.ANDERES;
        }
    }

    /** {@code true}: Die Zahlenspalte ist dem Namen nach ein Schlüssel oder eine Ordnungszahl, kein Messwert. */
    public static boolean keyLike(ResultCursor.Column column) {
        String n = column.getName() == null ? "" : column.getName().trim().toUpperCase(Locale.ROOT);
        return KEY_NAMES.contains(n) || n.endsWith("_ID") || n.endsWith("_NR") || n.endsWith("_NO") || n.endsWith("_SID")
                || n.endsWith("#");
    }

    /** {@code true}: Die Spalte ist dem Namen nach eine laufende Nummer, die nichts ordnet (ID, …_ID, ROWNUM). */
    static boolean identifier(ResultCursor.Column column) {
        String n = column.getName() == null ? "" : column.getName().trim().toUpperCase(Locale.ROOT);
        return n.equals("ID") || n.endsWith("_ID") || n.equals("ROWNUM") || n.equals("RN") || n.equals("LFDNR");
    }

    /** Die Spalten, die Kategorie sein können: Text, Datum und Zahlen. */
    public static List<Integer> categories(ResultCursor cursor) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < cursor.getColumns().size(); i++) {
            if (role(cursor.getColumns().get(i)) != Role.ANDERES) {
                out.add(Integer.valueOf(i));
            }
        }
        return out;
    }

    /** Alle Zahlenspalten, Schlüssel eingeschlossen: Der Benutzer darf auch sie als Reihe wählen. */
    public static List<Integer> numbers(ResultCursor cursor) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < cursor.getColumns().size(); i++) {
            if (role(cursor.getColumns().get(i)) == Role.ZAHL) {
                out.add(Integer.valueOf(i));
            }
        }
        return out;
    }

    /** {@code true}, wenn sich aus dem Ergebnis ein Diagramm machen lässt. */
    public static boolean chartable(ResultCursor cursor) {
        return cursor != null && cursor.getRowCount() > 0 && !categories(cursor).isEmpty();
    }

    /** {@code true}, wenn die Texte einer Kategorie wie Zeitpunkte aussehen (2026, 2026-07, 2026-07-14). */
    public static boolean timeLike(String[] categories) {
        if (categories.length < 2) {
            return false;
        }
        for (String c : categories) {
            if (c == null || !TIME_TEXT.matcher(c).matches()) {
                return false;
            }
        }
        return true;
    }

    private static int distinct(ResultCursor cursor, int column, ChartBucket bucket) {
        Set<String> seen = new HashSet<String>();
        int n = Math.min(SAMPLE, cursor.getRowCount());
        for (int r = 0; r < n; r++) {
            seen.add(ChartCompute.key(cursor.getRow(r)[column], role(cursor.getColumns().get(column)), bucket));
        }
        return seen.size();
    }

    /** Das Zeitraster, mit dem eine Datumsspalte lesbar viele Punkte ergibt. */
    public static ChartBucket bucketFor(ResultCursor cursor, int column) {
        int n = Math.min(SAMPLE, cursor.getRowCount());
        boolean times = false;
        for (int r = 0; r < n && !times; r++) {
            Cell c = cursor.getRow(r)[column];
            times = !c.isNull() && c.getText().length() > 10;
        }
        if (times && distinct(cursor, column, ChartBucket.OHNE) <= 62) {
            return ChartBucket.OHNE;
        }
        int days = distinct(cursor, column, ChartBucket.TAG);
        if (times) {
            // nur wenn die Uhrzeiten wirklich verschieden sind, lohnt das Stundenraster
            int hours = distinct(cursor, column, ChartBucket.STUNDE);
            if (hours <= 62 && hours > days) {
                return ChartBucket.STUNDE;
            }
        }
        if (days <= 62) {
            return ChartBucket.TAG;
        }
        return distinct(cursor, column, ChartBucket.MONAT) <= 60 ? ChartBucket.MONAT : ChartBucket.JAHR;
    }

    /**
     * Das Zeitraster für eine Datumsspalte, die Reihen oder kleine Bilder
     * bildet: das feinste, bei dem höchstens {@code limit} Werte entstehen
     * (Stunde nur bei echten Uhrzeiten, dann Tag, Kalenderwoche, Monat,
     * Quartal); sonst das Jahr. Gezählt wird in den geladenen Zeilen.
     */
    public static ChartBucket bucketFor(ResultCursor cursor, int column, int limit) {
        int n = Math.min(SAMPLE, cursor.getRowCount());
        boolean times = false;
        for (int r = 0; r < n && !times; r++) {
            Cell c = cursor.getRow(r)[column];
            times = !c.isNull() && c.getText().length() > 10;
        }
        int days = distinct(cursor, column, ChartBucket.TAG);
        if (times) {
            int hours = distinct(cursor, column, ChartBucket.STUNDE);
            if (hours <= limit && hours > days) {
                return ChartBucket.STUNDE;
            }
        }
        if (days <= limit) {
            return ChartBucket.TAG;
        }
        for (ChartBucket b : new ChartBucket[] {ChartBucket.WOCHE, ChartBucket.MONAT, ChartBucket.QUARTAL}) {
            if (distinct(cursor, column, b) <= limit) {
                return b;
            }
        }
        return ChartBucket.JAHR;
    }

    /**
     * Der Vorschlag für ein Ergebnis.
     *
     * @return {@code null}, wenn sich nichts darstellen lässt
     */
    public static ChartSpec suggest(ResultCursor cursor) {
        if (!chartable(cursor)) {
            return null;
        }
        List<ResultCursor.Column> cols = cursor.getColumns();
        int rows = Math.min(SAMPLE, cursor.getRowCount());
        List<Integer> texts = new ArrayList<Integer>();
        List<Integer> dates = new ArrayList<Integer>();
        List<Integer> measures = new ArrayList<Integer>();
        List<Integer> keys = new ArrayList<Integer>();
        for (int i = 0; i < cols.size(); i++) {
            switch (role(cols.get(i))) {
                case TEXT:
                    texts.add(Integer.valueOf(i));
                    break;
                case DATUM:
                    dates.add(Integer.valueOf(i));
                    break;
                case ZAHL:
                    (keyLike(cols.get(i)) ? keys : measures).add(Integer.valueOf(i));
                    break;
                default:
                    break;
            }
        }
        ChartSpec spec = new ChartSpec();

        // Kategorie: eine Textspalte, deren Werte sich wiederholen; sonst die Zeit; sonst irgendein Text; sonst ein Schlüssel
        int category = -1;
        for (int t : texts) {
            if (distinct(cursor, t, ChartBucket.OHNE) < rows) {
                category = t;
                break;
            }
        }
        if (category < 0 && !dates.isEmpty()) {
            category = dates.get(0);
        }
        if (category < 0 && !texts.isEmpty()) {
            category = texts.get(0);
        }
        boolean onlyIds = true;
        for (int k : keys) {
            onlyIds &= identifier(cols.get(k));
        }
        if (category < 0 && onlyIds && !measures.isEmpty() && (rows > ChartKind.BALKEN.getLimit() || cursor.hasMore())) {
            // nur Messwerte (und höchstens eine laufende Nummer) in vielen Zeilen:
            // zwei Spalten gegeneinander, eine allein als Verteilung
            if (measures.size() >= 2) {
                spec.setKind(ChartKind.STREUUNG);
                spec.setValues(measures.get(0), measures.get(1));
            } else {
                spec.setKind(ChartKind.HISTOGRAMM);
                spec.setValues(measures.get(0));
            }
            return spec;
        }
        if (category < 0 && !keys.isEmpty()) {
            category = keys.remove(0);
        }
        if (category < 0 && measures.size() > 1) {
            // nur Messwerte: Der erste ordnet, die übrigen werden Reihen
            category = measures.remove(0);
        }
        spec.setCategory(category);
        boolean time = category >= 0 && role(cols.get(category)) == Role.DATUM;
        if (time) {
            spec.setBucket(bucketFor(cursor, category));
        }

        // Reihen: Messwerte; ohne Messwerte wird gezählt
        int max = 3;
        int[] values = new int[Math.min(max, measures.size())];
        for (int i = 0; i < values.length; i++) {
            values[i] = measures.get(i);
        }
        spec.setValues(values);

        // Verdichtung: nötig, sobald eine Kategorie mehrere Zeilen hat oder noch Zeilen fehlen
        int groups = category < 0 ? rows : distinct(cursor, category, spec.getBucket());
        boolean repeats = category >= 0 && (groups < rows || cursor.hasMore());
        if (values.length == 0) {
            spec.setAgg(ChartAgg.ANZAHL);
        } else {
            spec.setAgg(repeats ? ChartAgg.SUMME : ChartAgg.KEINE);
        }

        // Art
        boolean timeText = false;
        if (category >= 0 && role(cols.get(category)) == Role.TEXT && groups >= 2) {
            Set<String> seen = new HashSet<String>();
            for (int r = 0; r < rows; r++) {
                Cell c = cursor.getRow(r)[category];
                seen.add(c.isNull() ? "" : c.getText().trim());
            }
            timeText = timeLike(seen.toArray(new String[0]));
        }
        if ((time || timeText) && groups >= 2) {
            spec.setKind(ChartKind.KURVE);
        } else if (values.length <= 1 && groups >= 2 && groups <= ChartKind.PRISMA.getLimit() && !cursor.hasMore()
                && nonNegative(cursor, values)) {
            spec.setKind(ChartKind.PRISMA);
        } else {
            spec.setKind(ChartKind.BALKEN);
        }
        return spec;
    }

    private static boolean nonNegative(ResultCursor cursor, int[] values) {
        int n = Math.min(SAMPLE, cursor.getRowCount());
        for (int v : values) {
            for (int r = 0; r < n; r++) {
                double d = ChartCompute.number(cursor.getRow(r)[v]);
                if (!Double.isNaN(d) && d < 0) {
                    return false;
                }
            }
        }
        return true;
    }
}
