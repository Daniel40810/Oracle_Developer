package com.dan.oradev.chart;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.Locale;

/**
 * Zeitraster einer Datumsspalte: Auf dieses Maß wird ein Zeitpunkt gekürzt,
 * bevor verdichtet wird. Datenbank und Speicher bilden denselben Schlüssel:
 * {@link #sql(String)} für die Abfrage, {@link #cut(String)} für den Text
 * einer Zelle des Grids. Die Schlüssel sortieren sich wie die Zeit; Zyklen
 * (Monat im Jahr, Wochentag) falten alle Jahre bzw. Wochen übereinander.
 */
public enum ChartBucket {

    OHNE("Zeitpunkt genau"),
    STUNDE("je Stunde"),
    TAG("je Tag"),
    WOCHE("je Kalenderwoche"),
    MONAT("je Monat"),
    QUARTAL("je Quartal"),
    JAHR("je Jahr"),
    MONAT_IM_JAHR("je Monat im Jahr"),
    WOCHENTAG("je Wochentag");

    private static final String[] MONTHS = {"Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez"};
    private static final String[] DAYS = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};

    private final String label;

    ChartBucket(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }

    /** {@code true} für Monat im Jahr und Wochentag: Sie wiederholen sich, statt fortzulaufen. */
    public boolean isCycle() {
        return this == MONAT_IM_JAHR || this == WOCHENTAG;
    }

    /**
     * Der Schlüssel in der Abfrage. Nur Formatmodelle, die nicht von den
     * NLS-Einstellungen der Sitzung abhängen: die ISO-Woche, der Wochentag
     * als Abstand zum Montag der ISO-Woche.
     */
    public String sql(String column) {
        switch (this) {
            case OHNE:
                return "TO_CHAR(" + column + ", 'YYYY-MM-DD HH24:MI:SS')";
            case STUNDE:
                return "TO_CHAR(TRUNC(" + column + ", 'HH24'), 'YYYY-MM-DD HH24:MI')";
            case TAG:
                return "TO_CHAR(TRUNC(" + column + ", 'DD'), 'YYYY-MM-DD')";
            case WOCHE:
                return "TO_CHAR(" + column + ", 'IYYY\"-W\"IW')";
            case MONAT:
                return "TO_CHAR(TRUNC(" + column + ", 'MM'), 'YYYY-MM')";
            case QUARTAL:
                return "TO_CHAR(" + column + ", 'YYYY\"-Q\"Q')";
            case JAHR:
                return "TO_CHAR(TRUNC(" + column + ", 'YYYY'), 'YYYY')";
            case MONAT_IM_JAHR:
                return "TO_CHAR(" + column + ", 'MM')";
            default:
                return "TO_CHAR(TRUNC(" + column + ") - TRUNC(" + column + ", 'IW') + 1)";
        }
    }

    /**
     * Kürzt den Text eines Zeitpunkts, wie das Grid ihn zeigt
     * ({@code yyyy-MM-dd} oder {@code yyyy-MM-dd HH:mm:ss[.SSS]}), auf dieses
     * Raster – derselbe Text, den {@link #sql} in der Datenbank bildet. Was sich
     * nicht lesen lässt, bleibt, wie es ist.
     */
    public String cut(String text) {
        String t = text == null ? "" : text.trim();
        switch (this) {
            case OHNE:
                // ein reines Datum steht im Grid ohne Uhrzeit, in der Datenbank mit Mitternacht
                return t.length() == 10 ? t + " 00:00:00" : t.length() > 19 ? t.substring(0, 19) : t;
            case STUNDE:
                if (t.length() == 10) {
                    return t + " 00:00";
                }
                return t.length() >= 13 ? t.substring(0, 13) + ":00" : t;
            case TAG:
                return t.length() > 10 ? t.substring(0, 10) : t;
            case MONAT:
                return t.length() > 7 ? t.substring(0, 7) : t;
            case JAHR:
                return t.length() > 4 ? t.substring(0, 4) : t;
            case MONAT_IM_JAHR:
                return t.length() >= 7 && t.charAt(4) == '-' ? t.substring(5, 7) : t;
            default:
                LocalDate d = date(t);
                if (d == null) {
                    return t;
                }
                if (this == QUARTAL) {
                    return String.format(Locale.ROOT, "%04d-Q%d", d.getYear(), (d.getMonthValue() - 1) / 3 + 1);
                }
                if (this == WOCHE) {
                    return String.format(Locale.ROOT, "%04d-W%02d", d.get(IsoFields.WEEK_BASED_YEAR),
                            d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
                }
                return String.valueOf(d.getDayOfWeek().getValue());
        }
    }

    private static LocalDate date(String t) {
        if (t.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(t.substring(0, 10));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * Die Beschriftung eines Schlüssels: Zyklen mit Namen („Mär", „Mi"),
     * Wochen und Quartale lesbar („2024 KW 07", „2024 Q1"), sonst der Schlüssel selbst.
     */
    public String label(String key) {
        if (key == null) {
            return null;
        }
        try {
            switch (this) {
                case MONAT_IM_JAHR:
                    return MONTHS[Integer.parseInt(key.trim()) - 1];
                case WOCHENTAG:
                    return DAYS[DayOfWeek.of(Integer.parseInt(key.trim())).getValue() - 1];
                case WOCHE:
                    return key.length() == 8 && key.charAt(5) == 'W' ? key.substring(0, 4) + " KW " + key.substring(6) : key;
                case QUARTAL:
                    return key.length() == 7 && key.charAt(5) == 'Q' ? key.substring(0, 4) + " Q" + key.substring(6) : key;
                default:
                    return key;
            }
        } catch (RuntimeException ex) {
            return key;
        }
    }

    @Override
    public String toString() {
        return label;
    }
}
