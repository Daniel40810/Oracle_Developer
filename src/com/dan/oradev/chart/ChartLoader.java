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
        ChartData d = ChartCompute.effectiveFacet(cursor, spec) >= 0 ? ChartFacets.fromRows(cursor, subset, spec)
                : ChartCompute.fromRows(cursor, subset, spec);
        note(d, source);
        return d;
    }

    private static void note(ChartData d, String source) {
        StringBuilder sb = new StringBuilder(source);
        if (!d.getNote().isEmpty()) {
            sb.append("  ·  ").append(d.getNote());
        }
        if (d.hasNegatives() && d.getSpec().getKind().isShare()) {
            sb.append("  ·  negative Werte zählen als 0");
        } else if (d.hasNegatives() && d.getSpec().getKind() == ChartKind.EISBERG) {
            // ein Eisberg hat kein Volumen unter null
            sb.append("  ·  negative Werte stehen bei 0");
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

    // ------------------------------------------------------------------ Histogramm

    private static ChartData localHistogram(ResultCursor cursor, int[] subset, ChartSpec spec, String source) {
        ChartData d = ChartCompute.histogramFromRows(cursor, subset, spec);
        d.setNote(source + "  ·  " + d.getNote());
        return d;
    }

    /** Die Klassen aus der Antwort auf {@link ChartSql#range}; {@code null}, wenn die Spalte keinen Wert hat. */
    private static ChartBins bins(ChartSpec spec, String[] range) {
        java.math.BigDecimal min = ChartCompute.decimal(range[0]);
        java.math.BigDecimal max = ChartCompute.decimal(range[1]);
        double count = ChartCompute.number(range[2]);
        if (min == null || max == null || Double.isNaN(count) || count < 1) {
            return null;
        }
        return ChartBins.over(spec.getValues()[0], min, max, spec.getBins() > 0 ? spec.getBins()
                : ChartCompute.suggestBins((long) count), ChartCompute.number(range[4]));
    }

    private static ChartData databaseHistogram(ResultCursor cursor, ChartSpec spec, ChartBins bins, String[] range,
                                                 List<String[]> rows) {
        double values = ChartCompute.number(range[2]);
        double all = ChartCompute.number(range[3]);
        ChartData d = ChartCompute.histogramFromGroups(cursor, spec, bins, rows, Double.isNaN(all) || Double.isNaN(values)
                ? 0 : (long) (all - values));
        d.setNote("ganzes Ergebnis, von der Datenbank gezählt  ·  " + d.getNote());
        return d;
    }

    /** Ein Histogramm: erst fragt die Datenbank nach dem Wertebereich, daraus entstehen die Klassen, dann zählt sie. */
    private static boolean loadHistogram(final ResultCursor cursor, final ChartSpec spec, int[] selection, final SqlRunner runner,
                                         final Map<String, List<String[]>> cache, final Callback callback) {
        final int loaded = cursor.getRowCount();
        final String more = cursor.hasMore() ? ", weitere vorhanden" : "";
        if (spec.getBasis() == ChartBasis.AUSWAHL) {
            boolean none = selection == null || selection.length == 0;
            callback.loaded(localHistogram(cursor, none ? null : selection, spec, none ? "Keine Zeile gewählt: " + rows(loaded)
                    + " geladen" : rows(selection.length) + " gewählt"));
            return false;
        }
        if (spec.getBasis() == ChartBasis.GELADEN || !cursor.hasMore() || runner == null || !ChartSql.canWrap(cursor)) {
            String why = !cursor.hasMore() || spec.getBasis() == ChartBasis.GELADEN ? "" : runner == null ? " (nicht verbunden)"
                    : " (hinter dem Ergebnis steht keine Abfrage, die sich neu ausführen ließe)";
            callback.loaded(localHistogram(cursor, null, spec, cursor.hasMore() ? rows(loaded) + " geladen" + more + why
                    : "ganzes Ergebnis, " + rows(loaded)));
            return false;
        }
        final String rangeSql = ChartSql.range(cursor, spec.getValues()[0]);
        final SqlRunner.RowsCallback failed = new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) { }

            @Override
            public void failed(OraError error) {
                callback.loaded(localHistogram(cursor, null, spec, "Die Datenbank konnte nicht zählen (" + error.firstLine()
                        + "): " + ChartLoader.rows(cursor.getRowCount()) + " geladen" + (cursor.hasMore() ? ", weitere vorhanden" : "")));
            }
        };
        final SqlRunner.RowsCallback second = new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rangeRows) {
                if (cache != null) {
                    cache.put(rangeSql, rangeRows);
                }
                final String[] range = rangeRows.isEmpty() ? null : rangeRows.get(0);
                final ChartBins bins = range == null || range.length < 5 ? null : bins(spec, range);
                if (bins == null) {
                    // kein einziger Wert in der Spalte: eine leere Klasse und die Zahl der Zeilen ohne Wert
                    double all = range == null || range.length < 4 ? Double.NaN : ChartCompute.number(range[3]);
                    ChartData none = ChartCompute.histogramWithoutValues(cursor, spec, Double.isNaN(all) ? 0 : (long) all);
                    none.setNote("ganzes Ergebnis, von der Datenbank gezählt  ·  " + none.getNote());
                    callback.loaded(none);
                    return;
                }
                final String sql = ChartSql.histogram(cursor, bins);
                List<String[]> known = cache == null ? null : cache.get(sql);
                if (known != null) {
                    callback.loaded(databaseHistogram(cursor, spec, bins, range, known));
                    return;
                }
                runner.query(sql, ChartSql.MAX_GROUPS, new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> rows) {
                        if (cache != null) {
                            cache.put(sql, rows);
                        }
                        callback.loaded(databaseHistogram(cursor, spec, bins, range, rows));
                    }

                    @Override
                    public void failed(OraError error) {
                        failed.failed(error);
                    }
                });
            }

            @Override
            public void failed(OraError error) {
                failed.failed(error);
            }
        };
        List<String[]> knownRange = cache == null ? null : cache.get(rangeSql);
        if (knownRange != null && !knownRange.isEmpty() && knownRange.get(0).length >= 5) {
            // der Wertebereich ist bekannt: Gefragt wird höchstens noch nach den Klassen
            ChartBins bins = bins(spec, knownRange.get(0));
            boolean ask = bins != null && cache.get(ChartSql.histogram(cursor, bins)) == null;
            second.rows(knownRange);
            return ask;
        }
        runner.query(rangeSql, 1, second);
        return true;
    }

    // ------------------------------------------------------------------ kleine Bilder

    private static ChartData databaseFacets(ResultCursor cursor, ChartSpec spec, List<String[]> whole, List<String[]> groups) {
        boolean capped = whole.size() > ChartSql.MAX_GROUPS || groups.size() > ChartSql.MAX_GROUPS;
        ChartData d = ChartFacets.fromGroups(cursor, spec, capped && whole.size() > ChartSql.MAX_GROUPS
                ? whole.subList(0, ChartSql.MAX_GROUPS) : whole, capped && groups.size() > ChartSql.MAX_GROUPS
                ? groups.subList(0, ChartSql.MAX_GROUPS) : groups);
        note(d, "ganzes Ergebnis, von der Datenbank verdichtet" + (capped ? " (nur die ersten " + ChartSql.MAX_GROUPS
                + " Gruppen)" : ""));
        return d;
    }

    /**
     * Kleine Bilder aus der Datenbank: zwei Abfragen, eine für das ganze
     * Diagramm (sie legt Kategorien und Reihen fest) und eine mit dem
     * Schlüssel der Bilder. Was schon im Cache liegt, wird nicht neu gefragt.
     */
    private static boolean loadFacets(final ResultCursor cursor, final ChartSpec spec, final SqlRunner runner,
                                      final Map<String, List<String[]>> cache, final Callback callback) {
        final String wholeSql = ChartSql.wrap(cursor, ChartFacets.base(spec));
        final String facetSql = ChartSql.wrapFacets(cursor, spec);
        final List<String[]> knownWhole = cache == null ? null : cache.get(wholeSql);
        final List<String[]> knownFacets = cache == null ? null : cache.get(facetSql);
        if (knownWhole != null && knownFacets != null) {
            callback.loaded(databaseFacets(cursor, spec, knownWhole, knownFacets));
            return false;
        }
        final SqlRunner.RowsCallback failed = new SqlRunner.RowsCallback() {
            @Override
            public void rows(List<String[]> rows) { }

            @Override
            public void failed(OraError error) {
                callback.loaded(local(cursor, null, spec, "Die Datenbank konnte nicht verdichten (" + error.firstLine() + "): "
                        + ChartLoader.rows(cursor.getRowCount()) + " geladen" + (cursor.hasMore() ? ", weitere vorhanden" : "")));
            }
        };
        final SqlRunner.RowsCallback second = new SqlRunner.RowsCallback() {
            @Override
            public void rows(final List<String[]> whole) {
                if (cache != null) {
                    cache.put(wholeSql, whole);
                }
                if (knownFacets != null) {
                    callback.loaded(databaseFacets(cursor, spec, whole, knownFacets));
                    return;
                }
                runner.query(facetSql, ChartSql.MAX_GROUPS + 1, new SqlRunner.RowsCallback() {
                    @Override
                    public void rows(List<String[]> groups) {
                        if (cache != null) {
                            cache.put(facetSql, groups);
                        }
                        callback.loaded(databaseFacets(cursor, spec, whole, groups));
                    }

                    @Override
                    public void failed(OraError error) {
                        failed.failed(error);
                    }
                });
            }

            @Override
            public void failed(OraError error) {
                failed.failed(error);
            }
        };
        if (knownWhole != null) {
            second.rows(knownWhole);
        } else {
            runner.query(wholeSql, ChartSql.MAX_GROUPS + 1, second);
        }
        return true;
    }

    /** {@code true}, wenn für diese Vorgabe die Datenbank gefragt wird. */
    public static boolean needsDatabase(ResultCursor cursor, ChartSpec spec, SqlRunner runner) {
        return spec.getBasis() == ChartBasis.ERGEBNIS && cursor.hasMore() && runner != null && ChartSql.canWrap(cursor)
                && ChartCompute.effectiveAgg(spec) != ChartAgg.KEINE
                && (!spec.getKind().isDistribution() || spec.getValues().length > 0);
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
        if (spec.getKind().isDistribution() && spec.getValues().length > 0) {
            return loadHistogram(cursor, spec, selection, runner, cache, callback);
        }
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
        if (ChartCompute.effectiveFacet(cursor, spec) >= 0) {
            return loadFacets(cursor, spec, runner, cache, callback);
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
