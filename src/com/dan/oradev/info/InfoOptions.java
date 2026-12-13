package com.dan.oradev.info;

/**
 * Was in eine Claude-Info soll: Schema, ob es das eigene ist, Umfänge und die
 * Angaben zur Verbindung. Passwörter kommen hier nie vor.
 */
public final class InfoOptions {

    /** Beispielzeilen je Tabelle, wenn das Häkchen gesetzt ist. */
    public static final int SAMPLE_ROWS = 3;
    /** Beispielwerte werden in der Datenbank auf so viele Zeichen gekürzt. */
    public static final int SAMPLE_CHARS = 200;
    /** Höchstens so viele Tabellen bekommen Beispielzeilen. */
    public static final int SAMPLE_TABLES = 150;

    private final String owner;
    private final boolean own;
    private boolean bodies;
    private boolean samples;
    private String project = "";
    private String task = "";
    private String profileName = "";
    private String connection = "";
    private long createdAt = System.currentTimeMillis();

    /**
     * @param owner das Schema
     * @param own   {@code true}, wenn es das Schema der Anmeldung ist (USER_-Sichten, Rechte vollständig)
     */
    public InfoOptions(String owner, boolean own) {
        this.owner = owner;
        this.own = own;
    }

    public String getOwner() { return owner; }
    public boolean isOwn() { return own; }

    /** Bodies von Packages und Typen sowie Prozeduren und Funktionen ganz mitnehmen. */
    public boolean isBodies() { return bodies; }
    public InfoOptions setBodies(boolean bodies) {
        this.bodies = bodies;
        return this;
    }

    /** Je Tabelle bis zu {@link #SAMPLE_ROWS} Zeilen aus den Daten lesen. */
    public boolean isSamples() { return samples; }
    public InfoOptions setSamples(boolean samples) {
        this.samples = samples;
        return this;
    }

    /** Projektname aus dem Feld „Auftrag“ (darf leer sein). */
    public String getProject() { return project; }
    public InfoOptions setProject(String project) {
        this.project = project == null ? "" : project.trim();
        return this;
    }

    /** Ziel des Projekts in ein paar Sätzen (darf leer sein). */
    public String getTask() { return task; }
    public InfoOptions setTask(String task) {
        this.task = task == null ? "" : task.trim();
        return this;
    }

    public String getProfileName() { return profileName; }
    public InfoOptions setProfileName(String profileName) {
        this.profileName = profileName == null ? "" : profileName;
        return this;
    }

    /** Verbindung als Text, z. B. {@code localhost:1521/PDBORCL} – ohne Passwort. */
    public String getConnection() { return connection; }
    public InfoOptions setConnection(String connection) {
        this.connection = connection == null ? "" : connection;
        return this;
    }

    private InfoSnapshot baseline;
    private boolean changesOnly;

    /** Schnappschuss einer früheren Claude-Info, mit dem verglichen wird; {@code null}: ohne Vergleich. */
    public InfoSnapshot getBaseline() { return baseline; }
    public InfoOptions setBaseline(InfoSnapshot baseline) {
        this.baseline = baseline;
        return this;
    }

    /** Kurzfassung: nur Steckbrief, Änderungen und die neuen und geänderten Objekte (braucht einen Vergleich). */
    public boolean isChangesOnly() { return changesOnly && baseline != null; }
    public InfoOptions setChangesOnly(boolean changesOnly) {
        this.changesOnly = changesOnly;
        return this;
    }

    public long getCreatedAt() { return createdAt; }
    public InfoOptions setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
        return this;
    }
}
