package com.dan.oradev.space;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCatalog;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Ein Tablespace darf größer werden: Erst hebt er die Grenze der vorhandenen Dateien an, und wenn sie ausgereizt sind,
 * kommen weitere Dateien dazu.
 */
public final class SpaceGrow extends StepRun {

    /** So groß ist eine neue Datei am Anfang, in MB. */
    static final long START_MB = 100;
    private static final long[] TOTALS = {1, 2, 4, 8, 16, 32, 64, 96, 128, 256, 512, 1024};
    private static final int OPTIONS = 5;

    /** Eine Änderung: eine vorhandene Datei mit neuer Grenze oder eine neue Datei. */
    static final class Change {
        /** {@code null}: eine neue Datei. */
        final SpaceFacts.TsFile file;
        /** Pfad einer neuen Datei; leer: Oracle vergibt ihn. */
        final String path;
        final long maxMb;

        Change(SpaceFacts.TsFile file, String path, long maxMb) {
            this.file = file;
            this.path = path;
            this.maxMb = maxMb;
        }
    }

    private final SpaceFacts facts;
    private final long nextMb;
    private final List<Change> changes;
    private final Function<String, Drive> drives;
    private String result = "";

    SpaceGrow(SpaceFacts facts, long nextMb, List<Change> changes, Function<String, Drive> drives) {
        this.facts = facts;
        this.nextMb = nextMb;
        this.changes = changes;
        this.drives = drives;
        build();
    }

    @Override
    protected List<char[]> secrets() {
        return Collections.emptyList();
    }

    public String getResult() { return result; }

    // ------------------------------------------------------------------ Plan

    /** Höchstgrößen zur Auswahl in MB: die nächsten über der heutigen. */
    static long[] options(SpaceFacts f) {
        List<Long> l = new ArrayList<Long>();
        double floor = Math.max(f.topMb(), f.sizeMb()) + 2 * f.files.size();
        for (long gb : TOTALS) {
            if (gb * 1024 > floor && l.size() < OPTIONS) {
                l.add(gb * 1024);
            }
        }
        for (long gb = (long) (floor / 1024 / 256 + 1) * 256; l.size() < 3; gb += 256) {
            if (gb * 1024 > floor && !l.contains(gb * 1024)) {
                l.add(gb * 1024);
            }
        }
        long[] out = new long[l.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = l.get(i);
        }
        return out;
    }

    /**
     * Was zu tun ist, damit der Tablespace im Ganzen bis {@code target} MB wachsen darf.
     *
     * @param omf   Oracle benennt neue Dateien selbst
     * @param taken gibt es diese Datei schon?
     */
    static List<Change> plan(SpaceFacts f, long target, boolean omf, Predicate<String> taken) {
        List<Change> out = new ArrayList<Change>();
        long cap = f.fileLimitMb();
        double need = target - f.topMb();
        // einer vollen Datei fehlt zu ihren 32 GB genau ein Block, dafür lohnt keine neue
        double slack = 2 * f.files.size();
        for (SpaceFacts.TsFile x : f.files) {
            if (need <= slack || x.maxMb >= cap - 1) {
                continue;
            }
            long max = (long) Math.min(cap, Math.ceil(x.maxMb + need));
            need -= max - x.maxMb;
            out.add(new Change(x, x.path, max));
        }
        int number = f.files.size() + 1;
        while (need > slack && !f.isBig() && !f.files.isEmpty()) {
            long max = (long) Math.min(cap, Math.ceil(need));
            String path = "";
            if (!omf) {
                String last = f.files.get(f.files.size() - 1).path;
                String folder = last.substring(0, last.length() - SpaceFacts.leaf(last).length());
                do {
                    path = folder + String.format("%s%02d.DBF", f.name, number++);
                } while (taken.test(path));
            }
            out.add(new Change(null, path, Math.max(START_MB, max)));
            need -= max;
            slack += 2;
        }
        return out;
    }

    static int added(List<Change> changes) {
        int n = 0;
        for (Change c : changes) {
            n += c.file == null ? 1 : 0;
        }
        return n;
    }

