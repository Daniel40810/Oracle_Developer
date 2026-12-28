package com.dan.oradev.space;

import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.UserCatalog;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Wo in den Dateien eines Tablespace etwas liegt. Eine Datei lässt sich nur hinten kürzen, bis zum letzten belegten Stück;
 * freier Platz zwischen den Objekten bleibt.
 */
final class SpaceMap {

    /** Auflösung des Bildes. */
    static final int BINS = 400;
    /** Kleiner macht Oracle eine Datei nicht sinnvoll: Kopf und ein erstes Stück müssen hineinpassen. */
    static final long FLOOR_MB = 5;

    /** Der Inhalt einer Datei, ohne den Papierkorb: Wo der liegt, verrät Oracle nicht. */
    static final class Strip {
        final SpaceFacts.TsFile file;
        private final double mbPerBlock;
        /** Belegter Anteil je Abschnitt. */
        final double[] used = new double[BINS];
        double usedMb;
        private long end;
        /** Was am weitesten hinten liegt. */
        private String last;

        Strip(SpaceFacts.TsFile file, int blockSize) {
            this.file = file;
            this.mbPerBlock = blockSize / 1048576.0;
        }

        private void add(long block, long blocks, String object) {
            double mb = blocks * mbPerBlock;
            long to = block + blocks - 1;
            usedMb += mb;
            if (to > end) {
                end = to;
                last = object;
            }
            // Anteil je Abschnitt
            double per = file.mb / BINS;
            double from = (block - 1) * mbPerBlock;
            double until = from + mb;
            for (int i = (int) Math.max(0, Math.min(BINS - 1, from / per)); i < BINS && i * per < until; i++) {
                double part = Math.min(until, (i + 1) * per) - Math.max(from, i * per);
                if (part > 0) {
                    used[i] += part / per;
                }
            }
        }

        /** Auf so viele MB lässt sie sich kürzen, wenn weiter hinten nichts aus dem Papierkorb liegt. */
        long target(long reserveMb) {
            return Math.max(FLOOR_MB, (long) Math.ceil(end * mbPerBlock) + reserveMb);
        }

        /** So viele MB gewinnt man; 0: nichts zu holen. */
        double gain(long reserveMb) {
            double g = file.mb - target(reserveMb);
            return g < 1 ? 0 : g;
        }

        /** Das Objekt am Ende oder {@code null}, wenn die Datei leer ist. */
        String blocker() {
            return last;
        }
    }

    final Map<Integer, Strip> strips = new LinkedHashMap<Integer, Strip>();
    /**
     * Gelöschte Objekte, die noch im Papierkorb liegen. {@code DBA_EXTENTS} und {@code DBA_FREE_SPACE} tun so, als wäre ihr Platz
     * frei; {@code RESIZE} scheitert trotzdem an ihnen.
     */
    int trashObjects;
    double trashMb;

    private SpaceMap() { }

    static SpaceMap read(Connection con, SpaceFacts f) throws SQLException {
        SpaceMap m = new SpaceMap();
        for (SpaceFacts.TsFile x : f.files) {
            m.strips.put(x.id, new Strip(x, f.getBlockSize()));
        }
        try (Statement st = con.createStatement()) {
            st.setFetchSize(2000);
            try (ResultSet rs = st.executeQuery("SELECT file_id, block_id, blocks, owner, segment_name, segment_type FROM dba_extents WHERE tablespace_name = " + Sql.lit(f.name))) {
                while (rs.next()) {
                    Strip s = m.strips.get(Integer.parseInt(rs.getString(1).trim()));
                    if (s == null) {
                        continue;
                    }
                    s.add(Long.parseLong(rs.getString(2).trim()), Long.parseLong(rs.getString(3).trim()), rs.getString(4) + "." + rs.getString(5) + " (" + kind(rs.getString(6)) + ")");
                }
            }
        }
        double[] bin = trash(con, f);
        m.trashObjects = (int) bin[0];
        m.trashMb = bin[1];
        return m;
    }

    /** Zahl und Größe (MB) der gelöschten Objekte dieses Tablespace, die noch im Papierkorb liegen. */
    static double[] trash(Connection con, SpaceFacts f) throws SQLException {
        String[] r = UserCatalog.rows(con, "SELECT COUNT(*), NVL(SUM(space), 0) FROM dba_recyclebin WHERE ts_name = " + Sql.lit(f.name), 2).get(0);
        return new double[] {SpaceFacts.number(r[0]), SpaceFacts.number(r[1]) * f.getBlockSize() / 1048576};
    }

    /** Eine Segmentart auf Deutsch. */
    static String kind(String type) {
        String t = type == null ? "" : type;
        return t.startsWith("TABLE") || t.equals("NESTED TABLE") ? "Tabelle" : t.startsWith("INDEX") ? "Index" : t.equals("LOBINDEX") ? "LOB-Index" : t.startsWith("LOB") ? "LOB"
                : t.equals("CLUSTER") ? "Cluster" : t;
    }
}
