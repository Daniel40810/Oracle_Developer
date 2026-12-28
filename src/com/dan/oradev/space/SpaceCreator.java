package com.dan.oradev.space;

import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;
import com.dan.oradev.user.StepRun;
import com.dan.oradev.user.UserCatalog;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** Legt einen Tablespace nach Plan an, Schritt für Schritt, und nimmt ihn im selben Lauf wieder zurück, solange er leer ist. */
public final class SpaceCreator extends StepRun {

    private final SpacePlan plan;
    private final Function<String, Drive> drives;
    private boolean created;

    /**
     * @param drives sieht nach einem Laufwerk; liefert {@code null}, wenn es von hier aus nicht zu sehen ist
     */
    SpaceCreator(SpacePlan plan, Function<String, Drive> drives) {
        this.plan = plan;
        this.drives = drives;
        build();
    }

    public SpacePlan getPlan() { return plan; }
    /** Gibt es den Tablespace schon in der Datenbank? */
    public boolean isCreated() { return created; }

    @Override
    protected List<char[]> secrets() {
        return Collections.emptyList();
    }

    private void build() {
        final String folder = plan.folder;
        if (folder != null && drives.apply(folder) != null) {
            add("Platz auf dem Laufwerk", true, () -> {
                Drive d = drives.apply(folder);
                if (d == null) {
                    return "nicht zu sehen";
                }
                if (d.getFreeMb() < plan.startMb) {
                    throw new java.io.IOException("Auf " + d.getName() + " sind nur noch " + Drive.size(d.getFreeMb()) + " frei.");
                }
                return Drive.size(d.getFreeMb()) + " frei auf " + d.getName();
            });
        }
        List<SpacePlan.Stmt> l = plan.statements();
        for (int i = 0; i < l.size(); i++) {
            final SpacePlan.Stmt s = l.get(i);
            final boolean first = i == 0;
            add(s.label, !first, () -> {
                if (!first) {
                    exec(s.sql);
                    return null;
                }
                try {
                    exec(s.sql);
                } catch (SQLException ex) {
                    throw new SQLException(explain(ex), ex.getSQLState(), ex.getErrorCode(), ex);
                }
                created = true;
                return SpacePlan.fileWord(plan.fileCount());
            });
        }
        add("Nachgesehen in der Datenbank", true, this::look);
    }

    private String look() throws SQLException {
        String where = " WHERE tablespace_name = " + Sql.lit(plan.name) + ")";
        String files = " FROM " + (plan.temporary ? "dba_temp_files" : "dba_data_files") + where;
        String[] r = UserCatalog.rows(con, "SELECT (SELECT status FROM dba_tablespaces" + where + ", (SELECT COUNT(*)" + files
                + ", (SELECT ROUND(SUM(bytes) / 1048576)" + files + " FROM dual", 3).get(0);
        if (r[0] == null || r[2] == null) {
            throw new SQLException("Die Datenbank kennt " + plan.name + " nicht. Wurde er inzwischen entfernt?");
        }
        return ("ONLINE".equals(r[0]) ? "bereit" : r[0]) + ", " + SpacePlan.fileWord(Integer.parseInt(r[1])) + ("1".equals(r[1]) ? " mit " : " mit zusammen ") + Drive.size(Double.parseDouble(r[2]))
                + (plan.nextMb == 0 ? ", wächst nicht" : ", wächst bis " + Drive.size(plan.top()));
    }

    /**
     * Was hinter ORA-01119 steckt: Oracle nennt den Grund erst in den folgenden Zeilen, die Nummer des Betriebssystems
     * (Windows: 3 Pfad fehlt, 5 Zugriff verweigert, 80 Datei vorhanden, 112 Datenträger voll) steht in Klammern.
     */
    static String explain(SQLException ex) {
        String all = String.valueOf(ex.getMessage());
        String first = ConnectionManager.describeError(ex);
        if (!all.contains("ORA-01119") && !all.contains("ORA-01537") && !all.contains("ORA-27") && !all.contains("ORA-1119")) {
            return first;
        }
        String why = all.contains("ORA-27038") || all.contains("ORA-01537") || all.contains("OS 80)") ? "Die Datei gibt es schon. Oracle überschreibt sie nicht."
                : all.contains("OS 3)") || all.contains("Linux-x86_64 Error: 2:") ? "Den Ordner gibt es auf dem Datenbank-Server nicht. Oracle legt keine Ordner an."
                : all.contains("OS 5)") || all.contains("Linux-x86_64 Error: 13:") ? "In den Ordner darf das Konto des Datenbank-Dienstes nicht schreiben."
                : all.contains("OS 112)") || all.contains("Linux-x86_64 Error: 28:") ? "Auf dem Laufwerk ist zu wenig Platz." : null;
        return why == null ? first : why + " (" + first.replaceAll(":.*", "") + ")";
    }

    /**
     * Nimmt alles zurück, was dieser Lauf getan hat. Geht nur, solange noch niemand etwas darin abgelegt hat.
     *
     * @return was geschehen ist, zum Anzeigen
     */
    String undo(Connection connection) throws SQLException {
        con = connection;
        if (!created) {
            reset();
            return "Es war noch nichts angelegt.";
        }
        if (!plan.temporary) {
            long n = UserCatalog.contents(con, plan.name);
            if (n > 0) {
                throw new SQLException("In " + plan.name + (n == 1 ? " liegt schon ein Objekt" : " liegen schon " + ReportBuilder.count(n) + " Objekte") + ". Er bleibt.");
            }
        }
        for (String sql : plan.undo()) {
            exec(sql);
        }
        created = false;
        reset();
        StringBuilder left = new StringBuilder();
        boolean here = plan.folder != null && drives.apply(plan.folder) != null;
        for (String f : here ? plan.files() : Collections.<String>emptyList()) {
            left.append(new File(f).exists() ? (left.length() == 0 ? "" : ", ") + f : "");
        }
        return plan.name + " ist wieder entfernt" + (left.length() == 0 ? "." : ". Auf der Platte liegt noch: " + left + ".");
    }
}
