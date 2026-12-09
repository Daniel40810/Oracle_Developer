package com.dan.oradev.snip;

import java.io.File;

/** Ein Textbaustein für PowerShell oder SQL. */
public final class Snippet {

    /** Sprache eines Bausteins. */
    public enum Language {
        POWERSHELL("PS", ".ps1"),
        SQL("SQL", ".sql");

        private final String badge;
        private final String extension;

        Language(String badge, String extension) {
            this.badge = badge;
            this.extension = extension;
        }

        public String getBadge() { return badge; }
        public String getExtension() { return extension; }
    }

    /** Kategorie der eigenen Bausteine. */
    public static final String OWN = "Eigene";

    private final String name;
    private final String category;
    private final Language language;
    private final String description;
    private final String text;
    private final File file;

    /**
     * @param file die Datei eines eigenen Bausteins oder {@code null} bei einem mitgelieferten
     */
    public Snippet(String name, Language language, String description, String text, File file) {
        this(name, file != null ? OWN : "Allgemein", language, description, text, file);
    }

    /**
     * @param category Gruppe, unter der der Baustein in Liste und Auswahl steht
     */
    public Snippet(String name, String category, Language language, String description, String text, File file) {
        this.category = category == null || category.isEmpty() ? "Allgemein" : category;
        this.name = name;
        this.language = language;
        this.description = description == null ? "" : description;
        this.text = text;
        this.file = file;
    }

    public String getName() { return name; }

    /** Gruppe wie „Abfragen“ oder „Sprache“; bei eigenen Bausteinen {@link #OWN}. */
    public String getCategory() { return category; }

    /**
     * {@code true} bei Ausdrücken, die mitten in eine Zeile gehören
     * (Funktionen, Formate, Hinweise): Ihr Text endet nicht mit einem Zeilenwechsel.
     */
    public boolean isInline() { return !text.endsWith("\n"); }
    public Language getLanguage() { return language; }
    public String getDescription() { return description; }
    public String getText() { return text; }
    public File getFile() { return file; }

    /** {@code true} bei eigenen Bausteinen; nur die lassen sich löschen. */
    public boolean isOwn() { return file != null; }

    @Override
    public String toString() {
        return name;
    }
}
