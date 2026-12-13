package com.dan.oradev.meta;

/** Ein Knoten des Schemabaums unterhalb einer verbundenen Verbindung. */
public final class CatalogNode {

    /** Art des Knotens. */
    public enum Kind {
        /** Sammelknoten einer Objektart, z. B. „Tabellen". */
        CATEGORY,
        /** Ein einzelnes Datenbankobjekt. */
        OBJECT,
        /** Sammelknoten „Andere Benutzer". */
        USERS,
        /** Ein anderes Schema. */
        SCHEMA,
        /** Hinweiszeile („lädt …", Fehlermeldung, „keine Einträge"). */
        INFO,
        /** Sammelknoten „Oracle Text" mit den Arten der Text-Objekte darunter. */
        TEXT
    }

    private final Kind kind;
    private final String profileId;
    private final String owner;
    private final String type;
    private final String name;
    private boolean loaded;
    private boolean invalid;
    private boolean spatial;
    private boolean maintained;
    private int count = -1;
    private String note;

    public CatalogNode(Kind kind, String profileId, String owner, String type, String name) {
        this.kind = kind;
        this.profileId = profileId;
        this.owner = owner;
        this.type = type;
        this.name = name;
    }

    public Kind getKind() { return kind; }
    public String getProfileId() { return profileId; }
    public String getOwner() { return owner; }

    /** Objektart wie in {@code ALL_OBJECTS.OBJECT_TYPE}; bei Sammelknoten die Art ihrer Kinder. */
    public String getType() { return type; }
    public String getName() { return name; }

    public boolean isLoaded() { return loaded; }
    public void setLoaded(boolean loaded) { this.loaded = loaded; }
    public boolean isInvalid() { return invalid; }
    public void setInvalid(boolean invalid) { this.invalid = invalid; }

    /** Tabelle oder View mit einer {@code SDO_GEOMETRY}-Spalte. */
    public boolean isSpatial() { return spatial; }
    public void setSpatial(boolean spatial) { this.spatial = spatial; }

    /** Von Oracle gepflegtes Schema (SYS, MDSYS …). */
    public boolean isMaintained() { return maintained; }
    public void setMaintained(boolean maintained) { this.maintained = maintained; }

    public void setCount(int count) { this.count = count; }

    /** Kurzer Zusatz hinter dem Namen im Baum, z. B. die Art einer Präferenz; {@code null} für keinen. */
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note == null || note.trim().isEmpty() ? null : note.trim(); }

    /** Text der Zeile im Baum. */
    public String label() {
        if (kind == Kind.CATEGORY && count >= 0) {
            return name + " (" + count + ")";
        }
        return name;
    }

    /** Eindeutiger Schlüssel eines Objekts über alle Verbindungen. */
    public String key() {
        return profileId + ":" + owner + "." + type + "." + name;
    }

    @Override
    public String toString() {
        return label();
    }
}
