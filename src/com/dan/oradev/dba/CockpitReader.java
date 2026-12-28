package com.dan.oradev.dba;

import com.dan.oradev.space.Drive;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SecretMask;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.text.TextData;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Liest einen Abschnitt des Cockpits: erst über die DBA-Sichten, ohne die Rechte dafür über die eigenen. Für das Fenster und das
 * Werkzeug „cockpit“ des MCP-Servers. Scheitern gehört zum Ergebnis; eine Ausnahme wirft er nicht.
 */
public final class CockpitReader {

    /** Höchstens so viele Zeilen je Abschnitt. */
    public static final int MAX_ROWS = 5000;

    /** Was ein Abschnitt hergab. */
    public static final class Result {
        private final List<String[]> rows;
        private final boolean own;
        private final boolean hidden;
        private final String problem;
        private String hint;
        private String note;

        private Result(List<String[]> rows, boolean own, boolean hidden, String problem) {
            this.rows = rows;
            this.own = own;
            this.hidden = hidden;
            this.problem = problem;
        }

        /** Spalten wie in {@link CockpitSection#getColumns()}; nie {@code null}. */
        public List<String[]> getRows() { return rows; }

        /** Aus den eigenen Sichten, weil die Rechte für die DBA-Sichten fehlen. */
        public boolean isOwn() { return own; }

        /** Rechte fehlen, und auch der Ersatz geht nicht oder fehlt. */
        public boolean isHidden() { return hidden; }

        /** Ein Fehler, der nichts mit Rechten zu tun hat, oder {@code null}. */
        public String getProblem() { return problem; }

        /** Warum „Oracle Text“ nicht über die DBA-Sichten kam, obwohl sie lesbar sind, oder {@code null}. */
        public String getHint() { return hint; }

        /** Was der zweite Leseschritt von „Oracle Text“ nicht lesen konnte, oder {@code null}. */
        public String getNote() { return note; }
    }

    /** Das engste Laufwerk mit Datendateien. */
    public static final class Disk {
        private final Drive drive;
        private final double growthMb;

        private Disk(Drive drive, double growthMb) {
            this.drive = drive;
            this.growthMb = growthMb;
        }

        public Drive getDrive() { return drive; }

        /** So weit dürfen die Dateien darauf noch von selbst wachsen. */
        public double getGrowthMb() { return growthMb; }

        @Override
        public String toString() {
            return drive.getName() + " hat " + Drive.size(drive.getFreeMb()) + " frei, die Dateien dürfen darauf noch " + Drive.size(growthMb)
                    + " wachsen";
        }
    }

    private CockpitReader() { }

    /**
     * Liest einen Abschnitt.
     *
     * @param ownOnly gleich über die eigenen Sichten, weil feststeht, dass die DBA-Sichten nicht gehen
     */
    public static Result read(Connection con, SqlRunner.Watch watch, CockpitSection s, boolean ownOnly) {
        if (ownOnly) {
            return own(con, watch, s, null);
        }
        try {
            return complete(con, watch, s, TextData.rows(con, watch, s.getDbaSql(), MAX_ROWS), false, null);
        } catch (SQLException | RuntimeException | LinkageError ex) {
            OraError e = OraError.of(ex);
            if (!missingRights(e)) {
                return new Result(new ArrayList<String[]>(), false, false, e.firstLine());
            }
        }
        if (s.getOwnSql() == null) {
            return new Result(new ArrayList<String[]>(), true, true, null);
        }
        return own(con, watch, s, s.getKind() == CockpitSection.Kind.TEXT && dbaViews(con, watch) ? CockpitText.CTXSYS_MISSING : null);
    }

    private static Result own(Connection con, SqlRunner.Watch watch, CockpitSection s, String hint) {
        try {
            return complete(con, watch, s, TextData.rows(con, watch, s.getOwnSql(), MAX_ROWS), true, hint);
        } catch (SQLException | RuntimeException | LinkageError ex) {
            OraError e = OraError.of(ex);
            // ORA-00942 und 01031 gibt es auch bei CTX_USER_INDEXES
            boolean rights = missingRights(e);
            Result r = new Result(new ArrayList<String[]>(), true, rights, rights ? null : e.firstLine());
            r.hint = hint;
            return r;
        }
    }

