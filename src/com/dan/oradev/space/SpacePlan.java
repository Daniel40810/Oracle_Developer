package com.dan.oradev.space;

import com.dan.oradev.info.GrantScript;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.sql.Sql;

import java.util.ArrayList;
import java.util.List;

/** Ein neuer Tablespace: seine Dateien und wer ihn benutzt, dazu die Anweisungen in der Reihenfolge der Ausführung. */
public final class SpacePlan {

    /** Quota: so viel er will. */
    static final int UNLIMITED = -1;

    /** Eine Anweisung mit ihrer Beschriftung in der Liste. */
    public static final class Stmt {
        final String label;
        final String sql;

        Stmt(String label, String sql) {
            this.label = label;
            this.sql = sql;
        }

        public String getLabel() { return label; }
        public String getSql() { return sql; }
    }

    /** Wie ein vorhandener Benutzer den Tablespace bekommt. */
    static final class Use {
        final SpaceCatalog.User user;
        int quotaMb = UNLIMITED;
        /** Soll er sein Standard werden? Bei einem temporären immer. */
        boolean standard;

        Use(SpaceCatalog.User user) {
            this.user = user;
        }
    }

    String name = "";
    boolean temporary;
    boolean big;
    /** SMALLFILE ausdrücklich nennen, weil die Datenbank sonst Bigfile nähme. */
    boolean sayKind;
    /** Ordner ohne Schrägstrich am Ende; {@code null}: Oracle Managed Files. */
    String folder;
    long startMb = 100;
    /** 0: wächst nicht von selbst. */
    long nextMb = 50;
    long maxMb = 4096;
    int blockSize = 8192;
    final List<Use> uses = new ArrayList<Use>();
    String container = "";
    String dba = "";

    public String getName() { return name; }
    public boolean isTemporary() { return temporary; }
    public String getContainer() { return container; }

    // ------------------------------------------------------------------ Dateien

    static long fileLimitMb(int blockSize) {
        return 4194303L * blockSize / 1048576;
    }

    /** So viele Dateien braucht die Höchstgröße; bei Bigfile immer eine. */
    public int fileCount() {
        // „32 GB“ meint eine volle Datei, auch wenn ihr dazu genau ein Block fehlt
        long full = fileLimitMb(blockSize) + 1;
        return big ? 1 : (int) Math.max(1, (top() + full - 1) / full);
    }

    /** Höchstgröße im Ganzen in MB; ohne Wachstum die Anfangsgröße. */
    public long top() {
        return nextMb == 0 ? startMb : Math.max(startMb, maxMb);
    }

    /** Bis zu dieser Größe wächst jede Datei. */
    private long topPerFile() {
        int n = fileCount();
        long each = (top() + n - 1) / n;
        return big ? each : Math.min(each, fileLimitMb(blockSize));
    }

    /** So groß ist jede Datei am Anfang. */
    private long startPerFile() {
        return Math.max(1, (startMb + fileCount() - 1) / fileCount());
    }

    /** Pfade der Dateien; leer bei Oracle Managed Files. */
    public List<String> files() {
        List<String> l = new ArrayList<String>();
        for (int i = 1; folder != null && i <= fileCount(); i++) {
            l.add(folder + (folder.contains("/") && !folder.contains("\\") ? "/" : "\\") + String.format("%s%02d.DBF", name, i));
        }
        return l;
    }

    // ------------------------------------------------------------------ Anweisungen

    /** Eine Größe in SQL: {@code 500M}, {@code 4G}. */
    static String bytes(long mb) {
        return mb >= 1024 && mb % 1024 == 0 ? mb / 1024 + "G" : mb + "M";
    }

    /** Eine Datei in der DATAFILE-Klausel; {@code path} leer: Oracle vergibt den Namen. {@code gap} trennt Pfad und Größe. */
    private static String file(String path, String gap, long startMb, long nextMb, long maxMb) {
        return (path.isEmpty() ? "" : Sql.lit(path) + gap) + "SIZE " + bytes(startMb)
                + (nextMb == 0 ? "" : " AUTOEXTEND ON NEXT " + bytes(nextMb) + " MAXSIZE " + bytes(maxMb));
    }

