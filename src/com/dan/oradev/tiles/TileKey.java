package com.dan.oradev.tiles;

/** Eine Kachel: Zoomstufe und Spalte/Zeile im Raster dieser Stufe (Ursprung oben links). */
public final class TileKey {

    private final int z;
    private final int x;
    private final int y;

    public TileKey(int z, int x, int y) {
        this.z = z;
        this.x = x;
        this.y = y;
    }

    public int getZ() { return z; }
    public int getX() { return x; }
    public int getY() { return y; }

    /** {@code true}, wenn es die Kachel in ihrer Stufe gibt. */
    public boolean isValid() {
        int n = 1 << z;
        return z >= 0 && z <= 30 && x >= 0 && y >= 0 && x < n && y < n;
    }

    /** Die Kachel, in der diese {@code levels} Stufen gröber liegt. */
    public TileKey ancestor(int levels) {
        return new TileKey(z - levels, x >> levels, y >> levels);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof TileKey)) {
            return false;
        }
        TileKey k = (TileKey) o;
        return k.z == z && k.x == x && k.y == y;
    }

    @Override
    public int hashCode() {
        return (z * 31 + x) * 1_000_003 + y;
    }

    @Override
    public String toString() {
        return z + "/" + x + "/" + y;
    }
}
