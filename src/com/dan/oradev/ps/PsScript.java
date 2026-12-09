package com.dan.oradev.ps;

import com.dan.oradev.editor.SqlEditor;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Ein PowerShell-Skript im Editor: Text, Datei und der Stand beim letzten Speichern. */
public final class PsScript {

    private final String id;
    private final int number;
    private final SqlEditor editor = new SqlEditor(new PsTokenizer());
    private File file;
    private Charset charset = StandardCharsets.UTF_8;
    private boolean bom = true;
    private String savedText = "";

    PsScript(String id, int number) {
        this.id = id;
        this.number = number;
    }

    public String getId() { return id; }
    public int getNumber() { return number; }
    public SqlEditor getEditor() { return editor; }
    public File getFile() { return file; }
    void setFile(File file) { this.file = file; }

    /** Kodierung der Datei; neue Skripte werden als UTF-8 mit BOM gespeichert, damit Windows PowerShell Umlaute richtig liest. */
    public Charset getCharset() { return charset; }
    public boolean hasBom() { return bom; }

    void setEncoding(Charset charset, boolean bom) {
        this.charset = charset;
        this.bom = bom;
    }

    /** Name ohne Änderungsmarke: Dateiname oder „PS n". */
    public String getName() {
        return file != null ? file.getName() : "PS " + number;
    }

    /** Tab-Titel; ungespeicherte Änderungen tragen einen Stern davor. */
    public String getTitle() {
        return isDirty() ? "* " + getName() : getName();
    }

    public boolean isDirty() {
        return !editor.getText().equals(savedText);
    }

    void markSaved() {
        savedText = editor.getText();
    }

    /** Setzt den Text als gespeicherten Stand (frisch geladene Datei). */
    void load(String text) {
        editor.setText(text);
        editor.setCaretPosition(0);
        savedText = editor.getText();
    }
}
