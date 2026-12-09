package com.dan.oradev.snip;

import com.dan.oradev.store.AppPaths;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Die Bausteine: mitgelieferte aus dem Programm, eigene als Dateien im
 * Ordner {@code snippets} des Datenordners. Bei einer eigenen Datei gilt eine
 * Kommentarzeile ganz oben als Beschreibung.
 */
public final class SnippetStore {

    private final File dir;

    public SnippetStore() {
        this(AppPaths.file("snippets"));
    }

    public SnippetStore(File dir) {
        this.dir = dir;
    }

    public File getDirectory() { return dir; }

    /**
     * Die mitgelieferten Bausteine: erst SQL, dann PowerShell, jeweils nach
     * Gruppen. Was etwas verändert, trägt -WhatIf oder steht als Text da und
     * läuft erst, wenn es ausgeführt wird.
     */
    static List<Snippet> builtIn() {
        List<Snippet> out = new ArrayList<Snippet>(SqlSnippets.all());
        out.addAll(PsSnippets.all());
        return out;
    }

    /** Alle Bausteine: erst die eigenen nach Namen, dann die mitgelieferten. */
    public List<Snippet> list() {
        List<Snippet> out = new ArrayList<Snippet>();
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                Snippet s = read(f);
                if (s != null) {
                    out.add(s);
                }
            }
        }
        Collections.sort(out, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        out.addAll(builtIn());
        return out;
    }

    private static Snippet read(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        Snippet.Language lang = n.endsWith(".ps1") ? Snippet.Language.POWERSHELL : n.endsWith(".sql") ? Snippet.Language.SQL : null;
        if (lang == null || !f.isFile()) {
            return null;
        }
        try {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            String first = text.split("\n", 2)[0].trim();
            String mark = lang == Snippet.Language.SQL ? "--" : "#";
            String description = first.startsWith(mark) ? first.substring(mark.length()).trim() : "Eigener Schnipsel";
            String name = f.getName().substring(0, f.getName().length() - lang.getExtension().length());
            return new Snippet(name, lang, description, text, f);
        } catch (IOException ex) {
            return null;
        }
    }

    /** Dateiname aus einem Namen: Buchstaben, Ziffern, Leerzeichen, Punkt, Strich und Unterstrich bleiben. */
    static String fileName(String name) {
        String t = name.trim().replaceAll("[^\\p{L}\\p{N} ._-]", "_").replaceAll("\\s+", " ");
        while (t.startsWith(".")) {
            t = t.substring(1);
        }
        return t.length() > 60 ? t.substring(0, 60).trim() : t;
    }

    /**
     * Speichert einen eigenen Baustein; ein vorhandener gleichen Namens wird ersetzt.
     *
     * @return der gespeicherte Baustein
     */
    public Snippet save(String name, Snippet.Language language, String text) throws IOException {
        String base = fileName(name);
        if (base.isEmpty()) {
            throw new IOException("Der Name enthält kein verwendbares Zeichen");
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Ordner nicht anlegbar: " + dir);
        }
        File f = new File(dir, base + language.getExtension());
        String body = text.endsWith("\n") ? text : text + "\n";
        try {
            Files.write(f.toPath(), body.getBytes(StandardCharsets.UTF_8));
        } catch (java.nio.file.InvalidPathException ex) {
            throw new IOException("Der Name lässt sich auf diesem System nicht als Dateiname verwenden", ex);
        }
        return read(f);
    }

    /** Löscht einen eigenen Baustein; mitgelieferte bleiben. */
    public boolean delete(Snippet snippet) {
        if (!snippet.isOwn() || !dir.equals(snippet.getFile().getParentFile())) {
            return false;
        }
        try {
            return Files.deleteIfExists(snippet.getFile().toPath());
        } catch (IOException ex) {
            return false;
        }
    }
}
