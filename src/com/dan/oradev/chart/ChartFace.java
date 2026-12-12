package com.dan.oradev.chart;

import java.util.function.IntConsumer;

import javax.swing.JComponent;

/**
 * Eine Darstellung in der Diagramm-Ansicht: eine FStyle-Komponente samt dem,
 * was sie mit den Zahlen und der Auswahl verbindet.
 */
public interface ChartFace {

    ChartKind getKind();

    JComponent getComponent();

    /** Zeigt neue Zahlen; die Auswahl ist danach aufgehoben. */
    void show(ChartData data);

    /** Hebt eine Kategorie hervor (-1: keine), ohne es zu melden. */
    void select(int category);

    /** Die hervorgehobene Kategorie oder -1. */
    int getSelected();

    /** Wird gerufen, wenn der Benutzer im Diagramm eine Kategorie anklickt (-1: ins Leere). */
    void setPick(IntConsumer pick);

    /** Übernimmt die Farben des Themas. */
    void applyTheme();

    /**
     * Beendet eine laufende Einfahr-Animation, soweit die Komponente das
     * kann: Ein Bild des Diagramms soll den fertigen Stand zeigen.
     */
    default void settle() { }
}