    private static boolean missingRights(OraError e) {
        return e.getCode() == 942 || e.getCode() == 1031;
    }

    /** Sind die DBA-Sichten selbst lesbar, fehlt für „Oracle Text“ nur das Leserecht auf die drei CTXSYS-Sichten. */
    private static boolean dbaViews(Connection con, SqlRunner.Watch watch) {
        try {
            TextData.rows(con, watch, CockpitText.probeSql(), 1);
            return true;
        } catch (SQLException | RuntimeException ex) {
            return false;
        }
    }

    private static Result complete(Connection con, SqlRunner.Watch watch, CockpitSection s, List<String[]> found, boolean own, String hint) {
        List<String[]> rows = found;
        String note = null;
        if (s.getKind() == CockpitSection.Kind.TOP_SQL) {
            // was andere ausgeführt haben, kann ein Passwort enthalten
            int c = s.column("SQL_TEXT");
            for (String[] r : rows) {
                r[c] = SecretMask.mask(r[c]);
            }
        } else if (s.getKind() == CockpitSection.Kind.TEXT && !rows.isEmpty()) {
            try {
                CockpitText.Extra x = extra(con, watch, s, rows, own);
                note = x.problem;
                rows = CockpitText.merge(rows, x);
            } catch (SQLException | RuntimeException ex) {
                // dann bleiben die Zahlen der Sicht stehen
                note = "ohne $C-Tabellen und Größe: " + OraError.of(ex).firstLine();
            }
        }
        Result r = new Result(rows, own, false, null);
        r.hint = hint;
        r.note = note;
        return r;
    }

    /** Zweiter Leseschritt von „Oracle Text“: Zeilen der {@code $C}-Tabellen und Platz der {@code DR$}-Tabellen je Index. */
    private static CockpitText.Extra extra(Connection con, SqlRunner.Watch watch, CockpitSection s, List<String[]> rows, boolean own)
            throws SQLException {
        int oc = s.column("BESITZER");
        int c = s.column("INDEX");
        Map<String, List<String>> byOwner = new LinkedHashMap<String, List<String>>();
        for (String[] row : rows) {
            byOwner.computeIfAbsent(row[oc] == null ? "" : row[oc], k -> new ArrayList<String>()).add(row[c]);
        }
        if (own) {
            Map.Entry<String, List<String>> only = byOwner.entrySet().iterator().next();
            return CockpitText.extra(con, watch, only.getKey(), only.getValue());
        }
        return CockpitText.extraDba(con, watch, byOwner);
    }

    /**
     * Das engste Laufwerk zu den Zeilen von „Speicher“; {@code null}, wenn von hier aus keins zu sehen ist.
     *
     * @param look findet das Laufwerk zu einer Datei, {@code null} für unsichtbar
     */
    public static Disk disk(List<String[]> rows, Function<String, Drive> look) {
        CockpitSection s = CockpitSection.of(CockpitSection.Kind.STORAGE);
        int file = s.column("DATEI");
        int more = s.column("WACHSTUM_MB");
        Map<String, Double> growth = new LinkedHashMap<String, Double>();
        Map<String, String> paths = new LinkedHashMap<String, String>();
        for (String[] r : rows) {
            String path = file < r.length ? r[file] : null;
            if (path != null) {
                // liegen die Dateien eines Tablespace auf mehreren Laufwerken, zählt das der ersten
                growth.merge(Drive.root(path), number(r[more]), Double::sum);
                paths.putIfAbsent(Drive.root(path), path);
            }
        }
        Disk best = null;
        for (Map.Entry<String, String> e : paths.entrySet()) {
            Drive x = look.apply(e.getValue());
            if (x != null && (best == null || x.getFree() < best.drive.getFree())) {
                best = new Disk(x, growth.get(e.getKey()));
            }
        }
        return best;
    }

    private static double number(String v) {
        try {
            return v == null ? 0 : Double.parseDouble(v.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
