package com.dan.oradev.space;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCatalog;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Gibt den freien Platz am Ende der Dateien eines Tablespace an die Festplatte zurück. */
public final class SpaceShrink extends StepRun {

    private final SpaceFacts facts;
    private final List<SpaceFacts.TsFile> files;
    private final boolean purge;
    private final long reserveMb;
    private SpaceMap map;
    private double gained;

    /**
     * @param files     welche Dateien
     * @param purge     vorher den Papierkorb dieses Tablespace leeren
     * @param reserveMb so viel bleibt hinter dem letzten Stück frei; bei einem temporären behält er so viel
     */
    SpaceShrink(SpaceFacts facts, List<SpaceFacts.TsFile> files, boolean purge, long reserveMb) {
        this.facts = facts;
        this.files = files;
        this.purge = purge;
        this.reserveMb = reserveMb;
        build();
    }

    @Override
    protected List<char[]> secrets() {
        return Collections.emptyList();
    }

    /** So viele MB sind zurück. */
    public double getGained() { return gained; }

    static String purgeSql(SpaceFacts f) {
        return "PURGE TABLESPACE " + GrantScript.ident(f.name);
    }

    static String resizeSql(SpaceFacts.TsFile f, long mb) {
        return "ALTER DATABASE DATAFILE " + Sql.lit(f.path) + " RESIZE " + SpacePlan.bytes(mb);
    }

    static String tempSql(SpaceFacts f, long keepMb) {
        return "ALTER TABLESPACE " + GrantScript.ident(f.name) + " SHRINK SPACE KEEP " + SpacePlan.bytes(keepMb);
    }

    /** Die Anweisungen nach dem Stand der Vorschau. */
    static List<String> statements(SpaceFacts f, SpaceMap map, List<SpaceFacts.TsFile> files, boolean purge, long reserveMb) {
        List<String> l = new ArrayList<String>();
        if (f.isTemporary()) {
            l.add(tempSql(f, reserveMb));
            return l;
        }
        if (purge) {
            l.add(purgeSql(f));
        }
        for (SpaceFacts.TsFile x : files) {
            l.add(resizeSql(x, map.strips.get(x.id).target(reserveMb)));
        }
        return l;
    }

    private void build() {
        if (facts.isTemporary()) {
            add("Platz in " + facts.name + " zurückgeben", false, () -> {
                exec(tempSql(facts, reserveMb));
                double now = SpaceFacts.number(UserCatalog.rows(con, "SELECT ROUND(SUM(bytes) / 1048576, 1) FROM dba_temp_files WHERE tablespace_name = " + Sql.lit(facts.name), 1).get(0)[0]);
                gained = Math.max(0, facts.sizeMb() - now);
                return gained < 1 ? "nichts frei geworden; es sortiert gerade jemand darin" : "von " + Drive.size(facts.sizeMb()) + " auf " + Drive.size(now);
            });
            return;
        }
        if (purge) {
            add("Papierkorb leeren", true, () -> {
                exec(purgeSql(facts));
                return null;
            });
        }
        add("Nachmessen, wie weit es geht", false, () -> {
            map = SpaceMap.read(con, facts);
            return null;
        });
        for (final SpaceFacts.TsFile x : files) {
            add(x.leaf(), files.size() > 1, () -> resize(x));
        }
    }

    private String resize(SpaceFacts.TsFile x) throws SQLException {
        if (map == null) {
            map = SpaceMap.read(con, facts);
        }
        SpaceMap.Strip s = map.strips.get(x.id);
        long to = s.target(reserveMb);
        if (s.gain(reserveMb) == 0) {
            return "bleibt; am Ende liegt " + s.blocker();
        }
        try {
            exec(resizeSql(x, to));
        } catch (SQLException ex) {
            if (!inTheWay(ex)) {
                throw ex;
            }
            if (map.trashObjects > 0) {
                return feel(x, to);
            }
            // beim nächsten Versuch neu messen
            map = null;
            throw new SQLException("Inzwischen liegt weiter hinten wieder etwas. Nochmal versuchen misst neu. (ORA-03297)", ex.getSQLState(), 3297, ex);
        }
        gained += x.mb - to;
        return "von " + Drive.size(x.mb) + " auf " + Drive.size(to);
    }

    private static boolean inTheWay(SQLException ex) {
        return ex.getErrorCode() == 3297 || String.valueOf(ex.getMessage()).contains("ORA-03297");
    }

    /**
     * Etwas aus dem Papierkorb liegt im Weg, und wo, verrät Oracle nicht. Ein abgelehntes {@code RESIZE} ändert nichts, also
     * tastet sich der Lauf heran: immer in die Mitte zwischen „zu klein“ und „passt“.
     *
     * @param no diese Größe ist zu klein
     */
    private String feel(SpaceFacts.TsFile x, long no) throws SQLException {
        long yes = (long) Math.ceil(x.mb);
        boolean moved = false;
        while (yes - no > Math.max(1, yes / 1000)) {
            long half = (yes + no) / 2;
            try {
                exec(resizeSql(x, half));
                yes = half;
                moved = true;
            } catch (SQLException ex) {
                if (!inTheWay(ex)) {
                    throw ex;
                }
                no = half;
            }
        }
        if (!moved) {
            return "bleibt; am Ende liegt etwas aus dem Papierkorb";
        }
        gained += x.mb - yes;
        return "von " + Drive.size(x.mb) + " auf " + Drive.size(yes) + "; davor liegt etwas aus dem Papierkorb";
    }
}
