package com.dan.oradev.info;

import com.dan.oradev.app.AppLog;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.ConnectionProfile;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.report.PrintColors;
import com.dan.oradev.report.ReportBuilder;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.SqlRunner;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.swing.SwingUtilities;

/**
 * „Claude-Info …“ im Kontextmenü einer Verbindung: zählt den Umfang, fragt mit
 * dem {@link ClaudeInfoDialog}, liest auf dem Ausführungs-Thread der Sitzung
 * ({@link InfoReader}) und schreibt PDF und Markdown auf einem eigenen Thread.
 * Ordner, Häkchen und je Schema Projekt und Auftrag merkt sie sich.
 */
public final class ClaudeInfo {

    /** Liefert den Runner einer Verbindung. */
    public interface Runners {
        SqlRunner runner(String profileId);
    }

    /** Was die Claude-Info vom Hauptfenster braucht. */
    public interface Host {
        Window window();

        void status(String text);

        void hint(String text);

        String setting(String key, String def);

        void putSetting(String key, String value);

        /** Ein DBA-Profil auf derselben Datenbank wie das Profil, als {Id, Name}; {@code null}, wenn keins. */
        default String[] dbaProfile(String profileId) {
            return null;
        }

        /**
         * Legt ein Worksheet mit dem Skript an, gebunden an {@code profileId} ({@code null}: ohne Verbindung);
         * ausgeführt wird nichts. Liefert den Namen des Worksheets.
         */
        default String toWorksheet(String profileId, String sql) {
            return null;
        }
    }

    /** Ergebnis eines Laufs (für Statuszeile und Tests). */
    public static final class Done {
        private final File pdf;
        private final File markdown;
        private final int pages;
        private final long tokens;
        private final String error;
        private final InfoDoc doc;
        private final InfoReader.Data data;
        private InfoDelta delta;
        private File snapshot;
        private String snapshotError;

        Done(File pdf, File markdown, int pages, long tokens, String error, InfoDoc doc, InfoReader.Data data) {
            this.pdf = pdf;
            this.markdown = markdown;
            this.pages = pages;
            this.tokens = tokens;
            this.error = error;
            this.doc = doc;
            this.data = data;
        }

        /** Vergleich mit der gewählten früheren Claude-Info oder {@code null}. */
        public InfoDelta getDelta() { return delta; }
        /** Gespeicherter Schnappschuss dieses Laufs oder {@code null}. */
        public File getSnapshot() { return snapshot; }
        public String getSnapshotError() { return snapshotError; }

        public File getPdf() { return pdf; }
        public File getMarkdown() { return markdown; }
        public int getPages() { return pages; }
        public long getTokens() { return tokens; }
        /** Fehlermeldung oder {@code null}. */
        public String getError() { return error; }
        public InfoDoc getDoc() { return doc; }
        public InfoReader.Data getData() { return data; }
    }

    static final String KEY_DIR = "claudeinfo.ordner";
    static final String KEY_BODIES = "claudeinfo.bodies";
    static final String KEY_SAMPLES = "claudeinfo.beispiele";
    static final String KEY_OPEN = "claudeinfo.oeffnen";
    static final String KEY_PROJECT = "claudeinfo.projekt.";
    static final String KEY_TASK = "claudeinfo.auftrag.";

    private final ConnectionManager manager;
    private final Runners runners;
    private final Host host;
    private Function<ClaudeInfoDialog, ClaudeInfoDialog.Choice> asker = ClaudeInfoDialog::ask;
    private Function<GrantDialog, GrantDialog.Choice> grantAsker = GrantDialog::ask;
    private Consumer<Done> doneListener;
    private boolean openFiles = true;
    private volatile boolean busy;
    private volatile boolean cancelled;
    private String busyRunner;
    private volatile Done last;

    public ClaudeInfo(ConnectionManager manager, Runners runners, Host host) {
        this.manager = manager;
        this.runners = runners;
        this.host = host;
    }

    /** Ersetzt das Zeigen des Dialogs (Tests füllen ihn und drücken „Erstellen“). */
    public void setAsker(Function<ClaudeInfoDialog, ClaudeInfoDialog.Choice> asker) {
        this.asker = asker == null ? ClaudeInfoDialog::ask : asker;
    }

    /** Ersetzt das Zeigen des GRANT-Dialogs (Tests). */
    public void setGrantAsker(Function<GrantDialog, GrantDialog.Choice> asker) {
        this.grantAsker = asker == null ? GrantDialog::ask : asker;
    }