    /**
     * Ein Tablespace mit einer Datei in einer Zeile, wie ihn der Benutzer-Wizard nebenbei anlegt.
     *
     * @param path Datei; leer bei Oracle Managed Files
     */
    public static String simple(String name, String path, int maxGb) {
        return "CREATE TABLESPACE " + GrantScript.ident(name) + " DATAFILE " + file(path, " ", 100, 50, maxGb * 1024L);
    }

    private String create() {
        StringBuilder sb = new StringBuilder("CREATE ").append(big ? "BIGFILE " : sayKind ? "SMALLFILE " : "").append(temporary ? "TEMPORARY " : "")
                .append("TABLESPACE ").append(GrantScript.ident(name)).append("\n  ").append(temporary ? "TEMPFILE" : "DATAFILE");
        List<String> paths = files();
        for (int i = 0; i < fileCount(); i++) {
            sb.append(i == 0 ? fileCount() == 1 ? " " : "\n    " : ",\n    ")
                    .append(file(paths.isEmpty() ? "" : paths.get(i), "\n    ", startPerFile(), nextMb, topPerFile()));
        }
        return sb.toString();
    }

    public List<Stmt> statements() {
        List<Stmt> l = new ArrayList<Stmt>();
        l.add(new Stmt((temporary ? "Temporärer Tablespace " : "Tablespace ") + name, create()));
        String ts = GrantScript.ident(name);
        for (Use u : uses) {
            String who = GrantScript.ident(u.user.name);
            if (temporary) {
                l.add(new Stmt(u.user.name + " sortiert hier", "ALTER USER " + who + " TEMPORARY TABLESPACE " + ts));
                continue;
            }
            l.add(new Stmt(u.user.name + ": Quota " + (u.quotaMb == UNLIMITED ? "unbegrenzt" : ReportBuilder.count(u.quotaMb) + " MB"),
                    "ALTER USER " + who + " QUOTA " + (u.quotaMb == UNLIMITED ? "UNLIMITED" : u.quotaMb + "M") + " ON " + ts));
            if (u.standard) {
                l.add(new Stmt(u.user.name + ": neue Tabellen landen hier", "ALTER USER " + who + " DEFAULT TABLESPACE " + ts));
            }
        }
        return l;
    }

    /** Was „Wieder entfernen“ ausführt: Die Benutzer bekommen ihren alten Platz zurück, dann geht der Tablespace. */
    List<String> undo() {
        List<String> l = new ArrayList<String>();
        for (Use u : uses) {
            String who = GrantScript.ident(u.user.name);
            if (temporary) {
                l.add("ALTER USER " + who + " TEMPORARY TABLESPACE " + GrantScript.ident(u.user.temporary));
                continue;
            }
            if (u.standard) {
                l.add("ALTER USER " + who + " DEFAULT TABLESPACE " + GrantScript.ident(u.user.tablespace));
            }
            // sonst bliebe die Quota stehen und gälte wieder, wenn es den Namen noch einmal gibt
            l.add("ALTER USER " + who + " QUOTA 0 ON " + GrantScript.ident(name));
        }
        l.add("DROP TABLESPACE " + GrantScript.ident(name) + " INCLUDING CONTENTS AND DATAFILES");
        return l;
    }

    /** Das Skript zum Ansehen und Aufheben. */
    public String script(long now) {
        StringBuilder sb = new StringBuilder("-- Tablespace ").append(name).append(container.isEmpty() ? "" : " in " + container).append(" – ")
                .append(ReportBuilder.timestamp(now)).append(" mit Oracle_Developer\n-- Als DBA ausführen.\n\n");
        List<Stmt> l = statements();
        for (int i = 0; i < l.size(); i++) {
            sb.append(l.get(i).sql).append(i == 0 && l.size() > 1 ? ";\n\n" : ";\n");
        }
        return sb.toString();
    }

    /** {@code eine Datei}, {@code 3 Dateien}. */
    static String fileWord(int n) {
        return n == 1 ? "eine Datei" : n + " Dateien";
    }
}
