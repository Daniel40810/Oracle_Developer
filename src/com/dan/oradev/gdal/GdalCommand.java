package com.dan.oradev.gdal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ein GDAL-Aufruf: Installation, Programm und Argumente. Was geheim ist (das
 * Passwort im Verbindungsstring), wird angemeldet und erscheint in jeder
 * Anzeige und in jeder Ausgabezeile als {@code ***}.
 */
public final class GdalCommand {

    /** So steht ein Geheimnis in Anzeige und Protokoll. */
    public static final String MASK = "***";

    private final GdalInstall install;
    private final String program;
    private final List<String> args = new ArrayList<String>();
    private final List<String> secrets = new ArrayList<String>();

    public GdalCommand(GdalInstall install, String program) {
        if (install == null || program == null || program.isEmpty()) {
            throw new IllegalArgumentException("Installation und Programm sind Pflicht");
        }
        this.install = install;
        this.program = program;
    }

    public GdalCommand arg(String... values) {
        for (String v : values) {
            args.add(v == null ? "" : v);
        }
        return this;
    }

    /** Meldet einen Text als geheim an; leere Texte zählen nicht. */
    public GdalCommand secret(String value) {
        if (value != null && !value.isEmpty()) {
            secrets.add(value);
        }
        return this;
    }

    public GdalInstall getInstall() { return install; }
    public String getProgram() { return program; }
    public List<String> getArgs() { return Collections.unmodifiableList(args); }
    public boolean hasSecrets() { return !secrets.isEmpty(); }

    /** Die Befehlszeile für den Prozess, mit allem, was geheim ist. Nie anzeigen. */
    public List<String> commandLine() {
        List<String> out = install.command(program);
        out.addAll(args);
        return out;
    }

    /** Ersetzt jedes angemeldete Geheimnis im Text. */
    public String mask(String text) {
        String out = text == null ? "" : text;
        for (String s : secrets) {
            out = out.replace(s, MASK);
        }
        return out;
    }

    /** Der Aufruf zum Lesen: Programmname und Argumente, Geheimes maskiert. */
    public String display() {
        StringBuilder sb = new StringBuilder(program);
        for (String a : args) {
            sb.append(' ').append(quote(mask(a)));
        }
        return sb.toString();
    }

    /** Setzt ein Argument in Anführungszeichen, wenn es Leerzeichen oder Sonderzeichen enthält. */
    static String quote(String arg) {
        if (!arg.isEmpty() && arg.matches("[\\w./:=\\\\@,+*%~-]+")) {
            return arg;
        }
        return '"' + arg.replace("\"", "\\\"") + '"';
    }

    @Override
    public String toString() {
        return display();
    }
}