    /** Wird nach jedem Lauf auf dem EDT gerufen. */
    public void setDoneListener(Consumer<Done> listener) {
        this.doneListener = listener;
    }

    /** Ob das fertige PDF geöffnet werden darf (Tests schalten es ab). */
    public void setOpenFiles(boolean open) {
        this.openFiles = open;
    }

    public boolean isBusy() {
        return busy;
    }

    public Done getLast() {
        return last;
    }

    /** Bricht das Lesen ab (die laufende Abfrage und alle folgenden). */
    public void cancel() {
        if (!busy) {
            return;
        }
        cancelled = true;
        SqlRunner r = busyRunner == null ? null : runners.runner(busyRunner);
        if (r != null) {
            r.cancel();
        }
    }

    /**
     * Startet eine Claude-Info für ein Schema der Verbindung: zählen, fragen, lesen, schreiben.
     *
     * @param owner das Schema; {@code null} nimmt das Schema der Anmeldung
     */
    public void open(final String profileId, String owner) {
        if (busy) {
            host.hint("Es entsteht gerade schon eine Claude-Info. Bitte warten oder abbrechen.");
            return;
        }
        final OraSession session = manager.getSession(profileId);
        final SqlRunner runner = runners.runner(profileId);
        if (session == null || runner == null) {
            host.hint("Nicht verbunden: Erst die Verbindung öffnen, dann „Claude-Info …“");
            return;
        }
        final String user = session.getProfile().getUser().toUpperCase(Locale.ROOT);
        String current = session.getCurrentSchema().isEmpty() ? user : session.getCurrentSchema();
        final String schema = owner == null || owner.isEmpty() ? current : owner;
        final boolean own = schema.equalsIgnoreCase(current) || schema.equalsIgnoreCase(user);
        host.status("Claude-Info " + schema + ": zähle den Umfang …");
        runner.work((con, watch) -> InfoReader.counts(new JdbcSource(con, watch), schema, own), false,
                new SqlRunner.WorkCallback<InfoReader.Counts>() {
                    @Override
                    public void done(InfoReader.Counts counts) {
                        ask(session, runner, schema, own, counts);
                    }

                    @Override
                    public void failed(OraError error) {
                        AppLog.warn("Claude-Info: Umfang nicht gezählt: " + error.firstLine());
                        ask(session, runner, schema, own, null);
                    }
                });
    }