    /** Was geschieht, in Worten. */
    static String describe(SpaceFacts f, List<Change> changes) {
        StringBuilder sb = new StringBuilder();
        List<String> fresh = new ArrayList<String>();
        for (Change c : changes) {
            if (c.file == null) {
                fresh.add(c.path.isEmpty() ? "" : SpaceFacts.leaf(c.path));
            } else {
                sb.append(c.file.leaf()).append(c.file.grows ? " darf bis " : " wächst künftig von selbst, bis ").append(Drive.size(c.maxMb)).append(". ");
            }
        }
        if (!fresh.isEmpty()) {
            sb.append(sb.length() == 0 ? (f.files.size() == 1 ? "Die Datei ist" : "Die Dateien sind") + " mit " + Drive.size(f.fileLimitMb() + 1) + " am Ende. " : "")
                    .append(fresh.size() == 1 ? "Eine weitere Datei kommt dazu" : fresh.size() + " weitere Dateien kommen dazu")
                    .append(fresh.get(0).isEmpty() ? "." : ": " + (fresh.size() == 1 ? fresh.get(0) : fresh.get(0) + " bis " + fresh.get(fresh.size() - 1)) + ".");
        }
        return sb.toString().trim();
    }

    static List<SpacePlan.Stmt> statements(SpaceFacts f, long nextMb, List<Change> changes) {
        List<SpacePlan.Stmt> l = new ArrayList<SpacePlan.Stmt>();
        String kind = f.isTemporary() ? "TEMPFILE" : "DATAFILE";
        for (Change c : changes) {
            String grow = "AUTOEXTEND ON NEXT " + SpacePlan.bytes(nextMb) + " MAXSIZE " + SpacePlan.bytes(c.maxMb);
            if (c.file != null) {
                l.add(new SpacePlan.Stmt(c.file.leaf() + " bis " + Drive.size(c.maxMb), "ALTER DATABASE " + kind + " " + Sql.lit(c.path) + "\n  " + grow));
            } else {
                l.add(new SpacePlan.Stmt("Neue Datei" + (c.path.isEmpty() ? "" : " " + SpaceFacts.leaf(c.path)), "ALTER TABLESPACE " + GrantScript.ident(f.name) + " ADD " + kind
                        + (c.path.isEmpty() ? "" : "\n  " + Sql.lit(c.path)) + "\n  SIZE " + SpacePlan.bytes(START_MB) + " " + grow));
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ Lauf

    private void build() {
        final int fresh = added(changes);
        final String place = facts.files.isEmpty() ? null : facts.files.get(facts.files.size() - 1).path;
        if (fresh > 0 && place != null && drives.apply(place) != null) {
            add("Platz auf dem Laufwerk", true, () -> {
                Drive d = drives.apply(place);
                if (d == null) {
                    return "nicht zu sehen";
                }
                if (d.getFreeMb() < START_MB * fresh) {
                    throw new IOException("Auf " + d.getName() + " sind nur noch " + Drive.size(d.getFreeMb()) + " frei.");
                }
                return Drive.size(d.getFreeMb()) + " frei auf " + d.getName();
            });
        }
        for (final SpacePlan.Stmt s : statements(facts, nextMb, changes)) {
            add(s.label, changes.size() > 1, () -> {
                try {
                    exec(s.sql);
                } catch (SQLException ex) {
                    throw new SQLException(SpaceCreator.explain(ex), ex.getSQLState(), ex.getErrorCode(), ex);
                }
                return null;
            });
        }
        add("Nachgesehen in der Datenbank", true, () -> {
            String from = " FROM " + (facts.isTemporary() ? "dba_temp_files" : "dba_data_files") + " WHERE tablespace_name = " + Sql.lit(facts.name);
            String[] r = UserCatalog.rows(con, "SELECT COUNT(*), ROUND(SUM(DECODE(autoextensible, 'YES', GREATEST(maxbytes, bytes), bytes)) / 1048576)" + from, 2).get(0);
            result = facts.name + " darf jetzt bis " + Drive.size(SpaceFacts.number(r[1])) + " wachsen, in " + SpacePlan.fileWord(Integer.parseInt(r[0].trim())).replace("eine ", "einer ") + ".";
            return SpacePlan.fileWord(Integer.parseInt(r[0].trim())) + ", höchstens " + Drive.size(SpaceFacts.number(r[1]));
        });
    }
}
