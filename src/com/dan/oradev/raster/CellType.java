package com.dan.oradev.raster;

import java.util.Locale;

/** Der Zelltyp eines Rasters: Breite in Bytes, mit oder ohne Vorzeichen, ganzzahlig oder Gleitkomma. */
public enum CellType {

    U8("8BIT_U", "Byte", 1, false, false),
    S8("8BIT_S", "Int8", 1, true, false),
    U16("16BIT_U", "UInt16", 2, false, false),
    S16("16BIT_S", "Int16", 2, true, false),
    U32("32BIT_U", "UInt32", 4, false, false),
    S32("32BIT_S", "Int32", 4, true, false),
    F32("32BIT_REAL", "Float32", 4, true, true),
    F64("64BIT_REAL", "Float64", 8, true, true);

    private final String oracleName;
    private final String gdalName;
    private final int bytes;
    private final boolean signed;
    private final boolean real;

    CellType(String oracleName, String gdalName, int bytes, boolean signed, boolean real) {
        this.oracleName = oracleName;
        this.gdalName = gdalName;
        this.bytes = bytes;
        this.signed = signed;
        this.real = real;
    }

    /** Der Name in den Metadaten von Oracle, etwa {@code 32BIT_REAL}. */
    public String oracleName() { return oracleName; }
    /** Der Name bei GDAL, etwa {@code Float32}. */
    public String gdalName() { return gdalName; }
    public int bytes() { return bytes; }
    public boolean isSigned() { return signed; }
    public boolean isReal() { return real; }

    /**
     * Der Zelltyp zu einer Angabe von Oracle. Tiefen unter 8 Bit (1BIT, 2BIT,
     * 4BIT) werden beim Lesen als 8BIT_U angefordert und gelten hier als solche.
     *
     * @return der Typ oder {@code null}, wenn die Angabe unbekannt ist
     */
    public static CellType ofOracle(String name) {
        String n = name == null ? "" : name.trim().toUpperCase(Locale.ROOT);
        if (n.equals("1BIT") || n.equals("2BIT") || n.equals("4BIT")) {
            return U8;
        }
        for (CellType t : values()) {
            if (t.oracleName.equals(n)) {
                return t;
            }
        }
        return null;
    }

    /** {@code true}, wenn Oracle die Zellen in weniger als einem Byte ablegt. */
    public static boolean isSubByte(String oracleName) {
        String n = oracleName == null ? "" : oracleName.trim().toUpperCase(Locale.ROOT);
        return n.equals("1BIT") || n.equals("2BIT") || n.equals("4BIT");
    }

    /** Der Zelltyp zu einem Namen von GDAL; unbekannte Namen ergeben {@code null}. */
    public static CellType ofGdal(String name) {
        for (CellType t : values()) {
            if (t.gdalName.equalsIgnoreCase(name == null ? "" : name.trim())) {
                return t;
            }
        }
        return null;
    }
}
