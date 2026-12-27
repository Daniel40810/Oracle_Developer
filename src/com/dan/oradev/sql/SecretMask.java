package com.dan.oradev.sql;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ersetzt Passwörter in SQL-Text durch {@code ***}: hinter {@code IDENTIFIED BY} (auch {@code VALUES} und
 * {@code REPLACE}), im Aufruf {@code manage_user('NAME', '…')}, in benannten Parametern wie
 * {@code p_password => '…'} und in {@code CONNECT benutzer/…}. Historie, Ausgabe und Exporte zeigen nur den
 * maskierten Text; ausgeführt wird immer das Original.
 *
 * <p>Platzhalter ({@code <<PASSWORT>>}, {@code &pw}, {@code :pw}) und zusammengesetzter Text in PL/SQL
 * ({@code 'IDENTIFIED BY "' || p_pw || '"'}) bleiben stehen: dort steht kein Passwort.</p>
 */
public final class SecretMask {

    public static final String MASK = "***";

    private static final String TOKEN = "\"[^\"\\n]*\"|[^\\s;,()'\"]+";
    private static final Pattern IDENTIFIED = Pattern.compile("(?i)(\\bIDENTIFIED\\s+BY\\s+)(" + TOKEN + ")");
    private static final Pattern VALUES = Pattern.compile("(?i)(\\bIDENTIFIED\\s+BY\\s+VALUES\\s+)'(?:[^']|'')*'");
    private static final Pattern REPLACE = Pattern.compile("(?i)(\\bIDENTIFIED\\s+BY\\s+(?:" + TOKEN + ")\\s+REPLACE\\s+)(" + TOKEN + ")");
    private static final Pattern MANAGE_USER = Pattern.compile("(?i)(\\bmanage_user\\s*\\(\\s*(?:\\w+\\s*=>\\s*)?"
            + "(?:'(?:[^']|'')*'|[\\w$#.:]+)\\s*,\\s*(?:\\w+\\s*=>\\s*)?)'(?:[^']|'')+'");
    private static final Pattern NAMED = Pattern.compile("(?i)(\\b\\w*(?:passwor[dt]|kennwort|pwd)\\w*\\s*=>\\s*)'(?:[^']|'')+'");
    private static final Pattern CONNECT = Pattern.compile("(?im)(^[ \\t]*CONN(?:ECT)?[ \\t]+[^\\s/@]+/)(\"[^\"\\n]*\"|[^\\s@]+)");

    private SecretMask() { }

    /** Der Text ohne Passwörter; derselbe Text, wenn keins darin steht. */
    public static String mask(String sql) {
        if (sql == null || sql.isEmpty()) {
            return sql;
        }
        String low = sql.toLowerCase(Locale.ROOT);
        String out = sql;
        if (low.contains("identified")) {
            out = token(REPLACE, out);
            out = VALUES.matcher(out).replaceAll("$1'" + MASK + "'");
            out = token(IDENTIFIED, out);
        }
        if (low.contains("manage_user")) {
            out = MANAGE_USER.matcher(out).replaceAll("$1'" + MASK + "'");
        }
        if (low.contains("=>")) {
            out = NAMED.matcher(out).replaceAll("$1'" + MASK + "'");
        }
        if (low.contains("conn")) {
            out = token(CONNECT, out);
        }
        return out;
    }

    private static String token(Pattern p, String text) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer(text.length());
        while (m.find()) {
            String t = m.group(2);
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + (keeps(t) ? t : MASK)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Kein Passwort: Schlüsselwort, Platzhalter, Bindevariable oder zusammengesetzter Text. */
    private static boolean keeps(String t) {
        return t.equals(MASK) || t.equalsIgnoreCase("VALUES") || t.startsWith("<<") || t.startsWith("&") || t.startsWith(":")
                || t.startsWith("||") || (t.startsWith("\"'") && t.contains("||"));
    }
}