    private void ask(OraSession session, SqlRunner runner, String schema, boolean own, InfoReader.Counts counts) {
        ConnectionProfile p = session.getProfile();
        String key = p.getId() + "." + schema;
        File dir = defaultDir();
        String d = host.setting(KEY_DIR, null);
        if (d != null && new File(d).isDirectory()) {
            dir = new File(d);
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(new Date());
        ClaudeInfoDialog.Choice start = new ClaudeInfoDialog.Choice(host.setting(KEY_PROJECT + key, ""),
                host.setting(KEY_TASK + key, ""), "1".equals(host.setting(KEY_BODIES, "0")),
                "1".equals(host.setting(KEY_SAMPLES, "0")), dir, "Claude-Info " + schema + " " + stamp,
                !"0".equals(host.setting(KEY_OPEN, "1")));
        ClaudeInfoDialog dialog = new ClaudeInfoDialog(host.window(), schema, own, counts, start,
                snapshots(p.getId(), schema));
        ClaudeInfoDialog.Choice c = asker.apply(dialog);
        if (c == null) {
            host.status("Claude-Info " + schema + ": abgebrochen");
            return;
        }
        host.putSetting(KEY_DIR, c.getDir().getPath());
        host.putSetting(KEY_BODIES, c.isBodies() ? "1" : "0");
        host.putSetting(KEY_SAMPLES, c.isSamples() ? "1" : "0");
        host.putSetting(KEY_OPEN, c.isOpen() ? "1" : "0");
        host.putSetting(KEY_PROJECT + key, c.getProject());
        host.putSetting(KEY_TASK + key, c.getTask());
        final InfoOptions opt = new InfoOptions(schema, own).setBodies(c.isBodies()).setSamples(c.isSamples())
                .setProject(c.getProject()).setTask(c.getTask()).setProfileName(p.getName())
                .setConnection(connection(p)).setCreatedAt(System.currentTimeMillis());
        if (c.getBaseline() != null) {
            try {
                opt.setBaseline(InfoSnapshot.read(c.getBaseline().getFile())).setChangesOnly(c.isChangesOnly());
            } catch (IOException | RuntimeException ex) {
                host.hint("Früherer Schnappschuss nicht lesbar (" + ex.getMessage() + ") – Claude-Info ohne Vergleich.");
            }
        }
        read(p.getId(), runner, opt, c);
    }

    /** Frühere Schnappschüsse eines Profils und Schemas, neueste zuerst; leer, wenn keine oder nicht lesbar. */
    static List<InfoSnapshot.Ref> snapshots(String profileId, String schema) {
        try {
            return InfoSnapshot.list(InfoSnapshot.dir(profileId, schema));
        } catch (RuntimeException ex) {
            AppLog.warn("Claude-Info: Schnappschüsse nicht lesbar: " + ex.getMessage());
            return Collections.emptyList();
        }
    }

    private void read(String profileId, SqlRunner runner, final InfoOptions opt, final ClaudeInfoDialog.Choice c) {
        busy = true;
        cancelled = false;
        busyRunner = profileId;
        final String who = "Claude-Info " + opt.getOwner();
        host.status(who + ": lese …");
        runner.work((con, watch) -> InfoReader.read(new JdbcSource(con, watch), opt,
                step -> SwingUtilities.invokeLater(() -> host.status(who + ": " + step + " …")), () -> cancelled),
                false, new SqlRunner.WorkCallback<InfoReader.Data>() {
                    @Override
                    public void done(InfoReader.Data data) {
                        write(profileId, data, opt, c);
                    }

                    @Override
                    public void failed(OraError error) {
                        busy = false;
                        boolean stop = cancelled || error.getCode() == 1013;
                        Done done = new Done(c.getPdf(), c.getMarkdown(), 0, 0,
                                stop ? "abgebrochen" : error.firstLine(), null, null);
                        last = done;
                        if (stop) {
                            host.status(who + ": abgebrochen");
                        } else {
                            host.hint(who + " nicht erstellt: " + error.firstLine());
                        }
                        if (doneListener != null) {
                            doneListener.accept(done);
                        }
                    }
                });
    }

    private void write(final String profileId, final InfoReader.Data data, final InfoOptions opt,
            final ClaudeInfoDialog.Choice c) {
        final String who = "Claude-Info " + opt.getOwner();
        host.status(who + ": schreibe PDF und Markdown …");
        final PrintColors colors = ReportExport.colors();
        Thread t = new Thread(() -> {
            Done done;
            InfoDoc doc = null;
            try {
                doc = InfoComposer.compose(data, opt, -1);
                long tokens = InfoMarkdown.tokens(InfoMarkdown.render(doc));
                doc = InfoComposer.compose(data, opt, tokens);
                InfoMarkdown.write(doc, c.getMarkdown());
                InfoPdf.Result r = InfoPdf.write(doc, colors, c.getPdf());
                done = new Done(c.getPdf(), c.getMarkdown(), r.getPages(), tokens, null, doc, data);
                InfoSnapshot now = InfoSnapshot.of(data, opt, c.getMarkdown().getName());
                if (opt.getBaseline() != null) {
                    done.delta = InfoDelta.compare(opt.getBaseline(), now);
                }
                try {
                    done.snapshot = now.save(InfoSnapshot.dir(profileId, opt.getOwner()));
                } catch (IOException | RuntimeException ex) {
                    AppLog.warn("Claude-Info: Schnappschuss nicht gespeichert: " + ex);
                    done.snapshotError = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                }
            } catch (IOException | RuntimeException ex) {
                AppLog.warn("Claude-Info nicht geschrieben: " + ex);
                done = new Done(c.getPdf(), c.getMarkdown(), 0, 0, ex.getMessage() == null ? ex.toString()
                        : ex.getMessage(), doc, data);
            }
            final Done fDone = done;
            SwingUtilities.invokeLater(() -> finished(fDone, c.isOpen()));
        }, "oradev-claude-info");
        t.setDaemon(true);
        t.start();
    }

    private void finished(Done done, boolean open) {
        busy = false;
        last = done;
        if (done.getError() != null) {
            host.hint("Claude-Info nicht geschrieben: " + done.getError());
        } else {
            host.status("Claude-Info gespeichert: " + done.getPdf().getName() + " und .md (" + done.getPages()
                    + (done.getPages() == 1 ? " Seite" : " Seiten") + ", ca. " + ReportBuilder.count(done.getTokens())
                    + " Tokens) in " + done.getPdf().getParent()
                    + (done.getDelta() == null ? "" : " · seit " + done.getDelta().getBefore().when() + ": "
                    + done.getDelta().summary())
                    + (done.getSnapshotError() == null ? "" : " · Schnappschuss nicht gespeichert: "
                    + done.getSnapshotError()));
            if (open && openFiles) {
                openFile(done.getPdf());
            }
        }
        if (doneListener != null) {
            doneListener.accept(done);
        }
    }

    // ------------------------------------------------------------------ GRANT-Skript

    /**
     * „GRANT-Skript …“: liest die Rechte des Schemas, fragt mit dem {@link GrantDialog} und legt das Skript in ein
     * Worksheet – mit einem DBA-Profil auf derselben Datenbank, sonst ohne Verbindung. Ausgeführt wird nichts.
     *
     * @param owner das Schema; {@code null} nimmt das Schema der Anmeldung
     */
    public void grantScript(final String profileId, String owner) {
        final OraSession session = manager.getSession(profileId);
        final SqlRunner runner = runners.runner(profileId);
        if (session == null || runner == null) {
            host.hint("Nicht verbunden: Erst die Verbindung öffnen, dann „GRANT-Skript …“");
            return;
        }
        final String user = session.getProfile().getUser().toUpperCase(Locale.ROOT);
        String current = session.getCurrentSchema().isEmpty() ? user : session.getCurrentSchema();
        final String schema = owner == null || owner.isEmpty() ? current : owner;
        final boolean own = schema.equalsIgnoreCase(current) || schema.equalsIgnoreCase(user);
        final InfoOptions opt = new InfoOptions(schema, own).setProfileName(session.getProfile().getName())
                .setConnection(connection(session.getProfile()));
        host.status("GRANT-Skript " + schema + ": lese die Rechte …");
        runner.work((con, watch) -> InfoReader.readRights(new JdbcSource(con, watch), opt), false,
                new SqlRunner.WorkCallback<InfoReader.Data>() {
                    @Override
                    public void done(InfoReader.Data data) {
                        askGrant(profileId, data, opt, user);
                    }

                    @Override
                    public void failed(OraError error) {
                        host.hint("GRANT-Skript " + schema + ": Rechte nicht lesbar: " + error.firstLine());
                    }
                });
    }

    private void askGrant(String profileId, InfoReader.Data data, InfoOptions opt, String reader) {
        GrantScript g = GrantScript.of(data, opt, reader);
        String[] dba = host.dbaProfile(profileId);
        GrantDialog dialog = new GrantDialog(host.window(), g, dba == null ? null : dba[1]);
        GrantDialog.Choice c = grantAsker.apply(dialog);
        if (c == null) {
            host.status("GRANT-Skript " + opt.getOwner() + ": abgebrochen");
            return;
        }
        String sql = g.script(c.getItems(), c.isRevoke(), System.currentTimeMillis());
        lastGrant = sql;
        String sheet = host.toWorksheet(dba == null ? null : dba[0], sql);
        int n = c.getItems().size();
        host.status("GRANT-Skript für " + opt.getOwner() + " (" + n + (n == 1 ? " Recht" : " Rechte")
                + (c.isRevoke() ? ", dazu „Optional zurücknehmen“" : "") + ") steht in " + (sheet == null ? "einem Worksheet"
                : sheet) + (dba == null ? " ohne Verbindung – als DBA verbinden" : " mit der Verbindung " + dba[1])
                + ". Es läuft erst, wenn du es ausführst.");
    }

    private volatile String lastGrant;

    /** Text des zuletzt erzeugten GRANT-Skripts (Tests). */
    public String getLastGrant() {
        return lastGrant;
    }

    private void openFile(File f) {
        if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported()
                || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                Desktop.getDesktop().open(f);
            } catch (IOException | RuntimeException ex) {
                SwingUtilities.invokeLater(() -> host.hint("Claude-Info gespeichert, aber nicht geöffnet: "
                        + ex.getMessage()));
            }
        }, "oradev-claude-info-oeffnen");
        t.setDaemon(true);
        t.start();
    }

    /** Verbindung als Text ohne Benutzer und Passwort, z. B. {@code localhost:1521/PDBORCL}. */
    static String connection(ConnectionProfile p) {
        if (p.getHost() == null || p.getHost().isEmpty()) {
            return p.getService();
        }
        return p.getHost() + ":" + p.getPort() + (p.isSid() ? ":" : "/") + p.getService();
    }

    private static File defaultDir() {
        File home = new File(System.getProperty("user.home", "."));
        for (String name : new String[] {"Documents", "Dokumente"}) {
            File d = new File(home, name);
            if (d.isDirectory()) {
                return d;
            }
        }
        return home;
    }
}
