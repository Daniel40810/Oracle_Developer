package com.dan.oradev.sheet;

import com.dan.ficons.FIconType;
import com.dan.foptionpane.FOptionPane;
import com.dan.fstyle.FColors;
import com.dan.fstyle.FFontRole;
import com.dan.oradev.app.AppLog;
import com.dan.oradev.app.FileChoice;
import com.dan.oradev.app.OraLook;
import com.dan.oradev.conn.ConnectionListener;
import com.dan.oradev.conn.ConnectionManager;
import com.dan.oradev.conn.OraSession;
import com.dan.oradev.dock.DockListener;
import com.dan.oradev.dock.DockPane;
import com.dan.oradev.dock.DockView;
import com.dan.oradev.dock.DockZone;
import com.dan.oradev.grid.ResultGrid;
import com.dan.oradev.report.ExportDialog;
import com.dan.oradev.report.ListingBuilder;
import com.dan.oradev.report.ReportExport;
import com.dan.oradev.report.RunRecord;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.RunListener;
import com.dan.oradev.sql.SqlHistory;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;
import com.dan.oradev.store.AppPaths;
import com.dan.oradev.store.Settings;

import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

/**
 * Verwaltet die Worksheets: Anlegen, Öffnen, Speichern, Ausführen. Dazu
 * gehören die drei Ansichten der unteren Zone (Ergebnis, Ausgabe, Historie),
 * die stets das aktive Worksheet zeigen.
 */
public final class WorksheetManager {

    /** Was der Manager vom Hauptfenster braucht. */
    public interface Host {
        Window window();

        void status(String text);

        void hint(String text);

        void showView(String id);

        /** Schreibmarke des aktiven Worksheets hat sich bewegt (oder es gibt keines: {@code null}). */
        void caretMoved(String positionText);

        /** Name und Anmeldung eines Profils, etwa {@code DB02} und {@code DB02@PDBORCL}; {@code null}, wenn es das Profil nicht gibt. */
        default String[] profile(String profileId) { return null; }

        /** Der Ausführungsplan einer Anweisung liegt als Zeilen der Plantabelle vor (für den Plan-Graph). */
        default void planReady(SqlStatement statement, List<String[]> rows) { }
    }

    public static final String VIEW_RESULT = "result";
    public static final String VIEW_OUTPUT = "output";
    public static final String VIEW_HISTORY = "history";
    private static final String SHEET_PREFIX = "sheet-";

    private final DockPane dock;
    private final ConnectionManager manager;
    private final SqlHistory history;
    private final Host host;
    private final Map<String, Worksheet> sheets = new LinkedHashMap<String, Worksheet>();
    private final Map<String, SqlRunner> runners = new HashMap<String, SqlRunner>();
    private final Map<String, List<String>> customWords = new HashMap<String, List<String>>();
    private final ResultGrid resultView = new ResultGrid();
    private final OutputView outputView = new OutputView();
    private final HistoryView historyView;
    private Worksheet lastFocused;
    private Worksheet shown;
    private int counter;

    private ResultCursor foreign;
    private final ReportExport reports;

