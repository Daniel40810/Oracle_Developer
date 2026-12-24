package com.dan.oradev.app;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.fprogressbar.FProgressBar;
import com.dan.fscrollpane.FScrollPane;
import com.dan.ftable.FTable;
import com.dan.ftextfield.FPasswordfield;
import com.dan.ftextfield.FTextfield;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.steuerhaus.thema.Thema;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Färbt FStyle-Bauteile nach, die das Thema nicht selbst lesen: Textfelder, Tabellen, Rollflächen, Häkchen, Knöpfe,
 * Auswahllisten und Fensterleisten bringen die Farben von Labor fest mit.
 *
 * <p>{@link #tint} geht nach einem Themenwechsel durch alles Offene. Was erst später erscheint – eine Ansicht, ein
 * Abschnitt, ein Dialog –, färbt der Beobachter aus {@link #install} in dem Augenblick, in dem es sichtbar wird, also vor
 * dem ersten Malen. Ersetzt wird nur, was eine Themenfarbe trägt; eine Farbe mit eigener Bedeutung (Warnung, Messwert,
 * Farbmarke einer Verbindung) bleibt. In Labor ändert sich nichts, denn dort sind Themenfarbe und Vorgabe gleich.</p>
 */
public final class ThemeTint {

    // Vorgaben von FStyle, die in Labor so bleiben; in jedem anderen Thema gilt die Farbe daneben
    private static final Function<Thema, Color> PRIMARY = t -> t.primaer;
    private static final Function<Thema, Color> ACCENT = t -> t.akzent;
    private static final Function<Thema, Color> RIM = t -> t.glasRand;
    private static final Function<Thema, Color> FIELD_TEXT = labor(0xF0F6FF, t -> t.text);
    private static final Function<Thema, Color> FIELD_HINT = labor(0xBED0E0, t -> Thema.mische(t.leise, t.text, 0.6));
    private static final Function<Thema, Color> CHECK_TEXT = labor(0xE4EEF6, t -> t.text);
    private static final Function<Thema, Color> TABLE_TEXT = labor(0xE8EEF4, t -> t.text);
    private static final Function<Thema, Color> TABLE_MUTED = labor(0x9FB0C0, t -> t.leise);
    private static final Function<Thema, Color> HEADER_TOP = labor(0x2A1622, t -> Thema.mische(t.flaeche, t.akzent, 0.22));
    private static final Function<Thema, Color> HEADER_BOTTOM = labor(0x141B26, t -> t.flaeche);
    private static final Function<Thema, Color> ROW_A = labor(0x1B2530, t -> t.flaeche);
    private static final Function<Thema, Color> ROW_B = labor(0x202A36, t -> Thema.mische(t.flaeche, t.tag, 0.6));
    private static final Function<Thema, Color> PANE = labor(0x0C1015, t -> t.grund);
    private static final Function<Thema, Color> BAR_LEFT = labor(0x014B4E, t -> Thema.mische(t.primaer, Color.BLACK, 0.62));
    private static final Function<Thema, Color> BAR_RIGHT = labor(0x5C002A, t -> Thema.mische(t.akzent, Color.BLACK, 0.62));

    private static AWTEventListener watcher;

    private ThemeTint() { }

    /** Färbt ab jetzt jedes Bauteil, sobald es sichtbar wird. Mehrfach aufrufen schadet nicht. */
    public static void install() {
        if (watcher != null) {
            return;
        }
        watcher = event -> {
            if (event instanceof HierarchyEvent && (((HierarchyEvent) event).getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0
                    && event.getSource() instanceof Component && ((Component) event.getSource()).isShowing()) {
                one((Component) event.getSource());
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(watcher, AWTEvent.HIERARCHY_EVENT_MASK);
    }

    /** Färbt dieses Bauteil und alles darin. */
    public static void tint(Component root) {
        one(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                tint(child);
            }
        }
    }

    /** Färbt alle offenen Fenster außer dem genannten, das der Aufrufer selbst führt. */
    static void tintOtherWindows(Window main) {
        for (Window w : Window.getWindows()) {
            if (w != main && w.isShowing()) {
                tint(w);
                w.repaint();
            }
        }
    }

    private static void one(Component c) {
        if (c instanceof FTextfield) {
            FTextfield f = (FTextfield) c;
            follow(f.getLiquidColorTop(), PRIMARY, f::setLiquidColorTop);
            follow(f.getLiquidColorBottom(), ACCENT, f::setLiquidColorBottom);
            follow(f.getHoverGlowColor(), PRIMARY, f::setHoverGlowColor);
            follow(f.getLabelColor(), PRIMARY, f::setLabelColor);
            follow(f.getRippleColor(), PRIMARY, f::setRippleColor);
            follow(f.getGlassRim(), RIM, f::setGlassRim);
            follow(f.getTextColor(), FIELD_TEXT, f::setTextColor);
            follow(f.getPlaceholderColor(), FIELD_HINT, f::setPlaceholderColor);
        } else if (c instanceof FPasswordfield) {
            FPasswordfield f = (FPasswordfield) c;
            follow(f.getLiquidColorTop(), PRIMARY, f::setLiquidColorTop);
            follow(f.getLiquidColorBottom(), ACCENT, f::setLiquidColorBottom);
            follow(f.getHoverGlowColor(), PRIMARY, f::setHoverGlowColor);
            follow(f.getLabelColor(), PRIMARY, f::setLabelColor);
            follow(f.getRippleColor(), PRIMARY, f::setRippleColor);
            follow(f.getGlassRim(), RIM, f::setGlassRim);
            follow(f.getTextColor(), FIELD_TEXT, f::setTextColor);
            follow(f.getPlaceholderColor(), FIELD_HINT, f::setPlaceholderColor);
        } else if (c instanceof FScrollPane) {
            FScrollPane s = (FScrollPane) c;
            follow(s.getAccentColor(), PRIMARY, s::setAccentColor);
            follow(s.getRimColor(), RIM, s::setRimColor);
        } else if (c instanceof com.dan.ftable.FScrollPane) {
            com.dan.ftable.FScrollPane s = (com.dan.ftable.FScrollPane) c; // so rollt die Dateiauswahl
            follow(s.getAccentColor(), PRIMARY, s::setAccentColor);
            follow(s.getRimColor(), RIM, s::setRimColor);
        } else if (c instanceof com.dan.ftextarea.FScrollPane) {
            com.dan.ftextarea.FScrollPane s = (com.dan.ftextarea.FScrollPane) c; // so rollen Textflächen in Dialogen
            follow(s.getGlassRim(), RIM, s::setGlassRim);
            follow(s.getGlowTop(), PRIMARY, s::setGlowTop);
            follow(s.getGlowBottom(), ACCENT, s::setGlowBottom);
            follow(s.getThumbTop(), PRIMARY, s::setThumbTop);
            follow(s.getThumbBottom(), ACCENT, s::setThumbBottom);
        } else if (c instanceof FTable) {
            FTable t = (FTable) c;
            follow(t.getAccentColor(), PRIMARY, t::setAccentColor);
            follow(t.getSelectionColor(), ACCENT, t::setSelectionColor);
            follow(t.getHeaderTopColor(), HEADER_TOP, t::setHeaderTopColor);
            follow(t.getHeaderBottomColor(), HEADER_BOTTOM, t::setHeaderBottomColor);
            follow(t.getRowColorA(), ROW_A, t::setRowColorA);
            follow(t.getRowColorB(), ROW_B, t::setRowColorB);
            follow(t.getTextColor(), TABLE_TEXT, t::setTextColor);
            follow(t.getTextSecondaryColor(), TABLE_MUTED, t::setTextSecondaryColor);
            if (t.getTableHeader() != null) {
                t.getTableHeader().repaint();
            }
        } else if (c instanceof FCheckBox) {
            FCheckBox b = (FCheckBox) c;
            follow(b.getLiquidColorTop(), PRIMARY, b::setLiquidColorTop);
            follow(b.getLiquidColorBottom(), ACCENT, b::setLiquidColorBottom);
            follow(b.getFocusGlowColor(), PRIMARY, b::setFocusGlowColor);
            follow(b.getGlassRim(), RIM, b::setGlassRim);
            follow(b.getTextColor(), CHECK_TEXT, b::setTextColor);
        } else if (c instanceof FProgressBar) {
            FProgressBar b = (FProgressBar) c;
            follow(b.getLiquidColorTop(), PRIMARY, b::setLiquidColorTop);
            follow(b.getLiquidColorBottom(), ACCENT, b::setLiquidColorBottom);
        } else if (c instanceof FButton) {
            if (isStale(((FButton) c).getLiquidColorTop())) {
                Faerber.knopf((FButton) c, Thema.aktuell());
            }
        } else if (c instanceof FComboBox) {
            if (isStale(((FComboBox) c).getLiquidColorTop())) {
                Faerber.liste((FComboBox) c, Thema.aktuell());
            }
        } else if (c instanceof FDialog) {
            FDialog d = (FDialog) c;
            follow(d.getTaskbarColor1(), BAR_LEFT, d::setTaskbarColor1);
            follow(d.getTaskbarColor2(), BAR_RIGHT, d::setTaskbarColor2);
            follow(d.getCloseGlowColor(), ACCENT, d::setCloseGlowColor);
            follow(d.getComponentPaneColor(), PANE, d::setComponentPaneColor);
        } else if (c instanceof com.dan.foptionpane.FDialog) {
            com.dan.foptionpane.FDialog d = (com.dan.foptionpane.FDialog) c;
            follow(d.getTaskbarColor1(), BAR_LEFT, d::setTaskbarColor1);
            follow(d.getTaskbarColor2(), BAR_RIGHT, d::setTaskbarColor2);
            follow(d.getCloseGlowColor(), ACCENT, d::setCloseGlowColor);
            follow(d.getComponentPaneColor(), PANE, d::setComponentPaneColor);
        }
    }

    /** Trägt {@code now} diese Rolle in irgendeinem Thema, bekommt das Bauteil ihre Farbe im aktuellen; die Deckkraft bleibt. */
    static void follow(Color now, Function<Thema, Color> role, Consumer<Color> setter) {
        Color want = role.apply(Thema.aktuell());
        if (now == null || same(now, want)) {
            return;
        }
        for (Thema t : Thema.values()) {
            if (same(now, role.apply(t))) {
                setter.accept(new Color(want.getRed(), want.getGreen(), want.getBlue(), now.getAlpha()));
                return;
            }
        }
    }

    /** {@code true} für die Hauptfarbe eines Themas, das gerade nicht gilt. */
    private static boolean isStale(Color now) {
        if (now == null || same(now, Thema.aktuell().primaer)) {
            return false;
        }
        for (Thema t : Thema.values()) {
            if (same(now, t.primaer)) {
                return true;
            }
        }
        return false;
    }

    private static boolean same(Color a, Color b) {
        return (a.getRGB() & 0xFFFFFF) == (b.getRGB() & 0xFFFFFF);
    }

    private static Function<Thema, Color> labor(int rgb, Function<Thema, Color> other) {
        Color fixed = new Color(rgb);
        return t -> t == Thema.LABOR ? fixed : other.apply(t);
    }
}
