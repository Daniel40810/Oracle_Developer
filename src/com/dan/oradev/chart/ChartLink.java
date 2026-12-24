package com.dan.oradev.chart;

import com.dan.fbutton.FButton;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.sql.ResultCursor;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * Koppelt Ergebnis-Grids und Diagramm, wie {@code MapLink} Grids und Karte
 * koppelt. Jedes Grid bekommt den Knopf „Diagramm". Liegt sein Ergebnis in der
 * Diagramm-Ansicht, hebt eine Zeile im Grid ihre Kategorie hervor, und ein
 * Klick auf eine Kategorie wählt deren Zeilen. Weil die Karte an denselben
 * Zeilen hängt, folgt sie von selbst.
 */
public final class ChartLink {

    /** Was die Kopplung vom Hauptfenster braucht. */
    public interface Host {
        /** Diagramm-Ansicht öffnen oder nach vorn holen. */
        void showChart();

        void status(String text);

        /** Diese Meldung über die Auswahl ist überholt; steht sie noch da, gehört sie weg. */
        default void outdated(String text) { }
    }

    private static final class Entry {
        FButton button;
        Supplier<String> name;
        ListSelectionListener selection;
        Consumer<ResultCursor> result;
    }

    private final ChartView view;
    private final Host host;
    private final Map<ResultGrid, Entry> grids = new IdentityHashMap<ResultGrid, Entry>();
    private ResultGrid current;
    private boolean syncing;
    /** Die letzte Meldung über eine im Diagramm gewählte Kategorie. */
    private String said = "";

    public ChartLink(ChartView view, Host host) {
        this.view = view;
        this.host = host;
        view.setSelection(() -> linked() ? current.getSelectedRows() : new int[0]);
        view.setPickListener(this::pick);
    }

    /** {@code true}, solange das Grid, aus dem das Diagramm kam, noch dasselbe Ergebnis zeigt. */
    private boolean linked() {
        return current != null && view.getResult() != null && current.getResult() == view.getResult();
    }

    /**
     * Meldet ein Grid an.
     *
     * @param name liefert den Namen der Quelle, die das Grid gerade zeigt („SQL 1", „DEMO.NETWORK_EDGES")
     * @return der Knopf „Diagramm" in der Fußzeile des Grids
     */
    public FButton attach(final ResultGrid grid, final Supplier<String> name) {
        final Entry e = new Entry();
        e.name = name;
        e.button = grid.addFooterButton("Diagramm", () -> show(grid));
        e.button.setToolTipText("Zeigt das Ergebnis als Diagramm; die Art schlägt das Programm aus den Spalten vor");
        e.button.setVisible(ChartAdvisor.chartable(grid.getResult()));
        e.result = cursor -> {
            e.button.setVisible(ChartAdvisor.chartable(cursor));
            // dieselbe Quelle hat ein neues Ergebnis: Es tritt im Diagramm an die Stelle des alten
            if (grid == current && cursor != null && cursor != view.getResult() && name.get().equals(view.getSourceName())) {
                if (!view.replace(cursor, name.get())) {
                    host.status(name.get() + ": Aus dem neuen Ergebnis lässt sich kein Diagramm machen");
                }
            }
        };
        grid.addResultListener(e.result);
        e.selection = (ListSelectionEvent ev) -> {
            if (syncing || ev.getValueIsAdjusting() || grid != current || !linked()) {
                return;
            }
            host.outdated(said);
            if (view.getSpec() != null && view.getSpec().getBasis() == ChartBasis.AUSWAHL) {
                view.refresh();
            } else {
                view.selectRow(grid.getSelectedRow());
            }
        };
        grid.getTable().getSelectionModel().addListSelectionListener(e.selection);
        grids.put(grid, e);
        return e.button;
    }

    /** Der Knopf „Diagramm" eines angemeldeten Grids oder {@code null}. */
    public FButton getButton(ResultGrid grid) {
        Entry e = grids.get(grid);
        return e == null ? null : e.button;
    }

    /** Meldet ein Grid ab (geschlossene Objektansicht). Sein Diagramm bleibt stehen, die Kopplung endet. */
    public void detach(ResultGrid grid) {
        Entry e = grids.remove(grid);
        if (e != null) {
            grid.getTable().getSelectionModel().removeListSelectionListener(e.selection);
            grid.removeResultListener(e.result);
        }
        if (current == grid) {
            current = null;
        }
    }

    /** Legt das Ergebnis eines angemeldeten Grids in die Diagramm-Ansicht und öffnet sie. */
    public boolean show(ResultGrid grid) {
        Entry e = grids.get(grid);
        ResultCursor c = grid.getResult();
        if (e == null || c == null) {
            host.status("Kein Ergebnis für das Diagramm");
            return false;
        }
        ResultGrid before = current;
        current = grid;
        if (!view.show(c, e.name.get())) {
            current = before;
            host.status(c.getRowCount() == 0 ? "Das Ergebnis hat keine Zeilen: nichts darzustellen"
                    : "Aus diesem Ergebnis lässt sich kein Diagramm machen: keine Zahlen-, Text- oder Datumsspalte");
            return false;
        }
        host.showChart();
        host.status(e.name.get() + " als Diagramm" + (view.isLoading() ? ": Die Datenbank verdichtet das ganze Ergebnis …" : ""));
        return true;
    }

    /** Das Grid, dessen Ergebnis das Diagramm zeigt, oder {@code null}. */
    public ResultGrid getCurrent() {
        return linked() ? current : null;
    }

    private void pick(ChartData data, int category) {
        if (!linked()) {
            return;
        }
        syncing = true;
        try {
            if (category < 0) {
                current.getTable().clearSelection();
                host.outdated(said);
                return;
            }
            int[] rows = data.getRows(category);
            current.selectRows(rows);
            String what = (data.getFacetText().isEmpty() ? "" : data.getFacetText() + ", ")
                    + (data.getCategoryName().isEmpty() ? "" : data.getCategoryName() + " = ") + data.getCategory(category);
            if (data.getBins() != null) {
                // eine Klasse reicht von ihrer unteren Grenze bis unter die obere
                what = data.getCategoryName() + " von " + ChartBins.plain(data.getBins().edge(category)) + " bis unter "
                        + ChartBins.plain(data.getBins().edge(category + 1));
            } else if (data.getSpec().getKind().isRowLevel() && rows.length == 1) {
                // ein Punkt ist eine Zeile
                say("Zeile " + (rows[0] + 1) + " im Grid gewählt" + (data.getSpec().getCategory() < 0 ? "" : "  ·  " + what));
                return;
            }
            if (rows.length == 0) {
                say(what + ": Von diesen Zeilen ist noch keine geladen. „Alle laden“ im Grid holt sie.");
            } else {
                say(what + ": " + rows.length + (rows.length == 1 ? " Zeile" : " Zeilen") + " im Grid gewählt"
                        + (current.getResult().hasMore() ? " (von den geladenen)" : ""));
            }
        } finally {
            syncing = false;
        }
    }

    private void say(String text) {
        said = text;
        host.status(text);
    }
}
