package com.dan.oradev.raster;

/** Verweis auf ein GeoRaster: seine Rasterdatentabelle und seine Nummer darin. Beides zusammen ist eindeutig. */
public final class RasterRef {

    private final String rdt;
    private final long rasterId;

    public RasterRef(String rdt, long rasterId) {
        this.rdt = rdt == null ? "" : rdt.trim();
        this.rasterId = rasterId;
    }

    public String getRdt() { return rdt; }
    public long getRasterId() { return rasterId; }

    /** {@code true}, wenn der Name der Tabelle ein einfacher Oracle-Name ist und die Nummer gesetzt. */
    public boolean isValid() {
        return RasterTarget.isName(rdt) && rasterId >= 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RasterRef && ((RasterRef) o).rdt.equalsIgnoreCase(rdt) && ((RasterRef) o).rasterId == rasterId;
    }

    @Override
    public int hashCode() {
        return rdt.toUpperCase(java.util.Locale.ROOT).hashCode() * 31 + Long.hashCode(rasterId);
    }

    /** Etwa „GR_SIMPLE_RDT · 3". */
    @Override
    public String toString() {
        return rdt + " · " + rasterId;
    }
}
