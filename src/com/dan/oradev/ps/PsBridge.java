package com.dan.oradev.ps;

import com.dan.oradev.conn.OraSession;
import com.dan.oradev.sql.Cell;
import com.dan.oradev.sql.OraError;
import com.dan.oradev.sql.ResultCursor;
import com.dan.oradev.sql.SqlRunner;
import com.dan.oradev.sql.SqlScriptSplitter;
import com.dan.oradev.sql.SqlStatement;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

/**
 * Die Brücke zwischen PowerShell und der Datenbank-Sitzung. Sie beantwortet
 * die Anfragen der PowerShell-Befehle aus {@link PsTools}:
 *
 * <ul>
 *   <li>SQL: eine Anweisung auf der offenen Verbindung ausführen, dieselbe
 *       Sitzung und Transaktion wie die Worksheets</li>
 *   <li>GRID: ein Ergebnis aus der Ergebnisfläche nach PowerShell geben</li>
 *   <li>SHOW: Objekte aus PowerShell in die Ergebnisfläche legen</li>
 *   <li>CONN: womit die Sitzung verbunden ist</li>
 * </ul>
 *
 * <p>Werte reisen als Text mit einer Typangabe je Spalte (N Zahl, D
 * Zeitpunkt, S Text); Zeilen sind durch das Zeichen 30 getrennt, Felder
 * durch das Zeichen 31. Ein Feld ist {@code N} für NULL oder {@code V} plus Wert.</p>
 */
public final class PsBridge implements PsHost.Requests {

    /** Was die Brücke vom Programm braucht (Aufrufe auf dem EDT). */
    public interface Backend {
        /** Runner der aktiven Verbindung oder {@code null}. */
        SqlRunner runner();

        /** Das Ergebnis, das gerade in der Ergebnisfläche steht, oder {@code null}. */
        ResultCursor currentGrid();

        /** Legt ein Ergebnis aus PowerShell in die Ergebnisfläche. */
        void show(String title, ResultCursor cursor);

        /** Eine Anweisung aus PowerShell ist durch; Transaktionsanzeige und Ähnliches auffrischen. */
        void changed();
    }

    static final char ROW = (char) 30;
    static final char FIELD = (char) 31;
    private static final int MAX_SHOW_ROWS = 100000;

    private final Backend backend;
    private final Map<String, SqlRunner.BridgeCall> calls = new HashMap<String, SqlRunner.BridgeCall>();
    private final Map<String, Incoming> incoming = new HashMap<String, Incoming>();
    private final LinkedHashMap<Integer, ResultCursor> offered = new LinkedHashMap<Integer, ResultCursor>();
    private int nextToken;
    private int shown;

    /** Zeilen, die Out-OraGrid gerade Stück für Stück schickt. */
    private static final class Incoming {
        final List<String> chunks = new ArrayList<String>();
        String head;
    }

    public PsBridge(Backend backend) {
        this.backend = backend;
    }

    /** Der PowerShell-Text, der die Befehle der Brücke in einer Sitzung anlegt. */
    public static String toolsScript() {
        return PsTools.SCRIPT;
    }

    /**
     * Hält ein Ergebnis bereit, damit {@code Get-OraGrid -Token n} es abholen kann.
     *
     * @return die Kennung für den Aufruf
     */
    public int offer(ResultCursor cursor) {
        int token = ++nextToken;
        offered.put(token, cursor);
        while (offered.size() > 4) {
            offered.remove(offered.keySet().iterator().next());
        }
        return token;
    }

    /** Wie viele Ergebnisse aus PowerShell schon in der Ergebnisfläche gelandet sind. */
    public int getShownCount() { return shown; }

    // ------------------------------------------------------------------ Anfragen

    @Override
    public void request(String type, String id, String payload, PsHost.Reply reply) {
        if ("SQL".equals(type)) {
            sql(id, payload, reply);
        } else if ("GRID".equals(type)) {
            grid(payload, reply);
        } else if ("SHOW".equals(type)) {
            show(id, payload, reply);
        } else if ("CONN".equals(type)) {
            info(reply);
        } else if ("DROP".equals(type)) {
            SqlRunner.BridgeCall call = calls.remove(id);
            if (call != null) {
                call.cancel();
            }
            incoming.remove(id);
        }
    }

