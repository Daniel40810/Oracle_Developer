package com.dan.oradev.user;

import com.dan.oradev.report.PdfFont;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Erzeugt Passwörter für neue Benutzer und prüft selbst gewählte. */
public final class PasswordMaker {

    /** Länge eines erzeugten Passworts. */
    public static final int LENGTH = 20;
    /** Mehr nimmt Oracle bis 21c nicht an. */
    public static final int MAX_BYTES = 30;
    /** Kürzere Passwörter lässt der Wizard nicht durch. */
    public static final int MIN = 8;

    /** Ohne 0, O, 1, l und I: Das Passwort steht im PDF und wird vielleicht abgetippt. */
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String ALL = UPPER + LOWER + DIGITS;

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordMaker() { }

    /**
     * Zufälliges Passwort: beginnt mit einem Buchstaben, enthält Groß- und Kleinbuchstaben, Ziffern und genau einen
     * Unterstrich. So geht es auch ohne Anführungszeichen, in einer Befehlszeile und bei GDAL.
     */
    public static char[] create() {
        while (true) {
            char[] pw = new char[LENGTH];
            for (int i = 0; i < LENGTH; i++) {
                pw[i] = ALL.charAt(RANDOM.nextInt(ALL.length()));
            }
            pw[4 + RANDOM.nextInt(LENGTH - 8)] = '_';
            if (Character.isLetter(pw[0]) && has(pw, UPPER) && has(pw, LOWER) && has(pw, DIGITS)) {
                return pw;
            }
        }
    }

    private static boolean has(char[] pw, String set) {
        for (char c : pw) {
            if (set.indexOf(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    /** Was an einem Passwort nicht geht; {@code null}, wenn es in Ordnung ist. */
    public static String problem(char[] pw, String userName) {
        if (pw == null || pw.length == 0) {
            return "Ein Passwort fehlt.";
        }
        String s = new String(pw);
        if (pw.length < MIN) {
            return "Das Passwort braucht mindestens " + MIN + " Zeichen.";
        }
        if (s.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return "Das Passwort ist zu lang: Oracle nimmt höchstens " + MAX_BYTES + " Bytes (ein Umlaut zählt zwei).";
        }
        if (s.indexOf('"') >= 0) {
            return "Ein Anführungszeichen (\") geht in einem Oracle-Passwort nicht.";
        }
        for (char c : pw) {
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return "Leerzeichen im Passwort gehen nicht gut: Bitte weglassen.";
            }
        }
        if (!PdfFont.printable(s).equals(s)) {
            return "Ein Zeichen im Passwort lässt sich im PDF nicht darstellen.";
        }
        if (userName != null && !userName.isEmpty() && s.equalsIgnoreCase(userName)) {
            return "Das Passwort darf nicht der Benutzername sein.";
        }
        return null;
    }
}
