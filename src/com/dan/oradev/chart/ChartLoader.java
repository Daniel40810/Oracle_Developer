package com.dan.oradev.chart;

import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;

import java.util.List;
import java.util.Map;

/**
 * Beschafft die Zahlen eines Diagramms. Ist das Ergebnis ganz geladen oder
 * soll nur Geladenes zählen, rechnet er im Speicher; fehlen noch Zeilen,
 * lässt er die Datenbank verdichten: Die Abfrage des Ergebnisses läuft dann
 * noch einmal, umhüllt von {@code GROUP BY}.
 */
public final class ChartLoader {

    /** Nimmt die Zahlen entgegen; der Aufruf kommt auf dem EDT an, gleich oder nach der Antwort der Datenbank. */
    public interface Callback {
        void loaded(ChartData data);
    }

    private ChartLoader() { }

    private static String rows(int n) {
        return n + (n == 1 ? " Zeile" : " Zeilen");
    }

    private static ChartData local(ResultCursor cursor, int[] subset, ChartSpec spec, String source) {
        ChartData d = ChartCompute.fromRows(cursor, subset, spec);
        note(d, source);
        return d;
    }

    private static void note(ChartData d, String source) {
        StringBuilder sb = new StringBuilder(source);
        if (!d.getNote().isEmpty()) {
            sb.append("  ·  ").append(d.getNote());
        }
        if (d.hasNegatives()) {
            // keine der Darstellungen hat einen Bereich unter null
            sb.append(d.getSpec().getKind().isShare() ? "  ·  negative Werte zählen als 0" : "  ·  negative Werte stehen bei 0");
        }
        d.setNote(sb.toString());
    }

    private static ChartData database(ResultCursor cursor, ChartSpec spec, List<String[]> rows) {
        boolean capped = rows.size() > ChartSql.MAX_GROUPS;
        ChartData d = ChartCompute.fromGroups(cursor, spec, capped ? rows.subList(0, ChartSql.MAX_GROUPS) : rows);
        note(d, "ganzes Ergebnis, von der Datenbank verdichtet" + (capped ? " (nur die ersten " + ChartSql.MAX_GROUPS
                + " Gruppen)" : ""));
        return d;
    }

    /** {@code true}, wenn für diese Vorgabe die Datenbank gefragt wird. */
    public static boolean needsDatabase(ResultCursor cursor, ChartSpec spec, SqlRunner runner) {
        return spec.getBasis() == ChartBasis.ERGEBNIS && cursor.hasMore() && runner != null && ChartSql.canWrap(cursor)
                && ChartCompute.effectiveAgg(spec) != ChartAgg.KEINE;
    }

    /**
     * @param selection die im Grid gewählten Zeilen (für {@link ChartBasis#AUSWAHL}); darf leer sein
     * @param runner    Runner der Sitzung oder {@code null}
     * @param cache     merkt sich die Antworten der Datenbank je Abfrage, damit ein Wechsel der Art nicht
     *                  neu liest; {@code null}: ohne
     * @return {@code true}, wenn die Datenbank gefragt wurde und die Antwort noch aussteht
     */
    public static boolean load(final ResultCursor cursor, final ChartSpec spec, int[] selection, SqlRunner runner,
                               final Map<String, List<String[]>> cache, final Callback callback) {
        final int loaded = cursor.getRowCount();
        if (spec.getBasis() == ChartBasis.AUSWAHL) {
            if (selection == null || selection.length == 0) {
                callback.loaded(local(cursor, null, spec, "Keine Zeile gewählt: " + rows(loaded) + " geladen"));
            } else {
                callback.loaded(local(cursor, selection, spec, rows(selection.length) + " gewählt"));
            }
            return false;
        }
        final String more = cursor.hasMore() ? ", weitere vorhanden" : "";
        if (spec.getBasis() == ChartBasis.GELADEN || !cursor.hasMore()) {
            callback.loaded(local(cursor, null, spec, cursor.hasMore() ? rows(loaded) + " geladen" + more
                    : "ganzes Ergebnis, " + rows(loaded)));
            return false;
        }
        if (ChartCompute.effectiveAgg(spec) == ChartAgg.KEINE) {
            callback.loaded(local(cursor, null, spec, rows(loaded) + " geladen" + more + ": „Alle laden“ im Grid holt den Rest"));
            return false;
        }
        if (runner == null || !ChartSql.canWrap(cursor)) {
            callback.loaded(local(cursor, null, spec, rows(loaded) + " geladen" + more + (runner == null ? " (nicht verbunden)"
                    : " (hinter dem Ergebnis steht keine Abfrage, die sich neu ausführen ließe)")));
            return false;
        }
        final String sql = ChartSql.wrap(cursor, spec);
        List<String[]> known = cache == null ? null : cache.get(sql);
        if (known != null) {
            callback.loaded(database(cursor, spec, known));
            return false;
        }
        runner.query(sql, ChartSql.MAX_GROUPS + 1, new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) {
                if (cache != null) {
                    cache.put(sql, rows);
                }
                callback.loaded(database(cursor, spec, rows));
            }

            @Override
            public void failed(OraError error) {
                callback.loaded(local(cursor, null, spec, "Die Datenbank konnte nicht verdichten (" + error.firstLine() + "): "
                        + ChartLoader.rows(cursor.getRowCount()) + " geladen" + (cursor.hasMore() ? ", weitere vorhanden" : "")));
            }
        });
        return true;
    }
}