    @Override
    public void sessionLost() {
        for (SqlRunner.BridgeCall call : calls.values()) {
            call.cancel();
        }
        calls.clear();
        incoming.clear();
    }

    private static String unb64(String s) {
        try {
            return new String(Base64.getDecoder().decode(s), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private void sql(final String id, String payload, final PsHost.Reply reply) {
        int maxRows = 0;
        String text = "";
        List<SqlRunner.Bind> binds = new ArrayList<SqlRunner.Bind>();
        for (String line : payload.split("\n")) {
            String[] f = line.split(" ");
            if (f[0].equals("M") && f.length > 1) {
                try {
                    maxRows = Integer.parseInt(f[1].trim());
                } catch (NumberFormatException ex) {
                    maxRows = 0;
                }
            } else if (f[0].equals("S") && f.length > 1) {
                text = unb64(f[1]);
            } else if (f[0].equals("B") && f.length > 3) {
                char t = f[2].isEmpty() ? 'S' : f[2].charAt(0);
                binds.add(new SqlRunner.Bind(unb64(f[1]), t, t == 'Z' ? null : unb64(f[3])));
            }
        }
        List<SqlStatement> list = SqlScriptSplitter.split(text);
        if (list.isEmpty()) {
            reply.send('E', "Invoke-OraSql: Die Anweisung ist leer.");
            return;
        }
        if (list.size() > 1) {
            reply.send('E', "Invoke-OraSql führt genau eine Anweisung aus, gefunden wurden " + list.size()
                    + ". Die Anweisungen einzeln aufrufen oder als PL/SQL-Block (BEGIN … END;) schreiben.");
            return;
        }
        final SqlStatement st = list.get(0);
        if (st.getKind() == SqlStatement.Kind.SQLPLUS) {
            reply.send('E', "Invoke-OraSql führt SQL und PL/SQL aus, keine SQL*Plus-Befehle (" + st.getVerb() + ").");
            return;
        }
        SqlRunner runner = backend.runner();
        if (runner == null) {
            reply.send('E', "Keine Datenbank verbunden. Erst in Oracle Developer eine Verbindung öffnen.");
            return;
        }
        SqlRunner.BridgeCall call = runner.bridge(st, binds, maxRows, new SqlRunner.BridgeSink() {
            @Override
            public void columns(List<ResultCursor.Column> columns) {
                reply.send('C', encodeColumns(columns));
            }

            @Override
            public boolean rows(List<String[]> rows) {
                reply.send('R', encodeRows(rows));
                return reply.isAlive();
            }

            @Override
            public void info(String text) {
                reply.send('I', text);
            }

            @Override
            public void failed(OraError error) {
                reply.send('E', error.isCancelled() ? "Abgebrochen." : error.getMessage().trim());
                finished(id);
            }

            @Override
            public void done(int rows, long millis) {
                reply.send('Z', "");
                finished(id);
            }
        });
        calls.put(id, call);
    }

    private void finished(final String id) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                calls.remove(id);
                backend.changed();
            }
        });
    }

    private void grid(String payload, PsHost.Reply reply) {
        int token = 0;
        try {
            token = Integer.parseInt(payload.trim());
        } catch (NumberFormatException ex) {
            token = 0;
        }
        ResultCursor c = token > 0 ? offered.get(token) : backend.currentGrid();
        if (c == null) {
            reply.send('E', token > 0 ? "Dieses Ergebnis steht nicht mehr bereit. Den Knopf „PowerShell“ unter dem Ergebnis noch einmal drücken."
                    : "In der Ergebnisfläche steht kein Ergebnis. Erst im Worksheet eine Abfrage ausführen.");
            return;
        }
        reply.send('C', encodeColumns(c.getColumns()));
        int n = c.getColumns().size();
        List<String[]> batch = new ArrayList<String[]>();
        for (int r = 0; r < c.getRowCount(); r++) {
            Cell[] row = c.getRow(r);
            String[] out = new String[n];
            for (int i = 0; i < n; i++) {
                out[i] = plain(row[i], type(c.getColumns().get(i)));
            }
            batch.add(out);
            if (batch.size() >= 500) {
                reply.send('R', encodeRows(batch));
                batch = new ArrayList<String[]>();
            }
        }
        if (!batch.isEmpty()) {
            reply.send('R', encodeRows(batch));
        }
        if (c.hasMore()) {
            reply.send('W', "Das Ergebnis ist noch nicht ganz geladen: übergeben wurden die ersten " + c.getRowCount()
                    + " Zeilen. „Alle laden“ unter dem Ergebnis holt den Rest.");
        }
        reply.send('Z', "");
    }

    private void info(PsHost.Reply reply) {
        SqlRunner runner = backend.runner();
        if (runner == null) {
            reply.send('E', "Keine Datenbank verbunden. Erst in Oracle Developer eine Verbindung öffnen.");
            return;
        }
        OraSession s = runner.getSession();
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        for (String name : new String[] {"Verbindung", "Benutzer", "Schema", "Datenbank", "Version", "OffeneTransaktion"}) {
            cols.add(new ResultCursor.Column(name, "VARCHAR2", Types.VARCHAR));
        }
        List<String[]> rows = new ArrayList<String[]>();
        rows.add(new String[] {s.getProfile().getName(), s.getProfile().getUser(), s.getCurrentSchema(),
            s.getContainerName(), s.getDatabaseVersion(), runner.hasOpenTransaction() ? "ja" : "nein"});
        reply.send('C', encodeColumns(cols));
        reply.send('R', encodeRows(rows));
        reply.send('Z', "");
    }

    private void show(String id, String payload, PsHost.Reply reply) {
        Incoming in = incoming.get(id);
        if (in == null) {
            in = new Incoming();
            incoming.put(id, in);
        }
        if (payload.startsWith("R\n")) {
            in.chunks.add(payload.substring(2));
            return;
        }
        if (payload.startsWith("C\n")) {
            in.head = payload.substring(2);
            return;
        }
        incoming.remove(id);
        String[] head = (in.head == null ? "PowerShell" : in.head).split("\n");
        String title = head[0].trim().isEmpty() ? "PowerShell" : head[0].trim();
        List<ResultCursor.Column> cols = new ArrayList<ResultCursor.Column>();
        List<Character> types = new ArrayList<Character>();
        for (int i = 1; i < head.length; i++) {
            String[] p = head[i].split("\t");
            char t = p.length > 1 && !p[1].isEmpty() ? p[1].charAt(0) : 'S';
            types.add(t);
            cols.add(new ResultCursor.Column(p[0], t == 'N' ? "NUMBER" : t == 'D' ? "DATE" : "VARCHAR2",
                    t == 'N' ? Types.NUMERIC : t == 'D' ? Types.TIMESTAMP : Types.VARCHAR));
        }
        if (cols.isEmpty()) {
            reply.send('E', "Out-OraGrid hat keine Objekte bekommen.");
            return;
        }
        List<Cell[]> rows = new ArrayList<Cell[]>();
        for (String chunk : in.chunks) {
            for (String line : split(chunk, ROW)) {
                if (line.isEmpty() || rows.size() >= MAX_SHOW_ROWS) {
                    continue;
                }
                List<String> fields = split(line, FIELD);
                Cell[] row = new Cell[cols.size()];
                for (int i = 0; i < row.length; i++) {
                    String f = i < fields.size() ? fields.get(i) : "N";
                    row[i] = f.isEmpty() || f.equals("N") ? Cell.NULL : cell(f.substring(1), types.get(i));
                }
                rows.add(row);
            }
        }
        shown++;
        backend.show(title, ResultCursor.memory(this, cols, rows));
        reply.send('I', rows.size() + (rows.size() == 1 ? " Zeile" : " Zeilen") + " in der Ergebnisfläche („" + title + "“)");
        reply.send('Z', "");
    }

    // ------------------------------------------------------------------ Umwandlung

    private static List<String> split(String s, char sep) {
        List<String> out = new ArrayList<String>();
        int from = 0;
        while (true) {
            int at = s.indexOf(sep, from);
            if (at < 0) {
                out.add(s.substring(from));
                return out;
            }
            out.add(s.substring(from, at));
            from = at + 1;
        }
    }

    /** Typangabe einer Spalte für PowerShell: N, D oder S. */
    static char type(ResultCursor.Column c) {
        switch (c.getSqlType()) {
            case Types.NUMERIC:
            case Types.DECIMAL:
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT:
            case Types.FLOAT:
            case Types.DOUBLE:
            case Types.REAL:
            case 100:
            case 101:
                return 'N';
            case Types.DATE:
            case Types.TIMESTAMP:
            case -101:
            case -102:
                return 'D';
            default:
                return 'S';
        }
    }

    static String encodeColumns(List<ResultCursor.Column> columns) {
        StringBuilder sb = new StringBuilder();
        List<String> used = new ArrayList<String>();
        for (ResultCursor.Column c : columns) {
            String base = clean(c.getName()).replace('\n', ' ').replace('\t', ' ').trim();
            if (base.isEmpty()) {
                base = "SPALTE";
            }
            // Gleiche Namen (a.id, b.id) würden sich in einem Objekt überschreiben
            String name = base;
            for (int k = 2; containsIgnoreCase(used, name); k++) {
                name = base + "_" + k;
            }
            used.add(name);
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(name).append('\t').append(type(c));
        }
        return sb.toString();
    }

    private static boolean containsIgnoreCase(List<String> list, String s) {
        for (String x : list) {
            if (x.equalsIgnoreCase(s)) {
                return true;
            }
        }
        return false;
    }

    static String encodeRows(List<String[]> rows) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < rows.size(); r++) {
            if (r > 0) {
                sb.append(ROW);
            }
            String[] row = rows.get(r);
            for (int c = 0; c < row.length; c++) {
                if (c > 0) {
                    sb.append(FIELD);
                }
                if (row[c] == null) {
                    sb.append('N');
                } else {
                    sb.append('V').append(clean(row[c]));
                }
            }
        }
        return sb.toString();
    }

    /** Die beiden Trennzeichen dürfen in Werten nicht vorkommen. */
    private static String clean(String s) {
        return s.indexOf(ROW) < 0 && s.indexOf(FIELD) < 0 ? s : s.replace(ROW, ' ').replace(FIELD, ' ');
    }

    /** Text einer Zelle aus dem Grid, so wie PowerShell ihn für den Spaltentyp erwartet. */
    static String plain(Cell cell, char type) {
        if (cell == null || cell.isNull()) {
            return null;
        }
        if (cell.getGeometry() != null) {
            return cell.getGeometry().toWkt();
        }
        String t = cell.getText();
        if (type == 'D') {
            // Das Grid zeigt Zeitpunkte gekürzt: nur Datum, ohne Millisekunden
            if (t.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return t + " 00:00:00.000";
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) {
                return t + ".000";
            }
        }
        return t;
    }

    /** Zelle für die Ergebnisfläche aus einem Wert, den PowerShell geschickt hat. */
    static Cell cell(String text, char type) {
        if (type == 'N') {
            try {
                return new Cell(new BigDecimal(text.trim()).toPlainString(), Cell.Kind.NUMBER);
            } catch (NumberFormatException ex) {
                return new Cell(text, Cell.Kind.TEXT);
            }
        }
        if (type == 'D') {
            String t = text.endsWith(".000") ? text.substring(0, text.length() - 4) : text;
            return new Cell(t.endsWith(" 00:00:00") ? t.substring(0, t.length() - 9) : t, Cell.Kind.DATE);
        }
        return new Cell(text, Cell.Kind.TEXT);
    }
}