    public WorksheetManager(DockPane dock, ConnectionManager manager, SqlHistory history, Host host) {
        this.dock = dock;
        this.manager = manager;
        this.history = history;
        this.host = host;
        this.historyView = new HistoryView(history);
        this.reports = new ReportExport(new ReportExport.Host() {
            @Override
            public Window window() {
                return WorksheetManager.this.host.window();
            }

            @Override
            public void status(String text) {
                WorksheetManager.this.host.status(text);
            }

            @Override
            public void hint(String text) {
                WorksheetManager.this.host.hint(text);
            }
        });
        outputView.setExportAction(this::exportOutput);

        historyView.setHandler(new HistoryView.Handler() {
            @Override
            public void useSql(String sql) {
                insertText(sql);
            }
        });
        resultView.setLoader(new ResultGrid.Loader() {
            @Override
            public void fetchMore(ResultCursor cursor) {
                SqlRunner r = runnerOf(cursor);
                if (r != null) {
                    r.fetchMore(cursor, SqlRunner.PAGE_SIZE);
                }
            }

            @Override
            public void fetchAll(ResultCursor cursor, Runnable done) {
                SqlRunner r = runnerOf(cursor);
                if (r != null) {
                    r.fetchAll(cursor, done);
                }
            }
        });
        resultView.addFooterButton("CSV", new Runnable() {
            @Override
            public void run() {
                exportCsv();
            }
        });
        resultView.addFooterButton("Exportieren …", this::exportResult)
                .setToolTipText("Das Ergebnis als Bericht speichern (PDF, HTML oder Excel)");
        dock.addDockListener(new DockListener() {
            @Override
            public void viewClosed(DockView view, DockZone zone) {
                Worksheet ws = sheets.remove(view.getId());
                if (ws != null) {
                    closed(ws);
                }
            }

            @Override
            public void viewMoved(DockView view, DockZone from, DockZone to) {
                syncViews();
            }

            @Override
            public void viewSelected(DockView view, DockZone zone) {
                syncViews();
            }
        });
        dock.setCloseGuard(new DockPane.CloseGuard() {
            @Override
            public boolean mayClose(DockView view) {
                Worksheet ws = sheets.get(view.getId());
                if (ws == null || !ws.isDirty() || ws.getEditor().getText().trim().isEmpty()) {
                    return true;
                }
                return FOptionPane.showConfirmDialog(WorksheetManager.this.host.window(),
                        "Änderungen in „" + ws.getName() + "“ verwerfen?",
                        "Worksheet schließen", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
            }
        });
        manager.addConnectionListener(new ConnectionListener() {
            @Override
            public void sessionOpened(OraSession session) {
                refreshHeaders();
            }

            @Override
            public void sessionClosed(OraSession session) {
                SqlRunner r = runners.remove(session.getProfile().getId());
                if (r != null) {
                    r.shutdown();
                }
                for (Worksheet ws : sheets.values()) {
                    if (session.getProfile().getId().equals(ws.getProfileId())) {
                        ws.setRunning(false, "");
                    }
                }
                refreshHeaders();
            }

            @Override
            public void activeSessionChanged(OraSession session) {
                refreshHeaders();
            }
        });
    }

    public ResultGrid getResultView() { return resultView; }

    /**
     * Zeigt ein Ergebnis, das nicht aus einem Worksheet stammt (PowerShell,
     * Cockpit). Es bleibt stehen, bis ein Worksheet ein neues Ergebnis liefert
     * oder nach vorn kommt.
     */
    public void showForeign(ResultCursor cursor) {
        foreign = cursor;
        resultView.showResult(cursor);
    }
    public OutputView getOutputView() { return outputView; }
    public HistoryView getHistoryView() { return historyView; }

    public List<Worksheet> getWorksheets() {
        return new ArrayList<Worksheet>(sheets.values());
    }

    // ------------------------------------------------------------------ Anlegen, aktiv, schließen

    /** Legt ein Worksheet an, gebunden an das Profil (oder an die aktive Sitzung, wenn {@code null}). */
    public Worksheet newWorksheet(String profileId) {
        counter++;
        final Worksheet ws = new Worksheet(SHEET_PREFIX + counter, counter);
        String bind = profileId;
        if (bind == null && manager.getActive() != null) {
            bind = manager.getActive().getProfile().getId();
        }
        ws.setProfileId(bind);
        ws.setHeaderHandler(new Worksheet.HeaderHandler() {
            @Override
            public void chooseConnection(Worksheet sheet, JComponent anchor, int x, int y) {
                showConnectionMenu(sheet, anchor, x, y);
            }
        });
        ws.getEditor().addTextListener(new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                dock.setViewTitle(ws.getId(), ws.getTitle());
            }
        });
        ws.getEditor().addCaretListener(new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                if (ws == getActive()) {
                    host.caretMoved(position(ws));
                }
            }
        });
        ws.getEditor().getTextComponent().addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                lastFocused = ws;
                syncViews();
            }
        });
        sheets.put(ws.getId(), ws);
        lastFocused = ws;
        dock.addView(new DockView(ws.getId(), ws.getTitle(), ws.getComponent(), FIconType.EDIT, true), DockZone.CENTER);
        refreshHeaders();
        syncViews();
        ws.getEditor().requestFocusInWindow();
        return ws;
    }

    /** Legt ein Worksheet ohne Verbindung an; der Kopf bietet die Wahl der Verbindung an. */
    public Worksheet newWorksheetUnbound() {
        Worksheet ws = newWorksheet(null);
        ws.setProfileId(null);
        refreshHeaders();
        return ws;
    }

    /**
     * Öffnet ein Skript von Claude in einem neuen Worksheet. Es läuft nichts, und es wird auch später nie still über eine andere
     * Verbindung laufen ({@link #sessionFor}).
     *
     * @param profileId das Profil, für das es gedacht ist; {@code null}: Der Benutzer wählt vor dem ersten Lauf eines
     */
    public Worksheet openFromClaude(String title, String sql, String profileId) {
        Worksheet ws = profileId == null ? newWorksheetUnbound() : newWorksheet(profileId);
        ws.setGivenName(title);
        ws.setOrigin(Worksheet.Origin.CLAUDE_NEW);
        ws.getEditor().setText(sql);
        dock.setViewTitle(ws.getId(), ws.getTitle());
        refreshHeaders();
        shown = null;
        syncViews();
        return ws;
    }

    /**
     * Das aktive Worksheet: das zuletzt fokussierte, wenn es in seiner Zone
     * vorn liegt, sonst das vorn liegende Worksheet einer Zone (Mitte zuerst).
     */
    public Worksheet getActive() {
        if (lastFocused != null && isFront(lastFocused)) {
            return lastFocused;
        }
        for (DockZone zone : new DockZone[] {DockZone.CENTER, DockZone.RIGHT, DockZone.LEFT, DockZone.BOTTOM}) {
            DockView v = dock.getSelectedView(zone);
            if (v != null && sheets.containsKey(v.getId())) {
                return sheets.get(v.getId());
            }
        }
        return null;
    }

    private boolean isFront(Worksheet ws) {
        if (!sheets.containsKey(ws.getId()) || !dock.isOpen(ws.getId())) {
            return false;
        }
        DockView front = dock.getSelectedView(dock.getZoneOf(ws.getId()));
        return front != null && front.getId().equals(ws.getId());
    }

    private void closed(Worksheet ws) {
        SqlRunner r = ws.getProfileId() == null ? null : runners.get(ws.getProfileId());
        if (r != null) {
            r.closeCursor(ws);
        }
        if (lastFocused == ws) {
            lastFocused = null;
        }
        syncViews();
    }

    /** Ergebnis- und Ausgabe-Ansicht auf das aktive Worksheet umstellen. */
    private void syncViews() {
        Worksheet ws = getActive();
        if (ws != shown) {
            shown = ws;
            // Ohne aktives Worksheet (PowerShell-Skript vorn) bleibt das letzte Ergebnis aus PowerShell stehen
            resultView.showResult(ws == null ? foreign : ws.getResult());
            outputView.showLog(ws == null ? null : ws.getOutput(), ws == null ? null : ws.getName());
        }
        host.caretMoved(ws == null ? null : position(ws));
    }

    private static String position(Worksheet ws) {
        return "Zeile " + ws.getEditor().getCaretLine() + ", Spalte " + ws.getEditor().getCaretColumn();
    }

    // ------------------------------------------------------------------ Verbindung eines Worksheets

    private OraSession sessionFor(Worksheet ws) {
        OraSession s = ws.getProfileId() == null ? null : manager.getSession(ws.getProfileId());
        if (s == null && ws.isFromClaude()) {
            // Sonst weicht ein Worksheet auf die aktive Verbindung aus; dieses Skript hat jemand anders für eine bestimmte geschrieben
            String[] p = ws.getProfileId() == null ? null : host.profile(ws.getProfileId());
            host.hint(p == null ? "Dieses Skript von Claude hat keine Verbindung. Oben im Worksheet eine wählen."
                    : "Dieses Skript von Claude ist für „" + p[0] + "“, und die ist nicht verbunden. Verbinden oder oben im Worksheet eine andere wählen.");
            return null;
        }
        if (s == null && manager.getActive() != null) {
            s = manager.getActive();
            ws.setProfileId(s.getProfile().getId());
            refreshHeaders();
        }
        if (s == null) {
            host.hint("Nicht verbunden. Erst eine Verbindung öffnen.");
        }
        return s;
    }

    /** Runner zu einem verbundenen Profil (wird bei Bedarf angelegt) oder {@code null}. */
    public SqlRunner runner(String profileId) {
        OraSession s = profileId == null ? null : manager.getSession(profileId);
        return s == null ? null : runnerFor(s);
    }

    /** Eigene Bezeichner (Tabellen, Views) eines Profils für die Hervorhebung im Editor. */
    public void setCustomWords(String profileId, List<String> names) {
        customWords.put(profileId, new ArrayList<String>(names));
        refreshHeaders();
    }

    private SqlRunner runnerFor(OraSession session) {
        String id = session.getProfile().getId();
        SqlRunner r = runners.get(id);
        if (r != null && r.getSession() != session) {
            r.shutdown();
            r = null;
        }
        if (r == null) {
            r = new SqlRunner(session);
            runners.put(id, r);
        }
        return r;
    }

    private SqlRunner runnerOf(ResultCursor cursor) {
        if (cursor.getOwner() instanceof Worksheet) {
            Worksheet ws = (Worksheet) cursor.getOwner();
            return ws.getProfileId() == null ? null : runners.get(ws.getProfileId());
        }
        return null;
    }

    /**
     * Frischt die Transaktionsanzeige der Worksheets auf, nachdem etwas an
     * ihnen vorbei auf der Verbindung gelaufen ist (eine Anweisung aus PowerShell).
     */
    public void refreshTransactionState() {
        for (Worksheet ws : sheets.values()) {
            if (ws.isRunning() || ws.getProfileId() == null) {
                continue;
            }
            SqlRunner r = runners.get(ws.getProfileId());
            ws.setStateText(r != null && r.hasOpenTransaction() ? "offene Transaktion" : "");
        }
    }

    /** Runner des aktiven Worksheets oder {@code null} (für Zustandsanzeigen). */
    public SqlRunner getActiveRunner() {
        Worksheet ws = getActive();
        return ws == null || ws.getProfileId() == null ? null : runners.get(ws.getProfileId());
    }

    private void refreshHeaders() {
        for (Worksheet ws : sheets.values()) {
            OraSession s = ws.getProfileId() == null ? null : manager.getSession(ws.getProfileId());
            List<String> words = ws.getProfileId() == null ? null : customWords.get(ws.getProfileId());
            if (words != null && ws.getCustomWordsOwner() != words) {
                ws.setCustomWordsOwner(words);
                ws.getEditor().setCustomWords(words);
            }
            if (s == null) {
                String[] p = ws.isFromClaude() && ws.getProfileId() != null ? host.profile(ws.getProfileId()) : null;
                ws.showConnection(p == null ? null : p[1], null);
            } else {
                ws.showConnection(s.getProfile().shortLabel(), FColors.hex(s.getProfile().getColorHex()));
            }
        }
    }

    private void showConnectionMenu(final Worksheet ws, JComponent anchor, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        menu.setBackground(OraLook.surface());
        menu.setBorder(BorderFactory.createLineBorder(OraLook.hairline()));
        List<OraSession> open = manager.getSessions();
        if (open.isEmpty()) {
            menu.add(item("Keine offene Verbindung", null));
        }
        for (final OraSession s : open) {
            menu.add(item(s.getProfile().getName() + "  ·  " + s.getProfile().shortLabel(), new Runnable() {
                @Override
                public void run() {
                    ws.setProfileId(s.getProfile().getId());
                    refreshHeaders();
                    host.status(ws.getName() + " nutzt jetzt " + s.getProfile().shortLabel());
                }
            }));
        }
        menu.show(anchor, x, y);
    }

    private static JMenuItem item(String text, final Runnable action) {
        JMenuItem mi = new JMenuItem(text);
        mi.setOpaque(true);
        mi.setBackground(OraLook.surface());
        mi.setForeground(action == null ? OraLook.muted() : OraLook.text());
        mi.setFont(OraLook.font(FFontRole.BODY));
        mi.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 16));
        mi.setEnabled(action != null);
        if (action != null) {
            mi.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    action.run();
                }
            });
        }
        return mi;
    }

    // ------------------------------------------------------------------ Ausführen

    /** Führt die Auswahl aus, sonst die Anweisung an der Schreibmarke (Strg+Enter). */
    public void runStatement() {
        Worksheet ws = requireSheet();
        if (ws == null) {
            return;
        }
        String selection = ws.getEditor().getSelectedText();
        if (selection != null) {
            List<SqlStatement> list = SqlScriptSplitter.split(selection);
            start(ws, list, list.size() > 1, ws.getEditor().getSelectionStart());
            return;
        }
        List<SqlStatement> all = SqlScriptSplitter.split(ws.getEditor().getText());
        SqlStatement st = SqlScriptSplitter.statementAt(all, ws.getEditor().getCaretPosition());
        start(ws, st == null ? Collections.<SqlStatement>emptyList() : Collections.singletonList(st), false, 0);
    }

    /** Führt den ganzen Inhalt eines bestimmten Worksheets aus (für die Werkzeuge, die SQL erzeugen). */
    public void run(Worksheet ws) {
        dock.showView(ws.getId());
        List<SqlStatement> all = SqlScriptSplitter.split(ws.getEditor().getText());
        start(ws, all, all.size() > 1, 0);
    }

    /** Führt die Auswahl oder das ganze Worksheet als Skript aus (F5). */
    public void runScript() {
        Worksheet ws = requireSheet();
        if (ws == null) {
            return;
        }
        String selection = ws.getEditor().getSelectedText();
        if (selection != null) {
            start(ws, SqlScriptSplitter.split(selection), true, ws.getEditor().getSelectionStart());
        } else {
            start(ws, SqlScriptSplitter.split(ws.getEditor().getText()), true, 0);
        }
    }

    private void start(Worksheet ws, List<SqlStatement> statements, boolean script, int shift) {
        if (statements.isEmpty()) {
            host.hint("Keine Anweisung gefunden");
            return;
        }
        if (ws.isRunning()) {
            host.hint(ws.getName() + " läuft noch. Umschalt+F5 bricht ab.");
            return;
        }
        OraSession session = sessionFor(ws);
        if (session == null) {
            return;
        }
        ws.markRun();
        ws.getEditor().clearError();
        ws.setRunning(true, "läuft …");
        host.status(ws.getName() + ": " + statements.size()
                + (statements.size() == 1 ? " Anweisung läuft …" : " Anweisungen laufen …"));
        runnerFor(session).run(ws, statements, script, new Run(ws, session, script, shift,
                script ? RunRecord.Kind.SCRIPT : RunRecord.Kind.STATEMENT));
    }

    /** Zeigt den Ausführungsplan der Anweisung an der Schreibmarke (F10). */
    public void explain() {
        Worksheet ws = requireSheet();
        if (ws == null) {
            return;
        }
        String selection = ws.getEditor().getSelectedText();
        List<SqlStatement> list = SqlScriptSplitter.split(selection != null ? selection : ws.getEditor().getText());
        SqlStatement st = selection != null ? (list.isEmpty() ? null : list.get(0))
                : SqlScriptSplitter.statementAt(list, ws.getEditor().getCaretPosition());
        if (st == null || st.getKind() == SqlStatement.Kind.SQLPLUS) {
            host.hint("Keine Anweisung für einen Plan gefunden");
            return;
        }
        if (ws.isRunning()) {
            host.hint(ws.getName() + " läuft noch");
            return;
        }
        OraSession session = sessionFor(ws);
        if (session == null) {
            return;
        }
        ws.setRunning(true, "Plan …");
        ws.getOutput().append(RunListener.Tone.INFO, "Plan für: " + st.firstLine(100));
        host.showView(VIEW_OUTPUT);
        Run planRun = new Run(ws, session, true, selection != null ? ws.getEditor().getSelectionStart() : 0,
                RunRecord.Kind.PLAN);
        planRun.record.begin(st, planRun.lineOf(planRun.shift + st.getStart()));
        runnerFor(session).explain(st, planRun,
                new SqlRunner.PlanSink() {
                    @Override
                    public void plan(SqlStatement statement, List<String[]> rows) {
                        host.planReady(statement, rows);
                    }
                });
    }

    public void commit() {
        endTransaction(true);
    }

    public void rollback() {
        endTransaction(false);
    }

    private void endTransaction(boolean commit) {
        Worksheet ws = requireSheet();
        if (ws == null) {
            return;
        }
        OraSession session = sessionFor(ws);
        if (session == null) {
            return;
        }
        Run run = new Run(ws, session, true, 0, commit ? RunRecord.Kind.COMMIT : RunRecord.Kind.ROLLBACK);
        if (commit) {
            runnerFor(session).commit(run);
        } else {
            runnerFor(session).rollback(run);
        }
    }

    /** Bricht die laufende Anweisung des aktiven Worksheets ab (Umschalt+F5). */
    public void cancel() {
        SqlRunner r = getActiveRunner();
        if (r == null || !r.isBusy()) {
            host.hint("Es läuft nichts, das abzubrechen wäre");
            return;
        }
        r.cancel();
        host.status("Abbruch angefordert …");
    }

    private Worksheet requireSheet() {
        Worksheet ws = getActive();
        if (ws == null) {
            host.hint("Kein Worksheet aktiv. Strg+N legt eines an.");
        }
        return ws;
    }

    /** Fügt Text ins aktive Worksheet ein; ohne Worksheet entsteht ein neues. */
    public void insertText(String sql) {
        Worksheet ws = getActive();
        if (ws == null) {
            ws = newWorksheet(null);
        }
        ws.getEditor().insert(sql);
        dock.showView(ws.getId());
        ws.getEditor().requestFocusInWindow();
    }

    /** Die Rückmeldungen eines Laufs für ein Worksheet. */
    private final class Run implements RunListener {
        private final Worksheet ws;
        private final OraSession session;
        private final boolean script;
        private final int shift;
        private boolean errorMarked;
        /** Das Protokoll dieses Laufs (für den Bericht). */
        final RunRecord record;
        /** Beginn jeder Zeile im Text beim Start des Laufs; beim ersten Bedarf berechnet. */
        private int[] lineStarts;

        Run(Worksheet ws, OraSession session, boolean script, int shift, RunRecord.Kind kind) {
            this.ws = ws;
            this.session = session;
            this.script = script;
            this.shift = shift;
            this.record = new RunRecord(kind, ws.getName(), ws.getFile() == null ? null : ws.getFile().getName(),
                    session.getProfile().getName(), session.getProfile().shortLabel(), session.getProfile().getUser(),
                    System.currentTimeMillis());
            ws.getOutput().getProtocol().add(record);
            lineOf(0);
        }

        @Override
        public void statementStarted(SqlStatement st, int index, int total) {
            ws.setRunning(true, total > 1 ? "läuft " + (index + 1) + " von " + total + " …" : "läuft …");
            record.begin(st, lineOf(shift + st.getStart()));
            if (script) {
                ws.getOutput().append(Tone.INFO, "› " + st.firstLine(110));
            }
        }

        @Override
        public void message(Tone tone, String text) {
            ws.getOutput().append(tone, text);
            record.message(tone, text);
        }

        @Override
        public void resultSet(ResultCursor cursor) {
            record.result(cursor);
            ws.setResult(cursor);
            if (ws == getActive()) {
                shown = ws;
                resultView.showResult(cursor);
                if (!script) {
                    host.showView(VIEW_RESULT);
                }
            }
        }

        @Override
        public void statementFailed(SqlStatement st, OraError error) {
            if (error.isCancelled()) {
                ws.getOutput().append(Tone.WARN, "Abgebrochen: " + st.firstLine(90));
                record.failed(error.getCode(), "Abgebrochen", 0, null, true);
                return;
            }
            int offset = shift + st.getStart() + Math.max(0, error.getPosition());
            List<String> details = new ArrayList<String>();
            for (OraError.Detail d : error.getDetails()) {
                details.add("Zeile " + lineOf(shift + st.getStart() + d.getOffset()) + ": " + d.getText());
            }
            record.failed(error.getCode(), error.getMessage(), error.getDetails().isEmpty() ? lineOf(offset) : 0, details,
                    false);
            if (!script) {
                ws.getOutput().append(Tone.INFO, "› " + st.firstLine(110));
            }
            if (!errorMarked && sheets.containsKey(ws.getId())) {
                errorMarked = true;
                ws.getEditor().markError(offset);
            }
            if (error.getDetails().isEmpty()) {
                ws.getOutput().append(Tone.ERROR, "Fehler in Zeile " + lineOf(offset) + ": " + error.getMessage());
            } else {
                ws.getOutput().append(Tone.ERROR, error.getMessage() + ":");
                for (OraError.Detail d : error.getDetails()) {
                    ws.getOutput().append(Tone.ERROR, "  Zeile " + lineOf(shift + st.getStart() + d.getOffset()) + ": "
                            + d.getText());
                }
            }
            if (ws == getActive()) {
                host.showView(VIEW_OUTPUT);
            }
        }

        /** Zeile (ab 1) einer Stelle im Text, wie er beim Start des Laufs war. */
        int lineOf(int offset) {
            if (lineStarts == null) {
                String text = ws.getEditor().getText();
                List<Integer> starts = new ArrayList<Integer>();
                starts.add(0);
                for (int i = 0; i < text.length(); i++) {
                    if (text.charAt(i) == '\n') {
                        starts.add(i + 1);
                    }
                }
                lineStarts = new int[starts.size()];
                for (int i = 0; i < lineStarts.length; i++) {
                    lineStarts[i] = starts.get(i);
                }
            }
            int k = java.util.Arrays.binarySearch(lineStarts, Math.max(0, offset));
            return k >= 0 ? k + 1 : -k - 1;
        }

        @Override
        public void statementDone(SqlStatement st, boolean ok, long millis, int rows) {
            record.done(ok, millis, rows);
            if (st.getKind() != SqlStatement.Kind.SQLPLUS) {
                history.add(new SqlHistory.Entry(System.currentTimeMillis(), session.getProfile().shortLabel(), ok,
                        millis, rows, st.getText()));
            }
        }

        @Override
        public void finished(int statements, int errors, long millis, boolean cancelled) {
            record.finish(millis, cancelled);
            ws.getOutput().getProtocol().changed();
            SqlRunner r = runners.get(session.getProfile().getId());
            boolean tx = r != null && r.hasOpenTransaction();
            ws.setRunning(false, tx ? "offene Transaktion" : "");
            String summary;
            if (cancelled) {
                summary = ws.getName() + ": abgebrochen";
            } else if (errors > 0) {
                summary = ws.getName() + ": " + errors + (errors == 1 ? " Fehler" : " Fehler") + " in "
                        + statements + (statements == 1 ? " Anweisung" : " Anweisungen");
            } else {
                summary = ws.getName() + ": " + statements + (statements == 1 ? " Anweisung" : " Anweisungen")
                        + " ausgeführt";
            }
            if (script && statements > 1) {
                ws.getOutput().append(errors > 0 ? Tone.WARN : Tone.INFO, "Skript beendet: " + statements
                        + " Anweisungen, " + errors + " Fehler");
            }
            if (script && ws == getActive()) {
                host.showView(VIEW_OUTPUT);
            }
            host.status(summary);
            saveHistoryAsync();
        }
    }

    private void saveHistoryAsync() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    history.save();
                } catch (IOException ex) {
                    AppLog.warn("Historie nicht gespeichert: " + ex.getMessage());
                }
            }
        }, "oradev-history");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ Dateien

    /** Öffnet eine SQL-Datei in einem neuen Worksheet (Strg+O). */
    public void openFile() {
        File f = FileChoice.open(host.window(), FileChoice.SQL, "SQL-Datei öffnen");
        if (f != null) {
            openFile(f);
        }
    }

    public Worksheet openFile(File f) {
        for (Worksheet ws : sheets.values()) {
            if (f.equals(ws.getFile())) {
                dock.showView(ws.getId());
                if (ws.isChangedOnDisk()) {
                    reloadChanged(ws);
                }
                return ws;
            }
        }
        try {
            Loaded l = read(f);
            Worksheet ws = newWorksheet(null);
            ws.setFile(f);
            ws.setCharset(l.charset);
            ws.load(l.text);
            ws.rememberDisk();
            dock.setViewTitle(ws.getId(), ws.getTitle());
            host.status(f.getName() + " geöffnet");
            return ws;
        } catch (IOException ex) {
            host.hint("Datei nicht lesbar: " + ex.getMessage());
            return null;
        }
    }

    /** Text und Zeichensatz einer gelesenen Datei. */
    private static final class Loaded {
        final String text;
        final Charset charset;

        Loaded(String text, Charset charset) {
            this.text = text;
            this.charset = charset;
        }
    }

    private static Loaded read(File f) throws IOException {
        byte[] bytes = Files.readAllBytes(f.toPath());
        Charset cs = StandardCharsets.UTF_8;
        String text;
        try {
            text = cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            // Kein gültiges UTF-8: ältere SQL-Dateien unter Windows sind meist Windows-1252.
            cs = Charset.forName("windows-1252");
            text = new String(bytes, cs);
        }
        if (text.startsWith("\ufeff")) {
            text = text.substring(1);
        }
        return new Loaded(text, cs);
    }

    /**
     * Die Datei ist schon offen und wurde seitdem auf der Platte geändert: ohne eigene Änderungen im
     * Worksheet neu laden, mit eigenen Änderungen erst fragen.
     */
    private void reloadChanged(Worksheet ws) {
        String name = ws.getName();
        if (ws.isDirty() && !reloadAsker.test(ws)) {
            host.status(name + ": auf der Platte geändert – Worksheet behalten");
            return;
        }
        try {
            Loaded l = read(ws.getFile());
            ws.setCharset(l.charset);
            ws.load(l.text);
            ws.rememberDisk();
            dock.setViewTitle(ws.getId(), ws.getTitle());
            host.status(name + " neu geladen (auf der Platte geändert)");
        } catch (IOException ex) {
            host.hint("Datei nicht lesbar: " + ex.getMessage());
        }
    }

    /** Fragt, ob eine außerhalb geänderte Datei die ungespeicherten Änderungen ersetzen darf. */
    private Predicate<Worksheet> reloadAsker = defaultReloadAsker();

    private Predicate<Worksheet> defaultReloadAsker() {
        return ws -> FOptionPane.showConfirmDialog(host.window(),
                "„" + ws.getName() + "“ wurde außerhalb geändert.\nNeu laden und die Änderungen im Worksheet verwerfen?",
                "Datei geändert", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    /** Ersetzt die Rückfrage beim Neuladen (Tests); {@code null} stellt den Dialog wieder her. */
    public void setReloadAsker(Predicate<Worksheet> asker) {
        reloadAsker = asker == null ? defaultReloadAsker() : asker;
    }

    /** Speichert das aktive Worksheet (Strg+S); ohne Datei fragt es nach dem Namen. */
    public void save() {
        Worksheet ws = requireSheet();
        if (ws != null) {
            if (ws.getFile() == null) {
                saveAs();
            } else {
                saveTo(ws, ws.getFile());
            }
        }
    }

    public void saveAs() {
        Worksheet ws = requireSheet();
        if (ws == null) {
            return;
        }
        File f = FileChoice.save(host.window(), FileChoice.SQL, "Worksheet speichern",
                ws.getFile() != null ? ws.getFile().getName() : ws.getGivenName() != null ? ExportDialog.safeName(ws.getGivenName()) + ".sql"
                        : "worksheet" + ws.getNumber() + ".sql", ws.getFile());
        if (f != null) {
            if (f.getName().indexOf('.') < 0) {
                f = new File(f.getParentFile(), f.getName() + ".sql");
            }
            saveTo(ws, f);
        }
    }

    /** Schreibt ein Worksheet in eine Datei und bindet es daran. */
    public boolean saveTo(Worksheet ws, File f) {
        try {
            String text = ws.getEditor().getText().replace("\n", System.lineSeparator());
            Files.write(f.toPath(), text.getBytes(ws.getCharset()));
            ws.setFile(f);
            ws.markSaved();
            ws.rememberDisk();
            dock.setViewTitle(ws.getId(), ws.getTitle());
            host.status(f.getName() + " gespeichert");
            return true;
        } catch (IOException ex) {
            host.hint("Nicht gespeichert: " + ex.getMessage());
            return false;
        }
    }

    private void exportCsv() {
        final ResultCursor c = resultView.getResult();
        if (c == null) {
            host.hint("Kein Ergebnis zum Exportieren");
            return;
        }
        final File f = FileChoice.save(host.window(), FileChoice.CSV, "Ergebnis als CSV speichern", "ergebnis.csv");
        if (f == null) {
            return;
        }
        Runnable writeNow = new Runnable() {
            @Override
            public void run() {
                try {
                    int n = ResultGrid.writeCsv(c, f);
                    host.status(n + " Zeilen nach " + f.getName() + " geschrieben");
                } catch (IOException ex) {
                    host.hint("CSV nicht geschrieben: " + ex.getMessage());
                }
            }
        };
        SqlRunner r = runnerOf(c);
        if (c.hasMore() && r != null) {
            // Der Export soll vollständig sein: erst den Rest laden, dann schreiben.
            host.status("Lade restliche Zeilen für den Export …");
            r.fetchAll(c, writeNow);
        } else {
            writeNow.run();
        }
    }

    // ------------------------------------------------------------------ Bericht (PDF, HTML)

    /** Der Export der Berichte (für Einstellungen und Tests). */
    public ReportExport getReportExport() {
        return reports;
    }

    /** Merkt Ordner, Format und Seitenformat des Exports in den Einstellungen. */
    public void setSettings(Settings settings) {
        reports.setSettings(settings);
    }

    /** Exportiert die Ausgabe des gezeigten Worksheets als Bericht (Knopf „Exportieren …“ der Ausgabe). */
    public void exportOutput() {
        Worksheet ws = shown != null && sheets.containsKey(shown.getId()) ? shown : getActive();
        if (ws == null) {
            host.hint("Kein Worksheet aktiv. Die Ausgabe gehört immer zu einem Worksheet.");
            return;
        }
        reports.exportOutput(ws.getOutput().getProtocol(), ws.getName(), ws.getFile());
    }

    /**
     * Exportiert das aktive Worksheet als Bericht (PDF oder HTML, Strg+Alt+P): SQL gefärbt wie im Editor, mit
     * Zeilennummern; ganz oder nur die markierten Zeilen. Gespeichert wird dabei nichts, die Datei bleibt unberührt.
     */
    public void exportWorksheet() {
        Worksheet ws = requireSheet();
        if (ws != null) {
            reports.exportListing(listingSource(ws));
        }
    }

    /** Text und Angaben eines Worksheets für den Export (Text so, wie er im Editor steht). */
    public ListingBuilder.Source listingSource(Worksheet ws) {
        OraSession s = ws.getProfileId() == null ? null : manager.getSession(ws.getProfileId());
        String conn = s == null ? "nicht verbunden" : s.getProfile().getName() + " · " + s.getProfile().shortLabel();
        return new ListingBuilder.Source(ListingBuilder.Language.SQL, ws.getName(), ws.getEditor().getText())
                .file(ws.getFile()).dirty(ws.isDirty()).connection(conn).charset(ws.getCharset().displayName())
                .selection(ws.getEditor().getSelectionStart(), ws.getEditor().getSelectionEnd());
    }

    /** Exportiert das Ergebnis im Grid als Bericht (Knopf „Exportieren …“ im Grid). */
    public void exportResult() {
        final ResultCursor c = resultView.getResult();
        if (c == null) {
            host.hint("Kein Ergebnis zum Exportieren");
            return;
        }
        OraSession s = null;
        String source;
        if (c.getOwner() instanceof Worksheet) {
            Worksheet ws = (Worksheet) c.getOwner();
            s = ws.getProfileId() == null ? null : manager.getSession(ws.getProfileId());
            source = ws.getName();
        } else {
            source = c == foreign ? "Ergebnis ohne Worksheet" : "Ergebnis";
            if (c.getStatement() != null) {
                s = manager.getActive();
            }
        }
        final SqlRunner r = runnerOf(c);
        reports.exportResult(c, resultView.getSelectedRows(),
                s == null ? null : s.getProfile().getName() + " · " + s.getProfile().shortLabel(),
                s == null ? null : s.getProfile().getUser(), source,
                r == null ? null : done -> r.fetchAll(c, done));
    }

    // ------------------------------------------------------------------ Sitzung merken

    /**
     * Merkt die offenen Worksheets, damit sie beim nächsten Start wieder da
     * sind. Ungespeicherter Text landet unter {@code sheets/} im Datenordner.
     */
    public void saveSession(Settings settings) throws IOException {
        File dir = AppPaths.file("sheets");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Ordner nicht anlegbar: " + dir);
        }
        int old = settings.getInt("sheets.count", 0);
        for (int i = 0; i < old; i++) {
            settings.put("sheets." + i + ".file", null);
            settings.put("sheets." + i + ".profile", null);
            settings.put("sheets." + i + ".text", null);
            settings.put("sheets." + i + ".name", null);
            settings.put("sheets." + i + ".origin", null);
        }
        int i = 0;
        for (Worksheet ws : sheets.values()) {
            String text = ws.getEditor().getText();
            if (ws.getFile() == null && text.trim().isEmpty()) {
                continue;
            }
            settings.put("sheets." + i + ".file", ws.getFile() == null ? null : ws.getFile().getPath());
            settings.put("sheets." + i + ".profile", ws.getProfileId());
            settings.put("sheets." + i + ".name", ws.getGivenName());
            settings.put("sheets." + i + ".origin", ws.isFromClaude() ? ws.getOrigin().name() : null);
            if (ws.getFile() == null || ws.isDirty()) {
                File store = new File(dir, "sheet-" + i + ".sql");
                Files.write(store.toPath(), text.getBytes(StandardCharsets.UTF_8));
                settings.put("sheets." + i + ".text", store.getName());
            }
            i++;
        }
        settings.putInt("sheets.count", i);
    }

    /** Stellt die gemerkten Worksheets wieder her. */
    public int restoreSession(Settings settings) {
        File dir = AppPaths.file("sheets");
        int n = settings.getInt("sheets.count", 0);
        int restored = 0;
        for (int i = 0; i < n; i++) {
            String path = settings.get("sheets." + i + ".file", null);
            String textFile = settings.get("sheets." + i + ".text", null);
            String profile = settings.get("sheets." + i + ".profile", null);
            try {
                Worksheet ws = null;
                if (path != null && new File(path).isFile()) {
                    ws = openFile(new File(path));
                }
                if (textFile != null && new File(dir, textFile).isFile()) {
                    String text = new String(Files.readAllBytes(new File(dir, textFile).toPath()), StandardCharsets.UTF_8);
                    if (ws == null) {
                        ws = newWorksheet(profile);
                        ws.getEditor().setText(text);
                    } else {
                        ws.getEditor().setText(text);
                    }
                    dock.setViewTitle(ws.getId(), ws.getTitle());
                }
                if (ws != null) {
                    ws.setProfileId(profile);
                    ws.setGivenName(settings.get("sheets." + i + ".name", null));
                    for (Worksheet.Origin o : Worksheet.Origin.values()) {
                        if (o.name().equals(settings.get("sheets." + i + ".origin", null))) {
                            ws.setOrigin(o);
                        }
                    }
                    dock.setViewTitle(ws.getId(), ws.getTitle());
                    restored++;
                }
            } catch (IOException ex) {
                AppLog.warn("Worksheet nicht wiederhergestellt: " + ex.getMessage());
            }
        }
        refreshHeaders();
        return restored;
    }

    /** Beendet alle Runner (Programmende). */
    public void shutdown() {
        for (SqlRunner r : runners.values()) {
            r.shutdown();
        }
        runners.clear();
    }
}
