package com.dan.oradev.dba;

import java.util.List;

import javax.swing.JComponent;

/**
 * Das Bild eines Cockpit-Abschnitts über dem Grid: eine FStyle-Komponente
 * samt dem, was sie mit den Zeilen und der Auswahl des Grids verbindet.
 */
public interface CockpitPicture {

    /** Meldet, welche Zeilen des Grids zu dem gehören, was im Bild angeklickt wurde. */
    interface Pick {
        /**
         * @param rows Zeilen des Grids (leer: nichts im Grid gehört dazu)
         * @param what wofür sie stehen, für die Statuszeile („Tablespace USERS“)
         */
        void picked(int[] rows, String what);
    }

    CockpitSection.Kind getKind();

    JComponent getComponent();

    /**
     * Zeigt den Stand des Abschnitts. Gleiche Zahlen wie beim letzten Aufruf
     * lassen das Bild unberührt, damit nichts neu einfährt.
     *
     * @param rows    die Zeilen des Grids
     * @param own     ob sie aus der eigenen Sicht stammen (ohne DBA-Rechte)
     * @param history die Messwerte, seit das Cockpit offen ist
     */
    void show(List<String[]> rows, boolean own, CockpitHistory history);

    /** Hebt hervor, was zu einer Zeile des Grids gehört (-1: nichts), ohne es zu melden. */
    void selectRow(int row);

    void setPick(Pick pick);

    /** Statt des Bildes ein Hinweis, etwa solange noch nichts gelesen ist. */
    void showHint(String text);

    /** Übernimmt die Farben des Themas. */
    void applyTheme();

    /** Was das Bild gerade zeigt, in einem Satz (für Tests und die Statuszeile). */
    String describe();
}
